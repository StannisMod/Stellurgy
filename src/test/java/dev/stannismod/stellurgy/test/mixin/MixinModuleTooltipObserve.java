package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.libvulpes.inventory.modules.ModuleBase;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.inventory.GuiContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** Records ModuleBase tooltip draws and marks its per-frame renderToolTip hook. */
@Mixin(ModuleBase.class)
public abstract class MixinModuleTooltipObserve {

    @Inject(method = "drawTooltip(Lnet/minecraft/client/gui/inventory/GuiContainer;Ljava/util/List;IIFLnet/minecraft/client/gui/FontRenderer;)V",
            at = @At("HEAD"), require = 1)
    private void stellurgyTest$onDrawTooltip(GuiContainer gui, List<String> textList, int x, int y, float zLevel,
                                             FontRenderer font, CallbackInfo ci) {
        TestTrace.recordHere("module_tooltip_drawn", "\"lines\":" + (textList == null ? 0 : textList.size()));
    }

    @Inject(method = "renderToolTip(IIIIFLnet/minecraft/client/gui/inventory/GuiContainer;Lnet/minecraft/client/gui/FontRenderer;)V",
            at = @At("HEAD"), require = 1)
    private void stellurgyTest$onRenderToolTip(int guiOffsetX, int guiOffsetY, int mouseX, int mouseY, float zLevel,
                                              GuiContainer gui, FontRenderer font, CallbackInfo ci) {
        TestTrace.instrumentHere("module_render_tooltip_hook");
    }
}
