package dev.stannismod.stellurgy.test.client;

import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Wait;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Satellites as a real client meets them: a satellite the server adds reaching the client's galaxy, a
 * sync packet naming a type the client's registry does not hold, and a deploy whose chassis no longer
 * resolves.
 *
 * <p>NEW-GROUP: the satellite's client-side contracts. No existing client group holds them —
 * {@code ItemRightClickClientGroupTest} is the right-click of a held item, and
 * {@code SpaceSubsystemClientSyncGroupTest} is the space cell, slot and clock; both scenarios here
 * were single-scenario classes, each paying its own client boot.</p>
 *
 * <p>What each scenario leaves in the shared world: the deploy scenario spawns a rocket at the player
 * and seats him in it, and dismounts him before it ends; the rocket, named by the probe's reply, is
 * disposed of by that id when the scenario ends; the satellite the reaching scenario adds is marked dead
 * when it ends, which the server's dimension tick removes. Every observation is scoped by a mark taken
 * before its stimulus.</p>
 */
@org.junit.FixMethodOrder(org.junit.runners.MethodSorters.NAME_ASCENDING)
public class SatelliteClientGroupTest extends AbstractSharedClientTest {

    @Override
    protected void seedGameDirectory(GameDirSeed seed) {
        seed.planetDefs("<galaxy><star name=\"Sol\" temp=\"100\" size=\"1\" numPlanets=\"0\" numGasGiants=\"0\">"
                + "<planet name=\"Earth\" DIMID=\"0\"><mass>1</mass><radius>1</radius><atmosphere>"
                + "<gas name=\"nitrogen\" ppm=\"790000\"/><gas name=\"oxygen\" ppm=\"210000\"/></atmosphere></planet>"
                + "<planet name=\"Remote\" DIMID=\"200\"><mass>1</mass><radius>1</radius><atmosphere>"
                + "<gas name=\"nitrogen\" ppm=\"1000000\"/></atmosphere></planet></star></galaxy>", getClass());
    }

