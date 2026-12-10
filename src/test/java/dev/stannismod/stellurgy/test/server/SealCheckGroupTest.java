package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.SealedRoom;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import java.util.List;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

/**
 * THE SEAL CHECK — what the flood fill a zone port runs decides about the room around it, under the
 * fill the game ships with.
 *
 * <p><b>Why a group of its own.</b> The fill's other group, {@link OxygenVentBoundedByBlobCapTest},
 * pins its whole class to a configuration no player runs ({@code atmosphereHandleBitMask = 0}, the
 * synchronous radius fill, and a cap of eight) in a {@code @Before}, because ITS subject is the cap and a
 * small cap is how it is staged. The contracts here are about what the shipped fill decides — the
 * threaded, volume-bounded one — so they cannot stand in a class that switches it off for every method.</p>
 *
 * <p><b>The act and the reading.</b> Every room is a {@link SealedRoom}; nothing here asks for a seal: the
 * vent's own tick runs the check from the moment it is powered, and the decision is read off
 * {@code zone_seal_checked} ({@code MixinSealedZoneSealCheckEvents}), the record written where the zone
 * takes the fill's answer — whether it sealed and how many cells the zone it left holds, in ONE record.
 * Only an ANSWERED record is a decision: the shipped fill runs off-thread, and the check that starts it
 * answers "not yet".</p>
 *
 * <p><b>What this group does not see.</b> A port other than the oxygen vent (the ventilation port
 * anchors the same zone type and is not built here). The client: nothing here asks what a player standing
 * in the room is told. A room larger than the volume cap, which is the other group's.</p>
 */
public class SealCheckGroupTest extends AbstractSharedServerTest {

    private static final int DIM = 0;

    /**
     * Ticks a wait gives the vent to place, power, run its first check and have the off-thread fill
     * answer it. Not a dose: the wait ends on the record. Its size is a deadline for the box, measured
     * 2026-10-26: each room's answered record came 1 to 2 ticks after its first, unanswered one, and all
     * four within 6 ticks of the first record of their scenario (read off the records' own tick stamps).
     */
    private static final int CHECK_BUDGET_TICKS = 200;

    private final Events events = new Events(c -> read(c).raw(),
            ticks -> GameTicks.advanceWorld(client(), DIM, ticks), evictionReports());

