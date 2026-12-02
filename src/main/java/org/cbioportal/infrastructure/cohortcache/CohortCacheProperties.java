package org.cbioportal.infrastructure.cohortcache;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties for the ClickHouse TTL cohort cache ({@code cohort-cache.*}).
 *
 * <p>Uses a two-tier TTL: ClickHouse retains materialized rows/partitions for {@link
 * #tableTtlMinutes} while the application stops referencing an entry after {@link
 * #registryTtlMinutes}. Keeping {@code registryTtlMinutes < tableTtlMinutes} ensures in-flight
 * queries never see rows expire mid-execution and keeps SQL deterministic for ClickHouse {@code
 * use_query_cache = 1}.
 */
@ConfigurationProperties(prefix = "cohort-cache")
public class CohortCacheProperties {

  /** Master switch. Enabled by default with automatic graceful fallback if writes fail. */
  private boolean enabled = true;

  /** Target ClickHouse table (may be database-qualified). Must already exist. */
  private String table = "cohort_cache";

  /** ClickHouse row/partition TTL in minutes (default: 4 hours). */
  private long tableTtlMinutes = 240;

  /** App-side registry TTL in minutes (default: 3.5 hours; must be < tableTtlMinutes). */
  private long registryTtlMinutes = 210;

  /** Maximum number of cohort metadata entries kept in the in-process Caffeine registry. */
  private long maxEntries = 10_000;

  /**
   * Minimum number of explicit sampleIdentifiers required before materializing a sample-only
   * filter.
   */
  private int minExplicitSampleIds = 100;

  /**
   * Minimum number of unique IDs required before materializing a standalone explicit ID list
   * (Results View / Group Comparison).
   */
  private int minExplicitIdListSize = 2_000;

  /** Cooldown in seconds before retrying after a ClickHouse write failure (e.g. read-only user). */
  private long failureCooldownSeconds = 300;

  /**
   * Interval in seconds between lightweight table-truncation checks (0 disables periodic check).
   */
  private long truncationCheckIntervalSeconds = 60;

  /**
   * Max seconds a coalesced waiter thread waits for an in-flight materialization before falling
   * back.
   */
  private long inFlightWaitTimeoutSeconds = 30;

  public boolean isEnabled() {
    return enabled;
  }

  public void setEnabled(boolean enabled) {
    this.enabled = enabled;
  }

  public String getTable() {
    return table;
  }

  public void setTable(String table) {
    this.table = table;
  }

  public long getTableTtlMinutes() {
    return tableTtlMinutes;
  }

  public void setTableTtlMinutes(long tableTtlMinutes) {
    this.tableTtlMinutes = tableTtlMinutes;
  }

  public long getRegistryTtlMinutes() {
    return registryTtlMinutes;
  }

  public void setRegistryTtlMinutes(long registryTtlMinutes) {
    this.registryTtlMinutes = registryTtlMinutes;
  }

  public long getMaxEntries() {
    return maxEntries;
  }

  public void setMaxEntries(long maxEntries) {
    this.maxEntries = maxEntries;
  }

  public int getMinExplicitSampleIds() {
    return minExplicitSampleIds;
  }

  public void setMinExplicitSampleIds(int minExplicitSampleIds) {
    this.minExplicitSampleIds = minExplicitSampleIds;
  }

  public int getMinExplicitIdListSize() {
    return minExplicitIdListSize;
  }

  public void setMinExplicitIdListSize(int minExplicitIdListSize) {
    this.minExplicitIdListSize = minExplicitIdListSize;
  }

  public long getFailureCooldownSeconds() {
    return failureCooldownSeconds;
  }

  public void setFailureCooldownSeconds(long failureCooldownSeconds) {
    this.failureCooldownSeconds = failureCooldownSeconds;
  }

  public long getTruncationCheckIntervalSeconds() {
    return truncationCheckIntervalSeconds;
  }

  public void setTruncationCheckIntervalSeconds(long truncationCheckIntervalSeconds) {
    this.truncationCheckIntervalSeconds = truncationCheckIntervalSeconds;
  }

  public long getInFlightWaitTimeoutSeconds() {
    return inFlightWaitTimeoutSeconds;
  }

  public void setInFlightWaitTimeoutSeconds(long inFlightWaitTimeoutSeconds) {
    this.inFlightWaitTimeoutSeconds = inFlightWaitTimeoutSeconds;
  }
}
