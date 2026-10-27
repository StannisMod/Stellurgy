package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.SealedRoom;
import dev.stannismod.stellurgy.test.contract.LegacyWitness;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Pins;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static dev.stannismod.stellurgy.test.StellurgyTestConstants.ppm;
import static org.junit.Assert.*;

/**
 * Going dark: what shutting every sink does to a ship, and what it cannot do.
 *
 * <p>C12 HEAT-16 is a clause about a FLOOR. Closing the radiators collapses the loud half of the
 * signature - a ship stops shedding and stops being seen from far away - but the hull it is made of
 * is still warmer than space and still glows, so silence buys RANGE and never invisibility. A model
 * that let the signature reach zero would make one build unfindable, which is the failure this pins
 * against.</p>
 *
 * <p>The cost is pinned beside it, from the loop's own side: a shut cell sheds nothing, so the energy
 * that used to leave stays aboard. Silence is an escape with a clock on it, and the clock is the
 * failure ladder.</p>
 *
 * <p>Nothing here names a temperature or a power. Every assertion is a comparison between two states
 * of the SAME rig, or between a state and zero.</p>
 *
 * <p>The rig sits on a WORLD, and that matters to how much silence is worth: a hull cannot be much
 * colder than the sky around it, so beside a warm planet the floor is high and going dark saves less
 * than it does in the dark between stars. The relations pinned here hold in both places; the ratio
 * does not, which is why none is named.</p>
 */
public class RunningSilentTest extends AbstractSharedServerTest {

    /** Where the ship's run starts, in open air so every cell has clear sky; from this scenario's
     *  own site (see {@link #buildLoop}). */
    private int xShip;
    private int y;
    private int z;

    /** `getStateFromMeta` maps this to a cell radiating UP. */
    private static final String RADIATOR_FACING_UP = "1";

    /**
     * Ticks the wait for a {@link SealedRoom}'s answered seal check is given — a deadline for the box, not a
     * dose. Measured 2026-10-26: the answered record came 1 to 2 ticks after the vent's first check
     * (read off the {@code zone_seal_checked} records' own tick stamps).
     */
    private static final int SEAL_CHECK_BUDGET_TICKS = 200;

    /** Accumulators first, then radiating cells: mass to hold the charge, surface to shed it. */
    private static final int ACCUMULATORS = 6;
    private static final int RADIATORS = 3;

    /** A second rig, sealed, where the hull has air in it to be warmed by: its vent, from this
     *  scenario's own site (see {@link #buildSealedRoomWithTwoLoops}). */
    private int roomX;
    private int roomY;
    private int roomZ;

