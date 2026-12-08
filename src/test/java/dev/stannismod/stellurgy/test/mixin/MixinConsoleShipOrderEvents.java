package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.ship.decision.DecisionProcess;
import dev.stannismod.stellurgy.ship.driver.ConsoleShipOrder;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.tile.weapon.TileWeaponConsole;
import net.minecraft.entity.player.EntityPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Observes the result of the real console packet; never supplies or changes an order. */
@Mixin(TileWeaponConsole.class)
public abstract class MixinConsoleShipOrderEvents {
    @Inject(method = "issueShipOrder", at = @At("RETURN"))
    private void admitted(EntityPlayer player, ConsoleShipOrder order, String key, double range, long age,
                          CallbackInfoReturnable<DecisionProcess.Admission> callback) {
        TestTrace.instrumentHere("console_ship_order_admission");
        com.google.gson.JsonObject record = new com.google.gson.JsonObject();
        record.addProperty("order", order.name());
        record.addProperty("contact", key);
        callback.getReturnValue().outcomes.forEach((command, outcome) -> record.addProperty(command.name(), outcome.name()));
        String json = record.toString();
        TestTrace.recordServer("console_ship_order_admitted", json.substring(1, json.length() - 1));
    }
}
