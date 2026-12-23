package dev.stannismod.stellurgy.test.client;

import com.github.stannismod.forge.testing.TestArtefacts;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * NEW-GROUP: pins the space elevator's single shared four-group OBJ across both renderers that load
 * it (the controller TESR for Anchor/Tether readiness and the capsule entity renderer for Capsule
 * and its motion-gated Door hatch) on one shared client boot, because no other client group owns
 * either of these two renderers.
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class SpaceElevatorModelCaptureGroupTest extends AbstractSharedClientTest {

    @Override
    protected String subsystem() {
        return "spaceelevator-model";
    }

    @Override
    protected boolean clientNeedsFramebuffer() {
        return true;
    }

    @Test
    @Pins("INV-CLR-39")
    @RedWitness(
            member = "RendererSpaceElevator#render",
            at = "if (!multiBlockTile.canRender())",
            replacedBy = "if (Boolean.FALSE)",
            fails = "unready space elevator draws zero model submissions",
            on = "2026-12-23")
    @RedWitness(
            member = "RenderElevatorCapsule#doRender",
            at = "if (entity.isInMotion())",
            replacedBy = "if (Boolean.TRUE)",
            fails = "still space elevator capsule draws no door",
            on = "2026-12-23")
    public void spaceElevatorModelMatchesContract() throws Exception {
        int budgetTicks = 200;
        int capId = -1;
        boolean prevHud = false;
        int prevRd = 8;
        int prevPacked = -1;

        try {
            scenario().arranging("set review window resolution, daylight, floor and space elevator fixture");
            prevRd = bot().setRenderDistance(8).get("previous").getAsInt();
            prevPacked = bot().invokeStaticInt("dev.stannismod.stellurgy.test.client.CaptureResolution",
                    "resizeTo", 1280, 720).get("returned").getAsInt();
            prevHud = bot().setHudHidden(true).get("previous").getAsBoolean();
            bot().closeScreen();

            int fovTenths = bot().invokeStaticInt("dev.stannismod.stellurgy.test.client.CaptureResolution",
                    "fovTenths").get("returned").getAsInt();
            scenario().requireArranged("client FOV stays at vanilla 70 degrees (700 tenths) with no zoom", fovTenths == 700);

            FixtureSite site = site();
            int dim = site.dim;
            scenario().requireArranged("plot sits in overworld dim 0 for MachineRenderArming windows", dim == 0);
            // halo=19 spans 44x44 per layer: height 15 is 29040 blocks, under vanilla's 32768 fill cap.
            site.requireClear(c -> arrange(c).raw(), 19, 15, "space elevator base and camera review volume");
            fillBox(dim, site.x - 18, site.y + 16, site.z - 18, site.x + 23, site.y + 25, site.z + 23,
                    "minecraft:air", "upper review air slab 1");
            fillBox(dim, site.x - 18, site.y + 26, site.z - 18, site.x + 23, site.y + 35, site.z + 23,
                    "minecraft:air", "upper review air slab 2");

            int cx = site.x;
            int cy = site.y + 1;
            int cz = site.z;

            // Stone floor top sits at cy (floor blocks at cy-1) so placed Anchor bottom lands flush on it.
            int fx1 = cx - 15, fx2 = cx + 19, fz1 = cz - 12, fz2 = cz + 20;
            scenario().requireArranged("main stone floor lies inside this scenario's plot", plot().containsBox(fx1, fz1, fx2, fz2));
            fillBox(dim, fx1, cy - 1, fz1, fx2, cy - 1, fz2, "minecraft:stone", "elevator main stone floor");

            // Glowstone lamps embedded flush in the floor well outside the structure footprint.
            int[][] lamps = {{cx - 12, cz - 9}, {cx + 14, cz - 9}, {cx - 12, cz + 16}, {cx + 14, cz + 16}};
            for (int i = 0; i < lamps.length; i++) {
                fillBox(dim, lamps[i][0], cy - 1, lamps[i][1], lamps[i][0], cy - 1, lamps[i][1],
                        "minecraft:glowstone", "floor light block");
            }

            // 16-block camera pad (3x3 stone at Y = cy+5, top at cy+6) and socket close-up pad.
            int pad16x = cx - 9, pad16z = cz - 7, pad16BlockY = cy + 5;
            fillPadAround(dim, pad16x, pad16BlockY, pad16z);
            scenario().requireArranged("16-block camera pad lies inside plot",
                    plot().containsBox(pad16x - 1, pad16z - 1, pad16x + 1, pad16z + 1));

            int closePadX = cx - 8, closePadZ = cz - 3, closePadBlockY = cy + 3;
            fillPadAround(dim, closePadX, closePadBlockY, closePadZ);
            scenario().requireArranged("socket close-up pad lies inside plot",
                    plot().containsBox(closePadX - 1, closePadZ - 1, closePadX + 1, closePadZ + 1));

            arrange("time set 6000");
            arrange("weather clear");

            Reply fixture = arrange("stellurgytest fixture multiblock space-elevator " + dim + " " + cx + " " + cy + " " + cz)
                    .requireOk();
            scenario().requireArranged("space elevator fixture placed controller and motor without error",
                    fixture.bool("ok") && !fixture.has("error"));

            long clientFormMark = clientEvents().mark();
            Reply formFirst = act("stellurgytest machine try-complete " + dim + " " + cx + " " + cy + " " + cz).requireOk();
            scenario().requireArranged("first try-complete forms the space elevator on the server", formFirst.bool("isComplete"));
            Reply formSecond = act("stellurgytest machine try-complete " + dim + " " + cx + " " + cy + " " + cz).requireOk();
            scenario().requireArranged("second try-complete keeps space elevator complete", formSecond.bool("isComplete"));

            String cxStr = String.valueOf(cx), cyStr = String.valueOf(cy), czStr = String.valueOf(cz);

            // Aim from the 16-block pad at the socket centre and settle camera interpolation while unarmed.
            double anchorTargetX = cx + 0.5, anchorTargetY = cy + 1.1, anchorTargetZ = cz + 5.0;
            double cam16x = pad16x + 0.5, cam16z = pad16z + 0.5, cam16y = pad16BlockY + 1.0;
            double eye16x = cam16x, eye16y = cam16y + 1.62, eye16z = cam16z;
            float yaw16 = yawToward(anchorTargetX - eye16x, anchorTargetZ - eye16z);
            float pitch16 = pitchToward(anchorTargetX - eye16x, anchorTargetY - eye16y, anchorTargetZ - eye16z);
            standOnFloorTheClientHolds(cam16x, cam16y, cam16z, yaw16, pitch16, "stand on 16-block camera pad");

            // Link client canRender == true on the TESR census before opening any armed window.
            String censusReady = clientEvents().awaitRecordWithFields(clientFormMark, "m6_elevator_tesr_census",
                    "formed client elevator tile reports canRender true in TESR census", budgetTicks,
                    "x", cxStr, "y", cyStr, "z", czStr, "canRender", "true");

            scenario().measuring("loaded spaceelevator model groups, draw formats and face budgets in game");
            JsonObject censusJson = new JsonParser().parse(censusReady).getAsJsonObject();
            assertEquals("in-game TESR census holds exactly four loaded model groups", 4L,
                    (long) Events.number(censusReady, "groupCount"));
            assertEquals("every loaded model group uses POSITION_TEX_NORMAL textured format", 0L,
                    (long) Events.number(censusReady, "untextured"));
            JsonArray loadedGroups = censusJson.getAsJsonArray("groups");
            assertTrue("loaded census groups array is present and has four entries", loadedGroups != null && loadedGroups.size() == 4);
            Set<String> names = new TreeSet<>();
            long totalFaces = 0L;
            for (int i = 0; i < loadedGroups.size(); i++) {
                JsonElement el = loadedGroups.get(i);
                JsonObject entry = el.getAsJsonObject();
                String name = entry.get("name").getAsString();
                int faces = entry.get("faces").getAsInt();
                boolean textured = entry.get("textured").getAsBoolean();
                names.add(name);
                totalFaces += faces;
                assertTrue("loaded group " + name + " uses textured drawMode", textured);
                int expectedFaces = -1;
                if ("Anchor".equals(name)) {
                    expectedFaces = 604;
                } else if ("Tether".equals(name)) {
                    expectedFaces = 116;
                } else if ("Capsule".equals(name)) {
                    expectedFaces = 376;
                } else if ("Door".equals(name)) {
                    expectedFaces = 84;
                }
                assertTrue("loaded group name is one of Anchor, Tether, Capsule, Door: " + name, expectedFaces > 0);
                assertEquals("loaded group " + name + " face count matches exported mesh", expectedFaces, faces);
            }
            Set<String> expectedNames = new TreeSet<>();
            expectedNames.add("Anchor");
            expectedNames.add("Tether");
            expectedNames.add("Capsule");
            expectedNames.add("Door");
            assertEquals("loaded OBJ group name set is exactly Anchor, Tether, Capsule, Door", expectedNames, names);
            assertEquals("loaded model total face count equals exported 1180 triangles", 1180L, totalFaces);
            String tetherConnectedState = Events.text(censusReady, "tetherConnected");
            String onStationState = Events.text(censusReady, "onSpaceStation");
            scenario().record("clientTetherConnected", tetherConnectedState);
            scenario().record("clientOnSpaceStation", onStationState);
            scenario().requireArranged("census ran on unlinked planet dim 0 controller as designed",
                    "false".equals(tetherConnectedState) && "false".equals(onStationState));

            scenario().asserting("canRender gate governs TESR model submissions via one-render armed windows");
            // Window 1: armed ready = 1 -> ready true, Anchor drawn once (unlinked tether draws nothing).
            long w1Mark = clientEvents().mark();
            int h1 = bot().invokeStaticInt("dev.stannismod.stellurgy.test.trace.MachineRenderArming",
                    "open", cx, cy, cz, 1).get("returned").getAsInt();
            try {
                String readyFrame = clientEvents().awaitRecordWithFields(w1Mark, "machine_render_snapshot",
                        "armed ready=1 space elevator render snapshot", budgetTicks, "handle", String.valueOf(h1));
                assertEquals("armed ready=1 window records ready field true", "true", Events.text(readyFrame, "ready"));
                assertEquals("formed ready space elevator submits Anchor once with no linked tether", 1L,
                        (long) Events.number(readyFrame, "parts"));
            } finally {
                bot().invokeStaticInt("dev.stannismod.stellurgy.test.trace.MachineRenderArming", "close", h1);
            }

            // Window 2: armed ready = 0 -> unmutated guard refuses all draws; WITNESS 1.
            long w2Mark = clientEvents().mark();
            int h2 = bot().invokeStaticInt("dev.stannismod.stellurgy.test.trace.MachineRenderArming",
                    "open", cx, cy, cz, 0).get("returned").getAsInt();
            try {
                String unreadyFrame = clientEvents().awaitRecordWithFields(w2Mark, "machine_render_snapshot",
                        "armed ready=0 space elevator render snapshot", budgetTicks, "handle", String.valueOf(h2));
                assertEquals("armed ready=0 window records canRender false during TESR call", "false",
                        Events.text(unreadyFrame, "ready"));
                assertEquals("unready space elevator draws zero model submissions", 0L,
                        (long) Events.number(unreadyFrame, "parts"));
            } finally {
                bot().invokeStaticInt("dev.stannismod.stellurgy.test.trace.MachineRenderArming", "close", h2);
            }

            // Window 3: armed ready = 1 again -> positive recovery control after refusal window.
            long w3Mark = clientEvents().mark();
            int h3 = bot().invokeStaticInt("dev.stannismod.stellurgy.test.trace.MachineRenderArming",
                    "open", cx, cy, cz, 1).get("returned").getAsInt();
            try {
                String restoredFrame = clientEvents().awaitRecordWithFields(w3Mark, "machine_render_snapshot",
                        "armed restored ready=1 space elevator render snapshot", budgetTicks, "handle", String.valueOf(h3));
                assertEquals("restored ready=1 window records ready true again", "true", Events.text(restoredFrame, "ready"));
                assertTrue("restored ready space elevator submits Anchor again", Events.number(restoredFrame, "parts") > 0.0);
            } finally {
                bot().invokeStaticInt("dev.stannismod.stellurgy.test.trace.MachineRenderArming", "close", h3);
            }

            scenario().measuring("capture formed Anchor at 16-block review distance and socket close-up");
            bot().setHudHidden(true);
            long anchor16Mark = clientEvents().mark();
            JsonObject shot16 = bot().screenshot("m6_anchor_16block");
            String kept16 = keepShot(shot16, "16-block Anchor review capture", "m6_anchor_16block.png");
            assertFalse("16-block Anchor screenshot window contains a canRender=true TESR pass for this controller",
                    Events.recordsWhereAll(clientEvents().since(anchor16Mark, "m6_elevator_tesr_census"),
                            "x", cxStr, "y", cyStr, "z", czStr, "canRender", "true").isEmpty());
            double dist16 = Math.hypot(Math.hypot(anchorTargetX - eye16x, anchorTargetY - eye16y), anchorTargetZ - eye16z);
            scenario().record("anchor16blockEyeToTargetDistance", dist16);
            scenario().record("anchor16blockKeptPng", kept16);

            double closeTargetX = cx + 0.5, closeTargetY = cy + 1.45, closeTargetZ = cz + 5.2;
            double camCloseX = closePadX + 0.5, camCloseZ = closePadZ + 0.5, camCloseY = closePadBlockY + 1.0;
            float yawClose = yawToward(closeTargetX - camCloseX, closeTargetZ - camCloseZ);
            float pitchClose = pitchToward(closeTargetX - camCloseX, closeTargetY - (camCloseY + 1.62), closeTargetZ - camCloseZ);
            standOnFloorTheClientHolds(camCloseX, camCloseY, camCloseZ, yawClose, pitchClose, "stand on socket close-up pad");
            bot().setHudHidden(true);
            long closeShotMark = clientEvents().mark();
            JsonObject shotClose = bot().screenshot("m6_anchor_socket_close");
            String keptClose = keepShot(shotClose, "socket close-up capture", "m6_anchor_socket_close.png");
            assertFalse("socket close-up screenshot window contains a canRender=true TESR pass",
                    Events.recordsWhereAll(clientEvents().since(closeShotMark, "m6_elevator_tesr_census"),
                            "x", cxStr, "y", cyStr, "z", czStr, "canRender", "true").isEmpty());
            scenario().record("anchorSocketCloseKeptPng", keptClose);

            // Capsule fixture on its own pad east of the structure, well clear of Tether and TESR sight lines.
            scenario().arranging("spawn real capsule entity on clear stone pad and stage still vs motion states");
            int ex = cx + 20, ey = cy + 3, ez = cz + 6;
            fillBox(dim, ex - 3, ey - 1, ez - 3, ex + 3, ey - 1, ez + 3, "minecraft:stone", "capsule stone pad");

            int stillPadX = ex - 9, stillPadZ = ez + 6, stillPadBlockY = ey;
            fillPadAround(dim, stillPadX, stillPadBlockY, stillPadZ);
            int movePadX = ex - 13, movePadZ = ez + 10, movePadBlockY = ey + 1;
            fillPadAround(dim, movePadX, movePadBlockY, movePadZ);
            scenario().requireArranged("all capsule camera pads and capsule pad stay inside plot",
                    plot().containsBox(stillPadX - 1, stillPadZ - 1, stillPadX + 1, stillPadZ + 1)
                            && plot().containsBox(movePadX - 1, movePadZ - 1, movePadX + 1, movePadZ + 1)
                            && plot().containsBox(ex - 3, ez - 3, ex + 3, ez + 3));

            Reply spawn = arrange("stellurgytest entity spawn " + dim + " " + ex + " " + ey + " " + ez
                    + " stellurgy:stellurgyspaceelevatorcapsule").requireOk();
            scenario().requireArranged("capsule entity spawned on pad", spawn.bool("spawned") && !spawn.has("error"));
            capId = spawn.integer("entityId");
            arrange("stellurgytest entity capsule-set-motion " + dim + " " + capId + " 0").requireOk();
            String capIdStr = String.valueOf(capId);

            // Still capsule: camera on SW side so -X Door face and +Z dock spine both face the lens.
            double stillCamX = stillPadX + 0.5, stillCamZ = stillPadZ + 0.5, stillCamY = stillPadBlockY + 1.0;
            double stillTargetX = ex, stillTargetY = ey + 1.8, stillTargetZ = ez;
            float yawStill = yawToward(stillTargetX - stillCamX, stillTargetZ - stillCamZ);
            float pitchStill = pitchToward(stillTargetX - stillCamX, stillTargetY - (stillCamY + 1.62), stillTargetZ - stillCamZ);
            standOnFloorTheClientHolds(stillCamX, stillCamY, stillCamZ, yawStill, pitchStill, "stand on still-capsule camera pad");

            long stillMark = clientEvents().mark();
            String stillRender = clientEvents().awaitRecordWithFields(stillMark, "m6_capsule_render",
                    "client renderer draws capsule with inMotion false", budgetTicks,
                    "entityId", capIdStr, "inMotion", "false");
            Reply stateStill = read("stellurgytest entity capsule-state " + dim + " " + capId);
            scenario().requireArranged("server capsule-state agrees capsule is not in motion",
                    !stateStill.has("error") && !stateStill.bool("isInMotion"));

            bot().setHudHidden(true);
            long stillShotMark = clientEvents().mark();
            JsonObject shotStill = bot().screenshot("m6_capsule_still");
            String keptStill = keepShot(shotStill, "still capsule capture", "m6_capsule_still.png");
            assertFalse("still screenshot window rendered this capsule entity at least once",
                    Events.recordsWhereAll(clientEvents().since(stillShotMark, "m6_capsule_render"),
                            "entityId", capIdStr, "inMotion", "false").isEmpty());
            scenario().record("capsuleStillPosY", Events.number(stillRender, "py"));
            scenario().record("capsuleStillKeptPng", keptStill);

            scenario().asserting("Capsule Door group draws only while entity.isInMotion() is true");
            // WITNESS 2: unmutated Door branch is skipped when motion is 0; Boolean.TRUE draws it.
            assertEquals("still space elevator capsule draws no door", 0L,
                    (long) Events.countRecords(clientEvents().since(stillMark, "m6_capsule_door_drawn"), "entityId", capIdStr));

            // Moving capsule: pre-place and settle camera aimed above spawn before setting motion=1.
            double moveCamX = movePadX + 0.5, moveCamZ = movePadZ + 0.5, moveCamY = movePadBlockY + 1.0;
            double moveTargetX = ex, moveTargetY = ey + 8.0, moveTargetZ = ez;
            float yawMove = yawToward(moveTargetX - moveCamX, moveTargetZ - moveCamZ);
            float pitchMove = pitchToward(moveTargetX - moveCamX, moveTargetY - (moveCamY + 1.62), moveTargetZ - moveCamZ);
            standOnFloorTheClientHolds(moveCamX, moveCamY, moveCamZ, yawMove, pitchMove, "stand on moving-capsule camera pad");

            long moveMark = clientEvents().mark();
            arrange("stellurgytest entity capsule-set-motion " + dim + " " + capId + " 1").requireOk();
            try {
                String doorDraw = clientEvents().awaitRecordWithFields(moveMark, "m6_capsule_door_drawn",
                        "moving client capsule draws Door group", budgetTicks, "entityId", capIdStr);
                String movingRender = clientEvents().awaitRecordWithFields(moveMark, "m6_capsule_render",
                        "moving client capsule renderer reports inMotion true", budgetTicks,
                        "entityId", capIdStr, "inMotion", "true");
                Reply stateMove = read("stellurgytest entity capsule-state " + dim + " " + capId);
                assertTrue("server capsule-state reports isInMotion true during climb window",
                        !stateMove.has("error") && stateMove.bool("isInMotion"));

                bot().setHudHidden(true);
                long moveShotMark = clientEvents().mark();
                JsonObject shotMove = bot().screenshot("m6_capsule_moving");
                String keptMove = keepShot(shotMove, "moving capsule capture", "m6_capsule_moving.png");
                assertTrue("moving screenshot window contains frames that drew this capsule's Door group",
                        Events.countRecords(clientEvents().since(moveShotMark, "m6_capsule_door_drawn"), "entityId", capIdStr) >= 1);
                assertTrue("moving screenshot window contains m6_capsule_render records for this capsule",
                        Events.countRecords(clientEvents().since(moveShotMark, "m6_capsule_render"), "entityId", capIdStr) >= 1);
                scenario().record("capsuleDoorDrawPosY", Events.number(doorDraw, "py"));
                scenario().record("capsuleMovingShotRenderPosY", Events.number(movingRender, "py"));
                scenario().record("capsuleMovingKeptPng", keptMove);
            } finally {
                arrange("stellurgytest entity capsule-set-motion " + dim + " " + capId + " 0");
            }
        } finally {
            try {
                if (capId > 0) {
                    arrange("stellurgytest entity capsule-set-motion 0 " + capId + " 0");
                    arrange("stellurgytest entity remove 0 " + capId);
                }
            } finally {
                bot().setHudHidden(prevHud);
                bot().setRenderDistance(prevRd);
                if (prevPacked > 0) {
                    bot().invokeStaticInt("dev.stannismod.stellurgy.test.client.CaptureResolution",
                            "resizeTo", prevPacked / 100000, prevPacked % 100000);
                }
                bot().closeScreen();
            }
        }
    }

    private static float yawToward(double dx, double dz) {
        return (float) Math.toDegrees(Math.atan2(-dx, dz));
    }

    private static float pitchToward(double dx, double dy, double dz) {
        return (float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)));
    }

    private void fillPadAround(int dim, int bx, int blockY, int bz) throws Exception {
        fillBox(dim, bx - 1, blockY, bz - 1, bx + 1, blockY, bz + 1, "minecraft:stone", "3x3 camera pad");
    }

    private void fillBox(int dim, int x1, int y1, int z1, int x2, int y2, int z2, String block, String what)
            throws Exception {
        Reply reply = arrange("stellurgytest fill " + dim + " " + x1 + " " + y1 + " " + z1 + " "
                + x2 + " " + y2 + " " + z2 + " " + block).requireOk();
        scenario().requireArranged(what + " fill succeeded", !reply.has("error"));
    }

    private static String keepShot(JsonObject shot, String label, String artefactName) throws Exception {
        assertTrue(label + " reports ok", shot.has("ok") && shot.get("ok").getAsBoolean());
        assertTrue(label + " file exists", shot.get("exists").getAsBoolean());
        assertTrue(label + " file is non-empty", shot.get("bytes").getAsLong() > 0L);
        assertTrue(label + " captured through framebuffer", shot.get("framebuffer").getAsBoolean());
        assertEquals(label + " width is 1280", 1280L, shot.get("width").getAsLong());
        assertEquals(label + " height is 720", 720L, shot.get("height").getAsLong());
        Path written = Paths.get(shot.get("path").getAsString());
        assertTrue(label + " written PNG exists on disk", Files.exists(written) && Files.size(written) > 0L);
        Path kept = TestArtefacts.keepCopy("m6ingame", artefactName, written);
        return kept.toAbsolutePath().toString();
    }
}
