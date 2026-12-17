package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.space.GalacticCoord;
import dev.stannismod.stellurgy.space.ShipLedger;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import java.util.UUID;

import static org.junit.Assert.*;

/**
 * Contract tests for the ship ledger — the authoritative shipId&rarr;(coordinate, state) record.
 * Pins the lifecycle semantics (settle / transit / position self-report / removal), in particular
 * that a live pose report can never overwrite a parked ship's logically-integrated coordinate.
 */
public class ShipLedgerTest {

    /** One to four vessels share a cell, plus an independent occupant which destruction cannot evict. */
    @Test
    @Pins("INV-SPC-22")
    @dev.stannismod.stellurgy.test.contract.Regions(of = "INV-SPC-22", value = {
            "settled destruction", "shared cell", "repeated destruction", "nonterminal unnaming"})
    @RedWitness(member = "ShipLedger#onShipUnnamed", at = "ships.remove(shipId);", replacedBy = "",
            fails = "A destroyed settled vessel must leave the ledger", on = "2026-12-08")
    @RedWitness(member = "ShipLedger#onShipUnnamed", at = "space.dematerialize(entry.coord);", replacedBy = "",
            fails = "A destroyed vessel must release exactly its claim", on = "2026-12-08")
    @RedWitness(member = "ShipLedger#onShipUnnamed", at = "space.markDirty(entry.coord);", replacedBy = "",
            fails = "Destruction changes the cell's saved contents", on = "2026-12-08")
    @RedWitness(member = "ShipLedger#onShipUnnamed",
            at = "if (cause != dev.stannismod.stellurgy.api.event.ShipLifecycleEvent.Cause.DESTROYED) return;",
            replacedBy = "", fails = "An unload or departure cannot destroy a ledger entry", on = "2026-12-08")
    public void terminalUnnamingReleasesExactlyTheDestroyedVesselsClaim() {
        int destroyed = 0, repeats = 0, nonterminal = 0, shared = 0;
        for (int count = 1; count <= 4; count++) {
            ShipLedger ledger = new ShipLedger((shipId, coord) -> { });
            dev.stannismod.stellurgy.space.SpaceManager space = destructionManager();
            GalacticCoord cell = GalacticCoord.ofSectorLocal(2, -3, 4, 0, 0, 0);
            GalacticCoord elsewhere = GalacticCoord.ofSectorLocal(7, 8, -9, 0, 0, 0);
            space.materialize(cell); // Independent occupant, not a ship ledger claim.
            for (int index = 0; index < count; index++) {
                UUID vessel = new UUID(count, index);
                space.materialize(cell);
                ledger.settle(vessel, cell);
                for (dev.stannismod.stellurgy.api.event.ShipLifecycleEvent.Cause cause : new dev.stannismod.stellurgy.api.event.ShipLifecycleEvent.Cause[]{
                        dev.stannismod.stellurgy.api.event.ShipLifecycleEvent.Cause.UNLOADED,
                        dev.stannismod.stellurgy.api.event.ShipLifecycleEvent.Cause.DEPARTED}) {
                    ledger.onShipUnnamed(vessel, cause, space);
                    assertNotNull("An unload or departure cannot destroy a ledger entry", ledger.get(vessel));
                    assertFalse("A nonterminal edge cannot release a ship's claim", space.canMaterialize(elsewhere));
                    nonterminal++;
                }
            }
            assertFalse("Nonterminal edges do not dirty the cell", space.isDirty(cell));
            for (int index = 0; index < count; index++) {
                UUID vessel = new UUID(count, index);
                ledger.onShipUnnamed(vessel, dev.stannismod.stellurgy.api.event.ShipLifecycleEvent.Cause.DESTROYED, space);
                assertNull("A destroyed settled vessel must leave the ledger", ledger.get(vessel));
                assertEquals("Only surviving vessels can keep the cell claimed", index < count - 1, ledger.holdsShipIn(cell.cellKey()));
                assertTrue("Destruction changes the cell's saved contents", space.isDirty(cell));
                assertFalse("Other occupants still hold the cell", space.canMaterialize(elsewhere));
                destroyed++;
                if (index < count - 1) shared++;
                for (int repeated = 0; repeated < 3; repeated++) {
                    ledger.onShipUnnamed(vessel, dev.stannismod.stellurgy.api.event.ShipLifecycleEvent.Cause.DESTROYED, space);
                    assertFalse("A repeated destruction cannot release another occupant", space.canMaterialize(elsewhere));
                    repeats++;
                }
            }
            space.dematerialize(cell); // Return the independent occupant's one claim.
            assertTrue("A destroyed vessel must release exactly its claim", space.canMaterialize(elsewhere));
        }
        assertEquals("1+2+3+4 terminal edges", 10, destroyed);
        assertEquals("Three repetitions per terminal edge", 30, repeats);
        assertEquals("Unload and departure for every vessel", 20, nonterminal);
        assertEquals("Surviving-vessel checks in shared cells", 6, shared);
    }

