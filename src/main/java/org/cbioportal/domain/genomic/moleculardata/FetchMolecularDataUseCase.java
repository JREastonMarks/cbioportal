package org.cbioportal.domain.genomic.moleculardata;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.apache.commons.lang3.math.NumberUtils;
import org.cbioportal.domain.cohort.SampleIdentifier;
import org.cbioportal.domain.common.exception.MolecularProfileNotFoundException;
import org.cbioportal.domain.genomic.moleculardata.repository.JdbcMolecularDataRepository;
import org.cbioportal.domain.genomic.moleculardata.repository.JdbcMolecularDataRepository.GeneValues;
import org.cbioportal.domain.genomic.moleculardata.repository.JdbcMolecularDataRepository.ProfileSample;
import org.cbioportal.domain.genomic.moleculardata.repository.JdbcMolecularDataRepository.ProfileSamples;
import org.springframework.stereotype.Service;

/**
 * Gene-level molecular data of samples, as master's MolecularDataService computes it: each value is
 * looked up by the sample's position in the profile's sample list, and only numeric values are
 * returned.
 */
@Service
public class FetchMolecularDataUseCase {

  private static final Set<String> NON_MOLECULAR_DATA_TYPES =
      Set.of("MUTATION_EXTENDED", "MUTATION_UNCALLED", "STRUCTURAL_VARIANT");

  private final JdbcMolecularDataRepository repository;

  public FetchMolecularDataUseCase(JdbcMolecularDataRepository repository) {
    this.repository = repository;
  }

  /**
   * Data of one profile for the samples of a sample list (sampleListId set) or for the given sample
   * ids of the profile's study. Throws {@link MolecularProfileNotFoundException} for an unknown
   * profile or a mutation or structural variant profile, as master does.
   */
  public List<NumericGeneMolecularData> fetchInProfile(
      String molecularProfileId,
      String sampleListId,
      List<String> sampleIds,
      Collection<Integer> entrezGeneIds,
      boolean detailed) {
    ProfileSamples profile =
        repository.getProfileSamples(List.of(molecularProfileId)).get(molecularProfileId);
    if (profile == null || NON_MOLECULAR_DATA_TYPES.contains(profile.alterationType())) {
      throw new MolecularProfileNotFoundException(molecularProfileId);
    }
    List<ProfileSample> samples;
    if (sampleListId != null) {
      samples = repository.getSamplesInSampleList(sampleListId, List.of(profile.studyId()));
    } else if (sampleIds != null) {
      samples =
          repository.getSamples(
              sampleIds.stream().map(id -> new SampleIdentifier(profile.studyId(), id)).toList());
    } else {
      samples = repository.getSamplesInStudies(List.of(profile.studyId()));
    }
    return join(List.of(profile), samples, entrezGeneIds, detailed);
  }

  /**
   * Data of several profiles: for each requested profile all its samples (sampleIdentifiers null),
   * or the identified samples. As in master, a sample is reported for every requested profile of
   * its study.
   */
  public List<NumericGeneMolecularData> fetchInProfiles(
      List<String> molecularProfileIds,
      List<String> sampleIds,
      Collection<Integer> entrezGeneIds,
      boolean detailed) {
    Map<String, ProfileSamples> profiles =
        repository.getProfileSamples(new TreeSet<>(molecularProfileIds));
    if (profiles.isEmpty()) {
      return List.of();
    }
    List<ProfileSample> samples;
    if (sampleIds == null) {
      samples =
          repository.getSamplesInStudies(
              profiles.values().stream().map(ProfileSamples::studyId).distinct().toList());
    } else {
      List<SampleIdentifier> identifiers = new ArrayList<>(sampleIds.size());
      for (int i = 0; i < sampleIds.size(); i++) {
        ProfileSamples profile = profiles.get(molecularProfileIds.get(i));
        if (profile != null) {
          identifiers.add(new SampleIdentifier(profile.studyId(), sampleIds.get(i)));
        }
      }
      samples = repository.getSamples(identifiers);
    }
    return join(profiles.values(), samples, entrezGeneIds, detailed);
  }

  private List<NumericGeneMolecularData> join(
      Collection<ProfileSamples> profiles,
      List<ProfileSample> samples,
      Collection<Integer> entrezGeneIds,
      boolean detailed) {
    Map<Integer, List<GeneValues>> valuesByProfile =
        repository
            .getGeneValues(
                profiles.stream().map(ProfileSamples::geneticProfileId).toList(),
                entrezGeneIds,
                detailed)
            .stream()
            .collect(
                Collectors.groupingBy(
                    GeneValues::geneticProfileId, LinkedHashMap::new, Collectors.toList()));
    Map<String, List<ProfileSamples>> profilesByStudy =
        profiles.stream()
            .collect(
                Collectors.groupingBy(
                    ProfileSamples::studyId, LinkedHashMap::new, Collectors.toList()));

    List<NumericGeneMolecularData> result = new ArrayList<>();
    for (ProfileSample sample : samples) {
      for (ProfileSamples profile : profilesByStudy.getOrDefault(sample.studyId(), List.of())) {
        Integer index = profile.indexBySampleInternalId().get(sample.internalId());
        List<GeneValues> geneValues = valuesByProfile.get(profile.geneticProfileId());
        if (index == null || geneValues == null) {
          continue;
        }
        for (GeneValues gv : geneValues) {
          String value = index < gv.values().length ? gv.values()[index] : null;
          if (NumberUtils.isCreatable(value)) {
            result.add(
                new NumericGeneMolecularData(
                    profile.molecularProfileId(),
                    sample.sampleId(),
                    sample.patientId(),
                    sample.studyId(),
                    gv.entrezGeneId(),
                    gv.gene(),
                    new BigDecimal(value)));
          }
        }
      }
    }
    return result;
  }
}
