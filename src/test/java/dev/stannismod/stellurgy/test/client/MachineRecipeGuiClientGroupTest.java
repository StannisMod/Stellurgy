package dev.stannismod.stellurgy.test.client;

import com.github.stannismod.forge.testing.TestArtefacts;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.FluidStored;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Wait;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.function.Predicate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * A real machine's recipe execution on screen: the world workpiece on the cutting bed and in the
 * rolling nip, the side recipe readout panel (item icons, detail text and tank mB text drawn on the
 * GUI itself), its two read-only display slots, and the rule that a hover tooltip belongs only to
 * an item under the cursor.
 *
 * <p>NEW-GROUP: machine recipe execution visuals and item-only tooltips. The existing machine GUI
 * group covers hatch/chip/panning/button click surfaces and does not capture framebuffer
 * screenshots; this group boots its shared client once with a readable framebuffer
 * ({@code clientNeedsFramebuffer()}) so running and idle screens are verified both by records and
 * by real PNG captures.</p>
 *
 * <p>What wiring this group does and does not exercise: opening the controller goes through
 * {@code ClientBot#interactBlock} (client {@code processRightClickBlock} -> real use-item-on-block
 * packet -> server interaction path), not through crosshair raycast look. Slot seal clicks go
 * through BOTH the client's real input loop ({@code PlayerInput.clickSlotAt} and Shift+click) and
 * {@code ClientBot#clickSlot} with explicit click modes ({@code handleMouseClick} ->
 * {@code windowClick} -> server {@code Container#slotClick}). Hover observations move the cursor
 * through {@code PlayerInput#click} and read what vanilla and module tooltip hooks actually drew.
 * Non-item tooltip silence is paired with a positive item hover over a display slot's item on the
 * same record types in the same method.</p>
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class MachineRecipeGuiClientGroupTest extends AbstractSharedClientTest {

    private static final int LINK_BUDGET_TICKS = 420;
    private static final int OPEN_BUDGET_TICKS = 160;

    /** One formed mill's coordinates and the recipe row it was filled from. */
    private static final class MillFixture {
        int dim, cx, cy, cz;
        int[] inputPos, outputPos, powerPos, liquidPos;
        Reply recipe;
        String inItem, outItem;
        int inMeta, inCount, outCount, waterMb, waterFilled, cycle;
    }

    @Override
    protected String subsystem() {
        return "machine-recipe-gui";
    }

    @Override
    protected boolean clientNeedsFramebuffer() {
        return true;
    }

    private static String coordsOf(int[] pos) {
        return pos[0] + " " + pos[1] + " " + pos[2];
    }

    private static boolean atMachine(String record, int x, int y, int z) {
        return Events.number(record, "x") == x && Events.number(record, "y") == y
                && Events.number(record, "z") == z;
    }

    private static boolean anyRecordMatching(String sinceReply, String type, Predicate<String> recordTest) {
        return findMatching(sinceReply, type, recordTest) != null;
    }

    private static String lastMatchingRecord(String sinceReply, String type, Predicate<String> recordTest) {
        String found = null;
        for (String r : Events.records(sinceReply)) {
            if (type.equals(Events.text(r, "type")) && recordTest.test(r)) {
                found = r;
            }
        }
        return found;
    }

    private static String findMatching(String sinceReply, String type, Predicate<String> recordTest) {
        for (String r : Events.records(sinceReply)) {
            if (type.equals(Events.text(r, "type")) && recordTest.test(r)) {
                return r;
            }
        }
        return null;
    }

    private static int countType(String sinceReply, String type) {
        int n = 0;
        for (String r : Events.records(sinceReply)) {
            if (type.equals(Events.text(r, "type"))) {
                n++;
            }
        }
        return n;
    }

    private static Reply slotByNumber(Reply clientSlots, int slotNumber) {
        for (String element : clientSlots.objectArray("slots")) {
            Reply slot = Reply.of(element);
            if (slot.integer("slot") == slotNumber) {
                return slot;
            }
        }
        return null;
    }

    private static String slotFingerprint(Reply clientSlots, int slotNumber) {
        Reply slot = slotByNumber(clientSlots, slotNumber);
        if (slot == null) {
            return "<missing>";
        }
        return slot.text("stackItem") + "x" + slot.integer("stackCount");
    }

    private Reply sawmillRecipe() throws Exception {
        Reply first = read("stellurgytest machine recipe-info TileCuttingMachine 0");
        scenario().requireArranged("cutting recipe list readable without error: " + first, !first.has("error"));
        int total = first.integer("totalRecipes");
        Reply chosen = null;
        for (int i = 0; i < total; i++) {
            Reply cand = read("stellurgytest machine recipe-info TileCuttingMachine " + i);
            scenario().requireArranged("cutting recipe " + i + " read without error", !cand.has("error"));
            String[] ings = cand.objectArray("ingredients");
            String[] fluids = cand.objectArray("fluidIngredients");
            String[] outs = cand.objectArray("outputs");
            if (chosen == null && ings.length == 1 && fluids.length == 0 && outs.length == 1) {
                Reply in0 = Reply.of(ings[0]);
                Reply out0 = Reply.of(outs[0]);
                if ("minecraft:log".equals(in0.text("item")) && in0.integer("meta") == 0
                        && "minecraft:planks".equals(out0.text("item"))) {
                    chosen = cand;
                }
            }
        }
        scenario().requireArranged("sawmill LOG meta 0 fluidless recipe must exist", chosen != null);
        return chosen;
    }

    private Reply rollingRecipe() throws Exception {
        Reply first = read("stellurgytest machine recipe-info TileRollingMachine 0");
        scenario().requireArranged("rolling recipe list readable without error: " + first, !first.has("error"));
        int total = first.integer("totalRecipes");
        Reply chosen = null;
        for (int i = 0; i < total; i++) {
            Reply cand = read("stellurgytest machine recipe-info TileRollingMachine " + i);
            scenario().requireArranged("rolling recipe " + i + " read without error", !cand.has("error"));
            String[] fluids = cand.objectArray("fluidIngredients");
            String[] ings = cand.objectArray("ingredients");
            String[] outs = cand.objectArray("outputs");
            if (chosen == null && fluids.length == 1 && ings.length == 1 && outs.length == 1) {
                Reply f0 = Reply.of(fluids[0]);
                Reply in0 = Reply.of(ings[0]);
                Reply out0 = Reply.of(outs[0]);
                int meta = in0.integer("meta");
                if ("water".equals(f0.text("fluid")) && f0.integer("amount") == 100
                        && cand.integer("power") == 20 && cand.integer("time") == 300
                        && meta >= 0 && meta < 32767
                        && in0.integer("count") >= 1 && out0.integer("count") >= 1
                        && !in0.text("item").isEmpty() && !in0.text("item").equals(out0.text("item"))) {
                    chosen = cand;
                }
            }
        }
        scenario().requireArranged("rolling 20FE/t 300t water-100 single-in/out recipe must exist", chosen != null);
        return chosen;
    }

    /** Forms, powers and fills {@code itemBatches} batches' items into a mill on this scenario's site, disabled. */
    private MillFixture arrangeFilledMill(boolean rolling, int itemBatches, String label) throws Exception {
        arrange("time set 6000");
        arrange("weather clear");
        FixtureSite site = site();
        site.requireClear(c -> arrange(c).raw(), 8, 12, label + " working volume");
        int dim = site.dim, x = site.x, y = site.y + 4, z = site.z;
        Reply fixture = arrange("stellurgytest fixture machine "
                + (rolling ? "rolling-machine-passive" : "cutting") + " " + dim + " " + x + " " + y + " " + z)
                .requireOk(label + " fixture placement");
        if (rolling) {
            scenario().requireArranged(label + " rolling cells resolved: " + fixture.integer("unresolved"),
                    fixture.integer("unresolved") == 0);
        }
        int[] cpos = fixture.requireBlockPos("controllerPos");
        MillFixture mill = new MillFixture();
        mill.dim = dim;
        mill.cx = cpos[0];
        mill.cy = cpos[1];
        mill.cz = cpos[2];
        mill.inputPos = fixture.requireBlockPos("inputPos");
        mill.outputPos = fixture.requireBlockPos("outputPos");
        mill.powerPos = fixture.requireBlockPos("powerPos");
        if (rolling) {
            scenario().requireArranged(label + " rolling has a liquid input hatch",
                    fixture.has("liquidInputPos"));
            mill.liquidPos = fixture.requireBlockPos("liquidInputPos");
        }

        Reply formed = act("stellurgytest machine try-complete " + dim + " " + coordsOf(cpos)).requireOk(label + " form");
        scenario().requireArranged(label + " structure complete: " + formed, formed.bool("isComplete"));

        mill.recipe = rolling ? rollingRecipe() : sawmillRecipe();
        Reply in0 = Reply.of(mill.recipe.objectArray("ingredients")[0]);
        Reply out0 = Reply.of(mill.recipe.objectArray("outputs")[0]);
        mill.inItem = in0.text("item");
        mill.inMeta = in0.integer("meta");
        mill.inCount = in0.integer("count");
        mill.outItem = out0.text("item");
        mill.outCount = out0.integer("count");
        mill.cycle = mill.recipe.integer("time");
        if (rolling) {
            mill.waterMb = Reply.of(mill.recipe.objectArray("fluidIngredients")[0]).integer("amount");
        }

        int neededFe = Math.max(1, mill.recipe.integer("power")) * Math.max(1, mill.cycle);
        int injectAmount = Math.max(100000, neededFe * 4);
        if (rolling && fixture.has("powerPositions")) {
            int[][] ports = fixture.blockPosArray("powerPositions");
            long storedSum = 0L;
            for (int p = 0; p < ports.length; p++) {
                Reply inj = arrange("stellurgytest energy inject " + dim + " " + coordsOf(ports[p])
                        + " " + injectAmount).requireOk(label + " power inject");
                storedSum += inj.integer("stored");
            }
            scenario().requireArranged(label + " rolling power stored covers one batch: " + storedSum,
                    storedSum >= neededFe);
        } else {
            Reply inj = arrange("stellurgytest energy inject " + dim + " " + coordsOf(mill.powerPos)
                    + " " + injectAmount).requireOk(label + " power inject");
            scenario().requireArranged(label + " power stored covers one batch: " + inj.integer("stored"),
                    inj.integer("stored") >= neededFe);
        }

        if (rolling) {
            FluidStored empty = FluidStored.of(read("stellurgytest fluid stored " + dim + " "
                    + coordsOf(mill.liquidPos)).raw());
            scenario().requireArranged(label + " rolling liquid hatch reports one tank", empty.count() == 1);
            int targetWater = empty.capacity(0) / 2;
            scenario().requireArranged(label + " half hatch water covers one batch: " + targetWater,
                    targetWater >= mill.waterMb * 2);
            Reply fill = arrange("stellurgytest fluid inject " + dim + " " + coordsOf(mill.liquidPos)
                    + " water " + targetWater).requireOk(label + " water inject");
            scenario().requireArranged(label + " half hatch water accepted: " + fill.integer("filled"),
                    fill.integer("filled") == targetWater);
            FluidStored water = FluidStored.of(read("stellurgytest fluid stored " + dim + " "
                    + coordsOf(mill.liquidPos)).raw());
            scenario().requireArranged(label + " hatch holds half capacity water before start",
                    water.amountOf("water") == targetWater);
            mill.waterFilled = targetWater;
        }

        arrange("stellurgytest hatch fill " + dim + " " + coordsOf(mill.inputPos) + " 0 "
                + mill.inItem + " " + (mill.inCount * itemBatches) + " " + mill.inMeta)
                .requireOk(label + " item fill");
        return mill;
    }

    /**
     * Opens the controller's GUI by right-clicking its block from wherever the player already stands,
     * and returns the event mark taken before the click so links can read every panel record of this open.
     */
    private long openMillGuiFromHere(MillFixture mill, String label) throws Exception {
        long mark = clientEvents().mark();
        bot().interactBlock(mill.cx, mill.cy, mill.cz);
        clientEvents().awaitMatching(mark, "machine_recipe_gui",
                reply -> anyRecordMatching(reply, "machine_recipe_gui",
                        r -> atMachine(r, mill.cx, mill.cy, mill.cz)),
                "with a machine_recipe_gui record for this controller",
                label + " GUI opened and recipe panel rendered on client", OPEN_BUDGET_TICKS);
        return mark;
    }

    /**
     * Builds a verified 3x3 stone pad at block y = cy + 2 with centre block (padBlockX, padBlockZ), stands the
     * player at (standX, cy + 3, standZ) the client holds near the pad's target-facing inner corner so the sight
     * line leaves the pad footprint while still above it, aims at the workpiece target and settles prevPos.
     */
    private void standOnViewingPadAiming(MillFixture mill, int padBlockX, int padBlockZ, double standX, double standZ,
                                         double targetX, double targetY, double targetZ, String label) throws Exception {
        int blockY = mill.cy + 2;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int bx = padBlockX + dx, bz = padBlockZ + dz;
                Reply placed = arrange("stellurgytest place " + mill.dim + " " + bx + " " + blockY + " " + bz
                        + " minecraft:stone 0 90");
                scenario().requireArranged(label + " viewing pad stone at " + bx + "," + blockY + "," + bz
                        + ": " + placed, "minecraft:stone".equals(placed.text("block")));
            }
        }
        double standY = mill.cy + 3.0;
        double ex = standX, ey = standY + 1.62, ez = standZ;
        double dx = targetX - ex, dy = targetY - ey, dz = targetZ - ez;
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)));
        standOnFloorTheClientHolds(standX, standY, standZ, yaw, pitch, label + " stand on viewing pad");
        JsonObject look = bot().input().setLook(yaw, pitch);
        scenario().requireArranged(label + " client head aimed at workpiece target: " + look,
                look.has("yaw") && Math.abs(look.get("yaw").getAsFloat() - yaw) < 0.2f
                        && look.has("pitch") && Math.abs(look.get("pitch").getAsFloat() - pitch) < 0.2f);
        advanceServerAndClient(3);
    }

    /** Puts a stone floor south of the structure, stands the player on it the client holds, and opens the mill GUI. */
    private void openMillGui(MillFixture mill, String label) throws Exception {
        int floorY = mill.cy - 1;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int bx = mill.cx + dx, bz = mill.cz + 4 + dz;
                Reply placed = arrange("stellurgytest place " + mill.dim + " " + bx + " " + floorY + " " + bz
                        + " minecraft:stone 0 90");
                scenario().requireArranged(label + " stone floor at " + bx + "," + floorY + "," + bz + ": " + placed,
                        "minecraft:stone".equals(placed.text("block")));
            }
        }

        double standX = mill.cx + 0.5;
        double standY = mill.cy;
        double standZ = mill.cz + 4.5;
        standOnFloorTheClientHolds(standX, standY, standZ, 180f, 10f, label + " stand south of controller");

        JsonObject floorBlock = bot().blockState(mill.cx, floorY, mill.cz + 4);
        scenario().requireArranged(label + " client holds the stone floor under the player: " + floorBlock,
                floorBlock != null && floorBlock.has("block")
                        && "minecraft:stone".equals(floorBlock.get("block").getAsString())
                        && floorBlock.has("chunkEmpty") && !floorBlock.get("chunkEmpty").getAsBoolean());

        openMillGuiFromHere(mill, label);
    }

    /** Asserts every in-panel string and the arrow landed on screen inside the panel's inner rectangle. */
    private static void assertPanelTextOnScreen(String label, String rec) {
        int left = (int) Events.number(rec, "minTextLeft");
        int right = (int) Events.number(rec, "maxTextRight");
        int top = (int) Events.number(rec, "minTextTop");
        int bottom = (int) Events.number(rec, "maxTextBottom");
        int panelLeft = (int) Events.number(rec, "panelLeft");
        int panelTop = (int) Events.number(rec, "panelTop");
        int panelRight = (int) Events.number(rec, "panelRight");
        int panelBottom = (int) Events.number(rec, "panelBottom");
        int arrowCount = (int) Events.number(rec, "arrowCount");
        assertEquals(label + " arrow drawn once on panel pass", 1, arrowCount);
        assertTrue(label + " panel text drawn inside panel rectangle on screen (text x "
                        + left + ".." + right + " in [" + (panelLeft + 1) + ".." + (panelRight - 1)
                        + "], y " + top + ".." + bottom + " in [" + (panelTop + 1) + ".." + (panelBottom - 1) + "])",
                left >= panelLeft + 1 && right <= panelRight - 1
                        && top >= panelTop + 1 && bottom <= panelBottom - 1);
    }

    private String keepScreenshot(String shotName, String fileName) throws Exception {
        JsonObject shot = bot().screenshot(shotName);
        scenario().requireArranged("screenshot " + shotName + " is a non-empty framebuffer capture: " + shot,
                shot != null && shot.has("exists") && shot.get("exists").getAsBoolean()
                        && shot.has("bytes") && shot.get("bytes").getAsLong() > 0L
                        && shot.has("framebuffer") && shot.get("framebuffer").getAsBoolean());
        Path kept = TestArtefacts.keepCopy("item3-recipe-gui", fileName,
                Paths.get(shot.get("path").getAsString()));
        System.out.println("ARTEFACT item3-recipe-gui " + fileName + " -> " + kept);
        return kept.toString();
    }

    private void assertScreenFitsPanel(String label, boolean withTank) throws Exception {
        JsonObject state = bot().reportState();
        int guiLeft = state.get("guiLeft").getAsInt();
        int guiTop = state.get("guiTop").getAsInt();
        int screenWidth = state.get("screenWidth").getAsInt();
        int screenHeight = state.get("screenHeight").getAsInt();
        assertTrue(label + " side panel right edge lies on the scaled screen (guiLeft=" + guiLeft
                        + ", panel screen right=" + (guiLeft + 178 + 68) + ", screenWidth=" + screenWidth + ")",
                guiLeft + 178 + 68 <= screenWidth);
        assertTrue(label + " side panel bottom edge lies on the scaled screen (panel bottom="
                        + (guiTop + 72) + ", screenHeight=" + screenHeight + ")",
                guiTop + 72 <= screenHeight);
        if (withTank) {
            assertTrue(label + " tank column below panel lies on the scaled screen (tank bottom="
                            + (guiTop + 92 + 54) + ", screenHeight=" + screenHeight + ")",
                    guiTop + 92 + 54 <= screenHeight);
        }
    }

    @Pins({"INV-CLR-28", "INV-IVC-09"})
    @RedWitness(verdict = "cutting workpiece input phase before 0.65", member = "RendererCuttingMachine#render",
            at = "List<ItemStack> workpieceList = progress < 0.65 ? multiBlockTile.getInputs() : multiBlockTile.getOutputs();",
            replacedBy = "List<ItemStack> workpieceList = progress < 0.65 ? multiBlockTile.getOutputs() : multiBlockTile.getInputs();",
            fails = "CUT-WORKPIECE input stack drawn before threshold", on = "2026-12-23")
    @RedWitness(verdict = "recipe readout reaches client panel", member = "TileMultiblockMachine#useNetworkData",
            at = "clientRecipeReadout = nbt.getCompoundTag(\"readout\");",
            replacedBy = "clientRecipeReadout = new NBTTagCompound();",
            fails = "CUT-PANEL active readout drawn on client", on = "2026-12-23")
    @RedWitness(verdict = "panel foreground lands inside panel on screen", member = "ModuleRecipeStatus#renderForeground",
            at = "font.drawString(\">\", offsetX + ARROW_LOCAL_X, offsetY + ARROW_LOCAL_Y, TEXT_COLOR);",
            replacedBy = "font.drawString(\">\", guiOffsetX + offsetX + ARROW_LOCAL_X, guiOffsetY + offsetY + ARROW_LOCAL_Y, TEXT_COLOR);",
            fails = "CUT-SCREEN-XY panel text drawn inside panel rectangle", on = "2026-12-23")
    @Test
    public void aCuttingWorkpieceAndPanelFollowRunningToIdle() throws Exception {
        boolean hudWasHidden = false;
        try {
            MillFixture cut = arrangeFilledMill(false, 2, "cutting workpiece/panel");
            JsonObject hud = bot().setHudHidden(true);
            hudWasHidden = hud != null && hud.has("previous") && hud.get("previous").getAsBoolean();

            standOnViewingPadAiming(cut, cut.cx + 4, cut.cz + 4, cut.cx + 3.35, cut.cz + 3.35,
                    cut.cx + 1.0, cut.cy + 1.0, cut.cz + 1.05, "cutting");

            long batchMark = clientEvents().mark();
            arrange("stellurgytest machine set-enabled " + cut.dim + " " + cut.cx + " " + cut.cy + " "
                    + cut.cz + " true").requireOk("cutting switch on");

            String inputWork = clientEvents().awaitMatching(batchMark, "machine_workpiece_drawn",
                    reply -> anyRecordMatching(reply, "machine_workpiece_drawn", r ->
                            atMachine(r, cut.cx, cut.cy, cut.cz)
                                    && cut.inItem.equals(Events.text(r, "item"))
                                    && Events.number(r, "progress") < 0.65D),
                    "with item=" + cut.inItem + " and progress < 0.65",
                    "CUT-WORKPIECE input stack drawn before threshold", LINK_BUDGET_TICKS);
            Events.assertInstrumentRan(inputWork, "cutting_workpiece_hook",
                    "cutting TESR render hook ran while drawing workpiece");

            keepScreenshot("item3_cutting_world_workpiece", "cutting-world-workpiece.png");

            long guiOpenMark = openMillGuiFromHere(cut, "cutting");
            assertScreenFitsPanel("cutting", false);

            String activeGui = clientEvents().awaitMatching(guiOpenMark, "machine_recipe_gui",
                    reply -> anyRecordMatching(reply, "machine_recipe_gui", r ->
                            atMachine(r, cut.cx, cut.cy, cut.cz)
                                    && "true".equals(Events.text(r, "active"))
                                    && Events.number(r, "detailLineCount") >= 4),
                    "with active=true and at least four detail text lines",
                    "CUT-PANEL active readout drawn on client while cutting runs", LINK_BUDGET_TICKS);
            Events.assertInstrumentRan(activeGui, "recipe_status_render",
                    "cutting recipe panel renderForeground executed on client");
            String activeRec = lastMatchingRecord(activeGui, "machine_recipe_gui", r ->
                    atMachine(r, cut.cx, cut.cy, cut.cz)
                            && "true".equals(Events.text(r, "active"))
                            && Events.number(r, "detailLineCount") >= 4);
            assertTrue("premise active panel record found in link reply", activeRec != null);
            assertEquals("CUT-PANEL display slot input item matches recipe", cut.inItem,
                    Events.text(activeRec, "inputItem"));
            assertEquals("CUT-PANEL display slot output item matches recipe", cut.outItem,
                    Events.text(activeRec, "outputItem"));
            assertEquals("CUT-PANEL display slot output count matches recipe", cut.outCount,
                    (int) Events.number(activeRec, "outputCount"));
            assertEquals("CUT-MB cutting panel draws no tank mB label", "", Events.text(activeRec, "mBText"));
            assertPanelTextOnScreen("CUT-SCREEN-XY", activeRec);

            keepScreenshot("item3_cutting_running", "cutting-running.png");

            long afterRunningGui = clientEvents().mark();
            clientEvents().awaitMatching(afterRunningGui, "machine_workpiece_drawn",
                    reply -> anyRecordMatching(reply, "machine_workpiece_drawn", r ->
                            atMachine(r, cut.cx, cut.cy, cut.cz)
                                    && cut.outItem.equals(Events.text(r, "item"))
                                    && Events.number(r, "progress") >= 0.65D),
                    "with output item=" + cut.outItem + " and progress >= 0.65",
                    "CUT-WORKPIECE output stack drawn after threshold", LINK_BUDGET_TICKS);

            for (int slot = 0; slot < 4; slot++) {
                arrange("stellurgytest hatch fill " + cut.dim + " " + coordsOf(cut.inputPos) + " "
                        + slot + " minecraft:air 0 0").requireOk("cutting input slot " + slot + " clear");
            }

            long drainMark = clientEvents().mark();
            String idleGui = clientEvents().awaitMatching(drainMark, "machine_recipe_gui",
                    reply -> anyRecordMatching(reply, "machine_recipe_gui", r ->
                            atMachine(r, cut.cx, cut.cy, cut.cz)
                                    && "false".equals(Events.text(r, "active"))
                                    && Events.number(r, "detailLineCount") >= 1
                                    && Events.number(r, "detailLineCount") < 4),
                    "with active=false and one idle status text (1..3 wrapped lines)",
                    "CUT-IDLE panel shows idle text once batch finishes", LINK_BUDGET_TICKS);
            String idleRec = lastMatchingRecord(idleGui, "machine_recipe_gui", r ->
                    atMachine(r, cut.cx, cut.cy, cut.cz)
                            && "false".equals(Events.text(r, "active"))
                            && Events.number(r, "detailLineCount") >= 1
                            && Events.number(r, "detailLineCount") < 4);
            assertTrue("premise idle panel record found", idleRec != null);
            assertPanelTextOnScreen("CUT-IDLE-XY", idleRec);

            clientEvents().awaitMatching(drainMark, "machine_workpiece_drawn",
                    reply -> anyRecordMatching(reply, "machine_workpiece_drawn", r ->
                            atMachine(r, cut.cx, cut.cy, cut.cz) && "".equals(Events.text(r, "item"))),
                    "with empty item (no workpiece submitted) while idle",
                    "CUT-IDLE no workpiece drawn once machine idle", LINK_BUDGET_TICKS);

            Reply idleInfo = read("stellurgytest machine info " + cut.dim + " " + cut.cx + " " + cut.cy + " " + cut.cz);
            scenario().requireArranged("cutting machine info readable at idle: " + idleInfo, !idleInfo.has("error"));
            assertEquals("CUT-IDLE machine info isRunning false after input supply drained", false,
                    idleInfo.bool("isRunning"));

            keepScreenshot("item3_cutting_idle", "cutting-idle.png");
        } finally {
            bot().setHudHidden(hudWasHidden);
            bot().closeScreen();
        }
    }

    @Pins("INV-IVC-09")
    @RedWitness(verdict = "display slots refuse removal", member = "ModuleRecipeStatus.DisplaySlot#canTakeStack",
            at = "return false;", replacedBy = "return Boolean.TRUE;",
            fails = "SEAL-SLOTS display slots keep their stacks", on = "2026-12-23")
    @Wait(shape = Wait.Shape.STIMULUS, at = "advanceServerAndClient(10);",
            why = "stimulus is the burst of slot-click packets sent by the player's clicks above; 10 ticks covers the CPacketClickWindow round trip and server slot sync back to the client before one atomic server slot read")
    @Wait(shape = Wait.Shape.STIMULUS, at = "advanceServerAndClient(15);",
            why = "hover exposure window over non-item UI regions across client ticks and rendered frames; a link closes on presence and cannot close on tooltip absence, so the window advances clocks once and then reads tooltip records and captures a rendered frame")
    @Test
    public void aMachinePanelSealsDisplaySlotsAndOpensTooltipsOnlyOnItems() throws Exception {
        boolean hudWasHidden = false;
        try {
            MillFixture roll = arrangeFilledMill(true, 1, "seal/tooltip rolling");
            openMillGui(roll, "seal/tooltip");
            JsonObject hud = bot().setHudHidden(true);
            hudWasHidden = hud != null && hud.has("previous") && hud.get("previous").getAsBoolean();

            assertScreenFitsPanel("seal/tooltip rolling", true);
            long switchMark = clientEvents().mark();
            arrange("stellurgytest machine set-enabled " + roll.dim + " " + roll.cx + " " + roll.cy + " "
                    + roll.cz + " true").requireOk("rolling switch on");

            String activeGui = clientEvents().awaitMatching(switchMark, "machine_recipe_gui",
                    reply -> anyRecordMatching(reply, "machine_recipe_gui", r ->
                            atMachine(r, roll.cx, roll.cy, roll.cz)
                                    && "true".equals(Events.text(r, "active"))
                                    && Events.number(r, "detailLineCount") >= 4
                                    && !"".equals(Events.text(r, "inputItem"))
                                    && !"".equals(Events.text(r, "outputItem"))),
                    "with active=true, filled display slots and at least four detail lines",
                    "PANEL-SEAL active readout with filled display slots", LINK_BUDGET_TICKS);
            String activeRec = lastMatchingRecord(activeGui, "machine_recipe_gui", r ->
                    atMachine(r, roll.cx, roll.cy, roll.cz)
                            && "true".equals(Events.text(r, "active"))
                            && Events.number(r, "detailLineCount") >= 4
                            && !"".equals(Events.text(r, "inputItem")));
            assertTrue("premise active GUI record with detail text found", activeRec != null);
            assertPanelTextOnScreen("SEAL-SCREEN-XY", activeRec);

            JsonObject slotsJson = bot().reportSlots();
            JsonArray slotArray = slotsJson.getAsJsonArray("slots");
            JsonObject slotAJson = null, slotBJson = null;
            for (int i = 0; i < slotArray.size(); i++) {
                JsonObject candidate = slotArray.get(i).getAsJsonObject();
                int x = candidate.get("x").getAsInt(), y = candidate.get("y").getAsInt();
                if (x == 182 && y == 4 && slotAJson == null) {
                    slotAJson = candidate;
                }
                if (x == 218 && y == 4 && slotBJson == null) {
                    slotBJson = candidate;
                }
            }
            scenario().requireArranged("display slots found at container-local (182,4) and (218,4): " + slotsJson,
                    slotAJson != null && slotBJson != null);
            int slotA = slotAJson.get("slot").getAsInt(), slotB = slotBJson.get("slot").getAsInt();
            scenario().requireArranged("the two display slots are distinct container slots", slotA != slotB);
            scenario().requireArranged("both display slots hold stacks on client and are not player slots: "
                    + slotAJson + " / " + slotBJson,
                    slotAJson.get("hasStack").getAsBoolean() && slotBJson.get("hasStack").getAsBoolean()
                            && !slotAJson.get("playerSlot").getAsBoolean()
                            && !slotBJson.get("playerSlot").getAsBoolean());

            Reply before = read("stellurgytest client slots").requireOk("client slots before seal test");
            Reply serverA = slotByNumber(before, slotA), serverB = slotByNumber(before, slotB);
            scenario().requireArranged("server display slots match the panel's recipe input/output",
                    serverA != null && serverB != null
                            && roll.inItem.equals(serverA.text("stackItem"))
                            && roll.outItem.equals(serverB.text("stackItem")));
            assertEquals("SEAL-CURSOR cursor hand empty at start of seal test", 0,
                    before.integer("cursorCount"));

            // Removal / shift-click / swap / quick-craft storm on both display slots while hand is empty.
            String slotABefore = slotFingerprint(before, slotA);
            String slotBBefore = slotFingerprint(before, slotB);
            bot().input().clickSlotAt(slotA, 0);
            bot().input().clickSlotAt(slotA, 1);
            bot().input().clickSlotAt(slotB, 0);
            bot().input().clickSlotAt(slotB, 1);
            bot().input().setKey(org.lwjgl.input.Keyboard.KEY_LSHIFT, true);
            try {
                bot().input().clickSlotAt(slotA, 0);
                bot().input().clickSlotAt(slotB, 0);
            } finally {
                bot().input().setKey(org.lwjgl.input.Keyboard.KEY_LSHIFT, false);
            }
            bot().clickSlot(slotA, 0, "QUICK_MOVE");
            bot().clickSlot(slotB, 0, "QUICK_MOVE");
            bot().clickSlot(slotA, 1, "QUICK_MOVE");
            for (int button = 0; button < 4; button++) {
                bot().clickSlot(slotA, button, "SWAP");
                bot().clickSlot(slotB, button, "SWAP");
            }
            bot().clickSlot(slotA, 0, "QUICK_CRAFT");
            bot().clickSlot(slotB, 0, "QUICK_CRAFT");
            bot().clickSlot(slotA, 0, "PICKUP");
            bot().clickSlot(slotB, 1, "PICKUP");

            long stormWaitMark = clientEvents().mark();
            advanceServerAndClient(10);

            Reply after = read("stellurgytest client slots").requireOk("client slots after seal clicks");
            assertEquals("SEAL-SLOTS display slots keep their stacks (slot " + slotA + ")",
                    slotABefore, slotFingerprint(after, slotA));
            assertEquals("SEAL-SLOTS display slots keep their stacks (slot " + slotB + ")",
                    slotBBefore, slotFingerprint(after, slotB));
            assertEquals("SEAL-CURSOR cursor hand stays empty after slot clicks", 0,
                    after.integer("cursorCount"));

            // Start the tooltip half on its own fresh batch: settle the batch the storm overlapped to
            // its natural idle (stormWaitMark predates that batch's completion because SEAL-SLOTS just
            // proved its server slots still held the recipe stacks), then refill power and one batch of
            // input from idle so onInventoryUpdated starts a new batch synchronously after restartMark.
            clientEvents().awaitMatching(stormWaitMark, "machine_recipe_gui",
                    reply -> anyRecordMatching(reply, "machine_recipe_gui", r ->
                            atMachine(r, roll.cx, roll.cy, roll.cz)
                                    && "false".equals(Events.text(r, "active"))),
                    "with active=false after the first batch finishes",
                    "POST-SEAL-RESTART first batch settled to idle", LINK_BUDGET_TICKS);

            long restartMark = clientEvents().mark();
            Reply inj = arrange("stellurgytest energy inject " + roll.dim + " " + coordsOf(roll.powerPos)
                    + " 100000").requireOk("tooltip restart power inject");
            int neededFe = Math.max(1, roll.recipe.integer("power")) * Math.max(1, roll.cycle);
            scenario().requireArranged("tooltip restart power stored covers one batch: " + inj.integer("stored"),
                    inj.integer("stored") >= neededFe);
            arrange("stellurgytest hatch fill " + roll.dim + " " + coordsOf(roll.inputPos) + " 0 "
                    + roll.inItem + " " + roll.inCount + " " + roll.inMeta)
                    .requireOk("tooltip restart item fill");

            String restartGui = clientEvents().awaitMatching(restartMark, "machine_recipe_gui",
                    reply -> anyRecordMatching(reply, "machine_recipe_gui", r ->
                            atMachine(r, roll.cx, roll.cy, roll.cz)
                                    && "true".equals(Events.text(r, "active"))
                                    && Events.number(r, "detailLineCount") >= 4
                                    && roll.inItem.equals(Events.text(r, "inputItem"))),
                    "with active=true and recipe detail lines on the restarted batch",
                    "POST-SEAL-RESTART fresh active panel with recipe text", LINK_BUDGET_TICKS);
            String restartActiveRec = lastMatchingRecord(restartGui, "machine_recipe_gui", r ->
                    atMachine(r, roll.cx, roll.cy, roll.cz)
                            && "true".equals(Events.text(r, "active"))
                            && Events.number(r, "detailLineCount") >= 4);
            assertTrue("premise restarted active panel record found", restartActiveRec != null);
            assertPanelTextOnScreen("POST-SEAL-SCREEN-XY", restartActiveRec);

            JsonObject hoverState = bot().reportState();
            int gl = hoverState.get("guiLeft").getAsInt(), gt = hoverState.get("guiTop").getAsInt();

            // Positive control: rest cursor off slots first (verified by a rendered frame at that point),
            // then hover slot A's item with the empty hand. Each mark is taken BEFORE the input that
            // moves the cursor, because click() waits until the client tick has already rendered it.
            long offSlotMark = clientEvents().mark();
            bot().input().click(gl + 185, gt + 69, 0);
            clientEvents().awaitMatching(offSlotMark, "machine_recipe_gui",
                    reply -> anyRecordMatching(reply, "machine_recipe_gui", r ->
                            atMachine(r, roll.cx, roll.cy, roll.cz)
                                    && Events.number(r, "mouseX") == 185 && Events.number(r, "mouseY") == 69),
                    "with cursor rendered at non-item point (185,69)",
                    "POSITIVE-HOVER setup cursor rendered off item slots", LINK_BUDGET_TICKS);
            long itemHoverMark = clientEvents().mark();
            int slotScreenX = gl + slotAJson.get("x").getAsInt() + 8;
            int slotScreenY = gt + slotAJson.get("y").getAsInt() + 8;
            bot().input().click(slotScreenX, slotScreenY, 0);
            String itemTip = clientEvents().awaitMatching(itemHoverMark, "item_tooltip_drawn",
                    reply -> anyRecordMatching(reply, "item_tooltip_drawn",
                            r -> roll.inItem.equals(Events.text(r, "item"))),
                    "for display slot item " + roll.inItem,
                    "ITEM-TIP item under cursor with empty hand draws vanilla item tooltip", 80);
            assertTrue("ITEM-TIP at least one item tooltip drawn on positive control",
                    countType(itemTip, "item_tooltip_drawn") >= 1);
            String allItemHover = clientEvents().since(itemHoverMark);
            assertTrue("ITEM-TIP hover-text box drawn on positive item hover control",
                    countType(allItemHover, "hover_text_drawn") >= 1);
            keepScreenshot("item3_rolling_item_tooltip", "rolling-item-tooltip.png");

            Reply afterItemHover = read("stellurgytest client slots").requireOk("client slots after hover");
            assertEquals("SEAL-CURSOR positive item hover left cursor hand empty", 0,
                    afterItemHover.integer("cursorCount"));

            // Premise read on server: the restarted batch is still active for the negative window.
            Reply negPremise = read("stellurgytest machine recipe-readout " + roll.dim + " " + roll.cx + " "
                    + roll.cy + " " + roll.cz);
            scenario().requireArranged("negative hover premise batch still active on server: " + negPremise,
                    !negPremise.has("error") && negPremise.bool("active"));

            int[][] localPoints = {
                    {195, 118}, // rolling liquid tank column interior (x 188..202, y 92..146)
                    {21, 35},   // power bar interior (x 18..26, y 20..60)
                    {192, 85},  // tank mB amount label above tank (drawn at GUI-local 188, 82)
                    {192, 37},  // panel detail text line 2 (line 1 at y 26..33, line 2 at y 34..41 from x 182)
                    {206, 11},  // arrow (drawn at 204, 8) between slot hit boxes [181,199) and [217,235)
                    {185, 69}   // panel bottom-left background, below 5th text line and inside bottom border
            };
            long negSetupMark = clientEvents().mark();
            bot().input().click(gl + localPoints[0][0], gt + localPoints[0][1], 0);
            clientEvents().awaitMatching(negSetupMark, "machine_recipe_gui",
                    reply -> anyRecordMatching(reply, "machine_recipe_gui", r ->
                            atMachine(r, roll.cx, roll.cy, roll.cz)
                                    && Events.number(r, "mouseX") == localPoints[0][0]
                                    && Events.number(r, "mouseY") == localPoints[0][1]),
                    "with cursor rendered at non-item point (195,118)",
                    "NEGATIVE-HOVER setup cursor off slot A item rendered before mark", LINK_BUDGET_TICKS);
            long negMark = clientEvents().mark();
            for (int p = 1; p < localPoints.length; p++) {
                bot().input().click(gl + localPoints[p][0], gt + localPoints[p][1], 0);
            }

            advanceServerAndClient(15);

            keepScreenshot("item3_rolling_no_tooltip", "rolling-nonitem-no-tooltip.png");

            String negReply = clientEvents().since(negMark);
            Events.assertInstrumentRan(negReply, "module_render_tooltip_hook",
                    "ModuleBase.renderToolTip hook woven and running on the open modular screen");
            Events.assertInstrumentRan(negReply, "recipe_status_render",
                    "ModuleRecipeStatus.renderForeground hook woven and running on the open screen");
            assertTrue("TOOLTIP-WINDOW panel foreground emitted records during negative hover window",
                    anyRecordMatching(negReply, "machine_recipe_gui",
                            r -> atMachine(r, roll.cx, roll.cy, roll.cz)));
            int moduleTips = countType(negReply, "module_tooltip_drawn");
            int hoverTexts = countType(negReply, "hover_text_drawn");
            int itemTips = countType(negReply, "item_tooltip_drawn");
            assertEquals("TOOLTIP-NONE non-item hover draws zero tooltip boxes (module/hover/item = "
                    + moduleTips + "/" + hoverTexts + "/" + itemTips + ")",
                    0, moduleTips + hoverTexts + itemTips);
        } finally {
            bot().setHudHidden(hudWasHidden);
            bot().closeScreen();
        }
    }

    @Pins({"INV-CLR-28", "INV-IVC-09"})
    @RedWitness(verdict = "rolling nip draws inputs before 0.65", member = "RendererRollingMachine#render",
            at = "if (progress < 0.65F) {", replacedBy = "if (Boolean.FALSE) {",
            fails = "ROLL-WORKPIECE input stack at nip before threshold", on = "2026-12-23")
    @RedWitness(verdict = "rolling mB label drawn above tank", member = "ModuleRecipeStatus#renderForeground",
            at = "if (showFluidTank) {", replacedBy = "if (Boolean.FALSE) {",
            fails = "ROLL-MB mB label drawn above rolling tank", on = "2026-12-23")
    @Test
    public void aRollingWorkpieceAndMbsFollowNipWindowToIdle() throws Exception {
        boolean hudWasHidden = false;
        try {
            MillFixture roll = arrangeFilledMill(true, 1, "rolling workpiece/mB");
            JsonObject hud = bot().setHudHidden(true);
            hudWasHidden = hud != null && hud.has("previous") && hud.get("previous").getAsBoolean();

            standOnViewingPadAiming(roll, roll.cx + 3, roll.cz + 5, roll.cx + 2.35, roll.cz + 4.35,
                    roll.cx - 1.2, roll.cy + 0.95, roll.cz + 2.0, "rolling");

            long batchMark = clientEvents().mark();
            arrange("stellurgytest machine set-enabled " + roll.dim + " " + roll.cx + " " + roll.cy + " "
                    + roll.cz + " true").requireOk("rolling switch on");

            String inputWork = clientEvents().awaitMatching(batchMark, "machine_workpiece_drawn",
                    reply -> anyRecordMatching(reply, "machine_workpiece_drawn", r ->
                            atMachine(r, roll.cx, roll.cy, roll.cz)
                                    && roll.inItem.equals(Events.text(r, "item"))
                                    && Events.number(r, "progress") < 0.65D),
                    "with input item=" + roll.inItem + " and progress < 0.65",
                    "ROLL-WORKPIECE input stack at nip before threshold", LINK_BUDGET_TICKS);
            Events.assertInstrumentRan(inputWork, "rolling_workpiece_hook",
                    "rolling TESR render hook ran while drawing workpiece");

            keepScreenshot("item3_rolling_world_workpiece", "rolling-world-workpiece.png");

            long guiOpenMark = openMillGuiFromHere(roll, "rolling");
            assertScreenFitsPanel("rolling", true);

            String activeGui = clientEvents().awaitMatching(guiOpenMark, "machine_recipe_gui",
                    reply -> anyRecordMatching(reply, "machine_recipe_gui", r ->
                            atMachine(r, roll.cx, roll.cy, roll.cz)
                                    && "true".equals(Events.text(r, "active"))
                                    && Events.number(r, "detailLineCount") >= 4),
                    "with active=true and at least four detail text lines",
                    "ROLL-PANEL active readout drawn on client while rolling runs", LINK_BUDGET_TICKS);
            Events.assertInstrumentRan(activeGui, "recipe_status_render",
                    "rolling recipe panel renderForeground executed on client");
            String activeRec = lastMatchingRecord(activeGui, "machine_recipe_gui", r ->
                    atMachine(r, roll.cx, roll.cy, roll.cz)
                            && "true".equals(Events.text(r, "active"))
                            && Events.number(r, "detailLineCount") >= 4);
            assertTrue("premise rolling active panel record found", activeRec != null);
            assertEquals("ROLL-PANEL display slot input item matches recipe", roll.inItem,
                    Events.text(activeRec, "inputItem"));
            assertEquals("ROLL-PANEL display slot output item matches recipe", roll.outItem,
                    Events.text(activeRec, "outputItem"));
            assertEquals("ROLL-MB mB label drawn above rolling tank",
                    Integer.toString(roll.waterFilled - roll.waterMb), Events.text(activeRec, "mBText"));
            int panelLeft = (int) Events.number(activeRec, "panelLeft");
            int panelRight = (int) Events.number(activeRec, "panelRight");
            int panelBottom = (int) Events.number(activeRec, "panelBottom");
            int mBTop = (int) Events.number(activeRec, "mBTextTop");
            int mBLeft = (int) Events.number(activeRec, "mBTextX");
            int mBRight = (int) Events.number(activeRec, "mBTextRight");
            int fontHeight = (int) Events.number(activeRec, "fontHeight");
            int tankTopScreenY = (int) Events.number(activeRec, "guiTop") + 92;
            assertTrue("ROLL-MB-XY mB label lies between panel bottom and tank top on screen (top="
                            + mBTop + ", bottom=" + (mBTop + fontHeight) + ", band=["
                            + panelBottom + ".." + tankTopScreenY + "])",
                    mBTop >= panelBottom && mBTop + fontHeight <= tankTopScreenY
                            && mBLeft >= panelLeft && mBRight <= panelRight);
            assertPanelTextOnScreen("ROLL-SCREEN-XY", activeRec);

            keepScreenshot("item3_rolling_running", "rolling-running.png");

            long afterRunningGui = clientEvents().mark();
            clientEvents().awaitMatching(afterRunningGui, "machine_workpiece_drawn",
                    reply -> anyRecordMatching(reply, "machine_workpiece_drawn", r ->
                            atMachine(r, roll.cx, roll.cy, roll.cz)
                                    && roll.outItem.equals(Events.text(r, "item"))
                                    && Events.number(r, "progress") >= 0.65D),
                    "with output item=" + roll.outItem + " and progress >= 0.65",
                    "ROLL-WORKPIECE output stack in nip after threshold", LINK_BUDGET_TICKS);

            long afterOutputWork = clientEvents().mark();
            clientEvents().awaitMatching(afterOutputWork, "machine_workpiece_drawn",
                    reply -> anyRecordMatching(reply, "machine_workpiece_drawn", r ->
                            atMachine(r, roll.cx, roll.cy, roll.cz) && "".equals(Events.text(r, "item"))),
                    "with empty item once rolling batch completes",
                    "ROLL-IDLE no workpiece in nip once machine idle", LINK_BUDGET_TICKS);
            String idleGui = clientEvents().awaitMatching(afterOutputWork, "machine_recipe_gui",
                    reply -> anyRecordMatching(reply, "machine_recipe_gui", r ->
                            atMachine(r, roll.cx, roll.cy, roll.cz)
                                    && "false".equals(Events.text(r, "active"))
                                    && Events.number(r, "detailLineCount") >= 1
                                    && Events.number(r, "detailLineCount") < 4),
                    "with active=false and idle status text drawn",
                    "ROLL-IDLE panel returns to idle text", LINK_BUDGET_TICKS);
            String idleRec = lastMatchingRecord(idleGui, "machine_recipe_gui", r ->
                    atMachine(r, roll.cx, roll.cy, roll.cz)
                            && "false".equals(Events.text(r, "active"))
                            && Events.number(r, "detailLineCount") >= 1
                            && Events.number(r, "detailLineCount") < 4);
            assertTrue("premise rolling idle panel record found", idleRec != null);
            assertPanelTextOnScreen("ROLL-IDLE-XY", idleRec);
            Reply idleRollInfo = read("stellurgytest machine info " + roll.dim + " " + roll.cx + " " + roll.cy
                    + " " + roll.cz);
            scenario().requireArranged("rolling machine info readable at idle: " + idleRollInfo,
                    !idleRollInfo.has("error"));
            assertEquals("ROLL-IDLE machine info isRunning false after batch", false,
                    idleRollInfo.bool("isRunning"));

            keepScreenshot("item3_rolling_idle", "rolling-idle.png");
        } finally {
            bot().setHudHidden(hudWasHidden);
            bot().closeScreen();
        }
    }
}
