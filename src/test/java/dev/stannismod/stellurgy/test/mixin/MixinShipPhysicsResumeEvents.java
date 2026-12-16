package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.world.World;
import org.joml.Vector3dc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.valkyrienskies.mod.common.ships.ShipData;
import org.valkyrienskies.mod.common.ships.physics_data.ShipPhysicsData;
import org.valkyrienskies.mod.common.ships.ship_transform.ShipTransform;
import org.valkyrienskies.mod.common.ships.ship_world.PhysicsObject;

/**
 * What a ship CARRIES on the tick its physics resumes — the residual state a park lift
 * inherits, read once, at the first tick the solver will step the body.
 *
 * <p>A parked craft does not integrate: the physics thread steps only bodies whose flag is on.
 * The moment the flag rises, whatever pose and velocity the ship's own state holds becomes the
 * initial conditions of everything that follows — a craft parked mid-fall resumes falling from
 * that velocity, and a craft whose adopted pose is already wrong starts from the wrong place.
 * Those two candidates are the whole "who moved a parked ship" question once the flag census
 * (see {@code MixinShipPhysicsFlagEvents}) has named the lifter, so this record carries both in
 * one line: the pose the game side holds, and the linear and angular velocity the physics data
 * holds, at the END of the first resumed tick.</p>
 *
 * <ul>
 *   <li>{@code ship_physics_resumed} — the RETURN of the first server {@code PhysicsObject#onTick}
 *       whose HEAD saw the flag enabled after a HEAD that saw it disabled. Payload:
 *       {@code vsShip}, {@code dim}, {@code posX}/{@code posY}/{@code posZ} (the ShipData pose),
 *       {@code velX}/{@code velY}/{@code velZ} and {@code omX}/{@code omY}/{@code omZ} (the
 *       physics data's linear velocity in blocks a second and angular velocity in radians a
 *       second, read as VSBridge reads them).</li>
 * </ul>
 *
 * <p>The previous tick's flag value is carried on the physics object itself (a {@link Unique}
 * field): the object that owns the flag owns the memory of it, so nothing here outlives the
 * ship it describes. A flip between two game ticks — a tile's write lands between this object's
 * ticks — is caught at the next HEAD, which is the first tick the solver can have stepped it
 * anyway.</p>
 *
 * <p>SILENT about: the flag's writes and their callers (the flag census owns that); a ship that
 * is enabled and disabled again entirely between two of its own game ticks (the census records
 * the flips; only the state at the next tick is lost); and the client's objects, which never
 * step server physics.</p>
 *
 * <p>The target is a vendored class the project compiles, with no vanilla names, so nothing here
 * may be SRG-remapped.</p>
 */
@Mixin(value = PhysicsObject.class, remap = false)
public abstract class MixinShipPhysicsResumeEvents {

    private static final String INSTRUMENT = "ship_physics_resume_events";

    @Shadow
    public abstract World getWorld();

    @Shadow
    public abstract ShipData getShipData();

    @Shadow
    public abstract ShipPhysicsData getPhysicsData();

    /** The flag as this object's previous server tick saw it; false before the first tick. */
    @Unique
    private boolean stellurgyTest$sawPhysicsEnabled;

    /** Whether THIS tick is the first with the flag on after one with it off. */
    @Unique
    private boolean stellurgyTest$firstEnabledTick;

    @Inject(method = "onTick", at = @At("HEAD"), remap = false, require = 1)
    private void stellurgyTest$resumeHead(CallbackInfo ci) {
        World world = getWorld();
        if (world == null || world.isRemote) {
            return;
        }
        TestTrace.instrument(world, INSTRUMENT);
        boolean now = getShipData().isPhysicsEnabled();
        stellurgyTest$firstEnabledTick = now && !stellurgyTest$sawPhysicsEnabled;
        stellurgyTest$sawPhysicsEnabled = now;
    }

    @Inject(method = "onTick", at = @At("RETURN"), remap = false, require = 1)
    private void stellurgyTest$resumeReturn(CallbackInfo ci) {
        if (!stellurgyTest$firstEnabledTick) {
            return;
        }
        stellurgyTest$firstEnabledTick = false;
        World world = getWorld();
        ShipData ship = getShipData();
        ShipTransform pose = ship.getShipTransform();
        Vector3dc v = getPhysicsData().getLinearVelocity();
        Vector3dc w = getPhysicsData().getAngularVelocity();
        TestTrace.record(world, "ship_physics_resumed", "\"vsShip\":\"" + ship.getUuid()
                + "\",\"dim\":" + world.provider.getDimension()
                + ",\"posX\":" + TestTrace.fmt(pose.getPosX())
                + ",\"posY\":" + TestTrace.fmt(pose.getPosY())
                + ",\"posZ\":" + TestTrace.fmt(pose.getPosZ())
                + ",\"velX\":" + TestTrace.fmt(v.x()) + ",\"velY\":" + TestTrace.fmt(v.y())
                + ",\"velZ\":" + TestTrace.fmt(v.z())
                + ",\"omX\":" + TestTrace.fmt(w.x()) + ",\"omY\":" + TestTrace.fmt(w.y())
                + ",\"omZ\":" + TestTrace.fmt(w.z()));
    }
}
