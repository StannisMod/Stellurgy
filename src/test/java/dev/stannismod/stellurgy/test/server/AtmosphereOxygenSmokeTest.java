package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.PlanetAir;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.LegacyWitness;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.*;

/**
 * atmosphere / oxygen gameplay.
 *
 * <p>Earth breathable by default &rarr; set density 0 &rarr; vacuum &rarr; restore. Plus
 * depth coverage for the atmosphere detector, CO2 scrubber, gas charge pad,
 * the spacebreathing-enchant air-suit acceptance gate, and the torch-extinguish
 * config path.</p>
 *
 * <p>One server for the class. The two global mutations here are undone by the scenario that makes
 * them: Earth's density is put back in a {@code finally}, and the {@code torchBlocks} list is cleared
 * back to its shipped default (empty) in one. Every block stands on its scenario's own {@link #site()},
 * in the open-air band; the small clears each scenario does are about a block's own neighbours — air
 * on the detector's sample faces, a solid support under the torch.</p>
 */
public class AtmosphereOxygenSmokeTest extends AbstractSharedServerTest {

    @Test
    public void earthDensityZeroFlipsAtmosphereToVacuum() throws Exception {
        String baseline = String.join("\n", client().read("stellurgytest atmosphere get 0 0 70 0"));
        assertTrue("baseline atmosphere probe errored: " + baseline,
                !Reply.of(baseline).has("error"));
        assertTrue("baseline Earth not breathable — env contamination? " + baseline,
                Reply.of(baseline).bool("breathable"));

        PlanetAir originalAir = PlanetAir.snapshot(c -> String.join("\n", client().read(c)), 0);

        try {
            String setResp = String.join("\n", client().arrange("stellurgytest atmosphere set-density 0 0"));
            assertTrue("set-density failed: " + setResp, Reply.of(setResp).ok());
            assertTrue("set-density did not stick: " + setResp,
                    (Reply.of(setResp).integer("newDensity") == 0));

            String vacResp = String.join("\n", client().read("stellurgytest atmosphere get 0 0 70 0"));
            assertTrue("density=0 should yield non-breathable, got: " + vacResp,
                    (!Reply.of(vacResp).bool("breathable")));
        } finally {
            // The gases, not the pressure: an emptied world cannot be thickened back by a number.
            originalAir.restore(c -> String.join("\n", client().arrange(c)));
        }
    }

