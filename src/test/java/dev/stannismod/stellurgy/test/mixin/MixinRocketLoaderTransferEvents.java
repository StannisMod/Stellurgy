package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.entity.EntityRocket;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.tile.infrastructure.TileRocketLoader;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TileRocketLoader.class)
public abstract class MixinRocketLoaderTransferEvents extends TileEntity {
    @Shadow EntityRocket rocket;
    @Shadow protected int transferCooldown;
    @Unique private int stellurgyTest$ownBefore;
    @Unique private int stellurgyTest$rocketBefore;
    @Unique private int stellurgyTest$cooldownBefore;

    @Inject(method = "update", at = @At("HEAD"), require = 1)
    private void stellurgyTest$before(CallbackInfo ci) {
        if (getWorld().isRemote || rocket == null) return;
        stellurgyTest$ownBefore = stellurgyTest$count((IInventory) this);
        stellurgyTest$rocketBefore = stellurgyTest$rocketItems();
        stellurgyTest$cooldownBefore = transferCooldown;
    }

    @Redirect(method = "update", at = @At(value = "INVOKE", remap = false,
            target = "Lnet/minecraftforge/items/ItemHandlerHelper;insertItem(Lnet/minecraftforge/items/IItemHandler;Lnet/minecraft/item/ItemStack;Z)Lnet/minecraft/item/ItemStack;"), require = 1)
    private ItemStack stellurgyTest$insert(IItemHandler handler, ItemStack offered, boolean simulate) {
        int count = offered.getCount();
        ItemStack remainder = ItemHandlerHelper.insertItem(handler, offered, simulate);
        if (!getWorld().isRemote) {
            TestTrace.instrumentHere("rocket_loader_transfers");
            TestTrace.recordHere("rocket_loader_insert", stellurgyTest$address()
                    + ",\"simulate\":" + simulate + ",\"offered\":" + count
                    + ",\"remainder\":" + remainder.getCount());
        }
        return remainder;
    }

    @Inject(method = "update", at = @At("RETURN"), require = 1)
    private void stellurgyTest$after(CallbackInfo ci) {
        if (getWorld().isRemote || rocket == null) return;
        TileEntity liveSource = getWorld().getTileEntity(getPos());
        TestTrace.instrumentHere("rocket_loader_transfers");
        TestTrace.recordHere("rocket_loader_update", stellurgyTest$address()
                + ",\"cooldownBefore\":" + stellurgyTest$cooldownBefore
                + ",\"ownBefore\":" + stellurgyTest$ownBefore
                + ",\"sourcePresent\":" + (liveSource instanceof IInventory)
                + (liveSource instanceof IInventory ? ",\"ownAfter\":" + stellurgyTest$count((IInventory) liveSource) : "")
                + ",\"rocketBefore\":" + stellurgyTest$rocketBefore + ",\"rocketAfter\":" + stellurgyTest$rocketItems());
    }

    @Unique private String stellurgyTest$address() {
        return "\"dim\":" + getWorld().provider.getDimension() + ",\"x\":" + getPos().getX()
                + ",\"y\":" + getPos().getY() + ",\"z\":" + getPos().getZ()
                + ",\"worldTick\":" + getWorld().getTotalWorldTime() + ",\"rocket\":" + rocket.getEntityId();
    }

    @Unique private int stellurgyTest$rocketItems() {
        int count = 0;
        for (TileEntity tile : rocket.storage.getInventoryTiles()) {
            if (tile instanceof IInventory) count += stellurgyTest$count((IInventory) tile);
        }
        return count;
    }

    @Unique private int stellurgyTest$count(IInventory inventory) {
        int count = 0;
        for (int slot = 0; slot < inventory.getSizeInventory(); slot++) count += inventory.getStackInSlot(slot).getCount();
        return count;
    }
}
