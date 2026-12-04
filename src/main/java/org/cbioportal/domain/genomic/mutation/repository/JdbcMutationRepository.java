package org.cbioportal.domain.genomic.mutation.repository;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.cbioportal.domain.common.ProjectionType;
import org.cbioportal.domain.common.StringDeduplicator;
import org.cbioportal.domain.common.StudyTokenUtils;
import org.cbioportal.domain.gene.Gene;
import org.cbioportal.domain.genomic.mutation.AlleleSpecificCopyNumber;
import org.cbioportal.domain.genomic.mutation.Mutation;
import org.cbioportal.domain.genomic.mutation.MutationMeta;
import org.cbioportal.domain.genomic.mutation.MutationQueryOptions;
import org.cbioportal.domain.genomic.mutation.MutationSortField;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcMutationRepository implements MutationRepository {

  private static final RowMapper<Mutation> ID_ROW_MAPPER =
      (rs, rowNum) ->
          Mutation.idOnly(
              rs.getString(1), // 1: genetic_profile.stable_id
              rs.getString(2), // 2: sample.stable_id
              rs.getString(3), // 3: patient.stable_id
              rs.getInt(4), // 4: mutation.entrez_gene_id
              rs.getString(5) // 5: cancer_study.cancer_study_identifier
              );

  private static final RowMapper<Mutation> STREAMING_SUMMARY_ROW_MAPPER =
      (rs, rowNum) -> mapSummaryOrDetailedRow(rs, false, null);

  private static final RowMapper<Mutation> STREAMING_DETAILED_ROW_MAPPER =
      (rs, rowNum) -> mapSummaryOrDetailedRow(rs, true, null);

  private static final RowMapper<MutationMeta> META_ROW_MAPPER =
      (rs, rowNum) ->
          new MutationMeta(
              rs.getLong(1), // 1: COUNT(*)
              rs.getLong(2) // 2: COUNT(DISTINCT mutation.sample_id)
              );

  private static final String SELECT_ID_SQL =
      """
      SELECT
          molecularProfileId,
          sampleId,
          patientId,
          entrezGeneId,
          studyId
      FROM mutation_derived
      """;

  private static final String SELECT_SUMMARY_COLUMNS =
      """
      SELECT
          molecularProfileId,
          sampleId,
          patientId,
          entrezGeneId,
          studyId,
          center,
          mutationStatus,
          validationStatus,
          tumorAltCount,
          tumorRefCount,
          normalAltCount,
          normalRefCount,
          aminoAcidChange,
          chr,
          startPosition,
          endPosition,
          referenceAllele,
          tumorSeqAllele,
          proteinChange,
          mutationType,
          ncbiBuild,
          variantType,
          refseqMrnaId,
          proteinPosStart,
          proteinPosEnd,
          keyword,
          annotationJSON,
          driverFilter,
          driverFilterAnnotation,
          driverTiersFilter,
          driverTiersFilterAnnotation
      """;

  private static final String SELECT_SUMMARY_SQL =
      SELECT_SUMMARY_COLUMNS + " FROM mutation_derived";

  private static final String SELECT_DETAILED_SQL =
      SELECT_SUMMARY_COLUMNS
          + """
          ,
          `GENE.entrezGeneId`,
          `GENE.hugoGeneSymbol`,
          `GENE.type`,
          `alleleSpecificCopyNumber.ascnIntegerCopyNumber`,
          nullIf(`alleleSpecificCopyNumber.ascnMethod`, ''),
          `alleleSpecificCopyNumber.ccfExpectedCopiesUpper`,
          `alleleSpecificCopyNumber.ccfExpectedCopies`,
          `alleleSpecificCopyNumber.clonal`,
          `alleleSpecificCopyNumber.minorCopyNumber`,
          `alleleSpecificCopyNumber.expectedAltCopies`,
          `alleleSpecificCopyNumber.totalCopyNumber`
      FROM mutation_derived
      """;

  private final JdbcClient jdbcClient;

  public JdbcMutationRepository(JdbcClient jdbcClient) {
    this.jdbcClient = jdbcClient;
  }

  @Override
  public List<Mutation> getMutationsInMultipleMolecularProfiles(
      List<String> molecularProfileIds,
      List<String> sampleIds,
      List<Integer> entrezGeneIds,
      MutationQueryOptions options) {
    if (molecularProfileIds == null || molecularProfileIds.isEmpty()) {
      return List.of();
    }
    MutationQueryOptions opts =
        options != null ? options : MutationQueryOptions.defaults(ProjectionType.SUMMARY);
    ProjectionType proj = opts.projection() != null ? opts.projection() : ProjectionType.SUMMARY;

    Map<String, Object> params = new LinkedHashMap<>();
    String sql =
        buildMutationQuerySql(molecularProfileIds, sampleIds, entrezGeneIds, opts, proj, params);

    if (proj == ProjectionType.ID) {
      return jdbcClient.sql(sql).params(params).query(ID_ROW_MAPPER).list();
    }
    StringDeduplicator deduplicator = new StringDeduplicator(256);
    boolean detailed = proj == ProjectionType.DETAILED;
    return jdbcClient
        .sql(sql)
        .params(params)
        .query((rs, rowNum) -> mapSummaryOrDetailedRow(rs, detailed, deduplicator))
        .list();
  }

  @Override
  public Stream<Mutation> streamMutationsInMultipleMolecularProfiles(
      List<String> molecularProfileIds,
      List<String> sampleIds,
      List<Integer> entrezGeneIds,
      MutationQueryOptions options) {
    if (molecularProfileIds == null || molecularProfileIds.isEmpty()) {
      return Stream.empty();
    }
    MutationQueryOptions opts =
        options != null ? options : MutationQueryOptions.defaults(ProjectionType.SUMMARY);
    ProjectionType proj = opts.projection() != null ? opts.projection() : ProjectionType.SUMMARY;

    Map<String, Object> params = new LinkedHashMap<>();
    String sql =
        buildMutationQuerySql(molecularProfileIds, sampleIds, entrezGeneIds, opts, proj, params);

    RowMapper<Mutation> mapper =
        switch (proj) {
          case ID -> ID_ROW_MAPPER;
          case DETAILED -> STREAMING_DETAILED_ROW_MAPPER;
          case SUMMARY, META -> STREAMING_SUMMARY_ROW_MAPPER;
        };
    return jdbcClient.sql(sql).params(params).query(mapper).stream();
  }

  @Override
  public MutationMeta getMetaMutationsInMultipleMolecularProfiles(
      List<String> molecularProfileIds, List<String> sampleIds, List<Integer> entrezGeneIds) {
    if (molecularProfileIds == null || molecularProfileIds.isEmpty()) {
      return new MutationMeta(0L, 0L);
    }
    StringBuilder sql =
        new StringBuilder(
            """
            SELECT
                COUNT(*),
                COUNT(DISTINCT sampleInternalId)
            FROM mutation_derived
            """);

    Map<String, Object> params = new LinkedHashMap<>();
    appendWhereClause(sql, params, molecularProfileIds, sampleIds, entrezGeneIds, false);
    sql.append(" SETTINGS use_query_cache = 1");

    return jdbcClient.sql(sql.toString()).params(params).query(META_ROW_MAPPER).single();
  }

  @Override
  public Stream<Mutation> streamMutationsBySampleListId(
      String molecularProfileId,
      String sampleListId,
      List<Integer> entrezGeneIds,
      MutationQueryOptions options) {
    if (molecularProfileId == null
        || molecularProfileId.isBlank()
        || sampleListId == null
        || sampleListId.isBlank()) {
      return Stream.empty();
    }
    MutationQueryOptions opts =
        options != null ? options : MutationQueryOptions.defaults(ProjectionType.SUMMARY);
    ProjectionType proj = opts.projection() != null ? opts.projection() : ProjectionType.SUMMARY;

    String selectBase =
        switch (proj) {
          case ID -> SELECT_ID_SQL;
          case DETAILED -> SELECT_DETAILED_SQL;
          case SUMMARY, META -> SELECT_SUMMARY_SQL;
        };
    Map<String, Object> params = new LinkedHashMap<>();
    StringBuilder sql = new StringBuilder(selectBase);
    appendSampleListWhereClause(
        sql, params, molecularProfileId, sampleListId, entrezGeneIds, opts.snpOnly());

    String safeSortCol =
        proj != ProjectionType.ID ? MutationSortField.resolveSqlColumn(opts.sortBy()) : null;
    if (safeSortCol != null) {
      String safeDir = "DESC".equalsIgnoreCase(opts.direction()) ? "DESC" : "ASC";
      sql.append(" ORDER BY ").append(safeSortCol).append(' ').append(safeDir);
    } else {
      sql.append(" ORDER BY molecularProfileId ASC, sampleId ASC, entrezGeneId ASC");
    }

    if (opts.pageSize() > 0) {
      sql.append(" LIMIT :limit OFFSET :offset");
      params.put("limit", opts.pageSize());
      params.put("offset", opts.offset());
    }

    RowMapper<Mutation> mapper =
        switch (proj) {
          case ID -> ID_ROW_MAPPER;
          case DETAILED -> STREAMING_DETAILED_ROW_MAPPER;
          case SUMMARY, META -> STREAMING_SUMMARY_ROW_MAPPER;
        };
    return jdbcClient.sql(sql.toString()).params(params).query(mapper).stream();
  }

  @Override
  public MutationMeta getMetaMutationsBySampleListId(
      String molecularProfileId, String sampleListId, List<Integer> entrezGeneIds) {
    if (molecularProfileId == null
        || molecularProfileId.isBlank()
        || sampleListId == null
        || sampleListId.isBlank()) {
      return new MutationMeta(0L, 0L);
    }
    StringBuilder sql =
        new StringBuilder(
            """
            SELECT
                COUNT(*),
                COUNT(DISTINCT sampleInternalId)
            FROM mutation_derived
            """);
    Map<String, Object> params = new LinkedHashMap<>();
    appendSampleListWhereClause(
        sql, params, molecularProfileId, sampleListId, entrezGeneIds, false);
    sql.append(" SETTINGS use_query_cache = 1");
    return jdbcClient.sql(sql.toString()).params(params).query(META_ROW_MAPPER).single();
  }

  private static void appendSampleListWhereClause(
      StringBuilder sql,
      Map<String, Object> params,
      String molecularProfileId,
      String sampleListId,
      List<Integer> entrezGeneIds,
      boolean snpOnly) {
    sql.append(" WHERE molecularProfileId = :molecularProfileId");
    params.put("molecularProfileId", molecularProfileId);
    sql.append(
        " AND sampleInternalId IN ("
            + "SELECT sll.sample_id FROM sample_list sl "
            + "INNER JOIN sample_list_list sll ON sl.list_id = sll.list_id "
            + "WHERE sl.stable_id = :sampleListId)");
    params.put("sampleListId", sampleListId);
    if (entrezGeneIds != null && !entrezGeneIds.isEmpty()) {
      sql.append(" AND entrezGeneId IN (:entrezGeneIds)");
      params.put("entrezGeneIds", entrezGeneIds);
    }
    if (snpOnly) {
      sql.append(" AND variantType = 'SNP'");
    }
  }

  private static String buildMutationQuerySql(
      List<String> molecularProfileIds,
      List<String> sampleIds,
      List<Integer> entrezGeneIds,
      MutationQueryOptions opts,
      ProjectionType proj,
      Map<String, Object> params) {
    String selectBase =
        switch (proj) {
          case ID -> SELECT_ID_SQL;
          case DETAILED -> SELECT_DETAILED_SQL;
          case SUMMARY, META -> SELECT_SUMMARY_SQL;
        };
    StringBuilder sql = new StringBuilder(selectBase);
    appendWhereClause(sql, params, molecularProfileIds, sampleIds, entrezGeneIds, opts.snpOnly());

    String safeSortCol =
        proj != ProjectionType.ID ? MutationSortField.resolveSqlColumn(opts.sortBy()) : null;
    if (safeSortCol != null) {
      String safeDir = "DESC".equalsIgnoreCase(opts.direction()) ? "DESC" : "ASC";
      sql.append(" ORDER BY ").append(safeSortCol).append(' ').append(safeDir);
    } else {
      sql.append(" ORDER BY molecularProfileId ASC, sampleId ASC, entrezGeneId ASC");
    }

    if (opts.pageSize() > 0) {
      sql.append(" LIMIT :limit OFFSET :offset");
      params.put("limit", opts.pageSize());
      params.put("offset", opts.offset());
    }
    return sql.toString();
  }

  private static void appendWhereClause(
      StringBuilder sql,
      Map<String, Object> params,
      List<String> molecularProfileIds,
      List<String> sampleIds,
      List<Integer> entrezGeneIds,
      boolean snpOnly) {
    List<String> predicates = new ArrayList<>(4);
    Set<String> distinctProfiles = new LinkedHashSet<>(molecularProfileIds);

    if (sampleIds != null && !sampleIds.isEmpty()) {
      Set<String> distinctSamples = new LinkedHashSet<>(sampleIds);
      params.put("sampleIds", distinctSamples);
      if (distinctProfiles.size() == 1) {
        params.put("singleProfileId", distinctProfiles.iterator().next());
        predicates.add("molecularProfileId = :singleProfileId");
        predicates.add("sampleId IN (:sampleIds)");
      } else {
        params.put("molecularProfileIds", distinctProfiles);
        predicates.add("molecularProfileId IN (:molecularProfileIds)");
        predicates.add("sampleId IN (:sampleIds)");
      }
    } else {
      params.put("molecularProfileIds", distinctProfiles);
      predicates.add("molecularProfileId IN (:molecularProfileIds)");
    }

    if (entrezGeneIds != null && !entrezGeneIds.isEmpty()) {
      params.put("entrezGeneIds", entrezGeneIds);
      predicates.add("entrezGeneId IN (:entrezGeneIds)");
    }

    if (snpOnly) {
      predicates.add("referenceAllele IN ('A', 'T', 'C', 'G')");
      predicates.add("tumorSeqAllele IN ('A', 'T', 'C', 'G')");
    }

    sql.append(" WHERE ").append(String.join(" AND ", predicates));
  }

  private static Mutation mapSummaryOrDetailedRow(
      java.sql.ResultSet rs, boolean detailed, StringDeduplicator deduplicator)
      throws java.sql.SQLException {
    String rawProfileId = rs.getString(1); // 1: genetic_profile.stable_id
    String molecularProfileId =
        deduplicator != null ? deduplicator.intern(rawProfileId) : rawProfileId;
    String sampleId = rs.getString(2); // 2: sample.stable_id
    String patientId = rs.getString(3); // 3: patient.stable_id
    int entrezGeneId = rs.getInt(4); // 4: mutation.entrez_gene_id
    String rawStudyId = rs.getString(5); // 5: cancer_study.cancer_study_identifier
    String studyId = deduplicator != null ? deduplicator.intern(rawStudyId) : rawStudyId;

    String center = rs.getString(6); // 6: mutation.center
    String mutationStatus = rs.getString(7); // 7: mutation.mutation_status
    String validationStatus = rs.getString(8); // 8: mutation.validation_status
    Integer tumorAltCount = nullableInt(rs, 9); // 9: mutation.tumor_alt_count
    Integer tumorRefCount = nullableInt(rs, 10); // 10: mutation.tumor_ref_count
    Integer normalAltCount = nullableInt(rs, 11); // 11: mutation.normal_alt_count
    Integer normalRefCount = nullableInt(rs, 12); // 12: mutation.normal_ref_count
    String aminoAcidChange = rs.getString(13); // 13: mutation.amino_acid_change
    String rawChr = rs.getString(14); // 14: mutation_event.chr
    String chr = deduplicator != null ? deduplicator.intern(rawChr) : rawChr;
    Long startPosition = nullableLong(rs, 15); // 15: mutation_event.start_position
    Long endPosition = nullableLong(rs, 16); // 16: mutation_event.end_position
    String referenceAllele = rs.getString(17); // 17: mutation_event.reference_allele
    String tumorSeqAllele = rs.getString(18); // 18: mutation_event.tumor_seq_allele
    String proteinChange = rs.getString(19); // 19: mutation_event.protein_change
    String rawMutType = rs.getString(20); // 20: mutation_event.mutation_type
    String mutationType = deduplicator != null ? deduplicator.intern(rawMutType) : rawMutType;
    String rawNcbi = rs.getString(21); // 21: mutation_event.ncbi_build
    String ncbiBuild = deduplicator != null ? deduplicator.intern(rawNcbi) : rawNcbi;
    String rawVarType = rs.getString(22); // 22: mutation_event.variant_type
    String variantType = deduplicator != null ? deduplicator.intern(rawVarType) : rawVarType;
    String refseqMrnaId = rs.getString(23); // 23: mutation_event.refseq_mrna_id
    Integer proteinPosStart = nullableInt(rs, 24); // 24: mutation_event.protein_pos_start
    Integer proteinPosEnd = nullableInt(rs, 25); // 25: mutation_event.protein_pos_end
    String keyword = rs.getString(26); // 26: mutation_event.keyword
    String annotationJson = rs.getString(27); // 27: mutation.annotation_json
    String driverFilter = rs.getString(28); // 28: alteration_driver_annotation.driver_filter
    String driverFilterAnn =
        rs.getString(29); // 29: alteration_driver_annotation.driver_filter_annotation
    String driverTiersFilter =
        rs.getString(30); // 30: alteration_driver_annotation.driver_tiers_filter
    String driverTiersFilterAnn =
        rs.getString(31); // 31: alteration_driver_annotation.driver_tiers_filter_annotation

    Gene gene = null;
    AlleleSpecificCopyNumber ascn = null;
    if (detailed) {
      int geneEntrezId = rs.getInt(32); // 32: gene.entrez_gene_id
      String hugoSymbol = rs.getString(33); // 33: gene.hugo_gene_symbol
      String geneType = rs.getString(34); // 34: gene.type
      gene =
          new Gene(
              geneEntrezId,
              deduplicator != null ? deduplicator.intern(hugoSymbol) : hugoSymbol,
              deduplicator != null ? deduplicator.intern(geneType) : geneType);

      String ascnInt = rs.getString(35); // 35: ascn_integer_copy_number
      String ascnMethod = rs.getString(36); // 36: ascn_method
      double rawUpper = rs.getDouble(37); // 37: ccf_expected_copies_upper
      Double ccfUpper = rs.wasNull() ? null : rawUpper;
      double rawCcf = rs.getDouble(38); // 38: ccf_expected_copies
      Double ccfExpected = rs.wasNull() ? null : rawCcf;
      String clonal = rs.getString(39); // 39: clonal
      int rawMinor = rs.getInt(40); // 40: minor_copy_number
      Integer minorCn = rs.wasNull() ? null : rawMinor;
      int rawExpAlt = rs.getInt(41); // 41: expected_alt_copies
      Integer expAltCn = rs.wasNull() ? null : rawExpAlt;
      int rawTotal = rs.getInt(42); // 42: total_copy_number
      Integer totalCn = rs.wasNull() ? null : rawTotal;

      if (ascnInt != null
          || ascnMethod != null
          || ccfUpper != null
          || ccfExpected != null
          || clonal != null
          || minorCn != null
          || expAltCn != null
          || totalCn != null) {
        ascn =
            new AlleleSpecificCopyNumber(
                ascnInt, ascnMethod, ccfUpper, ccfExpected, clonal, minorCn, expAltCn, totalCn);
      }
    }

    return new Mutation(
        molecularProfileId,
        sampleId,
        patientId,
        entrezGeneId,
        studyId,
        StudyTokenUtils.calculateBase64(sampleId, studyId),
        StudyTokenUtils.calculateBase64(patientId, studyId),
        center,
        mutationStatus,
        validationStatus,
        tumorAltCount,
        tumorRefCount,
        normalAltCount,
        normalRefCount,
        aminoAcidChange,
        chr,
        startPosition,
        endPosition,
        referenceAllele,
        tumorSeqAllele,
        proteinChange,
        mutationType,
        ncbiBuild,
        variantType,
        refseqMrnaId,
        proteinPosStart,
        proteinPosEnd,
        keyword,
        annotationJson,
        driverFilter,
        driverFilterAnn,
        driverTiersFilter,
        driverTiersFilterAnn,
        gene,
        ascn);
  }

  private static Integer nullableInt(java.sql.ResultSet rs, int index)
      throws java.sql.SQLException {
    int v = rs.getInt(index);
    return rs.wasNull() ? null : v;
  }

  private static Long nullableLong(java.sql.ResultSet rs, int index) throws java.sql.SQLException {
    long v = rs.getLong(index);
    return rs.wasNull() ? null : v;
  }
}
