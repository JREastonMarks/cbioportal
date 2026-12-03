package org.cbioportal.domain.clinical;

import java.util.List;

/** An event type with the distinct attributes its events have, all in lower case. */
public record ClinicalEventMeta(String eventType, List<ClinicalEventKeyValue> attributes) {}
