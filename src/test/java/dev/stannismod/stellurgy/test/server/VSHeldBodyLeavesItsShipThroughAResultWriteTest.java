package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.*;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.Wait;
import org.junit.After;
import org.junit.Test;

import static org.junit.Assert.assertTrue;

/**
 * E2E: a result write that takes a held body past its ship's stay region releases it, at the
 * write's position.
 *
 * <p>This is the mirror of {@link VSJumpingShipDoesNotFlingBystandersTest} and it is a different
 * seam, not a second arrangement of the same one. There the SHIP is relocated and the body must
 * come along; here the BODY is written away and the deck must let it go — cleanly, where the write
 * put it. The deck's frame owns a held body's position while it holds it, and every vanilla result
 * write — an NBT restore, a placer — goes through {@code Entity.setPosition}, which the frame's
 * write admission is armed on: the written position is mapped into the deck's frame, and a body
 * that lands outside the ship's stay region is RELEASED there. The player-visible failure is a
 * teleport that does not work on a body standing on a craft: the body snapping back onto the deck
 * it was written off, or released at the deck's point instead of the write's, or thrown on the way
 * out.
 *
 * <p><b>The arrangement.</b> A dropped stone item is the subject: only the server tick moves it,
 * so the write and the hold are the only two authors any position below could have. It is an ITEM
 * on purpose, on ground this scenario measured: {@code EntityMinecart.setPosition} overrides
 * {@code Entity.setPosition} without calling super, so a foreign write on a held minecart never
 * reaches the mixin the deck's write admission hangs on — the deck simply re-seats the minecart
 * at its deck point and the write is gone (a gap of its own, ledgered, not this scenario's to
 * paper over). An item inherits {@code Entity.setPosition} whole, and the write reaches the
 * admission the way every vanilla result write does. Its chunk is force-loaded before the drop,
 * because the world simulates a non-player body only when its chunk is forced or its whole
 * 32-block surround is loaded, and the build site holds only the 3x3 the fixture loader provided.
 * The destination is force-loaded too, for a reason this scenario measured: the deck answers a
 * result write in the body's OWN update, and a body standing in a chunk the world does not tick
 * never runs that update — the write goes unanswered while the end-of-tick re-image keeps
 * carrying the held body at its deck point, and the write is gone. The ticket also keeps the
 * released body genuinely ticked through the fall the verdict window measures. The write itself
 * is the verb's teleport shape, which reaches {@code Entity.setPosition} through
 * {@code setLocationAndAngles} — the one path every vanilla result write takes and the one the
 * deck's write admission is armed on. It targets a point far away HORIZONTALLY, past the stay
 * region's margin many times over, so a body the hold kept and one the write took are told apart
 * by one coarse position read.
 *
 * <p><b>What this scenario retired.</b> Its ancestor spun the hull the body left behind, because
 * the physics substrate used to keep a 20-tick association with the last ship a body touched and
 * offer that hull's rotation to the body across any distance. The deck family replaced that
 * substrate path for resting bodies — a hold is a clean cut, and nothing of the ship reaches a
 * body it released — so there is no path for a rotation to travel and the spin half would be a
 * decoration. The substrate fling fix that ancestor pinned is unguarded now; that is recorded in
 * the standing-redness task, not papered over here.
 *
 * <p><b>What makes this able to fail.</b> Three sensitivity controls are asserted before the verdict:
 * the deck really did take the body, the hold really did end at the write, and the body really is
 * at the write's destination. Without these this is a body nothing tried to move, and it would
 * pass against any code.
 */
public class VSHeldBodyLeavesItsShipThroughAResultWriteTest extends AbstractSharedServerTest {

    /** A loaded overworld region of this class's own, well clear of every other server e2e. */
    private static final int SRC_X = 10600, SRC_Y = FixtureSite.OPEN_AIR_Y, SRC_Z = 10600;

    /** How far the write targets. Far enough to pass the stay region's margin many times over, so
     *  a body the hold kept and one the write took are told apart by one coarse position read. */
    private static final int CARRY_DX = 4_500;

    /** Where the write puts the body down: high enough that the released body is still falling
     *  when the verdict reads it, so the read measures the fall and cannot mistake arrival for a
     *  landing. */
    private static final int DST_Y = 200;

    /** The measuring window, in server ticks: long enough for the released body's own fall to show
     *  any horizontal push a defective release gave it. A body thrown does not come back. */
    private static final int WINDOW_TICKS = 20;

    /** What the subject may wander horizontally in that window: it is falling straight down in
     *  still air with no input, so anything past a block is something moving it. */
    private static final double ALLOWED_HORIZONTAL_DRIFT = 1.0;

    /** How long the body may take to fall onto the deck and be taken by it. */
    private static final int HOLD_TICKS = 100;

