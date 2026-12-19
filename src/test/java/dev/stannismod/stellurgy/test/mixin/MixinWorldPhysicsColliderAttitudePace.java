package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.AttitudePaceWindow;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.valkyrienskies.mod.common.collision.ContactSolve;
import org.valkyrienskies.mod.common.collision.WorldPhysicsCollider;
import org.valkyrienskies.mod.common.ships.ship_world.PhysicsObject;

import java.util.List;

/**
 * Feeds {@link AttitudePaceWindow} from the collision phase of the watched ship's physics step: every
 * contact the world collider handles for that ship (its depth and axis), and the island size its
 * solve completed with. The contacts land between the window's pre-step and step records of the same
 * step, so a reader can ask whether the attitude moved on a step whose contacts changed.
 *
 * <p>What it is silent about: contacts between two ships, found by the pair's collider with no ship
 * of its own to report, and ships no window is watching. Physics thread (the collision search may run
 * on the physics pool, still within the ship's step); test source set.</p>
 */
@Mixin(value = WorldPhysicsCollider.class, remap = false)
public abstract class MixinWorldPhysicsColliderAttitudePace {

    @Shadow
    @Final
    private PhysicsObject parent;

    @Inject(method = "handleCollision", at = @At("HEAD"), remap = false)
    private void stellurgyTest$attitudePaceContact(Vector3d collisionPos, Vector3d axis, double depth,
                                                   ContactSolve.Key key, CallbackInfo ci) {
        if (parent == null || parent.getUuid() == null || parent.getWorld() == null) {
            return;
        }
        AttitudePaceWindow.contact(parent.getWorld(), parent.getUuid(), depth,
                axis.x(), axis.y(), axis.z());
    }

    @Inject(method = "settle", at = @At("HEAD"), remap = false, require = 1)
    private void stellurgyTest$attitudePaceSettled(ContactSolve.Body body, List<ContactSolve.Contact> terrain,
                                                   List<ContactSolve.Contact> island, CallbackInfo ci) {
        if (parent == null || parent.getUuid() == null || parent.getWorld() == null) {
            return;
        }
        AttitudePaceWindow.settled(parent.getWorld(), parent.getUuid(), island.size());
    }
}
