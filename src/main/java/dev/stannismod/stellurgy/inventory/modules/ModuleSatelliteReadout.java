package dev.stannismod.stellurgy.inventory.modules;

import dev.stannismod.stellurgy.libvulpes.LibVulpes;
import dev.stannismod.stellurgy.libvulpes.inventory.modules.ModuleBase;
import dev.stannismod.stellurgy.satellite.HeldModel;
import dev.stannismod.stellurgy.satellite.SatelliteAccrual;
import dev.stannismod.stellurgy.tile.satellite.TerminalReadout;
import dev.stannismod.stellurgy.tile.satellite.TileSatelliteTerminal;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.Slot;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import org.lwjgl.input.Keyboard;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * The terminal's readout page, full screen: the crossed band as a segmented picture — each segment a block
 * of regional cells coloured by what the readings held there expect, the cells the satellite has not read
 * tinted by the orbit field and announcing it — with the raw log pinned to the picture's right edge, a
 * residual view as a toggle over the same data, and a focus that blends k×k regions per segment. Which
 * view, and how coarse the focus, belong to this screen alone; every placement is an anchor plus offsets
 * from the screen, computed by the drawing code each frame.
 */
public class ModuleSatelliteReadout extends ModuleBase {

    /** The controls row's place from the screen's top, beside the host's title. */
    private static final int CONTROLS_ROW_Y = 20;
    /** Where the picture and the log begin: below the controls row plus its breathing room. */
    private static final int CONTENT_TOP = CONTROLS_ROW_Y + 16 + 4;
    /** Margins from the screen's edges, and the gap between the picture and the log. */
    private static final int MARGIN = 8;
    private static final int GAP = 8;
    /** The log's width: a quarter of the screen, never narrower than 120 nor wider than 240 — narrow
     *  beside the picture, but wide enough for a row of time and value. */
    private static final int LOG_WIDTH_MIN = 120;
    private static final int LOG_WIDTH_MAX = 240;
    private static final int LOG_WIDTH_FRACTION = 4;
    /** A segment's largest drawn side in pixels; the picture's segments grow coarser, never huge. */
    private static final int MAX_CELL = 24;
    /** The coarsest focus: k×k regions per segment, doubling from 1 as the ore map's scan does. */
    private static final int MAX_FOCUS = 4;
    /** How many of the tail's rows for one place a tooltip lists, newest first. */
    private static final int TOOLTIP_ROWS = 6;

    /** The colour axis: blue at −1, green at 0, red at +1. */
    private static final int CLOSED_LOW = 0xFF3050C8;
    private static final int CLOSED_MID = 0xFF3E9E4E;
    private static final int CLOSED_HIGH = 0xFFC84030;
    /** A cell the satellite has not read: the orbit field's tint, deliberately unlike every closed colour. */
    private static final int TINT_UNMEASURED = 0xFF6A5A7A;
    /** A closed cell with nothing else held to differ from: no residual exists to show. */
    private static final int TINT_NO_COMPARE = 0xFF404040;
    /** The page's background, the series page's own. */
    private static final int BACKGROUND = 0xFFC6C6C6;

    private final TileSatelliteTerminal tile;
    private final int color;
    /** Whether the picture shows each segment's residual against the rest of the map, not its expectation. */
    private boolean residualView;
    /** Regions per picture segment along each side; 1 is the basis itself. */
    private int focus = 1;

    /**
     * The module's own origin is its host's top-left corner; every placement inside is computed from the
     * screen per frame, never stored.
     */
    public ModuleSatelliteReadout(int color, TileSatelliteTerminal tile) {
        super(0, 0);
        this.tile = tile;
        this.color = color;
    }

    /** One localized line of this page, by its full key (`msg.satctrlcenter.*`). */
    private static String tr(String key) {
        return LibVulpes.proxy.getLocalizedString(key);
    }

