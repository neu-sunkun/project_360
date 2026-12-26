package com.uobkh.caseapi.businesscalendar;

import net.fortuna.ical4j.data.CalendarBuilder;
import net.fortuna.ical4j.data.ParserException;
import net.fortuna.ical4j.model.Property;
import net.fortuna.ical4j.model.component.VEvent;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.Temporal;
import java.util.ArrayList;
import java.util.List;

@Component
final class IcsHolidayParser {
    private static final int MAX_DATES = 5_000;
    private static final int MAX_EVENT_SPAN_DAYS = 31;

    List<ParsedHoliday> parse(byte[] content, ZoneId calendarZone) throws IOException, ParserException {
        var calendar = new CalendarBuilder().build(new ByteArrayInputStream(normalize(content)));
        List<VEvent> events = calendar.getComponents(net.fortuna.ical4j.model.Component.VEVENT);
        List<ParsedHoliday> holidays = new ArrayList<>();
        for (VEvent event : events) {
            String uid = event.getUid().map(Property::getValue).orElse(null);
            String name = value(event.getSummary());
            String description = value(event.getDescription());
            if (event.getProperty(Property.RRULE).isPresent()) {
                holidays.add(ParsedHoliday.invalid(uid, name, description,
                        "Recurring events are not imported; provide an ICS file with expanded holiday dates"));
                continue;
            }
            Temporal startTemporal = event.getStartDate().map(property -> property.getDate()).orElse(null);
            if (startTemporal == null) {
                holidays.add(ParsedHoliday.invalid(uid, name, description, "Event has no DTSTART"));
                continue;
            }
            if (name == null || name.isBlank()) {
                holidays.add(ParsedHoliday.invalid(uid, null, description, "Event has no SUMMARY"));
                continue;
            }
            LocalDate start = toDate(startTemporal, calendarZone);
            LocalDate exclusiveEnd = event.getEndDate().map(property -> toDate(property.getDate(), calendarZone))
                    .orElse(start.plusDays(1));
            if (!exclusiveEnd.isAfter(start)) exclusiveEnd = start.plusDays(1);
            long span = exclusiveEnd.toEpochDay() - start.toEpochDay();
            if (span > MAX_EVENT_SPAN_DAYS) {
                holidays.add(ParsedHoliday.invalid(uid, name, description,
                        "Event spans more than " + MAX_EVENT_SPAN_DAYS + " days"));
                continue;
            }
            for (LocalDate date = start; date.isBefore(exclusiveEnd); date = date.plusDays(1)) {
                if (holidays.size() >= MAX_DATES) {
                    throw new IllegalArgumentException("ICS file contains more than " + MAX_DATES + " holiday dates");
                }
                holidays.add(new ParsedHoliday(uid, date, name, description, null));
            }
        }
        return holidays;
    }

    /**
     * Some government-produced calendar downloads contain blank physical lines between components.
     * RFC 5545 does not define an empty content line, and strict parsers reject it as an invalid
     * property name. Removing only blank lines (and a possible UTF-8 BOM) preserves properties and
     * folded continuation lines while accepting these otherwise valid calendar exports.
     */
    private static byte[] normalize(byte[] content) {
        String text = new String(content, StandardCharsets.UTF_8);
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        StringBuilder normalized = new StringBuilder(text.length());
        for (String line : text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1)) {
            if (!line.isBlank()) normalized.append(line).append("\r\n");
        }
        return normalized.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String value(Property property) {
        return property == null ? null : property.getValue();
    }

    private static LocalDate toDate(Temporal temporal, ZoneId zone) {
        if (temporal instanceof LocalDate value) return value;
        if (temporal instanceof LocalDateTime value) return value.toLocalDate();
        if (temporal instanceof ZonedDateTime value) return value.withZoneSameInstant(zone).toLocalDate();
        if (temporal instanceof OffsetDateTime value) return value.atZoneSameInstant(zone).toLocalDate();
        if (temporal instanceof Instant value) return value.atZone(zone).toLocalDate();
        throw new IllegalArgumentException("Unsupported ICS date type: " + temporal.getClass().getSimpleName());
    }

    record ParsedHoliday(String uid, LocalDate date, String name, String description, String error) {
        static ParsedHoliday invalid(String uid, String name, String description, String error) {
            return new ParsedHoliday(uid, null, name, description, error);
        }
    }
}