    /** Reads the real terminal module after window synchronization; placement and chip loading are arrangement. */
    @Pins("INV-SAT-07")
    @RedWitness(member = "ModuleSatelliteTerminal#computeStatusFromTile",
            at = "return new int[] { 0, 0, 0, 0 };", replacedBy = "return new int[] { 3, 0, 0, 0 };",
            fails = "an unchipped terminal must display no link", on = "2026-11-26")
    @RedWitness(member = "ModuleSatelliteTerminal#computeStatusFromTile", at = "status = 1;", replacedBy = "status = 3;",
            fails = "an unpowered terminal must display the power refusal", on = "2026-11-27")
    @RedWitness(member = "ModuleSatelliteTerminal#computeStatusFromTile", at = "status = 2;", replacedBy = "status = 3;",
            fails = "a satellite in another planetary system must display out of range", on = "2026-11-27")
    @RedWitness(member = "ModuleSatelliteTerminal#computeStatusFromTile", at = "status = 3;", replacedBy = "status = 2;",
            fails = "a powered terminal linked locally must display connected", on = "2026-11-27")
    @RedWitness(member = "TileSatelliteTerminal#useNetworkData",
            at = "removeSatellite(sat.getId())", replacedBy = "getSatellite(sat.getId())",
            fails = "erasing must remove the addressed satellite from its dimension", on = "2026-11-27")
    @RedWitness(member = "TileSatelliteTerminal#useNetworkData", at = "idchip.erase(stack);", replacedBy = "",
            fails = "erasing must blank the chip identity", on = "2026-11-27")
    @Test
    public void theRealTerminalDisplaysEveryLinkStateAndErasesItsOwnSatellite() throws Exception {
        dev.stannismod.stellurgy.test.FixtureSite site = site();
        String at = site.dim + " " + site.x + " " + site.y + " " + site.z;
        site.requireClear(command -> arrange(command).raw(), 3, 4, "the terminal work area");
        arrange("stellurgytest fill " + site.dim + " " + (site.x - 3) + " " + (site.y - 1) + " " + (site.z - 3)
                + " " + (site.x + 3) + " " + (site.y - 1) + " " + (site.z + 3) + " minecraft:stone").requireOk();
        arrange("stellurgytest place " + at + " stellurgy:satelliteControlCenter").requireOk();
        standOnFloorTheClientHolds(site.x + 0.5, site.y, site.z + 2.5, 180, 0,
                "the pilot must stand beside the terminal");
        String local = arrange("stellurgytest satellite create " + site.dim + " optical 0 0 100 1").text("id");
        String remote = arrange("stellurgytest satellite create 200 optical 0 0 100 1").text("id");
        try {
            assertEquals("an unchipped terminal must display no link", 0, openTerminalStatusAt(site));
            bot().closeScreen();
            arrange("stellurgytest satellite-terminal load-chip " + at + " " + local).requireOk();
            arrange("stellurgytest machine stored-energy " + at + " 0").requireOk();
            assertEquals("an unpowered terminal must display the power refusal", 1, openTerminalStatusAt(site));
            bot().closeScreen();
            arrange("stellurgytest energy inject " + at + " 100").requireOk();
            assertEquals("a powered terminal linked locally must display connected", 3, openTerminalStatusAt(site));
            bot().closeScreen();
            arrange("stellurgytest satellite-terminal load-chip " + at + " " + remote).requireOk();
            scenario().requireArranged("the remote chip must resolve a satellite in the other system",
                    read("stellurgytest satellite terminal-info " + at).integer("linkedDim") == 200);
            assertEquals("a satellite in another planetary system must display out of range", 2, openTerminalStatusAt(site));
            long erased = serverEvents().mark();
            bot().clickButtonById(1);
            serverEvents().awaitRecordWithFields(erased, "satellite_terminal_request",
                    "the server must finish this terminal's erase request", 200,
                    "x", Integer.toString(site.x), "y", Integer.toString(site.y), "z", Integer.toString(site.z), "packet", "101");
            Reply removed = read("stellurgytest satellite info 200 " + remote);
            assertTrue("erasing must remove the addressed satellite from its dimension",
                    removed.refused() && "satellite not found".equals(removed.error()));
            assertEquals("erasing must blank the chip identity", -1L,
                    read("stellurgytest satellite-terminal info " + at).longInteger("slotSatId"));
        } finally {
            bot().closeScreen();
            arrange("stellurgytest satellite set-dead " + site.dim + " " + local);
            arrange("stellurgytest satellite set-dead 200 " + remote);
        }
    }

