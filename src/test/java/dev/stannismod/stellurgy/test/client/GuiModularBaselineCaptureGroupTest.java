package dev.stannismod.stellurgy.test.client;

import com.github.stannismod.forge.testing.TestArtefacts;
import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.inventory.nav.GuiNavigationComputer;
import dev.stannismod.stellurgy.libvulpes.inventory.GuiModular;
import dev.stannismod.stellurgy.libvulpes.inventory.GuiModularFullScreen;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.Wait;
import net.minecraft.util.math.BlockPos;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;
import org.lwjgl.input.Keyboard;

import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * A read-only CAPTURE INSTRUMENT, not a contract pin: it takes in-game pictures of the GUI screens
 * a player can open today, as the "before" half of a GUI-layer design baseline.
 *
 * <p><b>The tour.</b> The navigation console's own star-map screen — the screen the hyperdrive is
 * read and armed at, a screen of its own rather than a member of the modular family (the drive's
 * own blocks open nothing, by design, so this console IS the hyperdrive GUI a player has today) —
 * plus four screens of the current modular-GUI family, chosen to cover its forms: the flight
 * computer's tabbed console standing over a built drive, a machine window carrying the player's
 * inventory (the guidance computer), the satellite control terminal, and the fullscreen planet
 * selector. Each is opened the way a player opens it: stand near the block, look at it, confirm the
 * crosshair picks it, press the use key through the client's input pipeline.</p>
 *
 * <p><b>What each method asserts</b> is only that the screen was REACHED: the crosshair's own pick,
 * the client's {@code client_gui_opened} record for the expected class, the client's own
 * {@code reportState} naming that screen as open, and a capture that exists as non-empty pixels
 * taken through the framebuffer path. The pictures themselves are the deliverable: each is kept at
 * {@code build/gui-baseline/<name>.png}, copied out of the throwaway game directory before the
 * harness deletes it.</p>
 *
 * <p><b>The anchors the methods name</b> are {@code MECH-IVC-01} for the navigation console — its
 * own screen, opened by its own routing — and {@code MECH-LVP-13}, its opening half, for the four
 * modular-family screens: one handler routes a machine's gui id to the modular-GUI family, and the
 * client shows the family member that id means. That routing is exactly what a reach assertion can
 * redden — a block that stops opening, an id routed to the wrong screen — so each method pins the
 * clause it exercises. The four modular methods together walk three of the five ids ({@code
 * MODULARNOINV}, {@code MODULAR}, {@code MODULARFULLSCREEN}).</p>
 *
 * <p><b>What this class deliberately does NOT pin</b>: module behaviour, button wiring, layout or
 * content of any screen. A regression in those changes a picture, not a verdict here — the reader
 * of the baseline compares the pictures himself. Production code is untouched by this class; the
 * only state it writes is its own platform and machine arrangement inside its scenario plot.</p>
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class GuiModularBaselineCaptureGroupTest extends AbstractSharedClientTest {

    /**
     * One round trip — the use packet in, the open-window packet back — as a ceiling on a thing
     * that happens, in the same order as the base class's own single-packet link ceilings.
     */
    private static final int GUI_OPEN_LINK_BUDGET_TICKS = 200;

    /** The same ceiling for the close: escape is applied on the client's own next tick. */
    private static final int SCREEN_CLOSE_LINK_BUDGET_TICKS = 200;

    /**
     * One second of open time before the picture is taken. The console readouts arrive as a machine
     * packet no event log records, so the dose is what stands between "opened" and "what a player
     * has seen by the time he looks at the screen properly".
     */
    private static final int SETTLE_TICKS_BEFORE_CAPTURE = 20;

    /** The platform's edge: room for the player, the machine, and the drive fixture's walk. */
    private static final int PLATFORM_EDGE = 7;

    /** Vanilla's standing eye height — the point a look is aimed from. */
    private static final double EYE_HEIGHT = 1.62D;

    @Override
    protected String subsystem() {
        return "gui-modular";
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

    // ── the tour ──────────────────────────────────────────────────────────────

    @Pins("MECH-IVC-01")
    @Test
    public void capture01NavigationConsoleTheHyperdriveReadoutToday() throws Exception {
        FixtureSite site = standAPlatformUnder("the navigation console's site");
        BlockPos console = placeTheMachineOn(site, "navigationcomputer",
                "the navigation console must stand on the platform");
        standThePlayerBeforeTheMachine(site, "the player must face the navigation console");
        openThroughTheUseKeyAndCapture(console, "stellurgy:navigationcomputer", GuiNavigationComputer.class,
                "hyperdrive", "the navigation console's screen");
    }

    @Pins("MECH-LVP-13")
    @Test
    public void capture02FlightComputerConsoleTabbedOverABuiltDrive() throws Exception {
        FixtureSite site = standAPlatformUnder("the flight computer's site");
        BlockPos console = new BlockPos(site.x + 3, site.y + 1, site.z + 1);
        Reply drive = arrange("stellurgytest drive build " + site.dim
                + " " + console.getX() + " " + console.getY() + " " + console.getZ()
                + " 4 4 2 1 1");
        scenario().requireArranged("the drive fixture must stand a linked hyperdrive family: "
                + drive.raw(), drive.ok() && drive.integer("capacitors") > 0);
        standThePlayerBeforeTheMachine(site, "the player must face the flight computer");
        openThroughTheUseKeyAndCapture(console, "stellurgy:advancedflightcomputer",
                GuiModular.class, "guimodular-advancedflightcomputer",
                "the flight computer's console");
    }

    @Pins("MECH-LVP-13")
    @Test
    public void capture03GuidanceComputerAWindowWithThePlayersInventory() throws Exception {
        FixtureSite site = standAPlatformUnder("the guidance computer's site");
        BlockPos machine = placeTheMachineOn(site, "guidancecomputer",
                "the guidance computer must stand on the platform");
        standThePlayerBeforeTheMachine(site, "the player must face the guidance computer");
        openThroughTheUseKeyAndCapture(machine, "stellurgy:guidancecomputer", GuiModular.class,
                "guimodular-guidancecomputer", "the guidance computer's screen");
    }

    @Pins("MECH-LVP-13")
    @Test
    public void capture04SatelliteControlTerminal() throws Exception {
        FixtureSite site = standAPlatformUnder("the satellite terminal's site");
        BlockPos machine = placeTheMachineOn(site, "satellitecontrolcenter",
                "the satellite control terminal must stand on the platform");
        standThePlayerBeforeTheMachine(site, "the player must face the satellite terminal");
        openThroughTheUseKeyAndCapture(machine, "stellurgy:satellitecontrolcenter",
                GuiModular.class, "guimodular-satellitecontrolcenter",
                "the satellite control terminal's screen");
    }

    @Pins("MECH-LVP-13")
    @Test
    public void capture05PlanetSelectorTheFullscreenForm() throws Exception {
        FixtureSite site = standAPlatformUnder("the planet selector's site");
        BlockPos machine = placeTheMachineOn(site, "planetselector",
                "the planet selector must stand on the platform");
        standThePlayerBeforeTheMachine(site, "the player must face the planet selector");
        openThroughTheUseKeyAndCapture(machine, "stellurgy:planetselector",
                GuiModularFullScreen.class, "guimodular-planetselector",
                "the planet selector's screen");
    }

    // ── the arrangement ───────────────────────────────────────────────────────

    /**
     * Lay this scenario's platform: a stone plate in the open-air band, with the working volume
     * around it asserted empty first. The plot is open air, and a use key needs the player standing
     * on something solid within reach of the block he is about to click.
     */
    private FixtureSite standAPlatformUnder(String what) throws Exception {
        FixtureSite site = site();
        Events.Probe probe = command -> arrange(command).raw();
        site.requireClear(probe, 8, 8, what + " — the working volume must start empty");
        Reply floor = arrange("stellurgytest fill " + site.dim
                + " " + site.x + " " + site.y + " " + site.z
                + " " + (site.x + PLATFORM_EDGE - 1) + " " + site.y + " "
                + (site.z + PLATFORM_EDGE - 1)
                + " minecraft:stone");
        scenario().requireArranged(what + " — the platform did not lay cleanly: " + floor.raw(),
                floor.ok() && floor.integer("placed") == PLATFORM_EDGE * PLATFORM_EDGE);
        return site;
    }

    /**
     * Put the machine block on the platform through the probe's own placement path (a sneaking
     * player's use on the platform's top face, the call a real placement packet reaches — a
     * production entry, which is why the verb is sent in the ACT role), and premise-check what
     * stands there afterwards off the world, not off the reply's say-so alone. The id is the
     * registry path as the game holds it, all lower case: a {@code ResourceLocation} lower-cases
     * its path at construction, so the camel-case spelling a field carries never equals the
     * registry name the world answers with.
     */
    private BlockPos placeTheMachineOn(FixtureSite site, String machineId, String what)
            throws Exception {
        BlockPos machine = new BlockPos(site.x + 3, site.y + 1, site.z + 1);
        Reply placed = act("stellurgytest block place " + site.dim
                + " " + machine.getX() + " " + machine.getY() + " " + machine.getZ()
                + " stellurgy:" + machineId + " 0 0");
        scenario().requireArranged(what + ": " + placed.raw(),
                placed.ok() && ("stellurgy:" + machineId).equals(placed.text("block")));
        return machine;
    }

    /** Stand the player on the platform facing the machine's side of it, with an empty hand. */
    private void standThePlayerBeforeTheMachine(FixtureSite site, String what) throws Exception {
        standOnFloorTheClientHolds(site.x + 3.5D, site.y + 1, site.z + 4.5D, 180.0F, 30.0F, what);
        emptyTheHandOnClient(what + " — an empty hand, so the use key reaches the machine");
    }

    // ── the act, the reach and the capture ────────────────────────────────────

    /**
     * Open the machine's screen the way a player does and take its picture.
     *
     * <p>The chain: aim at the machine's centre from where the player actually stands; confirm the
     * crosshair's own pick names the machine (a premise, not a verdict); press the use key through
     * the input pipeline; wait on the client's own {@code client_gui_opened} record for the
     * expected screen class; read the client's own naming of what is open. Then the capture: hide
     * the HUD (a player's own F1 state; the chat overlay and toasts otherwise differ between
     * frames), read the drawn frame, keep the picture outside the throwaway game directory, and put
     * the HUD back. Escape closes the screen, on its own record.</p>
     */
    @Wait(shape = Wait.Shape.EXPERIMENT,
            at = "advanceServerAndClient(SETTLE_TICKS_BEFORE_CAPTURE)",
            why = "the console readouts arrive as a machine packet the client's event log does not"
                    + " record, so no published record can close this wait. The number is the DOSE"
                    + " of open time the console receives before its picture — one second, the"
                    + " state a player has seen by the time he is looking at the screen properly")
    private void openThroughTheUseKeyAndCapture(BlockPos machine, String registryId,
            Class<?> guiClass, String pngName, String what) throws Exception {
        JsonObject self = bot().reportState();
        scenario().requireArranged(what + " — no player position to aim from: " + self,
                self != null && self.has("playerX") && self.has("playerY") && self.has("playerZ"));
        double eyeX = self.get("playerX").getAsDouble();
        double eyeY = self.get("playerY").getAsDouble() + EYE_HEIGHT;
        double eyeZ = self.get("playerZ").getAsDouble();
        double dx = machine.getX() + 0.5D - eyeX;
        double dy = machine.getY() + 0.5D - eyeY;
        double dz = machine.getZ() + 0.5D - eyeZ;
        bot().input().setLook(
                (float) Math.toDegrees(Math.atan2(-dx, dz)),
                (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz))));
        JsonObject pick = bot().reportMouseOver();
        scenario().requireArranged(what + " — the crosshair does not pick the machine: " + pick,
                pick != null && "BLOCK".equals(fieldOf(pick, "typeOfHit"))
                        && registryId.equals(fieldOf(pick, "block"))
                        && pick.has("blockX") && pick.get("blockX").getAsInt() == machine.getX()
                        && pick.has("blockY") && pick.get("blockY").getAsInt() == machine.getY()
                        && pick.has("blockZ") && pick.get("blockZ").getAsInt() == machine.getZ());
        long openMark = clientEvents().mark();
        bot().input().setKey(-99, true);
        bot().input().setKey(-99, false);
        clientEvents().awaitMatching(openMark, "client_gui_opened",
                seen -> Events.anyRecordHasAll(seen,
                        "gui", guiClass.getSimpleName(), "cancelled", "false"),
                "opening " + guiClass.getSimpleName(),
                what + " — the use key on the machine must open its screen on THIS client",
                GUI_OPEN_LINK_BUDGET_TICKS);
        JsonObject state = bot().reportState();
        assertEquals(what + " — the client is not showing the machine's screen: " + state,
                guiClass.getName(), fieldOf(state, "screen"));

        advanceServerAndClient(SETTLE_TICKS_BEFORE_CAPTURE);

        JsonObject hud = bot().setHudHidden(true);
        JsonObject shot = bot().screenshot(pngName);
        bot().setHudHidden(hud != null && hud.has("previous") && hud.get("previous").getAsBoolean());
        scenario().requireArranged(what + " — the capture produced no picture: " + shot,
                shot != null && shot.has("exists") && shot.get("exists").getAsBoolean()
                        && shot.has("bytes") && shot.get("bytes").getAsLong() > 0L);
        assertTrue(what + " — the capture left the framebuffer path, so its pixels are not"
                + " trustworthy: " + shot,
                shot.has("framebuffer") && shot.get("framebuffer").getAsBoolean());
        Path kept = TestArtefacts.keepCopy("gui-baseline", pngName + ".png",
                Paths.get(shot.get("path").getAsString()));
        scenario().record("picture", kept);

        long closeMark = clientEvents().mark();
        bot().input().pressScreenKey(Keyboard.KEY_ESCAPE);
        clientEvents().awaitMatching(closeMark, "client_gui_opened",
                seen -> Events.anyRecordHas(seen, "gui", "none"),
                "closing the screen",
                what + " — escape must close the machine's screen on THIS client",
                SCREEN_CLOSE_LINK_BUDGET_TICKS);
    }

    /** A string field of a harness reply, or {@code null} when the reply carries none. */
    private static String fieldOf(JsonObject reply, String field) {
        return reply != null && reply.has(field) && reply.get(field).isJsonPrimitive()
                ? reply.get(field).getAsString() : null;
    }
}
