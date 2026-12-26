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
 * TileDriverEnergy verbs of the stellurgytest probe command, split out of
 * TestProbeCommand as a packaging-only move: bodies and signatures are
 * unchanged, and the dispatcher reaches this family through its field
 * on TestProbeCommand.
 */
final class TileDriverEnergyVerbs {
    private final TestProbeCommand probe;

    TileDriverEnergyVerbs(TestProbeCommand probe) {
        this.probe = probe;
    }

    /**
     * {@code /stellurgytest hatch fill <dim> <x> <y> <z> <slot> <itemId> [count] [meta]}
     * — sets a stack into an {@link net.minecraft.inventory.IInventory} slot
     * (typically a libVulpes input hatch).
     * <p>
     * {@code /stellurgytest hatch carrier-fill <dim> <x> <y> <z> <slot> <itemId> <json records>}
     * - as fill, but the item is a measurement carrier and each record of the JSON array is
     * recorded onto it through the carrier's own {@code recordMeasurement}, so the stack holds
     * evidence exactly as a producer's write leaves it.
     * <p>
     * {@code /stellurgytest hatch read <dim> <x> <y> <z> [nbt]} — dumps every
     * non-empty slot as {@code {"slot":N,"item":"<id>","count":K,"meta":M}} (plus
     * {@code measurementCount} and {@code rawGradientCount} on measurement carriers).
     * Pass the literal {@code nbt} as the 6th arg to additionally include
     * {@code "nbt":"<Mojangson dump>"} per slot (the stack's
     * {@code getTagCompound().toString()}, JSON-escaped, or empty string
     * when the stack has no tag).
     */
    void handleHatch(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length >= 5 && ("data-info".equals(args[0]) || "insert-data-chip".equals(args[0]))) {
            World world = server.getWorld(Integer.parseInt(args[1]));
            TileEntity tile = world == null ? null : world.getTileEntity(new BlockPos(
                    Integer.parseInt(args[2]), Integer.parseInt(args[3]), Integer.parseInt(args[4])));
            if (!(tile instanceof dev.stannismod.stellurgy.tile.hatch.TileDataBus)) {
                ProbeShared.send(sender, "{\"error\":\"no data bus at this address\"}");
                return;
            }
            dev.stannismod.stellurgy.tile.hatch.TileDataBus bus =
                    (dev.stannismod.stellurgy.tile.hatch.TileDataBus) tile;
            if ("insert-data-chip".equals(args[0])) {
                if (args.length != 10) {
                    ProbeShared.send(sender, "{\"error\":\"insert-data-chip needs dim x y z slot item amount type meta\"}");
                    return;
                }
                net.minecraft.item.Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(args[6]));
                if (!(item instanceof dev.stannismod.stellurgy.item.IDataItem)) {
                    ProbeShared.send(sender, "{\"error\":\"item does not carry data\"}");
                    return;
                }
                int slot = Integer.parseInt(args[5]);
                if (slot < 0 || slot >= bus.getSizeInventory() || !bus.getStackInSlot(slot).isEmpty()) {
                    ProbeShared.send(sender, "{\"error\":\"target slot must exist and be empty\"}");
                    return;
                }
                net.minecraft.item.ItemStack chip = new net.minecraft.item.ItemStack(item, 1, Integer.parseInt(args[9]));
                dev.stannismod.stellurgy.item.IDataItem dataItem = (dev.stannismod.stellurgy.item.IDataItem) item;
                dataItem.setData(chip, Integer.parseInt(args[7]),
                        dev.stannismod.stellurgy.api.DataStorage.DataType.valueOf(args[8]));
                dev.stannismod.stellurgy.api.DataStorage offered = dataItem.getDataStorage(chip);
                int offeredData = offered.getData();
                int offeredMax = offered.getMaxData();
                bus.setInventorySlotContents(slot, chip);
                ProbeShared.send(sender, "{\"ok\":true,\"offeredData\":" + offeredData + ",\"offeredMax\":" + offeredMax + "}");
                return;
            }
            java.util.Map<String, Object> info = new java.util.LinkedHashMap<>();
            info.put("data", bus.getData());
            info.put("max", bus.getDataObject().getMaxData());
            info.put("type", bus.getDataObject().getDataType().name());
            java.util.List<java.util.Map<String, Object>> slots = new java.util.ArrayList<>();
            for (int slot = 0; slot < bus.getSizeInventory(); slot++) {
                net.minecraft.item.ItemStack chip = bus.getStackInSlot(slot);
                java.util.Map<String, Object> entry = new java.util.LinkedHashMap<>();
                entry.put("slot", slot);
                entry.put("empty", chip.isEmpty());
                if (!chip.isEmpty()) {
                    entry.put("item", chip.getItem().getRegistryName().toString());
                    entry.put("count", chip.getCount());
                    if (chip.getItem() instanceof dev.stannismod.stellurgy.item.IDataItem) {
                        dev.stannismod.stellurgy.api.DataStorage contents =
                                ((dev.stannismod.stellurgy.item.IDataItem) chip.getItem()).getDataStorage(chip);
                        entry.put("data", contents.getData());
                        entry.put("max", contents.getMaxData());
                        entry.put("type", contents.getDataType().name());
                    }
                }
                slots.add(entry);
            }
            info.put("slots", slots);
            ProbeShared.send(sender, new com.google.gson.Gson().toJson(info));
            return;
        }
        if (args.length >= 6 && "fill".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            int slot = ProbeShared.parseIntOr(args[5], 0);
            String itemId = args.length >= 7 ? args[6] : "minecraft:stick";
            int count = args.length >= 8 ? ProbeShared.parseIntOr(args[7], 1) : 1;
            int meta = args.length >= 9 ? ProbeShared.parseIntOr(args[8], 0) : 0;
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (!(tile instanceof net.minecraft.inventory.IInventory)) {
                ProbeShared.send(sender, "{\"error\":\"tile not IInventory\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            net.minecraft.item.Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(itemId));
            if (item == null) {
                ProbeShared.send(sender, "{\"error\":\"unknown item id\",\"id\":\"" + ProbeShared.escapeJson(itemId) + "\"}");
                return;
            }
            net.minecraft.inventory.IInventory inv = (net.minecraft.inventory.IInventory) tile;
            if (slot < 0 || slot >= inv.getSizeInventory()) {
                ProbeShared.send(sender, "{\"error\":\"slot out of range\",\"slot\":" + slot
                        + ",\"size\":" + inv.getSizeInventory() + "}");
                return;
            }
            net.minecraft.item.ItemStack stack = new net.minecraft.item.ItemStack(item, count, meta);
            inv.setInventorySlotContents(slot, stack);
            // libVulpes' hatches typically callback the host machine via onInventoryUpdate.
            // setInventorySlotContents alone is enough for the host's next-tick scan.
            ProbeShared.send(sender, "{\"ok\":true,\"slot\":" + slot + ",\"item\":\"" + ProbeShared.escapeJson(itemId)
                    + "\",\"count\":" + count + "}");
            return;
        }
        if (args.length >= 8 && "carrier-fill".equalsIgnoreCase(args[0])) {
            // hatch carrier-fill <dim> <x> <y> <z> <slot> <itemId> <json records> - as fill, but the
            // item must be a measurement carrier and every JSON record is handed to it through the
            // carrier's own recordMeasurement, so the stack a producer could have written is what
            // lands in the slot: the same merge laws, the same NBT shape, never a hand-built tag.
            // A record names its quantity key and unit (plus optional staleness, STOCHASTIC by
            // default), its kind (RAW_READING unless DERIVED_COEFFICIENT is named), value,
            // uncertainty, optional tick and origin, and its conditions (key, unit, value, optional
            // uncertainty - absent means the producer stated none).
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            int slot = ProbeShared.parseIntOr(args[5], 0);
            String itemId = args[6];
            String json = String.join(" ", java.util.Arrays.copyOfRange(args, 7, args.length));
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (!(tile instanceof net.minecraft.inventory.IInventory)) {
                ProbeShared.send(sender, "{\"error\":\"tile not IInventory\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            net.minecraft.item.Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(itemId));
            if (item == null) {
                ProbeShared.send(sender, "{\"error\":\"unknown item id\",\"id\":\"" + ProbeShared.escapeJson(itemId) + "\"}");
                return;
            }
            if (!(item instanceof dev.stannismod.stellurgy.item.IMeasurementCarrier)) {
                ProbeShared.send(sender, "{\"error\":\"item carries no measurements\",\"id\":\""
                        + ProbeShared.escapeJson(itemId) + "\"}");
                return;
            }
            net.minecraft.inventory.IInventory inv = (net.minecraft.inventory.IInventory) tile;
            if (slot < 0 || slot >= inv.getSizeInventory()) {
                ProbeShared.send(sender, "{\"error\":\"slot out of range\",\"slot\":" + slot
                        + ",\"size\":" + inv.getSizeInventory() + "}");
                return;
            }
            net.minecraft.item.ItemStack stack = new net.minecraft.item.ItemStack(item);
            int given;
            try {
                given = recordOnto((dev.stannismod.stellurgy.item.IMeasurementCarrier) item, stack, json);
            } catch (RuntimeException bad) {
                ProbeShared.send(sender, "{\"error\":\"a record the carrier refused\",\"detail\":\""
                        + ProbeShared.escapeJson(String.valueOf(bad)) + "\"}");
                return;
            }
            inv.setInventorySlotContents(slot, stack);
            ProbeShared.send(sender, "{\"ok\":true,\"slot\":" + slot + ",\"item\":\""
                    + ProbeShared.escapeJson(itemId) + "\",\"recordsGiven\":" + given
                    + ",\"measurementCount\":" + ((dev.stannismod.stellurgy.item.IMeasurementCarrier) item)
                    .measurementsOf(stack).size() + "}");
            return;
        }
        if (args.length >= 4 && "read".equalsIgnoreCase(args[0])) {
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
            if (!(tile instanceof net.minecraft.inventory.IInventory)) {
                ProbeShared.send(sender, "{\"error\":\"tile not IInventory\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            net.minecraft.inventory.IInventory inv = (net.minecraft.inventory.IInventory) tile;
            // Optional trailing "nbt" flag -> include each slot's stack NBT
            // as a Mojangson string (NBTTagCompound.toString()). Used by
            // tests that need to verify a stack's tag-compound shape (e.g.
            // suit component lists) without adding a per-tile probe verb.
            boolean includeNbt = args.length >= 6
                    && "nbt".equalsIgnoreCase(args[5]);
            StringBuilder builder = new StringBuilder("{\"size\":")
                    .append(inv.getSizeInventory()).append(",\"slots\":[");
            boolean first = true;
            for (int i = 0; i < inv.getSizeInventory(); i++) {
                net.minecraft.item.ItemStack stack = inv.getStackInSlot(i);
                if (stack.isEmpty()) continue;
                if (!first) builder.append(',');
                first = false;
                ResourceLocation regName = stack.getItem().getRegistryName();
                builder.append("{\"slot\":").append(i)
                        .append(",\"item\":\"").append(regName == null ? "null" : regName.toString())
                        .append("\",\"count\":").append(stack.getCount())
                        .append(",\"meta\":").append(stack.getMetadata());
                if (includeNbt) {
                    net.minecraft.nbt.NBTTagCompound tag = stack.getTagCompound();
                    builder.append(",\"nbt\":\"")
                            .append(tag == null ? "" : ProbeShared.escapeJson(tag.toString()))
                            .append("\"");
                }
                if (stack.getItem() instanceof dev.stannismod.stellurgy.item.IMeasurementCarrier) {
                    dev.stannismod.stellurgy.measurement.MeasurementLog held =
                            ((dev.stannismod.stellurgy.item.IMeasurementCarrier) stack.getItem())
                                    .measurementsOf(stack);
                    builder.append(",\"measurementCount\":").append(held.size())
                            .append(",\"rawGradientCount\":").append(held.samplesOf(
                                    dev.stannismod.stellurgy.measurement.HyperphysicsQuantities
                                            .GRAVITY_GRADIENT.key()).size());
                }
                builder.append('}');
            }
            builder.append("]}");
            ProbeShared.send(sender, builder.toString());
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown hatch subcommand - try fill <dim> <x> <y> <z> <slot> <itemId> [count] [meta] | carrier-fill <dim> <x> <y> <z> <slot> <itemId> <json records> | read <dim> <x> <y> <z> [nbt]\"}");
    }

    /** Parse the carrier-fill verb's record array and record each through the carrier's own merge laws. */
    private static int recordOnto(dev.stannismod.stellurgy.item.IMeasurementCarrier carrier,
                                  net.minecraft.item.ItemStack stack, String json) {
        com.google.gson.JsonArray records = new com.google.gson.JsonParser().parse(json).getAsJsonArray();
        int given = 0;
        for (com.google.gson.JsonElement element : records) {
            com.google.gson.JsonObject object = element.getAsJsonObject();
            String staleness = object.has("staleness") ? object.get("staleness").getAsString() : "STOCHASTIC";
            String kind = object.has("kind") ? object.get("kind").getAsString() : "RAW_READING";
            java.util.List<dev.stannismod.stellurgy.measurement.MeasurementCondition> conditions = new java.util.ArrayList<>();
            if (object.has("conditions")) {
                for (com.google.gson.JsonElement conditionElement : object.getAsJsonArray("conditions")) {
                    com.google.gson.JsonObject condition = conditionElement.getAsJsonObject();
                    String key = condition.get("key").getAsString();
                    String unit = condition.get("unit").getAsString();
                    double value = condition.get("value").getAsDouble();
                    conditions.add(condition.has("uncertainty")
                            ? dev.stannismod.stellurgy.measurement.MeasurementCondition.measured(
                                    key, unit, value, condition.get("uncertainty").getAsDouble())
                            : dev.stannismod.stellurgy.measurement.MeasurementCondition.unquantified(
                                    key, unit, value));
                }
            }
            carrier.recordMeasurement(stack, new dev.stannismod.stellurgy.measurement.MeasurementRecord(
                    dev.stannismod.stellurgy.measurement.MeasuredQuantity.of(
                            object.get("quantity").getAsString(), object.get("unit").getAsString(),
                            dev.stannismod.stellurgy.measurement.MeasuredQuantity.Staleness.valueOf(staleness)),
                    "DERIVED_COEFFICIENT".equalsIgnoreCase(kind)
                            ? dev.stannismod.stellurgy.measurement.MeasurementRecord.Kind.DERIVED_COEFFICIENT
                            : dev.stannismod.stellurgy.measurement.MeasurementRecord.Kind.RAW_READING,
                    object.get("value").getAsDouble(),
                    object.get("uncertainty").getAsDouble(),
                    object.has("tick") ? object.get("tick").getAsLong() : 0L,
                    object.has("origin") ? object.get("origin").getAsString() : "",
                    conditions));
            given++;
        }
        return given;
    }

    // Planet selector probe --------------------------------------------------


    /**
     * <ul>
     *   <li>{@code /stellurgytest selector info <dim> <x> <y> <z>} — reads server-side
     *       {@code TilePlanetSelector.dimCache} via reflection. Returns the
     *       cached planet's dim id + name, or {@code hasSelection=false}.</li>
     *   <li>{@code /stellurgytest selector simulate-click <dim> <x> <y> <z> <planetDim>}
     *       — sets {@code dimCache} on the tile to the resolved
     *       {@link dev.stannismod.stellurgy.dimension.DimensionProperties}.
     *       Mimics the end-state produced by the {@code PacketMachine} path
     *       (client GUI click &rarr; server {@code useNetworkData} &rarr; {@code selectSystem})
     *       without needing a client.</li>
     * </ul>
     */
    void handleSelector(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length == 6 && ("hologram-place".equals(args[0]) || "hologram-clear".equals(args[0]))) {
            net.minecraft.world.WorldServer world = server.getWorld(Integer.parseInt(args[1]));
            if (world == null) throw new IllegalArgumentException("selector world is not loaded");
            BlockPos at = new BlockPos(Integer.parseInt(args[2]), Integer.parseInt(args[3]), Integer.parseInt(args[4]));
            if ("hologram-clear".equals(args[0])) {
                net.minecraft.entity.Entity entity = world.getEntityByID(Integer.parseInt(args[5]));
                if (entity != null) entity.setDead();
                world.setBlockToAir(at);
                ProbeShared.send(sender, "{\"ok\":true}");
                return;
            }
            DimensionProperties body = DimensionManager.getInstance().getDimensionPropertiesOrNull(Integer.parseInt(args[5]));
            if (body == null) throw new IllegalArgumentException("unknown hologram body " + args[5]);
            world.getChunkProvider().provideChunk(at.getX() >> 4, at.getZ() >> 4);
            if (!(world.getTileEntity(at) instanceof dev.stannismod.stellurgy.tile.station.TileHolographicPlanetSelector)) {
                if (!world.isAirBlock(at)) throw new IllegalArgumentException("the hologram fixture requires an empty controller cell");
                world.setBlockState(at, dev.stannismod.stellurgy.api.StellurgyBlocks.blockPlanetHoloSelector.getDefaultState(), 3);
            }
            dev.stannismod.stellurgy.tile.station.TileHolographicPlanetSelector tile =
                    (dev.stannismod.stellurgy.tile.station.TileHolographicPlanetSelector) world.getTileEntity(at);
            dev.stannismod.stellurgy.entity.EntityUIPlanet hologram = new dev.stannismod.stellurgy.entity.EntityUIPlanet(
                    world, body, tile, at.getX() + 0.5, at.getY() + 1.0, at.getZ() + 0.5);
            boolean spawned = world.spawnEntity(hologram);
            ProbeShared.send(sender, "{\"ok\":" + spawned + ",\"entityId\":" + hologram.getEntityId() + ",\"body\":" + hologram.getPlanetID() + "}");
            return;
        }
        if (args.length >= 5 && "info".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0), y = ProbeShared.parseIntOr(args[3], 0), z = ProbeShared.parseIntOr(args[4], 0);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (!(tile instanceof dev.stannismod.stellurgy.tile.multiblock.TilePlanetSelector)) {
                ProbeShared.send(sender, "{\"error\":\"tile not TilePlanetSelector\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            try {
                java.lang.reflect.Field f = dev.stannismod.stellurgy.tile.multiblock.TilePlanetSelector
                        .class.getDeclaredField("dimCache");
                f.setAccessible(true);
                Object cached = f.get(tile);
                Map<String, Object> info = new LinkedHashMap<>();
                info.put("tileClass", tile.getClass().getName());
                info.put("hasSelection", cached != null);
                if (cached instanceof DimensionProperties) {
                    DimensionProperties props = (DimensionProperties) cached;
                    info.put("selectedDim", props.getId());
                    info.put("selectedName", props.getName());
                    // What the selector's distance gauge reads for the selection — the tile's own
                    // IProgressBar total for the distance bar (id 1), in hundredths of the bar.
                    info.put("distanceGauge",
                            ((dev.stannismod.stellurgy.tile.multiblock.TilePlanetSelector) tile).getTotalProgress(1));
                }
                ProbeShared.send(sender, ProbeShared.jsonMap(info));
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"reflection failed\",\"msg\":\""
                        + ProbeShared.escapeJson(e.getMessage()) + "\"}");
            }
            return;
        }
        if (args.length >= 6 && "simulate-click".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0), y = ProbeShared.parseIntOr(args[3], 0), z = ProbeShared.parseIntOr(args[4], 0);
            int planetDim = ProbeShared.parseIntOr(args[5], Integer.MIN_VALUE);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (!(tile instanceof dev.stannismod.stellurgy.tile.multiblock.TilePlanetSelector)) {
                ProbeShared.send(sender, "{\"error\":\"tile not TilePlanetSelector\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            // getDimensionProperties falls back to overworldProperties for unknown
            // dims; use isDimensionCreated for an unambiguous registration check.
            // Special-case: vanilla overworld (0) IS valid even though it's not
            // in Stellurgy's dimensionList — production allows selecting it.
            if (planetDim != 0 && !DimensionManager.getInstance().isDimensionCreated(planetDim)) {
                ProbeShared.send(sender, "{\"error\":\"planet dim not registered\",\"planetDim\":" + planetDim + "}");
                return;
            }
            DimensionProperties target = DimensionManager.getInstance().getDimensionProperties(planetDim);
            try {
                java.lang.reflect.Field f = dev.stannismod.stellurgy.tile.multiblock.TilePlanetSelector
                        .class.getDeclaredField("dimCache");
                f.setAccessible(true);
                f.set(tile, target);
                tile.markDirty();
                ProbeShared.send(sender, "{\"ok\":true,\"planetDim\":" + planetDim
                        + ",\"name\":\"" + ProbeShared.escapeJson(target.getName()) + "\"}");
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"reflection failed\",\"msg\":\""
                        + ProbeShared.escapeJson(e.getMessage()) + "\"}");
            }
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown selector subcommand — try info <dim> <x> <y> <z> | simulate-click <dim> <x> <y> <z> <planetDim>\"}");
    }

    // Generic tile ticking probe ----------------------------------------------


    /**
     * {@code /stellurgytest tile force-tick <dim> <x> <y> <z> <ticks>} — directly invokes
     * {@link net.minecraft.util.ITickable#update()} on a tile entity N times in a
     * row, bypassing the world tick scheduler. Used by tests that need
     * deterministic, synchronous machine progress without waiting for the server
     * thread to schedule a world tick (which it can't during a command since
     * commands themselves run on the server thread).
     */
    void handleTile(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length >= 5 && "nbt-id".equalsIgnoreCase(args[0])) {
            // nbt-id <dim> <x> <y> <z> — the tile's own NBT "id" string, taken
            // from the production write path (TileEntity.writeToNBT). That string
            // is literally what lands in the saved chunk and in a packed
            // rocket/station, so it is the only honest observation of a frozen
            // tile-entity registry id.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (tile == null) {
                ProbeShared.send(sender, "{\"error\":\"no tile at position\"}");
                return;
            }
            net.minecraft.nbt.NBTTagCompound nbt = tile.writeToNBT(new net.minecraft.nbt.NBTTagCompound());
            ProbeShared.send(sender, "{\"ok\":true,\"id\":\"" + ProbeShared.escapeJson(nbt.getString("id"))
                    + "\",\"tileClass\":\"" + tile.getClass().getName() + "\"}");
            return;
        }
        if (args.length >= 5 && "open-inventory".equalsIgnoreCase(args[0])) {
            // tile open-inventory <dim> <x> <y> <z> — a player opens the tile's inventory: the call a
            // container makes when a right-click shows it (`ContainerShulkerBox`, `ContainerChest`), so a
            // shulker box lifts its lid. Not `block activate`: the block's own dispatch goes on to
            // `displayGUIChest`, which sends a window packet, and Forge's FakePlayer has no connection.
            net.minecraft.world.WorldServer world = server.getWorld(ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            TileEntity tile = world.getTileEntity(
                    new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0)));
            if (!(tile instanceof net.minecraft.inventory.IInventory)) {
                ProbeShared.send(sender, "{\"error\":\"no inventory tile there\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            ((net.minecraft.inventory.IInventory) tile).openInventory(
                    net.minecraftforge.common.util.FakePlayerFactory.getMinecraft(world));
            ProbeShared.send(sender, "{\"ok\":true,\"tileClass\":\"" + tile.getClass().getName() + "\"}");
            return;
        }
        if (args.length >= 5 && "shulker-lid".equalsIgnoreCase(args[0])) {
            // tile shulker-lid <dim> <x> <y> <z> — how far a shulker box's lid has come out (0 shut, 1 open)
            // and its animation state: what its collision box grows by.
            net.minecraft.world.WorldServer world = server.getWorld(ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            TileEntity tile = world == null ? null : world.getTileEntity(
                    new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0)));
            if (!(tile instanceof net.minecraft.tileentity.TileEntityShulkerBox)) {
                ProbeShared.send(sender, "{\"error\":\"no shulker box there\"}");
                return;
            }
            net.minecraft.tileentity.TileEntityShulkerBox box = (net.minecraft.tileentity.TileEntityShulkerBox) tile;
            ProbeShared.send(sender, "{\"ok\":true,\"progress\":" + box.getProgress(1.0F)
                    + ",\"status\":\"" + box.getAnimationStatus().name() + "\"}");
            return;
        }
        if (args.length >= 5 && "gravity-field".equalsIgnoreCase(args[0])) {
            // tile gravity-field <dim> <x> <y> <z> — what an area gravity block is set to and where its
            // ramp stands, as the block's own save writer records it.
            net.minecraft.world.WorldServer world = server.getWorld(ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            TileEntity tile = world == null ? null : world.getTileEntity(
                    new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0)));
            if (!(tile instanceof dev.stannismod.stellurgy.tile.multiblock.TileAreaGravityController)) {
                ProbeShared.send(sender, "{\"error\":\"no area gravity block there\"}");
                return;
            }
            ProbeShared.send(sender, ProbeShared.gravityBlockState((dev.stannismod.stellurgy.tile.multiblock.TileAreaGravityController) tile));
            return;
        }
        if (args.length >= 6 && "force-tick".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            int ticks = ProbeShared.parseIntOr(args[5], 1);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            BlockPos pos = new BlockPos(x, y, z);
            TileEntity tile = world.getTileEntity(pos);
            if (!(tile instanceof net.minecraft.util.ITickable)) {
                ProbeShared.send(sender, "{\"error\":\"tile not ITickable\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            net.minecraft.util.ITickable tickable = (net.minecraft.util.ITickable) tile;
            int ticked = 0;
            try {
                for (int i = 0; i < ticks; i++) {
                    tickable.update();
                    ticked++;
                }
            } catch (RuntimeException e) {
                ProbeShared.send(sender, "{\"error\":\"tile.update() threw after " + ticked + " ticks: "
                        + ProbeShared.escapeJson(e.getClass().getSimpleName() + ": " + e.getMessage()) + "\"}");
                return;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"ticked\":" + ticked
                    + ",\"tileClass\":\"" + tile.getClass().getName() + "\"}");
            return;
        }
        if (args.length >= 6 && "force-tick-clock".equalsIgnoreCase(args[0])) {
            // /stellurgytest tile force-tick-clock <dim> <x> <y> <z> <ticks> — same as
            // force-tick but advances world.getTotalWorldTime() by 1 before each
            // update(). Plain force-tick freezes the clock, which starves tiles
            // whose work is gated on a world-time modulus (e.g.
            // TileFuelingStation.performFunction only transfers when
            // worldTime % OP_THROTTLE_TICKS == 0). Advancing one tick per call
            // lets those moduli cycle naturally, mirroring real ticking.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            int ticks = ProbeShared.parseIntOr(args[5], 1);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            BlockPos pos = new BlockPos(x, y, z);
            TileEntity tile = world.getTileEntity(pos);
            if (!(tile instanceof net.minecraft.util.ITickable)) {
                ProbeShared.send(sender, "{\"error\":\"tile not ITickable\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            net.minecraft.util.ITickable tickable = (net.minecraft.util.ITickable) tile;
            long base = world.getWorldInfo().getWorldTotalTime();
            int ticked = 0;
            try {
                for (int i = 0; i < ticks; i++) {
                    base += 1L;
                    world.getWorldInfo().setWorldTotalTime(base);
                    tickable.update();
                    ticked++;
                }
            } catch (RuntimeException e) {
                ProbeShared.send(sender, "{\"error\":\"tile.update() threw after " + ticked + " ticks: "
                        + ProbeShared.escapeJson(e.getClass().getSimpleName() + ": " + e.getMessage()) + "\"}");
                return;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"ticked\":" + ticked
                    + ",\"tileClass\":\"" + tile.getClass().getName() + "\"}");
            return;
        }
        if (args.length >= 5 && "init-modules".equalsIgnoreCase(args[0])) {
            // /stellurgytest tile init-modules <dim> <x> <y> <z>
            // Calls getModules(0, null) on an IModularInventory tile to
            // populate any internal module/slot-array fields that
            // production code lazily initialises in the GUI-open path.
            // E.g. TileSuitWorkStation.slotArray is populated only inside
            // getModules(); its setInventorySlotContents(0, ...) NPEs on
            // a fresh server-side tile that hasn't seen a GUI open.
            // Swallows any NPE from player-using modules (e.g.
            // ModuleSlotArmor with a null player) — by the time those
            // construct, the slot-array fields have already been set.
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
            if (!(tile instanceof dev.stannismod.stellurgy.libvulpes.inventory.modules.IModularInventory)) {
                ProbeShared.send(sender, "{\"error\":\"tile not IModularInventory\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            dev.stannismod.stellurgy.libvulpes.inventory.modules.IModularInventory imi =
                    (dev.stannismod.stellurgy.libvulpes.inventory.modules.IModularInventory) tile;
            String swallowed = null;
            try {
                imi.getModules(0, null);
            } catch (RuntimeException e) {
                swallowed = e.getClass().getSimpleName() + ": " + e.getMessage();
            }
            ProbeShared.send(sender, "{\"ok\":true,\"tileClass\":\"" + tile.getClass().getName() + "\""
                    + (swallowed == null ? ""
                    : ",\"playerModuleSkipped\":\"" + ProbeShared.escapeJson(swallowed) + "\"")
                    + "}");
            return;
        }
        if (args.length >= 5 && "warp-state".equalsIgnoreCase(args[0])) {
            // /stellurgytest tile warp-state <dim> <x> <y> <z> — dumps TileWarpController
            // state for tests. Returns:
            //   tileClass, hasSpaceObject, stationId, stationOrbitingDim,
            //   stationFuel, stationDest, travelCost (computed from station state).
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
            if (!(tile instanceof dev.stannismod.stellurgy.tile.station.TileWarpController)) {
                ProbeShared.send(sender, "{\"error\":\"tile not TileWarpController\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            dev.stannismod.stellurgy.tile.station.TileWarpController controller =
                    (dev.stannismod.stellurgy.tile.station.TileWarpController) tile;
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("tileClass", tile.getClass().getName());
            // What the controller holds for its planet search, in every state: each data type through the
            // controller's own extractData asked NOT to commit (so nothing is taken), and the search's
            // progress, -1 when no search runs (a private field, read reflectively).
            info.put("dataComposition", controller.extractData(Integer.MAX_VALUE,
                    dev.stannismod.stellurgy.api.DataStorage.DataType.COMPOSITION,
                    net.minecraft.util.EnumFacing.UP, false));
            info.put("dataDistance", controller.extractData(Integer.MAX_VALUE,
                    dev.stannismod.stellurgy.api.DataStorage.DataType.DISTANCE,
                    net.minecraft.util.EnumFacing.UP, false));
            info.put("dataMass", controller.extractData(Integer.MAX_VALUE,
                    dev.stannismod.stellurgy.api.DataStorage.DataType.MASS,
                    net.minecraft.util.EnumFacing.UP, false));
            try {
                java.lang.reflect.Field progressF = dev.stannismod.stellurgy.tile.station.TileWarpController
                        .class.getDeclaredField("progress");
                progressF.setAccessible(true);
                info.put("searchProgress", progressF.getInt(controller));
            } catch (ReflectiveOperationException e) {
                info.put("searchProgress", "<reflect failed>");
            }
            // getSpaceObject() is private — use reflection.
            dev.stannismod.stellurgy.stations.SpaceStationObject station;
            try {
                java.lang.reflect.Method m =
                        dev.stannismod.stellurgy.tile.station.TileWarpController
                                .class.getDeclaredMethod("getSpaceObject");
                m.setAccessible(true);
                station = (dev.stannismod.stellurgy.stations.SpaceStationObject) m.invoke(controller);
            } catch (ReflectiveOperationException e) {
                station = null;
            }
            info.put("hasSpaceObject", station != null);
            if (station != null) {
                info.put("stationId", station.getId());
                info.put("stationOrbitingDim", station.getOrbitingPlanetId());
                info.put("stationDestDim", station.getDestOrbitingBody());
                info.put("stationFuel", station.getFuelAmount());
                info.put("stationFuelMax", station.getMaxFuelAmount());
                info.put("stationAnchored", station.isAnchored());
                // getTravelCost is protected -> reflect.
                try {
                    java.lang.reflect.Method tc =
                            dev.stannismod.stellurgy.tile.station.TileWarpController
                                    .class.getDeclaredMethod("getTravelCost");
                    tc.setAccessible(true);
                    info.put("travelCost", tc.invoke(controller));
                } catch (ReflectiveOperationException e) {
                    info.put("travelCost", "<reflect failed>");
                }
            }
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        if (args.length >= 5 && "multiblock-state".equalsIgnoreCase(args[0])) {
            // /stellurgytest tile multiblock-state <dim> <x> <y> <z> — dumps
            // libVulpes TileMultiBlock state via reflection on the
            // canonical `isComplete()` / `canRender` / `completeStructure`
            // methods. Used by multiblock controller
            // pre-assembly contract tests.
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
            if (tile == null) {
                ProbeShared.send(sender, "{\"error\":\"no tile entity\"}");
                return;
            }
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("tileClass", tile.getClass().getName());
            // Call isComplete() if available. libVulpes TileMultiBlock
            // exposes it as `public boolean isComplete()`.
            try {
                java.lang.reflect.Method m = tile.getClass().getMethod("isComplete");
                info.put("isComplete", m.invoke(tile));
            } catch (NoSuchMethodException e) {
                info.put("isComplete", "<not a multiblock>");
            } catch (ReflectiveOperationException e) {
                info.put("isComplete", "<reflect failed: "
                        + e.getClass().getSimpleName() + ">");
            }
            // canRender — public boolean field on libVulpes multiblocks;
            // false when structure isn't formed.
            try {
                java.lang.reflect.Field f = tile.getClass().getField("canRender");
                info.put("canRender", f.get(tile));
            } catch (NoSuchFieldException e) {
                info.put("canRender", "<no field>");
            } catch (ReflectiveOperationException e) {
                info.put("canRender", "<reflect failed>");
            }
            // isITickable — handy for the test to know whether force-tick
            // will succeed.
            info.put("isITickable", tile instanceof net.minecraft.util.ITickable);
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        if (args.length >= 5 && "warp-trigger".equalsIgnoreCase(args[0])) {
            // /stellurgytest tile warp-trigger <dim> <x> <y> <z> — invokes the
            // production button-id=2 handler (the warp-go button). Wraps
            // onInventoryButtonPressed(2). Does NOT bypass production
            // gating (fuel, anchored, warpCore, destination); failure
            // surfaces as "station did not move" — the test reads
            // warp-state again to confirm.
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
            if (!(tile instanceof dev.stannismod.stellurgy.tile.station.TileWarpController)) {
                ProbeShared.send(sender, "{\"error\":\"tile not TileWarpController\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            dev.stannismod.stellurgy.tile.station.TileWarpController controller =
                    (dev.stannismod.stellurgy.tile.station.TileWarpController) tile;
            // The warp button is pressed by an operator who has the controller's screen open, because
            // the controller takes its buttons from nobody else. The screen is a bare one of this
            // controller: building its modules on a station sends the station's details to the
            // operator, and the fake player has no connection to send them on.
            net.minecraftforge.common.util.FakePlayer operator =
                    net.minecraftforge.common.util.FakePlayerFactory.getMinecraft(world);
            net.minecraft.inventory.Container hadOpen = operator.openContainer;
            operator.openContainer = new dev.stannismod.stellurgy.libvulpes.inventory.ContainerModular(operator,
                    new java.util.ArrayList<>(), controller, false, false);
            try {
                // Production GUI flow: GUI button -> PacketMachine(controller, (byte)2)
                // -> server's useNetworkData(sender, Side.SERVER, packetId=2, empty nbt).
                // onInventoryButtonPressed is the CLIENT-side dispatcher and does NOT contain the
                // warp gate code — useNetworkData on the server does.
                controller.useNetworkData(operator, net.minecraftforge.fml.relauncher.Side.SERVER,
                        (byte) 2, new net.minecraft.nbt.NBTTagCompound());
            } catch (RuntimeException e) {
                operator.openContainer = hadOpen;
                ProbeShared.send(sender, "{\"error\":\"warp trigger threw: "
                        + ProbeShared.escapeJson(e.getClass().getSimpleName() + ": " + e.getMessage())
                        + "\"}");
                return;
            }
            operator.openContainer = hadOpen;
            ProbeShared.send(sender, "{\"ok\":true}");
            return;
        }
        if (args.length >= 5 && "warp-search".equalsIgnoreCase(args[0])) {
            // /stellurgytest tile warp-search <dim> <x> <y> <z> — the controller's planet-search button, as
            // the server receives it: packet SEARCH into the controller's own useNetworkData, from an
            // operator holding the controller's screen open (the controller takes its buttons from nobody
            // else). Whether the search starts is the controller's decision; read it with `tile warp-state`
            // (searchProgress). The screen is a bare one, for the reason `warp-trigger` gives.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0),
                    ProbeShared.parseIntOr(args[4], 0)));
            if (!(tile instanceof dev.stannismod.stellurgy.tile.station.TileWarpController)) {
                ProbeShared.send(sender, "{\"error\":\"tile not TileWarpController\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            dev.stannismod.stellurgy.tile.station.TileWarpController controller =
                    (dev.stannismod.stellurgy.tile.station.TileWarpController) tile;
            net.minecraftforge.common.util.FakePlayer operator =
                    net.minecraftforge.common.util.FakePlayerFactory.getMinecraft(world);
            net.minecraft.inventory.Container hadOpen = operator.openContainer;
            operator.openContainer = new dev.stannismod.stellurgy.libvulpes.inventory.ContainerModular(operator,
                    new java.util.ArrayList<>(), controller, false, false);
            try {
                // SEARCH is packet 5 (TileWarpController.SEARCH, private).
                controller.useNetworkData(operator, net.minecraftforge.fml.relauncher.Side.SERVER,
                        (byte) 5, new net.minecraft.nbt.NBTTagCompound());
            } finally {
                operator.openContainer = hadOpen;
            }
            ProbeShared.send(sender, "{\"ok\":true}");
            return;
        }
        if (args.length >= 7 && "data-add".equalsIgnoreCase(args[0])) {
            // /stellurgytest tile data-add <dim> <x> <y> <z> <TYPE> <amount> — ARRANGE: put data into a tile
            // through its own addData, as a wired neighbour (a data bus, a data pipe) hands it over. Answers
            // `added`, what the tile accepted.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0),
                    ProbeShared.parseIntOr(args[4], 0)));
            if (!(tile instanceof dev.stannismod.stellurgy.api.satellite.IDataHandler)) {
                ProbeShared.send(sender, "{\"error\":\"tile takes no data\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            dev.stannismod.stellurgy.api.DataStorage.DataType type;
            try {
                type = dev.stannismod.stellurgy.api.DataStorage.DataType.valueOf(args[5].toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException e) {
                ProbeShared.send(sender, "{\"error\":\"unknown data type\",\"type\":\"" + ProbeShared.escapeJson(args[5]) + "\"}");
                return;
            }
            int added = ((dev.stannismod.stellurgy.api.satellite.IDataHandler) tile).addData(
                    ProbeShared.parseIntOr(args[6], 0), type, net.minecraft.util.EnumFacing.UP, true);
            ProbeShared.send(sender, "{\"ok\":true,\"added\":" + added + "}");
            return;
        }
        if (args.length >= 5 && "warp-trigger-debug".equalsIgnoreCase(args[0])) {
            // /stellurgytest tile warp-trigger-debug <dim> <x> <y> <z>
            // Reports per-gate state for the warp-trigger production
            // condition. Doesn't actually invoke the trigger — purely
            // diagnostic.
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
            if (!(tile instanceof dev.stannismod.stellurgy.tile.station.TileWarpController)) {
                ProbeShared.send(sender, "{\"error\":\"tile not TileWarpController\"}");
                return;
            }
            try {
                java.lang.reflect.Method gso = tile.getClass().getDeclaredMethod("getSpaceObject");
                gso.setAccessible(true);
                Object spaceObj = gso.invoke(tile);
                if (!(spaceObj instanceof SpaceStationObject)) {
                    ProbeShared.send(sender, "{\"hasStation\":false,\"reason\":\""
                            + (spaceObj == null ? "null" : spaceObj.getClass().getName())
                            + "\"}");
                    return;
                }
                SpaceStationObject sso = (SpaceStationObject) spaceObj;
                java.lang.reflect.Method getCost = tile.getClass().getDeclaredMethod("getTravelCost");
                getCost.setAccessible(true);
                int cost = (Integer) getCost.invoke(tile);
                java.lang.reflect.Method meets = tile.getClass().getDeclaredMethod(
                        "meetsArtifactReq",
                        dev.stannismod.stellurgy.dimension.DimensionProperties.class);
                meets.setAccessible(true);
                dev.stannismod.stellurgy.dimension.DimensionProperties destProps =
                        dev.stannismod.stellurgy.dimension.DimensionManager.getInstance()
                                .getDimensionProperties(sso.getDestOrbitingBody());
                boolean meetsArtifact = (Boolean) meets.invoke(tile, destProps);
                Map<String, Object> debug = new LinkedHashMap<>();
                debug.put("hasStation", true);
                debug.put("canTravel", sso.canTravel());
                debug.put("isAnchored", sso.isAnchored());
                debug.put("orbitingPlanetId", sso.getOrbitingPlanetId());
                debug.put("destOrbitingBody", sso.getDestOrbitingBody());
                debug.put("fuelAmount", sso.getFuelAmount());
                debug.put("travelCost", cost);
                debug.put("meetsArtifactReq", meetsArtifact);
                debug.put("destPropsNull", destProps == null);
                debug.put("destRequiredArtifactsEmpty", destProps != null && destProps.getRequiredArtifacts().isEmpty());
                debug.put("wouldUseFuelReturn", cost > sso.getFuelAmount() ? 0 : cost);
                debug.put("allGatesGreen",
                        !sso.isAnchored() && sso.canTravel() && meetsArtifact
                                && (cost <= sso.getFuelAmount()) && cost > 0);
                ProbeShared.send(sender, ProbeShared.jsonMap(debug));
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"reflection: "
                        + ProbeShared.escapeJson(e.getClass().getSimpleName() + ": " + e.getMessage()) + "\"}");
            }
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown tile subcommand — try force-tick | force-tick-clock | warp-state | warp-trigger | warp-trigger-debug | multiblock-state\"}");
    }

    // Commands probe -------------------------------------------------------


    void handleCommands(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length == 1 && "inspect".equals(args[0])) {
            Map<String, Object> report = new LinkedHashMap<>();
            Map<String, String> registrations = new java.util.TreeMap<>();
            for (Map.Entry<String, ICommand> registration : server.getCommandManager().getCommands().entrySet()) {
                registrations.put(registration.getKey(), registration.getValue().getName());
            }
            report.put("ok", true);
            report.put("registrations", registrations);
            report.put("bodyIds", java.util.Arrays.asList(DimensionManager.getInstance().getRegisteredDimensions()));
            List<Integer> stars = new java.util.ArrayList<>();
            for (dev.stannismod.stellurgy.api.dimension.solar.StellarBody star : DimensionManager.getInstance().getStars()) stars.add(star.getId());
            report.put("starIds", stars);
            report.put("loadedWorlds", java.util.Arrays.asList(net.minecraftforge.common.DimensionManager.getIDs()));
            ProbeShared.send(sender, new com.google.gson.Gson().toJson(report));
            return;
        }
        if (args.length >= 3 && "invoke".equals(args[0])) {
            int permissionLevel = Integer.parseInt(args[1]);
            if (!("ar".equals(args[2]) || "stellurgy".equals(args[2]) || "advrocketry".equals(args[2]))) {
                throw new IllegalArgumentException("commands invoke accepts only Stellurgy's command roots");
            }
            com.google.gson.JsonArray messages = new com.google.gson.JsonArray();
            List<Integer> requestedLevels = new java.util.ArrayList<>();
            ICommandSender observed = new ICommandSender() {
                @Override public String getName() { return "StellurgyTestCommandSender"; }
                @Override public void sendMessage(net.minecraft.util.text.ITextComponent message) {
                    messages.add(new com.google.gson.JsonParser().parse(net.minecraft.util.text.ITextComponent.Serializer.componentToJson(message)));
                }
                @Override public boolean canUseCommand(int requiredLevel, String commandName) {
                    requestedLevels.add(requiredLevel);
                    return permissionLevel >= requiredLevel;
                }
                @Override public net.minecraft.world.World getEntityWorld() { return sender.getEntityWorld(); }
                @Override public BlockPos getPosition() { return sender.getPosition(); }
                @Override public net.minecraft.util.math.Vec3d getPositionVector() { return sender.getPositionVector(); }
                @Override public MinecraftServer getServer() { return server; }
                @Override public boolean sendCommandFeedback() { return false; }
            };
            String command = String.join(" ", java.util.Arrays.copyOfRange(args, 2, args.length));
            List<Integer> before = new java.util.ArrayList<>(java.util.Arrays.asList(net.minecraftforge.common.DimensionManager.getIDs()));
            int result = server.getCommandManager().executeCommand(observed, command);
            Map<String, Object> report = new LinkedHashMap<>();
            report.put("ok", true);
            report.put("result", result);
            report.put("messages", messages);
            report.put("requestedLevels", requestedLevels);
            report.put("loadedBefore", before);
            report.put("loadedAfter", java.util.Arrays.asList(net.minecraftforge.common.DimensionManager.getIDs()));
            ProbeShared.send(sender, new com.google.gson.Gson().toJson(report));
            return;
        }
        if (args.length == 0 || "list".equalsIgnoreCase(args[0])) {
            // Use a TreeSet for stable / sorted output so test diffs stay readable.
            java.util.Set<String> sortedNames = new java.util.TreeSet<>();
            for (ICommand cmd : server.getCommandManager().getCommands().values()) {
                sortedNames.add(cmd.getName());
            }
            StringBuilder builder = new StringBuilder("{\"commands\":[");
            boolean first = true;
            for (String name : sortedNames) {
                if (!first) builder.append(',');
                first = false;
                builder.append('"').append(ProbeShared.escapeJson(name)).append('"');
            }
            builder.append("]}");
            ProbeShared.send(sender, builder.toString());
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown commands subcommand — try list\"}");
    }

    // Energy probe -------------------------------------------------------


    void handleEnergy(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length >= 5 && "capabilities".equalsIgnoreCase(args[0])) {
            TileEntity tile = ProbeShared.tileAt(server, args, 1);
            if (tile == null) {
                ProbeShared.send(sender, "{\"error\":\"no tile at the requested position\"}");
                return;
            }
            java.util.Map<String, Object> report = new java.util.LinkedHashMap<>();
            java.util.Map<String, net.minecraftforge.common.capabilities.Capability<?>> capabilities = new java.util.LinkedHashMap<>();
            capabilities.put("forge", net.minecraftforge.energy.CapabilityEnergy.ENERGY);
            capabilities.put("teslaConsumer", dev.stannismod.stellurgy.libvulpes.cap.TeslaHandler.TESLA_CONSUMER);
            capabilities.put("teslaProducer", dev.stannismod.stellurgy.libvulpes.cap.TeslaHandler.TESLA_PRODUCER);
            capabilities.put("teslaHolder", dev.stannismod.stellurgy.libvulpes.cap.TeslaHandler.TESLA_HOLDER);
            for (java.util.Map.Entry<String, net.minecraftforge.common.capabilities.Capability<?>> entry : capabilities.entrySet()) {
                java.util.Map<String, Object> capability = new java.util.LinkedHashMap<>();
                capability.put("registered", entry.getValue() != null);
                java.util.List<Boolean> advertised = new java.util.ArrayList<>();
                java.util.List<Boolean> supplied = new java.util.ArrayList<>();
                if (entry.getValue() != null) {
                    java.util.List<net.minecraft.util.EnumFacing> faces = new java.util.ArrayList<>();
                    faces.add(null);
                    faces.addAll(java.util.Arrays.asList(net.minecraft.util.EnumFacing.values()));
                    for (net.minecraft.util.EnumFacing face : faces) {
                        advertised.add(tile.hasCapability(entry.getValue(), face));
                        supplied.add(tile.getCapability(entry.getValue(), face) != null);
                    }
                }
                capability.put("advertised", advertised);
                capability.put("supplied", supplied);
                report.put(entry.getKey(), capability);
            }
            ProbeShared.send(sender, new com.google.gson.Gson().toJson(report));
            return;
        }
        if (args.length >= 4 && "stored".equalsIgnoreCase(args[0])) {
            // energy stored [dim] <x> <y> <z>  — single signature: dim required for clarity.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = args.length >= 5 ? ProbeShared.parseIntOr(args[4], 0) : 0;
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            BlockPos pos = new BlockPos(x, y, z);
            TileEntity tile = world.getTileEntity(pos);
            if (tile == null) {
                ProbeShared.send(sender, "{\"error\":\"no tile entity\",\"pos\":[" + x + "," + y + "," + z + "]}");
                return;
            }
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("dim", dim);
            info.put("posX", x);
            info.put("posY", y);
            info.put("posZ", z);
            info.put("tileClass", tile.getClass().getName());

            // Try Forge's energy capability on every face. Reports the first face
            // that exposes IEnergyStorage and its current/max values.
            net.minecraftforge.energy.IEnergyStorage es = null;
            String face = "null";
            for (net.minecraft.util.EnumFacing dir : net.minecraft.util.EnumFacing.values()) {
                if (tile.hasCapability(net.minecraftforge.energy.CapabilityEnergy.ENERGY, dir)) {
                    es = tile.getCapability(net.minecraftforge.energy.CapabilityEnergy.ENERGY, dir);
                    face = dir.name();
                    break;
                }
            }
            if (es == null && tile.hasCapability(net.minecraftforge.energy.CapabilityEnergy.ENERGY, null)) {
                es = tile.getCapability(net.minecraftforge.energy.CapabilityEnergy.ENERGY, null);
                face = "null";
            }
            if (es == null) {
                info.put("hasEnergy", false);
            } else {
                info.put("hasEnergy", true);
                info.put("energyFace", face);
                info.put("energyStored", es.getEnergyStored());
                info.put("energyMax", es.getMaxEnergyStored());
                info.put("canExtract", es.canExtract());
                info.put("canReceive", es.canReceive());
            }
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        if (args.length >= 5 && "inject".equalsIgnoreCase(args[0])) {
            // energy inject <dim> <x> <y> <z> <amount> [simulate]
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            int amount = args.length >= 6 ? ProbeShared.parseIntOr(args[5], 0) : 0;
            boolean simulate = args.length >= 7 && Boolean.parseBoolean(args[6]);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (tile == null) {
                ProbeShared.send(sender, "{\"error\":\"no tile entity\",\"pos\":[" + x + "," + y + "," + z + "]}");
                return;
            }
            net.minecraftforge.energy.IEnergyStorage es = null;
            for (net.minecraft.util.EnumFacing dir : net.minecraft.util.EnumFacing.values()) {
                if (tile.hasCapability(net.minecraftforge.energy.CapabilityEnergy.ENERGY, dir)) {
                    es = tile.getCapability(net.minecraftforge.energy.CapabilityEnergy.ENERGY, dir);
                    break;
                }
            }
            if (es == null && tile.hasCapability(net.minecraftforge.energy.CapabilityEnergy.ENERGY, null)) {
                es = tile.getCapability(net.minecraftforge.energy.CapabilityEnergy.ENERGY, null);
            }
            if (es == null) {
                ProbeShared.send(sender, "{\"error\":\"tile has no IEnergyStorage capability\"}");
                return;
            }
            int accepted = es.receiveEnergy(amount, simulate);
            ProbeShared.send(sender, "{\"ok\":true,\"accepted\":" + accepted
                    + ",\"stored\":" + es.getEnergyStored()
                    + ",\"max\":" + es.getMaxEnergyStored() + "}");
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown energy subcommand — try stored <dim> <x> <y> <z> | inject <dim> <x> <y> <z> <amount>\"}");
    }

    // Rocket infrastructure probe ---------------------------------------


    void handleGuidanceHatch(MinecraftServer server, ICommandSender sender, String[] args) {
        if ("guidance-rocket-chip".equals(args[0]) && args.length == 3) {
            EntityRocket rocket = probe.rocketMission.findRocket(server, Integer.parseInt(args[1]));
            if (rocket == null || rocket.storage == null || rocket.storage.getGuidanceComputer() == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket has no guidance computer\"}");
                return;
            }
            net.minecraft.item.Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(args[2]));
            if (item == null) {
                ProbeShared.send(sender, "{\"error\":\"unknown chip item\"}");
                return;
            }
            rocket.storage.getGuidanceComputer().setInventorySlotContents(0, new net.minecraft.item.ItemStack(item));
            ProbeShared.send(sender, "{\"ok\":true}");
            return;
        }
        if (args.length < 5) {
            ProbeShared.send(sender, "{\"error\":\"guidance hatch verb needs dim x y z and its argument\"}");
            return;
        }
        World world = server.getWorld(Integer.parseInt(args[1]));
        TileEntity tile = world == null ? null : world.getTileEntity(new BlockPos(
                Integer.parseInt(args[2]), Integer.parseInt(args[3]), Integer.parseInt(args[4])));
        if (!(tile instanceof dev.stannismod.stellurgy.tile.infrastructure.TileGuidanceComputerAccessHatch)) {
            ProbeShared.send(sender, "{\"error\":\"no guidance hatch at this address\"}");
            return;
        }
        dev.stannismod.stellurgy.tile.infrastructure.TileGuidanceComputerAccessHatch hatch =
                (dev.stannismod.stellurgy.tile.infrastructure.TileGuidanceComputerAccessHatch) tile;
        if ("guidance-start-link".equals(args[0]) && args.length == 5) {
            if (probe.fakePlayer == null || probe.fakePlayer.world != world) {
                ProbeShared.send(sender, "{\"error\":\"ensure the headless player in this world before using its linker\"}");
                return;
            }
            boolean accepted = hatch.onLinkStart(new net.minecraft.item.ItemStack(
                    dev.stannismod.stellurgy.libvulpes.api.LibVulpesItems.itemLinker), hatch, probe.fakePlayer, world);
            ProbeShared.send(sender, "{\"ok\":true,\"accepted\":" + accepted + "}");
            return;
        }
        if ("guidance-settings".equals(args[0]) && args.length == 6) {
            net.minecraft.nbt.NBTTagCompound saved = hatch.writeToNBT(new net.minecraft.nbt.NBTTagCompound());
            saved.setShort("statuses", Short.parseShort(args[5]));
            hatch.readFromNBT(saved);
            hatch.markDirty();
            ProbeShared.send(sender, "{\"ok\":true,\"mask\":" + hatch.writeToNBT(new net.minecraft.nbt.NBTTagCompound()).getShort("statuses") + "}");
            return;
        }
        if ("guidance-take".equals(args[0]) && args.length == 6) {
            net.minecraft.item.ItemStack taken;
            if ("decrement".equals(args[5])) taken = hatch.decrStackSize(0, 1);
            else if ("remove".equals(args[5])) taken = hatch.removeStackFromSlot(0);
            else if ("clear".equals(args[5])) {
                hatch.clear();
                taken = net.minecraft.item.ItemStack.EMPTY;
            } else {
                ProbeShared.send(sender, "{\"error\":\"operation must be decrement, remove or clear\"}");
                return;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"empty\":" + taken.isEmpty() + ",\"count\":" + taken.getCount()
                    + ",\"item\":\"" + (taken.isEmpty() ? "" : taken.getItem().getRegistryName()) + "\"}");
            return;
        }
        if (("guidance-info".equals(args[0]) && args.length == 7)
                || ("guidance-write".equals(args[0]) && args.length == 6)) {
            String itemName = args[args.length - 1];
            net.minecraft.item.Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(itemName));
            if (item == null) {
                ProbeShared.send(sender, "{\"error\":\"unknown inventory item\"}");
                return;
            }
            net.minecraft.item.ItemStack offered = new net.minecraft.item.ItemStack(item);
            if ("guidance-write".equals(args[0])) {
                hatch.setInventorySlotContents(0, offered);
                ProbeShared.send(sender, "{\"ok\":true}");
                return;
            }
            EntityRocket rocket = probe.rocketMission.findRocket(server, Integer.parseInt(args[5]));
            if (rocket == null || rocket.storage == null || rocket.storage.getGuidanceComputer() == null) {
                ProbeShared.send(sender, "{\"error\":\"observation rocket has no guidance computer\"}");
                return;
            }
            net.minecraft.item.ItemStack proxy = hatch.getStackInSlot(0);
            net.minecraft.item.ItemStack direct = rocket.storage.getGuidanceComputer().getStackInSlot(0);
            ProbeShared.send(sender, "{\"ok\":true,\"proxyEmpty\":" + proxy.isEmpty()
                    + ",\"proxyItem\":\"" + (proxy.isEmpty() ? "" : proxy.getItem().getRegistryName())
                    + "\",\"rocketEmpty\":" + direct.isEmpty()
                    + ",\"rocketItem\":\"" + (direct.isEmpty() ? "" : direct.getItem().getRegistryName())
                    + "\",\"valid\":" + hatch.isItemValidForSlot(0, offered)
                    + ",\"rocketValid\":" + rocket.storage.getGuidanceComputer().isItemValidForSlot(0, offered) + "}");
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown guidance hatch verb or arguments\"}");
    }

}