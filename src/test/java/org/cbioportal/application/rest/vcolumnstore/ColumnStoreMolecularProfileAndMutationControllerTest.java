package org.cbioportal.application.rest.vcolumnstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.cbioportal.domain.common.CountMeta;
import org.cbioportal.domain.common.ProjectionType;
import org.cbioportal.domain.common.exception.MolecularProfileNotFoundException;
import org.cbioportal.domain.gene.Gene;
import org.cbioportal.domain.genomic.cna.repository.CnaRepository;
import org.cbioportal.domain.genomic.moleculardata.FetchMolecularDataUseCase;
import org.cbioportal.domain.genomic.moleculardata.NumericGeneMolecularData;
import org.cbioportal.domain.genomic.mutation.MutationMeta;
import org.cbioportal.domain.genomic.mutation.MutationMultipleStudyFilter;
import org.cbioportal.domain.genomic.mutation.SampleMolecularIdentifier;
import org.cbioportal.domain.genomic.mutation.usecase.MutationUseCases;
import org.cbioportal.domain.profile.AlterationType;
import org.cbioportal.domain.profile.MolecularProfile;
import org.cbioportal.domain.profile.ProfileDatatype;
import org.cbioportal.domain.profile.usecase.MolecularProfileUseCases;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.web.server.ResponseStatusException;

class ColumnStoreMolecularProfileAndMutationControllerTest {

  private ColumnStoreMolecularProfileAndMutationController controller;

