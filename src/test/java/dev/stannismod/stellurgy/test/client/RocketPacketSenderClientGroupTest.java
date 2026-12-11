package dev.stannismod.stellurgy.test.client;

import dev.stannismod.stellurgy.entity.EntityRocket;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.Plot;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.RocketInfo;
import dev.stannismod.stellurgy.test.ScenarioRockets;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.After;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Which rocket packets the server takes from a player's client: what a rocket accepts from a player
 * the server is showing it to, beyond the channel's own checks.
 *
 * <p>NEW-GROUP: a craft's own rule for client packets — which of a rocket's packet ids a client may send
 * at all, and which only from a passenger or from within the range its screen stays open at; the same
 * rule reached from a rocket subclass's own packet; and a hovercraft's, whose keys are its driver's. No
 * client group holds it: every other craft class drives a craft through its keys and screens and
 * observes the flight, never a packet the craft must refuse.</p>
 *
 * <p><b>Why the client tier, and how a packet is sent.</b> A rocket takes an entity packet only from a
 * player the server's entity tracker is showing it to — the one way a client learns an entity's id —
 * and only a connected player is ever tracked; the headless test player of the server tier never is.
 * The packet itself cannot come from this client: each scenario is a packet our own client never
 * writes. So {@code stellurgytest packet entity} hands the bytes to the packet class as the connected
 * player's, encoded by the rocket's own writer with the client's choice of compound laid in, and runs
 * it for him on the server thread — the whole server half of the channel. Netty's framing and FML's
 * dispatch by discriminator are not exercised. Delivery is synchronous, so nothing here waits on it.</p>
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class RocketPacketSenderClientGroupTest extends AbstractSharedClientTest {

    /** The overworld, where every plot of this class lies. */
    private static final int OVERWORLD = 0;

    /**
     * Plots wide enough for a sender to stand 50 blocks from a rocket on both axes and still be on
     * this scenario's own ground: the default 64 is not.
     */
    private static final int PLOT_SIZE = 96;

    /** The full rocket of {@code stellurgytest fixture rocket}: engines, tanks, guidance and a seat. */
    private static final String ROCKET = "simple";
    /**
     * The fixture's working volume: its structure tower stands one block west of the pad and its
     * builder one block north, and the tower reaches six blocks above the pad (the fixture's own
     * {@code towerTop}), so seven up covers everything it lays.
     */
    private static final int FIXTURE_HALO = 1;
    private static final int FIXTURE_HEIGHT = 7;

    /**
     * {@code EntityRocket#CONTAINER_RANGE}: how far from the rocket its screen stays open, and so how
     * far a screen's packet is taken from.
     */
    private static final double SCREEN_RANGE = 64;
    /**
     * How far, on each horizontal axis, the server shows an entity to a player in this harness: the
     * rocket registers a tracking range of 64, and vanilla caps it at the server's view distance less a
     * chunk — {@code view-distance=4} in the harness's {@code server.properties}, so 4 * 16 - 16 = 48.
     */
    private static final double SHOWN_WITHIN = 48;
    /**
     * Where the far sender stands, on both axes, from the pad's corner: 50. The rocket stands about
     * three and a half blocks in from that corner, which puts him about 46.5 from it on each axis —
     * inside {@link #SHOWN_WITHIN} — and about 66 in a straight line — beyond {@link #SCREEN_RANGE}.
     * The scenario measures both rather than trusting this sum.
     */
    private static final int FAR_OFFSET = 50;

    /**
     * The unmanned-vehicle fixture ({@code stellurgytest fixture uv-rocket}): its builder stands at the
     * centre of a row five wide and its tower rises six above the builder, so with the builder one block
     * above the site and two blocks in, it fills the site's footprint and seven blocks up.
     */
    private static final int UV_BUILDER_IN = 2;
    private static final int UV_HEIGHT = 7;
    /**
     * Where the far sender stands from the deployed rocket, on both axes: 46 — inside {@link #SHOWN_WITHIN}
     * on each axis, and about 65 in a straight line, beyond {@link #SCREEN_RANGE}. Measured, not trusted.
     */
    private static final int DEPLOYED_FAR = 46;
    /** Where the near sender stands from the deployed rocket, along Z: well inside {@link #SCREEN_RANGE}. */
    private static final int DEPLOYED_NEAR = 8;
    /** The gas a client asks a deployed rocket to harvest: any index; the rocket wraps it into its list. */
    private static final int SOME_GAS = 1;

    /** The hovercraft's entity name, as its registration lowercases it. */
    private static final String HOVERCRAFT = "stellurgy:stellurgyhovercraft";

    @Override
    protected String subsystem() {
        return "mod-network";
    }

    @Override
    protected Plot.Lane lane() {
        return new Plot.Lane(Plot.Lane.DEFAULT.originX, Plot.Lane.DEFAULT.originZ, PLOT_SIZE, PLOT_SIZE);
    }

    /** Every rocket a scenario of this class assembles, by its own {@code rocket_born} record. */
    private final ScenarioRockets rockets = ScenarioRockets.of(commands(), evictionReports());

    /** A real monitoring-screen click must reach prepareLaunch on the linked carrier. */
    @Test
    @Pins({"MECH-INFRA-01", "INV-RKT-16"})
    @dev.stannismod.stellurgy.test.contract.Wait(shape = dev.stannismod.stellurgy.test.contract.Wait.Shape.STIMULUS,
            at = "bot().waitWorldTicks(2);",
            why = "let the commanded head turn reach a rendered frame before confirming the crosshair pick")
    @dev.stannismod.stellurgy.test.contract.Wait(shape = dev.stannismod.stellurgy.test.contract.Wait.Shape.STIMULUS,
            at = "bot().waitWorldTicks(3);",
            why = "hold sneak while the head turn reaches rendering, then perform the real use-key gesture")
    @RedWitness(verdict = "launch handoff", member = "TileRocketMonitoringStation#useNetworkData", at = "linkedRocket.prepareLaunch();",
            replacedBy = "", fails = "the actual launch button primes its linked carrier", on = "2026-11-25")
    @RedWitness(verdict = "ordinary modified input", member = "StellurgyKeyConflictContext#conflicts",
            at = "return this == other || other == KeyConflictContext.IN_GAME;", replacedBy = "return this == other;",
            fails = "the monitor's position is bound into the linker", on = "2026-11-25")
    public void theMonitoringScreenLaunchButtonPrimesItsLinkedRocket() throws Exception {
        scenario().arranging("a tracked carrier and its nearby linked monitoring station");
        FixtureSite location = site();
        int rocket = rockets.assembleAt(location, c -> act(c).raw(), ROCKET, FIXTURE_HALO, FIXTURE_HEIGHT,
                "the carrier whose monitoring screen is exercised");
        int x = location.x + 3, y = location.y + 1, z = location.z + 8;
        String monitor = OVERWORLD + " " + x + " " + y + " " + z;
        arrange("stellurgytest place " + monitor + " stellurgy:monitoringStation").requireOk();
        standBesideThePad(location);
        requireShownTheRocket(rocket);
        Events screen = clientEvents();
        emptyTheHandOnClient("an empty hand before arranging the linker's stock");
        long given = screen.mark();
        arrange("replaceitem entity ForgeTestClient slot.hotbar.0 libvulpes:linker 1");
        screen.awaitField(given, "client_slot_set", "item", "libvulpes:linker",
                "the linker reaches the player's real hand", 100);
        bot().selectHotbar(0);
        bot().input().holdKey(42);
        try {
            bot().setLook(0, (float) Math.toDegrees(Math.atan2(1.12d, 2d)));
            bot().waitWorldTicks(3);
            System.out.println("MONITOR_BLOCK_PICK " + bot().reportMouseOver());
            bot().input().setKey(-99, true);
            bot().input().setKey(-99, false);
        } finally { bot().input().releaseKey(42); }
        System.out.println("MONITOR_BOUND_ITEMS " + bot().reportPlayerItems());
        System.out.println("MONITOR_BIND_CHAT " + bot().reportChat(10));
        assertTrue("the monitor's position is bound into the linker", bot().reportPlayerItems().toString().contains("MasterPos"));
        bot().setLook(180, 0);
        bot().waitWorldTicks(2);
        com.google.gson.JsonObject hit = bot().reportMouseOver();
        System.out.println("MONITOR_CARRIER_PICK " + hit);
        assertEquals("the linker use targets the real carrier", rocket, hit.get("entityId").getAsInt());
        bot().input().setKey(-99, true);
        bot().input().setKey(-99, false);
        System.out.println("MONITOR_LINK_CHAT " + bot().reportChat(10));
        System.out.println("MONITOR_LINK_STATE " + read("stellurgytest infra monitor-info " + monitor).raw());
        assertEquals("the monitor is linked before its launch button is pressed", rocket,
                read("stellurgytest infra monitor-info " + monitor).integer("linkedEntityId"));
        emptyTheHandOnClient("an empty hand to open the linked monitoring screen");
        long opened = screen.mark();
        bot().interactBlock(x, y, z);
        screen.awaitMatching(opened, "client_gui_opened", r -> Events.anyRecordHas(r, "gui", "GuiModular"),
                "monitor screen", "the player's monitoring screen opens", 100);
        System.out.println("MONITOR_LAUNCH_BUTTONS " + bot().reportButtons());
        Events launch = serverEvents();
        long mark = launch.mark();
        scenario().measuring("the client clicks the monitoring screen's launch control");
        MonitoringStationScreen.pressLaunch(bot().input(), bot());
        scenario().asserting("the linked rocket receives the real prepareLaunch call");
        launch.awaitMatching(mark, "rocket_ff_traced", r -> {
            for (String record : Events.records(r)) {
                if (Events.number(record, "e") == rocket && Events.text(record, "msg").startsWith("prepareLaunch")) return true;
            }
            return false;
        }, "launch request", "the actual launch button primes its linked carrier", 100);
        System.out.println("MONITOR_AFTER_LAUNCH " + read("stellurgytest rocket info " + rocket).raw());
    }

    /** A scenario's rockets go when it ends, by the ids it was handed; one it dismantled is already gone. */
    @After
    public void disposeOfTheRockets() throws Exception {
        rockets.disposeStanding();
    }

    /**
     * A hovercraft left standing by a previous scenario moves; each scenario starts with none. It goes by
     * vanilla's own command, whose reply is text and is not read: a scenario that made none has none to
     * remove.
     */
    @Override
    protected void resetFamilyStateBeforeTeleport() throws Exception {
        arrange("kill @e[type=" + HOVERCRAFT + "]");
    }

    /**
     * A rocket takes its state and its blocks from the server only: a client's packet carrying them is
     * refused, even from a player the rocket takes other packets from.
     *
     * <p>Contract: fails if {@code EntityRocket#acceptsFromClient} stops refusing
     * {@code RECIEVENBT} from a client — the packet that rewrites a rocket's orbit, fuel, destination
     * and blocks.</p>
     */
    @RedWitness(member = "EntityRocket#acceptsFromClient", at = "default: return false;",
            replacedBy = "default: return true;", fails = "a client's packet carrying a rocket's state set it in orbit",
            on = "2026-10-07")
    @Pins("INV-RKT-16")
    @Test
    public void aRocketTakesItsStateOnlyFromTheServer() throws Exception {
        FixtureSite site = site();
        int id = rockets.assembleAt(site, c -> act(c).raw(), ROCKET, FIXTURE_HALO, FIXTURE_HEIGHT,
                "the rocket is built in this volume");
        String uuid = rocketInfo(id).requireUuid();
        standBesideThePad(site);
        scenario().requireArranged("the rocket must not start in orbit, or a refused write of"
                + " orbit=true could not be told from one that went through",
                !rocketInfo(id).inOrbit);
        requireShownTheRocket(id);

        Reply sent = sendToRocket(id, EntityRocket.PacketType.RECIEVENBT, "bool:orbit=true");
        scenario().requireArranged("the rocket's own writer must have encoded the packet, so its blocks"
                + " ride along as a real one's would: " + sent, "entity".equals(sent.text("encodedBy")));
        assertFalse("a client's packet carrying a rocket's state set it in orbit: the state of a rocket is"
                + " the server's to send, never a client's",
                rocketInfo(id).inOrbit);

        sendToRocket(id, EntityRocket.PacketType.DECONSTRUCT);
        assertTrue("the same player, beside the rocket, must be believed when he dismantles it — or the"
                + " refusal above says nothing about the packet: " + findByUuid(uuid),
                dismantled(uuid));
    }

    /**
     * A packet of the rocket's screen is taken from a player within the range the screen stays open
     * at, and not from one beyond it — even while the server is showing him the rocket.
     *
     * <p>Contract: fails if {@code EntityRocket#acceptsFromClient} stops refusing a screen packet
     * ({@code DECONSTRUCT}) from a player who neither rides the rocket nor stands within its screen's
     * range.</p>
     */
    @RedWitness(member = "EntityRocket#acceptsFromClient", at = "case DECONSTRUCT:",
            replacedBy = "case DECONSTRUCT: return true;",
            fails = "a dismantle sent from beyond the rocket's screen range took the rocket apart", on = "2026-10-07")
    @Pins("INV-RKT-16")
    @Test
    public void aRocketScreenPacketFromBeyondItsScreenRangeIsRefused() throws Exception {
        FixtureSite site = site();
        int fx = site.x + FAR_OFFSET, fz = site.z + FAR_OFFSET;
        layFloor(fx, fz, fx, fz);
        // He stands far BEFORE the rocket exists: an entity is shown to every player in range at the
        // moment it is tracked, so he is shown it from its first tick.
        standOnFloorTheClientHolds(fx + 0.5, site.y + 1, fz + 0.5, 0, 0,
                "the sender stands where the rocket will be shown to him but its screen out of reach");
        int id = rockets.assembleAt(site, c -> act(c).raw(), ROCKET, FIXTURE_HALO, FIXTURE_HEIGHT,
                "the rocket is built in this volume");
        RocketInfo rocket = rocketInfo(id);
        String uuid = rocket.requireUuid();
        Reply sender = read("stellurgytest packet sender");
        double dx = Math.abs(sender.number("x") - rocket.posX);
        double dz = Math.abs(sender.number("z") - rocket.posZ);
        scenario().requireArranged("the sender must stand beyond the rocket's screen range (" + SCREEN_RANGE
                        + ") and within the distance it is shown at (" + SHOWN_WITHIN + " per axis):"
                        + " dx=" + dx + " dz=" + dz + " " + sender,
                Math.sqrt(dx * dx + dz * dz) > SCREEN_RANGE && Math.max(dx, dz) <= SHOWN_WITHIN);
        requireShownTheRocket(id);

        sendToRocket(id, EntityRocket.PacketType.DECONSTRUCT);
        Reply after = findByUuid(uuid);
        assertTrue("a dismantle sent from beyond the rocket's screen range took the rocket apart: " + after,
                after.ok() && !after.bool("isDead"));

        standBesideThePad(site);
        sendToRocket(id, EntityRocket.PacketType.DECONSTRUCT);
        assertTrue("the same player, beside the rocket, must be believed when he dismantles it — or the"
                + " refusal above says nothing about the range: " + findByUuid(uuid), dismantled(uuid));
    }

    /**
     * A station-deployed rocket's gas selection, which only its screen sends, is decided by the rocket's
     * own client rule: refused from a player who neither rides it nor stands within its screen's range,
     * taken from one who does.
     *
     * <p>Contract: fails if {@code EntityStationDeployedRocket} handles {@code MENU_CHANGE} on a path that
     * does not ask {@code EntityRocket#acceptsFromClient}, or if that rule takes it from beyond the
     * screen's range.</p>
     * <p>Why the verdict, not the gas, is read: a deployed rocket changes its gas only above a gas giant,
     * and the harness's universe has none, so the gas this rocket would harvest reads the same whether a
     * selection was taken or refused. The verdict is recorded where the rocket gives it
     * ({@code rocket_client_gate}).</p>
     */
    @RedWitness(verdict = "a gas selection from a player beyond the screen's range must be weighed",
            member = "EntityRocket#useNetworkData", at = "if (!world.isRemote && !acceptsFromClient(player, id))",
            replacedBy = "if (!world.isRemote && id != PacketType.MENU_CHANGE.ordinal()"
                    + " && !acceptsFromClient(player, id))",
            fails = "a gas selection from a player beyond the screen's range must be weighed", on = "2026-10-07")
    @RedWitness(verdict = "a gas selection from beside the rocket must be weighed once and taken",
            member = "EntityRocket#acceptsFromClient", at = "case MENU_CHANGE:", replacedBy = "",
            fails = "a gas selection from beside the rocket must be weighed once and taken", on = "2026-10-07")
    @Pins("INV-RKT-16")
    @Test
    public void aDeployedRocketsGasSelectionIsWeighedByTheRocketsRule() throws Exception {
        FixtureSite site = site();
        site.makeRoom(c -> arrange(c).raw(), 0, UV_HEIGHT, "the unmanned-vehicle assembler and its rocket stand here");
        Reply fixture = arrange("stellurgytest fixture uv-rocket " + OVERWORLD + " "
                + (site.x + UV_BUILDER_IN) + " " + (site.y + 1) + " " + site.z);
        scenario().requireArranged("the unmanned-vehicle fixture must be laid: " + fixture,
                fixture.ok() && fixture.has("builderPos"));
        int id = rockets.assembleBuilt(site, c -> act(c).raw(), fixture.requireBlockPos("builderPos"));
        RocketInfo rocket = rocketInfo(id);

        int fx = (int) Math.floor(rocket.posX) + DEPLOYED_FAR, fz = (int) Math.floor(rocket.posZ) + DEPLOYED_FAR;
        layFloor(fx, fz, fx, fz);
        standOnFloorTheClientHolds(fx + 0.5, site.y + 1, fz + 0.5, 0, 0,
                "the sender stands where the rocket is shown to him but its screen out of reach");
        Reply far = read("stellurgytest packet sender");
        double dx = Math.abs(far.number("x") - rocket.posX), dy = far.number("y") - rocket.posY;
        double dz = Math.abs(far.number("z") - rocket.posZ);
        scenario().requireArranged("the sender must stand beyond the rocket's screen range (" + SCREEN_RANGE
                        + ") and within the distance it is shown at (" + SHOWN_WITHIN + " per axis):"
                        + " dx=" + dx + " dy=" + dy + " dz=" + dz + " " + far,
                Math.sqrt(dx * dx + dy * dy + dz * dz) > SCREEN_RANGE && Math.max(dx, dz) <= SHOWN_WITHIN);
        requireShownTheRocket(id);
        String sender = String.valueOf(far.integer("entityId"));

        long mark = serverEvents().markInstrumented();
        sendRaw(id, EntityRocket.PacketType.REQUESTNBT.ordinal());
        sendRaw(id, EntityRocket.PacketType.MENU_CHANGE.ordinal(), "short:" + SOME_GAS);
        String gate = serverEvents().since(mark, "rocket_client_gate");
        Events.assertInstrumentRan(gate, "rocket_client_gate", "which client packets the rocket weighed");
        scenario().requireArranged("the rocket's own rule must have weighed the request for its data, which"
                + " every player it is shown to may send — or the gate's silence below means nothing: " + gate,
                !Events.recordsWhereAll(gate, "e", String.valueOf(id),
                        "id", String.valueOf(EntityRocket.PacketType.REQUESTNBT.ordinal())).isEmpty());
        assertEquals("a gas selection from a player beyond the screen's range must be weighed by the rocket's"
                        + " client rule, once, and refused (no verdict at all: nobody weighed it): " + gate,
                Collections.singletonList("false"), gasSelectionVerdicts(gate, id, sender));

        int nz = (int) Math.floor(rocket.posZ) + DEPLOYED_NEAR, nx = (int) Math.floor(rocket.posX);
        layFloor(nx, nz, nx, nz);
        standOnFloorTheClientHolds(nx + 0.5, site.y + 1, nz + 0.5, 0, 0, "the sender stands beside the rocket");
        long nearMark = serverEvents().markInstrumented();
        sendRaw(id, EntityRocket.PacketType.MENU_CHANGE.ordinal(), "short:" + SOME_GAS);
        String nearGate = serverEvents().since(nearMark, "rocket_client_gate");
        assertEquals("a gas selection from beside the rocket must be weighed once and taken — or the refusal"
                        + " above says nothing about the range: " + nearGate,
                Collections.singletonList("true"), gasSelectionVerdicts(nearGate, id, sender));
    }

    /** The rocket's verdicts, in order, on gas selections {@code sender} sent rocket {@code id}. */
    private static List<String> gasSelectionVerdicts(String gate, int id, String sender) {
        List<String> verdicts = new ArrayList<>();
        for (String record : Events.recordsWhereAll(gate, "e", String.valueOf(id),
                "id", String.valueOf(EntityRocket.PacketType.MENU_CHANGE.ordinal()), "sender", sender)) {
            verdicts.add(Events.text(record, "accepted"));
        }
        return verdicts;
    }

    /**
     * A hovercraft's climb and descent keys are taken from its driver only: a player beside it, whom the
     * server shows it to, does not steer it.
     *
     * <p>Contract: fails if {@code EntityHoverCraft#useNetworkData} applies {@code TURNUPDATE} from a sender
     * who is not the craft's controlling passenger.</p>
     */
    @Pins("INV-RKT-25")
    @RedWitness(verdict = "a climb key from a player who is not driving the hovercraft reached it",
            member = "EntityHoverCraft#useNetworkData",
            at = "if (!world.isRemote && (player == null || getControllingPassenger() != player))",
            replacedBy = "if (Boolean.FALSE)",
            fails = "a climb key from a player who is not driving the hovercraft reached it", on = "2026-10-07")
    @RedWitness(verdict = "a climb key from the hovercraft's driver must be taken",
            member = "EntityHoverCraft#useNetworkData",
            at = "if (!world.isRemote && (player == null || getControllingPassenger() != player))",
            replacedBy = "if (!world.isRemote)",
            fails = "a climb key from the hovercraft's driver must be taken", on = "2026-10-07")
    @Test
    public void aHovercraftTakesItsClimbKeyOnlyFromItsDriver() throws Exception {
        FixtureSite site = site();
        site.makeRoom(c -> arrange(c).raw(), 0, 2, "the hovercraft and the player beside it stand here");
        layFloor(site.x, site.z, site.x + 5, site.z + 2);
        Reply spawned = arrange("stellurgytest entity spawn " + OVERWORLD + " " + (site.x + 1.5) + " "
                + (site.y + 1) + " " + (site.z + 1.5) + " " + HOVERCRAFT);
        scenario().requireArranged("the hovercraft must be spawned: " + spawned,
                spawned.ok() && spawned.bool("spawned"));
        int id = spawned.integer("entityId");
        standOnFloorTheClientHolds(site.x + 4.5, site.y + 1, site.z + 1.5, 0, 0,
                "the sender stands beside the hovercraft, not riding it");
        Reply sees = read("stellurgytest packet sees " + id);
        scenario().requireArranged("the server must be showing the hovercraft to the sender, and he must not"
                + " ride it: " + sees, sees.ok() && sees.bool("tracked") && !sees.bool("riding"));
        scenario().requireArranged("the hovercraft must start with its climb key up, or a refused press could"
                + " not be told from a taken one", climbKeyDown(id) == 0d);

        sendRaw(id, EntityRocket.PacketType.TURNUPDATE.ordinal(), "bool:true", "bool:false");
        assertEquals("a climb key from a player who is not driving the hovercraft reached it",
                0d, climbKeyDown(id), 0d);

        Reply mounted = arrange("stellurgytest player mount-entity " + id);
        scenario().requireArranged("the sender must be put in the driver's seat: " + mounted,
                mounted.ok() && mounted.integer("ridingEntityId") == id);
        sendRaw(id, EntityRocket.PacketType.TURNUPDATE.ordinal(), "bool:true", "bool:false");
        assertEquals("a climb key from the hovercraft's driver must be taken — or the refusal above says"
                + " nothing about who drives", 1d, climbKeyDown(id), 0d);
        sendRaw(id, EntityRocket.PacketType.TURNUPDATE.ordinal(), "bool:false", "bool:false");
        arrange("stellurgytest player dismount");
    }

    // ---- instruments --------------------------------------------------------------------------

    /**
     * One entity packet from the connected player whose payload is exactly {@code words}, with no
     * compound; refuses unless it was delivered.
     */
    private void sendRaw(int id, int packetId, String... words) throws Exception {
        StringBuilder command = new StringBuilder("stellurgytest client entity " + OVERWORLD + " " + id + " "
                + packetId);
        for (String word : words) {
            command.append(' ').append(word);
        }
        Reply sent = act(command.toString());
        scenario().requireArranged("the packet must have been delivered: " + sent, sent.ok());
    }

    /** The hovercraft's climb key as its own writer reports it to a client: 1 down, 0 up. */
    private double climbKeyDown(int id) throws Exception {
        Reply state = read("stellurgytest client entity-state " + OVERWORLD + " " + id + " "
                + EntityRocket.PacketType.TURNUPDATE.ordinal());
        scenario().requireArranged("the hovercraft's key state must be readable: " + state, state.ok());
        return Reply.of(state.object("read")).number("up");
    }

    /**
     * Lay a stone floor at the open-air band over the box {@code (x1, z1)..(x2, z2)}, and refuse unless
     * every cell went into air.
     */
    private void layFloor(int x1, int z1, int x2, int z2) throws Exception {
        int y = site().y;
        Reply laid = arrange("stellurgytest fill " + OVERWORLD + " " + x1 + " " + y + " " + z1
                + " " + x2 + " " + y + " " + z2 + " minecraft:stone");
        int cells = (x2 - x1 + 1) * (z2 - z1 + 1);
        scenario().requireArranged("the floor must be laid into air, all " + cells + " cells: " + laid,
                laid.ok() && laid.integer("placed") == cells);
    }

    /**
     * Stand the player on a floor just south of the pad, a few blocks from the rocket: clear of the
     * pad's six-block square, which the rocket stands on.
     */
    private void standBesideThePad(FixtureSite site) throws Exception {
        int z = site.z + 6;
        layFloor(site.x + 2, z, site.x + 4, z + 1);
        standOnFloorTheClientHolds(site.x + 3.5, site.y + 1, z + 0.5, 0, 0,
                "the sender stands beside the rocket");
    }

    /** Refuse unless the server's tracker is showing the rocket to the sender. */
    private void requireShownTheRocket(int id) throws Exception {
        Reply sees = read("stellurgytest packet sees " + id);
        scenario().requireArranged("the server must be showing the rocket to the sender, or the rocket"
                + " never weighs his packet at all: " + sees, sees.ok() && sees.bool("tracked"));
    }

    /**
     * One rocket packet from the connected player, delivered; refuses unless it was. The packet id is
     * the type's ordinal, which is what the rocket's packets carry on the wire.
     */
    private Reply sendToRocket(int id, EntityRocket.PacketType type, String... compound) throws Exception {
        StringBuilder command = new StringBuilder("stellurgytest packet entity " + OVERWORLD + " " + id + " "
                + type.ordinal());
        for (String entry : compound) {
            command.append(' ').append(entry);
        }
        Reply sent = act(command.toString());
        scenario().requireArranged("the packet must have been delivered: " + sent, sent.ok());
        return sent;
    }

    private Reply findByUuid(String uuid) throws Exception {
        return read("stellurgytest rocket find-by-uuid " + uuid);
    }

    private RocketInfo rocketInfo(int id) throws Exception {
        return RocketInfo.byId(c -> read(c).raw(), id);
    }

    /**
     * Whether the rocket is gone: either still held by its world but dead (it is removed on the next
     * world tick) or already removed.
     */
    private boolean dismantled(String uuid) throws Exception {
        Reply found = findByUuid(uuid);
        return found.refusedWith("rocket not found by uuid") || (found.ok() && found.bool("isDead"));
    }
}
