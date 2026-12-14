package dev.stannismod.stellurgy.command.test;

import dev.stannismod.stellurgy.Stellurgy;
import dev.stannismod.stellurgy.api.atmosphere.Atmosphere;
import dev.stannismod.stellurgy.api.fuel.FuelRegistry;
import dev.stannismod.stellurgy.api.satellite.SatelliteBase;
import dev.stannismod.stellurgy.api.stations.ISpaceObject;
import dev.stannismod.stellurgy.atmosphere.AtmosphereHandler;
import dev.stannismod.stellurgy.dimension.DimensionManager;
import dev.stannismod.stellurgy.dimension.DimensionProperties;
import dev.stannismod.stellurgy.entity.EntityRocket;
import dev.stannismod.stellurgy.satellite.SatelliteSpyTelescope;
import dev.stannismod.stellurgy.satellite.SatelliteWeatherController;
import dev.stannismod.stellurgy.stations.SpaceObjectManager;
import dev.stannismod.stellurgy.stations.SpaceStationObject;
import net.minecraft.block.state.IBlockState;
import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommand;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fml.common.registry.ForgeRegistries;
import javax.annotation.Nonnull;
import javax.annotation.ParametersAreNonnullByDefault;
import java.util.*;

/**
 * Combat verbs of the stellurgytest probe command, split out of
 * TestProbeCommand as a packaging-only move: bodies and signatures are
 * unchanged, and the dispatcher reaches this family through its field
 * on TestProbeCommand.
 */
final class CombatVerbs {
    private final TestProbeCommand probe;

    CombatVerbs(TestProbeCommand probe) {
        this.probe = probe;
    }

