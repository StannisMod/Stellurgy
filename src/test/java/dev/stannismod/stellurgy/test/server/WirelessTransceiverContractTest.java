package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * The wireless transceiver in a running server: its frozen save identifiers, how a linker puts
 * transceivers on networks, the role its mode gives it, and which endpoints a network moves data
 * between.
 *
 * <p>The acts are a player's where the mechanic is the act: a linker binding is two sneaking clicks
 * entered where a click packet is handled ({@code vulpes link}), and a mode, priority or on/off change
 * is the packet the transceiver's screen sends, delivered for the probe's headless player standing on
 * the site ({@code client machine}). Data reaches a source's buffer through the transceiver's own
 * {@code addData}, as a wired neighbour puts it ({@code pipe wireless-load}); a buffer is read off the
 * buffer itself ({@code pipe wireless-info}'s {@code data}). A transfer is waited for on the network's
 * own tick ({@code wireless_network_ticked}, a test mixin at {@code DataNetwork#tick}).</p>
 *
 * <p>What this does not see: the wired hop to a neighbouring data block, the screen itself (its
 * buttons are not clicked, their packets are sent), and a restart — that is
 * {@code WirelessTransceiverRestartTest}'s, on a boot of its own.</p>
 */
public class WirelessTransceiverContractTest extends AbstractSharedServerTest {

    // Each test method picks a unique BASE_X offset per the
    // AbstractSharedServerTest position-isolation contract. 50 blocks of
    // headroom per method covers up to 4 transceivers per scenario.

    /**
     * Frozen save identifiers. The block/ItemBlock registry name and the tile
     * entity id are written into every world that ever contained a transceiver
     * — the registry name into the {@code level.dat} FML snapshot, the tile id
     * into each saved chunk and into packed rockets/stations. Respelling either
     * one deletes those transceivers on load; it already happened once (the
     * 2026-05-31 "transciever" → "transceiver" typo fix, reverted afterwards).
     *
     * <p>This test fails if production breaks the contract that a world saved
     * by any shipped build still resolves its wireless transceivers: the block
     * and its ItemBlock stay registered under
     * {@code stellurgy:wirelesstransciever}, that name stays craftable,
     * the tile keeps writing the same NBT {@code id}, and the client-side
     * resources keyed off the registry name still exist.</p>
     */
    @Test
    public void frozenSaveIdentifiersMustNotBeRespelled() throws Exception {
        String reg = String.join("\n", client().read(
                "stellurgytest registry lookup stellurgy:wirelessTransciever"));
        assertTrue("registry lookup probe errored: " + reg, Reply.of(reg).ok());
        assertTrue("FROZEN block registry name stellurgy:wirelesstransciever is gone — "
                        + "every existing world loses its placed transceivers: " + reg,
                Reply.of(reg).bool("blockRegistered"));
        assertTrue("FROZEN ItemBlock registry name is gone — stored transceivers are deleted "
                        + "from inventories and chests: " + reg,
                Reply.of(reg).bool("itemRegistered"));
        assertTrue("transceiver is no longer craftable — the recipe result no longer resolves "
                        + "against the frozen registry name: " + reg,
                Reply.of(reg).bool("craftable"));

        int baseX = 3000;
        placeAt(baseX);
        String nbt = String.join("\n", client().read(
                "stellurgytest tile nbt-id " + DIM + " " + baseX + " " + Y + " " + Z));
        assertTrue("tile nbt-id probe errored: " + nbt, Reply.of(nbt).ok());
        assertTrue("FROZEN tile entity id changed — tiles in existing chunks and inside packed "
                        + "rockets/stations load as null, losing network id, mode and priority: " + nbt,
                "minecraft:stellurgytransciever".equals(Reply.of(nbt).text("id")));

        // The client resolves blockstate and models from the registry name
        // (lowercased). A server tier cannot render, but it can prove the files
        // a client will ask for exist and carry no stale reference.
        assertNotNull("blockstate JSON missing for the frozen registry name — the block would "
                        + "render as the missing model",
                getClass().getResource("/assets/stellurgy/blockstates/wirelesstransciever.json"));
        assertNotNull("block model JSON missing for the frozen registry name",
                getClass().getResource("/assets/stellurgy/models/block/wirelesstransciever.json"));
        assertNotNull("item model JSON missing for the frozen registry name",
                getClass().getResource("/assets/stellurgy/models/item/wirelesstransciever.json"));
    }

    // --- linking, roles and transfer on a scenario's own site ---------------------------------

    /** A transceiver's position on this scenario's site, by its index in the site's two-by-two grid. */
    private static int[] slot(FixtureSite site, int index) {
        return new int[]{site.x + 1 + 2 * (index % 2), site.y + 1, site.z + 1 + 2 * (index / 2)};
    }

    private static String at(FixtureSite site, int[] pos) {
        return site.dim + " " + pos[0] + " " + pos[1] + " " + pos[2];
    }

    /**
     * Stands {@code count} transceivers on a cleared site, two blocks apart so none has another at its
     * back face (the wired hop ignores a transceiver there, but a scenario should not lean on that).
     */
    private int[][] standTransceivers(FixtureSite site, int count) throws Exception {
        int[][] placed = new int[count][];
        for (int i = 0; i < count; i++) {
            placed[i] = slot(site, i);
            arrange("stellurgytest place " + at(site, placed[i]) + " stellurgy:wirelesstransciever").requireOk();
            requireArranged("a transceiver must stand at " + at(site, placed[i]) + ": " + infoAt(site, placed[i]),
                    infoAt(site, placed[i]).ok());
        }
        return placed;
    }

    private Reply infoAt(FixtureSite site, int[] pos) throws Exception {
        return read("stellurgytest pipe wireless-info " + at(site, pos));
    }

    private Reply roleAt(FixtureSite site, int[] pos) throws Exception {
        return read("stellurgytest pipe wireless-role-on-network " + at(site, pos));
    }

    /** A player binds {@code first} to {@code second} with a linker: two sneaking clicks, in that order. */
    private Reply link(FixtureSite site, int[] first, int[] second) throws Exception {
        Reply linked = act("stellurgytest vulpes link " + at(site, first) + " "
                + second[0] + " " + second[1] + " " + second[2]);
        requireArranged("the linker must take the first click as its start and be spent by the second: " + linked,
                linked.bool("boundAfterFirst") && !linked.bool("boundAfterSecond"));
        return linked;
    }

    /**
     * The player whose screen packets reach the transceivers — the probe's headless player, stood in the
     * middle of the site so every transceiver is within the reach a machine packet is judged by.
     */
    private void standTheOperator(FixtureSite site) throws Exception {
        act("stellurgytest player ensure-fake " + site.dim + " " + (site.x + 2.5) + " " + (site.y + 1) + " "
                + (site.z + 2.5)).requireOk();
    }

    /** The transceiver's screen packet ids ({@code TileWirelessTransceiver}: PACKET_MODE, _ENABLED, _PRIORITY). */
    private static final int PACKET_MODE = 0;
    private static final int PACKET_ENABLED = 1;
    private static final int PACKET_PRIORITY = 2;

    /** The operator presses a toggle on the transceiver's screen: the packet its button sends. */
    private void press(FixtureSite site, int[] pos, int packetId, boolean state) throws Exception {
        act("stellurgytest client machine " + at(site, pos) + " " + packetId + " bool:" + state).requireOk();
    }

    /** The operator types a priority into the transceiver's screen. */
    private void setPriority(FixtureSite site, int[] pos, int priority) throws Exception {
        act("stellurgytest client machine " + at(site, pos) + " " + PACKET_PRIORITY + " int:" + priority).requireOk();
        requireArranged("the transceiver must take priority " + priority + ": " + infoAt(site, pos),
                infoAt(site, pos).integer("priority") == priority);
    }

    /** Switches a transceiver on or off from its screen, and checks it took. */
    private void setEnabled(FixtureSite site, int[] pos, boolean enabled) throws Exception {
        press(site, pos, PACKET_ENABLED, enabled);
        requireArranged("the transceiver must be " + (enabled ? "on" : "off") + ": " + infoAt(site, pos),
                infoAt(site, pos).bool("enabled") == enabled);
    }

    /** The data kind every transfer scenario moves: one a transceiver's buffer holds. */
    private static final String DATA = "DISTANCE";

    /** Data put in a transceiver's buffer the way a wired neighbour puts it; checks all of it went in. */
    private void load(FixtureSite site, int[] pos, int amount) throws Exception {
        Reply loaded = arrange("stellurgytest pipe wireless-load " + at(site, pos) + " " + DATA + " " + amount);
        requireArranged("the transceiver must take all " + amount + " " + DATA + ": " + loaded,
                loaded.integer("added") == amount);
    }

    private int held(FixtureSite site, int[] pos) throws Exception {
        return Reply.of("the buffer of " + at(site, pos), infoAt(site, pos).object("data")).integer(DATA);
    }

    /** Events read with the server's clock, the clock the wireless scheduler counts. */
    private Events events() {
        return new Events(c -> read(c).raw(), ticks -> GameTicks.advance(client(), GameTicks.server(), ticks),
                evictionReports());
    }

    /** One read step of {@link Events}' waits, in ticks. */
    private static final int READ_STEP_TICKS = 5;

    /**
     * The longest the scheduler leaves a two-sided network between two of its ticks: the COLD interval
     * of {@code HandlerDataNetwork} (100 ticks), plus two read steps for the wait to notice the record.
     * A deadline for a link, never a verdict.
     */
    private static final int NETWORK_TICK_BUDGET = 100 + 2 * READ_STEP_TICKS;

    /**
     * Waits for a tick of network {@code id} at or after {@code mark}, whatever that tick moved, and
     * answers its record. The mark is taken after the act that gives the network its source, so the
     * tick read is one the network decided with every endpoint in place; it may not be the first such
     * tick (one can fall between the act and the mark), and the scenarios' verdicts hold at every one.
     */
    private String networkTickAfter(Events events, long mark, int id) throws Exception {
        return events.awaitRecordWithFields(mark, "wireless_network_ticked",
                "network " + id + " must tick once it has a source and a sink", NETWORK_TICK_BUDGET,
                "network", String.valueOf(id));
    }

    /**
     * A freshly linked pair shares one network and both join it.
     *
     * <p>Contract: fails if {@code TileWirelessTransceiver#onLinkComplete} stops deciding that two
     * unlinked transceivers bound by a linker get ONE new id between them, and that both register on
     * the network of that id. The binding is a player's: two sneaking clicks with a linker.</p>
     */
    @Pins("INV-WDT-02")
    @RedWitness(verdict = "a freshly linked pair must share one network id",
            member = "TileWirelessTransceiver#onLinkComplete",
            at = "int newId = manager.getNewNetworkID(); setWirelessNetworkId(newId);",
            replacedBy = "int newId = manager.getNewNetworkID(); setWirelessNetworkId(manager.getNewNetworkID());",
            fails = "a freshly linked pair must share one network id", on = "2026-10-26")
    @RedWitness(verdict = "both transceivers of a freshly linked pair must be registered on its network",
            member = "TileWirelessTransceiver#onLinkComplete", at = "other.joinNetwork();", replacedBy = "",
            fails = "both transceivers of a freshly linked pair must be registered on its network", on = "2026-10-26")
    @Test
    public void aFreshlyLinkedPairSharesOneNetworkAndBothJoinIt() throws Exception {
        FixtureSite site = clearedSite(0, 1, "the transceivers");
        int[][] t = standTransceivers(site, 2);
        requireArranged("both transceivers must start unlinked",
                infoAt(site, t[0]).integer("networkID") == -1 && infoAt(site, t[1]).integer("networkID") == -1);

        link(site, t[0], t[1]);

        int first = infoAt(site, t[0]).integer("networkID");
        int second = infoAt(site, t[1]).integer("networkID");
        assertTrue("a freshly linked pair must share one network id, and not the unlinked -1 — first " + first
                        + ", second " + second,
                first == second && first != -1);
        Reply firstRole = roleAt(site, t[0]);
        Reply secondRole = roleAt(site, t[1]);
        assertTrue("both transceivers of a freshly linked pair must be registered on its network — first "
                        + firstRole + ", second " + secondRole,
                registeredOn(firstRole, first) && registeredOn(secondRole, first));
    }

    /** Whether a role reply puts its transceiver on network {@code id}, in either role. */
    private static boolean registeredOn(Reply role, int id) {
        return role.integer("networkID") == id && role.bool("networkExists")
                && (role.bool("isSource") || role.bool("isSink"));
    }

    /**
     * Linking two transceivers of two different networks puts them on one.
     *
     * <p>Contract: fails if {@code TileWirelessTransceiver#onLinkComplete} stops deciding that a linker
     * binding two transceivers that are BOTH already on networks, different ones, leaves them sharing
     * one id. Each network is made by a player's linking of a fresh pair first.</p>
     */
    @Pins("INV-WDT-03")
    @RedWitness(member = "TileWirelessTransceiver#onLinkComplete", at = "else if (networkID != other.networkID)",
            replacedBy = "else if (Boolean.FALSE)",
            fails = "linking transceivers of two networks must leave them on one", on = "2026-10-26")
    @Test
    public void linkingTransceiversOfTwoNetworksLeavesThemOnOne() throws Exception {
        FixtureSite site = clearedSite(0, 1, "the transceivers");
        int[][] t = standTransceivers(site, 4);
        link(site, t[0], t[1]);
        link(site, t[2], t[3]);
        int firstNetwork = infoAt(site, t[0]).integer("networkID");
        int secondNetwork = infoAt(site, t[2]).integer("networkID");
        requireArranged("the two pairs must stand on two different networks — " + firstNetwork + " and "
                + secondNetwork, firstNetwork != -1 && secondNetwork != -1 && firstNetwork != secondNetwork);

        link(site, t[0], t[2]);

        int a = infoAt(site, t[0]).integer("networkID");
        int c = infoAt(site, t[2]).integer("networkID");
        assertTrue("linking transceivers of two networks must leave them on one — " + a + " and " + c,
                a == c && a != -1);
    }

    /**
     * A transceiver's mode decides its role on its network, and flipping the mode swaps the role.
     *
     * <p>Contract: fails if {@code TileWirelessTransceiver#joinNetwork} stops deciding that an inject
     * transceiver is a sink and only a sink, an extract one a source and only a source — clearing the
     * role it held before. The flip is the operator's press of the mode toggle on the screen.</p>
     */
    @Pins("INV-WDT-04")
    @RedWitness(verdict = "an inject transceiver must be a sink and nothing else",
            member = "TileWirelessTransceiver#joinNetwork", at = "if (extractMode)", replacedBy = "if (Boolean.TRUE)",
            fails = "an inject transceiver must be a sink and nothing else", on = "2026-10-26")
    @RedWitness(verdict = "flipped to extract, the transceiver must be a source and no longer a sink",
            member = "TileWirelessTransceiver#joinNetwork", at = "network.removeFromAll(this);", replacedBy = "",
            fails = "flipped to extract, the transceiver must be a source and no longer a sink", on = "2026-10-26")
    @RedWitness(verdict = "flipped back to inject, the transceiver must be a sink and no longer a source",
            member = "TileWirelessTransceiver#joinNetwork", at = "network.removeFromAll(this);",
            replacedBy = "if (extractMode) network.removeFromAll(this);",
            fails = "flipped back to inject, the transceiver must be a sink and no longer a source", on = "2026-10-26")
    @Test
    public void aTransceiversModeDecidesItsRoleAndAFlipSwapsIt() throws Exception {
        FixtureSite site = clearedSite(0, 1, "the transceivers");
        int[][] t = standTransceivers(site, 2);
        link(site, t[0], t[1]);
        standTheOperator(site);
        requireArranged("a fresh transceiver must be in inject mode: " + infoAt(site, t[0]),
                "inject".equals(infoAt(site, t[0]).text("mode")));

        Reply injecting = roleAt(site, t[0]);
        assertTrue("an inject transceiver must be a sink and nothing else: " + injecting,
                injecting.bool("isSink") && !injecting.bool("isSource"));

        press(site, t[0], PACKET_MODE, true);
        requireArranged("the mode toggle must have switched the transceiver to extract: " + infoAt(site, t[0]),
                "extract".equals(infoAt(site, t[0]).text("mode")));

        Reply extracting = roleAt(site, t[0]);
        assertTrue("flipped to extract, the transceiver must be a source and no longer a sink: " + extracting,
                extracting.bool("isSource") && !extracting.bool("isSink"));

        press(site, t[0], PACKET_MODE, false);
        requireArranged("the mode toggle must have switched the transceiver back to inject: " + infoAt(site, t[0]),
                "inject".equals(infoAt(site, t[0]).text("mode")));

        Reply injectingAgain = roleAt(site, t[0]);
        assertTrue("flipped back to inject, the transceiver must be a sink and no longer a source: "
                        + injectingAgain,
                injectingAgain.bool("isSink") && !injectingAgain.bool("isSource"));
    }

    /**
     * Stands a source and two sinks of priority 1 and 0 on one network, everything switched on, the
     * source still in inject mode (so nothing moves yet) and holding {@code loaded} of {@link #DATA}.
     * Answers {source, high sink, low sink}.
     */
    private int[][] oneSourceTwoBands(FixtureSite site, int loaded) throws Exception {
        int[][] t = standTransceivers(site, 3);
        link(site, t[0], t[1]);
        link(site, t[2], t[1]);
        standTheOperator(site);
        for (int[] each : t) {
            setEnabled(site, each, true);
        }
        setPriority(site, t[1], 1);
        setPriority(site, t[2], 0);
        load(site, t[0], loaded);
        return t;
    }

    /** What the source is loaded with in the transfer scenarios: less than one sink's room (100). */
    private static final int LOADED = 30;

    /** What the high source is loaded with when it must outlast the read: its buffer's whole room. */
    private static final int HIGH_SOURCE_LOAD = 100;

    /**
     * Only the highest sink band with room receives, and what it receives the source gives up.
     *
     * <p>Contract: fails if {@code DataNetwork#tick} stops deciding that the transfer goes to the single
     * highest-priority band with room and to no lower band, or stops debiting the source by exactly what
     * the sinks were credited. Read after a tick of the network with the source in place. The high
     * sink's room (its buffer's 100) is more than the source holds, so the low band has no claim at any
     * tick, and the sum is the same after one tick as after several.</p>
     *
     * <p>Not seen here: INV-WDT-07's re-trim. It acts only when an endpoint commits less than its dry
     * run offered, which a transceiver never does, so in a world of transceivers the conservation it
     * protects holds without it. The verdict pins conservation in the region a world can stage.</p>
     */
    @Pins({"INV-WDT-09", "INV-WDT-07"})
    @RedWitness(verdict = "only the high sink band may receive",
            member = "DataNetwork#getHighestPriorityBandWithCapacity",
            at = "new TreeMap<>(Collections.reverseOrder())", replacedBy = "new TreeMap<>()",
            fails = "only the high sink band may receive", on = "2026-10-26")
    @RedWitness(verdict = "what the sinks received the source must have given up",
            member = "DataNetwork#tick", at = "int actuallyExtracted = commitSourceAllocs(sourceOffers, plannedSourceAllocs, type);",
            replacedBy = "int actuallyExtracted = actuallyInserted;",
            fails = "what the sinks received the source must have given up", on = "2026-10-26")
    @Test
    public void onlyTheHighestSinkBandWithRoomReceives() throws Exception {
        FixtureSite site = clearedSite(0, 1, "the transceivers");
        int[][] t = oneSourceTwoBands(site, LOADED);
        int network = infoAt(site, t[0]).integer("networkID");
        Events events = events();
        press(site, t[0], PACKET_MODE, true);
        long mark = events.markInstrumented();
        networkTickAfter(events, mark, network);

        int source = held(site, t[0]);
        int high = held(site, t[1]);
        int low = held(site, t[2]);
        assertTrue("only the high sink band may receive while it has room — high " + high + ", low " + low,
                high > 0 && low == 0);
        assertEquals("what the sinks received the source must have given up — source " + source + ", high "
                        + high + ", low " + low + ", loaded " + LOADED,
                LOADED, source + high + low);
    }

    /**
     * Only the highest source band with data gives.
     *
     * <p>Contract: fails if {@code DataNetwork#tick} stops deciding that the transfer is taken from the
     * single highest-priority band of sources that has data, and from no lower band. Two loaded sources
     * of priority 1 and 0 feed one sink. The high source is loaded to its buffer's room (100), and a
     * pass moves at most its interval's budget (10 on an active network, {@code HandlerDataNetwork}),
     * so it still has data for ten passes — a hundred ticks — after it turns source; the low source turns
     * source after it, and the network is read on its next pass. A low source giving then is the wrong
     * band, not a high band that ran dry.</p>
     */
    @Pins("INV-WDT-09")
    @RedWitness(member = "DataNetwork#getHighestPriorityBandWithCapacity",
            at = "new TreeMap<>(Collections.reverseOrder())", replacedBy = "new TreeMap<>()",
            fails = "only the high source band may give", on = "2026-10-26")
    @Test
    public void onlyTheHighestSourceBandWithDataGives() throws Exception {
        FixtureSite site = clearedSite(0, 1, "the transceivers");
        int[][] t = standTransceivers(site, 3);
        int[] high = t[0];
        int[] low = t[1];
        int[] sink = t[2];
        link(site, high, sink);
        link(site, low, sink);
        standTheOperator(site);
        for (int[] each : t) {
            setEnabled(site, each, true);
        }
        setPriority(site, high, 1);
        setPriority(site, low, 0);
        load(site, high, HIGH_SOURCE_LOAD);
        load(site, low, LOADED);
        int network = infoAt(site, sink).integer("networkID");
        Events events = events();

        press(site, high, PACKET_MODE, true);
        press(site, low, PACKET_MODE, true);
        long mark = events.markInstrumented();
        networkTickAfter(events, mark, network);

        int highGave = HIGH_SOURCE_LOAD - held(site, high);
        int lowGave = LOADED - held(site, low);
        assertTrue("only the high source band may give while it has data — high gave " + highGave + ", low gave "
                        + lowGave + ", the sink holds " + held(site, sink),
                highGave > 0 && lowGave == 0);
    }

    /**
     * When the high sink band has no room, the transfer goes to the next band.
     *
     * <p>Contract: fails if {@code DataNetwork#tick} stops passing over a band whose sinks have no room
     * — a full sink claiming a share it cannot take leaves the data where it is. The high sink is filled
     * to its buffer's room first.</p>
     */
    @Pins("INV-WDT-09")
    @RedWitness(member = "DataNetwork#collectSinkOffers",
            at = "int amount = handler.addData(transferBudget, type, entry.side, false);",
            replacedBy = "int amount = Math.max(1, handler.addData(transferBudget, type, entry.side, false));",
            fails = "a full high band must leave the transfer to the low band", on = "2026-10-26")
    @Test
    public void aFullHighBandLeavesTheTransferToTheNextBand() throws Exception {
        FixtureSite site = clearedSite(0, 1, "the transceivers");
        int[][] t = oneSourceTwoBands(site, LOADED);
        Reply room = arrange("stellurgytest pipe wireless-load " + at(site, t[1]) + " " + DATA + " 1000");
        requireArranged("the high sink must be filled to its room: " + room, room.integer("added") > 0
                && arrange("stellurgytest pipe wireless-load " + at(site, t[1]) + " " + DATA + " 1").integer("added") == 0);
        int highFull = held(site, t[1]);
        int network = infoAt(site, t[0]).integer("networkID");
        Events events = events();
        press(site, t[0], PACKET_MODE, true);
        long mark = events.markInstrumented();
        networkTickAfter(events, mark, network);

        int high = held(site, t[1]);
        int low = held(site, t[2]);
        assertTrue("a full high band must leave the transfer to the low band — high " + high + " (full at "
                        + highFull + "), low " + low,
                low > 0 && high == highFull);
    }

    /**
     * A switched-off transceiver stays on its network and moves nothing, in either role.
     *
     * <p>Contract: fails if {@code TileWirelessTransceiver#addData} or {@code #extractData} stop answering
     * nothing for a switched-off transceiver, or if switching one off takes it off its network. The
     * switched-off sink and source are given the HIGHER priority, so a switched-off one that still
     * offered would be the one the network chose. The switching is the operator's press on the screen.</p>
     */
    @Pins("INV-WDT-10")
    @RedWitness(verdict = "the switched-off transceivers must stay registered on the network",
            member = "TileWirelessTransceiver#useNetworkData", at = "enabled = state;",
            replacedBy = "enabled = state; if (!state) leaveNetwork();",
            fails = "the switched-off transceivers must stay registered on the network", on = "2026-10-26")
    @RedWitness(verdict = "a switched-off sink must receive nothing",
            member = "TileWirelessTransceiver#addData", at = "if (!enabled) return 0;", replacedBy = "",
            fails = "a switched-off sink must receive nothing", on = "2026-10-26")
    @RedWitness(verdict = "a switched-off source must give nothing",
            member = "TileWirelessTransceiver#extractData", at = "if (!enabled) return 0;", replacedBy = "",
            fails = "a switched-off source must give nothing", on = "2026-10-26")
    @Test
    public void aSwitchedOffTransceiverStaysOnItsNetworkAndMovesNothing() throws Exception {
        FixtureSite site = clearedSite(0, 1, "the transceivers");
        int[][] t = standTransceivers(site, 4);
        int[] source = t[0];
        int[] offSource = t[1];
        int[] sink = t[2];
        int[] offSink = t[3];
        link(site, source, sink);
        link(site, offSource, sink);
        link(site, offSink, sink);
        standTheOperator(site);
        for (int[] each : t) {
            setEnabled(site, each, true);
        }
        setPriority(site, offSource, 1);
        setPriority(site, offSink, 1);
        load(site, source, LOADED);
        load(site, offSource, LOADED);
        setEnabled(site, offSource, false);
        setEnabled(site, offSink, false);
        press(site, offSource, PACKET_MODE, true);
        int network = infoAt(site, sink).integer("networkID");
        Events events = events();

        press(site, source, PACKET_MODE, true);
        long mark = events.markInstrumented();
        networkTickAfter(events, mark, network);

        Reply offSinkRole = roleAt(site, offSink);
        Reply offSourceRole = roleAt(site, offSource);
        assertTrue("the switched-off transceivers must stay registered on the network — sink " + offSinkRole
                        + ", source " + offSourceRole,
                offSinkRole.bool("isSink") && offSourceRole.bool("isSource")
                        && offSinkRole.integer("networkID") == network && offSourceRole.integer("networkID") == network);
        int received = held(site, sink);
        int receivedOff = held(site, offSink);
        assertTrue("a switched-off sink must receive nothing, while the switched-on one does — on " + received
                        + ", off " + receivedOff,
                received > 0 && receivedOff == 0);
        int gave = LOADED - held(site, source);
        int gaveOff = LOADED - held(site, offSource);
        assertTrue("a switched-off source must give nothing, while the switched-on one does — on gave " + gave
                        + ", off gave " + gaveOff,
                gave > 0 && gaveOff == 0);
    }

    // --- helpers -----------------------------------------------------------

    private static final int Y = FixtureSite.OPEN_AIR_Y;
    private static final int Z = 2000;
    private static final int DIM = 0;

    private void placeAt(int... xs) throws Exception {
        for (int x : xs) {
            String r = String.join("\n", client().arrange(
                    "stellurgytest place " + DIM + " " + x + " " + Y + " " + Z
                            + " stellurgy:wirelessTransciever"));
            assertTrue("place failed at x=" + x + ": " + r,
                    Reply.of(r).bool("placed"));
            // ONE read, not a poll: the tile is there before `place` answers. 1.12.2's
            // Chunk.setBlockState creates the tile entity and hands it to World.setTileEntity
            // before it returns, and World.getTileEntity consults the pending list when the world
            // is mid-tick — so the place probe, which force-loads the chunk and then calls
            // setBlockState, has already established what this read asks about. wireless-info's
            // `"ok":true` IS `getTileEntity(pos) instanceof TileWirelessTransceiver`, so a loop
            // here has nothing left to wait for; on a real failure its timeout reported ten
            // seconds of silence where this read names the tile that is actually at the position.
            String info = info(x);
            assertTrue("no transceiver tile at x=" + x + " right after place: " + info,
                    Reply.of(info).ok());
        }
    }

    private String info(int x) throws Exception {
        return String.join("\n", client().read(
                "stellurgytest pipe wireless-info " + DIM + " " + x + " " + Y + " " + Z));
    }

    // ── CMP-24: the measurement record side-channel over live networks ──────────

    /** A constant: the data stick carrier registry id (lowercased by ResourceLocation). */
    private static final String STICK_ID = "stellurgy:dataunit";
    /** A constant: the window-decided record type the comparator's own test mixin publishes. */
    private static final String TYPE_WINDOW = "comparator_window_decided";
    /** A constant: the record-copy exchange record type the wireless test mixin publishes. */
    private static final String TYPE_COPY = "wireless_record_copied";
    /** A constant: metres per chart block in the environment frame mapping (the comparator's own). */
    private static final double METRES_PER_BLOCK = 250d;
    /**
     * The longest the scheduler leaves a record copy between two of its passes: the record cadence
     * (20 scheduler ticks) inside the idle interval (20), with the cold interval (100) as the
     * ceiling an aged network never reaches in one scenario, plus two read steps for the wait to
     * notice the record. A deadline for a link, never a verdict.
     */
    private static final int RECORD_COPY_BUDGET = 100 + 20 + 2 * READ_STEP_TICKS;

    /** One scenario's own cell slot world, its chunk tickets and the store folder it must drop. */
    private static final class CellSlot {
        final int dim;
        final String cellKey;
        final String storeName;
        final List<String> chunks = new ArrayList<>();

        CellSlot(int dim, String cellKey, String storeName) {
            this.dim = dim;
            this.cellKey = cellKey;
            this.storeName = storeName;
        }
    }

    /** A freshly minted slot world bound to dimension 0's own planet cell in the galactic lattice. */
    private CellSlot openCellSlot() throws Exception {
        Reply ci = read("stellurgytest space cell-info 0 0 0 0").requireOk();
        String key = ci.textOr("dimCell", null);
        requireArranged("dimension 0's planet cell must be in the galactic lattice",
                key != null && !key.contains("."));
        String[] parts = key.split("_");
        long sx = Long.parseLong(parts[0]);
        long sy = Long.parseLong(parts[1]);
        long sz = Long.parseLong(parts[2]);
        int dim = arrange("stellurgytest space pool-register 1").requireOk().intArray("dims")[0];
        CellSlot slot = new CellSlot(dim, key, key);
        Reply load = arrange("stellurgytest space load " + dim + " " + sx + " " + sy + " " + sz).requireOk();
        requireArranged("the cell slot world must load", load.bool("present"));
        requireArranged("the cell slot must bind to the requested cell",
                key.equals(load.textOr("cellKey", null)));
        return slot;
    }

    private void forceload(CellSlot slot, int xMin, int zMin, int xMax, int zMax) throws Exception {
        for (int cx = xMin >> 4; cx <= (xMax >> 4); cx++) {
            for (int cz = zMin >> 4; cz <= (zMax >> 4); cz++) {
                String key = cx + " " + cz;
                if (!slot.chunks.contains(key)) {
                    arrange("stellurgytest chunk forceload " + slot.dim + " " + cx + " " + cz).requireOk();
                    slot.chunks.add(key);
                }
            }
        }
    }

    private void releaseTickets(CellSlot slot) throws Exception {
        for (String key : new ArrayList<>(slot.chunks)) {
            String[] parts = key.split(" ");
            arrange("stellurgytest chunk release " + slot.dim + " " + parts[0] + " " + parts[1]).requireOk();
        }
        slot.chunks.clear();
    }

    private void closeCellSlot(CellSlot slot) throws Exception {
        releaseTickets(slot);
        arrange("stellurgytest space unload " + slot.dim).requireOk();
        // The unload saves the world into the store folder named by the binding; drop it so the
        // next scenario bound to the same cell inherits neither blocks nor tile NBT.
        arrange("stellurgytest space delete-store " + slot.storeName).requireOk();
    }

    private void setBlock(CellSlot slot, int x, int y, int z, String id, int meta) throws Exception {
        Reply r = arrange("stellurgytest block setmeta " + slot.dim + " " + x + " " + y + " " + z
                + " " + id + " " + meta).requireOk();
        requireArranged("staged block " + id + " at " + x + "," + y + "," + z, id.equals(r.text("block")));
    }

    /**
     * The same primary body choice the controller makes from the probe's bodies: the heaviest
     * frame-defining body, else the heaviest non-star.
     */
    private Reply primaryBodyOf(Reply bodies) {
        Reply bestFraming = null;
        Reply bestMassive = null;
        for (Reply b : bodies.elements("bodies")) {
            double mass = b.number("massEarths");
            if (mass > 0d) {
                if (b.bool("definesFrame") && (bestFraming == null
                        || mass > bestFraming.number("massEarths"))) {
                    bestFraming = b;
                }
                if (!"STAR".equals(b.text("kind")) && (bestMassive == null
                        || mass > bestMassive.number("massEarths"))) {
                    bestMassive = b;
                }
            }
        }
        Reply chosen = bestFraming != null ? bestFraming : bestMassive;
        requireArranged("the cell must name a primary body with mass", chosen != null);
        return chosen;
    }

    /**
     * Stands the comparator that mints this scenario's recorded stick — controller, two arms and
     * the beam between them on a SOUTH front, at the primary body's chart position offset 1e8 env
     * metres along env X — and forms it once. This is arrangement, not a subject: the subject is
     * what the wireless network does with the stick the machine records. Answers {cx, cy, cz}.
     */
    private int[] buildComparator(CellSlot slot) throws Exception {
        Reply bodies = read("stellurgytest machine comparator-bodies " + slot.cellKey).requireOk();
        Reply primary = primaryBodyOf(bodies);
        int cx = (int) (primary.longInteger("lx") + Math.round(1.0e8d / METRES_PER_BLOCK)) - 1;
        int cy = (int) Math.max(20L, Math.min(230L, primary.longInteger("ly") - 1L));
        int cz = (int) primary.longInteger("lz");
        forceload(slot, cx - 2, cz - 4, cx + 2, cz + 3);
        setBlock(slot, cx, cy, cz, "stellurgy:comparatorcontroller", 0);
        setBlock(slot, cx, cy, cz + 1, "stellurgy:comparatorarm", 0);
        setBlock(slot, cx, cy, cz - 1, "libvulpes:structuremachine", 0);
        setBlock(slot, cx, cy, cz - 2, "stellurgy:comparatorarm", 0);
        Reply checked = act("stellurgytest machine try-complete " + slot.dim + " " + cx + " " + cy
                + " " + cz).requireOk();
        requireArranged("the minting machine must form", checked.bool("isComplete"));
        return new int[]{cx, cy, cz};
    }

    private Reply machineInfo(CellSlot slot, int[] c) throws Exception {
        return read("stellurgytest machine comparator-info " + slot.dim + " " + c[0] + " " + c[1]
                + " " + c[2]).requireOk();
    }

    /**
     * Mints one recorded stick on the freshly built comparator at {@code c}: docks an empty stick,
     * fills the battery, runs one manual window of {@code dwellTicks} and returns the docked stick
     * to the clicking player's inventory, where {@code wireless-move-held-carrier} finds it.
     * Answers the number of gravity-gradient records the stick now holds.
     */
    private int mintRecordedStick(CellSlot slot, Events ev, int[] c, int dwellTicks) throws Exception {
        arrange("stellurgytest hatch fill " + slot.dim + " " + c[0] + " " + c[1] + " " + c[2]
                + " 0 " + STICK_ID + " 1 0").requireOk();
        long maxFe = machineInfo(slot, c).longInteger("maxFe");
        requireArranged("the minting machine's battery capacity must be positive", maxFe > 0L);
        arrange("stellurgytest machine stored-energy " + slot.dim + " " + c[0] + " " + c[1] + " "
                + c[2] + " " + maxFe).requireOk();
        arrange("stellurgytest machine comparator-config " + slot.dim + " " + c[0] + " " + c[1] + " "
                + c[2] + " dwellticks " + dwellTicks).requireOk();
        arrange("stellurgytest machine comparator-config " + slot.dim + " " + c[0] + " " + c[1] + " "
                + c[2] + " targetuncertaintys2 0").requireOk();
        long mark = ev.markInstrumented();
        arrange("stellurgytest machine set-enabled " + slot.dim + " " + c[0] + " " + c[1] + " "
                + c[2] + " true").requireOk();
        ev.awaitRecordWithFields(mark, TYPE_WINDOW, "one manual window on the minting machine",
                3000, "dim", String.valueOf(slot.dim), "x", String.valueOf(c[0]),
                "y", String.valueOf(c[1]), "z", String.valueOf(c[2]), "status", "RECORDED");
        arrange("stellurgytest machine set-enabled " + slot.dim + " " + c[0] + " " + c[1] + " "
                + c[2] + " false").requireOk();
        int records = machineInfo(slot, c).integer("heldRawCount");
        requireArranged("the minted stick must hold at least one record", records >= 1);
        Reply taken = act("stellurgytest block activate " + slot.dim + " " + c[0] + " " + c[1] + " "
                + c[2] + " true empty").requireOk();
        requireArranged("the click must return the recorded stick to the player's inventory: " + taken,
                taken.bool("handled") && STICK_ID.equals(taken.text("carriedItemAfter")));
        return records;
    }

    /** Places one transceiver in the cell slot world and checks its tile answers wireless-info. */
    private int[] placeTransceiver(CellSlot slot, int x, int y, int z) throws Exception {
        Reply placed = arrange("stellurgytest place " + slot.dim + " " + x + " " + y + " " + z
                + " stellurgy:wirelessTransciever");
        requireArranged("a transceiver must stand at " + x + "," + y + "," + z + ": " + placed,
                placed.boolOr("placed", false));
        requireArranged("the transceiver's tile must answer at " + x + "," + y + "," + z,
                pipeInfo(slot, x, y, z).ok());
        return new int[]{x, y, z};
    }

    private Reply pipeInfo(CellSlot slot, int x, int y, int z) throws Exception {
        return read("stellurgytest pipe wireless-info " + slot.dim + " " + x + " " + y + " " + z);
    }

    /** Stands the probe's headless player at the square this test's machine packets are judged
     * from — within container reach of every transceiver the test presses. */
    private void standTheOperator(CellSlot slot, int x, int y, int z) throws Exception {
        act("stellurgytest player ensure-fake " + slot.dim + " " + (x + 0.5d) + " " + y + " "
                + (z + 0.5d)).requireOk();
    }

    /** The operator presses a toggle on a transceiver's screen: the packet its button sends. */
    private void pressTransceiver(CellSlot slot, int[] pos, int packetId, boolean state)
            throws Exception {
        act("stellurgytest client machine " + slot.dim + " " + pos[0] + " " + pos[1] + " " + pos[2]
                + " " + packetId + " bool:" + state).requireOk();
    }

    /** A player binds {@code first} to {@code second} with a linker: two sneaking clicks, in order. */
    private void linkPair(CellSlot slot, int[] first, int[] second) throws Exception {
        Reply linked = act("stellurgytest vulpes link " + slot.dim + " " + first[0] + " " + first[1]
                + " " + first[2] + " " + second[0] + " " + second[1] + " " + second[2]);
        requireArranged("the linker must take the first click as its start and be spent by the second: "
                + linked, linked.bool("boundAfterFirst") && !linked.bool("boundAfterSecond"));
    }

    /**
     * The record side-channel's copy, end to end over a live network: a source extract-mode
     * transceiver holding a stick the comparator minted, two inject-mode sinks holding empty
     * sticks, and the network's own record pass between them.
     *
     * <p>Contract: fails if the copy stops being additive, source-keeping and idempotent — a sink
     * gains exactly the records it lacked, the second sink gains them too (the fan-out), the
     * source stick keeps both its series and its slot, a second pass over the caught-up pair
     * writes nothing, and the network's {@code DataType} buffer is neither read nor written by the
     * copy. The stick is minted by a real manual window on a comparator standing in the same cell
     * slot world, so the records the copy moves are the ones production writes; the copy pass is
     * waited for on the exchange record the test mixin publishes at
     * {@code DataNetwork#exchangeMeasurementRecords}'s return.</p>
     */
    @Pins({"CMP-24", "INV-WDT-12"})
    @RedWitness(verdict = "no exchange may report changes while the merge law stands",
            member = "DataNetwork#exchangeMeasurementRecords",
            at = "int changed = targetLog.copyFrom(sourceHolder.measurementsOf(sourceStack));",
            replacedBy = "int changed = 0;",
            fails = "the radio record copy must fan out, keep the source and be idempotent",
            on = "2026-12-23")
    @RedWitness(verdict = "a sink that gained records must keep them written on its stick",
            member = "DataNetwork#exchangeMeasurementRecords",
            at = "if (changed > 0) {",
            replacedBy = "if (Boolean.FALSE) {",
            fails = "the radio record copy must fan out, keep the source and be idempotent",
            on = "2026-12-23")
    @Test
    public void radioRecordCopyFansOutKeepsSourceAndIsIdempotent() throws Exception {
        CellSlot slot = openCellSlot();
        Events ev = events();
        try {
            int[] c = buildComparator(slot);
            int records = mintRecordedStick(slot, ev, c, 6);
            int y = c[1];
            int[][] t = new int[3][];
            for (int i = 0; i < 3; i++) {
                t[i] = placeTransceiver(slot, c[0] + 4 + 4 * i, y, c[2]);
            }
            forceload(slot, c[0] + 2, c[2] - 2, c[0] + 14, c[2] + 2);
            int[] source = t[0];
            int[] first = t[1];
            int[] second = t[2];
            linkPair(slot, source, first);
            linkPair(slot, second, first);
            standTheOperator(slot, c[0] + 8, y, c[2]);
            for (int[] each : t) {
                pressTransceiver(slot, each, PACKET_ENABLED, true);
            }
            pressTransceiver(slot, source, PACKET_MODE, true);
            for (int[] sink : new int[][]{first, second}) {
                arrange("stellurgytest hatch fill " + slot.dim + " " + sink[0] + " " + sink[1] + " "
                        + sink[2] + " 0 " + STICK_ID + " 1 0").requireOk();
                requireArranged("the empty stick must sit in the sink's slot: " + pipeInfo(slot, sink[0], sink[1], sink[2]),
                        pipeInfo(slot, sink[0], sink[1], sink[2]).bool("carrierHasStick")
                                && pipeInfo(slot, sink[0], sink[1], sink[2]).integer("carrierRawCount") == 0);
            }
            Reply moved = arrange("stellurgytest pipe wireless-move-held-carrier " + slot.dim + " "
                    + source[0] + " " + source[1] + " " + source[2]).requireOk();
            requireArranged("the recorded stick must move from the player's hand into the source"
                    + " transceiver's slot: " + moved, moved.bool("moved"));

            long mark = ev.mark();
            String exchange = ev.awaitRecordWithFields(mark, TYPE_COPY,
                    "the network's record pass must copy the stick's series to the first sink",
                    RECORD_COPY_BUDGET, "srcX", String.valueOf(source[0]),
                    "srcY", String.valueOf(source[1]), "srcZ", String.valueOf(source[2]),
                    "dstX", String.valueOf(first[0]), "dstY", String.valueOf(first[1]),
                    "dstZ", String.valueOf(first[2]));
            assertEquals("the radio record copy must fan out, keep the source and be idempotent — the"
                            + " first sink holds " + pipeInfo(slot, first[0], first[1], first[2])
                            .integer("carrierRawCount") + " record(s), the " + records
                            + " the source minted expected",
                    records, pipeInfo(slot, first[0], first[1], first[2]).integer("carrierRawCount"));
            assertEquals("the radio record copy must fan out, keep the source and be idempotent — the"
                            + " second sink holds " + pipeInfo(slot, second[0], second[1], second[2])
                            .integer("carrierRawCount") + " record(s), the same " + records
                            + " the fan-out owes it",
                    records, pipeInfo(slot, second[0], second[1], second[2]).integer("carrierRawCount"));
            Reply srcInfo = pipeInfo(slot, source[0], source[1], source[2]);
            assertTrue("the radio record copy must fan out, keep the source and be idempotent — the"
                    + " source must keep its stick in its slot: " + srcInfo,
                    srcInfo.bool("carrierHasStick") && STICK_ID.equals(srcInfo.text("carrierItem")));
            assertEquals("the radio record copy must fan out, keep the source and be idempotent — the"
                            + " source stick must keep every series it minted: " + srcInfo,
                    records, srcInfo.integer("carrierRawCount"));

            long secondMark = ev.mark();
            String again = ev.awaitRecordWithFields(secondMark, TYPE_COPY,
                    "the network's next record pass over the caught-up pair",
                    RECORD_COPY_BUDGET, "srcX", String.valueOf(source[0]),
                    "srcY", String.valueOf(source[1]), "srcZ", String.valueOf(source[2]),
                    "dstX", String.valueOf(first[0]), "dstY", String.valueOf(first[1]),
                    "dstZ", String.valueOf(first[2]));
            assertEquals("the radio record copy must fan out, keep the source and be idempotent — the"
                            + " second pass changed " + Events.number(again, "changed")
                            + " record(s) on an already caught-up pair",
                    0L, (long) Events.number(again, "changed"));
            assertEquals("the radio record copy must fan out, keep the source and be idempotent — the"
                    + " caught-up sink must still hold exactly the minted records",
                    records, pipeInfo(slot, first[0], first[1], first[2]).integer("carrierRawCount"));
            assertEquals("the radio record copy must fan out, keep the source and be idempotent — the"
                    + " copy must not touch the network's DataType buffer: " + srcInfo,
                    0, Reply.of("the source's data buffer", srcInfo.object("data")).integer("DISTANCE"));
            assertEquals("the radio record copy must fan out, keep the source and be idempotent — the"
                            + " copy must not write the sink's DataType buffer either",
                    0, Reply.of("the first sink's data buffer",
                            pipeInfo(slot, first[0], first[1], first[2]).object("data"))
                            .integer("DISTANCE"));
        } finally {
            closeCellSlot(slot);
        }
    }

    /**
     * The record side-channel's eligibility: only enabled, linked, inject-mode endpoints holding a
     * carrier receive the copy — a disabled sink, an unlinked sink and a sink whose slot refused a
     * non-carrier all stay empty while the eligible one gains everything.
     *
     * <p>Contract: fails if {@code DataNetwork#tickMeasurementRecords} stops deciding eligibility
     * the way the clause states. The disabled sink is the interesting one: disabling a transceiver
     * does NOT unlink it — it stays in the network's sets, so only the eligibility check keeps it
     * out, which is why that check is the witness. The unlinked sink holds a perfectly good empty
     * stick and is simply on no network.</p>
     */
    @Pins({"CMP-24", "INV-WDT-12"})
    @RedWitness(verdict = "eligibility treats an endpoint on the network as eligible whatever its flags say",
            member = "DataNetwork#eligibleRecordEndpoint",
            at = "return t.getWorld() != null && !t.getWorld().isRemote && !t.isInvalid()\n"
                    + "                && t.isEnabledWireless() && t.isLinkedWireless();",
            replacedBy = "return Boolean.TRUE;",
            fails = "the radio record copy must reach only the eligible endpoints",
            on = "2026-12-24")
    @RedWitness(verdict = "a disabled sink must not receive while it stays on the network",
            member = "DataNetwork#eligibleRecordEndpoint",
            at = "&& t.isEnabledWireless() && t.isLinkedWireless();",
            replacedBy = "&& Boolean.TRUE && t.isLinkedWireless();",
            fails = "the radio record copy must reach only the eligible endpoints",
            on = "2026-12-23")
    @Test
    public void radioRecordCopyExcludesDisabledUnlinkedAndNonCarrierEndpoints() throws Exception {
        CellSlot slot = openCellSlot();
        Events ev = events();
        try {
            int[] c = buildComparator(slot);
            int records = mintRecordedStick(slot, ev, c, 6);
            int y = c[1];
            int[] source = placeTransceiver(slot, c[0] + 4, y, c[2]);
            int[] eligible = placeTransceiver(slot, c[0] + 8, y, c[2]);
            int[] disabled = placeTransceiver(slot, c[0] + 12, y, c[2]);
            int[] unlinked = placeTransceiver(slot, c[0] + 16, y, c[2]);
            int[] refused = placeTransceiver(slot, c[0] + 20, y, c[2]);
            forceload(slot, c[0] + 2, c[2] - 2, c[0] + 22, c[2] + 2);
            linkPair(slot, source, eligible);
            linkPair(slot, disabled, eligible);
            linkPair(slot, refused, eligible);
            // The presses ride the real machine packet, judged by the sender's CONTAINER REACH —
            // eight blocks to the block's centre — so the operator stands inside the eligible
            // sink, the one square the source, the eligible and the disabled transceivers are all
            // within reach of. The unlinked and the refused get NO press: their power is not what
            // excludes them — the unlinked is on no network, the refused holds no carrier — and a
            // press spent on them would be decoration the reach check could silently eat.
            standTheOperator(slot, c[0] + 8, y, c[2]);
            pressTransceiver(slot, source, PACKET_ENABLED, true);
            pressTransceiver(slot, eligible, PACKET_ENABLED, true);
            pressTransceiver(slot, disabled, PACKET_ENABLED, false);
            pressTransceiver(slot, source, PACKET_MODE, true);
            for (int[] sink : new int[][]{eligible, disabled, unlinked}) {
                arrange("stellurgytest hatch fill " + slot.dim + " " + sink[0] + " " + sink[1] + " "
                        + sink[2] + " 0 " + STICK_ID + " 1 0").requireOk();
            }
            // The refused sink's stone never enters the slot: admission answers for carriers only.
            arrange("stellurgytest hatch fill " + slot.dim + " " + refused[0] + " " + refused[1] + " "
                    + refused[2] + " 0 minecraft:stone 1 0").requireOk();
            requireArranged("the stone must be refused by the slot's admission: "
                    + pipeInfo(slot, refused[0], refused[1], refused[2]),
                    !pipeInfo(slot, refused[0], refused[1], refused[2]).bool("carrierHasStick"));
            Reply moved = arrange("stellurgytest pipe wireless-move-held-carrier " + slot.dim + " "
                    + source[0] + " " + source[1] + " " + source[2]).requireOk();
            requireArranged("the recorded stick must move into the source transceiver's slot: "
                    + moved, moved.bool("moved"));
            // The record pass's own preconditions, read back through the tiles' own state: the
            // exchange fires only between an enabled linked extract-mode source registered on the
            // network and an enabled linked inject-mode sink, both holding a carrier — a silent
            // miss of any of these is an arrangement hole the awaited record would only show as
            // "never happened".
            Reply srcState = pipeInfo(slot, source[0], source[1], source[2]);
            Reply srcRole = read("stellurgytest pipe wireless-role-on-network " + slot.dim + " "
                    + source[0] + " " + source[1] + " " + source[2]);
            requireArranged("the source must stand enabled, extract-mode, holding the minted stick"
                            + " and registered as its network's source: " + srcState + " role=" + srcRole,
                    srcState.bool("enabled") && "extract".equals(srcState.text("mode"))
                            && STICK_ID.equals(srcState.text("carrierItem"))
                            && srcState.integer("carrierRawCount") == records
                            && srcRole.boolOr("isSource", false));
            Reply eligState = pipeInfo(slot, eligible[0], eligible[1], eligible[2]);
            Reply eligRole = read("stellurgytest pipe wireless-role-on-network " + slot.dim + " "
                    + eligible[0] + " " + eligible[1] + " " + eligible[2]);
            requireArranged("the eligible sink must stand enabled, inject-mode, holding its stick"
                            + " and registered as a sink on the source's own network: " + eligState
                            + " role=" + eligRole,
                    eligState.bool("enabled") && "inject".equals(eligState.text("mode"))
                            && eligState.bool("carrierHasStick")
                            && eligRole.boolOr("isSink", false)
                            && eligState.integer("networkID") == srcState.integer("networkID"));

            long mark = ev.mark();
            ev.awaitRecordWithFields(mark, TYPE_COPY,
                    "the network's record pass must copy the stick's series to the eligible sink",
                    RECORD_COPY_BUDGET, "srcX", String.valueOf(source[0]),
                    "srcY", String.valueOf(source[1]), "srcZ", String.valueOf(source[2]),
                    "dstX", String.valueOf(eligible[0]), "dstY", String.valueOf(eligible[1]),
                    "dstZ", String.valueOf(eligible[2]));
            assertEquals("the radio record copy must reach only the eligible endpoints — the eligible"
                            + " sink holds " + pipeInfo(slot, eligible[0], eligible[1], eligible[2])
                            .integer("carrierRawCount") + " record(s), the " + records
                            + " the source minted expected",
                    records, pipeInfo(slot, eligible[0], eligible[1], eligible[2]).integer("carrierRawCount"));
            assertEquals("the radio record copy must reach only the eligible endpoints — a disabled"
                            + " sink on the network must not receive: "
                            + pipeInfo(slot, disabled[0], disabled[1], disabled[2]),
                    0, pipeInfo(slot, disabled[0], disabled[1], disabled[2]).integer("carrierRawCount"));
            assertEquals("the radio record copy must reach only the eligible endpoints — an unlinked"
                            + " sink holding a stick must not receive: "
                            + pipeInfo(slot, unlinked[0], unlinked[1], unlinked[2]),
                    0, pipeInfo(slot, unlinked[0], unlinked[1], unlinked[2]).integer("carrierRawCount"));
            assertFalse("the radio record copy must reach only the eligible endpoints — a sink whose"
                    + " slot refused a non-carrier holds nothing at all: "
                    + pipeInfo(slot, refused[0], refused[1], refused[2]),
                    pipeInfo(slot, refused[0], refused[1], refused[2]).bool("carrierHasStick"));
        } finally {
            closeCellSlot(slot);
        }
    }

    /**
     * The record carrier slot's own persistence and admission: a stick holding real records,
     * placed through the player's own hand, round-trips its slot and its records through a real
     * chunk unload and reload from disk, and the slot admits only measurement carriers, one stack
     * of at most one item.
     *
     * <p>Contract: fails if {@code TileWirelessTransceiver}'s {@code recordCarrier} NBT stops
     * round-tripping (the reloaded slot comes back empty or recordless) or if the slot's admission
     * stops refusing a non-carrier. The reload is the real one — the chunk's tickets are dropped,
     * the chunk cycles from disk, and the read after it is a fresh tile instance's.</p>
     */
    @Pins("CMP-24")
    @RedWitness(verdict = "the slot must come back from disk holding its stick",
            member = "TileWirelessTransceiver#readFromNBT",
            at = "recordCarrier = nbt.hasKey(NBT_RECORD_CARRIER)\n"
                    + "                ? new ItemStack(nbt.getCompoundTag(NBT_RECORD_CARRIER)) : ItemStack.EMPTY;",
            replacedBy = "recordCarrier = ItemStack.EMPTY;",
            fails = "the record carrier slot must round-trip its records and admit only carriers",
            on = "2026-12-23")
    @RedWitness(verdict = "the slot must refuse a non-carrier",
            member = "TileWirelessTransceiver#isItemValidForSlot",
            at = "return index == 0 && stack != null && !stack.isEmpty()\n"
                    + "                && stack.getItem() instanceof IMeasurementCarrier;",
            replacedBy = "return Boolean.TRUE;",
            fails = "the record carrier slot must round-trip its records and admit only carriers",
            on = "2026-12-23")
    @Test
    public void recordCarrierSlotRoundTripsThroughNbtAndAdmitsOnlyCarriers() throws Exception {
        CellSlot slot = openCellSlot();
        Events ev = events();
        try {
            int[] c = buildComparator(slot);
            int records = mintRecordedStick(slot, ev, c, 6);
            int[] t = placeTransceiver(slot, c[0] + 4, c[1], c[2]);
            forceload(slot, c[0] + 2, c[2] - 2, c[0] + 6, c[2] + 2);

            arrange("stellurgytest hatch fill " + slot.dim + " " + t[0] + " " + t[1] + " " + t[2]
                    + " 0 minecraft:stone 1 0").requireOk();
            assertFalse("the record carrier slot must round-trip its records and admit only carriers"
                            + " — a stone must not enter the slot: "
                            + pipeInfo(slot, t[0], t[1], t[2]),
                    pipeInfo(slot, t[0], t[1], t[2]).bool("carrierHasStick"));
            arrange("stellurgytest hatch fill " + slot.dim + " " + t[0] + " " + t[1] + " " + t[2]
                    + " 0 " + STICK_ID + " 2 0").requireOk();
            Reply slots = read("stellurgytest hatch read " + slot.dim + " " + t[0] + " " + t[1]
                    + " " + t[2]);
            Reply held = slots.elements("slots")[0];
            assertEquals("the record carrier slot must round-trip its records and admit only carriers"
                    + " — the slot holds a stack of " + held.integer("count")
                    + ", at most one item expected", 1, held.integer("count"));

            Reply moved = arrange("stellurgytest pipe wireless-move-held-carrier " + slot.dim + " "
                    + t[0] + " " + t[1] + " " + t[2]).requireOk();
            requireArranged("the recorded stick must move from the player's hand into the slot: "
                    + moved, moved.bool("moved"));
            Reply before = pipeInfo(slot, t[0], t[1], t[2]);
            requireArranged("the recorded stick must sit in the slot with its records: " + before,
                    before.bool("carrierHasStick") && before.integer("carrierRawCount") == records);

            releaseTickets(slot);
            Reply cyc = arrange("stellurgytest chunk cycle " + slot.dim + " " + (t[0] >> 4) + " "
                    + (t[2] >> 4)).requireOk();
            requireArranged("the transceiver's chunk must reload as a fresh instance from disk",
                    cyc.bool("reloaded") && !cyc.bool("sameInstance"));
            forceload(slot, t[0] - 2, t[2] - 2, t[0] + 2, t[2] + 2);
            Reply after = pipeInfo(slot, t[0], t[1], t[2]);
            assertTrue("the record carrier slot must round-trip its records and admit only carriers"
                    + " — the reloaded slot lost its stick: " + after, after.bool("carrierHasStick"));
            assertEquals("the record carrier slot must round-trip its records and admit only carriers"
                    + " — the reloaded slot lost the stick's records: " + after,
                    records, after.integer("carrierRawCount"));
            assertEquals("the record carrier slot must round-trip its records and admit only carriers"
                    + " — the reloaded stick is not the data stick: " + after,
                    STICK_ID, after.text("carrierItem"));
        } finally {
            closeCellSlot(slot);
        }
    }
}
