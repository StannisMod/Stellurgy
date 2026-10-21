package dev.stannismod.stellurgy.test.client;

import com.github.stannismod.forge.testing.junit.AbstractOwnBootClientTest;
import dev.stannismod.stellurgy.test.CraftGravityDevice;
import dev.stannismod.stellurgy.test.Disposal;
import dev.stannismod.stellurgy.test.EvictionReports;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.PilotSeat;
import dev.stannismod.stellurgy.test.PlayerState;
import dev.stannismod.stellurgy.test.Plot;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.RocketFixture;
import dev.stannismod.stellurgy.test.ShipBirth;
import dev.stannismod.stellurgy.test.ShipInfo;
import dev.stannismod.stellurgy.test.contract.OwnBoot;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Wait;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertTrue;

/**
 * <b>Whether a craft's deck holds the player this client plays is decided by the craft's field, on his own
 * client.</b> His update aboard is run by his client, so the client asks the hold's predicate (C8 CREW-C17)
 * of ITS copy of the world's gravity sources — placed there by the gravity block's own client-side update
 * from the state the server sent it — and of ITS copy of {@code shipGravityByDefault}, received at login.
 *
 * <p>On a boot of its own because the config is a start value for the client: it is sent once, at login
 * ({@code PacketConfigSync}), and a runtime {@code stellurgytest config set} changes the server's copy alone.
 * The shared clients start with built-in ship gravity on, under which the predicate is true before anything
 * this class could see; this class runs the game as it ships, with it off.</p>
 *
 * <p>Mechanics test: a probe arranges (the craft, the player put over its deck, the device built and broken);
 * what is asserted is the client's own deck decision, read off his client's log. Does not see: the input
 * pipeline beyond the sneak that dismounts him, a field covering part of a deck.</p>
 */
@OwnBoot(reason = OwnBoot.Reason.STARTUP_FILE)
public class ACraftsFieldHoldsItsCrewOnTheClientTest extends AbstractOwnBootClientTest {

    private final EvictionReports evictions = new EvictionReports();

    private static final int OVERWORLD = 0;

    /**
     * Deadline for a link — a placement reaching the client, a block update reaching it, a hold taken or let
     * go on the tick after. A few ticks when healthy; a deadline far past that, never an estimate of it.
     */
    private static final int LINK_TICKS = 200;

    /** Room around the fixture's pad, and the air over it: the hull, its deck and the drop above. */
    private static final int HALO = 2;
    private static final int HEIGHT = 24;

    /**
     * The stretch from his arrival over a deviceless craft, with the client's deck asked about him every tick
     * of it ({@code deck_capture_events} at the admission): a one-block fall (about eight ticks), then his
     * standing probe finds the deck the first tick he stands on it; forty ticks is that, several times.
     */
    private static final int UNHELD_WINDOW_TICKS = 40;

    /** The device's pull into the deck, in hundredths of a g: any field acts; this one adds nothing along it. */
    private static final int DEVICE_HUNDREDTHS = 10;

    /** Vanilla's default sneak binding, left shift: a rider pressing it dismounts. */
    private static final int SNEAK_KEY = 42;

    /** How long sneak is held to dismount, in client ticks: vanilla dismounts on the first tick it reads it. */
    private static final int SNEAK_TICKS = 5;

    /** How far over the deck the player is put, in blocks: he falls onto it under the world's gravity. */
    private static final double DROP_ABOVE = 1.0;