    /**
     * {@code /stellurgytest shot ...} — fire and observe shots as the substrate holds them.
     * <ul>
     *   <li>{@code fire <dim> <x> <y> <z> <vx> <vy> <vz> <energy> [lifetime] [kind]} — admit one shot
     *       through production's own entry point and report the id it was given ({@code -1} = the
     *       launch was refused, which is a real answer and not an error);</li>
     *   <li>{@code list <dim>} — every shot in flight in that world;</li>
     *   <li>{@code read <dim> <id>} — one shot, or {@code present:false} once it has ended;</li>
     *   <li>{@code clear <dim>} — drop everything in flight there (scenario isolation);</li>
     *   <li>{@code crossing <dim> <x0> <y0> <z0> <x1> <y1> <z1>} — the control query: does production
     *       itself say this segment is blocked, and what does each voxel along it look like. Asks
     *       {@code StructureCrossing} rather than re-deriving an answer beside it.</li>
     * </ul>
     *
     * <p>There is deliberately no "step one shot" verb: shots advance through the world tick, so a
     * test drives them with {@code /stellurgytest shield tick <dim>}, which posts the real end-phase event.
     * A probe that stepped a shot privately would prove the integrator works when called by the
     * probe.</p>
     */
    void handleShot(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length == 0) {
            ProbeShared.send(sender, "{\"error\":\"usage: /stellurgytest shot fire|list|read|clear|crossing ...\"}");
            return;
        }
        String sub = args[0].toLowerCase(java.util.Locale.ROOT);
        int dim = args.length >= 2 ? ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE) : Integer.MIN_VALUE;
        net.minecraft.world.WorldServer world = server.getWorld(dim);
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
            return;
        }
        dev.stannismod.stellurgy.projectile.ShotRegistry registry =
                dev.stannismod.stellurgy.projectile.ShotRegistry.get(world);

        if ("fire".equals(sub) && args.length >= 9) {
            net.minecraft.util.math.Vec3d origin = new net.minecraft.util.math.Vec3d(
                    ProbeShared.parseDoubleOr(args[2], 0), ProbeShared.parseDoubleOr(args[3], 0), ProbeShared.parseDoubleOr(args[4], 0));
            net.minecraft.util.math.Vec3d velocity = new net.minecraft.util.math.Vec3d(
                    ProbeShared.parseDoubleOr(args[5], 0), ProbeShared.parseDoubleOr(args[6], 0), ProbeShared.parseDoubleOr(args[7], 0));
            int energy = ProbeShared.parseIntOr(args[8], 0);
            dev.stannismod.stellurgy.api.projectile.ShotSpec spec =
                    dev.stannismod.stellurgy.api.projectile.ShotSpec.kinetic(origin, velocity, energy);
            if (args.length >= 10) {
                spec = spec.withLifetime(ProbeShared.parseIntOr(args[9], 1200));
            }
            if (args.length >= 11) {
                spec = spec.withKind(dev.stannismod.stellurgy.api.damage.ImpactKind
                        .valueOf(args[10].toUpperCase(java.util.Locale.ROOT)));
            }
            // The BODY, optionally: radius then mass. A round's cross-section is what its energy is
            // spread over, so a test that wants to compare calibres has to be able to state one — the
            // default is the reference body every other verb fires.
            if (args.length >= 12) {
                spec = spec.withBody(ProbeShared.parseDoubleOr(args[11], 0.25D),
                        args.length >= 13 ? ProbeShared.parseDoubleOr(args[12], 1.0D) : 1.0D);
            }
            long id = dev.stannismod.stellurgy.projectile.ShotSubstrate.launch(world, spec);
            ProbeShared.send(sender, "{\"ok\":true,\"id\":" + id + ",\"count\":" + registry.count() + "}");
            return;
        }
        if ("list".equals(sub)) {
            StringBuilder sb = new StringBuilder("{\"ok\":true,\"count\":")
                    .append(registry.count()).append(",\"shots\":[");
            boolean first = true;
            for (dev.stannismod.stellurgy.projectile.Shot shot : registry.inFlight()) {
                if (!first) {
                    sb.append(',');
                }
                first = false;
                sb.append(shotJson(world, shot));
            }
            ProbeShared.send(sender, sb.append("]}").toString());
            return;
        }
        if ("read".equals(sub) && args.length >= 3) {
            dev.stannismod.stellurgy.projectile.Shot shot =
                    registry.get(Long.parseLong(args[2]));
            if (shot == null) {
                dev.stannismod.stellurgy.projectile.ShotRegistry.Ending ended =
                        registry.endingOf(Long.parseLong(args[2]));
                ProbeShared.send(sender, "{\"ok\":true,\"present\":false,\"ended\":\""
                        + (ended == null ? "" : ended.getReason().name()) + "\""
                        + (ended == null ? "" : ",\"endX\":" + ended.getPoint().x
                                                + ",\"endY\":" + ended.getPoint().y
                                                + ",\"endZ\":" + ended.getPoint().z)
                        + ",\"count\":" + registry.count() + "}");
                return;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"present\":true,\"shot\":" + shotJson(world, shot) + "}");
            return;
        }
        if ("clear".equals(sub)) {
            int before = registry.count();
            registry.clear();
            ProbeShared.send(sender, "{\"ok\":true,\"cleared\":" + before + "}");
            return;
        }
        if ("crossing".equals(sub) && args.length >= 8) {
            net.minecraft.util.math.Vec3d from = new net.minecraft.util.math.Vec3d(
                    ProbeShared.parseDoubleOr(args[2], 0), ProbeShared.parseDoubleOr(args[3], 0), ProbeShared.parseDoubleOr(args[4], 0));
            net.minecraft.util.math.Vec3d to = new net.minecraft.util.math.Vec3d(
                    ProbeShared.parseDoubleOr(args[5], 0), ProbeShared.parseDoubleOr(args[6], 0), ProbeShared.parseDoubleOr(args[7], 0));
            // Production's own answer, not a re-derivation: a probe that re-implemented "is there
            // structure here" would be a second opinion, and the whole question is whose is wrong.
            boolean blocked = dev.stannismod.stellurgy.projectile.StructureCrossing
                    .isBlocked(world, from, to);
            final StringBuilder voxels = new StringBuilder();
            final int[] listed = new int[1];
            final net.minecraft.world.WorldServer scanned = world;
            dev.stannismod.stellurgy.util.SweptVolume.traverse(from, to, 0.0D, 4096,
                    new dev.stannismod.stellurgy.util.SweptVolume.LayerVisitor() {
                        @Override
                        public boolean visit(dev.stannismod.stellurgy.util.SweptVolume.Layer layer) {
                            net.minecraft.util.math.BlockPos pos = layer.axis;
                            boolean loaded = scanned.isBlockLoaded(pos);
                            net.minecraft.block.state.IBlockState state = loaded
                                    ? scanned.getBlockState(pos) : null;
                            boolean structure = loaded && dev.stannismod.stellurgy.damage
                                    .StructureDamageEngine.isStructure(scanned, pos, state);
                            if (listed[0] < 32) {
                                if (listed[0] > 0) {
                                    voxels.append(',');
                                }
                                voxels.append("{\"x\":").append(pos.getX()).append(",\"y\":").append(pos.getY())
                                        .append(",\"z\":").append(pos.getZ())
                                        .append(",\"loaded\":").append(loaded)
                                        .append(",\"block\":\"")
                                        .append(state == null ? "" : state.getBlock().getRegistryName())
                                        .append("\",\"structure\":").append(structure).append('}');
                            }
                            listed[0]++;
                            return structure; // stop where production would have stopped
                        }
                    });
            ProbeShared.send(sender, "{\"ok\":true,\"blocked\":" + blocked + ",\"walked\":" + listed[0]
                    + ",\"voxels\":[" + voxels + "]}");
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown shot subcommand\",\"sub\":\"" + ProbeShared.escapeJson(sub) + "\"}");
    }


    /**
     * {@code /stellurgytest turret ...} — build a gun, point it, and read what it thinks it is.
     * <ul>
     *   <li>{@code read <dim> <x> <y> <z>} — the derived spec, the mount's bearing and drive state,
     *       heat, buffered energy and how many rounds this gun has fired;</li>
     *   <li>{@code target <dim> <x> <y> <z> <tx> <ty> <tz>} — give the gun ITSELF a target, the way a
     *       linker does. Deliberately not routed through a network: the no-network path is the one
     *       that has to work;</li>
     *   <li>{@code cleartarget <dim> <x> <y> <z>};</li>
     *   <li>{@code charge <dim> <x> <y> <z>} — fill the buffer, for a scenario that is about firing
     *       rather than about wiring;</li>
     *   <li>{@code drive <dim> <x> <y> <z> <state>} — set the traverse drive to one of the failure
     *       states, so a killed drive can be observed without breaking blocks.</li>
     * </ul>
     */
    void handleTurret(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length < 5) {
            ProbeShared.send(sender, "{\"error\":\"usage: /stellurgytest turret read|target|cleartarget|charge|drive <dim> <x> <y> <z> ...\"}");
            return;
        }
        String sub = args[0].toLowerCase(java.util.Locale.ROOT);
        int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
        net.minecraft.world.WorldServer world = server.getWorld(dim);
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
            return;
        }
        net.minecraft.util.math.BlockPos pos = new net.minecraft.util.math.BlockPos(
                ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0));
        net.minecraft.tileentity.TileEntity tile = world.getTileEntity(pos);
        if (!(tile instanceof dev.stannismod.stellurgy.tile.weapon.TileTurret)) {
            ProbeShared.send(sender, "{\"error\":\"no turret there\",\"x\":" + pos.getX() + ",\"y\":" + pos.getY()
                    + ",\"z\":" + pos.getZ() + "}");
            return;
        }
        dev.stannismod.stellurgy.tile.weapon.TileTurret turret =
                (dev.stannismod.stellurgy.tile.weapon.TileTurret) tile;

        if ("target".equals(sub) && args.length >= 8) {
            turret.setTarget(new net.minecraft.util.math.Vec3d(ProbeShared.parseDoubleOr(args[5], 0),
                    ProbeShared.parseDoubleOr(args[6], 0), ProbeShared.parseDoubleOr(args[7], 0)));
            ProbeShared.send(sender, "{\"ok\":true}");
            return;
        }
        if ("cleartarget".equals(sub)) {
            turret.setTarget(null);
            turret.setTargetEntity(null);
            ProbeShared.send(sender, "{\"ok\":true}");
            return;
        }
        if ("charge".equals(sub)) {
            turret.chargeFully();
            ProbeShared.send(sender, "{\"ok\":true,\"energy\":" + turret.getEnergyStored() + "}");
            return;
        }
        if ("drive".equals(sub) && args.length >= 6) {
            turret.setDriveState(dev.stannismod.stellurgy.api.weapon.TurretDriveState
                    .valueOf(args[5].toUpperCase(java.util.Locale.ROOT)));
            ProbeShared.send(sender, "{\"ok\":true,\"drive\":\"" + turret.getMechanism().getDriveState().name() + "\"}");
            return;
        }
        if ("target-player".equals(sub) && args.length >= 6) {
            net.minecraft.entity.player.EntityPlayerMP player =
                    server.getPlayerList().getPlayerByUsername(args[5]);
            if (player == null) {
                ProbeShared.send(sender, ProbeShared.jsonError("no such player"));
                return;
            }
            turret.setTargetEntity(player.getUniqueID());
            ProbeShared.send(sender, "{\"ok\":true}");
            return;
        }
        if ("code".equals(sub)) {
            turret.setAccessCode(args.length >= 6 ? args[5] : "");
            ProbeShared.send(sender, "{\"ok\":true,\"code\":\"" + ProbeShared.escapeJson(turret.getEffectiveAccessCode()) + "\"}");
            return;
        }
        if ("manual".equals(sub) && args.length >= 6) {
            turret.setManualControl(Boolean.parseBoolean(args[5]));
            ProbeShared.send(sender, "{\"ok\":true,\"manual\":" + turret.isManuallyControlled() + "}");
            return;
        }
        if ("bearing".equals(sub) && args.length >= 7) {
            turret.commandManualBearing(ProbeShared.parseDoubleOr(args[5], 0), ProbeShared.parseDoubleOr(args[6], 0));
            ProbeShared.send(sender, "{\"ok\":true}");
            return;
        }
        if ("fire".equals(sub)) {
            ProbeShared.send(sender, "{\"ok\":true,\"fired\":" + turret.fireOnce() + "}");
            return;
        }
        if ("read".equals(sub)) {
            dev.stannismod.stellurgy.api.weapon.GunSpec spec = turret.getSpec();
            dev.stannismod.stellurgy.weapon.TurretMechanism mount = turret.getMechanism();
            net.minecraft.util.math.Vec3d target = turret.getEffectiveTarget();
            ProbeShared.send(sender, "{\"ok\":true"
                    + ",\"operable\":" + spec.isOperable()
                    + ",\"parts\":" + spec.getPartCount()
                    + ",\"muzzleSpeed\":" + spec.getMuzzleSpeed()
                    + ",\"impactEnergy\":" + spec.getImpactEnergy()
                    + ",\"fireInterval\":" + spec.getFireIntervalTicks()
                    + ",\"energyPerShot\":" + spec.getEnergyPerShot()
                    + ",\"spread\":" + spec.getSpreadDegrees()
                    + ",\"traverseRate\":" + spec.getTraverseDegreesPerTick()
                    + ",\"heat\":" + turret.getHeat()
                    + ",\"heatCapacity\":" + spec.getHeatCapacity()
                    + ",\"energy\":" + turret.getEnergyStored()
                    // The beam half: lit is "burning right now", recharging is "dark because it
                    // is saving up", and the two are different answers a fire control needs to
                    // tell apart. beamPower is 0 for a gun that throws rounds.
                    + ",\"beamPower\":" + spec.getBeamPowerPerTick()
                    + ",\"beamLit\":" + turret.isBeamLit()
                    + ",\"beamRecharging\":" + turret.isBeamRecharging()
                    + ",\"yaw\":" + mount.getYaw()
                    + ",\"pitch\":" + mount.getPitch()
                    + ",\"saturated\":" + mount.isSaturated()
                    + ",\"onTarget\":" + mount.isOnTarget()
                    + ",\"drive\":\"" + mount.getDriveState().name() + "\""
                    + ",\"shots\":" + turret.getShotsFired()
                    + ",\"lastShot\":" + turret.getLastShotId()
                    + ",\"trackingEntity\":" + (turret.getTargetEntity() != null)
                    + ",\"acquired\":" + (turret.acquiredTrack() != null)
                    + (turret.acquiredTrack() == null ? ""
                    : ",\"acquiredQuality\":" + turret.acquiredTrack().getQuality()
                      + ",\"acquiredShip\":" + (turret.acquiredTrack().getShip() == null ? "null"
                                                : "\"" + ProbeShared.escapeJson(turret.acquiredTrack().getShip()) + "\"")
                      + ",\"acquiredX\":" + turret.acquiredTrack().getPosition().x
                      + ",\"acquiredY\":" + turret.acquiredTrack().getPosition().y
                      + ",\"acquiredZ\":" + turret.acquiredTrack().getPosition().z)
                    + ",\"code\":\"" + ProbeShared.escapeJson(turret.getEffectiveAccessCode()) + "\""
                    + ",\"manual\":" + turret.isManuallyControlled()
                    + ",\"inputs\":\"" + ProbeShared.escapeJson(spec.getDeclaredInputs().toString()) + "\""
                    + ",\"hasTarget\":" + (target != null)
                    + (target == null ? "" : ",\"targetX\":" + target.x + ",\"targetY\":" + target.y
                                             + ",\"targetZ\":" + target.z)
                    + "}");
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown turret subcommand\",\"sub\":\"" + ProbeShared.escapeJson(sub) + "\"}");
    }


    /**
     * {@code /stellurgytest weaponconsole ...} — drive the one thing the weapons network adds.
     * <ul>
     *   <li>{@code read <dim> <x> <y> <z>} — the network as this console sees it: status, how many
     *       guns it is commanding, the shared target, hold-fire;</li>
     *   <li>{@code target <dim> <x> <y> <z> <tx> <ty> <tz>} — point every gun on the network;</li>
     *   <li>{@code cleartarget <dim> <x> <y> <z>};</li>
     *   <li>{@code holdfire <dim> <x> <y> <z> <true|false>} — track without shooting.</li>
     * </ul>
     * Each command answers {@code applied:false} when the console is on no network — which is a real
     * answer (a console alone commands nothing), not an error.
     */
    void handleWeaponConsole(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length < 5) {
            ProbeShared.send(sender, "{\"error\":\"usage: /stellurgytest weaponconsole read|target|cleartarget|holdfire <dim> <x> <y> <z> ...\"}");
            return;
        }
        String sub = args[0].toLowerCase(java.util.Locale.ROOT);
        int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
        net.minecraft.world.WorldServer world = server.getWorld(dim);
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
            return;
        }
        net.minecraft.util.math.BlockPos pos = new net.minecraft.util.math.BlockPos(
                ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0));
        net.minecraft.tileentity.TileEntity tile = world.getTileEntity(pos);
        if (!(tile instanceof dev.stannismod.stellurgy.tile.weapon.TileWeaponConsole)) {
            ProbeShared.send(sender, "{\"error\":\"no weapon console there\",\"x\":" + pos.getX() + ",\"y\":"
                    + pos.getY() + ",\"z\":" + pos.getZ() + "}");
            return;
        }
        dev.stannismod.stellurgy.tile.weapon.TileWeaponConsole console =
                (dev.stannismod.stellurgy.tile.weapon.TileWeaponConsole) tile;

        if ("picture".equals(sub)) {
            ProbeShared.send(sender, ProbeShared.jsonMap(ProbeShared.pictureReading(console.network(),
                    dev.stannismod.stellurgy.sensor.TacticalPictures.clock(world))));
            return;
        }

        if ("target".equals(sub) && args.length >= 8) {
            boolean applied = console.assignTarget(new net.minecraft.util.math.Vec3d(
                    ProbeShared.parseDoubleOr(args[5], 0), ProbeShared.parseDoubleOr(args[6], 0), ProbeShared.parseDoubleOr(args[7], 0)));
            ProbeShared.send(sender, "{\"ok\":true,\"applied\":" + applied + "}");
            return;
        }
        if ("cleartarget".equals(sub)) {
            ProbeShared.send(sender, "{\"ok\":true,\"applied\":" + console.clearTarget() + "}");
            return;
        }
        if ("holdfire".equals(sub) && args.length >= 6) {
            boolean applied = console.setHoldFire(Boolean.parseBoolean(args[5]));
            ProbeShared.send(sender, "{\"ok\":true,\"applied\":" + applied + ",\"holdFire\":"
                    + console.isHoldFire() + "}");
            return;
        }
        if ("target-player".equals(sub) && args.length >= 6) {
            net.minecraft.entity.player.EntityPlayerMP player =
                    server.getPlayerList().getPlayerByUsername(args[5]);
            if (player == null) {
                ProbeShared.send(sender, ProbeShared.jsonError("no such player"));
                return;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"applied\":"
                    + console.assignTargetEntity(player.getUniqueID()) + "}");
            return;
        }
        if ("code".equals(sub)) {
            boolean applied = console.setAccessCode(args.length >= 6 ? args[5] : "");
            ProbeShared.send(sender, "{\"ok\":true,\"applied\":" + applied + ",\"code\":\""
                    + ProbeShared.escapeJson(console.getAccessCode()) + "\"}");
            return;
        }
        // ship <dim> <x> <y> <z> <vsShipId> — the network's order to follow a ship, as the pilot's
        // designation leaves it; the designation's own choice of ship is not what this arranges.
        if ("ship".equals(sub) && args.length >= 6) {
            ProbeShared.send(sender, "{\"ok\":true,\"applied\":" + console.assignTargetShip(args[5]) + "}");
            return;
        }
        // allegiance <dim> <x> <y> <z> <CODE_ON_WEAPONS|CODE_ON_CREW|NONE> — the rule the console's
        // button cycles through, set by name.
        if ("allegiance".equals(sub) && args.length >= 6) {
            dev.stannismod.stellurgy.weapon.HullAllegianceRule rule;
            try {
                rule = dev.stannismod.stellurgy.weapon.HullAllegianceRule.valueOf(
                        args[5].toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException unknown) {
                ProbeShared.send(sender, ProbeShared.jsonError("unknown allegiance rule"));
                return;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"applied\":" + console.setHullAllegiance(rule) + "}");
            return;
        }
        if ("read".equals(sub)) {
            net.minecraft.util.math.Vec3d target = console.getTarget();
            ProbeShared.send(sender, "{\"ok\":true"
                    + ",\"network\":" + (console.network() != null)
                    + ",\"status\":\"" + ProbeShared.escapeJson(console.getNetworkStatusToken()) + "\""
                    + ",\"guns\":" + console.getGunCount()
                    + ",\"onTarget\":" + console.getMountTelemetry()[0]
                    + ",\"saturated\":" + console.getMountTelemetry()[1]
                    + ",\"holdFire\":" + console.isHoldFire()
                    + ",\"code\":\"" + ProbeShared.escapeJson(console.getAccessCode()) + "\""
                    + ",\"sensorContact\":" + (console.getAcquiredTrack() != null)
                    + (console.getAcquiredTrack() == null ? ""
                    : ",\"sensorQuality\":" + console.getAcquiredTrack().getQuality())
                    + ",\"trackingEntity\":" + (console.getTargetEntity() != null)
                    + ",\"targetShip\":\"" + ProbeShared.escapeJson(String.valueOf(console.getTargetShip())) + "\""
                    + ",\"allegiance\":\"" + (console.getHullAllegiance() == null ? ""
                    : console.getHullAllegiance().name()) + "\""
                    + ",\"hasTarget\":" + (target != null)
                    + (target == null ? "" : ",\"targetX\":" + target.x + ",\"targetY\":" + target.y
                                             + ",\"targetZ\":" + target.z)
                    + "}");
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown weaponconsole subcommand\",\"sub\":\"" + ProbeShared.escapeJson(sub) + "\"}");
    }


    /**
     * {@code /stellurgytest sensor ...} — what the battery's eyes can see, and which way they are working.
     * <ul>
     *   <li>{@code read <dim> <x> <y> <z>} — the mode it is in, what it is actually managing (an
     *       unpowered illuminator falls back to listening), how many contacts it holds and how well
     *       it holds the best one;</li>
     *   <li>{@code mode <dim> <x> <y> <z> <passive|active>};</li>
     *   <li>{@code code <dim> <x> <y> <z> [code]} — the credential that keeps a friend out of the
     *       contact list entirely;</li>
     *   <li>{@code charge <dim> <x> <y> <z>} — fill the buffer, for scenarios that are not about
     *       wiring;</li>
     *   <li>{@code sees <dim> <x> <y> <z> <player>} — whether ONE named player is a contact, which
     *       is what a friend-or-foe test needs: a count cannot distinguish "this player was
     *       excluded" from "something else was found instead".</li>
     * </ul>
     * <p>{@code locked} is the field a test about the passive/active trade watches: a contact can be
     * present and not lockable, which is the whole of what illuminating buys.</p>
     */
    void handleFireControlSensor(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length < 5) {
            ProbeShared.send(sender, "{\"error\":\"usage: /stellurgytest sensor read|mode|code|charge <dim> <x> <y> <z> ...\"}");
            return;
        }
        String sub = args[0].toLowerCase(java.util.Locale.ROOT);
        int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
        net.minecraft.world.WorldServer world = server.getWorld(dim);
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
            return;
        }
        net.minecraft.util.math.BlockPos pos = new net.minecraft.util.math.BlockPos(
                ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0));
        net.minecraft.tileentity.TileEntity tile = world.getTileEntity(pos);
        if (!(tile instanceof dev.stannismod.stellurgy.tile.sensor.TileFireControlSensor)) {
            ProbeShared.send(sender, "{\"error\":\"no fire control sensor there\",\"x\":" + pos.getX() + ",\"y\":"
                    + pos.getY() + ",\"z\":" + pos.getZ() + "}");
            return;
        }
        dev.stannismod.stellurgy.tile.sensor.TileFireControlSensor sensor =
                (dev.stannismod.stellurgy.tile.sensor.TileFireControlSensor) tile;

        if ("picture".equals(sub)) {
            ProbeShared.send(sender, ProbeShared.jsonMap(ProbeShared.pictureReading(sensor.networkState(),
                    dev.stannismod.stellurgy.sensor.TacticalPictures.clock(world))));
            return;
        }

        if ("mode".equals(sub) && args.length >= 6) {
            dev.stannismod.stellurgy.api.sensor.SensorMode wanted;
            try {
                wanted = dev.stannismod.stellurgy.api.sensor.SensorMode
                        .valueOf(args[5].toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException e) {
                ProbeShared.send(sender, ProbeShared.jsonError("unknown mode: " + args[5]));
                return;
            }
            sensor.setMode(wanted);
            ProbeShared.send(sender, "{\"ok\":true,\"mode\":\"" + sensor.getMode().name() + "\"}");
            return;
        }
        if ("code".equals(sub)) {
            sensor.setAccessCode(args.length >= 6 ? args[5] : "");
            ProbeShared.send(sender, "{\"ok\":true,\"code\":\"" + ProbeShared.escapeJson(sensor.effectiveAccessCode()) + "\"}");
            return;
        }
        if ("charge".equals(sub)) {
            sensor.chargeFully();
            ProbeShared.send(sender, "{\"ok\":true,\"energy\":" + sensor.getEnergyStored() + "}");
            return;
        }
        if ("drain".equals(sub)) {
            net.minecraftforge.energy.IEnergyStorage storage = sensor.getCapability(
                    net.minecraftforge.energy.CapabilityEnergy.ENERGY, null);
            java.util.Objects.requireNonNull(storage, "sensor energy capability").extractEnergy(Integer.MAX_VALUE, false);
            ProbeShared.send(sender, "{\"ok\":true,\"energy\":" + sensor.getEnergyStored() + "}");
            return;
        }
        if ("sees".equals(sub) && args.length >= 6) {
            // Whether ONE named player is in the contact list. Asked by name rather than counted,
            // because "the list is empty" is a different claim: a cave full of mobs a hundred blocks
            // away would make it false without saying anything about the player this is asking about.
            net.minecraft.entity.player.EntityPlayerMP player =
                    server.getPlayerList().getPlayerByUsername(args[5]);
            if (player == null) {
                ProbeShared.send(sender, ProbeShared.jsonError("no such player"));
                return;
            }
            boolean seen = false;
            double quality = 0.0D;
            for (dev.stannismod.stellurgy.api.sensor.TargetTrack track : sensor.getContacts()) {
                if (player.getUniqueID().equals(track.getEntity())) {
                    seen = true;
                    quality = track.getQuality();
                    break;
                }
            }
            ProbeShared.send(sender, "{\"ok\":true,\"seen\":" + seen + ",\"quality\":" + quality
                    + ",\"contacts\":" + sensor.getContacts().size() + "}");
            return;
        }
        if ("read".equals(sub)) {
            dev.stannismod.stellurgy.api.sensor.TargetTrack best = sensor.getBestContact();
            double floor = dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig()
                    .fireControlSensorLockQualityToFire;
            ProbeShared.send(sender, "{\"ok\":true"
                    + ",\"enabled\":" + dev.stannismod.stellurgy.api.StellurgyConfiguration
                    .getCurrentConfig().enableFireControlSensor
                    + ",\"mode\":\"" + sensor.getMode().name() + "\""
                    + ",\"effectiveMode\":\"" + sensor.effectiveMode().name() + "\""
                    + ",\"emitting\":" + sensor.isEmitting()
                    + ",\"underpowered\":" + sensor.isUnderpowered()
                    + ",\"energy\":" + sensor.getEnergyStored()
                    + ",\"network\":" + (sensor.networkState() != null)
                    + ",\"code\":\"" + ProbeShared.escapeJson(sensor.effectiveAccessCode()) + "\""
                    + ",\"contacts\":" + sensor.getContacts().size()
                    + ",\"hasContact\":" + (best != null)
                    + (best == null ? "" : ",\"quality\":" + best.getQuality()
                                           + ",\"locked\":" + best.isLocked(floor)
                                           + ",\"distance\":" + best.getDistance()
                                           // A hull has no signature a sensor can read: absent as a value, not NaN.
                                           + ",\"radiance\":" + (Double.isNaN(best.getRadianceWattsPerSquareMetre()) ? "null"
                                                                 : String.valueOf(best.getRadianceWattsPerSquareMetre()))
                                           + ",\"contactShip\":" + (best.getShip() == null ? "null"
                                                                    : "\"" + ProbeShared.escapeJson(best.getShip()) + "\"")
                                           + ",\"contactX\":" + best.getPosition().x
                                           + ",\"contactY\":" + best.getPosition().y
                                           + ",\"contactZ\":" + best.getPosition().z
                                           + ",\"speed\":" + best.getVelocity().lengthVector())
                    + "}");
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown sensor subcommand\",\"sub\":\"" + ProbeShared.escapeJson(sub) + "\"}");
    }


    /**
     * {@code /stellurgytest transponder ...} — the hull transponder's one slot, as a player's hand would
     * work it.
     * <ul>
     *   <li>{@code read <dim> <x> <y> <z>} — whether a device is in the slot and the code it carries;</li>
     *   <li>{@code put <dim> <x> <y> <z> <code>} — a fresh code device carrying {@code code} into the
     *       slot, through the slot's own setter, after the slot's own admission;</li>
     *   <li>{@code take <dim> <x> <y> <z>} — the device out of the slot;</li>
     *   <li>{@code recode <dim> <x> <y> <z> <code>} — the device IN the slot given another code, through
     *       {@code CodeUtils#setCode}, the write the device's own screen makes: the same stack object, so
     *       a tile that had copied the old code would go on answering it.</li>
     * </ul>
     */
    void handleHullTransponder(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length < 5) {
            ProbeShared.send(sender, ProbeShared.jsonError("usage: /stellurgytest transponder read|put|take|recode <dim> <x> <y> <z> [code]"));
            return;
        }
        String sub = args[0].toLowerCase(java.util.Locale.ROOT);
        net.minecraft.world.WorldServer world = server.getWorld(ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
        if (world == null) {
            ProbeShared.send(sender, ProbeShared.jsonError("world not loaded"));
            return;
        }
        BlockPos pos = new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0));
        net.minecraft.tileentity.TileEntity tile = world.getTileEntity(pos);
        if (!(tile instanceof dev.stannismod.stellurgy.tile.weapon.TileHullTransponder)) {
            ProbeShared.send(sender, ProbeShared.jsonError("no hull transponder at " + pos));
            return;
        }
        dev.stannismod.stellurgy.tile.weapon.TileHullTransponder transponder =
                (dev.stannismod.stellurgy.tile.weapon.TileHullTransponder) tile;
        net.minecraft.item.ItemStack held = transponder.getStackInSlot(0);
        if ("put".equals(sub) && args.length >= 6) {
            net.minecraft.item.Item device = net.minecraft.item.Item.getByNameOrId("affs:code_device");
            if (device == null) {
                ProbeShared.send(sender, ProbeShared.jsonError("no affs:code_device"));
                return;
            }
            net.minecraft.item.ItemStack stack = new net.minecraft.item.ItemStack(device);
            dev.stannismod.stellurgy.affs.util.CodeUtils.setCode(stack, args[5]);
            if (!held.isEmpty() || !transponder.isItemValidForSlot(0, stack)) {
                ProbeShared.send(sender, ProbeShared.jsonError("the slot does not take this device (occupied: " + !held.isEmpty() + ")"));
                return;
            }
            transponder.setInventorySlotContents(0, stack);
        } else if ("take".equals(sub)) {
            transponder.removeStackFromSlot(0);
        } else if ("recode".equals(sub) && args.length >= 6) {
            if (held.isEmpty()) {
                ProbeShared.send(sender, ProbeShared.jsonError("no device in the slot to recode"));
                return;
            }
            dev.stannismod.stellurgy.affs.util.CodeUtils.setCode(held, args[5]);
        } else if (!"read".equals(sub)) {
            ProbeShared.send(sender, ProbeShared.jsonError("unknown transponder subcommand: " + sub));
            return;
        }
        net.minecraft.item.ItemStack now = transponder.getStackInSlot(0);
        ProbeShared.send(sender, "{\"ok\":true,\"hasDevice\":" + !now.isEmpty()
                + ",\"code\":\"" + ProbeShared.escapeJson(transponder.getCarriedCode()) + "\"}");
    }


    /**
     * One shot, in WORLD terms whatever frame it is being kept in — plus, when it is drilling a hull,
     * the hull's id and the shot's place in that hull's own frame. Both are reported because they
     * answer different questions: "where is the round" is a world question, and "did it stay put in
     * the plate while the ship manoeuvred" can only be asked in the plate's frame.
     */
    private static String shotJson(net.minecraft.world.World world,
                                   dev.stannismod.stellurgy.projectile.Shot shot) {
        net.minecraft.util.math.Vec3d pos =
                dev.stannismod.stellurgy.projectile.ShotFrame.worldPosition(world, shot);
        net.minecraft.util.math.Vec3d vel =
                dev.stannismod.stellurgy.projectile.ShotFrame.worldVelocity(world, shot);
        String hull = shot.getHullId();
        String inHull = hull == null ? ",\"hull\":null"
                : ",\"hull\":\"" + ProbeShared.escapeJson(hull) + "\""
                  + ",\"hullX\":" + shot.getPosition().x
                  + ",\"hullY\":" + shot.getPosition().y
                  + ",\"hullZ\":" + shot.getPosition().z;
        return "{\"id\":" + shot.getId()
                + ",\"x\":" + pos.x
                + ",\"y\":" + pos.y
                + ",\"z\":" + pos.z
                + ",\"vx\":" + vel.x
                + ",\"vy\":" + vel.y
                + ",\"vz\":" + vel.z
                + ",\"speed\":" + vel.lengthVector()
                + ",\"energy\":" + shot.getImpactEnergy()
                + ",\"age\":" + shot.getAge()
                + ",\"lifetime\":" + shot.getLifetimeTicks()
                + ",\"kind\":\"" + shot.getKind().name() + "\""
                // The environment the round was admitted with, so a reader bounds its fall by the
                // gravity the round actually carries rather than by a copy of the number.
                + ",\"gravity\":" + shot.getEnvironment().getGravityPerTickSquared()
                + inHull + "}";
    }

    // Vendored AFFS shield probes -----------------------------------------


    /**
     * {@code /stellurgytest shield ...} — drive and observe the vendored shield network.
     * <ul>
     *   <li>{@code tick <dim>} — run one network solve pass (the WorldTickEvent body) so tests can
     *       advance the max-flow deterministically without waiting on real server ticks;</li>
     *   <li>{@code read <dim> <x> <y> <z>} — report an emitter's ({@code field_generator}) live shield
     *       state (powered / stored / radius / requested / tier / throughput / maintenance), a
     *       generator's stored/available energy, or an accumulator's stored/available/free reserve;</li>
     *   <li>{@code zone <dim> <x> <y> <z>} — report which active emitter owns the surface point
     *       (x+0.5, y+0.5, z+0.5): the nearest-emitter Voronoi partition (D134-3 responsible area);</li>
     *   <li>{@code emitters <dim>} — list every loaded emitter with its subspace pos, world centre,
     *       shell velocity and frame state (the §4.3 ship-frame observability);</li>
     *   <li>{@code charge <dim> <x> <y> <z> <amount>} — TEST ONLY: set an emitter's coil energy directly
     *       (power a shield on an assembled ship without a generator/FE feed in the subspace hull).</li>
     * </ul>
     */
    void handleShield(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length >= 2 && "tick".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            // Post the REAL end-phase WorldTickEvent so the shield network solves through its actual
            // @EventBusSubscriber handler. This also guards registration: if that handler is not
            // subscribed (wrong modid), the event fires but nothing solves and the shield stays dark.
            net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(
                    new net.minecraftforge.fml.common.gameevent.TickEvent.WorldTickEvent(
                            net.minecraftforge.fml.relauncher.Side.SERVER,
                            net.minecraftforge.fml.common.gameevent.TickEvent.Phase.END,
                            world));
            ProbeShared.send(sender, "{\"ok\":true,\"dim\":" + dim + "}");
            return;
        }
        if (args.length >= 5 && "read".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("dim", dim);
            info.put("posX", x);
            info.put("posY", y);
            info.put("posZ", z);
            if (tile instanceof dev.stannismod.stellurgy.affs.te.TileEntityFieldGenerator) {
                dev.stannismod.stellurgy.affs.te.TileEntityFieldGenerator emitter =
                        (dev.stannismod.stellurgy.affs.te.TileEntityFieldGenerator) tile;
                info.put("kind", "emitter");
                info.put("powered", emitter.isFieldPowered());
                info.put("shieldStored", emitter.getEnergyStored());
                info.put("shieldMax", emitter.getMaxEnergyStored());
                // The field it PROJECTS beside the field it was DECLARED to hold, and the bill. A
                // damaged emitter separates the three: the first shrinks, the second does not, and the
                // third is charged against the second — so a test can read "damage never pays" off one
                // response instead of inferring it.
                info.put("radius", emitter.getRadius());
                info.put("declaredRadius", emitter.getDeclaredRadius());
                info.put("cycleCost", emitter.getShieldCycleCost());
                info.put("requested", emitter.getRequested());
                // P2 (D134-3/4): the emitter's tier, its tier-scaled recharge throughput (the per-zone
                // regen cap), the passive-maintenance draw this tick, and how much it actually received
                // this tick — so a test can assert the throughput cap and the tier scaling.
                info.put("tier", emitter.getTier());
                info.put("throughput", emitter.getRechargeThroughput());
                info.put("maintenance", emitter.getShieldDrainThisTick());
                info.put("receivedThisTick", emitter.getShieldReceivedThisTick());
                // P3 (§4.3 frame seam): the field's world centre (ship-transformed on a VS hull), whether
                // it is ship-framed, and whether the frame currently resolves — the observability a
                // ship-frame e2e reads to confirm the shell tracks the flying hull.
                net.minecraft.util.math.Vec3d wc = emitter.getWorldCenter();
                info.put("worldX", wc.x);
                info.put("worldY", wc.y);
                info.put("worldZ", wc.z);
                info.put("shipFramed", emitter.isShipFramed());
                info.put("frameReady", emitter.isFrameReady());
                info.put("priority", emitter.getPriority());
                // P4 (D134-5/6): the emitter's domain, the priority group that lists it (if any), and its
                // carried access credential — so a test can assert group push-down and code rotation.
                String domainId = dev.stannismod.stellurgy.affs.world.shield.ShieldDomains.forBlock(
                        world, new BlockPos(x, y, z));
                info.put("domainId", domainId == null ? "" : domainId);
                info.put("accessCode", emitter.getAccessCode());
                // peek, not configFor: reading an emitter must not create persistent domain state.
                dev.stannismod.stellurgy.affs.world.shield.ShieldDomainConfig domainConfig =
                        dev.stannismod.stellurgy.affs.world.shield.ShieldControl.peekConfig(world, new BlockPos(x, y, z));
                dev.stannismod.stellurgy.affs.world.shield.ShieldPriorityGroup owningGroup =
                        domainConfig == null ? null : domainConfig.findGroupOf(new BlockPos(x, y, z));
                info.put("group", owningGroup == null ? "" : owningGroup.getName());
            } else if (tile instanceof dev.stannismod.stellurgy.affs.te.TileEntityShieldGenerator) {
                dev.stannismod.stellurgy.affs.te.TileEntityShieldGenerator gen =
                        (dev.stannismod.stellurgy.affs.te.TileEntityShieldGenerator) tile;
                info.put("kind", "generator");
                info.put("shieldStored", gen.getShieldStored());
                info.put("feStored", gen.getFeStored());
                info.put("available", gen.getAvailable());
                // The conversion CAP in this generator's current condition — independent of how full
                // its FE buffer happens to be, which is what makes it readable as an ordering.
                info.put("conversionPerTick", gen.getConversionPerTick());
            } else if (tile instanceof dev.stannismod.stellurgy.affs.te.TileEntityShieldCable) {
                // P6: a cable's transport cap, so a test can compare the two limiters (transport vs the
                // emitter's recharge throughput) without pinning either magnitude.
                dev.stannismod.stellurgy.affs.te.TileEntityShieldCable cable =
                        (dev.stannismod.stellurgy.affs.te.TileEntityShieldCable) tile;
                info.put("kind", "cable");
                info.put("throughput", cable.getThroughputPerTick());
            } else if (tile instanceof dev.stannismod.stellurgy.affs.te.TileEntityShieldAccumulator) {
                dev.stannismod.stellurgy.affs.te.TileEntityShieldAccumulator acc =
                        (dev.stannismod.stellurgy.affs.te.TileEntityShieldAccumulator) tile;
                info.put("kind", "accumulator");
                info.put("shieldStored", acc.getShieldStored());
                info.put("shieldMax", acc.getMaxShieldStored());
                // Rated capacity above, what this bank can still hold in its current condition here.
                info.put("shieldMaxEffective", acc.getEffectiveMaxShieldStored());
                info.put("available", acc.getAvailable());
                info.put("free", acc.getFreeCapacity());
            } else {
                info.put("error", "not a shield tile");
                info.put("tileClass", tile == null ? "null" : tile.getClass().getName());
            }
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        if (args.length >= 5 && "explode".equalsIgnoreCase(args[0])) {
            // explode <dim> <x> <y> <z> [strength] — set off a REAL explosion, firing
            // ExplosionEvent.Detonate so the shield's ForceFieldExplosionHandler runs and protects
            // blocks inside a powered field. Lets a test assert the shield keeps blocks intact.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            double x = ProbeShared.parseDoubleOr(args[2], 0);
            double y = ProbeShared.parseDoubleOr(args[3], 0);
            double z = ProbeShared.parseDoubleOr(args[4], 0);
            float strength = args.length >= 6 ? (float) ProbeShared.parseDoubleOr(args[5], 4.0D) : 4.0F;
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            world.newExplosion(null, x, y, z, strength, false, true);
            ProbeShared.send(sender, "{\"ok\":true,\"dim\":" + dim + ",\"strength\":" + strength + "}");
            return;
        }
        if (args.length >= 5 && "zone".equalsIgnoreCase(args[0])) {
            // zone <dim> <x> <y> <z> — which active emitter owns the surface point at the block centre.
            // Exercises the D134-3 responsible-area partition (FieldZoneMath.nearestEmitter) end-to-end.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            java.util.List<dev.stannismod.stellurgy.affs.te.TileEntityFieldGenerator> emitters =
                    dev.stannismod.stellurgy.affs.world.FieldSurfaceMath.getActiveGenerators(world);
            net.minecraft.util.math.Vec3d point =
                    new net.minecraft.util.math.Vec3d(x + 0.5D, y + 0.5D, z + 0.5D);
            dev.stannismod.stellurgy.affs.world.FieldSource owner =
                    dev.stannismod.stellurgy.affs.world.FieldZoneMath.nearestEmitter(emitters, point);
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("dim", dim);
            info.put("posX", x);
            info.put("posY", y);
            info.put("posZ", z);
            info.put("activeEmitters", emitters.size());
            // Zone ownership answers WHICH emitter is responsible for a point; coverage answers whether
            // anything actually reaches it. They come apart exactly when an emitter shrinks — its zone
            // is still nearest, and the hull inside it is no longer under the shell — which is the
            // consequence a damaged emitter is supposed to have, so both are reported side by side.
            // Signed: negative is inside the field, positive is the gap outside it.
            double hullDistance = dev.stannismod.stellurgy.affs.world.FieldSurfaceMath
                    .compositeHullDistance(emitters, point);
            info.put("hullDistance", Double.isInfinite(hullDistance) ? Double.MAX_VALUE : hullDistance);
            boolean covered = false;
            for (dev.stannismod.stellurgy.affs.te.TileEntityFieldGenerator emitter : emitters) {
                if (emitter.protects(new BlockPos(x, y, z))) {
                    covered = true;
                    break;
                }
            }
            info.put("covered", covered);
            if (owner == null) {
                info.put("owned", false);
            } else {
                info.put("owned", true);
                info.put("ownerX", owner.getPos().getX());
                info.put("ownerY", owner.getPos().getY());
                info.put("ownerZ", owner.getPos().getZ());
            }
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        if (args.length >= 2 && "emitters".equalsIgnoreCase(args[0])) {
            // emitters <dim> — list every LOADED emitter in the dimension with its subspace block pos,
            // its world centre, and its frame state. On a VS ship the world centre is the hull-mapped
            // centre (far from the subspace pos), which is exactly what a ship-frame e2e verifies: the
            // shell tracks the flying ship. Reads the server's node registry, so it finds a ship's
            // emitter once the ship (and its chunk) is loaded, without the test knowing the subspace
            // coordinates. A dimension that is not loaded has no emitters loaded either.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            java.util.List<Map<String, Object>> emitters = new java.util.ArrayList<>();
            for (dev.stannismod.stellurgy.affs.te.TileEntityFieldGenerator e
                    : dev.stannismod.stellurgy.affs.te.TileEntityFieldGenerator.loadedIn(
                    net.minecraftforge.common.DimensionManager.getWorld(dim))) {
                if (e.isInvalid()) {
                    continue;
                }
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("posX", e.getPos().getX());
                m.put("posY", e.getPos().getY());
                m.put("posZ", e.getPos().getZ());
                net.minecraft.util.math.Vec3d wc = e.getWorldCenter();
                m.put("worldX", wc.x);
                m.put("worldY", wc.y);
                m.put("worldZ", wc.z);
                net.minecraft.util.math.Vec3d vel = e.getShellVelocity();
                m.put("velX", vel.x);
                m.put("velY", vel.y);
                m.put("velZ", vel.z);
                m.put("shipFramed", e.isShipFramed());
                m.put("frameReady", e.isFrameReady());
                m.put("powered", e.isFieldPowered());
                emitters.add(m);
            }
            StringBuilder sb = new StringBuilder("{\"dim\":").append(dim)
                    .append(",\"count\":").append(emitters.size()).append(",\"emitters\":[");
            for (int i = 0; i < emitters.size(); i++) {
                if (i > 0) {
                    sb.append(',');
                }
                sb.append(ProbeShared.jsonMap(emitters.get(i)));
            }
            sb.append("]}");
            ProbeShared.send(sender, sb.toString());
            return;
        }
        if (args.length >= 6 && "charge".equalsIgnoreCase(args[0])) {
            // charge <dim> <x> <y> <z> <amount> — TEST ONLY: set an emitter's coil energy directly, so a
            // ship-frame e2e can power a shield on an assembled ship without a generator/FE feed in the
            // subspace structure. The geometry, not the energy economy, is what that test exercises.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            int amount = ProbeShared.parseIntOr(args[5], 0);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (!(tile instanceof dev.stannismod.stellurgy.affs.te.TileEntityFieldGenerator)) {
                ProbeShared.send(sender, "{\"error\":\"not an emitter\",\"tileClass\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            dev.stannismod.stellurgy.affs.te.TileEntityFieldGenerator emitter =
                    (dev.stannismod.stellurgy.affs.te.TileEntityFieldGenerator) tile;
            emitter.setShieldEnergyForTest(amount);
            ProbeShared.send(sender, "{\"ok\":true,\"powered\":" + emitter.isFieldPowered()
                    + ",\"stored\":" + emitter.getEnergyStored() + "}");
            return;
        }
        if (args.length >= 5 && "priority".equalsIgnoreCase(args[0])) {
            // priority <dim> <x> <y> <z> [value] — read (no value) or set an emitter's redistribution
            // priority. Higher = fed first under a deficit (D134-5, "all power to the rear shields").
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (!(tile instanceof dev.stannismod.stellurgy.affs.te.TileEntityFieldGenerator)) {
                ProbeShared.send(sender, "{\"error\":\"not an emitter\",\"tileClass\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            dev.stannismod.stellurgy.affs.te.TileEntityFieldGenerator emitter =
                    (dev.stannismod.stellurgy.affs.te.TileEntityFieldGenerator) tile;
            if (args.length >= 6) {
                emitter.setPriority(ProbeShared.parseIntOr(args[5], 0));
            }
            ProbeShared.send(sender, "{\"ok\":true,\"priority\":" + emitter.getPriority() + "}");
            return;
        }
        if (args.length >= 5 && "console-info".equalsIgnoreCase(args[0])) {
            // console-info <dim> <x> <y> <z> — what a shield CONSOLE is currently displaying, as
            // opposed to what the network state says. The two can disagree, and that disagreement is
            // the bug class this verb exists to make visible. Read out of the console's
            // own writeToNBT, so it reports the same fields production persists rather than a
            // parallel accessor that could drift from them.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (!(tile instanceof dev.stannismod.stellurgy.affs.te.TileEntityShieldConsole)) {
                ProbeShared.send(sender, "{\"error\":\"not a TileEntityShieldConsole\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            net.minecraft.nbt.NBTTagCompound shown =
                    tile.writeToNBT(new net.minecraft.nbt.NBTTagCompound());
            ProbeShared.send(sender, "{\"ok\":true"
                    + ",\"networkConnected\":" + shown.getBoolean("networkConnected")
                    + ",\"networkStatus\":" + shown.getInteger("networkStatus")
                    + ",\"cableCount\":" + shown.getInteger("cableCount")
                    + ",\"sourceAvailable\":" + shown.getInteger("sourceAvailable")
                    + ",\"sinkRequested\":" + shown.getInteger("sinkRequested")
                    + ",\"deliveredFlow\":" + shown.getInteger("deliveredFlow")
                    + ",\"resistanceBias\":" + shown.getDouble("shieldEnergyResistanceBias") + "}");
            return;
        }
        if (args.length >= 6 && "console-bias".equalsIgnoreCase(args[0])) {
            // console-bias <dim> <x> <y> <z> <0..1> — drive the console's own
            // applyShieldEnergyResistanceBias, the method its GUI slider calls. The setting is
            // console-OWNED and console-persisted, which is the property a restart test pins.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            double bias;
            try {
                bias = Double.parseDouble(args[5]);
            } catch (NumberFormatException badNumber) {
                ProbeShared.send(sender, "{\"error\":\"bias must be a number\",\"got\":\"" + ProbeShared.escapeJson(args[5]) + "\"}");
                return;
            }
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (!(tile instanceof dev.stannismod.stellurgy.affs.te.TileEntityShieldConsole)) {
                ProbeShared.send(sender, "{\"error\":\"not a TileEntityShieldConsole\"}");
                return;
            }
            dev.stannismod.stellurgy.affs.te.TileEntityShieldConsole consoleTile =
                    (dev.stannismod.stellurgy.affs.te.TileEntityShieldConsole) tile;
            consoleTile.applyShieldEnergyResistanceBias(bias);
            ProbeShared.send(sender, "{\"ok\":true,\"resistanceBias\":"
                    + consoleTile.getShieldEnergyResistanceBias() + "}");
            return;
        }
        if (args.length >= 6 && "group".equalsIgnoreCase(args[0])) {
            // group <dim> <x> <y> <z> <op> [...] — drive the D134-5 priority-group control surface from
            // the console position <x,y,z> (any console/block in the domain gives the same answer, which
            // is the point of the domain-level SSOT). Ops:
            //   list                          — the domain's groups (name/priority/memberCount)
            //   create <name> <priority>      — create a named group
            //   delete <name>                 — delete it (member emitters keep their own setting)
            //   priority <name> <value>       — set the group's priority and push it into members
            //   assign <name> <ex> <ey> <ez>  — move an emitter into the group and apply
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            BlockPos at = new BlockPos(x, y, z);
            String op = args[5];
            if ("list".equalsIgnoreCase(op)) {
                dev.stannismod.stellurgy.affs.world.shield.ShieldDomainConfig config =
                        dev.stannismod.stellurgy.affs.world.shield.ShieldControl.configFor(world, at);
                if (config == null) {
                    ProbeShared.send(sender, "{\"error\":\"no domain config\"}");
                    return;
                }
                StringBuilder sb = new StringBuilder("{\"domainId\":\"").append(config.getDomainId())
                        .append("\",\"count\":").append(config.getGroupCount()).append(",\"groups\":[");
                boolean first = true;
                for (dev.stannismod.stellurgy.affs.world.shield.ShieldPriorityGroup g : config.getGroups()) {
                    if (!first) {
                        sb.append(',');
                    }
                    first = false;
                    sb.append("{\"name\":\"").append(g.getName()).append("\",\"priority\":")
                            .append(g.getPriority()).append(",\"memberCount\":").append(g.getMemberCount())
                            .append('}');
                }
                sb.append("]}");
                ProbeShared.send(sender, sb.toString());
                return;
            }
            if (args.length >= 8 && "create".equalsIgnoreCase(op)) {
                dev.stannismod.stellurgy.affs.world.shield.ShieldPriorityGroup g =
                        dev.stannismod.stellurgy.affs.world.shield.ShieldControl.createGroup(
                                world, at, args[6], ProbeShared.parseIntOr(args[7], 0));
                ProbeShared.send(sender, g == null ? "{\"ok\":false}"
                        : "{\"ok\":true,\"name\":\"" + g.getName() + "\",\"priority\":" + g.getPriority() + "}");
                return;
            }
            if (args.length >= 7 && "delete".equalsIgnoreCase(op)) {
                boolean ok = dev.stannismod.stellurgy.affs.world.shield.ShieldControl.deleteGroup(world, at, args[6]);
                ProbeShared.send(sender, "{\"ok\":" + ok + "}");
                return;
            }
            if (args.length >= 8 && "priority".equalsIgnoreCase(op)) {
                boolean ok = dev.stannismod.stellurgy.affs.world.shield.ShieldControl.setGroupPriority(
                        world, at, args[6], ProbeShared.parseIntOr(args[7], 0));
                ProbeShared.send(sender, "{\"ok\":" + ok + "}");
                return;
            }
            if (args.length >= 10 && "assign".equalsIgnoreCase(op)) {
                BlockPos emitterPos = new BlockPos(ProbeShared.parseIntOr(args[7], 0), ProbeShared.parseIntOr(args[8], 0),
                        ProbeShared.parseIntOr(args[9], 0));
                boolean ok = dev.stannismod.stellurgy.affs.world.shield.ShieldControl.assignEmitter(
                        world, at, args[6], emitterPos);
                ProbeShared.send(sender, "{\"ok\":" + ok + "}");
                return;
            }
            ProbeShared.send(sender, "{\"error\":\"unknown group op — try list | create <name> <priority> | delete <name> "
                    + "| priority <name> <value> | assign <name> <ex> <ey> <ez>\"}");
            return;
        }
        if (args.length >= 5 && "rotate-code".equalsIgnoreCase(args[0])) {
            // rotate-code <dim> <x> <y> <z> — regenerate the domain's access credential (D134-6 Layer 3)
            // and push it to every emitter in the domain. The leak response: the old carried code stops
            // working at once, while identity and grouping are untouched.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            String code = dev.stannismod.stellurgy.affs.world.shield.ShieldControl.rotateAccessCode(
                    world, new BlockPos(x, y, z));
            ProbeShared.send(sender, "{\"ok\":true,\"code\":\"" + code + "\"}");
            return;
        }
        if (args.length >= 11 && "strike".equalsIgnoreCase(args[0])) {
            // strike <dim> <ox> <oy> <oz> <dx> <dy> <dz> <maxDist> <impactEnergy> <kind> [bvx bvy bvz]
            // — fire a cooperative D134-2 tier-1 strike at the field along a ray and report what the
            // ShieldStrikeService absorbed: intercepted / fullyAbsorbed / spent shield energy / residual
            // impact energy that passed / the shell hit point. This is the honest server-tier
            // verification of the strike seam Stellurgy turrets will implement.
            // The optional trailing triple DECLARES A TRAVELLING BODY at that world velocity — a shot
            // that exists as a record rather than as an entity. A fully absorbed KINETIC strike carrying
            // one is mirrored off the shell instead of stopped, and the reply reports the new velocity.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            net.minecraft.util.math.Vec3d origin = new net.minecraft.util.math.Vec3d(
                    ProbeShared.parseDoubleOr(args[2], 0), ProbeShared.parseDoubleOr(args[3], 0), ProbeShared.parseDoubleOr(args[4], 0));
            net.minecraft.util.math.Vec3d dir = new net.minecraft.util.math.Vec3d(
                    ProbeShared.parseDoubleOr(args[5], 0), ProbeShared.parseDoubleOr(args[6], 0), ProbeShared.parseDoubleOr(args[7], 0));
            double maxDist = ProbeShared.parseDoubleOr(args[8], 0);
            int impactEnergy = ProbeShared.parseIntOr(args[9], 0);
            dev.stannismod.stellurgy.affs.world.shield.ShieldStrikeKind kind =
                    "KINETIC".equalsIgnoreCase(args[10])
                            ? dev.stannismod.stellurgy.affs.world.shield.ShieldStrikeKind.KINETIC
                            : dev.stannismod.stellurgy.affs.world.shield.ShieldStrikeKind.RADIANT;
            net.minecraft.util.math.Vec3d bodyVelocity = null;
            if (args.length >= 14) {
                bodyVelocity = new net.minecraft.util.math.Vec3d(
                        ProbeShared.parseDoubleOr(args[11], 0), ProbeShared.parseDoubleOr(args[12], 0), ProbeShared.parseDoubleOr(args[13], 0));
            }
            dev.stannismod.stellurgy.affs.world.shield.ShieldStrike strike =
                    new dev.stannismod.stellurgy.affs.world.shield.ShieldStrike(
                            origin, dir, maxDist, impactEnergy, kind, false, bodyVelocity);
            dev.stannismod.stellurgy.affs.world.shield.ShieldStrikeResult result =
                    dev.stannismod.stellurgy.affs.world.shield.ShieldStrikeService.resolve(world, strike);
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("dim", dim);
            info.put("declaredBody", strike.hasBody());
            info.put("intercepted", result.isIntercepted());
            info.put("fullyAbsorbed", result.isFullyAbsorbed());
            info.put("absorbed", result.getAbsorbedShieldEnergy());
            info.put("residual", result.getResidualImpactEnergy());
            net.minecraft.util.math.Vec3d hit = result.getHitPoint();
            info.put("hit", hit != null);
            if (hit != null) {
                info.put("hitX", hit.x);
                info.put("hitY", hit.y);
                info.put("hitZ", hit.z);
            }
            // Emitted in EVERY state (zeros when nothing was reflected) so a consumer parsing them never
            // meets a dropped key; "reflected" is what says whether the numbers mean anything.
            net.minecraft.util.math.Vec3d newVel = result.getReflectedVelocity();
            info.put("reflected", result.isReflected());
            info.put("newVx", newVel != null ? newVel.x : 0.0D);
            info.put("newVy", newVel != null ? newVel.y : 0.0D);
            info.put("newVz", newVel != null ? newVel.z : 0.0D);
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown shield subcommand — try tick <dim> | read <dim> <x> <y> <z> | explode <dim> <x> <y> <z> [strength] | zone <dim> <x> <y> <z> | emitters <dim> | charge <dim> <x> <y> <z> <amount> | priority <dim> <x> <y> <z> [value] | strike <dim> <ox> <oy> <oz> <dx> <dy> <dz> <maxDist> <impactEnergy> <kind> [bvx] [bvy] [bvz] | group <dim> <x> <y> <z> <op> [...] | rotate-code <dim> <x> <y> <z>\"}");
    }


    /**
     * Structural damage probes. Declares a real impact through the production service and reports the
     * report it hands back, so a test drives the same seam a weapon will.
     */
    void handleDamage(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length == 0) {
            ProbeShared.send(sender, "{\"error\":\"missing damage subcommand\"}");
            return;
        }
        if ("guard".equalsIgnoreCase(args[0])) {
            // guard <dim> <x> <y> <z> <true|false> — stand in for a claim mod: an ordinary
            // BreakEvent subscriber that refuses this position, so a test can drive the refusal
            // path weapon fire takes with every protection system it will ever meet.
            if (args.length < 6) {
                ProbeShared.send(sender, "{\"error\":\"usage: damage guard <dim> <x> <y> <z> <true|false>\"}");
                return;
            }
            int dim = ProbeShared.parseIntOr(args[1], 0);
            net.minecraft.util.math.BlockPos pos = new net.minecraft.util.math.BlockPos(
                    ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0));
            boolean guarded = Boolean.parseBoolean(args[5]);
            int now = probe.veto.guard(dim, pos, guarded);
            ProbeShared.send(sender, "{\"ok\":true,\"guarded\":" + guarded + ",\"count\":" + now + "}");
            return;
        }
        if ("unguard-all".equalsIgnoreCase(args[0])) {
            probe.veto.clear();
            ProbeShared.send(sender, "{\"ok\":true,\"cleared\":true}");
            return;
        }
        if ("clear-impacts".equalsIgnoreCase(args[0])) {
            // The dedup memory outlives a scenario on a shared server; this is its reset.
            int before = dev.stannismod.stellurgy.damage.ShipDamageService.rememberedImpactCount();
            dev.stannismod.stellurgy.damage.ShipDamageService.clearRecentImpacts();
            ProbeShared.send(sender, "{\"ok\":true,\"cleared\":" + before + "}");
            return;
        }
        if (args.length >= 3 && "impact-memory".equalsIgnoreCase(args[0])) {
            // impact-memory <dim> <impactId> — is this identity already spent, and since when. A
            // refusal reports only that it was seen; WHEN it was seen is what names the other caller.
            int memDim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            net.minecraft.world.WorldServer memWorld = server.getWorld(memDim);
            if (memWorld == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + memDim + "}");
                return;
            }
            long askedId = ProbeShared.parseLongOr(args[2], 0L);
            Long at = dev.stannismod.stellurgy.damage.ShipDamageService.rememberedTickOf(memWorld, askedId);
            ProbeShared.send(sender, "{\"ok\":true,\"impactId\":" + askedId
                    + ",\"remembered\":" + (at != null)
                    + ",\"at\":" + (at == null ? "null" : at.toString())
                    + ",\"now\":" + memWorld.getTotalWorldTime()
                    + ",\"size\":" + dev.stannismod.stellurgy.damage.ShipDamageService
                    .rememberedImpactCount() + "}");
            return;
        }
        if (args.length >= 5 && "stage".equalsIgnoreCase(args[0])) {
            // stage <dim> <x> <y> <z> — the unified stage reader, whichever home owns it.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            BlockPos pos = new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0));
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("ok", true);
            info.put("stage", dev.stannismod.stellurgy.damage.DamageState.getStage(world, pos));
            info.put("maxStage", dev.stannismod.stellurgy.damage.DamageState.getMaxStage(world, pos));
            info.put("stageCost", dev.stannismod.stellurgy.damage.StructureDamageEngine.stageCost(world, pos));
            // What the SAME stage costs a beam: the ablation column, so a test can see which column
            // it is being charged from rather than inferring it from a depth.
            info.put("stageCostBeam", dev.stannismod.stellurgy.damage.StructureDamageEngine.stageCost(
                    world, pos, 1.0D, dev.stannismod.stellurgy.api.damage.ImpactKind.BEAM));
            info.put("block", String.valueOf(world.getBlockState(pos).getBlock().getRegistryName()));
            String destroyed = dev.stannismod.stellurgy.damage.BlockDamageSavedData.get(world)
                    .getDestroyedBlockName(pos);
            info.put("wasDestroyed", destroyed != null);
            info.put("destroyedBlock", destroyed == null ? "" : destroyed);
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        if (args.length >= 7 && "weld".equalsIgnoreCase(args[0])) {
            // weld <dim> <x> <y> <z> <charge> <material|none> [count] — one use of the repair welder
            // against the block at (x,y,z), by a player carrying exactly what this call says: the
            // tool at <charge> FE and <count> of <material>. Drives production's own decision
            // (ItemRepairWelder.weld), so a refusal here is the item's refusal, not the probe's.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            BlockPos pos = new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0));
            int charge = ProbeShared.parseIntOr(args[5], 0);
            // <material> may carry a metadata as <item>#<meta> (a spruce plank is minecraft:planks#1);
            // without one the stack is meta 0.
            String materialId = args[6];
            int materialMeta = 0;
            int metaMark = materialId.indexOf('#');
            if (metaMark >= 0) {
                materialMeta = ProbeShared.parseIntOr(materialId.substring(metaMark + 1), 0);
                materialId = materialId.substring(0, metaMark);
            }
            int materialCount = args.length >= 8 ? ProbeShared.parseIntOr(args[7], 0) : 0;

            net.minecraft.entity.player.EntityPlayerMP welder = ProbeShared.weldingPlayer(world, pos);
            welder.inventory.clear();
            net.minecraft.item.ItemStack tool = new net.minecraft.item.ItemStack(
                    dev.stannismod.stellurgy.api.StellurgyItems.itemRepairWelder);
            dev.stannismod.stellurgy.item.ItemRepairWelder.setStoredEnergy(tool, charge);
            welder.inventory.addItemStackToInventory(tool);
            net.minecraft.item.Item material = "none".equalsIgnoreCase(materialId)
                    ? null : net.minecraft.item.Item.getByNameOrId(materialId);
            if (material != null && materialCount > 0) {
                welder.inventory.addItemStackToInventory(
                        new net.minecraft.item.ItemStack(material, materialCount, materialMeta));
            }

            int stageBefore = dev.stannismod.stellurgy.damage.DamageState.getStage(world, pos);
            int materialBefore = ProbeShared.countOf(welder, material);
            dev.stannismod.stellurgy.damage.RepairOutcome outcome =
                    dev.stannismod.stellurgy.item.ItemRepairWelder.weld(welder, world, pos, tool);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("ok", true);
            m.put("outcome", outcome.name());
            m.put("stageBefore", stageBefore);
            m.put("stageAfter", dev.stannismod.stellurgy.damage.DamageState.getStage(world, pos));
            m.put("energyBefore", charge);
            m.put("energyAfter", dev.stannismod.stellurgy.item.ItemRepairWelder.storedEnergy(tool));
            m.put("materialBefore", materialBefore);
            m.put("materialAfter", ProbeShared.countOf(welder, material));
            m.put("block", String.valueOf(world.getBlockState(pos).getBlock().getRegistryName()));
            ProbeShared.send(sender, ProbeShared.jsonMap(m));
            return;
        }
        if (args.length >= 6 && "forge-provenance".equalsIgnoreCase(args[0])) {
            // forge-provenance <dim> <x> <y> <z> <registryName> — rewrite the recorded block of the
            // hole at (x,y,z) to a name, as a save does that outlived the mod whose block it named.
            // That state is unreachable inside one install, so it is reached the way a load reaches
            // it: the map's own writer, the name changed in the written tag, the map's own reader.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            BlockPos pos = new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0));
            dev.stannismod.stellurgy.damage.BlockDamageSavedData data =
                    dev.stannismod.stellurgy.damage.BlockDamageSavedData.get(world);
            net.minecraft.nbt.NBTTagCompound saved = data.writeToNBT(new net.minecraft.nbt.NBTTagCompound());
            net.minecraft.nbt.NBTTagList entries = saved.getTagList("entries", 10);
            boolean rewritten = false;
            for (int i = 0; i < entries.tagCount(); i++) {
                net.minecraft.nbt.NBTTagCompound entry = entries.getCompoundTagAt(i);
                if (entry.getLong("pos") == pos.toLong() && entry.hasKey("block")) {
                    entry.setString("block", args[5]);
                    rewritten = true;
                }
            }
            if (!rewritten) {
                ProbeShared.send(sender, "{\"ok\":false,\"reason\":\"no destroyed-block record at that position\"}");
                return;
            }
            data.readFromNBT(saved);
            data.markDirty();
            ProbeShared.send(sender, "{\"ok\":true,\"destroyedBlock\":\"" + ProbeShared.escapeJson(
                    String.valueOf(data.getDestroyedBlockName(pos))) + "\"}");
            return;
        }
        if (args.length >= 8 && "records".equalsIgnoreCase(args[0])) {
            // records <dim> <minX> <minY> <minZ> <maxX> <maxY> <maxZ> — every damage record the world
            // holds inside the inclusive box. A single position's reading is "stage"; this is what a
            // whole STRUCTURE carries, which is the only way to ask whether a relocation lost some of
            // it. Positions come back sorted so two readings of the same structure compare directly,
            // and "count" is emitted as 0 with an empty list rather than the list being dropped.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + ",\"count\":0,\"entries\":[]}");
                return;
            }
            int minX = ProbeShared.parseIntOr(args[2], 0), minY = ProbeShared.parseIntOr(args[3], 0), minZ = ProbeShared.parseIntOr(args[4], 0);
            int maxX = ProbeShared.parseIntOr(args[5], 0), maxY = ProbeShared.parseIntOr(args[6], 0), maxZ = ProbeShared.parseIntOr(args[7], 0);
            dev.stannismod.stellurgy.damage.BlockDamageSavedData data =
                    dev.stannismod.stellurgy.damage.BlockDamageSavedData.get(world);
            java.util.List<BlockPos> found = data.positionsIn(minX, minY, minZ, maxX, maxY, maxZ);
            found.sort(java.util.Comparator.comparingInt(BlockPos::getX)
                    .thenComparingInt(BlockPos::getY).thenComparingInt(BlockPos::getZ));
            StringBuilder sb = new StringBuilder();
            sb.append("{\"ok\":true,\"count\":").append(found.size()).append(",\"entries\":[");
            for (int i = 0; i < found.size(); i++) {
                BlockPos p = found.get(i);
                String was = data.getDestroyedBlockName(p);
                if (i > 0) {
                    sb.append(',');
                }
                sb.append("{\"x\":").append(p.getX()).append(",\"y\":").append(p.getY())
                        .append(",\"z\":").append(p.getZ())
                        .append(",\"stage\":").append(data.getStage(p))
                        .append(",\"wasDestroyed\":").append(was != null)
                        .append(",\"destroyedBlock\":\"").append(was == null ? "" : was).append("\"}");
            }
            sb.append("]}");
            ProbeShared.send(sender, sb.toString());
            return;
        }
        if (args.length >= 10 && "impact".equalsIgnoreCase(args[0])) {
            // impact <dim> <x> <y> <z> <dx> <dy> <dz> <budget> [kind] [impactId] — declare one impact
            // against whatever structure occupies the point and report what the engine did with it.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            net.minecraft.util.math.Vec3d point = new net.minecraft.util.math.Vec3d(
                    ProbeShared.parseDoubleOr(args[2], 0), ProbeShared.parseDoubleOr(args[3], 0), ProbeShared.parseDoubleOr(args[4], 0));
            net.minecraft.util.math.Vec3d dir = new net.minecraft.util.math.Vec3d(
                    ProbeShared.parseDoubleOr(args[5], 0), ProbeShared.parseDoubleOr(args[6], 0), ProbeShared.parseDoubleOr(args[7], 0));
            int budget = ProbeShared.parseIntOr(args[8], 0);
            dev.stannismod.stellurgy.api.damage.ImpactKind kind =
                    dev.stannismod.stellurgy.api.damage.ImpactKind.KINETIC;
            if (args.length >= 10) {
                try {
                    kind = dev.stannismod.stellurgy.api.damage.ImpactKind.valueOf(args[9].toUpperCase());
                } catch (IllegalArgumentException ignored) {
                    // keep KINETIC; the reply echoes what was used so a typo is visible
                }
            }
            // A hand-declared identity is moved into a band production never mints. Production hands
            // out 1, 2, 3 ... from the world's own counter, and a test that picks "7000" is picking a
            // number that counter will reach on a long-lived shared server — at which point the test's
            // impact is refused as a repeat of a shot's, spends nothing, and reads as a gun that did
            // no damage. The offset is injective over the non-negative values anyone passes, so a
            // repeated declaration is still a repeat, which is what the dedup tests are about.
            long declaredId = args.length >= 11 ? (long) ProbeShared.parseDoubleOr(args[10], 0)
                    : world.getTotalWorldTime();
            long impactId = Long.MIN_VALUE + Math.max(0L, declaredId);

            dev.stannismod.stellurgy.api.damage.DamageReport report =
                    dev.stannismod.stellurgy.damage.ShipDamageService.apply(world,
                            dev.stannismod.stellurgy.api.damage.ImpactRequest.penetrating(
                                    impactId, point, dir, budget, kind));

            Map<String, Object> info = new LinkedHashMap<>();
            info.put("ok", true);
            info.put("kind", kind.name());
            // Both, because they are two different facts: what the caller asked for, and the identity
            // the service was actually given. A probe that reported only the first would be hiding the
            // one a memory query has to be made with.
            info.put("declaredId", declaredId);
            info.put("impactId", impactId);
            // Which target the service resolved. Without it a miss cannot be told apart from a hit
            // on the wrong thing: the report names no ship on purpose, so the instrument has to.
            String resolved = dev.stannismod.stellurgy.damage.ShipDamageService
                    .resolveTargetShip(world, point, dir);
            info.put("onShip", resolved != null);
            info.put("shipId", resolved == null ? "" : resolved);
            info.put("outcome", report.getOutcome().name());
            info.put("stopReason", report.getStopReason().name());
            info.put("spent", report.getBudgetSpent());
            info.put("left", report.getBudgetLeft());
            info.put("staged", report.getBlocksStaged());
            info.put("destroyed", report.getBlocksDestroyed());
            info.put("depth", report.getPenetrationDepth());
            // Points are emitted in every state, with a flag saying whether they mean anything, so a
            // consumer never meets a dropped key on the uninteresting answer.
            net.minecraft.util.math.Vec3d entry = report.getEntryPoint();
            net.minecraft.util.math.Vec3d exit = report.getExitPoint();
            info.put("hasEntry", entry != null);
            info.put("entryX", entry != null ? entry.x : 0.0D);
            info.put("entryY", entry != null ? entry.y : 0.0D);
            info.put("entryZ", entry != null ? entry.z : 0.0D);
            info.put("hasExit", exit != null);
            info.put("exitX", exit != null ? exit.x : 0.0D);
            info.put("exitY", exit != null ? exit.y : 0.0D);
            info.put("exitZ", exit != null ? exit.z : 0.0D);
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown damage subcommand — try impact <dim> <x> <y> <z> <dx> <dy> <dz> <budget> [kind] [impactId] | stage <dim> <x> <y> <z> | clear-impacts\"}");
    }


    /**
     * {@code /stellurgytest repairbay ...} — read a repair bay, and fill its reserve.
     * <ul>
     *   <li>{@code read <dim> <x> <y> <z>} — what the bay says it is doing ({@code outcome},
     *       {@code "none"} before its first look), its energy, how many items its reserve holds,
     *       and the size law as production computes it for the bay built there: {@code size} from
     *       production's own walk, {@code rate} from production's own law at that size,
     *       {@code ceiling} and {@code maxSize} beside them, plus {@code energyPerStage} and
     *       {@code lookIntervalTicks} so a caller sizes its waits from production's numbers;</li>
     *   <li>{@code stock <dim> <x> <y> <z> <item[#meta]> <count>} — insert through the bay's own
     *       item handler, the way a hopper or a pipe would, and report how many it took.</li>
     * </ul>
     */
    void handleRepairBay(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length < 5) {
            ProbeShared.send(sender, "{\"error\":\"usage: repairbay read|stock <dim> <x> <y> <z> ...\"}");
            return;
        }
        int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
        net.minecraft.world.WorldServer world = server.getWorld(dim);
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
            return;
        }
        BlockPos pos = new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0));
        TileEntity tile = world.getTileEntity(pos);
        if (!(tile instanceof dev.stannismod.stellurgy.damage.repair.TileRepairBay)) {
            ProbeShared.send(sender, "{\"error\":\"no repair bay there\",\"block\":\""
                    + world.getBlockState(pos).getBlock().getRegistryName() + "\"}");
            return;
        }
        dev.stannismod.stellurgy.damage.repair.TileRepairBay bay =
                (dev.stannismod.stellurgy.damage.repair.TileRepairBay) tile;
        if ("read".equalsIgnoreCase(args[0])) {
            int size = dev.stannismod.stellurgy.damage.repair.RepairBaySize.of(world, pos);
            int reserved = 0;
            for (int i = 0; i < bay.getSizeInventory(); i++) {
                reserved += bay.getStackInSlot(i).getCount();
            }
            net.minecraftforge.energy.IEnergyStorage energy =
                    bay.getCapability(net.minecraftforge.energy.CapabilityEnergy.ENERGY, null);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("ok", true);
            m.put("outcome", bay.getOutcome() == null ? "none" : bay.getOutcome().name());
            m.put("energy", energy == null ? 0 : energy.getEnergyStored());
            m.put("reserve", reserved);
            m.put("size", size);
            m.put("rate", dev.stannismod.stellurgy.damage.repair.RepairBaySize.powerPerTick(size));
            m.put("ceiling", dev.stannismod.stellurgy.damage.repair.RepairBaySize.ceiling());
            m.put("maxSize", 1 + dev.stannismod.stellurgy.damage.repair.RepairBaySize.MAX_PARTS);
            m.put("energyPerStage", dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig()
                    .repairBayEnergyPerStage);
            m.put("lookIntervalTicks", dev.stannismod.stellurgy.damage.repair.TileRepairBay.LOOK_INTERVAL_TICKS);
            ProbeShared.send(sender, ProbeShared.jsonMap(m));
            return;
        }
        if ("stock".equalsIgnoreCase(args[0]) && args.length >= 7) {
            String itemId = args[5];
            int meta = 0;
            int mark = itemId.indexOf('#');
            if (mark >= 0) {
                meta = ProbeShared.parseIntOr(itemId.substring(mark + 1), 0);
                itemId = itemId.substring(0, mark);
            }
            net.minecraft.item.Item item = net.minecraft.item.Item.getByNameOrId(itemId);
            if (item == null) {
                ProbeShared.send(sender, "{\"error\":\"unknown item\",\"item\":\"" + ProbeShared.escapeJson(itemId) + "\"}");
                return;
            }
            int count = ProbeShared.parseIntOr(args[6], 0);
            net.minecraftforge.items.IItemHandler handler = bay.getCapability(
                    net.minecraftforge.items.CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, null);
            net.minecraft.item.ItemStack left = net.minecraftforge.items.ItemHandlerHelper.insertItemStacked(
                    handler, new net.minecraft.item.ItemStack(item, count, meta), false);
            ProbeShared.send(sender, "{\"ok\":true,\"inserted\":" + (count - left.getCount()) + "}");
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown repairbay subcommand — try read | stock\"}");
    }

    // Valkyrien Skies integration probes ----------------------------------

}