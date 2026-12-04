package org.cbioportal.application.rest.response;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record GenesetDTO(String genesetId, String name, String description, String refLink) {}
