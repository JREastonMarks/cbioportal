package org.cbioportal.application.rest.vcolumnstore;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.cbioportal.application.rest.mapper.AlterationCountByGeneMapper;
import org.cbioportal.application.rest.mapper.CaseListDataCountMapper;
import org.cbioportal.application.rest.mapper.ClinicalDataCountItemMapper;
import org.cbioportal.application.rest.mapper.ClinicalEventTypeCountMapper;
import org.cbioportal.application.rest.mapper.CopyNumberCountByGeneMapper;
import org.cbioportal.application.rest.mapper.GenericAssayDataCountItemMapper;
import org.cbioportal.application.rest.mapper.GenomicDataCountItemMapper;
import org.cbioportal.application.rest.mapper.GenomicDataCountMapper;
import org.cbioportal.application.rest.mapper.PatientTreatmentReportMapper;
import org.cbioportal.application.rest.mapper.SampleMapper;
import org.cbioportal.application.rest.mapper.SampleTreatmentReportMapper;
import org.cbioportal.application.rest.response.AlterationCountByGeneDTO;
import org.cbioportal.application.rest.response.CaseListDataCountDTO;
import org.cbioportal.application.rest.response.ClinicalDataCountItemDTO;
import org.cbioportal.application.rest.response.ClinicalEventTypeCountDTO;
import org.cbioportal.application.rest.response.CopyNumberCountByGeneDTO;
import org.cbioportal.application.rest.response.GenericAssayDataCountItemDTO;
import org.cbioportal.application.rest.response.GenomicDataCountDTO;
import org.cbioportal.application.rest.response.GenomicDataCountItemDTO;
import org.cbioportal.application.rest.response.PatientTreatmentReportDTO;
import org.cbioportal.application.rest.response.SampleDTO;
import org.cbioportal.application.rest.response.SampleTreatmentReportDTO;
import org.cbioportal.application.rest.streaming.JsonStreamingResponseUtil;
import org.cbioportal.domain.clinical.ClinicalDataCountItem;
import org.cbioportal.domain.common.ProjectionType;
import org.cbioportal.domain.genomic.count.GenomicDataCountItem;
import org.cbioportal.domain.studyview.ClinicalDataCountFilter;
import org.cbioportal.domain.studyview.ClinicalDataFilter;
import org.cbioportal.domain.studyview.GenericAssayDataCountFilter;
import org.cbioportal.domain.studyview.GenericAssayDataFilter;
import org.cbioportal.domain.studyview.GenomicDataCountFilter;
import org.cbioportal.domain.studyview.GenomicDataFilter;
import org.cbioportal.domain.studyview.MutationFilterCategorization;
import org.cbioportal.domain.studyview.StudyViewFilter;
import org.cbioportal.domain.studyview.StudyViewService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

@Tag(name = "Study View", description = " ")
@RestController
@RequestMapping("/api")
public class ColumnarStoreStudyViewController {

  private final StudyViewService studyViewService;
  private final ObjectMapper objectMapper;

  public ColumnarStoreStudyViewController(StudyViewService studyViewService) {
    this(studyViewService, new ObjectMapper());
  }

  @Autowired
  public ColumnarStoreStudyViewController(
      StudyViewService studyViewService, ObjectMapper objectMapper) {
    this.studyViewService = studyViewService;
    this.objectMapper = objectMapper;
  }

