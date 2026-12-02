package org.cbioportal.application.rest.vcolumnstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import org.cbioportal.domain.genomic.coexpression.CoExpressionFilter;
import org.cbioportal.domain.genomic.coexpression.usecase.FetchCoExpressionsUseCase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ColumnStoreCoExpressionControllerTest {

  private FetchCoExpressionsUseCase useCase;
  private ColumnStoreCoExpressionController controller;

  @BeforeEach
  void setUp() {
    useCase = mock(FetchCoExpressionsUseCase.class);
    controller = new ColumnStoreCoExpressionController(useCase);
  }

  @Test
  void fetchCoExpressionsHandlesNullGeneSampleListAndSampleIds() throws Exception {
    when(useCase.stream(anyString(), anyString(), anyInt(), anyString(), anyDouble()))
        .thenAnswer(inv -> java.util.stream.Stream.empty());
    when(useCase.stream(anyString(), anyString(), anyInt(), anyList(), anyDouble()))
        .thenAnswer(inv -> java.util.stream.Stream.empty());

    var nullGene = new CoExpressionFilter(null, "sl1", null, null);
    var nullGeneResp = controller.fetchCoExpressions("mpA", "mpB", nullGene, 0.3);
    assertEquals(200, nullGeneResp.getStatusCode().value());
    var out = new java.io.ByteArrayOutputStream();
    nullGeneResp.getBody().writeTo(out);
    assertEquals("[]", out.toString());

    var byList = new CoExpressionFilter(null, "sl1", 3417, null);
    var byListResp = controller.fetchCoExpressions("mpA", "mpB", byList, null);
    assertEquals(200, byListResp.getStatusCode().value());
    byListResp.getBody().writeTo(new java.io.ByteArrayOutputStream());

    var byIds = new CoExpressionFilter(List.of("s1"), null, 3417, null);
    var byIdsResp = controller.fetchCoExpressions("mpA", "mpB", byIds, 0.5);
    assertEquals(200, byIdsResp.getStatusCode().value());
    byIdsResp.getBody().writeTo(new java.io.ByteArrayOutputStream());
  }
}
