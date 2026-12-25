package dev.stannismod.stellurgy.test.client;

import dev.stannismod.stellurgy.test.*;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import dev.stannismod.stellurgy.test.contract.ServerOnly;
import dev.stannismod.stellurgy.test.contract.Wait;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;

import static org.junit.Assert.*;

/**
 * A player riding a mount aboard a CRUISING ship never loses that mount.
 *
 * <p><b>The report.</b> Above roughly half throttle the client threw the maintainer out of his pilot
 * seat every few seconds and picked him up again, for the whole burn, while the server kept him
 * mounted and the ship flew on. The seat, not the ship, is what became unusable.</p>
 *
 * <p><b>The mechanism.</b> A mount glued to a moving ship outruns the tracking anchor its own
 * {@code EntityTrackerEntry} publishes; once the rider is more than the mount's tracking range from
 * that stale anchor the server stops sending it, the client destroys it, and a passenger whose
 * vehicle was removed is dismounted on the next tick. This test measures BOTH ends in the same
 * samples: the server-side cause (is the rider still in the mount's tracking set, and how far has
 * the anchor fallen behind him) and the client-side consequence ({@code reportRidingEntity} plus the
 * client's own view of the mount entity).</p>
 *
 * <p><b>Why the subject is a PASSENGER mount and not the pilot's seat.</b> Same mechanism, but only
 * this subject can be put under load on demand. A mount bound to a LINKED pilot seat republishes six
 * flight-telemetry floats, and every write re-pins its own anchor - vanilla's third refresh
 * disjunct - so its anchor never goes stale while anything about the flight is changing. Measured on
 * that subject: at 4.075 blocks/tick the lag never exceeded 3.34 blocks against a 16-block range, and
 * no speed the physics mod permits (it freezes a ship at ~223 blocks/s) can close that gap. The
 * pilot's own mount reaches the stale-anchor state the moment he stops working the controls and
 * coasts - which is exactly when the report's log shows the bursts - but a test cannot hold a real
 * ship that quiet on demand. A passenger's chair publishes nothing and is carried by the same deck.</p>
 *
 * <p><b>The stimulus must be HORIZONTAL.</b> Vanilla's visibility test compares X and Z and ignores Y
 * entirely, so the obvious idiom in this suite - hold the throttle and climb - cannot exhibit this at
 * any speed. That is also why taking off from a planet at full throttle is symptom-free: it is
 * {@code fwd=0, vert=1}.</p>
 *
 * <p><b>The instrument carries its own proof.</b> The bot is dismounted on purpose before the cruise
 * and the poll is required to SEE it; and the achieved speed and anchor lag are asserted, so a green
 * cannot mean "the arrangement never loaded the mechanism". Confirmed RED on the clean build at
 * 24/40 samples unseated with a 36.8-block anchor lag, GREEN with the fix at 0/40 and a 41.0-block
 * lag - i.e. the guard held under a HARDER load than the one that broke it.</p>
 *
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class VSRiderKeepsHisMountAtCruiseTest extends AbstractSharedVsClientTest {

    @Override
    protected String subsystem() {
        return "vs-rider-mount-at-cruise";
    }

    private static final String PLAYER_NAME = "player";

    /**
     * The mount is registered with a tracking range of 16 blocks and an anchor republished every 20
     * ticks, so its anchor falls behind by {@code speed x 20} blocks between refreshes: past
     * 16/20 = 0.8 blocks/tick on either horizontal axis it leaves its own box. The cruise must clear
     * that, or the leg proves nothing.
     */
    private static final double EVICTION_THRESHOLD_BLOCKS_PER_TICK = 0.8;

    /** Commanded cruise, blocks/SECOND (the physics velocity unit): 2 blocks/tick, the reported speed. */
    private static final double COMMANDED_SPEED_BLOCKS_PER_SECOND = 40.0;

    /** Minimum world ticks per cruise-speed window; its actual span includes bridge round trips. */
    private static final int SETTLE_SAMPLE_TICKS = 20;

    /**
     * Ticks from the cruise command before its speed is judged. Measured 2026-09-24 in ten-tick
     * samples: 0.58, 1.63, 2.07, 2.00, 2.07, 2.27, 2.00 blocks/tick — at cruise by the third sample
     * (~30 ticks), so sixty is twice that.
     */
    private static final int CRUISE_RAMP_TICKS = 60;

    /** How long the CLIENT is given to perform a seating or a release the server has already done,
     *  in ticks — a ceiling on one round trip. */
    private static final int SEAT_LINK_BUDGET_TICKS = 200;

    /**
     * How close two successive twenty-tick speed readings must be for the cruise to count as STEADY.
     * From the same measurement: at cruise, successive ten-tick readings differed by up to 0.27
     * (sampling quantization — twenty ticks halves it to ~0.13), while the ramp's successive steps
     * were 1.05 and 0.43. 0.2 sits between the two. The 0.002 it replaced was met only when two
     * readings happened to come out identical, on the seventh attempt of a loop.
     */
    private static final double STEADY_TOLERANCE = 0.2;

    /** Four full 20-tick tracking cycles: on the broken build the mount is evicted for roughly half
     *  of every one of them. */
    private static final int OBSERVE_TICKS = 80;
    private static final int POLL_EVERY_TICKS = 2;

    private static double readDouble(String json, String field) {
        double value = Reply.of(json).number(field);
        return value;
    }

    private static int readInt(String json, String key) {
        assertTrue("expected \"" + key + "\" in: " + json, Reply.of(json).has(key));
        return Reply.of(json).integer(key);
    }

    private static boolean readBool(String json, String key) {
        return Reply.of(json).bool(key);
    }

    private boolean riding() throws Exception {
        return bot().reportRidingEntity().get("riding").getAsBoolean();
    }

    private static int readIntOr(String json, String key, int fallback) {
        // absence is the answer, and WHICH answer is the CALLER's: this verb takes the
        // default as an argument, so every call site names what a missing field means there.
        return Reply.of(json).integerOr(key, fallback);
    }

    /**
     * The rider keeps his mount through a coasting horizontal cruise faster than the mount's
     * tracking headroom.
     */
    @RedWitness(member = "MixinEntityTrackerRiderSeesVehicle#ar$aRiderNeverLosesItsVehicle",
            at = "cir.setReturnValue(true);", replacedBy = "",
            fails = "the client threw the rider off his mount", on = "2026-12-07")
    @Test
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(CRUISE_RAMP_TICKS);",
            why = "CRUISE_RAMP_TICKS from the command for the ship to reach its cruise (measured, see the"
                    + " constant); then the cruise is judged ONCE, by the window below.")
    @Wait(shape = Wait.Shape.WINDOW, at = "Window<ShipInfo> firstWindow = Window.over(cruisePose, serverClient(), GameTicks.world(dim),",
            why = "two reads measure the first cruise rate over the world's actual elapsed ticks; the"
                    + " physics velocity controller never decides it has arrived, so no record answers.")
    @Wait(shape = Wait.Shape.WINDOW, at = "Window<ShipInfo> secondWindow = Window.over(cruisePose, serverClient(), GameTicks.world(dim),",
            why = "the next cruise rate, also stamped by the ship's world's clock; the verdict names both.")
    @Wait(shape = Wait.Shape.WINDOW, at = "for (int t = 0; t < OBSERVE_TICKS; t += POLL_EVERY_TICKS) {",
            why = "it COUNTS how many samples of a cruise found the rider unseated, his mount missing or the"
                    + " anchor lagging, plus the WORST lag seen. Every one of those is a statistic over the"
                    + " cruise, and the contract is about the cruise rather than about any tick of it. What it"
                    + " cannot see: a seat lost and regained inside one sampling gap.")
    public void aSeatedRiderNeverLosesTheMountHeIsRidingWhileTheShipCruises() throws Exception {

        // Headless: nobody is near the ship between probe calls, so pin it loaded. This is
        // arrangement only - what is under test is what the client is TOLD about an entity it
        // already has, not whether the ship loads.

        int dim = TransitSetup.empty(c -> arrange(c).raw()).originDim;

        // The cell is a void world, so this is not about escaping terrain — it is about ONE
        // definition of where a fixture stands instead of a 64 nobody chose. The first link still
        // earns its place: it MEASURES that the cell is empty rather than taking the setup probe's
        // word for it.
        //
        // NOT ALLOCATED FROM A PLOT, deliberately. A plot keeps a scenario clear of its siblings in
        // a SHARED world; this craft is alone in a cell made for it, so there is nobody to be kept
        // clear of, and moving it into a region of that dimension whose extent nobody has measured
        // would be a real risk taken for no contract.
        final dev.stannismod.stellurgy.test.FixtureSite site =
                dev.stannismod.stellurgy.test.FixtureSite.openAir(dim, 40, 40);
        int bx = site.x, by = site.y, bz = site.z;
        ShipAssembly built = ShipAssembly.at(site, c -> arrange(c).raw(), c -> act(c).raw(), serverEvents(),
                "with-pilot-seat", 2, 16, "the craft whose rider must stay aboard through the cruise");
        String assembled = built.reply;
        scenario().requireArranged("a with-pilot-seat build must route to a ship, making no rocket: "
                + built, built.madeNoRocket());

        // The seat inside the craft this scenario BUILT, named by the assembler that minted it. The
        // anchored form resolved the yard nearest a point over the whole registry, so it could reach
        // a neighbour's craft — or a blockless crossing remnant — and report seatFound for it. The
        // craft is loaded before the rider is put on it: the link is its own `ship_usable`.
        String durableShipId = ShipIdentity.nameFromAssembly(assembled);
        disposeOfShipAtEnd(durableShipId);
        String scenarioShipId = ShipIdentity.awaitPhysicsIdOf(c -> read(c).raw(), serverEvents(), dim, durableShipId, 200);
        PilotSeat seat = PilotSeat.byId(c -> read(c).raw(), dim, scenarioShipId)
                .requireFound("the pilot seat must be found, or the test is vacuous");
        int seatX = seat.seatX, seatY = seat.seatY, seatZ = seat.seatZ;
        // A WORLD-frame pose, carried through a name lookup into the `space enter` below. Sound
        // here for one reason worth stating in a class whose whole subject is a MOVING hull: the
        // craft has just been assembled at its berth and nothing has commanded it — the cruise is
        // this test's STIMULUS and is not ordered for another eighty lines. The seatX/Y/Z beside it
        // are SUBSPACE and carry no such condition.
        int sx = (int) Math.round(seat.shipWorldX);
        int sy = (int) Math.round(seat.shipWorldY);
        int sz = (int) Math.round(seat.shipWorldZ);

        String health = read("stellurgytest player health").raw();
        Reply nameMReply = Reply.of(health);
        String botName = nameMReply.text(PLAYER_NAME);

        long enterMark = clientEvents().mark();
        scenario().requireArranged("the bot must enter the cell",
                readBool(arrange("stellurgytest space enter " + botName + " " + dim
                        + " " + sx + " " + sy + " " + sz).raw(), "ok"));
        awaitClientDim(enterMark, dim, "the client must follow the bot into the ship's cell");

        // The subject is a mount on a MOVING SHIP whose data-watcher is quiet - a passenger seat,
        // not the pilot's. This is not a detail: a mount bound to a LINKED pilot seat republishes six
        // flight-telemetry floats, and each write re-pins its own tracking anchor, which is vanilla's
        // third refresh disjunct. Measured on that subject: at 4.075 blocks/tick the anchor never fell
        // more than 3.34 blocks behind a 16-block range - the mechanism cannot be put under load at
        // any speed VS will allow. A plain seat one block off the pilot seat resolves no flight
        // computer, publishes nothing, and is carried by the same ship - which is exactly a passenger's
        // chair. It is a real seat BLOCK, set into the craft's shipyard beside the pilot seat: a dummy
        // with no rider stands only on a seat (EntityDummy#seatStands), so one bound to an empty cell
        // removes itself on its first tick, before anybody can be put on it.
        int mountX = seatX + 1, mountY = seatY, mountZ = seatZ;
        String chair = arrange("stellurgytest fill " + dim + " " + mountX + " " + mountY + " " + mountZ
                + " " + mountX + " " + mountY + " " + mountZ + " stellurgy:seat").raw();
        scenario().requireArranged("the passenger seat must be set into the craft beside the pilot seat: "
                + chair, Reply.of(chair).integerOr("placed", 0) == 1);
        // ONE mount. It used to be retried five times ten ticks apart, which would hide WHY a first
        // mount is refused — and a refused mount is the arrangement's own failure, reported with the
        // server's answer. The client's mark goes before it: the link below is this mount's.
        long seatClientMark = clientEvents().mark();
        String mountAt = arrange("stellurgytest vs seat-mount-at " + dim
                + " " + mountX + " " + mountY + " " + mountZ).raw();
        scenario().requireArranged("seat-mount-at must spawn the seat dummy: " + mountAt,
                readBool(mountAt, "ok"));
        int dummyId = readInt(mountAt, "dummyId");
        String mount = arrange("stellurgytest player mount-entity " + dummyId).raw();
        // `mounted` is missing only from the probe's "entity not found" reply, which names
        // `playerDim`, `foundInDim` and `gone` — so absence is the answer: a refused mount, reported
        // with that reply.
        scenario().requireArranged("the bot must mount the pilot-seat dummy: " + mount,
                Reply.of(mount).boolOr("mounted", false));
        // THE CLIENT'S OWN SEATING, as a link. The ten ticks that stood here produced the red whose
        // text is three lines below — "the mount reported success and he is off ten ticks later" —
        // and under four client forks it was replication lag: the server reported him riding a live
        // dummy carrying one passenger while the client had not applied the packet yet.
        awaitClientMount(seatClientMark, "the client must report the bot seated before anything"
                + " else — this whole scenario is about a rider the client is rendering aboard",
                SEAT_LINK_BUDGET_TICKS, "");
        // The same discriminator the mid-transit relog scenario carries, and for the same reason:
        // "he is not seated" is produced BOTH by something removing the dummy under him and by
        // something dismounting him from a dummy that is still there, and this class exists for
        // precisely the contract those two break. `deck-capture <dim> <id>` answers "entity not
        // found" for a removed entity; read only on the failing path.
        if (!riding()) {
            scenario().arrangementFailed("the client must report the bot seated before anything else"
                    + " — the mount reported success and he is off ten ticks later. Whether the seat"
                    + " dummy (entity " + dummyId + ") still EXISTS separates a removal under him"
                    + " from a dismount: mountReply=" + mount
                    + " dummyNow=" + read("stellurgytest vs deck-capture " + dim + " " + dummyId).raw()
                    + " serverSaysRiding=" + read("stellurgytest player riding-of " + botName).raw());
        }

        // The instrument's own proof: it must be able to say FALSE. Without this leg, the cruise
        // assertion below is green on a reporter that is simply stuck on true.
        long offClientMark = clientEvents().mark();
        arrange("stellurgytest player dismount");
        // The control's own far side is a record too: the client LETTING GO is what makes the
        // reporter's FALSE mean something, and ten ticks were the same bet as above in reverse.
        awaitClientDismount(offClientMark, "CONTROL: the client must be able to report NOT riding —"
                + " otherwise the cruise leg below is green on a reporter stuck on true",
                SEAT_LINK_BUDGET_TICKS);
        assertFalse("CONTROL: the client must be able to report NOT riding - otherwise the cruise"
                        + " leg cannot fail", riding());

        // The CLIENT's mark, before the re-seat is ordered: the control below reads the
        // client, and the link is what says the mount reached it. ONE re-seat, for the reason above.
        long reseatClientMark = clientEvents().mark();
        String remountAt = arrange("stellurgytest vs seat-mount-at " + dim
                + " " + mountX + " " + mountY + " " + mountZ).raw();
        scenario().requireArranged("seat-mount-at must spawn the seat dummy again: " + remountAt,
                readBool(remountAt, "ok"));
        mount = arrange("stellurgytest player mount-entity " + readInt(remountAt, "dummyId")).raw();
        // Same reading as the first mount: absence is the answer, a refused mount.
        scenario().requireArranged("the bot must be re-seated after the control: " + mount,
                Reply.of(mount).boolOr("mounted", false));
        // WAS `waitTicks(10)` and a read. The server says it seated him; this reads the
        // CLIENT, and a budget between the two is an assertion about replication speed.
        ridingOnceTheClientHasRemounted(reseatClientMark, CLIENT_REMOUNT_BUDGET_TICKS);
        scenario().requireArranged("seated again before the cruise", riding());

        // ---- STIMULUS: a COASTING horizontal cruise. Three properties, each load-bearing.
        //
        // HORIZONTAL, because vanilla's visibility test reads X and Z and ignores Y entirely: a
        // climb cannot exhibit this at any speed. (That is also why the reported flight over a
        // planet - a vertical take-off - was symptom-free while the same speed in a cell was not.)
        //
        // COASTING, because the mount republishes six flight-telemetry floats and every write
        // dirties its DataWatcher, which is the third disjunct of vanilla's anchor-refresh gate. A
        // pilot who is actively working the controls, or a ship whose speed is still changing,
        // re-pins the tracking anchor every tick and can never be evicted at any speed. The held
        // throttle is therefore set ONCE, to a constant, and the leg then waits for the speed to
        // stop changing. In the report's own log the unseating bursts fall exactly in the seconds
        // where the pilot-input trace is silent - this is that state.
        //
        // NOT at the cell's pose band: Y is irrelevant to the mechanism, and a ship teleported to
        // Y ~ 2,000,000 froze the client outright (measured; a separate defect, ledgered).
        //
        // SUBSTITUTION, named here because a shortcut nobody wrote down is a hole nobody weighs at
        // the go/no-go: a human reaches cruise on his own
        // throttle. This fixture cannot - measured, `with-pilot-seat` tops out at ~0.15 blocks/tick
        // under its own power and no higher-thrust variant exists - so the SPEED is commanded while
        // the throttle stays held. What that replaces is only how the ship gets moving; the mount,
        // the rider, the seat binding and the tracking are all the production objects.
        // The throttle is deliberately NOT held here: measured, a held throttle makes the flight
        // computer fight the commanded velocity and the ship falls to ~0.11 blocks/tick, well under
        // the speed this leg needs. A coasting ship at a commanded constant is both faster and
        // quieter, which is the state the report was flown in.
        // Commanded by the name this scenario has held since the assembly. The identity used to be
        // re-derived here from a bounded read at the seat's reported spot — a second answer to a
        // question already answered, and one a neighbour's craft can give.
        String shipId = scenarioShipId;
        scenario().requireArranged("this scenario's ship must be managed before it is commanded;"
                + " id=" + shipId, ShipInfo.loadedIn(c -> read(c).raw(), dim, shipId));

        String commanded = arrange("stellurgytest vs force-vel-by-id " + dim + " " + shipId
                + " " + COMMANDED_SPEED_BLOCKS_PER_SECOND + " 0 0").raw();
        scenario().requireArranged("the cruise command must reach THIS ship's flight computer: "
                + commanded, readBool(commanded, "commanded"));

        advanceServerAndClient(CRUISE_RAMP_TICKS);
        Window.Read<ShipInfo> cruisePose = () -> ShipInfo.byId(c -> read(c).raw(), dim, shipId);
        Window<ShipInfo> firstWindow = Window.over(cruisePose, serverClient(), GameTicks.world(dim),
                ticks -> advanceWorldAndClient(dim, ticks), SETTLE_SAMPLE_TICKS);
        Window<ShipInfo> secondWindow = Window.over(cruisePose, serverClient(), GameTicks.world(dim),
                ticks -> advanceWorldAndClient(dim, ticks), SETTLE_SAMPLE_TICKS);
        double first = Math.hypot(firstWindow.rate(s -> s.x), firstWindow.rate(s -> s.z));
        double second = Math.hypot(secondWindow.rate(s -> s.x), secondWindow.rate(s -> s.z));
        scenario().requireArranged("the ship must be in a STEADY cruise above "
                + EVICTION_THRESHOLD_BLOCKS_PER_TICK + " blocks/tick - while it is still accelerating"
                + " the mount re-pins its own tracking anchor every tick and nothing can be evicted,"
                + " so an unsettled ship makes this leg unfalsifiable. Speeds over two consecutive "
                + SETTLE_SAMPLE_TICKS + "-tick windows, " + CRUISE_RAMP_TICKS + " ticks after the"
                + " command: " + first + ", " + second + " (steady within " + STEADY_TOLERANCE + ")"
                + "; first=" + firstWindow + "; second=" + secondWindow,
                first > EVICTION_THRESHOLD_BLOCKS_PER_TICK && second > EVICTION_THRESHOLD_BLOCKS_PER_TICK
                        && Math.abs(first - second) < STEADY_TOLERANCE);
        System.out.println("cruise speed windows: " + first + ", " + second
                + "; first=" + firstWindow + "; second=" + secondWindow);

        ShipInfo before = ShipInfo.byId(c -> read(c).raw(), dim, shipId);
        long observationStart = GameTicks.read(serverClient(), GameTicks.world(dim));
        double x0 = before.x, z0 = before.z;
        double px0 = bot().reportState().get("playerX").getAsDouble();
        double pz0 = bot().reportState().get("playerZ").getAsDouble();

        // A transient wants cumulative counters plus a bounded history, never a first/last snapshot:
        // the mount is expected to come and go several times per second. The client's own view of
        // the mount ENTITY is sampled next to the riding flag, because the entity is what the server
        // evicts - if that count never drops, the eviction never happened and the riding flag has
        // nothing to report.
        int notRiding = 0, samples = 0, mountMissing = 0, riderUntracked = 0;
        double maxAnchorLag = 0.0;
        StringBuilder trace = new StringBuilder();
        for (int t = 0; t < OBSERVE_TICKS; t += POLL_EVERY_TICKS) {
            advanceServerAndClient(POLL_EVERY_TICKS);
            samples++;
            boolean seated = riding();
            int mounts = bot().reportEntities("EntityDummy", 64.0).get("count").getAsInt();
            // Server-side CAUSE, sampled next to the client-side consequence: if the rider stops
            // being tracked, or the mount's published anchor drifts past the tracking range, the
            // client is about to lose the mount. Without this the run can only say THAT the seat
            // held, never why - and a green would not distinguish "the guard worked" from "the
            // arrangement never put the mechanism under load".
            String track = read("stellurgytest vs mount-tracking " + dim).raw();
            // absence is the answer for `seatedRider`: the verb writes `{"error":"world not
            // loaded"}` with no fields at all when the dimension is between worlds, which across a
            // jump is exactly the moment this counter exists to describe — and a refusing read
            // there would end the measurement window with a complaint about the instrument.
            // `riderTracks` stays a refusing read on purpose: the producer always writes it on a
            // reply that says `seatedRider` is true, so the `&&` reaches it only where it is
            // there — and a default would quietly turn "not tracked" into "nothing to report".
            if (Reply.of(track).boolOr("seatedRider", false)
                    && !readBool(track, "riderTracks")) {
                riderUntracked++;
            }
            double lagX = Events.number(track, "anchorLagX");
            double lagZ = Events.number(track, "anchorLagZ");
            if (!Double.isNaN(lagX)) {
                maxAnchorLag = Math.max(maxAnchorLag, lagX);
            }
            if (!Double.isNaN(lagZ)) {
                maxAnchorLag = Math.max(maxAnchorLag, lagZ);
            }
            if (!seated) {
                notRiding++;
            }
            if (mounts == 0) {
                mountMissing++;
            }
            trace.append(seated ? (mounts == 0 ? 'M' : '.') : (mounts == 0 ? 'X' : 'x'));
        }
        System.out.println("[#163] seated/mount trace ('.' seated+mount present, 'x' unseated,"
                + " 'M' mount gone, 'X' both): " + trace);

        ShipInfo after = ShipInfo.byId(c -> read(c).raw(), dim, shipId);
        long observationTicks = GameTicks.read(serverClient(), GameTicks.world(dim)) - observationStart;
        double shipDX = after.x - x0, shipDZ = after.z - z0;
        double shipTravel = Math.hypot(shipDX, shipDZ);
        double perTickX = Math.abs(shipDX) / observationTicks;
        double perTickZ = Math.abs(shipDZ) / observationTicks;
        double fastestAxis = Math.max(perTickX, perTickZ);
        double playerTravel = Math.hypot(
                bot().reportState().get("playerX").getAsDouble() - px0,
                bot().reportState().get("playerZ").getAsDouble() - pz0);

        String measured = " [ship " + shipTravel + " blocks over " + observationTicks + " actual ticks ="
                + fastestAxis + "/tick on its fastest axis (x=" + perTickX + ", z=" + perTickZ + ");"
                + " client player travelled " + playerTravel + " blocks; " + samples + " samples,"
                + " " + notRiding + " unseated, " + mountMissing + " with the mount gone,"
                + " " + riderUntracked + " with the rider NOT in the mount's tracking set,"
                + " worst anchor lag " + maxAnchorLag + " blocks vs a 16-block range]";
        System.out.println("[#163] measured:" + measured);

        // Both checked BEFORE the verdict. A ship that did not cruise, or a mount that did not
        // carry the player with it, makes the poll below unfalsifiable - and that is an
        // arrangement failure, not a passing build.
        scenario().requireArranged("the ship must cruise faster than the mount's own tracking headroom"
                + " (" + EVICTION_THRESHOLD_BLOCKS_PER_TICK + " blocks/tick) or this leg cannot"
                + " exhibit the fault." + measured,
                fastestAxis > EVICTION_THRESHOLD_BLOCKS_PER_TICK);
        scenario().requireArranged("the seated player must TRAVEL WITH the ship - a mount that stays"
                + " put keeps its tracking anchor fresh, so nothing here could ever be evicted and"
                + " the leg would pass on any build." + measured,
                playerTravel > shipTravel * 0.5);

        assertEquals("the client threw the rider off his mount " + notRiding + " of " + samples
                + " samples while the ship cruised:"
                + " a rider must never lose the vehicle he is riding." + measured,
                0, notRiding);
    }

    // --- a pilot is shown on his seat (C30 ENT-7, ENT-8) -------------------------------------------

    /**
     * How far beyond the launchpad's footprint the pilot-seat fixture reaches: its assembler and its
     * structure tower each stand one block outside the pad (the fixture's own layout).
     */
    private static final int SEAT_FIXTURE_HALO = 1;

    /**
     * How far above the site the pilot-seat fixture and its seated pilot reach: the structure tower's
     * top course is the site plus six, and a pilot seated on the seat (the site plus five) has his head
     * near the site plus seven; eight covers both.
     */
    private static final int SEAT_FIXTURE_HEIGHT = 8;

    /**
     * How far the craft is lifted off its pad before it flies. The TEST'S OWN: enough that no part of
     * the hull is in contact with the pad, whose contact tips an asymmetric hull (the lift's own
     * javadoc), and small against the room the open-air band leaves above the site.
     */
    private static final int SEAT_LIFT_CLEARANCE_BLOCKS = 10;

    /**
     * How long the pilot holds his vertical key, in ticks of the craft's world. An EXPERIMENT: the dose
     * that makes the craft fly. Forty ticks is two thirds of the setpoint's full sweep
     * ({@code FA_SETPOINT_MAX_SPEED / SETPOINT_RAMP} = 60 ticks), so the craft is still accelerating at
     * release and its pose changes on every tick of the window — which is what makes a rider a tick
     * behind his seat distinguishable from one on it.
     */
    private static final int SEAT_CLIMB_DOSE_TICKS = 40;

    /**
     * How many client ticks of the window the craft must have MOVED on for the verdict to mean anything,
     * and by how much. A still craft shows a rider a tick behind his seat at the seat exactly, so ticks
     * on which the seat's image did not move are ticks on which the verdict cannot fail. Half the dose is
     * far below what a forty-tick climb gives and far above zero; a tenth of a block per tick is below
     * the ramp's first full tick (0.05 + 0.05 blocks/tick) and above float noise.
     */
    private static final int SEAT_MIN_MOVING_TICKS = SEAT_CLIMB_DOSE_TICKS / 2;
    private static final double SEAT_MOVED_BLOCKS = 0.1;

    /**
     * How far a rider may stand from his seat's image plus vanilla's seating offset and still be ON it,
     * in blocks: double rounding of world coordinates of a few hundred, and nothing else. A rider placed
     * through a pose a tick old is a whole tick's travel — at least {@link #SEAT_MOVED_BLOCKS} on every
     * tick the verdict counts — away.
     */
    private static final double SEAT_ON_HIS_SEAT_BLOCKS = 1.0e-6;

    /**
     * A seated pilot, on a craft in flight, stands exactly where his seat is on every tick, on both sides
     * (C30 ENT-8), and the physics substrate's carry of bodies that touched a hull never acts on him (C30
     * ENT-7: a rider is placed by his vehicle alone).
     *
     * <p><b>Where it reads.</b> At the HEAD of each side's tick, the state the previous tick left:
     * {@code seat_rider_shown} on the client — every frame since the last tick has drawn the rider toward
     * his current position and the craft toward its current pose, so these are what the pilot sees both
     * arrive at — and {@code seat_rider_placed} on the server, where his position is what the tracker
     * sends and the next tick starts from. Each takes the rider and the seat block's image through the
     * craft's current pose on that side in one read. A rider glued to the pose BEFORE the end-of-tick
     * advance stands a whole tick's travel below a climbing seat.</p>
     *
     * <p><b>Why the craft has a DECK.</b> The substrate arms its carry of a body only when the body's own
     * move meets the hull, and a pilot on a seat over open air never meets it — with the seat's disarm
     * removed, the carry stayed unarmed through a whole climb (2026-10-17), so on that craft the ENT-7
     * verdict could not go red. A seated rider stands 0.15 below the bottom of his seat's block (the seat
     * entity sits 0.2 into it, vanilla seats a player 0.35 below his vehicle), so over a deck his box
     * meets the deck's top on every move — the shape of a real cockpit, and the one the carry arms on.
     * The carry's state is read off the rider at the head of his seat's update ({@code dummy_glue}'s
     * {@code riderDrag}): the substrate applies it at the end of a tick, after the seat's
     * {@code updatePassenger}, so a carry still held there is one the seat did not disarm.</p>
     *
     * <p><b>It does not see</b>: the input pipeline into the seat — a probe binds the seat and seats him,
     * and the climb is the pilot's key; and the frame mathematics of the seat's image, which the
     * instruments compute with the same function the seat is glued with — this sees WHEN and by WHOM he
     * is placed. It stages one region: a straight vertical climb of an upright craft, so a rotating
     * craft's carry of the rider's YAW is not visited.</p>
     */
    @Test
    @dev.stannismod.stellurgy.test.contract.Pins({"ENT-7", "ENT-8"})
    @dev.stannismod.stellurgy.test.contract.Regions(of = "ENT-8", value = "bound seat")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "ClientDeckFollowsItsShip#afterTheShipsHaveMoved",
            at = "EntityDummy.followBoundSeats(Minecraft.getMinecraft().world);", replacedBy = "",
            fails = "a seated pilot must be shown exactly where his seat is shown on the client", on = "2026-10-17",
            verdict = "ENT-8 on the client")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "DeckFollowsItsShip#afterTheShipsHaveMoved",
            at = "dev.stannismod.stellurgy.entity.EntityDummy.followBoundSeats(event.world);", replacedBy = "",
            fails = "a seated pilot must be placed exactly where his seat is placed on the server", on = "2026-10-17",
            verdict = "ENT-8 on the server")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "EntityDummy#updatePassenger",
            at = "VSIntegration.suppressShipDrag(passenger);", replacedBy = "",
            fails = "a seated pilot must be placed by his seat alone (C30 ENT-7)", on = "2026-10-17",
            verdict = "ENT-7")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "liftClearOfThePad(craft.physicsId, SEAT_LIFT_CLEARANCE_BLOCKS);",
            why = "the lift is arrangement whose own stretches are claimed and gated on it; nothing read after"
                    + " it here is a reading of its settle — the next read is the seat, which the lift carries")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "climbOnPilotKey(0, SEAT_CLIMB_DOSE_TICKS,",
            why = "the dose IS the experiment: the craft must fly for the placed positions of a rider and"
                    + " his seat to be able to differ at all, and the windows read after it are the flight")
    public void aSeatedPilotIsShownOnHisSeatOnEveryTickOfAFlight() throws Exception {
        FixtureSite site = site();
        Events.Probe arranging = c -> arrange(c).raw();
        String what = "a piloted craft whose seated pilot is watched against his seat in flight";
        Reply fixture = AssembledCraft.lay(site, arranging, "with-pilot-deck", SEAT_FIXTURE_HALO,
                SEAT_FIXTURE_HEIGHT, what);
        AssembledCraft craft = AssembledCraft.assemble(site, c -> act(c).raw(), serverEvents(), fixture, what);
        disposeOfShipAtEnd(craft.physicsId);
        liftClearOfThePad(craft.physicsId, SEAT_LIFT_CLEARANCE_BLOCKS);

        int seatId = SeatMount.onShip(c -> arrange(c).raw(), 0, craft.physicsId)
                .requireSeatFound(what).requireDummyId();
        long seating = clientEvents().mark();
        Reply mounted = arrange("stellurgytest player mount-entity " + seatId);
        scenario().requireArranged("the pilot must be seated on his craft's pilot seat: " + mounted,
                mounted.ok());
        awaitClientMount(seating, "the client must seat the pilot on the craft's pilot seat before his"
                + " flight is watched", SEAT_LINK_BUDGET_TICKS, "");

        long flight = clientEvents().mark();
        long serverFlight = serverEvents().markInstrumented();
        climbOnPilotKey(0, SEAT_CLIMB_DOSE_TICKS, "the pilot's held vertical key must reach his craft's"
                + " flight computer, or the craft does not fly and nothing below can differ");

        assertOnHisSeat("client", "shown", clientEvents().since(flight, "seat_rider_shown"),
                "seat_rider_shown_events", seatId);
        assertOnHisSeat("server", "placed", serverEvents().since(serverFlight, "seat_rider_placed"),
                "seat_rider_placed_events", seatId);

        String glue = clientEvents().since(flight, "dummy_glue");
        Events.assertInstrumentRan(glue, "dummy_glue_events", "the rider's carry state must be observed at"
                + " all before its absence can be read");
        java.util.List<String> seatUpdates = Events.recordsWhere(glue, "e", String.valueOf(seatId));
        int ridden = 0;
        int carried = 0;
        String firstCarried = null;
        for (String update : seatUpdates) {
            com.google.gson.JsonElement riderDrag = new com.google.gson.JsonParser().parse(update)
                    .getAsJsonObject().get("riderDrag");
            if (riderDrag == null || !riderDrag.isJsonObject()) {
                // an update of the seat with nobody on it carries no rider to have carried
                continue;
            }
            ridden++;
            com.google.gson.JsonObject drag = riderDrag.getAsJsonObject();
            if (drag.get("addedVelX").getAsDouble() != 0.0 || drag.get("addedVelY").getAsDouble() != 0.0
                    || drag.get("addedVelZ").getAsDouble() != 0.0) {
                carried++;
                if (firstCarried == null) {
                    firstCarried = update;
                }
            }
        }
        System.out.println("[seat-rider] ridden seat updates=" + ridden + " carried=" + carried);
        scenario().requireArranged("the pilot's seat must have been updated with him on it during the"
                + " flight, or nothing says what carried him: " + glue, ridden >= SEAT_MIN_MOVING_TICKS);
        assertEquals("a seated pilot must be placed by his seat alone (C30 ENT-7): the physics substrate"
                        + " held a carry for him on " + carried + " of " + ridden + " of his seat's"
                        + " updates, first " + firstCarried,
                0, carried);
    }

    /**
     * The verdict of ENT-8 on one side: over the window's records of THIS seat's rider, on every tick his
     * craft moved, he stands at his seat's image plus vanilla's seating offset.
     *
     * @param side  which side's records these are, for the message
     * @param verb  what that side does with his position, for the message
     */
    private void assertOnHisSeat(String side, String verb, String window, String instrument, int seatId)
            throws Exception {
        Events.assertInstrumentRan(window, instrument, "the " + side + "'s view of a seated rider against"
                + " his seat must be observed at all before it can be read as on his seat");
        java.util.List<String> samples = Events.recordsWhere(window, "mount", String.valueOf(seatId));
        int moving = 0;
        int offSeat = 0;
        double worstOff = 0.0;
        String firstOff = null;
        double lastSeatX = Double.NaN;
        double lastSeatY = Double.NaN;
        double lastSeatZ = Double.NaN;
        for (String sample : samples) {
            Reply s = Reply.of(sample);
            scenario().requireArranged("the " + side + " must find the pilot's seat on his craft on every"
                    + " tick of the flight: " + sample, s.bool("seatFound"));
            double seatX = s.number("seatX");
            double seatY = s.number("seatY");
            double seatZ = s.number("seatZ");
            if (!Double.isNaN(lastSeatX) && Math.sqrt((seatX - lastSeatX) * (seatX - lastSeatX)
                    + (seatY - lastSeatY) * (seatY - lastSeatY)
                    + (seatZ - lastSeatZ) * (seatZ - lastSeatZ)) >= SEAT_MOVED_BLOCKS) {
                moving++;
                double dx = s.number("riderX") - seatX;
                double dy = s.number("riderY") - (seatY + s.number("offsetY"));
                double dz = s.number("riderZ") - seatZ;
                double off = Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (off > SEAT_ON_HIS_SEAT_BLOCKS) {
                    offSeat++;
                    if (firstOff == null) {
                        firstOff = sample;
                    }
                }
                worstOff = Math.max(worstOff, off);
            }
            lastSeatX = seatX;
            lastSeatY = seatY;
            lastSeatZ = seatZ;
        }
        System.out.println("[seat-rider] " + side + " samples=" + samples.size() + " moving=" + moving
                + " offSeat=" + offSeat + " worstOff=" + worstOff);
        scenario().requireArranged("the craft must FLY under the pilot for " + SEAT_MIN_MOVING_TICKS
                + " " + side + " ticks of the window, or a rider a tick behind his seat would be " + verb
                + " on it: it moved on " + moving + " of " + samples.size() + " ticks: " + samples,
                moving >= SEAT_MIN_MOVING_TICKS);
        assertEquals("a seated pilot must be " + verb + " exactly where his seat is " + verb + " on the "
                        + side + ", on every tick his craft moves (C30 ENT-8): on " + offSeat + " of " + moving
                        + " such ticks he was not, worst " + worstOff + " blocks off, first " + firstOff,
                0, offSeat);
    }

    // -- a player riding a mount the deck holds (C30 ENT-8, held mount) --------------------------------

    /** The roll the deck is turned to under him: past the substrate's ~40° standing limit. */
    private static final double MOUNT_ROLL_DEG = 60.0;

    /** How far the held roll may park from {@link #MOUNT_ROLL_DEG}, as the deck-up vector's world Y. */
    private static final double MOUNT_ROLL_UP_Y_TOLERANCE = 0.02;

    /** Server ticks the attitude hold is given to roll the deck: a converging slew, read once after as a premise. */
    private static final int MOUNT_ROLL_SLEW_TICKS = 200;

    /**
     * How far off the deck's top face his client may show the pig: the attitude hold hunts by about a
     * milliradian under a deck point a few blocks from the craft's middle, and the client draws a mob a few
     * ticks behind the server's positions; both are hundredths of a block. A pig the deck let go hangs where
     * the deck left it, a block and more off the face of a deck rolled 60°.
     */
    private static final double MOUNT_ON_THE_DECK = 0.1;

    /** Server ticks the deck is given to take the pig put on its top face: a deadline on the record. */
    private static final int MOUNT_TAKEN_TICKS = 100;

    /** Client ticks his client is given to put him on the pig: a deadline on the record. */
    private static final int MOUNT_LINK_TICKS = 100;

    /**
     * A player riding a pig the deck holds keeps riding it while the deck rolls to {@link #MOUNT_ROLL_DEG}, and
     * his own client shows the pig standing on the deck's top face, where the deck holds it.
     *
     * <p>Being ridden hands the RIDER to its vehicle, never the vehicle to the world (C30 ENT-1, ENT-8): the
     * server's deck holds the pig and re-images it through the craft's pose each tick; his client draws the pig
     * from the positions the server sends, and him on it. A pig, not a horse: an untamed horse throws its
     * rider. Its AI is off and it is put on the deck's face, not over it, so it never walks off the deck.</p>
     *
     * <p>Mechanics test: a probe builds the craft, puts the pig on its deck, the player beside it, and him on
     * the pig. Does not see: a player mounting by his own right-click, a mount he steers, what is drawn.</p>
     */
    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.advanceWorld(serverClient(), 0, MOUNT_ROLL_SLEW_TICKS);",
            why = "a slew converges and nothing announces its end, so the stretch is spent in full and the attitude"
                    + " read once after it, as a premise")
    @ServerOnly(at = "GameTicks.advanceWorld(serverClient(), 0, MOUNT_ROLL_SLEW_TICKS);",
            why = "the roll is a server command to the flight computer; the read after it is the server's ship report")
    @RedWitness(member = "DeckFrameTick#admissible", at = "entity.isDead ||",
            replacedBy = "entity.isDead || entity.isBeingRidden() ||",
            fails = "the deck must hold the pig he rides", on = "2026-10-29")
    @Pins("ENT-8")
    @Regions(of = "ENT-8", value = {"held mount"})
    @Test
    public void aPlayerRidingAPigADeckHoldsRidesItOnTheDeckWhileTheDeckRolls() throws Exception {
        Events server = serverEvents();
        long spawnMark = server.markInstrumented();
        ShipAssembly built = ShipAssembly.at(site(), c -> arrange(c).raw(), c -> act(c).raw(), server,
                "with-pilot-deck", 4, 14, "the craft whose deck holds the pig, and the roll's sweep");
        scenario().requireArranged("the pilot-deck build must route to a ship: " + built, built.madeNoRocket());
        String shipId = awaitShipSpawned(server, spawnMark, "the press must make a ship of the pilot-deck build");
        awaitShipUsable(server, spawnMark, shipId);
        PilotSeat seat = PilotSeat.byId(c -> read(c).raw(), 0, shipId)
                .requireFound("the seat locates the deck in subspace");

        long putMark = server.markInstrumented();
        double[] at = deckToWorld(shipId, seat, 1.5, 0.0, -0.5);
        int pig = Reply.of(arrange("stellurgytest vs drop-living 0 minecraft:pig " + at[0] + " " + at[1] + " "
                + at[2]).raw()).integer("entityId");
        server.awaitRecordWithFields(putMark, "deck_entered", "the deck must take the pig put on its face",
                MOUNT_TAKEN_TICKS, "e", String.valueOf(pig));

        double[] beside = deckToWorld(shipId, seat, 2.5, 0.5, 1.5);
        landOnTheDeckUnderGateWatch(clientEvents().mark(), server.mark(), shipId,
                "the player put on the deck beside the pig", MOUNT_LINK_TICKS, 40, beside[0], beside[1], beside[2]);
        closeDeckGateWindow();
        long clientMark = clientEvents().mark();
        scenario().requireArranged("the player must be put on the pig",
                arrange("stellurgytest player mount-entity " + pig).ok());
        JsonObject riding = awaitClientMount(clientMark, "his client must put him on the pig", MOUNT_LINK_TICKS, "");
        scenario().requireArranged("his client must have him on the pig: " + riding,
                riding.get("riding").getAsBoolean() && riding.get("entityId").getAsInt() == pig);

        double half = Math.toRadians(MOUNT_ROLL_DEG) / 2.0;
        scenario().requireArranged("the attitude hold must accept the roll", arrange("stellurgytest vs point-by-id 0 "
                + shipId + " " + Math.cos(half) + " " + Math.sin(half) + " 0.0 0.0").bool("commanded"));
        GameTicks.advanceWorld(serverClient(), 0, MOUNT_ROLL_SLEW_TICKS);
        double upY = ShipInfo.of(shipInfoById(shipId)).upY();
        scenario().requireArranged("the deck must be held at " + MOUNT_ROLL_DEG + " degrees of roll (deck-up world Y "
                + upY + ")", Math.abs(upY - Math.cos(Math.toRadians(MOUNT_ROLL_DEG))) <= MOUNT_ROLL_UP_Y_TOLERANCE);

        Reply held = read("stellurgytest vs player-ship-data 0 " + pig + " " + shipId);
        JsonObject shown = bot().reportRidingEntity();
        double[] onDeck = worldToDeck(shipId, seat, shown.get("posX").getAsDouble(), shown.get("posY").getAsDouble(),
                shown.get("posZ").getAsDouble());
        String evidence = " the pig on his client at " + onDeck[0] + ", " + onDeck[1] + ", " + onDeck[2]
                + " from the seat's corner on the deck's axes; his client: " + shown + "; the server: " + held;
        assertTrue("the deck must hold the pig he rides;" + evidence, shipId.equals(held.textOr("deckHeldBy", "none")));
        assertTrue("he must still ride the pig on his client;" + evidence,
                shown.get("riding").getAsBoolean() && shown.get("entityId").getAsInt() == pig);
        assertTrue("his client must show the pig on the deck's top face;" + evidence,
                Math.abs(onDeck[1]) <= MOUNT_ON_THE_DECK);
    }

    /**
     * A rider's own vanilla travel keeps his pig on a rolled deck. Mounting is arranged by id;
     * steering is the real client's carrot-in-hand path, not a probe movement. Does not test
     * right-click mounting or rendered pixels. The deck is parked before the control window so
     * deck-relative displacement measures travel rather than the attitude controller's slew.
     * One excessive wire claim then exercises actual refusal/correction. A displaced legacy world
     * target leaves the real canonical correction intact and makes its coordinate basis observable.
     * A duplicate of that actual correction is delivered after changing mounts; it must not move
     * the new locally controlled recipient, even though vanilla would otherwise apply it there.
     * Before the original correction, one actual floor chunk is unloaded on the client. Its real
     * server snapshot is delayed separately: no correction may write until those field data arrive.
     */
    @RedWitness(member = "MixinClientPassengerDeckHandoff#stellurgy$afterPassengerHandoff",
            at = "handoff.applyToLocalController(vehicle);", replacedBy = "",
            fails = "a control handoff must restore the server's canonical deck point", on = "2026-11-28")
    @RedWitness(member = "MixinServerVehicleDeckMovement#stellurgy$decodeVehiclePoint",
            at = "coordinates.stellurgy$setVehicleWorldPosition(world[0], world[1], world[2]);", replacedBy = "",
            fails = "the server must accept the steered mount at the client's deck point", on = "2026-11-28")
    @RedWitness(member = "MixinClientVehicleDeckCorrection#stellurgy$decodeVehicleCorrection",
            at = "coordinates.stellurgy$setVehicleWorldPosition(world[0], world[1], world[2]);", replacedBy = "",
            fails = "the client must apply the server correction at the same deck point", on = "2026-11-28")
    @RedWitness(member = "MixinClientVehicleDeckCorrection#stellurgy$decodeVehicleCorrection",
            at = "if (!correction.matchesVehicle(vehicle)) {", replacedBy = "if (Boolean.FALSE) {",
            fails = "a locally steered pig must keep its feet on the deck at every early step", on = "2026-11-28")
    @RedWitness(member = "MixinClientVehicleDeckCorrection#stellurgy$decodeVehicleCorrection",
            at = "if (!DeckVehicleCorrections.fieldDataKnown(vehicle, correction.shipId(), new double[]{point.x, point.y, point.z})) {",
            replacedBy = "if (Boolean.FALSE) {", fails = "a locally steered pig must keep its feet on the deck at every early step", on = "2026-11-28")
    @RedWitness(member = "DeckFrameTick#update",
            at = "if (DeckVehicleCorrections.holdMovement(entity)) return true;", replacedBy = "",
            fails = "a pending vehicle correction must keep its current deck point while field data is unknown", on = "2026-11-28")
    @RedWitness(member = "DeckVehicleCorrections#receive",
            at = "if (sequence <= placement.stellurgy$latestClientPlacementIntent()) return false;",
            replacedBy = "if (Boolean.FALSE) return false;", fails = "a locally steered pig must keep its feet on the deck at every early step", on = "2026-11-28")
    @RedWitness(member = "DeckVehicleCorrections#clientTick",
            at = "deliver.accept(current.packet);", replacedBy = "",
            fails = "the actual client correction position-write must execute", on = "2026-11-28")
    @RedWitness(member = "DeckVehicleCorrections#applied", at = "state.finish(\"taken\");", replacedBy = "",
            fails = "a recovered vehicle correction must end once as TAKEN", on = "2026-11-28")
    @RedWitness(member = "DeckVehicleCorrections#finish", at = "pending = null;", replacedBy = "",
            fails = "a completed vehicle correction must not publish another outcome after later control changes", on = "2026-11-28")
    @Pins({"ENT-8", "HOLD-4"})
    @Regions(of = "ENT-8", value = {"held mount"})
    @Test
    public void aPlayerSteeringAPigOnARolledDeckKeepsItsFeetOnTheDeck() throws Exception {
        exerciseRolledSteeredMountProtocol(MountProtocolEnding.APPLIED);
    }

    /** Missing data must not turn an expired correction into a later placement. No rendered-pixel claim. */
    @RedWitness(member = "DeckVehicleCorrections#clientTick",
            at = "if (--current.ticksLeft <= 0) {", replacedBy = "if (Boolean.FALSE) {",
            fails = "a locally steered pig must keep its feet on the deck at every early step", on = "2026-11-28")
    @RedWitness(member = "DeckVehicleCorrections#receive",
            at = "if (sequence <= placement.stellurgy$latestClientPlacementIntent()) return false;",
            replacedBy = "if (Boolean.FALSE) return false;",
            fails = "a locally steered pig must keep its feet on the deck at every early step", on = "2026-11-28")
    @RedWitness(member = "DeckVehicleCorrections#finish", at = "pending = null;", replacedBy = "",
            fails = "a locally steered pig must keep its feet on the deck at every early step", on = "2026-11-28")
    @Pins("HOLD-4")
    @Test
    public void anExpiredMountCorrectionNeverReopensWhenItsFieldDataArrives() throws Exception {
        exerciseRolledSteeredMountProtocol(MountProtocolEnding.EXPIRED);
    }

    /** Two complete passenger transactions, with no intervening correction clock tick. */
    @RedWitness(member = "MixinClientPassengerDeckHandoff#stellurgy$afterPassengerHandoff",
            at = "dev.stannismod.stellurgy.integration.vs.DeckBoarding.controllerChanged(vehicle);", replacedBy = "",
            fails = "losing the controller must end the waiting correction before the same driver returns", on = "2026-11-28")
    @Pins("HOLD-2")
    @Test
    public void losingAndRegainingTheSameDriverVoidsTheWaitingMountCorrection() throws Exception {
        exerciseRolledSteeredMountProtocol(MountProtocolEnding.CONTROLLER_CHANGED);
    }

    @RedWitness(member = "DeckVehicleCorrections#positionWritten", at = "state.finish(\"void-result-written\");", replacedBy = "",
            fails = "a foreign placement must end the pending correction once as VOID", on = "2026-11-28")
    @Pins("HOLD-4")
    @Test
    public void aForeignPlacementEndsTheWaitingMountCorrectionOnce() throws Exception {
        exerciseRolledSteeredMountProtocol(MountProtocolEnding.FOREIGN_PLACEMENT);
    }

    @RedWitness(member = "DeckBoarding#controllerChanged",
            at = "if (slot != null) finishPendingSeed(body, slot, \"void-controller-changed\");", replacedBy = "",
            fails = "controller loss must end the pending mount restore before the driver returns", on = "2026-11-28")
    @RedWitness(member = "DeckBoarding#finishPendingSeed", at = "if (!slot.ended) {", replacedBy = "if (Boolean.TRUE) {",
            fails = "the returned driver and real old handoff must not reopen the ended restore", on = "2026-11-28")
    @Pins("HOLD-2")
    @Test
    public void losingAndRegainingTheSameDriverEndsAPendingMountRestoreOnce() throws Exception {
        exerciseRolledSteeredMountProtocol(MountProtocolEnding.SEED_CONTROLLER_CHANGED);
    }

    @RedWitness(member = "MixinClientVehicleDeckCorrection#stellurgy$decodeVehicleCorrection",
            at = "if (world == null) { DeckVehicleCorrections.awaitData(vehicle); ci.cancel(); return; }",
            replacedBy = "if (world == null) { ci.cancel(); return; }",
            fails = "a pending vehicle correction must keep its world point while its ship pose is unavailable", on = "2026-11-28")
    @Pins("HOLD-4")
    @Test
    public void aMountCorrectionWaitsForItsClientShipPoseToReturn() throws Exception {
        exerciseRolledSteeredMountProtocol(MountProtocolEnding.POSE_RECOVERED);
    }

    @RedWitness(member = "MixinEntityDeckHeld#stellurgy$notePassengerChange",
            at = "DeckFrameTick.endMountControlIfPassengerChanged((Entity) (Object) this);", replacedBy = "",
            fails = "a new server control interval must publish a newer placement request", on = "2026-11-28")
    @RedWitness(member = "DeckFrameTick#mountControlIntent",
            at = "if (episode.mountControlDriver == null || episode.mountControlDriver.get() != driver) {",
            replacedBy = "if (Boolean.TRUE) {", fails = "a passenger refresh must retain its existing control request", on = "2026-11-28")
    @Pins("HOLD-4")
    @Test
    public void aNewServerControlIntervalGetsANewRequestButARefreshKeepsIt() throws Exception {
        exerciseRolledSteeredMountProtocol(MountProtocolEnding.SERVER_CONTROL_CYCLE);
    }

    @RedWitness(member = "ServerVehiclePlacements#acceptInput",
            at = "if (observed < state.sequence) {",
            replacedBy = "if (observed < state.sequence) return true; if (Boolean.FALSE) {",
            fails = "observe the actual old movement packet after the real intervening server result", on = "2026-11-28")
    @Pins({"ENT-4", "HOLD-3"})
    @Test
    public void anOldVehicleMoveDoesNotUndoAServerResultWrittenBeforeReplay() throws Exception {
        exerciseRolledSteeredMountProtocol(MountProtocolEnding.SERVER_FOREIGN_RESULT);
    }

    @RedWitness(member = "DeckVehicleCorrections#worldUnloaded", at = "of(world).finish(\"void-world-unloaded\");", replacedBy = "",
            fails = "world unload must end its original waiting vehicle correction", on = "2026-12-07")
    @Pins({"HOLD-2", "HOLD-4"})
    @Test
    public void unloadingTheWorldEndsItsWaitingVehicleCorrection() throws Exception {
        exerciseRolledSteeredMountProtocol(MountProtocolEnding.WORLD_UNLOADED);
    }

    @RedWitness(member = "DeckVehicleCorrections.Pending#valid",
            at = "&& (!(current instanceof EntityLivingBase) || ((EntityLivingBase) current).isEntityAlive())", replacedBy = "",
            fails = "a locally steered pig must keep its feet on the deck at every early step", on = "2026-12-07")
    @RedWitness(member = "DeckVehicleCorrections#finish", at = "pending = null;", replacedBy = "",
            fails = "a locally steered pig must keep its feet on the deck at every early step", on = "2026-12-07")
    @Pins({"HOLD-2", "HOLD-4"})
    @Test
    public void zeroHealthVoidsAWaitingVehicleCorrectionBeforeBodyRemoval() throws Exception {
        exerciseRolledSteeredMountProtocol(MountProtocolEnding.ZERO_HEALTH);
    }

    private enum MountProtocolEnding { APPLIED, EXPIRED, CONTROLLER_CHANGED, FOREIGN_PLACEMENT, SEED_CONTROLLER_CHANGED, POSE_RECOVERED, SERVER_CONTROL_CYCLE, SERVER_FOREIGN_RESULT, ZERO_HEALTH, WORLD_UNLOADED }

    @RedWitness(member = "ServerVehiclePlacements#resultWritten", at = "if (state != null &&",
            replacedBy = "if (state == null && episode == null || state != null &&",
            fails = "the first WORLD input must preserve the intervening server placement", on = "2026-12-07")
    @Pins({"ENT-4", "HOLD-3"})
    @Test
    public void theFirstWorldVehicleMoveCannotUndoAnInterveningServerPlacement() throws Exception {
        Events server = serverEvents();
        int x = site().x, z = site().z, floorY = site().y + 1;
        String floor = (x - 2) + " " + floorY + " " + (z - 2) + " " + (x + 2) + " " + floorY + " " + (z + 2);
        arrange("fill " + (x - 2) + " " + (floorY + 1) + " " + (z - 2) + " "
                + (x + 2) + " " + (floorY + 5) + " " + (z + 2) + " minecraft:air");
        arrange("fill " + floor + " minecraft:stone");
        int pig = arrange("stellurgytest vs drop-living 0 minecraft:pig " + (x + 0.5) + " "
                + (floorY + 1) + " " + (z - 0.5)).integer("entityId");
        int window = -1;
        try {
            bot().selectHotbar(0);
            arrange("replaceitem entity " + botName() + " slot.hotbar.0 minecraft:carrot_on_a_stick");
            long mark = server.markInstrumented();
            Reply opened = read("stellurgytest invoke-static dev.stannismod.stellurgy.test.trace.VehicleForeignResultWindow"
                    + " openBeforeFirstWorldMove 0 " + pig + " 0.125 6");
            scenario().requireArranged("observe the first genuine WORLD input: " + opened, opened.ok());
            window = Integer.parseInt(opened.text("returned"));
            scenario().requireArranged("the actual player must mount the observed body",
                    arrange("stellurgytest player mount-entity " + pig).ok());
            bot().setLook(0, 0);
            Reply replay = Reply.of(server.awaitRecordWithFields(mark, "vehicle_foreign_server_result_replayed",
                    "link completion of the first WORLD packet after the real server write", MOUNT_LINK_TICKS,
                    "e", String.valueOf(pig)));
            scenario().requireArranged("the write must precede any placement state or accepted movement: " + replay,
                    replay.bool("worldMovement") && replay.bool("sameBody") && replay.bool("mapped")
                            && replay.bool("inputApplied") && replay.bool("stateAbsentAtWrite")
                            && replay.bool("episodeAbsentAtWrite") && replay.integer("acceptedBeforeWrite") == 0);
            double tolerance = 8 * Math.ulp(Math.abs(replay.number("beforeX")));
            org.junit.Assert.assertEquals("the separate server displacement must actually be written", 0.125,
                    replay.number("writtenX") - replay.number("beforeX"), tolerance);
            org.junit.Assert.assertEquals("the old WORLD packet must carry no lateral movement",
                    replay.number("beforeX"), replay.number("claimX"), tolerance);
            org.junit.Assert.assertEquals("the first WORLD input must preserve the intervening server placement: " + replay,
                    replay.number("writtenX"), replay.number("afterX"), tolerance);
            Reply resumed = Reply.of(server.awaitRecordWithFields(mark, "vehicle_server_result_steering_resumed",
                    "link six actual accepted WORLD movements after placement", MOUNT_LINK_TICKS,
                    "e", String.valueOf(pig)));
            assertTrue("continued WORLD steering must preserve the server's lateral placement: " + resumed,
                    resumed.number("maxLateralError") <= tolerance && resumed.integer("acceptedMoves") >= 6
                            && resumed.number("afterZ") > resumed.number("writtenZ") + 0.01);
        } finally {
            if (window >= 0) read("stellurgytest invoke-static dev.stannismod.stellurgy.test.trace.VehicleForeignResultWindow closeServer " + window);
            arrange("stellurgytest player dismount");
            arrange("stellurgytest entity remove 0 " + pig);
            arrange("replaceitem entity " + botName() + " slot.hotbar.0 minecraft:air");
            arrange("fill " + floor + " minecraft:air");
        }
    }

    /** Shared physical protocol fixture and its common verdicts; the caller explicitly selects data recovery or expiry. */
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(MOUNT_ROLL_SLEW_TICKS);",
            why = "spend the attitude slew, then measure the actual parked roll once")
    private void exerciseRolledSteeredMountProtocol(MountProtocolEnding ending) throws Exception {
        Events server = serverEvents();
        long spawn = server.markInstrumented();
        ShipAssembly built = ShipAssembly.at(site(), c -> arrange(c).raw(), c -> act(c).raw(), server,
                "with-pilot-deck", 4, 14, "the steered mount's deck and roll clearance");
        scenario().requireArranged("the build must become a ship: " + built, built.madeNoRocket());
        String ship = awaitShipSpawned(server, spawn, "the controlled mount needs its own craft");
        awaitShipUsable(server, spawn, ship);
        disposeOfShipAtEnd(ship);
        PilotSeat seat = PilotSeat.byId(c -> read(c).raw(), 0, ship).requireFound("the deck's local origin");
        double half = Math.toRadians(MOUNT_ROLL_DEG) / 2.0;
        scenario().requireArranged("the attitude hold must accept the roll",
                arrange("stellurgytest vs point-by-id 0 " + ship + " " + Math.cos(half) + " "
                        + Math.sin(half) + " 0 0").bool("commanded"));
        advanceServerAndClient(MOUNT_ROLL_SLEW_TICKS);
        double upY = ShipInfo.of(shipInfoById(ship)).upY();
        scenario().requireArranged("the deck must actually be rolled 60 degrees: upY=" + upY,
                Math.abs(upY - Math.cos(Math.toRadians(MOUNT_ROLL_DEG))) <= MOUNT_ROLL_UP_Y_TOLERANCE);
        double[] at = deckToWorld(ship, seat, 1.5, 0, -0.5);
        int pig = Reply.of(arrange("stellurgytest vs drop-living 0 minecraft:pig "
                + at[0] + " " + at[1] + " " + at[2]).raw()).integer("entityId");
        bot().selectHotbar(0);
        ClientWindow excessiveClaim = ending == MountProtocolEnding.SEED_CONTROLLER_CHANGED || ending == MountProtocolEnding.SERVER_CONTROL_CYCLE
                || ending == MountProtocolEnding.SERVER_FOREIGN_RESULT
                ? null : ClientWindow.openWithFactory(bot(),
                "dev.stannismod.stellurgy.test.trace.VehicleWildClaimWindow", "openAfterControlledSteps", pig, 7, 30, 1, 1);
        int replacementPig = -1;
        ClientWindow delayedFloor = null;
        ClientWindow correctionGap = null;
        ClientWindow pendingMountSeed = null;
        int serverControlWindow = -1;
        long serverIntervalMark = 0;
        int serverForeignWindow = -1;
        long serverResultMark = 0;
        boolean floorReleased = false;
        try {
            arrange("replaceitem entity " + botName() + " slot.hotbar.0 minecraft:air");
            if (ending == MountProtocolEnding.SERVER_CONTROL_CYCLE) {
                serverIntervalMark = server.mark();
                Reply opened = read("stellurgytest invoke-static dev.stannismod.stellurgy.test.trace.MountControlIntervalWindow openServer 0 " + pig);
                scenario().requireArranged("open this body's server control input window: " + opened, opened.ok());
                serverControlWindow = Integer.parseInt(opened.text("returned"));
            }
            if (ending == MountProtocolEnding.SERVER_FOREIGN_RESULT) {
                serverResultMark = server.mark();
                Reply opened = read("stellurgytest invoke-static dev.stannismod.stellurgy.test.trace.VehicleForeignResultWindow"
                        + " openAfterAcceptedMoves 0 " + pig + " 6 0.125 6");
                scenario().requireArranged("open the warmed server movement/result window: " + opened, opened.ok());
                serverForeignWindow = Integer.parseInt(opened.text("returned"));
            }
            long mounted = clientEvents().mark();
            scenario().requireArranged("mount the exact pig",
                    arrange("stellurgytest player mount-entity " + pig).ok());
            JsonObject riding = awaitClientMount(mounted, "the client must ride this pig", MOUNT_LINK_TICKS, "");
            scenario().requireArranged("the client's mount must be the staged pig: " + riding,
                    riding.get("riding").getAsBoolean() && riding.get("entityId").getAsInt() == pig);
            bot().setLook(0, 0);
            if (ending == MountProtocolEnding.SERVER_FOREIGN_RESULT) {
                arrange("replaceitem entity " + botName() + " slot.hotbar.0 minecraft:carrot_on_a_stick");
                Reply replayed = Reply.of(server.awaitRecordWithFields(serverResultMark, "vehicle_foreign_server_result_replayed",
                        "observe the actual old movement packet after the real intervening server result", MOUNT_LINK_TICKS,
                        "e", String.valueOf(pig)));
                scenario().requireArranged("the real result must be applied on the same controlled deck body: " + replayed,
                        replayed.bool("inputApplied") && replayed.bool("mapped") && replayed.bool("sameShip")
                                && replayed.bool("sameBody") && replayed.integer("acceptedBeforeWrite") >= 6);
                double errorBlocks = 8 * Math.ulp(Math.max(Math.abs(replayed.number("beforeX")), Math.abs(replayed.number("writtenX"))));
                scenario().requireArranged("the packet must carry no lateral step, while the engine actually wrote the separate result: " + replayed,
                        Math.abs(replayed.number("claimX") - replayed.number("beforeX")) <= errorBlocks
                                && Math.abs(replayed.number("writtenX") - replayed.number("beforeX") - replayed.number("offsetBlocksX")) <= errorBlocks);
                System.out.println("[steered-mount] server result replay=" + replayed);
                assertTrue("an older vehicle movement must not undo a newer server result: " + replayed,
                        Math.abs(replayed.number("afterX") - replayed.number("writtenX")) <= errorBlocks);
                Reply resumed = Reply.of(server.awaitRecordWithFields(serverResultMark, "vehicle_server_result_steering_resumed",
                        "link six genuinely accepted movements after the server placement", MOUNT_LINK_TICKS,
                        "e", String.valueOf(pig)));
                assertTrue("all intervening movement must preserve the lateral server result: " + resumed,
                        resumed.number("maxLateralError") <= errorBlocks);
                assertTrue("real accepted steering must advance the body after placement: " + resumed,
                        resumed.integer("acceptedMoves") >= 6 && resumed.number("afterZ") > resumed.number("writtenZ") + 0.01);
                return;
            }
            if (ending == MountProtocolEnding.SERVER_CONTROL_CYCLE) {
                arrange("replaceitem entity " + botName() + " slot.hotbar.0 minecraft:carrot_on_a_stick");
                Reply cycle = Reply.of(server.awaitRecordWithFields(serverIntervalMark, "server_mount_control_cycle",
                        "observe the completed server update after actual passenger loss and return", MOUNT_LINK_TICKS,
                        "e", String.valueOf(pig)));
                scenario().requireArranged("the server must lose and restore the same driver within one tick: " + cycle,
                        cycle.bool("lost") && cycle.bool("remounted") && cycle.bool("sameDriver")
                                && cycle.longInteger("tickBefore") == cycle.longInteger("tickAfter")
                                && cycle.longInteger("firstIntent") > 0);
                assertTrue("a new server control interval must publish a newer placement request: " + cycle,
                        cycle.longInteger("afterIntent") > cycle.longInteger("firstIntent"));
                Reply refresh = Reply.of(server.awaitRecordWithFields(serverIntervalMark, "server_mount_control_refresh",
                        "observe an actual same-controller passenger refresh after the new interval", MOUNT_LINK_TICKS,
                        "e", String.valueOf(pig)));
                scenario().requireArranged("the unchanged-controller packet must actually construct a handoff: " + refresh,
                        refresh.bool("sent") && refresh.integer("publications") > 0);
                assertEquals("a passenger refresh must retain its existing control request: " + refresh,
                        refresh.longInteger("cycleIntent"), refresh.longInteger("refreshIntent"));
                System.out.println("[steered-mount] server interval=" + cycle + "; refresh=" + refresh);
                return;
            }
            int floorX = seat.seatX + 1, floorZ = seat.seatZ - 1;
            int floorChunkX = floorX >> 4, floorChunkZ = floorZ >> 4;
            delayedFloor = ClientWindow.open(bot(), "dev.stannismod.stellurgy.test.trace.ClientChunkArrivalHold",
                    floorChunkX, floorChunkZ, floorChunkX, floorChunkZ + 1);
            correctionGap = ClientWindow.openWithFactory(bot(), "dev.stannismod.stellurgy.test.trace.VehicleCorrectionChunkGap",
                    ending == MountProtocolEnding.POSE_RECOVERED ? "openWithMissingPose" : "open",
                    pig, floorChunkX, floorChunkZ, floorChunkZ + 1);
            if (ending == MountProtocolEnding.SEED_CONTROLLER_CHANGED) {
                pendingMountSeed = ClientWindow.openWithFactory(bot(),
                        "dev.stannismod.stellurgy.test.trace.PendingMountSeedWindow", "openForControllerCycle",
                        pig, floorChunkX, floorChunkZ, floorChunkZ + 1);
            }
            Reply originalBiome = read("stellurgytest block biome-at 0 " + floorX + " " + (seat.seatY - 1) + " " + floorZ);
            long floorSnapshot = clientEvents().mark();
            Reply resentFloor = arrange("stellurgytest block set-biome-and-sync 0 " + floorX + " " + floorZ
                    + " 0 " + originalBiome.text("biome"));
            scenario().requireArranged("a real full server chunk snapshot must be sent to this client: " + resentFloor,
                    resentFloor.ok() && resentFloor.integer("chunksSent") == 1);
            clientEvents().awaitRecordWithFields(floorSnapshot, "client_chunk_held",
                    "retain the real floor snapshot before steering starts", MOUNT_LINK_TICKS,
                    "cx", String.valueOf(floorChunkX), "cz", String.valueOf(floorChunkZ));
            int nextFloorZ = (floorChunkZ + 1) << 4;
            Reply nextBiome = read("stellurgytest block biome-at 0 " + floorX + " " + (seat.seatY - 1) + " " + nextFloorZ);
            Reply nextSnapshot = arrange("stellurgytest block set-biome-and-sync 0 " + floorX + " " + nextFloorZ
                    + " 0 " + nextBiome.text("biome"));
            scenario().requireArranged("the adjacent source chunk must also be retained: " + nextSnapshot,
                    nextSnapshot.ok() && nextSnapshot.integer("chunksSent") == 1);
            clientEvents().awaitRecordWithFields(floorSnapshot, "client_chunk_held",
                    "retain the neighboring floor data within the field radius", MOUNT_LINK_TICKS,
                    "cx", String.valueOf(floorChunkX), "cz", String.valueOf(floorChunkZ + 1));
            long control = clientEvents().mark();
            long serverControl = server.mark();
            arrange("replaceitem entity " + botName() + " slot.hotbar.0 minecraft:carrot_on_a_stick");
            if (ending == MountProtocolEnding.SEED_CONTROLLER_CHANGED) {
                Reply input = Reply.of(clientEvents().awaitRecordWithFields(control, "pending_mount_seed_input",
                        "the actual handoff must meet missing real field chunks", MOUNT_LINK_TICKS, "e", String.valueOf(pig)));
                Reply cycle = Reply.of(clientEvents().awaitRecordWithFields(control, "pending_mount_seed_cycle",
                        "observe refresh, controller loss/return and actual old handoff delivery", MOUNT_LINK_TICKS,
                        "e", String.valueOf(pig), "intent", String.valueOf(input.longInteger("intent"))));
                scenario().requireArranged("the real seed must wait with unknown field data and actually lose/restore its controller: " + cycle,
                        !input.bool("fieldKnown") && !cycle.bool("fieldKnown") && cycle.bool("pendingObserved")
                                && cycle.bool("lost") && cycle.bool("sameController") && cycle.bool("localControl"));
                assertEquals("a same-controller refresh must preserve the pending mount restore", 0, cycle.integer("refreshOutcomes"));
                assertTrue("controller loss must end the pending mount restore before the driver returns: " + cycle,
                        cycle.integer("lossOutcomes") == 1 && "void-controller-changed".equals(cycle.text("lossOutcome")));
                assertEquals("the returned driver and real old handoff must not reopen the ended restore", 1, cycle.integer("finalOutcomes"));
                System.out.println("[steered-mount] pending seed input=" + input + "; cycle=" + cycle);
                return;
            }
            String started = clientEvents().awaitRecordWithFields(control, "pig_steering_started",
                    "the client's real vanilla controlled-travel branch must execute", MOUNT_LINK_TICKS,
                    "e", String.valueOf(pig));
            String sampled = clientEvents().awaitRecordWithFields(control, "pig_steering_sixth_step",
                    "observe the sixth controlled step while the short runway still contains the pig",
                    MOUNT_LINK_TICKS, "e", String.valueOf(pig));
            Reply first = Reply.of(started);
            Reply last = Reply.of(sampled);
            Reply handoffInput = Reply.of(clientEvents().awaitRecordWithFields(control, "mount_handoff_pose_input",
                    "the actual fresh handoff must meet an independently displaced client body pose", MOUNT_LINK_TICKS,
                    "e", String.valueOf(pig)));
            Reply handoffResult = Reply.of(clientEvents().awaitRecordWithFields(control, "mount_handoff_pose_result",
                    "observe the completed passenger handler before another packet can correct its result", MOUNT_LINK_TICKS,
                    "e", String.valueOf(pig)));
            scenario().requireArranged("the fresh handoff must have a representable input and known field data: " + handoffInput,
                    handoffInput.bool("mapped") && handoffInput.bool("fieldKnown"));
            double handoffScale = Math.max(Math.abs(handoffInput.number("claimX")),
                    Math.max(Math.abs(handoffInput.number("claimY")), Math.abs(handoffInput.number("claimZ"))));
            double handoffRepresentationErrorBlocks = 8 * Math.ulp(handoffScale);
            double handoffInputDifference = Math.max(Math.abs(handoffInput.number("rawX") - handoffInput.number("claimX")),
                    Math.max(Math.abs(handoffInput.number("rawY") - handoffInput.number("claimY")),
                            Math.abs(handoffInput.number("rawZ") - handoffInput.number("claimZ"))));
            scenario().requireArranged("the initial client pose must actually differ from the canonical handoff: " + handoffInput,
                    handoffInputDifference > handoffRepresentationErrorBlocks);
            System.out.println("[steered-mount] handoff input=" + handoffInput + "; completed handler=" + handoffResult);
            assertTrue("a control handoff must restore the server's canonical deck point: input="
                    + handoffInput + "; result=" + handoffResult,
                    handoffResult.bool("mapped")
                            && Math.abs(handoffResult.number("subX") - handoffInput.number("claimX")) <= handoffRepresentationErrorBlocks
                            && Math.abs(handoffResult.number("subY") - handoffInput.number("claimY")) <= handoffRepresentationErrorBlocks
                            && Math.abs(handoffResult.number("subZ") - handoffInput.number("claimZ")) <= handoffRepresentationErrorBlocks);
            scenario().record("steeredMountFirstControl", new com.google.gson.JsonParser().parse(started).getAsJsonObject());
            scenario().record("steeredMountSixthControl", new com.google.gson.JsonParser().parse(sampled).getAsJsonObject());
            assertTrue("the observed world points must be representable: " + started + "; " + sampled,
                    first.bool("mapped") && last.bool("mapped"));
            double[] beginning = worldToDeck(ship, seat, first.number("x"), first.number("y"), first.number("z"));
            double[] foot = worldToDeck(ship, seat, last.number("x"), last.number("y"), last.number("z"));
            Reply held = read("stellurgytest vs player-ship-data 0 " + pig + " " + ship);
            String evidence = "; deck foot=" + java.util.Arrays.toString(foot)
                    + "; first foot=" + java.util.Arrays.toString(beginning)
                    + "; first client=" + started + "; client=" + sampled + "; later server diagnostic=" + held
                    + "; sent=" + clientEvents().since(control, "vehicle_move_sent")
                    + "; corrections=" + clientEvents().since(control, "vehicle_move_corrected")
                    + "; server replay=" + server.since(serverControl, "vehicle_move_replayed")
                    + "; before steps=" + clientEvents().since(control, "pig_control_step_before")
                    + "; after steps=" + clientEvents().since(control, "pig_control_step_after")
                    + "; handoff snapshots=" + server.since(spawn, "mount_handoff_snapshot")
                    + "; handoff deliveries=" + clientEvents().since(mounted, "mount_handoff_delivered");
            String steps = clientEvents().since(control, "pig_control_step_after");
            scenario().record("steeredMountEarlySteps", new com.google.gson.JsonParser().parse(steps).getAsJsonObject());
            java.util.List<String> controlled = Events.recordsWhereAll(steps, "e", String.valueOf(pig));
            scenario().requireArranged("all six actual controlled travel results must be observed: " + steps,
                    controlled.size() == 6);
            for (String step : controlled) {
                Reply sample = Reply.of(step);
                assertTrue("the controlled step must map to a world point: " + step, sample.bool("mapped"));
                double[] actual = worldToDeck(ship, seat, sample.number("x"), sample.number("y"), sample.number("z"));
                scenario().requireArranged("the early sample must retain clearance from every runway edge: " + step,
                        actual[0] > 0.5 && actual[0] < 2.5 && actual[2] > -1.5 && actual[2] < 2.5);
                assertTrue("a locally steered pig must keep its feet on the deck at every early step; point="
                        + java.util.Arrays.toString(actual) + "; sample=" + step + evidence,
                        Math.abs(actual[1]) <= MOUNT_ON_THE_DECK);
            }
            scenario().requireArranged("the sampled step must still be above the finite runway" + evidence,
                    foot[0] > 0.5 && foot[0] < 2.5 && foot[2] > -1.5 && foot[2] < 2.5);
            assertTrue("a locally steered pig must keep its feet on the deck" + evidence,
                    Math.abs(foot[1]) <= MOUNT_ON_THE_DECK);
            assertTrue("real steering must advance the pig along the deck" + evidence,
                    foot[2] > beginning[2]);
            String accepted = server.since(serverControl, "vehicle_point_accepted");
            scenario().record("steeredMountAcceptedPoints", new com.google.gson.JsonParser().parse(accepted).getAsJsonObject());
            java.util.List<String> receipts = Events.recordsWhereAll(accepted,
                    "e", String.valueOf(pig), "ship", ship);
            scenario().requireArranged("actual vanilla-accepted deck movement must be observed: " + accepted,
                    !receipts.isEmpty());
            for (String receipt : receipts) {
                Reply received = Reply.of(receipt);
                assertTrue("the accepted point must be representable: " + receipt, received.bool("mapped"));
                double scale = Math.max(Math.abs(received.number("claimX")),
                        Math.max(Math.abs(received.number("claimY")), Math.abs(received.number("claimZ"))));
                // DeckFrameTick.clearOfMappingNoise documents the measured four-ulp round trip;
                // eight ulps cover that representation error, not a physical position discrepancy.
                double representationErrorBlocks = 8 * Math.ulp(scale);
                assertTrue("the server must accept the steered mount at the client's deck point: " + receipt,
                        Math.abs(received.number("subX") - received.number("claimX")) <= representationErrorBlocks
                                && Math.abs(received.number("subY") - received.number("claimY")) <= representationErrorBlocks
                                && Math.abs(received.number("subZ") - received.number("claimZ")) <= representationErrorBlocks);
            }
            Reply wild = Reply.of(clientEvents().awaitRecordWithFields(control, "vehicle_wild_claim_created",
                    "one actual packet must carry the excessive point after six normal steps", MOUNT_LINK_TICKS,
                    "e", String.valueOf(pig)));
            Reply refused = Reply.of(server.awaitRecordWithFields(serverControl, "vehicle_move_replayed",
                    "the server must process that exact excessive declaration", MOUNT_LINK_TICKS,
                    "e", String.valueOf(pig), "claimX", String.valueOf(wild.number("claimX")),
                    "claimY", String.valueOf(wild.number("claimY")), "claimZ", String.valueOf(wild.number("claimZ"))));
            scenario().requireArranged("vanilla must refuse the excessive target, not move the mount there: " + refused,
                    refused.number("askedX") != refused.number("x") || refused.number("askedY") != refused.number("y")
                            || refused.number("askedZ") != refused.number("z"));
            String missingRecord = clientEvents().awaitRecordWithFields(control, "vehicle_chunk_gap_delivered",
                    "the actual correction must be handled while its floor chunk is absent", MOUNT_LINK_TICKS,
                    "e", String.valueOf(pig));
            Reply missing = Reply.of(missingRecord);
            scenario().record("vehicleCorrectionMissingFieldData", new com.google.gson.JsonParser().parse(missingRecord).getAsJsonObject());
            scenario().requireArranged("the client's actual field data must be unknown: " + missing,
                    !missing.bool("chunkLoaded") && !missing.bool("lastChunkLoaded") && !missing.bool("fieldKnown"));
            if (ending == MountProtocolEnding.POSE_RECOVERED) {
                scenario().requireArranged("the real ship object must be absent at correction delivery: " + missing,
                        !missing.bool("poseKnown") && missing.bool("worldMeasured"));
            }
            System.out.println("[steered-mount] missing field data=" + missing);
            assertEquals("a vehicle correction must wait for unknown field data", 0, missing.integer("immediateWrites"));
            Reply waiting = Reply.of(clientEvents().awaitRecordWithFields(control, "vehicle_chunk_gap_sixth_body_update",
                    "observe six actual update opportunities while the floor remains absent", MOUNT_LINK_TICKS,
                    "e", String.valueOf(pig)));
            scenario().requireArranged("the waiting measurement must have its declared frame and unknown field data: " + waiting,
                    (ending == MountProtocolEnding.POSE_RECOVERED
                            ? !waiting.bool("mapped") && waiting.bool("worldMeasured") && waiting.bool("allPosesUnknown")
                            : waiting.bool("mapped") && !waiting.bool("worldMeasured"))
                            && !waiting.bool("fieldKnown") && waiting.bool("allFieldsUnknown") && waiting.integer("updates") == 6);
            double waitingScale = Math.max(Math.abs(waiting.number("beforeX")),
                    Math.max(Math.abs(waiting.number("beforeY")), Math.abs(waiting.number("beforeZ"))));
            double waitingRepresentationErrorBlocks = 8 * Math.ulp(waitingScale);
            System.out.println("[steered-mount] waiting body=" + waiting);
            System.out.println("[steered-mount] correction origins=" + server.since(serverControl, "vehicle_correction_created"));
            assertTrue((ending == MountProtocolEnding.POSE_RECOVERED
                            ? "a pending vehicle correction must keep its world point while its ship pose is unavailable: "
                            : "a pending vehicle correction must keep its current deck point while field data is unknown: ") + waiting,
                    waiting.number("maxDisplacementBlocks") <= waitingRepresentationErrorBlocks);
            if (ending == MountProtocolEnding.WORLD_UNLOADED) {
                long unloadMark = clientEvents().mark();
                delayedFloor.close();
                delayedFloor = null;
                floorReleased = true;
                bot().reconnect();
                clientEvents().await(unloadMark, "client_dimension_changed",
                        "the reconnect must actually create a new client world", MOUNT_LINK_TICKS);
                bot().waitForWorld();
                Reply unloaded = Reply.of(clientEvents().awaitRecordWithFields(unloadMark, "vehicle_correction_world_unload_return",
                        "observe the original world's real unload-handler return", MOUNT_LINK_TICKS,
                        "e", String.valueOf(pig), "requestSequence", String.valueOf(missing.longInteger("requestSequence"))));
                scenario().requireArranged("the old request must still be active when its exact world unloads: " + unloaded,
                        unloaded.bool("activeBefore") && unloaded.bool("outgoingStillCurrent"));
                assertTrue("world unload must end its original waiting vehicle correction: " + unloaded, unloaded.bool("endedAfter"));
                assertEquals("world unload must publish exactly one end for its correction", 1, unloaded.integer("terminalOutcomes"));
                java.util.List<String> outcomes = Events.recordsWhereAll(clientEvents().since(unloadMark, "vehicle_correction_ended"),
                        "e", String.valueOf(pig), "requestSequence", String.valueOf(missing.longInteger("requestSequence")));
                assertEquals("the outgoing correction must identify world unload as its terminal reason",
                        "void-world-unloaded", Reply.of(outcomes.get(0)).text("outcome"));
                return;
            }
            if (ending == MountProtocolEnding.ZERO_HEALTH) {
                long deathMark = clientEvents().mark();
                correctionGap.call("zeroHealth");
                Reply input = Reply.of(clientEvents().awaitRecordWithFields(deathMark, "vehicle_zero_health_input",
                        "observe actual zero health while the controller and body remain", MOUNT_LINK_TICKS,
                        "e", String.valueOf(pig)));
                scenario().requireArranged("health must change before removal or control loss: " + input,
                        input.number("health") == 0 && !input.bool("deadFlag") && input.bool("sameDriver") && input.bool("canSteer"));
                Reply decision = Reply.of(clientEvents().awaitRecordWithFields(deathMark, "vehicle_zero_health_checked",
                        "link the first actual correction-clock decision after zero health", MOUNT_LINK_TICKS,
                        "e", String.valueOf(pig)));
                scenario().requireArranged("the first decision must still address the same unremoved body: " + decision,
                        decision.bool("sameBody") && !decision.bool("deadFlag") && decision.number("health") == 0);
                assertTrue("zero health must void the waiting correction on its first clock decision: " + decision,
                        decision.bool("ended"));
                java.util.List<String> ends = Events.recordsWhereAll(clientEvents().since(deathMark, "vehicle_correction_ended"),
                        "e", String.valueOf(pig), "requestSequence", String.valueOf(missing.longInteger("requestSequence")));
                scenario().requireArranged("the actual zero-health terminal publisher must be observed", !ends.isEmpty());
                assertEquals("zero health must void presence instead of expiring", "void-presence-changed", Reply.of(ends.get(0)).text("outcome"));
                Reply later = Reply.of(clientEvents().awaitRecordWithFields(deathMark, "vehicle_zero_health_sixth_decision",
                        "observe repeated actual clock opportunities after the terminal decision", MOUNT_LINK_TICKS,
                        "e", String.valueOf(pig)));
                assertEquals("later client clock decisions must not end the same dead-body request again: " + later,
                        1, later.integer("terminalOutcomes"));
                return;
            }
            if (ending == MountProtocolEnding.FOREIGN_PLACEMENT) {
                long placementMark = clientEvents().mark();
                excessiveClaim.callWithInts("replayCapturedAfterPlacement", 8);
                Reply placed = Reply.of(clientEvents().awaitRecordWithFields(placementMark, "vehicle_duplicate_correction_delivered",
                        "deliver the real pending packet after a foreign engine placement", MOUNT_LINK_TICKS,
                        "e", String.valueOf(pig), "packetIntent", String.valueOf(missing.longInteger("requestSequence"))));
                double separation = Math.max(Math.abs(placed.number("beforeX") - placed.number("targetX")),
                        Math.max(Math.abs(placed.number("beforeY") - placed.number("targetY")),
                                Math.abs(placed.number("beforeZ") - placed.number("targetZ"))));
                scenario().requireArranged("the foreign placement must differ from the pending target: " + placed,
                        separation > MOUNT_ON_THE_DECK && placed.bool("canSteer"));
                assertTrue("the old pending packet must preserve a foreign placement: " + placed,
                        placed.number("beforeX") == placed.number("afterX") && placed.number("beforeY") == placed.number("afterY")
                                && placed.number("beforeZ") == placed.number("afterZ"));
                java.util.List<String> endings = Events.recordsWhereAll(clientEvents().since(control, "vehicle_correction_ended"),
                        "e", String.valueOf(pig), "requestSequence", String.valueOf(missing.longInteger("requestSequence")));
                assertTrue("a foreign placement must end the pending correction once as VOID: " + endings,
                        endings.size() == 1 && "void-result-written".equals(Reply.of(endings.get(0)).text("outcome")));
                Reply terminal = Reply.of(clientEvents().awaitRecordWithFields(placementMark, "vehicle_chunk_gap_ended",
                        "read the original request's field data at its actual foreign-placement ending", MOUNT_LINK_TICKS,
                        "e", String.valueOf(pig), "requestSequence", String.valueOf(missing.longInteger("requestSequence"))));
                assertFalse("the foreign result must end the request before its field data recovers: " + terminal, terminal.bool("fieldKnown"));
                System.out.println("[steered-mount] foreign placement=" + placed + "; terminal=" + terminal);
                return;
            }
            if (ending == MountProtocolEnding.CONTROLLER_CHANGED) {
                long cycleMark = clientEvents().mark();
                correctionGap.call("cycleController");
                Reply cycle = Reply.of(clientEvents().awaitRecordWithFields(cycleMark, "vehicle_controller_cycle",
                        "deliver loss and return of the same driver in one client call", MOUNT_LINK_TICKS,
                        "e", String.valueOf(pig)));
                scenario().requireArranged("the actual handlers must lose and restore the same driver without a clock tick: " + cycle,
                        cycle.bool("refreshPreservedController") && cycle.bool("lost") && cycle.bool("sameController") && cycle.bool("localControl")
                                && cycle.integer("ticksBefore") == cycle.integer("ticksAfter"));
                assertFalse("refreshing the same controller must preserve the waiting correction: " + cycle,
                        cycle.bool("refreshEnded"));
                assertTrue("losing the controller must end the waiting correction before the same driver returns: " + cycle,
                        cycle.bool("endedBeforeReturn") && cycle.bool("ended"));
                java.util.List<String> endings = Events.recordsWhereAll(clientEvents().since(control, "vehicle_correction_ended"),
                        "e", String.valueOf(pig), "requestSequence", String.valueOf(missing.longInteger("requestSequence")));
                assertEquals("controller loss must publish one terminal outcome", 1, endings.size());
                assertEquals("controller loss must void the old correction", "void-controller-changed", Reply.of(endings.get(0)).text("outcome"));
                return;
            }
            if (ending == MountProtocolEnding.EXPIRED) {
                Reply expired = Reply.of(clientEvents().awaitRecordWithFields(control, "vehicle_chunk_gap_ended",
                        "the pending correction must expire while its field data remains unavailable", MOUNT_LINK_TICKS,
                        "e", String.valueOf(pig), "requestSequence", String.valueOf(missing.longInteger("requestSequence")),
                        "outcome", "expired"));
                assertEquals("the correction's data grace must be forty actual client ticks: " + expired,
                        40, expired.integer("clientTicks"));
                scenario().requireArranged("the data must still be unavailable at expiry: " + expired, !expired.bool("fieldKnown"));
                delayedFloor.call("release");
                floorReleased = true;
                clientEvents().awaitRecordWithFields(floorSnapshot, "client_chunk_released",
                        "restore the actual floor after the request expired", MOUNT_LINK_TICKS,
                        "minCx", String.valueOf(floorChunkX), "minCz", String.valueOf(floorChunkZ));
                long replay = clientEvents().mark();
                excessiveClaim.callWithInts("replayCapturedAfterPlacement", 8);
                Reply late = Reply.of(clientEvents().awaitRecordWithFields(replay, "vehicle_duplicate_correction_delivered",
                        "deliver the expired real packet after a new engine placement", MOUNT_LINK_TICKS,
                        "e", String.valueOf(pig), "packetIntent", String.valueOf(missing.longInteger("requestSequence"))));
                double separation = Math.max(Math.abs(late.number("beforeX") - late.number("targetX")),
                        Math.max(Math.abs(late.number("beforeY") - late.number("targetY")), Math.abs(late.number("beforeZ") - late.number("targetZ"))));
                scenario().requireArranged("the post-expiry placement must actually differ from the old target: " + late,
                        separation > MOUNT_ON_THE_DECK && late.bool("canSteer"));
                System.out.println("[steered-mount] expired=" + expired + "; late packet=" + late);
                assertTrue("an expired vehicle correction must not undo a later placement: " + late,
                        late.number("beforeX") == late.number("afterX") && late.number("beforeY") == late.number("afterY")
                                && late.number("beforeZ") == late.number("afterZ"));
                java.util.List<String> endings = Events.recordsWhereAll(clientEvents().since(control, "vehicle_correction_ended"),
                        "e", String.valueOf(pig), "requestSequence", String.valueOf(missing.longInteger("requestSequence")));
                assertEquals("an expired correction must publish one terminal outcome", 1, endings.size());
                return;
            }
            if (ending == MountProtocolEnding.POSE_RECOVERED) correctionGap.call("restorePoseAfterFloorData");
            delayedFloor.call("release");
            floorReleased = true;
            Reply restoredFloor = Reply.of(clientEvents().awaitRecordWithFields(floorSnapshot, "client_chunk_released",
                    "the actual retained server chunks must be applied", MOUNT_LINK_TICKS,
                    "minCx", String.valueOf(floorChunkX), "minCz", String.valueOf(floorChunkZ)));
            scenario().requireArranged("both real floor snapshots must be restored: " + restoredFloor,
                    restoredFloor.integer("packets") >= 2);
            Reply written = Reply.of(clientEvents().awaitRecordWithFields(control, "vehicle_correction_written",
                    "the actual client correction position-write must execute", MOUNT_LINK_TICKS,
                    "e", String.valueOf(pig)));
            Reply fieldAtWrite = Reply.of(clientEvents().awaitRecordWithFields(control, "vehicle_correction_field_at_write",
                    "measure actual field readiness at the deferred position-write", MOUNT_LINK_TICKS,
                    "e", String.valueOf(pig)));
            assertTrue("a deferred vehicle correction must apply with known covering field data: " + fieldAtWrite,
                    fieldAtWrite.bool("fieldKnown") && fieldAtWrite.bool("fieldCovered"));
            System.out.println("[steered-mount] restored floor=" + restoredFloor + "; field at write=" + fieldAtWrite);
            java.util.List<String> corrections = Events.recordsWhereAll(
                    server.since(serverControl, "vehicle_correction_created"), "e", String.valueOf(pig));
            scenario().requireArranged("the single excessive claim must have one unambiguous actual correction: " + corrections,
                    corrections.size() == 1);
            Reply expectedCorrection = Reply.of(corrections.get(0));
            assertTrue("both sides must know the corrected deck point: " + expectedCorrection + "; " + written,
                    expectedCorrection.bool("mapped") && written.bool("mapped"));
            double correctionScale = Math.max(Math.abs(expectedCorrection.number("subX")),
                    Math.max(Math.abs(expectedCorrection.number("subY")), Math.abs(expectedCorrection.number("subZ"))));
            double correctionRepresentationErrorBlocks = 8 * Math.ulp(correctionScale);
            String frameRecord = clientEvents().awaitRecordWithFields(control, "vehicle_correction_frame",
                    "observe the unconverted correction before the client's point decoder", MOUNT_LINK_TICKS,
                    "e", String.valueOf(pig), "mapped", "true");
            Reply frame = Reply.of(frameRecord);
            scenario().record("vehicleCorrectionInputFrame", new com.google.gson.JsonParser().parse(frameRecord).getAsJsonObject());
            scenario().record("vehicleCorrectionServerPoint", new com.google.gson.JsonParser().parse(corrections.get(0)).getAsJsonObject());
            scenario().record("vehicleCorrectionWrittenPoint", new com.google.gson.JsonParser().parse(written.toString()).getAsJsonObject());
            scenario().requireArranged("the original correction world point must map: " + frame, frame.bool("mapped"));
            double rawFrameDifference = Math.max(Math.abs(frame.number("rawSubX") - frame.number("claimX")),
                    Math.max(Math.abs(frame.number("rawSubY") - frame.number("claimY")),
                            Math.abs(frame.number("rawSubZ") - frame.number("claimZ"))));
            scenario().requireArranged("the controlled legacy target must expose different correction frames: " + frame,
                    rawFrameDifference > correctionRepresentationErrorBlocks);
            System.out.println("[steered-mount] first=" + first + "; sixth=" + last
                    + "; correction input=" + frame + "; server point=" + expectedCorrection + "; written=" + written);
            assertTrue("the client must apply the server correction at the same deck point: server="
                    + expectedCorrection + "; client=" + written,
                    Math.abs(expectedCorrection.number("subX") - written.number("subX")) <= correctionRepresentationErrorBlocks
                            && Math.abs(expectedCorrection.number("subY") - written.number("subY")) <= correctionRepresentationErrorBlocks
                            && Math.abs(expectedCorrection.number("subZ") - written.number("subZ")) <= correctionRepresentationErrorBlocks);
            Reply afterCorrection = Reply.of(clientEvents().awaitRecordWithFields(control, "vehicle_after_correction_step",
                    "the same mount must execute six controlled steps after correction", MOUNT_LINK_TICKS,
                    "e", String.valueOf(pig)));
            assertTrue("the corrected mount's world point must be known: " + afterCorrection, afterCorrection.bool("mapped"));
            java.util.List<String> correctedResults = Events.recordsWhereAll(
                    clientEvents().since(control, "vehicle_corrected_control_result"), "e", String.valueOf(pig));
            scenario().requireArranged("all six completed post-correction travel results must be observed: " + correctedResults,
                    correctedResults.size() == 6);
            for (String result : correctedResults) {
                Reply step = Reply.of(result);
                assertTrue("every completed post-correction step must retain its known deck point: " + step, step.bool("mapped"));
                double dx = step.number("subX") - seat.seatX, dz = step.number("subZ") - seat.seatZ;
                scenario().requireArranged("the completed post-correction step must remain over the runway: " + step,
                        dx > 0.5 && dx < 2.5 && dz > -1.5 && dz < 2.5);
                assertTrue("a server-corrected steered mount must keep its feet on the deck at every completed step: " + step,
                        Math.abs(step.number("subY") - seat.seatY) <= MOUNT_ON_THE_DECK);
            }
            System.out.println("[steered-mount] completed post-correction results=" + correctedResults);
            double[] correctedFoot = worldToDeck(ship, seat, afterCorrection.number("x"),
                    afterCorrection.number("y"), afterCorrection.number("z"));
            scenario().requireArranged("the corrected sample must remain over the finite runway: " + afterCorrection,
                    correctedFoot[0] > 0.5 && correctedFoot[0] < 2.5 && correctedFoot[2] > -1.5 && correctedFoot[2] < 2.5);
            assertTrue("a server-corrected steered mount must keep its feet on the deck: "
                    + java.util.Arrays.toString(correctedFoot) + "; sample=" + afterCorrection + "; refusal=" + refused,
                    Math.abs(correctedFoot[1]) <= MOUNT_ON_THE_DECK);
            java.util.List<String> taken = Events.recordsWhereAll(clientEvents().since(control, "vehicle_correction_ended"),
                    "e", String.valueOf(pig), "requestSequence", String.valueOf(missing.longInteger("requestSequence")));
            assertTrue("a recovered vehicle correction must end once as TAKEN: " + taken,
                    taken.size() == 1 && "taken".equals(Reply.of(taken.get(0)).text("outcome")));
            System.out.println("[steered-mount] recovered ending=" + taken);
            long duplicateMark = clientEvents().mark();
            excessiveClaim.call("replayOnCurrentMount");
            Reply duplicate = Reply.of(clientEvents().awaitRecordWithFields(duplicateMark, "vehicle_duplicate_correction_delivered",
                    "deliver the terminal correction again to its original controlled mount", MOUNT_LINK_TICKS,
                    "e", String.valueOf(pig), "originalE", String.valueOf(pig)));
            scenario().requireArranged("the duplicate must be an already observed request for the same controlled body: " + duplicate,
                    duplicate.bool("canSteer") && duplicate.longInteger("packetIntent") <= duplicate.longInteger("latestIntentBefore"));
            double duplicateTargetDistance = Math.max(Math.abs(duplicate.number("beforeX") - duplicate.number("targetX")),
                    Math.max(Math.abs(duplicate.number("beforeY") - duplicate.number("targetY")),
                            Math.abs(duplicate.number("beforeZ") - duplicate.number("targetZ"))));
            scenario().requireArranged("the old target must differ from the body's later position: " + duplicate,
                    duplicateTargetDistance > MOUNT_ON_THE_DECK);
            System.out.println("[steered-mount] duplicate=" + duplicate);
            assertTrue("a terminal vehicle correction must not move the same mount again: " + duplicate,
                    duplicate.number("beforeX") == duplicate.number("afterX")
                            && duplicate.number("beforeY") == duplicate.number("afterY")
                            && duplicate.number("beforeZ") == duplicate.number("afterZ"));
            arrange("replaceitem entity " + botName() + " slot.hotbar.0 minecraft:air");
            double[] replacementAt = deckToWorld(ship, seat, 0.75, 0, 1.5);
            replacementPig = Reply.of(arrange("stellurgytest vs drop-living 0 minecraft:pig "
                    + replacementAt[0] + " " + replacementAt[1] + " " + replacementAt[2]).raw()).integer("entityId");
            scenario().requireArranged("the new recipient must be a different actual mount", replacementPig != pig);
            excessiveClaim.call("replayAfterMountChange");
            long replacement = clientEvents().mark();
            arrange("replaceitem entity " + botName() + " slot.hotbar.0 minecraft:carrot_on_a_stick");
            scenario().requireArranged("transfer the rider to the other pig",
                    arrange("stellurgytest player mount-entity " + replacementPig).ok());
            String staleRecord = clientEvents().awaitRecordWithFields(replacement, "vehicle_stale_correction_delivered",
                    "the actual old correction must be processed while another mount is locally controlled",
                    MOUNT_LINK_TICKS, "e", String.valueOf(replacementPig), "originalE", String.valueOf(pig));
            Reply stale = Reply.of(staleRecord);
            scenario().record("vehicleCorrectionDifferentRecipient", new com.google.gson.JsonParser().parse(staleRecord).getAsJsonObject());
            scenario().requireArranged("the replacement must enter the real local steering branch: " + stale,
                    stale.bool("canSteer"));
            double targetDistance = Math.max(Math.abs(stale.number("beforeX") - stale.number("targetX")),
                    Math.max(Math.abs(stale.number("beforeY") - stale.number("targetY")),
                            Math.abs(stale.number("beforeZ") - stale.number("targetZ"))));
            scenario().requireArranged("the old correction target must differ from the replacement's position: " + stale,
                    targetDistance > MOUNT_ON_THE_DECK);
            System.out.println("[steered-mount] post-correction=" + afterCorrection + "; stale recipient=" + stale);
            assertTrue("a correction for the previous mount must not move the new controlled mount: " + stale,
                    stale.number("beforeX") == stale.number("afterX")
                            && stale.number("beforeY") == stale.number("afterY")
                            && stale.number("beforeZ") == stale.number("afterZ"));
            clientEvents().awaitRecordWithFields(replacement, "vehicle_passenger_packet_completed",
                    "the original mount's actual empty passenger packet must finish", MOUNT_LINK_TICKS,
                    "e", String.valueOf(pig), "controllerId", "-1");
            long returnedMark = clientEvents().mark();
            scenario().requireArranged("return the rider to the original body",
                    arrange("stellurgytest player mount-entity " + pig).ok());
            Reply returned = Reply.of(clientEvents().awaitRecordWithFields(returnedMark, "mount_handoff_delivered",
                    "the original body must receive its new real control handoff", MOUNT_LINK_TICKS,
                    "e", String.valueOf(pig), "localControl", "true"));
            scenario().requireArranged("the later handoff must actually be a newer request: " + returned,
                    returned.longInteger("intent") > missing.longInteger("requestSequence"));
            clientEvents().awaitRecordWithFields(returnedMark, "vehicle_passenger_packet_completed",
                    "the complete new handoff must finish before counting the old request's outcomes", MOUNT_LINK_TICKS,
                    "e", String.valueOf(pig), "localControl", "true");
            java.util.List<String> finalEndings = Events.recordsWhereAll(clientEvents().since(control, "vehicle_correction_ended"),
                    "e", String.valueOf(pig), "requestSequence", String.valueOf(missing.longInteger("requestSequence")));
            assertEquals("a completed vehicle correction must not publish another outcome after later control changes", 1, finalEndings.size());
            System.out.println("[steered-mount] later handoff=" + returned + "; final original endings=" + finalEndings);
        } finally {
            if (serverForeignWindow >= 0) {
                read("stellurgytest invoke-static dev.stannismod.stellurgy.test.trace.VehicleForeignResultWindow closeServer " + serverForeignWindow);
            }
            if (serverControlWindow >= 0) {
                read("stellurgytest invoke-static dev.stannismod.stellurgy.test.trace.MountControlIntervalWindow closeServer " + serverControlWindow);
            }
            if (pendingMountSeed != null) pendingMountSeed.close();
            if (correctionGap != null) correctionGap.close();
            if (delayedFloor != null) {
                if (!floorReleased) {
                    long release = clientEvents().mark();
                    delayedFloor.call("release");
                    clientEvents().awaitRecordWithFields(release, "client_chunk_released",
                            "restore the retained client floor before closing its window", MOUNT_LINK_TICKS,
                            "minCx", String.valueOf((seat.seatX + 1) >> 4), "minCz", String.valueOf((seat.seatZ - 1) >> 4));
                }
                delayedFloor.close();
            }
            if (excessiveClaim != null) excessiveClaim.close();
            arrange("replaceitem entity " + botName() + " slot.hotbar.0 minecraft:air");
            arrange("stellurgytest player dismount");
            arrange("stellurgytest entity remove 0 " + pig);
            if (replacementPig >= 0) arrange("stellurgytest entity remove 0 " + replacementPig);
        }
    }

    /** Deck point {@code (dx, dy, dz)} from the seat's corner, in the world through this craft. */
    private double[] deckToWorld(String shipId, PilotSeat seat, double dx, double dy, double dz) throws Exception {
        Reply r = read("stellurgytest vs to-world 0 id " + shipId + " " + (seat.seatX + dx) + " " + (seat.seatY + dy)
                + " " + (seat.seatZ + dz));
        scenario().requireArranged("the deck point must map to the world through this craft: " + r, r.ok());
        return new double[]{r.number("worldX"), r.number("worldY"), r.number("worldZ")};
    }

    /** A single named-ship transform read, expressed from the seat's fixed subspace corner. */
    private double[] worldToDeck(String shipId, PilotSeat seat, double x, double y, double z) throws Exception {
        Reply point = read("stellurgytest vs to-ship 0 id " + shipId + " " + x + " " + y + " " + z);
        scenario().requireArranged("the named craft must map the observed point: " + point, point.ok());
        return new double[]{point.number("subX") - seat.seatX,
                point.number("subY") - seat.seatY, point.number("subZ") - seat.seatZ};
    }

    /** Duration of the two-read tick-rate window on the site's world clock (and the client live world
     *  advanced with it): 40 ticks (2 s nominal) measures a sustained tick rate rather than one tick's
     *  coincidence, and stays a single short observation window. The test's own measurement parameter,
     *  not a production threshold. */
    private static final int SEAT_TICK_WINDOW_TICKS = 40;

    /** Deadline for ONE discrete link of this scenario's arrangement (a placement packet, a mount
     *  packet): 120 ticks = 6 s nominal. A link closes on arrival; expiry means the act never landed. */
    private static final int SEAT_TICK_LINK_BUDGET_TICKS = 120;

    /** Half-width in blocks of the plank platform built on this scenario's own open-air plot site. */
    private static final int SEAT_PLATFORM_RADIUS = 4;

    private static final String SEAT_TICK_INSTRUMENT =
            "dev.stannismod.stellurgy.test.client.ClientSeatTickInstrument";

    /**
     * SHIPCTL-27 on a bare terrain pilot seat: once the client's own chunk holding a ridden mount and
     * its pilot unloads through {@code WorldClient.doPreChunk}, the pair stays in {@code loadedEntityList}
     * with their ride links and their chunk stays out of the client chunk mapping, and BOTH mount and
     * rider keep advancing {@code ticksExisted} per tick.
     *
     * <p>Wiring not seen here: boarding enters through {@code ClientBot.interactBlock}
     * ({@code PlayerControllerMP.processRightClickBlock}), which bypasses {@code Minecraft.rightClickMouse}'s
     * raytrace and VS's hook on it; platform, seat and pre-click position are probe-arranged. The subject
     * is the client entity loop's tick delivery to a stayed mount and rider, not the boarding pipeline.</p>
     */
    @Test
    @Pins("SHIPCTL-27")
    @RedWitness(member = "EntityDummy#unloadChunkEntities",
            note = "kept the pre-fix entity.addedToChunk = false assignment in the staying-entities loop,"
                    + " which cleared addedToChunk on the mount and rider kept in loadedEntityList when"
                    + " their client chunk unloaded",
            fails = "SHIPCTL-27: with the client chunk absent from chunkMapping, the stayed ridden mount"
                    + " and its rider must both keep advancing ticksExisted (mountRate=0.0 riderRate=0.0",
            on = "2026-12-25")
    public void aSeatedPilotAndHisMountKeepTickingWhenTheirClientChunkUnloads() throws Exception {
        FixtureSite site = site();
        final int dim = site.dim;
        final int seatX = site.x + 1, seatY = site.y, seatZ = site.z;
        final int seatCx = seatX >> 4, seatCz = seatZ >> 4;
        final int[] mountBox = new int[]{-1};

        int half = SEAT_PLATFORM_RADIUS;
        Reply platform = arrange("stellurgytest fill " + dim + " " + (site.x - half) + " " + (seatY - 1)
                + " " + (site.z - half) + " " + (site.x + half) + " " + (seatY - 1) + " "
                + (site.z + half) + " minecraft:planks").requireOk();
        int expectedPlatform = (2 * half + 1) * (2 * half + 1);
        scenario().requireArranged("the plank platform fill must change every cell of its box: " + platform,
                platform.integer("volume") == expectedPlatform
                        && platform.integer("placed") == expectedPlatform);
        Reply airspace = arrange("stellurgytest fill " + dim + " " + (site.x - half) + " " + seatY
                + " " + (site.z - half) + " " + (site.x + half) + " " + (seatY + 3) + " "
                + (site.z + half) + " minecraft:air").requireOk();
        int expectedAir = (2 * half + 1) * 4 * (2 * half + 1);
        scenario().requireArranged("the airspace fill above the platform must cover its whole box: " + airspace,
                airspace.integer("volume") == expectedAir);
        Reply placedSeat = arrange("stellurgytest place " + dim + " " + seatX + " " + seatY + " "
                + seatZ + " stellurgy:pilotseat").requireOk();
        scenario().requireArranged("the pilot seat block must be placed on the platform: " + placedSeat,
                placedSeat.bool("placed"));

        emptyTheHandOnClient("the player must hold nothing before clicking the pilot seat");
        String botName = PlayerState.botName(command -> read(command).raw());
        double playerX = site.x - 1 + 0.5d, playerY = seatY, playerZ = seatZ + 0.5d;
        ClientEvents.placeOntoGroundItHolds(bot(), clientEvents(), command -> arrange(command).raw(),
                "tp " + botName + " " + playerX + " " + playerY + " " + playerZ,
                playerX, playerY, playerZ,
                "place the player beside the pilot seat on a floor the client holds",
                SEAT_TICK_LINK_BUDGET_TICKS);
        JsonObject seatOnClient = bot().blockState(seatX, seatY, seatZ);
        scenario().requireArranged("the client must hold the pilot seat block before the click: " + seatOnClient,
                seatOnClient.has("chunkEmpty") && !seatOnClient.get("chunkEmpty").getAsBoolean()
                        && "stellurgy:pilotseat".equals(seatOnClient.get("block").getAsString()));

        long serverMountMark = serverEvents().mark();
        long clientMountMark = clientEvents().mark();
        bot().interactBlock(seatX, seatY, seatZ);
        try {
            String serverMounts = serverEvents().awaitMatching(serverMountMark, "mount",
                    reply -> Events.anyRecordHasAll(reply, "who", botName, "ok", "true"),
                    "carrying who = \"" + botName + "\" and ok = \"true\"",
                    "the server must mount this player on the pilot seat it clicked",
                    SEAT_TICK_LINK_BUDGET_TICKS);
            java.util.List<String> serverMatched = Events.recordsWhereAll(serverMounts,
                    "who", botName, "ok", "true");
            mountBox[0] = Reply.of(serverMatched.get(serverMatched.size() - 1)).integer("mount");
            clientEvents().awaitMatching(clientMountMark, "mount",
                    reply -> Events.anyRecordHasAll(reply, "mount", String.valueOf(mountBox[0]),
                            "ok", "true"),
                    "carrying mount = " + mountBox[0] + " and ok = \"true\"",
                    "the client must ride the very mount entity the server created",
                    SEAT_TICK_LINK_BUDGET_TICKS);
        } catch (AssertionError notMounted) {
            scenario().arrangementFailed("boarding arrangement never completed: " + notMounted.getMessage());
        }

        final int mountId = mountBox[0];
        try {
            JsonObject before = readSeatTickSnapshot(mountId);
            requireSeatedTickPremises("before the client chunk unload", before, dim, mountId);
            scenario().requireArranged("before unload the mount's and rider's chunk must be in the client"
                            + " chunkMapping: " + before,
                    before.get("mountChunkInMapping").getAsBoolean()
                            && before.get("riderChunkInMapping").getAsBoolean());

            JsonObject unloaded = bot().invokeStaticInt(SEAT_TICK_INSTRUMENT,
                    "unloadClientChunkOnClient", seatCx, seatCz);
            scenario().requireArranged("the client doPreChunk unload call must complete on the client"
                            + " thread: " + unloaded,
                    unloaded.has("ok") && unloaded.get("ok").getAsBoolean()
                            && "ok".equals(unloaded.get("returned").getAsString()));

            JsonObject afterUnload = readSeatTickSnapshot(mountId);
            requireSeatedTickPremises("after the client chunk unload", afterUnload, dim, mountId);
            scenario().requireArranged("after doPreChunk the mount's and rider's chunk must be absent from"
                            + " the client chunkMapping: " + afterUnload,
                    !afterUnload.get("mountChunkInMapping").getAsBoolean()
                            && !afterUnload.get("riderChunkInMapping").getAsBoolean());

            Window<JsonObject> span = Window.over(() -> readSeatTickSnapshot(mountId), serverClient(),
                    GameTicks.world(dim), worldAndClient(dim), SEAT_TICK_WINDOW_TICKS);
            double mountRate = span.rate(snap -> snap.get("mountTicks").getAsLong());
            double riderRate = span.rate(snap -> snap.get("riderTicks").getAsLong());
            JsonObject standing = readSeatTickSnapshot(mountId);
            boolean stillHeld = standing.get("mountInLoadedList").getAsBoolean()
                    && standing.get("riderInLoadedList").getAsBoolean()
                    && standing.get("ridingLinked").getAsBoolean()
                    && !standing.get("mountChunkInMapping").getAsBoolean()
                    && !standing.get("riderChunkInMapping").getAsBoolean();
            assertTrue("SHIPCTL-27: with the client chunk absent from chunkMapping, the stayed ridden mount"
                            + " and its rider must both keep advancing ticksExisted (mountRate=" + mountRate
                            + " riderRate=" + riderRate + " window=" + span + " endState=" + standing + ")",
                    mountRate > 0.0d && riderRate > 0.0d && stillHeld);
        } finally {
            arrange("stellurgytest player dismount");
            if (mountBox[0] > 0) {
                arrange("stellurgytest entity remove " + dim + " " + mountBox[0]);
            }
            arrange("stellurgytest place " + dim + " " + seatX + " " + seatY + " " + seatZ + " minecraft:air");
        }
    }

    private JsonObject readSeatTickSnapshot(int mountId) throws Exception {
        JsonObject reply = bot().invokeStaticInt(SEAT_TICK_INSTRUMENT, "snapshotOnClient", mountId);
        return new JsonParser().parse(reply.get("returned").getAsString()).getAsJsonObject();
    }

    private void requireSeatedTickPremises(String stage, JsonObject snap, int dim, int mountId) {
        scenario().requireArranged("seat tick premises " + stage + " must hold in the client world: " + snap,
                snap.get("worldPresent").getAsBoolean()
                        && snap.get("worldDim").getAsInt() == dim
                        && snap.get("mountFound").getAsBoolean()
                        && snap.get("mountEntityId").getAsInt() == mountId
                        && snap.get("mountInLoadedList").getAsBoolean()
                        && snap.get("mountCountInLoadedList").getAsInt() == 1
                        && snap.get("riderPresent").getAsBoolean()
                        && snap.get("riderInLoadedList").getAsBoolean()
                        && snap.get("riderCountInLoadedList").getAsInt() == 1
                        && snap.get("ridingLinked").getAsBoolean()
                        && snap.get("riderIsMainPlayer").getAsBoolean()
                        && snap.get("riderId").getAsInt() == snap.get("playerEntityId").getAsInt());
    }
}
