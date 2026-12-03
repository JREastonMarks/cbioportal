package org.cbioportal.application.rest.streaming;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.io.SerializedString;
import java.io.IOException;
import java.util.Map;
import org.cbioportal.application.rest.mapper.JsonAnnotationMapperUtil;
import org.cbioportal.domain.gene.Gene;
import org.cbioportal.domain.genomic.mutation.AlleleSpecificCopyNumber;
import org.cbioportal.domain.genomic.mutation.Mutation;

/**
 * Direct {@link JsonGenerator} writer for {@link Mutation}, producing JSON identical to {@link
 * org.cbioportal.application.rest.response.MutationDTO} without intermediate DTO allocation,
 * primitive autoboxing, or reflection-based Jackson serialization.
 */
public final class MutationJsonWriter {

  private static final SerializedString F_UNIQUE_SAMPLE_KEY =
      new SerializedString("uniqueSampleKey");
  private static final SerializedString F_UNIQUE_PATIENT_KEY =
      new SerializedString("uniquePatientKey");
  private static final SerializedString F_MOLECULAR_PROFILE_ID =
      new SerializedString("molecularProfileId");
  private static final SerializedString F_SAMPLE_ID = new SerializedString("sampleId");
  private static final SerializedString F_PATIENT_ID = new SerializedString("patientId");
  private static final SerializedString F_ENTREZ_GENE_ID = new SerializedString("entrezGeneId");
  private static final SerializedString F_GENE = new SerializedString("gene");
  private static final SerializedString F_STUDY_ID = new SerializedString("studyId");
  private static final SerializedString F_DRIVER_FILTER = new SerializedString("driverFilter");
  private static final SerializedString F_DRIVER_FILTER_ANNOTATION =
      new SerializedString("driverFilterAnnotation");
  private static final SerializedString F_DRIVER_TIERS_FILTER =
      new SerializedString("driverTiersFilter");
  private static final SerializedString F_DRIVER_TIERS_FILTER_ANNOTATION =
      new SerializedString("driverTiersFilterAnnotation");
  private static final SerializedString F_CENTER = new SerializedString("center");
  private static final SerializedString F_MUTATION_STATUS = new SerializedString("mutationStatus");
  private static final SerializedString F_VALIDATION_STATUS =
      new SerializedString("validationStatus");
  private static final SerializedString F_TUMOR_ALT_COUNT = new SerializedString("tumorAltCount");
  private static final SerializedString F_TUMOR_REF_COUNT = new SerializedString("tumorRefCount");
  private static final SerializedString F_NORMAL_ALT_COUNT = new SerializedString("normalAltCount");
  private static final SerializedString F_NORMAL_REF_COUNT = new SerializedString("normalRefCount");
  private static final SerializedString F_AMINO_ACID_CHANGE =
      new SerializedString("aminoAcidChange");
  private static final SerializedString F_CHR = new SerializedString("chr");
  private static final SerializedString F_START_POSITION = new SerializedString("startPosition");
  private static final SerializedString F_END_POSITION = new SerializedString("endPosition");
  private static final SerializedString F_REFERENCE_ALLELE =
      new SerializedString("referenceAllele");
  private static final SerializedString F_VARIANT_ALLELE = new SerializedString("variantAllele");
  private static final SerializedString F_PROTEIN_CHANGE = new SerializedString("proteinChange");
  private static final SerializedString F_MUTATION_TYPE = new SerializedString("mutationType");
  private static final SerializedString F_NCBI_BUILD = new SerializedString("ncbiBuild");
  private static final SerializedString F_VARIANT_TYPE = new SerializedString("variantType");
  private static final SerializedString F_REFSEQ_MRNA_ID = new SerializedString("refseqMrnaId");
  private static final SerializedString F_PROTEIN_POS_START =
      new SerializedString("proteinPosStart");
  private static final SerializedString F_PROTEIN_POS_END = new SerializedString("proteinPosEnd");
  private static final SerializedString F_KEYWORD = new SerializedString("keyword");
  private static final SerializedString F_ASCN = new SerializedString("alleleSpecificCopyNumber");
  private static final SerializedString F_NAMESPACE_COLUMNS =
      new SerializedString("namespaceColumns");