    /** No settled claim exists for either subject; their destruction must leave a separate claim alone. */
    @Test
    @Pins("INV-SPC-22")
    @dev.stannismod.stellurgy.test.contract.Regions(of = "INV-SPC-22", value = {"unknown vessel", "in transit"})
    @RedWitness(member = "ShipLedger#onShipUnnamed", at = "entry == null || entry.state != State.SETTLED",
            replacedBy = "entry == null", fails = "Transit ownership is not a settled cell claim", on = "2026-12-08")
    public void inTransitAndUnknownUnnamingCannotReleaseSomeoneElsesCell() {
        int unknown = 0, inTransit = 0;
        for (int sample = 0; sample < 16; sample++) {
            ShipLedger ledger = new ShipLedger((shipId, coord) -> { });
            dev.stannismod.stellurgy.space.SpaceManager space = destructionManager();
            GalacticCoord cell = GalacticCoord.ofSectorLocal(sample, -sample, 1, 0, 0, 0);
            GalacticCoord elsewhere = GalacticCoord.ofSectorLocal(sample + 2, 3, 4, 0, 0, 0);
            space.materialize(cell);
            UUID absent = new UUID(71, sample);
            ledger.onShipUnnamed(absent, dev.stannismod.stellurgy.api.event.ShipLifecycleEvent.Cause.DESTROYED, space);
            assertFalse("Unknown destruction cannot release an independent occupant", space.canMaterialize(elsewhere));
            assertFalse("Unknown destruction cannot dirty the cell", space.isDirty(cell));
            unknown++;
            UUID travelling = new UUID(73, sample);
            ledger.beginTransit(travelling, cell);
            ledger.onShipUnnamed(travelling, dev.stannismod.stellurgy.api.event.ShipLifecycleEvent.Cause.DESTROYED, space);
            assertNotNull("Transit ownership is not a settled cell claim", ledger.get(travelling));
            assertEquals("Transit ownership is not a settled cell claim", ShipLedger.State.IN_TRANSIT, ledger.get(travelling).state);
            assertFalse("A transit has no cell claim to release", space.canMaterialize(elsewhere));
            assertFalse("A transit has no settled cell to dirty", space.isDirty(cell));
            inTransit++;
        }
        assertEquals("All unknown-vessel controls", 16, unknown);
        assertEquals("All in-transit controls", 16, inTransit);
    }

    /** The real pool controller with a one-slot physical port and no external world state. */
    private dev.stannismod.stellurgy.space.SpaceManager destructionManager() {
        dev.stannismod.stellurgy.space.SlotBinder binder = new dev.stannismod.stellurgy.space.SlotBinder() {
            public int[] slotDims() { return new int[]{37}; }
            public void load(int dimension, GalacticCoord cell) { }
            public void unload(int dimension) { }
            public void discard(int dimension) { }
            public void deleteStore(String cell) { }
        };
        return new dev.stannismod.stellurgy.space.SpaceManager(binder, () -> 1L,
                new dev.stannismod.stellurgy.space.SpaceManager.Config(
                        dev.stannismod.stellurgy.space.SpaceManager.GcPolicy.NEVER, 0, 0));
    }

    /** A constant: a {@code UUID} is an immutable value: two final longs. */
    private static final UUID SHIP = UUID.fromString("00000000-0000-0000-0000-000000000001");

    private static GalacticCoord coord(long sector, long local) {
        return GalacticCoord.ofSectorLocal(sector, 0L, 0L, local, 0L, 0L);
    }

    @Test
    public void settleRecordsCoordinateAndState() {
        ShipLedger ledger = new ShipLedger((shipId, coord) -> { });
        ledger.settle(SHIP, coord(3, 100));

        ShipLedger.Entry e = ledger.get(SHIP);
        assertNotNull(e);
        assertEquals(ShipLedger.State.SETTLED, e.state);
        assertEquals(coord(3, 0).cellKey(), e.cellKey());
    }

    @Test
    public void positionReportRefreshesASettledShip() {
        ShipLedger ledger = new ShipLedger((shipId, coord) -> { });
        ledger.settle(SHIP, coord(3, 100));

        ledger.updatePosition(SHIP, coord(3, 2500), Double.NaN);

        assertEquals("the self-reported pose is the ship's coordinate now",
                coord(3, 2500), ledger.get(SHIP).coord);
        assertEquals("a position report does not change the lifecycle state",
                ShipLedger.State.SETTLED, ledger.get(SHIP).state);
    }

    @Test
    public void positionReportNeverTouchesAShipInTransit() {
        ShipLedger ledger = new ShipLedger((shipId, coord) -> { });
        ledger.beginTransit(SHIP, coord(9, 0));

        ledger.updatePosition(SHIP, coord(1, 1), Double.NaN); // a stale pose from a parked hull

        assertEquals("a parked ship's coordinate is owned by the transit integrator",
                coord(9, 0), ledger.get(SHIP).coord);
        assertEquals(ShipLedger.State.IN_TRANSIT, ledger.get(SHIP).state);
    }