    /** The view controls are keys — R toggles the residual view, the arrows focus, as the ore map's scan
     *  doubling does. Keybinds are always passed on. */
    @Override
    @SideOnly(Side.CLIENT)
    public boolean keyTyped(char chr, int t) {
        if (t == Keyboard.KEY_R) {
            residualView = !residualView;
        } else if (t == Keyboard.KEY_UP) {
            focus = Math.min(focus * 2, MAX_FOCUS);
        } else if (t == Keyboard.KEY_DOWN) {
            focus = Math.max(focus / 2, 1);
        }
        return true;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void renderBackground(GuiContainer gui, int x, int y, int mouseX, int mouseY, FontRenderer font) {
        Layout layout = layout();
        // The full-screen host retains display-pixel dimensions; modules draw in scaled GUI units.
        Gui.drawRect(x, y, x + layout.width, y + layout.height, BACKGROUND);
        if (layout.empty) {
            return;
        }
        drawPicture(layout, blocks(layout));
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void renderForeground(int guiOffsetX, int guiOffsetY, int mouseX, int mouseY, float zLevel,
                                 GuiContainer gui, FontRenderer font) {
        Layout layout = layout();
        drawControls(font, layout);
        if (layout.empty) {
            font.drawString(tr("msg.satctrlcenter.norows"), guiOffsetX + MARGIN, guiOffsetY + CONTENT_TOP, color);
            return;
        }
        if (layout.blockCols > 0 && layout.blockRows > 0) {
            drawLegend(font, layout);
        }
        drawLog(font, layout);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void renderToolTip(int guiOffsetX, int guiOffsetY, int mouseX, int mouseY, float zLevel,
                              GuiContainer gui, FontRenderer font) {
        Layout layout = layout();
        if (layout.empty || !layout.holds(mouseX, mouseY)) {
            return;
        }
        List<String> lines = tooltipOf(layout, mouseX, mouseY);
        if (!lines.isEmpty()) {
            drawTooltip(gui, lines, mouseX, mouseY, zLevel, font);
        }
    }

    @Override
    public List<Slot> getSlots(Container container) {
        return Collections.emptyList();
    }

    // ---------------------------------------------------------------------------------------
    // Layout: anchors and offsets from the screen, computed per frame. Nothing is stored.
    // ---------------------------------------------------------------------------------------

    /** One frame's placement of everything this page draws. Immutable. */
    private static final class Layout {
        final int width;
        final int height;
        /** The picture's top-left, offsets from the screen's top-left. */
        final int pictureX;
        final int pictureY;
        final int cell;
        final int minNorth;
        final int maxNorth;
        final int minEast;
        final int maxEast;
        final int blockCols;
        final int blockRows;
        /** The log's left edge: the picture's right edge plus the gap. */
        final int logX;
        final int logWidth;
        final boolean empty;

        Layout(int width, int height, int pictureX, int pictureY, int cell, int minNorth, int maxNorth,
               int minEast, int maxEast, int blockCols, int blockRows, int logX, int logWidth, boolean empty) {
            this.width = width;
            this.height = height;
            this.pictureX = pictureX;
            this.pictureY = pictureY;
            this.cell = cell;
            this.minNorth = minNorth;
            this.maxNorth = maxNorth;
            this.minEast = minEast;
            this.maxEast = maxEast;
            this.blockCols = blockCols;
            this.blockRows = blockRows;
            this.logX = logX;
            this.logWidth = logWidth;
            this.empty = empty;
        }

        int pictureWidth() {
            return blockCols * cell;
        }

        int pictureHeight() {
            return blockRows * cell;
        }

        /** Whether the mouse is over the picture. */
        boolean holds(int mouseX, int mouseY) {
            return mouseX >= pictureX && mouseX < pictureX + pictureWidth()
                    && mouseY >= pictureY && mouseY < pictureY + pictureHeight();
        }
    }

    private Layout layout() {
        ScaledResolution viewport = new ScaledResolution(Minecraft.getMinecraft());
        int width = viewport.getScaledWidth();
        int height = viewport.getScaledHeight();
        Set<HeldModel.Region> crossed = tile.readout().crossedRegions();
        int logWidth = Math.max(LOG_WIDTH_MIN, Math.min(LOG_WIDTH_MAX, width / LOG_WIDTH_FRACTION));
        if (crossed.isEmpty()) {
            boolean hasRows = !tile.readout().rows().isEmpty();
            return new Layout(width, height, MARGIN, CONTENT_TOP, 0, 0, 0, 0, 0, 0, 0, MARGIN, logWidth, !hasRows);
        }
        int minNorth = Integer.MAX_VALUE;
        int maxNorth = Integer.MIN_VALUE;
        int minEast = Integer.MAX_VALUE;
        int maxEast = Integer.MIN_VALUE;
        for (HeldModel.Region region : crossed) {
            minNorth = Math.min(minNorth, region.north);
            maxNorth = Math.max(maxNorth, region.north);
            minEast = Math.min(minEast, region.east);
            maxEast = Math.max(maxEast, region.east);
        }
        int blockCols = (maxEast - minEast + 1 + focus - 1) / focus;
        int blockRows = (maxNorth - minNorth + 1 + focus - 1) / focus;
        int availWidth = width - 2 * MARGIN - GAP - logWidth;
        int availHeight = height - CONTENT_TOP - MARGIN;
        int cell = Math.max(1, Math.min(MAX_CELL, Math.min(availWidth / Math.max(1, blockCols),
                availHeight / Math.max(1, blockRows))));
        // The log pins to the picture's RIGHT edge plus the gap, whatever width the picture came to.
        int logX = MARGIN + blockCols * cell + GAP;
        return new Layout(width, height, MARGIN, CONTENT_TOP, cell, minNorth, maxNorth, minEast, maxEast,
                blockCols, blockRows, logX, logWidth, false);
    }

    // ---------------------------------------------------------------------------------------
    // The picture
    // ---------------------------------------------------------------------------------------

    /** The satellite's measurement readings of each block, blended reading-weighted across the block. */
    private HeldModel.Tally[] blocks(Layout layout) {
        HeldModel.Tally[] blocks = new HeldModel.Tally[layout.blockCols * layout.blockRows];
        for (int by = 0; by < layout.blockRows; by++) {
            for (int bx = 0; bx < layout.blockCols; bx++) {
                blocks[by * layout.blockCols + bx] = blend(layout, bx, by, false);
            }
        }
        return blocks;
    }

    /** One block's readings, per source: the aggregates of its regions folded together, so a coarser focus
     *  blends reading-weighted and a finer one shows the basis itself. */
    private HeldModel.Tally blend(Layout layout, int blockX, int blockY, boolean probe) {
        HeldModel.Tally blend = HeldModel.Tally.EMPTY;
        for (int north = layout.minNorth + blockY * focus; north < layout.minNorth + (blockY + 1) * focus
                && north <= layout.maxNorth; north++) {
            for (int east = layout.minEast + blockX * focus; east < layout.minEast + (blockX + 1) * focus
                    && east <= layout.maxEast; east++) {
                blend = blend.plus(tile.readout().aggregateOf(regionAt(north, east), probe,
                        TerminalReadout.Mode.MEASUREMENT));
            }
        }
        return blend;
    }

    private static HeldModel.Region regionAt(int north, int east) {
        return HeldModel.Region.atIndex(north * SatelliteAccrual.SEGMENTS_PER_PERIOD + east);
    }

    private void drawPicture(Layout layout, HeldModel.Tally[] blocks) {
        if (residualView) {
            drawResiduals(layout, blocks);
        } else {
            drawExpectations(layout, blocks);
        }
    }

    private void drawExpectations(Layout layout, HeldModel.Tally[] blocks) {
        double low = Double.POSITIVE_INFINITY;
        double high = Double.NEGATIVE_INFINITY;
        for (HeldModel.Tally block : blocks) {
            if (block.n > 0) {
                low = Math.min(low, block.mean());
                high = Math.max(high, block.mean());
            }
        }
        for (int by = 0; by < layout.blockRows; by++) {
            for (int bx = 0; bx < layout.blockCols; bx++) {
                HeldModel.Tally block = blocks[by * layout.blockCols + bx];
                int left = layout.pictureX + bx * layout.cell;
                int top = layout.pictureY + by * layout.cell;
                if (block.n == 0) {
                    Gui.drawRect(left, top, left + layout.cell - 1, top + layout.cell - 1, TINT_UNMEASURED);
                } else {
                    // The whole axis, low mean to high mean, over the heat colours.
                    double t = high > low ? (block.mean() - low) / (high - low) : 0.5d;
                    Gui.drawRect(left, top, left + layout.cell - 1, top + layout.cell - 1, heat(t));
                }
            }
        }
    }

    private void drawResiduals(Layout layout, HeldModel.Tally[] blocks) {
        HeldModel.Tally field = tile.readout().totalOf(false, TerminalReadout.Mode.MEASUREMENT);
        double maxAbs = 0d;
        double[] residuals = new double[blocks.length];
        for (int i = 0; i < blocks.length; i++) {
            HeldModel.Tally block = blocks[i];
            if (block.n == 0 || field.n - block.n <= 0) {
                residuals[i] = Double.NaN;
                continue;
            }
            // The field a segment is judged against never contains the segment itself.
            residuals[i] = block.mean() - (field.sum - block.sum) / (field.n - block.n);
            maxAbs = Math.max(maxAbs, Math.abs(residuals[i]));
        }
        for (int by = 0; by < layout.blockRows; by++) {
            for (int bx = 0; bx < layout.blockCols; bx++) {
                int index = by * layout.blockCols + bx;
                int left = layout.pictureX + bx * layout.cell;
                int top = layout.pictureY + by * layout.cell;
                if (Double.isNaN(residuals[index])) {
                    int tint = blocks[index].n == 0 ? TINT_UNMEASURED : TINT_NO_COMPARE;
                    Gui.drawRect(left, top, left + layout.cell - 1, top + layout.cell - 1, tint);
                } else {
                    double t = maxAbs == 0d ? 0d : residuals[index] / maxAbs;
                    Gui.drawRect(left, top, left + layout.cell - 1, top + layout.cell - 1, heat(t));
                }
            }
        }
    }

    /** The heat axis: blue at t = 0, green at t = 0.5, red at t = 1. */
    private static int heat(double t) {
        if (t <= 0.5d) {
            return lerp(CLOSED_LOW, CLOSED_MID, Math.max(0d, t) * 2d);
        }
        return lerp(CLOSED_MID, CLOSED_HIGH, (t - 0.5d) * 2d);
    }

    private static int lerp(int from, int to, double t) {
        int fromR = (from >> 16) & 0xFF;
        int fromG = (from >> 8) & 0xFF;
        int fromB = from & 0xFF;
        int toR = (to >> 16) & 0xFF;
        int toG = (to >> 8) & 0xFF;
        int toB = to & 0xFF;
        int r = (int) Math.round(fromR + (toR - fromR) * t);
        int g = (int) Math.round(fromG + (toG - fromG) * t);
        int b = (int) Math.round(fromB + (toB - fromB) * t);
        return 0xFF000000 | r << 16 | g << 8 | b;
    }

    // ---------------------------------------------------------------------------------------
    // The controls, the legend, the log
    // ---------------------------------------------------------------------------------------

    private void drawControls(FontRenderer font, Layout layout) {
        String text = tr("msg.satctrlcenter.view") + ": " + (residualView ? tr("msg.satctrlcenter.residual") : tr("msg.satctrlcenter.expectation"))
                + "  " + tr("msg.satctrlcenter.focus") + ": " + focus + "x  " + tr("msg.satctrlcenter.keys");
        int x = layout.width - MARGIN - font.getStringWidth(text);
        font.drawString(text, Math.max(MARGIN, x), CONTROLS_ROW_Y, color);
    }

    private void drawLegend(FontRenderer font, Layout layout) {
        int y = layout.pictureY + layout.pictureHeight() + 4;
        int x = layout.pictureX;
        Gui.drawRect(x, y, x + 7, y + 7, residualView ? heat(0.85d) : heat(0.5d));
        x += 10;
        x += font.drawString(tr(residualView ? "residual" : "expectation"), x, y, color) + 8;
        Gui.drawRect(x, y, x + 7, y + 7, TINT_UNMEASURED);
        x += 10;
        x += font.drawString(tr("msg.satctrlcenter.legend.unmeasured"), x, y, color) + 8;
        if (residualView) {
            Gui.drawRect(x, y, x + 7, y + 7, TINT_NO_COMPARE);
            x += 10;
            font.drawString(tr("msg.satctrlcenter.legend.nocompare"), x, y, color);
        }
    }

    private void drawLog(FontRenderer font, Layout layout) {
        TerminalReadout readout = tile.readout();
        TerminalReadout.Contact last = readout.last();
        int x = layout.logX;
        int y = layout.pictureY;
        String contact = tr("msg.satctrlcenter.lastcontact") + ": " + tr("msg.satctrlcenter.received") + " " + last.received
                + ", " + tr("msg.satctrlcenter.lost") + " " + last.lostAboard + ", " + tr("msg.satctrlcenter.partsfailed") + " " + last.partsFailed
                + (last.missed > 0 ? ", " + tr("msg.satctrlcenter.missed") + " " + last.missed : "");
        for (String line : font.listFormattedStringToWidth(contact, layout.logWidth)) {
            font.drawString(line, x, y, color);
            y += font.FONT_HEIGHT;
        }
        y += 2;
        // Coverage over the whole crossed band, whatever the focus shows: it is the map's own state.
        int closed = 0;
        int cells = 0;
        for (HeldModel.Region region : readout.crossedRegions()) {
            cells++;
            if (readout.aggregateOf(region, false, TerminalReadout.Mode.MEASUREMENT).n > 0) {
                closed++;
            }
        }
        HeldModel.Tally field = readout.totalOf(false, TerminalReadout.Mode.MEASUREMENT);
        String coverage = tr("msg.satctrlcenter.coverage") + " " + closed + "/" + cells + " " + tr("msg.satctrlcenter.cells") + ", "
                + field.n + " " + tr("msg.satctrlcenter.readings.held");
        for (String line : font.listFormattedStringToWidth(coverage, layout.logWidth)) {
            font.drawString(line, x, y, color);
            y += font.FONT_HEIGHT;
        }
        y += 2;
        y = drawDiffFraming(font, layout, x, y);
        List<TerminalReadout.Row> rows = readout.rows();
        int visible = Math.max(0, (layout.height - MARGIN - y) / font.FONT_HEIGHT - 1);
        int shown = 0;
        for (int i = rows.size() - 1; i >= 0 && shown < visible; i--) {
            TerminalReadout.Row row = rows.get(i);
            String diffTag = row.fromProbe ? tr("msg.satctrlcenter.row.probe") : "";
            if (row.kind == TerminalReadout.Kind.DIFFERENTIAL && row.rescued()) {
                diffTag = (diffTag + " " + tr("msg.satctrlcenter.row.rescued")).trim();
            }
            String line = row.kind == TerminalReadout.Kind.DIFFERENTIAL ? valueOf(row) + "  " + row.tick + (diffTag.isEmpty() ? "" : " " + diffTag) : row.tick + (diffTag.isEmpty() ? "" : " " + diffTag) + "  " + valueOf(row);
            font.drawString(font.trimStringToWidth(line, layout.logWidth), x, y, color);
            y += font.FONT_HEIGHT;
            shown++;
        }
        if (rows.size() > shown) {
            font.drawString("+" + (rows.size() - shown) + " " + tr("msg.satctrlcenter.log.older"), x, y, color);
        }
    }

    /** Framing lines above the log when differential rows are held; computed from layout each frame, storing nothing. */
    private int drawDiffFraming(FontRenderer font, Layout layout, int x, int y) {
        List<TerminalReadout.Row> all = tile.readout().rows();
        TerminalReadout.Row latestDiff = null;
        boolean anyOverrange = false;
        for (TerminalReadout.Row r : all) {
            if (r.kind == TerminalReadout.Kind.DIFFERENTIAL) {
                latestDiff = r;
                if (r.overrange()) {
                    anyOverrange = true;
                }
            }
        }
        if (latestDiff == null) {
            return y;
        }
        List<String> texts = new ArrayList<>();
        if (anyOverrange) {
            texts.add(tr("msg.satctrlcenter.diff.invalid"));
        }
        texts.add(tr("msg.satctrlcenter.row.diff") + " " + latestDiff.valueText());
        texts.add(String.format(Locale.ROOT, "%.2e %s", latestDiff.rangeLimitS2().orElse(Double.NaN),
                dev.stannismod.stellurgy.environment.ComparatorModel.UNIT_GRADIENT_S2)
                + " " + tr("msg.satctrlcenter.diff.range"));
        texts.add(tr("msg.satctrlcenter.diff.framing"));
        texts.add(tr("msg.satctrlcenter.diff.hypothesis"));
        if (anyOverrange) {
            texts.add(tr("msg.satctrlcenter.diff.service"));
        }
        int availLines = (layout.height - MARGIN - y) / font.FONT_HEIGHT;
        int maxLines = Math.max(0, Math.min(texts.size(), availLines - 6));
        int drawn = 0;
        for (String text : texts) {
            if (drawn >= maxLines) {
                break;
            }
            font.drawString(font.trimStringToWidth(text, layout.logWidth), x, y, color);
            y += font.FONT_HEIGHT;
            drawn++;
        }
        return y + 2;
    }

    /** What a row shows of itself, in the log and a tooltip alike. */
    private static String valueOf(TerminalReadout.Row row) {
        switch (row.kind) {
            case PART_FAILED:
                return tr("msg.satctrlcenter.row.partfailed") + " " + row.slot;
            case DATA_OVERFLOWED:
                return tr("msg.satctrlcenter.row.overflow") + " " + row.count;
            case DOSE_RATE:
                return row.gyPerS().isPresent()
                        ? String.format(Locale.ROOT, "%.2e Gy/s", row.gyPerS().getAsDouble())
                        : tr("msg.satctrlcenter.row.absent");
            case DIFFERENTIAL:
                if (!row.residualS2().isPresent()) {
                    return tr("msg.satctrlcenter.row.absent");
                }
                if (row.overrange()) {
                    return tr("msg.satctrlcenter.row.overrange") + " " + dev.stannismod.stellurgy.environment.ComparatorModel.UNIT_GRADIENT_S2;
                }
                return tr("msg.satctrlcenter.row.diff") + " " + row.valueText();
            default:
                return tr("msg.satctrlcenter.row.lost") + " " + row.count;
        }
    }

    // ---------------------------------------------------------------------------------------
    // The tooltip: computed at hover time, storing nothing
    // ---------------------------------------------------------------------------------------

    private List<String> tooltipOf(Layout layout, int mouseX, int mouseY) {
        TerminalReadout readout = tile.readout();
        int blockX = (mouseX - layout.pictureX) / layout.cell;
        int blockY = (mouseY - layout.pictureY) / layout.cell;
        int northMid = Math.min(layout.minNorth + blockY * focus + focus / 2, layout.maxNorth);
        int eastMid = Math.min(layout.minEast + blockX * focus + focus / 2, layout.maxEast);
        HeldModel.Region mid = regionAt(northMid, eastMid);
        List<String> lines = new ArrayList<>();
        lines.add(String.format(Locale.ROOT, "%+.0f° %+.0f°", mid.centreNorthDeg(), mid.centreEastDeg()));
        if (focus > 1) {
            lines.add(focus * focus + " " + tr("msg.satctrlcenter.tip.blend"));
        }
        HeldModel.Tally satellite = blend(layout, blockX, blockY, false);
        HeldModel.Tally probe = HeldModel.Tally.EMPTY;
        int measured = 0;
        int calibrated = 0;
        int transferred = 0;
        for (int north = layout.minNorth + blockY * focus; north < layout.minNorth + (blockY + 1) * focus
                && north <= layout.maxNorth; north++) {
            for (int east = layout.minEast + blockX * focus; east < layout.minEast + (blockX + 1) * focus
                    && east <= layout.maxEast; east++) {
                HeldModel.Region region = regionAt(north, east);
                for (TerminalReadout.Mode mode : TerminalReadout.Mode.values()) {
                    int n = readout.aggregateOf(region, false, mode).n
                            + readout.aggregateOf(region, true, mode).n;
                    if (mode == TerminalReadout.Mode.MEASUREMENT) {
                        measured += n;
                    } else if (mode == TerminalReadout.Mode.CALIBRATION) {
                        calibrated += n;
                    } else {
                        transferred += n;
                    }
                }
                for (TerminalReadout.Mode mode : TerminalReadout.Mode.values()) {
                    probe = probe.plus(readout.aggregateOf(region, true, mode));
                }
            }
        }
        lines.add(tr("msg.satctrlcenter.tip.readings") + " " + (satellite.n + probe.n) + " (" + tr("msg.satctrlcenter.tip.satellite") + " "
                + satellite.n + ", " + tr("msg.satctrlcenter.tip.probe") + " " + probe.n + ")");
        List<String> modes = new ArrayList<>();
        if (measured > 0) {
            modes.add(tr("msg.satctrlcenter.mode.measurement") + " " + measured);
        }
        if (calibrated > 0) {
            modes.add(tr("msg.satctrlcenter.mode.calibration") + " " + calibrated);
        }
        if (transferred > 0) {
            modes.add(tr("msg.satctrlcenter.mode.transfer") + " " + transferred);
        }
        if (!modes.isEmpty()) {
            lines.add(tr("msg.satctrlcenter.tip.modes") + ": " + String.join(", ", modes));
        }
        Optional<HeldModel.Expectation> expected = HeldModel.meanOf(HeldModel.Basis.REGION, satellite);
        if (expected.isPresent()) {
            HeldModel.Expectation e = expected.get();
            StringBuilder line = new StringBuilder(tr("msg.satctrlcenter.expected")).append(" ")
                    .append(String.format(Locale.ROOT, "%.2e", e.gyPerS));
            if (e.standardError().isPresent()) {
                line.append(String.format(Locale.ROOT, " ±%.1e", e.standardError().getAsDouble()));
            }
            lines.add(line.append(" (").append(tr("msg.satctrlcenter.basis.region")).append(")").toString());
            HeldModel.Tally field = readout.totalOf(false, TerminalReadout.Mode.MEASUREMENT);
            if (field.n - satellite.n > 0) {
                double residual = satellite.mean() - (field.sum - satellite.sum) / (field.n - satellite.n);
                lines.add(tr("msg.satctrlcenter.residual") + " " + String.format(Locale.ROOT, "%+.2e", residual));
            } else {
                lines.add(tr("msg.satctrlcenter.tip.nocompare"));
            }
        }
        List<TerminalReadout.Row> rows = readout.rows();
        long lastTick = Long.MIN_VALUE;
        int listed = 0;
        for (int i = rows.size() - 1; i >= 0 && listed < TOOLTIP_ROWS; i--) {
            TerminalReadout.Row row = rows.get(i);
            HeldModel.Region region = row.region();
            if (region.north < layout.minNorth + blockY * focus
                    || region.north > layout.minNorth + (blockY + 1) * focus - 1
                    || region.east < layout.minEast + blockX * focus
                    || region.east > layout.minEast + (blockX + 1) * focus - 1) {
                continue;
            }
            if (listed == 0) {
                lines.add(tr("msg.satctrlcenter.tip.recent"));
            }
            lines.add("  " + row.tick + (row.fromProbe ? " " + tr("msg.satctrlcenter.row.probe") : "") + "  " + valueOf(row));
            lastTick = Math.max(lastTick, row.tick);
            listed++;
        }
        if (lastTick != Long.MIN_VALUE) {
            lines.add(tr("msg.satctrlcenter.tip.lastread") + " " + lastTick);
        }
        return lines;
    }
}
