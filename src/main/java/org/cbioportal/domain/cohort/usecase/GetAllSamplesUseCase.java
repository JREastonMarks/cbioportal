package org.cbioportal.domain.cohort.usecase;

import java.util.List;
import java.util.stream.Stream;
import org.cbioportal.domain.cohort.Sample;
import org.cbioportal.domain.cohort.repository.SampleRepository;
import org.cbioportal.domain.common.ProjectionType;
import org.springframework.stereotype.Service;

@Service
public class GetAllSamplesUseCase {

  private final SampleRepository sampleRepository;

  public GetAllSamplesUseCase(SampleRepository sampleRepository) {
    this.sampleRepository = sampleRepository;
  }

  public List<Sample> execute(
      String keyword,
      List<String> studyIds,
      ProjectionType projection,
      int pageSize,
      int pageNumber,
      String sort,
      String direction) {
    return sampleRepository.getAllSamples(
        keyword, studyIds, projection, pageSize, pageNumber, sort, direction);
  }

  public Stream<Sample> stream(
      String keyword,
      List<String> studyIds,
      ProjectionType projection,
      int pageSize,
      int pageNumber,
      String sort,
      String direction) {
    return sampleRepository.streamAllSamples(
        keyword, studyIds, projection, pageSize, pageNumber, sort, direction);
  }
}
