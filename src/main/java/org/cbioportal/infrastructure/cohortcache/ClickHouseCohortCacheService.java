package org.cbioportal.infrastructure.cohortcache;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.cbioportal.domain.studyview.CohortMaterializer;
import org.cbioportal.domain.studyview.MaterializedCohort;
import org.cbioportal.domain.studyview.StudyViewFilterContext;
import org.cbioportal.domain.studyview.StudyViewFilterHash;
import org.cbioportal.domain.studyview.StudyViewFilterSqlBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * ClickHouse TTL-table implementation of {@link CohortMaterializer}.
 *
 * <p>Lifecycle:
 *
 * <ol>
 *   <li><b>Create (lazy, single-flight):</b> On the first eligible filtered query, inserts the
 *       distinct matching {@code sample_unique_id}s directly inside ClickHouse via {@code INSERT
 *       INTO <table> SELECT DISTINCT ... FROM (<inline subquery>)}. Concurrent requests for the
 *       same canonical filter hash wait on a single in-flight future rather than repeating the
 *       insert.
 *   <li><b>Track (bounded in-process registry):</b> Stores {@code filterHash -> (cohortKey, empty,
 *       validUntil)} in Caffeine. Empty cohorts are recorded so subsequent queries short-circuit
 *       with {@code WHERE 1 = 0}.
 *   <li><b>Expire &amp; drop (two-tier TTL):</b> The registry stops referencing entries after
 *       {@code registryTtl}; ClickHouse drops whole hourly partitions automatically after {@code
 *       tableTtl} ({@code registryTtl < tableTtl}). Because no {@code now()} predicate is needed in
 *       reader SQL, ClickHouse {@code use_query_cache = 1} remains effective.
 *   <li><b>Fallback:</b> Any ClickHouse write failure (e.g. read-only database user or missing
 *       table) activates a cooldown circuit breaker and falls back transparently to inline SQL.
 * </ol>
 */
public class ClickHouseCohortCacheService implements CohortMaterializer {

  private static final Logger LOG = LoggerFactory.getLogger(ClickHouseCohortCacheService.class);

  // Keep each arrayJoin([...]) INSERT chunk well under ClickHouse's default 256 KiB max_query_size
  // even for long study_sample composite keys (e.g. msk_impact_50k_2026_P-0000001-T01-IM3).
  private static final int EXPLICIT_INSERT_CHUNK_SIZE = 2_000;
  private static final int EXPLICIT_INSERT_MAX_BYTES = 180_000;

  private final JdbcClient jdbcClient;
  private final String tableName;
  private final Duration tableTtl;
  private final Duration registryTtl;
  private final int minExplicitSampleIds;
  private final int minExplicitIdListSize;
  private final Duration failureCooldown;
  private final Duration truncationCheckInterval;
  private final Duration inFlightWaitTimeout;
  private final Clock clock;

  private final Cache<String, CachedCohort> registry;
  private final ConcurrentHashMap<String, CompletableFuture<Optional<MaterializedCohort>>>
      inFlight = new ConcurrentHashMap<>();
  private final AtomicReference<Instant> disabledUntil = new AtomicReference<>(Instant.EPOCH);
  private final AtomicReference<Instant> lastTruncationCheck = new AtomicReference<>(Instant.EPOCH);

  private final AtomicLong cacheHits = new AtomicLong();
  private final AtomicLong cacheMisses = new AtomicLong();
  private final AtomicLong materializations = new AtomicLong();
  private final AtomicLong emptyCohorts = new AtomicLong();
  private final AtomicLong coalescedWaiters = new AtomicLong();
  private final AtomicLong failures = new AtomicLong();
  private final AtomicLong bypasses = new AtomicLong();

