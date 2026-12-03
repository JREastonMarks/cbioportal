package org.cbioportal.application.rest.vcolumnstore;

import io.swagger.v3.oas.annotations.Operation;
import java.util.List;
import org.cbioportal.application.rest.response.ClinicalDataBinDTO;
import org.cbioportal.domain.studyview.binning.ClinicalDataBinner;
import org.cbioportal.domain.studyview.binning.ClinicalDataBinner.ClinicalDataBinCountFilter;
import org.cbioportal.domain.studyview.binning.ClinicalDataBinner.DataBinMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Bin counts of numeric clinical attributes for the study view charts. */
@RestController
@RequestMapping("/api")
public class ColumnStoreClinicalDataBinCountsController {

  private final ClinicalDataBinner clinicalDataBinner;

  public ColumnStoreClinicalDataBinCountsController(ClinicalDataBinner clinicalDataBinner) {
    this.clinicalDataBinner = clinicalDataBinner;
  }

  @PreAuthorize(
      "hasPermission(#clinicalDataBinCountFilter.studyViewFilter(), 'StudyViewFilter', 'READ')")
  @PostMapping(
      value = "/clinical-data-bin-counts/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @Operation(description = "Fetch clinical data bin counts by study view filter")
  public ResponseEntity<List<ClinicalDataBinDTO>> fetchClinicalDataBinCounts(
      @RequestParam(defaultValue = "DYNAMIC") DataBinMethod dataBinMethod,
      @RequestBody ClinicalDataBinCountFilter clinicalDataBinCountFilter) {
    return ResponseEntity.ok(
        clinicalDataBinner
            .fetchClinicalDataBinCounts(dataBinMethod, clinicalDataBinCountFilter)
            .stream()
            .map(
                bin ->
                    new ClinicalDataBinDTO(
                        bin.getSpecialValue(),
                        bin.getStart(),
                        bin.getEnd(),
                        bin.getCount(),
                        bin.getAttributeId()))
            .toList());
  }
}
