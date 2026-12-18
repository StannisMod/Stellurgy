package dev.stannismod.stellurgy.test.client;

import com.github.stannismod.forge.testing.junit.AbstractOwnBootClientTest;
import com.github.stannismod.forge.testing.server.StartFiles;
import dev.stannismod.stellurgy.test.ArrangementFailure;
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
import dev.stannismod.stellurgy.test.ShipIdentity;
import dev.stannismod.stellurgy.test.ShipAssembly;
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
 * this class could see; this class runs the game as it ships, with it off. The one other start value this
 * boot writes is arrangement, not subject: fuel is not required to fly, so the fixture craft's never-filled
 * tanks cannot ground the climbs two of its scenarios ride.</p>
 *
 * <p>Mechanics test: a probe arranges (the craft, the player put over its deck, the device built and broken);
 * what is asserted is the client's own deck decision, read off his client's log. Does not see: the input
 * pipeline beyond the sneak that dismounts him, a field covering part of a deck.</p>
 */
@OwnBoot(reason = OwnBoot.Reason.STARTUP_FILE)
public class ACraftsFieldHoldsItsCrewOnTheClientTest extends AbstractOwnBootClientTest {

    private final EvictionReports evictions = new EvictionReports();

    /**
     * The one start value this boot writes beyond the game's own defaults: fuel is not required to fly.
     * The fixture craft's tanks are never filled, and a live flight model under a fuel requirement gives
     * a dry hull zero authority on every axis — a scenario whose subject is the deck's field must not
     * stand or fall on whether those tanks would reach a climb. The gravity default this class exists to
     * observe reaching the client is deliberately left unseeded: the game's own value is the subject.
     */
    @Override
    protected StartFiles startFiles() {
        return new GameDirSeed().config("rockets", "B:rocketsRequireFuel", false,
                ACraftsFieldHoldsItsCrewOnTheClientTest.class);
    }

    @RedWitness(member = "ServerVehiclePlacements#resultWritten",
            at = "|| state.temporaryPositionDepth > 0", replacedBy = "",
            fails = "temporary substrate calculations must not publish authoritative vehicle placements", on = "2026-12-07")
    @Pins({"ENT-4", "HOLD-3"})
    @Test
    public void aWorldSteeredMountDoesNotPublishTheSubstratesTemporaryPositions() throws Exception {
        Events.Step clock = GameTicks.serverAndClient(serverClient(), GameTicks.server(), bot()::waitWorldTicks);
        Events server = new Events(command -> read(command).raw(), clock, evictions);
        Events client = ClientEvents.of(bot(), clock, evictions);
        requireArranged("the substrate must carry this body without a built-in craft field",
                "false".equals(read("stellurgytest config get shipGravityByDefault").text("value")));
        FixtureSite plot = Plot.forScenario(2, getClass().getSimpleName(), OVERWORLD, Plot.Lane.DEFAULT).site();
        dev.stannismod.stellurgy.test.ShipAssembly assembly = dev.stannismod.stellurgy.test.ShipAssembly.at(
                plot, command -> arrange(command).raw(), command -> act(command).raw(), server,
                "with-pilot-deck", HALO, HEIGHT, "a deviceless hull supporting a WORLD-steered mount");
        String ship = Reply.of(assembly.reply).text("shipId");
        int pig = -1, window = -1;
        try {
            requireArranged("the fixture must assemble as a ship", assembly.madeNoRocket() && ship != null);
            PilotSeat seat = PilotSeat.byId(command -> read(command).raw(), OVERWORLD, ship)
                    .requireFound("locate the five-by-five fixture deck");
            String owner = PlayerState.botName(command -> read(command).raw());
            // The rider is brought to the deck BEFORE the pig is dropped, and before he is mounted on
            // it: his client learns of a mount only from the pig's own tracking, which reaches him
            // only in range of it, and only a client that has seated him sends the vehicle moves the
            // window's accepted half is made of — a mount commanded at a body his client cannot see
            // is a server-side fact his steering never follows. Standing there first also leaves the
            // pig no unwitnessed stretch to wander off the deck in. He stands one cell off the seat
            // on the side away from the pig, the carrot already in hand.
            Reply stand = read("stellurgytest vs to-world 0 id " + ship + " " + (seat.seatX + 1.5)
                    + " " + (seat.seatY + DROP_ABOVE) + " " + (seat.seatZ + 0.5))
                    .requireOk("map where the rider stands over the deck");
            long placed = client.mark();
            arrange("tp " + owner + " " + stand.number("worldX") + " " + stand.number("worldY")
                    + " " + stand.number("worldZ") + " 0 0");
            ClientEvents.awaitPlacedNear(client, placed, stand.number("worldX"), stand.number("worldZ"),
                    "the rider must arrive over the deck on his client before the mount can reach him", LINK_TICKS);
            bot().selectHotbar(0);
            arrange("replaceitem entity " + owner + " slot.hotbar.0 minecraft:carrot_on_a_stick");
            Reply position = read("stellurgytest vs to-world 0 id " + ship + " " + (seat.seatX + 1.5)
                    + " " + seat.seatY + " " + (seat.seatZ - 0.5)).requireOk("map a clear column beside the seat");
            pig = arrange("stellurgytest vs drop-living 0 minecraft:pig " + position.number("worldX")
                    + " " + position.number("worldY") + " " + position.number("worldZ")).integer("entityId");
            long observation = server.markInstrumented();
            Reply opened = read("stellurgytest invoke-static dev.stannismod.stellurgy.test.trace.VehiclePositionCalculationWindow"
                    + " openServer 0 " + pig + " 6").requireOk("observe actual substrate calculations for this mount");
            window = Integer.parseInt(opened.text("returned"));
            long mounting = client.mark();
            arrange("stellurgytest player mount-entity " + pig).requireOk("mount the observed WORLD body");
            ClientEvents.awaitMounted(client, mounting,
                    "the rider's client must seat him on the pig before his steering can be sent", LINK_TICKS);
            bot().setLook(0, 0);
            Reply result;
            // Forward held from the first seated tick: the mount must ADVANCE under WORLD steering
            // for the window's afterZ, and a rider holding the carrot walks what he presses.
            bot().holdKey(FORWARD_KEY);
            try {
                result = Reply.of(server.awaitRecordWithFields(observation, "vehicle_position_calculation_window",
                        "link actual substrate calculations and accepted WORLD steering", LINK_TICKS, "e", String.valueOf(pig)));
            } finally {
                bot().releaseKey(FORWARD_KEY);
            }
            requireArranged("the body must stay WORLD-owned through actual reversible calculations: " + result,
                    result.bool("allWorld") && result.bool("allRestored") && result.integer("calculations") >= 6
                            && result.integer("acceptedMoves") >= 6);
            assertTrue("temporary substrate calculations must not publish authoritative vehicle placements: " + result,
                    result.integer("publications") == 0);
            assertTrue("WORLD steering must still advance the mount: " + result,
                    result.number("afterZ") > result.number("beginningZ") + 0.01);
        } finally {
            if (window >= 0) read("stellurgytest invoke-static dev.stannismod.stellurgy.test.trace.VehiclePositionCalculationWindow closeServer " + window);
            arrange("stellurgytest player dismount");
            if (pig >= 0) arrange("stellurgytest entity remove 0 " + pig);
            Disposal.ship(command -> arrange(command).raw(), server, OVERWORLD, ship);
        }
    }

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

