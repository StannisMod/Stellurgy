package dev.stannismod.stellurgy.test.client;

import com.github.stannismod.forge.testing.client.ClientBot;
import com.github.stannismod.forge.testing.junit.*;
import com.github.stannismod.forge.testing.server.RealDedicatedServerHarness;
import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.test.*;
import dev.stannismod.stellurgy.test.contract.Wait;
import org.junit.Assume;
import org.junit.Before;
import org.junit.FixMethodOrder;
import org.junit.Rule;
import org.junit.rules.TestName;
import org.junit.rules.TestRule;
import org.junit.rules.TestWatcher;
import org.junit.runner.Description;
import org.junit.runner.RunWith;
import org.junit.runners.MethodSorters;

import java.util.Locale;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Class-scoped client-harness base: ONE server JVM and ONE client JVM for every {@code @Test} in
 * the subclass, instead of one pair per method.
 *
 * <h2>Why</h2>
 *
 * <p>Measured on the maintainer's box, 2026-08-06, from the result XML:
 * {@code ModCountParityE2ETest} — whose entire body is one {@code report_mods} call — takes
 * <b>119.2 s</b>, and {@code OreScannerRightClickClientE2ETest}'s two methods take 120.1 s and
 * 101.8 s and print <b>two distinct client pids</b>. A four-scenario run on ONE shared harness
 * costs <b>73.8 s of boot plus 2.1-3.7 s per scenario</b>. Boot is 25-35x the scenario, and better
 * than 95 % of this tier's wall clock. {@code build.gradle}'s {@code forkEvery 1L} then makes the
 * whole tier's floor equal to its LONGEST class, so the 27-method {@code FreeFlightModeTest}
 * pins it at ~35 min in one fork while the other seven idle.</p>
 *
 * <h2>What a subclass owes</h2>
 *
 * <ol>
 *   <li><b>{@code @FixMethodOrder(MethodSorters.NAME_ASCENDING)} on the concrete class.</b> JUnit's
 *       annotation is NOT {@code @Inherited} (checked: it carries only {@code @Retention} and
 *       {@code @Target}), so this base cannot supply it — and without it "the methods are
 *       independent" is a belief rather than a property. {@link #enforceDeterministicOrder} fails
 *       loudly rather than letting a subclass run in an undefined order.</li>
 *   <li><b>Stay inside {@link #plot()}.</b> Each scenario is handed its own 64-block patch, never
 *       recycled. A scenario that asks a GLOBAL question ({@code stellurgytest station list}) must
 *       narrow the answer with {@link Plot#contains}. Crafts are never asked about globally: a
 *       scenario holds the id of every craft it built and disposes of each by that id before it
 *       ends, and the scope fails a scenario that leaves one ({@code CraftCensus}).</li>
 *   <li><b>Declare the phase</b> as it goes, through {@link #scenario()} — that is what lets a
 *       failure name the broken system without anyone opening this file.</li>
 *   <li><b>No un-restored global mutation.</b> Atmosphere density and weather are shareable only if
 *       every scenario SETS what it needs and MEASURES that the set took; a scenario that assumes a
 *       global instead belongs on the per-method {@link AbstractOwnBootClientTest}. ({@code vs
 *       permaload} used to be on this list and is not any more: a test server holds its ships
 *       loaded from the moment the probes register, so it is a property of the server rather than
 *       something each scenario sets — and the three whose subject IS an unloaded ship turn it off
 *       for themselves.)</li>
 *   <li><b>Declare a config, do not write one.</b> A value the server reads at START goes through
 *       {@link #seedGameDirectory}, which merges the class's keys into one file before boot; a value
 *       read at every use is flipped per scenario through {@code stellurgytest config set} and restored in
 *       the family reset. "This class writes its own {@code stellurgy.cfg}" stopped being a
 *       reason to leave this base on 2026-08-23 — what could not be merged was the whole-FILE write,
 *       never the settings, and the four classes that carried that justification turned out to want
 *       one key, the same number twice, and a flag already on the runtime whitelist.</li>
 * </ol>
 *
 * <p><b>Still not shareable: a server RESTART.</b> The pair is owned by this class and a scenario
 * that stops the server takes every later scenario with it — and the restart is the SUBJECT of the
 * classes that do it, so there is nothing to amortise anyway.</p>
 *
 * <h2>The reset, and why it is asserted rather than trusted</h2>
 *
 * <p>A shared client carries state across scenarios. Measured on the second scenario of a shared
 * run, ALL FOUR of these were still holding the first scenario's leavings: an open
 * {@code GuiModular}; an action-bar overlay at {@code overlayTicks=50}, still counting down; the
 * previous scenario's item in the hotbar; and the player standing on the previous plot.</p>
 *
 * <p>The chat backlog is the dangerous one, and it is why the pilot for this base class was chosen
 * to be a chat-asserting test: a scenario that proves "the player was told X" by searching the last
 * N chat lines passes on the PREVIOUS scenario's identical line, with no stimulus behind it at all.
 * {@code ItemSealDetectorPlayerMessagesTest} has three methods expecting the same message.</p>
 *
 * <p>So {@link #resetBetweenScenarios} does the reset and then <b>asserts the world is clean</b>. A
 * reset nobody checks is indistinguishable from no reset.</p>
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
@RunWith(ClassScopeRunner.class)
@ClassScope(SharedClientScope.class)
public abstract class AbstractSharedClientTest implements ScopedTest<SharedClientScope> {

    /**
     * This class run's pair, its liveness, its first failure and its plots — handed over by the
     * runner before any rule or {@code @Before} of this instance runs.
     */
    private SharedClientScope shared;

    @Override
    public final void attachScope(SharedClientScope scope) {
        this.shared = scope;
    }

    /** What this class run shares beyond the pair itself — a value the class keeps across scenarios. */
    protected final SharedClientScope scope() {
        return shared;
    }

    /**
     * The eviction announcements already made by this test instance's readers of the two logs (the
     * server's and the client's, read through one instance). Per INSTANCE, not per class run: a
     * subclass may build its readers in field initialisers, which run in the constructor — before the
     * runner attaches the scope. No assertion reads it; the price is the cadence of the "RING
     * EVICTED" lines.
     */
    private final EvictionReports evictions = new EvictionReports();

    /** Hand this to every {@link Events} this test builds. */
    protected final EvictionReports evictionReports() {
        return evictions;
    }

    /**
     * Where this class's plot allocation STARTS, from {@code -PplotOffset=N} (default 0).
     *
     * <p>An experiment lever, and it exists because an ordinary run cannot separate two variables it
     * always changes together: <b>what ran in this world before a scenario</b>, and <b>which plot the
     * scenario's fixture stands on</b>. Running a test alone gives it plot #0 and no predecessor;
     * running it second gives it plot #1 AND a predecessor. A scenario that is green in the first and
     * red in the second therefore accuses both, and comparing the two runs answers neither.</p>
     *
     * <p>With this, a scenario can be run alone on plot #N — one variable moved, the other held.
     * Belongs in no gate and no default: it changes where fixtures stand, which is the one thing the
     * allocator exists to decide.</p>
     *
     * <p>A constant: a final {@code int} read once from a system property the test JVM is launched with.</p>
     */
    private static final int PLOT_OFFSET = Integer.getInteger("stellurgytest.plot.offset", 0);

    /**
     * Never cleared in an {@code @After}. JUnit runs {@code @After} BEFORE
     * {@link TestWatcher#failed}, so nulling it there destroys the journal the watcher exists to
     * print — measured on this class's first run: every red reported
     * "never started — failed before or inside the shared setup" and no journal at all, for six
     * failures that had in fact run their whole arrangement. A fresh instance is assigned per
     * scenario in {@link #resetBetweenScenarios} instead.
     */
    private Scenario scenario;

    @Rule
    public final TestName testName = new TestName();

    /**
     * Prints the taxonomy line, the journal and the scenario's own state bundle on a failure, and
     * decides whether the harness is still alive.
     */
    @Rule
    public final TestRule verdict = new TestWatcher() {
        @Override
        protected void failed(Throwable e, Description description) {
            // "Is the harness still there?" is the difference between one broken contract and a
            // whole group reporting the same corpse — so it is an INPUT to the verdict, not an
            // afterthought. Ask it of the CLIENT, which is the half that dies.
            boolean groupAlreadyDown = shared.harnessDead;
            // Do not ping a corpse we already buried — but then do not REPORT a liveness we never
            // measured either. Printing "harnessAlive=true" for a scenario aborted BECAUSE the
            // harness is dead is a field that states the opposite of the truth, and this class
            // exists so a reader can trust the line without opening the source.
            boolean alive = groupAlreadyDown || pingClient();
            String aliveReport = groupAlreadyDown
                    ? "not-probed (group already down)" : String.valueOf(alive);
            Scenario.Phase effective =
                    Scenario.classify(e, scenario, alive, groupAlreadyDown);
            if (!alive) {
                shared.harnessDead = true;
            }
            if (shared.firstFailure == null) {
                shared.firstFailure = description.getMethodName();
            }
            String firstFailure = shared.firstFailure;

            StringBuilder out = new StringBuilder();
            out.append('\n');
            out.append(scenario == null
                    ? "E2E verdict=" + effective + " scenario=" + description.getMethodName()
                      + " (never started — failed before or inside the shared setup)"
                    : scenario.verdictLine(effective));
            out.append("\n  harnessAlive=").append(aliveReport);
            if (firstFailure != null && !firstFailure.equals(description.getMethodName())) {
                out.append(" firstFailureInThisGroup=").append(firstFailure);
            }
            out.append('\n');
            if (scenario != null) {
                out.append(scenario.renderJournal());
                if (alive) {
                    out.append(renderStateBundle(scenario));
                }
            }
            System.out.println(out);
        }
    };

    // ── lifecycle ────────────────────────────────────────────────────────────

    /**
     * The game directory this class needs BEFORE its server boots — declared as keys, not as a file.
     *
     * <p>Default: nothing, and a class that declares nothing boots in a bare temp directory exactly
     * as this base always has. Override it when a scenario's premise is a config value or a planet
     * catalogue that must exist at server start:</p>
     *
     * <pre>
     * protected void seedGameDirectory(GameDirSeed seed) {
     *     seed.config("performance", "I:spaceCellPoolSize", 1, getClass());
     * }
     * </pre>
     *
     * <p><b>Only for what the server reads at START.</b> A value read at every use — the time-skip
     * policy, the terraform flags, anything on {@code stellurgytest config set}'s whitelist — is flipped
     * PER SCENARIO through that verb instead, and restored in the family reset. Seeding such a key
     * pins one side of it for the whole class and quietly makes the other side untestable there.</p>
     */
    protected void seedGameDirectory(GameDirSeed seed) throws Exception {
        // declared by subclasses that need one; empty is the common case
    }

    /** Local configuration consumed before the client can receive any server packets. */
    protected void seedClientGameDirectory(GameDirSeed seed) throws Exception {
    }

    /**
     * Whether this class's client must be STARTED with the framebuffer object, because it measures
     * what the client drew.
     *
     * <p>Default false, which is the harness's own default and the render path every other class
     * runs. Override it in a class that captures WORLD pixels.</p>
     *
     * <p><b>Turning the FBO on at runtime is not the same thing and does not work.</b> The harness
     * measured it on 2026-07-29 and says so in {@code ClientBot.setFramebuffer}: a framebuffer
     * recreated mid-session receives the HUD pass but not the world pass, so a capture comes back as
     * the framebuffer's own clear colour — opaque WHITE — with the HUD drawn over it. That looks
     * exactly like "the world rendered nothing", and it cost this project a session in July and six
     * red tier runs since, under a bug entry the maintainer could never reproduce in play because
     * there was nothing to reproduce.</p>
     *
     * <p>It is a per-CLASS client option and nothing else needs to know: the harness reads the system
     * property when it launches the child, and this base sets it around the boot and puts the
     * previous value back afterwards. It became declarable when the boot became lazy — a
     * {@code @BeforeClass} could not have asked the subclass.</p>
     */
    protected boolean clientNeedsFramebuffer() {
        return false;
    }

    /**
     * Boot the class's pair once, on its FIRST scenario.
     *
     * <p>It is not done when the class scope opens ({@link SharedClientScope}), for the reason it was
     * never a {@code @BeforeClass}: neither has a test instance to ask anything —
     * and what it has to ask is {@link #seedGameDirectory}, which is the whole point: "this class
     * writes its own config" stopped being a reason to leave the shared harness on 2026-08-23, and
     * the only thing that had made it one was that a static boot could not see the declaration.</p>
     *
     * <p>The Assume guards moved here with it, so a run without the harness enabled skips each
     * scenario instead of the class. Same runs skipped, one line each instead of one for the class.</p>
     */
    private void ensureHarnessBooted() throws Exception {
        Assume.assumeTrue(
                "Server harness disabled — set -D"
                        + AbstractHeadlessServerTest.PROP_HARNESS_ENABLED + "=true",
                Boolean.parseBoolean(System.getProperty(
                        AbstractHeadlessServerTest.PROP_HARNESS_ENABLED, "false")));
        Assume.assumeTrue(
                "Client harness disabled — set -D"
                        + AbstractOwnBootClientTest.PROP_CLIENT_ENABLED + "=true",
                Boolean.parseBoolean(System.getProperty(
                        AbstractOwnBootClientTest.PROP_CLIENT_ENABLED, "false")));

        // One scope per class run, closed by the runner when the class ends, so a pair that is up
        // is this class's pair.
        if (shared.booted()) {
            return;
        }
        shared.boot(this, PLOT_OFFSET);
    }

    /**
     * The ONE {@code @Before}, calling the three steps in an order this class controls.
     *
     * <p>They were three separate {@code @Before} methods until it was noticed that JUnit 4 does not
     * define the order of {@code @Before} methods declared in the SAME class. That is not a style
     * point here: the fast-fail check must run BEFORE the reset, or a class whose client has died
     * pays the reset's full round-trip — on a HUNG client, the command channel's own multi-minute
     * timeout — once per remaining scenario, which is exactly the cost the fast-fail exists to
     * avoid. An undefined order made the guarantee a coin flip.
     */
    @Before
    public final void prepareScenario() throws Exception {
        enforceDeterministicOrder();
        ensureHarnessBooted();
        failFastWhenTheGroupIsAlreadyDown();
        resetBetweenScenarios();
        // Refusing rather than asserting, as every mark this preparation takes: a recorder that is
        // not up is a harness gap, and it fails only the scenario that then declares a craft.
        craftLogMark = serverEvents().markIfInstrumented();
    }

    // ── the crafts this scenario built, and their disposal by id ─────────────

    /**
     * The ships this scenario declared its own, each by whichever id it holds — the physics id or the
     * durable one. Per INSTANCE, and JUnit makes one instance per scenario, so it is this scenario's.
     */
    private final java.util.List<String> ownShips = new java.util.ArrayList<>();
    /** The rocket entities this scenario declared its own, by entity id. */
    private final java.util.List<Integer> ownRockets = new java.util.ArrayList<>();
    /** The server log's mark when this scenario began: every record of its crafts' lives is later. */
    private Events.MarkOrWhyNot craftLogMark;

    /**
     * Declare {@code shipId} — the physics id, or the durable id — a ship THIS scenario built, so it is
     * disposed of when the scenario ends. Call it as soon as the id is known, before anything that can
     * fail: a scenario that fails half way still owes its world back.
     *
     * <p>A ship that CROSSED is followed to where it is: its {@code ship_lifecycle} records since the
     * scenario began carry the physics id and the durable id together, so the craft's later
     * registrations in other worlds are the same vessel's, reached from the id declared here and from
     * nothing else.</p>
     */
    protected final void disposeOfShipAtEnd(String shipId) {
        ownShips.add(shipId);
    }

    /**
     * Declare the rocket entity {@code entityId} one THIS scenario built, so it is removed when the
     * scenario ends. Its id is the one its {@code rocket_born} record named.
     */
    protected final void disposeOfRocketAtEnd(int entityId) {
        ownRockets.add(entityId);
    }

    /**
     * The scenario's own crafts go, each by its id, before the scenario ends — the scope then checks
     * that the server holds none ({@code CraftCensus}), so a craft missed here fails THIS scenario.
     *
     * <p>A ship is disposed of in every world where it is still REGISTERED: named there, and not
     * since DESTROYED there or DEPARTED from there (a departed craft stands in its destination under
     * the PASTED record there). An UNLOADED ship is still registered and is disposed of too. A vessel
     * already gone — destroyed by the scenario itself, say — is not touched.</p>
     */
    @org.junit.After
    public final void disposeOfOwnCrafts() throws Exception {
        disposeOfDeclaredCrafts();
    }

    /**
     * The same disposal, run NOW — for a scenario whose own arrangement restore (a
     * {@code try}-with-resources closeable, which all run before any {@code @After}) changes what the
     * server will do to a craft still registered: measured on the crew-boarding orbit crossing, an
     * orbit line restored while the flown ship still stands on the entry ring sized for the SHRUNK
     * line re-widens that planet's descent shell past the parked ship (ring 25577 = surface 25513 +
     * margin 64 under the shrunk line; the restored shell 25913 = surface + 400 of stated
     * atmosphere), the descent crossing fires about two seconds after the restore, and the
     * {@code @After} disposal then races a ship that is mid-crossing. Disposing here, before the
     * arrangement is dismantled, is the order the scenario's own contract wants anyway.
     *
     * <p>On success the declarations are consumed, so the {@code @After} that follows finds nothing
     * and the scope's census still judges a clean world. A disposal that THROWS propagates as this
     * scenario's failure and leaves the undisposed remainder declared: rockets are consumed as each
     * is removed, and the ships' standing computation drops a craft whose DESTROYED edge the log
     * now carries, so the {@code @After}'s retry follows rather than repeats.</p>
     */
    protected final void disposeOfDeclaredCraftsNow() throws Exception {
        disposeOfDeclaredCrafts();
        ownShips.clear();
        ownRockets.clear();
    }

    private void disposeOfDeclaredCrafts() throws Exception {
        if (shared == null || shared.harnessDead || (ownShips.isEmpty() && ownRockets.isEmpty())) {
            return;
        }
        Events.Probe arrangeProbe = c -> arrange(c).raw();
        // Consumed as they are disposed: a throw further down must not leave an already-removed
        // rocket declared for a retry, whose second removal is an error and not a no-op.
        for (java.util.Iterator<Integer> rockets = ownRockets.iterator(); rockets.hasNext();) {
            int rocket = rockets.next();
            Disposal.rocket(arrangeProbe, rocket);
            rockets.remove();
        }
        if (ownShips.isEmpty()) {
            return;
        }
        if (craftLogMark == null || !craftLogMark.usable()) {
            throw new AssertionError("this scenario declared ships " + ownShips + " and they cannot be"
                    + " followed to where they are: the server log was not usable when the scenario"
                    + " began (" + (craftLogMark == null ? "no mark was taken" : craftLogMark.refusal)
                    + "). The scope's census will find whatever is left.");
        }
        java.util.List<String> lives = Events.records(serverEvents().since(craftLogMark.seq, "ship_lifecycle"));
        java.util.Set<String> vessel = new java.util.HashSet<>(ownShips);
        boolean grew = true;
        while (grew) {
            grew = false;
            for (String life : lives) {
                String ship = Events.text(life, "ship");
                String durable = Events.text(life, "durable");
                if (vessel.contains(ship) || (durable != null && vessel.contains(durable))) {
                    grew |= vessel.add(ship);
                    grew |= durable != null && vessel.add(durable);
                }
            }
        }
        // Per WORLD: one identity may be registered in two worlds across a crossing, and the order in
        // which the two worlds announce their edges is not the order of the crossing.
        java.util.Map<String, String[]> standing = new java.util.LinkedHashMap<>();
        for (String life : lives) {
            String ship = Events.text(life, "ship");
            if (!vessel.contains(ship)) {
                continue;
            }
            String dim = Events.text(life, "dim");
            String cause = Events.text(life, "cause");
            if ("named".equals(Events.text(life, "edge"))) {
                standing.put(ship + "@" + dim, new String[]{dim, ship});
            } else if ("DESTROYED".equals(cause) || "DEPARTED".equals(cause)) {
                // UNLOADED is not among them: an unloaded ship is still registered in that world,
                // and the substrate's registry sweep collects a finished one there all the same.
                standing.remove(ship + "@" + dim);
            }
        }
        for (String[] ship : standing.values()) {
            Disposal.ship(arrangeProbe, serverEvents(), Integer.parseInt(ship[0]), ship[1]);
        }
    }

    private void enforceDeterministicOrder() {
        FixMethodOrder order = getClass().getAnnotation(FixMethodOrder.class);
        assertTrue(getClass().getName() + " extends " + AbstractSharedClientTest.class.getSimpleName()
                        + " but does not carry @FixMethodOrder(MethodSorters.NAME_ASCENDING)."
                        + " The annotation is NOT @Inherited, so the base class cannot supply it, and"
                        + " without it JUnit does not guarantee method order — which makes every"
                        + " independence claim in a shared-harness class unverifiable.",
                order != null && order.value() == MethodSorters.NAME_ASCENDING);
    }

    private void failFastWhenTheGroupIsAlreadyDown() {
        if (shared.harnessDead) {
            throw new AssertionError("E2E verdict=CASCADE scenario=" + testName.getMethodName()
                    + " — the shared harness died earlier in this class (first failure: "
                    + shared.firstFailure + "). This scenario never ran; read that one instead.");
        }
    }

    private void resetBetweenScenarios() throws Exception {
        final Plot.Lane lane = lane();
        Plot plot = shared.plots.computeIfAbsent(testName.getMethodName(),
                name -> Plot.forScenario(shared.nextPlotIndex++, name, 0, lane));
        scenario = new Scenario(testName.getMethodName(), subsystem(), plot);

        // SERVER side first: its commands echo harness markers into the chat the client reset is
        // about to clear. Doing it the other way round leaves the markers behind and the clean
        // assertion below fails for a reason that has nothing to do with the previous scenario.
        // A DEAD player is not a dirty one, and it is asked before anything below can disguise it.
        // `set-health 20` on a body that already died puts health back on an entity the server has
        // finished with and that will never be respawned — the client's death screen is then closed
        // by the client reset, every gate in this method passes, and from here on no slot write
        // reaches the client, so each later scenario fails at its own equip naming an item instead
        // of the death. Measured 2026-10-03: six scenarios of one group, all downstream of one fall.
        String bodyOnServer = String.join("\n", serverClient().read("stellurgytest player health"));
        if (Reply.of(bodyOnServer).has("health") && Reply.of(bodyOnServer).number("health") <= 0) {
            org.junit.Assert.fail("a previous scenario KILLED the shared player, and no reset can bring"
                    + " that body back — this scenario and every one after it is downstream of that"
                    + " death. The last death the server recorded: "
                    + Events.lastRecord(serverEvents().since(0L, "player_died")) + "; server body: " + bodyOnServer);
        }
        serverClient().arrange("clear @a");
        // The harness server runs gamemode=1 (RealDedicatedServerHarness writes it into
        // server.properties), and a scenario that needs survival — a vacuum-damage or a
        // stack-consumption one — drops the player into it. Left behind, the NEXT scenario runs
        // under a different mode than the one its green runs were taken on. Restoring the
        // documented default is a no-op for every scenario that never touches it.
        serverClient().arrange("gamemode creative @a");
        // Same argument for health: a damage scenario leaves the player short, and the next one's
        // "the player started at full health" precondition is then false through no fault of its
        // own. Both are un-restored global mutations of the SHARED subject, which is the one thing
        // this base class exists to stop.
        serverClient().arrange("stellurgytest player set-health 20");
        // Every trace window a failed predecessor left open, on BOTH sides, is released here — a
        // window belongs to the scenario that opened it, and this is where a scenario that died
        // before closing one hands it back. Each side records how many it discarded, so an
        // inherited window is visible in the log of the scenario that inherited it.
        read("stellurgytest invoke-static dev.stannismod.stellurgy.test.trace.SideTrace"
                + " discardServerWindows").raw();
        bot().invokeStaticInt("dev.stannismod.stellurgy.test.trace.SideTrace",
                "discardClientWindows");
        // This scenario's pilot-input delivery chain, both halves, from here on. Twenty-one failure
        // messages print it; before it was a window, its counts were the JVM's since boot.
        seatDelivery = SeatDelivery.open(c -> read(c).raw(), bot(), serverEvents(), clientEvents());
        // A family of scenarios can carry a channel this base knows nothing about — a seat the
        // player is still riding, a subsystem flag it switched on. It runs HERE, before the
        // teleport, because a player still bound to a vehicle is not moved by /tp: the plot
        // assertion below would then fail naming coordinates, which is the symptom and not the
        // cause. Everything the hook does is asserted by the hook itself.
        resetFamilyStateBeforeTeleport();
        // Every binding a subsystem holds for this player — the aboard record, a cell claim, a deck
        // hold, a drift run, the atmosphere he was last told — released through production's OWN
        // service, which is the operation a player's release is. The mount the family hook above
        // already took is the one binding that is the caller's rather than a subsystem's. Released
        // AFTER that hook (a seated player's seat belongs to the family) and BEFORE the teleport (a
        // deck hold would pin him where he was). What was released is recorded, so a scenario that
        // inherited something can see what; that he is bound to nothing AFTERWARDS is asserted,
        // because a release nobody checks cannot be told from no release.
        String released = act("stellurgytest player release").raw();
        assertTrue("the between-scenario release must run: " + released, Reply.of(released).ok());
        scenario.record("releasedAtStart", Reply.of(released).integer("releasedCount"));
        // "Bound to nothing" is asserted AFTER the teleport below, not here. A deck takes a body
        // that stands on it — that is the capture's rule, not a leak — and between this release and
        // the next command the server ticks, so a player still standing where the predecessor left
        // him can be aboard again before anyone looks. Measured 2026-10-04 under six-fork load: the
        // check read `"bound":["aboard record"]` here in two of three runs, both opening a scenario
        // of the hyperspace-crew class, whose predecessors leave a crew member aboard a hull.
        // DIMENSION, and it must come before the teleport: vanilla /tp moves the player WITHIN the
        // world he is in, so a scenario left behind in the space dim or on a planet would be placed
        // at the right X/Z in the WRONG world — and the plot assertion below, which reads X and Z,
        // would happily agree. The transfer is conditional because it is not free: a scenario that
        // never left dim 0 must not pay a dimension change and a chunk re-send every time.
        //
        // ASKED OF THE SERVER, not of the client. The client's own weather report is where this read
        // used to come from, and it is a channel that LAGS: right after a scenario that crossed a
        // dimension the client can still name the world it left, the transfer is then skipped as
        // unnecessary, and the teleport below places the body at the plot's X/Z inside the world it
        // was actually in. Measured 2026-08-23 in a full tier run: a scenario opened with its body
        // teleported to y=151 in a SPACE CELL, where there is no ground — it fell, the substrate's
        // own entity-drag then took it, and the plot verdict reported it at x=3.0e7, thirty million
        // blocks out. The event log named every writer and the teleport itself was innocent.
        //
        // The server cannot be stale about which world it is ticking a player in.
        int serverDim = playerDimOnTheServer(plot.dim);
        if (serverDim != plot.dim) {
            // The CLIENT's far side of the transfer, marked one statement before the command that
            // causes it: the server tears the old world down and builds a new one over a round
            // trip nobody here can bound, and `client_dimension_changed` is recorded where the
            // client finishes doing exactly that.
            long transferMark = clientEvents().mark();
            serverClient().arrange("stellurgytest tp " + plot.dim);
            // NO WAIT ON THE SERVER HALF, and that is a statement about the code rather than a
            // shortened budget: `PlayerList.transferPlayerToDimension` assigns `player.dimension`
            // in its first three lines and runs to the end on the server thread, and the probe
            // answers only after it returns. So the reply IS the receipt, and this read — a second
            // command, ordered behind the first on that same thread — cannot see the old world.
            // The twenty ticks that used to sit here were not buying the transfer; they were a
            // disguised assertion that twenty ticks is enough for one, which is a claim about the
            // box. Measured in vanilla source, `build/rfg/minecraft-src/…/PlayerList.java:650`.
            int afterTransfer = playerDimOnTheServer(plot.dim);
            assertEquals("the between-scenario transfer must actually move the player's world, or"
                    + " the teleport that follows puts him at the right coordinates in the wrong"
                    + " one; the server still ticks him in", plot.dim, afterTransfer);
            // And the client must ARRIVE, because the scenario about to run renders there. The
            // rendered-dim assertion at the end of this method reads that world once; this is what
            // makes the read honest, where before it was backed by whatever the three settles in
            // between happened to add up to.
            awaitClientDim(transferMark, plot.dim,
                    "a scenario that starts rendering the world it LEFT measures the previous"
                            + " one's surroundings");
        }
        // Mark the event log HERE, one statement before the teleport, so that a plot miss can ask
        // the one question the diagnostic below could never answer: WHO wrote this body's position.
        // Everything else it asks names CANDIDATES (a ship near the plot, a ship near the body, a
        // deck capture, the client's resolver); `pos_jump` carries the writer's own caller trail.
        // Defensive on purpose - this runs before EVERY scenario, and a base class must not fail a
        // whole class because a recorder was unavailable. An unusable mark is REMEMBERED, not
        // thrown, so an empty log later reads as "the recorder was off" rather than as a finding.
        markThePositionRecorder();
        // The CLIENT's mark for the same write. A teleport's far side is the client APPLYING the
        // server's position packet, and the harness records that as `client_pos_look_applied` with
        // the absolute coordinates the client ends up holding — so the plot check below reads a
        // body that has demonstrably been placed, rather than one that has merely had long enough.
        long placedMark = clientEvents().mark();
        serverClient().arrange("tp @a " + (plot.centerX() + 0.5) + " " + (Plot.DEFAULT_Y + 1)
                + " " + (plot.centerZ() + 0.5) + " 0 0");
        // Matched on WHERE, not merely on "a teleport happened": the packet is resent on every
        // movement rejection (the harness's own note on this seam says so), so a record alone would
        // close this wait on a rubber-band from the world he is leaving. The predicate is the same
        // region the plot check below uses, asked of the coordinates the client actually applied.
        clientEvents().awaitMatching(placedMark, "client_pos_look_applied",
                reply -> appliedInsidePlot(reply, plot),
                "placing the client inside " + plot,
                "the scenario's opening teleport must REACH the client — everything this method"
                        + " asserts afterwards is about a body at the plot, and a body still in"
                        + " flight fails those assertions in the previous scenario's name",
                PLACEMENT_LINK_BUDGET_TICKS);
        // Now that he stands on the plot, away from every craft, release once more and assert the
        // result. What this second release finds is what was legitimately re-derived while he still
        // stood on the predecessor's deck; it is recorded, so a scenario can see it happened, and
        // the assertion then holds the reset to its whole promise.
        String releasedAfterPlacing = act("stellurgytest player release").raw();
        assertTrue("the between-scenario release must run: " + releasedAfterPlacing,
                Reply.of(releasedAfterPlacing).ok());
        scenario.record("releasedAfterPlacing", Reply.of(releasedAfterPlacing).integer("releasedCount"));
        String stillBound = read("stellurgytest player bindings").raw();
        assertEquals("after the between-scenario release the player must be bound to nothing, or the"
                + " next scenario inherits its predecessor's ship, cell or hold: " + stillBound,
                0, Reply.of(stillBound).arrayLength("bound"));
        // FALL DISTANCE, after the placement and for the same reason as health: it is state of the
        // shared body that the previous scenario wrote and nobody restores. The plot is open air, so
        // a creative player falls through every scenario, and creative only skips the damage — the
        // distance keeps adding up, and vanilla /tp does not clear it (`CommandTP` sets `onGround`
        // and leaves `fallDistance` alone). The first scenario after a long one that switches to
        // survival and puts him on a block then lands the whole inheritance at once: measured
        // 2026-10-03, a 77-point `fall` death on a one-block step, after a slow GUI scenario.
        String fallReset = arrange("stellurgytest player set-fall-distance 0").raw();
        assertTrue("the between-scenario reset must clear the fall distance the previous scenario"
                + " accumulated: " + fallReset, Reply.of(fallReset).ok());

        // Health is restored HERE: after the teleport, and with the settle wait below still between
        // it and the client reset. Both halves of that placement were paid for in a gate.
        //
        // AFTER THE TELEPORT, because the head's `set-health 20` heals the player where the PREVIOUS
        // scenario left him and he is then carried through a dimension change and a teleport before
        // anyone looks, so anything that hurts him on the way out silently undoes it. Measured
        // 2026-09-06: the first FULL-suite gate (186 tests, where each fork's neighbours differ from
        // the *VS* subset's) failed the health gate at 18.5.
        //
        // BEFORE THE RESET, and the ordering is kept even though the reason that forced it is gone.
        // `serverClient().execute` used to complete each command with a sentinel BROADCAST into the
        // client's chat, arriving a tick or two after the command returned: issued immediately
        // before the reset, these two left one marker behind and every scenario in the tier failed
        // its own backlog-is-empty guard. The server answers over its own control socket now and the
        // harness refuses to start without one, so no such line exists.
        long hurtMark = serverEvents().mark();
        // The CLIENT's mark for the same write, taken here because the packet it produces is what
        // the gate below waits for. It survives `resetClientState` — that resets the screen and the
        // chat, both client-owned display state, and does not touch the event log.
        long healthMark = clientEvents().mark();
        serverClient().arrange("stellurgytest player set-health 20");
        // NO PACING BETWEEN THE WRITE AND THE RESET. The heal is gated below by a LINK on
        // `client_health_updated` since a mark taken BEFORE the write, so a packet still in flight
        // is what that wait is for; ten ticks here only decided whether the gate's cheap branch or
        // its link branch ran, and paid for that decision in every scenario of the tier.
        JsonObject cleared = bot().resetClientState();
        // NOR AFTER THE RESET, and again because of what the code does rather than to save time:
        // `reset_client_state` runs its whole body inside `runOnClientThread` — closes the screen,
        // clears the chat and the overlay, releases the keys — and answers only afterwards, so this
        // reply is the receipt for all four. The three assertions below can therefore be read as
        // assertions about the RESET. Two ticks of waiting could not make them truer; a late chat
        // line arriving inside that window could make them falser, which is the wrong direction for
        // a wait to be able to move a verdict.

        // Assert the reset, do not trust it. This is the shared harness's own contract, and it is
        // the assertion the spike that produced this class failed on before any of it existed.
        JsonObject state = bot().reportState();
        JsonObject chat = bot().reportChat(20);
        String screen = state.has("screen") ? state.get("screen").getAsString() : "";
        int overlayTicks = chat.has("overlayTicks") ? chat.get("overlayTicks").getAsInt() : -1;
        int chatLines = chat.has("count") ? chat.get("count").getAsInt() : -1;
        // IS THERE A CLIENT AT ALL — asked before anything is asserted ABOUT one, and it is a
        // different question from all three below. Every other read in this method is guarded; these
        // two were not, so a reportState() carrying no player — exactly what a crashed or
        // disconnected client answers — died here on a bare NullPointerException with no message.
        // That is the worst place in the file to lose the diagnosis: the assertions immediately
        // below exist to name what the previous scenario left behind, and none of them was ever
        // reached, so ONE failing scenario presented as N indistinguishable NPEs and reading it
        // cost a full control matrix to discover that all but the first were cascade.
        assertTrue("the client reports NO PLAYER, so it is GONE rather than dirty — a previous"
                + " scenario took it down, and this scenario plus every one after it is downstream"
                + " of that rather than failing on its own subject. Look at the FIRST red in this"
                + " class, not at this one. reportState()=" + state
                + ", resetClientState()=" + cleared,
                state != null && state.has("playerX") && state.has("playerZ"));
        double px = state.get("playerX").getAsDouble();
        double pz = state.get("playerZ").getAsDouble();

        assertEquals("a scenario must start with no screen open; the previous one left "
                + cleared + " behind", "", screen);
        assertEquals("a scenario must start with no action-bar overlay counting down"
                + " (the overlay STRING lingers after expiry, so the TICKS are the real gate);"
                + " reset reported " + cleared, 0, overlayTicks);
        assertEquals("a scenario must start with an empty chat backlog, or an assertion that"
                + " searches the last N lines can pass on a previous scenario's identical message;"
                + " reset reported " + cleared, 0, chatLines);
        if (!plot.contains(px, pz)) {
            // READ ONCE, AND IT IS THE VERDICT. The wait that used to live here was the recovery for
            // a read that could get in front of the teleport's round trip — and that race is gone:
            // the link above does not return until the client has APPLIED a position inside this
            // plot, so a body outside it now has exactly one meaning. Something moved him after he
            // was placed, and that is the interesting case, not the tolerable one.
            //
            // So the six-sample trail below is DIAGNOSIS and no longer a second chance. Keeping it
            // as one would re-introduce the defect in its most convincing form: a body that wanders
            // back inside the plot during the poll would pass, and the failure it hid is a scenario
            // running on a body somebody else owns.
            //
            // Measured 2026-08-12, before the link existed, four scenarios of one class in one run:
            // THREE reached their plot while being watched (early reads and nothing more) and one
            // never arrived at all, with its body below Y=-800 and falling. One message had been
            // reporting both; the link separates them at the source.
            String settle = diagnoseMissedPlot(plot);
            org.junit.Assert.fail("a scenario must start inside its own plot " + plot
                    + "; the client APPLIED a placement there and then reported the player at "
                    + px + "," + pz + " — so this body was moved after it was placed"
                    + settle + " resetCleared=" + cleared);
        }

        // Asserted on the CLIENT's own view, and polled rather than read once: the set-health above
        // (issued before the client reset, so its harness marker is cleared with everything else) is
        // a server write and the client learns it on the next update packet.
        double health = state.has("health") ? state.get("health").getAsDouble() : -1.0;
        if (health < FULL_HEALTH_BAR) {
            // THE LINK, and it is CONDITIONAL for a reason worth stating: a server write that
            // changes nothing sends nothing, so a client already at full health is never told
            // anything and an unconditional wait would burn its budget on every healthy scenario —
            // which is every scenario that did not hurt anybody. The read above is what separates
            // the two cases; only a client that is still short waits for the packet that heals it.
            //
            // What replaced the poll is the packet ITSELF: `client_health_updated` is recorded where
            // the client applies `SPacketUpdateHealth`, so this waits for the server's write
            // ARRIVING rather than for a sampled field to look right. The record carries what the
            // server SENT, which a locally predicted value cannot be mistaken for.
            clientEvents().awaitMatching(healthMark, "client_health_updated",
                    reply -> anyHealthAtLeast(reply, FULL_HEALTH_BAR),
                    "carrying health >= " + FULL_HEALTH_BAR,
                    "the reset heals the player on the server, and the client must be TOLD: a"
                            + " scenario that starts short of full health measures the previous"
                            + " one's leftovers", HEALTH_LINK_BUDGET_TICKS);
            // Re-read for the message below: the record says the packet arrived, this says what the
            // client holds now, and a disagreement between them is worth seeing in the failure text.
            JsonObject healed = bot().reportState();
            health = healed != null && healed.has("health")
                    ? healed.get("health").getAsDouble() : -1.0;
        }
        // And when it still fails, the message names WHAT hurt him rather than only how much is
        // left: `living_hurt` carries the source and the amount per hit, so a scenario left dying in
        // a vacuum, one taking fall damage off a deck and a client merely slow to render the heal
        // are three different texts instead of one number. Read after the poll so the window covers
        // it; an empty list with the health still short is itself the diagnosis — nothing hit him
        // here, so the shortfall arrived before this reset and the previous scenario owns it.
        //
        // The SERVER's own view goes in beside it, and it answers a different question: `living_hurt`
        // says what happened to him, this says WHO is wrong. "The client is stale" and "the player
        // really is hurt" need opposite fixes and are indistinguishable from the client's number
        // alone. Both are read only on the failing path, so a healthy scenario pays for neither.
        if (health < FULL_HEALTH_BAR) {
            org.junit.Assert.fail("a scenario must start at full health as the CLIENT renders it, or"
                    + " a damage-observing scenario measures the previous one's leftovers; client"
                    + " reports " + health
                    + "; server reports "
                    + String.join("\n", serverClient().read("stellurgytest player health"))
                    + "\n  damage taken during this reset: "
                    + serverEvents().since(hurtMark, "living_hurt"));
        }

        // The world the CLIENT actually renders, asserted rather than inferred from the teleport
        // having been issued: the plot check above reads X and Z only, so without this a scenario
        // running in the wrong dimension at the right coordinates passes it.
        JsonObject renderedIn = bot().reportWeather();
        int renderedDim = renderedIn != null && renderedIn.has("dim")
                ? renderedIn.get("dim").getAsInt() : Integer.MIN_VALUE;
        assertEquals("a scenario must start in the world its plot lives in; the client renders "
                + renderedIn, plot.dim, renderedDim);

        // Held item is RECORDED, not asserted: `clear @a` is the reset, but a third-party mod in
        // the dev runtime may hand the player something on its own (TheOneProbe does), and pinning
        // an empty hand would make this base class fail for a reason that is not about sharing.
        scenario.record("plot", plot)
                .record("resetCleared", cleared)
                .record("heldAtStart", state.has("heldItem") ? state.get("heldItem").getAsString() : "?");
    }

    /**
     * The account every client harness launches under. The server keys his player data by it, and the
     * probes that answer ABOUT a player take it by name.
     */
    private static final String HARNESS_ACCOUNT = "ForgeTestClient";

    /**
     * Which world the SERVER is ticking the harness player in, or {@code fallback} when it cannot
     * say.
     *
     * <p>A fallback that equals the caller's expectation is deliberate: an unreadable answer must not
     * trigger a dimension transfer on a guess. The transfer that follows is verified, so a wrong
     * fallback fails loudly there instead of quietly moving a body nobody located.</p>
     */
    private int playerDimOnTheServer(int fallback) throws Exception {
        String reply = read("stellurgytest oxygen player " + HARNESS_ACCOUNT).raw();
        // absence is the answer, and WHICH answer is the CALLER's: this verb takes the
        // default as an argument, so every call site names what a missing field means there.
        return Reply.of("stellurgytest oxygen player", reply).integerOr("dim", fallback);
    }

    /**
     * Why the between-scenario teleport did not land, sampled ONLY once the check has failed.
     *
     * <p>One {@code x,z} pair cannot tell the two causes apart, and they need opposite fixes: a
     * client that never received the teleport is a round-trip that was read too early, while one
     * that received it and ended up elsewhere has a SECOND WRITER owning the body. Measured
     * 2026-08-12 — four scenarios of {@code VSShipFlightTelemetryTest} red in two of three
     * identical tier runs, each printing one coordinate pair outside every plot in the lane, with
     * {@code harnessAlive=true}; nothing in the message distinguished the two, and the mode stayed
     * unattributable for a session.</p>
     *
     * <p><b>It runs after the verdict is already decided, and that is deliberate.</b> The first cut
     * of this made the plot check itself poll — which changes how many ticks every GREEN scenario
     * spends before it starts, and the class this was written for went from 8/8 to 5 reds in the
     * tier and 7/8 alone. An instrument that moves the arrangement is not an instrument. Everything
     * here is a client-side read (no server command, so no chat marker) on a path that is already
     * failing, so a passing scenario pays exactly nothing.</p>
     */
    @Wait(shape = Wait.Shape.WINDOW, at = "for (int sample = 0; sample < 6; sample++) {",
            why = "one that DECIDES NOTHING — it runs after a verdict has already been lost, and its only product"
                    + " is the trail a failure message prints. There is no link to take because there is no"
                    + " claim being made here, and it runs its full length (it used to stop on the first point"
                    + " inside the plot, which cut the trail at the one sample worth continuing past). What it"
                    + " cannot see: where the body went between two samples — which is why the trail prints"
                    + " every point rather than the last.")
    private String diagnoseMissedPlot(Plot plot) throws Exception {
        StringBuilder trail = new StringBuilder();
        boolean arrived = false;
        JsonObject last = null;
        for (int sample = 0; sample < 6; sample++) {
            last = bot().reportState();
            trail.append(' ').append(describePlayerPoint(last));
            arrived |= isInsidePlot(last, plot);
            advanceServerAndClient(5);
        }
        // WHO OWNS THIS BODY, asked of the server on a scenario that has already lost its verdict —
        // so the chat markers these commands echo can no longer disturb anything. A body still held
        // by a deck capture is being carried, and the teleport is undone every tick by whatever
        // re-projects him onto his deck point. No hull is looked for by place: the base disposes of
        // every craft a scenario leaves, so none of a predecessor's can stand here, and the capture
        // names the craft that holds him by its id.
        String capture = askServer("stellurgytest vs deck-capture");
        // AND THE CLIENT'S OWN RESOLVER, because the server's answer is only half the question. A body
        // travelling at a CONSTANT delta per tick with its own motion at zero is not being moved by its
        // physics — it is being carried by a rigid transform. When the server then reports no capture
        // and no ship containing the body's point, the only remaining carrier is the client's own ship-frame
        // resolution continuing in a frame the server has already let go of. What is dumped below says
        // whether it is resolving at all, which is the difference between that and a fourth explanation.
        //
        // The resolver's half is its own RECORDS rather than its lifetime counters. `resolvedTicks`
        // and `declinedTicks` were cumulative and JVM-global, so on a shared client they carried
        // every body this side ever touched and a reader could not tell this one's story out of
        // them. The whole ring is asked for (`since(0)`), because a diagnostic wants the tail it can
        // get and each record names its body, its ship and where on the deck it landed.
        // No externalMoveDrops column either, and for the same reason plus one: it was a lifetime
        // count of guard drops over every body, and the releases it was counting are printed in full
        // on the next line — each naming its body and the gate's whole reason.
        String clientResolver =
                "client deck commits (whole ring): " + clientEvents().since(0, "deck_entered")
                + "\n  client deck releases (whole ring): " + clientEvents().since(0, "deck_released")
                // The body's own ship-frame point, per tick, instead of the three statics that used
                // to be sampled here: those held whatever the LAST resolved body left in them, which
                // on a shared client is not necessarily the body this diagnostic is about. The `B=`
                // column of each line is the same number, attributed.
                + "\n  client per-tick resolution: "
                + Events.fieldLines(clientEvents().since(0, "ship_frame_tick"), "line");
        return "\n  readings taken AFTER the verdict, oldest first:" + trail
                + "\n  reached its plot while being watched: " + arrived
                + (arrived
                        ? " — the teleport DID land and the check above read it too early;"
                          + " this is a round-trip budget, not a stray writer."
                        : " — the body never arrived at all; a second writer owns it, or the"
                          + " teleport never reached this client.")
                + "\n  every POSITION WRITE since the teleport, with the caller that made it — this"
                + " is the only line here that NAMES a writer instead of listing candidates: "
                + positionWritesSinceTheTeleport()
                + "\n  its deck capture, as the SERVER sees it: " + capture
                + "\n  the CLIENT's own ship-frame resolver: " + clientResolver
                + "\n  client world=" + bot().reportWeather()
                + " riding=" + bot().reportRidingEntity();
    }

    /** The event-log sequence taken immediately BEFORE the between-scenario teleport. Negative when
     *  the recorder could not be marked — and {@link #plotMarkFailure} then says why, because an
     *  empty log from a recorder that was never running is not evidence of anything. */
    private long plotMark = -1L;
    private String plotMarkFailure = "";

    /** Take the mark, or remember why it could not be taken. Never throws: this runs before every
     *  scenario in a shared class, and a harness-side gap must not present as a scenario failure. */
    private void markThePositionRecorder() {
        plotMark = -1L;
        plotMarkFailure = "";
        // The REFUSING mark: both honesty flags are read there, because they fail independently —
        // the bus recorder may be unsubscribed, or the launch-time coremod may never have queued the
        // test-only mixin that records a position write, and their silences are identical. It
        // refuses rather than asserts because a harness-side gap must not present as this
        // scenario's failure, which is the whole reason this method existed in longhand.
        Events.MarkOrWhyNot mark;
        try {
            mark = serverEvents().markIfInstrumented();
        } catch (Exception unreachable) {
            plotMarkFailure = "the event log could not be marked: " + unreachable;
            return;
        }
        if (mark.usable()) {
            plotMark = mark.seq;
        } else {
            plotMarkFailure = "position-write recorder unusable at the mark: " + mark.refusal;
        }
    }

    /** Every recorded position WRITE since the pre-teleport mark, with the caller trail that names
     *  the writer — or a sentence saying why there is none to show. */
    private String positionWritesSinceTheTeleport() {
        if (plotMark < 0) {
            return "(not asked: " + (plotMarkFailure.isEmpty() ? "no mark was taken" : plotMarkFailure)
                    + ")";
        }
        try {
            return serverEvents().since(plotMark, "pos_jump");
        } catch (Exception unavailable) {
            return "(unavailable: " + unavailable + ")";
        }
    }

    /** A server probe asked from a diagnostic: its own failure must never replace the one being told. */
    private String askServer(String command) {
        try {
            return read(command).raw();
        } catch (Exception unavailable) {
            return "(unavailable: " + unavailable + ")";
        }
    }

    /**
     * Is the client's own player point inside {@code plot}? Absent coordinates answer {@code false}
     * rather than throwing: a client with no player is a different failure, named by its own guard.
     */
    private static boolean isInsidePlot(JsonObject state, Plot plot) {
        return state != null && state.has("playerX") && state.has("playerZ")
                && plot.contains(state.get("playerX").getAsDouble(),
                        state.get("playerZ").getAsDouble());
    }

    /** One observation, short enough that a whole trail stays readable on one line. */
    private static String describePlayerPoint(JsonObject state) {
        if (state == null || !state.has("playerX") || !state.has("playerZ")) {
            return "(no-player)";
        }
        String motion = state.has("motionY")
                ? "/v=" + round2(state.get("motionX")) + "," + round2(state.get("motionY"))
                        + "," + round2(state.get("motionZ"))
                : "";
        return "(" + Math.round(state.get("playerX").getAsDouble()) + ","
                + (state.has("playerY") ? Math.round(state.get("playerY").getAsDouble()) : '?')
                + "," + Math.round(state.get("playerZ").getAsDouble()) + motion + ")";
    }

    /**
     * What counts as "the scenario starts at full health", in half-hearts.
     *
     * <p>Vanilla full is 20.0 and the reset writes exactly that, so the half-heart of slack is not
     * for the value — it is for a client that has applied a regeneration or absorption tick between
     * the write and the read. Below it, something hurt him.</p>
     */
    private static final double FULL_HEALTH_BAR = 19.5D;

    /**
     * How long the client is given to be TOLD about the reset's heal, in ticks.
     *
     * <p>A deadline for a packet, not a stand-in for it: the write has already happened on the
     * server when this starts, so what is being waited for is one round trip. The old poll's own
     * ceiling was 40 ticks and this keeps it — what changed is that the budget now bounds a wait for
     * a RECORD instead of forty ticks of asking a field how it looks.</p>
     */
    private static final int HEALTH_LINK_BUDGET_TICKS = 40;

    /**
     * How long the client is given to FOLLOW a between-scenario dimension transfer, in ticks.
     *
     * <p>Same kind of number as {@link #HEALTH_LINK_BUDGET_TICKS} and it is worth naming the kind:
     * the server has already performed the transfer when this starts, so what is bounded is one
     * round trip plus the client tearing down a world and building another. It is a ceiling on a
     * thing that HAPPENS — an expiry here says the client never arrived, which is news — rather
     * than a guess at how long arriving takes.</p>
     */
    private static final int DIM_LINK_BUDGET_TICKS = 200;

    /**
     * How long the client is given to APPLY the opening teleport, in ticks.
     *
     * <p>A cross-world transfer re-sends the chunks around the destination before the position
     * packet can be applied, so this is the longer of the two; within one world it returns on the
     * first record and costs nothing.</p>
     */
    private static final int PLACEMENT_LINK_BUDGET_TICKS = 200;

    /** Whether any {@code client_pos_look_applied} in a {@code since} reply put the client inside
     *  {@code plot} — the coordinates as the CLIENT applied them, which is the same region and the
     *  same body the plot assertion reads afterwards. A record that carries no finite X/Z (the seam
     *  writes JSON null for those) answers NaN, and NaN is inside nothing. */
    private static boolean appliedInsidePlot(String sinceReply, Plot plot) {
        for (String record : Events.records(sinceReply)) {
            if (plot.contains(Events.number(record, "x"), Events.number(record, "z"))) {
                return true;
            }
        }
        return false;
    }

    /**
     * A BARRIER: return once the server has handled every packet this client sent before the call.
     *
     * <p>The bot sends a chat line carrying a fresh nonce and waits for the server's echo of it.
     * The server runs a player's movement, click and chat packets from ONE queue on its main
     * thread, in arrival order ({@code PacketThreadUtil.checkThreadAndEnqueue} in each handler), and
     * the connection delivers in the order sent — so the echo cannot come back before everything
     * queued ahead of the line has run. A mod packet run straight from its channel handler — a
     * libVulpes machine packet, a pilot's ENGINE_START — runs earlier still. It is the only record
     * that says "the server has seen everything up to here" about packets that record nothing
     * themselves.</p>
     *
     * <p>SILENT about packets sent AFTER the call, and about anything the server does on its own
     * clock rather than in answer to a packet.</p>
     */
    protected final void fenceWhatTheClientSent(String what) throws Exception {
        String nonce = "fence-" + System.nanoTime();
        long mark = clientEvents().mark();
        bot().sendChat(nonce);
        clientEvents().awaitMatching(mark, "client_chat_received",
                seen -> Events.anyRecordFieldContains(seen, "text", nonce),
                "echoing " + nonce, what, FENCE_LINK_BUDGET_TICKS);
    }

    /** How long a fence's echo may take: one queued round trip, a deadline and never a settle. */
    private static final int FENCE_LINK_BUDGET_TICKS = 200;

    /**
     * Wait until the CLIENT has APPLIED a server placement within one block of {@code x, z}.
     *
     * <p>The far side of a teleport, offered here because it is the same wait the prologue makes
     * and a subclass that hand-rolls it grows the fourth private copy of a shared idea. A stimulus
     * aimed from where the player stands — a ray-traced right-click, a look-direction command — is
     * dispatched by the CLIENT from the position the client holds, so "he has been teleported" is a
     * fact about the wrong process until this returns.</p>
     *
     * <p>Matched on WHERE rather than on a record of any kind: the seam re-sends this packet on
     * every movement rejection, so a bare type wait can close on a rubber-band. The tolerance is a
     * block because a placement above the surface may settle onto it.</p>
     *
     * <p>A failure here is the ARRANGEMENT's, typed as one: the placement is vanilla's position packet
     * applied by the client, and no decision of ours sits under it.</p>
     *
     * @param mark the CLIENT's own mark, taken BEFORE the teleport command
     */
    protected final void awaitClientPlacedNear(long mark, double x, double z, String what)
            throws Exception {
        ArrangementFailure.arranged(() ->
                ClientEvents.awaitPlacedNear(clientEvents(), mark, x, z, what, PLACEMENT_LINK_BUDGET_TICKS));
    }

    /**
     * Stand the player at {@code (x, y, z)} on a floor his CLIENT already holds, then wait for the
     * client to apply the placement ({@link ClientEvents#placeOntoGroundItHolds}, which names why a
     * single teleport is not enough and why a loop of them was not the answer).
     */
    protected final void standOnFloorTheClientHolds(double x, double y, double z, float yaw, float pitch,
                                                    String what) throws Exception {
        ClientEvents.placeOntoGroundItHolds(bot(), clientEvents(), c -> arrange(c).raw(),
                "tp @a " + x + " " + y + " " + z + " " + yaw + " " + pitch, x, y, z, what,
                PLACEMENT_LINK_BUDGET_TICKS);
    }

    /**
     * Wait until the CLIENT has been respawned into {@code expectedDim} — the far side of a transfer
     * the server has already ordered ({@link ClientEvents#awaitDim}).
     *
     * <p>Offered here for the same reason as {@link #awaitClientPlacedNear}: a subclass that
     * hand-rolls it grows the sixth private copy of one wait.</p>
     *
     * @param mark the CLIENT's own mark, taken BEFORE the command that transfers him
     */
    protected final void awaitClientDim(long mark, int expectedDim, String what) throws Exception {
        ClientEvents.awaitDim(clientEvents(), mark, expectedDim, what, DIM_LINK_BUDGET_TICKS,
                () -> "last weather report: " + bot().reportWeather());
    }

    /**
     * Wait until the CLIENT has APPLIED a server position-look write — for the rotation-only form,
     * {@code tp @a ~ ~ ~ <yaw> <pitch>}, where there is no destination to match on.
     *
     * <p>The packet applies position and rotation together and the record is written after that, so
     * a record since the mark means the aim the test is about to read is the one the server wrote.
     * <b>Its blind spot, because it has one:</b> the seam does not record yaw or pitch, so this
     * proves that <i>a</i> position-look write was applied, not that it was THIS one. A rubber-band
     * correction arriving inside the same window would also satisfy it — which is why the aiming
     * form uses it and the moving form does not
     * ({@link #awaitClientPlacedNear} matches on where the body ended up).</p>
     *
     * @param mark the CLIENT's own mark, taken BEFORE the aiming command
     */
    protected final void awaitClientLookApplied(long mark, String what) throws Exception {
        clientEvents().await(mark, "client_pos_look_applied", what, PLACEMENT_LINK_BUDGET_TICKS);
    }

    /**
     * Clear the bot's inventory and wait until the CLIENT has been TOLD its hand is empty.
     *
     * <p><b>Why this is a link and not a poll.</b> A held stack eats a right-click, so every
     * boarding and every GUI scenario clears the hand first — and six classes each carried the same
     * loop, asking {@code report_player_items} up to twenty times whether the hand looked empty
     * yet. A poll of a field cannot tell "the clear has not arrived" from "the recorder was never
     * woven", and it answers about a rendering rather than about the packet that set it. The packet
     * is recorded: {@code handleSetSlot} writes {@code client_slot_set} with {@code item} =
     * {@code "empty"} for an empty stack.</p>
     *
     * <p><b>Its blind spot, because it has one.</b> The record does not say WHICH slot became empty
     * in a form this wait filters on — {@code clear} empties the whole inventory, so the first
     * {@code "empty"} record may be for any slot in that burst. That is why the hand itself is read
     * ONCE afterwards: the link establishes that the clear reached the client, the read establishes
     * that the HAND is the slot in question, and neither is a poll.</p>
     */
    protected final void emptyTheHandOnClient(String what) throws Exception {
        // SELECT FIRST, then READ, and only then clear. A CONDITIONAL STIMULUS HAS NO RECORD WHEN
        // IT DOES NOTHING: `clear` on an already-empty hand changes no slot, the recorder gates on
        // change, and a link on it would then wait out its whole budget for a record production had
        // no reason to write. Measured 2026-09-21 — the first cut of this helper did exactly that
        // and reddened six classes, every one of them with `recording:true` and the instrument
        // present, i.e. the log correctly saying the thing never happened.
        bot().selectHotbar(0);
        if (heldIdOnClient().isEmpty()) {
            return;
        }
        long clearMark = clientEvents().mark();
        arrange("clear @a");
        try {
            clientEvents().awaitField(clearMark, "client_slot_set", "item", "empty",
                    what, HAND_LINK_BUDGET_TICKS);
        } catch (AssertionError never) {
            // Which silence it was: an empty log from a recorder that never wove says nothing about
            // the clear, and must not be read as a clear that failed.
            Events.assertInstrumentRan(clientEvents().since(clearMark, "client_slot_set"),
                    "client_slot_set", "the client's own slot writes must be observed at all before"
                            + " an absent one can be read as a clear that never landed");
            scenario().arrangementFailed(what + " — " + never.getMessage());
        }
        String held = heldIdOnClient();
        scenario().requireArranged(what + " — the clear reached the client, but the HAND still"
                + " reads " + held + ": " + bot().reportPlayerItems(), held.isEmpty());
    }

    /** The id the CLIENT renders in the main hand, or {@code "?"} when it reports no hand at all. */
    private String heldIdOnClient() throws Exception {
        JsonObject items = bot().reportPlayerItems();
        return items.has("held") && items.getAsJsonObject("held").has("id")
                ? items.getAsJsonObject("held").get("id").getAsString() : "?";
    }

    /** How long the client is given to be TOLD about a cleared hand, in ticks. */
    private static final int HAND_LINK_BUDGET_TICKS = 200;

    /**
     * How long the chat fence is given to reach the client, in ticks: a deadline for one
     * packet's delivery, the same order as the other single-packet links here — not a settle.
     */
    private static final int CHAT_FENCE_TICKS = 200;

    // The POINT form of `appliedInsidePlot` lives in ClientEvents.appliedNear, because the tier has
    // two class hierarchies — these shared bases and the harness's own AbstractOwnBootClientTest — and a
    // wait that belongs to both must not be solved by copying it into each.

    /** Whether any {@code client_health_updated} in a {@code since} reply carries at least {@code
     *  floor} health — the packet the server sends when it heals him, as the client applied it. */
    private static boolean anyHealthAtLeast(String sinceReply, double floor) {
        for (String record : Events.records(sinceReply)) {
            if (Events.number(record, "health") >= floor) {
                return true;
            }
        }
        return false;
    }

    private static double round2(com.google.gson.JsonElement value) {
        return Math.round(value.getAsDouble() * 100.0) / 100.0;
    }

    /**
     * Clear the CLIENT's chat/overlay immediately before a stimulus, and prove it is clear.
     *
     * <p>The per-scenario reset in {@link #resetBetweenScenarios} is not enough for a scenario that
     * OBSERVES chat: this tier shares one client, so an earlier scenario's messages are still in the
     * backlog, and a "the player was told X" assertion that searches the last N lines is searching a
     * window it does not control.</p>
     *
     * <p><b>The harness itself no longer contributes to that backlog.</b> It used to: each server
     * command was completed by a {@code FORGE_TEST_DONE} sentinel BROADCAST to every player, and a
     * six-command arrangement measurably left 13 lines in the chat before the stimulus. The server
     * now answers over its own control socket, and the harness REFUSES to start without one, so a
     * run that got this far produced no sentinel at all. What is left to clear is the game's own
     * output, which is reason enough on its own.</p>
     *
     * <p>This clears the chat channel ONLY. It deliberately does not use the full client reset,
     * which closes the open screen: a GUI scenario's stimulus is a click on that screen, so arming
     * the channel with the full reset would destroy the arrangement it was called to protect.</p>
     */
    protected final void armChatObservation() throws Exception {
        // FENCE, then clear, then verify — once each, in that order.
        //
        // A server command's completion marker is delivered to the client ASYNCHRONOUSLY: the
        // command channel answers as soon as the server has run it, and the chat packet arrives at
        // the client some ticks later. Clearing the backlog the instant the last arrangement
        // command returns therefore clears everything EXCEPT the marker still in flight, which
        // lands immediately afterwards — measured 2026-08-07, one line, one marker, on a scenario
        // whose arrangement ended with a server command.
        //
        // WHERE that line comes from was never identified, and the fence below does not need it to
        // be. (Not a harness echo: no code in the harness writes one, whatever an older comment
        // said. Not vanilla's feedback broadcast either, as far as can be read here: that goes only
        // to players who `canSendCommands`, and nothing in the harness makes the bot an operator.)
        //
        // The loop that stood here slept five ticks, cleared, and read back, up to four times —
        // a guess that the tail would have landed by then. What it wanted to KNOW is that nothing
        // is still in flight, and that has an exact answer: the connection delivers packets in the
        // order they were sent, so once the client has been told a line sent AFTER everything else,
        // everything else has already arrived. The fence is that line — a nonce sent to this bot
        // alone — and `client_chat_received` is the client's own record of being told it. It is sent
        // by `/tellraw`, whose whole effect is `sendMessage` with no `notifyCommandListener` (read
        // off `CommandMessageRaw.execute` in the decompiled source), so nothing follows the fence
        // itself. That is the one property the fence needs, and it holds whatever produced the tail:
        // a command that DID notify would re-create the very tail it was fencing.
        String nonce = "arm-chat-fence-" + System.nanoTime();
        long fenceMark = clientEvents().mark();
        arrange("tellraw " + PlayerState.botName(c -> read(c).raw()) + " {\"text\":\"" + nonce + "\"}");
        clientEvents().awaitField(fenceMark, "client_chat_received", "text", nonce,
                "the chat fence must reach this client, or nothing can say the backlog has landed",
                CHAT_FENCE_TICKS);
        JsonObject cleared = bot().clearChat();
        JsonObject chat = bot().reportChat(20);
        int remaining = chat.has("count") ? chat.get("count").getAsInt() : -1;
        scenario.record("armedChatObservation", cleared);
        scenario.requireArranged("the chat channel must be empty at the moment of the stimulus,"
                + " so a matching line can only have come from THIS stimulus; after the fence landed"
                + " and the chat was cleared it still holds " + remaining + " line(s): "
                + chat.get("lines")
                + " — is a server command running between armChatObservation() and the stimulus?",
                remaining == 0);
    }

    // ── what a subclass implements / uses ────────────────────────────────────

    /**
     * The subsystem this class's scenarios are about, as it should appear in a failure line
     * (e.g. {@code "seal-detector"}, {@code "free-flight"}). It is DECLARED because no amount of
     * stack-walking can infer which system a red belongs to.
     */
    protected abstract String subsystem();

    /**
     * Reset the state channels that belong to a FAMILY of scenarios rather than to every client —
     * run between scenarios, before the teleport, and expected to assert what it closed.
     *
     * <p>The default is a no-op, and deliberately so: this base class's own reset was measured
     * against the non-VS tier, and every command added to it is paid by all 89 scenarios there. A
     * family that leaves something else behind (a ship seat the player is still riding, a
     * subsystem flag it switched on for its own arrangement) closes it here instead, in a base
     * class of its own.</p>
     */
    protected void resetFamilyStateBeforeTeleport() throws Exception {
    }

    /**
     * Where this class's plots live. Override when the scenarios work at GROUND level, or when a
     * class is MIGRATING an existing test — keep the coordinates that test already proved green
     * rather than moving it onto fresh terrain, which is a change of subject disguised as a
     * refactor. See {@link Plot.Lane}.
     */
    protected Plot.Lane lane() {
        return Plot.Lane.DEFAULT;
    }

    protected final Scenario scenario() {
        return scenario;
    }

    protected final Plot plot() {
        return scenario.plot();
    }

    /**
     * WHERE THIS SCENARIO'S FIXTURE STANDS. Ask for it; do not choose coordinates.
     *
     * <p>Two guarantees arrive together and neither is something a scenario has to get right. The
     * PLOT is this scenario's own — allocated once per test method on a lane whose stride cannot be
     * narrower than a plot — so it cannot overlap a sibling's. The HEIGHT is the open-air band,
     * because {@link dev.stannismod.stellurgy.test.FixtureSite#openAir} has no Y parameter to
     * pass. And {@code requireClear} then ASSERTS that the volume actually cleared lies inside the
     * plot, so the non-overlap is checked rather than merely intended.</p>
     *
     * <p><b>This did not exist until 2026-09-14, and the hole it closes was costing point bugs.</b>
     * The allocator above had been here all along, but the ship classes never used it: each scenario
     * wrote its own {@code bx = 5220, bz = 5220}. Two scenarios of one class built at one site in
     * one world and each silently levelled the other's leavings with its pre-clear; nothing said so
     * until the pre-clear became an assertion. A hand-picked coordinate is a promise; this is a
     * mechanism.</p>
     */
    protected final dev.stannismod.stellurgy.test.FixtureSite site() {
        return plot().site();
    }

    protected final RealDedicatedServerHarness server() {
        return shared.server;
    }

    protected final com.github.stannismod.forge.testing.server.TestClient serverClient() {
        return shared.server.client();
    }

    protected final ClientBot bot() {
        return shared.client.bot();
    }

    /**
     * Send a server command that OBSERVES, and read its reply: a probe verb's object, or any other command's
     * text. Every command is sent in a role — this, {@link #arrange} or {@link #act}; the server refuses a
     * command its role does not admit.
     */
    protected final Reply read(String command) throws Exception {
        return Reply.answering(command, serverClient().read(command));
    }

    /** Send a server command that SETS THE SCENE (an arrangement, a build, a decided outcome) — see {@link #read}. */
    protected final Reply arrange(String command) throws Exception {
        return Reply.answering(command, serverClient().arrange(command));
    }

    /** Send a server command that CALLS a production entry a player, a tick or a packet would reach — see {@link #read}. */
    protected final Reply act(String command) throws Exception {
        return Reply.answering(command, serverClient().act(command));
    }

    /** This test's {@link #read}, {@link #arrange} and {@link #act}, for a helper that sends in more than one role. */
    protected final ServerCommands commands() {
        return new ServerCommands() {
            @Override
            public Reply read(String command) throws Exception {
                return AbstractSharedClientTest.this.read(command);
            }

            @Override
            public Reply arrange(String command) throws Exception {
                return AbstractSharedClientTest.this.arrange(command);
            }

            @Override
            public Reply act(String command) throws Exception {
                return AbstractSharedClientTest.this.act(command);
            }
        };
    }

    /** This scenario's pilot-input delivery windows, opened by the between-scenario reset. */
    private SeatDelivery seatDelivery;

    /**
     * Why a pilot's input did or did not reach the ship, both halves, counted since this scenario
     * began — for a failure message. See {@link SeatDelivery}.
     */
    protected final String seatDelivery() {
        return seatDelivery == null ? "(no delivery window was opened for this scenario)"
                : seatDelivery.reading();
    }

    /** The SERVER half of {@link #seatDelivery()} alone, as its record — for a reader that takes a
     *  field of it by name. See {@link SeatDelivery#server()}. */
    protected final String seatDeliveryServer() {
        return seatDelivery == null ? "(no delivery window was opened for this scenario)"
                : seatDelivery.server();
    }

    /**
     * The server's ordered event log, as a scenario should reach it: {@code mark} before the action,
     * {@code since}/{@code await} after, and a failure that prints the CHAIN rather than one last
     * sample.
     *
     * <p>Offered here because the alternative is what keeps happening: a scenario that needs one
     * trace reaches for a raw log command and a regex of its own. That shape is right
     * in exactly one place — the between-scenario reset below, which must never fail a whole class
     * because a recorder was unavailable, and so REMEMBERS an unusable mark instead of throwing.
     * Copied into a scenario the exemption inverts: a silent empty log becomes "it never happened",
     * which is the one answer an instrument must not be able to fake. {@link Events#mark} asserts
     * the recorder is subscribed and {@link Events#markInstrumented} additionally asserts the
     * test-only mixins were woven — the two independent silences behind an empty position trace.
     *
     * <p>A wait whose client is deliberately out of the world uses {@link #connectionEvents()}.</p>
     */
    protected final Events serverEvents() {
        return new Events(c -> read(c).raw(), GameTicks.serverAndClient(serverClient(), GameTicks.server(), bot()::waitWorldTicks),
                evictionReports());
    }

    /**
     * The same log for a CONNECTION window — between a disconnect and the reconnect — where the
     * client has no world by design.
     *
     * <p>Still two clocks: a disconnect is performed on the client's next tick, not when it is asked
     * for, so a server-only deadline can run out before the channel has even closed; and
     * {@link #serverEvents()}'s world ticks would stall for the whole window.</p>
     */
    protected final Events connectionEvents() {
        return new Events(c -> read(c).raw(), GameTicks.serverAndClient(serverClient(), GameTicks.server(), bot()::waitTicks),
                evictionReports());
    }

    /**
     * The CLIENT's ordered event log, behind the same verbs.
     *
     * <p>Offered beside {@link #serverEvents()} because the two logs answer different questions and a
     * scenario picks by SUBJECT, not by convenience: a body released and reclaimed inside a hull is
     * the client's fact — the server rebases an {@code EntityPlayerMP}'s position instead of
     * releasing at all, so its probe reports "still tracked" straight through a release the client
     * really performed — while an assembly or a dimension change is the server's.</p>
     *
     * <p>{@link Events#markInstrumented} must never be called on this one: the client reply carries
     * no {@code mixins} flag. {@link ClientEvents} says why, and what to assert instead.</p>
     *
     * <p>Two clocks, because most of what the client records is driven by a server packet. A wait
     * whose client is deliberately out of the world uses {@link #clientConnectionEvents()}.</p>
     */
    protected final Events clientEvents() {
        return ClientEvents.of(bot(), GameTicks.serverAndClient(serverClient(), GameTicks.server(), bot()::waitWorldTicks),
                evictionReports());
    }

    /** The client's log for a CONNECTION window: a kick or a disconnect is recorded after the world is gone. */
    protected final Events clientConnectionEvents() {
        return ClientEvents.of(bot(), GameTicks.serverAndClient(serverClient(), GameTicks.server(), bot()::waitTicks),
                evictionReports());
    }

    /**
     * A WINDOW in which one side drives what the other observes — client input the server must
     * judge, server motion the client must render. A window whose subject is the client's own
     * simulation alone (a vanilla client timer, the player's own flight) is
     * {@code bot().waitWorldTicks}; one whose subject and reader are the server alone, with no client
     * input in flight, is {@link GameTicks#advance}.
     */
    protected final void advanceServerAndClient(int ticks) throws Exception {
        GameTicks.serverAndClient(serverClient(), GameTicks.server(), bot()::waitWorldTicks).ticks(ticks);
    }

    /**
     * For a window whose failure is the client losing its world (a disconnect that must not happen),
     * where world ticks would stall and report a stalled clock instead of the window's own verdict.
     */
    protected final void advanceServerAndAllClientTicks(int ticks) throws Exception {
        GameTicks.serverAndClient(serverClient(), GameTicks.server(), bot()::waitTicks).ticks(ticks);
    }

    protected final void advanceWorldAndClient(int dim, int ticks) throws Exception {
        worldAndClient(dim).ticks(ticks);
    }

    protected final Events.Step worldAndClient(int dim) {
        return GameTicks.serverAndClient(serverClient(), GameTicks.world(dim), bot()::waitWorldTicks);
    }

    /**
     * Wait until a chat line the player was actually SHOWN contains {@code needle}, and return that
     * line's own text; or fail naming the link and printing every line the HUD was handed.
     *
     * <p>A chat message is the shape a poll can never see: it is handed to the HUD, counted down and
     * gone, so a reader arriving late cannot tell a message that was shown from one that was never
     * sent. It is also the half of a "the player is told" contract the server's own log cannot
     * reach — a {@code chat_message_sent} record says the server composed and dispatched it, not
     * that it landed on a screen.</p>
     *
     * <p><b>Matched without case, deliberately.</b> A chat line is prose, and its capitalisation
     * belongs to the translation rather than to the contract. A test that pinned the case would fail
     * on a language file edit that broke nothing.</p>
     *
     * <p>Four classes carried a copy of these twenty lines, each saying in its javadoc that it was
     * written locally only because no shared base offered it.</p>
     *
     * @param needle a fragment of the line the player must read, matched ignoring case
     * @param what   a player-facing sentence for what this message means, used in the failure
     * @return the {@code text} of the first matching line — the caller asserts on the line itself
     */
    protected final String awaitClientChat(long mark, String needle, int tickBudget, String what)
            throws Exception {
        String lower = needle.toLowerCase(Locale.ROOT);
        String reply;
        try {
            reply = clientEvents().awaitMatching(mark, "client_chat_received",
                    seen -> firstChatTextContaining(seen, lower) != null,
                    "carrying \"" + needle + "\"", what, tickBudget);
        } catch (AssertionError never) {
            // Which of the silences it was, as an assertion rather than as prose in a message: an
            // absent instrument means nobody was looking, and that must not read as "no such line".
            Events.assertInstrumentRan(clientEvents().since(mark, "client_chat_received"),
                    "client_chat_events", what);
            throw never;
        }
        return firstChatTextContaining(reply, lower);
    }

    /** The {@code text} of the first record in a client chat reply containing {@code lowerNeedle},
     *  or null. The needle is matched against the line's own text, never against the envelope. */
    private static String firstChatTextContaining(String reply, String lowerNeedle) {
        for (String record : Events.records(String.valueOf(reply))) {
            String text = Events.text(record, CHAT_TEXT);
            if (text != null && text.toLowerCase(Locale.ROOT).contains(lowerNeedle)) {
                return text;
            }
        }
        return null;
    }

    private static final String CHAT_TEXT = "text";

    // ── internals ────────────────────────────────────────────────────────────

    /**
     * Liveness ceiling for the failure-path ping. Deliberately NOT the command channel's own
     * timeout, which is two minutes. That is
     * the right budget for a command and a terrible one for "should the rest of this class run",
     * because a HUNG client (socket open, nobody answering) would cost it once per scenario.
     *
     * <p>Five seconds against a round trip measured in milliseconds, still scaled so a genuinely
     * starved client is not mistaken for a corpse.</p>
     */
    private static final int PING_TIMEOUT_MS = 5_000;

    private boolean pingClient() {
        if (shared.client == null) {
            return false;
        }
        return shared.client.bot().isAlive(PING_TIMEOUT_MS);
    }

    private String renderStateBundle(Scenario s) {
        if (s.stateBundle().isEmpty()) {
            return "--- no state bundle declared (Scenario.describeOnFailureWith) ---\n";
        }
        StringBuilder sb = new StringBuilder("--- state bundle ---\n");
        for (String command : s.stateBundle()) {
            String reply;
            try {
                reply = read(command).raw();
            } catch (Throwable t) {
                reply = "<probe failed: " + t + ">";
            }
            sb.append("  ").append(command).append("\n    ").append(reply).append('\n');
        }
        return sb.toString();
    }
}