    /**
     * A ship with its radiators open is a beacon; the same ship with them shut is quiet, closer to
     * find, and still there.
     *
     * <p>All three halves matter. If the power did not collapse, going dark would be pointless. If it
     * collapsed to zero, going dark would be a cloak. And the range must move with the power, or the
     * detection term is not the one the clause names.</p>
     *
     * <p>Not asserted, because it is another verdict read again: how many cells one order changed
     * (three working cells before and none after make it three).</p>
     * Pins INV-HEAT-29 (With every sink shut, most of what a ship radiates goes with them and what is left is a FLOOR).
     * Pins HEAT-16 (silence is never invisibility: a shut ship still radiates its hull).
     */
    @Pins({"INV-HEAT-29", "HEAT-16"})
    @RedWitness(verdict = "silenced", member = "ThermalBody#setSinksClosed",
            at = "changed++;",
            replacedBy = "changed++; break;",
            fails = "silencing failed", on = "2026-10-17")
    @RedWitness(verdict = "not working surface", member = "TileHeatRadiator#getExchangeCells",
            at = "return !closed && getObstruction() == 0 ? 1 : 0;",
            replacedBy = "return getObstruction() == 0 ? 1 : 0;",
            fails = "a shut cell is not working surface", on = "2026-10-17")
    @RedWitness(verdict = "most of it", member = "ThermalBody#signature",
            at = "signature = signature.plus(ThermalSignature.surface(loop.getRadiatingCells(),",
            replacedBy = "signature = signature.plus(ThermalSignature.surface(radiators().size(),",
            fails = "shutting the sinks must take most of what the ship radiates away", on = "2026-10-17")
    @RedWitness(verdict = "a floor", member = "ThermalBody#signature",
            at = "signature = signature.plus(ThermalSignature.surface(loop.getRadiatingCells(),",
            replacedBy = "signature = signature.plus(ThermalSignature.surface(loop.getRadiatingCells() + 0.01D * radiators().size(),",
            fails = "with every sink shut, what a ship shows may not depend on how much heat it is carrying", on = "2026-10-17")
    @RedWitness(verdict = "range falls", member = "ThermalSignature#detectionRangeBlocks",
            at = "return sensorRangeAtReference * Math.sqrt(radiatedPower / reference);",
            replacedBy = "return sensorRangeAtReference;",
            fails = "and the range must fall with it", on = "2026-10-17")
    @RedWitness(verdict = "still found", member = "ThermalBody#signature",
            at = "ThermalSignature signature = ThermalSignature.surface(hullCells(), skinKelvin());",
            replacedBy = "ThermalSignature signature = ThermalSignature.surface(0, skinKelvin());",
            fails = "but the hull is still warmer than space, so a silent ship is found CLOSER and never not at all", on = "2026-10-17")
    @RedWitness(verdict = "still aboard", member = "HeatNetwork#tickThermodynamics",
            at = "stored = Math.max(0L, stored - rejected);",
            replacedBy = "stored = Math.max(0L, stored - rejected - 1L);",
            fails = "so the heat that used to leave is still on the ship", on = "2026-10-17")
    @RedWitness(verdict = "comes back", member = "TileHeatRadiator#setClosed",
            at = "if (this.closed == closed)",
            replacedBy = "if (this.closed == closed || !closed)",
            fails = "an opened array is not running silent", on = "2026-10-17")
    @LegacyWitness(prose = "one inversion per verdict, 2026-09-30. SHEDS NOTHING — {@code HeatNetwork#rejectHeat} at {@code int cells = Math.max(0, ((IHeatExchanger) node).getExchangeCells());} and {@code HeatNetwork#rejectHeat} at {@code int cells = Math.max(0, exchanger.getExchangeCells());} rejecting through every exchanger, shut or not: \"a shut array may shed nothing: … expected:&lt;0&gt; but was:&lt;5598&gt;\".")
    @RedWitness(verdict = "lockable", member = "ThermalSignature#plus",
            at = "Math.max(peakKelvin, other.peakKelvin));",
            replacedBy = "other.peakKelvin);",
            fails = "and a seeker still has a warm surface to lock on, the hull's", on = "2026-10-17")
    @RedWitness(verdict = "not silent once opened", member = "ThermalBody#isRunningSilent",
            at = "if (!radiator.isClosed()) { return false; }",
            replacedBy = "",
            fails = "an opened array is not running silent", on = "2026-10-17")
    @Test
    public void aShipRunningSilentIsFoundCloserAndIsStillFound() throws Exception {
        buildLoop();
        solve(1);
        Reply body = signature();
        assertTrue("premise: the body must be made of something: " + body, body.integer("sizeBlocks") > 0);

        long charge = 500L * loopInfo().longInteger("heatCapacity");
        Reply litCycle = cycle(charge);
        assertTrue("premise: an open array must genuinely be shedding, or 'silent' means nothing: "
                + litCycle, litCycle.longInteger("rejected") > 0);

        Reply lit = signature();
        long litPower = lit.longInteger("radiatedPowerMilli");
        long litRange = lit.longInteger("detectionRangeMilli");
        assertEquals("premise: every cell must be working while the ship is lit: " + lit,
                RADIATORS, lit.integer("radiatingCells"));

        Reply shut = arrange("stellurgytest heat silent 0 " + xShip + " " + y + " " + z + " on").requireOk();
        assertTrue("silencing failed: " + shut, shut.bool("silent"));

        Reply silentCycle = cycle(charge);
        Reply silent = signature();
        long silentPower = silent.longInteger("radiatedPowerMilli");
        long silentRange = silent.longInteger("detectionRangeMilli");
        assertEquals("a shut cell is not working surface: " + silent, 0, silent.integer("radiatingCells"));

        assertTrue("shutting the sinks must take most of what the ship radiates away with them, or"
                        + " there is no reason to ever do it: lit=" + litPower
                        + " silent=" + silentPower, silentPower * 2L < litPower);

        // What is LEFT must be the hull and nothing else, which is checkable without restating the
        // curve: empty the loop entirely and the silent ship must look exactly the same. A floor
        // that moved with the loop's temperature would be reading heat that has no way out.
        // EXACT, not within a tolerance: `ThermalBody.signature()` is the hull term (size, cabin and
        // environment temperature) plus each loop's WORKING cells at the loop's temperature, and with
        // every sink shut there are no working cells — the loop's heat enters neither term, so the
        // same inputs give the same milli-units. A tolerance would pass exactly the leak this pins:
        // a shut cell still radiating a little of a hot loop.
        cycle(0L);
        long silentAndCold = signature().longInteger("radiatedPowerMilli");
        assertEquals("with every sink shut, what a ship shows may not depend on how much heat it is"
                        + " carrying - that is what makes it a FLOOR: hot=" + silentPower
                        + " cold=" + silentAndCold,
                silentPower, silentAndCold);
        assertTrue("and the range must fall with it, since range is what the power term buys:"
                + " lit=" + litRange + " silent=" + silentRange, silentRange < litRange);
        assertTrue("but the hull is still warmer than space, so a silent ship is found CLOSER and"
                        + " never not at all: " + silent, silentPower > 0 && silentRange > 0);
        assertTrue("and a seeker still has a warm surface to lock on, the hull's: " + silent,
                silent.longInteger("radianceMilli") > 0);

        // The cost, from the loop's own side: nothing left, so all of it is still aboard.
        assertEquals("a shut array may shed nothing: " + silentCycle,
                0L, silentCycle.longInteger("rejected"));
        assertEquals("so the heat that used to leave is still on the ship: " + silentCycle,
                charge, silentCycle.longInteger("heatStored"));

        // And it is a state a pilot can leave: opening the sinks must restore the ship it was.
        Reply opened = arrange("stellurgytest heat silent 0 " + xShip + " " + y + " " + z + " off").requireOk();
        assertFalse("an opened array is not running silent: " + opened, opened.bool("silent"));
        Reply reopened = cycle(charge);
        assertTrue("a ship that went dark must be able to come back: " + reopened + " | " + opened,
                reopened.longInteger("rejected") > 0);
    }

