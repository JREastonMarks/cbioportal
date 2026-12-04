package org.cbioportal.domain.clinical;

/**
 * The span of a patient's matching clinical events: the first start date, and the last start or
 * stop date.
 */
public record TimelineEvent(String studyId, String patientId, int startDate, int stopDate) {}