    /**
     * Place an atmosphere detector in open overworld air. It starts out watching the statement
     * "breathable". The overworld HAS an atmosphere handler, and with no sealed zone around the
     * detector {@link dev.stannismod.stellurgy.tile.atmosphere.TileAtmosphereDetector#statementHolds()}
     * is answered from the dimension's published atmosphere: breathable, and not vacuum. So a forced
     * sample powers the block; re-targeted to "vacuum", the next forced sample unpowers it. Both
     * samples go through the handler branch — the detector's no-handler branch is not reached here.
     */
    @RedWitness(verdict = "default", member = "TileAtmosphereDetector#TileAtmosphereDetector",
            at = "assertionToDetect = AtmosphereAssertion.BREATHABLE;",
            replacedBy = "assertionToDetect = AtmosphereAssertion.VACUUM;",
            fails = "detector should default to watching for breathable air", on = "2026-10-17")
    @RedWitness(verdict = "breathable", member = "AtmosphereAssertions#holdsAt", at = "return breathable(air, published);",
            replacedBy = "return false;", fails = "overworld air must satisfy", on = "2026-10-17")
    @RedWitness(verdict = "not vacuum", member = "AtmosphereAssertions#holdsAt",
            at = "return air != null ? air.getTotalPressure() <= 0L : published == Atmosphere.VACUUM;",
            replacedBy = "return air != null ? air.getTotalPressure() <= 0L : true;",
            fails = "overworld air must not satisfy", on = "2026-10-17")
    @Test
    public void atmosphereDetectorReportsCurrentAtmosphereOnRedstone() throws Exception {
        FixtureSite s = site();
        int bx = s.x, by = s.y, bz = s.z;

        // Clear neighbours so the detector's sample loop has open air to ask about: it skips any
        // face with an opaque block on it. 3×3×3 air around the target pos is enough.
        ok(client().arrange("stellurgytest fill 0 " + (bx - 1) + " " + (by - 1) + " " + (bz - 1)
                + " " + (bx + 1) + " " + (by + 1) + " " + (bz + 1) + " minecraft:air"));

        String place = String.join("\n", client().arrange(
                "stellurgytest place 0 " + bx + " " + by + " " + bz + " stellurgy:oxygenDetection"));
        assertTrue("detector did not place: " + place, Reply.of(place).bool("placed"));

        // Snapshot pre-tick — defaults to unpowered.
        String pre = String.join("\n", client().read(
                "stellurgytest atmosphere detector-output 0 " + bx + " " + by + " " + bz));
        assertTrue("pre-tick probe failed: " + pre, Reply.of(pre).bool("isDetector"));
        // A fresh detector watches the harmless statement: "is this breathable". It used to default
        // to the atmosphere NAMED "air", which is the same question asked through the vocabulary.
        assertEquals("detector should default to watching for breathable air: " + pre,
                "BREATHABLE", matchOrFail("detectorMode", pre));

        // Drive the sample loop directly via probe — TileAtmosphereDetector.update()
        // is gated by world.getWorldTime() % 10 == 0, which force-tick doesn't
        // advance, so the headless harness can't observe a flip without the
        // dedicated detector-force-sample probe.
        String sample1 = String.join("\n", client().arrange(
                "stellurgytest atmosphere detector-force-sample 0 " + bx + " " + by + " " + bz));
        assertTrue("force-sample failed: " + sample1, Reply.of(sample1).ok());
        assertTrue("overworld air must satisfy \"breathable\": " + sample1,
                Reply.of(sample1).bool("detected"));

        String postAir = String.join("\n", client().read(
                "stellurgytest atmosphere detector-output 0 " + bx + " " + by + " " + bz));
        assertTrue("detector should be POWERED after detecting AIR: " + postAir,
                Reply.of(postAir).bool("powered"));
        assertEquals("strongPower should be 15 when POWERED: " + postAir,
                "15", matchOrFail("strongPower", postAir));

        // Re-target detector to vacuum — there's no vacuum near here, so the
        // sample loop should report non-detect and the block should unpower.
        String setMode = String.join("\n", client().arrange(
                "stellurgytest atmosphere detector-set-mode 0 " + bx + " " + by + " " + bz + " VACUUM"));
        assertTrue("detector-set-mode failed: " + setMode, Reply.of(setMode).ok());

        String sample2 = String.join("\n", client().arrange(
                "stellurgytest atmosphere detector-force-sample 0 " + bx + " " + by + " " + bz));
        assertTrue("force-sample (vacuum target) failed: " + sample2,
                Reply.of(sample2).ok());
        assertTrue("overworld air must not satisfy \"vacuum\": " + sample2,
                !Reply.of(sample2).bool("detected"));

        String postVacuum = String.join("\n", client().read(
                "stellurgytest atmosphere detector-output 0 " + bx + " " + by + " " + bz));
        assertTrue("detector should be UNPOWERED when looking for vacuum on Earth: "
                + postVacuum, (!Reply.of(postVacuum).bool("powered")));
        assertEquals("strongPower should be 0 when UNPOWERED: " + postVacuum,
                "0", matchOrFail("strongPower", postVacuum));
    }

    /**
     * Loads a scrubber with a fresh carbonScrubberCartridge and confirms each
     * {@code useCharge()} call increments the cartridge's item damage by
     * exactly one (the production contract that {@link
     * dev.stannismod.stellurgy.tile.atmosphere.TileOxygenVent} relies on
     * when draining scrubbers every 200 ticks in a sealed room with a CO2
     * atmosphere). An exhausted cartridge must report {@code consumed=false}.
     */
    @Test
    public void co2ScrubberRemovesCo2InSealedRoom() throws Exception {
        FixtureSite s = site();
        int bx = s.x, by = s.y, bz = s.z;

        // Clear neighbours so the place doesn't replace an arbitrary block.
        ok(client().arrange("stellurgytest fill 0 " + (bx - 1) + " " + (by - 1) + " " + (bz - 1)
                + " " + (bx + 1) + " " + (by + 1) + " " + (bz + 1) + " minecraft:air"));

        String place = String.join("\n", client().arrange(
                "stellurgytest place 0 " + bx + " " + by + " " + bz + " stellurgy:oxygenScrubber"));
        assertTrue("scrubber did not place: " + place, Reply.of(place).bool("placed"));

        // Empty scrubber — useCharge must report consumed=false.
        String emptyConsume = String.join("\n", client().act(
                "stellurgytest scrubber consume 0 " + bx + " " + by + " " + bz));
        assertTrue("empty scrubber must reject useCharge: " + emptyConsume,
                (!Reply.of(emptyConsume).bool("consumed")));

        // Load a fresh cartridge into slot 0.
        String fill = String.join("\n", client().arrange(
                "stellurgytest hatch fill 0 " + bx + " " + by + " " + bz
                        + " 0 stellurgy:carbonScrubberCartridge 1 0"));
        assertTrue("hatch fill failed: " + fill, Reply.of(fill).ok());

        // First consume — should succeed, damage goes 0 -> 1.
        String firstConsume = String.join("\n", client().act(
                "stellurgytest scrubber consume 0 " + bx + " " + by + " " + bz));
        assertTrue("first consume should succeed: " + firstConsume,
                Reply.of(firstConsume).bool("consumed"));
        int damageBefore = extractInt(firstConsume, "damageBefore");
        int damageAfter = extractInt(firstConsume, "damageAfter");
        assertEquals("damage must increment by exactly 1 per consume — got "
                + damageBefore + " -> " + damageAfter,
                damageBefore + 1, damageAfter);

        // Second consume — same contract, damage 1 -> 2.
        String secondConsume = String.join("\n", client().act(
                "stellurgytest scrubber consume 0 " + bx + " " + by + " " + bz));
        int secondAfter = extractInt(secondConsume, "damageAfter");
        assertEquals("repeated consume must continue to increment by 1",
                damageAfter + 1, secondAfter);
    }