    /**
     * What the floor is MADE of: the air the hull encloses.
     *
     * <p>A ship cooking itself while it hides gets steadily easier to see, because the only thing
     * keeping it dim is how much colder its skin is than its cabin - and the cabin is what fills up.
     * So the same rig, at two room temperatures, must show two different floors. That is a
     * consequence of the model rather than a rule in it, which is exactly why it is worth pinning.</p>
     *
     * <p>The second half is what a body IS off a ship: two loops threading one sealed room are one
     * hull, not two. If they were two, each would claim the whole floor and a sensor summing them
     * would see a ship twice as bright as the one that is there.</p>
     *
     * Pins INV-HEAT-30 (A hotter cabin is a hotter skin and a brighter ship, and two loops threading one sealed room are ONE body).
     */
    @Pins("INV-HEAT-30")
    @RedWitness(verdict = "one body", member = "ThermalBody#loopsOf",
            at = "if (shipId == null && (hull == null || hull.isEmpty()))",
            replacedBy = "if (Boolean.TRUE)",
            fails = "two loops in one sealed room are ONE body", on = "2026-10-19")
    @RedWitness(verdict = "hotter skin", member = "ThermalBody#skinKelvin",
            at = "return environmentKelvin + skinFraction() * above;",
            replacedBy = "return environmentKelvin;",
            fails = "a hotter cabin must show a hotter skin", on = "2026-10-17")
    @RedWitness(verdict = "found further", member = "ThermalBody#signature",
            at = "ThermalSignature signature = ThermalSignature.surface(hullCells(), skinKelvin());",
            replacedBy = "ThermalSignature signature = ThermalSignature.surface(0, skinKelvin());",
            fails = "so a ship that cooks itself while hiding is found further away the longer it hides", on = "2026-10-17")
    @Test
    public void theHullGlowsWithTheAirItEncloses() throws Exception {
        buildSealedRoomWithTwoLoops();
        solve(1);

        Reply cool = signature(roomX - 1, roomY + 1, roomZ - 1);
        assertEquals("two loops in one sealed room are ONE body - one hull cannot be counted twice:"
                + " " + cool, 2, cool.integer("loops"));
        assertTrue("premise: the hull must be sized by the air it encloses as well as its plumbing:"
                + " " + cool, cool.integer("sizeBlocks") > 2);
        assertTrue("premise: a skin at cabin temperature would leave nothing for insulation to do:"
                        + " " + cool, cool.longInteger("skinMilliK") < cool.longInteger("cabinMilliK"));

        setAir(500_000);
        Reply hot = signature(roomX - 1, roomY + 1, roomZ - 1);

        assertTrue("premise: the room must actually have been heated: cool=" + cool.longInteger("cabinMilliK")
                + " hot=" + hot.longInteger("cabinMilliK"),
                hot.longInteger("cabinMilliK") > cool.longInteger("cabinMilliK"));
        assertTrue("a hotter cabin must show a hotter skin - the floor is the air it encloses, not a"
                        + " constant: cool=" + cool.longInteger("skinMilliK")
                        + " hot=" + hot.longInteger("skinMilliK"),
                hot.longInteger("skinMilliK") > cool.longInteger("skinMilliK"));
        assertTrue("so a ship that cooks itself while hiding is found further away the longer it"
                        + " hides: cool=" + cool.longInteger("radiatedPowerMilli")
                        + " hot=" + hot.longInteger("radiatedPowerMilli"),
                hot.longInteger("radiatedPowerMilli") > cool.longInteger("radiatedPowerMilli"));
    }

