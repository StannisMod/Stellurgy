package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.libvulpes.tile.TilePointer;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.valkyrienskies.mod.common.ships.ship_world.WorldServerShipManager;

/** Reads the actual pointer returned by the substrate's native tile recreation. */
@Mixin(WorldServerShipManager.class)
public abstract class MixinMultiblockRelocationEvents {
    @Redirect(method = "spawnNewShips", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/tileentity/TileEntity;create(Lnet/minecraft/world/World;Lnet/minecraft/nbt/NBTTagCompound;)Lnet/minecraft/tileentity/TileEntity;"))
    private TileEntity copiedPointer(World world, NBTTagCompound tag) {
        TileEntity copied = TileEntity.create(world, tag);
        if (world.isRemote || !(copied instanceof TilePointer)) return copied;
        BlockPos newMaster = ((TilePointer) copied).getMasterPos();
        if (newMaster == null) return copied;
        BlockPos to = copied.getPos();
        com.google.gson.JsonObject record = new com.google.gson.JsonObject();
        record.addProperty("at", to.getX() + "," + to.getY() + "," + to.getZ());
        record.addProperty("newMasterX", newMaster.getX());
        record.addProperty("newMasterY", newMaster.getY());
        record.addProperty("newMasterZ", newMaster.getZ());
        TestTrace.instrumentHere("multiblock_part_relocated");
        String json = record.toString();
        TestTrace.recordServer("multiblock_part_relocated", json.substring(1, json.length() - 1));
        return copied;
    }
}
