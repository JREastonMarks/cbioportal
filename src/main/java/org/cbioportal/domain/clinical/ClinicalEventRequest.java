package org.cbioportal.domain.clinical;

import java.io.Serializable;
import java.util.List;

/**
 * Selects clinical events by type and, optionally, by attributes: an event matches when it has the
 * type and (if attributes are given) one of the attributes.
 */
public record ClinicalEventRequest(String eventType, List<ClinicalEventKeyValue> attributes)
    implements Serializable {}
