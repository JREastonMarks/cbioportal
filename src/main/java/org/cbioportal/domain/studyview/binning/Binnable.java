package org.cbioportal.domain.studyview.binning;

/** Data that can be binned, clinical or custom */
public interface Binnable {
  String getAttrId();

  String getAttrValue();

  String getSampleId();

  String getPatientId();

  String getStudyId();

  Boolean isPatientAttribute();
}
