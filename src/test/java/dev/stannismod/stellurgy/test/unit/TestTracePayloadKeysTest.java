package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.test.MinecraftBootstrap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import org.junit.BeforeClass;
import org.junit.Test;

/**
 * A record payload may nest an envelope-named key; it may not DECLARE one at its top level.
 *
 * <h2>The contract, and the failures it was written from</h2>
 *
 * <p>The ring renders a record by concatenating its envelope — {@code seq}, {@code tick},
 * {@code side}, {@code type} — with the payload's TOP level. A payload key with an envelope name
 * therefore duplicates a top-level key, the reader keeps the later one, and the record silently
 * becomes another type: measured 2026-10-16, a payload field {@code "type":"SELF"} retyped every
 * record it touched. The write refuses such a payload loudly.</p>
 *
 * <p>A key NESTED inside a payload object or array cannot shadow anything — the merge never
 * touches it — but the refusal used to read the payload as a flat substring, so any occurrence of
 * the four names anywhere was refused. Measured 2026-12-16, the CraftConstruction trio: the
 * preflight record embeds a whole survey dump, its {@code entities} rows each carry their own
 * {@code type} (an entity class name), every crewed archetype's build was refused at that record
 * and aborted, and two standing reds hung off it. The refusal sees top-level declarations only;
 * an envelope name quoted inside a value string is not one either.</p>
 *
 * <p>Unit tier on purpose: this is a property of the write path itself, and pinning it here means
 * it cannot regress behind a booted run. {@code recordServer} reaches the refusal before it touches
 * any world, and without a booted server the record goes nowhere — the subject here is the verdict,
 * not the record.</p>
 */
public class TestTracePayloadKeysTest {

    @BeforeClass
    public static void bootstrap() {
        MinecraftBootstrap.ensure();
    }

    /**
     * The measured CraftConstruction shape: a survey dump whose {@code entities} rows carry
     * {@code type}, plus nested {@code tick} and {@code side} for the same reason — none of them
     * declarations, none of them able to shadow the envelope, so the write must accept the payload.
     */
    @Pins("INV-TST-19")
    @Test
    public void aNestedEnvelopeNameIsNotADeclaration() {
        TestTrace.recordServer("craft_construction_preflight",
                "\"archetype\":\"harness:crew\",\"dim\":0,\"origin\":\"4084,150,4020\",\"site\":"
                        + "{\"surveyAvailable\":true,\"standingBlocks\":213,"
                        + "\"entities\":[{\"uuid\":\"be018450\",\"type\":\"dev.stannismod.stellurgy.entity.EntityCrewMember\",\"removed\":false},"
                        + "{\"uuid\":\"6de583f7\",\"type\":\"dev.stannismod.stellurgy.entity.EntityDummy\",\"removed\":false}],"
                        + "\"windows\":[{\"tick\":49,\"side\":\"server\"}]}");
        TestTrace.recordServer("nested_in_array", "\"rows\":[{\"seq\":1},{\"tick\":2},{\"side\":\"x\"},{\"type\":\"y\"}]");
    }

    /** Each of the four envelope names, declared at the payload's top level, is refused at the write. */
    @Pins("INV-TST-19")
    @RedWitness(member = "TestTrace#requireOwnKeys",
            at = "if (depth == 0 && after < payload.length() && payload.charAt(after) == ':' && isEnvelopeKey(token)) {",
            replacedBy = "if (Boolean.FALSE) {",
            fails = "the payload declares the envelope key", on = "2026-12-16")
    @Test
    public void aTopLevelEnvelopeKeyIsRefusedAtTheWrite() {
        String[] keys = {"seq", "tick", "side", "type"};
        for (String key : keys) {
            try {
                TestTrace.recordServer("unit_probe", "\"" + key + "\":1,\"kept\":2");
                org.junit.Assert.fail("the payload declares the envelope key " + key + " at its top level");
            } catch (IllegalArgumentException refused) {
                org.junit.Assert.assertTrue("the refusal must name the key it refused: " + refused.getMessage(),
                        refused.getMessage().contains("declares the envelope key \"" + key + "\":"));
            }
        }
    }

    /** An envelope name quoted inside a VALUE is data, not a declaration — the string is skipped whole. */
    @Pins("INV-TST-19")
    @Test
    public void anEnvelopeNameInsideAValueStringIsNotADeclaration() {
        TestTrace.recordServer("unit_probe", "\"note\":\"says \\\"tick\\\": and \\\"type\\\": inside\",\"kept\":2");
    }
}
