package org.cbioportal.application.rest.vcolumnstore;

import java.util.List;
import org.cbioportal.application.rest.mapper.ClinicalDataMapper;
import org.cbioportal.application.rest.response.ClinicalDataDTO;
import org.cbioportal.domain.clinical.ClinicalData;
import org.cbioportal.domain.clinical.ClinicalDataType;
import org.cbioportal.domain.clinical.repository.ClinicalDataRepository;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.RowMapper;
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

  private static final RowMapper<ClinicalAttributeDTO> CLINICAL_ATTRIBUTE_ROW_MAPPER =
      (rs, rowNum) ->
          new ClinicalAttributeDTO(
              rs.getString(1),
              rs.getString(2),
              rs.getString(3),
              rs.getString(4),
              rs.getString(5),
              rs.getBoolean(6),
              rs.getString(7));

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
      @RequestParam(required = false) String studyId,
      @RequestParam(defaultValue = "10000000") int pageSize,
      @RequestParam(defaultValue = "0") int pageNumber,
      @RequestParam(required = false) String sortBy,
      @RequestParam(defaultValue = "ASC") String direction) {
    String dir =
        (sortBy != null && !sortBy.isBlank() && "DESC".equalsIgnoreCase(direction))
            ? "DESC"
            : "ASC";
    int safeSize = Math.max(1, pageSize);
    int offset = Math.max(0, pageNumber) * safeSize;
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
              ORDER BY ca.attr_id %s, cs.cancer_study_identifier ASC
              LIMIT :limit OFFSET :offset
              """
                .formatted(dir)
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
              ORDER BY ca.attr_id %s
              LIMIT :limit OFFSET :offset
              """
                .formatted(dir);
    var spec = jdbcClient.sql(sql).param("limit", safeSize).param("offset", offset);
    if (studyId != null && !studyId.isBlank()) {
      spec.param("studyId", studyId);
    }
    List<ClinicalAttributeDTO> list = spec.query(CLINICAL_ATTRIBUTE_ROW_MAPPER).list();
    return ResponseEntity.ok(list);
  }

  public ResponseEntity<List<ClinicalAttributeDTO>> getAllClinicalAttributes(String studyId) {
    return getAllClinicalAttributes(studyId, 10000000, 0, null, "ASC");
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
    List<ClinicalAttributeDTO> list =
        jdbcClient.sql(sql).param("studyIds", studyIds).query(CLINICAL_ATTRIBUTE_ROW_MAPPER).list();
    return ResponseEntity.ok(list);
  }

  @GetMapping(
      value = "/studies/{studyId}/clinical-attributes",
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<ClinicalAttributeDTO>> getClinicalAttributesByStudy(
      @PathVariable String studyId,
      @RequestParam(defaultValue = "10000000") int pageSize,
      @RequestParam(defaultValue = "0") int pageNumber,
      @RequestParam(required = false) String sortBy,
      @RequestParam(defaultValue = "ASC") String direction) {
    return getAllClinicalAttributes(studyId, pageSize, pageNumber, sortBy, direction);
  }

  public ResponseEntity<List<ClinicalAttributeDTO>> getClinicalAttributesByStudy(String studyId) {
    return getAllClinicalAttributes(studyId, 10000000, 0, null, "ASC");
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
        .query(CLINICAL_ATTRIBUTE_ROW_MAPPER)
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
      @RequestParam(defaultValue = "SUMMARY")
          org.cbioportal.domain.common.ProjectionType projection,
      @RequestParam(defaultValue = "0") int pageNumber,
      @RequestParam(defaultValue = "10000000") int pageSize,
      @RequestParam(required = false) String sortBy,
      @RequestParam(defaultValue = "ASC") String direction) {
    ClinicalDataType type =
        "PATIENT".equalsIgnoreCase(clinicalDataType)
            ? ClinicalDataType.PATIENT
            : ClinicalDataType.SAMPLE;
    List<String> attrIds =
        (attributeId != null && !attributeId.isBlank()) ? List.of(attributeId) : null;
    List<ClinicalData> data =
        switch (projection) {
          case DETAILED ->
              clinicalDataRepository.fetchClinicalDataDetailed(
                  null, attrIds, List.of(studyId), type);
          case ID ->
              clinicalDataRepository.fetchClinicalDataId(null, attrIds, List.of(studyId), type);
          default ->
              clinicalDataRepository.fetchClinicalDataSummary(
                  null, attrIds, List.of(studyId), type);
        };
    List<ClinicalDataDTO> sorted =
        new java.util.ArrayList<>(
            data.stream().map(ClinicalDataMapper.INSTANCE::toClinicalDataDTO).toList());
    sorted.sort(
        java.util.Comparator.comparing(
                ClinicalDataDTO::patientId, java.util.Comparator.nullsLast(String::compareTo))
            .thenComparing(
                ClinicalDataDTO::sampleId, java.util.Comparator.nullsLast(String::compareTo))
            .thenComparing(
                ClinicalDataDTO::clinicalAttributeId,
                java.util.Comparator.nullsLast(String::compareTo)));
    if (sortBy != null && !sortBy.isBlank() && "DESC".equalsIgnoreCase(direction)) {
      java.util.Collections.reverse(sorted);
    }
    int safeSize = Math.max(1, pageSize);
    int fromIndex = Math.min(Math.max(0, pageNumber) * safeSize, sorted.size());
    int toIndex = Math.min(fromIndex + safeSize, sorted.size());
    return ResponseEntity.ok(sorted.subList(fromIndex, toIndex));
  }

  public ResponseEntity<List<ClinicalDataDTO>> getClinicalDataInStudy(
      String studyId, String attributeId, String clinicalDataType, int pageNumber, int pageSize) {
    return getClinicalDataInStudy(
        studyId,
        attributeId,
        clinicalDataType,
        org.cbioportal.domain.common.ProjectionType.SUMMARY,
        pageNumber,
        pageSize,
        null,
        "ASC");
  }

  public record ClinicalDataSingleStudyFilter(List<String> ids, List<String> attributeIds) {}

  @PostMapping(
      value = "/studies/{studyId}/clinical-data/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<ClinicalDataDTO>> fetchClinicalDataInStudy(
      @PathVariable String studyId,
      @RequestParam(required = false, defaultValue = "SAMPLE") String clinicalDataType,
      @RequestBody(required = false) ClinicalDataSingleStudyFilter filter) {
    ClinicalDataType type =
        "PATIENT".equalsIgnoreCase(clinicalDataType)
            ? ClinicalDataType.PATIENT
            : ClinicalDataType.SAMPLE;
    List<String> uniqueIds =
        (filter != null && filter.ids() != null && !filter.ids().isEmpty())
            ? filter.ids().stream().map(id -> studyId + "_" + id).toList()
            : null;
    List<String> attrIds =
        (filter != null && filter.attributeIds() != null && !filter.attributeIds().isEmpty())
            ? filter.attributeIds()
            : null;
    List<ClinicalData> data =
        clinicalDataRepository.fetchClinicalDataSummary(uniqueIds, attrIds, List.of(studyId), type);
    List<ClinicalDataDTO> result =
        data.stream().map(ClinicalDataMapper.INSTANCE::toClinicalDataDTO).toList();
    return ResponseEntity.ok(result);
  }
}