    /**
     * INV-SEAL-05: the fill terminates, and either seals the bounded volume the hull encloses or voids
     * the zone ENTIRELY when the hull leaks — never a zone of the cells it happened to reach before
     * giving up.
     *
     * <p>Two rooms built alike, one closed and one with a single block of its east wall missing, so the
     * second's fill escapes into open air and meets the volume cap. The closed room's zone is its
     * interior plus the vent's own block — the fill is seeded at the vent, which stands in the wall — and
     * nothing outside the shell. The open room ends with no zone at all.</p>
     *
     * <p>The termination half is seen as the open room's check ANSWERING: a fill that never stopped would
     * leave the zone waiting forever, and the wait below would expire on it. What this does not see: a
     * fill that terminates by some other route than the cap (the exception branch voids the same way and
     * is not staged here).</p>
     */
    @Pins("INV-SEAL-05")
    @RedWitness(verdict = "both rooms' seal checks must be answered",
            member = "SealedZone#tick", at = "checkSeal(handler, anchor);", replacedBy = "",
            fails = "both rooms' seal checks must be answered", on = "2026-10-26")
    @RedWitness(verdict = "a closed room is sealed to exactly",
            member = "AtmosphereBlob#run", at = "stack.push(searchNextPosition);", replacedBy = "",
            fails = "a closed room is sealed to exactly", on = "2026-10-26")
    @RedWitness(verdict = "a room whose hull leaks",
            member = "AtmosphereBlob#run",
            at = "//Failed to seal, void clearBlob(); lastFillClosed = Boolean.FALSE; executing = false; return; } }"
                    + " } catch (Exception e) {",
            replacedBy = "synchronized (graph) { for (HashedBlockPosition partial : addableBlocks) {"
                    + " super.addBlock(partial, nearbyBlobs); } } lastFillClosed = Boolean.FALSE;"
                    + " executing = false; return; } } } catch (Exception e) {",
            fails = "a room whose hull leaks", on = "2026-10-26")
    @Test
    public void aClosedRoomIsSealedToWhatItEnclosesAndALeakingOneVoidsEntirely() throws Exception {
        FixtureSite site = clearedSite(6, 6, "two small rooms, one closed and one leaking");
        SealedRoom closed = SealedRoom.shell(c -> arrange(c).raw(), DIM, site.x + 2, site.y + 2, site.z,
                3, 2, 4);
        SealedRoom leaking = SealedRoom.shell(c -> arrange(c).raw(), DIM, site.x + 2, site.y + 2, site.z + 6,
                3, 2, 4);
        Reply hole = Reply.of(arrange("stellurgytest fill " + DIM + " " + (leaking.maxX + 1) + " " + leaking.minY
                + " " + leaking.minZ + " " + (leaking.maxX + 1) + " " + leaking.minY + " " + leaking.minZ
                + " minecraft:air").raw());
        requireArranged("one block of the leaking room's east wall must be opened to the air outside: "
                + hole, hole.ok() && hole.integer("placed") == 1);

        long mark = events.mark();
        closed.placeVent(c -> arrange(c).raw());
        leaking.placeVent(c -> arrange(c).raw());
        String reply = events.awaitMatching(mark, "zone_seal_checked",
                r -> answeredAt(r, closed) != null && answeredAt(r, leaking) != null,
                "answered at both vents", "both rooms' seal checks must be answered", CHECK_BUDGET_TICKS);
        Events.assertInstrumentRan(reply, "zone_seal_check_events", "what the two rooms' seal checks decided");

        String closedRecord = answeredAt(reply, closed);
        assertEquals("a closed room is sealed to exactly the cells its shell encloses plus the vent's own"
                        + " block where the fill was seeded (" + closed.interiorCells() + " + 1): " + closedRecord,
                "sealed:true size:" + (closed.interiorCells() + 1), decision(closedRecord));
        String leakingRecord = answeredAt(reply, leaking);
        assertEquals("a room whose hull leaks is not sealed, and keeps NO zone — not the cells the fill"
                        + " reached before it gave up: " + leakingRecord,
                "sealed:false size:0", decision(leakingRecord));
    }

