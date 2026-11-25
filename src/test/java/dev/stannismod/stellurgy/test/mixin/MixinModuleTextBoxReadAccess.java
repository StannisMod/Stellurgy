package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.libvulpes.inventory.modules.ModuleTextBox;
import net.minecraft.client.gui.GuiTextField;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Read the actual widget bounds; input still travels through Minecraft's keyboard/mouse pipeline.
 */
@Mixin(value = ModuleTextBox.class, remap = false)
public interface MixinModuleTextBoxReadAccess {
    @Accessor("textBox")
    GuiTextField stellurgyTest$textBox();
}
