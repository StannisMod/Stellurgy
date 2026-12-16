package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.PhysicsStepWindow;
import dev.stannismod.stellurgy.test.trace.SideTrace;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.world.World;
import org.joml.Vector3dc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.valkyrienskies.mod.common.physics.PhysicsCalculations;
import org.valkyrienskies.mod.common.ships.ship_world.PhysicsObject;

/**
 * The force a controller handed the solver, in the WORLD frame, per application — the one fact
 * every "the commanded craft did not move" question turns on, and until this instrument nothing
 * recorded it: the allocation's own verdict says what it DELIVERED, the window's quotients say
 * what the body DID, and neither says what force actually reached {@code addForceAndTorque}.
 *
 * <p>A commanded climb that burns and saturates without rising is three different defects by
 * where the chain breaks — the allocation declining, the subspace-to-global rotation turning
 * "up" somewhere else, or the contact solver pinning a properly pushed hull — and the world-frame
 * force vector with its caller's frames separates them: a large positive {@code fy} under a
 * motionless hull names the contact, a near-zero or downward {@code fy} names the allocation or
 * the frame, and the caller names whose force it was. The same record answers the idle side: a
 * force applied while a craft stands under an idle pilot is the resting branch failing to fire,
 * read directly instead of inferred from the tank.</p>
 *
 * <ul>
 *   <li>{@code ship_force_applied} — the HEAD of {@code PhysicsCalculations#addForceAndTorque}.
 *       Payload: {@code vsShip}, {@code fx}/{@code fy}/{@code fz} and {@code tx}/{@code ty}/
 *       {@code tz} (the arguments, world frame, the units the solver integrates), {@code vy}
 *       (the physics data's linear velocity, blocks a second, for the push-versus-motion pair),
 *       and {@code caller} (up to three {@code Class#method} frames of whoever applied the
 *       force, innermost first).</li>
 * </ul>
 *
 * <p><b>Records flow only while a physics-step window is open on this world.</b> The census
 * exists for experiments, whose windows are their dose; an always-on per-step record would add
 * one line to the ring for every step of every ship in every long wait, which is the flood shape
 * the bounded timeout payloads were fixed for on the same day this was written. A reader must
 * read absence accordingly: outside a window, no record means nothing, and the instrument still
 * declares itself on every call so its presence is checkable either way.</p>
 *
 * <p>SILENT about: forces applied while no window is open (the gate above); the solver's own
 * gravity and buoyancy terms, which never pass through this method; and the client's objects,
 * which never step server physics.</p>
 *
 * <p>The target is a vendored class the project compiles, with no vanilla names, so nothing here
 * may be SRG-remapped.</p>
 */
@Mixin(value = PhysicsCalculations.class, remap = false)
public abstract class MixinPhysicsForceAppliedEvents {

    private static final String INSTRUMENT = "physics_force_applied_events";

    /** How many caller frames a record carries — enough to name a tile, a bridge or a loader. */
    private static final int CALLER_FRAMES = 3;

    @Shadow
    public abstract PhysicsObject getParent();

    @Inject(method = "addForceAndTorque", at = @At("HEAD"), remap = false, require = 1)
    private void stellurgyTest$forceApplied(Vector3dc addedForce, Vector3dc addedTorque,
                                            CallbackInfo ci) {
        PhysicsObject parent = getParent();
        World world = parent.getWorld();
        if (world == null || world.isRemote) {
            return;
        }
        TestTrace.instrument(world, INSTRUMENT);
        if (SideTrace.of(world).windows(PhysicsStepWindow.class).isEmpty()) {
            return;
        }
        TestTrace.record(world, "ship_force_applied", "\"vsShip\":\"" + parent.getShipData().getUuid()
                + "\",\"fx\":" + TestTrace.fmt(addedForce.x())
                + ",\"fy\":" + TestTrace.fmt(addedForce.y())
                + ",\"fz\":" + TestTrace.fmt(addedForce.z())
                + ",\"tx\":" + TestTrace.fmt(addedTorque.x())
                + ",\"ty\":" + TestTrace.fmt(addedTorque.y())
                + ",\"tz\":" + TestTrace.fmt(addedTorque.z())
                + ",\"vy\":" + TestTrace.fmt(parent.getPhysicsData().getLinearVelocity().y())
                + ",\"caller\":\"" + caller() + "\"");
    }

    /** The innermost frames that are neither the solver's own adder nor this instrument. */
    private static String caller() {
        StringBuilder out = new StringBuilder();
        int taken = 0;
        for (StackTraceElement frame : new Throwable().getStackTrace()) {
            String cls = frame.getClassName();
            if (cls.equals(PhysicsCalculations.class.getName())
                    || cls.equals(MixinPhysicsForceAppliedEvents.class.getName())) {
                continue;
            }
            if (taken > 0) {
                out.append(';');
            }
            out.append(cls.substring(cls.lastIndexOf('.') + 1)).append('#').append(frame.getMethodName());
            if (++taken == CALLER_FRAMES) {
                break;
            }
        }
        return out.toString();
    }
}
