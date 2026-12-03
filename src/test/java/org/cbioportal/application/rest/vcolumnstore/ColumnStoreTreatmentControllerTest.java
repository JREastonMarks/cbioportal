package org.cbioportal.application.rest.vcolumnstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;

class ColumnStoreTreatmentControllerTest {

  private ColumnStoreTreatmentController controller;

  @BeforeEach
  void setUp() {
    JdbcClient jdbcClient = mock(JdbcClient.class);
    controller = new ColumnStoreTreatmentController(jdbcClient);
  }

  @Test
  void displayTreatmentsReturnsFalseForEmptyOrNullStudyIds() {
    ResponseEntity<Boolean> pNull = controller.displayPatientTreatments(null);
    ResponseEntity<Boolean> pEmpty = controller.displayPatientTreatments(List.of());
    ResponseEntity<Boolean> sNull = controller.displaySampleTreatments(null);
    ResponseEntity<Boolean> sEmpty = controller.displaySampleTreatments(List.of());

    assertEquals(200, pNull.getStatusCode().value());
    assertFalse(pNull.getBody());
    assertFalse(pEmpty.getBody());
    assertFalse(sNull.getBody());
    assertFalse(sEmpty.getBody());
  }

  @Test
  void fetchPatientAndSampleTreatmentsWorkWithH2() {
    var ds =
        new org.springframework.jdbc.datasource.DriverManagerDataSource(
            "jdbc:h2:mem:tr_"
                + java.util.UUID.randomUUID()
                + ";DB_CLOSE_DELAY=-1;NON_KEYWORDS=KEY,VALUE",
            "sa",
            "");
    JdbcClient h2 = JdbcClient.create(ds);
    h2.sql(
            """
            CREATE TABLE clinical_event_data_derived (
              patient_unique_id VARCHAR(128),
              key VARCHAR(64),
              value VARCHAR(128),
              start_date INT,
              stop_date INT,
              event_type VARCHAR(64),
              event_type_lower VARCHAR(64),
              cancer_study_identifier VARCHAR(64)
            )
            """)
        .update();
    h2.sql(
            "INSERT INTO clinical_event_data_derived VALUES ('lgg_ucsf_2014_P01', 'AGENT', 'TMZ', 0, 100, 'TREATMENT', 'treatment', 'lgg_ucsf_2014')")
        .update();

    var h2Controller = new ColumnStoreTreatmentController(h2);
    var filter =
        org.cbioportal.domain.studyview.StudyViewFilter.forStudies(List.of("lgg_ucsf_2014"));
    var patientResp = h2Controller.fetchPatientTreatments("Agent", filter);
    assertEquals(200, patientResp.getStatusCode().value());
    assertEquals(1, patientResp.getBody().size());
    assertEquals("TMZ", patientResp.getBody().get(0).treatment());
    assertEquals(1, patientResp.getBody().get(0).count());

    var sampleResp = h2Controller.fetchSampleTreatments("Agent", filter);
    assertEquals(200, sampleResp.getStatusCode().value());
    assertEquals(1, sampleResp.getBody().size());
    assertEquals("TMZ", sampleResp.getBody().get(0).treatment());

    assertEquals(
        200,
        h2Controller.displayPatientTreatments(List.of("lgg_ucsf_2014")).getStatusCode().value());
  }
}