    @Test
    public void arrivalAfterTransitSettlesAtTheTarget() {
        // The transit-arrival amnesia fix: after a jump the ship's coordinate must survive in the
        // ledger instead of vanishing with the finished transit record.
        ShipLedger ledger = new ShipLedger((shipId, coord) -> { });
        ledger.settle(SHIP, coord(1, 0));
        ledger.beginTransit(SHIP, coord(2, 0));
        ledger.settle(SHIP, coord(2, 0));

        ShipLedger.Entry e = ledger.get(SHIP);
        assertEquals(coord(2, 0), e.coord);
        assertEquals(ShipLedger.State.SETTLED, e.state);
    }

    @Test
    public void removalAndUnknownShipsAnswerNull() {
        ShipLedger ledger = new ShipLedger((shipId, coord) -> { });
        assertNull(ledger.get(SHIP));
        ledger.updatePosition(SHIP, coord(1, 1), Double.NaN); // reporting an unknown ship is a safe no-op
        assertNull(ledger.get(SHIP));

        ledger.settle(SHIP, coord(1, 0));
        ledger.remove(SHIP);
        assertNull(ledger.get(SHIP));
        assertEquals(0, ledger.size());
    }

    /**
     * INV-SPC-23: the hull radius the ledger holds for a ship is the last one the ship measured. A ship that
     * came into space (settled with no row before it) holds none; its first self-report with a measurement
     * gives it one; a report that measured nothing keeps it; a second measurement replaces it; a departure
     * into transit, a report while in transit, and the arrival's settle all carry it unchanged. The
     * radii are inputs, any two distinct finite numbers.
     */
    @Test
    @Pins("INV-SPC-23")
    @RedWitness(verdict = "measured", member = "ShipLedger#updatePosition",
            at = "Double.isNaN(hullRadius) ? e.hullRadius : hullRadius", replacedBy = "e.hullRadius",
            fails = "INV-SPC-23 measured", on = "2026-10-25")
    @RedWitness(verdict = "kept", member = "ShipLedger#updatePosition",
            at = "Double.isNaN(hullRadius) ? e.hullRadius : hullRadius", replacedBy = "hullRadius",
            fails = "INV-SPC-23 kept", on = "2026-10-25")
    @RedWitness(verdict = "carried into transit", member = "ShipLedger#beginTransit",
            at = "hullRadiusOf(shipId)", replacedBy = "Double.NaN",
            fails = "INV-SPC-23 carried into transit", on = "2026-10-25")
    @RedWitness(verdict = "none yet", member = "ShipLedger#settle",
            at = "hullRadiusOf(shipId)", replacedBy = "0.0D",
            fails = "INV-SPC-23 none yet", on = "2026-10-25")
    @RedWitness(verdict = "carried by the arrival", member = "ShipLedger#settle",
            at = "hullRadiusOf(shipId)", replacedBy = "Double.NaN",
            fails = "INV-SPC-23 carried by the arrival", on = "2026-10-25")
    public void theHullAShipMeasuredIsTheLedgersUntilItMeasuresAnother() {
        double first = 7.25D;
        double second = 9.5D;
        ShipLedger ledger = new ShipLedger((shipId, coord) -> { });
        ledger.settle(SHIP, coord(3, 100));
        assertTrue("INV-SPC-23 none yet: a ship that has not measured itself holds no radius",
                Double.isNaN(ledger.get(SHIP).hullRadius));

        ledger.updatePosition(SHIP, coord(3, 110), first);
        assertEquals("INV-SPC-23 measured: the self-report's measurement", first, ledger.get(SHIP).hullRadius, 0.0D);
        ledger.updatePosition(SHIP, coord(3, 120), Double.NaN);
        assertEquals("INV-SPC-23 kept: a report that measured nothing", first, ledger.get(SHIP).hullRadius, 0.0D);
        ledger.updatePosition(SHIP, coord(3, 130), second);
        assertEquals("INV-SPC-23 measured: a second measurement replaces the first", second,
                ledger.get(SHIP).hullRadius, 0.0D);

        ledger.beginTransit(SHIP, coord(5, 0));
        assertEquals("INV-SPC-23 carried into transit", second, ledger.get(SHIP).hullRadius, 0.0D);
        ledger.updatePosition(SHIP, coord(1, 1), first);
        assertEquals("INV-SPC-23 carried into transit: a report while parked changes nothing", second,
                ledger.get(SHIP).hullRadius, 0.0D);
        ledger.settle(SHIP, coord(5, 0));
        assertEquals("INV-SPC-23 carried by the arrival", second, ledger.get(SHIP).hullRadius, 0.0D);
    }
}