    /** Actual connect requests; fresh terminal buffers separate the accepted and refused regions. */
    @Pins("INV-SAT-08")
    @RedWitness(member = "TileSatelliteTerminal#useNetworkData", at = "sat.performAction(player, world, pos);",
            replacedBy = "", fails = "only an eligible satellite may transfer its data to the terminal", on = "2026-11-26")
    @RedWitness(member = "TileSatelliteTerminal#useNetworkData", at = "(sat instanceof SatelliteData) && inRange",
            replacedBy = "(sat != null) && inRange", fails = "only an accepted download may spend terminal power", on = "2026-11-26")
    @RedWitness(member = "TileSatelliteTerminal#useNetworkData", at = "(sat instanceof SatelliteData) && inRange",
            replacedBy = "(sat instanceof SatelliteData) && true",
            fails = "only an eligible satellite may transfer its data to the terminal", on = "2026-11-26")
    @RedWitness(member = "TileSatelliteTerminal#useNetworkData",
            at = "boolean hasPower = getUniversalEnergyStored() >= getPowerPerOperation();",
            replacedBy = "boolean hasPower = true;",
            fails = "only an eligible satellite may transfer its data to the terminal", on = "2026-11-26")
    @RedWitness(member = "TileSatelliteTerminal#useNetworkData",
            at = "this.energy.extractEnergy(getPowerPerOperation(), false);", replacedBy = "",
            fails = "only an accepted download may spend terminal power", on = "2026-11-26")
    @RedWitness(member = "SatelliteData#performAction",
            at = "data.removeData(dataInv.addData(data.getData(), data.getDataType(), EnumFacing.DOWN, true), true);",
            replacedBy = "dataInv.addData(data.getData(), data.getDataType(), EnumFacing.DOWN, true);",
            fails = "a download must remove exactly the data accepted by the terminal", on = "2026-11-26")
    @RedWitness(member = "TileSatelliteTerminal#hasLinkAndPower",
            at = "if (!(sat instanceof dev.stannismod.stellurgy.satellite.SatelliteData)) return false;",
            replacedBy = "if (Boolean.FALSE) return false;", fails = "only an accepted download may spend terminal power", on = "2026-11-26")
    @RedWitness(member = "TileSatelliteTerminal#hasLinkAndPower", at = "if (!inRange) return false;",
            replacedBy = "if (Boolean.FALSE) return false;",
            fails = "only an eligible satellite may transfer its data to the terminal", on = "2026-11-26")
    @RedWitness(member = "TileSatelliteTerminal#hasLinkAndPower",
            at = "return getUniversalEnergyStored() >= getPowerPerOperation();", replacedBy = "return true;",
            fails = "only an eligible satellite may transfer its data to the terminal", on = "2026-11-26")
    @RedWitness(member = "TileSatelliteTerminal#maybeAutoDownloadFromSatellite(boolean)",
            at = "sat.performAction(null, world, pos);", replacedBy = "",
            fails = "only an eligible satellite may transfer its data to the terminal", on = "2026-11-26")
    @RedWitness(member = "TileSatelliteTerminal#maybeAutoDownloadFromSatellite(boolean)",
            at = "this.energy.extractEnergy(getPowerPerOperation(), false);", replacedBy = "",
            fails = "only an accepted download may spend terminal power", on = "2026-11-26")
    @Wait(shape = Wait.Shape.STIMULUS, at = "for (int region = 0; region < 8; region++)",
            why = "each iteration supplies a different eligibility input to a manual request or a natural wired refill;"
                    + " its completion is linked independently of the expected decision, with no early exit")
    @Test
    public void aDownloadRequiresADataSatelliteInRangeAndEnoughTerminalPower() throws Exception {
        int points = 37;
        int halo = 3;
        int stride = dev.stannismod.stellurgy.test.FixtureSite.PAD + 2 * halo + 1;
        for (int region = 0; region < 8; region++) {
            int condition = region % 4;
            boolean automatic = region >= 4;
            dev.stannismod.stellurgy.test.FixtureSite site = plot().siteAt(
                    halo + (region % 2) * stride, halo + (region / 2) * stride);
            String at = site.dim + " " + site.x + " " + site.y + " " + site.z;
            site.requireClear(command -> arrange(command).raw(), halo, 4, "an isolated terminal region");
            arrange("stellurgytest fill " + site.dim + " " + (site.x - halo) + " " + (site.y - 1) + " " + (site.z - halo)
                    + " " + (site.x + halo) + " " + (site.y - 1) + " " + (site.z + halo) + " minecraft:stone").requireOk();
            arrange("stellurgytest place " + at + " stellurgy:satelliteControlCenter").requireOk();
            standOnFloorTheClientHolds(site.x + 0.5, site.y, site.z + 2.5, 180, 0, "stand beside this region's terminal");
            int satelliteDim = condition == 2 ? 200 : site.dim;
            boolean dataSatellite = condition != 3;
            String satellite = arrange("stellurgytest satellite create " + satelliteDim + " "
                    + (dataSatellite ? "optical" : "solarEnergy") + " 0 0 100 1").text("id");
            String plug = site.dim + " " + (site.x + 1) + " " + site.y + " " + site.z;
            boolean plugged = false;
            try {
                if (dataSatellite) {
                    scenario().requireArranged("the owned optical satellite must hold the input data",
                            arrange("stellurgytest satellite data-store " + satelliteDim + " " + satellite + " "
                                    + points + " DISTANCE").bool("accepted"));
                }
                arrange("stellurgytest satellite-terminal load-chip " + at + " " + satellite).requireOk();
                openTerminalStatusAt(site);
                int cost = read("stellurgytest satellite-terminal info " + at).integer("powerPerOperation");
                scenario().requireArranged("a positive operation cost must separate the power boundary", cost > 0);
                int supplied = condition == 1 ? cost - 1 : cost;
                arrange("stellurgytest machine stored-energy " + at + " " + supplied).requireOk();
                if (automatic) {
                    arrange("stellurgytest tile data-add " + at + " DISTANCE 1").requireOk();
                    arrange("stellurgytest place " + plug + " stellurgy:wirelessTransciever "
                            + net.minecraft.util.EnumFacing.EAST.getIndex()).requireOk();
                    plugged = true;
                }
                long requested = serverEvents().mark();
                if (automatic) {
                    arrange("stellurgytest pipe wireless-set-mode " + plug + " extract").requireOk();
                } else {
                    bot().clickButtonById(0);
                }
                String finishType = automatic ? "satellite_auto_forced_finished" : "satellite_terminal_request";
                String startType = automatic ? "satellite_auto_forced_started" : "satellite_terminal_request_started";
                Reply completed = Reply.of(serverEvents().awaitRecordWithFields(requested, finishType,
                        "this terminal's actual download attempt must finish", 200,
                        "x", Integer.toString(site.x), "y", Integer.toString(site.y), "z", Integer.toString(site.z)));
                java.util.List<String> starts = Events.recordsWhereAll(
                        serverEvents().since(requested, startType), "x", Integer.toString(site.x),
                        "worldTick", completed.text("worldTick"));
                scenario().requireArranged("one actual request must expose its power input", starts.size() == 1);
                Reply started = Reply.of(starts.get(0));
                scenario().requireArranged("the request must enter on the arranged side of the power boundary",
                        started.integer("energy") == supplied);
                scenario().requireArranged("the download must begin with an empty terminal buffer", started.integer("data") == 0);
                boolean accepted = condition == 0;
                assertEquals("only an eligible satellite may transfer its data to the terminal: region " + region,
                        accepted ? points : 0, completed.integer("data"));
                assertEquals("only an accepted download may spend terminal power: region " + region,
                        accepted ? cost : 0, started.integer("energy") - completed.integer("energy"));
                if (dataSatellite) {
                    assertEquals("a download must remove exactly the data accepted by the terminal",
                            accepted ? 0 : points, read("stellurgytest satellite data " + satelliteDim + " " + satellite).integer("data"));
                }
            } finally {
                bot().closeScreen();
                if (plugged) arrange("stellurgytest pipe wireless-set-enabled " + plug + " false");
                arrange("stellurgytest satellite set-dead " + satelliteDim + " " + satellite);
            }
        }
    }

