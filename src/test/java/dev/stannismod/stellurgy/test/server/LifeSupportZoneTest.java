package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.LegacyWitness;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.NotYetRed;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Wait;
import org.junit.Test;

import java.util.List;
import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static dev.stannismod.stellurgy.test.StellurgyTestConstants.ppm;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Life support as a placed machine rather than as arithmetic.
 *
 * <p>{@code AirStateTest} already pins the gas maths in isolation. What it cannot see is whether a
 * zone exists at all, whether the vent stays the authority over it, and whether a machine standing
 * in a room actually finds that room, moves its air, and stops where it is told to. Those are the
 * things here — including the combiner's governor, which is a refusal and so can only be told from
 * a broken machine by watching it act first and then decline.</p>
 */
public class LifeSupportZoneTest extends AbstractSharedServerTest {

    /** The Y and Z every helper here builds on, taken from this scenario's own site by
     *  {@link #stand}. A fresh instance per test method, so one scenario's never reaches another. */
    private int cyBase;
    private int czBase;
    /** The world the helpers build in: the overworld, unless a scenario says otherwise. */
    private int dim = 0;

    /**
     * EXPERIMENT doses, in living updates of the breathing player: two seconds, long enough for
     * respiration (once a second) to move at least one breath of gas, short enough that the room's
     * oxygen is nowhere near the hypoxia threshold. The subject and its control take one each.
     */
    private static final int NO_OXYGEN_BREATHING_TICKS = 40;
    private static final int CONTROL_BREATHING_TICKS = 40;

    /**
     * Ask for this scenario's site, prove its volume empty, and answer the X the fixture is centred
     * on. The room spans two blocks either side of that X and five blocks up from one above the
     * site; the jettison pocket reaches four either side, and its floor stands on the site's own Y.
     */
    private int stand(String what) throws Exception {
        FixtureSite site = clearedSite(4, 8, what);
        cyBase = site.y + 2;
        czBase = site.z + 2;
        return site.x + 2;
    }

    /** A maintained zone starts as sea-level air, and reports the pressure the mod has always
     *  reported for a pressurised room. This is the probe's own grounding: if it lied, the two
     *  tests below would be measuring nothing.
     */
    @RedWitness(verdict = "oxygen", member = "AirState#earthLike",
            at = "return new AirState(790_000 * PER_PPM, 210_000 * PER_PPM, 0L);",
            replacedBy = "return new AirState(790_000 * PER_PPM, 200_000 * PER_PPM, 0L);",
            fails = "a fresh maintained zone must hold sea-level oxygen", on = "2026-10-17")
    @RedWitness(verdict = "no CO2", member = "AirState#earthLike",
            at = "return new AirState(790_000 * PER_PPM, 210_000 * PER_PPM, 0L);",
            replacedBy = "return new AirState(790_000 * PER_PPM, 210_000 * PER_PPM, 1_000 * PER_PPM);",
            fails = "and no carbon dioxide at all", on = "2026-10-17")
    @RedWitness(verdict = "one atmosphere", member = "AirState#getPressureCentiAtm",
            at = "return (int) Math.min(Integer.MAX_VALUE, getTotalPressure() / (ONE_ATM / 100L));",
            replacedBy = "return (int) Math.min(Integer.MAX_VALUE, getTotalPressure() / (ONE_ATM / 101L));",
            fails = "its pressure must read as one atmosphere", on = "2026-10-17")
    @Test
    public void aSealedPoweredRoomHoldsBreathableAir() throws Exception {
        int cx = stand("a sealed room with a powered vent");
        buildSealableRoom(cx);
        placeVent(cx);
        injectEnergy(cx, 1_000_000);
        injectOxygen(cx, 16000);
        forceTickAndReseal(cx);

        Reply info = ventInfo(cx);
        assertEquals("a fresh maintained zone must hold sea-level oxygen: " + info,
                ppm(210_000), info.longInteger("airO2"));
        assertEquals("and no carbon dioxide at all: " + info, 0L, info.longInteger("airCO2"));
        assertEquals("its pressure must read as one atmosphere: " + info,
                100L, info.longInteger("airPressure"));
    }

    /** INV-ATM-19. Without power the vent never seals, so there is no zone — and therefore nothing
     *  for life support to act on. The probe reports -1 for "no zone", which is the distinction
     *  that matters: an unmaintained room is not a room full of stale air, it is a room the system
     *  has no opinion about.
     */
    @Pins("INV-ATM-07")
    @RedWitness(member = "TileOxygenVent#keepZone",
            at = "if (zone.tick(atmhandler, pos, isTurnedOn() && hasEnoughEnergy(getPowerPerOperation())))",
            replacedBy = "if (zone.tick(atmhandler, pos, isTurnedOn()))",
            fails = "an unpowered vent must not be maintaining a zone", on = "2026-10-17")
    @Test
    public void anUnpoweredRoomHasNoZoneForLifeSupportToTouch() throws Exception {
        int cx = stand("a sealed room with an unpowered vent");
        buildSealableRoom(cx);
        placeVent(cx);
        injectOxygen(cx, 16000);
        // Deliberately no energy.
        forceTickAndReseal(cx);

        Reply info = ventInfo(cx);
        assertEquals("an unpowered vent must not be maintaining a zone: " + info,
                -1L, info.longInteger("airO2"));
    }

    /** MECH-ATM-20 end to end: a powered recirculator standing in a stale room turns that room's
     *  CO2 back into oxygen and leaves solid carbon in its own slot.
     *
     *  <p>Not asserted here: that the oxygen comes back, because this room's vent tops it up toward
     *  sea level the whole time, so a rise in oxygen cannot be credited to the recirculator. That is
     *  {@link #aRecirculatorGivesBackOneOxygenForEachCarbonDioxideItTakes}, in a room the vent has
     *  nothing to add to.</p> */
    @RedWitness(verdict = "consumes", member = "TileAirRecirculator#performFunction",
            at = "long regenerated = air.regenerate(StellurgyConfiguration.getCurrentConfig().lifeSupportRecirculatorRate);",
            replacedBy = "long regenerated = 0L;",
            fails = "the recirculator must consume its room's CO2", on = "2026-10-17")
    @RedWitness(verdict = "pressure", member = "AirState#regenerate",
            at = "set(GasRegistry.OXYGEN, getOxygen() + converted);",
            replacedBy = "set(GasRegistry.OXYGEN, getOxygen() + 2L * converted);",
            fails = "regeneration must not change the room's pressure", on = "2026-10-17")
    @NotYetRed(prose = "{@code TileAirRecirculator#performFunction} at {@code handler.refreshDerivedAtmosphereAt(cell);} -> dropped"
            + " (the prose record's own break): the verdict \"a regenerated room must read as breathable\" stayed green"
            + " -- something else refreshes the published atmosphere since the record was taken, 2026-10-17")
    @RedWitness(verdict = "dust", member = "TileAirRecirculator#performFunction",
            at = "emitDust();",
            replacedBy = "",
            fails = "`slots` holds no element whose `item` is stellurgy:carbondust", on = "2026-10-17")
    @Test
    public void aRecirculatorClearsItsRoomsCarbonDioxideAndDropsDust() throws Exception {
        int cx = stand("a stale room with a recirculator in it");
        buildSealableRoom(cx);
        placeVent(cx);
        injectEnergy(cx, 1_000_000);
        injectOxygen(cx, 16000);
        forceTickAndReseal(cx);

        // Make the room stale: most of its oxygen already breathed into CO2.
        arrange("stellurgytest vent setair 0 " + cx + " " + cyBase + " " + czBase
                + " " + ppm(790_000) + " " + ppm(60_000) + " " + ppm(150_000)).requireOk();

        Reply before = ventInfo(cx);
        assertEquals("premise: the room is stale before the machine runs: " + before,
                ppm(150_000), before.longInteger("airCO2"));

        placeRecirculator(cx);
        injectEnergyAt(cx + 1, 1_000_000);
        // World time advances one second per 20 ticks and the machine acts on that cadence.
        forceTick(cx + 1, 400);

        Reply after = ventInfo(cx);
        long co2After = after.longInteger("airCO2");
        assertTrue("the recirculator must consume its room's CO2 (before=150000 after="
                + co2After + "): " + after, co2After < ppm(150_000));
        assertEquals("regeneration must not change the room's pressure: " + after,
                100L, after.longInteger("airPressure"));
        // The gases are only half the story: what damages the crew is the atmosphere the zone
        // PUBLISHES, and a room that has been regenerated must publish a breathable one.
        assertEquals("a regenerated room must read as breathable, not merely contain oxygen: " + after,
                "PressurizedAir", after.text("blobAtmosphere"));

        // Forge lowercases registry paths, so the id Java passes as "carbonDust" is stored — and
        // reported — as "carbondust".
        Reply slot = read("stellurgytest hatch read 0 " + (cx + 1) + " " + cyBase + " " + czBase);
        assertTrue("the carbon it removed from the air must appear as dust: " + slot,
                slot.element("slots", "item", "stellurgy:carbondust").integer("count") >= 1);
    }

