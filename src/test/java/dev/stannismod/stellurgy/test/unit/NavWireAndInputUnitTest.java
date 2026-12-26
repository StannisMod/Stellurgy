package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.navigation.NavInputValidation;
import dev.stannismod.stellurgy.navigation.NavWireMap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The two numbering families of the navigation console's button panel, and the strict parser behind
 * its typed boxes — the wire map and the input law, pinned at unit tier because neither touches a
 * world.
 */
public class NavWireAndInputUnitTest {

    /**
     * INV-NVG-13: button tags and wire ids are independent numbering spaces whose overlap is a trap
     * (tag 6 is the label toggle, wire 6 is arm/disarm; tag 25 sends wire 3). The table is the whole
     * truth, so every row of it is pinned, including the rows that must be absent.
     */
    @Test
    @Pins("INV-NVG-13")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavWireMap#wireIdForButtonTag",
            at = "case 25: return OptionalInt.of(3);",
            replacedBy = "case 25: return OptionalInt.of(6);",
            fails = "widget tag 25 (Set target) must map to wire id 3 (NET_PICK)",
            on = "2026-12-23", verdict = "set-target-tag-maps-to-wire-3")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavWireMap#wireIdForButtonTag",
            note = "changed wireIdForButtonTag case 6 return value from 7 to 6 so the sky-labels tag arms the drive instead of toggling labels",
            fails = "java.lang.AssertionError: expected:<7> but was:<6>",
            on = "2026-12-25", verdict = "sky-labels-tag-6-maps-to-wire-7")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavWireMap#wireIdForButtonTag",
            note = "changed wireIdForButtonTag case 0 return value from wire 0 to wire 4",
            fails = "java.lang.AssertionError: expected:<0> but was:<4>",
            on = "2026-12-25", verdict = "copy-tag-0-maps-to-wire-0")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavWireMap#wireIdForButtonTag",
            note = "changed wireIdForButtonTag case 20 from OptionalInt.empty() to OptionalInt.of(3) so a local-only view button sends a packet",
            fails = "java.lang.AssertionError: local-only button tag 20 changes screen state and sends nothing",
            on = "2026-12-25", verdict = "local-only-tag-sends-packet")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavWireMap#wireIdForButtonTag",
            note = "changed wireIdForButtonTag default branch from OptionalInt.empty() to OptionalInt.of(3) so unknown tags send a packet",
            fails = "java.lang.AssertionError: unknown button tag 7 sends nothing",
            on = "2026-12-25", verdict = "unknown-tag-sends-packet")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavWireMap#inspectWireId",
            note = "changed inspectWireId return value from 8 to 5 (colliding with a button wire id and breaking the NET_INSPECT constant)",
            fails = "java.lang.AssertionError: the inspect wire id is the machine's NET_INSPECT constant expected:<8> but was:<5>",
            on = "2026-12-25", verdict = "inspect-wire-id-is-eight")
    public void wireIdMappingSeparatesGuiTagsFromWireIds() {
        assertEquals("widget tag 25 (Set target) must map to wire id 3 (NET_PICK)", 3,
                NavWireMap.wireIdForButtonTag(25).getAsInt());
        assertEquals(0, NavWireMap.wireIdForButtonTag(0).getAsInt());
        assertEquals(1, NavWireMap.wireIdForButtonTag(1).getAsInt());
        assertEquals(2, NavWireMap.wireIdForButtonTag(2).getAsInt());
        assertEquals(4, NavWireMap.wireIdForButtonTag(3).getAsInt());
        assertEquals(5, NavWireMap.wireIdForButtonTag(4).getAsInt());
        assertEquals(6, NavWireMap.wireIdForButtonTag(5).getAsInt());
        assertEquals(7, NavWireMap.wireIdForButtonTag(6).getAsInt());
        for (int localOnly = 20; localOnly <= 24; localOnly++) {
            assertFalse("local-only button tag " + localOnly + " changes screen state and sends nothing",
                    NavWireMap.wireIdForButtonTag(localOnly).isPresent());
        }
        int[] unknownTags = {7, 26, -1, 100};
        for (int tag : unknownTags) {
            assertFalse("unknown button tag " + tag + " sends nothing",
                    NavWireMap.wireIdForButtonTag(tag).isPresent());
        }
        int inspect = NavWireMap.inspectWireId();
        assertEquals("the inspect wire id is the machine's NET_INSPECT constant", 8, inspect);
        int[] everyTagTested = {0, 1, 2, 3, 4, 5, 6, 20, 21, 22, 23, 24, 25, 7, 26, -1, 100};
        for (int tag : everyTagTested) {
            OptionalInt wire = NavWireMap.wireIdForButtonTag(tag);
            if (wire.isPresent()) {
                assertTrue("the inspect wire id must stay outside the button table (tag " + tag
                        + " must not reach it)", wire.getAsInt() != inspect);
            }
        }
    }

    /**
     * INV-NVG-12: a typed sector or channel either parses exactly or is refused — absence, never a
     * coerced default, because a lenient zero would aim the ship at the galactic origin. The sweep's
     * oracle is the JDK's own definition of an exact decimal literal, built independently in the
     * try/catch below; the production decision under test is presence versus absence.
     */
    @Test
    @Pins("INV-NVG-12")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavInputValidation#parseLongStrict",
            at = "out = OptionalLong.of(Long.parseLong(raw.trim()));",
            replacedBy = "out = OptionalLong.of(0L);",
            fails = "strict sector parser must parse exact long literal 100",
            on = "2026-12-23", verdict = "sector-parser-returns-zero")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavInputValidation#parseLongStrict",
            note = "made parseLongStrict catch NumberFormatException into OptionalLong.of(-1L) instead of leaving absence",
            fails = "java.lang.AssertionError: refused input <12a> must yield absence, never a coerced value",
            on = "2026-12-25", verdict = "malformed-sector-coerced-to-minus-one")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavInputValidation#sectorErrorMask",
            note = "changed sectorErrorMask x failure bit from 1 to 2",
            fails = "java.lang.AssertionError: expected:<1> but was:<2>",
            on = "2026-12-25", verdict = "sector-mask-x-sets-bit-two")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavInputValidation#sectorErrorMask",
            note = "changed sectorErrorMask y failure bit from 2 to 4",
            fails = "java.lang.AssertionError: only the y box is wrong, so only its bit is set expected:<2> but was:<4>",
            on = "2026-12-25", verdict = "sector-mask-y-sets-bit-four")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavInputValidation#sectorErrorMask",
            note = "changed sectorErrorMask z failure bit from 4 to 1",
            fails = "java.lang.AssertionError: expected:<4> but was:<1>",
            on = "2026-12-25", verdict = "sector-mask-z-sets-bit-one")
    public void strictSectorParserNeverFallsBackToZero() {
        OptionalLong first = NavInputValidation.parseLongStrict("100");
        assertTrue("strict sector parser must parse exact long literal 100",
                first.isPresent() && first.getAsLong() == 100L);
        assertEquals(1000L, NavInputValidation.parseLongStrict("1000").getAsLong());
        assertEquals(0L, NavInputValidation.parseLongStrict("0").getAsLong());
        assertEquals(123L, NavInputValidation.parseLongStrict(" 123 ").getAsLong());
        assertEquals(5L, NavInputValidation.parseLongStrict("+5").getAsLong());
        assertEquals(Long.MAX_VALUE, NavInputValidation.parseLongStrict("9223372036854775807").getAsLong());
        assertEquals(Long.MIN_VALUE, NavInputValidation.parseLongStrict("-9223372036854775808").getAsLong());
        String[] refused = {"12a", "", "   ", null, "-", "+", "1 2", "0x10", "1.5", "1_000", "10.5", "1e3",
                "9223372036854775808", "-9223372036854775809"};
        for (String raw : refused) {
            assertFalse("refused input <" + raw + "> must yield absence, never a coerced value",
                    NavInputValidation.parseLongStrict(raw).isPresent());
        }
        assertEquals(0L, NavInputValidation.parseLongStrict("-0").getAsLong());
        assertEquals(0, NavInputValidation.sectorErrorMask("1", "2", "3"));
        assertEquals("only the y box is wrong, so only its bit is set", 2,
                NavInputValidation.sectorErrorMask("1", "12a", "3"));
        assertEquals(1, NavInputValidation.sectorErrorMask("", "2", "3"));
        assertEquals(4, NavInputValidation.sectorErrorMask("1", "2", null));
        assertEquals(7, NavInputValidation.sectorErrorMask("x", "y", "z"));

        long seed = 1337L;
        Random random = new Random(seed);
        for (int i = 0; i < 500; i++) {
            String raw;
            int shape = random.nextInt(4);
            if (shape == 0) {
                raw = new String[]{"9223372036854775807", "-9223372036854775808",
                        "9223372036854775808", "-9223372036854775809"}[random.nextInt(4)];
            } else {
                StringBuilder digits = new StringBuilder();
                int len = 1 + random.nextInt(19);
                for (int d = 0; d < len; d++) {
                    digits.append((char) ('0' + random.nextInt(10)));
                }
                String sign = random.nextInt(3) == 0 ? "-" : (random.nextInt(2) == 0 ? "+" : "");
                raw = sign + digits;
                if (shape == 2) {
                    int at = random.nextInt(raw.length() + 1);
                    raw = raw.substring(0, at) + random.nextInt(10) + raw.substring(at);
                }
            }
            if (random.nextBoolean()) {
                raw = (random.nextBoolean() ? " " : "") + raw + (random.nextBoolean() ? " " : "");
            }
            OptionalLong expected;
            try {
                expected = OptionalLong.of(Long.parseLong(raw.trim()));
            } catch (NumberFormatException notALiteral) {
                expected = OptionalLong.empty();
            }
            assertEquals("seed 1337: parse decision for <" + raw + ">",
                    expected, NavInputValidation.parseLongStrict(raw));
        }
    }

    /**
     * INV-NVG-12, the channel half: the sync channel obeys the same law as a sector coordinate —
     * an exact int literal or absence, never a coerced default, with the int range's own edges
     * accepted and both overflows refused.
     */
    @Test
    @Pins("INV-NVG-12")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavInputValidation#parseChannelStrict",
            at = "out = OptionalInt.of(Integer.parseInt(raw.trim()));",
            replacedBy = "out = OptionalInt.of(0);",
            fails = "strict channel parser must parse exact int literal 42",
            on = "2026-12-23", verdict = "channel-parser-returns-zero")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavInputValidation#parseChannelStrict",
            note = "made parseChannelStrict catch NumberFormatException into OptionalInt.of(-1) instead of leaving absence",
            fails = "java.lang.AssertionError: refused channel input <-> must yield absence, never a coerced value",
            on = "2026-12-25", verdict = "malformed-channel-coerced-to-minus-one")
    public void strictChannelParserNeverFallsBackToZero() {
        OptionalInt first = NavInputValidation.parseChannelStrict("42");
        assertTrue("strict channel parser must parse exact int literal 42",
                first.isPresent() && first.getAsInt() == 42);
        assertEquals(0, NavInputValidation.parseChannelStrict("0").getAsInt());
        assertEquals(-7, NavInputValidation.parseChannelStrict(" -7 ").getAsInt());
        assertEquals(5, NavInputValidation.parseChannelStrict("+5").getAsInt());
        assertEquals(Integer.MAX_VALUE, NavInputValidation.parseChannelStrict("2147483647").getAsInt());
        assertEquals(Integer.MIN_VALUE, NavInputValidation.parseChannelStrict("-2147483648").getAsInt());
        String[] refused = {"", "   ", null, "-", "+", "1.5", "12a", "abc", "1_000",
                "-2147483649", "2147483648"};
        for (String raw : refused) {
            assertFalse("refused channel input <" + raw + "> must yield absence, never a coerced value",
                    NavInputValidation.parseChannelStrict(raw).isPresent());
        }
    }
}
