package org.cbioportal.infrastructure.cohortcache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.cbioportal.application.rest.vcolumnstore.ColumnStorePortalMetadataController;
import org.cbioportal.domain.assay.usecase.GenericAssayUseCases;
import org.cbioportal.domain.assay.usecase.GetGenericAssayProfilesUseCase;
import org.cbioportal.domain.clinical.ClinicalDataCountItem;
import org.cbioportal.domain.clinical.ClinicalEventTypeCount;
import org.cbioportal.domain.clinical.repository.JdbcClinicalDataRepository;
import org.cbioportal.domain.clinical.repository.JdbcClinicalEventRepository;
import org.cbioportal.domain.clinical.usecase.ClinicalDataUseCases;
import org.cbioportal.domain.clinical.usecase.GetClinicalAttributesDataTypeMapUseCase;
import org.cbioportal.domain.clinical.usecase.GetClinicalAttributesForStudiesUseCase;
import org.cbioportal.domain.clinical.usecase.GetClinicalEventTypeCountsUseCase;
import org.cbioportal.domain.cohort.Sample;
import org.cbioportal.domain.cohort.repository.JdbcSampleRepository;
import org.cbioportal.domain.cohort.usecase.GetCaseListDataCountsUseCase;
import org.cbioportal.domain.cohort.usecase.GetFilteredSamplesUseCase;
import org.cbioportal.domain.genomic.alteration.AlterationCountByGene;
import org.cbioportal.domain.genomic.alteration.repository.JdbcAlterationRepository;
import org.cbioportal.domain.genomic.alteration.usecase.AlterationCountByGeneUseCases;
import org.cbioportal.domain.genomic.cna.repository.CnaRepository;
import org.cbioportal.domain.genomic.count.repository.JdbcGenomicDataRepository;
import org.cbioportal.domain.genomic.count.usecase.GenomicDataUseCases;
import org.cbioportal.domain.genomic.mutation.Mutation;
import org.cbioportal.domain.genomic.mutation.MutationMeta;
import org.cbioportal.domain.genomic.mutation.MutationQueryOptions;
import org.cbioportal.domain.genomic.mutation.repository.JdbcMutationRepository;
import org.cbioportal.domain.common.ProjectionType;
import org.cbioportal.domain.studyview.AndedPatientTreatmentFilters;
import org.cbioportal.domain.studyview.ClinicalDataBinCountFilter;
import org.cbioportal.domain.studyview.ClinicalDataBinFilter;
import org.cbioportal.domain.studyview.ClinicalDataFilter;
import org.cbioportal.domain.studyview.DataBinMethod;
import org.cbioportal.domain.studyview.DataFilterValue;
import org.cbioportal.domain.studyview.GeneFilter;
import org.cbioportal.domain.studyview.GeneFilterQuery;
import org.cbioportal.domain.studyview.MaterializedCohort;
import org.cbioportal.domain.studyview.OredPatientTreatmentFilters;
import org.cbioportal.domain.studyview.PatientTreatmentFilter;
import org.cbioportal.domain.studyview.AlterationFilter;
import org.cbioportal.domain.studyview.StudyViewFilter;
import org.cbioportal.domain.treatment.PatientTreatment;
import org.cbioportal.domain.treatment.repository.JdbcTreatmentRepository;
import org.cbioportal.domain.studyview.StudyViewFilterContext;
import org.cbioportal.domain.studyview.StudyViewFilterFactory;
import org.cbioportal.domain.studyview.StudyViewService;
import org.cbioportal.domain.treatment.usecase.TreatmentCountReportUseCases;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;

/**
 * End-to-end integration test against a real ClickHouse container using the
 * production {@code
 * schema.sql} DDL. Verifies result parity across real JDBC repositories,
 * single-flight
 * materialization, empty-cohort short-circuiting, {@code use_query_cache = 1}
 * compatibility,
 * read-only user graceful fallback, and live
 * {@code TRUNCATE TABLE cohort_cache} recovery.
 */
class ClickHouseCohortCacheIntegrationTest {

    private static final String ADMIN_USER = "cbio_test";
    private static final String ADMIN_PASS = "cbio_test_pass";

    @SuppressWarnings("resource")
    private static final GenericContainer<?> CLICKHOUSE = new GenericContainer<>("clickhouse/clickhouse-server:25.3.1")
            .withExposedPorts(8123)
            .withEnv("CLICKHOUSE_USER", ADMIN_USER)
            .withEnv("CLICKHOUSE_PASSWORD", ADMIN_PASS)
            .withEnv("CLICKHOUSE_DEFAULT_ACCESS_MANAGEMENT", "1")
            .waitingFor(Wait.forHttp("/ping").forPort(8123).forStatusCode(200));

    private static String jdbcUrl;
    private static JdbcClient jdbcClient;
    private static JdbcSampleRepository sampleRepository;
    private static JdbcClinicalDataRepository clinicalDataRepository;
    private static JdbcAlterationRepository alterationRepository;
    private static JdbcClinicalEventRepository clinicalEventRepository;

