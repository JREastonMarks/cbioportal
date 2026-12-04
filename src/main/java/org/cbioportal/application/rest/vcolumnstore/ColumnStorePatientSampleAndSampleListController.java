package org.cbioportal.application.rest.vcolumnstore;

import com.fasterxml.jackson.annotation.JsonRawValue;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Collections;
import java.util.List;
import java.util.Map;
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
public class ColumnStorePatientSampleAndSampleListController {

  private final JdbcClient jdbcClient;

  public ColumnStorePatientSampleAndSampleListController(JdbcClient jdbcClient) {
    this.jdbcClient = jdbcClient;
  }

  public record SampleListDTO(
      String sampleListId,
      String studyId,
      String name,
      String description,
      String category,
      List<String> sampleIds,
      Integer sampleCount) {}

  public record CancerStudyFetchDTO(
      String studyId,
      Integer cancerStudyId,
      String cancerTypeId,
      Map<String, String> cancerType,
      String name,
      String shortName,
      String description,
      Boolean publicStudy,
      String pmid,
      String citation,
      String groups,
      Integer status,
      String importDate,
      String referenceGenome,
      Integer allSampleCount,
      Integer sequencedSampleCount,
      Integer cnaSampleCount,
      Integer mrnaRnaSeqSampleCount,
      Integer mrnaRnaSeqV2SampleCount,
      Integer mrnaMicroarraySampleCount,
      Integer miRnaSampleCount,
      Integer methylationHm27SampleCount,
      Integer rppaSampleCount,
      Integer massSpectrometrySampleCount,
      Integer completeSampleCount,
      Integer structuralVariantSampleCount,
      Boolean readPermission) {}

  public record RawJsonPayload(@JsonValue @JsonRawValue String json) {}

