package dev.stannismod.stellurgy.affs.gui;

import dev.stannismod.stellurgy.affs.te.TileEntityContainmentUnit;
import net.minecraft.client.resources.I18n;

/**
 * The containment unit's readout: the three gauges the failure ladder is legible through — wall
 * loading against the chamber's capacity, the store the wall lives on, and the draw being paid —
 * plus the wall's own state. A warning line carries the rung the unit is on.
 */
public class GuiContainmentUnit extends GuiAffsBase {

    private final TileEntityContainmentUnit tile;

    public GuiContainmentUnit(ContainerContainmentUnit container, TileEntityContainmentUnit tile) {
        super(container);
        this.tile = tile;
        this.xSize = 176;
        this.ySize = 166;
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        drawFlatGrayBackground();
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
        drawTitle(I18n.format("tile.containment_unit.name"));

        String wallState = tile.isWallUp()
                ? I18n.format("gui.affs.containment_wall_up")
                : I18n.format("gui.affs.containment_wall_down");
        drawStat(I18n.format("gui.affs.containment_wall"), wallState, rowY(1));

        int loadingPercent = (int) Math.round(tile.getLoadingFraction() * 100);
        drawStat(I18n.format("gui.affs.containment_loading"), loadingPercent + "%", rowY(2));

        int storePercent = tile.getStoreCapacitySe() > 0
                ? (int) Math.round(tile.getStoreSe() / tile.getStoreCapacitySe() * 100) : 0;
        drawStat(I18n.format("gui.affs.containment_store"),
                (int) tile.getStoreSe() + " / " + (int) tile.getStoreCapacitySe()
                        + " (" + storePercent + "%)", rowY(3));

        drawStat(I18n.format("gui.affs.containment_draw"), (int) tile.getDrawLastTick() + " SE/t", rowY(4));
        drawStat(I18n.format("gui.affs.containment_fe"), tile.getFeConvertedLastTick() + " FE/t", rowY(5));

        boolean warning = tile.isOnWarningRung();
        if (warning) {
            drawMuted(I18n.format("gui.affs.containment_warning"), rowY(7));
        }
    }
}
