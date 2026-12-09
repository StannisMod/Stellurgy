package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.client.ShipFrameCamera;
import dev.stannismod.stellurgy.test.trace.FieldHostDataWindow;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ShipFrameCamera.class, remap = false)
public abstract class MixinFieldHostDataInput {
    @Inject(method = "modelRotationFor", at = @At("HEAD"), require = 1)
    private static void stellurgyTest$beginFieldRead(EntityLivingBase entity, float partialTicks,
            CallbackInfoReturnable<double[]> cir) {
        TestTrace.instrumentHere("field_host_data_begin");
        FieldHostDataWindow.begin(entity);
    }

    @Inject(method = "fieldHostShipId", at = @At("RETURN"), require = 1)
    private static void stellurgyTest$selectedHost(Entity entity, CallbackInfoReturnable<String> cir) {
        TestTrace.instrumentHere("field_host_data_selected");
        FieldHostDataWindow.selected(entity, cir.getReturnValue());
    }

    @Inject(method = "modelRotationFor", at = @At("RETURN"), require = 1)
    private static void stellurgyTest$completeModel(EntityLivingBase entity, float partialTicks,
            CallbackInfoReturnable<double[]> cir) {
        TestTrace.instrumentHere("field_host_data_model");
        FieldHostDataWindow.model(entity, cir.getReturnValue());
    }
}