  public ClickHouseCohortCacheService(JdbcClient jdbcClient, CohortCacheProperties properties) {
    this(
        jdbcClient,
        properties.getTable(),
        Duration.ofMinutes(properties.getTableTtlMinutes()),
        Duration.ofMinutes(properties.getRegistryTtlMinutes()),
        properties.getMaxEntries(),
        properties.getMinExplicitSampleIds(),
        properties.getMinExplicitIdListSize(),
        Duration.ofSeconds(properties.getFailureCooldownSeconds()),
        Duration.ofSeconds(properties.getTruncationCheckIntervalSeconds()),
        Duration.ofSeconds(properties.getInFlightWaitTimeoutSeconds()),
        Clock.systemUTC());
  }

  public ClickHouseCohortCacheService(
      JdbcClient jdbcClient,
      String tableName,
      Duration tableTtl,
      Duration registryTtl,
      long maxEntries,
      int minExplicitSampleIds,
      Duration failureCooldown,
      Duration truncationCheckInterval,
      Duration inFlightWaitTimeout,
      Clock clock) {
    this(
        jdbcClient,
        tableName,
        tableTtl,
        registryTtl,
        maxEntries,
        minExplicitSampleIds,
        2_000,
        failureCooldown,
        truncationCheckInterval,
        inFlightWaitTimeout,
        clock);
  }

  public ClickHouseCohortCacheService(
      JdbcClient jdbcClient,
      String tableName,
      Duration tableTtl,
      Duration registryTtl,
      long maxEntries,
      int minExplicitSampleIds,
      int minExplicitIdListSize,
      Duration failureCooldown,
      Duration truncationCheckInterval,
      Duration inFlightWaitTimeout,
      Clock clock) {
    Objects.requireNonNull(jdbcClient, "jdbcClient must not be null");
    MaterializedCohort.validateTableName(tableName);
    Objects.requireNonNull(tableTtl, "tableTtl must not be null");
    Objects.requireNonNull(registryTtl, "registryTtl must not be null");
    Objects.requireNonNull(failureCooldown, "failureCooldown must not be null");
    Objects.requireNonNull(truncationCheckInterval, "truncationCheckInterval must not be null");
    Objects.requireNonNull(inFlightWaitTimeout, "inFlightWaitTimeout must not be null");
    Objects.requireNonNull(clock, "clock must not be null");

    if (tableTtl.isZero() || tableTtl.isNegative()) {
      throw new IllegalArgumentException("cohort-cache.table-ttl-minutes must be > 0");
    }
    if (registryTtl.isZero() || registryTtl.isNegative()) {
      throw new IllegalArgumentException("cohort-cache.registry-ttl-minutes must be > 0");
    }
    if (!registryTtl.minus(tableTtl).isNegative()) {
      throw new IllegalArgumentException(
          "cohort-cache.registry-ttl-minutes ("
              + registryTtl
              + ") must be strictly less than cohort-cache.table-ttl-minutes ("
              + tableTtl
              + ") to keep a safety margin for in-flight queries");
    }
    if (maxEntries <= 0) {
      throw new IllegalArgumentException("cohort-cache.max-entries must be > 0");
    }
    if (inFlightWaitTimeout.isZero() || inFlightWaitTimeout.isNegative()) {
      throw new IllegalArgumentException("cohort-cache.in-flight-wait-timeout-seconds must be > 0");
    }

    this.jdbcClient = jdbcClient;
    this.tableName = tableName;
    this.tableTtl = tableTtl;
    this.registryTtl = registryTtl;
    this.minExplicitSampleIds = Math.max(1, minExplicitSampleIds);
    this.minExplicitIdListSize = Math.max(1, minExplicitIdListSize);
    this.failureCooldown = failureCooldown;
    this.truncationCheckInterval = truncationCheckInterval;
    this.inFlightWaitTimeout = inFlightWaitTimeout;
    this.clock = clock;
    this.registry = Caffeine.newBuilder().maximumSize(maxEntries).build();
  }

