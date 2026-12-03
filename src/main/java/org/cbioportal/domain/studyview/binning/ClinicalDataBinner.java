package org.cbioportal.domain.studyview.binning;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.google.common.collect.Range;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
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
  private final Cache<BinKey, List<DataBin>> staticBinsCache =
      Caffeine.newBuilder().maximumSize(1024).expireAfterAccess(1, TimeUnit.HOURS).build();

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
    List<ClinicalDataCountItem> filteredItems =
        studyViewService.getClinicalDataCounts(studyViewFilter, attributeIds);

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
      Map<String, List<ClinicalDataCount>> unfilteredCounts =
          byAttribute(studyViewService.getClinicalDataCounts(partialFilter, attributeIds));
      Map<String, List<ClinicalDataCount>> filteredCounts = byAttribute(filteredItems);
      if (unfilteredCounts.values().stream().flatMap(List::stream).allMatch(c -> c.count() == 0)) {
        return bins;
      }
      for (ClinicalDataBinFilter attribute : attributes) {
        if (attributeDatatypeMap.containsKey(attribute.getAttributeId())) {
          List<ClinicalDataCount> unfiltered =
              unfilteredCounts.getOrDefault(attribute.getAttributeId(), List.of());
          List<DataBin> staticBins =
              staticBinsCache.get(
                  BinKey.of(attribute, unfiltered),
                  k -> dataBinner.calculateDataBins(attribute, toBinnable(unfiltered)));
          recount(
                  copy(staticBins),
                  filteredCounts.getOrDefault(attribute.getAttributeId(), List.of()))
              .forEach(bin -> bins.add(toClinicalDataBin(attribute, bin)));
        }
      }
    } else {
      Map<String, List<Binnable>> filteredData =
          byAttribute(filteredItems).entrySet().stream()
              .collect(Collectors.toMap(Map.Entry::getKey, e -> toBinnable(e.getValue())));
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

  private static Map<String, List<ClinicalDataCount>> byAttribute(
      List<ClinicalDataCountItem> items) {
    return items.stream()
        .flatMap(item -> item.counts().stream())
        .collect(Collectors.groupingBy(ClinicalDataCount::attributeId));
  }

  /** One value per counted sample or patient: the binner works on individual values. */
  private static List<Binnable> toBinnable(List<ClinicalDataCount> counts) {
    List<Binnable> values = new ArrayList<>();
    for (ClinicalDataCount count : counts) {
      Binnable value = new CountedValue(count.attributeId(), count.value());
      for (int i = 0; i < count.count(); i++) {
        values.add(value);
      }
    }
    return values;
  }

  /**
   * Counts the values in the bins as {@link DataBinner#recalcBinCount} does, but once per distinct
   * value, weighted by how often it occurs, instead of once per sample or patient.
   */
  private List<DataBin> recount(List<DataBin> dataBins, List<ClinicalDataCount> counts) {
    record Classified(
        int count,
        List<BigDecimal> numbers,
        List<Range<BigDecimal>> ranges,
        List<String> nonNumbers,
        boolean na) {}
    List<Classified> classified = new ArrayList<>(counts.size());
    long naCount = 0;
    for (ClinicalDataCount count : counts) {
      List<Binnable> one = List.of(new CountedValue(count.attributeId(), count.value()));
      boolean na = DataBinHelper.isNA(count.value());
      classified.add(
          new Classified(
              count.count(),
              dataBinner.filterNumericalValues(one),
              dataBinner.filterSpecialRanges(one),
              dataBinner.filterNonNumericalValues(one),
              na));
      if (na) {
        naCount += count.count();
      }
    }
    for (DataBin dataBin : dataBins) {
      int binCount = 0;
      Range<BigDecimal> range = DataBinHelper.calcRange(dataBin);
      for (Classified c : classified) {
        if (range != null) {
          for (BigDecimal value : c.numbers()) {
            if (range.contains(value)) {
              binCount += c.count();
            }
          }
          for (Range<BigDecimal> r : c.ranges()) {
            if (range.encloses(r)) {
              binCount += c.count();
            }
          }
        } else {
          for (String value : c.nonNumbers()) {
            if (value.equalsIgnoreCase(dataBin.getSpecialValue())) {
              binCount += c.count();
            }
          }
        }
      }
      dataBin.setCount("NA".equalsIgnoreCase(dataBin.getSpecialValue()) ? (int) naCount : binCount);
    }
    return dataBins;
  }

  private static List<DataBin> copy(List<DataBin> bins) {
    List<DataBin> copies = new ArrayList<>(bins.size());
    for (DataBin bin : bins) {
      DataBin copy = new DataBin();
      copy.setSpecialValue(bin.getSpecialValue());
      copy.setStart(bin.getStart());
      copy.setEnd(bin.getEnd());
      copy.setCount(bin.getCount());
      copies.add(copy);
    }
    return copies;
  }

  /**
   * The static bins of an attribute depend only on its bin settings and on the values of the
   * unfiltered cohort, so they are cached by both; new data gives new counts and so a new key.
   */
  private record BinKey(
      String attributeId,
      Boolean disableLogScale,
      List<BigDecimal> customBins,
      DataBinFilter.BinMethod binMethod,
      BigDecimal binSize,
      BigDecimal anchorValue,
      BigDecimal start,
      BigDecimal end,
      List<ClinicalDataCount> unfilteredCounts) {
    static BinKey of(ClinicalDataBinFilter filter, List<ClinicalDataCount> unfilteredCounts) {
      BinsGeneratorConfig generator = filter.getBinsGeneratorConfig();
      return new BinKey(
          filter.getAttributeId(),
          filter.getDisableLogScale(),
          filter.getCustomBins() == null ? null : List.copyOf(filter.getCustomBins()),
          filter.getBinMethod(),
          generator == null ? null : generator.getBinSize(),
          generator == null ? null : generator.getAnchorValue(),
          filter.getStart(),
          filter.getEnd(),
          unfilteredCounts.stream()
              .sorted(
                  Comparator.comparing(
                          ClinicalDataCount::value,
                          Comparator.nullsFirst(Comparator.naturalOrder()))
                      .thenComparingInt(ClinicalDataCount::count))
              .toList());
    }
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
