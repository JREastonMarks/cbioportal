package org.cbioportal.domain.cohort.usecase;

import java.util.List;
import java.util.stream.Stream;
import org.cbioportal.domain.cohort.Sample;
import org.cbioportal.domain.cohort.repository.SampleRepository;
import org.cbioportal.domain.studyview.StudyViewFilterContext;
import org.springframework.stereotype.Service;

@Service
public class GetFilteredSamplesUseCase {

  private final SampleRepository sampleRepository;

  public GetFilteredSamplesUseCase(SampleRepository sampleRepository) {
    this.sampleRepository = sampleRepository;
  }

  public List<Sample> execute(StudyViewFilterContext studyViewFilterContext) {
    return sampleRepository.getFilteredSamples(studyViewFilterContext);
  }

  public Stream<Sample> stream(StudyViewFilterContext studyViewFilterContext) {
    return sampleRepository.streamFilteredSamples(studyViewFilterContext);
  }
}
