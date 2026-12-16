package dev.stannismod.stellurgy.test.server;

import com.github.stannismod.forge.testing.junit.AbstractHeadlessServerTest;
import com.github.stannismod.forge.testing.junit.ClassScope;
import com.github.stannismod.forge.testing.junit.ClassScopeRunner;
import com.github.stannismod.forge.testing.junit.ScopedTest;
import com.github.stannismod.forge.testing.server.RealDedicatedServerHarness;
import com.github.stannismod.forge.testing.server.TestClient;
import dev.stannismod.stellurgy.api.FreeFlightPhysics;
import dev.stannismod.stellurgy.test.*;
import dev.stannismod.stellurgy.test.client.GameDirSeed;
import org.junit.Rule;
import org.junit.rules.TestName;
import org.junit.runner.RunWith;

/**
 * class-scoped harness lifecycle base class.
 *
 * <p>{@link AbstractHeadlessServerTest} starts a fresh dedicated-server JVM
 * per {@code @Test} method (its {@code @Before}/{@code @After} lifecycle),
 * so a class with N independent methods pays N server cold starts.</p>
 *
 * <p>This base class is the opt-in alternative: <strong>one</strong>
 * server JVM is started when the class starts and closed when it ends, by
 * the class run's {@link SharedServerScope} (owned by {@link ClassScopeRunner},
 * so no static holds it). All {@code @Test} methods in the subclass share
 * that harness, so the class pays ONE cold start however many methods it
 * carries. A fixture the whole class shares is kept in {@link #scope()}'s
 * memory, never in a static.</p>
 *
 * <p><b>What a cold start costs, measured 2026-09-21 rather than estimated:</b>
 * a single-class re-run took 74 s of wall clock against 25.7 s of test
 * execution, which leaves <b>~40 s per class</b> once the build tool's own
 * ~10 s is taken off. Across a full unfiltered server tier — 231 classes,
 * 669 tests, 26 m 41 s at 8 parallel forks — test execution is 5 016 s,
 * i.e. <b>39 % of the tier's wall clock; the rest is cold starts</b>. The
 * 174 classes on this base carry 569 of those tests and execute for 716 s
 * between them, against roughly 6 960 s of cold start. <b>So the win this
 * class exists for is real and it is nowhere near taken</b>: one class per
 * subject still means one server per subject, and the median class here
 * runs for 2.4 seconds.</p>
 *
 * <h2>Contract for subclasses</h2>
 *
 * Every {@code @Test} method MUST be:
 *
 * <ol>
 *   <li><b>Position-isolated — ASK for a site, do not choose coordinates.</b>
 *       {@link #site()} hands this scenario its own plot, in the open-air
 *       band, and the clear that follows asserts the volume stays inside
 *       it. <b>This used to read "each method picks a unique BASE_X
 *       offset, or includes a hash of its method name in the position",
 *       and that convention is what {@link #site()} replaced</b>: a
 *       convention is something every method has to remember, and on
 *       2026-09-21 one of them did not. Three scenarios of one class built
 *       at a single hand-picked site, and the second met the first one's
 *       scaffolding — the fixture's tower, its rocket builder and the
 *       creative plug are not taken into an assembled craft, so eight
 *       blocks were left standing where the next scenario built. It had
 *       been silent for as long as the class had existed and surfaced only
 *       once the pre-clear became an assertion.</li>
 *   <li><b>Id-fresh</b>: stations / satellites / rockets created via
 *       probes get auto-allocated ids; subclasses must read the new id
 *       from each create response and not assume a specific id range.</li>
 *   <li><b>No state-leak between methods</b>: a method MUST NOT mutate
 *       state that another method reads as a precondition (e.g. setting
 *       atmosphere density to 0 leaks to all subsequent methods unless the
 *       method puts it back in a {@code finally}, as
 *       {@link AtmosphereOxygenSmokeTest} does).
 *       JUnit 4 does not guarantee method execution order.</li>
 *   <li><b>Probe-only mutations</b>: any direct world-state mutation must
 *       go through the {@code /stellurgytest} probe surface, never through
 *       Bukkit/Forge APIs reflected into the test JVM.</li>
 * </ol>
 *
 * <h2>When NOT to use this base</h2>
 *
 * <p>When a reason on the closed list
 * {@link dev.stannismod.stellurgy.test.contract.OwnBoot.Reason} forces a boot
 * of its own. The class then declares it with
 * {@link dev.stannismod.stellurgy.test.contract.OwnBoot}, and the build holds
 * the declaration. A class whose restart is its subject is a candidate for
 * SPLITTING, never for merging.</p>
 *
 * <p><b>"It has its own config / workDir" is NOT on that list, and never
 * was an axis.</b> When seven client classes were audited for staying off
 * their shared base "because of their config", three wrote no config at
 * all — their justification was a comment — and the four that did wanted
 * one key, the same value twice, and a flag that was already settable at
 * runtime. A constraint written in a comment is second-hand testimony;
 * check it at the source before it keeps a class alone.</p>
 *
 * <h2>Failure isolation</h2>
 *
 * One method's hard crash (e.g. NPE in the server JVM) brings the shared
 * server down. JUnit will report ALL remaining methods in the class as
 * failed against the same root cause. This is the trade-off — keep the
 * shared base only for classes whose methods are stable AND fast.
 */