    @Pins({"HOLD-3", "ENT-4"})
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.advance(client(), GameTicks.server(), WINDOW_TICKS);",
            why = "the subject's position was read where the write released it (`afterWrite`) and is read again"
                    + " after this stretch of the body falling; the verdict is the horizontal distance between"
                    + " the two, and its message names both. The bar is an UPPER bound, so overshoot gives a"
                    + " thrown body longer to travel and can only turn a green red.")
    public void aResultWriteThatLeavesTheShipReleasesTheBodyWhereItLands() throws Exception {

        // No player stands anywhere near this craft, and an unattended ship unloads: without this the
        // ship is REGISTERED and not LOADED, which has no transform to read and no physics to tick.

        int[] bp = placeFixture(FixtureSite.openAir(0, SRC_X, SRC_Z), "with-pilot-deck");
        long buildMark = events.mark();
        String asm = act("stellurgytest rocket assemble 0 " + bp[0] + " " + bp[1] + " " + bp[2]).raw();
        ShipBirth birth = ShipBirth.ofPress(events, buildMark, 0, bp, asm, USABLE_TICKS,
                "the craft whose held body is written off it");
        builtShip = birth.physicsId;
        assertTrue("with VS an AFC-bearing build must route to a ship (no rocket): " + birth,
                birth.rocketsBorn.isEmpty());

        // WHICH ship, from the assembler that named it, once its own announcement says it is usable.
        String shipId = ArrangementFailure.arranged(
                () -> birth.awaitUsable(c -> read(c).raw(), events, USABLE_TICKS));

        // READ, not a poll. What `managed:true` reports is that the substrate resolved a STATE for
        // this id — the probe answers `{"managed":false}` when it cannot — and that is true by the
        // time this line runs: the spawn is drained on the world's tick, and every probe command is
        // drained on the server thread behind the task queue's own monitor, so two consecutive
        // commands are separated by a complete pass.
        String info = read("stellurgytest vs ship-info 0 id " + shipId).raw();
        assertTrue("VS could not resolve a state for this ship at its own build site: " + info,
                ShipInfo.isLoaded(info));
        ShipInfo atBuildSite = ShipInfo.of(info);
        double sx = atBuildSite.x, sy = atBuildSite.y, sz = atBuildSite.z;

        // The destination is FORCE-LOADED, not merely warmed, and the difference is this scenario's
        // own measured trap: the deck answers a result write in the body's OWN update, and the
        // world simulates a non-player body only when its chunk is forced or its whole 32-block
        // surround is loaded — the same vanilla gate as the source site below. A body written into
        // an unticked chunk never runs that update; the write goes unanswered while the
        // end-of-tick re-image keeps carrying the held body at its deck point, and the write is
        // gone. The ticket also keeps the released body ticked through the fall the verdict
        // window measures.
        int dstX = SRC_X + CARRY_DX, dstZ = SRC_Z;
        assertTrue("the destination chunk was not force-loaded, so the world would never simulate"
                        + " the body there and the write would never be answered",
                Reply.of(arrange("stellurgytest chunk forceload 0 " + (dstX >> 4) + " " + (dstZ >> 4)).raw()).ok());

        // The subject: a stone item, dropped over the hull so it falls onto the deck. An ITEM, not
        // a minecart, on the measured ground that EntityMinecart.setPosition overrides
        // Entity.setPosition without calling super — a foreign write on a minecart never reaches
        // the deck's write admission, and this scenario exists to exercise that admission. Only
        // the server tick moves the item — and the world only simulates a non-player body whose
        // chunk is forced or whose whole 32-block surround is loaded
        // (World.updateEntityWithOptionalForce), while the build site holds only the 3x3 the
        // fixture loader provided. Forced first, or the drop is a body that hangs motionless in
        // the air forever (measured: ticksExisted stayed 0 after forty ticks) and never reaches
        // the control below — the entity-spawn probe's own contract says the same.
        int subjectChunkX = net.minecraft.util.math.MathHelper.floor(sx) >> 4;
        int subjectChunkZ = net.minecraft.util.math.MathHelper.floor(sz) >> 4;
        String forced = arrange("stellurgytest chunk forceload 0 " + subjectChunkX + " " + subjectChunkZ).raw();
        assertTrue("the subject's own chunk was not force-loaded, so the world would never simulate"
                + " it and it could never fall onto the deck: " + forced, Reply.of(forced).ok());
        // Marked before the drop: the deck takes the body on one of the ticks it spends falling,
        // and the await below must see the take itself, not a later carry of an already-held body.
        long holdMark = events.mark();
        String dropped = arrange("stellurgytest vs drop-item 0 " + sx + " " + (sy + 6) + " " + sz).raw();
        int subjectId = extractInt(dropped, "entityId");
        assertTrue("the subject item was not dropped: " + dropped,
                subjectId != Integer.MIN_VALUE);

        // CONTROL 1 — the deck must actually take the body. A body the deck never held cannot be
        // written off it, and everything below would be a measurement of nothing.
        events.awaitField(holdMark, "deck_carry", "e", subjectId,
                "the subject never came to rest on the ship's deck, so no hold can be written off"
                        + " it", HOLD_TICKS);

        // The write: the verb's teleport shape, which reaches Entity.setPosition through
        // setLocationAndAngles — the one path every vanilla result write takes (a teleport, a
        // command, a restore), and the one the deck's write admission is armed on.
        String moved = arrange("stellurgytest entity set-pos 0 " + subjectId + " " + dstX + " " + DST_Y
                + " " + dstZ).raw();
        assertTrue("the position write itself failed, so the hold was never asked anything: " + moved,
                Reply.of(moved).ok());

        // Read where the write left the body, once the deck's next tick has answered the write.
        String afterWrite = read("stellurgytest vs player-ship-data 0 " + subjectId).raw();
        double afterWriteX = extractDouble(afterWrite, "playerX");
        double afterWriteZ = extractDouble(afterWrite, "playerZ");

        // CONTROL 2 — the hold really did end. A body still held after a write that far past the
        // stay region is a write the deck answered by keeping, and everything below would measure
        // a carried body, not a released one.
        assertTrue("the deck did not release the subject at the write: it is still held (shipLoaded"
                        + " true, the write past the stay region kept it): " + afterWrite,
                !Reply.of(afterWrite).bool("shipLoaded"));

        // CONTROL 3 — the write really did take: the body stands in the destination's
        // neighbourhood, not back on the deck's point. A hold that answered the write by re-seating
        // the body where it stood reads here as a body at the craft.
        assertTrue("the write did not take the body to its destination: it stands at "
                        + afterWriteX + " instead of near " + dstX + " (" + afterWrite + ")",
                Math.abs(afterWriteX - dstX) < CARRY_DX / 2.0);

        GameTicks.advance(client(), GameTicks.server(), WINDOW_TICKS);

        // One reading at the end is enough for the verdict: a body thrown does not come back.
        String after = read("stellurgytest vs player-ship-data 0 " + subjectId).raw();
        double drift = Math.hypot(extractDouble(after, "playerX") - afterWriteX,
                extractDouble(after, "playerZ") - afterWriteZ);
        String evidence = " writeTargetX=" + dstX + " afterWriteX=" + afterWriteX
                + " afterWrite=" + afterWrite + " after=" + after;

        // THE VERDICT: the release hands the body to the world where the write put it, and the
        // world's own fall is straight down.
        assertTrue("a body written off its ship must be released where the write landed it, not"
                        + " thrown: it drifted " + drift + " blocks horizontally in " + WINDOW_TICKS
                        + " ticks of falling (allowed " + ALLOWED_HORIZONTAL_DRIFT + ");" + evidence,
                drift <= ALLOWED_HORIZONTAL_DRIFT);
    }

    /** The physics id of the craft this scenario built; nothing here re-registers it. */
    private String builtShip;

    @After
    public void disposeOfTheCraft() throws Exception {
        if (builtShip != null) {
            Disposal.ship(c -> arrange(c).raw(), events, 0, builtShip);
            builtShip = null;
        }
    }

    /** Server ticks for the craft to be named and become usable: one or two ticks away. */
    private static final int USABLE_TICKS = 200;

    /** This class's reader of the server's ordered event log. */
    private final Events events =
            new Events(c -> read(c).raw(), ticks -> GameTicks.advance(client(), GameTicks.server(), ticks), evictionReports());

    /**
     * WHERE this scenario's craft stands, and the first link that says the volume is empty.
     *
     * <p>What stood here was a pair — a {@code clearArea} that ran a chunk warmup and an air fill
     * over {@code y-2 .. y+12}, and a {@code placeFixture} that laid the blocks. The fill DUG
     * rather than asked and threw away its own answer. The shared builder asks, and on an open-air
     * site anything found is an arrangement failure that names itself; the warmup went with it,
     * because the fill force-loads every chunk in its own box.</p>
     */
    private int[] placeFixture(FixtureSite site, String variant) throws Exception {
        return RocketFixture.placeAt(site, c -> arrange(c).raw(), variant, 4, 12,
                "the craft whose held body is written off it");
    }

    private static int extractInt(String json, String key) {
        // absence is the answer, and WHICH answer is the CALLER's: this verb is handed a
        // FIELD name, so it cannot know what a missing one means — and the callers here
        // include waits, which read the shape that does not carry the field yet.
        return Reply.of(json).integerOr(key, Integer.MIN_VALUE);
    }

    private static double extractDouble(String json, String key) {
        // absence is the answer, and WHICH answer is the CALLER's: this verb is handed a
        // FIELD name, so it cannot know what a missing one means — and the callers here
        // include waits, which read the shape that does not carry the field yet.
        return Reply.of(json).numberOr(key, 0.0);
    }

    // The `extractString` reader that stood here is gone with the poll that needed it: nothing in
    // this class asks a probe reply whether `lastTouchedShip` has become non-null any more.
}
