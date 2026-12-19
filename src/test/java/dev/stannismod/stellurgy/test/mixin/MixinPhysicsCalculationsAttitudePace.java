package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.AttitudePaceWindow;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.valkyrienskies.mod.common.physics.PhysicsCalculations;
import org.valkyrienskies.mod.common.ships.ship_world.PhysicsObject;

/**
 * Feeds {@link AttitudePaceWindow} at the boundaries of a physics step of the watched ship: the
 * wrenches handed the solver during the step's force phase, the velocity those forces left at the
 * end of that phase, and — after the integration — the step's attitude with the velocity the
 * collision phase left. A reader holding one step's records can therefore tell whether the attitude
 * moved because a wrench pushed it, because a velocity changed between the two records with no wrench
 * to change it, or not at all.
 *
 * <p>The up axis is computed here from the same quaternion the attitude oracle reads from the
 * transform, so the record and the oracle cannot disagree by a convention. The force hooks carry the
 * caller frames that name who applied each wrench. Physics thread only; test source set.</p>
 */
@Mixin(value = PhysicsCalculations.class, remap = false)
public abstract class MixinPhysicsCalculationsAttitudePace {

    @Shadow
    private Quaterniondc physRotation;

    @Shadow
    private Vector3d linearVelocity;

    @Shadow
    private Vector3d angularVelocity;

    @Shadow
    private boolean forceToUseGameTransform;

    @Inject(method = "rawPhysTickPreCol", at = @At("RETURN"), remap = false, require = 1)
    private void stellurgyTest$attitudePacePreCol(double physTickTimeDelta, CallbackInfo ci) {
        PhysicsObject ship = ((PhysicsCalculations) (Object) this).getParent();
        if (ship == null || ship.getUuid() == null || ship.getWorld() == null) {
            return;
        }
        AttitudePaceWindow.preCol(ship.getWorld(), ship.getUuid(),
                angularVelocity.x(), angularVelocity.y(), angularVelocity.z(),
                linearVelocity.x(), linearVelocity.y(), linearVelocity.z(),
                forceToUseGameTransform);
    }

    @Inject(method = "addForceAndTorque", at = @At("HEAD"), remap = false, require = 1)
    private void stellurgyTest$attitudePaceForce(Vector3dc addedForce, Vector3dc addedTorque,
                                                 CallbackInfo ci) {
        PhysicsObject ship = ((PhysicsCalculations) (Object) this).getParent();
        if (ship == null || ship.getUuid() == null || ship.getWorld() == null) {
            return;
        }
        AttitudePaceWindow.forceApplied(ship.getWorld(), ship.getUuid(),
                addedForce.x(), addedForce.y(), addedForce.z(),
                addedTorque.x(), addedTorque.y(), addedTorque.z(), caller());
    }

    @Inject(method = "addForceAtPoint(Lorg/joml/Vector3dc;Lorg/joml/Vector3dc;Lorg/joml/Vector3d;)V",
            at = @At("HEAD"), remap = false, require = 1)
    private void stellurgyTest$attitudePacePointForce(Vector3dc inBodyWO, Vector3dc forceToApply,
                                                      Vector3d crossVector, CallbackInfo ci) {
        PhysicsObject ship = ((PhysicsCalculations) (Object) this).getParent();
        if (ship == null || ship.getUuid() == null || ship.getWorld() == null) {
            return;
        }
        AttitudePaceWindow.pointForce(ship.getWorld(), ship.getUuid(),
                inBodyWO.x(), inBodyWO.y(), inBodyWO.z(),
                forceToApply.x(), forceToApply.y(), forceToApply.z(), caller());
    }

    @Inject(method = "rawPhysTickPostCol", at = @At("RETURN"), remap = false, require = 1)
    private void stellurgyTest$attitudePaceStep(CallbackInfo ci) {
        PhysicsObject ship = ((PhysicsCalculations) (Object) this).getParent();
        Quaterniondc q = physRotation;
        if (ship == null || ship.getUuid() == null || ship.getWorld() == null || q == null) {
            return;
        }
        // R * (0, 1, 0): the craft's up axis in world coordinates.
        AttitudePaceWindow.physicsStep(ship.getWorld(), ship.getUuid(),
                2.0 * (q.x() * q.y() - q.w() * q.z()),
                1.0 - 2.0 * (q.x() * q.x() + q.z() * q.z()),
                2.0 * (q.y() * q.z() + q.w() * q.x()),
                angularVelocity.x(), angularVelocity.y(), angularVelocity.z());
    }

    /** The innermost frames that are neither the solver's own adder nor this instrument. */
    private static String caller() {
        StringBuilder out = new StringBuilder();
        int taken = 0;
        for (StackTraceElement frame : new Throwable().getStackTrace()) {
            String cls = frame.getClassName();
            if (cls.equals(PhysicsCalculations.class.getName())
                    || cls.equals(MixinPhysicsCalculationsAttitudePace.class.getName())) {
                continue;
            }
            if (taken > 0) {
                out.append(';');
            }
            out.append(cls.substring(cls.lastIndexOf('.') + 1)).append('#').append(frame.getMethodName());
            if (++taken == 3) {
                break;
            }
        }
        return out.toString();
    }
}
