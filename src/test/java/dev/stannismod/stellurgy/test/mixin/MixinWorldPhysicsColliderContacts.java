package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.ContactCostWindow;
import dev.stannismod.stellurgy.test.trace.PhysicsStepWindow;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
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
 * ship and the world the collider finds in a step — the ship was TOUCHED. Both feed the windows
 * watching that ship, so a window's zero contacts can be told from a collider that never ran.</p>
 *
 * <p>The cost hooks read the wall clock at the entry and the return of the collider's sequential phases —
 * the candidate scan, each collision task's processing, the resolve — and the size of the list the
 * resolve hands to the contact solve. Each announces itself under its own name, so a window's empty record
 * can be told from a hook that never ran.</p>
 *
 * <p>What it is silent about: contacts between two ships (another collider path), a ship no window
 * has bound yet, and the collision tasks' parallel neighbourhood search.</p>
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
        ContactCostWindow.begin(parent, System.nanoTime());
    }

    @Inject(method = "tickUpdatingTheCollisionCache", at = @At("RETURN"), remap = false, require = 1)
    private void stellurgyTest$candidateScanEnded(CallbackInfo ci) {
        TestTrace.instrument(parent.getWorld(), "server_ship_collider_candidate_scan");
        ContactCostWindow.cacheEnded(parent, System.nanoTime());
    }

    @Inject(method = "processCollisionTask", at = @At("HEAD"), remap = false, require = 1)
    private void stellurgyTest$taskProcessingBegan(CallbackInfo ci) {
        ContactCostWindow.begin(parent, System.nanoTime());
    }

    @Inject(method = "processCollisionTask", at = @At("RETURN"), remap = false, require = 1)
    private void stellurgyTest$taskProcessingEnded(CallbackInfo ci) {
        TestTrace.instrument(parent.getWorld(), "server_ship_collider_task_processing");
        ContactCostWindow.processEnded(parent, System.nanoTime());
    }

    @Inject(method = "handleCollision", at = @At("HEAD"), remap = false)
    private void stellurgyTest$contact(CallbackInfo ci) {
        PhysicsStepWindow.contact(parent.getWorld(), parent);
        ContactCostWindow.found(parent);
    }

    @Inject(method = "resolveContacts", at = @At("HEAD"), remap = false, require = 1)
    private void stellurgyTest$resolveBegan(CallbackInfo ci) {
        ContactCostWindow.begin(parent, System.nanoTime());
    }

    @ModifyArg(method = "resolveContacts", at = @At(value = "INVOKE",
            target = "Lorg/valkyrienskies/mod/common/collision/ContactSolve;solve(Ljava/util/List;Lorg/joml/Vector3d;"
                    + "Lorg/joml/Vector3d;DLorg/joml/Matrix3dc;DDDI)V"), index = 0, remap = false, require = 1)
    private List<?> stellurgyTest$solving(List<?> contacts) {
        TestTrace.instrument(parent.getWorld(), "server_ship_contact_solve");
        ContactCostWindow.solving(parent, contacts.size());
        return contacts;
    }

    @Inject(method = "resolveContacts", at = @At("RETURN"), remap = false, require = 1)
    private void stellurgyTest$resolveEnded(CallbackInfo ci) {
        TestTrace.instrument(parent.getWorld(), "server_ship_collider_resolve");
        ContactCostWindow.resolveEnded(parent, System.nanoTime());
    }
}
