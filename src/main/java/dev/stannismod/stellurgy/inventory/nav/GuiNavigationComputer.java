package dev.stannismod.stellurgy.inventory.nav;

import com.github.stannismod.gext.api.IGraphicsComponent;
import com.github.stannismod.gext.components.GButton;
import com.github.stannismod.gext.forge112.ExtendedGuiContainer;
import com.github.stannismod.gext.utils.FrameStack;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.client.KeyBindings;
import dev.stannismod.stellurgy.inventory.ContainerNavigationComputer;
import dev.stannismod.stellurgy.item.ItemMemoryCrystal;
import dev.stannismod.stellurgy.libvulpes.network.PacketHandler;
import dev.stannismod.stellurgy.libvulpes.network.PacketMachine;
import dev.stannismod.stellurgy.navigation.CrystalEntry;
import dev.stannismod.stellurgy.navigation.NavButtonLayout;
import dev.stannismod.stellurgy.navigation.NavCardFormat;
import dev.stannismod.stellurgy.navigation.NavDossierLines;
import dev.stannismod.stellurgy.navigation.NavForecastLines;
import dev.stannismod.stellurgy.navigation.NavInputValidation;
import dev.stannismod.stellurgy.navigation.NavLabelPlacement;
import dev.stannismod.stellurgy.navigation.NavLineSpec;
import dev.stannismod.stellurgy.navigation.NavMapClusters;
import dev.stannismod.stellurgy.navigation.NavMapProjection;
import dev.stannismod.stellurgy.navigation.NavSearch;
import dev.stannismod.stellurgy.navigation.NavWireMap;
import dev.stannismod.stellurgy.space.GalacticCoord;
import dev.stannismod.stellurgy.tile.TileNavigationComputer;
import dev.stannismod.stellurgy.universe.InfoTier;
import dev.stannismod.stellurgy.universe.PlanetInfoField;
import dev.stannismod.stellurgy.util.AstronomicalBodyHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.resources.I18n;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.text.TextFormatting;
import org.lwjgl.opengl.GL11;

import java.awt.Rectangle;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;

/**
 * The navigation computer's screen: one window that carries the star map, the selection card, the
 * forecast panel and the crystal slots, and turns the pilot's clicks into the machine's wire ids.
 *
 * <p>The screen owns the camera and the selection because they must survive a window resize, which
 * rebuilds every widget; the widgets own only what a rebuild may legitimately forget (a gesture in
 * flight, a text field's caret). Every button click goes through {@link NavWireMap} — button tags
 * and wire ids are two numbering families that merely overlap, and the one mapping between them is
 * the whole truth of which clicks reach the machine. Local-only view buttons change screen state
 * and send nothing.</p>
 *
 * <p>The frame pipeline is the vanilla container pipeline with the widget layer inserted between
 * the slot stacks and the cursor stack: chrome and slot frames, then vanilla slot rendering, then
 * the widget tree inside its own scissor region, then the forecast scrollbar, then the cursor stack,
 * then the vanilla item tooltip — so items never draw over widgets and widgets never draw over the
 * cursor.</p>
 */
public class GuiNavigationComputer extends ExtendedGuiContainer {

    /** The window's width in window-local pixels. */
    private static final int WINDOW_W = 616;
    /** The window's height in window-local pixels. */
    private static final int WINDOW_H = 346;

    /** The machine this screen drives; the same instance the container reads slots from. */
    final TileNavigationComputer tile;
    /** The container this screen was opened with. */
    final ContainerNavigationComputer navContainer;
    /** The projection's sector-per-unit ratios, built once from the mod's block constants. */
    final NavMapProjection.Units navUnits = new NavMapProjection.Units(
            AstronomicalBodyHelper.BLOCKS_PER_LIGHT_YEAR / (double) GalacticCoord.CELL,
            AstronomicalBodyHelper.BLOCKS_PER_AU / (double) GalacticCoord.CELL);

    // The camera lives on the screen so a resize (which rebuilds widgets) never jumps the view.
    /** The projection plane the map shows. */
    NavMapProjection.Plane plane = NavMapProjection.Plane.XZ;
    /** Whether the map is scaled in light-years or in AU. */
    NavMapProjection.ScaleMode scaleMode = NavMapProjection.ScaleMode.CHART;
    /** Chart zoom: pixels per light-year. */
    double chartPxPerLy = 12.0;
    /** System zoom: pixels per AU. */
    double systemPxPerAu = 96.0;
    /** The 3D view's yaw, degrees. */
    double yawDeg = -35.0;
    /** The 3D view's pitch, degrees, clamped to [-85, 85] by the gesture. */
    double pitchDeg = 28.0;
    /** The camera, in fractional sectors — never rounded, one sector is a millionth of a ly. */
    double camSecX;
    double camSecY;
    double camSecZ;
    private boolean cameraInitialised;

    /** The crystal entry the map highlights; -1 when nothing is selected. */
    int selectedCrystalIndex = -1;
    /** The double-click chain's state, owned here because the chain outlives widget rebuilds. */
    long lastClickReleaseMs = -1L;
    int lastClickCrystalIndex = -1;

    /** Which sector boxes failed strict parsing (bits 1/2/4 = X/Y/Z). */
    private int sectorErrorMask;
    /** Whether the channel box failed strict parsing. */
    private boolean channelError;
    /** The find cycle's query, match list and cursor. */
    private String searchCycleQuery;
    private List<Integer> searchMatches = new ArrayList<Integer>();
    private int searchPos = -1;
    private String searchStatusKind = "";
    /** The forecast scroll, tracked so a resize restores what the pilot scrolled to. */
    private int forecastScrollOffset;
    private boolean forecastBottomPinned = true;

    /** The text box receiving keystrokes; null when the pilot's focus is on the inventory. */
    private NavTextBox focusedBox;

    // Widget references, rebuilt by initLayout on every window resize.
    private NavMapWidget mapWidget;
    private NavForecastBox forecastBox;
    private NavTextBox boxSearch;
    private NavTextBox boxX;
    private NavTextBox boxY;
    private NavTextBox boxZ;
    private NavTextBox boxCh;
    private NavButton btnChart;
    private NavButton btnSystem;
    private NavButton btnShip;
    private NavButton btnPlane;
    private NavButton btnFind;
    private NavButton btnAim;
    private NavButton btnSetTarget;
    private NavButton btnClearTarget;
    private NavButton armBtn;
    private NavButton btnCopy;
    private NavButton btnErase;
    private NavButton btnSync;
    private NavButton skyLabelsBtn;
    private NavTextLine title;
    private NavTextLine linkStatus;
    private NavTextLine crystalPins;
    private NavTextLine searchStatus;
    private NavTextLine sectorHint;
    private NavTextLine selName;
    private NavTextLine selKind;
    private NavTextLine selTier;
    private NavTextLine selDist;
    private NavTextLine selCell;
    private NavTextLine dossier1;
    private NavTextLine dossier2;
    private NavTextLine dossier3;
    private NavTextLine dossier4;
    private NavTextLine forecastHdr;
    private NavTextLine helmHint;
    private NavTextLine slotFromLabel;
    private NavTextLine slotShipLabel;
    private NavTextLine channelLabel;

