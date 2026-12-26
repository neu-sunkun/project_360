package com.uobkh.pif.extraction;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads the number out of an amount as TRs and issuers write it: "USD 150,000", "300k", "1.5m". */
public final class Amounts {
    private static final Pattern NUMBER = Pattern.compile("(\\d[\\d,]*(?:\\.\\d+)?)\\s?([kKmM])?(?![A-Za-z])");

    private Amounts() { }

    /** The amount, or null when the text holds no number. */
    public static BigDecimal parse(String text) {
        if (text == null) return null;
        Matcher matcher = NUMBER.matcher(text);
        if (!matcher.find()) return null;
        BigDecimal value = new BigDecimal(matcher.group(1).replace(",", ""));
        String suffix = matcher.group(2);
        if (suffix != null) {
            value = value.multiply(BigDecimal.valueOf(suffix.toLowerCase(Locale.ROOT).equals("k") ? 1_000 : 1_000_000));
        }
        return value.stripTrailingZeros().scale() < 0 ? value.setScale(0) : value.stripTrailingZeros();
    }
}