@RunWith(ClassScopeRunner.class)
@ClassScope(SharedServerScope.class)
public abstract class AbstractSharedServerTest implements ScopedTest<SharedServerScope> {

    /** This class run's server and plots; handed over by the runner before any rule or {@code @Before}. */
    private SharedServerScope scope;

    @Override
    public final void attachScope(SharedServerScope scope) {
        this.scope = scope;
    }

    /** What this class run shares beyond the server itself — a fixture built once for the class. */
    protected final SharedServerScope scope() {
        return scope;
    }

    /**
     * The eviction announcements already made by this test instance's readers of the server log. Per
     * INSTANCE, not per class run: a subclass builds its {@link dev.stannismod.stellurgy.test.Events}
     * in field initialisers, which run in the constructor — before the runner attaches the scope.
     * No assertion reads it; the price is the cadence of the "RING EVICTED" lines.
     */
    private final EvictionReports evictions = new EvictionReports();

    /** Hand this to every {@link dev.stannismod.stellurgy.test.Events} this test builds. */
    protected final EvictionReports evictionReports() {
        return evictions;
    }

    /**
     * The game directory this class's server boots over — declared as keys and texts, not as a file.
     *
     * <p>Default: nothing, a bare directory. Override it when the class's premise is a galaxy declared in
     * {@code planetDefs.xml} or a config read at boot; every scenario of the class stands in it, so
     * scenarios needing two premises are two classes. Asked once, of the first scenario that reaches the
     * server.</p>
     */
    protected void seedGameDirectory(GameDirSeed seed) throws Exception {
        // declared by subclasses that need one; empty is the common case
    }

    /** The shared server's command client. */
    protected final TestClient client() {
        return scope.harness(this).client();
    }

    /** The shared harness. Available for the few cases that need the
     *  RealDedicatedServerHarness API beyond `client()`. */
    protected final RealDedicatedServerHarness harness() {
        return scope.harness(this);
    }

    /**
     * Send a command that OBSERVES to the shared server, and read its reply: a probe verb's object, refusing
     * (naming the command) if the verb did not answer one, or any other command's text. Every command is sent
     * in a role — this, {@link #arrange} or {@link #act}; the server refuses a command its role does not admit.
     *
     * <p>Where the call is a step of the arrangement, say so with {@link Reply#requireOk()}: a reply dropped
     * on the floor cannot say that the step did not happen — a fill into an unloaded world, a force-tick of a
     * tile that is not there and an energy inject into the wrong block all answer an {@code error}, and an
     * unread one lets the scenario go on to measure a world that was never built.</p>
     */
    protected final Reply read(String cmd) throws Exception {
        return Reply.answering(cmd, client().read(cmd));
    }

    /** Send a command that SETS THE SCENE (an arrangement, a build, a decided outcome) — see {@link #read}. */
    protected final Reply arrange(String cmd) throws Exception {
        return Reply.answering(cmd, client().arrange(cmd));
    }

    /** Send a command that CALLS a production entry a player, a tick or a packet would reach — see {@link #read}. */
    protected final Reply act(String cmd) throws Exception {
        return Reply.answering(cmd, client().act(cmd));
    }

    /** This test's {@link #read}, {@link #arrange} and {@link #act}, for a helper that sends in more than one role. */
    protected final ServerCommands commands() {
        return new ServerCommands() {
            @Override
            public Reply read(String command) throws Exception {
                return AbstractSharedServerTest.this.read(command);
            }

            @Override
            public Reply arrange(String command) throws Exception {
                return AbstractSharedServerTest.this.arrange(command);
            }

            @Override
            public Reply act(String command) throws Exception {
                return AbstractSharedServerTest.this.act(command);
            }
        };
    }

    /**
     * What time it is in the GAME, asked of the server.
     *
     * <p>The server's own tick counter. A test that needs to know how long it is willing to wait for
     * something asks here rather than looking at a watch. The implementation is {@link GameTicks}'s;
     * two readers of one clock is exactly one too many.</p>
     */
    protected final long serverTick() throws Exception {
        return GameTicks.read(client(), GameTicks.server());
    }