    public GuiNavigationComputer(EntityPlayer player, TileNavigationComputer tile) {
        super(new ContainerNavigationComputer(player, tile));
        this.tile = tile;
        this.navContainer = (ContainerNavigationComputer) this.inventorySlots;
        // Vanilla defaults to 176x166; the nav window is far larger, and guiLeft/guiTop are
        // computed from these fields inside initGui, which runs after this constructor.
        this.xSize = WINDOW_W;
        this.ySize = WINDOW_H;
    }

    // ─── Widget tree ─────────────────────────────────────────────────────────────

    @Override
    public void initLayout() {
        if (!cameraInitialised) {
            GalacticCoord ship = tile.syncedShipCoord();
            if (ship != null) {
                camSecX = NavMapProjection.galacticSectorsOf(ship)[0];
                camSecY = NavMapProjection.galacticSectorsOf(ship)[1];
                camSecZ = NavMapProjection.galacticSectorsOf(ship)[2];
            }
            cameraInitialised = true;
        }
        // Typed text and the forecast scroll belong to the pilot, not to the widget instances a
        // rebuild discards, so both are carried across the rebuild explicitly.
        String prevSearch = boxSearch == null ? "" : boxSearch.getText();
        String prevX = boxX == null ? "" : boxX.getText();
        String prevY = boxY == null ? "" : boxY.getText();
        String prevZ = boxZ == null ? "" : boxZ.getText();
        String prevCh = boxCh == null ? "" : boxCh.getText();
        buildWidgets();
        boxSearch.setText(prevSearch);
        boxX.setText(prevX);
        boxY.setText(prevY);
        boxZ.setText(prevZ);
        boxCh.setText(prevCh);
        forecastBox.restoreScroll(forecastScrollOffset, forecastBottomPinned);
        syncWidgetContents();
    }

    private void buildWidgets() {
        int ox = this.guiLeft;
        int oy = this.guiTop;
        Map<String, NavButtonLayout.Placement> buttons = new HashMap<String, NavButtonLayout.Placement>();
        for (NavButtonLayout.Placement p : NavButtonLayout.placements()) {
            buttons.put(p.name, p);
        }
        title = addTextLine("title", ox + 12, oy + 6, 220, 10);
        linkStatus = addTextLine("link_status", ox + 260, oy + 6, 236, 10);
        skyLabelsBtn = addLayoutButton(buttons, "sky_labels", NavButton.Style.NORMAL, "msg.navcomputer.labelson");
        mapWidget = new NavMapWidget(ox + 8, oy + 24, this);
        addWidget("map_canvas", mapWidget);
        btnChart = addLayoutButton(buttons, "btn_chart", NavButton.Style.NORMAL, "msg.navcomputer.map_chart");
        btnSystem = addLayoutButton(buttons, "btn_system", NavButton.Style.NORMAL, "msg.navcomputer.map_system");
        btnShip = addLayoutButton(buttons, "btn_ship", NavButton.Style.NORMAL, "msg.navcomputer.map_ship");
        btnPlane = addLayoutButton(buttons, "btn_plane", NavButton.Style.NORMAL, "msg.navcomputer.proj_xz");
        crystalPins = addTextLine("crystal_pins", ox + 258, oy + 240, 136, 10);
        boxSearch = addTextBox("box_search", 100, ox + 8, oy + 258, 148, 18, 4, 64,
                I18n.format("msg.navcomputer.search_hint"));
        btnFind = addLayoutButton(buttons, "btn_find", NavButton.Style.NORMAL, "msg.navcomputer.find");
        searchStatus = addTextLine("search_status", ox + 216, oy + 262, 178, 10);
        boxX = addTextBox("box_x", 101, ox + 8, oy + 280, 72, 18, 3, 20, "X");
        boxY = addTextBox("box_y", 102, ox + 84, oy + 280, 72, 18, 3, 20, "Y");
        boxZ = addTextBox("box_z", 103, ox + 160, oy + 280, 72, 18, 3, 20, "Z");
        btnAim = addLayoutButton(buttons, "btn_aim", NavButton.Style.NORMAL, "msg.navcomputer.aim");
        sectorHint = addTextLine("sector_hint", ox + 290, oy + 284, 104, 10);
        selName = addTextLine("sel_name", ox + 408, oy + 28, 192, 10);
        selKind = addTextLine("sel_kind", ox + 408, oy + 39, 192, 10);
        selTier = addTextLine("sel_tier", ox + 408, oy + 50, 192, 10);
        selDist = addTextLine("sel_dist", ox + 408, oy + 61, 192, 10);
        selCell = addTextLine("sel_cell", ox + 408, oy + 72, 192, 10);
        dossier1 = addTextLine("dossier_1", ox + 408, oy + 88, 192, 10);
        dossier2 = addTextLine("dossier_2", ox + 408, oy + 99, 192, 10);
        dossier3 = addTextLine("dossier_3", ox + 408, oy + 110, 192, 10);
        dossier4 = addTextLine("dossier_4", ox + 408, oy + 121, 192, 10);
        btnSetTarget = addLayoutButton(buttons, "btn_set_target", NavButton.Style.NORMAL, "msg.navcomputer.set_target");
        btnSetTarget.setEnabled(false);
        btnClearTarget = addLayoutButton(buttons, "btn_clear_target", NavButton.Style.NORMAL, "msg.navcomputer.cleartarget");
        forecastHdr = addTextLine("forecast_hdr", ox + 408, oy + 168, 192, 10);
        forecastBox = new NavForecastBox(ox + 408, oy + 180, 192, 74);
        addWidget("forecast_box", forecastBox);
        armBtn = addLayoutButton(buttons, "arm", NavButton.Style.NORMAL, "msg.navcomputer.arm");
        helmHint = addTextLine("helm_hint", ox + 404, oy + 286, 202, 10);
        slotFromLabel = addTextLine("slot_from_label", ox + 13, oy + 307, 42, 10);
        slotShipLabel = addTextLine("slot_ship_label", ox + 105, oy + 307, 40, 10);
        channelLabel = addTextLine("channel_label", ox + 199, oy + 307, 170, 10);
        btnCopy = addLayoutButton(buttons, "copy", NavButton.Style.NORMAL, "msg.navcomputer.copy");
        btnErase = addLayoutButton(buttons, "erase_source", NavButton.Style.DANGER, "msg.navcomputer.erase");
        boxCh = addTextBox("box_ch", 104, ox + 199, oy + 320, 74, 18, 3, 11, "");
        btnSync = addLayoutButton(buttons, "sync", NavButton.Style.NORMAL, "msg.navcomputer.sync");
    }

