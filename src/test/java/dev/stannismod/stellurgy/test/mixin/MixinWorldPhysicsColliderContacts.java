package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.ContactCostWindow;
import dev.stannismod.stellurgy.test.trace.PhysicsStepWindow;
import dev.stannismod.stellurgy.test.trace.TestTrace;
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
 * Tells {@link PhysicsStepWindow} whether a craft was touched, and {@link ContactCostWindow} what the
 * collider spent on it: the physics mod's world collider is where a contact between a ship and the world
 * is decided, so it is read there.
 *
 * <p>{@code tickUpdatingTheCollisionCache} runs once per physics step for every ship with physics —
 * the collider was LISTENING for that ship; {@code handleCollision} runs once per contact between that
 * ship and the world the collider finds in a step — the ship was TOUCHED where the contact's point has reached
 * the terrain, and a gap it could still close counts only toward the cost. Both feed the windows
 * watching that ship, so a window's zero contacts can be told from a collider that never ran.</p>
 *
 * <p>The cost hooks read the wall clock at the entry and the return of the collider's phases — the step's
 * preparation, the search for the ship's terrain contacts (one task on the physics pool) — and, where the ship
 * keeps what its island's solve answered ({@code settle}), how many contacts that island held. The ship's whole
 * collision step runs from the first of these to the last: the physics loop prepares every ship's collider first,
 * this one among them, and has each keep what it solved last, after every search and every island's solve, so the
 * span between them holds the step's whole collision and solve. Each announces itself under its own name, so a
 * window's empty record can be told from a hook that never ran.</p>
 *
 * <p>What it is silent about: each contact between two ships (found by another collider, the pair's, with no
 * ship of its own to report to — counted only inside the island's size), and a ship no window has bound yet.</p>
 */
@Mixin(value = WorldPhysicsCollider.class, remap = false)
public abstract class MixinWorldPhysicsColliderContacts {

    @Shadow
    @Final
    private PhysicsObject parent;


    @Inject(method = "tickUpdatingTheCollisionCache", at = @At("HEAD"), remap = false)
    private void stellurgyTest$colliderListened(CallbackInfo ci) {
        TestTrace.instrument(parent.getWorld(), "server_ship_world_collider");
        PhysicsStepWindow.colliderTick(parent.getWorld(), parent);
        long now = System.nanoTime();
        ContactCostWindow.stepBegan(parent, now);
        ContactCostWindow.begin(parent, now);
    }

    @Inject(method = "tickUpdatingTheCollisionCache", at = @At("RETURN"), remap = false, require = 1)
    private void stellurgyTest$candidateScanEnded(CallbackInfo ci) {
        TestTrace.instrument(parent.getWorld(), "server_ship_collider_candidate_scan");
        ContactCostWindow.cacheEnded(parent, System.nanoTime());
        TestTrace.instrument(parent.getWorld(), "server_hull_grid_step");
        dev.stannismod.stellurgy.test.trace.HullGridWindow.stepped(parent);
    }

    @Inject(method = "findContacts", at = @At("HEAD"), remap = false, require = 1)
    private void stellurgyTest$taskProcessingBegan(CallbackInfo ci) {
        ContactCostWindow.begin(parent, System.nanoTime());
    }

    @Inject(method = "findContacts", at = @At("RETURN"), remap = false, require = 1)
    private void stellurgyTest$taskProcessingEnded(CallbackInfo ci) {
        TestTrace.instrument(parent.getWorld(), "server_ship_collider_task_processing");
        ContactCostWindow.processEnded(parent, System.nanoTime());
        TestTrace.instrument(parent.getWorld(), "server_hull_terrain_depth_step");
        dev.stannismod.stellurgy.test.trace.HullTerrainWindow.stepped(parent);
    }

    @Inject(method = "handleCollision", at = @At("HEAD"), remap = false)
    private void stellurgyTest$contact(Vector3d collisionPos, Vector3d axis, double depth, ContactSolve.Key key,
                                       CallbackInfo ci) {
        // A gap the hull could close within the step is a contact the solve answers, and costs what one costs;
        // the ship was touched only where the point has reached the terrain.
        if (depth >= 0.0D) {
            PhysicsStepWindow.contact(parent.getWorld(), parent);
        }
        ContactCostWindow.found(parent);
    }

    @Inject(method = "settle", at = @At("HEAD"), remap = false, require = 1)
    private void stellurgyTest$solved(ContactSolve.Body body, List<ContactSolve.Contact> terrain,
                                      List<ContactSolve.Contact> island, CallbackInfo ci) {
        TestTrace.instrument(parent.getWorld(), "server_ship_contact_solve");
        ContactCostWindow.solving(parent, island.size());
    }

    @Inject(method = "settle", at = @At("RETURN"), remap = false, require = 1)
    private void stellurgyTest$stepEnded(CallbackInfo ci) {
        TestTrace.instrument(parent.getWorld(), "server_ship_collider_settled");
        ContactCostWindow.stepEnded(parent, System.nanoTime());
    }
}
