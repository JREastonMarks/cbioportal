package org.cbioportal.domain.genomic.moleculardata.repository;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.cbioportal.domain.cohort.SampleIdentifier;
import org.cbioportal.domain.gene.Gene;
import org.cbioportal.domain.studyview.MaterializedCohort;
import org.cbioportal.infrastructure.cohortcache.ClickHouseCohortCacheService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Reads gene-level molecular data (copy number, expression, methylation, ...) from the
 * genetic_alteration table, where each row holds one gene's values for all samples of a profile as
 * a comma-separated list, in the sample order of genetic_profile_samples.
 */
@Repository
public class JdbcMolecularDataRepository {

  /** A molecular profile with the internal sample ids its value lists are ordered by. */
  public record ProfileSamples(
      int geneticProfileId,
      String molecularProfileId,
      String studyId,
      String alterationType,
      Map<Integer, Integer> indexBySampleInternalId) {}

  /** One gene's values in one profile, one per sample of the profile. */
  public record GeneValues(int geneticProfileId, int entrezGeneId, Gene gene, String[] values) {}

  /** A sample with the ids the response needs. */
  public record ProfileSample(int internalId, String sampleId, String patientId, String studyId) {}

  private static final int LARGE_ID_LIST_THRESHOLD = 1000;

  /**
   * Master's value truncation: numbers are rounded to 4 decimals, numbers below 0.0001 to 4
   * significant digits in scientific notation, and anything that is not a number is kept as is.
   */
  private static final String TRUNCATED_VALUES =
      """
      arrayStringConcat(
          arrayMap(
              x -> multiIf(
                  isNull(accurateCastOrNull(x, 'Float64')), x,
                  toFloat64OrZero(x) = 0, '0',
                  abs(toFloat64OrZero(x)) < 0.0001,
                  concat(
                      toString(round(toFloat64OrZero(x) / pow(10, floor(log10(abs(toFloat64OrZero(x))))), 3)),
                      'e',
                      toString(floor(log10(abs(toFloat64OrZero(x)))))),
                  toString(round(toFloat64OrZero(x), 4))),
              splitByChar(',', ga.`values`)),
          ',')
      """;

  private final JdbcClient jdbcClient;
  private final ClickHouseCohortCacheService cohortCacheService;

  @Autowired
  public JdbcMolecularDataRepository(
      JdbcClient jdbcClient, Optional<ClickHouseCohortCacheService> cohortCacheService) {
    this.jdbcClient = jdbcClient;
    this.cohortCacheService = cohortCacheService.orElse(null);
  }

