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
 * RocketMission verbs of the stellurgytest probe command, split out of
 * TestProbeCommand as a packaging-only move: bodies and signatures are
 * unchanged, and the dispatcher reaches this family through its field
 * on TestProbeCommand.
 */
final class RocketMissionVerbs {
    private final TestProbeCommand probe;

    RocketMissionVerbs(TestProbeCommand probe) {
        this.probe = probe;
    }

    void handleRocket(MinecraftServer server, ICommandSender sender, String[] args) {
        // `rocket list` and `rocket clear` ARE GONE (2026-10-14): the one enumerated every rocket of
        // every world, the other killed every rocket of one. A test holds its rocket's id from the
        // record of its own assembly and disposes of that rocket by id.
        if (args.length == 0) {
            ProbeShared.send(sender, "{\"error\":\"rocket needs a verb\"}");
            return;
        }
        if ("remove".equalsIgnoreCase(args[0]) && args.length >= 2) {
            // /stellurgytest rocket remove <entityId> — a scenario's disposal of the rocket it built.
            //
            // Riders come off first: setDead on a ridden entity leaves the passenger falling from
            // wherever the craft had got to. The entity is marked dead on this call, so the reply's
            // `removed` is the disposal itself; the world drops it from its lists on its next tick.
            // What is NOT reclaimed is the rocket's StorageChunk — it is collected with the entity.
            int entityId = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            EntityRocket rocket = findRocket(server, entityId);
            if (rocket == null) {
                ProbeShared.send(sender, "{\"ok\":true,\"found\":false}");
                return;
            }
            rocket.removePassengers();
            rocket.setDead();
            // A rocket `satellite rocket-with` stood came with its spawn chunk held by a probe
            // ticket, and a held chunk never unloads - so nothing would ever re-save the chunk the
            // rocket stands in, and the last autosave's NBT (with the rocket ALIVE) would stay on
            // disk past the release, ready to re-materialize the rocket under the next scenario
            // that loads that plot. A dead entity is not written to chunk NBT, so one save of the
            // chunk the rocket stands in, drained to disk before the reply, leaves nothing behind;
            // then the ticket goes with the rocket. The save time is stamped beside the save the
            // way vanilla's own save paths stamp it (ChunkProviderServer does so at both of its
            // save sites): needsSaving re-saves an entity-holding chunk whenever its stamp lags
            // the world clock, and an unstamped save would buy the next autosave a redundant
            // rewrite of the same bytes. And one silence named: a serialization failure inside
            // the vanilla save is swallowed by vanilla itself (AnvilChunkLoader logs "Failed to
            // save chunk" and returns normally), so a save that never queued reads as a quiet
            // drain - that path announces itself in the server log, not in this reply.
            boolean ticketReleased = false;
            if (probe.worldAdmin.rocketChunkTickets.containsKey(entityId)) {
                net.minecraft.world.WorldServer rocketWorld = server.getWorld(rocket.dimension);
                int cx = net.minecraft.util.math.MathHelper.floor(rocket.posX) >> 4;
                int cz = net.minecraft.util.math.MathHelper.floor(rocket.posZ) >> 4;
                if (rocketWorld != null) {
                    net.minecraft.world.gen.ChunkProviderServer provider = rocketWorld.getChunkProvider();
                    net.minecraft.world.chunk.Chunk chunk = provider.getLoadedChunk(cx, cz);
                    if (chunk != null) {
                        try {
                            chunk.setLastSaveTime(rocketWorld.getTotalWorldTime());
                            provider.chunkLoader.saveChunk(rocketWorld, chunk);
                        } catch (net.minecraft.world.MinecraftException | java.io.IOException saveFailed) {
                            ProbeShared.send(sender, "{\"error\":\"could not save the rocket's chunk after"
                                    + " its removal\",\"msg\":\"" + ProbeShared.escapeJson(String.valueOf(saveFailed)) + "\"}");
                            return;
                        }
                        String ioFault = WorldAdminVerbs.drainChunkFileIo(rocketWorld, cx, cz);
                        if (ioFault != null) {
                            ProbeShared.send(sender, "{\"error\":\"rocket removed but its chunk save did not"
                                    + " reach disk\",\"detail\":\"" + ProbeShared.escapeJson(ioFault) + "\"}");
                            return;
                        }
                    }
                }
                probe.worldAdmin.releaseRocketChunkTicket(entityId);
                ticketReleased = true;
            }
            // Console-visible on purpose: the parked-rocket window is the server's autosave tick
            // (every 900 ticks), and whether a disposal survived crossing one is read off this
            // clock, not the wall clock.
            dev.stannismod.stellurgy.Stellurgy.logger.info("[TESTPROBE] rocket remove disposed rocket {} at server tick {} (ticketReleased={})",
                    entityId, server.getTickCounter(), ticketReleased);
            ProbeShared.send(sender, "{\"ok\":true,\"found\":true,\"removed\":" + rocket.isDead
                    + ",\"ticketReleased\":" + ticketReleased + "}");
            return;
        }
        if ("assemble".equalsIgnoreCase(args[0]) && args.length >= 4) {
            handleRocketAssemble(server, sender, args);
            return;
        }
        if ("launch".equalsIgnoreCase(args[0]) && args.length >= 2) {
            handleRocketLaunch(server, sender, args);
            return;
        }
        if ("stats-from-nbt".equalsIgnoreCase(args[0]) && args.length >= 2) {
            // /stellurgytest rocket stats-from-nbt <entityId> — the PUBLIC factory
            // StatsRocket.createFromNBT, fed exactly what the rocket's own stats write.
            // The rocket's stats are written by StatsRocket.writeToNBT (the production writer),
            // that compound is handed to StatsRocket.createFromNBT (the API factory a dependent
            // mod reads stats through), and what the factory returned is written again by the
            // same writer. Both compounds are reported as their NBT text so the caller compares
            // what went in with what came out; the verb computes no verdict of its own. Nothing
            // inside Stellurgy calls the factory, so this verb is the only thing that exercises it.
            int entityId = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            EntityRocket rocket = findRocket(server, entityId);
            if (rocket == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket not found\",\"entityId\":" + entityId + "}");
                return;
            }
            net.minecraft.nbt.NBTTagCompound written = new net.minecraft.nbt.NBTTagCompound();
            rocket.stats.writeToNBT(written);
            dev.stannismod.stellurgy.api.StatsRocket restored =
                    dev.stannismod.stellurgy.api.StatsRocket.createFromNBT(written);
            net.minecraft.nbt.NBTTagCompound rewritten = new net.minecraft.nbt.NBTTagCompound();
            restored.writeToNBT(rewritten);
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + entityId
                    + ",\"written\":\"" + ProbeShared.escapeJson(written.toString())
                    + "\",\"rewritten\":\"" + ProbeShared.escapeJson(rewritten.toString()) + "\"}");
            return;
        }
        if ("fuel".equalsIgnoreCase(args[0]) && args.length >= 2) {
            // /stellurgytest rocket fuel <entityId> — exposes stats.getFuelAmount /
            // getFuelCapacity per FuelType + primary rocket fuel type.
            // Consumers: TileFuelingStation cause-effect tests that need to
            // assert "rocket received fuel" without poking the rocket's
            // dataManager directly.
            int entityId = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            EntityRocket rocket = findRocket(server, entityId);
            if (rocket == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket not found\",\"entityId\":" + entityId + "}");
                return;
            }
            dev.stannismod.stellurgy.api.fuel.FuelRegistry.FuelType primary = rocket.getRocketFuelType();
            StringBuilder builder = new StringBuilder("{\"entityId\":").append(entityId)
                    .append(",\"primaryFuelType\":\"")
                    .append(primary == null ? "null" : primary.name())
                    .append("\",\"fuels\":{");
            boolean first = true;
            for (dev.stannismod.stellurgy.api.fuel.FuelRegistry.FuelType ft :
                    dev.stannismod.stellurgy.api.fuel.FuelRegistry.FuelType.values()) {
                if (!first) builder.append(',');
                first = false;
                int amount = rocket.getFuelAmount(ft);
                int capacity = rocket.getFuelCapacity(ft);
                builder.append("\"").append(ft.name()).append("\":{\"amount\":")
                        .append(amount).append(",\"capacity\":").append(capacity).append("}");
            }
            builder.append("}}");
            ProbeShared.send(sender, builder.toString());
            return;
        }
        if ("override-landing".equalsIgnoreCase(args[0]) && args.length >= 3) {
            // /stellurgytest rocket override-landing <rocketId> <stationId> —
            // production cause-effect: TileGuidanceComputer.overrideLandingStation
            // -> getStationLocation(commit=true) -> either marks an existing
            // chosen pad as occupied OR calls getNextLandingPad(true). Used
            // by the A5 dock cause-effect tests: assert that this production
            // method's side effect actually reaches station-side state.
            int entityId = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int stationId = ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE);
            EntityRocket rocket = findRocket(server, entityId);
            if (rocket == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket not found\",\"entityId\":" + entityId + "}");
                return;
            }
            dev.stannismod.stellurgy.tile.TileGuidanceComputer gc =
                    rocket.storage == null ? null : rocket.storage.getGuidanceComputer();
            if (gc == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket has no guidance computer\",\"entityId\":"
                        + entityId + "}");
                return;
            }
            dev.stannismod.stellurgy.api.stations.ISpaceObject station =
                    SpaceObjectManager.getSpaceManager().getSpaceStation(stationId);
            if (station == null) {
                ProbeShared.send(sender, "{\"error\":\"station not found\",\"id\":" + stationId + "}");
                return;
            }
            gc.overrideLandingStation(station);
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + entityId
                    + ",\"stationId\":" + stationId + "}");
            return;
        }
        if ("set-destination".equalsIgnoreCase(args[0]) && args.length >= 3) {
            // /stellurgytest rocket set-destination <entityId> <dimId> — programs
            // the rocket's guidance computer chip so production launch()
            // can route to the destination. Needed for the rocket-launch
            // depth tests: without a programmed destination,
            // rocket.launch() bails with "error.rocket.cannotGetThere"
            // and isInFlight stays false.
            int entityId = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int dimId = ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE);
            EntityRocket rocket = findRocket(server, entityId);
            if (rocket == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket not found\",\"entityId\":" + entityId + "}");
                return;
            }
            dev.stannismod.stellurgy.tile.TileGuidanceComputer gc =
                    rocket.storage == null ? null : rocket.storage.getGuidanceComputer();
            if (gc == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket has no guidance computer\",\"entityId\":"
                        + entityId + "}");
                return;
            }
            net.minecraft.item.Item chipItem = ForgeRegistries.ITEMS.getValue(
                    new ResourceLocation("stellurgy", "planetIdChip"));
            if (!(chipItem instanceof dev.stannismod.stellurgy.item.ItemPlanetIdentificationChip)) {
                ProbeShared.send(sender, "{\"error\":\"ItemPlanetIdentificationChip not registered\"}");
                return;
            }
            dev.stannismod.stellurgy.item.ItemPlanetIdentificationChip chip =
                    (dev.stannismod.stellurgy.item.ItemPlanetIdentificationChip) chipItem;
            net.minecraft.item.ItemStack stack = new net.minecraft.item.ItemStack(chip);
            chip.setDimensionId(stack, dimId);
            gc.setInventorySlotContents(0, stack);
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + entityId + ",\"dim\":" + dimId
                    + ",\"chipDim\":" + chip.getDimensionId(stack) + "}");
            return;
        }
        if ("force-orbit-reached".equalsIgnoreCase(args[0]) && args.length >= 2) {
            // /stellurgytest rocket force-orbit-reached <entityId> — invokes the
            // production EntityRocketBase.onOrbitReached. Cause-
            // effect: this fires RocketReachesOrbitEvent and (if rocket is
            // in spaceDim on a station pad) calls station.setPadStatus(false).
            int entityId = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            EntityRocket rocket = findRocket(server, entityId);
            if (rocket == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket not found\",\"entityId\":" + entityId + "}");
                return;
            }
            int eventCountBefore = probe.rocketEvents.orbitReachedCount;
            try {
                rocket.onOrbitReached();
            } catch (RuntimeException e) {
                ProbeShared.send(sender, "{\"error\":\"onOrbitReached threw: "
                        + ProbeShared.escapeJson(e.getClass().getSimpleName() + ": " + e.getMessage())
                        + "\"}");
                return;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + entityId
                    + ",\"isInOrbit\":" + rocket.isInOrbit()
                    + ",\"orbitReachedEventDelta\":"
                    + (probe.rocketEvents.orbitReachedCount - eventCountBefore) + "}");
            return;
        }
        if ("dismantle".equalsIgnoreCase(args[0]) && args.length >= 2) {
            // /stellurgytest rocket dismantle <entityId> — invokes production
            // EntityRocketBase.deconstructRocket. Fires RocketDismantleEvent.
            int entityId = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            EntityRocket rocket = findRocket(server, entityId);
            if (rocket == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket not found\",\"entityId\":" + entityId + "}");
                return;
            }
            int eventCountBefore = probe.rocketEvents.dismantleCount;
            try {
                rocket.deconstructRocket();
            } catch (RuntimeException e) {
                ProbeShared.send(sender, "{\"error\":\"deconstructRocket threw: "
                        + ProbeShared.escapeJson(e.getClass().getSimpleName() + ": " + e.getMessage())
                        + "\"}");
                return;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + entityId
                    + ",\"dismantleEventDelta\":"
                    + (probe.rocketEvents.dismantleCount - eventCountBefore) + "}");
            return;
        }
        if ("event-counts".equalsIgnoreCase(args[0])) {
            // /stellurgytest rocket event-counts — dump this server's counters for the
            // 4 RocketEvent types. The recorder is registered with the command.
            probe.rocketEvents.ensureRegistered();
            ProbeShared.send(sender, "{\"launch\":" + probe.rocketEvents.launchCount
                    + ",\"preLaunch\":" + probe.rocketEvents.preLaunchCount
                    + ",\"orbitReached\":" + probe.rocketEvents.orbitReachedCount
                    + ",\"dismantle\":" + probe.rocketEvents.dismantleCount + "}");
            return;
        }
        if ("event-payloads".equalsIgnoreCase(args[0])) {
            // Gap #6 — dump last-observed entity id + dim per event type.
            probe.rocketEvents.ensureRegistered();
            StringBuilder out = new StringBuilder("{");
            out.append("\"launchEntityId\":").append(probe.rocketEvents.lastLaunchEntityId)
                    .append(",\"launchDim\":").append(probe.rocketEvents.lastLaunchDim);
            out.append(",\"preLaunchEntityId\":").append(probe.rocketEvents.lastPreLaunchEntityId)
                    .append(",\"preLaunchDim\":").append(probe.rocketEvents.lastPreLaunchDim);
            out.append(",\"orbitReachedEntityId\":").append(probe.rocketEvents.lastOrbitReachedEntityId)
                    .append(",\"orbitReachedDim\":").append(probe.rocketEvents.lastOrbitReachedDim);
            out.append(",\"dismantleEntityId\":").append(probe.rocketEvents.lastDismantleEntityId)
                    .append(",\"dismantleDim\":").append(probe.rocketEvents.lastDismantleDim);
            out.append(",\"landedEntityId\":").append(probe.rocketEvents.lastLandedEntityId)
                    .append(",\"landedDim\":").append(probe.rocketEvents.lastLandedDim);
            out.append(",\"deOrbitingEntityId\":").append(probe.rocketEvents.lastDeOrbitingEntityId)
                    .append(",\"deOrbitingDim\":").append(probe.rocketEvents.lastDeOrbitingDim);
            out.append('}');
            ProbeShared.send(sender, out.toString());
            return;
        }
        if ("arm-prelaunch-cancel".equalsIgnoreCase(args[0])) {
            // Gap 1 — arm the test-only RocketPreLaunchEvent canceller.
            // Subsequent prepareLaunch() calls fire the event, which is
            // then cancelled, preventing LAUNCH_COUNTER from being set
            // to 200. Tests MUST disarm in @After.
            probe.preLaunchCanceller.ensureRegistered();
            probe.preLaunchCanceller.observed = 0;
            probe.preLaunchCanceller.cancelled = 0;
            probe.preLaunchCanceller.cancelNext = true;
            ProbeShared.send(sender, "{\"ok\":true,\"armed\":true}");
            return;
        }
        if ("disarm-prelaunch-cancel".equalsIgnoreCase(args[0])) {
            probe.preLaunchCanceller.cancelNext = false;
            ProbeShared.send(sender, "{\"ok\":true,\"armed\":false"
                    + ",\"observedSinceArm\":" + probe.preLaunchCanceller.observed
                    + ",\"cancelledSinceArm\":" + probe.preLaunchCanceller.cancelled + "}");
            return;
        }
        if ("prelaunch-cancel-counts".equalsIgnoreCase(args[0])) {
            probe.preLaunchCanceller.ensureRegistered();
            ProbeShared.send(sender, "{\"ok\":true,\"armed\":" + probe.preLaunchCanceller.cancelNext
                    + ",\"observed\":" + probe.preLaunchCanceller.observed
                    + ",\"cancelled\":" + probe.preLaunchCanceller.cancelled + "}");
            return;
        }
        if ("info".equalsIgnoreCase(args[0]) && args.length >= 2) {
            int entityId = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            EntityRocket rocket = findRocket(server, entityId);
            if (rocket == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket not found\",\"entityId\":" + entityId + "}");
                return;
            }
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("entityId", rocket.getEntityId());
            info.put("uuid", rocket.getPersistentID().toString());
            // exact entity class FQN, used to distinguish
            // EntityRocket (rocket-assembler output) from
            // EntityStationDeployedRocket (UV-assembler output). Both
            // are valid types in this probe surface because the latter
            // extends the former.
            info.put("entityClass", rocket.getClass().getName());
            // Gap 1 (RocketPreLaunchEvent cancellation) — countdown
            // value set by prepareLaunch() to 200 when the event isn't
            // cancelled. Stays at default (-1) when cancelled.
            // LAUNCH_COUNTER is private static final; reach in via reflection.
            try {
                java.lang.reflect.Field counterField =
                        dev.stannismod.stellurgy.entity.EntityRocket.class
                                .getDeclaredField("LAUNCH_COUNTER");
                counterField.setAccessible(true);
                @SuppressWarnings("unchecked")
                net.minecraft.network.datasync.DataParameter<Integer> param =
                        (net.minecraft.network.datasync.DataParameter<Integer>) counterField.get(null);
                info.put("launchCounter", rocket.getDataManager().get(param));
            } catch (ReflectiveOperationException e) {
                info.put("launchCounter", -999);
            }
            info.put("dim", rocket.world.provider.getDimension());
            info.put("posX", rocket.posX);
            info.put("posY", rocket.posY);
            info.put("posZ", rocket.posZ);
            info.put("isInFlight", rocket.isInFlight());
            info.put("isInOrbit", rocket.isInOrbit());
            info.put("ticksExisted", rocket.ticksExisted);
            // Free Flight Mode probe surface (TASK: feature/true_rcs).
            info.put("flightMode", rocket.getFlightMode().name());
            info.put("motionX", rocket.motionX);
            info.put("motionY", rocket.motionY);
            info.put("motionZ", rocket.motionZ);
            info.put("rotationYaw", rocket.rotationYaw);
            dev.stannismod.stellurgy.api.FreeFlightInput ffin = rocket.getCurrentFreeFlightInput();
            if (ffin != null) {
                // Flat keys (jsonMap does not recurse into nested Maps).
                info.put("ffInputFwd", ffin.throttleForward);
                info.put("ffInputVert", ffin.throttleVertical);
                info.put("ffInputStrafe", ffin.strafeInput);
                info.put("ffInputYaw", ffin.yawInput);
                info.put("ffInputPitch", ffin.pitchInput);
                info.put("ffInputRoll", ffin.rollInput);
                info.put("ffInputBrake", ffin.brakeInput);
                info.put("ffInputCut", ffin.cutActive);
            }
            info.put("freeFlightPitch", rocket.getFreeFlightPitch());
            info.put("freeFlightRoll", rocket.getFreeFlightRoll());
            info.put("flightAssistOn", rocket.isFlightAssistOn());
            // Engine power [0,1] driving the client engine sound — thrust-magnitude
            // based in FF (sounds for thrust in ANY direction, incl. hover).
            info.put("enginePower", rocket.getEnginePower());
            // FA velocity setpoint, body frame, blocks/tick.
            info.put("faSetpointFwd", rocket.getFaSetpointForward());
            info.put("faSetpointRight", rocket.getFaSetpointRight());
            info.put("faSetpointUp", rocket.getFaSetpointUp());
            // Seat geometry for FF camera-in-seat debugging (feature/true_rcs).
            // Storage sizes + seat block + the live passenger offset let a test
            // measure where updateFreeFlightPassenger actually places the eye.
            if (rocket.storage != null) {
                info.put("storageSizeX", rocket.storage.getSizeX());
                info.put("storageSizeY", rocket.storage.getSizeY());
                info.put("storageSizeZ", rocket.storage.getSizeZ());
                try {
                    dev.stannismod.stellurgy.libvulpes.util.HashedBlockPosition seat = rocket.stats.getPassengerSeat(0);
                    info.put("seatX", seat.x);
                    info.put("seatY", seat.y);
                    info.put("seatZ", seat.z);
                } catch (Exception e) {
                    info.put("seatErr", e.toString());
                }
            }
            if (!rocket.getPassengers().isEmpty()) {
                net.minecraft.entity.Entity pax = rocket.getPassengers().get(0);
                info.put("passengerDX", pax.posX - rocket.posX);
                info.put("passengerDY", pax.posY - rocket.posY);
                info.put("passengerDZ", pax.posZ - rocket.posZ);
                info.put("passengerEyeHeight", pax.getEyeHeight());
            }
            // FF liveness telemetry: how many FF physics ticks have actually run
            // since the last startFreeFlight, plus ground contact — discriminates
            // "FF branch not executing" from "physics ran but produced no motion"
            // when a test sees a motionless craft that claims to be in flight.
            info.put("freeFlightTicksSinceStart", ProbeShared.reflectInt(rocket, "freeFlightTicksSinceStart"));
            info.put("onGround", rocket.onGround);
            // Exactly-zero motionY while airborne smells of Entity.move() zeroing
            // it on a vertical collision — surface the collision flags so a test
            // can tell "blocked by a block" from "no thrust produced".
            info.put("collidedVertically", rocket.collidedVertically);
            info.put("collidedHorizontally", rocket.collidedHorizontally);
            info.put("destinationDim", ProbeShared.reflectInt(rocket, "destinationDimId"));
            // errorStr is private + set by setError(...) when launch() bails
            // on a precondition. Without surfacing it, A1 launch-depth tests
            // can't discriminate "launched successfully" from "silently
            // bailed before setInFlight". Empty string = no error reported.
            try {
                java.lang.reflect.Field errF =
                        EntityRocket.class.getDeclaredField("errorStr");
                errF.setAccessible(true);
                Object v = errF.get(rocket);
                info.put("errorMessage", v == null ? "" : v.toString());
            } catch (ReflectiveOperationException e) {
                info.put("errorMessage", "<reflection failed: " + e.getClass().getSimpleName() + ">");
            }
            info.put("hasStorage", rocket.storage != null);
            info.put("numPassengers", rocket.getPassengers().size());
            // Storage chunk geometry — null-safe.
            if (rocket.storage != null) {
                int sx = rocket.storage.getSizeX();
                int sy = rocket.storage.getSizeY();
                int sz = rocket.storage.getSizeZ();
                info.put("storageSizeX", sx);
                info.put("storageSizeY", sy);
                info.put("storageSizeZ", sz);
                info.put("storageChunkSize", sx * sy * sz);
                // Count fuel-tank blocks — StatsRocket caches engineCount and
                // seatCount, but tank counting requires a per-block scan. In
                // Stellurgy, IFuelTank is implemented on the Block (not the
                // TileEntity), so we walk the storage chunk's IBlockState
                // grid rather than its tile-entity list.
                int fuelTankCount = 0;
                boolean advancedFlightComputerPresent = false;
                for (int sxi = 0; sxi < sx; sxi++) {
                    for (int syi = 0; syi < sy; syi++) {
                        for (int szi = 0; szi < sz; szi++) {
                            net.minecraft.block.state.IBlockState bs =
                                    rocket.storage.getBlockState(new BlockPos(sxi, syi, szi));
                            if (bs.getBlock() instanceof dev.stannismod.stellurgy.api.IFuelTank) {
                                fuelTankCount++;
                            }
                            if (bs.getBlock()
                                    == dev.stannismod.stellurgy.api.StellurgyBlocks.blockAdvancedFlightComputer) {
                                advancedFlightComputerPresent = true;
                            }
                        }
                    }
                }
                info.put("fuelTankCount", fuelTankCount);
                // Whether an Advanced Flight Computer rode along in the built rocket
                // — proves the tier-2 block was captured into the tier-1 fallback
                // build (Valkyrien Skies absent), i.e. the block is inert, not a gate.
                info.put("advancedFlightComputerPresent", advancedFlightComputerPresent);
                // Guidance-computer slot: present iff the storage chunk has a
                // TileGuidanceComputer AND its slot 0 (the chip slot) is non-empty.
                dev.stannismod.stellurgy.tile.TileGuidanceComputer gc =
                        rocket.storage.getGuidanceComputer();
                boolean gcPresent = gc != null;
                boolean chipPresent = gcPresent && !gc.getStackInSlot(0).isEmpty();
                info.put("guidanceComputerPresent", gcPresent);
                info.put("guidanceComputerSlotOccupied", chipPresent);
            } else {
                info.put("storageChunkSize", -1);
                info.put("fuelTankCount", -1);
                info.put("advancedFlightComputerPresent", false);
                info.put("guidanceComputerPresent", false);
                info.put("guidanceComputerSlotOccupied", false);
            }
            // Component counts from StatsRocket (cached during scan).
            info.put("seatCount", rocket.stats.getNumPassengerSeats());
            info.put("engineCount", rocket.stats.getEngineLocations().size());
            // Fuel snapshot per fuel type — using the public StatsRocket API.
            Map<String, Object> fuel = new LinkedHashMap<>();
            for (FuelRegistry.FuelType type : FuelRegistry.FuelType.values()) {
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("amount", rocket.stats.getFuelAmount(type));
                entry.put("capacity", rocket.stats.getFuelCapacity(type));
                fuel.put(type.name(), entry);
            }
            info.put("fuel", fuel);
            info.put("fuelFluid", rocket.stats.getFuelFluid());
            info.put("oxidizerFluid", rocket.stats.getOxidizerFluid());
            info.put("workingFluid", rocket.stats.getWorkingFluid());
            info.put("exhaustVelocity", rocket.stats.getExhaustVelocity().orElse(-1));
            info.put("mass_kg", rocket.stats.getMass());
            info.put("corePowerW", rocket.stats.getCoreThermalPower());
            // Every nuclear core aboard, in STORAGE coordinates: what its slot holds, the burn-up of that
            // element and the power the core delivers now — read in the same reply as the stats' power
            // and thrust, so a scenario judges a burn-out on one read of one rocket.
            java.util.List<Map<String, Object>> cores = new java.util.ArrayList<>();
            if (rocket.storage != null) {
                for (TileEntity te : rocket.storage.getTileEntityList()) {
                    if (!(te instanceof dev.stannismod.stellurgy.tile.TileNuclearCore)) {
                        continue;
                    }
                    BlockPos at = te.getPos();
                    net.minecraft.item.ItemStack held =
                            ((dev.stannismod.stellurgy.tile.TileNuclearCore) te).fuel().getStackInSlot(0);
                    net.minecraft.block.Block coreBlock = rocket.storage.getBlockState(at).getBlock();
                    Map<String, Object> core = new LinkedHashMap<>();
                    core.put("x", at.getX());
                    core.put("y", at.getY());
                    core.put("z", at.getZ());
                    // absence is the empty string: an empty slot holds no item to name.
                    core.put("item", held.isEmpty() ? "" : String.valueOf(held.getItem().getRegistryName()));
                    core.put("burnupJ", dev.stannismod.stellurgy.item.ItemNuclearFuelElement.burnup(held));
                    core.put("powerW", coreBlock instanceof dev.stannismod.stellurgy.api.IRocketNuclearCore
                            ? ((dev.stannismod.stellurgy.api.IRocketNuclearCore) coreBlock)
                                    .getThermalPower(rocket.storage, at)
                            : -1);
                    cores.add(core);
                }
            }
            info.put("cores", cores);
            info.put("thrust", rocket.stats.getThrust());
            info.put("dry_mass_kg", rocket.stats.getDryMass());
            info.put("wet_mass_kg", rocket.stats.getMass());
            info.put("fuelFluid", rocket.stats.getFuelFluid());
            info.put("oxidizerFluid", rocket.stats.getOxidizerFluid());
            info.put("workingFluid", rocket.stats.getWorkingFluid());
            info.put("breakingProb", rocket.storage.getBreakingProbability());
            // expose stats fields that aggregate per-block
            // contributions during scanRocket. drillingPower sums every
            // IMiningDrill.getMiningSpeed(); thrust above already reflects
            // nuclear-engine cohesion (thrust > 0 iff at least one nuclear
            // core is placed directly above a nuclear motor / core stack).
            info.put("drillingPower", rocket.stats.getDrillingPower());
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        if ("storage-inventory".equalsIgnoreCase(args[0]) && args.length >= 2) {
            // rocket storage-inventory <entityId> — flat dump of every item
            // stack across every IInventory tile inside the rocket's storage
            // chunk. Used by loader/unloader tests to verify the
            // transfer ended up in the rocket's cargo hatches.
            int entityId = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            EntityRocket rocket = findRocket(server, entityId);
            if (rocket == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket not found\",\"entityId\":" + entityId + "}");
                return;
            }
            if (rocket.storage == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket has no storage\",\"entityId\":" + entityId + "}");
                return;
            }
            StringBuilder builder = new StringBuilder("{\"entityId\":")
                    .append(entityId).append(",\"items\":[");
            boolean first = true;
            int tileCount = 0;
            for (TileEntity te : rocket.storage.getInventoryTiles()) {
                tileCount++;
                if (!(te instanceof net.minecraft.inventory.IInventory)) continue;
                net.minecraft.inventory.IInventory inv = (net.minecraft.inventory.IInventory) te;
                for (int i = 0; i < inv.getSizeInventory(); i++) {
                    net.minecraft.item.ItemStack s = inv.getStackInSlot(i);
                    if (s.isEmpty()) continue;
                    if (!first) builder.append(',');
                    first = false;
                    ResourceLocation rn = s.getItem().getRegistryName();
                    builder.append("{\"slot\":").append(i)
                            .append(",\"item\":\"").append(rn == null ? "null" : rn.toString())
                            .append("\",\"count\":").append(s.getCount()).append('}');
                }
            }
            builder.append("],\"inventoryTileCount\":").append(tileCount).append('}');
            ProbeShared.send(sender, builder.toString());
            return;
        }
        if ("storage-fluid".equalsIgnoreCase(args[0]) && args.length >= 2) {
            // rocket storage-fluid <entityId> — flat dump of every fluid
            // stack across every fluid-handler tile inside storage. Used by
            // fluid loader/unloader tests.
            int entityId = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            EntityRocket rocket = findRocket(server, entityId);
            if (rocket == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket not found\",\"entityId\":" + entityId + "}");
                return;
            }
            if (rocket.storage == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket has no storage\",\"entityId\":" + entityId + "}");
                return;
            }
            StringBuilder builder = new StringBuilder("{\"entityId\":")
                    .append(entityId).append(",\"tanks\":[");
            boolean first = true;
            int totalAmount = 0;
            for (TileEntity te : rocket.storage.getFluidTiles()) {
                net.minecraftforge.fluids.capability.IFluidHandler h =
                        te.getCapability(net.minecraftforge.fluids.capability.CapabilityFluidHandler
                                .FLUID_HANDLER_CAPABILITY, null);
                if (h == null) continue;
                for (net.minecraftforge.fluids.capability.IFluidTankProperties p : h.getTankProperties()) {
                    if (!first) builder.append(',');
                    first = false;
                    net.minecraftforge.fluids.FluidStack contents = p.getContents();
                    builder.append("{\"capacity\":").append(p.getCapacity());
                    if (contents == null || contents.amount == 0) {
                        builder.append(",\"fluid\":null,\"amount\":0}");
                    } else {
                        builder.append(",\"fluid\":\"").append(ProbeShared.escapeJson(contents.getFluid().getName()))
                                .append("\",\"amount\":").append(contents.amount).append('}');
                        totalAmount += contents.amount;
                    }
                }
            }
            builder.append("],\"totalAmount\":").append(totalAmount).append('}');
            ProbeShared.send(sender, builder.toString());
            return;
        }
        if ("storage-fluid-fill".equalsIgnoreCase(args[0]) && args.length >= 4) {
            // /stellurgytest rocket storage-fluid-fill <entityId> <fluidName> <amount>
            //
            // iterate the rocket's StorageChunk.getFluidTiles
            // and fill each one with up to <amount> mB of <fluidName> via
            // the FLUID_HANDLER_CAPABILITY. Returns the total amount
            // actually filled across all tiles + per-tile count.
            //
            // The storage chunk's tiles live in a detached WorldDummy
            // (not addressable via world coords), so `fluid inject` can't
            // reach them. This probe is the equivalent of running the
            // mission-gas fill loop manually without spawning a mission.
            int entityId = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            String fluidName = args[2];
            int amount = ProbeShared.parseIntOr(args[3], 0);
            EntityRocket rocket = findRocket(server, entityId);
            if (rocket == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket not found\",\"entityId\":" + entityId + "}");
                return;
            }
            if (rocket.storage == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket has no storage\",\"entityId\":" + entityId + "}");
                return;
            }
            net.minecraftforge.fluids.Fluid fluid =
                    net.minecraftforge.fluids.FluidRegistry.getFluid(fluidName);
            if (fluid == null) {
                ProbeShared.send(sender, "{\"error\":\"fluid not registered\",\"name\":\""
                        + ProbeShared.escapeJson(fluidName) + "\"}");
                return;
            }
            int totalFilled = 0;
            int tilesWithCapability = 0;
            for (TileEntity te : rocket.storage.getFluidTiles()) {
                net.minecraftforge.fluids.capability.IFluidHandler h =
                        te.getCapability(net.minecraftforge.fluids.capability.CapabilityFluidHandler
                                .FLUID_HANDLER_CAPABILITY, null);
                if (h == null) continue;
                tilesWithCapability++;
                totalFilled += h.fill(new net.minecraftforge.fluids.FluidStack(fluid, amount), true);
            }
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + entityId
                    + ",\"tilesWithCapability\":" + tilesWithCapability
                    + ",\"totalFilled\":" + totalFilled + "}");
            return;
        }
        if ("storage-item-remove".equals(args[0]) && args.length == 4) {
            EntityRocket rocket = findRocket(server, Integer.parseInt(args[1]));
            net.minecraft.item.Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(args[2]));
            if (rocket == null || rocket.storage == null || item == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket storage and registered item are required\"}");
                return;
            }
            int requested = Integer.parseInt(args[3]);
            if (requested < 0) {
                ProbeShared.send(sender, "{\"error\":\"removal amount must be nonnegative\"}");
                return;
            }
            int removed = 0;
            for (TileEntity tile : rocket.storage.getInventoryTiles()) {
                if (tile instanceof dev.stannismod.stellurgy.tile.TileGuidanceComputer
                        || tile instanceof dev.stannismod.stellurgy.tile.hatch.TileSatelliteHatch
                        || !(tile instanceof net.minecraft.inventory.IInventory)) continue;
                net.minecraft.inventory.IInventory inventory = (net.minecraft.inventory.IInventory) tile;
                for (int slot = 0; slot < inventory.getSizeInventory() && removed < requested; slot++) {
                    net.minecraft.item.ItemStack stack = inventory.getStackInSlot(slot);
                    if (!stack.isEmpty() && stack.getItem() == item) {
                        removed += inventory.decrStackSize(slot, requested - removed).getCount();
                    }
                }
                tile.markDirty();
            }
            ProbeShared.send(sender, "{\"ok\":true,\"removed\":" + removed + "}");
            return;
        }
        if ("storage-item-fill".equalsIgnoreCase(args[0]) && args.length >= 4) {
            // mirror of `storage-fluid-fill` for items.
            // Iterates rocket.storage.getInventoryTiles() and inserts up to
            // <count> items of <itemRegistryName> into the first slot that
            // accepts them, via ITEM_HANDLER_CAPABILITY (UP facing, matching
            // the TileRocketUnloader.update() scan direction) or via
            // IInventory.setInventorySlotContents as fallback. Returns the
            // total items actually placed across all tiles + per-tile count.
            int entityId = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            String itemId = args[2];
            int count = ProbeShared.parseIntOr(args[3], 0);
            EntityRocket rocket = findRocket(server, entityId);
            if (rocket == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket not found\",\"entityId\":" + entityId + "}");
                return;
            }
            if (rocket.storage == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket has no storage\",\"entityId\":" + entityId + "}");
                return;
            }
            net.minecraft.item.Item item =
                    ForgeRegistries.ITEMS.getValue(new ResourceLocation(itemId));
            if (item == null) {
                ProbeShared.send(sender, "{\"error\":\"unknown item id\",\"id\":\""
                        + ProbeShared.escapeJson(itemId) + "\"}");
                return;
            }
            int totalPlaced = 0;
            int tilesWithCapability = 0;
            int remaining = count;
            for (TileEntity te : rocket.storage.getInventoryTiles()) {
                if (remaining <= 0) break;
                // Match production iteration semantics:
                // TileRocketLoader.update / TileRocketUnloader.update both skip
                // TileGuidanceComputer explicitly ("if(tile instanceof
                // TileGuidanceComputer) continue;"). Mirror that filter here
                // so tests pre-loading rocket cargo land in the same tiles the
                // loaders/unloaders actually iterate.
                if (te instanceof dev.stannismod.stellurgy.tile.TileGuidanceComputer) {
                    continue;
                }
                // PREFER IInventory cast — that's the path TileRocketLoader /
                // TileRocketUnloader.update() actually iterates. Writing via
                // the Forge ITEM_HANDLER wrapper (SidedInvWrapper for chests)
                // hits the same backing store, but the IInventory path also
                // calls markDirty + leaves the chest's "loot table" lazy-load
                // intact for vanilla TileEntityChest.
                if (te instanceof net.minecraft.inventory.IInventory) {
                    net.minecraft.inventory.IInventory inv =
                            (net.minecraft.inventory.IInventory) te;
                    tilesWithCapability++;
                    for (int i = 0; i < inv.getSizeInventory() && remaining > 0; i++) {
                        if (inv.getStackInSlot(i).isEmpty()) {
                            int put = Math.min(remaining, item.getItemStackLimit(
                                    new net.minecraft.item.ItemStack(item)));
                            inv.setInventorySlotContents(i,
                                    new net.minecraft.item.ItemStack(item, put));
                            totalPlaced += put;
                            remaining -= put;
                        }
                    }
                    inv.markDirty();
                } else if (te.hasCapability(net.minecraftforge.items.CapabilityItemHandler
                        .ITEM_HANDLER_CAPABILITY, net.minecraft.util.EnumFacing.UP)) {
                    net.minecraftforge.items.IItemHandler h =
                            te.getCapability(net.minecraftforge.items.CapabilityItemHandler
                                    .ITEM_HANDLER_CAPABILITY, net.minecraft.util.EnumFacing.UP);
                    if (h == null) continue;
                    tilesWithCapability++;
                    net.minecraft.item.ItemStack stack =
                            new net.minecraft.item.ItemStack(item, remaining);
                    for (int i = 0; i < h.getSlots() && remaining > 0; i++) {
                        net.minecraft.item.ItemStack leftover = h.insertItem(i, stack, false);
                        int placed = stack.getCount() - leftover.getCount();
                        totalPlaced += placed;
                        remaining -= placed;
                        stack = leftover;
                        if (stack.isEmpty()) break;
                    }
                }
            }
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + entityId
                    + ",\"tilesWithCapability\":" + tilesWithCapability
                    + ",\"totalPlaced\":" + totalPlaced
                    + ",\"remaining\":" + remaining + "}");
            return;
        }
        if ("find-by-uuid".equalsIgnoreCase(args[0]) && args.length >= 2) {
            // find a rocket by its persistent UUID across all
            // loaded dimensions. Needed after EntityRocket.changeDimension()
            // because that respawns the entity in the destination world with
            // a NEW entityId, but UUID is preserved (Forge Entity contract).
            java.util.UUID uuid;
            try {
                uuid = java.util.UUID.fromString(args[1]);
            } catch (IllegalArgumentException e) {
                ProbeShared.send(sender, "{\"error\":\"invalid uuid\",\"raw\":\"" + ProbeShared.escapeJson(args[1]) + "\"}");
                return;
            }
            // Prefer the LIVE copy. Forge's Entity.changeDimension leaves
            // the source-dim entity in the old world's tracking map until
            // the next collect-dead tick (isDead=true). A naive iteration
            // could return that stale copy and report the old entityId
            // even though the rocket has already transitioned. Two-pass:
            // first look for a non-dead match, then fall back to ANY match.
            Entity liveMatch = null;
            Entity anyMatch = null;
            int liveDim = 0;
            int anyDim = 0;
            for (WorldServer world : server.worlds) {
                Entity ent = world.getEntityFromUuid(uuid);
                if (ent instanceof EntityRocket) {
                    if (!ent.isDead && liveMatch == null) {
                        liveMatch = ent;
                        liveDim = world.provider.getDimension();
                    } else if (anyMatch == null) {
                        anyMatch = ent;
                        anyDim = world.provider.getDimension();
                    }
                }
            }
            Entity ent = liveMatch != null ? liveMatch : anyMatch;
            int dimResult = liveMatch != null ? liveDim : anyDim;
            if (ent instanceof EntityRocket) {
                EntityRocket r = (EntityRocket) ent;
                int sx = r.storage == null ? -1 : r.storage.getSizeX();
                int sy = r.storage == null ? -1 : r.storage.getSizeY();
                int sz = r.storage == null ? -1 : r.storage.getSizeZ();
                int engineCount = r.storage == null ? -1
                        : r.stats.getEngineLocations().size();
                ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + ent.getEntityId()
                        + ",\"uuid\":\"" + r.getPersistentID().toString() + "\""
                        + ",\"dim\":" + dimResult
                        + ",\"posX\":" + ent.posX
                        + ",\"posY\":" + ent.posY
                        + ",\"posZ\":" + ent.posZ
                        + ",\"isDead\":" + ent.isDead
                        + ",\"isInFlight\":" + r.isInFlight()
                        + ",\"isInOrbit\":" + r.isInOrbit()
                        + ",\"storageSizeX\":" + sx
                        + ",\"storageSizeY\":" + sy
                        + ",\"storageSizeZ\":" + sz
                        + ",\"engineCount\":" + engineCount + "}");
                return;
            }
            ProbeShared.send(sender, "{\"error\":\"rocket not found by uuid\",\"uuid\":\""
                    + uuid + "\"}");
            return;
        }
        if ("force-dest-dim".equalsIgnoreCase(args[0]) && args.length >= 3) {
            // directly mutate EntityRocket.destinationDimId
            // via reflection, bypassing launch()'s canTravelTo validation.
            // Required for the invalid-dim test — we need a rocket with a
            // bogus destination so onOrbitReached -> reachSpaceManned ->
            // changeDimension hits the !canTravelTo guard at line 1943.
            int entityId = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int dimId = ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE);
            EntityRocket rocket = findRocket(server, entityId);
            if (rocket == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket not found\",\"entityId\":" + entityId + "}");
                return;
            }
            try {
                java.lang.reflect.Field f = EntityRocket.class.getDeclaredField("destinationDimId");
                f.setAccessible(true);
                f.setInt(rocket, dimId);
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"reflection failed: " + ProbeShared.escapeJson(e.getMessage()) + "\"}");
                return;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + entityId
                    + ",\"destinationDim\":" + ProbeShared.reflectInt(rocket, "destinationDimId") + "}");
            return;
        }
        if ("tick".equalsIgnoreCase(args[0]) && args.length >= 2) {
            // directly call EntityRocket.onUpdate N times.
            // The headless test server only ticks chunks that hold a player;
            // without a chunk anchor the rocket entity sits frozen. Calling
            // onUpdate() explicitly drives the descent-timer gate, motion
            // integration, and the landed-on-ground / orbit-reached checks.
            // Optional 2nd arg = N (default 1).
            int entityId = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int times = args.length >= 3 ? Math.max(1, ProbeShared.parseIntOr(args[2], 1)) : 1;
            EntityRocket rocket = findRocket(server, entityId);
            if (rocket == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket not found\",\"entityId\":" + entityId + "}");
                return;
            }
            try {
                for (int i = 0; i < times; i++) {
                    if (rocket.isDead) break;
                    rocket.onUpdate();
                }
            } catch (RuntimeException e) {
                ProbeShared.send(sender, "{\"error\":\"onUpdate threw: "
                        + ProbeShared.escapeJson(e.getClass().getSimpleName() + ": " + e.getMessage()) + "\"}");
                return;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + entityId + ",\"ticks\":" + times
                    + ",\"isDead\":" + rocket.isDead
                    + ",\"isInFlight\":" + (rocket.isDead ? false : rocket.isInFlight())
                    + ",\"isInOrbit\":" + (rocket.isDead ? false : rocket.isInOrbit())
                    + ",\"ticksExisted\":" + (rocket.isDead ? -1 : rocket.ticksExisted)
                    + ",\"posY\":" + (rocket.isDead ? Double.NaN : rocket.posY) + "}");
            return;
        }
        if ("set-state".equalsIgnoreCase(args[0]) && args.length >= 2) {
            // direct state mutation. Accepts key=value pairs:
            //   orbit=true|false   -> setInOrbit
            //   flight=true|false  -> setInFlight
            //   ticksExisted=<n>   -> set rocket.ticksExisted directly
            //   posY=<n>           -> setPosition(posX, posY, posZ)
            //   motionY=<n>        -> rocket.motionY = n
            int entityId = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            EntityRocket rocket = findRocket(server, entityId);
            if (rocket == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket not found\",\"entityId\":" + entityId + "}");
                return;
            }
            for (int i = 2; i < args.length; i++) {
                String kv = args[i];
                int eq = kv.indexOf('=');
                if (eq <= 0) continue;
                String k = kv.substring(0, eq);
                String v = kv.substring(eq + 1);
                try {
                    switch (k) {
                        case "orbit":
                            rocket.setInOrbit(Boolean.parseBoolean(v));
                            break;
                        case "flight":
                            rocket.setInFlight(Boolean.parseBoolean(v));
                            break;
                        case "ticksExisted":
                            java.lang.reflect.Field tf = Entity.class.getDeclaredField("ticksExisted");
                            tf.setAccessible(true);
                            tf.setInt(rocket, Integer.parseInt(v));
                            break;
                        case "posY":
                            rocket.setPosition(rocket.posX, Double.parseDouble(v), rocket.posZ);
                            break;
                        case "motionY":
                            rocket.motionY = Double.parseDouble(v);
                            break;
                        default:
                            ProbeShared.send(sender, "{\"error\":\"unknown set-state key\",\"key\":\"" + k + "\"}");
                            return;
                    }
                } catch (ReflectiveOperationException | NumberFormatException e) {
                    ProbeShared.send(sender, "{\"error\":\"set-state failed: " + ProbeShared.escapeJson(e.getMessage()) + "\"}");
                    return;
                }
            }
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + entityId
                    + ",\"isInFlight\":" + rocket.isInFlight()
                    + ",\"isInOrbit\":" + rocket.isInOrbit()
                    + ",\"ticksExisted\":" + rocket.ticksExisted
                    + ",\"posY\":" + rocket.posY
                    + ",\"motionY\":" + rocket.motionY + "}");
            return;
        }
        if ("receive-flight-mode".equals(args[0]) && args.length == 3) {
            EntityRocket rocket = findRocket(server, Integer.parseInt(args[1]));
            if (rocket == null) throw new IllegalArgumentException("rocket not found: " + args[1]);
            if (probe.fakePlayer == null || probe.fakePlayer.world != rocket.world || probe.fakePlayer.connection == null)
                throw new IllegalStateException("a connected headless sender in the rocket's world is required");
            dev.stannismod.stellurgy.api.RocketFlightMode selected =
                    dev.stannismod.stellurgy.api.RocketFlightMode.valueOf(args[2]);
            net.minecraft.nbt.NBTTagCompound payload = new net.minecraft.nbt.NBTTagCompound();
            payload.setString("flightMode", selected.name());
            // Mechanics entry: the entity owns passenger authorization; PacketEntity's visibility
            // gate is a separate mechanic and cannot stage a visible connectionless bystander.
            rocket.useNetworkData(probe.fakePlayer, net.minecraftforge.fml.relauncher.Side.SERVER,
                    (byte) EntityRocket.PacketType.SET_FLIGHT_MODE.ordinal(), payload);
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + rocket.getEntityId() + "}");
            return;
        }
        if ("toggle-rcs".equalsIgnoreCase(args[0]) && args.length >= 2) {
            // Drive the (deprecated) TOGGLE_RCS server path directly, bypassing
            // the passenger-packet requirement the R keybind imposes, so the
            // deprecation contract — toggleRCS no longer flips RCS_MODE — is
            // actually pinnable. Emits rcs state before/after the call.
            int entityId = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            EntityRocket rocket = findRocket(server, entityId);
            if (rocket == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket not found\",\"entityId\":" + entityId + "}");
                return;
            }
            boolean before = rocket.getRCS();
            rocket.toggleRCS();
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + entityId
                    + ",\"rcsBefore\":" + before
                    + ",\"rcsAfter\":" + rocket.getRCS() + "}");
            return;
        }
        if ("legacy-rcs-input".equals(args[0]) && args.length == 3) {
            EntityRocket rocket = findRocket(server, Integer.parseInt(args[1]));
            if (rocket == null) throw new IllegalArgumentException("No live rocket " + args[1]);
            if (!"true".equals(args[2]) && !"false".equals(args[2]))
                throw new IllegalArgumentException("Legacy RCS input must explicitly be true or false");
            boolean selected = Boolean.parseBoolean(args[2]);
            // Supply one named legacy save input through the native entity loader. The scenario
            // exercises toggleRCS afterwards; it does not claim this fixture is a persistence test.
            net.minecraft.nbt.NBTTagCompound saved = new net.minecraft.nbt.NBTTagCompound();
            rocket.writeToNBT(saved);
            saved.setBoolean("rcs_mode", selected);
            rocket.readFromNBT(saved);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("entityId", rocket.getEntityId());
            out.put("rcs", rocket.getRCS());
            ProbeShared.send(sender, ProbeShared.jsonMap(out));
            return;
        }
        if ("ff-prepare-launch".equalsIgnoreCase(args[0]) && args.length >= 2) {
            // Drives EntityRocket.prepareLaunch() server-side — the same entry a
            // redstone monitoring station uses — so a test can pin the Free
            // Flight launch gate: a fuel-less / underpowered FF craft must NOT
            // enter flight, else it strands in a thrustless on-pad dead-state.
            int entityId = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            EntityRocket rocket = findRocket(server, entityId);
            if (rocket == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket not found\",\"entityId\":" + entityId + "}");
                return;
            }
            rocket.prepareLaunch();
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + entityId
                    + ",\"isFreeFlight\":" + rocket.isFreeFlight()
                    + ",\"isInFlight\":" + rocket.isInFlight() + "}");
            return;
        }
        if ("explode".equalsIgnoreCase(args[0]) && args.length >= 2) {
            // invoke production EntityRocket.explode.
            // The current production code calls explode() from launch() iff
            // partsWearSystem && storage.shouldBreak(). Tests pin: the
            // method sets the entity dead.
            int entityId = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            EntityRocket rocket = findRocket(server, entityId);
            if (rocket == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket not found\",\"entityId\":" + entityId + "}");
                return;
            }
            try {
                rocket.explode();
            } catch (RuntimeException e) {
                ProbeShared.send(sender, "{\"error\":\"explode threw: "
                        + ProbeShared.escapeJson(e.getClass().getSimpleName() + ": " + e.getMessage()) + "\"}");
                return;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + entityId + ",\"isDead\":" + rocket.isDead + "}");
            return;
        }
        if ("drain-fuel".equalsIgnoreCase(args[0]) && args.length >= 2) {
            // zero out every fuel type on the rocket.
            // Companion to the (already existing) rocket fuel probe which
            // reads amounts; this is the write side.
            int entityId = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            EntityRocket rocket = findRocket(server, entityId);
            if (rocket == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket not found\",\"entityId\":" + entityId + "}");
                return;
            }
            for (dev.stannismod.stellurgy.api.fuel.FuelRegistry.FuelType ft :
                    dev.stannismod.stellurgy.api.fuel.FuelRegistry.FuelType.values()) {
                rocket.setFuelAmount(ft, 0);
            }
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + entityId + "}");
            return;
        }
        if ("event-counts-full".equalsIgnoreCase(args[0])) {
            // extended counter dump including landed + deOrbiting.
            probe.rocketEvents.ensureRegistered();
            ProbeShared.send(sender, "{\"launch\":" + probe.rocketEvents.launchCount
                    + ",\"preLaunch\":" + probe.rocketEvents.preLaunchCount
                    + ",\"orbitReached\":" + probe.rocketEvents.orbitReachedCount
                    + ",\"dismantle\":" + probe.rocketEvents.dismantleCount
                    + ",\"landed\":" + probe.rocketEvents.landedCount
                    + ",\"deOrbiting\":" + probe.rocketEvents.deOrbitingCount + "}");
            return;
        }
        if ("set-flight-mode".equalsIgnoreCase(args[0]) && args.length >= 3) {
            // /stellurgytest rocket set-flight-mode <entityId> <CLASSIC_LAUNCH|FREE_FLIGHT>
            int entityId = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            EntityRocket rocket = findRocket(server, entityId);
            if (rocket == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket not found\",\"entityId\":" + entityId + "}");
                return;
            }
            dev.stannismod.stellurgy.api.RocketFlightMode mode = null;
            for (dev.stannismod.stellurgy.api.RocketFlightMode m :
                    dev.stannismod.stellurgy.api.RocketFlightMode.values()) {
                if (m.name().equalsIgnoreCase(args[2])) {
                    mode = m;
                    break;
                }
            }
            if (mode == null) {
                ProbeShared.send(sender, "{\"error\":\"unknown mode\",\"value\":\"" + args[2] + "\"}");
                return;
            }
            rocket.setFlightMode(mode);
            // Mirror the real SET_FLIGHT_MODE server handler: broadcast to tracking
            // clients so the client-side flightMode field updates (otherwise a real
            // client / test bot would still see CLASSIC and its FF input gate would
            // never open).
            dev.stannismod.stellurgy.libvulpes.network.PacketHandler.sendToPlayersTrackingEntity(
                    new dev.stannismod.stellurgy.libvulpes.network.PacketEntity(
                            rocket, (byte) EntityRocket.PacketType.SET_FLIGHT_MODE.ordinal()),
                    rocket);
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + entityId + ",\"flightMode\":\""
                    + mode.name() + "\"}");
            return;
        }
        if ("free-flight-input".equalsIgnoreCase(args[0]) && args.length >= 7) {
            // /stellurgytest rocket free-flight-input <id> <fwd> <vert> <yaw> <pitch> <brake> [cut=0|1] [strafe]
            int entityId = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            EntityRocket rocket = findRocket(server, entityId);
            if (rocket == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket not found\",\"entityId\":" + entityId + "}");
                return;
            }
            float fwd, vert, yaw, pitch, brake, strafe = 0f, roll = 0f;
            try {
                fwd = Float.parseFloat(args[2]);
                vert = Float.parseFloat(args[3]);
                yaw = Float.parseFloat(args[4]);
                pitch = Float.parseFloat(args[5]);
                brake = Float.parseFloat(args[6]);
                // Strafe / roll are trailing optional args so legacy 5-number
                // calls (fwd vert yaw pitch brake [cut]) keep working.
                if (args.length >= 9) strafe = Float.parseFloat(args[8]);
                if (args.length >= 10) roll = Float.parseFloat(args[9]);
            } catch (NumberFormatException ex) {
                ProbeShared.send(sender, "{\"error\":\"bad float input\",\"msg\":\"" + ex.getMessage() + "\"}");
                return;
            }
            boolean cut = args.length >= 8 && !"0".equals(args[7]) && !"false".equalsIgnoreCase(args[7]);
            dev.stannismod.stellurgy.api.FreeFlightInput input =
                    new dev.stannismod.stellurgy.api.FreeFlightInput(fwd, vert, strafe, yaw, pitch, roll, brake, cut);
            rocket.applyFreeFlightInput(input);
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + entityId
                    + ",\"applied\":" + (rocket.isFreeFlight() ? "true" : "false")
                    + ",\"fwd\":" + input.throttleForward
                    + ",\"vert\":" + input.throttleVertical
                    + ",\"strafe\":" + input.strafeInput
                    + ",\"yaw\":" + input.yawInput
                    + ",\"pitch\":" + input.pitchInput
                    + ",\"roll\":" + input.rollInput
                    + ",\"brake\":" + input.brakeInput
                    + ",\"cut\":" + input.cutActive + "}");
            return;
        }
        if ("set-flight-assist".equalsIgnoreCase(args[0]) && args.length >= 3) {
            // /stellurgytest rocket set-flight-assist <id> on|off
            int entityId = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            EntityRocket rocket = findRocket(server, entityId);
            if (rocket == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket not found\",\"entityId\":" + entityId + "}");
                return;
            }
            boolean on;
            if ("on".equalsIgnoreCase(args[2]) || "true".equalsIgnoreCase(args[2]) || "1".equals(args[2])) on = true;
            else if ("off".equalsIgnoreCase(args[2]) || "false".equalsIgnoreCase(args[2]) || "0".equals(args[2]))
                on = false;
            else {
                ProbeShared.send(sender, "{\"error\":\"bad value — expected on|off\",\"value\":\"" + args[2] + "\"}");
                return;
            }
            rocket.setFlightAssistOn(on);
            // Mirror the SET_FLIGHT_ASSIST packet handler: replicate the new
            // state to tracking clients, otherwise their HUD keeps the old FA
            // label (the probe used to flip the server field silently).
            dev.stannismod.stellurgy.libvulpes.network.PacketHandler.sendToPlayersTrackingEntity(
                    new dev.stannismod.stellurgy.libvulpes.network.PacketEntity(rocket,
                            (byte) EntityRocket.PacketType.SET_FLIGHT_ASSIST.ordinal()), rocket);
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + entityId
                    + ",\"flightAssistOn\":" + rocket.isFlightAssistOn() + "}");
            return;
        }
        if ("free-flight-tick".equalsIgnoreCase(args[0]) && args.length >= 2) {
            // /stellurgytest rocket free-flight-tick <id> [n] — invoke tickFreeFlight n times.
            int entityId = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            EntityRocket rocket = findRocket(server, entityId);
            if (rocket == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket not found\",\"entityId\":" + entityId + "}");
                return;
            }
            int n = args.length >= 3 ? ProbeShared.parseIntOr(args[2], 1) : 1;
            if (n < 1) n = 1;
            if (n > 200) n = 200;
            for (int i = 0; i < n; i++) rocket.tickFreeFlight();
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + entityId + ",\"ticks\":" + n
                    + ",\"motionX\":" + rocket.motionX
                    + ",\"motionY\":" + rocket.motionY
                    + ",\"motionZ\":" + rocket.motionZ
                    + ",\"isInFlight\":" + rocket.isInFlight() + "}");
            return;
        }
        if ("fill-fuel".equalsIgnoreCase(args[0]) && args.length >= 2) {
            // /stellurgytest rocket fill-fuel <id> — fill every fuel tank to capacity
            // WITHOUT starting anything. Lets engine-start tests exercise the
            // real ENGINE_START validation (which honestly rejects an empty
            // rocket) instead of piggybacking on start-free-flight's auto-fill.
            int entityId = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            EntityRocket rocket = findRocket(server, entityId);
            if (rocket == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket not found\",\"entityId\":" + entityId + "}");
                return;
            }
            for (dev.stannismod.stellurgy.api.fuel.FuelRegistry.FuelType type :
                    dev.stannismod.stellurgy.api.fuel.FuelRegistry.FuelType.values()) {
                int cap = rocket.stats.getFuelCapacity(type);
                if (cap > 0) rocket.setFuelAmount(type, cap);
            }
            rocket.stats.nameUnnamedTanks();
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + entityId + ",\"fuelFilled\":true}");
            return;
        }
        if ("start-free-flight".equalsIgnoreCase(args[0]) && args.length >= 2) {
            // /stellurgytest rocket start-free-flight <id> [fuelFill] — server-only bypass;
            // sets isInFlight=true without classic countdown. Bails harmlessly if
            // mode != FREE_FLIGHT. fuelFill defaults to true so tests don't need a
            // separate fuel-loading step.
            int entityId = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            boolean fuelFill = args.length >= 3 ? Boolean.parseBoolean(args[2]) : true;
            EntityRocket rocket = findRocket(server, entityId);
            if (rocket == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket not found\",\"entityId\":" + entityId + "}");
                return;
            }
            if (!rocket.isFreeFlight()) {
                ProbeShared.send(sender, "{\"error\":\"rocket not in FREE_FLIGHT\",\"flightMode\":\""
                        + rocket.getFlightMode().name() + "\"}");
                return;
            }
            if (fuelFill) {
                for (dev.stannismod.stellurgy.api.fuel.FuelRegistry.FuelType type :
                        dev.stannismod.stellurgy.api.fuel.FuelRegistry.FuelType.values()) {
                    int cap = rocket.stats.getFuelCapacity(type);
                    if (cap > 0) rocket.setFuelAmount(type, cap);
                }
                rocket.stats.nameUnnamedTanks();
            }
            rocket.startFreeFlight();
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + entityId
                    + ",\"isInFlight\":" + rocket.isInFlight()
                    + ",\"fuelFilled\":" + fuelFill + "}");
            return;
        }
        if ("strip-guidance".equalsIgnoreCase(args[0]) && args.length >= 2) {
            // /stellurgytest rocket strip-guidance <entityId> — remove every
            // TileGuidanceComputer from the rocket's StorageChunk so
            // storage.getGuidanceComputer() returns null. Reproduces the
            // runtime state of a satellite-only rocket (which legitimately has
            // no guidance computer) for the SENDPLANETDATA null-deref repro.
            int entityId = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            EntityRocket rocket = findRocket(server, entityId);
            if (rocket == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket not found\",\"entityId\":" + entityId + "}");
                return;
            }
            if (rocket.storage == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket has null storage chunk\",\"entityId\":" + entityId + "}");
                return;
            }
            int removed = stripGuidanceComputers(rocket.storage);
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + entityId + ",\"removed\":" + removed
                    + ",\"hasGuidanceComputer\":" + (rocket.storage.getGuidanceComputer() != null) + "}");
            return;
        }
        if ("send-planet-data".equalsIgnoreCase(args[0]) && args.length >= 2) {
            // /stellurgytest rocket send-planet-data <entityId> [selection]
            //
            // Repro for the SENDPLANETDATA finding (Bug A): drive the REAL
            // server-side EntityRocket.useNetworkData for a SENDPLANETDATA
            // packet. The handler dereferences storage.getGuidanceComputer()
            // with no null guard, so a guidance-computer-less rocket (see
            // strip-guidance) NPEs. Reported as {"thrown":"<SimpleName|null>"}.
            //
            // The packet is the headless test player's (player ensure-fake), because
            // the rocket refuses a client packet from nobody before the handler runs;
            // the caller stands him within the rocket's screen range, and `senderDistance`
            // reports how far he was, so the arrangement can be checked.
            int entityId = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int selection = args.length >= 3 ? ProbeShared.parseIntOr(args[2], 0) : 0;
            EntityRocket rocket = findRocket(server, entityId);
            if (rocket == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket not found\",\"entityId\":" + entityId + "}");
                return;
            }
            if (probe.fakePlayer == null || probe.fakePlayer.world != rocket.world) {
                ProbeShared.send(sender, "{\"error\":\"no headless test player in the rocket's world (player ensure-fake)\"}");
                return;
            }
            net.minecraft.nbt.NBTTagCompound nbt = new net.minecraft.nbt.NBTTagCompound();
            nbt.setInteger("selection", selection);
            String thrown = "null";
            try {
                rocket.useNetworkData(probe.fakePlayer, net.minecraftforge.fml.relauncher.Side.SERVER,
                        (byte) EntityRocket.PacketType.SENDPLANETDATA.ordinal(), nbt);
            } catch (Throwable t) {
                thrown = t.getClass().getSimpleName();
            }
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + entityId + ",\"selection\":" + selection
                    + ",\"senderDistance\":" + rocket.getDistance(probe.fakePlayer)
                    + ",\"hasGuidanceComputer\":"
                    + (rocket.storage != null && rocket.storage.getGuidanceComputer() != null)
                    + ",\"thrown\":\"" + thrown + "\"}");
            return;
        }
        if ("planet-data-read-empty".equalsIgnoreCase(args[0]) && args.length >= 2) {
            // /stellurgytest rocket planet-data-read-empty <entityId>
            //
            // Repro for the SENDPLANETDATA finding (Bug B): the server writer
            // emits its planet-id int only when a chip is present, while the
            // reader unconditionally readInt()s — a short/empty payload
            // underflows the buffer. Drive the REAL readDataFromNetwork with an
            // empty ByteBuf (per-packet FML slice framing makes it throw rather
            // than read adjacent bytes). Pre-fix: IndexOutOfBoundsException;
            // post-fix (reader length guard): no read, no throw.
            int entityId = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            EntityRocket rocket = findRocket(server, entityId);
            if (rocket == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket not found\",\"entityId\":" + entityId + "}");
                return;
            }
            io.netty.buffer.ByteBuf buf = io.netty.buffer.Unpooled.buffer();
            net.minecraft.nbt.NBTTagCompound nbt = new net.minecraft.nbt.NBTTagCompound();
            String thrown = "null";
            try {
                rocket.readDataFromNetwork(buf,
                        (byte) EntityRocket.PacketType.SENDPLANETDATA.ordinal(), nbt);
            } catch (Throwable t) {
                thrown = t.getClass().getSimpleName();
            }
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + entityId
                    + ",\"readableBytes\":" + buf.readableBytes()
                    + ",\"thrown\":\"" + thrown + "\"}");
            return;
        }
        if (args.length >= 1 && "wire-symmetry".equalsIgnoreCase(args[0])) {
            // wire-symmetry [PacketTypeName] — construct a throwaway
            // EntityStationDeployedRocket (never spawned; the serialization
            // methods need no world lifecycle) and round-trip
            // writeDataToNetwork → readDataFromNetwork for the given
            // PacketType (default TURNUPDATE — 4 plain booleans, no external
            // state). Contract under test: the reader consumes exactly what
            // the writer emitted (written == read, trailing == 0).
            String typeName = args.length >= 2 ? args[1] : "TURNUPDATE";
            EntityRocket.PacketType type;
            try {
                type = EntityRocket.PacketType.valueOf(typeName.toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException e) {
                ProbeShared.send(sender, "{\"error\":\"unknown PacketType\",\"name\":\"" + ProbeShared.escapeJson(typeName) + "\"}");
                return;
            }
            dev.stannismod.stellurgy.entity.EntityStationDeployedRocket rocket =
                    new dev.stannismod.stellurgy.entity.EntityStationDeployedRocket(server.getWorld(0));
            io.netty.buffer.ByteBuf buf = io.netty.buffer.Unpooled.buffer();
            byte packetId = (byte) type.ordinal();
            rocket.writeDataToNetwork(buf, packetId);
            int written = buf.writerIndex();
            net.minecraft.nbt.NBTTagCompound nbt = new net.minecraft.nbt.NBTTagCompound();
            rocket.readDataFromNetwork(buf, packetId, nbt);
            int read = buf.readerIndex();
            ProbeShared.send(sender, "{\"ok\":true,\"packetType\":\"" + type.name() + "\""
                    + ",\"written\":" + written
                    + ",\"read\":" + read
                    + ",\"trailing\":" + (written - read) + "}");
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown rocket subcommand — try list|info <id> | storage-inventory <id> | storage-fluid <id> | find-by-uuid <uuid> | force-dest-dim <id> <dim> | tick <id> [n] | set-state <id> k=v... | explode <id> | drain-fuel <id> | event-counts-full | set-flight-mode <id> MODE | free-flight-input <id> fwd vert yaw pitch brake | free-flight-tick <id> [n] | start-free-flight <id> | wire-symmetry [PacketType]\"}");
    }


    void handleAssembler(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length == 5 && "build-attempt".equals(args[0])) {
            net.minecraft.world.WorldServer world = server.getWorld(Integer.parseInt(args[1]));
            if (world == null) throw new IllegalArgumentException("assembler world is not loaded");
            TileEntity tile = world.getTileEntity(new BlockPos(Integer.parseInt(args[2]),
                    Integer.parseInt(args[3]), Integer.parseInt(args[4])));
            if (!(tile instanceof dev.stannismod.stellurgy.tile.TileRocketAssemblingMachine))
                throw new IllegalArgumentException("no assembler at the supplied position");
            ((dev.stannismod.stellurgy.tile.TileRocketAssemblingMachine) tile).assembleRocket();
            ProbeShared.send(sender, "{\"ok\":true}");
            return;
        }
        if (args.length >= 1 && "max-y".equalsIgnoreCase(args[0])) {
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("rocketAssemblerMaxY", ProbeShared.readPrivateIntStatic(
                    dev.stannismod.stellurgy.tile.TileRocketAssemblingMachine.class,
                    "MAX_SIZE_Y"));
            info.put("uvAssemblerMaxY", ProbeShared.readPrivateIntStatic(
                    dev.stannismod.stellurgy.tile.TileUnmannedVehicleAssembler.class,
                    "MAX_SIZE_Y"));
            info.put("rocketAssemblerMaxXZ", ProbeShared.readPrivateIntStatic(
                    dev.stannismod.stellurgy.tile.TileRocketAssemblingMachine.class,
                    "MAX_SIZE"));
            info.put("uvAssemblerMaxXZ", ProbeShared.readPrivateIntStatic(
                    dev.stannismod.stellurgy.tile.TileUnmannedVehicleAssembler.class,
                    "MAX_SIZE"));
            // The pad-bounds rule's two floors: the smallest pad side and the shortest tower the
            // rocket assembler takes, so a test placing a pad against them reads them here.
            info.put("rocketAssemblerMinXZ", ProbeShared.readPrivateIntStatic(
                    dev.stannismod.stellurgy.tile.TileRocketAssemblingMachine.class,
                    "MIN_SIZE"));
            info.put("rocketAssemblerMinY", ProbeShared.readPrivateIntStatic(
                    dev.stannismod.stellurgy.tile.TileRocketAssemblingMachine.class,
                    "MIN_SIZE_Y"));
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        if (args.length >= 5 && "pad-bounds".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0), y = ProbeShared.parseIntOr(args[3], 0), z = ProbeShared.parseIntOr(args[4], 0);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            BlockPos pos = new BlockPos(x, y, z);
            TileEntity tile = world.getTileEntity(pos);
            if (!(tile instanceof dev.stannismod.stellurgy.tile.TileRocketAssemblingMachine)) {
                ProbeShared.send(sender, "{\"error\":\"not a rocket assembling machine\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            dev.stannismod.stellurgy.tile.TileRocketAssemblingMachine builder =
                    (dev.stannismod.stellurgy.tile.TileRocketAssemblingMachine) tile;
            net.minecraft.util.math.AxisAlignedBB bb = builder.getRocketPadBounds(world, pos);
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("tileClass", tile.getClass().getName());
            if (bb == null) {
                info.put("bbNull", true);
            } else {
                info.put("bbNull", false);
                int sx = (int) (bb.maxX - bb.minX + 1);
                int sy = (int) (bb.maxY - bb.minY + 1);
                int sz = (int) (bb.maxZ - bb.minZ + 1);
                info.put("sizeX", sx);
                info.put("sizeY", sy);
                info.put("sizeZ", sz);
                info.put("minX", (int) bb.minX);
                info.put("minY", (int) bb.minY);
                info.put("minZ", (int) bb.minZ);
                info.put("maxX", (int) bb.maxX);
                info.put("maxY", (int) bb.maxY);
                info.put("maxZ", (int) bb.maxZ);
            }
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        if (args.length >= 5 && "nbt-roundtrip".equalsIgnoreCase(args[0])) {
            // /stellurgytest assembler nbt-roundtrip <dim> <x> <y> <z> [dropStatus|setStatus=<int>]
            //
            // Repro for C033: TileRocketAssemblingMachine persists its scan/build
            // status as a bare ErrorCodes.ordinal() and decodes it with
            // ErrorCodes.values()[nbt.getInteger("status")] — no missing-key
            // default (absent key -> 0 -> SUCCESS) and no bounds check
            // (out-of-range ordinal -> ArrayIndexOutOfBoundsException on load).
            // Write the live tile to NBT, optionally mutate the "status" tag to
            // simulate a legacy/corrupt/downgraded save, then read it back into a
            // fresh peer tile and report what status it decoded / whether it threw.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0), y = ProbeShared.parseIntOr(args[3], 0), z = ProbeShared.parseIntOr(args[4], 0);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (!(tile instanceof dev.stannismod.stellurgy.tile.TileRocketAssemblingMachine)) {
                ProbeShared.send(sender, "{\"error\":\"not a rocket assembling machine\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            dev.stannismod.stellurgy.tile.TileRocketAssemblingMachine builder =
                    (dev.stannismod.stellurgy.tile.TileRocketAssemblingMachine) tile;
            String mutation = args.length >= 6 ? args[5] : "";
            net.minecraft.nbt.NBTTagCompound nbt = new net.minecraft.nbt.NBTTagCompound();
            builder.writeToNBT(nbt);
            boolean hadStatus = nbt.hasKey("status");
            int writtenOrdinal = nbt.getInteger("status");
            if ("dropStatus".equalsIgnoreCase(mutation)) {
                nbt.removeTag("status");
            } else if (mutation.toLowerCase(java.util.Locale.ROOT).startsWith("setstatus=")) {
                nbt.setInteger("status", ProbeShared.parseIntOr(mutation.substring("setStatus=".length()), 0));
            }
            dev.stannismod.stellurgy.tile.TileRocketAssemblingMachine peer =
                    new dev.stannismod.stellurgy.tile.TileRocketAssemblingMachine();
            String threw = "null";
            String peerStatus = "";
            try {
                peer.readFromNBT(nbt);
                peerStatus = ((Enum<?>) peer.getClass().getMethod("getStatus").invoke(peer)).name();
            } catch (java.lang.reflect.InvocationTargetException e) {
                Throwable cause = e.getCause() == null ? e : e.getCause();
                threw = cause.getClass().getSimpleName();
            } catch (Throwable t) {
                threw = t.getClass().getSimpleName();
            }
            ProbeShared.send(sender, "{\"ok\":true,\"mutation\":\"" + ProbeShared.escapeJson(mutation) + "\""
                    + ",\"hadStatus\":" + hadStatus
                    + ",\"writtenOrdinal\":" + writtenOrdinal
                    + ",\"threw\":\"" + threw + "\""
                    + ",\"peerStatus\":\"" + peerStatus + "\"}");
            return;
        }
        if (args.length >= 5 && "state".equalsIgnoreCase(args[0])) {
            // /stellurgytest assembler state <dim> <x> <y> <z> — READ: what an assembler (rocket or
            // unmanned) holds right now, read off the tile without calling anything that decides: its
            // verdict (`status`, by name), whether it holds a pad box (`canScan`) and is in a pass
            // (`isScanning`), the stats its screen shows, from the stats object the scan or the
            // rescan filled, and the screen's Δv line (`deltaVState` by name, `deltaV` in m/s) as the
            // scan solved it. Every field in every state; a stat the scan never set reads 0.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0), y = ProbeShared.parseIntOr(args[3], 0), z = ProbeShared.parseIntOr(args[4], 0);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (!(tile instanceof dev.stannismod.stellurgy.tile.TileRocketAssemblingMachine)) {
                ProbeShared.send(sender, "{\"error\":\"not a rocket assembling machine\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            dev.stannismod.stellurgy.tile.TileRocketAssemblingMachine builder =
                    (dev.stannismod.stellurgy.tile.TileRocketAssemblingMachine) tile;
            dev.stannismod.stellurgy.api.StatsRocket stats = builder.getRocketStats();
            StringBuilder out = new StringBuilder("{\"ok\":true,\"tile\":\"")
                    .append(tile.getClass().getSimpleName())
                    .append("\",\"status\":\"").append(((Enum<?>) builder.getStatus()).name())
                    .append("\",\"canScan\":").append(builder.canScan())
                    .append(",\"isScanning\":").append(builder.isScanning())
                    .append(",\"thrust\":").append(stats.getThrust())
                    .append(",\"mass\":").append(stats.getMass())
                    .append(",\"drillingPower\":").append(stats.getDrillingPower())
                    .append(",\"seats\":").append(stats.getNumPassengerSeats())
                    .append(",\"engines\":").append(stats.getEngineLocations().size())
                    .append(",\"deltaVState\":\"").append(builder.previewDeltaVStateName())
                    .append("\",\"deltaV\":").append(builder.previewDeltaVMetersPerSecond())
                    .append(",\"fuel\":{");
            boolean first = true;
            for (FuelRegistry.FuelType type : FuelRegistry.FuelType.values()) {
                out.append(first ? "" : ",").append('"').append(type.name()).append("\":{\"capacity\":")
                        .append(stats.getFuelCapacity(type)).append('}');
                first = false;
            }
            ProbeShared.send(sender, out.append("}}").toString());
            return;
        }
        if (args.length >= 5 && "bill".equalsIgnoreCase(args[0])) {
            // /stellurgytest assembler bill <dim> <x> <y> <z> — READ: the flight law's own design bill
            // of the craft the last scan walked, composed here from the law's pieces over that scan's
            // own box, without reading any field the screen's Δv line is drawn from — so a test can
            // hold the screen's figure and the law's answer together. Nothing is mutated: the survey
            // and the solve are the same reads the scan itself made, taken again.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0), y = ProbeShared.parseIntOr(args[3], 0), z = ProbeShared.parseIntOr(args[4], 0);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (!(tile instanceof dev.stannismod.stellurgy.tile.TileRocketAssemblingMachine)) {
                ProbeShared.send(sender, "{\"error\":\"not a rocket assembling machine\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            dev.stannismod.stellurgy.tile.TileRocketAssemblingMachine builder =
                    (dev.stannismod.stellurgy.tile.TileRocketAssemblingMachine) tile;
            if (builder.lastScanMin() == null || builder.lastScanMax() == null) {
                ProbeShared.send(sender, "{\"error\":\"no scan yet\",\"hint\":\"press the screen's Scan first\"}");
                return;
            }
            BlockPos min = builder.lastScanMin();
            BlockPos max = builder.lastScanMax();
            dev.stannismod.stellurgy.integration.vs.HullSurvey survey =
                    dev.stannismod.stellurgy.integration.vs.HullSurvey.ofBox(world, min, max);
            dev.stannismod.stellurgy.ship.mass.ShipMassFrame full =
                    dev.stannismod.stellurgy.integration.vs.HullSurvey.padMassWithTanksFull(world, min, max);
            if (survey == null || full == null) {
                ProbeShared.send(sender, "{\"error\":\"the last scan's box holds nothing to survey\"}");
                return;
            }
            dev.stannismod.stellurgy.ship.control.ShipFlightModel model =
                    dev.stannismod.stellurgy.ship.control.ShipFlightModel.solve(0L,
                            full, survey.design(), survey.live(),
                            dev.stannismod.stellurgy.ship.control.ControlFrame.HELM);
            java.util.Map<String, Double> pool = survey.metered()
                    ? dev.stannismod.stellurgy.integration.vs.HullSurvey.padPoolWithTanksFull(world, min, max)
                    : null;
            dev.stannismod.stellurgy.ship.control.FlightBill bill =
                    dev.stannismod.stellurgy.ship.control.FlightBill.withoutBody(model.design(), pool,
                            dev.stannismod.stellurgy.ship.control.FlightBill.NoBody.NO_POSE);
            double total = 0.0D;
            for (dev.stannismod.stellurgy.ship.control.FlightBill.Regime regime : bill.regimes()) {
                total += regime.deltaV();
            }
            ProbeShared.send(sender, "{\"ok\":true,\"metered\":" + bill.metered()
                    + ",\"regimes\":" + bill.regimes().size()
                    + ",\"totalMetersPerSecond\":" + Math.round(total) + "}");
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown assembler subcommand — try pad-bounds <dim> <x> <y> <z> | nbt-roundtrip <dim> <x> <y> <z> [dropStatus|setStatus=<int>] | state <dim> <x> <y> <z> | bill <dim> <x> <y> <z>\"}");
    }


    private void handleRocketAssemble(MinecraftServer server, ICommandSender sender, String[] args) {
        int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
        int x = ProbeShared.parseIntOr(args[2], 0), y = ProbeShared.parseIntOr(args[3], 0), z = ProbeShared.parseIntOr(args[4], 0);
        net.minecraft.world.WorldServer world = server.getWorld(dim);
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
            return;
        }
        BlockPos builderPos = new BlockPos(x, y, z);
        TileEntity tile = world.getTileEntity(builderPos);
        if (!(tile instanceof dev.stannismod.stellurgy.tile.TileRocketAssemblingMachine)) {
            ProbeShared.send(sender, "{\"error\":\"not a rocket assembling machine\",\"tile\":\""
                    + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
            return;
        }
        dev.stannismod.stellurgy.tile.TileRocketAssemblingMachine builder =
                (dev.stannismod.stellurgy.tile.TileRocketAssemblingMachine) tile;
        try {
            // 1. Resolve pad bounds.
            net.minecraft.util.math.AxisAlignedBB bb = builder.getRocketPadBounds(world, builderPos);
            if (bb == null) {
                ProbeShared.send(sender, "{\"error\":\"getRocketPadBounds returned null — pad < 3x3 OR no >= 4-block structure tower on perimeter\"}");
                return;
            }
            // 2. Inject bbCache (protected field).
            java.lang.reflect.Field bbField =
                    dev.stannismod.stellurgy.tile.TileRocketAssemblingMachine.class.getDeclaredField("bbCache");
            bbField.setAccessible(true);
            bbField.set(builder, bb);
            // 3. Scan rocket -> sets status. (UNSCANNED -> SUCCESS or specific error.)
            //    ErrorCodes is a protected nested enum, so getStatus() can't be
            //    assigned to a typed variable here — reflectively read .name().
            builder.scanRocket(world, builderPos, bb);
            java.lang.reflect.Method getStatusMethod = builder.getClass().getMethod("getStatus");
            String statusName = ((Enum<?>) getStatusMethod.invoke(builder)).name();
            if (!"SUCCESS".equals(statusName)) {
                ProbeShared.send(sender, "{\"error\":\"scan status not SUCCESS\",\"status\":\"" + statusName + "\"}");
                return;
            }
            // The scan's ascent forecast, as it stood when the scan judged the craft: null when the scan
            // made none (a ship, fuel not required, no line).
            dev.stannismod.stellurgy.api.propulsion.ClassicAscent.Forecast scanForecast = builder.getAscentForecast();
            String forecastJson = scanForecast == null ? "null"
                    : "{\"reaches\":" + scanForecast.reaches + ",\"apexY\":" + scanForecast.apexY
                            + ",\"lineY\":" + scanForecast.lineY + "}";
            // 4. Mint this craft's DURABLE ship id while its flight computer is still on the pad, and
            //    hand it back below. THE CALLER THAT BUILT THE SHIP IS THE ONE CALLER THAT NEVER HAS
            //    TO GUESS: without this a scenario has to go looking for its own craft afterwards —
            //    "the first ledgered ship", "the ship nearest the cell centre" — and every one of
            //    those answers with whatever the lookup reaches first the moment a second scenario
            //    shares the boot. The same reasoning, and the same line, as the piloted transit
            //    fixture's own mint.
            //
            //    Read HERE and not after: the assembler moves the computer into a subspace shipyard,
            //    so a scan of the pad afterwards finds nothing. Minting is what production does on
            //    first use, so this only brings that moment forward.
            java.util.UUID durableShipId = null;
            int afcCount = 0;
            BlockPos padComputer = null;
            for (TileEntity padTile : new java.util.ArrayList<>(world.loadedTileEntityList)) {
                if (!(padTile instanceof dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer)
                        || !bb.contains(new net.minecraft.util.math.Vec3d(
                        padTile.getPos().getX() + 0.5, padTile.getPos().getY() + 0.5,
                        padTile.getPos().getZ() + 0.5))) {
                    continue;
                }
                afcCount++;
                padComputer = padTile.getPos();
                durableShipId = ((dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer) padTile)
                        .getOrCreateShipId();
            }
            // Reported rather than resolved: two computers on one pad is a build the caller did not
            // mean, and an id picked out of them at random would name one of two craft with nothing
            // saying which. `afcCount` is beside `shipId` so a caller can refuse it.
            if (afcCount > 1) {
                durableShipId = null;
            }
            // 5. Assemble. assembleRocket() re-runs scanRocket internally; if the
            //    second scan changes status, abort there too.
            builder.assembleRocket();
            String postStatusName = ((Enum<?>) getStatusMethod.invoke(builder)).name();
            // 6. No search for the rocket this press made: the pad holds whatever stands on it, and the
            //    rocket's id — and whether there was one — is the assembler's own record of its birth.
            // 7. WHETHER THIS PRESS BUILT a ship, as a value: the assembler's own verdict, FINISHED,
            //    which only the hand-over writes — a press that only WARNED (thrust-to-weight under one
            //    here) leaves the scan's SUCCESS, and one the substrate would refuse names its refusal.
            //    It was read off the pad until 2026-10-06 (the computer gone from where the scan found
            //    it), which stopped meaning anything once the craft was pasted back in place. Null when
            //    the build has no flight computer (a rocket), where the question does not arise.
            //    Beside it, the scan's own readout verdict the press acted on.
            String shipBuilt = padComputer == null ? "null" : String.valueOf("FINISHED".equals(postStatusName));
            dev.stannismod.stellurgy.ship.control.ShipReadout scanReadout = builder.tier2Readout();
            String tier2 = "null";
            if (scanReadout != null) {
                // The view the assembler gates on: everything aboard, tanks full.
                double twr = scanReadout.thrustToWeight(
                        dev.stannismod.stellurgy.ship.control.ShipReadout.View.DESIGN);
                double twrLive = scanReadout.thrustToWeight(
                        dev.stannismod.stellurgy.ship.control.ShipReadout.View.LIVE);
                tier2 = "{\"twrDESIGN\":" + (Double.isInfinite(twr) ? "null" : String.valueOf(twr))
                        + ",\"twrDESIGNInfinite\":" + Double.isInfinite(twr)
                        + ",\"canHoverDESIGN\":" + scanReadout.canHover(
                                dev.stannismod.stellurgy.ship.control.ShipReadout.View.DESIGN)
                        + ",\"twrLIVE\":" + (Double.isInfinite(twrLive) ? "null" : String.valueOf(twrLive))
                        + ",\"twrLIVEInfinite\":" + Double.isInfinite(twrLive)
                        + ",\"canHoverLIVE\":" + scanReadout.canHover(
                                dev.stannismod.stellurgy.ship.control.ShipReadout.View.LIVE)
                        + ",\"totalKg\":" + scanReadout.totalMass()
                        + ",\"reactionKg\":" + scanReadout.reactionMass()
                        + ",\"gravity\":" + scanReadout.gravity() + "}";
            }
            ProbeShared.send(sender, "{\"ok\":true,\"status\":\"" + postStatusName
                    + "\""
                    + ",\"afcCount\":" + afcCount
                    + ",\"shipId\":" + (durableShipId == null ? "null" : "\"" + durableShipId + "\"")
                    + ",\"built\":" + shipBuilt
                    // Where the flight computer stood AS BUILT, read before the press moved anything:
                    // the one world address a scenario can compare the assembled craft against.
                    + ",\"afcPos\":" + (padComputer == null ? "null" : "[" + padComputer.getX() + ","
                                                                       + padComputer.getY() + "," + padComputer.getZ() + "]")
                    + ",\"scanReadout\":" + tier2
                    + ",\"ascentForecast\":" + forecastJson
                    + "}");
        } catch (ReflectiveOperationException e) {
            ProbeShared.send(sender, "{\"error\":\"reflection failed: " + ProbeShared.escapeJson(e.getMessage()) + "\"}");
        } catch (RuntimeException e) {
            ProbeShared.send(sender, "{\"error\":\"" + ProbeShared.escapeJson(e.getClass().getSimpleName() + ": " + e.getMessage()) + "\"}");
        }
    }


    /**
     * {@code /stellurgytest rocket launch <entityId> [fillFuel] [mode]}.
     * <ul>
     *   <li>{@code fillFuel=true} (default): fill all fuel types to capacity.</li>
     *   <li>{@code mode=prepare} (default): call {@link EntityRocket#prepareLaunch()},
     *       which schedules a 200-tick countdown (matches the in-game button).
     *       In a headless test without a player, the chunk often unloads before
     *       the countdown ticks down — use {@code mode=instant} or {@code mode=force}.</li>
     *   <li>{@code mode=instant}: call {@link EntityRocket#launch()} synchronously,
     *       skipping the countdown. Still requires a valid destination via the
     *       guidance computer; without one the launch path errors out and
     *       {@code isInFlight} stays {@code false}.</li>
     *   <li>{@code mode=force}: skip {@code launch()} entirely and set
     *       {@code isInFlight=true} directly via {@link EntityRocket#setInFlight(boolean)}.
     *       For tests that only want to verify the flight-state transition itself,
     *       independent of guidance-computer / destination-validity logic.</li>
     * </ul>
     */
    private void handleRocketLaunch(MinecraftServer server, ICommandSender sender, String[] args) {
        int entityId = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
        boolean fillFuel = args.length >= 3 ? Boolean.parseBoolean(args[2]) : true;
        String mode = args.length >= 4 ? args[3].toLowerCase(java.util.Locale.ROOT) : "prepare";
        // Backward compat: "true" / "false" used to mean instant / prepare.
        if ("true".equals(mode)) mode = "instant";
        else if ("false".equals(mode)) mode = "prepare";

        EntityRocket rocket = findRocket(server, entityId);
        if (rocket == null) {
            ProbeShared.send(sender, "{\"error\":\"rocket not found\",\"entityId\":" + entityId + "}");
            return;
        }
        if (fillFuel) {
            for (FuelRegistry.FuelType type : FuelRegistry.FuelType.values()) {
                int cap = rocket.stats.getFuelCapacity(type);
                if (cap > 0) {
                    rocket.setFuelAmount(type, cap);
                }
            }
            rocket.stats.nameUnnamedTanks();
        }
        try {
            switch (mode) {
                case "instant":
                    rocket.launch();
                    break;
                case "force":
                    rocket.setInFlight(true);
                    break;
                case "prepare":
                default:
                    rocket.prepareLaunch();
            }
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + entityId + ",\"fuelFilled\":" + fillFuel
                    + ",\"mode\":\"" + mode + "\""
                    + ",\"isInFlight\":" + rocket.isInFlight()
                    + ",\"isInOrbit\":" + rocket.isInOrbit() + "}");
        } catch (RuntimeException e) {
            ProbeShared.send(sender, "{\"error\":\"" + ProbeShared.escapeJson(e.getClass().getSimpleName() + ": " + e.getMessage()) + "\"}");
        }
    }


    /**
     * {@code crafts census} — every craft the server holds: each registered ship of every loaded
     * world, loaded or not, and each live rocket entity of every loaded world.
     *
     * <p>The instrument of the shared test bases' check that a scenario left no craft behind, and of
     * nothing else: a test never counts or searches crafts, it holds the ids of its own. SILENT about
     * a world that is not loaded — a ship registered there, or a rocket saved in its chunks, is not
     * in the reply — and about a rocket in an unloaded chunk of a loaded world.</p>
     */
    void handleCrafts(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length < 1 || !"census".equalsIgnoreCase(args[0])) {
            ProbeShared.send(sender, "{\"error\":\"crafts needs: census\"}");
            return;
        }
        StringBuilder ships = new StringBuilder();
        StringBuilder rockets = new StringBuilder();
        for (WorldServer world : server.worlds) {
            int dim = world.provider.getDimension();
            for (java.util.Map<String, Object> row
                    : dev.stannismod.stellurgy.integration.vs.VSIntegration.registeredShips(world)) {
                if (ships.length() > 0) ships.append(',');
                ships.append("{\"dim\":").append(dim).append(",\"ship\":").append(ProbeShared.jsonMap(row)).append('}');
            }
            for (Entity entity : world.loadedEntityList) {
                if (!(entity instanceof EntityRocket) || entity.isDead) continue;
                if (rockets.length() > 0) rockets.append(',');
                rockets.append("{\"dim\":").append(dim)
                        .append(",\"e\":").append(entity.getEntityId())
                        .append(",\"uuid\":\"").append(entity.getUniqueID()).append("\"}");
            }
        }
        ProbeShared.send(sender, "{\"ok\":true,\"ships\":[" + ships + "],\"rockets\":[" + rockets + "]}");
    }


    static EntityRocket findRocket(MinecraftServer server, int entityId) {
        for (WorldServer world : server.worlds) {
            Entity e = world.getEntityByID(entityId);
            if (e instanceof EntityRocket) {
                return (EntityRocket) e;
            }
        }
        return null;
    }


    /**
     * Remove every {@link dev.stannismod.stellurgy.tile.TileGuidanceComputer}
     * from a {@link dev.stannismod.stellurgy.util.StorageChunk}'s tile list so
     * {@code getGuidanceComputer()} returns null — reproduces the runtime state of
     * a satellite-only rocket (or a reload that dropped the guidance-computer tile)
     * for the guidance-computer null-deref repros (C049 mission path, SENDPLANETDATA
     * rocket path). getGuidanceComputer() iterates getTileEntityList(), which
     * returns the backing list, so removing from it is sufficient. Returns the
     * count removed.
     */
    private static int stripGuidanceComputers(dev.stannismod.stellurgy.util.StorageChunk sc) {
        java.util.List<TileEntity> tiles = sc.getTileEntityList();
        int before = tiles.size();
        java.util.Iterator<TileEntity> it = tiles.iterator();
        while (it.hasNext()) {
            if (it.next() instanceof dev.stannismod.stellurgy.tile.TileGuidanceComputer) {
                it.remove();
            }
        }
        return before - tiles.size();
    }

    // §5.6 Station probes -----------------------------------------------------
    // Station probes -----------------------------------------------------


    /**
     * MissionResourceCollection subclasses (asteroidMiner, gasMining) keep a
     * {@code missionPersistantNBT} field that's normally populated when the
     * mission is launched by a real player. The no-arg constructor leaves it
     * null, which crashes the world-save NBT path. Pre-attach an empty NBT
     * so the satellite can be registered + saved without a real launch.
     */
    static void initMissionPersistentNbtIfNeeded(SatelliteBase sat) {
        if (!(sat instanceof dev.stannismod.stellurgy.mission.MissionResourceCollection)) {
            return;
        }
        // MissionResourceCollection's no-arg constructor leaves several
        // fields null, all of which would NPE in writeToNBT during a world
        // save. Production normally populates them via the launched-rocket
        // ctor; the test harness can't launch a real rocket, so we seed safe
        // defaults so a persisted mission satellite survives a level save.
        try {
            initFieldIfNull(sat, "missionPersistantNBT", new net.minecraft.nbt.NBTTagCompound());
            initFieldIfNull(sat, "rocketStats", new dev.stannismod.stellurgy.api.StatsRocket());
            initFieldIfNull(sat, "rocketStorage", new dev.stannismod.stellurgy.util.StorageChunk());
            initFieldIfNull(sat, "infrastructureCoords", new java.util.LinkedList<>());
            // tickEntity fires onMissionComplete when getProgress() ≥ 1.
            // Default duration=0 + non-zero worldTime -> progress=+inf ->
            // mission instantly "completes" and crashes (the synthetic
            // mission has no real rocket to land). Push duration into the
            // far future so the tick gate stays closed for the test run.
            setLongField(sat, "duration", Long.MAX_VALUE / 4);
        } catch (RuntimeException ignored) {
            // Defensive — never fail probe registration on the helper's behalf.
        }
    }


    private static void setLongField(Object target, String name, long value) {
        try {
            java.lang.reflect.Field f = dev.stannismod.stellurgy.mission
                    .MissionResourceCollection.class.getDeclaredField(name);
            f.setAccessible(true);
            f.setLong(target, value);
        } catch (ReflectiveOperationException ignored) {
            // Field renamed in a fork — silently skip.
        }
    }


    private static void initFieldIfNull(Object target, String name, Object value) {
        if (value == null) return;
        try {
            java.lang.reflect.Field f = dev.stannismod.stellurgy.mission
                    .MissionResourceCollection.class.getDeclaredField(name);
            f.setAccessible(true);
            if (f.get(target) == null) {
                f.set(target, value);
            }
        } catch (ReflectiveOperationException ignored) {
            // Field renamed or removed in a fork — silently skip; if the
            // missing field is actually load-bearing the save will surface
            // the NPE clearly.
        }
    }


    /**
     * {@code /stellurgytest mission ...} — drives MissionResourceCollection
     * subclasses (MissionGasCollection / MissionOreMining) without
     * requiring a real rocket launch.
     *
     * <p>Verbs:</p>
     * <ul>
     *   <li>{@code start-gas <dim> <rocketEntityId> <duration> <fluidName>}
     *       — construct a MissionGasCollection bound to the rocket, register
     *       on the dim, return the mission's satellite id.</li>
     *   <li>{@code start-ore <dim> <rocketEntityId> <duration> <drillingPower>}
     *       — analogue for MissionOreMining; injects an ItemAsteroidChip
     *       into the rocket's guidance computer with mid-range data values
     *       and the requested drilling-power into the rocket's StatsRocket.</li>
     *   <li>{@code state <missionId>} — JSON dump of mission progress + state.</li>
     *   <li>{@code advance <missionId> <ticks>} — backdates
     *       {@code startWorldTime} by the given tick count, observationally
     *       equivalent to advancing world time but deterministic + cheap.</li>
     *   <li>{@code complete-now <missionId>} — advances until progress reaches
     *       1.0 then drives one {@code tickEntity()} to fire side effects. Its
     *       reply names no rocket: the rocket a completion returns is named by
     *       that completion's own {@code rocket_born} record.</li>
     *   <li>{@code rocket-cargo <rocketEntityId>} — ONE rocket's class, fluid +
     *       inventory tile contents and infrastructureCoords, by its entity id.</li>
     *   <li>{@code infra-state <missionId>} — list infrastructureCoords + how
     *       many resolve to live IInfrastructure tiles currently pointing
     *       back at this mission via {@code getLinkedMission()}.</li>
     * </ul>
     *
     * <p>Reads/writes the mission's package-private fields
     * ({@code startWorldTime}, {@code duration}, {@code x/y/z},
     * {@code launchDimension}, {@code infrastructureCoords}) via reflection
     * — the contract being pinned is the player-visible save/lifecycle
     * shape, not the internal field naming. If a future refactor renames
     * these, this probe needs updating but the test assertions don't.</p>
     */
    void handleMission(net.minecraft.server.MinecraftServer server,
                               ICommandSender sender, String[] args) {
        if (args.length == 0) {
            ProbeShared.send(sender, "{\"error\":\"missing mission subcommand — try start-gas | start-ore | asteroid-types | state | advance | complete-now | rocket-cargo | link-infra | infra-state\"}");
            return;
        }
        String sub = args[0].toLowerCase(java.util.Locale.ROOT);
        try {
            if ("start-gas".equals(sub) && args.length >= 5) {
                // /stellurgytest mission start-gas <dim> <rocketEntityId> <duration> <fluidName> [intakePower]
                // intakePower defaults to 0 (matches a freshly assembled rocket
                // with no intake module). Set > 0 to exercise the fluid-fill
                // branch in MissionGasCollection.onMissionComplete.
                int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
                int rocketId = ProbeShared.parseIntOr(args[2], -1);
                long duration = (long) ProbeShared.parseDoubleOr(args[3], 0);
                String fluidName = args[4];
                int intakePower = args.length >= 6 ? ProbeShared.parseIntOr(args[5], 0) : 0;
                net.minecraft.world.WorldServer world = server.getWorld(dim);
                if (world == null) {
                    ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                    return;
                }
                net.minecraft.entity.Entity ent = world.getEntityByID(rocketId);
                if (!(ent instanceof dev.stannismod.stellurgy.entity.EntityRocket)) {
                    ProbeShared.send(sender, "{\"error\":\"entity " + rocketId + " is not an EntityRocket\"}");
                    return;
                }
                dev.stannismod.stellurgy.entity.EntityRocket rocket =
                        (dev.stannismod.stellurgy.entity.EntityRocket) ent;
                net.minecraftforge.fluids.Fluid fluid =
                        net.minecraftforge.fluids.FluidRegistry.getFluid(fluidName);
                if (fluid == null) {
                    ProbeShared.send(sender, "{\"error\":\"unknown fluid\",\"name\":\"" + ProbeShared.escapeJson(fluidName) + "\"}");
                    return;
                }
                // Set intakePower BEFORE the mission ctor so the mission's
                // rocketStats reference reads the configured value at
                // completion time. StatsRocket.setStatTag(name, int) writes
                // the named tag in the NBT-keyed tag map.
                rocket.stats.setStatTag("intakePower", intakePower);
                java.util.LinkedList<dev.stannismod.stellurgy.api.IInfrastructure> infra =
                        new java.util.LinkedList<>();
                dev.stannismod.stellurgy.mission.MissionGasCollection mission =
                        new dev.stannismod.stellurgy.mission.MissionGasCollection(
                                duration, rocket, infra, fluid);
                mission.setDimensionId(dim);
                dev.stannismod.stellurgy.dimension.DimensionProperties props =
                        dev.stannismod.stellurgy.dimension.DimensionManager.getInstance()
                                .getDimensionProperties(dim);
                if (props == null) {
                    ProbeShared.send(sender, "{\"error\":\"no DimensionProperties for dim\",\"dim\":" + dim + "}");
                    return;
                }
                props.addSatellite(mission, world);
                ProbeShared.send(sender, "{\"ok\":true,\"missionId\":" + mission.getId()
                        + ",\"dim\":" + dim
                        + ",\"duration\":" + duration
                        + ",\"gas\":\"" + ProbeShared.escapeJson(fluidName) + "\""
                        + ",\"intakePower\":" + intakePower
                        + ",\"type\":\"gas\"}");
                return;
            }
            if ("asteroid-types".equals(sub)) {
                // /stellurgytest mission asteroid-types — the asteroid types the server has
                // registered, i.e. the ids an asteroid chip may carry for a harvest to happen.
                StringBuilder types = new StringBuilder();
                for (String id : dev.stannismod.stellurgy.dimension.DimensionManager.getInstance()
                        .getAsteroidTypes().keySet()) {
                    if (types.length() > 0) types.append(',');
                    types.append('"').append(id.replace("\\", "\\\\").replace("\"", "\\\"")).append('"');
                }
                ProbeShared.send(sender, "{\"types\":[" + types + "]}");
                return;
            }
            if ("start-ore".equals(sub) && args.length >= 5) {
                int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
                int rocketId = ProbeShared.parseIntOr(args[2], -1);
                long duration = (long) ProbeShared.parseDoubleOr(args[3], 0);
                float drillingPower = (float) ProbeShared.parseDoubleOr(args[4], 0);
                // Optional 6th argument: the asteroid type the chip names, joined from the rest so a
                // type with spaces in its name survives. Absent, the chip names a type nobody
                // registers, and production skips the harvest whatever the drilling power.
                String chipType = args.length >= 6
                        ? String.join(" ", java.util.Arrays.copyOfRange(args, 5, args.length))
                        : "ar-test-fixture";
                net.minecraft.world.WorldServer world = server.getWorld(dim);
                if (world == null) {
                    ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                    return;
                }
                net.minecraft.entity.Entity ent = world.getEntityByID(rocketId);
                if (!(ent instanceof dev.stannismod.stellurgy.entity.EntityRocket)) {
                    ProbeShared.send(sender, "{\"error\":\"entity " + rocketId + " is not an EntityRocket\"}");
                    return;
                }
                dev.stannismod.stellurgy.entity.EntityRocket rocket =
                        (dev.stannismod.stellurgy.entity.EntityRocket) ent;
                // Equip a programmed asteroid chip in the guidance computer's
                // slot 0 with full max-data values so production's random
                // rolls (distance/composition/mass over maxData) effectively
                // always fire. The chip's "type" is the caller's, or a sentinel
                // no asteroid is registered under — then production short
                // circuits on `asteroid != null` and skips the harvest fill;
                // chip-replacement still runs (the post-condition tests).
                net.minecraft.item.ItemStack chipStack = new net.minecraft.item.ItemStack(
                        dev.stannismod.stellurgy.api.StellurgyItems.itemAsteroidChip);
                dev.stannismod.stellurgy.item.ItemAsteroidChip chip =
                        (dev.stannismod.stellurgy.item.ItemAsteroidChip) chipStack.getItem();
                chip.setMaxData(chipStack, 100);
                chip.setData(chipStack, 100, dev.stannismod.stellurgy.api.DataStorage.DataType.DISTANCE);
                chip.setData(chipStack, 100, dev.stannismod.stellurgy.api.DataStorage.DataType.COMPOSITION);
                chip.setData(chipStack, 100, dev.stannismod.stellurgy.api.DataStorage.DataType.MASS);
                chip.setType(chipStack, chipType);
                chip.setUUID(chipStack, System.nanoTime());
                if (rocket.storage == null) {
                    ProbeShared.send(sender, "{\"error\":\"rocket has null storage chunk\"}");
                    return;
                }
                dev.stannismod.stellurgy.tile.TileGuidanceComputer gc =
                        rocket.storage.getGuidanceComputer();
                if (gc == null) {
                    ProbeShared.send(sender, "{\"error\":\"rocket has no guidance computer\"}");
                    return;
                }
                gc.setInventorySlotContents(0, chipStack);
                rocket.stats.setDrillingPower(drillingPower);

                java.util.LinkedList<dev.stannismod.stellurgy.api.IInfrastructure> infra =
                        new java.util.LinkedList<>();
                dev.stannismod.stellurgy.mission.MissionOreMining mission =
                        new dev.stannismod.stellurgy.mission.MissionOreMining(
                                duration, rocket, infra);
                mission.setDimensionId(dim);
                dev.stannismod.stellurgy.dimension.DimensionProperties props =
                        dev.stannismod.stellurgy.dimension.DimensionManager.getInstance()
                                .getDimensionProperties(dim);
                if (props == null) {
                    ProbeShared.send(sender, "{\"error\":\"no DimensionProperties for dim\",\"dim\":" + dim + "}");
                    return;
                }
                props.addSatellite(mission, world);
                ProbeShared.send(sender, "{\"ok\":true,\"missionId\":" + mission.getId()
                        + ",\"dim\":" + dim
                        + ",\"duration\":" + duration
                        + ",\"drillingPower\":" + drillingPower
                        + ",\"chipType\":\"" + chipType.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
                        + ",\"type\":\"ore\"}");
                return;
            }
            if ("strip-guidance".equals(sub) && args.length >= 2) {
                // /stellurgytest mission strip-guidance <missionId> — null the guidance
                // computer in the mission's rocketStorage (C049 repro). Mirrors
                // the runtime state a reload can produce when StorageChunk drops
                // a guidance-computer tile; onMissionComplete then NPEs at the
                // unconditional chip-refill when drillingPower==0.
                long missionId = (long) ProbeShared.parseDoubleOr(args[1], -1);
                dev.stannismod.stellurgy.mission.MissionResourceCollection m = findMission(missionId);
                if (m == null) {
                    ProbeShared.send(sender, "{\"error\":\"mission not found\",\"missionId\":" + missionId + "}");
                    return;
                }
                Object rs = ProbeShared.readObjectFieldOrNull(m, "rocketStorage");
                if (!(rs instanceof dev.stannismod.stellurgy.util.StorageChunk)) {
                    ProbeShared.send(sender, "{\"error\":\"rocketStorage null or not a StorageChunk\",\"missionId\":" + missionId + "}");
                    return;
                }
                dev.stannismod.stellurgy.util.StorageChunk sc =
                        (dev.stannismod.stellurgy.util.StorageChunk) rs;
                int removed = stripGuidanceComputers(sc);
                ProbeShared.send(sender, "{\"ok\":true,\"missionId\":" + missionId + ",\"removed\":" + removed
                        + ",\"hasGuidanceComputer\":" + (sc.getGuidanceComputer() != null) + "}");
                return;
            }
            if ("state".equals(sub) && args.length >= 2) {
                long missionId = (long) ProbeShared.parseDoubleOr(args[1], -1);
                dev.stannismod.stellurgy.mission.MissionResourceCollection m = findMission(missionId);
                if (m == null) {
                    ProbeShared.send(sender, "{\"error\":\"mission not found\",\"missionId\":" + missionId + "}");
                    return;
                }
                long startTime = ProbeShared.readLongField(m, "startWorldTime");
                long duration = ProbeShared.readLongField(m, "duration");
                int worldId = ProbeShared.readIntField(m, "worldId");
                int launchDim = ProbeShared.readIntField(m, "launchDimension");
                net.minecraft.world.World w = net.minecraftforge.common.DimensionManager.getWorld(m.getDimensionId());
                double progress = w == null ? -1.0 : m.getProgress(w);
                String type = m instanceof dev.stannismod.stellurgy.mission.MissionGasCollection
                        ? "gas"
                        : (m instanceof dev.stannismod.stellurgy.mission.MissionOreMining ? "ore" : "resource");
                java.util.LinkedList<?> infra =
                        (java.util.LinkedList<?>) ProbeShared.readObjectField(m, "infrastructureCoords");
                int infraCount = infra == null ? 0 : infra.size();
                ProbeShared.send(sender, "{\"ok\":true,\"missionId\":" + missionId
                        + ",\"type\":\"" + type + "\""
                        + ",\"progress\":" + progress
                        + ",\"startWorldTime\":" + startTime
                        + ",\"duration\":" + duration
                        + ",\"worldId\":" + worldId
                        + ",\"launchDim\":" + launchDim
                        + ",\"infraCount\":" + infraCount
                        + ",\"isDead\":" + m.isDead() + "}");
                return;
            }
            if ("advance".equals(sub) && args.length >= 3) {
                long missionId = (long) ProbeShared.parseDoubleOr(args[1], -1);
                long ticks = (long) ProbeShared.parseDoubleOr(args[2], 0);
                dev.stannismod.stellurgy.mission.MissionResourceCollection m = findMission(missionId);
                if (m == null) {
                    ProbeShared.send(sender, "{\"error\":\"mission not found\",\"missionId\":" + missionId + "}");
                    return;
                }
                long startTime = ProbeShared.readLongField(m, "startWorldTime");
                ProbeShared.writeLongField(m, "startWorldTime", startTime - ticks);
                net.minecraft.world.World w = net.minecraftforge.common.DimensionManager.getWorld(m.getDimensionId());
                double progress = w == null ? -1.0 : m.getProgress(w);
                ProbeShared.send(sender, "{\"ok\":true,\"missionId\":" + missionId
                        + ",\"ticksAdvanced\":" + ticks
                        + ",\"newStartWorldTime\":" + (startTime - ticks)
                        + ",\"progress\":" + progress + "}");
                return;
            }
            if ("complete-now".equals(sub) && args.length >= 2) {
                long missionId = (long) ProbeShared.parseDoubleOr(args[1], -1);
                dev.stannismod.stellurgy.mission.MissionResourceCollection m = findMission(missionId);
                if (m == null) {
                    ProbeShared.send(sender, "{\"error\":\"mission not found\",\"missionId\":" + missionId + "}");
                    return;
                }
                long duration = ProbeShared.readLongField(m, "duration");
                net.minecraft.world.World w = net.minecraftforge.common.DimensionManager.getWorld(m.getDimensionId());
                if (w == null) {
                    ProbeShared.send(sender, "{\"error\":\"mission dim not loaded\",\"dim\":" + m.getDimensionId() + "}");
                    return;
                }
                // getProgress() measures against dim-0 universal time
                // (Stellurgy.proxy.getWorldTimeUniversal(0)), not the
                // mission dim's own clock, so backdate against the same source.
                long now = dev.stannismod.stellurgy.Stellurgy.proxy.getWorldTimeUniversal(0);
                // Launch coords + dim are read BEFORE tickEntity: the natural
                // DimensionProperties.tick loop prunes the dead mission between
                // commands, after which nothing answers for them.
                double lx = ProbeShared.readDoubleField(m, "x");
                double ly = ProbeShared.readDoubleField(m, "y");
                double lz = ProbeShared.readDoubleField(m, "z");
                int launchDim = ProbeShared.readIntField(m, "launchDimension");
                // Backdate startWorldTime so progress = 1.0 exactly.
                ProbeShared.writeLongField(m, "startWorldTime", now - duration);
                // tickEntity() only evaluates completion once every
                // MISSION_COMPLETION_TICKS (60) ticks, gated by completionCheckTimer.
                // Prime it so this single call reaches the progress>=1 check.
                ProbeShared.writeIntField(m, "completionCheckTimer", 59);
                boolean wasDead = m.isDead();
                m.tickEntity();
                ProbeShared.send(sender, "{\"ok\":true,\"missionId\":" + missionId
                        + ",\"wasDeadBefore\":" + wasDead
                        + ",\"isDeadAfter\":" + m.isDead()
                        + ",\"completed\":" + (!wasDead && m.isDead())
                        + ",\"launchDim\":" + launchDim
                        + ",\"launchPos\":[" + lx + "," + ly + "," + lz + "]}");
                return;
            }
            if ("rocket-cargo".equals(sub) && args.length >= 2) {
                // /stellurgytest mission rocket-cargo <rocketEntityId> — the rocket is named by the
                // caller (a completion's returned craft is named by its `rocket_born` record); no
                // rocket is looked for.
                int entityId = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
                EntityRocket rocket = findRocket(server, entityId);
                if (rocket == null) {
                    ProbeShared.send(sender, "{\"ok\":true,\"found\":false,\"entityId\":" + entityId + "}");
                    return;
                }
                ProbeShared.send(sender, "{\"ok\":true,\"found\":true,\"entityId\":" + entityId
                        + ",\"dim\":" + rocket.world.provider.getDimension()
                        + ",\"cls\":\"" + ProbeShared.escapeJson(rocket.getClass().getSimpleName()) + "\""
                        + "," + cargoJson(rocket) + "}");
                return;
            }
            if ("link-infra".equals(sub) && args.length >= 6) {
                // /stellurgytest mission link-infra <missionId> <dim> <x> <y> <z>
                // Mirrors what EntityRocket.createMission does AFTER the mission
                // ctor: registers the infrastructure tile coord on the mission
                // AND calls tile.linkMission(mission) so the tile starts
                // tracking the mission. Pre-condition: tile at (x,y,z) is
                // already placed and implements IInfrastructure.
                long missionId = (long) ProbeShared.parseDoubleOr(args[1], -1);
                int dim = ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE);
                int ix = ProbeShared.parseIntOr(args[3], 0);
                int iy = ProbeShared.parseIntOr(args[4], 0);
                int iz = ProbeShared.parseIntOr(args[5], 0);
                dev.stannismod.stellurgy.mission.MissionResourceCollection m = findMission(missionId);
                if (m == null) {
                    ProbeShared.send(sender, "{\"error\":\"mission not found\",\"missionId\":" + missionId + "}");
                    return;
                }
                net.minecraft.world.WorldServer w = server.getWorld(dim);
                if (w == null) {
                    ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                    return;
                }
                net.minecraft.tileentity.TileEntity tile = w.getTileEntity(new net.minecraft.util.math.BlockPos(ix, iy, iz));
                if (!(tile instanceof dev.stannismod.stellurgy.api.IInfrastructure)) {
                    ProbeShared.send(sender, "{\"error\":\"tile not IInfrastructure\",\"pos\":[" + ix + "," + iy + "," + iz + "]}");
                    return;
                }
                @SuppressWarnings("unchecked")
                java.util.LinkedList<dev.stannismod.stellurgy.libvulpes.util.HashedBlockPosition> coords =
                        (java.util.LinkedList<dev.stannismod.stellurgy.libvulpes.util.HashedBlockPosition>) ProbeShared.readObjectField(m, "infrastructureCoords");
                coords.add(new dev.stannismod.stellurgy.libvulpes.util.HashedBlockPosition(ix, iy, iz));
                boolean linked = ((dev.stannismod.stellurgy.api.IInfrastructure) tile).linkMission(m);
                ProbeShared.send(sender, "{\"ok\":true,\"missionId\":" + missionId
                        + ",\"linked\":" + linked
                        + ",\"infraCount\":" + coords.size() + "}");
                return;
            }
            if ("infra-state".equals(sub) && args.length >= 5) {
                // /stellurgytest mission infra-state <dim> <x> <y> <z>
                // Reads the infrastructure tile's current mission ref via
                // reflection on the package-private `mission` field (present
                // on TileRocketMonitoringStation / TileFuelingStation /
                // TileRocketServiceStation / TileRocketLoader / TileRocketFluidLoader).
                int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
                int ix = ProbeShared.parseIntOr(args[2], 0);
                int iy = ProbeShared.parseIntOr(args[3], 0);
                int iz = ProbeShared.parseIntOr(args[4], 0);
                net.minecraft.world.WorldServer w = server.getWorld(dim);
                if (w == null) {
                    ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                    return;
                }
                net.minecraft.tileentity.TileEntity tile = w.getTileEntity(new net.minecraft.util.math.BlockPos(ix, iy, iz));
                if (tile == null) {
                    ProbeShared.send(sender, "{\"error\":\"no tile at pos\",\"pos\":[" + ix + "," + iy + "," + iz + "]}");
                    return;
                }
                Object missionRef = ProbeShared.readObjectFieldOrNull(tile, "mission");
                long mid = (missionRef instanceof dev.stannismod.stellurgy.api.IMission)
                        ? ((dev.stannismod.stellurgy.api.IMission) missionRef).getMissionId()
                        : -1;
                ProbeShared.send(sender, "{\"ok\":true,\"tileClass\":\"" + ProbeShared.escapeJson(tile.getClass().getSimpleName())
                        + "\",\"hasMission\":" + (missionRef != null)
                        + ",\"missionId\":" + mid + "}");
                return;
            }
            ProbeShared.send(sender, "{\"error\":\"unknown mission subcommand — try start-gas | start-ore | state | advance | complete-now | rocket-cargo | link-infra | infra-state\"}");
        } catch (ReflectiveOperationException e) {
            ProbeShared.send(sender, "{\"error\":\"reflection failed: " + ProbeShared.escapeJson(e.getMessage()) + "\"}");
        }
    }


    /**
     * A JSON fragment (without enclosing braces) describing ONE rocket's cargo: the
     * fluid + inventory contents of its storage tiles and its infrastructureCoords.
     *
     * <p>Fragment shape:</p>
     * <pre>"hasStorage":B,"fluidEntries":F,"itemEntries":I,"infraEntries":N,
     * "fluids":[...],"items":[...],"infrastructure":[...]</pre>
     */
    private static String cargoJson(EntityRocket r) {
        StringBuilder fluidsJson = new StringBuilder("[");
        StringBuilder itemsJson = new StringBuilder("[");
        StringBuilder infraJson = new StringBuilder("[");
        int fluidEntries = 0, itemEntries = 0, infraEntries = 0;
        // EntityRocket.infrastructureCoords lists the tiles this rocket considers connected;
        // MissionGasCollection.onMissionComplete adds each mission infra tile to it.
        String infraError = null;
        try {
            Object coordsObj = ProbeShared.readObjectField(r, "infrastructureCoords");
            if (coordsObj instanceof java.util.Collection) {
                for (Object pos : (java.util.Collection<?>) coordsObj) {
                    dev.stannismod.stellurgy.libvulpes.util.HashedBlockPosition hbp =
                            (dev.stannismod.stellurgy.libvulpes.util.HashedBlockPosition) pos;
                    if (infraEntries++ > 0) infraJson.append(',');
                    infraJson.append('[').append(hbp.x).append(',').append(hbp.y)
                            .append(',').append(hbp.z).append(']');
                }
            } else {
                infraError = "infrastructureCoords is not a collection";
            }
        } catch (ReflectiveOperationException e) {
            infraError = "infrastructureCoords unreadable: " + e;
        }
        if (r.storage != null) {
            for (net.minecraft.tileentity.TileEntity t : r.storage.getFluidTiles()) {
                if (t.hasCapability(net.minecraftforge.fluids.capability.CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY, null)) {
                    net.minecraftforge.fluids.capability.IFluidHandler fh =
                            t.getCapability(net.minecraftforge.fluids.capability.CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY, null);
                    if (fh == null) continue;
                    for (net.minecraftforge.fluids.capability.IFluidTankProperties p : fh.getTankProperties()) {
                        net.minecraftforge.fluids.FluidStack fs = p.getContents();
                        if (fs == null || fs.amount == 0) continue;
                        if (fluidEntries++ > 0) fluidsJson.append(',');
                        fluidsJson.append("{\"type\":\"")
                                .append(ProbeShared.escapeJson(fs.getFluid().getName()))
                                .append("\",\"amount\":").append(fs.amount).append('}');
                    }
                }
            }
            for (net.minecraft.tileentity.TileEntity t : r.storage.getInventoryTiles()) {
                net.minecraftforge.items.IItemHandler ih = t.hasCapability(
                        net.minecraftforge.items.CapabilityItemHandler.ITEM_HANDLER_CAPABILITY,
                        net.minecraft.util.EnumFacing.UP)
                        ? t.getCapability(net.minecraftforge.items.CapabilityItemHandler.ITEM_HANDLER_CAPABILITY,
                        net.minecraft.util.EnumFacing.UP)
                        : null;
                if (ih != null) {
                    for (int i = 0; i < ih.getSlots(); i++) {
                        net.minecraft.item.ItemStack s = ih.getStackInSlot(i);
                        if (s == null || s.isEmpty()) continue;
                        if (itemEntries++ > 0) itemsJson.append(',');
                        itemsJson.append("{\"id\":\"")
                                .append(ProbeShared.escapeJson(s.getItem().getRegistryName() == null
                                        ? "null"
                                        : s.getItem().getRegistryName().toString()))
                                .append("\",\"count\":").append(s.getCount())
                                .append(",\"slot\":").append(i).append('}');
                    }
                }
            }
        }
        fluidsJson.append(']');
        itemsJson.append(']');
        infraJson.append(']');
        return "\"hasStorage\":" + (r.storage != null)
                + (infraError == null ? "" : ",\"infraError\":\"" + ProbeShared.escapeJson(infraError) + "\"")
                + ",\"fluidEntries\":" + fluidEntries
                + ",\"itemEntries\":" + itemEntries
                + ",\"infraEntries\":" + infraEntries
                + ",\"fluids\":" + fluidsJson
                + ",\"items\":" + itemsJson
                + ",\"infrastructure\":" + infraJson;
    }


    private static dev.stannismod.stellurgy.mission.MissionResourceCollection findMission(long id) {
        dev.stannismod.stellurgy.api.satellite.SatelliteBase sat =
                dev.stannismod.stellurgy.dimension.DimensionManager.getInstance().getSatellite(id);
        return sat instanceof dev.stannismod.stellurgy.mission.MissionResourceCollection
                ? (dev.stannismod.stellurgy.mission.MissionResourceCollection) sat
                : null;
    }


    /**
     * Sums the count of {@code item} across every slot of every IInventory in
     * a libVulpes {@code TileMultiBlock} port list ({@code itemInPorts} /
     * {@code itemOutPorts}), reached reflectively. Used by the railgun-fire
     * probe (issue #61) to verify cargo left the source's input and arrived
     * at the destination's output.
     */
    static int countItemsInPortList(Object tile, String fieldName,
                                            net.minecraft.item.Item item)
            throws ReflectiveOperationException {
        java.lang.reflect.Field f = dev.stannismod.stellurgy.libvulpes.tile.multiblock
                .TileMultiBlock.class.getDeclaredField(fieldName);
        f.setAccessible(true);
        Object obj = f.get(tile);
        int matched = 0;
        if (obj instanceof java.util.List) {
            for (Object inv : (java.util.List<?>) obj) {
                if (!(inv instanceof net.minecraft.inventory.IInventory)) continue;
                net.minecraft.inventory.IInventory ii =
                        (net.minecraft.inventory.IInventory) inv;
                for (int i = 0; i < ii.getSizeInventory(); i++) {
                    net.minecraft.item.ItemStack s = ii.getStackInSlot(i);
                    if (!s.isEmpty() && s.getItem() == item) {
                        matched += s.getCount();
                    }
                }
            }
        }
        return matched;
    }

}