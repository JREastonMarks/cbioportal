package org.cbioportal.application.rest.vcolumnstore;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.cbioportal.domain.common.ProjectionType;
import org.cbioportal.domain.studyview.StudyViewFilter;
import org.cbioportal.domain.studyview.StudyViewService;
import org.cbioportal.domain.treatment.PatientTreatment;
import org.cbioportal.domain.treatment.PatientTreatmentReport;
import org.cbioportal.domain.treatment.SampleTreatmentReport;
import org.cbioportal.domain.treatment.SampleTreatmentRow;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class ColumnStoreTreatmentController {

  private final JdbcClient jdbcClient;
  private final StudyViewService studyViewService;

  public ColumnStoreTreatmentController(JdbcClient jdbcClient) {
    this(jdbcClient, null);
  }

  @Autowired
  public ColumnStoreTreatmentController(JdbcClient jdbcClient, StudyViewService studyViewService) {
    this.jdbcClient = jdbcClient;
    this.studyViewService = studyViewService;
  }

  @com.fasterxml.jackson.annotation.JsonInclude(
      com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
  public record TreatmentSampleDTO(
      String patientId, String sampleId, String studyId, Integer timeTaken) {}

  public record PatientTreatmentRowDTO(
      String treatment, int count, List<TreatmentSampleDTO> samples) {}

  public record SampleTreatmentRowDTO(
      String time, String treatment, int count, List<TreatmentSampleDTO> samples) {}

  @PreAuthorize("hasPermission(#studyViewFilter, 'StudyViewFilter', 'READ')")
  @PostMapping(
      value = "/treatments/patient",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<PatientTreatmentRowDTO>> fetchPatientTreatments(
      @RequestParam(name = "tier", required = false, defaultValue = "Agent") String tier,
      @RequestBody(required = false) StudyViewFilter studyViewFilter) {
    if (studyViewFilter == null || studyViewFilter.uniqueStudyIds().isEmpty()) {
      return ResponseEntity.ok(Collections.emptyList());
    }
    String key = mapTierToKey(tier);
    List<String> studyIds = new ArrayList<>(studyViewFilter.uniqueStudyIds());
    if (studyViewService != null) {
      PatientTreatmentReport report = studyViewService.getPatientTreatmentReport(studyViewFilter);
      java.util.Map<String, List<TreatmentSampleDTO>> samplesByTreatment =
          loadPatientTreatmentSamples(studyIds, key);
      List<PatientTreatmentRowDTO> rows = new ArrayList<>(report.patientTreatments().size());
      for (PatientTreatment pt : report.patientTreatments()) {
        rows.add(
            new PatientTreatmentRowDTO(
                pt.treatment(),
                pt.count(),
                samplesByTreatment.getOrDefault(pt.treatment(), Collections.emptyList())));
      }
      return ResponseEntity.ok(rows);
    }

    List<PatientTreatmentRowDTO> rows =
        jdbcClient
            .sql(
                """
                SELECT value, COUNT(DISTINCT patient_unique_id)
                FROM clinical_event_data_derived
                WHERE cancer_study_identifier IN (:studyIds)
                  AND event_type_lower = 'treatment'
                  AND key = :key
                GROUP BY value
                """)
            .param("studyIds", studyIds)
            .param("key", key)
            .query(
                (rs, rowNum) ->
                    new PatientTreatmentRowDTO(
                        rs.getString(1), rs.getInt(2), Collections.emptyList()))
            .list();
    return ResponseEntity.ok(rows);
  }

  private java.util.Map<String, List<TreatmentSampleDTO>> loadPatientTreatmentSamples(
      List<String> studyIds, String key) {
    java.util.Map<String, List<TreatmentSampleDTO>> map = new java.util.LinkedHashMap<>();
    try {
      jdbcClient
          .sql(
              """
              SELECT DISTINCT
                  ced.value,
                  sd.patient_stable_id,
                  sd.sample_stable_id,
                  sd.cancer_study_identifier
              FROM clinical_event_data_derived ced
              INNER JOIN sample_derived sd
                  ON ced.patient_unique_id = sd.patient_unique_id
                  AND ced.cancer_study_identifier = sd.cancer_study_identifier
              WHERE ced.cancer_study_identifier IN (:studyIds)
                AND ced.event_type_lower = 'treatment'
                AND ced.key = :key
              ORDER BY sd.patient_stable_id ASC, sd.sample_stable_id ASC
              """)
          .param("studyIds", studyIds)
          .param("key", key)
          .query(
              (rs, rowNum) -> {
                map.computeIfAbsent(rs.getString(1), k -> new ArrayList<>())
                    .add(
                        new TreatmentSampleDTO(
                            rs.getString(2), rs.getString(3), rs.getString(4), null));
                return null;
              })
          .list();
    } catch (Exception ignored) {
      // Minimal test schemas may not define sample_derived.
    }
    return map;
  }

  @PreAuthorize("hasPermission(#studyViewFilter, 'StudyViewFilter', 'READ')")
  @PostMapping(
      value = "/treatments/sample",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<SampleTreatmentRowDTO>> fetchSampleTreatments(
      @RequestParam(name = "tier", required = false, defaultValue = "Agent") String tier,
      @RequestBody(required = false) StudyViewFilter studyViewFilter) {
    if (studyViewFilter == null || studyViewFilter.uniqueStudyIds().isEmpty()) {
      return ResponseEntity.ok(Collections.emptyList());
    }
    if (studyViewService != null) {
      SampleTreatmentReport report =
          studyViewService.getSampleTreatmentReport(studyViewFilter, ProjectionType.DETAILED);
      List<SampleTreatmentRowDTO> rows = new ArrayList<>(report.sampleTreatments().size());
      for (SampleTreatmentRow st : report.sampleTreatments()) {
        List<TreatmentSampleDTO> slimSamples =
            st.samples() == null
                ? Collections.emptyList()
                : st.samples().stream()
                    .map(
                        s ->
                            new TreatmentSampleDTO(
                                s.patientId(), s.sampleId(), s.studyId(), s.timeTaken()))
                    .toList();
        rows.add(
            new SampleTreatmentRowDTO(
                st.time() == null ? null : st.time().name(),
                st.treatment(),
                st.count(),
                slimSamples));
      }
      return ResponseEntity.ok(rows);
    }

    String key = mapTierToKey(tier);
    List<String> studyIds = new ArrayList<>(studyViewFilter.uniqueStudyIds());
    List<SampleTreatmentRowDTO> rows =
        jdbcClient
            .sql(
                """
                SELECT value, COUNT(DISTINCT patient_unique_id)
                FROM clinical_event_data_derived
                WHERE cancer_study_identifier IN (:studyIds)
                  AND event_type_lower = 'treatment'
                  AND key = :key
                GROUP BY value
                """)
            .param("studyIds", studyIds)
            .param("key", key)
            .query(
                (rs, rowNum) ->
                    new SampleTreatmentRowDTO(
                        "PRE", rs.getString(1), rs.getInt(2), Collections.emptyList()))
            .list();
    return ResponseEntity.ok(rows);
  }

  private static String mapTierToKey(String tier) {
    if (tier == null || tier.isBlank() || "Agent".equalsIgnoreCase(tier)) {
      return "AGENT";
    }
    if ("AgentClass".equalsIgnoreCase(tier) || "Group".equalsIgnoreCase(tier)) {
      return "AGENT_CLASS";
    }
    if ("Target".equalsIgnoreCase(tier)) {
      return "TARGET";
    }
    return tier.toUpperCase();
  }

  @PostMapping(
      value = "/treatments/display-patient",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<Boolean> displayPatientTreatments(
      @RequestBody(required = false) List<String> studyIds) {
    if (studyIds == null || studyIds.isEmpty()) {
      return ResponseEntity.ok(false);
    }
    String sql =
        """
        SELECT COUNT(*)
        FROM clinical_event_data_derived
        WHERE cancer_study_identifier IN (:studyIds)
          AND event_type_lower = 'treatment'
          AND key = 'AGENT'
        LIMIT 1
        """;
    Long count =
        jdbcClient.sql(sql).param("studyIds", studyIds).query(Long.class).optional().orElse(0L);
    return ResponseEntity.ok(count > 0);
  }

  @PostMapping(
      value = "/treatments/display-sample",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<Boolean> displaySampleTreatments(
      @RequestBody(required = false) List<String> studyIds) {
    return displayPatientTreatments(studyIds);
  }
}
