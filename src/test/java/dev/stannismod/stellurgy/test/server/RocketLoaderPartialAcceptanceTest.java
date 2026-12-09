package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.ScenarioRockets;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Wait;
import org.junit.After;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.*;

public class RocketLoaderPartialAcceptanceTest extends AbstractSharedServerTest {
    private final ScenarioRockets rockets = ScenarioRockets.of(commands(), evictionReports());

    /** The cargo stack the fixture authors into the loader's hatch: one full slot of cobblestone.
     * Count in items. Source: the hatch fill below, whose amount the first update asserts back. */
    private static final int AUTHORED_CARGO_STACK = 64;
    private final List<String> heldChunks = new ArrayList<>();

    @After
    public void releaseOwnedFixtures() throws Exception {
        try {
            rockets.disposeStanding();
        } finally {
            for (String chunk : heldChunks) arrange("stellurgytest chunk release " + chunk).requireOk();
        }
    }

    @Pins("INV-INFRA-15")
    @RedWitness(member = "TileRocketLoader#update",
            at = "ItemStack simulatedExtract = ownHandler.extractItem(ownSlot, maxToMove, true);",
            replacedBy = "ItemStack simulatedExtract = ownHandler.extractItem(ownSlot, maxToMove, false);",
            fails = "an accepted simulation must have a real insert", on = "2026-11-27")
    @RedWitness(member = "TileRocketLoader#update",
            at = "ItemStack simulatedRemainder = ItemHandlerHelper.insertItem(rocketHandler, simulatedExtract, true);",
            replacedBy = "ItemStack simulatedRemainder = ItemHandlerHelper.insertItem(rocketHandler, simulatedExtract, false);",
            fails = "the receiver must first be queried without changing it", on = "2026-11-27")
    @RedWitness(member = "TileRocketLoader#update",
            at = "ItemStack actuallyExtracted = ownHandler.extractItem(ownSlot, accepted, false);",
            replacedBy = "ItemStack actuallyExtracted = ownHandler.extractItem(ownSlot, maxToMove, false);",
            fails = "the committed offer must be limited to what was accepted", on = "2026-11-27")
    @RedWitness(member = "TileRocketLoader#update",
            at = "ItemStack remainder = ItemHandlerHelper.insertItem(rocketHandler, actuallyExtracted, false);",
            replacedBy = "ItemStack remainder = ItemStack.EMPTY;",
            fails = "an accepted simulation must have a real insert", on = "2026-11-27")
    @Test
    public void simulationPrecedesCommitAndOnlyAcceptedItemsAreOffered() throws Exception {
        for (Transfer transfer : transfersInThreeCapacityRegions()) {
            assertFalse("the receiver must be queried even when it is full", transfer.inserts.isEmpty());
            Reply simulation = Reply.of(transfer.inserts.get(0));
            assertTrue("the receiver must first be queried without changing it", simulation.bool("simulate"));
            int accepted = Math.min(transfer.freeItemSpaces, simulation.integer("offered"));
            assertEquals("the real receiver must report the capacity it was given", accepted,
                    simulation.integer("offered") - simulation.integer("remainder"));
            if (accepted > 0) {
                assertTrue("an accepted simulation must have a real insert", transfer.inserts.size() >= 2);
                Reply committed = Reply.of(transfer.inserts.get(1));
                assertFalse("the accepted insert must really commit", committed.bool("simulate"));
                assertEquals("the committed offer must be limited to what was accepted", accepted, committed.integer("offered"));
                assertEquals("a well-behaved receiver must accept the agreed quantity", 0, committed.integer("remainder"));
            } else {
                assertEquals("a refused simulation must not extract or commit", 1, transfer.inserts.size());
            }
        }
    }

    @Pins("INV-INFRA-15")
    @RedWitness(member = "TileRocketLoader#update",
            at = "ItemStack actuallyExtracted = ownHandler.extractItem(ownSlot, accepted, false);",
            replacedBy = "ItemStack actuallyExtracted = ownHandler.extractItem(ownSlot, accepted, true);",
            fails = "the rocket must gain exactly what the loader loses", on = "2026-11-27")
    @RedWitness(member = "TileRocketLoader#update",
            at = "ItemStack remainder = ItemHandlerHelper.insertItem(rocketHandler, actuallyExtracted, false);",
            replacedBy = "ItemStack remainder = ItemStack.EMPTY;",
            fails = "the rocket must gain exactly what the loader loses", on = "2026-11-27")
    @RedWitness(together = {
            @RedWitness.Site(member = "TileRocketLoader#update",
                    at = "ItemStack actuallyExtracted = ownHandler.extractItem(ownSlot, accepted, false);",
                    replacedBy = "ItemStack actuallyExtracted = ownHandler.extractItem(ownSlot, maxToMove, false);"),
            @RedWitness.Site(member = "TileRocketLoader#update",
                    at = "ItemHandlerHelper.insertItem(ownHandler, remainder, false);", replacedBy = "")},
            fails = "the rocket must gain exactly what the loader loses", on = "2026-11-27")
    @Test
    public void fullPartialAndRefusedAcceptanceConserveEveryItem() throws Exception {
        for (Transfer transfer : transfersInThreeCapacityRegions()) {
            int lost = transfer.completed.integer("ownBefore") - transfer.completed.integer("ownAfter");
            int gained = transfer.completed.integer("rocketAfter") - transfer.completed.integer("rocketBefore");
            assertEquals("the rocket must gain exactly what the loader loses: " + transfer.completed, lost, gained);
            assertFalse("the loader must actually try the receiver", transfer.inserts.isEmpty());
            int expected = Math.min(transfer.freeItemSpaces, Reply.of(transfer.inserts.get(0)).integer("offered"));
            assertEquals("the receiver must gain exactly the quantity that fits", expected, gained);
        }
    }