    private void addWidget(String name, IGraphicsComponent component) {
        layout().addComponent(name, component);
        component.init();
    }

    private NavTextLine addTextLine(String name, int x, int y, int w, int h) {
        NavTextLine line = new NavTextLine(x, y, w, h);
        addWidget(name, line);
        return line;
    }

    private NavButton addButton(String name, int x, int y, int w, int h, int tag,
                                NavButton.Style style, String captionKey) {
        NavButton button = new NavButton(x, y, w, h, tag, style);
        button.setCaption(I18n.format(captionKey));
        button.setAction(this::onButtonClicked);
        addWidget(name, button);
        return button;
    }

    private NavTextBox addTextBox(String name, int fieldId, int x, int y, int w, int h,
                                  int xoff, int maxLen, String hint) {
        NavTextBox box = new NavTextBox(fieldId, x, y, w, h, xoff, maxLen, hint, "", this);
        addWidget(name, box);
        return box;
    }

    private NavButton addLayoutButton(Map<String, NavButtonLayout.Placement> buttons, String name,
                                      NavButton.Style style, String captionKey) {
        NavButtonLayout.Placement p = buttons.get(name);
        return addButton(p.name, guiLeft + p.x, guiTop + p.y, p.width, p.height, p.tag, style, captionKey);
    }

    // ─── State → widgets ─────────────────────────────────────────────────────────

    /**
     * Push the screen's state into the widgets. Pure text/style updates, no GL, no packets — the
     * frame calls it once before drawing, and every local-only button calls it after changing
     * state, so a widget never shows a state the screen has already left.
     */
    private void syncWidgetContents() {
        List<CrystalEntry> entries = currentEntries();
        if (selectedCrystalIndex >= entries.size()) {
            selectedCrystalIndex = -1;
        }
        if (navContainer.getInspectedCrystalIndex() != selectedCrystalIndex) {
            navContainer.selectForInspection(selectedCrystalIndex);
        }
        btnSetTarget.setEnabled(selectedCrystalIndex >= 0);

        NBTTagCompound forecast = tile.syncedForecastData();
        boolean snapshotPresent = forecast.hasKey("linked");
        boolean linked = snapshotPresent ? forecast.getBoolean("linked") : tile.isLinked();

        title.setText(I18n.format("tile.navigationComputer.name"), NavPalette.roleRgb("text"));
        linkStatus.setText(
                linked ? I18n.format("msg.navcomputer.linked") : I18n.format("msg.navcomputer.notonship"),
                linked ? NavPalette.roleRgb("ready") : NavPalette.roleRgb("hard"));
        skyLabelsBtn.setCaption(I18n.format(
                tile.skyLabelsEnabled() ? "msg.navcomputer.labelsoff" : "msg.navcomputer.labelson"));
        armBtn.setCaption(I18n.format(tile.isArmed() ? "msg.navcomputer.disarm" : "msg.navcomputer.arm"));
        armBtn.setStyle(tile.isArmed() ? NavButton.Style.ARM : NavButton.Style.NORMAL);
        btnChart.setStyle(scaleMode == NavMapProjection.ScaleMode.CHART
                ? NavButton.Style.SELECTED : NavButton.Style.NORMAL);
        btnSystem.setStyle(scaleMode == NavMapProjection.ScaleMode.SYSTEM
                ? NavButton.Style.SELECTED : NavButton.Style.NORMAL);
        btnPlane.setCaption(I18n.format(planeCaptionKey()));
        // Erase destroys the source crystal's recording; it is always the danger state.
        btnErase.setStyle(NavButton.Style.DANGER);
        crystalPins.setText(I18n.format("msg.navcomputer.map_pins", Integer.toString(entries.size())),
                NavPalette.roleRgb("muted"));
        if ("match".equals(searchStatusKind)) {
            searchStatus.setText(I18n.format("msg.navcomputer.match",
                            Integer.toString(searchPos + 1), Integer.toString(searchMatches.size())),
                    NavPalette.roleRgb("accent"));
        } else if ("no_match".equals(searchStatusKind)) {
            searchStatus.setText(I18n.format("msg.navcomputer.no_match"), NavPalette.roleRgb("adv"));
        } else {
            searchStatus.setText("", NavPalette.roleRgb("muted"));
        }
        sectorHint.setText(
                sectorErrorMask == 0 ? I18n.format("msg.navcomputer.sector_hint")
                        : I18n.format("msg.navcomputer.invalid_sector"),
                sectorErrorMask == 0 ? NavPalette.roleRgb("muted") : NavPalette.roleRgb("hard"));
        channelLabel.setText(
                !channelError ? I18n.format("msg.navcomputer.channel_label")
                        : I18n.format("msg.navcomputer.invalid_channel"),
                !channelError ? NavPalette.roleRgb("muted") : NavPalette.roleRgb("hard"));
        syncCard(entries);
        syncDossier();
        boxX.setInvalid((sectorErrorMask & 1) != 0);
        boxY.setInvalid((sectorErrorMask & 2) != 0);
        boxZ.setInvalid((sectorErrorMask & 4) != 0);
        boxCh.setInvalid(channelError);
        boxSearch.setInvalid(false);
        slotFromLabel.setText(I18n.format("msg.navcomputer.slot_source"), NavPalette.roleRgb("muted"));
        slotShipLabel.setText(I18n.format("msg.navcomputer.map_ship"), NavPalette.roleRgb("muted"));
        forecastHdr.setText(I18n.format("msg.navcomputer.forecast_hdr"), NavPalette.roleRgb("muted"));
        helmHint.setText(I18n.format("msg.navcomputer.helm_hint", KeyBindings.jumpTriggerDisplayName()),
                NavPalette.roleRgb("muted"));
        forecastBox.setForecastLines(
                NavForecastLines.build(buildForecastInput(forecast)), key -> I18n.format(key));
        forecastScrollOffset = forecastBox.getScrollOffset();
        forecastBottomPinned = forecastBox.isBottomPinned();
    }

