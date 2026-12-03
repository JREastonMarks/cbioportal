package org.cbioportal.application.rest.vcolumnstore;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.cbioportal.application.rest.mapper.ClinicalDataMapper;
import org.cbioportal.application.rest.response.ClinicalDataDTO;
import org.cbioportal.application.rest.streaming.JsonStreamingResponseUtil;
import org.cbioportal.domain.clinical.ClinicalData;
import org.cbioportal.domain.clinical.ClinicalDataType;
import org.cbioportal.domain.clinical.repository.ClinicalDataRepository;
import org.cbioportal.domain.common.StudyTokenUtils;
import org.cbioportal.domain.studyview.StudyViewFilter;
import org.cbioportal.domain.studyview.StudyViewFilterContext;
import org.cbioportal.domain.studyview.StudyViewFilterSqlBuilder;
import org.cbioportal.domain.studyview.StudyViewService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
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
  private final StudyViewService studyViewService;

  public ColumnStoreClinicalAttributeAndDataController(
      JdbcClient jdbcClient, ClinicalDataRepository clinicalDataRepository) {
    this(jdbcClient, clinicalDataRepository, null);
  }

  @Autowired
  public ColumnStoreClinicalAttributeAndDataController(
      JdbcClient jdbcClient,
      ClinicalDataRepository clinicalDataRepository,
      StudyViewService studyViewService) {
    this.jdbcClient = jdbcClient;
    this.clinicalDataRepository = clinicalDataRepository;
    this.studyViewService = studyViewService;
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
    var spec = jdbcClient.sql(sql);
    if (studyId != null && !studyId.isBlank()) {
      spec.param("studyId", studyId);
    }
    List<ClinicalAttributeDTO> list = spec.query(CLINICAL_ATTRIBUTE_ROW_MAPPER).list();
    return ResponseEntity.ok(list);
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

  private record PagedSampleRow(
      String sampleUniqueId,
      String patientUniqueId,
      String sampleId,
      String patientId,
      String studyId) {}

  @PostMapping(
      value = "/clinical-data-table/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<Map<String, Object>> fetchClinicalDataTable(
      @RequestBody(required = false) StudyViewFilter filter,
      @RequestParam(defaultValue = "500") int pageSize,
      @RequestParam(defaultValue = "0") int pageNumber,
      @RequestParam(defaultValue = "") String searchTerm,
      @RequestParam(required = false) String sortBy,
      @RequestParam(defaultValue = "ASC") String direction) {
    if (filter == null) {
      return emptyClinicalTableResponse();
    }
    List<String> effectiveStudyIds = new ArrayList<>(filter.uniqueStudyIds());
    if (effectiveStudyIds.isEmpty()) {
      return emptyClinicalTableResponse();
    }

    int safePageSize = Math.max(1, pageSize);
    int safePageNumber = Math.max(0, pageNumber);
    int offset = safePageNumber * safePageSize;
    String safeDir = "DESC".equalsIgnoreCase(direction) ? "DESC" : "ASC";

    Map<String, Object> baseParams = new LinkedHashMap<>();
    StringBuilder whereClause =
        new StringBuilder("WHERE sd.cancer_study_identifier IN (:cdt_studyIds)");
    baseParams.put("cdt_studyIds", effectiveStudyIds);

    if (studyViewService != null) {
      StudyViewFilterContext ctx = studyViewService.buildStudyViewFilterContext(filter);
      if (ctx.hasNonStudyCohortFilters()
          || (filter.sampleIdentifiers() != null && !filter.sampleIdentifiers().isEmpty())) {
        whereClause
            .append(" AND ")
            .append(
                StudyViewFilterSqlBuilder.applyUsingSampleId(
                    "sd.sample_unique_id", ctx, baseParams));
      }
    } else if (filter.sampleIdentifiers() != null && !filter.sampleIdentifiers().isEmpty()) {
      List<String> sampleUniqueIds =
          filter.sampleIdentifiers().stream()
              .map(si -> si.studyId() + "_" + si.sampleId())
              .distinct()
              .toList();
      whereClause.append(" AND sd.sample_unique_id IN (:cdt_sampleUniqueIds)");
      baseParams.put("cdt_sampleUniqueIds", sampleUniqueIds);
    }

    if (searchTerm != null && !searchTerm.isBlank()) {
      baseParams.put("cdt_searchTerm", searchTerm.trim());
      whereClause.append(
          """
           AND (
              positionCaseInsensitive(sd.sample_stable_id, :cdt_searchTerm) > 0
              OR positionCaseInsensitive(sd.patient_stable_id, :cdt_searchTerm) > 0
              OR sd.sample_unique_id IN (
                  SELECT sample_unique_id
                  FROM clinical_data_derived
                  WHERE cancer_study_identifier IN (:cdt_studyIds)
                    AND positionCaseInsensitive(attribute_value, :cdt_searchTerm) > 0
              )
              OR sd.patient_unique_id IN (
                  SELECT patient_unique_id
                  FROM clinical_data_derived
                  WHERE cancer_study_identifier IN (:cdt_studyIds)
                    AND type = 'patient'
                    AND positionCaseInsensitive(attribute_value, :cdt_searchTerm) > 0
              )
          )
          """);
    }

    long totalCount =
        jdbcClient
            .sql("SELECT COUNT(*) FROM sample_derived sd " + whereClause)
            .params(baseParams)
            .query((rs, rowNum) -> rs.getLong(1))
            .single();

    if (totalCount == 0 || offset >= totalCount) {
      HttpHeaders headers = new HttpHeaders();
      headers.add(JsonStreamingResponseUtil.TOTAL_COUNT_HEADER, String.valueOf(totalCount));
      return new ResponseEntity<>(
          Map.of("byUniqueSampleKey", Collections.emptyMap()), headers, HttpStatus.OK);
    }

    Map<String, Object> pageParams = new LinkedHashMap<>(baseParams);
    pageParams.put("cdt_limit", safePageSize);
    pageParams.put("cdt_offset", offset);

    StringBuilder pageSql =
        new StringBuilder(
            """
            SELECT
                sd.sample_unique_id,
                sd.patient_unique_id,
                sd.sample_stable_id,
                sd.patient_stable_id,
                sd.cancer_study_identifier
            FROM sample_derived sd
            """);

    String orderByClause;
    if (sortBy == null || sortBy.isBlank() || "sampleId".equalsIgnoreCase(sortBy)) {
      orderByClause = " ORDER BY sd.sample_stable_id " + safeDir + ", sd.sample_unique_id ASC";
    } else if ("patientId".equalsIgnoreCase(sortBy)) {
      orderByClause =
          " ORDER BY sd.patient_stable_id "
              + safeDir
              + ", sd.sample_stable_id ASC, sd.sample_unique_id ASC";
    } else if ("studyId".equalsIgnoreCase(sortBy)) {
      orderByClause =
          " ORDER BY sd.cancer_study_identifier "
              + safeDir
              + ", sd.sample_stable_id ASC, sd.sample_unique_id ASC";
    } else {
      pageParams.put("cdt_sortAttrId", sortBy);
      pageSql.append(
          """
          LEFT JOIN (
              SELECT
                  sample_unique_id,
                  any(attribute_value) AS sort_str,
                  any(attribute_value_num) AS sort_num
              FROM clinical_data_derived
              WHERE cancer_study_identifier IN (:cdt_studyIds)
                AND attribute_name = :cdt_sortAttrId
                AND type = 'sample'
              GROUP BY sample_unique_id
          ) sort_s ON sd.sample_unique_id = sort_s.sample_unique_id
          LEFT JOIN (
              SELECT
                  patient_unique_id,
                  any(attribute_value) AS sort_str,
                  any(attribute_value_num) AS sort_num
              FROM clinical_data_derived
              WHERE cancer_study_identifier IN (:cdt_studyIds)
                AND attribute_name = :cdt_sortAttrId
                AND type = 'patient'
              GROUP BY patient_unique_id
          ) sort_p ON sd.patient_unique_id = sort_p.patient_unique_id
          """);
      orderByClause =
          " ORDER BY coalesce(sort_s.sort_num, sort_p.sort_num) "
              + safeDir
              + " NULLS LAST, coalesce(sort_s.sort_str, sort_p.sort_str) "
              + safeDir
              + " NULLS LAST, sd.sample_unique_id ASC";
    }

    pageSql
        .append(whereClause)
        .append(orderByClause)
        .append(" LIMIT :cdt_limit OFFSET :cdt_offset");

    List<PagedSampleRow> pageSamples =
        jdbcClient
            .sql(pageSql.toString())
            .params(pageParams)
            .query(
                (rs, rowNum) ->
                    new PagedSampleRow(
                        rs.getString(1),
                        rs.getString(2),
                        rs.getString(3),
                        rs.getString(4),
                        rs.getString(5)))
            .list();

    if (pageSamples.isEmpty()) {
      HttpHeaders headers = new HttpHeaders();
      headers.add(JsonStreamingResponseUtil.TOTAL_COUNT_HEADER, String.valueOf(totalCount));
      return new ResponseEntity<>(
          Map.of("byUniqueSampleKey", Collections.emptyMap()), headers, HttpStatus.OK);
    }

    List<String> pageSampleUniqueIds = new ArrayList<>(pageSamples.size());
    Set<String> pagePatientUniqueIdsSet = new LinkedHashSet<>();
    Set<String> pageStudyIdsSet = new LinkedHashSet<>();
    Map<String, List<ClinicalDataDTO>> bySampleKey = new LinkedHashMap<>();
    Map<String, String> sampleKeyToPatientKey = new LinkedHashMap<>();

    for (PagedSampleRow row : pageSamples) {
      pageSampleUniqueIds.add(row.sampleUniqueId());
      if (row.patientUniqueId() != null) {
        pagePatientUniqueIdsSet.add(row.patientUniqueId());
      }
      pageStudyIdsSet.add(row.studyId());
      String uniqueSampleKey = StudyTokenUtils.calculateBase64(row.sampleId(), row.studyId());
      bySampleKey.put(uniqueSampleKey, new ArrayList<>());
      sampleKeyToPatientKey.put(uniqueSampleKey, row.studyId() + ":" + row.patientId());
    }

    List<String> pageStudyIds = new ArrayList<>(pageStudyIdsSet);
    List<ClinicalData> sampleData =
        clinicalDataRepository.fetchClinicalDataSummary(
            pageSampleUniqueIds, null, pageStudyIds, ClinicalDataType.SAMPLE);
    List<ClinicalData> patientData =
        pagePatientUniqueIdsSet.isEmpty()
            ? List.of()
            : clinicalDataRepository.fetchClinicalDataSummary(
                new ArrayList<>(pagePatientUniqueIdsSet),
                null,
                pageStudyIds,
                ClinicalDataType.PATIENT);

    Map<String, List<ClinicalDataDTO>> patientByKey = new LinkedHashMap<>();
    for (ClinicalData cd : patientData) {
      ClinicalDataDTO dto = ClinicalDataMapper.INSTANCE.toClinicalDataDTO(cd);
      patientByKey
          .computeIfAbsent(dto.studyId() + ":" + dto.patientId(), k -> new ArrayList<>())
          .add(dto);
    }

    for (ClinicalData cd : sampleData) {
      ClinicalDataDTO dto = ClinicalDataMapper.INSTANCE.toClinicalDataDTO(cd);
      if (dto.uniqueSampleKey() == null) {
        continue;
      }
      List<ClinicalDataDTO> bucket = bySampleKey.get(dto.uniqueSampleKey());
      if (bucket != null) {
        bucket.add(dto);
      }
    }

    for (var entry : bySampleKey.entrySet()) {
      String pKey = sampleKeyToPatientKey.get(entry.getKey());
      List<ClinicalDataDTO> pRows = patientByKey.get(pKey);
      if (pRows != null) {
        entry.getValue().addAll(pRows);
      }
    }

    HttpHeaders headers = new HttpHeaders();
    headers.add(JsonStreamingResponseUtil.TOTAL_COUNT_HEADER, String.valueOf(totalCount));
    return new ResponseEntity<>(Map.of("byUniqueSampleKey", bySampleKey), headers, HttpStatus.OK);
  }

  private static ResponseEntity<Map<String, Object>> emptyClinicalTableResponse() {
    HttpHeaders headers = new HttpHeaders();
    headers.add(JsonStreamingResponseUtil.TOTAL_COUNT_HEADER, "0");
    return new ResponseEntity<>(
        Map.of("byUniqueSampleKey", Collections.emptyMap()), headers, HttpStatus.OK);
  }
}
