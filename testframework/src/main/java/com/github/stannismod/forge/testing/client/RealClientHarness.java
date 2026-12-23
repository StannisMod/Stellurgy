package com.github.stannismod.forge.testing.client;

import com.github.stannismod.forge.testing.junit.HarnessBoot;
import com.github.stannismod.forge.testing.server.RealDedicatedServerHarness;
import com.sun.jna.*;
import com.sun.jna.ptr.IntByReference;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.concurrent.TimeUnit;

public final class RealClientHarness implements AutoCloseable {

    /** Default username for the single-client {@link #start(RealDedicatedServerHarness)}
     *  entry point. Multi-client tests use the {@link #start(RealDedicatedServerHarness, String)}
     *  overload to supply distinct usernames per client — the server's PlayerList
     *  keys on username, so two clients sharing this constant would collide. */
    public static final String CLIENT_USERNAME = "ForgeTestClient";
    /**
     * A constant: a final {@code boolean} read once from {@code os.name}, which a running JVM does not
     * change.
     */
    private static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win");
    private static final int NORMAL_PRIORITY_CLASS = 0x00000020;
    private static final int CREATE_NEW_PROCESS_GROUP = 0x00000200;
    private static final int WAIT_TIMEOUT = 0x00000102;
    private static final int WAIT_FAILED = 0xFFFFFFFF;
    private static final int STILL_ACTIVE = 259;
    private static final int STARTF_USESHOWWINDOW = 0x00000001;
    private static final int SW_SHOWNOACTIVATE = 4;
    private static final int SW_SHOWMINNOACTIVE = 7;

    /**
     * Controls how the LWJGL client window appears. Default {@code offscreen} — a watcher in the
     * TEST JVM ({@link #startWindowSuppressor}) moves the child's window off-screen the moment it
     * exists and for the child's whole lifetime, so neither the FML boot splash nor the game
     * window ever sits on the desktop; the window keeps rendering normally (deliberately NOT
     * minimized — an iconic client is a different GL regime that perturbs ship physics, see
     * {@link #startWindowSuppressor}). {@code minimized} iconifies instead (the perturbing
     * regime, for studying it); {@code normal} keeps the window visible. Honoured on every
     * Windows launch path; other platforms inherit the default desktop behaviour.
     */
    private static final String PROP_WINDOW_START_STATE = "forge.test.client.window.startState";

    private final Path root;
    private final Process process;
    private final ClientBot bot;
    private final Path clientLogFile;

    private RealClientHarness(Path root, Process process, ClientBot bot, Path clientLogFile) {
        this.root = root;
        this.process = process;
        this.bot = bot;
        this.clientLogFile = clientLogFile;
    }

    /**
     * The default client. Every start takes a {@link HarnessBoot}: the right to a client of one's own,
     * which the mechanics bases make and an e2e cannot (see that class).
     */
    public static RealClientHarness start(HarnessBoot boot, RealDedicatedServerHarness serverHarness)
            throws Exception {
        return start(boot, serverHarness, CLIENT_USERNAME);
    }

    /** The default client, with the framebuffer object on from the first frame — see the overload below. */
    public static RealClientHarness startWithFramebuffer(HarnessBoot boot,
                                                         RealDedicatedServerHarness serverHarness)
            throws Exception {
        return start(boot, serverHarness, CLIENT_USERNAME, true);
    }

    /**
     * Spawn a Minecraft client harness with a caller-supplied username.
     *
     * <p>Multi-client tests use this overload to bring up several clients
     * against the same dedicated server — the server's PlayerList keys on
     * username, so concurrent clients MUST pick distinct names or the
     * later joiner is kicked as a duplicate. Each client gets its own
     * temp gameDir, control port, and JVM, so resource collision between
     * clients is limited to the GL display (typically managed by passing
     * {@code DISPLAY=:77} or equivalent through to the client JVM).</p>
     *
     * <p>The username is forwarded to launchwrapper's {@code --username}
     * and also seeds the deterministic offline-mode UUID
     * ({@code OfflinePlayer:<username>} → {@code UUID.nameUUIDFromBytes}).</p>
     */
    public static RealClientHarness start(HarnessBoot boot, RealDedicatedServerHarness serverHarness,
                                          String clientUsername) throws Exception {
        return start(boot, serverHarness, clientUsername,
                "true".equalsIgnoreCase(System.getProperty("forge.test.client.fbo")));
    }

    /**
     * Spawn a client whose framebuffer object is enabled from its FIRST frame.
     *
     * <p>A test that measures WORLD pixels needs this rather than
     * {@link ClientBot#setFramebuffer(boolean)}: a runtime enable recreates the framebuffer after the
     * world pass is already bound to the back buffer, so the capture comes back as the framebuffer's
     * own clear colour (opaque white) with only the HUD over it — a frame indistinguishable from
     * "the renderer drew nothing". Asking for it here keeps that requirement with the test that has
     * it, instead of in a launch flag every invocation has to remember.</p>
     *
     * <p>Off for everyone else on purpose: the FBO is one of the GL features this harness keeps
     * minimal for driver safety, and the render path the rest of the tier runs is not one test's to
     * change. {@code -Dforge.test.client.fbo=true} still turns it on for every client.</p>
     */
    public static RealClientHarness start(HarnessBoot boot, RealDedicatedServerHarness serverHarness,
                                          String clientUsername,
                                          boolean framebufferAtLaunch) throws Exception {
        HarnessBoot.require(boot, com.github.stannismod.forge.testing.ChildMode.MECHANICS);
        return startInternal(serverHarness, clientUsername, framebufferAtLaunch, /*e2e=*/false,
                java.util.Collections.emptyMap());
    }

    /** Files a client must read before mod initialization, independently of its server's start. */
    public static RealClientHarness startWithFiles(HarnessBoot boot, RealDedicatedServerHarness serverHarness,
                                                   boolean framebufferAtLaunch,
                                                   com.github.stannismod.forge.testing.server.StartFiles start)
            throws Exception {
        HarnessBoot.require(boot, com.github.stannismod.forge.testing.ChildMode.MECHANICS);
        return startInternal(serverHarness, CLIENT_USERNAME, framebufferAtLaunch, false, start.files());
    }

    /**
     * The default client in E2E MODE ({@link com.github.stannismod.forge.testing.E2EMode}): its bridge
     * refuses, at the call, every command whose kind an e2e does not admit, and a static call on anything
     * but an instrument the consuming project names. The framebuffer follows {@code -Dforge.test.client.fbo},
     * as for every other client.
     */
    public static RealClientHarness startE2E(HarnessBoot boot, RealDedicatedServerHarness serverHarness)
            throws Exception {
        HarnessBoot.require(boot, com.github.stannismod.forge.testing.ChildMode.E2E);
        return startInternal(serverHarness, CLIENT_USERNAME,
                "true".equalsIgnoreCase(System.getProperty("forge.test.client.fbo")), /*e2e=*/true,
                java.util.Collections.emptyMap());
    }