    private String planeCaptionKey() {
        switch (plane) {
            case XY:
                return "msg.navcomputer.proj_xy";
            case YZ:
                return "msg.navcomputer.proj_yz";
            case D3:
                return "msg.navcomputer.proj_3d";
            default:
                return "msg.navcomputer.proj_xz";
        }
    }

    private void syncCard(List<CrystalEntry> entries) {
        CrystalEntry selected = selectedCrystalIndex >= 0 && selectedCrystalIndex < entries.size()
                ? entries.get(selectedCrystalIndex) : null;
        if (selected == null) {
            selName.setText(I18n.format("msg.navcomputer.nothing_selected"), NavPalette.roleRgb("muted"));
            selKind.setText(I18n.format("msg.navcomputer.sel_hint"), NavPalette.roleRgb("muted"));
            selTier.setText("", NavPalette.roleRgb("muted"));
            selDist.setText("", NavPalette.roleRgb("muted"));
            selCell.setText("", NavPalette.roleRgb("muted"));
            return;
        }
        selName.setText(
                selected.name() != null && !selected.name().isEmpty()
                        ? selected.name() : selected.coord().cellKey(),
                NavPalette.roleRgb("accent"));
        selKind.setText(I18n.format("msg.navcomputer.kind_fmt",
                        I18n.format(NavCardFormat.kindKey(selected.kind()))),
                NavPalette.roleRgb("text"));
        InfoTier tier = navContainer.getInspectedTier();
        Map<PlanetInfoField, String> fields = navContainer.getInspectedFields();
        selTier.setText(tier != null && fields != null
                        ? I18n.format("msg.navcomputer.tier_fmt", I18n.format(NavCardFormat.tierKey(tier)))
                        : "",
                NavPalette.roleRgb("text"));
        NavLineSpec distance = NavCardFormat.distanceLineSpec(tile.syncedShipCoord(), selected.coord(),
                AstronomicalBodyHelper.BLOCKS_PER_AU, AstronomicalBodyHelper.BLOCKS_PER_LIGHT_YEAR);
        selDist.setText(distance.render(key -> I18n.format(key)), NavPalette.roleRgb(distance.colorRole()));
        selCell.setText(I18n.format("msg.navcomputer.cell_fmt", selected.coord().cellKey()),
                NavPalette.roleRgb("muted"));
    }

    private void syncDossier() {
        List<NavLineSpec> dossier = NavDossierLines.pack(
                navContainer.getInspectedTier(), navContainer.getInspectedFields());
        NavTextLine[] lines = { dossier1, dossier2, dossier3, dossier4 };
        for (int i = 0; i < lines.length; i++) {
            if (i == 0 && dossier.isEmpty()) {
                lines[0].setText(I18n.format("msg.navcomputer.no_survey"), NavPalette.roleRgb("muted"));
            } else if (i < dossier.size()) {
                lines[i].setText(dossier.get(i).render(key -> I18n.format(key)), NavPalette.roleRgb("text"));
            } else {
                lines[i].setText("", NavPalette.roleRgb("text"));
            }
        }
    }

    /**
     * The forecast's input, read from the synced snapshot NBT. Absent keys carry the NBT defaults
     * (0/false), which the forecast law never shows: every line it draws is gated on the flag that
     * says the number behind it exists.
     */
    private NavForecastLines.NavForecastInput buildForecastInput(NBTTagCompound forecast) {
        boolean snapshotPresent = forecast.hasKey("linked");
        boolean linked = snapshotPresent ? forecast.getBoolean("linked") : tile.isLinked();
        boolean hasCooldown = forecast.getBoolean("hasCooldown");
        boolean hasTarget = forecast.getBoolean("hasTarget");
        boolean directCrossing = forecast.getBoolean("directCrossing");
        boolean hasEta = forecast.getBoolean("hasEta");
        boolean hasFlightCost = forecast.getBoolean("hasFlightCost");
        boolean hasHullExposed = forecast.getBoolean("hasHullExposed");
        return new NavForecastLines.NavForecastInput(
                snapshotPresent, linked,
                forecast.getLong("drivePower"), forecast.getLong("capCharge"), forecast.getLong("burstCost"),
                forecast.getInteger("capCount"), forecast.getLong("capCapacity"),
                hasCooldown, forecast.getLong("cooldownSec"),
                hasTarget, directCrossing,
                hasEta, forecast.getLong("etaSec"),
                hasFlightCost, forecast.getLong("storedEnergy"), forecast.getLong("flightCost"),
                hasHullExposed, forecast.getLong("uncoveredBlocks"),
                forecast.hasKey("verdictKey") ? forecast.getString("verdictKey") : null,
                forecast.hasKey("verdictTone") ? forecast.getInteger("verdictTone") : 0);
    }

    /** The entries the ship crystal in the Ship slot records; empty when no crystal is slotted. */
    List<CrystalEntry> currentEntries() {
        ItemStack stack = navContainer.getSlot(1).getStack();
        if (!ItemMemoryCrystal.isCrystal(stack)) {
            return Collections.emptyList();
        }
        return ItemMemoryCrystal.memoryOf(stack).list();
    }

    // ─── Buttons ─────────────────────────────────────────────────────────────────

