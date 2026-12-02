package org.cbioportal.domain.studyview;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/**
 * Produces a deterministic, order-independent SHA-256 hex digest of the sample-selecting fields of
 * a {@link StudyViewFilterContext}.
 *
 * <p>Order-independent collections (study IDs, sample IDs, filter lists, value sets) are
 * canonicalized by sorting before hashing so semantically equivalent filter requests share a single
 * materialized cohort. Non-cohort fields ({@code alterationFilter} and {@code materializedCohort})
 * are intentionally excluded.
 */
public final class StudyViewFilterHash {

  private static final HexFormat HEX = HexFormat.of();

  private StudyViewFilterHash() {}

  public static String hash(StudyViewFilterContext ctx) {
    Objects.requireNonNull(ctx, "ctx must not be null");
    CanonicalEncoder out = new CanonicalEncoder();

    out.field("version", "v1");
    out.sortedStrings("studyIds", ctx.effectiveStudyIds());
    out.sortedStrings("sampleIds", ctx.filteredSampleCompositeKeys());
    out.nestedSortedStrings("caseLists", ctx.caseLists());
    out.nestedSortedStrings("genomicProfiles", ctx.genomicProfiles());
    encodeCustomData(out, ctx);
    encodeGeneFilters(out, ctx.geneFilters());
    encodeStructuralVariantFilters(out, ctx.structuralVariantFilters());
    encodeMutationDataFilters(out, ctx.mutationDataFilters());
    encodeSampleTreatmentFilters(out, "sampleTx", ctx.sampleTreatmentFilters());
    encodeSampleTreatmentFilters(out, "sampleTxGroup", ctx.sampleTreatmentGroupFilters());
    encodeSampleTreatmentFilters(out, "sampleTxTarget", ctx.sampleTreatmentTargetFilters());
    encodePatientTreatmentFilters(out, "patientTx", ctx.patientTreatmentFilters());
    encodePatientTreatmentFilters(out, "patientTxGroup", ctx.patientTreatmentGroupFilters());
    encodePatientTreatmentFilters(out, "patientTxTarget", ctx.patientTreatmentTargetFilters());
    encodeGenomicDataFilters(out, ctx.genomicDataFilters());
    encodeCategorizedGenericAssay(out, ctx.categorizedGenericAssayDataCountFilter());
    encodeGenericAssaySelectionFilters(out, ctx.genericAssaySelectionFilters());
    encodeClinicalDataFilters(out, ctx);
    encodeClinicalEventFilters(out, ctx.clinicalEventFilters());

    return sha256Hex(out.toString());
  }

