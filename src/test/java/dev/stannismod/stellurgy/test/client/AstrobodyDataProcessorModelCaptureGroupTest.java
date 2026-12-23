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
import org.lwjgl.input.Keyboard;

import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * NEW-GROUP: sole planet-analyser astrobody-data-processor model group on a shared client boot;
 * pins formed/unready renderAll behaviour, loaded swatch group census, port crosshair reach and views.
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class AstrobodyDataProcessorModelCaptureGroupTest extends AbstractSharedClientTest {

    @Override
    protected String subsystem() {
        return "astrobody-data-processor-model";
    }

    @Override
    protected boolean clientNeedsFramebuffer() {
        return true;
    }

    private List<String> expectedGroups() {
        return Arrays.asList(
                "PlinthBase", "HullLower", "ConsoleDeck", "SideShroudLeft", "SideShroudRight",
                "PowerSocketBlock", "PowerCollar", "InputHatchFrame", "InputHatchCover",
                "OutputHatchFrame", "OutputHatchCover",
                "DataPortHousing0", "DataJack0", "DataPortHousing1", "DataJack1",
                "DataPortHousing2", "DataJack2",
                "SideClampLeftForward", "SideClampLeftRear",
                "SideClampRightForward", "SideClampRightRear",
                "ControllerReadout", "StatusCluster",
                "YokePedestal", "SensorShroud", "BaffleWingLeft", "BaffleWingRight",
                "ObjectiveMount", "OpticBacking", "PrimaryBezel", "PrimaryLens");
    }

    @Test
    @Pins("INV-CLR-42")
    @RedWitness(member = "RenderAstrobodyDataProcessor#render",
            at = "if (!multiBlockTile.canRender())",
            replacedBy = "if (Boolean.FALSE)",
            fails = "unready armed window must draw zero parts",
            on = "2026-12-23")
    public void astrobodyDataProcessorModelMatchesContract() throws Exception {
        scenario().arranging("clear open-air plot volume and lay stone floor with embedded light tiles");
        FixtureSite site = site();
        int dim = site.dim;
        int cx = site.x + 2;
        int cy = site.y + 1;
        int cz = site.z + 2;
        int floorBlockY = cy - 2;
        int budgetTicks = 240;

        site.requireClear(command -> arrange(command).raw(), 10, 10,
                "open-air volume around planet analyser build inside allocated plot");
        arrange("time set 6000");
        arrange("weather clear");
        arrange("stellurgytest fill " + dim + " " + (cx - 11) + " " + (cy - 1) + " " + (cz - 18) + " "
                + (cx + 12) + " " + (cy + 8) + " " + (cz + 10) + " minecraft:air").requireOk();
        arrange("stellurgytest fill " + dim + " " + (cx - 11) + " " + floorBlockY + " " + (cz - 18) + " "
                + (cx + 12) + " " + floorBlockY + " " + (cz + 10) + " minecraft:stone").requireOk();
        arrange("stellurgytest fill " + dim + " " + (cx - 4) + " " + floorBlockY + " " + (cz - 6) + " "
                + (cx + 5) + " " + floorBlockY + " " + (cz - 6) + " minecraft:sea_lantern").requireOk();
        arrange("stellurgytest fill " + dim + " " + (cx - 4) + " " + floorBlockY + " " + (cz + 6) + " "
                + (cx + 5) + " " + floorBlockY + " " + (cz + 6) + " minecraft:sea_lantern").requireOk();

        JsonObject hudReply = bot().setHudHidden(true);
        boolean previousHud = hudReply.get("previous").getAsBoolean();
        JsonObject rdReply = bot().setRenderDistance(8);
        int previousRenderDistance = rdReply.get("previous").getAsInt();
        scenario().requireArranged("render distance 8 read back and sky pass enabled",
                rdReply.get("renderDistance").getAsInt() == 8
                        && rdReply.get("skyPassEnabled").getAsBoolean());

        try {
            scenario().arranging("place planet-analyser fixture with NORTH controller facing");
            Reply built = arrange("stellurgytest fixture multiblock planet-analyser " + dim + " "
                    + cx + " " + cy + " " + cz).requireOk();
            assertTrue("fixture controllerPos matches requested block",
                    Arrays.equals(new int[]{cx, cy, cz}, built.blockPos("controllerPos")));
            assertTrue("fixture plugPos at P power plug cell",
                    Arrays.equals(new int[]{cx + 1, cy - 1, cz}, built.blockPos("plugPos")));
            assertTrue("fixture dataHatchRow centre at middle D loader cell",
                    Arrays.equals(new int[]{cx, cy - 1, cz + 1}, built.blockPos("dataHatchRow")));

            emptyTheHandOnClient("empty player hand before planet analyser formation click");

            scenario().asserting("crosshair hits unformed controller then use key forms structure");
            aimFromFloorAfterRenderedFrame(cx, cy, cz, cx + 0.5, cz - 2.5,
                    cx + 0.5, cy + 0.5, cz + 0.5, budgetTicks);
            JsonObject preClickHit = bot().reportMouseOver();
            assertEquals("unformed crosshair hit type", "BLOCK",
                    preClickHit.get("typeOfHit").getAsString());
            assertEquals("unformed crosshair blockX", cx, preClickHit.get("blockX").getAsInt());
            assertEquals("unformed crosshair blockY", cy, preClickHit.get("blockY").getAsInt());
            assertEquals("unformed crosshair blockZ", cz, preClickHit.get("blockZ").getAsInt());
            assertEquals("unformed controller registry block", "stellurgy:planetanalyser",
                    preClickHit.get("block").getAsString());

            bot().input().setKey(-99, true);
            bot().input().setKey(-99, false);
            closeScreenIfOpen(budgetTicks);
            assertEquals("no GUI screen left open after formation input", "",
                    bot().reportState().get("screen").getAsString());

            Reply formed = act("stellurgytest machine try-complete " + dim + " " + cx + " " + cy + " " + cz)
                    .requireOk();
            assertTrue("machine try-complete reports isComplete true", formed.bool("isComplete"));

            Reply serverInfo = read("stellurgytest machine info " + dim + " " + cx + " " + cy + " " + cz);
            assertFalse("machine info on formed controller must not carry error", serverInfo.has("error"));
            assertEquals("controller tile class FQCN",
                    "dev.stannismod.stellurgy.tile.multiblock.TileAstrobodyDataProcessor",
                    serverInfo.text("tileClass"));
            assertTrue("server machine info isComplete true", serverInfo.bool("isComplete"));

            scenario().asserting("formed client render draws whole swatch model with POSITION_TEX_NORMAL");
            long readyLinkMark = clientEvents().mark();
            String formedCensus = clientEvents().awaitRecordWithFields(readyLinkMark,
                    "m9_astrobody_model_census",
                    "client renders formed planet analyser with canRender and complete true",
                    budgetTicks, "x", String.valueOf(cx), "y", String.valueOf(cy), "z", String.valueOf(cz),
                    "canRender", "true", "complete", "true");
            assertCensusContract(formedCensus);
            assertEquals("client holds stone floor block under controller column",
                    "minecraft:stone", bot().blockState(cx, floorBlockY, cz).get("block").getAsString());

            scenario().asserting("three-state MachineRenderArming chain ready/unready/ready");
            long markA = clientEvents().mark();
            int handleA = bot().invokeStaticInt(
                    "dev.stannismod.stellurgy.test.trace.MachineRenderArming",
                    "open", cx, cy, cz, 1).get("returned").getAsInt();
            try {
                String frameA = clientEvents().awaitRecordWithFields(markA, "machine_render_snapshot",
                        "ready=1 armed render draws whole model once", budgetTicks,
                        "handle", String.valueOf(handleA));
                assertEquals("ready=1 window tile simple name", "TileAstrobodyDataProcessor",
                        Events.text(frameA, "tileClass"));
                assertEquals("ready=1 window reports ready true", "true", Events.text(frameA, "ready"));
                assertEquals("ready=1 window reports complete true", "true",
                        Events.text(frameA, "complete"));
                assertEquals("ready=1 window submits renderAll once", 1,
                        (int) Events.number(frameA, "parts"));
            } finally {
                bot().invokeStaticInt("dev.stannismod.stellurgy.test.trace.MachineRenderArming",
                        "close", handleA);
            }

            long markB = clientEvents().mark();
            int handleB = bot().invokeStaticInt(
                    "dev.stannismod.stellurgy.test.trace.MachineRenderArming",
                    "open", cx, cy, cz, 0).get("returned").getAsInt();
            try {
                String frameB = clientEvents().awaitRecordWithFields(markB, "machine_render_snapshot",
                        "ready=0 armed window on formed machine publishes snapshot", budgetTicks,
                        "handle", String.valueOf(handleB));
                assertEquals("unready armed window must draw zero parts", 0,
                        (int) Events.number(frameB, "parts"));
                assertEquals("unready window reports ready false", "false", Events.text(frameB, "ready"));
                assertEquals("unready window still on complete formed tile", "true",
                        Events.text(frameB, "complete"));
            } finally {
                bot().invokeStaticInt("dev.stannismod.stellurgy.test.trace.MachineRenderArming",
                        "close", handleB);
            }

            long markC = clientEvents().mark();
            int handleC = bot().invokeStaticInt(
                    "dev.stannismod.stellurgy.test.trace.MachineRenderArming",
                    "open", cx, cy, cz, 1).get("returned").getAsInt();
            try {
                String frameC = clientEvents().awaitRecordWithFields(markC, "machine_render_snapshot",
                        "restored ready=1 window draws model again", budgetTicks,
                        "handle", String.valueOf(handleC));
                assertEquals("restored ready window reports ready true", "true",
                        Events.text(frameC, "ready"));
                assertEquals("restored ready window reports complete true", "true",
                        Events.text(frameC, "complete"));
                assertEquals("restored ready window draws renderAll again", 1,
                        (int) Events.number(frameC, "parts"));
            } finally {
                bot().invokeStaticInt("dev.stannismod.stellurgy.test.trace.MachineRenderArming",
                        "close", handleC);
            }

            scenario().asserting("crosshair reaches every hatch, plug, data loader and controller cell");
            assertPortHitAfterAim(cx, cy, cz, cx + 1.5, cz - 2.0, cx + 1.5, cy - 0.5, cz + 0.5,
                    cx + 1, cy - 1, cz, "libvulpes:forgepowerinput", "P power plug port", budgetTicks);
            assertPortHitAfterAim(cx, cy, cz, cx + 0.5, cz - 2.0, cx + 0.5, cy - 0.5, cz + 0.5,
                    cx, cy - 1, cz, "libvulpes:hatch", "I item input hatch", budgetTicks);
            assertPortHitAfterAim(cx, cy, cz, cx - 0.5, cz - 2.0, cx - 0.5, cy - 0.5, cz + 0.5,
                    cx - 1, cy - 1, cz, "libvulpes:hatch", "O item output hatch", budgetTicks);
            assertPortHitAfterAim(cx, cy, cz, cx + 1.5, cz + 4.0, cx + 1.5, cy - 0.5, cz + 1.5,
                    cx + 1, cy - 1, cz + 1, "stellurgy:loader", "rear east D data loader", budgetTicks);
            assertPortHitAfterAim(cx, cy, cz, cx + 0.5, cz + 4.0, cx + 0.5, cy - 0.5, cz + 1.5,
                    cx, cy - 1, cz + 1, "stellurgy:loader", "rear middle D data loader", budgetTicks);
            assertPortHitAfterAim(cx, cy, cz, cx - 0.5, cz + 4.0, cx - 0.5, cy - 0.5, cz + 1.5,
                    cx - 1, cy - 1, cz + 1, "stellurgy:loader", "rear west D data loader", budgetTicks);
            assertPortHitAfterAim(cx, cy, cz, cx + 0.5, cz - 2.4, cx + 0.5, cy + 0.5, cz + 0.5,
                    cx, cy, cz, "stellurgy:planetanalyser", "formed controller cell", budgetTicks);

            scenario().asserting("capture 16-block front, 3/4 hero, focal close-up and hatch deck views");
            placeCameraAndCapture(cx, cy, cz, cx + 0.5, cz - 15.0,
                    cx + 0.5, cy - 0.05, cz + 1.0, "m9_adp_16block_north", budgetTicks);
            placeCameraAndCapture(cx, cy, cz, cx + 4.0, cz - 4.5,
                    cx + 0.5, cy - 0.05, cz + 0.85, "m9_adp_front34_hero", budgetTicks);
            placeCameraAndCapture(cx, cy, cz, cx + 1.4, cz - 2.2,
                    cx + 0.5, cy + 0.6, cz + 0.2, "m9_adp_focal_closeup", budgetTicks);
            placeCameraAndCapture(cx, cy, cz, cx + 0.5, cz - 2.6,
                    cx + 0.5, cy - 0.2, cz + 0.15, "m9_adp_hatch_deck", budgetTicks);
        } finally {
            bot().setHudHidden(previousHud);
            bot().setRenderDistance(previousRenderDistance);
        }
    }

    private void aimFromFloorAfterRenderedFrame(int cx, int cy, int cz, double standX, double standZ,
                                                double targetX, double targetY, double targetZ,
                                                int budgetTicks) throws Exception {
        standOnFloorTheClientHolds(standX, cy - 1.0, standZ, 0.0f, 0.0f,
                "place player standing on stone floor for planet analyser aim");
        JsonObject st = bot().reportState();
        double eyeX = st.get("playerX").getAsDouble();
        double eyeY = st.get("playerY").getAsDouble() + st.get("playerEyeHeightBlocks").getAsDouble();
        double eyeZ = st.get("playerZ").getAsDouble();
        double dx = targetX - eyeX;
        double dy = targetY - eyeY;
        double dz = targetZ - eyeZ;
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) Math.toDegrees(-Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        bot().setLook(yaw, pitch);
        long afterLookMark = clientEvents().mark();
        clientEvents().awaitRecordWithFields(afterLookMark, "m9_astrobody_model_census",
                "render frame after aim refreshes crosshair with new look direction", budgetTicks,
                "x", String.valueOf(cx), "y", String.valueOf(cy), "z", String.valueOf(cz));
    }

    private void assertPortHitAfterAim(int cx, int cy, int cz, double standX, double standZ,
                                       double targetX, double targetY, double targetZ,
                                       int bx, int by, int bz, String expectedBlockId, String what,
                                       int budgetTicks) throws Exception {
        aimFromFloorAfterRenderedFrame(cx, cy, cz, standX, standZ, targetX, targetY, targetZ, budgetTicks);
        JsonObject hit = bot().reportMouseOver();
        assertTrue(what + " crosshair hit present", hit.get("present").getAsBoolean());
        assertEquals(what + " crosshair hit type", "BLOCK", hit.get("typeOfHit").getAsString());
        assertEquals(what + " crosshair blockX", bx, hit.get("blockX").getAsInt());
        assertEquals(what + " crosshair blockY", by, hit.get("blockY").getAsInt());
        assertEquals(what + " crosshair blockZ", bz, hit.get("blockZ").getAsInt());
        assertEquals(what + " crosshair block registry id", expectedBlockId,
                hit.get("block").getAsString());
    }

    private void closeScreenIfOpen(int budgetTicks) throws Exception {
        JsonObject state = bot().reportState();
        String screen = state.get("screen").getAsString();
        if (!screen.isEmpty()) {
            long closeMark = clientEvents().mark();
            bot().input().pressScreenKey(Keyboard.KEY_ESCAPE);
            clientEvents().awaitMatching(closeMark, "client_gui_opened",
                    seen -> Events.anyRecordHas(seen, "gui", "none"),
                    "carrying gui = none",
                    "closing controller screen opened by formation click", budgetTicks);
        }
    }

    private void placeCameraAndCapture(int cx, int cy, int cz, double standX, double standZ,
                                       double targetX, double targetY, double targetZ,
                                       String shotName, int budgetTicks) throws Exception {
        aimFromFloorAfterRenderedFrame(cx, cy, cz, standX, standZ, targetX, targetY, targetZ, budgetTicks);
        JsonObject st = bot().reportState();
        assertTrue("camera player stands on stone floor plane: " + st.get("playerY"),
                Math.abs(st.get("playerY").getAsDouble() - (cy - 1.0)) < 0.1);
        assertEquals("no screen overlays world during capture", "",
                st.get("screen").getAsString());
        bot().setHudHidden(true);
        JsonObject shot = bot().screenshot(shotName);
        scenario().requireArranged(shotName + " screenshot file exists", shot.get("exists").getAsBoolean());
        scenario().requireArranged(shotName + " screenshot non-empty bytes",
                shot.get("bytes").getAsLong() > 0L);
        scenario().requireArranged(shotName + " screenshot captured with framebuffer",
                shot.get("framebuffer").getAsBoolean());
        scenario().requireArranged(shotName + " screenshot dimensions positive",
                shot.get("width").getAsInt() > 0 && shot.get("height").getAsInt() > 0);
        TestArtefacts.keepCopy("m9_adp", shotName + ".png", Paths.get(shot.get("path").getAsString()));
        scenario().record(shotName, shot.get("width").getAsInt() + "x"
                + shot.get("height").getAsInt() + " bytes=" + shot.get("bytes").getAsLong());
    }

    private void assertCensusContract(String censusJson) {
        JsonObject c = new JsonParser().parse(censusJson).getAsJsonObject();
        assertTrue("census canRender true", c.get("canRender").getAsBoolean());
        assertTrue("census complete true", c.get("complete").getAsBoolean());
        List<String> expected = expectedGroups();
        JsonArray groups = c.getAsJsonArray("groups");
        assertEquals("groupCount equals exported semantic group count", expected.size(),
                c.get("groupCount").getAsInt());
        assertEquals("groups array length matches groupCount", expected.size(), groups.size());
        assertEquals("untextured group count is zero (every group POSITION_TEX_NORMAL)", 0,
                c.get("untextured").getAsInt());
        assertEquals("total loaded face count matches exported triangle mesh", 1312,
                c.get("facesTotal").getAsInt());
        Set<String> seen = new HashSet<>();
        for (JsonElement el : groups) {
            JsonObject g = el.getAsJsonObject();
            String name = g.get("name").getAsString();
            assertTrue("group has non-zero face count: " + name, g.get("faces").getAsInt() > 0);
            assertTrue("group draw mode is POSITION_TEX_NORMAL: " + name,
                    g.get("textured").getAsBoolean());
            assertTrue("group names unique in loaded model: " + name, seen.add(name));
        }
        assertEquals("loaded group name set equals authored semantic group set",
                new HashSet<>(expected), seen);
    }
}
