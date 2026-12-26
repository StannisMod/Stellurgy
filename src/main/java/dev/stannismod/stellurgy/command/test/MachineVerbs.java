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
 * Machine verbs of the stellurgytest probe command, split out of
 * TestProbeCommand as a packaging-only move: bodies and signatures are
 * unchanged, and the dispatcher reaches this family through its field
 * on TestProbeCommand.
 */
final class MachineVerbs {
    private final TestProbeCommand probe;

    MachineVerbs(TestProbeCommand probe) {
        this.probe = probe;
    }

    private void handleDrillLifecycle(MinecraftServer server, ICommandSender sender, String[] args) throws ReflectiveOperationException {
        if (args.length < 5) {
            ProbeShared.send(sender, "{\"error\":\"drill verb needs dim x y z\"}");
            return;
        }
        World world = server.getWorld(Integer.parseInt(args[1]));
        TileEntity tile = world == null ? null : world.getTileEntity(new BlockPos(Integer.parseInt(args[2]),
                Integer.parseInt(args[3]), Integer.parseInt(args[4])));
        if (!(tile instanceof dev.stannismod.stellurgy.tile.multiblock.orbitallaserdrill.TileOrbitalLaserDrill)) {
            ProbeShared.send(sender, "{\"error\":\"no orbital laser drill at this address\"}");
            return;
        }
        dev.stannismod.stellurgy.tile.multiblock.orbitallaserdrill.TileOrbitalLaserDrill drill =
                (dev.stannismod.stellurgy.tile.multiblock.orbitallaserdrill.TileOrbitalLaserDrill) tile;
        if ("drill-world-teardown".equals(args[0]) && args.length == 6) {
            DrillResourceSnapshot before = DrillResourceSnapshot.capture(drill);
            net.minecraft.world.WorldServer source = (net.minecraft.world.WorldServer) world;
            Map<String, Object> details = new LinkedHashMap<>();
            if ("block".equals(args[5])) {
                details.put("blockRemoved", source.setBlockToAir(drill.getPos()));
            } else if ("chunk".equals(args[5])) {
                int cx = drill.getPos().getX() >> 4, cz = drill.getPos().getZ() >> 4;
                net.minecraft.world.gen.ChunkProviderServer provider = source.getChunkProvider();
                net.minecraft.world.chunk.Chunk loaded = provider.getLoadedChunk(cx, cz);
                net.minecraftforge.common.ForgeChunkManager.Ticket fixture = probe.worldAdmin.chunkTickets.remove(probe.worldAdmin.ticketKey(source.provider.getDimension(), cx, cz));
                if (fixture != null) net.minecraftforge.common.ForgeChunkManager.releaseTicket(fixture);
                if (loaded != null) {
                    provider.queueUnload(loaded);
                    int loadedAtStart = provider.id2ChunkMap.size();
                    for (int drain = 0; drain < loadedAtStart && provider.id2ChunkMap.containsKey(net.minecraft.util.math.ChunkPos.asLong(cx, cz)); drain++) {
                        provider.tick();
                    }
                    source.updateEntities();
                }
                details.put("chunkRemoved", !provider.id2ChunkMap.containsKey(net.minecraft.util.math.ChunkPos.asLong(cx, cz)));
            } else if ("dimension".equals(args[5])) {
                for (Map.Entry<String, net.minecraftforge.common.ForgeChunkManager.Ticket> entry : new ArrayList<>(probe.worldAdmin.chunkTickets.entrySet())) {
                    if (entry.getValue().world == source && probe.worldAdmin.chunkTickets.remove(entry.getKey(), entry.getValue())) {
                        net.minecraftforge.common.ForgeChunkManager.releaseTicket(entry.getValue());
                    }
                }
                int sourceDim = source.provider.getDimension();
                net.minecraftforge.common.DimensionManager.keepDimensionLoaded(sourceDim, false);
                net.minecraftforge.common.DimensionManager.unloadWorld(sourceDim);
                for (int drain = 0; drain <= net.minecraftforge.common.ForgeModContainer.dimensionUnloadQueueDelay; drain++) {
                    net.minecraftforge.common.DimensionManager.unloadWorlds(server.worldTickTimes);
                }
                details.put("dimensionRemoved", net.minecraftforge.common.DimensionManager.getWorld(sourceDim) == null);
            } else {
                ProbeShared.send(sender, "{\"error\":\"unknown world teardown: block, chunk or dimension required\"}");
                return;
            }
            Map<String, Object> result = before.fields();
            result.putAll(details);
            result.put("ok", true);
            ProbeShared.send(sender, new com.google.gson.Gson().toJson(result));
            return;
        }
        if ("drill-terraform-queue".equals(args[0]) && args.length == 7) {
            java.lang.reflect.Field orbit = drill.getClass().getDeclaredField("orbitWorld");
            orbit.setAccessible(true);
            World target = (World) orbit.get(drill);
            dev.stannismod.stellurgy.util.TerraformingHelper helper = target == null ? null
                    : dev.stannismod.stellurgy.util.TerraformingHelper.of(target);
            if (helper == null) {
                ProbeShared.send(sender, "{\"error\":\"the controller has no initialized terraforming helper\"}");
                return;
            }
            helper.add_position_to_queue(new BlockPos(Integer.parseInt(args[5]), 0, Integer.parseInt(args[6])));
            ProbeShared.send(sender, "{\"ok\":true,\"hasQueuedWork\":" + helper.has_blocks_in_tf_queue() + "}");
            return;
        }
        if ("drill-operation".equals(args[0]) && args.length == 5) {
            if (!drill.isRunning()) {
                ProbeShared.send(sender, "{\"error\":\"the selected drill strategy is not active\"}");
                return;
            }
            java.lang.reflect.Field selected = drill.getClass().getDeclaredField("drill");
            selected.setAccessible(true);
            Object strategy = selected.get(drill);
            java.lang.reflect.Method operation = strategy.getClass().getDeclaredMethod("performOperation");
            operation.setAccessible(true);
            DrillResourceSnapshot before = DrillResourceSnapshot.capture(drill);
            try {
                operation.invoke(strategy);
            } catch (java.lang.reflect.InvocationTargetException failure) {
                ProbeShared.send(sender, "{\"error\":\"the drill operation threw\",\"detail\":\""
                        + ProbeShared.escapeJson(failure.getCause().toString()) + "\"}");
                return;
            }
            Map<String, Object> result = before.fields();
            result.put("ok", true);
            ProbeShared.send(sender, new com.google.gson.Gson().toJson(result));
            return;
        }
        if ("drill-check".equals(args[0]) && args.length == 5) {
            DrillResourceSnapshot before = DrillResourceSnapshot.capture(drill);
            drill.checkCanRun();
            Map<String, Object> result = before.fields();
            result.put("ok", true);
            ProbeShared.send(sender, new com.google.gson.Gson().toJson(result));
            return;
        }
        if ("drill-energy".equals(args[0]) && args.length == 6) {
            int requestedRf = Integer.parseInt(args[5]);
            if (requestedRf < 0) {
                ProbeShared.send(sender, "{\"error\":\"stored RF must be nonnegative\"}");
                return;
            }
            drill.getBatteries().setEnergyStored(requestedRf);
            ProbeShared.send(sender, "{\"ok\":true,\"storedRf\":" + drill.getBatteries().getUniversalEnergyStored()
                    + ",\"capacityRf\":" + drill.getBatteries().getMaxEnergyStored() + "}");
            return;
        }
        if ("drill-callback".equals(args[0]) && args.length == 6) {
            DrillResourceSnapshot before = DrillResourceSnapshot.capture(drill);
            if ("onDestroy".equals(args[5])) drill.onDestroy();
            else if ("onChunkUnload".equals(args[5])) drill.onChunkUnload();
            else if ("invalidate".equals(args[5])) drill.invalidate();
            else {
                ProbeShared.send(sender, "{\"error\":\"unknown drill lifecycle callback\"}");
                return;
            }
            Map<String, Object> result = before.fields();
            result.put("ok", true);
            ProbeShared.send(sender, new com.google.gson.Gson().toJson(result));
            return;
        }
        if ("drill-info".equals(args[0]) && args.length == 5) {
            Map<String, Object> result = DrillResourceSnapshot.capture(drill).fields();
            java.lang.reflect.Field voidMode = drill.getClass().getDeclaredField("voidMiningMode");
            voidMode.setAccessible(true);
            result.put("ok", true);
            result.put("mode", drill.getMode().name());
            result.put("voidMiningMode", voidMode.getBoolean(drill));
            result.put("running", drill.isRunning());
            result.put("hasOperationPower", drill.hasPowerForOperation());
            result.put("storedRf", drill.getBatteries().getUniversalEnergyStored());
            ProbeShared.send(sender, new com.google.gson.Gson().toJson(result));
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown drill verb or arguments\"}");
    }


