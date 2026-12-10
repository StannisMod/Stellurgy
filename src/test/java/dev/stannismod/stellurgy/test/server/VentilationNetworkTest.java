package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.LegacyWitness;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.StellurgyTestConstants.ppm;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;

/**
 * Tier 4: a central plant regenerating a room it does not stand in, through ducts.
 *
 * <p>This is also the subsystem-network primitive's first test as a PRIMITIVE. Until ventilation
 * existed the solver was exercised only through the shield domain, so "domains do not merge" was an
 * assumption about code nobody had run twice. The second scenario here is that assumption made
 * falsifiable: it swaps one duct for a shield cable and requires the air to stop moving.</p>
 */
public class VentilationNetworkTest extends AbstractSharedServerTest {

    /** The Y and Z every helper here builds on, from this scenario's own site (see {@link #stand}). */
    private int cy;
    private int cz;

    /** The second room of the priority scenario stands this far along from the first. */
    private static final int SECOND_ROOM_OFFSET = 8;

    /**
     * Ask for this scenario's site, prove its volume empty, and answer the X its (first) room is
     * centred on. Wide enough for two rooms side by side with a duct run under both.
     */
    private int stand(String what) throws Exception {
        FixtureSite site = clearedSite(8, 6, what);
        cy = site.y + 2;
        cz = site.z + 2;
        return site.x + 2;
    }

    /**
     * Regeneration arrives from three blocks away, over ducts the plant never has to know about.
     */
    @RedWitness(verdict = "clears", member = "TileVentilationPort#receive",
            at = "long converted = air.regenerate(LifeSupportNetwork.partialPressure(amount, volume));",
            replacedBy = "long converted = 0L;",
            fails = "the plant must clear the room's CO2 through the ducts", on = "2026-10-18")
    @RedWitness(verdict = "one for one", member = "TileVentilationPort#receive",
            at = "long converted = air.regenerate(LifeSupportNetwork.partialPressure(amount, volume));",
            replacedBy = "long converted = air.regenerate(LifeSupportNetwork.partialPressure(amount, volume)); air.drawOxygen(converted / 2L);",
            fails = "and every unit of CO2 it took must come back to the room as oxygen", on = "2026-10-18")
    @RedWitness(verdict = "dust in the plant", member = "TileLifeSupportPlant#extract",
            at = "emitDust();",
            replacedBy = "",
            fails = "holds no element whose `item` is stellurgy:carbondust", on = "2026-10-18")
    @Test
    public void aCentralPlantRegeneratesARoomItDoesNotStandIn() throws Exception {
        int cxPlant = stand("a stale room ducted to a plant that stands outside it");
        buildRoom(cxPlant);

        // Duct run leaving the port, then the plant at the far end: the plant touches no zone.
        placeDuct(cxPlant + 1);
        placeDuct(cxPlant + 2);
        placeDuct(cxPlant + 3);
        placePlant(cxPlant + 4);
        injectEnergyAt(cxPlant + 4, 1_000_000);
        commission(cxPlant);
        // Sea-level oxygen on top of the carbon dioxide. Nothing in this room supplies oxygen — the
        // port has no tank — so every unit of oxygen that appears from here on is the plant's, which
        // is what lets the oxygen coming back be read exactly instead of as a floor.
        arrange("stellurgytest vent setair 0 " + cxPlant + " " + cy + " " + cz
                + " " + ppm(640_000) + " " + ppm(210_000) + " " + ppm(150_000)).requireOk();

        Reply net = subnetInfo(cxPlant + 2);
        assertEquals("premise: the port must have joined the ventilation network as its zone's sink: "
                + net, 1, net.integer("sinks"));
        assertEquals("premise: the plant must be its source: " + net, 1, net.integer("sources"));
        assertEquals("premise: three ducts between them: " + net, 3, net.integer("cables"));

        // Drive the network's own tick. Waiting on wall-clock does NOT work here: a probe runs on
        // the server thread and holds the tick loop while it waits, so 300 ticks of waiting bought
        // four solves. Long enough for a whole dust: the DUCT is the bottleneck by design (6000 a
        // tick against the plant's 12000), so carbon accrues at the rate the pipe allows.
        // The baseline is taken HERE: the network also solves on the world's own ticks, so the air
        // has already moved by however long the setup took.
        Reply before = ventInfo(cxPlant);
        solve(300);

        Reply after = ventInfo(cxPlant);
        long co2Removed = before.longInteger("airCO2") - after.longInteger("airCO2");
        long o2Returned = after.longInteger("airO2") - before.longInteger("airO2");
        assertTrue("the plant must clear the room's CO2 through the ducts (removed " + co2Removed
                + "): " + before + " → " + after, co2Removed > 0);
        // EXACT: regeneration turns carbon dioxide into oxygen one for one (`AirState.regenerate`),
        // and nothing else adds or takes oxygen here — no crew, and a port that carries no gas. A
        // plant that kept the carbon and voided the oxygen fails this, where a floor
        // on the oxygen did not.
        assertEquals("and every unit of CO2 it took must come back to the room as oxygen: " + before
                + " → " + after, co2Removed, o2Returned);

        Reply slot = read("stellurgytest hatch read 0 " + (cxPlant + 4) + " " + cy + " " + cz);
        assertTrue("the carbon it took out of that room must appear in the PLANT's slot, not the "
                + "room's: " + slot + " | air=" + after + " | network=" + subnetInfo(cxPlant + 2),
                slot.element("slots", "item", "stellurgy:carbondust").integer("count") >= 1);
    }

