package com.uobkh.caseapi.businesscalendar;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class BusinessCalendarDtos {
    private BusinessCalendarDtos() { }

    public record CreateCalendarRequest(
            @NotBlank @Size(max = 160) String name,
            @Size(max = 1000) String description,
            @NotBlank @Size(max = 80) String timeZone,
            @NotEmpty Set<DayOfWeek> workingDays,
            @NotNull LocalDate effectiveFrom
    ) { }

    public record CreateDraftRequest(
            @NotNull LocalDate effectiveFrom,
            @NotBlank @Size(max = 500) String changeReason
    ) { }

    public record UpdateDraftRequest(
            @NotNull LocalDate effectiveFrom,
            @NotEmpty Set<DayOfWeek> workingDays,
            @NotBlank @Size(max = 500) String changeReason
    ) { }

    public record CreateExceptionRequest(
            @NotNull LocalDate date,
            @NotBlank @Size(max = 200) String name,
            @NotNull ExceptionType type,
            @Size(max = 1000) String notes
    ) { }

    public record ConfirmImportRequest(boolean replaceConflicts) { }

    public record CalculateBusinessDateRequest(
            @NotNull LocalDate startDate,
            @Min(0) @Max(10000) int businessDays,
            @Min(1) Integer version
    ) { }

    public enum CalendarVersionStatus { DRAFT, PUBLISHED }
    public enum ExceptionType { PUBLIC_HOLIDAY, COMPANY_CLOSURE, WORKING_DAY_OVERRIDE }

    public record BusinessCalendarSummary(
            long id, String code, String name, String description, String timeZone,
            Integer latestPublishedVersion, Integer draftVersion,
            Instant createdAt, Instant updatedAt
    ) { }

    public record CalendarExceptionResponse(
            long id, LocalDate date, String name, ExceptionType type, boolean workingDay,
            String notes, String sourceUid, Long importId, String createdBy, Instant createdAt
    ) { }

    public record CalendarVersionResponse(
            long id, int version, CalendarVersionStatus status, LocalDate effectiveFrom,
            Set<DayOfWeek> workingDays, Long previousVersionId, String changeReason,
            String createdBy, Instant createdAt, String publishedBy, Instant publishedAt,
            List<CalendarExceptionResponse> exceptions
    ) {
        public CalendarVersionResponse {
            workingDays = Set.copyOf(workingDays);
            exceptions = List.copyOf(exceptions);
        }
    }

    public record BusinessCalendarResponse(
            long id, String code, String name, String description, String timeZone,
            Instant createdAt, Instant updatedAt, List<CalendarVersionResponse> versions
    ) {
        public BusinessCalendarResponse {
            versions = List.copyOf(versions);
        }
    }

    public record ImportItemResponse(
            long id, String eventUid, LocalDate date, String name, String description,
            String result, String message, Long importedExceptionId
    ) { }

    public record ImportPreviewResponse(
            long id, long calendarId, int version, String filename, String contentSha256,
            long fileSize, String sourceName, String sourceUrl, String status,
            int eventCount, int newCount, int duplicateCount, int conflictCount, int invalidCount,
            String uploadedBy, Instant uploadedAt, String confirmedBy, Instant confirmedAt,
            List<ImportItemResponse> items
    ) {
        public ImportPreviewResponse {
            items = List.copyOf(items);
        }
    }

    public record CalendarAuditEventResponse(
            long id, long calendarId, Long versionId, String action, String actor,
            Instant occurredAt, String summary, Map<String, Object> details
    ) { }

    public record CalendarAuditPageResponse(
            List<CalendarAuditEventResponse> items, int page, int size,
            long totalElements, int totalPages, boolean first, boolean last
    ) {
        public CalendarAuditPageResponse {
            items = List.copyOf(items);
        }
    }

    public record ExcludedDate(LocalDate date, String reason) { }

    public record BusinessDateCalculationResponse(
            long calendarId, String calendarCode, int resolvedVersion, LocalDate effectiveFrom,
            LocalDate startDate, int businessDays, LocalDate resultDate,
            List<ExcludedDate> excludedDates
    ) {
        public BusinessDateCalculationResponse {
            excludedDates = List.copyOf(excludedDates);
        }
    }
}
