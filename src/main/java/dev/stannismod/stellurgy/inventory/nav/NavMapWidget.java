package dev.stannismod.stellurgy.inventory.nav;

import com.github.stannismod.gext.api.IListener;
import com.github.stannismod.gext.components.GBasic;
import com.github.stannismod.gext.utils.Align;
import com.github.stannismod.gext.utils.Alignment;
import com.github.stannismod.gext.utils.Bound;
import dev.stannismod.stellurgy.api.Constants;
import dev.stannismod.stellurgy.navigation.NavClickLogic;
import dev.stannismod.stellurgy.navigation.NavMapClusters;
import dev.stannismod.stellurgy.navigation.NavMapProjection;
import dev.stannismod.stellurgy.navigation.NavLabelPlacement;
import dev.stannismod.stellurgy.navigation.NavScaleFormat;
import dev.stannismod.stellurgy.navigation.NavTextFit;
import dev.stannismod.stellurgy.navigation.NavWireMap;
import dev.stannismod.stellurgy.navigation.CrystalEntry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.resources.I18n;
import dev.stannismod.stellurgy.space.GalacticCoord;

import java.util.ArrayList;
import java.util.List;

/**
 * The star map canvas: the projection, the pins, the labels and the mouse gestures over them.
 *
 * <p>The camera this widget draws from lives on the screen, not here, so a window resize rebuilds
 * the widget without the pilot's view jumping; only the gesture state is the widget's own, because
 * a gesture ends when the button it started with comes up, and no gesture may survive a rebuild.
 * A drag that began on a button never reaches here at all — the gesture only starts when the press
 * landed inside the plot rectangle.</p>
 *
 * <p>A click and a pan are told apart by the gesture's own travel, accumulated as a sum of segment
 * lengths: a hand tremor of two 3-pixel steps must not cross the 4-pixel pan threshold the way a
 * sum of squares would. While the travel is still under the threshold the map holds still, so a
 * click's small wobble moves nothing; once past it, the drag pans (or rotates, in the 3D view) and
 * the release picks nothing.</p>
 */
public class NavMapWidget extends GBasic {

    /** The canvas width every projection constant is measured against. */
    static final int MAP_W = 388;
    /** The canvas height, HUD strip included. */
    static final int MAP_H = 208;
    /** Where the plot rectangle ends and the HUD strip begins. */
    static final int PLOT_H = 197;

    private static final int SPACE = 0xFF090E17;
    private static final int GRID = 0xFF152236;
    private static final int ORIGIN_CHART = 0xFF1F334E;
    private static final int ORIGIN_SYSTEM = 0xFF142134;
    private static final int HUD_BG = 0xFF101824;
    private static final int READY = 0xFF7BE495;
    private static final int CYAN = 0xFF8AD8FF;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int STAR_GOLD = 0xFFFFD966;
    private static final int STAR_HALO = 0x50FFD966;
    private static final int ROGUE_VIOLET = 0xFFB18CFF;
    private static final int GAS_ORANGE = 0xFFF0A030;
    private static final int MOON_GREY = 0xFFAFC0D2;
    private static final int TRIAD_X = 0xFF8585;
    private static final int TRIAD_Y = 0xFF7BE495;
    private static final int TRIAD_Z = 0xFF8AD8FF;
    private static final int BANNER_BORDER = 0xFF3B5066;
    private static final int BANNER_TEXT = 0xFFFFD966;

    /** The 3D triad's origin and arm length, canvas-local. */
    private static final int TRIAD_OX = 24;
    private static final int TRIAD_OY = 28;
    private static final double TRIAD_LEN = 15.0;

    /** The D3 wireframe box's half-extents in the active map unit. */
    private static final double D3_BOX_HALF = 14.0;
    private static final double D3_BOX_HALF_Y = 6.5;

    private final GuiNavigationComputer gui;

    private boolean gestureActive;
    private int gestureButton = -1;
    private double lastX;
    private double lastY;
    private double travel;
    private boolean panning;

    NavMapWidget(int screenX, int screenY, GuiNavigationComputer gui) {
        super(screenX, screenY, MAP_W, MAP_H, true, null, null, Bound.LEFT_TOP, Alignment.FIXED,
                0, 0, new ArrayList<IListener>());
        this.gui = gui;
    }

    // ─── Gestures ───────────────────────────────────────────────────────────────

