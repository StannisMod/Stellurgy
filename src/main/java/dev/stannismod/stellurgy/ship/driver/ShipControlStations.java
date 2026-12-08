package dev.stannismod.stellurgy.ship.driver;

import dev.stannismod.stellurgy.integration.vs.VSIntegration;
import dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer;
import dev.stannismod.stellurgy.tile.TilePilotSeat;
import dev.stannismod.stellurgy.tile.multiblock.TileShipAiCore;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagLong;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;

import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;

/** The flight computer owns its physical control links; placement scans once, ticks use offsets. */
public final class ShipControlStations {
    private final TileAdvancedFlightComputer computer;
    private final Set<BlockPos> offsets = new LinkedHashSet<>();

    public ShipControlStations(TileAdvancedFlightComputer computer) {
        this.computer = computer;
    }

    public void register(BlockPos station) {
        if (offsets.add(station.subtract(computer.getPos()))) computer.markDirty();
    }

    public void remove(BlockPos station) {
        if (offsets.remove(station.subtract(computer.getPos()))) computer.markDirty();
    }

    /** Unknown unloaded hardware is a refusal, not proof of an empty control slot. */
    public Optional<String> refusalFor(BlockPos station) {
        World world = computer.getWorld();
        for (BlockPos offset : offsets) {
            BlockPos candidate = computer.getPos().add(offset);
            if (candidate.equals(station)) continue;
            if (!world.isBlockLoaded(candidate)) return Optional.of("msg.shipdriver.unobserved");
            TileEntity tile = world.getTileEntity(candidate);
            if (tile instanceof TilePilotSeat
                    || tile instanceof TileShipAiCore && ((TileShipAiCore) tile).hasStationPower()) {
                return Optional.of("msg.shipdriver.occupied");
            }
        }
        return Optional.empty();
    }

    public void write(NBTTagCompound tag) {
        NBTTagList list = new NBTTagList();
        for (BlockPos offset : offsets) list.appendTag(new NBTTagLong(offset.toLong()));
        tag.setTag("driverStations", list);
    }

    public void read(NBTTagCompound tag) {
        offsets.clear();
        NBTTagList list = tag.getTagList("driverStations", 4);
        for (int i = 0; i < list.tagCount(); i++) {
            offsets.add(BlockPos.fromLong(((NBTTagLong) list.get(i)).getLong()));
        }
    }

    /** Resolve only a live component and its computer in the SAME physical ship. */
    public static TileAdvancedFlightComputer resolve(World world, BlockPos component, BlockPos linked) {
        if (world == null || world.isRemote || linked == null
                || net.minecraftforge.common.DimensionManager.getWorld(world.provider.getDimension()) != world
                || !world.isBlockLoaded(component) || !world.isBlockLoaded(linked)) return null;
        String ship = VSIntegration.shipIdOfBlock(world, component);
        if (ship == null || !ship.equals(VSIntegration.shipIdOfBlock(world, linked))) return null;
        TileEntity tile = world.getTileEntity(linked);
        return tile instanceof TileAdvancedFlightComputer && !tile.isInvalid()
                ? (TileAdvancedFlightComputer) tile : null;
    }

    /** Placement is an infrequent hardware edit, so it may enumerate the ship's own loaded tiles. */
    public static void placed(World world, BlockPos position, EntityLivingBase placer) {
        if (!(world instanceof WorldServer)) return;
        String ship = VSIntegration.shipIdOfBlock(world, position);
        if (ship == null) return;
        TileEntity placed = world.getTileEntity(position);
        TileAdvancedFlightComputer existing = null;
        java.util.List<TileEntity> own = new java.util.ArrayList<>();
        for (TileEntity tile : new java.util.ArrayList<>(world.loadedTileEntityList)) {
            if (tile.isInvalid() || tile == placed || !ship.equals(VSIntegration.shipIdOfBlock(world, tile.getPos()))) continue;
            own.add(tile);
            if (tile instanceof TileAdvancedFlightComputer) existing = (TileAdvancedFlightComputer) tile;
        }
        if (placed instanceof TileAdvancedFlightComputer) {
            if (existing != null) {
                refuse(world, position, placer, "msg.shipdriver.computerOccupied");
                return;
            }
            TileAdvancedFlightComputer fresh = (TileAdvancedFlightComputer) placed;
            fresh.adoptExistingHullIdentity();
            for (TileEntity tile : own) {
                if (tile instanceof FlightComputerLinked) {
                    ((FlightComputerLinked) tile).linkToFlightComputer(position);
                }
            }
            fresh.markDirty();
        } else if (placed instanceof FlightComputerLinked) {
            if (placed instanceof TilePilotSeat) {
                for (TileEntity tile : own) {
                    if (tile instanceof TilePilotSeat
                            || tile instanceof TileShipAiCore && ((TileShipAiCore) tile).hasStationPower()) {
                        refuse(world, position, placer, "msg.shipdriver.occupied");
                        return;
                    }
                }
            }
            if (existing != null) ((FlightComputerLinked) placed).linkToFlightComputer(existing.getPos());
        }
    }

    private static void refuse(World world, BlockPos position, EntityLivingBase placer, String key) {
        world.destroyBlock(position, true);
        if (placer instanceof EntityPlayer) ((EntityPlayer) placer).sendStatusMessage(new TextComponentTranslation(key), true);
    }
}
