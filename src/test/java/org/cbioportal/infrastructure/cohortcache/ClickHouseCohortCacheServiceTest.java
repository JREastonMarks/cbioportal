package org.cbioportal.infrastructure.cohortcache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.cbioportal.domain.assay.usecase.GenericAssayUseCases;
import org.cbioportal.domain.assay.usecase.GetGenericAssayProfilesUseCase;
import org.cbioportal.domain.clinical.usecase.ClinicalDataUseCases;
import org.cbioportal.domain.clinical.usecase.GetClinicalAttributesDataTypeMapUseCase;
import org.cbioportal.domain.clinical.usecase.GetClinicalAttributesForStudiesUseCase;
import org.cbioportal.domain.clinical.usecase.GetClinicalEventTypeCountsUseCase;
import org.cbioportal.domain.cohort.usecase.GetCaseListDataCountsUseCase;
import org.cbioportal.domain.cohort.usecase.GetFilteredSamplesUseCase;
import org.cbioportal.domain.genomic.alteration.usecase.AlterationCountByGeneUseCases;
import org.cbioportal.domain.genomic.count.usecase.GenomicDataUseCases;
import org.cbioportal.domain.studyview.ClinicalDataFilter;
import org.cbioportal.domain.studyview.CohortMaterializer;
import org.cbioportal.domain.studyview.DataFilterValue;
import org.cbioportal.domain.studyview.MaterializedCohort;
import org.cbioportal.domain.studyview.StudyViewFilter;
import org.cbioportal.domain.studyview.StudyViewFilterContext;
import org.cbioportal.domain.studyview.StudyViewFilterFactory;
import org.cbioportal.domain.studyview.StudyViewService;
import org.cbioportal.domain.treatment.usecase.TreatmentCountReportUseCases;
import org.junit.jupiter.api.Test;
import org.springframework.dao.PermissionDeniedDataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;

class ClickHouseCohortCacheServiceTest {

  @Test
  void unfilteredStudyQueryBypassesClickHouseCompletely() {
    JdbcClient jdbcClient = mock(JdbcClient.class);
    MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
    ClickHouseCohortCacheService service = newService(jdbcClient, clock);

    StudyViewFilterContext ctx =
        StudyViewFilterFactory.make(StudyViewFilter.forStudies(List.of("brca_tcga")), List.of());

    Optional<MaterializedCohort> result = service.materializeIfEligible(ctx);

    assertTrue(result.isEmpty());
    assertEquals(1, service.stats().bypasses());
    verify(jdbcClient, never()).sql(anyString());
  }

  @Test
  void materializesOnceThenServesFromRegistryCache() {
    JdbcClient jdbcClient = mock(JdbcClient.class);
    stubClickHouseSuccess(jdbcClient, true, 10L);

    MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
    ClickHouseCohortCacheService service = newService(jdbcClient, clock);
    StudyViewFilterContext ctx = filteredContext("brca_tcga", "Female");

    Optional<MaterializedCohort> first = service.materializeIfEligible(ctx);
    Optional<MaterializedCohort> second = service.materializeIfEligible(ctx);

    assertTrue(first.isPresent());
    assertFalse(first.get().empty());
    assertEquals(first, second);
    assertEquals(1, service.stats().materializations());
    assertEquals(1, service.stats().cacheHits());
    verify(jdbcClient, times(1)).sql(contains("INSERT INTO cohort_cache"));
  }

  @Test
  void recordsEmptyCohortSoSubsequentQueriesShortCircuit() {
    JdbcClient jdbcClient = mock(JdbcClient.class);
    stubClickHouseSuccess(jdbcClient, false, 0L);

    MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
    ClickHouseCohortCacheService service = newService(jdbcClient, clock);
    StudyViewFilterContext ctx = filteredContext("brca_tcga", "NON_EXISTENT");

    Optional<MaterializedCohort> first = service.materializeIfEligible(ctx);
    Optional<MaterializedCohort> second = service.materializeIfEligible(ctx);

    assertTrue(first.isPresent());
    assertTrue(first.get().empty());
    assertEquals(first, second);
    assertEquals(1, service.stats().emptyCohorts());
    assertEquals(1, service.stats().cacheHits());
    verify(jdbcClient, times(1)).sql(contains("INSERT INTO cohort_cache"));
  }

