package dev.stannismod.stellurgy.test.client;

import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.test.Disposal;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.PlayerState;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.ShipIdentity;
import dev.stannismod.stellurgy.test.ShipInfo;
import dev.stannismod.stellurgy.test.contract.LegacyWitness;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.Wait;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * What a REAL client is told about the space subsystem, and whether it believes the right thing.
 * Three scenarios, one client.
 *
 * <p>All three observe something that happens ONLY on the client — a world rebuilt for a slot dim, a
 * sky feed applied by a packet handler, a clock baseline accepted — and all three are falsifiable in
 * the same way: delete the client jar and there is nothing left to observe, so none of them can pass
 * server-side. The waits read the CLIENT's own event log; the one remaining read of a production
 * static is the sky feed's CONTENTS, which no event carries.</p>
 *
 * <h2>Why these three share one harness</h2>
 *
 * <p>Measured 2026-08-07 at 8 forks, from the result XML: 86.1 + 119.0 + 138.0 s across three client
 * boots — <b>5.7 minutes</b> for three reads.</p>
 *
 * <p>The subsystem state each scenario builds (a pool slot, a cell, a settled ledger entry, a POI)
 * is minted fresh per call and addressed by the id the probe returned, so nothing here answers with
 * a neighbour's object. The one genuinely global thing any of them touches — the space clock — is
 * put back in a {@code finally}, and the scenario that moves the player into a slot dimension
 * relies on the shared reset to bring him home, which now asserts the world the client renders
 * rather than trusting the teleport.</p>
 *
 * <p>Source classes, merged verbatim (method names preserved so CI history greps):
 * {@code SystemBodiesClientSyncE2ETest}, {@code SlotDimClientEntryE2ETest},
 * {@code TheClientKnowsTheSpaceClockE2ETest}.</p>
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class SpaceSubsystemClientSyncGroupTest extends AbstractSharedClientTest {

    @Pins("INV-NET-07")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "Stellurgy#endServerLifetime",
            at = "server = null;", replacedBy = "",
            fails = "network ownership follows the actual integrated server session", on = "2026-12-08")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "SubsystemNetworkManager#of",
            at = "return current;", replacedBy = "return new SubsystemNetworkManager();",
            fails = "network ownership follows the actual integrated server session", on = "2026-12-08")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "dev.stannismod.stellurgy.client.ClientProxy#release",
            at = "view.releaseSlotDimensions();", replacedBy = "",
            fails = "network ownership follows the actual integrated server session", on = "2026-12-08")
    @Test public void integratedWorldReopenBuildsANewNetworkSession() throws Exception {
        scenario().arranging("two local server sessions in the same client, reopening the saved cable");
        Events events = clientConnectionEvents();
        String windowClass = "dev.stannismod.stellurgy.test.trace.IntegratedNetworkSessionWindow";
        int handle = bot().invokeStaticInt(windowClass, "openAt", 0, 80, 0).get("returned").getAsInt();
        String folder = "network-session-" + java.util.UUID.randomUUID();
        boolean localWorld = false;
        Throwable primary = null;
        try {
            long disconnectMark = events.mark();
            bot().disconnect();
            events.awaitField(disconnectMark, "client_connection_closed", "worldAbsent", true,
                    "the remote connection has actually returned to the main menu", 200);
            assertIntegratedPhase(events, disconnectMark, handle, 0, "remoteReleased");
            net.minecraft.world.WorldSettings settings = new net.minecraft.world.WorldSettings(
                    629L, net.minecraft.world.GameType.CREATIVE, false, false, net.minecraft.world.WorldType.FLAT);
            settings.enableCommands();
            settings.setGeneratorOptions("3;minecraft:bedrock,2*minecraft:dirt,minecraft:grass;1;");
            long mark = events.mark();
            bot().createIntegratedWorld(folder, folder, settings);
            bot().waitForWorld();
            localWorld = true;
            assertIntegratedPhase(events, mark, handle, 1, "began");
            long chunkMark = events.mark();
            bot().sendChat("/tp @p 0.5 81 0.5");
            awaitChunkApplied(events, chunkMark, 0, 0, "the local cable's chunk has reached this client", 400);
            bot().sendChat("/setblock 0 80 0 affs:shield_cable");
            assertIntegratedPhase(events, mark, handle, 1, "registered");
            bot().leaveIntegratedWorld();
            localWorld = false;
            assertIntegratedPhase(events, mark, handle, 1, "ended");

            mark = events.mark();
            bot().openIntegratedWorld(folder);
            bot().waitForWorld();
            localWorld = true;
            assertIntegratedPhase(events, mark, handle, 2, "began");
            assertIntegratedPhase(events, mark, handle, 2, "registered");
            bot().leaveIntegratedWorld();
            localWorld = false;
            assertIntegratedPhase(events, mark, handle, 2, "ended");
        } catch (Exception | Error failure) {
            primary = failure;
            throw failure;
        } finally {
            try {
                try {
                    if (localWorld) bot().leaveIntegratedWorld();
                } finally {
                    bot().invokeStaticInt(windowClass, "close", handle);
                    bot().connect();
                    bot().waitForWorld();
                }
            } catch (Exception | Error cleanup) {
                if (primary == null) throw cleanup;
                primary.addSuppressed(cleanup);
            }
        }
    }

    private void assertIntegratedPhase(Events events, long mark, int handle, int session, String phase) throws Exception {
        String reply = events.awaitMatching(mark, "integrated_network_session",
                seen -> Events.records(seen).stream().anyMatch(record ->
                        Integer.toString(handle).equals(Events.text(record, "handle"))
                                && Integer.toString(session).equals(Events.text(record, "session"))
                                && phase.equals(Events.text(record, "phase"))),
                "this window's session " + session + " " + phase, "local server lifecycle callback", 1200);
        String record = Events.records(reply).stream().filter(row ->
                Integer.toString(handle).equals(Events.text(row, "handle"))
                        && Integer.toString(session).equals(Events.text(row, "session"))
                        && phase.equals(Events.text(row, "phase"))).findFirst().get();
        System.out.println("INTEGRATED_NETWORK " + record);
        assertTrue("network ownership follows the actual integrated server session: " + record,
                "true".equals(Events.text(record, "valid")));
    }

    private static final String POOL_DIMS = "dims";
    /** The slot the settle actually bound the cell to — the one place that decides it. */
    private static final String BOUND_DIM = "slotDim";

    /** How far the server's clock is jumped. Far past anything a sync period could account for. */
    private static final long JUMP_TICKS = 1_000_000L;
    /** Two full sync periods plus slack, so a missed phase is not a failure — a DEADLINE for the
     *  jumped baseline to arrive, no longer a window the test sat out in full. */
    private static final int SYNC_WAIT_TICKS = 520;
    /**
     * How far the two sides may stand apart. One sync period is 200 ticks and the client keeps
     * counting on its own between baselines, so the honest bound is a period plus the round trip —
     * not zero. Six orders of magnitude below the jump above.
     */
    private static final long ALLOWED_SPLIT_TICKS = 600L;

    @Override
    protected String subsystem() {
        return "space-client-sync";
    }

    private String botName() throws Exception {
        return PlayerState.botName(c -> read(c).raw());
    }

    // ── the CLIENT's own event log ────────────────────────────────────────────
    //
    // Every one of these three scenarios waits for something that happens ON THE CLIENT — a world
    // rebuilt for a slot dim, a sky feed applied, a clock baseline accepted — so they read the base's
    // {@link #clientEvents()} rather than {@link #serverEvents()}, which is the server's log.

    /**
     * Wait for a {@code chunk_data_applied} record naming the chunk this scenario stands in.
     *
     * <p>Two fields, so it is {@link Events#awaitMatching} rather than {@link Events#awaitField}:
     * the record must carry BOTH coordinates, and a reply-wide match on each separately is satisfied
     * by two different chunks.</p>
     */
    private String awaitChunkApplied(Events events, long mark, int cx, int cz,
                                     String what, int tickBudget) throws Exception {
        return events.awaitMatching(mark, "chunk_data_applied",
                reply -> Events.recordsWhere(reply, "cx", String.valueOf(cx)).stream()
                        .anyMatch(chunk -> String.valueOf(cz).equals(Events.text(chunk, "cz"))),
                "carrying cx = " + cx + ", cz = " + cz, what, tickBudget);
    }

    /**
     * Did any {@code system_bodies_received} record in this reply carry a feed for {@code slotDim}?
     *
     * <p>{@code slotDims} is a comma-separated list of the dims the packet's body half carries an
     * entry for, so membership is asked of the list and never of a substring: dim 5 must not answer
     * for dim 55.</p>
     */
    private static boolean carriesFeedFor(String sinceReply, int slotDim) {
        for (String record : Events.records(String.valueOf(sinceReply))) {
            String dims = Events.text(record, "slotDims");
            if (dims != null && ("," + dims + ",").contains("," + slotDim + ",")) {
                return true;
            }
        }
        return false;
    }

    /** Wait for a sky feed naming {@code slotDim} to be APPLIED on this client. */
    private String awaitBodiesFor(Events events, long mark, int slotDim, String what,
                                  int tickBudget) throws Exception {
        return events.awaitMatching(mark, "system_bodies_received",
                reply -> carriesFeedFor(reply, slotDim),
                "naming slot dim " + slotDim, what, tickBudget);
    }

    /**
     * Wait for a space-clock baseline of at least {@code min} to be ACCEPTED by this client — the
     * value is the seam's own argument, so this is the arrival of the jumped clock and not a sample
     * of what the client answers afterwards.
     */
    private String awaitClockBaselineAtLeast(Events events, long mark, long min, String what,
                                             int tickBudget) throws Exception {
        return events.awaitMatching(mark, "space_clock_synced",
                reply -> carriesBaselineAtLeast(reply, min),
                "carrying a serverTick of at least " + min, what, tickBudget);
    }

    /** True when any {@code space_clock_synced} record in {@code reply} carries a serverTick ≥ min. */
    private static boolean carriesBaselineAtLeast(String reply, long min) {
        for (String record : Events.records(reply)) {
            double tick = Events.number(record, "serverTick");
            if (!Double.isNaN(tick) && (long) tick >= min) {
                return true;
            }
        }
        return false;
    }

    /**
     * How long one link may take here. Each of these is a packet's round trip plus the client's own
     * handling of it — a deadline for a discrete event, never a guess at how long a value settles.
     */
    private static final int LINK_BUDGET_TICKS = 400;

    /**
     * How long a body dropped into a freshly entered cell is given to come to rest, in ticks.
     *
     * <p>The other kind of number entirely, and the pair is worth reading together: the budget above
     * is a deadline for a packet, this is the length of a MEASUREMENT. Nothing is being waited for
     * here — the fall is client physics converging, and no record marks its end — so what this says
     * is how much of that convergence the single read below is taken after. Inherited from the
     * ceiling of the poll it replaces, which is what keeps the change safe in the one direction that
     * matters: every run the poll could have passed had at most this long. The height it lands on is
     * printed on every run, so it can be re-sized from a measurement.</p>
     *
     * <p>Measured on the run that introduced this form: <b>65.0</b> at the end of the window, the
     * platform's own height and the middle of the band. What that does NOT say is how long the fall
     * took — a single read at the end cannot — so the number stays until someone measures the
     * settle TIME, and shortening it on the strength of a resting height would be inventing the one
     * quantity nobody has looked at.</p>
     */
    private static final int SETTLE_WINDOW_TICKS = 300;

    // ── slot-dim entry ────────────────────────────────────────────────────────

    /**
     * From {@code SlotDimClientEntryE2ETest}. A REAL client enters a space-subsystem slot dimension
     * without dim-registration errors — the client half of the slot-dim registration sync
     * ({@code PacketSlotDimSync}).
     *
     * <p>Slot dims are registered server-side only, at pool registration; before the sync existed no
     * client had ever been inside one, and on a dedicated server a transfer into one would respawn
     * the client into a Forge dimension it never registered. This drives the full production chain
     * with the pool registered WHILE the client is online (the runtime-growth broadcast path):
     * register pool &rarr; broadcast sync &rarr; bind a cell world &rarr; transfer the real player
     * through {@code PlayerList.transferPlayerToDimension} &rarr; the client's OWN world must be the
     * slot dim and keep rendering.</p>
     */
    @LegacyWitness(prose = "(kept as prose: both breaks need state the members have no place for — when in the hold"
            + " the transfer lands, how long the body has been in the world; evicting at once reddens the arrival"
            + " link) both reads of the hold, 2026-09-28. THE COUNT — one transfer to the overworld"
            + " about a second after the settle's health probe, i.e. inside the hold window: \"a client that"
            + " arrived in a slot dim must STAY there; a dimension change during the hold is it being thrown"
            + " out\". THE END STATE — the space-dim guard ({@code PlanetEventHandler#spaceDimensionGuard} at"
            + " {@code event.world.provider.getDimension() != StellurgyConfiguration.getCurrentConfig().spaceDimId})"
            + " run in every dimension"
            + " but 0 and evicting a body after 320 ticks in the world, which landed after the window's log read:"
            + " \"the client must still be in the slot dim two seconds later expected:&lt;14&gt; but"
            + " was:&lt;0&gt;\". Evicting at once reddened the ARRIVAL link instead."
            + " (An earlier record here said no inversion was possible because {@code CrewTransfer} is the"
            + " only world mover; the guard is a second one, and that record was wrong.)")
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(SETTLE_WINDOW_TICKS);",
            why = "where he settles is a value, not an event; no record answers.")
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(40);",
            why = "forty ticks of the SERVER's clock — whatever would throw him out is the server's doing — and of"
                    + " the client's, which must apply what it is sent before the log read below can see it.")
    public void aRealClientEntersASlotDimAndKeepsRendering() throws Exception {
        scenario().arranging("register a pool slot while the client is online, and bind a cell");
        String botName = botName();
        String reg = arrange("stellurgytest space pool-register 1").raw();
        int[] pooled = Reply.of("stellurgytest space pool-register", reg).intArray(POOL_DIMS);
        scenario().requireArranged("pool-register must return the new dim id: " + reg,
                pooled.length > 0);
        int slotDim = pooled[0];
        scenario().record("slotDim", slotDim);
        arrange("stellurgytest space load " + slotDim + " e2ecell");

        // Move the REAL player through the production transfer FIRST — an empty loaded slot is
        // auto-unloaded by Forge at tick end and its unsaved edits are DISCARDED (the documented
        // slot lifecycle), so the floor can only be placed once a player holds the world loaded.
        scenario().arranging("transfer the player in high, place a floor, then step onto it");
        Events clientLog = clientEvents();
        long entryMark = clientLog.mark();
        String enter = arrange("stellurgytest space enter " + botName + " " + slotDim + " 0.5 200 0.5").raw();
        scenario().requireArranged("space enter must succeed: " + enter, Reply.of(enter).ok());
        // The client's own world is now the slot dim — the far side of the transfer, and the proof
        // that the registration sync landed (a client that never registered the dim could not build
        // a WorldClient for it). Waited for as a LINK: the respawn is a discrete event, and a client
        // torn down and rebuilt between two samples shows one change or none.
        ClientEvents.awaitDim(clientLog, entryMark, slotDim,
                "a player transferred into a pool slot must be respawned into it on his own client",
                LINK_BUDGET_TICKS);
        // …and it has the platform's chunk. That is the second link the old ten ticks were paying
        // for, and it is the one whose absence used to read as "he fell": movement is client-driven,
        // so a client without the blocks simulates a fall whatever the server thinks. Raised as an
        // ARRANGEMENT rather than as the subject — a chunk that never arrives (or whose record was
        // evicted from its 256-deep ring by the rest of the world load) is a fixture that did not
        // come up, not this scenario's contract failing.
        try {
            awaitChunkApplied(clientLog, entryMark, 0, 0,
                    "the client must actually HAVE the chunk the platform is built in",
                    LINK_BUDGET_TICKS);
        } catch (AssertionError arrangement) {
            scenario().arrangementFailed(arrangement.getMessage());
        }
        arrange("stellurgytest space set-block " + slotDim + " 0 64 0");

        long repositionMark = clientLog.mark();
        String reposition = arrange("stellurgytest space enter " + botName + " " + slotDim + " 0.5 66 0.5").raw();
        scenario().requireArranged("repositioning onto the platform must succeed: " + reposition,
                Reply.of(reposition).ok());
        // A same-dim reposition is a server-side position write, and its far side is the client
        // APPLYING the correction — the link the forty ticks were budgeting for.
        clientLog.await(repositionMark, "client_pos_look_applied",
                "the client must apply the server's reposition onto the platform before its own"
                        + " rendered position is read", LINK_BUDGET_TICKS);

        scenario().asserting("the world the CLIENT renders is the slot dim, and it keeps running");
        JsonObject clientWorld = bot().reportWeather();
        assertTrue("client must have a world after the transfer",
                clientWorld.get("worldReady").getAsBoolean());
        assertEquals("the client's own world must be the slot dim (registration sync landed)",
                slotDim, clientWorld.get("dim").getAsInt());

        // …the client SETTLES standing on the platform (not void-falling / not frozen). STILL A
        // A WINDOW, and the first half of the old comment was right: a body coming to rest is
        // client-simulated physics converging on a height, not a link production commits, so there
        // is nothing to await. The second half — "so it stays a poll" — is the part that does not
        // follow. A loop that re-reads until the value is acceptable stops on the assertion below
        // it, so its green says "some sample was in the band" and its red is a timeout wearing a
        // physical claim. A measurement is taken through a window: give the fall its ticks, then
        // read. Its two gating links (the world, the chunk) were asserted above, so a red here says
        // "it had the chunk and still fell" rather than "the arrangement never arrived".
        //
        // The window is the poll's own ceiling, which is what makes the change safe in the
        // direction that matters: any run the poll would have passed had at most this long to
        // settle. The height is printed, so the next reader can size it from a measurement rather
        // than inherit it.
        double placedY = bot().reportState().get("playerY").getAsDouble();
        advanceServerAndClient(SETTLE_WINDOW_TICKS);
        double clientY = bot().reportState().get("playerY").getAsDouble();
        boolean settled = clientY > 63.5 && clientY < 68.0;
        System.out.println("[spacesync] client Y " + placedY + " -> " + clientY + " over "
                + SETTLE_WINDOW_TICKS + " ticks (the band is 63.5..68.0)");
        JsonObject clientBlock = bot().blockState(0, 64, 0);
        String serverView = read("stellurgytest player health").raw();
        assertTrue("client-rendered Y must settle at the platform (~65), went " + placedY + " -> "
                + clientY + " over " + SETTLE_WINDOW_TICKS + " ticks; client block(0,64,0)="
                + clientBlock + "; server player: " + serverView, settled);

        // "Keeps rendering" is a NEGATIVE over a window, so the window stays — expiry is the pass.
        // What changes is the evidence: the end-state read below says where he IS, and the event log
        // says he was never moved out and back in between the two reads, which a pair of samples
        // cannot distinguish from a client that left the world and returned.
        long holdMark = clientLog.mark();
        advanceServerAndClient(40);
        String changes = clientLog.since(holdMark, "client_dimension_changed");
        Events.assertInstrumentRan(changes, "client_dimension_changed",
                "the client was never respawned out of the slot dim during the hold");
        assertEquals("a client that arrived in a slot dim must STAY there; a dimension change"
                        + " during the hold is it being thrown out: " + changes,
                0, Events.countRecordsWithField(changes, "via"));
        assertEquals("the client must still be in the slot dim two seconds later",
                slotDim, bot().reportWeather().get("dim").getAsInt());

        // The reader refuses a reply with no player in it, which IS this assertion; what is left
        // is naming it, so a red says which claim failed rather than printing a reply.
        PlayerState.read(c -> read(c).raw()).requireName();
    }

    // ── system bodies broadcast ───────────────────────────────────────────────

    /**
     * From {@code SystemBodiesClientSyncE2ETest}. A REAL separate-JVM client receives the server's
     * per-slot system-body broadcast and stores it in its {@code ServerView} —
     * the client half of the {@code SystemBodiesProducer} render feed (the data {@code BoundarySky}
     * draws). The billboard APPEARANCE is {@code BoundarySkyRendersInSlotCellTest}'s.
     *
     * <p><b>The client is put INSIDE the cell's slot world before it is asked what it received.</b>
     * A sky is per-dimension and a player renders exactly one world, so the server sends each player
     * only the dimension he is in. Standing the subject where the bodies are is therefore not a
     * workaround — it is the arrangement a real pilot is in, and the control leg below is what says
     * so.</p>
     */
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "the control", member = "SystemBodiesProducer#broadcastTo",
            at = "if (player == null) { return; }",
            replacedBy = "if (player == null) { return; } PacketHandler.sendToPlayer(PacketSystemBodiesSync.forDims(byDim,"
                    + " nebulaeByDim == null ? new LinkedHashMap<Integer, List<RenderNebula>>() : nebulaeByDim), player);"
                    + " if (Boolean.TRUE) return;",
            fails = "a player who is not in the cell's world must not be sent its sky", on = "2026-10-18")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "the arrival link", member = "SystemBodiesProducer#broadcastTo",
            at = "PacketHandler.sendToPlayer(PacketSystemBodiesSync.forDims(one, oneSky), player);", replacedBy = "",
            fails = "no `system_bodies_received` naming slot dim 3", on = "2026-10-18")
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(40);",
            why = "an absence of feeds over forty ticks of the SERVER's clock, which is the clock the feed is sent"
                    + " on, and of the client's, which records one only once it is applied there.")
    public void aRealClientReceivesTheSettledShipsCellBodies() throws Exception {
        try {
            scenario().arranging("install the space stack and register a descend-target POI");
            String setup = arrange("stellurgytest space entry-setup 1").raw();
            int[] pooled = Reply.of("stellurgytest space entry-setup", setup).intArray(POOL_DIMS);
            scenario().requireArranged("entry-setup must return a slot dim: " + setup,
                    pooled.length > 0);

            // A descend-target PLANET at cell (0,5000,0), local (1000,500,-300). sy=5000 dodges the
            // fallback stars (all at sy=sz=0), so bodiesAt returns ONLY this POI.
            String poi = arrange("stellurgytest space add-poi 0 5000 0 1000 500 -300 PLANET 0 7").raw();
            scenario().requireArranged("add-poi must register a descend target: " + poi,
                    Reply.of(poi).ok() && Reply.of(poi).bool("descendTarget"));

            // The dimension under test is the one the subsystem ACTUALLY bound the cell to, read
            // back from the settle. It is not the test's to choose: slot ids are minted per boot,
            // and a number picked here would only be a guess at the binding.
            String settle = arrange("stellurgytest space ledger-settle 0 5000 0 " + pooled[0]).raw();
            scenario().requireArranged("ledger-settle must succeed: " + settle,
                    Reply.of(settle).ok());
            Reply boundMReply = Reply.of(settle);
            scenario().requireArranged("the settle must report which slot the cell was bound to: "
                    + settle, boundMReply.has(BOUND_DIM));
            int slotDim = Integer.parseInt(boundMReply.text(BOUND_DIM));
            scenario().record("slotDim", slotDim);

            // CONTROL, and it runs FIRST, while the player is still OUTSIDE the cell: a sky he is
            // not in is a sky he is not sent. Without this leg the assertion below is satisfied
            // just as well by a build that broadcasts every live cell to everybody.
            //
            // Read off the client's record of every sky feed it APPLIED, not off the store the last
            // one left behind. The old form kept the last of eight samples and was a valid negative
            // only because nothing ever clears that store for a player outside a slot world — a sky
            // sent and then replaced inside the window was invisible to it. Each arrival is now its
            // own record and an absence is over all of them.
            scenario().measuring("what a player OUTSIDE the cell is sent (the control)");
            Events clientLog = clientEvents();
            long controlMark = clientLog.mark();
            advanceServerAndClient(40);
            String outside = clientLog.since(controlMark, "system_bodies_received");
            scenario().record("skyFeedsWhileOutside", outside);
            assertTrue("a player who is not in the cell's world must not be sent its sky; the client"
                            + " applied a feed naming slot dim " + slotDim + ": " + outside
                            + " — (this instrument's liveness is established by the positive leg"
                            + " below, which waits for a record from the very same seam and reds by"
                            + " name if it never wove)",
                    !carriesFeedFor(outside, slotDim));

            scenario().arranging("put the player where a pilot in that cell would be");
            long insideMark = clientLog.mark();
            String enter = arrange("stellurgytest space enter " + botName() + " " + slotDim + " 0.5 200 0.5").raw();
            scenario().requireArranged("space enter must succeed: " + enter,
                    Reply.of(enter).ok());

            scenario().asserting("the client is sent the cell's sky, and its contents survive intact");
            // THE LINK: the per-player broadcast reached this client and its handler applied the
            // payload. A red here names the arrival that never happened instead of the shape of a
            // private map's toString.
            String received = awaitBodiesFor(clientLog, insideMark, slotDim,
                    "a pilot standing in a cell must be sent that cell's sky", LINK_BUDGET_TICKS);
            scenario().record("skyFeedInside", received);

            // The CONTENTS, as the client's store took them: `system_bodies_received` carries the
            // store's rendering (`stored`) at the moment the packet replaced it, so the three pins
            // below read the bodies themselves off the record of the arrival rather than off a
            // private map read across the socket at whatever moment the read happened to land.
            // They are what says the descend target survived the wire — the reason this scenario
            // exists. The LAST arrival since the mark is the store's content: each packet replaces
            // the store wholesale.
            String stored = Events.lastRecord(clientLog.since(insideMark, "system_bodies_received"));
            String value = stored == null ? "" : Events.text(stored, "stored");
            assertTrue("the client's sky store must carry the slot dim's bodies, got: " + value
                            + " (the arrival itself was recorded: " + received + ")",
                    value.contains(slotDim + "=[") && value.contains("RenderBody{"));
            assertTrue("descend-target flag survived to the client: " + value,
                    value.contains("descend=true"));
            assertTrue("planet dim survived: " + value, value.contains("dim=0"));
            assertTrue("ship->body direction survived: " + value, value.contains("dir=1000,500,-300"));
        } finally {
            try {
                arrange("stellurgytest space entry-clear");
            } catch (Exception ignored) {
                // Teardown only: the next scenario's own arrangement mints fresh ids regardless.
            }
        }
    }

    // ── the space clock ───────────────────────────────────────────────────────

    /**
     * From {@code TheClientKnowsTheSpaceClockE2ETest}. The space clock is readable on both logical
     * sides and answers the same value on each, to within the sync period — no caller needs to know
     * which side it is on.
     *
     * <p>Before this shipped, a client asking the space subsystem what time it was got a constant
     * {@code 0}: {@code SpaceSubsystem.spaceClock()} resolved a {@code MinecraftServer} that does
     * not exist in a client JVM.</p>
     *
     * <h2>What makes this able to fail</h2>
     * <p>A clock that merely LOOKS right at rest proves nothing: in a fresh world every counter is
     * small, so "the client's number is close to the server's" is satisfiable by two unrelated small
     * numbers. So the server's clock is JUMPED a million ticks and the client is required to follow
     * it. On a build with no sync the client's answer does not move at all, and the two claims below
     * separate by six orders of magnitude rather than by rounding.</p>
     * Pins CLOCK-3 (the space clock is readable on both sides, and an unsynced client says so).
     */
    @Pins("CLOCK-3")
    @Test
    public void theClientsSpaceClockFollowsTheServers() throws Exception {
        scenario().asserting("a joined client has been told the clock at all");
        bot().waitForWorld();

        // The load-bearing claim first: a build that never sends the baseline can only answer
        // "false" here.
        assertEquals("a joined client must have been told the space clock, or it cannot answer the"
                + " same value the server does. \"false\" means the baseline never arrived, which is"
                + " the whole mechanism missing.",
                "true", clientHasSync());

        scenario().measuring("both clocks before the jump");
        long serverBefore = serverClock();
        long clientBefore = clientClock();
        scenario().record("serverBefore", serverBefore).record("clientBefore", clientBefore);

        try {
            // The mark is taken BEFORE the clock is moved: the periodic re-sync is phase-smeared per
            // player, so a baseline can land at any tick, and a reader that marked afterwards could
            // not tell "the jumped baseline already arrived" from "it never did".
            Events clientLog = clientEvents();
            long syncMark = clientLog.mark();

            String moved = arrange("stellurgytest space set-clock " + (serverBefore + JUMP_TICKS)).raw();
            scenario().requireArranged("the server clock must move: " + moved,
                    Reply.of(moved).ok());

            // The link, not a budget: the client ACCEPTED a baseline carrying the jumped value.
            // The threshold is half the jump, the same discriminator the assertion below uses — a
            // client that is merely counting its own ticks never records one. A baseline with the
            // OLD value can still land between the mark and the server's write, which is why this
            // waits for a record above the threshold rather than for the first record of the type.
            String baselines = awaitClockBaselineAtLeast(clientLog, syncMark,
                    serverBefore + JUMP_TICKS / 2L,
                    "the server jumped its space clock, so the client must be sent a baseline that"
                            + " carries the jump — the whole sync mechanism is that one packet",
                    SYNC_WAIT_TICKS);
            scenario().record("clockBaselines", baselines);

            scenario().asserting("the client's clock FOLLOWED the server's, and the two agree");
            long serverAfter = serverClock();
            long clientAfter = clientClock();
            scenario().record("serverAfter", serverAfter).record("clientAfter", clientAfter);

            // THE DISCRIMINATOR. A client that is not being synced keeps counting its own ticks and
            // moves by a few hundred; one that is synced moves by the jump.
            long clientMoved = clientAfter - clientBefore;
            assertTrue("the client's space clock must FOLLOW the server's, not merely tick along"
                            + " beside it: the server jumped " + JUMP_TICKS + " ticks and the client"
                            + " moved " + clientMoved + " (before=" + clientBefore + " after="
                            + clientAfter + "; server before=" + serverBefore + " after="
                            + serverAfter + ")",
                    clientMoved > JUMP_TICKS / 2L);

            long split = Math.abs(serverAfter - clientAfter);
            assertTrue("the two sides must answer the same clock to within a sync period: server="
                            + serverAfter + " client=" + clientAfter + " split=" + split
                            + " (allowed " + ALLOWED_SPLIT_TICKS + ")",
                    split <= ALLOWED_SPLIT_TICKS);
        } finally {
            // Put the world's clock back: this harness server is not this scenario's private
            // property, and on a shared one the next scenario inherits whatever is left.
            arrange("stellurgytest space set-clock " + serverBefore).raw();
        }
    }

    /**
     * A VS ship in a space pool slot physically RE-LOADS as a live physics object after its slot is
     * unloaded and rebound, with a real client present.
     *
     * <p>The riskiest path the server-tier data-survival test cannot reach: a synchronous world removal
     * while VS has actually loaded the ship and is ticking its physics — headless cannot, since VS loads
     * a ship only with an observer near it. Flow: assemble a ship in a fresh pool slot; the client
     * enters the slot so VS loads it; the client leaves (a world with a player cannot unload); the slot
     * is rebound (unload saves the ship, reload restores its cell); the client returns and the ship must
     * load again. {@code vs-assemble} registers a fresh slot on every call, so nothing another scenario
     * here built is in it.</p>
     */
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "SpaceSlotPool#unload",
            at = "world.saveAllChunks(true, null);", replacedBy = "",
            fails = "the ship must RE-LOAD live after the slot rebind", on = "2026-10-18")
    @Test
    public void vsShipReloadsLiveAfterASlotRebind() throws Exception {
        final int dimLinkBudgetTicks = 200;

        scenario().arranging("assemble a VS ship in a fresh pool slot");
        Events serverLog = serverEvents();
        long spawnMark = serverLog.markInstrumented();
        String asm = arrange("stellurgytest space vs-assemble deep").raw();
        Reply assembled = Reply.of("stellurgytest space vs-assemble", asm);
        assertTrue("vs-assemble must report a slot dim: " + asm, assembled.has("slot"));
        int slot = assembled.integer("slot");
        // The ship this scenario built, by the id its own assembly handed back.
        String shipUuid = assembled.text("shipUuid");
        disposeOfShipAtEnd(shipUuid);
        // The pool world's registry taking THIS ship is its own `ship_spawned` record.
        serverLog.awaitField(spawnMark, "ship_spawned", "vsShip", shipUuid, "the assembled ship must be"
                + " created in the pool world's registry by the substrate's queue", 200);

        scenario().measuring("the ship loads with the client on it");
        String loaded = enterSlotOnShipAndAwaitLoad(serverLog, slot, shipUuid,
                "the ship must LOAD (physics) with a client on it in the pool dim");
        assertTrue("the ship must LOAD (physics) with a client on it in the pool dim: " + loaded,
                ShipInfo.isLoaded(loaded));

        // The LEAVING is a dimension change, waited for as the client's own record of one: a world the
        // client has not left still holds a player, and could not unload.
        long leaveMark = clientEvents().mark();
        arrange("stellurgytest tp 0");
        awaitClientDim(leaveMark, 0, "the client must actually LEAVE the pool dimension — a world with"
                + " a player in it cannot unload, and the reload below is about an unloaded one");
        assertTrue("slot must reload after the ship's world is unloaded",
                Reply.of(arrange("stellurgytest space reload " + slot + " deep").raw()).bool("present"));

        scenario().asserting("the ship re-loads live after the slot rebind");
        String loadedAfter = enterSlotOnShipAndAwaitLoad(serverLog, slot, shipUuid,
                "the ship must RE-LOAD live after the slot rebind");
        assertTrue("the ship must RE-LOAD live after the slot rebind: " + loadedAfter,
                ShipInfo.isLoaded(loadedAfter));
        // Disposed of while the client still holds its slot world loaded: once he leaves, nothing
        // keeps that world up for the end-of-scenario disposal to reach it.
        Disposal.ship(c -> arrange(c).raw(), serverLog, slot, shipUuid);
        arrange("stellurgytest tp 0");
    }

    /**
     * Enter the pool slot on the ship (assembled around 0..2, 64..66) and wait for production's own
     * record that THIS ship became USABLE in it ({@code ship_usable} for its id and the slot, later
     * than every unload of it), from a mark taken before the move. Then ONE read of the ship by its
     * id, for the caller's verdict and message.
     */
    private String enterSlotOnShipAndAwaitLoad(Events serverLog, int slot, String shipUuid, String what)
            throws Exception {
        long loadMark = serverLog.markInstrumented();
        arrange("stellurgytest tp " + slot);
        arrange("tp @a 1 68 1");
        serverLog.awaitMatching(loadMark, "ship_usable",
                usable -> ShipIdentity.endsUsable(usable, serverLog.since(loadMark, "ship_unloaded"), shipUuid,
                        slot),
                "carrying ship " + shipUuid + " in dim " + slot + ", later than every unload of it",
                what, 300);
        return read("stellurgytest vs ship-info " + slot + " id " + shipUuid).raw();
    }

    private long clientClock() throws Exception {
        return ClientSpaceClock.now(bot());
    }

    private String clientHasSync() throws Exception {
        return ClientSpaceClock.hasSync(bot());
    }

    private long serverClock() throws Exception {
        String frame = read("stellurgytest space frame 0 0 0").raw();
        Reply space = Reply.of("stellurgytest space frame", frame);
        assertTrue("the probe reports no server clock: " + frame, space.has("clock"));
        return (long) space.number("clock");
    }
}
