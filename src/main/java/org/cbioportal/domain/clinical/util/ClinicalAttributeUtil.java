package org.cbioportal.domain.clinical.util;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.cbioportal.domain.clinical.ClinicalAttribute;
import org.cbioportal.domain.clinical.ClinicalDataCount;
import org.cbioportal.domain.clinical.ClinicalDataCountItem;

public final class ClinicalAttributeUtil {

  private ClinicalAttributeUtil() {}

  public static CategorizedClinicalAttributeIds categorizeClinicalAttributes(
      List<ClinicalAttribute> clinicalAttributes) {
    if (clinicalAttributes == null || clinicalAttributes.isEmpty()) {
      return new CategorizedClinicalAttributeIds(List.of(), List.of(), List.of());
    }

    Map<String, List<ClinicalAttribute>> byId =
        clinicalAttributes.stream()
            .collect(
                Collectors.groupingBy(
                    ClinicalAttribute::attrId, LinkedHashMap::new, Collectors.toList()));

    Set<String> sampleAttributeIds = new LinkedHashSet<>();
    Set<String> patientAttributeIds = new LinkedHashSet<>();
    Set<String> conflictingAttributeIds = new LinkedHashSet<>();

    for (Map.Entry<String, List<ClinicalAttribute>> entry : byId.entrySet()) {
      String attrId = entry.getKey();
      boolean hasSample = false;
      boolean hasPatient = false;
      for (ClinicalAttribute attribute : entry.getValue()) {
        if (attribute.patientAttribute()) {
          hasPatient = true;
        } else {
          hasSample = true;
        }
      }
      if (hasSample && hasPatient) {
        conflictingAttributeIds.add(attrId);
      } else if (hasPatient) {
        patientAttributeIds.add(attrId);
      } else {
        sampleAttributeIds.add(attrId);
      }
    }

    return new CategorizedClinicalAttributeIds(
        List.copyOf(sampleAttributeIds),
        List.copyOf(patientAttributeIds),
        List.copyOf(conflictingAttributeIds));
  }

  /**
   * Merges values that differ only in case (TRUE, True, true) into one count. The merged value is
   * the largest of the spellings by {@link String#compareTo}, so lower case wins: 'True' is picked
   * from 'TRUE' and 'True', and 'true' from 'TRUE', 'True' and 'true'.
   */
  public static List<ClinicalDataCount> normalizeDataCounts(List<ClinicalDataCount> counts) {
    if (counts == null || counts.isEmpty()) {
      return List.of();
    }
    Map<String, ClinicalDataCount> byLowerValue = new LinkedHashMap<>(counts.size());
    for (ClinicalDataCount c : counts) {
      byLowerValue.merge(
          c.value() == null ? null : c.value().toLowerCase(),
          c,
          (a, b) ->
              new ClinicalDataCount(
                  a.attributeId() != null ? a.attributeId() : b.attributeId(),
                  a.value() == null || (b.value() != null && b.value().compareTo(a.value()) > 0)
                      ? b.value()
                      : a.value(),
                  a.count() + b.count()));
    }
    return List.copyOf(byLowerValue.values());
  }

  /**
   * Adds an 'NA' count for each requested attribute that has no row in the filtered cohort: the
   * whole filtered cohort (patients for a patient attribute, samples otherwise) is NA for it.
   */
  public static List<ClinicalDataCountItem> addClinicalDataCountsForMissingAttributes(
      List<ClinicalDataCountItem> existingItems,
      List<ClinicalAttribute> attributes,
      int filteredSampleCount,
      int filteredPatientCount) {
    Set<String> presentAttrIds =
        existingItems.stream().map(ClinicalDataCountItem::attributeId).collect(Collectors.toSet());
    List<ClinicalDataCountItem> merged = new ArrayList<>(existingItems);
    Set<String> added = new LinkedHashSet<>();
    for (ClinicalAttribute attr : attributes) {
      String attrId = attr.attrId();
      if (!presentAttrIds.contains(attrId) && added.add(attrId)) {
        int naCount = attr.patientAttribute() ? filteredPatientCount : filteredSampleCount;
        merged.add(
            new ClinicalDataCountItem(
                attrId, List.of(new ClinicalDataCount(attrId, "NA", naCount))));
      }
    }
    return List.copyOf(merged);
  }

  /** Sums the counts of identical values within each attribute. */
  public static List<ClinicalDataCountItem> mergeClinicalDataCounts(
      List<ClinicalDataCountItem> items) {
    if (items == null || items.isEmpty()) {
      return List.of();
    }
    List<ClinicalDataCountItem> result = new ArrayList<>(items.size());
    for (ClinicalDataCountItem item : items) {
      Map<String, Integer> sumByValue = new LinkedHashMap<>();
      for (ClinicalDataCount c : item.counts()) {
        sumByValue.merge(c.value(), c.count(), Integer::sum);
      }
      List<ClinicalDataCount> counts = new ArrayList<>(sumByValue.size());
      sumByValue.forEach((v, n) -> counts.add(new ClinicalDataCount(item.attributeId(), v, n)));
      result.add(new ClinicalDataCountItem(item.attributeId(), List.copyOf(counts)));
    }
    return List.copyOf(result);
  }

  public record CategorizedClinicalAttributeIds(
      List<String> sampleAttributeIds,
      List<String> patientAttributeIds,
      List<String> conflictingAttributeIds) {}
}
