package dev.stannismod.stellurgy.test.client;

import com.github.stannismod.forge.testing.TestArtefacts;
import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.test.ArrangementFailure;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.Plot;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;

import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * NEW-GROUP: the V1 precision assembler and V2 black hole generator replacement model assets as two live
 * tile special renderers load and draw them in a real client - their own {@code WavefrontObject} group
 * lists, per-group face counts, UV draw formats and vertex AABBs read off the loaded model at the return
 * seam of each renderer, the exact model submissions each TESR issues on formed ready, armed-unready and
 * running calls, and lit framebuffer captures from fixed review cameras in idle and live working states.
 *
 * <p>Existing groups cover other bands or other mechanics: V0 groups own the cutting and rolling models,
 * the lathe groups own the lathe model and spin pose, and neither precision assembler nor black hole
 * generator has a model-asset group. Grouping the two focal model contracts together keeps one shared
 * client boot for one coherent review scope rather than one boot per asset.</p>
 *
 * <p><b>Blind spots.</b> Formation, readiness and recipe start are arranged through server probe verbs
 * ({@code fixture}, {@code try-complete}, {@code hatch fill}, {@code set-enabled}, station and star verbs)
 * and not walked by a player through the client input pipeline - this class pins model loading, draw
 * decisions and drawn pixels for already-arranged states, never hammer or GUI formation by input. Pixel
 * appearance itself is not an assertion here: the test captures named PNGs from one unmoved camera per
 * comparison pair and leaves colour/composition judgement to the design critique, while asserting only
 * the live renderer/census facts (group census, submission counts, canRender/running/producing flags on
 * the rendered frame and monotonic recipe progress). {@code MachineRenderArming} runs only in dimension 0
 * (its {@code take} predicate checks dimension 0), so the station-space black hole generator's producing
 * state is witnessed by the TESR's own live {@code isProducingPower()} census and fixed-camera capture
 * rather than an armed submission count. Submissions inside {@code RenderHelper.renderItem} are not counted
 * by the {@code parts} counter.</p>
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class V1V2FocalModelCaptureGroupTest extends AbstractSharedClientTest {

    /** Link deadline budget in game ticks for one client render or one-round-trip write to publish. */
    private static final int LINK_TICKS = 400;

    /** Vanilla's standing eye height above the player's feet, in blocks. */
    private static final double EYE_HEIGHT = 1.62D;

    /** Sol's orbital dimension id: Constants.STAR_ID_OFFSET (10000) plus star id 0. */
    private static final int SOL_STAR_DIM = 10000;

    private static final String ARMING_CLASS =
            "dev.stannismod.stellurgy.test.trace.MachineRenderArming";
    private static final String RESIZE_CLASS =
            "dev.stannismod.stellurgy.test.client.CaptureResolution";
    private static final String CENSUS_TYPE = "m5_focal_model_census";

    @Override
    protected String subsystem() {
        return "v1v2-focal-models";
    }

    @Override
    protected boolean clientNeedsFramebuffer() {
        return true;
    }

    @Pins("INV-CLR-37")
    @RedWitness(member = "RendererPrecisionAssembler#render",
            at = "if (!multiBlockTile.canRender())",
            replacedBy = "if (Boolean.FALSE)",
            fails = "M5PA unready draws parts",
            verdict = "a formed but unready precision assembler submits no model groups",
            on = "2026-12-23")
    @RedWitness(member = "RendererPrecisionAssembler#render",
            at = "if (multiBlockTile.isRunning())",
            replacedBy = "if (Boolean.FALSE)",
            fails = "M5PA running draws parts",
            verdict = "a running precision assembler draws its five parts rather than the whole model",
            on = "2026-12-23")
    @Test
    public void precisionAssemblerModelMatchesContract() throws Exception {
        FixtureSite site = plot().siteAt(30, 30);
        final int cx = site.x;
        final int cy = site.y + 1;
        final int cz = site.z;

        fillInOwnPlot(cx - 14, cy - 1, cz - 24, cx + 10, cy - 1, cz + 10, "minecraft:stone");
        fillInOwnPlot(cx - 12, cy, cz - 24, cx + 8, cy + 12, cz + 8, "minecraft:air");
        fillInOwnPlot(cx - 2, cy + 1, cz - 18, cx, cy + 1, cz - 16, "minecraft:stone");
        fillInOwnPlot(cx - 2, cy, cz - 8, cx, cy, cz - 6, "minecraft:stone");

        Reply built = arrange("stellurgytest fixture machine precision-assembler 0 " + cx + " " + cy + " " + cz)
                .requireOk();
        assertEquals("precision assembler fixture must resolve every non-wildcard cell",
                0, built.integer("unresolved"));
        int[] cp = built.blockPos("controllerPos");
        assertEquals("fixture controller X", cx, cp[0]);
        assertEquals("fixture controller Y", cy, cp[1]);
        assertEquals("fixture controller Z", cz, cp[2]);
        int[] outputPos = built.blockPos("outputPos");
        int[][] inputHatches = built.blockPosArrayOrEmpty("inputPositions");
        assertTrue("precision assembler kit must place its input hatches", inputHatches.length >= 1);

        Reply done = act("stellurgytest machine try-complete 0 " + cx + " " + cy + " " + cz).requireOk();
        assertTrue("precision assembler structure must complete after try-complete", done.bool("isComplete"));

        int[] hatchSizes = new int[inputHatches.length];
        int totalInSlots = 0;
        for (int h = 0; h < inputHatches.length; h++) {
            Reply hr = read("stellurgytest hatch read 0 " + inputHatches[h][0] + " "
                    + inputHatches[h][1] + " " + inputHatches[h][2]);
            int size = hr.integer("size");
            assertTrue("input hatch must have positive slot count", size > 0);
            hatchSizes[h] = size;
            totalInSlots += size;
        }
        int outSize = read("stellurgytest hatch read 0 " + outputPos[0] + " "
                + outputPos[1] + " " + outputPos[2]).integer("size");
        assertTrue("output hatch must have positive slot count", outSize > 0);

        int prevDist = bot().setRenderDistance(8).get("previous").getAsInt();
        int prevSize = resizeClient(1280, 720);
        boolean prevHud = bot().setHudHidden(false).get("previous").getAsBoolean();
        try {
            arrange("weather clear");
            arrange("time set 6000");

            double camX = cx - 0.5D;
            double camY = cy + 2;
            double camZ = cz - 16.5D;
            float[] ang = aimAngles(camX, camY, camZ, cx - 0.8D, cy + 1.5D, cz + 1.1D);
            standOnFloorTheClientHolds(camX, camY, camZ, ang[0], ang[1],
                    "standing on the precision assembler review camera floor");
            assertEquals("review camera FOV must be unzoomed 70 degrees", 700, fovTenths());

            long idleMark = clientEvents().mark();
            String idleCensus = clientEvents().awaitRecordWithFields(idleMark, CENSUS_TYPE,
                    "the live precision assembler TESR drawing its ready idle model on the client",
                    LINK_TICKS, "model", "pa", "x", String.valueOf(cx), "y", String.valueOf(cy),
                    "z", String.valueOf(cz), "canRender", "true", "running", "false");
            assertEquals("client tile must report completeStructure when drawing",
                    "true", Events.text(idleCensus, "complete"));
            assertGroupContract(idleCensus, new String[]{"Hull", "Tray", "ProcessA", "ProcessB", "ProcessC"});

            String idleReady = armSnapshot(cx, cy, cz, 1, "formed ready idle assembler cached Hull plus one group submission draw");
            assertEquals("ready idle branch submits the four moving groups in one renderOnly call alongside cached Hull",
                    1, (int) Events.number(idleReady, "parts"));
            assertEquals("ready idle snapshot reports ready=true", "true", Events.text(idleReady, "ready"));

            String unready = armSnapshot(cx, cy, cz, 0, "formed assembler with canRender armed false");
            assertEquals("M5PA unready draws parts: canRender false must skip every model submission",
                    0, (int) Events.number(unready, "parts"));
            assertEquals("unready snapshot reports ready=false", "false", Events.text(unready, "ready"));

            String restored = armSnapshot(cx, cy, cz, 1, "formed assembler readiness restored after unready");
            assertEquals("restored snapshot reports ready=true", "true", Events.text(restored, "ready"));
            assertEquals("restored idle branch draws cached Hull and one moving-group submission again",
                    1, (int) Events.number(restored, "parts"));

            JsonObject cam1Before = bot().reportState();
            shotHidden("m5_pa_idle", "pa_idle.png");

            Reply first = read("stellurgytest machine recipe-info TilePrecisionAssembler 0");
            assertTrue("precision assembler recipe registry must be non-empty",
                    !first.has("error") && first.has("totalRecipes"));
            int recipeCount = Math.min(first.integer("totalRecipes"), 64);
            int bestIndex = -1;
            int bestScore = -1;
            Reply bestRecipe = null;
            for (int i = 0; i < recipeCount; i++) {
                Reply r = read("stellurgytest machine recipe-info TilePrecisionAssembler " + i);
                if (!r.has("error")) {
                    int fluidIn = r.arrayLength("fluidIngredients");
                    int fluidOut = r.arrayLength("fluidOutputs");
                    int outCount = r.arrayLength("outputs");
                    Reply[] ings = r.elements("ingredients");
                    boolean fits = fluidIn == 0 && fluidOut == 0 && outCount > 0
                            && outCount <= Math.max(1, outSize / 2)
                            && ings.length > 0 && ings.length <= totalInSlots;
                    for (int k = 0; k < ings.length; k++) {
                        if (ings[k].integer("count") < 1 || ings[k].text("item") == null) {
                            fits = false;
                        }
                    }
                    int time = r.integer("time");
                    int score = (time >= 1800 ? 100000 : 0) + Math.min(time, 6000);
                    if (fits && score > bestScore) {
                        bestScore = score;
                        bestIndex = i;
                        bestRecipe = r;
                    }
                }
            }
            assertTrue("a fluid-free PA recipe fitting the placed hatches must exist", bestIndex >= 0);
            Reply[] chosen = bestRecipe.elements("ingredients");

            arrange("stellurgytest machine set-enabled 0 " + cx + " " + cy + " " + cz + " false").requireOk();
            fillChosenIngredients(0, inputHatches, hatchSizes, chosen);

            long cycleMark = clientEvents().mark();
            Reply enabled = arrange("stellurgytest machine set-enabled 0 " + cx + " " + cy + " " + cz + " true")
                    .requireOk();
            assertTrue("machine set-enabled true must stick", enabled.bool("enabled"));
            Reply info = read("stellurgytest machine info 0 " + cx + " " + cy + " " + cz);
            assertTrue("real recipe must be running on the server after ingredient fill and enable: recipe "
                    + bestIndex + " info=" + info.integerOr("progress", -1), info.bool("isRunning"));
            int totalProgress = info.integer("totalProgress");
            assertTrue("running recipe total progress must be positive", totalProgress > 0);

            clientEvents().awaitRecordWithFields(cycleMark, CENSUS_TYPE,
                    "live client precision assembler TESR observing isRunning true",
                    LINK_TICKS, "model", "pa", "x", String.valueOf(cx), "y", String.valueOf(cy),
                    "z", String.valueOf(cz), "running", "true", "canRender", "true");

            String runningSnap = armSnapshot(cx, cy, cz, 1, "running precision assembler four moving-part submissions draw");
            assertEquals("M5PA running draws parts: running branch must submit four moving parts alongside cached Hull",
                    4, (int) Events.number(runningSnap, "parts"));
            assertEquals("running snapshot ready flag", "true", Events.text(runningSnap, "ready"));
            assertEquals("running snapshot complete flag", "true", Events.text(runningSnap, "complete"));

            int poseBudget = (int) Math.ceil(0.8D * totalProgress) + LINK_TICKS;

            long markA = clientEvents().mark();
            String poseA = clientEvents().awaitRecordWithFields(markA, CENSUS_TYPE,
                    "running assembler reaching the ProcessA stroke band",
                    poseBudget, "model", "pa", "x", String.valueOf(cx), "y", String.valueOf(cy),
                    "z", String.valueOf(cz), "running", "true", "progressBand", "17");
            String snapA = armSnapshot(cx, cy, cz, 1, "ProcessA stroke pose four moving-part submissions draw");
            assertEquals("running ProcessA pose submits four moving parts alongside cached Hull",
                    4, (int) Events.number(snapA, "parts"));
            shotHidden("m5_pa_run_a", "pa_run_a.png");

            long markB = clientEvents().mark();
            String poseB = clientEvents().awaitRecordWithFields(markB, CENSUS_TYPE,
                    "running assembler reaching the ProcessB stroke band",
                    poseBudget, "model", "pa", "x", String.valueOf(cx), "y", String.valueOf(cy),
                    "z", String.valueOf(cz), "running", "true", "progressBand", "50");
            String snapB = armSnapshot(cx, cy, cz, 1, "ProcessB stroke pose four moving-part submissions draw");
            assertEquals("running ProcessB pose submits four moving parts alongside cached Hull",
                    4, (int) Events.number(snapB, "parts"));
            shotHidden("m5_pa_run_b", "pa_run_b.png");

            long markC = clientEvents().mark();
            String poseC = clientEvents().awaitRecordWithFields(markC, CENSUS_TYPE,
                    "running assembler reaching the ProcessC rotation band",
                    poseBudget, "model", "pa", "x", String.valueOf(cx), "y", String.valueOf(cy),
                    "z", String.valueOf(cz), "running", "true", "progressBand", "78");
            String snapC = armSnapshot(cx, cy, cz, 1, "ProcessC rotation pose four moving-part submissions draw");
            assertEquals("running ProcessC pose submits four moving parts alongside cached Hull",
                    4, (int) Events.number(snapC, "parts"));
            shotHidden("m5_pa_run_c", "pa_run_c.png");

            int pA = (int) Events.number(poseA, "progress");
            int pB = (int) Events.number(poseB, "progress");
            int pC = (int) Events.number(poseC, "progress");
            assertTrue("three captured cycle poses must come from one monotonically advancing batch: "
                    + pA + " < " + pB + " < " + pC, pA < pB && pB < pC);
            JsonObject cam1After = bot().reportState();
            assertEquals("16-block camera must stay unmoved across the batch-1 pose set (X)",
                    cam1Before.get("playerX").getAsDouble(), cam1After.get("playerX").getAsDouble(), 0.02D);
            assertEquals("16-block camera must stay unmoved across the batch-1 pose set (Z)",
                    cam1Before.get("playerZ").getAsDouble(), cam1After.get("playerZ").getAsDouble(), 0.02D);

            // Second non-witness batch for a close review pair: batch 1 is left to finish with new
            // recipes disabled so it cannot auto-restart, then batch 2 runs from a close camera that
            // never moves between the close idle and close running captures.
            fillChosenIngredients(0, inputHatches, hatchSizes, chosen);
            arrange("stellurgytest machine set-enabled 0 " + cx + " " + cy + " " + cz + " false").requireOk();

            double closeX = cx - 0.5D;
            double closeY = cy + 1;
            double closeZ = cz - 6.5D;
            float[] closeAng = aimAngles(closeX, closeY, closeZ, cx - 0.8D, cy + 1.5D, cz + 1.1D);
            standOnFloorTheClientHolds(closeX, closeY, closeZ, closeAng[0], closeAng[1],
                    "standing on the precision assembler close-camera pad");
            assertEquals("close camera FOV must be unzoomed 70 degrees", 700, fovTenths());

            int tailBudget = (int) Math.ceil(0.5D * totalProgress) + LINK_TICKS;
            long closeIdleMark = clientEvents().mark();
            clientEvents().awaitRecordWithFields(closeIdleMark, CENSUS_TYPE,
                    "batch 1 finishing so the close camera can shoot an idle assembler",
                    tailBudget, "model", "pa", "x", String.valueOf(cx), "y", String.valueOf(cy),
                    "z", String.valueOf(cz), "running", "false", "canRender", "true");
            arrange("time set 6000");
            shotHidden("m5_pa_close_idle", "pa_close_idle.png");
            JsonObject closeCamBefore = bot().reportState();

            long closeCycleMark = clientEvents().mark();
            arrange("stellurgytest machine set-enabled 0 " + cx + " " + cy + " " + cz + " true").requireOk();
            Reply closeInfo = read("stellurgytest machine info 0 " + cx + " " + cy + " " + cz);
            assertTrue("batch 2 must start on the preloaded input hatches", closeInfo.bool("isRunning"));
            int closeTotal = closeInfo.integer("totalProgress");
            assertTrue("batch 2 total progress must be positive", closeTotal > 0);
            int closePoseBudget = (int) Math.ceil(0.8D * closeTotal) + LINK_TICKS;
            clientEvents().awaitRecordWithFields(closeCycleMark, CENSUS_TYPE,
                    "close camera observing live client isRunning for batch 2",
                    LINK_TICKS, "model", "pa", "x", String.valueOf(cx), "y", String.valueOf(cy),
                    "z", String.valueOf(cz), "running", "true", "canRender", "true");

            long closeMarkA = clientEvents().mark();
            String closePoseA = clientEvents().awaitRecordWithFields(closeMarkA, CENSUS_TYPE,
                    "close camera observing the ProcessA stroke band",
                    closePoseBudget, "model", "pa", "x", String.valueOf(cx), "y", String.valueOf(cy),
                    "z", String.valueOf(cz), "running", "true", "progressBand", "17");
            String closeSnapA = armSnapshot(cx, cy, cz, 1, "close ProcessA pose four moving-part submissions draw");
            assertEquals("close ProcessA pose submits four moving parts alongside cached Hull",
                    4, (int) Events.number(closeSnapA, "parts"));
            shotHidden("m5_pa_close_run_a", "pa_close_run_a.png");

            long closeMarkC = clientEvents().mark();
            String closePoseC = clientEvents().awaitRecordWithFields(closeMarkC, CENSUS_TYPE,
                    "close camera observing the ProcessC rotation band",
                    closePoseBudget, "model", "pa", "x", String.valueOf(cx), "y", String.valueOf(cy),
                    "z", String.valueOf(cz), "running", "true", "progressBand", "78");
            shotHidden("m5_pa_close_run_c", "pa_close_run_c.png");

            int closePa = (int) Events.number(closePoseA, "progress");
            int closePc = (int) Events.number(closePoseC, "progress");
            assertTrue("close poses must advance monotonically within batch 2: "
                    + closePa + " < " + closePc, closePa < closePc);
            JsonObject closeCamAfter = bot().reportState();
            assertEquals("close camera must stay unmoved across close idle and run captures (X)",
                    closeCamBefore.get("playerX").getAsDouble(), closeCamAfter.get("playerX").getAsDouble(),
                    0.02D);
            assertEquals("close camera must stay unmoved across close idle and run captures (Z)",
                    closeCamBefore.get("playerZ").getAsDouble(), closeCamAfter.get("playerZ").getAsDouble(),
                    0.02D);
        } finally {
            bot().setHudHidden(prevHud);
            bot().setRenderDistance(prevDist);
            resizeClient(prevSize / 100000, prevSize % 100000);
        }
    }

    @Pins("INV-CLR-38")
    @RedWitness(member = "RenderBlackHoleGenerator#render",
            at = "if (!multiBlockTile.canRender())",
            replacedBy = "if (Boolean.FALSE)",
            fails = "M5BHG unready draws parts",
            verdict = "a formed but unready black hole generator submits no model groups",
            on = "2026-12-23")
    @Test
    public void blackHoleGeneratorModelMatchesContract() throws Exception {
        FixtureSite site = plot().siteAt(30, 30);
        final int cx = site.x;
        final int cy = site.y + 4;
        final int cz = site.z;

        fillInOwnPlot(cx - 12, cy - 4, cz - 24, cx + 12, cy - 4, cz + 12, "minecraft:stone");
        fillInOwnPlot(cx - 8, cy - 3, cz - 24, cx + 10, cy + 10, cz + 10, "minecraft:air");

        arrange("stellurgytest fixture multiblock blackhole-gen 0 " + cx + " " + cy + " " + cz).requireOk();
        Reply done = act("stellurgytest machine try-complete 0 " + cx + " " + cy + " " + cz).requireOk();
        assertTrue("overworld black hole generator structure must complete", done.bool("isComplete"));
        fillInOwnPlot(cx - 3, cy + 2, cz - 18, cx + 3, cy + 2, cz - 12, "minecraft:stone");

        int prevDist = bot().setRenderDistance(8).get("previous").getAsInt();
        int prevSize = resizeClient(1280, 720);
        boolean prevHud = bot().setHudHidden(false).get("previous").getAsBoolean();
        try {
            arrange("weather clear");
            arrange("time set 6000");

            double camX = cx + 0.5D;
            double camY = cy + 3;
            double camZ = cz - 14.5D;
            float[] ang = aimAngles(camX, camY, camZ, cx + 0.5D, cy + 1.5D, cz + 1.5D);
            standOnFloorTheClientHolds(camX, camY, camZ, ang[0], ang[1],
                    "standing on the overworld black hole generator review camera floor");
            assertEquals("review camera FOV must be unzoomed 70 degrees", 700, fovTenths());

            long idleMark = clientEvents().mark();
            String idleCensus = clientEvents().awaitRecordWithFields(idleMark, CENSUS_TYPE,
                    "live overworld black hole generator TESR drawing on the client",
                    LINK_TICKS, "model", "bhg", "x", String.valueOf(cx), "y", String.valueOf(cy),
                    "z", String.valueOf(cz), "canRender", "true", "producing", "false");
            assertGroupContract(idleCensus,
                    new String[]{"Shell", "ContainmentRings", "FieldCoils"});
            Reply rings = Reply.of(idleCensus).elementWhereAll("groups", "name", "ContainmentRings");
            double ringMidX = 0.5D * (rings.number("minX") + rings.number("maxX"));
            double ringMidZ = 0.5D * (rings.number("minZ") + rings.number("maxZ"));
            assertEquals("ContainmentRings local AABB centre X lies on the core axis", 0.0D, ringMidX, 0.01D);
            assertEquals("ContainmentRings local AABB centre Z lies on the core axis", 1.0D, ringMidZ, 0.01D);

            String readyIdle = armSnapshot(cx, cy, cz, 1, "formed ready idle BHG whole-model draw");
            assertEquals("ready idle BHG draws whole model once", 1, (int) Events.number(readyIdle, "parts"));
            assertEquals("ready idle BHG snapshot ready=true", "true", Events.text(readyIdle, "ready"));

            String unready = armSnapshot(cx, cy, cz, 0, "formed BHG with canRender armed false");
            assertEquals("M5BHG unready draws parts: canRender false must skip model and glow submissions",
                    0, (int) Events.number(unready, "parts"));
            assertEquals("unready BHG snapshot ready=false", "false", Events.text(unready, "ready"));

            String restored = armSnapshot(cx, cy, cz, 1, "formed BHG readiness restored after unready");
            assertEquals("restored BHG snapshot ready=true", "true", Events.text(restored, "ready"));
            assertEquals("restored BHG idle draws whole model again",
                    1, (int) Events.number(restored, "parts"));

            shotHidden("m5_bhg_overworld_idle", "bhg_overworld_idle.png");

            captureStationBlackHoleCycle();
        } finally {
            bot().setHudHidden(prevHud);
            bot().setRenderDistance(prevDist);
            resizeClient(prevSize / 100000, prevSize % 100000);
        }
    }

    /**
     * Builds a black hole generator on a station orbiting Sol while Sol's star is a black hole, photographs
     * it from one unmoved camera first with {@code isProducingPower()} false and then with it true on the
     * live client, and restores Sol, chunk tickets and the player's dimension on every exit path.
     */
    private void captureStationBlackHoleCycle() throws Exception {
        boolean origBlackHole = read("stellurgytest star get 0").bool("isBlackHole");
        int sdim = Integer.MIN_VALUE;
        int stationBx = 0;
        int stationBz = 0;
        boolean chunksHeld = false;
        boolean transferStarted = false;
        try {
            Reply starSet = arrange("stellurgytest star set-blackhole 0 true").requireOk();
            assertTrue("Sol must be a black hole for the station burn", starSet.bool("after"));

            Reply station = arrange("stellurgytest station create " + SOL_STAR_DIM).requireOk();
            int stationId = station.integer("id");
            Reply sinfo = read("stellurgytest station info " + stationId);
            assertTrue("station info must expose spawn coordinates and station dimension",
                    sinfo.has("spawnX") && sinfo.has("spawnZ") && sinfo.has("stationDim"));
            sdim = sinfo.integer("stationDim");
            stationBx = sinfo.integer("spawnX");
            int by = 128;
            stationBz = sinfo.integer("spawnZ");
            int bz = stationBz;

            Reply loaded = arrange("stellurgytest dim load " + sdim);
            assertTrue("station dimension must load", loaded.bool("loaded"));
            setChunkTickets(sdim, stationBx, bz, true);
            chunksHeld = true;

            fillBox(sdim, stationBx - 12, by - 4, bz - 24, stationBx + 12, by - 4, bz + 12,
                    "minecraft:stone", null);
            fillBox(sdim, stationBx - 10, by - 3, bz - 26, stationBx + 12, by + 12, bz + 12,
                    "minecraft:air", null);
            fillBox(sdim, stationBx - 3, by + 2, bz - 18, stationBx + 3, by + 2, bz - 12,
                    "minecraft:stone", null);
            fillBox(sdim, stationBx + 3, by, bz - 7, stationBx + 5, by, bz - 5,
                    "minecraft:stone", null);
            fillBox(sdim, stationBx - 8, by - 4, bz - 22, stationBx - 8, by - 4, bz + 8,
                    "minecraft:glowstone", null);
            fillBox(sdim, stationBx + 10, by - 4, bz - 22, stationBx + 10, by - 4, bz + 8,
                    "minecraft:glowstone", null);
            fillBox(sdim, stationBx - 10, by - 3, bz + 4, stationBx - 10, by, bz + 4,
                    "minecraft:glowstone", null);
            fillBox(sdim, stationBx + 12, by - 3, bz + 4, stationBx + 12, by, bz + 4,
                    "minecraft:glowstone", null);
            fillBox(sdim, stationBx - 10, by - 3, bz - 8, stationBx - 10, by, bz - 8,
                    "minecraft:glowstone", null);
            fillBox(sdim, stationBx + 12, by - 3, bz - 8, stationBx + 12, by, bz - 8,
                    "minecraft:glowstone", null);

            Reply bb = arrange("stellurgytest fixture multiblock blackhole-gen " + sdim + " "
                    + stationBx + " " + by + " " + bz).requireOk();
            int[] fuelIn = bb.blockPos("itemInputPos");
            int[] powerOut = bb.blockPos("powerOutPos");
            Reply fb = act("stellurgytest machine try-complete " + sdim + " " + stationBx + " " + by + " " + bz)
                    .requireOk();
            assertTrue("station black hole generator must complete", fb.bool("isComplete"));

            long dimMark = clientEvents().mark();
            transferStarted = true;
            arrange("stellurgytest tp " + sdim).requireOk();
            awaitClientDim(dimMark, sdim, "client arriving in the station's space dimension");

            double closeX = stationBx + 4.5D;
            double closeY = by + 1;
            double closeZ = bz - 5.5D;
            float[] closeAng = aimAngles(closeX, closeY, closeZ,
                    stationBx + 0.5D, by + 0.4D, bz + 1.5D);
            standOnFloorTheClientHolds(closeX, closeY, closeZ, closeAng[0], closeAng[1],
                    "standing on the station black hole generator close camera pad");
            assertEquals("station close camera FOV must be unzoomed 70 degrees", 700, fovTenths());

            long notProdMark = clientEvents().mark();
            String notProd = clientEvents().awaitRecordWithFields(notProdMark, CENSUS_TYPE,
                    "station black hole generator drawn close before production begins",
                    LINK_TICKS, "model", "bhg", "x", String.valueOf(stationBx), "y", String.valueOf(by),
                    "z", String.valueOf(bz), "canRender", "true", "producing", "false");
            assertGroupContract(notProd, new String[]{"Shell", "ContainmentRings", "FieldCoils"});

            JsonObject camBefore = bot().reportState();
            shotHidden("m5_bhg_close_not_producing", "bhg_close_not_producing.png");

            long prodMark = clientEvents().mark();
            arrange("stellurgytest hatch fill " + sdim + " " + fuelIn[0] + " " + fuelIn[1] + " " + fuelIn[2]
                    + " 0 minecraft:iron_ingot 64 0").requireOk();
            arrange("stellurgytest machine stored-energy " + sdim + " " + powerOut[0] + " " + powerOut[1]
                    + " " + powerOut[2] + " 0").requireOk();
            Reply cs = read("stellurgytest machine controller-state " + sdim + " " + stationBx + " " + by + " " + bz);
            assertTrue("BHG battery aggregator must be present, non-zero-capacity and below full",
                    cs.has("batteriesMax") && cs.has("batteriesStored")
                            && cs.number("batteriesMax") > 0
                            && cs.number("batteriesStored") < cs.number("batteriesMax"));
            Reply ben = arrange("stellurgytest machine set-enabled " + sdim + " " + stationBx + " " + by + " "
                    + bz + " true").requireOk();
            assertTrue("BHG set-enabled true must stick", ben.bool("enabled"));

            String producing = clientEvents().awaitRecordWithFields(prodMark, CENSUS_TYPE,
                    "station black hole generator TESR drawing with live isProducingPower true",
                    LINK_TICKS, "model", "bhg", "x", String.valueOf(stationBx), "y", String.valueOf(by),
                    "z", String.valueOf(bz), "canRender", "true", "producing", "true");
            assertEquals("producing BHG still draws the same model group count",
                    (int) Events.number(notProd, "groupCount"), (int) Events.number(producing, "groupCount"));
            JsonObject camAfter = bot().reportState();
            assertEquals("close camera must stay unmoved between BHG states (X)",
                    camBefore.get("playerX").getAsDouble(), camAfter.get("playerX").getAsDouble(), 0.02D);
            assertEquals("close camera must stay unmoved between BHG states (Z)",
                    camBefore.get("playerZ").getAsDouble(), camAfter.get("playerZ").getAsDouble(), 0.02D);
            shotHidden("m5_bhg_close_producing", "bhg_close_producing.png");

            double farX = stationBx + 0.5D;
            double farY = by + 3;
            double farZ = bz - 14.5D;
            float[] farAng = aimAngles(farX, farY, farZ, stationBx + 0.5D, by + 1.5D, bz + 1.5D);
            standOnFloorTheClientHolds(farX, farY, farZ, farAng[0], farAng[1],
                    "standing on the station 16-block review camera pad");
            long farMark = clientEvents().mark();
            clientEvents().awaitRecordWithFields(farMark, CENSUS_TYPE,
                    "station 16-block camera seeing the producing black hole generator",
                    LINK_TICKS, "model", "bhg", "x", String.valueOf(stationBx), "y", String.valueOf(by),
                    "z", String.valueOf(bz), "canRender", "true", "producing", "true");
            shotHidden("m5_bhg_producing_16block", "bhg_producing_16block.png");
        } finally {
            arrange("stellurgytest star set-blackhole 0 " + origBlackHole);
            if (chunksHeld) {
                setChunkTickets(sdim, stationBx, stationBz, false);
            }
            if (transferStarted) {
                long backMark = clientEvents().mark();
                arrange("stellurgytest tp 0");
                awaitClientDim(backMark, 0, "returning to the overworld after station BHG captures");
            }
        }
    }

    /**
     * Opens and closes one {@code MachineRenderArming} window around a single TESR call of the tile at
     * {@code (x, y, z)} in dimension 0. Never call inside a loop: it waits on the client event link.
     */
    private String armSnapshot(int x, int y, int z, int ready, String what) throws Exception {
        Events ce = clientEvents();
        long mark = ce.mark();
        int handle = Integer.parseInt(bot().invokeStaticInt(ARMING_CLASS, "open", x, y, z, ready)
                .get("returned").getAsString());
        try {
            return ce.awaitRecordWithFields(mark, "machine_render_snapshot", what, LINK_TICKS,
                    "handle", String.valueOf(handle));
        } finally {
            bot().invokeStaticInt(ARMING_CLASS, "close", handle);
        }
    }

    private void assertGroupContract(String censusRecord, String[] expectedNames) {
        int groupCount = (int) Events.number(censusRecord, "groupCount");
        int untextured = (int) Events.number(censusRecord, "untextured");
        Reply parsed = Reply.of(censusRecord);
        Reply[] groups = parsed.elements("groups");
        assertEquals("group array length matches reported groupCount", groupCount, groups.length);
        assertEquals("exact declared model group count", expectedNames.length, groupCount);
        assertEquals("no model group may lack POSITION_TEX_NORMAL UV draw format", 0, untextured);

        Set<String> names = new TreeSet<>();
        for (int i = 0; i < groups.length; i++) {
            names.add(groups[i].text("name"));
        }
        assertEquals("exact declared model group names", new TreeSet<>(Arrays.asList(expectedNames)), names);

        for (String name : expectedNames) {
            Reply g = parsed.elementWhereAll("groups", "name", name);
            assertTrue("group " + name + " must have faces", g.integer("faces") > 0);
            assertTrue("group " + name + " must be UV-textured", g.bool("textured"));
            assertTrue("group " + name + " must have a valid GL draw mode", g.bool("drawable"));
            assertTrue("group " + name + " local AABB must span X", g.number("maxX") > g.number("minX"));
            assertTrue("group " + name + " local AABB must span Y", g.number("maxY") > g.number("minY"));
            assertTrue("group " + name + " local AABB must span Z", g.number("maxZ") > g.number("minZ"));
        }
    }

    private void fillChosenIngredients(int dim, int[][] inputHatches, int[] hatchSizes, Reply[] chosen)
            throws Exception {
        int filled = 0;
        for (int h = 0; h < inputHatches.length && filled < chosen.length; h++) {
            for (int s = 0; s < hatchSizes[h] && filled < chosen.length; s++) {
                Reply ing = chosen[filled];
                arrange("stellurgytest hatch fill " + dim + " " + inputHatches[h][0] + " "
                        + inputHatches[h][1] + " " + inputHatches[h][2] + " " + s + " "
                        + ing.text("item") + " " + ing.integer("count") + " " + ing.integer("meta"))
                        .requireOk();
                filled++;
            }
        }
        assertEquals("every chosen ingredient must be placed into its own hatch slot", chosen.length, filled);
    }

    private void fillInOwnPlot(int x1, int y1, int z1, int x2, int y2, int z2, String block) throws Exception {
        fillBox(0, x1, y1, z1, x2, y2, z2, block, plot());
    }

    private void fillBox(int dim, int x1, int y1, int z1, int x2, int y2, int z2, String block, Plot bound)
            throws Exception {
        int minX = Math.min(x1, x2), maxX = Math.max(x1, x2);
        int minZ = Math.min(z1, z2), maxZ = Math.max(z1, z2);
        int volume = (maxX - minX + 1) * (Math.abs(y2 - y1) + 1) * (maxZ - minZ + 1);
        assertTrue("fill volume must stay below the probe's soft cap", volume < 32768);
        if (bound != null) {
            assertTrue("fill box must stay inside this scenario's own plot",
                    bound.containsBox(minX, minZ, maxX, maxZ));
        }
        arrange("stellurgytest fill " + dim + " " + minX + " " + Math.min(y1, y2) + " " + minZ + " "
                + maxX + " " + Math.max(y1, y2) + " " + maxZ + " " + block).requireOk();
    }

    /** Force-loads or releases the 3x3 chunk square around block {@code (bx, bz)} in {@code dim}. */
    private void setChunkTickets(int dim, int bx, int bz, boolean load) throws Exception {
        int bcx = bx >> 4;
        int bcz = bz >> 4;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                arrange("stellurgytest chunk " + (load ? "forceload" : "release") + " " + dim + " "
                        + (bcx + dx) + " " + (bcz + dz)).requireOk();
            }
        }
    }

    private void shotHidden(String shotName, String artefactName) throws Exception {
        bot().setHudHidden(true);
        JsonObject shot = bot().screenshot(shotName);
        ArrangementFailure.requireArranged(artefactName + " must be a 1280x720 FBO screenshot on disk: " + shot,
                shot != null && shot.has("exists") && shot.get("exists").getAsBoolean()
                        && shot.get("bytes").getAsLong() > 0L
                        && shot.get("width").getAsInt() == 1280
                        && shot.get("height").getAsInt() == 720
                        && shot.get("framebuffer").getAsBoolean());
        TestArtefacts.keepCopy("m5focal", artefactName, Paths.get(shot.get("path").getAsString()));
    }

    private int resizeClient(int width, int height) throws Exception {
        JsonObject reply = bot().invokeStaticInt(RESIZE_CLASS, "resizeTo", width, height);
        ArrangementFailure.requireArranged("CaptureResolution.resizeTo must return packed previous size: "
                + reply, reply != null && reply.has("returned"));
        return Integer.parseInt(reply.get("returned").getAsString());
    }

    private int fovTenths() throws Exception {
        return Integer.parseInt(bot().invokeStaticInt(RESIZE_CLASS, "fovTenths").get("returned").getAsString());
    }

    private static float[] aimAngles(double camX, double camY, double camZ,
                                     double tx, double ty, double tz) {
        double dx = tx - camX;
        double dy = ty - (camY + EYE_HEIGHT);
        double dz = tz - camZ;
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)));
        return new float[]{yaw, pitch};
    }
}