    /**
     * The largest stretch {@link #slewTo} will wait for a craft's attitude to arrive, in server
     * ticks. Derived, not chosen: the slowest measured full inversion (a roofed cabin in a loaded
     * class run, 25.2 degrees inside 200 ticks) needs about 1 430 ticks for 180, and the budget
     * holds nearly three times that, because the wait is a link on the arrival itself and not a
     * guess at the pace.
     */
    private static final int SLEW_BUDGET_TICKS = 4000;

    /**
     * An attitude at most this far from its target counts as arrived: above the couple of degrees
     * a hovering attitude hold parks at, under every gate a caller of {@link #slewTo} reads off
     * the arrived attitude.
     */
    protected static final double SLEW_ARRIVED_RAD = 0.05;

    /**
     * How long a trail of records must all sit inside the caller's arrival band before the
     * attitude counts as SETTLED on its target, in server ticks. A slew brakes THROUGH its target
     * and can swing past it (measured 2026-12-16: a roll to 180 was matched on its transit by a
     * single-record condition and read back 28 degrees past); a transit spends fewer ticks inside
     * the band than the fastest measured slew — 0.049 rad a tick — takes to cross the widest band
     * a caller reads, about 8, so a trail this long cannot be one.
     */
    private static final int SLEW_SETTLE_TICKS = 100;

    /**
     * Wait for a craft's attitude to SETTLE where the caller has already commanded it, on the
     * record the flight computer's own tick publishes. Nothing announces a slew's end — an
     * attitude hold never decides it has arrived — and the slew does not run on any clock a wait
     * could dose: the substrate's physics steps run on their own wall-clocked thread, so a
     * stretch of game ticks advances the turn by however many physics steps happened to fit in
     * the wall time those ticks took, and no rate measured in game ticks survives into a dose
     * (measured 2026-12-16: across a window bracketed by reads the arc closed 21 times faster per
     * tick than across a pure advance of the same length — the reads give the physics thread wall
     * time the advance loop does not). The record is the computer's own per-tick attitude while a
     * probe hold turns the ship ({@code afc_attitude}, carrying the live quaternion), so the wait
     * links on the arrival itself, at whatever pace the physics actually turns — and the arrival
     * it takes is the SETTLED one, a trail of records all inside the caller's band, because a
     * braking slew crosses its target's band on the way past.
     *
     * @param arrived  tested against every attitude the record carries for THIS ship, normalized
     */
    protected final void slewTo(String shipId, java.util.function.Predicate<FreeFlightPhysics.Quat> arrived,
                                String matching, String why) throws Exception {
        Events attitude = new Events(c -> read(c).raw(),
                ticks -> GameTicks.advance(client(), GameTicks.server(), ticks), evictionReports());
        long mark = attitude.markInstrumented();
        ArrangementFailure.arranged(() -> attitude.awaitMatching(mark, "afc_attitude",
                reply -> settledWithin(reply, shipId, arrived),
                matching, why + " (the hull turns at whatever pace its physics thread actually"
                        + " runs, settles through its target rather than onto it, and the flight"
                        + " computer's own tick publishes the attitude it holds)", SLEW_BUDGET_TICKS));
    }

