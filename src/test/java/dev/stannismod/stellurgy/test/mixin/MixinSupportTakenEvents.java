package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.PhysicsStepWindow;
import dev.stannismod.stellurgy.test.trace.SideTrace;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.world.World;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.valkyrienskies.mod.common.collision.WorldPhysicsCollider;
import org.valkyrienskies.mod.common.ships.ship_world.PhysicsObject;

/**
 * What the controller's rest question was actually asked with — the support count a ship's own
 * controller took this step, read at the take.
 *
 * <p>The resting branch of a flight computer decides "this craft is held up by what it stands
 * on, not by its engines" from ONE taken value: {@code takeSupportingContacts()} returns what
 * the last solve's contacts carried against gravity and resets the holder — count zero means
 * the branch cannot fire, whatever the craft is visibly standing on. A craft that
 * micro-oscillates at a surface can take zero on the steps where the solve pushed nothing
 * (resting exactly at the boundary) and non-zero on the steps where it resolved a penetration;
 * the take's standing half answers the held steps (INV-VSK-28), and this census records the
 * taken value per step so that whatever alternation remains is read rather than inferred from
 * the burn it would cause — crossed with {@code MixinPhysicsForceAppliedEvents} it also answers
 * the rest predicate by elimination: a force applied on a step whose take here shows a count
 * means the rest condition failed, not its support operand.</p>
 *
 * <ul>
 *   <li>{@code support_taken} — the RETURN of {@code WorldPhysicsCollider#takeSupportingContacts}.
 *       Payload: {@code vsShip}, {@code count} (the contacts that carried the ship from below),
 *       {@code svx}/{@code svy}/{@code svz} (the support's averaged velocity where it carried,
 *       blocks a second).</li>
 * </ul>
 *
 * <p><b>Records flow only while a physics-step window is open on this world</b>, for the same
 * reason as the force census: the instrument exists for experiments, and an always-on per-step
 * record is the flood shape. The instrument still declares itself on every call, so its
 * presence is checkable either way.</p>
 *
 * <p>SILENT about: the support accumulated between takes that no controller reads (the value is
 * taken-and-reset, so an untaken accumulation is never observed); the client's objects; and the
 * rest predicate's velocity operand, which no value here can name.</p>
 *
 * <p>The target is a vendored class the project compiles, with no vanilla names, so nothing here
 * may be SRG-remapped.</p>
 */
@Mixin(value = WorldPhysicsCollider.class, remap = false)
public abstract class MixinSupportTakenEvents {

    private static final String INSTRUMENT = "support_taken_events";

    @Shadow
    private PhysicsObject parent;

    @Inject(method = "takeSupportingContacts", at = @At("RETURN"), remap = false, require = 1)
    private void stellurgyTest$supportTaken(CallbackInfoReturnable<WorldPhysicsCollider.Support> cir) {
        World world = parent.getWorld();
        if (world == null || world.isRemote) {
            return;
        }
        TestTrace.instrument(world, INSTRUMENT);
        if (SideTrace.of(world).windows(PhysicsStepWindow.class).isEmpty()) {
            return;
        }
        WorldPhysicsCollider.Support support = cir.getReturnValue();
        Vector3d velocity = support.velocity();
        TestTrace.record(world, "support_taken", "\"vsShip\":\"" + parent.getShipData().getUuid()
                + "\",\"count\":" + support.count()
                + ",\"svx\":" + TestTrace.fmt(velocity.x)
                + ",\"svy\":" + TestTrace.fmt(velocity.y)
                + ",\"svz\":" + TestTrace.fmt(velocity.z));
    }
}
