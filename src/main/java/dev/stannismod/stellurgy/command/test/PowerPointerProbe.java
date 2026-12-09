package dev.stannismod.stellurgy.command.test;

import dev.stannismod.stellurgy.libvulpes.tile.TilePointer;
import dev.stannismod.stellurgy.libvulpes.tile.energy.TileForgePowerInput;
import dev.stannismod.stellurgy.libvulpes.tile.energy.TilePlugBase;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.lang.reflect.Field;
import java.util.LinkedHashMap;
import java.util.Map;

/** Mechanics on real power ports and their pointer; observation never resolves the pointer. */
final class PowerPointerProbe {
    static Map<String, Object> execute(net.minecraft.server.MinecraftServer server, String[] args)
            throws ReflectiveOperationException {
        Map<String, Object> result = new LinkedHashMap<>();
        if (args.length == 1 && "plug-construct".equals(args[0])) {
            result.put("capacityRf", new TileForgePowerInput().getMaxEnergyStored());
        } else {
            if (args.length < 5) throw new IllegalArgumentException("port verb needs dim x y z");
            World world = server.getWorld(Integer.parseInt(args[1]));
            BlockPos pos = new BlockPos(Integer.parseInt(args[2]), Integer.parseInt(args[3]), Integer.parseInt(args[4]));
            TileEntity tile = world == null ? null : world.getTileEntity(pos);
            if (!(tile instanceof TilePlugBase)) throw new IllegalArgumentException("no power port at this address");
            TilePlugBase plug = (TilePlugBase) tile;
            if ("plug-tier".equals(args[0]) && args.length == 6) {
                plug.setTeir(Integer.parseInt(args[5]));
                plug.markDirty();
            } else if ("plug-capacity".equals(args[0]) && args.length == 6) {
                plug.setMaxEnergyStored(Integer.parseInt(args[5]));
                plug.markDirty();
            } else if ("pointer-bind".equals(args[0]) && args.length == 8) {
                plug.setMasterBlock(new BlockPos(Integer.parseInt(args[5]), Integer.parseInt(args[6]), Integer.parseInt(args[7])));
                plug.markDirty();
            } else if ("pointer-resolve".equals(args[0]) && args.length == 5) {
                TileEntity resolved = plug.getMasterBlock();
                result.put("resolved", resolved != null);
                result.put("resolvedCurrent", resolved != null && resolved == world.getTileEntity(plug.getMasterPos()));
            } else if ("pointer-read-update".equals(args[0]) && args.length == 5) {
                plug.handleUpdateTag(plug.getUpdateTag());
            } else if (!("plug-info".equals(args[0]) || "pointer-info".equals(args[0])) || args.length != 5) {
                throw new IllegalArgumentException("unknown power port verb or argument count");
            }
            result.put("capacityRf", plug.getMaxEnergyStored());
            result.put("storedRf", plug.getUniversalEnergyStored());
            result.put("ownNbt", plug.writeToNBT(new NBTTagCompound()).toString());
            result.put("hasMaster", plug.hasMaster());
            if (plug.getMasterPos() != null) {
                BlockPos master = plug.getMasterPos();
                result.put("masterPos", new int[]{master.getX(), master.getY(), master.getZ()});
                TileEntity actual = world.getTileEntity(master);
                result.put("masterPresent", actual != null);
                if (actual != null) result.put("masterNbt", actual.writeToNBT(new NBTTagCompound()).toString());
            }
            Field cached = TilePointer.class.getDeclaredField("masterBlock");
            cached.setAccessible(true);
            TileEntity value = (TileEntity) cached.get(plug);
            result.put("cached", value != null);
            if (value != null) result.put("cachedInvalid", value.isInvalid());
        }
        result.put("ok", true);
        return result;
    }
}
