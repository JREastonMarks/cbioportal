package org.cbioportal.domain.genomic.alteration.usecase;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.cbioportal.domain.assay.usecase.GetFilteredMolecularProfilesByAlterationType;
import org.cbioportal.domain.genomic.alteration.repository.AlterationRepository;
import org.cbioportal.domain.profile.AlterationType;
import org.cbioportal.domain.profile.MolecularProfile;
import org.cbioportal.domain.studyview.StudyViewFilterContext;

abstract class AbstractAlterationCountByGeneUseCase {

  protected final AlterationRepository alterationRepository;
  private final GetFilteredMolecularProfilesByAlterationType
      getFilteredMolecularProfilesByAlterationType;

  AbstractAlterationCountByGeneUseCase(
      AlterationRepository alterationRepository,
      GetFilteredMolecularProfilesByAlterationType getFilteredMolecularProfilesByAlterationType) {
    this.alterationRepository = alterationRepository;
    this.getFilteredMolecularProfilesByAlterationType =
        getFilteredMolecularProfilesByAlterationType;
  }

  protected record ProfiledMetadata(
      Map<String, Integer> profiledCountsByGene,
      Map<String, Set<String>> matchingPanelIdsByGene,
      Set<String> wesGenes,
      boolean hasWes,
      int wesEntityCount) {

    private static final Set<String> WES_ONLY = Set.of("WES");

    public int totalProfiledForGene(String hugoGeneSymbol) {
      return profiledCountsByGene.getOrDefault(hugoGeneSymbol, 0) + wesEntityCount;
    }

    public Set<String> panelsForGene(String hugoGeneSymbol) {
      Set<String> nonWes = matchingPanelIdsByGene.get(hugoGeneSymbol);
      boolean inWes = hasWes && wesGenes.contains(hugoGeneSymbol);
      if (nonWes == null || nonWes.isEmpty()) {
        return inWes ? WES_ONLY : Set.of();
      }
      if (!inWes || nonWes.contains("WES")) {
        return nonWes;
      }
      Set<String> merged = new java.util.LinkedHashSet<>(nonWes.size() + 1);
      merged.addAll(nonWes);
      merged.add("WES");
      return merged;
    }
  }

  protected ProfiledMetadata loadProfiledMetadata(
      StudyViewFilterContext studyViewFilterContext, AlterationType alterationType) {
    List<MolecularProfile> firstPerStudy =
        getFirstMolecularProfileGroupedByStudy(studyViewFilterContext, alterationType);
    String altTypeStr = alterationType.name();

    AlterationRepository.ProfiledPanelSummary consolidated =
        alterationRepository.getProfiledPanelSummary(
            studyViewFilterContext, altTypeStr, firstPerStudy);
    if (consolidated != null) {
      return new ProfiledMetadata(
          consolidated.nonWesProfiledCountsByGene(),
          consolidated.nonWesPanelsByGene(),
          consolidated.wesGenes(),
          consolidated.hasWes(),
          consolidated.wesEntityCount());
    }

    Map<String, Integer> profiledCountsMap =
        alterationRepository.getTotalProfiledCounts(
            studyViewFilterContext, altTypeStr, firstPerStudy);
    Map<String, Set<String>> matchingPanelIdsMap =
        alterationRepository.getMatchingGenePanelIds(studyViewFilterContext, altTypeStr);
    int wesEntityCount =
        alterationRepository.getEntityProfileCountWithoutPanelData(
            studyViewFilterContext, altTypeStr);

    return new ProfiledMetadata(
        profiledCountsMap, matchingPanelIdsMap, Set.of(), false, wesEntityCount);
  }

  private List<MolecularProfile> getFirstMolecularProfileGroupedByStudy(
      StudyViewFilterContext studyViewFilterContext, AlterationType alterationType) {
    List<MolecularProfile> profiles =
        getFilteredMolecularProfilesByAlterationType.execute(
            studyViewFilterContext, alterationType.name());
    Map<String, MolecularProfile> firstByStudy = new LinkedHashMap<>();
    for (MolecularProfile profile : profiles) {
      firstByStudy.putIfAbsent(profile.studyId(), profile);
    }
    return List.copyOf(firstByStudy.values());
  }
}
