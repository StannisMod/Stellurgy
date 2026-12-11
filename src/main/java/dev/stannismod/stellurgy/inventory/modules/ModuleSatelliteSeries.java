package dev.stannismod.stellurgy.inventory.modules;

import dev.stannismod.stellurgy.api.satellite.SatelliteOrbit;
import dev.stannismod.stellurgy.libvulpes.LibVulpes;
import dev.stannismod.stellurgy.libvulpes.inventory.TextureResources;
import dev.stannismod.stellurgy.libvulpes.inventory.modules.IButtonInventory;
import dev.stannismod.stellurgy.libvulpes.inventory.modules.ModuleBase;
import dev.stannismod.stellurgy.libvulpes.inventory.modules.ModuleButton;
import dev.stannismod.stellurgy.tile.satellite.SatelliteSeriesArchive;
import dev.stannismod.stellurgy.tile.satellite.TerminalReadout;
import dev.stannismod.stellurgy.tile.satellite.TileSatelliteTerminal;
import dev.stannismod.stellurgy.util.AstronomicalBodyHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.Slot;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.common.registry.ForgeRegistries;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** Viewer-owned comparison controls over immutable series downloaded from this terminal. */
public final class ModuleSatelliteSeries extends ModuleBase implements IButtonInventory {
    private final TileSatelliteTerminal tile;
    private final int color;
    private final ModuleButton[] buttons;
    private long selectedA = -1L;
    private long selectedB = -1L;
    private long requestedVersion = -1L;
    private java.util.UUID requestedIdentity;
    private boolean showParts;
    private boolean showReadings;
    private int scroll;
    private int maxScroll;
    private long textVersion = -1L;
    private long textA = -2L;
    private long textB = -2L;
    private boolean textParts;
    private boolean textReadings;
    private String textLanguage = "";
    private java.util.UUID textIdentity;
    private String left = "";
    private String right = "";

    public ModuleSatelliteSeries(int x, int y, int color, TileSatelliteTerminal tile) {
        super(x, y);
        this.tile = tile;
        this.color = color;
        buttons = new ModuleButton[]{
                new ModuleButton(x, y, 0, "A<", this, TextureResources.buttonBuild, 24, 16),
                new ModuleButton(x + 26, y, 1, "A>", this, TextureResources.buttonBuild, 24, 16),
                new ModuleButton(x, y, 2, "B<", this, TextureResources.buttonBuild, 24, 16),
                new ModuleButton(x + 26, y, 3, "B>", this, TextureResources.buttonBuild, 24, 16),
                new ModuleButton(x + 54, y, 4, tr("delete"), this, TextureResources.buttonBuild, 48, 16),
                new ModuleButton(x + 54, y, 5, tr("delete"), this, TextureResources.buttonBuild, 48, 16),
                new ModuleButton(x, 20, 6, tr("parts"), this, TextureResources.buttonBuild, 64, 16),
                new ModuleButton(x, 20, 7, "^", this, TextureResources.buttonBuild, 24, 16),
                new ModuleButton(x, 20, 8, "v", this, TextureResources.buttonBuild, 24, 16),
                new ModuleButton(56, 20, 9, tr("save"), this, TextureResources.buttonBuild, 108, 16)
        };
        buttons[4].setToolTipText(tr("delete_hint"));
        buttons[5].setToolTipText(tr("delete_hint"));
    }

    private String tr(String key) {
        return LibVulpes.proxy.getLocalizedString("msg.satseries." + key);
    }

