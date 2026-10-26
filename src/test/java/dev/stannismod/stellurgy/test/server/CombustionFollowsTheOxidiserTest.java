package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.LegacyWitness;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Pins;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.StellurgyTestConstants.ppm;
import static org.junit.Assert.*;

/**
 * Whether a fire can start is asked of the AIR, on the path the game actually uses.
 *
 * <p>Combustion is decided by the OXIDISER, never by breathability. The two were one boolean for
 * years, assigned from the BREATHING band, so a room nobody could breathe still lit torches. The unit
 * test pins the predicate; this pins that the game consults it — a real sealed compartment, its real
 * air, and the same call every ignition path makes.</p>
 *
 * <p><b>The label is asserted BESIDE the answer, and it still disagrees.</b> That is not an oversight:
 * the atmosphere types keep their hand-assigned flags until the slice that deletes them, so the
 * readout carries both and this test states which one the game obeys. When the types go, the label
 * field goes with them and this assertion changes shape rather than quietly passing.</p>
 */
public class CombustionFollowsTheOxidiserTest extends AbstractSharedServerTest {

    /** Where the room's vent stands, from this scenario's own site (see {@link #buildRoomWithVent}). */
    private int roomX;
    private int roomY;
    private int roomZ;

    /**
     * Far below anything that burns, and far below anything that can be breathed. In parts per
     * million of an atmosphere, which is the unit a room's mix is quoted in; the readout answers in
     * the composition's own finer unit, so an assertion against it converts.
     */
    private static final int THIN_OXYGEN = 50_000;
    private static final int NORMAL_OXYGEN = 210_000;

    /**
     * The same room twice: too thin to burn, then ordinary air. The label says "combustible" in both,
     * and the game must follow the air.
     *
     * Pins INV-ATM-21 (fire and lungs are two different questions about the same gas) and CON-C21-07
     * (combustion is decided by the oxidiser, never by breathability): a third room, just under the
     * breathing floor, burns and cannot be breathed.
     */
    @Pins({"INV-ATM-21", "CON-C21-07"})
    @RedWitness(verdict = "between burns", member = "AirState#allowsCombustion",
            at = "return needed > 0 && roleTotal(GasRole.OXIDISER) >= needed;", replacedBy = "return isBreathableAir();",
            fails = "and it still burns", on = "2026-10-26")
    @RedWitness(verdict = "between not breathable", member = "AirState#isBreathableAir",
            at = "|| roleTotal(GasRole.OXIDISER) >= config.lifeSupportMinPartialO2;", replacedBy = "|| allowsCombustion();",
            fails = "air just under the breathing floor is not breathable", on = "2026-10-26")
    @RedWitness(verdict = "thin refuses", member = "AtmosphereHandler#allowsCombustionAt",
            at = "return air != null && air.allowsCombustion();",
            replacedBy = "return getAtmosphereType(pos).allowsCombustion();",
            fails = "nothing may light in air this thin", on = "2026-10-17")
    @RedWitness(verdict = "ordinary burns", member = "AirState#allowsCombustion",
            at = "return needed > 0 && roleTotal(GasRole.OXIDISER) >= needed;", replacedBy = "return false;",
            fails = "ordinary air burns", on = "2026-10-17")
    @RedWitness(verdict = "breathable", member = "AirState#isBreathableAir",
            at = "return config.lifeSupportMaxPartialO2 <= config.lifeSupportMinPartialO2"
                    + " || roleTotal(GasRole.OXIDISER) >= config.lifeSupportMinPartialO2;",
            replacedBy = "return false;", fails = "and is breathable", on = "2026-10-17")
    @RedWitness(verdict = "label", member = "Atmosphere#LOWOXYGEN", at = "new Atmosphere(true, false, true, \"lowO2\")",
            replacedBy = "new Atmosphere(true, false, false, \"lowO2\")",
            fails = "the label's own flag is unchanged, and it is WRONG", on = "2026-10-19")
    @Test
    public void aRoomTooThinToBurnRefusesFireWhileItsLabelStillSaysOtherwise() throws Exception {
        buildRoomWithVent();

        setAir(AirMix.THIN);
        Reply thin = atmosphere();
        // The premise is that the room is thin, not that it holds one exact figure: a maintained
        // room's vent begins restoring oxygen the moment the composition lands, so the number moves
        // between the write and the read. What matters to this test is that it stays far below the
        // breathing threshold, which is what the rest of the scenario rests on.
        long thinOxygen = oxygenOf(thin);
        assertTrue("premise: the composition must have arrived, and thin: " + thin,
                thinOxygen >= ppm(THIN_OXYGEN) && thinOxygen < ppm(THIN_OXYGEN) + ppm(1_000));
        assertFalse("premise: air this thin is not breathable: " + thin, thin.bool("breathableAir"));
        assertFalse("nothing may light in air this thin - and this is the defect the slice closes,"
                + " because the LABEL below still says it can: " + thin, thin.bool("combustible"));
        assertTrue("the label's own flag is unchanged, and it is WRONG - it was assigned from the"
                + " breathing band. It stays visible until the types are deleted: " + thin,
                thin.bool("labelCombustible"));
        assertEquals("premise: the label the game shows is still the thin-air one: " + thin,
                "lowO2", thin.text("type"));

        setAir(AirMix.NORMAL);
        Reply normal = atmosphere();
        assertEquals("premise: the room was refilled: " + normal,
                ppm(NORMAL_OXYGEN), oxygenOf(normal));
        assertTrue("ordinary air burns: " + normal, normal.bool("combustible"));
        assertTrue("and is breathable: " + normal, normal.bool("breathableAir"));

        // The band BETWEEN the two thresholds is the only air in which the two answers differ, so it
        // is the only room in which "fire follows the oxidiser" can be told apart from "fire follows
        // breathability". Both of the rooms above give the two questions the same answer.
        long breathingFloor = read("stellurgytest config get lifeSupportMinPartialO2").requireOk()
                .longInteger("value");
        long between = breathingFloor - ppm(BELOW_THE_BREATHING_FLOOR);
        setOxygen(between);
        Reply thinButBurning = atmosphere();
        long betweenOxygen = oxygenOf(thinButBurning);
        assertTrue("premise: the room must hold oxygen just under the breathing floor (" + between
                        + " up to, not including, " + breathingFloor + "): " + thinButBurning,
                betweenOxygen >= between && betweenOxygen < breathingFloor);
        assertFalse("air just under the breathing floor is not breathable: " + thinButBurning,
                thinButBurning.bool("breathableAir"));
        assertTrue("and it still burns - fire asks the oxidiser, not the lungs: " + thinButBurning,
                thinButBurning.bool("combustible"));
    }

