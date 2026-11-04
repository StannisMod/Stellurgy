package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.client.settings.KeyBinding;
import net.minecraftforge.client.settings.KeyBindingMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The binding Forge actually selected for a key edge, without evaluating a context a second time. */
@Mixin(value = KeyBindingMap.class, remap = false)
public abstract class MixinKeyBindingSelectionEvents {
    @Inject(method = "lookupActive", at = @At("RETURN"), require = 1, remap = false)
    private void stellurgyTest$bindingSelected(int keyCode, CallbackInfoReturnable<KeyBinding> cir) {
        TestTrace.instrumentHere("key_binding_selection_events");
        KeyBinding binding = cir.getReturnValue();
        TestTrace.recordHere("client_binding_selected", "\"keyCode\":" + keyCode + ",\"binding\":\""
                + TestTrace.json(binding == null ? "" : binding.getKeyDescription()) + "\"");
    }
}
