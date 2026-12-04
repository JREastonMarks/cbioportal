package org.cbioportal.domain.genomic.mutation.repository;

import java.util.List;
import java.util.stream.Stream;
import org.cbioportal.domain.genomic.mutation.Mutation;
import org.cbioportal.domain.genomic.mutation.MutationMeta;
import org.cbioportal.domain.genomic.mutation.MutationQueryOptions;

public interface MutationRepository {

  List<Mutation> getMutationsInMultipleMolecularProfiles(
      List<String> molecularProfileIds,
      List<String> sampleIds,
      List<Integer> entrezGeneIds,
      MutationQueryOptions mutationQueryOptions);

  Stream<Mutation> streamMutationsInMultipleMolecularProfiles(
      List<String> molecularProfileIds,
      List<String> sampleIds,
      List<Integer> entrezGeneIds,
      MutationQueryOptions mutationQueryOptions);

  MutationMeta getMetaMutationsInMultipleMolecularProfiles(
      List<String> molecularProfileIds, List<String> sampleIds, List<Integer> entrezGeneIds);

  default Stream<Mutation> streamMutationsBySampleListId(
      String molecularProfileId,
      String sampleListId,
      List<Integer> entrezGeneIds,
      MutationQueryOptions mutationQueryOptions) {
    return Stream.empty();
  }

  default MutationMeta getMetaMutationsBySampleListId(
      String molecularProfileId, String sampleListId, List<Integer> entrezGeneIds) {
    return new MutationMeta(0L, 0L);
  }
}
