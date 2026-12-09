package dev.stannismod.stellurgy.test.mixin;

@org.spongepowered.asm.mixin.Mixin(dev.stannismod.stellurgy.atmosphere.hazard.AtmosphereHazards.class)
public abstract class MixinSuitProtectionDecisionEvents {
    @org.spongepowered.asm.mixin.Shadow
    private static boolean protects(dev.stannismod.stellurgy.atmosphere.hazard.HazardExposure exposure,
            net.minecraft.entity.EntityLivingBase entity, net.minecraft.inventory.EntityEquipmentSlot slot, boolean commit) {
        throw new AssertionError("mixin shadow");
    }

    // The production invocation is performed once. Reading its result here preserves the short
    // circuit and observes a refused chest as well as a paid or free protection opportunity.
    @org.spongepowered.asm.mixin.injection.Redirect(method = "immune", at = @org.spongepowered.asm.mixin.injection.At(
            value = "INVOKE", target = "Ldev/stannismod/stellurgy/atmosphere/hazard/AtmosphereHazards;protects(Ldev/stannismod/stellurgy/atmosphere/hazard/HazardExposure;Lnet/minecraft/entity/EntityLivingBase;Lnet/minecraft/inventory/EntityEquipmentSlot;Z)Z"), require = 1)
    private static boolean stellurgyTest$protected(dev.stannismod.stellurgy.atmosphere.hazard.HazardExposure exposure,
            net.minecraft.entity.EntityLivingBase entity, net.minecraft.inventory.EntityEquipmentSlot slot, boolean commit) {
        boolean observe = slot == net.minecraft.inventory.EntityEquipmentSlot.CHEST && !entity.world.isRemote;
        net.minecraft.item.ItemStack chest = entity.getItemStackFromSlot(slot);
        dev.stannismod.stellurgy.api.armor.IFillableArmor fillable = observe && chest.getItem() instanceof dev.stannismod.stellurgy.api.armor.IFillableArmor
                ? (dev.stannismod.stellurgy.api.armor.IFillableArmor) chest.getItem() : null;
        Integer before = fillable == null ? null : fillable.getAirRemaining(chest);
        boolean result = protects(exposure, entity, slot, commit);
        if (!observe) return result;
        com.google.gson.JsonObject fields = new com.google.gson.JsonObject();
        fields.addProperty("who", entity.getName());
        fields.addProperty("dim", entity.world.provider.getDimension());
        fields.addProperty("item", String.valueOf(chest.getItem().getRegistryName()));
        fields.addProperty("commit", commit);
        fields.addProperty("needsSuppliedOxygen", exposure.needsSuppliedOxygen());
        fields.addProperty("protected", result);
        fields.add("airBefore", before == null ? com.google.gson.JsonNull.INSTANCE : new com.google.gson.JsonPrimitive(before));
        fields.add("airAfter", fillable == null ? com.google.gson.JsonNull.INSTANCE : new com.google.gson.JsonPrimitive(fillable.getAirRemaining(chest)));
        com.google.gson.JsonArray hazards = new com.google.gson.JsonArray();
        for (dev.stannismod.stellurgy.api.atmosphere.AtmosphereHazard hazard : exposure.hazards()) hazards.add(hazard.name());
        fields.add("hazards", hazards);
        String json = fields.toString();
        dev.stannismod.stellurgy.test.trace.TestTrace.instrument(entity, "suit_protection_decision");
        dev.stannismod.stellurgy.test.trace.TestTrace.record(entity, "suit_chest_evaluated", json.substring(1, json.length() - 1));
        return result;
    }
}
