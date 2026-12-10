package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.Disposal;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.PilotSeat;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.RocketFixture;
import dev.stannismod.stellurgy.test.ShipBirth;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import java.util.List;
import java.util.UUID;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertTrue;

/**
 * Valkyrien Skies is PRESENT — asserted once, here, rather than assumed 110 times everywhere else.
 *
 * <h2>What this replaces</h2>
 *
 * <p>Until 2026-08-21 every ship-touching test opened with
 * {@code Assume.assumeTrue("needs Valkyrien Skies on the classpath (run with -PwithVS)", …)} — 110
 * of them across 49 files, each backed by its own copy of a {@code serverHasVs()} probe call, 39
 * copies in all. All of it was inherited from a time when VS was an optional dependency. It has not
 * been one for a long while: VS is vendored into Stellurgy's own main source set and its classes ship
 * inside the mod, {@code -PwithVS} is not wired into {@code build.gradle} at all, and Stellurgy's
 * production mixin against {@code WorldServerShipManager} is {@code required} and applies on every
 * launch — so the condition those guards tested could never have been false.</p>
 *
 * <h2>Why the guards were worse than useless</h2>
 *
 * <p>{@code Assume} skips SILENTLY. Had VS ever genuinely gone missing, 110 tests would not have
 * gone red — they would have quietly vanished from the run and the gate would have stayed green
 * over a mod with no ship physics at all. A guard that can only ever hide a catastrophe is not a
 * guard. This test is the inverse: if VS ever stops being available, exactly one test fails and it
 * says why, while the other 110 fail on their own terms instead of disappearing.</p>
 */
public class VsVendorSmokeTest extends AbstractSharedServerTest {

    // The classpath assertion that used to open this class is GONE with the probe it read.
    // `stellurgytest vs available` answered a `Class.forName` for a class compiled into this jar, so it
    // reported a constant — and a test whose subject cannot vary is not a smoke test, it is a
    // second copy of the build configuration. What is below asks a question that CAN fail: whether
    // the registry answers, i.e. whether the integration is wired and not merely present.

    /**
     * A ship registry that answers at all — the integration is wired, not merely on the classpath.
     * Asked by one id nobody registered, which is a lookup in the overworld's registry and names no
     * craft: {@code found:false} is the registry answering; no answer, or an error, is not.
     */
    @Test
    public void theShipRegistryAnswersForALoadedWorld() throws Exception {
        String nobody = UUID.randomUUID().toString();
        List<String> lines = client().arrange("stellurgytest vs load-ship 0 " + nobody);
        String resp = String.join("\n", lines);
        Reply reply = Reply.of(resp);
        assertTrue("with VS present the ship registry must answer for the overworld (no ship by an id"
                + " nobody registered is a fine answer; no answer is not): " + resp,
                reply.ok() && reply.has("found") && !reply.bool("found"));
    }

    /**
     * Pins valkyrienskies INV-VSK-20 (MECH-VSK-04's relight): assembly takes a hull's blocks out of the world, and the world's
     * height map over the emptied column falls to what is left in it - the sky and the rain reach it again. The
     * column read is the builder's, which the hull stood in; what is left there is read block by block, and the
     * expected height computed from it, never taken from the world's own answer.
     */
    @RedWitness(verdict = "must fall to what is left", member = "WorldServerShipManager#spawnNewShips",
            at = "int changedChunkX = srcLocationPos.getX() >> 4;",
            replacedBy = "int changedChunkX = pasteLocationPos.getX() >> 4;",
            fails = "after assembly the world's height map over the emptied column must fall to what is left in it:"
                    + " height 160", on = "2026-10-29")
    @Pins("INV-VSK-20")
    @Test
    public void assemblingAHullLeavesTheWorldsHeightMapOverItsEmptiedColumn() throws Exception {
        int[] bp = RocketFixture.placeAt(site(), c -> arrange(c).raw(), "with-roofed-deck", 4, 12,
                "the hull whose column the world is asked about stands in this volume");
        long pressMark = log.mark();
        String asm = act("stellurgytest rocket assemble 0 " + bp[0] + " " + bp[1] + " " + bp[2]).raw();
        ShipBirth birth = ShipBirth.ofPress(log, pressMark, 0, bp, asm, BIRTH_LINK_TICKS,
                "the hull whose column the world is asked about");
        try {
            // The seat's column: the hull stood in it, roof and all, and the craft has not moved since it was
            // assembled, so where the seat is now in the world is where it was built.
            PilotSeat seat = PilotSeat.byId(c -> read(c).raw(), 0, birth.physicsId)
                    .requireFound("the seat names the column the hull stood in");
            int x = (int) Math.floor(seat.shipWorldX), z = (int) Math.floor(seat.shipWorldZ);
            int seatY = (int) Math.floor(seat.shipWorldY);
            int left = Integer.MIN_VALUE;
            for (int y = seatY - COLUMN_BELOW; y <= seatY + COLUMN_ABOVE; y++) {
                Reply cell = Reply.of(read("stellurgytest block at 0 " + x + " " + y + " " + z).raw());
                if (!cell.boolOr("isAir", true)) {
                    left = y;
                }
            }
            requireArranged("the assembly must have taken the seat out of the world's column, or the column is"
                    + " not the hull's (topmost block left at " + left + ", seat at " + seatY + ")", left < seatY);
            Reply after = Reply.of(read("stellurgytest block light-at 0 " + x + " " + seatY + " " + z).raw());
            int expected = left == Integer.MIN_VALUE ? seatY - COLUMN_BELOW : left + 1;
            assertTrue("after assembly the world's height map over the emptied column must fall to what is left in"
                            + " it: height " + after.integer("heightMap") + ", the topmost block left at " + left
                            + ", the seat at " + seatY + " under a roof nine up",
                    left == Integer.MIN_VALUE ? after.integer("heightMap") <= expected
                            : after.integer("heightMap") == expected);
        } finally {
            Disposal.ship(c -> arrange(c).raw(), log, 0, birth.physicsId);
        }
    }

