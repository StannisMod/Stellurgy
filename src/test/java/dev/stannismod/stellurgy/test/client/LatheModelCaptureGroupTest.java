package dev.stannismod.stellurgy.test.client;

import com.github.stannismod.forge.testing.TestArtefacts;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.trace.LathePoseArming;
import dev.stannismod.stellurgy.test.trace.MachineRenderArming;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;
import org.lwjgl.input.Keyboard;

import java.nio.file.Path;
import java.nio.file.Paths;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertTrue;

/**
 * NEW-GROUP: the formed lathe's MODEL ASSET — that the replacement lathe.obj loads on the live
 * renderer path and draws in the world — rather than poses, recipes, inventories or its GUI.
 * A capture instrument in the shape of the GUI baseline captures: the pictures are the deliverable,
 * the assertions only carry the reach.
 *
 * <p><b>The chain.</b> The probe builds the lathe's complete physical structure; the player stands
 * north of it with an empty hand and presses the use key through the client's real input pipeline
 * (aimed from his own reported eye, the crosshair's own pick as the premise) — the click a player
 * makes to form the machine. The witnesses are the client's own records: the {@code
 * lathe_render_ready} event with {@code canRender=true} for THIS controller, and one armed renderer
 * call whose {@code machine_render_snapshot} counts the model submissions the renderer actually
 * issued — the positive half of INV-CLR-17's guard. An asset that stops parsing kills the
 * renderer's construction and with it the boot; a renderer that stops issuing submissions starves
 * the snapshot's parts count. Which groups the submissions draw is not this class's verdict: a
 * group renamed out of the renderer's four names changes a picture, not a number here, and the
 * reader of the pictures checks that himself.</p>
 *
 * <p><b>The pictures.</b> Two captures of the same camera: the idle machine — Hull, Tool and Shaft,
 * the player-facing state of a standing lathe, whose static chuck carries the machine's identity —
 * and one armed working-pose frame at half work, where the Rod workpiece (drawn only while running,
 * tinted by a real registered recipe output) and the mid-feed carriage show the machine's working
 * moment. Both are read through the framebuffer path with the HUD hidden, and kept outside the
 * throwaway game directory for design review.</p>
 *
 * <p><b>The palette pair.</b> A closer 3/4 view of the same machine under white block light —
 * sea-lantern strips flush with the floor around the structure and an overhead sea-lantern
 * slab four blocks above the site, which lights every face white without depending on the
 * body's time of day and without standing between the camera and the machine. That pair
 * exists because the model carries palette-swatch UVs and a generated swatch PNG: a capture
 * that shows the palette must first show the machine lit and large enough to read its
 * facets. The floor strips sit BELOW the structure's lower layer and outside its cells (the
 * lathe's cells are x site.x..site.x+3 on the single z column site.z+3), and the overhead slab
 * is above the model's highest vertex — so the fixture is untouched.</p>
 *
 * <p><b>What this class deliberately does NOT pin</b>: the drawn pose's values (INV-CLR-18 stays
 * with the animation group), and any colour or pixel content — a regression in the model's looks
 * changes a picture, not a verdict here.</p>
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class LatheModelCaptureGroupTest extends AbstractSharedClientTest {

    /** One round trip — the use packet in, the machine's formation sync back. */
    private static final int LINK_TICKS = 200;

    /** Vanilla's standing eye height — the point a look is aimed from. */
    private static final double EYE_HEIGHT = 1.62D;

    @Override
    protected String subsystem() {
        return "lathe-model-capture";
    }

    /**
     * This class measures what the client DREW: the capture reads the framebuffer, which is only
     * trustworthy when the client was started with it on (the runtime toggle is not the same thing
     * and is not reliable).
     */
    @Override
    protected boolean clientNeedsFramebuffer() {
        return true;
    }

    @Pins("INV-CLR-17")
    @Test
    public void capture01TheFormedLatheDrawsItsReplacementModelInTheWorld() throws Exception {
        FixtureSite site = site();
        site.makeRoom(command -> arrange(command).raw(), 6, 5,
                "the lathe model and the camera's clear working area");
        arrange("stellurgytest fill 0 " + (site.x - 6) + " " + (site.y - 1) + " " + (site.z - 6) + " "
                + (site.x + 6) + " " + (site.y - 1) + " " + (site.z + 6) + " minecraft:stone")
                .requireOk("the camera floor");
        // White sea-lantern light is placed BEFORE the structure is built so the formation,
        // readiness and first-capture round trips carry the light propagation onto the client's
        // chunks before either capture pair is taken. Floor strips sit below the structure's
        // lower layer and outside its cells; the overhead slab at site.y + 4 is above both the
        // model and the cameras' sightlines.
        int floorY = site.y - 1;
        int ceilingY = site.y + 4;
        for (String line : new String[]{
                "stellurgytest fill 0 " + (site.x - 2) + " " + floorY + " " + (site.z + 2) + " "
                        + (site.x + 4) + " " + floorY + " " + (site.z + 2) + " minecraft:sea_lantern",
                "stellurgytest fill 0 " + (site.x - 2) + " " + floorY + " " + (site.z + 4) + " "
                        + (site.x + 4) + " " + floorY + " " + (site.z + 4) + " minecraft:sea_lantern",
                "stellurgytest fill 0 " + (site.x - 2) + " " + floorY + " " + (site.z + 3) + " "
                        + (site.x - 1) + " " + floorY + " " + (site.z + 3) + " minecraft:sea_lantern",
                "stellurgytest fill 0 " + (site.x + 4) + " " + floorY + " " + (site.z + 3) + " "
                        + (site.x + 5) + " " + floorY + " " + (site.z + 3) + " minecraft:sea_lantern",
                "stellurgytest fill 0 " + (site.x - 1) + " " + ceilingY + " " + (site.z + 1) + " "
                        + (site.x + 4) + " " + ceilingY + " " + (site.z + 4) + " minecraft:sea_lantern",
        }) {
            arrange(line).requireOk("the sea-lantern light around and above the machine: " + line);
        }

        int x = site.x + 3, y = site.y + 1, z = site.z + 3;
        Reply built = arrange("stellurgytest fixture machine lathe 0 " + x + " " + y + " " + z)
                .requireOk("the lathe structure");
        requireArranged("every structure cell must resolve: " + built, built.integer("unresolved") == 0);

        standOnFloorTheClientHolds(x - 1.5D, site.y, z - 3.5D, 0.0F, 0.0F,
                "the camera north of the lathe");
        emptyTheHandOnClient("an empty hand, so the use key reaches the controller");

        aimFromThePlayersEyeAt(x + 0.5D, y + 0.5D, z + 0.5D);
        JsonObject pick = bot().reportMouseOver();
        requireArranged("the crosshair must pick the lathe controller: " + pick,
                pick != null && "BLOCK".equals(fieldOf(pick, "typeOfHit"))
                        && "stellurgy:lathe".equals(fieldOf(pick, "block"))
                        && pick.has("blockX") && pick.get("blockX").getAsInt() == x
                        && pick.has("blockY") && pick.get("blockY").getAsInt() == y
                        && pick.has("blockZ") && pick.get("blockZ").getAsInt() == z);

        long formMark = clientEvents().mark();
        bot().input().setKey(-99, true);
        bot().input().setKey(-99, false);
        clientEvents().awaitRecordWithFields(formMark, "lathe_render_ready",
                "the formed client model must be ready", LINK_TICKS,
                "x", String.valueOf(x), "y", String.valueOf(y), "z", String.valueOf(z),
                "complete", "true", "canRender", "true");

        String arming = MachineRenderArming.class.getName();
        int handle = Integer.parseInt(bot().invokeStaticInt(arming, "open", x, y, z, 1)
                .get("returned").getAsString());
        String frame;
        try {
            long snapMark = clientEvents().mark();
            frame = clientEvents().awaitRecordWithFields(snapMark, "machine_render_snapshot",
                    "the real machine renderer must run", LINK_TICKS,
                    "handle", String.valueOf(handle));
        } finally {
            bot().invokeStaticInt(arming, "close", handle);
        }
        requireArranged("the formed lathe must submit model parts from its model file: " + frame,
                Events.number(frame, "parts") > 0
                        && "true".equals(Events.text(frame, "complete"))
                        && "true".equals(Events.text(frame, "ready")));

        closeAnyScreenTheClickOpened();

        aimFromThePlayersEyeAt(x - 1.0D, y - 0.075D, z + 0.5D);
        JsonObject hud = bot().setHudHidden(true);
        JsonObject idle = bot().screenshot("lathe_model_idle_side");

        long poseMark = clientEvents().mark();
        int poseHandle = Integer.parseInt(bot().invokeStaticInt(
                LathePoseArming.class.getName(), "open", 0, x, y, z, 50, 100)
                .get("returned").getAsString());
        JsonObject working;
        try {
            // The screenshot waits for the next drawn frame; the armed pose is applied at that
            // same frame's renderer entry, so the captured frame IS the working-pose frame.
            working = bot().screenshot("lathe_model_working_side");
            clientEvents().awaitRecordWithFields(poseMark, "lathe_pose",
                    "the armed working-pose render must complete", LINK_TICKS,
                    "handle", String.valueOf(poseHandle));
        } finally {
            bot().invokeStaticInt(LathePoseArming.class.getName(), "close", poseHandle);
        }
        bot().setHudHidden(hud != null && hud.has("previous") && hud.get("previous").getAsBoolean());

        requireACapture(idle, "the idle machine's capture");
        requireACapture(working, "the working-pose capture");
        Path keptIdle = TestArtefacts.keepCopy("model-baseline-p3", "lathe_model_idle_side.png",
                Paths.get(idle.get("path").getAsString()));
        scenario().record("picture", keptIdle);
        Path keptWorking = TestArtefacts.keepCopy("model-baseline-p3", "lathe_model_working_side.png",
                Paths.get(working.get("path").getAsString()));
        scenario().record("picture", keptWorking);

        // ── the palette pair: a close 3/4 view under the pre-arranged sea-lantern light ──
        standOnFloorTheClientHolds(x - 2.2D, site.y, z - 2.8D, 0.0F, 0.0F,
                "the close camera north-west of the lathe");
        aimFromThePlayersEyeAt(x - 1.05D, site.y + 0.88D, z + 0.5D);
        JsonObject paletteHud = bot().setHudHidden(true);
        JsonObject paletteIdle = bot().screenshot("lathe_palette_idle");

        long palettePoseMark = clientEvents().mark();
        int palettePoseHandle = Integer.parseInt(bot().invokeStaticInt(
                LathePoseArming.class.getName(), "open", 0, x, y, z, 50, 100)
                .get("returned").getAsString());
        JsonObject paletteWorking;
        String palettePoseRecord;
        try {
            paletteWorking = bot().screenshot("lathe_palette_working");
            palettePoseRecord = clientEvents().awaitRecordWithFields(palettePoseMark, "lathe_pose",
                    "the armed working-pose render must complete", LINK_TICKS,
                    "handle", String.valueOf(palettePoseHandle));
        } finally {
            bot().invokeStaticInt(LathePoseArming.class.getName(), "close", palettePoseHandle);
        }
        JsonObject palettePose = new JsonParser().parse(palettePoseRecord).getAsJsonObject();
        requireArranged("the armed working render must spin the shaft and draw the rod: "
                        + palettePoseRecord,
                palettePose.has("rodDegrees") && !palettePose.get("rodDegrees").isJsonNull()
                        && palettePose.has("shaftDegrees") && !palettePose.get("shaftDegrees").isJsonNull());
        bot().setHudHidden(paletteHud != null && paletteHud.has("previous")
                && paletteHud.get("previous").getAsBoolean());

        requireACapture(paletteIdle, "the lit idle machine's palette capture");
        requireACapture(paletteWorking, "the lit working-pose palette capture");
        Path keptPaletteIdle = TestArtefacts.keepCopy("model-baseline-p3", "lathe_palette_idle.png",
                Paths.get(paletteIdle.get("path").getAsString()));
        scenario().record("picture", keptPaletteIdle);
        Path keptPaletteWorking = TestArtefacts.keepCopy("model-baseline-p3", "lathe_palette_working.png",
                Paths.get(paletteWorking.get("path").getAsString()));
        scenario().record("picture", keptPaletteWorking);
    }

    // ── helpers ────────────────────────────────────────────────────────────────

    /**
     * Aim the standing player's eye at a world point, the way the GUI captures do: read the
     * player's own reported position, add the standing eye height, and set the look from the
     * eye-to-target offsets.
     */
    private void aimFromThePlayersEyeAt(double targetX, double targetY, double targetZ)
            throws Exception {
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

    /**
     * The forming click opens no screen when it forms the machine, but a machine that had already
     * completed on its own would open its window instead — so any screen the click did open is
     * closed on the client's own record before the world is captured. {@code report_state} names
     * "no screen" as an EMPTY string (ForgeTestClientBootstrap: currentScreen == null ? ""), so
     * that is the nothing-open sentinel here.
     */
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

    /** A capture that exists as non-empty pixels taken through the framebuffer path. */
    private void requireACapture(JsonObject shot, String what) {
        requireArranged(what + " produced no picture: " + shot,
                shot != null && shot.has("exists") && shot.get("exists").getAsBoolean()
                        && shot.has("bytes") && shot.get("bytes").getAsLong() > 0L);
        assertTrue(what + " left the framebuffer path, so its pixels are not trustworthy: " + shot,
                shot.has("framebuffer") && shot.get("framebuffer").getAsBoolean());
    }

    /** A string field of a harness reply, or {@code null} when the reply carries none. */
    private static String fieldOf(JsonObject reply, String field) {
        return reply != null && reply.has(field) && reply.get(field).isJsonPrimitive()
                ? reply.get(field).getAsString() : null;
    }
}