    @BeforeAll
    static void setUpDatabase() throws Exception {
        CLICKHOUSE.start();
        jdbcUrl = "jdbc:ch://" + CLICKHOUSE.getHost() + ":" + CLICKHOUSE.getMappedPort(8123) + "/default";
        DataSource ds = new DriverManagerDataSource(jdbcUrl, ADMIN_USER, ADMIN_PASS);
        jdbcClient = JdbcClient.create(ds);

        // Execute the real production schema.sql so cohort_cache and all derived tables
        // match prod.
        String schemaSql = Files.readString(
                Path.of("src/main/resources/db-scripts/clickhouse/init/schema.sql"),
                StandardCharsets.UTF_8);
        for (String statement : splitSqlStatements(schemaSql)) {
            jdbcClient.sql(statement).update();
        }

        seedTestData();

        sampleRepository = new JdbcSampleRepository(jdbcClient);
        clinicalDataRepository = new JdbcClinicalDataRepository(jdbcClient);
        alterationRepository = new JdbcAlterationRepository(jdbcClient);
        clinicalEventRepository = new JdbcClinicalEventRepository(jdbcClient);
    }

    @AfterAll
    static void tearDownDatabase() {
        CLICKHOUSE.stop();
    }

    @BeforeEach
    void clearCohortCacheTable() {
        jdbcClient.sql("TRUNCATE TABLE cohort_cache").update();
    }

    @Test
    void cachedQueriesMatchInlineQueriesExactlyAcrossRepositories() {
        MutableClock clock = new MutableClock(Instant.now());
        ClickHouseCohortCacheService cacheService = newCacheService(jdbcClient, clock);

        StudyViewFilter complexFilter = new StudyViewFilter(
                null,
                List.of("study_a", "study_b"),
                List.of(
                        new ClinicalDataFilter(
                                "CANCER_TYPE", List.of(DataFilterValue.ofValue("Breast"))),
                        new ClinicalDataFilter(
                                "AGE", List.of(DataFilterValue.ofRange(new BigDecimal("50"), null)))),
                List.of(
                        new GeneFilter(
                                Set.of("study_a_mutations", "study_b_mutations"),
                                List.of(List.of(GeneFilterQuery.simple("TP53", List.of()))))),
                null,
                null,
                null,
                null,
                new AndedPatientTreatmentFilters(
                        List.of(
                                new OredPatientTreatmentFilters(
                                        List.of(new PatientTreatmentFilter("CISPLATIN"))))),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null);

        StudyViewFilterContext inlineCtx = StudyViewFilterFactory.make(complexFilter, List.of());
        MaterializedCohort cohort = cacheService.materializeIfEligible(inlineCtx).orElseThrow();
        assertFalse(cohort.empty());
        StudyViewFilterContext cachedCtx = inlineCtx.withMaterializedCohort(cohort);

        // 1. Filtered samples parity
        List<Sample> inlineSamples = sampleRepository.getFilteredSamples(inlineCtx);
        List<Sample> cachedSamples = sampleRepository.getFilteredSamples(cachedCtx);
        assertEquals(List.of("S1", "S4"), inlineSamples.stream().map(Sample::sampleId).sorted().toList());
        assertEquals(inlineSamples, cachedSamples);

        // 2. Clinical data counts parity (uses buildSampleUniqueIdsSubquery + UNION ALL
        // + use_query_cache=1)
        List<ClinicalDataCountItem> inlineClinical = clinicalDataRepository.getClinicalDataCounts(
                inlineCtx, List.of("CANCER_TYPE"), List.of("SEX"), List.of());
        List<ClinicalDataCountItem> cachedClinical = clinicalDataRepository.getClinicalDataCounts(
                cachedCtx, List.of("CANCER_TYPE"), List.of("SEX"), List.of());
        assertEquals(Set.copyOf(inlineClinical), Set.copyOf(cachedClinical));
        // Run a second time to confirm ClickHouse SETTINGS use_query_cache = 1 works
        // cleanly on cached SQL
        assertEquals(
                Set.copyOf(cachedClinical),
                Set.copyOf(
                        clinicalDataRepository.getClinicalDataCounts(
                                cachedCtx, List.of("CANCER_TYPE"), List.of("SEX"), List.of())));

        // 3. Mutated genes parity (uses applyUsingSampleId + use_query_cache=1)
        List<AlterationCountByGene> inlineMuts = alterationRepository.getMutatedGenes(inlineCtx);
        List<AlterationCountByGene> cachedMuts = alterationRepository.getMutatedGenes(cachedCtx);
        assertFalse(inlineMuts.isEmpty());
        assertEquals(inlineMuts, cachedMuts);

        // 4. Clinical events parity (uses applyUsingPatientId with study pruning +
        // cohort_cache)
        List<ClinicalEventTypeCount> inlineEvents = clinicalEventRepository.getClinicalEventTypeCounts(inlineCtx);
        List<ClinicalEventTypeCount> cachedEvents = clinicalEventRepository.getClinicalEventTypeCounts(cachedCtx);
        assertFalse(inlineEvents.isEmpty());
        assertEquals(inlineEvents, cachedEvents);

        // Verify cohort_cache contains exactly the 2 matching distinct
        // sample_unique_ids
        Long cachedRowCount = jdbcClient
                .sql("SELECT count() FROM cohort_cache WHERE cohort_key = :k")
                .param("k", cohort.cohortKey())
                .query(Long.class)
                .single();
        assertEquals(2L, cachedRowCount);

        // Verify second resolve hits the registry cache without re-inserting
        Optional<MaterializedCohort> second = cacheService.materializeIfEligible(inlineCtx);
        assertEquals(Optional.of(cohort), second);
        assertEquals(1, cacheService.stats().materializations());
        assertEquals(1, cacheService.stats().cacheHits());
    }

