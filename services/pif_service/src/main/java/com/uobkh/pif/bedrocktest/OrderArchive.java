package com.uobkh.pif.bedrocktest;

import com.uobkh.pif.intake.AutomaticMail;
import com.uobkh.pif.intake.EmailParser;
import com.uobkh.pif.intake.InboundEmail;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.apache.poi.hsmf.MAPIMessage;
import org.apache.poi.hsmf.datatypes.AttachmentChunks;
import org.apache.poi.hsmf.datatypes.StringChunk;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PushbackInputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipInputStream;

/**
 * Reads the order emails out of an uploaded .zip, in memory (the root filesystem is read-only): {@code .eml} files are
 * MIME and go through {@link EmailParser}, as live intake will; {@code .msg} files are Outlook's and are read with
 * Apache POI, plain-text body first like the parser. Attachments are listed by name and never read. An entry that
 * cannot be used is kept, as skipped with the reason, so the run shows every file in the archive.
 */
final class OrderArchive {
    static final int MAX_BODY = 100_000;
    static final int MAX_HTML = 1_000_000;
    private static final Session SESSION = Session.getInstance(new Properties());
    // Explorer and older tools write names in the DOS code page; entries flagged UTF-8 are read as UTF-8 regardless.
    private static final Charset ZIP_NAMES = Charset.forName("Cp437");

    /** One file from the archive; skipReason is null for an email that can be extracted. */
    record Email(String fileName, String from, String subject, Instant sentAt, String textBody,
                 List<String> attachments, String skipReason, String htmlBody) {
        static Email skipped(String fileName, String reason) {
            return new Email(fileName, null, null, null, null, List.of(), reason, null);
        }
    }

    record Limits(int maxEmails, long maxEmailBytes) { }

    static class InvalidArchiveException extends RuntimeException {
        InvalidArchiveException(String message) {
            super(message);
        }
    }

    private OrderArchive() { }

    static List<Email> read(InputStream zip, Limits limits, EmailParser parser) {
        List<Email> emails = new ArrayList<>();
        try (PushbackInputStream in = new PushbackInputStream(zip, 2);
             ZipInputStream entries = new ZipInputStream(in, ZIP_NAMES)) {
            // ZipInputStream reads anything else as an empty archive; a zip starts with "PK".
            byte[] magic = in.readNBytes(2);
            if (magic.length < 2 || magic[0] != 'P' || magic[1] != 'K') {
                throw new InvalidArchiveException("The file is not a .zip archive.");
            }
            in.unread(magic);
            ZipEntry entry;
            while ((entry = entries.getNextEntry()) != null) {
                if (entry.isDirectory() || ignored(entry.getName())) continue;
                String name = clip(entry.getName());
                if (emails.size() >= limits.maxEmails()) {
                    throw new InvalidArchiveException("The archive has more than " + limits.maxEmails() + " files.");
                }
                String lower = name.toLowerCase(Locale.ROOT);
                if (!lower.endsWith(".eml") && !lower.endsWith(".msg")) {
                    emails.add(Email.skipped(name, "Not an .eml or .msg email file."));
                    continue;
                }
                // Read at most one byte past the limit, so a zip bomb is never inflated in full.
                byte[] content = entries.readNBytes((int) Math.min(Integer.MAX_VALUE - 8, limits.maxEmailBytes() + 1));
                if (content.length > limits.maxEmailBytes()) {
                    emails.add(Email.skipped(name, "Over the " + size(limits.maxEmailBytes()) + " limit."));
                    continue;
                }
                emails.add(lower.endsWith(".eml") ? eml(name, content, parser) : msg(name, content));
            }
        } catch (ZipException | IllegalArgumentException invalid) {
            throw new InvalidArchiveException("The file is not a readable .zip archive.");
        } catch (IOException unreadable) {
            throw new InvalidArchiveException("The archive could not be read.");
        }
        if (emails.isEmpty()) throw new InvalidArchiveException("The archive holds no files.");
        return emails;
    }

    static String size(long bytes) {
        return bytes >= 1024 * 1024 ? bytes / (1024 * 1024) + " MB" : bytes / 1024 + " KB";
    }

    /** Folders, macOS resource forks and hidden files are not part of the upload. */
    private static boolean ignored(String name) {
        String file = name.substring(name.lastIndexOf('/') + 1);
        return name.startsWith("__MACOSX/") || file.isEmpty() || file.startsWith(".") || file.startsWith("~$");
    }

    private static Email eml(String name, byte[] content, EmailParser parser) {
        InboundEmail email;
        try {
            email = parser.parse(content);
        } catch (EmailParser.UnreadableEmailException unreadable) {
            return Email.skipped(name, "The email could not be read.");
        }
        String automatic = AutomaticMail.reason(content);
        if (automatic != null) return Email.skipped(name, "Automatic mail, not sent to Bedrock: " + automatic);
        return checked(name, email.from(), email.subject(), email.receivedAt(), email.textBody(), mimeAttachments(content),
                parser.htmlBody(content));
    }

