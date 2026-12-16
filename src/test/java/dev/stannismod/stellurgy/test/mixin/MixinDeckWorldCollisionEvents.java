package dev.stannismod.stellurgy.test.mixin;

import net.minecraft.entity.Entity;
import net.minecraft.util.math.AxisAlignedBB;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dev.stannismod.stellurgy.integration.vs.DeckWorldCollision;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.util.OrientedBox;

import java.util.List;

/**
 * The carry's own decision points: what {@link DeckWorldCollision} decided each tick it ran for a
 * body a deck holds. A body the world squeezes against the craft is let go only inside
 * {@code afterCarry} — a push the craft's own blocks take entirely, or three passes that cannot
 * clear it — so a held body that stays held through a deep squeeze is discriminated at THESE
 * decisions, never from the hold's edges alone: the gate record says the question was asked, these
 * say which way it was answered.
 *
 * <p>Records only, changes nothing the game decides. Test source set: absent from a released jar.</p>
 */
@Mixin(value = DeckWorldCollision.class, remap = false)
public abstract class MixinDeckWorldCollisionEvents {

    private static final String INSTRUMENT = "deck_carry_events";

    /**
     * The outcome of every {@code afterCarry} call, with the tick's carry (how far the frame moved
     * under the body between the pose it was mapped out at and the pose now): {@code declined} —
     * nothing stopped the body and no block was entered, it stands where it was held;
     * {@code moved} — a push was resolved and the body ends somewhere else; {@code crushed} — the
     * craft's own blocks took the whole push and the body is let go. The three are the verdict's
     * own vocabulary; a squeeze that never releases shows here as a run of {@code declined} through
     * ticks whose carry was not zero.
     */
    @Inject(method = "afterCarry", at = @At("RETURN"), require = 1)
    private static void stellurgyTest$carryOutcome(Entity body, String craft, double[] from, double[][] stood,
                                                   double[] to, double[] motion, CallbackInfoReturnable<double[]> cir) {
        TestTrace.instrument(body, INSTRUMENT);
        double[] r = cir.getReturnValue();
        double px = to[0] - from[0], py = to[1] - from[1], pz = to[2] - from[2];
        String out = r == null ? "crushed" : (r == to ? "declined" : "moved");
        TestTrace.record(body, "after_carry", "\"e\":" + body.getEntityId()
                + ",\"who\":\"" + TestTrace.json(body.getName()) + "\""
                + ",\"path\":" + TestTrace.fmt(Math.sqrt(px * px + py * py + pz * pz))
                + ",\"out\":\"" + out + "\"");
    }

    /**
     * The crossing question, asked only on a tick no world block clipped (the clip branch takes
     * those instead): is there a block the body's box is inside at the tick's end that its box as
     * it stood in the world was not inside — one the tick itself brought in, which the push then
     * answers for. Its silence on a tick {@code after_carry} recorded means the clip branch took
     * the tick; its {@code found} answer on a squeeze tick is the difference between a push the
     * deck must answer and a body the world is already inside of, which no tick ever brings in.
     */
    @Inject(method = "enteredByTheTurn", at = @At("RETURN"), require = 1)
    private static void stellurgyTest$carryEntered(List<OrientedBox> world, double[] from, AxisAlignedBB start,
                                                   double[][] stood, AxisAlignedBB end,
                                                   CallbackInfoReturnable<OrientedBox> cir) {
        TestTrace.instrumentHere(INSTRUMENT);
        TestTrace.recordHere("carry_entered", "\"found\":\"" + (cir.getReturnValue() != null ? "yes" : "no") + "\"");
    }

    /**
     * One push pass: how far the pass tried to move the body ({@code p}) and how far the craft's
     * own blocks let it ({@code m}). A pass that moves nothing under a nonzero push is the craft
     * taking the whole squeeze — the crush verdict's own ground — and a pass that moves the body
     * clear is the escape a squeeze must deny.
     */
    @Inject(method = "collide", at = @At("RETURN"), require = 1)
    private static void stellurgyTest$carryPass(List<AxisAlignedBB> own, AxisAlignedBB box, double[] push,
                                                CallbackInfoReturnable<double[]> cir) {
        TestTrace.instrumentHere(INSTRUMENT);
        double[] m = cir.getReturnValue();
        TestTrace.recordHere("carry_pass", "\"px\":" + TestTrace.fmt(push[0]) + ",\"py\":" + TestTrace.fmt(push[1])
                + ",\"pz\":" + TestTrace.fmt(push[2]) + ",\"mx\":" + TestTrace.fmt(m[0]) + ",\"my\":"
                + TestTrace.fmt(m[1]) + ",\"mz\":" + TestTrace.fmt(m[2]));
    }
}
