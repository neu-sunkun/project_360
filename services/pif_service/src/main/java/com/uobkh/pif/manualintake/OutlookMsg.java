package com.uobkh.pif.manualintake;

import com.uobkh.pif.common.ApiException;
import com.uobkh.pif.intake.EmailParser;
import org.apache.poi.hsmf.MAPIMessage;
import org.springframework.http.HttpStatus;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Turns an Outlook .msg into MIME for the normal intake gates. The internet headers Outlook kept (From, Exchange's
 * authentication stamps) are carried over as they were, so sender authentication judges the .msg exactly as it would
 * the original email; only the body structure is rebuilt from the .msg's plain-text and HTML bodies. A .msg that kept
 * no internet headers is refused: its sender cannot be checked.
 */
final class OutlookMsg {
    private static final byte[] OLE2 = {(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1};
    private static final Set<String> BODY_HEADERS = Set.of("content-type", "content-transfer-encoding", "mime-version");

    private OutlookMsg() { }

    static boolean is(byte[] bytes) {
        return bytes != null && bytes.length >= OLE2.length && Arrays.equals(bytes, 0, OLE2.length, OLE2, 0, OLE2.length);
    }

    static byte[] toMime(byte[] msg) {
        String[] headers;
        String text;
        String html;
        MAPIMessage message;
        String rtf;
        try {
            message = new MAPIMessage(new ByteArrayInputStream(msg));
            message.setReturnNullOnMissingChunk(true);
            message.guess7BitEncoding();
            headers = message.getHeaders();
            text = message.getTextBody();
            html = message.getHtmlBody();
            rtf = message.getRtfBody();
        } catch (Exception unreadable) {
            // POI signals a damaged file with assorted runtime exceptions as well as IOException.
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_EMAIL", "The Outlook .msg file could not be read");
        }
        if (headers == null || Arrays.stream(headers).allMatch(String::isBlank)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MSG_HEADERS_MISSING",
                    "The .msg kept no internet headers, so its sender cannot be checked; upload the .eml instead");
        }
        StringBuilder mime = new StringBuilder();
        boolean skipping = false;
        for (String line : headers) {
            if (line.isEmpty()) continue;
            boolean continuation = line.charAt(0) == ' ' || line.charAt(0) == '\t';
            if (!continuation) {
                int colon = line.indexOf(':');
                String name = colon < 0 ? "" : line.substring(0, colon).strip().toLowerCase(Locale.ROOT);
                skipping = BODY_HEADERS.contains(name);
            }
            if (!skipping) mime.append(line).append("\r\n");
        }
        mime.append("MIME-Version: 1.0\r\n");
        boolean hasHtml = html != null && !html.isBlank();
        String plain = text;
        if (plain == null || plain.isBlank()) {
            // A rich-text-only .msg has no plain or HTML alternative; keep the model input equivalent to batch.
            plain = hasHtml ? "" : EmailParser.rtfToText(rtf);
            if (plain == null) plain = "";
        }
        if (!hasHtml) {
            mime.append(part("text/plain", plain));
        } else {
            String boundary = "pif-msg-" + UUID.randomUUID();
            mime.append("Content-Type: multipart/alternative; boundary=\"").append(boundary).append("\"\r\n\r\n")
                    .append("--").append(boundary).append("\r\n").append(part("text/plain", plain))
                    .append("--").append(boundary).append("\r\n").append(part("text/html", html))
                    .append("--").append(boundary).append("--\r\n");
        }
        return mime.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String part(String type, String body) {
        return "Content-Type: " + type + "; charset=UTF-8\r\nContent-Transfer-Encoding: base64\r\n\r\n"
                + Base64.getMimeEncoder().encodeToString(body.getBytes(StandardCharsets.UTF_8)) + "\r\n";
    }
}
