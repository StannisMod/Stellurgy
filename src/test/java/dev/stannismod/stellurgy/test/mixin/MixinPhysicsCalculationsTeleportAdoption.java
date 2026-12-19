package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.TestTrace;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.valkyrienskies.api.TransformType;
import org.valkyrienskies.mod.common.physics.PhysicsCalculations;
import org.valkyrienskies.mod.common.ships.ShipData;
import org.valkyrienskies.mod.common.ships.ship_transform.ShipTransform;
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
 * <p>This class also carries the settle discriminator: a teleport whose physics thread adopted the
 * written pose can still settle somewhere else, and the two candidate mechanisms leave different
 * signatures in the solver's own state. The re-seed adopts the written transform's
 * {@code centerCoord} as the solver's centre, while the next step's {@code updatePhysCenterOfMass}
 * re-anchors to the inertia data's game-tick centre of mass — a re-parameterisation that is neutral
 * to where the blocks sit (the transform matrix is unchanged) and moves only the reported pos. A
 * real pose change — forces, collision correction — moves the solver's pose itself. The records
 * below carry both sides: the centres the adoption sat between, the re-anchor's shift, and the
 * solver's own pose at the first steps after the adoption.</p>
 *
 * <ul>
 *   <li>{@code physics_teleport_adopted} — the physics thread consumed its forced-transform flag and
 *       is about to read {@code ShipData}'s transform as its pose. Payload: {@code vsShip} (the
 *       physics uuid), {@code dim}, {@code gameX}/{@code gameY}/{@code gameZ} — the
 *       {@code ShipData} pose AT THE READ, which is the pose the physics side actually adopts;
 *       {@code writeCX}/{@code writeCY}/{@code writeCZ} — the written transform's
 *       {@code centerCoord}, what the re-seed adopts as the solver's centre;
 *       {@code gameCX}/{@code gameCY}/{@code gameCZ} — the inertia data's game-tick centre of
 *       mass, what the next step re-anchors to; and {@code stalePX}/{@code stalePY}/
 *       {@code stalePZ} — the solver's own pose before the re-seed. This is the branch's only call
 *       site in the method, so the record fires exactly once per consumption.</li>
 *   <li>{@code physics_com_reanchored} — the rotation call inside
 *       {@code updatePhysCenterOfMass}'s shift branch: the solver is about to move its pose anchor
 *       onto the game-tick centre of mass. Payload: {@code vsShip}, {@code dim},
 *       {@code difX}/{@code difY}/{@code difZ} (the centre difference in subspace),
 *       {@code shiftX}/{@code shiftY}/{@code shiftZ} (the same difference rotated to world by the
 *       transform the shift itself uses), and {@code physX}/{@code physY}/{@code physZ} (the pose
 *       before the shift). Fires only when the two centres disagree, which is a block change or a
 *       post-adoption re-seed, never a steady step.</li>
 *   <li>{@code physics_step_pose} — the RETURN of the first four {@code rawPhysTickPostCol} steps
 *       after an adoption: the solver's own pose ({@code physX}/{@code physY}/{@code physZ}) and
 *       centre ({@code comX}/{@code comY}/{@code comZ}) at each step's end, numbered
 *       {@code step} 0..3. Step 0 is the adoption step itself, whose end pose is the written one;
 *       the trail shows whether the pose moves afterwards, and by how much per step. The trail
 *       counter lives on the physics calculations object (a {@link Unique} field), so it never
 *       outlives the ship it describes.</li>
 * </ul>
 *
 * <p>The discrimination this record exists for: after a lift that the game tick adopted but the
 * craft did not take, {@code gameY} at the SENT altitude means the physics side did take the written
 * pose and something LATER moved the craft back; {@code gameY} at the OLD pose means the flag was
 * consumed against a {@code ShipData} that no longer (or not yet) held the write; and NO record
 * means the flag never reached a step at all — destroyed between the branch's read and its reset, or
 * physics never stepped the craft. For a craft that DID take the written pose and settled off it,
 * the discrimination is arithmetic: a settle equal to the re-anchor's {@code shift} names the
 * centre re-parameterisation; a settle visible in the step trail's {@code phys} pose with no
 * matching re-anchor names forces or collision correction.</p>
 *
 * <p>The observation points run on the world's physics thread; {@link TestTrace#recordHere} routes
 * by the thread's effective side, which on a dedicated server files the record in the server's log —
 * the same routing the collider settle records use.</p>
 *
 * <p>SILENT about: whether the game tick adopted (the twin record answers that); the flag's
 * DESTRUCTION, which produces no record and is read as the record's absence; everything that
 * happens to the pose after the fourth step of the trail — including the step's own write-back of
 * its result; and the client's physics calculations, which never step server physics. The
 * target is a vendored class the project compiles, with no vanilla names, so nothing here may be
 * SRG-remapped.</p>
 */
@Mixin(value = PhysicsCalculations.class, remap = false)
public abstract class MixinPhysicsCalculationsTeleportAdoption {

    private static final String INSTRUMENT = "physics_calculations_teleport_adoption";

    @Shadow
    public abstract PhysicsObject getParent();

    @Shadow
    private double physX;
    @Shadow
    private double physY;
    @Shadow
    private double physZ;
    @Shadow
    private Vector3dc physCenterOfMass;