    @RedWitness(member = "GravityResolution#craftFieldCoverage",
            at = "&& !((TileAreaGravityController) tile).hasResolvedFieldState()", replacedBy = "&& false",
            fails = "the first device field must restore its waiting client without premature refusal",
            on = "2026-11-27")
    @RedWitness(member = "TileAreaGravityController#update",
            at = "fieldStateKnown = true;", replacedBy = "fieldStateKnown = isRunning();",
            fails = "an initially disabled device must resolve no-field instead of keeping a restore pending",
            on = "2026-11-27")
    @RedWitness(member = "DeckHold#onPlayerTick",
            at = "endHold(player, \"taken\", \"resolving\");",
            replacedBy = "endHold(player, \"expired\", \"expired\");",
            fails = "the server must acknowledge the same device-powered deck", on = "2026-11-27")
    @Pins({"CREW-C17", "HOLD-5"})
    @Test
    public void aDeclaredRestoreWaitsForItsDevicesInitialClientField() throws Exception {
        Events.Step step = GameTicks.serverAndClient(serverClient(), GameTicks.server(), bot()::waitWorldTicks);
        Events server = new Events(c -> read(c).raw(), step, evictions);
        Events client = ClientEvents.of(bot(), step, evictions);
        requireArranged("the device alone must supply the craft's field",
                "false".equals(read("stellurgytest config get shipGravityByDefault").text("value")));
        String player = PlayerState.botName(c -> read(c).raw());
        FixtureSite site = Plot.forScenario(2, getClass().getSimpleName(), OVERWORLD, Plot.Lane.DEFAULT).site();
        long away = client.mark();
        arrange("tp " + player + " " + (site.x + 600) + " 120 " + (site.z + 600));
        ClientEvents.awaitPlacedNear(client, away, site.x + 600, site.z + 600,
                "the client must leave before the server craft and its device are built", LINK_TICKS);
        int[] builder = RocketFixture.placeAt(site, c -> arrange(c).raw(), "with-pilot-deck", HALO, HEIGHT,
                "the device-powered craft whose initial data is delayed");
        long pressMark = server.mark();
        String press = act("stellurgytest rocket assemble " + OVERWORLD + " " + builder[0] + " "
                + builder[1] + " " + builder[2]).raw();
        String ship = ShipBirth.ofPress(server, pressMark, OVERWORLD, builder, press, LINK_TICKS,
                "the device-powered craft").awaitUsable(c -> read(c).raw(), server, LINK_TICKS);
        ClientWindow chunks = null;
        try {
            PilotSeat seat = PilotSeat.byId(c -> read(c).raw(), OVERWORLD, ship)
                    .requireFound("the actual destination of the device-powered restore");
            CraftGravityDevice device = CraftGravityDevice.besideTheDeck(c -> read(c).raw(),
                    c -> arrange(c).raw(), c -> act(c).raw(), server, LINK_TICKS, OVERWORLD,
                    seat.seatX, seat.seatY, seat.seatZ, DEVICE_HUNDREDTHS);
            Reply target = read("stellurgytest vs to-world " + OVERWORLD + " id " + ship + " "
                    + (seat.seatX + 1.5) + " " + (seat.seatY + 0.1) + " " + (seat.seatZ + 1.5))
                    .requireOk("map the real deck target");
            device.requireFieldAt(c -> read(c).raw(), target.number("worldX"), target.number("worldY"),
                    target.number("worldZ"), "at the restore target before the client arrives");
            // Eight cells cover this fixture's deck and the controller five cells off the seat.
            chunks = ClientWindow.openWithFactory(bot(),
                    dev.stannismod.stellurgy.test.trace.ClientChunkArrivalHold.class.getName(),
                    "openAroundBlockCell", seat.seatX, seat.seatZ, 8);
            long receipt = client.mark();
            long declared = server.markInstrumented();
            Reply armed = arrange("stellurgytest player hold-on-deck " + ship + " " + (seat.seatX + 1.5)
                    + " " + (seat.seatY + 0.1) + " " + (seat.seatZ + 1.5));
            requireArranged("the server must declare the real device-powered restore: " + armed,
                    armed.bool("held") && ship.equals(armed.text("heldFor")));
            Reply arrived = Reply.of(client.awaitRecordWithFields(receipt, "deck_seed_arrived",
                    "the device-powered restore must reach its actual client", LINK_TICKS,
                    "ship", ship, "restore", "true"));
            client.awaitRecordWithFields(receipt, "ship_loaded",
                    "the client must load the craft while its device chunk remains delayed", LINK_TICKS,
                    "vsShip", ship);
            client.awaitRecordWithFields(receipt, "client_chunk_held",
                    "the real device chunk must be absent before release", LINK_TICKS,
                    "cx", String.valueOf(device.x >> 4), "cz", String.valueOf(device.z >> 4));
            client.awaitRecordWithFields(receipt, "ship_frame_seed",
                    "a device-powered restore must wait while its field data is absent", LINK_TICKS,
                    "ship", ship, "outcome", "pending-field-data");
            int delayed = Integer.parseInt(chunks.call("release"));
            requireArranged("the initial device data must really have been delayed", delayed > 0);
            String decisions = client.awaitMatching(receipt, "ship_frame_seed",
                    history -> !Events.recordsWhereAll(history, "ship", ship, "outcome", "applied").isEmpty()
                            || !Events.recordsWhereAll(history, "ship", ship, "outcome", "refused-by-deck").isEmpty(),
                    "an applied or refused decision", "the device-powered restore must reach a decision", LINK_TICKS);
            assertTrue("the first device field must restore its waiting client without premature refusal: "
                            + decisions + " sources=" + client.since(receipt, "gravity_source_placed"),
                    !Events.recordsWhereAll(decisions, "ship", ship, "outcome", "applied").isEmpty());
            client.awaitRecordWithFields(receipt, "gravity_source_placed",
                    "the actual controller must publish its first client field", LINK_TICKS,
                    "x", String.valueOf(device.x), "y", String.valueOf(device.y), "z", String.valueOf(device.z));
            ShipIdentity.awaitCaptureHeldBy(client, receipt, ship,
                    "the restored client must actually own this device-powered deck", LINK_TICKS);
            Reply ended = Reply.of(server.awaitRecordWithFields(declared, "deck_hold_ended",
                    "the server must finish this delivered device-powered intent", LINK_TICKS,
                    "who", player, "intent", String.valueOf(arrived.longInteger("intent"))));
            assertTrue("the server must acknowledge the same device-powered deck: " + ended,
                    "taken".equals(ended.text("outcome")) && ship.equals(ended.text("aboard")));
            long broken = client.mark();
            device.breakIt(c -> arrange(c).raw());
            client.awaitRecordWithFields(broken, "deck_released",
                    "removing the active device must release this client before the inactive case", LINK_TICKS,
                    "who", player, "reason", "noField");
            // A fresh tile, not a disabled instance whose earlier active update already answered.
            long rebuilt = client.mark();
            arrange("stellurgytest fixture multiblock gravity-controller " + OVERWORLD + " "
                    + device.x + " " + device.y + " " + device.z).requireOk("rebuild the inactive controller");
            requireArranged("the fresh inactive controller must have a complete multiblock",
                    act("stellurgytest machine try-complete " + OVERWORLD + " " + device.x + " "
                            + device.y + " " + device.z).bool("isComplete"));
            arrange("stellurgytest machine set-enabled " + OVERWORLD + " " + device.x + " "
                    + device.y + " " + device.z + " false").requireOk("keep the fresh controller disabled");
            Reply inactiveTarget = read("stellurgytest vs to-world " + OVERWORLD + " id " + ship + " "
                    + (seat.seatX + 1.5) + " " + (seat.seatY + 0.1) + " " + (seat.seatZ + 1.5))
                    .requireOk("map the inactive device's restore target");
            device.requireNoFieldAt(c -> read(c).raw(), inactiveTarget.number("worldX"),
                    inactiveTarget.number("worldY"), inactiveTarget.number("worldZ"),
                    "at the disabled device's restore target");
            client.awaitRecordWithFields(rebuilt, "gravity_source_resolved",
                    "the new inactive controller must actually update on this client before its refusal is tested",
                    LINK_TICKS, "x", String.valueOf(device.x), "y", String.valueOf(device.y),
                    "z", String.valueOf(device.z), "active", "false");
            long inactive = client.mark();
            Reply inactiveHold = arrange("stellurgytest player hold-on-deck " + ship + " "
                    + (seat.seatX + 1.5) + " " + (seat.seatY + 0.1) + " " + (seat.seatZ + 1.5));
            requireArranged("the inactive-field refusal must concern a real fresh intent: " + inactiveHold,
                    inactiveHold.bool("held") && ship.equals(inactiveHold.text("heldFor")));
            client.awaitRecordWithFields(inactive, "deck_seed_arrived",
                    "the inactive device's restore must actually arrive", LINK_TICKS,
                    "ship", ship, "restore", "true");
            client.awaitRecordWithFields(inactive, "ship_frame_seed",
                    "an initially disabled device must resolve no-field instead of keeping a restore pending",
                    LINK_TICKS, "ship", ship, "outcome", "refused-by-deck");
        } finally {
            try {
                if (chunks != null) chunks.close();
                act("stellurgytest player release");
            } finally {
                Disposal.ship(c -> arrange(c).raw(), server, OVERWORLD, ship);
            }
        }
    }

