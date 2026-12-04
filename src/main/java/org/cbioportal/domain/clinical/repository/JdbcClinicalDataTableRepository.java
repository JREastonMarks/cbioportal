package org.cbioportal.domain.clinical.repository;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.cbioportal.domain.studyview.StudyViewFilterContext;
import org.cbioportal.domain.studyview.StudyViewFilterSqlBuilder;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The clinical data table of the study view: one row per sample of the filtered cohort with its
 * sample and patient clinical data, searched, sorted and paged in ClickHouse. Ported from master's
 * ClinicalDataMapper (getVisibleSampleInternalIdsForClinicalTable and the two
 * get*ClinicalDataBySampleInternalIds queries).
 */
@Repository
public class JdbcClinicalDataTableRepository {

  /** One clinical value of a sample on the page; patient values are repeated for each sample. */
  public record TableValue(
      String sampleId, String patientId, String studyId, String attributeId, String value) {}

  /**
   * The values of the samples on the requested page, by sample internal id in page order (samples
   * without clinical data are left out, as in master), and the number of matching samples.
   */
  public record TablePage(Map<Integer, List<TableValue>> valuesBySample, long totalCount) {}

  private static final int INLINE_ID_LIMIT = 1000;

  private final JdbcClient jdbcClient;

  public JdbcClinicalDataTableRepository(JdbcClient jdbcClient) {
    this.jdbcClient = jdbcClient;
  }