    @Override
    public void onMousePressed(int mouseX, int mouseY, int mouseButton) {
        // A gesture only exists when it began inside the plot rectangle: the HUD strip belongs to
        // no pin, and no press outside the map may ever move the camera. No super call, so gext's
        // right-button context menu can never appear over the map.
        if (mouseX < 0 || mouseX >= MAP_W || mouseY < 0 || mouseY >= PLOT_H) {
            return;
        }
        gestureActive = true;
        gestureButton = mouseButton;
        travel = 0.0;
        panning = false;
        lastX = mouseX;
        lastY = mouseY;
    }

    @Override
    public void onMouseDragged(double mouseX, double mouseY, int mouseButton, double xAmount, double yAmount) {
        if (!gestureActive) {
            // A drag that started on a button or the HUD strip never moves the map camera.
            return;
        }
        double dx = mouseX - lastX;
        double dy = mouseY - lastY;
        lastX = mouseX;
        lastY = mouseY;
        // The layout delivers the button as -1 on pure motion events, so the drag is served by the
        // button the press armed, never by the event's own parameter.
        travel += Math.sqrt(dx * dx + dy * dy);
        if (!NavClickLogic.isPanTravel(travel)) {
            // Under the threshold this is a click's hand tremor; the map holds still beneath it.
            return;
        }
        panning = true;
        boolean rotate = gui.plane == NavMapProjection.Plane.D3
                && (gestureButton == 1 || (gestureButton == 0 && GuiScreen.isShiftKeyDown()));
        if (rotate) {
            gui.yawDeg = (gui.yawDeg + dx * 0.5) % 360.0;
            gui.pitchDeg = Math.max(-85.0, Math.min(85.0, gui.pitchDeg - dy * 0.5));
            return;
        }
        double scale = NavMapProjection.effectiveScale(gui.scaleMode, gui.chartPxPerLy, gui.systemPxPerAu);
        double[] d = NavMapProjection.panCameraDelta(dx, dy, scale, gui.plane, gui.yawDeg, gui.pitchDeg,
                gui.scaleMode, gui.navUnits);
        gui.camSecX += d[0];
        gui.camSecY += d[1];
        gui.camSecZ += d[2];
    }

    @Override
    public void onMouseReleased(int mouseX, int mouseY, int mouseButton) {
        if (!gestureActive || mouseButton != gestureButton) {
            return;
        }
        boolean clickEligible = !panning && mouseX >= 0 && mouseX < MAP_W && mouseY >= 0 && mouseY < PLOT_H;
        gestureActive = false;
        panning = false;
        if (!clickEligible || mouseButton != 0) {
            return;
        }
        GuiNavigationComputer.MapModel model = gui.buildMapModel();
        NavMapClusters.Cluster hit = NavMapClusters.hitClusterAt(model.visibleClusters, mouseX, mouseY);
        if (hit == null) {
            // A click on empty space breaks any double-click chain and selects nothing.
            gui.lastClickReleaseMs = -1L;
            gui.lastClickCrystalIndex = -1;
            return;
        }
        int selectedBefore = gui.selectedCrystalIndex;
        long nowMs = Minecraft.getSystemTime();
        NavClickLogic.Decision decision = NavClickLogic.decideOnRelease(clickEligible, selectedBefore,
                hit.labelEntryIndex, gui.lastClickReleaseMs, gui.lastClickCrystalIndex, nowMs);
        gui.selectedCrystalIndex = decision.newSelectedIndex;
        gui.navContainer.selectForInspection(decision.newSelectedIndex);
        if (decision.action == NavClickLogic.ACTION_PICK) {
            // The pick wire id is the one the Set-target button carries: the same server command.
            gui.sendWire(NavWireMap.wireIdForButtonTag(25).getAsInt(),
                    GuiNavigationComputer.intBytes(hit.labelEntryIndex));
        } else if (decision.action == NavClickLogic.ACTION_INSPECT) {
            gui.sendWire(NavWireMap.inspectWireId(),
                    GuiNavigationComputer.intBytes(hit.labelEntryIndex));
        }
        gui.lastClickReleaseMs = decision.newLastClickReleaseMs;
        gui.lastClickCrystalIndex = decision.newLastClickIndex;
    }

