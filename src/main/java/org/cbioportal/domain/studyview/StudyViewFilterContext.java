package org.cbioportal.domain.studyview;

import java.io.Serializable;
import java.util.List;
import org.cbioportal.domain.cohort.SampleIdentifier;

public record StudyViewFilterContext(
    List<SampleIdentifier> sampleIdentifiers,
    List<String> studyIds,
    List<ClinicalDataFilter> clinicalDataFilters,
    List<GeneFilter> geneFilters,
    List<StudyViewStructuralVariantFilter> structuralVariantFilters,
    AndedSampleTreatmentFilters sampleTreatmentFilters,
    AndedSampleTreatmentFilters sampleTreatmentGroupFilters,
    AndedSampleTreatmentFilters sampleTreatmentTargetFilters,
    AndedPatientTreatmentFilters patientTreatmentFilters,
    AndedPatientTreatmentFilters patientTreatmentGroupFilters,
    AndedPatientTreatmentFilters patientTreatmentTargetFilters,
    List<List<String>> genomicProfiles,
    List<GenomicDataFilter> genomicDataFilters,
    List<GenericAssayDataFilter> genericAssayDataFilters,
    List<GenericAssaySelectionFilter> genericAssaySelectionFilters,
    List<List<String>> caseLists,
    List<ClinicalDataFilter> customDataFilters,
    AlterationFilter alterationFilter,
    List<DataFilter> clinicalEventFilters,
    List<MutationDataFilter> mutationDataFilters,
    List<CustomSampleIdentifier> customSampleIdentifiers,
    List<String> customDataFilterCancerStudies,
    CategorizedGenericAssayDataCountFilter categorizedGenericAssayDataCountFilter,
    MaterializedCohort materializedCohort)
    implements Serializable {

  public StudyViewFilterContext(
      List<SampleIdentifier> sampleIdentifiers,
      List<String> studyIds,
      List<ClinicalDataFilter> clinicalDataFilters,
      List<GeneFilter> geneFilters,
      List<StudyViewStructuralVariantFilter> structuralVariantFilters,
      AndedSampleTreatmentFilters sampleTreatmentFilters,
      AndedSampleTreatmentFilters sampleTreatmentGroupFilters,
      AndedSampleTreatmentFilters sampleTreatmentTargetFilters,
      AndedPatientTreatmentFilters patientTreatmentFilters,
      AndedPatientTreatmentFilters patientTreatmentGroupFilters,
      AndedPatientTreatmentFilters patientTreatmentTargetFilters,
      List<List<String>> genomicProfiles,
      List<GenomicDataFilter> genomicDataFilters,
      List<GenericAssayDataFilter> genericAssayDataFilters,
      List<GenericAssaySelectionFilter> genericAssaySelectionFilters,
      List<List<String>> caseLists,
      List<ClinicalDataFilter> customDataFilters,
      AlterationFilter alterationFilter,
      List<DataFilter> clinicalEventFilters,
      List<MutationDataFilter> mutationDataFilters,
      List<CustomSampleIdentifier> customSampleIdentifiers,
      List<String> customDataFilterCancerStudies,
      CategorizedGenericAssayDataCountFilter categorizedGenericAssayDataCountFilter) {
    this(
        sampleIdentifiers,
        studyIds,
        clinicalDataFilters,
        geneFilters,
        structuralVariantFilters,
        sampleTreatmentFilters,
        sampleTreatmentGroupFilters,
        sampleTreatmentTargetFilters,
        patientTreatmentFilters,
        patientTreatmentGroupFilters,
        patientTreatmentTargetFilters,
        genomicProfiles,
        genomicDataFilters,
        genericAssayDataFilters,
        genericAssaySelectionFilters,
        caseLists,
        customDataFilters,
        alterationFilter,
        clinicalEventFilters,
        mutationDataFilters,
        customSampleIdentifiers,
        customDataFilterCancerStudies,
        categorizedGenericAssayDataCountFilter,
        null);
  }

  public StudyViewFilterContext withMaterializedCohort(MaterializedCohort cohort) {
    return new StudyViewFilterContext(
        sampleIdentifiers,
        studyIds,
        clinicalDataFilters,
        geneFilters,
        structuralVariantFilters,
        sampleTreatmentFilters,
        sampleTreatmentGroupFilters,
        sampleTreatmentTargetFilters,
        patientTreatmentFilters,
        patientTreatmentGroupFilters,
        patientTreatmentTargetFilters,
        genomicProfiles,
        genomicDataFilters,
        genericAssayDataFilters,
        genericAssaySelectionFilters,
        caseLists,
        customDataFilters,
        alterationFilter,
        clinicalEventFilters,
        mutationDataFilters,
        customSampleIdentifiers,
        customDataFilterCancerStudies,
        categorizedGenericAssayDataCountFilter,
        cohort);
  }

  public boolean isEligibleForCohortCache(int minExplicitSampleIds) {
    if (hasNonStudyCohortFilters()) {
      return true;
    }
    int threshold = Math.max(1, minExplicitSampleIds);
    return filteredSampleCompositeKeys().size() >= threshold;
  }

  private boolean hasNonStudyCohortFilters() {
    return hasNonEmptyNestedList(caseLists)
        || hasNonEmptyNestedList(genomicProfiles)
        || (isNonEmpty(customDataFilters) && customSampleIdentifiers != null)
        || isNonEmpty(geneFilters)
        || isNonEmpty(structuralVariantFilters)
        || isNonEmpty(mutationDataFilters)
        || (sampleTreatmentFilters != null && sampleTreatmentFilters.hasFilters())
        || (sampleTreatmentGroupFilters != null && sampleTreatmentGroupFilters.hasFilters())
        || (sampleTreatmentTargetFilters != null && sampleTreatmentTargetFilters.hasFilters())
        || (patientTreatmentFilters != null && patientTreatmentFilters.hasFilters())
        || (patientTreatmentGroupFilters != null && patientTreatmentGroupFilters.hasFilters())
        || (patientTreatmentTargetFilters != null && patientTreatmentTargetFilters.hasFilters())
        || isNonEmpty(genomicDataFilters)
        || hasCategorizedGenericAssayFilters()
        || isNonEmpty(genericAssaySelectionFilters)
        || isNonEmpty(clinicalDataFilters)
        || isNonEmpty(clinicalEventFilters);
  }

  private boolean hasCategorizedGenericAssayFilters() {
    if (categorizedGenericAssayDataCountFilter == null) {
      return false;
    }
    return isNonEmpty(
            categorizedGenericAssayDataCountFilter.sampleNumericalGenericAssayDataFilters())
        || isNonEmpty(
            categorizedGenericAssayDataCountFilter.sampleCategoricalGenericAssayDataFilters())
        || isNonEmpty(
            categorizedGenericAssayDataCountFilter.patientNumericalGenericAssayDataFilters())
        || isNonEmpty(
            categorizedGenericAssayDataCountFilter.patientCategoricalGenericAssayDataFilters());
  }

  private static boolean isNonEmpty(List<?> list) {
    return list != null && !list.isEmpty();
  }

  private static boolean hasNonEmptyNestedList(List<List<String>> lists) {
    if (lists == null || lists.isEmpty()) {
      return false;
    }
    for (List<String> inner : lists) {
      if (inner != null && !inner.isEmpty()) {
        return true;
      }
    }
    return false;
  }

  public List<String> filteredSampleCompositeKeys() {
    if (sampleIdentifiers == null || sampleIdentifiers.isEmpty()) {
      return List.of();
    }
    return sampleIdentifiers.stream()
        .map(SampleIdentifier::toCompositeClickHouseKey)
        .distinct()
        .toList();
  }

  public List<String> effectiveStudyIds() {
    if (customDataFilterCancerStudies != null && !customDataFilterCancerStudies.isEmpty()) {
      return customDataFilterCancerStudies;
    }
    return studyIds != null ? studyIds : List.of();
  }

  public boolean isCategoricalClinicalDataFilter(ClinicalDataFilter clinicalDataFilter) {
    if (clinicalDataFilter == null
        || clinicalDataFilter.values() == null
        || clinicalDataFilter.values().isEmpty()) {
      return false;
    }
    DataFilterValue firstValue = clinicalDataFilter.values().getFirst();
    DataFilterValue lastValue = clinicalDataFilter.values().getLast();
    DataFilterValue probe =
        firstValue.start() == null && firstValue.end() == null && firstValue.value() == null
            ? lastValue
            : firstValue;
    return probe.value() != null;
  }
}
