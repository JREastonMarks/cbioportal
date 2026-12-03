package org.cbioportal.application.rest.vcolumnstore;

import com.fasterxml.jackson.annotation.JsonRawValue;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.cbioportal.application.rest.mapper.CopyNumberSegMapper;
import org.cbioportal.domain.cohort.SampleIdentifier;
import org.cbioportal.domain.genomic.cna.repository.CnaRepository;
import org.cbioportal.domain.studyview.StudyViewService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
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
public class ColumnStorePortalMetadataController {

  private static final ObjectMapper STREAM_OBJECT_MAPPER = new ObjectMapper();

  private final JdbcClient jdbcClient;
  private final Cache<String, List<TypeOfCancerDTO>> cancerTypesCache =
      Caffeine.newBuilder().expireAfterWrite(5, TimeUnit.MINUTES).maximumSize(1).build();
  private final CnaRepository cnaRepository;
  private final StudyViewService studyViewService;
  private final String portalVersion;
  private final String gitBranch;
  private final String gitCommitId;
  private final String gitCommitIdAbbrev;
  private final String gitCommitIdDescribe;
  private final String gitCommitIdDescribeShort;
  private final String gitCommitMessageFull;
  private final String gitCommitMessageShort;
  private final String gitCommitUserEmail;
  private final String gitCommitUserName;
  private final boolean gitDirty;

  public ColumnStorePortalMetadataController(
      JdbcClient jdbcClient,
      CnaRepository cnaRepository,
      String portalVersion,
      String gitBranch,
      String gitCommitId,
      String gitCommitIdAbbrev,
      String gitCommitIdDescribe,
      String gitCommitIdDescribeShort,
      String gitCommitMessageFull,
      String gitCommitMessageShort,
      String gitCommitUserEmail,
      String gitCommitUserName,
      boolean gitDirty) {
    this(
        jdbcClient,
        cnaRepository,
        null,
        portalVersion,
        gitBranch,
        gitCommitId,
        gitCommitIdAbbrev,
        gitCommitIdDescribe,
        gitCommitIdDescribeShort,
        gitCommitMessageFull,
        gitCommitMessageShort,
        gitCommitUserEmail,
        gitCommitUserName,
        gitDirty);
  }

  @Autowired
  public ColumnStorePortalMetadataController(
      JdbcClient jdbcClient,
      CnaRepository cnaRepository,
      StudyViewService studyViewService,
      @Value("${project.version:7.2.5-dirty}") String portalVersion,
      @Value("${git.branch:HEAD}") String gitBranch,
      @Value("${git.commit.id:ecd89f26bdda801a682b15af0de7890065788007}") String gitCommitId,
      @Value("${git.commit.id.abbrev:ecd89f2}") String gitCommitIdAbbrev,
      @Value("${git.commit.id.describe:v7.2.5-dirty}") String gitCommitIdDescribe,
      @Value("${git.commit.id.describe-short:v7.2.5}") String gitCommitIdDescribeShort,
      @Value("${git.commit.message.full:}") String gitCommitMessageFull,
      @Value("${git.commit.message.short:}") String gitCommitMessageShort,
      @Value("${git.commit.user.email:}") String gitCommitUserEmail,
      @Value("${git.commit.user.name:}") String gitCommitUserName,
      @Value("${git.dirty:false}") boolean gitDirty) {
    this.jdbcClient = jdbcClient;
    this.cnaRepository = cnaRepository;
    this.studyViewService = studyViewService;
    this.portalVersion = portalVersion;
    this.gitBranch = gitBranch;
    this.gitCommitId = gitCommitId;
    this.gitCommitIdAbbrev = gitCommitIdAbbrev;
    this.gitCommitIdDescribe = gitCommitIdDescribe;
    this.gitCommitIdDescribeShort = gitCommitIdDescribeShort;
    this.gitCommitMessageFull = gitCommitMessageFull;
    this.gitCommitMessageShort = gitCommitMessageShort;
    this.gitCommitUserEmail = gitCommitUserEmail;
    this.gitCommitUserName = gitCommitUserName;
    this.gitDirty = gitDirty;
  }

  public record TypeOfCancerDTO(
      String cancerTypeId, String name, String dedicatedColor, String shortName, String parent) {}

