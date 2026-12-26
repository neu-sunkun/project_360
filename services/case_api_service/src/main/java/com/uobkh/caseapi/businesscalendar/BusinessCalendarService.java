package com.uobkh.caseapi.businesscalendar;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.uobkh.caseapi.businesscalendar.BusinessCalendarDtos.BusinessCalendarResponse;
import com.uobkh.caseapi.businesscalendar.BusinessCalendarDtos.BusinessCalendarSummary;
import com.uobkh.caseapi.businesscalendar.BusinessCalendarDtos.BusinessDateCalculationResponse;
import com.uobkh.caseapi.businesscalendar.BusinessCalendarDtos.CalculateBusinessDateRequest;
import com.uobkh.caseapi.businesscalendar.BusinessCalendarDtos.CalendarAuditEventResponse;
import com.uobkh.caseapi.businesscalendar.BusinessCalendarDtos.CalendarAuditPageResponse;
import com.uobkh.caseapi.businesscalendar.BusinessCalendarDtos.CalendarExceptionResponse;
import com.uobkh.caseapi.businesscalendar.BusinessCalendarDtos.CalendarVersionResponse;
import com.uobkh.caseapi.businesscalendar.BusinessCalendarDtos.CalendarVersionStatus;
import com.uobkh.caseapi.businesscalendar.BusinessCalendarDtos.CreateCalendarRequest;
import com.uobkh.caseapi.businesscalendar.BusinessCalendarDtos.CreateDraftRequest;
import com.uobkh.caseapi.businesscalendar.BusinessCalendarDtos.CreateExceptionRequest;
import com.uobkh.caseapi.businesscalendar.BusinessCalendarDtos.ExceptionType;
import com.uobkh.caseapi.businesscalendar.BusinessCalendarDtos.ImportItemResponse;
import com.uobkh.caseapi.businesscalendar.BusinessCalendarDtos.ImportPreviewResponse;
import com.uobkh.caseapi.businesscalendar.BusinessCalendarDtos.UpdateDraftRequest;
import com.uobkh.caseapi.common.ApiException;
import net.fortuna.ical4j.data.ParserException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.zone.ZoneRulesException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class BusinessCalendarService {
    private static final long MAX_FILE_SIZE = 5L * 1024 * 1024;
    private static final String INITIAL_CHANGE_REASON = "Initial calendar creation";
    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final IcsHolidayParser parser;
    private final BusinessDayCalculator calculator = new BusinessDayCalculator();

    public BusinessCalendarService(JdbcTemplate jdbc, ObjectMapper objectMapper, Clock clock,
                                   IcsHolidayParser parser) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.parser = parser;
    }

    @Transactional
    public BusinessCalendarResponse create(CreateCalendarRequest request, String actor) {
        try {
            ZoneId.of(request.timeZone());
        } catch (ZoneRulesException exception) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "CALENDAR_TIME_ZONE_INVALID",
                    "Use a valid IANA time zone such as Asia/Singapore");
        }
        Instant now = clock.instant();
        Long calendarId = jdbc.queryForObject("""
                INSERT INTO business_calendar(name, description, time_zone, created_by, created_at, updated_by, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id
                """, Long.class, request.name(), request.description(), request.timeZone(),
                actor, Timestamp.from(now), actor, Timestamp.from(now));
        CalendarRow calendar = requireCalendar(calendarId);
        Long versionId = insertVersion(calendarId, 1, request.effectiveFrom(), request.workingDays(),
                null, INITIAL_CHANGE_REASON, actor, now);
        audit(calendarId, versionId, "CALENDAR_CREATED", actor, Map.of(
                "code", calendar.code(), "version", 1, "effectiveFrom", request.effectiveFrom().toString(),
                "reason", INITIAL_CHANGE_REASON));
        return get(calendarId);
    }

    @Transactional(readOnly = true)
    public List<BusinessCalendarSummary> list() {
        return jdbc.query("""
                SELECT c.*,
                    (SELECT MAX(v.version_number) FROM business_calendar_version v WHERE v.calendar_id=c.id AND v.status='PUBLISHED') latest_published,
                    (SELECT MAX(v.version_number) FROM business_calendar_version v WHERE v.calendar_id=c.id AND v.status='DRAFT') draft_version
                FROM business_calendar c ORDER BY c.name, c.id
                """, (rs, row) -> new BusinessCalendarSummary(rs.getLong("id"), rs.getString("code"),
                rs.getString("name"), rs.getString("description"), rs.getString("time_zone"),
                nullableInteger(rs, "latest_published"), nullableInteger(rs, "draft_version"),
                rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("updated_at").toInstant()));
    }

    @Transactional(readOnly = true)
    public BusinessCalendarResponse get(long id) {
        CalendarRow calendar = requireCalendar(id);
        List<CalendarVersionResponse> versions = jdbc.query("""
                SELECT * FROM business_calendar_version WHERE calendar_id=? ORDER BY version_number DESC
                """, (rs, row) -> mapVersion(rs), id);
        return new BusinessCalendarResponse(calendar.id(), calendar.code(), calendar.name(), calendar.description(),
                calendar.timeZone(), calendar.createdAt(), calendar.updatedAt(), versions);
    }

    @Transactional(readOnly = true)
    public CalendarVersionResponse getVersion(long calendarId, int version) {
        requireCalendar(calendarId);
        return jdbc.query("SELECT * FROM business_calendar_version WHERE calendar_id=? AND version_number=?",
                (rs, row) -> mapVersion(rs), calendarId, version).stream().findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CALENDAR_VERSION_NOT_FOUND",
                        "Business calendar version was not found"));
    }

    @Transactional
    public CalendarVersionResponse createDraft(long calendarId, CreateDraftRequest request, String actor) {
        requireCalendar(calendarId);
        if (draft(calendarId) != null) throw new ApiException(HttpStatus.CONFLICT, "CALENDAR_DRAFT_EXISTS",
                "This calendar already has an editable draft");
        VersionRow previous = latestPublished(calendarId);
        if (previous == null) throw new ApiException(HttpStatus.CONFLICT, "CALENDAR_NOT_PUBLISHED",
                "Publish the initial draft before creating a new version");
        if (!request.effectiveFrom().isAfter(previous.effectiveFrom())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "CALENDAR_EFFECTIVE_DATE_INVALID",
                    "The new version must start after the latest published version");
        }
        Instant now = clock.instant();
        Long id = insertVersion(calendarId, previous.version() + 1, request.effectiveFrom(), previous.workingDays(),
                previous.id(), request.changeReason(), actor, now);
        jdbc.update("""
                INSERT INTO business_calendar_exception(version_id, exception_date, name, exception_type, working_day,
                    notes, source_uid, created_by, created_at)
                SELECT ?, exception_date, name, exception_type, working_day, notes, source_uid, ?, ?
                FROM business_calendar_exception WHERE version_id=?
                """, id, actor, Timestamp.from(now), previous.id());
        touch(calendarId, actor, now);
        audit(calendarId, id, "DRAFT_CREATED", actor, Map.of("version", previous.version() + 1,
                "previousVersion", previous.version(), "effectiveFrom", request.effectiveFrom().toString(),
                "reason", request.changeReason()));
        return mapVersionById(id);
    }

    @Transactional
    public CalendarVersionResponse updateDraft(long calendarId, UpdateDraftRequest request, String actor) {
        VersionRow draft = requireDraft(calendarId);
        VersionRow previous = latestPublished(calendarId);
        if (previous != null && !request.effectiveFrom().isAfter(previous.effectiveFrom())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "CALENDAR_EFFECTIVE_DATE_INVALID",
                    "The draft must start after the latest published version");
        }
        jdbc.update("""
                UPDATE business_calendar_version SET effective_from=?, working_days=? WHERE id=?
                """, Date.valueOf(request.effectiveFrom()), encodeDays(request.workingDays()), draft.id());
        Instant now = clock.instant();
        touch(calendarId, actor, now);
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("effectiveFrom", draft.effectiveFrom().toString());
        before.put("workingDays", orderedDays(draft.workingDays()));
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("effectiveFrom", request.effectiveFrom().toString());
        after.put("workingDays", orderedDays(request.workingDays()));
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("version", draft.version());
        details.put("reason", request.changeReason());
        details.put("before", before);
        details.put("after", after);
        audit(calendarId, draft.id(), "DRAFT_UPDATED", actor, details);
        return mapVersionById(draft.id());
    }

    @Transactional
    public CalendarVersionResponse addException(long calendarId, CreateExceptionRequest request, String actor) {
        VersionRow draft = requireDraft(calendarId);
        boolean working = request.type() == ExceptionType.WORKING_DAY_OVERRIDE;
        Instant now = clock.instant();
        Long id = jdbc.queryForObject("""
                INSERT INTO business_calendar_exception(version_id, exception_date, name, exception_type,
                    working_day, notes, created_by, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?) RETURNING id
                """, Long.class, draft.id(), Date.valueOf(request.date()), request.name(), request.type().name(),
                working, request.notes(), actor, Timestamp.from(now));
        touch(calendarId, actor, now);
        audit(calendarId, draft.id(), "EXCEPTION_ADDED", actor, Map.of("version", draft.version(),
                "exceptionId", id, "date", request.date().toString(), "name", request.name(), "type", request.type().name()));
        return mapVersionById(draft.id());
    }

    @Transactional
    public void deleteException(long calendarId, long exceptionId, String actor) {
        VersionRow draft = requireDraft(calendarId);
        List<CalendarExceptionResponse> rows = jdbc.query("""
                SELECT * FROM business_calendar_exception WHERE id=? AND version_id=?
                """, (rs, row) -> mapException(rs), exceptionId, draft.id());
        if (rows.isEmpty()) throw new ApiException(HttpStatus.NOT_FOUND, "CALENDAR_EXCEPTION_NOT_FOUND",
                "Calendar exception was not found in the draft");
        jdbc.update("DELETE FROM business_calendar_exception WHERE id=?", exceptionId);
        CalendarExceptionResponse removed = rows.getFirst();
        Instant now = clock.instant();
        touch(calendarId, actor, now);
        audit(calendarId, draft.id(), "EXCEPTION_REMOVED", actor, Map.of("version", draft.version(),
                "exceptionId", exceptionId, "date", removed.date().toString(), "name", removed.name()));
    }

    @Transactional
    public ImportPreviewResponse previewImport(long calendarId, MultipartFile file, String sourceName,
                                               String sourceUrl, String actor) throws IOException {
        CalendarRow calendar = requireCalendar(calendarId);
        VersionRow draft = requireDraft(calendarId);
        validateFile(file);
        byte[] content = file.getBytes();
        List<IcsHolidayParser.ParsedHoliday> parsed;
        try {
            parsed = parser.parse(content, ZoneId.of(calendar.timeZone()));
        } catch (ParserException | IOException exception) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ICS_FILE_INVALID",
                    "The file could not be read as an iCalendar file. Download it again from the source and retry.");
        } catch (IllegalArgumentException exception) {
            String message = exception.getMessage() != null && exception.getMessage().startsWith("ICS file contains more than")
                    ? exception.getMessage()
                    : "The file contains an unsupported calendar value. Check the file and retry.";
            throw new ApiException(HttpStatus.BAD_REQUEST, "ICS_FILE_INVALID", message);
        }
        if (parsed.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "ICS_FILE_EMPTY",
                "The ICS file contains no holiday events");
        Instant now = clock.instant();
        String filename = safeFilename(file.getOriginalFilename());
        Long importId = jdbc.queryForObject("""
                INSERT INTO business_calendar_import(calendar_id, version_id, original_filename, file_sha256,
                    file_size, source_name, source_url, status, event_count, new_count, duplicate_count,
                    conflict_count, invalid_count, uploaded_by, uploaded_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'PREVIEWED', ?, 0, 0, 0, 0, ?, ?) RETURNING id
                """, Long.class, calendarId, draft.id(), filename, sha256(content), content.length,
                blankToNull(sourceName), blankToNull(sourceUrl), parsed.size(), actor, Timestamp.from(now));

        Map<LocalDate, CalendarExceptionResponse> existing = exceptionsByDate(draft.id());
        Map<LocalDate, IcsHolidayParser.ParsedHoliday> seen = new HashMap<>();
        int newCount = 0, duplicateCount = 0, conflictCount = 0, invalidCount = 0;
        for (IcsHolidayParser.ParsedHoliday holiday : parsed) {
            Classification classification = classify(holiday, existing, seen);
            switch (classification.result()) {
                case "NEW" -> newCount++;
                case "DUPLICATE" -> duplicateCount++;
                case "CONFLICT" -> conflictCount++;
                default -> invalidCount++;
            }
            jdbc.update("""
                    INSERT INTO business_calendar_import_item(import_id, event_uid, event_date, name,
                        description, result, message) VALUES (?, ?, ?, ?, ?, ?, ?)
                    """, importId, truncate(holiday.uid(), 500), holiday.date() == null ? null : Date.valueOf(holiday.date()),
                    truncate(holiday.name(), 200), truncate(holiday.description(), 1000), classification.result(),
                    truncate(classification.message(), 500));
            if (holiday.date() != null) seen.putIfAbsent(holiday.date(), holiday);
        }
        jdbc.update("""
                UPDATE business_calendar_import SET new_count=?, duplicate_count=?, conflict_count=?, invalid_count=? WHERE id=?
                """, newCount, duplicateCount, conflictCount, invalidCount, importId);
        audit(calendarId, draft.id(), "ICS_IMPORT_PREVIEWED", actor, Map.of("version", draft.version(),
                "importId", importId, "filename", filename, "new", newCount, "duplicates", duplicateCount,
                "conflicts", conflictCount, "invalid", invalidCount));
        return getImport(calendarId, importId);
    }

    @Transactional
    public ImportPreviewResponse confirmImport(long calendarId, long importId, boolean replaceConflicts, String actor) {
        VersionRow draft = requireDraft(calendarId);
        ImportRow imported = requireImport(calendarId, importId);
        if (!"PREVIEWED".equals(imported.status())) throw new ApiException(HttpStatus.CONFLICT,
                "ICS_IMPORT_ALREADY_CONFIRMED", "This import was already confirmed");
        if (imported.versionId() != draft.id()) throw new ApiException(HttpStatus.CONFLICT,
                "ICS_IMPORT_DRAFT_CHANGED", "The import preview does not belong to the current draft");
        List<ImportItemResponse> items = importItems(importId);
        Instant now = clock.instant();
        for (ImportItemResponse item : items) {
            if ("NEW".equals(item.result())) {
                long exceptionId = insertImportedException(draft.id(), importId, item, actor, now);
                updateImportItem(item.id(), "IMPORTED", exceptionId, null);
            } else if ("CONFLICT".equals(item.result()) && replaceConflicts && item.date() != null) {
                List<Long> existingIds = jdbc.queryForList("""
                        SELECT id FROM business_calendar_exception WHERE version_id=? AND exception_date=?
                        """, Long.class, draft.id(), Date.valueOf(item.date()));
                existingIds.forEach(id -> jdbc.update("DELETE FROM business_calendar_exception WHERE id=?", id));
                long exceptionId = insertImportedException(draft.id(), importId, item, actor, now);
                updateImportItem(item.id(), "REPLACED", exceptionId, "Existing exception replaced during confirmation");
            } else {
                updateImportItem(item.id(), "SKIPPED", null, item.message());
            }
        }
        jdbc.update("""
                UPDATE business_calendar_import SET status='CONFIRMED', confirmed_by=?, confirmed_at=? WHERE id=?
                """, actor, Timestamp.from(now), importId);
        touch(calendarId, actor, now);
        audit(calendarId, draft.id(), "ICS_IMPORT_CONFIRMED", actor, Map.of("version", draft.version(),
                "importId", importId, "replaceConflicts", replaceConflicts));
        return getImport(calendarId, importId);
    }

    @Transactional
    public CalendarVersionResponse publish(long calendarId, String actor) {
        VersionRow draft = requireDraft(calendarId);
        if (draft.workingDays().isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST,
                "CALENDAR_WORKING_DAYS_REQUIRED", "At least one working day is required");
        VersionRow previous = latestPublished(calendarId);
        if (previous != null && !draft.effectiveFrom().isAfter(previous.effectiveFrom())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "CALENDAR_EFFECTIVE_DATE_INVALID",
                    "The draft must start after the latest published version");
        }
        Instant now = clock.instant();
        jdbc.update("""
                UPDATE business_calendar_version SET status='PUBLISHED', published_by=?, published_at=? WHERE id=?
                """, actor, Timestamp.from(now), draft.id());
        touch(calendarId, actor, now);
        audit(calendarId, draft.id(), "VERSION_PUBLISHED", actor, Map.of("version", draft.version(),
                "effectiveFrom", draft.effectiveFrom().toString()));
        return getVersion(calendarId, draft.version());
    }

    @Transactional(readOnly = true)
    public BusinessDateCalculationResponse calculate(long calendarId, CalculateBusinessDateRequest request) {
        CalendarRow calendar = requireCalendar(calendarId);
        VersionRow version = request.version() == null
                ? effectiveVersion(calendarId, request.startDate())
                : requirePublishedVersion(calendarId, request.version());
        Map<LocalDate, BusinessDayCalculator.DayRule> rules = new HashMap<>();
        for (CalendarExceptionResponse item : exceptions(version.id())) {
            rules.put(item.date(), new BusinessDayCalculator.DayRule(item.workingDay(), item.name()));
        }
        BusinessDayCalculator.Result result = calculator.addBusinessDays(request.startDate(), request.businessDays(),
                version.workingDays(), rules);
        return new BusinessDateCalculationResponse(calendarId, calendar.code(), version.version(),
                version.effectiveFrom(), request.startDate(), request.businessDays(), result.date(), result.excludedDates());
    }

    @Transactional(readOnly = true)
    public CalendarAuditPageResponse audit(long calendarId, int page, int size) {
        requireCalendar(calendarId);
        long total = Objects.requireNonNullElse(jdbc.queryForObject(
                "SELECT COUNT(*) FROM business_calendar_audit WHERE calendar_id=?", Long.class, calendarId), 0L);
        long offset = Math.multiplyExact((long) page, size);
        List<CalendarAuditEventResponse> items = jdbc.query("""
                SELECT id, calendar_id, version_id, action, actor, occurred_at, details::text
                FROM business_calendar_audit WHERE calendar_id=?
                ORDER BY occurred_at DESC, id DESC LIMIT ? OFFSET ?
                """, (rs, row) -> new CalendarAuditEventResponse(rs.getLong("id"), rs.getLong("calendar_id"),
                nullableLong(rs, "version_id"), rs.getString("action"), rs.getString("actor"),
                rs.getTimestamp("occurred_at").toInstant(), summary(rs.getString("action")),
                readDetails(rs.getString("details"))), calendarId, size, offset);
        int pages = total == 0 ? 0 : Math.toIntExact(((total - 1) / size) + 1);
        return new CalendarAuditPageResponse(items, page, size, total, pages, page == 0,
                pages == 0 || page >= pages - 1);
    }

    private CalendarVersionResponse mapVersion(ResultSet rs) throws SQLException {
        long id = rs.getLong("id");
        return new CalendarVersionResponse(id, rs.getInt("version_number"),
                CalendarVersionStatus.valueOf(rs.getString("status")), rs.getObject("effective_from", LocalDate.class),
                decodeDays(rs.getString("working_days")), nullableLong(rs, "previous_version_id"),
                rs.getString("change_reason"), rs.getString("created_by"), rs.getTimestamp("created_at").toInstant(),
                rs.getString("published_by"), instant(rs, "published_at"), exceptions(id));
    }

    private VersionRow mapVersionRow(ResultSet rs) throws SQLException {
        return new VersionRow(rs.getLong("id"), rs.getLong("calendar_id"), rs.getInt("version_number"),
                CalendarVersionStatus.valueOf(rs.getString("status")), rs.getObject("effective_from", LocalDate.class),
                decodeDays(rs.getString("working_days")));
    }

    private CalendarExceptionResponse mapException(ResultSet rs) throws SQLException {
        return new CalendarExceptionResponse(rs.getLong("id"), rs.getObject("exception_date", LocalDate.class),
                rs.getString("name"), ExceptionType.valueOf(rs.getString("exception_type")), rs.getBoolean("working_day"),
                rs.getString("notes"), rs.getString("source_uid"), nullableLong(rs, "import_id"),
                rs.getString("created_by"), rs.getTimestamp("created_at").toInstant());
    }

    private List<CalendarExceptionResponse> exceptions(long versionId) {
        return jdbc.query("""
                SELECT * FROM business_calendar_exception WHERE version_id=? ORDER BY exception_date, id
                """, (rs, row) -> mapException(rs), versionId);
    }

    private Map<LocalDate, CalendarExceptionResponse> exceptionsByDate(long versionId) {
        return exceptions(versionId).stream().collect(Collectors.toMap(CalendarExceptionResponse::date, item -> item));
    }

    private VersionRow draft(long calendarId) {
        return jdbc.query("SELECT * FROM business_calendar_version WHERE calendar_id=? AND status='DRAFT'",
                (rs, row) -> mapVersionRow(rs), calendarId).stream().findFirst().orElse(null);
    }

    private VersionRow requireDraft(long calendarId) {
        requireCalendar(calendarId);
        VersionRow result = draft(calendarId);
        if (result == null) throw new ApiException(HttpStatus.CONFLICT, "CALENDAR_DRAFT_REQUIRED",
                "Create a new draft before changing this calendar");
        return result;
    }

    private VersionRow latestPublished(long calendarId) {
        return jdbc.query("""
                SELECT * FROM business_calendar_version WHERE calendar_id=? AND status='PUBLISHED'
                ORDER BY version_number DESC LIMIT 1
                """, (rs, row) -> mapVersionRow(rs), calendarId).stream().findFirst().orElse(null);
    }

    private VersionRow effectiveVersion(long calendarId, LocalDate date) {
        return jdbc.query("""
                SELECT * FROM business_calendar_version
                WHERE calendar_id=? AND status='PUBLISHED' AND effective_from<=?
                ORDER BY effective_from DESC, version_number DESC LIMIT 1
                """, (rs, row) -> mapVersionRow(rs), calendarId, Date.valueOf(date)).stream().findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CALENDAR_VERSION_NOT_EFFECTIVE",
                        "No published business calendar version is effective on the requested date"));
    }

    private VersionRow requirePublishedVersion(long calendarId, int version) {
        return jdbc.query("""
                SELECT * FROM business_calendar_version WHERE calendar_id=? AND version_number=? AND status='PUBLISHED'
                """, (rs, row) -> mapVersionRow(rs), calendarId, version).stream().findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CALENDAR_VERSION_NOT_FOUND",
                        "Published business calendar version was not found"));
    }

    private CalendarVersionResponse mapVersionById(long id) {
        return jdbc.query("SELECT * FROM business_calendar_version WHERE id=?", (rs, row) -> mapVersion(rs), id)
                .stream().findFirst().orElseThrow();
    }

    private CalendarRow requireCalendar(long id) {
        return jdbc.query("SELECT * FROM business_calendar WHERE id=?", (rs, row) -> new CalendarRow(
                rs.getLong("id"), rs.getString("code"), rs.getString("name"), rs.getString("description"),
                rs.getString("time_zone"), rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant()), id).stream().findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "BUSINESS_CALENDAR_NOT_FOUND",
                        "Business calendar was not found"));
    }

    private Long insertVersion(long calendarId, int version, LocalDate effectiveFrom, Set<DayOfWeek> workingDays,
                               Long previousVersionId, String reason, String actor, Instant now) {
        return jdbc.queryForObject("""
                INSERT INTO business_calendar_version(calendar_id, version_number, status, effective_from,
                    working_days, previous_version_id, change_reason, created_by, created_at)
                VALUES (?, ?, 'DRAFT', ?, ?, ?, ?, ?, ?) RETURNING id
                """, Long.class, calendarId, version, Date.valueOf(effectiveFrom), encodeDays(workingDays),
                previousVersionId, reason, actor, Timestamp.from(now));
    }

    private Classification classify(IcsHolidayParser.ParsedHoliday holiday,
                                    Map<LocalDate, CalendarExceptionResponse> existing,
                                    Map<LocalDate, IcsHolidayParser.ParsedHoliday> seen) {
        if (holiday.error() != null) return new Classification("INVALID", holiday.error());
        IcsHolidayParser.ParsedHoliday earlier = seen.get(holiday.date());
        if (earlier != null) {
            boolean same = Objects.equals(earlier.name(), holiday.name());
            return new Classification(same ? "DUPLICATE" : "INVALID",
                    same ? "Duplicate date in the uploaded file" : "Uploaded file has different holidays on this date");
        }
        CalendarExceptionResponse current = existing.get(holiday.date());
        if (current == null) return new Classification("NEW", null);
        boolean same = current.type() == ExceptionType.PUBLIC_HOLIDAY && Objects.equals(current.name(), holiday.name());
        return new Classification(same ? "DUPLICATE" : "CONFLICT",
                same ? "Holiday already exists in the draft" : "Date already has a different calendar exception");
    }

    private long insertImportedException(long versionId, long importId, ImportItemResponse item,
                                         String actor, Instant now) {
        return jdbc.queryForObject("""
                INSERT INTO business_calendar_exception(version_id, exception_date, name, exception_type,
                    working_day, notes, source_uid, import_id, created_by, created_at)
                VALUES (?, ?, ?, 'PUBLIC_HOLIDAY', FALSE, ?, ?, ?, ?, ?) RETURNING id
                """, Long.class, versionId, Date.valueOf(item.date()), item.name(), item.description(),
                item.eventUid(), importId, actor, Timestamp.from(now));
    }

    private void updateImportItem(long id, String result, Long exceptionId, String message) {
        jdbc.update("""
                UPDATE business_calendar_import_item SET result=?, imported_exception_id=?, message=? WHERE id=?
                """, result, exceptionId, message, id);
    }

    private ImportRow requireImport(long calendarId, long importId) {
        return jdbc.query("""
                SELECT id, calendar_id, version_id, status FROM business_calendar_import WHERE id=? AND calendar_id=?
                """, (rs, row) -> new ImportRow(rs.getLong("id"), rs.getLong("calendar_id"),
                rs.getLong("version_id"), rs.getString("status")), importId, calendarId).stream().findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ICS_IMPORT_NOT_FOUND",
                        "ICS import was not found"));
    }

    private ImportPreviewResponse getImport(long calendarId, long importId) {
        return jdbc.query("""
                SELECT i.*, v.version_number FROM business_calendar_import i
                JOIN business_calendar_version v ON v.id=i.version_id
                WHERE i.id=? AND i.calendar_id=?
                """, (rs, row) -> new ImportPreviewResponse(rs.getLong("id"), rs.getLong("calendar_id"),
                rs.getInt("version_number"), rs.getString("original_filename"), rs.getString("file_sha256"),
                rs.getLong("file_size"), rs.getString("source_name"), rs.getString("source_url"),
                rs.getString("status"), rs.getInt("event_count"), rs.getInt("new_count"),
                rs.getInt("duplicate_count"), rs.getInt("conflict_count"), rs.getInt("invalid_count"),
                rs.getString("uploaded_by"), rs.getTimestamp("uploaded_at").toInstant(),
                rs.getString("confirmed_by"), instant(rs, "confirmed_at"), importItems(importId)), importId, calendarId)
                .stream().findFirst().orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                        "ICS_IMPORT_NOT_FOUND", "ICS import was not found"));
    }

    private List<ImportItemResponse> importItems(long importId) {
        return jdbc.query("""
                SELECT * FROM business_calendar_import_item WHERE import_id=? ORDER BY event_date NULLS LAST, id
                """, (rs, row) -> new ImportItemResponse(rs.getLong("id"), rs.getString("event_uid"),
                rs.getObject("event_date", LocalDate.class), rs.getString("name"), rs.getString("description"),
                rs.getString("result"), rs.getString("message"), nullableLong(rs, "imported_exception_id")), importId);
    }

    private void validateFile(MultipartFile file) {
        if (file.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "ICS_FILE_EMPTY", "Choose a non-empty ICS file");
        if (file.getSize() > MAX_FILE_SIZE) throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE,
                "ICS_FILE_TOO_LARGE", "ICS file must not exceed 5 MiB");
        String filename = file.getOriginalFilename();
        if (filename == null || !filename.toLowerCase().endsWith(".ics")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ICS_FILE_TYPE_INVALID", "Only .ics files are accepted");
        }
    }

    private void touch(long calendarId, String actor, Instant now) {
        jdbc.update("UPDATE business_calendar SET updated_by=?, updated_at=? WHERE id=?",
                actor, Timestamp.from(now), calendarId);
    }

    private void audit(long calendarId, Long versionId, String action, String actor, Map<String, ?> details) {
        try {
            jdbc.update("""
                    INSERT INTO business_calendar_audit(calendar_id, version_id, action, actor, occurred_at, details)
                    VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb))
                    """, calendarId, versionId, action, actor, Timestamp.from(clock.instant()),
                    objectMapper.writeValueAsString(details));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not serialize calendar audit details", exception);
        }
    }

    private Map<String, Object> readDetails(String value) {
        try {
            return objectMapper.readValue(value, new TypeReference<>() { });
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Stored calendar audit details are invalid", exception);
        }
    }

    private static String summary(String action) {
        return switch (action) {
            case "CALENDAR_CREATED" -> "Business calendar created";
            case "DRAFT_CREATED" -> "Calendar draft created";
            case "DRAFT_UPDATED" -> "Draft settings updated";
            case "EXCEPTION_ADDED" -> "Calendar exception added";
            case "EXCEPTION_REMOVED" -> "Calendar exception removed";
            case "ICS_IMPORT_PREVIEWED" -> "ICS import preview created";
            case "ICS_IMPORT_CONFIRMED" -> "ICS import confirmed";
            case "VERSION_PUBLISHED" -> "Calendar version published";
            default -> "Business calendar changed";
        };
    }

    private static String encodeDays(Set<DayOfWeek> days) {
        return days.stream().sorted(Comparator.comparingInt(DayOfWeek::getValue)).map(Enum::name)
                .collect(Collectors.joining(","));
    }

    private static List<String> orderedDays(Set<DayOfWeek> days) {
        return days.stream().sorted(Comparator.comparingInt(DayOfWeek::getValue)).map(Enum::name).toList();
    }

    private static Set<DayOfWeek> decodeDays(String value) {
        EnumSet<DayOfWeek> result = EnumSet.noneOf(DayOfWeek.class);
        if (value != null && !value.isBlank()) {
            for (String day : value.split(",")) result.add(DayOfWeek.valueOf(day));
        }
        return result;
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static String safeFilename(String filename) {
        String value = filename == null ? "holidays.ics" : filename.replace('\\', '/');
        value = value.substring(value.lastIndexOf('/') + 1);
        return truncate(value, 255);
    }

    private static String truncate(String value, int length) {
        return value == null || value.length() <= length ? value : value.substring(0, length);
    }

    private static String blankToNull(String value) { return value == null || value.isBlank() ? null : value.trim(); }
    private static Long nullableLong(ResultSet rs, String column) throws SQLException { long v = rs.getLong(column); return rs.wasNull() ? null : v; }
    private static Integer nullableInteger(ResultSet rs, String column) throws SQLException { int v = rs.getInt(column); return rs.wasNull() ? null : v; }
    private static Instant instant(ResultSet rs, String column) throws SQLException { Timestamp v = rs.getTimestamp(column); return v == null ? null : v.toInstant(); }

    private record CalendarRow(long id, String code, String name, String description, String timeZone,
                               Instant createdAt, Instant updatedAt) { }
    private record VersionRow(long id, long calendarId, int version, CalendarVersionStatus status,
                              LocalDate effectiveFrom, Set<DayOfWeek> workingDays) { }
    private record ImportRow(long id, long calendarId, long versionId, String status) { }
    private record Classification(String result, String message) { }
}
