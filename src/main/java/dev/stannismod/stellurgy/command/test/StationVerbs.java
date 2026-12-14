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
 * Station verbs of the stellurgytest probe command, split out of
 * TestProbeCommand as a packaging-only move: bodies and signatures are
 * unchanged, and the dispatcher reaches this family through its field
 * on TestProbeCommand.
 */
final class StationVerbs {
    private final TestProbeCommand probe;

    StationVerbs(TestProbeCommand probe) {
        this.probe = probe;
    }

    void handleStation(ICommandSender sender, String[] args) {
        if (args.length == 2 && "forget".equalsIgnoreCase(args[0])) {
            int id = Integer.parseInt(args[1]);
            if (SpaceObjectManager.getSpaceManager().getSpaceStation(id) == null) {
                throw new IllegalArgumentException("no station " + id);
            }
            SpaceObjectManager.getSpaceManager().forgetSpaceObject(id);
            ProbeShared.send(sender, "{\"ok\":true}");
            return;
        }
        if (args.length >= 2 && "create".equalsIgnoreCase(args[0])) {
            int orbitingDim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int stationDim = args.length >= 3 ? ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE) : Integer.MIN_VALUE;
            SpaceStationObject station = new SpaceStationObject();
            station.setOrbitingBody(orbitingDim);
            // SpaceStationObject.getOrbitingPlanetId() returns INVALID_PLANET until
            // `created=true`. setOrbitingBody alone doesn't flip that — production
            // code does so via beginTransition() / station-assembler success path.
            // Force the flag here so test-created stations are immediately
            // queryable by /stellurgytest station info.
            try {
                java.lang.reflect.Field createdField = SpaceStationObject.class.getDeclaredField("created");
                createdField.setAccessible(true);
                createdField.setBoolean(station, true);
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"could not flip created flag\",\"msg\":\""
                        + ProbeShared.escapeJson(e.getMessage()) + "\"}");
                return;
            }
            if (stationDim == Integer.MIN_VALUE) {
                SpaceObjectManager.getSpaceManager().registerSpaceObject(station, orbitingDim);
            } else {
                SpaceObjectManager.getSpaceManager().registerSpaceObject(station, orbitingDim, stationDim);
            }
            ProbeShared.send(sender, "{\"ok\":true,\"id\":" + station.getId()
                    + ",\"orbitingBody\":" + station.getOrbitingPlanetId() + "}");
            return;
        }
        if (args.length == 0 || "list".equalsIgnoreCase(args[0])) {
            StringBuilder builder = new StringBuilder("{\"stations\":[");
            boolean first = true;
            for (ISpaceObject station : SpaceObjectManager.getSpaceManager().getSpaceObjects()) {
                if (!first) builder.append(',');
                first = false;
                builder.append("{\"id\":").append(station.getId())
                        .append(",\"orbiting\":").append(station.getOrbitingPlanetId()).append('}');
            }
            builder.append("]}");
            ProbeShared.send(sender, builder.toString());
            return;
        }
        if ("fuel".equalsIgnoreCase(args[0]) && args.length >= 4) {
            // /stellurgytest station fuel <id> {set|add|use} <amount>
            int id = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            String op = args[2];
            int amount = ProbeShared.parseIntOr(args[3], 0);
            ISpaceObject station = SpaceObjectManager.getSpaceManager().getSpaceStation(id);
            if (!(station instanceof SpaceStationObject)) {
                ProbeShared.send(sender, "{\"error\":\"station not found or wrong type\",\"id\":" + id + "}");
                return;
            }
            SpaceStationObject sso = (SpaceStationObject) station;
            int before = sso.getFuelAmount();
            int returned;
            if ("set".equalsIgnoreCase(op)) {
                sso.setFuelAmount(amount);
                returned = amount;
            } else if ("add".equalsIgnoreCase(op)) {
                returned = sso.addFuel(amount);
            } else if ("use".equalsIgnoreCase(op)) {
                returned = sso.useFuel(amount);
            } else {
                ProbeShared.send(sender, "{\"error\":\"unknown fuel op — try set|add|use\",\"op\":\"" + ProbeShared.escapeJson(op) + "\"}");
                return;
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("id", id);
            out.put("op", op);
            out.put("requested", amount);
            out.put("returned", returned);
            out.put("before", before);
            out.put("after", sso.getFuelAmount());
            out.put("max", sso.getMaxFuelAmount());
            ProbeShared.send(sender, ProbeShared.jsonMap(out));
            return;
        }
        if ("info".equalsIgnoreCase(args[0]) && args.length >= 2) {
            int id = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            ISpaceObject station = SpaceObjectManager.getSpaceManager().getSpaceStation(id);
            if (station == null) {
                ProbeShared.send(sender, "{\"error\":\"station not found\",\"id\":" + id + "}");
                return;
            }
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("id", station.getId());
            // The world the spawn coordinates below are block positions IN: every station stands in the
            // one space dimension the config names, so a test placing a block on a station reads it here
            // rather than restating the config's default.
            info.put("stationDim", dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig().spaceDimId);
            info.put("orbitingPlanetId", station.getOrbitingPlanetId());
            info.put("destOrbitingBody", station.getDestOrbitingBody());
            info.put("orbitalDistance", station.getOrbitalDistance());
            info.put("isAnchored", station.isAnchored());
            info.put("transitionTime", station.getTransitionTime());
            dev.stannismod.stellurgy.libvulpes.util.HashedBlockPosition spawn = station.getSpawnLocation();
            if (spawn != null) {
                info.put("spawnX", spawn.x);
                info.put("spawnY", spawn.y);
                info.put("spawnZ", spawn.z);
            }
            if (station instanceof SpaceStationObject) {
                SpaceStationObject sso = (SpaceStationObject) station;
                info.put("fuelAmount", sso.getFuelAmount());
                info.put("fuelMax", sso.getMaxFuelAmount());
                info.put("padCount", sso.getLandingPads().size());
                info.put("hasFreePad", sso.hasFreeLandingPad());
                // surface the live state that the station
                // controllers' update() loops walk toward their target.
                info.put("targetOrbitalDistance", sso.targetOrbitalDistance);
                info.put("gravity", station.getProperties().getGravitationalMultiplier());
                info.put("targetGravity", sso.targetGravity);
                info.put("rotationEast", station.getDeltaRotation(net.minecraft.util.EnumFacing.EAST));
                info.put("rotationUp", station.getDeltaRotation(net.minecraft.util.EnumFacing.UP));
                info.put("rotationNorth", station.getDeltaRotation(net.minecraft.util.EnumFacing.NORTH));
                info.put("targetRPH0", sso.targetRotationsPerHour[0]);
                info.put("targetRPH1", sso.targetRotationsPerHour[1]);
                info.put("targetRPH2", sso.targetRotationsPerHour[2]);
            }
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        if ("set-dest".equalsIgnoreCase(args[0]) && args.length >= 3) {
            // /stellurgytest station set-dest <id> <destDimId>
            int id = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int destDim = ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE);
            ISpaceObject station = SpaceObjectManager.getSpaceManager().getSpaceStation(id);
            if (station == null) {
                ProbeShared.send(sender, "{\"error\":\"station not found\",\"id\":" + id + "}");
                return;
            }
            int before = station.getDestOrbitingBody();
            station.setDestOrbitingBody(destDim);
            ProbeShared.send(sender, "{\"ok\":true,\"id\":" + id + ",\"before\":" + before
                    + ",\"after\":" + station.getDestOrbitingBody() + "}");
            return;
        }
        if ("set-anchor".equalsIgnoreCase(args[0]) && args.length >= 3) {
            // /stellurgytest station set-anchor <id> <true|false>
            int id = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            boolean anchored = Boolean.parseBoolean(args[2]);
            ISpaceObject station = SpaceObjectManager.getSpaceManager().getSpaceStation(id);
            if (station == null) {
                ProbeShared.send(sender, "{\"error\":\"station not found\",\"id\":" + id + "}");
                return;
            }
            boolean before = station.isAnchored();
            station.setIsAnchored(anchored);
            ProbeShared.send(sender, "{\"ok\":true,\"id\":" + id + ",\"before\":" + before
                    + ",\"after\":" + station.isAnchored() + "}");
            return;
        }
        if ("set-parent".equalsIgnoreCase(args[0]) && args.length >= 3) {
            // /stellurgytest station set-parent <id> <parentDimId>
            // Wires the station's DimensionProperties parent so that
            // travel-cost calculations have a non-null reference frame.
            // Fresh stations from /stellurgytest station create start with
            // parentPlanet = INVALID_PLANET (clone of
            // defaultSpaceDimensionProperties), which makes
            // TileWarpController.getTravelCost return Integer.MAX_VALUE
            // and useFuel(...) return 0 -> warp refused.
            int id = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int parentDim = ProbeShared.parseIntOr(args[2], 0);
            ISpaceObject station = SpaceObjectManager.getSpaceManager().getSpaceStation(id);
            if (station == null) {
                ProbeShared.send(sender, "{\"error\":\"station not found\",\"id\":" + id + "}");
                return;
            }
            dev.stannismod.stellurgy.dimension.DimensionProperties parentProps =
                    dev.stannismod.stellurgy.dimension.DimensionManager.getInstance()
                            .getDimensionProperties(parentDim);
            if (parentProps == null) {
                ProbeShared.send(sender, "{\"error\":\"unknown parent dim\",\"dim\":" + parentDim + "}");
                return;
            }
            dev.stannismod.stellurgy.dimension.DimensionProperties stationProps =
                    (dev.stannismod.stellurgy.dimension.DimensionProperties) station.getProperties();
            stationProps.setParentPlanet(parentProps, false);
            ProbeShared.send(sender, "{\"ok\":true,\"id\":" + id + ",\"parentDim\":" + parentDim + "}");
            return;
        }
        if ("add-pad".equalsIgnoreCase(args[0]) && args.length >= 4) {
            // /stellurgytest station add-pad <id> <x> <z> [name]
            int id = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int z = ProbeShared.parseIntOr(args[3], 0);
            String name = args.length >= 5 ? args[4] : "pad-" + x + "-" + z;
            ISpaceObject st = SpaceObjectManager.getSpaceManager().getSpaceStation(id);
            if (!(st instanceof SpaceStationObject)) {
                ProbeShared.send(sender, "{\"error\":\"station not found or wrong type\",\"id\":" + id + "}");
                return;
            }
            SpaceStationObject sso = (SpaceStationObject) st;
            sso.addLandingPad(x, z, name);
            ProbeShared.send(sender, "{\"ok\":true,\"id\":" + id + ",\"x\":" + x + ",\"z\":" + z
                    + ",\"name\":\"" + ProbeShared.escapeJson(name) + "\",\"padCount\":"
                    + sso.getLandingPads().size() + "}");
            return;
        }
        if ("remove-pad".equalsIgnoreCase(args[0]) && args.length >= 4) {
            // /stellurgytest station remove-pad <id> <x> <z>
            int id = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int z = ProbeShared.parseIntOr(args[3], 0);
            ISpaceObject st = SpaceObjectManager.getSpaceManager().getSpaceStation(id);
            if (!(st instanceof SpaceStationObject)) {
                ProbeShared.send(sender, "{\"error\":\"station not found or wrong type\",\"id\":" + id + "}");
                return;
            }
            SpaceStationObject sso = (SpaceStationObject) st;
            int before = sso.getLandingPads().size();
            sso.removeLandingPad(x, z);
            int after = sso.getLandingPads().size();
            ProbeShared.send(sender, "{\"ok\":true,\"id\":" + id + ",\"removed\":"
                    + (before - after) + ",\"padCount\":" + after + "}");
            return;
        }
        if ("unpack-copy".equalsIgnoreCase(args[0]) && args.length == 9) {
            ISpaceObject station = SpaceObjectManager.getSpaceManager().getSpaceStation(Integer.parseInt(args[1]));
            if (!(station instanceof SpaceStationObject)) {
                ProbeShared.send(sender, "{\"error\":\"station not found or wrong type\"}");
                return;
            }
            net.minecraft.world.WorldServer source = sender.getServer().getWorld(Integer.parseInt(args[2]));
            if (source == null) {
                ProbeShared.send(sender, "{\"error\":\"module source world is not loaded\"}");
                return;
            }
            net.minecraft.util.math.AxisAlignedBB volume = new net.minecraft.util.math.AxisAlignedBB(
                    Integer.parseInt(args[3]), Integer.parseInt(args[4]), Integer.parseInt(args[5]),
                    Integer.parseInt(args[6]), Integer.parseInt(args[7]), Integer.parseInt(args[8]));
            dev.stannismod.stellurgy.util.StorageChunk module = dev.stannismod.stellurgy.util.StorageChunk.copyWorldBB(source, volume);
            ((SpaceStationObject) station).onModuleUnpack(module);
            ProbeShared.send(sender, "{\"ok\":true,\"moduleTiles\":" + module.getTileEntityList().size() + "}");
            return;
        }
        if ("ports".equalsIgnoreCase(args[0]) && args.length >= 2) {
            int id = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            ISpaceObject station = SpaceObjectManager.getSpaceManager().getSpaceStation(id);
            if (!(station instanceof SpaceStationObject)) {
                ProbeShared.send(sender, "{\"error\":\"station not found or wrong type\",\"id\":" + id + "}");
                return;
            }
            net.minecraft.nbt.NBTTagCompound saved = new net.minecraft.nbt.NBTTagCompound();
            station.writeToNbt(saved);
            if (!saved.hasKey("dockingPositons", net.minecraftforge.common.util.Constants.NBT.TAG_LIST)) {
                ProbeShared.send(sender, "{\"error\":\"station writer omitted docking positions\",\"id\":" + id + "}");
                return;
            }
            net.minecraft.nbt.NBTTagList list = saved.getTagList("dockingPositons", net.minecraftforge.common.util.Constants.NBT.TAG_COMPOUND);
            List<Map<String, Object>> ports = new ArrayList<>();
            for (int n = 0; n < list.tagCount(); n++) {
                net.minecraft.nbt.NBTTagCompound port = list.getCompoundTagAt(n);
                int[] position = port.getIntArray("pos");
                if (position.length != 3) {
                    ProbeShared.send(sender, "{\"error\":\"station writer emitted an invalid port position\",\"id\":" + id + "}");
                    return;
                }
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("x", position[0]); row.put("y", position[1]); row.put("z", position[2]);
                row.put("portId", port.getString("id"));
                ports.add(row);
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("ok", true); result.put("id", id); result.put("ports", ports);
            ProbeShared.send(sender, new com.google.gson.Gson().toJson(result));
            return;
        }
        if ("pads".equalsIgnoreCase(args[0]) && args.length >= 2) {
            // /stellurgytest station pads <id> — dump all landing pads
            int id = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            ISpaceObject st = SpaceObjectManager.getSpaceManager().getSpaceStation(id);
            if (!(st instanceof SpaceStationObject)) {
                ProbeShared.send(sender, "{\"error\":\"station not found or wrong type\",\"id\":" + id + "}");
                return;
            }
            SpaceStationObject sso = (SpaceStationObject) st;
            StringBuilder builder = new StringBuilder("{\"id\":");
            builder.append(id).append(",\"pads\":[");
            boolean first = true;
            for (dev.stannismod.stellurgy.util.StationLandingLocation pad : sso.getLandingPads()) {
                if (!first) builder.append(',');
                first = false;
                dev.stannismod.stellurgy.libvulpes.util.HashedBlockPosition pos = pad.getPos();
                builder.append("{\"x\":").append(pos.x)
                        .append(",\"z\":").append(pos.z)
                        .append(",\"occupied\":").append(pad.getOccupied())
                        .append(",\"allowAutoLand\":").append(pad.getAllowedForAutoLand());
                if (pad.getName() != null) {
                    builder.append(",\"name\":\"")
                            .append(ProbeShared.escapeJson(pad.getName())).append('"');
                }
                builder.append('}');
            }
            builder.append("]}");
            ProbeShared.send(sender, builder.toString());
            return;
        }
        if ("dock".equalsIgnoreCase(args[0]) && args.length >= 2) {
            // /stellurgytest station dock <id> [commit] — mirror production
            // getNextLandingPad(true): find the next free auto-land pad
            // and mark it occupied. Returns the chosen pad's pos or an
            // error if no free pad was available.
            int id = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            boolean commit = args.length < 3 || Boolean.parseBoolean(args[2]);
            ISpaceObject st = SpaceObjectManager.getSpaceManager().getSpaceStation(id);
            if (!(st instanceof SpaceStationObject)) {
                ProbeShared.send(sender, "{\"error\":\"station not found or wrong type\",\"id\":" + id + "}");
                return;
            }
            SpaceStationObject sso = (SpaceStationObject) st;
            dev.stannismod.stellurgy.libvulpes.util.HashedBlockPosition pad = sso.getNextLandingPad(commit);
            if (pad == null) {
                ProbeShared.send(sender, "{\"ok\":false,\"reason\":\"no free landing pad\",\"id\":" + id
                        + ",\"padCount\":" + sso.getLandingPads().size() + "}");
                return;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"id\":" + id + ",\"x\":" + pad.x
                    + ",\"z\":" + pad.z + ",\"commit\":" + commit + "}");
            return;
        }
        if ("undock".equalsIgnoreCase(args[0]) && args.length >= 4) {
            // /stellurgytest station undock <id> <x> <z> — set the named pad free
            // (setPadStatus(x, z, false) — production calls this when a
            // rocket lifts off from a station pad).
            int id = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int z = ProbeShared.parseIntOr(args[3], 0);
            ISpaceObject st = SpaceObjectManager.getSpaceManager().getSpaceStation(id);
            if (!(st instanceof SpaceStationObject)) {
                ProbeShared.send(sender, "{\"error\":\"station not found or wrong type\",\"id\":" + id + "}");
                return;
            }
            SpaceStationObject sso = (SpaceStationObject) st;
            sso.setPadStatus(x, z, false);
            ProbeShared.send(sender, "{\"ok\":true,\"id\":" + id + ",\"x\":" + x + ",\"z\":" + z + "}");
            return;
        }
        if ("set-autoland".equalsIgnoreCase(args[0]) && args.length >= 5) {
            // /stellurgytest station set-autoland <id> <x> <z> <true|false>
            int id = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int z = ProbeShared.parseIntOr(args[3], 0);
            boolean allowed = Boolean.parseBoolean(args[4]);
            ISpaceObject st = SpaceObjectManager.getSpaceManager().getSpaceStation(id);
            if (!(st instanceof SpaceStationObject)) {
                ProbeShared.send(sender, "{\"error\":\"station not found or wrong type\",\"id\":" + id + "}");
                return;
            }
            SpaceStationObject sso = (SpaceStationObject) st;
            sso.setLandingPadAutoLandStatus(x, z, allowed);
            ProbeShared.send(sender, "{\"ok\":true,\"id\":" + id + ",\"x\":" + x + ",\"z\":" + z
                    + ",\"allowAutoLand\":" + allowed + "}");
            return;
        }
        if ("controller-set-target".equalsIgnoreCase(args[0]) && args.length >= 7) {
            // /stellurgytest station controller-set-target <dim> <x> <y> <z> <id> <value>
            //
            // drive the production setter pathway on one of the
            // three station controllers (TileStationAltitudeController /
            // GravityController / OrientationController). The tile
            // implements ISliderBar.setProgress(id, value) which writes
            // through to ((SpaceStationObject)station).targetXxx — the
            // same write the GUI's slider input ultimately produces.
            //
            // The probe bypasses the GUI/network round-trip and reaches
            // setProgress directly. Tests can then force-tick the tile
            // and observe the station's actual orbitalDistance/gravity/
            // rotation walking toward the target.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            int progressId = ProbeShared.parseIntOr(args[5], 0);
            int value = ProbeShared.parseIntOr(args[6], 0);
            net.minecraft.world.WorldServer world =
                    net.minecraftforge.fml.common.FMLCommonHandler.instance()
                            .getMinecraftServerInstance().getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (!(tile instanceof dev.stannismod.stellurgy.libvulpes.inventory.modules.ISliderBar)) {
                ProbeShared.send(sender, "{\"error\":\"tile not ISliderBar\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            dev.stannismod.stellurgy.libvulpes.inventory.modules.ISliderBar slider =
                    (dev.stannismod.stellurgy.libvulpes.inventory.modules.ISliderBar) tile;
            slider.setProgress(progressId, value);
            int readback = slider.getProgress(progressId);
            ProbeShared.send(sender, "{\"ok\":true,\"tileClass\":\""
                    + ProbeShared.escapeJson(tile.getClass().getName())
                    + "\",\"progressId\":" + progressId
                    + ",\"value\":" + value
                    + ",\"readback\":" + readback + "}");
            return;
        }
        if ("at".equalsIgnoreCase(args[0]) && args.length >= 4) {
            // /stellurgytest station at <x> <y> <z> — report the station (if any) that
            // SpaceObjectManager.getSpaceStationFromBlockCoords resolves for these
            // block coords. Used by the L5 repro (centre grid cell must map to no
            // station, not falsely to station 1 via the radius-0 index quirk).
            int x = ProbeShared.parseIntOr(args[1], 0);
            int y = ProbeShared.parseIntOr(args[2], 0);
            int z = ProbeShared.parseIntOr(args[3], 0);
            ISpaceObject at = SpaceObjectManager.getSpaceManager()
                    .getSpaceStationFromBlockCoords(new BlockPos(x, y, z));
            ProbeShared.send(sender, "{\"ok\":true,\"x\":" + x + ",\"y\":" + y + ",\"z\":" + z
                    + ",\"stationAtPos\":" + (at == null ? "null" : at.getId()) + "}");
            return;
        }
        if ("controller-set-redstone".equalsIgnoreCase(args[0]) && args.length >= 6) {
            // /stellurgytest station controller-set-redstone <dim> <x> <y> <z> <ON|OFF|INVERTED>
            //
            // C142 repro helper. Reflects a station controller's private
            // `redstoneControl` module and sets its RedstoneState so a force-tick
            // exercises the redstone branch of update() (the GUI toggle path is
            // client-only). With the altitude controller in ON and no redstone wiring
            // (power 0), the redstone branch writes targetOrbitalDistance = f(0): the
            // buggy Math.max floored it to 190, the fixed Math.min gives 4.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            String stateName = args[5];
            net.minecraft.world.WorldServer world =
                    net.minecraftforge.fml.common.FMLCommonHandler.instance()
                            .getMinecraftServerInstance().getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (tile == null) {
                ProbeShared.send(sender, "{\"error\":\"no tile at pos\"}");
                return;
            }
            try {
                java.lang.reflect.Field field = null;
                for (Class<?> c = tile.getClass(); c != null && field == null; c = c.getSuperclass()) {
                    try {
                        field = c.getDeclaredField("redstoneControl");
                    } catch (NoSuchFieldException ignored) {
                    }
                }
                if (field == null) {
                    ProbeShared.send(sender, "{\"error\":\"no redstoneControl field\",\"tile\":\""
                            + ProbeShared.escapeJson(tile.getClass().getName()) + "\"}");
                    return;
                }
                field.setAccessible(true);
                Object module = field.get(tile);
                dev.stannismod.stellurgy.libvulpes.util.ZUtils.RedstoneState st =
                        dev.stannismod.stellurgy.libvulpes.util.ZUtils.RedstoneState.valueOf(
                                stateName.toUpperCase(java.util.Locale.ROOT));
                java.lang.reflect.Method setter = null;
                for (Class<?> c = module.getClass(); c != null && setter == null; c = c.getSuperclass()) {
                    try {
                        setter = c.getDeclaredMethod("setRedstoneState",
                                dev.stannismod.stellurgy.libvulpes.util.ZUtils.RedstoneState.class);
                    } catch (NoSuchMethodException ignored) {
                    }
                }
                if (setter == null) {
                    ProbeShared.send(sender, "{\"error\":\"no setRedstoneState method\"}");
                    return;
                }
                setter.setAccessible(true);
                setter.invoke(module, st);
                ProbeShared.send(sender, "{\"ok\":true,\"tile\":\"" + ProbeShared.escapeJson(tile.getClass().getName())
                        + "\",\"state\":\"" + ProbeShared.escapeJson(st.name()) + "\"}");
            } catch (Exception e) {
                ProbeShared.send(sender, "{\"error\":\"reflection: "
                        + ProbeShared.escapeJson(e.getClass().getSimpleName() + ": " + e.getMessage()) + "\"}");
            }
            return;
        }
        if ("warp-collision".equalsIgnoreCase(args[0]) && args.length >= 2) {
            // /stellurgytest station warp-collision <destDim> [count] — C066 repro. Creates
            // `count` stations (default 3), puts ALL into the warp orbit (WARPDIMID) with
            // an already-elapsed transition, forces the "arrived" entry branch, then
            // invokes the station server-tick handler directly and catches
            // (it never dereferences its event arg). On the buggy live for-each
            // (moveStationToBody removes the arriving station from the same list being
            // iterated) 3+ same-tick arrivals throw a ConcurrentModificationException (with
            // exactly 2 the LinkedList silently drops the 2nd instead — 3 exercises the
            // real CME). The fix iterates a snapshot copy: no throw, all stations arrive.
            int destDim = ProbeShared.parseIntOr(args[1], 0);
            int count = args.length >= 3 ? Math.max(2, ProbeShared.parseIntOr(args[2], 3)) : 3;
            SpaceObjectManager mgr = SpaceObjectManager.getSpaceManager();
            int[] ids = new int[count];
            try {
                for (int i = 0; i < count; i++) {
                    SpaceStationObject st = new SpaceStationObject();
                    st.setOrbitingBody(destDim);
                    java.lang.reflect.Field createdField =
                            SpaceStationObject.class.getDeclaredField("created");
                    createdField.setAccessible(true);
                    createdField.setBoolean(st, true);
                    mgr.registerSpaceObject(st, destDim);
                    ids[i] = st.getId();
                    st.setDestOrbitingBody(destDim);
                    mgr.moveStationToBody(st, destDim, 0); // → WARP orbit, transition = now
                }
                // Force the simplest entry branch (nextStationTransitionTick == -1 &&
                // warp list non-empty) so the loop runs deterministically.
                java.lang.reflect.Field nt =
                        SpaceObjectManager.class.getDeclaredField("nextStationTransitionTick");
                nt.setAccessible(true);
                nt.setLong(mgr, -1L);
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"setup reflection: "
                        + ProbeShared.escapeJson(e.getClass().getSimpleName() + ": " + e.getMessage()) + "\"}");
                return;
            }
            boolean threw = false;
            String exClass = "";
            try {
                dev.stannismod.stellurgy.stations.SpaceObjectManagerEvents.onServerTick(null);
            } catch (Throwable t) {
                threw = true;
                exClass = t.getClass().getSimpleName();
            }
            int arrived = 0;
            for (int id : ids) {
                ISpaceObject s = mgr.getSpaceStation(id);
                if (s != null && s.getOrbitingPlanetId() == destDim) arrived++;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"threw\":" + threw
                    + ",\"exception\":\"" + ProbeShared.escapeJson(exClass) + "\""
                    + ",\"count\":" + count + ",\"arrived\":" + arrived
                    + ",\"destDim\":" + destDim
                    + ",\"warpDimId\":" + SpaceObjectManager.WARPDIMID + "}");
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown station subcommand — try list|info <id>|"
                + "at <x> <y> <z>|"
                + "fuel <id> set|add|use <amount>|add-pad <id> <x> <z> [name]|"
                + "remove-pad <id> <x> <z>|pads <id>|dock <id> [commit]|"
                + "undock <id> <x> <z>|set-autoland <id> <x> <z> <bool>|"
                + "controller-set-target <dim> <x> <y> <z> <id> <value>|"
                + "controller-set-redstone <dim> <x> <y> <z> <ON|OFF|INVERTED>|"
                + "warp-collision <destDim>\"}");
    }

    // Satellite probes ---------------------------------------------------


    // ── TileDockingPort probes (Gap 5 — NBT + network packet round-trip) ──
    //
    // TileDockingPort stores two strings (myIdStr, targetIdStr) that
    // identify the local port + the dock-target it pairs with. The
    // strings are persisted via writeToNBT and shipped to/from the
    // client via writeDataToNetwork (id=0 -> myId, id=1 -> targetId).
    // None of the production setters is server-callable from a
    // testServer probe without going through GUI events, so we drive
    // the fields reflectively here and observe the persistence /
    // packet schema through dedicated subcommands.
    void handleDockingPort(MinecraftServer server, ICommandSender sender,
                                   String[] args) {
        if (args.length == 7 && "set-id".equalsIgnoreCase(args[0])) {
            int dim = Integer.parseInt(args[1]);
            dev.stannismod.stellurgy.tile.station.TileDockingPort port = requireDockingPort(server, sender, dim,
                    Integer.parseInt(args[2]), Integer.parseInt(args[3]), Integer.parseInt(args[4]));
            if (port == null) return;
            byte packet;
            if ("own".equals(args[5])) packet = 0;
            else if ("target".equals(args[5])) packet = 1;
            else {
                ProbeShared.send(sender, "{\"error\":\"port id role must be own or target\"}");
                return;
            }
            net.minecraft.nbt.NBTTagCompound payload = new net.minecraft.nbt.NBTTagCompound();
            payload.setString("id", args[6]);
            port.useNetworkData(net.minecraftforge.common.util.FakePlayerFactory.getMinecraft(server.getWorld(dim)),
                    net.minecraftforge.fml.relauncher.Side.SERVER, packet, payload);
            ProbeShared.send(sender, "{\"ok\":true}");
            return;
        }
        if (args.length >= 6 && "set-ids".equalsIgnoreCase(args[0])) {
            // set-ids <dim> <x> <y> <z> <myIdStr> [<targetIdStr>]
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            String myId = args[5];
            String targetId = args.length >= 7 ? args[6] : "";
            dev.stannismod.stellurgy.tile.station.TileDockingPort tile =
                    requireDockingPort(server, sender, dim, x, y, z);
            if (tile == null) return;
            try {
                java.lang.reflect.Field myF = dev.stannismod.stellurgy.tile.station
                        .TileDockingPort.class.getDeclaredField("myIdStr");
                myF.setAccessible(true);
                myF.set(tile, myId);
                java.lang.reflect.Field tF = dev.stannismod.stellurgy.tile.station
                        .TileDockingPort.class.getDeclaredField("targetIdStr");
                tF.setAccessible(true);
                tF.set(tile, targetId);
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"reflective set failed: "
                        + ProbeShared.escapeJson(e.getMessage()) + "\"}");
                return;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"myId\":\"" + ProbeShared.escapeJson(myId)
                    + "\",\"targetId\":\"" + ProbeShared.escapeJson(targetId) + "\"}");
            return;
        }
        if (args.length >= 5 && "info".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            dev.stannismod.stellurgy.tile.station.TileDockingPort tile =
                    requireDockingPort(server, sender, dim, x, y, z);
            if (tile == null) return;
            ProbeShared.send(sender, "{\"ok\":true"
                    + ",\"myId\":\"" + ProbeShared.escapeJson(tile.getMyId()) + "\""
                    + ",\"targetId\":\"" + ProbeShared.escapeJson(tile.getTargetId()) + "\"}");
            return;
        }
        if (args.length >= 5 && "nbt-roundtrip".equalsIgnoreCase(args[0])) {
            // Drive a write/read cycle through a peer tile and report
            // the peer's observed state + whether the optional NBT
            // keys were written.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            dev.stannismod.stellurgy.tile.station.TileDockingPort tile =
                    requireDockingPort(server, sender, dim, x, y, z);
            if (tile == null) return;
            net.minecraft.nbt.NBTTagCompound nbt = new net.minecraft.nbt.NBTTagCompound();
            tile.writeToNBT(nbt);
            dev.stannismod.stellurgy.tile.station.TileDockingPort peer =
                    new dev.stannismod.stellurgy.tile.station.TileDockingPort();
            // readFromNBT pulls strings off the compound. setWorld is
            // not invoked on the peer — we never let it run lifecycle
            // hooks (invalidate/onLoad), only the NBT decode.
            peer.readFromNBT(nbt);
            ProbeShared.send(sender, "{\"ok\":true"
                    + ",\"hasMyIdKey\":" + nbt.hasKey("myId")
                    + ",\"hasTargetIdKey\":" + nbt.hasKey("targetId")
                    + ",\"peerMyId\":\"" + ProbeShared.escapeJson(peer.getMyId()) + "\""
                    + ",\"peerTargetId\":\"" + ProbeShared.escapeJson(peer.getTargetId()) + "\"}");
            return;
        }
        if (args.length >= 6 && "packet-roundtrip".equalsIgnoreCase(args[0])) {
            // Drive writeDataToNetwork -> readDataFromNetwork -> observe
            // the decoded "id" string. Packet id 0 carries myIdStr,
            // packet id 1 carries targetIdStr.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            byte packetId = (byte) ProbeShared.parseIntOr(args[5], 0);
            dev.stannismod.stellurgy.tile.station.TileDockingPort tile =
                    requireDockingPort(server, sender, dim, x, y, z);
            if (tile == null) return;
            io.netty.buffer.ByteBuf buf = io.netty.buffer.Unpooled.buffer();
            tile.writeDataToNetwork(buf, packetId);
            dev.stannismod.stellurgy.tile.station.TileDockingPort peer =
                    new dev.stannismod.stellurgy.tile.station.TileDockingPort();
            net.minecraft.nbt.NBTTagCompound nbt = new net.minecraft.nbt.NBTTagCompound();
            peer.readDataFromNetwork(buf, packetId, nbt);
            ProbeShared.send(sender, "{\"ok\":true"
                    + ",\"packetId\":" + packetId
                    + ",\"bytes\":" + buf.readerIndex()
                    + ",\"decodedId\":\"" + ProbeShared.escapeJson(nbt.getString("id")) + "\"}");
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown docking-port subcommand — try "
                + "set-ids <dim> <x> <y> <z> <myId> [<targetId>] | "
                + "info <dim> <x> <y> <z> | "
                + "nbt-roundtrip <dim> <x> <y> <z> | "
                + "packet-roundtrip <dim> <x> <y> <z> <packetId>\"}");
    }


    private dev.stannismod.stellurgy.tile.station.TileDockingPort
    requireDockingPort(MinecraftServer server, ICommandSender sender,
                       int dim, int x, int y, int z) {
        net.minecraft.world.WorldServer world = server.getWorld(dim);
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
            return null;
        }
        TileEntity te = world.getTileEntity(new BlockPos(x, y, z));
        if (!(te instanceof dev.stannismod.stellurgy.tile.station.TileDockingPort)) {
            ProbeShared.send(sender, "{\"error\":\"tile is not a TileDockingPort\",\"pos\":["
                    + x + "," + y + "," + z + "]}");
            return null;
        }
        return (dev.stannismod.stellurgy.tile.station.TileDockingPort) te;
    }

    // libVulpes machine-library probes -------------------------------------

}