  @Override
  public Optional<MaterializedCohort> materializeIfEligible(StudyViewFilterContext context) {
    if (context == null || !context.isEligibleForCohortCache(minExplicitSampleIds)) {
      bypasses.incrementAndGet();
      return Optional.empty();
    }

    Instant now = clock.instant();
    if (now.isBefore(disabledUntil.get())) {
      bypasses.incrementAndGet();
      return Optional.empty();
    }

    String filterHash = StudyViewFilterHash.hash(context);

    CachedCohort cached = lookupValidEntry(filterHash, now);
    if (cached != null) {
      cacheHits.incrementAndGet();
      return Optional.of(cached.cohort());
    }

    CompletableFuture<Optional<MaterializedCohort>> newFuture = new CompletableFuture<>();
    CompletableFuture<Optional<MaterializedCohort>> existing =
        inFlight.putIfAbsent(filterHash, newFuture);
    if (existing != null) {
      coalescedWaiters.incrementAndGet();
      return awaitInFlight(existing, filterHash);
    }

    cacheMisses.incrementAndGet();
    try {
      // Double-check registry in case a previous leader completed just before putIfAbsent.
      CachedCohort rechecked = lookupValidEntry(filterHash, clock.instant());
      if (rechecked != null) {
        cacheHits.incrementAndGet();
        Optional<MaterializedCohort> hit = Optional.of(rechecked.cohort());
        newFuture.complete(hit);
        return hit;
      }

      Optional<MaterializedCohort> materialized = materializeIntoClickHouse(filterHash, context);
      newFuture.complete(materialized);
      return materialized;
    } catch (Exception ex) {
      handleWriteFailure(ex);
      newFuture.complete(Optional.empty());
      return Optional.empty();
    } finally {
      inFlight.remove(filterHash, newFuture);
    }
  }

  @Override
  public Optional<MaterializedCohort> materializeExplicitIds(Collection<String> ids) {
    if (ids == null || ids.size() < minExplicitIdListSize) {
      bypasses.incrementAndGet();
      return Optional.empty();
    }

    Instant now = clock.instant();
    if (now.isBefore(disabledUntil.get())) {
      bypasses.incrementAndGet();
      return Optional.empty();
    }

    List<String> distinctSorted =
        ids.stream().filter(Objects::nonNull).distinct().sorted().toList();
    if (distinctSorted.size() < minExplicitIdListSize) {
      bypasses.incrementAndGet();
      return Optional.empty();
    }

    String cacheHash = hashExplicitIds(distinctSorted);
    CachedCohort cached = lookupValidEntry(cacheHash, now);
    if (cached != null) {
      cacheHits.incrementAndGet();
      return Optional.of(cached.cohort());
    }

    CompletableFuture<Optional<MaterializedCohort>> newFuture = new CompletableFuture<>();
    CompletableFuture<Optional<MaterializedCohort>> existing =
        inFlight.putIfAbsent(cacheHash, newFuture);
    if (existing != null) {
      coalescedWaiters.incrementAndGet();
      return awaitInFlight(existing, cacheHash);
    }

    cacheMisses.incrementAndGet();
    try {
      CachedCohort rechecked = lookupValidEntry(cacheHash, clock.instant());
      if (rechecked != null) {
        cacheHits.incrementAndGet();
        Optional<MaterializedCohort> hit = Optional.of(rechecked.cohort());
        newFuture.complete(hit);
        return hit;
      }

      Optional<MaterializedCohort> materialized =
          materializeExplicitIdsIntoClickHouse(cacheHash, distinctSorted);
      newFuture.complete(materialized);
      return materialized;
    } catch (Exception ex) {
      handleWriteFailure(ex);
      newFuture.complete(Optional.empty());
      return Optional.empty();
    } finally {
      inFlight.remove(cacheHash, newFuture);
    }
  }

