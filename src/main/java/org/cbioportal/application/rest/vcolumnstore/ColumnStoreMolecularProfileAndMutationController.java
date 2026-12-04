package org.cbioportal.application.rest.vcolumnstore;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.cbioportal.application.rest.mapper.DiscreteCopyNumberDataMapper;
import org.cbioportal.application.rest.mapper.GeneMapper;
import org.cbioportal.application.rest.mapper.MolecularProfileMapper;
import org.cbioportal.application.rest.response.DiscreteCopyNumberDataDTO;
import org.cbioportal.application.rest.response.MolecularProfileDTO;
import org.cbioportal.application.rest.response.NumericGeneMolecularDataDTO;
import org.cbioportal.application.rest.streaming.JsonStreamingResponseUtil;
import org.cbioportal.application.rest.streaming.MutationJsonWriter;
import org.cbioportal.domain.common.CountMeta;
import org.cbioportal.domain.common.ProjectionType;
import org.cbioportal.domain.common.StudyTokenUtils;
import org.cbioportal.domain.genomic.cna.repository.CnaRepository;
import org.cbioportal.domain.genomic.moleculardata.FetchMolecularDataUseCase;
import org.cbioportal.domain.genomic.moleculardata.NumericGeneMolecularData;
import org.cbioportal.domain.genomic.mutation.MutationMeta;
import org.cbioportal.domain.genomic.mutation.MutationMultipleStudyFilter;
import org.cbioportal.domain.genomic.mutation.MutationQueryOptions;
import org.cbioportal.domain.genomic.mutation.SampleMolecularIdentifier;
import org.cbioportal.domain.genomic.mutation.usecase.MutationUseCases;
import org.cbioportal.domain.profile.MolecularProfile;
import org.cbioportal.domain.profile.usecase.MolecularProfileUseCases;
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
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

@RestController
@RequestMapping("/api")
public class ColumnStoreMolecularProfileAndMutationController {

  private final JdbcClient jdbcClient;
  private final MutationUseCases mutationUseCases;
  private final CnaRepository cnaRepository;
  private final MolecularProfileUseCases molecularProfileUseCases;
  private final FetchMolecularDataUseCase fetchMolecularDataUseCase;
  private final ObjectMapper objectMapper;

  public ColumnStoreMolecularProfileAndMutationController(
      JdbcClient jdbcClient,
      MutationUseCases mutationUseCases,
      CnaRepository cnaRepository,
      MolecularProfileUseCases molecularProfileUseCases,
      FetchMolecularDataUseCase fetchMolecularDataUseCase,
      ObjectMapper objectMapper) {
    this.jdbcClient = jdbcClient;
    this.fetchMolecularDataUseCase = fetchMolecularDataUseCase;
    this.molecularProfileUseCases = molecularProfileUseCases;
    this.mutationUseCases = mutationUseCases;
    this.cnaRepository = cnaRepository;
    this.objectMapper = objectMapper;
  }

  public record MolecularProfileFilter(List<String> studyIds, List<String> molecularProfileIds) {}

  @GetMapping(value = "/molecular-profiles", produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<MolecularProfileDTO>> getAllMolecularProfiles(
      @RequestParam(defaultValue = "SUMMARY") ProjectionType projection,
      @RequestParam(defaultValue = "10000000") int pageSize,
      @RequestParam(defaultValue = "0") int pageNumber,
      @RequestParam(required = false) MolecularProfileSortBy sortBy,
      @RequestParam(defaultValue = "ASC") Direction direction) {
    return molecularProfilesInStudies(null, projection, pageSize, pageNumber, sortBy, direction);
  }

  @PostMapping(
      value = "/molecular-profiles/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<MolecularProfileDTO>> fetchMolecularProfilesPost(
      @RequestBody(required = false) MolecularProfileFilter filter,
      @RequestParam(defaultValue = "SUMMARY") ProjectionType projection) {
    if (filter == null || (filter.studyIds() == null) == (filter.molecularProfileIds() == null)) {
      throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST, "Either studyIds or molecularProfileIds must be present");
    }
    if (projection == ProjectionType.META) {
      CountMeta meta =
          filter.studyIds() != null
              ? molecularProfileUseCases.getMetaMolecularProfilesInStudies(filter.studyIds())
              : molecularProfileUseCases.fetchMetaMolecularProfiles(filter.molecularProfileIds());
      return metaResponse(meta);
    }
    List<MolecularProfile> profiles =
        filter.studyIds() != null
            ? molecularProfileUseCases.getAllMolecularProfilesInStudies(
                filter.studyIds(), projection, 0, 0, null, "ASC")
            : molecularProfileUseCases.fetchMolecularProfiles(
                filter.molecularProfileIds(), projection);
    return ResponseEntity.ok(MolecularProfileMapper.INSTANCE.toDtos(profiles));
  }

