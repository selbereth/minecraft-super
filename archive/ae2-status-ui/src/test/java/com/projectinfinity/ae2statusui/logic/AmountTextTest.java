package com.projectinfinity.ae2statusui.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.OptionalLong;
import org.junit.jupiter.api.Test;

class AmountTextTest {
    private static void items(long expected, String text) {
        assertEquals(OptionalLong.of(expected), AmountText.parse(text, 1), text);
    }

    private static void fluid(long expected, String text) {
        assertEquals(OptionalLong.of(expected), AmountText.parse(text, 1000), text);
    }

    private static void bad(String text, long perUnit) {
        assertEquals(OptionalLong.empty(), AmountText.parse(text, perUnit), text);
    }

    @Test
    void suffixesCommasAndDecimals() {
        items(64, "64");
        items(10_000, " 10,000 ");
        items(2_500, "2.5k");
        items(1_000_000, "1m");
        items(1_000_000_000, "1G");
        items(1_500, "1,500");
    }

    @Test
    void fluidsAreBucketsAndRoundUp() {
        fluid(30_000_000, "30k");
        fluid(100_000, "100B");
        fluid(30_000_000, "30kb");
        fluid(500, ".5");
        fluid(1, "0.0005");
        fluid(1_235, "1.2341");
    }

    @Test
    void badTextIsRejected() {
        for (String text : new String[] {"", "abc", "-1", "0", "0k", "1.5", "100b", "1,5", "1,00", "1e3", "k",
                ".", "1.", "9999999999g", "99999999999999999999"}) {
            bad(text, 1);
        }
        bad("-1", 1000);
        bad("0", 1000);
        bad("10000000000000000", 1000); // overflows only as mB
        bad("1".repeat(100), 1);
    }

    @Test
    void shortForm() {
        assertEquals("0", AmountText.format(0, 1));
        assertEquals("64", AmountText.format(64, 1));
        assertEquals("8.2k", AmountText.format(8_299, 1));
        assertEquals("10k", AmountText.format(10_000, 1));
        assertEquals("640k", AmountText.format(640_000, 1));
        assertEquals("1m", AmountText.format(1_000_000, 1));
        assertEquals("999k", AmountText.format(999_999, 1));
        assertEquals("30kB", AmountText.format(30_000_000, 1000));
        assertEquals("100B", AmountText.format(100_000, 1000));
        assertEquals("0.001B", AmountText.format(1, 1000));
    }

    @Test
    void editFormParsesBackToTheSameAmount() {
        assertEquals("10k", AmountText.edit(10_000, 1));
        assertEquals("2.5k", AmountText.edit(2_500, 1));
        assertEquals("10240", AmountText.edit(10_240, 1));
        assertEquals("30k", AmountText.edit(30_000_000, 1000));
        assertEquals("0.001", AmountText.edit(1, 1000));
        long[] amounts = {1, 7, 999, 1000, 1001, 16_777_216, 123_456_789, 1_000_000_000_000_000L, Long.MAX_VALUE};
        for (long perUnit : new long[] {1, 1000}) {
            for (long amount : amounts) {
                assertEquals(OptionalLong.of(amount), AmountText.parse(AmountText.edit(amount, perUnit), perUnit),
                        amount + " per " + perUnit);
            }
        }
    }
}
