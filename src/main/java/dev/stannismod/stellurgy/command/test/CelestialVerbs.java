package dev.stannismod.stellurgy.command.test;

import dev.stannismod.stellurgy.Stellurgy;
import dev.stannismod.stellurgy.api.atmosphere.Atmosphere;
import dev.stannismod.stellurgy.api.fuel.FuelRegistry;
import dev.stannismod.stellurgy.api.satellite.SatelliteBase;
import dev.stannismod.stellurgy.api.stations.ISpaceObject;
import dev.stannismod.stellurgy.atmosphere.AtmosphereHandler;
import dev.stannismod.stellurgy.dimension.BodyPassport;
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
 * Celestial verbs of the stellurgytest probe command, split out of
 * TestProbeCommand as a packaging-only move: bodies and signatures are
 * unchanged, and the dispatcher reaches this family through its field
 * on TestProbeCommand.
 */
final class CelestialVerbs {
    private final TestProbeCommand probe;

    CelestialVerbs(TestProbeCommand probe) {
        this.probe = probe;
    }

    /**
     * What `space gen-install` replaced on the save's universe registry — its generator and its world
     * seed — held until `space gen-reset` puts them back. {@code null}: nothing is installed.
     */
    dev.stannismod.stellurgy.universe.IGalaxyGenerator parkedGenerator;

    long parkedWorldSeed;


