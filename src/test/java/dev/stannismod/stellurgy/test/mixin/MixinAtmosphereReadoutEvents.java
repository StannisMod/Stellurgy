package dev.stannismod.stellurgy.test.mixin;

@org.spongepowered.asm.mixin.Mixin(dev.stannismod.stellurgy.network.PacketAtmSync.class)
public abstract class MixinAtmosphereReadoutEvents {
    @org.spongepowered.asm.mixin.injection.Inject(method = "executeClient", at = @org.spongepowered.asm.mixin.injection.At("RETURN"), require = 1)
    private void stellurgyTest$accepted(net.minecraft.entity.player.EntityPlayer player,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        dev.stannismod.stellurgy.atmosphere.AtmosphereSummary summary =
                dev.stannismod.stellurgy.client.ClientAtmosphere.of(player.world).summary();
        com.google.gson.JsonObject fields = new com.google.gson.JsonObject();
        fields.addProperty("who", player.getName());
        fields.addProperty("dim", player.world.provider.getDimension());
        fields.addProperty("pressure", summary.pressureCentiAtm());
        fields.addProperty("breathable", summary.breathable());
        fields.addProperty("warning", summary.warningKey());
        com.google.gson.JsonArray holding = new com.google.gson.JsonArray();
        for (String assertion : summary.assertions()) holding.add(assertion);
        fields.add("holds", holding);
        String json = fields.toString();
        dev.stannismod.stellurgy.test.trace.TestTrace.instrumentHere("atmosphere_readout");
        dev.stannismod.stellurgy.test.trace.TestTrace.record(player, "client_atmosphere_accepted", json.substring(1, json.length() - 1));
    }
}