  @RequestMapping(
      value = "/filtered-samples/fetch",
      method = RequestMethod.POST,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("hasPermission(#studyViewFilter, 'StudyViewFilter', 'READ')")
  @ApiResponse(
      responseCode = "200",
      description = "OK",
      content = @Content(array = @ArraySchema(schema = @Schema(implementation = SampleDTO.class))))
  public ResponseEntity<StreamingResponseBody> fetchFilteredSamples(
      @RequestParam(defaultValue = "false") Boolean negateFilters,
      @RequestBody(required = false) StudyViewFilter studyViewFilter) {
    return JsonStreamingResponseUtil.streamArray(
        objectMapper,
        SampleDTO.class,
        () -> studyViewService.streamFilteredSamples(studyViewFilter),
        SampleMapper.INSTANCE::toSampleDTO,
        null);
  }

  @RequestMapping(
      value = "/mutated-genes/fetch",
      method = RequestMethod.POST,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("hasPermission(#studyViewFilter, 'StudyViewFilter', 'READ')")
  @ApiResponse(
      responseCode = "200",
      description = "OK",
      content =
          @Content(
              array =
                  @ArraySchema(schema = @Schema(implementation = AlterationCountByGeneDTO.class))))
  public ResponseEntity<StreamingResponseBody> fetchMutatedGenes(
      @RequestBody(required = false) StudyViewFilter studyViewFilter) {
    return JsonStreamingResponseUtil.streamArray(
        objectMapper,
        AlterationCountByGeneDTO.class,
        () -> studyViewService.getMutatedGenes(studyViewFilter).stream(),
        AlterationCountByGeneMapper.INSTANCE::toDTO,
        null);
  }

  @RequestMapping(
      value = "/molecular-profile-sample-counts/fetch",
      method = RequestMethod.POST,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @Operation(description = "Fetch sample counts by study view filter")
  @PreAuthorize("hasPermission(#studyViewFilter, 'StudyViewFilter', 'READ')")
  @ApiResponse(
      responseCode = "200",
      description = "OK",
      content =
          @Content(
              array = @ArraySchema(schema = @Schema(implementation = GenomicDataCountDTO.class))))
  public ResponseEntity<List<GenomicDataCountDTO>> fetchMolecularProfileSampleCounts(
      @Parameter(required = true, description = "Study view filter")
          @Valid
          @RequestBody(required = false)
          StudyViewFilter studyViewFilter) {
    return ResponseEntity.ok(
        GenomicDataCountMapper.INSTANCE.toDTOs(
            studyViewService.getMolecularProfileSampleCounts(studyViewFilter)));
  }

  @RequestMapping(
      value = "/cna-genes/fetch",
      method = RequestMethod.POST,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @Operation(operationId = "fetchCNAGenes", description = "Fetch copy-number altered genes")
  @PreAuthorize("hasPermission(#studyViewFilter, 'StudyViewFilter', 'READ')")
  @ApiResponse(
      responseCode = "200",
      description = "OK",
      content =
          @Content(
              array =
                  @ArraySchema(schema = @Schema(implementation = CopyNumberCountByGeneDTO.class))))
  public ResponseEntity<StreamingResponseBody> fetchCnaGenes(
      @RequestBody(required = false) StudyViewFilter studyViewFilter) {
    return JsonStreamingResponseUtil.streamArray(
        objectMapper,
        CopyNumberCountByGeneDTO.class,
        () -> studyViewService.getCnaGenes(studyViewFilter).stream(),
        CopyNumberCountByGeneMapper.INSTANCE::toDTO,
        null);
  }

  @RequestMapping(
      value = "/structuralvariant-genes/fetch",
      method = RequestMethod.POST,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @Operation(description = "Fetch structural variant genes by study view filter")
  @ApiResponse(
      responseCode = "200",
      description = "OK",
      content =
          @Content(
              array =
                  @ArraySchema(schema = @Schema(implementation = AlterationCountByGeneDTO.class))))
  @PreAuthorize("hasPermission(#studyViewFilter, 'StudyViewFilter', 'READ')")
  public ResponseEntity<StreamingResponseBody> fetchStructuralVariantGenes(
      @Parameter(required = true, description = "Study view filter")
          @Valid
          @RequestBody(required = false)
          StudyViewFilter studyViewFilter) {
    return JsonStreamingResponseUtil.streamArray(
        objectMapper,
        AlterationCountByGeneDTO.class,
        () -> studyViewService.getStructuralVariantGenes(studyViewFilter).stream(),
        AlterationCountByGeneMapper.INSTANCE::toDTO,
        null);
  }

  @RequestMapping(
      value = "/clinical-data-counts/fetch",
      method = RequestMethod.POST,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("hasPermission(#clinicalDataCountFilter, 'ClinicalDataCountFilter', 'READ')")
  @ApiResponse(
      responseCode = "200",
      description = "OK",
      content =
          @Content(
              array =
                  @ArraySchema(schema = @Schema(implementation = ClinicalDataCountItemDTO.class))))
  public ResponseEntity<List<ClinicalDataCountItemDTO>> fetchClinicalDataCounts(
      @RequestBody(required = false) ClinicalDataCountFilter clinicalDataCountFilter) {
    List<ClinicalDataFilter> attributes = clinicalDataCountFilter.attributes();
    StudyViewFilter studyViewFilter = clinicalDataCountFilter.studyViewFilter();

    if (attributes != null && attributes.size() == 1) {
      studyViewFilter =
          studyViewFilter.withoutClinicalDataFilter(attributes.getFirst().attributeId());
    }
    List<String> attributeIds =
        attributes == null
            ? List.of()
            : attributes.stream().map(ClinicalDataFilter::attributeId).toList();
    List<ClinicalDataCountItem> result =
        studyViewService.getClinicalDataCounts(studyViewFilter, attributeIds);
    return ResponseEntity.ok(ClinicalDataCountItemMapper.INSTANCE.toDTOs(result));
  }

  @RequestMapping(
      value = "/sample-lists-counts/fetch",
      method = RequestMethod.POST,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @Operation(description = "Fetch case list sample counts by study view filter")
  @PreAuthorize("hasPermission(#studyViewFilter, 'StudyViewFilter', 'READ')")
  public List<CaseListDataCountDTO> fetchCaseListCounts(
      @Parameter(required = true, description = "Study view filter")
          @Valid
          @RequestBody(required = false)
          StudyViewFilter studyViewFilter) {
    return CaseListDataCountMapper.INSTANCE.toDTOs(
        studyViewService.getCaseListDataCounts(studyViewFilter));
  }

  @RequestMapping(
      value = "/genomic-data-counts/fetch",
      method = RequestMethod.POST,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @Operation(description = "Fetch genomic data counts by GenomicDataCountFilter")
  @ApiResponse(
      responseCode = "200",
      description = "OK",
      content =
          @Content(
              array =
                  @ArraySchema(schema = @Schema(implementation = GenomicDataCountItemDTO.class))))
  @PreAuthorize("hasPermission(#genomicDataCountFilter, 'GenomicDataCountFilter', 'READ')")
  public ResponseEntity<List<GenomicDataCountItemDTO>> fetchGenomicDataCounts(
      @Parameter(required = true, description = "Genomic data count filter")
          @Valid
          @RequestBody(required = false)
          GenomicDataCountFilter genomicDataCountFilter) {
    List<GenomicDataFilter> genomicDataFilters = genomicDataCountFilter.genomicDataFilters();
    StudyViewFilter studyViewFilter = genomicDataCountFilter.studyViewFilter();

    if (genomicDataFilters != null && genomicDataFilters.size() == 1) {
      GenomicDataFilter first = genomicDataFilters.getFirst();
      studyViewFilter =
          studyViewFilter.withoutGenomicDataFilter(first.hugoGeneSymbol(), first.profileType());
    }

    List<GenomicDataCountItem> result =
        studyViewService.getCNACountsByGeneSpecific(studyViewFilter, genomicDataFilters);
    return ResponseEntity.ok(GenomicDataCountItemMapper.INSTANCE.toDTOs(result));
  }

  @RequestMapping(
      value = "/generic-assay-data-counts/fetch",
      method = RequestMethod.POST,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @Operation(description = "Fetch generic assay data counts by study view filter")
  @ApiResponse(
      responseCode = "200",
      description = "OK",
      content =
          @Content(
              array =
                  @ArraySchema(
                      schema = @Schema(implementation = GenericAssayDataCountItemDTO.class))))
  @PreAuthorize(
      "hasPermission(#genericAssayDataCountFilter, 'GenericAssayDataCountFilter', 'READ')")
  public ResponseEntity<List<GenericAssayDataCountItemDTO>> fetchGenericAssayDataCounts(
      @Parameter(required = true, description = "Generic assay data count filter")
          @Valid
          @RequestBody(required = false)
          GenericAssayDataCountFilter genericAssayDataCountFilter) {
    if (genericAssayDataCountFilter == null) {
      return ResponseEntity.badRequest().build();
    }

    List<GenericAssayDataFilter> gaFilters =
        genericAssayDataCountFilter.genericAssayDataFilters() == null
            ? List.of()
            : genericAssayDataCountFilter.genericAssayDataFilters();
    String profileType = genericAssayDataCountFilter.profileType();
    StudyViewFilter studyViewFilter = genericAssayDataCountFilter.studyViewFilter();
    if (gaFilters.isEmpty() && !StringUtils.hasText(profileType)) {
      return ResponseEntity.badRequest().build();
    }

    if (gaFilters.size() == 1) {
      studyViewFilter =
          studyViewFilter.withoutGenericAssayDataFilter(gaFilters.getFirst().stableId());
    }

    return ResponseEntity.ok(
        gaFilters.isEmpty()
            ? GenericAssayDataCountItemMapper.INSTANCE.toDTOs(
                studyViewService.getGenericAssayDataCounts(studyViewFilter, profileType))
            : GenericAssayDataCountItemMapper.INSTANCE.toDTOs(
                studyViewService.getGenericAssayDataCounts(studyViewFilter, gaFilters)));
  }

  @RequestMapping(
      value = "/mutation-data-counts/fetch",
      method = RequestMethod.POST,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @Operation(description = "Fetch mutation data counts by GenomicDataCountFilter")
  @PreAuthorize("hasPermission(#genomicDataCountFilter, 'GenomicDataCountFilter', 'READ')")
  @ApiResponse(
      responseCode = "200",
      description = "OK",
      content =
          @Content(
              array =
                  @ArraySchema(schema = @Schema(implementation = GenomicDataCountItemDTO.class))))
  public ResponseEntity<List<GenomicDataCountItemDTO>> fetchMutationDataCounts(
      @Parameter(description = "Level of detail of the response")
          @RequestParam(defaultValue = "SUMMARY")
          ProjectionType projection,
      @Parameter(required = true, description = "Genomic data count filter")
          @Valid
          @RequestBody(required = false)
          GenomicDataCountFilter genomicDataCountFilter,
      @Parameter(description = "Flag to include sample ids") @RequestParam(defaultValue = "false")
          boolean includeSampleIds) {
    List<GenomicDataFilter> genomicDataFilters = genomicDataCountFilter.genomicDataFilters();
    StudyViewFilter studyViewFilter = genomicDataCountFilter.studyViewFilter();

    if (genomicDataFilters != null
        && genomicDataFilters.size() == 1
        && projection == ProjectionType.SUMMARY) {
      GenomicDataFilter first = genomicDataFilters.getFirst();
      studyViewFilter =
          studyViewFilter.withoutMutationDataFilter(
              first.hugoGeneSymbol(), first.profileType(), MutationFilterCategorization.MUTATED);
    }

    List<GenomicDataCountItem> result =
        projection == ProjectionType.SUMMARY
            ? studyViewService.getMutationCountsByGeneSpecific(studyViewFilter, genomicDataFilters)
            : studyViewService.getMutationTypeCountsByGeneSpecific(
                studyViewFilter, genomicDataFilters, includeSampleIds);

    return ResponseEntity.ok(GenomicDataCountItemMapper.INSTANCE.toDTOs(result));
  }

  @RequestMapping(
      value = "/clinical-event-type-counts/fetch",
      method = RequestMethod.POST,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @Operation(description = "Get Counts of Clinical Event Types by Study View Filter")
  @ApiResponse(
      responseCode = "200",
      description = "OK",
      content =
          @Content(
              array =
                  @ArraySchema(schema = @Schema(implementation = ClinicalEventTypeCountDTO.class))))
  @PreAuthorize("hasPermission(#studyViewFilter, 'StudyViewFilter', 'READ')")
  public ResponseEntity<List<ClinicalEventTypeCountDTO>> getClinicalEventTypeCounts(
      @Parameter(required = true, description = "Study view filter")
          @Valid
          @RequestBody(required = false)
          StudyViewFilter studyViewFilter) {
    return ResponseEntity.ok(
        ClinicalEventTypeCountMapper.INSTANCE.toDTOs(
            studyViewService.getClinicalEventTypeCounts(studyViewFilter)));
  }

  public record DensityPlotBinDTO(
      Integer count,
      java.math.BigDecimal binX,
      java.math.BigDecimal binY,
      java.math.BigDecimal minX,
      java.math.BigDecimal maxX,
      java.math.BigDecimal minY,
      java.math.BigDecimal maxY) {}

  public record DensityPlotDataDTO(
      List<DensityPlotBinDTO> bins, Double pearsonCorr, Double spearmanCorr) {}

  @RequestMapping(
      value = "/clinical-data-density-plot/fetch",
      method = RequestMethod.POST,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @Operation(description = "Fetch clinical data density plot bins by study view filter")
  @PreAuthorize("hasPermission(#studyViewFilter, 'StudyViewFilter', 'READ')")
  public ResponseEntity<DensityPlotDataDTO> fetchClinicalDataDensityPlot(
      @RequestParam String xAxisAttributeId,
      @RequestParam(defaultValue = "50") Integer xAxisBinCount,
      @RequestParam(required = false) java.math.BigDecimal xAxisStart,
      @RequestParam(required = false) java.math.BigDecimal xAxisEnd,
      @RequestParam String yAxisAttributeId,
      @RequestParam(defaultValue = "50") Integer yAxisBinCount,
      @RequestParam(required = false) java.math.BigDecimal yAxisStart,
      @RequestParam(required = false) java.math.BigDecimal yAxisEnd,
      @RequestParam(required = false, defaultValue = "false") Boolean xAxisLogScale,
      @RequestParam(required = false, defaultValue = "false") Boolean yAxisLogScale,
      @RequestBody(required = false) StudyViewFilter studyViewFilter) {
    if (studyViewFilter == null
        || xAxisAttributeId == null
        || xAxisAttributeId.isBlank()
        || yAxisAttributeId == null
        || yAxisAttributeId.isBlank()) {
      return ResponseEntity.ok(new DensityPlotDataDTO(List.of(), null, null));
    }

    int xBins = xAxisBinCount != null && xAxisBinCount > 0 ? xAxisBinCount : 50;
    int yBins = yAxisBinCount != null && yAxisBinCount > 0 ? yAxisBinCount : 50;
    boolean useXLog =
        Boolean.TRUE.equals(xAxisLogScale) && "MUTATION_COUNT".equals(xAxisAttributeId);
    boolean useYLog =
        Boolean.TRUE.equals(yAxisLogScale) && "MUTATION_COUNT".equals(yAxisAttributeId);

    List<org.cbioportal.domain.clinical.ClinicalData> rows =
        studyViewService.getSampleClinicalData(
            studyViewFilter, List.of(xAxisAttributeId, yAxisAttributeId));

    java.util.Map<String, Double> xBySample = new java.util.LinkedHashMap<>();
    java.util.Map<String, Double> yBySample = new java.util.LinkedHashMap<>();
    for (org.cbioportal.domain.clinical.ClinicalData row : rows) {
      if (row.attrValue() == null || row.sampleId() == null) {
        continue;
      }
      double parsed;
      try {
        parsed = Double.parseDouble(row.attrValue());
        if (!Double.isFinite(parsed)) {
          continue;
        }
      } catch (NumberFormatException e) {
        continue;
      }
      String key = row.studyId() + "_" + row.sampleId();
      if (xAxisAttributeId.equals(row.attrId())) {
        xBySample.put(key, useXLog ? Math.log(1.0 + parsed) : parsed);
      } else if (yAxisAttributeId.equals(row.attrId())) {
        yBySample.put(key, useYLog ? Math.log(1.0 + parsed) : parsed);
      }
    }

    int pairCount = 0;
    for (String k : xBySample.keySet()) {
      if (yBySample.containsKey(k)) {
        pairCount++;
      }
    }
    if (pairCount == 0) {
      return ResponseEntity.ok(new DensityPlotDataDTO(List.of(), null, null));
    }

    double[] xValues = new double[pairCount];
    double[] yValues = new double[pairCount];
    double minXAll = Double.POSITIVE_INFINITY;
    double maxXAll = Double.NEGATIVE_INFINITY;
    double minYAll = Double.POSITIVE_INFINITY;
    double maxYAll = Double.NEGATIVE_INFINITY;
    int idx = 0;
    for (java.util.Map.Entry<String, Double> e : xBySample.entrySet()) {
      Double yv = yBySample.get(e.getKey());
      if (yv != null) {
        double xv = e.getValue();
        xValues[idx] = xv;
        yValues[idx] = yv;
        if (xv < minXAll) minXAll = xv;
        if (xv > maxXAll) maxXAll = xv;
        if (yv < minYAll) minYAll = yv;
        if (yv > maxYAll) maxYAll = yv;
        idx++;
      }
    }

    double xStartVal =
        xAxisStart == null
            ? minXAll
            : (useXLog ? Math.log(1.0 + xAxisStart.doubleValue()) : xAxisStart.doubleValue());
    double xEndVal =
        xAxisEnd == null
            ? maxXAll
            : (useXLog ? Math.log(1.0 + xAxisEnd.doubleValue()) : xAxisEnd.doubleValue());
    double yStartVal =
        yAxisStart == null
            ? minYAll
            : (useYLog ? Math.log(1.0 + yAxisStart.doubleValue()) : yAxisStart.doubleValue());
    double yEndVal =
        yAxisEnd == null
            ? maxYAll
            : (useYLog ? Math.log(1.0 + yAxisEnd.doubleValue()) : yAxisEnd.doubleValue());

    double xInterval = (xEndVal - xStartVal) / xBins;
    double yInterval = (yEndVal - yStartVal) / yBins;

    int totalBins = xBins * yBins;
    int[] counts = new int[totalBins];
    double[] binMinX = new double[totalBins];
    double[] binMaxX = new double[totalBins];
    double[] binMinY = new double[totalBins];
    double[] binMaxY = new double[totalBins];
    java.util.Arrays.fill(binMinX, Double.POSITIVE_INFINITY);
    java.util.Arrays.fill(binMaxX, Double.NEGATIVE_INFINITY);
    java.util.Arrays.fill(binMinY, Double.POSITIVE_INFINITY);
    java.util.Arrays.fill(binMaxY, Double.NEGATIVE_INFINITY);

    for (int i = 0; i < pairCount; i++) {
      double xv = xValues[i];
      double yv = yValues[i];
      if (xv < xStartVal || xv > xEndVal || yv < yStartVal || yv > yEndVal) {
        continue;
      }
      int xi = xInterval == 0.0 ? 0 : (int) ((xv - xStartVal) / xInterval);
      int yi = yInterval == 0.0 ? 0 : (int) ((yv - yStartVal) / yInterval);
      if (xi >= xBins) xi = xBins - 1;
      if (yi >= yBins) yi = yBins - 1;
      if (xi < 0) xi = 0;
      if (yi < 0) yi = 0;
      int flat = xi * yBins + yi;
      counts[flat]++;
      if (xv < binMinX[flat]) binMinX[flat] = xv;
      if (xv > binMaxX[flat]) binMaxX[flat] = xv;
      if (yv < binMinY[flat]) binMinY[flat] = yv;
      if (yv > binMaxY[flat]) binMaxY[flat] = yv;
    }

    List<DensityPlotBinDTO> nonEmptyBins = new java.util.ArrayList<>();
    for (int xi = 0; xi < xBins; xi++) {
      for (int yi = 0; yi < yBins; yi++) {
        int flat = xi * yBins + yi;
        if (counts[flat] > 0) {
          nonEmptyBins.add(
              new DensityPlotBinDTO(
                  counts[flat],
                  java.math.BigDecimal.valueOf(xStartVal + xi * xInterval),
                  java.math.BigDecimal.valueOf(yStartVal + yi * yInterval),
                  java.math.BigDecimal.valueOf(binMinX[flat]),
                  java.math.BigDecimal.valueOf(binMaxX[flat]),
                  java.math.BigDecimal.valueOf(binMinY[flat]),
                  java.math.BigDecimal.valueOf(binMaxY[flat])));
        }
      }
    }

    Double pearson = 0.0;
    Double spearman = 0.0;
    if (pairCount > 1) {
      double p =
          new org.apache.commons.math3.stat.correlation.PearsonsCorrelation()
              .correlation(xValues, yValues);
      double s =
          new org.apache.commons.math3.stat.correlation.SpearmansCorrelation()
              .correlation(xValues, yValues);
      pearson = Double.isFinite(p) ? p : null;
      spearman = Double.isFinite(s) ? s : null;
    }

    return ResponseEntity.ok(new DensityPlotDataDTO(nonEmptyBins, pearson, spearman));
  }

  @RequestMapping(
      value = "/treatments/patient-counts/fetch",
      method = RequestMethod.POST,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @Operation(description = "Get all patient level treatments")
  @ApiResponse(
      responseCode = "200",
      description = "OK",
      content = @Content(schema = @Schema(implementation = PatientTreatmentReportDTO.class)))
  @PreAuthorize("hasPermission(#studyViewFilter, 'StudyViewFilter', 'READ')")
  public ResponseEntity<PatientTreatmentReportDTO> fetchPatientTreatmentCounts(
      @RequestParam(name = "tier", required = false, defaultValue = "Agent") String tier,
      @Parameter(required = true, description = "Study view filter")
          @Valid
          @RequestBody(required = false)
          StudyViewFilter studyViewFilter) {
    return ResponseEntity.ok(
        PatientTreatmentReportMapper.INSTANCE.toDTO(
            studyViewService.getPatientTreatmentReport(studyViewFilter)));
  }

  @RequestMapping(
      value = "/treatments/sample-counts/fetch",
      method = RequestMethod.POST,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @ApiResponse(
      responseCode = "200",
      description = "OK",
      content = @Content(schema = @Schema(implementation = SampleTreatmentReportDTO.class)))
  @PreAuthorize("hasPermission(#studyViewFilter, 'StudyViewFilter', 'READ')")
  public ResponseEntity<SampleTreatmentReportDTO> fetchSampleTreatmentCounts(
      @RequestParam(name = "tier", required = false, defaultValue = "Agent") String tier,
      @Parameter(description = "Level of detail of the response")
          @RequestParam(defaultValue = "SUMMARY")
          ProjectionType projection,
      @Parameter(required = true, description = "Study view filter")
          @Valid
          @RequestBody(required = false)
          StudyViewFilter studyViewFilter) {
    return ResponseEntity.ok(
        SampleTreatmentReportMapper.INSTANCE.toDTO(
            studyViewService.getSampleTreatmentReport(studyViewFilter, projection)));
  }

  @RequestMapping(
      value = "/genomic-data-bin-counts/fetch",
      method = RequestMethod.POST,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize(
      "hasPermission(#genomicDataBinCountFilter?.studyViewFilter(), 'StudyViewFilter', 'READ')")
  public ResponseEntity<List<ClinicalDataCountItemDTO>> fetchGenomicDataBinCounts(
      @RequestParam(defaultValue = "DYNAMIC")
          org.cbioportal.domain.studyview.DataBinMethod dataBinMethod,
      @RequestBody(required = false)
          org.cbioportal.domain.studyview.GenomicDataBinCountFilter genomicDataBinCountFilter) {
    if (genomicDataBinCountFilter == null
        || genomicDataBinCountFilter.studyViewFilter() == null
        || genomicDataBinCountFilter.genomicDataBinFilters() == null
        || genomicDataBinCountFilter.genomicDataBinFilters().isEmpty()) {
      return ResponseEntity.ok(List.of());
    }
    return ResponseEntity.ok(
        ClinicalDataCountItemMapper.INSTANCE.toDTOs(
            studyViewService.getGenomicDataBinCounts(
                genomicDataBinCountFilter.studyViewFilter(),
                genomicDataBinCountFilter.genomicDataBinFilters())));
  }

  @RequestMapping(
      value = "/generic-assay-data-bin-counts/fetch",
      method = RequestMethod.POST,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize(
      "hasPermission(#genericAssayDataBinCountFilter?.studyViewFilter(), 'StudyViewFilter', 'READ')")
  public ResponseEntity<List<ClinicalDataCountItemDTO>> fetchGenericAssayDataBinCounts(
      @RequestParam(defaultValue = "DYNAMIC")
          org.cbioportal.domain.studyview.DataBinMethod dataBinMethod,
      @RequestBody(required = false)
          org.cbioportal.domain.studyview.GenericAssayDataBinCountFilter
              genericAssayDataBinCountFilter) {
    if (genericAssayDataBinCountFilter == null
        || genericAssayDataBinCountFilter.studyViewFilter() == null
        || genericAssayDataBinCountFilter.genericAssayDataBinFilters() == null
        || genericAssayDataBinCountFilter.genericAssayDataBinFilters().isEmpty()) {
      return ResponseEntity.ok(List.of());
    }
    return ResponseEntity.ok(
        ClinicalDataCountItemMapper.INSTANCE.toDTOs(
            studyViewService.getGenericAssayDataBinCounts(
                genericAssayDataBinCountFilter.studyViewFilter(),
                genericAssayDataBinCountFilter.genericAssayDataBinFilters())));
  }
}
