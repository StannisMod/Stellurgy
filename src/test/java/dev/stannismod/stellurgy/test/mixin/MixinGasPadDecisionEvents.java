package dev.stannismod.stellurgy.test.mixin;

@org.spongepowered.asm.mixin.Mixin(dev.stannismod.stellurgy.tile.atmosphere.TileGasChargePad.class)
public abstract class MixinGasPadDecisionEvents extends net.minecraft.tileentity.TileEntity {
    @org.spongepowered.asm.mixin.Unique private com.google.gson.JsonObject stellurgyTest$tankBefore;
    @org.spongepowered.asm.mixin.Unique private java.util.Map<java.util.UUID, com.google.gson.JsonObject> stellurgyTest$playersBefore;
    @org.spongepowered.asm.mixin.Unique private boolean stellurgyTest$eligible;

    @org.spongepowered.asm.mixin.injection.Inject(method = "canPerformFunction", at = @org.spongepowered.asm.mixin.injection.At("HEAD"), require = 1)
    private void stellurgyTest$before(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cir) {
        if (getWorld().isRemote) return;
        stellurgyTest$eligible = false;
        stellurgyTest$tankBefore = stellurgyTest$tank(((dev.stannismod.stellurgy.tile.atmosphere.TileGasChargePad) (Object) this).getTankProperties()[0]);
        stellurgyTest$playersBefore = new java.util.LinkedHashMap<>();
        for (net.minecraft.entity.player.EntityPlayer player : getWorld().playerEntities) {
            if (!stellurgyTest$inObservationVolume(player)) continue;
            stellurgyTest$playersBefore.put(player.getUniqueID(), stellurgyTest$worn(player));
        }
    }

    // The first tank read is after the production throttle. No copied tick-period predicate decides
    // whether the instrument observed a work opportunity (TileGasChargePad#canPerformFunction).
    @org.spongepowered.asm.mixin.injection.Inject(method = "canPerformFunction", at = @org.spongepowered.asm.mixin.injection.At(
            value = "INVOKE", target = "Lnet/minecraftforge/fluids/FluidTank;getFluid()Lnet/minecraftforge/fluids/FluidStack;", ordinal = 0, remap = false), require = 1)
    private void stellurgyTest$eligible(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cir) {
        if (!getWorld().isRemote) stellurgyTest$eligible = true;
    }

    @org.spongepowered.asm.mixin.injection.Inject(method = "canPerformFunction", at = @org.spongepowered.asm.mixin.injection.At("RETURN"), require = 1)
    private void stellurgyTest$after(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cir) {
        if (getWorld().isRemote || !stellurgyTest$eligible) return;
        dev.stannismod.stellurgy.test.trace.TestTrace.instrumentHere("gas_pad_decision");
        for (net.minecraft.entity.player.EntityPlayer player : getWorld().playerEntities) {
            if (!stellurgyTest$inObservationVolume(player)) continue;
            com.google.gson.JsonObject fields = new com.google.gson.JsonObject();
            fields.addProperty("dim", getWorld().provider.getDimension());
            fields.addProperty("x", getPos().getX());
            fields.addProperty("y", getPos().getY());
            fields.addProperty("z", getPos().getZ());
            fields.addProperty("player", player.getName());
            fields.addProperty("inside", player.getEntityBoundingBox().intersects(
                    new net.minecraft.util.math.AxisAlignedBB(getPos(), getPos().add(1, 2, 1))));
            fields.addProperty("accepted", cir.getReturnValue());
            fields.add("tankBefore", stellurgyTest$tankBefore);
            fields.add("tankAfter", stellurgyTest$tank(((dev.stannismod.stellurgy.tile.atmosphere.TileGasChargePad) (Object) this).getTankProperties()[0]));
            fields.add("before", stellurgyTest$playersBefore.get(player.getUniqueID()));
            fields.add("after", stellurgyTest$worn(player));
            String json = fields.toString();
            dev.stannismod.stellurgy.test.trace.TestTrace.record(getWorld(), "gas_pad_evaluated", json.substring(1, json.length() - 1));
        }
    }