    @RedWitness(verdict = "no deck takes him", member = "DeckBoarding#craftFieldReaches",
            at = "return local != null && dev.stannismod.stellurgy.gravity.GravityResolution.craftFieldCovers(",
            replacedBy = "return true || dev.stannismod.stellurgy.gravity.GravityResolution.craftFieldCovers(",
            fails = "with no ship gravity, a craft with no gravity device must not hold the player on his client",
            on = "2026-10-21")
    @RedWitness(verdict = "the dismount's deck point is refused", member = "DeckFrameTick#holdSeeded",
            at = "|| !DeckBoarding.craftFieldReaches(entity, shipId, new double[]{subX, subY, subZ})) {",
            replacedBy = ") {",
            fails = "with no ship gravity, a craft with no gravity device must refuse the deck point",
            on = "2026-10-21")
    @RedWitness(verdict = "the device's field takes him", member = "GravityResolution#craftFieldCovers",
            at = "&& entry.getValue().coverage(subspacePoint) > 0", replacedBy = "&& false",
            fails = "a gravity device on the craft must make its deck hold the player on his client",
            on = "2026-10-21")
    @RedWitness(verdict = "the broken device lets him go", member = "DeckFrameTick#runInDeckFrame",
            at = "if (!DeckBoarding.craftFieldReaches(entity, shipId, local)) {", replacedBy = "if (false) {",
            fails = "a craft whose gravity device is broken must let the player go on his client",
            on = "2026-10-21")
    @Pins("CREW-C17")
    @Test
    @Wait(shape = Wait.Shape.STIMULUS, at = "bot().waitWorldTicks(SNEAK_TICKS);",
            why = "how long sneak is held is the stimulus; what it caused is linked on after it is released")
    @Wait(shape = Wait.Shape.WINDOW, at = "step.ticks(UNHELD_WINDOW_TICKS);",
            why = "no deck taking him is a state over a stretch; the client's admission is asked every tick of it"
                    + " and a capture would publish `deck_entered`, read over all of it")
    public void theClientsDeckHoldsThePlayerOnlyWhereTheCraftsFieldReachesHim() throws Exception {
        Events.Step step = GameTicks.serverAndClient(serverClient(), GameTicks.server(), bot()::waitWorldTicks);
        Events server = new Events(c -> read(c).raw(), step, evictions);
        Events client = ClientEvents.of(bot(), step, evictions);

        requireArranged("the game must run as it ships, with no built-in ship gravity",
                "false".equals(read("stellurgytest config get shipGravityByDefault").text("value")));
        String player = PlayerState.botName(c -> read(c).raw());

        FixtureSite site = Plot.forScenario(0, getClass().getSimpleName(), OVERWORLD, Plot.Lane.DEFAULT).site();
        int[] builder = RocketFixture.placeAt(site, c -> arrange(c).raw(), "with-pilot-deck", HALO, HEIGHT,
                "the craft whose deck the player falls onto");
        long pressMark = server.mark();
        String press = act("stellurgytest rocket assemble " + OVERWORLD + " " + builder[0] + " " + builder[1] + " "
                + builder[2]).raw();
        ShipBirth birth = ShipBirth.ofPress(server, pressMark, OVERWORLD, builder, press, LINK_TICKS,
                "the craft whose deck the player falls onto");
        String ship = birth.awaitUsable(c -> read(c).raw(), server, LINK_TICKS);
        try {
            PilotSeat seat = PilotSeat.byId(c -> read(c).raw(), OVERWORLD, ship)
                    .requireFound("the seat locates the deck in the craft's subspace");
            // One cell off the seat along +X: the seat's own column holds the seat block.
            Reply over = read("stellurgytest vs to-world " + OVERWORLD + " id " + ship + " " + (seat.seatX + 1.5)
                    + " " + (seat.seatY + DROP_ABOVE) + " " + (seat.seatZ + 0.5)).requireOk("map the drop point");
            double wx = over.number("worldX"), wy = over.number("worldY"), wz = over.number("worldZ");

            // -- no device: he stands on the craft, and his client's deck does not take him
            long placed = client.mark();
            // A vanilla command answers text; its arrival is the client's placement record awaited next.
            arrange("tp " + player + " " + wx + " " + wy + " " + wz + " 0 0");
            String arrival = ClientEvents.awaitPlacedNear(client, placed, wx, wz,
                    "the player must arrive over the deck on his client", LINK_TICKS);
            long arrived = (long) Events.number(Events.lastRecord(arrival), "seq");
            step.ticks(UNHELD_WINDOW_TICKS);
            String unheld = client.since(arrived + 1);
            Events.assertInstrumentRan(unheld, "deck_capture_events",
                    "that no deck took him is read from a log the client's admission writes to every tick");
            java.util.List<String> taken = Events.recordsWhereAll(unheld, "type", "deck_entered", "who", player);
            assertTrue("with no ship gravity, a craft with no gravity device must not hold the player on his client: "
                    + taken, taken.isEmpty());
            // Read after the verdict: had a deck taken him, the substrate would never have touched him.
            requireArranged("the player must have landed on the craft in the window (the physics substrate collides"
                    + " him with it), or no deck was asked about a body standing on it: " + Events.typesOf(unheld),
                    !Events.recordsWhereAll(unheld, "type", "entity_touched_ship", "vsShip", ship).isEmpty());

            // -- no device, the deck point the server sends at a dismount: his client's deck refuses it
            Reply dummy = arrange("stellurgytest vs seat-mount-at " + OVERWORLD + " " + seat.seatX + " " + seat.seatY
                    + " " + seat.seatZ);
            long mounting = client.mark();
            requireArranged("the player must be seated on the craft's pilot seat",
                    arrange("stellurgytest player mount-entity " + dummy.integer("dummyId")).bool("mounted"));
            ClientEvents.awaitMounted(client, mounting, "the player's client must seat him", LINK_TICKS);
            long dismounting = client.mark();
            bot().holdKey(SNEAK_KEY);
            try {
                bot().waitWorldTicks(SNEAK_TICKS);
            } finally {
                bot().releaseKey(SNEAK_KEY);
            }
            String seed = client.awaitRecordWithFields(dismounting, "ship_frame_seed",
                    "the deck point sent at his dismount must reach his client and be decided there", LINK_TICKS,
                    "ship", ship);
            assertTrue("with no ship gravity, a craft with no gravity device must refuse the deck point it is sent"
                    + " at a dismount on his client: " + seed,
                    "refused-by-deck".equals(Events.text(seed, "outcome")));

            // -- the device: the field reaches his feet, and his client's deck takes him
            long fitted = client.mark();
            CraftGravityDevice device = CraftGravityDevice.besideTheDeck(c -> read(c).raw(), c -> arrange(c).raw(),
                    c -> act(c).raw(), server, LINK_TICKS, OVERWORLD, seat.seatX, seat.seatY, seat.seatZ,
                    DEVICE_HUNDREDTHS);
            client.awaitRecordWithFields(fitted, "deck_entered",
                    "a gravity device on the craft must make its deck hold the player on his client", LINK_TICKS,
                    "who", player, "ship", ship);

            // -- the device broken: the field goes, and his client's deck lets him go for want of it
            long broken = client.mark();
            device.breakIt(c -> arrange(c).raw());
            client.awaitRecordWithFields(broken, "deck_released",
                    "a craft whose gravity device is broken must let the player go on his client", LINK_TICKS,
                    "who", player, "reason", "noField");
        } finally {
            Disposal.ship(c -> arrange(c).raw(), server, OVERWORLD, ship);
        }
    }

