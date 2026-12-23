package com.github.stannismod.forge.testing.client.bridge;

import com.github.stannismod.gext.api.IGraphicsComponent;
import com.github.stannismod.gext.api.IGraphicsLayout;
import com.github.stannismod.gext.api.IRootLayout;
import com.github.stannismod.gext.components.GButton;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.multiplayer.PlayerControllerMP;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.item.EntityXPOrb;
import net.minecraft.inventory.ClickType;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.CPacketHeldItemChange;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.ScreenShotHelper;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.client.event.GuiOpenEvent;
import net.minecraftforge.event.entity.EntityJoinWorldEvent;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.lwjgl.input.Keyboard;

import java.io.*;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

public final class ForgeTestClientBootstrap {

    private final AtomicBoolean bridgeStarted = new AtomicBoolean(false);
    /** This client's keyboard and mouse as the game reads them — see {@link VirtualInput}. */
    private final VirtualInput virtualInput = new VirtualInput();
    /**
     * Whether this client serves an e2e — read ONCE, when the bridge is made with {@code Minecraft}, and
     * held for the client's life. A property cleared or set afterwards, by anything running in this
     * client, does not change which mode the bridge judges in.
     */
    private final com.github.stannismod.forge.testing.ChildMode mode =
            com.github.stannismod.forge.testing.ChildMode.launched();
    private final boolean servesAnE2E = mode == com.github.stannismod.forge.testing.ChildMode.E2E;
    /** What this client's bridge was asked, in MECHANICS mode; {@code null} in an e2e. Lives with the bridge. */
    private final com.github.stannismod.forge.testing.MechanicsTally tally =
            mode == com.github.stannismod.forge.testing.ChildMode.MECHANICS
                    ? new com.github.stannismod.forge.testing.MechanicsTally("client") : null;
    private final AtomicLong clientTicks = new AtomicLong(0L);
    /**
     * The client ticks on which the world was live ({@link #publishWorldLiveness}) — the ticks on
     * which the player could act at all. {@link #clientTicks} also counts the menu and the terrain
     * screen, where a client drives nothing, so a budget for what the player DOES is spent here.
     */
    private final AtomicLong clientWorldTicks = new AtomicLong(0L);

    /**
     * Monitor for {@link #clientWorldLive} — the record that the client world is live, published
     * by the client thread itself and awaited, never polled.
     *
     * <p>The client tick handler is the first moment the client thread is ours to ask at all: the
     * bridge accepts its socket during mod post-init, while that thread is still inside
     * {@code Minecraft.init} loading recipes, and NOTHING scheduled on it runs until init returns.
     * A boot wait built on {@code runOnClientThread} therefore spends its budget on the length of
     * {@code Minecraft.init} rather than on the world, and its expiry says "the client thread is
     * busy" — which is a statement about the box, not about the subject.</p>
     *
     * <p>Measured 2026-09-22 over the 57 clients of the last PASSING full client leg: the interval
     * from the bridge coming up to the client thread's first scheduled task ran 14 s to 53 s, with
     * 21 of the 57 at or above 45 s. A 45 s future budget over that interval therefore put a third
     * of a healthy tier on the wrong side of a cliff nobody had measured, and three full legs
     * (112, 108 and 8-of-8 reds) were spent on it.</p>
     *
     * <p>The flag tracks the CURRENT state, not the first time it became true: a relog tears the
     * world down and builds it again, and a one-shot record would answer "ready" for the gap.</p>
     */
    private final Object clientWorldLock = new Object();

    /** Guarded by {@link #clientWorldLock}; written only by the client thread's tick handler. */
    private boolean clientWorldLive;

    /**
     * The server address the last "disconnect" command left, so a later "connect" can rejoin it.
     * Only the disconnect/connect pair uses this; "reconnect" reads the address off the live
     * connection and never touches it. Client-thread confined (both writers and the reader run
     * via runOnClientThread).
     */
    private String lastServerHost;
    private int lastServerPort;

    /**
     * A connection teardown (quit, or quit+reconnect) deferred to the next ClientTickEvent.
     *
     * <p>NEVER close the server channel from inside the scheduled-task drain (runOnClientThread):
     * {@code Minecraft.runGameLoop} HOLDS the {@code scheduledTasks} monitor while draining, and
     * {@code NetworkManager.closeChannel} then waits on the netty event loop — which can itself be
     * BLOCKED in {@code Minecraft.addScheduledTask} on that same monitor, delivering an inbound
     * packet. Measured deadlock (2026-07-22): a mid-transit relog raced a Valkyrien Skies
     * ship-index packet; client thread waited on the close promise, Netty Client IO waited on the
     * task queue, forever. The tick event fires on the client thread OUTSIDE the drain, so a quit
     * performed there cannot deadlock against inbound traffic.</p>
     */
    private final java.util.concurrent.atomic.AtomicReference<Runnable>
            pendingConnectionAction = new java.util.concurrent.atomic.AtomicReference<>();

    /**
     * The one {@code screenshot} capture waiting for a frame to be DRAWN, performed at the END of
     * the next {@code RenderTickEvent} and released by it.
     *
     * <p>Why a frame and not a scheduled task: {@code runOnClientThread} runs inside
     * {@code runTick}, BEFORE that loop's frame is rendered, so the pixels it can read are the
     * previous frame's — drawn before whatever the test just changed (the HUD hidden, a
     * framebuffer bound, a teleport). Every caller therefore advanced a few ticks first, and a
     * number of ticks buys no number of frames: under load the loop runs several ticks per
     * frame. At the end of a frame's render the frame the capture wants is the one in the
     * buffer.</p>
     *
     * <p>Owned by this client JVM, which this bridge serves for its whole life; at most one
     * capture is pending, because the bridge answers one request at a time.</p>
     */
    private final java.util.concurrent.atomic.AtomicReference<FutureTask<JsonObject>>
            pendingFrameCapture = new java.util.concurrent.atomic.AtomicReference<>();

    /**
     * Ring buffer of sound locations the client {@code SoundManager} was asked
     * to play ({@code PlaySoundEvent} fires once per {@code playSound(ISound)}
     * on the real client). Read via {@code report_sounds}, reset via
     * {@code clear_sounds}. Capped so a long-running client can't grow it
     * unbounded; the cap only matters for tests that never clear.
     */
    private final Object soundLogLock = new Object();
    private final java.util.ArrayDeque<String> playedSounds = new java.util.ArrayDeque<>();
    private static final int PLAYED_SOUNDS_CAP = 256;
    private final AtomicLong soundsTotal = new AtomicLong(0L);

    /**
     * The CLIENT half of the ordered event log (the server half lives in the mod's probe).
     *
     * <p>Same shape as the sound log above and for the same reason: a test must be able to WAIT FOR
     * something that happened rather than sample a value that may not persist. Records are buffered,
     * so a reader that arrives late still sees everything after its mark; {@code recording} is
     * reported on every read so an empty log can never be mistaken for a recorder nobody
     * subscribed.</p>
     */
    private final Object eventLogLock = new Object();
    /**
     * One ring PER TYPE, not one ring for the log.
     *
     * <p>A shared ring is emptied by whichever type is chattiest, so a rare event is evicted by a
     * common one and the log then answers "it never happened" about something it merely threw away.
     * Measured 2026-08-21: a ship crossing loads a thousand chunks, {@code chunk_data_applied}
     * filled the ring, and the position writes a crossing test reads were gone before anything asked
     * for them — with {@code dropped} honestly reporting 173, which made the log honest and useless
     * at the same time.</p>
     */
    private final java.util.LinkedHashMap<String, java.util.ArrayDeque<String>> eventLog =
            new java.util.LinkedHashMap<>();
    /** Evictions per type: WHICH type is being truncated is the half a reader can act on. */
    private final java.util.LinkedHashMap<String, Long> eventsDroppedByType =
            new java.util.LinkedHashMap<>();
    private static final int EVENT_LOG_CAP_PER_TYPE = 256;

    /**
     * {@code chunk_data_applied}'s own ring. One teleport into a column the client does not hold
     * sends a whole view square at once — (2·16+1)² = 1089 chunks at render distance 16 — and a wait
     * for ONE of them read after that burst found it evicted: measured 2026-09-24, 131 and 437 records
     * of this type dropped from a 256-deep ring inside a single placement, and the placement link
     * failed on a chunk that had arrived.
     */
    private static final int CHUNK_DATA_CAP = 2048;

    /** {@code Entity.turn} multiplies a mouse delta by this before adding it to the rotation (vanilla). */
    private static final double TURN_SCALE = 0.15D;

    private int capOf(String type) {
        return "chunk_data_applied".equals(type) ? CHUNK_DATA_CAP : EVENT_LOG_CAP_PER_TYPE;
    }
    private long eventSeq;
    private volatile boolean eventsRecording;

    /**
     * One bridge per client, created with {@code Minecraft} by the harness's own mixin
     * ({@code MixinMinecraftClientBridge}) and released with it — so nothing it keeps (the event log,
     * the tick counter, the address a disconnect left) lives in a static. Public only for that mixin.
     */
    public ForgeTestClientBootstrap() {
    }

    /**
     * The bridge of {@code mc}. Throws when the client carries none: that means the harness's own
     * mixin configuration was never applied, and a bridge whose instruments are silently off is the
     * false witness this whole mechanism exists to prevent — so it is not run at all.
     */
    private static ForgeTestClientBootstrap of(Minecraft mc) {
        if (!(mc instanceof ClientBridgeOwner)) {
            throw new IllegalStateException("the client " + mc + " carries no test bridge: the harness"
                    + " mixin configuration (mixins.forgetestframework.json) was not applied — is"
                    + " -Dfml.coreMods.load naming ForgeTestCoreMod?");
        }
        return ((ClientBridgeOwner) mc).forgeTest$clientBridge();
    }

    /** Start this client's bridge, once. Called reflectively by the consuming mod's client proxy. */
    public static void bootstrap() {
        of(Minecraft.getMinecraft()).start();
    }

    /**
     * Called from the harness's own mixin at the TAIL of {@code handleChunkData} — the first instant
     * the client can actually see a chunk's blocks. See that mixin for why no Forge event will do.
     */
    public static void recordChunkApplied(int chunkX, int chunkZ, boolean full) {
        of(Minecraft.getMinecraft()).chunkApplied(chunkX, chunkZ, full);
    }

    /** Called by an observation point the first thing it does, before any threshold or condition. */
    public static void noteInstrumentEntered(String name) {
        of(Minecraft.getMinecraft()).noteEntered(name);
    }

    /**
     * Record one event from a CONSUMER's own test-only mixin, into this client's log.
     *
     * <p>The harness owns the log and the honesty flag; what is worth recording is the consuming
     * project's business, and it says so through its own mixin config (see
     * {@code ForgeTestCoreMod.CONSUMER_CONFIG}). Self-gating: dropped until the bridge has started,
     * so a caller never has to ask first.</p>
     *
     * @param payload a JSON fragment WITHOUT braces, or empty
     */
    public static void recordEvent(String type, String payload) {
        of(Minecraft.getMinecraft()).record(type, payload);
    }

    private void start() {
        if (!bridgeStarted.compareAndSet(false, true)) {
            return;
        }

        installClientLogFile();
        installEventMixins();
        FMLCommonHandler.instance().bus().register(new TickCounter());
        FMLCommonHandler.instance().bus().register(new FrameCapturer());
        FMLCommonHandler.instance().bus().register(new SoundRecorder());
        FMLCommonHandler.instance().bus().register(new GuiOpenRecorder());
        FMLCommonHandler.instance().bus().register(new EntityJoinRecorder());
        Thread bridgeThread = new Thread(this::runBridge, "forge-test-client-bridge");
        bridgeThread.setDaemon(true);
        bridgeThread.start();
    }

    /**
     * Switch the client event log on. There is nothing left to ask first: this bridge EXISTS only
     * because the harness's mixin configuration was applied to {@code Minecraft} — the same
     * configuration that carries the recorder mixins — so a bridge that is running is itself the proof
     * the recorders were woven. ({@link #of} refuses a client without it, loudly.)
     *
     * <p>The reasoning that first put a registration here was that mixin prepares a configuration
     * when its targets are transformed, and {@code NetHandlerPlayClient} loads only when the client
     * CONNECTS — long after FML init. It is sound and it is WRONG: what matters is when the
     * ENVIRONMENT selects its configurations, not when a target class loads. By FML init calling
     * {@code Mixins.addConfiguration} throws nothing and does nothing (measured: a recorder that
     * reported {@code recording:true} and recorded nothing, forever). The configuration is queued by
     * the harness's own coremod at the early loader point.</p>
     */
    private void installEventMixins() {
        eventsRecording = true;
    }

    /**
     * Called from the harness's own mixin at the TAIL of {@code handleChunkData} — the first instant
     * the client can actually see a chunk's blocks. See that mixin for why no Forge event will do.
     */
    private void chunkApplied(int chunkX, int chunkZ, boolean full) {
        record("chunk_data_applied", "\"cx\":" + chunkX + ",\"cz\":" + chunkZ
                + ",\"full\":" + full);
    }

    /**
     * Observation points that have EXECUTED on this side at least once, by name — see the note on the
     * `instruments` field of an {@code event_since} reply. Recorded even when {@code eventsRecording}
     * is false, because "the code ran" and "the log was listening" are separate facts and a caller
     * that cannot tell them apart is exactly what this exists to prevent.
     */
    private final java.util.Set<String> enteredInstruments =
            java.util.Collections.synchronizedSet(new java.util.LinkedHashSet<String>());

    /** Called by an observation point the first thing it does, before any threshold or condition. */
    private void noteEntered(String name) {
        if (name != null && !name.isEmpty()) {
            enteredInstruments.add(name);
        }
    }

    /** The names of every observation point that has executed here, as a JSON array. */
    private String instrumentsEntered() {
        StringBuilder out = new StringBuilder("[");
        synchronized (enteredInstruments) {
            for (String name : enteredInstruments) {
                if (out.length() > 1) {
                    out.append(',');
                }
                out.append('"').append(name).append('"');
            }
        }
        return out.append(']').toString();
    }

    private void record(String type, String payload) {
        if (!eventsRecording) {
            return;
        }
        long tick = clientTicks.get();
        synchronized (eventLogLock) {
            java.util.ArrayDeque<String> ring = eventLog.get(type);
            if (ring == null) {
                ring = new java.util.ArrayDeque<>();
                eventLog.put(type, ring);
            }
            ring.addLast("{\"seq\":" + (eventSeq++) + ",\"tick\":" + tick
                    + ",\"side\":\"client\",\"type\":\"" + type + "\""
                    + (payload == null || payload.isEmpty() ? "" : "," + payload) + "}");
            while (ring.size() > capOf(type)) {
                ring.removeFirst();
                Long was = eventsDroppedByType.get(type);
                eventsDroppedByType.put(type, was == null ? 1L : was + 1L);
            }
        }
    }

    /** The {@code seq} of a rendered record — the first number in it, and the merge key. */
    private long seqOf(String record) {
        int start = record.indexOf(':') + 1;
        return Long.parseLong(record.substring(start, record.indexOf(',')));
    }

    /** Total evictions across every type's ring. Caller holds {@link #eventLogLock}. */
    private long eventsDroppedTotal() {
        long total = 0;
        for (Long n : eventsDroppedByType.values()) {
            total += n;
        }
        return total;
    }

    private void installClientLogFile() {
        String logFile = System.getProperty("forge.test.client.logFile");
        if (logFile == null || logFile.trim().isEmpty()) {
            return;
        }

        try {
            File file = new File(logFile);
            File parent = file.getParentFile();
            if (parent != null && !parent.exists()) {
                // Best effort only.
                parent.mkdirs();
            }

            PrintStream originalOut = System.out;
            PrintStream originalErr = System.err;
            PrintStream fileStream = new PrintStream(new FileOutputStream(file, true), true, StandardCharsets.UTF_8.name());
            PrintStream teeOut = new PrintStream(new TeeOutputStream(originalOut, fileStream), true, StandardCharsets.UTF_8.name());
            PrintStream teeErr = new PrintStream(new TeeOutputStream(originalErr, fileStream), true, StandardCharsets.UTF_8.name());
            System.setOut(teeOut);
            System.setErr(teeErr);
            System.out.println("Forge test client bootstrap logging installed: " + file.getAbsolutePath());
        } catch (IOException exception) {
            exception.printStackTrace();
        }
    }

    private void runBridge() {
        Integer port = Integer.getInteger("forge.test.client.port");
        if (port == null || port <= 0) {
            return;
        }

        Socket socket = null;
        try {
            socket = connectWithRetry(port.intValue());
            BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
            writer.write("READY");
            writer.newLine();
            writer.flush();

            String line;
            while ((line = reader.readLine()) != null) {
                JsonObject response;
                try {
                    JsonElement parsed = new JsonParser().parse(line);
                    if (!parsed.isJsonObject()) {
                        response = error("Malformed command payload");
                    } else {
                        response = handleCommand(parsed.getAsJsonObject());
                    }
                } catch (RuntimeException exception) {
                    response = error(exception.getMessage() == null ? exception.toString() : exception.getMessage());
                }

                writer.write(response.toString());
                writer.newLine();
                writer.flush();
            }
        } catch (IOException exception) {
            exception.printStackTrace();
        } finally {
            if (socket != null) {
                try {
                    socket.close();
                } catch (IOException ignored) {
                    // Nothing left to do.
                }
            }
        }
    }

    private Socket connectWithRetry(int port) throws IOException {
        IOException last = null;
        long deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(2);

        while (System.nanoTime() < deadline) {
            try {
                Socket socket = new Socket();
                socket.connect(new InetSocketAddress("127.0.0.1", port), 1000);
                return socket;
            } catch (IOException exception) {
                last = exception;
                try {
                    Thread.sleep(200L);
                } catch (InterruptedException interruptedException) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted while waiting for test bridge socket", interruptedException);
                }
            }
        }