    @RedWitness(verdict = "no deck takes him", member = "DeckBoarding#craftFieldReaches",
            at = "return craftFieldCoverage(entity, shipId, local).orElse(false);",
            replacedBy = "return true;",
            fails = "with no ship gravity, a craft with no gravity device must not hold the player on his client",
            on = "2026-11-27")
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
            at = "if (!DeckBoarding.craftFieldReaches(entity, shipId, local)) {", replacedBy = "if (Boolean.FALSE) {",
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
    @RedWitness(verdict = "drawn upright", member = "ShipFrameCamera#fieldCoverageAtFeet",
            at = "StellurgyConfiguration.getCurrentConfig().shipGravityByDefault);",
            replacedBy = "true);",
            fails = "a body on a craft with no gravity device must be drawn upright", on = "2026-12-08")
    @RedWitness(verdict = "an armor stand drawn along the deck", member = "MixinRenderArmorStandShipRoll#stellurgy$rollWithShip",
            at = "double[] rotation = ShipFrameCamera.modelRotationFor(entity, partialTicks);",
            replacedBy = "double[] rotation = null;",
            fails = "an armor stand in a craft's field must be drawn along the deck", on = "2026-12-08")
    @RedWitness(verdict = "a cow drawn along the deck", member = "ShipFrameCamera#viewShipQuat",
            at = ": VSIntegration.shipAttitudeForId(view.world, supporting, partialTicks);", replacedBy = ": null;",
            fails = "a body in the field of a craft's gravity device must be drawn along the deck",
            on = "2026-12-08")
    @Pins("CREW-C17")
    @Test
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
            // The craft only flies where somebody is near it: the physics loop steps a ship whose
            // surrounding world chunks are loaded, and no other body is at this site. The observer
            // is brought onto the deck BEFORE the climb so his presence keeps those chunks loaded
            // through the climb and the roll — he stands on the same cell the reading below seats
            // him at, one off the seat along +X.
            Reply aboard = read("stellurgytest vs to-world " + OVERWORLD + " id " + ship + " "
                    + (seat.seatX + 1.5) + " " + (seat.seatY + DROP_ABOVE) + " " + (seat.seatZ + 0.5))
                    .requireOk("map where the observer stands over the deck while the craft flies");
            long aboardMark = client.mark();
            arrange("tp " + player + " " + aboard.number("worldX") + " " + aboard.number("worldY")
                    + " " + aboard.number("worldZ") + " 0 0");
            ClientEvents.awaitPlacedNear(client, aboardMark, aboard.number("worldX"), aboard.number("worldZ"),
                    "the observer must arrive over the deck before the craft flies — nothing else"
                            + " keeps this site's chunks loaded for the physics that flies it", LINK_TICKS);
            double half = Math.toRadians(MODEL_ROLL_DEG) / 2.0;
            // Rolled clear of the launchpad the fixture laid under the hull: a craft resting on it
            // cannot take this roll in place — thirty degrees stays inside the cone a resting hull's
            // ground contact cancels without tipping, so the commanded hold stands (the computer
            // publishes its attitude every tick of it) while the hull never turns. Lifted by its own
            // probe climb first, linked on the position that climb publishes, the roll is the
            // controller's alone; the deck is read once the hold has brought it there.
            double builtY = ShipInfo.byId(c -> read(c).raw(), OVERWORLD, ship).y;
            long climbMark = server.markInstrumented();
            requireArranged("the hull's own probe climb must be commanded before it is rolled",
                    arrange("stellurgytest vs force-vel-by-id " + OVERWORLD + " " + ship + " 0.0 "
                            + CLIMB_BLOCKS_PER_SECOND + " 0.0").bool("commanded"));
            ArrangementFailure.arranged(() -> server.awaitMatching(climbMark, "afc_position",
                    risen -> Events.recordsWhereAll(risen, "vsShip", ship, "via", "probe").stream()
                            .anyMatch(record -> Events.number(record, "y")
                                    >= builtY + LIFT_CLEARANCE_BLOCKS - 1.0),
                    "this craft's own probe climb to " + (LIFT_CLEARANCE_BLOCKS - 1.0) + " blocks clear of its pad",
                    "the hull must be lifted clear of the launchpad before the roll is commanded", LINK_TICKS));
            long rollMark = server.markInstrumented();
            requireArranged("the attitude hold must accept the roll", arrange("stellurgytest vs point-by-id "
                    + OVERWORLD + " " + ship + " " + Math.cos(half) + " " + Math.sin(half) + " 0.0 0.0")
                    .bool("commanded"));
            ArrangementFailure.arranged(() -> server.awaitMatching(rollMark, "afc_attitude",
                    turned -> Events.recordsWhereAll(turned, "vsShip", ship, "via", "probe").stream()
                            .anyMatch(record -> Events.number(record, "upY")
                                    <= Math.cos(Math.toRadians(MODEL_ROLL_DEG)) + ROLL_HELD_UP_Y),
                    "a probe-held attitude of this craft within " + ROLL_HELD_UP_Y + " of the commanded deck-up",
                    "the commanded " + MODEL_ROLL_DEG + "-degree roll must bring the deck to its held attitude"
                            + " before the cow is read on it", ROLL_SLEW_TICKS));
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
            arrange("stellurgytest entity set-pos " + OVERWORLD + " " + cow + " " + at.number("worldX")
                    + " " + (at.number("worldY") + COW_AWAY_Y) + " " + at.number("worldZ"))
                    .requireOk("move this scenario's cow clear of the stand's placement");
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