    /**
     * INV-NET-01, made falsifiable. The same layout with the middle duct replaced by a shield cable:
     * the two subsystems are laid through one another and must not conduct for each other. The test
     * above is this one's positive control — without it, "no source on the port's side" would also be
     * what a rig whose ducts never joined anything looks like.
     *
     * <p>{@code subnet info} answers {@code sources:0} for a position in no network at all, so the
     * port's half is first required to BE a network — a sink with its duct — before "no source on its
     * side" says anything about the cable.</p>
     *
     * <p>Not asserted: the room's carbon dioxide and oxygen after a solve, because with no source on
     * the port's network nothing can regenerate the room or draw from it through the network, so
     * neither reading could go red while the verdict above holds.</p>
     * Pins INV-NET-01 (domains are isolated: a shield cable in a duct run carries no air).
     */
    @Pins("INV-NET-01")
    @RedWitness(member = "WorldState#rebuild",
            at = "Set<ISubsystemNetworkNode> nodes = registry.snapshot(domain);",
            replacedBy = "Set<ISubsystemNetworkNode> nodes = new java.util.HashSet<>(registry.snapshot(domain)); nodes.addAll(registry.snapshot(dev.stannismod.stellurgy.affs.world.shield.ShieldNetworkManager.DOMAIN));",
            fails = "the port's ventilation network must end at the shield cable", on = "2026-10-18")
    @Test
    public void aShieldCableIsNotADuctAndCarriesNoAir() throws Exception {
        int cxIsolation = stand("a room whose duct run is broken by a shield cable");
        buildRoom(cxIsolation);

        placeDuct(cxIsolation + 1);
        place(cxIsolation + 2, cy, "affs:shield_cable");
        placeDuct(cxIsolation + 3);
        placePlant(cxIsolation + 4);
        injectEnergyAt(cxIsolation + 4, 1_000_000);

        Reply net = subnetInfo(cxIsolation + 1);
        assertEquals("premise: the port's side must be a network of its own, with the port as its "
                + "sink: " + net, 1, net.integer("sinks"));
        assertEquals("the port's ventilation network must end at the shield cable, with no source "
                + "on its side: " + net, 0, net.integer("sources"));
    }

