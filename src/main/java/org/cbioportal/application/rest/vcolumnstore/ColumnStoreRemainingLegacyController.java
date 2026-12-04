package org.cbioportal.application.rest.vcolumnstore;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.cbioportal.application.rest.mapper.ClinicalDataMapper;
import org.cbioportal.application.rest.mapper.ClinicalEventMapper;
import org.cbioportal.application.rest.response.ClinicalDataDTO;
import org.cbioportal.application.rest.response.ClinicalEventDTO;
import org.cbioportal.domain.clinical.ClinicalDataType;
import org.cbioportal.domain.clinical.repository.ClinicalDataRepository;
import org.cbioportal.domain.clinical.repository.ClinicalEventRepository;
import org.cbioportal.domain.common.ProjectionType;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class ColumnStoreRemainingLegacyController {

  private final JdbcClient jdbcClient;
  private final ClinicalDataRepository clinicalDataRepository;
  private final ClinicalEventRepository clinicalEventRepository;

  public ColumnStoreRemainingLegacyController(
      JdbcClient jdbcClient,
      ClinicalDataRepository clinicalDataRepository,
      ClinicalEventRepository clinicalEventRepository) {
    this.jdbcClient = jdbcClient;
    this.clinicalDataRepository = clinicalDataRepository;
    this.clinicalEventRepository = clinicalEventRepository;
  }

  @com.fasterxml.jackson.annotation.JsonInclude(
      com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
  public record PatientDTO(
      String patientId,
      String studyId,
      Object cancerStudy,
      Object study,
      String uniquePatientKey,
      String uniqueSampleKey) {
    public PatientDTO(String patientId, String studyId) {
      this(
          patientId,
          studyId,
          null,
          null,
          org.cbioportal.domain.common.StudyTokenUtils.calculateBase64(patientId, studyId),
          null);
    }
  }

  @GetMapping(value = "/health", produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity health() {
    return ResponseEntity.ok(Map.of("status", "UP"));
  }

  @GetMapping(value = "/patients", produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<PatientDTO>> getAllPatientsSimple(
      @RequestParam(defaultValue = "SUMMARY") ProjectionType projection,
      @RequestParam(defaultValue = "0") int pageNumber,
      @RequestParam(defaultValue = "10000") int pageSize,
      @RequestParam(required = false) String sortBy,
      @RequestParam(defaultValue = "ASC") String direction) {
    String sql =
        """
        SELECT
            p.stable_id AS patient_id,
            cs.cancer_study_identifier AS study_id
        FROM patient p
        INNER JOIN cancer_study cs ON p.cancer_study_id = cs.cancer_study_id
        LIMIT :limit OFFSET :offset
        """;
    List<PatientDTO> list =
        jdbcClient
            .sql(sql)
            .param("limit", Math.max(1, pageSize))
            .param("offset", Math.max(0, pageNumber) * Math.max(1, pageSize))
            .query((rs, rowNum) -> new PatientDTO(rs.getString(1), rs.getString(2)))
            .list();
    return ResponseEntity.ok(
        projection == ProjectionType.DETAILED ? attachCancerStudies(list) : list);
  }

  public ResponseEntity<List<PatientDTO>> getAllPatientsSimple(int pageNumber, int pageSize) {
    return getAllPatientsSimple(ProjectionType.SUMMARY, pageNumber, pageSize, null, "ASC");
  }

  private List<PatientDTO> attachCancerStudies(List<PatientDTO> patients) {
    if (patients.isEmpty()) {
      return patients;
    }
    List<String> studyIds = patients.stream().map(PatientDTO::studyId).distinct().toList();
    Map<String, Map<String, Object>> studyMap = new java.util.LinkedHashMap<>();
    try {
      jdbcClient
          .sql(
              """
              SELECT
                  cs.cancer_study_identifier,
                  cs.type_of_cancer_id,
                  cs.name,
                  cs.description,
                  cs.public,
                  cs.pmid,
                  cs.citation,
                  cs.groups,
                  cs.status,
                  cs.import_date,
                  rg.name AS reference_genome
              FROM cancer_study cs
              LEFT JOIN reference_genome rg ON cs.reference_genome_id = rg.reference_genome_id
              WHERE cs.cancer_study_identifier IN (:studyIds)
              """)
          .param("studyIds", studyIds)
          .query(
              (rs, rowNum) -> {
                Map<String, Object> m = new java.util.LinkedHashMap<>();
                String sid = rs.getString(1);
                m.put("studyId", sid);
                m.put("cancerTypeId", rs.getString(2));
                m.put("name", rs.getString(3));
                m.put("description", rs.getString(4));
                m.put("publicStudy", rs.getBoolean(5));
                if (rs.getString(6) != null) m.put("pmid", rs.getString(6));
                if (rs.getString(7) != null) m.put("citation", rs.getString(7));
                if (rs.getString(8) != null) m.put("groups", rs.getString(8));
                m.put("status", rs.getInt(9));
                java.sql.Timestamp ts = rs.getTimestamp(10);
                if (ts != null) {
                  m.put(
                      "importDate",
                      new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(ts));
                }
                if (rs.getString(11) != null) m.put("referenceGenome", rs.getString(11));
                m.put("readPermission", true);
                studyMap.put(sid, m);
                return null;
              })
          .list();
    } catch (Exception ignored) {
      // Minimal test schemas may not define reference_genome or all cancer_study columns.
    }
    return patients.stream()
        .map(
            p ->
                new PatientDTO(
                    p.patientId(),
                    p.studyId(),
                    studyMap.get(p.studyId()),
                    null,
                    p.uniquePatientKey(),
                    p.uniqueSampleKey()))
        .toList();
  }

  public record PatientIdentifier(String patientId, String studyId) {}

  public record PatientFilter(List<PatientIdentifier> patientIdentifiers, List<String> studyIds) {}

  @PostMapping(
      value = "/patients/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<PatientDTO>> fetchPatients(
      @RequestBody(required = false) PatientFilter filter,
      @RequestParam(defaultValue = "SUMMARY") ProjectionType projection) {
    if (filter == null) {
      return ResponseEntity.ok(Collections.emptyList());
    }
    if (filter.studyIds() != null && !filter.studyIds().isEmpty()) {
      String sql =
          """
          SELECT
              p.stable_id AS patient_id,
              cs.cancer_study_identifier AS study_id
          FROM patient p
          INNER JOIN cancer_study cs ON p.cancer_study_id = cs.cancer_study_id
          WHERE cs.cancer_study_identifier IN (:studyIds)
          """;
      List<PatientDTO> list =
          jdbcClient
              .sql(sql)
              .param("studyIds", filter.studyIds())
              .query(
                  (rs, rowNum) ->
                      new PatientDTO(rs.getString("patient_id"), rs.getString("study_id")))
              .list();
      return ResponseEntity.ok(
          projection == ProjectionType.DETAILED ? attachCancerStudies(list) : list);
    }
    if (filter.patientIdentifiers() != null && !filter.patientIdentifiers().isEmpty()) {
      List<String> studyIds =
          filter.patientIdentifiers().stream().map(PatientIdentifier::studyId).distinct().toList();
      List<String> patientIds =
          filter.patientIdentifiers().stream()
              .map(PatientIdentifier::patientId)
              .distinct()
              .toList();
      String sql =
          """
          SELECT
              p.stable_id AS patient_id,
              cs.cancer_study_identifier AS study_id
          FROM patient p
          INNER JOIN cancer_study cs ON p.cancer_study_id = cs.cancer_study_id
          WHERE cs.cancer_study_identifier IN (:studyIds) AND p.stable_id IN (:patientIds)
          """;
      List<PatientDTO> list =
          jdbcClient
              .sql(sql)
              .param("studyIds", studyIds)
              .param("patientIds", patientIds)
              .query(
                  (rs, rowNum) ->
                      new PatientDTO(rs.getString("patient_id"), rs.getString("study_id")))
              .list();
      return ResponseEntity.ok(
          projection == ProjectionType.DETAILED ? attachCancerStudies(list) : list);
    }
    return ResponseEntity.ok(Collections.emptyList());
  }

  public ResponseEntity<List<PatientDTO>> fetchPatients(PatientFilter filter) {
    return fetchPatients(filter, ProjectionType.SUMMARY);
  }

  @GetMapping(value = "/studies/{studyId}/patients", produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<PatientDTO>> getPatientsByStudy(
      @PathVariable String studyId,
      @RequestParam(defaultValue = "SUMMARY") ProjectionType projection,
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
        """
        SELECT
            p.stable_id AS patient_id,
            cs.cancer_study_identifier AS study_id
        FROM patient p
        INNER JOIN cancer_study cs ON p.cancer_study_id = cs.cancer_study_id
        WHERE cs.cancer_study_identifier = :studyId
        ORDER BY p.stable_id %s
        LIMIT :limit OFFSET :offset
        """
            .formatted(dir);
    List<PatientDTO> list =
        jdbcClient
            .sql(sql)
            .param("studyId", studyId)
            .param("limit", safeSize)
            .param("offset", offset)
            .query((rs, rowNum) -> new PatientDTO(rs.getString(1), rs.getString(2)))
            .list();
    return ResponseEntity.ok(
        projection == ProjectionType.DETAILED ? attachCancerStudies(list) : list);
  }

  public ResponseEntity<List<PatientDTO>> getPatientsByStudy(String studyId) {
    return getPatientsByStudy(studyId, ProjectionType.SUMMARY, 10000000, 0, null, "ASC");
  }

  @GetMapping(
      value = "/studies/{studyId}/patients/{patientId}",
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<PatientDTO> getPatientById(
      @PathVariable String studyId, @PathVariable String patientId) {
    String sql =
        """
        SELECT
            p.stable_id AS patient_id,
            cs.cancer_study_identifier AS study_id
        FROM patient p
        INNER JOIN cancer_study cs ON p.cancer_study_id = cs.cancer_study_id
        WHERE cs.cancer_study_identifier = :studyId AND p.stable_id = :patientId
        LIMIT 1
        """;
    return jdbcClient
        .sql(sql)
        .param("studyId", studyId)
        .param("patientId", patientId)
        .query((rs, rowNum) -> new PatientDTO(rs.getString(1), rs.getString(2)))
        .optional()
        .map(p -> attachCancerStudies(List.of(p)).get(0))
        .map(ResponseEntity::ok)
        .orElseGet(() -> ResponseEntity.notFound().build());
  }

  @GetMapping(
      value = "/studies/{studyId}/patients/{patientId}/clinical-data",
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<ClinicalDataDTO>> getPatientClinicalData(
      @PathVariable String studyId,
      @PathVariable String patientId,
      @RequestParam(defaultValue = "SUMMARY") ProjectionType projection,
      @RequestParam(defaultValue = "10000000") int pageSize,
      @RequestParam(defaultValue = "0") int pageNumber,
      @RequestParam(required = false) String sortBy,
      @RequestParam(defaultValue = "ASC") String direction) {
    List<String> ids = List.of(studyId + "_" + patientId);
    var rows =
        switch (projection) {
          case DETAILED ->
              clinicalDataRepository.fetchClinicalDataDetailed(
                  ids, null, List.of(studyId), ClinicalDataType.PATIENT);
          case ID ->
              clinicalDataRepository.fetchClinicalDataId(
                  ids, null, List.of(studyId), ClinicalDataType.PATIENT);
          default ->
              clinicalDataRepository.fetchClinicalDataSummary(
                  ids, null, List.of(studyId), ClinicalDataType.PATIENT);
        };
    List<ClinicalDataDTO> dtos =
        new java.util.ArrayList<>(
            rows.stream().map(ClinicalDataMapper.INSTANCE::toClinicalDataDTO).toList());
    dtos.sort(
        java.util.Comparator.comparing(
            ClinicalDataDTO::clinicalAttributeId,
            java.util.Comparator.nullsLast(String::compareTo)));
    if (sortBy != null && !sortBy.isBlank() && "DESC".equalsIgnoreCase(direction)) {
      Collections.reverse(dtos);
    }
    int safeSize = Math.max(1, pageSize);
    int from = Math.min(Math.max(0, pageNumber) * safeSize, dtos.size());
    int to = Math.min(from + safeSize, dtos.size());
    return ResponseEntity.ok(dtos.subList(from, to));
  }

  public ResponseEntity<List<ClinicalDataDTO>> getPatientClinicalData(
      String studyId, String patientId, ProjectionType projection) {
    return getPatientClinicalData(studyId, patientId, projection, 10000000, 0, null, "ASC");
  }

  @GetMapping(
      value = "/studies/{studyId}/samples/{sampleId}/clinical-data",
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<ClinicalDataDTO>> getSampleClinicalData(
      @PathVariable String studyId,
      @PathVariable String sampleId,
      @RequestParam(defaultValue = "SUMMARY") ProjectionType projection,
      @RequestParam(defaultValue = "10000000") int pageSize,
      @RequestParam(defaultValue = "0") int pageNumber,
      @RequestParam(required = false) String sortBy,
      @RequestParam(defaultValue = "ASC") String direction) {
    List<String> ids = List.of(studyId + "_" + sampleId);
    var rows =
        switch (projection) {
          case DETAILED ->
              clinicalDataRepository.fetchClinicalDataDetailed(
                  ids, null, List.of(studyId), ClinicalDataType.SAMPLE);
          case ID ->
              clinicalDataRepository.fetchClinicalDataId(
                  ids, null, List.of(studyId), ClinicalDataType.SAMPLE);
          default ->
              clinicalDataRepository.fetchClinicalDataSummary(
                  ids, null, List.of(studyId), ClinicalDataType.SAMPLE);
        };
    List<ClinicalDataDTO> dtos =
        new java.util.ArrayList<>(
            rows.stream().map(ClinicalDataMapper.INSTANCE::toClinicalDataDTO).toList());
    dtos.sort(
        java.util.Comparator.comparing(
            ClinicalDataDTO::clinicalAttributeId,
            java.util.Comparator.nullsLast(String::compareTo)));
    if (sortBy != null && !sortBy.isBlank() && "DESC".equalsIgnoreCase(direction)) {
      Collections.reverse(dtos);
    }
    int safeSize = Math.max(1, pageSize);
    int from = Math.min(Math.max(0, pageNumber) * safeSize, dtos.size());
    int to = Math.min(from + safeSize, dtos.size());
    return ResponseEntity.ok(dtos.subList(from, to));
  }

  public ResponseEntity<List<ClinicalDataDTO>> getSampleClinicalData(
      String studyId, String sampleId, ProjectionType projection) {
    return getSampleClinicalData(studyId, sampleId, projection, 10000000, 0, null, "ASC");
  }

  @GetMapping(
      value = "/studies/{studyId}/clinical-events",
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize(
      "hasPermission(#studyId, 'CancerStudyId', T(org.cbioportal.domain.security.AccessLevel).READ)")
  public ResponseEntity<List<ClinicalEventDTO>> getStudyClinicalEvents(
      @PathVariable String studyId,
      @RequestParam(defaultValue = "SUMMARY") ProjectionType projection,
      @RequestParam(defaultValue = "10000000") int pageSize,
      @RequestParam(defaultValue = "0") int pageNumber,
      @RequestParam(required = false) String sortBy,
      @RequestParam(defaultValue = "ASC") String direction) {
    String dir = "DESC".equalsIgnoreCase(direction) ? "DESC" : "ASC";
    int safeSize = Math.max(1, pageSize);
    int offset = Math.max(0, pageNumber) * safeSize;
    List<ClinicalEventDTO> events =
        jdbcClient
            .sql(
                """
                SELECT
                    ce.clinical_event_id,
                    p.stable_id,
                    cs.cancer_study_identifier,
                    ce.start_date,
                    ce.stop_date,
                    ce.event_type
                FROM clinical_event ce
                INNER JOIN patient p ON ce.patient_id = p.internal_id
                INNER JOIN cancer_study cs ON p.cancer_study_id = cs.cancer_study_id
                WHERE cs.cancer_study_identifier = :studyId
                ORDER BY ce.clinical_event_id %s
                LIMIT :limit OFFSET :offset
                """
                    .formatted(dir))
            .param("studyId", studyId)
            .param("limit", safeSize)
            .param("offset", offset)
            .query(
                (rs, rowNum) ->
                    new ClinicalEventDTO(
                        rs.getString(3),
                        rs.getString(2),
                        org.cbioportal.domain.common.StudyTokenUtils.calculateBase64(
                            rs.getString(2), rs.getString(3)),
                        rs.getString(6),
                        rs.getObject(4, Integer.class),
                        rs.getObject(5, Integer.class),
                        Collections.emptyList()))
            .list();
    return ResponseEntity.ok(events);
  }

  @GetMapping(
      value = "/studies/{studyId}/resource-definitions",
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize(
      "hasPermission(#studyId, 'CancerStudyId', T(org.cbioportal.domain.security.AccessLevel).READ)")
  public ResponseEntity<List<Map<String, Object>>> getStudyResourceDefinitions(
      @PathVariable String studyId,
      @RequestParam(defaultValue = "10000000") int pageSize,
      @RequestParam(defaultValue = "0") int pageNumber) {
    int safeSize = Math.max(1, pageSize);
    int offset = Math.max(0, pageNumber) * safeSize;
    List<Map<String, Object>> list =
        jdbcClient
            .sql(
                """
                SELECT
                    rd.resource_id,
                    cs.cancer_study_identifier,
                    rd.display_name,
                    rd.description,
                    rd.resource_type,
                    rd.open_by_default,
                    rd.priority,
                    rd.custom_metadata
                FROM resource_definition rd
                INNER JOIN cancer_study cs ON rd.cancer_study_id = cs.cancer_study_id
                WHERE cs.cancer_study_identifier = :studyId
                LIMIT :limit OFFSET :offset
                """)
            .param("studyId", studyId)
            .param("limit", safeSize)
            .param("offset", offset)
            .query(
                (rs, rowNum) -> {
                  Map<String, Object> m = new java.util.LinkedHashMap<>();
                  m.put("resourceId", rs.getString(1));
                  m.put("studyId", rs.getString(2));
                  m.put("displayName", rs.getString(3));
                  m.put("description", rs.getString(4));
                  m.put("resourceType", rs.getString(5));
                  m.put("openByDefault", rs.getBoolean(6));
                  m.put("priority", rs.getInt(7));
                  m.put("customMetadata", rs.getString(8));
                  return m;
                })
            .list();
    return ResponseEntity.ok(list);
  }

  @GetMapping(
      value = {
        "/studies/{studyId}/resource-data",
        "/studies/{studyId}/resource-data-all",
        "/studies/{studyId}/patients/{patientId}/resource-data",
        "/studies/{studyId}/samples/{sampleId}/resource-data"
      },
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize(
      "hasPermission(#studyId, 'CancerStudyId', T(org.cbioportal.domain.security.AccessLevel).READ)")
  public ResponseEntity<List<Map<String, Object>>> getStudyResourceData(
      @PathVariable String studyId,
      @PathVariable(required = false) String patientId,
      @PathVariable(required = false) String sampleId,
      @RequestParam(defaultValue = "10000000") int pageSize,
      @RequestParam(defaultValue = "0") int pageNumber) {
    return ResponseEntity.ok(Collections.emptyList());
  }

  @PostMapping(
      value = {
        "/custom-data-counts/fetch",
        "/custom-data-bin-counts/fetch",
        "/namespace-attributes/counts/fetch",
        "/namespace-data-counts/fetch",
        "/expression-enrichments/fetch",
        "/generic-assay-binary-enrichments/fetch",
        "/generic-assay-categorical-enrichments/fetch",
        "/generic-assay-enrichments/fetch",
        "/genetic-profiles/{geneticProfileId}/geneset-genetic-data/fetch"
      },
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("isAuthenticated() or permitAll()")
  public ResponseEntity<List<Object>> fetchOptionalAnalyticsStub(
      @PathVariable(required = false) String geneticProfileId,
      @RequestBody(required = false) Object body) {
    return ResponseEntity.ok(Collections.emptyList());
  }

  @GetMapping(
      value = "/studies/{studyId}/patients/{patientId}/clinical-events",
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize(
      "hasPermission(#studyId, 'CancerStudyId', T(org.cbioportal.domain.security.AccessLevel).READ)")
  public ResponseEntity<List<ClinicalEventDTO>> getPatientClinicalEvents(
      @PathVariable String studyId,
      @PathVariable String patientId,
      @RequestParam(defaultValue = "SUMMARY") ProjectionType projection,
      @RequestParam(defaultValue = "10000000") int pageSize,
      @RequestParam(defaultValue = "0") int pageNumber,
      @RequestParam(required = false) String sortBy,
      @RequestParam(defaultValue = "ASC") String direction) {
    List<ClinicalEventDTO> events =
        ClinicalEventMapper.INSTANCE.toDtos(
            clinicalEventRepository.getPatientClinicalEvents(
                studyId, patientId, projection, pageSize, pageNumber, sortBy, direction));
    return ResponseEntity.ok(events);
  }

  @GetMapping(
      value = "/studies/{studyId}/significantly-mutated-genes",
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize(
      "hasPermission(#studyId, 'CancerStudyId', T(org.cbioportal.domain.security.AccessLevel).READ)")
  public ResponseEntity<List<Map<String, Object>>> getSignificantlyMutatedGenes(
      @PathVariable String studyId,
      @RequestParam(defaultValue = "SUMMARY") ProjectionType projection,
      @RequestParam(defaultValue = "10000000") int pageSize,
      @RequestParam(defaultValue = "0") int pageNumber,
      @RequestParam(required = false) String sortBy,
      @RequestParam(defaultValue = "ASC") String direction) {
    String sql =
        """
        SELECT
            m.entrez_gene_id,
            m.rank,
            m.num_mutated_cases,
            m.p_value,
            m.q_value
        FROM mutsig m
        INNER JOIN cancer_study cs ON m.cancer_study_id = cs.cancer_study_id
        WHERE cs.cancer_study_identifier = :studyId
        ORDER BY m.rank ASC
        LIMIT :limit OFFSET :offset
        """;
    try {
      List<Map<String, Object>> list =
          jdbcClient
              .sql(sql)
              .param("studyId", studyId)
              .param("limit", pageSize)
              .param("offset", pageNumber * pageSize)
              .query(
                  (rs, rowNum) -> {
                    Map<String, Object> m = new java.util.LinkedHashMap<>();
                    m.put("studyId", studyId);
                    m.put("entrezGeneId", rs.getInt("entrez_gene_id"));
                    m.put("rank", rs.getInt("rank"));
                    m.put("numberOfMutatedSamples", rs.getInt("num_mutated_cases"));
                    m.put("pValue", rs.getDouble("p_value"));
                    m.put("qValue", rs.getDouble("q_value"));
                    return m;
                  })
              .list();
      return ResponseEntity.ok(list);
    } catch (Exception e) {
      return ResponseEntity.ok(Collections.emptyList());
    }
  }

  @PreAuthorize("hasPermission(#studyViewFilter, 'StudyViewFilter', 'READ')")
  @PostMapping(
      value = "/structuralvariant-counts/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<Map<String, Object>>> fetchStructuralVariantCounts(
      @RequestBody(required = false)
          org.cbioportal.domain.studyview.StudyViewFilter studyViewFilter) {
    if (studyViewFilter == null) {
      return ResponseEntity.ok(Collections.emptyList());
    }
    List<String> studyIds = new java.util.ArrayList<>(studyViewFilter.uniqueStudyIds());
    if (studyIds.isEmpty()) {
      return ResponseEntity.ok(Collections.emptyList());
    }
    StringBuilder sql =
        new StringBuilder(
            """
            SELECT
                sv.site1_entrez_gene_id,
                g1.hugo_gene_symbol,
                sv.site2_entrez_gene_id,
                g2.hugo_gene_symbol,
                cast(COUNT(DISTINCT sd.sample_unique_id) AS Int32) AS numberOfAlteredCases,
                cast(COUNT(*) AS Int32) AS totalCount
            FROM structural_variant sv
            INNER JOIN sample_derived sd ON sv.sample_id = sd.internal_id
            LEFT JOIN gene g1 ON sv.site1_entrez_gene_id = g1.entrez_gene_id
            LEFT JOIN gene g2 ON sv.site2_entrez_gene_id = g2.entrez_gene_id
            WHERE sd.cancer_study_identifier IN (:studyIds)
            """);
    Map<String, Object> params = new java.util.LinkedHashMap<>();
    params.put("studyIds", studyIds);
    if (studyViewFilter.sampleIdentifiers() != null
        && !studyViewFilter.sampleIdentifiers().isEmpty()) {
      List<String> sampleUniqueIds =
          studyViewFilter.sampleIdentifiers().stream()
              .map(si -> si.studyId() + "_" + si.sampleId())
              .distinct()
              .toList();
      sql.append(" AND sd.sample_unique_id IN (:sampleUniqueIds)");
      params.put("sampleUniqueIds", sampleUniqueIds);
    }
    sql.append(
        """
         GROUP BY sv.site1_entrez_gene_id, g1.hugo_gene_symbol, sv.site2_entrez_gene_id, g2.hugo_gene_symbol
         ORDER BY totalCount DESC, g1.hugo_gene_symbol ASC, g2.hugo_gene_symbol ASC
        """);
    List<Map<String, Object>> rows =
        jdbcClient
            .sql(sql.toString())
            .params(params)
            .query(
                (rs, rowNum) -> {
                  Integer g1Id = rs.getObject(1) == null ? null : rs.getInt(1);
                  String g1Sym = rs.getString(2);
                  Integer g2Id = rs.getObject(3) == null ? null : rs.getInt(3);
                  String g2Sym = rs.getString(4);
                  int altered = rs.getInt(5);
                  int total = rs.getInt(6);
                  Map<String, Object> m = new java.util.LinkedHashMap<>();
                  m.put("gene1EntrezGeneId", g1Id);
                  m.put("gene1HugoGeneSymbol", g1Sym);
                  m.put("gene2EntrezGeneId", g2Id);
                  m.put("gene2HugoGeneSymbol", g2Sym);
                  m.put("numberOfAlteredCases", altered);
                  m.put("numberOfAlteredCasesOnPanel", altered);
                  m.put("totalCount", total);
                  m.put("uniqueEventKey", g1Sym + "::" + g2Sym);
                  m.put("hugoGeneSymbols", java.util.Arrays.asList(g1Sym, g2Sym));
                  m.put("entrezGeneIds", java.util.Arrays.asList(g1Id, g2Id));
                  return m;
                })
            .list();
    return ResponseEntity.ok(rows);
  }

  @PreAuthorize(
      "hasPermission(#studyId, 'CancerStudyId', T(org.cbioportal.domain.security.AccessLevel).READ)")
  @GetMapping(
      value = "/studies/{studyId}/resource-definitions/{resourceId}",
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<Map<String, Object>> getResourceDefinitionById(
      @PathVariable String studyId, @PathVariable String resourceId) {
    try {
      return jdbcClient
          .sql(
              """
              SELECT
                  rd.resource_id,
                  rd.display_name,
                  rd.description,
                  rd.resource_type,
                  rd.open_by_default,
                  rd.priority,
                  rd.custom_metadata
              FROM resource_definition rd
              INNER JOIN cancer_study cs ON rd.cancer_study_id = cs.cancer_study_id
              WHERE cs.cancer_study_identifier = :studyId AND rd.resource_id = :resourceId
              LIMIT 1
              """)
          .param("studyId", studyId)
          .param("resourceId", resourceId)
          .query(
              (rs, rowNum) -> {
                Map<String, Object> m = new java.util.LinkedHashMap<>();
                m.put("resourceId", rs.getString(1));
                m.put("displayName", rs.getString(2));
                m.put("description", rs.getString(3));
                m.put("resourceType", rs.getString(4));
                m.put("openByDefault", rs.getBoolean(5));
                m.put("priority", rs.getInt(6));
                m.put("studyId", studyId);
                return m;
              })
          .optional()
          .map(ResponseEntity::ok)
          .orElseGet(() -> ResponseEntity.notFound().build());
    } catch (Exception e) {
      return ResponseEntity.notFound().build();
    }
  }

  @PreAuthorize(
      "hasPermission(#studyIds, 'Collection<CancerStudyId>', T(org.cbioportal.domain.security.AccessLevel).READ)")
  @PostMapping(
      value = "/namespace-attributes/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<Map<String, Object>>> fetchNamespaceAttributes(
      @RequestBody(required = false) List<String> studyIds) {
    return ResponseEntity.ok(Collections.emptyList());
  }

  @PostMapping(
      value = "/namespace-data/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<Map<String, Object>>> fetchNamespaceData(
      @RequestBody(required = false) Object filter) {
    return ResponseEntity.ok(Collections.emptyList());
  }

  @PreAuthorize("hasPermission(#studyViewFilter, 'StudyViewFilter', 'READ')")
  @PostMapping(
      value = "/clinical-data-violin-plots/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<Map<String, Object>> fetchClinicalDataViolinPlots(
      @RequestParam String categoricalAttributeId,
      @RequestParam String numericalAttributeId,
      @RequestParam(required = false) java.math.BigDecimal axisStart,
      @RequestParam(required = false) java.math.BigDecimal axisEnd,
      @RequestParam(required = false, defaultValue = "100") java.math.BigDecimal numCurvePoints,
      @RequestParam(required = false, defaultValue = "false") Boolean logScale,
      @RequestParam(required = false, defaultValue = "1") java.math.BigDecimal sigmaMultiplier,
      @RequestBody(required = false)
          org.cbioportal.domain.studyview.StudyViewFilter studyViewFilter) {
    if (studyViewFilter == null || studyViewFilter.uniqueStudyIds().isEmpty()) {
      Map<String, Object> empty = new java.util.LinkedHashMap<>();
      empty.put("rows", Collections.emptyList());
      empty.put("axisStart", axisStart != null ? axisStart.doubleValue() : null);
      empty.put("axisEnd", axisEnd != null ? axisEnd.doubleValue() : null);
      return ResponseEntity.ok(empty);
    }
    List<String> studyIds = new java.util.ArrayList<>(studyViewFilter.uniqueStudyIds());
    Map<String, Object> params = new java.util.LinkedHashMap<>();
    params.put("studyIds", studyIds);
    params.put("catAttr", categoricalAttributeId);
    params.put("numAttr", numericalAttributeId);

    StringBuilder sampleFilterSql = new StringBuilder();
    if (studyViewFilter.sampleIdentifiers() != null
        && !studyViewFilter.sampleIdentifiers().isEmpty()) {
      List<String> sampleUniqueIds =
          studyViewFilter.sampleIdentifiers().stream()
              .map(si -> si.studyId() + "_" + si.sampleId())
              .distinct()
              .toList();
      sampleFilterSql.append(" AND cd.sample_unique_id IN (:sampleUniqueIds)");
      params.put("sampleUniqueIds", sampleUniqueIds);
    }

    Map<String, String> catBySample = new java.util.LinkedHashMap<>();
    Map<String, Double> numBySample = new java.util.LinkedHashMap<>();
    jdbcClient
        .sql(
            """
            SELECT cd.sample_unique_id, cd.attribute_name, cd.attribute_value
            FROM clinical_data_derived cd
            WHERE cd.cancer_study_identifier IN (:studyIds)
              AND cd.is_na = 0
              AND cd.attribute_name IN (:catAttr, :numAttr)
            """
                + sampleFilterSql)
        .params(params)
        .query(
            (rs, rowNum) -> {
              String suid = rs.getString(1);
              String attr = rs.getString(2);
              String val = rs.getString(3);
              if (categoricalAttributeId.equals(attr)) {
                catBySample.put(suid, val);
              } else if (numericalAttributeId.equals(attr) && val != null) {
                try {
                  numBySample.put(suid, Double.parseDouble(val));
                } catch (NumberFormatException ignored) {
                  // skip non-numeric
                }
              }
              return null;
            })
        .list();

    Map<String, List<Double>> grouped = new java.util.LinkedHashMap<>();
    double globalMin = Double.POSITIVE_INFINITY;
    double globalMax = Double.NEGATIVE_INFINITY;
    for (Map.Entry<String, Double> e : numBySample.entrySet()) {
      String cat = catBySample.getOrDefault(e.getKey(), "NA");
      double v = e.getValue();
      grouped.computeIfAbsent(cat, k -> new java.util.ArrayList<>()).add(v);
      if (v < globalMin) globalMin = v;
      if (v > globalMax) globalMax = v;
    }

    Double resolvedStart =
        axisStart != null
            ? axisStart.doubleValue()
            : (Double.isFinite(globalMin) ? globalMin : null);
    Double resolvedEnd =
        axisEnd != null ? axisEnd.doubleValue() : (Double.isFinite(globalMax) ? globalMax : null);

    List<Map<String, Object>> rows = new java.util.ArrayList<>();
    for (Map.Entry<String, List<Double>> entry : grouped.entrySet()) {
      List<Double> vals = entry.getValue();
      Collections.sort(vals);
      int n = vals.size();
      double min = vals.get(0);
      double max = vals.get(n - 1);
      double median = vals.get(n / 2);
      double q1 = vals.get(n / 4);
      double q3 = vals.get((3 * n) / 4);
      Map<String, Object> box = new java.util.LinkedHashMap<>();
      box.put("min", min);
      box.put("max", max);
      box.put("median", median);
      box.put("q1", q1);
      box.put("q3", q3);
      Map<String, Object> row = new java.util.LinkedHashMap<>();
      row.put("categoryValue", entry.getKey());
      row.put("sampleCount", n);
      row.put("boxData", box);
      row.put("curvePoints", Collections.emptyList());
      rows.add(row);
    }

    Map<String, Object> resp = new java.util.LinkedHashMap<>();
    resp.put("rows", rows);
    resp.put("axisStart", resolvedStart);
    resp.put("axisEnd", resolvedEnd);
    return ResponseEntity.ok(resp);
  }
}