    @org.spongepowered.asm.mixin.Unique
    private boolean stellurgyTest$inObservationVolume(net.minecraft.entity.player.EntityPlayer player) {
        // A declared two-block observation halo includes a player who just stepped off. It keeps
        // pads left in distant plots from filling the shared recorder with unrelated opportunities.
        return player.getEntityBoundingBox().intersects(new net.minecraft.util.math.AxisAlignedBB(
                getPos().add(-2, -1, -2), getPos().add(3, 3, 3)));
    }

    @org.spongepowered.asm.mixin.Unique
    private com.google.gson.JsonObject stellurgyTest$tank(net.minecraftforge.fluids.capability.IFluidTankProperties properties) {
        net.minecraftforge.fluids.FluidStack contents = properties.getContents();
        com.google.gson.JsonObject tank = new com.google.gson.JsonObject();
        tank.addProperty("fluid", contents == null ? "none" : contents.getFluid().getName());
        tank.addProperty("amount", contents == null ? 0 : contents.amount);
        tank.addProperty("capacity", properties.getCapacity());
        return tank;
    }

    @org.spongepowered.asm.mixin.Unique
    private com.google.gson.JsonObject stellurgyTest$worn(net.minecraft.entity.player.EntityPlayer player) {
        net.minecraft.item.ItemStack chest = player.getItemStackFromSlot(net.minecraft.inventory.EntityEquipmentSlot.CHEST);
        com.google.gson.JsonObject worn = new com.google.gson.JsonObject();
        worn.addProperty("item", chest.isEmpty() ? "empty" : String.valueOf(chest.getItem().getRegistryName()));
        boolean airPresent = chest.hasTagCompound() && chest.getTagCompound().hasKey("air", 3);
        worn.addProperty("airPresent", airPresent);
        worn.add("air", airPresent ? new com.google.gson.JsonPrimitive(chest.getTagCompound().getInteger("air")) : com.google.gson.JsonNull.INSTANCE);
        com.google.gson.JsonArray enchantments = new com.google.gson.JsonArray();
        net.minecraft.nbt.NBTTagList ench = chest.getEnchantmentTagList();
        for (int index = 0; index < ench.tagCount(); index++) enchantments.add(ench.getCompoundTagAt(index).getShort("id"));
        worn.add("enchantments", enchantments);
        com.google.gson.JsonObject modules = new com.google.gson.JsonObject();
        if (chest.getItem() instanceof dev.stannismod.stellurgy.libvulpes.api.IModularArmor) {
            net.minecraft.inventory.IInventory inventory = ((dev.stannismod.stellurgy.libvulpes.api.IModularArmor) chest.getItem()).loadModuleInventory(chest);
            for (int slot = 0; slot < inventory.getSizeInventory(); slot++) {
                net.minecraft.item.ItemStack module = inventory.getStackInSlot(slot);
                if (module.isEmpty()) continue;
                com.google.gson.JsonObject entry = new com.google.gson.JsonObject();
                entry.addProperty("item", String.valueOf(module.getItem().getRegistryName()));
                net.minecraftforge.fluids.capability.IFluidHandlerItem fluid = module.getCapability(
                        net.minecraftforge.fluids.capability.CapabilityFluidHandler.FLUID_HANDLER_ITEM_CAPABILITY, net.minecraft.util.EnumFacing.UP);
                entry.addProperty("fluidHandler", fluid != null);
                com.google.gson.JsonArray tanks = new com.google.gson.JsonArray();
                if (fluid != null) {
                    for (net.minecraftforge.fluids.capability.IFluidTankProperties properties : fluid.getTankProperties()) tanks.add(stellurgyTest$tank(properties));
                }
                entry.add("tanks", tanks);
                modules.add(String.valueOf(slot), entry);
            }
        }
        worn.add("modules", modules);
        return worn;
    }
}
