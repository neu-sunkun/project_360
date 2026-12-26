package com.uobkh.pif.bedrocktest;

import com.uobkh.pif.intake.EmailParser;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Synthetic emails only: the business's sample orders never enter tests. */
class OrderArchiveTest {
    @Test
    void keepsOriginalHtmlSeparateFromTheBodyTextSentToBedrock() throws IOException {
        String html = "<table style=\"border-collapse:collapse\"><tr><th>Coupon</th><th>Strike</th></tr>"
                + "<tr><td>12%</td><td>80%</td></tr></table>";
        byte[] mime = GraphMimeMessage.build("sender@example.com", "orders@example.com", "Synthetic table", html,
                GraphMimeMessage.Format.HTML, Instant.parse("2026-10-30T02:00:00Z"));
        var email = read(Map.of("table.eml", mime)).getFirst();
        assertThat(email.htmlBody()).contains(html);
        assertThat(email.textBody()).contains("Coupon\tStrike", "12%\t80%").doesNotContain("<table", "style=");
        assertThat(read(Map.of("plain.eml", utf8(eml("Plain", "Body text")))).getFirst().htmlBody()).isNull();
    }

    @Test
    void retainsTheHtmlAlternativeFromAnOutlookMsgWithoutChangingItsPlainText() throws IOException {
        String html = "<table><tr><td>Coupon</td><td>12%</td></tr></table>";
        byte[] msg;
        try (var fs = new org.apache.poi.poifs.filesystem.POIFSFileSystem(); var out = new ByteArrayOutputStream()) {
            fs.getRoot().createDocument("__substg1.0_0037001F", new ByteArrayInputStream("Synthetic MSG\0".getBytes(StandardCharsets.UTF_16LE)));
            fs.getRoot().createDocument("__substg1.0_1000001F", new ByteArrayInputStream("Coupon: 12%\0".getBytes(StandardCharsets.UTF_16LE)));
            fs.getRoot().createDocument("__substg1.0_10130102", new ByteArrayInputStream(utf8(html)));
            fs.writeFilesystem(out);
            msg = out.toByteArray();
        }
        var email = read(Map.of("table.msg", msg)).getFirst();
        assertThat(email.skipReason()).isNull();
        assertThat(email.htmlBody()).isEqualTo(html);
        assertThat(email.textBody()).isEqualTo("Coupon: 12%");
    }

    private static final OrderArchive.Limits LIMITS = new OrderArchive.Limits(10, 64 * 1024);
    private final EmailParser parser = new EmailParser(Clock.fixed(Instant.parse("2026-10-30T02:00:00Z"), ZoneOffset.UTC));

    static String eml(String subject, String body) {
        return """
                From: TR One <tr.one@example.com>
                To: pif-orders@example.com
                Subject: %s
                Date: Thu, 29 Oct 2026 10:15:00 +0800
                Message-ID: <%s@example.com>
                MIME-Version: 1.0
                Content-Type: multipart/mixed; boundary="b1"

                --b1
                Content-Type: text/plain; charset=utf-8

                %s
                --b1
                Content-Type: application/pdf; name="term-sheet.pdf"
                Content-Disposition: attachment; filename="term-sheet.pdf"
                Content-Transfer-Encoding: base64

                JVBERi0xLjQK
                --b1--
                """.formatted(subject, Integer.toHexString(subject.hashCode()), body).replace("\n", "\r\n");
    }

    static byte[] zip(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (var entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue());
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }

    private List<OrderArchive.Email> read(Map<String, byte[]> entries) throws IOException {
        return OrderArchive.read(new ByteArrayInputStream(zip(entries)), LIMITS, parser);
    }

    @Test
    void readsEmlFilesWithTheirAttachmentNamesAndKeepsOtherFilesAsSkipped() throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("orders/", new byte[0]);
        entries.put("orders/order-1.eml", utf8(eml("FCN order", "Please book FCN on 700 HK, coupon 16.57% p.a.")));
        entries.put("orders/notes.txt", utf8("not an email"));
        entries.put("__MACOSX/orders/._order-1.eml", utf8("resource fork"));
        entries.put("orders/.DS_Store", utf8("finder"));

        List<OrderArchive.Email> emails = read(entries);

        assertThat(emails).extracting(OrderArchive.Email::fileName)
                .containsExactly("orders/order-1.eml", "orders/notes.txt");
        OrderArchive.Email order = emails.getFirst();
        assertThat(order.skipReason()).isNull();
        assertThat(order.from()).isEqualTo("tr.one@example.com");
        assertThat(order.subject()).isEqualTo("FCN order");
        assertThat(order.sentAt()).isEqualTo(Instant.parse("2026-10-29T02:15:00Z"));
        assertThat(order.textBody()).isEqualTo("Please book FCN on 700 HK, coupon 16.57% p.a.");
        assertThat(order.attachments()).containsExactly("term-sheet.pdf");
        assertThat(emails.get(1).skipReason()).contains(".eml or .msg");
    }

    @Test
    void skipsAutomaticMailWithoutSendingItOn() throws IOException {
        String outOfOffice = eml("Automatic reply: FCN order", "I am out of the office until Monday.")
                .replace("MIME-Version: 1.0", "Auto-Submitted: auto-replied\r\nMIME-Version: 1.0");

        List<OrderArchive.Email> emails = read(Map.of("ooo.eml", utf8(outOfOffice)));

        assertThat(emails).singleElement().satisfies(email -> {
            assertThat(email.skipReason()).startsWith("Automatic mail, not sent to Bedrock").contains("auto-replied");
            assertThat(email.textBody()).isNull();
        });
    }

    @Test
    void skipsAnUnreadableMsgAndAnOversizedFile() throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("broken.msg", utf8("this is not an OLE2 compound file"));
        entries.put("huge.eml", new byte[64 * 1024 + 1]);

        List<OrderArchive.Email> emails = read(entries);

        assertThat(emails).extracting(OrderArchive.Email::skipReason)
                .containsExactly("The Outlook .msg file could not be read.", "Over the 64 KB limit.");
    }

    @Test
    void readsAnRtfOnlyBodyWithTableCellsOnTheirOwnLines() {
        String rtf = "{\\rtf1\\ansi\\deff0{\\fonttbl{\\f0 Calibri;}}\\f0 Please book the below.\\par "
                + "\\trowd\\cellx2000\\cellx4000 Strike\\cell Coupon\\cell\\row "
                + "\\trowd\\cellx2000\\cellx4000 80.00%\\cell 16.57% p.a.\\cell\\row "
                + "Thanks, TR caf\\'e9\\par}";

        assertThat(OrderArchive.rtfToText(rtf))
                .isEqualTo("Please book the below.\nStrike\nCoupon\n\n80.00%\n16.57% p.a.\n\nThanks, TR café");
        assertThat(OrderArchive.rtfToText("  ")).isNull();
    }

    @Test
    void refusesWhatIsNotAZipTooManyFilesOrNothingAtAll() throws IOException {
        assertThatThrownBy(() -> OrderArchive.read(new ByteArrayInputStream(utf8("plain text")), LIMITS, parser))
                .isInstanceOf(OrderArchive.InvalidArchiveException.class);

        Map<String, byte[]> many = new LinkedHashMap<>();
        for (int i = 0; i < 11; i++) many.put("order-" + i + ".eml", utf8(eml("Order " + i, "body")));
        assertThatThrownBy(() -> read(many)).hasMessageContaining("more than 10 files");

        assertThatThrownBy(() -> read(Map.of("empty/", new byte[0]))).hasMessageContaining("no files");
    }

    static byte[] utf8(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
