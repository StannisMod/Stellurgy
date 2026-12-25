package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** Records vanilla item tooltips and hover-text boxes drawn by a GuiScreen. */
@Mixin(GuiScreen.class)
public abstract class MixinGuiScreenTooltipObserve {

    @Inject(method = "renderToolTip(Lnet/minecraft/item/ItemStack;II)V", at = @At("HEAD"), require = 1)
    private void stellurgyTest$onRenderToolTip(ItemStack stack, int x, int y, CallbackInfo ci) {
        String item = stack == null || stack.isEmpty() || stack.getItem().getRegistryName() == null
                ? "" : stack.getItem().getRegistryName().toString();
        int count = stack == null || stack.isEmpty() ? 0 : stack.getCount();
        TestTrace.recordHere("item_tooltip_drawn", "\"item\":\"" + item + "\",\"count\":" + count);
    }

    @Inject(method = "drawHoveringText(Ljava/util/List;IILnet/minecraft/client/gui/FontRenderer;)V",
            at = @At("HEAD"), require = 1)
    private void stellurgyTest$onDrawHoveringText(List<String> textLines, int x, int y, FontRenderer font,
                                                 CallbackInfo ci) {
        TestTrace.recordHere("hover_text_drawn", "\"lines\":" + (textLines == null ? 0 : textLines.size()));
    }
}
