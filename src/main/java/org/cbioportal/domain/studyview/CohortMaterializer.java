package org.cbioportal.domain.studyview;

import java.util.Optional;

/**
 * Resolves a {@link StudyViewFilterContext} into a materialized cohort reference when eligible.
 * Returns {@link Optional#empty()} when the filter should be evaluated inline (e.g. unfiltered
 * study queries, disabled cache, or graceful fallback after a write failure).
 */
@FunctionalInterface
public interface CohortMaterializer {

  CohortMaterializer NOOP = context -> Optional.empty();

  Optional<MaterializedCohort> materializeIfEligible(StudyViewFilterContext context);
}
