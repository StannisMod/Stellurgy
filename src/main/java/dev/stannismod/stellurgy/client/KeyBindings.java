package dev.stannismod.stellurgy.client;

import dev.stannismod.stellurgy.Stellurgy;
import dev.stannismod.stellurgy.api.*;
import dev.stannismod.stellurgy.command.test.TestProbeCommandRegistration;
import dev.stannismod.stellurgy.entity.EntityHoverCraft;
import dev.stannismod.stellurgy.entity.EntityRocket;
import dev.stannismod.stellurgy.integration.vs.VSIntegration;
import dev.stannismod.stellurgy.libvulpes.LibVulpes;
import dev.stannismod.stellurgy.libvulpes.interfaces.INetworkEntity;
import dev.stannismod.stellurgy.libvulpes.network.PacketChangeKeyState;
import dev.stannismod.stellurgy.libvulpes.network.PacketEntity;
import dev.stannismod.stellurgy.libvulpes.network.PacketHandler;
import dev.stannismod.stellurgy.libvulpes.network.PacketMachine;
import dev.stannismod.stellurgy.libvulpes.util.InputSyncHandler;
import dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer;
import dev.stannismod.stellurgy.tile.TilePilotSeat;
import dev.stannismod.stellurgy.libvulpes.util.JetpackKeys;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.fml.client.FMLClientHandler;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.InputEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import org.lwjgl.input.Keyboard;

/**
 * Every static field of this type is effectively final, process lifetime: built once at class initialisation.
 */
@SideOnly(Side.CLIENT)
public class KeyBindings {

    //static KeyBinding launch = new KeyBinding("Launch", Keyboard.KEY_SPACE, "key.controls." + Constants.modId);
    static final KeyBinding toggleJetpack = new KeyBinding(LibVulpes.proxy.getLocalizedString("key.toggleJetpack"), Keyboard.KEY_X, LibVulpes.proxy.getLocalizedString("key.controls." + Constants.modId));
    static final KeyBinding openRocketUI = new KeyBinding(LibVulpes.proxy.getLocalizedString("key.openRocketUI"), Keyboard.KEY_C, LibVulpes.proxy.getLocalizedString("key.controls." + Constants.modId));
    static final KeyBinding toggleRCS = new KeyBinding(LibVulpes.proxy.getLocalizedString("key.togglercs"), Keyboard.KEY_R, LibVulpes.proxy.getLocalizedString("key.controls." + Constants.modId));
    static final KeyBinding turnRocketLeft = new KeyBinding(LibVulpes.proxy.getLocalizedString("key.turnRocketLeft"), Keyboard.KEY_A, LibVulpes.proxy.getLocalizedString("key.controls." + Constants.modId));
    static final KeyBinding turnRocketRight = new KeyBinding(LibVulpes.proxy.getLocalizedString("key.turnRocketRight"), Keyboard.KEY_D, LibVulpes.proxy.getLocalizedString("key.controls." + Constants.modId));
    static final KeyBinding turnRocketUp = new KeyBinding(LibVulpes.proxy.getLocalizedString("key.turnRocketUp"), Keyboard.KEY_Z, LibVulpes.proxy.getLocalizedString("key.controls." + Constants.modId));
    static final KeyBinding turnRocketDown = new KeyBinding(LibVulpes.proxy.getLocalizedString("key.turnRocketDown"), Keyboard.KEY_X, LibVulpes.proxy.getLocalizedString("key.controls." + Constants.modId));
    static final KeyBinding toggleFlightMode = new KeyBinding(LibVulpes.proxy.getLocalizedString("key.toggleFlightMode"), Keyboard.KEY_M, LibVulpes.proxy.getLocalizedString("key.controls." + Constants.modId));
    // Free Flight lateral strafe (nose-relative). Q/E — share defaults with vanilla drop/inventory (resolved by StellurgyKeyConflictContext).
    static final KeyBinding strafeLeft  = new KeyBinding(LibVulpes.proxy.getLocalizedString("key.strafeLeft"),  Keyboard.KEY_Q, LibVulpes.proxy.getLocalizedString("key.controls." + Constants.modId));
    static final KeyBinding strafeRight = new KeyBinding(LibVulpes.proxy.getLocalizedString("key.strafeRight"), Keyboard.KEY_E, LibVulpes.proxy.getLocalizedString("key.controls." + Constants.modId));
    // Free Flight vertical along the craft's up axis. R/F — R shares with toggleRCS, F with vanilla swap-hands (resolved by StellurgyKeyConflictContext).
    static final KeyBinding flightVerticalUp   = new KeyBinding(LibVulpes.proxy.getLocalizedString("key.flightVerticalUp"),   Keyboard.KEY_R, LibVulpes.proxy.getLocalizedString("key.controls." + Constants.modId));
    static final KeyBinding flightVerticalDown = new KeyBinding(LibVulpes.proxy.getLocalizedString("key.flightVerticalDown"), Keyboard.KEY_F, LibVulpes.proxy.getLocalizedString("key.controls." + Constants.modId));
    static final KeyBinding flightAssistToggle  = new KeyBinding(LibVulpes.proxy.getLocalizedString("key.flightAssistToggle"),  Keyboard.KEY_N, LibVulpes.proxy.getLocalizedString("key.controls." + Constants.modId));
    // Tier-2 auto-takeoff autopilot (diagonal climb to orbit). K — unbound in vanilla, so no conflict.
    static final KeyBinding autoTakeoffToggle   = new KeyBinding(LibVulpes.proxy.getLocalizedString("key.autoTakeoffToggle"),   Keyboard.KEY_K, LibVulpes.proxy.getLocalizedString("key.controls." + Constants.modId));
    /** The helm's jump key: commits the destination armed at the navigation computer, and aborts a
     *  wind-up already running. Both directions on one key, because they are the same decision. */
    /** OWNER: the CLIENT — a key binding is registered once with the client's key registry, which
     *  then owns it for the launch; the object here is the same one that registry holds, and the
     *  binding's own pressed-state is read through it. A dedicated server never touches this class. */
    private static final KeyBinding jumpTrigger  = new KeyBinding(LibVulpes.proxy.getLocalizedString("key.jumpTrigger"),         Keyboard.KEY_J, LibVulpes.proxy.getLocalizedString("key.controls." + Constants.modId));

    /** The jump key's display name (modifier-aware, e.g. "J"), for hints drawn on the navigation console. */
    public static String jumpTriggerDisplayName() {
        return jumpTrigger.getDisplayName();
    }
    /** The helm's target key: names the ship ahead as this ship's batteries' target. T — shares with
     *  vanilla chat, which it takes over only while piloting (resolved by StellurgyKeyConflictContext).
     *  OWNER: the CLIENT, as for {@link #jumpTrigger}: the client's key registry holds this same object
     *  for the launch. Approved by the maintainer 2026-10-05 under the rule for registration holders. */
    private static final KeyBinding designateShip = new KeyBinding(LibVulpes.proxy.getLocalizedString("key.designateShip"), Keyboard.KEY_T, LibVulpes.proxy.getLocalizedString("key.controls." + Constants.modId));
    /** Deflection added per degree of mouse movement (≈ full deflection at 25°). */
    private static final float FF_CURSOR_SENS = 0.04f;
    /** Centre deadzone: |deflection| below this reads as zero (no drift at rest). */
    private static final float FF_CURSOR_DEADZONE = 0.05f;

