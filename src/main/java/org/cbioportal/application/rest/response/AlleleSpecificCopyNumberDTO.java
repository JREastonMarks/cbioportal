package org.cbioportal.application.rest.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(name = "AlleleSpecificCopyNumber", description = "Represents allele-specific copy number")
public record AlleleSpecificCopyNumberDTO(
    Integer ascnIntegerCopyNumber,
    String ascnMethod,
    Float ccfExpectedCopiesUpper,
    Float ccfExpectedCopies,
    String clonal,
    Integer minorCopyNumber,
    Integer expectedAltCopies,
    Integer totalCopyNumber) {}