    @Test
    void emptyCohortShortCircuitsCleanly() {
        MutableClock clock = new MutableClock(Instant.now());
        ClickHouseCohortCacheService cacheService = newCacheService(jdbcClient, clock);

        StudyViewFilter noMatch = new StudyViewFilter(
                null,
                List.of("study_a"),
                List.of(
                        new ClinicalDataFilter(
                                "CANCER_TYPE", List.of(DataFilterValue.ofValue("DOES_NOT_EXIST")))),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null);

        StudyViewFilterContext ctx = StudyViewFilterFactory.make(noMatch, List.of());
        MaterializedCohort cohort = cacheService.materializeIfEligible(ctx).orElseThrow();
        assertTrue(cohort.empty());
        assertTrue(sampleRepository.getFilteredSamples(ctx.withMaterializedCohort(cohort)).isEmpty());

        // Second call hits registry cache without hitting ClickHouse again
        assertEquals(Optional.of(cohort), cacheService.materializeIfEligible(ctx));
        assertEquals(1, cacheService.stats().emptyCohorts());
        assertEquals(1, cacheService.stats().cacheHits());
    }

    @Test
    void singleFlightConcurrencyInsertsOnceWithoutDuplicates() throws Exception {
        MutableClock clock = new MutableClock(Instant.now());
        ClickHouseCohortCacheService cacheService = newCacheService(jdbcClient, clock);

        StudyViewFilter filter = new StudyViewFilter(
                null,
                List.of("study_a", "study_b"),
                List.of(
                        new ClinicalDataFilter(
                                "CANCER_TYPE", List.of(DataFilterValue.ofValue("Breast")))),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null);
        StudyViewFilterContext ctx = StudyViewFilterFactory.make(filter, List.of());

        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<Optional<MaterializedCohort>>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> cacheService.materializeIfEligible(ctx)));
            }
            MaterializedCohort first = futures.getFirst().get(15, TimeUnit.SECONDS).orElseThrow();
            for (Future<Optional<MaterializedCohort>> f : futures) {
                assertEquals(first, f.get(15, TimeUnit.SECONDS).orElseThrow());
            }
            assertEquals(1, cacheService.stats().materializations());

            Long rowCount = jdbcClient
                    .sql("SELECT count() FROM cohort_cache WHERE cohort_key = :k")
                    .param("k", first.cohortKey())
                    .query(Long.class)
                    .single();
            assertEquals(3L, rowCount); // S1, S2, S4
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void readOnlyUserFallsBackGracefullyToInlineQueries() {
        // Create a ClickHouse user with SELECT-only privileges (no INSERT on
        // cohort_cache).
        jdbcClient.sql("DROP USER IF EXISTS ro_cohort_test").update();
        jdbcClient
                .sql("CREATE USER ro_cohort_test IDENTIFIED WITH plaintext_password BY 'ro_pass'")
                .update();
        jdbcClient.sql("GRANT SELECT ON default.* TO ro_cohort_test").update();

        DataSource roDs = new DriverManagerDataSource(jdbcUrl, "ro_cohort_test", "ro_pass");
        JdbcClient roClient = JdbcClient.create(roDs);
        JdbcSampleRepository roSampleRepo = new JdbcSampleRepository(roClient);

        MutableClock clock = new MutableClock(Instant.now());
        ClickHouseCohortCacheService roCache = newCacheService(roClient, clock);

        StudyViewFilter filter = new StudyViewFilter(
                null,
                List.of("study_a"),
                List.of(
                        new ClinicalDataFilter(
                                "CANCER_TYPE", List.of(DataFilterValue.ofValue("Breast")))),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null);
        StudyViewFilterContext ctx = StudyViewFilterFactory.make(filter, List.of());

        // Materialization fails due to missing INSERT privilege and falls back to empty
        // Optional
        Optional<MaterializedCohort> resolved = roCache.materializeIfEligible(ctx);
        assertTrue(resolved.isEmpty());
        assertEquals(1, roCache.stats().failures());

        // Inline execution with the read-only client still returns exact matching
        // samples
        List<Sample> samples = roSampleRepo.getFilteredSamples(ctx);
        assertEquals(List.of("S1", "S2"), samples.stream().map(Sample::sampleId).sorted().toList());
    }

    @Test
    void liveTruncateTableIsDetectedAndRecovered() {
        MutableClock clock = new MutableClock(Instant.now());
        ClickHouseCohortCacheService cacheService = newCacheService(jdbcClient, clock);

        StudyViewFilter filter = new StudyViewFilter(
                null,
                List.of("study_a"),
                List.of(
                        new ClinicalDataFilter(
                                "CANCER_TYPE", List.of(DataFilterValue.ofValue("Breast")))),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null);
        StudyViewFilterContext ctx = StudyViewFilterFactory.make(filter, List.of());

        MaterializedCohort first = cacheService.materializeIfEligible(ctx).orElseThrow();
        assertEquals(2, sampleRepository.getFilteredSamples(ctx.withMaterializedCohort(first)).size());

        // Simulate populate_derived_tables.sql truncating cohort_cache against a live
        // backend
        jdbcClient.sql("TRUNCATE TABLE cohort_cache").update();
        clock.advance(Duration.ofSeconds(65)); // past 60s truncation check interval

        MaterializedCohort recovered = cacheService.materializeIfEligible(ctx).orElseThrow();
        assertNotNull(recovered);
        assertFalse(recovered.empty());
        assertEquals(2, cacheService.stats().materializations());
        assertEquals(
                2, sampleRepository.getFilteredSamples(ctx.withMaterializedCohort(recovered)).size());
    }

    @Test
    void clinicalDataBinCountsFiltersPatientAndSampleAttributesViaCohortCache() {
        MutableClock clock = new MutableClock(Instant.now());
        ClickHouseCohortCacheService cacheService = newCacheService(jdbcClient, clock);

        GenericAssayUseCases gaUseCases = Mockito.mock(GenericAssayUseCases.class);
        GetGenericAssayProfilesUseCase gaProfiles = Mockito.mock(GetGenericAssayProfilesUseCase.class);
        Mockito.when(gaUseCases.getGenericAssayProfilesUseCase()).thenReturn(gaProfiles);
        Mockito.when(gaProfiles.execute()).thenReturn(List.of());

        StudyViewService studyViewService =
                new StudyViewService(
                        Mockito.mock(GetFilteredSamplesUseCase.class),
                        Mockito.mock(AlterationCountByGeneUseCases.class),
                        Mockito.mock(GetClinicalEventTypeCountsUseCase.class),
                        Mockito.mock(TreatmentCountReportUseCases.class),
                        Mockito.mock(GetClinicalAttributesForStudiesUseCase.class),
                        Mockito.mock(GetCaseListDataCountsUseCase.class),
                        Mockito.mock(GetClinicalAttributesDataTypeMapUseCase.class),
                        Mockito.mock(ClinicalDataUseCases.class),
                        Mockito.mock(GenomicDataUseCases.class),
                        gaUseCases,
                        cacheService);

        ColumnStorePortalMetadataController metadataController =
                new ColumnStorePortalMetadataController(
                        jdbcClient,
                        Mockito.mock(CnaRepository.class),
                        studyViewService,
                        "7.2.6",
                        "test",
                        "abc",
                        "abc",
                        "v7.2.6",
                        "v7.2.6",
                        "",
                        "",
                        "",
                        "",
                        false);

        // Filter to Breast cancer only -> matches S1 (AGE=62, MUT=12), S2 (AGE=41, MUT=5), S4 (AGE=55,
        // MUT=20); excludes Lung sample S3 (AGE=70, MUT=50).
        StudyViewFilter breastFilter =
                new StudyViewFilter(
                        null,
                        List.of("study_a", "study_b"),
                        List.of(
                                new ClinicalDataFilter(
                                        "CANCER_TYPE", List.of(DataFilterValue.ofValue("Breast")))),
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null);

        // 1. Patient-level attribute (AGE has sample_unique_id = '' in clinical_data_derived)
        ClinicalDataBinFilter ageBin =
                new ClinicalDataBinFilter(
                        "AGE",
                        false,
                        List.of(BigDecimal.valueOf(50), BigDecimal.valueOf(65)),
                        DataBinMethod.CUSTOM,
                        null,
                        null,
                        null);
        var ageBins =
                metadataController
                        .fetchClinicalDataBinCounts(
                                new ClinicalDataBinCountFilter(List.of(ageBin), breastFilter), null)
                        .getBody();
        // Filtered Breast ages: 41 (<=50: 1), 55 & 62 (50-65: 2), >65: 0 (Lung age 70 excluded!)
        assertEquals(3, ageBins.size());
        assertEquals(1L, ageBins.get(0).get("count"));
        assertEquals(2L, ageBins.get(1).get("count"));
        assertEquals(0L, ageBins.get(2).get("count"));
        assertEquals(1, cacheService.stats().materializations());

        // 2. Sample-level attribute (MUTATION_COUNT) reuses the exact same cached cohort!
        ClinicalDataBinFilter mutBin =
                new ClinicalDataBinFilter(
                        "MUTATION_COUNT",
                        false,
                        List.of(BigDecimal.valueOf(10), BigDecimal.valueOf(30)),
                        DataBinMethod.CUSTOM,
                        null,
                        null,
                        null);
        var mutBins =
                metadataController
                        .fetchClinicalDataBinCounts(
                                new ClinicalDataBinCountFilter(List.of(mutBin), breastFilter), null)
                        .getBody();
        // Filtered Breast mutation counts: 5 (<=10: 1), 12 & 20 (10-30: 2), >30: 0 (Lung 50 excluded!)
        assertEquals(3, mutBins.size());
        assertEquals(1L, mutBins.get(0).get("count"));
        assertEquals(2L, mutBins.get(1).get("count"));
        assertEquals(0L, mutBins.get(2).get("count"));
        assertEquals(1, cacheService.stats().materializations());
        assertEquals(1, cacheService.stats().cacheHits());
    }

    @Test
    void phaseAOptimizationsWorkEndToEndOnRealClickHouse() {
        // 1. JdbcMutationRepository reading from mutation_derived (ID, SUMMARY, DETAILED, META, sort)
        JdbcMutationRepository mutationRepo = new JdbcMutationRepository(jdbcClient);
        MutationMeta meta =
                mutationRepo.getMetaMutationsInMultipleMolecularProfiles(
                        List.of("study_a_mutations"), List.of("S1", "S2"), List.of(7157, 5290));
        assertEquals(3L, meta.totalCount());
        assertEquals(2L, meta.sampleCount());

        List<Mutation> detailed =
                mutationRepo.getMutationsInMultipleMolecularProfiles(
                        List.of("study_a_mutations"),
                        List.of("S1"),
                        List.of(7157),
                        new MutationQueryOptions(ProjectionType.DETAILED, 10, 0, "startPosition", "ASC", false));
        assertEquals(1, detailed.size());
        assertEquals("TP53", detailed.getFirst().gene().hugoGeneSymbol());
        assertEquals("R175H", detailed.getFirst().proteinChange());

        // 2. JdbcGenomicDataRepository batched getMutationCountsByGenes (arrayJoin + study pruning)
        JdbcGenomicDataRepository genomicRepo = new JdbcGenomicDataRepository(jdbcClient);
        StudyViewFilterContext studyACtx =
                StudyViewFilterFactory.make(StudyViewFilter.forStudies(List.of("study_a")), List.of());
        var countsByGene =
                genomicRepo.getMutationCountsByGenes(studyACtx, List.of("TP53", "PIK3CA", "NOT_MUTATED_GENE"));
        assertEquals(2, countsByGene.get("TP53").get("mutatedCount"));
        assertEquals(1, countsByGene.get("PIK3CA").get("mutatedCount"));
        assertEquals(0, countsByGene.get("NOT_MUTATED_GENE").get("mutatedCount"));

        // 3. Flipped sample_derived INNER JOIN sample_profile in getMolecularProfileSampleCounts
        var profileCounts = genomicRepo.getMolecularProfileSampleCounts(studyACtx);
        assertEquals(1, profileCounts.size());
        assertEquals("mutations", profileCounts.getFirst().value());
        assertEquals(2, profileCounts.getFirst().count());
    }

    @Test
    void phaseBPrecomputedColumnsWorkEndToEndOnRealClickHouse() {
        // 1. Treatment repository uses event_type_lower PK column
        JdbcTreatmentRepository treatmentRepo = new JdbcTreatmentRepository(jdbcClient);
        StudyViewFilter studyAFilter = new StudyViewFilter(
                null,
                List.of("study_a"),
                null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null);
        StudyViewFilterContext studyACtx = StudyViewFilterFactory.make(studyAFilter, List.of());
        List<PatientTreatment> treatments = treatmentRepo.getPatientTreatments(studyACtx);
        assertEquals(1, treatments.size());
        assertEquals("CISPLATIN", treatments.getFirst().treatment());
        assertEquals(2, treatments.getFirst().count());

        // 2. AlterationFilter uses precomputed mutation_status_lower & driver_filter_lower
        AlterationFilter somaticOnly = new AlterationFilter(
                Map.of(), Map.of(), true,
                true, false, true,
                false, true, false,
                Map.of(), true);
        StudyViewFilter somaticFilter = new StudyViewFilter(
                null,
                List.of("study_a"),
                null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, somaticOnly, null, null, null);
        StudyViewFilterContext somaticCtx = StudyViewFilterFactory.make(somaticFilter, List.of());
        List<AlterationCountByGene> somaticMuts = alterationRepository.getMutatedGenes(somaticCtx);
        assertEquals(2, somaticMuts.size());

        // 3. Numerical clinical filter uses precomputed attribute_value_num (no PCRE regex)
        StudyViewFilter numFilter = new StudyViewFilter(
                null,
                List.of("study_a"),
                List.of(
                        new ClinicalDataFilter(
                                "MUTATION_COUNT",
                                List.of(DataFilterValue.ofRange(new BigDecimal("10"), new BigDecimal("60"))))),
                null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null);
        StudyViewFilterContext numCtx = StudyViewFilterFactory.make(numFilter, List.of());
        List<String> matched = sampleRepository.getFilteredSamples(numCtx).stream()
                .map(Sample::sampleId)
                .sorted()
                .toList();
        assertEquals(List.of("S1", "S3"), matched);
    }

    @Test
    void phaseCExplicitIdCohortCacheAndStreamingWorkEndToEndOnRealClickHouse() {
        MutableClock clock = new MutableClock(Instant.now());
        // Threshold = 2 unique IDs for test
        ClickHouseCohortCacheService cacheService = new ClickHouseCohortCacheService(
                jdbcClient,
                "cohort_cache",
                Duration.ofMinutes(240),
                Duration.ofMinutes(210),
                1_000,
                100,
                2,
                Duration.ofSeconds(60),
                Duration.ZERO,
                Duration.ofSeconds(10),
                clock);

        // Below threshold (1 ID) bypasses cohort_cache
        assertTrue(cacheService.materializeExplicitIds(List.of("study_a_S1")).isEmpty());

        // At/above threshold (3 IDs) materializes into cohort_cache and hits registry on 2nd call
        List<String> explicitIds = List.of("study_a_S1", "study_a_S2", "study_b_S4");
        MaterializedCohort materialized = cacheService.materializeExplicitIds(explicitIds).orElseThrow();
        assertFalse(materialized.empty());
        assertEquals(Optional.of(materialized), cacheService.materializeExplicitIds(explicitIds));
        assertEquals(1, cacheService.stats().materializations());
        assertEquals(1, cacheService.stats().cacheHits());

        // JdbcSampleRepository wired with CohortMaterializer uses cohort_cache transparently
        JdbcSampleRepository cachedSampleRepo = new JdbcSampleRepository(jdbcClient, cacheService);
        try (var stream = cachedSampleRepo.streamSamples(
                List.of("study_a", "study_a", "study_b"),
                List.of("S1", "S2", "S4"),
                org.cbioportal.domain.common.ProjectionType.ID)) {
            List<String> fetched = stream.map(Sample::sampleId).sorted().toList();
            assertEquals(List.of("S1", "S2", "S4"), fetched);
        }
    }

    private static ClickHouseCohortCacheService newCacheService(JdbcClient client, Clock clock) {
        return new ClickHouseCohortCacheService(
                client,
                "cohort_cache",
                Duration.ofMinutes(240),
                Duration.ofMinutes(210),
                1_000,
                100,
                Duration.ofSeconds(300),
                Duration.ofSeconds(60),
                Duration.ofSeconds(30),
                clock);
    }

    private static void seedTestData() {
        jdbcClient
                .sql(
                        """
                                INSERT INTO cancer_study
                                    (cancer_study_id, cancer_study_identifier, type_of_cancer_id, name, description, public)
                                VALUES
                                    (1, 'study_a', 'brca', 'Study A', 'Test Study A', 1),
                                    (2, 'study_b', 'brca', 'Study B', 'Test Study B', 1)
                                """)
                .update();

        jdbcClient
                .sql(
                        """
                                INSERT INTO sample_derived
                                    (sample_unique_id, sample_unique_id_base64, sample_stable_id, patient_unique_id,
                                     patient_unique_id_base64, patient_stable_id, cancer_study_identifier, internal_id,
                                     patient_internal_id, sample_type, sequenced, copy_number_segment_present)
                                VALUES
                                    ('study_a_S1', 'czE=', 'S1', 'study_a_P1', 'cDE=', 'P1', 'study_a', 1, 1, 'Primary', 1, 1),
                                    ('study_a_S2', 'czI=', 'S2', 'study_a_P2', 'cDI=', 'P2', 'study_a', 2, 2, 'Primary', 1, 1),
                                    ('study_a_S3', 'czM=', 'S3', 'study_a_P3', 'cDM=', 'P3', 'study_a', 3, 3, 'Primary', 1, 1),
                                    ('study_b_S4', 'czQ=', 'S4', 'study_b_P4', 'cDQ=', 'P4', 'study_b', 4, 4, 'Primary', 1, 1)
                                """)
                .update();

        jdbcClient
                .sql(
                        """
                                INSERT INTO clinical_attribute_meta
                                    (attr_id, display_name, description, datatype, patient_attribute, priority, cancer_study_id)
                                VALUES
                                    ('CANCER_TYPE', 'Cancer Type', 'Cancer Type', 'STRING', 0, '1', 1),
                                    ('CANCER_TYPE', 'Cancer Type', 'Cancer Type', 'STRING', 0, '1', 2),
                                    ('MUTATION_COUNT', 'Mutation Count', 'Mutation Count', 'NUMBER', 0, '1', 1),
                                    ('MUTATION_COUNT', 'Mutation Count', 'Mutation Count', 'NUMBER', 0, '1', 2),
                                    ('AGE', 'Age', 'Age', 'NUMBER', 1, '1', 1),
                                    ('AGE', 'Age', 'Age', 'NUMBER', 1, '1', 2),
                                    ('SEX', 'Sex', 'Sex', 'STRING', 1, '1', 1),
                                    ('SEX', 'Sex', 'Sex', 'STRING', 1, '1', 2)
                                """)
                .update();

        jdbcClient
                .sql(
                        """
                                INSERT INTO clinical_data_derived
                                    (internal_id, sample_unique_id, patient_unique_id, attribute_name, attribute_value, attribute_value_num, is_na, cancer_study_identifier, type)
                                VALUES
                                    (1, 'study_a_S1', 'study_a_P1', 'CANCER_TYPE', 'Breast', NULL, 0, 'study_a', 'sample'),
                                    (2, 'study_a_S2', 'study_a_P2', 'CANCER_TYPE', 'Breast', NULL, 0, 'study_a', 'sample'),
                                    (3, 'study_a_S3', 'study_a_P3', 'CANCER_TYPE', 'Lung',   NULL, 0, 'study_a', 'sample'),
                                    (4, 'study_b_S4', 'study_b_P4', 'CANCER_TYPE', 'Breast', NULL, 0, 'study_b', 'sample'),
                                    (1, 'study_a_S1', 'study_a_P1', 'MUTATION_COUNT', '12', 12.0, 0, 'study_a', 'sample'),
                                    (2, 'study_a_S2', 'study_a_P2', 'MUTATION_COUNT', '5',  5.0,  0, 'study_a', 'sample'),
                                    (3, 'study_a_S3', 'study_a_P3', 'MUTATION_COUNT', '50', 50.0, 0, 'study_a', 'sample'),
                                    (4, 'study_b_S4', 'study_b_P4', 'MUTATION_COUNT', '20', 20.0, 0, 'study_b', 'sample'),
                                    (1, '', 'study_a_P1', 'AGE', '62', 62.0, 0, 'study_a', 'patient'),
                                    (2, '', 'study_a_P2', 'AGE', '41', 41.0, 0, 'study_a', 'patient'),
                                    (3, '', 'study_a_P3', 'AGE', '70', 70.0, 0, 'study_a', 'patient'),
                                    (4, '', 'study_b_P4', 'AGE', '55', 55.0, 0, 'study_b', 'patient'),
                                    (1, '', 'study_a_P1', 'SEX', 'Female', NULL, 0, 'study_a', 'patient'),
                                    (2, '', 'study_a_P2', 'SEX', 'Female', NULL, 0, 'study_a', 'patient'),
                                    (3, '', 'study_a_P3', 'SEX', 'Male',   NULL, 0, 'study_a', 'patient'),
                                    (4, '', 'study_b_P4', 'SEX', 'Female', NULL, 0, 'study_b', 'patient')
                                """)
                .update();

        jdbcClient
                .sql(
                        """
                                INSERT INTO genomic_event_derived
                                    (sample_unique_id, hugo_gene_symbol, entrez_gene_id, gene_panel_stable_id,
                                     cancer_study_identifier, genetic_profile_stable_id, variant_type, mutation_variant,
                                     mutation_type, mutation_status, mutation_status_lower, driver_filter, driver_filter_lower,
                                     driver_filter_annotation, driver_tiers_filter, driver_tiers_filter_lower,
                                     driver_tiers_filter_annotation, cna_alteration, cna_cytoband,
                                     sv_event_info, patient_unique_id, off_panel)
                                VALUES
                                    ('study_a_S1', 'TP53', 7157, 'WES', 'study_a', 'study_a_mutations', 'mutation', 'R175H', 'Missense_Mutation', 'SOMATIC', 'somatic', '', '', '', '', '', '', NULL, '', '', 'study_a_P1', false),
                                    ('study_a_S1', 'PIK3CA', 5290, 'WES', 'study_a', 'study_a_mutations', 'mutation', 'H1047R', 'Missense_Mutation', 'SOMATIC', 'somatic', '', '', '', '', '', '', NULL, '', '', 'study_a_P1', false),
                                    ('study_a_S2', 'TP53', 7157, 'WES', 'study_a', 'study_a_mutations', 'mutation', 'R248Q', 'Missense_Mutation', 'SOMATIC', 'somatic', '', '', '', '', '', '', NULL, '', '', 'study_a_P2', false),
                                    ('study_b_S4', 'TP53', 7157, 'WES', 'study_b', 'study_b_mutations', 'mutation', 'R273H', 'Missense_Mutation', 'SOMATIC', 'somatic', '', '', '', '', '', '', NULL, '', '', 'study_b_P4', false)
                                """)
                .update();

        jdbcClient
                .sql(
                        """
                                INSERT INTO clinical_event_data_derived
                                    (patient_unique_id, key, value, start_date, stop_date, event_type, event_type_lower, cancer_study_identifier)
                                VALUES
                                    ('study_a_P1', 'AGENT', 'CISPLATIN', 10, 20, 'TREATMENT', 'treatment', 'study_a'),
                                    ('study_a_P2', 'AGENT', 'CISPLATIN', 15, 25, 'TREATMENT', 'treatment', 'study_a'),
                                    ('study_b_P4', 'AGENT', 'CISPLATIN', 5,  12, 'TREATMENT', 'treatment', 'study_b')
                                """)
                .update();

        jdbcClient
                .sql(
                        """
                                INSERT INTO genetic_profile
                                    (genetic_profile_id, stable_id, cancer_study_id, genetic_alteration_type,
                                     datatype, name, description, show_profile_in_analysis_tab)
                                VALUES
                                    (10, 'study_a_mutations', 1, 'MUTATION_EXTENDED', 'MAF', 'Mutations', 'Mutations', 1)
                                """)
                .update();

        jdbcClient
                .sql(
                        """
                                INSERT INTO sample_profile (sample_id, genetic_profile_id, panel_id)
                                VALUES (1, 10, NULL), (2, 10, NULL)
                                """)
                .update();

        jdbcClient
                .sql(
                        """
                                INSERT INTO sample_to_gene_panel_derived
                                    (sample_unique_id, alteration_type, gene_panel_id, cancer_study_identifier, genetic_profile_id)
                                VALUES
                                    ('study_a_S1', 'MUTATION_EXTENDED', 'WES', 'study_a', 'study_a_mutations'),
                                    ('study_a_S2', 'MUTATION_EXTENDED', 'WES', 'study_a', 'study_a_mutations')
                                """)
                .update();

        jdbcClient
                .sql(
                        """
                                INSERT INTO gene_panel_to_gene_derived (gene_panel_id, gene)
                                VALUES ('WES', 'TP53'), ('WES', 'PIK3CA'), ('WES', 'NOT_MUTATED_GENE')
                                """)
                .update();

        jdbcClient
                .sql(
                        """
                                INSERT INTO mutation_derived
                                    (molecularProfileId, sampleId, sampleInternalId, patientId, entrezGeneId, studyId,
                                     center, mutationStatus, validationStatus, tumorAltCount, tumorRefCount,
                                     normalAltCount, normalRefCount, aminoAcidChange, chr, startPosition, endPosition,
                                     referenceAllele, tumorSeqAllele, proteinChange, mutationType, ncbiBuild, variantType,
                                     refseqMrnaId, proteinPosStart, proteinPosEnd, keyword, annotationJSON,
                                     driverFilter, driverFilterAnnotation, driverTiersFilter, driverTiersFilterAnnotation,
                                     `GENE.entrezGeneId`, `GENE.hugoGeneSymbol`, `GENE.type`)
                                VALUES
                                    ('study_a_mutations', 'S1', 1, 'P1', 7157, 'study_a', 'MSK', 'SOMATIC', 'Valid', 10, 20, 0, 30, 'R175H', '17', 7578406, 7578406, 'C', 'T', 'R175H', 'Missense_Mutation', 'GRCh37', 'SNP', 'NM_000546', 175, 175, 'TP53 R175 missense', '{}', '', '', '', '', 7157, 'TP53', 'protein-coding'),
                                    ('study_a_mutations', 'S1', 1, 'P1', 5290, 'study_a', 'MSK', 'SOMATIC', 'Valid', 12, 18, 0, 30, 'H1047R', '3', 178952085, 178952085, 'A', 'G', 'H1047R', 'Missense_Mutation', 'GRCh37', 'SNP', 'NM_006218', 1047, 1047, 'PIK3CA H1047 missense', '{}', '', '', '', '', 5290, 'PIK3CA', 'protein-coding'),
                                    ('study_a_mutations', 'S2', 2, 'P2', 7157, 'study_a', 'MSK', 'SOMATIC', 'Valid', 15, 25, 0, 30, 'R248Q', '17', 7577538, 7577538, 'C', 'T', 'R248Q', 'Missense_Mutation', 'GRCh37', 'SNP', 'NM_000546', 248, 248, 'TP53 R248 missense', '{}', '', '', '', '', 7157, 'TP53', 'protein-coding')
                                """)
                .update();
    }

    private static List<String> splitSqlStatements(String sql) {
        String withoutComments = sql.replaceAll("(?m)^\\s*--.*$", "");
        List<String> statements = new ArrayList<>();
        for (String part : withoutComments.split(";")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                statements.add(trimmed);
            }
        }
        return statements;
    }

    private static final class MutableClock extends Clock {
        private Instant instant;

        MutableClock(Instant initial) {
            this.instant = initial;
        }

        void advance(Duration delta) {
            this.instant = this.instant.plus(delta);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}