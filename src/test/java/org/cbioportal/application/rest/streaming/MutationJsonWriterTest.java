package org.cbioportal.application.rest.streaming;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import org.cbioportal.application.rest.mapper.MutationMapper;
import org.cbioportal.domain.gene.Gene;
import org.cbioportal.domain.genomic.mutation.AlleleSpecificCopyNumber;
import org.cbioportal.domain.genomic.mutation.Mutation;
import org.junit.jupiter.api.Test;

class MutationJsonWriterTest {

  private final ObjectMapper objectMapper = new ObjectMapper();

  @Test
  void writesDetailedMutationIdenticallyToMutationDto() throws Exception {
    Mutation m =
        new Mutation(
            "lgg_ucsf_2014_mutations",
            "P01_Pri",
            "P01",
            3417,
            "lgg_ucsf_2014",
            "dW5pcXVlU2FtcGxl",
            "dW5pcXVlUGF0aWVudA==",
            "UCSF",
            "SOMATIC",
            "VALIDATED",
            12,
            45,
            0,
            60,
            "R132H",
            "2",
            209113112L,
            209113112L,
            "C",
            "T",
            "R132H",
            "Missense_Mutation",
            "GRCh37",
            "SNP",
            "NM_005896.2",
            132,
            132,
            "R132 missense",
            "{\"ns1\":\"val1\",\"num\":42,\"flag\":true,\"nested\":{\"a\":1.5}}",
            "Putative_Driver",
            "OncoKB",
            "T1",
            "Tier 1",
            new Gene(3417, "IDH1", "protein-coding"),
            new AlleleSpecificCopyNumber("2", "FACETS", 1.25, 1.0, "CLONAL", 1, 1, 2));

    assertMatchesDto(m);
  }

  @Test
  void writesEmptyAnnotationAndIdOnlyMutationIdenticallyToMutationDto() throws Exception {
    Mutation emptyNs =
        new Mutation(
            "lgg_ucsf_2014_mutations",
            "P01_Pri",
            "P01",
            7157,
            "lgg_ucsf_2014",
            "k1",
            "k2",
            null,
            null,
            null,
            0,
            0,
            0,
            0,
            null,
            "17",
            7577120L,
            7577120L,
            "C",
            "T",
            "R273H",
            "Missense_Mutation",
            "GRCh37",
            "SNP",
            null,
            273,
            273,
            null,
            "{}",
            null,
            null,
            null,
            null,
            null,
            null);
    assertMatchesDto(emptyNs);
    assertMatchesDto(
        Mutation.idOnly("lgg_ucsf_2014_mutations", "P01_Pri", "P01", 7157, "lgg_ucsf_2014"));
  }

  private void assertMatchesDto(Mutation m) throws Exception {
    String expectedJson = objectMapper.writeValueAsString(MutationMapper.INSTANCE.toMutationDTO(m));
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (JsonGenerator gen = objectMapper.getFactory().createGenerator(out)) {
      MutationJsonWriter.write(gen, m);
    }
    JsonNode expected = objectMapper.readTree(expectedJson);
    JsonNode actual = objectMapper.readTree(out.toByteArray());
    assertEquals(expected, actual);
  }
}
