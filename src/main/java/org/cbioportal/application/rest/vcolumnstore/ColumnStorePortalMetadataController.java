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
import org.cbioportal.domain.studyview.StudyViewFilter;
import org.cbioportal.domain.studyview.StudyViewFilterContext;
import org.cbioportal.domain.studyview.StudyViewFilterFactory;
import org.cbioportal.domain.studyview.StudyViewFilterSqlBuilder;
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
  @PostMapping(
      value = "/clinical-data-bin-counts/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<Map<String, Object>>> fetchClinicalDataBinCounts(
      @RequestBody(required = false)
          org.cbioportal.domain.studyview.ClinicalDataBinCountFilter request,
      @RequestParam(required = false) String dataBinMethod) {
    if (request == null
        || request.studyViewFilter() == null
        || request.attributes() == null
        || request.attributes().isEmpty()) {
      return ResponseEntity.ok(Collections.emptyList());
    }

    StudyViewFilter effectiveFilter = request.studyViewFilter();
    if (request.attributes().size() == 1) {
      String singleAttrId = request.attributes().getFirst().attributeId();
      if (singleAttrId != null) {
        StudyViewFilter withoutSelf = effectiveFilter.withoutClinicalDataFilter(singleAttrId);
        if (withoutSelf != null) {
          effectiveFilter = withoutSelf;
        }
      }
    }

    StudyViewFilterContext filterContext =
        studyViewService != null
            ? studyViewService.buildStudyViewFilterContext(effectiveFilter)
            : StudyViewFilterFactory.make(effectiveFilter, List.of());

    List<String> studyIds = filterContext.effectiveStudyIds();
    if (studyIds.isEmpty()) {
      return ResponseEntity.ok(Collections.emptyList());
    }

    boolean applyCohortFilter = !effectiveFilter.isUnfilteredStudyQuery();

    // Batch stats across all non-CUSTOM attributes in a single ClickHouse query
    // instead of N
    // queries.
    List<String> statsAttrIds = new java.util.ArrayList<>();
    for (var attrFilter : request.attributes()) {
      String attrId = attrFilter.attributeId();
      if (attrId == null || attrId.isBlank()) {
        continue;
      }
      org.cbioportal.domain.studyview.DataBinMethod method =
          resolveDataBinMethod(attrFilter, dataBinMethod);
      boolean isCustom =
          method == org.cbioportal.domain.studyview.DataBinMethod.CUSTOM
              && attrFilter.customBins() != null
              && !attrFilter.customBins().isEmpty();
      if (!isCustom && !statsAttrIds.contains(attrId)) {
        statsAttrIds.add(attrId);
      }
    }

    Map<String, double[]> statsByAttr = new LinkedHashMap<>();
    if (!statsAttrIds.isEmpty()) {
      Map<String, Object> statsParams = new LinkedHashMap<>();
      statsParams.put("studyIds", studyIds);
      statsParams.put("attrIds", statsAttrIds);
      String cohortClause = buildBinCohortClause(filterContext, applyCohortFilter, statsParams);

      String statsSql =
          "SELECT"
              + " attribute_name,"
              + " min(v) AS min_val,"
              + " max(v) AS max_val,"
              + " quantileExact(0.25)(v) AS q1,"
              + " quantileExact(0.50)(v) AS q2,"
              + " quantileExact(0.75)(v) AS q3,"
              + " count() AS cnt"
              + " FROM ("
              + " SELECT attribute_name, attribute_value_num AS v"
              + " FROM clinical_data_derived"
              + " WHERE cancer_study_identifier IN (:studyIds)"
              + " AND attribute_name IN (:attrIds)"
              + " AND attribute_value_num IS NOT NULL"
              + cohortClause
              + " )"
              + " GROUP BY attribute_name"
              + " SETTINGS use_query_cache = 1";
      jdbcClient
          .sql(statsSql)
          .params(statsParams)
          .query(
              (rs, rowNum) -> {
                statsByAttr.put(
                    rs.getString("attribute_name"),
                    new double[] {
                      rs.getDouble("min_val"),
                      rs.getDouble("max_val"),
                      rs.getDouble("q1"),
                      rs.getDouble("q2"),
                      rs.getDouble("q3"),
                      rs.getLong("cnt")
                    });
                return null;
              })
          .list();
    }

    // Build bin specs for every attribute first so we can execute ONE batched
    // ClickHouse query
    // across all attributes instead of N sequential round-trips.
    List<BinSpec> specs = new java.util.ArrayList<>();
    for (var attrFilter : request.attributes()) {
      String attrId = attrFilter.attributeId();
      if (attrId == null || attrId.isBlank()) {
        continue;
      }
      org.cbioportal.domain.studyview.DataBinMethod method =
          resolveDataBinMethod(attrFilter, dataBinMethod);

      if (method == org.cbioportal.domain.studyview.DataBinMethod.CUSTOM
          && attrFilter.customBins() != null
          && !attrFilter.customBins().isEmpty()) {
        List<Double> cutpoints =
            attrFilter.customBins().stream()
                .filter(java.util.Objects::nonNull)
                .map(java.math.BigDecimal::doubleValue)
                .distinct()
                .sorted()
                .toList();
        if (!cutpoints.isEmpty()) {
          specs.add(new CutpointBinSpec(attrId, cutpoints, true, true));
        }
        continue;
      }

      double[] stats = statsByAttr.get(attrId);
      if (stats == null || stats[5] == 0) {
        continue;
      }
      double minVal = stats[0];
      double maxVal = stats[1];
      double q1 = stats[2];
      double q2 = stats[3];
      double q3 = stats[4];

      if (method == org.cbioportal.domain.studyview.DataBinMethod.MEDIAN) {
        specs.add(new CutpointBinSpec(attrId, List.of(q2), true, true));
        continue;
      }

      if (method == org.cbioportal.domain.studyview.DataBinMethod.QUARTILE) {
        List<Double> cutpoints =
            java.util.stream.Stream.of(q1, q2, q3).distinct().sorted().toList();
        specs.add(new CutpointBinSpec(attrId, cutpoints, true, true));
        continue;
      }

      if (method == org.cbioportal.domain.studyview.DataBinMethod.GENERATE
          && attrFilter.binsGeneratorConfig() != null
          && attrFilter.binsGeneratorConfig().binSize() != null
          && attrFilter.binsGeneratorConfig().binSize().doubleValue() > 0) {
        var cfg = attrFilter.binsGeneratorConfig();
        double step = cfg.binSize().doubleValue();
        double firstEdge =
            cfg.minBinCutoff() != null
                ? cfg.minBinCutoff().doubleValue()
                : Math.floor(minVal / step) * step;
        double lastEdge =
            cfg.maxBinCutoff() != null
                ? cfg.maxBinCutoff().doubleValue()
                : Math.ceil(maxVal / step) * step;
        if (lastEdge < firstEdge) {
          lastEdge = firstEdge;
        }
        List<Double> cutpoints = new java.util.ArrayList<>();
        int maxSteps = 200;
        for (int i = 0; i <= maxSteps; i++) {
          double edge = roundBinEdge(firstEdge + i * step);
          cutpoints.add(edge);
          if (edge >= lastEdge) {
            break;
          }
        }
        boolean hasLowerTail = cfg.minBinCutoff() != null || minVal <= firstEdge;
        boolean hasUpperTail =
            cfg.maxBinCutoff() != null || maxVal > cutpoints.get(cutpoints.size() - 1);
        specs.add(new CutpointBinSpec(attrId, cutpoints, hasLowerTail, hasUpperTail));
        continue;
      }

      double iqr = q3 - q1;
      double lowerFence = iqr > 0 ? Math.max(minVal, q1 - 1.5 * iqr) : minVal;
      double upperFence = iqr > 0 ? Math.min(maxVal, q3 + 1.5 * iqr) : maxVal;
      double range = upperFence - lowerFence;
      double step = niceBinStep(range <= 0 ? (maxVal - minVal) : range, 14);
      double firstEdge = Math.floor(lowerFence / step) * step;
      if (firstEdge <= lowerFence) {
        firstEdge += step;
      }
      double lastEdge = Math.ceil(upperFence / step) * step;
      int numMidBins = Math.max(1, (int) Math.round((lastEdge - firstEdge) / step));
      boolean hasUpperTail = maxVal > lastEdge;
      specs.add(new UniformBinSpec(attrId, firstEdge, lastEdge, step, numMidBins, hasUpperTail));
    }

    if (specs.isEmpty()) {
      return ResponseEntity.ok(Collections.emptyList());
    }

    // Partition into batches of unique attributeIds (normally a single batch of all
    // attributes).
    List<List<BinSpec>> batches = new java.util.ArrayList<>();
    for (BinSpec spec : specs) {
      List<BinSpec> targetBatch = null;
      for (List<BinSpec> batch : batches) {
        boolean dup = batch.stream().anyMatch(s -> s.attrId().equals(spec.attrId()));
        if (!dup) {
          targetBatch = batch;
          break;
        }
      }
      if (targetBatch == null) {
        targetBatch = new java.util.ArrayList<>();
        batches.add(targetBatch);
      }
      targetBatch.add(spec);
    }

    boolean useClickHouseCache = !statsAttrIds.isEmpty();
    Map<BinSpec, Map<Long, Long>> countsBySpec = new java.util.IdentityHashMap<>();
    for (List<BinSpec> batch : batches) {
      Map<String, Map<Long, Long>> batchCounts =
          executeBatchedBinQuery(
              studyIds, filterContext, applyCohortFilter, batch, useClickHouseCache);
      for (BinSpec spec : batch) {
        countsBySpec.put(spec, batchCounts.getOrDefault(spec.attrId(), Map.of()));
      }
    }

    List<Map<String, Object>> results = new java.util.ArrayList<>();
    for (BinSpec spec : specs) {
      Map<Long, Long> countsByIdx = countsBySpec.getOrDefault(spec, Map.of());
      if (spec instanceof UniformBinSpec u) {
        long lowerCnt = countsByIdx.getOrDefault(-1L, 0L);
        if (lowerCnt > 0) {
          Map<String, Object> lowBin = new LinkedHashMap<>();
          lowBin.put("specialValue", "<=");
          lowBin.put("end", roundBinEdge(u.firstEdge()));
          lowBin.put("count", lowerCnt);
          lowBin.put("attributeId", u.attrId());
          results.add(lowBin);
        }
        for (int i = 0; i < u.numMidBins(); i++) {
          double start = roundBinEdge(u.firstEdge() + i * u.step());
          double end = roundBinEdge(u.firstEdge() + (i + 1) * u.step());
          Map<String, Object> bin = new LinkedHashMap<>();
          bin.put("start", start);
          bin.put("end", end);
          bin.put("count", countsByIdx.getOrDefault((long) i, 0L));
          bin.put("attributeId", u.attrId());
          results.add(bin);
        }
        if (u.hasUpperTail()) {
          Map<String, Object> highBin = new LinkedHashMap<>();
          highBin.put("specialValue", ">");
          highBin.put("start", roundBinEdge(u.lastEdge()));
          highBin.put("count", countsByIdx.getOrDefault((long) u.numMidBins(), 0L));
          highBin.put("attributeId", u.attrId());
          results.add(highBin);
        }
      } else if (spec instanceof CutpointBinSpec c) {
        int k = c.cutpoints().size();
        long lowerCnt = countsByIdx.getOrDefault(-1L, 0L);
        if (c.includeLowerTail() || lowerCnt > 0) {
          Map<String, Object> lowBin = new LinkedHashMap<>();
          lowBin.put("specialValue", "<=");
          lowBin.put("end", roundBinEdge(c.cutpoints().get(0)));
          lowBin.put("count", lowerCnt);
          lowBin.put("attributeId", c.attrId());
          results.add(lowBin);
        }
        for (int i = 0; i < k - 1; i++) {
          Map<String, Object> midBin = new LinkedHashMap<>();
          midBin.put("start", roundBinEdge(c.cutpoints().get(i)));
          midBin.put("end", roundBinEdge(c.cutpoints().get(i + 1)));
          midBin.put("count", countsByIdx.getOrDefault((long) i, 0L));
          midBin.put("attributeId", c.attrId());
          results.add(midBin);
        }
        long upperCnt = countsByIdx.getOrDefault((long) (k - 1), 0L);
        if (c.includeUpperTail() || upperCnt > 0) {
          Map<String, Object> highBin = new LinkedHashMap<>();
          highBin.put("specialValue", ">");
          highBin.put("start", roundBinEdge(c.cutpoints().get(k - 1)));
          highBin.put("count", upperCnt);
          highBin.put("attributeId", c.attrId());
          results.add(highBin);
        }
      }
    }
    return ResponseEntity.ok(results);
  }

  private sealed interface BinSpec permits UniformBinSpec, CutpointBinSpec {
    String attrId();
  }

  private record UniformBinSpec(
      String attrId,
      double firstEdge,
      double lastEdge,
      double step,
      int numMidBins,
      boolean hasUpperTail)
      implements BinSpec {}

  private record CutpointBinSpec(
      String attrId, List<Double> cutpoints, boolean includeLowerTail, boolean includeUpperTail)
      implements BinSpec {}

  private Map<String, Map<Long, Long>> executeBatchedBinQuery(
      List<String> studyIds,
      StudyViewFilterContext filterContext,
      boolean applyCohortFilter,
      List<BinSpec> batch,
      boolean useClickHouseCache) {
    Map<String, Object> params = new LinkedHashMap<>();
    params.put("studyIds", studyIds);
    List<String> batchAttrIds = batch.stream().map(BinSpec::attrId).toList();
    params.put("binAttrIds", batchAttrIds);

    StringBuilder binIdxExpr = new StringBuilder();
    if (batch.size() == 1) {
      appendSingleBinExpr(binIdxExpr, batch.getFirst(), 0, params);
    } else {
      binIdxExpr.append("CASE");
      for (int idx = 0; idx < batch.size(); idx++) {
        BinSpec spec = batch.get(idx);
        String attrParam = "ba_" + idx;
        params.put(attrParam, spec.attrId());
        binIdxExpr.append(" WHEN attribute_name = :").append(attrParam).append(" THEN ");
        appendSingleBinExpr(binIdxExpr, spec, idx, params);
      }
      binIdxExpr.append(" END");
    }

    String cohortClause = buildBinCohortClause(filterContext, applyCohortFilter, params);
    String sql =
        "SELECT attribute_name, "
            + binIdxExpr
            + " AS bin_idx, COUNT(*) AS cnt FROM ("
            + " SELECT attribute_name, attribute_value_num AS v"
            + " FROM clinical_data_derived"
            + " WHERE cancer_study_identifier IN (:studyIds)"
            + " AND attribute_name IN (:binAttrIds)"
            + " AND attribute_value_num IS NOT NULL"
            + cohortClause
            + ") t GROUP BY attribute_name, bin_idx ORDER BY attribute_name, bin_idx ASC"
            + (useClickHouseCache ? " SETTINGS use_query_cache = 1" : "");

    Map<String, Map<Long, Long>> countsByAttr = new LinkedHashMap<>();
    jdbcClient
        .sql(sql)
        .params(params)
        .query(
            (rs, rowNum) -> {
              String attrName = rs.getString("attribute_name");
              long binIdx = rs.getLong("bin_idx");
              long cnt = rs.getLong("cnt");
              countsByAttr.computeIfAbsent(attrName, k -> new LinkedHashMap<>()).put(binIdx, cnt);
              return null;
            })
        .list();
    return countsByAttr;
  }

  private static void appendSingleBinExpr(
      StringBuilder sb, BinSpec spec, int idx, Map<String, Object> params) {
    if (spec instanceof UniformBinSpec u) {
      String fe = "fe_" + idx;
      String le = "le_" + idx;
      String st = "st_" + idx;
      String nmb = "nmb_" + idx;
      String hut = "hut_" + idx;
      params.put(fe, u.firstEdge());
      params.put(le, u.lastEdge());
      params.put(st, u.step());
      params.put(nmb, u.numMidBins());
      params.put(hut, u.hasUpperTail());
      sb.append("multiIf(v <= :")
          .append(fe)
          .append(", -1, :")
          .append(hut)
          .append(" AND v > :")
          .append(le)
          .append(", :")
          .append(nmb)
          .append(", least(:")
          .append(nmb)
          .append(" - 1, toInt64(floor((v - :")
          .append(fe)
          .append(") / :")
          .append(st)
          .append("))))");
    } else if (spec instanceof CutpointBinSpec c) {
      int k = c.cutpoints().size();
      sb.append("CASE");
      for (int i = 0; i < k; i++) {
        String pName = "c_" + idx + "_" + i;
        sb.append(" WHEN v <= :").append(pName).append(" THEN ").append(i - 1);
        params.put(pName, c.cutpoints().get(i));
      }
      sb.append(" ELSE ").append(k - 1).append(" END");
    }
  }

  static org.cbioportal.domain.studyview.DataBinMethod resolveDataBinMethod(
      org.cbioportal.domain.studyview.ClinicalDataBinFilter attrFilter, String dataBinMethodParam) {
    if (attrFilter.binMethod() != null) {
      return attrFilter.binMethod();
    }
    if (dataBinMethodParam != null && !dataBinMethodParam.isBlank()) {
      try {
        return org.cbioportal.domain.studyview.DataBinMethod.valueOf(
            dataBinMethodParam.trim().toUpperCase(java.util.Locale.ROOT));
      } catch (IllegalArgumentException ignored) {
        // Fall through to customBins / default
      }
    }
    if (attrFilter.customBins() != null && !attrFilter.customBins().isEmpty()) {
      return org.cbioportal.domain.studyview.DataBinMethod.CUSTOM;
    }
    return null;
  }

  private static String buildBinCohortClause(
      StudyViewFilterContext filterContext, boolean applyCohortFilter, Map<String, Object> params) {
    if (!applyCohortFilter) {
      return "";
    }
    String samplePred =
        StudyViewFilterSqlBuilder.applyUsingSampleId("sample_unique_id", filterContext, params);
    String patientPred =
        StudyViewFilterSqlBuilder.applyUsingPatientId("patient_unique_id", filterContext, params);
    return " AND ((type = 'sample' AND "
        + samplePred
        + ") OR (type = 'patient' AND "
        + patientPred
        + "))";
  }

  private static double niceBinStep(double range, int targetBins) {
    if (range <= 0) {
      return 1.0;
    }
    double raw = range / targetBins;
    double mag = Math.pow(10, Math.floor(Math.log10(raw)));
    double norm = raw / mag;
    double nice = norm <= 1.5 ? 1.0 : (norm <= 3.0 ? 2.0 : (norm <= 7.0 ? 5.0 : 10.0));
    return nice * mag;
  }

  private static double roundBinEdge(double val) {
    return Math.round(val * 1_000_000.0) / 1_000_000.0;
  }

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
