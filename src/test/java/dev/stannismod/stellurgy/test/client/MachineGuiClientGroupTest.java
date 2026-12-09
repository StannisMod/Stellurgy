package dev.stannismod.stellurgy.test.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.test.*;
import dev.stannismod.stellurgy.test.contract.LegacyWitness;
import dev.stannismod.stellurgy.test.contract.NotYetRed;
import dev.stannismod.stellurgy.test.contract.Pins;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;

import static dev.stannismod.stellurgy.test.client.ClientGuiTestSupport.findSlotWithItem;
import static dev.stannismod.stellurgy.test.client.ClientGuiTestSupport.screenOf;
import static org.junit.Assert.*;

/**
 * A machine stands in the world, the player right-clicks it open, and drives it with nothing but
 * clicks. Every scenario here shares one client.
 *
 * <p>What binds them is the instrument, not the subsystem: every one of these needs a REAL client
 * because the contract lives in the client&harr;server round trip — a libVulpes {@code GuiModular}
 * that must actually open, a slot click that must reach {@code Container.transferStackInSlot}, a
 * button id that must reach {@code useNetworkData}, an open container that must survive (or not
 * survive) a distance check on the server's own tick.</p>
 *
 * <h2>Why these seven share one harness</h2>
 *
 * <p>Measured 2026-08-07 at 8 forks, from the result XML: 119.3 + 88.3 + 116.6 + 120.3 + 126.8 +
 * 228.9 s across seven client boots — <b>13.3 minutes</b> for seven interactions.</p>
 *
 * <h2>What the sharing makes dangerous here</h2>
 *
 * <ul>
 *   <li><b>Two of the source classes stood on the SAME block.</b> {@code GuidanceComputerGuiE2ETest}
 *       and {@code PlanetSelectorGuiE2ETest} both placed their machine at (8, 64, 8) — harmless
 *       under one world per method, a straight overwrite when the world is shared. The plot
 *       allocator removes that without anyone having to notice it.</li>
 *   <li><b>An open screen outlives its scenario.</b> Every scenario here opens one; each closes it,
 *       and the shared reset closes anything left and then asserts the screen is gone.</li>
 *   <li><b>A neighbour's object answering for this scenario's.</b>
 *       {@link #clickingScanThenBuildAssemblesRocket()} learns its rocket from the assembler's own
 *       {@code rocket_born} record, never from a query of the world.</li>
 *   <li><b>A GUI that must stay open.</b> {@link #thePilotCopiesPicksAndArmsAtTheConsoleWithNothingButClicks()}
 *       works with the console still open — the full client reset would close the very screen it is
 *       about to click. It reads what each click DID (the command reaching the console, the
 *       console's own arm/disarm/refuse decision, and the armed state that survives it) rather than
 *       the reply it produced: the replies were chat, and a chat line is a rendering of the thing
 *       the click changed.</li>
 * </ul>
 *
 * <p>The lane is wide (128) because two members need more than a 64-block box: the railgun pair
 * stands 60 blocks apart, and the rocket fixture builds a pad plus a launch clearance.</p>
 *
 * <p>Source classes, merged verbatim (method names preserved so CI history greps):
 * {@code GuidanceComputerGuiE2ETest}, {@code PlanetSelectorGuiE2ETest},
 * {@code NavigationComputerGuiE2ETest}, {@code InventoryBypassRedirectE2ETest},
 * {@code RocketBuilderGuiE2ETest}, {@code RailgunCargoTransitE2ETest}.</p>
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class MachineGuiClientGroupTest extends AbstractSharedClientTest {

    /** Side admission on a real client tile; GUI input and server admission have separate owners. */
    @Pins("INV-STN-27")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "TileOrbitalRegistry#writeChipForCurrentTab",
            at = "if (world == null || world.isRemote) return;", replacedBy = "if (world == null) return;",
            fails = "a client-side registry packet must return without changing either chip slot", on = "2026-12-07")
    @Test
    public void aClientRegistryCannotProgramEvenACompatibleSelectedChip() throws Exception {
        Events events = clientConnectionEvents();
        long mark = events.mark();
        long target = arrange("stellurgytest satellite create 0 optical 1 0 1 1").requireOk().longInteger("id");
        String instrument = dev.stannismod.stellurgy.test.trace.OrbitalRegistryWriteWindow.class.getName();
        int handle = -1;
        try {
            events.awaitRecordWithFields(mark, "client_satellite_packet_applied", "the selected target reaches the client",
                    GUI_LINK_BUDGET_TICKS, "satellite", String.valueOf(target));
            handle = Integer.parseInt(bot().invokeStaticInt(instrument, "openSatellite", (int) (target >>> 32), (int) target)
                    .get("returned").getAsString());
            mark = events.mark();
            bot().invokeStaticInt(instrument, "write", handle);
            Reply result = Reply.of(events.awaitRecordWithFields(mark, "client_registry_write_returned",
                    "the client-side registry write call returns", GUI_LINK_BUDGET_TICKS, "handle", String.valueOf(handle)));
            Reply before = Reply.of(result.object("before")), after = Reply.of(result.object("after"));
            scenario().requireArranged("the client has a selected optical target, one compatible chip and an empty output",
                    before.bool("remote") && before.longInteger("selectedSatellite") == target
                    && Reply.of(before.object("input")).integer("count") == 1
                    && "stellurgy:satelliteidchip".equals(Reply.of(before.object("input")).text("item"))
                    && Reply.of(before.object("output")).bool("empty"));
            System.out.println("CLIENT registry write: " + result.raw());
            assertTrue("a client-side registry packet must return without changing either chip slot",
                    result.bool("callReturned") && before.object("input").equals(after.object("input"))
                    && before.object("output").equals(after.object("output")));
        } finally {
            if (handle >= 0) bot().invokeStaticInt(instrument, "close", handle);
            arrange("stellurgytest orbital-registry forget-satellite 0 " + target).requireOk();
        }
    }

    /**
     * The cargo this scenario FIRES, and therefore what the destination must hold.
     *
     * <p>Not a threshold: it is the arrangement's own stack, read back at the other end.</p>
     */
    private static final int FIRED_CARGO_COUNT = 16;

    private static final int Y = Plot.DEFAULT_Y;

    /** Where a scenario's machine stands inside its plot, and where the player stands to reach it. */
    private static final int MACHINE_DX = 16;
    private static final int MACHINE_DZ = 16;

    /**
     * The DEADLINE for one of the rocket assembler's timed passes to end, in server ticks — not how
     * long a pass is expected to take. Its length is production's
     * {@code buildSpeedMultiplier * volume / 10 * MAXSCANDELAY}, a function of the fixture; this is
     * the 3 600 the re-pressing loop it replaced was given for BOTH passes together, and it is now
     * given to each, so it binds only on a pass that never ends — an unpowered machine, or a press
     * that never reached it.
     */
    private static final int PASS_TICKS = 3600;

    private static final String GUI_MODULAR = "dev.stannismod.stellurgy.libvulpes.inventory.GuiModular";
    private static final String GUI_CHEST = "net.minecraft.client.gui.inventory.GuiChest";
    private static final String CHIP = "stellurgy:planetidchip";

    /** {@code dev.stannismod.stellurgy.api.Constants.STAR_ID_OFFSET}. */
    private static final int STAR_ID_OFFSET = 10000;


    // Navigation console button ids — the console's own module ids, which libVulpes puts straight
    // on the GuiButton.
    private static final int BUTTON_COPY = 0;
    private static final int BUTTON_ARM = 5;
    private static final int BUTTON_PICK_FIRST = 10;
    /** Addresses the probe seeds into the brought crystal: sectors 100..102, named {@code probe-N}. */
    private static final int SEEDED = 3;
    private static final int FIRST_SECTOR = 100;

    /** The console's hold-fire packet id, {@code TileWeaponConsole#NET_TOGGLE_HOLD_FIRE}. */
    private static final int CONSOLE_TOGGLE_HOLD_FIRE = 0;
    /** The sensor's mode packet id, {@code TileFireControlSensor#NET_TOGGLE_MODE}. */
    private static final int SENSOR_TOGGLE_MODE = 0;
    /**
     * How far down the plot the far press leaves from, in blocks: three times vanilla's 8-block chest
     * reach ({@code TileEntityLockableLoot#isUsableByPlayer}'s 64.0 squared), so no rounding of the
     * player's position can bring him within it, and inside the plot's 128.
     */
    private static final int FAR_FROM_CONSOLE = 24;
    /** Vanilla's container reach, squared: {@code TileEntityLockableLoot#isUsableByPlayer}'s 64.0. */
    private static final double VANILLA_CONTAINER_REACH_SQ = 64.0D;

    private static final String SHIP_COUNT = "ship";
    private static final String SOURCE_COUNT = "source";
    private static final String TARGET = "target";
    private static final String ARMED = "armed";

    // Railgun probe fields.
    private static final String FIRED = "fired";
    private static final String DEST_MATCHED = "destMatched";
    private static final String SRC_REMAINING = "srcInputRemaining";
    private static final String FIRE_STATUS = "fireStatus";
    private static final String DEST_LOADED = "destLoaded";

    @Override
    protected String subsystem() {
        return "machine-gui";
    }

    /**
     * A wide lane: the railgun pair needs 60 blocks between its two multiblocks and the rocket
     * fixture wants a pad plus clearance, neither of which fits the default 64-block box.
     */
    @Override
    protected Plot.Lane lane() {
        return new Plot.Lane(4000, 4000, 128, 128);
    }

    // ── shared arrangement ────────────────────────────────────────────────────

    private void warmupPlotChunks() throws Exception {
        int dim = plot().dim;
        int cx0 = plot().originX >> 4;
        int cz0 = plot().originZ >> 4;
        int cx1 = (plot().originX + plot().size - 1) >> 4;
        int cz1 = (plot().originZ + plot().size - 1) >> 4;
        for (int cx = cx0 - 1; cx <= cx1 + 1; cx++) {
            for (int cz = cz0 - 1; cz <= cz1 + 1; cz++) {
                arrange("stellurgytest chunk forceload " + dim + " " + cx + " " + cz);
            }
        }
    }

    /**
     * Places {@code blockId} on a stone footing at the machine offset and stands the player one
     * block above it, looking straight down — the pose every one of these GUIs is opened from.
     * Returns the machine's world position as {@code {x, y, z}}.
     */
    private int[] placeMachineAndStandOnIt(String blockId) throws Exception {
        int dim = plot().dim;
        int x = plot().x(MACHINE_DX);
        int z = plot().z(MACHINE_DZ);

        scenario().arranging("place " + blockId + " at " + x + "," + Y + "," + z);
        warmupPlotChunks();
        String place = arrange("stellurgytest place " + dim + " " + x + " " + Y + " " + z + " " + blockId).raw();
        // absence is the answer on the first half: the place verb writes `placed` only on
        // its success path, and the `ok()` beside it accepts the other shape it answers.
        scenario().requireArranged("could not place " + blockId + ": " + place,
                Reply.of(place).boolOr("placed", false) || Reply.of(place).ok());

        // Stand ON the machine's own column, one block up, looking down at its top face. The
        // source classes all used exactly this pose; in open air it needs no terrain at all.
        //
        // A LINK on the CLIENT applying the move. The note this replaces was right about the CHUNK
        // record and wrong to conclude there was nothing to wait on: `chunk_data_applied` is
        // change-gated, so a chunk the client already holds sends nothing and a wait for it would
        // never return — but `client_pos_look_applied` is written for EVERY server-driven placement,
        // gated by nothing, so this one always has something to close on.
        long standMark = clientEvents().mark();
        arrange("tp @a " + (x + 0.5) + " " + (Y + 2) + " " + (z + 0.5) + " 0 90");
        awaitClientPlacedNear(standMark, x + 0.5, z + 0.5,
                "every scenario in this class opens a GUI from where the player stands");
        return new int[]{x, Y, z};
    }

    /**
     * Right-clicks the machine open, and asserts the open as the CHAIN it is: the click reached the
     * server, the server opened a container for it, and the client displayed a screen.
     *
     * <p>One click, and the wait is on the client's own record of a GUI being displayed, read from a
     * mark taken before the click, instead of sampling {@code report_state} and hoping the sample
     * lands while the screen is there. A dropped click is a red that names its hop, never a retry.</p>
     *
     * <p><b>Does not await {@code gui_container_served}.</b> Since libVulpes was folded into
     * Stellurgy's container, every machine here (libVulpes' own {@code BlockTile} /
     * {@code BlockMultiblockMachine} do the {@code openGui}) is served by Stellurgy's gui handler, so
     * that record IS written; this loop simply does not need it. Its server link is
     * {@code container_opened}, which Forge posts only once the handler has answered with a
     * container; a request the handler refused is an ABSENCE of that record beside a present
     * {@code right_click_block}, which is exactly the distinction the old screen poll could not
     * make.</p>
     */
    /** How long a GUI round trip may take — a deadline for one discrete record, never a settle. */
    private static final int GUI_LINK_BUDGET_TICKS = 200;

    /**
     * Press a GUI control whose server handler answers by RE-OPENING the machine's screen, and wait
     * for the client to display that screen. The re-open is the press's receipt: it happens inside
     * the handler that applied the press, so the state the press changed is on the server by the
     * time the client records it.
     */
    private void clickAndAwaitReopen(int buttonId, String what) throws Exception {
        long mark = clientEvents().mark();
        bot().clickButtonById(buttonId);
        // The record names the screen by its SIMPLE class name, not GUI_MODULAR's qualified one.
        clientEvents().awaitField(mark, "client_gui_opened", "gui", "GuiModular",
                what + " must be applied by the server, which re-opens the screen when it is",
                GUI_LINK_BUDGET_TICKS);
    }

    private String openMachineGui(int[] at) throws Exception {
        Events events = serverEvents();
        long serverMark = events.mark();
        long clientMark = clientEvents().mark();

        // ONE click, from the marks above, and the screen is a LINK. A click the server dropped is
        // not recovered by clicking again: the chain below says where it stopped -- the click that
        // reached the server, the container it opened, the screen the client displayed -- and the
        // failure stays an ARRANGEMENT one with its whole diagnostic.
        String displayed = "";
        try {
            bot().rightClickBlock(at[0], at[1], at[2], EnumFacing.UP, EnumHand.MAIN_HAND);
            displayed = clientEvents().awaitMatching(clientMark, "client_gui_opened",
                    reply -> !Events.recordsContainingAll(reply, "\"gui\":\"Gui").isEmpty(),
                    "carrying a Gui* screen",
                    "right-clicking the machine must open its GUI on the CLIENT", GUI_LINK_BUDGET_TICKS);
        } catch (AssertionError never) {
            displayed = clientEvents().since(clientMark, "client_gui_opened");
        }

        String screen = screenOf(bot().reportState());
        if (!screen.startsWith(GUI_MODULAR)) {
            long directMark = clientEvents().mark();
            JsonObject direct = bot().interactBlock(at[0], at[1], at[2]);
            String afterDirect;
            try {
                afterDirect = clientEvents().await(directMark, "client_gui_opened",
                        "a direct interact on the machine, for the failure message", GUI_LINK_BUDGET_TICKS);
            } catch (AssertionError none) {
                afterDirect = "no screen opened for it";
            }
            scenario().arrangementFailed("right-clicking the machine must open its GUI, and the"
                    + " chain says WHERE it stopped rather than that the screen was empty."
                    + " screen=\"" + screen + "\""
                    + " clicksThatReachedTheServer=" + events.since(serverMark, "right_click_block")
                    + " containersTheServerOpened=" + events.since(serverMark, "container_opened")
                    + " screensTheClientDisplayed=" + displayed
                    + " afterDirectClick=\"" + screenOf(bot().reportState())
                    + "\" (" + afterDirect + ") clickResult=" + direct
                    + " blockAtMachine=" + bot().blockState(at[0], at[1], at[2])
                    + " playerState=" + bot().reportState());
        }
        // The ORDER is one server call stack — the interact event is posted before the block is
        // activated, and the container is opened from inside that activation — so it is asserted as
        // a chain rather than as two independent facts.
        events.assertChain(serverMark, "a right-click that opens a machine's GUI must REACH the"
                        + " server and make it open a container: the screen the player ends up"
                        + " looking at is the end of that chain, not the whole of it", 60,
                "right_click_block", "container_opened");
        return screen;
    }

    /**
     * The CLIENT's own records of {@code type} since {@code mark}, waited for until one carries
     * {@code needle} (case-insensitively) or the budget runs out — the client half of a chain, which
     * the server's event log cannot see.
     *
     * <p>Returns the reply, so a caller's failure prints what the client DID record instead of one
     * stale sample.</p>
     *
     * <p><b>The loop is gone.</b> This was a hand-rolled `awaitCarrying` — sample the log every five
     * ticks until a needle appears — and the shared reader has had that verb the whole time, plus a
     * case-folding record matcher ({@code recordsContainingAllIgnoringCase}, which exists because prose
     * case belongs to a translation and not to a contract). What the copy left behind: no failure
     * narrative, no four-cause triage for an empty window, and its own budget arithmetic to keep
     * right. The old justification — "the shared base offers Events over the server probe only" —
     * was already false: {@code clientEvents()} is on the base and this method called it.</p>
     */
    private String awaitClientRecords(long mark, String type, String field, Object value,
                                      int tickBudget) throws Exception {
        return clientEvents().awaitField(mark, type, field, value,
                "the CLIENT must record a `" + type + "` whose " + field + " is " + value,
                tickBudget);
    }

    private static int readInt(String json, String field) {
        Reply reply = Reply.of(json);
        assertTrue("expected an int `" + field + "` in: " + json, reply.has(field));
        return reply.integer(field);
    }

    /**
     * Whether any {@code region_scan_advanced} in a {@code since} reply ended on a discovery.
     *
     * <p>The instrument records a completion pass whenever it CHANGED something, which includes a
     * pass that only replaced the survey object, so a record on its own does not mean a look
     * resolved — the count does.</p>
     */
    private static boolean anyDiscoveryResolved(String sinceReply) {
        for (String record : Events.records(sinceReply)) {
            if (Events.number(record, "discoveries") >= 1) {
                return true;
            }
        }
        return false;
    }

    private static boolean readBoolean(String json, String field) {
        Reply reply = Reply.of(json);
        assertTrue("expected a flag `" + field + "` in: " + json, reply.has(field));
        return reply.bool(field);
    }

    /** {@code field} as the text the verb wrote, refusing when the reply carries none. */
    private static String readGroup(String json, String field) {
        // absence is the answer, and WHICH answer is the CALLER's: this verb is handed a
        // FIELD name, so it cannot know what a missing one means — and the callers here
        // include waits, which read the shape that does not carry the field yet.
        String value = Reply.of(json).textOr(field, null);
        return value;
    }

    // ── rocket assembler ──────────────────────────────────────────────────────

    /**
     * From {@code RocketBuilderGuiE2ETest}. Builds the rocket structure with
     * {@code /stellurgytest fixture rocket}, opens the assembler's GUI by right-click, and drives the real
     * two-button assembly flow entirely through the client GUI: {@code clickButtonById(0)} (Scan),
     * then {@code clickButtonById(1)} (Build) pressed on a poll —
     * {@code TileRocketAssemblingMachine.useNetworkData} ignores a Build press while
     * {@code isScanning()}, so it simply "takes" once the scan pass finishes.
     *
     * <p>Unlike the headless {@code server/RocketAssemblySmokeTest} — which calls
     * {@code scanRocket}/{@code assembleRocket} directly — this exercises the machine's real
     * energy-gated {@code performFunction} tick loop, so the builder is kept powered via
     * {@code /stellurgytest energy inject}.</p>
     */
    @Test
    public void clickingScanThenBuildAssemblesRocket() throws Exception {
        int dim = plot().dim;
        int baseX = plot().x(8);
        int baseZ = plot().z(8);

        scenario().arranging("build the rocket fixture on a platform inside the plot");
        warmupPlotChunks();
        // The pad is built in open air on ground of the scenario's own making, so no world seed can
        // put a hill under it — the failure mode FreeFlightModeTest carries a pre-clear for.
        String footing = arrange("stellurgytest fill " + dim + " " + baseX + " " + (Y - 1) + " " + baseZ
                + " " + (baseX + 12) + " " + (Y - 1) + " " + (baseZ + 12) + " minecraft:stone").raw();
        scenario().requireArranged("pad footing fill must succeed: " + footing,
                Reply.of(footing).ok());

        // NO ASSEMBLE HERE, and that is the scenario: the player clicks SCAN and then BUILD on the
        // assembler's own GUI, so the craft must be LAID and left. The variant is written out as
        // "simple" rather than left to the probe's default — the command carried no variant at all
        // until 2026-09-21, and a default is a decision taken by whoever is not looking.
        // The site is ALLOCATED from this scenario's plot rather than built from the same two
        // coordinates by hand: an allocated site is the one whose working volume is checked against
        // the plot's own bounds, and the halo below (7, sized to the 12-block footing laid above)
        // is exactly the kind of reach that check exists for.
        int[] bp = RocketFixture.placeAt(plot().siteAt(8, 8), c -> arrange(c).raw(), "simple", 7, 12,
                "the craft the player builds from the assembler's GUI, and the platform it stands on");
        int bx = bp[0];
        int by = bp[1];
        int bz = bp[2];
        String builder = dim + " " + bx + " " + by + " " + bz;
        scenario().record("builderPos", bx + "," + by + "," + bz);

        scenario().arranging("stand on the launchpad within reach of the builder");
        long standMark = clientEvents().mark();
        arrange("tp @a " + (baseX + 2.5) + " " + (Y + 1) + " " + (baseZ + 2.5) + " 0 0");
        awaitClientPlacedNear(standMark, baseX + 2.5, baseZ + 2.5,
                "\"within reach of the builder\" is a claim about where the client stands, and the"
                        + " GUI below is opened from there");

        String screen = openMachineGui(new int[]{bx, by, bz});
        scenario().requireArranged("expected the assembler GUI to open, got: " + screen,
                screen.startsWith(GUI_MODULAR));

        scenario().asserting("Scan then Build, clicked on the real GUI, assemble a rocket");
        Events events = serverEvents();
        long buildMark = events.markInstrumented();
        long clientMark = clientEvents().mark();
        arrange("stellurgytest energy inject " + builder + " 100000000");
        bot().clickButtonById(0);

        // TWO PASSES, and each is now waited for on the machine's own record. Scan and Build each
        // start a TIMED pass that `performFunction` counts down one tick at a time, and production
        // IGNORES a Build press that arrives while a pass is still running — `useNetworkData`
        // returns on `isScanning()` with nothing said. The loop that stood here re-pressed Build
        // every forty ticks for up to 3 600, so the press that "took" was simply the first one to
        // land after the scan had happened to end, and every press before it was discarded unseen.
        // `assembler_pass_finished` IS that end, so Build is pressed once, after it.
        //
        // Success is then read off the ROCKET this machine made (its `rocket_born`), not off
        // `rocket_assembled`'s status, and the reason is a property of the recorder rather than a
        // preference: `rocket_assembled` is taken at
        // assembleRocket's RETURN and carries the tile's status AS OF THAT RETURN, and the last
        // thing a SUCCESSFUL ordinary build does before returning is re-scan its own pad "so the UI
        // immediately reflects the post-build state" — which finds the rocket it has just spawned
        // and overwrites FINISHED with ALREADY_ASSEMBLED. So on this path FINISHED is a status no
        // reader at that seam can ever observe: waiting for it spins the full budget out on a
        // machine that built the rocket on its first press. (Only the tier-2 fork returns straight
        // after setting FINISHED, and every record here says tier2:false.) Measured 2026-09-06: 29
        // assembly exits, all ALREADY_ASSEMBLED, the first of them the successful build.
        //
        // What the events buy over the pre-migration form — which polled a world-wide rocket list
        // and, after three minutes, printed it — is the failure: every press that reached the machine
        // with the canScan/isScanning pair it was judged on, and every attempt at an assembly with
        // the status it ended on. That tells a dropped packet from a refused build from a build
        // that never ran, which the list alone cannot.
        String machinePos = bx + "," + by + "," + bz;
        events.awaitRecordWithFields(buildMark, "assembler_pass_finished",
                "the SCAN pass must end before Build can take - production discards a Build press"
                        + " made during it", PASS_TICKS,
                "pos", machinePos, "building", "false");
        bot().clickButtonById(1);
        // The build pass's own verdict. Awaited as the ASSEMBLY ending at this machine, not as a
        // status: which status it ends on is explained above and is not the success test.
        events.awaitRecordWithFields(buildMark, "rocket_assembled",
                "the BUILD pass must end in an assembly at this machine", PASS_TICKS,
                "pos", machinePos);
        String assemblies = events.since(buildMark, "rocket_assembled");
        java.util.List<String> born = RocketFixture.rocketsBornAt(events, buildMark, bp);
        for (String record : born) {
            disposeOfRocketAtEnd((int) Events.number(record, "e"));
        }
        String presses = events.since(buildMark, "assembler_command_received");
        assertEquals("clicking Scan then Build on the real GUI must ASSEMBLE exactly one rocket at this"
                        + " machine; its rocket_born records were " + born
                        + " | every exit of assembleRocket since the first click, with the status it"
                        + " ended on: " + assemblies
                        + " | every press that reached the machine, with the canScan/isScanning pair"
                        + " that decides whether it was acted on or silently ignored: " + presses,
                1, born.size());
        int rocketId = (int) Events.number(born.get(0), "e");
        events.assertChain(buildMark, "a rocket assembled at this machine must have been COMMANDED"
                + " through the GUI - an assembly with no press behind it would be some other"
                + " scenario's machine answering", 40,
                "assembler_command_received", "rocket_assembled");
        scenario().record("rocketId", rocketId);

        // Player truth: the CLIENT world receives the assembled rocket entity — the spawn reached
        // the player's own world, not just the server's registry. That is a LINK (the spawn packet
        // applied), so it is the client's own record of the entity joining, not a proximity count
        // that reads 0 both for "no rocket" and for "a rocket the client has not been told about".
        //
        // The record has to survive until this asks, and `entity_joined_world` is the chattiest type
        // the client keeps — its ring holds the last 256 of them. That is what makes the loop's EARLY
        // EXIT above load-bearing rather than merely tidy: it returns on the tick the rocket appears,
        // so only a few hundred ticks of joins can sit between the spawn and this read.
        String joined = awaitClientRecords(clientMark, "entity_joined_world",
                "cls", "EntityRocket", 200);
        assertTrue("the assembled rocket must arrive in the CLIENT's world - a rocket only the"
                        + " server knows about is not one the player can board. Entities the client"
                        + " saw join since the first click: " + joined,
                Events.anyRecordHas(joined, "cls", "EntityRocket"));

        bot().closeScreen();
    }

    // ── railgun ───────────────────────────────────────────────────────────────

    /**
     * From {@code RailgunCargoTransitE2ETest}. Issue #61 ("[BUG] Railgun does not work"): a
     * same-dimension shot fires with a real client connected — cargo leaves the source input and
     * arrives at the destination output (status FIRED).
     *
     * <p>{@code RailgunFiringContractTest} pins these contracts on a dedicated server; this re-pins
     * the player-visible ones with a live client, so a client/server desync in the teleport path
     * would surface here where the server-only test is blind.</p>
     */
    @Pins("INV-LVP-11")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "arrives at the destination's output",
            member = "TileRailgun#attemptCargoTransfer", at = "dest.onReceiveCargo(tfrStack);", replacedBy = "",
            fails = "destination output port must contain >= 16 cobblestone after firing", on = "2026-10-26")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "leaves the source's input",
            member = "TileRailgun#attemptCargoTransfer", at = "inv2.setInventorySlotContents(index, ItemStack.EMPTY);",
            replacedBy = "", fails = "source input port must be drained after firing", on = "2026-10-26")
    @Test
    public void cargoTransitsBetweenLinkedRailgunsClientSide() throws Exception {
        int dim = plot().dim;
        scenario().arranging("build and validate two linked railguns 60 blocks apart");
        warmupPlotChunks();
        int sx = plot().x(4), sz = plot().z(32);
        int dx = plot().x(64), dz = plot().z(32);
        buildAndCompleteRailgun(sx, sz);
        buildAndCompleteRailgun(dx, dz);
        scenario().record("source", sx + "," + Y + "," + sz).record("dest", dx + "," + Y + "," + dz);

        scenario().asserting("cargo transits from the source's input to the destination's output");
        String fire = act("stellurgytest infra railgun-fire " + dim + " " + sx + " " + Y + " " + sz
                + " " + dim + " " + dx + " " + Y + " " + dz + " minecraft:cobblestone 16").raw();
        scenario().requireArranged("railgun-fire probe must succeed: " + fire,
                Reply.of(fire).ok());

        assertTrue("railgun MUST fire to a linked railgun in the same dimension with a client "
                + "connected (issue #61 baseline); fire=" + fire,
                "true".equals(readGroup(fire, FIRED)));
        assertTrue("status must read FIRED after a successful shot; fire=" + fire,
                "FIRED".equals(readGroup(fire, FIRE_STATUS)));
        assertTrue("destination output port must contain >= 16 cobblestone after firing; fire="
                + fire, readInt(fire, DEST_MATCHED) >= FIRED_CARGO_COUNT);
        assertEquals("source input port must be drained after firing; fire=" + fire,
                0, readInt(fire, SRC_REMAINING));
    }

    /**
     * From {@code RailgunCargoTransitE2ETest}. Under a live client, a genuinely unavailable
     * destination (an unregistered dimension that cannot be loaded) does NOT fire and REPORTS the
     * reason (TARGET_UNAVAILABLE) — the #61 fix's "no more silent no-op" — with the cargo preserved.
     */
    @Test
    public void railgunReportsUnavailableForUnloadableDestinationClientSide() throws Exception {
        int dim = plot().dim;
        // Not registered on the harness server, so production cannot load it however hard it tries.
        final int unregisteredDim = 31337;

        scenario().arranging("build and validate one railgun");
        warmupPlotChunks();
        int sx = plot().x(4), sz = plot().z(32);
        buildAndCompleteRailgun(sx, sz);

        scenario().asserting("an unloadable destination is refused, out loud, with the cargo kept");
        String fire = act("stellurgytest infra railgun-fire " + dim + " " + sx + " " + Y + " " + sz
                + " " + unregisteredDim + " 0 64 0 minecraft:cobblestone 16").raw();
        scenario().requireArranged("railgun-fire probe must succeed: " + fire,
                Reply.of(fire).ok());

        assertTrue("railgun must NOT fire at an unloadable (unregistered) destination; fire=" + fire,
                "false".equals(readGroup(fire, FIRED)));
        assertTrue("unregistered dim cannot be loaded -> destLoaded:false; fire=" + fire,
                "false".equals(readGroup(fire, DEST_LOADED)));
        assertTrue("status must report TARGET_UNAVAILABLE (not a silent no-op); fire=" + fire,
                "TARGET_UNAVAILABLE".equals(readGroup(fire, FIRE_STATUS)));
        assertEquals("cargo must be preserved on a failed shot; fire=" + fire,
                16, readInt(fire, SRC_REMAINING));
    }

    private void buildAndCompleteRailgun(int x, int z) throws Exception {
        int dim = plot().dim;
        String fixture = arrange("stellurgytest fixture multiblock railgun " + dim + " " + x + " " + Y + " " + z).raw();
        scenario().requireArranged("fixture multiblock railgun failed at " + x + "," + Y + "," + z
                + ": " + fixture, Reply.of(fixture).ok());
        String tryComplete = act("stellurgytest machine try-complete " + dim + " " + x + " " + Y + " " + z).raw();
        scenario().requireArranged("railgun must validate at " + x + "," + Y + "," + z + ": "
                + tryComplete, Reply.of(tryComplete).bool("isComplete"));
    }

    // ── guidance computer ─────────────────────────────────────────────────────

    /**
     * From {@code GuidanceComputerGuiE2ETest}. A planet-id chip handed to the player is
     * shift-clicked ({@code ClickType.QUICK_MOVE}) out of the player inventory and into the guidance
     * computer's own slot; {@code report_slots} confirms the chip crossed from a {@code playerSlot}
     * into a machine slot — i.e. the click drove {@code Container.transferStackInSlot} on the server
     * and the result synced back. Slots are addressed by the container slot number the report gives,
     * never by guessed coordinates.
     */
    @Pins("INV-LVP-18")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "the machine holds it",
            member = "TileGuidanceComputer#setInventorySlotContents",
            at = "super.setInventorySlotContents(slot, stack);", replacedBy = "",
            fails = "`slots` holds no element whose `item` is stellurgy:planetidchip", on = "2026-10-18")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "the quick-move routes it to the machine",
            member = "ContainerModular#transferStackInSlot",
            at = "else if (!this.mergeItemStack(itemstack1, 0, slotId, false))", replacedBy = "else if (Boolean.TRUE)",
            fails = "`slots` holds no element whose `item` is stellurgy:planetidchip", on = "2026-10-26")
    @Test
    public void shiftClickingChipMovesItIntoTheGuidanceComputer() throws Exception {
        int[] at = placeMachineAndStandOnIt("stellurgy:guidanceComputer");
        // No advance: the give's slot packet leaves before the window the GUI below opens, on one
        // connection, so a client showing that window already holds the chip.
        arrange("give @a " + CHIP + " 1").raw();

        scenario().arranging("open the guidance computer's GUI");
        String screen = openMachineGui(at);
        scenario().record("screen", screen);

        scenario().measuring("find the chip in the player half of the open container");
        JsonObject before = bot().reportSlots();
        int chipSlot = findSlotWithItem(before, CHIP, true);
        scenario().requireArranged("chip not found in the player inventory portion of the GUI: "
                + before, chipSlot != -1);

        scenario().asserting("a shift-click quick-moves the chip into the machine's own slot");
        // `report_slots` reads the CLIENT's copy of the container, and the client applies its own
        // prediction of a quick-move before the packet is even sent — so the slots below would show
        // the move whether or not the server made it. The server answers every click it handles with
        // a confirmation, sent after its own slotClick ran: that record is the barrier. It is NOT the
        // verdict — for a quick-move `accepted` compares two empty stacks whatever happened — so the
        // verdict is read from the machine's own inventory on the server.
        long clickMark = clientEvents().mark();
        bot().clickSlot(chipSlot, 0, "QUICK_MOVE");
        clientEvents().await(clickMark, "client_click_confirmed",
                "the server must handle the shift-click at all", GUI_LINK_BUDGET_TICKS);
        String machineInventory = read("stellurgytest hatch read " + plot().dim + " " + at[0] + " " + at[1]
                + " " + at[2]).raw();
        // The SERVER must have moved the chip into the guidance computer — a positive claim, so the
        // reply's refusing reader: it fails naming the machine's whole inventory if the chip is not
        // one of its slots.
        Reply.of("stellurgytest hatch read " + at[0] + " " + at[1] + " " + at[2], machineInventory)
                .element("slots", "item", CHIP);

        JsonObject after = bot().reportSlots();
        assertTrue("shift-click did not move the chip into a guidance computer slot: " + after,
                findSlotWithItem(after, CHIP, false) != -1);
        assertTrue("chip still left behind in the player inventory: " + after,
                findSlotWithItem(after, CHIP, true) == -1);

        bot().closeScreen();
    }

    @Pins("INV-LVP-17")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "ContainerModular#transferStackInSlot",
            at = "else if (!this.mergeItemStack(itemstack1, 0, slotId, false))",
            replacedBy = "else if (!inventorySlots.get(0).inventory.isItemValidForSlot(inventorySlots.get(0).getSlotIndex(), itemstack1) || !this.mergeItemStack(itemstack1, 0, slotId, false))",
            fails = "the slot must accept coal even though the guidance inventory rejects it", on = "2026-11-25")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "ModuleSlotArray#getSlots",
            at = "new Slot(inventory, i+startSlot, offsetX + 18* (i % 9), offsetY + 18*(i/9))",
            replacedBy = "new Slot(inventory, i+startSlot, offsetX + 18* (i % 9), offsetY + 18*(i/9)) { @Override public boolean isItemValid(net.minecraft.item.ItemStack stack) { return inventory.isItemValidForSlot(getSlotIndex(), stack); } }",
            fails = "the slot must accept coal even though the guidance inventory rejects it", on = "2026-11-25")
    @Test
    public void moduleSlotsAcceptItemsAccordingToTheirSlotForPickupAndQuickMove() throws Exception {
        for (String mode : new String[]{"PICKUP", "QUICK_MOVE"}) {
            int[] at = placeMachineAndStandOnIt("stellurgy:guidanceComputer");
            arrange("stellurgytest hatch fill " + plot().dim + " " + at[0] + " " + at[1] + " " + at[2]
                    + " 0 minecraft:stick 0").requireOk("each operation starts with an empty machine slot");
            arrange("give @a minecraft:coal 1");
            openMachineGui(at);
            int source = findSlotWithItem(bot().reportSlots(), "minecraft:coal", true);
            scenario().requireArranged("coal must be in the player inventory", source >= 0);
            long mark = clientEvents().mark();
            bot().clickSlot(source, 0, mode);
            clientEvents().await(mark, "client_click_confirmed", "the server must process " + mode,
                    GUI_LINK_BUDGET_TICKS);
            if ("PICKUP".equals(mode)) {
                mark = clientEvents().mark();
                bot().clickSlot(0, 0, "PICKUP");
                clientEvents().await(mark, "client_click_confirmed", "the server must process the placement",
                        GUI_LINK_BUDGET_TICKS);
            }
            String inventory = read("stellurgytest hatch read " + plot().dim + " " + at[0] + " "
                    + at[1] + " " + at[2]).raw();
            boolean coal = false;
            for (Reply slot : Reply.of(inventory).elements("slots")) {
                // the producer always writes item and count on every slot row the hatch read emits
                // (an empty slot is omitted from the array, not written as a row), so a row without
                // them is not one this producer makes
                if ("minecraft:coal".equals(slot.text("item")) && slot.integer("count") == 1) coal = true;
            }
            assertTrue("the slot must accept coal even though the guidance inventory rejects it: "
                    + mode + " " + inventory, coal);
            bot().closeScreen();
        }
    }

    @Pins("INV-LVP-15")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "ModulePower#sendChanges",
            at = "int data = (tile.getUniversalEnergyStored() & 0xFFFF);",
            replacedBy = "int data = (tile.getUniversalEnergyStored() & 0x7FFF);",
            fails = "both signed wire words must reconstruct the server energy", on = "2026-11-25")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "ModulePower#sendChanges",
            at = "crafter.sendWindowProperty(container, variableId, data >>> 16);",
            replacedBy = "crafter.sendWindowProperty(container, variableId, data);",
            fails = "both signed wire words must reconstruct the server energy", on = "2026-11-25")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "ModulePower#onChangeRecieved",
            at = "(value & 0xFFFF)", replacedBy = "value",
            fails = "both signed wire words must reconstruct the server energy", on = "2026-11-25")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "ModulePower#onChangeRecieved",
            at = "(value << 16)", replacedBy = "value",
            fails = "both signed wire words must reconstruct the server energy", on = "2026-11-25")
    @Test public void windowPropertiesReconstructEnergyAcrossBothWordBoundaries() throws Exception {
        int[] at = placeMachineAndStandOnIt("stellurgy:rocketBuilder");
        openMachineGui(at);
        int windowId = machineGuiReading("originOnClient").get("window").getAsInt();
        long initial = clientEvents().mark();
        arrange("stellurgytest machine stored-energy " + plot().dim + " " + at[0] + " " + at[1] + " " + at[2]
                + " 32767").requireOk("establish the initial battery reading");
        clientEvents().awaitRecordWithFields(initial, "client_window_property", "the arranged initial energy word",
                GUI_LINK_BUDGET_TICKS, "window", String.valueOf(windowId), "property", "0", "value", "32767");
        int previous = 32767;
        for (int energy : new int[]{32768, 65535, 65536, 99999, 65536, 32768, 0}) {
            long mark = clientEvents().mark();
            arrange("stellurgytest machine stored-energy " + plot().dim + " " + at[0] + " "
                    + at[1] + " " + at[2] + " " + energy).requireOk("set the server battery without a tile update");
            for (int lane = 0; lane < 2; lane++) {
                int shift = lane * 16;
                if ((previous >>> shift & 65535) != (energy >>> shift & 65535)) {
                    clientEvents().awaitRecordWithFields(mark, "client_window_property", "the changed energy word",
                            GUI_LINK_BUDGET_TICKS, "window", String.valueOf(windowId), "property", String.valueOf(lane));
                }
            }
            int received = bot().invokeStaticInt(MachineGuiReading.class.getName(), "energyOnClient", at)
                    .get("returned").getAsInt();
            assertEquals("both signed wire words must reconstruct the server energy", energy, received);
            previous = energy;
        }
        bot().closeScreen();
    }

    @Pins("INV-MBM-17")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "the dedicated packet leaves its base template absent",
            member = "PacketAsteroidInfo#PacketAsteroidInfo()", at = "asteroid = new Asteroid();",
            replacedBy = "asteroid = new Asteroid(); asteroid.baseStack = new net.minecraft.item.ItemStack(net.minecraft.init.Blocks.STONE);",
            fails = "the remote asteroid currently loses its base stack before composition is shown", on = "2026-11-25")
    @dev.stannismod.stellurgy.test.contract.Wait(shape = dev.stannismod.stellurgy.test.contract.Wait.Shape.EXPERIMENT,
            at = "advanceServerAndAllClientTicks(100);",
            why = "100 ticks is one complete seed bucket (totalWorldTime / 100), separating the two scans rather than waiting for a print; overshoot changes the new seed but cannot make a duplicate print legal")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "TileObservatory#useNetworkData",
            at = "if (lastButton != -1 && printedButtonsThisSeed.contains(lastButton))",
            replacedBy = "if (Boolean.FALSE)", fails = "a repeated selection must leave the output empty",
            on = "2026-11-25")
    @Test public void anAsteroidSelectionCanBePrintedOnlyOnceUntilTheNextScan() throws Exception {
        int[] at = buildObservatoryAndStandBesideIt();
        String where = plot().dim + " " + at[0] + " " + at[1] + " " + at[2];
        arrange("time set 18000");
        arrange("weather clear");
        arrange("stellurgytest place " + plot().dim + " " + (at[0] - 2) + " " + at[1] + " "
                + (at[2] + 1) + " libvulpes:creativePowerBattery").requireOk("power the telescope");
        arrange("stellurgytest place " + plot().dim + " " + (at[0] + 2) + " " + at[1] + " "
                + (at[2] + 1) + " stellurgy:loader 0").requireOk("fit a distance-data bus");
        act("stellurgytest machine try-complete " + where);
        arrange("stellurgytest machine set-enabled " + where + " true").requireOk("enable the powered telescope at night");
        arrange("stellurgytest infra databus-set-data " + plot().dim + " " + (at[0] + 2) + " "
                + at[1] + " " + (at[2] + 1) + " DISTANCE 2000").requireOk("supply scan data");
        arrange("stellurgytest hatch fill " + where + " 1 stellurgy:asteroidChip 3");
        try {
            openMachineGui(at);
            clickAndAwaitReopen(1, "the asteroid tab");
            clickAsteroidControl(132, "the initial asteroid scan");
            long composition = clientEvents().mark();
            selectAsteroid(at, 100);
            String shown = clientEvents().awaitRecordWithFields(composition, "observatory_composition_requested",
                    "the selected asteroid's composition attempt", GUI_LINK_BUDGET_TICKS,
                    "dim", String.valueOf(plot().dim), "pos", at[0] + "," + at[1] + "," + at[2]);
            assertTrue("the remote asteroid currently loses its base stack before composition is shown", Reply.of(shown).bool("baseMissing"));
            String first = requestAsteroidPrint(at);
            assertFalse("the first selection must print a chip: " + first, Reply.of(first).bool("outputEmpty"));
            arrange("stellurgytest hatch fill " + where + " 2 minecraft:stick 0");
            String duplicate = requestAsteroidPrint(at);
            assertTrue("a repeated selection must leave the output empty: " + duplicate, Reply.of(duplicate).bool("outputEmpty"));
            assertEquals("a duplicate must not consume another blank chip", Reply.of(first).integer("inputCount"),
                    Reply.of(duplicate).integer("inputCount"));
            selectAsteroid(at, 101);
            String other = requestAsteroidPrint(at);
            assertFalse("another selection from the same scan must print", Reply.of(other).bool("outputEmpty"));
            arrange("stellurgytest hatch fill " + where + " 2 minecraft:stick 0");
            long oldSeed = Reply.of(other).longInteger("seed");
            // Seeds are the server clock's 100-tick buckets; a full bucket separates two scans.
            advanceServerAndAllClientTicks(100);
            clickAsteroidControl(132, "a new asteroid scan");
            selectAsteroid(at, 100);
            String fresh = requestAsteroidPrint(at);
            scenario().requireArranged("the second scan must have a different seed", oldSeed != Reply.of(fresh).longInteger("seed"));
            assertFalse("the same selection index must print again under a new seed", Reply.of(fresh).bool("outputEmpty"));
        } finally {
            bot().closeScreen();
            arrange("time set 6000");
        }
    }

    private String requestAsteroidPrint(int[] at) throws Exception {
        long mark = serverEvents().mark();
        ForgedMachinePress.send(bot(), at[0], at[1], at[2], 12);
        return awaitAsteroidRequest(mark, at, 12);
    }

    private void selectAsteroid(int[] at, int button) throws Exception {
        long mark = serverEvents().mark();
        bot().clickButtonById(button);
        awaitAsteroidRequest(mark, at, 11);
    }

    private String awaitAsteroidRequest(long mark, int[] at, int packet) throws Exception {
        return serverEvents().awaitRecordWithFields(mark, "observatory_request_applied", "the addressed asteroid request",
                GUI_LINK_BUDGET_TICKS, "dim", String.valueOf(plot().dim), "pos", at[0] + "," + at[1] + "," + at[2], "id", String.valueOf(packet));
    }

    private JsonObject machineGuiReading(String method) throws Exception {
        return new com.google.gson.JsonParser().parse(bot().invokeStaticInt(MachineGuiReading.class.getName(), method)
                .get("returned").getAsString()).getAsJsonObject();
    }

    private void clickAsteroidControl(int relativeX, String what) throws Exception {
        leftClickMachineControlAndAwaitReopen(relativeX, 128, what);
    }

    private void clickRegistryScan() throws Exception {
        leftClickMachineControlAndAwaitReopen(142, 128, "scan satellites into the addressed registry");
    }

    private void leftClickMachineControlAndAwaitReopen(int relativeX, int relativeY, String what) throws Exception {
        JsonObject origin = machineGuiReading("originOnClient");
        long mark = clientEvents().mark();
        bot().input().click(origin.get("x").getAsInt() + relativeX, origin.get("y").getAsInt() + relativeY, 0);
        clientEvents().awaitField(mark, "client_gui_opened", "gui", "GuiModular", what, GUI_LINK_BUDGET_TICKS);
    }

    @Pins("INV-IVC-07")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "ModuleContainerPanYOnly#renderForeground",
            at = "readsWheelDuringRender() && isMouseInBounds", replacedBy = "isMouseInBounds",
            fails = "one wheel notch must move the cached list once", on = "2026-11-25")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "TileOrbitalRegistry#buildSatelliteListWindow",
            at = "sizeX, sizeY, listScroll",
            replacedBy = "sizeX, sizeY, (world.getTileEntity(pos.add(-3, 0, 0)) instanceof TileOrbitalRegistry ? ((TileOrbitalRegistry) world.getTileEntity(pos.add(-3, 0, 0))).listScroll : listScroll)",
            fails = "another registry must keep its own untouched scroll position", on = "2026-11-25")
    @Test public void aRegistryScrollStaysLocalAndCurrentlyCountsOneNotchTwice() throws Exception {
        // Six rows give 18 * 5 - 48 = 42 pixels of travel, enough for two unclipped 20-pixel movements.
        for (int i = 0; i < 6; i++) arrange("stellurgytest satellite create " + plot().dim + " optical");
        int[] first = placeMachineAndStandOnIt("stellurgy:orbitalRegistry");
        int[] other = new int[]{first[0] + 3, first[1], first[2]};
        arrange("stellurgytest place " + plot().dim + " " + other[0] + " " + other[1] + " " + other[2]
                + " stellurgy:orbitalRegistry").requireOk("a second registry within the player's reach");
        for (int[] at : new int[][]{other, first}) {
            act("stellurgytest machine try-complete " + plot().dim + " " + at[0] + " " + at[1] + " " + at[2]);
            openMachineGui(at);
            clickRegistryScan();
            bot().closeScreen();
        }
        openMachineGui(first);
        bot().screenshot("registry-wheel-ready");
        scrollListOnce();
        assertEquals("one wheel notch must move the cached list once", -20,
                machineGuiReading("scrollOnClient").get("scroll").getAsInt());
        bot().closeScreen();
        openMachineGui(other);
        bot().screenshot("other-registry-list-ready");
        assertEquals("another registry must keep its own untouched scroll position", 0,
                machineGuiReading("scrollOnClient").get("scroll").getAsInt());
        bot().closeScreen();
    }

    @Pins("INV-IVC-07")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "ModuleContainerPanYOnlyWithScrollCache#saveScrollIfChanged",
            at = "memory.offset = y;", replacedBy = "",
            fails = "reopening the first machine must recover its own scroll", on = "2026-11-25")
    @Test public void scrollingBelongsToEachMachineAndEndsWithItsClientCopy() throws Exception {
        warmupPlotChunks();
        for (int i = 0; i < 8; i++) {
            arrange("stellurgytest satellite create " + plot().dim + " optical").requireOk("populate the registry list");
        }
        int[][] machines = new int[4][];
        int[] offsets = new int[machines.length];
        for (int i = 0; i < machines.length; i++) {
            int x = plot().x(16 + (i % 2) * 24), z = plot().z(i < 2 ? 16 : 64);
            machines[i] = new int[]{x, Y, z};
            String where = plot().dim + " " + x + " " + Y + " " + z;
            if (i < 2) {
                arrange("stellurgytest place " + where + " stellurgy:orbitalRegistry").requireOk("place a registry");
            } else {
                arrange("stellurgytest fixture multiblock observatory " + where).requireOk("stand another observatory");
                arrange("stellurgytest place " + plot().dim + " " + (x + 2) + " " + Y + " "
                        + (z + 1) + " stellurgy:loader 0").requireOk("fit the scan's distance-data bus");
            }
            act("stellurgytest machine try-complete " + where);
            arrange("stellurgytest fill " + plot().dim + " " + (x - 1) + " " + Y + " " + (z - 1) + " "
                    + (x + 1) + " " + Y + " " + (z - 1) + " minecraft:stone");
            if (i >= 2) arrange("stellurgytest infra databus-set-data " + plot().dim + " " + (x + 2) + " "
                    + Y + " " + (z + 1) + " DISTANCE 2000").requireOk("supply data for an actual asteroid scan");
            showMachineList(machines[i], i >= 2);
            if (i < 2) clickRegistryScan();
            else clickAsteroidControl(132, "scan into this observatory's own list");
            assertEquals("a different machine must start at the top", 0, machineGuiReading("scrollOnClient").get("scroll").getAsInt());
            scrollListOnce();
            if (i % 2 == 1) scrollListOnce();
            offsets[i] = machineGuiReading("scrollOnClient").get("scroll").getAsInt();
            scenario().requireArranged("the wheel must move this actual machine list", offsets[i] < 0);
            if (i % 2 == 1) scenario().requireArranged("the two machines must hold distinct positions", offsets[i] != offsets[i - 1]);
            bot().closeScreen();
        }
        for (int i = 0; i < machines.length; i++) {
            showMachineList(machines[i], i >= 2);
            assertEquals("reopening the first machine must recover its own scroll: machine " + i,
                    offsets[i], machineGuiReading("scrollOnClient").get("scroll").getAsInt());
            bot().closeScreen();
        }
        for (int dim : new int[]{-1, plot().dim}) {
            long mark = clientEvents().mark();
            arrange("stellurgytest tp " + dim).requireOk("replace the client's world and its tile copies");
            ClientEvents.awaitDim(clientEvents(), mark, dim, "the world must change", GUI_LINK_BUDGET_TICKS);
        }
        for (int i = 0; i < machines.length; i++) {
            showMachineList(machines[i], i >= 2);
            assertEquals("a new client copy must forget the old scroll", 0,
                    machineGuiReading("scrollOnClient").get("scroll").getAsInt());
            bot().closeScreen();
        }
    }

    private void showMachineList(int[] at, boolean observatory) throws Exception {
        bot().closeScreen();
        standOnFloorTheClientHolds(at[0] + 0.5D, at[1] + 1, at[2] - 0.5D, 0f, 0f,
                "stand beside the addressed machine");
        openMachineGui(at);
        int tab = machineGuiReading("originOnClient").get("tab").getAsInt();
        int wanted = observatory ? 1 : 0;
        if (tab != wanted) clickAndAwaitReopen(wanted, "the addressed machine's list tab");
        bot().screenshot("machine-list-ready");
    }

    private void scrollListOnce() throws Exception {
        JsonObject list = machineGuiReading("scrollOnClient");
        bot().input().scrollOneNotch(list.get("x").getAsInt(), list.get("y").getAsInt(), false);
    }

    // ── observatory: the region scan ──────────────────────────────────────────

    /**
     * Builds the observatory as a REAL multiblock and stands the player beside its controller.
     *
     * <p>A bare controller block is not enough here, and the difference is not cosmetic: a
     * multiblock machine refuses to open its GUI until its structure validates, so a lone block
     * right-clicks to nothing at all (measured — the click returned PASS with no screen). The
     * fixture's footprint runs from the controller towards +Z and +Y, so the player is placed on the
     * -Z side, which is the one face left in the open.</p>
     */
    private int[] buildObservatoryAndStandBesideIt() throws Exception {
        int dim = plot().dim;
        int x = plot().x(MACHINE_DX);
        int z = plot().z(MACHINE_DZ);

        scenario().arranging("build the observatory multiblock at " + x + "," + Y + "," + z);
        warmupPlotChunks();
        String fixture = arrange("stellurgytest fixture multiblock observatory " + dim + " " + x + " " + Y
                + " " + z).raw();
        scenario().requireArranged("fixture multiblock observatory failed: " + fixture,
                Reply.of(fixture).ok());

        // ONE ask: libVulpes' `attemptCompleteStructure` walks the structure's blocks synchronously
        // inside the probe call, so no amount of ticking turns a refusal into a success. An eight-ask
        // retry stood here; with every ask logged (2026-09-28), this validation and the 26 others in
        // the server tier succeeded on the first. A refusal is the fixture's to explain.
        String completed = act("stellurgytest machine try-complete " + dim + " " + x + " " + Y + " " + z).raw();
        scenario().requireArranged("the observatory structure must validate on the first ask: "
                        + completed,
                Reply.of(completed).bool("isComplete"));

        // Stand on the structure's open face, one block from the controller, looking at it. The
        // footing is not decoration: the fixture clears its own footprint to air, and a player
        // teleported into that air FALLS — measured, and it reads exactly like a dead click,
        // because the server silently drops an interaction from out of reach.
        StringBuilder footing = new StringBuilder();
        for (int dx = -1; dx <= 1; dx++) {
            footing.append(arrange("stellurgytest place " + dim + " " + (x + dx) + " " + Y + " " + (z - 1)
                    + " minecraft:stone").raw()).append(' ');
        }
        // Stand in the MIDDLE of the footing block, not at its edge: the block at z-1 spans
        // [z-1, z), so z-1.5 is half a block beyond it and over open air.
        //
        // The fall this used to suffer under load (y ≈ 148.8 with the footing at 150) is a placement
        // into a chunk column the client had not been sent: it shows a blank stand-in there, sees air
        // under its feet and falls, and the server accepts the fall. Re-issuing the teleport and
        // ending the wait on ANY applied position write did not ask the question that matters. The
        // placement now waits for the client to hold the real column first (its own
        // `chunk_data_applied`), then places once and links on the placement landing near the stand.
        standOnFloorTheClientHolds(x + 0.5, Y + 1, z - 0.5, 0f, 0f,
                "the player must be put on the footing beside the machine");
        double standingY = bot().reportState().get("playerY").getAsDouble();
        scenario().requireArranged("the player fell off the footing (y=" + standingY + ", wanted "
                + (Y + 1) + ") — every click from here would be out of reach."
                + " footingPlacements=" + footing
                + " blockUnderFoot=" + bot().blockState(x, Y, z - 1)
                + " controller=" + bot().blockState(x, Y, z),
                Math.abs(standingY - (Y + 1)) <= 1.0);
        return new int[]{x, Y, z};
    }

    /**
     * The telescope's third tab, driven with nothing but clicks: switch to it, aim the instrument
     * farther out, press Observe, and let the observation finish — then check the crystal sitting in
     * the machine holds an address it did not have before.
     *
     * <p>The button ids are the tile's own module ids, which libVulpes puts straight on the
     * GuiButton: 2 is the third tab (the tab strip numbers itself from 0), 5 is the distance
     * increment and 6 is Observe. The tab strip and the machine share one id space, which is why the
     * scan controls were given ids above the strip's.</p>
     *
     * <p>The aim is read back from the SERVER after the clicks and the fixture system is placed at
     * whatever distance the clicks actually produced — so the arrangement follows the GUI rather
     * than assuming it worked.</p>
     */
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "TileObservatory#useNetworkData",
            at = "scanDistance = Math.max(1, Math.min(reach, scanDistance + nbt.getInteger(\"d\")));", replacedBy = "",
            fails = "clicking the distance button twice must move the aim out from 1", on = "2026-10-18")
    @NotYetRed(prose = "NOT YET, with {@code ClientEvents#placeOntoGroundItHolds} at"
            + " {@code awaitPlacedNear(clientLog, placeMark, x, z, what, tickBudget);} for the stand wait in"
            + " {@link #buildObservatoryAndStandBesideIt}: it links on the client's {@code chunk_data_applied}"
            + " and {@code client_pos_look_applied}, both of which vanilla decides (the chunk send and the"
            + " teleport's position packet) — no Stellurgy code sits on that path to invert, so the only red"
            + " this wait can show is an arrangement failure, which is the outcome it exists to name.")
    @Test
    public void theOperatorAimsTheTelescopeAndObservesWithNothingButClicks() throws Exception {
        int dim = plot().dim;
        int[] at = buildObservatoryAndStandBesideIt();
        String where = dim + " " + at[0] + " " + at[1] + " " + at[2];

        scenario().arranging("a blank crystal in the machine, and the default (no-research) regime");
        // The default game: without the research master switch a survey is not a matter of time —
        // what the instrument reaches, it resolves. That is what the player at this GUI sees, so it
        // is what this drives.
        arrange("stellurgytest config set planetsMustBeDiscovered false").raw();
        arrange("stellurgytest config set telescopeScanBaseTicks 0");
        arrange("stellurgytest config set telescopeLimitingMagnitude 30");
        arrange("stellurgytest config set telescopeConeHalfAngleDegrees 20");
        String crystal = arrange("stellurgytest telescope crystal " + where).raw();
        scenario().requireArranged("could not put a crystal in the observatory: " + crystal,
                Reply.of(crystal).ok());

        // The reader REFUSES a world with no galactic address, so the arrangement check that used to
        // stand here — a `contains` on the rendered `"origin":"` — is the read itself.
        TelescopeReading before = TelescopeReading.at(c -> read(c).raw(), where);
        long[] home = before.originSectors();
        scenario().record("origin", before.originCellKey());

        scenario().arranging("open the observatory and switch to its region-scan tab");
        String screen = openMachineGui(at);
        scenario().record("screen", screen)
                .describeOnFailureWith("stellurgytest telescope info " + where);
        // Each of these presses is a round trip the server closes by RE-OPENING the GUI from inside
        // the handler that applied it (TileObservatory.useNetworkData: tab switch, aim distance),
        // so the client's own record of that screen is the press's receipt — and the next press
        // must land on the re-opened screen anyway.
        clickAndAwaitReopen(2, "the region-scan tab");

        scenario().asserting("the aim buttons reach the machine, and Observe starts the look");
        clickAndAwaitReopen(5, "the first aim-distance press");
        clickAndAwaitReopen(5, "the second aim-distance press");

        TelescopeReading aimed = TelescopeReading.at(c -> read(c).raw(), where);
        long aimDistance = aimed.aimDistance;
        assertTrue("clicking the distance button twice must move the aim out from 1: " + aimed.raw(),
                aimDistance > 1);

        // Put a system where the operator has it pointed — the default aim is +X, and the distance is
        // whatever his clicks produced. The aim is counted in STEPS of one star's territory, so the
        // cell it lands on is that many strides out; the seat is offset inside the territory, since
        // what a look must find is the system that OWNS the cell and not a star standing on it.
        long stepCells = aimed.stepCells;
        String system = arrange("stellurgytest telescope system "
                + (home[0] + aimDistance * stepCells + 13L)
                + " " + home[1] + " " + home[2]).raw();
        scenario().requireArranged("could not place a system to be found: " + system,
                Reply.of(system).ok());

        // Observe. The survey is a chain and is asserted as one: the aim ACCEPTED the region (it can
        // refuse — no origin, or a region it will not look at, and production only logs that), and
        // then the survey step actually MOVED (a completion pass that finds no crystal, no cell due
        // or too little distance data returns changing nothing, and says nothing). A red used to be
        // 400 ticks of telescope JSON that could not tell those apart.
        Events events = serverEvents();
        long scanMark = events.markInstrumented();
        bot().clickButtonById(6);
        events.assertChain(scanMark, "pressing Observe must reach the instrument, be ACCEPTED as a"
                        + " region to look at, and then advance the survey", 600,
                "region_scan_begun", "region_scan_advanced");
        String begun = events.since(scanMark, "region_scan_begun");
        assertTrue("the instrument must ACCEPT the region the operator aimed it at - a refusal here"
                + " is production's own verdict and the crystal below could never fill: " + begun,
                Events.anyRecordHas(begun, "accepted", "true"));

        scenario().measuring("the crystal in the machine, after a survey driven only by clicks");
        // The addresses ARE an accumulation and stay a single read — but what the test was waiting
        // for is not the accumulation, it is the completion pass that feeds it, and production
        // records that: `region_scan_advanced` is taken when a pass CHANGES what the instrument
        // holds, and carries the discovery count it ended on. So the wait is that record with a
        // non-zero count, and the crystal is read once afterwards. The old poll asked the crystal
        // twenty times and, on expiry, reported the same zero it had read at the start.
        events.awaitMatching(scanMark, "region_scan_advanced",
                MachineGuiClientGroupTest::anyDiscoveryResolved,
                "carrying a non-zero discovery count",
                "a survey driven entirely from the GUI must resolve at least one look into a"
                        + " discovery before the crystal can hold an address", 400);
        TelescopeReading done = TelescopeReading.at(c -> read(c).raw(), where);
        assertTrue("a survey driven entirely from the GUI left the crystal empty: " + done.raw()
                        + " surveySteps=" + events.since(scanMark, "region_scan_advanced"),
                done.addressesOnCrystal() >= 1);

        bot().closeScreen();
    }

    // ── planet selector ───────────────────────────────────────────────────────

    /**
     * From {@code PlanetSelectorGuiE2ETest}. Introspects the open GUI's buttons via
     * {@code report_buttons}, then clicks a planet button <em>by its stable mod-assigned id</em>
     * ({@code GuiButton.id} == the planet's dimension id; see {@code ModulePlanetSelector}).
     * Clicking a planet fires {@code TilePlanetSelector.onSelected} &rarr; {@code PacketMachine}
     * &rarr; server {@code useNetworkData} &rarr; {@code dimCache}, which the
     * {@code /stellurgytest selector info} probe then confirms — the whole client&rarr;server selection
     * round-trip rather than just "the GUI opened".
     *
     * Pins INV-IVC-03 (clicking a planet button on the selector registers a server-side selection).
     */
    @Pins("INV-IVC-03")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "TilePlanetSelector#useNetworkData",
            at = "container.setSelectedSystem(dimId); selectSystem(dimId);", replacedBy = "",
            fails = "clicking planet button 0 did not register a selection server-side", on = "2026-10-18")
    @Test
    public void selectingPlanetUpdatesServerSelection() throws Exception {
        int[] at = placeMachineAndStandOnIt("stellurgy:planetSelector");

        scenario().arranging("open the planet selector's GUI");
        String screen = openMachineGui(at);
        scenario().record("screen", screen)
                .describeOnFailureWith("stellurgytest selector info " + plot().dim + " " + at[0] + " "
                        + at[1] + " " + at[2]);

        scenario().measuring("pick a planet button by id range (control buttons sit outside it)");
        JsonObject buttons = bot().reportButtons();
        int planetId = ClientGuiTestSupport.findButtonId(buttons, 0, STAR_ID_OFFSET);
        scenario().requireArranged("no clickable planet button in selector GUI: " + buttons,
                planetId != Integer.MIN_VALUE);
        scenario().record("planetButtonId", planetId);

        scenario().asserting("clicking it registers the selection server-side");
        long selectMark = serverEvents().markInstrumented();
        bot().clickButtonById(planetId);
        serverEvents().awaitField(selectMark, "selector_selection_set", "pos",
                at[0] + "," + at[1] + "," + at[2],
                "clicking planet button " + planetId + " must reach THIS selector's server copy",
                GUI_LINK_BUDGET_TICKS);

        String selectorInfo = read("stellurgytest selector info " + plot().dim + " " + at[0] + " " + at[1]
                + " " + at[2]).raw();
        assertTrue("clicking planet button " + planetId
                + " did not register a selection server-side: " + selectorInfo,
                Reply.of(selectorInfo).bool("hasSelection"));
        assertTrue("selection did not resolve to a planet: " + selectorInfo,
                Reply.of(selectorInfo).has("selectedDim"));

        bot().closeScreen();
    }

    /**
     * The planet selector's star map, as it opens: 100 GUI pixels per AU of a planet's orbit,
     * measured from the edge of a 50-pixel stellar disc. That is the scale the map was drawn at
     * before the distance unit became a length — then a unit was a hundredth of an AU and one unit
     * was one pixel — and the change was ratified as one of representation, so the picture did not
     * move.
     *
     * <p>Acceptance, stated before the code: Earth's button centre stands {@code 100 x a + 50} pixels
     * from Sol's, {@code a} being Earth's orbit in AU as the server holds it, within 2 x sqrt(2)
     * pixels (derived beside the assertion). Read raw, a 100 km unit puts it 1.5 million pixels out on a
     * 2 000-pixel map, which is why the rocket's selector could not be clicked.</p>
     *
     * <p>Earth's orbit of one AU is also the default a body takes when nothing states one. That
     * coincidence hides nothing here: the subject is the SCALE, and the raw form misplaces a planet
     * at any orbit.</p>
     *
     * <p>What this does not see: the planetary view (a planet and its moons), pinned by
     * {@link #thePlanetaryViewDrawsAMoonWhereItDrewLunaAt150}, and the rocket's own selector, which
     * opens the same module over a rocket.</p>
     */
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "ModulePlanetSelector#renderStarSystem",
            at = "double orbitPx = properties.getOrbitalDist() / (double) AstronomicalBodyHelper.DISTANCE_UNITS_PER_AU"
                    + " * MAP_PIXELS_PER_AU * distanceZoomMultiplier;",
            replacedBy = "double orbitPx = properties.getOrbitalDist() * distanceZoomMultiplier;",
            fails = "Earth (1.0 AU) must be drawn 150.0 pixels from its star", on = "2026-10-18")
    @Test
    public void theStarMapDrawsAPlanetAtAHundredPixelsPerAu() throws Exception {
        int[] at = placeMachineAndStandOnIt("stellurgy:planetSelector");

        scenario().arranging("open the planet selector's star map");
        String screen = openMachineGui(at);
        scenario().record("screen", screen);

        Reply earth = Reply.of(read("stellurgytest planet info 0").raw());
        double orbitAu = earth.longInteger("orbitalDistance")
                / (double) dev.stannismod.stellurgy.util.AstronomicalBodyHelper.DISTANCE_UNITS_PER_AU;
        scenario().record("earthOrbitAu", orbitAu);

        scenario().measuring("the star's button and Earth's, as the open GUI lays them out");
        JsonObject buttons = bot().reportButtons();
        int solButtonId = STAR_ID_OFFSET + earth.integer("starId");
        JsonObject sol = null;
        JsonObject earthButton = null;
        for (JsonElement element : buttons.getAsJsonArray("buttons")) {
            JsonObject button = element.getAsJsonObject();
            int id = button.get("id").getAsInt();
            if (id == solButtonId) {
                sol = button;
            } else if (id == 0) {
                earthButton = button;
            }
        }
        scenario().requireArranged("the star map must carry Earth's star and Earth itself: " + buttons,
                sol != null && earthButton != null);
        // The disc a planet's orbit is measured from: the star view's `(int) (planetSizeMultiplier *
        // 100)` at the 0.5 the map opens with (ModulePlanetSelector.java:156, :331). Sol's own button
        // is drawn that wide too, which is what this reads, so a map that opened at another size is
        // refused here rather than read as a wrong scale.
        scenario().requireArranged("Sol's disc must be the 50 pixels the orbit is measured from: " + sol,
                sol.get("width").getAsInt() == STAR_DISC_PX);

        double dx = centreOf(earthButton, "x", "width") - centreOf(sol, "x", "width");
        double dy = centreOf(earthButton, "y", "height") - centreOf(sol, "y", "height");
        double expected = orbitAu * 100d + STAR_DISC_PX;
        // The slack, derived from how the buttons are placed: per axis the planet's offset is an int
        // truncation (below 1 pixel) and each of the two buttons' half-widths can round by half a
        // pixel, so each axis is off by under 2 and the distance by under 2 x sqrt(2).
        double tolerance = 2d * Math.sqrt(2d);

        scenario().asserting("Earth stands 100 pixels per AU beyond the star's disc");
        assertEquals("Earth (" + orbitAu + " AU) must be drawn " + expected + " pixels from its star, slack "
                + tolerance + ": sol=" + sol + " earth=" + earthButton, expected, Math.hypot(dx, dy), tolerance);

        bot().closeScreen();
    }

    /**
     * The planet selector's PLANETARY view — a planet and its moons, entered by clicking the planet
     * twice on the star map — draws each moon as it drew one while Luna stood at 150: half a pixel
     * per moon-view unit at the zoom the view opens with, measured from the edge of the planet's
     * disc, the moon-view distance being 150 for a moon at Luna's distance.
     *
     * <p>Acceptance, stated before the code: each moon's button centre stands
     * {@code 0.5 x 150 x orbit / 3 844 + W} pixels from Earth's, {@code W} being Earth's button width
     * as the open GUI reports it and {@code orbit} the moon's distance as the server holds it — 75 +
     * W for Luna — within 2 x sqrt(2) pixels, the same button-placement rounding as the star map's.
     * Read raw, Luna stands 1 922 + W pixels out, off the 2 000-pixel map.</p>
     *
     * <p>What this does not see: the rocket's own selector, which opens the same module; and a moon
     * at any distance but the one the world's moons stand at — the proportion is pinned in
     * {@code AstronomicalBodyHelperTest}.</p>
     */
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "ModulePlanetSelector#renderPlanetarySystem",
            at = "AstronomicalBodyHelper.moonViewUnits(properties.orbitalDist) * MAP_PIXELS_PER_MOON_VIEW_UNIT",
            replacedBy = "properties.orbitalDist",
            fails = "each moon must be drawn 0.5 x moonViewUnits", on = "2026-10-18")
    @Test
    public void thePlanetaryViewDrawsAMoonWhereItDrewLunaAt150() throws Exception {
        int[] at = placeMachineAndStandOnIt("stellurgy:planetSelector");

        scenario().arranging("open the planet selector and click Earth twice to enter its planetary view");
        scenario().record("screen", openMachineGui(at));
        java.util.Map<Integer, Long> moonOrbits = new java.util.HashMap<>();
        for (int dim : dev.stannismod.stellurgy.test.DimList.from(c -> read(c).raw()).registered()) {
            Reply body = Reply.of(read("stellurgytest planet info " + dim).raw());
            // `planet info` on a registered dimension: the producer always writes parent.
            if (body.integer("parent") == 0) {
                moonOrbits.put(dim, body.longInteger("orbitalDistance"));
            }
        }
        scenario().requireArranged("Earth must have a moon for the planetary view to draw one", !moonOrbits.isEmpty());
        scenario().record("moonOrbits", moonOrbits.toString());

        // A player's click on a map button is two things at once: the button's action (select, then
        // zoom) and the mouse press the map rebuilds itself on. The harness cannot aim the hardware
        // mouse the map's own button loop reads (ModuleContainerPan.onMouseClicked reads
        // Mouse.getX/getY, not the click's coordinates), so the two halves are driven apart: the
        // action by button id, twice, then one press at the screen corner for the rebuild. The
        // rebuild runs inside that press, on the client thread, so the report below reads its result.
        scenario().requireArranged("the star map must carry Earth's button to click",
                buttonWithId(bot().reportButtons(), 0) != null);
        bot().clickButtonById(0);
        bot().clickButtonById(0);
        bot().clickScreenPoint(0, 0, 0);

        scenario().measuring("Earth's button and each moon's, as the planetary view lays them out");
        JsonObject buttons = bot().reportButtons();
        JsonObject earth = buttonWithId(buttons, 0);
        scenario().requireArranged("the planetary view must carry Earth and no star: " + buttons,
                earth != null && buttonWithId(buttons, STAR_ID_OFFSET) == null);
        int earthWidth = earth.get("width").getAsInt();

        StringBuilder expectedText = new StringBuilder();
        StringBuilder drawnText = new StringBuilder();
        double[] expected = new double[moonOrbits.size()];
        double[] drawn = new double[moonOrbits.size()];
        int i = 0;
        for (java.util.Map.Entry<Integer, Long> moon : moonOrbits.entrySet()) {
            JsonObject button = buttonWithId(buttons, moon.getKey());
            scenario().requireArranged("the planetary view must carry moon " + moon.getKey() + ": " + buttons,
                    button != null);
            // 0.5, 150 and 3 844: the view's zoom-1 distance multiplier (production's redrawSystem),
            // Luna's view distance as it stood before her distance was corrected, and her real one.
            expected[i] = 0.5d * 150d * moon.getValue()
                    / dev.stannismod.stellurgy.util.AstronomicalBodyHelper.MOON_REFERENCE_UNITS + earthWidth;
            drawn[i] = Math.hypot(centreOf(button, "x", "width") - centreOf(earth, "x", "width"),
                    centreOf(button, "y", "height") - centreOf(earth, "y", "height"));
            expectedText.append(moon.getKey()).append('=').append(expected[i]).append(' ');
            drawnText.append(moon.getKey()).append('=').append(drawn[i]).append(' ');
            i++;
        }
        // The slack, derived from how the buttons are placed: per axis the moon's offset is an int
        // truncation (below 1 pixel) and each of the two buttons' half-widths can round by half a
        // pixel, so each axis is off by under 2 and the distance by under 2 x sqrt(2).
        double tolerance = 2d * Math.sqrt(2d);

        scenario().asserting("each moon stands where the view drew Luna while she stood at 150");
        org.junit.Assert.assertArrayEquals("each moon must be drawn 0.5 x moonViewUnits + Earth's width ("
                + earthWidth + ") pixels from Earth, slack " + tolerance + ": expected " + expectedText
                + "drawn " + drawnText + "earth=" + earth, expected, drawn, tolerance);

        bot().closeScreen();
    }

    /** The button carrying {@code id} in a {@code report_buttons} reply, or null when there is none. */
    private static JsonObject buttonWithId(JsonObject report, int id) {
        for (JsonElement element : report.getAsJsonArray("buttons")) {
            JsonObject button = element.getAsJsonObject();
            if (button.get("id").getAsInt() == id) {
                return button;
            }
        }
        return null;
    }

    /** The star view's stellar disc, in GUI pixels, at the size the map opens with. */
    private static final int STAR_DISC_PX = 50;

    /** A reported button's centre along one axis. */
    private static double centreOf(JsonObject button, String edge, String extent) {
        return button.get(edge).getAsInt() + button.get(extent).getAsInt() / 2d;
    }

    // ── navigation console ────────────────────────────────────────────────────

    /**
     * From {@code NavigationComputerGuiE2ETest}. The navigation console driven the way a pilot
     * drives it: right-click it open, then nothing but button clicks.
     *
     * <p>What is pinned, in the order the pilot does it:</p>
     * <ol>
     *   <li><b>Arming with nowhere to go is refused.</b> The negative comes first because it
     *       doubles as the proof that a click on this GUI reaches the server at all — and that
     *       proof is the console's own record of the command arriving, with the console's REFUSAL
     *       as the second half of the pair rather than the sentence it answers with.</li>
     *   <li><b>Copying a brought crystal does not empty it.</b></li>
     *   <li><b>The console lists what the ship now knows</b>, read off the real GUI's buttons.</li>
     *   <li><b>Picking a listed address aims the ship at THAT address.</b></li>
     *   <li><b>Arm, then disarm</b> — each a decision the console records, each reflected in the
     *       state that outlives it.</li>
     * </ol>
     *
     * <p>Runs on a console standing in the world, NOT on an assembled ship: the harness's
     * right-click takes literal coordinates and has no raycast, so a block that lives in a ship's
     * subspace cannot be clicked. That is a limit of the instrument, not of the contract — and the
     * pilot can legitimately arm before assembly, which is what this does.</p>
     */
    @Test
    public void thePilotCopiesPicksAndArmsAtTheConsoleWithNothingButClicks() throws Exception {
        int dim = plot().dim;
        int[] at = placeMachineAndStandOnIt("stellurgy:navigationComputer");
        int navX = at[0], navY = at[1], navZ = at[2];
        String where = dim + " " + navX + " " + navY + " " + navZ;
        scenario().describeOnFailureWith("stellurgytest nav status " + where);

        scenario().arranging("seed the brought crystal and give the ship a blank one to copy into");
        String seed = arrange("stellurgytest nav crystal " + where + " 0 " + SEEDED + " " + FIRST_SECTOR).raw();
        scenario().requireArranged("the source slot must hold a crystal carrying " + SEEDED
                + " addresses: " + seed, String.valueOf(SEEDED).equals(Reply.of(seed).text("addresses")));
        // The ship's own crystal is the DESTINATION, and the copy is add-only into it: with that
        // slot empty there is nowhere to copy to and the button is a silent no-op.
        String shipCrystal = arrange("stellurgytest nav crystal " + where + " 1 0").raw();
        scenario().requireArranged("the ship slot must hold a (blank) crystal to copy INTO: "
                + shipCrystal, (Reply.of(shipCrystal).integer("addresses") == 0));
        NavStatus before = NavStatus.of(read("stellurgytest nav status " + where).raw());
        scenario().requireArranged("ARRANGEMENT CONTROL: the ship's own crystal must start EMPTY, "
                + "or the copy leg below cannot tell a successful copy from a pre-loaded console: "
                + before.raw(), before.shipCrystals == 0);

        emptyTheHand();
        String screen = openMachineGui(at);
        scenario().record("screen", screen);
        Events events = serverEvents();

        // ---- 1) Try to arm with nowhere to go. ------------------------------------------------
        // The chat overlay is no longer drained first. A mark taken before the click is what makes a
        // matching line belong to THIS stimulus, and it does it better than a clear: a clear leaves
        // a line already in flight, and it cannot see a reply that arrived and scrolled away.
        scenario().asserting("arming with no destination leaves the console unarmed");
        long refusalMark = events.markInstrumented();
        bot().clickButtonById(BUTTON_ARM);
        // The click REACHES the console, and the console REFUSES it. The two message links that
        // stood between those — the console's own tell, matched on a key, and the resolved line
        // hunted in the client's chat — are gone: what they said is that a refusal was announced,
        // and what this leg is about is that nothing was armed.
        //
        // This was ONE link for a while, because arming published nothing of its own: it is a state
        // on the tile, so once the announcement was struck out the ordered pair had no second half.
        // The COMMITMENT is now a decision of its own (`nav_arm_decided`, off the return of
        // production's `arm()`), which is what makes the refusal assertable as a refusal rather
        // than as an unchanged flag — and it separates the two failures the settled read below
        // cannot: a console that refused, and a console that armed something and lost it.
        events.assertChain(refusalMark, "a ARM click with nowhere to go must REACH the console and"
                        + " be REFUSED there — a click that never arrived, one that was refused,"
                        + " and one that armed and forgot are three different failures", 150,
                "nav_command_received", "nav_arm_decided");
        String refusals = events.since(refusalMark, "nav_arm_decided");
        // Printed on a GREEN run: `nav_arm_decided` and its three outcomes are new here, and a
        // reading that only ever appears inside a failure is a reading nobody has checked.
        System.out.println("[nav-console] arm decisions after the empty ARM click: "
                + Events.records(refusals));
        assertTrue("arming with nowhere to go must be refused FOR WANT OF A DESTINATION — the only"
                        + " meaning production's arm() has for false: " + refusals,
                Events.countRecords(refusals, "outcome", "REFUSED_NO_TARGET") > 0);
        NavStatus afterRefusal = NavStatus.of(read("stellurgytest nav status " + where).raw());
        assertFalse("arming with no destination chosen must leave the console UNARMED: "
                + afterRefusal.raw(), afterRefusal.armed);

        // ---- 2) Copy the brought crystal into the ship's own. ---------------------------------
        scenario().asserting("COPY writes the addresses across and leaves the source holding them");
        long copyMark = events.markInstrumented();
        bot().clickButtonById(BUTTON_COPY);
        events.assertChain(copyMark, "a COPY click must reach the console and the console must"
                        + " perform the copy - with no crystal in the ship slot the button is a"
                        + " silent no-op, which is the one thing polling the count could not tell"
                        + " from a slow round trip", 150,
                "nav_command_received", "crystal_copied");
        String copies = events.since(copyMark, "crystal_copied");
        assertTrue("the console must have had a ship crystal to copy INTO, or the counts below are"
                + " measuring the arrangement: " + copies, Events.anyRecordHas(copies, "shipCrystal", "true"));
        NavStatus copied = NavStatus.of(read("stellurgytest nav status " + where).raw());
        assertEquals("clicking COPY must write the brought crystal's addresses into the ship's own "
                + "crystal: " + copied.raw() + " copies=" + copies, SEEDED, copied.shipCrystals);
        assertEquals("and the brought crystal must KEEP them — the console exchanges knowledge, it "
                + "does not move it: " + copied.raw(), SEEDED, copied.sourceCrystals);

        // ---- 3) The console lists what the ship now knows. -------------------------------------
        // Reopened, because the address list is built when the screen is. The close is waited for as
        // the link it is — the server letting go of the container — rather than as a screen that
        // has gone blank, because a screen that only LOOKS closed re-opens on a stale list.
        long closeMark = events.mark();
        bot().closeScreen();
        events.await(closeMark, "container_closed", "closing the console must reach the SERVER: the"
                + " address list is rebuilt when the screen is, so a re-open over a container the"
                + " server still holds would list what the console knew before the copy", 60);
        openMachineGui(at);

        scenario().asserting("the console LISTS the addresses the ship now knows");
        JsonObject buttons = bot().reportButtons();
        int listed = countAddressButtons(buttons);
        assertEquals("the console must LIST the addresses the ship now knows — the pilot picks a "
                + "destination off this list, so a copy he cannot see is a copy he cannot use: "
                + buttons, SEEDED, listed);
        // NOT asserted here: the labels themselves. Every libVulpes module button is a
        // GuiImageButton built with an empty displayString and draws its caption itself, so the
        // harness's button report is structurally blind to it. What the list CONTAINS is pinned
        // below instead, by picking off it.

        // ---- 4) Pick one: the ship is aimed at THAT address. ------------------------------------
        scenario().asserting("picking the first listed address aims the ship at that address");
        long pickMark = events.markInstrumented();
        bot().clickButtonById(BUTTON_PICK_FIRST);
        events.assertChain(pickMark, "a PICK click must reach the console and the console must AIM:"
                        + " an index it cannot resolve is a silent no-op, and a target that stays"
                        + " null looks the same as a slow round trip", 150,
                "nav_command_received", "nav_target_picked");
        String picked = events.since(pickMark, "nav_target_picked");
        NavStatus aimed = NavStatus.of(read("stellurgytest nav status " + where).raw());
        String expected = FIRST_SECTOR + "_0_0";
        assertEquals("clicking the first listed address must aim the ship at THAT address — the "
                + "list's order is what the pilot picks by, so aiming at some other entry is the "
                + "same defect as not aiming at all: " + aimed.raw() + " aims=" + picked,
                expected, aimed.targetCell());

        // ---- 5) Arm, and stand down again. Both answered. ---------------------------------------
        scenario().asserting("arming a chosen destination is accepted, confirmed, and real");
        long armMark = events.markInstrumented();
        bot().clickButtonById(BUTTON_ARM);
        // The click reaches the console; the console then COMMITS. Two links stood between those —
        // `nav_console_told` matched on the message key, and the resolved line hunted in the
        // client's own chat — and both were about the ANSWER rather than about the act. What
        // replaces them is the act itself: production's own arm() verdict, in order after the
        // command that asked for it. The settled state is still read afterwards, because the
        // decision and the flag that survives it are two facts and a jump fires off the second.
        events.assertChain(armMark, "a ARM click on a chosen destination must reach the console and"
                        + " the console must COMMIT to it", 150,
                "nav_command_received", "nav_arm_decided");
        String arms = events.since(armMark, "nav_arm_decided");
        assertTrue("clicking ARM with a destination chosen must ARM the console, not refuse it: "
                        + arms, Events.countRecords(arms, "outcome", "ARMED") > 0);
        NavStatus armedStatus = NavStatus.of(read("stellurgytest nav status " + where).raw());
        assertTrue("arming a chosen destination must leave the console ARMED: " + armedStatus.raw(),
                armedStatus.armed);

        scenario().asserting("pressing the same button again stands the jump down, and says so");
        long disarmMark = events.markInstrumented();
        bot().clickButtonById(BUTTON_ARM);
        events.assertChain(disarmMark, "a second ARM click must reach the console and STAND IT"
                        + " DOWN", 150, "nav_command_received", "nav_arm_decided");
        String disarms = events.since(disarmMark, "nav_arm_decided");
        System.out.println("[nav-console] arm decisions: armed=" + Events.records(arms)
                + " disarmed=" + Events.records(disarms));
        // DISARMED and not "ARMED again": the record is taken on the EDGE, so a console that was
        // already unarmed produces nothing here at all — which is exactly the failure a state read
        // alone cannot see, because an unarmed console reads unarmed either way.
        assertTrue("the second click must be the console STANDING DOWN — a record of anything else"
                        + " means the first click did not leave it armed: " + disarms,
                Events.countRecords(disarms, "outcome", "DISARMED") > 0);
        NavStatus disarmedStatus = NavStatus.of(read("stellurgytest nav status " + where).raw());
        assertFalse("a disarmed console must not stay armed: " + disarmedStatus.raw(),
                disarmedStatus.armed);

        bot().closeScreen();
    }

    /** How many address-pick buttons the open console shows. */
    private static int countAddressButtons(JsonObject reportButtons) {
        JsonArray list = reportButtons.getAsJsonArray("buttons");
        int found = 0;
        for (JsonElement element : list) {
            JsonObject button = element.getAsJsonObject();
            if (button.get("id").getAsInt() >= BUTTON_PICK_FIRST
                    && button.get("visible").getAsBoolean()) {
                found++;
            }
        }
        return found;
    }

    /** Server-side clear + client-observed empty hand (a held stack can eat the right-click). */
    private void emptyTheHand() throws Exception {
        emptyTheHandOnClient("the bot's hand must be observably empty");
    }

    // ── inventory-bypass mixin ────────────────────────────────────────────────

    /**
     * Building the biome scanner's GUI off any space station does not throw on the client.
     *
     * <p>{@code TileBiomeScanner.getModules} runs on the client and asks
     * {@code SpaceObjectManager.getSpaceStationFromBlockCoords(pos)} for the orbiting planet; off a
     * station that lookup is null, and the deref crashed the client of a player opening the GUI. The
     * branch is reached only while {@code suitable} holds — the column below the scanner all air.
     * The overworld has no stations, so any overworld position is off-station.</p>
     *
     * <p>{@code getModules} is driven directly on the client's own tile through the bridge: the GUI
     * opens only on a complete multiblock, and the scanner's structure needs an aluminium-oredict
     * block only an external mod provides. What this does not see: the GUI being opened by a click.</p>
     *
     * <p>Everything the client must hold — the scanner and the cleared column — is changed BEFORE the
     * teleport, and each command is its own round trip, so those block changes were flushed to the
     * client on an earlier tick than the move; the client applying the move is the receipt for them.</p>
     */
    /**
     * A machine packet's address is the CLIENT's to write, so a press can name a weapon console its
     * sender is nowhere near. The server judges it by a chest's reach before any machine sees it
     * ({@code PacketSenderCheck#withinContainerReach}, read through {@code container_reach_judged}), and
     * a press from beyond it changes nothing; the same press from beside the console is let through
     * and holds the battery's fire.
     *
     * <p>Both presses are forged by the real client ({@link ForgedMachinePress}) rather than clicked:
     * a far player has no screen to click, and a modified client does not need one. That is the
     * subject — what the SERVER does with a press it did not see a screen for. What this does not see:
     * the screen's own button, which {@code WeaponClientGroupTest} drives, and a press
     * from another dimension (the forger can only address its own world).</p>
     */
    @LegacyWitness(prose = "with {@code PacketSenderCheck#withinContainerReach} at {@code <= CONTAINER_REACH_SQ}"
            + " answering {@code true}, this fails at \"the server judged a press from 24 blocks away as within"
            + " reach: {...container_reach_judged,...reachable:true}\" (2026-10-07).")
    @LegacyWitness(prose = "with {@code PacketMachine#executeServer} at {@code \"the sender is not within reach"
            + " of it (he is at \"} keeping its log line but not its {@code return}, this fails at \"a press from"
            + " beyond reach held the battery's fire anyway: {...holdFire:true...}\" (2026-10-07).")
    @LegacyWitness(prose = "with {@code PacketSenderCheck#withinContainerReach} at {@code <= CONTAINER_REACH_SQ}"
            + " answering {@code false}, this fails at \"the server refused a press from the player standing on the"
            + " console: {...reachable:false}\" (2026-10-07).")
    @LegacyWitness(prose = "with {@code TileWeaponConsole#useNetworkData} at {@code setHoldFire(!isHoldFire());}"
            + " removed, this fails at \"a press from the player standing on the console did not hold fire:"
            + " {...holdFire:false...}\" (2026-10-06).")
    @LegacyWitness(prose = "with {@code TileWeaponConsole#update} at {@code SubsystemNetworkManager.of(world).register(this);}"
            + " removed, this fails at the arrangement wait \"the console never joined a weapon network ... no"
            + " `weapon_orders_seeded` carrying consoles = 4144,150,4016\" (2026-10-06).")
    @NotYetRed(prose = "NOT YET, with {@code PacketSenderCheck#withinContainerReach} at"
            + " {@code <= CONTAINER_REACH_SQ} the seam both press waits link on, for the NEAR"
            + " {@code container_reach_judged} wait and the two {@code awaitClientPlacedNear} waits, for the"
            + " reasons given on {@link #aFireControlSensorPressFromBeyondReachChangesNothing}: a break silencing"
            + " the near press silences the far one first, and the placement waits link on vanilla's teleport.")
    @Test
    public void aWeaponConsolePressFromBeyondReachChangesNothing() throws Exception {
        int dim = plot().dim;
        int x = plot().x(MACHINE_DX);
        int z = plot().z(MACHINE_DZ);
        String console = dim + " " + x + " " + Y + " " + z;
        Events events = serverEvents();

        scenario().arranging("a weapon console with a turret beside it, so it commands a network");
        warmupPlotChunks();
        String turret = arrange("stellurgytest place " + dim + " " + (x + 1) + " " + Y + " " + z + " stellurgy:turret").raw();
        scenario().requireArranged("the turret must place: " + turret, Reply.of(turret).bool("placed"));
        long joined = events.markInstrumented();
        String placed = arrange("stellurgytest place " + console + " stellurgy:weaponConsole").raw();
        scenario().requireArranged("the console must place: " + placed, Reply.of(placed).bool("placed"));
        events.awaitRecordWithFields(joined, "weapon_orders_seeded",
                "the console never joined a weapon network, so a press has nothing to change",
                Weapons.ARRANGEMENT_TICKS, "consoles", Weapons.at(x, Y, z));
        Reply before = Reply.of(read("stellurgytest weaponconsole read " + console).raw()).requireOk("read the console");
        scenario().requireArranged("the console must command a network that is not holding fire: " + before,
                before.bool("network") && !before.bool("holdFire"));

        // FAR: on a block of its own, down the plot — FAR_FROM_CONSOLE squared against the 64 a chest allows.
        int farZ = z + FAR_FROM_CONSOLE;
        arrange("stellurgytest place " + dim + " " + x + " " + Y + " " + farZ + " minecraft:stone");
        long farStand = clientEvents().mark();
        arrange("tp @a " + (x + 0.5) + " " + (Y + 1) + " " + (farZ + 0.5) + " 0 0");
        awaitClientPlacedNear(farStand, x + 0.5, farZ + 0.5, "the press must leave from where he now stands");
        double farSq = serverDistanceSqTo(x, Y, z);
        scenario().requireArranged("the far press must leave from beyond reach: squared distance " + farSq
                + " on the server, against " + VANILLA_CONTAINER_REACH_SQ, farSq > VANILLA_CONTAINER_REACH_SQ);

        scenario().asserting("a press from beyond reach is judged out of reach and changes nothing");
        long farPress = events.mark();
        ForgedMachinePress.send(bot(), x, Y, z, CONSOLE_TOGGLE_HOLD_FIRE);
        String farJudged = events.awaitRecordWithFields(farPress, "container_reach_judged",
                "the server never judged the far press's reach: it never reached the server", GUI_LINK_BUDGET_TICKS,
                "pos", Weapons.at(x, Y, z));
        assertEquals("the server judged a press from " + FAR_FROM_CONSOLE + " blocks away as within reach: "
                + farJudged, "false", Events.text(farJudged, "reachable"));
        Reply afterFar = Reply.of(read("stellurgytest weaponconsole read " + console).raw()).requireOk("read the console");
        scenario().requireArranged("the console lost its network during the far press: " + afterFar,
                afterFar.bool("network"));
        assertFalse("a press from beyond reach held the battery's fire anyway: " + afterFar,
                afterFar.bool("holdFire"));

        scenario().asserting("the same press from the player standing on the console holds fire");
        long nearStand = clientEvents().mark();
        arrange("tp @a " + (x + 0.5) + " " + (Y + 1) + " " + (z + 0.5) + " 0 90");
        awaitClientPlacedNear(nearStand, x + 0.5, z + 0.5, "the press must leave from beside the console");
        double nearSq = serverDistanceSqTo(x, Y, z);
        scenario().requireArranged("the near press must leave from within reach: squared distance " + nearSq
                + " on the server, against " + VANILLA_CONTAINER_REACH_SQ, nearSq <= VANILLA_CONTAINER_REACH_SQ);
        long nearPress = events.mark();
        ForgedMachinePress.send(bot(), x, Y, z, CONSOLE_TOGGLE_HOLD_FIRE);
        String nearJudged = events.awaitRecordWithFields(nearPress, "container_reach_judged",
                "the server never judged the near press's reach: it never reached the server", GUI_LINK_BUDGET_TICKS,
                "pos", Weapons.at(x, Y, z));
        assertEquals("the server refused a press from the player standing on the console: " + nearJudged,
                "true", Events.text(nearJudged, "reachable"));
        Reply afterNear = Reply.of(read("stellurgytest weaponconsole read " + console).raw()).requireOk("read the console");
        assertTrue("a press from the player standing on the console did not hold fire: " + afterNear,
                afterNear.bool("holdFire"));
    }

    /**
     * The fire-control sensor's presses are judged as the weapon console's are: by a chest's reach,
     * before the sensor sees them ({@code container_reach_judged}), so a press from beyond it leaves its
     * mode alone, and the same press from the player standing on it is let through and switches it to
     * illuminating. Both presses are forged by the real client
     * ({@link ForgedMachinePress}); the screen's own button is {@code WeaponClientGroupTest}'s.
     */
    @LegacyWitness(prose = "(2026-10-06): {@code TileFireControlSensor#useNetworkData} at"
            + " {@code setMode(mode == SensorMode.ACTIVE ? SensorMode.PASSIVE : SensorMode.ACTIVE);}"
            + " removed fails \"a press from the player standing on the sensor did not switch it {...mode:PASSIVE...}\".")
    @LegacyWitness(prose = "with {@code PacketSenderCheck#withinContainerReach} at {@code <= CONTAINER_REACH_SQ}"
            + " answering {@code true}, this fails at \"the server judged a press from 24 blocks away as within"
            + " reach: {...container_reach_judged,...reachable:true}\" (2026-10-07).")
    @LegacyWitness(prose = "with {@code PacketMachine#executeServer} at {@code \"the sender is not within reach"
            + " of it (he is at \"} logging without its {@code return}, this fails at \"a press from beyond reach"
            + " switched the sensor anyway: {...mode:ACTIVE...}\" (2026-10-07).")
    @LegacyWitness(prose = "with {@code PacketSenderCheck#withinContainerReach} at {@code <= CONTAINER_REACH_SQ}"
            + " answering {@code false}, this fails at \"the server refused a press from the player standing on the"
            + " sensor: {...reachable:false}\" (2026-10-07).")
    @NotYetRed(prose = "NOT YET, with {@code PacketSenderCheck#withinContainerReach} at"
            + " {@code <= CONTAINER_REACH_SQ} the seam both press waits link on, for the NEAR"
            + " {@code container_reach_judged} wait and the two"
            + " {@code awaitClientPlacedNear} waits. Any production break that silences the near press silences"
            + " the far one first (one path, one seam), so it reds the far wait instead; the only break that"
            + " reaches the near wait alone is one conditional on distance — the reach decision itself, which the"
            + " near verdict after it pins. The placement waits link on vanilla's own position packet"
            + " ({@code client_pos_look_applied} after {@code /tp}); no Stellurgy code decides it, so there is"
            + " nothing of ours to break.")
    @Test
    public void aFireControlSensorPressFromBeyondReachChangesNothing() throws Exception {
        int dim = plot().dim;
        int x = plot().x(MACHINE_DX);
        int z = plot().z(MACHINE_DZ);
        String sensor = dim + " " + x + " " + Y + " " + z;
        Events events = serverEvents();

        scenario().arranging("a fire-control sensor, listening");
        warmupPlotChunks();
        String placed = arrange("stellurgytest place " + sensor + " stellurgy:fireControlSensor").raw();
        scenario().requireArranged("the sensor must place: " + placed, Reply.of(placed).bool("placed"));
        Reply before = Reply.of(read("stellurgytest sensor read " + sensor).raw()).requireOk("read the sensor");
        scenario().requireArranged("a fresh sensor must be listening, or switching it proves nothing: " + before,
                "PASSIVE".equals(before.text("mode")));

        int farZ = z + FAR_FROM_CONSOLE;
        arrange("stellurgytest place " + dim + " " + x + " " + Y + " " + farZ + " minecraft:stone");
        long farStand = clientEvents().mark();
        arrange("tp @a " + (x + 0.5) + " " + (Y + 1) + " " + (farZ + 0.5) + " 0 0");
        awaitClientPlacedNear(farStand, x + 0.5, farZ + 0.5, "the press must leave from where he now stands");
        double farSq = serverDistanceSqTo(x, Y, z);
        scenario().requireArranged("the far press must leave from beyond reach: squared distance " + farSq
                + " on the server, against " + VANILLA_CONTAINER_REACH_SQ, farSq > VANILLA_CONTAINER_REACH_SQ);

        scenario().asserting("a press from beyond reach is judged out of reach and leaves the mode alone");
        long farPress = events.mark();
        ForgedMachinePress.send(bot(), x, Y, z, SENSOR_TOGGLE_MODE);
        String farJudged = events.awaitRecordWithFields(farPress, "container_reach_judged",
                "the server never judged the far press's reach: it never reached the server", GUI_LINK_BUDGET_TICKS,
                "pos", Weapons.at(x, Y, z));
        assertEquals("the server judged a press from " + FAR_FROM_CONSOLE + " blocks away as within reach: "
                + farJudged, "false", Events.text(farJudged, "reachable"));
        Reply afterFar = Reply.of(read("stellurgytest sensor read " + sensor).raw()).requireOk("read the sensor");
        assertEquals("a press from beyond reach switched the sensor anyway: " + afterFar,
                "PASSIVE", afterFar.text("mode"));

        scenario().asserting("the same press from the player standing on the sensor switches it");
        long nearStand = clientEvents().mark();
        arrange("tp @a " + (x + 0.5) + " " + (Y + 1) + " " + (z + 0.5) + " 0 90");
        awaitClientPlacedNear(nearStand, x + 0.5, z + 0.5, "the press must leave from beside the sensor");
        double nearSq = serverDistanceSqTo(x, Y, z);
        scenario().requireArranged("the near press must leave from within reach: squared distance " + nearSq
                + " on the server, against " + VANILLA_CONTAINER_REACH_SQ, nearSq <= VANILLA_CONTAINER_REACH_SQ);
        long nearPress = events.mark();
        ForgedMachinePress.send(bot(), x, Y, z, SENSOR_TOGGLE_MODE);
        String nearJudged = events.awaitRecordWithFields(nearPress, "container_reach_judged",
                "the server never judged the near press's reach: it never reached the server", GUI_LINK_BUDGET_TICKS,
                "pos", Weapons.at(x, Y, z));
        assertEquals("the server refused a press from the player standing on the sensor: " + nearJudged,
                "true", Events.text(nearJudged, "reachable"));
        Reply afterNear = Reply.of(read("stellurgytest sensor read " + sensor).raw()).requireOk("read the sensor");
        assertEquals("a press from the player standing on the sensor did not switch it: " + afterNear,
                "ACTIVE", afterNear.text("mode"));
    }

    /**
     * The player's squared distance to the centre of the block at (x, y, z), from the position the
     * SERVER holds for him ({@code player position-of}) — the quantity a usability check compares, at
     * the side that compares it.
     */
    private double serverDistanceSqTo(int x, int y, int z) throws Exception {
        Reply at = Reply.of(read("stellurgytest player position-of " + PlayerState.botName(c -> read(c).raw())).raw())
                .requireOk("read the player's position on the server");
        double dx = at.number("playerPosX") - (x + 0.5D);
        double dy = at.number("playerPosY") - (y + 0.5D);
        double dz = at.number("playerPosZ") - (z + 0.5D);
        double sq = dx * dx + dy * dy + dz * dz;
        System.out.println("[reach] server position " + at + " -> squared distance " + sq + " to " + x + "," + y + "," + z);
        return sq;
    }

    @Test
    public void buildingScannerGuiOffStationDoesNotThrowOnClient() throws Exception {
        int dim = plot().dim;
        int x = plot().x(MACHINE_DX);
        int z = plot().z(MACHINE_DZ);

        scenario().arranging("place a biome scanner with an all-air column below it at " + x + "," + Y + "," + z);
        warmupPlotChunks();
        String place = arrange("stellurgytest place " + dim + " " + x + " " + Y + " " + z + " stellurgy:biomeScanner").raw();
        scenario().requireArranged("scanner must place: " + place, Reply.of(place).bool("placed"));
        arrange("fill " + x + " 1 " + z + " " + x + " " + (Y - 1) + " " + z + " minecraft:air");

        long standMark = clientEvents().mark();
        arrange("tp @a " + (x + 0.5) + " " + (Y + 2) + " " + (z + 0.5) + " 0 90");
        awaitClientPlacedNear(standMark, x + 0.5, z + 0.5,
                "the scanner and its cleared column reach the client before the move does");

        scenario().asserting("building the scanner's GUI off-station does not throw on the client");
        JsonObject res = bot().tileModulesThrows(x, Y, z);
        assertFalse("building the biome-scanner GUI off-station must not throw on the client"
                        + " (getModules must null-guard the absent space station): " + res,
                res.get("threw").getAsBoolean());
    }

    /**
     * From {@code InventoryBypassRedirectE2ETest}. Live end-to-end pin for the
     * {@code MixinEntityPlayer(MP)InventoryAccess} {@code @Redirect}.
     *
     * <p>The unit-level pin ({@code testUnit.RocketInventoryHelperRedirectTest}) covers the
     * boolean-logic surface of {@code RocketInventoryHelper.shouldAllowContainerInteract}, but it
     * cannot prove the mixin's {@code @Redirect} actually intercepts vanilla's
     * {@code Container.canInteractWith} call inside {@code EntityPlayerMP.onUpdate}. That needs a
     * live {@code EntityPlayer} with an open container GUI, ticked by the dedicated server's normal
     * loop.</p>
     *
     * <p>Two phases: bypass ON — teleport far past vanilla's 8-block reach, GUI must stay open;
     * bypass OFF — the GUI must close on the next tick. A vanilla chest is the container so the
     * redirect target is the exact vanilla signature the mixin pins.</p>
     * Pins INV-HLP-02 (a bypass player keeps a container open regardless of distance).
     */
    @Pins("INV-HLP-02")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "the bypass keeps it open",
            member = "RocketInventoryHelper#shouldAllowContainerInteract",
            at = "if (canPlayerBypassInvChecks(player)) {", replacedBy = "if (Boolean.FALSE) {",
            fails = "with inv-bypass active the server must not CLOSE the container", on = "2026-10-26")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "without it, the container decides",
            member = "RocketInventoryHelper#shouldAllowContainerInteract",
            at = "return container.canInteractWith(player);", replacedBy = "return true;",
            fails = "removing the bypass must let vanilla's reach check REFUSE the interaction", on = "2026-10-26")
    @Test
    public void mixinRedirectKeepsContainerOpenAcrossDistance() throws Exception {
        int dim = plot().dim;
        int x = plot().x(MACHINE_DX);
        int z = plot().z(MACHINE_DZ);

        scenario().arranging("place a vanilla chest and stand on it");
        warmupPlotChunks();
        arrange("stellurgytest player inv-bypass remove");
        String place = arrange("stellurgytest place " + dim + " " + x + " " + Y + " " + z + " minecraft:chest").raw();
        scenario().requireArranged("chest place must succeed: " + place,
                Reply.of(place).bool("placed"));
        long standMark = clientEvents().mark();
        arrange("tp @a " + (x + 0.5) + " " + (Y + 2) + " " + (z + 0.5) + " 0 90");
        awaitClientPlacedNear(standMark, x + 0.5, z + 0.5,
                "the container below is opened for a player standing at the chest, and the GUI it"
                        + " produces is rendered by the client that got there");

        // Opened SERVER-side (mirrors BlockChest.onBlockActivated -> player.displayGUIChest) rather
        // than by right-click: the right-click packet was dropped before the chunk/player settled
        // in the original class, a settle-timing race orthogonal to the mixin contract under test.
        // The S2C open-window packet makes the real client render GuiChest.
        Events events = serverEvents();
        long openMark = events.mark();
        long openOnClient = clientEvents().mark();
        String open = act("stellurgytest player open-chest " + dim + " " + x + " " + Y + " " + z).raw();
        scenario().requireArranged("server-side open-chest must succeed: " + open,
                Reply.of(open).ok());
        events.await(openMark, "container_opened", "the server must actually OPEN a container: with"
                + " none open there is nothing for vanilla's distance check to close and both legs"
                + " below would be measuring an empty screen", 100);
        String displayed = awaitClientRecords(openOnClient, "client_gui_opened",
                "gui", "GuiChest", 200);
        scenario().requireArranged("the real client must DISPLAY the chest GUI — this scenario is"
                + " about a screen surviving a distance, so a screen that never arrived is an"
                + " arrangement failure, not a verdict on the redirect. openResp=" + open
                + " screensDisplayed=" + displayed, Events.anyRecordHas(displayed, "gui", "GuiChest"));

        scenario().asserting("with the bypass on, the GUI survives a 200-block teleport");
        String addResp = arrange("stellurgytest player inv-bypass add").raw();
        scenario().requireArranged("inv-bypass add must report inBypass:true: " + addResp,
                Reply.of(addResp).bool("inBypass"));

        long farMark = events.markInstrumented();
        long farClientMark = clientEvents().mark();
        arrange("tp @a " + (x + 200) + " " + (Y + 1) + " " + (z + 200) + " 0 0");
        // The claim is that the GUI SURVIVES this teleport, so the teleport has to have reached the
        // client before its screen is read — forty ticks were a bet on that, and on a loaded box the
        // bet decides the verdict.
        awaitClientPlacedNear(farClientMark, x + 200, z + 200,
                "the 200-block teleport must have reached the client before its screen is read");

        JsonObject afterTpWithBypass = bot().reportState();
        // Diagnostic: re-check bypass status post-teleport so a failure can distinguish "bypass
        // dropped from the set" from "the mixin redirect didn't fire". The bypass map uses
        // WeakReferences.
        String statusAfterTp = read("stellurgytest player inv-bypass status").raw();
        // This half is an ABSENCE — "the server did not close it" — so the instrument has to prove
        // it was listening, or the silence says nothing. The redirect's observation point runs on
        // EVERY EntityPlayerMP.onUpdate tick whether or not its answer changed, so its presence in
        // `instruments` is what makes the missing `container_closed` a statement about the DECISION.
        // (The record itself is edge-only, by design: an answer that does not change says nothing,
        // so there is deliberately no record to count here — only the absence of a close.)
        String sinceFar = events.since(farMark);
        Events.assertInstrumentRan(sinceFar, "container_interact_events",
                "vanilla's reach check was consulted at all while the player stood 200 blocks away");
        assertEquals("with inv-bypass active the server must not CLOSE the container: a close here"
                        + " is the redirect having failed to answer true. events since the teleport: "
                        + sinceFar, 0,
                Events.countRecords(events.since(farMark, "container_closed"),
                        "type", "container_closed"));
        assertEquals("with inv-bypass active, the chest GUI must remain open across a 200-block "
                + "teleport (the mixin redirect should force canInteractWith -> true on every "
                + "EntityPlayerMP.onUpdate tick); reportState=" + afterTpWithBypass
                + " bypassStatus=" + statusAfterTp,
                GUI_CHEST, screenOf(afterTpWithBypass));

        scenario().asserting("with the bypass off, vanilla's distance check closes it");
        long closeMark = events.markInstrumented();
        long closeOnClient = clientEvents().mark();
        String removeResp = arrange("stellurgytest player inv-bypass remove").raw();
        scenario().requireArranged("inv-bypass remove must report inBypass:false: " + removeResp,
                (!Reply.of(removeResp).bool("inBypass")));

        // The close is a chain, and its ORDER is one server call stack: the redirect answers, and
        // vanilla's own `if` closes the screen on that answer. Asserting it as a chain is what
        // distinguishes "the redirect said no and the close followed" from "something else closed
        // the chest", which an empty screen cannot.
        events.assertChain(closeMark, "removing the bypass must let vanilla's reach check REFUSE the"
                        + " interaction, and that refusal must be what closes the container", 200,
                "container_interact_checked", "container_closed");
        String checks = events.since(closeMark, "container_interact_checked");
        assertTrue("the reach check must have come back FALSE — a close for any other reason pins"
                + " nothing about the redirect: " + checks,
                Events.anyRecordHas(checks, "allowed", "false"));
        // The wait IS the assertion now: it fails carrying every screen the client recorded, which
        // is what the `assertTrue` below it used to print after re-checking the wait's own exit
        // condition.
        awaitClientRecords(closeOnClient, "client_gui_opened", "gui", "none", 200);
        assertEquals("after removing inv-bypass, vanilla's distance check must close the chest "
                + "GUI; final screen=" + screenOf(bot().reportState()), "",
                screenOf(bot().reportState()));
    }
}