    private void handleConsumerEnergyTick(MinecraftServer server, ICommandSender sender, String[] args) throws ReflectiveOperationException {
        boolean updating = "consumer-update-with-energy".equals(args[0]);
        if (args.length != (updating ? 6 : 5)) {
            ProbeShared.send(sender, "{\"error\":\"consumer verb needs dim x y z and, for an update, initial stored FE\"}");
            return;
        }
        World world = server.getWorld(Integer.parseInt(args[1]));
        TileEntity tile = world == null ? null : world.getTileEntity(new BlockPos(Integer.parseInt(args[2]), Integer.parseInt(args[3]), Integer.parseInt(args[4])));
        if (!(tile instanceof dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiPowerConsumer)) {
            ProbeShared.send(sender, "{\"error\":\"no multiblock consumer at this address\"}");
            return;
        }
        dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiPowerConsumer consumer =
                (dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiPowerConsumer) tile;
        java.lang.reflect.Field power = dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiPowerConsumer.class.getDeclaredField("powerPerTick");
        java.lang.reflect.Field completion = dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiPowerConsumer.class.getDeclaredField("completionTime");
        java.lang.reflect.Field progress = dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiPowerConsumer.class.getDeclaredField("currentTime");
        power.setAccessible(true);
        completion.setAccessible(true);
        progress.setAccessible(true);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("tileClass", consumer.getClass().getName());
        result.put("baseFePerTick", power.getInt(consumer));
        result.put("multiplier", consumer.getPowerMultiplier());
        if (updating) {
            int requested = Integer.parseInt(args[5]);
            if (requested < 0) {
                ProbeShared.send(sender, "{\"error\":\"initial stored FE must be nonnegative\"}");
                return;
            }
            consumer.getBatteries().setEnergyStored(requested);
            result.put("storedBeforeFe", consumer.getBatteries().getUniversalEnergyStored());
            result.put("progressBeforeTicks", progress.getInt(consumer));
            result.put("completionBeforeTicks", completion.getInt(consumer));
            result.put("runningBefore", consumer.isRunning());
            result.put("formedBefore", consumer.isComplete());
            if (consumer instanceof dev.stannismod.stellurgy.tile.multiblock.TileAstrobodyDataProcessor) {
                result.put("compositionBeforeTicks", consumer.getProgress(1));
                result.put("compositionCompletionTicks", consumer.getTotalProgress(1));
            }
            consumer.update();
            result.put("storedAfterFe", consumer.getBatteries().getUniversalEnergyStored());
            result.put("progressAfterTicks", progress.getInt(consumer));
            if (consumer instanceof dev.stannismod.stellurgy.tile.multiblock.TileAstrobodyDataProcessor) {
                result.put("compositionAfterTicks", consumer.getProgress(1));
            }
        } else {
            result.put("storedFe", consumer.getBatteries().getUniversalEnergyStored());
            result.put("progressTicks", progress.getInt(consumer));
            result.put("completionTicks", completion.getInt(consumer));
            result.put("enabled", consumer.getMachineEnabled());
            result.put("formed", consumer.isComplete());
        }
        result.put("ok", true);
        ProbeShared.send(sender, new com.google.gson.Gson().toJson(result));
    }