    private void onButtonClicked(GButton button) {
        int tag = button.getTag();
        if (tag == 20) {
            scaleMode = NavMapProjection.ScaleMode.CHART;
            syncWidgetContents();
            return;
        }
        if (tag == 21) {
            scaleMode = NavMapProjection.ScaleMode.SYSTEM; if (plane == NavMapProjection.Plane.D3) plane = NavMapProjection.Plane.XZ;
            syncWidgetContents();
            return;
        }
        if (tag == 22) {
            GalacticCoord ship = tile.syncedShipCoord();
            if (ship != null) {
                camSecX = NavMapProjection.galacticSectorsOf(ship)[0];
                camSecY = NavMapProjection.galacticSectorsOf(ship)[1];
                camSecZ = NavMapProjection.galacticSectorsOf(ship)[2];
            }
            syncWidgetContents();
            return;
        }
        if (tag == 23) {
            plane = plane == NavMapProjection.Plane.XZ ? NavMapProjection.Plane.XY
                    : plane == NavMapProjection.Plane.XY ? NavMapProjection.Plane.YZ
                    : plane == NavMapProjection.Plane.YZ ? NavMapProjection.Plane.D3
                    : NavMapProjection.Plane.XZ;
            syncWidgetContents();
            return;
        }
        if (tag == 24) {
            onFindClicked();
            return;
        }
        if (tag == 25) {
            List<CrystalEntry> entries = currentEntries();
            if (selectedCrystalIndex < 0 || selectedCrystalIndex >= entries.size()) {
                return;
            }
            sendWire(NavWireMap.wireIdForButtonTag(25).getAsInt(), intBytes(selectedCrystalIndex));
            return;
        }
        if (tag == 3) {
            sectorErrorMask = NavInputValidation.sectorErrorMask(boxX.getText(), boxY.getText(), boxZ.getText());
            if (sectorErrorMask != 0) {
                syncWidgetContents();
                return;
            }
            long sx = NavInputValidation.parseLongStrict(boxX.getText()).getAsLong();
            long sy = NavInputValidation.parseLongStrict(boxY.getText()).getAsLong();
            long sz = NavInputValidation.parseLongStrict(boxZ.getText()).getAsLong();
            sendWire(NavWireMap.wireIdForButtonTag(3).getAsInt(),
                    ByteBuffer.allocate(24).putLong(sx).putLong(sy).putLong(sz).array());
            return;
        }
        if (tag == 4) {
            OptionalInt channel = NavInputValidation.parseChannelStrict(boxCh.getText());
            if (!channel.isPresent()) {
                channelError = true;
                syncWidgetContents();
                return;
            }
            channelError = false;
            sendWire(NavWireMap.wireIdForButtonTag(4).getAsInt(), intBytes(channel.getAsInt()));
            return;
        }
        // Machine commands (copy, erase, clear target, arm, sky labels): the wire map is the one
        // authority; a tag with no wire id sends nothing, and the server's reply updates the state.
        OptionalInt wireId = NavWireMap.wireIdForButtonTag(tag);
        if (wireId.isPresent()) {
            sendWire(wireId.getAsInt(), new byte[0]);
        }
    }

    /**
     * The find button: match names on the ship crystal, cycle the cursor through the matches and
     * centre the camera on each in turn. An empty query is not a request to select everything, so
     * it clears the cycle and sends nothing.
     */
    private void onFindClicked() {
        List<CrystalEntry> entries = currentEntries();
        String rawQuery = boxSearch.getText();
        String query = rawQuery == null ? "" : rawQuery.trim();
        if (query.isEmpty()) {
            searchCycleQuery = null;
            searchMatches = new ArrayList<Integer>();
            searchPos = -1;
            searchStatusKind = "";
            syncWidgetContents();
            return;
        }
        List<Integer> matches = NavSearch.match(entries, query);
        if (matches.isEmpty()) {
            searchCycleQuery = query;
            searchMatches = matches;
            searchPos = 0;
            searchStatusKind = "no_match";
            syncWidgetContents();
            return;
        }
        if (query.equals(searchCycleQuery) && searchMatches.equals(matches)) {
            searchPos = (searchPos + 1) % matches.size();
        } else {
            searchCycleQuery = query;
            searchMatches = matches;
            searchPos = 0;
        }
        int idx = matches.get(searchPos);
        selectedCrystalIndex = idx;
        navContainer.selectForInspection(idx);
        GalacticCoord coord = entries.get(idx).coord();
        camSecX = NavMapProjection.galacticSectorsOf(coord)[0];
        camSecY = NavMapProjection.galacticSectorsOf(coord)[1];
        camSecZ = NavMapProjection.galacticSectorsOf(coord)[2];
        searchStatusKind = "match";
        sendWire(NavWireMap.inspectWireId(), intBytes(idx));
        syncWidgetContents();
    }

    // ─── Wire ────────────────────────────────────────────────────────────────────

    /** Send one machine packet with the given wire id and payload. */
    void sendWire(int wireId, byte[] payload) {
        PacketHandler.sendToServer(PacketMachine.withPayload(tile, (byte) wireId, payload));
    }

    /** One int as a 4-byte big-endian payload. */
    static byte[] intBytes(int value) {
        return ByteBuffer.allocate(4).putInt(value).array();
    }

    // ─── Keyboard and mouse focus ────────────────────────────────────────────────

    /**
     * Focus routing: while a text box holds focus, every keystroke belongs to it — not to the
     * inventory, so E and Q never reach the hotbar and the screen stays open. Only with no box
     * focused do the vanilla container keys apply (E closes, hotbar keys work). Escape always
     * closes, focus or not.
     */
    @Override
    protected void keyTyped(char typedChar, int keyCode) throws IOException {
        if (keyCode == 1) {
            this.mc.player.closeScreen();
            return;
        } else if (this.focusedBox != null) {
            this.focusedBox.field.textboxKeyTyped(typedChar, keyCode);
            return;
        } else {
            super.keyTyped(typedChar, keyCode);
        }
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        // super runs the vanilla slot click and hands the press to the widget tree, which lets a
        // clicked box focus itself; what is left for here is taking focus AWAY from a box whose
        // rectangle the click landed outside of.
        super.mouseClicked(mouseX, mouseY, mouseButton);
        if (mouseButton != 0) {
            return;
        }
        NavTextBox newFocus = null;
        for (NavTextBox box : allBoxes()) {
            boolean inside = mouseX >= box.getAbsoluteX() && mouseX < box.getAbsoluteX() + box.getWidth()
                    && mouseY >= box.getAbsoluteY() && mouseY < box.getAbsoluteY() + box.getHeight();
            if (inside) {
                newFocus = box;
            }
        }
        setFocusedBox(newFocus);
    }

    private NavTextBox[] allBoxes() {
        return new NavTextBox[] { boxSearch, boxX, boxY, boxZ, boxCh };
    }

    /** Move the keystroke focus to {@code box}; null hands the keyboard back to the inventory. */
    void setFocusedBox(NavTextBox box) {
        if (focusedBox != null && focusedBox != box) {
            focusedBox.field.setFocused(false);
        }
        focusedBox = box;
        if (box != null) {
            box.field.setFocused(true);
        }
    }

    // ─── Map model ───────────────────────────────────────────────────────────────

