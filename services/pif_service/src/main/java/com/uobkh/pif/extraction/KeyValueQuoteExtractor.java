package com.uobkh.pif.extraction;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Rule-based stand-in for the AI extractor. It reads the issuer's key/value list or a pasted quote table
 * ({@code Label: value} or {@code Label<TAB>value}) as {@link Source#PASTED_QUOTE}, then fills a few fields from
 * the TR's own wording (currency, size, tenor, product, spot references) as {@link Source#FREE_TEXT}, which the
 * review screen highlights for checking.
 */
@Component
public class KeyValueQuoteExtractor implements OrderExtractor {
    private static final Pattern KEY_VALUE = Pattern.compile("^\\s*([A-Za-z][^:\\t]{0,60}?)\\s*(?::|\\t+)\\s*(\\S.*)$");
    private static final Pattern UNDERLYING = Pattern.compile("^underlying\\s*\\d*$");
    private static final Pattern TICKER = Pattern.compile(
            "^([A-Z0-9][A-Z0-9.]{0,11}(?:\\s(?:US|HK|SP|JP|LN|GY|FP|AU|CN|KS|TT|SS|SZ|CH|IM|NA))?)\\b\\s*[-–]?\\s*(.*)$");
    private static final Pattern SIDE = Pattern.compile("^\\s*(buy|sell)\\s*$", Pattern.CASE_INSENSITIVE);
    private static final String CURRENCIES = "USD|SGD|HKD|EUR|AUD|GBP|CNH|CNY|JPY|CHF|NZD|CAD";
    private static final Pattern AMOUNT = Pattern.compile(
            "\\b(" + CURRENCIES + ")\\s?(\\d[\\d,]*(?:\\.\\d+)?)\\s?([kKmM](?![A-Za-z]))?");
    private static final Pattern CURRENCY = Pattern.compile("\\b(" + CURRENCIES + ")\\b");
    private static final Pattern TENOR = Pattern.compile(
            "\\b(\\d{1,2})\\s?(m|mth|mths|month|months|y|yr|year|years)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern PRODUCT = Pattern.compile(
            "\\b(FCN|SDFCN|ELN|CLN|FRN|BEN|DCN|ACCUMULATOR|DECUMULATOR|AUTOCALLABLE)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern ACCOUNT = Pattern.compile(
            "\\b(?:a\\s*[/_]?\\s*c|acct|account)(?:\\s*(?:no\\.?|number))?\\s*[:#.]?\\s*(\\d{6,8})\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern CLIENT_NAME = Pattern.compile(
            "\\b(?:client|for)\\s+([A-Z][a-z]+(?:\\s+[A-Z][a-z]+){1,3})");
    private static final Pattern FEE_REMARK = Pattern.compile(
            "\\b(upfront|bps|fee|fees|rebate|reoffer|re-offer|commission)\\b", Pattern.CASE_INSENSITIVE);

    @Override
    public Extraction extract(String subject, String body) {
        Map<String, ExtractedField> fields = new LinkedHashMap<>();
        List<String> underlyingLines = new ArrayList<>();
        List<String> freeLines = new ArrayList<>();
        if (subject != null) freeLines.add(subject);

        for (String line : body.split("\\R")) {
            Matcher keyValue = KEY_VALUE.matcher(line);
            if (keyValue.matches()) {
                String label = FieldCatalog.normalise(keyValue.group(1));
                String value = keyValue.group(2).strip();
                if (UNDERLYING.matcher(label).matches()) {
                    underlyingLines.add(value);
                    continue;
                }
                Optional<String> key = FieldCatalog.keyForLabel(label);
                if (key.isPresent()) {
                    fields.putIfAbsent(key.get(), new ExtractedField(value, Source.PASTED_QUOTE));
                    continue;
                }
            }
            Matcher side = SIDE.matcher(line);
            if (side.matches()) {
                fields.putIfAbsent("side", new ExtractedField(capitalise(side.group(1)), Source.PASTED_QUOTE));
                continue;
            }
            freeLines.add(line);
        }

        // A size like "USD 150,000" also gives the currency when the quote has no currency line.
        ExtractedField size = fields.get("size");
        if (size != null && !fields.containsKey("currency")) {
            Matcher currency = CURRENCY.matcher(size.value().toUpperCase(Locale.ROOT));
            if (currency.find()) fields.put("currency", new ExtractedField(currency.group(1), Source.PASTED_QUOTE));
        }

        String text = String.join("\n", freeLines);
        Matcher amount = AMOUNT.matcher(text);
        if (amount.find()) {
            fields.putIfAbsent("currency", new ExtractedField(amount.group(1), Source.FREE_TEXT));
            String number = Amounts.parse(amount.group(2) + (amount.group(3) == null ? "" : amount.group(3)))
                    .toPlainString();
            fields.putIfAbsent("size", new ExtractedField(number, Source.FREE_TEXT));
        }
        Matcher tenor = TENOR.matcher(text);
        if (tenor.find()) {
            String unit = tenor.group(2).toLowerCase(Locale.ROOT).startsWith("y") ? "Y" : "M";
            fields.putIfAbsent("tenor", new ExtractedField(tenor.group(1) + unit, Source.FREE_TEXT));
        }
        Matcher product = PRODUCT.matcher(text);
        if (product.find()) {
            fields.putIfAbsent("product", new ExtractedField(product.group(1).toUpperCase(Locale.ROOT), Source.FREE_TEXT));
        }

        List<ExtractedUnderlying> underlyings = underlyings(underlyingLines, freeLines);

        Set<String> accounts = new LinkedHashSet<>();
        Matcher account = ACCOUNT.matcher(subject + "\n" + body);
        while (account.find()) accounts.add(account.group(1));
        Set<String> names = new LinkedHashSet<>();
        Matcher name = CLIENT_NAME.matcher(text);
        while (name.find()) names.add(name.group(1));
        List<String> feeLines = freeLines.stream().skip(subject == null ? 0 : 1)
                .filter(line -> FEE_REMARK.matcher(line).find()).map(String::strip).toList();
        return new Extraction(fields, underlyings, List.copyOf(accounts), List.copyOf(names),
                feeLines.isEmpty() ? null : String.join("\n", feeLines));
    }

    /**
     * "FUTU US Futu Holdings Limited - ADR" is ticker "FUTU US", name "Futu Holdings Limited - ADR". The spot comes
     * from the TR's wording ("Spot ref FUTU 142.30, GOOGL 178.55"), matched on the ticker's first part.
     */
    private static List<ExtractedUnderlying> underlyings(List<String> lines, List<String> freeLines) {
        String spotText = String.join("\n", freeLines.stream()
                .filter(line -> line.toLowerCase(Locale.ROOT).contains("spot")).toList());
        List<ExtractedUnderlying> result = new ArrayList<>();
        for (String line : lines) {
            Matcher ticker = TICKER.matcher(line.strip());
            String symbol = ticker.matches() ? ticker.group(1) : line.strip();
            String name = ticker.matches() && !ticker.group(2).isBlank() ? ticker.group(2).strip() : null;
            String root = symbol.split("[\\s.]")[0];
            Matcher spot = Pattern.compile("\\b" + Pattern.quote(root) + "\\b(?:\\s+[A-Z]{2})?\\s*[:=@]?\\s*(\\d+(?:\\.\\d+)?)")
                    .matcher(spotText);
            // The spot is the TR's own wording, so the line is marked for checking when it has one.
            boolean found = spot.find();
            result.add(new ExtractedUnderlying(symbol, name, found ? spot.group(1) : null,
                    found ? Source.FREE_TEXT : Source.PASTED_QUOTE));
        }
        return result;
    }

    private static String capitalise(String word) {
        return word.substring(0, 1).toUpperCase(Locale.ROOT) + word.substring(1).toLowerCase(Locale.ROOT);
    }
}