    // ─── the rig ───────────────────────────────────────────────────────

    /** Mass, then surface: a straight run whose far end is radiating cells facing open sky. */
    private void buildLoop() throws Exception {
        FixtureSite site = clearedSite(4, 3, "a nine-block coolant run with its radiators at the far end");
        xShip = site.x;
        y = site.y + 1;
        z = site.z;
        for (int i = 0; i < ACCUMULATORS; i++) {
            place(xShip + i, y, z, "stellurgy:heatAccumulator", null);
        }
        for (int i = 0; i < RADIATORS; i++) {
            place(xShip + ACCUMULATORS + i, y, z, "stellurgy:heatRadiator", RADIATOR_FACING_UP);
        }
    }

    /**
     * A sealed room with a vent and TWO separate coolant runs in it, laid diagonally so they never
     * touch each other. One hull, two loops - which is the arrangement a chiller makes on a real
     * ship, built here without one.
     */
    private void buildSealedRoomWithTwoLoops() throws Exception {
        FixtureSite site = clearedSite(2, 6, "a sealed room with two coolant runs inside it");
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

        place(roomX - 1, roomY + 1, roomZ - 1, "stellurgy:heatPipe", null);
        place(roomX + 1, roomY + 1, roomZ + 1, "stellurgy:heatPipe", null);

        place(roomX, roomY, roomZ, "stellurgy:oxygenVent", null);
        arrange("stellurgytest energy inject 0 " + roomX + " " + roomY + " " + roomZ + " 1000000");
        arrange("stellurgytest fluid inject 0 " + roomX + " " + roomY + " " + roomZ + " oxygen 16000").requireOk();
        act("stellurgytest tile force-tick 0 " + roomX + " " + roomY + " " + roomZ + " 1").requireOk();
        arrange("stellurgytest vent reseal 0 " + roomX + " " + roomY + " " + roomZ).requireOk();
        act("stellurgytest tile force-tick 0 " + roomX + " " + roomY + " " + roomZ + " 5").requireOk();
    }

