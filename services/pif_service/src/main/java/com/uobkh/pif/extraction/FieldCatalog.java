package com.uobkh.pif.extraction;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * The PIF order fields, in review-screen order, with the labels issuers and TRs use for them. Labels are matched
 * after {@link #normalise}: case, punctuation and spacing do not matter. Underlyings are not a field: they are a
 * list on the order ({@link OrderExtractor.ExtractedUnderlying}).
 *
 * <p>An internal field (prices that reveal the fee, the order side) appears only in the Products Desk email. The
 * data used to render a client's PIF never contains one, so a template that names it fails instead of leaking it.
 */
public final class FieldCatalog {
    public record Field(String key, String label, boolean internal, List<String> aliases) { }

    public static final List<Field> FIELDS = List.of(
            field("quoteId", "Quote ID", "quote id", "quote ref", "quote reference", "ref", "reference"),
            field("issuer", "Issuer", "issuer"),
            field("product", "Product", "product", "product name", "product type"),
            field("currency", "Currency", "currency", "ccy", "product currency"),
            field("tenor", "Tenor", "tenor", "tenor months", "maturity"),
            field("size", "Quoted size", "size", "quoted size", "notional", "notional amount", "amount"),
            field("strike", "Strike", "strike", "strike price", "strike level"),
            field("coupon", "Coupon p.a.", "coupon", "coupon pa", "coupon p a", "coupon rate", "coupon per annum"),
            field("koType", "KO type", "knock out barrier type", "knock out type", "ko type", "ko barrier type"),
            field("koLevel", "KO level", "knock out barrier level", "knock out level", "ko level", "ko barrier",
                    "ko barrier level", "knock out barrier"),
            field("kiType", "KI type", "knock in barrier type", "knock in type", "ki type", "ki barrier type"),
            field("kiLevel", "KI level", "knock in barrier level", "knock in level", "ki level", "ki barrier",
                    "ki barrier level", "knock in barrier"),
            field("observationFrequency", "Observation freq.", "observation frequency", "observation frequency m",
                    "observation freq", "obs freq", "observation"),
            field("initialPriceBasis", "Initial price basis", "initial price basis", "initial price", "strike basis",
                    "initial fixing"),
            field("issuePrice", "Issue price", "issue price"),
            field("tradeDate", "Trade date", "trade date", "trade dated"),
            field("strikeDate", "Strike date", "strike date", "initial valuation date", "pricing date"),
            field("issueDate", "Issue date", "issue date", "settlement date", "payment date"),
            field("finalValuationDate", "Final valuation date", "final valuation date", "final fixing date",
                    "final observation date"),
            field("maturityDate", "Maturity date", "maturity date", "redemption date"),
            field("effectiveDateOffset", "Effective date offset", "effective date offset", "settlement offset",
                    "settlement lag", "issue date offset"),
            internal("side", "Side", "side", "direction", "buy sell", "buy or sell"),
            internal("reofferPrice", "Reoffer price", "ib reoffer", "reoffer", "reoffer price", "ib re offer"),
            internal("clientPrice", "Client price", "client price"));

    private static final Map<String, String> BY_ALIAS = new LinkedHashMap<>();

    static {
        for (Field field : FIELDS) {
            for (String alias : field.aliases()) BY_ALIAS.put(normalise(alias), field.key());
        }
    }

    private FieldCatalog() { }

    public static Optional<String> keyForLabel(String label) {
        return Optional.ofNullable(BY_ALIAS.get(normalise(label)));
    }

    public static Optional<Field> field(String key) {
        return FIELDS.stream().filter(field -> field.key().equals(key)).findFirst();
    }

    public static boolean isField(String key) {
        return field(key).isPresent();
    }

    public static boolean isInternal(String key) {
        return field(key).map(Field::internal).orElse(false);
    }

    public static String normalise(String label) {
        return label.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").strip();
    }

    private static Field field(String key, String label, String... aliases) {
        return new Field(key, label, false, List.of(aliases));
    }

    private static Field internal(String key, String label, String... aliases) {
        return new Field(key, label, true, List.of(aliases));
    }
}
