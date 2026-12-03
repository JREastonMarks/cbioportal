package org.cbioportal.domain.profile;

import java.io.Serializable;
import org.cbioportal.domain.study.CancerStudyMetadata;

public record MolecularProfile(
    int internalId,
    String molecularProfileId,
    int cancerStudyId,
    String studyId,
    AlterationType molecularAlterationType,
    ProfileDatatype datatype,
    String name,
    String description,
    Boolean showProfileInAnalysisTab,
    Double pivotThreshold,
    String sortOrder,
    String genericAssayType,
    Boolean patientLevel,
    CancerStudyMetadata cancerStudy)
    implements Serializable {

  public static MolecularProfile idOnly(
      int internalId, String molecularProfileId, int cancerStudyId, String studyId) {
    return new MolecularProfile(
        internalId,
        molecularProfileId,
        cancerStudyId,
        studyId,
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
