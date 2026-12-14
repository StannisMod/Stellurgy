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
 * Infra verbs of the stellurgytest probe command, split out of
 * TestProbeCommand as a packaging-only move: bodies and signatures are
 * unchanged, and the dispatcher reaches this family through its field
 * on TestProbeCommand.
 */
final class InfraVerbs {
    private final TestProbeCommand probe;

    InfraVerbs(TestProbeCommand probe) {
        this.probe = probe;
    }

    /** {@code /stellurgytest rocket assemble <dim> <x> <y> <z>} — synchronously assembles
     *  a rocket at the {@link dev.stannismod.stellurgy.tile.TileRocketAssemblingMachine}
     *  position, bypassing the tick/power scan loop. Steps:
     *  <ol>
     *    <li>{@code getRocketPadBounds(world, pos)} &rarr; BB (or null if pad/tower invalid).</li>
     *    <li>Inject the BB into the tile's protected {@code bbCache} field via reflection.</li>
     *    <li>{@code scanRocket(world, pos, bbCache)} — populates {@code stats} +
     *        sets {@code status} to {@code SUCCESS} or an error code.</li>
     *    <li>If {@code SUCCESS}: {@code assembleRocket()} &rarr; spawns the
     *        {@link EntityRocket} immediately.</li>
     *    <li>Find the spawned rocket in the BB and return its entity id.</li>
     *  </ol>
     *  This is the test-only equivalent of clicking the "Build" button after the
     *  scanner has finished — but synchronous and independent of energy supply,
     *  so it works on bare fixtures without a creative input plug.
     */
    /**
     * {@code /stellurgytest assembler pad-bounds <dim> <x> <y> <z>} — invokes
     * {@code TileRocketAssemblingMachine.getRocketPadBounds()} on the
     * controller at the given pos and returns the resulting BB's
     * dimensions. Polymorphic — fires UV's override on
     * {@code TileUnmannedVehicleAssembler}, parent's on
     * {@code TileRocketAssemblingMachine}.
     *
     * <p>{@code /stellurgytest assembler max-y} — reports
     * {@code TileRocketAssemblingMachine.MAX_SIZE_Y} and
     * {@code TileUnmannedVehicleAssembler.MAX_SIZE_Y} via reflection,
     * one shared probe call. The two private-static-final constants
     * are the contract for "how tall a rocket can each assembler scan";
     * pinning their relative magnitude (rocket > UV) catches a regression
     * that swaps or unifies the caps.</p>
     *
     * <p>Observes the {@code MAX_SIZE_Y} delta:
     * rocket assembler caps at 128, UV caps at 17.</p>
     */
    /**
     * Gap 2 — service station state observability.
     * {@code /stellurgytest infra service-state <dim> <x> <y> <z>} — reads
     * {@link dev.stannismod.stellurgy.tile.infrastructure.TileRocketServiceStation}'s
     * package-private state via reflection: linkedRocket entity id (or -1
     * if unlinked), partsToRepair count, and assemblers count. Then, without
     * reflection, the station's own repair: {@code outcome} ({@code none} for no
     * answer), {@code reserve} (items held), {@code energy}, {@code size} and
     * {@code rate} (the bay law at the station's size), {@code energyPerStage} and
     * {@code lookIntervalTicks}.
     */
    private void handleInfraServiceState(MinecraftServer server,
                                         ICommandSender sender,
                                         int dim, int x, int y, int z) {
        net.minecraft.world.WorldServer world = server.getWorld(dim);
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
            return;
        }
        TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
        if (!(tile instanceof dev.stannismod.stellurgy.tile.infrastructure
                .TileRocketServiceStation)) {
            ProbeShared.send(sender, "{\"error\":\"not a TileRocketServiceStation\",\"tile\":\""
                    + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
            return;
        }
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("tileClass", tile.getClass().getName());
        try {
            java.lang.reflect.Field linkedF = tile.getClass().getDeclaredField("linkedRocket");
            linkedF.setAccessible(true);
            Object linkedRocket = linkedF.get(tile);
            if (linkedRocket instanceof net.minecraft.entity.Entity) {
                info.put("linkedRocketId",
                        ((net.minecraft.entity.Entity) linkedRocket).getEntityId());
            } else {
                info.put("linkedRocketId", -1);
            }
            java.lang.reflect.Field partsF = tile.getClass().getDeclaredField("partsToRepair");
            partsF.setAccessible(true);
            Object partsList = partsF.get(tile);
            int partsCount = (partsList instanceof java.util.Collection<?>)
                    ? ((java.util.Collection<?>) partsList).size() : -1;
            info.put("partsToRepairCount", partsCount);
            java.lang.reflect.Field initF = tile.getClass().getDeclaredField("initialPartToRepairCount");
            initF.setAccessible(true);
            info.put("initialPartToRepairCount", initF.get(tile));
            java.lang.reflect.Field asmF = tile.getClass().getDeclaredField("assemblers");
            asmF.setAccessible(true);
            Object asmList = asmF.get(tile);
            int asmCount = (asmList instanceof java.util.Collection<?>)
                    ? ((java.util.Collection<?>) asmList).size() : -1;
            info.put("assemblersCount", asmCount);
            // count non-null partsProcessing slots so the
            // full-repair-cycle test can pin the consumePartToRepair side-
            // effect (part moves from partsToRepair to partsProcessing[i]).
            java.lang.reflect.Field procF = tile.getClass().getDeclaredField("partsProcessing");
            procF.setAccessible(true);
            Object procArr = procF.get(tile);
            int procCount = 0;
            if (procArr instanceof Object[]) {
                for (Object o : (Object[]) procArr) {
                    if (o != null) procCount++;
                }
            }
            info.put("partsProcessingCount", procCount);
        } catch (ReflectiveOperationException e) {
            info.put("reflectionError",
                    e.getClass().getSimpleName() + ": " + e.getMessage());
        }
        // The station's own repair, read through what production exposes: its answer through the
        // screen's sync interface, its reserve and battery through their capabilities, and the bay
        // law at the station's size as production computes it, so a caller sizes its waits from
        // production's numbers.
        dev.stannismod.stellurgy.tile.infrastructure.TileRocketServiceStation station =
                (dev.stannismod.stellurgy.tile.infrastructure.TileRocketServiceStation) tile;
        int answer = station.getData(0);
        info.put("outcome", answer < 0 ? "none"
                : dev.stannismod.stellurgy.damage.RepairOutcome.values()[answer].name());
        net.minecraftforge.items.IItemHandler reserve = station.getCapability(
                net.minecraftforge.items.CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, null);
        int reserved = 0;
        for (int i = 0; reserve != null && i < reserve.getSlots(); i++) {
            reserved += reserve.getStackInSlot(i).getCount();
        }
        info.put("reserve", reserved);
        net.minecraftforge.energy.IEnergyStorage battery =
                station.getCapability(net.minecraftforge.energy.CapabilityEnergy.ENERGY, null);
        info.put("energy", battery == null ? -1 : battery.getEnergyStored());
        int size = dev.stannismod.stellurgy.damage.repair.RepairBaySize.of(world, tile.getPos());
        info.put("size", size);
        info.put("rate", dev.stannismod.stellurgy.damage.repair.RepairBaySize.powerPerTick(size));
        info.put("energyPerStage", dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig()
                .repairBayEnergyPerStage);
        info.put("lookIntervalTicks",
                dev.stannismod.stellurgy.tile.infrastructure.TileRocketServiceStation.LOOK_INTERVAL_TICKS);
        ProbeShared.send(sender, ProbeShared.jsonMap(info));
    }


