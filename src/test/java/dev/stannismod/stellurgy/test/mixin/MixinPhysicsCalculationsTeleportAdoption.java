package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.TestTrace;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.valkyrienskies.mod.common.physics.PhysicsCalculations;
import org.valkyrienskies.mod.common.ships.ShipData;
import org.valkyrienskies.mod.common.ships.ship_world.PhysicsObject;

/**
 * The PHYSICS THREAD's own adoption of a written pose — the twin of {@code ship_pose_adopted}
 * ({@link MixinPhysicsObjectEvents}, the game tick's side of the same handshake).
 *
 * <p>A rigid teleport has two adoptions, and they can disagree. The write sets a flag on the
 * physics object's calculations; the game tick consumes its copy in {@code PhysicsObject#onTick}'s
 * forced branch (that is the {@code ship_pose_adopted} record), and a physics step consumes its own
 * copy in {@code rawPhysTickPostCol}, taking {@code ShipData}'s transform as its new local pose via
 * {@code generatePhysicsTransform()}. A craft that reads back at the pose it was lifted FROM has
 * therefore failed in one of two places, and the position read alone cannot say which: the game tick
 * may have adopted a pose the physics thread never took, or the physics thread may have taken a pose
 * that was no longer the one written.</p>
 *
 * <ul>
 *   <li>{@code physics_teleport_adopted} — the physics thread consumed its forced-transform flag and
 *       is about to read {@code ShipData}'s transform as its pose. Payload: {@code vsShip} (the
 *       physics uuid), {@code dim}, and {@code gameY} — the {@code ShipData} posY AT THE READ, which
 *       is the pose the physics side actually adopts. This is the branch's only call site in the
 *       method, so the record fires exactly once per consumption.</li>
 * </ul>
 *
 * <p>The discrimination this record exists for: after a lift that the game tick adopted but the
 * craft did not take, {@code gameY} at the SENT altitude means the physics side did take the written
 * pose and something LATER moved the craft back; {@code gameY} at the OLD pose means the flag was
 * consumed against a {@code ShipData} that no longer (or not yet) held the write; and NO record
 * means the flag never reached a step at all — destroyed between the branch's read and its reset, or
 * physics never stepped the craft.</p>
 *
 * <p>The observation point runs on the world's physics thread; {@link TestTrace#recordHere} routes
 * by the thread's effective side, which on a dedicated server files the record in the server's log —
 * the same routing the collider settle records use.</p>
 *
 * <p>SILENT about: whether the game tick adopted (the twin record answers that); the flag's
 * DESTRUCTION, which produces no record and is read as the record's absence; and everything that
 * happens to the pose after this step — including the step's own write-back of its result. The
 * target is a vendored class the project compiles, with no vanilla names, so nothing here may be
 * SRG-remapped.</p>
 */
@Mixin(value = PhysicsCalculations.class, remap = false)
public abstract class MixinPhysicsCalculationsTeleportAdoption {

    private static final String INSTRUMENT = "physics_calculations_teleport_adoption";

    @Shadow
    public abstract PhysicsObject getParent();

    @Inject(method = "rawPhysTickPostCol", remap = false, require = 1, at = @At(value = "INVOKE",
            target = "Lorg/valkyrienskies/mod/common/physics/PhysicsCalculations;generatePhysicsTransform()V"))
    private void stellurgyTest$physicsTeleportAdopted(CallbackInfo ci) {
        TestTrace.instrumentHere(INSTRUMENT);
        ShipData ship = getParent().getShipData();
        TestTrace.recordHere("physics_teleport_adopted", "\"vsShip\":\"" + ship.getUuid()
                + "\",\"dim\":" + getParent().getWorld().provider.getDimension()
                + ",\"gameY\":" + TestTrace.fmt(ship.getShipTransform().getPosY()));
    }
}
