package org.cbioportal.domain.clinical.usecase;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;
import org.cbioportal.domain.clinical.ClinicalEventRequest;
import org.cbioportal.domain.clinical.TimelineEvent;
import org.cbioportal.domain.clinical.repository.JdbcClinicalTimelineRepository;
import org.cbioportal.domain.clinical.repository.JdbcClinicalTimelineRepository.PatientKey;
import org.springframework.stereotype.Service;

/**
 * Survival months and status computed from clinical events, ported from master's
 * ClinicalEventServiceImpl.getSurvivalData.
 */
@Service
public class GetSurvivalDataUseCase {

  /** Which date of a patient's matching events counts: the first start or the last stop. */
  public enum Position {
    FIRST,
    LAST
  }

  /** Events of one kind (start, end or censoring) and which of their dates counts. */
  public record EventSelection(List<ClinicalEventRequest> requests, Position position) {}

  /** One survival value of a patient: {prefix}_MONTHS or {prefix}_STATUS. */
  public record SurvivalDatum(String studyId, String patientId, String attributeId, String value) {}

  private final JdbcClinicalTimelineRepository repository;

  public GetSurvivalDataUseCase(JdbcClinicalTimelineRepository repository) {
    this.repository = repository;
  }

  /**
   * For each patient with a start event: the months from the start event to the end event (status
   * 1:EVENT) or, without an end event, to the censoring event (status 0:CENSORED). Patients whose
   * end event is not after the start event, or without either later event, are left out.
   */
  public List<SurvivalDatum> execute(
      Collection<PatientKey> patients,
      String attributeIdPrefix,
      EventSelection start,
      EventSelection end,
      EventSelection censored) {
    List<TimelineEvent> startEvents = repository.getTimelineEvents(patients, start.requests());
    Map<String, TimelineEvent> endById = byPatient(eventsOfPatients(startEvents, end));

    ToIntFunction<TimelineEvent> startDate = date(start);
    ToIntFunction<TimelineEvent> endDate = date(end);
    ToIntFunction<TimelineEvent> censoredDate = date(censored);

    List<TimelineEvent> started =
        startEvents.stream()
            .filter(
                e -> {
                  TimelineEvent endEvent = endById.get(key(e));
                  return endEvent == null || startDate.applyAsInt(e) < endDate.applyAsInt(endEvent);
                })
            .toList();
    Map<String, TimelineEvent> censoredById = byPatient(eventsOfPatients(started, censored));

    List<SurvivalDatum> result = new ArrayList<>();
    for (TimelineEvent event : started) {
      int from = startDate.applyAsInt(event);
      TimelineEvent endEvent = endById.get(key(event));
      int to;
      if (endEvent != null) {
        to = endDate.applyAsInt(endEvent);
      } else {
        TimelineEvent censoredEvent = censoredById.get(key(event));
        if (censoredEvent == null || from >= censoredDate.applyAsInt(censoredEvent)) {
          continue;
        }
        to = censoredDate.applyAsInt(censoredEvent);
      }
      result.add(
          new SurvivalDatum(
              event.studyId(),
              event.patientId(),
              attributeIdPrefix + "_MONTHS",
              String.valueOf((to - from) / 30.4)));
      result.add(
          new SurvivalDatum(
              event.studyId(),
              event.patientId(),
              attributeIdPrefix + "_STATUS",
              endEvent != null ? "1:EVENT" : "0:CENSORED"));
    }
    return result;
  }

  /** The events of the patients in {@code events} that match the selection (all when null). */
  private List<TimelineEvent> eventsOfPatients(List<TimelineEvent> events, EventSelection which) {
    if (events.isEmpty()) {
      return List.of();
    }
    List<PatientKey> patients =
        events.stream().map(e -> new PatientKey(e.studyId(), e.patientId())).toList();
    return repository.getTimelineEvents(
        patients, which == null || which.requests() == null ? List.of() : which.requests());
  }

  private static ToIntFunction<TimelineEvent> date(EventSelection which) {
    return which != null && which.position() == Position.FIRST
        ? TimelineEvent::startDate
        : TimelineEvent::stopDate;
  }

  private static Map<String, TimelineEvent> byPatient(List<TimelineEvent> events) {
    return events.stream()
        .collect(Collectors.toMap(GetSurvivalDataUseCase::key, Function.identity(), (a, b) -> a));
  }

  private static String key(TimelineEvent event) {
    return event.studyId() + event.patientId();
  }
}