  /**
   * @param sortBy sampleId, patientId, a clinical attribute id, or null for no order
   * @param pageSize 0 for all samples
   */
  public TablePage getPage(
      StudyViewFilterContext context,
      int pageSize,
      int pageNumber,
      String searchTerm,
      String sortBy,
      boolean descending) {
    if (context.effectiveStudyIds().isEmpty()) {
      return new TablePage(Map.of(), 0);
    }
    Map<String, Object> params = new LinkedHashMap<>();
    String cohort = StudyViewFilterSqlBuilder.buildSampleUniqueIdsSubquery(context, params);
    params.put("tbl_studyIds", context.effectiveStudyIds());
    StringBuilder where =
        new StringBuilder(" WHERE sd.cancer_study_identifier IN (:tbl_studyIds)")
            .append(" AND sd.sample_unique_id IN (")
            .append(cohort)
            .append(")");
    if (searchTerm != null && !searchTerm.isBlank()) {
      params.put("tbl_search", searchTerm);
      where.append(
          " AND (sd.internal_id IN (SELECT internal_id FROM clinical_sample"
              + " WHERE attr_value LIKE concat('%', :tbl_search, '%'))"
              + " OR sd.patient_internal_id IN (SELECT internal_id FROM clinical_patient"
              + " WHERE attr_value LIKE concat('%', :tbl_search, '%'))"
              + " OR sd.sample_stable_id LIKE concat('%', :tbl_search, '%')"
              + " OR sd.patient_stable_id LIKE concat('%', :tbl_search, '%'))");
    }

    long total =
        jdbcClient
            .sql("SELECT count() FROM sample_derived sd" + where)
            .params(params)
            .query(Long.class)
            .single();

    String direction = descending ? " DESC" : " ASC";
    String join = "";
    String order = "";
    if ("sampleId".equals(sortBy)) {
      order = " ORDER BY sd.sample_stable_id" + direction;
    } else if ("patientId".equals(sortBy)) {
      order = " ORDER BY sd.patient_stable_id" + direction;
    } else if (sortBy != null) {
      AttributeMeta meta = attributeMeta(context.effectiveStudyIds(), sortBy);
      if (meta != null) {
        params.put("tbl_sortAttr", sortBy);
        String value = meta.number() ? "toFloat64OrNull(attr_value)" : "attr_value";
        join =
            meta.patient()
                ? " LEFT JOIN (SELECT internal_id, "
                    + value
                    + " AS sort_value FROM clinical_patient WHERE attr_id = :tbl_sortAttr) sort_data"
                    + " ON sd.patient_internal_id = sort_data.internal_id"
                : " LEFT JOIN (SELECT internal_id, "
                    + value
                    + " AS sort_value FROM clinical_sample WHERE attr_id = :tbl_sortAttr) sort_data"
                    + " ON sd.internal_id = sort_data.internal_id";
        order = " ORDER BY sort_data.sort_value" + direction + " NULLS LAST";
      }
    }
    // Ties are broken by internal id so that a page is the same each time it is selected.
    order = order.isEmpty() ? " ORDER BY sd.internal_id" : order + ", sd.internal_id";
    String limit = "";
    if (pageSize > 0) {
      params.put("tbl_limit", pageSize);
      params.put("tbl_offset", (long) pageSize * Math.max(0, pageNumber));
      limit = " LIMIT :tbl_limit OFFSET :tbl_offset";
    }
    String pageSql = "SELECT sd.internal_id FROM sample_derived sd" + join + where + order + limit;
    List<Integer> pageIds = jdbcClient.sql(pageSql).params(params).query(Integer.class).list();
    if (pageIds.isEmpty()) {
      return new TablePage(Map.of(), total);
    }

    Map<Integer, List<TableValue>> valuesBySample = new LinkedHashMap<>();
    pageIds.forEach(id -> valuesBySample.put(id, new ArrayList<>()));
    // A large page is selected again by its own query rather than by an inline id list, which
    // would exceed ClickHouse's max_query_size.
    String ids;
    if (pageIds.size() > INLINE_ID_LIMIT) {
      ids = pageSql;
    } else {
      ids = ":tbl_ids";
      params.put("tbl_ids", pageIds);
    }
    String valuesSql =
        "SELECT sd.internal_id, sd.sample_stable_id, sd.patient_stable_id,"
            + " sd.cancer_study_identifier, cs.attr_id, cs.attr_value"
            + " FROM clinical_sample cs"
            + " INNER JOIN (SELECT * FROM sample_derived WHERE internal_id IN (IDS)) sd"
            + " ON cs.internal_id = sd.internal_id"
            + " WHERE cs.internal_id IN (IDS)"
            + " UNION ALL"
            + " SELECT sd.internal_id, sd.sample_stable_id, sd.patient_stable_id,"
            + " sd.cancer_study_identifier, cp.attr_id, cp.attr_value"
            + " FROM clinical_patient cp"
            + " INNER JOIN (SELECT * FROM sample_derived WHERE internal_id IN (IDS)) sd"
            + " ON cp.internal_id = sd.patient_internal_id"
            + " WHERE cp.internal_id IN"
            + " (SELECT patient_internal_id FROM sample_derived WHERE internal_id IN (IDS))";
    jdbcClient
        .sql(valuesSql.replace("IDS", ids))
        .params(params)
        .query(
            (rs, rowNum) -> {
              valuesBySample
                  .get(rs.getInt(1))
                  .add(
                      new TableValue(
                          rs.getString(2),
                          rs.getString(3),
                          rs.getString(4),
                          rs.getString(5),
                          rs.getString(6)));
              return null;
            })
        .list();
    valuesBySample.values().removeIf(List::isEmpty);
    return new TablePage(valuesBySample, total);
  }

  private record AttributeMeta(boolean number, boolean patient) {}

  /** The attribute's type in the first of the studies that has it, as master looks it up. */
  private AttributeMeta attributeMeta(List<String> studyIds, String attributeId) {
    for (String studyId : studyIds) {
      List<AttributeMeta> meta =
          jdbcClient
              .sql(
                  """
                  SELECT cam.datatype, cam.patient_attribute
                  FROM clinical_attribute_meta cam
                  INNER JOIN cancer_study cs ON cam.cancer_study_id = cs.cancer_study_id
                  WHERE cs.cancer_study_identifier = :studyId AND cam.attr_id = :attrId
                  LIMIT 1
                  """)
              .param("studyId", studyId)
              .param("attrId", attributeId)
              .query(
                  (rs, rowNum) ->
                      new AttributeMeta("NUMBER".equals(rs.getString(1)), rs.getBoolean(2)))
              .list();
      if (!meta.isEmpty()) {
        return meta.get(0);
      }
    }
    return null;
  }
}