    /** Put the room's air at a stated temperature, leaving its gases alone. */
    private void setAir(int milliK) throws Exception {
        arrange("stellurgytest vent setair 0 " + roomX + " " + roomY + " " + roomZ
                + " " + ppm(790_000) + " " + ppm(210_000) + " 0 " + milliK).requireOk();
    }

    private Reply signature() throws Exception {
        return signature(xShip, y, z);
    }

    /** The probe answers `isBody:false` with every figure zero where there is no body, so that is
     *  refused here rather than read as a ship that radiates nothing. */
    private Reply signature(int x, int y, int z) throws Exception {
        Reply resp = read("stellurgytest heat signature 0 " + x + " " + y + " " + z).requireOk();
        requireArranged("no body at " + x + " " + y + " " + z + ": " + resp, resp.bool("isBody"));
        return resp;
    }

    /** Charge the loop and advance one tick in ONE call - see `heat cycle` on why it must be one. */
    private Reply cycle(long charge) throws Exception {
        Reply cycled = act("stellurgytest heat cycle 0 " + xShip + " " + y + " " + z + " " + charge + " 1").requireOk();
        requireArranged("heat cycle found no loop: " + cycled, cycled.bool("inLoop"));
        return cycled;
    }

    private Reply loopInfo() throws Exception {
        return read("stellurgytest subnet info heat 0 " + xShip + " " + y + " " + z);
    }

    private void place(int x, int y, int z, String block, String meta) throws Exception {
        Reply resp = arrange("stellurgytest place 0 " + x + " " + y + " " + z + " " + block
                + (meta == null ? "" : " " + meta)).requireOk();
        assertTrue(block + " place failed at " + x + " " + y + " " + z + ": " + resp, resp.bool("placed"));
    }