    /**
     * Pins C8 CREW-C17's consequence for C7 (remote bodies): a body this client does not play is drawn
     * ship-aligned only where the craft's field reaches its feet. A cow (no AI, so it holds still) on the
     * 30°-rolled deck of a craft with no gravity device stands there as on terrain and is drawn UPRIGHT (no
     * decision of the model gate pushes a rotation for it); the same cow, once a device's field covers it, is
     * drawn along the deck; and so is an armor stand in that field, whose renderer turns it by a method of its
     * own that the base hook never reaches.
     *
     * <p>The observation is the client's own model gate ({@code ShipFrameCamera.modelRotationFor}), summed
     * over a window per leg ({@code remote_model_window}); each leg first links on the window's first decision
     * about THIS cow ({@code remote_model_first_sample}), so a zero is a decision and never "not drawn". The
     * two legs are each other's control. Does not see: how far the drawn rotation is from the craft's real
     * attitude beyond "a rotation was pushed", a player as the remote body.</p>
     */
    @RedWitness(verdict = "drawn upright", member = "DeckBoarding#firstContactCandidate",
            at = "if (craftFieldReachesFor(entity, shipId) && shipSupportObstacleCountFor(entity, shipId) > 0) {",
            replacedBy = "if (shipSupportObstacleCountFor(entity, shipId) > 0) {",
            fails = "a body on a craft with no gravity device must be drawn upright", on = "2026-10-21")
    @RedWitness(verdict = "an armor stand drawn along the deck", member = "MixinRenderArmorStandShipRoll#stellurgy$rollWithShip",
            at = "double[] rotation = ShipFrameCamera.modelRotationFor(entity, partialTicks);",
            replacedBy = "double[] rotation = null;",
            fails = "an armor stand in a craft's field must be drawn along the deck", on = "2026-10-21")
    @Pins("CREW-C17")
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "step.ticks(ROLL_SLEW_TICKS);",
            why = "the attitude hold's slew converges and announces nothing; the roll is read once after it")
    public void aBodyIsDrawnAlongTheDeckOnlyWhereTheCraftsFieldReachesIt() throws Exception {
        Events.Step step = GameTicks.serverAndClient(serverClient(), GameTicks.server(), bot()::waitWorldTicks);
        Events server = new Events(c -> read(c).raw(), step, evictions);
        Events client = ClientEvents.of(bot(), step, evictions);
        requireArranged("the game must run as it ships, with no built-in ship gravity",
                "false".equals(read("stellurgytest config get shipGravityByDefault").text("value")));
        String player = PlayerState.botName(c -> read(c).raw());

        FixtureSite site = Plot.forScenario(1, getClass().getSimpleName(), OVERWORLD, Plot.Lane.DEFAULT).site();
        int[] builder = RocketFixture.placeAt(site, c -> arrange(c).raw(), "with-pilot-deck", HALO, HEIGHT,
                "the rolled craft a cow stands on");
        long pressMark = server.mark();
        String press = act("stellurgytest rocket assemble " + OVERWORLD + " " + builder[0] + " " + builder[1] + " "
                + builder[2]).raw();
        String ship = ShipBirth.ofPress(server, pressMark, OVERWORLD, builder, press, LINK_TICKS,
                "the rolled craft a cow stands on").awaitUsable(c -> read(c).raw(), server, LINK_TICKS);
        try {
            PilotSeat seat = PilotSeat.byId(c -> read(c).raw(), OVERWORLD, ship)
                    .requireFound("the seat locates the deck in the craft's subspace");
            double half = Math.toRadians(MODEL_ROLL_DEG) / 2.0;
            requireArranged("the attitude hold must accept the roll", arrange("stellurgytest vs point-by-id "
                    + OVERWORLD + " " + ship + " " + Math.cos(half) + " " + Math.sin(half) + " 0.0 0.0")
                    .bool("commanded"));
            step.ticks(ROLL_SLEW_TICKS);
            ShipInfo pose = ShipInfo.byId(c -> read(c).raw(), OVERWORLD, ship);
            double upY = 1 - 2 * (pose.qx * pose.qx + pose.qz * pose.qz);
            requireArranged("the deck must be held at " + MODEL_ROLL_DEG + " degrees of roll (deck-up world Y "
                    + upY + ")", Math.abs(upY - Math.cos(Math.toRadians(MODEL_ROLL_DEG))) <= ROLL_HELD_UP_Y);

            // The cow two cells along -Z of the player, both one cell off the seat along +X; he faces it.
            Reply at = read("stellurgytest vs to-world " + OVERWORLD + " id " + ship + " " + (seat.seatX + 1.5) + " "
                    + (seat.seatY + 0.05) + " " + (seat.seatZ - 1.5)).requireOk("map the cow's point");
            // A cow, not an armor stand: RenderArmorStand overrides applyRotations without calling the
            // RenderLivingBase method the model gate is reached through, so a stand is never asked about.
            int cow = arrange("stellurgytest vs drop-living " + OVERWORLD + " minecraft:cow " + at.number("worldX")
                    + " " + at.number("worldY") + " " + at.number("worldZ")).integer("entityId");
            Reply eye = read("stellurgytest vs to-world " + OVERWORLD + " id " + ship + " " + (seat.seatX + 1.5) + " "
                    + (seat.seatY + DROP_ABOVE) + " " + (seat.seatZ + 0.5)).requireOk("map the player's point");
            long placed = client.mark();
            arrange("tp " + player + " " + eye.number("worldX") + " " + eye.number("worldY") + " "
                    + eye.number("worldZ") + " 180 20");
            ClientEvents.awaitPlacedNear(client, placed, eye.number("worldX"), eye.number("worldZ"),
                    "the player must arrive beside the cow on his client", LINK_TICKS);

            String unaligned = drawnOver(client, step, cow, DRAWN);
            assertTrue("a body on a craft with no gravity device must be drawn upright: " + unaligned,
                    Events.number(unaligned, "rotated") == 0);

            CraftGravityDevice device = CraftGravityDevice.besideTheDeck(c -> read(c).raw(), c -> arrange(c).raw(),
                    c -> act(c).raw(), server, LINK_TICKS, OVERWORLD, seat.seatX, seat.seatY, seat.seatZ,
                    DEVICE_HUNDREDTHS);
            device.requireFieldAt(c -> read(c).raw(), at.number("worldX"), at.number("worldY"),
                    at.number("worldZ"), "where the cow stands");
            String aligned = drawnOver(client, step, cow, DRAWN);
            assertTrue("a body in the field of a craft's gravity device must be drawn along the deck: " + aligned,
                    Events.number(aligned, "rotated") > 0);

            // -- an armor stand in the same field: its renderer has a turn of its own, past the base one.
            // The cow is sent far off the craft first, so no rotation in the window can be the cow's.
            arrange("tp @e[type=minecraft:cow] " + at.number("worldX") + " " + (at.number("worldY") + COW_AWAY_Y)
                    + " " + at.number("worldZ"));
            int stand = arrange("stellurgytest vs drop-stand " + OVERWORLD + " " + at.number("worldX") + " "
                    + at.number("worldY") + " " + at.number("worldZ")).integer("entityId");
            String standing = drawnOver(client, step, stand,
                    "an armor stand in a craft's field must be drawn along the deck: it must reach the model gate");
            assertTrue("an armor stand in a craft's field must be drawn along the deck: " + standing,
                    Events.number(standing, "rotated") > 0);
        } finally {
            Disposal.ship(c -> arrange(c).raw(), server, OVERWORLD, ship);
        }
    }

    /** The roll of the craft the cow stands on: well past noise, inside the substrate's 40° standing limit. */
    private static final double MODEL_ROLL_DEG = 30.0;

    /** How far the held deck-up may sit from the commanded roll, as its world Y. */
    private static final double ROLL_HELD_UP_Y = 0.02;

    /** The stretch the attitude hold is given to slew to the roll, in ticks: ten seconds for thirty degrees. */
    private static final int ROLL_SLEW_TICKS = 200;

    /** The stretch the model gate's decisions are summed over, once the body has been drawn. */
    private static final int MODEL_WINDOW_TICKS = 40;

    /** What a body's first decision by the model gate is waited on as, where reaching the gate is a premise. */
    private static final String DRAWN = "the body must be drawn on his client before what its model gate decided"
            + " can be read";

    /** How far above the craft the cow is sent before the stand's leg: off the craft, out of the field. */
    private static final int COW_AWAY_Y = 60;

    /** The test-side accumulator behind a model-gate window. */
    private static final String REMOTE_MODEL_WINDOW = "dev.stannismod.stellurgy.test.trace.RemoteModelWindow";

    /**
     * One model-gate window over {@code body}: opened, linked on its first decision about the body, summed
     * over {@link #MODEL_WINDOW_TICKS} and closed; answers the summary, gated on its having decided about a
     * remote body at all.
     */
    @Wait(shape = Wait.Shape.WINDOW, at = "step.ticks(MODEL_WINDOW_TICKS);",
            why = "the model gate decides every frame and publishes only the window's sum, read at its close")
    private String drawnOver(Events client, Events.Step step, int body, String drawn) throws Exception {
        long mark = client.mark();
        ClientWindow window = ClientWindow.open(bot(), REMOTE_MODEL_WINDOW);
        try {
            client.awaitField(mark, "remote_model_first_sample", "e", body, drawn, LINK_TICKS);
            step.ticks(MODEL_WINDOW_TICKS);
        } finally {
            window.close();
        }
        String summary = Events.lastRecord(client.since(mark, "remote_model_window"));
        requireArranged("the model gate must have decided about a remote body in the window: " + summary,
                Events.number(summary, "samples") > 0);
        return summary;
    }

    /** A server command that OBSERVES, sent in its role. */
    private Reply read(String command) throws Exception {
        return Reply.answering(command, serverClient().read(command));
    }

    /** A server command that SETS THE SCENE, sent in its role. */
    private Reply arrange(String command) throws Exception {
        return Reply.answering(command, serverClient().arrange(command));
    }

    /** A server command that PERFORMS an act of production's (the press), sent in its role. */
    private Reply act(String command) throws Exception {
        return Reply.answering(command, serverClient().act(command));
    }
}
