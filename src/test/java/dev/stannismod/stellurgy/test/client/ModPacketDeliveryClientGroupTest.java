package dev.stannismod.stellurgy.test.client;

import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.LegacyWitness;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;

/**
 * How the mod's own network channel delivers a packet to the code that executes it, on a real client.
 *
 * <p>NEW-GROUP: the mod channel's delivery on the client — the step between a packet arriving on the
 * network thread and its {@code executeClient} running on the client thread, which every mod packet
 * passes through and no mechanic owns. No client group holds it: every other client class observes
 * what one particular packet DID, never how a packet was handed over.</p>
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class ModPacketDeliveryClientGroupTest extends AbstractSharedClientTest {

    private static final String ARMING = "dev.stannismod.stellurgy.test.trace.RespawnPacketArming";
    /** The dimension the respawn carries the player into: the nether, which every server has. */
    private static final int NETHER = -1;
    /**
     * A link's deadline for the respawn being queued and the packet behind it running. Measured
     * 2026-10-03 on the server clock, at the waits' 5-tick read granularity: 5 ticks from the transfer
     * command to the probe packet's record. The deadline is 20 times that, because a dimension change
     * loads a world on the client and that cost varies with the box; it bounds a failure and never
     * decides a pass.
     */
    private static final int LINK_TICKS = 100;

    /** A supported power-of-two radius distinct from the client's shipped 1024-block radius. */
    private static final int SERVER_STATION_RADIUS_BLOCKS = 2048;
    private static final int SERVER_STATION_DIMENSION = -12;

    @Override
    protected void seedGameDirectory(GameDirSeed seed) {
        seed.config("Station Configuration", "I:SpaceStationBuildRadius", SERVER_STATION_RADIUS_BLOCKS,
                getClass());
        seed.config("Station Configuration", "I:spaceStationId", SERVER_STATION_DIMENSION, getClass());
    }

    @Override
    protected String subsystem() {
        return "mod-network";
    }

    /** Characterizes the remote classic-space registration defect; it does not declare the missing registration correct. */
    @dev.stannismod.stellurgy.test.contract.Pins("INV-API-03")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "ServerView#adoptServerConfig",
            at = "serverConfig = config;",
            replacedBy = "serverConfig = config; if (remote() && !net.minecraftforge.common.DimensionManager.isDimensionRegistered(config.spaceDimId))"
                    + " net.minecraftforge.common.DimensionManager.registerDimension(config.spaceDimId, dev.stannismod.stellurgy.dimension.DimensionManager.spaceDimensionType);",
            fails = "the nondefault station registration characterization changed", on = "2026-11-04")
    @Test public void aNondefaultStationIdIsAdoptedButRemainsAbsentFromClientForge() throws Exception {
        int adopted = bot().invokeStaticInt(ClientDimensions.class.getName(), "stationDimensionOnClient").get("returned").getAsInt();
        assertEquals("the client must adopt the server's nondefault id before its registration can be judged",
                SERVER_STATION_DIMENSION, adopted);
        boolean registered = ClientDimensions.forgeRegistered(bot(), adopted);
        org.junit.Assert.assertFalse("the nondefault station registration characterization changed", registered);
        requireArranged("the local startup registration must still exist; this is a remote-id mismatch, not an empty Forge registry",
                ClientDimensions.forgeRegistered(bot(), -2));
        System.out.println("FIXTURE nondefault station: adopted=" + adopted + "; registered=" + registered);
    }

    /**
     * A mod packet that arrives while a respawn is still waiting to be applied is executed for the
     * player the respawn PRODUCES, in the world he is respawned into.
     *
     * <p><b>The window, and how it is opened on purpose.</b> A respawn packet is handed from the
     * network thread to the client thread's queue, and when it is applied it builds a NEW player in a
     * NEW world. A mod packet that arrives between those two moments is queued behind it. The client
     * handler used to read the player when the packet ARRIVED — on the network thread, while the old
     * player was still the client's — and the packet then ran, after the respawn, against that old
     * player and the world he had left. Nothing in the game holds that window open; a test mixin on
     * the step that queues the respawn ({@code MixinPacketThreadUtilRespawnWindow}) hands a
     * {@code PlayerProbePacket} to the channel's client handler in it, once per arming, and the probe
     * packet records the player it was executed for.</p>
     *
     * <p>What it does not see: the decode on the network thread (the packet is handed to the handler,
     * not sent), and the server's handler, which is the same shape on the other side and needs a
     * server-side respawn to exercise.</p>
     */
    @LegacyWitness(prose = "(kept as prose: BasePacketHandlerClient is nested in BasePacket.java, whose first"
            + " onMessage is the server handler's, so the replay cannot address this one) with"
            + " {@code BasePacketHandlerClient#onMessage} at"
            + " {@code mc.addScheduledTask(() -> message.executeClient(mc.player));} put back to the shape it had"
            + " — the player read into a local on arrival and that local handed to the task — this fails at \"a"
            + " mod packet queued behind a respawn ran for the player the client had when it ARRIVED, in the"
            + " world he was leaving ... expected:playerDim=-1 current=true but was:playerDim=0 current=false\""
            + " (2026-10-03).")
    @Test
    public void aModPacketQueuedBehindARespawnRunsForTheNewPlayer() throws Exception {
        Events client = clientEvents();
        int handle = Integer.parseInt(bot().invokeStaticInt(ARMING, "open").get("returned").getAsString());
        long armed = client.mark();
        Reply moved = Reply.of(arrange("stellurgytest tp " + NETHER).raw());
        requireArranged("the server would not move the player to the nether: " + moved, moved.ok());

        String queued = client.awaitRecordWithFields(armed, "client_respawn_queued",
                "the client never queued the respawn into the nether, so no packet was handed into its"
                        + " window", LINK_TICKS, "toDim", String.valueOf(NETHER));
        requireArranged("the window was not open: when the respawn was queued the client's player was"
                        + " not still in the world he was leaving: " + queued,
                !String.valueOf(NETHER).equals(Events.text(queued, "playerDim")));

        String ran = client.await(armed, "client_mod_packet_ran",
                "the packet handed in behind the respawn never executed", LINK_TICKS);
        String record = Events.lastRecord(ran);
        System.out.println("FIXTURE mod-packet: respawn queued " + queued + "; packet ran " + record);
        // One verdict over both fields: the player it ran for is the client's current one AND lives in
        // the world the respawn produced. Either half failing is the same defect seen from one side.
        assertEquals("a mod packet queued behind a respawn ran for the player the client had when it"
                        + " ARRIVED, in the world he was leaving: " + record,
                "playerDim=" + NETHER + " current=true",
                "playerDim=" + Events.text(record, "playerDim") + " current=" + Events.text(record, "current"));

        JsonObject closed = bot().invokeStaticInt(ARMING, "close", handle);
        requireArranged("the arming was never spent, so the packet above was handed in by something"
                + " else: " + closed, "1".equals(closed.get("returned").getAsString()));
    }

    /**
     * A fresh connection replaces the client's local station radius with the radius received from the
     * server. The non-default server seed makes retaining the local configuration observable. This sees
     * the packet-to-connection handoff, not the appearance of a station monitor or an existing save.
     */
    @dev.stannismod.stellurgy.test.contract.Pins("INV-API-04")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "PacketConfigSync#executeClient",
            at = "dev.stannismod.stellurgy.Stellurgy.proxy.adoptServerConfig(config);", replacedBy = ";",
            fails = "the connection did not adopt the station radius received from the server", on = "2026-11-04")
    @Test
    public void aServerStationRadiusReplacesTheLocalRadiusOnConnection() throws Exception {
        Events connection = clientConnectionEvents();
        long joining = connection.mark();
        bot().reconnect();

        String before = connection.await(joining, "client_config_before_adoption",
                "the fresh login never delivered its server configuration", LINK_TICKS);
        requireArranged("the client must start with its local 1024-block radius: " + before,
                "1024".equals(Events.text(Events.lastRecord(before), "stationRadius")));

        String adopted = connection.await(joining, "client_config_adopted",
                "the received configuration never finished executing on the client", LINK_TICKS);
        String record = Events.lastRecord(adopted);
        requireArranged("the server must send its seeded station radius: " + record,
                String.valueOf(SERVER_STATION_RADIUS_BLOCKS).equals(Events.text(record, "receivedStationRadius")));
        System.out.println("FIXTURE config sync: before=" + Events.lastRecord(before) + "; after=" + record);
        assertEquals("the connection did not adopt the station radius received from the server: " + record,
                Events.text(record, "receivedStationRadius"), Events.text(record, "appliedStationRadius"));
        bot().waitForWorld();
    }

    /**
     * The real client's completed login updates put each prerequisite before its consumers. A station
     * is arranged on the server so the station phase cannot pass vacuously. An overworld update AFTER
     * that station closes the window: Earth also occurs in the regular dimension batch, so its first
     * update cannot close it. Asteroid and known-planet updates are outside this ordering clause.
     * The station keeps its allocated slot for this group's server lifetime; no method assumes an empty
     * station registry. This observes execution order, not the appearance of the resulting sky or GUI.
     */
    @dev.stannismod.stellurgy.test.contract.Pins("INV-EVT-03")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "login order",
            member = "PlanetEventHandler#playerLoggedInEvent",
            at = "if (!event.isLocal()) PacketHandler.sendToDispatcher(new PacketConfigSync(), event.getManager());"
                    + " //Make sure stars are sent next\n"
                    + " for (int i : DimensionManager.getInstance().getStarIds()) {"
                    + " PacketHandler.sendToDispatcher(new PacketStellarInfo(i, DimensionManager.getInstance().getStar(i)),"
                    + " event.getManager()); }",
            replacedBy = "for (int i : DimensionManager.getInstance().getStarIds()) {"
                    + " PacketHandler.sendToDispatcher(new PacketStellarInfo(i, DimensionManager.getInstance().getStar(i)),"
                    + " event.getManager()); } if (!event.isLocal())"
                    + " PacketHandler.sendToDispatcher(new PacketConfigSync(), event.getManager());",
            fails = "login updates must execute in prerequisite order", on = "2026-11-04")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "login order",
            member = "PlanetEventHandler#playerLoggedInEvent",
            at = "PacketHandler.sendToDispatcher(new PacketDimInfo(0, DimensionManager.getInstance().getDimensionProperties(0)),"
                    + " event.getManager());", replacedBy = ";",
            fails = "login updates must execute in prerequisite order", on = "2026-11-04")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "dimensions ready before stations",
            member = "PlanetEventHandler#playerLoggedInEvent",
            at = "PacketHandler.sendToDispatcher(new PacketDimInfo(i, DimensionManager.getInstance().getDimensionProperties(i)),"
                    + " event.getManager());",
            replacedBy = "if (i != 0) PacketHandler.sendToDispatcher(new PacketDimInfo(i,"
                    + " DimensionManager.getInstance().getDimensionProperties(i)), event.getManager());",
            fails = "station update arrived before every server dimension", on = "2026-11-04")
    @Test
    public void loginUpdatesExecuteInPrerequisiteOrderOnTheClient() throws Exception {
        Reply station = arrange("stellurgytest station create 0").requireOk("a station for the login to announce");
        int stationId = station.integer("id");
        java.util.Set<Integer> expectedDimensions = new java.util.TreeSet<>();
        for (int dim : read("stellurgytest dim list").intArray("stellurgyDimensions")) {
            expectedDimensions.add(dim);
        }
        requireArranged("the fixture's Earth must belong to the regular dimension batch", expectedDimensions.contains(0));
        Events connection = clientConnectionEvents();
        long leaving = connection.mark();
        bot().disconnect();
        connection.await(leaving, "client_dimensions_unregistered",
                "the old connection must release its dimension registry before the new login", LINK_TICKS);

        long joining = connection.mark();
        bot().connect();
        String announced = connection.awaitRecordWithFields(joining, "client_login_packet",
                "login updates must execute in prerequisite order: this station's update never completed",
                LINK_TICKS, "packet", "stations", "id", String.valueOf(stationId));
        long stationSequence = Long.parseLong(Events.text(announced, "seq"));
        connection.awaitRecordWithFields(stationSequence + 1, "client_login_packet",
                "login updates must execute in prerequisite order: the final overworld update never completed",
                LINK_TICKS, "packet", "dimensions", "id", "0");
        String received = connection.since(joining);
        java.util.List<String> phases = new java.util.ArrayList<>();
        java.util.Set<Integer> dimensionsBeforeStation = new java.util.TreeSet<>();
        for (String record : Events.records(received)) {
            String phase;
            if ("client_config_adopted".equals(Events.text(record, "type"))) {
                phase = "configuration";
            } else if ("client_login_packet".equals(Events.text(record, "type"))) {
                phase = Events.text(record, "packet");
                if ("dimensions".equals(phase)) {
                    long sequence = Long.parseLong(Events.text(record, "seq"));
                    if (sequence < stationSequence) {
                        dimensionsBeforeStation.add(Integer.parseInt(Events.text(record, "id")));
                    } else if ("0".equals(Events.text(record, "id"))) {
                        phase = "overworld";
                    }
                }
                if ("stations".equals(phase) && !String.valueOf(stationId).equals(Events.text(record, "id"))) {
                    continue;
                }
            } else {
                continue;
            }
            if (phases.isEmpty() || !phase.equals(phases.get(phases.size() - 1))) {
                phases.add(phase);
            }
        }
        System.out.println("FIXTURE login station=" + stationId + "; client phases=" + phases
                + "; server dimensions=" + expectedDimensions + "; dimensions before station=" + dimensionsBeforeStation);
        assertEquals("login updates must execute in prerequisite order: " + received,
                java.util.Arrays.asList("configuration", "stars", "dimensions", "stations", "overworld"), phases);
        assertEquals("station update arrived before every server dimension: " + received,
                expectedDimensions, dimensionsBeforeStation);
        bot().waitForWorld();
    }
}