  public static String sha256Hex(String input) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      byte[] bytes = digest.digest(input.getBytes(StandardCharsets.UTF_8));
      return HEX.formatHex(bytes);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 MessageDigest not available", e);
    }
  }

  private static void encodeCustomData(CanonicalEncoder out, StudyViewFilterContext ctx) {
    if (ctx.customDataFilters() == null
        || ctx.customDataFilters().isEmpty()
        || ctx.customSampleIdentifiers() == null) {
      out.field("customData", "");
      return;
    }
    List<String> passedIds = new ArrayList<>();
    List<String> allIds = new ArrayList<>();
    for (CustomSampleIdentifier csi : ctx.customSampleIdentifiers()) {
      if (csi != null && csi.uniqueSampleId() != null) {
        allIds.add(csi.uniqueSampleId());
        if (!csi.isFilteredOut()) {
          passedIds.add(csi.uniqueSampleId());
        }
      }
    }
    List<String> filterFlags = new ArrayList<>(ctx.customDataFilters().size());
    for (ClinicalDataFilter cdf : ctx.customDataFilters()) {
      if (cdf == null) {
        continue;
      }
      boolean hasNA = cdf.values() != null && cdf.values().stream().anyMatch(DataFilterValue::isNA);
      filterFlags.add(hasNA ? "NA" : "NON_NA");
    }
    out.sortedStrings("customPassed", passedIds);
    out.sortedStrings("customAll", allIds);
    out.sortedStrings("customFlags", filterFlags);
  }

  private static void encodeGeneFilters(CanonicalEncoder out, List<GeneFilter> filters) {
    if (filters == null || filters.isEmpty()) {
      out.field("geneFilters", "");
      return;
    }
    List<String> encoded = new ArrayList<>(filters.size());
    for (GeneFilter gf : filters) {
      if (gf == null
          || gf.molecularProfileIds() == null
          || gf.molecularProfileIds().isEmpty()
          || gf.geneQueries() == null) {
        continue;
      }
      CanonicalEncoder item = new CanonicalEncoder();
      item.sortedStrings("profiles", gf.molecularProfileIds());
      List<String> andGroups = new ArrayList<>(gf.geneQueries().size());
      for (List<GeneFilterQuery> orList : gf.geneQueries()) {
        if (orList == null || orList.isEmpty()) {
          continue;
        }
        List<String> orEncoded = new ArrayList<>(orList.size());
        for (GeneFilterQuery q : orList) {
          if (q == null) {
            continue;
          }
          CanonicalEncoder qe = new CanonicalEncoder();
          qe.field("hugo", q.hugoGeneSymbol());
          qe.field("entrez", q.entrezGeneId() == null ? null : q.entrezGeneId().toString());
          List<String> alts =
              q.alterations() == null
                  ? List.of()
                  : q.alterations().stream().filter(Objects::nonNull).map(Enum::name).toList();
          qe.sortedStrings("alts", alts);
          qe.field("drv", Boolean.toString(q.includeDriver()));
          qe.field("vus", Boolean.toString(q.includeVUS()));
          qe.field("unkOnc", Boolean.toString(q.includeUnknownOncogenicity()));
          encodeSelectionCriteria(qe, "tiers", q.tiersSelect());
          qe.field("unkTier", Boolean.toString(q.includeUnknownTier()));
          qe.field("germ", Boolean.toString(q.includeGermline()));
          qe.field("som", Boolean.toString(q.includeSomatic()));
          qe.field("unkStat", Boolean.toString(q.includeUnknownStatus()));
          orEncoded.add(qe.toString());
        }
        if (!orEncoded.isEmpty()) {
          CanonicalEncoder groupEnc = new CanonicalEncoder();
          groupEnc.sortedStrings("or", orEncoded);
          andGroups.add(groupEnc.toString());
        }
      }
      item.sortedStrings("and", andGroups);
      encoded.add(item.toString());
    }
    out.sortedStrings("geneFilters", encoded);
  }

  private static void encodeStructuralVariantFilters(
      CanonicalEncoder out, List<StudyViewStructuralVariantFilter> filters) {
    if (filters == null || filters.isEmpty()) {
      out.field("svFilters", "");
      return;
    }
    List<String> encoded = new ArrayList<>(filters.size());
    for (StudyViewStructuralVariantFilter svf : filters) {
      if (svf == null) {
        continue;
      }
      CanonicalEncoder item = new CanonicalEncoder();
      item.sortedStrings("profiles", svf.molecularProfileIds());
      List<String> andGroups = new ArrayList<>();
      if (svf.structVarQueries() != null) {
        for (List<StructuralVariantFilterQuery> orList : svf.structVarQueries()) {
          if (orList == null || orList.isEmpty()) {
            continue;
          }
          List<String> orEncoded = new ArrayList<>(orList.size());
          for (StructuralVariantFilterQuery q : orList) {
            if (q == null) {
              continue;
            }
            CanonicalEncoder qe = new CanonicalEncoder();
            encodeSvGeneSubQuery(qe, "g1", q.gene1Query());
            encodeSvGeneSubQuery(qe, "g2", q.gene2Query());
            qe.field("drv", Boolean.toString(q.includeDriver()));
            qe.field("vus", Boolean.toString(q.includeVUS()));
            qe.field("unkOnc", Boolean.toString(q.includeUnknownOncogenicity()));
            encodeSelectionCriteria(qe, "tiers", q.tiersSelect());
            qe.field("unkTier", Boolean.toString(q.includeUnknownTier()));
            qe.field("germ", Boolean.toString(q.includeGermline()));
            qe.field("som", Boolean.toString(q.includeSomatic()));
            qe.field("unkStat", Boolean.toString(q.includeUnknownStatus()));
            orEncoded.add(qe.toString());
          }
          if (!orEncoded.isEmpty()) {
            CanonicalEncoder ge = new CanonicalEncoder();
            ge.sortedStrings("or", orEncoded);
            andGroups.add(ge.toString());
          }
        }
      }
      item.sortedStrings("and", andGroups);
      encoded.add(item.toString());
    }
    out.sortedStrings("svFilters", encoded);
  }

  private static void encodeSvGeneSubQuery(
      CanonicalEncoder out, String name, StructuralVariantGeneSubQuery gq) {
    if (gq == null) {
      out.field(name, null);
      return;
    }
    CanonicalEncoder ge = new CanonicalEncoder();
    ge.field("hugo", gq.hugoSymbol());
    ge.field("entrez", gq.entrezGeneId() == null ? null : gq.entrezGeneId().toString());
    ge.field("special", gq.specialValue() == null ? null : gq.specialValue().name());
    out.field(name, ge.toString());
  }

  private static void encodeSelectionCriteria(
      CanonicalEncoder out, String name, SelectionCriteria<String> sc) {
    if (sc == null) {
      out.field(name, null);
      return;
    }
    CanonicalEncoder se = new CanonicalEncoder();
    se.field("all", Boolean.toString(sc.hasAll()));
    se.field("inv", Boolean.toString(sc.inverse()));
    se.sortedStrings("vals", sc.values());
    out.field(name, se.toString());
  }

  private static void encodeMutationDataFilters(
      CanonicalEncoder out, List<MutationDataFilter> filters) {
    if (filters == null || filters.isEmpty()) {
      out.field("mutFilters", "");
      return;
    }
    List<String> encoded = new ArrayList<>(filters.size());
    for (MutationDataFilter mf : filters) {
      if (mf == null || mf.values() == null || mf.values().isEmpty()) {
        continue;
      }
      CanonicalEncoder item = new CanonicalEncoder();
      item.field("hugo", mf.hugoGeneSymbol());
      item.field("prof", mf.profileType());
      item.field("cat", mf.categorization() == null ? null : mf.categorization().name());
      List<String> groups = new ArrayList<>(mf.values().size());
      for (List<DataFilterValue> group : mf.values()) {
        if (group == null || group.isEmpty()) {
          continue;
        }
        groups.add(encodeDataFilterValues(group));
      }
      item.sortedStrings("vals", groups);
      encoded.add(item.toString());
    }
    out.sortedStrings("mutFilters", encoded);
  }

  private static void encodeSampleTreatmentFilters(
      CanonicalEncoder out, String name, AndedSampleTreatmentFilters filters) {
    if (filters == null || !filters.hasFilters()) {
      out.field(name, "");
      return;
    }
    List<String> andGroups = new ArrayList<>(filters.filters().size());
    for (OredSampleTreatmentFilters orGroup : filters.filters()) {
      if (orGroup == null || !orGroup.hasFilters()) {
        continue;
      }
      List<String> orItems = new ArrayList<>(orGroup.filters().size());
      for (SampleTreatmentFilter stf : orGroup.filters()) {
        if (stf == null) {
          continue;
        }
        CanonicalEncoder item = new CanonicalEncoder();
        item.field("tx", stf.treatment());
        item.field("time", stf.time() == null ? null : stf.time().name());
        orItems.add(item.toString());
      }
      if (!orItems.isEmpty()) {
        CanonicalEncoder ge = new CanonicalEncoder();
        ge.sortedStrings("or", orItems);
        andGroups.add(ge.toString());
      }
    }
    out.sortedStrings(name, andGroups);
  }

  private static void encodePatientTreatmentFilters(
      CanonicalEncoder out, String name, AndedPatientTreatmentFilters filters) {
    if (filters == null || !filters.hasFilters()) {
      out.field(name, "");
      return;
    }
    List<String> andGroups = new ArrayList<>(filters.filters().size());
    for (OredPatientTreatmentFilters orGroup : filters.filters()) {
      if (orGroup == null || !orGroup.hasFilters()) {
        continue;
      }
      List<String> orItems = new ArrayList<>(orGroup.filters().size());
      for (PatientTreatmentFilter ptf : orGroup.filters()) {
        if (ptf != null && ptf.treatment() != null) {
          orItems.add(ptf.treatment());
        }
      }
      if (!orItems.isEmpty()) {
        CanonicalEncoder ge = new CanonicalEncoder();
        ge.sortedStrings("or", orItems);
        andGroups.add(ge.toString());
      }
    }
    out.sortedStrings(name, andGroups);
  }

  private static void encodeGenomicDataFilters(
      CanonicalEncoder out, List<GenomicDataFilter> filters) {
    if (filters == null || filters.isEmpty()) {
      out.field("genomicData", "");
      return;
    }
    List<String> encoded = new ArrayList<>(filters.size());
    for (GenomicDataFilter gdf : filters) {
      if (gdf == null || !gdf.hasValues()) {
        continue;
      }
      CanonicalEncoder item = new CanonicalEncoder();
      item.field("prof", gdf.profileType());
      item.field("hugo", gdf.hugoGeneSymbol());
      item.field("vals", encodeDataFilterValues(gdf.values()));
      encoded.add(item.toString());
    }
    out.sortedStrings("genomicData", encoded);
  }

  private static void encodeCategorizedGenericAssay(
      CanonicalEncoder out, CategorizedGenericAssayDataCountFilter cat) {
    if (cat == null) {
      out.field("gaCat", "");
      return;
    }
    encodeGenericAssayFilterList(out, "gaSNum", cat.sampleNumericalGenericAssayDataFilters());
    encodeGenericAssayFilterList(out, "gaSCat", cat.sampleCategoricalGenericAssayDataFilters());
    encodeGenericAssayFilterList(out, "gaPNum", cat.patientNumericalGenericAssayDataFilters());
    encodeGenericAssayFilterList(out, "gaPCat", cat.patientCategoricalGenericAssayDataFilters());
  }

  private static void encodeGenericAssayFilterList(
      CanonicalEncoder out, String name, List<GenericAssayDataFilter> filters) {
    if (filters == null || filters.isEmpty()) {
      out.field(name, "");
      return;
    }
    List<String> encoded = new ArrayList<>(filters.size());
    for (GenericAssayDataFilter f : filters) {
      if (f == null || !f.hasValues()) {
        continue;
      }
      CanonicalEncoder item = new CanonicalEncoder();
      item.field("prof", f.profileType());
      item.field("id", f.stableId());
      item.field("vals", encodeDataFilterValues(f.values()));
      encoded.add(item.toString());
    }
    out.sortedStrings(name, encoded);
  }

  private static void encodeGenericAssaySelectionFilters(
      CanonicalEncoder out, List<GenericAssaySelectionFilter> filters) {
    if (filters == null || filters.isEmpty()) {
      out.field("gaSel", "");
      return;
    }
    List<String> encoded = new ArrayList<>(filters.size());
    for (GenericAssaySelectionFilter f : filters) {
      if (f == null || !f.hasValues()) {
        continue;
      }
      CanonicalEncoder item = new CanonicalEncoder();
      item.field("prof", f.profileType());
      item.field("patientLevel", Boolean.toString(f.patientLevel()));
      List<String> andGroups = new ArrayList<>(f.values().size());
      for (List<GenericAssaySelectionValue> group : f.values()) {
        if (group == null || group.isEmpty()) {
          continue;
        }
        List<String> orItems = new ArrayList<>(group.size());
        for (GenericAssaySelectionValue sv : group) {
          if (sv == null) {
            continue;
          }
          CanonicalEncoder sve = new CanonicalEncoder();
          sve.field("id", sv.stableId());
          sve.field("val", sv.value());
          orItems.add(sve.toString());
        }
        if (!orItems.isEmpty()) {
          CanonicalEncoder ge = new CanonicalEncoder();
          ge.sortedStrings("or", orItems);
          andGroups.add(ge.toString());
        }
      }
      item.sortedStrings("and", andGroups);
      encoded.add(item.toString());
    }
    out.sortedStrings("gaSel", encoded);
  }

  private static void encodeClinicalDataFilters(CanonicalEncoder out, StudyViewFilterContext ctx) {
    List<ClinicalDataFilter> filters = ctx.clinicalDataFilters();
    if (filters == null || filters.isEmpty()) {
      out.field("clinicalData", "");
      return;
    }
    List<String> encoded = new ArrayList<>(filters.size());
    for (ClinicalDataFilter cdf : filters) {
      if (cdf == null || !cdf.hasValues()) {
        continue;
      }
      CanonicalEncoder item = new CanonicalEncoder();
      item.field("attr", cdf.attributeId());
      item.field("cat", Boolean.toString(ctx.isCategoricalClinicalDataFilter(cdf)));
      item.field("vals", encodeDataFilterValues(cdf.values()));
      encoded.add(item.toString());
    }
    out.sortedStrings("clinicalData", encoded);
  }

  private static void encodeClinicalEventFilters(CanonicalEncoder out, List<DataFilter> filters) {
    if (filters == null || filters.isEmpty()) {
      out.field("clinicalEvents", "");
      return;
    }
    List<String> encoded = new ArrayList<>(filters.size());
    for (DataFilter df : filters) {
      if (df == null || !df.hasValues()) {
        continue;
      }
      encoded.add(encodeDataFilterValues(df.values()));
    }
    out.sortedStrings("clinicalEvents", encoded);
  }

  private static String encodeDataFilterValues(List<DataFilterValue> values) {
    List<String> items = new ArrayList<>(values.size());
    for (DataFilterValue v : values) {
      if (v == null) {
        continue;
      }
      CanonicalEncoder ve = new CanonicalEncoder();
      ve.field("s", normalizeDecimal(v.start()));
      ve.field("e", normalizeDecimal(v.end()));
      ve.field("v", v.value());
      items.add(ve.toString());
    }
    CanonicalEncoder out = new CanonicalEncoder();
    out.sortedStrings("dfv", items);
    return out.toString();
  }

  private static String normalizeDecimal(BigDecimal value) {
    if (value == null) {
      return null;
    }
    BigDecimal stripped =
        value.compareTo(BigDecimal.ZERO) == 0 ? BigDecimal.ZERO : value.stripTrailingZeros();
    return stripped.toPlainString();
  }

  /** Length-prefixed canonical encoder preventing any delimiter collisions. */
  private static final class CanonicalEncoder {
    private final StringBuilder sb = new StringBuilder();

    void field(String name, String value) {
      appendToken(name);
      sb.append('=');
      if (value == null) {
        sb.append("null;");
      } else {
        appendToken(value);
        sb.append(';');
      }
    }

    void sortedStrings(String name, Collection<String> values) {
      appendToken(name);
      sb.append("=[");
      if (values != null && !values.isEmpty()) {
        List<String> sorted = new ArrayList<>(values.size());
        for (String v : values) {
          if (v != null) {
            sorted.add(v);
          }
        }
        Collections.sort(sorted);
        String prev = null;
        for (String v : sorted) {
          if (!v.equals(prev)) {
            appendToken(v);
            sb.append(',');
            prev = v;
          }
        }
      }
      sb.append("];");
    }

    void nestedSortedStrings(String name, List<List<String>> groups) {
      if (groups == null || groups.isEmpty()) {
        field(name, "");
        return;
      }
      List<String> encodedGroups = new ArrayList<>(groups.size());
      for (List<String> group : groups) {
        if (group == null || group.isEmpty()) {
          continue;
        }
        CanonicalEncoder ge = new CanonicalEncoder();
        ge.sortedStrings("g", group);
        encodedGroups.add(ge.toString());
      }
      sortedStrings(name, encodedGroups);
    }

    private void appendToken(String token) {
      sb.append(token.length()).append(':').append(token);
    }

    @Override
    public String toString() {
      return sb.toString();
    }
  }
}