  /** The profiles that exist among the given stable ids, keyed by stable id. */
  public Map<String, ProfileSamples> getProfileSamples(Collection<String> molecularProfileIds) {
    Map<String, ProfileSamples> result = new LinkedHashMap<>();
    if (molecularProfileIds.isEmpty()) {
      return result;
    }
    jdbcClient
        .sql(
            """
            SELECT gp.genetic_profile_id, gp.stable_id, cs.cancer_study_identifier,
                   gp.genetic_alteration_type, gps.ordered_sample_list
            FROM genetic_profile gp
            INNER JOIN cancer_study cs ON gp.cancer_study_id = cs.cancer_study_id
            LEFT JOIN genetic_profile_samples gps ON gps.genetic_profile_id = gp.genetic_profile_id
            WHERE gp.stable_id IN (:profileIds)
            """)
        .param("profileIds", molecularProfileIds)
        .query(
            (rs, rowNum) -> {
              String list = rs.getString(5);
              Map<Integer, Integer> index = new LinkedHashMap<>();
              if (list != null && !list.isEmpty()) {
                String[] ids = list.split(",");
                for (int i = 0; i < ids.length; i++) {
                  index.put(Integer.parseInt(ids[i].trim()), i);
                }
              }
              result.put(
                  rs.getString(2),
                  new ProfileSamples(
                      rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4), index));
              return null;
            })
        .list();
    return result;
  }

  /** The values of the given genes (all genes when null) in the given profiles. */
  public List<GeneValues> getGeneValues(
      Collection<Integer> geneticProfileIds, Collection<Integer> entrezGeneIds, boolean detailed) {
    if (geneticProfileIds.isEmpty() || (entrezGeneIds != null && entrezGeneIds.isEmpty())) {
      return List.of();
    }
    StringBuilder sql =
        new StringBuilder("SELECT ga.genetic_profile_id, g.entrez_gene_id, g.hugo_gene_symbol, ")
            .append("g.type, ")
            .append(TRUNCATED_VALUES)
            .append(
                " FROM genetic_alteration ga"
                    + " INNER JOIN gene g ON ga.genetic_entity_id = g.genetic_entity_id"
                    + " WHERE ga.genetic_profile_id IN (:profileIds)");
    Map<String, Object> params = new LinkedHashMap<>();
    params.put("profileIds", geneticProfileIds);
    if (entrezGeneIds != null) {
      sql.append(" AND g.entrez_gene_id IN (:entrezGeneIds)");
      params.put("entrezGeneIds", entrezGeneIds);
    }
    return jdbcClient
        .sql(sql.toString())
        .params(params)
        .query(
            (rs, rowNum) ->
                new GeneValues(
                    rs.getInt(1),
                    rs.getInt(2),
                    detailed ? new Gene(rs.getInt(2), rs.getString(3), rs.getString(4)) : null,
                    rs.getString(5).split(",")))
        .list();
  }

  /** The samples of the given studies whose stable id is in the sample list. */
  public List<ProfileSample> getSamplesInSampleList(
      String sampleListId, Collection<String> studyIds) {
    return jdbcClient
        .sql(
            """
            SELECT sd.internal_id, sd.sample_stable_id, sd.patient_stable_id,
                   sd.cancer_study_identifier
            FROM sample_derived sd
            WHERE sd.cancer_study_identifier IN (:studyIds)
              AND sd.sample_stable_id IN (
                  SELECT s.stable_id
                  FROM sample_list_list sll
                  INNER JOIN sample_list sl ON sll.list_id = sl.list_id
                  INNER JOIN sample s ON sll.sample_id = s.internal_id
                  WHERE sl.stable_id = :sampleListId)
            ORDER BY sd.internal_id
            """)
        .param("studyIds", studyIds)
        .param("sampleListId", sampleListId)
        .query(SAMPLE_ROW_MAPPER)
        .list();
  }

  /** All samples of the given studies. */
  public List<ProfileSample> getSamplesInStudies(Collection<String> studyIds) {
    return jdbcClient
        .sql(
            """
            SELECT sd.internal_id, sd.sample_stable_id, sd.patient_stable_id,
                   sd.cancer_study_identifier
            FROM sample_derived sd
            WHERE sd.cancer_study_identifier IN (:studyIds)
            ORDER BY sd.internal_id
            """)
        .param("studyIds", studyIds)
        .query(SAMPLE_ROW_MAPPER)
        .list();
  }

  /** The samples with the given study and sample id pairs. */
  public List<ProfileSample> getSamples(Collection<SampleIdentifier> sampleIdentifiers) {
    List<String> keys =
        sampleIdentifiers.stream()
            .map(SampleIdentifier::toCompositeClickHouseKey)
            .distinct()
            .toList();
    if (keys.isEmpty()) {
      return List.of();
    }
    Map<String, Object> params = new LinkedHashMap<>();
    String keyClause = "sd.sample_unique_id IN (:keys)";
    Optional<MaterializedCohort> cohort =
        cohortCacheService != null && keys.size() >= LARGE_ID_LIST_THRESHOLD
            ? cohortCacheService.materializeExplicitIds(keys)
            : Optional.empty();
    if (cohort.isPresent()) {
      keyClause =
          "sd.sample_unique_id IN (SELECT sample_unique_id FROM "
              + cohort.get().tableName()
              + " WHERE cohort_key = :cohortKey)";
      params.put("cohortKey", cohort.get().cohortKey());
    } else {
      params.put("keys", keys);
    }
    params.put(
        "studyIds", sampleIdentifiers.stream().map(SampleIdentifier::studyId).distinct().toList());
    return jdbcClient
        .sql(
            "SELECT sd.internal_id, sd.sample_stable_id, sd.patient_stable_id,"
                + " sd.cancer_study_identifier FROM sample_derived sd"
                + " WHERE sd.cancer_study_identifier IN (:studyIds) AND "
                + keyClause
                + " ORDER BY sd.internal_id")
        .params(params)
        .query(SAMPLE_ROW_MAPPER)
        .list();
  }

  private static final RowMapper<ProfileSample> SAMPLE_ROW_MAPPER =
      (rs, rowNum) ->
          new ProfileSample(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4));
}
