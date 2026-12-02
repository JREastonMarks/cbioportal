package org.cbioportal.domain.studyview;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.cbioportal.domain.cohort.SampleIdentifier;
import org.junit.jupiter.api.Test;

class StudyViewFilterSqlBuilderCohortCacheTest {

  @Test
  void unfilteredStudyQueryIsNotEligibleForCohortCache() {
    StudyViewFilterContext ctx =
        StudyViewFilterFactory.make(StudyViewFilter.forStudies(List.of("brca_tcga")), List.of());

    assertFalse(ctx.isEligibleForCohortCache(100));
  }

  @Test
  void explicitSampleListEligibilityRespectsThreshold() {
    List<SampleIdentifier> small = new ArrayList<>();
    for (int i = 0; i < 10; i++) {
      small.add(new SampleIdentifier("brca_tcga", "S" + i));
    }
    StudyViewFilterContext smallCtx =
        StudyViewFilterFactory.make(StudyViewFilter.forSamples(small), List.of());
    assertFalse(smallCtx.isEligibleForCohortCache(100));
    assertTrue(smallCtx.isEligibleForCohortCache(10));
  }

  @Test
  void filteredClinicalQueryIsEligibleForCohortCache() {
    StudyViewFilter filter =
        new StudyViewFilter(
            null,
            List.of("brca_tcga"),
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
    StudyViewFilterContext ctx = StudyViewFilterFactory.make(filter, List.of());
    assertTrue(ctx.isEligibleForCohortCache(100));
  }

  @Test
  void materializedCohortSubstitutesCohortCacheSubquery() {
    StudyViewFilter filter =
        new StudyViewFilter(
            null,
            List.of("brca_tcga"),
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
    StudyViewFilterContext base = StudyViewFilterFactory.make(filter, List.of());
    StudyViewFilterContext cached =
        base.withMaterializedCohort(new MaterializedCohort("cohort_cache", "key123", false));

    Map<String, Object> inlineParams = new LinkedHashMap<>();
    String inlineSql = StudyViewFilterSqlBuilder.buildSampleUniqueIdsSubquery(base, inlineParams);
    assertTrue(inlineSql.contains("INTERSECT"));
    assertFalse(inlineSql.contains("cohort_cache"));

    Map<String, Object> cachedParams = new LinkedHashMap<>();
    String cachedSql = StudyViewFilterSqlBuilder.buildSampleUniqueIdsSubquery(cached, cachedParams);
    assertEquals(
        "SELECT sample_unique_id FROM cohort_cache WHERE cohort_key = :svf_cohortKey", cachedSql);
    assertEquals("key123", cachedParams.get("svf_cohortKey"));
  }

  @Test
  void emptyMaterializedCohortShortCircuitsWithWhereFalse() {
    StudyViewFilterContext base =
        StudyViewFilterFactory.make(StudyViewFilter.forStudies(List.of("brca_tcga")), List.of());
    StudyViewFilterContext emptyCohort =
        base.withMaterializedCohort(new MaterializedCohort("cohort_cache", "emptyKey", true));

    Map<String, Object> params = new LinkedHashMap<>();
    String sql = StudyViewFilterSqlBuilder.buildSampleUniqueIdsSubquery(emptyCohort, params);

    assertEquals("SELECT sample_unique_id FROM sample_derived WHERE 1 = 0", sql);
    assertTrue(params.isEmpty());
  }

  @Test
  void applyUsingPatientIdRetainsStudyPruningWithMaterializedCohort() {
    StudyViewFilterContext base =
        StudyViewFilterFactory.make(StudyViewFilter.forStudies(List.of("brca_tcga")), List.of());
    StudyViewFilterContext cached =
        base.withMaterializedCohort(new MaterializedCohort("cohort_cache", "key123", false));

    Map<String, Object> params = new LinkedHashMap<>();
    String sql = StudyViewFilterSqlBuilder.applyUsingPatientId("patient_unique_id", cached, params);

    assertEquals(
        "patient_unique_id IN (SELECT patient_unique_id FROM sample_derived WHERE "
            + "cancer_study_identifier IN (:svf_patientStudyIds) AND sample_unique_id IN ("
            + "SELECT sample_unique_id FROM cohort_cache WHERE cohort_key = :svf_cohortKey))",
        sql);
    assertEquals(List.of("brca_tcga"), params.get("svf_patientStudyIds"));
    assertEquals("key123", params.get("svf_cohortKey"));
  }

  @Test
  void materializedCohortRejectsUnsafeTableNames() {
    assertThrows(
        IllegalArgumentException.class,
        () -> new MaterializedCohort("cohort_cache; DROP TABLE sample", "k", false));
    assertThrows(
        IllegalArgumentException.class, () -> new MaterializedCohort("cohort cache", "k", false));
    assertThrows(
        IllegalArgumentException.class, () -> new MaterializedCohort("cohort_cache", "  ", false));

    MaterializedCohort qualified = new MaterializedCohort("cbioportal.cohort_cache", "abc", false);
    assertEquals("cbioportal.cohort_cache", qualified.tableName());
  }
}
