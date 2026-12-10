package dev.stannismod.stellurgy.test.client;

import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.inventory.modules.ModuleContainerPanYOnlyWithScrollCache;
import dev.stannismod.stellurgy.libvulpes.api.IUniversalEnergy;
import dev.stannismod.stellurgy.libvulpes.inventory.GuiModular;
import dev.stannismod.stellurgy.libvulpes.inventory.modules.ModuleBase;
import net.minecraft.client.Minecraft;
import net.minecraft.util.math.BlockPos;

/** Readings of the actual screen and client tile, without rebuilding modules or changing either. */
public final class MachineGuiReading {
    private MachineGuiReading() {
    }

    static int energyOnClient(int x, int y, int z) {
        Object tile = Minecraft.getMinecraft().world.getTileEntity(new BlockPos(x, y, z));
        if (!(tile instanceof IUniversalEnergy)) throw new IllegalStateException("no client energy tile");
        return ((IUniversalEnergy) tile).getUniversalEnergyStored();
    }

    static String scrollOnClient() {
        if (!(Minecraft.getMinecraft().currentScreen instanceof GuiModular)) {
            throw new IllegalStateException("no modular screen");
        }
        GuiModular gui = (GuiModular) Minecraft.getMinecraft().currentScreen;
        ModuleContainerPanYOnlyWithScrollCache found = null;
        for (ModuleBase module : gui.modules()) {
            if (module instanceof ModuleContainerPanYOnlyWithScrollCache) {
                if (found != null) throw new IllegalStateException("screen has multiple cached scrolling lists");
                found = (ModuleContainerPanYOnlyWithScrollCache) module;
            }
        }
        if (found == null) throw new IllegalStateException("screen has no cached scrolling list");
        JsonObject result = new JsonObject();
        result.addProperty("x", gui.getGuiLeft() + found.offsetX + 10);
        result.addProperty("y", gui.getGuiTop() + found.offsetY + 38);
        result.addProperty("scroll", found.getScrollY());
        return result.toString();
    }

    static String originOnClient() {
        GuiModular gui = (GuiModular) Minecraft.getMinecraft().currentScreen;
        JsonObject result = new JsonObject();
        result.addProperty("x", gui.getGuiLeft());
        result.addProperty("y", gui.getGuiTop());
        result.addProperty("window", gui.inventorySlots.windowId);
        for (ModuleBase module : gui.modules()) {
            if (module instanceof dev.stannismod.stellurgy.libvulpes.inventory.modules.ModuleTab) {
                result.addProperty("tab", ((dev.stannismod.stellurgy.libvulpes.inventory.modules.ModuleTab) module).getTab());
            }
        }
        return result.toString();
    }
}
