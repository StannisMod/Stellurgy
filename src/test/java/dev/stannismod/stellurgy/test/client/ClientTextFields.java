package dev.stannismod.stellurgy.test.client;

import dev.stannismod.stellurgy.libvulpes.inventory.GuiModular;
import dev.stannismod.stellurgy.libvulpes.inventory.modules.ModuleBase;
import dev.stannismod.stellurgy.libvulpes.inventory.modules.ModuleTextBox;
import dev.stannismod.stellurgy.test.mixin.MixinModuleTextBoxReadAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiTextField;

/**
 * Mechanics-client read instrument: locate a visible modular text field without focusing or editing it.
 */
public final class ClientTextFields {
    private ClientTextFields() {
    }

    public static int coordinateOnClient(int index, int axis) {
        if (!(Minecraft.getMinecraft().currentScreen instanceof GuiModular)) {
            throw new IllegalStateException("no modular screen is open");
        }
        int found = 0;
        for (ModuleBase module : ((GuiModular) Minecraft.getMinecraft().currentScreen).modules()) {
            if (module instanceof ModuleTextBox) {
                if (found++ == index) {
                    GuiTextField field = ((MixinModuleTextBoxReadAccess) module).stellurgyTest$textBox();
                    if (axis == 0) {
                        return field.x + field.width / 2;
                    }
                    if (axis == 1) {
                        return field.y + field.height / 2;
                    }
                    throw new IllegalArgumentException("field axis must be 0 or 1");
                }
            }
        }
        throw new IllegalArgumentException("no text field " + index);
    }
}
