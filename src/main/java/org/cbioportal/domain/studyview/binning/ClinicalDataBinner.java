package org.cbioportal.domain.studyview.binning;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.cbioportal.domain.clinical.ClinicalDataCount;
import org.cbioportal.domain.clinical.ClinicalDataCountItem;
import org.cbioportal.domain.clinical.ClinicalDataType;
import org.cbioportal.domain.studyview.StudyViewFilter;
import org.cbioportal.domain.studyview.StudyViewService;
import org.springframework.stereotype.Component;

/**
 * Bin counts of numeric clinical attributes for the study view, computed as master's
 * ClinicalDataBinner does: the bins come from the clinical data counts of the unfiltered cohort
 * (the studies and sample identifiers of the filter only), so they stay the same while filters
 * change, and the counts come from the filtered cohort. Values are binned by {@link DataBinner}.
 */
@Component
public class ClinicalDataBinner {

  /** The request of /clinical-data-bin-counts/fetch. */
  public record ClinicalDataBinCountFilter(
      List<ClinicalDataBinFilter> attributes, StudyViewFilter studyViewFilter) {}

  public enum DataBinMethod {
    STATIC,
    DYNAMIC
  }

  private final StudyViewService studyViewService;
  private final DataBinner dataBinner;

  public ClinicalDataBinner(StudyViewService studyViewService, DataBinner dataBinner) {
    this.studyViewService = studyViewService;
    this.dataBinner = dataBinner;
  }

  public List<ClinicalDataBin> fetchClinicalDataBinCounts(
      DataBinMethod dataBinMethod, ClinicalDataBinCountFilter filter) {
    List<ClinicalDataBinFilter> attributes = filter.attributes();
    StudyViewFilter studyViewFilter = filter.studyViewFilter();
    // A chart is not filtered by its own selection.
    if (attributes.size() == 1) {
      studyViewFilter =
          studyViewFilter.withoutClinicalDataFilter(attributes.getFirst().getAttributeId());
    }
    List<String> attributeIds =
        attributes.stream().map(ClinicalDataBinFilter::getAttributeId).toList();

    Map<String, ClinicalDataType> attributeDatatypeMap =
        studyViewService.getClinicalAttributeDataTypeMap();
    Map<String, List<Binnable>> filteredData =
        toBinnable(studyViewService.getClinicalDataCounts(studyViewFilter, attributeIds));

    List<ClinicalDataBin> bins = new ArrayList<>();
    if (dataBinMethod == DataBinMethod.STATIC) {
      StudyViewFilter partialFilter =
          new StudyViewFilter(
              studyViewFilter.sampleIdentifiers(),
              studyViewFilter.studyIds(),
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
              null,
              null);
      Map<String, List<Binnable>> unfilteredData =
          toBinnable(studyViewService.getClinicalDataCounts(partialFilter, attributeIds));
      if (unfilteredData.values().stream().allMatch(List::isEmpty)) {
        return bins;
      }
      for (ClinicalDataBinFilter attribute : attributes) {
        if (attributeDatatypeMap.containsKey(attribute.getAttributeId())) {
          dataBinner
              .calculateClinicalDataBins(
                  attribute,
                  filteredData.getOrDefault(attribute.getAttributeId(), List.of()),
                  unfilteredData.getOrDefault(attribute.getAttributeId(), List.of()))
              .forEach(bin -> bins.add(toClinicalDataBin(attribute, bin)));
        }
      }
    } else {
      if (filteredData.values().stream().allMatch(List::isEmpty)) {
        return bins;
      }
      for (ClinicalDataBinFilter attribute : attributes) {
        if (attributeDatatypeMap.containsKey(attribute.getAttributeId())) {
          dataBinner
              .calculateDataBins(
                  attribute, filteredData.getOrDefault(attribute.getAttributeId(), List.of()))
              .forEach(bin -> bins.add(toClinicalDataBin(attribute, bin)));
        }
      }
    }
    return bins;
  }

  /** One value per counted sample or patient: the binner works on individual values. */
  private static Map<String, List<Binnable>> toBinnable(List<ClinicalDataCountItem> items) {
    return items.stream()
        .flatMap(item -> item.counts().stream())
        .flatMap(
            (ClinicalDataCount count) -> {
              List<Binnable> values = new ArrayList<>(count.count());
              Binnable value = new CountedValue(count.attributeId(), count.value());
              for (int i = 0; i < count.count(); i++) {
                values.add(value);
              }
              return values.stream();
            })
        .collect(Collectors.groupingBy(Binnable::getAttrId));
  }

  private static ClinicalDataBin toClinicalDataBin(ClinicalDataBinFilter attribute, DataBin bin) {
    ClinicalDataBin clinicalDataBin = new ClinicalDataBin();
    clinicalDataBin.setAttributeId(attribute.getAttributeId());
    clinicalDataBin.setCount(bin.getCount());
    clinicalDataBin.setEnd(bin.getEnd());
    clinicalDataBin.setSpecialValue(bin.getSpecialValue());
    clinicalDataBin.setStart(bin.getStart());
    return clinicalDataBin;
  }

  private record CountedValue(String attrId, String attrValue) implements Binnable {
    @Override
    public String getAttrId() {
      return attrId;
    }

    @Override
    public String getAttrValue() {
      return attrValue;
    }

    @Override
    public String getSampleId() {
      return null;
    }

    @Override
    public String getPatientId() {
      return null;
    }

    @Override
    public String getStudyId() {
      return null;
    }

    @Override
    public Boolean isPatientAttribute() {
      return null;
    }
  }
}