  @Test
  void singleFlightCoalescesConcurrentRequestsForSameFilter() throws Exception {
    JdbcClient jdbcClient = mock(JdbcClient.class);
    CountDownLatch insertEntered = new CountDownLatch(1);
    CountDownLatch releaseInsert = new CountDownLatch(1);
    AtomicInteger insertCount = new AtomicInteger();

    JdbcClient.StatementSpec insertSpec = mock(JdbcClient.StatementSpec.class);
    when(insertSpec.params(anyMap())).thenReturn(insertSpec);
    when(insertSpec.update())
        .thenAnswer(
            inv -> {
              insertCount.incrementAndGet();
              insertEntered.countDown();
              releaseInsert.await(5, TimeUnit.SECONDS);
              return 1;
            });

    JdbcClient.StatementSpec existsSpec = mock(JdbcClient.StatementSpec.class);
    JdbcClient.MappedQuerySpec<Integer> existsQuery = mock(JdbcClient.MappedQuerySpec.class);
    when(existsSpec.param(anyString(), any())).thenReturn(existsSpec);
    when(existsSpec.query(Integer.class)).thenReturn(existsQuery);
    when(existsQuery.optional()).thenReturn(Optional.of(1));

    when(jdbcClient.sql(contains("INSERT INTO cohort_cache"))).thenReturn(insertSpec);
    when(jdbcClient.sql(contains("SELECT 1 FROM cohort_cache"))).thenReturn(existsSpec);

    MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
    ClickHouseCohortCacheService service = newService(jdbcClient, clock);
    StudyViewFilterContext ctx = filteredContext("msk_impact", "Breast");

    int threads = 10;
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    try {
      List<Future<Optional<MaterializedCohort>>> futures = new ArrayList<>();
      for (int i = 0; i < threads; i++) {
        futures.add(pool.submit(() -> service.materializeIfEligible(ctx)));
      }

      assertTrue(insertEntered.await(5, TimeUnit.SECONDS));
      // Give follower threads time to join the single-flight future
      Thread.sleep(50);
      releaseInsert.countDown();

      MaterializedCohort expected = futures.getFirst().get(5, TimeUnit.SECONDS).orElseThrow();
      for (Future<Optional<MaterializedCohort>> f : futures) {
        assertEquals(expected, f.get(5, TimeUnit.SECONDS).orElseThrow());
      }
      assertEquals(1, insertCount.get());
      assertEquals(1, service.stats().materializations());
      assertTrue(service.stats().coalescedWaiters() >= 1);
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  void registryExpiryTriggersFreshVersionedCohortKeyOnRematerialization() {
    JdbcClient jdbcClient = mock(JdbcClient.class);
    stubClickHouseSuccess(jdbcClient, true, 5L);

    MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
    ClickHouseCohortCacheService service = newService(jdbcClient, clock);
    StudyViewFilterContext ctx = filteredContext("brca_tcga", "Female");

    MaterializedCohort first = service.materializeIfEligible(ctx).orElseThrow();
    clock.advance(Duration.ofMinutes(211)); // past 210m registry TTL
    MaterializedCohort second = service.materializeIfEligible(ctx).orElseThrow();

    assertNotEquals(first.cohortKey(), second.cohortKey());
    assertEquals(2, service.stats().materializations());
  }

  @Test
  void readOnlyOrWriteFailureFallsBackWithCooldownThenRecovers() {
    JdbcClient jdbcClient = mock(JdbcClient.class);
    JdbcClient.StatementSpec failingInsert = mock(JdbcClient.StatementSpec.class);
    when(failingInsert.params(anyMap())).thenReturn(failingInsert);
    when(failingInsert.update())
        .thenThrow(new PermissionDeniedDataAccessException("Not enough privileges", null));
    when(jdbcClient.sql(contains("INSERT INTO cohort_cache"))).thenReturn(failingInsert);

    MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
    ClickHouseCohortCacheService service = newService(jdbcClient, clock);
    StudyViewFilterContext ctx = filteredContext("brca_tcga", "Female");

    // 1st attempt fails -> triggers 300s cooldown
    assertTrue(service.materializeIfEligible(ctx).isEmpty());
    assertEquals(1, service.stats().failures());

    // 2nd attempt during cooldown skips ClickHouse completely
    clock.advance(Duration.ofSeconds(60));
    assertTrue(service.materializeIfEligible(ctx).isEmpty());
    verify(jdbcClient, times(1)).sql(contains("INSERT INTO cohort_cache"));

    // After cooldown expires and privileges are granted, it recovers cleanly
    stubClickHouseSuccess(jdbcClient, true, 3L);
    clock.advance(Duration.ofSeconds(241));
    Optional<MaterializedCohort> recovered = service.materializeIfEligible(ctx);
    assertTrue(recovered.isPresent());
    assertFalse(recovered.get().empty());
  }

  @Test
  void detectsTableTruncationAndRematerializes() {
    JdbcClient jdbcClient = mock(JdbcClient.class);
    AtomicReference<Long> tableRowCount = new AtomicReference<>(5L);
    stubClickHouseDynamicCount(jdbcClient, tableRowCount);

    MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
    ClickHouseCohortCacheService service = newService(jdbcClient, clock);
    StudyViewFilterContext ctx = filteredContext("brca_tcga", "Female");

    MaterializedCohort first = service.materializeIfEligible(ctx).orElseThrow();
    assertEquals(1, service.stats().materializations());

    // Simulate populate_derived_tables.sql running TRUNCATE TABLE cohort_cache
    tableRowCount.set(0L);
    clock.advance(Duration.ofSeconds(61)); // past 60s truncation check interval
    MaterializedCohort afterTruncate = service.materializeIfEligible(ctx).orElseThrow();

    assertEquals(2, service.stats().materializations());
    assertEquals(first.tableName(), afterTruncate.tableName());
  }

  @Test
  void validatesTtlSafetyMarginAndTableName() {
    JdbcClient jdbcClient = mock(JdbcClient.class);
    Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);

    assertThrows(
        IllegalArgumentException.class,
        () ->
            new ClickHouseCohortCacheService(
                jdbcClient,
                "cohort_cache",
                Duration.ofMinutes(60),
                Duration.ofMinutes(60),
                100,
                100,
                Duration.ofSeconds(60),
                Duration.ofSeconds(60),
                Duration.ofSeconds(30),
                clock));

    assertThrows(
        IllegalArgumentException.class,
        () ->
            new ClickHouseCohortCacheService(
                jdbcClient,
                "cohort_cache; DROP TABLE sample",
                Duration.ofMinutes(60),
                Duration.ofMinutes(30),
                100,
                100,
                Duration.ofSeconds(60),
                Duration.ofSeconds(60),
                Duration.ofSeconds(30),
                clock));
  }

  @Test
  void studyViewServiceAttachesMaterializedCohortWhenEligible() {
    GenericAssayUseCases genericAssayUseCases = mock(GenericAssayUseCases.class);
    GetGenericAssayProfilesUseCase profilesUseCase = mock(GetGenericAssayProfilesUseCase.class);
    when(genericAssayUseCases.getGenericAssayProfilesUseCase()).thenReturn(profilesUseCase);
    when(profilesUseCase.execute()).thenReturn(List.of());

    MaterializedCohort expected = new MaterializedCohort("cohort_cache", "deadbeef", false);
    CohortMaterializer materializer =
        ctx -> ctx.isEligibleForCohortCache(100) ? Optional.of(expected) : Optional.empty();

    StudyViewService studyViewService =
        new StudyViewService(
            mock(GetFilteredSamplesUseCase.class),
            mock(AlterationCountByGeneUseCases.class),
            mock(GetClinicalEventTypeCountsUseCase.class),
            mock(TreatmentCountReportUseCases.class),
            mock(GetClinicalAttributesForStudiesUseCase.class),
            mock(GetCaseListDataCountsUseCase.class),
            mock(GetClinicalAttributesDataTypeMapUseCase.class),
            mock(ClinicalDataUseCases.class),
            mock(GenomicDataUseCases.class),
            genericAssayUseCases,
            materializer);

    StudyViewFilterContext unfiltered =
        studyViewService.buildStudyViewFilterContext(StudyViewFilter.forStudies(List.of("s1")));
    assertEquals(null, unfiltered.materializedCohort());

    StudyViewFilter filtered =
        new StudyViewFilter(
            null,
            List.of("s1"),
            List.of(new ClinicalDataFilter("SEX", List.of(DataFilterValue.ofValue("Female")))),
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
    StudyViewFilterContext materialized = studyViewService.buildStudyViewFilterContext(filtered);
    assertEquals(expected, materialized.materializedCohort());
  }

  private static ClickHouseCohortCacheService newService(JdbcClient jdbcClient, Clock clock) {
    return new ClickHouseCohortCacheService(
        jdbcClient,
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

  @SuppressWarnings("unchecked")
  private static void stubClickHouseSuccess(
      JdbcClient jdbcClient, boolean hasRows, long totalRows) {
    JdbcClient.StatementSpec insertSpec = mock(JdbcClient.StatementSpec.class);
    when(insertSpec.params(anyMap())).thenReturn(insertSpec);
    when(insertSpec.update()).thenReturn(1);

    JdbcClient.StatementSpec existsSpec = mock(JdbcClient.StatementSpec.class);
    JdbcClient.MappedQuerySpec<Integer> existsQuery = mock(JdbcClient.MappedQuerySpec.class);
    when(existsSpec.param(anyString(), any())).thenReturn(existsSpec);
    when(existsSpec.query(Integer.class)).thenReturn(existsQuery);
    when(existsQuery.optional()).thenReturn(hasRows ? Optional.of(1) : Optional.empty());

    JdbcClient.StatementSpec countSpec = mock(JdbcClient.StatementSpec.class);
    JdbcClient.MappedQuerySpec<Long> countQuery = mock(JdbcClient.MappedQuerySpec.class);
    when(countSpec.query(Long.class)).thenReturn(countQuery);
    when(countQuery.optional()).thenReturn(Optional.of(totalRows));

    when(jdbcClient.sql(contains("INSERT INTO cohort_cache"))).thenReturn(insertSpec);
    when(jdbcClient.sql(contains("SELECT 1 FROM cohort_cache"))).thenReturn(existsSpec);
    when(jdbcClient.sql(contains("SELECT count() FROM cohort_cache"))).thenReturn(countSpec);
  }

  @SuppressWarnings("unchecked")
  private static void stubClickHouseDynamicCount(
      JdbcClient jdbcClient, AtomicReference<Long> totalRows) {
    JdbcClient.StatementSpec insertSpec = mock(JdbcClient.StatementSpec.class);
    when(insertSpec.params(anyMap())).thenReturn(insertSpec);
    when(insertSpec.update()).thenReturn(1);

    JdbcClient.StatementSpec existsSpec = mock(JdbcClient.StatementSpec.class);
    JdbcClient.MappedQuerySpec<Integer> existsQuery = mock(JdbcClient.MappedQuerySpec.class);
    when(existsSpec.param(anyString(), any())).thenReturn(existsSpec);
    when(existsSpec.query(Integer.class)).thenReturn(existsQuery);
    when(existsQuery.optional()).thenReturn(Optional.of(1));

    JdbcClient.StatementSpec countSpec = mock(JdbcClient.StatementSpec.class);
    JdbcClient.MappedQuerySpec<Long> countQuery = mock(JdbcClient.MappedQuerySpec.class);
    when(countSpec.query(Long.class)).thenReturn(countQuery);
    when(countQuery.optional()).thenAnswer(inv -> Optional.of(totalRows.get()));

    when(jdbcClient.sql(contains("INSERT INTO cohort_cache"))).thenReturn(insertSpec);
    when(jdbcClient.sql(contains("SELECT 1 FROM cohort_cache"))).thenReturn(existsSpec);
    when(jdbcClient.sql(contains("SELECT count() FROM cohort_cache"))).thenReturn(countSpec);
  }

  private static StudyViewFilterContext filteredContext(String studyId, String sexValue) {
    StudyViewFilter filter =
        new StudyViewFilter(
            null,
            List.of(studyId),
            List.of(new ClinicalDataFilter("SEX", List.of(DataFilterValue.ofValue(sexValue)))),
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
    return StudyViewFilterFactory.make(filter, List.of());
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
