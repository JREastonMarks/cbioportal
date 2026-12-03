package org.cbioportal.application.rest.vcolumnstore;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.cbioportal.application.rest.mapper.DiscreteCopyNumberDataMapper;
import org.cbioportal.application.rest.response.DiscreteCopyNumberDataDTO;
import org.cbioportal.application.rest.streaming.JsonStreamingResponseUtil;
import org.cbioportal.application.rest.streaming.MutationJsonWriter;
import org.cbioportal.domain.common.CountMeta;
import org.cbioportal.domain.common.ProjectionType;
import org.cbioportal.domain.genomic.cna.repository.CnaRepository;
import org.cbioportal.domain.genomic.mutation.MutationMeta;
import org.cbioportal.domain.genomic.mutation.MutationMultipleStudyFilter;
import org.cbioportal.domain.genomic.mutation.MutationQueryOptions;
import org.cbioportal.domain.genomic.mutation.SampleMolecularIdentifier;
import org.cbioportal.domain.genomic.mutation.usecase.MutationUseCases;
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
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

@RestController
@RequestMapping("/api")
public class ColumnStoreMolecularProfileAndMutationController {

  private final JdbcClient jdbcClient;
  private final MutationUseCases mutationUseCases;
  private final CnaRepository cnaRepository;
  private final ObjectMapper objectMapper;

  public ColumnStoreMolecularProfileAndMutationController(
      JdbcClient jdbcClient,
      MutationUseCases mutationUseCases,
      CnaRepository cnaRepository,
      ObjectMapper objectMapper) {
    this.jdbcClient = jdbcClient;
    this.mutationUseCases = mutationUseCases;
    this.cnaRepository = cnaRepository;
    this.objectMapper = objectMapper;
  }

  public record MolecularProfileDTO(
      String molecularProfileId,
      String studyId,
      String molecularAlterationType,
      String genericAssayType,
      String datatype,
      String name,
      String description,
      Boolean showProfileInAnalysisTab,
      Boolean patientLevel,
      Double pivotThreshold,
      String sortOrder,
      Object study) {
    public MolecularProfileDTO(
        String molecularProfileId,
        String studyId,
        String molecularAlterationType,
        String datatype,
        String name,
        String description,
        Boolean showProfileInAnalysisTab,
        Boolean patientLevel) {
      this(
          molecularProfileId,
          studyId,
          molecularAlterationType,
          null,
          datatype,
          name,
          description,
          showProfileInAnalysisTab,
          patientLevel,
          null,
          null,
          null);
    }
  }

  public record MolecularProfileFilter(List<String> studyIds, List<String> molecularProfileIds) {}

