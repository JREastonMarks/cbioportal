package org.cbioportal.domain.genomic.mutation;

import java.util.Map;

public enum MutationSortField {
  MOLECULAR_PROFILE_ID("molecularProfileId", "molecularProfileId"),
  SAMPLE_ID("sampleId", "sampleId"),
  PATIENT_ID("patientId", "patientId"),
  ENTREZ_GENE_ID("entrezGeneId", "entrezGeneId"),
  STUDY_ID("studyId", "studyId"),
  CHR("chr", "chr"),
  START_POSITION("startPosition", "startPosition"),
  END_POSITION("endPosition", "endPosition"),
  PROTEIN_CHANGE("proteinChange", "proteinChange"),
  MUTATION_TYPE("mutationType", "mutationType"),
  MUTATION_STATUS("mutationStatus", "mutationStatus"),
  VALIDATION_STATUS("validationStatus", "validationStatus");

  private static final Map<String, String> BY_API_NAME =
      Map.ofEntries(
          Map.entry("molecularProfileId", "molecularProfileId"),
          Map.entry("sampleId", "sampleId"),
          Map.entry("patientId", "patientId"),
          Map.entry("entrezGeneId", "entrezGeneId"),
          Map.entry("studyId", "studyId"),
          Map.entry("chr", "chr"),
          Map.entry("startPosition", "startPosition"),
          Map.entry("endPosition", "endPosition"),
          Map.entry("proteinChange", "proteinChange"),
          Map.entry("mutationType", "mutationType"),
          Map.entry("mutationStatus", "mutationStatus"),
          Map.entry("validationStatus", "validationStatus"));

  private final String apiName;
  private final String sqlColumn;

  MutationSortField(String apiName, String sqlColumn) {
    this.apiName = apiName;
    this.sqlColumn = sqlColumn;
  }

  public static String resolveSqlColumn(String sortBy) {
    return sortBy == null ? null : BY_API_NAME.get(sortBy);
  }
}