    @Override
    public void onMouseScrolled(int mouseX, int mouseY, double amountScrolled) {
        if (!intersectsInner(mouseX, mouseY) || mouseY >= PLOT_H || amountScrolled == 0.0) {
            return;
        }
        double factor = amountScrolled > 0.0 ? 1.2 : 1.0 / 1.2;
        double oldScale = NavMapProjection.effectiveScale(gui.scaleMode, gui.chartPxPerLy, gui.systemPxPerAu);
        double newScale;
        if (gui.scaleMode == NavMapProjection.ScaleMode.CHART) {
            newScale = Math.max(2.0, Math.min(120.0, oldScale * factor));
            gui.chartPxPerLy = newScale;
        } else {
            newScale = Math.max(24.0, Math.min(480.0, oldScale * factor));
            gui.systemPxPerAu = newScale;
        }
        if (newScale != oldScale) {
            // Zoom about the cursor: the world point under the cursor stays under it.
            double[] d = NavMapProjection.zoomCameraDelta(mouseX, mouseY, oldScale, newScale, gui.plane,
                    gui.yawDeg, gui.pitchDeg, gui.scaleMode, gui.navUnits);
            gui.camSecX += d[0];
            gui.camSecY += d[1];
            gui.camSecZ += d[2];
        }
    }

    // ─── Drawing ────────────────────────────────────────────────────────────────

    @Override
    public void draw(int mouseX, int mouseY, float partialTicks) {
        Gui.drawRect(0, 0, MAP_W, MAP_H, SPACE);
        GuiNavigationComputer.MapModel model = gui.buildMapModel();
        if (gui.plane == NavMapProjection.Plane.D3) {
            drawD3Wireframe(model.pxPerUnit);
        } else {
            drawFlatGrid(model.pxPerUnit);
            drawOriginLines(model.pxPerUnit);
        }
        if (model.shipKnown && model.targetKnown) {
            drawDashedLine(model.shipPoint[0], model.shipPoint[1], model.targetPoint[0], model.targetPoint[1], READY);
        }
        if (model.targetKnown) {
            drawReticle(model.targetPoint[0], model.targetPoint[1]);
        }
        if (model.shipKnown) {
            drawShipMarker(model.shipPoint[0], model.shipPoint[1]);
        }
        if (!model.hasShipCrystal) {
            drawEmptyCrystalBanner();
        }
        for (NavMapClusters.Cluster cluster : model.visibleClusters) {
            drawPinGlyph(model.entries.get(cluster.labelEntryIndex).kind(),
                    cluster.anchorMapX, cluster.anchorMapY);
        }
        for (NavLabelPlacement.PlacedLabel label : model.labelResult.placed) {
            Minecraft.getMinecraft().fontRenderer.drawString(label.text, label.x, label.y,
                    NavPalette.roleRgb(label.colorRole), false);
        }
        if (gui.plane == NavMapProjection.Plane.D3) {
            drawTriad();
        }
        drawHud(model);
    }

    /** The flat views' grid: unit-multiple lines through the lattice the camera sits in. */
    private void drawFlatGrid(double pxPerUnit) {
        double step = gui.scaleMode == NavMapProjection.ScaleMode.CHART
                ? NavScaleFormat.gridStepLy(gui.chartPxPerLy) : NavScaleFormat.gridStepAu(gui.systemPxPerAu);
        double camU = gui.navUnits.toUnit(firstAxisCamera(), gui.scaleMode);
        double camV = gui.navUnits.toUnit(secondAxisCamera(), gui.scaleMode);
        double cx = NavMapProjection.centreX(gui.plane);
        double cy = NavMapProjection.centreY(gui.plane);
        drawLatticeLines(step, camU, cx, pxPerUnit, true);
        drawLatticeLines(step, camV, cy, pxPerUnit, false);
    }

    /** The camera coordinate the plane's screen-x axis tracks (X in XZ/XY, Z in YZ). */
    private double firstAxisCamera() {
        return gui.plane == NavMapProjection.Plane.YZ ? gui.camSecZ : gui.camSecX;
    }

    /** The camera coordinate the plane's screen-y axis tracks (Z in XZ, Y in XY/YZ). */
    private double secondAxisCamera() {
        return gui.plane == NavMapProjection.Plane.XZ ? gui.camSecZ : gui.camSecY;
    }

    private void drawLatticeLines(double step, double camUnits, double centre, double pxPerUnit, boolean vertical) {
        int limit = vertical ? MAP_W : PLOT_H;
        int k = (int) Math.floor((camUnits - centre / pxPerUnit) / step) - 1;
        while (true) {
            double s = centre + (k * step - camUnits) * pxPerUnit;
            if (s >= limit) {
                break;
            }
            if (s >= 0.0) {
                int p = (int) Math.round(s);
                if (vertical) {
                    Gui.drawRect(p, 0, p + 1, PLOT_H, GRID);
                } else {
                    Gui.drawRect(0, p, MAP_W, p + 1, GRID);
                }
            }
            k++;
        }
    }