  private Optional<MaterializedCohort> materializeExplicitIdsIntoClickHouse(
      String cacheHash, List<String> distinctSortedIds) {
    Instant now = clock.instant();
    Instant expiresAt = now.plus(tableTtl);
    Instant validUntil = now.plus(registryTtl);
    String physicalKey = buildVersionedCohortKey(cacheHash, now);
    long expiresEpoch = expiresAt.getEpochSecond();

    String insertSql =
        "INSERT INTO "
            + tableName
            + " (cohort_key, sample_unique_id, expires_at) "
            + "SELECT :cc_cohortKey, id, toDateTime(:cc_expiresAtEpoch) "
            + "FROM (SELECT arrayJoin([:cc_ids]) AS id)";

    int n = distinctSortedIds.size();
    int offset = 0;
    while (offset < n) {
      int end = offset;
      int approxBytes = 0;
      while (end < n && (end - offset) < EXPLICIT_INSERT_CHUNK_SIZE) {
        int idLen = distinctSortedIds.get(end).length() + 4; // quotes + comma + space
        if (end > offset && approxBytes + idLen > EXPLICIT_INSERT_MAX_BYTES) {
          break;
        }
        approxBytes += idLen;
        end++;
      }
      List<String> chunk = distinctSortedIds.subList(offset, end);
      jdbcClient
          .sql(insertSql)
          .param("cc_cohortKey", physicalKey)
          .param("cc_expiresAtEpoch", expiresEpoch)
          .param("cc_ids", chunk)
          .update();
      offset = end;
    }

    MaterializedCohort cohort = new MaterializedCohort(tableName, physicalKey, false);
    registry.put(cacheHash, new CachedCohort(cohort, validUntil));
    materializations.incrementAndGet();
    return Optional.of(cohort);
  }

