package org.cbioportal.domain.clinical.repository;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.cbioportal.domain.clinical.ClinicalEventKeyValue;
import org.cbioportal.domain.clinical.ClinicalEventMeta;
import org.cbioportal.domain.clinical.ClinicalEventRequest;
import org.cbioportal.domain.clinical.TimelineEvent;
import org.cbioportal.domain.studyview.MaterializedCohort;
import org.cbioportal.infrastructure.cohortcache.ClickHouseCohortCacheService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Clinical event queries behind /clinical-events-meta/fetch and /survival-data/fetch, ported from
 * master's ClinicalEventMapper (getClinicalEventsMeta and getTimelineEvents). Only events that have
 * at least one attribute row take part, as in master.
 */
@Repository
public class JdbcClinicalTimelineRepository {

  /** A patient, as study id and patient id. */
  public record PatientKey(String studyId, String patientId) {}

  private static final int LARGE_ID_LIST_THRESHOLD = 1000;

  private final JdbcClient jdbcClient;
  private final ClickHouseCohortCacheService cohortCacheService;

  @Autowired
  public JdbcClinicalTimelineRepository(
      JdbcClient jdbcClient, Optional<ClickHouseCohortCacheService> cohortCacheService) {
    this.jdbcClient = jdbcClient;
    this.cohortCacheService = cohortCacheService.orElse(null);
  }

  /**
   * Per patient, the first start date and the last start or stop date of the events that match one
   * of the requests (all events when there are none).
   */
  public List<TimelineEvent> getTimelineEvents(
      Collection<PatientKey> patients, Collection<ClinicalEventRequest> requests) {
    if (patients.isEmpty()) {
      return List.of();
    }
    Map<String, Object> params = new LinkedHashMap<>();
    String sql =
        "SELECT any(ced.patient_stable_id), ced.cancer_study_identifier, min(ced.start_date),"
            + " greatest(max(ced.start_date), coalesce(max(ced.stop_date), 0))"
            + " FROM clinical_event_derived ced"
            + " INNER JOIN clinical_event_data data ON ced.clinical_event_id = data.clinical_event_id"
            + " WHERE "
            + patientClause(patients, params)
            + eventClause(requests, true, params)
            + " GROUP BY ced.patient_id, ced.cancer_study_identifier";
    return jdbcClient
        .sql(sql)
        .params(params)
        .query(
            (rs, rowNum) ->
                new TimelineEvent(rs.getString(2), rs.getString(1), rs.getInt(3), rs.getInt(4)))
        .list();
  }

  /**
   * The event types and attributes of the patients' events that match one of the requests (all
   * events when there are none), in lower case. A request with attributes matches on the attribute
   * keys only.
   */
  public List<ClinicalEventMeta> getClinicalEventsMeta(
      Collection<PatientKey> patients, Collection<ClinicalEventRequest> requests) {
    if (patients.isEmpty()) {
      return List.of();
    }
    Map<String, Object> params = new LinkedHashMap<>();
    String sql =
        "SELECT lower(ced.event_type), lower(data.key), lower(data.value)"
            + " FROM clinical_event_derived ced"
            + " INNER JOIN clinical_event_data data ON ced.clinical_event_id = data.clinical_event_id"
            + " WHERE "
            + patientClause(patients, params)
            + eventClause(requests, false, params)
            + " GROUP BY ced.event_type, data.key, data.value";
    Map<String, Set<ClinicalEventKeyValue>> attributesByType = new LinkedHashMap<>();
    jdbcClient
        .sql(sql)
        .params(params)
        .query(
            (rs, rowNum) -> {
              attributesByType
                  .computeIfAbsent(rs.getString(1), k -> new LinkedHashSet<>())
                  .add(new ClinicalEventKeyValue(rs.getString(2), rs.getString(3)));
              return null;
            })
        .list();
    List<ClinicalEventMeta> result = new ArrayList<>(attributesByType.size());
    attributesByType.forEach(
        (type, attributes) -> result.add(new ClinicalEventMeta(type, List.copyOf(attributes))));
    return result;
  }

  private String patientClause(Collection<PatientKey> patients, Map<String, Object> params) {
    List<String> keys =
        patients.stream().map(p -> p.studyId() + "_" + p.patientId()).distinct().toList();
    params.put("studyIds", patients.stream().map(PatientKey::studyId).distinct().toList());
    String key = "concat(ced.cancer_study_identifier, '_', ced.patient_stable_id)";
    Optional<MaterializedCohort> cohort =
        cohortCacheService != null && keys.size() >= LARGE_ID_LIST_THRESHOLD
            ? cohortCacheService.materializeExplicitIds(keys)
            : Optional.empty();
    if (cohort.isPresent()) {
      params.put("patientCohortKey", cohort.get().cohortKey());
      return "ced.cancer_study_identifier IN (:studyIds) AND "
          + key
          + " IN (SELECT sample_unique_id FROM "
          + cohort.get().tableName()
          + " WHERE cohort_key = :patientCohortKey)";
    }
    params.put("patientKeys", keys);
    return "ced.cancer_study_identifier IN (:studyIds) AND " + key + " IN (:patientKeys)";
  }

  /**
   * Master's event filter: a request without attributes matches the event type; a request with
   * attributes matches type and key (meta) or type, key and value (timeline).
   */
  private static String eventClause(
      Collection<ClinicalEventRequest> requests, boolean matchValue, Map<String, Object> params) {
    if (requests == null || requests.isEmpty()) {
      return "";
    }
    List<String> alternatives = new ArrayList<>();
    int i = 0;
    for (ClinicalEventRequest request : requests) {
      String name = "event" + i++;
      if (request.attributes() == null || request.attributes().isEmpty()) {
        params.put(name, request.eventType());
        alternatives.add("ced.event_type = :" + name);
      } else {
        params.put(
            name,
            request.attributes().stream()
                .map(a -> request.eventType() + "_" + a.key() + (matchValue ? "_" + a.value() : ""))
                .toList());
        alternatives.add(
            (matchValue
                    ? "concat(ced.event_type, '_', data.key, '_', data.value)"
                    : "concat(ced.event_type, '_', data.key)")
                + " IN (:"
                + name
                + ")");
      }
    }
    return " AND (" + String.join(" OR ", alternatives) + ")";
  }
}
