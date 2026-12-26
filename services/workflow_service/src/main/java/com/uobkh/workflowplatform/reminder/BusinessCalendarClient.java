package com.uobkh.workflowplatform.reminder;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;

@Component
public class BusinessCalendarClient {

    private final RestClient restClient;

    public BusinessCalendarClient(@Value("${case-api.base-url}") String baseUrl) {
        this.restClient = RestClient.builder().baseUrl(baseUrl).build();
    }

    public ReminderSchedule calculate(long calendarId, int businessDays, LocalTime reminderTime,
                                      Instant scheduledAt) {
        return calculate(calendarId, businessDays, reminderTime, scheduledAt, null);
    }

    public ReminderSchedule calculate(long calendarId, int businessDays, LocalTime reminderTime,
                                      Instant scheduledAt, Integer version) {
        CalendarDetails calendar = restClient.get()
                .uri("/api/v1/business-calendars/{id}", calendarId)
                .retrieve()
                .body(CalendarDetails.class);
        if (calendar == null || calendar.id() != calendarId || calendar.code() == null
                || calendar.timeZone() == null) {
            throw new IllegalStateException("Business Calendar returned an invalid calendar response");
        }

        ZoneId timeZone = ZoneId.of(calendar.timeZone());
        LocalDate startDate = scheduledAt.atZone(timeZone).toLocalDate();
        CalculationResponse calculation = restClient.post()
                .uri("/api/v1/business-calendars/{id}/calculate", calendarId)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new CalculationRequest(startDate, businessDays, version))
                .retrieve()
                .body(CalculationResponse.class);
        if (calculation == null || calculation.calendarId() != calendarId
                || calculation.calendarCode() == null
                || !calendar.code().equals(calculation.calendarCode())
                || calculation.resolvedVersion() < 1 || (version != null && calculation.resolvedVersion() != version) || calculation.effectiveFrom() == null
                || calculation.resultDate() == null || !startDate.equals(calculation.startDate())
                || calculation.businessDays() != businessDays) {
            throw new IllegalStateException("Business Calendar returned an invalid calculation response");
        }

        Instant dueAt = calculation.resultDate().atTime(reminderTime).atZone(timeZone).toInstant();
        if (!dueAt.isAfter(scheduledAt)) {
            throw new IllegalStateException("Business Calendar calculated a reminder time that is not in the future");
        }
        return new ReminderSchedule(calendarId, calculation.calendarCode(), calculation.resolvedVersion(),
                calculation.effectiveFrom(), calculation.startDate(), businessDays, calculation.resultDate(),
                calendar.timeZone(), reminderTime, dueAt);
    }

    private record CalendarDetails(long id, String code, String timeZone) { }

    private record CalculationRequest(LocalDate startDate, int businessDays, Integer version) { }

    private record CalculationResponse(long calendarId, String calendarCode, int resolvedVersion,
                                       LocalDate effectiveFrom, LocalDate startDate, int businessDays,
                                       LocalDate resultDate) { }

    public record ReminderSchedule(long calendarId, String calendarCode, int resolvedVersion,
                                   LocalDate effectiveFrom, LocalDate startDate, int businessDays,
                                   LocalDate reminderDate, String timeZone, LocalTime reminderTime,
                                   Instant dueAt) { }
}