    /**
     * Everything the map's draw and the report read, computed fresh from the current camera and
     * crystal: the clusters, the visible slice, the placed labels. Built per call and never
     * cached, so the report and the frame can never disagree about which model they saw.
     */
    GuiNavigationComputer.MapModel buildMapModel() {
        List<CrystalEntry> entries = currentEntries();
        double pxPerUnit = NavMapProjection.effectiveScale(scaleMode, chartPxPerLy, systemPxPerAu);
        NavMapClusters.PointProjector projector = coord -> NavMapProjection.project(coord,
                camSecX, camSecY, camSecZ, plane, pxPerUnit, scaleMode, navUnits, yawDeg, pitchDeg);
        List<NavMapClusters.Cluster> allClusters = NavMapClusters.build(entries, projector);
        List<NavMapClusters.Cluster> visibleClusters = new ArrayList<NavMapClusters.Cluster>();
        for (NavMapClusters.Cluster cluster : allClusters) {
            if (cluster.insidePlot) {
                visibleClusters.add(cluster);
            }
        }
        GalacticCoord shipCoord = tile.syncedShipCoord();
        boolean shipKnown = shipCoord != null;
        double[] shipPoint = shipKnown ? projector.project(shipCoord) : null;
        GalacticCoord targetCoord = tile.getTarget();
        boolean targetKnown = targetCoord != null;
        double[] targetPoint = targetKnown ? projector.project(targetCoord) : null;

        NavMapClusters.Cluster selectedCluster = null;
        if (selectedCrystalIndex >= 0 && selectedCrystalIndex < entries.size()) {
            for (NavMapClusters.Cluster cluster : visibleClusters) {
                if (cluster.members.contains(Integer.valueOf(selectedCrystalIndex))) {
                    selectedCluster = cluster;
                    break;
                }
            }
        }
        List<NavLabelPlacement.LabelJob> jobs = new ArrayList<NavLabelPlacement.LabelJob>();
        List<double[]> pinPoints = new ArrayList<double[]>();
        for (NavMapClusters.Cluster cluster : visibleClusters) {
            pinPoints.add(new double[] { cluster.anchorMapX, cluster.anchorMapY });
        }
        if (shipPoint != null) {
            pinPoints.add(shipPoint);
        }
        if (targetPoint != null) {
            pinPoints.add(targetPoint);
        }
        // The selected cluster's own label is P0; the ship's label is P1; every other visible
        // cluster's label is P2. The selected cluster gets no P2 job, so a cluster's labelEntryIndex
        // is carried by at most one job and the placed label can always be traced back.
        if (selectedCluster != null) {
            jobs.add(new NavLabelPlacement.LabelJob(0,
                    NavMapClusters.labelTextFor(selectedCluster, entries),
                    selectedCluster.anchorMapX, selectedCluster.anchorMapY,
                    9, "accent", true, selectedCluster.labelEntryIndex));
        }
        if (shipPoint != null && shipPoint[0] >= 0.0 && shipPoint[0] < 388.0
                && shipPoint[1] >= 0.0 && shipPoint[1] < 197.0) {
            jobs.add(new NavLabelPlacement.LabelJob(1, I18n.format("msg.navcomputer.map_ship"),
                    shipPoint[0], shipPoint[1], 8, "ready", false, -1));
        }
        for (NavMapClusters.Cluster cluster : visibleClusters) {
            if (cluster == selectedCluster) {
                continue;
            }
            String base = NavMapClusters.labelTextFor(cluster, entries);
            String text = cluster.members.size() > 1 ? base + " x" + cluster.members.size() : base;
            jobs.add(new NavLabelPlacement.LabelJob(2, text,
                    cluster.anchorMapX, cluster.anchorMapY, 8, "text", false, cluster.labelEntryIndex));
        }
        // In the 3D view the orientation triad occupies the map's top-left corner, so labels keep
        // out of its rectangle; the flat views have no such fixture.
        List<int[]> extraOccupied = new ArrayList<int[]>();
        if (plane == NavMapProjection.Plane.D3) {
            extraOccupied.add(new int[] { 4, 6, 46, 44 });
        }
        NavLabelPlacement.Result labelResult = NavLabelPlacement.placeAll(jobs,
                new int[] { 3, 3, 382, 192 }, extraOccupied, pinPoints,
                Minecraft.getMinecraft().fontRenderer::getStringWidth);
        return new MapModel(entries, allClusters, visibleClusters, labelResult,
                shipKnown, shipPoint, targetKnown, targetPoint, pxPerUnit,
                ItemMemoryCrystal.isCrystal(navContainer.getSlot(1).getStack()));
    }

    /** One frame's map geometry: the clusters, the visible slice and the placed labels. */
    static final class MapModel {
        final List<CrystalEntry> entries;
        final List<NavMapClusters.Cluster> allClusters;
        final List<NavMapClusters.Cluster> visibleClusters;
        final NavLabelPlacement.Result labelResult;
        final boolean shipKnown;
        final double[] shipPoint;
        final boolean targetKnown;
        final double[] targetPoint;
        final double pxPerUnit;
        final boolean hasShipCrystal;

        MapModel(List<CrystalEntry> entries, List<NavMapClusters.Cluster> allClusters,
                 List<NavMapClusters.Cluster> visibleClusters, NavLabelPlacement.Result labelResult,
                 boolean shipKnown, double[] shipPoint, boolean targetKnown, double[] targetPoint,
                 double pxPerUnit, boolean hasShipCrystal) {
            this.entries = entries;
            this.allClusters = allClusters;
            this.visibleClusters = visibleClusters;
            this.labelResult = labelResult;
            this.shipKnown = shipKnown;
            this.shipPoint = shipPoint;
            this.targetKnown = targetKnown;
            this.targetPoint = targetPoint;
            this.pxPerUnit = pxPerUnit;
            this.hasShipCrystal = hasShipCrystal;
        }
    }

    // ─── Report ──────────────────────────────────────────────────────────────────

