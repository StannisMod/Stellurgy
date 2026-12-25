package dev.stannismod.stellurgy.test.client;

import com.github.stannismod.forge.testing.TestArtefacts;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.Plot;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Wait;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * NEW-GROUP: pins INV-CLR-41 for the orbital laser drill's formed TESR asset on one shared
 * mechanics client boot: the loaded OBJ's exact three swatch-textured groups, uniform per-face
 * swatch UV sampling, whole-model single renderAll draw while client canRender is true, no draw
 * while canRender is false, and focal emitter geometry centred on and clearing the code-drawn
 * beam's exit column. What this group does NOT see: the running red-orange code beam is never
 * drawn live here (isRunning requires WorldProviderSpace and a SpaceObject at the controller,
 * outside dimension 0), so beam emergence through the bore is pinned geometrically on the loaded
 * model rather than from running pixels; the machine is formed through the try-complete probe
 * entry rather than a player's click; ticket allocation and drilling output are out of scope.
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class OrbitalLaserDrillModelCaptureGroupTest extends AbstractSharedClientTest {

    private static final String CENSUS_TYPE = "m8_orbital_drill_model_census";
    private static final String ARMING_CLASS = "dev.stannismod.stellurgy.test.trace.MachineRenderArming";
    private static final String RES_CLASS = "dev.stannismod.stellurgy.test.client.CaptureResolution";
    private static final String UNREADY_FAILS = "orglaser_unready_parts_nonzero";
    private static final String ARTEFACT_FOLDER = "orbital_laser_drill_model";
    private static final int LINK_TICKS = 200;
    private static final int SETTLE_TICKS = 3;

    @Override protected String subsystem() { return "orbital-laser-drill-model"; }

    @Override protected boolean clientNeedsFramebuffer() { return true; }

    @Pins("INV-CLR-41")
    @RedWitness(member = "RenderOrbitalLaserDrill#render", at = "if (!multiBlockTile.canRender())",
            replacedBy = "if (Boolean.FALSE)", fails = "orglaser_unready_parts_nonzero", on = "2026-12-23")
    @Test public void orbitalLaserDrillModelMatchesContract() throws Exception {
        Plot plot = plot();
        int cx = plot.originX + plot.size / 2;
        int cy = site().y;
        int cz = plot.originZ + plot.size / 2;
        scenario().arranging("clear open air and lay a stone floor and two camera terraces inside the scenario plot");
        scenario().describeOnFailureWith("stellurgytest machine info 0 " + cx + " " + cy + " " + cz,
                "stellurgytest machine drill-info 0 " + cx + " " + cy + " " + cz);
        scenario().requireArranged("orbital drill model scenario must run in dimension 0", plot.dim == 0);

        int clearX0 = cx - 14, clearX1 = cx + 22, clearZ0 = cz - 12, clearZ1 = cz + 16;
        scenario().requireArranged("camera clearing and floor volume must lie inside the scenario plot",
                plot.containsBox(clearX0, clearZ0, clearX1, clearZ1));
        Reply air = arrange("stellurgytest fill 0 " + clearX0 + " " + cy + " " + clearZ0 + " "
                + clearX1 + " " + (cy + 12) + " " + clearZ1 + " minecraft:air");
        air.requireOk("clear open air above the drill platform");
        Reply floor = arrange("stellurgytest fill 0 " + clearX0 + " " + (cy - 1) + " " + clearZ0 + " "
                + clearX1 + " " + (cy - 1) + " " + clearZ1 + " minecraft:stone");
        floor.requireOk("stone floor at platform underside height");
        // Glowstone strips flush in the floor plane ONLY under and immediately around the machine
        // (never above y = cy - 1, so they never occlude the machine) light it by block light without
        // touching the world's cosmic clock, while surrounding floor stays plain neutral stone.
        for (int lz = cz - 4; lz <= cz + 10; lz += 2) {
            arrange("stellurgytest fill 0 " + (cx - 11) + " " + (cy - 1) + " " + lz + " "
                    + (cx + 5) + " " + (cy - 1) + " " + lz + " minecraft:glowstone").requireOk("flush floor light strip");
        }
        for (int lx = cx - 11; lx <= cx + 5; lx += 4) {
            arrange("stellurgytest fill 0 " + lx + " " + (cy - 1) + " " + (cz - 4) + " "
                    + lx + " " + (cy - 1) + " " + (cz + 10) + " minecraft:glowstone").requireOk("flush floor light strip");
        }

        long formationMark = clientEvents().mark();
        Reply built = arrange("stellurgytest fixture multiblock orbital-laser-drill 0 " + cx + " " + cy + " " + cz);
        built.requireOk("the orbital laser drill structure must be placed");
        scenario().requireArranged("generic structure fixture must resolve every non-null cell: " + built.raw(),
                built.integer("unresolved") == 0);
        int[] controller = built.intArray("controllerPos");
        scenario().requireArranged("fixture controller must sit at the requested plot point",
                controller[0] == cx && controller[1] == cy && controller[2] == cz);
        int[] box = built.intArray("boundingBox");
        scenario().record("fixtureBoundingBox", box[0] + "," + box[1] + "," + box[2] + ":"
                + box[3] + "," + box[4] + "," + box[5]);
        scenario().requireArranged("fixture bounding box must match the 11x3x9 NORTH envelope around controller",
                box[0] == cx - 9 && box[1] == cy && box[2] == cz - 2
                        && box[3] == cx + 1 && box[4] == cy + 2 && box[5] == cz + 6);

        Reply formed = act("stellurgytest machine try-complete 0 " + cx + " " + cy + " " + cz);
        formed.requireOk("try-complete must run on the placed controller");
        scenario().asserting("the placed orbital laser drill validates as complete");
        assertTrue("formed drill must report isComplete: " + formed.raw(), formed.bool("isComplete"));

        scenario().requireArranged("drill must be idle on dimension 0 for whole-model draw accounting",
                !read("stellurgytest machine drill-info 0 " + cx + " " + cy + " " + cz).bool("running"));

        scenario().measuring("observe an unarmed client render of the formed machine before arming windows");
        String unarmedCensus = clientEvents().awaitRecordWithFields(formationMark, CENSUS_TYPE,
                "client TESR must render the formed drill with canRender and complete true", LINK_TICKS,
                "x", String.valueOf(cx), "y", String.valueOf(cy), "z", String.valueOf(cz),
                "canRender", "true", "complete", "true", "running", "false");
        assertEquals("formed drill model loads three OBJ groups", 3L,
                (long) Events.number(unarmedCensus, "groupCount"));

        scenario().measuring("open a ready=1 arming window to count direct model submissions in one TESR call");
        long readyMark = clientEvents().mark();
        int readyHandle = bot().invokeStaticInt(ARMING_CLASS, "open", cx, cy, cz, 1).get("returned").getAsInt();
        String readyFrame;
        String armedCensus;
        try {
            readyFrame = clientEvents().awaitRecordWithFields(readyMark, "machine_render_snapshot",
                    "one armed ready render of the formed drill", LINK_TICKS,
                    "handle", String.valueOf(readyHandle));
            armedCensus = clientEvents().awaitRecordWithFields(readyMark, CENSUS_TYPE,
                    "model census from a ready render of the formed drill", LINK_TICKS,
                    "x", String.valueOf(cx), "y", String.valueOf(cy), "z", String.valueOf(cz),
                    "canRender", "true", "complete", "true");
        } finally {
            bot().invokeStaticInt(ARMING_CLASS, "close", readyHandle);
        }

        scenario().asserting("ready formed drill draws its whole UV-textured three-group model once");
        assertEquals("ready window must see canRender true: " + readyFrame,
                "true", Events.text(readyFrame, "ready"));
        assertEquals("ready window must see complete machine: " + readyFrame,
                "true", Events.text(readyFrame, "complete"));
        assertEquals("TESR must belong to the orbital laser drill tile",
                "TileOrbitalLaserDrill", Events.text(readyFrame, "tileClass"));
        assertEquals("idle ready drill must submit its model exactly once via renderAll: " + readyFrame,
                1L, (long) Events.number(readyFrame, "parts"));
        assertModelContract(armedCensus);

        int previousSizePacked;
        int previousRenderDistance;
        boolean previousHudHidden;
        JsonObject hudPrev = bot().setHudHidden(true);
        previousHudHidden = hudPrev.get("previous").getAsBoolean();
        previousRenderDistance = bot().setRenderDistance(8).get("previous").getAsInt();
        previousSizePacked = bot().invokeStaticInt(RES_CLASS, "resizeTo", 1280, 720)
                .get("returned").getAsInt();
        try {
            int fovTenths = bot().invokeStaticInt(RES_CLASS, "fovTenths").get("returned").getAsInt();
            scenario().requireArranged("client FOV setting must be the vanilla 70 deg for declared framing",
                    fovTenths == 700);

            scenario().measuring("capture formed idle 3/4, player-angle and emitter close-up views");
            // Vanilla FOV setting 70 is gluPerspective's vertical FOV (~102 deg horizontal at 16:9):
            // cameras are placed ~7-10 blocks from the machine so the body fills ~60% of frame width.
            // NORTH placement puts the emitter axis at world (cx + 0.5, *, cz + 2.5), nose at cx + 2,
            // stern toward cx - 9 and crown rim at cy + 3.56.
            captureDrillShot("m8_drill_idle_34", "m8_drill_idle_34.png",
                    cx + 7.25D, cy + 4.0D, cz + 4.0D,
                    cx - 2.0D, cy + 1.6D, cz + 2.5D, cx, cy, cz, true);
            captureDrillShot("m8_drill_player_angle", "m8_drill_player_angle.png",
                    cx + 7.5D, cy, cz + 4.5D,
                    cx - 3.0D, cy + 1.6D, cz + 2.2D, cx, cy, cz, false);
            captureDrillShot("m8_drill_emitter_closeup", "m8_drill_emitter_closeup.png",
                    cx + 3.25D, cy + 3.0D, cz + 2.5D,
                    cx + 0.5D, cy + 2.75D, cz + 2.5D, cx, cy, cz, true);
        } finally {
            bot().invokeStaticInt(RES_CLASS, "resizeTo",
                    previousSizePacked / 100000, previousSizePacked % 100000);
            bot().setRenderDistance(previousRenderDistance);
            bot().setHudHidden(previousHudHidden);
        }

        scenario().measuring("open a ready=0 arming window on the same formed client tile");
        long unreadyMark = clientEvents().mark();
        int unreadyHandle = bot().invokeStaticInt(ARMING_CLASS, "open", cx, cy, cz, 0).get("returned").getAsInt();
        String unreadyFrame;
        try {
            unreadyFrame = clientEvents().awaitRecordWithFields(unreadyMark, "machine_render_snapshot",
                    "one armed unready render of the formed drill", LINK_TICKS,
                    "handle", String.valueOf(unreadyHandle));
        } finally {
            bot().invokeStaticInt(ARMING_CLASS, "close", unreadyHandle);
        }
        scenario().asserting("when canRender is false the renderer draws no model parts");
        assertEquals("unready window must see canRender false: " + unreadyFrame,
                "false", Events.text(unreadyFrame, "ready"));
        assertEquals(UNREADY_FAILS + ": unready orbital drill must draw zero model parts: " + unreadyFrame,
                0L, (long) Events.number(unreadyFrame, "parts"));

        scenario().measuring("re-open a ready=1 window to prove the unready override was restored");
        long restoredMark = clientEvents().mark();
        int restoredHandle = bot().invokeStaticInt(ARMING_CLASS, "open", cx, cy, cz, 1).get("returned").getAsInt();
        String restoredFrame;
        try {
            restoredFrame = clientEvents().awaitRecordWithFields(restoredMark, "machine_render_snapshot",
                    "one restored ready render after the unready window", LINK_TICKS,
                    "handle", String.valueOf(restoredHandle));
        } finally {
            bot().invokeStaticInt(ARMING_CLASS, "close", restoredHandle);
        }
        scenario().asserting("restored readiness draws the whole model again");
        assertEquals("restored window must see canRender true again: " + restoredFrame,
                "true", Events.text(restoredFrame, "ready"));
        assertEquals("restored ready window must draw renderAll once again",
                1L, (long) Events.number(restoredFrame, "parts"));
    }

    private void assertModelContract(String censusRecord) {
        JsonObject c = new JsonParser().parse(censusRecord).getAsJsonObject();
        assertEquals("loaded OBJ must have exactly three groups", 3, c.get("groupCount").getAsInt());
        assertEquals("no group may use an untextured vertex format", 0, c.get("untextured").getAsInt());
        assertEquals("all groups draw triangles", 0, c.get("nonTri").getAsInt());
        assertEquals("every triangle face carries three texture coordinates",
                0, c.get("untexFaces").getAsInt());
        assertTrue("each face samples one flat swatch point, not a patterned texture span (max span "
                + c.get("maxUvSpan").getAsDouble() + ")", c.get("maxUvSpan").getAsDouble() < 0.01D);

        Set<String> expected = new HashSet<>(Arrays.asList("EmitterCore", "GimbalRing", "ChassisHull"));
        Set<String> seen = new HashSet<>();
        for (JsonElement el : c.getAsJsonArray("groups")) {
            JsonObject g = el.getAsJsonObject();
            seen.add(g.get("name").getAsString());
            assertTrue("every authored group must be non-empty: " + g, g.get("faces").getAsInt() > 0);
            assertTrue("every authored group must use POSITION_TEX_NORMAL: " + g,
                    g.get("textured").getAsBoolean());
        }
        assertEquals("drawn model group names must equal the authored set", expected, seen);

        assertEquals("one focal emitter group", 1, c.get("coreGroups").getAsInt());
        assertEquals("focal emitter horizontal centre X must sit on the beam exit column x=-0.5",
                -0.5D, c.get("coreCenterX").getAsDouble(), 0.01D);
        assertEquals("focal emitter horizontal centre Z must sit on the beam exit column z=-4.5",
                -4.5D, c.get("coreCenterZ").getAsDouble(), 0.01D);
        assertTrue("every model vertex must clear the code laser ring radius 0.40 (min radial distance "
                        + c.get("minBeamAxisDist").getAsDouble() + ")",
                c.get("minBeamAxisDist").getAsDouble() > 0.40D);
        assertTrue("model floor-flush base must rest on the y=0 exit plane with nothing hanging below it",
                Math.abs(c.get("modelMinY").getAsDouble()) < 0.001D);
    }

    @Wait(shape = Wait.Shape.STIMULUS, at = "advanceServerAndClient(SETTLE_TICKS);",
            why = "vanilla interpolates camera position and rotation from prev-tick fields that setLook and "
                    + "standOnFloorTheClientHolds do not publish as a record; three standing ticks advance "
                    + "prev fields to the settled look before the framebuffer capture")
    private void captureDrillShot(String shotName, String pngName,
                                  double footX, double footY, double footZ,
                                  double targetX, double targetY, double targetZ,
                                  int cx, int cy, int cz, boolean withTerrace) throws Exception {
        int padBlockY = (int) Math.floor(footY) - 1;
        int padX0 = (int) Math.floor(footX);
        int padZ0 = (int) Math.floor(footZ) - 2;
        if (withTerrace) {
            scenario().requireArranged(shotName + " temporary terrace must lie inside plot",
                    plot().containsBox(padX0, padZ0, padX0 + 5, padZ0 + 4));
            arrange("stellurgytest fill 0 " + padX0 + " " + padBlockY + " " + padZ0 + " "
                    + (padX0 + 5) + " " + padBlockY + " " + (padZ0 + 4) + " minecraft:stone")
                    .requireOk("build single-shot camera terrace extending away from machine");
        }
        try {
            double yaw0 = Math.toDegrees(Math.atan2(-(targetX - footX), targetZ - footZ));
            double pitch0 = -Math.toDegrees(Math.atan2(targetY - (footY + 1.62D),
                    Math.hypot(targetX - footX, targetZ - footZ)));
            standOnFloorTheClientHolds(footX, footY, footZ, (float) yaw0, (float) pitch0,
                    shotName + " standing floor held by client");

            JsonObject placed = bot().reportState();
            double eyeX = placed.get("playerX").getAsDouble();
            double eyeY = placed.get("playerY").getAsDouble() + placed.get("playerEyeHeightBlocks").getAsDouble();
            double eyeZ = placed.get("playerZ").getAsDouble();
            double yaw = Math.toDegrees(Math.atan2(-(targetX - eyeX), targetZ - eyeZ));
            double pitch = -Math.toDegrees(Math.atan2(targetY - eyeY, Math.hypot(targetX - eyeX, targetZ - eyeZ)));
            bot().setLook((float) yaw, (float) pitch);

            long shotMark = clientEvents().mark();
            advanceServerAndClient(SETTLE_TICKS);

            JsonObject settled = bot().reportState();
            double sx = settled.get("playerX").getAsDouble();
            double sy = settled.get("playerY").getAsDouble();
            double sz = settled.get("playerZ").getAsDouble();
            scenario().requireArranged(shotName + " player must stay inside plot on the intended floor: " + settled,
                    plot().contains(sx, sz) && Math.abs(sy - footY) < 0.05D
                            && Math.abs(wrapDegrees(settled.get("playerYaw").getAsDouble() - yaw)) < 1.0D
                            && Math.abs(settled.get("playerPitch").getAsDouble() - pitch) < 1.0D);

            // The isGlobalRenderer TESR is frustum-culled by getRenderBoundingBox (pos +/- 5 XZ): prove that
            // box reaches into the camera's horizontal view cone (nearest point of a convex box inside the
            // cone is a sufficient intersection witness, and an eye inside the box always intersects).
            double nearX = Math.max(cx - 5, Math.min(cx + 5, sx));
            double nearZ = Math.max(cz - 5, Math.min(cz + 5, sz));
            boolean eyeInsideBox = sx >= cx - 5 && sx <= cx + 5 && sz >= cz - 5 && sz <= cz + 5;
            double nearYaw = Math.toDegrees(Math.atan2(-(nearX - sx), nearZ - sz));
            scenario().requireArranged(shotName + " renderer bounding box must lie in camera frustum",
                    eyeInsideBox || Math.abs(wrapDegrees(nearYaw - yaw)) < 30.0D);

            bot().setHudHidden(true);
            JsonObject shot = bot().screenshot(shotName);
            clientEvents().awaitRecordWithFields(shotMark, CENSUS_TYPE,
                    shotName + " must have rendered the formed drill TESR in the captured window", LINK_TICKS,
                    "x", String.valueOf(cx), "y", String.valueOf(cy), "z", String.valueOf(cz),
                    "canRender", "true", "complete", "true");

            scenario().requireArranged(shotName + " screenshot instrument must return a real 1280x720 FBO frame: "
                            + shot, shot != null && shot.has("exists") && shot.get("exists").getAsBoolean()
                            && shot.has("bytes") && shot.get("bytes").getAsLong() > 0L
                            && shot.has("framebuffer") && shot.get("framebuffer").getAsBoolean()
                            && shot.has("width") && shot.get("width").getAsInt() == 1280
                            && shot.has("height") && shot.get("height").getAsInt() == 720);
            Path kept = TestArtefacts.keepCopy(ARTEFACT_FOLDER, pngName,
                    Paths.get(shot.get("path").getAsString()));
            scenario().record(pngName, kept.toString());
        } finally {
            if (withTerrace) {
                arrange("stellurgytest fill 0 " + padX0 + " " + padBlockY + " " + padZ0 + " "
                        + (padX0 + 5) + " " + padBlockY + " " + (padZ0 + 4) + " minecraft:air");
            }
        }
    }

    private static double wrapDegrees(double d) {
        double r = d % 360.0D;
        if (r > 180.0D) {
            r -= 360.0D;
        }
        if (r < -180.0D) {
            r += 360.0D;
        }
        return r;
    }
}
