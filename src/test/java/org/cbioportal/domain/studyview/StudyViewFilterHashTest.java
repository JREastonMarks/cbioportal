package org.cbioportal.domain.studyview;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import org.cbioportal.domain.cohort.SampleIdentifier;
import org.cbioportal.domain.treatment.TemporalRelation;
import org.junit.jupiter.api.Test;

class StudyViewFilterHashTest {

  @Test
  void hashIs64CharLowercaseHexAndDeterministic() {
    StudyViewFilterContext ctx =
        StudyViewFilterFactory.make(
            withClinical(
                List.of("msk_impact"),
                List.of(
                    new ClinicalDataFilter(
                        "CANCER_TYPE", List.of(DataFilterValue.ofValue("Breast"))))),
            List.of());

    String h1 = StudyViewFilterHash.hash(ctx);
    String h2 = StudyViewFilterHash.hash(ctx);

    assertEquals(h1, h2);
    assertTrue(h1.matches("^[0-9a-f]{64}$"), "Expected 64-char hex SHA-256, got: " + h1);
  }

  @Test
  void hashIsOrderIndependentAcrossStudiesSamplesAndFilters() {
    StudyViewFilter f1 =
        new StudyViewFilter(
            List.of(new SampleIdentifier("s1", "b"), new SampleIdentifier("s1", "a")),
            List.of("study_b", "study_a"),
            List.of(
                new ClinicalDataFilter(
                    "SEX",
                    List.of(DataFilterValue.ofValue("Female"), DataFilterValue.ofValue("Male"))),
                new ClinicalDataFilter(
                    "AGE",
                    List.of(
                        DataFilterValue.ofRange(new BigDecimal("40.0"), new BigDecimal("60.00"))))),
            List.of(
                new GeneFilter(
                    Set.of("study_a_mutations", "study_b_mutations"),
                    List.of(
                        List.of(
                            GeneFilterQuery.simple("TP53", List.of()),
                            GeneFilterQuery.simple("KRAS", List.of()))))),
            null,
            new AndedSampleTreatmentFilters(
                List.of(
                    new OredSampleTreatmentFilters(
                        List.of(
                            new SampleTreatmentFilter("CISPLATIN", TemporalRelation.Pre),
                            new SampleTreatmentFilter("CARBOPLATIN", TemporalRelation.Post))))),
            null,
            null,
            new AndedPatientTreatmentFilters(
                List.of(
                    new OredPatientTreatmentFilters(
                        List.of(
                            new PatientTreatmentFilter("DRUG_B"),
                            new PatientTreatmentFilter("DRUG_A"))))),
            null,
            null,
            List.of(List.of("cna", "mutations")),
            null,
            null,
            null,
            List.of(List.of("sequenced", "cna")),
            null,
            null,
            null,
            null,
            null);

    StudyViewFilter f2 =
        new StudyViewFilter(
            List.of(new SampleIdentifier("s1", "a"), new SampleIdentifier("s1", "b")),
            List.of("study_a", "study_b"),
            List.of(
                new ClinicalDataFilter(
                    "AGE",
                    List.of(DataFilterValue.ofRange(new BigDecimal("40"), new BigDecimal("60")))),
                new ClinicalDataFilter(
                    "SEX",
                    List.of(DataFilterValue.ofValue("Male"), DataFilterValue.ofValue("Female")))),
            List.of(
                new GeneFilter(
                    Set.of("study_b_mutations", "study_a_mutations"),
                    List.of(
                        List.of(
                            GeneFilterQuery.simple("KRAS", List.of()),
                            GeneFilterQuery.simple("TP53", List.of()))))),
            null,
            new AndedSampleTreatmentFilters(
                List.of(
                    new OredSampleTreatmentFilters(
                        List.of(
                            new SampleTreatmentFilter("CARBOPLATIN", TemporalRelation.Post),
                            new SampleTreatmentFilter("CISPLATIN", TemporalRelation.Pre))))),
            null,
            null,
            new AndedPatientTreatmentFilters(
                List.of(
                    new OredPatientTreatmentFilters(
                        List.of(
                            new PatientTreatmentFilter("DRUG_A"),
                            new PatientTreatmentFilter("DRUG_B"))))),
            null,
            null,
            List.of(List.of("mutations", "cna")),
            null,
            null,
            null,
            List.of(List.of("cna", "sequenced")),
            null,
            null,
            null,
            null,
            null);

    StudyViewFilterContext ctx1 = StudyViewFilterFactory.make(f1, List.of());
    StudyViewFilterContext ctx2 = StudyViewFilterFactory.make(f2, List.of());

    assertEquals(StudyViewFilterHash.hash(ctx1), StudyViewFilterHash.hash(ctx2));
  }