    private int openTerminalStatusAt(dev.stannismod.stellurgy.test.FixtureSite site) throws Exception {
        bot().closeScreen();
        long opened = clientEvents().mark();
        bot().interactBlock(site.x, site.y, site.z);
        String applied = clientEvents().awaitRecordWithFields(opened, "satellite_terminal_status",
                "the terminal's actual module must apply its initial status", 200,
                "x", Integer.toString(site.x), "y", Integer.toString(site.y), "z", Integer.toString(site.z));
        return Reply.of(applied).integer("status");
    }

    @Override
    protected String subsystem() {
        return "satellite-client";
    }

    /**
     * A satellite the server adds to the dimension the client stands in is in the client's copy of that
     * dimension, under its own id, once the client has applied the server's {@code PacketSatellite}
     * (INV-NW-11).
     *
     * <p>Contract: this fails if production stops putting the satellite a {@code PacketSatellite} carries
     * into the client's galaxy, or puts it under another dimension.</p>
     *
     * <p>The server's own {@code DimensionProperties#addSatellite} broadcasts the packet; a probe only
     * builds the satellite it is handed ({@code satellite create}). The verdict is read where the client
     * applied the packet ({@code client_satellite_packet_applied}, written as
     * {@code PacketSatellite#executeClient} returns), not by a later read of the galaxy: a satellite the
     * client lacks also arrives with the dimension's periodic update, and a later read would answer for
     * whichever of the two came first.</p>
     *
     * <p>What it does not see: the periodic update's own path ({@code PacketSatellitesUpdate}); a satellite
     * of a dimension the client's galaxy does not hold; and a packet decoded before the client has a galaxy
     * at all, which no arrangement of this harness can time.</p>
     *
     * <p>Leaves nothing: the satellite is marked dead when the scenario ends, and the server's tick of its
     * dimension removes a dead ticking satellite — an optical one ticks.</p>
     */
    @Pins("INV-NW-11")
    @RedWitness(member = "PacketSatellite#executeClient", at = "prop.addSatellite(satellite);", replacedBy = "",
            fails = "the dimension the server added it to, and only that one, must hold it in the client's galaxy",
            on = "2026-10-17")
    @Test
    public void aSatelliteTheServerAddsIsInTheClientsCopyOfItsWorld() throws Exception {
        // A type production registers (Stellurgy's registerSatellite("optical", SatelliteOptical.class)), and
        // one that ticks (SatelliteBase#canTick), so marking it dead is enough for the server to remove it.
        final String type = "optical";
        // The deadline of one server-to-client packet being applied on the client's game thread. Expiry means
        // the packet was never applied, which the failure says; it is no verdict.
        final int appliedBudgetTicks = 200;
        final int dim = plot().dim;

        scenario().arranging("the server adds an optical satellite to the dimension the client stands in");
        long mark = clientEvents().mark();
        Reply created = arrange("stellurgytest satellite create " + dim + " " + type);
        scenario().requireArranged("the server must add the satellite: " + created,
                created.has("id") && created.integer("dim") == dim);
        String id = created.text("id");
        try {
            scenario().asserting("the client's galaxy holds the satellite, in its dimension, once the packet ran");
            String applied = clientEvents().awaitRecordWithField(mark, "client_satellite_packet_applied",
                    "satellite", id, "the client must apply the satellite packet the server broadcast",
                    appliedBudgetTicks);
            assertEquals("once the client applied the packet carrying satellite " + id + ", the dimension the"
                            + " server added it to, and only that one, must hold it in the client's galaxy; the"
                            + " record of that moment: " + applied,
                    java.util.Arrays.toString(new int[]{dim}),
                    java.util.Arrays.toString(Reply.of(applied).intArray("heldIn")));
        } finally {
            Reply dead = arrange("stellurgytest satellite set-dead " + dim + " " + id);
            scenario().requireArranged("the scenario's satellite must be marked dead: " + dead, dead.ok());
        }
    }

