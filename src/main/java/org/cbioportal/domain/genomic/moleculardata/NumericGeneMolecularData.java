package org.cbioportal.domain.genomic.moleculardata;

import java.math.BigDecimal;
import org.cbioportal.domain.gene.Gene;

/** One numeric value of one gene in one sample of a molecular profile. */
public record NumericGeneMolecularData(
    String molecularProfileId,
    String sampleId,
    String patientId,
    String studyId,
    int entrezGeneId,
    Gene gene,
    BigDecimal value) {}
