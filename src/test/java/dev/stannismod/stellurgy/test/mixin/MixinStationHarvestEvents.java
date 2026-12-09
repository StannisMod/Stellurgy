package dev.stannismod.stellurgy.test.mixin;

@org.spongepowered.asm.mixin.Mixin(value = dev.stannismod.stellurgy.entity.EntityStationDeployedRocket.class, remap = false)
public abstract class MixinStationHarvestEvents {
    @org.spongepowered.asm.mixin.Shadow private short gasId;
    @org.spongepowered.asm.mixin.Shadow private dev.stannismod.stellurgy.libvulpes.inventory.modules.ModuleText atmText;

    @org.spongepowered.asm.mixin.injection.Inject(method = "offeredGases", at = @org.spongepowered.asm.mixin.injection.At("RETURN"), require = 1)
    private void stellurgyTest$offer(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<java.util.List<dev.stannismod.stellurgy.atmosphere.gas.Gas>> cir) {
        dev.stannismod.stellurgy.entity.EntityStationDeployedRocket rocket = (dev.stannismod.stellurgy.entity.EntityStationDeployedRocket) (Object) this;
        dev.stannismod.stellurgy.dimension.DimensionProperties body = dev.stannismod.stellurgy.dimension.DimensionManager.getEffectiveDimId(rocket.world, rocket.getPosition());
        com.google.gson.JsonObject sample = new com.google.gson.JsonObject();
        sample.addProperty("entity", rocket.getEntityId()); sample.addProperty("bodyDim", body == null ? null : body.getId());
        com.google.gson.JsonObject pressures = new com.google.gson.JsonObject(), resources = new com.google.gson.JsonObject();
        for (dev.stannismod.stellurgy.atmosphere.gas.Gas gas : dev.stannismod.stellurgy.atmosphere.gas.GasRegistry.all()) {
            pressures.addProperty(gas.name(), body == null ? null : body.getAir().partialPressure(gas));
            resources.addProperty(gas.name(), gas.fluid() == null ? null : gas.fluid().getName());
        }
        com.google.gson.JsonArray offered = new com.google.gson.JsonArray();
        for (dev.stannismod.stellurgy.atmosphere.gas.Gas gas : cir.getReturnValue()) offered.add(gas.name());
        sample.add("pressures", pressures); sample.add("resources", resources); sample.add("offered", offered);
        String json = sample.toString();
        dev.stannismod.stellurgy.test.trace.TestTrace.record(rocket, "gas_menu_offer", json.substring(1, json.length() - 1));
    }

    @org.spongepowered.asm.mixin.injection.Inject(method = "getModules", at = @org.spongepowered.asm.mixin.injection.At("RETURN"), require = 1)
    private void stellurgyTest$menu(int id, net.minecraft.entity.player.EntityPlayer player,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<java.util.List<dev.stannismod.stellurgy.libvulpes.inventory.modules.ModuleBase>> cir) {
        com.google.gson.JsonObject sample = new com.google.gson.JsonObject();
        sample.addProperty("entity", ((net.minecraft.entity.Entity) (Object) this).getEntityId());
        sample.addProperty("index", gasId); sample.addProperty("text", atmText.getText());
        String json = sample.toString();
        dev.stannismod.stellurgy.test.trace.TestTrace.record((net.minecraft.entity.Entity) (Object) this, "gas_menu_built", json.substring(1, json.length() - 1));
    }
    @org.spongepowered.asm.mixin.injection.Inject(method = "onUpdate", at = @org.spongepowered.asm.mixin.injection.At("HEAD"), require = 1)
    private void stellurgyTest$begin(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        dev.stannismod.stellurgy.test.trace.GasHarvestWindow.begin((dev.stannismod.stellurgy.entity.EntityStationDeployedRocket) (Object) this);
    }
    @org.spongepowered.asm.mixin.injection.Inject(method = "onUpdate", at = @org.spongepowered.asm.mixin.injection.At("RETURN"), require = 1)
    private void stellurgyTest$completed(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        dev.stannismod.stellurgy.test.trace.GasHarvestWindow.completed((dev.stannismod.stellurgy.entity.EntityStationDeployedRocket) (Object) this);
    }
    @org.spongepowered.asm.mixin.injection.Redirect(method = "onOrbitReached", at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
            target = "Ldev/stannismod/stellurgy/mission/GasHarvest;missionSeconds(JIIJ)J"), require = 1)
    private long stellurgyTest$timed(long plannedMb, int capacityMb, int intakePower, long pressure) {
        long seconds = dev.stannismod.stellurgy.mission.GasHarvest.missionSeconds(plannedMb, capacityMb, intakePower, pressure);
        dev.stannismod.stellurgy.test.trace.GasHarvestWindow.timed((dev.stannismod.stellurgy.entity.EntityStationDeployedRocket) (Object) this,
                plannedMb, capacityMb, intakePower, pressure, seconds);
        return seconds;
    }
}