    /**
     * Whether the ship's probe-held attitudes have ALL been inside the caller's arrival band
     * across the last {@link #SLEW_SETTLE_TICKS} of its records — the witness that the hull has
     * settled on its target and is not merely passing through it.
     */
    private boolean settledWithin(String reply, String shipId,
                                  java.util.function.Predicate<FreeFlightPhysics.Quat> arrived) {
        java.util.List<String> mine = Events.recordsWhereAll(reply, "vsShip", shipId, "via", "probe");
        if (mine.isEmpty()) {
            return false;
        }
        long latest = Long.MIN_VALUE;
        long earliest = Long.MAX_VALUE;
        for (String record : mine) {
            long tick = (long) Events.number(record, "tick");
            latest = Math.max(latest, tick);
            earliest = Math.min(earliest, tick);
        }
        if (latest - earliest < SLEW_SETTLE_TICKS) {
            return false; // not enough of a trail yet to tell settled from passing through
        }
        for (String record : mine) {
            if ((long) Events.number(record, "tick") > latest - SLEW_SETTLE_TICKS) {
                FreeFlightPhysics.Quat q = new FreeFlightPhysics.Quat(
                        Events.number(record, "qw"), Events.number(record, "qx"),
                        Events.number(record, "qy"), Events.number(record, "qz")).normalized();
                if (!arrived.test(q)) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * The shortest-arc angle, in radians, between two attitudes: sign-normalised, so the same
     * rotation read as either of its two quaternions answers the same angle.
     */
    protected static double arcBetween(FreeFlightPhysics.Quat from, FreeFlightPhysics.Quat to) {
        FreeFlightPhysics.Quat err = to.mul(
                new FreeFlightPhysics.Quat(from.w, -from.x, -from.y, -from.z));
        if (err.w < 0.0) {
            err = new FreeFlightPhysics.Quat(-err.w, -err.x, -err.y, -err.z);
        }
        return 2.0 * Math.atan2(Math.sqrt(err.x * err.x + err.y * err.y + err.z * err.z), err.w);
    }

    /** Read an integer field out of {@code /stellurgytest planet info <dim>}
     *  JSON. Asserts the field is present. */
    protected final int planetIntField(int dim, String field) throws Exception {
        return Integer.parseInt(planetInfoField(dim, field));
    }

    /** Read a float/double field out of {@code /stellurgytest planet info <dim>}. */
    protected final double planetFloatField(int dim, String field) throws Exception {
        return Double.parseDouble(planetInfoField(dim, field));
    }

    /** True iff Stellurgy's planet registry knows the given dim, observed via
     *  {@code /ar planet list} (which iterates {@code getRegisteredDimensions()}
     *  &rarr; the underlying {@code dimensionList} keyset). Cannot use
     *  {@code /stellurgytest planet info} here because
     *  {@code DimensionManager.getDimensionProperties} falls back to
     *  {@code overworldProperties} for unknown dims, so the
     *  info probe is incapable of distinguishing "registered" from
     *  "absent" by itself. */
    protected final boolean planetExists(int dim) throws Exception {
        // `stellurgytest dim list` reports `DimensionManager.getRegisteredDimensions()`, the very
        // collection `/ar planet list` iterates, as a list of integers — so `DIM9` cannot match
        // `DIM90` the way a chat line could.
        return DimList.from(c -> read(c).raw()).holds(dim);
    }

    /**
     * One field of a planet-info reply, as text. Absence is the answer, and WHICH answer is the
     * CALLER's: this verb is handed a field name, so it cannot know what a missing one means.
     */
    private String planetInfoField(int dim, String field) throws Exception {
        String src = read("stellurgytest planet info " + dim).raw();
        String value = Reply.of("stellurgytest planet info", src).textOr(field, null);
        if (value == null) {
            throw new AssertionError("field \"" + field + "\" not found in: " + src);
        }
        return value;
    }

    // ---- position isolation, as a MECHANISM ----------------------------------------------------
    //
    // Contract item 1 above ("Position-isolated: each method picks a unique BASE_X offset ... or
    // includes a hash of its method name in the position") was prose, and prose is what every
    // method had to remember. It is now something a method can ASK for: `site()` hands out this
    // scenario's own plot, in the open-air band, and the clear that follows asserts the volume
    // stays inside it.
    //
    // Unique WITHIN THE CLASS is the whole requirement, because each class boots its own server and
    // therefore its own world — which is why the allocator lives in the class run's scope.

    @Rule
    public final TestName scenarioName = new TestName();

    /**
     * Where this class's plots live. Override for a class whose fixtures are wider than a plot, or
     * that must keep coordinates its green runs were taken on.
     */
    protected Plot.Lane lane() {
        return Plot.Lane.DEFAULT;
    }

    /** This scenario's own patch of world — allocated once, never recycled. */
    protected final Plot plot() {
        return scope.plot(getClass().getName() + "#" + scenarioName.getMethodName(), lane());
    }

    /**
     * WHERE THIS SCENARIO'S FIXTURE STANDS. Ask for it; do not choose coordinates.
     *
     * <p>The plot decides WHERE and cannot overlap a sibling's; {@link FixtureSite#openAir} decides
     * the HEIGHT and takes no Y at all; and {@code requireClear} asserts the volume actually cleared
     * lies inside the plot. None of the three is a thing the scenario has to get right.</p>
     */
    protected final FixtureSite site() {
        return plot().site();
    }

    /**
     * This scenario's site, with the FIRST link of its chain already taken: the volume the fixture
     * is about to use — {@code halo} blocks out from the site's footprint, {@code height} blocks up —
     * is asserted EMPTY by the air fill's own {@code placed} count, and refused as an arrangement
     * failure naming what was standing in it otherwise.
     */
    protected final FixtureSite clearedSite(int halo, int height, String what) throws Exception {
        FixtureSite site = site();
        site.requireClear(c -> arrange(c).raw(), halo, height, what);
        return site;
    }
}
