package com.uobkh.pif.bedrocktest;

import com.uobkh.pif.intake.EmailParser;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.util.Date;
import java.util.Properties;
import java.util.UUID;

/**
 * Packages a pasted email body as the MIME that Microsoft Graph returns for a received message
 * ({@code GET /users/{mailbox}/messages/{id}/$value}), which live intake will parse: Exchange Online delivers mail
 * composed in Outlook as {@code multipart/alternative} with a plain-text and an HTML part, UTF-8 and
 * quoted-printable. The message is marked synthetic and carries no Authentication-Results header.
 */
final class GraphMimeMessage {
    static final String SYNTHETIC_HEADER = "X-PIF-Bedrock-Test";
    private static final Session SESSION = Session.getInstance(new Properties());

    enum Format { TEXT, HTML }

    private GraphMimeMessage() { }

    static byte[] build(String from, String mailbox, String subject, String body, Format format, Instant sent) {
        try {
            String html = format == Format.HTML ? body : html(body);
            String text = format == Format.HTML ? EmailParser.htmlToText(body) : body;

            MimeBodyPart plainPart = new MimeBodyPart();
            plainPart.setText(text, "utf-8", "plain");
            plainPart.setHeader("Content-Transfer-Encoding", "quoted-printable");
            MimeBodyPart htmlPart = new MimeBodyPart();
            htmlPart.setText(html, "utf-8", "html");
            htmlPart.setHeader("Content-Transfer-Encoding", "quoted-printable");
            MimeMultipart alternative = new MimeMultipart("alternative");
            alternative.addBodyPart(plainPart);
            alternative.addBodyPart(htmlPart);

            MimeMessage message = new MimeMessage(SESSION);
            message.setFrom(new InternetAddress(from, true));
            message.setRecipient(Message.RecipientType.TO, new InternetAddress(mailbox, true));
            message.setSubject(subject, "utf-8");
            message.setSentDate(Date.from(sent));
            message.setContent(alternative);
            message.setHeader("Content-Language", "en-US");
            message.setHeader("X-MS-Has-Attach", "");
            message.setHeader("X-MS-TNEF-Correlator", "");
            message.setHeader(SYNTHETIC_HEADER, "synthetic; built from pasted text, not a received email");
            message.saveChanges();
            // After saveChanges, which would otherwise replace it with one naming this host.
            message.setHeader("Message-ID", "<" + UUID.randomUUID() + "@pif-bedrock-test.invalid>");

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            message.writeTo(out);
            return out.toByteArray();
        } catch (MessagingException | IOException exception) {
            throw new IllegalArgumentException("The email could not be packaged: " + exception.getMessage(), exception);
        }
    }

    /** Plain text as Outlook's HTML body for it: escaped, one line per row, tabs kept for pasted tables. */
    static String html(String text) {
        String escaped = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
                .replace("\r\n", "\n").replace("\n", "<br>\n");
        return "<html><head><meta http-equiv=\"Content-Type\" content=\"text/html; charset=utf-8\"></head><body>"
                + "<div style=\"font-family:Aptos,Calibri,sans-serif;font-size:11pt\">" + escaped + "</div></body></html>";
    }
}