    /**
     * INV-SEAL-03: a block in a chunk the server does not hold is open hull, and asking about it does not
     * load the chunk.
     *
     * <p>Two rooms built alike, each with its east wall in the next chunk to the east. The chunk under the
     * first room's east wall is dropped from memory before its vent is placed; the second room's stays.
     * The second seals — that is the room as built, and the positive half the first room's verdict needs.
     * The first does not seal, keeps no zone, and its wall's chunk is still out of memory after the
     * check: the fill took the unloaded wall for open hull rather than reading it.</p>
     *
     * <p>What this does not see: a seal check that loads the chunk and lets it go again within the same
     * check (the chunk is read once, after the answer); a client.</p>
     */
    @Pins("INV-SEAL-03")
    @RedWitness(verdict = "both rooms' seal checks must be answered",
            member = "SealedZone#tick", at = "checkSeal(handler, anchor);", replacedBy = "",
            fails = "both rooms' seal checks must be answered", on = "2026-10-26")
    @RedWitness(verdict = "the seal check must not load",
            member = "SealableBlockHandler#isBlockSealed(World,BlockPos,Set)",
            at = "!((WorldServer) world).getChunkProvider().chunkExists(pos.getX() >> 4, pos.getZ() >> 4)",
            replacedBy = "Boolean.FALSE",
            fails = "the seal check must not load", on = "2026-10-26")
    @RedWitness(verdict = "a wall in a chunk the server does not hold",
            member = "SealableBlockHandler#isBlockSealed(World,BlockPos,Set)",
            at = "chunkExists(pos.getX() >> 4, pos.getZ() >> 4)) { return false; }",
            replacedBy = "chunkExists(pos.getX() >> 4, pos.getZ() >> 4)) { return true; }",
            fails = "a wall in a chunk the server does not hold", on = "2026-10-26")
    @Test
    public void aWallInAnUnloadedChunkIsOpenHullAndIsNotLoadedToBeAsked() throws Exception {
        FixtureSite site = clearedSite(12, 6, "two rooms whose east walls stand in the next chunk");
        // The first chunk boundary at least eight blocks east of the site: each room's interior ends one
        // block short of it, so its east wall is the boundary's first column.
        int boundaryX = ((site.x + 8 + 15) >> 4) << 4;
        // The two rooms in different chunk ROWS, so dropping the first room's wall chunk leaves the
        // second room's wall chunk standing.
        int firstZ = site.z;
        int secondZ = (((site.z >> 4) + 1) << 4) + 1;
        SealedRoom dropped = SealedRoom.shell(c -> arrange(c).raw(), DIM, boundaryX - 3, site.y + 2, firstZ,
                3, 2, 3);
        SealedRoom kept = SealedRoom.shell(c -> arrange(c).raw(), DIM, boundaryX - 3, site.y + 2, secondZ,
                3, 2, 3);
        int wallChunkX = boundaryX >> 4;
        int droppedRowZ = firstZ >> 4;
        requireArranged("the two rooms must stand in different chunk rows (" + droppedRowZ + ", "
                + (secondZ >> 4) + "), each with its east wall in chunk column " + wallChunkX
                + " and its vent in the column before it",
                droppedRowZ != (secondZ >> 4) && ((dropped.maxZ + 1) >> 4) == droppedRowZ
                        && ((dropped.minZ - 1) >> 4) == droppedRowZ
                        && ((dropped.maxX + 1) >> 4) == wallChunkX && (dropped.ventX() >> 4) == wallChunkX - 1
                        && ((kept.maxX + 1) >> 4) == wallChunkX && (kept.ventX() >> 4) == wallChunkX - 1);

        Reply drop = Reply.of(arrange("stellurgytest vulpes chunk-drop " + DIM + " " + wallChunkX + " "
                + droppedRowZ).raw());
        requireArranged("the chunk under the first room's east wall must be dropped from memory: " + drop,
                drop.ok() && drop.bool("dropped"));
        requireArranged("and it must still be out of memory before the vent is placed",
                !chunkLoaded(wallChunkX, droppedRowZ));

        long mark = events.mark();
        kept.placeVent(c -> arrange(c).raw());
        dropped.placeVent(c -> arrange(c).raw());
        String reply = events.awaitMatching(mark, "zone_seal_checked",
                r -> answeredAt(r, kept) != null && answeredAt(r, dropped) != null,
                "answered at both vents", "both rooms' seal checks must be answered", CHECK_BUDGET_TICKS);
        Events.assertInstrumentRan(reply, "zone_seal_check_events", "what the two rooms' seal checks decided");
        String keptRecord = answeredAt(reply, kept);
        requireArranged("the room whose wall chunk stayed in memory must seal — else the rooms are not"
                        + " closed as built, and the other room's verdict says nothing: " + keptRecord,
                "true".equals(Events.text(keptRecord, "sealed")));

        assertFalse("the seal check must not load the chunk it asked about: chunk " + wallChunkX + ","
                + droppedRowZ + " is in memory after the check", chunkLoaded(wallChunkX, droppedRowZ));
        String droppedRecord = answeredAt(reply, dropped);
        assertEquals("a wall in a chunk the server does not hold is open hull: the room it closes is not"
                        + " sealed and keeps no zone: " + droppedRecord,
                "sealed:false size:0", decision(droppedRecord));
    }

    /** The first ANSWERED seal check at this room's vent in a {@code zone_seal_checked} reply, or null. */
    private static String answeredAt(String reply, SealedRoom room) {
        List<String> answered = Events.recordsWhereAll(reply, "pos", room.ventPos(), "dim",
                String.valueOf(room.dim), "answered", "true");
        return answered.isEmpty() ? null : answered.get(0);
    }

    /** What one record decided, as one value a verdict can compare. */
    private static String decision(String record) {
        return "sealed:" + Events.text(record, "sealed") + " size:" + Events.text(record, "size");
    }

    private boolean chunkLoaded(int cx, int cz) throws Exception {
        Reply loaded = read("stellurgytest chunk loaded " + DIM + " " + cx + " " + cz);
        requireArranged("the chunk must be readable: " + loaded, loaded.ok());
        return loaded.bool("loaded");
    }
}
