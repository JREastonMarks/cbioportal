package org.cbioportal.application.rest.vcolumnstore;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.cbioportal.application.rest.response.ClinicalDataDTO;
import org.cbioportal.domain.clinical.ClinicalEventMeta;
import org.cbioportal.domain.clinical.ClinicalEventRequest;
import org.cbioportal.domain.clinical.repository.JdbcClinicalTimelineRepository;
import org.cbioportal.domain.clinical.repository.JdbcClinicalTimelineRepository.PatientKey;
import org.cbioportal.domain.clinical.usecase.GetSurvivalDataUseCase;
import org.cbioportal.domain.clinical.usecase.GetSurvivalDataUseCase.EventSelection;
import org.cbioportal.domain.clinical.usecase.GetSurvivalDataUseCase.Position;
import org.cbioportal.domain.common.StudyTokenUtils;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Survival data and clinical event metadata computed from patients' clinical events. */
@RestController
@RequestMapping("/api")
@Tag(name = "Survival", description = " ")
public class ColumnStoreSurvivalController {

  public record PatientIdentifier(String studyId, String patientId) {}

  public record ClinicalEventAttributeRequest(
      List<PatientIdentifier> patientIdentifiers,
      Collection<ClinicalEventRequest> clinicalEventRequests) {
    public Set<String> studyIds() {
      return studiesOf(patientIdentifiers);
    }
  }

  public record ClinicalEventRequestIdentifier(
      Collection<ClinicalEventRequest> clinicalEventRequests, Position position) {}

  public record SurvivalRequest(
      List<PatientIdentifier> patientIdentifiers,
      String attributeIdPrefix,
      ClinicalEventRequestIdentifier startEventRequestIdentifier,
      ClinicalEventRequestIdentifier endEventRequestIdentifier,
      ClinicalEventRequestIdentifier censoredEventRequestIdentifier) {
    public Set<String> studyIds() {
      return studiesOf(patientIdentifiers);
    }
  }

  private static Set<String> studiesOf(List<PatientIdentifier> patients) {
    return patients == null
        ? Set.of()
        : patients.stream().map(PatientIdentifier::studyId).collect(Collectors.toSet());
  }

  private final JdbcClinicalTimelineRepository timelineRepository;
  private final GetSurvivalDataUseCase getSurvivalDataUseCase;

  public ColumnStoreSurvivalController(
      JdbcClinicalTimelineRepository timelineRepository,
      GetSurvivalDataUseCase getSurvivalDataUseCase) {
    this.timelineRepository = timelineRepository;
    this.getSurvivalDataUseCase = getSurvivalDataUseCase;
  }

  @PreAuthorize("hasPermission(#request.studyIds(), 'Collection<CancerStudyId>', 'READ')")
  @PostMapping(
      value = "/clinical-events-meta/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @Operation(description = "Fetch clinical events meta")
  public ResponseEntity<List<ClinicalEventMeta>> fetchClinicalEventsMeta(
      @RequestBody ClinicalEventAttributeRequest request) {
    return ResponseEntity.ok(
        timelineRepository.getClinicalEventsMeta(
            patients(request.patientIdentifiers()), distinct(request.clinicalEventRequests())));
  }

  @PreAuthorize("hasPermission(#request.studyIds(), 'Collection<CancerStudyId>', 'READ')")
  @PostMapping(
      value = "/survival-data/fetch",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @Operation(description = "Fetch survival data")
  public ResponseEntity<List<ClinicalDataDTO>> fetchSurvivalData(
      @RequestBody SurvivalRequest request) {
    if (request.attributeIdPrefix() == null
        || request.startEventRequestIdentifier() == null
        || request.startEventRequestIdentifier().position() == null) {
      throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST,
          "attributeIdPrefix and startEventRequestIdentifier with a position are required");
    }
    List<ClinicalDataDTO> data =
        getSurvivalDataUseCase
            .execute(
                patients(request.patientIdentifiers()),
                request.attributeIdPrefix(),
                selection(request.startEventRequestIdentifier()),
                selection(request.endEventRequestIdentifier()),
                selection(request.censoredEventRequestIdentifier()))
            .stream()
            .map(
                d ->
                    new ClinicalDataDTO(
                        null,
                        StudyTokenUtils.calculateBase64(d.patientId(), d.studyId()),
                        null,
                        d.patientId(),
                        d.studyId(),
                        null,
                        null,
                        d.attributeId(),
                        d.value()))
            .toList();
    return ResponseEntity.ok(data);
  }

  private static List<PatientKey> patients(List<PatientIdentifier> identifiers) {
    if (identifiers == null || identifiers.isEmpty()) {
      throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST, "patientIdentifiers must not be empty");
    }
    return identifiers.stream().map(p -> new PatientKey(p.studyId(), p.patientId())).toList();
  }

  private static List<ClinicalEventRequest> distinct(Collection<ClinicalEventRequest> requests) {
    return requests == null ? List.of() : List.copyOf(new LinkedHashSet<>(requests));
  }

  private static EventSelection selection(ClinicalEventRequestIdentifier identifier) {
    return identifier == null
        ? null
        : new EventSelection(distinct(identifier.clinicalEventRequests()), identifier.position());
  }
}
