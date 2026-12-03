package org.cbioportal.application.rest.mapper;

import java.util.List;
import org.cbioportal.application.rest.response.CancerStudyDTO;
import org.cbioportal.application.rest.response.MolecularProfileDTO;
import org.cbioportal.domain.profile.MolecularProfile;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.factory.Mappers;

@Mapper(uses = CancerStudyMapper.class)
public interface MolecularProfileMapper {
  MolecularProfileMapper INSTANCE = Mappers.getMapper(MolecularProfileMapper.class);

  @Mapping(target = "study", expression = "java(studyWithoutCounts(molecularProfile))")
  @Mapping(
      target = "datatype",
      expression =
          "java(molecularProfile.datatype() == null ? null : molecularProfile.datatype().dbValue())")
  @Mapping(
      target = "pivotThreshold",
      expression =
          "java(molecularProfile.pivotThreshold() == null ? null : molecularProfile.pivotThreshold().doubleValue())")
  @Mapping(target = "sortOrder", source = "sortOrder")
  MolecularProfileDTO toDto(MolecularProfile molecularProfile);

  List<MolecularProfileDTO> toDtos(List<MolecularProfile> molecularProfiles);

  /** The profile's study as master embeds it: study fields only, no sample or resource counts. */
  default CancerStudyDTO studyWithoutCounts(MolecularProfile molecularProfile) {
    if (molecularProfile.cancerStudy() == null) {
      return null;
    }
    CancerStudyDTO study = CancerStudyMapper.INSTANCE.toDto(molecularProfile.cancerStudy());
    study.setAllSampleCount(null);
    study.setSequencedSampleCount(null);
    study.setCnaSampleCount(null);
    study.setMrnaRnaSeqSampleCount(null);
    study.setMrnaRnaSeqV2SampleCount(null);
    study.setMrnaMicroarraySampleCount(null);
    study.setMiRnaSampleCount(null);
    study.setMethylationHm27SampleCount(null);
    study.setRppaSampleCount(null);
    study.setMassSpectrometrySampleCount(null);
    study.setCompleteSampleCount(null);
    study.setTreatmentCount(null);
    study.setStructuralVariantCount(null);
    study.setResourceCounts(null);
    return study;
  }
}