  @Test
  void alterationFilterAndMaterializedCohortAreExcludedFromHash() {
    StudyViewFilter base =
        withClinical(
            List.of("msk_impact"),
            List.of(new ClinicalDataFilter("SEX", List.of(DataFilterValue.ofValue("Female")))));

    AlterationFilter altFilter =
        new AlterationFilter(
            java.util.Map.of(MutationEventType.missense, true),
            java.util.Map.of(CnaAlterationType.AMP, true),
            Boolean.TRUE,
            true,
            false,
            false,
            true,
            false,
            false,
            java.util.Map.of("Tier1", true),
            false);

    StudyViewFilter withAlt =
        new StudyViewFilter(
            base.sampleIdentifiers(),
            base.studyIds(),
            base.clinicalDataFilters(),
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
            altFilter,
            null,
            null,
            null);

    StudyViewFilterContext ctxBase = StudyViewFilterFactory.make(base, List.of());
    StudyViewFilterContext ctxAlt = StudyViewFilterFactory.make(withAlt, List.of());
    StudyViewFilterContext ctxMat =
        ctxBase.withMaterializedCohort(new MaterializedCohort("cohort_cache", "abc123", false));

    assertEquals(StudyViewFilterHash.hash(ctxBase), StudyViewFilterHash.hash(ctxAlt));
    assertEquals(StudyViewFilterHash.hash(ctxBase), StudyViewFilterHash.hash(ctxMat));
  }

  @Test
  void distinctFiltersProduceDistinctHashes() {
    StudyViewFilterContext female =
        StudyViewFilterFactory.make(
            withClinical(
                List.of("msk_impact"),
                List.of(new ClinicalDataFilter("SEX", List.of(DataFilterValue.ofValue("Female"))))),
            List.of());
    StudyViewFilterContext male =
        StudyViewFilterFactory.make(
            withClinical(
                List.of("msk_impact"),
                List.of(new ClinicalDataFilter("SEX", List.of(DataFilterValue.ofValue("Male"))))),
            List.of());
    StudyViewFilterContext otherStudy =
        StudyViewFilterFactory.make(
            withClinical(
                List.of("brca_tcga"),
                List.of(new ClinicalDataFilter("SEX", List.of(DataFilterValue.ofValue("Female"))))),
            List.of());
    StudyViewFilterContext withTxPre =
        StudyViewFilterFactory.make(
            new StudyViewFilter(
                null,
                List.of("msk_impact"),
                null,
                null,
                null,
                new AndedSampleTreatmentFilters(
                    List.of(
                        new OredSampleTreatmentFilters(
                            List.of(
                                new SampleTreatmentFilter("CISPLATIN", TemporalRelation.Pre))))),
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
                null),
            List.of());
    StudyViewFilterContext withTxPost =
        StudyViewFilterFactory.make(
            new StudyViewFilter(
                null,
                List.of("msk_impact"),
                null,
                null,
                null,
                new AndedSampleTreatmentFilters(
                    List.of(
                        new OredSampleTreatmentFilters(
                            List.of(
                                new SampleTreatmentFilter("CISPLATIN", TemporalRelation.Post))))),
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
                null),
            List.of());

    assertNotEquals(StudyViewFilterHash.hash(female), StudyViewFilterHash.hash(male));
    assertNotEquals(StudyViewFilterHash.hash(female), StudyViewFilterHash.hash(otherStudy));
    assertNotEquals(StudyViewFilterHash.hash(withTxPre), StudyViewFilterHash.hash(withTxPost));
  }

  private static StudyViewFilter withClinical(
      List<String> studyIds, List<ClinicalDataFilter> clinicalFilters) {
    return new StudyViewFilter(
        null,
        studyIds,
        clinicalFilters,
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
  }
}