  @BeforeEach
  void setUp() {
    DriverManagerDataSource ds =
        new DriverManagerDataSource(
            "jdbc:h2:mem:mp_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1;NON_KEYWORDS=VALUE",
            "sa",
            "");
    JdbcClient jdbcClient = JdbcClient.create(ds);

    jdbcClient
        .sql("CREATE TABLE cancer_study (cancer_study_id INT, cancer_study_identifier VARCHAR(64))")
        .update();
    jdbcClient.sql("INSERT INTO cancer_study VALUES (1, 'lgg_ucsf_2014')").update();

    jdbcClient
        .sql(
            """
            CREATE TABLE genetic_profile (
              genetic_profile_id INT,
              cancer_study_id INT,
              stable_id VARCHAR(64),
              genetic_alteration_type VARCHAR(64),
              datatype VARCHAR(32),
              name VARCHAR(128),
              description VARCHAR(256),
              show_profile_in_analysis_tab BOOLEAN,
              patient_level BOOLEAN
            )
            """)
        .update();
    jdbcClient
        .sql(
            "INSERT INTO genetic_profile VALUES (10, 1, 'lgg_ucsf_2014_mutations', 'MUTATION_EXTENDED', 'MAF', 'Mutations', 'Desc', true, false)")
        .update();

    jdbcClient
        .sql("CREATE TABLE patient (internal_id INT, cancer_study_id INT, stable_id VARCHAR(64))")
        .update();
    jdbcClient.sql("INSERT INTO patient VALUES (100, 1, 'P01')").update();

    jdbcClient
        .sql("CREATE TABLE sample (internal_id INT, patient_id INT, stable_id VARCHAR(64))")
        .update();
    jdbcClient.sql("INSERT INTO sample VALUES (200, 100, 'P01_Pri')").update();

    jdbcClient.sql("CREATE TABLE sample_list (list_id INT, stable_id VARCHAR(64))").update();
    jdbcClient.sql("INSERT INTO sample_list VALUES (300, 'lgg_ucsf_2014_all')").update();

    jdbcClient.sql("CREATE TABLE sample_list_list (list_id INT, sample_id INT)").update();
    jdbcClient.sql("INSERT INTO sample_list_list VALUES (300, 200)").update();

    jdbcClient.sql("CREATE TABLE sample_profile (sample_id INT, genetic_profile_id INT)").update();
    jdbcClient.sql("INSERT INTO sample_profile VALUES (200, 10)").update();

    jdbcClient
        .sql(
            "CREATE TABLE mutation_derived (molecularProfileId VARCHAR(64), sampleInternalId INT, entrezGeneId INT, keyword VARCHAR(128))")
        .update();
    jdbcClient
        .sql(
            "INSERT INTO mutation_derived VALUES ('lgg_ucsf_2014_mutations', 200, 3417, 'IDH1 R132 missense')")
        .update();

    MutationUseCases mutationUseCases = mock(MutationUseCases.class, RETURNS_DEEP_STUBS);
    when(mutationUseCases.fetchMetaMutationsUseCase().execute(any()))
        .thenReturn(new MutationMeta(10L, 5L));
    when(mutationUseCases.fetchAllMutationsInProfileUseCase().stream(any(), any()))
        .thenReturn(Stream.empty());

    CnaRepository cnaRepository = mock(CnaRepository.class);
    when(cnaRepository.getMetaDiscreteCopyNumbersBySampleListId(any(), any(), any(), any()))
        .thenReturn(new CountMeta(4));
    when(cnaRepository.getMetaDiscreteCopyNumbersBySampleIds(any(), any(), any(), any()))
        .thenReturn(new CountMeta(2));
    when(cnaRepository.streamDiscreteCopyNumbersBySampleListId(any(), any(), any(), any(), any()))
        .thenReturn(Stream.empty());
    when(cnaRepository.streamDiscreteCopyNumbersBySampleIds(any(), any(), any(), any(), any()))
        .thenReturn(Stream.empty());

    MolecularProfile profile =
        new MolecularProfile(
            10,
            "lgg_ucsf_2014_mutations",
            1,
            "lgg_ucsf_2014",
            AlterationType.MUTATION_EXTENDED,
            ProfileDatatype.MAF,
            "Mutations",
            "Desc",
            true,
            null,
            null,
            null,
            false,
            null);
    MolecularProfileUseCases profileUseCases = mock(MolecularProfileUseCases.class);
    when(profileUseCases.getAllMolecularProfilesInStudies(
            any(), any(), anyInt(), anyInt(), any(), any()))
        .thenReturn(List.of(profile));
    when(profileUseCases.fetchMolecularProfiles(any(), any())).thenReturn(List.of(profile));
    when(profileUseCases.getMolecularProfile(eq("lgg_ucsf_2014_mutations"), any()))
        .thenReturn(profile);
    when(profileUseCases.getMolecularProfile(eq("missing"), any()))
        .thenThrow(new MolecularProfileNotFoundException("missing"));

    NumericGeneMolecularData datum =
        new NumericGeneMolecularData(
            "lgg_ucsf_2014_gistic",
            "P01_Pri",
            "P01",
            "lgg_ucsf_2014",
            3417,
            null,
            new BigDecimal("2"));
    FetchMolecularDataUseCase molecularData = mock(FetchMolecularDataUseCase.class);
    when(molecularData.fetchInProfile(any(), any(), any(), any(), eq(false)))
        .thenReturn(List.of(datum));
    when(molecularData.fetchInProfiles(any(), any(), any(), eq(true)))
        .thenReturn(
            List.of(
                new NumericGeneMolecularData(
                    "lgg_ucsf_2014_gistic",
                    "P01_Pri",
                    "P01",
                    "lgg_ucsf_2014",
                    3417,
                    new Gene(3417, "IDH1", "protein-coding"),
                    new BigDecimal("2"))));

    controller =
        new ColumnStoreMolecularProfileAndMutationController(
            jdbcClient,
            mutationUseCases,
            cnaRepository,
            profileUseCases,
            molecularData,
            new ObjectMapper());
  }

  @Test
  void molecularProfileEndpointsWork() {
    var asc = ColumnStoreMolecularProfileAndMutationController.Direction.ASC;
    assertEquals(
        1,
        controller
            .getAllMolecularProfiles(ProjectionType.SUMMARY, 0, 0, null, asc)
            .getBody()
            .size());
    assertEquals(
        1,
        controller
            .getMolecularProfilesInStudy("lgg_ucsf_2014", ProjectionType.SUMMARY, 0, 0, null, asc)
            .getBody()
            .size());
    assertEquals(
        1,
        controller
            .fetchMolecularProfilesPost(
                new ColumnStoreMolecularProfileAndMutationController.MolecularProfileFilter(
                    List.of("lgg_ucsf_2014"), null),
                ProjectionType.SUMMARY)
            .getBody()
            .size());
    assertEquals(
        "MAF", controller.getMolecularProfile("lgg_ucsf_2014_mutations").getBody().datatype());
    assertThrows(
        MolecularProfileNotFoundException.class, () -> controller.getMolecularProfile("missing"));
  }

