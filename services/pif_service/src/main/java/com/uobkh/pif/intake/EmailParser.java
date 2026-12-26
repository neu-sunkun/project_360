package com.uobkh.pif.intake;

import jakarta.mail.Address;
import jakarta.mail.BodyPart;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.springframework.stereotype.Component;

import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultStyledDocument;
import javax.swing.text.rtf.RTFEditorKit;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

/** Reads the raw MIME of an inbound email. Plain text is preferred; an HTML-only body is reduced to text. */
@Component
public class EmailParser {
    private static final Session SESSION = Session.getInstance(new Properties());

    private final Clock clock;

    public EmailParser(Clock clock) {
        this.clock = clock;
    }

    public InboundEmail parse(byte[] raw) {
        try {
            MimeMessage message = new MimeMessage(SESSION, new ByteArrayInputStream(raw));
            String messageId = message.getMessageID();
            if (messageId == null || messageId.isBlank()) messageId = "<sha256:" + sha256(raw) + ">";
            String from = first(message.getFrom());
            List<String> to = addresses(message.getRecipients(Message.RecipientType.TO));
            String[] auth = message.getHeader("Authentication-Results");
            String body = text(message);
            return new InboundEmail(messageId.strip(), from, to, message.getSubject(),
                    message.getSentDate() == null ? clock.instant() : message.getSentDate().toInstant(),
                    body == null ? "" : body.strip(), htmlBody(raw), auth == null ? List.of() : List.of(auth), raw);
        } catch (MessagingException | IOException exception) {
            throw new UnreadableEmailException("The email could not be read: " + exception.getMessage(), exception);
        }
    }

    private static String text(Part part) throws MessagingException, IOException {
        if (attachment(part)) return null;
        if (part.isMimeType("text/plain") && !Part.ATTACHMENT.equalsIgnoreCase(part.getDisposition())) {
            return part.getContent().toString();
        }
        if (part.isMimeType("multipart/*")) {
            Multipart multipart = (Multipart) part.getContent();
            String html = null;
            for (int i = 0; i < multipart.getCount(); i++) {
                BodyPart child = multipart.getBodyPart(i);
                if (attachment(child)) continue;
                if (child.isMimeType("text/html") && html == null) {
                    html = htmlToText(child.getContent().toString());
                    continue;
                }
                String text = text(child);
                if (text != null && !text.isBlank()) return text;
            }
            return html;
        }
        if (part.isMimeType("text/html")) return htmlToText(part.getContent().toString());
        return null;
    }

    private static boolean attachment(Part part) throws MessagingException {
        return Part.ATTACHMENT.equalsIgnoreCase(part.getDisposition()) || part.getFileName() != null;
    }

    /** Original HTML for display only. It is untrusted, excludes attachments, and must be isolated by the viewer. */
    public String htmlBody(byte[] raw) {
        try {
            return html(new MimeMessage(SESSION, new ByteArrayInputStream(raw)));
        } catch (MessagingException | IOException unreadable) {
            // A missing/unreadable HTML alternative must not prevent showing or extracting the plain-text body.
            return null;
        }
    }

    private static String html(Part part) throws MessagingException, IOException {
        if (attachment(part)) return null;
        if (part.isMimeType("text/html")) return part.getContent().toString();
        if (part.isMimeType("multipart/*")) {
            Multipart multipart = (Multipart) part.getContent();
            for (int i = 0; i < multipart.getCount(); i++) {
                String body = html(multipart.getBodyPart(i));
                if (body != null && !body.isBlank()) return body;
            }
        }
        return null;
    }

    /** Enough to keep the rows of a pasted quote table on separate lines with their cells tab-separated. */
    public static String htmlToText(String html) {
        String text = html.replaceAll("(?is)<head\\b[^>]*>.*?</head\\s*>", "")
                .replaceAll("(?is)<(script|style)[^>]*>.*?</\\1>", "")
                .replaceAll("(?i)<br\\s*/?>", "\n")
                .replaceAll("(?i)</(p|div|tr|li|h[1-6])>", "\n")
                .replaceAll("(?i)</t[dh]>", "\t")
                .replaceAll("<[^>]+>", "")
                .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'");
        return text.replaceAll("[ \\u00a0]+\t", "\t").replaceAll("\t+\n", "\n").replaceAll("\n{3,}", "\n\n");
    }

    /** Converts an Outlook rich-text body to the same plain text shape used for an HTML-only message. */
    public static String rtfToText(String rtf) {
        if (rtf == null || rtf.isBlank()) return null;
        String lines = rtf.replaceAll("\\\\(cell|row)(?![a-z])", "\\\\par");
        try {
            DefaultStyledDocument document = new DefaultStyledDocument();
            new RTFEditorKit().read(new ByteArrayInputStream(lines.getBytes(StandardCharsets.ISO_8859_1)), document, 0);
            return document.getText(0, document.getLength()).replace("\u00a0", " ")
                    .replaceAll("[ \t]+\n", "\n").replaceAll("\n{3,}", "\n\n").strip();
        } catch (IOException | BadLocationException | RuntimeException unreadable) {
            return null;
        }
    }

    private static String first(Address[] addresses) {
        List<String> all = addresses(addresses);
        return all.isEmpty() ? "" : all.getFirst();
    }

    private static List<String> addresses(Address[] addresses) {
        List<String> result = new ArrayList<>();
        if (addresses == null) return result;
        for (Address address : addresses) {
            if (address instanceof InternetAddress internet && internet.getAddress() != null) {
                result.add(internet.getAddress().strip().toLowerCase(Locale.ROOT));
            }
        }
        return result;
    }

    private static String sha256(byte[] raw) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    public static class UnreadableEmailException extends RuntimeException {
        UnreadableEmailException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    static byte[] utf8(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
