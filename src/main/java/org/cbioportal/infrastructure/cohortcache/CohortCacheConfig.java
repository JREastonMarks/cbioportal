package org.cbioportal.infrastructure.cohortcache;

import org.cbioportal.domain.studyview.CohortMaterializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Wires the ClickHouse TTL cohort cache {@link CohortMaterializer} bean. Enabled by default ({@code
 * cohort-cache.enabled=true}); when disabled, registers {@link CohortMaterializer#NOOP}.
 */
@Configuration
@EnableConfigurationProperties(CohortCacheProperties.class)
public class CohortCacheConfig {

  private static final Logger LOG = LoggerFactory.getLogger(CohortCacheConfig.class);

  @Bean
  @ConditionalOnProperty(
      prefix = "cohort-cache",
      name = "enabled",
      havingValue = "true",
      matchIfMissing = true)
  public ClickHouseCohortCacheService clickHouseCohortCacheService(
      JdbcClient jdbcClient, CohortCacheProperties properties) {
    LOG.info(
        "ClickHouse cohort cache enabled (table={}, registryTtl={}m, tableTtl={}m, maxEntries={})",
        properties.getTable(),
        properties.getRegistryTtlMinutes(),
        properties.getTableTtlMinutes(),
        properties.getMaxEntries());
    return new ClickHouseCohortCacheService(jdbcClient, properties);
  }

  @Bean
  @ConditionalOnProperty(prefix = "cohort-cache", name = "enabled", havingValue = "false")
  public CohortMaterializer noopCohortMaterializer() {
    LOG.info("ClickHouse cohort cache disabled via cohort-cache.enabled=false");
    return CohortMaterializer.NOOP;
  }
}
