package org.cbioportal.application.rest.vcolumnstore;

import io.swagger.v3.oas.annotations.Operation;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.cbioportal.application.rest.response.ClinicalDataDTO;
import org.cbioportal.application.rest.streaming.JsonStreamingResponseUtil;
import org.cbioportal.domain.clinical.repository.JdbcClinicalDataTableRepository;
import org.cbioportal.domain.clinical.repository.JdbcClinicalDataTableRepository.TablePage;
import org.cbioportal.domain.clinical.repository.JdbcClinicalDataTableRepository.TableValue;
import org.cbioportal.domain.common.StudyTokenUtils;
import org.cbioportal.domain.studyview.StudyViewFilter;
import org.cbioportal.domain.studyview.StudyViewService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The clinical data table of the study view (the Clinical Data tab). */
@RestController
@RequestMapping("/api")
public class ColumnStoreClinicalDataTableController {

  public enum Direction {
    ASC,
    DESC
  }

  private final StudyViewService studyViewService;
  private final JdbcClinicalDataTableRepository tableRepository;

  public ColumnStoreClinicalDataTableController(
      StudyViewService studyViewService, JdbcClinicalDataTableRepository tableRepository) {
    this.studyViewService = studyViewService;
    this.tableRepository = tableRepository;
  }

  /**
   * The samples of the filtered cohort with their sample and patient clinical data, keyed by unique
   * sample key in page order. total-count is the number of matching samples. Without pageSize all
   * samples are returned.
   */
  @PreAuthorize("hasPermission(#studyViewFilter, 'StudyViewFilter', 'READ')")
  @PostMapping(
      value = "/clinical-data-table/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @Operation(description = "Fetch clinical data for the Clinical Tab of Study View")
  public ResponseEntity<Map<String, Map<String, List<ClinicalDataDTO>>>> fetchClinicalDataTable(
      @RequestBody StudyViewFilter studyViewFilter,
      @RequestParam(defaultValue = "10000000") int pageSize,
      @RequestParam(defaultValue = "0") int pageNumber,
      @RequestParam(defaultValue = "") String searchTerm,
      @RequestParam(required = false) String sortBy,
      @RequestParam(defaultValue = "ASC") Direction direction) {
    TablePage page =
        tableRepository.getPage(
            studyViewService.buildStudyViewFilterContext(studyViewFilter),
            pageSize,
            pageNumber,
            searchTerm,
            sortBy == null || sortBy.isEmpty() ? null : sortBy,
            direction == Direction.DESC);

    Map<String, List<ClinicalDataDTO>> bySampleKey = new LinkedHashMap<>();
    for (List<TableValue> values : page.valuesBySample().values()) {
      TableValue first = values.get(0);
      bySampleKey.put(
          StudyTokenUtils.calculateBase64(first.sampleId(), first.studyId()),
          values.stream()
              .map(
                  v ->
                      new ClinicalDataDTO(
                          null,
                          null,
                          v.sampleId(),
                          v.patientId(),
                          v.studyId(),
                          null,
                          null,
                          v.attributeId(),
                          v.value()))
              .toList());
    }
    HttpHeaders headers = new HttpHeaders();
    headers.add(JsonStreamingResponseUtil.TOTAL_COUNT_HEADER, String.valueOf(page.totalCount()));
    return new ResponseEntity<>(Map.of("byUniqueSampleKey", bySampleKey), headers, HttpStatus.OK);
  }
}