  @GetMapping(
      value = "/studies/{studyId}/molecular-profiles",
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<MolecularProfileDTO>> getMolecularProfilesInStudy(
      @PathVariable String studyId,
      @RequestParam(defaultValue = "SUMMARY") ProjectionType projection,
      @RequestParam(defaultValue = "10000000") int pageSize,
      @RequestParam(defaultValue = "0") int pageNumber,
      @RequestParam(required = false) MolecularProfileSortBy sortBy,
      @RequestParam(defaultValue = "ASC") Direction direction) {
    return molecularProfilesInStudies(
        List.of(studyId), projection, pageSize, pageNumber, sortBy, direction);
  }

  /** The sort fields of master's molecular profile endpoints; anything else is a 400. */
  public enum MolecularProfileSortBy {
    molecularProfileId,
    molecularAlterationType,
    datatype,
    name,
    description,
    showProfileInAnalysisTab
  }

  public enum Direction {
    ASC,
    DESC
  }

  private ResponseEntity<List<MolecularProfileDTO>> molecularProfilesInStudies(
      List<String> studyIds,
      ProjectionType projection,
      int pageSize,
      int pageNumber,
      MolecularProfileSortBy sortBy,
      Direction direction) {
    if (projection == ProjectionType.META) {
      return metaResponse(molecularProfileUseCases.getMetaMolecularProfilesInStudies(studyIds));
    }
    List<MolecularProfile> profiles =
        molecularProfileUseCases.getAllMolecularProfilesInStudies(
            studyIds,
            projection,
            pageSize,
            pageNumber,
            sortBy == null ? null : sortBy.name(),
            direction.name());
    return ResponseEntity.ok(MolecularProfileMapper.INSTANCE.toDtos(profiles));
  }

  private static <T> ResponseEntity<T> metaResponse(CountMeta meta) {
    HttpHeaders headers = new HttpHeaders();
    headers.add(JsonStreamingResponseUtil.TOTAL_COUNT_HEADER, String.valueOf(meta.totalCount()));
    return new ResponseEntity<>(headers, HttpStatus.OK);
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
    return ResponseEntity.ok(
        MolecularProfileMapper.INSTANCE.toDto(
            molecularProfileUseCases.getMolecularProfile(
                molecularProfileId, ProjectionType.DETAILED)));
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
      long count;
      if (altTypes.contains(0)) {
        count =
            fetchMolecularDataUseCase
                .fetchInProfile(
                    molecularProfileId,
                    useSampleList ? filter.sampleListId() : null,
                    useSampleList ? null : (sampleIds != null ? sampleIds : List.of()),
                    geneIds,
                    false)
                .size();
      } else {
        CountMeta meta =
            useSampleList
                ? cnaRepository.getMetaDiscreteCopyNumbersBySampleListId(
                    molecularProfileId, filter.sampleListId(), geneIds, altTypes)
                : cnaRepository.getMetaDiscreteCopyNumbersBySampleIds(
                    molecularProfileId,
                    sampleIds != null ? sampleIds : List.of(),
                    geneIds,
                    altTypes);
        count = meta.totalCount();
      }
      HttpHeaders headers = new HttpHeaders();
      headers.add(JsonStreamingResponseUtil.TOTAL_COUNT_HEADER, String.valueOf(count));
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
  public ResponseEntity<List<NumericGeneMolecularDataDTO>> getMolecularDataInProfile(
      @PathVariable String molecularProfileId,
      @RequestParam String sampleListId,
      @RequestParam Integer entrezGeneId,
      @RequestParam(defaultValue = "SUMMARY") ProjectionType projection) {
    return molecularDataResponse(
        fetchMolecularDataUseCase.fetchInProfile(
            molecularProfileId,
            sampleListId,
            null,
            List.of(entrezGeneId),
            projection == ProjectionType.DETAILED),
        projection);
  }

  /** Molecular data of one profile: sampleListId or sampleIds, not both. */
  public record MolecularDataFilter(
      String sampleListId, List<String> sampleIds, List<Integer> entrezGeneIds) {}

  @PostMapping(
      value = "/molecular-profiles/{molecularProfileId}/molecular-data/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<NumericGeneMolecularDataDTO>> fetchMolecularDataInProfile(
      @PathVariable String molecularProfileId,
      @RequestBody MolecularDataFilter filter,
      @RequestParam(defaultValue = "SUMMARY") ProjectionType projection) {
    if ((filter.sampleListId() == null) == (filter.sampleIds() == null)) {
      throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST, "Either sampleListId or sampleIds must be present");
    }
    return molecularDataResponse(
        fetchMolecularDataUseCase.fetchInProfile(
            molecularProfileId,
            filter.sampleListId(),
            filter.sampleIds(),
            filter.entrezGeneIds(),
            projection == ProjectionType.DETAILED),
        projection);
  }

  @PostMapping(
      value = "/molecular-data/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<NumericGeneMolecularDataDTO>> fetchMolecularDataMultiProfile(
      @RequestBody MutationMultipleStudyFilter filter,
      @RequestParam(defaultValue = "SUMMARY") ProjectionType projection) {
    if ((filter.molecularProfileIds() == null) == (filter.sampleMolecularIdentifiers() == null)) {
      throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST,
          "Either molecularProfileIds or sampleMolecularIdentifiers must be present");
    }
    boolean detailed = projection == ProjectionType.DETAILED;
    List<NumericGeneMolecularData> data =
        filter.molecularProfileIds() != null
            ? fetchMolecularDataUseCase.fetchInProfiles(
                filter.molecularProfileIds(), null, filter.entrezGeneIds(), detailed)
            : fetchMolecularDataUseCase.fetchInProfiles(
                filter.sampleMolecularIdentifiers().stream()
                    .map(SampleMolecularIdentifier::molecularProfileId)
                    .toList(),
                filter.sampleMolecularIdentifiers().stream()
                    .map(SampleMolecularIdentifier::sampleId)
                    .toList(),
                filter.entrezGeneIds(),
                detailed);
    return molecularDataResponse(data, projection);
  }

