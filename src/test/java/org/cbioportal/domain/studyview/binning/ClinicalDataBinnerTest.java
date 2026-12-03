package org.cbioportal.domain.studyview.binning;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.cbioportal.domain.clinical.ClinicalDataCount;
import org.cbioportal.domain.clinical.ClinicalDataCountItem;
import org.cbioportal.domain.clinical.ClinicalDataType;
import org.cbioportal.domain.studyview.ClinicalDataFilter;
import org.cbioportal.domain.studyview.DataFilterValue;
import org.cbioportal.domain.studyview.StudyViewFilter;
import org.cbioportal.domain.studyview.StudyViewService;
import org.cbioportal.domain.studyview.binning.ClinicalDataBinner.ClinicalDataBinCountFilter;
import org.cbioportal.domain.studyview.binning.ClinicalDataBinner.DataBinMethod;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class ClinicalDataBinnerTest {

  /** Ages 1..100 once each, plus 7 NA. */
  private static List<ClinicalDataCountItem> ages(int from, int to) {
    List<ClinicalDataCount> counts = new ArrayList<>();
    for (int age = from; age <= to; age++) {
      counts.add(new ClinicalDataCount("AGE", String.valueOf(age), 1));
    }
    counts.add(new ClinicalDataCount("AGE", "NA", 7));
    return List.of(new ClinicalDataCountItem("AGE", counts));
  }

  private static DataBinner dataBinner() {
    DataBinner binner = new DataBinner();
    ReflectionTestUtils.setField(binner, "discreteDataBinner", new DiscreteDataBinner());
    ReflectionTestUtils.setField(binner, "linearDataBinner", new LinearDataBinner());
    ReflectionTestUtils.setField(
        binner, "scientificSmallDataBinner", new ScientificSmallDataBinner());
    ReflectionTestUtils.setField(binner, "logScaleDataBinner", new LogScaleDataBinner());
    return binner;
  }

  @Test
  void staticBinsComeFromTheUnfilteredCohortAndCountsFromTheFilteredOne() {
    StudyViewService studyViewService = mock(StudyViewService.class);
    when(studyViewService.getClinicalAttributeDataTypeMap())
        .thenReturn(Map.of("AGE", ClinicalDataType.PATIENT));
    // the unfiltered cohort has no clinical data filter, the filtered one has a SEX filter
    when(studyViewService.getClinicalDataCounts(
            argThat(f -> f != null && f.clinicalDataFilters() == null), any()))
        .thenReturn(ages(1, 100));
    when(studyViewService.getClinicalDataCounts(
            argThat(f -> f != null && f.clinicalDataFilters() != null), any()))
        .thenReturn(ages(41, 60));

    StudyViewFilter filter =
        new StudyViewFilter(
            null,
            List.of("s"),
            List.of(
                new ClinicalDataFilter("SEX", List.of(new DataFilterValue(null, null, "Male")))),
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
    ClinicalDataBinFilter age = new ClinicalDataBinFilter();
    age.setAttributeId("AGE");
    ClinicalDataBinFilter other = new ClinicalDataBinFilter();
    other.setAttributeId("OTHER");
    ClinicalDataBinner binner = new ClinicalDataBinner(studyViewService, dataBinner());

    List<ClinicalDataBin> filtered =
        binner.fetchClinicalDataBinCounts(
            DataBinMethod.STATIC, new ClinicalDataBinCountFilter(List.of(age, other), filter));
    List<ClinicalDataBin> unfiltered =
        binner.fetchClinicalDataBinCounts(
            DataBinMethod.STATIC,
            new ClinicalDataBinCountFilter(
                List.of(age, other), StudyViewFilter.forStudies(List.of("s"))));

    // same bins (none for OTHER, which no study has), counts of ages 41..60 only, NA bin last
    assertEquals(unfiltered.size(), filtered.size());
    for (int i = 0; i < filtered.size(); i++) {
      assertEquals("AGE", filtered.get(i).getAttributeId());
      assertEquals(unfiltered.get(i).getStart(), filtered.get(i).getStart());
      assertEquals(unfiltered.get(i).getEnd(), filtered.get(i).getEnd());
    }
    assertEquals("NA", filtered.getLast().getSpecialValue());
    assertEquals(7, filtered.getLast().getCount());
    assertEquals(
        20,
        filtered.stream()
            .filter(b -> b.getSpecialValue() == null)
            .mapToInt(DataBin::getCount)
            .sum());
    assertEquals(
        100,
        unfiltered.stream()
            .filter(b -> !"NA".equals(b.getSpecialValue()))
            .mapToInt(DataBin::getCount)
            .sum());
  }
}