    /**
     * {@code sound play <dim> <x> <y> <z> <registryPath>} — server-side
     * {@code world.playSound} of the {@link dev.stannismod.stellurgy.util.AudioRegistry}
     * SoundEvent whose registry path equals {@code <registryPath>}, exactly as
     * the production call sites do (static field reference, NOT a registry
     * lookup — an unregistered event must stay observable end-to-end on the
     * client, not be muffled here). {@code registered} reports whether the
     * event is present in {@code ForgeRegistries.SOUND_EVENTS} at send time
     * (diagnostic only; the client-side observation is the contract).
     */
    void handleSound(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length >= 6 && "play".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0), y = ProbeShared.parseIntOr(args[3], 0), z = ProbeShared.parseIntOr(args[4], 0);
            String name = args[5];
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            net.minecraft.util.SoundEvent sound = null;
            StringBuilder candidates = new StringBuilder();
            for (java.lang.reflect.Field field
                    : dev.stannismod.stellurgy.util.AudioRegistry.class.getDeclaredFields()) {
                if (!net.minecraft.util.SoundEvent.class.isAssignableFrom(field.getType())) {
                    continue;
                }
                try {
                    net.minecraft.util.SoundEvent candidate =
                            (net.minecraft.util.SoundEvent) field.get(null);
                    if (candidates.length() > 0) {
                        candidates.append(',');
                    }
                    candidates.append(candidate == null ? "null"
                            : String.valueOf(candidate.getRegistryName()));
                    // ResourceLocation lowercases the path in this MC build, so
                    // registry name and sound name are the same lowercased
                    // instance; match case-insensitively so callers may pass the
                    // declared field casing.
                    if (candidate != null && candidate.getRegistryName() != null
                            && candidate.getRegistryName().getResourcePath().equalsIgnoreCase(name)) {
                        sound = candidate;
                        break;
                    }
                } catch (IllegalAccessException e) {
                    if (candidates.length() > 0) {
                        candidates.append(',');
                    }
                    candidates.append("IAE:").append(field.getName());
                }
            }
            if (sound == null) {
                ProbeShared.send(sender, "{\"error\":\"no AudioRegistry SoundEvent with registry path\",\"name\":\""
                        + ProbeShared.escapeJson(name) + "\",\"candidates\":\"" + ProbeShared.escapeJson(candidates.toString()) + "\"}");
                return;
            }
            world.playSound(null, new BlockPos(x, y, z), sound,
                    net.minecraft.util.SoundCategory.BLOCKS, 1.0F, 1.0F);
            ProbeShared.send(sender, "{\"ok\":true"
                    + ",\"sound\":\"" + ProbeShared.escapeJson(String.valueOf(sound.getRegistryName())) + "\""
                    + ",\"registered\":" + ForgeRegistries.SOUND_EVENTS.containsKey(sound.getRegistryName())
                    + "}");
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown sound subcommand — try play <dim> <x> <y> <z> <registryPath>\"}");
    }

    // Dimension probes ----------------------------------------------------


    void handleDim(ICommandSender sender, String[] args) {
        if (args.length == 1 && "catalogue".equals(args[0])) {
            DimensionManager manager = DimensionManager.getInstance();
            java.util.List<Map<String, Object>> bodies = new java.util.ArrayList<>();
            for (int dim : manager.getRegisteredDimensions()) {
                DimensionProperties properties = manager.getDimensionProperties(dim);
                Map<String, Object> body = new LinkedHashMap<>();
                body.put("dim", dim);
                body.put("name", properties.getName());
                body.put("native", properties.isNativeDimension);
                body.put("gasGiant", properties.isGasGiant());
                body.put("parent", properties.getParentPlanet());
                bodies.add(body);
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("bodies", bodies);
            ProbeShared.send(sender, new com.google.gson.Gson().toJson(out));
            return;
        }
        if (args.length == 1 && "saved-biome-loads".equals(args[0])) {
            Object manager = DimensionManager.getInstance();
            if (!(manager instanceof SavedBiomeLoadProbe))
                throw new IllegalStateException("Saved-biome-load observation was not installed");
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("records", ((SavedBiomeLoadProbe) manager).savedBiomeLoadRecords());
            ProbeShared.send(sender, ProbeShared.jsonMap(out));
            return;
        }
        if (args.length == 2 && "biome-lists".equals(args[0])) {
            int dim = Integer.parseInt(args[1]);
            if (!DimensionManager.getInstance().isDimensionCreated(dim))
                throw new IllegalArgumentException("No registered planet " + dim);
            DimensionProperties properties = DimensionManager.getInstance().getDimensionProperties(dim);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("dim", dim);
            result.put("native", properties.isNativeDimension);
            result.put("hasSurface", properties.hasSurface());
            result.put("name", properties.getName());
            int nullEntries = 0;
            for (String kind : new String[]{"biomes", "craterBiomes"}) {
                java.util.List<String> names = new java.util.ArrayList<>();
                java.util.List<Integer> weights = new java.util.ArrayList<>();
                java.util.List<net.minecraftforge.common.BiomeManager.BiomeEntry> entries =
                        "biomes".equals(kind) ? properties.getBiomes() : properties.getCraterBiomeWeights();
                for (net.minecraftforge.common.BiomeManager.BiomeEntry entry : entries) {
                    String name = entry == null || entry.biome == null || entry.biome.getRegistryName() == null
                            ? null : entry.biome.getRegistryName().toString();
                    if (name == null) nullEntries++;
                    names.add(name);
                    weights.add(entry == null ? null : entry.itemWeight);
                }
                result.put(kind, names);
                result.put(kind + "Weights", weights);
            }
            result.put("nullBiomeEntries", nullEntries);
            ProbeShared.send(sender, ProbeShared.jsonMap(result));
            return;
        }
        if (args.length == 2 && "unload".equals(args[0])) {
            int dim = Integer.parseInt(args[1]);
            net.minecraft.world.WorldServer world = net.minecraftforge.common.DimensionManager.getWorld(dim);
            boolean releasedKeepLoaded = world != null && net.minecraftforge.common.DimensionManager.keepDimensionLoaded(dim, false);
            if (world != null) {
                net.minecraftforge.common.DimensionManager.unloadWorld(dim);
                if (!net.minecraftforge.common.DimensionManager.isWorldQueuedToUnload(dim)) {
                    if (releasedKeepLoaded) net.minecraftforge.common.DimensionManager.keepDimensionLoaded(dim, true);
                    throw new IllegalStateException("Forge refused to queue world " + dim + " for unloading: players="
                            + world.playerEntities.size() + ", persistentChunks="
                            + net.minecraftforge.common.ForgeChunkManager.getPersistentChunksFor(world).size()
                            + ", keepsSpawn=" + world.provider.getDimensionType().shouldLoadSpawn());
                }
            }
            ProbeShared.send(sender, "{\"ok\":true,\"loaded\":" + (world != null) + ",\"releasedKeepLoaded\":" + releasedKeepLoaded
                    + ",\"queueDelayTicks\":" + net.minecraftforge.common.ForgeModContainer.dimensionUnloadQueueDelay + "}");
            return;
        }
        if (args.length == 0 || "list".equalsIgnoreCase(args[0])) {
            Integer[] stellurgyDims = DimensionManager.getInstance().getRegisteredDimensions();
            Integer[] forgeDims = net.minecraftforge.common.DimensionManager.getStaticDimensionIDs();

            StringBuilder builder = new StringBuilder("{");
            builder.append("\"stellurgyDimensions\":[");
            for (int i = 0; i < stellurgyDims.length; i++) {
                if (i > 0) builder.append(',');
                builder.append(stellurgyDims[i]);
            }
            builder.append("],\"forgeDimensions\":[");
            for (int i = 0; i < forgeDims.length; i++) {
                if (i > 0) builder.append(',');
                builder.append(forgeDims[i]);
            }
            builder.append("]}");
            ProbeShared.send(sender, builder.toString());
            return;
        }
        if ("time".equalsIgnoreCase(args[0]) && args.length >= 2) {
            // Per-dimension clock readout — worldTime is per-dim on Stellurgy planets
            // (StellurgyDimensionWorldInfo), so this is the probe that can
            // tell a planet's clock apart from the overworld's. Lazily loads +
            // pins the dim like the weather probes, so a fresh dim can be read.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            if (dim == Integer.MIN_VALUE) {
                ProbeShared.send(sender, "{\"error\":\"invalid dim id\",\"value\":\"" + args[1] + "\"}");
                return;
            }
            net.minecraftforge.common.DimensionManager.keepDimensionLoaded(dim, true);
            if (net.minecraftforge.common.DimensionManager.getWorld(dim) == null) {
                net.minecraftforge.common.DimensionManager.initDimension(dim);
            }
            net.minecraft.world.WorldServer world = sender.getServer() != null
                    ? sender.getServer().getWorld(dim) : null;
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("dim", dim);
            map.put("worldInfoClass", world.getWorldInfo().getClass().getName());
            // The time of day the world READS — a body's turn at the space clock, through the provider — and the
            // space clock and the world's age read at the same instant, so a test can tell a skip (the clock
            // moves against the age) from ticks going by (both move together).
            map.put("worldTime", world.getWorldTime());
            map.put("storedWorldTime", world.getWorldInfo().getWorldTime());
            map.put("totalTime", world.getWorldInfo().getWorldTotalTime());
            map.put("spaceClock", dev.stannismod.stellurgy.space.SpaceSubsystem.spaceClock());
            map.put("rotationalPeriod",
                    world.provider instanceof dev.stannismod.stellurgy.api.IPlanetaryProvider
                            ? ((dev.stannismod.stellurgy.api.IPlanetaryProvider) world.provider)
                              .getRotationalPeriod(null)
                            : 24000);
            map.put("isDaytime", world.provider.isDaytime());
            ProbeShared.send(sender, ProbeShared.jsonMap(map));
            return;
        }
        if ("info".equalsIgnoreCase(args[0]) && args.length >= 2) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            if (dim == Integer.MIN_VALUE) {
                ProbeShared.send(sender, "{\"error\":\"invalid dim id\",\"value\":\"" + args[1] + "\"}");
                return;
            }
            net.minecraft.world.WorldServer world = net.minecraftforge.common.DimensionManager.getWorld(dim);
            DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dim);
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("dim", dim);
            info.put("loaded", world != null);
            info.put("providerClass", world != null ? world.provider.getClass().getName() : "null");
            info.put("biomeProviderClass", (world != null && world.getBiomeProvider() != null)
                    ? world.getBiomeProvider().getClass().getName() : "null");
            info.put("chunkGeneratorClass", ProbeShared.chunkGeneratorClassOf(world));
            info.put("saveDir", (world != null && world.provider.getSaveFolder() != null)
                    ? world.provider.getSaveFolder() : "null");
            // The world-generation identity this dimension PUBLISHES through the vanilla WorldInfo
            // API — the channel a foreign WorldType reads when it configures itself. It is reported
            // next to the overworld's own value because the failure mode is not "wrong name" but
            // "somebody else's name": a secondary world's WorldInfo delegates both of these, so a
            // planet can silently answer with the save's world type and an empty options string.
            info.put("worldType", (world != null && world.getWorldInfo().getTerrainType() != null)
                    ? world.getWorldInfo().getTerrainType().getName() : "null");
            info.put("generatorOptions", world != null ? world.getWorldInfo().getGeneratorOptions() : "null");
            net.minecraft.world.WorldServer overworld = net.minecraftforge.common.DimensionManager.getWorld(0);
            info.put("overworldWorldType", (overworld != null && overworld.getWorldInfo().getTerrainType() != null)
                    ? overworld.getWorldInfo().getTerrainType().getName() : "null");
            info.put("overworldGeneratorOptions",
                    overworld != null ? overworld.getWorldInfo().getGeneratorOptions() : "null");
            info.put("isStellurgyPlanet", DimensionManager.getInstance().isDimensionCreated(dim));
            // World spawn exactly as the SERVER holds it — the same expression
            // vanilla packs into SPacketSpawnPosition at PlayerList:1044. A
            // client-side read of the same three numbers is the discriminator
            // for whether that packet reached the client at all.
            //
            // For Stellurgy planets this reports the OVERWORLD's spawn: WorldServerMulti
            // installs a DerivedWorldInfo whose getSpawnX/Y/Z delegate, and
            // StellurgyDimensionWorldInfo passes straight through. That is a fact about
            // the dimension, not a probe limitation.
            if (world != null) {
                net.minecraft.util.math.BlockPos spawn = world.getSpawnPoint();
                info.put("spawnX", spawn.getX());
                info.put("spawnY", spawn.getY());
                info.put("spawnZ", spawn.getZ());
            }
            if (props != null) {
                info.put("name", props.getName());
                info.put("terrainSource", props.getTerrainSource().name());
                info.put("rotationalPeriod", props.getRotationalPeriod());
                info.put("atmosphereDensity", props.getAtmosphereDensity());
                info.put("gravity", props.getGravitationalMultiplier());
                info.put("orbitalDistance", props.getOrbitalDist());
            }
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        // dim here — everything that decides what the SENDER's own world is and what sky it draws,
        // in one answer. A sky complaint has two opposite causes and they are indistinguishable by
        // eye: the right world drawing the wrong sky, or a SLOT world drawing its (correct) cell sky
        // over terrain it should not be reading. The pair that splits them is providerClass + saveDir
        // — a slot provider names a `advRocketry/spacepool/...` folder and a bound cell key, a planet
        // provider names neither — so both are reported side by side rather than one at a time.
        if ("here".equalsIgnoreCase(args[0])) {
            net.minecraft.world.World world = sender.getEntityWorld();
            int dim = world.provider.getDimension();
            Map<String, Object> here = new LinkedHashMap<>();
            here.put("dim", dim);
            here.put("providerClass", world.provider.getClass().getName());
            here.put("dimensionType", world.provider.getDimensionType().getName());
            here.put("saveDir", world.provider.getSaveFolder() == null
                    ? "null" : world.provider.getSaveFolder());
            here.put("chunkGeneratorClass", ProbeShared.chunkGeneratorClassOf(
                    world instanceof net.minecraft.world.WorldServer
                            ? (net.minecraft.world.WorldServer) world : null));
            here.put("isStellurgyPlanet", DimensionManager.getInstance().isDimensionCreated(dim));
            here.put("isSlotProvider",
                    world.provider instanceof dev.stannismod.stellurgy.space.WorldProviderSpaceSlot);
            String boundCell = dev.stannismod.stellurgy.space.SpaceSlotPool.cellKeyFor(dim);
            here.put("boundCell", boundCell == null ? "null" : boundCell);
            here.put("worldTime", world.getWorldInfo().getWorldTime());
            here.put("biome", world.getBiome(sender.getPosition()).getRegistryName() == null
                    ? "null" : world.getBiome(sender.getPosition()).getRegistryName().toString());
            // Whether the body feed keys THIS dim at all. Read off the server-side producer, not the
            // client render map (that one is @SideOnly(CLIENT) and does not exist on a dedicated
            // server). The cell sky draws its boundary ring unconditionally, so a keyed entry is not
            // required for the ring to appear — but a dim that is keyed while not being a cell is a
            // defect of its own, and it is worth seeing beside the rest.
            dev.stannismod.stellurgy.space.SpaceSubsystem hereStack = probe.space.liveStack();
            dev.stannismod.stellurgy.space.SpaceManager spaceHere =
                    hereStack == null ? null : hereStack.manager;
            here.put("feedKeysThisDim", spaceHere != null
                    && spaceHere.loadedCells().containsValue(dim));
            ProbeShared.send(sender, ProbeShared.jsonMap(here));
            return;
        }
        if ("celestial-angle".equalsIgnoreCase(args[0]) && args.length >= 3) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            if (dim == Integer.MIN_VALUE) {
                ProbeShared.send(sender, "{\"error\":\"invalid dim id\",\"value\":\"" + args[1] + "\"}");
                return;
            }
            long worldTime = ProbeShared.parseLongOr(args[2], Long.MIN_VALUE);
            if (worldTime == Long.MIN_VALUE) {
                ProbeShared.send(sender, "{\"error\":\"invalid worldTime\",\"value\":\"" + args[2] + "\"}");
                return;
            }
            net.minecraft.world.WorldServer world = net.minecraftforge.common.DimensionManager.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            // Pure computation — provider math is read-only at this entry point,
            // so callers can probe the same (dim, worldTime) twice and rely on
            // bit-for-bit identical results.
            float angle = world.provider.calculateCelestialAngle(worldTime, 0.0f);
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("dim", dim);
            info.put("worldTime", worldTime);
            info.put("partialTicks", 0.0f);
            info.put("angle", angle);
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        if ("load".equalsIgnoreCase(args[0]) && args.length >= 2) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            if (dim == Integer.MIN_VALUE) {
                ProbeShared.send(sender, "{\"error\":\"invalid dim id\",\"value\":\"" + args[1] + "\"}");
                return;
            }
            // Mirror the keepDimensionLoaded + initDimension idiom used by the
            // weather/worldgen probes — pin the dim so Stellurgy's per-tick unload
            // doesn't drop it again immediately after load.
            net.minecraftforge.common.DimensionManager.keepDimensionLoaded(dim, true);
            if (net.minecraftforge.common.DimensionManager.getWorld(dim) == null) {
                net.minecraftforge.common.DimensionManager.initDimension(dim);
            }
            net.minecraft.world.WorldServer world = net.minecraftforge.common.DimensionManager.getWorld(dim);
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("dim", dim);
            info.put("loaded", world != null);
            info.put("providerClass", world != null ? world.provider.getClass().getName() : "null");
            info.put("isStellurgyPlanet", DimensionManager.getInstance().isDimensionCreated(dim));
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        if ("planetdefs-path".equalsIgnoreCase(args[0])) {
            // /stellurgytest dim planetdefs-path — absolute path of the world's
            // advRocketry/planetDefs.xml, so a multi-boot test can edit it
            // between boots (C129: delete a <planet> node; C130: bump a star's
            // numPlanets) to simulate a hand-edited / restored / reset config.
            java.io.File saveRoot = net.minecraftforge.common.DimensionManager.getCurrentSaveRootDirectory();
            java.io.File xml = new java.io.File(saveRoot,
                    dev.stannismod.stellurgy.dimension.DimensionManager.workingPath + "/planetDefs.xml");
            ProbeShared.send(sender, "{\"ok\":true,\"path\":\"" + ProbeShared.escapeJson(xml.getAbsolutePath())
                    + "\",\"exists\":" + xml.exists() + "}");
            return;
        }
        if ("set-spawn".equalsIgnoreCase(args[0]) && args.length >= 5) {
            // /stellurgytest dim set-spawn <dim> <x> <y> <z> — move a world's spawn
            // WITHOUT the SPacketSpawnPosition broadcast that vanilla
            // /setworldspawn performs (CommandSetDefaultSpawnpoint:62). That
            // broadcast tells every connected client the new value directly,
            // which would mask whether the login / dim-transfer path carries it.
            // Reads the value back so a caller can detect a swallowed write:
            // StellurgyDimensionWorldInfo.setSpawn is an empty override, so this is a
            // no-op on Stellurgy planet dims — set dim 0 and let the DerivedWorldInfo
            // delegation carry it.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE);
            int y = ProbeShared.parseIntOr(args[3], Integer.MIN_VALUE);
            int z = ProbeShared.parseIntOr(args[4], Integer.MIN_VALUE);
            if (dim == Integer.MIN_VALUE || x == Integer.MIN_VALUE
                    || y == Integer.MIN_VALUE || z == Integer.MIN_VALUE) {
                ProbeShared.send(sender, "{\"error\":\"usage: /stellurgytest dim set-spawn <dim> <x> <y> <z>\"}");
                return;
            }
            net.minecraft.world.WorldServer world = net.minecraftforge.common.DimensionManager.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"dimension not loaded\",\"dim\":" + dim + "}");
                return;
            }
            world.setSpawnPoint(new net.minecraft.util.math.BlockPos(x, y, z));
            net.minecraft.util.math.BlockPos after = world.getSpawnPoint();
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("ok", true);
            result.put("dim", dim);
            result.put("spawnX", after.getX());
            result.put("spawnY", after.getY());
            result.put("spawnZ", after.getZ());
            ProbeShared.send(sender, ProbeShared.jsonMap(result));
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown dim subcommand\"}");
    }


    /**
     * {@code first-probe fall} — the save's one fall as its global storage holds it: {@code phase}, the
     * overworld time of the first login ({@code firstLoginTick}, negative while nobody has logged in), whether
     * the crater is {@code laid}, and from the entry on the {@code fall}'s world, entry tick, landing block,
     * player, length in ticks and the {@code record} it carries, counted: whether it has its {@code orbit},
     * its {@code readings} and {@code journal} entries, and the {@code packReadings} and {@code packNotes} a
     * pack added. Read through the storage's own load, never {@code ProbeFall.get}, which
     * creates the data when it is absent; a save with none answers {@code stored:false}.
     */
    void handleFirstProbe(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length < 1 || !"fall".equalsIgnoreCase(args[0])) {
            ProbeShared.send(sender, ProbeShared.jsonError("usage: /stellurgytest first-probe fall"));
            return;
        }
        net.minecraft.world.WorldServer overworld = server.getWorld(0);
        dev.stannismod.stellurgy.probe.ProbeFall data = overworld == null ? null
                : (dev.stannismod.stellurgy.probe.ProbeFall) overworld.getMapStorage().getOrLoadData(
                        dev.stannismod.stellurgy.probe.ProbeFall.class, dev.stannismod.stellurgy.probe.ProbeFall.DATA_NAME);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("stored", data != null);
        if (data != null) {
            out.put("phase", data.phase().name());
            out.put("firstLoginTick", data.firstLoginTick());
            out.put("laid", data.laid());
            if (data.fall().isPresent()) {
                dev.stannismod.stellurgy.probe.ProbeFall.Fall fall = data.fall().get();
                Map<String, Object> f = new LinkedHashMap<>();
                f.put("dim", fall.dimension);
                f.put("entryTick", fall.entryTick);
                f.put("x", fall.landing.getX());
                f.put("y", fall.landing.getY());
                f.put("z", fall.landing.getZ());
                f.put("player", fall.player);
                f.put("ticks", fall.placement().ticks());
                net.minecraft.nbt.NBTTagCompound nbt = fall.record();
                dev.stannismod.stellurgy.probe.ProbeRecord record = dev.stannismod.stellurgy.probe.ProbeRecord.readFromNBT(nbt);
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("orbit", record.orbit().isPresent());
                r.put("readings", record.readings().readings().size());
                r.put("journal", record.journal().entries().size());
                dev.stannismod.stellurgy.probe.ProbePack pack = nbt.hasKey(dev.stannismod.stellurgy.probe.ProbeRecord.PACK_KEY)
                        ? dev.stannismod.stellurgy.probe.ProbePack.readFromNBT(
                                nbt.getCompoundTag(dev.stannismod.stellurgy.probe.ProbeRecord.PACK_KEY))
                        : dev.stannismod.stellurgy.probe.ProbePack.NONE;
                r.put("packReadings", pack.readings().size());
                r.put("packNotes", pack.notes().size());
                f.put("record", r);
                out.put("fall", f);
            }
        }
        ProbeShared.send(sender, ProbeShared.jsonMap(out));
    }

    // Planet/weather probes ----------------------------------------------


    void handlePlanet(ICommandSender sender, String[] args) {
        // What a TIER-1 launch pad standing on one world may be aimed at, asked of the production
        // gate rather than re-derived here: a real rocket in the standing world answers
        // IPlanetDefiner.isPlanetKnown, and the two halves are reported beside it so a red test says
        // WHICH of them moved - the pack's floor or what this body has learned.
        if (args.length >= 3 && "knowledge".equalsIgnoreCase(args[0])) {
            int standingDim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int targetDim = ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE);
            net.minecraft.world.World here = net.minecraftforge.common.DimensionManager
                    .getWorld(standingDim);
            DimensionProperties target = DimensionManager.getInstance()
                    .getDimensionPropertiesOrNull(targetDim);
            DimensionProperties standing = DimensionManager.getInstance()
                    .getDimensionPropertiesOrNull(standingDim);
            if (here == null || target == null) {
                ProbeShared.send(sender, "{\"error\":\"standing world not loaded or unknown target\"}");
                return;
            }
            dev.stannismod.stellurgy.entity.EntityRocket rocket =
                    new dev.stannismod.stellurgy.entity.EntityRocket(here);
            ProbeShared.send(sender, "{\"standing\":" + standingDim + ",\"target\":" + targetDim
                    + ",\"known\":" + rocket.isPlanetKnown(target)
                    + ",\"global\":" + DimensionManager.getInstance().isPlanetKnown(targetDim)
                    + ",\"local\":" + (standing != null && standing.isPlanetKnownHere(targetDim))
                    + ",\"research\":"
                    + dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig()
                    .planetsMustBeDiscovered
                    + "}");
            return;
        }

        if (args.length >= 2 && "info".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dim);
            if (props == null) {
                ProbeShared.send(sender, "{\"error\":\"unknown planet\",\"dim\":" + dim + "}");
                return;
            }
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("dim", dim);
            info.put("name", props.getName());
            info.put("starId", props.getStarId());
            // Whether the star OBJECT this body holds is the one registered under its starId. The id
            // alone cannot say: a body bound to a private copy of its star reports the right id while
            // every identity comparison (a warp's "same system", a star's own planet list) and every
            // edit to the registered star passes it by.
            info.put("starIsRegistered", props.getStar() != null
                    && props.getStar() == DimensionManager.getInstance().getStar(props.getStarId()));
            info.put("parent", props.getParentPlanet());
            // Whether this id is the galaxy's one Moon id, and whether the body is the mod's own world
            // rather than another mod's: the two facts the atmosphere handler's registration asks about
            // a world besides its surface.
            info.put("isMoon", dim == DimensionManager.getInstance().getMoonId());
            info.put("isNative", props.isNativeDimension);
            info.put("atmosphereDensity", props.getAtmosphereDensity());
            info.put("gravity", props.getGravitationalMultiplier());
            // The body's BULK, in Earth units. Reported because zero is a real state that is
            // invisible in every other field here: a body with no radius is drawn at the marker size
            // at every range and carries the flat proximity shell instead of an atmosphere, while its
            // name, gravity and pressure all read exactly as they should.
            info.put("mass", props.getMass());
            info.put("radius", props.getRadius());
                info.put("orbitalDistance", props.getOrbitalDist());
            // The body's LIVE angle on its orbit, in radians — the field the orbit tick advances and
            // every in-plane geometry (a warp's price, a map's placement) is computed from. Read at
            // the moment of this reply; it moves every tick.
            info.put("orbitTheta", props.getOrbitTheta());
            info.put("rotationalPeriod", props.getRotationalPeriod());
            info.put("hasRings", props.hasRings);
            info.put("hasOxygen", props.hasOxygen());
            // What the outdoor air is made of, by substance, in the composition's own unit.
            info.put("gases", gasesOf(props.getAir()));
            // What a gas harvester here is offered, by gas name in the order it is offered — the
            // planet's own answer, not one rebuilt from "gases" above.
            List<String> harvestable = new java.util.ArrayList<>();
            for (dev.stannismod.stellurgy.atmosphere.gas.Gas gas : props.getHarvestableGases()) {
                harvestable.add(gas.name());
            }
            info.put("harvestable", harvestable);
            info.put("seaLevel", props.getSeaLevel());
            info.put("rainStartLength", props.getRainStartLength());
            info.put("thunderStartLength", props.getThunderStartLength());
            info.put("rainMarker", props.getRainMarker());
            info.put("thunderMarker", props.getThunderMarker());
            info.put("averageTemperature", props.getAverageTemp());
            info.put("genType", props.getGenType());
            IBlockState ocean = props.getOceanBlock();
            // null is meaningful — vanilla water fallback — so emit explicitly.
            info.put("oceanBlock",
                    ocean == null ? null : ocean.getBlock().getRegistryName().toString());
            info.put("skyColor", ProbeShared.floatArrayToList(props.skyColor));
            info.put("sunriseSunsetColors", ProbeShared.floatArrayToList(props.sunriseSunsetColors));
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        // stellurgytest planet authored <dim> — READ-ONLY, STRICT. What the running game holds for a
        // body that a pack's planetDefs.xml described, in the fields the loader DECIDES rather than
        // copies: its place in the hierarchy (parent AND children, because the link is two-sided and
        // either half can be lost alone), the clamped atmosphere and gravity, the terrain source and
        // world type, whether its authored weather engages its own cycle, and the laser-drill ore
        // list as resolved stacks. Unlike `planet info` this resolves through the STRICT lookup, so an
        // id naming no body answers `found:false` instead of describing the overworld.
        if (args.length >= 2 && "authored".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            DimensionProperties props = DimensionManager.getInstance().getDimensionPropertiesOrNull(dim);
            if (props == null) {
                ProbeShared.send(sender, "{\"dim\":" + dim + ",\"found\":false}");
                return;
            }
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("dim", dim);
            info.put("found", true);
            info.put("name", props.getName());
            info.put("parent", props.getParentPlanet());
            List<Integer> children = new java.util.ArrayList<>(props.getChildPlanets());
            Collections.sort(children);
            info.put("children", children);
            info.put("atmosphereDensity", props.getAtmosphereDensity());
            info.put("gravity", props.getGravitationalMultiplier());
            // The body's bulk beside its gravity, from ONE read: whether a stated gravity survived the
            // mass and radius stated after it is a comparison of these three.
            info.put("mass", props.getMass());
            info.put("radius", props.getRadius());
            info.put("gasGiant", props.isGasGiant());
            // The distance the file states (from what the body orbits) beside the distance production
            // ANSWERS from the star, which for a moon is its parent's and for a planet its own.
            info.put("orbitalDistance", props.getParentOrbitalDistance());
            info.put("solarOrbitalDistance", props.getSolarOrbitalDistance());
            info.put("terrainSource", props.getTerrainSource().name());
            info.put("terrainWorldType", props.getTerrainWorldType());
            info.put("usesCustomWorldInfo", props.usesCustomWorldInfo());
            String head = ProbeShared.jsonMap(info);
            StringBuilder out = new StringBuilder(head.substring(0, head.length() - 1))
                    .append(",\"laserDrillOres\":[");
            for (int i = 0; i < props.laserDrillOres.size(); i++) {
                net.minecraft.item.ItemStack ore = props.laserDrillOres.get(i);
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("item", ore.getItem().getRegistryName() == null
                        ? "null" : ore.getItem().getRegistryName().toString());
                m.put("meta", ore.getMetadata());
                m.put("count", ore.getCount());
                out.append(i > 0 ? "," : "").append(ProbeShared.jsonMap(m));
            }
            out.append("]}");
            ProbeShared.send(sender, out.toString());
            return;
        }
        // stellurgytest planet named <name> — READ-ONLY. Every REGISTERED dimension whose body
        // carries exactly this name, so a body whose id the pack did not state (and the allocator
        // chose) can be found by what the pack DID state. A list, never "the first": two bodies of
        // one name are an answer, not a lookup to resolve.
        if (args.length >= 2 && "named".equalsIgnoreCase(args[0])) {
            String wanted = args[1];
            List<Integer> dims = new java.util.ArrayList<>();
            for (Integer registered : DimensionManager.getInstance().getRegisteredDimensions()) {
                DimensionProperties props = DimensionManager.getInstance()
                        .getDimensionPropertiesOrNull(registered);
                if (props != null && wanted.equals(props.getName())) {
                    dims.add(registered);
                }
            }
            Collections.sort(dims);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("name", wanted);
            out.put("dims", dims);
            ProbeShared.send(sender, ProbeShared.jsonMap(out));
            return;
        }
        // stellurgytest planet set-temp <dim> <kelvin>
        // The generated average temperature is what decides a planet's atmosphere band, and the
        // hottest band (>= 900 K with an atmosphere) is the one that converts blocks on contact.
        // A test cannot wait for the generator to roll such a planet, so it authors one.
        if (args.length >= 3 && "set-temp".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int kelvin = ProbeShared.parseIntOr(args[2], -1);
            DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dim);
            if (props == null || kelvin < 0) {
                ProbeShared.send(sender, "{\"error\":\"unknown planet or bad temperature\",\"dim\":" + dim
                        + ",\"kelvin\":" + kelvin + "}");
                return;
            }
            props.setAverageTemp(kelvin);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("dim", dim);
            out.put("averageTemperature", props.getAverageTemp());
            out.put("hasOxygen", props.hasOxygen());
            out.put("atmosphereDensity", props.getAtmosphereDensity());
            out.put("atmosphere", props.getAtmosphere().getUnlocalizedName());
            ProbeShared.send(sender, ProbeShared.jsonMap(out));
            return;
        }
        // stellurgytest planet add-gas <dim> <gasName> <amount>
        // Puts real gas into a planet's air through the exchange production uses (the terraformer's),
        // so a test can give a world a trace of something its derivation never would — or put back,
        // exactly, the air a snapshot recorded. <amount> is in the composition's own unit, the one
        // `planet info`'s "gases" reports.
        if (args.length >= 4 && "add-gas".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            dev.stannismod.stellurgy.atmosphere.gas.Gas gas =
                    dev.stannismod.stellurgy.atmosphere.gas.GasRegistry.byName(args[2]);
            long amount = ProbeShared.parseLongOr(args[3], -1L);
            DimensionProperties props = DimensionManager.getInstance().getDimensionPropertiesOrNull(dim);
            if (props == null || gas == null || amount <= 0L) {
                ProbeShared.send(sender, "{\"error\":\"unknown planet, unknown gas or non-positive amount\",\"dim\":"
                        + dim + ",\"gas\":\"" + ProbeShared.escapeJson(args[2]) + "\",\"amount\":" + amount + "}");
                return;
            }
            dev.stannismod.stellurgy.atmosphere.AirState portion =
                    dev.stannismod.stellurgy.atmosphere.AirState.vacuum();
            portion.add(gas, amount, props.getAverageTemp());
            props.addToAtmosphere(portion);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("dim", dim);
            out.put("hasOxygen", props.hasOxygen());
            out.put("atmosphereDensity", props.getAtmosphereDensity());
            out.put("gases", gasesOf(props.getAir()));
            ProbeShared.send(sender, ProbeShared.jsonMap(out));
            return;
        }
        // orbit-line <dim>: a world's atmosphere<->orbit line as production reads it. Absence is a value:
        // `line` and `entryCeiling` are null for a world that has no line.
        // state-orbit-line <dim> <blocks>|unset: the planet file's own <orbitHeight> for it, stated or
        // cleared, then the same reading - how a mechanics test arranges a low line without writing a
        // whole galaxy. Two verbs, so that a read and a write differ by NAME: the e2e census admits the
        // first and refuses the second, and it cannot read arguments.
        boolean stating = "state-orbit-line".equalsIgnoreCase(args.length > 0 ? args[0] : "");
        if (args.length >= 2 && ("orbit-line".equalsIgnoreCase(args[0]) || stating)) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            DimensionProperties props = DimensionManager.getInstance().getDimensionPropertiesOrNull(dim);
            if (props == null) {
                ProbeShared.send(sender, "{\"error\":\"unknown planet\",\"dim\":" + dim + "}");
                return;
            }
            if (stating != (args.length >= 3)) {
                ProbeShared.send(sender, "{\"error\":\"orbit-line <dim> reads; state-orbit-line <dim> <blocks>|unset"
                        + " states\",\"dim\":" + dim + "}");
                return;
            }
            if (stating) {
                int stated = "unset".equalsIgnoreCase(args[2]) ? BodyPassport.ORBIT_HEIGHT_UNSET
                        : ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE);
                if (stated == Integer.MIN_VALUE) {
                    ProbeShared.send(sender, "{\"error\":\"the line is a whole number of blocks or 'unset'\",\"dim\":"
                            + dim + "}");
                    return;
                }
                props.setOrbitHeight(stated);
            }
            java.util.OptionalInt line = DimensionManager.getInstance().orbitLineOf(dim);
            net.minecraft.world.World world = net.minecraftforge.common.DimensionManager.getWorld(dim);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("dim", dim);
            out.put("stated", props.hasCustomOrbitHeight());
            out.put("radius", props.getRadius());
            out.put("line", line.isPresent() ? (Object) line.getAsInt() : null);
            out.put("loaded", world != null);
            out.put("entryCeiling", line.isPresent() && world != null
                    ? (Object) dev.stannismod.stellurgy.space.ShipEntryController.effectiveEntryCeiling(
                    line.getAsInt(),
                    dev.stannismod.stellurgy.integration.vs.VSIntegration.shipYPositionMaximum(world))
                    : null);
            ProbeShared.send(sender, ProbeShared.jsonMap(out));
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown planet subcommand\"}");
    }


    /**
     * For a living entity: its health, and the type of the damage it last took — vanilla keeps that
     * for 40 ticks after the hit and answers none after, so "none" means no hit in the last two
     * seconds, not no hit ever. Empty for anything not alive in that sense.
     */
    static String livingFields(net.minecraft.entity.Entity entity) {
        if (!(entity instanceof net.minecraft.entity.EntityLivingBase)) {
            return "";
        }
        net.minecraft.entity.EntityLivingBase living = (net.minecraft.entity.EntityLivingBase) entity;
        net.minecraft.util.DamageSource last = living.getLastDamageSource();
        return ",\"health\":" + living.getHealth()
                + ",\"lastDamageType\":\"" + (last == null ? "none" : ProbeShared.escapeJson(last.getDamageType())) + "\"";
    }


    /**
     * A composition as {@code {gasName: amount}}, the amount in the composition's own unit.
     */
    private static Map<String, Object> gasesOf(dev.stannismod.stellurgy.atmosphere.AirState air) {
        Map<String, Object> gases = new LinkedHashMap<>();
        for (Map.Entry<dev.stannismod.stellurgy.atmosphere.gas.Gas, Long> entry : air.composition().entrySet()) {
            gases.put(entry.getKey().name(), entry.getValue());
        }
        return gases;
    }


    void handleWeather(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length >= 2 && "get".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            // Same pinning as `weather set` — ensures we observe the same
            // WorldServer instance that previous /stellurgytest weather set wrote to.
            net.minecraftforge.common.DimensionManager.keepDimensionLoaded(dim, true);
            if (net.minecraftforge.common.DimensionManager.getWorld(dim) == null) {
                net.minecraftforge.common.DimensionManager.initDimension(dim);
            }
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            net.minecraft.world.storage.WorldInfo info = world.getWorldInfo();
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("dim", dim);
            map.put("worldInfoClass", info.getClass().getName());
            map.put("isRaining", info.isRaining());
            map.put("isThundering", info.isThundering());
            map.put("rainTime", info.getRainTime());
            map.put("thunderTime", info.getThunderTime());
            map.put("cleanWeatherTime", info.getCleanWeatherTime());
            map.put("rainStrength", world.getRainStrength(1.0f));
            map.put("thunderStrength", world.getThunderStrength(1.0f));
            ProbeShared.send(sender, ProbeShared.jsonMap(map));
            return;
        }
        if (args.length >= 4 && "set".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            String mode = args[2].toLowerCase();
            int ticks = ProbeShared.parseIntOr(args[3], 0);
            // Pin the dim loaded so Stellurgy's per-tick unload doesn't drop our
            // weather state before the test reads it back.
            net.minecraftforge.common.DimensionManager.keepDimensionLoaded(dim, true);
            if (net.minecraftforge.common.DimensionManager.getWorld(dim) == null) {
                net.minecraftforge.common.DimensionManager.initDimension(dim);
            }
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            net.minecraft.world.storage.WorldInfo info = world.getWorldInfo();
            switch (mode) {
                case "clear":
                    info.setRaining(false);
                    info.setThundering(false);
                    info.setCleanWeatherTime(ticks);
                    break;
                case "rain":
                    // Resetting cleanWeatherTime is mandatory — otherwise the
                    // server's updateWeatherBody() forces isRaining=false next
                    // tick (cleanWeatherTime > 0 => forced clear).
                    info.setCleanWeatherTime(0);
                    info.setRaining(true);
                    info.setThundering(false);
                    info.setRainTime(ticks);
                    break;
                case "thunder":
                    info.setCleanWeatherTime(0);
                    info.setRaining(true);
                    info.setThundering(true);
                    info.setRainTime(ticks);
                    info.setThunderTime(ticks);
                    break;
                default:
                    ProbeShared.send(sender, "{\"error\":\"unknown weather mode\",\"mode\":\"" + mode + "\"}");
                    return;
            }
            // A trailing "now": the weather is at full strength (or gone) on the next tick, instead of fading
            // in by a hundredth a tick - vanilla answers "is it raining" only past a fifth, and a scenario
            // that follows another's rain would otherwise start in its darkened, fading sky.
            boolean now = args.length >= 5 && "now".equalsIgnoreCase(args[4]);
            if (now) {
                // The setters are client-only in vanilla, so the fields are written by name; both the current
                // and the previous value, or the next tick interpolates back from the old one.
                float rain = info.isRaining() ? 1.0F : 0.0F;
                float thunder = info.isThundering() ? 1.0F : 0.0F;
                Class<net.minecraft.world.World> w = net.minecraft.world.World.class;
                net.minecraftforge.fml.common.ObfuscationReflectionHelper.setPrivateValue(w, world, rain, "field_73004_o");
                net.minecraftforge.fml.common.ObfuscationReflectionHelper.setPrivateValue(w, world, rain, "field_73003_n");
                net.minecraftforge.fml.common.ObfuscationReflectionHelper.setPrivateValue(w, world, thunder, "field_73017_q");
                net.minecraftforge.fml.common.ObfuscationReflectionHelper.setPrivateValue(w, world, thunder, "field_73018_p");
                // Writing both strengths hides the transition from WorldServer.updateWeather's
                // delta detector, so its ordinary weather packets must accompany this instant setter.
                server.getPlayerList().sendPacketToAllPlayersInDimension(
                        new net.minecraft.network.play.server.SPacketChangeGameState(info.isRaining() ? 1 : 2, 0), dim);
                server.getPlayerList().sendPacketToAllPlayersInDimension(
                        new net.minecraft.network.play.server.SPacketChangeGameState(7, rain), dim);
                server.getPlayerList().sendPacketToAllPlayersInDimension(
                        new net.minecraft.network.play.server.SPacketChangeGameState(8, thunder), dim);
            }
            ProbeShared.send(sender, "{\"ok\":true,\"dim\":" + dim + ",\"mode\":\"" + mode + "\",\"ticks\":" + ticks
                    + ",\"now\":" + now + "}");
            return;
        }
        // weather set-marker <dim> <rainMarker> <thunderMarker> — set the planet's
        // XML-style weather markers at runtime and refresh usesCustomWorldInfo().
        // A non-default marker (e.g. rain=-1 = forced-clear) makes the custom
        // weather cycle eligible to run, which is what we toggle the config against.
        if (args.length >= 4 && "set-marker".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int rainMarker = ProbeShared.parseIntOr(args[2], 0);
            int thunderMarker = ProbeShared.parseIntOr(args[3], 0);
            dev.stannismod.stellurgy.dimension.DimensionProperties props =
                    dev.stannismod.stellurgy.dimension.DimensionManager.getInstance()
                            .getDimensionProperties(dim);
            if (props == null) {
                ProbeShared.send(sender, "{\"error\":\"no dimension properties\",\"dim\":" + dim + "}");
                return;
            }
            props.setRainMarker(rainMarker);
            props.setThunderMarker(thunderMarker);
            props.updateCustomWorldInfo();
            ProbeShared.send(sender, "{\"ok\":true,\"dim\":" + dim
                    + ",\"rainMarker\":" + props.getRainMarker()
                    + ",\"thunderMarker\":" + props.getThunderMarker()
                    + ",\"usesCustomWorldInfo\":" + props.usesCustomWorldInfo() + "}");
            return;
        }
        // weather tick-provider <dim> [n] — call WorldProvider.updateWeather()
        // directly n times (default 1), bypassing the natural per-tick schedule.
        // This is the production weather-cycle entry point; driving it lets a test
        // observe whether the custom planet cycle runs (config on) or delegates to
        // vanilla (config off) without waiting on real ticks.
        if (args.length >= 2 && "tick-provider".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int n = args.length >= 3 ? ProbeShared.parseIntOr(args[2], 1) : 1;
            net.minecraftforge.common.DimensionManager.keepDimensionLoaded(dim, true);
            if (net.minecraftforge.common.DimensionManager.getWorld(dim) == null) {
                net.minecraftforge.common.DimensionManager.initDimension(dim);
            }
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            for (int i = 0; i < n; i++) {
                world.provider.updateWeather();
            }
            ProbeShared.send(sender, "{\"ok\":true,\"dim\":" + dim + ",\"ticks\":" + n
                    + ",\"providerClass\":\"" + world.provider.getClass().getName() + "\"}");
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown weather subcommand\"}");
    }

    // Rocket probes ------------------------------------------------------


    /**
     * {@code /stellurgytest gravity field-at <dim> <x> <y> <z>} — READ: the sum of every gravity field at a
     * world point, in g on world axes, as production's resolution answers it ({@code GravityResolution#fieldAt}).
     */
    void handleGravity(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length >= 5 && "field-at".equalsIgnoreCase(args[0])) {
            WorldServer world = server.getWorld(ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            net.minecraft.util.math.Vec3d f = dev.stannismod.stellurgy.gravity.GravityResolution.fieldAt(world,
                    new net.minecraft.util.math.Vec3d(ProbeShared.parseDoubleOr(args[2], 0), ProbeShared.parseDoubleOr(args[3], 0),
                            ProbeShared.parseDoubleOr(args[4], 0)));
            ProbeShared.send(sender, "{\"ok\":true,\"x\":" + f.x + ",\"y\":" + f.y + ",\"z\":" + f.z + "}");
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"usage: gravity field-at <dim> <x> <y> <z>\"}");
    }


    /**
     * {@code /stellurgytest star <get|set-blackhole> <starId> [value]} — reads or
     * mutates a {@link dev.stannismod.stellurgy.api.dimension.solar.StellarBody}'s
     * black-hole flag via reflection. Used to flip the
     * default Sol star (id 0) into a black hole so a station orbiting it
     * satisfies {@code TileBlackHoleGenerator.isAroundBlackHole()}.
     *
     * <p>Tests MUST restore the original flag in {@code @After} — otherwise
     * subsequent methods on the shared harness inherit a black-hole Sol
     * which corrupts unrelated sky-render and orbital-mechanics paths.</p>
     */
    void handleStar(ICommandSender sender, String[] args) {
        if (args.length == 0) {
            ProbeShared.send(sender, "{\"error\":\"missing subcommand — try get <starId> | set-blackhole <starId> <true|false>\"}");
            return;
        }
        if ("get".equalsIgnoreCase(args[0]) && args.length >= 2) {
            int id = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            dev.stannismod.stellurgy.api.dimension.solar.StellarBody star =
                    DimensionManager.getInstance().getStar(id);
            if (star == null) {
                ProbeShared.send(sender, "{\"error\":\"star not found\",\"id\":" + id + "}");
                return;
            }
            // planets/planetDims report what is ATTACHED to this star object, which is not the same
            // question as which dimensions name it. A body carries a starId from the moment it is
            // parsed, but it enters the star's own map only when setStar resolves a REGISTERED star —
            // so a catalogue can be full of bodies that name a star none of which the star holds, and
            // everything downstream that walks getPlanets() (the system body list, the cell sky, the
            // navigation crystal) sees an almost-empty system. Reporting the two counts side by side
            // is what makes that state visible instead of merely puzzling.
            java.util.List<dev.stannismod.stellurgy.api.dimension.IDimensionProperties> attached =
                    star.getPlanets();
            StringBuilder dims = new StringBuilder("[");
            int named = 0;
            for (int probeDim : DimensionManager.getInstance().getRegisteredDimensions()) {
                DimensionProperties p = DimensionManager.getInstance().getDimensionProperties(probeDim);
                if (p != null && p.getStarId() == id) {
                    named++;
                }
            }
            for (int i = 0; attached != null && i < attached.size(); i++) {
                if (i > 0) {
                    dims.append(',');
                }
                dims.append(attached.get(i).getId());
            }
            dims.append(']');
            // The BODY the star holds under each id, by name, beside the ids above. The star keys its
            // bodies by dimension id, so it can hold a different body under an id than the
            // dimension registry does — and the id alone cannot show that.
            StringBuilder bodies = new StringBuilder("[");
            for (int i = 0; attached != null && i < attached.size(); i++) {
                Map<String, Object> body = new LinkedHashMap<>();
                body.put("dim", attached.get(i).getId());
                body.put("name", attached.get(i).getName());
                bodies.append(i > 0 ? "," : "").append(ProbeShared.jsonMap(body));
            }
            bodies.append(']');
            ProbeShared.send(sender, "{\"ok\":true,\"id\":" + id
                    + ",\"planetBodies\":" + bodies
                    + ",\"isBlackHole\":" + star.isBlackHole()
                    + ",\"planets\":" + (attached == null ? 0 : attached.size())
                    + ",\"numPlanets\":" + star.getNumPlanets()
                    // How many bodies this system's retinue may hold. Reported because a zero here is
                    // indistinguishable, from outside, from a system that genuinely has nothing: both
                    // draw a sky with a star and whatever was authored, and only this field says which
                    // of the two you are looking at.
                    + ",\"maxRetinue\":" + star.getMaxRetinueBodies()
                    // In EARTH masses — the unit a body's mass is in, and so the one a sphere of
                    // influence (a mass ratio) is computed in.
                    + ",\"massEarths\":" + dev.stannismod.stellurgy.util.AstronomicalBodyHelper.starMassEarths(star)
                    + ",\"dimsNamingThisStar\":" + named
                    + ",\"planetDims\":" + dims
                    + ",\"name\":\"" + ProbeShared.escapeJson(String.valueOf(star.getName())) + "\"}");
            return;
        }
        if ("set-blackhole".equalsIgnoreCase(args[0]) && args.length >= 3) {
            int id = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            boolean value = Boolean.parseBoolean(args[2]);
            dev.stannismod.stellurgy.api.dimension.solar.StellarBody star =
                    DimensionManager.getInstance().getStar(id);
            if (star == null) {
                ProbeShared.send(sender, "{\"error\":\"star not found\",\"id\":" + id + "}");
                return;
            }
            boolean before = star.isBlackHole();
            star.setBlackHole(value);
            ProbeShared.send(sender, "{\"ok\":true,\"id\":" + id
                    + ",\"before\":" + before + ",\"after\":" + star.isBlackHole() + "}");
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown subcommand — try get <starId> | set-blackhole <starId> <true|false>\"}");
    }

    // Terraforming probe -------------------------------------------------


    void handleTerraforming(ICommandSender sender, String[] args) {
        if (args.length == 4 && "heavy-column".equals(args[0])) {
            int dim = Integer.parseInt(args[1]), x = Integer.parseInt(args[2]), z = Integer.parseInt(args[3]);
            net.minecraft.world.World world = net.minecraftforge.common.DimensionManager.getWorld(dim);
            dev.stannismod.stellurgy.util.TerraformingHelper helper = world == null ? null : dev.stannismod.stellurgy.util.TerraformingHelper.of(world);
            if (helper == null) throw new IllegalStateException("Requires a loaded world and initialized native terraforming helper");
            BlockPos position = new BlockPos(x, 0, z);
            net.minecraft.world.biome.Biome target = helper.chunkMgrTerraformed.getBiome(position);
            dev.stannismod.stellurgy.util.BiomeHandler.terraform(world, target, position, false, dim);
            ProbeShared.send(sender, "{\"ok\":true,\"dim\":" + dim + ",\"x\":" + x + ",\"z\":" + z + "}");
            return;
        }
        // terraforming mark <dim> <cx> <cz>: record that chunk as fully terraformed in the world's own
        // record — progress for a test to watch being kept or retired. Loaded worlds only.
        if (args.length >= 4 && "mark".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            net.minecraft.world.World world = net.minecraftforge.common.DimensionManager.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            dev.stannismod.stellurgy.dimension.TerraformingRecord record =
                    dev.stannismod.stellurgy.dimension.TerraformingRecord.of(world);
            record.markTerraformed(new net.minecraft.util.math.ChunkPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0)));
            ProbeShared.send(sender, "{\"ok\":true,\"dim\":" + dim + ",\"chunksFullyTerraformed\":"
                    + record.terraformedChunks().size() + "}");
            return;
        }
        // terraforming load-helper <dim>: what a terraforming terminal or drill does before it works a
        // planet — the production `load_terraforming_helper(false)`. Loaded worlds only.
        if (args.length >= 2 && "load-helper".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            if (net.minecraftforge.common.DimensionManager.getWorld(dim) == null
                    || !DimensionManager.getInstance().isDimensionCreated(dim)) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded or not a planet\",\"dim\":" + dim + "}");
                return;
            }
            DimensionManager.getInstance().getDimensionProperties(dim).load_terraforming_helper(false);
            ProbeShared.send(sender, "{\"ok\":true,\"dim\":" + dim + "}");
            return;
        }
        if (args.length >= 2 && "info".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dim);
            if (props == null) {
                ProbeShared.send(sender, "{\"error\":\"dim not registered\",\"dim\":" + dim + "}");
                return;
            }
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("dim", dim);
            info.put("name", props.getName());
            info.put("originalAtmosphere", ProbeShared.reflectInt(props, "originalAtmosphereDensity"));
            info.put("currentAtmosphere", props.getAtmosphereDensity());
            // Terraforming state lives in the planet's world, so it is readable only while that
            // world is loaded.
            net.minecraft.world.World world = net.minecraftforge.common.DimensionManager.getWorld(dim);
            info.put("worldLoaded", world != null);
            if (world != null) {
                dev.stannismod.stellurgy.dimension.TerraformingRecord record =
                        dev.stannismod.stellurgy.dimension.TerraformingRecord.of(world);
                info.put("protectingBlockCount", record.protectingBlocks().size());
                info.put("chunksFullyTerraformed", record.terraformedChunks().size());
                info.put("chunksFullyBiomeChanged", record.biomeChangedChunks().size());
                info.put("helperPresent",
                        dev.stannismod.stellurgy.util.TerraformingHelper.of(world) != null);
            }
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        if (args.length >= 3 && "set-density".equalsIgnoreCase(args[0])) {
            // terraforming set-density <dim> <newDensity>
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int density = ProbeShared.parseIntOr(args[2], -1);
            DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dim);
            if (props == null) {
                ProbeShared.send(sender, "{\"error\":\"dim not registered\",\"dim\":" + dim + "}");
                return;
            }
            int before = props.getAtmosphereDensity();
            props.setAtmosphereDensity(density);
            ProbeShared.send(sender, "{\"ok\":true,\"dim\":" + dim
                    + ",\"oldDensity\":" + before
                    + ",\"newDensity\":" + props.getAtmosphereDensity() + "}");
            return;
        }
        if (args.length >= 5 && "terminal-info".equalsIgnoreCase(args[0])) {
            // surface TileTerraformingTerminal state for tests.
            // Reads: was_enabled_last_tick (per-tick redstone+chip gate),
            // BlockTileTerraformer STATE property (player-visible
            // "is terraforming" block-model variant), hasValidBiomeChanger()
            // (cached recognition of the loaded chip).
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            net.minecraft.world.WorldServer world = net.minecraftforge.fml.common
                    .FMLCommonHandler.instance().getMinecraftServerInstance().getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (!(tile instanceof dev.stannismod.stellurgy.tile.satellite.TileTerraformingTerminal)) {
                ProbeShared.send(sender, "{\"error\":\"tile not TileTerraformingTerminal\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            dev.stannismod.stellurgy.tile.satellite.TileTerraformingTerminal terminal =
                    (dev.stannismod.stellurgy.tile.satellite.TileTerraformingTerminal) tile;
            boolean wasEnabled = terminal.was_enabled_last_tick;
            boolean blockStateOn;
            try {
                blockStateOn = world.getBlockState(new BlockPos(x, y, z))
                        .getValue(dev.stannismod.stellurgy.block.BlockTileTerraformer.STATE);
            } catch (IllegalArgumentException e) {
                blockStateOn = false;
            }
            boolean hasValidChip = terminal.hasValidBiomeChanger();
            boolean redstone = world.isBlockIndirectlyGettingPowered(new BlockPos(x, y, z)) != 0;
            ProbeShared.send(sender, "{\"ok\":true"
                    + ",\"wasEnabledLastTick\":" + wasEnabled
                    + ",\"blockStateOn\":" + blockStateOn
                    + ",\"hasValidBiomeChanger\":" + hasValidChip
                    + ",\"redstonePower\":" + redstone + "}");
            return;
        }
        if (args.length >= 6 && "terminal-load-chip".equalsIgnoreCase(args[0])) {
            // load a programmed ItemBiomeChanger into a placed
            // TileTerraformingTerminal's slot 0. Mirrors the player flow:
            // a biomechanger chip whose NBT points to a registered
            // SatelliteBiomeChanger on the same dim as the terminal. The
            // satellite must already exist on the dim — typically created
            // via `/stellurgytest satellite-builder build <dim> biomeChanger`,
            // which echoes the satellite id this probe takes as `satId`.
            //
            // After loading, the terminal's hasValidBiomeChanger() flips
            // to true on the next tick (gated additionally by redstone
            // power for was_enabled_last_tick).
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            long satId = Long.parseLong(args[5]);
            net.minecraft.world.WorldServer world = net.minecraftforge.fml.common
                    .FMLCommonHandler.instance().getMinecraftServerInstance().getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (!(tile instanceof dev.stannismod.stellurgy.tile.satellite.TileTerraformingTerminal)) {
                ProbeShared.send(sender, "{\"error\":\"tile not TileTerraformingTerminal\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dim);
            if (props == null) {
                ProbeShared.send(sender, "{\"error\":\"dim not registered\",\"dim\":" + dim + "}");
                return;
            }
            dev.stannismod.stellurgy.api.satellite.SatelliteBase sat = props.getSatellite(satId);
            if (sat == null) {
                ProbeShared.send(sender, "{\"error\":\"satellite not registered on dim\","
                        + "\"dim\":" + dim + ",\"satId\":" + satId + "}");
                return;
            }
            if (!(sat instanceof dev.stannismod.stellurgy.satellite.SatelliteBiomeChanger)) {
                ProbeShared.send(sender, "{\"error\":\"satellite is not a SatelliteBiomeChanger\","
                        + "\"satClass\":\"" + sat.getClass().getName() + "\"}");
                return;
            }
            net.minecraft.item.Item chip =
                    dev.stannismod.stellurgy.api.StellurgyItems.itemBiomeChanger;
            net.minecraft.item.ItemStack stack = new net.minecraft.item.ItemStack(chip, 1, 0);
            net.minecraft.nbt.NBTTagCompound nbt = new net.minecraft.nbt.NBTTagCompound();
            nbt.setString("satelliteName", sat.getName());
            nbt.setInteger("dimId", dim);
            nbt.setLong("satelliteId", satId);
            stack.setTagCompound(nbt);
            ((dev.stannismod.stellurgy.tile.satellite.TileTerraformingTerminal) tile)
                    .setInventorySlotContents(0, stack);
            ProbeShared.send(sender, "{\"ok\":true,\"satId\":" + satId + ",\"dim\":" + dim
                    + ",\"chipItem\":\"" + chip.getRegistryName() + "\"}");
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown terraforming subcommand — try info <dim> | set-density <dim> <value> | terminal-info <dim> <x> <y> <z> | terminal-load-chip <dim> <x> <y> <z> <satId>\"}");
    }

    // Worldgen probe -----------------------------------------------------


    /**
     * The four commonest entries of a histogram, biggest first, as {@code "name xN"} joined by
     * commas. A survey over four thousand columns would otherwise answer with a wall of ones.
     */
    private static String topHistogramString(Map<String, Integer> histogram) {
        java.util.List<Map.Entry<String, Integer>> entries =
                new java.util.ArrayList<Map.Entry<String, Integer>>(histogram.entrySet());
        java.util.Collections.sort(entries, new java.util.Comparator<Map.Entry<String, Integer>>() {
            @Override
            public int compare(Map.Entry<String, Integer> a, Map.Entry<String, Integer> b) {
                return b.getValue() - a.getValue();
            }
        });
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < entries.size() && i < 4; i++) {
            if (i > 0) {
                out.append(", ");
            }
            out.append(entries.get(i).getKey()).append(" x").append(entries.get(i).getValue());
        }
        if (entries.size() > 4) {
            out.append(", +").append(entries.size() - 4).append(" more");
        }
        return out.toString();
    }


    void handleWorldgen(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length == 2 && "load-and-hold-world".equals(args[0])) {
            int dim = Integer.parseInt(args[1]);
            if (!net.minecraftforge.common.DimensionManager.isDimensionRegistered(dim))
                throw new IllegalStateException("Fixture dimension has no Forge registration: " + dim);
            boolean loadedBefore = net.minecraftforge.common.DimensionManager.getWorld(dim) != null;
            net.minecraftforge.common.DimensionManager.keepDimensionLoaded(dim, true);
            net.minecraftforge.common.DimensionManager.initDimension(dim);
            net.minecraft.world.WorldServer world = net.minecraftforge.common.DimensionManager.getWorld(dim);
            if (world == null) throw new IllegalStateException("Forge did not initialize the registered fixture world: " + dim);
            ProbeShared.send(sender, "{\"ok\":true,\"dim\":" + dim + ",\"loadedBefore\":" + loadedBefore
                    + ",\"providerClass\":\"" + ProbeShared.escapeJson(world.provider.getClass().getName()) + "\"}");
            return;
        }
        if (args.length == 3 && "saving".equals(args[0])) {
            int dim = Integer.parseInt(args[1]);
            if (!"true".equals(args[2]) && !"false".equals(args[2])) throw new IllegalArgumentException("Expected an explicit saving-enabled boolean");
            net.minecraft.world.WorldServer world = net.minecraftforge.common.DimensionManager.getWorld(dim);
            if (world == null) throw new IllegalStateException("Fixture world is not loaded: " + dim);
            boolean previous = !world.disableLevelSaving;
            world.disableLevelSaving = !Boolean.parseBoolean(args[2]);
            ProbeShared.send(sender, "{\"ok\":true,\"savingPreviouslyEnabled\":" + previous + ",\"savingEnabled\":" + !world.disableLevelSaving + "}");
            return;
        }
        if (args.length == 4 && "forget-unsaved-chunk".equals(args[0])) {
            int dim = Integer.parseInt(args[1]), x = Integer.parseInt(args[2]), z = Integer.parseInt(args[3]);
            net.minecraft.world.WorldServer world = net.minecraftforge.common.DimensionManager.getWorld(dim);
            if (world == null || !world.disableLevelSaving) throw new IllegalStateException("Requires a loaded fixture world with saving explicitly disabled");
            net.minecraft.world.gen.ChunkProviderServer provider = world.getChunkProvider();
            if (provider.chunkLoader.isChunkGeneratedAt(x, z)) throw new IllegalStateException("Refusing to forget a saved chunk; this fixture never deletes region data");
            Chunk chunk = provider.getLoadedChunk(x, z);
            if (chunk == null) throw new IllegalStateException("Fixture chunk is not loaded");
            if (!world.playerEntities.isEmpty() || world.getPersistentChunks().containsKey(new net.minecraft.util.math.ChunkPos(x, z)))
                throw new IllegalStateException("Refusing to forget a player-owned or forced fixture chunk");
            chunk.onUnload();
            provider.id2ChunkMap.remove(net.minecraft.util.math.ChunkPos.asLong(x, z));
            world.updateEntities();
            ProbeShared.send(sender, "{\"ok\":true,\"loadedAfter\":" + provider.chunkExists(x, z)
                    + ",\"savedAfter\":" + provider.chunkLoader.isChunkGeneratedAt(x, z) + "}");
            return;
        }
        if (args.length == 4 && "load-chunk".equals(args[0])) {
            int dim = Integer.parseInt(args[1]);
            int x = Integer.parseInt(args[2]);
            int z = Integer.parseInt(args[3]);
            WorldServer world = net.minecraftforge.common.DimensionManager.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            boolean generatedBefore = world.getChunkProvider().isChunkGeneratedAt(x, z);
            Chunk chunk = world.getChunkProvider().provideChunk(x, z);
            ProbeShared.send(sender, "{\"ok\":true,\"generatedBefore\":" + generatedBefore + ",\"chunkX\":" + chunk.x
                    + ",\"chunkZ\":" + chunk.z + "}");
            return;
        }
        if (args.length >= 3 && "configure-surface".equals(args[0])) {
            int dim = Integer.parseInt(args[1]);
            dev.stannismod.stellurgy.dimension.DimensionManager manager = dev.stannismod.stellurgy.dimension.DimensionManager.getInstance();
            if (!manager.isDimensionCreated(dim) || net.minecraftforge.common.DimensionManager.getWorld(dim) != null) {
                ProbeShared.send(sender, "{\"error\":\"requires a registered, unloaded fixture planet\"}");
                return;
            }
            DimensionProperties props = manager.getDimensionProperties(dim);
            if (props.getGenType() != 0 || props.getTerrainSource() != dev.stannismod.stellurgy.dimension.TerrainSource.NATIVE) {
                ProbeShared.send(sender, "{\"error\":\"requires the native surface terrain source\"}");
                return;
            }
            Map<String, Object> values = new LinkedHashMap<>();
            for (int i = 2; i < args.length; i++) {
                int split = args[i].indexOf('=');
                if (split <= 0) throw new IllegalArgumentException("Expected a named generation input: " + args[i]);
                String key = args[i].substring(0, split);
                String value = args[i].substring(split + 1);
                switch (key) {
                    case "densityCentiAtm": case "averageKelvin":
                        values.put(key, Integer.parseInt(value));
                        break;
                    case "nitrogenQuanta": case "oxygenQuanta": case "carbonDioxideQuanta":
                        long quantity = Long.parseLong(value);
                        if (quantity < 0) throw new IllegalArgumentException("Expected a nonnegative gas quantity: " + key);
                        values.put(key, quantity);
                        break;
                    case "craters": case "geodes": case "volcanoes": case "structures": case "rivers":
                        if (!"true".equals(value) && !"false".equals(value)) throw new IllegalArgumentException("Expected true or false: " + key);
                        values.put(key, Boolean.valueOf(value));
                        break;
                    case "craterMultiplier": case "geodeMultiplier":
                        float multiplier = Float.parseFloat(value);
                        if (!Float.isFinite(multiplier)) throw new IllegalArgumentException("Expected a finite multiplier: " + key);
                        values.put(key, multiplier);
                        break;
                    case "biome":
                        net.minecraft.util.ResourceLocation name = new net.minecraft.util.ResourceLocation(value);
                        if (!net.minecraft.world.biome.Biome.REGISTRY.containsKey(name)) throw new IllegalArgumentException("Unknown biome: " + value);
                        values.put(key, net.minecraft.world.biome.Biome.REGISTRY.getObject(name));
                        break;
                    case "craterOreNames": case "geodeOreNames":
                        com.google.gson.JsonArray entries = new com.google.gson.JsonParser().parse(value).getAsJsonArray();
                        java.util.List<String> oreNames = new java.util.ArrayList<>();
                        for (com.google.gson.JsonElement entry : entries) {
                            if (!entry.isJsonPrimitive() || !entry.getAsJsonPrimitive().isString())
                                throw new IllegalArgumentException("Expected ore-dictionary names: " + key);
                            String oreName = entry.getAsString();
                            if (!net.minecraftforge.oredict.OreDictionary.doesOreNameExist(oreName)
                                    || net.minecraftforge.oredict.OreDictionary.getOres(oreName).isEmpty())
                                throw new IllegalArgumentException("The fixture ore name has no registered candidates: " + oreName);
                            oreNames.add(oreName);
                        }
                        values.put(key, oreNames);
                        break;
                    case "craterBiomeFilter":
                        if (!"unrestricted".equals(value)) throw new IllegalArgumentException("This fixture accepts explicit craterBiomeFilter=unrestricted");
                        values.put(key, value);
                        break;
                    default: throw new IllegalArgumentException("Unknown generation input: " + key);
                }
            }
            boolean authorAir = values.containsKey("nitrogenQuanta") || values.containsKey("oxygenQuanta") || values.containsKey("carbonDioxideQuanta");
            if (authorAir && (values.containsKey("densityCentiAtm") || !values.containsKey("nitrogenQuanta")
                    || !values.containsKey("oxygenQuanta") || !values.containsKey("carbonDioxideQuanta")))
                throw new IllegalArgumentException("State all three gas quantities together, without a separate total density");
            if (values.containsKey("densityCentiAtm")) props.setAtmosphereDensity((Integer) values.get("densityCentiAtm"));
            if (values.containsKey("craters")) props.setGenerateCraters((Boolean) values.get("craters"));
            if (values.containsKey("geodes")) props.setGenerateGeodes((Boolean) values.get("geodes"));
            if (values.containsKey("volcanoes")) props.setGenerateVolcanos((Boolean) values.get("volcanoes"));
            if (values.containsKey("structures")) props.setGenerateStructures((Boolean) values.get("structures"));
            if (values.containsKey("rivers")) props.hasRivers = (Boolean) values.get("rivers");
            if (values.containsKey("craterMultiplier")) props.setCraterMultiplier((Float) values.get("craterMultiplier"));
            if (values.containsKey("geodeMultiplier")) props.setGeodeMultiplier((Float) values.get("geodeMultiplier"));
            if (values.containsKey("averageKelvin")) props.setAverageTemp((Integer) values.get("averageKelvin"));
            if (authorAir) props.authorAtmosphere(new dev.stannismod.stellurgy.atmosphere.AirState(
                    (Long) values.get("nitrogenQuanta"), (Long) values.get("oxygenQuanta"), (Long) values.get("carbonDioxideQuanta"),
                    Math.multiplyExact(props.getAverageTemp(), 1000)));
            if (values.containsKey("biome")) props.setBiomes(java.util.Collections.singletonList((net.minecraft.world.biome.Biome) values.get("biome")));
            if (values.containsKey("craterOreNames")) {
                props.craterOres.clear();
                for (Object ore : (java.util.List<?>) values.get("craterOreNames")) props.craterOres.add((String) ore);
            }
            if (values.containsKey("craterBiomeFilter")) props.getCraterBiomeWeights().clear();
            if (values.containsKey("geodeOreNames")) {
                props.geodeOres.clear();
                for (Object ore : (java.util.List<?>) values.get("geodeOreNames")) props.geodeOres.add((String) ore);
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("dim", dim);
            out.put("densityCentiAtm", props.getAtmosphereDensity());
            out.put("craters", props.canGenerateCraters());
            out.put("geodes", props.canGenerateGeodes());
            out.put("volcanoes", props.canGenerateVolcanos());
            out.put("structures", props.canGenerateStructures());
            out.put("biomeCount", props.getBiomes().size());
            out.put("craterMultiplier", props.getCraterMultiplier());
            out.put("geodeMultiplier", props.getGeodeMultiplier());
            out.put("averageKelvin", props.getAverageTemp());
            out.put("nitrogenQuanta", props.getAir().getNitrogen());
            out.put("oxygenQuanta", props.getAir().getOxygen());
            out.put("carbonDioxideQuanta", props.getAir().getCarbonDioxide());
            out.put("craterOreNames", new java.util.ArrayList<>(props.craterOres));
            out.put("craterBiomeFilterEntries", props.getCraterBiomeWeights().size());
            out.put("geodeOreNames", new java.util.ArrayList<>(props.geodeOres));
            out.put("globalGeodeOreNames", new java.util.ArrayList<>(dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig().standardGeodeOres));
            ProbeShared.send(sender, ProbeShared.jsonMap(out));
            return;
        }
        if (args.length >= 3 && "create-asteroid-dim".equalsIgnoreCase(args[0])) {
            // worldgen create-asteroid-dim <newDimId> <templateDimId>
            // register a brand-new ASTEROID dimension by
            // cloning an existing Stellurgy planet's DimensionProperties (so star /
            // atmosphere / gravity linkage is inherited, avoiding headless
            // worldprovider-init NPEs), re-id'ing it, and flipping its
            // generator type to GENTYPE_ASTEROID. registerDim() then wires it
            // to AsteroidDimensionType -> WorldProviderAsteroid ->
            // ChunkProviderAsteroids on first load. Lets a test load the dim
            // and ore-stats its fill block to pin "the asteroid dimension
            // actually generates asteroids".
            int newId = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int templateId = ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE);
            dev.stannismod.stellurgy.dimension.DimensionManager dm =
                    dev.stannismod.stellurgy.dimension.DimensionManager.getInstance();
            if (dm.isDimensionCreated(newId)) {
                ProbeShared.send(sender, "{\"ok\":true,\"alreadyExists\":true,\"dim\":" + newId + "}");
                return;
            }
            dev.stannismod.stellurgy.dimension.DimensionProperties template =
                    dm.getDimensionProperties(templateId);
            if (template == null) {
                ProbeShared.send(sender, "{\"error\":\"template dim not registered\",\"templateDim\":" + templateId + "}");
                return;
            }
            try {
                net.minecraft.nbt.NBTTagCompound nbt = new net.minecraft.nbt.NBTTagCompound();
                template.writeToNBT(nbt);
                dev.stannismod.stellurgy.dimension.DimensionProperties props =
                        dev.stannismod.stellurgy.dimension.DimensionProperties.createFromNBT(newId, nbt);
                props.setId(newId);
                props.setName("stellurgytest-asteroid-" + newId);
                props.setGenType(dev.stannismod.stellurgy.api.Constants.GENTYPE_ASTEROID);
                boolean registered = dm.registerDim(props, true);
                // Belt-and-braces: ensure the dim is actually registered with
                // Forge under the asteroid provider (registerDim's internal
                // guard can skip this if Stellurgy thinks it's already known).
                if (!net.minecraftforge.common.DimensionManager.isDimensionRegistered(newId)) {
                    net.minecraftforge.common.DimensionManager.registerDimension(newId,
                            dev.stannismod.stellurgy.dimension.DimensionManager.AsteroidDimensionType);
                }
                ProbeShared.send(sender, "{\"ok\":true,\"dim\":" + newId
                        + ",\"registered\":" + registered
                        + ",\"forgeRegistered\":"
                        + net.minecraftforge.common.DimensionManager.isDimensionRegistered(newId)
                        + ",\"isAsteroid\":" + props.isAsteroid()
                        + ",\"hasSurface\":" + props.hasSurface() + "}");
            } catch (Exception e) {
                ProbeShared.send(sender, "{\"error\":\"create-asteroid-dim failed\",\"msg\":\""
                        + ProbeShared.escapeJson(e.getClass().getSimpleName() + ": " + e.getMessage()) + "\"}");
            }
            return;
        }
        if (args.length >= 4 && "create-terrain-dim".equalsIgnoreCase(args[0])) {
            // worldgen create-terrain-dim <newDimId> <templateDimId> <terrainSource> [param] [generatorOptions]
            // Register a new PLANET dimension by cloning an existing Stellurgy planet's
            // DimensionProperties (inheriting star / atmosphere / gravity linkage so
            // headless worldprovider-init doesn't NPE), re-id'ing it, and setting a
            // terrainSource (+ an optional worldType/template param). Lets a test load
            // the dim and confirm which chunk generator each mode dispatches to while
            // the provider stays WorldProviderPlanet and atmosphere/gravity persist.
            int newId;
            if ("allocate".equals(args[1])) {
                newId = net.minecraftforge.common.DimensionManager.getNextFreeDimId();
                while (newId < dev.stannismod.stellurgy.api.Constants.STAR_ID_OFFSET
                        && (DimensionManager.getInstance().isDimensionCreated(newId)
                        || net.minecraftforge.common.DimensionManager.isDimensionRegistered(newId))) newId++;
                if (newId >= dev.stannismod.stellurgy.api.Constants.STAR_ID_OFFSET) {
                    ProbeShared.send(sender, "{\"error\":\"no representable fixture planet dimension id remains below the star-proxy range\"}");
                    return;
                }
            } else newId = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int templateId = ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE);
            dev.stannismod.stellurgy.dimension.TerrainSource terrain =
                    dev.stannismod.stellurgy.dimension.TerrainSource.byName(args[3]);
            String param = args.length >= 5 ? args[4] : "";
            String generatorOptions = args.length >= 6 ? args[5] : "";
            dev.stannismod.stellurgy.dimension.DimensionManager dm =
                    dev.stannismod.stellurgy.dimension.DimensionManager.getInstance();
            if (dm.isDimensionCreated(newId)) {
                ProbeShared.send(sender, "{\"ok\":true,\"alreadyExists\":true,\"dim\":" + newId + "}");
                return;
            }
            dev.stannismod.stellurgy.dimension.DimensionProperties template =
                    dm.getDimensionProperties(templateId);
            if (template == null) {
                ProbeShared.send(sender, "{\"error\":\"template dim not registered\",\"templateDim\":" + templateId + "}");
                return;
            }
            try {
                net.minecraft.nbt.NBTTagCompound nbt = new net.minecraft.nbt.NBTTagCompound();
                template.writeToNBT(nbt);
                dev.stannismod.stellurgy.dimension.DimensionProperties props =
                        dev.stannismod.stellurgy.dimension.DimensionProperties.createFromNBT(newId, nbt);
                props.setId(newId);
                props.setName("stellurgytest-terrain-" + newId);
                props.setTerrainSource(terrain);
                if (terrain == dev.stannismod.stellurgy.dimension.TerrainSource.MOD_WORLDTYPE)
                    props.setTerrainWorldType(param);
                else if (terrain == dev.stannismod.stellurgy.dimension.TerrainSource.TEMPLATE)
                    props.setTerrainTemplate(param);
                props.setTerrainGeneratorOptions(generatorOptions);
                boolean registered = dm.registerDim(props, true);
                // Belt-and-braces: ensure Forge knows the dim under the planet provider
                // even if registerDim's internal guard skipped it.
                if (!net.minecraftforge.common.DimensionManager.isDimensionRegistered(newId)) {
                    net.minecraftforge.common.DimensionManager.registerDimension(newId,
                            dev.stannismod.stellurgy.dimension.DimensionManager.PlanetDimensionType);
                }
                ProbeShared.send(sender, "{\"ok\":true,\"dim\":" + newId
                        + ",\"registered\":" + registered
                        + ",\"forgeRegistered\":"
                        + net.minecraftforge.common.DimensionManager.isDimensionRegistered(newId)
                        + ",\"terrainSource\":\"" + props.getTerrainSource().name() + "\"}");
            } catch (Exception e) {
                ProbeShared.send(sender, "{\"error\":\"create-terrain-dim failed\",\"msg\":\""
                        + ProbeShared.escapeJson(e.getClass().getSimpleName() + ": " + e.getMessage()) + "\"}");
            }
            return;
        }
        if (args.length >= 2 && "clear-biomes".equalsIgnoreCase(args[0])) {
            // worldgen clear-biomes <dim> (ARRANGE)
            //
            // Empties a registered planet's allowed-biome list through its own setter, BEFORE its world is
            // built: the state a planet file whose biome names all fail to resolve leaves behind (the
            // properties reader logs that and keeps the empty list). A world already loaded has built its
            // biome layers from the old list, so it is refused rather than changed underneath. Answers
            // `biomeCount`, read back after the write.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            if (!DimensionManager.getInstance().isDimensionCreated(dim)) {
                ProbeShared.send(sender, "{\"error\":\"not a registered planet\",\"dim\":" + dim + "}");
                return;
            }
            if (net.minecraftforge.common.DimensionManager.getWorld(dim) != null) {
                ProbeShared.send(sender, "{\"error\":\"world already loaded; its biome layers are built\",\"dim\":" + dim + "}");
                return;
            }
            DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dim);
            props.setBiomes(new java.util.ArrayList<net.minecraft.world.biome.Biome>());
            ProbeShared.send(sender, "{\"ok\":true,\"dim\":" + dim + ",\"biomeCount\":" + props.getBiomes().size() + "}");
            return;
        }
        if (args.length >= 5 && "column".equalsIgnoreCase(args[0])) {
            // worldgen column <dim> <x> <z> <blockId>
            //
            // Every height at which ONE block stands in ONE column, after the column's chunk has been
            // generated AND populated (its three positive neighbours are loaded too, which is what makes
            // vanilla populate it). `sample` reads one column at a chunk's centre and only its top, and a
            // structure a decorator lays at a fixed column is neither: the question is whether it is there
            // at all. `populated` says whether the population pass the decorators run in has happened, so
            // an empty `ys` from a chunk that was never populated cannot read as "nothing was laid".
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int z = ProbeShared.parseIntOr(args[3], 0);
            net.minecraft.block.Block wanted = net.minecraft.block.Block.getBlockFromName(args[4]);
            if (wanted == null) {
                ProbeShared.send(sender, "{\"error\":\"unknown block\",\"block\":\"" + ProbeShared.escapeJson(args[4]) + "\"}");
                return;
            }
            WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            probe.infra.ensureChunkAreaLoaded(world, x, z, 1);
            Chunk chunk = world.getChunkFromBlockCoords(new BlockPos(x, 0, z));
            java.util.List<Integer> ys = new java.util.ArrayList<>();
            for (int y = 0; y < world.getHeight(); y++) {
                if (world.getBlockState(new BlockPos(x, y, z)).getBlock() == wanted) {
                    ys.add(y);
                }
            }
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("dim", dim);
            info.put("x", x);
            info.put("z", z);
            info.put("block", String.valueOf(wanted.getRegistryName()));
            info.put("populated", chunk.isTerrainPopulated());
            info.put("top", world.getHeight(x, z));
            info.put("ys", ys);
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        if (args.length >= 4 && "sample".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int chunkX = ProbeShared.parseIntOr(args[2], 0);
            int chunkZ = ProbeShared.parseIntOr(args[3], 0);
            WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            // getChunk(int, int) force-loads + populates if needed. Under
            // parallel-fork pressure the populate step occasionally lags so
            // adjacent-chunk decorations (trees, ores) haven't run yet,
            // collapsing the (topY, biome) signature of spaced chunks —
            // a worldgen sampling race. Poll up to 1 s for
            // {@code isTerrainPopulated()} before sampling, also pre-load
            // neighbour chunks so cross-chunk decorations finalize on this
            // chunk's column.
            probe.infra.ensureChunkAreaLoaded(world, (chunkX << 4) + 8, (chunkZ << 4) + 8, 1);
            Chunk chunk = world.getChunkProvider().provideChunk(chunkX, chunkZ);
            if (chunk == null || !chunk.isLoaded()) {
                ProbeShared.send(sender, "{\"error\":\"chunk failed to load\",\"chunk\":[" + chunkX + "," + chunkZ + "]}");
                return;
            }
            for (int attempt = 0; attempt < 20 && !chunk.isTerrainPopulated(); attempt++) {
                try {
                    Thread.sleep(50L);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
                chunk = world.getChunkProvider().provideChunk(chunkX, chunkZ);
                if (chunk == null) break;
            }
            if (chunk == null) {
                ProbeShared.send(sender, "{\"error\":\"chunk became null during populate wait\",\"chunk\":[" + chunkX + "," + chunkZ + "]}");
                return;
            }

            // Sample center of chunk: top non-air block + biome.
            int worldX = (chunkX << 4) + 8;
            int worldZ = (chunkZ << 4) + 8;
            int topY = chunk.getHeightValue(worldX & 15, worldZ & 15);
            BlockPos topPos = new BlockPos(worldX, Math.max(0, topY - 1), worldZ);
            IBlockState topBlock = world.getBlockState(topPos);
            Biome biome = world.getBiome(topPos);

            Map<String, Object> info = new LinkedHashMap<>();
            info.put("dim", dim);
            info.put("chunkX", chunkX);
            info.put("chunkZ", chunkZ);
            info.put("centerWorldX", worldX);
            info.put("centerWorldZ", worldZ);
            info.put("topY", topY);
            info.put("topBlock", topBlock.getBlock().getRegistryName() == null
                    ? "minecraft:air" : topBlock.getBlock().getRegistryName().toString());
            info.put("biome", biome.getRegistryName() == null
                    ? "unknown" : biome.getRegistryName().toString());
            info.put("biomeId", Biome.getIdForBiome(biome));
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        if (args.length >= 6 && "survey".equalsIgnoreCase(args[0])) {
            // worldgen survey <dim> <x0> <z0> <x1> <z1> [clearance]
            //
            // Is this PATCH of world fit to stand a fixture on? `sample` answers for one column at a
            // chunk's centre, which is the wrong shape for the question: a fixture occupies a AREA,
            // and the things that break it - a two-block step, a pond, a tree trunk in the assembly
            // volume - are all invisible to a single column that happens to miss them.
            //
            // Every field is reported unconditionally, including the ones that are fine, so a spot
            // that is rejected says WHICH property rejected it and a spot that is accepted can be
            // re-checked later against the same numbers.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x0 = Math.min(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[4], 0));
            int x1 = Math.max(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[4], 0));
            int z0 = Math.min(ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[5], 0));
            int z1 = Math.max(ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[5], 0));
            int clearance = args.length >= 7 ? ProbeShared.parseIntOr(args[6], 12) : 12;
            WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            // A survey that quietly loads a thousand chunks is a survey nobody can afford to run in
            // a gate. Refuse loudly instead of taking minutes.
            long columns = (long) (x1 - x0 + 1) * (z1 - z0 + 1);
            if (columns > 40000L) {
                ProbeShared.send(sender, "{\"error\":\"area too large\",\"columns\":" + columns
                        + ",\"max\":40000}");
                return;
            }
            for (int cx = x0 >> 4; cx <= (x1 >> 4); cx++) {
                for (int cz = z0 >> 4; cz <= (z1 >> 4); cz++) {
                    probe.infra.ensureChunkAreaLoaded(world, (cx << 4) + 8, (cz << 4) + 8, 0);
                }
            }
            int minTop = Integer.MAX_VALUE;
            int maxTop = Integer.MIN_VALUE;
            Map<Integer, Integer> topHistogram = new LinkedHashMap<Integer, Integer>();
            Map<String, Integer> blockHistogram = new LinkedHashMap<String, Integer>();
            Map<String, Integer> biomeHistogram = new LinkedHashMap<String, Integer>();
            int liquidColumns = 0;
            int vegetationColumns = 0;
            int obstructedColumns = 0;
            int solidObstructedColumns = 0;
            int obstructingBlocks = 0;
            String worstColumn = "none";
            int worstObstruction = 0;
            for (int x = x0; x <= x1; x++) {
                for (int z = z0; z <= z1; z++) {
                    int top = world.getHeight(x, z);
                    minTop = Math.min(minTop, top);
                    maxTop = Math.max(maxTop, top);
                    Integer priorTop = topHistogram.get(top);
                    topHistogram.put(top, priorTop == null ? 1 : priorTop + 1);
                    BlockPos surface = new BlockPos(x, Math.max(0, top - 1), z);
                    IBlockState state = world.getBlockState(surface);
                    net.minecraft.block.Block block = state.getBlock();
                    String name = block.getRegistryName() == null
                            ? "minecraft:air" : block.getRegistryName().toString();
                    Integer priorBlock = blockHistogram.get(name);
                    blockHistogram.put(name, priorBlock == null ? 1 : priorBlock + 1);
                    Biome biome = world.getBiome(surface);
                    String biomeName = biome.getRegistryName() == null
                            ? "unknown" : biome.getRegistryName().toString();
                    Integer priorBiome = biomeHistogram.get(biomeName);
                    biomeHistogram.put(biomeName, priorBiome == null ? 1 : priorBiome + 1);
                    if (state.getMaterial().isLiquid()) {
                        liquidColumns++;
                    }
                    if (block instanceof net.minecraft.block.BlockLeaves
                            || block instanceof net.minecraft.block.BlockLog
                            || block instanceof net.minecraft.block.BlockBush) {
                        vegetationColumns++;
                    }
                    // What stands in the volume a fixture would occupy. Counted ABOVE the surface,
                    // because that is the volume an assembly scan walks. Tall grass and flowers are
                    // counted SEPARATELY from a tree trunk: a fixture places its blocks straight
                    // through anything replaceable, so counting a daisy as an obstruction rejects
                    // half a continent of otherwise perfect plain.
                    int here = 0;
                    int hereSolid = 0;
                    for (int y = top; y < top + clearance; y++) {
                        BlockPos above = new BlockPos(x, y, z);
                        if (world.isAirBlock(above)) {
                            continue;
                        }
                        here++;
                        IBlockState aboveState = world.getBlockState(above);
                        if (!aboveState.getBlock().isReplaceable(world, above)) {
                            hereSolid++;
                        }
                    }
                    if (here > 0) {
                        obstructedColumns++;
                        obstructingBlocks += here;
                    }
                    if (hereSolid > 0) {
                        solidObstructedColumns++;
                        if (hereSolid > worstObstruction) {
                            worstObstruction = hereSolid;
                            worstColumn = "[" + x + "," + top + "," + z + "]";
                        }
                    }
                }
            }
            int modeTop = minTop;
            int modeCount = 0;
            for (Map.Entry<Integer, Integer> e : topHistogram.entrySet()) {
                if (e.getValue() > modeCount) {
                    modeCount = e.getValue();
                    modeTop = e.getKey();
                }
            }
            Map<String, Object> info = new LinkedHashMap<String, Object>();
            info.put("ok", true);
            info.put("dim", dim);
            info.put("x0", x0);
            info.put("z0", z0);
            info.put("x1", x1);
            info.put("z1", z1);
            info.put("columns", columns);
            info.put("clearance", clearance);
            info.put("minTopY", minTop);
            info.put("maxTopY", maxTop);
            info.put("relief", maxTop - minTop);
            info.put("modeTopY", modeTop);
            info.put("modeTopShare", modeCount / (double) columns);
            info.put("liquidColumns", liquidColumns);
            info.put("vegetationColumns", vegetationColumns);
            info.put("obstructedColumns", obstructedColumns);
            info.put("solidObstructedColumns", solidObstructedColumns);
            info.put("obstructingBlocks", obstructingBlocks);
            info.put("worstColumn", worstColumn);
            info.put("worstObstruction", worstObstruction);
            info.put("surfaces", topHistogramString(blockHistogram));
            info.put("biomes", topHistogramString(biomeHistogram));
            // The verdict, spelled out rather than left to the caller to re-derive: flat enough to
            // stand on, no liquid, nothing growing, nothing in the air above.
            info.put("flat", maxTop - minTop <= 1);
            info.put("dry", liquidColumns == 0);
            info.put("clear", solidObstructedColumns == 0 && vegetationColumns == 0);
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        if (args.length >= 6 && "ore-stats".equalsIgnoreCase(args[0])) {
            // ore-stats <dim> <chunkX> <chunkZ> <radiusChunks> <blockId>
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int centerCX = ProbeShared.parseIntOr(args[2], 0);
            int centerCZ = ProbeShared.parseIntOr(args[3], 0);
            int radius = ProbeShared.parseIntOr(args[4], 1);
            String blockId = args[5];
            WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            net.minecraft.block.Block target = ProbeShared.resolveBlock(blockId);
            // A missing registry key resolves to null here (see resolveBlock), so "foo:bar_typo"
            // is a real error rather than a 424k count of air blocks.
            if (target == null) {
                ProbeShared.send(sender, "{\"error\":\"unknown block id\",\"id\":\"" + ProbeShared.escapeJson(blockId) + "\"}");
                return;
            }
            // Soft cap: (2r+1)^2 chunks, 16x16x256 blocks each -> (2r+1)^2 * 65536
            // Refuse r > 4 (9x9 = 81 chunks ~5.3M blocks scan).
            if (radius > 4) {
                ProbeShared.send(sender, "{\"error\":\"radius too large\",\"radius\":" + radius + ",\"cap\":4}");
                return;
            }
            int chunksScanned = 0;
            long count = 0;
            for (int cx = centerCX - radius; cx <= centerCX + radius; cx++) {
                for (int cz = centerCZ - radius; cz <= centerCZ + radius; cz++) {
                    Chunk chunk = world.getChunkProvider().provideChunk(cx, cz);
                    if (chunk == null || !chunk.isLoaded()) continue;
                    chunksScanned++;
                    for (int y = 0; y < 256; y++) {
                        for (int lx = 0; lx < 16; lx++) {
                            for (int lz = 0; lz < 16; lz++) {
                                if (chunk.getBlockState(lx, y, lz).getBlock() == target) count++;
                            }
                        }
                    }
                }
            }
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("dim", dim);
            info.put("centerChunk", new int[]{centerCX, centerCZ});
            info.put("radius", radius);
            info.put("block", blockId);
            info.put("chunksScanned", chunksScanned);
            info.put("count", count);
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        if (args.length >= 2 && "crater-gate".equalsIgnoreCase(args[0])) {
            // /stellurgytest worldgen crater-gate <dim> [small] — C037 repro. Drives the REAL
            // MapGenCrater (or MapGenCraterSmall with "small") generate on a stone-filled
            // ChunkPrimer with the dim's
            // crater-biome gate forced FALSE, and counts EXCAVATED AIR blocks.
            //
            // Gate=false setup: shouldCraterSpawn returns true when craterBiomeWeights is
            // EMPTY, so clearing is wrong. Instead we load a single weight-0 BiomeEntry:
            // the list is non-empty (skips the empty→true shortcut) and weight 0 never
            // passes `itemWeight > rand.nextInt(99)` for ANY biome → gate false everywhere.
            // chancePerChunk=1 makes the chunkX RNG disjunct (A) always true, so:
            //   fixed  (A||B) && gate  → false → no crater carved → 0 excavated air
            //   buggy  A || (B && gate) → A → crater carved → excavation drills air holes
            // The stone pre-fill makes the observable topBlock-independent (excavation
            // sets AIR into stone). The dim's craterBiomeWeights are restored afterward.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            boolean small = args.length >= 3 && "small".equalsIgnoreCase(args[2]);
            WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dim);
            if (props == null) {
                ProbeShared.send(sender, "{\"error\":\"dim not registered\",\"dim\":" + dim + "}");
                return;
            }
            java.util.List<net.minecraftforge.common.BiomeManager.BiomeEntry> backup =
                    new java.util.ArrayList<>(props.getCraterBiomeWeights());
            long airBlocks = 0;
            String err = "";
            try {
                props.getCraterBiomeWeights().clear();
                props.getCraterBiomeWeights().add(new net.minecraftforge.common.BiomeManager.BiomeEntry(
                        net.minecraft.init.Biomes.PLAINS, 0));
                net.minecraft.world.chunk.ChunkPrimer primer = new net.minecraft.world.chunk.ChunkPrimer();
                net.minecraft.block.state.IBlockState stone = net.minecraft.init.Blocks.STONE.getDefaultState();
                for (int px = 0; px < 16; px++)
                    for (int pz = 0; pz < 16; pz++)
                        for (int py = 0; py < 256; py++)
                            primer.setBlockState(px, py, pz, stone);
                net.minecraft.world.gen.MapGenBase gen = small
                        ? new dev.stannismod.stellurgy.world.decoration.MapGenCraterSmall(1)
                        : new dev.stannismod.stellurgy.world.decoration.MapGenCrater(1, false);
                gen.generate(world, 0, 0, primer);
                for (int px = 0; px < 16; px++)
                    for (int pz = 0; pz < 16; pz++)
                        for (int py = 0; py < 256; py++)
                            if (primer.getBlockState(px, py, pz).getBlock() == net.minecraft.init.Blocks.AIR)
                                airBlocks++;
            } catch (Throwable t) {
                err = t.getClass().getSimpleName() + ": " + t.getMessage();
            } finally {
                props.getCraterBiomeWeights().clear();
                props.getCraterBiomeWeights().addAll(backup);
            }
            if (!err.isEmpty()) {
                ProbeShared.send(sender, "{\"error\":\"crater generate threw: " + ProbeShared.escapeJson(err) + "\"}");
                return;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"dim\":" + dim + ",\"generator\":\"" + (small ? "small" : "crater")
                    + "\",\"airBlocks\":" + airBlocks + ",\"chancePerChunk\":1}");
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown worldgen subcommand — try sample <dim> <chunkX> <chunkZ> | ore-stats <dim> <cx> <cz> <radius> <blockId> | crater-gate <dim>\"}");
    }

    // Inventory hatch probe ----------------------------------------------------

}