  public record CancerStudyTagsDTO(
      Integer cancerStudyId, String studyId, @JsonRawValue String tags) {}

  @GetMapping(value = "/cancer-types", produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<TypeOfCancerDTO>> getAllCancerTypes(
      @RequestParam(defaultValue = "SUMMARY") String projection) {
    List<TypeOfCancerDTO> cached = cancerTypesCache.getIfPresent("all");
    if (cached != null) {
      return ResponseEntity.ok(cached);
    }
    String sql =
        """
        SELECT
            type_of_cancer_id,
            name,
            dedicated_color,
            short_name,
            parent
        FROM type_of_cancer
        ORDER BY type_of_cancer_id ASC
        """;
    try {
      List<TypeOfCancerDTO> result =
          List.copyOf(
              jdbcClient
                  .sql(sql)
                  .query(
                      (rs, rowNum) ->
                          new TypeOfCancerDTO(
                              rs.getString("type_of_cancer_id"),
                              rs.getString("name"),
                              rs.getString("dedicated_color"),
                              rs.getString("short_name"),
                              rs.getString("parent")))
                  .list());
      cancerTypesCache.put("all", result);
      return ResponseEntity.ok(result);
    } catch (Exception e) {
      return ResponseEntity.ok(Collections.emptyList());
    }
  }

  @GetMapping(value = "/cancer-types/{cancerTypeId}", produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<TypeOfCancerDTO> getCancerType(@PathVariable String cancerTypeId) {
    String sql =
        """
        SELECT
            type_of_cancer_id,
            name,
            dedicated_color,
            short_name,
            parent
        FROM type_of_cancer
        WHERE type_of_cancer_id = :id
        LIMIT 1
        """;
    try {
      return jdbcClient
          .sql(sql)
          .param("id", cancerTypeId)
          .query(
              (rs, rowNum) ->
                  new TypeOfCancerDTO(
                      rs.getString("type_of_cancer_id"),
                      rs.getString("name"),
                      rs.getString("dedicated_color"),
                      rs.getString("short_name"),
                      rs.getString("parent")))
          .optional()
          .map(ResponseEntity::ok)
          .orElseGet(() -> ResponseEntity.notFound().build());
    } catch (Exception e) {
      return ResponseEntity.notFound().build();
    }
  }

  @GetMapping(value = "/info", produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity getInfo() {
    String dbVersion = "2.13.0";
    try {
      dbVersion =
          jdbcClient
              .sql("SELECT db_version FROM info LIMIT 1")
              .query(String.class)
              .optional()
              .orElse("2.13.0");
    } catch (Exception ignored) {
    }

    Map<String, Object> info = new LinkedHashMap<>();
    info.put("portalVersion", portalVersion);
    info.put("dbVersion", dbVersion);
    info.put("gitBranch", gitBranch);
    info.put("gitCommitId", gitCommitId);
    info.put("gitCommitIdAbbrev", gitCommitIdAbbrev);
    info.put("gitCommitIdDescribe", gitCommitIdDescribe);
    info.put("gitCommitIdDescribeShort", gitCommitIdDescribeShort);
    info.put("gitCommitMessageFull", gitCommitMessageFull);
    info.put("gitCommitMessageShort", gitCommitMessageShort);
    info.put("gitCommitMessageUserEmail", gitCommitUserEmail);
    info.put("gitCommitMessageUserName", gitCommitUserName);
    info.put("geneTableVersion", "v1.0");
    info.put("genesetVersion", "v1.0");
    info.put("goRewriteVersion", "");
    info.put("goRewriteJavaParityCommit", "");
    info.put("gitDirty", gitDirty);
    return ResponseEntity.ok(info);
  }

  @GetMapping(value = "/public_virtual_studies", produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<Object>> getPublicVirtualStudies() {
    return ResponseEntity.ok(Collections.emptyList());
  }

  @GetMapping(value = "/resource-definitions", produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<Map<String, Object>>> getAllResourceDefinitions() {
    String sql =
        """
        SELECT
            rd.resource_id,
            cs.cancer_study_identifier AS study_id,
            rd.display_name,
            rd.description,
            rd.resource_type,
            rd.open_by_default,
            rd.priority,
            rd.custom_metadata
        FROM resource_definition rd
        INNER JOIN cancer_study cs ON rd.cancer_study_id = cs.cancer_study_id
        LIMIT 1000
        """;
    try {
      List<Map<String, Object>> list =
          jdbcClient
              .sql(sql)
              .query(
                  (rs, rowNum) -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("resourceId", rs.getString("resource_id"));
                    m.put("studyId", rs.getString("study_id"));
                    m.put("displayName", rs.getString("display_name"));
                    m.put("description", rs.getString("description"));
                    m.put("resourceType", rs.getString("resource_type"));
                    m.put("openByDefault", rs.getBoolean("open_by_default"));
                    m.put("priority", rs.getInt("priority"));
                    m.put("customMetadata", rs.getString("custom_metadata"));
                    return m;
                  })
              .list();
      return ResponseEntity.ok(list);
    } catch (Exception e) {
      return ResponseEntity.ok(Collections.emptyList());
    }
  }

  @PostMapping(
      value = "/resource-definitions/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<Map<String, Object>>> fetchResourceDefinitions(
      @RequestBody(required = false) List<String> studyIds) {
    if (studyIds == null || studyIds.isEmpty()) {
      return ResponseEntity.ok(Collections.emptyList());
    }
    String sql =
        """
        SELECT
            rd.resource_id,
            cs.cancer_study_identifier AS study_id,
            rd.display_name,
            rd.description,
            rd.resource_type,
            rd.open_by_default,
            rd.priority,
            rd.custom_metadata
        FROM resource_definition rd
        INNER JOIN cancer_study cs ON rd.cancer_study_id = cs.cancer_study_id
        WHERE cs.cancer_study_identifier IN (:studyIds)
        """;
    try {
      List<Map<String, Object>> list =
          jdbcClient
              .sql(sql)
              .param("studyIds", studyIds)
              .query(
                  (rs, rowNum) -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("resourceId", rs.getString("resource_id"));
                    m.put("studyId", rs.getString("study_id"));
                    m.put("displayName", rs.getString("display_name"));
                    m.put("description", rs.getString("description"));
                    m.put("resourceType", rs.getString("resource_type"));
                    m.put("openByDefault", rs.getBoolean("open_by_default"));
                    m.put("priority", rs.getInt("priority"));
                    m.put("customMetadata", rs.getString("custom_metadata"));
                    return m;
                  })
              .list();
      return ResponseEntity.ok(list);
    } catch (Exception e) {
      return ResponseEntity.ok(Collections.emptyList());
    }
  }

  @PostMapping(
      value = "/custom-driver-annotation-report/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<Map<String, Object>>> fetchCustomDriverAnnotationReport(
      @RequestBody(required = false) List<String> studyIds) {
    if (studyIds == null || studyIds.isEmpty()) {
      return ResponseEntity.ok(Collections.emptyList());
    }
    String sql =
        """
        SELECT
            cs.cancer_study_identifier AS study_id,
            gp.stable_id AS molecular_profile_id,
            ada.driver_filter,
            ada.driver_filter_annotation,
            ada.driver_tiers_filter,
            ada.driver_tiers_filter_annotation,
            COUNT(*) AS count
        FROM alteration_driver_annotation ada
        INNER JOIN genetic_profile gp ON ada.genetic_profile_id = gp.genetic_profile_id
        INNER JOIN cancer_study cs ON gp.cancer_study_id = cs.cancer_study_id
        WHERE cs.cancer_study_identifier IN (:studyIds)
        GROUP BY cs.cancer_study_identifier, gp.stable_id, ada.driver_filter, ada.driver_filter_annotation,
                 ada.driver_tiers_filter, ada.driver_tiers_filter_annotation
        """;
    List<Map<String, Object>> list =
        jdbcClient
            .sql(sql)
            .param("studyIds", studyIds)
            .query(
                (rs, rowNum) -> {
                  Map<String, Object> m = new LinkedHashMap<>();
                  m.put("studyId", rs.getString("study_id"));
                  m.put("molecularProfileId", rs.getString("molecular_profile_id"));
                  m.put("driverFilter", rs.getString("driver_filter"));
                  m.put("driverFilterAnnotation", rs.getString("driver_filter_annotation"));
                  m.put("driverTiersFilter", rs.getString("driver_tiers_filter"));
                  m.put(
                      "driverTiersFilterAnnotation",
                      rs.getString("driver_tiers_filter_annotation"));
                  m.put("count", rs.getLong("count"));
                  return m;
                })
            .list();
    return ResponseEntity.ok(list);
  }

  public record ClinicalAttributeCountFilter(List<String> studyIds) {}

  @PostMapping(
      value = "/clinical-attributes/counts/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<Map<String, Object>>> fetchClinicalAttributeCounts(
      @RequestBody(required = false) ClinicalAttributeCountFilter request) {
    if (request == null || request.studyIds() == null || request.studyIds().isEmpty()) {
      return ResponseEntity.ok(Collections.emptyList());
    }
    String sql =
        """
        SELECT
            attribute_name AS clinical_attribute_id,
            COUNT(*) AS count
        FROM clinical_data_derived
        WHERE cancer_study_identifier IN (:studyIds)
          AND attribute_value IS NOT NULL
          AND attribute_value != ''
        GROUP BY attribute_name
        """;
    List<Map<String, Object>> result =
        jdbcClient
            .sql(sql)
            .param("studyIds", request.studyIds())
            .query(
                (rs, rowNum) -> {
                  Map<String, Object> map = new LinkedHashMap<>();
                  map.put("clinicalAttributeId", rs.getString("clinical_attribute_id"));
                  map.put("count", rs.getLong("count"));
                  return map;
                })
            .list();
    return ResponseEntity.ok(result);
  }

  @PreAuthorize("hasPermission(#request, 'ClinicalDataBinCountFilter', 'READ')")
  @GetMapping(
      value = "/studies/{studyId}/samples/{sampleId}/copy-number-segments",
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody>
      getCopyNumberSegmentsInSample(
          @PathVariable String studyId,
          @PathVariable String sampleId,
          @RequestParam(required = false) String chromosome,
          @RequestParam(defaultValue = "10000000") int pageSize,
          @RequestParam(defaultValue = "0") int pageNumber,
          @RequestParam(required = false) String sortBy,
          @RequestParam(defaultValue = "ASC") String direction) {
    return org.cbioportal.application.rest.streaming.JsonStreamingResponseUtil.streamArray(
        STREAM_OBJECT_MAPPER,
        () ->
            cnaRepository.streamCopyNumberSegments(
                List.of(new SampleIdentifier(sampleId, studyId)),
                chromosome,
                pageSize,
                pageNumber,
                sortBy,
                direction),
        CopyNumberSegMapper.INSTANCE::toDto,
        null);
  }

  @PostMapping(
      value = "/copy-number-segments/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody>
      fetchCopyNumberSegments(
          @RequestBody(required = false) List<SampleIdentifier> sampleIdentifiers,
          @RequestParam(required = false) String chromosome,
          @RequestParam(defaultValue = "SUMMARY")
              org.cbioportal.domain.common.ProjectionType projection,
          @RequestParam(defaultValue = "10000000") int pageSize,
          @RequestParam(defaultValue = "0") int pageNumber,
          @RequestParam(required = false) String sortBy,
          @RequestParam(defaultValue = "ASC") String direction) {
    if (sampleIdentifiers == null || sampleIdentifiers.isEmpty()) {
      if (projection == org.cbioportal.domain.common.ProjectionType.META) {
        org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();
        headers.add(
            org.cbioportal.application.rest.streaming.JsonStreamingResponseUtil.TOTAL_COUNT_HEADER,
            "0");
        return new ResponseEntity<>(headers, org.springframework.http.HttpStatus.OK);
      }
      return org.cbioportal.application.rest.streaming.JsonStreamingResponseUtil.streamCollection(
          STREAM_OBJECT_MAPPER,
          org.cbioportal.application.rest.response.CopyNumberSegDTO.class,
          Collections.emptyList(),
          null);
    }

    if (projection == org.cbioportal.domain.common.ProjectionType.META) {
      org.cbioportal.domain.common.CountMeta meta =
          cnaRepository.getMetaCopyNumberSegments(sampleIdentifiers, chromosome);
      org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();
      headers.add(
          org.cbioportal.application.rest.streaming.JsonStreamingResponseUtil.TOTAL_COUNT_HEADER,
          String.valueOf(meta.totalCount()));
      return new ResponseEntity<>(headers, org.springframework.http.HttpStatus.OK);
    }

    return org.cbioportal.application.rest.streaming.JsonStreamingResponseUtil.streamArray(
        STREAM_OBJECT_MAPPER,
        org.cbioportal.application.rest.response.CopyNumberSegDTO.class,
        () ->
            cnaRepository.streamCopyNumberSegments(
                sampleIdentifiers, chromosome, pageSize, pageNumber, sortBy, direction),
        CopyNumberSegMapper.INSTANCE::toDto,
        null);
  }

  public record GisticToGeneDTO(Long gisticRoiId, Integer entrezGeneId, String hugoGeneSymbol) {}

  public record GisticDTO(
      Long gisticRoiId,
      String cancerStudyId,
      Integer chromosome,
      String cytoband,
      Long widePeakStart,
      Long widePeakEnd,
      @com.fasterxml.jackson.annotation.JsonProperty("qValue") Double qValue,
      Boolean amp,
      List<GisticToGeneDTO> genes) {}

  @PreAuthorize(
      "hasPermission(#studyId, 'CancerStudyId', T(org.cbioportal.legacy.utils.security.AccessLevel).READ)")
  @GetMapping(
      value = "/studies/{studyId}/significant-copy-number-regions",
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<GisticDTO>> getSignificantCopyNumberRegions(
      @PathVariable String studyId,
      @RequestParam(defaultValue = "SUMMARY")
          org.cbioportal.domain.common.ProjectionType projection,
      @RequestParam(defaultValue = "10000000") int pageSize,
      @RequestParam(defaultValue = "0") int pageNumber,
      @RequestParam(required = false) String sortBy,
      @RequestParam(defaultValue = "ASC") String direction) {
    if (projection == org.cbioportal.domain.common.ProjectionType.META) {
      org.cbioportal.domain.common.CountMeta meta =
          cnaRepository.getMetaSignificantCopyNumberRegions(studyId);
      org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();
      headers.add(
          org.cbioportal.application.rest.streaming.JsonStreamingResponseUtil.TOTAL_COUNT_HEADER,
          String.valueOf(meta.totalCount()));
      return new ResponseEntity<>(headers, org.springframework.http.HttpStatus.OK);
    }

    List<org.cbioportal.domain.genomic.cna.GisticPeak> peaks =
        cnaRepository.getSignificantCopyNumberRegions(
            studyId, projection, pageSize, pageNumber, sortBy, direction);
    List<GisticDTO> dtos =
        peaks.stream()
            .map(
                p ->
                    new GisticDTO(
                        (long) p.gisticRoiId(),
                        p.studyId(),
                        p.chromosome(),
                        p.cytoband(),
                        p.widePeakStart(),
                        p.widePeakEnd(),
                        p.qValue(),
                        p.amp(),
                        p.genes() == null
                            ? null
                            : p.genes().stream()
                                .map(
                                    g ->
                                        new GisticToGeneDTO(
                                            (long) p.gisticRoiId(),
                                            g.entrezGeneId(),
                                            g.hugoGeneSymbol()))
                                .toList()))
            .toList();
    return ResponseEntity.ok(dtos);
  }

  @PostMapping(
      value = "/studies/tags/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<CancerStudyTagsDTO>> fetchStudyTags(
      @RequestBody(required = false) List<String> studyIds) {
    if (studyIds == null || studyIds.isEmpty()) {
      return ResponseEntity.ok(Collections.emptyList());
    }
    try {
      String sql =
          """
          SELECT
              cs.cancer_study_id,
              cs.cancer_study_identifier,
              cst.tags
          FROM cancer_study_tags cst
          INNER JOIN cancer_study cs ON cst.cancer_study_id = cs.cancer_study_id
          WHERE cs.cancer_study_identifier IN (:studyIds)
          """;
      List<CancerStudyTagsDTO> tags =
          jdbcClient
              .sql(sql)
              .param("studyIds", studyIds)
              .query(
                  (rs, rowNum) -> {
                    String rawJson = rs.getString("tags");
                    return new CancerStudyTagsDTO(
                        rs.getInt("cancer_study_id"),
                        rs.getString("cancer_study_identifier"),
                        (rawJson == null || rawJson.isBlank()) ? "{}" : rawJson);
                  })
              .list();
      return ResponseEntity.ok(tags);
    } catch (Exception e) {
      return ResponseEntity.ok(Collections.emptyList());
    }
  }
}