    /**
     * How far under the configured breathing floor the third room is set, in parts per million: half
     * the gap between the shipped breathing floor (160 000) and the shipped combustion floor
     * (150 000), {@code StellurgyConfiguration#loadPreInit}. The combustion floor is not a key the
     * probe will read, so the room is placed by the one it will and the gap it ships with.
     */
    private static final long BELOW_THE_BREATHING_FLOOR = 5_000;

    // ─── the rig ───────────────────────────────────────────────────────

    private enum AirMix { THIN, NORMAL }

    private void setAir(AirMix mix) throws Exception {
        int oxygen = mix == AirMix.THIN ? THIN_OXYGEN : NORMAL_OXYGEN;
        arrange("stellurgytest vent setair 0 " + roomX + " " + roomY + " " + roomZ
                + " " + ppm(1_000_000 - oxygen) + " " + ppm(oxygen) + " 0").requireOk();
    }

    /** The room's oxygen set to {@code oxygen}, in the composition's own unit; nitrogen makes up the rest. */
    private void setOxygen(long oxygen) throws Exception {
        arrange("stellurgytest vent setair 0 " + roomX + " " + roomY + " " + roomZ
                + " " + (ppm(1_000_000) - oxygen) + " " + oxygen + " 0").requireOk();
    }

    /** What a person standing in the room breathes, and what the air itself says about burning. */
    private Reply atmosphere() throws Exception {
        return read("stellurgytest atmosphere get 0 " + roomX + " " + (roomY + 1) + " " + roomZ);
    }

    /** The oxygen in the room's composition — a member of {@code gases}, keyed by gas name. */
    private static long oxygenOf(Reply atmosphere) {
        return Reply.of("the `gases` of " + atmosphere, atmosphere.object("gases")).longInteger("oxygen");
    }

    /** A sealed room with a powered, sealed vent — the same rig the zone-air tests run on. */
    private void buildRoomWithVent() throws Exception {
        FixtureSite site = clearedSite(2, 6, "a sealed room with a powered vent");
        roomX = site.x + 2;
        roomY = site.y + 2;
        roomZ = site.z + 2;
        arrange("stellurgytest fill 0 " + (roomX - 2) + " " + (roomY - 1) + " " + (roomZ - 2)
                + " " + (roomX + 2) + " " + roomY + " " + (roomZ + 2) + " minecraft:stone").requireOk();
        for (int yy = roomY + 1; yy <= roomY + 2; yy++) {
            arrange("stellurgytest fill 0 " + (roomX - 2) + " " + yy + " " + (roomZ - 2)
                    + " " + (roomX + 2) + " " + yy + " " + (roomZ + 2) + " minecraft:stone").requireOk();
            arrange("stellurgytest fill 0 " + (roomX - 1) + " " + yy + " " + (roomZ - 1)
                    + " " + (roomX + 1) + " " + yy + " " + (roomZ + 1) + " minecraft:air").requireOk();
        }
        arrange("stellurgytest fill 0 " + (roomX - 2) + " " + (roomY + 3) + " " + (roomZ - 2)
                + " " + (roomX + 2) + " " + (roomY + 3) + " " + (roomZ + 2) + " minecraft:stone").requireOk();

        Reply vent = arrange("stellurgytest place 0 " + roomX + " " + roomY + " " + roomZ
                + " stellurgy:oxygenVent").requireOk();
        assertTrue("vent place failed: " + vent, vent.bool("placed"));
        arrange("stellurgytest energy inject 0 " + roomX + " " + roomY + " " + roomZ + " 1000000");
        arrange("stellurgytest fluid inject 0 " + roomX + " " + roomY + " " + roomZ + " oxygen 16000").requireOk();
        act("stellurgytest tile force-tick 0 " + roomX + " " + roomY + " " + roomZ + " 1").requireOk();
        arrange("stellurgytest vent reseal 0 " + roomX + " " + roomY + " " + roomZ).requireOk();
        act("stellurgytest tile force-tick 0 " + roomX + " " + roomY + " " + roomZ + " 5").requireOk();
    }
}
