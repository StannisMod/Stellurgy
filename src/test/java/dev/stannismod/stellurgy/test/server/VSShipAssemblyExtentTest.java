package dev.stannismod.stellurgy.test.server;

import org.junit.After;
import org.junit.Test;
import org.valkyrienskies.mod.common.ships.block_relocation.SpatialDetector;

import dev.stannismod.stellurgy.test.ArrangementFailure;
import dev.stannismod.stellurgy.test.Disposal;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * How large a hull the physics substrate turns into a ship: what it copies into the ship's shipyard,
 * and what it refuses instead.
 *
 * <p>NEW-GROUP: VS assembly by EXTENT — a hull's height above its flight computer and its reach to the
 * side, against the shipyard the substrate gives it, and whose shipyard claim it is built in. No server group holds VS assembly; the server
 * tier has no group classes yet, and the existing VS classes each own one crossing or flight path.</p>
 *
 * <p>The subject is {@code WorldServerShipManager#spawnNewShips} and the two decisions inside it: where
 * the found blocks land in the shipyard ({@code shipyardOffset}, with the claim sized by
 * {@code VSChunkClaim#RADIUS}), and whether the structure is refused ({@code refusalOf}). Each
 * scenario stands in its own empty space-pool world, because a hull reaching the full detection reach
 * is wider than any plot, and an empty world is where a crossing assembles a ship in play.</p>
 *
 * <p>What it observes: the substrate's own records, {@code ship_spawned} and {@code ship_spawn_refused},
 * for the spawn's outcome; and the blocks that physically stand in the ship's claim chunks
 * ({@code space yard-blocks}) for what was copied. It does NOT read the registry's block list for that,
 * because a block can be in that list without having been copied — which is the defect the second
 * scenario exists for.</p>
 *
 * <p>A crossing is seen through its production entry ({@code VSIntegration#crossShip}, driven by the
 * {@code vs ship-repack} probe), for the one question that belongs here: whether it refuses a hull the
 * substrate would not rebuild BEFORE it cuts anything. What it does not see is a jump: the jump gate's
 * refusal of the same hull is a unit test of the gate.</p>
 */
public class VSShipAssemblyExtentTest extends AbstractSharedServerTest {

    /** Long enough for the ship manager's next pass, which drains the spawn queue, with room to spare. */
    private static final int SPAWN_BUDGET_TICKS = 100;

    /** The height the flight computer stands at in every scenario; the world is empty around it. */
    private static final int DECK_Y = 100;

    /**
     * Every ship this scenario's assemblies built and nothing has collected since, as {@code {dim, ship}}:
     * disposed of when the scenario ends, each by its own id.
     */
    private final java.util.List<String[]> standing = new java.util.ArrayList<>();

    @After
    public void disposeOfTheShips() throws Exception {
        try {
            for (String[] ship : standing) {
                int dim = Integer.parseInt(ship[0]);
                Events events = new Events(c -> read(c).raw(),
                        ticks -> GameTicks.advance(client(), GameTicks.world(dim), ticks), evictionReports());
                Disposal.ship(c -> arrange(c).raw(), events, dim, ship[1]);
            }
        } finally {
            standing.clear();
        }
    }

    /**
     * A hull standing higher above its flight computer than the shipyard's default placement leaves
     * room for is assembled, and every one of its blocks is copied.
     *
     * <p>Contract: this fails if {@code WorldServerShipManager#shipyardOffset} stops fitting a hull
     * into the world's height when it reaches more than half of it above its anchor.</p>
     *
     * <p>Without the fit the copy writes past the world's top: the server's world tick throws
     * {@code IllegalArgumentException: Cannot store block position} from {@code spawnNewShips} and the
     * server goes down, which is why the witness's failure is the bridge's and not an assertion's.</p>
     */
    @Pins("INV-VSK-38")
    @RedWitness(member = "WorldServerShipManager#shipyardOffset", at = "if (minY <= maxY) {",
            replacedBy = "if (Boolean.FALSE) {", fails = "Server bridge exchange failed", on = "2026-10-26")
    @Test
    public void aHullStandingFarAboveItsComputerIsAssembledWhole() throws Exception {
        int dim = emptyWorld();
        int top = 240; // 140 blocks above the computer: past the 128 the default placement leaves room for
        arrange("stellurgytest place " + dim + " 0 " + DECK_Y + " 0 stellurgy:advancedFlightComputer");
        arrange("stellurgytest fill " + dim + " 0 " + (DECK_Y + 1) + " 0 0 " + top + " 0 minecraft:stone");

        Assembled craft = assemble(dim, 0, DECK_Y, 0, 0, top, 0);

        assertSpawned(craft, "a hull 140 blocks tall above its flight computer must become a ship");
        assertEquals("every block of the hull must stand in the ship's shipyard after assembly — "
                        + "a shortfall is a block the copy lost",
                craft.built, yardBlocks(dim, craft.ship));
    }

    /**
     * A hull reaching the full detection reach to either side of its flight computer is assembled with
     * every block copied, none falling outside the ship's claim.
     *
     * <p>Contract: this fails if the claim {@code WorldServerShipManager#spawnNewShips} fills stops
     * covering everything {@code SpatialDetector} can find, i.e. if {@code VSChunkClaim#RADIUS} and
     * {@code SpatialDetector#MAX_REACH} come apart.</p>
     */
    @Pins("INV-VSK-08")
    @RedWitness(member = "VSChunkClaim#RADIUS",
            at = "(org.valkyrienskies.mod.common.ships.block_relocation.SpatialDetector.MAX_REACH + 15) / 16;",
            replacedBy = "(org.valkyrienskies.mod.common.ships.block_relocation.SpatialDetector.MAX_REACH + 15) / 16 - 1;",
            fails = "every block of the hull must stand in the ship's shipyard after assembly", on = "2026-10-26")
    @Test
    public void aHullReachingTheFullDetectionReachKeepsEveryBlock() throws Exception {
        int dim = emptyWorld();
        int reach = SpatialDetector.MAX_REACH;
        arrange("stellurgytest place " + dim + " 0 " + DECK_Y + " 0 stellurgy:advancedFlightComputer");
        arrange("stellurgytest fill " + dim + " " + (-reach) + " " + DECK_Y + " 0 -1 " + DECK_Y
                + " 0 minecraft:stone");
        arrange("stellurgytest fill " + dim + " 1 " + DECK_Y + " 0 " + reach + " " + DECK_Y
                + " 0 minecraft:stone");

        Assembled craft = assemble(dim, -reach, DECK_Y, 0, reach, DECK_Y, 0);

        assertSpawned(craft, "a hull reaching " + reach + " blocks to each side must become a ship");
        assertEquals("every block of the hull must stand in the ship's shipyard after assembly — "
                        + "a shortfall is a block copied into a chunk the ship does not own",
                craft.built, yardBlocks(dim, craft.ship));
    }

    /**
     * A hull continuing past the detection reach is refused as a whole, and stays standing where it
     * was built — it is never cut down to the part the detection could see.
     *
     * <p>Contract: this fails if {@code WorldServerShipManager#refusalOf} stops refusing a structure
     * whose detection reported {@code SpatialDetector#reachExceeded}.</p>
     */
    @Pins("INV-VSK-38")
    @RedWitness(verdict = "refused", member = "WorldServerShipManager#refusalOf",
            at = "return detector.reachExceeded ? SpawnRefusal.REACH_EXCEEDED : null;", replacedBy = "return null;",
            fails = "must be REFUSED by the substrate", on = "2026-10-26")
    @RedWitness(verdict = "not also registered", member = "WorldServerShipManager#spawnNewShips",
            at = "continue; // Skip ship construction", replacedBy = "",
            fails = "a refused hull must not ALSO be registered as a ship", on = "2026-10-26")
    @Test
    public void aHullContinuingPastTheReachIsRefusedAndLeftStanding() throws Exception {
        int dim = emptyWorld();
        int past = SpatialDetector.MAX_REACH + 1;
        arrange("stellurgytest place " + dim + " 0 " + DECK_Y + " 0 stellurgy:advancedFlightComputer");
        arrange("stellurgytest fill " + dim + " 1 " + DECK_Y + " 0 " + past + " " + DECK_Y
                + " 0 minecraft:stone");

        Assembled craft = assemble(dim, 0, DECK_Y, 0, past, DECK_Y, 0);

        assertTrue("a hull reaching " + past + " blocks from its flight computer must be REFUSED by the"
                        + " substrate, not built from the part of it the detection reached; outcome: "
                        + craft.outcome,
                craft.refused());
        String reason = Events.text(craft.outcome, "reason");
        assertTrue("the refusal must say why: " + craft.outcome, reason != null && !reason.isEmpty());
        // The refusal record above is the decision being taken; a registration of the same craft
        // would be written by the same pass, so the window since the mark is the one to read.
        String window = craft.log.since(craft.mark);
        Events.assertInstrumentRan(window, "ship_spawn_pass", "the refused hull was not also registered");
        assertFalse("a refused hull must not ALSO be registered as a ship: " + window,
                Events.anyRecordHasAll(window, "type", "ship_spawned", "vsShip", craft.ship));
        for (int x : new int[]{1, past}) {
            assertEquals("the refused hull's block at x=" + x + " must still stand where it was built",
                    "minecraft:stone",
                    read("stellurgytest space get-block " + dim + " " + x + " " + DECK_Y + " 0").text("block"));
        }
    }

    /**
     * A ship that grew past the detection reach after it was assembled is NOT cut by a crossing: the
     * crossing asks the substrate first, is refused, and leaves every block of the ship where it was —
     * rather than cutting it out and handing the far end a hull it will not build.
     *
     * <p>Contract: this fails if {@code VSIntegration#crossShip} stops refusing, before the cut, a hull
     * whose {@code VSBridge#assemblyRefusal} is not null.</p>
     *
     * <p>The witness breaks the crossing's question to the substrate, {@code VSBridge#assemblyRefusal}, rather
     * than {@code VSIntegration#crossShip}'s own refusal: {@code crossShip} is overloaded, and a record naming it
     * resolves to the first overload, which only delegates.</p>
     */
    @Pins("INV-VSI-18")
    @RedWitness(member = "VSBridge#assemblyRefusal", at = "if (refusal == null) {", replacedBy = "if (Boolean.TRUE) {",
            fails = "must not cross", on = "2026-10-19")
    @Test
    public void aShipThatGrewPastTheReachIsNotCutByACrossing() throws Exception {
        int dim = emptyWorld();
        int hullEnd = 4;
        arrange("stellurgytest place " + dim + " 0 " + DECK_Y + " 0 stellurgy:advancedFlightComputer");
        arrange("stellurgytest fill " + dim + " 1 " + DECK_Y + " 0 " + hullEnd + " " + DECK_Y
                + " 0 minecraft:stone");
        Assembled craft = assemble(dim, 0, DECK_Y, 0, hullEnd, DECK_Y, 0);
        assertSpawned(craft, "the small hull the scenario grows must first be a ship");

        // Grow it in its own shipyard, in line with the hull, to one block past the reach.
        Reply afc = read("stellurgytest space yard-afc " + dim + " " + craft.ship);
        assertTrue("the new ship's flight computer must stand in its shipyard: " + afc, afc.bool("found"));
        int ax = afc.integer("x"), ay = afc.integer("y"), az = afc.integer("z");
        int past = SpatialDetector.MAX_REACH + 1;
        Reply grown = arrange("stellurgytest fill " + dim + " " + (ax + hullEnd + 1) + " " + ay + " " + az
                + " " + (ax + past) + " " + ay + " " + az + " minecraft:stone");
        int hull = craft.built + grown.integer("placed");
        assertEquals("the growth must land in the ship's own shipyard before the crossing is asked",
                hull, yardBlocks(dim, craft.ship));

        // The crossing, sent to open sky in the same world.
        int dstX = 0, dstY = DECK_Y + 50, dstZ = 400;
        Reply crossed = act("stellurgytest vs ship-repack " + dim + " id " + craft.ship + " 0 " + DECK_Y
                + " 0 " + dstX + " " + dstY + " " + dstZ);
        assertFalse("a hull reaching " + past + " blocks from its computer must not cross: " + crossed,
                crossed.bool("ok"));
        assertFalse("the crossing must say it was refused, and why: " + crossed,
                crossed.text("refusal").isEmpty());
        assertEquals("a refused crossing must leave every block of the ship in its shipyard",
                hull, yardBlocks(dim, craft.ship));
        assertEquals("nothing may have been pasted at the destination",
                "minecraft:air",
                read("stellurgytest space get-block " + dim + " " + dstX + " " + dstY + " " + dstZ).text("block"));
    }

    /**
     * A ship whose flight computer was broken after it was assembled is NOT cut by a crossing: the
     * far end anchors its rebuild on that computer, and without one it would take nothing.
     *
     * <p>Contract: this fails if {@code VSIntegration#crossShip} stops refusing, before the cut, a hull
     * in which it finds no flight computer.</p>
     *
     * <p>The witness takes away the no-computer refusal where the crossing turns it into the refusal it acts on,
     * {@code VSBridge#describe}: {@code VSIntegration#crossShip} is overloaded, and a record naming it resolves
     * to the first overload, which only delegates. Broken so, the crossing cuts the hull, the far end builds
     * nothing ({@code "ok":false}), and the reply carries {@code "refusal":null}, which the refusal verdict's
     * read of {@code refusal} rejects before its assertion.</p>
     */
    @Pins("INV-VSI-18")
    @RedWitness(member = "VSBridge#describe", at = "return \"the hull carries no flight computer\";",
            replacedBy = "return null;", fails = "did not report `refusal`", on = "2026-10-19")
    @Test
    public void aShipWithItsComputerBrokenIsNotCutByACrossing() throws Exception {
        int dim = emptyWorld();
        int hullEnd = 4;
        arrange("stellurgytest place " + dim + " 0 " + DECK_Y + " 0 stellurgy:advancedFlightComputer");
        arrange("stellurgytest fill " + dim + " 1 " + DECK_Y + " 0 " + hullEnd + " " + DECK_Y
                + " 0 minecraft:stone");
        Assembled craft = assemble(dim, 0, DECK_Y, 0, hullEnd, DECK_Y, 0);
        assertSpawned(craft, "the hull whose computer the scenario breaks must first be a ship");

        Reply afc = read("stellurgytest space yard-afc " + dim + " " + craft.ship);
        assertTrue("the new ship's flight computer must stand in its shipyard: " + afc, afc.bool("found"));
        arrange("stellurgytest place " + dim + " " + afc.integer("x") + " " + afc.integer("y") + " "
                + afc.integer("z") + " minecraft:stone");
        assertFalse("the computer must be gone before the crossing is asked",
                read("stellurgytest space yard-afc " + dim + " " + craft.ship).bool("found"));
        int hull = yardBlocks(dim, craft.ship);

        int dstX = 0, dstY = DECK_Y + 50, dstZ = 400;
        Reply crossed = act("stellurgytest vs ship-repack " + dim + " id " + craft.ship + " 0 " + DECK_Y
                + " 0 " + dstX + " " + dstY + " " + dstZ);
        assertFalse("a hull with no flight computer must not cross: " + crossed, crossed.bool("ok"));
        assertFalse("the crossing must say it was refused, and why: " + crossed,
                crossed.text("refusal").isEmpty());
        assertEquals("a refused crossing must leave every block of the ship in its shipyard",
                hull, yardBlocks(dim, craft.ship));
        assertEquals("nothing may have been pasted at the destination",
                "minecraft:air",
                read("stellurgytest space get-block " + dim + " " + dstX + " " + dstY + " " + dstZ).text("block"));
    }

    /**
     * A ship that no longer exists gives its shipyard claim back, and the next ship assembled in that
     * world is built in it — rather than every assembly taking a fresh claim further along a strip that
     * runs past the world's edge after a few hundred.
     *
     * <p>Contract: this fails if {@code WorldServerShipManager#removeRecord} stops handing the claim of a
     * collected ship back to {@code ShipChunkAllocator#allocateNextChunkClaim}.</p>
     */
    @Pins("INV-VSK-41")
    @RedWitness(member = "ShipChunkAllocator#releaseChunkClaim", at = "releasedClaimZ.add(center.z);",
            replacedBy = "", fails = "the second ship must be built in the claim the collected first ship gave back",
            on = "2026-10-19")
    @Test
    public void aCollectedShipsClaimIsTheNextShipsClaim() throws Exception {
        int dim = emptyWorld();
        arrange("stellurgytest place " + dim + " 0 " + DECK_Y + " 0 stellurgy:advancedFlightComputer");
        arrange("stellurgytest fill " + dim + " 1 " + DECK_Y + " 0 2 " + DECK_Y + " 0 minecraft:stone");
        Assembled first = assemble(dim, 0, DECK_Y, 0, 2, DECK_Y, 0);
        assertSpawned(first, "the first ship must be built");
        Reply firstAfc = read("stellurgytest space yard-afc " + dim + " " + first.ship);
        assertTrue("the first ship's computer must stand in its shipyard: " + firstAfc, firstAfc.bool("found"));
        int ax = firstAfc.integer("x"), ay = firstAfc.integer("y"), az = firstAfc.integer("z");

        // Empty its shipyard: a ship that owns no blocks is collected by the substrate on its next tick.
        long gone = first.log.markInstrumented();
        arrange("stellurgytest fill " + dim + " " + ax + " " + ay + " " + az + " " + (ax + 2) + " " + ay + " "
                + az + " minecraft:air");
        String removed = first.log.awaitRecordWithFields(gone, "ship_removed",
                "the emptied first ship must be collected", SPAWN_BUDGET_TICKS, "vsShip", first.ship);
        assertNotNull("the collection must name the first ship: " + removed, removed);
        standing.removeIf(ship -> ship[1].equals(first.ship));

        int secondZ = 20;
        arrange("stellurgytest place " + dim + " 0 " + DECK_Y + " " + secondZ
                + " stellurgy:advancedFlightComputer");
        arrange("stellurgytest fill " + dim + " 1 " + DECK_Y + " " + secondZ + " 2 " + DECK_Y + " " + secondZ
                + " minecraft:stone");
        Assembled second = assemble(dim, 0, DECK_Y, secondZ, 2, DECK_Y, secondZ);
        assertSpawned(second, "the second ship must be built");
        Reply secondAfc = read("stellurgytest space yard-afc " + dim + " " + second.ship);
        assertTrue("the second ship's computer must stand in its shipyard: " + secondAfc,
                secondAfc.bool("found"));

        // A ship's computer stands on its claim's centre, so equal positions are one claim.
        assertEquals("the second ship must be built in the claim the collected first ship gave back"
                        + " (first at z=" + az + ")",
                az, secondAfc.integer("z"));
        assertEquals("…and at the same X of that claim", ax, secondAfc.integer("x"));
    }

    // ---- the chain every scenario shares ---------------------------------------------------------

    /** What came of handing a hull to the assembly: its name, how many blocks it was, and the record. */
    private static final class Assembled {
        final String ship;
        final int built;
        final long mark;
        final Events log;
        /** The {@code ship_spawned} or {@code ship_spawn_refused} record naming this craft. */
        final String outcome;

        Assembled(String ship, int built, long mark, Events log, String outcome) {
            this.ship = ship;
            this.built = built;
            this.mark = mark;
            this.log = log;
            this.outcome = outcome;
        }

        boolean refused() {
            return "ship_spawn_refused".equals(Events.text(outcome, "type"));
        }
    }

    /**
     * Hand the box to the assembly and wait for the substrate to decide: the first record naming this
     * craft as spawned or as refused closes the wait, so a refusal is read the moment it is made
     * rather than after the spawn budget runs out.
     */
    private Assembled assemble(int dim, int x1, int y1, int z1, int x2, int y2, int z2) throws Exception {
        Events log = new Events(c -> read(c).raw(),
                ticks -> GameTicks.advance(client(), GameTicks.world(dim), ticks), evictionReports());
        long mark = log.markInstrumented();
        Reply handed = arrange("stellurgytest space assemble-box " + dim + " " + x1 + " " + y1 + " " + z1
                + " " + x2 + " " + y2 + " " + z2);
        String ship = handed.text("ship");
        String reply = log.awaitMatching(mark, null,
                since -> Events.anyRecordHasAll(since, "type", "ship_spawned", "vsShip", ship)
                        || Events.anyRecordHasAll(since, "type", "ship_spawn_refused", "vsShip", ship),
                "naming ship " + ship + " as spawned or refused",
                "the substrate must decide whether the hull handed to it becomes a ship",
                SPAWN_BUDGET_TICKS);
        Events.assertInstrumentRan(reply, "ship_spawn_pass", "the spawn pass decided about this hull");
        String outcome = null;
        for (String type : new String[]{"ship_spawned", "ship_spawn_refused"}) {
            java.util.List<String> named = Events.recordsWhereAll(reply, "type", type, "vsShip", ship);
            if (!named.isEmpty()) {
                outcome = named.get(named.size() - 1);
            }
        }
        if ("ship_spawned".equals(Events.text(outcome, "type"))) {
            standing.add(new String[]{String.valueOf(dim), ship});
        }
        return new Assembled(ship, handed.integer("built"), mark, log, outcome);
    }

    private static void assertSpawned(Assembled craft, String what) {
        assertFalse(what + " — the substrate REFUSED it: " + craft.outcome, craft.refused());
    }

    /** The blocks physically standing in the ship's claim chunks. */
    private int yardBlocks(int dim, String ship) throws Exception {
        Reply yard = read("stellurgytest space yard-blocks " + dim + " " + ship);
        assertTrue("the registry must know the ship it just announced: " + yard, yard.bool("known"));
        return yard.integer("yardBlocks");
    }

    /**
     * Pins INV-VSK-06's second half: a ship declared finished leaves nothing in its shipyard — the chunks
     * its hull stood in are emptied with it. The flight computer's place in the shipyard is read while the
     * ship lives, and read again once the substrate has announced the ship destroyed.
     *
     * <p>What it does NOT pin: the clause's first half, that a dead ship's blocks are never copied back into
     * the world. A ship nobody is deconstructing copies nothing back whatever its dead flag says
     * ({@code DeconstructState.NOT_DECONSTRUCTING} carries no copy), so the dead guard in
     * {@code PhysicsObject#destroyShip} only decides for a ship an operator is deconstructing at the moment
     * it is discarded, and no instrument here can stage those two in one tick.</p>
     */
    @Pins("INV-VSK-06")
    @RedWitness(member = "PhysicsObject#destroyShip", at = "getClaimedChunkCache().deleteShipChunksFromWorld();",
            replacedBy = "", fails = "a discarded ship's shipyard must be emptied", on = "2026-10-27")
    @Test
    public void aDiscardedShipLeavesNothingInItsShipyard() throws Exception {
        FixtureSite site = clearedSite(2, 3, "the hull and its flight computer");
        int dim = site.dim;
        arrange("stellurgytest fill " + dim + " " + (site.x - 1) + " " + site.y + " " + (site.z - 1) + " "
                + (site.x + 1) + " " + site.y + " " + (site.z + 1) + " minecraft:iron_block")
                .requireOk("the hull's floor must stand");
        arrange("stellurgytest place " + dim + " " + site.x + " " + (site.y + 1) + " " + site.z
                + " stellurgy:advancedflightcomputer").requireOk("the flight computer must stand");

        Events events = new Events(c -> read(c).raw(),
                ticks -> GameTicks.advance(client(), GameTicks.world(dim), ticks), evictionReports());
        long mark = events.mark();
        Reply handed = arrange("stellurgytest space assemble-box " + dim + " " + (site.x - 1) + " " + site.y + " "
                + (site.z - 1) + " " + (site.x + 1) + " " + (site.y + 1) + " " + (site.z + 1))
                .requireOk("the hull must be handed to the assembly");
        // Absence is the answer: the verb writes `ship` as JSON null when production refused the hull,
        // which is the refusal the premise below names.
        String ship = handed.textOr("ship", null);
        ArrangementFailure.requireArranged("the assembly must take a hull with a flight computer: " + handed,
                ship != null);
        events.awaitRecordWithFields(mark, "ship_lifecycle", "the assembly of ship " + ship, SPAWN_BUDGET_TICKS,
                "ship", ship, "cause", "ASSEMBLED");

        Reply afc = read("stellurgytest space yard-afc " + dim + " " + ship);
        ArrangementFailure.requireArranged("the living ship's flight computer must stand in its shipyard: " + afc,
                afc.bool("found"));
        String at = dim + " " + afc.integer("x") + " " + afc.integer("y") + " " + afc.integer("z");
        Reply before = read("stellurgytest block at " + at);
        ArrangementFailure.requireArranged("the shipyard must hold the hull before the ship is discarded: " + before,
                "stellurgy:advancedflightcomputer".equals(before.text("block")));

        Disposal.ship(c -> arrange(c).raw(), events, dim, ship);

        Reply after = read("stellurgytest block at " + at);
        assertTrue("a discarded ship's shipyard must be emptied with it; the flight computer's place reads "
                + after, after.bool("isAir"));
    }

    /** A fresh, empty space-pool world of this scenario's own. */
    private int emptyWorld() throws Exception {
        int dim = arrange("stellurgytest space pool-register 1").intArray("dims")[0];
        Reply loaded = arrange("stellurgytest space load " + dim + " extent_" + scenarioName.getMethodName());
        assertTrue("the scenario's empty world must be loaded: " + loaded, loaded.bool("present"));
        return dim;
    }
}