  // GeneDTO fields
  private static final SerializedString F_HUGO_GENE_SYMBOL = new SerializedString("hugoGeneSymbol");
  private static final SerializedString F_TYPE = new SerializedString("type");
  private static final SerializedString F_GENETIC_ENTITY_ID =
      new SerializedString("geneticEntityId");

  // AlleleSpecificCopyNumberDTO fields
  private static final SerializedString F_ASCN_INT_CN =
      new SerializedString("ascnIntegerCopyNumber");
  private static final SerializedString F_ASCN_METHOD = new SerializedString("ascnMethod");
  private static final SerializedString F_CCF_UPPER =
      new SerializedString("ccfExpectedCopiesUpper");
  private static final SerializedString F_CCF = new SerializedString("ccfExpectedCopies");
  private static final SerializedString F_CLONAL = new SerializedString("clonal");
  private static final SerializedString F_MINOR_CN = new SerializedString("minorCopyNumber");
  private static final SerializedString F_EXPECTED_ALT = new SerializedString("expectedAltCopies");
  private static final SerializedString F_TOTAL_CN = new SerializedString("totalCopyNumber");

  private MutationJsonWriter() {}

  public static void write(JsonGenerator gen, Mutation m) throws IOException {
    gen.writeStartObject();
    writeIfNotNull(gen, F_UNIQUE_SAMPLE_KEY, m.uniqueSampleKey());
    writeIfNotNull(gen, F_UNIQUE_PATIENT_KEY, m.uniquePatientKey());
    writeIfNotNull(gen, F_MOLECULAR_PROFILE_ID, m.molecularProfileId());
    writeIfNotNull(gen, F_SAMPLE_ID, m.sampleId());
    writeIfNotNull(gen, F_PATIENT_ID, m.patientId());
    gen.writeFieldName(F_ENTREZ_GENE_ID);
    gen.writeNumber(m.entrezGeneId());

    Gene g = m.gene();
    if (g != null) {
      gen.writeFieldName(F_GENE);
      gen.writeStartObject();
      gen.writeFieldName(F_ENTREZ_GENE_ID);
      gen.writeNumber(g.entrezGeneId());
      writeIfNotNull(gen, F_HUGO_GENE_SYMBOL, g.hugoGeneSymbol());
      writeIfNotNull(gen, F_TYPE, g.type());
      gen.writeEndObject();
    }

    writeIfNotNull(gen, F_STUDY_ID, m.studyId());
    writeIfNotNull(gen, F_DRIVER_FILTER, m.driverFilter());
    writeIfNotNull(gen, F_DRIVER_FILTER_ANNOTATION, m.driverFilterAnnotation());
    writeIfNotNull(gen, F_DRIVER_TIERS_FILTER, m.driverTiersFilter());
    writeIfNotNull(gen, F_DRIVER_TIERS_FILTER_ANNOTATION, m.driverTiersFilterAnnotation());
    writeIfNotNull(gen, F_CENTER, m.center());
    writeIfNotNull(gen, F_MUTATION_STATUS, m.mutationStatus());
    writeIfNotNull(gen, F_VALIDATION_STATUS, m.validationStatus());

    writeIntIfNotNull(gen, F_TUMOR_ALT_COUNT, m.tumorAltCount());
    writeIntIfNotNull(gen, F_TUMOR_REF_COUNT, m.tumorRefCount());
    writeIntIfNotNull(gen, F_NORMAL_ALT_COUNT, m.normalAltCount());
    writeIntIfNotNull(gen, F_NORMAL_REF_COUNT, m.normalRefCount());

    writeIfNotNull(gen, F_AMINO_ACID_CHANGE, m.aminoAcidChange());
    writeIfNotNull(gen, F_CHR, m.chr());
    writeLongIfNotNull(gen, F_START_POSITION, m.startPosition());
    writeLongIfNotNull(gen, F_END_POSITION, m.endPosition());

    writeIfNotNull(gen, F_REFERENCE_ALLELE, m.referenceAllele());
    writeIfNotNull(gen, F_VARIANT_ALLELE, m.tumorSeqAllele());
    writeIfNotNull(gen, F_PROTEIN_CHANGE, m.proteinChange());
    writeIfNotNull(gen, F_MUTATION_TYPE, m.mutationType());
    writeIfNotNull(gen, F_NCBI_BUILD, m.ncbiBuild());
    writeIfNotNull(gen, F_VARIANT_TYPE, m.variantType());
    writeIfNotNull(gen, F_REFSEQ_MRNA_ID, m.refseqMrnaId());

    writeIntIfNotNull(gen, F_PROTEIN_POS_START, m.proteinPosStart());
    writeIntIfNotNull(gen, F_PROTEIN_POS_END, m.proteinPosEnd());

    writeIfNotNull(gen, F_KEYWORD, m.keyword());

    AlleleSpecificCopyNumber ascn = m.alleleSpecificCopyNumber();
    if (ascn != null) {
      gen.writeFieldName(F_ASCN);
      gen.writeStartObject();
      writeIntIfNotNull(gen, F_ASCN_INT_CN, parseIntegerOrNull(ascn.ascnIntegerCopyNumber()));
      writeIfNotNull(gen, F_ASCN_METHOD, ascn.ascnMethod());
      writeFloatIfNotNull(
          gen,
          F_CCF_UPPER,
          ascn.ccfExpectedCopiesUpper() == null
              ? null
              : ascn.ccfExpectedCopiesUpper().floatValue());
      writeFloatIfNotNull(
          gen,
          F_CCF,
          ascn.ccfExpectedCopies() == null ? null : ascn.ccfExpectedCopies().floatValue());
      writeIfNotNull(gen, F_CLONAL, ascn.clonal());
      writeIntIfNotNull(gen, F_MINOR_CN, ascn.minorCopyNumber());
      writeIntIfNotNull(gen, F_EXPECTED_ALT, ascn.expectedAltCopies());
      writeIntIfNotNull(gen, F_TOTAL_CN, ascn.totalCopyNumber());
      gen.writeEndObject();
    }

    String annotationJson = m.annotationJson();
    if (annotationJson != null && !annotationJson.isBlank()) {
      if (annotationJson.length() == 2
          && annotationJson.charAt(0) == '{'
          && annotationJson.charAt(1) == '}') {
        gen.writeFieldName(F_NAMESPACE_COLUMNS);
        gen.writeStartObject();
        gen.writeEndObject();
      } else {
        Map<String, Object> ns = JsonAnnotationMapperUtil.parseFlatJsonObject(annotationJson);
        if (ns != null) {
          gen.writeFieldName(F_NAMESPACE_COLUMNS);
          writeMap(gen, ns);
        }
      }
    }

    gen.writeEndObject();
  }

