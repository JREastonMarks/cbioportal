package org.cbioportal.domain.genomic.moleculardata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.cbioportal.domain.common.exception.MolecularProfileNotFoundException;
import org.cbioportal.domain.genomic.moleculardata.repository.JdbcMolecularDataRepository;
import org.cbioportal.domain.genomic.moleculardata.repository.JdbcMolecularDataRepository.GeneValues;
import org.cbioportal.domain.genomic.moleculardata.repository.JdbcMolecularDataRepository.ProfileSample;
import org.cbioportal.domain.genomic.moleculardata.repository.JdbcMolecularDataRepository.ProfileSamples;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class FetchMolecularDataUseCaseTest {

  private JdbcMolecularDataRepository repository;
  private FetchMolecularDataUseCase useCase;

  // Profile 1 lists samples 11, 12 and 13 in that order; sample 13 is not in the study query.
  private final ProfileSamples gistic =
      new ProfileSamples(1, "s_gistic", "s", "COPY_NUMBER_ALTERATION", Map.of(11, 0, 12, 1, 13, 2));
  private final ProfileSamples rna =
      new ProfileSamples(2, "s_rna", "s", "MRNA_EXPRESSION", Map.of(12, 0));
  private final ProfileSample s11 = new ProfileSample(11, "S11", "P1", "s");
  private final ProfileSample s12 = new ProfileSample(12, "S12", "P1", "s");

  @BeforeEach
  void setUp() {
    repository = mock(JdbcMolecularDataRepository.class);
    useCase = new FetchMolecularDataUseCase(repository);
    when(repository.getProfileSamples(any())).thenReturn(Map.of("s_gistic", gistic, "s_rna", rna));
    when(repository.getGeneValues(any(), any(), anyBoolean()))
        .thenReturn(
            List.of(
                new GeneValues(1, 7157, null, new String[] {"-2", "NA", "1"}),
                new GeneValues(2, 7157, null, new String[] {"1.2345"})));
  }

  @Test
  void valuesAreLookedUpByPositionAndNonNumbersLeftOut() {
    when(repository.getSamples(any())).thenReturn(List.of(s11, s12));
    when(repository.getProfileSamples(eq(List.of("s_gistic"))))
        .thenReturn(Map.of("s_gistic", gistic));
    List<NumericGeneMolecularData> data =
        useCase.fetchInProfile("s_gistic", null, List.of("S11", "S12"), List.of(7157), false);
    assertEquals(1, data.size());
    assertEquals("S11", data.get(0).sampleId());
    assertEquals(new BigDecimal("-2"), data.get(0).value());
  }

  @Test
  void everyRequestedProfileOfTheSampleStudyIsReported() {
    when(repository.getSamples(any())).thenReturn(List.of(s12));
    List<NumericGeneMolecularData> data =
        useCase.fetchInProfiles(List.of("s_gistic", "s_rna"), List.of("S12", "S12"), null, false);
    assertEquals(1, data.size());
    assertEquals("s_rna", data.get(0).molecularProfileId());
    assertEquals(new BigDecimal("1.2345"), data.get(0).value());
  }

  @Test
  void mutationProfilesAndUnknownProfilesAreNotFound() {
    when(repository.getProfileSamples(eq(List.of("s_mutations"))))
        .thenReturn(
            Map.of(
                "s_mutations",
                new ProfileSamples(3, "s_mutations", "s", "MUTATION_EXTENDED", Map.of())));
    when(repository.getProfileSamples(eq(List.of("missing")))).thenReturn(Map.of());
    assertThrows(
        MolecularProfileNotFoundException.class,
        () -> useCase.fetchInProfile("s_mutations", "s_all", null, null, false));
    assertThrows(
        MolecularProfileNotFoundException.class,
        () -> useCase.fetchInProfile("missing", "s_all", null, null, false));
  }
}
