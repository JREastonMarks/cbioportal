package org.cbioportal.application.rest.vcolumnstore;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.cbioportal.application.rest.mapper.GeneMapper;
import org.cbioportal.application.rest.mapper.GenePanelMapper;
import org.cbioportal.application.rest.response.GeneDTO;
import org.cbioportal.application.rest.response.GenesetDTO;
import org.cbioportal.application.rest.streaming.JsonStreamingResponseUtil;
import org.cbioportal.domain.common.ProjectionType;
import org.cbioportal.domain.gene.Gene;
import org.cbioportal.domain.gene.GenePanelData;
import org.cbioportal.domain.gene.repository.GenePanelRepository;
import org.cbioportal.domain.gene.repository.GeneRepository;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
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
public class ColumnStoreGeneController {

  private final JdbcClient jdbcClient;
  private final GeneRepository geneRepository;
  private final GenePanelRepository genePanelRepository;

  public ColumnStoreGeneController(
      JdbcClient jdbcClient,
      GeneRepository geneRepository,
      GenePanelRepository genePanelRepository) {
    this.jdbcClient = jdbcClient;
    this.geneRepository = geneRepository;
    this.genePanelRepository = genePanelRepository;
  }

  public record GenePanelDTO(
      String genePanelId, String description, List<GenePanelToGeneDTO> genes) {}

  public record GenePanelToGeneDTO(Integer entrezGeneId, String hugoGeneSymbol) {}

  /** The sort fields of master's GET /genes; anything else is a 400. */
  public enum GeneSortBy {
    entrezGeneId,
    hugoGeneSymbol,
    type,
    cytoband,
    length
  }

  public enum GeneIdType {
    ENTREZ_GENE_ID,
    HUGO_GENE_SYMBOL
  }

