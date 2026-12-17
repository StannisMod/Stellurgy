package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.*;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.Regions;
import dev.stannismod.stellurgy.test.contract.Wait;
import org.junit.After;
import org.junit.Test;

import static org.junit.Assert.assertTrue;

/**
 * E2E: a craft that JUMPS carries the body its deck holds, and does not throw it.
 *
 * <p>A body resting on a ship belongs to the deck's own frame: the frame runs the body's update
 * in the deck's coordinates and re-seats it on its deck point through whatever pose the craft
 * holds now. A jump is the harshest pose change there is — a rigid relocation tens of thousands
 * of blocks wide, taken while the body stands on the deck — and the body must arrive with the
 * craft, standing where it stood. The player-visible failure is a passenger or a stowed cart torn
 * off at the jump: thrown, dropped in mid-air far from anything, or left standing at the old site.
 *
 * <p><b>The arrangement, and why each half of it is there.</b> An empty minecart is the subject:
 * only the server tick moves it, so nothing but the deck's carry can move it (the substrate's own
 * drag never reaches a resting deck body — measured, its association reads null for a held body —
 * so the deck's frame is the only author a displacement below could have). Its chunk is
 * force-loaded before the drop, because the world simulates a non-player body only when its chunk
 * is forced or its whole 32-block surround is loaded, and the build site holds only the 3x3 the
 * fixture loader provided. The ship is jumped far away HORIZONTALLY so a body left at the old site
 * is trivially distinguishable from one that came along, and the hull is spun after the jump,
 * because the re-seat must follow the LIVE pose: a deck turning under a standing body is where a
 * stale pose would fling it.
 *
 * <p><b>What makes this able to fail.</b> Five sensitivity controls are asserted before the verdict:
 * the deck really did take the body, the carry really did cross the jump, the ship really did
 * leave, the body really is at the new site, and the hull really is rotating. Without these this is
 * a body nothing tried to move, and it would pass against any code.
 */
public class VSJumpingShipDoesNotFlingBystandersTest extends AbstractSharedServerTest {

    /** The angular rate that says the hull IS rotating, in rad/s — a sensitivity control, and float
     *  noise is the only thing under it. */
    private static final double HULL_IS_ROTATING = 1e-3;


    /** A loaded overworld region of this class's own, well clear of every other server e2e. */
    private static final int SRC_X = 9400, SRC_Y = FixtureSite.OPEN_AIR_Y, SRC_Z = 9400;

    /** How far the ship jumps. Far enough that a body left at the old site and a body that came
     *  along are told apart by a single coarse position read. */
    private static final int JUMP_DX = 50_000;

    /** Yaw rate commanded on the hull, in rad/s. The deck under the body turns about 0.05 rad per
     *  tick, and the re-seat has to follow every one of them. */
    private static final String YAW_RAD_PER_S = "1.0";

    /** The measuring window, in server ticks: long enough for the commanded rotation to be applied
     *  several times. A body torn off its deck stays torn off, so the displacement is still there
     *  to read afterwards. */
    private static final int WINDOW_TICKS = 20;

    /** What the subject may move off its deck spot, in the ship's own frame: a held body is
     *  re-seated onto the same point every tick, so float noise is the only thing under the bar. */
    private static final double ALLOWED_HORIZONTAL_DRIFT = 1.0;

    /** How long the body may take to fall onto the deck and be taken by it. */
    private static final int HOLD_TICKS = 100;

    /** How long the carry may take to appear again after the jump: it is written every tick the
     *  deck's frame carries the body, so this is a few ticks of slack, not a wait. */
    private static final int CARRY_TICKS = 10;