    /**
     * INV-HEAT-31: a configuration asking for a perfectly cold skin is refused — with the hull fraction
     * set to zero, the cabin still shows through the skin, so no setting makes a hull as cold as the sky
     * around it.
     *
     * <p>One heat pipe standing inside a {@link SealedRoom}, so the room is the compartment its body
     * encloses. With {@code shipHeatHullSkinFraction} set to 0 the room's air is set to two temperatures
     * in turn (its gases kept as they are), and the body's signature is read after each: cabin and skin
     * from ONE reply each. The environment is a body's average temperature, which does not move between
     * two reads, so the skin can only move between them by what of the cabin reaches it. Zero would mean
     * the configuration was obeyed; the clause is that it is not.</p>
     *
     * <p>What this does not see: how much is let through (the floor's size is the production
     * parameter's, not the contract's); a ship (the room stands on the world, where a body is the loops
     * that share a compartment).</p>
     */
    @Pins("INV-HEAT-31")
    @RedWitness(verdict = "the room must seal so its air is a compartment",
            member = "SealedZone#tick", at = "checkSeal(handler, anchor);", replacedBy = "",
            fails = "the room must seal so its air is a compartment", on = "2026-10-26")
    @RedWitness(verdict = "a configuration asking for a perfectly cold skin is refused",
            member = "ThermalBody#skinFraction",
            at = "return Math.max(MIN_SKIN_FRACTION, Math.min(1.0D, asked));",
            replacedBy = "return Math.min(1.0D, asked);",
            fails = "a configuration asking for a perfectly cold skin is refused", on = "2026-10-26")
    @Test
    public void aConfigurationAskingForAPerfectlyColdSkinIsRefused() throws Exception {
        FixtureSite site = clearedSite(4, 6, "a sealed room with one heat pipe in it");
        SealedRoom room = SealedRoom.shell(c -> arrange(c).raw(), 0, site.x + 2, site.y + 2, site.z, 3, 2, 3);
        int pipeX = room.maxX;
        int pipeY = room.minY;
        int pipeZ = room.maxZ;
        Reply pipe = Reply.of(arrange("stellurgytest place 0 " + pipeX + " " + pipeY + " " + pipeZ
                + " stellurgy:heatPipe").raw());
        requireArranged("a heat pipe must stand inside the room: " + pipe, pipe.bool("placed"));

        Events events = new Events(c -> read(c).raw(), ticks -> GameTicks.advanceWorld(client(), 0, ticks),
                evictionReports());
        long mark = events.mark();
        room.placeVent(c -> arrange(c).raw());
        // The sealed answer comes at least a world tick after the pipe registered, so the heat domain's
        // rebuild, which runs on the tick after a node registers, has run by then.
        String sealedRecord = events.awaitRecordWithFields(mark, "zone_seal_checked",
                "the room must seal so its air is a compartment the pipe's body encloses", SEAL_CHECK_BUDGET_TICKS,
                "pos", room.ventPos(), "answered", "true");
        requireArranged("the room must seal: " + sealedRecord, "true".equals(Events.text(sealedRecord, "sealed")));

        Reply set = arrange("stellurgytest config set shipHeatHullSkinFraction 0").requireOk();
        try {
            Reply warm = signatureWithCabinAt(room, pipeX, pipeY, pipeZ, 400_000L);
            Reply hot = signatureWithCabinAt(room, pipeX, pipeY, pipeZ, 600_000L);
            long cabinRise = hot.longInteger("cabinMilliK") - warm.longInteger("cabinMilliK");
            requireArranged("the cabin the body encloses must be the room's air, so raising the air raises"
                    + " the cabin: " + warm + " -> " + hot, cabinRise > 0);
            long skinRise = hot.longInteger("skinMilliK") - warm.longInteger("skinMilliK");
            assertTrue("a configuration asking for a perfectly cold skin is refused: with the fraction at 0"
                    + " the skin must still follow the cabin (cabin +" + cabinRise + " mK, skin +" + skinRise
                    + " mK): " + warm + " -> " + hot, skinRise > 0);
        } finally {
            arrange("stellurgytest config set shipHeatHullSkinFraction " + set.integer("oldValue")).requireOk();
        }
    }

    /**
     * Set the air of {@code room}'s zone to {@code milliK}, its gases kept as the zone holds them, and read
     * the signature of the body the block at {@code (x, y, z)} belongs to.
     */
    private Reply signatureWithCabinAt(SealedRoom room, int x, int y, int z, long milliK) throws Exception {
        Reply air = read("stellurgytest vent info 0 " + room.ventX() + " " + room.ventY() + " " + room.ventZ());
        requireArranged("the room's zone must hold air to keep: " + air, air.bool("ventHasAir"));
        Reply written = arrange("stellurgytest vent setair 0 " + room.ventX() + " " + room.ventY() + " "
                + room.ventZ() + " " + air.longInteger("ventAirN2") + " " + air.longInteger("ventAirO2") + " "
                + air.longInteger("ventAirCO2") + " " + milliK);
        requireArranged("the room's air must take the temperature: " + written, written.bool("ok"));
        Reply signature = read("stellurgytest heat signature 0 " + x + " " + y + " " + z);
        requireArranged("the pipe must be a body: " + signature, signature.bool("isBody"));
        return signature;
    }

    private void solve(int ticks) throws Exception {
        Reply solved = act("stellurgytest subnet solve heat 0 " + ticks).requireOk();
        assertEquals("solve failed: " + solved, ticks, solved.integer("ticksSolved"));
    }
}