    /**
     * The ratified priority mechanic (maintainer, 2026-08-15: assignment through the vent's own
     * screen, every zone equal by default). Two rooms on one plant, and deliberately less supply
     * than either of them alone could absorb: under a real deficit the high-priority room must be
     * served and the normal one must not, rather than both getting half.
     */
    @RedWitness(verdict = "served", member = "SubsystemNetworkManager.ComponentTopology#solve",
            at = "requested, sink.sink.getPriority()", replacedBy = "requested, -sink.sink.getPriority()",
            fails = "the prioritised room must be served", on = "2026-10-19")
    @RedWitness(verdict = "not a share", member = "SubsystemNetworkManager.ComponentTopology#solve",
            at = "int maxFlow = 0;",
            replacedBy = "int maxFlow = 0; for (int i = 0; i < sinkRefs.size(); i++) {"
                    + " sinkRefs.get(i).setCapacity(Math.min(requestedBySink[i], 500)); }"
                    + " maxFlow += solver.maxFlow(superSource, superSink);",
            fails = "and under a deficit the normal-priority room must get nothing, not a share", on = "2026-10-19")
    @Test
    public void underADeficitTheHigherPriorityZoneIsServedFirst() throws Exception {
        int roomA = stand("two stale rooms on one plant, one of them prioritised");
        int roomB = roomA + SECOND_ROOM_OFFSET;
        String plantRateBefore = read("stellurgytest config get lifeSupportPlantRate").requireOk().text("value");
        try {
            buildRoom(roomA);
            buildRoom(roomB);

            // Duct the two ports together UNDER the floor, so the run never touches either sealed
            // volume, with the plant in the middle of it.
            for (int x = roomA; x <= roomB; x++) {
                if (x == roomA + 4) {
                    place(x, cy - 1, "stellurgy:lifeSupportPlant");
                } else {
                    place(x, cy - 1, "stellurgy:ventilationDuct");
                }
            }
            injectEnergyAt(roomA + 4, cy - 1, 1_000_000);
            commission(roomA);
            commission(roomB);
            makeStale(roomA);
            makeStale(roomB);

            // Less than one room can take: 3000 a tick against a duct that would pass 6000.
            arrange("stellurgytest config set lifeSupportPlantRate 60000").requireOk();

            Reply high = act("stellurgytest vent priority 0 " + roomA + " " + cy + " " + cz + " 1");
            assertEquals("priority set failed: " + high, 1, high.integer("priority"));

            // Measure from a snapshot taken HERE, not from the value setair wrote: the server ticks
            // between commands and solves the network as it goes, so anything asserted against the
            // authored figure is really asserting how long the setup took.
            long baseA = ventInfo(roomA).longInteger("airCO2");
            long baseB = ventInfo(roomB).longInteger("airCO2");

            solve(300);

            Reply a = ventInfo(roomA);
            Reply b = ventInfo(roomB);
            assertTrue("the prioritised room must be served (before=" + baseA + " after="
                    + a.longInteger("airCO2") + "): " + a, a.longInteger("airCO2") < baseA);
            assertEquals("and under a deficit the normal-priority room must get nothing, not a "
                    + "share: " + b, baseB, b.longInteger("airCO2"));
        } finally {
            arrange("stellurgytest config set lifeSupportPlantRate " + plantRateBefore).requireOk();
        }
    }

    /**
     * A port's power comes through its ducts from a plant, and from nowhere else. The same room is
     * read twice: ducted to nothing, the port is unpaid and holds no zone however often its seal is
     * checked; with a powered plant at the end of the duct, the plant pays it and the room becomes a
     * zone. The second half is what makes the first a reading about power rather than about a room
     * that could not seal.
     */
    @Pins({"CON-C21-22", "MECH-ATM-34"})
    @RedWitness(verdict = "unpaid", member = "TileVentilationPort#canFormBlob", at = "return isPowered();",
            replacedBy = "return true;", fails = "a port with no plant on its network must hold no zone",
            on = "2026-10-05")
    @RedWitness(verdict = "paid", member = "LifeSupportNetwork#payPortUpkeep", at = "if (supply.payUpkeep(fe))",
            replacedBy = "if (Boolean.FALSE)", fails = "with a powered plant on the duct the port must be paid and hold its room",
            on = "2026-10-19")
    @Test
    public void aPortIsPoweredThroughItsDuctsByAPlant() throws Exception {
        int cx = stand("a room with a port, first with no plant behind it, then with one");
        buildRoom(cx);
        placeDuct(cx + 1);
        solve(1);
        act("stellurgytest tile force-tick 0 " + cx + " " + cy + " " + cz + " 1").requireOk();

        Reply unpaid = arrange("stellurgytest vent reseal 0 " + cx + " " + cy + " " + cz).requireOk();
        Reply unpaidInfo = ventInfo(cx);
        assertTrue("a port with no plant on its network must hold no zone: " + unpaid + " | "
                + unpaidInfo, !unpaid.bool("sealed") && !unpaidInfo.bool("powered"));

        placePlant(cx + 2);
        injectEnergyAt(cx + 2, 1_000_000);
        solve(1);
        arrange("stellurgytest vent reseal 0 " + cx + " " + cy + " " + cz).requireOk();
        Reply paid = ventInfo(cx);
        assertTrue("with a powered plant on the duct the port must be paid and hold its room: " + paid,
                paid.bool("powered") && paid.bool("isSealed"));
    }