    @Pins("ENT-8")
    @Regions(of = "ENT-8", value = {"held body"})
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.advance(client(), GameTicks.server(), WINDOW_TICKS);",
            why = "the subject's place in the ship's frame was read aboard (`localBefore`) and is read again"
                    + " after this stretch of the hull rotating; the verdict is the distance between the two in"
                    + " the ship's frame, and its message names both. The bar is an UPPER bound, so overshoot"
                    + " gives the hull longer to turn and can only turn a green red.")
    public void aBodyOnTheDeckOfAJumpingShipIsCarriedWithItAndNotThrown() throws Exception {

        // No player stands anywhere near this craft, and an unattended ship unloads: without this the
        // ship is REGISTERED and not LOADED, which has no transform to read and no physics to tick.

        int[] bp = placeFixture(FixtureSite.openAir(0, SRC_X, SRC_Z), "with-pilot-deck");
        long buildMark = events.mark();
        String asm = act("stellurgytest rocket assemble 0 " + bp[0] + " " + bp[1] + " " + bp[2]).raw();
        ShipBirth birth = ShipBirth.ofPress(events, buildMark, 0, bp, asm, USABLE_TICKS,
                "the craft that jumps away with the body aboard");
        builtShip = birth.physicsId;
        assertTrue("with VS an AFC-bearing build must route to a ship (no rocket): " + birth,
                birth.rocketsBorn.isEmpty());

        // THIS ship, by the name the assembler minted for it — then the physics id it maps to, once
        // its own announcement says it is usable.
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

        // The subject: an empty minecart, dropped over the hull so it falls onto the deck. Only the
        // server tick moves it — and the world only simulates a non-player body whose chunk is
        // forced or whose whole 32-block surround is loaded (World.updateEntityWithOptionalForce),
        // while the build site holds only the 3x3 the fixture loader provided. Forced first, or the
        // drop is a body that hangs motionless in the air forever (measured: ticksExisted stayed 0
        // after forty ticks) and never reaches the control below — the entity-spawn probe's own
        // contract says the same.
        int subjectChunkX = net.minecraft.util.math.MathHelper.floor(sx) >> 4;
        int subjectChunkZ = net.minecraft.util.math.MathHelper.floor(sz) >> 4;
        String forced = arrange("stellurgytest chunk forceload 0 " + subjectChunkX + " " + subjectChunkZ).raw();
        assertTrue("the subject's own chunk was not force-loaded, so the world would never simulate"
                + " it and it could never fall onto the deck: " + forced, Reply.of(forced).ok());
        // Marked before the drop: the deck takes the body on one of the ticks it spends falling,
        // and the await below must see the take itself, not a later carry of an already-held body.
        long holdMark = events.mark();
        String dropped = arrange("stellurgytest entity spawn 0 " + sx + " " + (sy + 6) + " " + sz
                + " minecraft:minecart").raw();
        int subjectId = extractInt(dropped, "entityId");
        assertTrue("the subject minecart was not spawned: " + dropped,
                subjectId != Integer.MIN_VALUE && Reply.of(dropped).bool("spawned"));

        // CONTROL 1 — the deck must actually take the body. A body the deck never held is carried
        // by nothing, and everything below would be a measurement of nothing.
        //
        // Linked on the tick that FORMS the hold: `deck_carry` is written every tick the deck's
        // frame carries a body, and is narrowed to this one by its entity id.
        events.awaitField(holdMark, "deck_carry", "e", subjectId,
                "the subject never came to rest on the ship's deck, so nothing could carry it"
                        + " through a jump", HOLD_TICKS);

        // The reference position is the body's place IN THE DECK'S OWN FRAME, read once it is
        // aboard: the verdict asks whether it still stands there after the jump and the rotation,
        // and a world-frame reading could not tell "carried with the ship" from "left behind".
        String aboard = read("stellurgytest vs player-ship-data 0 " + subjectId).raw();
        double localBeforeX = extractDouble(aboard, "localX");
        double localBeforeZ = extractDouble(aboard, "localZ");

        // The jump: the production rigid relocation, aimed sideways so a body left at the old site
        // and one that came along differ by the whole jump.
        long carryMark = events.mark();
        String tp = arrange("stellurgytest vs teleport-ship-by-id 0 " + shipId + " "
                + ((int) sx + JUMP_DX) + " " + (int) sy + " " + sz).raw();
        assertTrue("the jump failed: " + tp, Reply.of(tp).ok());

        // CONTROL 2 — the carry crossed the jump itself. The relocation is exactly where a hold
        // can be lost: the ship's blocks, the body's chunks and the body's own position all move
        // in one tick, and a hold re-seated through a stale pose would leave the body somewhere no
        // deck holds it.
        events.awaitField(carryMark, "deck_carry", "e", subjectId,
                "the deck stopped carrying the subject across the jump", CARRY_TICKS);

        // Rotate the hull through the ship's OWN controller, which also steps its physics. A
        // directly-written angular velocity is not usable here: the flight computer drives omega
        // back to zero on every unmanned tick, so a one-shot spin is gone before it can be measured
        // (observed: omega read 0.000 on all ten ticks of a re-applied 0.5 rad/s spin). A commanded
        // rotation is held by the same controller instead of fought by it.
        String rot = arrange("stellurgytest vs force-rot-by-id 0 " + shipId + " 0 " + YAW_RAD_PER_S + " 0").raw();
        assertTrue("the hull could not be commanded to rotate: " + rot,
                Reply.of(rot).bool("afcResolved"));

        GameTicks.advance(client(), GameTicks.server(), WINDOW_TICKS);

        // One reading at the end is enough for the verdict: a body torn off its deck does not come
        // back to it.
        String after = read("stellurgytest vs player-ship-data 0 " + subjectId).raw();
        ShipInfo lastShip = ShipInfo.byId(c -> read(c).raw(), 0, shipId);
        double localDrift = Math.hypot(extractDouble(after, "localX") - localBeforeX,
                extractDouble(after, "localZ") - localBeforeZ);
        double omega = lastShip.omega;
        double shipLeftBy = Math.abs(lastShip.x - sx);
        double bodyNowX = extractDouble(after, "playerX");
        String evidence = " shipLeftBy=" + shipLeftBy + " bodyNowX=" + bodyNowX + " omega="
                + omega + " localBefore=(" + localBeforeX + "," + localBeforeZ + ") after=" + after
                + " ship=" + lastShip.raw();

        // CONTROL 3 — the ship really did jump. A craft that stayed put carries nobody anywhere.
        assertTrue("sensitivity control — the ship did not jump at all:" + evidence,
                shipLeftBy > JUMP_DX / 2.0);

        // CONTROL 4 — the body really did come along. A hold dropped at the relocation reads here
        // as a body standing at the old site.
        assertTrue("sensitivity control — the body was left at the old site, so the jump dropped"
                + " it:" + evidence, Math.abs(bodyNowX - sx) > JUMP_DX / 2.0);

        // CONTROL 5 — the hull really is rotating. The re-seat must follow the live pose, and a
        // hull standing perfectly still never asks it to.
        assertTrue("sensitivity control — the hull is not rotating, so the re-seat was never asked"
                + " to follow a turning deck:" + evidence, omega > HULL_IS_ROTATING);

        // THE VERDICT: the jump is the craft's own rigid move, so a body the deck holds arrives
        // standing on the deck point it left on, in the deck's own frame.
        assertTrue("a ship that jumped must carry the body its deck held, not throw it: it moved "
                + localDrift + " blocks off its deck spot in the ship's frame over the jump and "
                + WINDOW_TICKS + " ticks of rotation (allowed " + ALLOWED_HORIZONTAL_DRIFT + ");"
                + evidence, localDrift <= ALLOWED_HORIZONTAL_DRIFT);
    }

    /** The physics id of the craft this scenario built; the jump is a rigid move that keeps it. */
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
     * <p>What stood here was a pair: a {@code clearArea} that ran a chunk warmup and an air fill
     * over {@code y-2 .. y+12}, and a {@code placeFixture} that laid the blocks. The fill DUG
     * rather than asked, and threw away its own answer — {@code placed}, the count of blocks that
     * were standing in the volume. The shared builder asks instead, and on an open-air site
     * anything found is an arrangement failure that names itself. The warmup went with it: the
     * fill force-loads every chunk in its own box, so the first link was already doing that job.</p>
     *
     * <p>HALO 4 and HEIGHT 12 are the old volume's own numbers, kept rather than re-derived:
     * they are what this scenario's green runs were taken over.</p>
     */
    private int[] placeFixture(FixtureSite site, String variant) throws Exception {
        return RocketFixture.placeAt(site, c -> arrange(c).raw(), variant, 4, 12,
                "the craft this scenario builds stands in this volume");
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
