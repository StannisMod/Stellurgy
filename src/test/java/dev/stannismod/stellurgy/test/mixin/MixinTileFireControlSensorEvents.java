package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.api.StellurgyConfiguration;
import dev.stannismod.stellurgy.api.sensor.TargetTrack;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.tile.sensor.TileFireControlSensor;
import dev.stannismod.stellurgy.weapon.TurretFireControl;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.WorldServer;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * A fire-control sensor's sweep, as an event: {@code sensor_swept}.
 *
 * <p>The RETURN of {@code sweep}, one record per sweep — every {@code fireControlSensorScanIntervalTicks}
 * ticks while the sensor is enabled — carrying the contact list the sweep just decided:
 * {@code contacts} (how many), {@code names} (each contact's entity name, comma-separated, {@code ?}
 * for one no longer in the world, {@code hull} for a ship), {@code tracks} (each contact as an object,
 * in the order the sweep ranked them: {@code entityId}, the entity's id or -1 for a hull or one no
 * longer in the world; {@code ship}, a hull's id or null; the {@code distance} and {@code quality} the
 * sweep decided for it; its velocity {@code vx/vy/vz} and position {@code x/y/z} as the track carries
 * them; and for a hull its extent {@code minX..maxZ} — a reader asking about ONE body addresses it by
 * id rather than by a name two bodies of one kind share), the sensor's world origin
 * {@code originX/Y/Z} as production's own frame seam places it ({@code origin:null} when it has none),
 * and about the best one {@code quality} and {@code locked}
 * (production's own {@code isLocked} against the configured lock floor), plus the sensor's
 * {@code mode} as it actually worked this sweep and whether it is {@code emitting}. Per sweep and not
 * per change, because a reader judging "never acquired over N sweeps" needs the sweeps it was not
 * acquired in. Server log. Read by {@code WeaponClientGroupTest#aPlayerCarryingTheCodeNeverBecomesAContactAndOneWhoIsNotDoes},
 * {@code FireControlSensorTest} and {@code ASensorAboardAShipTest}.</p>
 *
 * <p>And the refusal that stands in front of every sweep, as its own event: {@code sensor_gate_refused},
 * documented at its seam below.</p>
 *
 * <p>The instrument is declared at the HEAD of {@code update}, which runs every tick whether or not
 * the sensor is enabled, so "no sweep was recorded" can be told from "nobody was looking": a
 * disabled sensor still announces the instrument and writes no sweep.</p>
 */
@Mixin(TileFireControlSensor.class)
public abstract class MixinTileFireControlSensorEvents {

    private static final String INSTRUMENT = "sensor_sweep_events";

    @Shadow
    private List<TargetTrack> contacts;

    @Inject(method = "update", at = @At("HEAD"), require = 1)
    private void stellurgyTest$looking(CallbackInfo ci) {
        TileFireControlSensor self = (TileFireControlSensor) (Object) this;
        if (self.getWorld() != null && !self.getWorld().isRemote) {
            TestTrace.instrument(self.getWorld(), INSTRUMENT);
        }
    }

    /**
     * Whether this sensor's last pass through its switch gate was a refusal; false before its first.
     * On the tile, so two sensors cannot share it.
     */
    @Unique
    private boolean stellurgyTest$refusing = false;

    /**
     * {@code sensor_gate_refused}: the sensor's tick met its switch gate and was turned back — the
     * acquisition flag off — at the one assignment that gate makes (the contact list emptied), before
     * any sweep, payment or network registration. Carries the flag as production read it. EDGE-ONLY per sensor: written on the first refusing tick after a tick
     * that passed the gate (or after the sensor's first tick), and SILENT for every refusing tick after
     * that — a reader waits for the edge from a mark taken while the sensor was still running.
     */
    @Inject(method = "update", at = @At(value = "FIELD",
            target = "Ldev/stannismod/stellurgy/tile/sensor/TileFireControlSensor;contacts:Ljava/util/List;",
            opcode = Opcodes.PUTFIELD), require = 1)
    private void stellurgyTest$gateRefused(CallbackInfo ci) {
        TileFireControlSensor self = (TileFireControlSensor) (Object) this;
        if (self.getWorld() == null || self.getWorld().isRemote || stellurgyTest$refusing) {
            return;
        }
        stellurgyTest$refusing = true;
        StellurgyConfiguration config = StellurgyConfiguration.getCurrentConfig();
        TestTrace.record(self.getWorld(), "sensor_gate_refused", "\"pos\":\"" + self.getPos().getX() + ","
                + self.getPos().getY() + "," + self.getPos().getZ() + "\""
                + ",\"sensor\":" + config.enableFireControlSensor);
    }

    /** The gate passed: the next refusal is an edge again. At the call that follows the gate. */
    @Inject(method = "update", at = @At(value = "INVOKE",
            target = "Ldev/stannismod/stellurgy/tile/sensor/TileFireControlSensor;payForMode()Z"), require = 1)
    private void stellurgyTest$gatePassed(CallbackInfo ci) {
        stellurgyTest$refusing = false;
    }

    @Inject(method = "sweep", at = @At("RETURN"), require = 1)
    private void stellurgyTest$swept(CallbackInfo ci) {
        TileFireControlSensor self = (TileFireControlSensor) (Object) this;
        if (self.getWorld() == null || self.getWorld().isRemote) {
            return;
        }
        StringBuilder names = new StringBuilder();
        StringBuilder tracks = new StringBuilder();
        for (TargetTrack track : contacts) {
            if (names.length() > 0) {
                names.append(',');
                tracks.append(',');
            }
            Entity entity = self.getWorld() instanceof WorldServer && track.getEntity() != null
                    ? ((WorldServer) self.getWorld()).getEntityFromUuid(track.getEntity()) : null;
            names.append(track.isHull() ? "hull" : entity == null ? "?" : entity.getName());
            tracks.append("{\"entityId\":").append(entity == null ? -1 : entity.getEntityId())
                    .append(",\"ship\":").append(track.isHull() ? "\"" + track.getShip() + "\"" : "null")
                    .append(",\"distance\":").append(track.getDistance())
                    .append(",\"quality\":").append(track.getQuality())
                    .append(",\"vx\":").append(track.getVelocity().x)
                    .append(",\"vy\":").append(track.getVelocity().y)
                    .append(",\"vz\":").append(track.getVelocity().z)
                    .append(",\"x\":").append(track.getPosition().x)
                    .append(",\"y\":").append(track.getPosition().y)
                    .append(",\"z\":").append(track.getPosition().z);
            AxisAlignedBB extent = track.getExtent();
            if (extent != null) {
                tracks.append(",\"minX\":").append(extent.minX).append(",\"minY\":").append(extent.minY)
                        .append(",\"minZ\":").append(extent.minZ).append(",\"maxX\":").append(extent.maxX)
                        .append(",\"maxY\":").append(extent.maxY).append(",\"maxZ\":").append(extent.maxZ);
            }
            tracks.append('}');
        }
        TargetTrack best = self.getBestContact();
        double floor = StellurgyConfiguration.getCurrentConfig().fireControlSensorLockQualityToFire;
        Vec3d origin = TurretFireControl.worldPositionOf(self.getWorld(), self.getPos(),
                TurretFireControl.shipIdAt(self.getWorld(), self.getPos()));
        TestTrace.record(self.getWorld(), "sensor_swept", "\"pos\":\"" + self.getPos().getX() + ","
                + self.getPos().getY() + "," + self.getPos().getZ() + "\""
                + (origin == null ? ",\"origin\":null"
                        : ",\"originX\":" + origin.x + ",\"originY\":" + origin.y + ",\"originZ\":" + origin.z)
                + ",\"contacts\":" + contacts.size()
                + ",\"names\":\"" + names + "\""
                + ",\"tracks\":[" + tracks + "]"
                + ",\"quality\":" + (best == null ? 0.0D : best.getQuality())
                + ",\"locked\":" + (best != null && best.isLocked(floor))
                + ",\"mode\":\"" + self.effectiveMode().name() + "\""
                + ",\"emitting\":" + self.isEmitting());
    }
}
