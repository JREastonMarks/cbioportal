package org.cbioportal.domain.clinical.usecase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import org.cbioportal.domain.clinical.ClinicalEventRequest;
import org.cbioportal.domain.clinical.TimelineEvent;
import org.cbioportal.domain.clinical.repository.JdbcClinicalTimelineRepository;
import org.cbioportal.domain.clinical.repository.JdbcClinicalTimelineRepository.PatientKey;
import org.cbioportal.domain.clinical.usecase.GetSurvivalDataUseCase.EventSelection;
import org.cbioportal.domain.clinical.usecase.GetSurvivalDataUseCase.Position;
import org.cbioportal.domain.clinical.usecase.GetSurvivalDataUseCase.SurvivalDatum;
import org.junit.jupiter.api.Test;

class GetSurvivalDataUseCaseTest {

  private final List<ClinicalEventRequest> treatment =
      List.of(new ClinicalEventRequest("Treatment", null));
  private final List<ClinicalEventRequest> progression =
      List.of(new ClinicalEventRequest("Status", null));

  @Test
  void monthsRunFromStartToEndOrCensoringEvent() {
    JdbcClinicalTimelineRepository repository = mock(JdbcClinicalTimelineRepository.class);
    // P1: progression after treatment; P2: no progression, censored at its last event;
    // P3: progression before treatment, so left out.
    when(repository.getTimelineEvents(any(), eq(treatment)))
        .thenReturn(
            List.of(
                new TimelineEvent("s", "P1", 10, 40),
                new TimelineEvent("s", "P2", 0, 5),
                new TimelineEvent("s", "P3", 100, 120)));
    when(repository.getTimelineEvents(any(), eq(progression)))
        .thenReturn(
            List.of(new TimelineEvent("s", "P1", 314, 314), new TimelineEvent("s", "P3", 50, 50)));
    when(repository.getTimelineEvents(any(), eq(List.of())))
        .thenReturn(List.of(new TimelineEvent("s", "P2", 0, 91)));

    List<SurvivalDatum> data =
        new GetSurvivalDataUseCase(repository)
            .execute(
                List.of(
                    new PatientKey("s", "P1"),
                    new PatientKey("s", "P2"),
                    new PatientKey("s", "P3")),
                "X",
                new EventSelection(treatment, Position.FIRST),
                new EventSelection(progression, Position.LAST),
                null);

    assertEquals(4, data.size());
    assertEquals(new SurvivalDatum("s", "P1", "X_MONTHS", "10.0"), data.get(0));
    assertEquals(new SurvivalDatum("s", "P1", "X_STATUS", "1:EVENT"), data.get(1));
    assertEquals(new SurvivalDatum("s", "P2", "X_MONTHS", String.valueOf(91 / 30.4)), data.get(2));
    assertEquals(new SurvivalDatum("s", "P2", "X_STATUS", "0:CENSORED"), data.get(3));
  }
}