  @Test
  void mutationsDiscreteCnaAndMolecularDataEndpointsWork() {
    assertEquals(
        200,
        controller
            .getMutationsInMolecularProfile(
                "lgg_ucsf_2014_mutations",
                "lgg_ucsf_2014_all",
                3417,
                ProjectionType.SUMMARY,
                100,
                0,
                null,
                "ASC")
            .getStatusCode()
            .value());
    assertEquals(
        200,
        controller
            .fetchMutationsInMolecularProfile(
                "lgg_ucsf_2014_mutations",
                new ColumnStoreMolecularProfileAndMutationController.MutationFilter(
                    null, List.of("P01_Pri"), null),
                ProjectionType.META,
                100,
                0,
                null,
                "ASC")
            .getStatusCode()
            .value());

    for (String evt :
        List.of("ALL", "HOMDEL_AND_AMP", "HOMDEL", "AMP", "GAIN", "HETLOSS", "DIPLOID", "OTHER")) {
      assertEquals(
          200,
          controller
              .getDiscreteCopyNumbers("mp1", "sl1", evt, ProjectionType.SUMMARY)
              .getStatusCode()
              .value());
    }
    assertEquals(
        200,
        controller
            .fetchDiscreteCopyNumbers(
                "mp1",
                new ColumnStoreMolecularProfileAndMutationController.MutationFilter(
                    "sl1", null, null),
                "HOMDEL_AND_AMP",
                ProjectionType.META)
            .getStatusCode()
            .value());
    assertEquals(
        200,
        controller
            .fetchDiscreteCopyNumbers(
                "mp1",
                new ColumnStoreMolecularProfileAndMutationController.MutationFilter(
                    null, List.of("P01_Pri"), null),
                "HOMDEL_AND_AMP",
                ProjectionType.META)
            .getStatusCode()
            .value());

    var molData =
        controller.getMolecularDataInProfile(
            "lgg_ucsf_2014_gistic", "lgg_ucsf_2014_all", 3417, ProjectionType.SUMMARY);
    assertEquals(200, molData.getStatusCode().value());
    assertEquals(1, molData.getBody().size());
    assertEquals("P01_Pri", molData.getBody().get(0).sampleId());
    assertEquals(3417, molData.getBody().get(0).entrezGeneId());
    assertEquals(new BigDecimal("2"), molData.getBody().get(0).value());
    assertEquals(null, molData.getBody().get(0).gene());

    var multiMolData =
        controller.fetchMolecularDataMultiProfile(
            new MutationMultipleStudyFilter(
                List.of(new SampleMolecularIdentifier("lgg_ucsf_2014_gistic", "P01_Pri")),
                null,
                List.of(3417)),
            ProjectionType.DETAILED);
    assertEquals(1, multiMolData.getBody().size());
    assertEquals("IDH1", multiMolData.getBody().get(0).gene().hugoGeneSymbol());

    var meta =
        controller.fetchMolecularDataInProfile(
            "lgg_ucsf_2014_gistic",
            new ColumnStoreMolecularProfileAndMutationController.MolecularDataFilter(
                null, List.of("P01_Pri"), List.of(3417)),
            ProjectionType.META);
    assertEquals("1", meta.getHeaders().getFirst("total-count"));

    assertThrows(
        ResponseStatusException.class,
        () ->
            controller.fetchMolecularDataInProfile(
                "lgg_ucsf_2014_gistic",
                new ColumnStoreMolecularProfileAndMutationController.MolecularDataFilter(
                    "lgg_ucsf_2014_all", List.of("P01_Pri"), List.of(3417)),
                ProjectionType.SUMMARY));

    assertTrue(controller.fetchVariantCounts("lgg_ucsf_2014_mutations", null).getBody().isEmpty());
    assertTrue(
        controller.fetchVariantCounts("lgg_ucsf_2014_mutations", List.of()).getBody().isEmpty());
    var vc =
        controller
            .fetchVariantCounts(
                "lgg_ucsf_2014_mutations",
                List.of(
                    new ColumnStoreMolecularProfileAndMutationController.VariantCountIdentifier(
                        3417, "IDH1 R132 missense")))
            .getBody();
    assertEquals(1, vc.size());
    assertEquals(1L, vc.get(0).numberOfSamples());
    assertEquals(1L, vc.get(0).numberOfSamplesWithMutationInGene());
    assertEquals(1L, vc.get(0).numberOfSamplesWithKeyword());
  }
}
