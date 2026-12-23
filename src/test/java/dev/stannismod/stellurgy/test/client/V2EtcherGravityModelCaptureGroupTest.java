package dev.stannismod.stellurgy.test.client;

import com.github.stannismod.forge.testing.TestArtefacts;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.Plot;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Assert;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * NEW-GROUP: verifies the V2 precision laser etcher and V2 area gravity controller OBJ models as the
 * live client actually draws them on one shared client harness boot. Each scenario builds its own
 * controller fixture on its own automatic open-air plot in dimension 0, completes it through
 * production structure formation on both server and client, and checks the loaded WavefrontObject
 * groups together with the draw submissions of one armed TESR frame. The renderer's readiness guard
 * is proved by forcing a real client-ready machine's render-readiness false for exactly one frame and
 * asserting that zero model submissions happen, before and after positive ready frames. Screenshots
 * are taken from a fixed spectator camera whose flight keeps the body stationary inside or beside the
 * gravity field, and red-witness records break the production render guards rather than the test.
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class V2EtcherGravityModelCaptureGroupTest extends AbstractSharedClientTest {

    private static final String ARMING_CLASS = "dev.stannismod.stellurgy.test.trace.MachineRenderArming";
    private static final String RES_CLASS = "dev.stannismod.stellurgy.test.client.CaptureResolution";
    private static final String ARTEFACT_DIR = "v2-etcher-gravity-captures";

    /** Failure prefixes carried by the red-witness records; shared verbatim by the assertions. */
    private static final String ETCHER_UNREADY_FAILS = "unready etcher rendered model parts";
    private static final String ETCHER_RUNNING_PARTS_FAILS = "running etcher did not draw three parts";
    private static final String GRAVITY_UNREADY_FAILS = "unready gravity controller rendered parts";

    /** Renderer TESR submission count when gravity draws Hull once, Blur four times and Arm five times. */
    private static final int GRAVITY_DRAW_PARTS = 1 + 4 + 5;

    private interface CensusCheck {
        boolean ok(JsonObject census);
    }

    @Override
    protected String subsystem() {
        return "v2-etcher-gravity-models";
    }

    @Override
    protected boolean clientNeedsFramebuffer() {
        return true;
    }

    @Test
    @Pins("INV-CLR-44")
    @RedWitness(on = "2026-12-23", member = "RenderAreaGravityController#render",
            at = "if (!multiBlockTile.canRender())", replacedBy = "if (Boolean.FALSE)",
            verdict = "canRender false renders no parts",
            fails = GRAVITY_UNREADY_FAILS)
    public void areaGravityControllerModelMatchesContract() throws Exception {
        Plot plot = plot();
        Assert.assertEquals("gravity scenario plot must be in the overworld", 0, plot.dim);
        final FixtureSite site = site();
        Assert.assertEquals("site is on the plot dimension", plot.dim, site.dim);

        scenario().arranging("lay area gravity controller fixture on the plot");
        int baseX = site.x;
        int baseY = site.y - 30;
        int baseZ = site.z;
        arrange("stellurgytest fill 0 " + (baseX - 8) + " " + (baseY - 2) + " " + (baseZ - 8)
                + " " + (baseX + 8) + " " + (baseY + 10) + " " + (baseZ + 8) + " minecraft:air")
                .requireOk("clear open volume below cloud layer for gravity fixture");
        Reply fx = arrange("stellurgytest fixture multiblock gravity-controller 0 " + baseX + " " + baseY + " " + baseZ);
        fx.requireOk("area gravity controller fixture");
        int[] controller = fx.blockPos("controllerPos");
        Assert.assertNotNull("fixture reports controllerPos", controller);
        final int cx = controller[0];
        final int cy = controller[1];
        final int cz = controller[2];
        Assert.assertTrue("fixture controller position matches requested coordinates",
                cx == baseX && cy == baseY && cz == baseZ);
        int[] plug = fx.blockPos("plugPos");
        Assert.assertNotNull("fixture reports plugPos", plug);
        final int px = plug[0];
        final int py = plug[1];
        final int pz = plug[2];
        Assert.assertTrue("power plug sits one block directly below the controller on the plinth cross",
                px == cx && py == cy - 1 && pz == cz);

        // Charge the plinth power input so the arrangement is genuinely powered before it runs.
        arrange("stellurgytest machine plug-capacity 0 " + px + " " + py + " " + pz + " 50000")
                .requireOk("raise power plug capacity for gravity fixture");
        arrange("stellurgytest energy inject 0 " + px + " " + py + " " + pz + " 40000")
                .requireOk("inject energy into gravity power plug");
        Reply storedBefore = read("stellurgytest energy stored 0 " + px + " " + py + " " + pz);
        Assert.assertTrue("gravity power plug holds Forge Energy after injection", storedBefore.bool("hasEnergy"));
        final int plugEnergyStored = storedBefore.integer("energyStored");
        Assert.assertTrue("plug stored energy is positive", plugEnergyStored > 0);

        int prevRd = -1;
        int prevW = -1;
        int prevH = -1;
        double cameraFeetX = cx + 2.5;
        double cameraFeetY = cy + 2.85 - 1.62;
        double cameraFeetZ = cz + 2.9;

        try {
            scenario().arranging("form the controller on server and client through production entries");
            arrange("gamerule doDaylightCycle false");
            arrange("time set 6000");
            arrange("weather clear 100000");

            Reply tc = act("stellurgytest machine try-complete 0 " + cx + " " + cy + " " + cz);
            tc.requireOk("server structure formation attempt");
            Assert.assertTrue("server side structure is complete after formation: " + tc.raw(), tc.bool("isComplete"));
            Reply serverInfoIdle = read("stellurgytest machine info 0 " + cx + " " + cy + " " + cz);
            Assert.assertTrue("server machine info reports complete", serverInfoIdle.bool("isComplete"));

            formClientByControllerClick(cx, cy, cz, cx + 0.5, cy, cz - 0.5);

            arrange("stellurgytest fill 0 " + (cx - 4) + " " + (cy - 2) + " " + (cz - 4)
                    + " " + (cx + 4) + " " + (cy - 2) + " " + (cz + 4) + " minecraft:wool 15")
                    .requireOk("matte dark floor pad beneath gravity plinth cross");
            arrange("gamemode spectator @a");
            JsonObject rdSet = bot().setRenderDistance(6);
            prevRd = rdSet.get("previous").getAsInt();
            Assert.assertTrue("render distance change accepted", rdSet.get("chunks").getAsInt() == 6);

            JsonObject resized = bot().invokeStaticInt(RES_CLASS, "resizeTo", 1280, 720);
            Assert.assertTrue("resolution resize answered packed previous size",
                    resized.has("returned") && resized.get("returned").getAsInt() > 0);
            int prevPacked = resized.get("returned").getAsInt();
            prevW = prevPacked / 100000;
            prevH = prevPacked % 100000;
            int fovBefore = bot().invokeStaticInt(RES_CLASS, "fovTenths").get("returned").getAsInt();

            placeSpectatorCamera(cameraFeetX, cameraFeetY, cameraFeetZ,
                    cx + 0.5, cy + 1.25, cz + 0.5);

            long formedMark = clientEvents().mark();
            JsonObject cFormed = awaitCensusWhere(formedMark, cx, cy, cz,
                    c -> c.get("canRender").getAsBoolean() && c.get("complete").getAsBoolean(),
                    "census with canRender=true and complete=true",
                    "client multiblock is formed and render-ready after right-click formation", 250);
            assertGravityGroups(cFormed);

            scenario().measuring("formed idle three-state render readiness chain");
            String snapReadyBefore = armedSnapshot(cx, cy, cz, 1,
                    "armed ready=1 gravity idle render before unready window", 250);
            Assert.assertEquals("armed ready=1 window must record ready=true: " + snapReadyBefore,
                    "true", Events.text(snapReadyBefore, "ready"));
            Assert.assertEquals("gravity ready=1 draws Hull + 4 Blur + 5 Arm submissions: " + snapReadyBefore,
                    GRAVITY_DRAW_PARTS, (int) Events.number(snapReadyBefore, "parts"));

            String snapUnready = armedSnapshot(cx, cy, cz, 0,
                    "armed ready=0 gravity unready render window", 250);
            Assert.assertEquals(GRAVITY_UNREADY_FAILS + " (armed ready=0 snapshot: " + snapUnready + ")",
                    0, (int) Events.number(snapUnready, "parts"));
            Assert.assertEquals("armed ready=0 window must record ready=false: " + snapUnready,
                    "false", Events.text(snapUnready, "ready"));

            String snapReadyRestored = armedSnapshot(cx, cy, cz, 1,
                    "armed ready=1 gravity idle render after unready window", 250);
            Assert.assertEquals("restored ready=1 window must record ready=true: " + snapReadyRestored,
                    "true", Events.text(snapReadyRestored, "ready"));
            Assert.assertEquals("restored ready=1 draws positive parts again: " + snapReadyRestored,
                    GRAVITY_DRAW_PARTS, (int) Events.number(snapReadyRestored, "parts"));

            long postChainMark = clientEvents().mark();
            JsonObject cAfterChain = awaitCensusWhere(postChainMark, cx, cy, cz,
                    c -> c.get("canRender").getAsBoolean(),
                    "census with canRender=true after unready window",
                    "real client readiness restored after the armed unready window", 200);
            assertGravityGroups(cAfterChain);

            scenario().measuring("capture formed idle frame");
            JsonObject shotIdle = captureFrame("areagravitycontroller_idle.png");

            scenario().arranging("enable controller and set a downward target-gravity field");
            arrange("stellurgytest machine set-enabled 0 " + cx + " " + cy + " " + cz + " true")
                    .requireOk("enable area gravity controller");
            Reply serverEnabled = read("stellurgytest machine info 0 " + cx + " " + cy + " " + cz);
            Assert.assertTrue("server machine enabled after set-enabled", serverEnabled.bool("getMachineEnabled"));
            Assert.assertTrue("server gravity controller isRunning after set-enabled", serverEnabled.bool("isRunning"));

            Reply fieldSet = arrange("stellurgytest arrange gravity-field 0 " + cx + " " + cy + " " + cz
                    + " down 80 0 TOWARD_POINT");
            fieldSet.requireOk("configure gravity-field direction, magnitude and shape");
            Assert.assertEquals("field slider command lands gravity=80 on server", 80, fieldSet.integer("gravity"));
            Assert.assertEquals("field radius slider set to 0", 0, fieldSet.integer("radius"));
            Assert.assertEquals("reach half-side is radius + 10 = 10 blocks", 10, fieldSet.integer("reachBlocks"));
            Assert.assertEquals("TOWARD_POINT shape ordinal", 1, fieldSet.integer("shape"));

            long enabledMark = clientEvents().mark();
            JsonObject cRunningEnabled = awaitCensusWhere(enabledMark, cx, cy, cz,
                    c -> c.get("enabled").getAsBoolean() && c.get("running").getAsBoolean()
                            && c.get("canRender").getAsBoolean(),
                    "census with enabled=true and running=true",
                    "client controller syncs enabled and running state", 300);
            assertGravityGroups(cRunningEnabled);

            long rampMark = clientEvents().mark();
            JsonObject cRamp = awaitCensusWhere(rampMark, cx, cy, cz,
                    c -> c.get("running").getAsBoolean() && c.get("gravMult").getAsDouble() >= 0.395,
                    "census with running=true and gravity multiplier >= 0.395 toward 0.4",
                    "client gravity multiplier ramps up toward its 0.4 target and stays converging", 2600);
            double gravMultObserved = cRamp.get("gravMult").getAsDouble();
            Assert.assertTrue("gravity multiplier is in the converged band [0.395, 0.405]: " + gravMultObserved,
                    gravMultObserved >= 0.395 && gravMultObserved <= 0.405);

            Reply fieldAfter = read("stellurgytest tile gravity-field 0 " + cx + " " + cy + " " + cz);
            Assert.assertTrue("server tile gravity-field read has no error", !fieldAfter.refused());
            Assert.assertEquals("server saved gravity still 80", 80, fieldAfter.integer("gravity"));
            Assert.assertEquals("server saved radius still 0", 0, fieldAfter.integer("radius"));
            Assert.assertTrue("server current gravity ramped toward 0.8 g: " + fieldAfter.number("currGravity"),
                    fieldAfter.number("currGravity") >= 0.79 && fieldAfter.number("currGravity") <= 0.81);

            double probeX = cx + 4.5;
            double probeY = cy + 0.5;
            double probeZ = cz + 0.5;
            Reply fieldVec = read("stellurgytest gravity field-at 0 " + probeX + " " + probeY + " " + probeZ);
            double fieldX = fieldVec.number("x");
            double fieldY = fieldVec.number("y");
            double fieldZ = fieldVec.number("z");
            Assert.assertTrue("TOWARD_POINT field at an east offset point pulls west toward centre: x=" + fieldX,
                    fieldX < -0.3);
            Assert.assertTrue("radial field along X has negligible Y component", Math.abs(fieldY) < 1e-4);
            Assert.assertTrue("radial field along X has negligible Z component", Math.abs(fieldZ) < 1e-4);

            String snapPowered = armedSnapshot(cx, cy, cz, 1,
                    "armed ready=1 gravity powered render window", 250);
            Assert.assertEquals("powered ready=1 window must record ready=true: " + snapPowered,
                    "true", Events.text(snapPowered, "ready"));
            Assert.assertEquals("powered gravity still draws 10 model submissions: " + snapPowered,
                    GRAVITY_DRAW_PARTS, (int) Events.number(snapPowered, "parts"));

            scenario().measuring("capture powered enabled frame with active gravity multiplier");
            JsonObject shotPowered = captureFrame("areagravitycontroller_powered.png");

            int fovAfter = bot().invokeStaticInt(RES_CLASS, "fovTenths").get("returned").getAsInt();
            Assert.assertEquals("FOV unchanged across captures", fovBefore, fovAfter);

            JsonObject stateAfter = bot().reportState();
            Assert.assertTrue("spectator camera did not drift inside the active gravity field in X",
                    Math.abs(stateAfter.get("playerX").getAsDouble() - cameraFeetX) < 0.05);
            Assert.assertTrue("spectator camera did not fall or rise inside the active gravity field in Y",
                    Math.abs(stateAfter.get("playerY").getAsDouble() - cameraFeetY) < 0.05);
            Assert.assertTrue("spectator camera did not drift inside the active gravity field in Z",
                    Math.abs(stateAfter.get("playerZ").getAsDouble() - cameraFeetZ) < 0.05);

            JsonObject facts = new JsonObject();
            facts.addProperty("controllerPosX", cx);
            facts.addProperty("controllerPosY", cy);
            facts.addProperty("controllerPosZ", cz);
            facts.addProperty("plinthPlugPosX", px);
            facts.addProperty("plinthPlugPosY", py);
            facts.addProperty("plinthPlugPosZ", pz);
            facts.addProperty("plinthTopWorldY", cy);
            facts.addProperty("floorPadTopWorldY", cy - 1);
            facts.addProperty("plugEnergyStored", plugEnergyStored);
            facts.addProperty("fieldTargetGravityPercent", fieldSet.integer("gravity"));
            facts.addProperty("fieldSliderRadius", fieldSet.integer("radius"));
            facts.addProperty("fieldReachBlocks", fieldSet.integer("reachBlocks"));
            facts.addProperty("fieldShapeOrdinal", fieldSet.integer("shape"));
            facts.addProperty("serverCurrGravity", fieldAfter.number("currGravity"));
            facts.addProperty("clientGravMultAtCaptureWindow", gravMultObserved);
            facts.addProperty("clientEnabled", cRunningEnabled.get("enabled").getAsBoolean());
            facts.addProperty("clientRunning", cRunningEnabled.get("running").getAsBoolean());
            facts.addProperty("clientCanRender", cAfterChain.get("canRender").getAsBoolean());
            facts.addProperty("clientComplete", cFormed.get("complete").getAsBoolean());
            JsonObject fieldVecJson = new JsonObject();
            fieldVecJson.addProperty("probeX", probeX);
            fieldVecJson.addProperty("probeY", probeY);
            fieldVecJson.addProperty("probeZ", probeZ);
            fieldVecJson.addProperty("x", fieldX);
            fieldVecJson.addProperty("y", fieldY);
            fieldVecJson.addProperty("z", fieldZ);
            facts.add("radialFieldVectorWestOfCentreSample", fieldVecJson);
            JsonObject partsCounts = new JsonObject();
            partsCounts.addProperty("idleReadyBefore", (int) Events.number(snapReadyBefore, "parts"));
            partsCounts.addProperty("unreadyReady0", (int) Events.number(snapUnready, "parts"));
            partsCounts.addProperty("idleReadyRestored", (int) Events.number(snapReadyRestored, "parts"));
            partsCounts.addProperty("poweredReady", (int) Events.number(snapPowered, "parts"));
            facts.add("armedDrawPartCounts", partsCounts);
            facts.addProperty("groupCount", cAfterChain.get("groupCount").getAsInt());
            facts.add("groups", cAfterChain.get("groups"));
            facts.addProperty("idlePng", "areagravitycontroller_idle.png");
            facts.addProperty("idlePngBytes", shotIdle.get("bytes").getAsLong());
            facts.addProperty("poweredPng", "areagravitycontroller_powered.png");
            facts.addProperty("poweredPngBytes", shotPowered.get("bytes").getAsLong());
            facts.addProperty("fovTenths", fovAfter);
            facts.addProperty("spectatorCameraX", stateAfter.get("playerX").getAsDouble());
            facts.addProperty("spectatorCameraY", stateAfter.get("playerY").getAsDouble());
            facts.addProperty("spectatorCameraZ", stateAfter.get("playerZ").getAsDouble());
            TestArtefacts.writeText(ARTEFACT_DIR, "areagravitycontroller_observed.json", facts.toString());
        } finally {
            bot().setHudHidden(false);
            if (prevW >= 320 && prevH >= 240) {
                bot().invokeStaticInt(RES_CLASS, "resizeTo", prevW, prevH);
            }
            if (prevRd >= 2) {
                bot().setRenderDistance(prevRd);
            }
            arrange("gamerule doDaylightCycle true");
            arrange("gamemode creative @a");
            bot().closeScreen();
        }
    }

    @Test
    @Pins("INV-CLR-43")
    @RedWitness(on = "2026-12-23", member = "RendererPrecisionLaserEtcher#render",
            at = "if (!multiBlockTile.canRender())", replacedBy = "if (Boolean.FALSE)",
            verdict = "canRender false renders no parts",
            fails = ETCHER_UNREADY_FAILS)
    @RedWitness(on = "2026-12-23", member = "RendererPrecisionLaserEtcher#render",
            at = "if (multiBlockTile.isRunning())", replacedBy = "if (Boolean.FALSE)",
            verdict = "isRunning true draws Hull, Mount and Laser parts",
            fails = ETCHER_RUNNING_PARTS_FAILS)
    public void precisionLaserEtcherModelMatchesContract() throws Exception {
        Plot plot = plot();
        Assert.assertEquals("etcher scenario plot must be in the overworld", 0, plot.dim);
        final FixtureSite site = site();
        Assert.assertEquals("site is on the plot dimension", plot.dim, site.dim);

        scenario().arranging("lay precision laser etcher fixture on the plot");
        int baseX = site.x;
        int baseY = site.y - 30;
        int baseZ = site.z;
        arrange("stellurgytest fill 0 " + (baseX - 8) + " " + (baseY - 2) + " " + (baseZ - 8)
                + " " + (baseX + 8) + " " + (baseY + 10) + " " + (baseZ + 8) + " minecraft:air")
                .requireOk("clear open volume below cloud layer for etcher fixture");
        Reply fx = arrange("stellurgytest fixture machine precision-laser-etcher 0 " + baseX + " " + baseY + " " + baseZ);
        fx.requireOk("precision laser etcher fixture");
        Assert.assertEquals("fixture resolved every structure cell", 0, fx.integer("unresolved"));
        int[] controller = fx.blockPos("controllerPos");
        Assert.assertNotNull("fixture reports controllerPos", controller);
        final int cx = controller[0];
        final int cy = controller[1];
        final int cz = controller[2];
        Assert.assertTrue("fixture controller position matches requested coordinates",
                cx == baseX && cy == baseY && cz == baseZ);
        int[] inputPos = fx.blockPos("inputPos");
        Assert.assertNotNull("fixture reports inputPos", inputPos);
        final int inX = inputPos[0];
        final int inY = inputPos[1];
        final int inZ = inputPos[2];
        int[] outputPos = fx.blockPos("outputPos");
        Assert.assertNotNull("fixture reports outputPos", outputPos);
        int[] powerPos = fx.blockPos("powerPos");
        Assert.assertNotNull("fixture reports powerPos", powerPos);

        int prevRd = -1;
        int prevW = -1;
        int prevH = -1;
        double cameraFeetX = cx + 2.9;
        double cameraFeetY = cy + 3.3 - 1.62;
        double cameraFeetZ = cz - 0.9;

        try {
            scenario().arranging("form the etcher on server and client through production entries");
            arrange("gamerule doDaylightCycle false");
            arrange("time set 6000");
            arrange("weather clear 100000");

            Reply tc = act("stellurgytest machine try-complete 0 " + cx + " " + cy + " " + cz);
            tc.requireOk("server structure formation attempt");
            Assert.assertTrue("server side structure is complete after formation: " + tc.raw(), tc.bool("isComplete"));
            Reply serverInfoIdle = read("stellurgytest machine info 0 " + cx + " " + cy + " " + cz);
            Assert.assertTrue("server machine info reports complete", serverInfoIdle.bool("isComplete"));

            formClientByControllerClick(cx, cy, cz, inX + 0.5, cy + 1.0, inZ + 0.5);

            arrange("stellurgytest fill 0 " + (cx - 3) + " " + (cy - 1) + " " + (cz - 2)
                    + " " + (cx + 4) + " " + (cy - 1) + " " + (cz + 5) + " minecraft:wool 15")
                    .requireOk("matte dark floor pad beneath etcher base");
            arrange("gamemode spectator @a");
            JsonObject rdSet = bot().setRenderDistance(6);
            prevRd = rdSet.get("previous").getAsInt();

            JsonObject resized = bot().invokeStaticInt(RES_CLASS, "resizeTo", 1280, 720);
            Assert.assertTrue("resolution resize answered packed previous size",
                    resized.has("returned") && resized.get("returned").getAsInt() > 0);
            int prevPacked = resized.get("returned").getAsInt();
            prevW = prevPacked / 100000;
            prevH = prevPacked % 100000;
            int fovBefore = bot().invokeStaticInt(RES_CLASS, "fovTenths").get("returned").getAsInt();

            placeSpectatorCamera(cameraFeetX, cameraFeetY, cameraFeetZ,
                    cx + 0.5, cy + 1.15, cz + 1.5);

            scenario().measuring("idle model group census and three-state readiness chain");
            long idleMark = clientEvents().mark();
            JsonObject cIdle = awaitCensusWhere(idleMark, cx, cy, cz,
                    c -> c.get("canRender").getAsBoolean() && c.get("complete").getAsBoolean()
                            && !c.get("running").getAsBoolean(),
                    "idle census with canRender=true, complete=true, running=false",
                    "formed idle etcher on client", 250);
            assertEtcherGroups(cIdle);

            String snapIdleReady = armedSnapshot(cx, cy, cz, 1,
                    "armed ready=1 etcher idle render before unready window", 250);
            Assert.assertEquals("idle ready=1 window must record ready=true: " + snapIdleReady,
                    "true", Events.text(snapIdleReady, "ready"));
            Assert.assertEquals("idle ready=1 draws whole model via renderAll (1 submission): " + snapIdleReady,
                    1, (int) Events.number(snapIdleReady, "parts"));

            String snapUnready = armedSnapshot(cx, cy, cz, 0,
                    "armed ready=0 etcher unready render window", 250);
            Assert.assertEquals(ETCHER_UNREADY_FAILS + " (armed ready=0 snapshot: " + snapUnready + ")",
                    0, (int) Events.number(snapUnready, "parts"));
            Assert.assertEquals("armed ready=0 window must record ready=false: " + snapUnready,
                    "false", Events.text(snapUnready, "ready"));

            String snapIdleRestored = armedSnapshot(cx, cy, cz, 1,
                    "armed ready=1 etcher idle render after unready window", 250);
            Assert.assertEquals("restored idle ready=1 window must record ready=true: " + snapIdleRestored,
                    "true", Events.text(snapIdleRestored, "ready"));
            Assert.assertEquals("restored idle ready=1 draws renderAll positive again: " + snapIdleRestored,
                    1, (int) Events.number(snapIdleRestored, "parts"));

            long restoredMark = clientEvents().mark();
            JsonObject cRestored = awaitCensusWhere(restoredMark, cx, cy, cz,
                    c -> c.get("canRender").getAsBoolean() && c.get("complete").getAsBoolean(),
                    "census with canRender=true after unready window",
                    "real client canRender restored after unready window", 200);
            assertEtcherGroups(cRestored);

            scenario().measuring("capture formed idle frame");
            JsonObject shotIdle = captureFrame("precisionlaseretcher_idle.png");

            scenario().arranging("fill input hatch from live recipe-info and enable the machine");
            Reply hatchBefore = read("stellurgytest hatch read 0 " + inX + " " + inY + " " + inZ);
            int hatchSize = hatchBefore.integer("size");
            Assert.assertTrue("input hatch reports non-zero inventory size", hatchSize > 0);

            Reply firstRecipe = read("stellurgytest machine recipe-info TilePrecisionLaserEtcher 0");
            int totalRecipes = firstRecipe.integer("totalRecipes");
            Assert.assertTrue("etcher has at least one registered recipe", totalRecipes > 0);
            Reply chosen = null;
            for (int i = 0; i < totalRecipes; i++) {
                Reply candidate = read("stellurgytest machine recipe-info TilePrecisionLaserEtcher " + i);
                String[] outs = candidate.objectArray("outputs");
                boolean matches = false;
                for (String outJson : outs) {
                    Reply out = Reply.of(outJson);
                    if ("stellurgy:itemcircuitplate".equals(out.text("item")) && out.integer("meta") == 0) {
                        matches = true;
                    }
                }
                if (matches && chosen == null && candidate.arrayLength("fluidIngredients") == 0
                        && candidate.arrayLength("ingredients") <= hatchSize) {
                    chosen = candidate;
                }
            }
            Assert.assertNotNull("a no-fluid itemcircuitplate meta-0 recipe fits the hatch", chosen);
            final int recipeIndex = chosen.integer("recipeIndex");
            final int recipeTime = chosen.integer("time");
            int recipePower = chosen.integer("power");
            Assert.assertTrue("chosen recipe duration leaves room for two mid-run motion windows", recipeTime >= 900);

            String[] ingredients = chosen.objectArray("ingredients");
            int ingredientCount = ingredients.length;
            Assert.assertTrue("recipe lists a non-empty ingredient set", ingredientCount > 0);
            arrange("stellurgytest machine set-enabled 0 " + cx + " " + cy + " " + cz + " false")
                    .requireOk("keep etcher disabled while filling input hatch");
            JsonArray ingredientsFilled = new JsonArray();
            for (int i = 0; i < ingredientCount; i++) {
                Reply ing = Reply.of(ingredients[i]);
                String itemId = ing.text("item");
                int count = Math.max(1, ing.integer("count"));
                int meta = ing.integer("meta");
                arrange("stellurgytest hatch fill 0 " + inX + " " + inY + " " + inZ + " " + i + " "
                        + itemId + " " + count + " " + meta).requireOk("fill ingredient slot " + i);
                JsonObject ingFact = new JsonObject();
                ingFact.addProperty("slot", i);
                ingFact.addProperty("item", itemId);
                ingFact.addProperty("count", count);
                ingFact.addProperty("meta", meta);
                ingredientsFilled.add(ingFact);
            }
            Reply hatchFilled = read("stellurgytest hatch read 0 " + inX + " " + inY + " " + inZ);
            Assert.assertEquals("every recipe ingredient landed in its own hatch slot",
                    ingredientCount, hatchFilled.arrayLength("slots"));

            arrange("stellurgytest machine set-enabled 0 " + cx + " " + cy + " " + cz + " true")
                    .requireOk("enable etcher after filling ingredients");
            Reply serverRunning = read("stellurgytest machine info 0 " + cx + " " + cy + " " + cz);
            Assert.assertTrue("server etcher isRunning true after enabling with valid recipe inputs",
                    serverRunning.bool("isRunning"));
            Assert.assertTrue("server etcher getMachineEnabled true", serverRunning.bool("getMachineEnabled"));
            Assert.assertEquals("server totalProgress equals recipe time", recipeTime,
                    serverRunning.integer("totalProgress"));

            long runMark = clientEvents().mark();
            final int expectedTotal = recipeTime;
            JsonObject cRunning = awaitCensusWhere(runMark, cx, cy, cz,
                    c -> c.get("running").getAsBoolean() && c.get("canRender").getAsBoolean()
                            && c.get("totalProgress").getAsInt() == expectedTotal,
                    "client census with running=true, canRender=true and expected totalProgress",
                    "client etcher enters running state with synced recipe duration", 400);
            assertEtcherGroups(cRunning);

            int pNow = cRunning.get("progress").getAsInt();
            int cycle = Math.max(10, recipeTime / 16);
            long cycleA = Math.max(1L, (long) pNow / (long) cycle + 2L);
            long cycleB = cycleA + 8L;
            // Cycle k holds progress2 in [0,1) over [k*cycle, (k+1)*cycle); windows below stay inside
            // the power stroke (progress2 < 0.875) so Mount and Laser offsets are smooth and known.
            final int tA0 = (int) (cycleA * cycle + Math.round(cycle * 0.05));
            final int tA1 = (int) (cycleA * cycle + Math.round(cycle * 0.22));
            final int tB0 = (int) (cycleB * cycle + Math.round(cycle * 0.60));
            final int tB1 = (int) (cycleB * cycle + Math.round(cycle * 0.80));
            Assert.assertTrue("pose A window lies ahead of current progress", tA0 > pNow);
            Assert.assertTrue("pose B window stays inside main motion phase before return phase",
                    tB1 < (int) (recipeTime * 0.86));

            long poseAMark = clientEvents().mark();
            JsonObject cPoseA = awaitCensusWhere(poseAMark, cx, cy, cz,
                    c -> c.get("running").getAsBoolean()
                            && c.get("progress").getAsInt() >= tA0
                            && c.get("progress").getAsInt() <= tA1,
                    "client census running with progress in [" + tA0 + ", " + tA1 + "]",
                    "etcher reaches first running motion pose window", Math.max(600, tA1 + 300));
            int progressA = cPoseA.get("progress").getAsInt();

            String snapRunPoseA = armedSnapshot(cx, cy, cz, 1,
                    "armed ready=1 running etcher snapshot at pose A", 250);
            Assert.assertEquals(ETCHER_RUNNING_PARTS_FAILS + " (running ready=1 snapshot: " + snapRunPoseA + ")",
                    3, (int) Events.number(snapRunPoseA, "parts"));
            Assert.assertEquals("running ready=1 window records ready=true: " + snapRunPoseA,
                    "true", Events.text(snapRunPoseA, "ready"));

            scenario().measuring("capture first mid-run motion frame");
            JsonObject shotRunA = captureFrame("precisionlaseretcher_run_pose_a.png");

            long poseBMark = clientEvents().mark();
            JsonObject cPoseB = awaitCensusWhere(poseBMark, cx, cy, cz,
                    c -> c.get("running").getAsBoolean()
                            && c.get("progress").getAsInt() >= tB0
                            && c.get("progress").getAsInt() <= tB1,
                    "client census running with progress in [" + tB0 + ", " + tB1 + "]",
                    "etcher reaches second distinct running motion pose window",
                    Math.max(1400, tB1 - progressA + 500));
            int progressB = cPoseB.get("progress").getAsInt();

            scenario().measuring("capture second mid-run motion frame");
            JsonObject shotRunB = captureFrame("precisionlaseretcher_run_pose_b.png");

            Reply serverAfterB = read("stellurgytest machine info 0 " + cx + " " + cy + " " + cz);
            int serverProgressAfterB = serverAfterB.integer("progress");
            int fovAfter = bot().invokeStaticInt(RES_CLASS, "fovTenths").get("returned").getAsInt();
            Assert.assertEquals("FOV unchanged across captures", fovBefore, fovAfter);

            JsonObject stateAfter = bot().reportState();
            Assert.assertTrue("fixed camera did not drift during running captures",
                    Math.abs(stateAfter.get("playerY").getAsDouble() - cameraFeetY) < 0.05);

            JsonObject facts = new JsonObject();
            facts.addProperty("controllerPosX", cx);
            facts.addProperty("controllerPosY", cy);
            facts.addProperty("controllerPosZ", cz);
            facts.addProperty("floorPadTopWorldY", cy);
            facts.addProperty("inputHatchX", inX);
            facts.addProperty("inputHatchY", inY);
            facts.addProperty("inputHatchZ", inZ);
            facts.addProperty("inputHatchSize", hatchSize);
            facts.addProperty("outputHatchX", outputPos[0]);
            facts.addProperty("outputHatchY", outputPos[1]);
            facts.addProperty("outputHatchZ", outputPos[2]);
            facts.addProperty("powerPortX", powerPos[0]);
            facts.addProperty("powerPortY", powerPos[1]);
            facts.addProperty("powerPortZ", powerPos[2]);
            facts.addProperty("recipeIndex", recipeIndex);
            facts.addProperty("totalRecipes", totalRecipes);
            facts.addProperty("recipeTimeTicks", recipeTime);
            facts.addProperty("recipePower", recipePower);
            facts.addProperty("fluidIngredientCount", chosen.arrayLength("fluidIngredients"));
            facts.add("ingredientsFilled", ingredientsFilled);
            facts.add("recipeOutputs", parseArrayElement(chosen.raw(), "outputs"));
            facts.addProperty("serverIsRunningAtStart", serverRunning.bool("isRunning"));
            facts.addProperty("serverProgressAtStart", serverRunning.integer("progress"));
            facts.addProperty("serverIsRunningAfterPoseB", serverAfterB.bool("isRunning"));
            facts.addProperty("serverProgressAfterPoseB", serverProgressAfterB);
            facts.addProperty("clientRunningAtPoseA", cPoseA.get("running").getAsBoolean());
            facts.addProperty("clientProgressPoseAWindow", progressA);
            facts.addProperty("clientProgressPoseBWindow", progressB);
            facts.addProperty("poseAWindowLo", tA0);
            facts.addProperty("poseAWindowHi", tA1);
            facts.addProperty("poseBWindowLo", tB0);
            facts.addProperty("poseBWindowHi", tB1);
            facts.addProperty("groupCount", cRestored.get("groupCount").getAsInt());
            facts.addProperty("untexturedGroups", cRestored.get("untextured").getAsInt());
            facts.add("groups", cRestored.get("groups"));
            JsonObject partsCounts = new JsonObject();
            partsCounts.addProperty("idleReadyBefore", (int) Events.number(snapIdleReady, "parts"));
            partsCounts.addProperty("unreadyReady0", (int) Events.number(snapUnready, "parts"));
            partsCounts.addProperty("idleReadyRestored", (int) Events.number(snapIdleRestored, "parts"));
            partsCounts.addProperty("runningReadyPoseA", (int) Events.number(snapRunPoseA, "parts"));
            facts.add("armedDrawPartCounts", partsCounts);
            facts.addProperty("idlePng", "precisionlaseretcher_idle.png");
            facts.addProperty("idlePngBytes", shotIdle.get("bytes").getAsLong());
            facts.addProperty("runPoseAPng", "precisionlaseretcher_run_pose_a.png");
            facts.addProperty("runPoseAPngBytes", shotRunA.get("bytes").getAsLong());
            facts.addProperty("runPoseBPng", "precisionlaseretcher_run_pose_b.png");
            facts.addProperty("runPoseBPngBytes", shotRunB.get("bytes").getAsLong());
            facts.addProperty("fovTenths", fovAfter);
            TestArtefacts.writeText(ARTEFACT_DIR, "precisionlaseretcher_observed.json", facts.toString());
        } finally {
            bot().setHudHidden(false);
            if (prevW >= 320 && prevH >= 240) {
                bot().invokeStaticInt(RES_CLASS, "resizeTo", prevW, prevH);
            }
            if (prevRd >= 2) {
                bot().setRenderDistance(prevRd);
            }
            arrange("gamerule doDaylightCycle true");
            arrange("gamemode creative @a");
            bot().closeScreen();
        }
    }

    /**
     * Runs the real client right-click entry on an already server-complete controller. On the client
     * BlockMultiblockMachine takes its else branch and runs attemptCompleteStructure on the client tile,
     * setting client completeStructure and canRender; on the server the already-complete branch opens
     * the machine GUI, which this method observes opening and then closes cleanly.
     */
    private void formClientByControllerClick(int cx, int cy, int cz,
                                             double standX, double standY, double standZ) throws Exception {
        long tpMark = clientEvents().mark();
        arrange(String.format(Locale.ROOT, "tp @a %.4f %.4f %.4f", standX, standY, standZ));
        clientEvents().awaitMatching(tpMark, "client_pos_look_applied",
                since -> anyPosLookNear(since, standX, standY, standZ),
                "client_pos_look_applied within 0.05 of standing spot",
                "client applied standing spot beside controller before right-click", 200);

        long guiMark = clientEvents().mark();
        JsonObject click = bot().interactBlock(cx, cy, cz);
        Assert.assertTrue("right-click on controller answered an EnumActionResult", click.has("result"));
        Assert.assertEquals("client right-click formation returned SUCCESS", "SUCCESS",
                click.get("result").getAsString());

        clientEvents().awaitMatching(guiMark, "client_gui_opened",
                since -> anyOpenGuiRecorded(since),
                "client_gui_opened with gui != none and cancelled=false",
                "server opens the formed machine GUI after client formation click", 250);

        long closeMark = clientEvents().mark();
        bot().closeScreen();
        clientEvents().awaitMatching(closeMark, "client_gui_opened",
                since -> anyClosedGuiRecorded(since),
                "client_gui_opened with gui=none",
                "closing the machine screen fires a null-GUI open event on the client", 250);
        JsonObject state = bot().reportState();
        Assert.assertEquals("client screen is closed after formation", "", state.get("screen").getAsString());
    }

    private static boolean anyOpenGuiRecorded(String sinceReply) {
        JsonParser parser = new JsonParser();
        for (String rec : Events.records(sinceReply)) {
            JsonObject obj = parser.parse(rec).getAsJsonObject();
            if (obj.has("gui") && !"none".equals(obj.get("gui").getAsString())
                    && (!obj.has("cancelled") || !obj.get("cancelled").getAsBoolean())) {
                return true;
            }
        }
        return false;
    }

    private static boolean anyClosedGuiRecorded(String sinceReply) {
        JsonParser parser = new JsonParser();
        for (String rec : Events.records(sinceReply)) {
            JsonObject obj = parser.parse(rec).getAsJsonObject();
            if (obj.has("gui") && "none".equals(obj.get("gui").getAsString())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Teleports the player (already in spectator mode, whose isFlying capability exempts it from gravity
     * fields and baseline pull) to exact feet coordinates and points its look at the target centre.
     */
    private void placeSpectatorCamera(double feetX, double feetY, double feetZ,
                                      double targetX, double targetY, double targetZ)
            throws Exception {
        double eyeYApprox = feetY + 1.62;
        float yawApprox = yawTowards(feetX, feetZ, targetX, targetZ);
        float pitchApprox = pitchTowards(eyeYApprox, Math.hypot(targetX - feetX, targetZ - feetZ), targetY);
        long tpMark = clientEvents().mark();
        arrange(String.format(Locale.ROOT, "tp @a %.4f %.4f %.4f %.3f %.3f",
                feetX, feetY, feetZ, yawApprox, pitchApprox));
        clientEvents().awaitMatching(tpMark, "client_pos_look_applied",
                since -> anyPosLookNear(since, feetX, feetY, feetZ),
                "client_pos_look_applied within 0.05 of camera feet",
                "client applied the camera teleport before aiming", 250);

        JsonObject state = bot().reportState();
        double actualX = state.get("playerX").getAsDouble();
        double actualY = state.get("playerY").getAsDouble() + state.get("playerEyeHeightBlocks").getAsDouble();
        double actualZ = state.get("playerZ").getAsDouble();
        float yaw = yawTowards(actualX, actualZ, targetX, targetZ);
        float pitch = pitchTowards(actualY, Math.hypot(targetX - actualX, targetZ - actualZ), targetY);
        bot().setLook(yaw, pitch);
    }

    private static boolean anyPosLookNear(String sinceReply, double x, double y, double z) {
        for (String rec : Events.records(sinceReply)) {
            double rx = Events.number(rec, "x");
            double ry = Events.number(rec, "y");
            double rz = Events.number(rec, "z");
            if (!Double.isNaN(rx) && !Double.isNaN(ry) && !Double.isNaN(rz)
                    && Math.abs(rx - x) <= 0.05 && Math.abs(ry - y) <= 0.05 && Math.abs(rz - z) <= 0.05) {
                return true;
            }
        }
        return false;
    }

    private static float yawTowards(double ex, double ez, double tx, double tz) {
        return (float) Math.toDegrees(Math.atan2(-(tx - ex), tz - ez));
    }

    private static float pitchTowards(double ey, double horizontalDistance, double ty) {
        return (float) (-Math.toDegrees(Math.atan2(ty - ey, horizontalDistance)));
    }

    /** One render window opened via the allowlisted bridge; always closed, one handle one TESR frame. */
    private String armedSnapshot(int x, int y, int z, int readyFlag, String what, int budgetTicks)
            throws Exception {
        long mark = clientEvents().mark();
        JsonObject opened = bot().invokeStaticInt(ARMING_CLASS, "open", x, y, z, readyFlag);
        int handle = opened.has("returned") ? opened.get("returned").getAsInt() : -1;
        try {
            Assert.assertTrue("MachineRenderArming.open must answer a positive handle: " + opened, handle > 0);
            return clientEvents().awaitRecordWithFields(mark, "machine_render_snapshot",
                    what, budgetTicks, "handle", Integer.toString(handle));
        } finally {
            if (handle > 0) {
                bot().invokeStaticInt(ARMING_CLASS, "close", handle);
            }
        }
    }

    private JsonObject awaitCensusWhere(long mark, final int x, final int y, final int z,
                                        final CensusCheck check, String matching, String what, int budgetTicks)
            throws Exception {
        String reply = clientEvents().awaitMatching(mark, "m10_model_census", since -> {
            JsonObject last = lastCensus(since, x, y, z);
            return last != null && check.ok(last);
        }, matching, what, budgetTicks);
        JsonObject last = lastCensus(reply, x, y, z);
        Assert.assertNotNull("census wait matched without a census for target coordinates: " + matching, last);
        return last;
    }

    private static JsonObject lastCensus(String sinceReply, int x, int y, int z) {
        JsonParser parser = new JsonParser();
        JsonObject found = null;
        for (String rec : Events.records(sinceReply)) {
            JsonObject obj = parser.parse(rec).getAsJsonObject();
            if (obj.has("x") && obj.has("y") && obj.has("z")
                    && obj.get("x").getAsInt() == x
                    && obj.get("y").getAsInt() == y
                    && obj.get("z").getAsInt() == z) {
                found = obj;
            }
        }
        return found;
    }

    private static void assertEtcherGroups(JsonObject census) {
        Assert.assertEquals("model has exactly 3 groups", 3, census.get("groupCount").getAsInt());
        Assert.assertEquals("all etcher groups carry vt (POSITION_TEX_NORMAL), none untextured",
                0, census.get("untextured").getAsInt());
        Set<String> names = new HashSet<>();
        for (JsonElement element : census.getAsJsonArray("groups")) {
            JsonObject group = element.getAsJsonObject();
            names.add(group.get("name").getAsString());
            Assert.assertTrue("group must have non-zero faces: " + group, group.get("faces").getAsInt() > 0);
            Assert.assertTrue("etcher group must be UV-textured: " + group, group.get("textured").getAsBoolean());
        }
        Assert.assertEquals("etcher group names", new HashSet<>(Arrays.asList("Hull", "Mount", "Laser")), names);
    }

    private static void assertGravityGroups(JsonObject census) {
        Assert.assertEquals("gravity model has exactly 3 groups", 3, census.get("groupCount").getAsInt());
        Set<String> names = new HashSet<>();
        for (JsonElement element : census.getAsJsonArray("groups")) {
            JsonObject group = element.getAsJsonObject();
            names.add(group.get("name").getAsString());
            Assert.assertTrue("gravity group must have non-zero faces: " + group, group.get("faces").getAsInt() > 0);
        }
        Assert.assertEquals("gravity group names", new HashSet<>(Arrays.asList("Hull", "Blur", "Arm")), names);
        // Blur is drawn with GL_TEXTURE_2D disabled by the renderer even though its OBJ group has vt;
        // only Hull and Arm are required to sample palette swatches through texture UVs.
        JsonObject hull = groupNamed(census, "Hull");
        JsonObject arm = groupNamed(census, "Arm");
        Assert.assertNotNull("Hull group present", hull);
        Assert.assertNotNull("Arm group present", arm);
        Assert.assertTrue("Hull is UV-textured", hull.get("textured").getAsBoolean());
        Assert.assertTrue("Arm is UV-textured", arm.get("textured").getAsBoolean());
    }

    private static JsonObject groupNamed(JsonObject census, String name) {
        JsonObject found = null;
        for (JsonElement element : census.getAsJsonArray("groups")) {
            JsonObject group = element.getAsJsonObject();
            if (name.equals(group.get("name").getAsString())) {
                found = group;
            }
        }
        return found;
    }

    private JsonObject captureFrame(String pngName) throws Exception {
        bot().setHudHidden(true);
        JsonObject shot = bot().screenshot(pngName);
        scenario().requireArranged("screenshot file exists: " + pngName, shot.get("exists").getAsBoolean());
        scenario().requireArranged("screenshot bytes > 0 for " + pngName, shot.get("bytes").getAsLong() > 0);
        scenario().requireArranged("screenshot used the framebuffer capture path for " + pngName,
                shot.get("framebuffer").getAsBoolean());
        Path kept = TestArtefacts.keepCopy(ARTEFACT_DIR, pngName,
                Paths.get(shot.get("path").getAsString()));
        scenario().requireArranged("kept screenshot artefact is non-empty: " + kept,
                Files.isRegularFile(kept) && Files.size(kept) > 0);
        return shot;
    }

    private static JsonArray parseArrayElement(String replyJson, String field) {
        JsonObject obj = new JsonParser().parse(replyJson).getAsJsonObject();
        return obj.getAsJsonArray(field);
    }
}
