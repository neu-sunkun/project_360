package com.uobkh.pif.extraction;

import java.util.List;
import java.util.Map;

/**
 * Reads order details from the text of an order email. The skeleton uses {@link KeyValueQuoteExtractor}; an
 * AI-based extractor (Amazon Bedrock) replaces it later behind this interface.
 */
public interface OrderExtractor {
    Extraction extract(String subject, String body);

    /** Where a value came from, shown on the review screen so the person verifying knows what to check. */
    // MODEL: read by Bedrock from the email (mailbox intake); the verifier checks it like free text.
    enum Source { PASTED_QUOTE, FREE_TEXT, EDITED, MODEL }

    record ExtractedField(String value, Source source) { }

    /** An underlying and its initial spot reference price; {@code spot} is null when the email gives none. */
    record ExtractedUnderlying(String ticker, String name, String spot, Source source) { }

    /**
     * @param fields         by {@link FieldCatalog} key; absent keys were not found
     * @param underlyings    in the order the quote lists them
     * @param accountNumbers client account numbers named in the email, in order of appearance
     * @param clientNames    names the email gives for clients, used only when no account number is given
     * @param feeRemarks     the TR's own lines about fees, upfront or reoffer, for the Products Desk only; null if none
     */
    record Extraction(Map<String, ExtractedField> fields, List<ExtractedUnderlying> underlyings,
                      List<String> accountNumbers, List<String> clientNames, String feeRemarks) { }
}
