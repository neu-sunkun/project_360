package com.uobkh.pif.extraction;

import com.uobkh.pif.extraction.OrderExtractor.ExtractedField;
import com.uobkh.pif.extraction.OrderExtractor.ExtractedUnderlying;
import com.uobkh.pif.extraction.OrderExtractor.Extraction;
import com.uobkh.pif.extraction.OrderExtractor.Source;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

public class KeyValueQuoteExtractorTest {
    /** Synthetic, in the shape of the proposal's mock-up: a TR's note followed by the issuer's key/value list. */
    public static final String ORDER = """
            Hi team,

            Please place the below for my client Lim Wei Jie, a/c 1000123, USD 150,000.
            Spot ref FUTU 142.30, GOOGL 178.55.
            Client price 100%, reoffer 99.5 so 50bps upfront to us.

            IB reoffer: 99.5000%
            Client Price: 100.00%
            Buy
            Tenor: 6 Months
            Product Name: Autocallable Fixed Coupon Note
            Underlying 1: FUTU US Futu Holdings Limited - ADR
            Underlying 2: GOOGL US Alphabet Inc (Class A)
            Size: USD 150,000
            Issuer: SocGen
            Strike: 80.00%
            Issue Price: 100.00%
            Coupon %: 16.57%
            Knock Out Barrier Type: Period End
            Knock Out Barrier Level: 100.00%
            Knock In Barrier Type: European
            Knock In Barrier Level: 60.00%
            Observation Frequency (m): 1M
            """;

    private final KeyValueQuoteExtractor extractor = new KeyValueQuoteExtractor();

    @Test
    void readsTheIssuersKeyValueListAsPastedQuote() {
        Extraction extraction = extractor.extract("Order: FCN for Lim Wei Jie", ORDER);

        assertThat(extraction.fields())
                .containsEntry("issuer", quote("SocGen"))
                .containsEntry("product", quote("Autocallable Fixed Coupon Note"))
                .containsEntry("tenor", quote("6 Months"))
                .containsEntry("size", quote("USD 150,000"))
                .containsEntry("currency", quote("USD"))
                .containsEntry("strike", quote("80.00%"))
                .containsEntry("coupon", quote("16.57%"))
                .containsEntry("koType", quote("Period End"))
                .containsEntry("koLevel", quote("100.00%"))
                .containsEntry("kiType", quote("European"))
                .containsEntry("kiLevel", quote("60.00%"))
                .containsEntry("observationFrequency", quote("1M"))
                .containsEntry("issuePrice", quote("100.00%"))
                .containsEntry("reofferPrice", quote("99.5000%"))
                .containsEntry("clientPrice", quote("100.00%"))
                .containsEntry("side", quote("Buy"))
                .doesNotContainKey("underlyings");
        // The spot comes from the TR's wording, so those lines are marked for checking.
        assertThat(extraction.underlyings()).containsExactly(
                new ExtractedUnderlying("FUTU US", "Futu Holdings Limited - ADR", "142.30", Source.FREE_TEXT),
                new ExtractedUnderlying("GOOGL US", "Alphabet Inc (Class A)", "178.55", Source.FREE_TEXT));
        assertThat(extraction.accountNumbers()).containsExactly("1000123");
        assertThat(extraction.clientNames()).contains("Lim Wei Jie");
        assertThat(extraction.feeRemarks()).isEqualTo("Client price 100%, reoffer 99.5 so 50bps upfront to us.");
    }

    @Test
    void anUnderlyingWithoutASpotInTheEmailHasNone() {
        Extraction extraction = extractor.extract("order", "Underlying 1: 7709.HK CSOP SK Hynix Daily 2x\nIssuer: BNP");

        assertThat(extraction.underlyings()).containsExactly(
                new ExtractedUnderlying("7709.HK", "CSOP SK Hynix Daily 2x", null, Source.PASTED_QUOTE));
        assertThat(extraction.feeRemarks()).isNull();
    }

    @Test
    void fillsMissingTermsFromTheTrsOwnWordingAsFreeText() {
        Extraction extraction = extractor.extract("Pls book SGD FCN 12m",
                "Please book SGD 300k for acct no. 2000789.\nIssuer: UBS");

        assertThat(extraction.fields())
                .containsEntry("issuer", quote("UBS"))
                .containsEntry("currency", new ExtractedField("SGD", Source.FREE_TEXT))
                .containsEntry("size", new ExtractedField("300000", Source.FREE_TEXT))
                .containsEntry("tenor", new ExtractedField("12M", Source.FREE_TEXT))
                .containsEntry("product", new ExtractedField("FCN", Source.FREE_TEXT));
        assertThat(extraction.accountNumbers()).containsExactly("2000789");
    }

    @Test
    void readsTabSeparatedRowsOfAPastedTable() {
        Extraction extraction = extractor.extract("order", "Issuer\tBNP\nStrike\t75%\nUnknown Label\tx");

        assertThat(extraction.fields()).containsEntry("issuer", quote("BNP")).containsEntry("strike", quote("75%"))
                .doesNotContainKey("unknownLabel");
    }

    private static ExtractedField quote(String value) {
        return new ExtractedField(value, Source.PASTED_QUOTE);
    }
}