        throw new IOException("Timed out connecting Forge test bridge", last);
    }

    /**
     * One request, answered. What the command IS comes from {@link BridgeCommand} before anything runs:
     * a name it does not hold is unknown, and in e2e mode a kind it does not admit is refused here, at
     * the call — whatever wrote the request, by whatever route.
     */
    private JsonObject handleCommand(JsonObject request) {
        String command = request.has("command") ? request.get("command").getAsString() : "";
        BridgeCommand known = BridgeCommand.byWireName(command);
        if (known == null) {
            return error("Unknown command: " + command);
        }
        if (servesAnE2E) {
            JsonObject refusal = refusedInE2E(known, request);
            if (refusal != null) {
                return refusal;
            }
        } else {
            tally.saw(tallyKey(known, request));
            JsonObject refusal = refusedInMechanics(known, request);
            if (refusal != null) {
                return refusal;
            }
        }
        switch (command) {
            case "input":
                return deliverInput(request);
            case "wait_world":
                waitForWorld();
                return ok();
            case "wait_ticks":
                return waitTicks(request);
            case "wait_world_ticks":
                return waitWorldTicks(request);
            case "select_hotbar":
                return runOnClientThread(() -> {
                    Minecraft mc = Minecraft.getMinecraft();
                    int slot = boundedInt(request, "slot", 0, 8);
                    mc.player.inventory.currentItem = slot;
                    mc.player.connection.sendPacket(new CPacketHeldItemChange(slot));
                    JsonObject response = ok();
                    response.addProperty("selectedHotbar", slot);
                    return response;
                });
            case "right_click_block":
                return runOnClientThread(() -> {
                    Minecraft mc = Minecraft.getMinecraft();
                    EntityPlayerSP player = requirePlayer(mc);
                    PlayerControllerMP controller = mc.playerController;
                    BlockPos pos = new BlockPos(requireInt(request, "x"), requireInt(request, "y"), requireInt(request, "z"));
                    EnumFacing face = EnumFacing.valueOf(requireString(request, "face").toUpperCase(Locale.ROOT));
                    EnumHand hand = EnumHand.valueOf(requireString(request, "hand").toUpperCase(Locale.ROOT));
                    Vec3d hit = new Vec3d(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D);
                    controller.processRightClickBlock(player, mc.world, pos, face, hit, hand);
                    return ok();
                });
            case "click_screen_point":
                return runOnClientThread(() -> {
                    Minecraft mc = Minecraft.getMinecraft();
                    GuiScreen screen = mc.currentScreen;
                    if (screen == null) {
                        throw new IllegalStateException("No current GUI to click");
                    }
                    invokeMouseClicked(screen, requireInt(request, "x"), requireInt(request, "y"), boundedInt(request, "button", 0, 2));
                    return ok();
                });
            case "click_button":
                return runOnClientThread(() -> {
                    Minecraft mc = Minecraft.getMinecraft();
                    GuiScreen screen = mc.currentScreen;
                    if (screen == null) {
                        throw new IllegalStateException("No current GUI to click");
                    }
                    int index = boundedInt(request, "index", 0, Integer.MAX_VALUE);
                    List<?> buttons = buttonList(screen);
                    if (index < 0 || index >= buttons.size()) {
                        throw new IllegalArgumentException("Button index " + index + " is out of range");
                    }
                    GuiButton button = (GuiButton) buttons.get(index);
                    invokeMouseClicked(screen, button.x + button.width / 2, button.y + button.height / 2, 0);
                    return ok();
                });
            case "click_button_ratio":
                return runOnClientThread(() -> {
                    Minecraft mc = Minecraft.getMinecraft();
                    GuiScreen screen = mc.currentScreen;
                    if (screen == null) {
                        throw new IllegalStateException("No current GUI to click");
                    }
                    int index = boundedInt(request, "index", 0, Integer.MAX_VALUE);
                    double ratio = request.has("ratio") ? request.get("ratio").getAsDouble() : 0.5D;
                    ratio = Math.max(0.0D, Math.min(1.0D, ratio));
                    List<?> buttons = buttonList(screen);
                    if (index < 0 || index >= buttons.size()) {
                        throw new IllegalArgumentException("Button index " + index + " is out of range");
                    }
                    GuiButton button = (GuiButton) buttons.get(index);
                    int x = button.x + 2 + (int) Math.round((button.width - 8 - 4) * ratio);
                    int y = button.y + button.height / 2;
                    invokeMouseClicked(screen, x, y, 0);
                    return ok();
                });
            case "report_buttons":
                return runOnClientThread(() -> {
                    GuiScreen screen = Minecraft.getMinecraft().currentScreen;
                    if (screen == null) {
                        throw new IllegalStateException("No current GUI to inspect");
                    }
                    JsonArray buttons = new JsonArray();
                    for (GuiButton button : collectAllButtons(screen)) {
                        JsonObject entry = new JsonObject();
                        entry.addProperty("id", button.id);
                        entry.addProperty("text", button.displayString == null ? "" : button.displayString);
                        entry.addProperty("x", button.x);
                        entry.addProperty("y", button.y);
                        entry.addProperty("width", button.width);
                        entry.addProperty("height", button.height);
                        entry.addProperty("enabled", button.enabled);
                        entry.addProperty("visible", button.visible);
                        buttons.add(entry);
                    }
                    // gext widgets: the same report for screens whose controls live in a gext
                    // layout instead of GuiScreen.buttonList. The component map under a layout is
                    // a HashMap, so everything read out of the tree is sorted before it reaches a
                    // reader — the report is deterministic whatever the iteration order was.
                    List<JsonObject> gextButtons = new ArrayList<>();
                    List<JsonObject> textBlockList = new ArrayList<>();
                    JsonArray textBlocks = new JsonArray();
                    List<IGraphicsComponent> allComps = new ArrayList<>();
                    if (screen instanceof IRootLayout && ((IRootLayout) screen).layout() != null) {
                        collectGextComponents(((IRootLayout) screen).layout(), allComps);
                    }
                    for (IGraphicsComponent comp : allComps) {
                        if (comp instanceof GButton && ((GButton) comp).getTag() != Integer.MIN_VALUE) {
                            GButton button = (GButton) comp;
                            JsonObject entry = new JsonObject();
                            entry.addProperty("id", button.getTag());
                            entry.addProperty("tag", button.getTag());
                            entry.addProperty("text", button.getLabelText() == null ? "" : button.getLabelText());
                            entry.addProperty("x", button.getAbsoluteX());
                            entry.addProperty("y", button.getAbsoluteY());
                            entry.addProperty("width", button.getWidth());
                            entry.addProperty("height", button.getHeight());
                            entry.addProperty("enabled", button.isEnabled());
                            entry.addProperty("visible", effectivelyVisible(button));
                            entry.addProperty("hasOwnTooltip", hasLayoutTooltip(button));
                            gextButtons.add(entry);
                        }
                    }
                    gextButtons.sort(new Comparator<JsonObject>() {
                        @Override
                        public int compare(JsonObject a, JsonObject b) {
                            return Integer.compare(a.get("tag").getAsInt(), b.get("tag").getAsInt());
                        }
                    });
                    for (JsonObject entry : gextButtons) {
                        buttons.add(entry);
                    }
                    for (IGraphicsComponent comp : allComps) {
                        java.lang.reflect.Method textLines;
                        try {
                            textLines = comp.getClass().getMethod("getTextLines");
                        } catch (NoSuchMethodException none) {
                            continue;
                        }
                        Object result;
                        try {
                            result = textLines.invoke(comp);
                        } catch (IllegalAccessException | java.lang.reflect.InvocationTargetException failure) {
                            throw new IllegalStateException("getTextLines failed on widget " + comp.getID(), failure);
                        }
                        if (!(result instanceof String[])) {
                            throw new IllegalStateException("getTextLines returned non-String[] on " + comp.getID());
                        }
                        String[] lines = (String[]) result;
                        JsonObject entry = new JsonObject();
                        entry.addProperty("id", comp.getID());
                        JsonArray linesJson = new JsonArray();
                        for (String line : lines) {
                            linesJson.add(line == null ? "" : line);
                        }
                        entry.add("lines", linesJson);
                        entry.add("allLines", allTextLinesOf(comp, lines));
                        entry.addProperty("x", comp.getAbsoluteX());
                        entry.addProperty("y", comp.getAbsoluteY());
                        entry.addProperty("width", comp.getWidth());
                        entry.addProperty("height", comp.getHeight());
                        entry.addProperty("visible", effectivelyVisible(comp));
                        entry.addProperty("hasOwnTooltip", hasLayoutTooltip(comp));
                        entry.addProperty("scrollOffset", invokeOptionalInt(comp, "getScrollOffset", 0));
                        entry.addProperty("maxScroll", invokeOptionalInt(comp, "getMaxScroll", 0));
                        entry.addProperty("scrollbar", invokeOptionalBool(comp, "isScrollbarVisible", false));
                        textBlockList.add(entry);
                    }
                    textBlockList.sort(new Comparator<JsonObject>() {
                        @Override
                        public int compare(JsonObject a, JsonObject b) {
                            return a.get("id").getAsString().compareTo(b.get("id").getAsString());
                        }
                    });
                    for (JsonObject entry : textBlockList) {
                        textBlocks.add(entry);
                    }
                    JsonObject response = ok();
                    response.add("buttons", buttons);
                    response.add("textBlocks", textBlocks);
                    // A map screen carries its own geometry snapshot; every other screen simply
                    // omits the member, so a reader either gets the map or learns this is not one.
                    java.lang.reflect.Method describeMap;
                    try {
                        describeMap = screen.getClass().getMethod("describeMapForReport");
                    } catch (NoSuchMethodException notAMapScreen) {
                        describeMap = null;
                    }
                    if (describeMap != null) {
                        Object mapResult;
                        try {
                            mapResult = describeMap.invoke(screen);
                        } catch (IllegalAccessException | java.lang.reflect.InvocationTargetException failure) {
                            throw new IllegalStateException("describeMapForReport failed", failure);
                        }
                        if (!(mapResult instanceof JsonObject)) {
                            throw new IllegalStateException("describeMapForReport did not return JsonObject");
                        }
                        response.add("navMap", (JsonObject) mapResult);
                    }
                    return response;
                });
            case "click_button_id":
                return runOnClientThread(() -> {
                    GuiScreen screen = Minecraft.getMinecraft().currentScreen;
                    if (screen == null) {
                        throw new IllegalStateException("No current GUI to click");
                    }
                    GuiButton match = requireClickableButton(screen, requireInt(request, "id"));
                    // Dispatch through actionPerformed rather than a synthetic
                    // mouse click: coordinate-free, and libVulpes' GuiModular
                    // forwards actionPerformed to every module — so this hits
                    // module-local buttons (planet selector grid, …) that never
                    // land in GuiScreen.buttonList. click_button_at is the
                    // pipeline form: the same button, found by id, clicked at
                    // its point by the screen's own mouseClicked.
                    invokeActionPerformed(screen, match);
                    return ok();
                });
            case "click_button_at":
                return runOnClientThread(() -> {
                    GuiScreen screen = Minecraft.getMinecraft().currentScreen;
                    if (screen == null) {
                        throw new IllegalStateException("No current GUI to click");
                    }
                    GuiButton match = requireClickableButton(screen, requireInt(request, "id"));
                    int x = match.x + match.width / 2;
                    int y = match.y + match.height / 2;
                    clickAt(screen, x, y, 0);
                    JsonObject response = ok();
                    response.addProperty("x", x);
                    response.addProperty("y", y);
                    return response;
                });
            case "click_slot_at":
                return runOnClientThread(() -> {
                    Minecraft mc = Minecraft.getMinecraft();
                    if (!(mc.currentScreen instanceof GuiContainer)) {
                        throw new IllegalStateException("Current GUI is not a container screen");
                    }
                    GuiContainer containerScreen = (GuiContainer) mc.currentScreen;
                    int slotId = requireInt(request, "slot");
                    Slot slot = null;
                    for (Slot candidate : containerScreen.inventorySlots.inventorySlots) {
                        if (candidate.slotNumber == slotId) {
                            slot = candidate;
                            break;
                        }
                    }
                    if (slot == null) {
                        throw new IllegalArgumentException("No slot " + slotId + " in the open container");
                    }
                    // A slot is drawn 16x16 at (guiLeft + xPos, guiTop + yPos); its centre is what a
                    // player aims at, and GuiContainer's own getSlotAtPosition decides what is hit.
                    int x = containerScreen.getGuiLeft() + slot.xPos + 8;
                    int y = containerScreen.getGuiTop() + slot.yPos + 8;
                    clickAt(containerScreen, x, y, boundedInt(request, "button", 0, 2));
                    JsonObject response = ok();
                    response.addProperty("x", x);
                    response.addProperty("y", y);
                    return response;
                });
            case "press_screen_key":
                return runOnClientThread(() -> {
                    GuiScreen screen = Minecraft.getMinecraft().currentScreen;
                    if (screen == null) {
                        throw new IllegalStateException("No current GUI to press a key on");
                    }
                    invokeKeyTyped(screen, (char) 0, requireInt(request, "keyCode"));
                    return ok();
                });
            case "report_slots":
                return runOnClientThread(() -> {
                    Minecraft mc = Minecraft.getMinecraft();
                    if (!(mc.currentScreen instanceof GuiContainer)) {
                        throw new IllegalStateException("Current GUI is not a container screen");
                    }
                    net.minecraft.inventory.Container container =
                            ((GuiContainer) mc.currentScreen).inventorySlots;
                    JsonArray slots = new JsonArray();
                    for (Slot slot : container.inventorySlots) {
                        JsonObject entry = new JsonObject();
                        entry.addProperty("slot", slot.slotNumber);
                        entry.addProperty("index", slot.getSlotIndex());
                        entry.addProperty("x", slot.xPos);
                        entry.addProperty("y", slot.yPos);
                        entry.addProperty("playerSlot",
                                mc.player != null && slot.inventory == mc.player.inventory);
                        ItemStack stack = slot.getStack();
                        entry.addProperty("hasStack", !stack.isEmpty());
                        entry.addProperty("item", stack.isEmpty()
                                ? "" : String.valueOf(stack.getItem().getRegistryName()));
                        entry.addProperty("count", stack.isEmpty() ? 0 : stack.getCount());
                        entry.addProperty("meta", stack.isEmpty() ? 0 : stack.getMetadata());
                        slots.add(entry);
                    }
                    JsonObject response = ok();
                    response.add("slots", slots);
                    return response;
                });
            case "click_slot":
                return runOnClientThread(() -> {
                    Minecraft mc = Minecraft.getMinecraft();
                    if (!(mc.currentScreen instanceof GuiContainer)) {
                        throw new IllegalStateException("Current GUI is not a container screen");
                    }
                    GuiContainer containerScreen = (GuiContainer) mc.currentScreen;
                    int slotId = requireInt(request, "slot");
                    int mouseButton = boundedInt(request, "button", 0, 2);
                    String modeName = request.has("mode")
                            ? request.get("mode").getAsString() : "PICKUP";
                    ClickType clickType;
                    try {
                        clickType = ClickType.valueOf(modeName.toUpperCase(Locale.ROOT));
                    } catch (IllegalArgumentException invalid) {
                        throw new IllegalArgumentException("Unknown click mode '" + modeName
                                + "' — expected one of PICKUP, QUICK_MOVE, SWAP, CLONE, THROW,"
                                + " QUICK_CRAFT, PICKUP_ALL");
                    }
                    Slot slot = null;
                    for (Slot candidate : containerScreen.inventorySlots.inventorySlots) {
                        if (candidate.slotNumber == slotId) {
                            slot = candidate;
                            break;
                        }
                    }
                    if (slot == null) {
                        throw new IllegalArgumentException("No container slot with id " + slotId);
                    }
                    invokeHandleMouseClick(containerScreen, slot, slotId, mouseButton, clickType);
                    return ok();
                });
            case "drag_screen_point":
                return runOnClientThread(() -> {
                    Minecraft mc = Minecraft.getMinecraft();
                    GuiScreen screen = mc.currentScreen;
                    if (screen == null) {
                        throw new IllegalStateException("No current GUI to drag");
                    }
                    int startX = requireInt(request, "startX");
                    int startY = requireInt(request, "startY");
                    int endX = requireInt(request, "endX");
                    int endY = requireInt(request, "endY");
                    int button = boundedInt(request, "button", 0, 2);
                    invokeMouseClicked(screen, startX, startY, button);
                    for (int step = 1; step <= 8; step++) {
                        int x = startX + (int) Math.round((endX - startX) * (step / 8.0D));
                        int y = startY + (int) Math.round((endY - startY) * (step / 8.0D));
                        invokeMouseClickMove(screen, x, y, button, step * 50L);
                    }
                    invokeMouseReleased(screen, endX, endY, button);
                    return ok();
                });
            case "focus_field":
                return runOnClientThread(() -> {
                    GuiScreen screen = Minecraft.getMinecraft().currentScreen;
                    if (screen == null) {
                        throw new IllegalStateException("No current GUI to focus");
                    }
                    String fieldName = requireString(request, "field");
                    GuiTextField textField = textField(screen, fieldName);
                    textField.setFocused(true);
                    textField.setCursorPositionEnd();
                    return ok();
                });
            case "type_text":
                return runOnClientThread(() -> {
                    Minecraft mc = Minecraft.getMinecraft();
                    GuiScreen screen = mc.currentScreen;
                    if (screen == null) {
                        throw new IllegalStateException("No current GUI to type into");
                    }
                    String text = requireString(request, "text");
                    for (int i = 0; i < text.length(); i++) {
                        char typed = text.charAt(i);
                        invokeKeyTyped(screen, typed, 0);
                    }
                    if (request.has("pressEnter") && request.get("pressEnter").getAsBoolean()) {
                        invokeKeyTyped(screen, '\n', Keyboard.KEY_RETURN);
                    }
                    return ok();
                });
            case "close_screen":
                return runOnClientThread(() -> {
                    Minecraft mc = Minecraft.getMinecraft();
                    if (mc.player != null) {
                        mc.player.closeScreen();
                    } else {
                        mc.displayGuiScreen(null);
                    }
                    return ok();
                });
            case "reset_client_state":
                // Puts the client back to the state a freshly-booted one is in, for the
                // channels that measurably survive a scenario when ONE harness carries
                // several. Measured 2026-08-06, all four fired at once on the second
                // scenario of a shared run: an open GuiModular, an action-bar overlay
                // still counting down at overlayTicks=50, an inherited hotbar, and a
                // player still standing where the previous scenario left him.
                //
                // Position and inventory are the SERVER's to reset (a tp / clear through
                // the command channel); everything reset here is client-owned state the
                // server cannot reach. The response reports what was actually found dirty
                // so a caller can assert on the reset instead of trusting it — a reset
                // nobody checks is indistinguishable from no reset at all.
                return runOnClientThread(() -> {
                    Minecraft mc = Minecraft.getMinecraft();
                    JsonObject response = ok();

                    String hadScreen = mc.currentScreen == null
                            ? "" : mc.currentScreen.getClass().getName();
                    if (mc.player != null) {
                        mc.player.closeScreen();
                    } else {
                        mc.displayGuiScreen(null);
                    }
                    response.addProperty("clearedScreen", hadScreen);

                    clearChatAndOverlay(mc, response);

                    // A key left down by set_key/holdKey keeps driving production input
                    // handlers into the next scenario.
                    net.minecraft.client.settings.KeyBinding.unPressAllKeys();
                    response.addProperty("keysReleased", true);

                    return response;
                });
            case "clear_chat":
                // The observation channel ALONE, with the screen left exactly as it is.
                //
                // A test that reads "the player was told X" must clear the chat immediately
                // before the stimulus, because the arrangement itself writes to that channel,
                // and a line it caused can still be in flight when its last command returns.
                // But a GUI
                // test's stimulus is a click on an OPEN screen, and reset_client_state closes
                // the screen, so using it to arm the channel destroys the arrangement it was
                // called to protect. Hence this narrower verb: same chat/overlay wipe, no
                // screen close, no key release.
                return runOnClientThread(() -> {
                    JsonObject response = ok();
                    clearChatAndOverlay(Minecraft.getMinecraft(), response);
                    return response;
                });
            case "report_state":
                return runOnClientThread(() -> {
                    Minecraft mc = Minecraft.getMinecraft();
                    JsonObject response = ok();
                    response.addProperty("worldReady", mc.world != null && mc.player != null);
                    response.addProperty("screen", mc.currentScreen == null ? "" : mc.currentScreen.getClass().getName());
                    response.addProperty("ticks", clientTicks.get());
                    response.addProperty("screenWidth", mc.currentScreen == null ? 0 : mc.currentScreen.width);
                    response.addProperty("screenHeight", mc.currentScreen == null ? 0 : mc.currentScreen.height);
                    response.addProperty("guiLeft", 0);
                    response.addProperty("guiTop", 0);
                    response.addProperty("guiXSize", 0);
                    response.addProperty("guiYSize", 0);
                    if (mc.currentScreen instanceof net.minecraft.client.gui.inventory.GuiContainer) {
                        net.minecraft.client.gui.inventory.GuiContainer containerScreen = (net.minecraft.client.gui.inventory.GuiContainer) mc.currentScreen;
                        response.addProperty("guiLeft", intField(containerScreen, "guiLeft"));
                        response.addProperty("guiTop", intField(containerScreen, "guiTop"));
                        response.addProperty("guiXSize", intField(containerScreen, "xSize"));
                        response.addProperty("guiYSize", intField(containerScreen, "ySize"));
                    }
                    if (mc.world != null) {
                        // What the CLIENT believes about the world it is in. The world type arrives
                        // in the join/respawn packet and is what client-side generator and terrain
                        // code identifies the world by, so a mod publishing it per dimension is only
                        // verifiable from here.
                        response.addProperty("dimension", mc.world.provider.getDimension());
                        response.addProperty("worldType",
                                mc.world.getWorldInfo().getTerrainType() == null
                                        ? "" : mc.world.getWorldInfo().getTerrainType().getName());
                    }
                    if (mc.player != null) {
                        response.addProperty("selectedHotbar", mc.player.inventory.currentItem);
                        response.addProperty("playerX", mc.player.posX);
                        response.addProperty("playerY", mc.player.posY);
                        response.addProperty("playerZ", mc.player.posZ);
                        response.addProperty("playerEyeHeightBlocks", mc.player.getEyeHeight());
                        response.addProperty("playerYaw", mc.player.rotationYaw);
                        response.addProperty("playerPitch", mc.player.rotationPitch);
                        // The client owns a player's movement, so his VELOCITY is what decides
                        // whether a server-side teleport survives the next few ticks: a body
                        // carrying a large one is moved back off wherever it was put, and a test
                        // reading only the position cannot tell that from a teleport that never
                        // arrived. Reported here so the answer is one read rather than an inference
                        // from two positions taken at unknown times.
                        response.addProperty("motionX", mc.player.motionX);
                        response.addProperty("motionY", mc.player.motionY);
                        response.addProperty("motionZ", mc.player.motionZ);
                        response.addProperty("onGround", mc.player.onGround);
                        response.addProperty("health", mc.player.getHealth());
                        response.addProperty("heldItem", mc.player.getHeldItemMainhand().isEmpty()
                                ? ""
                                : String.valueOf(mc.player.getHeldItemMainhand().getItem().getRegistryName()));
                    }
                    if (mc.currentScreen instanceof GuiContainer) {
                        response.addProperty("container", mc.currentScreen.getClass().getName());
                    }
                    return response;
                });
            case "report_riding_entity":
                return runOnClientThread(() -> {
                    Minecraft mc = Minecraft.getMinecraft();
                    JsonObject response = ok();
                    net.minecraft.entity.Entity ridden =
                            mc.player == null ? null : mc.player.getRidingEntity();
                    response.addProperty("riding", ridden != null);
                    if (ridden != null) {
                        response.addProperty("entityClass", ridden.getClass().getName());
                        response.addProperty("entityId", ridden.getEntityId());
                        response.addProperty("posX", ridden.posX);
                        response.addProperty("posY", ridden.posY);
                        response.addProperty("posZ", ridden.posZ);
                        response.addProperty("motionX", ridden.motionX);
                        response.addProperty("motionY", ridden.motionY);
                        response.addProperty("motionZ", ridden.motionZ);
                        response.addProperty("rotationYaw", ridden.rotationYaw);
                        response.addProperty("rotationPitch", ridden.rotationPitch);
                    }
                    return response;
                });
            case "set_look": {
                // Where he looks, given as a world yaw and pitch, and TURNED there the way his mouse turns
                // him: through Entity.turn, the method the game's own mouse handler feeds its deltas into,
                // so every hook on the turn runs (aboard a deck the mod turns his look in the DECK frame)
                // and vanilla clamps the pitch. The delta is the shortest one to the asked yaw; turn()
                // multiplies what it is given by 0.15 and subtracts the pitch, so it is handed the inverse.
                // A head is turned to a finite direction only: NaN or an infinity is refused, and a pitch
                // past straight up or down is clamped to vanilla's -90..90 before the delta is taken.
                float askedYaw = request.get("yaw").getAsFloat();
                float askedPitch = request.get("pitch").getAsFloat();
                if (Float.isNaN(askedYaw) || Float.isInfinite(askedYaw)
                        || Float.isNaN(askedPitch) || Float.isInfinite(askedPitch)) {
                    return refusedArguments(BridgeCommand.SET_LOOK, "yaw " + askedYaw + " / pitch " + askedPitch
                            + " is no direction a head can face");
                }
                final float pitch = net.minecraft.util.math.MathHelper.clamp(askedPitch, -90.0F, 90.0F);
                return runOnClientThread(() -> {
                    Minecraft mc = Minecraft.getMinecraft();
                    JsonObject response = ok();
                    if (mc.player != null) {
                        float dYaw = net.minecraft.util.math.MathHelper.wrapDegrees(askedYaw - mc.player.rotationYaw);
                        float dPitch = pitch - mc.player.rotationPitch;
                        mc.player.turn((float) (dYaw / TURN_SCALE), (float) (-dPitch / TURN_SCALE));
                        // The crosshair is picked along the HEAD yaw (EntityLivingBase#getLook): at the start of
                        // every tick, before that tick's clicks, and every frame between, interpolated from the
                        // head's previous value. The head takes rotationYaw only in the player's own tick, after
                        // the clicks, and its previous value one tick later — so for two ticks a turned look picks
                        // with the old or a part-way yaw and the new pitch, and a click in the first lands there.
                        // A look given at once is a look already held: the head is put where the player's tick
                        // puts it (EntityPlayer#updateEntityActionState: rotationYawHead = rotationYaw), its previous
                        // value with it.
                        mc.player.rotationYawHead = mc.player.rotationYaw;
                        mc.player.prevRotationYawHead = mc.player.rotationYaw;
                        response.addProperty("applied", true);
                        response.addProperty("yaw", mc.player.rotationYaw);
                        response.addProperty("pitch", mc.player.rotationPitch);
                    } else {
                        response.addProperty("applied", false);
                    }
                    response.addProperty("askedYaw", askedYaw);
                    response.addProperty("askedPitch", askedPitch);
                    return response;
                });
            }
            case "reconnect":
                return runOnClientThread(() -> {
                    // A REAL relog: quit the server connection and reconnect to the same
                    // address, exactly as the disconnect button + server rejoin would. The
                    // server sees a full player logout (data saved) and a fresh login; the
                    // client rebuilds its world and player entity. The control bridge lives
                    // at JVM level and survives. Callers follow with wait_world.
                    // The teardown itself is DEFERRED to the next client tick — closing the
                    // channel inside this scheduled task deadlocks against inbound packets
                    // (see pendingConnectionAction).
                    Minecraft mc = Minecraft.getMinecraft();
                    JsonObject response = ok();
                    if (mc.getConnection() == null || mc.world == null) {
                        response.addProperty("applied", false);
                        return response;
                    }
                    java.net.SocketAddress remote =
                            mc.getConnection().getNetworkManager().getRemoteAddress();
                    if (!(remote instanceof java.net.InetSocketAddress)) {
                        response.addProperty("applied", false);
                        return response;
                    }
                    java.net.InetSocketAddress addr = (java.net.InetSocketAddress) remote;
                    String host = addr.getAddress().getHostAddress();
                    int port = addr.getPort();
                    pendingConnectionAction.set(() -> {
                        // Step markers on stdout: a hang here leaves no stacktrace, and the
                        // surviving client.log's LAST marker names the hung step.
                        System.out.println("[forge-test] reconnect: quitting");
                        Minecraft m = Minecraft.getMinecraft();
                        if (m.world != null) {
                            m.world.sendQuittingDisconnectingPacket();
                        }
                        System.out.println("[forge-test] reconnect: unloading world");
                        m.loadWorld((net.minecraft.client.multiplayer.WorldClient) null);
                        System.out.println("[forge-test] reconnect: connecting to " + host + ":" + port);
                        m.displayGuiScreen(new net.minecraft.client.multiplayer.GuiConnecting(
                                new net.minecraft.client.gui.GuiMainMenu(), m, host, port));
                        System.out.println("[forge-test] reconnect: initiated");
                    });
                    response.addProperty("applied", true);
                    response.addProperty("host", host);
                    response.addProperty("port", port);
                    return response;
                });
            case "disconnect":
                return runOnClientThread(() -> {
                    // The DISCONNECT half of "reconnect": quit the server connection and STAY at
                    // the main menu, exactly as the player's own disconnect button would. The
                    // server performs a full logout (player data saved to disk) and the world
                    // keeps running without the player - which is the point: a test can now act
                    // on the server while the player is genuinely OFFLINE, then "connect" back.
                    // The address is remembered for that later "connect"; the control bridge
                    // lives at JVM level and survives without a world. The teardown is DEFERRED
                    // to the next client tick like reconnect's (see pendingConnectionAction).
                    Minecraft mc = Minecraft.getMinecraft();
                    JsonObject response = ok();
                    if (mc.getConnection() == null || mc.world == null) {
                        response.addProperty("applied", false);
                        return response;
                    }
                    java.net.SocketAddress remote =
                            mc.getConnection().getNetworkManager().getRemoteAddress();
                    if (!(remote instanceof java.net.InetSocketAddress)) {
                        response.addProperty("applied", false);
                        return response;
                    }
                    java.net.InetSocketAddress addr = (java.net.InetSocketAddress) remote;
                    lastServerHost = addr.getAddress().getHostAddress();
                    lastServerPort = addr.getPort();
                    pendingConnectionAction.set(() -> {
                        System.out.println("[forge-test] disconnect: quitting");
                        Minecraft m = Minecraft.getMinecraft();
                        if (m.world != null) {
                            m.world.sendQuittingDisconnectingPacket();
                        }
                        m.loadWorld((net.minecraft.client.multiplayer.WorldClient) null);
                        m.displayGuiScreen(new net.minecraft.client.gui.GuiMainMenu());
                        System.out.println("[forge-test] disconnect: at main menu");
                        publishWorldLiveness();
                        noteInstrumentEntered("client_connection_closed");
                        recordEvent("client_connection_closed", "\"worldAbsent\":" + (m.world == null));
                    });
                    response.addProperty("applied", true);
                    response.addProperty("host", lastServerHost);
                    response.addProperty("port", lastServerPort);
                    return response;
                });
            case "create_integrated_world":
            case "open_integrated_world":
                return runOnClientThread(() -> {
                    Minecraft mc = Minecraft.getMinecraft();
                    if (mc.world != null || mc.getIntegratedServer() != null) {
                        return error("A local world can only be opened from the main menu");
                    }
                    String folder = request.get("folder").getAsString();
                    if (!folder.matches("[A-Za-z0-9_-]+")) return error("Invalid local save folder: " + folder);
                    net.minecraft.world.storage.WorldInfo saved = mc.getSaveLoader().getWorldInfo(folder);
                    boolean create = "create_integrated_world".equals(request.get("command").getAsString());
                    if (create && new java.io.File(new java.io.File(mc.mcDataDir, "saves"), folder).exists())
                        return error("The local save folder already exists");
                    if (!create && saved == null) return error("The local save is missing or unreadable");
                    net.minecraft.world.WorldSettings settings = null;
                    String displayName;
                    if (create) {
                        String gameName = request.get("gameType").getAsString();
                        net.minecraft.world.GameType gameType = net.minecraft.world.GameType.getByName(gameName);
                        net.minecraft.world.WorldType worldType = net.minecraft.world.WorldType.parseWorldType(
                                request.get("worldType").getAsString());
                        if (!gameType.getName().equals(gameName) || worldType == null) return error("Unknown world settings");
                        settings = new net.minecraft.world.WorldSettings(request.get("seed").getAsLong(), gameType,
                                request.get("mapFeatures").getAsBoolean(), request.get("hardcore").getAsBoolean(), worldType);
                        settings.setGeneratorOptions(request.get("generatorOptions").getAsString());
                        if (request.get("commands").getAsBoolean()) settings.enableCommands();
                        if (request.get("bonusChest").getAsBoolean()) settings.enableBonusChest();
                        displayName = request.get("displayName").getAsString();
                    } else {
                        displayName = saved.getWorldName();
                    }
                    net.minecraft.world.WorldSettings launchSettings = settings;
                    pendingConnectionAction.set(() -> mc.launchIntegratedServer(folder, displayName, launchSettings));
                    return ok();
                });
            case "leave_integrated_world":
                return runOnClientThread(() -> {
                    Minecraft mc = Minecraft.getMinecraft();
                    if (!mc.isIntegratedServerRunning() || mc.world == null) return error("No local world is running");
                    pendingConnectionAction.set(() -> {
                        mc.world.sendQuittingDisconnectingPacket();
                        mc.loadWorld((net.minecraft.client.multiplayer.WorldClient) null);
                        mc.displayGuiScreen(new net.minecraft.client.gui.GuiMainMenu());
                        publishWorldLiveness();
                    });
                    return ok();
                });
            case "connect":
                return runOnClientThread(() -> {
                    // The CONNECT half: rejoin the server a prior "disconnect" left, exactly as
                    // the player's rejoin would - the server sees a fresh login and re-reads the
                    // player's saved data. Asynchronous like "reconnect": callers follow with
                    // wait_world. Fails loudly without a remembered address (a connect that
                    // silently went nowhere would make every later observation unattributable),
                    // and no-ops when a world is already up (the caller's sequencing is broken).
                    Minecraft mc = Minecraft.getMinecraft();
                    JsonObject response = ok();
                    if (mc.getConnection() != null && mc.world != null) {
                        response.addProperty("applied", false);
                        return response;
                    }
                    if (lastServerHost == null) {
                        return error("connect without a prior disconnect: no remembered address");
                    }
                    mc.displayGuiScreen(new net.minecraft.client.multiplayer.GuiConnecting(
                            new net.minecraft.client.gui.GuiMainMenu(), mc,
                            lastServerHost, lastServerPort));
                    response.addProperty("applied", true);
                    response.addProperty("host", lastServerHost);
                    response.addProperty("port", lastServerPort);
                    return response;
                });
            case "turn_look": {
                // A mouse moves the head by a finite delta: NaN or an infinity is no movement a hand makes,
                // and Entity.turn would write it straight into the rotation.
                float askedDeltaYaw = request.get("deltaYaw").getAsFloat();
                float askedDeltaPitch = request.get("deltaPitch").getAsFloat();
                if (Float.isNaN(askedDeltaYaw) || Float.isInfinite(askedDeltaYaw)
                        || Float.isNaN(askedDeltaPitch) || Float.isInfinite(askedDeltaPitch)) {
                    return refusedArguments(BridgeCommand.TURN_LOOK, "delta yaw " + askedDeltaYaw + " / pitch "
                            + askedDeltaPitch + " is no movement a mouse makes");
                }
                return runOnClientThread(() -> {
                    Minecraft mc = Minecraft.getMinecraft();
                    float dYaw = askedDeltaYaw;
                    float dPitch = askedDeltaPitch;
                    JsonObject response = ok();
                    if (mc.player != null) {
                        // The REAL mouse path: Entity.turn is exactly what the game's own
                        // mouse handler feeds accumulated deltas into, so mod hooks on the
                        // turn (frame-relative look transforms) run - unlike set_look,
                        // which writes the rotation fields directly.
                        mc.player.turn(dYaw, dPitch);
                        response.addProperty("applied", true);
                        response.addProperty("yaw", mc.player.rotationYaw);
                        response.addProperty("pitch", mc.player.rotationPitch);
                    } else {
                        response.addProperty("applied", false);
                    }
                    return response;
                });
            }
            case "report_key_bindings":
                return runOnClientThread(() -> {
                    JsonObject response = ok();
                    JsonArray bindings = new JsonArray();
                    for (net.minecraft.client.settings.KeyBinding binding : Minecraft.getMinecraft().gameSettings.keyBindings) {
                        JsonObject row = new JsonObject();
                        row.addProperty("description", binding.getKeyDescription());
                        row.addProperty("keyCode", binding.getKeyCode());
                        row.addProperty("context", binding.getKeyConflictContext().toString());
                        bindings.add(row);
                    }
                    response.add("bindings", bindings);
                    return response;
                });
            case "rebind_key":
                return runOnClientThread(() -> {
                    Minecraft mc = Minecraft.getMinecraft();
                    String description = requireString(request, "description");
                    int keyCode = requireInt(request, "keyCode");
                    net.minecraft.client.settings.KeyBinding found = null;
                    for (net.minecraft.client.settings.KeyBinding binding : mc.gameSettings.keyBindings) {
                        if (description.equals(binding.getKeyDescription())) {
                            if (found != null) {
                                throw new IllegalArgumentException("ambiguous key binding: " + description);
                            }
                            found = binding;
                        }
                    }
                    if (found == null) {
                        throw new IllegalArgumentException("no key binding: " + description);
                    }
                    int previous = found.getKeyCode();
                    mc.gameSettings.setOptionKeyBinding(found, keyCode);
                    net.minecraft.client.settings.KeyBinding.resetKeyBindingArrayAndHash();
                    JsonObject response = ok();
                    response.addProperty("previousKeyCode", previous);
                    response.addProperty("keyCode", found.getKeyCode());
                    return response;
                });
            case "set_key":
                return runOnClientThread(() -> {
                    int keyCode = requireInt(request, "keyCode");
                    boolean pressed = request.has("pressed") && request.get("pressed").getAsBoolean();
                    // Drive the binding's held-state (isKeyDown) and, on press, a
                    // single isPressed() edge via onTick — mirroring a real key.
                    net.minecraft.client.settings.KeyBinding.setKeyBindState(keyCode, pressed);
                    if (pressed) {
                        net.minecraft.client.settings.KeyBinding.onTick(keyCode);
                    }
                    // ...and fire Forge's KeyInputEvent, exactly where the real keyboard fires it:
                    // Minecraft.runTickKeyboard calls FMLCommonHandler.fireKeyInput() at the end of
                    // EVERY iteration of its `while (Keyboard.next())` loop — press and release
                    // alike. Without this, an injected key drives only handlers that POLL key state
                    // on ClientTickEvent; every edge-triggered handler subscribed to
                    // InputEvent.KeyInputEvent (the idiomatic place for a one-shot toggle key) is
                    // unreachable from a test, and a test that "presses" such a key silently
                    // asserts nothing. Note the event carries no key: a handler that reads
                    // Keyboard.getEventKey()/getEventKeyState() directly still sees LWJGL's own
                    // (here: empty) event state, so it must poll its KeyBinding instead.
                    net.minecraftforge.fml.common.FMLCommonHandler.instance().fireKeyInput();
                    JsonObject response = ok();
                    response.addProperty("keyCode", keyCode);
                    response.addProperty("pressed", pressed);
                    return response;
                });
            case "read_static_field":
                return runOnClientThread(() -> {
                    String className = requireString(request, "className");
                    String fieldName = requireString(request, "fieldName");
                    JsonObject response = ok();
                    try {
                        Class<?> clazz = Class.forName(className);
                        java.lang.reflect.Field field = findField(clazz, fieldName);
                        field.setAccessible(true);
                        Object value = field.get(null);
                        response.addProperty("isNull", value == null);
                        response.addProperty("value", value == null ? "" : String.valueOf(value));
                        response.addProperty("type", value == null ? "null" : value.getClass().getName());
                    } catch (Throwable t) {
                        throw new IllegalStateException("read_static_field(" + className + "#"
                                + fieldName + ") failed: " + t, t);
                    }
                    return response;
                });
            case "use_item":
                // Right-click the held item "in the air" (no block target):
                // PlayerControllerMP.processRightClick sends the real
                // CPacketPlayerTryUseItem, so Item.onItemRightClick runs on
                // both sides against the real player.
                return runOnClientThread(() -> {
                    Minecraft mc = Minecraft.getMinecraft();
                    if (mc.player == null || mc.world == null) {
                        throw new IllegalStateException("use_item: client world/player not ready");
                    }
                    net.minecraft.util.EnumActionResult result = mc.playerController
                            .processRightClick(mc.player, mc.world, EnumHand.MAIN_HAND);
                    JsonObject response = ok();
                    response.addProperty("result", result.name());
                    return response;
                });
            case "report_chat":
                // Recent lines of the client chat overlay (GuiNewChat), newest
                // first — i18n ALREADY RESOLVED, exactly what the player reads.
                // The honest observation for "the player got a chat message".
                // Also reports the ACTION-BAR overlay (GuiIngame.setOverlayMessage,
                // the GAME_INFO chat type) under "overlay"/"overlayTicks" — those
                // messages never enter GuiNewChat, so without this a server's
                // action-bar reply is invisible to the harness. "overlay" is the
                // last one shown (empty before any); overlayTicks > 0 = still on
                // screen right now.
                return runOnClientThread(() -> {
                    Minecraft mc = Minecraft.getMinecraft();
                    int limit = request.has("limit") ? request.get("limit").getAsInt() : 20;
                    JsonObject response = ok();
                    JsonArray lines = new JsonArray();
                    if (mc.ingameGUI != null) {
                        try {
                            net.minecraft.client.gui.GuiNewChat chat = mc.ingameGUI.getChatGUI();
                            java.lang.reflect.Field f = findField(chat.getClass(), "chatLines");
                            f.setAccessible(true);
                            @SuppressWarnings("unchecked")
                            List<net.minecraft.client.gui.ChatLine> raw =
                                    (List<net.minecraft.client.gui.ChatLine>) f.get(chat);
                            for (int i = 0; i < raw.size() && i < limit; i++) {
                                lines.add(raw.get(i).getChatComponent().getUnformattedText());
                            }
                            java.lang.reflect.Field overlayF =
                                    findField(mc.ingameGUI.getClass(), "overlayMessage");
                            overlayF.setAccessible(true);
                            response.addProperty("overlay",
                                    String.valueOf(overlayF.get(mc.ingameGUI)));
                            java.lang.reflect.Field overlayTimeF =
                                    findField(mc.ingameGUI.getClass(), "overlayMessageTime");
                            overlayTimeF.setAccessible(true);
                            response.addProperty("overlayTicks", overlayTimeF.getInt(mc.ingameGUI));
                        } catch (Throwable t) {
                            throw new IllegalStateException("report_chat failed: " + t, t);
                        }
                    }
                    response.add("lines", lines);
                    response.addProperty("count", lines.size());
                    return response;
                });
            case "report_player_items":
                // Client-side view of the player's held/offhand/armor/main
                // inventory stacks (id, count, NBT string). This is the synced
                // state the HUD and inventory screen render from — the honest
                // layer for "the suit's air tank drained" style assertions.
                return runOnClientThread(() -> {
                    Minecraft mc = Minecraft.getMinecraft();
                    JsonObject response = ok();
                    if (mc.player == null) {
                        response.addProperty("worldReady", false);
                        return response;
                    }
                    response.addProperty("worldReady", true);
                    response.addProperty("selectedHotbar", mc.player.inventory.currentItem);
                    response.add("held", stackJson(mc.player.getHeldItemMainhand()));
                    response.add("offhand", stackJson(mc.player.getHeldItemOffhand()));
                    JsonArray armor = new JsonArray();
                    for (ItemStack stack : mc.player.inventory.armorInventory) {
                        armor.add(stackJson(stack)); // index 0=feet … 3=head
                    }
                    response.add("armor", armor);
                    JsonArray main = new JsonArray();
                    for (ItemStack stack : mc.player.inventory.mainInventory) {
                        main.add(stackJson(stack));
                    }
                    response.add("main", main);
                    return response;
                });
            case "report_entities":
                // Entities in the CLIENT world near the player, optionally
                // filtered by a class-name substring. Pins "the client actually
                // sees the spawned/tracked entity", which no server query can.
                return runOnClientThread(() -> {
                    Minecraft mc = Minecraft.getMinecraft();
                    if (mc.player == null || mc.world == null) {
                        throw new IllegalStateException("report_entities: client world/player not ready");
                    }
                    double radius = request.has("radius") ? request.get("radius").getAsDouble() : 64.0D;
                    String needle = request.has("classContains")
                            ? requireString(request, "classContains") : "";
                    JsonObject response = ok();
                    JsonArray entities = new JsonArray();
                    for (net.minecraft.entity.Entity entity : mc.world.loadedEntityList) {
                        if (entity == mc.player) continue;
                        if (!needle.isEmpty() && !entity.getClass().getName().contains(needle)) continue;
                        if (mc.player.getDistance(entity) > radius) continue;
                        JsonObject je = new JsonObject();
                        je.addProperty("class", entity.getClass().getName());
                        je.addProperty("id", entity.getEntityId());
                        je.addProperty("x", entity.posX);
                        je.addProperty("y", entity.posY);
                        je.addProperty("z", entity.posZ);
                        entities.add(je);
                    }
                    response.add("entities", entities);
                    response.addProperty("count", entities.size());
                    return response;
                });
            case "report_mouse_over":
                // What the client's own crosshair is pointing at: mc.objectMouseOver,
                // refreshed every tick by Minecraft.runTick (entityRenderer.getMouseOver),
                // which is the SAME field vanilla's rightClickMouse() reads to decide what a
                // right-click hits. Without it, "the bot aimed at nothing" and "the click was
                // aimed correctly but refused" are indistinguishable — so a red key-press test
                // cannot say which hop failed. Read-only.
                return runOnClientThread(() -> {
                    Minecraft mc = Minecraft.getMinecraft();
                    JsonObject response = ok();
                    net.minecraft.util.math.RayTraceResult hit = mc.objectMouseOver;
                    response.addProperty("present", hit != null);
                    response.addProperty("typeOfHit", hit == null ? "" : hit.typeOfHit.name());
                    if (hit != null) {
                        BlockPos hitPos = hit.getBlockPos();
                        response.addProperty("hasBlockPos", hitPos != null);
                        if (hitPos != null) {
                            response.addProperty("blockX", hitPos.getX());
                            response.addProperty("blockY", hitPos.getY());
                            response.addProperty("blockZ", hitPos.getZ());
                            // The block AT that position in the CLIENT world. On a physics-mod
                            // ship the raytrace reports the ship's own (subspace) position, so
                            // this is what tells a test whether the pos it got back names the
                            // block it meant to aim at.
                            response.addProperty("block", mc.world == null ? ""
                                    : String.valueOf(mc.world.getBlockState(hitPos)
                                            .getBlock().getRegistryName()));
                        }
                        response.addProperty("sideHit",
                                hit.sideHit == null ? "" : hit.sideHit.name());
                        if (hit.hitVec != null) {
                            response.addProperty("hitX", hit.hitVec.x);
                            response.addProperty("hitY", hit.hitVec.y);
                            response.addProperty("hitZ", hit.hitVec.z);
                        }
                        response.addProperty("entityClass", hit.entityHit == null ? ""
                                : hit.entityHit.getClass().getName());
                        response.addProperty("entityId",
                                hit.entityHit == null ? -1 : hit.entityHit.getEntityId());
                    }
                    return response;
                });
            case "use_mouse_over":
                // Right-click WHATEVER THE CROSSHAIR IS ON, by calling vanilla's own dispatch.
                //
                // `interact_block` is told which block to hit; that answers "does interacting with
                // THIS position work". It cannot answer "is the block the player interacts with the
                // one his crosshair outlines", because the caller supplies the very position under
                // test. Vanilla decides that itself in Minecraft.rightClickMouse, which reads
                // mc.objectMouseOver — so this INVOKES that method rather than reproducing what it
                // does. Reproducing it would put a copy of the dispatch in the harness, and a copy
                // agrees with production until the day production changes.
                //
                // Private, hence reflection: the dev runtime carries MCP names, and the harness runs
                // nowhere else. A rename shows up as a loud NoSuchMethodException, not a silent miss.
                //
                // The crosshair is reported as it stood AT THE MOMENT OF THE CLICK, in this same
                // response: reading it in a separate socket call is a second frame, and the whole
                // question is what the click and the outline saw on ONE frame.
                return runOnClientThread(() -> {
                    Minecraft mc = Minecraft.getMinecraft();
                    if (mc.player == null || mc.world == null) {
                        throw new IllegalStateException("use_mouse_over: client world/player not ready");
                    }
                    JsonObject response = ok();
                    net.minecraft.util.math.RayTraceResult hit = mc.objectMouseOver;
                    response.addProperty("aimedAtBlock", hit != null
                            && hit.typeOfHit == net.minecraft.util.math.RayTraceResult.Type.BLOCK);
                    BlockPos aimed = hit == null ? null : hit.getBlockPos();
                    response.addProperty("blockX", aimed == null ? Integer.MIN_VALUE : aimed.getX());
                    response.addProperty("blockY", aimed == null ? Integer.MIN_VALUE : aimed.getY());
                    response.addProperty("blockZ", aimed == null ? Integer.MIN_VALUE : aimed.getZ());
                    response.addProperty("blockBefore", aimed == null ? ""
                            : String.valueOf(mc.world.getBlockState(aimed).getBlock().getRegistryName()));
                    try {
                        java.lang.reflect.Method dispatch =
                                Minecraft.class.getDeclaredMethod("rightClickMouse");
                        dispatch.setAccessible(true);
                        dispatch.invoke(mc);
                    } catch (Exception e) {
                        throw new IllegalStateException("use_mouse_over: rightClickMouse failed: " + e, e);
                    }
                    return response;
                });
            case "interact_block":
                // Real right-click: PlayerControllerMP.processRightClickBlock
                // sends CPacketPlayerTryUseItemOnBlock, so the server's
                // interaction path (reach checks, Block.onBlockActivated, bed
                // trySleep, ...) runs against the real player.
                return runOnClientThread(() -> {
                    Minecraft mc = Minecraft.getMinecraft();
                    if (mc.player == null || mc.world == null) {
                        throw new IllegalStateException("interact_block: client world/player not ready");
                    }
                    BlockPos pos = new BlockPos(requireInt(request, "x"),
                            requireInt(request, "y"), requireInt(request, "z"));
                    Vec3d hit = new Vec3d(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
                    net.minecraft.util.EnumActionResult result = mc.playerController
                            .processRightClickBlock(mc.player, mc.world, pos,
                                    EnumFacing.UP, hit, EnumHand.MAIN_HAND);
                    JsonObject response = ok();
                    response.addProperty("result", result.name());
                    return response;
                });
            case "report_mods":
                // The two counts the vanilla main menu shows ("N mods loaded,
                // M mods active" — FMLCommonHandler.getBrandings reads exactly
                // these lists), plus the loaded modids. A loaded-but-never-
                // active container shows up here as a count mismatch.
                return runOnClientThread(() -> {
                    JsonObject response = ok();
                    List<net.minecraftforge.fml.common.ModContainer> loaded =
                            net.minecraftforge.fml.common.Loader.instance().getModList();
                    List<net.minecraftforge.fml.common.ModContainer> active =
                            net.minecraftforge.fml.common.Loader.instance().getActiveModList();
                    response.addProperty("loadedCount", loaded.size());
                    response.addProperty("activeCount", active.size());
                    JsonArray ids = new JsonArray();
                    for (net.minecraftforge.fml.common.ModContainer mod : loaded) {
                        ids.add(mod.getModId());
                    }
                    response.add("loadedModIds", ids);
                    return response;
                });
            case "send_chat":
                // One chat line exactly as typed by the player (commands
                // included): EntityPlayerSP.sendChatMessage → CPacketChatMessage,
                // so the server sees a real player sender — its world,
                // permissions and CommandEvent hooks follow the production
                // path, unlike console-driven commands.
                return runOnClientThread(() -> {
                    Minecraft mc = Minecraft.getMinecraft();
                    if (mc.player == null) {
                        throw new IllegalStateException("send_chat: client player not in world yet");
                    }
                    mc.player.sendChatMessage(requireString(request, "message"));
                    return ok();
                });
            case "report_weather":
                // Client-side view of vanilla weather state for whatever
                // dimension the client is currently in. Reports what the
                // PLAYER is seeing — different from a server-side query
                // because vanilla syncs weather via SPacketChangeGameState
                // (begin/end raining + strength edges), so this is the
                // canonical way to assert that those packets reached the
                // rendered frame after a server-side weather change or a
                // cross-dimension teleport.
                return runOnClientThread(() -> {
                    Minecraft mc = Minecraft.getMinecraft();
                    JsonObject response = ok();
                    if (mc.world == null) {
                        response.addProperty("worldReady", false);
                        return response;
                    }
                    response.addProperty("worldReady", true);
                    response.addProperty("dim", mc.world.provider.getDimension());
                    response.addProperty("worldInfoClass", mc.world.getWorldInfo().getClass().getName());
                    response.addProperty("isRaining", mc.world.getWorldInfo().isRaining());
                    response.addProperty("isThundering", mc.world.getWorldInfo().isThundering());
                    response.addProperty("rainTime", mc.world.getWorldInfo().getRainTime());
                    response.addProperty("thunderTime", mc.world.getWorldInfo().getThunderTime());
                    response.addProperty("rainStrength", mc.world.getRainStrength(1.0f));
                    response.addProperty("thunderStrength", mc.world.getThunderStrength(1.0f));
                    response.addProperty("playerReady", mc.player != null);
                    if (mc.player != null) {
                        BlockPos feet = new BlockPos(mc.player.posX, mc.player.posY, mc.player.posZ);
                        boolean loaded = mc.world.isBlockLoaded(feet);
                        response.addProperty("playerChunkLoaded", loaded);
                        response.addProperty("playerEntityId", mc.player.getEntityId());
                        response.addProperty("playerX", mc.player.posX);
                        response.addProperty("playerY", mc.player.posY);
                        response.addProperty("playerZ", mc.player.posZ);
                        response.addProperty("playerInWater", mc.player.isInWater());
                        if (loaded) {
                            response.addProperty("rainingAtFeet", mc.world.isRainingAt(feet));
                            response.addProperty("canSeeSky", mc.world.canSeeSky(feet));
                            response.addProperty("heightMapY", mc.world.getHeight(feet.getX(), feet.getZ()));
                            response.addProperty("precipitationY", mc.world.getPrecipitationHeight(feet).getY());
                            response.addProperty("rainingAtHead", mc.world.isRainingAt(
                                    new BlockPos(mc.player.posX, mc.player.posY + mc.player.height, mc.player.posZ)));
                            response.addProperty("biome", String.valueOf(mc.world.getBiome(feet).getRegistryName()));
                        }
                    }
                    return response;
                });
            case "report_spawn":
                // Client-side view of the spawn point for the dim the client is
                // currently in — precisely the two fields
                // NetHandlerPlayClient.handleSpawnPosition writes when
                // SPacketSpawnPosition arrives:
                //     mc.player.setSpawnPoint(pos, true)
                //     mc.world.getWorldInfo().setSpawn(pos)
                // WorldClient seeds worldInfo's spawn to the placeholder
                // (8,64,8) in its constructor and is rebuilt from scratch on
                // every dimension change, so these values are the canonical
                // observation for "did the spawn-position packet reach the
                // client for the dim it is in". No server-side query can see
                // this: the server's own state is identical whether or not the
                // packet was sent.
                return runOnClientThread(() -> {
                    Minecraft mc = Minecraft.getMinecraft();
                    JsonObject response = ok();
                    if (mc.world == null) {
                        response.addProperty("worldReady", false);
                        return response;
                    }
                    response.addProperty("worldReady", true);
                    response.addProperty("dim", mc.world.provider.getDimension());
                    response.addProperty("worldInfoClass", mc.world.getWorldInfo().getClass().getName());
                    response.addProperty("spawnX", mc.world.getWorldInfo().getSpawnX());
                    response.addProperty("spawnY", mc.world.getWorldInfo().getSpawnY());
                    response.addProperty("spawnZ", mc.world.getWorldInfo().getSpawnZ());
                    // World.getSpawnPoint() adds the provider indirection and a
                    // world-border clamp — reporting it too makes a
                    // provider-level divergence visible instead of silent, and
                    // it is the exact expression the SERVER packs into the
                    // packet.
                    BlockPos worldSpawn = mc.world.getSpawnPoint();
                    response.addProperty("worldSpawnX", worldSpawn.getX());
                    response.addProperty("worldSpawnY", worldSpawn.getY());
                    response.addProperty("worldSpawnZ", worldSpawn.getZ());
                    if (mc.player == null) {
                        response.addProperty("playerReady", false);
                        return response;
                    }
                    response.addProperty("playerReady", true);
                    // getBedLocation() delegates to getBedLocation(this.dimension),
                    // which reads spawnPos for dim 0 and spawnChunkMap otherwise —
                    // mirroring the branch setSpawnPoint(pos, forced) takes. So
                    // this is dimension-correct on Stellurgy planets too. null means the
                    // packet never arrived.
                    BlockPos bed = mc.player.getBedLocation();
                    response.addProperty("hasBedLocation", bed != null);
                    if (bed != null) {
                        response.addProperty("bedX", bed.getX());
                        response.addProperty("bedY", bed.getY());
                        response.addProperty("bedZ", bed.getZ());
                    }
                    return response;
                });
            case "report_sounds": {
                // Sound locations the client SoundManager was asked to play
                // since the last clear_sounds — PlaySoundEvent fires per
                // playSound(ISound) on the real client. NOTE: the event fires
                // BEFORE asset resolution, so this observes the play REQUEST
                // reaching the SoundManager, not asset existence / audibility.
                // Includes vanilla ambience/music; the caller filters.
                // managerLoaded=false means the sound system never initialised
                // (no audio device) and NOTHING will ever be recorded — callers
                // should Assume on it instead of misdiagnosing.
                JsonObject response = ok();
                JsonArray sounds = new JsonArray();
                synchronized (soundLogLock) {
                    for (String sound : playedSounds) {
                        sounds.add(sound);
                    }
                }
                response.add("sounds", sounds);
                response.addProperty("total", soundsTotal.get());
                boolean managerLoaded = false;
                try {
                    Object handler = Minecraft.getMinecraft().getSoundHandler();
                    java.lang.reflect.Field sndManager = findField(handler.getClass(), "sndManager");
                    sndManager.setAccessible(true);
                    Object manager = sndManager.get(handler);
                    java.lang.reflect.Field loaded = findField(manager.getClass(), "loaded");
                    loaded.setAccessible(true);
                    managerLoaded = loaded.getBoolean(manager);
                } catch (ReflectiveOperationException | RuntimeException e) {
                    response.addProperty("managerLoadedError", String.valueOf(e));
                }
                response.addProperty("managerLoaded", managerLoaded);
                return response;
            }
            case "event_mark":
                // The sequence a reader asks `event_since` for, taken BEFORE the action under test.
                // That is what removes the start race a poll always has: records are buffered, so a
                // reader arriving late still sees everything that happened after its mark.
                synchronized (eventLogLock) {
                    JsonObject markReply = ok();
                    markReply.addProperty("seq", eventSeq);
                    markReply.addProperty("recording", eventsRecording);
                    return markReply;
                }
            case "event_since": {
                // Everything recorded at or after `seq`, in order, optionally filtered by type.
                // `recording` and `dropped` ride along on purpose: "nothing happened", "nobody was
                // listening" and "the ring overflowed" must never be the same reply.
                long from = requireInt(request, "seq");
                String wanted = request.has("type") ? request.get("type").getAsString() : null;
                StringBuilder sb = new StringBuilder("{\"ok\":true,\"recording\":")
                        .append(eventsRecording).append(",\"dropped\":");
                int matched = 0;
                StringBuilder items = new StringBuilder();
                synchronized (eventLogLock) {
                    sb.append(eventsDroppedTotal()).append(",\"droppedByType\":{");
                    int d = 0;
                    for (java.util.Map.Entry<String, Long> e : eventsDroppedByType.entrySet()) {
                        if (d++ > 0) {
                            sb.append(',');
                        }
                        sb.append('"').append(e.getKey()).append("\":").append(e.getValue());
                    }
                    // Which observation points have EXECUTED on this side. An empty `events` list is
                    // only an answer once this says somebody was looking: a mixin that never wove, one
                    // that wove but whose method never ran, and one that ran and saw nothing are
                    // otherwise the same reply — and the first two read as the third.
                    sb.append("},\"instruments\":").append(instrumentsEntered());
                    sb.append(",\"from\":").append(from);
                    // Merged across the per-type rings and re-ordered by sequence: ORDER is what a
                    // chain assertion reads, and once the rings are separate the sequence is the
                    // only thing still carrying it.
                    java.util.List<String> merged = new java.util.ArrayList<>();
                    for (java.util.ArrayDeque<String> ring : eventLog.values()) {
                        for (String record : ring) {
                            long seq = seqOf(record);
                            if (seq < from) {
                                continue;
                            }
                            if (wanted != null && !record.contains("\"type\":\"" + wanted + "\"")) {
                                continue;
                            }
                            merged.add(record);
                        }
                    }
                    java.util.Collections.sort(merged, new java.util.Comparator<String>() {
                        @Override
                        public int compare(String a, String b) {
                            return Long.compare(seqOf(a), seqOf(b));
                        }
                    });
                    for (String record : merged) {
                        if (matched++ > 0) {
                            items.append(',');
                        }
                        items.append(record);
                    }
                }
                // `count` BEFORE the records, like every other envelope key: a reader that takes the
                // first `"count":` in the text must never meet a record's own field first (the server
                // probe was bitten by exactly that on 2026-09-05).
                sb.append(",\"count\":").append(matched)
                        .append(",\"events\":[").append(items).append("]}");
                return new com.google.gson.JsonParser().parse(sb.toString()).getAsJsonObject();
            }
            case "clear_sounds":
                // Reset the played-sound log (see report_sounds) so a test can
                // scope its assertion to sounds triggered after this point.
                synchronized (soundLogLock) {
                    playedSounds.clear();
                }
                return ok();
            case "block_state":
                return runOnClientThread(() -> {
                    Minecraft mc = Minecraft.getMinecraft();
                    BlockPos pos = new BlockPos(requireInt(request, "x"), requireInt(request, "y"), requireInt(request, "z"));
                    JsonObject response = ok();
                    if (mc.world == null) {
                        response.addProperty("block", "");
                        response.addProperty("tile", "");
                        response.addProperty("loaded", false);
                        return response;
                    }
                    response.addProperty("loaded", mc.world.isBlockLoaded(pos));
                    // `loaded` is vanilla's `isBlockLoaded`, which on the client answers TRUE for the
                    // blank EmptyChunk it stands in for every chunk the server has not sent — so it
                    // cannot say whether the client HOLDS the chunk. `chunkEmpty` can: a chunk the
                    // server sent is a real Chunk, and only the stand-in reports isEmpty().
                    response.addProperty("chunkEmpty", mc.world.getChunkFromBlockCoords(pos).isEmpty());
                    if (mc.world.isBlockLoaded(pos)) {
                        response.addProperty("block", String.valueOf(mc.world.getBlockState(pos).getBlock().getRegistryName()));
                        response.addProperty("tile", mc.world.getTileEntity(pos) == null
                                ? ""
                                : mc.world.getTileEntity(pos).getClass().getName());
                    } else {
                        response.addProperty("block", "");
                        response.addProperty("tile", "");
                    }
                    return response;
                });
            case "tile_nbt":
                // What the CLIENT's own tile entity holds, as the tile itself describes it.
                // block_state answers which class is there; this answers what that instance believes,
                // which is the only honest way to ask whether a server-side change reached the client
                // — a renderer's output is not readable from here, but the state it draws from is.
                // Reads getUpdateTag() rather than writeToNBT(): the update tag is exactly the subset
                // a tile chooses to replicate, so a test that reads it is asking about the wire and
                // not about the tile's private bookkeeping.
                return runOnClientThread(() -> {
                    Minecraft mc = Minecraft.getMinecraft();
                    BlockPos pos = new BlockPos(requireInt(request, "x"), requireInt(request, "y"),
                            requireInt(request, "z"));
                    JsonObject response = ok();
                    net.minecraft.tileentity.TileEntity tile =
                            mc.world == null ? null : mc.world.getTileEntity(pos);
                    response.addProperty("present", tile != null);
                    response.addProperty("tile", tile == null ? "" : tile.getClass().getName());
                    response.addProperty("nbt", tile == null ? "" : tile.getUpdateTag().toString());
                    return response;
                });
            case "invoke_static_int":
                // Drive a mod's own CLIENT-side input entry point on the client thread. The sibling of
                // set_key: that one writes KeyBinding state rather than feeding the LWJGL key queue,
                // and this one calls the method the mouse handler calls rather than feeding the LWJGL
                // mouse queue. Both run the real client code; neither invents the outcome.
                return runOnClientThread(() -> {
                    String className = requireString(request, "className");
                    String methodName = requireString(request, "methodName");
                    JsonArray args = request.has("intArgs")
                            ? request.getAsJsonArray("intArgs") : new JsonArray();
                    Class<?>[] types = new Class<?>[args.size()];
                    Object[] values = new Object[args.size()];
                    for (int i = 0; i < args.size(); i++) {
                        types[i] = int.class;
                        values[i] = args.get(i).getAsInt();
                    }
                    JsonObject response = ok();
                    try {
                        Class<?> clazz = Class.forName(className);
                        java.lang.reflect.Method method = clazz.getDeclaredMethod(methodName, types);
                        method.setAccessible(true);
                        Object result = method.invoke(null, values);
                        response.addProperty("returned", result == null ? "" : String.valueOf(result));
                    } catch (Throwable t) {
                        throw new IllegalStateException("invoke_static_int(" + className + "#"
                                + methodName + ") failed: " + t, t);
                    }
                    return response;
                });
            case "set_framebuffer":
                // A capture needs the framebuffer object: without it the last frame lives only in a back
                // buffer whose contents are undefined after the swap, and the image comes out flat. The
                // harness leaves the FBO off by default (vendor GL drivers), so a test that wants to SEE
                // the frame turns it on for itself, renders a few, and turns it back off - rather than
                // every other test paying for a render path it never looks at.
                return runOnClientThread(() -> {
                    Minecraft mc = Minecraft.getMinecraft();
                    boolean enabled = request.get("enabled").getAsBoolean();
                    boolean previous = mc.gameSettings.fboEnable;
                    mc.gameSettings.fboEnable = enabled;
                    // The framebuffer object is allocated at init only if it was enabled THEN; flipping
                    // the setting now does not retroactively create the GL texture the render loop draws
                    // into, so a capture would read an empty one. Allocate it here so the next frames
                    // actually render into it. Guarded on driver support.
                    if (enabled && OpenGlHelper.framebufferSupported && mc.getFramebuffer() != null) {
                        mc.getFramebuffer().createBindFramebuffer(mc.displayWidth, mc.displayHeight);
                    }
                    JsonObject response = ok();
                    response.addProperty("previous", previous);
                    response.addProperty("enabled", enabled);
                    response.addProperty("supported", OpenGlHelper.framebufferSupported);
                    return response;
                });
            case "set_render_distance":
                // The sky pass is GATED on the render distance: EntityRenderer.renderWorldPass only
                // calls RenderGlobal.renderSky (and therefore a dimension's custom IRenderHandler) when
                // gameSettings.renderDistanceChunks >= 4. The harness pins it at 2 for speed, so a sky
                // renderer never runs here by default and a screenshot of it would be honestly empty for
                // the wrong reason. A test that means to LOOK at the sky raises it for itself and puts it
                // back, exactly as set_framebuffer does - the render path every other test runs is
                // unchanged. The distance also sets the sky projection's far plane (farPlaneDistance * 2),
                // so it must clear whatever radius the sky geometry is drawn at.
                {
                    String offTheSlider = offTheSlider(net.minecraft.client.settings.GameSettings.Options.RENDER_DISTANCE,
                            request.get("chunks").getAsInt());
                    if (offTheSlider != null) {
                        return refusedArguments(BridgeCommand.SET_RENDER_DISTANCE, offTheSlider);
                    }
                }
                return runOnClientThread(() -> {
                    Minecraft mc = Minecraft.getMinecraft();
                    int chunks = request.get("chunks").getAsInt();
                    int previous = mc.gameSettings.renderDistanceChunks;
                    mc.gameSettings.renderDistanceChunks = chunks;
                    // What vanilla's own GameSettings.setOptionFloatValue does for RENDER_DISTANCE.
                    if (mc.renderGlobal != null) {
                        mc.renderGlobal.setDisplayListEntitiesDirty();
                    }
                    JsonObject response = ok();
                    response.addProperty("previous", previous);
                    response.addProperty("chunks", chunks);
                    // The gate the sky pass itself tests, reported so a caller never has to re-derive it.
                    // Read the field BACK rather than echoing the argument: this is the field the sky
                    // gate tests, and a caller that only sees its own request reflected has learned
                    // nothing about whether the write stuck.
                    response.addProperty("renderDistance", mc.gameSettings.renderDistanceChunks);
                    response.addProperty("skyPassEnabled", mc.gameSettings.renderDistanceChunks >= 4);
                    return response;
                });
            case "set_frame_rate":
                // The harness seeds options.txt with maxFps:30 (RealClientHarness), which is right for
                // every test that only needs the client to RUN. It is wrong for a test that measures the
                // rendered frame as a CLOCK: a stutter a player sees at 120 fps is averaged away by a
                // 30 fps sampler, so such a test would read a clean number off an instrument that cannot
                // resolve the thing it is looking for. This raises the cap for the test that needs it and
                // puts it back, exactly as set_render_distance does for the sky.
                //
                // Vanilla applies the cap in Minecraft.runGameLoop via Display.sync(getLimitFramerate()),
                // and getLimitFramerate() returns gameSettings.limitFramerate whenever a world is loaded
                // - so this takes effect on the next frame with no other call needed. Vsync is reported
                // because it overrides the cap at the driver: a caller that raised the limit and still
                // sees 60 has learned why here rather than by guessing.
                {
                    String offTheSlider = offTheSlider(net.minecraft.client.settings.GameSettings.Options.FRAMERATE_LIMIT,
                            request.get("fps").getAsInt());
                    if (offTheSlider != null) {
                        return refusedArguments(BridgeCommand.SET_FRAME_RATE, offTheSlider);
                    }
                }
                return runOnClientThread(() -> {
                    Minecraft mc = Minecraft.getMinecraft();
                    int fps = request.get("fps").getAsInt();
                    int previous = mc.gameSettings.limitFramerate;
                    mc.gameSettings.limitFramerate = fps;
                    JsonObject response = ok();
                    response.addProperty("previous", previous);
                    // Read BACK rather than echo: the caller learns whether the write stuck, and
                    // getLimitFramerate() is the value vanilla actually syncs to, which is not the
                    // setting itself when no world is loaded.
                    response.addProperty("limitFramerate", mc.gameSettings.limitFramerate);
                    response.addProperty("effectiveLimit", mc.getLimitFramerate());
                    response.addProperty("capped", mc.isFramerateLimitBelowMax());
                    response.addProperty("vsync", mc.gameSettings.enableVsync);
                    return response;
                });
            case "set_hud_hidden":
                // F1. A test that MEASURES the rendered world has to get the HUD out of the frame first:
                // the chat overlay carries this harness's own per-command completion markers, which scroll
                // through the middle of the screen and CHANGE between two captures, and the crosshair
                // inverts to white over a dark background - both are differences the test did not cause.
                // Toasts are drawn OUTSIDE vanilla's hideGUI gate (Minecraft.runGameLoop calls
                // drawToast after updateCameraAndRender), so hiding also drains the toast queue; call this
                // immediately before each capture, since a new toast can arrive at any tick.
                return runOnClientThread(() -> {
                    Minecraft mc = Minecraft.getMinecraft();
                    boolean hidden = request.get("hidden").getAsBoolean();
                    boolean previous = mc.gameSettings.hideGUI;
                    mc.gameSettings.hideGUI = hidden;
                    if (hidden && mc.getToastGui() != null) {
                        mc.getToastGui().clear();
                    }
                    JsonObject response = ok();
                    response.addProperty("previous", previous);
                    response.addProperty("hidden", hidden);
                    return response;
                });
            case "screenshot":
                // The only way a headless test can see what the client actually DREW. Vanilla's F2
                // cannot be driven: it is dispatched off the raw LWJGL key-event queue, which
                // set_key (a KeyBinding state write) never reaches. So call the same helper directly,
                // on the client thread, where the GL context is current — at the END of the next
                // rendered frame (see pendingFrameCapture), so what is captured was drawn after
                // this request, and a caller never has to guess how many ticks make a frame.
                return captureAtTheEndOfTheNextFrame(() -> {
                    Minecraft mc = Minecraft.getMinecraft();
                    String name = requireString(request, "name");
                    String fileName = name.endsWith(".png") ? name : name + ".png";
                    // Without the FBO, ScreenShotHelper falls back to glReadPixels of the current READ
                    // buffer, which at the end of a frame's render — before the swap — is the BACK
                    // buffer holding that frame. The caller should have enabled the framebuffer if it
                    // means to trust the pixels.
                    boolean fbo = OpenGlHelper.isFramebufferEnabled();
                    ScreenShotHelper.saveScreenshot(mc.mcDataDir, fileName,
                            mc.displayWidth, mc.displayHeight, mc.getFramebuffer());
                    File written = new File(new File(mc.mcDataDir, "screenshots"), fileName);
                    JsonObject response = ok();
                    response.addProperty("path", written.getAbsolutePath());
                    response.addProperty("exists", written.isFile());
                    response.addProperty("bytes", written.isFile() ? written.length() : 0L);
                    response.addProperty("width", mc.displayWidth);
                    response.addProperty("height", mc.displayHeight);
                    response.addProperty("framebuffer", fbo);
                    return response;
                });
            case "shutdown":
                return runOnClientThread(() -> {
                    Minecraft.getMinecraft().shutdown();
                    return ok();
                });
            case "tile_modules_throws":
                // Invoke a tile's libVulpes getModules(int, EntityPlayer) on the CLIENT
                // and report whether it threw. Lets a client e2e pin a GUI-build crash
                // (getModules runs client-side inside the modular-GUI open path) without
                // needing the full multiblock assembled — the exact production method is
                // driven on real client world/tile state.
                return runOnClientThread(() -> {
                    Minecraft mc = Minecraft.getMinecraft();
                    if (mc.world == null) {
                        return error("no client world");
                    }
                    BlockPos pos = new BlockPos(requireInt(request, "x"),
                            requireInt(request, "y"), requireInt(request, "z"));
                    net.minecraft.tileentity.TileEntity tile = mc.world.getTileEntity(pos);
                    if (tile == null) {
                        return error("no tile at pos");
                    }
                    JsonObject response = ok();
                    response.addProperty("tile", tile.getClass().getName());
                    java.lang.reflect.Method method;
                    try {
                        method = tile.getClass().getMethod("getModules",
                                int.class, net.minecraft.entity.player.EntityPlayer.class);
                    } catch (NoSuchMethodException noSuchMethod) {
                        return error("tile has no getModules(int, EntityPlayer): "
                                + tile.getClass().getName());
                    }
                    try {
                        method.setAccessible(true);
                        method.invoke(tile, 0, mc.player);
                        response.addProperty("threw", false);
                    } catch (java.lang.reflect.InvocationTargetException invocationTarget) {
                        response.addProperty("threw", true);
                        response.addProperty("error", String.valueOf(invocationTarget.getTargetException()));
                    } catch (Throwable other) {
                        response.addProperty("threw", true);
                        response.addProperty("error", String.valueOf(other));
                    }
                    return response;
                });
            case "invoke_static_chain":
                // Evaluate a no-arg reflective chain on the CLIENT: the first method is
                // static on {@code class}, each subsequent method is called on the prior
                // result. Reports the final value's toString and, when it is an
                // array/Collection/Map, its size. Framework-agnostic client-state probe.
                return runOnClientThread(() -> {
                    String className = request.get("class").getAsString();
                    String[] methods = request.get("methods").getAsString().split(",");
                    JsonObject response = ok();
                    try {
                        Class<?> cls = Class.forName(className);
                        Object target = null;
                        for (int i = 0; i < methods.length; i++) {
                            String name = methods[i].trim();
                            java.lang.reflect.Method method = (i == 0)
                                    ? cls.getMethod(name)
                                    : target.getClass().getMethod(name);
                            method.setAccessible(true);
                            target = method.invoke(target);
                        }
                        if (target != null && target.getClass().isArray()) {
                            response.addProperty("size", java.lang.reflect.Array.getLength(target));
                        } else if (target instanceof java.util.Collection) {
                            response.addProperty("size", ((java.util.Collection<?>) target).size());
                        } else if (target instanceof java.util.Map) {
                            response.addProperty("size", ((java.util.Map<?, ?>) target).size());
                        }
                        response.addProperty("result", String.valueOf(target));
                    } catch (Throwable t) {
                        // A method that THREW reaches here wrapped by reflection, and the wrapper's
                        // text says only that it was wrapped. The test asked what the chain answered,
                        // and a refusal's answer is the exception the method itself threw.
                        Throwable thrown = t instanceof java.lang.reflect.InvocationTargetException
                                && t.getCause() != null ? t.getCause() : t;
                        return error("invoke_static_chain failed: " + thrown);
                    }
                    return response;
                });
            default:
                return error("no handler for the command " + command + ": BridgeCommand names it and the"
                        + " bridge's dispatch does not");
        }
    }

    /**
     * The e2e mode's answer to {@code command}, or {@code null} when it is admitted.
     *
     * <p>A refusal is a reply of its own shape — {@code refused:true} with the command, its kind and why —
     * so a caller reads it as data. A static call is admitted only on a (class, method) the instrument
     * table names ({@link ClientInstruments}), compared as the exact strings the call will resolve, before
     * any class is loaded — so no spelling reaches a member the table does not name, and a refused class is
     * never initialised by being judged.</p>
     */
    private JsonObject refusedInE2E(BridgeCommand command, JsonObject request) {
        if (!command.kind().admittedInE2E()) {
            return refusal(command, command.reason());
        }
        if (command.kind() == BridgeCommand.Kind.STATIC_TARGET) {
            String className = request.has("className") ? request.get("className").getAsString() : "";
            String methodName = request.has("methodName") ? request.get("methodName").getAsString() : "";
            if (ClientInstruments.kindOf(className, methodName) == null) {
                return refusal(command, className + "#" + methodName + " is no e2e instrument of this client "
                        + ClientInstruments.describe() + " — a static call that is not a named instrument calls a"
                        + " decision the player never made");
            }
        }
        return null;
    }

    /**
     * What a MECHANICS client refuses at the call, in the same reply shape as an e2e refusal: a static call
     * on anything but a row of {@link ClientInstruments#mechanicsRows} (compared as exact strings before any
     * class loads), a static CHAIN (it continues on the instances each link returns, which no table bounds),
     * and a static FIELD read. Everything else a mechanics test may send.
     */
    private JsonObject refusedInMechanics(BridgeCommand command, JsonObject request) {
        switch (command.kind()) {
            case STATIC_CHAIN:
                return mechanicsRefusal(command, "a static chain continues on whatever each link returns, which no"
                        + " instrument table bounds; read through a named instrument of the test source set");
            case STATIC_READ:
                return mechanicsRefusal(command, "a static field of the game or the mod is read through a named"
                        + " instrument of the test source set, not by name from the test");
            case STATIC_TARGET: {
                String className = request.has("className") ? request.get("className").getAsString() : "";
                String methodName = request.has("methodName") ? request.get("methodName").getAsString() : "";
                if (ClientInstruments.mechanicsKindOf(className, methodName) == null) {
                    return mechanicsRefusal(command, className + "#" + methodName + " is no mechanics instrument"
                            + " of this client " + ClientInstruments.describeMechanics() + " — a static call that"
                            + " is not a named instrument calls a decision of the mod from the test's side");
                }
                return null;
            }
            default:
                return null;
        }
    }

    private JsonObject mechanicsRefusal(BridgeCommand command, String why) {
        JsonObject response = error("REFUSED in mechanics mode: " + command.wireName() + " is "
                + command.kind() + " — " + why);
        response.addProperty("refused", true);
        response.addProperty("refusedCommand", command.wireName());
        response.addProperty("refusedKind", command.kind().name());
        return response;
    }

    /**
     * The key a MECHANICS client tallies a command under: its kind and wire name, and for a static call or a
     * static read the member it names ({@code class#method}, a chain by its first link and its whole path).
     */
    private static String tallyKey(BridgeCommand command, JsonObject request) {
        String key = command.kind() + " " + command.wireName();
        String className = request.has("className") ? request.get("className").getAsString()
                : request.has("class") ? request.get("class").getAsString() : null;
        if (className == null) {
            return key;
        }
        String member = request.has("methodName") ? request.get("methodName").getAsString()
                : request.has("fieldName") ? request.get("fieldName").getAsString()
                : request.has("methods") ? request.get("methods").getAsString() : "?";
        return key + " " + className + "#" + member;
    }

    private JsonObject refusal(BridgeCommand command, String why) {
        JsonObject response = error("REFUSED in e2e mode: " + command.wireName() + " is "
                + command.kind() + " — " + why);
        response.addProperty("refused", true);
        response.addProperty("refusedCommand", command.wireName());
        response.addProperty("refusedKind", command.kind().name());
        return response;
    }

    /** What a command's arguments are refused as, in every mode: no player's hand produces them. */
    static final String REFUSED_ARGUMENTS = "ARGUMENTS";

    /**
     * A command refused for its ARGUMENTS, in every mode — the input no keyboard, mouse or head can
     * produce. Same shape as an e2e refusal, with {@code refusedKind} {@value #REFUSED_ARGUMENTS}.
     */
    private JsonObject refusedArguments(BridgeCommand command, String why) {
        JsonObject response = error("REFUSED: " + command.wireName() + " — " + why);
        response.addProperty("refused", true);
        response.addProperty("refusedCommand", command.wireName());
        response.addProperty("refusedKind", REFUSED_ARGUMENTS);
        return response;
    }

    /**
     * The {@code input} command: the ONE way a player's input enters this client — {@link VirtualInput}.
     *
     * <p>{@code events} is an array, delivered in order. A mouse event names a {@code button} (0 left, 1
     * right, 2 middle) with {@code down}, or {@code button:-1} for a cursor move; it may carry a point
     * {@code x}/{@code y} in the OPEN SCREEN's own scaled coordinates, converted here to the display pixel
     * whose cell it is (the round trip is checked, as {@code handleMouseInput} computes it back); a mouse
     * event with no point is at the cursor where it already is. A key event names an LWJGL {@code key}
     * (0 for a character alone), {@code down}, and an optional {@code character}.</p>
     *
     * <p>Answers once a client tick has READ every event — the screen or the key bindings have had them —
     * and reports the cursor that leaves, in screen coordinates when a screen is open.</p>
     */
    private JsonObject deliverInput(JsonObject request) {
        if (!request.has("events") || !request.get("events").isJsonArray()) {
            return error("input: an array `events` is required");
        }
        final JsonArray events = request.getAsJsonArray("events");
        String outOfHand = inputNoHandProduces(events);
        if (outOfHand != null) {
            return refusedArguments(BridgeCommand.INPUT, outOfHand);
        }
        List<VirtualInput.Event> parsed = runOnClientThread(() -> {
            List<VirtualInput.Event> out = new ArrayList<>();
            int[] cursor = virtualInput.cursor();
            for (JsonElement element : events) {
                JsonObject event = element.getAsJsonObject();
                String device = requireString(event, "device");
                if ("mouse".equals(device)) {
                    int button = requireInt(event, "button");
                    if (button < -1 || button > 15) {
                        throw new IllegalArgumentException("input: mouse button " + button + " is not -1..15");
                    }
                    if (event.has("x") || event.has("y")) {
                        GuiScreen screen = Minecraft.getMinecraft().currentScreen;
                        if (screen == null) {
                            throw new IllegalStateException("input: a mouse point is in screen coordinates and"
                                    + " no screen is open");
                        }
                        cursor = displayPixel(screen, requireInt(event, "x"), requireInt(event, "y"));
                    }
                    boolean down = button >= 0 && event.has("down") && event.get("down").getAsBoolean();
                    if (event.has("wheel")) {
                        if (button != -1 || down) throw new IllegalArgumentException("a wheel event has no button edge");
                        out.add(VirtualInput.Event.wheel(cursor[0], cursor[1], requireInt(event, "wheel")));
                    } else {
                        out.add(VirtualInput.Event.mouse(button, down, cursor[0], cursor[1]));
                    }
                } else if ("key".equals(device)) {
                    out.add(VirtualInput.Event.key(requireInt(event, "key"),
                            event.has("down") && event.get("down").getAsBoolean(),
                            event.has("character") ? event.get("character").getAsInt() : 0));
                } else {
                    throw new IllegalArgumentException("input: unknown device '" + device + "'");
                }
            }
            return out;
        });
        if (parsed.isEmpty()) {
            return error("input: no events");
        }
        long last = virtualInput.enqueue(parsed);
        virtualInput.awaitDelivered(last, CLIENT_SIDE_BUDGET_MILLIS / 2L);
        return runOnClientThread(() -> {
            JsonObject response = ok();
            response.addProperty("delivered", parsed.size());
            int[] cursor = virtualInput.cursor();
            response.addProperty("cursorDisplayX", cursor[0]);
            response.addProperty("cursorDisplayY", cursor[1]);
            Minecraft mc = Minecraft.getMinecraft();
            GuiScreen screen = mc.currentScreen;
            response.addProperty("screen", screen == null ? "" : screen.getClass().getName());
            if (screen != null && mc.displayWidth > 0 && mc.displayHeight > 0) {
                response.addProperty("cursorX", cursor[0] * screen.width / mc.displayWidth);
                response.addProperty("cursorY", screen.height - cursor[1] * screen.height / mc.displayHeight - 1);
            }
            return response;
        });
    }

    /**
     * Why {@code events} is input no player's hands produce for one client tick, or {@code null}.
     *
     * <p><b>The cap is {@value VirtualInput#LWJGL_BUFFER_EVENTS} events PER DEVICE per call.</b> Derived from
     * the devices, not chosen: LWJGL's {@code Mouse} and {@code Keyboard} each read their device into a
     * buffer of that many events, the game drains each buffer once per client tick
     * ({@code runTickMouse} / {@code runTickKeyboard} loop {@code next()} to its end), and a real device
     * that produced more between two polls has the rest dropped by LWJGL itself. So one call — which
     * answers once a tick has read it — can never carry more of one device than one tick of a real game
     * could see. A key code is LWJGL's {@code 0..}{@value VirtualInput#KEY_COUNT}{@code -1} (its
     * {@code Keyboard.KEYBOARD_SIZE}), a mouse button {@code -1..}{@value VirtualInput#BUTTON_COUNT}
     * {@code -1} ({@code -1} a move), a typed character one UTF-16 unit.</p>
     */
    private static String inputNoHandProduces(JsonArray events) {
        int mouse = 0;
        int keys = 0;
        for (JsonElement element : events) {
            if (!element.isJsonObject()) {
                return "an input event is an object, not " + element;
            }
            JsonObject event = element.getAsJsonObject();
            String device = event.has("device") ? event.get("device").getAsString() : "";
            if ("mouse".equals(device)) {
                mouse++;
                int button = event.has("button") ? event.get("button").getAsInt() : Integer.MIN_VALUE;
                if (button < -1 || button >= VirtualInput.BUTTON_COUNT) {
                    return "mouse button " + button + " is outside -1.." + (VirtualInput.BUTTON_COUNT - 1);
                }
            } else if ("key".equals(device)) {
                keys++;
                int key = event.has("key") ? event.get("key").getAsInt() : Integer.MIN_VALUE;
                if (key < 0 || key >= VirtualInput.KEY_COUNT) {
                    return "key code " + key + " is outside LWJGL's 0.." + (VirtualInput.KEY_COUNT - 1);
                }
                int character = event.has("character") ? event.get("character").getAsInt() : 0;
                if (character < 0 || character > Character.MAX_VALUE) {
                    return "typed character " + character + " is not one UTF-16 unit";
                }
            } else {
                return "unknown device '" + device + "'";
            }
        }
        if (mouse > VirtualInput.LWJGL_BUFFER_EVENTS || keys > VirtualInput.LWJGL_BUFFER_EVENTS) {
            return mouse + " mouse and " + keys + " key events in one call: a client tick reads at most "
                    + VirtualInput.LWJGL_BUFFER_EVENTS + " of each device, LWJGL's own buffer";
        }
        java.util.Map<String, Integer> presses = new java.util.HashMap<>();
        for (JsonElement element : events) {
            JsonObject event = element.getAsJsonObject();
            if (!event.has("down") || !event.get("down").getAsBoolean()) {
                continue;
            }
            String device = event.get("device").getAsString();
            String binding = "mouse".equals(device) ? "mouse button " + event.get("button").getAsInt()
                    : event.get("key").getAsInt() != 0 ? "key " + event.get("key").getAsInt()
                    : "typed character " + (event.has("character") ? event.get("character").getAsInt() : 0);
            if ("mouse button -1".equals(binding)) {
                continue;
            }
            int count = presses.merge(binding, 1, Integer::sum);
            if (count > HUMAN_PRESSES_PER_TICK) {
                return count + " presses of " + binding + " in one call: one call is read by one client tick, and a"
                        + " hand presses one binding at most " + HUMAN_PRESSES_PER_TICK + " times in a tick";
            }
        }
        return null;
    }

    /**
     * How many times one key, button or typed character can go DOWN in one client tick of a real game: 2.
     *
     * <p>Derived: a client tick is 50 ms; the fastest sustained human tapping on one key or button is
     * around 10 to 16 presses a second (60 to 100 ms each), so one whole press fits in a tick at most once,
     * and a press that straddles the tick's start adds a second down edge. One {@code input} call is read by
     * one client tick ({@link VirtualInput}: a call answers only once a tick that began after its events were
     * handed over has ended, so the next call's events reach a later tick), so the bound is per call.</p>
     */
    private static final int HUMAN_PRESSES_PER_TICK = 2;

    /**
     * Why {@code value} is not a value the vanilla options slider {@code option} can be set to, or
     * {@code null}: below its minimum, above its maximum (the render distance's maximum is the one this
     * client's own {@code GameSettings} chose for its memory), or between two of its steps.
     */
    private static String offTheSlider(net.minecraft.client.settings.GameSettings.Options option, int value) {
        float min = option.getValueMin();
        float max = option.getValueMax();
        if (value < min || value > max || option.snapToStepClamp(value) != value) {
            return value + " is no position of the " + option.getTranslation() + " slider (" + (int) min + ".."
                    + (int) max + " in its steps): a player sets the option in the menu";
        }
        return null;
    }

    /**
     * The display pixel whose scaled cell is the screen point {@code (x, y)}: the centre of the cell,
     * inverted from {@code GuiScreen.handleMouseInput}'s own arithmetic, with the round trip checked — a
     * point that would not come back as itself is refused rather than clicked somewhere near it.
     */
    private int[] displayPixel(GuiScreen screen, int x, int y) {
        Minecraft mc = Minecraft.getMinecraft();
        int dw = mc.displayWidth, dh = mc.displayHeight, w = screen.width, h = screen.height;
        if (w <= 0 || h <= 0 || dw <= 0 || dh <= 0) {
            throw new IllegalStateException("Cannot place the cursor: screen " + w + "x" + h + ", display "
                    + dw + "x" + dh);
        }
        int px = (int) (((2L * x + 1) * dw) / (2L * w));
        int py = (int) (((2L * (h - 1 - y) + 1) * dh) / (2L * h));
        if (px * w / dw != x || h - py * h / dh - 1 != y) {
            throw new IllegalStateException("Cursor point " + x + "," + y + " does not survive the display"
                    + " round trip (pixel " + px + "," + py + ", screen " + w + "x" + h + ", display " + dw
                    + "x" + dh + ")");
        }
        return new int[] {px, py};
    }

    private JsonObject waitTicks(JsonObject request) {
        int ticks = boundedInt(request, "ticks", 0, 1000000);
        long start = clientTicks.get();
        // Same relation as waitForWorld, and for the same reason: at a flat two minutes this
        // deadline equalled the bot's read timeout, so "Timed out waiting for N client ticks" —
        // which names the tick count and is far better than "the client bridge did not answer" —
        // could never be delivered. A client that stops ticking is now reported as one.
        long deadline = System.nanoTime()
                + TimeUnit.MILLISECONDS.toNanos(CLIENT_SIDE_BUDGET_MILLIS);

        while (clientTicks.get() - start < ticks) {
            if (System.nanoTime() > deadline) {
                return error("Timed out waiting for " + ticks + " client ticks");
            }
            try {
                Thread.sleep(25L);
            } catch (InterruptedException interruptedException) {
                Thread.currentThread().interrupt();
                return error("Interrupted while waiting for ticks");
            }
        }
        return ok();
    }

    /**
     * Its expiry separates the two ways a client can fail to get there, because they are different
     * findings: a client that stopped ticking, and a client that ticked without a world (in the
     * menu, on the terrain screen, after a dropped connection).
     */
    private JsonObject waitWorldTicks(JsonObject request) {
        int ticks = boundedInt(request, "ticks", 0, 1000000);
        long start = clientWorldTicks.get();
        long allStart = clientTicks.get();
        long deadline = System.nanoTime()
                + TimeUnit.MILLISECONDS.toNanos(CLIENT_SIDE_BUDGET_MILLIS);

        while (clientWorldTicks.get() - start < ticks) {
            if (System.nanoTime() > deadline) {
                return error("Timed out waiting for " + ticks + " client ticks with a live world: "
                        + (clientWorldTicks.get() - start) + " had a world, of "
                        + (clientTicks.get() - allStart) + " client ticks in all"
                        + (clientTicks.get() == allStart ? " - the client stopped ticking"
                        : " - the client is ticking without a world"));
            }
            try {
                Thread.sleep(25L);
            } catch (InterruptedException interruptedException) {
                Thread.currentThread().interrupt();
                return error("Interrupted while waiting for world ticks");
            }
        }
        return ok();
    }

    /**
     * The client side's own budget, DERIVED from the bot's read timeout and deliberately shorter.
     *
     * <p>The relation is the point, not the fraction: an inner deadline equal to the outer one can
     * never be reported, because the client stops waiting exactly when the caller has already given
     * up on it. Three quarters leaves the bridge a quarter of the window to write a reply that says
     * what IT was waiting for — "Timed out waiting for the client world to load" is a far better
     * red than "the client bridge did not answer", and before 2026-09-22 it was unreachable.</p>
     */
    private static final long CLIENT_SIDE_BUDGET_MILLIS =
            com.github.stannismod.forge.testing.client.ClientBot.READ_TIMEOUT_MILLIS * 3L / 4L;

    /**
     * Publish whether the client world is live RIGHT NOW. Runs on the client thread only.
     *
     * <p>Every tick, because the property goes both ways: a disconnect or a relog takes the world
     * down, and a waiter that had been told "ready" once would read the gap as readiness.</p>
     */
    private boolean publishWorldLiveness() {
        Minecraft mc = Minecraft.getMinecraft();
        boolean live = mc.world != null && mc.player != null && mc.player.connection != null;
        synchronized (clientWorldLock) {
            if (live != clientWorldLive) {
                clientWorldLive = live;
                clientWorldLock.notifyAll();
            }
        }
        return live;
    }

    /**
     * Wait for the record that the client world is live — a link, not a poll.
     *
     * <p>The state is read FIRST and the wait entered only if it is not already true: a world that
     * came up before the command arrived publishes no further change, and a wait that skipped the
     * read would spend its whole budget on a client that was ready before it was asked.</p>
     *
     * <p>The budget bounds a DEAD client, not a slow one. Its expiry says which of the two the
     * client is, by reporting whether the client thread has ticked at all: no ticks means it never
     * left {@code Minecraft.init}, ticks without a world means it is running and not connecting.</p>
     */
    private void waitForWorld() {
        long deadline = System.nanoTime()
                + TimeUnit.MILLISECONDS.toNanos(CLIENT_SIDE_BUDGET_MILLIS);
        synchronized (clientWorldLock) {
            while (!clientWorldLive) {
                long remainingNanos = deadline - System.nanoTime();
                if (remainingNanos <= 0L) {
                    throw new IllegalStateException("Timed out waiting for the client world to load"
                            + " after " + CLIENT_SIDE_BUDGET_MILLIS + " ms; client ticks so far: "
                            + clientTicks.get()
                            + " (0 means the client thread never left Minecraft.init)");
                }
                try {
                    clientWorldLock.wait(Math.max(1L, TimeUnit.NANOSECONDS.toMillis(remainingNanos)));
                } catch (InterruptedException interruptedException) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Interrupted while waiting for the client world to load", interruptedException);
                }
            }
        }
    }

    private <T> T runOnClientThread(Callable<T> callable) {
        Minecraft mc = Minecraft.getMinecraft();
        FutureTask<T> task = new FutureTask<>(callable);
        mc.addScheduledTask(task);
        try {
            // HALF the client-side budget, so a task that never runs still leaves the caller of
            // this method time to fail with its own words — and leaves the bridge time to answer.
            // It used to be a flat two minutes, i.e. the bot's whole read timeout, which made a
            // busy client thread indistinguishable from a dead channel.
            return task.get(CLIENT_SIDE_BUDGET_MILLIS / 2L, TimeUnit.MILLISECONDS);
        } catch (Exception exception) {
            throw new RuntimeException(exception);
        }
    }

    /**
     * Run {@code capture} at the END of the next frame the client renders, and answer its result.
     * The frame-side half is {@link FrameCapturer}.
     */
    private JsonObject captureAtTheEndOfTheNextFrame(Callable<JsonObject> capture) {
        FutureTask<JsonObject> task = new FutureTask<>(capture);
        if (!pendingFrameCapture.compareAndSet(null, task)) {
            throw new IllegalStateException("a screenshot is already waiting for a frame");
        }
        try {
            return task.get(CLIENT_SIDE_BUDGET_MILLIS / 2L, TimeUnit.MILLISECONDS);
        } catch (Exception exception) {
            throw new RuntimeException("no frame was rendered to capture (client ticks so far: "
                    + clientTicks.get() + ")", exception);
        } finally {
            pendingFrameCapture.compareAndSet(task, null);
        }
    }

    private EntityPlayerSP requirePlayer(Minecraft mc) {
        if (mc.player == null) {
            throw new IllegalStateException("Client player is not available");
        }
        return mc.player;
    }

    /**
     * {id, count, nbt, tag} of a client-side ItemStack; empty stacks → id="" count=0.
     *
     * <p>{@code nbt} is the tag's {@code toString()} — a RENDERING, kept for a failure message to
     * print. {@code tag} is the same tag as DATA, and it is what a reader asking for one value
     * should use: a caller that wants the suit's air out of {@code nbt} has to write
     * {@code \bair:(\d+)} over Minecraft's own display format, which nothing anywhere promises to
     * keep stable, and which cannot tell a tag named {@code air} from one whose name merely ends in
     * it. Added 2026-09-18, with the one such caller converted in the same change.</p>
     */
    private JsonObject stackJson(ItemStack stack) {
        JsonObject json = new JsonObject();
        if (stack == null || stack.isEmpty()) {
            json.addProperty("id", "");
            json.addProperty("count", 0);
            json.addProperty("nbt", "");
            json.add("tag", new JsonObject());
            return json;
        }
        json.addProperty("id", String.valueOf(stack.getItem().getRegistryName()));
        json.addProperty("count", stack.getCount());
        net.minecraft.nbt.NBTTagCompound tag = stack.getTagCompound();
        json.addProperty("nbt", tag == null ? "" : tag.toString());
        json.add("tag", tag == null ? new JsonObject() : nbtJson(tag));
        return json;
    }

    /**
     * An NBT compound as JSON: every tag by its own NAME, numbers as numbers, nested compounds
     * nested, lists as arrays.
     *
     * <p>A tag whose type this does not model (a byte/int/long array) arrives as its
     * {@code toString()} rather than being dropped — an absent key and a key this cannot render are
     * different things, and a reader must be able to tell them apart.</p>
     */
    private JsonObject nbtJson(net.minecraft.nbt.NBTTagCompound tag) {
        JsonObject out = new JsonObject();
        for (String key : tag.getKeySet()) {
            out.add(key, nbtValue(tag.getTag(key)));
        }
        return out;
    }

    private JsonElement nbtValue(net.minecraft.nbt.NBTBase value) {
        if (value instanceof net.minecraft.nbt.NBTTagCompound) {
            return nbtJson((net.minecraft.nbt.NBTTagCompound) value);
        }
        if (value instanceof net.minecraft.nbt.NBTTagList) {
            net.minecraft.nbt.NBTTagList list = (net.minecraft.nbt.NBTTagList) value;
            JsonArray array = new JsonArray();
            for (int i = 0; i < list.tagCount(); i++) {
                array.add(nbtValue(list.get(i)));
            }
            return array;
        }
        if (value instanceof net.minecraft.nbt.NBTTagString) {
            return new com.google.gson.JsonPrimitive(((net.minecraft.nbt.NBTTagString) value).getString());
        }
        if (value instanceof net.minecraft.nbt.NBTPrimitive) {
            return new com.google.gson.JsonPrimitive(((net.minecraft.nbt.NBTPrimitive) value).getDouble());
        }
        return new com.google.gson.JsonPrimitive(String.valueOf(value));
    }

    private JsonObject ok() {
        JsonObject response = new JsonObject();
        response.addProperty("ok", true);
        return response;
    }

    private JsonObject error(String message) {
        JsonObject response = new JsonObject();
        response.addProperty("ok", false);
        response.addProperty("error", message == null ? "unknown" : message);
        return response;
    }

    private int requireInt(JsonObject object, String key) {
        if (!object.has(key)) {
            throw new IllegalArgumentException("Missing required key: " + key);
        }
        return object.get(key).getAsInt();
    }

    private int boundedInt(JsonObject object, String key, int min, int max) {
        int value = requireInt(object, key);
        return Math.max(min, Math.min(max, value));
    }

    private String requireString(JsonObject object, String key) {
        if (!object.has(key)) {
            throw new IllegalArgumentException("Missing required key: " + key);
        }
        return object.get(key).getAsString();
    }

    @SuppressWarnings("unchecked")
    private List<GuiButton> buttonList(GuiScreen screen) {
        try {
            java.lang.reflect.Field field = GuiScreen.class.getDeclaredField("buttonList");
            field.setAccessible(true);
            return (List<GuiButton>) field.get(screen);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Failed to access GUI button list", exception);
        }
    }

    /**
     * Every {@link GuiButton} reachable from {@code screen}: the standard
     * {@code GuiScreen.buttonList}, plus — for libVulpes-style modular GUIs —
     * any per-module button lists. libVulpes {@code GuiModular} keeps its
     * sub-modules in a {@code modules} field, and container modules
     * ({@code ModuleContainerPan}, the planet-selector grid) keep their buttons
     * in their own {@code buttonList}/{@code staticButtonList} fields that never
     * reach {@code GuiScreen.buttonList}. Discovered purely reflectively, so the
     * framework keeps no compile dependency on libVulpes.
     */
    private List<GuiButton> collectAllButtons(GuiScreen screen) {
        List<GuiButton> all = new ArrayList<>(buttonList(screen));
        Object modules = readFieldOrNull(screen, "modules");
        if (modules instanceof List) {
            for (Object module : (List<?>) modules) {
                collectModuleButtons(module, all);
            }
        }
        return all;
    }

    /**
     * Every component of a gext layout tree, the root layout included, each exactly once — the
     * tree has unique parents. Typed against the gext API: no reflection, and a screen that is not
     * a gext screen never enters this walk at all.
     */
    private static void collectGextComponents(IGraphicsComponent comp, List<IGraphicsComponent> out) {
        if (comp == null) {
            return;
        }
        out.add(comp);
        if (comp instanceof IGraphicsLayout) {
            IGraphicsLayout<? extends IGraphicsComponent> layout = (IGraphicsLayout<? extends IGraphicsComponent>) comp;
            if (layout.getContent() != null && layout.getContent().getContent() != null) {
                for (IGraphicsComponent child : layout.getContent().getContent().values()) {
                    collectGextComponents(child, out);
                }
            }
        }
    }

    /** Whether the component and every ancestor up to the root is visible. */
    private static boolean effectivelyVisible(IGraphicsComponent component) {
        IGraphicsComponent c = component;
        while (c != null) {
            if (!c.visible()) {
                return false;
            }
            c = c.getParent();
        }
        return true;
    }

    /** Whether the component or any ancestor layout carries its own tooltip. */
    private static boolean hasLayoutTooltip(IGraphicsComponent component) {
        IGraphicsComponent p = component;
        while (p != null) {
            if (p instanceof IGraphicsLayout
                    && ((IGraphicsLayout<? extends IGraphicsComponent>) p).getOwnTooltip() != null) {
                return true;
            }
            p = p.getParent();
        }
        return false;
    }

    /**
     * The widget's full text, visible or scrolled away: {@code getAllTextLines} when the widget
     * declares it, and the visible lines when it does not — for a widget with no scroll those are
     * the same list by contract.
     */
    private static JsonArray allTextLinesOf(IGraphicsComponent comp, String[] visibleLines) {
        java.lang.reflect.Method method;
        try {
            method = comp.getClass().getMethod("getAllTextLines");
        } catch (NoSuchMethodException none) {
            JsonArray copy = new JsonArray();
            for (String line : visibleLines) {
                copy.add(line == null ? "" : line);
            }
            return copy;
        }
        Object result;
        try {
            result = method.invoke(comp);
        } catch (IllegalAccessException | java.lang.reflect.InvocationTargetException failure) {
            throw new IllegalStateException("getAllTextLines failed on widget " + comp.getID(), failure);
        }
        if (!(result instanceof String[])) {
            throw new IllegalStateException("getAllTextLines returned non-String[] on " + comp.getID());
        }
        JsonArray out = new JsonArray();
        for (String line : (String[]) result) {
            out.add(line == null ? "" : line);
        }
        return out;
    }

    /**
     * An int reader the report calls on every text widget. Only a missing method answers the
     * fallback — a widget that declares the reader and fails is a broken widget, and the report
     * says so instead of quietly inventing a number.
     */
    private static int invokeOptionalInt(IGraphicsComponent comp, String methodName, int fallback) {
        java.lang.reflect.Method method;
        try {
            method = comp.getClass().getMethod(methodName);
        } catch (NoSuchMethodException none) {
            return fallback;
        }
        Object result;
        try {
            result = method.invoke(comp);
        } catch (IllegalAccessException | java.lang.reflect.InvocationTargetException failure) {
            throw new IllegalStateException(methodName + " failed on widget " + comp.getID(), failure);
        }
        if (!(result instanceof Integer)) {
            throw new IllegalStateException(methodName + " returned non-int on " + comp.getID());
        }
        return (Integer) result;
    }

    /** {@link #invokeOptionalInt}'s boolean form, with the same missing-vs-failed rule. */
    private static boolean invokeOptionalBool(IGraphicsComponent comp, String methodName, boolean fallback) {
        java.lang.reflect.Method method;
        try {
            method = comp.getClass().getMethod(methodName);
        } catch (NoSuchMethodException none) {
            return fallback;
        }
        Object result;
        try {
            result = method.invoke(comp);
        } catch (IllegalAccessException | java.lang.reflect.InvocationTargetException failure) {
            throw new IllegalStateException(methodName + " failed on widget " + comp.getID(), failure);
        }
        if (!(result instanceof Boolean)) {
            throw new IllegalStateException(methodName + " returned non-boolean on " + comp.getID());
        }
        return (Boolean) result;
    }

    private void collectModuleButtons(Object module, List<GuiButton> out) {
        if (module == null) {
            return;
        }
        for (String fieldName : new String[] {"buttonList", "staticButtonList"}) {
            Object value = readFieldOrNull(module, fieldName);
            if (value instanceof List) {
                for (Object element : (List<?>) value) {
                    if (element instanceof GuiButton) {
                        out.add((GuiButton) element);
                    }
                }
            }
        }
    }

    private Object readFieldOrNull(Object target, String fieldName) {
        try {
            java.lang.reflect.Field field = findField(target.getClass(), fieldName);
            field.setAccessible(true);
            return field.get(target);
        } catch (ReflectiveOperationException ignored) {
            return null;
        }
    }

    /**
     * Dispatches a button through the screen's {@code actionPerformed} — the
     * same entry point MC invokes on a real click. libVulpes {@code GuiModular}
     * forwards it to every module, so module-local buttons are handled too.
     */
    private void invokeActionPerformed(GuiScreen screen, GuiButton button) {
        try {
            java.lang.reflect.Method method = findMethod(screen.getClass(), "actionPerformed", GuiButton.class);
            method.setAccessible(true);
            method.invoke(screen, button);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Failed to dispatch GUI button action", exception);
        }
    }

    private void invokeHandleMouseClick(GuiContainer screen, Slot slot, int slotId, int mouseButton, ClickType type) {
        try {
            java.lang.reflect.Method method = findMethod(screen.getClass(), "handleMouseClick",
                    Slot.class, int.class, int.class, ClickType.class);
            method.setAccessible(true);
            method.invoke(screen, slot, slotId, mouseButton, type);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Failed to click container slot", exception);
        }
    }

    /**
     * The screen's own press at a point, with the REAL cursor put there first.
     *
     * <p>A real click reaches {@code mouseClicked} from {@code handleMouseInput}, which computes the point
     * from {@code Mouse.getEventX/Y} — so the cursor and the point are one value. A screen that asks the
     * cursor instead of its argument then sees the same point: libVulpes' {@code ModuleContainerPan}
     * decides which of its buttons is hit from {@code Mouse.getX()/getY()} alone. Without this, a click at
     * a point landed wherever the OS cursor happened to rest for every such screen.</p>
     */
    private void invokeMouseClicked(GuiScreen screen, int x, int y, int button) {
        placeCursor(screen, x, y);
        try {
            java.lang.reflect.Method method = findMethod(screen.getClass(), "mouseClicked", int.class, int.class, int.class);
            method.setAccessible(true);
            method.invoke(screen, x, y, button);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Failed to click GUI point", exception);
        }
    }

    private void invokeKeyTyped(GuiScreen screen, char typedChar, int keyCode) {
        try {
            java.lang.reflect.Method method = findMethod(screen.getClass(), "keyTyped", char.class, int.class);
            method.setAccessible(true);
            method.invoke(screen, typedChar, keyCode);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Failed to type into GUI", exception);
        }
    }

    private void invokeMouseClickMove(GuiScreen screen, int mouseX, int mouseY, int clickedMouseButton, long timeSinceLastClick) {
        try {
            java.lang.reflect.Method method = findMethod(screen.getClass(), "mouseClickMove", int.class, int.class, int.class, long.class);
            method.setAccessible(true);
            method.invoke(screen, mouseX, mouseY, clickedMouseButton, timeSinceLastClick);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Failed to drag GUI point", exception);
        }
    }

    /**
     * Puts LWJGL's cursor at a scaled screen point by writing the position {@code Mouse} reports, never
     * by {@code Mouse.setCursorPosition}: that one warps the OS pointer, and this window is parked
     * off-desktop, so the developer's own pointer would be thrown to a screen edge (see
     * {@link #installNonWarpingMouseHelper}). The value holds until the next {@code Mouse.poll}, which
     * runs after the click this precedes, on this same thread.
     *
     * <p>The display pixel is the centre of the scaled cell, inverted from {@code handleMouseInput}'s
     * own arithmetic; the round trip is checked, and a point that does not come back is refused.</p>
     */
    private void placeCursor(GuiScreen screen, int x, int y) {
        int[] pixel = displayPixel(screen, x, y);
        int px = pixel[0];
        int py = pixel[1];
        try {
            for (String field : new String[] {"x", "event_x", "absolute_x"}) {
                java.lang.reflect.Field f = org.lwjgl.input.Mouse.class.getDeclaredField(field);
                f.setAccessible(true);
                f.setInt(null, px);
            }
            for (String field : new String[] {"y", "event_y", "absolute_y"}) {
                java.lang.reflect.Field f = org.lwjgl.input.Mouse.class.getDeclaredField(field);
                f.setAccessible(true);
                f.setInt(null, py);
            }
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Failed to place the LWJGL cursor", exception);
        }
    }

    /** The screen's own press AND release at one point — a click; a slot takes a held stack on release. */
    private void clickAt(GuiScreen screen, int x, int y, int button) {
        invokeMouseClicked(screen, x, y, button);
        invokeMouseReleased(screen, x, y, button);
    }

    /** The button with this id on the screen or in any of its modules, visible and enabled, or a loud error. */
    private GuiButton requireClickableButton(GuiScreen screen, int targetId) {
        GuiButton match = null;
        for (GuiButton button : collectAllButtons(screen)) {
            if (button.id == targetId) {
                match = button;
                break;
            }
        }
        if (match == null) {
            throw new IllegalArgumentException("No GUI button with id " + targetId);
        }
        if (!match.visible || !match.enabled) {
            throw new IllegalStateException("GUI button id " + targetId
                    + " is not clickable (visible=" + match.visible
                    + ", enabled=" + match.enabled + ")");
        }
        return match;
    }

    private void invokeMouseReleased(GuiScreen screen, int mouseX, int mouseY, int state) {
        try {
            java.lang.reflect.Method method = findMethod(screen.getClass(), "mouseReleased", int.class, int.class, int.class);
            method.setAccessible(true);
            method.invoke(screen, mouseX, mouseY, state);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Failed to release GUI point", exception);
        }
    }

    private java.lang.reflect.Method findMethod(Class<?> type, String methodName, Class<?>... parameterTypes) throws NoSuchMethodException {
        Class<?> current = type;
        while (current != null) {
            try {
                return current.getDeclaredMethod(methodName, parameterTypes);
            } catch (NoSuchMethodException ignored) {
                current = current.getSuperclass();
            }
        }
        throw new NoSuchMethodException(methodName);
    }

    private GuiTextField textField(GuiScreen screen, String fieldName) {
        try {
            java.lang.reflect.Field field = screen.getClass().getDeclaredField(fieldName);
            field.setAccessible(true);
            Object value = field.get(screen);
            if (!(value instanceof GuiTextField)) {
                throw new IllegalStateException("Field '" + fieldName + "' is not a GuiTextField");
            }
            return (GuiTextField) value;
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Failed to access GUI text field '" + fieldName + "'", exception);
        }
    }

    private int intField(Object target, String fieldName) {
        try {
            java.lang.reflect.Field field = findField(target.getClass(), fieldName);
            field.setAccessible(true);
            return field.getInt(target);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Failed to access integer field '" + fieldName + "' on " + target.getClass().getName(), exception);
        }
    }

    /**
     * Wipes the chat backlog and the action-bar overlay, and reports what was found there.
     *
     * <p>Shared by {@code reset_client_state} (which also closes the screen and releases keys)
     * and {@code clear_chat} (which does not). The chat backlog is the dangerous channel in a
     * shared harness: an assertion of the form "the player was told X" searches the last N
     * lines, so a previous scenario's identical line — or a line the arrangement itself caused,
     * still in flight when the arrangement's last command returned — satisfies it with no stimulus
     * behind it at all.</p>
     *
     * <p>{@code overlayMessageTime} is the real gate for the action bar: the overlay STRING
     * lingers after expiry, so only the countdown says "still on screen".</p>
     */
    private void clearChatAndOverlay(Minecraft mc, JsonObject response) {
        int clearedLines = 0;
        String clearedOverlay = "";
        int clearedOverlayTicks = 0;
        if (mc.ingameGUI != null) {
            try {
                net.minecraft.client.gui.GuiNewChat chat = mc.ingameGUI.getChatGUI();
                java.lang.reflect.Field linesF = findField(chat.getClass(), "chatLines");
                linesF.setAccessible(true);
                clearedLines = ((List<?>) linesF.get(chat)).size();
                chat.clearChatMessages(true);

                java.lang.reflect.Field overlayF =
                        findField(mc.ingameGUI.getClass(), "overlayMessage");
                overlayF.setAccessible(true);
                clearedOverlay = String.valueOf(overlayF.get(mc.ingameGUI));
                overlayF.set(mc.ingameGUI, "");

                java.lang.reflect.Field overlayTimeF =
                        findField(mc.ingameGUI.getClass(), "overlayMessageTime");
                overlayTimeF.setAccessible(true);
                clearedOverlayTicks = overlayTimeF.getInt(mc.ingameGUI);
                overlayTimeF.setInt(mc.ingameGUI, 0);
            } catch (Throwable t) {
                throw new IllegalStateException("clear chat/overlay: " + t, t);
            }
        }
        response.addProperty("clearedChatLines", clearedLines);
        response.addProperty("clearedOverlay", clearedOverlay);
        response.addProperty("clearedOverlayTicks", clearedOverlayTicks);
    }

    private java.lang.reflect.Field findField(Class<?> type, String fieldName) throws NoSuchFieldException {
        Class<?> current = type;
        while (current != null) {
            try {
                return current.getDeclaredField(fieldName);
            } catch (NoSuchFieldException ignored) {
                current = current.getSuperclass();
            }
        }
        throw new NoSuchFieldException(fieldName);
    }

    /**
     * The client bus recorders — three Forge events the harness turns into ordered records, beside
     * the sound ring they predate.
     *
     * <p>Each one observes a fact the CLIENT already produces and writes it through
     * {@link #recordEvent}, so a test awaits it on the client log like any mixin-recorded event.
     * None of them adds a line to production: the bus posts these events whether or not anyone is
     * subscribed. Every handler calls {@link #noteInstrumentEntered} first thing, above its own
     * gates, so "the recorder never ran" and "the recorder ran and filtered" stay distinguishable.</p>
     *
     * <ul>
     *   <li>{@code client_sound_played} — inside {@link SoundRecorder#onPlaySound}, beside the ring
     *       write: the {@code SoundManager} was ASKED to play a sound ({@code location} is the
     *       registry name; {@code category} the {@code SoundCategory} it was filed under, or
     *       {@code "none"} when the sound reports none). Silent about whether the sound was then
     *       actually heard: {@code PlaySoundEvent} fires before asset resolution and before the
     *       category volume is applied, and a handler after this one may still swap or null the
     *       result sound. Silent too about a sound with no location at all — it sits behind the
     *       ring's own pre-existing guard and never reaches either the ring or this record.</li>
     *   <li>{@code client_gui_opened} — {@link GuiOpenRecorder}: the client was asked to display a
     *       screen ({@code gui} is the screen's simple class name, or {@code "none"} for a null gui,
     *       which is how a screen CLOSES and is a fact worth a record, so it is never filtered).
     *       Taken at {@code LOWEST} priority with cancelled events delivered, so {@code cancelled}
     *       is the verdict every other subscriber left, not this one's own view. Silent about which
     *       block, entity or item the screen belongs to — the server's {@code container_opened}
     *       says that — and about what the screen shows once drawn.</li>
     *   <li>{@code entity_joined_world} — {@link EntityJoinRecorder}: an entity was added to the
     *       CLIENT world ({@code e} the id, {@code cls} the simple class name, {@code x,y,z} its
     *       position at the join, {@code dim} the world's dimension id). The integrated server posts
     *       the same event for its own worlds in this JVM, so the record is gated on
     *       {@code world.isRemote}; the server half is the probe's own recorder. {@code EntityItem}
     *       and {@code EntityXPOrb} are skipped — a drop or a mining session would turn the ring
     *       over with nothing a chain waits for. A join cancelled by another subscriber is not a
     *       join and is not recorded. Silent about the entity's identity beyond its class and id,
     *       and about respawns of the same id.</li>
     * </ul>
     *
     * <p>Order between any two of these, and between them and any mixin-recorded event, is a fact
     * of a run and is not asserted here.</p>
     *
     * <p><b>What gates them, honestly.</b> These are BUS subscribers, not mixins: the game posts
     * every event above whether or not a mixin was ever woven, and they are registered from
     * {@link #bootstrap()} beside the tick and sound recorders. On the SERVER half of this vocabulary
     * that makes the recording flag the only gate. Here the gate is the bridge itself: it exists only
     * on a client the harness's mixin configuration was applied to ({@link #of} refuses any other,
     * loudly), and {@link #record} drops everything until the bridge has started. The reply's own
     * {@code recording} field is the fact to read; a false there means the bridge was asked before
     * it started.</p>
     */
    private final class SoundRecorder {
        @SubscribeEvent
        public void onPlaySound(net.minecraftforge.client.event.sound.PlaySoundEvent event) {
            noteEntered("client_sound_events");
            net.minecraft.client.audio.ISound sound = event.getSound();
            if (sound == null || sound.getSoundLocation() == null) {
                return;
            }
            String location = sound.getSoundLocation().toString();
            synchronized (soundLogLock) {
                playedSounds.addLast(location);
                while (playedSounds.size() > PLAYED_SOUNDS_CAP) {
                    playedSounds.removeFirst();
                }
                soundsTotal.incrementAndGet();
            }
            net.minecraft.util.SoundCategory category = sound.getCategory();
            record("client_sound_played", "\"location\":\"" + location + "\",\"category\":\""
                    + (category == null ? "none" : category.getName()) + "\"");
        }
    }

    /** See the recorder note on {@link SoundRecorder}. */
    private final class GuiOpenRecorder {
        // LOWEST + receiveCanceled: the record carries the bus's FINAL verdict on the open, which
        // only the last subscriber to run can read. A cancelled open is still recorded — the test
        // that awaits a screen and finds it cancelled has learned exactly what it needed.
        @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
        public void onGuiOpen(GuiOpenEvent event) {
            noteEntered("client_gui_events");
            GuiScreen gui = event.getGui();
            record("client_gui_opened", "\"gui\":\""
                    + (gui == null ? "none" : gui.getClass().getSimpleName())
                    + "\",\"cancelled\":" + event.isCanceled());
        }
    }

    /** See the recorder note on {@link SoundRecorder}. */
    private final class EntityJoinRecorder {
        @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
        public void onEntityJoin(EntityJoinWorldEvent event) {
            noteEntered("client_entity_join_events");
            Entity entity = event.getEntity();
            if (entity == null || event.getWorld() == null || !event.getWorld().isRemote
                    || event.isCanceled()
                    || entity instanceof EntityItem || entity instanceof EntityXPOrb) {
                return;
            }
            record("entity_joined_world", "\"e\":" + entity.getEntityId()
                    + ",\"cls\":\"" + entity.getClass().getSimpleName() + "\""
                    + ",\"x\":" + jsonNumber(entity.posX) + ",\"y\":" + jsonNumber(entity.posY)
                    + ",\"z\":" + jsonNumber(entity.posZ)
                    + ",\"dim\":" + event.getWorld().provider.getDimension());
        }
    }

    /** Six significant figures, {@code Locale.ROOT} — a coordinate, never a locale's comma. */
    private String jsonNumber(double v) {
        return String.format(Locale.ROOT, "%.6g", v);
    }

    /** Performs a pending {@code screenshot} once a frame has been drawn — see
     *  {@link #pendingFrameCapture}. */
    private final class FrameCapturer {
        @SubscribeEvent
        public void onRenderTick(TickEvent.RenderTickEvent event) {
            if (event.phase == TickEvent.Phase.END) {
                FutureTask<JsonObject> capture = pendingFrameCapture.getAndSet(null);
                if (capture != null) {
                    capture.run();
                }
            }
        }
    }

    private final class TickCounter {
        @SubscribeEvent
        public void onClientTick(TickEvent.ClientTickEvent event) {
            if (event.phase == TickEvent.Phase.START) {
                virtualInput.tickStarted();
            }
            if (event.phase == TickEvent.Phase.END) {
                virtualInput.tickEnded();
                if (clientTicks.get() == 0L) {
                    // First END-phase tick: Display.create() has returned and
                    // the LWJGL window is up. Honour the start-state override.
                    applyInitialWindowState();
                    installNonWarpingMouseHelper();
                    virtualInput.install();
                }
                clientTicks.incrementAndGet();
                if (publishWorldLiveness()) {
                    clientWorldTicks.incrementAndGet();
                }
                // Deferred connection teardown: this event runs on the client thread OUTSIDE
                // the scheduled-task drain, so closing the channel here cannot deadlock
                // against an inbound packet handler (see pendingConnectionAction).
                Runnable action = pendingConnectionAction.getAndSet(null);
                if (action != null) {
                    action.run();
                }
            }
        }
    }

    private final AtomicBoolean mouseHelperInstalled = new AtomicBoolean(false);

    /**
     * Stop the test client from ever moving the developer's OS cursor.
     *
     * <p>Vanilla warps the physical pointer on BOTH transitions, and this harness runs its window
     * parked at {@code -32000,-32000}, so both warps land off the desktop and Windows clamps the
     * cursor to a screen edge — the machine's owner is typing in another window and their pointer
     * jumps into the corner:</p>
     *
     * <ul>
     *   <li>{@code grabMouseCursor()} — {@code Mouse.setGrabbed(true)}, on the client taking
     *       in-game focus. Forge already guards this one behind {@code -Dfml.noGrab=true}, which
     *       {@code RealClientHarness} passes.</li>
     *   <li>{@code ungrabMouseCursor()} — {@code Mouse.setCursorPosition(width/2, height/2)}, on
     *       every loss of focus. <b>Nothing guards this one</b>, and losing focus is exactly what
     *       happens the moment the developer clicks somewhere else, so it fires repeatedly.</li>
     * </ul>
     *
     * <p>Replacing the helper closes both halves at their source and keeps the grab-independent
     * part ({@code mouseXYChange}) working. The harness needs no OS cursor at all: look is driven
     * through {@code setLook} and raw mouse deltas go straight to the client's own static entry
     * points, neither of which reads the pointer.</p>
     */
    private void installNonWarpingMouseHelper() {
        if (!mouseHelperInstalled.compareAndSet(false, true)) {
            return;
        }
        // The escape hatch, and the only way to observe the behaviour this method removes: set
        // -Dforge.test.client.cursor.warp=true (with -Dfml.noGrab=false) and the client warps the
        // desktop cursor exactly like vanilla. That is the control leg for "the fix does anything"
        // — it will physically take the pointer, so it is opt-in and never the default.
        if (Boolean.parseBoolean(System.getProperty("forge.test.client.cursor.warp", "false"))) {
            System.out.println("[forge-test] cursor warp ENABLED by request — vanilla MouseHelper "
                    + "kept; this client may move the desktop cursor");
            return;
        }
        try {
            Minecraft mc = Minecraft.getMinecraft();
            mc.mouseHelper = new net.minecraft.util.MouseHelper() {
                @Override
                public void grabMouseCursor() {
                    // no-op: never take the pointer away from whoever is using this desktop.
                }

                @Override
                public void ungrabMouseCursor() {
                    // no-op: vanilla warps the pointer to the window centre here, and this window
                    // is off-screen, so the warp reads as "my cursor jumped to the corner".
                }
            };
            System.out.println("[forge-test] installed non-warping MouseHelper "
                    + "(the client will not move the desktop cursor)");
        } catch (Throwable ignored) {
            // Best-effort, exactly like the window state: a client that cannot swap its helper is
            // still a usable client, and failing the run over a cursor would be worse.
        }
    }

    private final AtomicBoolean windowStateApplied = new AtomicBoolean(false);

    /**
     * Minimises the LWJGL client window after Display.create() so tests don't
     * steal focus from concurrent local work. LWJGL2's native createWindow
     * calls {@code ShowWindow(SW_SHOW)} directly, ignoring our
     * {@code STARTUPINFO.wShowWindow} hint — so we have to issue
     * {@code ShowWindow(SW_MINIMIZE)} ourselves once the window exists.
     *
     * <p>Controlled by system property {@code forge.test.client.window.startState}
     * (default {@code minimized}). Set to {@code normal} to keep the window
     * visible. No-op on non-Windows hosts.</p>
     */
    private void applyInitialWindowState() {
        if (!windowStateApplied.compareAndSet(false, true)) {
            return;
        }
        String state = System.getProperty("forge.test.client.window.startState", "minimized")
                .toLowerCase(Locale.ROOT);
        if (!"minimized".equals(state)) {
            return;
        }
        if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) {
            return;
        }
        try {
            Class<?> displayClass = Class.forName("org.lwjgl.opengl.Display");
            java.lang.reflect.Method isCreated = displayClass.getMethod("isCreated");
            if (!Boolean.TRUE.equals(isCreated.invoke(null))) {
                return;
            }
            // Move the window completely off-screen first, so the visible
            // "flash" between Display.create() and our minimize call doesn't
            // pop up over the user's other monitors. setLocation(int,int) is
            // public LWJGL2 API and is honoured immediately by the native side.
            try {
                java.lang.reflect.Method setLocation =
                        displayClass.getMethod("setLocation", int.class, int.class);
                setLocation.invoke(null, -32000, -32000);
            } catch (Throwable ignored) {
                // Older/newer LWJGL2 variants — fall back to minimize-only.
            }
            java.lang.reflect.Field implField = displayClass.getDeclaredField("display_impl");
            implField.setAccessible(true);
            Object impl = implField.get(null);
            java.lang.reflect.Method getHwndMethod = impl.getClass().getDeclaredMethod("getHwnd");
            getHwndMethod.setAccessible(true);
            Object hwndObject = getHwndMethod.invoke(impl);
            long hwnd = ((Number) hwndObject).longValue();
            if (hwnd == 0L) {
                return;
            }
            // SW_FORCEMINIMIZE rather than SW_MINIMIZE so the call still works
            // if some future Forge change moves ClientTickEvent off the LWJGL-
            // owning thread (MSDN: "use when minimizing windows from a
            // different thread"). On the same-thread path it behaves identically
            // to SW_MINIMIZE.
            final int SW_FORCEMINIMIZE = 11;
            User32Native.load().ShowWindow(new com.sun.jna.Pointer(hwnd), SW_FORCEMINIMIZE);
        } catch (Throwable t) {
            // Best-effort — never break the test run because the cosmetic
            // minimise call failed.
            System.err.println("[forge-test] applyInitialWindowState failed: " + t);
        }
    }

    private interface User32Native extends com.sun.jna.Library {
        /**
         * A proxy onto the OS library for the one caller that asked. Not held in a static: a JNA
         * proxy carries a mutable function cache and a disposable native library handle, so it is
         * not an immutable value. JNA caches the loaded library itself.
         */
        static User32Native load() {
            return (User32Native) com.sun.jna.Native.loadLibrary("user32", User32Native.class);
        }

        boolean ShowWindow(com.sun.jna.Pointer hwnd, int nCmdShow);
    }

    private static final class TeeOutputStream extends OutputStream {
        private final OutputStream first;
        private final OutputStream second;

        private TeeOutputStream(OutputStream first, OutputStream second) {
            this.first = first;
            this.second = second;
        }

        @Override
        public void write(int b) throws IOException {
            first.write(b);
            second.write(b);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            first.write(b, off, len);
            second.write(b, off, len);
        }

        @Override
        public void flush() throws IOException {
            first.flush();
            second.flush();
        }

        @Override
        public void close() throws IOException {
            try {
                first.close();
            } finally {
                second.close();
            }
        }
    }
}