    /**
     * A torch aboard still lights the deck after the craft is cut out and assembled again - the crossing every
     * jump between worlds performs. Before the cut its light is the craft's own, computed where it was placed;
     * after it, the torch is a block of the re-assembled hull and its light must be there too. Pins INV-VSK-24.
     */
    @RedWitness(verdict = "must still light the deck", member = "WorldServerShipManager#spawnNewShips",
            at = "world.checkLightFor(net.minecraft.world.EnumSkyBlock.BLOCK, emitter);", replacedBy = "",
            fails = "a torch aboard must still light the deck after the craft is cut and assembled again: block"
                    + " light 0 beside it, 13 before", on = "2026-10-29")
    @Pins("INV-VSK-24")
    @Test
    public void aTorchAboardStillLightsTheDeckAfterTheCraftIsCutAndAssembledAgain() throws Exception {
        int[] bp = RocketFixture.placeAt(site(), c -> arrange(c).raw(), "with-pilot-deck", 4, 12,
                "the craft whose torch is read stands in this volume");
        long pressMark = log.mark();
        String asm = act("stellurgytest rocket assemble 0 " + bp[0] + " " + bp[1] + " " + bp[2]).raw();
        ShipBirth birth = ShipBirth.ofPress(log, pressMark, 0, bp, asm, BIRTH_LINK_TICKS,
                "the craft whose torch is read");
        String crossed = null;
        try {
            PilotSeat seat = PilotSeat.byId(c -> read(c).raw(), 0, birth.physicsId)
                    .requireFound("the seat locates the deck the torch stands on");
            String placed = arrange("setblock " + (seat.seatX + TORCH_DX) + " " + seat.seatY + " "
                    + (seat.seatZ + TORCH_DZ) + " minecraft:torch").raw();
            int before = blockLightBesideTheTorch(seat);
            requireArranged("the torch must light the deck where it was placed aboard (" + placed + "): block light "
                    + before + " beside it", before >= TORCH_LIGHT_BESIDE);

            dev.stannismod.stellurgy.test.ShipInfo source = dev.stannismod.stellurgy.test.ShipInfo.byId(
                    c -> read(c).raw(), 0, birth.physicsId);
            String repack = act("stellurgytest vs ship-repack 0 id " + birth.physicsId + " " + (int) source.x + " "
                    + (int) source.y + " " + (int) source.z + " " + (site().x + REPACK_HOP) + " "
                    + dev.stannismod.stellurgy.test.FixtureSite.OPEN_AIR_Y + " " + site().z).raw();
            requireArranged("the craft must be cut and assembled again: " + repack, Reply.of(repack).ok());
            crossed = Reply.of("stellurgytest vs ship-repack", repack).text("shipUuid");
            PilotSeat after = PilotSeat.byId(c -> read(c).raw(), 0, crossed)
                    .requireFound("the re-assembled craft's seat locates its deck");
            Reply torch = Reply.of(read("stellurgytest block at 0 " + (after.seatX + TORCH_DX) + " " + after.seatY
                    + " " + (after.seatZ + TORCH_DZ)).raw());
            requireArranged("the torch must have come along, a block of the re-assembled hull: " + torch,
                    "minecraft:torch".equals(torch.textOr("block", "")));
            int lit = blockLightBesideTheTorch(after);
            assertTrue("a torch aboard must still light the deck after the craft is cut and assembled again: block"
                    + " light " + lit + " beside it, " + before + " before", lit >= TORCH_LIGHT_BESIDE);
        } finally {
            Disposal.ship(c -> arrange(c).raw(), log, 0, crossed != null ? crossed : birth.physicsId);
        }
    }

    /** The block light one cell along Z from the torch, in the craft's subspace. */
    private int blockLightBesideTheTorch(PilotSeat seat) throws Exception {
        return Reply.of(read("stellurgytest block light-at 0 " + (seat.seatX + TORCH_DX) + " " + seat.seatY + " "
                + (seat.seatZ + TORCH_DZ + 1)).raw()).integer("blockLight");
    }

    /** Where the torch stands from the seat, on the deck: clear of the seat and inside the 5x5 deck. */
    private static final int TORCH_DX = 1;
    private static final int TORCH_DZ = 1;

    /** A torch's light one block away: vanilla's torch emits 14 and light falls one level a block. */
    private static final int TORCH_LIGHT_BESIDE = 13;

    /** How far along X the craft is pasted from its plot's corner, in blocks: inside the plot, clear of the pad. */
    private static final int REPACK_HOP = 24;

    /** How far under the seat the column is read for what is left in it, in blocks: the site's floor. */
    private static final int COLUMN_BELOW = 4;

    /** How far over the seat the column is read, in blocks: past the roofed hull's roof, nine up. */
    private static final int COLUMN_ABOVE = 16;

    /** Server ticks for the press to name the ship it assembled: a deadline on the record, not a dose. */
    private static final int BIRTH_LINK_TICKS = 200;

    /** The server's log, read for the press's record of the ship it assembled and for its disposal. */
    private final Events log =
            new Events(c -> read(c).raw(), ticks -> GameTicks.advanceWorld(client(), 0, ticks), evictionReports());
}