    /** Whether a teleport adoption's step trail is still open on this calculations object. */
    @Unique
    private boolean stellurgyTest$adoptionTrailOpen;

    /** Which step of the open trail the next {@code rawPhysTickPostCol} RETURN records. */
    @Unique
    private int stellurgyTest$adoptionTrailStep;

    @Inject(method = "rawPhysTickPostCol", remap = false, require = 1, at = @At(value = "INVOKE",
            target = "Lorg/valkyrienskies/mod/common/physics/PhysicsCalculations;generatePhysicsTransform()V"))
    private void stellurgyTest$physicsTeleportAdopted(CallbackInfo ci) {
        TestTrace.instrumentHere(INSTRUMENT);
        ShipData ship = getParent().getShipData();
        ShipTransform written = ship.getShipTransform();
        Vector3dc writeCentre = written.getCenterCoord();
        Vector3dc gameCentre = getParent().getInertiaData().getGameTickCenterOfMass();
        TestTrace.recordHere("physics_teleport_adopted", "\"vsShip\":\"" + ship.getUuid()
                + "\",\"dim\":" + getParent().getWorld().provider.getDimension()
                + ",\"gameX\":" + TestTrace.fmt(written.getPosX())
                + ",\"gameY\":" + TestTrace.fmt(written.getPosY())
                + ",\"gameZ\":" + TestTrace.fmt(written.getPosZ())
                + ",\"writeCX\":" + TestTrace.fmt(writeCentre.x())
                + ",\"writeCY\":" + TestTrace.fmt(writeCentre.y())
                + ",\"writeCZ\":" + TestTrace.fmt(writeCentre.z())
                + ",\"gameCX\":" + TestTrace.fmt(gameCentre.x())
                + ",\"gameCY\":" + TestTrace.fmt(gameCentre.y())
                + ",\"gameCZ\":" + TestTrace.fmt(gameCentre.z())
                + ",\"stalePX\":" + TestTrace.fmt(physX)
                + ",\"stalePY\":" + TestTrace.fmt(physY)
                + ",\"stalePZ\":" + TestTrace.fmt(physZ));
        stellurgyTest$adoptionTrailOpen = true;
        stellurgyTest$adoptionTrailStep = 0;
    }

    @Inject(method = "rawPhysTickPostCol", remap = false, require = 1, at = @At("RETURN"))
    private void stellurgyTest$adoptionTrailStep(CallbackInfo ci) {
        if (!stellurgyTest$adoptionTrailOpen) {
            return;
        }
        TestTrace.instrumentHere(INSTRUMENT);
        TestTrace.recordHere("physics_step_pose", "\"vsShip\":\"" + getParent().getShipData().getUuid()
                + "\",\"dim\":" + getParent().getWorld().provider.getDimension()
                + ",\"step\":" + stellurgyTest$adoptionTrailStep
                + ",\"physX\":" + TestTrace.fmt(physX)
                + ",\"physY\":" + TestTrace.fmt(physY)
                + ",\"physZ\":" + TestTrace.fmt(physZ)
                + ",\"comX\":" + TestTrace.fmt(physCenterOfMass.x())
                + ",\"comY\":" + TestTrace.fmt(physCenterOfMass.y())
                + ",\"comZ\":" + TestTrace.fmt(physCenterOfMass.z()));
        stellurgyTest$adoptionTrailStep++;
        if (stellurgyTest$adoptionTrailStep > 3) {
            stellurgyTest$adoptionTrailOpen = false;
        }
    }

    @Inject(method = "updatePhysCenterOfMass", remap = false, require = 1, at = @At(value = "INVOKE",
            target = "Lorg/valkyrienskies/mod/common/ships/ship_transform/ShipTransform;transformDirection(Lorg/joml/Vector3d;Lorg/valkyrienskies/api/TransformType;)V"))
    private void stellurgyTest$comReanchored(CallbackInfo ci) {
        TestTrace.instrumentHere(INSTRUMENT);
        ShipData ship = getParent().getShipData();
        Vector3d diff = getParent().getInertiaData().getGameTickCenterOfMass()
                .sub(physCenterOfMass, new Vector3d());
        Vector3d shift = new Vector3d(diff);
        getParent().getShipTransformationManager().getCurrentPhysicsTransform()
                .transformDirection(shift, TransformType.SUBSPACE_TO_GLOBAL);
        TestTrace.recordHere("physics_com_reanchored", "\"vsShip\":\"" + ship.getUuid()
                + "\",\"dim\":" + getParent().getWorld().provider.getDimension()
                + ",\"difX\":" + TestTrace.fmt(diff.x())
                + ",\"difY\":" + TestTrace.fmt(diff.y())
                + ",\"difZ\":" + TestTrace.fmt(diff.z())
                + ",\"shiftX\":" + TestTrace.fmt(shift.x())
                + ",\"shiftY\":" + TestTrace.fmt(shift.y())
                + ",\"shiftZ\":" + TestTrace.fmt(shift.z())
                + ",\"physX\":" + TestTrace.fmt(physX)
                + ",\"physY\":" + TestTrace.fmt(physY)
                + ",\"physZ\":" + TestTrace.fmt(physZ));
    }
}
