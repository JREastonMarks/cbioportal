package org.cbioportal.domain.clinical.usecase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.List;
import org.cbioportal.domain.clinical.ClinicalDataMultiStudyFilter;
import org.cbioportal.domain.clinical.ClinicalDataType;
import org.cbioportal.domain.clinical.repository.ClinicalDataRepository;
import org.cbioportal.domain.common.ProjectionType;
import org.junit.jupiter.api.Test;

class FetchClinicalDataUseCaseTest {

  @Test
  void noIdentifiersMeansNoData() {
    ClinicalDataRepository repository = mock(ClinicalDataRepository.class);
    var filter = new ClinicalDataMultiStudyFilter(null, List.of("CANCER_TYPE"));
    var useCase = new FetchClinicalDataUseCase(repository);

    assertTrue(useCase.execute(filter, ClinicalDataType.SAMPLE, ProjectionType.SUMMARY).isEmpty());
    assertEquals(
        0, useCase.stream(filter, ClinicalDataType.SAMPLE, ProjectionType.DETAILED).count());
    assertEquals(
        0, new FetchClinicalDataMetaUseCase(repository).execute(filter, ClinicalDataType.PATIENT));
    verifyNoInteractions(repository);
  }
}