    /**
     * Inject 4 000 mB of oxygen into a gas charge pad's tank, then run the
     * pad's player-facing fill code path against a synthetic empty
     * spaceChestplate stack. Asserts that:
     * <ul>
     *   <li>the suit's air rose by exactly the drained amount;</li>
     *   <li>the pad's tank dropped by the same amount.</li>
     * </ul>
     */
    @Test
    public void gasChargePadFillsSuitTank() throws Exception {
        FixtureSite s = site();
        int bx = s.x, by = s.y, bz = s.z;

        ok(client().arrange("stellurgytest fill 0 " + (bx - 1) + " " + (by - 1) + " " + (bz - 1)
                + " " + (bx + 1) + " " + (by + 1) + " " + (bz + 1) + " minecraft:air"));

        String place = String.join("\n", client().arrange(
                "stellurgytest place 0 " + bx + " " + by + " " + bz + " stellurgy:oxygenCharger"));
        assertTrue("charge pad did not place: " + place, Reply.of(place).bool("placed"));

        // Pad's tank caps at 16 000 mB; 4 000 leaves headroom for the test
        // either way. We deliberately use less than the chestplate's max-air
        // so the fluid is the limiting factor — the test then verifies that
        // exactly the drained amount lands in the suit.
        String inject = String.join("\n", client().arrange(
                "stellurgytest fluid inject 0 " + bx + " " + by + " " + bz + " oxygen 4000"));
        assertTrue("oxygen inject into pad failed: " + inject,
                Reply.of(inject).ok());
        int injected = extractInt(inject, "filled");
        assertTrue("tank should accept some oxygen: " + inject, injected > 0);

        String resp = String.join("\n", client().arrange(
                "stellurgytest gascharge fill-suit 0 " + bx + " " + by + " " + bz));
        assertTrue("gascharge fill-suit failed: " + resp, Reply.of(resp).ok());
        int filled = extractInt(resp, "filled");
        int airBefore = extractInt(resp, "airBefore");
        int airAfter = extractInt(resp, "airAfter");
        int tankBefore = extractInt(resp, "tankBefore");
        int tankAfter = extractInt(resp, "tankAfter");

        assertEquals("airBefore must be 0 — probe starts with empty suit", 0, airBefore);
        assertTrue("filled must be > 0 when tank has oxygen and suit is empty: " + resp,
                filled > 0);
        assertEquals("airAfter must equal filled when suit started empty",
                filled, airAfter);
        assertEquals("tank delta must equal suit fill amount",
                tankBefore - filled, tankAfter);
    }