    /** Apply the centre deadzone to a deflection component. */
    private static float deadzone(float v) {
        return Math.abs(v) < FF_CURSOR_DEADZONE ? 0f : v;
    }

    /**
     * The command of the craft the local player is piloting, or {@code null} when he pilots none: a
     * rocket he rides, or the flight computer of the ship whose helm he sits at.
     */
    private static PilotCommand pilotedCommand() {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.player == null) {
            return null;
        }
        if (mc.player.getRidingEntity() instanceof EntityRocket) {
            return ((EntityRocket) mc.player.getRidingEntity()).pilotCommand();
        }
        TilePilotSeat seat = TilePilotSeat.forShipPilot(mc.player.getRidingEntity(), mc.world);
        TileAdvancedFlightComputer computer = seat == null ? null : seat.getFlightComputer();
        return computer == null ? null : computer.pilotCommand();
    }

    /** Current flight-cursor deflection (X = roll, Y = pitch), for the HUD; zero when nothing is piloted. */
    public static float flightCursorX() {
        PilotCommand command = pilotedCommand();
        return command == null ? 0f : command.cursorX;
    }

    public static float flightCursorY() {
        PilotCommand command = pilotedCommand();
        return command == null ? 0f : command.cursorY;
    }

    /** partialTicks-interpolated cursor deflection for smooth per-frame HUD draw. */
    public static float flightCursorX(float partialTicks) {
        PilotCommand command = pilotedCommand();
        return command == null ? 0f : command.cursorX(partialTicks);
    }

    public static float flightCursorY(float partialTicks) {
        PilotCommand command = pilotedCommand();
        return command == null ? 0f : command.cursorY(partialTicks);
    }

    /** True once the camera has been pinned to the craft this flight — gates
     *  the frame-time lock telemetry in RocketEventHandler so pre-takeoff
     *  frames (arbitrary look) don't pollute it. */
    public static boolean isCameraPinnedThisFlight() {
        Minecraft mc = Minecraft.getMinecraft();
        return mc != null && mc.player != null && PilotInput.of(mc.player).cameraPinValid;
    }

    // ---- Engine-start ritual -------------------------------
    /** Ticks the jump key must be held (pre-flight, FF mode) to start the engines. */
    public static final int ENGINE_START_HOLD_TICKS = 60;

    /** The commanded yaw-axis turn rate of the current tick, [-1,1], for the HUD turn-rate dot. */
    public static float hudYawRate() {
        PilotCommand command = pilotedCommand();
        return command == null ? 0f : command.yawRate;
    }

    /** The commanded pitch rate of the current tick, [-1,1], for the HUD turn-rate dot. */
    public static float hudPitchRate() {
        PilotCommand command = pilotedCommand();
        return command == null ? 0f : command.pitchRate;
    }

    /** Guards shared by the two PosLook hooks: a pinned FF flight on the MC thread. */
    private static EntityRocket pinnedFlightCraft() {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.player == null || !PilotInput.of(mc.player).cameraPinValid) return null;
        if (!mc.isCallingFromMinecraftThread()) return null; // netty-thread early return path
        if (!(mc.player.getRidingEntity() instanceof EntityRocket)) return null;
        EntityRocket rocket = (EntityRocket) mc.player.getRidingEntity();
        return (rocket.isFreeFlight() && rocket.isInFlight()) ? rocket : null;
    }

    /**
     * The camera-pinned tier-2 ship attitude as Euler {yaw, pitch, roll}, or null when the client
     * is not piloting a ship (or off the MC thread). The tier-2 analogue of
     * {@link #pinnedFlightCraft()}: it lets the PosLook re-pin below keep the ship pilot's cursor
     * baseline consistent against the vanilla riding echo, exactly as for the rocket.
     */
    private static float[] pinnedShipEuler() {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.player == null) return null;
        if (!mc.isCallingFromMinecraftThread()) return null;
        TilePilotSeat seat = TilePilotSeat.forShipPilot(mc.player.getRidingEntity(), mc.world);
        if (seat == null) return null;
        FreeFlightPhysics.Quat attitude = VSIntegration.getShipAttitude(mc.world, seat.getPos());
        return attitude == null ? null : FreeFlightPhysics.eulerFromQuat(attitude);
    }

    /**
     * PosLook HEAD hook: capture the mouse motion accumulated since the last
     * camera pin BEFORE the vanilla handler overwrites the player rotation
     * with the riding echo's ~1-RTT-stale values. Without this, every echo
     * (which arrives about once per tick while riding) destroys the pending
     * swipe — imperceptible drops for a human moving the mouse continuously,
     * but it eats discrete injected swipes wholesale.
     */
    public static void captureMouseBeforeTeleport() {
        EntityPlayerSP player = Minecraft.getMinecraft() == null ? null : Minecraft.getMinecraft().player;
        if (player == null) return;
        // Gated on an FF-pinned craft - a rocket OR a tier-2 ship pilot; a no-op otherwise.
        if (pinnedFlightCraft() == null && pinnedShipEuler() == null) return;
        PilotInput input = PilotInput.of(player);
        input.pendingMouseYaw   = net.minecraft.util.math.MathHelper.wrapDegrees(player.rotationYaw - input.lastPinnedYaw);
        input.pendingMousePitch = player.rotationPitch - input.lastPinnedPitch;
        input.teleportCaptureArmed = true;
    }

    /**
     * PosLook RETURN hook — undo the vanilla riding echo. While a player
     * rides, the server answers every position report with an
     * SPacketPlayerPosLook carrying the rotation the client sent ~1 RTT ago;
     * with the camera hard-locked to a turning craft that snaps the view back
     * by (turn rate × latency) — a visible per-frame hiccup. Re-pin the camera
     * to the craft, re-apply the mouse motion captured at HEAD on top, and
     * keep the delta baseline at the pin so the next tick still reads pure
     * mouse motion (no feedback).
     */
    public static void repinCameraAfterTeleport() {
        EntityRocket rocket = pinnedFlightCraft();
        float[] shipEuler = rocket == null ? pinnedShipEuler() : null;
        if (rocket == null && shipEuler == null) return;
        EntityPlayerSP player = Minecraft.getMinecraft().player;
        PilotInput pilot = PilotInput.of(player);
        float pendYaw   = pilot.teleportCaptureArmed ? pilot.pendingMouseYaw   : 0f;
        float pendPitch = pilot.teleportCaptureArmed ? pilot.pendingMousePitch : 0f;
        pilot.teleportCaptureArmed = false;
        // Re-pin to the craft attitude (the rocket's live rotation, or the ship's sampled Euler).
        float yaw, prevYaw, pitch, prevPitch;
        if (rocket != null) {
            yaw = rocket.rotationYaw;   prevYaw = rocket.prevRotationYaw;
            pitch = rocket.rotationPitch; prevPitch = rocket.prevRotationPitch;
        } else {
            yaw = prevYaw = shipEuler[0];
            pitch = prevPitch = shipEuler[1];
        }
        player.rotationYaw       = yaw + pendYaw;
        player.prevRotationYaw   = prevYaw + pendYaw;
        player.rotationPitch     = pitch + pendPitch;
        player.prevRotationPitch = prevPitch + pendPitch;
        pilot.lastPinnedYaw   = yaw;
        pilot.lastPinnedPitch = pitch;
    }

    /** Harness-only ([FF-TRACE/K]) client keybind log; pass -Dstellurgy.tests=true. */
    private static void kbTrace(String msg) {
        if (TestProbeCommandRegistration.isTestMode()) {
            Stellurgy.logger.info("[FF-TRACE/K] " + msg);
        }
    }

    public static void init() {
        //ClientRegistry.registerKeyBinding(launch);
        ClientRegistry.registerKeyBinding(toggleJetpack);
        ClientRegistry.registerKeyBinding(openRocketUI);
        ClientRegistry.registerKeyBinding(toggleRCS);
        ClientRegistry.registerKeyBinding(turnRocketRight);
        ClientRegistry.registerKeyBinding(turnRocketLeft);
        ClientRegistry.registerKeyBinding(turnRocketUp);
        ClientRegistry.registerKeyBinding(turnRocketDown);
        ClientRegistry.registerKeyBinding(toggleFlightMode);
        ClientRegistry.registerKeyBinding(strafeLeft);
        ClientRegistry.registerKeyBinding(strafeRight);
        ClientRegistry.registerKeyBinding(flightVerticalUp);
        ClientRegistry.registerKeyBinding(flightVerticalDown);
        ClientRegistry.registerKeyBinding(flightAssistToggle);
        ClientRegistry.registerKeyBinding(autoTakeoffToggle);
        ClientRegistry.registerKeyBinding(jumpTrigger);
        ClientRegistry.registerKeyBinding(designateShip);
        scopeSteeringKeysToCockpit();
    }

    /**
     * Resolve the steering-key conflicts with vanilla (and the internal X dup)
     * via mutually-exclusive {@link StellurgyKeyConflictContext}s instead of rebinding:
     * the Stellurgy steering keys only fire while piloting, the vanilla keys they share
     * a default with only fire otherwise. See {@link StellurgyKeyConflictContext} for
     * why this resolves both the runtime double-fire and the Controls-screen
     * conflict warning.
     */
    private static void scopeSteeringKeysToCockpit() {
        // Stellurgy craft-steering keys: active only while piloting a Stellurgy craft.
        turnRocketLeft.setKeyConflictContext(StellurgyKeyConflictContext.PILOTING);   // A — yaw
        turnRocketRight.setKeyConflictContext(StellurgyKeyConflictContext.PILOTING);  // D — yaw
        turnRocketUp.setKeyConflictContext(StellurgyKeyConflictContext.PILOTING);     // Z — classic up (unused in FF)
        turnRocketDown.setKeyConflictContext(StellurgyKeyConflictContext.PILOTING);   // X — classic down / FF throttle-cut
        strafeLeft.setKeyConflictContext(StellurgyKeyConflictContext.PILOTING);       // Q — strafe
        strafeRight.setKeyConflictContext(StellurgyKeyConflictContext.PILOTING);      // E — strafe
        flightVerticalUp.setKeyConflictContext(StellurgyKeyConflictContext.PILOTING);   // R — vertical
        flightVerticalDown.setKeyConflictContext(StellurgyKeyConflictContext.PILOTING); // F — vertical
        designateShip.setKeyConflictContext(StellurgyKeyConflictContext.PILOTING);     // T — designate
        // Stellurgy keys that share a key with another Stellurgy action get the complement, so
        // the cockpit binding wins while piloting and the other works on foot:
        //  X = jetpack toggle (foot) vs throttle-cut (cockpit),
        //  R = RCS toggle (foot) vs vertical-up (cockpit).
        toggleJetpack.setKeyConflictContext(StellurgyKeyConflictContext.NOT_PILOTING);
        toggleRCS.setKeyConflictContext(StellurgyKeyConflictContext.NOT_PILOTING);

        // Pair the overridden vanilla keys with the complement so exactly one
        // binding is active per shared key (no double-fire, no GUI conflict).
        // Movement forward/back/sneak are intentionally left alone — Free Flight
        // reuses them and they never carry a Stellurgy binding of their own.
        GameSettings gs = Minecraft.getMinecraft() != null
                ? Minecraft.getMinecraft().gameSettings : null;
        if (gs != null) {
            gs.keyBindInventory.setKeyConflictContext(StellurgyKeyConflictContext.NOT_PILOTING); // E vs strafe-right
            gs.keyBindDrop.setKeyConflictContext(StellurgyKeyConflictContext.NOT_PILOTING);      // Q vs strafe-left
            gs.keyBindLeft.setKeyConflictContext(StellurgyKeyConflictContext.NOT_PILOTING);      // A vs yaw-left
            gs.keyBindRight.setKeyConflictContext(StellurgyKeyConflictContext.NOT_PILOTING);     // D vs yaw-right
            gs.keyBindSwapHands.setKeyConflictContext(StellurgyKeyConflictContext.NOT_PILOTING); // F vs vertical-down
            gs.keyBindChat.setKeyConflictContext(StellurgyKeyConflictContext.NOT_PILOTING);      // T vs designate
            // The cursor does nothing to the world from the helm: no blow, no block broken or
            // placed, no use, no pick. A pilot's mouse steers the flight cursor, and a stray click
            // that took a block out of his own hull is not a control anybody meant to give him.
            gs.keyBindAttack.setKeyConflictContext(StellurgyKeyConflictContext.NOT_PILOTING);
            gs.keyBindUseItem.setKeyConflictContext(StellurgyKeyConflictContext.NOT_PILOTING);
            gs.keyBindPickBlock.setKeyConflictContext(StellurgyKeyConflictContext.NOT_PILOTING);
        }
    }
    //Getters for keybindings
    public static KeyBinding getOpenRocketUI() {
        return openRocketUI;
    }

    private static String key(KeyBinding binding) {
        return GameSettings.getKeyDisplayString(binding.getKeyCode());
    }

    /**
     * Localised Free Flight HUD lines: a mode indicator plus a control legend
     * with the player's actual bound keys. Pre-launch shows how to launch /
     * switch mode; in-flight shows the steering legend + Flight Assist state.
     * Client-only (reads GameSettings + I18n).
     */
    /** One signed body-frame pair "setpoint/actual" for the HUD vector line. */
    private static String vecPair(double sp, double act) {
        return String.format("%+.2f/%+.2f", sp, act);
    }

    /**
     * The Free Flight HUD text, backend-agnostic: driven by a {@link FreeFlightHudState} snapshot
     * so the SAME lines serve a tier-1 rocket and a tier-2 ship. The active title carries the
     * craft tier; the velocity vector + speed lines appear only when the backend supplies velocity
     * ({@link FreeFlightHudState#hasVelocity}).
     */
    public static java.util.List<String> freeFlightHudLines(FreeFlightHudState state) {
        GameSettings gs = Minecraft.getMinecraft().gameSettings;
        PilotInput input = PilotInput.of(Minecraft.getMinecraft().player);
        int engineStartHoldTicks = input.engineStartHoldTicks;
        int engineFlashTicks = input.engineFlashTicks;
        boolean engineFlashStarted = input.engineFlashStarted;
        java.util.List<String> lines = new java.util.ArrayList<>();
        if (!state.inFlight) {
            // Pre-flight is a tier-1 rocket concept (the engine-start ritual). A tier-2 ship is
            // always "in flight" while seated, so it never reaches this branch.
            lines.add(I18n.format("msg.ff.hud.title"));
            // Engine state: off -> how to start; mid-hold -> progress.
            if (engineStartHoldTicks > 0) {
                lines.add(I18n.format("msg.ff.hud.engines.starting",
                        engineStartHoldTicks * 100 / ENGINE_START_HOLD_TICKS));
            } else if (engineFlashTicks > 0 && !engineFlashStarted) {
                lines.add(I18n.format("msg.ff.engines.stopped"));
            } else {
                lines.add(I18n.format("msg.ff.hud.engines.off", key(gs.keyBindJump)));
            }
            lines.add(I18n.format("msg.ff.hud.prelaunch", key(toggleFlightMode)));
            return lines;
        }
        // Active title: FA state + the craft tier (1 = rocket, 2 = ship).
        lines.add(I18n.format("msg.ff.hud.active",
                        I18n.format(state.flightAssistOn ? "msg.ff.hud.fa.on" : "msg.ff.hud.fa.off"))
                + " " + I18n.format("msg.ff.hud.tier", state.tier));
        lines.add(engineFlashTicks > 0 && engineFlashStarted
                ? I18n.format("msg.ff.engines.started")
                : I18n.format("msg.ff.hud.engines.on"));
        lines.add(I18n.format("msg.ff.hud.move",   key(gs.keyBindForward), key(gs.keyBindBack)));
        lines.add(I18n.format("msg.ff.hud.strafe", key(strafeLeft),        key(strafeRight)));
        lines.add(I18n.format("msg.ff.hud.vert",   key(flightVerticalUp),  key(flightVerticalDown)));
        lines.add(I18n.format("msg.ff.hud.yaw",    key(turnRocketLeft),    key(turnRocketRight)));
        lines.add(I18n.format("msg.ff.hud.pitchmouse"));
        lines.add(I18n.format("msg.ff.hud.cut",    key(turnRocketDown)));
        lines.add(I18n.format("msg.ff.hud.brake",  key(gs.keyBindSneak)));
        lines.add(I18n.format("msg.ff.hud.assist", key(flightAssistToggle)));

        // Per-axis vector readout: body-frame setpoint vs actual velocity, blocks/tick — the
        // textual twin of the graphic bars (and what the client e2e reads). Only when the backend
        // supplies velocity; FA off shows the actual only.
        if (state.hasVelocity) {
            if (state.flightAssistOn) {
                lines.add(I18n.format("msg.ff.hud.vector",
                        vecPair(state.faForward, state.bodyForward),
                        vecPair(state.faRight,   state.bodyRight),
                        vecPair(state.faUp,      state.bodyUp)));
            } else {
                lines.add(I18n.format("msg.ff.hud.vector",
                        String.format("%+.2f", state.bodyForward),
                        String.format("%+.2f", state.bodyRight),
                        String.format("%+.2f", state.bodyUp)));
            }
            lines.add(I18n.format("msg.ff.hud.speed", String.format("%.1f", state.speed() * 20.0)));
        }
        if (state.flightComputer != null) {
            lines.addAll(ShipReadoutText.hud(state.flightComputer.clientReadout(),
                    state.flightComputer.clientSaturated(), state.flightComputer.clientWheelFill()));
        }
        lines.addAll(driveHudLines(state));
        return lines;
    }

    /**
     * The drive block of the HUD: what the jump key is, what the capacitor is doing, and — while a
     * jump is under way — which phase of it the ship is in.
     *
     * <p>Its reason for existing is discoverability. A pilot who has built a drive, aimed and armed
     * at the console has no way to learn from the game that the act of jumping exists at all: the
     * key is a keybinding and nothing in the world names it. So the key is printed from its LIVE
     * binding rather than as a letter, and a rebound key shows its new one.</p>
     *
     * <p>Nothing here shows a distance or an ETA. The crew gets a PHASE, which needs no tick-by-tick
     * agreement with the server and cannot stutter; a jump is a journey, not a progress bar.</p>
     */
    private static java.util.List<String> driveHudLines(FreeFlightHudState state) {
        java.util.List<String> lines = new java.util.ArrayList<>();
        if (state.transitPhase > 0) {
            // In flight: the drive is spent and the helm is dead, so the readouts below would only
            // say so at length. The phase is the whole story.
            lines.add(I18n.format("msg.ff.hud.transit." + transitPhaseKey(state.transitPhase)));
            return lines;
        }
        if (state.driveState <= 0) {
            return lines; // no drive aboard (a rocket, or a ship that has not built one)
        }
        if (state.spoolTicks > 0) {
            // The abort window is the one moment the pilot MUST act, so it says both things at once:
            // how long is left, and that the same key stops it.
            lines.add(I18n.format("msg.ff.hud.drive.spooling",
                    String.format("%.1f", state.spoolTicks / 20.0), key(jumpTrigger)));
            return lines;
        }
        lines.add(I18n.format(state.driveState >= 2 ? "msg.ff.hud.drive.armed" : "msg.ff.hud.drive.idle",
                key(jumpTrigger), (int) Math.round(state.driveCharge * 100.0)));
        return lines;
    }

    /** Lang suffix for a {@code ShipTransitManager.Phase} ordinal. */
    private static String transitPhaseKey(int phase) {
        switch (phase) {
            case 1:  return "departing";
            case 3:  return "arriving";
            default: return "cruising";
        }
    }

    /**
     * Free Flight steering is sampled every client tick (not just on key
     * transitions) and dispatched when the intent changes. This is what makes a
     * held key keep thrusting after {@code isInFlight} replicates to the client,
     * and lets the pilot hold a direction continuously.
     */
    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;

        final Minecraft mc = Minecraft.getMinecraft();
        final EntityPlayerSP player = mc.player;
        // Deck-frame look glue for a walking crew member, BEFORE the GUI gate: the ship keeps
        // turning under him while he reads a chest, and his world aim must keep following the
        // deck even when the mouse is captured by a screen.
        if (player != null) {
            DeckLook.clientTick(player);
            if (mc.getConnection() != null) {
                dev.stannismod.stellurgy.integration.vs.DeckVehicleCorrections.clientTick(player.world,
                        player.getLowestRidingEntity(), mc.getConnection()::handleMoveVehicle);
            }
            // Pending dismount seed: apply the queued deck capture the moment the body's transient
            // exclusion (the post-dismount riding tail) clears. Driven here, per client tick, so
            // the seed does not depend on packet timing.
            dev.stannismod.stellurgy.integration.vs.DeckBoarding.clientTickPendingSeed(player);
            dev.stannismod.stellurgy.integration.vs.DeckBoarding.clientTickPendingMountSeeds(player.world);
            // Subspace census: record every tick what the CLIENT world holds at the nearby ship's
            // subspace coordinates. Sampled here, not in the travel hook, so it keeps reporting
            // through the phases where the client is NOT resolving (server-held fallback) - which
            // is exactly when the question "does this client even have the ship's chunks?" matters.
            dev.stannismod.stellurgy.integration.vs.DeckBoarding.clientCensusTick(player);
            // Sampled per tick, not on KeyInputEvent: opening a GUI while R is physically held must
            // still clear the server flag, and a state packet is not a pilot command edge.
            boolean rDownNow = Keyboard.isKeyDown(Keyboard.KEY_R) && mc.currentScreen == null;
            if (rDownNow != ((JetpackKeys) player).stellurgy$isRDown()) {
                InputSyncHandler.updateKeyPress(player, Keyboard.KEY_R, rDownNow);
                PacketHandler.sendToServer(new PacketChangeKeyState(Keyboard.KEY_R, rDownNow));
            }
        }
        // Don't steer while a GUI is open. (We intentionally do NOT require
        // inGameHasFocus — losing window focus shouldn't freeze the controls,
        // and the headless test bot never reports focus.)
        if (player == null || mc.currentScreen != null) return;
        PilotInput pilot = PilotInput.of(player);
        if (pilot.engineFlashTicks > 0) pilot.engineFlashTicks--;
        // Tier-2 ship path: if the player is seated in a linked pilot seat, steer the ship and
        // stop — the rocket steering below is only for a ridden EntityRocket.
        if (handleShipPilotInput(mc, player)) return;
        if (!(player.getRidingEntity() instanceof EntityRocket)) {
            if (pilot.freeFlightActive) { kbTrace("FF gate -> inactive (no longer riding a rocket)"); pilot.freeFlightActive = false; }
            pilot.engineStartHoldTicks = 0;
            pilot.engineStartSent = false;
            return;
        }

        EntityRocket rocket = (EntityRocket) player.getRidingEntity();
        PilotCommand command = rocket.pilotCommand();
        boolean active = rocket.isFreeFlight() && rocket.isInFlight();
        if (active != pilot.freeFlightActive) {
            kbTrace("FF gate active=" + active + " (isFreeFlight=" + rocket.isFreeFlight()
                    + " isInFlight=" + rocket.isInFlight() + ")");
            // Engine-state flash: in FF, "in flight" IS "engines
            // on" — entering shows "Engines started", leaving (touchdown)
            // shows "Engines stopped".
            if (rocket.isFreeFlight()) {
                pilot.engineFlashTicks = 60;
                pilot.engineFlashStarted = active;
            }
            pilot.freeFlightActive = active;
        }
        if (!active) {
            // Reset so the next entry into FF sends a fresh, current snapshot
            // and the camera re-aligns to the craft on the next takeoff.
            command.reset();
            pilot.cameraPinValid = false;

            // Engine-start ritual: pre-flight in FF mode, hold
            // the jump key for ENGINE_START_HOLD_TICKS; releasing early
            // cancels. One ENGINE_START packet per completed hold — the
            // server validates (mode, fuel, climb authority) and starts.
            if (rocket.isFreeFlight()) {
                if (mc.gameSettings.keyBindJump.isKeyDown()) {
                    if (pilot.engineStartHoldTicks < ENGINE_START_HOLD_TICKS) pilot.engineStartHoldTicks++;
                    if (pilot.engineStartHoldTicks >= ENGINE_START_HOLD_TICKS && !pilot.engineStartSent) {
                        kbTrace("engine-start hold complete -> ENGINE_START");
                        PacketHandler.sendToServer(new PacketEntity(
                                rocket, (byte) EntityRocket.PacketType.ENGINE_START.ordinal()));
                        pilot.engineStartSent = true;
                    }
                } else {
                    if (pilot.engineStartHoldTicks > 0) kbTrace("engine-start hold released at " + pilot.engineStartHoldTicks);
                    pilot.engineStartHoldTicks = 0;
                    pilot.engineStartSent = false;
                }
            } else {
                pilot.engineStartHoldTicks = 0;
                pilot.engineStartSent = false;
            }
            return;
        }
        pilot.engineStartHoldTicks = 0;
        pilot.engineStartSent = false;

        // Throttle cut (X): with FA on the server zeroes the velocity setpoint
        // (brake-to-hover); with FA off it neutralises translation thrust.
        // Either way the raw channels still travel — the server decides.
        boolean cut = turnRocketDown.isKeyDown();

        float fwd = (mc.gameSettings.keyBindForward.isKeyDown() ?  1f : 0f)
                + (mc.gameSettings.keyBindBack.isKeyDown()    ? -1f : 0f);
        // Q/E strafe polarity is flipped relative to the raw body-right axis: with
        // the FF camera looking out the nose, world +X (body right) renders on the
        // pilot's LEFT, so "strafe right" (E) must command −right to move the craft
        // the way the pilot sees it. (Playtest fix — the raw-axis mapping felt
        // inverted.) The physics strafe->right-axis mapping is unchanged; only which
        // key drives which sign flips here.
        float strafe = (strafeRight.isKeyDown() ? -1f : 0f)
                + (strafeLeft.isKeyDown()  ?  1f : 0f);
        float vert = (flightVerticalUp.isKeyDown()   ?  1f : 0f)
                + (flightVerticalDown.isKeyDown() ? -1f : 0f);

        // ---- Mouse-as-rate steering + camera-nose lock --------
        // The look delta the mouse accumulated since the last camera pin IS
        // this tick's turn command: clamped to the craft turn rate (1:1 below
        // it, excess discarded — Elite-style rate limit), then the camera is
        // re-pinned to the craft axes so view and nose can never diverge.
        float mouseYawDelta, mousePitchDelta;
        if (!pilot.cameraPinValid) {
            // First active tick (takeoff / remount): align the view to the
            // craft and DISCARD the stale look-offset — otherwise the
            // pilot's arbitrary pre-takeoff look would read as a huge
            // phantom swipe and kick the nose around on tick one.
            mouseYawDelta = 0f;
            mousePitchDelta = 0f;
            pilot.cameraPinValid = true;
            kbTrace("camera pinned to craft (yaw=" + rocket.rotationYaw
                    + " pitch=" + rocket.rotationPitch + ")");
        } else {
            mouseYawDelta   = net.minecraft.util.math.MathHelper.wrapDegrees(player.rotationYaw - pilot.lastPinnedYaw);
            mousePitchDelta = player.rotationPitch - pilot.lastPinnedPitch;
        }

        float yawKeys = (turnRocketRight.isKeyDown() ?  1f : 0f)
                      + (turnRocketLeft.isKeyDown()  ? -1f : 0f);
        // Elite-style flight cursor: the mouse drives a VIRTUAL cursor that stays
        // where you put it (absolute deflection), clamped to a rectangular zone
        // mapped to [-1,1]². Its POSITION is the command — a stationary cursor is
        // a fixed, non-spiky input exactly like a held key, which is what makes
        // the mouse as glass-smooth as A/D (rate-from-movement was the jitter).
        // Vertical -> pitch rate, horizontal -> roll (bank) rate. Yaw is keyboard.
        // Snapshot the previous-tick cursor so the HUD interpolates the dot per
        // frame (sampled 20 Hz, drawn 60+ fps) instead of stepping at tick rate.
        command.prevCursorX = command.cursorX;
        command.prevCursorY = command.cursorY;
        command.cursorX = FreeFlightInput.clamp(command.cursorX + mouseYawDelta   * FF_CURSOR_SENS);
        command.cursorY = FreeFlightInput.clamp(command.cursorY + mousePitchDelta * FF_CURSOR_SENS);
        float yaw   = FreeFlightInput.clamp(yawKeys);
        float pitch = deadzone(command.cursorY);
        float roll  = deadzone(command.cursorX);

        float brake = mc.gameSettings.keyBindSneak.isKeyDown() ? 1f : 0f;

        // HUD indicators: commanded pitch/roll deflection.
        command.yawRate = roll;
        command.pitchRate = pitch;

        FreeFlightInput input = new FreeFlightInput(fwd, vert, strafe, yaw, pitch, roll, brake, cut);
        if (!input.equals(command.lastSent)) {
            kbTrace("send FF input " + input);
            rocket.applyFreeFlightInput(input);
            PacketHandler.sendToServer(new PacketEntity(
                    rocket, (byte) EntityRocket.PacketType.FREE_FLIGHT_INPUT.ordinal()));
            command.lastSent = input;
        }

        // Hard camera-nose lock: mirror BOTH current and prev rotation from the
        // craft so the per-frame render interpolation sweeps the camera exactly
        // with the craft (pinning prev=current would step the view at 20 fps).
        player.rotationYaw       = rocket.rotationYaw;
        player.prevRotationYaw   = rocket.prevRotationYaw;
        player.rotationPitch     = rocket.rotationPitch;
        player.prevRotationPitch = rocket.prevRotationPitch;
        pilot.lastPinnedYaw   = rocket.rotationYaw;
        pilot.lastPinnedPitch = rocket.rotationPitch;
    }

    /**
     * Steer a tier-2 (Valkyrien Skies) ship when the player is seated in a linked pilot seat.
     *
     * <p>Sampled every client tick (like the rocket path): translation and yaw come from the
     * Free Flight keys; pitch/roll from an absolute mouse-driven flight cursor. The camera is
     * hard-locked to the ship's nose exactly as in the rocket Free Flight path — the mouse only
     * STEERS (drives the flight cursor) and never free-looks, and the view sweeps with the ship as
     * it turns. The current intent is pushed to the seat's tile as a {@code PacketMachine} only
     * when it changes; the seat forwards it to the ship's flight computer server-side. Returns
     * {@code true} iff the player is piloting a ship this tick, so the caller skips the rocket
     * steering path.</p>
     */
    private boolean handleShipPilotInput(Minecraft mc, EntityPlayerSP player) {
        // Resolve the pilot seat via the dummy's BOUND seat position (its own world position does
        // not locate the seat tile on a physics-mod ship — the seat lives in a distant subspace),
        // and only accept it while a ship really manages it: a craft whose assembly was rejected
        // keeps its link forever, and steering one sends input at a ship that does not exist.
        TilePilotSeat seat = TilePilotSeat.forShipPilot(player.getRidingEntity(), mc.world);
        TileAdvancedFlightComputer computer = seat == null ? null : seat.getFlightComputer();
        PilotInput pilot = PilotInput.of(player);
        if (computer == null) {
            // No helm, or a helm whose flight computer this client does not hold: nothing to steer.
            pilot.shipPinValid = false;
            pilot.pendingCursorYawDeg = 0f;
            pilot.pendingCursorPitchDeg = 0f;
            return false;
        }
        PilotCommand command = computer.pilotCommand();
        BlockPos seatPos = seat.getPos();

        boolean cut = turnRocketDown.isKeyDown();
        float fwd = (mc.gameSettings.keyBindForward.isKeyDown() ? 1f : 0f)
                + (mc.gameSettings.keyBindBack.isKeyDown() ? -1f : 0f);
        // Same strafe-sign convention as the rocket path (E = move craft the way the pilot sees).
        float strafe = (strafeRight.isKeyDown() ? -1f : 0f)
                + (strafeLeft.isKeyDown() ? 1f : 0f);
        float vert = (flightVerticalUp.isKeyDown() ? 1f : 0f)
                + (flightVerticalDown.isKeyDown() ? -1f : 0f);
        float yawKeys = (turnRocketRight.isKeyDown() ? 1f : 0f)
                + (turnRocketLeft.isKeyDown() ? -1f : 0f);

        // Mouse -> absolute flight cursor (pitch on Y, roll on X). The steer command is the RAW
        // mouse motion accumulated since the last tick (see onShipPilotMouseMoved), NOT a difference
        // of player rotations: the pin below and the vanilla riding echo both write that rotation,
        // so a difference would alias the ship's own A/D yaw into the cursor and bank the craft.
        // Writes the SHARED cursor / turn-rate fields the FF HUD reads, so the ship gets the same
        // on-screen flight cursor as the rocket. The first tick after sitting centres the cursor and
        // discards any motion made before the pilot sat down.
        boolean firstShipTick = !pilot.shipPinValid;
        float yawDelta = pilot.pendingCursorYawDeg;
        float pitchDelta = pilot.pendingCursorPitchDeg;
        pilot.pendingCursorYawDeg = 0f;
        pilot.pendingCursorPitchDeg = 0f;
        if (firstShipTick) {
            yawDelta = 0f;
            pitchDelta = 0f;
            pilot.shipPinValid = true;
            command.reset();
        }
        command.prevCursorX = command.cursorX;
        command.prevCursorY = command.cursorY;
        command.cursorX = FreeFlightInput.clamp(command.cursorX + yawDelta * FF_CURSOR_SENS);
        command.cursorY = FreeFlightInput.clamp(command.cursorY + pitchDelta * FF_CURSOR_SENS);

        // Mirror the ship attitude onto the player rotation and re-baseline the pin, so the
        // flight-cursor delta above reads pure mouse motion next tick. The visible camera is owned
        // by RocketEventHandler.onFreeFlightCameraSetup, which slerps the ship's previous and
        // current tick attitude by partialTicks. When no attitude is available this tick (VS
        // transform not ready) don't fight the view - just re-baseline the pin.
        FreeFlightPhysics.Quat shipAttitude = VSIntegration.getShipAttitude(mc.world, seatPos);
        FreeFlightPhysics.Quat shipPrevAttitude = VSIntegration.getShipPrevAttitude(mc.world, seatPos);
        if (shipAttitude != null && shipPrevAttitude != null) {
            float[] euler = FreeFlightPhysics.eulerFromQuat(shipAttitude);
            float[] prevEuler = FreeFlightPhysics.eulerFromQuat(firstShipTick ? shipAttitude : shipPrevAttitude);
            player.rotationYaw = euler[0];
            player.prevRotationYaw = prevEuler[0];
            player.rotationPitch = euler[1];
            player.prevRotationPitch = prevEuler[1];
            pilot.lastPinnedYaw = euler[0];
            pilot.lastPinnedPitch = euler[1];
        } else {
            pilot.lastPinnedYaw = player.rotationYaw;
            pilot.lastPinnedPitch = player.rotationPitch;
        }

        float yaw = FreeFlightInput.clamp(yawKeys);
        float pitch = deadzone(command.cursorY);
        float roll = deadzone(command.cursorX);
        float brake = mc.gameSettings.keyBindSneak.isKeyDown() ? 1f : 0f;

        // Publish the commanded pitch/roll deflection for the HUD turn-rate dot.
        command.yawRate = roll;
        command.pitchRate = pitch;

        FreeFlightInput input = new FreeFlightInput(fwd, vert, strafe, yaw, pitch, roll, brake, cut);
        // A change goes out at once; a HELD non-idle input is also re-asserted on its seat's own
        // phase. The server keeps this input on a tile INSTANCE, and an instance does not outlive a
        // chunk reload — so under send-on-change alone a craft flies on with a command the server has
        // forgotten and a pilot who has no way to know. See PilotInputCadence for the measurement.
        pilot.shipInputTick++;
        if (PilotInputCadence.shouldSend(input, command.lastSent, pilot.shipInputTick,
                PilotInputCadence.phaseOfSeat(seatPos.getX(), seatPos.getY(), seatPos.getZ()))) {
            seat.pendingInput = input;
            PacketHandler.sendToServer(new PacketMachine(seat, TilePilotSeat.PACKET_PILOT_INPUT));
            kbTrace("SHIP send " + input + " -> seat " + seatPos);
            command.lastSent = input;
        }
        return true;
    }

    /**
     * Accumulate the RAW mouse motion a tier-2 ship pilot makes, converted to the same degrees the
     * vanilla look would have applied (so the pilot's mouse-sensitivity and invert-Y settings still
     * govern the flight cursor). Consumed once per client tick by {@link #handleShipPilotInput}.
     *
     * <p>This exists because the ship cursor CANNOT be recovered from the player's rotation: that
     * field is overwritten every tick by the ship-attitude camera pin, and in between by the vanilla
     * riding position echo, which carries a rotation about one round-trip old. Any tick where those
     * two disagree folds the ship's own yaw - i.e. the A/D steering - into the "mouse" delta and
     * banks the craft whenever the pilot turns. Reading the mouse directly cannot alias that way.</p>
     */
    /**
     * No block is outlined as the one about to be hit while the player pilots: from the helm the cursor
     * acts on nothing, and the outline would promise that it does.
     */
    @SubscribeEvent
    public void onHelmBlockHighlight(net.minecraftforge.client.event.DrawBlockHighlightEvent event) {
        if (StellurgyKeyConflictContext.PILOTING.isActive()) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onShipPilotMouseMoved(net.minecraftforge.client.event.MouseEvent event) {
        // Only motion of a GRABBED cursor is steering. A GUI that has just closed leaves the mouse
        // ungrabbed for a tick, and the pointer's jump back to the screen centre would otherwise arrive
        // here as a hard flick of the flight stick.
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || !mc.inGameHasFocus) return;
        acceptShipPilotMouseDelta(event.getDx(), event.getDy());
    }

    /**
     * Accumulate one raw mouse delta into the ship pilot's flight cursor. Split out of the event handler
     * so the SAME code runs whether the delta arrives from the window's mouse or is injected by a driver
     * that has no window - a cursor no test can deflect is a cursor whose behaviour cannot be pinned,
     * and the key path already works exactly this way.
     */
    public static void acceptShipPilotMouseDelta(int dx, int dy) {
        if (dx == 0 && dy == 0) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.player == null || mc.currentScreen != null) return;
        if (TilePilotSeat.forShipPilot(mc.player.getRidingEntity(), mc.world) == null) return;
        // Vanilla's raw-delta to degrees mapping (EntityRenderer sensitivity curve x Entity.turn).
        float f = mc.gameSettings.mouseSensitivity * 0.6F + 0.2F;
        float degPerUnit = f * f * f * 8.0F * 0.15F;
        int invert = mc.gameSettings.invertMouse ? -1 : 1;
        PilotInput pilot = PilotInput.of(mc.player);
        pilot.pendingCursorYawDeg += dx * degPerUnit;
        pilot.pendingCursorPitchDeg -= dy * degPerUnit * invert;
    }

    @SubscribeEvent
    public void onKeyInput(InputEvent.KeyInputEvent event) {
        final Minecraft minecraft = FMLClientHandler.instance().getClient();
        final EntityPlayerSP player = minecraft.player;

        //Prevent control when a GUI is open
        if (Minecraft.getMinecraft().currentScreen != null)// && Minecraft.getMinecraft().currentScreen instanceof GuiChat)
            return;


        //EntityRocket rocket;
        //If the space bar is pressed then send a packet to the server and launch the rocket
		/*if(/*launch.isPressed()* / false && player.ridingEntity instanceof EntityRocket && !(rocket = (EntityRocket)player.ridingEntity).isInFlight()) {
				PacketHandler.sendToServer(new PacketEntity(rocket, (byte)EntityRocket.PacketType.LAUNCH.ordinal()));
				rocket.launch();
			}*/
 
        // Tier-2 ship pilot: the flight keys are sampled per-tick in onClientTick's
        // handleShipPilotInput; only the edge-triggered command keys live here. Guarded by the
        // seat of a REAL ship, so isPressed() is never consumed for a non-ship pilot (the rocket
        // branch below still gets the N press when riding a rocket) and a craft that never
        // assembled is never handed a command to answer.
        TilePilotSeat pilotSeat = TilePilotSeat.forShipPilot(player.getRidingEntity(), minecraft.world);
        if (pilotSeat != null && flightAssistToggle.isPressed()) {
            PacketHandler.sendToServer(new PacketMachine(pilotSeat, TilePilotSeat.PACKET_FLIGHT_ASSIST_TOGGLE));
            kbTrace("SHIP flight-assist toggle -> seat " + pilotSeat.getPos());
        }
        // Edge-triggered auto-takeoff toggle (K), same seat-gated dispatch as the FA toggle.
        if (pilotSeat != null && autoTakeoffToggle.isPressed()) {
            PacketHandler.sendToServer(new PacketMachine(pilotSeat, TilePilotSeat.PACKET_AUTO_TAKEOFF_TOGGLE));
            kbTrace("SHIP auto-takeoff toggle -> seat " + pilotSeat.getPos());
        }
        // Edge-triggered jump commit (J). Same seat gate: the destination is armed at the navigation
        // computer, and this is the pilot at the helm saying go — or, mid-wind-up, saying no.
        if (pilotSeat != null && jumpTrigger.isPressed()) {
            PacketHandler.sendToServer(new PacketMachine(pilotSeat, TilePilotSeat.PACKET_JUMP));
            kbTrace("SHIP jump trigger -> seat " + pilotSeat.getPos());
        }
        // Edge-triggered target designation (T). Same seat gate: the server names the ship ahead of
        // this pilot and hands it to the batteries of the ship the seat belongs to.
        if (pilotSeat != null && designateShip.isPressed()) {
            PacketHandler.sendToServer(new PacketMachine(pilotSeat, TilePilotSeat.PACKET_DESIGNATE_SHIP));
            kbTrace("SHIP designate -> seat " + pilotSeat.getPos());
        }

        if (player.getRidingEntity() != null && player.getRidingEntity() instanceof EntityRocket) {
            EntityRocket rocket = (EntityRocket) player.getRidingEntity();
            /* spacehammercode : janky in large packs
            if (Minecraft.getMinecraft().inGameHasFocus && player.equals(Minecraft.getMinecraft().player)) {
                if (!rocket.isInFlight() && Keyboard.isKeyDown(Keyboard.KEY_SPACE)) {

                    rocket.prepareLaunch();
                }
                */
            if (Minecraft.getMinecraft().inGameHasFocus && player.equals(Minecraft.getMinecraft().player)) {
                // Classic mode keeps the instant Space launch. Free Flight
                // replaces it with the 3 s engine-start hold sampled per tick
                // in onClientTick — no instant path there.
                if (!rocket.isInFlight()
                        && !rocket.isFreeFlight()
                        && Keyboard.getEventKey() == Keyboard.KEY_SPACE
                        && Keyboard.getEventKeyState()) {
                    kbTrace("SPACE -> prepareLaunch (classic)");
                    rocket.prepareLaunch();
                }

                // Mode toggle (M) — only meaningful before launch, server-side gated anyway.
                if (toggleFlightMode.isPressed() && !rocket.isInFlight()) {
                    RocketFlightMode next = rocket.isFreeFlight()
                            ? RocketFlightMode.CLASSIC_LAUNCH
                            : RocketFlightMode.FREE_FLIGHT;
                    kbTrace("M pressed -> set mode " + next);
                    // Set local intent so writeDataToNetwork serializes the new mode ordinal.
                    rocket.setFlightMode(next);
                    PacketHandler.sendToServer(new PacketEntity(
                            rocket,
                            (byte) EntityRocket.PacketType.SET_FLIGHT_MODE.ordinal()));
                }

                // Flight-assist toggle (N) — persistent state, server-side gated.
                if (flightAssistToggle.isPressed() && rocket.isFreeFlight()) {
                    rocket.setFlightAssistOn(!rocket.isFlightAssistOn());
                    PacketHandler.sendToServer(new PacketEntity(
                            rocket,
                            (byte) EntityRocket.PacketType.SET_FLIGHT_ASSIST.ordinal()));
                }

                // Free Flight steering input is sampled every client tick in
                // onClientTick (below), NOT here: KeyInputEvent only fires on key
                // transitions, so a key held *before* isInFlight replicates to the
                // client would never be sent and the rocket would never climb.
                // The legacy (non-FF) turning path stays edge-driven here.
                if (!(rocket.isFreeFlight() && rocket.isInFlight())) {
                    rocket.onTurnLeft(turnRocketLeft.isKeyDown());
                    rocket.onTurnRight(turnRocketRight.isKeyDown());
                    rocket.onUp(turnRocketUp.isKeyDown());
                    rocket.onDown(turnRocketDown.isKeyDown());
                }
            }
        }

        if (player.getRidingEntity() != null && player.getRidingEntity() instanceof EntityHoverCraft) {
            EntityHoverCraft hoverCraft = (EntityHoverCraft) player.getRidingEntity();
            if (Minecraft.getMinecraft().inGameHasFocus && player.equals(Minecraft.getMinecraft().player)) {
                //hoverCraft.onTurnLeft(turnRocketLeft.isKeyDown());
                //hoverCraft.onTurnRight(turnRocketRight.isKeyDown());
                hoverCraft.onUp(turnRocketUp.isKeyDown());
                hoverCraft.onDown(turnRocketDown.isKeyDown());
            }
        }

        if (toggleJetpack.isPressed()) {
            if (player.isSneaking())
                PacketHandler.sendToServer(new PacketChangeKeyState(1, false));
            else
                PacketHandler.sendToServer(new PacketChangeKeyState(0, false));
        }

        if (openRocketUI.isPressed()) {
            if (player.getRidingEntity() instanceof EntityRocketBase) {
                PacketHandler.sendToServer(new PacketEntity((INetworkEntity) player.getRidingEntity(), (byte) EntityRocket.PacketType.OPENGUI.ordinal()));
            }
        }

        if (toggleRCS.isPressed()) {
            if (player.getRidingEntity() instanceof EntityRocketBase) {
                PacketHandler.sendToServer(new PacketEntity((INetworkEntity) player.getRidingEntity(), (byte) EntityRocket.PacketType.TOGGLE_RCS.ordinal()));
            }
        }


        PilotInput pilot = PilotInput.of(player);
        if (Keyboard.isKeyDown(Keyboard.KEY_SPACE) != pilot.spaceKeyDown) {
            pilot.spaceKeyDown = Keyboard.isKeyDown(Keyboard.KEY_SPACE);
            InputSyncHandler.updateKeyPress(player, Keyboard.KEY_SPACE, pilot.spaceKeyDown);
            PacketHandler.sendToServer(new PacketChangeKeyState(Keyboard.KEY_SPACE, pilot.spaceKeyDown));
        }
    }
}