  @GetMapping(value = "/molecular-profiles", produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<MolecularProfileDTO>> getAllMolecularProfiles(
      @RequestParam(required = false) String studyId) {
    String sql =
        studyId == null || studyId.isBlank()
            ? """
            SELECT
                gp.stable_id AS molecular_profile_id,
                cs.cancer_study_identifier AS study_id,
                gp.genetic_alteration_type AS molecular_alteration_type,
                gp.generic_assay_type,
                gp.datatype,
                gp.name,
                gp.description,
                gp.show_profile_in_analysis_tab,
                gp.patient_level,
                gp.pivot_threshold,
                gp.sort_order
            FROM genetic_profile gp
            INNER JOIN cancer_study cs ON gp.cancer_study_id = cs.cancer_study_id
            LIMIT 1000
            """
            : """
            SELECT
                gp.stable_id AS molecular_profile_id,
                cs.cancer_study_identifier AS study_id,
                gp.genetic_alteration_type AS molecular_alteration_type,
                gp.generic_assay_type,
                gp.datatype,
                gp.name,
                gp.description,
                gp.show_profile_in_analysis_tab,
                gp.patient_level,
                gp.pivot_threshold,
                gp.sort_order
            FROM genetic_profile gp
            INNER JOIN cancer_study cs ON gp.cancer_study_id = cs.cancer_study_id
            WHERE cs.cancer_study_identifier = :studyId
            """;
    var spec = jdbcClient.sql(sql);
    if (studyId != null && !studyId.isBlank()) {
      spec.param("studyId", studyId);
    }
    List<MolecularProfileDTO> profiles =
        spec.query(
                (rs, rowNum) -> {
                  Object pivotObj = rs.getObject(10);
                  Double pivotThreshold = pivotObj instanceof Number n ? n.doubleValue() : null;
                  return new MolecularProfileDTO(
                      rs.getString(1),
                      rs.getString(2),
                      rs.getString(3),
                      rs.getString(4),
                      rs.getString(5),
                      rs.getString(6),
                      rs.getString(7),
                      rs.getBoolean(8),
                      rs.getBoolean(9),
                      pivotThreshold,
                      rs.getString(11),
                      null);
                })
            .list();
    return ResponseEntity.ok(profiles);
  }

  @PostMapping(
      value = "/molecular-profiles/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<MolecularProfileDTO>> fetchMolecularProfilesPost(
      @RequestBody(required = false) MolecularProfileFilter filter,
      @RequestParam(defaultValue = "SUMMARY") String projection) {

    boolean hasStudies =
        filter != null && filter.studyIds() != null && !filter.studyIds().isEmpty();
    boolean hasProfiles =
        filter != null
            && filter.molecularProfileIds() != null
            && !filter.molecularProfileIds().isEmpty();

    StringBuilder sql =
        new StringBuilder(
            """
            SELECT
                gp.stable_id AS molecular_profile_id,
                cs.cancer_study_identifier AS study_id,
                gp.genetic_alteration_type AS molecular_alteration_type,
                gp.generic_assay_type,
                gp.datatype,
                gp.name,
                gp.description,
                gp.show_profile_in_analysis_tab,
                gp.patient_level,
                gp.pivot_threshold,
                gp.sort_order
            FROM genetic_profile gp
            INNER JOIN cancer_study cs ON gp.cancer_study_id = cs.cancer_study_id
            WHERE 1=1
            """);

    if (hasStudies) {
      sql.append(" AND cs.cancer_study_identifier IN (:studyIds)");
    }
    if (hasProfiles) {
      sql.append(" AND gp.stable_id IN (:profileIds)");
    }

    var spec = jdbcClient.sql(sql.toString());
    if (hasStudies) {
      spec.param("studyIds", filter.studyIds());
    }
    if (hasProfiles) {
      spec.param("profileIds", filter.molecularProfileIds());
    }

    List<MolecularProfileDTO> list =
        spec.query(
                (rs, rowNum) -> {
                  Object pivotObj = rs.getObject(10);
                  Double pivotThreshold = pivotObj instanceof Number n ? n.doubleValue() : null;
                  return new MolecularProfileDTO(
                      rs.getString(1),
                      rs.getString(2),
                      rs.getString(3),
                      rs.getString(4),
                      rs.getString(5),
                      rs.getString(6),
                      rs.getString(7),
                      rs.getBoolean(8),
                      rs.getBoolean(9),
                      pivotThreshold,
                      rs.getString(11),
                      null);
                })
            .list();

    return ResponseEntity.ok(list);
  }

  @GetMapping(
      value = "/studies/{studyId}/molecular-profiles",
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<MolecularProfileDTO>> getMolecularProfilesInStudy(
      @PathVariable String studyId) {
    return getAllMolecularProfiles(studyId);
  }

  public record MutationFilter(
      String sampleListId, List<String> sampleIds, List<Integer> entrezGeneIds) {}

  @GetMapping(
      value = "/molecular-profiles/{molecularProfileId}/mutations",
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<StreamingResponseBody> getMutationsInMolecularProfile(
      @PathVariable String molecularProfileId,
      @RequestParam String sampleListId,
      @RequestParam(required = false) Integer entrezGeneId,
      @RequestParam(defaultValue = "SUMMARY") ProjectionType projection,
      @RequestParam(defaultValue = "10000000") Integer pageSize,
      @RequestParam(defaultValue = "0") Integer pageNumber,
      @RequestParam(required = false) String sortBy,
      @RequestParam(defaultValue = "ASC") String direction) {
    MutationFilter filter =
        new MutationFilter(sampleListId, null, entrezGeneId != null ? List.of(entrezGeneId) : null);
    return fetchMutationsInMolecularProfile(
        molecularProfileId, filter, projection, pageSize, pageNumber, sortBy, direction);
  }

  @PostMapping(
      value = "/molecular-profiles/{molecularProfileId}/mutations/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<StreamingResponseBody> fetchMutationsInMolecularProfile(
      @PathVariable String molecularProfileId,
      @RequestBody(required = false) MutationFilter filter,
      @RequestParam(defaultValue = "SUMMARY") ProjectionType projection,
      @RequestParam(defaultValue = "10000000") Integer pageSize,
      @RequestParam(defaultValue = "0") Integer pageNumber,
      @RequestParam(required = false) String sortBy,
      @RequestParam(defaultValue = "ASC") String direction) {

    List<Integer> entrezGeneIds = filter != null ? filter.entrezGeneIds() : null;
    boolean hasExplicitSamples =
        filter != null && filter.sampleIds() != null && !filter.sampleIds().isEmpty();
    boolean hasSampleList =
        !hasExplicitSamples
            && filter != null
            && filter.sampleListId() != null
            && !filter.sampleListId().isBlank();

    if (hasSampleList) {
      String sampleListId = filter.sampleListId();
      if (projection == ProjectionType.META) {
        HttpHeaders responseHeaders = new HttpHeaders();
        MutationMeta meta =
            mutationUseCases
                .fetchMetaMutationsUseCase()
                .executeBySampleListId(molecularProfileId, sampleListId, entrezGeneIds);
        responseHeaders.add(
            JsonStreamingResponseUtil.TOTAL_COUNT_HEADER, String.valueOf(meta.totalCount()));
        responseHeaders.add(
            JsonStreamingResponseUtil.SAMPLE_COUNT_HEADER, String.valueOf(meta.sampleCount()));
        return new ResponseEntity<>(responseHeaders, HttpStatus.OK);
      }

      MutationQueryOptions options =
          new MutationQueryOptions(projection, pageSize, pageNumber, sortBy, direction, false);
      return JsonStreamingResponseUtil.streamArrayWithWriter(
          objectMapper,
          () ->
              mutationUseCases
                  .fetchAllMutationsInProfileUseCase()
                  .streamBySampleListId(molecularProfileId, sampleListId, entrezGeneIds, options),
          MutationJsonWriter::write,
          null);
    }

    List<SampleMolecularIdentifier> smis =
        hasExplicitSamples
            ? filter.sampleIds().stream()
                .map(sid -> new SampleMolecularIdentifier(molecularProfileId, sid))
                .toList()
            : null;

    MutationMultipleStudyFilter multiFilter =
        new MutationMultipleStudyFilter(
            smis, smis == null ? List.of(molecularProfileId) : null, entrezGeneIds);

    if (projection == ProjectionType.META) {
      HttpHeaders responseHeaders = new HttpHeaders();
      MutationMeta meta = mutationUseCases.fetchMetaMutationsUseCase().execute(multiFilter);
      responseHeaders.add(
          JsonStreamingResponseUtil.TOTAL_COUNT_HEADER, String.valueOf(meta.totalCount()));
      responseHeaders.add(
          JsonStreamingResponseUtil.SAMPLE_COUNT_HEADER, String.valueOf(meta.sampleCount()));
      return new ResponseEntity<>(responseHeaders, HttpStatus.OK);
    }

    MutationQueryOptions options =
        new MutationQueryOptions(projection, pageSize, pageNumber, sortBy, direction, false);

    return JsonStreamingResponseUtil.streamArrayWithWriter(
        objectMapper,
        () -> mutationUseCases.fetchAllMutationsInProfileUseCase().stream(multiFilter, options),
        MutationJsonWriter::write,
        null);
  }

  @GetMapping(
      value = "/molecular-profiles/{molecularProfileId}",
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<MolecularProfileDTO> getMolecularProfile(
      @PathVariable String molecularProfileId) {
    String sql =
        """
        SELECT
            gp.stable_id AS molecular_profile_id,
            cs.cancer_study_identifier AS study_id,
            gp.genetic_alteration_type AS molecular_alteration_type,
            gp.datatype,
            gp.name,
            gp.description,
            gp.show_profile_in_analysis_tab,
            gp.patient_level
        FROM genetic_profile gp
        INNER JOIN cancer_study cs ON gp.cancer_study_id = cs.cancer_study_id
        WHERE gp.stable_id = :id
        LIMIT 1
        """;
    return jdbcClient
        .sql(sql)
        .param("id", molecularProfileId)
        .query(
            (rs, rowNum) ->
                new MolecularProfileDTO(
                    rs.getString("molecular_profile_id"),
                    rs.getString("study_id"),
                    rs.getString("molecular_alteration_type"),
                    rs.getString("datatype"),
                    rs.getString("name"),
                    rs.getString("description"),
                    rs.getBoolean("show_profile_in_analysis_tab"),
                    rs.getBoolean("patient_level")))
        .optional()
        .map(ResponseEntity::ok)
        .orElseGet(() -> ResponseEntity.notFound().build());
  }

  private static List<Integer> resolveDiscreteCnaEventTypes(String eventType) {
    if (eventType == null || "ALL".equalsIgnoreCase(eventType)) {
      return List.of(-2, -1, 0, 1, 2);
    }
    return switch (eventType.toUpperCase()) {
      case "HOMDEL_AND_AMP" -> List.of(-2, 2);
      case "HOMDEL" -> List.of(-2);
      case "AMP" -> List.of(2);
      case "GAIN" -> List.of(1);
      case "HETLOSS" -> List.of(-1);
      case "DIPLOID" -> List.of(0);
      default -> List.of(-2, 2);
    };
  }

  @GetMapping(
      value = "/molecular-profiles/{molecularProfileId}/discrete-copy-number",
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<StreamingResponseBody> getDiscreteCopyNumbers(
      @PathVariable String molecularProfileId,
      @RequestParam String sampleListId,
      @RequestParam(defaultValue = "HOMDEL_AND_AMP") String discreteCopyNumberEventType,
      @RequestParam(defaultValue = "SUMMARY") ProjectionType projection) {
    MutationFilter filter = new MutationFilter(sampleListId, null, null);
    return fetchDiscreteCopyNumbers(
        molecularProfileId, filter, discreteCopyNumberEventType, projection);
  }

  @PostMapping(
      value = "/molecular-profiles/{molecularProfileId}/discrete-copy-number/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<StreamingResponseBody> fetchDiscreteCopyNumbers(
      @PathVariable String molecularProfileId,
      @RequestBody(required = false) MutationFilter filter,
      @RequestParam(defaultValue = "HOMDEL_AND_AMP") String discreteCopyNumberEventType,
      @RequestParam(defaultValue = "SUMMARY") ProjectionType projection) {
    List<Integer> altTypes = resolveDiscreteCnaEventTypes(discreteCopyNumberEventType);
    List<Integer> geneIds = filter != null ? filter.entrezGeneIds() : null;
    boolean useSampleList =
        filter != null && filter.sampleListId() != null && !filter.sampleListId().isBlank();
    List<String> sampleIds = filter != null ? filter.sampleIds() : null;

    if (projection == ProjectionType.META) {
      CountMeta meta =
          useSampleList
              ? cnaRepository.getMetaDiscreteCopyNumbersBySampleListId(
                  molecularProfileId, filter.sampleListId(), geneIds, altTypes)
              : cnaRepository.getMetaDiscreteCopyNumbersBySampleIds(
                  molecularProfileId, sampleIds != null ? sampleIds : List.of(), geneIds, altTypes);
      HttpHeaders headers = new HttpHeaders();
      headers.add(JsonStreamingResponseUtil.TOTAL_COUNT_HEADER, String.valueOf(meta.totalCount()));
      return new ResponseEntity<>(headers, HttpStatus.OK);
    }

    return JsonStreamingResponseUtil.streamArray(
        objectMapper,
        DiscreteCopyNumberDataDTO.class,
        () ->
            useSampleList
                ? cnaRepository.streamDiscreteCopyNumbersBySampleListId(
                    molecularProfileId, filter.sampleListId(), geneIds, altTypes, projection)
                : cnaRepository.streamDiscreteCopyNumbersBySampleIds(
                    molecularProfileId,
                    sampleIds != null ? sampleIds : List.of(),
                    geneIds,
                    altTypes,
                    projection),
        DiscreteCopyNumberDataMapper.INSTANCE::toDto,
        null);
  }

  @GetMapping(
      value = "/molecular-profiles/{molecularProfileId}/molecular-data",
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<Map<String, Object>>> getMolecularDataInProfile(
      @PathVariable String molecularProfileId,
      @RequestParam(required = false) String sampleListId,
      @RequestParam(required = false) Integer entrezGeneId,
      @RequestParam(defaultValue = "SUMMARY") String projection) {
    MutationFilter filter =
        new MutationFilter(sampleListId, null, entrezGeneId != null ? List.of(entrezGeneId) : null);
    return fetchMolecularDataInProfile(molecularProfileId, filter, projection);
  }

  private record ProfileSamplesMeta(
      int geneticProfileId, String studyId, String orderedSampleList) {}

  private record SampleMetaRow(int internalId, String sampleId, String patientId, String studyId) {}

  private record GeneAlterationRow(
      int entrezGeneId, String hugoGeneSymbol, String type, String values) {}

  @PostMapping(
      value = "/molecular-profiles/{molecularProfileId}/molecular-data/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<Map<String, Object>>> fetchMolecularDataInProfile(
      @PathVariable String molecularProfileId,
      @RequestBody(required = false) MutationFilter filter,
      @RequestParam(defaultValue = "SUMMARY") String projection) {
    List<Map<String, Object>> result =
        loadNumericMolecularDataForProfile(molecularProfileId, filter, projection);
    if ("META".equalsIgnoreCase(projection)) {
      org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();
      headers.add(
          org.cbioportal.application.rest.streaming.JsonStreamingResponseUtil.TOTAL_COUNT_HEADER,
          String.valueOf(result.size()));
      return new ResponseEntity<>(headers, org.springframework.http.HttpStatus.OK);
    }
    return ResponseEntity.ok(result);
  }

  private List<Map<String, Object>> loadNumericMolecularDataForProfile(
      String molecularProfileId, MutationFilter filter, String projection) {
    ProfileSamplesMeta meta =
        jdbcClient
            .sql(
                """
                SELECT
                    gp.genetic_profile_id,
                    cs.cancer_study_identifier,
                    gps.ordered_sample_list
                FROM genetic_profile gp
                INNER JOIN cancer_study cs ON gp.cancer_study_id = cs.cancer_study_id
                INNER JOIN genetic_profile_samples gps
                    ON gp.genetic_profile_id = gps.genetic_profile_id
                WHERE gp.stable_id = :profileId
                LIMIT 1
                """)
            .param("profileId", molecularProfileId)
            .query(
                (rs, rowNum) ->
                    new ProfileSamplesMeta(rs.getInt(1), rs.getString(2), rs.getString(3)))
            .optional()
            .orElse(null);

    if (meta == null || meta.orderedSampleList() == null || meta.orderedSampleList().isBlank()) {
      return Collections.emptyList();
    }

    String[] orderedParts = meta.orderedSampleList().split(",");
    Map<Integer, Integer> internalIdToIndex = new LinkedHashMap<>(orderedParts.length * 2);
    for (int i = 0; i < orderedParts.length; i++) {
      String token = orderedParts[i].trim();
      if (!token.isEmpty()) {
        try {
          internalIdToIndex.put(Integer.parseInt(token), i);
        } catch (NumberFormatException ignored) {
          // skip malformed entry
        }
      }
    }
    if (internalIdToIndex.isEmpty()) {
      return Collections.emptyList();
    }

    List<SampleMetaRow> samples;
    if (filter != null && filter.sampleListId() != null && !filter.sampleListId().isBlank()) {
      samples =
          jdbcClient
              .sql(
                  """
                  SELECT
                      sd.internal_id,
                      sd.sample_stable_id,
                      sd.patient_stable_id,
                      sd.cancer_study_identifier
                  FROM sample_derived sd
                  WHERE sd.cancer_study_identifier = :studyId
                    AND sd.internal_id IN (
                        SELECT sll.sample_id
                        FROM sample_list_list sll
                        INNER JOIN sample_list sl ON sll.list_id = sl.list_id
                        WHERE sl.stable_id = :sampleListId
                    )
                  """)
              .param("studyId", meta.studyId())
              .param("sampleListId", filter.sampleListId())
              .query(
                  (rs, rowNum) ->
                      new SampleMetaRow(
                          rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4)))
              .list();
    } else if (filter != null && filter.sampleIds() != null && !filter.sampleIds().isEmpty()) {
      java.util.Set<String> requestedSamples = new java.util.LinkedHashSet<>(filter.sampleIds());
      if (requestedSamples.size() < 1000) {
        samples =
            jdbcClient
                .sql(
                    """
                    SELECT
                        sd.internal_id,
                        sd.sample_stable_id,
                        sd.patient_stable_id,
                        sd.cancer_study_identifier
                    FROM sample_derived sd
                    WHERE sd.cancer_study_identifier = :studyId
                      AND sd.sample_stable_id IN (:sampleIds)
                    """)
                .param("studyId", meta.studyId())
                .param("sampleIds", requestedSamples)
                .query(
                    (rs, rowNum) ->
                        new SampleMetaRow(
                            rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4)))
                .list();
      } else {
        samples =
            jdbcClient
                .sql(
                    """
                    SELECT
                        sd.internal_id,
                        sd.sample_stable_id,
                        sd.patient_stable_id,
                        sd.cancer_study_identifier
                    FROM sample_derived sd
                    WHERE sd.cancer_study_identifier = :studyId
                    """)
                .param("studyId", meta.studyId())
                .query(
                    (rs, rowNum) ->
                        new SampleMetaRow(
                            rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4)))
                .list()
                .stream()
                .filter(s -> requestedSamples.contains(s.sampleId()))
                .toList();
      }
    } else {
      samples =
          jdbcClient
              .sql(
                  """
                  SELECT
                      sd.internal_id,
                      sd.sample_stable_id,
                      sd.patient_stable_id,
                      sd.cancer_study_identifier
                  FROM sample_derived sd
                  WHERE sd.cancer_study_identifier = :studyId
                  """)
              .param("studyId", meta.studyId())
              .query(
                  (rs, rowNum) ->
                      new SampleMetaRow(
                          rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4)))
              .list();
    }

    List<SampleMetaRow> matchedSamples =
        samples.stream().filter(s -> internalIdToIndex.containsKey(s.internalId())).toList();
    if (matchedSamples.isEmpty()) {
      return Collections.emptyList();
    }

    StringBuilder altSql =
        new StringBuilder(
            """
            SELECT
                g.entrez_gene_id,
                g.hugo_gene_symbol,
                g.type,
                ga.values
            FROM genetic_alteration ga
            INNER JOIN gene g ON ga.genetic_entity_id = g.genetic_entity_id
            WHERE ga.genetic_profile_id = :gpId
            """);
    Map<String, Object> altParams = new LinkedHashMap<>();
    altParams.put("gpId", meta.geneticProfileId());
    if (filter != null && filter.entrezGeneIds() != null && !filter.entrezGeneIds().isEmpty()) {
      altSql.append(" AND g.entrez_gene_id IN (:geneIds)");
      altParams.put("geneIds", filter.entrezGeneIds());
    }

    List<GeneAlterationRow> geneRows =
        jdbcClient
            .sql(altSql.toString())
            .params(altParams)
            .query(
                (rs, rowNum) ->
                    new GeneAlterationRow(
                        rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4)))
            .list();
    if (geneRows.isEmpty()) {
      return Collections.emptyList();
    }

    boolean detailed = "DETAILED".equalsIgnoreCase(projection);
    boolean idOnly = "ID".equalsIgnoreCase(projection);
    List<Map<String, Object>> result = new java.util.ArrayList<>();

    for (GeneAlterationRow geneRow : geneRows) {
      if (geneRow.values() == null) {
        continue;
      }
      String[] vals = geneRow.values().split(",", -1);
      Map<String, Object> geneObj = null;
      if (detailed) {
        geneObj = new LinkedHashMap<>();
        geneObj.put("entrezGeneId", geneRow.entrezGeneId());
        geneObj.put("hugoGeneSymbol", geneRow.hugoGeneSymbol());
        if (geneRow.type() != null) {
          geneObj.put("type", geneRow.type());
        }
      }
      for (SampleMetaRow sample : matchedSamples) {
        Integer idx = internalIdToIndex.get(sample.internalId());
        if (idx == null || idx >= vals.length) {
          continue;
        }
        String rawVal = vals[idx].trim();
        if (rawVal.isEmpty() || "NA".equalsIgnoreCase(rawVal) || "NaN".equalsIgnoreCase(rawVal)) {
          continue;
        }
        double numericVal;
        try {
          numericVal = Double.parseDouble(rawVal);
          if (!Double.isFinite(numericVal)) {
            continue;
          }
        } catch (NumberFormatException e) {
          continue;
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put(
            "uniqueSampleKey",
            org.cbioportal.domain.common.StudyTokenUtils.calculateBase64(
                sample.sampleId(), sample.studyId()));
        m.put(
            "uniquePatientKey",
            org.cbioportal.domain.common.StudyTokenUtils.calculateBase64(
                sample.patientId(), sample.studyId()));
        m.put("molecularProfileId", molecularProfileId);
        m.put("sampleId", sample.sampleId());
        m.put("patientId", sample.patientId());
        m.put("studyId", sample.studyId());
        m.put("entrezGeneId", geneRow.entrezGeneId());
        if (!idOnly) {
          m.put("value", numericVal);
        }
        if (detailed) {
          m.put("gene", geneObj);
        }
        result.add(m);
      }
    }
    return result;
  }

  @PostMapping(
      value = "/molecular-data/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<Map<String, Object>>> fetchMolecularDataMultiProfile(
      @RequestBody(required = false) MutationMultipleStudyFilter filter,
      @RequestParam(defaultValue = "SUMMARY") String projection) {
    if (filter == null
        || (!filter.hasMolecularProfileIds()
            && (filter.sampleMolecularIdentifiers() == null
                || filter.sampleMolecularIdentifiers().isEmpty()))) {
      return ResponseEntity.ok(Collections.emptyList());
    }

    List<Map<String, Object>> combined = new java.util.ArrayList<>();
    if (filter.hasMolecularProfileIds()) {
      for (String profileId : filter.molecularProfileIds().stream().distinct().toList()) {
        combined.addAll(
            loadNumericMolecularDataForProfile(
                profileId, new MutationFilter(null, null, filter.entrezGeneIds()), projection));
      }
    } else {
      Map<String, List<String>> samplesByProfile = new LinkedHashMap<>();
      for (SampleMolecularIdentifier smi : filter.sampleMolecularIdentifiers()) {
        if (smi != null && smi.molecularProfileId() != null && smi.sampleId() != null) {
          samplesByProfile
              .computeIfAbsent(smi.molecularProfileId(), k -> new java.util.ArrayList<>())
              .add(smi.sampleId());
        }
      }
      for (var entry : samplesByProfile.entrySet()) {
        combined.addAll(
            loadNumericMolecularDataForProfile(
                entry.getKey(),
                new MutationFilter(null, entry.getValue(), filter.entrezGeneIds()),
                projection));
      }
    }

    if ("META".equalsIgnoreCase(projection)) {
      org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();
      headers.add(
          org.cbioportal.application.rest.streaming.JsonStreamingResponseUtil.TOTAL_COUNT_HEADER,
          String.valueOf(combined.size()));
      return new ResponseEntity<>(headers, org.springframework.http.HttpStatus.OK);
    }
    return ResponseEntity.ok(combined);
  }

  public record VariantCountIdentifier(Integer entrezGeneId, String keyword) {}

  public record VariantCountDTO(
      String molecularProfileId,
      Integer entrezGeneId,
      String keyword,
      long numberOfSamples,
      long numberOfSamplesWithMutationInGene,
      long numberOfSamplesWithKeyword) {}

  @PostMapping(
      value = "/molecular-profiles/{molecularProfileId}/variant-counts/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<VariantCountDTO>> fetchVariantCounts(
      @PathVariable String molecularProfileId,
      @RequestBody(required = false) List<VariantCountIdentifier> variants) {
    if (variants == null || variants.isEmpty()) {
      return ResponseEntity.ok(Collections.emptyList());
    }
    List<Integer> geneIds =
        variants.stream()
            .map(VariantCountIdentifier::entrezGeneId)
            .filter(java.util.Objects::nonNull)
            .distinct()
            .toList();
    if (geneIds.isEmpty()) {
      return ResponseEntity.ok(Collections.emptyList());
    }
    List<String> keywords =
        variants.stream()
            .map(VariantCountIdentifier::keyword)
            .filter(k -> k != null && !k.isBlank())
            .distinct()
            .toList();

    try {
      long totalSamples =
          jdbcClient
              .sql(
                  """
                  SELECT COUNT(DISTINCT sp.sample_id)
                  FROM sample_profile sp
                  INNER JOIN genetic_profile gp ON sp.genetic_profile_id = gp.genetic_profile_id
                  WHERE gp.stable_id = :profileId
                  """)
              .param("profileId", molecularProfileId)
              .query((rs, rowNum) -> rs.getLong(1))
              .single();

      Map<Integer, Long> geneCounts = new LinkedHashMap<>();
      jdbcClient
          .sql(
              """
                  SELECT entrezGeneId, COUNT(DISTINCT sampleInternalId) AS cnt
                  FROM mutation_derived
                  WHERE molecularProfileId = :profileId
                    AND entrezGeneId IN (:geneIds)
                  GROUP BY entrezGeneId
                  """)
          .param("profileId", molecularProfileId)
          .param("geneIds", geneIds)
          .query(
              (rs, rowNum) -> {
                geneCounts.put(rs.getInt(1), rs.getLong(2));
                return null;
              })
          .list();

      Map<String, Long> keywordCounts = new LinkedHashMap<>();
      if (!keywords.isEmpty()) {
        jdbcClient
            .sql(
                """
                    SELECT entrezGeneId, keyword, COUNT(DISTINCT sampleInternalId) AS cnt
                    FROM mutation_derived
                    WHERE molecularProfileId = :profileId
                      AND entrezGeneId IN (:geneIds)
                      AND keyword IN (:keywords)
                    GROUP BY entrezGeneId, keyword
                    """)
            .param("profileId", molecularProfileId)
            .param("geneIds", geneIds)
            .param("keywords", keywords)
            .query(
                (rs, rowNum) -> {
                  keywordCounts.put(rs.getInt(1) + "\u0000" + rs.getString(2), rs.getLong(3));
                  return null;
                })
            .list();
      }

      List<VariantCountDTO> result = new java.util.ArrayList<>();
      for (VariantCountIdentifier v : variants) {
        if (v.entrezGeneId() == null) {
          continue;
        }
        long geneCnt = geneCounts.getOrDefault(v.entrezGeneId(), 0L);
        long kwCnt =
            v.keyword() != null
                ? keywordCounts.getOrDefault(v.entrezGeneId() + "\u0000" + v.keyword(), 0L)
                : 0L;
        if (geneCnt > 0 || kwCnt > 0) {
          result.add(
              new VariantCountDTO(
                  molecularProfileId, v.entrezGeneId(), v.keyword(), totalSamples, geneCnt, kwCnt));
        }
      }
      return ResponseEntity.ok(result);
    } catch (Exception e) {
      return ResponseEntity.ok(Collections.emptyList());
    }
  }
}