    /**
     * A satellite sync packet whose type the client cannot resolve is dropped, and the client stays
     * in the world.
     *
     * <p>{@code PacketSatellite.executeClient} calls {@code SatelliteRegistry.createFromNBT}; for a type
     * the client's registry does not know (a join with a different mod set) {@code getNewSatellite}
     * answers null, and the NPE used to escape the packet handler and disconnect the client. Now
     * {@code createFromNBT} answers null and {@code executeClient} skips it.</p>
     *
     * <p>The absence is only worth as much as the presence beside it: the client's own registry lookup
     * of the bogus type, coming back unresolved, is asserted FIRST — "the client did not disconnect" is
     * also satisfied by a packet that never arrived. Then the disconnects are COUNTED over the window,
     * because a disconnect and a reconnect between two samples read as a client that never left.</p>
     */
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndAllClientTicks(settleTicks);",
            why = "a disconnect is the event that must NOT happen, so there is no record to link on; the pre-fix"
                    + " NPE disconnected a tick or two after the decode, well inside this window. The client"
                    + " half counts every tick, world or not: a disconnect is exactly what would take the world"
                    + " away.")
    public void unknownSatelliteTypeOnWireDoesNotCrashClient() throws Exception {
        // The type the probe puts on the wire when none is given — nothing is registered under it.
        final String bogusType = "stellurgy:unregistered.satellite.type.repro";
        // A deadline for one packet's round trip and decode.
        final int decodeBudgetTicks = 120;
        // How long the connection is watched AFTER the decode: the pre-fix NPE escaped on the netty
        // thread and the disconnect followed the decode by a tick or two. A window, not a search.
        final int settleTicks = 60;

        scenario().asserting("an unresolvable satellite type on the wire is dropped by the client");
        long clientMark = clientEvents().mark();
        String announce = act("stellurgytest satellite announce-unknown 0").raw();
        assertTrue("announce-unknown probe must succeed: " + announce, Reply.of(announce).ok());

        // BOTH fields on ONE record: the type alone is satisfied by a lookup that RESOLVED, the
        // outcome alone by any other type failing to resolve.
        clientEvents().awaitMatching(clientMark, "satellite_nbt_resolved",
                reply -> Events.anyRecordHasAll(reply, "dataType", bogusType, "resolved", "false"),
                "carrying dataType = " + bogusType + " and resolved = false",
                "an unknown satellite type must be LOOKED UP on the client and come back"
                        + " unresolved — that is the branch readClient must then drop",
                decodeBudgetTicks);

        advanceServerAndAllClientTicks(settleTicks);

        // SILENCE-IS-THE-ANSWER: the disconnect seam runs only on a disconnect, so no instrument check
        // can apply to it; the log is proved listening by the mark (it refuses an unarmed log) and by
        // the mixin-recorded lookup above landing in this same log inside this same window.
        String disconnects = clientEvents().since(clientMark, "client_disconnected");
        assertEquals("an unknown satellite type on the wire must NOT disconnect the client:"
                        + " PacketSatellite.executeClient skips the null createFromNBT answers for it. The"
                        + " client recorded a disconnection: " + disconnects,
                0, Events.records(disconnects).size());

        JsonObject end = bot().reportState();
        String screen = end.has("screen") ? end.get("screen").getAsString() : "";
        assertTrue("the client left the world after the unknown-type packet: " + end,
                end.get("worldReady").getAsBoolean() && !screen.toLowerCase().contains("disconnect"));
    }

    /**
     * A satellite whose chassis no longer resolves is not deployed silently: the pilot is told.
     *
     * <p>On orbit reach {@code EntityRocket.unpackSatellites} deploys each hatch; a chassis whose
     * {@code getSatellite()} is null and is not a station fell through every branch with no feedback.
     * A rocket reaching orbit with such a chassis is not producible in one config, so the
     * {@code satellite deploy-unresolved} probe seats THIS client on a rocket and calls the public
     * {@code EntityRocket.deploySatelliteFromHatch} with a bare chassis.</p>
     *
     * <p>Two links, one per side, and they fail differently: production choosing to send the notice
     * ({@code chat_message_sent}, carrying the key it chose) and the pilot's client being handed the
     * resolved line ({@code client_chat_received}). A notice composed and never delivered, and one
     * never composed, are different defects.</p>
     */
    @Test
    public void unresolvedSatelliteDeployNotifiesPilot() throws Exception {
        // The message production commits to when a hatch's type no longer resolves.
        final String deployFailedKey = "msg.rocket.satelliteDeployFailed";
        // What the pilot reads once the client resolved the key (en_us: "A satellite could not be
        // deployed: its type is no longer available…").
        final String deployFailedText = "could not be deployed";
        // A deadline for two discrete hand-offs — compose, send, decode, display.
        final int messageBudgetTicks = 100;

        scenario().asserting("a deploy that cannot resolve its satellite tells the pilot");
        // markInstrumented: the server link is recorded by a test-only MIXIN, so an empty log has a
        // second silent cause — the mixin never woven — and both must be ruled out.
        Events events = serverEvents();
        long serverMark = events.markInstrumented();
        long clientMark = clientEvents().mark();
        try {
            String resp = act("stellurgytest satellite deploy-unresolved").raw();
            assertTrue("deploy-unresolved probe must succeed: " + resp, Reply.of(resp).ok());
            disposeOfRocketAtEnd(Reply.of("stellurgytest satellite deploy-unresolved", resp).integer("rocketId"));
            assertTrue("the probe must have mounted the pilot: " + resp, Reply.of(resp).bool("mounted"));

            // Carrying the key, not the type alone: any other message in the window would satisfy a
            // type-only wait.
            events.awaitField(serverMark, "chat_message_sent", "key", deployFailedKey,
                    "an unresolvable satellite chassis must make the rocket TELL its pilot rather than"
                            + " fail silently", messageBudgetTicks);
            // A substring of the `text` FIELD: the line the player sees is assembled by the game, so
            // pinning the whole string would pin the formatting.
            clientEvents().awaitMatching(clientMark, "client_chat_received",
                    reply -> Events.anyRecordFieldContains(reply, "text", deployFailedText),
                    "whose text carries \"" + deployFailedText + "\"",
                    "the notice production sent must reach the pilot's chat as readable text",
                    messageBudgetTicks);
        } finally {
            arrange("stellurgytest player dismount");
        }
    }
}