    /**
     * A read-only JSON snapshot of the map's current geometry and the synced forecast verdict,
     * computed fresh on the client thread. Never mutates the screen, the widgets or the tile; a
     * client report asks for this and gets exactly what the frame would draw.
     */
    public JsonObject describeMapForReport() {
        JsonObject out = new JsonObject();
        MapModel model = buildMapModel();
        out.addProperty("guiLeft", this.guiLeft);
        out.addProperty("guiTop", this.guiTop);
        out.addProperty("xSize", this.xSize);
        out.addProperty("ySize", this.ySize);
        out.addProperty("screenWidth", this.width);
        out.addProperty("screenHeight", this.height);
        out.addProperty("displayWidth", Minecraft.getMinecraft().displayWidth);
        out.addProperty("displayHeight", Minecraft.getMinecraft().displayHeight);
        out.addProperty("lang", Minecraft.getMinecraft().getLanguageManager().getCurrentLanguage().getLanguageCode());
        out.addProperty("selectedCrystalIndex", selectedCrystalIndex);
        out.addProperty("plane", plane.name());
        out.addProperty("scaleMode", scaleMode.name());
        out.addProperty("chartPxPerLy", chartPxPerLy);
        out.addProperty("systemPxPerAu", systemPxPerAu);
        out.addProperty("camSecX", camSecX);
        out.addProperty("camSecY", camSecY);
        out.addProperty("camSecZ", camSecZ);
        out.addProperty("yawDeg", yawDeg);
        out.addProperty("pitchDeg", pitchDeg);
        out.addProperty("pxPerUnit", model.pxPerUnit);
        out.addProperty("mapX", mapWidget.getAbsoluteX());
        out.addProperty("mapY", mapWidget.getAbsoluteY());
        out.addProperty("mapW", mapWidget.getWidth());
        out.addProperty("mapH", mapWidget.getHeight());

        NBTTagCompound forecast = tile.syncedForecastData();
        GalacticCoord target = tile.getTarget();
        out.addProperty("hasShipCrystal", model.hasShipCrystal);
        out.addProperty("entryCount", model.entries.size());
        out.addProperty("shipKnown", model.shipKnown);
        out.addProperty("shipMarkerDrawn", model.shipKnown);
        out.addProperty("targetKnown", target != null);
        out.addProperty("targetCell", target == null ? "" : target.cellKey());
        out.addProperty("courseLineDrawn", model.shipKnown && target != null);
        out.addProperty("hasTarget", forecast.getBoolean("hasTarget"));
        String verdictKey = forecast.getString("verdictKey");
        out.addProperty("verdictKey", verdictKey);
        out.addProperty("verdictTone", forecast.hasKey("verdictTone") ? forecast.getInteger("verdictTone") : -1);
        out.addProperty("directCrossing", forecast.getBoolean("directCrossing"));
        out.addProperty("linked", forecast.getBoolean("linked"));
        // Localised fresh from the NBT key, not echoed from the widget, so a reader comparing the
        // forecast panel's last line against this field tests the panel's line assembly.
        out.addProperty("expectedVerdictText", verdictKey.isEmpty() ? "" : I18n.format(verdictKey));
        out.addProperty("frameStackSize", FrameStack.getInstance().size());
        out.addProperty("totalClusters", model.allClusters.size());
        int membersTotal = 0;
        for (NavMapClusters.Cluster cluster : model.allClusters) {
            membersTotal += cluster.members.size();
        }
        out.addProperty("allClusterMembersTotal", membersTotal);

        JsonArray nodes = new JsonArray();
        List<NavMapClusters.Cluster> sorted = new ArrayList<NavMapClusters.Cluster>(model.visibleClusters);
        Collections.sort(sorted, (a, b) -> Integer.compare(a.labelEntryIndex, b.labelEntryIndex));
        for (NavMapClusters.Cluster cluster : sorted) {
            JsonObject node = new JsonObject();
            node.addProperty("labelEntryIndex", cluster.labelEntryIndex);
            node.addProperty("memberCount", cluster.members.size());
            JsonArray members = new JsonArray();
            for (Integer member : cluster.members) {
                members.add(member);
            }
            node.add("members", members);
            node.addProperty("mapX", cluster.anchorMapX);
            node.addProperty("mapY", cluster.anchorMapY);
            node.addProperty("screenX", mapWidget.getAbsoluteX() + (int) Math.round(cluster.anchorMapX));
            node.addProperty("screenY", mapWidget.getAbsoluteY() + (int) Math.round(cluster.anchorMapY));
            String labelText = "";
            for (NavLabelPlacement.PlacedLabel label : model.labelResult.placed) {
                if (label.jobTag == cluster.labelEntryIndex) {
                    labelText = label.text;
                    break;
                }
            }
            node.addProperty("labelText", labelText);
            node.addProperty("selected", cluster.members.contains(Integer.valueOf(selectedCrystalIndex)));
            nodes.add(node);
        }
        out.add("nodes", nodes);

        JsonArray entriesJson = new JsonArray();
        for (int i = 0; i < model.entries.size(); i++) {
            CrystalEntry entry = model.entries.get(i);
            JsonObject entryJson = new JsonObject();
            entryJson.addProperty("crystalIndex", i);
            entryJson.addProperty("name", entry.name() == null ? "" : entry.name());
            entryJson.addProperty("dimId", entry.dimId());
            entryJson.addProperty("cell", entry.coord().cellKey());
            entryJson.addProperty("kind", entry.kind().name());
            entriesJson.add(entryJson);
        }
        out.add("entries", entriesJson);

        JsonArray labelsJson = new JsonArray();
        for (NavLabelPlacement.PlacedLabel label : model.labelResult.placed) {
            JsonObject labelJson = new JsonObject();
            labelJson.addProperty("x", mapWidget.getAbsoluteX() + label.x);
            labelJson.addProperty("y", mapWidget.getAbsoluteY() + label.y);
            labelJson.addProperty("w", label.width);
            labelJson.addProperty("h", label.height);
            labelJson.addProperty("text", label.text);
            labelJson.addProperty("jobTag", label.jobTag);
            labelsJson.add(labelJson);
        }
        out.add("labels", labelsJson);
        out.addProperty("culled", model.labelResult.culled.size());
        return out;
    }

    // ─── Frame pipeline ──────────────────────────────────────────────────────────