    private static Email msg(String name, byte[] content) {
        try {
            MAPIMessage message = new MAPIMessage(new ByteArrayInputStream(content));
            message.setReturnNullOnMissingChunk(true);
            message.guess7BitEncoding();
            String messageClass = message.getMainChunks().getMessageClass() == null ? null
                    : message.getMainChunks().getMessageClass().getValue();
            String automatic = AutomaticMail.reason(message.getHeaders(), messageClass);
            if (automatic != null) return Email.skipped(name, "Automatic mail, not sent to Bedrock: " + automatic);
            String body = message.getTextBody();
            String html = message.getHtmlBody();
            if (blank(body)) {
                body = blank(html) ? null : EmailParser.htmlToText(html);
            }
            if (blank(body)) body = rtfToText(message.getRtfBody());
            if (blank(body)) return Email.skipped(name, "The email has no plain-text, HTML or RTF body.");
            Calendar date = message.getMessageDate();
            return checked(name, sender(message), message.getSubject(), date == null ? null : date.toInstant(),
                    body.strip(), msgAttachments(message), html);
        } catch (Exception unreadable) {
            // POI signals a damaged file with assorted runtime exceptions as well as IOException.
            return Email.skipped(name, "The Outlook .msg file could not be read.");
        }
    }

    /**
     * Mail written in Outlook's rich-text format keeps only an RTF body. Its table cells and rows become line breaks,
     * so a pasted quote reads as Outlook's own plain-text version does: header lines, then values in the same order.
     */
    static String rtfToText(String rtf) { return EmailParser.rtfToText(rtf); }

    private static Email checked(String name, String from, String subject, Instant sentAt, String body,
                                 List<String> attachments, String html) {
        if (blank(body)) return Email.skipped(name, "The email has no text body.");
        if (body.length() > MAX_BODY) {
            return Email.skipped(name, "The body is over " + String.format("%,d", MAX_BODY) + " characters.");
        }
        // Never truncate markup into a misleading partial table. Fall back to the complete text for oversized HTML.
        String displayHtml = blank(html) || html.length() > MAX_HTML ? null : html;
        return new Email(name, clip(from), clip(subject), sentAt, body, attachments, null, displayHtml);
    }

    /** The display name, with the address from the transport headers when the .msg kept them. */
    private static String sender(MAPIMessage message) throws Exception {
        String display = message.getDisplayFrom();
        String[] headers = message.getHeaders();
        if (headers != null) {
            for (String header : headers) {
                if (header != null && header.regionMatches(true, 0, "From:", 0, 5)) return header.substring(5).strip();
            }
        }
        return display;
    }

    private static List<String> msgAttachments(MAPIMessage message) {
        List<String> names = new ArrayList<>();
        AttachmentChunks[] attachments = message.getAttachmentFiles();
        if (attachments == null) return names;
        for (AttachmentChunks attachment : attachments) {
            // Pictures in the body (signature logos) carry a content id; they are not attachments to the reader.
            if (attachment.getAttachContentId() != null && !attachment.isEmbeddedMessage()) continue;
            String file = first(attachment.getAttachLongFileName(), attachment.getAttachFileName(),
                    attachment.getAttachDisplayName());
            names.add((file == null ? "(unnamed)" : file) + (attachment.isEmbeddedMessage() ? " (email)" : ""));
        }
        return names;
    }

    private static List<String> mimeAttachments(byte[] content) {
        List<String> names = new ArrayList<>();
        try {
            collect(new MimeMessage(SESSION, new ByteArrayInputStream(content)), names, 0);
        } catch (Exception unreadable) {
            // The body was already read; a part that cannot be listed is left out of the names.
        }
        return names;
    }

    private static void collect(Part part, List<String> names, int depth) throws Exception {
        if (depth > 10) return;
        if (part.isMimeType("multipart/*")) {
            Multipart multipart = (Multipart) part.getContent();
            for (int i = 0; i < multipart.getCount(); i++) collect(multipart.getBodyPart(i), names, depth + 1);
        } else if (Part.ATTACHMENT.equalsIgnoreCase(part.getDisposition()) || part.getFileName() != null) {
            if (!Part.INLINE.equalsIgnoreCase(part.getDisposition()) || !part.isMimeType("image/*")) {
                names.add(part.getFileName() == null ? "(unnamed)" : part.getFileName());
            }
        }
    }

    private static String first(StringChunk... chunks) {
        for (StringChunk chunk : chunks) {
            if (chunk != null && !blank(chunk.getValue())) return chunk.getValue().strip();
        }
        return null;
    }

    private static String clip(String value) {
        if (value == null) return null;
        String stripped = value.strip();
        return stripped.length() <= 1000 ? stripped : stripped.substring(0, 1000);
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
