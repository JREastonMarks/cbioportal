package org.cbioportal.application.rest.response;

public record MolecularProfileDTO(
    String molecularProfileId,
    String studyId,
    String molecularAlterationType,
    String genericAssayType,
    String datatype,
    String name,
    String description,
    Boolean showProfileInAnalysisTab,
    Boolean patientLevel,
    Double pivotThreshold,
    String sortOrder,
    CancerStudyDTO study) {}