    /**
     * The window chrome and the slot frames, in window-local coordinates under one matrix push.
     * No texture binding — every fill is a solid rect, so the GUI's texture atlas is never needed.
     */
    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        GlStateManager.pushMatrix();
        GlStateManager.translate((float) this.guiLeft, (float) this.guiTop, 0.0F);
        fillRect(0, 0, WINDOW_W, WINDOW_H, 0xFF141B24);
        borderRect(0, 0, WINDOW_W, WINDOW_H, 0xFF5A7FA6);
        fillRect(1, 1, WINDOW_W - 2, 1, 0xFF2E435C);
        fillRect(402, 24, 206, 114, 0xFF1B2532);
        borderRect(402, 24, 206, 114, 0xFF3B5066);
        fillRect(402, 164, 206, 94, 0xFF1B2532);
        borderRect(402, 164, 206, 94, 0xFF3B5066);
        fillRect(6, 302, 604, 39, 0xFF1B2532);
        borderRect(6, 302, 604, 39, 0xFF3B5066);
        for (Slot slot : this.inventorySlots.inventorySlots) {
            fillRect(slot.xPos - 1, slot.yPos - 1, 18, 18, 0xFF0D131C);
            borderRect(slot.xPos - 1, slot.yPos - 1, 18, 18, 0xFF384A60);
        }
        GlStateManager.popMatrix();
    }

    /** All persistent labels are widgets; the vanilla foreground layer has nothing to add. */
    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        int i = this.guiLeft;
        int j = this.guiTop;
        syncWidgetContents();
        this.drawGuiContainerBackgroundLayer(partialTicks, mouseX, mouseY);

        GlStateManager.disableRescaleNormal();
        RenderHelper.disableStandardItemLighting();
        GlStateManager.disableLighting();
        GlStateManager.disableDepth();
        RenderHelper.enableGUIStandardItemLighting();
        GlStateManager.pushMatrix();
        GlStateManager.translate((float) i, (float) j, 0.0F);
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        GlStateManager.enableRescaleNormal();
        this.hoveredSlot = null;
        OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240.0F, 240.0F);
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        for (Slot slot : this.inventorySlots.inventorySlots) {
            if (slot.isEnabled()) {
                this.drawSlot(slot);
            }
            if (this.isMouseOverSlot(slot, mouseX, mouseY) && slot.isEnabled()) {
                this.hoveredSlot = slot;
                GlStateManager.disableLighting();
                GlStateManager.disableDepth();
                GlStateManager.colorMask(true, true, true, false);
                this.drawGradientRect(slot.xPos, slot.yPos, slot.xPos + 16, slot.yPos + 16,
                        -2130706433, -2130706433);
                GlStateManager.colorMask(true, true, true, true);
                // Re-enabled exactly as vanilla does, so a slot drawn after a hovered one is lit.
                GlStateManager.enableLighting();
                GlStateManager.enableDepth();
            }
        }
        RenderHelper.disableStandardItemLighting();
        GlStateManager.popMatrix();

        GlStateManager.disableLighting();
        GlStateManager.disableDepth();
        GlStateManager.disableRescaleNormal();
        GlStateManager.enableTexture2D();
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        final int frameDepthBefore = FrameStack.getInstance().size();
        // Not the gext scissor guard: its save reads the previous box through
        // glGetInteger with a 4-element buffer, and LWJGL 2 rejects any buffer
        // under 16 elements on that call, so the guard's very first save crashes
        // the client on a real GL context. The GUI render phase enters with the
        // scissor test off, so disabling it in the finally below restores the
        // entry state; FrameStack.bind sets the box itself before any draw can
        // pass the test.
        GL11.glEnable(GL11.GL_SCISSOR_TEST);
        try {
            FrameStack.getInstance().apply(new Rectangle(i, j, xSize, ySize));
            layout().render(mouseX, mouseY, partialTicks);
        } finally {
            FrameStack fs = FrameStack.getInstance();
            while (fs.size() > frameDepthBefore) {
                fs.flush();
            }
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
        }

        if (forecastBox.isScrollbarVisible()) {
            int tx = guiLeft + 602;
            int ty0 = guiTop + 182;
            int th = 70;
            int tw = 3;
            int total = forecastBox.getTotalWrapped();
            int maxS = forecastBox.getMaxScroll();
            int eff = forecastBox.getScrollOffset();
            int thumbH = Math.max(8, (th * 8) / Math.max(1, total));
            int thumbY = ty0 + ((th - thumbH) * eff) / Math.max(1, maxS);
            fillScreenRect(tx, ty0, tw, th, 0xFF1A2636);
            fillScreenRect(tx, thumbY, tw, thumbH, 0xFF8AD8FF);
        }

        RenderHelper.enableGUIStandardItemLighting();
        GlStateManager.enableDepth();
        GlStateManager.pushMatrix();
        GlStateManager.translate((float) i, (float) j, 0.0F);
        InventoryPlayer inventoryplayer = this.mc.player.inventory;
        ItemStack itemstack = this.draggedStack.isEmpty() ? inventoryplayer.getItemStack() : this.draggedStack;

        if (!itemstack.isEmpty()) {
            int k2 = this.draggedStack.isEmpty() ? 8 : 16;
            String s = null;

            if (!this.draggedStack.isEmpty() && this.isRightMouseClick) {
                itemstack = itemstack.copy();
                itemstack.setCount(MathHelper.ceil((float) itemstack.getCount() / 2.0F));
            } else if (this.dragSplitting && this.dragSplittingSlots.size() > 1) {
                itemstack = itemstack.copy();
                itemstack.setCount(this.dragSplittingRemnant);

                if (itemstack.isEmpty()) {
                    s = "" + TextFormatting.YELLOW + "0";
                }
            }

            this.drawItemStack(itemstack, mouseX - i - 8, mouseY - j - k2, s);
        }

        if (!this.returningStack.isEmpty()) {
            float f = (float) (Minecraft.getSystemTime() - this.returningStackTime) / 100.0F;

            if (f >= 1.0F) {
                f = 1.0F;
                this.returningStack = ItemStack.EMPTY;
            }

            int l2 = this.returningStackDestSlot.xPos - this.touchUpX;
            int i3 = this.returningStackDestSlot.yPos - this.touchUpY;
            int l1 = this.touchUpX + (int) ((float) l2 * f);
            int i2 = this.touchUpY + (int) ((float) i3 * f);
            this.drawItemStack(this.returningStack, l1, i2, (String) null);
        }

        GlStateManager.popMatrix();
        this.renderHoveredToolTip(mouseX, mouseY);
    }

    // ─── Fill helpers ────────────────────────────────────────────────────────────

    /** A solid rect in whatever frame the current matrix establishes. */
    private static void fillRect(int x, int y, int w, int h, int colour) {
        GlStateManager.disableTexture2D();
        Gui.drawRect(x, y, x + w, y + h, colour);
        GlStateManager.enableTexture2D();
    }

    /** A one-pixel border around a rect. */
    private static void borderRect(int x, int y, int w, int h, int colour) {
        fillRect(x, y, w, 1, colour);
        fillRect(x, y + h - 1, w, 1, colour);
        fillRect(x, y, 1, h, colour);
        fillRect(x + w - 1, y, 1, h, colour);
    }

    /** A solid rect in clean screen coordinates, outside any matrix the pipeline pushed. */
    private static void fillScreenRect(int x, int y, int w, int h, int colour) {
        GlStateManager.disableTexture2D();
        Gui.drawRect(x, y, x + w, y + h, colour);
        GlStateManager.enableTexture2D();
    }
}