  @GetMapping(value = "/genes", produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<GeneDTO>> getAllGenes(
      @RequestParam(required = false) String keyword,
      @RequestParam(required = false) String alias,
      @RequestParam(defaultValue = "SUMMARY") ProjectionType projection,
      @RequestParam(defaultValue = "10000000") int pageSize,
      @RequestParam(defaultValue = "0") int pageNumber,
      @RequestParam(required = false) GeneSortBy sortBy,
      @RequestParam(defaultValue = "ASC") String direction) {
    if (projection == ProjectionType.META) {
      return totalCount(geneRepository.getMetaGenes(keyword, alias).totalCount());
    }
    List<Gene> genes =
        geneRepository.getGenes(
            keyword,
            alias,
            projection,
            pageSize,
            pageNumber,
            sortBy == null ? null : sortBy.name(),
            direction);
    return ResponseEntity.ok(genes.stream().map(GeneMapper.INSTANCE::toGeneDTO).toList());
  }

  @PostMapping(
      value = "/genes/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<GeneDTO>> fetchGenes(
      @RequestBody(required = false) List<String> geneIds,
      @RequestParam(defaultValue = "ENTREZ_GENE_ID") GeneIdType geneIdType,
      @RequestParam(defaultValue = "SUMMARY") ProjectionType projection) {
    List<String> ids = geneIds == null ? List.of() : geneIds;
    if (geneIdType == GeneIdType.ENTREZ_GENE_ID) {
      List<Integer> entrezGeneIds =
          ids.stream()
              .map(ColumnStoreGeneController::parseIntOrNull)
              .filter(Objects::nonNull)
              .toList();
      if (projection == ProjectionType.META) {
        return totalCount(geneRepository.getMetaGenesByEntrezGeneIds(entrezGeneIds).totalCount());
      }
      return ResponseEntity.ok(
          toUniqueSymbolDtos(geneRepository.getGenesByEntrezGeneIds(entrezGeneIds, projection)));
    }
    if (projection == ProjectionType.META) {
      return totalCount(geneRepository.getMetaGenesByHugoGeneSymbols(ids).totalCount());
    }
    return ResponseEntity.ok(
        toUniqueSymbolDtos(geneRepository.getGenesByHugoGeneSymbols(ids, projection)));
  }

  /**
   * Leaves out symbols that belong to more than one gene and sorts by symbol, as master's
   * GeneService.fetchGenes does.
   */
  private static List<GeneDTO> toUniqueSymbolDtos(List<Gene> genes) {
    Map<String, List<Gene>> bySymbol = new LinkedHashMap<>();
    for (Gene gene : genes) {
      bySymbol.computeIfAbsent(gene.hugoGeneSymbol(), k -> new ArrayList<>()).add(gene);
    }
    return bySymbol.values().stream()
        .filter(group -> group.size() == 1)
        .map(group -> group.get(0))
        .sorted(Comparator.comparing(Gene::hugoGeneSymbol))
        .map(GeneMapper.INSTANCE::toGeneDTO)
        .toList();
  }

  private static Integer parseIntOrNull(String id) {
    try {
      return id == null ? null : Integer.valueOf(id);
    } catch (NumberFormatException e) {
      return null;
    }
  }

  private static <T> ResponseEntity<T> totalCount(long count) {
    HttpHeaders headers = new HttpHeaders();
    headers.add(JsonStreamingResponseUtil.TOTAL_COUNT_HEADER, String.valueOf(count));
    return new ResponseEntity<>(headers, HttpStatus.OK);
  }

  @GetMapping(value = "/genes/{geneId}", produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<GeneDTO> getGene(@PathVariable String geneId) {
    if (geneId.matches("\\d+")) {
      return geneRepository
          .getGeneByEntrezGeneId(Integer.parseInt(geneId))
          .map(GeneMapper.INSTANCE::toGeneDTO)
          .map(ResponseEntity::ok)
          .orElseGet(() -> ResponseEntity.notFound().build());
    }
    List<Gene> genes = geneRepository.getGenesByHugoGeneSymbol(geneId);
    if (genes.isEmpty()) {
      return ResponseEntity.notFound().build();
    }
    return ResponseEntity.ok(GeneMapper.INSTANCE.toGeneDTO(genes.get(0)));
  }

  @GetMapping(value = "/genes/{geneId}/aliases", produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<String>> getAliasesOfGene(@PathVariable String geneId) {
    if (geneId.matches("\\d+")) {
      return ResponseEntity.ok(
          geneRepository.getAliasesOfGeneByEntrezGeneId(Integer.parseInt(geneId)));
    }
    return ResponseEntity.ok(geneRepository.getAliasesOfGeneByHugoGeneSymbol(geneId));
  }

  @GetMapping(
      value = {"/gene-panels", "/gene-panels/"},
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<org.cbioportal.application.rest.response.GenePanelDTO>>
      getAllGenePanels(
          @RequestParam(defaultValue = "SUMMARY") ProjectionType projection,
          @RequestParam(defaultValue = "10000000") int pageSize,
          @RequestParam(defaultValue = "0") int pageNumber,
          @RequestParam(required = false) String sortBy,
          @RequestParam(defaultValue = "ASC") String direction) {
    List<org.cbioportal.application.rest.response.GenePanelDTO> dtos =
        GenePanelMapper.INSTANCE.toDtos(
            genePanelRepository.getAllGenePanels(
                projection, pageSize, pageNumber, sortBy, direction));
    if (projection != ProjectionType.DETAILED) {
      dtos.forEach(d -> d.setGenes(null));
    }
    return ResponseEntity.ok(dtos);
  }

  @PostMapping(
      value = "/gene-panels/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<org.cbioportal.application.rest.response.GenePanelDTO>>
      fetchGenePanels(
          @RequestBody(required = false) List<String> genePanelIds,
          @RequestParam(defaultValue = "SUMMARY") ProjectionType projection) {
    if (genePanelIds == null || genePanelIds.isEmpty()) {
      return ResponseEntity.ok(Collections.emptyList());
    }
    List<org.cbioportal.application.rest.response.GenePanelDTO> dtos =
        GenePanelMapper.INSTANCE.toDtos(
            genePanelRepository.fetchGenePanels(genePanelIds, projection));
    if (projection != ProjectionType.DETAILED) {
      dtos.forEach(d -> d.setGenes(null));
    }
    return ResponseEntity.ok(dtos);
  }

  public ResponseEntity<List<org.cbioportal.application.rest.response.GenePanelDTO>>
      fetchGenePanels(List<String> genePanelIds) {
    return fetchGenePanels(genePanelIds, ProjectionType.SUMMARY);
  }

  @GetMapping(value = "/gene-panels/{genePanelId}", produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<org.cbioportal.application.rest.response.GenePanelDTO> getGenePanel(
      @PathVariable String genePanelId) {
    return genePanelRepository
        .getGenePanel(genePanelId, ProjectionType.DETAILED)
        .map(GenePanelMapper.INSTANCE::toDto)
        .map(ResponseEntity::ok)
        .orElseGet(() -> ResponseEntity.notFound().build());
  }

  public record GenePanelDataFilter(String sampleListId, List<String> sampleIds) {}

  public record SampleMolecularIdentifierGroup(
      String molecularProfileId, String sampleId, List<String> sampleIds) {
    public SampleMolecularIdentifierGroup(String molecularProfileId, List<String> sampleIds) {
      this(molecularProfileId, null, sampleIds);
    }
  }

  public record GenePanelDataMultipleStudyFilter(
      List<SampleMolecularIdentifierGroup> sampleMolecularIdentifiers,
      List<String> molecularProfileIds) {}

  @com.fasterxml.jackson.annotation.JsonInclude(
      com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
  public record GenePanelDataDTO(
      String uniqueSampleKey,
      String uniquePatientKey,
      String molecularProfileId,
      String sampleId,
      String patientId,
      String studyId,
      String genePanelId,
      Boolean profiled) {}

  private static GenePanelDataDTO toGenePanelDataDTO(GenePanelData d) {
    String uniqueSampleKey =
        d.sampleId() != null && d.studyId() != null
            ? java.util.Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(
                    (d.sampleId() + ":" + d.studyId())
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8))
            : null;
    String uniquePatientKey =
        d.patientId() != null && d.studyId() != null
            ? java.util.Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(
                    (d.patientId() + ":" + d.studyId())
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8))
            : null;
    return new GenePanelDataDTO(
        uniqueSampleKey,
        uniquePatientKey,
        d.molecularProfileId(),
        d.sampleId(),
        d.patientId(),
        d.studyId(),
        d.genePanelId(),
        d.profiled());
  }

  @PostMapping(
      value = "/gene-panel-data/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<GenePanelDataDTO>> fetchGenePanelData(
      @RequestBody(required = false) GenePanelDataMultipleStudyFilter request) {
    if (request == null) {
      return ResponseEntity.ok(Collections.emptyList());
    }
    if (request.molecularProfileIds() != null && !request.molecularProfileIds().isEmpty()) {
      try (var stream =
          genePanelRepository.streamGenePanelDataByMolecularProfileIds(
              request.molecularProfileIds())) {
        return ResponseEntity.ok(
            stream.map(ColumnStoreGeneController::toGenePanelDataDTO).toList());
      }
    }
    if (request.sampleMolecularIdentifiers() != null
        && !request.sampleMolecularIdentifiers().isEmpty()) {
      Map<String, List<String>> sampleIdsByProfile = new java.util.LinkedHashMap<>();
      for (SampleMolecularIdentifierGroup group : request.sampleMolecularIdentifiers()) {
        if (group.molecularProfileId() == null) {
          continue;
        }
        List<String> bucket =
            sampleIdsByProfile.computeIfAbsent(
                group.molecularProfileId(), k -> new java.util.ArrayList<>());
        if (group.sampleId() != null && !group.sampleId().isBlank()) {
          bucket.add(group.sampleId());
        }
        if (group.sampleIds() != null && !group.sampleIds().isEmpty()) {
          bucket.addAll(group.sampleIds());
        }
      }
      List<GenePanelDataDTO> results = new java.util.ArrayList<>();
      for (Map.Entry<String, List<String>> entry : sampleIdsByProfile.entrySet()) {
        if (!entry.getValue().isEmpty()) {
          genePanelRepository
              .getGenePanelDataBySampleIds(
                  entry.getKey(), entry.getValue().stream().distinct().toList())
              .stream()
              .map(ColumnStoreGeneController::toGenePanelDataDTO)
              .forEach(results::add);
        }
      }
      return ResponseEntity.ok(results);
    }
    return ResponseEntity.ok(Collections.emptyList());
  }

  @PostMapping(
      value = "/molecular-profiles/{molecularProfileId}/gene-panel-data/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<GenePanelDataDTO>> fetchGenePanelDataInProfile(
      @PathVariable String molecularProfileId,
      @RequestBody(required = false) GenePanelDataFilter filter) {
    if (filter == null) {
      return ResponseEntity.ok(Collections.emptyList());
    }
    if (filter.sampleListId() != null && !filter.sampleListId().isBlank()) {
      return ResponseEntity.ok(
          genePanelRepository
              .getGenePanelDataBySampleListId(molecularProfileId, filter.sampleListId())
              .stream()
              .map(ColumnStoreGeneController::toGenePanelDataDTO)
              .toList());
    }
    if (filter.sampleIds() != null && !filter.sampleIds().isEmpty()) {
      return ResponseEntity.ok(
          genePanelRepository
              .getGenePanelDataBySampleIds(molecularProfileId, filter.sampleIds())
              .stream()
              .map(ColumnStoreGeneController::toGenePanelDataDTO)
              .toList());
    }
    return ResponseEntity.ok(Collections.emptyList());
  }

  @GetMapping(value = "/genesets", produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<GenesetDTO>> getAllGenesets(
      @RequestParam(required = false) String keyword,
      @RequestParam(defaultValue = "SUMMARY") String projection,
      @RequestParam(defaultValue = "10000000") int pageSize,
      @RequestParam(defaultValue = "0") int pageNumber,
      @RequestParam(required = false) String sortBy,
      @RequestParam(defaultValue = "ASC") String direction) {
    String dir =
        (sortBy != null && !sortBy.isBlank() && "DESC".equalsIgnoreCase(direction))
            ? "DESC"
            : "ASC";
    StringBuilder sql =
        new StringBuilder(
            """
            SELECT
                external_id,
                name,
                description,
                ref_link
            FROM geneset
            """);
    java.util.Map<String, Object> params = new java.util.LinkedHashMap<>();
    if (keyword != null && !keyword.isBlank()) {
      sql.append(
          " WHERE positionCaseInsensitive(name, :kw) > 0 OR positionCaseInsensitive(description, :kw) > 0");
      params.put("kw", keyword.trim());
    }
    sql.append(" ORDER BY name ").append(dir).append(" LIMIT :limit OFFSET :offset");
    params.put("limit", Math.max(1, pageSize));
    params.put("offset", Math.max(0, pageNumber) * Math.max(1, pageSize));

    List<GenesetDTO> genesets =
        jdbcClient
            .sql(sql.toString())
            .params(params)
            .query(
                (rs, rowNum) ->
                    new GenesetDTO(
                        rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)))
            .list();
    return ResponseEntity.ok(genesets);
  }

  public ResponseEntity<List<GenesetDTO>> getAllGenesets(
      String keyword, String projection, int pageSize, int pageNumber, String direction) {
    return getAllGenesets(keyword, projection, pageSize, pageNumber, null, direction);
  }

  @GetMapping(value = "/genesets/{genesetId}", produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<GenesetDTO> getGeneset(@PathVariable String genesetId) {
    String sql =
        """
        SELECT external_id, name, description, ref_link
        FROM geneset
        WHERE external_id = :genesetId OR name = :genesetId OR toString(id) = :genesetId
        LIMIT 1
        """;
    return jdbcClient
        .sql(sql)
        .param("genesetId", genesetId)
        .query(
            (rs, rowNum) ->
                new GenesetDTO(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)))
        .optional()
        .map(ResponseEntity::ok)
        .orElseGet(() -> ResponseEntity.notFound().build());
  }

  @PostMapping(
      value = "/genesets/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<GenesetDTO>> fetchGenesets(
      @RequestBody(required = false) List<String> genesetIds) {
    if (genesetIds == null || genesetIds.isEmpty()) {
      return ResponseEntity.ok(Collections.emptyList());
    }
    String sql =
        """
        SELECT external_id, name, description, ref_link
        FROM geneset
        WHERE external_id IN (:ids) OR name IN (:ids)
        """;
    List<GenesetDTO> genesets =
        jdbcClient
            .sql(sql)
            .param("ids", genesetIds)
            .query(
                (rs, rowNum) ->
                    new GenesetDTO(
                        rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)))
            .list();
    return ResponseEntity.ok(genesets);
  }

  @GetMapping(value = "/genesets/version", produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<String> getGenesetVersions() {
    String version =
        jdbcClient
            .sql("SELECT geneset_version FROM info LIMIT 1")
            .query((rs, rowNum) -> rs.getString(1))
            .optional()
            .orElse("");
    return ResponseEntity.ok("\"" + (version == null ? "" : version) + "\"");
  }

  @GetMapping(value = "/geneset-hierarchy", produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List> getGenesetHierarchy() {
    String sql =
        """
        SELECT
            node_id,
            node_name,
            parent_id
        FROM geneset_hierarchy_node
        ORDER BY node_id ASC
        """;
    try {
      List nodes =
          jdbcClient
              .sql(sql)
              .query(
                  (rs, rowNum) -> {
                    Map<String, Object> node = new LinkedHashMap<>();
                    node.put("nodeId", rs.getObject("node_id", Long.class));
                    node.put("nodeName", rs.getString("node_name"));
                    node.put("parentId", rs.getObject("parent_id", Long.class));
                    return node;
                  })
              .list();
      return ResponseEntity.ok(nodes);
    } catch (Exception e) {
      return ResponseEntity.ok(Collections.emptyList());
    }
  }

  @org.springframework.security.access.prepost.PreAuthorize(
      "hasPermission(#geneticProfileId, 'GeneticProfileId', 'READ')")
  @PostMapping(
      value = "/geneset-hierarchy/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<Map<String, Object>>> fetchGenesetHierarchyInfo(
      @RequestParam String geneticProfileId,
      @RequestParam(defaultValue = "75") Integer percentile,
      @RequestParam(defaultValue = "0.4") Double scoreThreshold,
      @RequestParam(defaultValue = "0.05") Double pvalueThreshold,
      @RequestParam(required = false) String sampleListId,
      @RequestBody(required = false) List<String> sampleIds) {
    return ResponseEntity.ok(Collections.emptyList());
  }

  @org.springframework.security.access.prepost.PreAuthorize(
      "hasPermission(#geneticProfileId, 'GeneticProfileId', 'READ')")
  @PostMapping(
      value = "/genesets/{genesetId}/expression-correlation/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<Map<String, Object>>> fetchGenesetExpressionCorrelation(
      @PathVariable String genesetId,
      @RequestParam String geneticProfileId,
      @RequestParam(defaultValue = "0.3") Double correlationThreshold,
      @RequestParam(required = false) String sampleListId,
      @RequestBody(required = false) List<String> sampleIds) {
    return ResponseEntity.ok(Collections.emptyList());
  }
}