  private static String hashExplicitIds(List<String> distinctSortedIds) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      digest.update("explicit:".getBytes(StandardCharsets.UTF_8));
      for (String id : distinctSortedIds) {
        digest.update(id.getBytes(StandardCharsets.UTF_8));
        digest.update((byte) '\0');
      }
      return "exp_" + HexFormat.of().formatHex(digest.digest());
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 unavailable", e);
    }
  }

  public void invalidateAll() {
    registry.invalidateAll();
    lastTruncationCheck.set(Instant.EPOCH);
  }

  public Stats stats() {
    return new Stats(
        cacheHits.get(),
        cacheMisses.get(),
        materializations.get(),
        emptyCohorts.get(),
        coalescedWaiters.get(),
        failures.get(),
        bypasses.get(),
        registry.estimatedSize());
  }

  private CachedCohort lookupValidEntry(String filterHash, Instant now) {
    CachedCohort cached = registry.getIfPresent(filterHash);
    if (cached == null) {
      return null;
    }
    if (!now.isBefore(cached.validUntil())) {
      registry.invalidate(filterHash);
      return null;
    }
    if (!cached.cohort().empty() && detectTableTruncation(now)) {
      return null;
    }
    return cached;
  }

  /**
   * Periodically verifies the table is non-empty when the in-memory registry holds non-empty
   * cohorts. In ClickHouse, {@code SELECT count() FROM MergeTree} is answered purely from part
   * metadata without scanning columns, catching live {@code TRUNCATE TABLE cohort_cache} runs from
   * {@code populate_derived_tables.sql}.
   */
  private boolean detectTableTruncation(Instant now) {
    if (truncationCheckInterval.isZero() || truncationCheckInterval.isNegative()) {
      return false;
    }
    Instant prevCheck = lastTruncationCheck.get();
    if (now.isBefore(prevCheck.plus(truncationCheckInterval))) {
      return false;
    }
    if (!lastTruncationCheck.compareAndSet(prevCheck, now)) {
      return false;
    }
    try {
      Long rowCount =
          jdbcClient
              .sql("SELECT count() FROM " + tableName)
              .query(Long.class)
              .optional()
              .orElse(0L);
      if (rowCount == 0L) {
        LOG.info(
            "ClickHouse cohort cache table '{}' is empty while registry holds entries; "
                + "invalidating local cohort registry",
            tableName);
        registry.invalidateAll();
        return true;
      }
    } catch (Exception ex) {
      LOG.debug("Cohort cache truncation check failed on '{}': {}", tableName, ex.getMessage());
    }
    return false;
  }

  private Optional<MaterializedCohort> materializeIntoClickHouse(
      String filterHash, StudyViewFilterContext context) {
    Instant now = clock.instant();
    Instant expiresAt = now.plus(tableTtl);
    Instant validUntil = now.plus(registryTtl);
    String physicalKey = buildVersionedCohortKey(filterHash, now);

    Map<String, Object> params = new LinkedHashMap<>();
    String inlineSubquery =
        StudyViewFilterSqlBuilder.buildInlineSampleUniqueIdsSubquery(context, params);
    params.put("cc_cohortKey", physicalKey);
    params.put("cc_expiresAtEpoch", expiresAt.getEpochSecond());

    String insertSql =
        "INSERT INTO "
            + tableName
            + " (cohort_key, sample_unique_id, expires_at) "
            + "SELECT DISTINCT :cc_cohortKey, sample_unique_id, toDateTime(:cc_expiresAtEpoch) "
            + "FROM ("
            + inlineSubquery
            + ")";

    jdbcClient.sql(insertSql).params(params).update();

    boolean hasRows =
        jdbcClient
            .sql("SELECT 1 FROM " + tableName + " WHERE cohort_key = :cc_cohortKey LIMIT 1")
            .param("cc_cohortKey", physicalKey)
            .query(Integer.class)
            .optional()
            .isPresent();

    MaterializedCohort cohort = new MaterializedCohort(tableName, physicalKey, !hasRows);
    registry.put(filterHash, new CachedCohort(cohort, validUntil));
    lastTruncationCheck.set(now);
    materializations.incrementAndGet();
    if (!hasRows) {
      emptyCohorts.incrementAndGet();
    }
    return Optional.of(cohort);
  }

  /**
   * Computes a deterministic 64-char hex physical key scoped to a time bucket shorter than {@code
   * registryTtl}, so re-materialization after registry expiry lands in a fresh key/partition
   * without colliding with an expiring partition, while peers materializing within the same bucket
   * share the same physical key.
   */
  private String buildVersionedCohortKey(String filterHash, Instant now) {
    long bucketSeconds = Math.max(1L, Math.min(900L, Math.max(1L, registryTtl.toSeconds() / 2)));
    long bucket = now.getEpochSecond() / bucketSeconds;
    return StudyViewFilterHash.sha256Hex(filterHash + ":" + bucket);
  }

  private Optional<MaterializedCohort> awaitInFlight(
      CompletableFuture<Optional<MaterializedCohort>> future, String filterHash) {
    try {
      return future.get(inFlightWaitTimeout.toMillis(), TimeUnit.MILLISECONDS);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      LOG.debug("Interrupted while waiting for in-flight cohort {}", filterHash);
      return Optional.empty();
    } catch (Exception ex) {
      LOG.debug(
          "Timed out or failed waiting for in-flight cohort {}; falling back to inline filter: {}",
          filterHash,
          ex.getMessage());
      return Optional.empty();
    }
  }

  private void handleWriteFailure(Exception ex) {
    failures.incrementAndGet();
    Instant cooldownUntil = clock.instant().plus(failureCooldown);
    disabledUntil.set(cooldownUntil);
    LOG.warn(
        "ClickHouse cohort cache materialization into '{}' failed; falling back to inline filter "
            + "subqueries for {}s (verify table exists and DB user has INSERT privilege): {}",
        tableName,
        failureCooldown.toSeconds(),
        ex.getMessage());
  }

  private record CachedCohort(MaterializedCohort cohort, Instant validUntil) {}

  public record Stats(
      long cacheHits,
      long cacheMisses,
      long materializations,
      long emptyCohorts,
      long coalescedWaiters,
      long failures,
      long bypasses,
      long registrySize) {}
}
