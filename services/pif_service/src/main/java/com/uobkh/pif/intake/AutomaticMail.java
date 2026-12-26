package com.uobkh.pif.intake;

import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;

import java.io.ByteArrayInputStream;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.function.Function;

/**
 * Recognises mail that no person wrote: out-of-office and rule replies, bounces, delivery and read reports, and bulk
 * mail. They can come from an allowed sender, so they are set aside before the sender check and never reach the
 * extractor (or Bedrock). Only standard markers are used (RFC 3834 Auto-Submitted, Precedence, multipart/report, the
 * null return path, mail-system senders, Outlook message classes), so an order a TR typed is never caught.
 */
public final class AutomaticMail {
    private static final Session SESSION = Session.getInstance(new Properties());
    private static final Set<String> BULK_PRECEDENCE = Set.of("bulk", "junk", "list", "auto_reply");
    private static final Set<String> SYSTEM_SENDERS = Set.of("mailer-daemon", "postmaster");

    private AutomaticMail() { }

    /** Why the MIME email is automatic, or null when it reads as written by a person. */
    public static String reason(byte[] raw) {
        try {
            MimeMessage message = new MimeMessage(SESSION, new ByteArrayInputStream(raw));
            String contentType = message.getContentType();
            return reason(name -> header(message, name),
                    contentType != null && contentType.toLowerCase(Locale.ROOT).startsWith("multipart/report"));
        } catch (MessagingException unreadable) {
            // An email that cannot be read is the parser's to reject, not this check's.
            return null;
        }
    }

    /**
     * The same rules for an Outlook .msg: its transport headers (absent for mail saved before sending) and its
     * message class, where Outlook marks replies from rules and out-of-office (IPM.Note.Rules.*) and reports (REPORT.*).
     */
    public static String reason(String[] transportHeaders, String messageClass) {
        String type = messageClass == null ? "" : messageClass.strip().toUpperCase(Locale.ROOT);
        if (type.startsWith("REPORT.")) return "A delivery or read report (" + messageClass.strip() + ").";
        if (type.startsWith("IPM.NOTE.RULES.")) return "An automatic reply (" + messageClass.strip() + ").";
        return reason(name -> header(transportHeaders, name), headerReport(transportHeaders));
    }

    private static String reason(Function<String, String> header, boolean report) {
        String submitted = header.apply("Auto-Submitted");
        if (submitted != null && !submitted.isBlank() && !submitted.strip().toLowerCase(Locale.ROOT).startsWith("no")) {
            return "Marked as sent automatically (Auto-Submitted: " + clip(submitted) + ").";
        }
        String precedence = header.apply("Precedence");
        if (precedence != null && BULK_PRECEDENCE.contains(precedence.strip().toLowerCase(Locale.ROOT))) {
            return "Bulk or automatic mail (Precedence: " + clip(precedence) + ").";
        }
        if (header.apply("X-Autoreply") != null || header.apply("X-Autorespond") != null) {
            return "An automatic reply.";
        }
        if (report) return "A delivery or read report.";
        String returnPath = header.apply("Return-Path");
        if (returnPath != null && returnPath.replaceAll("\\s", "").equals("<>")) {
            return "Sent with an empty return path, as bounces and notifications are.";
        }
        String from = header.apply("From");
        String local = from == null ? "" : localPart(from);
        if (SYSTEM_SENDERS.contains(local) || local.startsWith("microsoftexchange")) {
            return "Sent by a mail system (" + local + ").";
        }
        return null;
    }

    private static String header(MimeMessage message, String name) {
        try {
            String[] values = message.getHeader(name);
            return values == null || values.length == 0 ? null : values[0];
        } catch (MessagingException unreadable) {
            return null;
        }
    }

    /** The first value of a header in raw header lines, continuation lines joined. */
    private static String header(String[] lines, String name) {
        if (lines == null) return null;
        for (String block : lines) {
            if (block == null) continue;
            String[] split = block.replace("\r\n", "\n").split("\n");
            for (int i = 0; i < split.length; i++) {
                if (!split[i].regionMatches(true, 0, name + ":", 0, name.length() + 1)) continue;
                StringBuilder value = new StringBuilder(split[i].substring(name.length() + 1).strip());
                while (i + 1 < split.length && !split[i + 1].isEmpty() && Character.isWhitespace(split[i + 1].charAt(0))) {
                    value.append(' ').append(split[++i].strip());
                }
                return value.toString();
            }
        }
        return null;
    }

    private static boolean headerReport(String[] lines) {
        String type = header(lines, "Content-Type");
        return type != null && type.toLowerCase(Locale.ROOT).startsWith("multipart/report");
    }

    private static String localPart(String from) {
        String address = from.contains("<") && from.contains(">")
                ? from.substring(from.lastIndexOf('<') + 1, from.lastIndexOf('>')) : from;
        int at = address.indexOf('@');
        return (at < 0 ? address : address.substring(0, at)).strip().toLowerCase(Locale.ROOT);
    }

    private static String clip(String value) {
        String stripped = value.strip();
        return stripped.length() <= 40 ? stripped : stripped.substring(0, 40) + "…";
    }
}