  @GetMapping(value = "/sample-lists", produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<SampleListDTO>> getAllSampleLists(
      @RequestParam(required = false) String studyId,
      @RequestParam(defaultValue = "SUMMARY") String projection,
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
    boolean detailed = "DETAILED".equalsIgnoreCase(projection);
    String sql =
        studyId == null || studyId.isBlank()
            ? """
				SELECT
				    sl.stable_id AS sample_list_id,
				    cs.cancer_study_identifier AS study_id,
				    sl.name,
				    sl.description,
				    sl.category
				FROM sample_list sl
				INNER JOIN cancer_study cs ON sl.cancer_study_id = cs.cancer_study_id
				ORDER BY sl.stable_id %s
				LIMIT :limit OFFSET :offset
				"""
                .formatted(dir)
            : """
				SELECT
				    sl.stable_id AS sample_list_id,
				    cs.cancer_study_identifier AS study_id,
				    sl.name,
				    sl.description,
				    sl.category
				FROM sample_list sl
				INNER JOIN cancer_study cs ON sl.cancer_study_id = cs.cancer_study_id
				WHERE cs.cancer_study_identifier = :studyId
				ORDER BY sl.stable_id %s
				LIMIT :limit OFFSET :offset
				"""
                .formatted(dir);
    var spec = jdbcClient.sql(sql).param("limit", safeSize).param("offset", offset);
    if (studyId != null && !studyId.isBlank()) {
      spec.param("studyId", studyId);
    }
    List<SampleListDTO> list =
        spec.query(
                (rs, rowNum) ->
                    new SampleListDTO(
                        rs.getString(1),
                        rs.getString(2),
                        rs.getString(3),
                        rs.getString(4),
                        rs.getString(5),
                        null,
                        null))
            .list();
    return ResponseEntity.ok(detailed ? attachSampleIds(list) : list);
  }

  public ResponseEntity<List<SampleListDTO>> getAllSampleLists(String studyId) {
    return getAllSampleLists(studyId, "SUMMARY", 10000000, 0, null, "ASC");
  }

  private List<SampleListDTO> attachSampleIds(List<SampleListDTO> lists) {
    if (lists.isEmpty()) {
      return lists;
    }
    List<String> ids = lists.stream().map(SampleListDTO::sampleListId).toList();
    java.util.Map<String, List<String>> map = new java.util.LinkedHashMap<>();
    jdbcClient
        .sql(
            """
            SELECT sl.stable_id, s.stable_id
            FROM sample_list sl
            INNER JOIN sample_list_list sll ON sl.list_id = sll.list_id
            INNER JOIN sample s ON sll.sample_id = s.internal_id
            WHERE sl.stable_id IN (:ids)
            ORDER BY s.stable_id ASC
            """)
        .param("ids", ids)
        .query(
            (rs, rowNum) -> {
              map.computeIfAbsent(rs.getString(1), k -> new java.util.ArrayList<>())
                  .add(rs.getString(2));
              return null;
            })
        .list();
    return lists.stream()
        .map(
            sl -> {
              List<String> sids = map.getOrDefault(sl.sampleListId(), Collections.emptyList());
              return new SampleListDTO(
                  sl.sampleListId(),
                  sl.studyId(),
                  sl.name(),
                  sl.description(),
                  sl.category(),
                  sids,
                  sids.size());
            })
        .toList();
  }

  @PostMapping(
      value = "/sample-lists/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<SampleListDTO>> fetchSampleLists(
      @RequestBody(required = false) List<String> sampleListIds,
      @RequestParam(defaultValue = "SUMMARY") String projection) {
    if (sampleListIds == null || sampleListIds.isEmpty()) {
      return getAllSampleLists(null, projection, 10000000, 0, null, "ASC");
    }
    boolean detailed = "DETAILED".equalsIgnoreCase(projection);
    String sql =
        """
				SELECT
				    sl.stable_id AS sample_list_id,
				    cs.cancer_study_identifier AS study_id,
				    sl.name,
				    sl.description,
				    sl.category
				FROM sample_list sl
				INNER JOIN cancer_study cs ON sl.cancer_study_id = cs.cancer_study_id
				WHERE sl.stable_id IN (:ids)
				""";
    List<SampleListDTO> list =
        jdbcClient
            .sql(sql)
            .param("ids", sampleListIds)
            .query(
                (rs, rowNum) ->
                    new SampleListDTO(
                        rs.getString(1),
                        rs.getString(2),
                        rs.getString(3),
                        rs.getString(4),
                        rs.getString(5),
                        null,
                        null))
            .list();
    return ResponseEntity.ok(detailed ? attachSampleIds(list) : list);
  }

  public ResponseEntity<List<SampleListDTO>> fetchSampleLists(List<String> sampleListIds) {
    return fetchSampleLists(sampleListIds, "SUMMARY");
  }

  @GetMapping(value = "/sample-lists/{sampleListId}", produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<SampleListDTO> getSampleList(@PathVariable String sampleListId) {
    String sql =
        """
				SELECT
				    sl.stable_id AS sample_list_id,
				    cs.cancer_study_identifier AS study_id,
				    sl.name,
				    sl.description,
				    sl.category
				FROM sample_list sl
				INNER JOIN cancer_study cs ON sl.cancer_study_id = cs.cancer_study_id
				WHERE sl.stable_id = :id
				LIMIT 1
				""";
    return jdbcClient
        .sql(sql)
        .param("id", sampleListId)
        .query(
            (rs, rowNum) ->
                new SampleListDTO(
                    rs.getString(1),
                    rs.getString(2),
                    rs.getString(3),
                    rs.getString(4),
                    rs.getString(5),
                    null,
                    null))
        .optional()
        .map(sl -> attachSampleIds(List.of(sl)).get(0))
        .map(ResponseEntity::ok)
        .orElseGet(() -> ResponseEntity.notFound().build());
  }

  @GetMapping(
      value = "/sample-lists/{sampleListId}/sample-ids",
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<String>> getAllSampleIdsInSampleList(
      @PathVariable String sampleListId) {
    String sql =
        """
				SELECT s.stable_id
				FROM sample_list sl
				INNER JOIN sample_list_list sll ON sl.list_id = sll.list_id
				INNER JOIN sample s ON sll.sample_id = s.internal_id
				WHERE sl.stable_id = :id
				""";
    List<String> ids = jdbcClient.sql(sql).param("id", sampleListId).query(String.class).list();
    return ResponseEntity.ok(ids);
  }

  @GetMapping(value = "/studies/{studyId}/tags", produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<Object> getTagsInStudy(@PathVariable String studyId) {
    String sql =
        """
				SELECT cst.tags
				FROM cancer_study_tags cst
				INNER JOIN cancer_study cs ON cst.cancer_study_id = cs.cancer_study_id
				WHERE cs.cancer_study_identifier = :studyId
				LIMIT 1
				""";
    try {
      return jdbcClient
          .sql(sql)
          .param("studyId", studyId)
          .query(String.class)
          .optional()
          .filter(raw -> !raw.isBlank())
          .<ResponseEntity<Object>>map(raw -> ResponseEntity.ok(new RawJsonPayload(raw)))
          .orElseGet(() -> ResponseEntity.ok(Collections.emptyMap()));
    } catch (Exception e) {
      return ResponseEntity.ok(Collections.emptyMap());
    }
  }

  @GetMapping(
      value = "/studies/{studyId}/sample-lists",
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<SampleListDTO>> getAllSampleListsInStudy(
      @PathVariable String studyId,
      @RequestParam(defaultValue = "SUMMARY") String projection,
      @RequestParam(defaultValue = "10000000") int pageSize,
      @RequestParam(defaultValue = "0") int pageNumber,
      @RequestParam(required = false) String sortBy,
      @RequestParam(defaultValue = "ASC") String direction) {
    return getAllSampleLists(studyId, projection, pageSize, pageNumber, sortBy, direction);
  }

  public ResponseEntity<List<SampleListDTO>> getAllSampleListsInStudy(String studyId) {
    return getAllSampleLists(studyId, "SUMMARY", 10000000, 0, null, "ASC");
  }
}