  private static ResponseEntity<List<NumericGeneMolecularDataDTO>> molecularDataResponse(
      List<NumericGeneMolecularData> data, ProjectionType projection) {
    if (projection == ProjectionType.META) {
      return metaResponse(new CountMeta(data.size()));
    }
    return ResponseEntity.ok(
        data.stream()
            .map(
                d ->
                    new NumericGeneMolecularDataDTO(
                        StudyTokenUtils.calculateBase64(d.sampleId(), d.studyId()),
                        StudyTokenUtils.calculateBase64(d.patientId(), d.studyId()),
                        d.entrezGeneId(),
                        d.gene() == null ? null : GeneMapper.INSTANCE.toGeneDTO(d.gene()),
                        d.molecularProfileId(),
                        d.sampleId(),
                        d.patientId(),
                        d.studyId(),
                        d.value()))
            .toList());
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
        if (v.entrezGeneId() == null || v.keyword() == null || v.keyword().isBlank()) {
          continue;
        }
        long geneCnt = geneCounts.getOrDefault(v.entrezGeneId(), 0L);
        long kwCnt = keywordCounts.getOrDefault(v.entrezGeneId() + "\u0000" + v.keyword(), 0L);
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

  public record CopyNumberCountIdentifier(Integer entrezGeneId, Integer alteration) {}

  @com.fasterxml.jackson.annotation.JsonInclude(
      com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
  public record CopyNumberCountDTO(
      String molecularProfileId,
      Integer entrezGeneId,
      Integer alteration,
      Integer numberOfSamples,
      Integer numberOfSamplesWithAlterationInGene) {}

  @org.springframework.security.access.prepost.PreAuthorize(
      "hasPermission(#molecularProfileId, 'MolecularProfileId', 'READ')")
  @PostMapping(
      value = "/molecular-profiles/{molecularProfileId}/discrete-copy-number-counts/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<CopyNumberCountDTO>> fetchDiscreteCopyNumberCounts(
      @PathVariable String molecularProfileId,
      @RequestBody(required = false) List<CopyNumberCountIdentifier> identifiers) {
    if (identifiers == null || identifiers.isEmpty()) {
      return ResponseEntity.ok(Collections.emptyList());
    }
    List<Integer> geneIds =
        identifiers.stream()
            .map(CopyNumberCountIdentifier::entrezGeneId)
            .filter(java.util.Objects::nonNull)
            .distinct()
            .toList();
    List<Integer> alterations =
        identifiers.stream()
            .map(CopyNumberCountIdentifier::alteration)
            .filter(java.util.Objects::nonNull)
            .distinct()
            .toList();

    int totalSamples =
        jdbcClient
            .sql(
                """
                SELECT cast(COUNT(DISTINCT sp.sample_id) AS Int32)
                FROM sample_profile sp
                INNER JOIN genetic_profile gp ON sp.genetic_profile_id = gp.genetic_profile_id
                WHERE gp.stable_id = :profileId
                """)
            .param("profileId", molecularProfileId)
            .query((rs, rowNum) -> rs.getInt(1))
            .optional()
            .orElse(0);

    Map<String, Integer> counts = new LinkedHashMap<>();
    if (!geneIds.isEmpty() && !alterations.isEmpty()) {
      jdbcClient
          .sql(
              """
              SELECT
                  ce.entrez_gene_id,
                  ce.alteration,
                  cast(COUNT(DISTINCT sce.sample_id) AS Int32) AS cnt
              FROM sample_cna_event sce
              INNER JOIN cna_event ce ON sce.cna_event_id = ce.cna_event_id
              INNER JOIN genetic_profile gp ON sce.genetic_profile_id = gp.genetic_profile_id
              WHERE gp.stable_id = :profileId
                AND ce.entrez_gene_id IN (:geneIds)
                AND ce.alteration IN (:alterations)
              GROUP BY ce.entrez_gene_id, ce.alteration
              """)
          .param("profileId", molecularProfileId)
          .param("geneIds", geneIds)
          .param("alterations", alterations)
          .query(
              (rs, rowNum) -> {
                counts.put(rs.getInt(1) + ":" + rs.getInt(2), rs.getInt(3));
                return null;
              })
          .list();
    }

    List<CopyNumberCountDTO> result = new java.util.ArrayList<>(identifiers.size());
    for (CopyNumberCountIdentifier id : identifiers) {
      Integer cnt =
          (id.entrezGeneId() != null && id.alteration() != null)
              ? counts.get(id.entrezGeneId() + ":" + id.alteration())
              : null;
      result.add(
          new CopyNumberCountDTO(
              molecularProfileId, id.entrezGeneId(), id.alteration(), totalSamples, cnt));
    }
    return ResponseEntity.ok(result);
  }

  public record MutationPositionIdentifier(
      Integer entrezGeneId, Integer proteinPosStart, Integer proteinPosEnd) {}

  public record MutationCountByPositionDTO(
      Integer entrezGeneId, Integer proteinPosStart, Integer proteinPosEnd, Integer count) {}

  @PostMapping(
      value = "/mutation-counts-by-position/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<MutationCountByPositionDTO>> fetchMutationCountsByPosition(
      @RequestBody(required = false) List<MutationPositionIdentifier> identifiers) {
    if (identifiers == null || identifiers.isEmpty()) {
      return ResponseEntity.ok(Collections.emptyList());
    }
    List<Integer> geneIds =
        identifiers.stream()
            .map(MutationPositionIdentifier::entrezGeneId)
            .filter(java.util.Objects::nonNull)
            .distinct()
            .toList();
    List<Integer> starts =
        identifiers.stream()
            .map(MutationPositionIdentifier::proteinPosStart)
            .filter(java.util.Objects::nonNull)
            .distinct()
            .toList();
    List<Integer> ends =
        identifiers.stream()
            .map(MutationPositionIdentifier::proteinPosEnd)
            .filter(java.util.Objects::nonNull)
            .distinct()
            .toList();
    if (geneIds.isEmpty() || starts.isEmpty() || ends.isEmpty()) {
      return ResponseEntity.ok(Collections.emptyList());
    }
    Map<String, Integer> counts = new LinkedHashMap<>();
    jdbcClient
        .sql(
            """
            SELECT
                entrezGeneId,
                proteinPosStart,
                proteinPosEnd,
                cast(COUNT(*) AS Int32) AS cnt
            FROM mutation_derived
            WHERE entrezGeneId IN (:geneIds)
              AND proteinPosStart IN (:starts)
              AND proteinPosEnd IN (:ends)
            GROUP BY entrezGeneId, proteinPosStart, proteinPosEnd
            """)
        .param("geneIds", geneIds)
        .param("starts", starts)
        .param("ends", ends)
        .query(
            (rs, rowNum) -> {
              counts.put(rs.getInt(1) + ":" + rs.getInt(2) + ":" + rs.getInt(3), rs.getInt(4));
              return null;
            })
        .list();

    List<MutationCountByPositionDTO> result = new java.util.ArrayList<>(identifiers.size());
    for (MutationPositionIdentifier id : identifiers) {
      if (id.entrezGeneId() == null || id.proteinPosStart() == null || id.proteinPosEnd() == null) {
        continue;
      }
      int cnt =
          counts.getOrDefault(
              id.entrezGeneId() + ":" + id.proteinPosStart() + ":" + id.proteinPosEnd(), 0);
      result.add(
          new MutationCountByPositionDTO(
              id.entrezGeneId(), id.proteinPosStart(), id.proteinPosEnd(), cnt));
    }
    return ResponseEntity.ok(result);
  }

  public record MutationSpectrumFilter(String sampleListId, List<String> sampleIds) {}

  public record MutationSpectrumDTO(
      String uniqueSampleKey,
      String uniquePatientKey,
      String molecularProfileId,
      String sampleId,
      String patientId,
      String studyId,
      Integer CtoA,
      Integer CtoG,
      Integer CtoT,
      Integer TtoA,
      Integer TtoC,
      Integer TtoG) {}

  @org.springframework.security.access.prepost.PreAuthorize(
      "hasPermission(#molecularProfileId, 'MolecularProfileId', 'READ')")
  @PostMapping(
      value = "/molecular-profiles/{molecularProfileId}/mutation-spectrums/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<MutationSpectrumDTO>> fetchMutationSpectrums(
      @PathVariable String molecularProfileId,
      @RequestBody(required = false) MutationSpectrumFilter filter) {
    if (filter == null) {
      return ResponseEntity.ok(Collections.emptyList());
    }
    boolean useSampleList = filter.sampleListId() != null && !filter.sampleListId().isBlank();
    boolean useSampleIds = filter.sampleIds() != null && !filter.sampleIds().isEmpty();
    if (!useSampleList && !useSampleIds) {
      return ResponseEntity.ok(Collections.emptyList());
    }

    StringBuilder sql =
        new StringBuilder(
            """
            SELECT
                m.sampleId,
                m.patientId,
                m.studyId,
                cast(countIf((m.referenceAllele = 'C' AND m.tumorSeqAllele = 'A') OR (m.referenceAllele = 'G' AND m.tumorSeqAllele = 'T')) AS Int32) AS c_to_a,
                cast(countIf((m.referenceAllele = 'C' AND m.tumorSeqAllele = 'G') OR (m.referenceAllele = 'G' AND m.tumorSeqAllele = 'C')) AS Int32) AS c_to_g,
                cast(countIf((m.referenceAllele = 'C' AND m.tumorSeqAllele = 'T') OR (m.referenceAllele = 'G' AND m.tumorSeqAllele = 'A')) AS Int32) AS c_to_t,
                cast(countIf((m.referenceAllele = 'T' AND m.tumorSeqAllele = 'A') OR (m.referenceAllele = 'A' AND m.tumorSeqAllele = 'T')) AS Int32) AS t_to_a,
                cast(countIf((m.referenceAllele = 'T' AND m.tumorSeqAllele = 'C') OR (m.referenceAllele = 'A' AND m.tumorSeqAllele = 'G')) AS Int32) AS t_to_c,
                cast(countIf((m.referenceAllele = 'T' AND m.tumorSeqAllele = 'G') OR (m.referenceAllele = 'A' AND m.tumorSeqAllele = 'C')) AS Int32) AS t_to_g
            FROM mutation_derived m
            WHERE m.molecularProfileId = :profileId
            """);
    Map<String, Object> params = new LinkedHashMap<>();
    params.put("profileId", molecularProfileId);
    if (useSampleList) {
      sql.append(
          """
           AND m.sampleInternalId IN (
               SELECT sll.sample_id
               FROM sample_list sl
               INNER JOIN sample_list_list sll ON sl.list_id = sll.list_id
               WHERE sl.stable_id = :sampleListId
           )
          """);
      params.put("sampleListId", filter.sampleListId());
    } else {
      sql.append(" AND m.sampleId IN (:sampleIds)");
      params.put("sampleIds", filter.sampleIds());
    }
    sql.append(" GROUP BY m.sampleId, m.patientId, m.studyId ORDER BY m.sampleId ASC");

    List<MutationSpectrumDTO> rows =
        jdbcClient
            .sql(sql.toString())
            .params(params)
            .query(
                (rs, rowNum) -> {
                  String sampleId = rs.getString(1);
                  String patientId = rs.getString(2);
                  String studyId = rs.getString(3);
                  return new MutationSpectrumDTO(
                      StudyTokenUtils.calculateBase64(sampleId, studyId),
                      StudyTokenUtils.calculateBase64(patientId, studyId),
                      molecularProfileId,
                      sampleId,
                      patientId,
                      studyId,
                      rs.getInt(4),
                      rs.getInt(5),
                      rs.getInt(6),
                      rs.getInt(7),
                      rs.getInt(8),
                      rs.getInt(9));
                })
            .list();
    return ResponseEntity.ok(rows);
  }

  public record MrnaPercentileDTO(
      String uniqueSampleKey,
      String uniquePatientKey,
      String molecularProfileId,
      String sampleId,
      String patientId,
      String studyId,
      Integer entrezGeneId,
      java.math.BigDecimal percentile,
      @com.fasterxml.jackson.annotation.JsonProperty("zScore") java.math.BigDecimal zScore) {}

  @org.springframework.security.access.prepost.PreAuthorize(
      "hasPermission(#molecularProfileId, 'MolecularProfileId', 'READ')")
  @PostMapping(
      value = "/molecular-profiles/{molecularProfileId}/mrna-percentile/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<MrnaPercentileDTO>> fetchMrnaPercentile(
      @PathVariable String molecularProfileId,
      @RequestParam String sampleId,
      @RequestBody(required = false) List<Integer> entrezGeneIds) {
    if (sampleId == null
        || sampleId.isBlank()
        || entrezGeneIds == null
        || entrezGeneIds.isEmpty()) {
      return ResponseEntity.ok(Collections.emptyList());
    }
    List<NumericGeneMolecularData> allData =
        fetchMolecularDataUseCase.fetchInProfiles(
            List.of(molecularProfileId), null, entrezGeneIds, false);
    if (allData.isEmpty()) {
      return ResponseEntity.ok(Collections.emptyList());
    }
    Map<Integer, List<NumericGeneMolecularData>> byGene = new LinkedHashMap<>();
    for (NumericGeneMolecularData d : allData) {
      if (d.value() != null) {
        byGene.computeIfAbsent(d.entrezGeneId(), k -> new java.util.ArrayList<>()).add(d);
      }
    }
    List<MrnaPercentileDTO> result = new java.util.ArrayList<>();
    for (Integer geneId : entrezGeneIds) {
      List<NumericGeneMolecularData> rows = byGene.get(geneId);
      if (rows == null || rows.isEmpty()) {
        continue;
      }
      NumericGeneMolecularData target = null;
      double sum = 0.0;
      for (NumericGeneMolecularData d : rows) {
        sum += d.value().doubleValue();
        if (sampleId.equals(d.sampleId())) {
          target = d;
        }
      }
      if (target == null) {
        continue;
      }
      int n = rows.size();
      double mean = sum / n;
      double targetVal = target.value().doubleValue();
      double variance = 0.0;
      int lessOrEqual = 0;
      for (NumericGeneMolecularData d : rows) {
        double v = d.value().doubleValue();
        double diff = v - mean;
        variance += diff * diff;
        if (v <= targetVal) {
          lessOrEqual++;
        }
      }
      double std = n > 1 ? Math.sqrt(variance / (n - 1)) : 0.0;
      double pct = (100.0 * lessOrEqual) / n;
      double z = std > 0.0 ? (targetVal - mean) / std : 0.0;
      result.add(
          new MrnaPercentileDTO(
              StudyTokenUtils.calculateBase64(target.sampleId(), target.studyId()),
              StudyTokenUtils.calculateBase64(target.patientId(), target.studyId()),
              molecularProfileId,
              target.sampleId(),
              target.patientId(),
              target.studyId(),
              geneId,
              java.math.BigDecimal.valueOf(pct),
              java.math.BigDecimal.valueOf(z)));
    }
    return ResponseEntity.ok(result);
  }
}