    /** The world-origin lines: the stronger pair the grid's own colour steps down from. */
    private void drawOriginLines(double pxPerUnit) {
        int colour = gui.scaleMode == NavMapProjection.ScaleMode.CHART ? ORIGIN_CHART : ORIGIN_SYSTEM;
        double cx = NavMapProjection.centreX(gui.plane);
        double cy = NavMapProjection.centreY(gui.plane);
        double u = gui.navUnits.toUnit(firstAxisCamera(), gui.scaleMode);
        double v = gui.navUnits.toUnit(secondAxisCamera(), gui.scaleMode);
        int ox = (int) Math.round(cx + (0.0 - u) * pxPerUnit);
        if (ox >= 0 && ox < MAP_W) {
            Gui.drawRect(ox, 0, ox + 1, PLOT_H, colour);
        }
        // The screen-y axis inverts in XY and YZ (up on screen is +Y in the world), so the world's
        // zero line lands on the opposite side of the centre there.
        double vDraw = gui.plane == NavMapProjection.Plane.XZ ? (0.0 - v) : (v - 0.0);
        int oy = (int) Math.round(cy + vDraw * pxPerUnit);
        if (oy >= 0 && oy < PLOT_H) {
            Gui.drawRect(0, oy, MAP_W, oy + 1, colour);
        }
    }

    /** The D3 view's wireframe box, standing in for the flat grid. */
    private void drawD3Wireframe(double pxPerUnit) {
        double[][] corners = new double[8][];
        int i = 0;
        for (int sy = -1; sy <= 1; sy += 2) {
            for (int sz = -1; sz <= 1; sz += 2) {
                for (int sx = -1; sx <= 1; sx += 2) {
                    corners[i++] = d3Point(sx * D3_BOX_HALF, sy * D3_BOX_HALF_Y, sz * D3_BOX_HALF, pxPerUnit);
                }
            }
        }
        // Corners are indexed by sign bits: 0..3 bottom (sy=-1), 4..7 top, x bit low, z bit high.
        int[][] edges = {
                {0, 1}, {1, 3}, {3, 2}, {2, 0},   // bottom rectangle
                {4, 5}, {5, 7}, {7, 6}, {6, 4},   // top rectangle
                {0, 4}, {1, 5}, {2, 6}, {3, 7},   // drop-lines joining the two
        };
        for (int[] edge : edges) {
            drawLine(corners[edge[0]][0], corners[edge[0]][1], corners[edge[1]][0], corners[edge[1]][1], GRID);
        }
    }

    /** One point of the D3 projection, camera-relative, in active units. */
    private double[] d3Point(double uX, double uY, double uZ, double pxPerUnit) {
        double yaw = Math.toRadians(gui.yawDeg);
        double pitch = Math.toRadians(gui.pitchDeg);
        double x1 = uX * Math.cos(yaw) - uZ * Math.sin(yaw);
        double z1 = uX * Math.sin(yaw) + uZ * Math.cos(yaw);
        double yUp = uY * Math.cos(pitch) - z1 * Math.sin(pitch);
        return new double[] {200.0 + x1 * pxPerUnit, 94.0 - yUp * pxPerUnit};
    }

    /** The D3 orientation triad: three 15 px arms along the projected world axes. */
    private void drawTriad() {
        double yaw = Math.toRadians(gui.yawDeg);
        double pitch = Math.toRadians(gui.pitchDeg);
        drawTriadArm(new double[] {Math.cos(yaw), Math.sin(yaw) * Math.sin(pitch)}, TRIAD_X, "X");
        drawTriadArm(new double[] {0.0, -Math.cos(pitch)}, TRIAD_Y, "Y");
        drawTriadArm(new double[] {-Math.sin(yaw), Math.cos(yaw) * Math.sin(pitch)}, TRIAD_Z, "Z");
    }

    private void drawTriadArm(double[] dir, int colour, String letter) {
        double len = Math.sqrt(dir[0] * dir[0] + dir[1] * dir[1]);
        if (len < 1e-9) {
            return;
        }
        double ux = dir[0] / len;
        double uy = dir[1] / len;
        double ex = TRIAD_OX + ux * TRIAD_LEN;
        double ey = TRIAD_OY + uy * TRIAD_LEN;
        drawLine(TRIAD_OX, TRIAD_OY, ex, ey, colour);
        Minecraft.getMinecraft().fontRenderer.drawString(letter,
                (float) (ex + ux * 5.0), (float) (ey + uy * 5.0), colour, false);
    }