    /** The half of regeneration the stale room above cannot see: the oxygen a recirculator puts back is
     *  the carbon dioxide it took, one for one.
     *
     *  <p>The room is arranged so that nothing ELSE can put oxygen in it. Its vent tops a room up
     *  toward sea level, and only while it is below that; this room starts with sea-level oxygen plus
     *  carbon dioxide on top, and regeneration only ever raises its oxygen, so the vent has nothing to
     *  add at any point. That is measured before the machine arrives, not assumed: a window with the
     *  vent alone must leave the oxygen where it was.</p>
     */
    @RedWitness(member = "AirState#regenerate",
            at = "set(GasRegistry.OXYGEN, getOxygen() + converted);",
            replacedBy = "set(GasRegistry.OXYGEN, getOxygen());",
            fails = "the oxygen must come back, one for one with the carbon dioxide the recirculator took", on = "2026-10-17")
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.advance(client(), GameTicks.server(), 20);",
            why = "two reads with the vent alone between them, ventAloneBefore and before. The vent's top-up is"
                    + " the only other thing that puts oxygen into this room, it works per server tick, and at"
                    + " this room's size it would add tens of ppm on each of them — so an unchanged reading"
                    + " across twenty ticks says the vent is not adding, which no single read could say.")
    public void aRecirculatorGivesBackOneOxygenForEachCarbonDioxideItTakes() throws Exception {
        int cx = stand("a room at sea-level oxygen plus carbon dioxide, with a recirculator in it");
        buildSealableRoom(cx);
        placeVent(cx);
        injectEnergy(cx, 1_000_000);
        injectOxygen(cx, 16000);
        forceTickAndReseal(cx);

        arrange("stellurgytest vent setair 0 " + cx + " " + cyBase + " " + czBase
                + " " + ppm(730_000) + " " + ppm(210_000) + " " + ppm(60_000)).requireOk();

        Reply ventAloneBefore = ventInfo(cx);
        GameTicks.advance(client(), GameTicks.server(), 20);
        Reply before = ventInfo(cx);
        requireArranged("premise: the vent alone must add no oxygen to this room, or the oxygen below"
                        + " could be the vent's: " + ventAloneBefore + " → " + before,
                before.longInteger("airO2") == ventAloneBefore.longInteger("airO2"));
        long o2Before = before.longInteger("airO2");
        long co2Before = before.longInteger("airCO2");

        placeRecirculator(cx);
        injectEnergyAt(cx + 1, 1_000_000);
        forceTick(cx + 1, 400);

        Reply after = ventInfo(cx);
        long taken = co2Before - after.longInteger("airCO2");
        long gained = after.longInteger("airO2") - o2Before;
        assertTrue("the oxygen must come back, one for one with the carbon dioxide the recirculator took"
                        + " (took " + taken + ", oxygen rose " + gained + "): " + before + " → " + after,
                gained > 0 && gained == taken);
    }

    /** MECH-ATM-21 split: a separator standing in a stale room draws its CO2 into its own tank.
     *  The unit tests prove the arithmetic; this proves the machine finds the room at all, which
     *  is precisely what the recirculator got wrong twice.
     */
    @RedWitness(verdict = "pulls CO2", member = "TileGasSeparator#split",
            at = "if (!moveToTank(air, cell, StellurgyFluids.fluidCarbonDioxide, rate))",
            replacedBy = "if (Boolean.TRUE)",
            fails = "the separator must pull CO2 out of the room", on = "2026-10-19")
    @RedWitness(verdict = "spares oxygen", member = "TileGasSeparator#moveToTank",
            at = "? air.drawCarbonDioxide(take)",
            replacedBy = "? air.drawCarbonDioxide(take) + air.drawOxygen(take)",
            fails = "and must not touch the oxygen the crew are breathing", on = "2026-10-17")
    @RedWitness(verdict = "into its tank", member = "TileGasSeparator#moveToTank",
            at = "fill(new FluidStack(gas, Math.min(accepted, volumeFor(taken, cell))), true);",
            replacedBy = "",
            fails = "`tanks` holds no element whose `fluid` is carbon_dioxide", on = "2026-10-17")
    @Test
    public void aSeparatorDrawsItsRoomsCarbonDioxideIntoItsTank() throws Exception {
        int cx = stand("a stale room with a separator in it");
        buildSealableRoom(cx);
        placeVent(cx);
        injectEnergy(cx, 1_000_000);
        injectOxygen(cx, 16000);
        forceTickAndReseal(cx);

        arrange("stellurgytest vent setair 0 " + cx + " " + cyBase + " " + czBase
                + " " + ppm(790_000) + " " + ppm(60_000) + " " + ppm(150_000)).requireOk();

        placeSeparator(cx);
        injectEnergyAt(cx + 1, 1_000_000);
        forceTick(cx + 1, 200);

        Reply after = ventInfo(cx);
        long co2After = after.longInteger("airCO2");
        assertTrue("the separator must pull CO2 out of the room (before=150000 after="
                + co2After + "): " + after, co2After < ppm(150_000));
        // A floor, not an equality. The vent maintaining this room restores oxygen while the
        // separator runs, and that is not the separator touching it; what the clause forbids is the
        // separator drawing the crew's oxygen, which a floor still catches.
        assertTrue("and must not touch the oxygen the crew are breathing: " + after,
                after.longInteger("airO2") >= ppm(60_000));

        Reply tank = read("stellurgytest fluid stored 0 " + (cx + 1) + " " + cyBase + " " + czBase);
        assertTrue("the gas it removed must be in its tank as carbon dioxide: " + tank,
                tank.element("tanks", "fluid", "carbon_dioxide").longInteger("amount") > 0);
    }

    /** MECH-ATM-21 combine: the other direction. A separator flipped to combine puts the gas in
     *  its tank back into the room — which is what makes a stripped cabin habitable again, and is
     *  the half of the machine no test had ever driven in a world.
     *
     *  <p>Not asserted here: that the room's oxygen rises, because this room's vent tops it up toward
     *  sea level meanwhile, so a rise cannot be credited to the separator. The separator's own
     *  delivery is pinned by {@link #theCombinerRefusesToPushOxygenPastTheSafeCeiling}, whose room
     *  starts above what the vent tops up to.</p> */
    @RedWitness(verdict = "breathable again", member = "TileGasSeparator#performFunction",
            at = "handler.refreshDerivedAtmosphereAt(cell);",
            replacedBy = "",
            fails = "and the room must become breathable again", on = "2026-10-17")
    @RedWitness(verdict = "left its tank", member = "TileGasSeparator#combine",
            at = "drain(volumeFor(admitted, cell), true);",
            replacedBy = "",
            fails = "the oxygen it gave the room must have left its tank", on = "2026-10-17")
    @Test
    public void aSeparatorInCombineModeGivesItsOxygenBackToTheRoom() throws Exception {
        int cx = stand("a stripped room with a combining separator in it");
        buildSealableRoom(cx);
        placeVent(cx);
        injectEnergy(cx, 1_000_000);
        injectOxygen(cx, 16000);
        forceTickAndReseal(cx);

        // A room whose oxygen has been stripped out: still pressurised by its nitrogen, but not
        // breathable. This is the state a split-mode separator leaves behind.
        arrange("stellurgytest vent setair 0 " + cx + " " + cyBase + " " + czBase
                + " " + ppm(790_000) + " " + ppm(60_000) + " 0").requireOk();
        Reply before = ventInfo(cx);
        assertEquals("premise: the room must start un-breathable: " + before,
                "lowO2", before.text("blobAtmosphere"));

        placeSeparator(cx);
        injectEnergyAt(cx + 1, 1_000_000);
        arrange("stellurgytest fluid inject 0 " + (cx + 1) + " " + cyBase + " "
                + czBase + " oxygen 8000").requireOk();

        flipMode(cx + 1);
        Reply mode = separatorInfo(cx + 1);
        assertTrue("premise: the sneak-click must have put it in combine mode: " + mode,
                mode.bool("combining"));
        assertTrue("premise: it must have found the room it stands in: " + mode,
                mode.bool("hasServedCell"));

        forceTick(cx + 1, 200);

        Reply after = ventInfo(cx);
        assertEquals("and the room must become breathable again: " + after,
                "PressurizedAir", after.text("blobAtmosphere"));

        Reply tank = separatorInfo(cx + 1);
        assertTrue("the oxygen it gave the room must have left its tank: " + tank,
                tank.longInteger("tankAmount") < 8000);
    }

    /** MECH-ATM-21 governor — the reason the combiner exists. Oxygen is admitted only up to the
     *  configured ceiling, so a cabin cannot be enriched into a fire hazard however much gas is
     *  piped at it. Pinned as "climbs, then stops exactly at the ceiling with gas to spare": a
     *  machine that simply did nothing would satisfy "never exceeds" without governing anything.
     *
     * Pins INV-ATM-21 (fire and lungs are two different questions about the same gas).
     */
    @Pins("INV-ATM-21")
    @RedWitness(verdict = "at the ceiling", member = "TileGasSeparator#combine",
            at = "long admitted = Math.min(available, air.oxygenHeadroom());",
            replacedBy = "long admitted = available;",
            fails = "oxygen must stop exactly at the ceiling", on = "2026-10-17")
    @RedWitness(verdict = "delivered", member = "TileGasSeparator#combine",
            at = "air.addOxygen(admitted, fromTheTank);",
            replacedBy = "",
            fails = "oxygen must stop exactly at the ceiling", on = "2026-10-17")
    @RedWitness(verdict = "stays breathable", member = "AirState#oxygenRung",
            at = "if (oxidiser > config.lifeSupportMaxPartialO2)",
            replacedBy = "if (oxidiser >= config.lifeSupportMaxPartialO2)",
            fails = "and the room must stay breathable rather than turn oxygen-toxic", on = "2026-10-17")
    @RedWitness(verdict = "not dry", member = "TileGasSeparator#combine",
            at = "if (admitted <= 0L) return;",
            replacedBy = "if (admitted <= 0L) { drain(Integer.MAX_VALUE, true); return; }",
            fails = "it must have stopped because of the ceiling, not because the tank ran dry", on = "2026-10-17")
    @Test
    public void theCombinerRefusesToPushOxygenPastTheSafeCeiling() throws Exception {
        long ceiling = configValue("lifeSupportMaxPartialO2");
        long start = ceiling - ppm(40_000);

        int cx = stand("a room just under the oxygen ceiling, with a combining separator");
        buildSealableRoom(cx);
        placeVent(cx);
        injectEnergy(cx, 1_000_000);
        injectOxygen(cx, 16000);
        forceTickAndReseal(cx);

        arrange("stellurgytest vent setair 0 " + cx + " " + cyBase + " " + czBase
                + " " + ppm(790_000) + " " + start + " 0").requireOk();

        placeSeparator(cx);
        injectEnergyAt(cx + 1, 1_000_000);
        arrange("stellurgytest fluid inject 0 " + (cx + 1) + " " + cyBase + " "
                + czBase + " oxygen 8000").requireOk();

        flipMode(cx + 1);
        // Far longer than the two operations the gap needs: the machine must stop by decision,
        // not by running out of time.
        forceTick(cx + 1, 400);

        Reply after = ventInfo(cx);
        long o2After = after.longInteger("airO2");
        assertEquals("oxygen must stop exactly at the ceiling — climbing from " + start
                + " and no further than " + ceiling + ": " + after, ceiling, o2After);
        assertEquals("and the room must stay breathable rather than turn oxygen-toxic: " + after,
                "PressurizedAir", after.text("blobAtmosphere"));

        Reply tank = separatorInfo(cx + 1);
        assertTrue("it must have stopped because of the ceiling, not because the tank ran dry: "
                + tank, tank.longInteger("tankAmount") > 0);
    }

    // ─── helpers ───────────────────────────────────────────────────────

    /**
     * The carbon has somewhere to go. A scrubber's output slot backs the machine up when it fills,
     * so a closed air loop is only closed if the dust can leave the ship — this is that exit.
     *
     * <p>The assertion is deliberately about the WORLD and not about the slot: an emptied slot is
     * equally consistent with a port that simply voided its cargo, and "the dust was deleted" is
     * not the contract. {@code ejected} counts loose item entities beside the port.</p>
     */
    @RedWitness(verdict = "no obstruction", member = "EjectionPort#obstructionDistance",
            at = "return HullClearance.obstructionDistance(world, pos, facing, clearance);",
            replacedBy = "return Math.max(1, HullClearance.obstructionDistance(world, pos, facing, clearance));",
            fails = "a port with a clear exit must report no obstruction", on = "2026-10-17")
    @RedWitness(verdict = "slot empty", member = "TileJettisonPort#update",
            at = "setInventorySlotContents(0, ItemStack.EMPTY);",
            replacedBy = "",
            fails = "and its slot must be empty afterwards", on = "2026-10-17")
    @RedWitness(verdict = "in the world", member = "EjectionPort#eject",
            at = "return world.spawnEntity(item);",
            replacedBy = "return true;",
            fails = "the dust must exist in the world as a jettisoned item", on = "2026-10-17")
    @Test
    public void aJettisonPortThrowsItsCargoOverboard() throws Exception {
        int cx = stand("a jettison port with a clear exit");
        clearAirPocket(cx);
        placeJettisonPort(cx);

        Reply loaded = arrange("stellurgytest jettison load 0 " + cx + " " + cyBase + " " + czBase
                + " stellurgy:carbonDust 1");
        assertTrue("the port must accept a stack: " + loaded, loaded.ok());

        forceTick(cx, 25);

        Reply info = read("stellurgytest jettison info 0 " + cx + " " + cyBase + " " + czBase);
        assertEquals("a port with a clear exit must report no obstruction: " + info,
                0, info.integer("obstruction"));
        assertEquals("and its slot must be empty afterwards: " + info, 0, info.integer("heldCount"));
        assertTrue("the dust must exist in the world as a jettisoned item — an empty slot alone is"
                + " what voiding it would also look like: " + info, info.integer("ejected") >= 1);
    }

    /**
     * The counter-test, and the one that makes the port safe to build badly: a port whose exit is
     * blocked HOLDS its cargo instead of firing into the wall or quietly voiding it.
     */
    @RedWitness(verdict = "obstruction", member = "EjectionPort#obstructionDistance",
            at = "return HullClearance.obstructionDistance(world, pos, facing, clearance);",
            replacedBy = "return 0;",
            fails = "a walled-in port must report where the obstruction is", on = "2026-10-17")
    @RedWitness(verdict = "held", member = "TileJettisonPort#update",
            at = "if (obstruction != 0 || held.isEmpty())",
            replacedBy = "if (held.isEmpty())",
            fails = "and it must still be holding the dust", on = "2026-10-17")
    @RedWitness(verdict = "nothing jettisoned", member = "TileJettisonPort#update",
            at = "if (obstruction != 0 || held.isEmpty())",
            replacedBy = "if (obstruction != 0 && !held.isEmpty()) { EjectionPort.eject(world, pos, facing, held.copy()); } if (obstruction != 0 || held.isEmpty())",
            fails = "with nothing jettisoned", on = "2026-10-17")
    @Test
    public void aBlockedJettisonPortHoldsItsCargo() throws Exception {
        int cx = stand("a jettison port walled in on every side");
        clearAirPocket(cx);
        placeJettisonPort(cx);
        // Wall it in on every side, so the outcome does not depend on which way the port was placed.
        arrange("stellurgytest fill 0 " + (cx - 1) + " " + (cyBase - 1) + " " + (czBase - 1)
                + " " + (cx + 1) + " " + (cyBase + 1) + " " + (czBase + 1)
                + " minecraft:stone").requireOk();
        placeJettisonPort(cx);

        arrange("stellurgytest jettison load 0 " + cx + " " + cyBase + " " + czBase
                + " stellurgy:carbonDust 1").requireOk();
        forceTick(cx, 25);

        Reply info = read("stellurgytest jettison info 0 " + cx + " " + cyBase + " "
                + czBase);
        assertTrue("a walled-in port must report where the obstruction is: " + info,
                info.integer("obstruction") > 0);
        assertEquals("and it must still be holding the dust: " + info, 1, info.integer("heldCount"));
        assertEquals("with nothing jettisoned: " + info, 0, info.integer("ejected"));
    }

    /**
     * A sealed room whose vent has no oxygen to give is still breathed down by whoever is in it.
     * The vent's tank is the room's SUPPLY; the room's air is what the crew consume, and a supply
     * that is empty does not stop the consuming — that is the whole danger of a supply failure.
     *
     * <p>Observed as a WINDOW on the zone's carbon dioxide: respiration turns oxygen into CO2 one
     * breath at a time, and nothing else in this room touches CO2 (no plant, no recirculator, no
     * scrubber; a vent adds oxygen only). One breath is
     * {@code lifeSupportRespirationRate / zone volume}, the same division {@code respire} makes, so
     * "rose by at least one breath" separates "breathed" from "frozen" exactly. The breathing
     * entity is the probe's player, driven by {@code player tick-living}: the same
     * {@code LivingUpdateEvent} a ticking player raises, on whose arrival production decides
     * whether to respire.</p>
     *
     * <p>The CONTROL is the same window once the tank holds oxygen, read AFTER the subject's and
     * asserted before it: if the subject leg reads zero, the control says whether the probe's player
     * breathes in this room at all, and an instrument that never fired is not reported as the
     * defect.</p>
     */
    @Pins({"CON-C21-19", "INV-ATM-09"})
    @RedWitness(member = "TileOxygenVent#isMaintainingAtmosphere", at = "return zone.isSealed();",
            replacedBy = "return zone.isSealed() && hasFluid;",
            fails = "a room whose vent has no oxygen must still be breathed down", on = "2026-10-05")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "breathe(NO_OXYGEN_BREATHING_TICKS);",
            why = "the dose is that many living updates of the player in the room; respiration posts no record"
                    + " per breath for a link to close on, and the CO2 difference over the dose is the reading.")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "breathe(CONTROL_BREATHING_TICKS);",
            why = "the control's dose, the same number of living updates once the vent is supplied.")
    @Test
    public void aRoomWhoseVentHasNoOxygenIsStillBreathedDown() throws Exception {
        int cx = stand("a sealed room whose vent has no oxygen to give");
        buildSealableRoom(cx);
        placeVent(cx);
        injectEnergy(cx, 1_000_000);
        forceTickAndReseal(cx);

        Reply sealed = ventInfo(cx);
        requireArranged("the room must be a sealed zone whose vent holds no oxygen: " + sealed,
                sealed.bool("isSealed") && sealed.integer("fluidAmount") == 0
                        && sealed.integer("blobSize") > 0 && "zone".equals(sealed.text("airSource")));
        long breath = configValue("lifeSupportRespirationRate") / sealed.integer("blobSize");
        requireArranged("one breath must move a measurable amount of gas in this room: " + breath,
                breath > 0L);

        // The breathing player, standing in the room.
        act("stellurgytest player ensure-fake 0 " + cx + " " + (cyBase + 1) + " " + czBase).requireOk();

        long before = ventInfo(cx).longInteger("airCO2");
        breathe(NO_OXYGEN_BREATHING_TICKS);
        long after = ventInfo(cx).longInteger("airCO2");

        // CONTROL: the same room with oxygen in the tank, where the vent supplies it.
        injectOxygen(cx, 1000);
        forceTick(cx, 1);
        long controlBefore = ventInfo(cx).longInteger("airCO2");
        breathe(CONTROL_BREATHING_TICKS);
        long controlAfter = ventInfo(cx).longInteger("airCO2");
        requireArranged("the probe's player must breathe in this room once the vent is supplied"
                        + " (CO2 " + controlBefore + " -> " + controlAfter + ", one breath " + breath + ")",
                controlAfter - controlBefore >= breath);

        assertTrue("a room whose vent has no oxygen must still be breathed down: CO2 " + before
                + " -> " + after + ", one breath is " + breath, after - before >= breath);
    }

    /**
     * A vent pays its tank only for oxygen it actually lets into the room. A room already at sea
     * level lacks nothing, so a vent standing in one spends nothing, however long it runs.
     *
     * <p>Fresh air here is the world's own: this room stands in the overworld, whose outdoor air is
     * sea-level Earth air, and a new zone holds what was in its place — which the reading at the head
     * confirms rather than assumes.</p>
     */
    @Pins("CON-C21-21")
    @RedWitness(verdict = "spends nothing", member = "TileOxygenVent#supplyOxygen", at = "if (missing <= 0L)",
            replacedBy = "this.drain((int) Math.ceil(volume * FLOW_PER_BLOCK), true); if (missing <= 0L)",
            fails = "a vent must spend nothing on a room that lacks nothing", on = "2026-10-05")
    @RedWitness(verdict = "pays when lacking", member = "TileOxygenVent#supplyOxygen", at = "if (missing <= 0L)",
            replacedBy = "if (Boolean.TRUE)",
            fails = "and the same vent must pay out of its tank once the room lacks oxygen", on = "2026-10-19")
    @Test
    public void aVentSpendsNothingOnARoomThatLacksNothing() throws Exception {
        int cx = stand("a sealed room already at sea level, with a full vent");
        buildSealableRoom(cx);
        placeVent(cx);
        injectEnergy(cx, 1_000_000);
        injectOxygen(cx, 1000);
        forceTickAndReseal(cx);

        Reply full = ventInfo(cx);
        requireArranged("the room must be a sealed zone at sea-level oxygen: " + full,
                full.bool("isSealed") && full.longInteger("airO2") == ppm(210_000));
        int tankBefore = full.integer("fluidAmount");

        forceTick(cx, 100);

        Reply after = ventInfo(cx);
        assertEquals("a vent must spend nothing on a room that lacks nothing: " + after,
                tankBefore, after.integer("fluidAmount"));

        // The same tank, read the same way, once the room DOES lack oxygen: it pays. Without this
        // half "nothing was spent" would also be what a vent that never spends looks like.
        arrange("stellurgytest vent setair " + dim + " " + cx + " " + cyBase + " " + czBase
                + " " + ppm(790_000) + " " + ppm(150_000) + " 0").requireOk();
        forceTick(cx, 20);
        Reply lacking = ventInfo(cx);
        assertTrue("and the same vent must pay out of its tank once the room lacks oxygen: " + lacking,
                lacking.integer("fluidAmount") < tankBefore
                        && lacking.longInteger("airO2") > ppm(150_000));
    }

    /**
     * A room sealed where there is no air holds no air. Sealing a volume closes it; it does not fill
     * it, so on an airless world a new zone starts as vacuum and has only what a supply puts in.
     *
     * <p>Built on Luna, the shared server's airless moon, found by name. The site is this scenario's
     * own plot, read in Luna's world: the allocator's horizontal non-overlap does not depend on the
     * dimension.</p>
     */
    @Pins("CON-C21-20")
    @RedWitness(verdict = "no oxygen", member = "SealedZone#airAround",
            at = "return around == null ? AirState.vacuum() : around.copy();",
            replacedBy = "return AirState.earthLike();",
            fails = "a room sealed on an airless world must hold no oxygen", on = "2026-10-05")
    @RedWitness(verdict = "no air at all", member = "SealedZone#airAround",
            at = "return around == null ? AirState.vacuum() : around.copy();",
            replacedBy = "return new AirState(790_000 * AirState.PER_PPM, 0L, 0L);",
            fails = "and no air at all", on = "2026-10-05")
    @RedWitness(verdict = "supplied", member = "TileOxygenVent#supplyOxygen", at = "if (missing <= 0L)",
            replacedBy = "if (Boolean.TRUE)",
            fails = "oxygen must reach the room once its vent's tank pays for it", on = "2026-10-19")
    @Test
    public void aRoomSealedOnAnAirlessWorldStartsAsVacuum() throws Exception {
        Reply luna = read("stellurgytest planet named Luna");
        requireArranged("the shared server must have a world named Luna: " + luna,
                luna.arrayLength("dims") == 1);
        int lunaDim = (int) luna.arrayNumber("dims", 0);
        int outdoors = planetIntField(lunaDim, "atmosphereDensity");
        requireArranged("Luna must keep no air (atmosphereDensity " + outdoors + ")", outdoors == 0);

        FixtureSite plot = site();
        // Keeps the DIMENSION loaded, putting the probe's player beside the room; nobody breathes,
        // because nothing drives his living update here. It does not keep the room's CHUNKS: the
        // player is never added to the world's chunk map, and a world nobody watches that cannot be
        // respawned in queues every chunk for unloading each tick (`PlayerChunkMap#tick`). A room
        // unloaded between two probe calls comes back as a fresh vent that has not sealed yet.
        act("stellurgytest player ensure-fake " + lunaDim + " " + plot.x + " " + (plot.y + 8) + " "
                + plot.z).requireOk();
        java.util.List<String> heldChunks = new java.util.ArrayList<>();
        for (int chunkX = plot.x >> 4; chunkX <= (plot.x + 4) >> 4; chunkX++) {
            for (int chunkZ = plot.z >> 4; chunkZ <= (plot.z + 4) >> 4; chunkZ++) {
                String chunk = lunaDim + " " + chunkX + " " + chunkZ;
                arrange("stellurgytest chunk forceload " + chunk).requireOk();
                heldChunks.add(chunk);
            }
        }
        try {
            roomOnLunaStartsAsVacuum(plot, lunaDim);
        } finally {
            for (String chunk : heldChunks) {
                arrange("stellurgytest chunk release " + chunk);
            }
        }
    }

    private void roomOnLunaStartsAsVacuum(FixtureSite plot, int lunaDim) throws Exception {
        FixtureSite lunar = FixtureSite.openAir(lunaDim, plot.x, plot.z);
        lunar.requireClear(c -> arrange(c).raw(), 4, 8, "a sealed room on Luna");
        dim = lunaDim;
        cyBase = plot.y + 2;
        czBase = plot.z + 2;
        int cx = plot.x + 2;
        buildSealableRoom(cx);
        placeVent(cx);
        injectEnergy(cx, 1_000_000);
        forceTickAndReseal(cx);

        Reply sealed = ventInfo(cx);
        requireArranged("the room must be a sealed zone: " + sealed,
                sealed.bool("isSealed") && "zone".equals(sealed.text("airSource")));
        assertEquals("a room sealed on an airless world must hold no oxygen: " + sealed,
                0L, sealed.longInteger("airO2"));
        assertEquals("and no air at all: " + sealed, 0L, sealed.longInteger("airPressure"));

        // The same reading once a supply pays: oxygen arrives, and only what the tank gave. Without
        // this half a zero would also be what a probe that cannot see this zone's air reads.
        int given = 1000;
        injectOxygen(cx, given);
        forceTick(cx, 20);
        Reply supplied = ventInfo(cx);
        assertTrue("oxygen must reach the room once its vent's tank pays for it: " + supplied,
                supplied.longInteger("airO2") > 0L && supplied.integer("fluidAmount") < given);
    }

    /** Raise the probe player's living update for {@code ticks} server ticks, and wait them out. */
    private void breathe(int ticks) throws Exception {
        act("stellurgytest player tick-living " + ticks).requireOk();
        GameTicks.advance(client(), GameTicks.server(), ticks + 2);
    }

    /** Open sky around the port, on a stone floor, so its exit is clear whichever way it faces. */
    private void clearAirPocket(int cx) throws Exception {
        arrange("stellurgytest fill 0 " + (cx - 4) + " " + (cyBase - 1) + " " + (czBase - 4)
                + " " + (cx + 4) + " " + (cyBase + 4) + " " + (czBase + 4) + " minecraft:air").requireOk();
        arrange("stellurgytest fill 0 " + (cx - 4) + " " + (cyBase - 2) + " " + (czBase - 4)
                + " " + (cx + 4) + " " + (cyBase - 2) + " " + (czBase + 4) + " minecraft:stone").requireOk();
    }

    private void placeJettisonPort(int cx) throws Exception {
        place(cx, "stellurgy:jettisonPort");
    }

    private void buildSealableRoom(int cx) throws Exception {
        int by = cyBase, bz = czBase;
        arrange("stellurgytest fill " + dim + " " + (cx - 2) + " " + (by - 1) + " " + (bz - 2)
                + " " + (cx + 2) + " " + by + " " + (bz + 2) + " minecraft:stone").requireOk();
        for (int yy = by + 1; yy <= by + 2; yy++) {
            arrange("stellurgytest fill " + dim + " " + (cx - 2) + " " + yy + " " + (bz - 2)
                    + " " + (cx + 2) + " " + yy + " " + (bz + 2) + " minecraft:stone").requireOk();
            arrange("stellurgytest fill " + dim + " " + (cx - 1) + " " + yy + " " + (bz - 1)
                    + " " + (cx + 1) + " " + yy + " " + (bz + 1) + " minecraft:air").requireOk();
        }
        arrange("stellurgytest fill " + dim + " " + (cx - 2) + " " + (by + 3) + " " + (bz - 2)
                + " " + (cx + 2) + " " + (by + 3) + " " + (bz + 2) + " minecraft:stone").requireOk();
    }

    private void placeVent(int cx) throws Exception {
        place(cx, "stellurgy:oxygenVent");
    }

    /** Placed one block along, inside the same sealed volume as the vent. */
    private void placeRecirculator(int cx) throws Exception {
        place(cx + 1, "stellurgy:airRecirculator");
    }

    private void placeSeparator(int cx) throws Exception {
        place(cx + 1, "stellurgy:gasSeparator");
    }

    private void place(int x, String block) throws Exception {
        Reply resp = arrange("stellurgytest place " + dim + " " + x + " " + cyBase + " " + czBase + " " + block)
                .requireOk();
        assertTrue(block + " place failed: " + resp, resp.bool("placed"));
    }

    private void injectEnergy(int cx, int amount) throws Exception {
        injectEnergyAt(cx, amount);
    }

    private void injectEnergyAt(int x, int amount) throws Exception {
        arrange("stellurgytest energy inject " + dim + " " + x + " " + cyBase + " " + czBase + " " + amount);
    }

    private void injectOxygen(int cx, int amount) throws Exception {
        arrange("stellurgytest fluid inject " + dim + " " + cx + " " + cyBase + " " + czBase
                + " oxygen " + amount).requireOk();
    }

    /**
     * Force-ticks a machine and CHECKS that it was there to tick.
     * <p>
     * The probe answers {@code {"error":"tile not ITickable","tile":"null"}} when the chunk has gone
     * — and an unchecked force-tick makes that indistinguishable from the machine declining to act,
     * which is exactly the shape several assertions here are testing for. Measured 2026-08-16: a
     * combiner scenario read as "the machine stopped at its ceiling" when in truth nothing had
     * ticked at all.
     */
    private void forceTick(int x, int ticks) throws Exception {
        act("stellurgytest tile force-tick " + dim + " " + x + " " + cyBase + " " + czBase + " " + ticks)
                .requireOk();
    }

    private void forceTickAndReseal(int cx) throws Exception {
        forceTick(cx, 1);
        arrange("stellurgytest vent reseal " + dim + " " + cx + " " + cyBase + " " + czBase).requireOk();
        forceTick(cx, 5);
    }

    private Reply ventInfo(int cx) throws Exception {
        return read("stellurgytest vent info " + dim + " " + cx + " " + cyBase + " " + czBase);
    }

    private Reply separatorInfo(int x) throws Exception {
        return read("stellurgytest separator info 0 " + x + " " + cyBase + " " + czBase);
    }

    /** The production toggle: a sneak-right-click on the block, through the block's own
     *  onBlockActivated. Calling toggleMode() on the tile would skip the dispatch that decides
     *  whether a click means "open me" or "flip me", which is the part a player uses. */
    private void flipMode(int x) throws Exception {
        Reply resp = act("stellurgytest block activate 0 " + x + " " + cyBase + " " + czBase + " true");
        assertTrue("sneak-click failed: " + resp, resp.bool("handled"));
    }

    private long configValue(String key) throws Exception {
        return read("stellurgytest config get " + key).requireOk().longInteger("value");
    }

    // ---- tier 2: scrubbers beside an oxygen vent -------------------------------------------------
    //
    // The room these scenarios stand in: a stone shell on a two-layer floor, its upper floor layer
    // holding the vent with a scrubber on either side of it. The second layer is there so the room
    // seals whatever the seal check makes of a scrubber block: a scrubber it counts as open air is a
    // pocket closed by the layer below, not a hole.

    /**
     * The vent's scrub interval, in ticks it can pay for: {@code TileOxygenVent#SCRUB_TICKS} at
     * {@code SCRUB_TICKS = 20} ("once a second"). A dose of twice it holds at least one scrub.
     */
    private static final int SCRUB_INTERVAL_TICKS = 20;

    /** A game second, the unit {@code lifeSupportBreachVentRate} is stated in. */
    private static final int TICKS_PER_SECOND = 20;

    /** A position in a T2 room, relative to its site, in the probe's "dim x y z" form. */
    private static String t2At(FixtureSite site, int dx, int dy, int dz) {
        return site.dim + " " + (site.x + dx) + " " + (site.y + dy) + " " + (site.z + dz);
    }

    private static String t2Vent(FixtureSite site) {
        return t2At(site, 2, 2, 2);
    }

    private static String[] t2Scrubbers(FixtureSite site) {
        return new String[]{t2At(site, 1, 2, 2), t2At(site, 3, 2, 2)};
    }

    /**
     * Build the room with its vent and both scrubbers, give the vent power and {@code oxygenMb} of
     * oxygen, tick it once so it holds a zone, and seal it.
     *
     * @param oxygenMb what the vent's tank holds; 0 for a room nothing tops up
     * @return the zone's volume in blocks, as the seal check measured it
     */
    private int buildSealedT2Room(FixtureSite site, int oxygenMb) throws Exception {
        arrange("stellurgytest fill " + t2At(site, 0, 1, 0) + " " + (site.x + 4) + " " + (site.y + 6)
                + " " + (site.z + 4) + " minecraft:stone").requireOk();
        arrange("stellurgytest fill " + t2At(site, 1, 3, 1) + " " + (site.x + 3) + " " + (site.y + 5)
                + " " + (site.z + 3) + " minecraft:air").requireOk();
        String vent = t2Vent(site);
        arrange("stellurgytest fill " + vent + " " + vent.substring(vent.indexOf(' ') + 1)
                + " stellurgy:oxygenvent").requireOk();
        for (String scrubber : t2Scrubbers(site)) {
            arrange("stellurgytest fill " + scrubber + " " + scrubber.substring(scrubber.indexOf(' ') + 1)
                    + " stellurgy:oxygenscrubber").requireOk();
        }
        arrange("stellurgytest energy inject " + vent + " 1000").requireOk();
        if (oxygenMb > 0) {
            arrange("stellurgytest fluid inject " + vent + " oxygen " + oxygenMb).requireOk();
        }
        act("stellurgytest tile force-tick " + vent + " 1").requireOk();
        Reply sealed = arrange("stellurgytest vent reseal " + vent).requireOk();
        requireArranged("the T2 room must seal before its scrubbers are asked anything: " + sealed,
                sealed.bool("sealed") && sealed.integer("blobSize") > 0);
        return sealed.integer("blobSize");
    }

    private void chargeT2Cartridges(FixtureSite site) throws Exception {
        for (String scrubber : t2Scrubbers(site)) {
            arrange("stellurgytest hatch fill " + scrubber + " 0 stellurgy:carbonscrubbercartridge 1 0")
                    .requireOk();
        }
    }

    /**
     * Run the vent for whole seconds of world, topping its power buffer up before each. A working
     * scrubber costs the vent power every tick, and a buffer charged once would brown the room out
     * part-way and drop the zone — which would end the experiment, not answer it.
     */
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "for (int i = 0; i < seconds; i++) {",
            why = "the dose is whole seconds of the vent running; the reads after it compare amounts, and no"
                    + " record marks \"a scrubber drew\" for a link to close on.")
    private void runT2Seconds(FixtureSite site, int seconds) throws Exception {
        String vent = t2Vent(site);
        for (int i = 0; i < seconds; i++) {
            arrange("stellurgytest energy inject " + vent + " 1000").requireOk();
            act("stellurgytest tile force-tick " + vent + " 20").requireOk();
        }
    }

    /**
     * Tier 2: a vent scrubs only what its store can pay for — every scrub it runs is covered by what the
     * store held while it ran, so a vent short of power leaves scrubbers idle rather than taking their
     * work out of the fan's share.
     *
     * <p>The decision is {@code TileOxygenVent#scrub} asking the store for each scrubber's price before
     * it absorbs; read where it is made, through {@code vent_scrubbed} (working scrubbers, the store, the
     * price the vent then asks, the CO2 left). Every scrub of both doses is judged.</p>
     *
     * <p>Arranged without ever letting the vent lose its seal: a vent that cannot pay its current price
     * drops its zone, and what a dropped and retaken zone still holds is a subject of its own
     * ({@link #aRoomWhoseVentBrownsOutKeepsItsAir}). So the store is filled before every tick, and the
     * scrub is put below a two-scrubber price by raising the PRICE rather than starving the store: at a
     * multiplier where two scrubbers cost more than the store can hold, no scrub can ever be paid for
     * both, whichever tick it falls on. The vent's tick is not the test's to time — the world ticks it
     * between the probe's calls too — and this is what makes that not matter. The multiplier is derived,
     * not chosen: the two-scrubber price measured at a multiplier of one, against the store's capacity,
     * under the setting's own contract that it scales the vent's power use; the fan's price at the raised
     * setting is checked against that contract before anything is judged. The scrubbers' work is taken
     * away (no CO2) before the price is raised, so the vent is asking its fan's price, which the full
     * store covers, when the setting changes.</p>
     *
     * <p>red-witnessed: with {@code TileOxygenVent#scrub} at {@code if (!hasEnoughEnergy(powerWith(working + 1)))}
     * never true (the shape before the fix), this fails at "a scrub must be paid for out of what the store
     * held while it ran: {...working:2,stored:952,price:1008,co2:4857144}"; always true, at "with the store
     * able to pay, the scrubbers must work: [{...working:0,stored:1000,price:1,co2:5000000}, ...]"
     * (2026-10-08).</p>
     */
    @Pins("MECH-ATM-08")
    @Test
    public void aVentScrubsOnlyWhatItsStoreCanPayFor() throws Exception {
        FixtureSite site = clearedSite(0, 6, "a sealed T2 room: a vent with a scrubber either side");
        String multiplierFound = setConfig("oxygenVentPowerMultiplier", "1");
        try {
            buildSealedT2Room(site, 1000);
            String vent = t2Vent(site);
            String ventPos = vent.substring(vent.indexOf(' ') + 1).replace(' ', ',');
            int capacity = read("stellurgytest energy stored " + vent).integer("energyMax");
            Events events = new Events(c -> read(c).raw(),
                    ticks -> GameTicks.advanceWorld(client(), site.dim, ticks), evictionReports());

            arrange("stellurgytest vent setair " + vent + " " + ppm(785_000) + " " + ppm(210_000) + " " + ppm(5_000));
            chargeT2Cartridges(site);
            List<String> full = scrubsWithAFullStore(events, vent, ventPos, capacity);
            requireArranged("the full-store dose must have run scrubs to judge: " + full, !full.isEmpty());
            assertEveryScrubPaidFor(full);
            boolean anyWorked = false;
            int twoScrubberPrice = -1;
            for (String scrub : full) {
                int working = Integer.parseInt(Events.text(scrub, "working"));
                anyWorked |= working > 0;
                if (working == 2) {
                    twoScrubberPrice = Integer.parseInt(Events.text(scrub, "price"));
                }
            }
            assertTrue("with the store able to pay, the scrubbers must work: " + full, anyWorked);
            requireArranged("both scrubbers must have worked at a full store, to measure what two cost: " + full,
                    twoScrubberPrice > 0);

            arrange("stellurgytest vent setair " + vent + " " + ppm(785_000) + " " + ppm(210_000) + " 0");
            List<String> nothingToTake = scrubsWithAFullStore(events, vent, ventPos, capacity);
            requireArranged("with no CO2 in the room the scrubbers must fall idle before the price is raised: "
                    + nothingToTake, !nothingToTake.isEmpty()
                    && "0".equals(Events.text(nothingToTake.get(nothingToTake.size() - 1), "working")));
            int fanAtOne = read("stellurgytest vent info " + vent).integer("powerPerOperation");

            int multiplier = capacity / twoScrubberPrice + 1;
            setConfig("oxygenVentPowerMultiplier", String.valueOf(multiplier));
            Reply raised = read("stellurgytest vent info " + vent);
            requireArranged("the raised setting must scale the fan's price by itself (" + fanAtOne + " x "
                            + multiplier + "), the contract the two-scrubber price above " + capacity
                            + " is derived from: " + raised,
                    raised.integer("powerPerOperation") == fanAtOne * multiplier && raised.bool("isSealed"));

            arrange("stellurgytest vent setair " + vent + " " + ppm(785_000) + " " + ppm(210_000) + " " + ppm(5_000));
            List<String> beyondTwo = scrubsWithAFullStore(events, vent, ventPos, capacity);
            requireArranged("the raised price must still leave the vent a scrub to judge: " + beyondTwo,
                    !beyondTwo.isEmpty());
            for (String scrub : beyondTwo) {
                requireArranged("each judged scrub must have had CO2 to take: " + scrub,
                        Integer.parseInt(Events.text(scrub, "working")) > 0
                                || Long.parseLong(Events.text(scrub, "co2")) > 0L);
            }
            assertEveryScrubPaidFor(beyondTwo);
        } finally {
            setConfig("oxygenVentPowerMultiplier", multiplierFound);
        }
    }

    private static void assertEveryScrubPaidFor(List<String> scrubs) {
        for (String scrub : scrubs) {
            assertTrue("a scrub must be paid for out of what the store held while it ran: " + scrub,
                    Integer.parseInt(Events.text(scrub, "stored")) >= Integer.parseInt(Events.text(scrub, "price")));
        }
    }

    /**
     * The vent's scrubs over two scrub intervals of forced ticks, its store filled to {@code capacity}
     * before each, so no tick of the dose can find the vent unable to pay what it last asked.
     */
    private List<String> scrubsWithAFullStore(Events events, String vent, String ventPos, int capacity)
            throws Exception {
        long mark = events.markInstrumented();
        // EXPERIMENT: two scrub intervals of the vent running, which hold at least one scrub; what it
        // measures is every scrub in them, so no record is waited for.
        for (int step = 0; step < 2 * SCRUB_INTERVAL_TICKS; step++) {
            arrange("stellurgytest energy inject " + vent + " " + capacity);
            act("stellurgytest tile force-tick " + vent + " 1");
        }
        String window = events.since(mark, "vent_scrubbed");
        Events.assertInstrumentRan(window, "vent_scrub_events", "the vent's scrubs");
        return Events.recordsWhere(window, "pos", ventPos);
    }

    /**
     * A sealed room whose vent browns out keeps its air: a vent that cannot pay lets go of its zone, and
     * that is not a hole in the hull, so nothing is let out to space. The air waits in the vent for the
     * seal to be taken again.
     *
     * <p>Read as nitrogen and CO2, which the vent never supplies; the vent's tank pays oxygen only into a
     * sealed room, so after the brownout nothing in the room's air can change but a loss. The run lasts
     * three seconds past the brownout, the unit {@code lifeSupportBreachVentRate} is stated in, so a room
     * wrongly taken for breached has lost air three times over.</p>
     *
     * <p>red-witnessed: with {@code SealedZone#drop} at {@code everSealed = false;} absent (the shape before
     * the fix: the zone the drop empties reads as a seal that found its room gone), this fails at "a room
     * whose vent browns out must keep its nitrogen and CO2: {...airN2:785000000,airO2:210000000,
     * airCO2:5000000...} -> {...isSealed:false,...airN2:635000000,airO2:60000000,airCO2:0...}" (2026-10-08).</p>
     */
    @Pins("MECH-ATM-07")
    @Test
    public void aRoomWhoseVentBrownsOutKeepsItsAir() throws Exception {
        FixtureSite site = clearedSite(0, 6, "a sealed room whose vent runs out of power");
        buildSealedT2Room(site, 1000);
        String vent = t2Vent(site);
        requireArranged("a breached room must lose air at all, or a brownout taken for a breach could not show",
                configValue("lifeSupportBreachVentRate") > 0L);
        arrange("stellurgytest vent setair " + vent + " " + ppm(785_000) + " " + ppm(210_000) + " " + ppm(5_000));
        Reply before = read("stellurgytest vent info " + vent);
        int fan = before.integer("powerPerOperation");
        requireArranged("an idle vent must ask a positive price for its fan: " + before, fan > 0);

        act("stellurgytest tile force-tick " + vent + " "
                + (before.integer("energyStored") / fan + 1 + 3 * TICKS_PER_SECOND));
        Reply after = read("stellurgytest vent info " + vent);

        requireArranged("the vent must have browned out and let go of its zone: " + after, !after.bool("isSealed"));
        assertTrue("a room whose vent browns out must keep its nitrogen and CO2: " + before + " -> " + after,
                before.longInteger("airN2") == after.longInteger("airN2")
                        && before.longInteger("airCO2") == after.longInteger("airCO2"));

        arrange("stellurgytest energy inject " + vent + " 1000");
        Reply resealed = arrange("stellurgytest vent reseal " + vent);
        requireArranged("the re-powered vent must take its seal back: " + resealed, resealed.bool("sealed"));
        Reply back = read("stellurgytest vent info " + vent);
        assertTrue("and the room must have that air when the seal is taken back: " + before + " -> " + back,
                before.longInteger("airN2") == back.longInteger("airN2")
                        && before.longInteger("airCO2") == back.longInteger("airCO2"));
    }

    /** The cartridge damage of the scrubber at this position: the charges it has spent. */
    private int spentCharges(String scrubber) throws Exception {
        return read("stellurgytest hatch read " + scrubber).element("slots", "slot", "0").integer("meta");
    }

    /**
     * Tier 2: a scrubber beside a sealed vent takes its room's carbon dioxide out, and its cartridge
     * pays exactly the charges that CO2 is worth; with no cartridge it takes nothing.
     *
     * <p>The CO2 is put in by the probe rather than breathed in: the subject is what the scrubber
     * decides about the room's CO2, and with nothing breathing in the room every change in it is the
     * scrubber's. The empty-cartridge half is the control that the same room, vent and scrubbers draw
     * nothing until a cartridge is there to pay.</p>
     */
    @Pins({"CON-C21-19", "CON-C21-21"})
    @RedWitness(verdict = "no cartridge", member = "TileCO2Scrubber#absorb",
            at = "if (config.scrubberRequiresCartrige) { wanted = Math.min(wanted, remainingCharges() * perCharge - absorbedUnpaid); }",
            replacedBy = "", fails = "a scrubber with no cartridge must take no CO2 out of its room", on = "2026-10-05")
    @RedWitness(verdict = "takes CO2", member = "TileOxygenVent#scrub", at = "if (scrubber.absorb(air, volume))",
            replacedBy = "if (Boolean.FALSE)", fails = "a charged scrubber must take CO2 out of its sealed room",
            on = "2026-10-19")
    @RedWitness(verdict = "pays", member = "TileCO2Scrubber#absorb",
            at = "while (absorbedUnpaid >= perCharge && useCharge())",
            replacedBy = "while (absorbedUnpaid < 0L && useCharge())",
            fails = "the cartridges must pay for the CO2 they took", on = "2026-10-05")
    @RedWitness(verdict = "each", member = "TileOxygenVent#scrub",
            at = "if (scrubber.absorb(air, volume)) working++;",
            replacedBy = "if (scrubber.absorb(air, volume)) { working++; break; }",
            fails = "and each cartridge must have spent a charge for its share", on = "2026-10-05")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "runT2Seconds(site, 2);",
            why = "the dose is two seconds of the vent running with no cartridge in either scrubber; nothing is"
                    + " drawn without one, so no record could mark a draw for a link to close on.")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "runT2Seconds(site, seconds);",
            why = "the dose is the seconds that are worth at least one charge to each cartridge, computed from"
                    + " production's own rate and charge cost; the verdict compares amounts drawn and paid.")
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "long co2BeforeCharges = read(\"stellurgytest vent info \" +"
            + " vent).longInteger(\"airCO2\");",
            why = "the vent may also tick between probe calls, so the charges are read between two readings of the"
                    + " room and each bound below names the reading it rests on.")
    public void aScrubberTakesItsRoomsCarbonDioxideAndPaysForItInCharges() throws Exception {
        FixtureSite site = clearedSite(0, 6, "a sealed T2 room: a vent with a scrubber either side");
        int volume = buildSealedT2Room(site, 1000);
        String vent = t2Vent(site);
        arrange("stellurgytest vent setair " + vent + " " + ppm(785_000) + " " + ppm(210_000)
                + " " + ppm(5_000)).requireOk();

        long beforeEmpty = read("stellurgytest vent info " + vent).longInteger("airCO2");
        runT2Seconds(site, 2);
        long afterEmpty = read("stellurgytest vent info " + vent).longInteger("airCO2");
        assertEquals("a scrubber with no cartridge must take no CO2 out of its room", beforeEmpty, afterEmpty);

        long rate = read("stellurgytest config get lifeSupportScrubberRate").requireOk().longInteger("value");
        long perCharge = read("stellurgytest config get lifeSupportScrubberCo2PerCharge").requireOk()
                .longInteger("value");
        // Each second a scrubber takes rate/volume of partial pressure, a little under `rate` of gas,
        // so twice perCharge/rate seconds is worth at least one charge to each cartridge.
        int seconds = (int) (2 * perCharge / rate) + 1;
        System.out.println("[T2] volume=" + volume + " rate=" + rate + " perCharge=" + perCharge
                + " seconds=" + seconds + " co2AtCharge=" + afterEmpty);
        // The room held afterEmpty when the cartridges went in — nothing is drawn without one, as the
        // half above just showed — so every draw from here on is measured from it.
        chargeT2Cartridges(site);
        runT2Seconds(site, seconds);
        long co2BeforeCharges = read("stellurgytest vent info " + vent).longInteger("airCO2");
        int spentA = spentCharges(t2Scrubbers(site)[0]);
        int spentB = spentCharges(t2Scrubbers(site)[1]);
        long co2AfterCharges = read("stellurgytest vent info " + vent).longInteger("airCO2");

        assertTrue("a charged scrubber must take CO2 out of its sealed room: " + afterEmpty + " -> "
                + co2BeforeCharges + " over " + seconds + " s", co2BeforeCharges < afterEmpty);
        // The gas the two drew by each reading; each cartridge carries its own unpaid remainder below
        // one charge, so together they have spent the whole charges of the total, or one fewer.
        long drawnAtLeast = (afterEmpty - co2BeforeCharges) * volume;
        long drawnAtMost = (afterEmpty - co2AfterCharges) * volume;
        int spent = spentA + spentB;
        assertTrue("the cartridges must pay for the CO2 they took, " + perCharge + " a charge: between "
                        + drawnAtLeast + " and " + drawnAtMost + " drawn, but " + spentA + " + " + spentB
                        + " charges spent",
                spent >= drawnAtLeast / perCharge - 1 && spent <= drawnAtMost / perCharge);
        assertTrue("and each cartridge must have spent a charge for its share (" + spentA + ", " + spentB
                + ")", spentA >= 1 && spentB >= 1);
    }

    /**
     * A sealed room whose chunk is saved, dropped and read back keeps its air: the reloaded vent
     * seals its room again and nothing is let out while it does.
     *
     * <p>The air is a mix no world has outdoors, so a zone that came back as the air around it rather
     * than as its saved air could not pass either. Nitrogen and CO2 are what is read because the vent
     * supplies neither: a loss of them can only be air let out, while oxygen would be topped up from
     * the tank and hide one.</p>
     */
    @Pins("MECH-ATM-25")
    @RedWitness(member = "SealedZone#checkSeal",
            at = "if (!ok && (handler.isFilling(owner) || handler.lastFillClosed(owner) == null))",
            replacedBy = "if (Boolean.FALSE)", fails = "a reloaded sealed room must keep its nitrogen and CO2",
            on = "2026-10-19")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "runT2Seconds(site, 6);",
            why = "six seconds of the reloaded vent running, longer than one whole seal-check interval, so a"
                    + " room that came back unsealed has had time to be found sealed again; the verdict compares"
                    + " the air before the reload with the air after the dose.")
    @Test
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "runT2Seconds(site, 6);",
            why = "six seconds of the reloaded vent running, longer than one whole seal-check interval, so a room"
                    + " that comes back unsealed has had time to be found sealed again.")
    public void aSealedRoomKeepsItsAirAcrossAChunkReload() throws Exception {
        FixtureSite site = clearedSite(0, 6, "a sealed room whose chunk is reloaded");
        buildSealedT2Room(site, 1000);
        String vent = t2Vent(site);
        arrange("stellurgytest vent setair " + vent + " " + ppm(700_000) + " " + ppm(210_000)
                + " " + ppm(90_000)).requireOk();
        Reply before = read("stellurgytest vent info " + vent);

        int ventX = site.x + 2, ventZ = site.z + 2;
        Reply cycled = arrange("stellurgytest chunk cycle " + site.dim + " " + (ventX >> 4) + " " + (ventZ >> 4));
        requireArranged("the vent's chunk must really leave memory and come back from disk: " + cycled,
                cycled.bool("dropped") && cycled.bool("reloaded") && !cycled.bool("sameInstance"));
        runT2Seconds(site, 6);
        Reply after = read("stellurgytest vent info " + vent);

        requireArranged("the reloaded vent must have sealed its room again: " + after, after.bool("isSealed"));
        assertTrue("a reloaded sealed room must keep its nitrogen and CO2: " + before + " -> " + after,
                before.longInteger("airN2") == after.longInteger("airN2")
                        && before.longInteger("airCO2") == after.longInteger("airCO2"));
    }

    /**
     * Scrubbers work on a room's CO2 and leave the vent's oxygen alone: a vent with two charged
     * scrubbers still tops up a room that lacks oxygen, and pays its tank for it.
     */
    @Pins("CON-C21-21")
    @RedWitness(verdict = "supplies", member = "TileOxygenVent#supplyOxygen",
            at = "long rate = (long) Math.ceil(volume * FLOW_PER_BLOCK",
            replacedBy = "long rate = scrubbers.size() >= 2 ? 0L : (long) Math.ceil(volume * FLOW_PER_BLOCK",
            fails = "a vent with two scrubbers must still give oxygen to a room that lacks it", on = "2026-10-05")
    @RedWitness(verdict = "pays", member = "TileOxygenVent#supplyOxygen",
            at = "FluidStack paid = this.drain((int) Math.min(Integer.MAX_VALUE, cost), true);",
            replacedBy = "FluidStack paid = this.drain((int) Math.min(Integer.MAX_VALUE, cost), false);",
            fails = "and pay its tank for it", on = "2026-10-05")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "runT2Seconds(site, 1);",
            why = "the dose is one second of the vent running; the verdict compares the room's oxygen and the"
                    + " tank before and after it, and no record marks a top-up for a link to close on.")
    @Test
    public void aVentWithTwoScrubbersStillSuppliesOxygen() throws Exception {
        FixtureSite site = clearedSite(0, 6, "a sealed T2 room short of oxygen");
        buildSealedT2Room(site, 1000);
        chargeT2Cartridges(site);
        String vent = t2Vent(site);
        arrange("stellurgytest vent setair " + vent + " " + ppm(790_000) + " " + ppm(100_000) + " 0")
                .requireOk();

        Reply before = read("stellurgytest vent info " + vent);
        runT2Seconds(site, 1);
        Reply after = read("stellurgytest vent info " + vent);

        assertTrue("a vent with two scrubbers must still give oxygen to a room that lacks it: "
                        + before.longInteger("airO2") + " -> " + after.longInteger("airO2"),
                after.longInteger("airO2") > before.longInteger("airO2"));
        assertTrue("and pay its tank for it: " + before.integer("fluidAmount") + " -> "
                        + after.integer("fluidAmount"),
                after.integer("fluidAmount") < before.integer("fluidAmount"));
    }

    // ---- what the air's chemistry does to living things, and the two settings for it ----------------
    //
    // The subject breathes in a sealed T2 room: an iron golem, which neither heals nor despawns, so
    // every point of health it loses is the room's doing and none is given back. Each scenario reads
    // the effect with its setting OFF, then turns the setting back ON and reads the same instrument
    // again: the second half is what makes the first a statement about the setting rather than about
    // a room that could not hurt anybody. A setting is put back to what the scenario found.

    /** Set a configuration key for this scenario, answering what it held so it can be put back. */
    private String setConfig(String key, String value) throws Exception {
        return arrange("stellurgytest config set " + key + " " + value).reported("oldValue");
    }

    /**
     * Force-load the chunk a T2 room's occupant stands in, answering it in the probe's "dim cx cz"
     * form so the scenario can release it. A living thing is updated only where the 32 blocks around
     * it are loaded, or where its own chunk is held (`World#updateEntityWithOptionalForce`); a plot
     * away from the connected player has neither, and its golem would never breathe at all.
     */
    private String holdT2Chunk(FixtureSite site) throws Exception {
        String chunk = site.dim + " " + ((site.x + 2) >> 4) + " " + ((site.z + 2) >> 4);
        arrange("stellurgytest chunk forceload " + chunk).requireOk();
        return chunk;
    }

    /** An iron golem standing on the floor of a T2 room, answered by its entity id. */
    private int golemInT2Room(FixtureSite site) throws Exception {
        Reply spawned = arrange("stellurgytest entity spawn " + site.dim + " " + (site.x + 2.5) + " "
                + (site.y + 3) + " " + (site.z + 2.5) + " minecraft:villager_golem");
        requireArranged("the golem must be in the room: " + spawned, spawned.bool("spawned"));
        return spawned.integer("entityId");
    }

    private double health(FixtureSite site, int entityId) throws Exception {
        return read("stellurgytest entity info " + site.dim + " " + entityId).number("health");
    }

    /**
     * EXPERIMENT doses of the chemistry scenarios, in server ticks of a golem living in its room, one
     * per half (setting off, setting on) so each window names its own line. Respiration and the poison
     * dose come once a second and suffocation every half second (production's cadences), so each dose
     * holds several of them; none posts a record per breath for a link to close on.
     */
    private static final int BREATHING_OFF_TICKS = 100;
    private static final int BREATHING_ON_TICKS = 100;
    private static final int SUFFOCATION_OFF_TICKS = 60;
    private static final int SUFFOCATION_ON_TICKS = 60;
    private static final int POISON_OFF_TICKS = 120;
    private static final int POISON_ON_TICKS = 120;

    /**
     * {@code breathingRequiresO2} off: a living thing in a sealed room turns no oxygen into CO2. With
     * it on, the same golem in the same room does.
     */
    @Pins("MECH-ATM-35")
    @RedWitness(verdict = "off", member = "AtmosphereHandler#respire",
            at = "if (entity == null || !config.breathingRequiresO2)", replacedBy = "if (entity == null)",
            fails = "with breathing not needing oxygen nobody may turn it into CO2", on = "2026-10-06")
    @RedWitness(verdict = "on", member = "AtmosphereHandler#respire",
            at = "if (entity == null || !config.breathingRequiresO2)", replacedBy = "if (Boolean.TRUE)",
            fails = "and the same golem breathes the room's oxygen into CO2 once it needs oxygen",
            on = "2026-10-19")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), BREATHING_OFF_TICKS);",
            why = "the dose is five seconds of the golem living in the room with breathing off; the verdict"
                    + " compares the room's oxygen and CO2 before and after it.")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), BREATHING_ON_TICKS);",
            why = "the same dose with breathing needing oxygen again; the CO2 rise over it is the reading.")
    @Test
    public void withBreathingNotNeedingOxygenNobodyUsesIt() throws Exception {
        FixtureSite site = clearedSite(0, 6, "a sealed room with somebody in it");
        buildSealedT2Room(site, 0);
        String vent = t2Vent(site);
        arrange("stellurgytest vent setair " + vent + " " + ppm(790_000) + " " + ppm(210_000) + " 0")
                .requireOk();
        String chunk = holdT2Chunk(site);
        golemInT2Room(site);
        String found = setConfig("breathingRequiresO2", "false");
        try {
            Reply before = read("stellurgytest vent info " + vent);
            GameTicks.advance(client(), GameTicks.server(), BREATHING_OFF_TICKS);
            Reply after = read("stellurgytest vent info " + vent);
            assertTrue("with breathing not needing oxygen nobody may turn it into CO2: " + before + " -> " + after,
                    before.longInteger("airO2") == after.longInteger("airO2")
                            && before.longInteger("airCO2") == after.longInteger("airCO2"));

            setConfig("breathingRequiresO2", "true");
            long co2On = read("stellurgytest vent info " + vent).longInteger("airCO2");
            GameTicks.advance(client(), GameTicks.server(), BREATHING_ON_TICKS);
            long co2After = read("stellurgytest vent info " + vent).longInteger("airCO2");
            assertTrue("and the same golem breathes the room's oxygen into CO2 once it needs oxygen: "
                    + co2On + " -> " + co2After, co2After > co2On);
        } finally {
            setConfig("breathingRequiresO2", found);
            arrange("stellurgytest chunk release " + chunk);
        }
    }

    /**
     * {@code breathingRequiresO2} off: a living thing in a room with no oxygen is not hurt. With it on,
     * the same golem in the same room is.
     */
    @Pins("MECH-ATM-35")
    @RedWitness(verdict = "off", member = "AtmosphereHazards#asConfigured",
            at = "return StellurgyConfiguration.getCurrentConfig().breathingRequiresO2", replacedBy = "return true",
            fails = "with breathing not needing oxygen a room without it must hurt nobody", on = "2026-10-06")
    @RedWitness(verdict = "on", member = "AtmosphereHazards#asConfigured",
            at = "return StellurgyConfiguration.getCurrentConfig().breathingRequiresO2", replacedBy = "return false",
            fails = "and the same golem in the same room is hurt once it needs oxygen", on = "2026-10-06")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), SUFFOCATION_OFF_TICKS);",
            why = "the dose is three seconds in air with no oxygen, breathing off; the harm would come every"
                    + " half second, and the verdict compares the golem's health before and after the dose.")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), SUFFOCATION_ON_TICKS);",
            why = "the same dose with breathing needing oxygen again; the health lost over it is the reading.")
    @Test
    public void withBreathingNotNeedingOxygenNobodySuffocates() throws Exception {
        FixtureSite site = clearedSite(0, 6, "a sealed room of nitrogen with somebody in it");
        // No oxygen in the tank: a vent topping the room up would make it air worth breathing.
        buildSealedT2Room(site, 0);
        String vent = t2Vent(site);
        arrange("stellurgytest vent setair " + vent + " " + ppm(1_000_000) + " 0 0").requireOk();
        String chunk = holdT2Chunk(site);
        int golem = golemInT2Room(site);
        String found = setConfig("breathingRequiresO2", "false");
        try {
            double before = health(site, golem);
            GameTicks.advance(client(), GameTicks.server(), SUFFOCATION_OFF_TICKS);
            double after = health(site, golem);
            assertEquals("with breathing not needing oxygen a room without it must hurt nobody",
                    before, after, 0.0D);

            setConfig("breathingRequiresO2", "true");
            GameTicks.advance(client(), GameTicks.server(), SUFFOCATION_ON_TICKS);
            double suffocated = health(site, golem);
            assertTrue("and the same golem in the same room is hurt once it needs oxygen: " + after
                    + " -> " + suffocated, suffocated < after);
        } finally {
            setConfig("breathingRequiresO2", found);
            arrange("stellurgytest chunk release " + chunk);
        }
    }

    /**
     * {@code enableToxicity} off: a living thing breathing poisoned air is not hurt. With it on, the
     * same golem in the same room is.
     */
    @Pins("MECH-ATM-35")
    @RedWitness(verdict = "off", member = "Poisoning#tick",
            at = "boolean toxic = StellurgyConfiguration.getCurrentConfig().enableToxicity;",
            replacedBy = "boolean toxic = true;", fails = "with toxicity off poisoned air must hurt nobody",
            on = "2026-10-06")
    @RedWitness(verdict = "on", member = "Poisoning#tick",
            at = "boolean toxic = StellurgyConfiguration.getCurrentConfig().enableToxicity;",
            replacedBy = "boolean toxic = false;",
            fails = "and the same golem in the same air is poisoned once toxicity is on", on = "2026-10-06")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), POISON_OFF_TICKS);",
            why = "the dose is six seconds of breathing the poison with toxicity off; a dose is taken once a"
                    + " second, and the verdict compares the golem's health before and after it.")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), POISON_ON_TICKS);",
            why = "the same dose with toxicity on; the health lost over it is the reading.")
    @Test
    public void withToxicityOffPoisonHurtsNobody() throws Exception {
        FixtureSite site = clearedSite(0, 6, "a sealed room of poisoned air with somebody in it");
        buildSealedT2Room(site, 0);
        String vent = t2Vent(site);
        // Carbon monoxide at ten times its limit: a dose past the harm threshold in a few seconds.
        arrange("stellurgytest vent setair " + vent + " " + ppm(789_000) + " " + ppm(210_000) + " 0"
                + " carbonmonoxide=" + ppm(1_000)).requireOk();
        String chunk = holdT2Chunk(site);
        int golem = golemInT2Room(site);
        String found = setConfig("enableToxicity", "false");
        try {
            double before = health(site, golem);
            GameTicks.advance(client(), GameTicks.server(), POISON_OFF_TICKS);
            double after = health(site, golem);
            assertEquals("with toxicity off poisoned air must hurt nobody", before, after, 0.0D);

            setConfig("enableToxicity", "true");
            GameTicks.advance(client(), GameTicks.server(), POISON_ON_TICKS);
            double poisoned = health(site, golem);
            assertTrue("and the same golem in the same air is poisoned once toxicity is on: " + after
                    + " -> " + poisoned, poisoned < after);
        } finally {
            setConfig("enableToxicity", found);
            arrange("stellurgytest chunk release " + chunk);
        }
    }

    /**
     * With both settings off life support still runs: a charged scrubber still takes its room's CO2.
     * The settings are about what the air does to living things, never about the machines.
     */
    @Pins("MECH-ATM-35")
    @RedWitness(member = "TileOxygenVent#scrub", at = "if (++ticksSinceScrub < SCRUB_TICKS)",
            replacedBy = "if (!StellurgyConfiguration.getCurrentConfig().breathingRequiresO2) return;"
                    + " if (++ticksSinceScrub < SCRUB_TICKS)",
            fails = "with both chemistry settings off a charged scrubber must still take CO2", on = "2026-10-06")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "runT2Seconds(site, 2);",
            why = "the dose is two seconds of the vent running with both settings off; the verdict compares the"
                    + " room's CO2 before and after it, and no record marks a draw for a link to close on.")
    @Test
    public void withBothChemistrySettingsOffTheMachinesStillMoveGas() throws Exception {
        FixtureSite site = clearedSite(0, 6, "a sealed T2 room with the chemistry settings off");
        buildSealedT2Room(site, 1000);
        String vent = t2Vent(site);
        arrange("stellurgytest vent setair " + vent + " " + ppm(785_000) + " " + ppm(210_000)
                + " " + ppm(5_000)).requireOk();
        String breathing = setConfig("breathingRequiresO2", "false");
        String toxicity = setConfig("enableToxicity", "false");
        try {
            chargeT2Cartridges(site);
            long before = read("stellurgytest vent info " + vent).longInteger("airCO2");
            runT2Seconds(site, 2);
            long after = read("stellurgytest vent info " + vent).longInteger("airCO2");
            assertTrue("with both chemistry settings off a charged scrubber must still take CO2: "
                    + before + " -> " + after, after < before);
        } finally {
            setConfig("breathingRequiresO2", breathing);
            setConfig("enableToxicity", toxicity);
        }
    }
}
