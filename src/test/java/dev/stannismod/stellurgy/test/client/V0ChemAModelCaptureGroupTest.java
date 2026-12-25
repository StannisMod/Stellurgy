package dev.stannismod.stellurgy.test.client;

import com.github.stannismod.forge.testing.TestArtefacts;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.Plot;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Assert;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * V0 chemistry-A model render contracts on the shared real client: electrolyser
 * (INV-CLR-33) and centrifuge (INV-CLR-34), including the centrifuge's Hull/Cylinder
 * groups and powered-rotation law.
 *
 * <p>NEW-GROUP: V0 chemistry-A multiblock TESRs as a real client draws them — loaded OBJ
 * group census, canRender gating, active electrolyser arc submission and centrifuge
 * cylinder rotation on a real running recipe, plus in-game framebuffer evidence.</p>
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class V0ChemAModelCaptureGroupTest extends AbstractSharedClientTest {

    private static final String ARMING = "dev.stannismod.stellurgy.test.trace.MachineRenderArming";
    private static final String CENSUS = "m3_chem_a_model_census";
    private static final String SNAPSHOT = "machine_render_snapshot";
    private static final int BUDGET_TICKS = 200;

    @Override
    protected String subsystem() {
        return "v0-chem-a-models";
    }

    @Override
    protected boolean clientNeedsFramebuffer() {
        return true;
    }

    @Pins("INV-CLR-33")
    @RedWitness(member = "dev.stannismod.stellurgy.client.render.multiblocks.RendererElectrolyser#render",
            at = "if (!multiBlockTile.canRender())", replacedBy = "if (Boolean.FALSE)",
            fails = "INV33 unready electrolyser draws nothing", on = "2026-12-23")
    @RedWitness(member = "dev.stannismod.stellurgy.client.render.multiblocks.RendererElectrolyser#render",
            at = "if (multiBlockTile.isRunning())", replacedBy = "if (Boolean.TRUE)",
            fails = "INV33 idle electrolyser draws no arc", on = "2026-12-23")
    @Test
    public void electrolyserModelMatchesContract() throws Exception {
        Plot plot = plot();
        int ax = plot.x(22), ay = 150, az = plot.z(28);
        int floorY = ay - 1;
        JsonObject report = new JsonObject();
        int prevRd = bot().setRenderDistance(8).get("previous").getAsInt();
        boolean prevHud = bot().setHudHidden(false).get("previous").getAsBoolean();
        int prevSize = resizeToReviewSize();
        try {
            scenario().arranging("open-air stone floor, air clearance and formed NORTH electrolyser");
            layPad(plot, 4, 4, 56, 50, floorY);
            arrange("time set 6000");
            arrange("weather clear");
            JsonObject fix = fixtureMachine("electrolyser", ax, ay, az, 150.0, "electrolyser");
            standAndAim(ax + 0.5, 150.0, az - 7.5, ax + 0.5, 151.0, az + 1.0, ax, ay, az,
                    "electrolyser initial render camera");
            clientEvents().awaitRecordWithFields(clientEvents().mark(), CENSUS,
                    "electrolyser client canRender synced", BUDGET_TICKS,
                    "x", String.valueOf(ax), "y", String.valueOf(ay), "z", String.valueOf(az),
                    "canRender", "true", "complete", "true");
            report.addProperty("controller", ax + "," + ay + "," + az);
            report.addProperty("placed_model_aabb_rel_controller_north", "[-1,0,0]..[2,2,2]");

            scenario().measuring("INV-CLR-33 loaded groups and canRender-gated whole-model submission");
            String idleSnap = renderWindow(ax, ay, az, 1, "electrolyser idle ready=1 window");
            Assert.assertEquals("electrolyser idle window ready flag", "true", Events.text(idleSnap, "ready"));
            Assert.assertEquals("electrolyser idle window complete flag", "true", Events.text(idleSnap, "complete"));
            Assert.assertEquals("electrolyser tile class on snapshot", "TileElectrolyser", Events.text(idleSnap, "tileClass"));
            Assert.assertEquals("INV33 idle electrolyser draws no arc", 1L, (long) Events.number(idleSnap, "parts"));
            report.addProperty("idle_parts", (long) Events.number(idleSnap, "parts"));

            String idleCensus = censusAt(clientEvents().mark(), ax, ay, az, "electrolyser idle group census");
            assertCensusGroups(idleCensus, new String[]{
                    "Base", "Frame", "CellBath", "Electrodes", "GasHood", "FeedUnit", "ControlBox", "Plumbing"
            }, "INV33");
            report.addProperty("idle_groups", new JsonParser().parse(idleCensus)
                    .getAsJsonObject().getAsJsonArray("groups").toString());

            String unreadySnap = renderWindow(ax, ay, az, 0, "electrolyser unready ready=0 window");
            Assert.assertEquals("electrolyser unready window ready flag", "false", Events.text(unreadySnap, "ready"));
            Assert.assertEquals("electrolyser unready window complete flag", "true", Events.text(unreadySnap, "complete"));
            Assert.assertEquals("INV33 unready electrolyser draws nothing", 0L, (long) Events.number(unreadySnap, "parts"));
            report.addProperty("unready_parts", (long) Events.number(unreadySnap, "parts"));

            String restoredSnap = renderWindow(ax, ay, az, 1, "electrolyser restored ready=1 window");
            Assert.assertEquals("electrolyser restored window ready flag", "true", Events.text(restoredSnap, "ready"));
            Assert.assertEquals("electrolyser restored window parts", 1L, (long) Events.number(restoredSnap, "parts"));
            report.addProperty("restored_parts", (long) Events.number(restoredSnap, "parts"));

            scenario().measuring("in-game idle electrolyser views at gameplay distance, front and bath detail");
            standAndAim(ax + 0.5, 150.0, az - 3.2, ax + 0.5, 151.0, az + 1.0, ax, ay, az,
                    "electrolyser front idle camera");
            String idleFront = captureKept("electrolyser_idle_front");

            standAndAim(ax + 10.0, 150.0, az - 11.0, ax + 0.5, 151.0, az + 1.0, ax, ay, az,
                    "electrolyser NE 16-block idle camera");
            String idle16 = captureKept("electrolyser_idle_16b_ne");

            standAndAim(ax - 3.5, 150.0, az - 3.5, ax + 0.5, 151.0, az + 1.0, ax, ay, az,
                    "electrolyser NW 3/4 idle camera");
            String idleNw = captureKept("electrolyser_idle_34_nw");

            String idleDetailCensus = standAndAim(ax + 0.5, 150.0, az - 0.7, ax + 0.5, 151.40, az + 1.0, ax, ay, az,
                    "electrolyser bath detail idle camera");
            String idleDetail = captureKept("electrolyser_bath_detail");

            scenario().arranging("real fluid recipe, power and enabled state on electrolyser");
            JsonObject recipe = chooseFluidRecipe("TileElectrolyser");
            recordRecipe(report, "electrolyser_recipe", recipe);
            feedAndRun(fix, recipe, ax, ay, az, "electrolyser");

            scenario().measuring("INV-CLR-33 running electrolyser submits whole body plus arc draw");
            String runCensus = clientEvents().awaitRecordWithFields(clientEvents().mark(), CENSUS,
                    "electrolyser client running render", BUDGET_TICKS,
                    "x", String.valueOf(ax), "y", String.valueOf(ay), "z", String.valueOf(az),
                    "running", "true", "canRender", "true");
            Assert.assertEquals("electrolyser running census complete", "true", Events.text(runCensus, "complete"));

            String early = awaitEarlyProgressCensus(ax, ay, az, "electrolyser early progress running census");
            Assert.assertTrue("electrolyser early-progress running census found", early != null);
            standAndAim(ax + 3.8, 150.0, az - 4.2, ax + 0.5, 151.32, az + 1.0, ax, ay, az,
                    "electrolyser running window camera");
            String runSnap = renderWindow(ax, ay, az, 1, "electrolyser running ready=1 window");
            Assert.assertEquals("INV33 running electrolyser draws body and arc", 2L, (long) Events.number(runSnap, "parts"));
            report.addProperty("running_parts", (long) Events.number(runSnap, "parts"));

            scenario().measuring("in-game running electrolyser glow views and idle-to-running motion pair");
            standAndAim(ax + 0.5, 150.0, az - 0.7, ax + 0.5, 151.40, az + 1.0, ax, ay, az,
                    "electrolyser bath running camera");
            String glowCensus = clientEvents().awaitRecordWithFields(clientEvents().mark(), CENSUS,
                    "electrolyser running glow census before capture", BUDGET_TICKS,
                    "x", String.valueOf(ax), "y", String.valueOf(ay), "z", String.valueOf(az), "running", "true");
            Assert.assertEquals("electrolyser running state before motion pair B", "true",
                    Events.text(glowCensus, "running"));
            report.addProperty("motion_b_world_time", (long) Events.number(glowCensus, "worldTime"));
            report.addProperty("motion_a_world_time", (long) Events.number(idleDetailCensus, "worldTime"));
            String runDetail = captureKept("electrolyser_running_detail");

            standAndAim(ax + 10.0, 150.0, az - 11.0, ax + 0.5, 151.0, az + 1.0, ax, ay, az,
                    "electrolyser NE 16-block running camera");
            String run16 = captureKept("electrolyser_running_16b_ne");

            standAndAim(ax + 0.5, 150.0, az - 3.2, ax + 0.5, 151.0, az + 1.0, ax, ay, az,
                    "electrolyser front running camera");
            String runFront = captureKept("electrolyser_running_front");

            scenario().arranging("sibling centrifuge on the same pad running alongside electrolyser for pair view");
            int bx = plot.x(46), by = 151, bz = plot.z(28);
            JsonObject sibFix = fixtureMachine("centrifuge", bx, by, bz, 150.0, "sibling centrifuge");
            JsonObject sibRecipe = chooseFluidRecipe("TileCentrifuge");
            feedAndRun(sibFix, sibRecipe, bx, by, bz, "sibling centrifuge");
            Reply elInfo = read("stellurgytest machine info 0 " + ax + " " + ay + " " + az);
            Reply ceInfo = read("stellurgytest machine info 0 " + bx + " " + by + " " + bz);
            scenario().requireArranged("both machines still running at pair capture",
                    elInfo.bool("isRunning") && ceInfo.bool("isRunning"));

            double pairX = ((ax + 0.5) + (bx - 0.5)) * 0.5;
            double pairZ = ((az + 1.0) + (bz + 1.5)) * 0.5;
            standAndAim(plot.x(34), 150.0, plot.z(13) + 0.5, pairX, 152.0, pairZ, ax, ay, az,
                    "chemistry pair north camera");
            String pairShot = captureKept("pair_chem_a_running_from_electrolyser");

            JsonArray shots = new JsonArray();
            for (String p : new String[]{idleFront, idle16, idleNw, idleDetail, runDetail, run16, runFront, pairShot}) {
                shots.add(p);
            }
            report.add("screenshots", shots);
            report.addProperty("motion_idle_png", idleDetail);
            report.addProperty("motion_running_png", runDetail);
        } finally {
            TestArtefacts.writeText("m3_ingame", "electrolyser_model_report.json", report.toString());
            restoreSize(prevSize);
            bot().setRenderDistance(prevRd);
            bot().setHudHidden(prevHud);
        }
    }

    @Pins("INV-CLR-34")
    @RedWitness(member = "dev.stannismod.stellurgy.client.render.multiblocks.RenderCentrifuge#render",
            at = "if (!multiBlockTile.canRender())", replacedBy = "if (Boolean.FALSE)",
            fails = "INV34 unready centrifuge draws nothing", on = "2026-12-23")
    @RedWitness(member = "dev.stannismod.stellurgy.client.render.multiblocks.RenderCentrifuge#render",
            at = "if (multiBlockTile.hadPowerLastTick && multiBlockTile.isRunning())", replacedBy = "if (Boolean.FALSE)",
            fails = "INV34 running angle follows worldTime", on = "2026-12-23")
    @Test
    public void centrifugeModelMatchesContract() throws Exception {
        Plot plot = plot();
        int cx = plot.x(46), cy = 151, cz = plot.z(28);
        int floorY = cy - 2;
        JsonObject report = new JsonObject();
        int prevRd = bot().setRenderDistance(8).get("previous").getAsInt();
        boolean prevHud = bot().setHudHidden(false).get("previous").getAsBoolean();
        int prevSize = resizeToReviewSize();
        try {
            scenario().arranging("open-air stone floor, air clearance and formed NORTH centrifuge");
            layPad(plot, 4, 4, 56, 50, floorY);
            arrange("time set 6000");
            arrange("weather clear");
            JsonObject fix = fixtureMachine("centrifuge", cx, cy, cz, 150.0, "centrifuge");
            standAndAim(cx, 150.0, cz - 7.5, cx, 152.0, cz + 1.5, cx, cy, cz,
                    "centrifuge initial render camera");
            clientEvents().awaitRecordWithFields(clientEvents().mark(), CENSUS,
                    "centrifuge client canRender synced", BUDGET_TICKS,
                    "x", String.valueOf(cx), "y", String.valueOf(cy), "z", String.valueOf(cz),
                    "canRender", "true", "complete", "true");
            report.addProperty("controller", cx + "," + cy + "," + cz);
            report.addProperty("placed_model_aabb_rel_controller_north", "[-2,-1,0]..[1,3,3]");

            scenario().measuring("INV-CLR-34 exact Hull/Cylinder UV-textured groups and canRender gating");
            String idleSnap = renderWindow(cx, cy, cz, 1, "centrifuge idle ready=1 window");
            Assert.assertEquals("centrifuge idle window ready flag", "true", Events.text(idleSnap, "ready"));
            Assert.assertEquals("centrifuge idle window complete flag", "true", Events.text(idleSnap, "complete"));
            Assert.assertEquals("centrifuge tile class on snapshot", "TileCentrifuge", Events.text(idleSnap, "tileClass"));
            Assert.assertEquals("centrifuge idle window parts", 2L, (long) Events.number(idleSnap, "parts"));
            report.addProperty("idle_parts", (long) Events.number(idleSnap, "parts"));

            String idleCensus = censusAt(clientEvents().mark(), cx, cy, cz, "centrifuge idle group census");
            assertCensusGroups(idleCensus, new String[]{"Hull", "Cylinder"}, "INV34");
            report.addProperty("idle_groups", new JsonParser().parse(idleCensus)
                    .getAsJsonObject().getAsJsonArray("groups").toString());
            double idleAngle = Events.number(idleCensus, "angle");
            String idleCensus2 = censusAt(clientEvents().mark(), cx, cy, cz, "centrifuge second idle census");
            Assert.assertTrue("centrifuge idle angle stays constant",
                    Math.abs(Events.number(idleCensus2, "angle") - idleAngle) < 0.001);

            String unreadySnap = renderWindow(cx, cy, cz, 0, "centrifuge unready ready=0 window");
            Assert.assertEquals("centrifuge unready window ready flag", "false", Events.text(unreadySnap, "ready"));
            Assert.assertEquals("centrifuge unready window complete flag", "true", Events.text(unreadySnap, "complete"));
            Assert.assertEquals("INV34 unready centrifuge draws nothing", 0L, (long) Events.number(unreadySnap, "parts"));
            report.addProperty("unready_parts", (long) Events.number(unreadySnap, "parts"));

            String restoredSnap = renderWindow(cx, cy, cz, 1, "centrifuge restored ready=1 window");
            Assert.assertEquals("centrifuge restored window ready flag", "true", Events.text(restoredSnap, "ready"));
            Assert.assertEquals("centrifuge restored window parts", 2L, (long) Events.number(restoredSnap, "parts"));
            report.addProperty("restored_parts", (long) Events.number(restoredSnap, "parts"));

            scenario().measuring("in-game idle centrifuge views at gameplay distance, front and basket detail");
            standAndAim(cx - 8.0, 150.0, cz - 11.0, cx, 152.0, cz + 2.0, cx, cy, cz,
                    "centrifuge NW 16-block idle camera");
            String idle16 = captureKept("centrifuge_idle_16b_nw");

            standAndAim(cx - 0.5, 150.0, cz - 3.5, cx - 0.5, 152.0, cz + 1.5, cx, cy, cz,
                    "centrifuge front idle camera");
            String idleFront = captureKept("centrifuge_idle_front");

            standAndAim(cx, 150.0, cz - 0.5, cx, 151.80, cz + 2.0, cx, cy, cz,
                    "centrifuge basket detail idle camera");
            String idleDetail = captureKept("centrifuge_basket_idle");

            scenario().arranging("real fluid recipe, power and enabled state on centrifuge");
            JsonObject recipe = chooseFluidRecipe("TileCentrifuge");
            recordRecipe(report, "centrifuge_recipe", recipe);
            feedAndRun(fix, recipe, cx, cy, cz, "centrifuge");

            scenario().measuring("INV-CLR-34 powered running rotation law and Hull/Cylinder submission");
            String runAngleRec = clientEvents().awaitRecordWithFields(clientEvents().mark(), CENSUS,
                    "centrifuge client running powered angle render", BUDGET_TICKS,
                    "x", String.valueOf(cx), "y", String.valueOf(cy), "z", String.valueOf(cz),
                    "running", "true", "hadPower", "true", "canRender", "true");
            double angleA = Events.number(runAngleRec, "angle");
            double wtA = Events.number(runAngleRec, "worldTime");
            boolean angleFollows = !Double.isNaN(angleA) && !Double.isNaN(wtA)
                    && Math.abs(angleA - (wtA * -8.0)) < 0.01 && Math.abs(angleA - idleAngle) > 1.0;
            Assert.assertTrue("INV34 running angle follows worldTime", angleFollows);
            report.addProperty("running_angle_first", angleA);
            report.addProperty("running_world_time_first", (long) wtA);

            String early = awaitEarlyProgressCensus(cx, cy, cz, "centrifuge early progress running census");
            Assert.assertTrue("centrifuge early-progress running census found", early != null);
            standAndAim(cx, 150.0, cz - 0.5, cx, 151.80, cz + 2.0, cx, cy, cz,
                    "centrifuge running window camera");
            String runSnap = renderWindow(cx, cy, cz, 1, "centrifuge running ready=1 window");
            Assert.assertEquals("centrifuge running window parts", 2L, (long) Events.number(runSnap, "parts"));
            report.addProperty("running_parts", (long) Events.number(runSnap, "parts"));

            scenario().measuring("in-game running centrifuge views and basket rotation motion pair");
            standAndAim(cx - 8.0, 150.0, cz - 11.0, cx, 152.0, cz + 2.0, cx, cy, cz,
                    "centrifuge NW 16-block running camera");
            String run16 = captureKept("centrifuge_running_16b_nw");

            standAndAim(cx, 150.0, cz - 0.5, cx, 151.80, cz + 2.0, cx, cy, cz,
                    "centrifuge motion pair camera A");
            String runCensusA = clientEvents().awaitRecordWithFields(clientEvents().mark(), CENSUS,
                    "centrifuge running census for motion A", BUDGET_TICKS,
                    "x", String.valueOf(cx), "y", String.valueOf(cy), "z", String.valueOf(cz), "running", "true");
            double motionAngleA = Events.number(runCensusA, "angle");
            String motionA = captureKept("centrifuge_motion_a");

            final double baseAngle = motionAngleA;
            clientEvents().awaitMatchingEvery(clientEvents().mark(), CENSUS,
                    since -> hasRotatedRecord(Events.records(since), cx, cy, cz, baseAngle, 140.0),
                    "angle at least 140 deg from motion A angle", "centrifuge rotated pose link", BUDGET_TICKS, 1);
            String motionB = captureKept("centrifuge_motion_b");
            String postBCensus = censusAt(clientEvents().mark(), cx, cy, cz, "centrifuge post motion census");
            double motionAngleB = Events.number(postBCensus, "angle");
            report.addProperty("motion_angle_a", motionAngleA);
            report.addProperty("motion_angle_b_after", motionAngleB);
            Assert.assertTrue("centrifuge motion pair angles differ", Math.abs(motionAngleA - motionAngleB) > 60.0);

            scenario().arranging("sibling electrolyser on the same pad running alongside centrifuge for pair view");
            int ex = plot.x(22), ey = 150, ez = plot.z(28);
            JsonObject elFix = fixtureMachine("electrolyser", ex, ey, ez, 150.0, "sibling electrolyser");
            JsonObject elRecipe = chooseFluidRecipe("TileElectrolyser");
            feedAndRun(elFix, elRecipe, ex, ey, ez, "sibling electrolyser");
            Reply ceInfo = read("stellurgytest machine info 0 " + cx + " " + cy + " " + cz);
            Reply elInfo = read("stellurgytest machine info 0 " + ex + " " + ey + " " + ez);
            scenario().requireArranged("both machines running at pair capture",
                    ceInfo.bool("isRunning") && elInfo.bool("isRunning"));

            double pairX = ((ex + 0.5) + (cx - 0.5)) * 0.5;
            double pairZ = ((ez + 1.0) + (cz + 1.5)) * 0.5;
            standAndAim(plot.x(34), 150.0, plot.z(13) + 0.5, pairX, 152.0, pairZ, cx, cy, cz,
                    "chemistry pair north camera");
            String pairShot = captureKept("pair_chem_a_running_from_centrifuge");

            JsonArray shots = new JsonArray();
            for (String p : new String[]{idle16, idleFront, idleDetail, run16, motionA, motionB, pairShot}) {
                shots.add(p);
            }
            report.add("screenshots", shots);
            report.addProperty("motion_a_png", motionA);
            report.addProperty("motion_b_png", motionB);
            report.addProperty("idle_angle", idleAngle);
        } finally {
            TestArtefacts.writeText("m3_ingame", "centrifuge_model_report.json", report.toString());
            restoreSize(prevSize);
            bot().setRenderDistance(prevRd);
            bot().setHudHidden(prevHud);
        }
    }

    private String renderWindow(int cx, int cy, int cz, int ready, String what) throws Exception {
        long mark = clientEvents().mark();
        int handle = bot().invokeStaticInt(ARMING, "open", cx, cy, cz, ready).get("returned").getAsInt();
        String frame;
        try {
            frame = clientEvents().awaitRecordWithFields(mark, SNAPSHOT, what, BUDGET_TICKS,
                    "handle", String.valueOf(handle));
        } finally {
            bot().invokeStaticInt(ARMING, "close", handle);
        }
        return frame;
    }

    private String censusAt(long mark, int cx, int cy, int cz, String what) throws Exception {
        return clientEvents().awaitRecordWithFields(mark, CENSUS, what, BUDGET_TICKS,
                "x", String.valueOf(cx), "y", String.valueOf(cy), "z", String.valueOf(cz));
    }

    private String awaitEarlyProgressCensus(int cx, int cy, int cz, String what) throws Exception {
        String reply = clientEvents().awaitMatchingEvery(clientEvents().mark(), CENSUS,
                since -> lastEarlyProgress(Events.records(since), cx, cy, cz) != null,
                "client running census with progress <= 6 and total >= 30", what, BUDGET_TICKS, 1);
        return lastEarlyProgress(Events.records(reply), cx, cy, cz);
    }

    private static String lastEarlyProgress(List<String> records, int cx, int cy, int cz) {
        String found = null;
        for (String rec : records) {
            if (cx == (int) Events.number(rec, "x") && cy == (int) Events.number(rec, "y")
                    && cz == (int) Events.number(rec, "z")
                    && "true".equals(Events.text(rec, "running"))
                    && Events.number(rec, "progress") <= 6.0
                    && Events.number(rec, "total") >= 30.0) {
                found = rec;
            }
        }
        return found;
    }

    private static boolean hasRotatedRecord(List<String> records, int cx, int cy, int cz,
                                            double baseAngle, double minDelta) {
        for (String rec : records) {
            if (cx == (int) Events.number(rec, "x") && cy == (int) Events.number(rec, "y")
                    && cz == (int) Events.number(rec, "z")
                    && baseAngle - Events.number(rec, "angle") >= minDelta) {
                return true;
            }
        }
        return false;
    }

    private static void assertCensusGroups(String censusRecord, String[] expectedNames, String tag) {
        JsonObject obj = new JsonParser().parse(censusRecord).getAsJsonObject();
        int count = (int) Events.number(censusRecord, "groupCount");
        int untextured = (int) Events.number(censusRecord, "untextured");
        Assert.assertEquals(tag + " groupCount matches model groups", expectedNames.length, count);
        Assert.assertEquals(tag + " untextured groups count", 0, untextured);
        JsonArray groups = obj.getAsJsonArray("groups");
        Assert.assertEquals(tag + " groups array size", expectedNames.length, groups.size());
        for (String expected : expectedNames) {
            int seen = 0;
            for (JsonElement el : groups) {
                JsonObject g = el.getAsJsonObject();
                if (expected.equals(g.get("name").getAsString())) {
                    seen++;
                    Assert.assertTrue(tag + " group " + expected + " has faces", g.get("faces").getAsInt() > 0);
                    Assert.assertTrue(tag + " group " + expected + " UV-textured", g.get("textured").getAsBoolean());
                }
            }
            Assert.assertEquals(tag + " group " + expected + " occurs once", 1, seen);
        }
    }

    private void layPad(Plot plot, int minDx, int minDz, int maxDx, int maxDz, int floorY) throws Exception {
        scenario().requireArranged("floor pad dx/dz bounds inside plot",
                minDx >= 0 && maxDx < plot.size && minDz >= 0 && maxDz < plot.size);
        int x1 = plot.x(minDx), x2 = plot.x(maxDx);
        int z1 = plot.z(minDz), z2 = plot.z(maxDz);
        scenario().requireArranged("floor pad box inside plot", plot.containsBox(x1, z1, x2, z2));
        fillStoneInPlot(plot, x1, floorY, z1, x2, floorY, z2);
        arrange("stellurgytest fill 0 " + x1 + " " + (floorY + 1) + " " + z1 + " "
                + x2 + " " + (floorY + 10) + " " + z2 + " minecraft:air").requireOk();
    }

    private void fillStoneInPlot(Plot plot, int x1, int y1, int z1, int x2, int y2, int z2) throws Exception {
        int minX = Math.min(x1, x2), maxX = Math.max(x1, x2);
        int minZ = Math.min(z1, z2), maxZ = Math.max(z1, z2);
        scenario().requireArranged("stone fill inside plot bounds", plot.containsBox(minX, minZ, maxX, maxZ));
        Reply r = arrange("stellurgytest fill 0 " + x1 + " " + y1 + " " + z1 + " "
                + x2 + " " + y2 + " " + z2 + " minecraft:stone").requireOk();
        scenario().requireArranged("stone fill placed blocks", r.integer("placed") > 0);
    }

    private JsonObject fixtureMachine(String key, int cx, int cy, int cz, double standFeetY, String label)
            throws Exception {
        Reply placed = arrange("stellurgytest fixture machine " + key + " 0 " + cx + " " + cy + " " + cz).requireOk();
        int[] pos = placed.requireBlockPos("controllerPos");
        scenario().requireArranged(label + " controller at requested position and hatches resolved",
                pos[0] == cx && pos[1] == cy && pos[2] == cz && placed.integer("unresolved") == 0);
        double px = cx + 0.5, pz = cz - 3.0;
        double dz = (cz + 0.5) - pz;
        double dy = (cy + 0.5) - (standFeetY + 1.62);
        float pitch = (float) (-Math.toDegrees(Math.atan2(dy, dz)));
        standOnFloorTheClientHolds(px, standFeetY, pz, 0.0f, pitch, label + " forming player on client ground");
        bot().interactBlock(cx, cy, cz);
        return new JsonParser().parse(placed.raw()).getAsJsonObject();
    }

    private JsonObject chooseFluidRecipe(String shortName) throws Exception {
        Reply first = read("stellurgytest machine recipe-info " + shortName + " 0");
        scenario().requireArranged("recipe-info 0 available for " + shortName, !first.has("error"));
        int total = first.integer("totalRecipes");
        JsonObject chosen = null;
        for (int i = 0; i < total; i++) {
            Reply r = i == 0 ? first : read("stellurgytest machine recipe-info " + shortName + " " + i);
            if (!r.has("error")) {
                JsonObject obj = new JsonParser().parse(r.raw()).getAsJsonObject();
                JsonArray items = obj.getAsJsonArray("ingredients");
                JsonArray fluids = obj.getAsJsonArray("fluidIngredients");
                if (items != null && fluids != null && items.size() == 0 && fluids.size() == 1
                        && obj.get("time").getAsInt() >= 30 && chosen == null) {
                    chosen = obj;
                }
            }
        }
        scenario().requireArranged("fluid-only single-fluid recipe with time >= 30 found for " + shortName,
                chosen != null);
        return chosen;
    }

    private void feedAndRun(JsonObject fixture, JsonObject recipe, int cx, int cy, int cz, String label)
            throws Exception {
        JsonObject f0 = recipe.getAsJsonArray("fluidIngredients").get(0).getAsJsonObject();
        String fluid = f0.get("fluid").getAsString();
        int amount = f0.get("amount").getAsInt();
        JsonArray lin = fixture.getAsJsonArray("liquidInputPositions");
        JsonArray pwr = fixture.getAsJsonArray("powerPositions");
        scenario().requireArranged(label + " liquid input and power hatch positions reported",
                lin != null && lin.size() > 0 && pwr != null && pwr.size() > 0);
        for (int i = 0; i < lin.size(); i++) {
            JsonArray p = lin.get(i).getAsJsonArray();
            Reply inj = arrange("stellurgytest fluid inject 0 "
                    + p.get(0).getAsInt() + " " + p.get(1).getAsInt() + " " + p.get(2).getAsInt()
                    + " " + fluid + " 16000").requireOk();
            scenario().requireArranged(label + " fluid hatch accepted recipe fluid", inj.integer("filled") >= amount);
        }
        for (int i = 0; i < pwr.size(); i++) {
            JsonArray p = pwr.get(i).getAsJsonArray();
            Reply inj = arrange("stellurgytest energy inject 0 "
                    + p.get(0).getAsInt() + " " + p.get(1).getAsInt() + " " + p.get(2).getAsInt()
                    + " 10000000").requireOk();
            scenario().requireArranged(label + " power hatch stored energy", inj.integer("stored") > 0);
        }
        Reply enabled = arrange("stellurgytest machine set-enabled 0 " + cx + " " + cy + " " + cz + " true").requireOk();
        scenario().requireArranged(label + " machine enabled", enabled.bool("enabled"));
        Reply info = read("stellurgytest machine info 0 " + cx + " " + cy + " " + cz);
        scenario().requireArranged(label + " server isRunning right after recipe start", info.bool("isRunning"));
    }

    private static void recordRecipe(JsonObject report, String key, JsonObject recipe) {
        JsonObject out = new JsonObject();
        out.addProperty("recipeIndex", recipe.get("recipeIndex").getAsInt());
        out.addProperty("totalRecipes", recipe.get("totalRecipes").getAsInt());
        out.addProperty("time", recipe.get("time").getAsInt());
        out.addProperty("power", recipe.get("power").getAsInt());
        out.add("fluidIngredients", recipe.getAsJsonArray("fluidIngredients"));
        out.add("fluidOutputs", recipe.getAsJsonArray("fluidOutputs"));
        out.add("itemOutputs", recipe.getAsJsonArray("outputs"));
        report.add(key, out);
    }

    private int resizeToReviewSize() throws Exception {
        JsonObject reply = bot().invokeStaticInt(CaptureResolution.class.getName(), "resizeTo", 1280, 720);
        scenario().requireArranged("CaptureResolution.resizeTo returned packed previous size",
                reply != null && reply.has("returned"));
        int fovTenths = bot().invokeStaticInt(CaptureResolution.class.getName(), "fovTenths")
                .get("returned").getAsInt();
        scenario().requireArranged("unzoomed review FOV is 70 degrees", fovTenths == 700);
        return reply.get("returned").getAsInt();
    }

    private void restoreSize(int packedPrevSize) throws Exception {
        bot().invokeStaticInt(CaptureResolution.class.getName(), "resizeTo",
                packedPrevSize / 100000, packedPrevSize % 100000);
    }

    private String standAndAim(double px, double yFeet, double pz, double tx, double ty, double tz,
                               int cx, int cy, int cz, String what) throws Exception {
        double dx = tx - px;
        double dz = tz - pz;
        double dy = ty - (yFeet + 1.62);
        double h = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) (-Math.toDegrees(Math.atan2(dy, h)));
        standOnFloorTheClientHolds(px, yFeet, pz, yaw, pitch, what);
        bot().setLook(yaw, pitch);
        censusAt(clientEvents().mark(), cx, cy, cz, what + " settle frame one");
        return censusAt(clientEvents().mark(), cx, cy, cz, what + " settle frame two");
    }

    private String captureKept(String name) throws Exception {
        bot().setHudHidden(true);
        JsonObject shot = bot().screenshot(name);
        scenario().requireArranged("screenshot captured from framebuffer " + name,
                shot.get("exists").getAsBoolean() && shot.get("bytes").getAsLong() > 0L
                        && shot.get("framebuffer").getAsBoolean());
        Path kept = TestArtefacts.keepCopy("m3_ingame", name + ".png", Paths.get(shot.get("path").getAsString()));
        scenario().record(name + "_path", kept.toString());
        scenario().record(name + "_size", shot.get("width").getAsInt() + "x" + shot.get("height").getAsInt());
        return kept.toString();
    }
}
