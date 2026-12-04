package org.cbioportal.domain.genomic.alteration.repository;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.cbioportal.domain.common.CountMeta;
import org.cbioportal.domain.gene.GenePanelMapping;
import org.cbioportal.domain.genomic.alteration.AlterationCountByGene;
import org.cbioportal.domain.genomic.alteration.EnrichmentType;
import org.cbioportal.domain.genomic.alteration.EntityToPanel;
import org.cbioportal.domain.genomic.alteration.MutSigResult;
import org.cbioportal.domain.genomic.cna.CopyNumberCountByGene;
import org.cbioportal.domain.profile.MolecularProfile;
import org.cbioportal.domain.studyview.AlterationFilter;
import org.cbioportal.domain.studyview.StudyViewFilterContext;

public interface AlterationRepository {

  List<AlterationCountByGene> getMutatedGenes(StudyViewFilterContext studyViewFilterContext);

  List<AlterationCountByGene> getStructuralVariantGenes(
      StudyViewFilterContext studyViewFilterContext);

  List<CopyNumberCountByGene> getCnaGenes(StudyViewFilterContext studyViewFilterContext);

  Map<String, Integer> getTotalProfiledCounts(
      StudyViewFilterContext studyViewFilterContext,
      String alterationType,
      List<MolecularProfile> molecularProfiles);

  Map<String, Set<String>> getMatchingGenePanelIds(
      StudyViewFilterContext studyViewFilterContext, String alterationType);

  int getEntityProfileCountWithoutPanelData(
      StudyViewFilterContext studyViewFilterContext, String alterationType);

  /**
   * Consolidated single-query replacement for {@link #getTotalProfiledCounts}, {@link
   * #getMatchingGenePanelIds}, and {@link #getEntityProfileCountWithoutPanelData}. Returns {@code
   * null} when not implemented (e.g. mocks), allowing callers to fall back to the 3 individual
   * methods.
   */
  default ProfiledPanelSummary getProfiledPanelSummary(
      StudyViewFilterContext studyViewFilterContext,
      String alterationType,
      List<MolecularProfile> molecularProfiles) {
    return null;
  }

  record ProfiledPanelSummary(
      Map<String, Integer> nonWesProfiledCountsByGene,
      Map<String, Set<String>> nonWesPanelsByGene,
      Set<String> wesGenes,
      boolean hasWes,
      int wesEntityCount) {}

  List<EntityToPanel> getEntityToGenePanels(
      List<String> entityUniqueIds, List<String> profileIds, EnrichmentType enrichmentType);

  Map<String, List<GenePanelMapping>> getGenePanelsToGenes();

  List<AlterationCountByGene> getAlterationCountByGeneGivenSamplesAndMolecularProfiles(
      Collection<String> samples,
      Collection<String> molecularProfiles,
      AlterationFilter alterationFilter);

  List<AlterationCountByGene> getAlterationCountByGeneGivenPatientsAndMolecularProfiles(
      Collection<String> patients,
      Collection<String> molecularProfiles,
      AlterationFilter alterationFilter);

  List<MutSigResult> getSignificantlyMutatedGenes(
      String studyId, int pageSize, int pageNumber, String sortBy, String direction);

  CountMeta getMetaSignificantlyMutatedGenes(String studyId);
}