    /**
     * The space-protection enchant ({@code spacebreathing}) is the synonym
     * the production damage path uses to recognise <em>any</em> armor piece
     * as a valid air container — see {@link dev.stannismod.stellurgy.util.ItemAirUtils#isStackValidAirContainer}.
     * A vanilla diamond chestplate is rejected; the same chestplate with
     * the enchant applied is accepted. That is the bypass branch that lets
     * {@link dev.stannismod.stellurgy.atmosphere.hazard.AtmosphereHazards#isImmune}
     * skip vacuum damage for the wearer.
     *
     * <p>Pins the LAW of INV-HLP-04 — the predicate production asks, answered for the two stacks — and
     * not its wiring: the probe builds the stack and asks the predicate itself, so no consumer of the
     * answer (the suit check, the gas charge pad) is exercised here.</p>
     */
    @Pins("INV-HLP-04")
    @RedWitness(verdict = "vanilla diamond chestplate must NOT be an air container",
            member = "ItemAirUtils#isStackValidAirContainer", at = "return isEnchanted;",
            replacedBy = "return Boolean.TRUE;",
            fails = "vanilla diamond chestplate must NOT be an air container", on = "2026-10-26")
    @RedWitness(verdict = "spacebreathing-enchanted armor must register as air container",
            member = "ItemAirUtils#isStackValidAirContainer", at = "return isEnchanted;",
            replacedBy = "return Boolean.FALSE;",
            fails = "spacebreathing-enchanted armor must register as air container", on = "2026-10-26")
    @Test
    public void spaceBreathingEnchantBypassesVacuumDamage() throws Exception {
        // Baseline: vanilla armor must NOT register as an air container.
        String bare = String.join("\n", client().read(
                "stellurgytest enchant validates-as-airsuit minecraft:diamond_chestplate false"));
        assertTrue("baseline probe failed: " + bare, Reply.of(bare).bool("registered"));
        assertTrue("vanilla diamond chestplate must NOT be an air container: " + bare,
                (!Reply.of(bare).bool("isAirContainer")));

        // With the spacebreathing enchant: same stack now passes the gate.
        String enchanted = String.join("\n", client().read(
                "stellurgytest enchant validates-as-airsuit minecraft:diamond_chestplate true"));
        assertTrue("enchanted probe failed: " + enchanted,
                Reply.of(enchanted).bool("registered"));
        assertTrue("spacebreathing-enchanted armor must register as air container: "
                + enchanted, Reply.of(enchanted).bool("isAirContainer"));

        // Sanity: the enchant itself is registered (defence in depth — if the
        // registration broke, the probe would still synthesise an enchant
        // entry but isStackValidAirContainer would silently fail).
        String reg = String.join("\n", client().read(
                "stellurgytest enchant check stellurgy:spacebreathing"));
        assertTrue("spacebreathing enchant missing: " + reg,
                Reply.of(reg).bool("registered"));
    }

    /**
     * config-gated torch extinguish. Drives
     * {@link dev.stannismod.stellurgy.util.AtmosphereBlob}'s per-block
     * effect loop on a single coordinate via probe; verifies both branches:
     * <ol>
     *   <li>vanilla {@code minecraft:torch} &rarr; replaced with
     *       {@code stellurgy:unlitTorch} (always-on, no config gate);</li>
     *   <li>arbitrary block added to {@code torchBlocks} config &rarr; dropped
     *       as item, position cleared to air.</li>
     * </ol>
     */
    @Test
    public void torchExtinguishesInLowOxygenConfig() throws Exception {
        FixtureSite s = site();
        int bx = s.x, by = s.y, bz = s.z;

        // Clear neighbourhood so torch placement isn't refused for lack of a
        // valid floor block.
        ok(client().arrange("stellurgytest fill 0 " + (bx - 2) + " " + (by - 1) + " " + (bz - 2)
                + " " + (bx + 2) + " " + (by + 1) + " " + (bz + 2) + " minecraft:air"));
        // Provide a stone floor for the torch (vanilla torch needs a solid
        // support face).
        ok(client().arrange("stellurgytest fill 0 " + (bx - 1) + " " + (by - 1) + " " + (bz - 1)
                + " " + (bx + 1) + " " + (by - 1) + " " + (bz + 1) + " minecraft:stone"));

        // ----- Branch 1: vanilla TORCH -> blockUnlitTorch -------------------
        String placeTorch = String.join("\n", client().arrange(
                "stellurgytest place 0 " + bx + " " + by + " " + bz + " minecraft:torch"));
        assertTrue("torch did not place: " + placeTorch,
                Reply.of(placeTorch).bool("placed"));
        String preTorch = String.join("\n", client().read(
                "stellurgytest block at 0 " + bx + " " + by + " " + bz));
        assertTrue("pre-extinguish must be minecraft:torch: " + preTorch,
                "minecraft:torch".equals(Reply.of(preTorch).text("block")));

        String exTorch = String.join("\n", client().arrange(
                "stellurgytest atmosphere extinguish-at 0 " + bx + " " + by + " " + bz));
        assertTrue("extinguish-at failed for torch: " + exTorch,
                Reply.of(exTorch).ok());
        assertTrue("torch must extinguish to unlitTorch — action: " + exTorch,
                "extinguished".equals(Reply.of(exTorch).text("action")));

        String postTorch = String.join("\n", client().read(
                "stellurgytest block at 0 " + bx + " " + by + " " + bz));
        // Forge normalises registry names to lower-case ("unlitTorch" -> "unlittorch").
        assertTrue("post-extinguish must be stellurgy:unlittorch: " + postTorch,
                "stellurgy:unlittorch".equals(Reply.of(postTorch).text("block")));

        // ----- Branch 2: config-listed block -> dropped as item -------------
        // Use stone — already on the floor, but we add it to torchBlocks then
        // run the probe on a fresh stone pillar.
        int sx = bx + 2;
        ok(client().arrange("stellurgytest place 0 " + sx + " " + by + " " + bz + " minecraft:stone"));

        // The list ships empty, so clearing it is the restore — before and after, so neither a
        // sibling's leftover nor this scenario's own entry outlives it.
        client().arrange("stellurgytest atmosphere torch-block-clear");
        try {
            String addList = String.join("\n", client().arrange(
                    "stellurgytest atmosphere torch-block-add minecraft:stone"));
            assertTrue("torch-block-add failed: " + addList, Reply.of(addList).ok());

            String exStone = String.join("\n", client().arrange(
                    "stellurgytest atmosphere extinguish-at 0 " + sx + " " + by + " " + bz));
            assertTrue("extinguish-at on torchBlocks-listed block must drop — "
                    + exStone, "dropped".equals(Reply.of(exStone).text("action")));

            String postStone = String.join("\n", client().read(
                    "stellurgytest block at 0 " + sx + " " + by + " " + bz));
            assertTrue("post-drop position must be air: " + postStone, Reply.of(postStone).bool("isAir"));
        } finally {
            client().arrange("stellurgytest atmosphere torch-block-clear");
        }
    }

