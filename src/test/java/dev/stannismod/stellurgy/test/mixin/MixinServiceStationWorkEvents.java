package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.api.EntityRocketBase;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.tile.TileBrokenPart;
import dev.stannismod.stellurgy.tile.infrastructure.TileRocketServiceStation;
import net.minecraft.tileentity.TileEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(TileRocketServiceStation.class)
public abstract class MixinServiceStationWorkEvents extends TileEntity {
    @Shadow EntityRocketBase linkedRocket;
    @Shadow List<TileBrokenPart> partsToRepair;
    @Unique private int[] stellurgyTest$before;
    @Unique private int stellurgyTest$queueBefore;

    @Inject(method = "performFunction", at = @At("HEAD"), require = 1)
    private void stellurgyTest$beforeWork(CallbackInfo ci) {
        if (getWorld().isRemote) return;
        net.minecraftforge.items.IItemHandler inventory = ((TileRocketServiceStation) (Object) this).getRepairInventory();
        stellurgyTest$before = new int[inventory.getSlots()];
        for (int slot = 0; slot < inventory.getSlots(); slot++) stellurgyTest$before[slot] = inventory.getStackInSlot(slot).getCount();
        stellurgyTest$queueBefore = partsToRepair.size();
    }

    @Inject(method = "performFunction", at = @At("RETURN"), require = 1)
    private void stellurgyTest$afterWork(CallbackInfo ci) {
        if (getWorld().isRemote) return;
        net.minecraftforge.items.IItemHandler inventory = ((TileRocketServiceStation) (Object) this).getRepairInventory();
        StringBuilder fields = new StringBuilder(stellurgyTest$address())
                .append(",\"queueBefore\":").append(stellurgyTest$queueBefore)
                .append(",\"queueAfter\":").append(partsToRepair.size());
        for (int slot = 0; slot < inventory.getSlots(); slot++) {
            fields.append(",\"input").append(slot).append("\":").append(stellurgyTest$before[slot]);
            fields.append(",\"output").append(slot).append("\":").append(inventory.getStackInSlot(slot).getCount());
        }
        TestTrace.instrumentHere("service_station_work");
        TestTrace.recordHere("service_work_completed", fields.toString());
    }

    @Unique private String stellurgyTest$address() {
        return "\"dim\":" + getWorld().provider.getDimension() + ",\"x\":" + getPos().getX()
                + ",\"y\":" + getPos().getY() + ",\"z\":" + getPos().getZ()
                + ",\"worldTick\":" + getWorld().getTotalWorldTime()
                + ",\"rocket\":" + (linkedRocket == null ? -1 : linkedRocket.getEntityId());
    }
}
