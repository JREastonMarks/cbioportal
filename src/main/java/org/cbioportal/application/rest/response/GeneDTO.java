package org.cbioportal.application.rest.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(name = "Gene", description = "Represents a gene")
public record GeneDTO(
    Integer entrezGeneId, String hugoGeneSymbol, String type, Integer geneticEntityId) {}