    /**
     * An emitter's unreceived state is unknown, even with an already-known competing field.
     * The stand has no gravity so the input gap changes presentation alone; it still has an actual
     * server deck episode. Both devices and both client field premises are real. This withholds
     * provider reads, not packets, and does not test the field's force or ordinary movement.
     */
    @Pins("CREW-C17")
    @Test
    @RedWitness(verdict = "unknown emitter is not absent coverage", member = "GravityResolution#craftFieldCoverage",
            at = "&& !((TileAreaGravityController) tile).hasResolvedFieldState()",
            replacedBy = "&& ((TileAreaGravityController) tile).hasResolvedFieldState()",
            fails = "an unresolved emitter must preserve the published host without selecting its known peer", on = "2026-12-08")
    @Wait(shape = Wait.Shape.WINDOW, at = "step.ticks(MODEL_WINDOW_TICKS);",
            why = "every rendered decision during the emitter-state gap is counted; an endpoint cannot detect a temporary peer selection")
    public void aRemoteHostSurvivesItsDevicesUnresolvedClientState() throws Exception {
        Events.Step step = GameTicks.serverAndClient(serverClient(), GameTicks.server(), bot()::waitWorldTicks);
        Events server = new Events(c -> read(c).raw(), step, evictions);
        Events client = ClientEvents.of(bot(), step, evictions);
        requireArranged("these fields must come from the actual devices",
                "false".equals(read("stellurgytest config get shipGravityByDefault").text("value")));
        Plot plot = Plot.forScenario(3, getClass().getSimpleName(), OVERWORLD, Plot.Lane.DEFAULT);
        int separation = 2 * FixtureSite.PAD + 2 * HALO;
        String host = null, peer = null;
        int body = -1, heldChunkX = 0, heldChunkZ = 0;
        boolean chunkHeld = false;
        try {
            host = createReadyDeviceModelHost(plot.site(), server);
            peer = createReadyDeviceModelHost(plot.siteAt(Plot.FIXTURE_INSET + separation, Plot.FIXTURE_INSET), server);
            PilotSeat hostSeat = PilotSeat.byId(c -> read(c).raw(), OVERWORLD, host).requireFound("the original device host");
            PilotSeat peerSeat = PilotSeat.byId(c -> read(c).raw(), OVERWORLD, peer).requireFound("the competing device host");
            ShipInfo original = ShipInfo.byId(c -> read(c).raw(), OVERWORLD, host);
            arrange("stellurgytest vs teleport-ship-by-id 0 " + host + " " + original.x + " "
                    + (original.y + HEIGHT) + " " + original.z).requireOk("separate the held body from the world launchpad");
            // The peer only flies where somebody is near it, for the same reason the rolled craft's
            // own scenario stands its observer on the deck: the physics loop steps a ship whose
            // surrounding world chunks are loaded, and no other body is at these sites. The observer
            // is stood on the HOST's deck — the host came out of that teleport PARKED (physics off,
            // the state a teleported ship keeps until something re-enables it), so it is a frozen
            // platform at the height it was carried to, and standing on it loads the chunks both
            // craft sit in while the peer climbs and rolls.
            Reply watch = read("stellurgytest vs to-world 0 id " + host + " " + (hostSeat.seatX + 1.5)
                    + " " + (hostSeat.seatY + DROP_ABOVE) + " " + (hostSeat.seatZ + 0.5))
                    .requireOk("map where the observer stands on the carried host");
            long standing = client.mark();
            arrange("tp @a " + watch.number("worldX") + " " + watch.number("worldY") + " "
                    + watch.number("worldZ") + " 0 0");
            ClientEvents.awaitPlacedNear(client, standing, watch.number("worldX"), watch.number("worldZ"),
                    "the observer must arrive on the host before the peer flies — nothing else keeps"
                            + " these sites' chunks loaded for the physics that flies the peer", LINK_TICKS);
            double halfRoll = Math.toRadians(MODEL_ROLL_DEG) / 2;
            // The peer is lifted off its own launchpad for the same reason the host above was carried
            // past the world's: a hull resting on a pad cannot take this roll in place — the pad's
            // contact solve cancels thirty degrees inside its resting cone while the commanded hold
            // stands unanswered. Its own probe climb, linked on the position that climb publishes,
            // then the roll in the air, linked on the attitude the hold brings it to.
            final String rolledPeer = peer;
            double peerBuiltY = ShipInfo.byId(c -> read(c).raw(), OVERWORLD, rolledPeer).y;
            long peerClimbMark = server.markInstrumented();
            requireArranged("the peer's own probe climb must be commanded before it is rolled",
                    arrange("stellurgytest vs force-vel-by-id " + OVERWORLD + " " + rolledPeer + " 0.0 "
                            + CLIMB_BLOCKS_PER_SECOND + " 0.0").bool("commanded"));
            ArrangementFailure.arranged(() -> server.awaitMatching(peerClimbMark, "afc_position",
                    risen -> Events.recordsWhereAll(risen, "vsShip", rolledPeer, "via", "probe").stream()
                            .anyMatch(record -> Events.number(record, "y")
                                    >= peerBuiltY + LIFT_CLEARANCE_BLOCKS - 1.0),
                    "the peer's own probe climb to " + (LIFT_CLEARANCE_BLOCKS - 1.0) + " blocks clear of its pad",
                    "the peer must be lifted clear of its launchpad before its roll is commanded", LINK_TICKS));
            long peerRollMark = server.markInstrumented();
            requireArranged("the peer must accept a real roll command", arrange("stellurgytest vs point-by-id 0 " + peer
                    + " " + Math.cos(halfRoll) + " " + Math.sin(halfRoll) + " 0 0").bool("commanded"));
            ArrangementFailure.arranged(() -> server.awaitMatching(peerRollMark, "afc_attitude",
                    turned -> Events.recordsWhereAll(turned, "vsShip", rolledPeer, "via", "probe").stream()
                            .anyMatch(record -> Events.number(record, "upY")
                                    <= Math.cos(Math.toRadians(MODEL_ROLL_DEG)) + ROLL_HELD_UP_Y),
                    "the peer's probe-held attitude within " + ROLL_HELD_UP_Y + " of the commanded deck-up",
                    "the peer's commanded roll must actually turn it before its pose is read", ROLL_SLEW_TICKS));
            ShipInfo peerPose = ShipInfo.byId(c -> read(c).raw(), OVERWORLD, peer);
            requireArranged("the peer's pose must distinguish a wrong host",
                    2 * Math.acos(Math.min(1, Math.abs(peerPose.qw))) > Math.toRadians(10));
            // The observer leaves before the devices are built. The place he stood to keep the peer's
            // physics fed is within sight of the chunk this scenario's camera later reads its floor
            // through, and the world never re-sends a chunk a player already holds — a camera placed
            // while he stood there would wait forever for an arrival that already happened. Taken
            // far away, that chunk leaves his sight, and placing him at the camera brings it fresh.
            long gone = client.mark();
            arrange("tp @a " + (original.x + 600) + " 250 " + (original.z + 600) + " 0 0");
            ClientEvents.awaitPlacedNear(client, gone, original.x + 600, original.z + 600,
                    "the observer must be far from both craft before their devices are built — the"
                            + " camera's own chunk must reach him fresh when he is placed there", LINK_TICKS);
            CraftGravityDevice.besideTheDeck(c -> read(c).raw(), c -> arrange(c).raw(), c -> act(c).raw(),
                    server, LINK_TICKS, OVERWORLD, hostSeat.seatX, hostSeat.seatY, hostSeat.seatZ, DEVICE_HUNDREDTHS);
            CraftGravityDevice.besideTheDeck(c -> read(c).raw(), c -> arrange(c).raw(), c -> act(c).raw(),
                    server, LINK_TICKS, OVERWORLD, peerSeat.seatX, peerSeat.seatY, peerSeat.seatZ, DEVICE_HUNDREDTHS);
            Reply point = read("stellurgytest vs to-world 0 id " + host + " " + (hostSeat.seatX + 1.5)
                    + " " + (hostSeat.seatY + 0.1) + " " + (hostSeat.seatZ + 1.5)).requireOk("map the original deck support");
            heldChunkX = ((int) Math.floor(point.number("worldX"))) >> 4;
            heldChunkZ = ((int) Math.floor(point.number("worldZ"))) >> 4;
            arrange("stellurgytest chunk forceload 0 " + heldChunkX + " " + heldChunkZ).requireOk("tick this body's actual world chunk");
            chunkHeld = true;
            long born = server.markInstrumented();
            body = arrange("stellurgytest vs drop-living 0 minecraft:armor_stand " + point.number("worldX")
                    + " " + point.number("worldY") + " " + point.number("worldZ")).integer("entityId");
            server.awaitRecordWithFields(born, "deck_entered", "the original device must establish the body's host first",
                    LINK_TICKS, "e", String.valueOf(body), "ship", host);
            server.awaitRecordWithFields(born, "deck_contact", "the original deck must actually support this body",
                    LINK_TICKS, "e", String.valueOf(body));
            arrange("stellurgytest entity set-no-gravity 0 " + body + " true").requireOk("keep forces out of this presentation-only experiment");
            Reply held = read("stellurgytest vs player-ship-data 0 " + body + " " + host);
            requireArranged("a real server episode must exist before overlap: " + held, host.equals(held.text("deckHeldBy")));
            Reply peerPoint = read("stellurgytest vs to-world 0 id " + peer + " " + (peerSeat.seatX + 1.5)
                    + " " + peerSeat.seatY + " " + (peerSeat.seatZ + 1.5)).requireOk("locate the competing deck");
            peerPose = ShipInfo.byId(c -> read(c).raw(), OVERWORLD, peer);
            arrange("stellurgytest vs teleport-ship-by-id 0 " + peer + " "
                    + (peerPose.x + held.number("playerX") - separation - peerPoint.number("worldX")) + " "
                    + (peerPose.y + held.number("playerY") - peerPoint.number("worldY")) + " "
                    + (peerPose.z + held.number("playerZ") - peerPoint.number("worldZ")))
                    .requireOk("overlap the device regions while keeping the physical hulls separate");

            int cameraX = (int) Math.floor(held.number("playerX"));
            int cameraY = (int) Math.floor(held.number("playerY")) + 3;
            int cameraZ = (int) Math.floor(held.number("playerZ")) + 4 * FixtureSite.PAD + 2 * HALO;
            arrange("stellurgytest place 0 " + cameraX + " " + (cameraY - 1) + " " + cameraZ + " minecraft:stone")
                    .requireOk("support a world-frame observer beyond the devices' regions");
            long arrived = client.mark();
            arrange("tp @a " + (cameraX + 0.5) + " " + cameraY + " " + (cameraZ + 0.5) + " 180 0");
            ClientEvents.awaitPlacedNear(client, arrived, cameraX + 0.5, cameraZ + 0.5, "the observer must arrive", LINK_TICKS);
            client.awaitRecordWithFields(arrived, "chunk_data_applied", "the observer must receive its real floor chunk",
                    LINK_TICKS, "cx", String.valueOf(cameraX >> 4), "cz", String.valueOf(cameraZ >> 4));
            Reply floor = Reply.of(bot().blockState(cameraX, cameraY - 1, cameraZ).toString());
            requireArranged("the observer must have its actual stone support: " + floor,
                    "minecraft:stone".equals(floor.text("block")) && !floor.bool("chunkEmpty"));
            int observer = read("stellurgytest vs player-ship-data").integer("entityId");
            long stopped = client.mark();
            arrange("stellurgytest entity set-motion 0 " + observer + " 0 0 0").requireOk("stop the arriving observer");
            client.awaitRecordWithFields(stopped, "client_entity_velocity_applied", "the observer must receive zero velocity",
                    LINK_TICKS, "e", String.valueOf(observer), "velocityX8000ths", "0", "velocityY8000ths", "0", "velocityZ8000ths", "0");
            long seated = client.mark();
            arrange("tp @a " + (cameraX + 0.5) + " " + cameraY + " " + (cameraZ + 0.5) + " 180 0");
            ClientEvents.awaitPlacedNear(client, seated, cameraX + 0.5, cameraZ + 0.5, "the observer must stand on the received floor", LINK_TICKS);
            client.awaitRecordWithFields(arrived, "deck_host_publication_applied", "tracking must publish this body's existing host",
                    LINK_TICKS, "e", String.valueOf(body), "ship", host);
            Reply eye = Reply.of(bot().reportState().toString());
            // A client standing beside flying craft is never left at an exact coordinate: the
            // substrate's body visitors rewrite the positions of bodies near ships every tick, and
            // each pass leaves double rounding behind — the drift measured here is billionths of a
            // block. The contract is that he STANDS at the camera — a fall or a carry moves him by
            // whole orders of magnitude more — so the positions are compared within that noise.
            requireArranged("the observer must be world-supported before looking: " + eye,
                    Math.abs(eye.number("playerX") - (cameraX + 0.5)) <= 1.0E-4
                            && Math.abs(eye.number("playerY") - cameraY) <= 1.0E-4
                            && Math.abs(eye.number("playerZ") - (cameraZ + 0.5)) <= 1.0E-4);
            double dx = held.number("playerX") - eye.number("playerX");
            double dz = held.number("playerZ") - eye.number("playerZ");
            double dy = held.number("playerY") + 1 - eye.number("playerY") - eye.number("playerEyeHeightBlocks");
            bot().setLook((float) Math.toDegrees(Math.atan2(-dx, dz)),
                    (float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
            Reply before = observeDeviceOverlap(client, step, body, host, peer);
            assertTrue("a device-powered model must use its established host before the gap: " + before,
                    before.integer("invalidRotationSamples") == 0 && before.number("maxCoveredRotationErrorRadians") <= 1.0E-4);
            java.util.UUID peerId = java.util.UUID.fromString(peer);
            long gap = client.mark();
            ClientWindow missing = ClientWindow.openWithFactory(bot(), "dev.stannismod.stellurgy.test.trace.FieldHostDataWindow",
                    "openForBodyWithPeer", body, (int) (peerId.getMostSignificantBits() >>> 32), (int) peerId.getMostSignificantBits(),
                    (int) (peerId.getLeastSignificantBits() >>> 32), (int) peerId.getLeastSignificantBits());
            try {
                missing.call("hideEmitterState");
                step.ticks(MODEL_WINDOW_TICKS);
            } finally {
                missing.close();
            }
            Reply during = Reply.of(Events.lastRecord(client.since(gap, "field_host_data_window")));
            System.out.println("[field-model] unresolved emitter " + during);
            int samples = during.integer("samples");
            requireArranged("every model call must see the missing source and unresolved emitter amid actual overlap: " + during,
                    during.integer("e") == body && host.equals(during.text("ship")) && peer.equals(during.text("peerShip"))
                            && samples > 0 && during.integer("withheldSourceSamples") == samples
                            && during.integer("unresolvedEmitterSamples") == samples
                            && during.integer("underlyingOverlapSamples") == samples && !during.bool("unfinished"));
            assertTrue("an unresolved emitter must preserve the published host without selecting its known peer: " + during,
                    during.integer("publishedHostSamples") == samples && during.integer("selectedSamples") == 0
                            && during.integer("rotatedSamples") == 0);
            Reply after = observeDeviceOverlap(client, step, body, host, peer);
            System.out.println("[field-model] emitter recovery " + after);
            assertTrue("resolved emitter data must restore the same device host: " + after,
                    after.integer("invalidRotationSamples") == 0 && after.number("maxCoveredRotationErrorRadians") <= 1.0E-4);
        } finally {
            if (body >= 0) arrange("stellurgytest entity remove 0 " + body);
            if (chunkHeld) arrange("stellurgytest chunk release 0 " + heldChunkX + " " + heldChunkZ);
            if (peer != null) Disposal.ship(c -> arrange(c).raw(), server, OVERWORLD, peer);
            if (host != null) Disposal.ship(c -> arrange(c).raw(), server, OVERWORLD, host);
        }
    }

    private String createReadyDeviceModelHost(FixtureSite site, Events server) throws Exception {
        long birth = server.markInstrumented();
        ShipAssembly assembly = ShipAssembly.at(site, c -> arrange(c).raw(), c -> act(c).raw(), server,
                "with-pilot-deck", HALO, HEIGHT, "an independent device-powered model host");
        requireArranged("the model host must assemble as a craft", assembly.madeNoRocket());
        return ShipBirth.ofPress(server, birth, OVERWORLD, assembly.builderPos, assembly.reply, LINK_TICKS,
                "the independent device host").awaitUsable(c -> read(c).raw(), server, LINK_TICKS);
    }

    @Wait(shape = Wait.Shape.WINDOW, at = "step.ticks(MODEL_WINDOW_TICKS);",
            why = "both actual client fields and the model's host-relative rotation are read on every frame over two seconds")
    private Reply observeDeviceOverlap(Events client, Events.Step step, int body, String host, String peer) throws Exception {
        java.util.UUID first = java.util.UUID.fromString(host), second = java.util.UUID.fromString(peer);
        long mark = client.mark();
        ClientWindow window = ClientWindow.openWithFactory(bot(), REMOTE_MODEL_WINDOW, "openWithTwoCraftFields", body,
                (int) (first.getMostSignificantBits() >>> 32), (int) first.getMostSignificantBits(),
                (int) (first.getLeastSignificantBits() >>> 32), (int) first.getLeastSignificantBits(),
                (int) (second.getMostSignificantBits() >>> 32), (int) second.getMostSignificantBits(),
                (int) (second.getLeastSignificantBits() >>> 32), (int) second.getLeastSignificantBits());
        try {
            client.awaitRecordWithFields(mark, "remote_model_field_state", "the actual host device's field must reach this model",
                    LINK_TICKS, "e", String.valueOf(body), "ship", host, "fieldKnown", "true", "fieldCovered", "true");
            client.awaitRecordWithFields(mark, "remote_model_peer_field_state", "the actual peer device's field must reach this model",
                    LINK_TICKS, "e", String.valueOf(body), "ship", peer, "fieldKnown", "true", "fieldCovered", "true");
            step.ticks(MODEL_WINDOW_TICKS);
        } finally {
            window.close();
        }
        Reply result = Reply.of(Events.lastRecord(client.since(mark, "remote_model_window")));
        int samples = result.integer("samples");
        requireArranged("every model sample must have both device fields and the actual host pose: " + result,
                result.integer("e") == body && host.equals(result.text("ship")) && peer.equals(result.text("peerShip"))
                        && samples > 0 && result.integer("coveredPoseSamples") == samples
                        && result.integer("peerKnownFieldSamples") == samples && result.integer("peerCoveredFieldSamples") == samples);
        return result;
    }

    /** The roll of the craft the cow stands on: well past noise, inside the substrate's 40° standing limit. */
    private static final double MODEL_ROLL_DEG = 30.0;

    /** How far the held deck-up may sit from the commanded roll, as its world Y. */
    private static final double ROLL_HELD_UP_Y = 0.02;

    /** The deadline the roll's link is given, in ticks: ten seconds for thirty degrees, far past the
     *  handful a capped slew of that angle needs — a deadline, never an estimate of the slew. */
    private static final int ROLL_SLEW_TICKS = 200;

    /** How high a craft is lifted off the launchpad it was assembled on before it is rolled, in
     *  blocks. A hull resting on its pad cannot take a thirty-degree roll in place — the pad's
     *  contact solve cancels the turn inside its resting cone while the commanded hold stands
     *  unanswered — so the roll is flown in the air. Ten is past twice the ~4.3-block half-diagonal
     *  of this fixture's hull (a 5x5 deck over a three-wide tank stack between corner motors: a
     *  five-by-five-by-five bounding box), the bound a roll about any axis sweeps inside; the link
     *  fires a block short of it, and nine clear is still twice that sweep. */
    private static final double LIFT_CLEARANCE_BLOCKS = 10.0;

    /** The climb's commanded world velocity, blocks per second. Four reaches the link's nine-block
     *  clearance in under three seconds, a quarter of the budget that climb's link is given; the
     *  coast the roll command spends stopping it rises into the room over the site (HEIGHT), not
     *  against anything this number bounds. */
    private static final double CLIMB_BLOCKS_PER_SECOND = 4.0;

    /** Vanilla's default forward binding, W: the rider presses it to walk the mount whose carrot he holds. */
    private static final int FORWARD_KEY = org.lwjgl.input.Keyboard.KEY_W;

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
        ClientWindow window = ClientWindow.open(bot(), REMOTE_MODEL_WINDOW, body);
        try {
            client.awaitField(mark, "remote_model_first_sample", "e", body, drawn, LINK_TICKS);
            step.ticks(MODEL_WINDOW_TICKS);
        } catch (AssertionError failure) {
            System.out.println("[field-model] missing sample for " + body + " client=" + bot().reportState()
                    + " entities=" + bot().reportEntities("", 64.0));
            throw failure;
        } finally {
            window.close();
        }
        String summary = Events.lastRecord(client.since(mark, "remote_model_window"));
        requireArranged("the model gate must have decided about this body in the window: " + summary,
                Reply.of(summary).integer("e") == body && Events.number(summary, "samples") > 0);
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