    /** The target's reticle: a green ring with white cross ticks outside it. */
    private void drawReticle(double x, double y) {
        drawCircle(x, y, 5.0, READY);
        drawLine(x + 6.0, y, x + 11.0, y, WHITE);
        drawLine(x - 6.0, y, x - 11.0, y, WHITE);
        drawLine(x, y + 6.0, x, y + 11.0, WHITE);
        drawLine(x, y - 6.0, x, y - 11.0, WHITE);
    }

    /** The ship's own marker: a green diamond with a white centre pixel. */
    private void drawShipMarker(double x, double y) {
        drawLine(x, y - 8.0, x + 8.0, y, READY);
        drawLine(x + 8.0, y, x, y + 8.0, READY);
        drawLine(x, y + 8.0, x - 8.0, y, READY);
        drawLine(x - 8.0, y, x, y - 8.0, READY);
        int px = (int) Math.round(x);
        int py = (int) Math.round(y);
        Gui.drawRect(px, py, px + 1, py + 1, WHITE);
    }

    /** One pin's glyph, by the kind of the entry the cluster's label names. */
    private void drawPinGlyph(dev.stannismod.stellurgy.universe.SystemBodyKind kind, double x, double y) {
        if (kind == null) {
            drawDisc(x, y, 2.0, CYAN);
            return;
        }
        switch (kind) {
            case STAR:
                drawDisc(x, y, 3.0, STAR_GOLD);
                drawCircle(x, y, 5.0, STAR_HALO);
                drawLine(x, y, x, y - 7.0, STAR_GOLD);
                drawLine(x, y, x + 7.0, y, STAR_GOLD);
                drawLine(x, y, x, y + 7.0, STAR_GOLD);
                drawLine(x, y, x - 7.0, y, STAR_GOLD);
                break;
            case ROGUE_PLANET:
                drawLine(x, y - 4.0, x + 4.0, y, ROGUE_VIOLET);
                drawLine(x + 4.0, y, x, y + 4.0, ROGUE_VIOLET);
                drawLine(x, y + 4.0, x - 4.0, y, ROGUE_VIOLET);
                drawLine(x - 4.0, y, x, y - 4.0, ROGUE_VIOLET);
                break;
            case GAS_GIANT:
                drawDisc(x, y, 3.0, GAS_ORANGE);
                drawEllipse(x, y, 5.0, 3.0, GAS_ORANGE);
                break;
            case MOON:
                drawDisc(x, y, 2.0, MOON_GREY);
                break;
            default:
                drawDisc(x, y, 2.0, CYAN);
                break;
        }
    }

    private void drawEmptyCrystalBanner() {
        String text = I18n.format("msg.navcomputer.map_empty_crystal");
        int bw = Minecraft.getMinecraft().fontRenderer.getStringWidth(text) + 10;
        int bh = 16;
        int bx = (MAP_W - bw) / 2;
        int by = 64;
        Gui.drawRect(bx, by, bx + bw, by + bh, HUD_BG);
        Gui.drawRect(bx, by, bx + bw, by + 1, BANNER_BORDER);
        Gui.drawRect(bx, by + bh - 1, bx + bw, by + bh, BANNER_BORDER);
        Gui.drawRect(bx, by, bx + 1, by + bh, BANNER_BORDER);
        Gui.drawRect(bx + bw - 1, by, bx + bw, by + bh, BANNER_BORDER);
        Minecraft.getMinecraft().fontRenderer.drawString(text, bx + 5, by + (bh - 8) / 2, BANNER_TEXT, false);
    }

