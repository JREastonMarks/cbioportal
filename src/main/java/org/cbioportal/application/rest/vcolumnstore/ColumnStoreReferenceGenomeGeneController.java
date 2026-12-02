package org.cbioportal.application.rest.vcolumnstore;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public reference data controller for reference genome gene coordinates (equivalent to legacy
 * {@code ReferenceGenomeGeneController}).
 */
@Tag(name = "Reference Genome Genes", description = " ")
@RestController
@RequestMapping("/api/reference-genome-genes")
public class ColumnStoreReferenceGenomeGeneController {

  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record ReferenceGenomeGeneDTO(
      Integer referenceGenomeId,
      Integer entrezGeneId,
      String hugoGeneSymbol,
      String chromosome,
      String cytoband,
      Long start,
      Long end) {}

  private static final RowMapper<ReferenceGenomeGeneDTO> ROW_MAPPER =
      (rs, rowNum) -> {
        long rawStart = rs.getLong(6);
        Long start = rs.wasNull() ? null : rawStart;
        long rawEnd = rs.getLong(7);
        Long end = rs.wasNull() ? null : rawEnd;
        return new ReferenceGenomeGeneDTO(
            rs.getInt(1),
            rs.getInt(2),
            rs.getString(3),
            rs.getString(4),
            rs.getString(5),
            start,
            end);
      };

  private static final String BASE_SELECT =
      """
      SELECT
          rgg.reference_genome_id,
          rgg.entrez_gene_id,
          g.hugo_gene_symbol,
          rgg.chr,
          rgg.cytoband,
          rgg.start,
          rgg.end
      FROM reference_genome_gene AS rgg
      INNER JOIN reference_genome AS rg ON rgg.reference_genome_id = rg.reference_genome_id
      INNER JOIN gene AS g ON rgg.entrez_gene_id = g.entrez_gene_id
      """;

  private final JdbcClient jdbcClient;
  private final Cache<String, List<ReferenceGenomeGeneDTO>> allByGenomeCache =
      Caffeine.newBuilder().maximumSize(16).expireAfterWrite(30, TimeUnit.MINUTES).build();

  public ColumnStoreReferenceGenomeGeneController(JdbcClient jdbcClient) {
    this.jdbcClient = jdbcClient;
  }

  @GetMapping(value = "/{genomeName}", produces = MediaType.APPLICATION_JSON_VALUE)
  @Operation(description = "Get all reference genes")
  public ResponseEntity<List<ReferenceGenomeGeneDTO>> getAllReferenceGenomeGenes(
      @PathVariable String genomeName) {
    List<ReferenceGenomeGeneDTO> genes =
        allByGenomeCache.get(
            genomeName,
            k ->
                jdbcClient
                    .sql(BASE_SELECT + " WHERE rg.name = :genomeName SETTINGS use_query_cache = 1")
                    .param("genomeName", genomeName)
                    .query(ROW_MAPPER)
                    .list());
    return ResponseEntity.ok(genes);
  }

  @GetMapping(value = "/{genomeName}/{geneId}", produces = MediaType.APPLICATION_JSON_VALUE)
  @Operation(description = "Get a gene of a reference genome of interest")
  public ResponseEntity<ReferenceGenomeGeneDTO> getReferenceGenomeGene(
      @PathVariable String genomeName, @PathVariable Integer geneId) {
    return jdbcClient
        .sql(
            BASE_SELECT
                + " WHERE rg.name = :genomeName AND rgg.entrez_gene_id = :geneId LIMIT 1"
                + " SETTINGS use_query_cache = 1")
        .param("genomeName", genomeName)
        .param("geneId", geneId)
        .query(ROW_MAPPER)
        .optional()
        .map(ResponseEntity::ok)
        .orElseGet(() -> ResponseEntity.notFound().build());
  }

  @PostMapping(
      value = "/{genomeName}/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @Operation(description = "Fetch genes of reference genome of interest")
  public ResponseEntity<List<ReferenceGenomeGeneDTO>> fetchReferenceGenomeGenes(
      @PathVariable String genomeName, @RequestBody(required = false) List<String> geneIds) {
    if (geneIds == null || geneIds.isEmpty()) {
      return ResponseEntity.ok(Collections.emptyList());
    }
    if (isInteger(geneIds.getFirst())) {
      List<Integer> entrezIds =
          geneIds.stream()
              .filter(ColumnStoreReferenceGenomeGeneController::isInteger)
              .map(Integer::parseInt)
              .toList();
      if (entrezIds.isEmpty()) {
        return ResponseEntity.ok(Collections.emptyList());
      }
      List<ReferenceGenomeGeneDTO> genes =
          jdbcClient
              .sql(
                  BASE_SELECT
                      + " WHERE rg.name = :genomeName AND rgg.entrez_gene_id IN (:entrezIds)"
                      + " SETTINGS use_query_cache = 1")
              .param("genomeName", genomeName)
              .param("entrezIds", entrezIds)
              .query(ROW_MAPPER)
              .list();
      return ResponseEntity.ok(genes);
    }
    List<ReferenceGenomeGeneDTO> genes =
        jdbcClient
            .sql(
                BASE_SELECT
                    + " WHERE rg.name = :genomeName AND g.hugo_gene_symbol IN (:symbols)"
                    + " SETTINGS use_query_cache = 1")
            .param("genomeName", genomeName)
            .param("symbols", geneIds)
            .query(ROW_MAPPER)
            .list();
    return ResponseEntity.ok(genes);
  }

  private static boolean isInteger(String s) {
    if (s == null || s.isBlank()) {
      return false;
    }
    try {
      Integer.parseInt(s.trim());
      return true;
    } catch (NumberFormatException e) {
      return false;
    }
  }
}