    private void ok(java.util.List<String> response) {
        String joined = String.join("\n", response);
        assertTrue("probe call failed: " + joined, Reply.of(joined).ok());
    }

    private static String matchOrFail(String field, String s) {
        String value = Reply.of(s).text(field);
        assertNotNull("field `" + field + "` not found in: " + s, value);
        return value;
    }

    private static int extractInt(String haystack, String field) {
        return Reply.of(haystack).integer(field);
    }

    /**
     * INV-ATM-01, the native-Moon leg: with the mod NOT overriding another mod's Moon air, the galaxy's
     * Moon still gets an atmosphere handler when it loads, because it is the mod's own world.
     *
     * <p>The override is turned off before Luna first loads — the handler is decided when a world loads —
     * and put back afterwards. The premise that Luna IS the galaxy's Moon and the mod's own world is read,
     * not assumed. What this does not visit: a Moon that is NOT the mod's own (it exists only with
     * Galacticraft installed, which no harness classpath carries) — the one world the rule refuses a
     * handler; a world without a surface, which never loads at all; and the override turned on, under
     * which every surface world qualifies.</p>
     */
    @Test
    @Pins("INV-ATM-01")
    @RedWitness(member = "AtmosphereHandler#registerWorld", at = "dimProp.isNativeDimension", replacedBy = "Boolean.FALSE",
            fails = "the galaxy's own Moon must get an atmosphere handler when it loads", on = "2026-10-26")
    public void theGalaxysOwnMoonGetsAnAtmosphereHandlerWithTheOverrideOff() throws Exception {
        int[] lunas = Reply.of("stellurgytest planet named Luna", read("stellurgytest planet named Luna").raw())
                .intArray("dims");
        requireArranged("exactly one planet must be named Luna (" + java.util.Arrays.toString(lunas) + ")",
                lunas.length == 1);
        int luna = lunas[0];
        Reply planet = read("stellurgytest planet info " + luna);
        requireArranged("Luna must be the galaxy's Moon and the mod's own world: " + planet.raw(),
                planet.bool("isMoon") && planet.bool("isNative"));
        requireArranged("Luna must not have loaded yet, or its handler was decided already",
                !read("stellurgytest atmosphere get " + luna + " 0 64 0").bool("worldLoaded"));
        Reply override = arrange("stellurgytest config set overrideGCAir false").requireOk("the override turned off");
        try {
            requireArranged("Luna must load", arrange("stellurgytest dim load " + luna).bool("loaded"));
            Reply air = read("stellurgytest atmosphere get " + luna + " 0 64 0");
            requireArranged("the reading must be of a loaded Luna: " + air.raw(), air.bool("worldLoaded"));
            assertEquals("the galaxy's own Moon must get an atmosphere handler when it loads",
                    "block-handler", air.text("source"));
        } finally {
            arrange("stellurgytest config set overrideGCAir " + override.text("oldValue")).requireOk();
        }
    }
}
