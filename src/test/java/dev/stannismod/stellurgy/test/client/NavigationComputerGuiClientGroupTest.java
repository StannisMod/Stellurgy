package dev.stannismod.stellurgy.test.client;

import com.github.stannismod.forge.testing.TestArtefacts;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.stannismod.stellurgy.api.Constants;
import dev.stannismod.stellurgy.space.GalacticCoord;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Wait;
import dev.stannismod.stellurgy.util.AstronomicalBodyHelper;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;
import org.lwjgl.input.Keyboard;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * The navigation console's star-map screen as a CLIENT group: one shared boot walking the screen's
 * own contracts — geometry and widget wiring, slot admission and shift-click routing through the
 * real container, keyboard focus isolation, strict pre-packet sector/channel validation with the
 * red hints it leaves, map gestures that never disarm an armed console, the forecast panel's
 * wrap/scroll/verdict behaviour, the item-only tooltip rule, and the FBO visual capture states.
 *
 * <p><b>Why no existing group holds this cluster.</b> {@code MachineGuiClientGroupTest} covers the
 * libVulpes {@code GuiModular} module machines and keeps only smoke coverage of the console's
 * copy/pick/arm wires; {@code SkyLabelsStartupGroupTest} covers sky-label startup persistence; and
 * {@code GuiModularBaselineCaptureGroupTest} is a read-only picture instrument for the {@code
 * GuiModular} family baseline. None of them owns {@code GuiNavigationComputer} — its widget table,
 * its strict input validation, its map gestures or its forecast panel — and a screen this size
 * would bolt half of its contracts onto a class whose subject is a different GUI family.</p>
 *
 * <p><b>Every act is a player's input</b>: the screen is opened by a real use key aimed through
 * the vanilla crosshair, buttons are pressed through the input pipeline by widget tag, text is
 * typed key by key, and slots are clicked as window slots. The one exception is {@code
 * NavForecastArrangement}, a fixture that writes the forecast INPUT snapshot on the client tile
 * through the tile's own NBT round trip — an arrangement, never an act.</p>
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class NavigationComputerGuiClientGroupTest extends AbstractSharedClientTest {

    private static final String GUI_NAV_FQCN = "dev.stannismod.stellurgy.inventory.nav.GuiNavigationComputer";
    private static final String CRYSTAL_ITEM = "stellurgy:memoryCrystal";
    private static final String IRON_ITEM = "minecraft:iron_ingot";
    private static final int AIM_ATTEMPTS = 12;
    private static final int AIM_STEP_TICKS = 4;
    private static final int SILENCE_WINDOW_TICKS = 20;
    private static final int DOSSIER_WINDOW_TICKS = 40;
    private static final int RENDER_WINDOW_TICKS = 2;
    private static final int LINK_BUDGET_TICKS = 120;
    private static final int SLOT_LINK_TICKS = 120;
    private static final int PLATFORM_EDGE = 7;
    private static final double EYE_HEIGHT = 1.62D;
    private static final String GUI_OPEN_FAILS =
            "opening navigation console via use key must show GuiNavigationComputer, not GuiModular";
    private static final String ARMED_INSPECT_FAILS =
            "single-click inspect on an armed console must leave server armed=true (NET_INSPECT never disarms)";
    private static final String FOCUSED_KEYS_FAILS =
            "focused text box must isolate E/Q keys so screen stays open and slot-1 crystal stays put";

    /** Per-test-method fixture counter: each method walks its own plot, spacing consoles along x. */
    private int consoleCount;
    private int consoleDim;
    private int[] consolePos;
    private String expectedBlockId;

    @Override
    protected String subsystem() {
        return "navigation";
    }

    /**
     * The pixel comparisons and the visual captures read the framebuffer, which is only trustworthy
     * when the client was started with it on — the same override the baseline capture class uses.
     */
    @Override
    protected boolean clientNeedsFramebuffer() {
        return true;
    }

    // ── 1. slot admission and shift-click routing ──────────────────────────────

    @Pins("INV-IVC-11")
    @RedWitness(member = "dev.stannismod.stellurgy.inventory.NavCrystalSlot#isItemValid",
            at = "return ItemMemoryCrystal.isCrystal(stack);",
            replacedBy = "return Boolean.TRUE;",
            fails = "ship slot must reject iron ingot on server (slot 1 stays empty)",
            verdict = "ship-slot-accepts-iron",
            on = "2026-12-24")
    @Test
    public void crystalSlotsRejectIronAndShiftClickRoutesCrystalToShip() throws Exception {
        placeConsoleFixture();
        arrange("clear @a");
        arrange("give @a minecraft:iron_ingot 1");
        arrange("give @a stellurgy:memoryCrystal 1");
        arrange("give @a stellurgy:memoryCrystal 1");
        openConsoleByUseKey();
        renderTwoFrames();
        JsonArray slots = bot().reportSlots().getAsJsonArray("slots");
        int ironWindowSlot = findHotbarSlotWithItem(slots, IRON_ITEM);
        assertTrue("the given iron ingot must sit in a hotbar slot the console window shows",
                ironWindowSlot >= 2);
        int crystalA = findHotbarSlotWithItem(slots, CRYSTAL_ITEM);
        assertTrue("the first given crystal must sit in a hotbar slot the console window shows",
                crystalA >= 2);

        // Pick the iron up and offer it to the SHIP slot: the server must refuse it there.
        long cm1 = clientEvents().mark();
        bot().input().clickSlotAt(ironWindowSlot, 0);
        clientEvents().await(cm1, "client_click_confirmed",
                "server handled pickup of iron from hotbar", SLOT_LINK_TICKS);
        long cm2 = clientEvents().mark();
        bot().input().clickSlotAt(1, 0);
        clientEvents().await(cm2, "client_click_confirmed",
                "server handled attempted placement of iron into ship slot", SLOT_LINK_TICKS);
        renderTwoFrames();
        JsonObject shipSlot = slotObj(bot().reportSlots().getAsJsonArray("slots"), 1);
        boolean ironEntered = shipSlot != null && shipSlot.get("hasStack").getAsBoolean();
        assertFalse("ship slot must reject iron ingot on server (slot 1 stays empty)", ironEntered);

        // On green the iron never left the cursor: one click returns it to its hotbar slot.
        long cmBack = clientEvents().mark();
        bot().input().clickSlotAt(ironWindowSlot, 0);
        clientEvents().await(cmBack, "client_click_confirmed",
                "server handled iron returning to its hotbar slot", SLOT_LINK_TICKS);
        renderTwoFrames();

        // A crystal goes into the SOURCE slot by the same pickup/place pair.
        long cmCa = clientEvents().mark();
        bot().input().clickSlotAt(crystalA, 0);
        clientEvents().await(cmCa, "client_click_confirmed",
                "server handled pickup of crystal from hotbar", SLOT_LINK_TICKS);
        long cmC0 = clientEvents().mark();
        bot().input().clickSlotAt(0, 0);
        clientEvents().await(cmC0, "client_click_confirmed",
                "server handled placement of crystal into source slot", SLOT_LINK_TICKS);
        renderTwoFrames();
        JsonArray withSource = bot().reportSlots().getAsJsonArray("slots");
        assertTrue("source slot 0 must hold the crystal after the pickup/place pair",
                slotObj(withSource, 0).get("hasStack").getAsBoolean());
        assertTrue("the placed stack must be the memory crystal",
                itemMatches(slotObj(withSource, 0), CRYSTAL_ITEM));
        assertFalse("ship slot 1 must still be empty with only the source slot filled",
                slotObj(withSource, 1).get("hasStack").getAsBoolean());
        JsonObject sourceOnly = navMap();
        assertFalse("a crystal in the source slot alone must not read as a ship crystal",
                sourceOnly.get("hasShipCrystal").getAsBoolean());
        assertEquals("a crystal in the source slot alone must not add map entries",
                0, sourceOnly.get("entryCount").getAsInt());
        assertEquals("Crystal pins: 0", firstLine(tb("crystal_pins")));

        // Shift-click the second hotbar crystal: the container must route it into the SHIP slot.
        JsonArray beforeShift = bot().reportSlots().getAsJsonArray("slots");
        int crystalB = findHotbarSlotWithItem(beforeShift, CRYSTAL_ITEM);
        assertTrue("the second given crystal must still sit in a hotbar slot", crystalB >= 2);
        bot().input().holdKey(Keyboard.KEY_LSHIFT);
        try {
            long cm3 = clientEvents().mark();
            bot().input().clickSlotAt(crystalB, 0);
            clientEvents().await(cm3, "client_click_confirmed",
                    "server handled shift-click of crystal from hotbar", SLOT_LINK_TICKS);
        } finally {
            bot().input().releaseKey(Keyboard.KEY_LSHIFT);
        }
        renderTwoFrames();
        JsonArray shifted = bot().reportSlots().getAsJsonArray("slots");
        assertTrue("shift-click must route the hotbar crystal into the ship slot",
                slotObj(shifted, 1).get("hasStack").getAsBoolean());
        assertTrue("the routed stack must be the memory crystal",
                itemMatches(slotObj(shifted, 1), CRYSTAL_ITEM));
        assertTrue("shift-click into the ship slot must not touch the source slot",
                slotObj(shifted, 0).get("hasStack").getAsBoolean());

        advanceDossierWindow();
        JsonObject seeded = navMap();
        assertTrue("the ship crystal must be seen once inserted", seeded.get("hasShipCrystal").getAsBoolean());
        int entryCount = seeded.get("entryCount").getAsInt();
        // The starter in the harness universe carries the home world only (no second body
        // outside the home zone is registered here), so the gate is the seeded home entry —
        // every count below stays relative to the measured entryCount.
        assertTrue("the inserted starter crystal must carry the home world's entry", entryCount >= 1);
        assertEquals("every entry must sit in exactly one cluster",
                entryCount, seeded.get("allClusterMembersTotal").getAsInt());
        assertTrue("cluster count must not exceed the entry count",
                seeded.get("totalClusters").getAsInt() <= entryCount);
        assertEquals("the pins line must report the entry count the map holds",
                "Crystal pins: " + entryCount, firstLine(tb("crystal_pins")));
    }

    // ── 2. the forecast panel ──────────────────────────────────────────────────

    @Pins("MECH-HYP-15")
    @Test
    public void forecastBoxLocalisedBottomPinnedVerdictLastAndScrollIsolated() throws Exception {
        placeConsoleFixture();
        openConsoleByUseKey();
        assertTrue("the console must run in a locale the literals below quote",
                navMap().get("lang").getAsString().startsWith("en"));
        double mapScaleBefore = navMap().get("pxPerUnit").getAsDouble();
        double chartBefore = navMap().get("chartPxPerLy").getAsDouble();

        // Mode 0: the multi-line hyperspace advisory, wrapped past the panel's visible rows.
        applyForecastModeLocally(0);
        JsonObject box = tb("forecast_box");
        int allLinesAdvisory = box.getAsJsonArray("allLines").size();
        assertTrue("the advisory ladder must wrap past the panel's 8 visible lines", allLinesAdvisory >= 10);
        assertTrue("a wrapped panel must show its scrollbar", box.get("scrollbar").getAsBoolean());
        int maxScroll = box.get("maxScroll").getAsInt();
        assertEquals("maxScroll is the wrapped count minus the 8 visible rows", allLinesAdvisory - 8, maxScroll);
        assertEquals("a fresh screen pins the panel to its bottom", maxScroll, box.get("scrollOffset").getAsInt());
        JsonArray visible = box.getAsJsonArray("lines");
        assertEquals("the panel shows exactly 8 rows", 8, visible.size());
        assertVerdictLastOnScreen(box, navMap().get("expectedVerdictText").getAsString());
        assertEquals(1, navMap().get("verdictTone").getAsInt());
        assertEquals("msg.jumpgate.energyshortfall", navMap().get("verdictKey").getAsString());
        assertFalse("the expected verdict must be a translation, never a raw key",
                navMap().get("expectedVerdictText").getAsString().startsWith("msg."));
        for (JsonElement line : box.getAsJsonArray("allLines")) {
            assertFalse("no advisory line may leak a raw lang key: " + line.getAsString(),
                    line.getAsString().startsWith("msg."));
        }

        // Wheel up over the forecast box: its offset steps, the map does not zoom.
        int fcx = box.get("x").getAsInt() + box.get("width").getAsInt() / 2;
        int fcy = box.get("y").getAsInt() + box.get("height").getAsInt() / 2;
        bot().input().scrollOneNotch(fcx, fcy, true);
        renderTwoFrames();
        assertEquals("one wheel-up notch over the forecast box must step its offset up by one",
                maxScroll - 1, tb("forecast_box").get("scrollOffset").getAsInt());
        assertEquals("a forecast wheel must never zoom the map",
                mapScaleBefore, navMap().get("pxPerUnit").getAsDouble(), 0.0);

        // Wheel over the map canvas: the map zooms by its fixed factor, the forecast stays put.
        int forecastOffsetBeforeMapWheel = tb("forecast_box").get("scrollOffset").getAsInt();
        JsonObject map = navMap();
        bot().input().scrollOneNotch(map.get("mapX").getAsInt() + 100, map.get("mapY").getAsInt() + 100, true);
        renderTwoFrames();
        assertEquals("a map wheel must leave the forecast scroll untouched",
                forecastOffsetBeforeMapWheel, tb("forecast_box").get("scrollOffset").getAsInt());
        assertEquals("a wheel-up over the chart must zoom in by the fixed factor",
                chartBefore * 1.2D, navMap().get("chartPxPerLy").getAsDouble(), 1e-6);

        // Wheel down past the bottom: the panel re-pins and the verdict is the last line again.
        int stepsDown = maxScroll + 2;
        for (int i = 0; i < stepsDown; i++) {
            bot().input().scrollOneNotch(fcx, fcy, false);
        }
        renderTwoFrames();
        JsonObject rePinned = tb("forecast_box");
        assertEquals("scrolling past the bottom must re-pin the panel",
                maxScroll, rePinned.get("scrollOffset").getAsInt());
        assertVerdictLastOnScreen(rePinned, navMap().get("expectedVerdictText").getAsString());

        // The scrollbar strip must actually be drawn: an off-ship snapshot removes it.
        BufferedImage withBar = captureFrame("p3_scroll_on.png");
        applyForecastModeLocally(2);
        JsonObject offShipBox = tb("forecast_box");
        assertFalse("the off-ship snapshot has nothing to scroll", offShipBox.get("scrollbar").getAsBoolean());
        assertEquals(1, offShipBox.getAsJsonArray("allLines").size());
        assertEquals("Not installed on an assembled ship", firstLine(offShipBox));
        BufferedImage withoutBar = captureFrame("p3_scroll_off.png");
        JsonObject geometry = navMap();
        double fx = withBar.getWidth() / (double) geometry.get("screenWidth").getAsInt();
        double fy = withBar.getHeight() / (double) geometry.get("screenHeight").getAsInt();
        int guiLeft = geometry.get("guiLeft").getAsInt();
        int guiTop = geometry.get("guiTop").getAsInt();
        int stripDiff = countDiffsInRegion(withBar, withoutBar,
                (int) Math.floor((guiLeft + 602) * fx), (int) Math.floor((guiTop + 182) * fy),
                (int) Math.ceil((guiLeft + 605) * fx), (int) Math.ceil((guiTop + 252) * fy));
        assertTrue("the scrollbar strip must actually be drawn while the panel scrolls: "
                + stripDiff + " differing pixels", stripDiff > 0);

        // Mode 1: the direct crossing, ready to jump.
        applyForecastModeLocally(1);
        JsonObject directMap = navMap();
        assertTrue(directMap.get("directCrossing").getAsBoolean());
        assertEquals(0, directMap.get("verdictTone").getAsInt());
        assertEquals("msg.navcomputer.ready", directMap.get("verdictKey").getAsString());
        JsonObject directBox = tb("forecast_box");
        int allLinesDirect = directBox.getAsJsonArray("allLines").size();
        assertTrue("the direct crossing must render fewer lines than the advisory ladder",
                allLinesDirect < allLinesAdvisory);
        assertEquals("maxScroll is the wrapped count minus the 8 visible rows",
                Math.max(0, allLinesDirect - 8), directBox.get("maxScroll").getAsInt());
        assertEquals("the scrollbar appears exactly when the wrap passes 8 rows",
                allLinesDirect > 8, directBox.get("scrollbar").getAsBoolean());
        int lastVisible = directBox.getAsJsonArray("lines").size() - 1;
        assertEquals("the ready verdict must be the last visible line in the direct mode too",
                directMap.get("expectedVerdictText").getAsString(),
                directBox.getAsJsonArray("lines").get(lastVisible).getAsString());
        assertEquals("Ready to jump", directMap.get("expectedVerdictText").getAsString());
        for (JsonElement line : directBox.getAsJsonArray("allLines")) {
            assertFalse("no direct-mode line may leak a raw lang key: " + line.getAsString(),
                    line.getAsString().startsWith("msg."));
        }
    }

    /**
     * The verdict may be wider than the panel: the panel wraps it like any line and every wrapped
     * row keeps the verdict's colour, so "the verdict is the last visible line" holds as — the
     * verdict's wrapped rows are the ladder's trailing rows, they are on screen because the panel
     * is pinned to its bottom, and joining them rebuilds the verdict text the client expects. A
     * verdict that fits one row degenerates to the plain last-line equality.
     */
    private void assertVerdictLastOnScreen(JsonObject box, String expectedVerdict) {
        JsonArray all = box.getAsJsonArray("allLines");
        JsonArray visible = box.getAsJsonArray("lines");
        int verdictRows = 0;
        for (int k = 1; k <= Math.min(visible.size(), all.size()); k++) {
            StringBuilder joined = new StringBuilder();
            for (int r = k; r >= 1; r--) {
                if (joined.length() > 0) {
                    joined.append(' ');
                }
                joined.append(all.get(all.size() - r).getAsString());
            }
            if (expectedVerdict.equals(joined.toString())) {
                verdictRows = k;
                break;
            }
        }
        assertTrue("the verdict's wrapped rows must rebuild the verdict text: '" + expectedVerdict
                + "' against the ladder's tail " + all, verdictRows > 0);
        for (int r = 1; r <= verdictRows; r++) {
            assertEquals("the verdict must sit fully on screen, ending at the panel's bottom row",
                    all.get(all.size() - r).getAsString(), visible.get(visible.size() - r).getAsString());
        }
    }

    // ── 3. geometry at the pinned resolution ───────────────────────────────────

    @Pins({"INV-IVC-10", "INV-NVG-24"})
    @RedWitness(member = "dev.stannismod.stellurgy.inventory.nav.GuiNavigationComputer#onButtonClicked",
            at = "if (plane == NavMapProjection.Plane.D3) plane = NavMapProjection.Plane.XZ;",
            replacedBy = "if (Boolean.FALSE && plane == NavMapProjection.Plane.D3) plane = NavMapProjection.Plane.XZ;",
            fails = "AU scale from D3 must switch to XZ ortho plane",
            verdict = "btn-system-keeps-d3-on-au-scale",
            on = "2026-12-24")
    @Test
    public void geometryWidgetsSlotsAt1280Scale2() throws Exception {
        placeConsoleFixture();
        openConsoleByUseKey();
        JsonObject map = navMap();
        assertEquals(1280, map.get("displayWidth").getAsInt());
        assertEquals(720, map.get("displayHeight").getAsInt());
        assertEquals(640, map.get("screenWidth").getAsInt());
        assertEquals(360, map.get("screenHeight").getAsInt());
        assertEquals(616, map.get("xSize").getAsInt());
        assertEquals(346, map.get("ySize").getAsInt());
        assertEquals(12, map.get("guiLeft").getAsInt());
        assertEquals(7, map.get("guiTop").getAsInt());
        assertEquals("the frame stack must be flushed after every drawn frame",
                0, map.get("frameStackSize").getAsInt());
        assertTrue("the client must run in a locale the literals below quote",
                map.get("lang").getAsString().startsWith("en"));

        int[] tags = new int[]{0, 1, 2, 3, 4, 5, 6, 20, 21, 22, 23, 24, 25};
        int[][] rects = new int[][]{
                {38, 320, 58, 18}, {131, 320, 58, 18}, {530, 142, 76, 18}, {236, 280, 48, 18},
                {283, 320, 90, 18}, {404, 262, 202, 20}, {504, 2, 100, 18}, {8, 236, 48, 18},
                {60, 236, 58, 18}, {122, 236, 56, 18}, {182, 236, 70, 18}, {160, 258, 50, 18},
                {404, 142, 120, 18}};
        JsonObject rb = bot().reportButtons();
        JsonArray buttons = rb.getAsJsonArray("buttons");
        assertEquals("the star-map screen must expose exactly its 13 buttons", 13, buttons.size());
        for (int i = 0; i < tags.length; i++) {
            JsonObject b = btnByTag(tags[i]);
            assertEquals("button " + tags[i] + " x", 12 + rects[i][0], b.get("x").getAsInt());
            assertEquals("button " + tags[i] + " y", 7 + rects[i][1], b.get("y").getAsInt());
            assertEquals("button " + tags[i] + " width", rects[i][2], b.get("width").getAsInt());
            assertEquals("button " + tags[i] + " height", rects[i][3], b.get("height").getAsInt());
            assertEquals("button " + tags[i] + " id mirrors its tag", tags[i], b.get("id").getAsInt());
            assertTrue("button " + tags[i] + " must be visible", b.get("visible").getAsBoolean());
            assertFalse("button " + tags[i] + " must not carry its own tooltip",
                    b.get("hasOwnTooltip").getAsBoolean());
            assertFalse("button " + tags[i] + " text must be localised, not empty",
                    b.get("text").getAsString().isEmpty());
        }
        assertFalse("set target must start disabled with nothing selected",
                btnByTag(25).get("enabled").getAsBoolean());
        for (int i = 0; i < tags.length; i++) {
            if (tags[i] != 25) {
                assertTrue("button " + tags[i] + " must start enabled",
                        btnByTag(tags[i]).get("enabled").getAsBoolean());
            }
        }

        String[] ids = new String[]{"title", "link_status", "crystal_pins", "box_search", "search_status",
                "box_x", "box_y", "box_z", "sector_hint", "sel_name", "sel_kind", "sel_tier", "sel_dist",
                "sel_cell", "dossier_1", "dossier_2", "dossier_3", "dossier_4", "forecast_hdr",
                "forecast_box", "helm_hint", "slot_from_label", "slot_ship_label", "channel_label", "box_ch"};
        int[][] tbRects = new int[][]{
                {12, 6, 220, 10}, {260, 6, 236, 10}, {258, 240, 136, 10}, {8, 258, 148, 18},
                {216, 262, 178, 10}, {8, 280, 72, 18}, {84, 280, 72, 18}, {160, 280, 72, 18},
                {290, 284, 104, 10}, {408, 28, 192, 10}, {408, 39, 192, 10}, {408, 50, 192, 10},
                {408, 61, 192, 10}, {408, 72, 192, 10}, {408, 88, 192, 10}, {408, 99, 192, 10},
                {408, 110, 192, 10}, {408, 121, 192, 10}, {408, 168, 192, 10}, {408, 180, 192, 74},
                {404, 286, 202, 10}, {13, 307, 42, 10}, {105, 307, 40, 10}, {199, 307, 170, 10},
                {199, 320, 74, 18}};
        JsonArray textBlocks = rb.getAsJsonArray("textBlocks");
        assertEquals("the star-map screen must expose its 25 text widgets", 25, textBlocks.size());
        for (int i = 0; i < ids.length; i++) {
            JsonObject block = tb(ids[i]);
            assertEquals("widget " + ids[i] + " x", 12 + tbRects[i][0], block.get("x").getAsInt());
            assertEquals("widget " + ids[i] + " y", 7 + tbRects[i][1], block.get("y").getAsInt());
            assertEquals("widget " + ids[i] + " width", tbRects[i][2], block.get("width").getAsInt());
            assertEquals("widget " + ids[i] + " height", tbRects[i][3], block.get("height").getAsInt());
            assertTrue("widget " + ids[i] + " must stay visible and express emptiness as text",
                    block.get("visible").getAsBoolean());
            assertFalse("widget " + ids[i] + " must not carry its own tooltip",
                    block.get("hasOwnTooltip").getAsBoolean());
        }
        assertEquals("Nothing selected", firstLine(tb("sel_name")));
        assertEquals("Click a map pin to inspect it", firstLine(tb("sel_kind")));
        assertEquals("", firstLine(tb("sel_tier")));
        assertEquals("", firstLine(tb("sel_dist")));
        assertEquals("", firstLine(tb("sel_cell")));
        assertEquals("No survey data for this point", firstLine(tb("dossier_1")));
        assertEquals("", firstLine(tb("dossier_2")));
        assertEquals("", firstLine(tb("dossier_3")));
        assertEquals("", firstLine(tb("dossier_4")));
        assertEquals("Crystal pins: 0", firstLine(tb("crystal_pins")));
        assertEquals("", firstLine(tb("search_status")));
        assertEquals("Sector X, Y, Z", firstLine(tb("sector_hint")));
        assertEquals("Channel:", firstLine(tb("channel_label")));
        String[] boxes = new String[]{"box_search", "box_x", "box_y", "box_z", "box_ch"};
        for (String id : boxes) {
            JsonArray lines = tb(id).getAsJsonArray("lines");
            assertEquals("box " + id + " must expose one empty line", 1, lines.size());
            assertEquals("box " + id + " must start empty", "", lines.get(0).getAsString());
        }
        assertEquals("Not installed on an assembled ship", firstLine(tb("link_status")));
        String title = firstLine(tb("title"));
        assertFalse("the title must be a translation, not a raw key", title.startsWith("msg."));
        assertFalse("the title must be localised text", title.isEmpty());

        advanceDossierWindow();
        JsonObject forecast = tb("forecast_box");
        assertEquals(1, forecast.getAsJsonArray("lines").size());
        assertFalse(forecast.get("scrollbar").getAsBoolean());
        assertEquals(0, forecast.get("scrollOffset").getAsInt());
        assertEquals(0, forecast.get("maxScroll").getAsInt());
        assertEquals("Not installed on an assembled ship", firstLine(forecast));

        JsonArray slots = bot().reportSlots().getAsJsonArray("slots");
        assertEquals("the console window carries 11 slots", 11, slots.size());
        for (int s = 0; s <= 10; s++) {
            JsonObject slot = slotObj(slots, s);
            assertNotNull("slot " + s + " must be reported", slot);
            int expectedX = s == 0 ? 14 : (s == 1 ? 106 : 444 + 18 * (s - 2));
            assertEquals("slot " + s + " x", expectedX, slot.get("x").getAsInt());
            assertEquals("slot " + s + " y", 321, slot.get("y").getAsInt());
            assertEquals("slot " + s + " belongs to the player's hotbar",
                    s >= 2, slot.get("playerSlot").getAsBoolean());
        }

        JsonObject fresh = navMap();
        assertEquals(0, fresh.get("entryCount").getAsInt());
        assertFalse(fresh.get("hasShipCrystal").getAsBoolean());
        assertFalse(fresh.get("shipMarkerDrawn").getAsBoolean());
        assertFalse(fresh.get("shipKnown").getAsBoolean());
        assertEquals(-1, fresh.get("selectedCrystalIndex").getAsInt());
        assertEquals("XZ", fresh.get("plane").getAsString());
        assertEquals("CHART", fresh.get("scaleMode").getAsString());
        assertEquals(12.0D, fresh.get("chartPxPerLy").getAsDouble(), 0.0D);
        assertEquals(0.0D, fresh.get("camSecX").getAsDouble(), 0.0D);
        assertEquals(0.0D, fresh.get("camSecY").getAsDouble(), 0.0D);
        assertEquals(0.0D, fresh.get("camSecZ").getAsDouble(), 0.0D);
        assertEquals(0, fresh.getAsJsonArray("nodes").size());
        assertEquals(0, fresh.getAsJsonArray("labels").size());
        assertEquals(0, fresh.get("allClusterMembersTotal").getAsInt());
        assertEquals(0, fresh.get("totalClusters").getAsInt());
        assertEquals(388, fresh.get("mapW").getAsInt());
        assertEquals(208, fresh.get("mapH").getAsInt());
        assertEquals("the map canvas sits 8 px inside the window's left edge",
                12 + 8, fresh.get("mapX").getAsInt());
        assertEquals("the map canvas sits 24 px inside the window's top edge",
                7 + 24, fresh.get("mapY").getAsInt());

        // Scale-mode buttons (INV-NVG-24): btn_system resets D3 to ortho XZ, keeps flat planes, sends nothing.
        bot().input().clickButtonAt(23);
        renderTwoFrames();
        bot().input().clickButtonAt(23);
        renderTwoFrames();
        bot().input().clickButtonAt(23);
        renderTwoFrames();
        assertEquals("three plane-button clicks from XZ must reach D3",
                "D3", navMap().get("plane").getAsString());
        long markScale = serverEvents().mark();
        bot().input().clickButtonAt(21);
        renderTwoFrames();
        JsonObject sysFromD3 = navMap();
        assertEquals("btn_system must switch map scale mode to SYSTEM",
                "SYSTEM", sysFromD3.get("scaleMode").getAsString());
        assertEquals("btn_system must keep systemPxPerAu",
                sysFromD3.get("systemPxPerAu").getAsDouble(),
                sysFromD3.get("pxPerUnit").getAsDouble(), 0.0D);
        assertEquals("AU scale from D3 must switch to XZ ortho plane",
                "XZ", sysFromD3.get("plane").getAsString());
        assertEquals("plane button caption must follow the XZ reset",
                "Proj: XZ", btnByTag(23).get("text").getAsString());

        bot().input().clickButtonAt(20);
        renderTwoFrames();
        assertEquals("btn_chart switches back to CHART",
                "CHART", navMap().get("scaleMode").getAsString());
        assertEquals("btn_chart keeps chartPxPerLy unchanged",
                sysFromD3.get("chartPxPerLy").getAsDouble(),
                navMap().get("chartPxPerLy").getAsDouble(), 0.0D);
        bot().input().clickButtonAt(23);
        renderTwoFrames();
        assertEquals("one plane-button click from XZ reaches XY",
                "XY", navMap().get("plane").getAsString());
        bot().input().clickButtonAt(21);
        renderTwoFrames();
        JsonObject sysFromXy = navMap();
        assertEquals("btn_system from XY sets SYSTEM", "SYSTEM", sysFromXy.get("scaleMode").getAsString());
        assertEquals("btn_system keeps an already flat XY plane",
                "XY", sysFromXy.get("plane").getAsString());
        assertEquals("plane button caption stays Proj: XY",
                "Proj: XY", btnByTag(23).get("text").getAsString());

        advanceSilenceWindow();
        assertTrue("local scale buttons must send zero nav_command_received packets",
                Events.records(serverEvents().since(markScale, "nav_command_received")).isEmpty());
    }

    // ── 4. the item-only tooltip rule ──────────────────────────────────────────

    @Pins("INV-IVC-10")
    // The quoted failure is the SEATING assert, not the open assert: this mutation breaks the
    // SERVER element only, the client screen is still GuiNavigationComputer (the client handler
    // is untouched), so the screen-class assert in openConsoleByUseKey passes and the fall-through
    // first redden the ship slot the client container no longer receives (replay-measured).
    @RedWitness(member = "dev.stannismod.stellurgy.inventory.GuiHandler#getServerGuiElement",
            at = "if (isNavComputerGui(ID, world, x, y, z)) {",
            replacedBy = "if (Boolean.FALSE && isNavComputerGui(ID, world, x, y, z)) {",
            fails = "the seeded crystal must sit in the ship slot for the tooltip check",
            verdict = "nav-gui-falls-through-to-libvulpes",
            on = "2026-12-24")
    @Test
    public void itemOnlyTooltipRendersOverSlottedItemOnly() throws Exception {
        placeConsoleFixture();
        arrange("stellurgytest nav crystal " + consoleWhere() + " 1 2 100");
        openConsoleByUseKey();
        renderTwoFrames();

        // No star-map widget may carry a tooltip of its own: the only tooltip on this screen is
        // the vanilla one a slotted ITEM earns.
        JsonObject rb = bot().reportButtons();
        for (JsonElement element : rb.getAsJsonArray("buttons")) {
            assertFalse("no star-map button may carry its own tooltip listener",
                    element.getAsJsonObject().get("hasOwnTooltip").getAsBoolean());
        }
        for (JsonElement element : rb.getAsJsonArray("textBlocks")) {
            assertFalse("no star-map text widget may carry its own tooltip listener",
                    element.getAsJsonObject().get("hasOwnTooltip").getAsBoolean());
        }

        JsonObject map = navMap();
        JsonObject slot1 = slotObj(bot().reportSlots().getAsJsonArray("slots"), 1);
        assertNotNull("the seeded crystal must sit in the ship slot for the tooltip check", slot1);
        assertTrue("the seeded crystal must sit in the ship slot for the tooltip check",
                slot1.get("hasStack").getAsBoolean());
        int guiLeft = map.get("guiLeft").getAsInt();
        int guiTop = map.get("guiTop").getAsInt();

        // Base frame: the mouse over the empty gap between the title and the link status.
        bot().input().moveMouseTo(guiLeft + 244, guiTop + 9);
        renderTwoFrames();
        BufferedImage base = captureFrame("p3_tt_base.png");

        // Over the slotted crystal: the vanilla item tooltip must appear outside the slot rect.
        int hoverX = guiLeft + slot1.get("x").getAsInt() + 8;
        int hoverY = guiTop + slot1.get("y").getAsInt() + 8;
        bot().input().moveMouseTo(hoverX, hoverY);
        renderTwoFrames();
        BufferedImage overSlot = captureFrame("p3_tt_slot.png");
        double fx = base.getWidth() / (double) map.get("screenWidth").getAsInt();
        double fy = base.getHeight() / (double) map.get("screenHeight").getAsInt();
        int slotLeft = guiLeft + slot1.get("x").getAsInt();
        int slotTop = guiTop + slot1.get("y").getAsInt();
        int diffOutsideSlot = countDiffsOutsideRect(base, overSlot,
                (int) Math.floor((slotLeft - 2) * fx), (int) Math.floor((slotTop - 2) * fy),
                (int) Math.ceil((slotLeft + 18) * fx), (int) Math.ceil((slotTop + 18) * fy));
        assertTrue("hovering the slotted crystal with an empty cursor must draw the vanilla item"
                        + " tooltip outside the slot rect: " + diffOutsideSlot + " differing pixels",
                diffOutsideSlot > 300);

        // Over the arm button: no tooltip anywhere outside the button's own hover highlight.
        JsonObject arm = btnByTag(5);
        bot().input().moveMouseTo(arm.get("x").getAsInt() + arm.get("width").getAsInt() / 2,
                arm.get("y").getAsInt() + arm.get("height").getAsInt() / 2);
        renderTwoFrames();
        BufferedImage overBtn = captureFrame("p3_tt_btn.png");
        int diffOutsideArm = countDiffsInRegionOutsideRect(base, overBtn,
                (int) Math.floor((guiLeft + 400) * fx), (int) Math.floor((guiTop + 240) * fy),
                (int) Math.ceil((guiLeft + 612) * fx), (int) Math.ceil((guiTop + 290) * fy),
                (int) Math.floor((arm.get("x").getAsInt() - 2) * fx),
                (int) Math.floor((arm.get("y").getAsInt() - 2) * fy),
                (int) Math.ceil((arm.get("x").getAsInt() + arm.get("width").getAsInt() + 2) * fx),
                (int) Math.ceil((arm.get("y").getAsInt() + arm.get("height").getAsInt() + 2) * fy));
        assertTrue("hovering a star-map button with an empty cursor must draw no tooltip pixels"
                        + " outside the button rect: " + diffOutsideArm + " differing pixels",
                diffOutsideArm < 20);
    }

    // ── 5. keyboard focus isolation ────────────────────────────────────────────

    @Pins("INV-IVC-12")
    @RedWitness(member = "dev.stannismod.stellurgy.inventory.nav.GuiNavigationComputer#keyTyped",
            at = "this.focusedBox.field.textboxKeyTyped(typedChar, keyCode);",
            replacedBy = "super.keyTyped(typedChar, keyCode);",
            fails = "focused text box must isolate E/Q keys so screen stays open and slot-1 crystal stays put",
            verdict = "focused-key-routes-to-vanilla",
            on = "2026-12-24")
    @Test
    public void keyboardFocusIsolatesInventoryAndDropKeysAndEscCloses() throws Exception {
        placeConsoleFixture();
        arrange("stellurgytest nav crystal " + consoleWhere() + " 1 2 100");
        openConsoleByUseKey();
        renderTwoFrames();
        JsonArray slots = bot().reportSlots().getAsJsonArray("slots");
        JsonObject slot1 = slotObj(slots, 1);
        assertNotNull("the seeded crystal must sit in the ship slot", slot1);
        assertTrue("the seeded crystal must sit in the ship slot", slot1.get("hasStack").getAsBoolean());
        int slot1CountBefore = slot1.get("count").getAsInt();

        clickTextBox("box_search");
        assertEquals("the search box must start empty", "", firstLine(tb("box_search")));

        // Hover the ship slot while the search box holds the keyboard focus.
        JsonObject map = navMap();
        int hoverX = map.get("guiLeft").getAsInt() + slot1.get("x").getAsInt() + 8;
        int hoverY = map.get("guiTop").getAsInt() + slot1.get("y").getAsInt() + 8;
        bot().input().moveMouseTo(hoverX, hoverY);
        renderTwoFrames();

        // Q is vanilla's drop key and E its inventory key: a focused text box must eat both.
        bot().input().pressKeyWithChar(Keyboard.KEY_Q, 'q');
        bot().input().pressKeyWithChar(Keyboard.KEY_E, 'e');
        advanceDossierWindow();

        String screenNow = bot().reportState().get("screen").getAsString();
        // The screen check short-circuits the slot read: under a key-routing break the screen is
        // already gone, and reading slot 1 through a closed container would die on the harness's
        // screen-state check before this rule ever got to speak.
        assertTrue(FOCUSED_KEYS_FAILS, GUI_NAV_FQCN.equals(screenNow)
                && slotOneHoldsCrystalWithCount(slot1CountBefore));
        assertEquals("typed q and e characters must appear in focused box_search",
                "qe", firstLine(tb("box_search")));

        // ESC closes through the real key pipeline, on the server's own record.
        long cmEsc = serverEvents().mark();
        bot().input().pressScreenKey(Keyboard.KEY_ESCAPE);
        serverEvents().await(cmEsc, "container_closed", "ESC key closes server container", LINK_BUDGET_TICKS);
        assertEquals("", bot().reportState().get("screen").getAsString());

        // A fresh open starts with no selection and an empty search box.
        openConsoleByUseKey();
        assertEquals(-1, navMap().get("selectedCrystalIndex").getAsInt());
        assertEquals("", firstLine(tb("box_search")));
    }

    // ── 6. map gestures never disarm; double-click aims ────────────────────────

    @Pins({"INV-NVG-14", "INV-NVG-16"})
    @RedWitness(member = "dev.stannismod.stellurgy.tile.TileNavigationComputer#useNetworkData",
            at = "answerSelectedBodyInfo(player, selectedEntry);",
            replacedBy = "disarm();",
            fails = "single-click inspect on an armed console must leave server armed=true (NET_INSPECT never disarms)",
            verdict = "net-inspect-disarms-console",
            on = "2026-12-24")
    @Test
    public void mapInspectNeverDisarmsDoubleClickAndSetTargetAim() throws Exception {
        placeConsoleFixture();
        long step = pinSeparationSectorStep();
        arrange("stellurgytest nav crystal-records " + consoleWhere() + " 1 ["
                + pointRecord("pin-alpha", step) + "," + pointRecord("pin-beta", 2 * step)
                + "," + pointRecord("pin-gamma", 3 * step) + "]");
        openConsoleByUseKey();

        JsonObject map = navMap();
        assertEquals(3, map.get("entryCount").getAsInt());
        assertEquals(3, map.get("allClusterMembersTotal").getAsInt());
        assertEquals("three pins a chart-width apart must form three clusters",
                3, map.get("totalClusters").getAsInt());
        assertEquals(0.0D, map.get("camSecX").getAsDouble(), 0.0D);
        assertEquals(0.0D, map.get("camSecZ").getAsDouble(), 0.0D);
        JsonArray nodes = map.getAsJsonArray("nodes");
        assertEquals(3, nodes.size());
        for (int i = 0; i < 3; i++) {
            assertEquals("cluster " + i + " holds one member", 1,
                    nodeByEntryIndex(nodes, i).get("memberCount").getAsInt());
        }

        // Aim at a typed sector, then arm: the armed state is what the inspect must not disturb.
        typeIntoBox("box_x", "-5000");
        typeIntoBox("box_y", "0");
        typeIntoBox("box_z", "0");
        long mAim = serverEvents().mark();
        bot().input().clickButtonAt(3);
        serverEvents().awaitRecordWithFields(mAim, "nav_command_received",
                "typed sector aim sends NET_AIM_TYPED", LINK_BUDGET_TICKS,
                "pos", consolePosString(), "id", "4");
        JsonObject aimed = serverNavStatus();
        assertEquals("-5000_0_0", aimed.get("target").getAsString());
        assertEquals("a typed coordinate aims at no body dimension",
                Constants.INVALID_PLANET, aimed.get("targetDim").getAsInt());
        assertFalse(aimed.get("armed").getAsBoolean());

        long mArm = serverEvents().mark();
        bot().input().clickButtonAt(5);
        serverEvents().await(mArm, "nav_arm_decided",
                "arm click reaches console and emits arm decision", LINK_BUDGET_TICKS);
        assertTrue("the armed verdict must be ARMED", Events.countRecords(
                serverEvents().since(mArm, "nav_arm_decided"), "outcome", "ARMED") > 0);
        assertTrue(serverNavStatus().get("armed").getAsBoolean());

        // A single click on the first pin, while armed: the inspect must leave the arm alone.
        JsonObject n0 = nodeByEntryIndex(navMap().getAsJsonArray("nodes"), 0);
        long mIns = serverEvents().mark();
        bot().input().click(n0.get("screenX").getAsInt(), n0.get("screenY").getAsInt(), 0);
        serverEvents().awaitRecordWithFields(mIns, "nav_command_received",
                "single click on a map pin delivers NET_INSPECT for it", LINK_BUDGET_TICKS,
                "pos", consolePosString(), "id", "8", "inspect", "0");
        JsonObject stIns = serverNavStatus();
        assertTrue(ARMED_INSPECT_FAILS, stIns.get("armed").getAsBoolean());
        assertEquals("-5000_0_0", stIns.get("target").getAsString());
        assertEquals(Constants.INVALID_PLANET, stIns.get("targetDim").getAsInt());
        assertEquals("an inspect must send no NET_PICK", 0,
                countWireIds(serverEvents().since(mIns, "nav_command_received"), 3));
        assertEquals(0, navMap().get("selectedCrystalIndex").getAsInt());
        assertEquals("pin-alpha", firstLine(tb("sel_name")));
        assertTrue("selecting a pin must enable Set target", btnByTag(25).get("enabled").getAsBoolean());
        renderTwoFrames();
        advanceDossierWindow();
        String dossier = firstLine(tb("dossier_1"));
        assertFalse("the dossier line must be a translation, never a raw key",
                dossier.isEmpty() || dossier.startsWith("msg."));

        // A single click on a DIFFERENT pin right after: still no disarm, no pick.
        JsonObject n1 = nodeByEntryIndex(navMap().getAsJsonArray("nodes"), 1);
        long mIns1 = serverEvents().mark();
        bot().input().click(n1.get("screenX").getAsInt(), n1.get("screenY").getAsInt(), 0);
        serverEvents().awaitRecordWithFields(mIns1, "nav_command_received",
                "second single click on a map pin delivers NET_INSPECT for it", LINK_BUDGET_TICKS,
                "pos", consolePosString(), "id", "8", "inspect", "1");
        assertEquals(1, navMap().get("selectedCrystalIndex").getAsInt());
        assertEquals("pin-beta", firstLine(tb("sel_name")));
        assertTrue("inspecting a second pin must leave the console armed",
                serverNavStatus().get("armed").getAsBoolean());
        assertEquals("-5000_0_0", serverNavStatus().get("target").getAsString());
        assertEquals("the second inspect must send no NET_PICK", 0,
                countWireIds(serverEvents().since(mIns1, "nav_command_received"), 3));

        // Set target on the selected pin: it aims that pin's cell and disarms.
        long mPick = serverEvents().mark();
        bot().input().clickButtonAt(25);
        serverEvents().awaitRecordWithFields(mPick, "nav_command_received",
                "Set target click sends NET_PICK", LINK_BUDGET_TICKS,
                "pos", consolePosString(), "id", "3");
        serverEvents().await(mPick, "nav_target_picked",
                "Set target click must aim the server's target", LINK_BUDGET_TICKS);
        JsonObject afterPick = serverNavStatus();
        assertEquals("aiming must target the selected entry's cell",
                navMap().getAsJsonArray("entries").get(1).getAsJsonObject().get("cell").getAsString(),
                afterPick.get("target").getAsString());
        assertFalse("aiming a new target must disarm the console", afterPick.get("armed").getAsBoolean());
        assertEquals(1, navMap().get("selectedCrystalIndex").getAsInt());

        // A disabled Set target never acts.
        long closeMark = serverEvents().mark();
        bot().input().pressScreenKey(Keyboard.KEY_ESCAPE);
        serverEvents().await(closeMark, "container_closed",
                "ESC closes the server container before the reopen", LINK_BUDGET_TICKS);
        openConsoleByUseKey();
        assertEquals(-1, navMap().get("selectedCrystalIndex").getAsInt());
        JsonObject disabled = btnByTag(25);
        assertFalse("a fresh screen with nothing selected must disable Set target",
                disabled.get("enabled").getAsBoolean());
        String beforeTarget = serverNavStatus().get("target").getAsString();
        long mDis = serverEvents().mark();
        bot().input().click(disabled.get("x").getAsInt() + disabled.get("width").getAsInt() / 2,
                disabled.get("y").getAsInt() + disabled.get("height").getAsInt() / 2, 0);
        advanceSilenceWindow();
        assertEquals("a disabled Set target must send no NET_PICK", 0,
                countWireIds(serverEvents().since(mDis, "nav_command_received"), 3));
        assertEquals("a disabled Set target must leave the aim untouched",
                beforeTarget, serverNavStatus().get("target").getAsString());

        // A double-click on the third pin aims it in one gesture.
        JsonObject n2 = nodeByEntryIndex(navMap().getAsJsonArray("nodes"), 2);
        long mDbl = serverEvents().mark();
        bot().input().clickTwice(n2.get("screenX").getAsInt(), n2.get("screenY").getAsInt());
        serverEvents().awaitRecordWithFields(mDbl, "nav_command_received",
                "double-click on a map pin delivers NET_PICK for it", LINK_BUDGET_TICKS,
                "pos", consolePosString(), "id", "3", "pick", "2");
        serverEvents().await(mDbl, "nav_target_picked",
                "the double-click aim must pick a target", LINK_BUDGET_TICKS);
        assertEquals(2, navMap().get("selectedCrystalIndex").getAsInt());
        assertEquals("pin-gamma", firstLine(tb("sel_name")));
        assertEquals("the double-click aim must aim the double-clicked entry's cell",
                navMap().getAsJsonArray("entries").get(2).getAsJsonObject().get("cell").getAsString(),
                serverNavStatus().get("target").getAsString());
        assertFalse(serverNavStatus().get("armed").getAsBoolean());

        // A drag pan moves the camera and sends nothing.
        JsonObject n1Fresh = nodeByEntryIndex(navMap().getAsJsonArray("nodes"), 1);
        double beforeCamX = navMap().get("camSecX").getAsDouble();
        int sx = n1Fresh.get("screenX").getAsInt();
        int sy = n1Fresh.get("screenY").getAsInt();
        long mDrag = serverEvents().mark();
        bot().input().pressMouseAt(sx, sy, 0);
        bot().input().moveMouseTo(sx + 10, sy);
        bot().input().moveMouseTo(sx + 22, sy + 5);
        bot().input().releaseMouseAt(sx + 22, sy + 5, 0);
        advanceSilenceWindow();
        assertEquals("a drag pan must send no NET_INSPECT", 0,
                countWireIds(serverEvents().since(mDrag, "nav_command_received"), 8));
        assertEquals("a drag pan must send no NET_PICK", 0,
                countWireIds(serverEvents().since(mDrag, "nav_command_received"), 3));
        assertEquals("a drag pan must leave the selection alone",
                2, navMap().get("selectedCrystalIndex").getAsInt());
        assertTrue("an LMB drag pan on the XZ chart must shift the camera's sector X",
                Math.abs(navMap().get("camSecX").getAsDouble() - beforeCamX) > 0.0D);

        // A micro-jitter release (travel under the pan threshold) still selects as a click.
        JsonObject n1Now = nodeByEntryIndex(navMap().getAsJsonArray("nodes"), 1);
        int jx = n1Now.get("screenX").getAsInt();
        int jy = n1Now.get("screenY").getAsInt();
        long mJit = serverEvents().mark();
        bot().input().pressMouseAt(jx, jy, 0);
        bot().input().moveMouseTo(jx + 2, jy);
        bot().input().releaseMouseAt(jx + 2, jy, 0);
        serverEvents().awaitRecordWithFields(mJit, "nav_command_received",
                "a micro-jitter release on a pin must still inspect it", LINK_BUDGET_TICKS,
                "pos", consolePosString(), "id", "8", "inspect", "1");
        assertEquals(1, navMap().get("selectedCrystalIndex").getAsInt());
        assertEquals("pin-beta", firstLine(tb("sel_name")));
        assertEquals("a micro-jitter click must not aim", 0,
                countWireIds(serverEvents().since(mJit, "nav_command_received"), 3));
    }

    // ── 7. strict sector/channel validation ────────────────────────────────────

    @Pins("INV-NVG-12")
    @Test
    public void strictSectorAndChannelValidationZeroPacketsAndRedHints() throws Exception {
        placeConsoleFixture();
        openConsoleByUseKey();
        assertTrue("the console must run in a locale the literals below quote",
                navMap().get("lang").getAsString().startsWith("en"));

        typeIntoBox("box_x", "12a");
        typeIntoBox("box_y", "-3400");
        typeIntoBox("box_z", "-901");
        long mBad = serverEvents().mark();
        bot().input().clickButtonAt(3);
        advanceSilenceWindow();
        assertEquals("invalid sector text must send zero NET_AIM_TYPED packets", 0,
                countWireIds(serverEvents().since(mBad, "nav_command_received"), 4));
        assertEquals("Invalid integer", firstLine(tb("sector_hint")));
        assertTrue("a refused aim must leave the target unset",
                serverNavStatus().get("target").isJsonNull());
        assertFalse(serverNavStatus().get("armed").getAsBoolean());

        typeIntoBox("box_x", "100");
        typeIntoBox("box_y", "-200");
        typeIntoBox("box_z", "300");
        long mAim = serverEvents().mark();
        bot().input().clickButtonAt(3);
        serverEvents().awaitRecordWithFields(mAim, "nav_command_received",
                "valid sector text sends NET_AIM_TYPED", LINK_BUDGET_TICKS,
                "pos", consolePosString(), "id", "4");
        assertEquals("100_-200_300", serverNavStatus().get("target").getAsString());
        assertEquals("Sector X, Y, Z", firstLine(tb("sector_hint")));

        int chBefore = serverNavStatus().get("channel").getAsInt();
        typeIntoBox("box_ch", "abc");
        long mChBad = serverEvents().mark();
        bot().input().clickButtonAt(4);
        advanceSilenceWindow();
        assertEquals("invalid channel text must send zero NET_SYNC_CHANNEL packets", 0,
                countWireIds(serverEvents().since(mChBad, "nav_command_received"), 5));
        assertEquals("Invalid channel: integer needed", firstLine(tb("channel_label")));
        assertEquals("a refused channel must leave the server's channel untouched",
                chBefore, serverNavStatus().get("channel").getAsInt());

        typeIntoBox("box_ch", "-2147483648");
        assertEquals("-2147483648", firstLine(tb("box_ch")));
        long mCh = serverEvents().mark();
        bot().input().clickButtonAt(4);
        serverEvents().awaitRecordWithFields(mCh, "nav_command_received",
                "valid channel text sends NET_SYNC_CHANNEL", LINK_BUDGET_TICKS,
                "pos", consolePosString(), "id", "5");
        assertEquals("the full negative int range must parse", Integer.MIN_VALUE,
                serverNavStatus().get("channel").getAsInt());
        assertEquals("Channel:", firstLine(tb("channel_label")));
    }

    // ── 8-9. the visual capture states ─────────────────────────────────────────

    @Pins({"INV-IVC-10", "MECH-HYP-15"})
    @Test
    public void visualCaptureEnglishStates() throws Exception {
        placeConsoleFixture();
        openConsoleByUseKey();
        assertTrue("this capture must run in English — pass the client lang property for it",
                navMap().get("lang").getAsString().startsWith("en"));
        captureAllStates("en");
    }

    @Pins({"INV-IVC-10", "MECH-HYP-15"})
    @Test
    public void visualCaptureRussianStates() throws Exception {
        placeConsoleFixture();
        openConsoleByUseKey();
        assertTrue("this capture must run in Russian — pass the client lang property for it",
                navMap().get("lang").getAsString().startsWith("ru"));
        captureAllStates("ru");
    }

    /**
     * The state tour both visual methods walk. Each state is reached with a player's own inputs
     * (the forecast snapshot aside, which is an arrangement), asserted on the live widget state,
     * and shot through the framebuffer with the HUD hidden.
     */
    private void captureAllStates(String loc) throws Exception {
        boolean ru = "ru".equals(loc);
        long closeProbe = serverEvents().mark();
        bot().input().pressScreenKey(Keyboard.KEY_ESCAPE);
        serverEvents().await(closeProbe, "container_closed",
                "the lang probe screen must close before the state tour", LINK_BUDGET_TICKS);

        // map_xz: the initial chart, five pins in three clusters, nothing selected.
        long step = pinSeparationSectorStep();
        arrange("stellurgytest nav crystal-records " + consoleWhere() + " 1 ["
                + pointRecord("pin-alpha", step) + "," + pointRecord("pin-beta", step + 1)
                + "," + pointRecord("pin-gamma", 2 * step) + "," + pointRecord("pin-delta", 2 * step + 1)
                + "," + pointRecord("pin-epsilon", 3 * step) + "]");
        openConsoleByUseKey();
        JsonObject map = navMap();
        assertEquals("XZ", map.get("plane").getAsString());
        assertEquals("CHART", map.get("scaleMode").getAsString());
        assertEquals(12.0D, map.get("chartPxPerLy").getAsDouble(), 0.0D);
        assertEquals(-1, map.get("selectedCrystalIndex").getAsInt());
        assertEquals(5, map.get("entryCount").getAsInt());
        assertEquals(5, map.get("allClusterMembersTotal").getAsInt());
        assertEquals(3, map.get("totalClusters").getAsInt());
        assertFalse("an off-ship console draws no ship marker", map.get("shipMarkerDrawn").getAsBoolean());
        assertFalse("an aimless console draws no course line", map.get("courseLineDrawn").getAsBoolean());
        assertEquals(ru ? "Ничего не выбрано" : "Nothing selected", firstLine(tb("sel_name")));
        String initialDossier = firstLine(tb("dossier_1"));
        assertFalse("the initial dossier line must be a translation",
                initialDossier.isEmpty() || initialDossier.startsWith("msg."));
        shoot("map_xz", loc);

        // map_xz_selected: one real single map-node click populates the card.
        JsonObject node = nodeByEntryIndex(navMap().getAsJsonArray("nodes"), 0);
        long mSel = serverEvents().mark();
        bot().input().click(node.get("screenX").getAsInt(), node.get("screenY").getAsInt(), 0);
        serverEvents().awaitRecordWithFields(mSel, "nav_command_received",
                "a single map-node click must inspect that pin", LINK_BUDGET_TICKS,
                "pos", consolePosString(), "id", "8", "inspect", "0");
        advanceDossierWindow();
        assertEquals(0, navMap().get("selectedCrystalIndex").getAsInt());
        assertTrue("selecting a pin must enable Set target", btnByTag(25).get("enabled").getAsBoolean());
        assertTrue("inspecting alone must leave the aim unset",
                serverNavStatus().get("target").isJsonNull());
        shoot("map_xz_selected", loc);

        // map_3d: three plane clicks reach the 3D projection, then an RMB drag rotates it.
        bot().input().clickButtonAt(23);
        renderTwoFrames();
        assertEquals("XY", navMap().get("plane").getAsString());
        bot().input().clickButtonAt(23);
        renderTwoFrames();
        assertEquals("YZ", navMap().get("plane").getAsString());
        bot().input().clickButtonAt(23);
        renderTwoFrames();
        assertEquals("D3", navMap().get("plane").getAsString());
        assertEquals(ru ? "Проекц.: 3D" : "Proj: 3D", btnByTag(23).get("text").getAsString());
        JsonObject threeD = navMap();
        double yawBefore = threeD.get("yawDeg").getAsDouble();
        int mapCx = threeD.get("mapX").getAsInt() + 190;
        int mapCy = threeD.get("mapY").getAsInt() + 90;
        bot().input().pressMouseAt(mapCx, mapCy, 1);
        bot().input().moveMouseTo(mapCx + 10, mapCy);
        bot().input().moveMouseTo(mapCx + 20, mapCy - 8);
        bot().input().moveMouseTo(mapCx + 30, mapCy - 10);
        bot().input().moveMouseTo(mapCx + 40, mapCy - 15);
        bot().input().releaseMouseAt(mapCx + 40, mapCy - 15, 1);
        renderTwoFrames();
        JsonObject rotated = navMap();
        assertTrue("an RMB drag in 3D must rotate the view",
                Math.abs(rotated.get("yawDeg").getAsDouble() - yawBefore) > 0.0D);
        assertEquals("a rotation must not pick", 0, rotated.get("selectedCrystalIndex").getAsInt());
        shoot("map_3d", loc);

        // system_zoom: AU scale on a local group of bodies, entered from D3 so btn_system's ortho-plane
        // reset is exercised on the captured screen as well (INV-NVG-24).
        long closeMap3d = serverEvents().mark();
        bot().input().pressScreenKey(Keyboard.KEY_ESCAPE);
        serverEvents().await(closeMap3d, "container_closed",
                "the 3D console must close before the AU-scale console is placed", LINK_BUDGET_TICKS);

        placeConsoleFixture();
        long auOffsetX = Math.round(0.8D * AstronomicalBodyHelper.BLOCKS_PER_AU);
        long auOffsetZ = Math.round(0.5D * AstronomicalBodyHelper.BLOCKS_PER_AU);
        arrange("stellurgytest nav crystal-records " + consoleWhere() + " 1 ["
                + pointRecordLocal("sys-star", "STAR", 0L, 0L, 0L) + ","
                + pointRecordLocal("sys-east", "PLANET", auOffsetX, 0L, 0L) + ","
                + pointRecordLocal("sys-west", "PLANET", -auOffsetX, 0L, 0L) + ","
                + pointRecordLocal("sys-north", "PLANET", 0L, 0L, -auOffsetZ) + ","
                + pointRecordLocal("sys-south", "PLANET", 0L, 0L, auOffsetZ) + "]");
        openConsoleByUseKey();
        JsonObject chartOfLocal = navMap();
        assertEquals(5, chartOfLocal.get("entryCount").getAsInt());
        assertEquals("five bodies within 1 AU merge into one cluster at light-year scale",
                1, chartOfLocal.get("totalClusters").getAsInt());

        bot().input().clickButtonAt(23);
        renderTwoFrames();
        bot().input().clickButtonAt(23);
        renderTwoFrames();
        bot().input().clickButtonAt(23);
        renderTwoFrames();
        assertEquals("D3", navMap().get("plane").getAsString());

        bot().input().clickButtonAt(21);
        renderTwoFrames();
        JsonObject system = navMap();
        assertEquals("SYSTEM", system.get("scaleMode").getAsString());
        assertEquals(96.0D, system.get("pxPerUnit").getAsDouble(), 0.0D);
        assertEquals("XZ", system.get("plane").getAsString());
        assertEquals(ru ? "Проекц.: XZ" : "Proj: XZ", btnByTag(23).get("text").getAsString());
        assertEquals("five local bodies separate into five clusters at AU scale",
                5, system.get("totalClusters").getAsInt());
        assertEquals(5, system.get("allClusterMembersTotal").getAsInt());
        JsonArray systemNodes = system.getAsJsonArray("nodes");
        assertEquals("all five AU clusters must stand inside the drawn plot", 5, systemNodes.size());
        for (JsonElement sysEl : systemNodes) {
            JsonObject sysNode = sysEl.getAsJsonObject();
            assertEquals(1, sysNode.get("memberCount").getAsInt());
            int sx = sysNode.get("screenX").getAsInt();
            int sy = sysNode.get("screenY").getAsInt();
            assertTrue("an AU pin must lie inside the map canvas horizontally",
                    sx >= system.get("mapX").getAsInt()
                            && sx < system.get("mapX").getAsInt() + system.get("mapW").getAsInt());
            assertTrue("an AU pin must lie inside the map canvas vertically",
                    sy >= system.get("mapY").getAsInt()
                            && sy < system.get("mapY").getAsInt() + system.get("mapH").getAsInt());
        }
        shoot("system_zoom", loc);
        long closeOne = serverEvents().mark();
        bot().input().pressScreenKey(Keyboard.KEY_ESCAPE);
        serverEvents().await(closeOne, "container_closed",
                "the chart tour's console must close before the error states", LINK_BUDGET_TICKS);

        // empty_error and channel_error on a fresh console.
        placeConsoleFixture();
        openConsoleByUseKey();
        typeIntoBox("box_x", "12a");
        typeIntoBox("box_y", "-3400");
        typeIntoBox("box_z", "-901");
        long mBad = serverEvents().mark();
        bot().input().clickButtonAt(3);
        advanceSilenceWindow();
        assertEquals("invalid sector text must send zero NET_AIM_TYPED packets", 0,
                countWireIds(serverEvents().since(mBad, "nav_command_received"), 4));
        assertEquals(ru ? "Введите целое число" : "Invalid integer", firstLine(tb("sector_hint")));
        assertTrue("a refused aim must leave the target unset",
                serverNavStatus().get("target").isJsonNull());
        shoot("empty_error", loc);
        typeIntoBox("box_ch", "abc");
        long mChBad = serverEvents().mark();
        bot().input().clickButtonAt(4);
        advanceSilenceWindow();
        assertEquals("invalid channel text must send zero NET_SYNC_CHANNEL packets", 0,
                countWireIds(serverEvents().since(mChBad, "nav_command_received"), 5));
        assertEquals(ru ? "Неверный канал: нужно целое" : "Invalid channel: integer needed",
                firstLine(tb("channel_label")));
        shoot("channel_error", loc);
        long closeTwo = serverEvents().mark();
        bot().input().pressScreenKey(Keyboard.KEY_ESCAPE);
        serverEvents().await(closeTwo, "container_closed",
                "the error-state console must close before the advisory states", LINK_BUDGET_TICKS);

        // advisory_tooltip and advisory_scrolled on a fresh console with a real ship crystal.
        placeConsoleFixture();
        arrange("stellurgytest nav crystal " + consoleWhere() + " 1 3 100");
        openConsoleByUseKey();
        applyForecastModeLocally(0);
        JsonObject box = tb("forecast_box");
        assertTrue(box.get("scrollbar").getAsBoolean());
        int maxScroll = box.get("maxScroll").getAsInt();
        assertEquals("a fresh screen pins the advisory to its bottom",
                maxScroll, box.get("scrollOffset").getAsInt());
        String verdict = navMap().get("expectedVerdictText").getAsString();
        assertFalse("the verdict must be translated in " + loc, verdict.startsWith("msg."));
        assertVerdictLastOnScreen(box, verdict);
        JsonObject slot1 = slotObj(bot().reportSlots().getAsJsonArray("slots"), 1);
        assertNotNull("the seeded crystal must sit in the ship slot", slot1);
        assertTrue(slot1.get("hasStack").getAsBoolean());
        JsonObject advMap = navMap();
        bot().input().moveMouseTo(advMap.get("guiLeft").getAsInt() + slot1.get("x").getAsInt() + 8,
                advMap.get("guiTop").getAsInt() + slot1.get("y").getAsInt() + 8);
        shoot("advisory_tooltip", loc);
        int fcx = box.get("x").getAsInt() + box.get("width").getAsInt() / 2;
        int fcy = box.get("y").getAsInt() + box.get("height").getAsInt() / 2;
        bot().input().scrollOneNotch(fcx, fcy, true);
        bot().input().scrollOneNotch(fcx, fcy, true);
        renderTwoFrames();
        assertTrue("the scrolled state needs at least two notches of scroll room", maxScroll >= 2);
        assertEquals("two wheel-up notches must step the offset up by two",
                maxScroll - 2, tb("forecast_box").get("scrollOffset").getAsInt());
        bot().input().moveMouseTo(advMap.get("guiLeft").getAsInt() + 448,
                advMap.get("guiTop").getAsInt() + 172);
        shoot("advisory_scrolled", loc);
        long closeThree = serverEvents().mark();
        bot().input().pressScreenKey(Keyboard.KEY_ESCAPE);
        serverEvents().await(closeThree, "container_closed",
                "the advisory console must close before the ellipsis state", LINK_BUDGET_TICKS);

        // ellipsis_card: a name wider than the card must be cut with an ellipsis.
        placeConsoleFixture();
        String longName = "Alpha Centauri Very Long Exoplanet Survey Name That Exceeds Card Width";
        arrange("stellurgytest nav crystal-records " + consoleWhere() + " 1 ["
                + pointRecord(longName, step) + "]");
        openConsoleByUseKey();
        selectCrystalIndex(0);
        advanceDossierWindow();
        String shown = firstLine(tb("sel_name"));
        assertTrue("a name wider than the card must be cut with an ellipsis: " + shown,
                shown.endsWith("…"));
        assertTrue("the cut name must be shorter than the entry's full name",
                shown.length() < longName.length());
        shoot("ellipsis_card", loc);
        long closeFour = serverEvents().mark();
        bot().input().pressScreenKey(Keyboard.KEY_ESCAPE);
        serverEvents().await(closeFour, "container_closed",
                "the ellipsis console must close at the end of the tour", LINK_BUDGET_TICKS);
    }

    // ── the fixture ────────────────────────────────────────────────────────────

    /**
     * Lay a fresh stone platform with a navigation console on it, spaced along the plot from the
     * previous one, stand the player before it with an empty hand, and record where it stands.
     * Only the first call of a method pre-clears the volume: the plots are open air by contract.
     */
    private void placeConsoleFixture() throws Exception {
        FixtureSite site = site();
        int k = consoleCount++;
        int px0 = site.x + 8 * k;
        String what = "navigation console fixture " + k;
        if (k == 0) {
            Events.Probe probe = command -> arrange(command).raw();
            site.requireClear(probe, 8, 8, what + " — the working volume must start empty");
        }
        Reply floor = arrange("stellurgytest fill " + site.dim
                + " " + px0 + " " + site.y + " " + site.z
                + " " + (px0 + PLATFORM_EDGE - 1) + " " + site.y + " " + (site.z + PLATFORM_EDGE - 1)
                + " minecraft:stone");
        scenario().requireArranged(what + " — the platform did not lay cleanly: " + floor.raw(),
                floor.ok() && floor.integer("placed") == PLATFORM_EDGE * PLATFORM_EDGE);
        int bx = px0 + 3;
        int by = site.y + 1;
        int bz = site.z + 1;
        Reply placed = act("stellurgytest block place " + site.dim
                + " " + bx + " " + by + " " + bz + " stellurgy:navigationcomputer 0 0");
        scenario().requireArranged(what + ": " + placed.raw(),
                placed.ok() && "stellurgy:navigationcomputer".equals(placed.text("block")));
        consoleDim = site.dim;
        consolePos = new int[]{bx, by, bz};
        // From the arrange reply, not a client blockState read: the client learns the
        // placement through a chunk update, so an immediate read races it (an early read
        // sees air and every later pick of the real console fails the id check), and the
        // aim loop's own ray-trace pick is what proves the client holds the console.
        expectedBlockId = placed.text("block");
        standOnFloorTheClientHolds(bx + 0.5D, site.y + 1, bz + 3.5D, 180.0F, 30.0F, what);
        emptyTheHandOnClient(what + " — an empty hand, so the use key reaches the console");
    }

    // ── opening the screen through a player's own use key ──────────────────────

    /**
     * Aim at the console from where the player actually stands, confirm the crosshair's own pick
     * names the block, press the use key through the input pipeline, and read the client's own
     * naming of what opened. The open window comes BEFORE the screen assert, so a build that
     * routes the console to the wrong screen fails on the screen equality itself.
     */
    @Wait(shape = Wait.Shape.STIMULUS,
            at = "for (int attempt = 0; attempt < AIM_ATTEMPTS; attempt++) {",
            why = "Each pass sends a setLook input computed from freshly read player position toward"
                    + " the console block until the vanilla ray-trace reportMouseOver confirms the"
                    + " crosshair is on it; inputs steer from readings and every pass sends input"
                    + " before the goal check.")
    private void openConsoleByUseKey() throws Exception {
        JsonObject self = bot().reportState();
        scenario().requireArranged("opening the console — no player position to aim from: " + self,
                self != null && self.has("playerX") && self.has("playerY") && self.has("playerZ"));
        boolean aimed = false;
        String lastPick = "never read";
        for (int attempt = 0; attempt < AIM_ATTEMPTS; attempt++) {
            JsonObject st = bot().reportState();
            double dx = consolePos[0] + 0.5D - st.get("playerX").getAsDouble();
            double dy = consolePos[1] + 0.5D - (st.get("playerY").getAsDouble() + EYE_HEIGHT);
            double dz = consolePos[2] + 0.5D - st.get("playerZ").getAsDouble();
            bot().input().setLook(
                    (float) Math.toDegrees(Math.atan2(-dx, dz)),
                    (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz))));
            bot().waitWorldTicks(AIM_STEP_TICKS);
            JsonObject pick = bot().reportMouseOver();
            lastPick = String.valueOf(pick);
            boolean onBlock = pick != null && "BLOCK".equals(fieldOf(pick, "typeOfHit"))
                    && expectedBlockId != null && expectedBlockId.equals(fieldOf(pick, "block"))
                    && pick.has("blockX") && pick.get("blockX").getAsInt() == consolePos[0]
                    && pick.has("blockY") && pick.get("blockY").getAsInt() == consolePos[1]
                    && pick.has("blockZ") && pick.get("blockZ").getAsInt() == consolePos[2];
            if (onBlock) {
                aimed = true;
                break;
            }
        }
        assertTrue("the crosshair must be confirmed on the navigation console block before the"
                + " use-key press: " + lastPick, aimed);
        long openMark = clientEvents().mark();
        bot().input().setKey(-99, true);
        bot().input().setKey(-99, false);
        advanceDossierWindow();
        assertEquals(GUI_OPEN_FAILS, GUI_NAV_FQCN, bot().reportState().get("screen").getAsString());
        clientEvents().await(openMark, "client_gui_opened",
                "the use key on the console must open a client GUI", LINK_BUDGET_TICKS);
    }

    // ── exact-index selection through the real search box ──────────────────────

    /**
     * Select the entry at {@code targetIndex} with nothing but a player's own typing and Find
     * clicks: type the entry's own name into the search box (capped to the box's width), compute
     * the entry's rank among its own matches with the search contract's own rule, click Find once
     * per match ahead of it, and link on the one NET_INSPECT the final click sends for the target
     * index. The server processes the ordered packet stream FIFO, so the linked record for the
     * target index means every click ahead of it has been served too.
     */
    private void selectCrystalIndex(int targetIndex) throws Exception {
        JsonObject map = navMap();
        JsonArray entries = map.getAsJsonArray("entries");
        int total = entries.size();
        assertTrue("targetIndex in bounds: 0 <= " + targetIndex + " < " + total,
                targetIndex >= 0 && targetIndex < total);
        String name = entries.get(targetIndex).getAsJsonObject().get("name").getAsString();
        assertFalse("crystal entry must carry non-empty name for search selection",
                name.trim().isEmpty());
        String q = name.length() > 60 ? name.substring(0, 60).trim() : name.trim();
        String needle = q.toLowerCase(Locale.ROOT);
        int matchCount = 0;
        int rank = -1;
        for (int i = 0; i < total; i++) {
            String entryName = entries.get(i).getAsJsonObject().get("name").getAsString();
            if (entryName.toLowerCase(Locale.ROOT).contains(needle)) {
                if (i == targetIndex) {
                    rank = matchCount;
                }
                matchCount++;
            }
        }
        assertTrue("target entry must be among its own search matches", rank >= 0 && rank < matchCount);
        typeIntoBox("box_search", q);
        int clicksToDo = rank + 1;
        long m = serverEvents().mark();
        for (int c = 0; c < clicksToDo; c++) {
            bot().input().clickButtonAt(24);
        }
        serverEvents().awaitRecordWithFields(m, "nav_command_received",
                "last Find cycle click delivers NET_INSPECT for target crystal index to server",
                LINK_BUDGET_TICKS, "pos", consolePosString(), "id", "8",
                "inspect", Integer.toString(targetIndex));
        assertEquals("selection after exact Find cycle must equal target crystal index",
                targetIndex, navMap().get("selectedCrystalIndex").getAsInt());
    }

    // ── typed input into the screen's own boxes ────────────────────────────────

    /** Click a box's centre from its reported rect, so focus never depends on the resolution. */
    private void clickTextBox(String id) throws Exception {
        JsonObject box = tb(id);
        bot().input().click(box.get("x").getAsInt() + box.get("width").getAsInt() / 2,
                box.get("y").getAsInt() + box.get("height").getAsInt() / 2, 0);
    }

    /**
     * Clear a focused box whatever position the click left the caret in: backspace deletes
     * everything left of the caret down to zero, and Delete everything right of it, so n of each
     * leaves the box empty from any caret. Both are plain counter loops of pure input.
     */
    private void clearFocusedBox(String id) throws Exception {
        clickTextBox(id);
        String cur = firstLine(tb(id));
        int n = Math.max(12, cur.length() + 4);
        for (int i = 0; i < n; i++) {
            bot().input().pressScreenKey(Keyboard.KEY_BACK);
        }
        for (int i = 0; i < n; i++) {
            bot().input().pressScreenKey(Keyboard.KEY_DELETE);
        }
        assertEquals("clearing box " + id + " must leave it empty", "", firstLine(tb(id)));
    }

    /**
     * Type a string in chunks no longer than 32 characters with no character appearing more than
     * twice per chunk, so the keyboard event pipeline never sees a run it could coalesce. The
     * chunk boundary is computed in a pure scan over what the current chunk already holds.
     */
    private void typeSafely(String text) throws Exception {
        StringBuilder chunk = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            int seen = 0;
            for (int j = 0; j < chunk.length(); j++) {
                if (chunk.charAt(j) == c) {
                    seen++;
                }
            }
            if (chunk.length() >= 32 || seen >= 2) {
                bot().input().typeText(chunk.toString());
                chunk.setLength(0);
            }
            chunk.append(c);
        }
        if (chunk.length() > 0) {
            bot().input().typeText(chunk.toString());
        }
    }

    private void typeIntoBox(String id, String text) throws Exception {
        clearFocusedBox(id);
        typeSafely(text);
        assertEquals("typed text must appear in focused box " + id, text, firstLine(tb(id)));
    }

    // ── windows and frames ─────────────────────────────────────────────────────

    @Wait(shape = Wait.Shape.EXPERIMENT, at = "bot().waitWorldTicks(DOSSIER_WINDOW_TICKS);",
            why = "The dossier card and the forecast snapshot arrive as machine packets the client's"
                    + " event log records no line for, so no published record can close this wait. The"
                    + " dose is forty client ticks of open time, and the assertion that follows names"
                    + " the post-window read, never the timing.")
    private void advanceDossierWindow() throws Exception {
        bot().waitWorldTicks(DOSSIER_WINDOW_TICKS);
    }

    @Wait(shape = Wait.Shape.EXPERIMENT, at = "bot().waitWorldTicks(SILENCE_WINDOW_TICKS);",
            why = "A refused packet sends nothing, so no record can close the window in which"
                    + " 'nothing happened' is the verdict; the dose is twenty client ticks and the"
                    + " count that follows is over the server's whole log since the mark.")
    private void advanceSilenceWindow() throws Exception {
        bot().waitWorldTicks(SILENCE_WINDOW_TICKS);
    }

    @Wait(shape = Wait.Shape.EXPERIMENT, at = "bot().waitWorldTicks(RENDER_WINDOW_TICKS);",
            why = "Two client ticks advance two drawScreen passes, so a state written this frame is"
                    + " drawn on the next; the frame count is the dose and the pixel read that"
                    + " follows names both frames.")
    private void renderTwoFrames() throws Exception {
        bot().waitWorldTicks(RENDER_WINDOW_TICKS);
    }

    // ── the forecast arrangement and the captures ──────────────────────────────

    private void applyForecastModeLocally(int mode) throws Exception {
        JsonObject applied = bot().invokeStaticInt(
                "dev.stannismod.stellurgy.test.client.NavForecastArrangement",
                "applyForecastMode", consolePos[0], consolePos[1], consolePos[2], mode);
        assertEquals("the forecast arrangement must report its return value",
                "1", applied.get("returned").getAsString());
        renderTwoFrames();
    }

    /**
     * Capture one frame with the HUD hidden and decode it. The screenshot itself renders a fresh
     * frame after the mouse state that preceded it, so no tick sleep stands before the capture.
     */
    private BufferedImage captureFrame(String name) throws Exception {
        JsonObject hud = bot().setHudHidden(true);
        BufferedImage image;
        try {
            JsonObject shot = bot().screenshot(name);
            assertTrue("the capture must exist: " + name, shot.get("exists").getAsBoolean());
            assertTrue("the capture must carry pixels: " + name, shot.get("bytes").getAsLong() > 0L);
            assertTrue("the capture must come through the framebuffer: " + name,
                    shot.get("framebuffer").getAsBoolean());
            image = ImageIO.read(new java.io.File(shot.get("path").getAsString()));
        } finally {
            bot().setHudHidden(hud != null && hud.has("previous") && hud.get("previous").getAsBoolean());
        }
        assertNotNull("the capture must decode as an image: " + name, image);
        return image;
    }

    /**
     * Shoot one visual state: assert the frame stack is flushed, the placed labels do not overlap
     * and no drawn line leaks a raw lang key, then take the picture through the framebuffer and
     * keep it outside the throwaway game directory.
     */
    private void shoot(String stateName, String loc) throws Exception {
        JsonObject map = navMap();
        assertEquals("the frame stack must be flushed after every state " + stateName,
                0, map.get("frameStackSize").getAsInt());
        JsonArray labels = map.getAsJsonArray("labels");
        int overlaps = 0;
        for (int i = 0; i < labels.size(); i++) {
            JsonObject a = labels.get(i).getAsJsonObject();
            for (int j = i + 1; j < labels.size(); j++) {
                JsonObject b = labels.get(j).getAsJsonObject();
                boolean disjoint = a.get("x").getAsInt() + a.get("w").getAsInt() <= b.get("x").getAsInt()
                        || b.get("x").getAsInt() + b.get("w").getAsInt() <= a.get("x").getAsInt()
                        || a.get("y").getAsInt() + a.get("h").getAsInt() <= b.get("y").getAsInt()
                        || b.get("y").getAsInt() + b.get("h").getAsInt() <= a.get("y").getAsInt();
                if (!disjoint) {
                    overlaps++;
                }
            }
        }
        assertEquals("placed labels never overlap: " + stateName, 0, overlaps);
        assertTrue("the cull count must never be negative: " + stateName,
                map.get("culled").getAsInt() >= 0);
        for (JsonElement element : bot().reportButtons().getAsJsonArray("textBlocks")) {
            JsonObject block = element.getAsJsonObject();
            for (JsonElement line : block.getAsJsonArray("allLines")) {
                String text = line.getAsString();
                assertFalse("no drawn line may leak a raw lang key (" + stateName + "): " + text,
                        text.startsWith("msg."));
            }
        }
        String pngName = stateName + "_" + loc + ".png";
        JsonObject hud = bot().setHudHidden(true);
        JsonObject shot;
        try {
            shot = bot().screenshot(pngName);
        } finally {
            bot().setHudHidden(hud != null && hud.has("previous") && hud.get("previous").getAsBoolean());
        }
        assertTrue("the capture must exist: " + stateName, shot.get("exists").getAsBoolean());
        assertTrue("the capture must carry pixels: " + stateName, shot.get("bytes").getAsLong() > 0L);
        assertTrue("the capture must come through the framebuffer: " + stateName,
                shot.get("framebuffer").getAsBoolean());
        Path kept = TestArtefacts.keepCopy("nav-gui-p3", pngName,
                Paths.get(shot.get("path").getAsString()));
        scenario().record("picture", kept);
        assertTrue("the kept picture must exist: " + stateName, kept.toFile().isFile());
        assertTrue("the kept picture must carry bytes: " + stateName, kept.toFile().length() > 0L);
    }

    // ── JSON lookups and reads ─────────────────────────────────────────────────

    private JsonObject serverNavStatus() throws Exception {
        JsonObject status = new JsonParser().parse(read("stellurgytest nav status " + consoleDim
                + " " + consolePos[0] + " " + consolePos[1] + " " + consolePos[2]).raw()).getAsJsonObject();
        assertTrue("nav status must answer ok: " + status, status.get("ok").getAsBoolean());
        return status;
    }

    private JsonObject navMap() throws Exception {
        JsonObject map = bot().reportButtons().getAsJsonObject("navMap");
        assertNotNull("report_buttons on GuiNavigationComputer must carry navMap object", map);
        return map;
    }

    private JsonObject tb(String id) throws Exception {
        JsonObject found = null;
        for (JsonElement element : bot().reportButtons().getAsJsonArray("textBlocks")) {
            JsonObject block = element.getAsJsonObject();
            if (id.equals(block.get("id").getAsString())) {
                found = block;
                break;
            }
        }
        assertNotNull("textBlocks must contain widget " + id, found);
        return found;
    }

    private static String firstLine(JsonObject block) {
        return block.getAsJsonArray("lines").get(0).getAsString();
    }

    private JsonObject btnByTag(int tag) throws Exception {
        JsonObject found = null;
        for (JsonElement element : bot().reportButtons().getAsJsonArray("buttons")) {
            JsonObject button = element.getAsJsonObject();
            if (button.has("tag") && button.get("tag").getAsInt() == tag) {
                found = button;
                break;
            }
        }
        assertNotNull("buttons must contain tag " + tag, found);
        return found;
    }

    private static JsonObject nodeByEntryIndex(JsonArray nodes, int labelEntryIndex) {
        JsonObject found = null;
        for (JsonElement element : nodes) {
            JsonObject node = element.getAsJsonObject();
            if (node.get("labelEntryIndex").getAsInt() == labelEntryIndex) {
                found = node;
                break;
            }
        }
        assertNotNull("the map must show a node for entry " + labelEntryIndex, found);
        return found;
    }

    private static JsonObject slotObj(JsonArray slots, int slotNumber) {
        for (JsonElement element : slots) {
            JsonObject slot = element.getAsJsonObject();
            if (slot.get("slot").getAsInt() == slotNumber) {
                return slot;
            }
        }
        return null;
    }

    private static int findHotbarSlotWithItem(JsonArray slots, String regId) {
        for (JsonElement element : slots) {
            JsonObject slot = element.getAsJsonObject();
            if (slot.get("playerSlot").getAsBoolean() && itemMatches(slot, regId)) {
                return slot.get("slot").getAsInt();
            }
        }
        return -1;
    }

    private static boolean itemMatches(JsonObject slot, String regId) {
        return slot.has("item") && slot.get("item").isJsonPrimitive()
                && regId.equalsIgnoreCase(slot.get("item").getAsString());
    }

    /** True when slot 1 still holds the crystal stack it held with the same count. */
    private boolean slotOneHoldsCrystalWithCount(int expectedCount) throws Exception {
        JsonObject slot1 = slotObj(bot().reportSlots().getAsJsonArray("slots"), 1);
        return slot1 != null && slot1.get("hasStack").getAsBoolean()
                && itemMatches(slot1, CRYSTAL_ITEM)
                && slot1.get("count").getAsInt() == expectedCount;
    }

    /** Count the records a since-reply holds for one machine wire id, parsed as JSON. */
    private static int countWireIds(String sinceReply, int wireId) {
        int count = 0;
        for (String record : Events.records(sinceReply)) {
            JsonObject parsed = new JsonParser().parse(record).getAsJsonObject();
            if (parsed.has("id") && parsed.get("id").getAsInt() == wireId) {
                count++;
            }
        }
        return count;
    }

    private static String fieldOf(JsonObject reply, String field) {
        return reply != null && reply.has(field) && reply.get(field).isJsonPrimitive()
                ? reply.get(field).getAsString() : null;
    }

    private String consoleWhere() {
        return consoleDim + " " + consolePos[0] + " " + consolePos[1] + " " + consolePos[2];
    }

    private String consolePosString() {
        return consolePos[0] + "," + consolePos[1] + "," + consolePos[2];
    }

    /**
     * The sector step that puts two pins 55 chart pixels apart at the default 12 px per light
     * year: one light year is BLOCKS_PER_LIGHT_YEAR blocks and one sector is CELL blocks, so the
     * step is the sector count 55 px spans, rounded up so the pins never merge.
     */
    private static long pinSeparationSectorStep() {
        double sectorsPerLy = AstronomicalBodyHelper.BLOCKS_PER_LIGHT_YEAR / (double) GalacticCoord.CELL;
        return (long) Math.ceil(55.0D * sectorsPerLy / 12.0D);
    }

    /** One point-record for the crystal-records arrangement verb, built with Gson. */
    private static String pointRecord(String name, long sectorX) {
        JsonObject record = new JsonObject();
        record.addProperty("identity", "point");
        record.addProperty("name", name);
        record.addProperty("kind", "PLANET");
        record.addProperty("detail", "TELESCOPE");
        record.addProperty("tick", 0L);
        JsonArray coord = new JsonArray();
        coord.add(sectorX);
        coord.add(0L);
        coord.add(0L);
        coord.add(0L);
        coord.add(0L);
        coord.add(0L);
        record.add("coord", coord);
        return record.toString();
    }

    /** Point-record at sector (0,0,0) plus local block offsets, built with Gson. */
    private static String pointRecordLocal(String name, String kind, long lx, long ly, long lz) {
        JsonObject record = new JsonObject();
        record.addProperty("identity", "point");
        record.addProperty("name", name);
        record.addProperty("kind", kind);
        record.addProperty("detail", "TELESCOPE");
        record.addProperty("tick", 0L);
        JsonArray coord = new JsonArray();
        coord.add(0L);
        coord.add(0L);
        coord.add(0L);
        coord.add(lx);
        coord.add(ly);
        coord.add(lz);
        record.add("coord", coord);
        return record.toString();
    }

    // ── pixel comparison ───────────────────────────────────────────────────────

    private static int countDiffsOutsideRect(BufferedImage a, BufferedImage b,
            int rectX0, int rectY0, int rectX1, int rectY1) {
        int diff = 0;
        for (int y = 0; y < Math.min(a.getHeight(), b.getHeight()); y++) {
            for (int x = 0; x < Math.min(a.getWidth(), b.getWidth()); x++) {
                boolean inside = x >= rectX0 && x < rectX1 && y >= rectY0 && y < rectY1;
                if (!inside && a.getRGB(x, y) != b.getRGB(x, y)) {
                    diff++;
                }
            }
        }
        return diff;
    }

    private static int countDiffsInRegion(BufferedImage a, BufferedImage b,
            int x0, int y0, int x1, int y1) {
        int diff = 0;
        for (int y = Math.max(0, y0); y < Math.min(a.getHeight(), y1); y++) {
            for (int x = Math.max(0, x0); x < Math.min(a.getWidth(), x1); x++) {
                if (a.getRGB(x, y) != b.getRGB(x, y)) {
                    diff++;
                }
            }
        }
        return diff;
    }

    private static int countDiffsInRegionOutsideRect(BufferedImage a, BufferedImage b,
            int regionX0, int regionY0, int regionX1, int regionY1,
            int rectX0, int rectY0, int rectX1, int rectY1) {
        int diff = 0;
        for (int y = Math.max(0, regionY0); y < Math.min(a.getHeight(), regionY1); y++) {
            for (int x = Math.max(0, regionX0); x < Math.min(a.getWidth(), regionX1); x++) {
                boolean inside = x >= rectX0 && x < rectX1 && y >= rectY0 && y < rectY1;
                if (!inside && a.getRGB(x, y) != b.getRGB(x, y)) {
                    diff++;
                }
            }
        }
        return diff;
    }
}