    private void handleRecirculatorEnergyCycle(MinecraftServer server, ICommandSender sender, String[] args) throws ReflectiveOperationException {
        if (args.length != 7) {
            ProbeShared.send(sender, "{\"error\":\"recirculator cycle needs dim x y z initialStoredFe updateCount\"}");
            return;
        }
        World world = server.getWorld(Integer.parseInt(args[1]));
        TileEntity tile = world == null ? null : world.getTileEntity(new BlockPos(Integer.parseInt(args[2]), Integer.parseInt(args[3]), Integer.parseInt(args[4])));
        if (!(tile instanceof dev.stannismod.stellurgy.tile.atmosphere.TileAirRecirculator)) {
            ProbeShared.send(sender, "{\"error\":\"no recirculator at this address\"}");
            return;
        }
        int requested = Integer.parseInt(args[5]);
        int updates = Integer.parseInt(args[6]);
        if (requested < 0 || updates < 1) {
            ProbeShared.send(sender, "{\"error\":\"energy must be nonnegative and update count positive\"}");
            return;
        }
        dev.stannismod.stellurgy.tile.atmosphere.TileAirRecirculator consumer =
                (dev.stannismod.stellurgy.tile.atmosphere.TileAirRecirculator) tile;
        java.lang.reflect.Method zoneAir = consumer.getClass().getDeclaredMethod("getZoneAir");
        zoneAir.setAccessible(true);
        dev.stannismod.stellurgy.atmosphere.AirState before = (dev.stannismod.stellurgy.atmosphere.AirState) zoneAir.invoke(consumer);
        if (before == null) {
            ProbeShared.send(sender, "{\"error\":\"recirculator has no served zone\"}");
            return;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("baseFePerOperation", consumer.getPowerPerOperation());
        result.put("multiplier", dev.stannismod.stellurgy.libvulpes.Configuration.powerMult);
        result.put("co2Before", before.getCarbonDioxide());
        result.put("oxygenBefore", before.getOxygen());
        consumer.setEnergyStored(requested);
        result.put("storedBeforeFe", consumer.getUniversalEnergyStored());
        for (int step = 0; step < updates; step++) consumer.update();
        dev.stannismod.stellurgy.atmosphere.AirState after = (dev.stannismod.stellurgy.atmosphere.AirState) zoneAir.invoke(consumer);
        if (after == null) {
            ProbeShared.send(sender, "{\"error\":\"recirculator lost its served zone during updates\"}");
            return;
        }
        result.put("storedAfterFe", consumer.getUniversalEnergyStored());
        result.put("co2After", after.getCarbonDioxide());
        result.put("oxygenAfter", after.getOxygen());
        result.put("updates", updates);
        result.put("ok", true);
        ProbeShared.send(sender, new com.google.gson.Gson().toJson(result));
    }


    /**
     * {@code machine analyser-reduction <dim> <x> <y> <z>} - READ: the planet analyser's reduction
     * state and the records its carrier slots hold, in one reply. Reports the machine's last
     * reduction verdict and report lines (the same lines the GUI's readout shows), and for each of
     * the reduction's slots (1, 2, 3) the stack's registry name, how many measurements it carries
     * and each record's quantity, kind, value, uncertainty, origin and observation tick. Nothing is
     * written, ticked or reduced.
     */
    private void handleAnalyserReduction(MinecraftServer server, ICommandSender sender, String[] args) {
        World world = server.getWorld(ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
        TileEntity tile = world == null ? null : world.getTileEntity(new BlockPos(
                ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0),
                ProbeShared.parseIntOr(args[4], 0)));
        if (!(tile instanceof dev.stannismod.stellurgy.tile.multiblock.TileAstrobodyDataProcessor)) {
            ProbeShared.send(sender, "{\"error\":\"no planet analyser at this address\"}");
            return;
        }
        dev.stannismod.stellurgy.tile.multiblock.TileAstrobodyDataProcessor analyser =
                (dev.stannismod.stellurgy.tile.multiblock.TileAstrobodyDataProcessor) tile;
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("reductionStatus", analyser.reductionStatus());
        out.put("reductionLines", new ArrayList<>(analyser.reductionReport()));
        List<Map<String, Object>> slots = new ArrayList<>();
        for (int slot = 1; slot <= 3; slot++) {
            net.minecraft.item.ItemStack stack = analyser.getStackInSlot(slot);
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("slot", slot);
            entry.put("item", stack.isEmpty() || stack.getItem().getRegistryName() == null
                    ? null : stack.getItem().getRegistryName().toString());
            List<Map<String, Object>> records = new ArrayList<>();
            if (!stack.isEmpty() && stack.getItem() instanceof dev.stannismod.stellurgy.item.IMeasurementCarrier) {
                for (dev.stannismod.stellurgy.measurement.MeasurementRecord record
                        : ((dev.stannismod.stellurgy.item.IMeasurementCarrier) stack.getItem())
                        .measurementsOf(stack).list()) {
                    Map<String, Object> rm = new LinkedHashMap<>();
                    rm.put("quantity", record.quantity().key());
                    rm.put("kind", record.kind().name());
                    rm.put("value", record.value());
                    rm.put("uncertainty", record.uncertainty());
                    rm.put("origin", record.origin());
                    rm.put("tick", record.observedTick());
                    records.add(rm);
                }
            }
            entry.put("measurementCount", records.size());
            entry.put("records", records);
            slots.add(entry);
        }
        out.put("slots", slots);
        ProbeShared.send(sender, new com.google.gson.Gson().toJson(out));
    }

    void handleMachine(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length >= 5 && "analyser-reduction".equalsIgnoreCase(args[0])) {
            handleAnalyserReduction(server, sender, args);
            return;
        }
        if (args.length >= 1 && args[0].toLowerCase(java.util.Locale.ROOT).startsWith("comparator-")) {
            ComparatorVerbs.handle(server, sender, args);
            return;
        }
        if (args.length == 2 && "first-ore-block".equals(args[0])) {
            // getOres(name) can create a missing entry; this verb only reads an existing one.
            if (!net.minecraftforge.oredict.OreDictionary.doesOreNameExist(args[1])) {
                ProbeShared.send(sender, "{\"error\":\"ore entry does not exist\"}");
                return;
            }
            net.minecraft.block.state.IBlockState state = probe.itemFluid.firstOreDictBlockState(args[1]);
            if (state == null) {
                ProbeShared.send(sender, "{\"error\":\"first ore entry is not a placeable block\"}");
                return;
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("ore", args[1]);
            result.put("block", state.getBlock().getRegistryName().toString());
            result.put("meta", state.getBlock().getMetaFromState(state));
            result.put("ok", true);
            ProbeShared.send(sender, new com.google.gson.Gson().toJson(result));
            return;
        }
        if (args.length > 0 && "recirculator-cycle-with-energy".equals(args[0])) {
            try {
                handleRecirculatorEnergyCycle(server, sender, args);
            } catch (ReflectiveOperationException | IllegalArgumentException failure) {
                ProbeShared.send(sender, "{\"error\":\"recirculator cycle failed\",\"detail\":\"" + ProbeShared.escapeJson(failure.toString()) + "\"}");
            }
            return;
        }
        if (args.length > 0 && ("consumer-info".equals(args[0]) || "consumer-update-with-energy".equals(args[0]))) {
            try {
                handleConsumerEnergyTick(server, sender, args);
            } catch (ReflectiveOperationException | IllegalArgumentException failure) {
                ProbeShared.send(sender, "{\"error\":\"consumer observation failed\",\"detail\":\"" + ProbeShared.escapeJson(failure.toString()) + "\"}");
            }
            return;
        }
        if (args.length > 0 && (args[0].startsWith("plug-") || args[0].startsWith("pointer-"))) {
            try {
                ProbeShared.send(sender, new com.google.gson.Gson().toJson(PowerPointerProbe.execute(server, args)));
            } catch (ReflectiveOperationException | IllegalArgumentException failure) {
                ProbeShared.send(sender, "{\"error\":\"power port operation failed\",\"detail\":\"" + ProbeShared.escapeJson(failure.toString()) + "\"}");
            }
            return;
        }
        if (args.length > 0 && args[0].startsWith("drill-")) {
            try {
                handleDrillLifecycle(server, sender, args);
            } catch (ReflectiveOperationException failure) {
                ProbeShared.send(sender, "{\"error\":\"the drill mode could not be read\",\"detail\":\"" + ProbeShared.escapeJson(failure.toString()) + "\"}");
            }
            return;
        }
        if (args.length == 1 && "chemical-special-reload".equals(args[0])) {
            dev.stannismod.stellurgy.tile.multiblock.machine.TileChemicalReactor.reloadRecipesSpecial();
            ProbeShared.send(sender, "{\"ok\":true}");
            return;
        }
        if (args.length == 1 && "chemical-recipe-state".equals(args[0])) {
            List<Map<String, Object>> rows = new ArrayList<>();
            int sealedOutputs = 0;
            for (dev.stannismod.stellurgy.libvulpes.interfaces.IRecipe recipe :
                    dev.stannismod.stellurgy.libvulpes.recipe.RecipesMachine.getInstance().getRecipes(
                            dev.stannismod.stellurgy.tile.multiblock.machine.TileChemicalReactor.class)) {
                if (!(recipe instanceof dev.stannismod.stellurgy.libvulpes.recipe.RecipesMachine.Recipe)) {
                    ProbeShared.send(sender, "{\"error\":\"the recipe's declared chance outputs cannot be inspected\",\"type\":\"" + ProbeShared.escapeJson(recipe.getClass().getName()) + "\"}");
                    return;
                }
                Map<String, Object> row = new LinkedHashMap<>();
                List<String> inputs = new ArrayList<>();
                for (List<net.minecraft.item.ItemStack> variants : recipe.getIngredients()) {
                    inputs.add(new com.google.gson.Gson().toJson(chemicalRecipeItems(variants)));
                }
                java.util.Collections.sort(inputs);
                row.put("inputs", inputs);
                List<net.minecraft.item.ItemStack> outputs = new ArrayList<>();
                List<String> outputChances = new ArrayList<>();
                for (dev.stannismod.stellurgy.libvulpes.recipe.RecipesMachine.ChanceItemStack output :
                        ((dev.stannismod.stellurgy.libvulpes.recipe.RecipesMachine.Recipe) recipe).getChanceOutputs()) {
                    outputs.add(output.stack);
                    outputChances.add(output.stack.writeToNBT(new net.minecraft.nbt.NBTTagCompound()).toString() + "@" + output.chance);
                }
                java.util.Collections.sort(outputChances);
                row.put("outputs", outputChances);
                row.put("fluidInputs", chemicalRecipeFluids(recipe.getFluidIngredients()));
                row.put("fluidOutputs", chemicalRecipeFluids(recipe.getFluidOutputs()));
                row.put("time", recipe.getTime());
                row.put("power", recipe.getPower());
                rows.add(row);
                for (net.minecraft.item.ItemStack output : outputs) {
                    if (net.minecraft.enchantment.EnchantmentHelper.getEnchantmentLevel(
                            dev.stannismod.stellurgy.api.StellurgyAPI.enchantmentSpaceProtection, output) > 0) sealedOutputs++;
                }
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("recipes", rows);
            result.put("sealedOutputs", sealedOutputs);
            result.put("serverTick", server.getTickCounter());
            ProbeShared.send(sender, new com.google.gson.Gson().toJson(result));
            return;
        }
        if (args.length == 6 && "terraformer-mode".equalsIgnoreCase(args[0])) {
            World world = server.getWorld(Integer.parseInt(args[1]));
            TileEntity tile = world == null ? null : world.getTileEntity(new BlockPos(
                    Integer.parseInt(args[2]), Integer.parseInt(args[3]), Integer.parseInt(args[4])));
            if (!(tile instanceof dev.stannismod.stellurgy.tile.multiblock.TileAtmosphereTerraformer)) {
                ProbeShared.send(sender, "{\"error\":\"no terraformer at this address\"}");
                return;
            }
            int selected;
            if ("increase".equals(args[5])) selected = 0;
            else if ("decrease".equals(args[5])) selected = 1;
            else {
                ProbeShared.send(sender, "{\"error\":\"mode must be increase or decrease\"}");
                return;
            }
            net.minecraft.nbt.NBTTagCompound state = tile.writeToNBT(new net.minecraft.nbt.NBTTagCompound());
            state.setInteger("selected", selected);
            tile.readFromNBT(state);
            tile.markDirty();
            net.minecraft.nbt.NBTTagCompound readback = tile.writeToNBT(new net.minecraft.nbt.NBTTagCompound());
            ProbeShared.send(sender, "{\"ok\":true,\"selected\":" + readback.getInteger("selected") + "}");
            return;
        }
        if (args.length == 6 && "stored-energy".equalsIgnoreCase(args[0])) {
            World world = server.getWorld(Integer.parseInt(args[1]));
            TileEntity tile = world == null ? null : world.getTileEntity(new BlockPos(
                    Integer.parseInt(args[2]), Integer.parseInt(args[3]), Integer.parseInt(args[4])));
            if (!(tile instanceof dev.stannismod.stellurgy.libvulpes.api.IUniversalEnergy)) {
                ProbeShared.send(sender, "{\"error\":\"no universal-energy consumer at this address\"}");
                return;
            }
            dev.stannismod.stellurgy.libvulpes.api.IUniversalEnergy energy =
                    (dev.stannismod.stellurgy.libvulpes.api.IUniversalEnergy) tile;
            energy.setEnergyStored(Integer.parseInt(args[5]));
            ProbeShared.send(sender, "{\"ok\":true,\"energy\":" + energy.getUniversalEnergyStored() + "}");
            return;
        }
        if (args.length >= 6 && "tick-until".equalsIgnoreCase(args[0])) {
            handleMachineTickUntil(server, sender, args);
            return;
        }
        if (args.length >= 4 && "info".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], sender.getEntityWorld().provider.getDimension());
            int x = ProbeShared.parseIntOr(args[1], 0); // legacy fallback if dim omitted
            // Accept either: machine info <x> <y> <z>  (current dim)
            //              : machine info <dim> <x> <y> <z>
            int posX, posY, posZ;
            World world;
            if (args.length == 4) {
                world = sender.getEntityWorld();
                posX = ProbeShared.parseIntOr(args[1], 0);
                posY = ProbeShared.parseIntOr(args[2], 0);
                posZ = ProbeShared.parseIntOr(args[3], 0);
            } else {
                world = server.getWorld(dim);
                posX = ProbeShared.parseIntOr(args[2], 0);
                posY = ProbeShared.parseIntOr(args[3], 0);
                posZ = ProbeShared.parseIntOr(args[4], 0);
            }
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }

            BlockPos pos = new BlockPos(posX, posY, posZ);
            TileEntity tile = world.getTileEntity(pos);
            if (tile == null) {
                ProbeShared.send(sender, "{\"error\":\"no tile entity\",\"pos\":[" + posX + "," + posY + "," + posZ + "]}");
                return;
            }

            Map<String, Object> info = new LinkedHashMap<>();
            info.put("dim", world.provider.getDimension());
            info.put("posX", posX);
            info.put("posY", posY);
            info.put("posZ", posZ);
            info.put("tileClass", tile.getClass().getName());

            // libVulpes TileMultiBlock public API: isComplete()
            try {
                java.lang.reflect.Method m = tile.getClass().getMethod("isComplete");
                info.put("isComplete", m.invoke(tile));
            } catch (NoSuchMethodException ignored) {
                info.put("isComplete", "n/a");
            } catch (ReflectiveOperationException e) {
                info.put("isCompleteError", e.getMessage());
            }
            // TileMultiPowerConsumer adds isRunning + getMachineEnabled.
            for (String name : new String[]{"isRunning", "getMachineEnabled"}) {
                try {
                    java.lang.reflect.Method m = tile.getClass().getMethod(name);
                    info.put(name, m.invoke(tile));
                } catch (NoSuchMethodException ignored) {
                    // skip — tile is not a power consumer
                } catch (ReflectiveOperationException e) {
                    info.put(name + "Error", e.getMessage());
                }
            }
            // Progress (slot 0) — most multiblock recipes report current/total here.
            try {
                java.lang.reflect.Method get = tile.getClass().getMethod("getProgress", int.class);
                java.lang.reflect.Method total = tile.getClass().getMethod("getTotalProgress", int.class);
                info.put("progress", get.invoke(tile, 0));
                info.put("totalProgress", total.invoke(tile, 0));
            } catch (NoSuchMethodException ignored) {
                // skip — tile has no progress bar
            } catch (ReflectiveOperationException e) {
                info.put("progressError", e.getMessage());
            }

            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        if (args.length >= 5 && "controller-state".equalsIgnoreCase(args[0])) {
            // controller-state <dim> <x> <y> <z> — reflective dump of libVulpes
            // multiblock controller internals: aggregated battery energy and
            // fluidInPorts count. Used by powered-cycle tests to
            // verify that integrateTile() actually wired up the structure's
            // P/L hatches (separate from whether `stellurgytest energy inject` /
            // `stellurgytest fluid inject` lands on the individual hatch tiles).
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0), y = ProbeShared.parseIntOr(args[3], 0), z = ProbeShared.parseIntOr(args[4], 0);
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
            // Walk class hierarchy for the libVulpes TileMultiBlock fields.
            try {
                java.lang.reflect.Field bat = ProbeShared.findFieldOrNull(tile.getClass(), "batteries");
                if (bat != null) {
                    bat.setAccessible(true);
                    Object multiBattery = bat.get(tile);
                    info.put("batteriesPresent", multiBattery != null);
                    if (multiBattery != null) {
                        java.lang.reflect.Method getStored = multiBattery.getClass()
                                .getMethod("getUniversalEnergyStored");
                        info.put("batteriesStored", getStored.invoke(multiBattery));
                        java.lang.reflect.Method getMax = multiBattery.getClass()
                                .getMethod("getMaxEnergyStored");
                        info.put("batteriesMax", getMax.invoke(multiBattery));
                        // Read internal LinkedList size to detect "empty aggregator"
                        // (i.e. integrateTile never added the P plugs).
                        java.lang.reflect.Field listField = ProbeShared.findFieldOrNull(multiBattery.getClass(), "batteries");
                        if (listField != null) {
                            listField.setAccessible(true);
                            Object list = listField.get(multiBattery);
                            if (list instanceof java.util.Collection<?>) {
                                info.put("batteriesCount", ((java.util.Collection<?>) list).size());
                            }
                        }
                    }
                }
                java.lang.reflect.Field fluidIn = ProbeShared.findFieldOrNull(tile.getClass(), "fluidInPorts");
                if (fluidIn != null) {
                    fluidIn.setAccessible(true);
                    Object portsList = fluidIn.get(tile);
                    if (portsList instanceof java.util.Collection<?>) {
                        info.put("fluidInPortsCount", ((java.util.Collection<?>) portsList).size());
                    }
                }
                java.lang.reflect.Field currentTime = ProbeShared.findFieldOrNull(tile.getClass(), "currentTime");
                if (currentTime != null) {
                    currentTime.setAccessible(true);
                    info.put("currentTime", currentTime.get(tile));
                }
                java.lang.reflect.Field oof = ProbeShared.findFieldOrNull(tile.getClass(), "outOfFluid");
                if (oof != null) {
                    oof.setAccessible(true);
                    info.put("outOfFluid", oof.get(tile));
                }
            } catch (ReflectiveOperationException e) {
                info.put("reflectionError",
                        e.getClass().getSimpleName() + ": " + e.getMessage());
            }
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        if (args.length >= 5 && "clear-batteries".equalsIgnoreCase(args[0])) {
            // clear-batteries <dim> <x> <y> <z> — empties the libVulpes
            // MultiBattery aggregator on the controller via reflection.
            // Used by counter-tests to disable the "infinite power"
            // that creative input plugs (default mapping for 'P') provide.
            // Plugs stay placed; only the controller-side aggregator is
            // cleared, so hasEnergy() returns false on subsequent ticks.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0), y = ProbeShared.parseIntOr(args[3], 0), z = ProbeShared.parseIntOr(args[4], 0);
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
            try {
                java.lang.reflect.Field bat = ProbeShared.findFieldOrNull(tile.getClass(), "batteries");
                if (bat == null) {
                    ProbeShared.send(sender, "{\"error\":\"tile has no batteries field\"}");
                    return;
                }
                bat.setAccessible(true);
                Object multiBattery = bat.get(tile);
                if (multiBattery == null) {
                    ProbeShared.send(sender, "{\"error\":\"batteries field is null\"}");
                    return;
                }
                java.lang.reflect.Method clear = multiBattery.getClass().getMethod("clear");
                clear.invoke(multiBattery);
                ProbeShared.send(sender, "{\"ok\":true,\"cleared\":true}");
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"reflection failed\",\"msg\":\""
                        + ProbeShared.escapeJson(e.getMessage()) + "\"}");
            }
            return;
        }
        if (args.length >= 6 && "set-enabled".equalsIgnoreCase(args[0])) {
            // set-enabled <dim> <x> <y> <z> <true|false>
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0), y = ProbeShared.parseIntOr(args[3], 0), z = ProbeShared.parseIntOr(args[4], 0);
            boolean value = Boolean.parseBoolean(args[5]);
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
            try {
                java.lang.reflect.Method m = tile.getClass().getMethod("setMachineEnabled", boolean.class);
                m.invoke(tile, value);
                java.lang.reflect.Method ge = tile.getClass().getMethod("getMachineEnabled");
                boolean readBack = (Boolean) ge.invoke(tile);
                ProbeShared.send(sender, "{\"ok\":true,\"enabled\":" + readBack + "}");
            } catch (NoSuchMethodException e) {
                ProbeShared.send(sender, "{\"error\":\"tile lacks setMachineEnabled\"}");
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"reflection failed\",\"msg\":\""
                        + ProbeShared.escapeJson(e.getMessage()) + "\"}");
            }
            return;
        }
        if (args.length >= 5 && "try-complete".equalsIgnoreCase(args[0])) {
            // try-complete <dim> <x> <y> <z> — invoke libVulpes' attemptCompleteStructure
            // on the controller tile to trigger validation without needing a player +
            // hammer interaction.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0), y = ProbeShared.parseIntOr(args[3], 0), z = ProbeShared.parseIntOr(args[4], 0);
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
            try {
                java.lang.reflect.Method m = tile.getClass().getMethod(
                        "attemptCompleteStructure", net.minecraft.block.state.IBlockState.class);
                Object result = m.invoke(tile, world.getBlockState(pos));
                boolean attempted = result instanceof Boolean && (Boolean) result;
                // Re-read isComplete after the attempt.
                java.lang.reflect.Method ic = tile.getClass().getMethod("isComplete");
                boolean isComplete = (Boolean) ic.invoke(tile);
                ProbeShared.send(sender, "{\"ok\":true,\"attempted\":" + attempted
                        + ",\"isComplete\":" + isComplete
                        + ",\"tileClass\":\"" + tile.getClass().getName() + "\"}");
            } catch (NoSuchMethodException e) {
                ProbeShared.send(sender, "{\"error\":\"tile lacks attemptCompleteStructure/isComplete — not a libVulpes multiblock\",\"tileClass\":\""
                        + tile.getClass().getName() + "\"}");
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"reflection failed\",\"msg\":\""
                        + ProbeShared.escapeJson(e.getMessage()) + "\"}");
            }
            return;
        }
        if (args.length >= 5 && "deconstruct".equalsIgnoreCase(args[0])) {
            // deconstruct <dim> <x> <y> <z> — invoke libVulpes'
            // deconstructMultiBlock on the controller tile: the same method the
            // production block-break teardown invokes (in-world that path is
            // completion-gated — BlockMultiblockMachine.breakBlock fires it only
            // when isComplete(); the probe drives the method directly). Reports
            // honestly: a throw comes back as ok:false + the throwable and its
            // top frame, so a production teardown crash is observable, never
            // muffled.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0), y = ProbeShared.parseIntOr(args[3], 0), z = ProbeShared.parseIntOr(args[4], 0);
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
            try {
                java.lang.reflect.Method m = tile.getClass().getMethod("deconstructMultiBlock",
                        net.minecraft.world.World.class, BlockPos.class, boolean.class,
                        net.minecraft.block.state.IBlockState.class);
                m.invoke(tile, world, pos, true, world.getBlockState(pos));
                ProbeShared.send(sender, "{\"ok\":true,\"threw\":false,\"tileClass\":\""
                        + tile.getClass().getName() + "\"}");
            } catch (NoSuchMethodException e) {
                ProbeShared.send(sender, "{\"error\":\"tile lacks deconstructMultiBlock — not a libVulpes multiblock\",\"tileClass\":\""
                        + tile.getClass().getName() + "\"}");
            } catch (java.lang.reflect.InvocationTargetException e) {
                Throwable cause = e.getCause() == null ? e : e.getCause();
                StackTraceElement top = cause.getStackTrace().length > 0
                        ? cause.getStackTrace()[0] : null;
                ProbeShared.send(sender, "{\"ok\":false,\"threw\":true"
                        + ",\"throwable\":\"" + ProbeShared.escapeJson(cause.getClass().getName()
                        + ": " + cause.getMessage()) + "\""
                        + ",\"frame\":\"" + ProbeShared.escapeJson(top == null ? "" : top.toString()) + "\"}");
            } catch (IllegalAccessException e) {
                ProbeShared.send(sender, "{\"error\":\"reflection failed\",\"msg\":\""
                        + ProbeShared.escapeJson(e.getMessage()) + "\"}");
            }
            return;
        }
        if (args.length >= 5 && "recipe-readout".equalsIgnoreCase(args[0])) {
            // recipe-readout <dim> <x> <y> <z> — one snapshot of recipeReadoutTag() on the server thread,
            // every emitted field read off that one compound so a batch boundary cannot split the reply.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0), y = ProbeShared.parseIntOr(args[3], 0), z = ProbeShared.parseIntOr(args[4], 0);
            WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (!(tile instanceof dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiblockMachine)) {
                ProbeShared.send(sender, "{\"error\":\"tile is not a TileMultiblockMachine\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            net.minecraft.nbt.NBTTagCompound tag =
                    ((dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiblockMachine) tile).recipeReadoutTag();
            StringBuilder out = new StringBuilder("{\"ok\":true,\"tileClass\":\"")
                    .append(ProbeShared.escapeJson(tile.getClass().getSimpleName()))
                    .append("\",\"active\":").append(tag.getBoolean("active"));
            appendReadoutItem(out, "itemInput", tag);
            appendReadoutItem(out, "itemOutput", tag);
            net.minecraft.nbt.NBTTagList fluids = tag.getTagList("fluidInputs", 10);
            out.append(",\"fluidInputCount\":").append(fluids.tagCount()).append(",\"fluidInputs\":[");
            int emitted = 0;
            for (int i = 0; i < fluids.tagCount(); i++) {
                net.minecraftforge.fluids.FluidStack fs = net.minecraftforge.fluids.FluidStack.loadFluidStackFromNBT(fluids.getCompoundTagAt(i));
                if (fs == null || fs.getFluid() == null) continue;
                if (emitted++ > 0) out.append(',');
                out.append("{\"fluid\":\"").append(ProbeShared.escapeJson(fs.getFluid().getName()))
                        .append("\",\"amount\":").append(fs.amount).append('}');
            }
            out.append("],\"timeTicks\":").append(tag.getInteger("timeTicks"))
                    .append(",\"tankAmount\":").append(tag.getInteger("tankAmount"))
                    .append(",\"tankCapacity\":").append(tag.getInteger("tankCapacity")).append('}');
            ProbeShared.send(sender, out.toString());
            return;
        }
        if (args.length >= 5 && "batch-nbt-codec".equalsIgnoreCase(args[0])) {
            // batch-nbt-codec <dim> <x> <y> <z> — READ: the live tile only writes NBT and network bytes;
            // every readFromNBT / useNetworkData runs on fresh detached peers, so the world's tile keeps its batch.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0), y = ProbeShared.parseIntOr(args[3], 0), z = ProbeShared.parseIntOr(args[4], 0);
            WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (!(tile instanceof dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiblockMachine)) {
                ProbeShared.send(sender, "{\"error\":\"tile is not a TileMultiblockMachine\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiblockMachine machine =
                    (dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiblockMachine) tile;
            try {
                net.minecraft.nbt.NBTTagCompound liveNbt = machine.writeToNBT(new net.minecraft.nbt.NBTTagCompound());
                net.minecraft.nbt.NBTTagCompound liveReadout = machine.recipeReadoutTag();

                dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiblockMachine peer =
                        (dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiblockMachine) machine.getClass().newInstance();
                peer.readFromNBT(liveNbt);
                net.minecraft.nbt.NBTTagCompound peerReadout = peer.recipeReadoutTag();
                net.minecraft.nbt.NBTTagCompound peerNbt = peer.writeToNBT(new net.minecraft.nbt.NBTTagCompound());

                // Reuse a peer that already holds a batch, then load a tag with no batch-list keys at all.
                net.minecraft.nbt.NBTTagCompound beforeClearNbt = peer.writeToNBT(new net.minecraft.nbt.NBTTagCompound());
                dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiblockMachine idlePeer =
                        (dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiblockMachine) machine.getClass().newInstance();
                net.minecraft.nbt.NBTTagCompound idleNbt = idlePeer.writeToNBT(new net.minecraft.nbt.NBTTagCompound());
                peer.readFromNBT(idleNbt);
                net.minecraft.nbt.NBTTagCompound afterClearNbt = peer.writeToNBT(new net.minecraft.nbt.NBTTagCompound());
                net.minecraft.nbt.NBTTagCompound afterClearReadout = peer.recipeReadoutTag();

                io.netty.buffer.ByteBuf wire = io.netty.buffer.Unpooled.buffer();
                machine.writeDataToNetwork(wire, dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiblockMachine.NET_RECIPE_READOUT);
                net.minecraft.nbt.NBTTagCompound wireNbt = new net.minecraft.nbt.NBTTagCompound();
                machine.readDataFromNetwork(wire, dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiblockMachine.NET_RECIPE_READOUT, wireNbt);

                byte powerErrorId = (byte) dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiblockMachine.NetworkPackets.POWERERROR.ordinal();
                net.minecraft.nbt.NBTTagCompound powerSet = new net.minecraft.nbt.NBTTagCompound();
                powerSet.setBoolean("hadPowerLastTick", true);
                idlePeer.useNetworkData(null, net.minecraftforge.fml.relauncher.Side.SERVER, powerErrorId, powerSet);
                io.netty.buffer.ByteBuf powerWire = io.netty.buffer.Unpooled.buffer();
                idlePeer.writeDataToNetwork(powerWire, powerErrorId);
                net.minecraft.nbt.NBTTagCompound powerDecoded = new net.minecraft.nbt.NBTTagCompound();
                idlePeer.readDataFromNetwork(powerWire, powerErrorId, powerDecoded);

                StringBuilder out = new StringBuilder("{\"ok\":true")
                        .append(",\"roundtripInputItemsKeyBefore\":").append(liveNbt.hasKey("inputItems"))
                        .append(",\"roundtripInputItemsKeyAfter\":").append(peerNbt.hasKey("inputItems"))
                        .append(",\"roundtripOutputItemsKeyBefore\":").append(liveNbt.hasKey("outputItems"))
                        .append(",\"roundtripOutputItemsKeyAfter\":").append(peerNbt.hasKey("outputItems"))
                        .append(",\"roundtripInputFluidsKeyBefore\":").append(liveNbt.hasKey("inputFluids"))
                        .append(",\"roundtripInputFluidsKeyAfter\":").append(peerNbt.hasKey("inputFluids"))
                        .append(",\"roundtripOutputFluidsKeyBefore\":").append(liveNbt.hasKey("outputFluids"))
                        .append(",\"roundtripOutputFluidsKeyAfter\":").append(peerNbt.hasKey("outputFluids"))
                        .append(",\"roundtripItemInputSame\":").append(readoutItemSame(liveReadout, peerReadout, "itemInput"))
                        .append(",\"roundtripItemOutputSame\":").append(readoutItemSame(liveReadout, peerReadout, "itemOutput"))
                        .append(",\"roundtripFluidInputsSame\":").append(liveReadout.getTagList("fluidInputs", 10).equals(peerReadout.getTagList("fluidInputs", 10)))
                        .append(",\"roundtripActiveSame\":").append(liveReadout.getBoolean("active") == peerReadout.getBoolean("active"))
                        .append(",\"roundtripTimeTicksSame\":").append(liveReadout.getInteger("timeTicks") == peerReadout.getInteger("timeTicks"))
                        .append(",\"roundtripFluidCountAfter\":").append(peerReadout.getTagList("fluidInputs", 10).tagCount())
                        .append(",\"beforeClearHadInputs\":").append(beforeClearNbt.hasKey("inputItems"))
                        .append(",\"beforeClearHadInputFluids\":").append(beforeClearNbt.hasKey("inputFluids"))
                        .append(",\"idleTagHasBatchKeys\":").append(idleNbt.hasKey("inputItems") || idleNbt.hasKey("outputItems") || idleNbt.hasKey("inputFluids") || idleNbt.hasKey("outputFluids"))
                        .append(",\"inputsNullAfterClear\":").append(peer.getInputs() == null)
                        .append(",\"outputsNullAfterClear\":").append(peer.getOutputs() == null)
                        .append(",\"inputFluidsNullAfterClear\":").append(!afterClearNbt.hasKey("inputFluids"))
                        .append(",\"outputFluidsNullAfterClear\":").append(!afterClearNbt.hasKey("outputFluids"))
                        .append(",\"fluidInputsCountAfterClear\":").append(afterClearReadout.getTagList("fluidInputs", 10).tagCount())
                        .append(",\"itemInputNonEmptyAfterClear\":").append(readoutHasNonEmptyItem(afterClearReadout, "itemInput"))
                        .append(",\"itemOutputNonEmptyAfterClear\":").append(readoutHasNonEmptyItem(afterClearReadout, "itemOutput"))
                        .append(",\"wireHasReadoutCompound\":").append(wireNbt.hasKey("readout", 10))
                        .append(",\"wireReadoutEqualsLive\":").append(wireNbt.getCompoundTag("readout").equals(liveReadout))
                        .append(",\"wireReadoutFluidCount\":").append(wireNbt.getCompoundTag("readout").getTagList("fluidInputs", 10).tagCount())
                        .append(",\"basePowerErrorFlagKept\":").append(powerDecoded.getBoolean("hadPowerLastTick"))
                        .append(",\"basePowerErrorHasNoReadout\":").append(!powerDecoded.hasKey("readout"))
                        .append(",\"basePowerErrorBytesRead\":").append(powerWire.readerIndex())
                        .append('}');
                ProbeShared.send(sender, out.toString());
            } catch (ReflectiveOperationException failure) {
                ProbeShared.send(sender, "{\"error\":\"peer construction failed\",\"detail\":\""
                        + ProbeShared.escapeJson(failure.toString()) + "\"}");
            }
            return;
        }
        if (args.length >= 2 && "recipe-info".equalsIgnoreCase(args[0])) {
            // recipe-info <machineShortClassName> [recipeIndex]
            String shortName = args[1];
            int recipeIndex = args.length >= 3 ? ProbeShared.parseIntOr(args[2], 0) : 0;
            try {
                Class<?> recipesMachineClass = Class.forName("dev.stannismod.stellurgy.libvulpes.recipe.RecipesMachine");
                Object instance = recipesMachineClass.getMethod("getInstance").invoke(null);
                java.lang.reflect.Method getRecipes = recipesMachineClass.getMethod("getRecipes", Class.class);
                Class<?> machineClass = Class.forName(
                        "dev.stannismod.stellurgy.tile.multiblock.machine." + shortName);
                java.util.List<?> recipes = (java.util.List<?>) getRecipes.invoke(instance, machineClass);
                if (recipes == null || recipes.isEmpty()) {
                    ProbeShared.send(sender, "{\"error\":\"no recipes registered\",\"machine\":\""
                            + ProbeShared.escapeJson(shortName) + "\"}");
                    return;
                }
                if (recipeIndex < 0 || recipeIndex >= recipes.size()) {
                    ProbeShared.send(sender, "{\"error\":\"recipeIndex out of range\",\"index\":" + recipeIndex
                            + ",\"size\":" + recipes.size() + "}");
                    return;
                }
                Object recipe = recipes.get(recipeIndex);
                Class<?> recipeClass = recipe.getClass();

                java.util.List<?> ingredients = (java.util.List<?>) recipeClass.getMethod("getIngredients").invoke(recipe);
                java.util.List<?> outputs = (java.util.List<?>) recipeClass.getMethod("getOutput").invoke(recipe);
                int time = (Integer) recipeClass.getMethod("getTime").invoke(recipe);
                int power = (Integer) recipeClass.getMethod("getPower").invoke(recipe);
                java.util.List<?> fluidIngredients;
                java.util.List<?> fluidOutputs;
                try {
                    fluidIngredients = (java.util.List<?>) recipeClass.getMethod("getFluidIngredients").invoke(recipe);
                } catch (NoSuchMethodException ne) {
                    fluidIngredients = java.util.Collections.emptyList();
                }
                try {
                    fluidOutputs = (java.util.List<?>) recipeClass.getMethod("getFluidOutputs").invoke(recipe);
                } catch (NoSuchMethodException ne) {
                    fluidOutputs = java.util.Collections.emptyList();
                }

                StringBuilder builder = new StringBuilder("{\"machine\":\"")
                        .append(ProbeShared.escapeJson(shortName))
                        .append("\",\"recipeIndex\":").append(recipeIndex)
                        .append(",\"totalRecipes\":").append(recipes.size())
                        .append(",\"time\":").append(time)
                        .append(",\"power\":").append(power);

                // Each ingredient is a List<ItemStack> (oredict alternatives) — emit the first.
                builder.append(",\"ingredients\":[");
                for (int i = 0; i < ingredients.size(); i++) {
                    Object slot = ingredients.get(i);
                    if (!(slot instanceof java.util.List)) continue;
                    java.util.List<?> alts = (java.util.List<?>) slot;
                    if (alts.isEmpty()) continue;
                    Object first = alts.get(0);
                    if (!(first instanceof net.minecraft.item.ItemStack)) continue;
                    net.minecraft.item.ItemStack stack = (net.minecraft.item.ItemStack) first;
                    if (i > 0) builder.append(',');
                    ProbeShared.appendItemStackJson(builder, stack, i);
                }
                builder.append("],\"outputs\":[");
                for (int i = 0; i < outputs.size(); i++) {
                    Object out = outputs.get(i);
                    if (!(out instanceof net.minecraft.item.ItemStack)) continue;
                    net.minecraft.item.ItemStack stack = (net.minecraft.item.ItemStack) out;
                    if (i > 0) builder.append(',');
                    ProbeShared.appendItemStackJson(builder, stack, i);
                }
                // Whether the machine's evidence gate prices this recipe, asked of the gate's own
                // public fact so no second family list is ever kept in step with it; a machine
                // with no gate is never priced.
                boolean gated = false;
                if (machineClass == dev.stannismod.stellurgy.tile.multiblock.machine.TilePrecisionAssembler.class) {
                    for (Object out : outputs) {
                        if (out instanceof net.minecraft.item.ItemStack
                                && dev.stannismod.stellurgy.tile.multiblock.machine.TilePrecisionAssembler
                                .isHyperdriveConstructionOutput((net.minecraft.item.ItemStack) out)) {
                            gated = true;
                            break;
                        }
                    }
                }
                builder.append("],\"gated\":").append(gated).append(",\"fluidIngredients\":[");
                {
                    int emitted = 0;
                    for (Object fObj : fluidIngredients) {
                        if (!(fObj instanceof net.minecraftforge.fluids.FluidStack)) continue;
                        net.minecraftforge.fluids.FluidStack fs = (net.minecraftforge.fluids.FluidStack) fObj;
                        if (emitted > 0) builder.append(',');
                        builder.append("{\"fluid\":\"")
                                .append(ProbeShared.escapeJson(fs.getFluid().getName()))
                                .append("\",\"amount\":").append(fs.amount).append('}');
                        emitted++;
                    }
                }
                builder.append("],\"fluidOutputs\":[");
                {
                    int emitted = 0;
                    for (Object fObj : fluidOutputs) {
                        if (!(fObj instanceof net.minecraftforge.fluids.FluidStack)) continue;
                        net.minecraftforge.fluids.FluidStack fs = (net.minecraftforge.fluids.FluidStack) fObj;
                        if (emitted > 0) builder.append(',');
                        builder.append("{\"fluid\":\"")
                                .append(ProbeShared.escapeJson(fs.getFluid().getName()))
                                .append("\",\"amount\":").append(fs.amount).append('}');
                        emitted++;
                    }
                }
                builder.append("]}");
                ProbeShared.send(sender, builder.toString());
            } catch (ClassNotFoundException missing) {
                ProbeShared.send(sender, "{\"error\":\"machine class not found\",\"name\":\""
                        + ProbeShared.escapeJson(shortName) + "\"}");
            } catch (ReflectiveOperationException re) {
                ProbeShared.send(sender, "{\"error\":\"reflection failed\",\"msg\":\""
                        + ProbeShared.escapeJson(re.getMessage()) + "\"}");
            }
            return;
        }
        // same shape as `recipe-info` above but takes an arbitrary
        // class FQN. Used by classes outside `tile.multiblock.machine.*`
        // (notably `BlockSmallPlatePress`, whose recipes are registered
        // against its block class).
        if (args.length >= 2 && "recipe-info-block".equalsIgnoreCase(args[0])) {
            String fqn = args[1];
            int recipeIndex = args.length >= 3 ? ProbeShared.parseIntOr(args[2], 0) : 0;
            try {
                Class<?> recipesMachineClass = Class.forName("dev.stannismod.stellurgy.libvulpes.recipe.RecipesMachine");
                Object instance = recipesMachineClass.getMethod("getInstance").invoke(null);
                java.lang.reflect.Method getRecipes = recipesMachineClass.getMethod("getRecipes", Class.class);
                Class<?> machineClass = Class.forName(fqn);
                java.util.List<?> recipes = (java.util.List<?>) getRecipes.invoke(instance, machineClass);
                if (recipes == null || recipes.isEmpty()) {
                    ProbeShared.send(sender, "{\"error\":\"no recipes registered\",\"class\":\""
                            + ProbeShared.escapeJson(fqn) + "\"}");
                    return;
                }
                if (recipeIndex < 0 || recipeIndex >= recipes.size()) {
                    ProbeShared.send(sender, "{\"error\":\"recipeIndex out of range\",\"index\":" + recipeIndex
                            + ",\"size\":" + recipes.size() + "}");
                    return;
                }
                Object recipe = recipes.get(recipeIndex);
                Class<?> recipeClass = recipe.getClass();
                java.util.List<?> ingredients = (java.util.List<?>) recipeClass.getMethod("getIngredients").invoke(recipe);
                java.util.List<?> outputs = (java.util.List<?>) recipeClass.getMethod("getOutput").invoke(recipe);
                int time = (Integer) recipeClass.getMethod("getTime").invoke(recipe);
                int power = (Integer) recipeClass.getMethod("getPower").invoke(recipe);

                StringBuilder builder = new StringBuilder("{\"class\":\"")
                        .append(ProbeShared.escapeJson(fqn))
                        .append("\",\"recipeIndex\":").append(recipeIndex)
                        .append(",\"totalRecipes\":").append(recipes.size())
                        .append(",\"time\":").append(time)
                        .append(",\"power\":").append(power)
                        .append(",\"ingredients\":[");
                for (int i = 0; i < ingredients.size(); i++) {
                    Object slot = ingredients.get(i);
                    if (!(slot instanceof java.util.List)) continue;
                    java.util.List<?> alts = (java.util.List<?>) slot;
                    if (alts.isEmpty()) continue;
                    Object first = alts.get(0);
                    if (!(first instanceof net.minecraft.item.ItemStack)) continue;
                    net.minecraft.item.ItemStack stack = (net.minecraft.item.ItemStack) first;
                    if (i > 0) builder.append(',');
                    ProbeShared.appendItemStackJson(builder, stack, i);
                }
                builder.append("],\"outputs\":[");
                for (int i = 0; i < outputs.size(); i++) {
                    Object out = outputs.get(i);
                    if (!(out instanceof net.minecraft.item.ItemStack)) continue;
                    net.minecraft.item.ItemStack stack = (net.minecraft.item.ItemStack) out;
                    if (i > 0) builder.append(',');
                    ProbeShared.appendItemStackJson(builder, stack, i);
                }
                builder.append("]}");
                ProbeShared.send(sender, builder.toString());
            } catch (ClassNotFoundException missing) {
                ProbeShared.send(sender, "{\"error\":\"class not found\",\"fqn\":\""
                        + ProbeShared.escapeJson(fqn) + "\"}");
            } catch (ReflectiveOperationException re) {
                ProbeShared.send(sender, "{\"error\":\"reflection failed\",\"msg\":\""
                        + ProbeShared.escapeJson(re.getMessage()) + "\"}");
            }
            return;
        }
        if (args.length >= 1 && "recipes-summary".equalsIgnoreCase(args[0])) {
            // Report recipe counts for every canonical Stellurgy multiblock recipe machine
            // Uses libVulpes' RecipesMachine singleton.
            String[] machines = {
                    "dev.stannismod.stellurgy.tile.multiblock.machine.TileCuttingMachine",
                    "dev.stannismod.stellurgy.tile.multiblock.machine.TilePrecisionAssembler",
                    "dev.stannismod.stellurgy.tile.multiblock.machine.TileChemicalReactor",
                    "dev.stannismod.stellurgy.tile.multiblock.machine.TileCrystallizer",
                    "dev.stannismod.stellurgy.tile.multiblock.machine.TileElectrolyser",
                    "dev.stannismod.stellurgy.tile.multiblock.machine.TileElectricArcFurnace",
                    "dev.stannismod.stellurgy.tile.multiblock.machine.TileLathe",
                    "dev.stannismod.stellurgy.tile.multiblock.machine.TileRollingMachine",
                    "dev.stannismod.stellurgy.tile.multiblock.machine.TileCentrifuge",
                    "dev.stannismod.stellurgy.tile.multiblock.machine.TilePrecisionLaserEtcher",
            };
            Map<String, Object> recipes = new LinkedHashMap<>();
            try {
                Class<?> recipesMachineClass = Class.forName("dev.stannismod.stellurgy.libvulpes.recipe.RecipesMachine");
                Object instance = recipesMachineClass.getMethod("getInstance").invoke(null);
                java.lang.reflect.Method getRecipes = recipesMachineClass.getMethod("getRecipes", Class.class);
                for (String fqn : machines) {
                    String shortName = fqn.substring(fqn.lastIndexOf('.') + 1);
                    try {
                        Class<?> machineClass = Class.forName(fqn);
                        Object listObj = getRecipes.invoke(instance, machineClass);
                        java.util.List<?> list = (java.util.List<?>) listObj;
                        recipes.put(shortName, list == null ? 0 : list.size());
                    } catch (ClassNotFoundException missing) {
                        recipes.put(shortName, "class-missing");
                    } catch (ReflectiveOperationException re) {
                        recipes.put(shortName, "error:" + re.getClass().getSimpleName());
                    }
                }
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"RecipesMachine reflection failed\",\"msg\":\""
                        + ProbeShared.escapeJson(e.getMessage()) + "\"}");
                return;
            }
            ProbeShared.send(sender, ProbeShared.jsonMap(recipes));
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown machine subcommand — try info [dim] <x> <y> <z> | try-complete <dim> <x> <y> <z> | deconstruct <dim> <x> <y> <z> | recipes-summary\"}");
    }


    /**
     * {@code /stellurgytest machine tick-until <dim> <x> <y> <z> <condition> <timeoutTicks>}
     *
     * <p>Polls the tile at the given position once per server tick (via
     * {@link MinecraftServer#getCurrentTime()}-based wait) until either
     * {@code condition} matches or {@code timeoutTicks} elapses. Conditions:</p>
     * <ul>
     *   <li>{@code complete} — {@code isComplete()} returns true</li>
     *   <li>{@code running} — {@code isRunning()} returns true</li>
     *   <li>{@code idle} — {@code isRunning()} returns false (machine done)</li>
     *   <li>{@code building} / {@code not-building} — {@code isBuilding()} state
     *       (TileRocketAssemblingMachine uses this instead of isRunning)</li>
     *   <li>{@code progress=N} — {@code getProgress(0)} reaches at least N</li>
     * </ul>
     *
     * <p>Returns {@code {"matched":true, "ticks":N}} on success or
     * {@code {"matched":false, "ticks":timeout, "lastSeen":...}} on timeout.</p>
     *
     * <p>NOTE: this probe blocks the server's main thread for up to
     * {@code timeoutTicks * 50ms} via Thread.sleep — fine for short waits but
     * keep the timeout below ~1200 ticks (1 minute) to avoid harness deadline
     * issues.</p>
     */
    private List<String> chemicalRecipeItems(List<net.minecraft.item.ItemStack> stacks) {
        List<String> items = new ArrayList<>();
        for (net.minecraft.item.ItemStack stack : stacks) items.add(stack.writeToNBT(new net.minecraft.nbt.NBTTagCompound()).toString());
        java.util.Collections.sort(items);
        return items;
    }


    private List<String> chemicalRecipeFluids(List<net.minecraftforge.fluids.FluidStack> stacks) {
        List<String> fluids = new ArrayList<>();
        for (net.minecraftforge.fluids.FluidStack stack : stacks) fluids.add(stack.writeToNBT(new net.minecraft.nbt.NBTTagCompound()).toString());
        java.util.Collections.sort(fluids);
        return fluids;
    }


    private void handleMachineTickUntil(MinecraftServer server, ICommandSender sender, String[] args) {
        // tick-until <dim> <x> <y> <z> <condition> <timeoutTicks>
        int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
        int x = ProbeShared.parseIntOr(args[2], 0), y = ProbeShared.parseIntOr(args[3], 0), z = ProbeShared.parseIntOr(args[4], 0);
        String condition = args[5].toLowerCase();
        int timeoutTicks = args.length >= 7 ? ProbeShared.parseIntOr(args[6], 100) : 100;
        if (timeoutTicks > 1200) {
            ProbeShared.send(sender, "{\"error\":\"timeoutTicks > 1200 — refuse to block server thread that long\"}");
            return;
        }

        net.minecraft.world.WorldServer world = server.getWorld(dim);
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
            return;
        }
        BlockPos pos = new BlockPos(x, y, z);

        int progressTarget = -1;
        if (condition.startsWith("progress=")) {
            progressTarget = ProbeShared.parseIntOr(condition.substring("progress=".length()), -1);
            condition = "progress";
        }

        Object lastSeen = "n/a";
        for (int tick = 0; tick < timeoutTicks; tick++) {
            TileEntity tile = world.getTileEntity(pos);
            if (tile == null) {
                ProbeShared.send(sender, "{\"error\":\"no tile entity\",\"pos\":[" + x + "," + y + "," + z + "],\"ticks\":" + tick + "}");
                return;
            }
            try {
                switch (condition) {
                    case "complete": {
                        Object v = tile.getClass().getMethod("isComplete").invoke(tile);
                        lastSeen = v;
                        if (Boolean.TRUE.equals(v)) {
                            ProbeShared.send(sender, "{\"matched\":true,\"ticks\":" + tick + ",\"condition\":\"complete\"}");
                            return;
                        }
                        break;
                    }
                    case "running": {
                        Object v = tile.getClass().getMethod("isRunning").invoke(tile);
                        lastSeen = v;
                        if (Boolean.TRUE.equals(v)) {
                            ProbeShared.send(sender, "{\"matched\":true,\"ticks\":" + tick + ",\"condition\":\"running\"}");
                            return;
                        }
                        break;
                    }
                    case "idle": {
                        Object v = tile.getClass().getMethod("isRunning").invoke(tile);
                        lastSeen = v;
                        if (Boolean.FALSE.equals(v)) {
                            ProbeShared.send(sender, "{\"matched\":true,\"ticks\":" + tick + ",\"condition\":\"idle\"}");
                            return;
                        }
                        break;
                    }
                    case "building": {
                        Object v = tile.getClass().getMethod("isBuilding").invoke(tile);
                        lastSeen = v;
                        if (Boolean.TRUE.equals(v)) {
                            ProbeShared.send(sender, "{\"matched\":true,\"ticks\":" + tick + ",\"condition\":\"building\"}");
                            return;
                        }
                        break;
                    }
                    case "not-building": {
                        Object v = tile.getClass().getMethod("isBuilding").invoke(tile);
                        lastSeen = v;
                        if (Boolean.FALSE.equals(v)) {
                            ProbeShared.send(sender, "{\"matched\":true,\"ticks\":" + tick + ",\"condition\":\"not-building\"}");
                            return;
                        }
                        break;
                    }
                    case "progress": {
                        Object v = tile.getClass().getMethod("getProgress", int.class).invoke(tile, 0);
                        lastSeen = v;
                        if (v instanceof Integer && (Integer) v >= progressTarget) {
                            ProbeShared.send(sender, "{\"matched\":true,\"ticks\":" + tick + ",\"progress\":" + v + "}");
                            return;
                        }
                        break;
                    }
                    default:
                        ProbeShared.send(sender, "{\"error\":\"unknown condition\",\"value\":\"" + ProbeShared.escapeJson(condition) + "\"}");
                        return;
                }
            } catch (NoSuchMethodException e) {
                ProbeShared.send(sender, "{\"error\":\"tile lacks " + e.getMessage() + "\"}");
                return;
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"reflection failed\",\"msg\":\"" + ProbeShared.escapeJson(e.getMessage()) + "\"}");
                return;
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
        ProbeShared.send(sender, "{\"matched\":false,\"ticks\":" + timeoutTicks + ",\"lastSeen\":\""
                + ProbeShared.escapeJson(String.valueOf(lastSeen)) + "\"}");
    }

    // StellurgyConfiguration set/get probe ----------------


    /**
     * Resolves a single structure-array cell to an {@code IBlockState} for
     * placement, mirroring libVulpes' {@code TileMultiBlock.getAllowableBlocks}
     * but choosing a concrete representative from each accepted set. Returns
     * {@code null} for an unresolved cell (e.g. unknown char mapping or an
     * empty OreDictionary lookup). Handles:
     * <ul>
     *   <li>{@code null} &rarr; {@code null} (caller skips).</li>
     *   <li>{@code Blocks.AIR} &rarr; AIR state (caller may pre-clear instead).</li>
     *   <li>{@code Block} instance &rarr; {@code getDefaultState}.</li>
     *   <li>{@code BlockMeta(block, meta)} &rarr; {@code block.getStateFromMeta(meta)}.</li>
     *   <li>{@code Block[]} &rarr; first element's default state.</li>
     *   <li>{@code String} &rarr; {@link #firstOreDictBlockState}.</li>
     *   <li>{@code Character 'c'} &rarr; caller-supplied {@code controllerState}.</li>
     *   <li>{@code Character} in libVulpes/Stellurgy charMapping
     *       ({@code 'I','O','P','p','L','l','D'}) &rarr; first {@code BlockMeta}
     *       from the mapping (which is the canonical Forge variant).</li>
     * </ul>
     */
    @SuppressWarnings("deprecation")
    /**
     * Lookup table: kebab-case machine key &rarr; {controller namespace,
     * controller registry path, tile-class FQN}. Used by
     * {@code /stellurgytest fixture machine <key>} dispatch. All 9 multiblock
     * industrial machines use the libVulpes character mappings
     * 'c'/'I'/'O'/'P'/'L'/'l' in their {@code structure} arrays, so the
     * shared {@link #handleFixtureGenericFromStructure} helper can
     * build the fixture for all of them — only the per-machine
     * controller block and tile-class identity differ.
     */
    static String[] lookupMultiblockMachineSpec(String key) {
        switch (key.toLowerCase()) {
            case "rolling-machine":
                return new String[]{"stellurgy", "rollingMachine",
                        "dev.stannismod.stellurgy.tile.multiblock.machine.TileRollingMachine"};
            case "lathe":
                return new String[]{"stellurgy", "lathe",
                        "dev.stannismod.stellurgy.tile.multiblock.machine.TileLathe"};
            case "precision-assembler":
                return new String[]{"stellurgy", "precisionassemblingmachine",
                        "dev.stannismod.stellurgy.tile.multiblock.machine.TilePrecisionAssembler"};
            case "electrolyser":
                return new String[]{"stellurgy", "electrolyser",
                        "dev.stannismod.stellurgy.tile.multiblock.machine.TileElectrolyser"};
            case "chemical-reactor":
                return new String[]{"stellurgy", "chemicalReactor",
                        "dev.stannismod.stellurgy.tile.multiblock.machine.TileChemicalReactor"};
            case "crystallizer":
                return new String[]{"stellurgy", "crystallizer",
                        "dev.stannismod.stellurgy.tile.multiblock.machine.TileCrystallizer"};
            case "arc-furnace":
                return new String[]{"stellurgy", "arcfurnace",
                        "dev.stannismod.stellurgy.tile.multiblock.machine.TileElectricArcFurnace"};
            case "centrifuge":
                return new String[]{"stellurgy", "centrifuge",
                        "dev.stannismod.stellurgy.tile.multiblock.machine.TileCentrifuge"};
            case "precision-laser-etcher":
                return new String[]{"stellurgy", "precisionlaseretcher",
                        "dev.stannismod.stellurgy.tile.multiblock.machine.TilePrecisionLaserEtcher"};
            default:
                return null;
        }
    }


    /**
     * per-machine hatch overlay for wildcard-structure machines.
     *
     * <p>{@link TileElectricArcFurnace} and {@link TilePrecisionAssembler}
     * declare their hatch slots via {@code '*'} wildcards instead of explicit
     * {@code 'I'}/{@code 'O'}/{@code 'P'} chars, so the generic fixture
     * helper's structure scan can't compute hatch positions.</p>
     *
     * <p>The returned {@link WildcardConfig} carries (a) the chosen hatch
     * overlays — each overlays a wildcard cell with a libVulpes hatch via
     * the {@link #resolveStructureCell} char mapping; and (b) a "filler"
     * block to place at any remaining wildcard cell that the machine's
     * {@code getAllowableWildCardBlocks()} accepts but which isn't a hatch
     * (otherwise the wildcard cell stays AIR and validation fails because
     * AIR is not in the allowable list).</p>
     *
     * <p>Returns {@code null} for machines whose structure has explicit
     * hatch chars — those go through the regular scan-based path.</p>
     */
    static WildcardConfig lookupWildcardMachineOverrides(String key) {
        switch (key.toLowerCase()) {
            case "arc-furnace":
                // Structure has three explicit 'P' chars at y=0 already, so
                // only 'I' and 'O' need overlay. Both placed on the base
                // wildcard ring at y=3 z=4 (back row opposite controller).
                // Controller 'c' is at structure[3][0][2]. Filler =
                // blockBlastBrick (the structure block listed in
                // TileElectricArcFurnace.getAllowableWildCardBlocks).
                return new WildcardConfig(
                        dev.stannismod.stellurgy.api.StellurgyBlocks.blockBlastBrick,
                        new HatchOverride('I', 3, 4, 1),
                        new HatchOverride('O', 3, 4, 3));
            case "precision-assembler":
                // Structure has NO explicit hatch chars; overlay 'I'/'O'/'P'
                // onto the three front-row wildcards on the bottom layer
                // (structure[2][0][1..3]). Controller 'c' is at
                // structure[2][0][0]. Filler = libVulpes blockStructureBlock
                // (added with WILDCARD meta in
                // TilePrecisionAssembler.getAllowableWildCardBlocks).
                //
                // A SECOND input hatch is overlaid on the side wildcard at
                // structure[2][1][3]: the precision-assembler's first recipe
                // declares more item ingredients than a single 4-slot input
                // hatch can hold, so the kit needs to spill ingredients into a
                // second hatch (the controller aggregates all input hatches).
                return new WildcardConfig(
                        dev.stannismod.stellurgy.libvulpes.api.LibVulpesBlocks.blockStructureBlock,
                        new HatchOverride('I', 2, 0, 1),
                        new HatchOverride('I', 2, 1, 3),
                        new HatchOverride('O', 2, 0, 2),
                        new HatchOverride('P', 2, 0, 3));
            default:
                return null;
        }
    }


    /**
     * Override entry — pins a libVulpes hatch char
     * ({@code 'I'}/{@code 'O'}/{@code 'P'}/...) to a specific structure-space
     * cell ({@code y}, {@code z}, {@code x}). Block placement is via
     * {@link #resolveStructureCell} on the char.
     */
    static final class HatchOverride {
        final char role;
        final int y, z, x;

        HatchOverride(char role, int y, int z, int x) {
            this.role = role;
            this.y = y;
            this.z = z;
            this.x = x;
        }
    }


    /** Appends has<Key>, key (registry id or ""), keyMeta and keyCount read off one item stack compound. */
    private static void appendReadoutItem(StringBuilder out, String prefix, net.minecraft.nbt.NBTTagCompound tag) {
        String pascal = Character.toUpperCase(prefix.charAt(0)) + prefix.substring(1);
        boolean present = tag.hasKey(prefix, 10);
        net.minecraft.item.ItemStack stack = present
                ? new net.minecraft.item.ItemStack(tag.getCompoundTag(prefix)) : net.minecraft.item.ItemStack.EMPTY;
        boolean nonEmpty = !stack.isEmpty() && stack.getItem() != null;
        out.append(",\"has").append(pascal).append("\"").append(':').append(nonEmpty)
                .append(",\"").append(prefix).append("\":\"")
                .append(nonEmpty && stack.getItem().getRegistryName() != null
                        ? ProbeShared.escapeJson(stack.getItem().getRegistryName().toString()) : "")
                .append("\",\"").append(prefix).append("Meta\":").append(nonEmpty ? stack.getMetadata() : -1)
                .append(",\"").append(prefix).append("Count\":").append(nonEmpty ? stack.getCount() : 0);
    }

    private static boolean readoutHasNonEmptyItem(net.minecraft.nbt.NBTTagCompound tag, String key) {
        if (!tag.hasKey(key, 10)) {
            return false;
        }
        net.minecraft.item.ItemStack stack = new net.minecraft.item.ItemStack(tag.getCompoundTag(key));
        return !stack.isEmpty();
    }

    private static boolean readoutItemSame(net.minecraft.nbt.NBTTagCompound a, net.minecraft.nbt.NBTTagCompound b, String key) {
        return a.hasKey(key, 10) == b.hasKey(key, 10) && a.getCompoundTag(key).equals(b.getCompoundTag(key));
    }

    /**
     * Wildcard machine configuration — hatch overrides plus the structure-
     * block to use as filler for every other {@code '*'} cell.
     */
    static final class WildcardConfig {
        final HatchOverride[] hatches;
        final net.minecraft.block.Block filler;

        WildcardConfig(net.minecraft.block.Block filler, HatchOverride... hatches) {
            this.filler = filler;
            this.hatches = hatches;
        }
    }

}