package org.cbioportal.application.rest.vcolumnstore;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.cbioportal.application.rest.mapper.StructuralVariantMapper;
import org.cbioportal.application.rest.response.StructuralVariantDTO;
import org.cbioportal.application.rest.streaming.JsonStreamingResponseUtil;
import org.cbioportal.domain.genomic.mutation.SampleMolecularIdentifier;
import org.cbioportal.domain.genomic.sv.repository.StructuralVariantRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

@Tag(name = "Structural Variants", description = " ")
@RestController
@RequestMapping("/api")
public class ColumnStoreStructuralVariantController {

  private final StructuralVariantRepository structuralVariantRepository;
  private final ObjectMapper objectMapper;

  public ColumnStoreStructuralVariantController(
      StructuralVariantRepository structuralVariantRepository) {
    this(structuralVariantRepository, new ObjectMapper());
  }

  @Autowired
  public ColumnStoreStructuralVariantController(
      StructuralVariantRepository structuralVariantRepository, ObjectMapper objectMapper) {
    this.structuralVariantRepository = structuralVariantRepository;
    this.objectMapper = objectMapper;
  }

  public record StructuralVariantFilter(
      List<SampleMolecularIdentifier> sampleMolecularIdentifiers,
      List<String> molecularProfileIds,
      List<Integer> entrezGeneIds) {}

  @PreAuthorize("hasPermission(#involvedCancerStudies, 'Collection<CancerStudyId>', 'READ')")
  @RequestMapping(
      value = "/structural-variant/fetch",
      method = RequestMethod.POST,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @Operation(
      description =
          "Fetch structural variants for entrezGeneIds and molecularProfileIds or sampleMolecularIdentifiers")
  @ApiResponse(
      responseCode = "200",
      description = "OK",
      content =
          @Content(
              array = @ArraySchema(schema = @Schema(implementation = StructuralVariantDTO.class))))
  public ResponseEntity<StreamingResponseBody> fetchStructuralVariants(
      @Parameter(hidden = true) @RequestAttribute(required = false, value = "involvedCancerStudies")
          Collection<String> involvedCancerStudies,
      @Valid @RequestBody(required = false) StructuralVariantFilter filter) {
    if (filter == null) {
      return JsonStreamingResponseUtil.streamCollection(
          objectMapper, StructuralVariantDTO.class, List.of(), null);
    }

    Set<String> molecularProfileIds = new LinkedHashSet<>();
    Set<String> sampleIds = new LinkedHashSet<>();
    if (filter.sampleMolecularIdentifiers() != null
        && !filter.sampleMolecularIdentifiers().isEmpty()) {
      for (SampleMolecularIdentifier smi : filter.sampleMolecularIdentifiers()) {
        if (smi.molecularProfileId() != null) {
          molecularProfileIds.add(smi.molecularProfileId());
        }
        if (smi.sampleId() != null) {
          sampleIds.add(smi.sampleId());
        }
      }
    } else if (filter.molecularProfileIds() != null) {
      molecularProfileIds.addAll(filter.molecularProfileIds());
    }

    if (molecularProfileIds.isEmpty()) {
      return JsonStreamingResponseUtil.streamCollection(
          objectMapper, StructuralVariantDTO.class, List.of(), null);
    }

    List<String> profileIdList = new ArrayList<>(molecularProfileIds);
    List<String> sampleIdList = sampleIds.isEmpty() ? null : new ArrayList<>(sampleIds);
    List<Integer> geneIds = filter.entrezGeneIds();

    return JsonStreamingResponseUtil.streamArray(
        objectMapper,
        StructuralVariantDTO.class,
        () ->
            structuralVariantRepository.streamStructuralVariants(
                profileIdList, sampleIdList, geneIds),
        StructuralVariantMapper.INSTANCE::toDto,
        null);
  }
}
