package com.projectinfinity.ae2statusui.logic;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.OptionalLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Keep and batch amounts as text. {@code perUnit} is the key's amount per unit: 1 for items, 1000 for fluids and
 * chemicals, which are typed and shown in buckets.
 */
public final class AmountText {
    private static final Pattern NUMBER = Pattern.compile(
            "(\\d{1,3}(?:,\\d{3})+|\\d*)(\\.\\d+)?\\s*([kKmMgG]?)\\s*([bB]?)");
    private static final String SUFFIXES = "kmgtpe";
    private static final BigDecimal THOUSAND = BigDecimal.valueOf(1000);
    private static final int MAX_LENGTH = 40;

    private AmountText() {
    }

    /**
     * The amount in the key's smallest unit (items, mB), at least 1; empty if the text is not such an amount. Items
     * must come out whole; fluids round up to the next mB.
     */
    public static OptionalLong parse(String text, long perUnit) {
        String t = text.trim();
        Matcher m = NUMBER.matcher(t);
        if (t.length() > MAX_LENGTH || !m.matches() || m.group(1).isEmpty() && m.group(2) == null
                || perUnit == 1 && !m.group(4).isEmpty()) {
            return OptionalLong.empty();
        }
        String whole = m.group(1).replace(",", "");
        BigDecimal value = new BigDecimal((whole.isEmpty() ? "0" : whole) + (m.group(2) == null ? "" : m.group(2)));
        if (!m.group(3).isEmpty()) {
            value = value.multiply(THOUSAND.pow(SUFFIXES.indexOf(Character.toLowerCase(m.group(3).charAt(0))) + 1));
        }
        value = value.multiply(BigDecimal.valueOf(perUnit));
        BigDecimal rounded = value.setScale(0, RoundingMode.CEILING);
        if (perUnit == 1 && rounded.compareTo(value) != 0 || rounded.signum() <= 0
                || rounded.compareTo(BigDecimal.valueOf(Long.MAX_VALUE)) > 0) {
            return OptionalLong.empty();
        }
        return OptionalLong.of(rounded.longValue());
    }

    /** Short form for the list: "8.2k", "1m", "30kB". Cut off, never rounded up. */
    public static String format(long amount, long perUnit) {
        BigDecimal value = units(amount, perUnit);
        int step = 0;
        while (value.compareTo(THOUSAND) >= 0 && step < SUFFIXES.length()) {
            value = value.movePointLeft(3);
            step++;
        }
        int places = value.compareTo(BigDecimal.valueOf(100)) >= 0 ? 0
                : step > 0 || value.compareTo(BigDecimal.TEN) >= 0 ? 1 : 3;
        return plain(value.setScale(places, RoundingMode.DOWN))
                + (step > 0 ? String.valueOf(SUFFIXES.charAt(step - 1)) : "") + (perUnit > 1 ? "B" : "");
    }

    /** Exact form for an edit field: parses back to the same amount. */
    public static String edit(long amount, long perUnit) {
        BigDecimal value = units(amount, perUnit);
        for (int step = 3; step > 0; step--) {
            BigDecimal shifted = value.movePointLeft(3 * step);
            if (shifted.compareTo(BigDecimal.ONE) >= 0 && shifted.stripTrailingZeros().scale() <= 1) {
                return plain(shifted) + SUFFIXES.charAt(step - 1);
            }
        }
        return plain(value);
    }

    private static BigDecimal units(long amount, long perUnit) {
        // Three places are exact for the units of 1000 that fluids and chemicals have.
        return BigDecimal.valueOf(amount).divide(BigDecimal.valueOf(perUnit), 3, RoundingMode.DOWN);
    }

    private static String plain(BigDecimal value) {
        return value.signum() == 0 ? "0" : value.stripTrailingZeros().toPlainString();
    }
}