    @Wait(shape = Wait.Shape.STIMULUS, at = "for (int region = 0; region < 3; region++)",
            why = "Each region supplies a new loader and rocket with a different physical receiver capacity; every iteration is a distinct transfer request.")
    private List<Transfer> transfersInThreeCapacityRegions() throws Exception {
        List<Transfer> transfers = new ArrayList<>();
        Events events = new Events(command -> read(command).raw(),
                ticks -> GameTicks.advanceWorld(client(), plot().dim, ticks), evictionReports());
        for (int region = 0; region < 3; region++) {
            FixtureSite site = FixtureSite.openAir(plot().dim, plot().x(region * 20), plot().z(0));
            for (int chunkX = (site.x - 4) >> 4; chunkX <= (site.x + 8) >> 4; chunkX++) {
                for (int chunkZ = (site.z - 3) >> 4; chunkZ <= (site.z + 8) >> 4; chunkZ++) {
                    String chunk = site.dim + " " + chunkX + " " + chunkZ;
                    if (!heldChunks.contains(chunk)) {
                        arrange("stellurgytest chunk forceload " + chunk).requireOk();
                        heldChunks.add(chunk);
                    }
                }
            }
            int rocket = rockets.assembleAt(site, command -> act(command).raw(), "with-cargo", 2, 10,
                    "the cargo receiver whose free item space controls this transfer");
            Reply filled = arrange("stellurgytest rocket storage-item-fill " + rocket + " minecraft:cobblestone " + Integer.MAX_VALUE);
            filled.requireOk();
            int capacity = filled.integer("totalPlaced");
            int freeItemSpaces = region == 0 ? capacity : region == 1 ? 7 : 0;
            requireArranged("cargo must have enough capacity for both acceptance regions", capacity > 7);
            Reply removed = arrange("stellurgytest rocket storage-item-remove " + rocket + " minecraft:cobblestone " + freeItemSpaces);
            removed.requireOk();
            requireArranged("the receiver must have exactly the requested free item space", removed.integer("removed") == freeItemSpaces);
            int x = site.x - 3;
            int y = site.y + 1;
            String at = site.dim + " " + x + " " + y + " " + site.z;
            arrange("stellurgytest place " + at + " stellurgy:loader 3").requireOk();
            arrange("stellurgytest hatch fill " + at + " 0 minecraft:cobblestone " + AUTHORED_CARGO_STACK + " 0").requireOk();
            long mark = events.mark();
            Reply linked = arrange("stellurgytest infra link " + at + " " + rocket);
            requireArranged("the fresh loader must link to its owned receiver", linked.bool("linked"));
            Reply completed = Reply.of(events.awaitRecordWithFields(mark, "rocket_loader_update",
                    "the fresh linked loader must finish its natural update", 100,
                    "dim", Integer.toString(site.dim), "x", Integer.toString(x), "y", Integer.toString(y), "z", Integer.toString(site.z)));
            requireArranged("the first observed update must begin without a cooldown", completed.integer("cooldownBefore") == 0);
            requireArranged("the live source and exact owned rocket must frame this update",
                    completed.bool("sourcePresent") && completed.integer("ownBefore") == AUTHORED_CARGO_STACK && completed.integer("rocket") == rocket);
            requireArranged("the observed receiver must hold the prepared cargo", completed.integer("rocketBefore") == capacity - freeItemSpaces);
            List<String> inserts = Events.recordsWhereAll(events.since(mark, "rocket_loader_insert"),
                    "dim", Integer.toString(site.dim), "x", Integer.toString(x), "y", Integer.toString(y),
                    "z", Integer.toString(site.z), "worldTick", completed.text("worldTick"));
            transfers.add(new Transfer(completed, inserts, freeItemSpaces));
        }
        return transfers;
    }

    private final class Transfer {
        final Reply completed;
        final List<String> inserts;
        final int freeItemSpaces;

        Transfer(Reply completed, List<String> inserts, int freeItemSpaces) {
            this.completed = completed;
            this.inserts = inserts;
            this.freeItemSpaces = freeItemSpaces;
        }
    }
}
