package dev.stannismod.stellurgy.test.client;

import com.github.stannismod.forge.testing.TestArtefacts;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.trace.MachineRenderArming;
import dev.stannismod.stellurgy.test.trace.MetalworkingPoseArming;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;
import org.lwjgl.input.Keyboard;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * NEW-GROUP: the two V0 metalworking replacement model assets - the cutting machine's
 * {@code cuttingmachine.obj} (groups {@code Hull}, {@code Saw}) and the rolling machine's
 * {@code rollingmachine.obj} (groups {@code Hull}, {@code Roller_1}, {@code Roller_2}) - loaded by
 * their live renderers and drawn in the world. Its subjects are the live {@code WavefrontObject}
 * census each TESR holds and the model submissions each TESR issues in idle and armed running poses,
 * plus lit framebuffer captures for design review.
 *
 * <p><b>The chain.</b> The probe lays floor and light first, sets clear noon light for the captures,
 * then places the machine's physical structure north-facing. The player stands north of the
 * controller with an empty hand and presses the use key through the client's real input pipeline
 * (aimed from his own reported eye, with the crosshair's own reported block pick asserted as the
 * premise). Formation is witnessed by the client's own renderer-entry records
 * ({@code cutting_render_ready} / {@code rolling_render_ready} with {@code complete=true} and
 * {@code canRender=true}), and the positive ready draw is counted by {@link MachineRenderArming}'s
 * {@code machine_render_snapshot} submissions. Both renderers already pin INV-CLR-17's readiness
 * refusal with red witnesses in {@code LatheAnimationClientGroupTest}; this class is a model-asset
 * capture group (the shape of {@code LatheModelCaptureGroupTest}), so it adds no further red-witness
 * record and does not pin pixel colours.</p>
 *
 * <p><b>The model census and motion pairs.</b> While an armed pose window is open, each real render
 * reads the renderer's own {@code model} field through a read-only accessor and records its group
 * count, group names, {@code POSITION_TEX_NORMAL} drawMode count, per-group face counts and per-group
 * face vertex AABBs, alongside the spin angles forwarded through the real {@code glRotatef} calls and
 * the tile's progress fields after restoration. The census expectations are the declared asset
 * contract. Working-pose angles are deliberately chosen AWAY from the meshes' rotational symmetry
 * periods (30 deg 12-tooth saw rim with 12 deg steps, 90 deg key-bar ring for the rollers), and
 * paired idle/working captures are shot from ONE unmoved camera so a reader sees motion without a
 * camera-change confound. Each machine is also captured from a 16-block-distance view (eye-to-target
 * distance asserted inside 16 +/- 0.3 blocks, HUD hidden before every capture, FBO capture verified,
 * render distance raised to 8 chunks for the sky pass and restored at scenario end).</p>
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class V0MetalworkingModelCaptureGroupTest extends AbstractSharedClientTest {

    /** Round trips for a formation packet or a drawn frame. */
    private static final int LINK_TICKS = 200;

    /** Vanilla's standing eye height above the player's feet. */
    private static final double EYE_HEIGHT = 1.62D;

    @Override
    protected String subsystem() {
        return "metalworking-model-capture";
    }

    @Override
    protected boolean clientNeedsFramebuffer() {
        return true;
    }

    @Pins("INV-CLR-17")
    @Test
    public void capture01TheFormedCuttingMachineLoadsAndDrawsItsReplacementModel() throws Exception {
        FixtureSite site = plot().siteAt(28, 34);
        site.makeRoom(command -> arrange(command).raw(), 22, 8,
                "the cutting machine, its cameras and the 16-block sightline");

        int oldDistance = bot().setRenderDistance(8).get("previous").getAsInt();
        int packedPrevSize = resizeClient(1280, 720);
        try {
            arrange("weather clear");
            arrange("time set 6000");

            int x = site.x, y = site.y + 1, z = site.z;
            int floorY = y - 1;
            arrange("stellurgytest fill 0 " + (x - 8) + " " + floorY + " " + (z - 20) + " "
                    + (x + 8) + " " + floorY + " " + (z + 8) + " minecraft:stone")
                    .requireOk("the floor under the cutting machine, the cameras and the 16-block camera");

            // White block light before formation. Strips at floorY are flush with floor top y and
            // adjacent to the model's world X span [x-1, x+2]; the slab at y+4 is above all vertices.
            for (String line : new String[]{
                    "stellurgytest fill 0 " + (x - 2) + " " + floorY + " " + (z - 1) + " "
                            + (x - 2) + " " + floorY + " " + (z + 3) + " minecraft:sea_lantern",
                    "stellurgytest fill 0 " + (x + 2) + " " + floorY + " " + (z - 1) + " "
                            + (x + 2) + " " + floorY + " " + (z + 3) + " minecraft:sea_lantern",
                    "stellurgytest fill 0 " + (x - 2) + " " + floorY + " " + (z - 1) + " "
                            + (x + 2) + " " + floorY + " " + (z - 1) + " minecraft:sea_lantern",
                    "stellurgytest fill 0 " + (x - 2) + " " + (y + 4) + " " + (z - 2) + " "
                            + (x + 3) + " " + (y + 4) + " " + (z + 4) + " minecraft:sea_lantern",
            }) {
                arrange(line).requireOk("the cutting light arrangement: " + line);
            }

            arrange("stellurgytest fixture machine cutting 0 " + x + " " + y + " " + z)
                    .requireOk("the cutting machine's physical structure");

            standOnFloorTheClientHolds(x + 0.5D, y, z - 3.0D, 0.0F, 0.0F,
                    "the forming player north of the cutting controller");
            emptyTheHandOnClient("an empty hand, so the use key reaches the cutting controller");
            aimFromThePlayersEyeAt(x + 0.5D, y + 0.5D, z + 0.5D);
            JsonObject pick = bot().reportMouseOver();
            requireArranged("the crosshair must pick the cutting controller: " + pick,
                    pick != null && "BLOCK".equals(fieldOf(pick, "typeOfHit"))
                            && "stellurgy:cuttingmachine".equals(fieldOf(pick, "block"))
                            && pick.has("blockX") && pick.get("blockX").getAsInt() == x
                            && pick.has("blockY") && pick.get("blockY").getAsInt() == y
                            && pick.has("blockZ") && pick.get("blockZ").getAsInt() == z);

            bot().input().setKey(-99, true);
            bot().input().setKey(-99, false);
            closeAnyScreenTheClickOpened();
            long readyMark = clientEvents().mark();
            clientEvents().awaitRecordWithFields(readyMark, "cutting_render_ready",
                    "the formed cutting machine's client renderer must be ready", LINK_TICKS,
                    "x", String.valueOf(x), "y", String.valueOf(y), "z", String.valueOf(z),
                    "complete", "true", "canRender", "true");

            String idleFrame = idleSnapshot(x, y, z);
            assertEquals("cutting idle must submit exactly one moving-group draw call (Saw) alongside cached Hull: " + idleFrame,
                    1, (int) Events.number(idleFrame, "parts"));
            assertEquals("cutting idle snapshot must be ready and complete: " + idleFrame,
                    "true", Events.text(idleFrame, "ready"));

            JsonObject prevHudObj = bot().setHudHidden(true);
            boolean prevHud = prevHudObj != null && prevHudObj.has("previous")
                    && prevHudObj.get("previous").getAsBoolean();
            try {
                // Fixed camera on the south-east (bolt flange face is +mx = world +Z, the side with bolts).
                standOnFloorTheClientHolds(x + 4.2D, y, z + 5.8D, 0.0F, 0.0F,
                        "the fixed south-east camera seeing the bolt flange of the cutting machine");
                aimFromThePlayersEyeAt(x + 0.5D, y + 1.0D, z + 1.0D);
                keepPicture(shotHidden("cutting_model_idle_south"), "cuttingmachine_ingame_idle_south.png");

                long markA = clientEvents().mark();
                int handleA = openMetalworkingPose(x, y, z, MetalworkingPoseArming.KIND_CUTTING, 2, 200);
                JsonObject poseA;
                String recordA;
                try {
                    poseA = shotHidden("cutting_model_working_a");
                    recordA = clientEvents().awaitRecordWithFields(markA, "metalworking_pose",
                            "the armed cutting pose A render must complete", LINK_TICKS,
                            "handle", String.valueOf(handleA));
                } finally {
                    closeMetalworkingPose(handleA);
                }
                JsonObject jsonA = asObject(recordA);
                assertCuttingWorkingPose(jsonA, 2, 200);
                float sawAngleA = lastAngle(jsonA, "cutting pose A");
                assertEquals("cutting saw angle must be (-6*elapsed)%360: " + recordA,
                        (-6 * 2) % 360, sawAngleA, 0.001D);
                keepPicture(poseA, "cuttingmachine_ingame_working_a.png");

                // Camera NOT moved: pose B from the exact same standing spot and aim.
                long markB = clientEvents().mark();
                int handleB = openMetalworkingPose(x, y, z, MetalworkingPoseArming.KIND_CUTTING, 4, 200);
                JsonObject poseB;
                String recordB;
                try {
                    poseB = shotHidden("cutting_model_working_b");
                    recordB = clientEvents().awaitRecordWithFields(markB, "metalworking_pose",
                            "the armed cutting pose B render must complete", LINK_TICKS,
                            "handle", String.valueOf(handleB));
                } finally {
                    closeMetalworkingPose(handleB);
                }
                JsonObject jsonB = asObject(recordB);
                assertCuttingWorkingPose(jsonB, 4, 200);
                float sawAngleB = lastAngle(jsonB, "cutting pose B");
                assertEquals("cutting saw angle must be (-6*elapsed)%360: " + recordB,
                        (-6 * 4) % 360, sawAngleB, 0.001D);
                assertTrue("the two armed cutting poses must differ by a visible non-symmetric angle: "
                        + sawAngleA + " vs " + sawAngleB, Math.abs(sawAngleA - sawAngleB) > 10.0F);
                keepPicture(poseB, "cuttingmachine_ingame_working_b.png");

                // Player-facing north-east 3/4 overview (front panel and feed path).
                standOnFloorTheClientHolds(x + 4.0D, y, z - 3.5D, 0.0F, 0.0F,
                        "the north-east overview camera for the cutting machine");
                aimFromThePlayersEyeAt(x + 0.5D, y + 0.9D, z + 1.0D);
                keepPicture(shotHidden("cutting_model_idle_34"), "cuttingmachine_ingame_idle_34.png");

                // 16-block view: player 16 blocks from the model's world centre along its north axis.
                double centreX = x + 0.5D, centreY = y + 0.9D, centreZ = z + 1.0D;
                standOnFloorTheClientHolds(centreX, y, centreZ - 16.0D, 0.0F, 0.0F,
                        "the 16-block camera north of the cutting machine");
                aimFromThePlayersEyeAt(centreX, centreY, centreZ);
                assertEquals("the 16-block camera's eye must be 16 blocks from the model centre",
                        16.0D, eyeDistanceTo(centreX, centreY, centreZ), 0.3D);
                keepPicture(shotHidden("cutting_model_16_idle"), "cuttingmachine_ingame_16_idle.png");

                long mark16 = clientEvents().mark();
                int handle16 = openMetalworkingPose(x, y, z, MetalworkingPoseArming.KIND_CUTTING, 4, 200);
                JsonObject shot16Working;
                try {
                    shot16Working = shotHidden("cutting_model_16_working");
                    clientEvents().awaitRecordWithFields(mark16, "metalworking_pose",
                            "the armed 16-block cutting render must complete", LINK_TICKS,
                            "handle", String.valueOf(handle16));
                } finally {
                    closeMetalworkingPose(handle16);
                }
                keepPicture(shot16Working, "cuttingmachine_ingame_16_working.png");
            } finally {
                bot().setHudHidden(prevHud);
            }
        } finally {
            resizeClient(packedPrevSize / 100000, packedPrevSize % 100000);
            bot().setRenderDistance(oldDistance);
        }
    }

    @Pins("INV-CLR-17")
    @Test
    public void capture02TheFormedRollingMachineLoadsAndDrawsItsReplacementModel() throws Exception {
        FixtureSite site = plot().siteAt(28, 34);
        site.makeRoom(command -> arrange(command).raw(), 22, 8,
                "the rolling machine, its cameras and the 16-block sightline");

        int oldDistance = bot().setRenderDistance(8).get("previous").getAsInt();
        int packedPrevSize = resizeClient(1280, 720);
        try {
            arrange("weather clear");
            arrange("time set 6000");

            int x = site.x, y = site.y + 1, z = site.z;
            int floorY = y - 1;
            arrange("stellurgytest fill 0 " + (x - 8) + " " + floorY + " " + (z - 20) + " "
                    + (x + 8) + " " + floorY + " " + (z + 8) + " minecraft:stone")
                    .requireOk("the floor under the rolling machine, the cameras and the 16-block camera");

            // Model world X span is [x-3, x+2]; strips at x-4 and x+2 are adjacent flush floor light.
            for (String line : new String[]{
                    "stellurgytest fill 0 " + (x - 4) + " " + floorY + " " + (z - 1) + " "
                            + (x - 4) + " " + floorY + " " + (z + 3) + " minecraft:sea_lantern",
                    "stellurgytest fill 0 " + (x + 2) + " " + floorY + " " + (z - 1) + " "
                            + (x + 2) + " " + floorY + " " + (z + 3) + " minecraft:sea_lantern",
                    "stellurgytest fill 0 " + (x - 4) + " " + floorY + " " + (z - 1) + " "
                            + (x + 2) + " " + floorY + " " + (z - 1) + " minecraft:sea_lantern",
                    "stellurgytest fill 0 " + (x - 4) + " " + (y + 4) + " " + (z - 2) + " "
                            + (x + 3) + " " + (y + 4) + " " + (z + 4) + " minecraft:sea_lantern",
            }) {
                arrange(line).requireOk("the rolling light arrangement: " + line);
            }

            Reply built = arrange("stellurgytest fixture machine rolling-machine 0 " + x + " " + y + " " + z)
                    .requireOk("the rolling machine's physical structure");
            requireArranged("every rolling structure cell must resolve: " + built,
                    built.has("unresolved") && built.integer("unresolved") == 0);

            standOnFloorTheClientHolds(x + 0.5D, y, z - 3.0D, 0.0F, 0.0F,
                    "the forming player north of the rolling controller");
            emptyTheHandOnClient("an empty hand, so the use key reaches the rolling controller");
            aimFromThePlayersEyeAt(x + 0.5D, y + 0.5D, z + 0.5D);
            JsonObject pick = bot().reportMouseOver();
            requireArranged("the crosshair must pick the rolling controller: " + pick,
                    pick != null && "BLOCK".equals(fieldOf(pick, "typeOfHit"))
                            && "stellurgy:rollingmachine".equals(fieldOf(pick, "block"))
                            && pick.has("blockX") && pick.get("blockX").getAsInt() == x
                            && pick.has("blockY") && pick.get("blockY").getAsInt() == y
                            && pick.has("blockZ") && pick.get("blockZ").getAsInt() == z);

            bot().input().setKey(-99, true);
            bot().input().setKey(-99, false);
            closeAnyScreenTheClickOpened();
            long readyMark = clientEvents().mark();
            clientEvents().awaitRecordWithFields(readyMark, "rolling_render_ready",
                    "the formed rolling machine's client renderer must be ready", LINK_TICKS,
                    "x", String.valueOf(x), "y", String.valueOf(y), "z", String.valueOf(z),
                    "complete", "true", "canRender", "true");

            String idleFrame = idleSnapshot(x, y, z);
            assertEquals("rolling idle must submit exactly four renderOnly model calls: " + idleFrame,
                    4, (int) Events.number(idleFrame, "parts"));

            JsonObject prevHudObj = bot().setHudHidden(true);
            boolean prevHud = prevHudObj != null && prevHudObj.has("previous")
                    && prevHudObj.get("previous").getAsBoolean();
            try {
                // Fixed north-east 3/4 camera for idle, working A and working B (camera unmoved).
                standOnFloorTheClientHolds(x + 3.5D, y, z - 3.0D, 0.0F, 0.0F,
                        "the fixed north-east camera for the rolling machine");
                aimFromThePlayersEyeAt(x - 0.5D, y + 0.85D, z + 1.6D);
                keepPicture(shotHidden("rolling_model_idle_34"), "rollingmachine_ingame_idle_34.png");

                long markA = clientEvents().mark();
                int handleA = openMetalworkingPose(x, y, z, MetalworkingPoseArming.KIND_ROLLING, 1, 32);
                JsonObject shotA;
                String recordA;
                try {
                    shotA = shotHidden("rolling_model_working_a");
                    recordA = clientEvents().awaitRecordWithFields(markA, "metalworking_pose",
                            "the armed rolling pose A render must complete", LINK_TICKS,
                            "handle", String.valueOf(handleA));
                } finally {
                    closeMetalworkingPose(handleA);
                }
                JsonObject jsonA = asObject(recordA);
                assertRollingWorkingPose(jsonA, 1, 32);
                keepPicture(shotA, "rollingmachine_ingame_working_a.png");

                long markB = clientEvents().mark();
                int handleB = openMetalworkingPose(x, y, z, MetalworkingPoseArming.KIND_ROLLING, 3, 32);
                JsonObject shotB;
                String recordB;
                try {
                    shotB = shotHidden("rolling_model_working_b");
                    recordB = clientEvents().awaitRecordWithFields(markB, "metalworking_pose",
                            "the armed rolling pose B render must complete", LINK_TICKS,
                            "handle", String.valueOf(handleB));
                } finally {
                    closeMetalworkingPose(handleB);
                }
                JsonObject jsonB = asObject(recordB);
                assertRollingWorkingPose(jsonB, 3, 32);
                float angleA0 = jsonA.getAsJsonArray("angles").get(0).getAsFloat();
                float angleB0 = jsonB.getAsJsonArray("angles").get(0).getAsFloat();
                assertTrue("the two armed rolling poses must rotate the rolls to different angles: "
                        + angleA0 + " vs " + angleB0, Math.abs(angleA0 - angleB0) > 20.0F);
                keepPicture(shotB, "rollingmachine_ingame_working_b.png");

                // End-on view down the roll axes (along world -X), through the east arch.
                standOnFloorTheClientHolds(x + 2.5D, y, z + 1.65D, 0.0F, 0.0F,
                        "the roll-axis camera east of the rolling stand");
                aimFromThePlayersEyeAt(x - 1.5D, y + 0.85D, z + 1.65D);
                long markEnd = clientEvents().mark();
                int handleEnd = openMetalworkingPose(x, y, z, MetalworkingPoseArming.KIND_ROLLING, 1, 32);
                JsonObject shotEnd;
                try {
                    shotEnd = shotHidden("rolling_model_working_end");
                    clientEvents().awaitRecordWithFields(markEnd, "metalworking_pose",
                            "the armed end-on rolling render must complete", LINK_TICKS,
                            "handle", String.valueOf(handleEnd));
                } finally {
                    closeMetalworkingPose(handleEnd);
                }
                keepPicture(shotEnd, "rollingmachine_ingame_working_end.png");

                // 16-block view: model world centre X is x - 0.5, Z is z + 1.5.
                double centreX = x - 0.5D, centreY = y + 0.83D, centreZ = z + 1.5D;
                standOnFloorTheClientHolds(centreX, y, centreZ - 16.0D, 0.0F, 0.0F,
                        "the 16-block camera north of the rolling machine");
                aimFromThePlayersEyeAt(centreX, centreY, centreZ);
                assertEquals("the 16-block rolling camera's eye must be 16 blocks from the model centre",
                        16.0D, eyeDistanceTo(centreX, centreY, centreZ), 0.3D);
                keepPicture(shotHidden("rolling_model_16_idle"), "rollingmachine_ingame_16_idle.png");

                long mark16 = clientEvents().mark();
                int handle16 = openMetalworkingPose(x, y, z, MetalworkingPoseArming.KIND_ROLLING, 3, 32);
                JsonObject shot16Working;
                try {
                    shot16Working = shotHidden("rolling_model_16_working");
                    clientEvents().awaitRecordWithFields(mark16, "metalworking_pose",
                            "the armed 16-block rolling render must complete", LINK_TICKS,
                            "handle", String.valueOf(handle16));
                } finally {
                    closeMetalworkingPose(handle16);
                }
                keepPicture(shot16Working, "rollingmachine_ingame_16_working.png");
            } finally {
                bot().setHudHidden(prevHud);
            }
        } finally {
            resizeClient(packedPrevSize / 100000, packedPrevSize % 100000);
            bot().setRenderDistance(oldDistance);
        }
    }

    // -- assertions on the recorded subject -------------------------------------

    private void assertCuttingWorkingPose(JsonObject rec, int elapsed, int total) {
        assertTrue("cutting pose record missing fields: " + rec,
                rec.has("model") && rec.has("angles") && rec.has("running"));
        assertEquals("armed cutting progress seen by renderer: " + rec, elapsed, rec.get("elapsed").getAsInt());
        assertEquals("armed cutting total seen by renderer: " + rec, total, rec.get("total").getAsInt());
        assertTrue("cutting isRunning() must be true during the armed render: " + rec,
                rec.get("running").getAsBoolean() && rec.get("complete").getAsBoolean()
                        && rec.get("canRender").getAsBoolean());
        assertEquals("cutting progress must be restored after render: " + rec,
                rec.get("originalElapsed").getAsInt(), rec.get("restoredElapsed").getAsInt());
        assertEquals("cutting total progress must be restored after render: " + rec,
                rec.get("originalTotal").getAsInt(), rec.get("restoredTotal").getAsInt());
        assertTrue("the unstarted fixture machine must have been idle before arming (completionTime <= 0): " + rec,
                rec.get("originalTotal").getAsInt() <= 0);

        JsonObject model = rec.getAsJsonObject("model");
        assertCommonModelCensus(model, 2, new HashSet<>(Arrays.asList("Hull", "Saw")), 1400);
        assertGroupFaces(model, "Hull", 808);
        assertGroupFaces(model, "Saw", 592);
        JsonArray saw = groupBounds(model, "Saw");
        assertEquals("Hull must rest on model y=0 ground plane", 0.0D, groupBounds(model, "Hull").get(1).getAsDouble(), 0.001D);
        assertEquals("Saw AABB centre X (saw spin pivot x=1.0)", 1.0D,
                (saw.get(0).getAsDouble() + saw.get(3).getAsDouble()) / 2.0D, 0.001D);
        assertEquals("Saw AABB centre Y (saw spin pivot y=1.0)", 1.0D,
                (saw.get(1).getAsDouble() + saw.get(4).getAsDouble()) / 2.0D, 0.001D);
        assertEquals("Saw AABB centre Z (saw spin pivot z=1.5)", 1.5D,
                (saw.get(2).getAsDouble() + saw.get(5).getAsDouble()) / 2.0D, 0.001D);
        assertTrue("Saw vertical span must clear deck and hood: " + saw,
                saw.get(1).getAsDouble() > 0.40D && saw.get(4).getAsDouble() < 1.60D);
    }

    private void assertRollingWorkingPose(JsonObject rec, int elapsed, int total) {
        assertTrue("rolling pose record missing fields: " + rec,
                rec.has("model") && rec.has("angles") && rec.has("running"));
        assertEquals("armed rolling progress seen by renderer: " + rec, elapsed, rec.get("elapsed").getAsInt());
        assertEquals("armed rolling total seen by renderer: " + rec, total, rec.get("total").getAsInt());
        assertTrue("rolling isRunning() must be true during the armed render: " + rec,
                rec.get("running").getAsBoolean() && rec.get("complete").getAsBoolean()
                        && rec.get("canRender").getAsBoolean());
        assertEquals("rolling progress must be restored after render: " + rec,
                rec.get("originalElapsed").getAsInt(), rec.get("restoredElapsed").getAsInt());
        assertEquals("rolling total progress must be restored after render: " + rec,
                rec.get("originalTotal").getAsInt(), rec.get("restoredTotal").getAsInt());
        assertTrue("the unstarted fixture machine must have been idle before arming (completionTime <= 0): " + rec,
                rec.get("originalTotal").getAsInt() <= 0);

        JsonObject model = rec.getAsJsonObject("model");
        assertCommonModelCensus(model, 3, new HashSet<>(Arrays.asList("Hull", "Roller_1", "Roller_2")), 1284);
        assertGroupFaces(model, "Hull", 924);
        assertGroupFaces(model, "Roller_1", 180);
        assertGroupFaces(model, "Roller_2", 180);
        assertEquals("Hull must rest on model y=0 ground plane", 0.0D, groupBounds(model, "Hull").get(1).getAsDouble(), 0.001D);
        for (String roller : new String[]{"Roller_1", "Roller_2"}) {
            JsonArray b = groupBounds(model, roller);
            assertEquals(roller + " local XY centre X (spin about local (0,0))", 0.0D,
                    (b.get(0).getAsDouble() + b.get(3).getAsDouble()) / 2.0D, 0.001D);
            assertEquals(roller + " local XY centre Y (spin about local (0,0))", 0.0D,
                    (b.get(1).getAsDouble() + b.get(4).getAsDouble()) / 2.0D, 0.001D);
            assertEquals(roller + " local Z min (roller axial span [2.5, 4.5])", 2.5D,
                    b.get(2).getAsDouble(), 0.001D);
            assertEquals(roller + " local Z max (roller axial span [2.5, 4.5])", 4.5D,
                    b.get(5).getAsDouble(), 0.001D);
            double maxAbsXY = Math.max(Math.max(Math.abs(b.get(0).getAsDouble()), Math.abs(b.get(3).getAsDouble())),
                    Math.max(Math.abs(b.get(1).getAsDouble()), Math.abs(b.get(4).getAsDouble())));
            assertTrue(roller + " local XY radius envelope must stay <= 0.25 so rolls at 0.52 spacing never touch: " + b,
                    maxAbsXY <= 0.25D + 1e-3D);
        }

        JsonArray angles = rec.getAsJsonArray("angles");
        assertEquals("rolling running branch must rotate Z three times (two lower rolls + counter-rotating upper): " + rec,
                3, angles.size());
        float progress = elapsed / (float) total;
        float baseAngle = -progress * 720;
        float topAngle = progress * 720;
        double d = Math.abs(((double) baseAngle) % 90.0D);
        assertTrue("armed roll angle must sit well away from the 90 deg key-bar symmetry: " + baseAngle,
                Math.min(d, 90.0D - d) > 15.0D);
        for (int i = 0; i < 2; i++) {
            assertEquals("lower roll Z rotation at " + i + ": " + rec,
                    (double) baseAngle, angles.get(i).getAsFloat(), 0.001D);
        }
        assertEquals("upper roll counter-rotation about Z: " + rec,
                (double) topAngle, angles.get(2).getAsFloat(), 0.001D);
    }

    private static void assertCommonModelCensus(JsonObject model, int groupCount,
                                                Set<String> expectedGroups, int expectedTotalFaces) {
        assertTrue("live model census missing or null model: " + model,
                model != null && model.has("groupCount") && !model.get("nullModel").getAsBoolean());
        assertEquals("live model group count", groupCount, model.get("groupCount").getAsInt());
        assertEquals("live model groups must carry POSITION_TEX_NORMAL on every group", 0,
                model.get("untexturedGroupCount").getAsInt());
        assertEquals("live model total face count", expectedTotalFaces, model.get("totalFaces").getAsInt());
        JsonArray groups = model.getAsJsonArray("groups");
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < groups.size(); i++) {
            seen.add(groups.get(i).getAsString());
        }
        assertEquals("live model distinct group names must equal the renderer's group contract",
                expectedGroups, seen);
    }

    private static void assertGroupFaces(JsonObject model, String group, int expectedFaces) {
        JsonObject faces = model.getAsJsonObject("facesByGroup");
        assertTrue("model missing group " + group + ": " + model, faces != null && faces.has(group));
        assertEquals("live face count of group " + group, expectedFaces, faces.get(group).getAsInt());
    }

    private static JsonArray groupBounds(JsonObject model, String group) {
        JsonObject bounds = model.getAsJsonObject("boundsByGroup");
        assertTrue("model missing bounds of group " + group + ": " + model,
                bounds != null && bounds.has(group));
        JsonArray box = bounds.getAsJsonArray(group);
        assertEquals("bounds array size of group " + group, 6, box.size());
        return box;
    }

    private static float lastAngle(JsonObject rec, String what) {
        JsonArray angles = rec.getAsJsonArray("angles");
        assertTrue(what + " must observe at least the saw's X-axis rotation: " + rec,
                angles != null && angles.size() >= 1 && angles.size() <= 3);
        float angle = angles.get(angles.size() - 1).getAsFloat();
        assertTrue(what + " saw rotation angle must be finite, got " + angle, !Float.isNaN(angle) && !Float.isInfinite(angle));
        double d = Math.abs(((double) angle) % 60.0D);
        assertTrue(what + " saw angle must sit away from the 60 deg bolt symmetry: " + angle,
                Math.min(d, 60.0D - d) > 10.0D);
        return angle;
    }

    // -- harness plumbing -------------------------------------------------------

    private String idleSnapshot(int x, int y, int z) throws Exception {
        String arming = MachineRenderArming.class.getName();
        long mark = clientEvents().mark();
        int handle = Integer.parseInt(bot().invokeStaticInt(arming, "open", x, y, z, 1)
                .get("returned").getAsString());
        try {
            String frame = clientEvents().awaitRecordWithFields(mark, "machine_render_snapshot",
                    "the real machine renderer must run for the idle snapshot", LINK_TICKS,
                    "handle", String.valueOf(handle));
            assertTrue("idle snapshot must be complete: " + frame,
                    "true".equals(Events.text(frame, "complete"))
                            && "true".equals(Events.text(frame, "ready")));
            return frame;
        } finally {
            bot().invokeStaticInt(arming, "close", handle);
        }
    }

    private int openMetalworkingPose(int x, int y, int z, int kind, int elapsed, int total) throws Exception {
        JsonObject reply = bot().invokeStaticInt(MetalworkingPoseArming.class.getName(), "open",
                0, x, y, z, kind, elapsed, total);
        requireArranged("the metalworking pose window must open: " + reply,
                reply != null && reply.has("returned"));
        return Integer.parseInt(reply.get("returned").getAsString());
    }

    private void closeMetalworkingPose(int handle) throws Exception {
        bot().invokeStaticInt(MetalworkingPoseArming.class.getName(), "close", handle);
    }

    private double eyeDistanceTo(double targetX, double targetY, double targetZ) throws Exception {
        JsonObject self = bot().reportState();
        requireArranged("player position must be reported for the camera distance: " + self,
                self != null && self.has("playerX") && self.has("playerY") && self.has("playerZ"));
        double dx = targetX - self.get("playerX").getAsDouble();
        double dy = targetY - (self.get("playerY").getAsDouble() + EYE_HEIGHT);
        double dz = targetZ - self.get("playerZ").getAsDouble();
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private void aimFromThePlayersEyeAt(double targetX, double targetY, double targetZ) throws Exception {
        JsonObject self = bot().reportState();
        requireArranged("no player position to aim from: " + self,
                self != null && self.has("playerX") && self.has("playerY") && self.has("playerZ"));
        double eyeX = self.get("playerX").getAsDouble();
        double eyeY = self.get("playerY").getAsDouble() + EYE_HEIGHT;
        double eyeZ = self.get("playerZ").getAsDouble();
        double dx = targetX - eyeX;
        double dy = targetY - eyeY;
        double dz = targetZ - eyeZ;
        bot().input().setLook(
                (float) Math.toDegrees(Math.atan2(-dx, dz)),
                (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz))));
    }

    private void closeAnyScreenTheClickOpened() throws Exception {
        JsonObject state = bot().reportState();
        String screen = fieldOf(state, "screen");
        if (screen == null || screen.isEmpty()) {
            return;
        }
        long closeMark = clientEvents().mark();
        bot().input().pressScreenKey(Keyboard.KEY_ESCAPE);
        clientEvents().awaitMatching(closeMark, "client_gui_opened",
                seen -> Events.anyRecordHas(seen, "gui", "none"),
                "closing the screen the click opened",
                "the click's screen must close before the world capture", LINK_TICKS);
    }

    private int resizeClient(int width, int height) throws Exception {
        JsonObject reply = bot().invokeStaticInt(CaptureResolution.class.getName(), "resizeTo", width, height);
        requireArranged("CaptureResolution.resizeTo must return packed previous size: " + reply,
                reply != null && reply.has("returned"));
        int fov = Integer.parseInt(bot().invokeStaticInt(CaptureResolution.class.getName(), "fovTenths")
                .get("returned").getAsString());
        assertEquals("review standard requires unzoomed FOV 70", 700, fov);
        return Integer.parseInt(reply.get("returned").getAsString());
    }

    private JsonObject shotHidden(String name) throws Exception {
        bot().setHudHidden(true);
        return bot().screenshot(name);
    }

    private void keepPicture(JsonObject shot, String artefactName) throws Exception {
        requireArranged(artefactName + " produced no picture: " + shot,
                shot != null && shot.has("exists") && shot.get("exists").getAsBoolean()
                        && shot.has("bytes") && shot.get("bytes").getAsLong() > 0L
                        && shot.has("width") && shot.get("width").getAsInt() > 0
                        && shot.has("height") && shot.get("height").getAsInt() > 0);
        assertTrue(artefactName + " left the framebuffer path, so its pixels are not trustworthy: " + shot,
                shot.has("framebuffer") && shot.get("framebuffer").getAsBoolean());
        assertEquals(artefactName + " must be captured at the dictionary's 1280x720 review resolution",
                1280, shot.get("width").getAsInt());
        assertEquals(artefactName + " must be captured at the dictionary's 1280x720 review height",
                720, shot.get("height").getAsInt());
        Path kept = TestArtefacts.keepCopy("model-baseline-p4", artefactName,
                Paths.get(shot.get("path").getAsString()));
        scenario().record("picture", kept);
        System.out.println("P4 capture: " + artefactName + " " + shot.get("width").getAsInt()
                + "x" + shot.get("height").getAsInt() + " -> " + kept);
    }

    private static JsonObject asObject(String record) {
        return new JsonParser().parse(record).getAsJsonObject();
    }

    private static String fieldOf(JsonObject reply, String field) {
        return reply != null && reply.has(field) && reply.get(field).isJsonPrimitive()
                ? reply.get(field).getAsString() : null;
    }
}
