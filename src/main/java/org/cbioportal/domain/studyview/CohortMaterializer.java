package org.cbioportal.domain.studyview;

import java.util.Collection;
import java.util.Optional;

/**
 * Resolves a {@link StudyViewFilterContext} or a large explicit ID list into a materialized cohort
 * reference when eligible. Returns {@link Optional#empty()} when the filter should be evaluated
 * inline (e.g. unfiltered study queries, small ID lists, disabled cache, or graceful fallback after
 * a write failure).
 */
@FunctionalInterface
public interface CohortMaterializer {

  CohortMaterializer NOOP = context -> Optional.empty();

  Optional<MaterializedCohort> materializeIfEligible(StudyViewFilterContext context);

  /**
   * Materializes a large explicit ID list (e.g. Results View or Group Comparison cohorts with &ge;
   * 2,000 unique IDs) into {@code cohort_cache} so parallel queries avoid reparsing multi-megabyte
   * {@code IN (...)} SQL ASTs.
   */
  default Optional<MaterializedCohort> materializeExplicitIds(Collection<String> ids) {
    return Optional.empty();
  }
}