    /** The HUD strip: target on the left, scale on the right, painted over everything above it. */
    private void drawHud(GuiNavigationComputer.MapModel model) {
        Gui.drawRect(0, PLOT_H, MAP_W, MAP_H, HUD_BG);
        String left = I18n.format("msg.navcomputer.target") + " " + targetDisplayText();
        double step = gui.scaleMode == NavMapProjection.ScaleMode.CHART
                ? NavScaleFormat.gridStepLy(gui.chartPxPerLy) : NavScaleFormat.gridStepAu(gui.systemPxPerAu);
        String right = I18n.format(NavScaleFormat.hudScaleKey(gui.scaleMode),
                NavScaleFormat.gridStepLabel(step));
        net.minecraft.client.gui.FontRenderer font = Minecraft.getMinecraft().fontRenderer;
        int wR = font.getStringWidth(right);
        int wL = font.getStringWidth(left);
        if (wL + 8 + wR > MAP_W - 8) {
            left = NavTextFit.fitToWidth(left, MAP_W - 8 - wR - 8, font::getStringWidth);
        }
        if (!left.isEmpty()) {
            font.drawString(left, 4.0F, PLOT_H + 2.0F, NavPalette.roleRgb("text"), false);
        }
        font.drawString(right, (float) (MAP_W - 4 - wR), PLOT_H + 2.0F, NavPalette.roleRgb("muted"), false);
    }

    /** What the HUD calls the target: the picked entry's name where the crystal knows it. */
    private String targetDisplayText() {
        GalacticCoord target = gui.tile.getTarget();
        if (target == null) {
            return I18n.format("msg.navcomputer.notarget");
        }
        List<CrystalEntry> entries = gui.currentEntries();
        int targetDim = gui.tile.getTargetDim();
        for (CrystalEntry entry : entries) {
            boolean byCell = entry.coord() != null && target.cellKey().equals(entry.coord().cellKey());
            boolean byBody = entry.namesBody() && targetDim != Constants.INVALID_PLANET
                    && entry.dimId() == targetDim;
            if (byCell || byBody) {
                return entry.name() == null || entry.name().isEmpty() ? target.cellKey() : entry.name();
            }
        }
        return target.cellKey();
    }

    // ─── Point and line primitives (canvas-local) ───────────────────────────────

    private static void drawLine(double x0, double y0, double x1, double y1, int colour) {
        double dx = x1 - x0;
        double dy = y1 - y0;
        double len = Math.sqrt(dx * dx + dy * dy);
        if (len < 1e-9) {
            return;
        }
        double ux = dx / len;
        double uy = dy / len;
        for (double t = 0.0; t <= len; t += 1.0) {
            int px = (int) Math.round(x0 + ux * t);
            int py = (int) Math.round(y0 + uy * t);
            Gui.drawRect(px, py, px + 1, py + 1, colour);
        }
    }

    private static void drawDashedLine(double x0, double y0, double x1, double y1, int colour) {
        double dx = x1 - x0;
        double dy = y1 - y0;
        double len = Math.sqrt(dx * dx + dy * dy);
        if (len < 1e-9) {
            return;
        }
        double ux = dx / len;
        double uy = dy / len;
        // 2 px dash, 2 px gap, phased from the ship's marker outward.
        for (double t = 0.0; t < len; t += 4.0) {
            double dashEnd = Math.min(t + 2.0, len);
            for (double s = t; s < dashEnd; s += 1.0) {
                int px = (int) Math.round(x0 + ux * s);
                int py = (int) Math.round(y0 + uy * s);
                Gui.drawRect(px, py, px + 1, py + 1, colour);
            }
        }
    }

    private static void drawCircle(double cx, double cy, double r, int colour) {
        int steps = Math.max(10, (int) Math.ceil(2.0 * Math.PI * r));
        for (int i = 0; i < steps; i++) {
            double a = 2.0 * Math.PI * i / steps;
            int px = (int) Math.round(cx + r * Math.cos(a));
            int py = (int) Math.round(cy + r * Math.sin(a));
            Gui.drawRect(px, py, px + 1, py + 1, colour);
        }
    }

    private static void drawEllipse(double cx, double cy, double a, double b, int colour) {
        int steps = Math.max(12, (int) Math.ceil(Math.PI * (a + b)));
        for (int i = 0; i < steps; i++) {
            double t = 2.0 * Math.PI * i / steps;
            int px = (int) Math.round(cx + a * Math.cos(t));
            int py = (int) Math.round(cy + b * Math.sin(t));
            Gui.drawRect(px, py, px + 1, py + 1, colour);
        }
    }

    private static void drawDisc(double cx, double cy, double r, int colour) {
        for (int dy = -(int) Math.ceil(r); dy <= (int) Math.ceil(r); dy++) {
            double span = Math.sqrt(Math.max(0.0, r * r - (double) dy * dy));
            int x0 = (int) Math.round(cx - span);
            int x1 = (int) Math.round(cx + span);
            int yy = (int) Math.round(cy + dy);
            if (x1 >= x0) {
                Gui.drawRect(x0, yy, x1 + 1, yy + 1, colour);
            }
        }
    }
}