  private static void writeIfNotNull(JsonGenerator gen, SerializedString field, String value)
      throws IOException {
    if (value != null) {
      gen.writeFieldName(field);
      gen.writeString(value);
    }
  }

  private static void writeIntIfNotNull(JsonGenerator gen, SerializedString field, Integer value)
      throws IOException {
    if (value != null) {
      gen.writeFieldName(field);
      gen.writeNumber(value);
    }
  }

  private static void writeLongIfNotNull(JsonGenerator gen, SerializedString field, Long value)
      throws IOException {
    if (value != null) {
      gen.writeFieldName(field);
      gen.writeNumber(value);
    }
  }

  private static void writeFloatIfNotNull(JsonGenerator gen, SerializedString field, Float value)
      throws IOException {
    if (value != null) {
      gen.writeFieldName(field);
      gen.writeNumber(value);
    }
  }

  private static Integer parseIntegerOrNull(String raw) {
    if (raw == null || raw.isBlank()) {
      return null;
    }
    try {
      return Integer.parseInt(raw.trim());
    } catch (NumberFormatException e) {
      return null;
    }
  }

  @SuppressWarnings("unchecked")
  private static void writeMap(JsonGenerator gen, Map<String, Object> map) throws IOException {
    gen.writeStartObject();
    for (Map.Entry<String, Object> entry : map.entrySet()) {
      gen.writeFieldName(entry.getKey());
      Object v = entry.getValue();
      if (v == null) {
        gen.writeNull();
      } else if (v instanceof String s) {
        gen.writeString(s);
      } else if (v instanceof Integer i) {
        gen.writeNumber(i);
      } else if (v instanceof Long l) {
        gen.writeNumber(l);
      } else if (v instanceof Double d) {
        gen.writeNumber(d);
      } else if (v instanceof Boolean b) {
        gen.writeBoolean(b);
      } else if (v instanceof Map<?, ?> nested) {
        writeMap(gen, (Map<String, Object>) nested);
      } else {
        gen.writeString(v.toString());
      }
    }
    gen.writeEndObject();
  }
}
