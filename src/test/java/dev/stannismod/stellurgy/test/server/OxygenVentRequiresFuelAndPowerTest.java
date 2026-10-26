package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.Reply;
import org.junit.Test;

import static org.junit.Assert.*;

/**
 * The {@code TileOxygenVent} power draw while it holds a sealed room.
 *
 * <p>That a vent without power holds no zone, and that a dry tank leaves the zone alone, are
 * {@link LifeSupportZoneTest#anUnpoweredRoomHasNoZoneForLifeSupportToTouch} and
 * {@link LifeSupportZoneTest#aRoomWhoseVentHasNoOxygenIsStillBreathedDown}.</p>
 */
public class OxygenVentRequiresFuelAndPowerTest extends AbstractSharedServerTest {

    private static final String VENT_SEALED = "isSealed";
    private static final String VENT_ENERGY = "energyStored";

    private static final int CY_BASE = 64;
    private static final int CZ_BASE = 2000;
    private static final int CX_DRAIN     = 2400;

    /** Vent + oxygen + energy + sealed &rarr; active cycle drains the energy
     *  buffer per tick. The drain is the observable side-effect that
     *  proves {@code energy.extractEnergy} actually runs (and that the
     *  {@code if (!world.isRemote && isSealed)} guard isn't silently
     *  short-circuiting on the harness's server-side dim). */
    @Test
    public void poweredFueledSealedVentDrainsEnergyOverTicks() throws Exception {
        buildSealableRoom(CX_DRAIN);
        placeVent(CX_DRAIN);
        injectEnergy(CX_DRAIN, 1_000_000);
        injectOxygen(CX_DRAIN, 16000);
        forceTickAndReseal(CX_DRAIN);

        // Confirm the vent reached the sealed state — without it, the
        // extractEnergy guard wouldn't fire and the test below would
        // pass for the wrong reason.
        String preInfo = ventInfo(CX_DRAIN);
        assertEquals("baseline: vent must be sealed for this counter-test "
                        + "to validate active-cycle drain: " + preInfo,
                "true", matchOrFail(VENT_SEALED, preInfo));
        int energyBefore = extract(preInfo, VENT_ENERGY);

        // Force-tick the vent. Each successful tick where isSealed=true
        // calls extractEnergy(getPowerPerOperation(), false).
        act("stellurgytest tile force-tick 0 " + CX_DRAIN + " " + CY_BASE + " " + CZ_BASE + " 50").raw();

        String postInfo = ventInfo(CX_DRAIN);
        int energyAfter = extract(postInfo, VENT_ENERGY);
        assertTrue("powered+fueled+sealed vent must drain energy over ticks "
                        + "(before=" + energyBefore + " after=" + energyAfter + "): "
                        + postInfo,
                energyAfter < energyBefore);
    }

    // ─── helpers ───────────────────────────────────────────────────────

    private void buildSealableRoom(int cx) throws Exception {
        int by = CY_BASE, bz = CZ_BASE;
        // Floor slab.
        arrange("stellurgytest fill 0 " + (cx - 2) + " " + (by - 1) + " " + (bz - 2)
                + " " + (cx + 2) + " " + by + " " + (bz + 2) + " minecraft:stone").raw();
        // Walls + interior air for y+1, y+2.
        for (int yy = by + 1; yy <= by + 2; yy++) {
            arrange("stellurgytest fill 0 " + (cx - 2) + " " + yy + " " + (bz - 2)
                    + " " + (cx + 2) + " " + yy + " " + (bz + 2) + " minecraft:stone");
            arrange("stellurgytest fill 0 " + (cx - 1) + " " + yy + " " + (bz - 1)
                    + " " + (cx + 1) + " " + yy + " " + (bz + 1) + " minecraft:air");
        }
        // Roof.
        arrange("stellurgytest fill 0 " + (cx - 2) + " " + (by + 3) + " " + (bz - 2)
                + " " + (cx + 2) + " " + (by + 3) + " " + (bz + 2) + " minecraft:stone").raw();
    }

    private void placeVent(int cx) throws Exception {
        String resp = arrange("stellurgytest place 0 " + cx + " " + CY_BASE + " " + CZ_BASE
                + " stellurgy:oxygenVent").raw();
        assertTrue("vent place failed: " + resp, Reply.of(resp).bool("placed"));
    }

    private void injectEnergy(int cx, int amount) throws Exception {
        String resp = arrange("stellurgytest energy inject 0 " + cx + " " + CY_BASE + " " + CZ_BASE
                + " " + amount).raw();
        assertTrue("energy inject failed: " + resp, Reply.of(resp).ok());
    }

    private void injectOxygen(int cx, int amount) throws Exception {
        String resp = arrange("stellurgytest fluid inject 0 " + cx + " " + CY_BASE + " " + CZ_BASE
                + " oxygen " + amount).raw();
        assertTrue("oxygen inject failed: " + resp, Reply.of(resp).ok());
    }

    /** Wakes the vent from "first run" state into its operating loop and
     *  forces an attempt to seal — mirrors the pattern from the existing
     *  {@code sealedRoomBecomesBreathableThenLeaks} test in
     *  {@link MachineDomainSmokeSuite}. */
    private void forceTickAndReseal(int cx) throws Exception {
        act("stellurgytest tile force-tick 0 " + cx + " " + CY_BASE + " " + CZ_BASE + " 1");
        arrange("stellurgytest vent reseal 0 " + cx + " " + CY_BASE + " " + CZ_BASE);
        act("stellurgytest tile force-tick 0 " + cx + " " + CY_BASE + " " + CZ_BASE + " 5");
    }

    private String ventInfo(int cx) throws Exception {
        return read("stellurgytest vent info 0 " + cx + " " + CY_BASE + " " + CZ_BASE).raw();
    }

    private static int extract(String src, String field) {
        Reply reply = Reply.of(src);
        assertTrue("field `" + field + "` not found in: " + src, reply.has(field));
        return reply.integer(field);
    }

    private static String matchOrFail(String field, String src) {
        String value = Reply.of(src).text(field);
        assertNotNull("field `" + field + "` not found in: " + src, value);
        return value;
    }
}