    @SideOnly(Side.CLIENT)
    private void layout(int width) {
        int other = width / 2 + 4;
        buttons[2].offsetX = other;
        buttons[3].offsetX = other + 26;
        buttons[5].offsetX = other + 54;
        buttons[6].offsetX = width - 128;
        buttons[7].offsetX = width - 60;
        buttons[8].offsetX = width - 32;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public List<GuiButton> addButtons(int x, int y) {
        layout(new ScaledResolution(Minecraft.getMinecraft()).getScaledWidth());
        List<GuiButton> result = super.addButtons(x, y);
        for (ModuleButton button : buttons) result.addAll(button.addButtons(x, y));
        return result;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void actionPerform(GuiButton button) {
        for (ModuleButton child : buttons) child.actionPerform(button);
    }

    @Override
    public void onInventoryButtonPressed(int id) {
        if (id == 9) {
            if (tile.archiveIsCurrent()) tile.requestSaveSeries();
        } else if (id == 6) {
            if (showParts) {
                showParts = false;
                showReadings = true;
            } else if (showReadings) {
                showReadings = false;
            } else {
                showParts = true;
            }
            buttons[6].setText(tr(showParts ? "measurements" : showReadings ? "summary" : "parts"));
            scroll = 0;
        } else if (id == 7 || id == 8) {
            scroll = Math.max(0, Math.min(maxScroll, scroll + (id == 7 ? -3 : 3)));
        } else if (tile.archiveIsCurrent()) {
            if (id == 4 || id == 5) {
                long selected = id == 4 ? selectedA : selectedB;
                if (selected > 0L) tile.requestDeleteSeries(selected);
            } else if (id >= 0 && id <= 3) {
                boolean columnA = id <= 1;
                long selected = columnA ? selectedA : selectedB;
                List<SatelliteSeriesArchive.Series> records = tile.archive().series();
                if (records.isEmpty()) return;
                int index = -1;
                for (int i = 0; i < records.size(); i++) if (records.get(i).id() == selected) index = i;
                int direction = id % 2 == 0 ? -1 : 1;
                int next = index < 0 ? (direction > 0 ? 0 : records.size() - 1)
                        : Math.floorMod(index + direction, records.size());
                if (columnA) selectedA = records.get(next).id();
                else selectedB = records.get(next).id();
                scroll = 0;
            }
        }
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void renderBackground(GuiContainer gui, int x, int y, int mouseX, int mouseY, FontRenderer font) {
        ScaledResolution viewport = new ScaledResolution(Minecraft.getMinecraft());
        net.minecraft.client.gui.Gui.drawRect(x, y, x + viewport.getScaledWidth(), y + viewport.getScaledHeight(), 0xffc6c6c6);
        for (ModuleButton button : buttons) button.renderBackground(gui, x, y, mouseX, mouseY, font);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void renderForeground(int x, int y, int mouseX, int mouseY, float zLevel, GuiContainer gui, FontRenderer font) {
        // The full-screen host retains display-pixel dimensions; modules draw in scaled GUI units.
        ScaledResolution viewport = new ScaledResolution(Minecraft.getMinecraft());
        int width = viewport.getScaledWidth();
        int height = viewport.getScaledHeight();
        if (!tile.archiveIsCurrent() && (requestedVersion != tile.expectedArchiveVersion()
                || !java.util.Objects.equals(requestedIdentity, tile.expectedArchiveIdentity()))) {
            requestedVersion = tile.expectedArchiveVersion();
            requestedIdentity = tile.expectedArchiveIdentity();
            tile.requestArchive();
        }
        buttons[9].setEnabled(tile.archiveIsCurrent());
        if (!tile.archiveIsCurrent()) {
            font.drawString(tr("loading"), x + offsetX, y + offsetY + 24, color);
        } else {
            refreshText();
            int columnWidth = Math.max(32, width / 2 - 16);
            List<String> a = font.listFormattedStringToWidth(left, columnWidth);
            List<String> b = font.listFormattedStringToWidth(right, columnWidth);
            int visible = Math.max(1, (height - offsetY - 52) / font.FONT_HEIGHT);
            maxScroll = Math.max(0, Math.max(a.size(), b.size()) - visible);
            scroll = Math.min(scroll, maxScroll);
            for (int line = 0; line < visible; line++) {
                int at = line + scroll;
                int drawY = y + offsetY + 24 + line * font.FONT_HEIGHT;
                if (at < a.size()) font.drawString(a.get(at), x + offsetX, drawY, color);
                if (at < b.size()) font.drawString(b.get(at), x + width / 2 + 4, drawY, color);
            }
            font.drawString(tr("memory") + " " + (tile.archive().usedBytes() + 1023L) / 1024L + "/"
                    + tile.archive().capacityBytes() / 1024L + " " + tr("kib") + "; "
                    + tr("series") + " " + tile.archive().series().size(), x + offsetX, y + height - 24, color);
        }
        String status = tile.archiveResult().isPresent()
                ? tr("result." + tile.archiveResult().get().name().toLowerCase(Locale.ROOT)) : tr("hint");
        font.drawString(font.trimStringToWidth(status, Math.max(1, width - 16)), x + offsetX, y + height - 12, color);
        for (ModuleButton button : buttons) button.renderForeground(x, y, mouseX, mouseY, zLevel, gui, font);
    }

    @SideOnly(Side.CLIENT)
    private void refreshText() {
        String language = Minecraft.getMinecraft().getLanguageManager().getCurrentLanguage().getLanguageCode();
        if (textVersion != tile.archive().version() || textA != selectedA || textB != selectedB
                || textParts != showParts || textReadings != showReadings || !language.equals(textLanguage)
                || !java.util.Objects.equals(textIdentity, tile.archive().identity())) {
            left = describe(tile.archive().find(selectedA), "A");
            right = describe(tile.archive().find(selectedB), "B");
            textVersion = tile.archive().version();
            textA = selectedA;
            textB = selectedB;
            textParts = showParts;
            textReadings = showReadings;
            textLanguage = language;
            textIdentity = tile.archive().identity();
        }
    }

    @SideOnly(Side.CLIENT)
    private String describe(Optional<SatelliteSeriesArchive.Series> selected, String column) {
        if (!selected.isPresent()) return column + "\n" + tr("choose");
        SatelliteSeriesArchive.Series series = selected.get();
        TerminalReadout readings = series.readout();
        NBTTagCompound equipment = series.equipment();
        StringBuilder text = new StringBuilder(column).append(" #").append(series.id()).append("\n")
                .append(tr("satellite")).append(" #").append(series.satelliteId()).append("\n")
                .append(tr("saved")).append(" ").append(time(series.savedAt())).append("\n");
        text.append(tr("body")).append(" ").append(equipment.hasKey("bodyName") ? equipment.getString("bodyName") : tr("unknown"))
                .append("\n");
        if (equipment.hasKey("orbit")) {
            NBTTagCompound orbitTag = equipment.getCompoundTag("orbit");
            SatelliteOrbit orbit = SatelliteOrbit.readFromNBT(orbitTag);
            text.append(tr("radius")).append(" ").append(String.format(Locale.ROOT, "%.3g", orbit.radiusM() / 1000d))
                    .append(" ").append(tr("km")).append("\n")
                    .append(tr("inclination")).append(" ").append(String.format(Locale.ROOT, "%.2f", Math.toDegrees(orbit.inclinationRad())))
                    .append("°\n")
                    .append(tr("node")).append(" ").append(String.format(Locale.ROOT, "%.2f", Math.toDegrees(orbitTag.getDouble("node"))))
                    .append("°\n").append(tr("epoch")).append(" ").append(time(orbit.epochTick())).append("\n")
                    .append(tr("period")).append(" ").append(duration(orbit.periodTicks())).append("\n");
        } else text.append(tr("unknown_orbit")).append("\n");
        text.append(tr("confirmed")).append(" ").append(time(equipment.getLong("confirmed"))).append("\n")
                .append(tr("since")).append(" ").append(equipment.hasKey("since") ? time(equipment.getLong("since")) : tr("unknown"))
                .append("\n").append(tr("shield")).append(" ")
                .append(equipment.hasKey("shielded") ? tr(equipment.getBoolean("shielded") ? "yes" : "no") : tr("unknown")).append("\n");
        if (showParts) {
            NBTTagList parts = equipment.getTagList("parts", 10);
            if (!equipment.hasKey("parts")) text.append(tr("unknown"));
            for (int i = 0; i < parts.tagCount(); i++) {
                NBTTagCompound part = parts.getCompoundTagAt(i);
                Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(part.getString("item")));
                String name = item == null ? tr("unknown_part")
                        : new ItemStack(item, part.getInteger("count"), part.getInteger("meta")).getDisplayName();
                text.append(part.getInteger("slot")).append(": ").append(name).append(" ×")
                        .append(part.getInteger("count")).append("\n");
            }
            return text.toString();
        }
        List<TerminalReadout.Row> rows = readings.rows();
        if (showReadings) {
            for (TerminalReadout.Row row : rows) {
                text.append(time(row.tick)).append(" / ")
                        .append(String.format(Locale.ROOT, "%.1f°", Math.toDegrees(row.phaseRad))).append("\n");
                if (row.kind == TerminalReadout.Kind.DOSE_RATE) {
                    text.append(row.gyPerS().isPresent() ? number(row.gyPerS().getAsDouble()) + " " + tr("gys") : tr("absent"))
                            .append("\n").append("p/e: ")
                            .append(row.protonGyPerS().isPresent() ? number(row.protonGyPerS().getAsDouble()) : "—")
                            .append(" / ").append(row.electronGyPerS().isPresent() ? number(row.electronGyPerS().getAsDouble()) : "—")
                            .append("\n");
                } else {
                    String key = row.kind == TerminalReadout.Kind.PART_FAILED ? "partfailed"
                            : row.kind == TerminalReadout.Kind.DATA_OVERFLOWED ? "overflow" : "lost";
                    text.append(LibVulpes.proxy.getLocalizedString("msg.satctrlcenter.row." + key)).append(" ")
                            .append(row.kind == TerminalReadout.Kind.PART_FAILED ? row.slot : row.count).append("\n");
                }
            }
            if (rows.isEmpty()) text.append(tr("rows")).append(" 0");
            return text.toString();
        }
        text.append(tr("rows")).append(" ").append(rows.size()).append("\n");
        int failed = 0;
        TerminalReadout.Row latest = null;
        for (TerminalReadout.Row row : rows) {
            if (row.kind == TerminalReadout.Kind.PART_FAILED) failed += row.count;
            if (row.kind == TerminalReadout.Kind.DOSE_RATE) latest = row;
        }
        if (latest != null) {
            text.append(tr("last_reading")).append(" ").append(time(latest.tick)).append("\n");
            if (latest.gyPerS().isPresent()) {
                text.append("p/e: ").append(latest.protonGyPerS().isPresent() ? number(latest.protonGyPerS().getAsDouble()) : "—")
                        .append(" / ").append(latest.electronGyPerS().isPresent() ? number(latest.electronGyPerS().getAsDouble()) : "—")
                        .append(" ").append(tr("gys")).append("\n");
                text.append(tr("total_rate")).append(" ").append(number(latest.gyPerS().getAsDouble()))
                        .append(" ").append(tr("gys")).append("\n");
            } else text.append(tr("absent")).append("\n");
        }
        Optional<SatelliteSeriesArchive.Exposure> estimate = series.exposure();
        if (estimate.isPresent()) {
            SatelliteSeriesArchive.Exposure exposure = estimate.get();
            text.append(tr("covered")).append(" ").append(duration(exposure.coveredTicks)).append("\n")
                    .append(tr("field_dose")).append(" ").append(number(exposure.protonGy + exposure.electronGy)).append(" ").append(tr("gy")).append("\n")
                    .append(tr("internal_estimate")).append(" ").append(number(exposure.internalGy)).append(" ").append(tr("gy")).append("\n");
        } else text.append(tr("no_coverage")).append("\n");
        text.append(tr("failures")).append(" ").append(failed).append("\n")
                .append(tr("dropped")).append(" ").append(readings.droppedRows()).append("\n")
                .append(tr("last_contact_received")).append(" ").append(readings.last().received).append("\n")
                .append(tr("last_contact_missed")).append(" ").append(readings.last().missed);
        return text.toString();
    }

    private String number(double value) { return String.format(Locale.ROOT, "%.3g", value); }

    private String duration(long ticks) {
        return String.format(Locale.ROOT, "%.2f", ticks * AstronomicalBodyHelper.SECONDS_PER_TICK / 3600d) + " " + tr("hours");
    }

    private String time(long tick) {
        long minutes = (long) (tick * AstronomicalBodyHelper.SECONDS_PER_TICK / 60d);
        return String.format(Locale.ROOT, "%d %s %02d:%02d", minutes / 1440L, tr("days"),
                minutes / 60L % 24L, minutes % 60L);
    }

    @Override
    public List<Slot> getSlots(Container container) { return Collections.emptyList(); }
}
