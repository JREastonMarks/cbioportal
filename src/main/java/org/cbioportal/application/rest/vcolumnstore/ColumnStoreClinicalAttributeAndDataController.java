package org.cbioportal.application.rest.vcolumnstore;

import java.util.Collections;
import java.util.List;
import org.cbioportal.application.rest.mapper.ClinicalDataMapper;
import org.cbioportal.application.rest.response.ClinicalDataDTO;
import org.cbioportal.domain.clinical.ClinicalData;
import org.cbioportal.domain.clinical.ClinicalDataType;
import org.cbioportal.domain.clinical.repository.ClinicalDataRepository;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class ColumnStoreClinicalAttributeAndDataController {

  private final JdbcClient jdbcClient;
  private final ClinicalDataRepository clinicalDataRepository;

  public ColumnStoreClinicalAttributeAndDataController(
      JdbcClient jdbcClient, ClinicalDataRepository clinicalDataRepository) {
    this.jdbcClient = jdbcClient;
    this.clinicalDataRepository = clinicalDataRepository;
  }

  public record ClinicalAttributeDTO(
      String clinicalAttributeId,
      String studyId,
      String displayName,
      String description,
      String datatype,
      Boolean patientAttribute,
      String priority) {}

  @GetMapping(value = "/clinical-attributes", produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<ClinicalAttributeDTO>> getAllClinicalAttributes(
      @RequestParam(required = false) String studyId) {
    String sql =
        studyId == null || studyId.isBlank()
            ? """
              SELECT
                  ca.attr_id AS clinical_attribute_id,
                  cs.cancer_study_identifier AS study_id,
                  ca.display_name,
                  ca.description,
                  ca.datatype,
                  ca.patient_attribute,
                  toString(ca.priority) AS priority
              FROM clinical_attribute_meta ca
              INNER JOIN cancer_study cs ON ca.cancer_study_id = cs.cancer_study_id
              LIMIT 1000
              """
            : """
              SELECT
                  ca.attr_id AS clinical_attribute_id,
                  cs.cancer_study_identifier AS study_id,
                  ca.display_name,
                  ca.description,
                  ca.datatype,
                  ca.patient_attribute,
                  toString(ca.priority) AS priority
              FROM clinical_attribute_meta ca
              INNER JOIN cancer_study cs ON ca.cancer_study_id = cs.cancer_study_id
              WHERE cs.cancer_study_identifier = :studyId
              """;
    try {
      var spec = jdbcClient.sql(sql);
      if (studyId != null && !studyId.isBlank()) {
        spec.param("studyId", studyId);
      }
      List<ClinicalAttributeDTO> list =
          spec.query(
                  (rs, rowNum) ->
                      new ClinicalAttributeDTO(
                          rs.getString("clinical_attribute_id"),
                          rs.getString("study_id"),
                          rs.getString("display_name"),
                          rs.getString("description"),
                          rs.getString("datatype"),
                          rs.getBoolean("patient_attribute"),
                          rs.getString("priority")))
              .list();
      return ResponseEntity.ok(list);
    } catch (Exception e) {
      return ResponseEntity.ok(Collections.emptyList());
    }
  }

  @PostMapping(
      value = "/clinical-attributes/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<ClinicalAttributeDTO>> fetchClinicalAttributes(
      @RequestBody(required = false) List<String> studyIds) {
    if (studyIds == null || studyIds.isEmpty()) {
      return getAllClinicalAttributes(null);
    }
    String sql =
        """
        SELECT
            ca.attr_id AS clinical_attribute_id,
            cs.cancer_study_identifier AS study_id,
            ca.display_name,
            ca.description,
            ca.datatype,
            ca.patient_attribute,
            toString(ca.priority) AS priority
        FROM clinical_attribute_meta ca
        INNER JOIN cancer_study cs ON ca.cancer_study_id = cs.cancer_study_id
        WHERE cs.cancer_study_identifier IN (:studyIds)
        """;
    try {
      List<ClinicalAttributeDTO> list =
          jdbcClient
              .sql(sql)
              .param("studyIds", studyIds)
              .query(
                  (rs, rowNum) ->
                      new ClinicalAttributeDTO(
                          rs.getString("clinical_attribute_id"),
                          rs.getString("study_id"),
                          rs.getString("display_name"),
                          rs.getString("description"),
                          rs.getString("datatype"),
                          rs.getBoolean("patient_attribute"),
                          rs.getString("priority")))
              .list();
      return ResponseEntity.ok(list);
    } catch (Exception e) {
      return ResponseEntity.ok(Collections.emptyList());
    }
  }

  @GetMapping(
      value = "/studies/{studyId}/clinical-attributes",
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<ClinicalAttributeDTO>> getClinicalAttributesByStudy(
      @PathVariable String studyId) {
    return getAllClinicalAttributes(studyId);
  }

  @GetMapping(
      value = "/studies/{studyId}/clinical-attributes/{clinicalAttributeId}",
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<ClinicalAttributeDTO> getClinicalAttributeByStudyAndId(
      @PathVariable String studyId, @PathVariable String clinicalAttributeId) {
    String sql =
        """
        SELECT
            ca.attr_id AS clinical_attribute_id,
            cs.cancer_study_identifier AS study_id,
            ca.display_name,
            ca.description,
            ca.datatype,
            ca.patient_attribute,
            toString(ca.priority) AS priority
        FROM clinical_attribute_meta ca
        INNER JOIN cancer_study cs ON ca.cancer_study_id = cs.cancer_study_id
        WHERE cs.cancer_study_identifier = :studyId AND ca.attr_id = :attrId
        LIMIT 1
        """;
    return jdbcClient
        .sql(sql)
        .param("studyId", studyId)
        .param("attrId", clinicalAttributeId)
        .query(
            (rs, rowNum) ->
                new ClinicalAttributeDTO(
                    rs.getString("clinical_attribute_id"),
                    rs.getString("study_id"),
                    rs.getString("display_name"),
                    rs.getString("description"),
                    rs.getString("datatype"),
                    rs.getBoolean("patient_attribute"),
                    rs.getString("priority")))
        .optional()
        .map(ResponseEntity::ok)
        .orElseGet(() -> ResponseEntity.notFound().build());
  }

  @GetMapping(
      value = "/studies/{studyId}/clinical-data",
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<ClinicalDataDTO>> getClinicalDataInStudy(
      @PathVariable String studyId,
      @RequestParam(required = false) String attributeId,
      @RequestParam(required = false, defaultValue = "SAMPLE") String clinicalDataType,
      @RequestParam(defaultValue = "0") int pageNumber,
      @RequestParam(defaultValue = "10000000") int pageSize) {
    ClinicalDataType type =
        "PATIENT".equalsIgnoreCase(clinicalDataType)
            ? ClinicalDataType.PATIENT
            : ClinicalDataType.SAMPLE;
    List<String> attrIds =
        (attributeId != null && !attributeId.isBlank()) ? List.of(attributeId) : null;
    List<ClinicalData> data =
        clinicalDataRepository.fetchClinicalDataSummary(null, attrIds, List.of(studyId), type);
    int fromIndex = Math.min(pageNumber * pageSize, data.size());
    int toIndex = Math.min(fromIndex + pageSize, data.size());
    List<ClinicalDataDTO> result =
        data.subList(fromIndex, toIndex).stream()
            .map(ClinicalDataMapper.INSTANCE::toClinicalDataDTO)
            .toList();
    return ResponseEntity.ok(result);
  }

  @PostMapping(
      value = "/studies/{studyId}/clinical-data/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<ClinicalDataDTO>> fetchClinicalDataInStudy(
      @PathVariable String studyId,
      @RequestParam(required = false, defaultValue = "SAMPLE") String clinicalDataType,
      @RequestBody(required = false) Object filter) {
    return getClinicalDataInStudy(studyId, null, clinicalDataType, 0, 10000000);
  }
}
