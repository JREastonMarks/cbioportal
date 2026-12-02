package org.cbioportal.domain.studyview;

import java.io.Serializable;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Reference to a filtered cohort materialized in a ClickHouse TTL table (e.g. {@code
 * cohort_cache}). Carried on {@link StudyViewFilterContext} so {@link StudyViewFilterSqlBuilder}
 * can substitute a fast primary-key lookup (or empty short-circuit) in place of the full inline
 * multi-table {@code INTERSECT} subquery.
 */
public record MaterializedCohort(String tableName, String cohortKey, boolean empty)
    implements Serializable {

  private static final Pattern SAFE_TABLE_NAME =
      Pattern.compile("^[a-zA-Z_][a-zA-Z0-9_]*(\\.[a-zA-Z_][a-zA-Z0-9_]*)?$");

  public MaterializedCohort {
    Objects.requireNonNull(tableName, "tableName must not be null");
    Objects.requireNonNull(cohortKey, "cohortKey must not be null");
    if (!SAFE_TABLE_NAME.matcher(tableName).matches()) {
      throw new IllegalArgumentException(
          "Unsafe cohort cache table name (must be [db.]table identifier): " + tableName);
    }
    if (cohortKey.isBlank()) {
      throw new IllegalArgumentException("cohortKey must not be blank");
    }
  }

  public static void validateTableName(String tableName) {
    if (tableName == null || !SAFE_TABLE_NAME.matcher(tableName).matches()) {
      throw new IllegalArgumentException(
          "Unsafe cohort cache table name (must be [db.]table identifier): " + tableName);
    }
  }
}
