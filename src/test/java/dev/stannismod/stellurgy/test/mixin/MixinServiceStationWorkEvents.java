package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.api.EntityRocketBase;
import dev.stannismod.stellurgy.api.StellurgyConfiguration;
import dev.stannismod.stellurgy.libvulpes.interfaces.IRecipe;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.tile.TileBrokenPart;
import dev.stannismod.stellurgy.tile.infrastructure.TileRocketServiceStation;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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

    @Inject(method = "findRepairRecipe", at = @At("RETURN"), require = 1)
    private void stellurgyTest$recipe(ItemStack worn, CallbackInfoReturnable<IRecipe> cir) {
        if (getWorld().isRemote) return;
        IRecipe recipe = cir.getReturnValue();
        List<List<Map<String, Object>>> inputs = new ArrayList<>();
        if (recipe != null) {
            for (List<ItemStack> slot : recipe.getIngredients()) {
                List<Map<String, Object>> variants = new ArrayList<>();
                for (ItemStack stack : slot) {
                    Map<String, Object> variant = new LinkedHashMap<>();
                    variant.put("item", String.valueOf(stack.getItem().getRegistryName()));
                    variant.put("meta", stack.getMetadata());
                    variant.put("count", stack.getCount());
                    variants.add(variant);
                }
                inputs.add(variants);
            }
        }
        TestTrace.instrumentHere("service_station_work");
        TestTrace.recordHere("service_recipe_selected", stellurgyTest$address()
                + ",\"found\":" + (recipe != null)
                + ",\"wornItem\":\"" + worn.getItem().getRegistryName() + "\",\"wornMeta\":" + worn.getMetadata()
                + ",\"multiplier\":" + StellurgyConfiguration.getCurrentConfig().serviceStationStandaloneRepairMultiplier
                + ",\"inputs\":" + new com.google.gson.Gson().toJson(inputs));
    }

    @Unique private String stellurgyTest$address() {
        return "\"dim\":" + getWorld().provider.getDimension() + ",\"x\":" + getPos().getX()
                + ",\"y\":" + getPos().getY() + ",\"z\":" + getPos().getZ()
                + ",\"worldTick\":" + getWorld().getTotalWorldTime()
                + ",\"rocket\":" + (linkedRocket == null ? -1 : linkedRocket.getEntityId());
    }
}