    // ─── helpers ───────────────────────────────────────────────────────

    /** A closed room with a ventilation port in its floor. It is not a zone until it is commissioned. */
    private void buildRoom(int cx) throws Exception {
        arrange("stellurgytest fill 0 " + (cx - 2) + " " + (cy - 1) + " " + (cz - 2)
                + " " + (cx + 2) + " " + cy + " " + (cz + 2) + " minecraft:stone").requireOk();
        for (int yy = cy + 1; yy <= cy + 2; yy++) {
            arrange("stellurgytest fill 0 " + (cx - 2) + " " + yy + " " + (cz - 2)
                    + " " + (cx + 2) + " " + yy + " " + (cz + 2) + " minecraft:stone").requireOk();
            arrange("stellurgytest fill 0 " + (cx - 1) + " " + yy + " " + (cz - 1)
                    + " " + (cx + 1) + " " + yy + " " + (cz + 1) + " minecraft:air").requireOk();
        }
        arrange("stellurgytest fill 0 " + (cx - 2) + " " + (cy + 3) + " " + (cz - 2)
                + " " + (cx + 2) + " " + (cy + 3) + " " + (cz + 2) + " minecraft:stone").requireOk();

        place(cx, cy, "stellurgy:ventilationPort");
    }

    /**
     * Make the room a zone: its plant pays the port's running cost through the ducts (one solve),
     * the port registers its zone on its first tick, and its seal check runs. Only once a plant is on
     * the port's network — a port nobody pays holds no zone.
     */
    private void commission(int cx) throws Exception {
        solve(1);
        act("stellurgytest tile force-tick 0 " + cx + " " + cy + " " + cz + " 1").requireOk();
        Reply sealed = arrange("stellurgytest vent reseal 0 " + cx + " " + cy + " " + cz).requireOk();
        requireArranged("the port must hold its room as a sealed zone: " + sealed, sealed.bool("sealed"));
    }

    /** A zone whose air has been breathed down. */
    private void makeStale(int cx) throws Exception {
        arrange("stellurgytest vent setair 0 " + cx + " " + cy + " " + cz
                + " " + ppm(790_000) + " " + ppm(60_000) + " " + ppm(150_000)).requireOk();
    }

    private void placeDuct(int x) throws Exception {
        place(x, cy, "stellurgy:ventilationDuct");
    }

    private void placePlant(int x) throws Exception {
        place(x, cy, "stellurgy:lifeSupportPlant");
    }

    private void place(int x, int y, String block) throws Exception {
        Reply resp = arrange("stellurgytest place 0 " + x + " " + y + " " + cz + " " + block).requireOk();
        assertTrue(block + " place failed at " + x + "," + y + ": " + resp, resp.bool("placed"));
    }

    private void injectEnergyAt(int x, int amount) throws Exception {
        injectEnergyAt(x, cy, amount);
    }

    private void injectEnergyAt(int x, int y, int amount) throws Exception {
        arrange("stellurgytest energy inject 0 " + x + " " + y + " " + cz + " " + amount);
    }

    private void solve(int ticks) throws Exception {
        Reply solved = act("stellurgytest subnet solve lifesupport 0 " + ticks).requireOk();
        assertEquals("solve failed: " + solved, ticks, solved.integer("ticksSolved"));
    }

    private Reply ventInfo(int cx) throws Exception {
        return read("stellurgytest vent info 0 " + cx + " " + cy + " " + cz);
    }

    private Reply subnetInfo(int x) throws Exception {
        return read("stellurgytest subnet info lifesupport 0 " + x + " " + cy + " " + cz);
    }
}
