package org.cbioportal.domain.genomic.count;

import java.io.Serializable;
import java.util.List;

public record GenomicDataCount(
    String value, String label, int count, Integer uniqueCount, List<String> sampleIds)
    implements Serializable {

  public static GenomicDataCount simple(String value, String label, int count) {
    return new GenomicDataCount(value, label, count, null, null);
  }
}