    private static RealClientHarness startInternal(RealDedicatedServerHarness serverHarness,
                                                   String clientUsername,
                                                   boolean framebufferAtLaunch,
                                                   boolean e2e,
                                                   java.util.Map<String, String> startFiles) throws Exception {
        Path root = Files.createTempDirectory("forge-client-");
        Files.createDirectories(root.resolve("resourcepacks"));
        Path clientLogFile = root.resolve("client.log");
        Process process = null;
        // Bind port 0 and keep THAT socket: the old reserve-close-rebind dance had a TOCTOU window
        // where another process could grab the port between the probe and the real bind - rare
        // solo, real under concurrent forks churning ephemeral ports. The actually-bound port is
        // what gets handed to the client.
        try (java.net.ServerSocket controlSocket = openControlSocket()) {
            bootstrapClientFiles(root, framebufferAtLaunch);
            for (java.util.Map.Entry<String, String> file : startFiles.entrySet()) {
                Path target = root.resolve(file.getKey()).normalize();
                if (!target.startsWith(root) || target.equals(root)) {
                    throw new IllegalArgumentException("client start file escapes game directory: " + file.getKey());
                }
                Files.createDirectories(target.getParent());
                Files.write(target, file.getValue().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            int controlPort = controlSocket.getLocalPort();
            process = launchClient(root, serverHarness.port(), controlPort, clientLogFile,
                    clientUsername, e2e);

            // An e2e's player input tells ITS server when his walk begins: from then on no build is admitted.
            ClientBot bot = awaitClientBot(controlSocket, e2e ? serverHarness.client() : null);
            bot.waitForWorld();
            return new RealClientHarness(root, process, bot, clientLogFile);
        } catch (Exception exception) {
            shutdownProcess(process);
            // Capture the client log tail BEFORE deleting the temp dir —
            // otherwise the diagnostic is always empty.
            String logTail = tailFile(clientLogFile);
            // Preserve the FULL client log at a stable location so the whole
            // startup (FML mod discovery, resource-pack registration, …) can
            // be inspected after the temp dir is gone.
            Path preservedLog = null;
            try {
                if (Files.isRegularFile(clientLogFile)) {
                    preservedLog = preservedLogPath();
                    Files.copy(clientLogFile, preservedLog, StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException ignored) {
                // Best-effort only.
            }
            deleteRecursively(root);
            throw new IOException("Failed to start real client harness."
                    + (preservedLog != null ? " Full log: " + preservedLog : "")
                    + "\nRecent client log:\n" + logTail, exception);
        }
    }

    public ClientBot bot() {
        return bot;
    }

    @Override
    public void close() throws IOException {
        try {
            if (bot != null) {
                bot.close();
            }
        } finally {
            try {
                shutdownProcess(process);
            } finally {
                // Preserve the client log at a stable location BEFORE wiping
                // the tmp dir — diagnostics for any test that observed
                // unexpected client behaviour (rendered weather, GUI state,
                // packet flow) only survive across the deleteRecursively if
                // we copy first. Matches the startup-failure preservation
                // path so post-mortem looks at one well-known file.
                try {
                    if (clientLogFile != null && Files.isRegularFile(clientLogFile)) {
                        Files.copy(clientLogFile, preservedLogPath(),
                                StandardCopyOption.REPLACE_EXISTING);
                    }
                } catch (IOException ignored) {
                    // Best-effort only — never block close on preserve failure.
                }
                deleteRecursively(root);
            }
        }
    }

    /**
     * System property naming the client launcher main class. Default {@code GradleStart}
     * (RFG / FG4 layout). Set to {@code mcp.client.Start} for ForgeGradle 6 projects.
     *
     * <p>See also {@code forge.test.assets.dir} and {@code forge.test.launcher.legacyArgs}
     * documented on {@code RealDedicatedServerHarness}.</p>
     */
    public static final String PROP_LAUNCHER_CLASS = "forge.test.launcher.class.client";

    public static final String PROP_ASSETS_DIR = "forge.test.assets.dir";
    public static final String PROP_LEGACY_ARGS = "forge.test.launcher.legacyArgs";

    /**
     * System property naming the directory that holds the extracted LWJGL
     * natives ({@code lwjgl64.dll} / {@code lwjgl.dll} / jinput, openal …).
     *
     * <p>Default resolution scans the RFG / FG4 cache layout
     * ({@code ~/.gradle/caches/minecraft/net/minecraft/natives/1.12.2}). FG6
     * does not populate that path — it extracts natives into the project's
     * {@code build/natives} directory instead. FG6 projects must set this
     * property to {@code <project>/build/natives}.</p>
     */
    public static final String PROP_NATIVES_DIR = "forge.test.client.nativesDir";

    /**
     * Prefix for per-child environment variable overrides applied to the
     * spawned client JVM.
     *
     * <p>Every system property named {@code forge.test.client.env.<NAME>} is
     * applied as the environment variable {@code <NAME>} on the client
     * process, overriding whatever the test JVM inherited.</p>
     *
     * <p>This exists because {@code AbstractOwnBootClientTest} runs a dedicated
     * server harness AND a client in the same test JVM. The server harness
     * inherits the test JVM's environment (which a FG6 build script populates
     * from the {@code runServer} run-config — {@code mainClass}, {@code tweakClass},
     * etc.). The client needs the {@code runClient} run-config's values for
     * those same variables. Since both can't inherit one environment, the
     * build script forwards the client's variables through this prefixed
     * property channel and the harness applies them only to the client
     * process.</p>
     *
     * <p>Example (build script):
     * {@code systemProperty("forge.test.client.env.mainClass", "net.minecraft.client.main.Main")}</p>
     *
     * <p>RFG projects typically need none of this — RFG sets a single
     * project-wide environment that works for both server and client.</p>
     */
    public static final String PROP_CLIENT_ENV_PREFIX = "forge.test.client.env.";

    private static Process launchClient(Path root, int serverPort, int controlPort, Path clientLogFile,
                                        String clientUsername, boolean e2e) throws IOException {
        Path javaBinary = resolveJavaBinary();
        String assetsDirProp = System.getProperty(PROP_ASSETS_DIR);
        Path assetsDir = assetsDirProp != null
                ? Paths.get(assetsDirProp)
                : gradleUserHome().resolve("caches").resolve("retro_futura_gradle").resolve("assets");
        Path nativesDir = soundlessNativesDir(resolveNativesDir());
        String launcherClass = e2e ? E2E_LAUNCHER : System.getProperty(PROP_LAUNCHER_CLASS, E2E_LAUNCHER);
        boolean legacyArgs = e2e || Boolean.parseBoolean(System.getProperty(PROP_LEGACY_ARGS, "true"));
        if (e2e) {
            refuseAnotherSetting(PROP_LAUNCHER_CLASS, E2E_LAUNCHER);
            refuseAnotherSetting(PROP_LEGACY_ARGS, "true");
        }

        String currentClassPath = Objects.requireNonNull(System.getProperty("java.class.path"), "java.class.path");
        Path libDir = Files.createTempDirectory(root, "client-libs-");
        String launcherClassPath = buildLauncherClassPath(currentClassPath, libDir);

        List<String> javaArgs = new ArrayList<>();
        // Cap the child heap (Java 8 ergonomics would grant ~1/4 of RAM otherwise - the killer of
        // concurrent forks). 2560m fits a modded 1.12 client; override per machine.
        javaArgs.add("-Xmx" + System.getProperty("forge.test.client.xmx", "2560m"));
        // Forward the window mode so the child's first-tick minimize backstop agrees with the
        // watcher: in the default OFF-SCREEN mode the child must NOT iconify the window (an iconic
        // client is a different GL regime that perturbs ship physics — see startWindowSuppressor).
        javaArgs.add("-D" + PROP_WINDOW_START_STATE + "="
                + System.getProperty(PROP_WINDOW_START_STATE, "offscreen"));
        javaArgs.add("-Djava.awt.headless=true");
        // NEVER take the developer's mouse. Vanilla grabs the OS cursor the moment the client
        // takes in-game focus (Minecraft.setIngameFocus -> MouseHelper.grabMouseCursor), and the
        // window this harness runs is parked at -32000,-32000 — so the grab warps the physical
        // cursor off the desktop and Windows clamps it to the screen edge. Forge's own escape
        // hatch turns the grab half off; the RELEASE half is handled in the client bootstrap,
        // which installs a MouseHelper that also refuses to warp on ungrab (vanilla's ungrab does
        // Mouse.setCursorPosition to the window centre — the same jump in reverse, and it fires
        // every time the developer clicks another window).
        // The harness never needs a real cursor: look is driven through setLook and raw deltas go
        // straight to the client's own entry points, neither of which reads the OS pointer.
        javaArgs.add("-Dfml.noGrab=true");
        javaArgs.add("-Dforge.test.client=true");
        javaArgs.add("-Dforge.test.client.port=" + controlPort);
        javaArgs.add("-Djava.library.path=" + nativesDir.toAbsolutePath());
        javaArgs.add("-Dorg.lwjgl.librarypath=" + nativesDir.toAbsolutePath());
        javaArgs.add("-Dforge.test.client.logFile=" + clientLogFile.toAbsolutePath());
        // Allow LWJGL to fall back to a software GL pipeline if the vendor
        // driver can't provide a stable context — keeps the harness alive on
        // machines whose GL driver crashes on legacy MC 1.12 rendering.
        javaArgs.add("-Dorg.lwjgl.opengl.Display.allowSoftwareOpenGL=true");
        // The harness's OWN coremod, so its mixin config is queued while mixin still accepts
        // configurations. Registering it from the bootstrap at FML init is too late: the call
        // throws nothing, does nothing, and leaves a recorder that reports itself as running
        // while recording nothing. A normal game never sets this property, never discovers the
        // class (it is compiled into the test source set only) and pays nothing for any of it.
        javaArgs.add("-Dfml.coreMods.load=com.github.stannismod.forge.testing.mixin.ForgeTestCoreMod");
        // Every child carries its mode; one launched without would refuse to start.
        javaArgs.addAll((e2e ? com.github.stannismod.forge.testing.ChildMode.E2E
                : com.github.stannismod.forge.testing.ChildMode.MECHANICS).childArguments());
        // Every `mixin.*` property set on the test JVM is forwarded to the child. Queuing a
        // configuration is not the same as WEAVING a class, and nothing reports the difference: a
        // mixin whose target was already loaded is silently skipped, and its silence then reads as
        // "the code I was watching never ran". Measured 2026-08-23 — three runs were read against a
        // mixin that had not applied on this side. `-Dmixin.debug=true` is what says which did.
        for (String property : System.getProperties().stringPropertyNames()) {
            if (property.startsWith("mixin.")) {
                javaArgs.add("-D" + property + "=" + System.getProperty(property));
            }
        }
        // Window size / GUI scale / language: forwarded to the child explicitly, because the child
        // JVM does not inherit this JVM's -D flags. Whichever JVM ends up writing options.txt —
        // this one before the spawn, or the child reading these same properties — sees the values.
        Integer windowWidth = Integer.getInteger("forge.test.client.windowWidth");
        Integer windowHeight = Integer.getInteger("forge.test.client.windowHeight");
        Integer guiScale = Integer.getInteger("forge.test.client.guiScale");
        String lang = System.getProperty("forge.test.client.lang");
        if (windowWidth != null && windowWidth > 0) {
            javaArgs.add("-Dforge.test.client.windowWidth=" + windowWidth);
        }
        if (windowHeight != null && windowHeight > 0) {
            javaArgs.add("-Dforge.test.client.windowHeight=" + windowHeight);
        }
        if (guiScale != null && guiScale > 0) {
            javaArgs.add("-Dforge.test.client.guiScale=" + guiScale);
        }
        if (lang != null && !lang.isEmpty()) {
            javaArgs.add("-Dforge.test.client.lang=" + lang);
        }
        javaArgs.add("-cp");
        javaArgs.add(launcherClassPath);
        javaArgs.add(launcherClass);
        javaArgs.add("--server");
        javaArgs.add("127.0.0.1");
        javaArgs.add("--port");
        javaArgs.add(String.valueOf(serverPort));
        javaArgs.add("--gameDir");
        javaArgs.add(root.toAbsolutePath().toString());
        // Username MUST be passed regardless of legacyArgs — both the
        // RFG/FG4 GradleStart launcher AND the FG6 legacydev MainClient
        // accept --username (FG6's MainClient.getDefaultArguments seeds
        // it as null, so an unspecified --username yields a random
        // generated "Player###" name and breaks any test that needs to
        // resolve a specific known username via the server's PlayerList).
        // Multi-client tests rely on this to give each client a distinct
        // resolvable name. The --uuid is similarly seeded off the
        // username to keep offline-mode UUIDs deterministic per name.
        javaArgs.add("--username");
        javaArgs.add(clientUsername);
        javaArgs.add("--uuid");
        javaArgs.add(UUID.nameUUIDFromBytes(("OfflinePlayer:" + clientUsername)
                .getBytes(StandardCharsets.UTF_8)).toString().replace("-", ""));

        if (legacyArgs) {
            javaArgs.add("--assetsDir");
            javaArgs.add(assetsDir.toAbsolutePath().toString());
            javaArgs.add("--resourcePackDir");
            javaArgs.add(root.resolve("resourcepacks").toAbsolutePath().toString());
            javaArgs.add("--version");
            javaArgs.add("FML_DEV");
            javaArgs.add("--assetIndex");
            javaArgs.add("1.12.2");
            javaArgs.add("--accessToken");
            javaArgs.add("FML");
            javaArgs.add("--userProperties");
            javaArgs.add("{}");
            javaArgs.add("--profileProperties");
            javaArgs.add("{}");
            // --username + --uuid are now passed unconditionally above
            // (FG6's MainClient also honours them).
            javaArgs.add("--width");
            javaArgs.add("640");
            javaArgs.add("--height");
            javaArgs.add("480");
        }
        // FG6's mcp.client.Start prepends its own --version/--accessToken/--assetsDir/
        // --assetIndex/--userProperties defaults; only --server/--port/--gameDir
        // (above) need to be supplied externally.

        List<String> command = new ArrayList<>();
        command.add(javaBinary.toString());
        command.addAll(javaArgs);

        // Always spawn via ProcessBuilder + LoggedProcess so the client's
        // stdout/stderr is pumped into clientLogFile. The earlier native
        // CreateProcessW path (launchWindowsClient) gave process-group
        // isolation but discarded all client output — which makes any
        // early-startup crash (classpath, natives, launchwrapper) completely
        // undiagnosable. A test child dying with its parent is correct cleanup
        // anyway, so the native path is no longer worth its blind spot.
        //
        // Set -Dforge.test.client.nativeLaunch=true to opt back into the old
        // native path (no stdout capture).
        boolean nativeLaunch = WINDOWS
                && Boolean.parseBoolean(System.getProperty("forge.test.client.nativeLaunch", "false"));
        if (nativeLaunch) {
            try {
                return launchWindowsClient(root, javaBinary, javaArgs);
            } catch (IOException nativeLaunchFailure) {
                // fall through to the logged ProcessBuilder path
            }
        }

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(root.toFile());
        builder.redirectErrorStream(true);
        applyClientEnvOverrides(builder, e2e);
        Process process = builder.start();
        startWindowSuppressor(process, windowsProcessId(process));
        return new LoggedProcess(process, clientLogFile);
    }

    /**
     * Applies every {@code -Dforge.test.client.env.<NAME>=<value>} system
     * property as the environment variable {@code <NAME>} on the client
     * process. Used by FG6 build scripts to feed the client its own
     * {@code runClient} run-config (mainClass / tweakClass / asset paths)
     * instead of inheriting the server harness's environment.
     *
     * <p>A {@code JAVA_TOOL_OPTIONS} override is honoured here too — a FG6
     * build script that forwards the {@code runClient} {@code -D} flags packs
     * them into {@code forge.test.client.env.JAVA_TOOL_OPTIONS}, which then
     * cleanly replaces the inherited (server) {@code JAVA_TOOL_OPTIONS}.</p>
     */
    private static void applyClientEnvOverrides(ProcessBuilder builder, boolean e2e) {
        Map<String, String> childEnv = builder.environment();
        for (String name : System.getProperties().stringPropertyNames()) {
            if (name.startsWith(PROP_CLIENT_ENV_PREFIX)) {
                String envName = name.substring(PROP_CLIENT_ENV_PREFIX.length());
                if (e2e && !displayVariable(envName)) {
                    throw new IllegalStateException("REFUSED: an e2e client takes only the display's variables"
                            + " (DISPLAY, XAUTHORITY, LIBGL_ALWAYS_SOFTWARE) from " + PROP_CLIENT_ENV_PREFIX
                            + "*, and this JVM sets " + name + " -- an environment variable such as"
                            + " JAVA_TOOL_OPTIONS reaches the child's JVM before its gate exists");
                }
                if (!envName.isEmpty()) {
                    childEnv.put(envName, System.getProperty(name));
                }
            }
        }
    }

    /** The variables a client needs to find its display, the only ones an e2e client is handed. */
    private static boolean displayVariable(String name) {
        return "DISPLAY".equals(name) || "XAUTHORITY".equals(name) || "LIBGL_ALWAYS_SOFTWARE".equals(name);
    }

    /**
     * The launcher an e2e's client child runs, FIXED: RFG's {@code GradleStart}. See the server harness's
     * own: a launcher named by a property is one the test JVM could have pointed at a class of its own.
     */
    private static final String E2E_LAUNCHER = "GradleStart";

    /** Refuses an e2e launch while {@code property} names something other than the fixed {@code value}. */
    private static void refuseAnotherSetting(String property, String value) {
        String set = System.getProperty(property);
        if (set != null && !set.equals(value)) {
            throw new IllegalStateException("REFUSED: an e2e child launches with " + property + "=" + value
                    + ", fixed, and this JVM asks for " + set + " -- a launcher an e2e child runs is not a setting");
        }
    }

    private static ClientBot awaitClientBot(java.net.ServerSocket serverSocket,
                                            com.github.stannismod.forge.testing.server.TestClient walkServer)
            throws IOException {
        serverSocket.setSoTimeout((int) TimeUnit.MINUTES.toMillis(2));
        java.net.Socket socket = serverSocket.accept();
        return new ClientBot(socket, walkServer);
    }

    private static Path resolveJavaBinary() throws IOException {
        String javaHome = System.getProperty("java.home");
        if (javaHome == null || javaHome.trim().isEmpty()) {
            return Paths.get(WINDOWS ? "javaw.exe" : "java");
        }

        List<Path> candidates = new ArrayList<>();
        Path javaHomePath = Paths.get(javaHome);
        if (WINDOWS) {
            candidates.add(javaHomePath.resolve("bin").resolve("javaw.exe"));
            candidates.add(javaHomePath.resolve("bin").resolve("java.exe"));
            Path parent = javaHomePath.getParent();
            if (parent != null) {
                candidates.add(parent.resolve("bin").resolve("javaw.exe"));
                candidates.add(parent.resolve("bin").resolve("java.exe"));
            }
        } else {
            candidates.add(javaHomePath.resolve("bin").resolve("java"));
            Path parent = javaHomePath.getParent();
            if (parent != null) {
                candidates.add(parent.resolve("bin").resolve("java"));
            }
        }

        for (Path candidate : candidates) {
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
        }

        throw new IOException("Unable to locate Java launcher for java.home=" + javaHome + ", candidates=" + candidates);
    }

    private static Process launchWindowsClient(Path root, Path javaBinary, List<String> javaArgs) throws IOException {
        List<String> commandLineArgs = new ArrayList<>();
        commandLineArgs.add(javaBinary.toAbsolutePath().toString());
        commandLineArgs.addAll(javaArgs);

        STARTUPINFO startupInfo = new STARTUPINFO();
        startupInfo.cb = startupInfo.size();
        startupInfo.dwFlags = STARTF_USESHOWWINDOW;
        // STARTUPINFO.wShowWindow is consumed by the first ShowWindow(hwnd,
        // SW_SHOWDEFAULT) call in the child process. LWJGL2's Display.create()
        // ultimately issues SW_SHOWDEFAULT on the OpenGL window, so this also
        // controls how the Minecraft client appears (not just the JVM console).
        String startState = System.getProperty(PROP_WINDOW_START_STATE, "minimized")
                .toLowerCase(java.util.Locale.ROOT);
        startupInfo.wShowWindow = (short) ("normal".equals(startState)
                ? SW_SHOWNOACTIVATE
                : SW_SHOWMINNOACTIVE);

        PROCESS_INFORMATION processInformation = new PROCESS_INFORMATION();
        startupInfo.write();
        processInformation.write();
        Kernel32Native kernel32 = Kernel32Native.load();
        boolean created = kernel32.CreateProcessW(
                new WString(javaBinary.toAbsolutePath().toString()),
                new WString(buildCommandLine(commandLineArgs)),
                null,
                null,
                false,
                NORMAL_PRIORITY_CLASS | CREATE_NEW_PROCESS_GROUP,
                Pointer.NULL,
                new WString(root.toAbsolutePath().toString()),
                startupInfo,
                processInformation);

        if (!created) {
            throw new IOException("Failed to create client process at "
                    + javaBinary.toAbsolutePath()
                    + ", lastError="
                    + Native.getLastError());
        }

        processInformation.read();
        kernel32.CloseHandle(processInformation.hThread);
        NativeClientProcess nativeProcess =
                new NativeClientProcess(processInformation.hProcess, processInformation.dwProcessId);
        startWindowSuppressor(nativeProcess, processInformation.dwProcessId);
        return nativeProcess;
    }

    private static String buildCommandLine(List<String> javaArgs) {
        StringBuilder commandLine = new StringBuilder();
        for (int i = 0; i < javaArgs.size(); i++) {
            String arg = javaArgs.get(i);
            if (i > 0) {
                commandLine.append(' ');
            }
            commandLine.append(quoteForCommandLine(arg));
        }
        return commandLine.toString();
    }

    private static String quoteForCommandLine(String value) {
        if (value == null || value.isEmpty()) {
            return "\"\"";
        }
        if (value.indexOf(' ') < 0 && value.indexOf('\t') < 0 && value.indexOf('"') < 0) {
            return value;
        }
        StringBuilder builder = new StringBuilder();
        builder.append('"');
        int backslashes = 0;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\\') {
                backslashes++;
                continue;
            }
            if (c == '"') {
                for (int j = 0; j < backslashes * 2 + 1; j++) {
                    builder.append('\\');
                }
                builder.append('"');
                backslashes = 0;
                continue;
            }
            for (int j = 0; j < backslashes; j++) {
                builder.append('\\');
            }
            backslashes = 0;
            builder.append(c);
        }
        for (int j = 0; j < backslashes; j++) {
            builder.append('\\');
        }
        builder.append('"');
        return builder.toString();
    }

    private static void bootstrapClientFiles(Path root, boolean framebufferAtLaunch) throws IOException {
        // Conservative GL settings — the test client only needs to reach the
        // in-world handshake, never to render anything pretty. Aggressive GL
        // features (VBOs, fancy graphics) are the usual trigger for
        // EXCEPTION_ACCESS_VIOLATION crashes inside flaky vendor GL drivers
        // (notably Intel integrated GPUs running legacy MC 1.12 OpenGL).
        List<String> options = new ArrayList<>();
        options.add("pauseOnLostFocus:false");
        // The framebuffer object stays OFF here, as the other GL features do, unless the caller asked
        // for it at launch (start(..., framebufferAtLaunch) — the overload a pixel-measuring test uses)
        // or -Dforge.test.client.fbo=true turned it on for every client. A runtime
        // ClientBot.setFramebuffer is NOT equivalent: it recreates the framebuffer after the world pass
        // is bound, so captures come back as its own white clear colour.
        options.add("fboEnable:" + framebufferAtLaunch);
        options.add("useVbo:false");
        options.add("renderDistance:2");
        options.add("fancyGraphics:false");
        options.add("ao:0");
        options.add("enableVsync:false");
        options.add("maxFps:30");
        options.add("particles:2");
        options.add("mipmapLevels:0");
        // Window size, GUI scale and language, when the caller pinned them. These are vanilla
        // options.txt keys: overrideWidth/overrideHeight beat the command-line --width/--height
        // inside Minecraft.init, guiScale fixes the ScaledResolution factor, lang selects the
        // locale from launch. Unset properties add nothing, so a default run's options.txt is
        // byte-identical to what it was before these existed.
        Integer winW = Integer.getInteger("forge.test.client.windowWidth");
        Integer winH = Integer.getInteger("forge.test.client.windowHeight");
        Integer guiScale = Integer.getInteger("forge.test.client.guiScale");
        String lang = System.getProperty("forge.test.client.lang");
        if (winW != null && winW > 0) {
            options.add("overrideWidth:" + winW);
        }
        if (winH != null && winH > 0) {
            options.add("overrideHeight:" + winH);
        }
        if (guiScale != null && guiScale > 0) {
            options.add("guiScale:" + guiScale);
        }
        if (lang != null && !lang.isEmpty()) {
            options.add("lang:" + lang);
        }
        Files.write(root.resolve("options.txt"), options, StandardCharsets.UTF_8);

        // Disable FML's splash-screen progress window. Two reasons:
        //   1. SplashProgress.<clinit> → createResourcePack NPEs during
        //      Minecraft.init() in stripped-down test runtimes (the resource
        //      pack discovery path assumes a fully-populated mods/ layout that
        //      a harness game dir doesn't have) — a hard crash before the
        //      client ever reaches the title screen.
        //   2. The splash window spins up its own GL context on a second
        //      thread, doubling the surface area for vendor-driver crashes.
        // The test client never needs the splash; turning it off is strictly
        // an improvement.
        Path configDir = root.resolve("config");
        Files.createDirectories(configDir);
        List<String> splash = new ArrayList<>();
        splash.add("enabled=false");
        Files.write(configDir.resolve("splash.properties"), splash, StandardCharsets.UTF_8);
    }

    /**
     * The stable post-mortem location of the last client log — inside THIS checkout and one file
     * per test JVM. See {@link com.github.stannismod.forge.testing.PostMortemLogs} for why both
     * halves of that are load-bearing.
     */
    private static Path preservedLogPath() {
        return com.github.stannismod.forge.testing.PostMortemLogs.client();
    }

    /** Bind an ephemeral control port and KEEP the socket - the bound port is read off it, so
     *  there is no reserve-then-rebind window for another process to steal the port. */
    private static java.net.ServerSocket openControlSocket() throws IOException {
        java.net.ServerSocket socket = new java.net.ServerSocket();
        socket.setReuseAddress(true);
        socket.bind(new java.net.InetSocketAddress("127.0.0.1", 0));
        return socket;
    }

    private static Path gradleUserHome() {
        String env = System.getenv("GRADLE_USER_HOME");
        if (env != null && !env.trim().isEmpty()) {
            return Paths.get(env.trim());
        }
        return Paths.get(System.getProperty("user.home"), ".gradle");
    }

    /**
     * The OpenAL shared libraries LWJGL 2 looks for, by the exact names hardcoded in
     * {@code org.lwjgl.openal.AL}. There is no property that turns its audio backend off, so the
     * only way to keep a harness client away from the sound device is to hand it a library path
     * that does not contain these.
     *
     * <p>A constant: an unmodifiable set.</p>
     */
    private static final java.util.Set<String> OPENAL_LIBRARY_NAMES =
            java.util.Collections.unmodifiableSet(new java.util.HashSet<>(Arrays.asList(
                    "openal64.dll", "openal32.dll",
                    "libopenal64.so", "libopenal.so", "libopenal.so.0",
                    "openal.dylib")));

    /**
     * A private copy of the LWJGL natives directory with the OpenAL libraries left out, so this
     * client never opens the machine's audio device.
     *
     * <p><b>Why a harness client must be silent.</b> A test client has nothing to hear — nobody is
     * listening to an off-screen child, and what a test CAN observe about sound is the play request
     * reaching the sound manager, which survives this (see below). What holding the device DOES buy
     * is making the machine's audio a shared resource between however many forks are running and
     * whatever the developer is doing at the same time. That is not merely
     * untidy — LWJGL 2.9.4 ships an OpenAL from 2015 whose own {@code AL} class carries the line
     * "Only one OpenAL context may be instantiated at any one time", and a second client opening
     * the same default device can take an {@code EXCEPTION_ACCESS_VIOLATION} inside
     * {@code OpenAL64.dll} rather than a catchable error. A JVM that dies in native code takes the
     * whole run with it, and the crash names a DLL rather than anything in this tree, so the cost
     * lands on whoever has to work out why an unrelated client aborted.</p>
     *
     * <p><b>Why the directory is copied rather than filtered in place.</b> The natives are the
     * build's shared, pre-extracted set — the interactive {@code runClient} loads the same files
     * and is entitled to its sound. Only this child's library path is narrowed.</p>
     *
     * <p><b>Why it lives beside the natives it mirrors and not under the client's temp root.</b>
     * Windows locks a mapped DLL for as long as the loader holds it, and the client's root is
     * DELETED at {@code close()} — a natives copy in there makes every client teardown race the
     * child's unmapping and throw {@code AccessDeniedException} out of {@code @After}, which reads
     * as a failed test whose assertions all passed. The copy is therefore content-addressed and
     * shared: one directory per distinct natives set, built once and reused by every fork and every
     * later run, never deleted while a client might still hold it.</p>
     *
     * <p><b>What the client does instead, measured.</b> LWJGL locates its libraries through
     * {@code org.lwjgl.librarypath}, {@code java.library.path}, {@code user.dir} and the
     * classloader; with none of them holding an OpenAL binary it tries each candidate, fails every
     * one with "Could not load OpenAL library (126)", and {@code AL.create} throws a plain
     * {@code LWJGLException}. The sound layer then falls through to a no-output backend and the
     * sound engine still comes up — so {@code SoundManager.loaded} is TRUE and
     * {@code PlaySoundEvent} still fires for every play request. That is what keeps the sound
     * coverage honest rather than silently retiring it: the one e2e that observes a server-played
     * sound reaching the client passes unchanged, because what it asserts is the hand-off, not
     * audibility. The only thing lost is output nobody was listening to.</p>
     */
    private static Path soundlessNativesDir(Path source) throws IOException {
        Path target = Paths.get(System.getProperty("java.io.tmpdir"),
                "forge-test-natives-nosound-" + nativesFingerprint(source));
        if (Files.isDirectory(target)) {
            try (java.util.stream.Stream<Path> entries = Files.walk(source)) {
                for (Path entry : (Iterable<Path>) entries::iterator) {
                    if (!Files.isRegularFile(entry)
                            || OPENAL_LIBRARY_NAMES.contains(entry.getFileName().toString().toLowerCase(java.util.Locale.ROOT))) continue;
                    Path cached = target.resolve(source.relativize(entry));
                    if (!Files.isRegularFile(cached) || Files.size(cached) != Files.size(entry)) {
                        throw new IOException("Incomplete native-library cache: " + cached
                                + "; remove the incomplete cache directory before starting clients: " + target);
                    }
                }
            }
            return target;
        }
        // Build somewhere private and PUBLISH by rename, so a fork that finds the target present
        // finds it complete. Two forks racing here is the normal case, not an edge one.
        Path staging = Files.createTempDirectory("forge-test-natives-staging-");
        copyWithoutOpenAl(source, staging);
        try {
            Files.move(staging, target);
        } catch (IOException lostTheRace) {
            deleteRecursively(staging);
        }
        if (!Files.isDirectory(target)) {
            throw new IOException("Could not publish a sound-free natives directory at " + target
                    + " (mirroring " + source + ")");
        }
        return target;
    }

    private static void copyWithoutOpenAl(Path source, Path target) throws IOException {
        try (java.util.stream.Stream<Path> stream = Files.walk(source)) {
            for (Path entry : (Iterable<Path>) stream::iterator) {
                if (!Files.isRegularFile(entry)) {
                    continue;
                }
                String name = entry.getFileName().toString();
                if (OPENAL_LIBRARY_NAMES.contains(name.toLowerCase(java.util.Locale.ROOT))) {
                    continue;
                }
                Path destination = target.resolve(source.relativize(entry).toString());
                Path parent = destination.getParent();
                if (parent != null) {
                    Files.createDirectories(parent);
                }
                Files.copy(entry, destination, StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    /**
     * Identifies the natives SET, not the directory holding it: the source path plus every file's
     * name and size. A Minecraft or LWJGL bump re-extracts different natives into the same path, and
     * a mirror keyed on the path alone would keep serving the previous set forever.
     */
    private static String nativesFingerprint(Path source) throws IOException {
        StringBuilder material = new StringBuilder(source.toAbsolutePath().toString());
        try (java.util.stream.Stream<Path> stream = Files.walk(source)) {
            List<Path> files = new ArrayList<>();
            for (Path entry : (Iterable<Path>) stream::iterator) {
                if (Files.isRegularFile(entry)) {
                    files.add(entry);
                }
            }
            files.sort(java.util.Comparator.comparing(Path::toString));
            for (Path file : files) {
                material.append('|').append(source.relativize(file))
                        .append(':').append(Files.size(file));
            }
        }
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-1")
                    .digest(material.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 8; i++) {
                hex.append(String.format("%02x", digest[i]));
            }
            return hex.toString();
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IOException("SHA-1 unavailable", impossible);
        }
    }

    private static Path resolveNativesDir() throws IOException {
        List<Path> candidates = new ArrayList<>();

        // 1. Explicit override — highest priority. Any project can point this
        //    at the exact directory holding lwjgl64.dll.
        String override = System.getProperty(PROP_NATIVES_DIR);
        if (override != null && !override.trim().isEmpty()) {
            candidates.add(Paths.get(override.trim()));
        }

        // 2. Project-relative auto-scan. The test JVM's working directory is the
        //    consuming project's root (Gradle's default for Test tasks), so we
        //    can find the natives the build plugin extracted without any config:
        //      - ForgeGradle 6 extracts to  <project>/build/natives
        //      - RetroFuturaGradle extracts to <project>/run/natives/lwjgl2
        //      - older FG layouts sometimes used <project>/natives
        Path projectDir = Paths.get(System.getProperty("user.dir", "."));
        candidates.add(projectDir.resolve("build").resolve("natives"));
        candidates.add(projectDir.resolve("run").resolve("natives").resolve("lwjgl2"));
        candidates.add(projectDir.resolve("natives"));

        // 3. RFG / FG4 shared-cache layout fallback.
        candidates.add(gradleUserHome().resolve("caches").resolve("minecraft").resolve("net").resolve("minecraft").resolve("natives").resolve("1.12.2"));
        candidates.add(Paths.get(System.getProperty("user.home"), ".gradle").resolve("caches").resolve("minecraft").resolve("net").resolve("minecraft").resolve("natives").resolve("1.12.2"));

        String[] markers = {
                "lwjgl64.dll", "lwjgl.dll",
                "liblwjgl64.so", "liblwjgl.so",
                "liblwjgl.dylib"
        };
        for (Path candidate : candidates) {
            for (String marker : markers) {
                if (Files.isRegularFile(candidate.resolve(marker))) {
                    return candidate;
                }
            }
        }

        throw new IOException("Unable to locate LWJGL natives directory. Checked "
                + candidates + ". Set -D" + PROP_NATIVES_DIR
                + "=<dir-containing-lwjgl64.dll> to point the harness at it explicitly.");
    }

    private static Path findCachedJar(String fileName) throws IOException {
        Path cacheRoot = gradleUserHome().resolve("caches").resolve("modules-2").resolve("files-2.1");
        try (java.util.stream.Stream<Path> stream = Files.walk(cacheRoot)) {
            return stream
                    .filter(path -> Files.isRegularFile(path) && fileName.equals(path.getFileName().toString()))
                    .findFirst()
                    .orElseThrow(() -> new IOException("Missing cached jar: " + fileName + " under " + cacheRoot));
        }
    }

    private static String buildLauncherClassPath(String currentClassPath, Path libDir) throws IOException {
        List<String> entries = new ArrayList<>();
        String[] split = currentClassPath.split(java.io.File.pathSeparator);
        for (String rawEntry : split) {
            if (rawEntry == null || rawEntry.trim().isEmpty()) {
                continue;
            }

            Path entryPath = Paths.get(rawEntry);
            if (Files.isDirectory(entryPath)) {
                entries.add(entryPath.toAbsolutePath().toString());
                continue;
            }

            // Each jar is named in the test JVM's own order, never as a `dir/*` wildcard: the order a
            // wildcard expands in is unspecified (alphabetical on NTFS), and two jars that carry the
            // same class resolve to whichever comes first. Measured 2026-10-28 with MixinBooter 11:
            // asm-debug-all-5.2 sorted ahead of asm-tree-9.8, the child loaded ASM 5's ClassNode, and
            // Mixin died at startup on `NoSuchFieldError: nestHostClass`.
            if (rawEntry.endsWith(".jar")) {
                Path target = libDir.resolve(entryPath.getFileName());
                Files.copy(entryPath, target, StandardCopyOption.REPLACE_EXISTING);
                entries.add(target.toAbsolutePath().toString());
                continue;
            }

            entries.add(entryPath.toAbsolutePath().toString());
        }

        entries.add(copyCachedJar(libDir, "lwjgl-2.9.4-nightly-20150209.jar"));
        entries.add(copyCachedJar(libDir, "lwjgl_util-2.9.4-nightly-20150209.jar"));
        entries.add(copyCachedJar(libDir, "jinput-2.0.5.jar"));
        entries.add(copyCachedJar(libDir, "librarylwjglopenal-20100824.jar"));
        entries.add(copyCachedJar(libDir, "lwjgl-platform-2.9.4-nightly-20150209-natives-windows.jar"));
        entries.add(copyCachedJar(libDir, "jinput-platform-2.0.5-natives-windows.jar"));

        return String.join(java.io.File.pathSeparator, entries);
    }

    private static String copyCachedJar(Path libDir, String fileName) throws IOException {
        Path source = findCachedJar(fileName);
        Path target = libDir.resolve(source.getFileName());
        Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
        return target.toAbsolutePath().toString();
    }

    private static void deleteRecursively(Path root) throws IOException {
        if (root == null || !Files.exists(root)) {
            return;
        }
        Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.deleteIfExists(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                Files.deleteIfExists(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static String tailFile(Path file) {
        if (file == null || !Files.isRegularFile(file)) {
            return "";
        }
        try {
            // DECODED LENIENTLY, and that is the whole point of this line. `readAllLines` with a
            // strict UTF-8 decoder throws MalformedInputException — an IOException — on the first
            // byte a Minecraft log happens to carry in another encoding, and the catch below then
            // returns "". Measured 2026-09-22: two consecutive full client legs reported
            // "Failed to start real client harness … Recent client log:" with NOTHING after it,
            // 108 and 112 times, while the cause sat in the file this method had just failed to
            // read. Building a String from the bytes cannot throw: malformed input becomes U+FFFD
            // and the rest of the line survives, which is all a diagnostic needs.
            List<String> lines = java.util.Arrays.asList(
                    new String(Files.readAllBytes(file), StandardCharsets.UTF_8).split("\\R", -1));
            if (lines.isEmpty()) {
                return "";
            }
            // Grab a generous window — a full MC crash report (Description +
            // exception + stacktrace + System Details) easily exceeds 40 lines,
            // and the actionable part (the exception header) sits near the top.
            int from = Math.max(0, lines.size() - 300);
            StringBuilder builder = new StringBuilder();
            for (int i = from; i < lines.size(); i++) {
                if (i > from) {
                    builder.append(System.lineSeparator());
                }
                builder.append(lines.get(i));
            }
            return builder.toString();
        } catch (IOException unreadable) {
            // NOT silent. An empty tail and an unreadable one look identical to a reader, and the
            // second one sent two full-tier investigations looking in the wrong place.
            return "<the client log at " + file + " could not be read: " + unreadable + ">";
        }
    }

    /** The child PID of a {@code java.lang.ProcessImpl} (Windows), or -1 when unresolvable. */
    private static int windowsProcessId(Process process) {
        try {
            java.lang.reflect.Field handleField = process.getClass().getDeclaredField("handle");
            handleField.setAccessible(true);
            long handle = handleField.getLong(process);
            return Kernel32Native.load().GetProcessId(new Pointer(handle));
        } catch (Throwable t) {
            return -1;
        }
    }

    /**
     * Suppresses the client's game window from OUTSIDE the child JVM, for the child's whole
     * lifetime. The in-child minimize ({@code ForgeTestClientBootstrap.applyInitialWindowState})
     * fires only on the FIRST client tick — after the entire FML boot — so the splash/mod-load
     * window (~40-60 s per client) used to sit mid-screen stealing focus; under a parallel gate
     * that is a constant window parade. This watcher knows the child PID before its window can
     * exist, polls for visible top-level windows of that PID, and moves each OFF-SCREEN the
     * moment it appears (worst case one poll interval of visibility).
     *
     * <p>Off-screen, NOT minimized, is the deliberate default: an iconic (minimized) client is a
     * DIFFERENT GL regime — measured 2026-07-20, the powered-entry e2e goes red ~3/4 runs with the
     * window iconic and stays green with it merely off-screen or visible (the ship's drive
     * under-thrusts; kin of the load-tail thrust duty-cycle family). An off-screen window renders
     * exactly like an on-screen one, so the desktop stays clean without perturbing the subject.
     * {@code minimized} remains available for explicitly studying that regime; {@code normal}
     * disables suppression. Windows-only; silent best-effort — never breaks a test run.</p>
     *
     * <p>Each suppression prints one {@code [forge-test] suppressed client window} line to the
     * test JVM's stdout — the instrumental proof the watcher fired, so a verification run can
     * assert the suppressed leg (line present, no visible window) and the {@code normal} control
     * leg (line absent, window visible) instead of trusting an eyeball.</p>
     */
    private static void startWindowSuppressor(final Process process, final int pid) {
        if (!WINDOWS || pid <= 0) {
            return;
        }
        String startState = System.getProperty(PROP_WINDOW_START_STATE, "offscreen")
                .toLowerCase(java.util.Locale.ROOT);
        if ("normal".equals(startState)) {
            return;
        }
        final boolean iconify = "minimized".equals(startState);
        final int SW_FORCEMINIMIZE = 11;
        final int SWP_FLAGS = 0x0001 | 0x0004 | 0x0010; // NOSIZE | NOZORDER | NOACTIVATE
        Thread watcher = new Thread(new Runnable() {
            @Override
            public void run() {
                final User32Native user32;
                try {
                    user32 = User32Native.load();
                } catch (Throwable unavailable) {
                    return; // Best-effort, like every call below: no user32, no suppression.
                }
                final IntByReference windowPid = new IntByReference();
                // Off-screen moves are once-per-window (a moved window stays moved); track by hwnd.
                final java.util.Set<Long> moved = new java.util.HashSet<Long>();
                final WndEnumProc suppressor = new WndEnumProc() {
                    @Override
                    public boolean callback(Pointer hWnd, Pointer lParam) {
                        windowPid.setValue(0);
                        user32.GetWindowThreadProcessId(hWnd, windowPid);
                        if (windowPid.getValue() != pid
                                || !user32.IsWindowVisible(hWnd)) {
                            return true;
                        }
                        if (iconify) {
                            if (!user32.IsIconic(hWnd)) {
                                user32.SetWindowPos(hWnd, Pointer.NULL,
                                        -32000, -32000, 0, 0, SWP_FLAGS);
                                user32.ShowWindow(hWnd, SW_FORCEMINIMIZE);
                                System.out.println("[forge-test] suppressed client window pid="
                                        + pid + " mode=minimized");
                            }
                        } else if (moved.add(Pointer.nativeValue(hWnd))) {
                            user32.SetWindowPos(hWnd, Pointer.NULL,
                                    -32000, -32000, 0, 0, SWP_FLAGS);
                            System.out.println("[forge-test] suppressed client window pid="
                                    + pid + " mode=offscreen");
                        }
                        return true;
                    }
                };
                while (process.isAlive()) {
                    try {
                        user32.EnumWindows(suppressor, Pointer.NULL);
                    } catch (Throwable ignored) {
                        // Best-effort — a JNA hiccup must never fail the run.
                    }
                    try {
                        Thread.sleep(150L);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
            }
        }, "client-window-suppressor-" + pid);
        watcher.setDaemon(true);
        watcher.start();
    }

    private static void shutdownProcess(Process process) {
        if (process == null) {
            return;
        }
        try {
            // Allow a quitting client to close addon resources before forcing termination.
            if (!process.waitFor(30, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                process.waitFor(30, TimeUnit.SECONDS);
            }
        } catch (InterruptedException interruptedException) {
            Thread.currentThread().interrupt();
        } finally {
            if (process instanceof NativeClientProcess) {
                ((NativeClientProcess) process).closeHandle();
            }
        }
    }

    private static final class NativeClientProcess extends Process {
        private final Pointer processHandle;
        private final int processId;
        private final Kernel32Native kernel32 = Kernel32Native.load();

        private NativeClientProcess(Pointer processHandle, int processId) {
            this.processHandle = processHandle;
            this.processId = processId;
        }

        @Override
        public OutputStream getOutputStream() {
            return new OutputStream() {
                @Override
                public void write(int b) {
                    // No stdin pipe.
                }
            };
        }

        @Override
        public InputStream getInputStream() {
            return new ByteArrayInputStream(new byte[0]);
        }

        @Override
        public InputStream getErrorStream() {
            return new ByteArrayInputStream(new byte[0]);
        }

        @Override
        public int waitFor() throws InterruptedException {
            int waitResult = kernel32.WaitForSingleObject(processHandle, -1);
            if (waitResult == WAIT_FAILED) {
                throw new IllegalStateException("WaitForSingleObject failed for client process " + processId);
            }
            return exitValue();
        }

        @Override
        public boolean waitFor(long timeout, TimeUnit unit) throws InterruptedException {
            long timeoutMillis = unit.toMillis(timeout);
            int waitResult = kernel32.WaitForSingleObject(processHandle, (int) Math.min(Integer.MAX_VALUE, timeoutMillis));
            if (waitResult == WAIT_FAILED) {
                throw new IllegalStateException("WaitForSingleObject failed for client process " + processId);
            }
            return waitResult != WAIT_TIMEOUT;
        }

        @Override
        public int exitValue() {
            IntByReference code = new IntByReference();
            if (!kernel32.GetExitCodeProcess(processHandle, code)) {
                throw new IllegalThreadStateException("Unable to query exit code for client process " + processId);
            }
            int value = code.getValue();
            if (value == STILL_ACTIVE) {
                throw new IllegalThreadStateException("Client process " + processId + " is still running");
            }
            return value;
        }

        @Override
        public void destroy() {
            kernel32.TerminateProcess(processHandle, 1);
        }

        @Override
        public Process destroyForcibly() {
            destroy();
            return this;
        }

        @Override
        public boolean isAlive() {
            return kernel32.WaitForSingleObject(processHandle, 0) == WAIT_TIMEOUT;
        }

        private void closeHandle() {
            kernel32.CloseHandle(processHandle);
        }
    }

    private interface Kernel32Native extends Library {
        /**
         * A proxy onto the OS library for the one caller that asked. Not held in a static: a JNA
         * proxy carries a mutable function cache and a disposable native library handle, so it is
         * not an immutable value. JNA caches the loaded library itself.
         */
        static Kernel32Native load() {
            return Native.loadLibrary("kernel32", Kernel32Native.class);
        }

        boolean CreateProcessW(WString lpApplicationName,
                               WString lpCommandLine,
                               Pointer lpProcessAttributes,
                               Pointer lpThreadAttributes,
                               boolean bInheritHandles,
                               int dwCreationFlags,
                               Pointer lpEnvironment,
                               WString lpCurrentDirectory,
                               STARTUPINFO lpStartupInfo,
                               PROCESS_INFORMATION lpProcessInformation);

        int WaitForSingleObject(Pointer hHandle, int dwMilliseconds);

        boolean GetExitCodeProcess(Pointer hProcess, IntByReference lpExitCode);

        boolean TerminateProcess(Pointer hProcess, int uExitCode);

        boolean CloseHandle(Pointer hObject);

        int GetProcessId(Pointer hProcess);
    }

    /** {@code EnumWindows} callback — JNA requires the single method be named {@code callback}. */
    private interface WndEnumProc extends Callback {
        boolean callback(Pointer hWnd, Pointer lParam);
    }

    private interface User32Native extends Library {
        /** A proxy onto the OS library for the one caller that asked; see {@link Kernel32Native#load}. */
        static User32Native load() {
            return Native.loadLibrary("user32", User32Native.class);
        }

        boolean EnumWindows(WndEnumProc lpEnumFunc, Pointer lParam);

        int GetWindowThreadProcessId(Pointer hWnd, IntByReference lpdwProcessId);

        boolean IsWindowVisible(Pointer hWnd);

        boolean IsIconic(Pointer hWnd);

        boolean ShowWindow(Pointer hWnd, int nCmdShow);

        boolean SetWindowPos(Pointer hWnd, Pointer hWndInsertAfter, int x, int y,
                             int cx, int cy, int uFlags);
    }

    public static final class STARTUPINFO extends Structure {
        public int cb;
        public String lpReserved;
        public String lpDesktop;
        public String lpTitle;
        public int dwX;
        public int dwY;
        public int dwXSize;
        public int dwYSize;
        public int dwXCountChars;
        public int dwYCountChars;
        public int dwFillAttribute;
        public int dwFlags;
        public short wShowWindow;
        public short cbReserved2;
        public Pointer lpReserved2;
        public Pointer hStdInput;
        public Pointer hStdOutput;
        public Pointer hStdError;

        @Override
        protected List<String> getFieldOrder() {
            return java.util.Arrays.asList(
                    "cb",
                    "lpReserved",
                    "lpDesktop",
                    "lpTitle",
                    "dwX",
                    "dwY",
                    "dwXSize",
                    "dwYSize",
                    "dwXCountChars",
                    "dwYCountChars",
                    "dwFillAttribute",
                    "dwFlags",
                    "wShowWindow",
                    "cbReserved2",
                    "lpReserved2",
                    "hStdInput",
                    "hStdOutput",
                    "hStdError");
        }
    }

    public static final class PROCESS_INFORMATION extends Structure {
        public Pointer hProcess;
        public Pointer hThread;
        public int dwProcessId;
        public int dwThreadId;

        @Override
        protected List<String> getFieldOrder() {
            return java.util.Arrays.asList(
                    "hProcess",
                    "hThread",
                    "dwProcessId",
                    "dwThreadId");
        }
    }

    private static final class LoggedProcess extends Process {
        private final Process delegate;
        private final Thread stdoutPump;
        private final Thread stderrPump;

        private LoggedProcess(Process delegate, Path logFile) throws IOException {
            this.delegate = delegate;
            this.stdoutPump = pump(delegate.getInputStream(), logFile);
            this.stderrPump = pump(delegate.getErrorStream(), logFile);
        }

        @Override
        public OutputStream getOutputStream() {
            return delegate.getOutputStream();
        }

        @Override
        public InputStream getInputStream() {
            return delegate.getInputStream();
        }

        @Override
        public InputStream getErrorStream() {
            return delegate.getErrorStream();
        }

        @Override
        public int waitFor() throws InterruptedException {
            int code = delegate.waitFor();
            joinPump(stdoutPump);
            joinPump(stderrPump);
            return code;
        }

        @Override
        public boolean waitFor(long timeout, TimeUnit unit) throws InterruptedException {
            boolean finished = delegate.waitFor(timeout, unit);
            if (finished) {
                joinPump(stdoutPump);
                joinPump(stderrPump);
            }
            return finished;
        }

        @Override
        public int exitValue() {
            return delegate.exitValue();
        }

        @Override
        public void destroy() {
            delegate.destroy();
        }

        @Override
        public Process destroyForcibly() {
            delegate.destroyForcibly();
            return this;
        }

        @Override
        public boolean isAlive() {
            return delegate.isAlive();
        }

        /**
         * Substrings of a child line that mean "this JVM is already broken, and every failure you
         * are about to read is a consequence rather than a cause".
         *
         * <p>A mixin that cannot be applied is FATAL and names itself — but only in the CHILD's log,
         * which is a FILE nobody opens while reading a red gate. Measured 2026-08-21: an injection
         * whose callback took {@code CallbackInfo} where the boolean-returning target required
         * {@code CallbackInfoReturnable} made {@code KeyBindings} fail to load, crashed the client at
         * postInit, and reported itself as "Failed to start real client harness" across THIRTY test
         * classes. The message naming the exact fix was on disk the whole time.</p>
         *
         * <p>A constant: an unmodifiable list of strings over a backing list nothing else references.</p>
         */
        private static final java.util.List<String> FATAL_MARKERS = java.util.Collections.unmodifiableList(
                java.util.Arrays.asList(
                        "Critical injection failure",
                        "InvalidMixinException",
                        "InvalidInjectionException",
                        "Mixin apply for mod",
                        "MixinTransformerError"));

        private static Thread pump(InputStream input, Path logFile) throws IOException {
            Thread thread = new Thread(() -> {
                try (InputStream in = input;
                     OutputStream out = Files.newOutputStream(logFile, StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
                    byte[] buffer = new byte[4096];
                    int read;
                    StringBuilder pending = new StringBuilder();
                    while ((read = in.read(buffer)) >= 0) {
                        out.write(buffer, 0, read);
                        out.flush();
                        // Same bytes, scanned for a cause worth interrupting the reader with. Line
                        // assembly is done here rather than with a reader so the FILE still receives
                        // the stream verbatim, byte for byte.
                        pending.append(new String(buffer, 0, read, StandardCharsets.UTF_8));
                        int nl;
                        while ((nl = pending.indexOf("\n")) >= 0) {
                            echoIfFatal(pending.substring(0, nl));
                            pending.delete(0, nl + 1);
                        }
                    }
                } catch (IOException ignored) {
                    // Best effort logging only.
                }
            }, "forge-client-log-pump");
            thread.setDaemon(true);
            thread.start();
            return thread;
        }

        /** Put a child-side fatal on the TEST runner's own stdout, where a failure report sees it. */
        private static void echoIfFatal(String line) {
            for (String marker : FATAL_MARKERS) {
                if (line.contains(marker)) {
                    System.out.println("[forge-test] CLIENT CHILD FATAL — every later failure in this"
                            + " run is probably a consequence of this: " + line.trim());
                    return;
                }
            }
        }

        private static void joinPump(Thread thread) throws InterruptedException {
            if (thread != null) {
                thread.join(TimeUnit.SECONDS.toMillis(5));
            }
        }
    }
}

