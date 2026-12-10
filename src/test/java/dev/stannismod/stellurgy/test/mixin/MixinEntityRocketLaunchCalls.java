package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.entity.EntityRocket;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.network.datasync.DataParameter;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * {@code rocket_launch_called} — {@code EntityRocket#launch} was ENTERED, whoever called it and
 * whatever it then decided.
 *
 * <p>Taken at the HEAD of the method, before its own re-guard ({@code if (isInFlight()) return}) and
 * before any refusal, so a call the method then turns away is recorded as well: the record counts
 * CALLS, which is what the countdown's "fires once" is a statement about. {@code e} is the rocket,
 * {@code counter} the launch countdown's value as the method is entered (the data-watcher entry the
 * countdown reads), {@code inFlight} the rocket's flag at entry, {@code remote} the world's side — the
 * method returns at once on a client, and that call is recorded too.</p>
 *
 * <p>SILENT about what the call decided (the launch event, an error, the flight flag — other records
 * say those) and about a subclass that overrides {@code launch} without calling it.</p>
 */
@Mixin(EntityRocket.class)
public abstract class MixinEntityRocketLaunchCalls {

    private static final String INSTRUMENT = "rocket_launch_calls";

    /** The countdown's data-watcher entry, read (never written) at the method's entry. */
    @Shadow
    @Final
    private static DataParameter<Integer> LAUNCH_COUNTER;

    @Shadow private String errorStr;
    @Shadow private long lastErrorTime;
    @Shadow protected int destinationDimId;

    @Inject(method = "launch", at = @At("HEAD"), require = 1)
    private void stellurgyTest$launchEntered(CallbackInfo ci) {
        EntityRocket self = (EntityRocket) (Object) this;
        TestTrace.instrument(self, INSTRUMENT);
        if (self.world == null) {
            return;
        }
        TestTrace.record(self, "rocket_launch_called", "\"e\":" + self.getEntityId()
                + ",\"counter\":" + self.getDataManager().get(LAUNCH_COUNTER)
                + ",\"inFlight\":" + self.isInFlight()
                + ",\"remote\":" + self.world.isRemote);
        stellurgyTest$controlState("launch", "enter");
    }

    @Inject(method = "launch", at = @At("RETURN"), require = 1)
    private void stellurgyTest$launchReturned(CallbackInfo ci) {
        stellurgyTest$controlState("launch", "return");
    }

    @Inject(method = "toggleRCS", at = @At("HEAD"), require = 1)
    private void stellurgyTest$noticeEntered(CallbackInfo ci) {
        stellurgyTest$controlState("deprecated_rcs", "enter");
    }

    @Inject(method = "toggleRCS", at = @At("RETURN"), require = 1)
    private void stellurgyTest$noticeReturned(CallbackInfo ci) {
        stellurgyTest$controlState("deprecated_rcs", "return");
    }

    @org.spongepowered.asm.mixin.injection.Redirect(method = "messagePilot", require = 1,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/entity/player/EntityPlayerMP;sendMessage(Lnet/minecraft/util/text/ITextComponent;)V"))
    private void stellurgyTest$messageSent(net.minecraft.entity.player.EntityPlayerMP recipient,
            net.minecraft.util.text.ITextComponent message) {
        recipient.sendMessage(message);
        EntityRocket self = (EntityRocket) (Object) this;
        TestTrace.instrument(self, "rocket_pilot_message_sent");
        com.google.gson.JsonObject frame = new com.google.gson.JsonObject();
        frame.addProperty("e", self.getEntityId());
        frame.addProperty("recipient", recipient.getEntityId());
        frame.addProperty("translation", message instanceof net.minecraft.util.text.TextComponentTranslation);
        if (message instanceof net.minecraft.util.text.TextComponentTranslation)
            frame.addProperty("key", ((net.minecraft.util.text.TextComponentTranslation) message).getKey());
        else frame.add("key", com.google.gson.JsonNull.INSTANCE);
        String payload = frame.toString();
        TestTrace.record(self, "rocket_pilot_message_sent", payload.substring(1, payload.length() - 1));
    }

    @org.spongepowered.asm.mixin.Unique
    private void stellurgyTest$controlState(String operation, String phase) {
        EntityRocket self = (EntityRocket) (Object) this;
        TestTrace.instrument(self, "rocket_control_" + operation + "_" + phase);
        com.google.gson.JsonObject state = new com.google.gson.JsonObject();
        state.addProperty("inFlight", self.isInFlight());
        state.addProperty("inOrbit", self.isInOrbit());
        state.addProperty("inSpaceFlight", self.getInSpaceFlight());
        state.addProperty("rcs", self.getRCS());
        state.addProperty("mode", self.getFlightMode().name());
        state.addProperty("counter", self.getDataManager().get(LAUNCH_COUNTER));
        state.addProperty("destination", destinationDimId);
        state.addProperty("error", errorStr);
        state.addProperty("errorAtTick", lastErrorTime);
        state.addProperty("x", self.posX);
        state.addProperty("y", self.posY);
        state.addProperty("z", self.posZ);
        state.addProperty("vx", self.motionX);
        state.addProperty("vy", self.motionY);
        state.addProperty("vz", self.motionZ);
        com.google.gson.JsonObject fuel = new com.google.gson.JsonObject();
        for (dev.stannismod.stellurgy.api.fuel.FuelRegistry.FuelType type : dev.stannismod.stellurgy.api.fuel.FuelRegistry.FuelType.values())
            fuel.addProperty(type.name(), self.getFuelAmount(type));
        state.add("fuel", fuel);
        com.google.gson.JsonObject frame = new com.google.gson.JsonObject();
        frame.addProperty("e", self.getEntityId());
        frame.addProperty("operation", operation);
        frame.addProperty("phase", phase);
        frame.add("state", state);
        String payload = frame.toString();
        TestTrace.record(self, "rocket_control_state", payload.substring(1, payload.length() - 1));
    }
}