    private void handleServiceRepair(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length < 5) {
            ProbeShared.send(sender, "{\"error\":\"service repair verb needs dim x y z\"}");
            return;
        }
        World world = server.getWorld(Integer.parseInt(args[1]));
        TileEntity tile = world == null ? null : world.getTileEntity(new BlockPos(
                Integer.parseInt(args[2]), Integer.parseInt(args[3]), Integer.parseInt(args[4])));
        if (!(tile instanceof dev.stannismod.stellurgy.tile.infrastructure.TileRocketServiceStation)) {
            ProbeShared.send(sender, "{\"error\":\"no service station at this address\"}");
            return;
        }
        dev.stannismod.stellurgy.tile.infrastructure.TileRocketServiceStation station =
                (dev.stannismod.stellurgy.tile.infrastructure.TileRocketServiceStation) tile;
        if ("service-start-link".equals(args[0]) && args.length == 5) {
            if (probe.fakePlayer == null || probe.fakePlayer.world != world) {
                ProbeShared.send(sender, "{\"error\":\"ensure the headless player in this world before using its linker\"}");
                return;
            }
            boolean accepted = station.onLinkStart(new net.minecraft.item.ItemStack(
                    dev.stannismod.stellurgy.libvulpes.api.LibVulpesItems.itemLinker), station, probe.fakePlayer, world);
            ProbeShared.send(sender, "{\"ok\":true,\"accepted\":" + accepted + "}");
            return;
        }
        net.minecraftforge.items.IItemHandlerModifiable inventory = station.getRepairInventory();
        if ("service-repair-fill".equals(args[0]) && args.length == 9) {
            int slot = Integer.parseInt(args[5]);
            net.minecraft.item.Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(args[6]));
            int count = Integer.parseInt(args[7]);
            if (slot < 0 || slot >= inventory.getSlots() || item == null || count < 0) {
                ProbeShared.send(sender, "{\"error\":\"valid repair slot, item and nonnegative count are required\"}");
                return;
            }
            net.minecraft.item.ItemStack stack = new net.minecraft.item.ItemStack(item, count, Integer.parseInt(args[8]));
            if (count > Math.min(inventory.getSlotLimit(slot), stack.getMaxStackSize())) {
                ProbeShared.send(sender, "{\"error\":\"the material stack exceeds this slot's item capacity\"}");
                return;
            }
            inventory.setStackInSlot(slot, stack);
            station.markDirty();
            ProbeShared.send(sender, "{\"ok\":true,\"count\":" + inventory.getStackInSlot(slot).getCount() + "}");
            return;
        }
        if ("service-repair-info".equals(args[0]) && args.length == 6) {
            java.util.Map<String, Object> info = new java.util.LinkedHashMap<>();
            java.util.List<java.util.Map<String, Object>> slots = new java.util.ArrayList<>();
            for (int slot = 0; slot < inventory.getSlots(); slot++) {
                net.minecraft.item.ItemStack stack = inventory.getStackInSlot(slot);
                java.util.Map<String, Object> entry = new java.util.LinkedHashMap<>();
                entry.put("slot", slot);
                entry.put("count", stack.getCount());
                entry.put("item", stack.isEmpty() ? "" : stack.getItem().getRegistryName().toString());
                entry.put("meta", stack.getMetadata());
                slots.add(entry);
            }
            info.put("slots", slots);
            java.util.List<java.util.Map<String, Object>> parts = new java.util.ArrayList<>();
            if (!"none".equals(args[5])) {
                EntityRocket rocket = probe.rocketMission.findRocket(server, Integer.parseInt(args[5]));
                if (rocket == null || rocket.storage == null) {
                    ProbeShared.send(sender, "{\"error\":\"the named rocket has no live storage\"}");
                    return;
                }
                for (TileEntity part : rocket.storage.getTileEntityList()) {
                    if (!(part instanceof dev.stannismod.stellurgy.tile.TileBrokenPart)) continue;
                    java.util.Map<String, Object> entry = new java.util.LinkedHashMap<>();
                    entry.put("key", part.getPos().getX() + "," + part.getPos().getY() + "," + part.getPos().getZ());
                    entry.put("stage", ((dev.stannismod.stellurgy.tile.TileBrokenPart) part).getStage());
                    parts.add(entry);
                }
            }
            info.put("parts", parts);
            info.put("powered", station.getEquivalentPower());
            ProbeShared.send(sender, new com.google.gson.Gson().toJson(info));
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown service repair verb or arguments\"}");
    }


    private void handleMonitorOwnership(MinecraftServer server, ICommandSender sender, String[] args) throws ReflectiveOperationException {
        if (args.length < 5) {
            ProbeShared.send(sender, "{\"error\":\"monitor ownership needs dim x y z\"}");
            return;
        }
        World world = server.getWorld(Integer.parseInt(args[1]));
        TileEntity tile = world == null ? null : world.getTileEntity(new BlockPos(
                Integer.parseInt(args[2]), Integer.parseInt(args[3]), Integer.parseInt(args[4])));
        if (!(tile instanceof dev.stannismod.stellurgy.tile.infrastructure.TileRocketMonitoringStation)) {
            ProbeShared.send(sender, "{\"error\":\"no monitoring station at this address\"}");
            return;
        }
        dev.stannismod.stellurgy.tile.infrastructure.TileRocketMonitoringStation monitor =
                (dev.stannismod.stellurgy.tile.infrastructure.TileRocketMonitoringStation) tile;
        if ("monitor-owner-master".equals(args[0]) && args.length == 8) {
            BlockPos masterPos = new BlockPos(Integer.parseInt(args[5]), Integer.parseInt(args[6]), Integer.parseInt(args[7]));
            if (!(world.getTileEntity(masterPos) instanceof dev.stannismod.stellurgy.tile.TileRocketAssemblingMachine)) {
                ProbeShared.send(sender, "{\"error\":\"the named master is not a live rocket assembler\"}");
                return;
            }
            monitor.setMasterBlock(masterPos);
            ProbeShared.send(sender, "{\"ok\":true}");
            return;
        }
        if ("monitor-owner-unlink".equals(args[0]) && args.length == 5) {
            monitor.unlinkRocket();
            ProbeShared.send(sender, "{\"ok\":true}");
            return;
        }
        Boolean accepted = null;
        if (("monitor-owner-claim".equals(args[0]) || "monitor-owner-link".equals(args[0])) && args.length == 6) {
            EntityRocket rocket = probe.rocketMission.findRocket(server, Integer.parseInt(args[5]));
            if (rocket == null || rocket.world != world) {
                ProbeShared.send(sender, "{\"error\":\"the named rocket is not live in the monitor's world\"}");
                return;
            }
            if ("monitor-owner-claim".equals(args[0])) monitor.markRocketFromAssembler(rocket);
            else accepted = monitor.linkRocket(rocket);
        } else if (!("monitor-owner-info".equals(args[0]) && args.length == 5)) {
            ProbeShared.send(sender, "{\"error\":\"unknown monitor ownership verb or arguments\"}");
            return;
        }
        Class<?> type = dev.stannismod.stellurgy.tile.infrastructure.TileRocketMonitoringStation.class;
        java.lang.reflect.Field linkedField = type.getDeclaredField("linkedRocket");
        java.lang.reflect.Field claimField = type.getDeclaredField("expectedRocketId");
        java.lang.reflect.Field expiryField = type.getDeclaredField("expectedRocketExpiry");
        linkedField.setAccessible(true);
        claimField.setAccessible(true);
        expiryField.setAccessible(true);
        Entity linked = (Entity) linkedField.get(monitor);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("hasMaster", monitor.hasMaster());
        result.put("linkedRocketId", linked == null ? -1 : linked.getEntityId());
        result.put("claimRocketId", claimField.getInt(monitor));
        result.put("claimExpiry", expiryField.getLong(monitor));
        result.put("worldTick", world.getTotalWorldTime());
        if (accepted != null) result.put("accepted", accepted);
        ProbeShared.send(sender, ProbeShared.jsonMap(result));
    }


    private void handleElevatorLine(MinecraftServer server, ICommandSender sender, String[] args) throws ReflectiveOperationException {
        if ("elevator-orbit".equals(args[0]) && args.length == 3) {
            ISpaceObject station = SpaceObjectManager.getSpaceManager().getSpaceStation(Integer.parseInt(args[1]));
            if (!(station instanceof SpaceStationObject)) {
                ProbeShared.send(sender, "{\"error\":\"the named station does not exist\"}");
                return;
            }
            station.setOrbitalDistance(Float.parseFloat(args[2]));
            ProbeShared.send(sender, "{\"ok\":true,\"orbitalDistance\":" + station.getOrbitalDistance() + "}");
            return;
        }
        if (args.length < 5) {
            ProbeShared.send(sender, "{\"error\":\"elevator verb needs dim x y z\"}");
            return;
        }
        int dim = Integer.parseInt(args[1]);
        World world = server.getWorld(dim);
        BlockPos pos = new BlockPos(Integer.parseInt(args[2]), Integer.parseInt(args[3]), Integer.parseInt(args[4]));
        TileEntity tile = world == null ? null : world.getTileEntity(pos);
        if (!(tile instanceof dev.stannismod.stellurgy.tile.multiblock.TileSpaceElevator)) {
            ProbeShared.send(sender, "{\"error\":\"no elevator controller at this address\"}");
            return;
        }
        dev.stannismod.stellurgy.tile.multiblock.TileSpaceElevator elevator =
                (dev.stannismod.stellurgy.tile.multiblock.TileSpaceElevator) tile;
        if ("elevator-summon".equals(args[0]) && args.length == 5) {
            elevator.summonCapsule();
            ProbeShared.send(sender, "{\"ok\":true}");
            return;
        }
        if (args.length != 9) {
            ProbeShared.send(sender, "{\"error\":\"the other endpoint must be named as dim x y z\"}");
            return;
        }
        int otherDim = Integer.parseInt(args[5]);
        BlockPos otherPos = new BlockPos(Integer.parseInt(args[6]), Integer.parseInt(args[7]), Integer.parseInt(args[8]));
        if ("elevator-link".equals(args[0])) {
            if (probe.fakePlayer == null || probe.fakePlayer.world != world || probe.fakePlayer.connection == null) {
                ProbeShared.send(sender, "{\"error\":\"ensure a connected headless player in the source world\"}");
                return;
            }
            net.minecraft.item.ItemStack linker = new net.minecraft.item.ItemStack(dev.stannismod.stellurgy.libvulpes.api.LibVulpesItems.itemLinker);
            dev.stannismod.stellurgy.libvulpes.items.ItemLinker.setDimId(linker, otherDim);
            dev.stannismod.stellurgy.libvulpes.items.ItemLinker.setMasterCoords(linker, otherPos);
            boolean accepted = elevator.onLinkComplete(linker, elevator, probe.fakePlayer, world);
            ProbeShared.send(sender, "{\"ok\":true,\"accepted\":" + accepted + ",\"connected\":" + elevator.isTetherConnected() + "}");
            return;
        }
        if ("elevator-line-info".equals(args[0])) {
            java.lang.reflect.Field sourceField = dev.stannismod.stellurgy.entity.EntityElevatorCapsule.class.getDeclaredField("srcTilePos");
            sourceField.setAccessible(true);
            List<Map<String, Object>> live = new ArrayList<>();
            for (World loaded : server.worlds) {
                for (Entity entity : loaded.loadedEntityList) {
                    if (!(entity instanceof dev.stannismod.stellurgy.entity.EntityElevatorCapsule) || entity.isDead) continue;
                    dev.stannismod.stellurgy.util.DimensionBlockPosition source =
                            (dev.stannismod.stellurgy.util.DimensionBlockPosition) sourceField.get(entity);
                    if (source == null || !((source.dimid == dim && source.pos.getBlockPos().equals(pos))
                            || (source.dimid == otherDim && source.pos.getBlockPos().equals(otherPos)))) continue;
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("uuid", entity.getUniqueID().toString());
                    item.put("id", entity.getEntityId());
                    item.put("dim", loaded.provider.getDimension());
                    live.add(item);
                }
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("connected", elevator.isTetherConnected());
            result.put("capsules", live);
            ProbeShared.send(sender, new com.google.gson.Gson().toJson(result));
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown elevator verb\"}");
    }


    void handleInfra(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length > 0 && args[0].startsWith("elevator-")) {
            try {
                handleElevatorLine(server, sender, args);
            } catch (ReflectiveOperationException failure) {
                ProbeShared.send(sender, "{\"error\":\"elevator ownership could not be read\",\"detail\":\"" + ProbeShared.escapeJson(failure.toString()) + "\"}");
            }
            return;
        }
        if (args.length > 0 && args[0].startsWith("monitor-owner-")) {
            try {
                handleMonitorOwnership(server, sender, args);
            } catch (ReflectiveOperationException failure) {
                ProbeShared.send(sender, "{\"error\":\"monitor ownership fields could not be read\",\"detail\":\"" + ProbeShared.escapeJson(failure.toString()) + "\"}");
            }
            return;
        }
        if (args.length > 0 && (args[0].startsWith("service-repair-") || "service-start-link".equals(args[0]))) {
            handleServiceRepair(server, sender, args);
            return;
        }
        if (args.length > 0 && args[0].startsWith("guidance-")) {
            probe.tileDriverEnergy.handleGuidanceHatch(server, sender, args);
            return;
        }
        if (args.length >= 5 && "service-state".equalsIgnoreCase(args[0])) {
            handleInfraServiceState(server, sender,
                    ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE),
                    ProbeShared.parseIntOr(args[2], 0),
                    ProbeShared.parseIntOr(args[3], 0),
                    ProbeShared.parseIntOr(args[4], 0));
            return;
        }
        if (args.length >= 6 && "laserdrill-mine".equalsIgnoreCase(args[0])) {
            // infra laserdrill-mine <dim> <x> <y> <z> <blockId>
            // deterministically exercises the MINING-mode
            // dispatch path (MiningDrill.performOperation). Clears the 3x3 at
            // y to air, places <blockId> at the centre, spawns an
            // EntityLaserNode at the block's exact position, injects it into a
            // reflectively-built MiningDrill, and runs ONE performOperation().
            // Reports the drops produced + whether the centre block was
            // removed (set to air) — the player-visible "mining drill breaks
            // its target column and yields the block's drops" contract, without
            // the full multiblock + energy + spiral machinery. (The audit's
            // "EntityItemAbducted" framing was off; MiningDrill spawns an
            // EntityLaserNode visual and the observable is the block-removal +
            // drop-yield.)
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            String blockId = args[5];
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            net.minecraft.block.Block block = ProbeShared.resolveBlock(blockId);
            if (block == null) {
                ProbeShared.send(sender, "{\"error\":\"unknown block id\",\"id\":\"" + ProbeShared.escapeJson(blockId) + "\"}");
                return;
            }
            BlockPos center = new BlockPos(x, y, z);
            ProbeShared.ensureChunkLoaded(world, x, z);
            // Clear the 3x3 at y to air so only the centre block yields a drop.
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    world.setBlockState(new BlockPos(x + dx, y, z + dz),
                            net.minecraft.init.Blocks.AIR.getDefaultState());
                }
            }
            world.setBlockState(center, block.getDefaultState());
            try {
                Class<?> drillCls = Class.forName(
                        "dev.stannismod.stellurgy.tile.multiblock.orbitallaserdrill.MiningDrill");
                java.lang.reflect.Constructor<?> ctor = drillCls.getDeclaredConstructor();
                ctor.setAccessible(true);
                Object drill = ctor.newInstance();
                dev.stannismod.stellurgy.entity.EntityLaserNode laserNode =
                        new dev.stannismod.stellurgy.entity.EntityLaserNode(world, x, y, z);
                laserNode.markValid();
                laserNode.forceSpawn = true;
                world.spawnEntity(laserNode);
                java.lang.reflect.Field laserF = drillCls.getDeclaredField("laser");
                laserF.setAccessible(true);
                laserF.set(drill, laserNode);
                java.lang.reflect.Method perform = drillCls.getDeclaredMethod("performOperation");
                perform.setAccessible(true);
                net.minecraft.item.ItemStack[] drops =
                        (net.minecraft.item.ItemStack[]) perform.invoke(drill);
                StringBuilder sb = new StringBuilder();
                int total = 0;
                for (net.minecraft.item.ItemStack s : drops) {
                    if (s == null || s.isEmpty()) continue;
                    if (sb.length() > 0) sb.append(",");
                    sb.append("\"").append(ProbeShared.escapeJson(s.getItem().getRegistryName() == null
                            ? "null" : s.getItem().getRegistryName().toString())).append("\"");
                    total += s.getCount();
                }
                boolean centerNowAir = world.isAirBlock(center);
                ProbeShared.send(sender, "{\"ok\":true,\"dropCount\":" + total
                        + ",\"dropItems\":[" + sb + "]"
                        + ",\"centerRemoved\":" + centerNowAir + "}");
            } catch (Exception e) {
                ProbeShared.send(sender, "{\"error\":\"laserdrill-mine failed\",\"msg\":\""
                        + ProbeShared.escapeJson(e.getClass().getSimpleName() + ": " + e.getMessage()) + "\"}");
            }
            return;
        }
        if (args.length >= 4 && "info".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = args.length >= 5 ? ProbeShared.parseIntOr(args[4], 0) : 0;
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
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("dim", dim);
            info.put("posX", x);
            info.put("posY", y);
            info.put("posZ", z);
            info.put("tileClass", tile.getClass().getName());
            if (tile instanceof dev.stannismod.stellurgy.api.IInfrastructure) {
                dev.stannismod.stellurgy.api.IInfrastructure infra =
                        (dev.stannismod.stellurgy.api.IInfrastructure) tile;
                info.put("isInfrastructure", true);
                info.put("maxLinkDistance", infra.getMaxLinkDistance());
                info.put("disconnectOnLiftOff", infra.disconnectOnLiftOff());
            } else {
                info.put("isInfrastructure", false);
            }
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        if (args.length >= 6 && "link".equalsIgnoreCase(args[0])) {
            // infra link <dim> <x> <y> <z> <entityId>
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            int entityId = ProbeShared.parseIntOr(args[5], Integer.MIN_VALUE);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (!(tile instanceof dev.stannismod.stellurgy.api.IInfrastructure)) {
                ProbeShared.send(sender, "{\"error\":\"tile not IInfrastructure\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            EntityRocket rocket = probe.rocketMission.findRocket(server, entityId);
            if (rocket == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket not found\",\"entityId\":" + entityId + "}");
                return;
            }
            dev.stannismod.stellurgy.api.IInfrastructure infra =
                    (dev.stannismod.stellurgy.api.IInfrastructure) tile;
            // EntityRocketBase.linkInfrastructure calls infra.linkRocket(this) and
            // appends to its protected connectedInfrastructure list on success.
            int before, after;
            try {
                java.lang.reflect.Field f = dev.stannismod.stellurgy.api.EntityRocketBase
                        .class.getDeclaredField("connectedInfrastructure");
                f.setAccessible(true);
                @SuppressWarnings("unchecked")
                java.util.LinkedList<dev.stannismod.stellurgy.api.IInfrastructure> list =
                        (java.util.LinkedList<dev.stannismod.stellurgy.api.IInfrastructure>) f.get(rocket);
                before = list.size();
                rocket.linkInfrastructure(infra);
                after = list.size();
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"connectedInfrastructure access failed\",\"msg\":\""
                        + ProbeShared.escapeJson(e.getMessage()) + "\"}");
                return;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"linked\":" + (after > before)
                    + ",\"connectedCount\":" + after
                    + ",\"maxDistance\":" + infra.getMaxLinkDistance() + "}");
            return;
        }
        if (args.length >= 6 && "unlink".equalsIgnoreCase(args[0])) {
            // infra unlink <dim> <x> <y> <z> <entityId>
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            int entityId = ProbeShared.parseIntOr(args[5], Integer.MIN_VALUE);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (!(tile instanceof dev.stannismod.stellurgy.api.IInfrastructure)) {
                ProbeShared.send(sender, "{\"error\":\"tile not IInfrastructure\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            EntityRocket rocket = probe.rocketMission.findRocket(server, entityId);
            if (rocket == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket not found\",\"entityId\":" + entityId + "}");
                return;
            }
            dev.stannismod.stellurgy.api.IInfrastructure infra =
                    (dev.stannismod.stellurgy.api.IInfrastructure) tile;
            int before, after;
            try {
                java.lang.reflect.Field f = dev.stannismod.stellurgy.api.EntityRocketBase
                        .class.getDeclaredField("connectedInfrastructure");
                f.setAccessible(true);
                @SuppressWarnings("unchecked")
                java.util.LinkedList<dev.stannismod.stellurgy.api.IInfrastructure> list =
                        (java.util.LinkedList<dev.stannismod.stellurgy.api.IInfrastructure>) f.get(rocket);
                before = list.size();
                rocket.unlinkInfrastructure(infra);
                after = list.size();
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"connectedInfrastructure access failed\",\"msg\":\""
                        + ProbeShared.escapeJson(e.getMessage()) + "\"}");
                return;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"unlinked\":" + (after < before)
                    + ",\"connectedCount\":" + after + "}");
            return;
        }
        if (args.length >= 5 && "monitor-info".equalsIgnoreCase(args[0])) {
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
            if (!(tile instanceof dev.stannismod.stellurgy.tile.infrastructure.TileRocketMonitoringStation)) {
                ProbeShared.send(sender, "{\"error\":\"tile not TileRocketMonitoringStation\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            dev.stannismod.stellurgy.tile.infrastructure.TileRocketMonitoringStation monitor =
                    (dev.stannismod.stellurgy.tile.infrastructure.TileRocketMonitoringStation) tile;
            int linkedEntityId = -1;
            String linkedClass = "null";
            boolean wasPowered = false;
            boolean equivalentPower = false;
            try {
                java.lang.reflect.Field f = dev.stannismod.stellurgy.tile.infrastructure
                        .TileRocketMonitoringStation.class.getDeclaredField("linkedRocket");
                f.setAccessible(true);
                Object linked = f.get(monitor);
                if (linked instanceof Entity) {
                    linkedEntityId = ((Entity) linked).getEntityId();
                    linkedClass = linked.getClass().getName();
                }
                // Gap 2 — surface the was_powered guard flag so a test
                // can observe rising/falling-edge transitions.
                java.lang.reflect.Field wp = dev.stannismod.stellurgy.tile.infrastructure
                        .TileRocketMonitoringStation.class.getDeclaredField("was_powered");
                wp.setAccessible(true);
                wasPowered = wp.getBoolean(monitor);
                // Also surface the live getEquivalentPower() read so a
                // test that places a redstone source can confirm the
                // redstone is actually reaching the tile before
                // tick-checking the gate.
                equivalentPower = monitor.getEquivalentPower();
            } catch (ReflectiveOperationException ignored) {
                // Field renamed — surfaces as -1 / "null"; safer than failing.
            }
            // expose getComparatorOverride so tests can pin
            // the 0..15 height-derived comparator output without sniffing
            // the world's redstone state directly. The override is what
            // production exposes to vanilla's getComparatorInputOverride
            // resolver; pinning it here pins the player-visible redstone
            // contract.
            int comparatorOverride = monitor.getComparatorOverride();
            ProbeShared.send(sender, "{\"ok\":true,\"linkedEntityId\":" + linkedEntityId
                    + ",\"linkedClass\":\"" + ProbeShared.escapeJson(linkedClass) + "\""
                    + ",\"maxLinkDistance\":" + monitor.getMaxLinkDistance()
                    + ",\"wasPowered\":" + wasPowered
                    + ",\"equivalentPower\":" + equivalentPower
                    + ",\"comparatorOverride\":" + comparatorOverride + "}");
            return;
        }
        if (args.length >= 3 && "inject-broken-part".equalsIgnoreCase(args[0])) {
            // mark a TileBrokenPart inside a rocket's StorageChunk
            // as worn (stage > 0). Production grows TileBrokenPart#stage via
            // wear-on-use (StorageChunk.shouldBreak -> block-specific wear
            // path); this probe is the test-only fast-path equivalent.
            //
            // Behaviour: locate rocket by entityId, walk
            // {@code storage.getTileEntityList()} looking for the first
            // TileBrokenPart whose stage is 0, call setStage(stage). If no
            // unworn TileBrokenPart exists (rocket has no IBrokenPartBlock
            // blocks, or all such blocks already worn), returns an error
            // with diagnostic tile-class list.
            //
            // Note: TileBrokenPart instances pre-exist in
            // {@code rocket.storage.tileEntities} because every IBrokenPart-
            // Block (BlockRocketMotor / BlockAdvancedRocketMotor / etc.)
            // returns a TileBrokenPart from createTileEntity, which is then
            // copied into the rocket's StorageChunk by cutWorldBB on
            // assemble. No allocation needed here.
            int entityId = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int stage = ProbeShared.parseIntOr(args[2], 0);
            EntityRocket rocket = probe.rocketMission.findRocket(server, entityId);
            if (rocket == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket not found\",\"entityId\":" + entityId + "}");
                return;
            }
            if (rocket.storage == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket has no storage\",\"entityId\":" + entityId + "}");
                return;
            }
            dev.stannismod.stellurgy.tile.TileBrokenPart victim = null;
            for (TileEntity te : rocket.storage.getTileEntityList()) {
                if (te instanceof dev.stannismod.stellurgy.tile.TileBrokenPart
                        && ((dev.stannismod.stellurgy.tile.TileBrokenPart) te).getStage() == 0) {
                    victim = (dev.stannismod.stellurgy.tile.TileBrokenPart) te;
                    break;
                }
            }
            if (victim == null) {
                // Diagnostic: list distinct tile classes so the caller can
                // see why no IBrokenPartBlock-derived tile is present.
                java.util.Set<String> classes = new java.util.LinkedHashSet<>();
                for (TileEntity te : rocket.storage.getTileEntityList()) {
                    classes.add(te.getClass().getName());
                }
                StringBuilder sb = new StringBuilder("[");
                boolean first = true;
                for (String c : classes) {
                    if (!first) sb.append(",");
                    sb.append("\"").append(ProbeShared.escapeJson(c)).append("\"");
                    first = false;
                }
                sb.append("]");
                ProbeShared.send(sender, "{\"error\":\"no unworn TileBrokenPart in rocket storage\",\"tileClasses\":"
                        + sb + "}");
                return;
            }
            victim.setStage(stage);
            BlockPos vp = victim.getPos();
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + entityId
                    + ",\"partPos\":[" + vp.getX() + "," + vp.getY() + "," + vp.getZ() + "]"
                    + ",\"stage\":" + victim.getStage() + "}");
            return;
        }
        if (args.length >= 5 && "part-wear".equalsIgnoreCase(args[0])) {
            // infra part-wear <entityId> <x> <y> <z> — the wear of the part at that position of a
            // rocket's own storage (the position inject-broken-part answers), read through the wear
            // capability the part keeps, and the block standing there.
            EntityRocket rocket = probe.rocketMission.findRocket(server, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (rocket == null || rocket.storage == null) {
                ProbeShared.send(sender, "{\"error\":\"rocket not found\",\"entityId\":\"" + ProbeShared.escapeJson(args[1]) + "\"}");
                return;
            }
            BlockPos at = new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0));
            dev.stannismod.stellurgy.api.capability.IPartWear wear =
                    dev.stannismod.stellurgy.api.capability.CapabilityWear.get(rocket.storage.getTileEntity(at));
            if (wear == null) {
                ProbeShared.send(sender, "{\"error\":\"no wear-bearing part there\",\"pos\":[" + at.getX() + ","
                        + at.getY() + "," + at.getZ() + "]}");
                return;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"stage\":" + wear.getStage() + ",\"maxStage\":" + wear.getMaxStage()
                    + ",\"block\":\"" + rocket.storage.getBlockState(at).getBlock().getRegistryName() + "\"}");
            return;
        }
        if (args.length >= 5 && "service-relink".equalsIgnoreCase(args[0])) {
            // force a {@code TileRocketServiceStation} to re-scan
            // its linkedRocket's broken parts without unlinking first.
            // {@code linkRocket()} calls {@code updateRepairList()}; we
            // expose the same effect for tests that mutate the rocket's
            // storage (via inject-broken-part) AFTER linking.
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
            if (!(tile instanceof dev.stannismod.stellurgy.tile.infrastructure
                    .TileRocketServiceStation)) {
                ProbeShared.send(sender, "{\"error\":\"not a TileRocketServiceStation\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            dev.stannismod.stellurgy.tile.infrastructure.TileRocketServiceStation station =
                    (dev.stannismod.stellurgy.tile.infrastructure.TileRocketServiceStation) tile;
            try {
                java.lang.reflect.Method m = station.getClass()
                        .getDeclaredMethod("updateRepairList");
                m.setAccessible(true);
                m.invoke(station);
                ProbeShared.send(sender, "{\"ok\":true}");
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"updateRepairList invocation failed\","
                        + "\"detail\":\"" + ProbeShared.escapeJson(
                        e.getClass().getSimpleName() + ": " + e.getMessage()) + "\"}");
            }
            return;
        }
        if (args.length >= 5 && "service-perform-function".equalsIgnoreCase(args[0])) {
            // invoke TileRocketServiceStation.performFunction
            // directly, bypassing the canPerformFunction (worldTime % 20 == 0)
            // gate that production uses to schedule work. performFunction
            // itself still requires redstone power (getEquivalentPower) and
            // a linkedRocket — those preconditions stay in production hands.
            // Used by full-repair-cycle tests that need to drive
            // consumePartToRepair + processAssemblerResult deterministically
            // on a test-thread tick.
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
            if (!(tile instanceof dev.stannismod.stellurgy.tile.infrastructure
                    .TileRocketServiceStation)) {
                ProbeShared.send(sender, "{\"error\":\"not a TileRocketServiceStation\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            try {
                ((dev.stannismod.stellurgy.tile.infrastructure
                        .TileRocketServiceStation) tile).performFunction();
                ProbeShared.send(sender, "{\"ok\":true}");
            } catch (RuntimeException e) {
                ProbeShared.send(sender, "{\"error\":\"performFunction threw\",\"detail\":\""
                        + ProbeShared.escapeJson(e.getClass().getSimpleName() + ": " + e.getMessage())
                        + "\"}");
            }
            return;
        }
        if (args.length >= 5 && "service-scan-assemblers".equalsIgnoreCase(args[0])) {
            // force a TileRocketServiceStation to
            // invoke its private scanForAssemblers() right now, bypassing
            // the canPerformFunction (worldTime % 20 == 0) + power-rising-
            // edge gates that production uses to schedule the scan. Tests
            // that want to pin "scan finds the placed assembler tile" need
            // this side-channel because /stellurgytest tile force-tick doesn't
            // advance world time.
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
            if (!(tile instanceof dev.stannismod.stellurgy.tile.infrastructure
                    .TileRocketServiceStation)) {
                ProbeShared.send(sender, "{\"error\":\"not a TileRocketServiceStation\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            dev.stannismod.stellurgy.tile.infrastructure.TileRocketServiceStation station =
                    (dev.stannismod.stellurgy.tile.infrastructure.TileRocketServiceStation) tile;
            try {
                java.lang.reflect.Method m = station.getClass()
                        .getDeclaredMethod("scanForAssemblers");
                m.setAccessible(true);
                m.invoke(station);
                ProbeShared.send(sender, "{\"ok\":true}");
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"scanForAssemblers invocation failed\","
                        + "\"detail\":\"" + ProbeShared.escapeJson(
                        e.getClass().getSimpleName() + ": " + e.getMessage()) + "\"}");
            }
            return;
        }
        if (args.length >= 5 && "comparator-override".equalsIgnoreCase(args[0])) {
            // read IComparatorOverride.getComparatorOverride
            // on a placed tile (libVulpes interface). Used for tiles whose
            // comparator output mirrors an inventory state (e.g. CO2Scrubber
            // damage -> 0..15 bands), without depending on a vanilla
            // BlockRedstoneEmitter relay.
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
            if (!(tile instanceof dev.stannismod.stellurgy.libvulpes.tile.IComparatorOverride)) {
                ProbeShared.send(sender, "{\"error\":\"tile not IComparatorOverride\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            int value = ((dev.stannismod.stellurgy.libvulpes.tile.IComparatorOverride) tile)
                    .getComparatorOverride();
            ProbeShared.send(sender, "{\"ok\":true,\"value\":" + value + "}");
            return;
        }
        if (args.length >= 4 && "item-armor-slot".equalsIgnoreCase(args[0])) {
            // for an IArmorComponent item, return the four
            // EntityEquipmentSlot eligibilities for a given (itemId, meta).
            // Mirrors the data-only-component contract from
            // ArmorComponentContractTest.
            String itemId = args[1];
            int meta = ProbeShared.parseIntOr(args[2], 0);
            int count = ProbeShared.parseIntOr(args[3], 1);
            net.minecraft.item.Item item =
                    ForgeRegistries.ITEMS.getValue(new ResourceLocation(itemId));
            if (item == null) {
                ProbeShared.send(sender, "{\"error\":\"unknown item id\",\"id\":\""
                        + ProbeShared.escapeJson(itemId) + "\"}");
                return;
            }
            if (!(item instanceof dev.stannismod.stellurgy.libvulpes.api.IArmorComponent)) {
                ProbeShared.send(sender, "{\"error\":\"item not IArmorComponent\",\"id\":\""
                        + ProbeShared.escapeJson(itemId) + "\"}");
                return;
            }
            dev.stannismod.stellurgy.libvulpes.api.IArmorComponent comp =
                    (dev.stannismod.stellurgy.libvulpes.api.IArmorComponent) item;
            net.minecraft.item.ItemStack stack =
                    new net.minecraft.item.ItemStack(item, count, meta);
            boolean head = comp.isAllowedInSlot(stack,
                    net.minecraft.inventory.EntityEquipmentSlot.HEAD);
            boolean chest = comp.isAllowedInSlot(stack,
                    net.minecraft.inventory.EntityEquipmentSlot.CHEST);
            boolean legs = comp.isAllowedInSlot(stack,
                    net.minecraft.inventory.EntityEquipmentSlot.LEGS);
            boolean feet = comp.isAllowedInSlot(stack,
                    net.minecraft.inventory.EntityEquipmentSlot.FEET);
            ProbeShared.send(sender, "{\"ok\":true,\"item\":\"" + ProbeShared.escapeJson(itemId)
                    + "\",\"meta\":" + meta
                    + ",\"head\":" + head
                    + ",\"chest\":" + chest
                    + ",\"legs\":" + legs
                    + ",\"feet\":" + feet + "}");
            return;
        }
        if (args.length >= 5 && "unloader-debug".equalsIgnoreCase(args[0])) {
            // dumps state inside TileRocketUnloader's
            // `if (!world.isRemote && rocket != null)` body so the test can
            // pinpoint which gate of update() blocks the transfer.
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
            if (!(tile instanceof dev.stannismod.stellurgy.tile
                    .infrastructure.TileRocketUnloader)) {
                ProbeShared.send(sender, "{\"error\":\"not a TileRocketUnloader\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            try {
                java.lang.reflect.Field rf = dev.stannismod.stellurgy.tile
                        .infrastructure.TileRocketLoader.class.getDeclaredField("rocket");
                rf.setAccessible(true);
                Object rocketRef = rf.get(tile);
                StringBuilder sb = new StringBuilder("{\"ok\":true,\"rocketLinked\":");
                sb.append(rocketRef != null);
                if (rocketRef instanceof dev.stannismod.stellurgy.entity.EntityRocket) {
                    dev.stannismod.stellurgy.entity.EntityRocket r =
                            (dev.stannismod.stellurgy.entity.EntityRocket) rocketRef;
                    sb.append(",\"rocketEntityId\":").append(r.getEntityId());
                    sb.append(",\"storageNonNull\":").append(r.storage != null);
                    if (r.storage != null) {
                        java.util.List<TileEntity> tiles = r.storage.getInventoryTiles();
                        sb.append(",\"inventoryTilesCount\":").append(tiles.size());
                        sb.append(",\"tiles\":[");
                        boolean first = true;
                        for (TileEntity t : tiles) {
                            if (!first) sb.append(',');
                            first = false;
                            sb.append("{\"class\":\"").append(ProbeShared.escapeJson(t.getClass().getName()))
                                    .append("\",\"isIInventory\":")
                                    .append(t instanceof net.minecraft.inventory.IInventory);
                            if (t instanceof net.minecraft.inventory.IInventory) {
                                net.minecraft.inventory.IInventory ii =
                                        (net.minecraft.inventory.IInventory) t;
                                sb.append(",\"size\":").append(ii.getSizeInventory());
                                sb.append(",\"slot0\":\"");
                                net.minecraft.item.ItemStack s0 = ii.getStackInSlot(0);
                                if (s0.isEmpty()) {
                                    sb.append("empty");
                                } else {
                                    ResourceLocation rn = s0.getItem().getRegistryName();
                                    sb.append(ProbeShared.escapeJson(rn == null ? "null" : rn.toString()))
                                            .append(":").append(s0.getCount());
                                }
                                sb.append('\"');
                            }
                            sb.append('}');
                        }
                        sb.append(']');
                    }
                }
                // Unloader's own inventory state.
                dev.stannismod.stellurgy.tile.infrastructure.TileRocketUnloader u =
                        (dev.stannismod.stellurgy.tile.infrastructure.TileRocketUnloader) tile;
                sb.append(",\"unloaderSize\":").append(u.getSizeInventory());
                sb.append(",\"unloaderSlots\":[");
                for (int i = 0; i < u.getSizeInventory(); i++) {
                    if (i > 0) sb.append(',');
                    net.minecraft.item.ItemStack s = u.getStackInSlot(i);
                    if (s.isEmpty()) {
                        sb.append("\"empty\"");
                    } else {
                        ResourceLocation rn = s.getItem().getRegistryName();
                        sb.append('\"').append(ProbeShared.escapeJson(rn == null ? "null" : rn.toString()))
                                .append(":").append(s.getCount()).append('\"');
                    }
                }
                sb.append(']');
                sb.append(",\"worldIsRemote\":").append(u.getWorld().isRemote);
                sb.append('}');
                ProbeShared.send(sender, sb.toString());
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"unloader-debug reflection failed\","
                        + "\"detail\":\"" + ProbeShared.escapeJson(
                        e.getClass().getSimpleName() + ": " + e.getMessage()) + "\"}");
            }
            return;
        }
        if (args.length >= 6 && "railgun-receive-cargo".equalsIgnoreCase(args[0])) {
            // pin the receiver-side cargo contract on
            // TileRailgun. The full firing path (attemptCargoTransfer)
            // requires TWO paired railguns across linked positions — out of
            // reach for a single-multiblock fixture. The receiver-side
            // contract (onReceiveCargo deposits the item in the railgun's
            // output ports) is the player-visible endpoint: cargo emitted
            // by the source arrives at the destination's output port.
            // This probe calls onReceiveCargo on a SOLO assembled railgun,
            // then scans itemOutPorts to count how many of <itemRegistryName>
            // landed.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            String itemId = args[5];
            int count = args.length >= 7 ? ProbeShared.parseIntOr(args[6], 1) : 1;
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (!(tile instanceof dev.stannismod.stellurgy.tile.multiblock
                    .TileRailgun)) {
                ProbeShared.send(sender, "{\"error\":\"not a TileRailgun\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            net.minecraft.item.Item item =
                    ForgeRegistries.ITEMS.getValue(new ResourceLocation(itemId));
            if (item == null) {
                ProbeShared.send(sender, "{\"error\":\"unknown item id\",\"id\":\""
                        + ProbeShared.escapeJson(itemId) + "\"}");
                return;
            }
            dev.stannismod.stellurgy.tile.multiblock.TileRailgun rg =
                    (dev.stannismod.stellurgy.tile.multiblock.TileRailgun) tile;
            net.minecraft.item.ItemStack stack =
                    new net.minecraft.item.ItemStack(item, count);
            // canReceiveCargo gate must pass — itemOutPorts must have an
            // empty slot. Report the gate result so failing tests can
            // distinguish "no output port" from "stack rejected".
            boolean canReceive = rg.canReceiveCargo(stack);
            if (canReceive) {
                rg.onReceiveCargo(stack);
            }
            // Walk itemOutPorts via reflection and count matching stacks.
            int matchedCount = 0;
            int outPortCount = 0;
            int outPortSlotsTotal = 0;
            try {
                // itemOutPorts is declared on TileMultiBlock (the libVulpes
                // grandparent of TileRailgun), not TileMultiblockMachine.
                java.lang.reflect.Field f = dev.stannismod.stellurgy.libvulpes.tile.multiblock
                        .TileMultiBlock.class.getDeclaredField("itemOutPorts");
                f.setAccessible(true);
                Object obj = f.get(rg);
                if (obj instanceof java.util.List) {
                    for (Object inv : (java.util.List<?>) obj) {
                        if (!(inv instanceof net.minecraft.inventory.IInventory)) continue;
                        net.minecraft.inventory.IInventory ii =
                                (net.minecraft.inventory.IInventory) inv;
                        outPortCount++;
                        outPortSlotsTotal += ii.getSizeInventory();
                        for (int i = 0; i < ii.getSizeInventory(); i++) {
                            net.minecraft.item.ItemStack s = ii.getStackInSlot(i);
                            if (!s.isEmpty() && s.getItem() == item) {
                                matchedCount += s.getCount();
                            }
                        }
                    }
                }
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"itemOutPorts reflection failed\","
                        + "\"detail\":\"" + ProbeShared.escapeJson(
                        e.getClass().getSimpleName() + ": " + e.getMessage()) + "\"}");
                return;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"canReceive\":" + canReceive
                    + ",\"outPortCount\":" + outPortCount
                    + ",\"outPortSlotsTotal\":" + outPortSlotsTotal
                    + ",\"matchedCount\":" + matchedCount + "}");
            return;
        }
        if (args.length >= 10 && ("railgun-fire".equalsIgnoreCase(args[0]) || "railgun-prepare-cargo".equalsIgnoreCase(args[0]))) {
            // Issue #61 repro — the SOURCE-side firing path. Unlike
            // railgun-receive-cargo (which probes only the receiver endpoint
            // on a solo railgun), this drives the full
            // TileRailgun.attemptCargoTransfer() across TWO assembled
            // railguns: it programs a libVulpes Linker to point at the
            // destination controller, drops it in the source controller's
            // slot, loads <itemId>×<count> into the source's first input
            // port, then reflectively invokes attemptCargoTransfer() and
            // reports whether it fired plus where the cargo ended up.
            //
            // Usage: railgun-fire <srcDim> <sx> <sy> <sz>
            //                     <destDim> <dx> <dy> <dz> <itemId> [count]
            int sDim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int sx = ProbeShared.parseIntOr(args[2], 0);
            int sy = ProbeShared.parseIntOr(args[3], 0);
            int sz = ProbeShared.parseIntOr(args[4], 0);
            int dDim = ProbeShared.parseIntOr(args[5], Integer.MIN_VALUE);
            int dx = ProbeShared.parseIntOr(args[6], 0);
            int dy = ProbeShared.parseIntOr(args[7], 0);
            int dz = ProbeShared.parseIntOr(args[8], 0);
            String itemId = args[9];
            int count = args.length >= 11 ? ProbeShared.parseIntOr(args[10], 1) : 1;

            net.minecraft.world.WorldServer sWorld = server.getWorld(sDim);
            if (sWorld == null) {
                ProbeShared.send(sender, "{\"error\":\"source world not loaded\",\"dim\":" + sDim + "}");
                return;
            }
            TileEntity sTile = sWorld.getTileEntity(new BlockPos(sx, sy, sz));
            if (!(sTile instanceof dev.stannismod.stellurgy.tile.multiblock.TileRailgun)) {
                ProbeShared.send(sender, "{\"error\":\"source not a TileRailgun\",\"tile\":\""
                        + (sTile == null ? "null" : sTile.getClass().getName()) + "\"}");
                return;
            }
            net.minecraft.item.Item item =
                    ForgeRegistries.ITEMS.getValue(new ResourceLocation(itemId));
            if (item == null) {
                ProbeShared.send(sender, "{\"error\":\"unknown item id\",\"id\":\""
                        + ProbeShared.escapeJson(itemId) + "\"}");
                return;
            }
            dev.stannismod.stellurgy.tile.multiblock.TileRailgun src =
                    (dev.stannismod.stellurgy.tile.multiblock.TileRailgun) sTile;

            // Program a Linker to point at the destination controller, exactly
            // as TileRailgun.onLinkStart would on a right-click.
            net.minecraft.item.ItemStack linker =
                    new net.minecraft.item.ItemStack(dev.stannismod.stellurgy.libvulpes.api.LibVulpesItems.itemLinker);
            dev.stannismod.stellurgy.libvulpes.items.ItemLinker.setMasterCoords(linker, new BlockPos(dx, dy, dz));
            dev.stannismod.stellurgy.libvulpes.items.ItemLinker.setDimId(linker, dDim);
            boolean linkerSet = dev.stannismod.stellurgy.libvulpes.items.ItemLinker.isSet(linker);
            src.setInventorySlotContents(0, linker);

            // Load the cargo into the source's first input port.
            int inPortCount = 0;
            boolean loadedInput = false;
            try {
                java.lang.reflect.Field fin = dev.stannismod.stellurgy.libvulpes.tile.multiblock
                        .TileMultiBlock.class.getDeclaredField("itemInPorts");
                fin.setAccessible(true);
                Object obj = fin.get(src);
                if (obj instanceof java.util.List) {
                    for (Object inv : (java.util.List<?>) obj) {
                        if (!(inv instanceof net.minecraft.inventory.IInventory)) continue;
                        inPortCount++;
                        if (!loadedInput) {
                            ((net.minecraft.inventory.IInventory) inv).setInventorySlotContents(
                                    0, new net.minecraft.item.ItemStack(item, count));
                            loadedInput = true;
                        }
                    }
                }
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"itemInPorts reflection failed\","
                        + "\"detail\":\"" + ProbeShared.escapeJson(
                        e.getClass().getSimpleName() + ": " + e.getMessage()) + "\"}");
                return;
            }

            if ("railgun-prepare-cargo".equalsIgnoreCase(args[0])) {
                ProbeShared.send(sender, "{\"ok\":true,\"linkerSet\":" + linkerSet + ",\"loadedInput\":" + loadedInput
                        + ",\"inPortCount\":" + inPortCount + "}");
                return;
            }

            // Was the destination dimension loaded BEFORE firing? Issue #61's
            // fix makes attemptCargoTransfer initDimension a registered-but-
            // unloaded destination, so a false->true transition here proves the
            // load branch ran.
            boolean destLoadedBefore =
                    net.minecraftforge.common.DimensionManager.getWorld(dDim) != null;

            // Fire: invoke the private attemptCargoTransfer() directly so the
            // result isolates the cargo/linker/planetary gate from the
            // enabled/redstone/power gating in useEnergy().
            boolean fired;
            try {
                java.lang.reflect.Method m = dev.stannismod.stellurgy.tile.multiblock
                        .TileRailgun.class.getDeclaredMethod("attemptCargoTransfer");
                m.setAccessible(true);
                fired = (Boolean) m.invoke(src);
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"attemptCargoTransfer reflection failed\","
                        + "\"detail\":\"" + ProbeShared.escapeJson(
                        e.getClass().getSimpleName() + ": " + e.getMessage()) + "\"}");
                return;
            }

            // Inspect the aftermath.
            int srcInputRemaining;
            try {
                srcInputRemaining = probe.rocketMission.countItemsInPortList(src, "itemInPorts", item);
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"itemInPorts recount failed\",\"detail\":\""
                        + ProbeShared.escapeJson(e.getMessage()) + "\"}");
                return;
            }
            // Read the fire status the production code just set (issue #61
            // feedback). Reflective — the field is private transient state.
            String fireStatus = "<unknown>";
            try {
                java.lang.reflect.Field fsf = dev.stannismod.stellurgy.tile.multiblock
                        .TileRailgun.class.getDeclaredField("fireStatus");
                fsf.setAccessible(true);
                Object fs = fsf.get(src);
                fireStatus = fs == null ? "null" : fs.toString();
            } catch (ReflectiveOperationException ignored) {
                // older build without the status field — leave "<unknown>"
            }

            boolean destLoaded = false;
            boolean destIsRailgun = false;
            int destMatched = 0;
            // Use Forge's DimensionManager.getWorld (no auto-init) so this
            // reflects the dim's ACTUAL post-fire state — i.e. whether
            // production itself loaded it (issue #61 fix), not a probe side
            // effect. server.getWorld would auto-init and mask that.
            net.minecraft.world.WorldServer dWorld =
                    net.minecraftforge.common.DimensionManager.getWorld(dDim);
            if (dWorld != null) {
                destLoaded = true;
                TileEntity dTile = dWorld.getTileEntity(new BlockPos(dx, dy, dz));
                if (dTile instanceof dev.stannismod.stellurgy.tile.multiblock.TileRailgun) {
                    destIsRailgun = true;
                    try {
                        destMatched = probe.rocketMission.countItemsInPortList(
                                dTile, "itemOutPorts", item);
                    } catch (ReflectiveOperationException e) {
                        ProbeShared.send(sender, "{\"error\":\"dest itemOutPorts scan failed\",\"detail\":\""
                                + ProbeShared.escapeJson(e.getMessage()) + "\"}");
                        return;
                    }
                }
            }

            ProbeShared.send(sender, "{\"ok\":true,\"fired\":" + fired
                    + ",\"linkerSet\":" + linkerSet
                    + ",\"inPortCount\":" + inPortCount
                    + ",\"srcInputRemaining\":" + srcInputRemaining
                    + ",\"destLoadedBefore\":" + destLoadedBefore
                    + ",\"destLoaded\":" + destLoaded
                    + ",\"destIsRailgun\":" + destIsRailgun
                    + ",\"destMatched\":" + destMatched
                    + ",\"fireStatus\":\"" + ProbeShared.escapeJson(fireStatus) + "\"}");
            return;
        }
        if (args.length >= 5 && "astrobody-set-research".equalsIgnoreCase(args[0])) {
            // reshape note: the audit's "PlanetAnalyser /
            // SatelliteData scan output" framing was wrong. The actual class
            // (TileAstrobodyDataProcessor) increments per-DataType counters
            // on an ItemAsteroidChip when (1) chip is in slot 0 with non-null
            // UUID, (2) researchingX private flag is true, (3) a connected
            // TileDataBus has data of that type. This probe + the sibling
            // verbs below let a test wire the three preconditions without
            // touching production.
            //
            // bits: 1=Atmosphere(=COMPOSITION), 2=Distance, 4=Mass.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            int bits = args.length >= 6 ? ProbeShared.parseIntOr(args[5], 0) : 0;
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (!(tile instanceof dev.stannismod.stellurgy.tile.multiblock
                    .TileAstrobodyDataProcessor)) {
                ProbeShared.send(sender, "{\"error\":\"not a TileAstrobodyDataProcessor\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            try {
                Class<?> cls = dev.stannismod.stellurgy.tile.multiblock
                        .TileAstrobodyDataProcessor.class;
                java.lang.reflect.Field fa = cls.getDeclaredField("researchingAtmosphere");
                java.lang.reflect.Field fd = cls.getDeclaredField("researchingDistance");
                java.lang.reflect.Field fm = cls.getDeclaredField("researchingMass");
                fa.setAccessible(true);
                fd.setAccessible(true);
                fm.setAccessible(true);
                fa.setBoolean(tile, (bits & 1) != 0);
                fd.setBoolean(tile, (bits & 2) != 0);
                fm.setBoolean(tile, (bits & 4) != 0);
                // attemptAllResearchStart populates progress fields so the
                // first powered tick actually advances per-data progress
                // (otherwise progress stays at -1 and ticks no-op).
                java.lang.reflect.Method m = cls.getDeclaredMethod("attemptAllResearchStart");
                m.setAccessible(true);
                m.invoke(tile);
                ProbeShared.send(sender, "{\"ok\":true,\"bits\":" + bits + "}");
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"reflection failed\","
                        + "\"detail\":\"" + ProbeShared.escapeJson(
                        e.getClass().getSimpleName() + ": " + e.getMessage()) + "\"}");
            }
            return;
        }
        if (args.length >= 5 && "astrobody-load-chip".equalsIgnoreCase(args[0])) {
            // place an ItemAsteroidChip with UUID=1L
            // directly into slot 0 of the analyser controller. Bypasses the
            // input-hatch transfer (which has its own GUI-driven onInventoryUpdated
            // flow) to keep the test focused on the research increment contract.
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
            if (!(tile instanceof dev.stannismod.stellurgy.tile.multiblock
                    .TileAstrobodyDataProcessor)) {
                ProbeShared.send(sender, "{\"error\":\"not a TileAstrobodyDataProcessor\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            dev.stannismod.stellurgy.item.ItemAsteroidChip chip =
                    (dev.stannismod.stellurgy.item.ItemAsteroidChip)
                            dev.stannismod.stellurgy.api.StellurgyItems.itemAsteroidChip;
            net.minecraft.item.ItemStack stack = new net.minecraft.item.ItemStack(chip, 1);
            chip.setUUID(stack, 1L);
            // maxData starts at 0 -> isFull(stack, *) returns true -> research
            // path is blocked in attemptAllResearchStart. Production sets it
            // via the scanning-satellite output flow; tests set it directly
            // to a generous 30 (≥ 3 research cycles worth of headroom).
            chip.setMaxData(stack, 30);
            ((dev.stannismod.stellurgy.tile.multiblock.TileAstrobodyDataProcessor) tile)
                    .setInventorySlotContents(0, stack);
            ProbeShared.send(sender, "{\"ok\":true,\"uuid\":1,\"maxData\":30}");
            return;
        }
        if (args.length >= 5 && "astrobody-chip-data".equalsIgnoreCase(args[0])) {
            // read the chip in slot 0 of the analyser,
            // return per-DataType current values + max. Used by the test to
            // assert "composition rose by 1 after a research cycle".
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
            if (!(tile instanceof dev.stannismod.stellurgy.tile.multiblock
                    .TileAstrobodyDataProcessor)) {
                ProbeShared.send(sender, "{\"error\":\"not a TileAstrobodyDataProcessor\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            net.minecraft.item.ItemStack stack =
                    ((dev.stannismod.stellurgy.tile.multiblock.TileAstrobodyDataProcessor) tile)
                            .getStackInSlot(0);
            if (stack.isEmpty()
                    || !(stack.getItem() instanceof dev.stannismod.stellurgy.item.ItemAsteroidChip)) {
                ProbeShared.send(sender, "{\"error\":\"slot 0 is not an AsteroidChip\","
                        + "\"empty\":" + stack.isEmpty() + "}");
                return;
            }
            dev.stannismod.stellurgy.item.ItemAsteroidChip chip =
                    (dev.stannismod.stellurgy.item.ItemAsteroidChip) stack.getItem();
            int composition = chip.getData(stack,
                    dev.stannismod.stellurgy.api.DataStorage.DataType.COMPOSITION);
            int distance = chip.getData(stack,
                    dev.stannismod.stellurgy.api.DataStorage.DataType.DISTANCE);
            int mass = chip.getData(stack,
                    dev.stannismod.stellurgy.api.DataStorage.DataType.MASS);
            int max = chip.getMaxData(stack);
            ProbeShared.send(sender, "{\"ok\":true,\"composition\":" + composition
                    + ",\"distance\":" + distance
                    + ",\"mass\":" + mass
                    + ",\"max\":" + max + "}");
            return;
        }
        if (args.length >= 7 && "databus-set-data".equalsIgnoreCase(args[0])) {
            // directly call TileDataBus.setData on a placed
            // data hatch (block at <dim>:<x>:<y>:<z>, meta 0 of
            // stellurgy:loader). Used to seed COMPOSITION / DISTANCE /
            // MASS data for the analyser's research loop without having to
            // run an entire scanning-satellite scenario.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            String typeName = args[5];
            int amount = ProbeShared.parseIntOr(args[6], 0);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (!(tile instanceof dev.stannismod.stellurgy.tile.hatch.TileDataBus)) {
                ProbeShared.send(sender, "{\"error\":\"not a TileDataBus\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            dev.stannismod.stellurgy.api.DataStorage.DataType type;
            try {
                type = dev.stannismod.stellurgy.api.DataStorage.DataType
                        .valueOf(typeName.toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException e) {
                ProbeShared.send(sender, "{\"error\":\"unknown data type\",\"name\":\""
                        + ProbeShared.escapeJson(typeName) + "\"}");
                return;
            }
            ((dev.stannismod.stellurgy.tile.hatch.TileDataBus) tile)
                    .setData(amount, type);
            ProbeShared.send(sender, "{\"ok\":true,\"type\":\"" + type.name()
                    + "\",\"amount\":" + amount + "}");
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown infra subcommand — try info <dim> <x> <y> <z> | link <dim> <x> <y> <z> <entityId> | unlink <dim> <x> <y> <z> <entityId> | monitor-info <dim> <x> <y> <z> | inject-broken-part <entityId> <stage> | part-wear <entityId> <x> <y> <z> | service-relink <dim> <x> <y> <z> | service-scan-assemblers <dim> <x> <y> <z> | railgun-receive-cargo <dim> <x> <y> <z> <itemId> [count] | railgun-fire <srcDim> <sx> <sy> <sz> <destDim> <dx> <dy> <dz> <itemId> [count] | astrobody-set-research <dim> <x> <y> <z> <bits> | astrobody-load-chip <dim> <x> <y> <z> | astrobody-chip-data <dim> <x> <y> <z> | databus-set-data <dim> <x> <y> <z> <type> <amount>\"}");
    }

    // Fixture-building primitives -----------------------------------------


    /**
     * force chunk load for a square area centred at the
     * given block position. {@code radiusChunks=2} covers a 5×5 chunk
     * (80×80 block) area, sufficient for every existing fixture footprint.
     */
    static void ensureChunkAreaLoaded(net.minecraft.world.WorldServer world,
                                              int centerBlockX, int centerBlockZ,
                                              int radiusChunks) {
        if (world == null) return;
        int ccx = centerBlockX >> 4;
        int ccz = centerBlockZ >> 4;
        for (int dx = -radiusChunks; dx <= radiusChunks; dx++) {
            for (int dz = -radiusChunks; dz <= radiusChunks; dz++) {
                world.getChunkProvider().provideChunk(ccx + dx, ccz + dz);
            }
        }
    }

}