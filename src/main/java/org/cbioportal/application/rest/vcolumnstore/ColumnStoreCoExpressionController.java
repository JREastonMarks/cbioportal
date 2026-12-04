package org.cbioportal.application.rest.vcolumnstore;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.cbioportal.application.rest.mapper.CoExpressionMapper;
import org.cbioportal.application.rest.response.CoExpressionDTO;
import org.cbioportal.application.rest.streaming.JsonStreamingResponseUtil;
import org.cbioportal.domain.genomic.coexpression.CoExpressionFilter;
import org.cbioportal.domain.genomic.coexpression.usecase.FetchCoExpressionsUseCase;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

@Tag(name = "Co-Expressions", description = " ")
@RestController
@RequestMapping("/api")
@Validated
public class ColumnStoreCoExpressionController {

  private final FetchCoExpressionsUseCase fetchCoExpressionsUseCase;
  private final ObjectMapper objectMapper;

  public ColumnStoreCoExpressionController(FetchCoExpressionsUseCase fetchCoExpressionsUseCase) {
    this(fetchCoExpressionsUseCase, new ObjectMapper());
  }

  @Autowired
  public ColumnStoreCoExpressionController(
      FetchCoExpressionsUseCase fetchCoExpressionsUseCase, ObjectMapper objectMapper) {
    this.fetchCoExpressionsUseCase = fetchCoExpressionsUseCase;
    this.objectMapper = objectMapper;
  }

  @PreAuthorize(
      "hasPermission(#molecularProfileIdA, 'MolecularProfileId', 'READ') and hasPermission(#molecularProfileIdB, 'MolecularProfileId', 'READ')")
  @RequestMapping(
      method = RequestMethod.POST,
      value = "/molecular-profiles/co-expressions/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @ApiResponse(
      responseCode = "200",
      description = "OK",
      content =
          @Content(array = @ArraySchema(schema = @Schema(implementation = CoExpressionDTO.class))))
  public ResponseEntity<StreamingResponseBody> fetchCoExpressions(
      @Parameter(required = true, description = "Molecular Profile ID A") @RequestParam
          String molecularProfileIdA,
      @Parameter(required = true, description = "Molecular Profile ID B") @RequestParam
          String molecularProfileIdB,
      @Parameter(required = true, description = "Co-Expression Filter") @Valid @RequestBody
          CoExpressionFilter coExpressionFilter,
      @Parameter(description = "Threshold") @RequestParam(defaultValue = "0.3") Double threshold) {

    if (coExpressionFilter.entrezGeneId() == null) {
      return JsonStreamingResponseUtil.streamCollection(
          objectMapper, CoExpressionDTO.class, List.of(), null);
    }

    double thr = threshold != null ? threshold : 0.3;
    return JsonStreamingResponseUtil.streamArray(
        objectMapper,
        CoExpressionDTO.class,
        () ->
            coExpressionFilter.sampleListId() != null
                ? fetchCoExpressionsUseCase.stream(
                    molecularProfileIdA,
                    molecularProfileIdB,
                    coExpressionFilter.entrezGeneId(),
                    coExpressionFilter.sampleListId(),
                    thr)
                : fetchCoExpressionsUseCase.stream(
                    molecularProfileIdA,
                    molecularProfileIdB,
                    coExpressionFilter.entrezGeneId(),
                    coExpressionFilter.sampleIds(),
                    thr),
        CoExpressionMapper.INSTANCE::toDTO,
        null);
  }
}
