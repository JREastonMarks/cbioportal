package org.cbioportal.application.rest.vcolumnstore;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.cbioportal.domain.common.ProjectionType;
import org.cbioportal.domain.studyview.StudyViewFilter;
import org.cbioportal.domain.studyview.StudyViewService;
import org.cbioportal.domain.treatment.ClinicalEventSample;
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

  public record PatientTreatmentRowDTO(
      String treatment, int count, List<ClinicalEventSample> samples) {}

  public record SampleTreatmentRowDTO(
      String time, String treatment, int count, List<ClinicalEventSample> samples) {}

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
    if (studyViewService != null) {
      PatientTreatmentReport report = studyViewService.getPatientTreatmentReport(studyViewFilter);
      List<PatientTreatmentRowDTO> rows = new ArrayList<>(report.patientTreatments().size());
      for (PatientTreatment pt : report.patientTreatments()) {
        rows.add(new PatientTreatmentRowDTO(pt.treatment(), pt.count(), Collections.emptyList()));
      }
      return ResponseEntity.ok(rows);
    }

    String key = mapTierToKey(tier);
    List<String> studyIds = new ArrayList<>(studyViewFilter.uniqueStudyIds());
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
        rows.add(
            new SampleTreatmentRowDTO(
                st.time() == null ? null : st.time().name(),
                st.treatment(),
                st.count(),
                st.samples() == null ? Collections.emptyList() : new ArrayList<>(st.samples())));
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
