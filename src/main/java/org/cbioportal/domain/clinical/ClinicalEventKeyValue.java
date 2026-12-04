package org.cbioportal.domain.clinical;

import java.io.Serializable;

/** One attribute (key and value) of a clinical event, or a key/value an event must have. */
public record ClinicalEventKeyValue(String key, String value) implements Serializable {}
