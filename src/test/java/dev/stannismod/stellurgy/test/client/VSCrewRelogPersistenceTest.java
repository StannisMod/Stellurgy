package dev.stannismod.stellurgy.test.client;

import org.junit.FixMethodOrder;
import org.junit.Ignore;
import org.junit.Test;
import org.junit.runners.MethodSorters;
import org.lwjgl.input.Keyboard;


import dev.stannismod.stellurgy.test.DeckCapture;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.ShipAssembly;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.PilotSeat;
import dev.stannismod.stellurgy.test.RocketFixture;
import dev.stannismod.stellurgy.test.ShipIdentity;
import dev.stannismod.stellurgy.test.ShipBirth;
import dev.stannismod.stellurgy.test.Disposal;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.NotYetRed;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import dev.stannismod.stellurgy.test.contract.Wait;

/**
 * The relog-persistence contract of the ship-frame crew: a player who logs out standing ABOARD a
 * ship's deck logs back in ABOARD, at the same deck point, at any ship attitude - never handed to
 * world gravity while the capture re-seeds.
 *
 * <p>The subject is the HARD side of every axis this bug lives on: a real client player, captured
 * on the deck of an INVERTED ship (world gravity points away from the deck overhead, so any
 * un-captured tick starts a fall), across a REAL relog ({@code ClientBot.reconnect} - a full
 * server logout with player-data save and a fresh login, not a teleport).</p>
 *
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class VSCrewRelogPersistenceTest extends AbstractSharedVsClientTest {

    @Override
    protected String subsystem() {
        return "vs-crew-relog";
    }

    private static final String POS_X = "posX";
    private static final String POS_Y = "posY";
    private static final String POS_Z = "posZ";

    private static final String VARIANT = "with-pilot-deck";

    /**
     * THIS scenario's ship, by identity — read by {@code buildShip} off the assembly's own
     * {@code ship_spawned} record, and the address every later question and command uses. A
     * scenario that builds its own ship is told which ship that is; a radius bound would be a
     * mitigation rather than an identity, and these scenarios roll, hover and drop the ship on
     * purpose while a shared client always has a neighbour in candidacy.
     */
    private String scenarioShipId;

    /**
     * HOLD-5's initial-streaming handoff: the server has real geometry while the client's ship
     * manager has not admitted it yet. This region releases loading before the pending seed expires;
     * loss lasting beyond expiry and a client which never accepts are separate regions.
     */
    @Pins("HOLD-5")
    @RedWitness(member = "DeckBoarding#tryApplyPendingSeed",
            at = "boolean taken = DeckFrameTick.holdSeeded(body, slot.intentSequence, slot.shipId, slot.subX, slot.subY, slot.subZ, world);",
            replacedBy = "boolean taken = false;",
            fails = "the restore waiting for initial loading must capture on that craft", on = "2026-11-27")
    @RedWitness(member = "DeckHold#endHold",
            at = "noteIntentEnded(removed.body, removed.captureIntentSequence, outcome, reason);",
            replacedBy = "noteIntentEnded(removed.body, removed.captureIntentSequence + 1, outcome, reason);",
            fails = "the declared restore must have a terminal outcome for its delivered request", on = "2026-11-27")
    @RedWitness(member = "MixinClientMovementDeckOwner#stellurgy$captureDeckOwner",
            at = "DeckFrameTick.heldShipId(Minecraft.getMinecraft().player)", replacedBy = "null",
            fails = "a restored deck episode must finish the declared intent as taken", on = "2026-11-27")
    @RedWitness(member = "DeckBoarding#tryApplyPendingSeed",
            at = "noteSeedOutcome(body, slot.shipId, \"pending-field-data\"); return;",
            replacedBy = "noteSeedOutcome(body, slot.shipId, \"pending-field-data\");",
            fails = "the restore waiting for initial loading must capture on that craft", on = "2026-11-27")
    @Test
    public void aDeclaredRestoreCapturesWhenItsClientCanFinallyLoadTheShip() throws Exception {
        leaveTheAssemblyOutOfClientRange();
        String shipId = assembleServerCraft(site());
        ClientWindow loading = null;
        ClientWindow chunks = null;
        try {
            PilotSeat target = PilotSeat.byId(c -> read(c).raw(), 0, shipId)
                    .requireFound("the declared restore's actual destination deck");
            loading = ClientWindow.open(bot(),
                    dev.stannismod.stellurgy.test.trace.ShipLoadDecisionHold.class.getName());
            int cx = (int) Math.floor(target.seatX + 1.5) >> 4;
            int cz = (int) Math.floor(target.seatZ + 1.5) >> 4;
            chunks = ClientWindow.openWithFactory(bot(),
                    dev.stannismod.stellurgy.test.trace.ClientChunkArrivalHold.class.getName(),
                    "openAroundBlockCell", target.seatX + 1, target.seatZ + 1, 2);
            Events client = clientEvents();
            Events server = serverEvents();
            long receipt = client.mark();
            long declared = server.markInstrumented();
            Reply armed = Reply.of(arrange("stellurgytest player hold-on-deck " + shipId + " "
                    + (target.seatX + 1.5) + " " + (target.seatY + 0.1) + " "
                    + (target.seatZ + 1.5)).raw());
            scenario().requireArranged("the crossing-arrival entry must arm this craft's intent: " + armed,
                    armed.bool("ok") && armed.bool("held") && shipId.equals(armed.text("heldFor")));
            client.awaitRecordWithFields(receipt, "ship_frame_seed",
                    "the real restore must reach a client that has not loaded its craft",
                    CAPTURE_BUDGET_TICKS, "ship", shipId, "outcome", "pending-not-loaded");
            String arrived = client.awaitRecordWithFields(receipt, "deck_seed_arrived",
                    "the pending restore must belong to the actual delivered request",
                    CAPTURE_BUDGET_TICKS, "ship", shipId, "restore", "true");
            long request = Reply.of(arrived).longInteger("intent");
            client.awaitRecordWithFields(receipt, "client_chunk_held",
                    "the target chunk must actually be delayed independently of the ship object",
                    CAPTURE_BUDGET_TICKS, "cx", String.valueOf(cx), "cz", String.valueOf(cz));
            long resumed = client.mark();
            int skipped = Integer.parseInt(loading.call("release"));
            scenario().requireArranged("initial ship loading must actually have been deferred", skipped > 0);
            client.awaitRecordWithFields(resumed, "ship_loaded",
                    "the released client must load the intended craft", CAPTURE_BUDGET_TICKS,
                    "vsShip", shipId);
            client.awaitRecordWithFields(receipt, "ship_frame_seed",
                    "a loaded craft with missing field blocks must keep its restore pending",
                    CAPTURE_BUDGET_TICKS, "ship", shipId, "outcome", "pending-field-data");
            long released = client.mark();
            int delayed = Integer.parseInt(chunks.call("release"));
            scenario().requireArranged("the scenario must release real queued chunk packets", delayed > 0);
            client.awaitRecordWithFields(released, "client_chunk_released",
                    "the original chunk packets must be applied by the engine", CAPTURE_BUDGET_TICKS,
                    "packets", String.valueOf(delayed));
            client.awaitRecordWithFields(receipt, "ship_frame_seed",
                    "the restore waiting for initial loading must capture on that craft",
                    CAPTURE_BUDGET_TICKS, "ship", shipId, "outcome", "applied");
            ShipIdentity.awaitCaptureHeldBy(client, receipt, shipId,
                    "the client must actually own a deck episode after applying its restore",
                    CAPTURE_BUDGET_TICKS);
            String ended = server.awaitRecordWithFields(declared, "deck_hold_ended",
                    "the declared restore must have a terminal outcome for its delivered request",
                    HOLD_END_BUDGET_TICKS, "who", BOT, "intent", Long.toString(request));
            Reply terminal = Reply.of(ended);
            assertEquals("a restored deck episode must finish the declared intent as taken",
                    "taken", terminal.text("outcome"));
            assertEquals("the server terminal must name the same deck the client captured",
                    shipId, terminal.text("aboard"));
            DeckCapture actualServer = DeckCapture.read(c -> read(c).raw());
            assertTrue("the server must agree with the client's actual deck owner: " + actualServer,
                    actualServer.anchoredOn(shipId));
        } finally {
            try {
                if (chunks != null) {
                    chunks.close();
                }
                if (loading != null) {
                    loading.close();
                }
                act("stellurgytest player release");
            } finally {
                Disposal.ship(c -> arrange(c).raw(), serverEvents(), 0, shipId);
            }
        }
    }

    /** Admission at the built-in field edge; subsequent airborne motion is a separate contract. */
    @Pins({"CREW-C17", "HOLD-5"})
    @RedWitness(member = "VSBridge#shipBlocksWithinDistance",
            at = "double radiusSquared = radiusBlocks * radiusBlocks;",
            replacedBy = "double radiusSquared = 3.24;",
            fails = "the built-in field must accept restore points through radius 2 and refuse beyond it",
            on = "2026-11-27")
    @RedWitness(member = "VSBridge#shipBlocksWithinDistance",
            at = "double radiusSquared = radiusBlocks * radiusBlocks;",
            replacedBy = "double radiusSquared = 4.84;",
            fails = "the built-in field must accept restore points through radius 2 and refuse beyond it",
            on = "2026-11-27")
    @RedWitness(member = "VSBridge#shipBlocksWithinDistance",
            at = "if (dx * dx + dy * dy + dz * dz > radiusSquared) continue;",
            replacedBy = "if (dx * dx + dy * dy + dz * dz >= radiusSquared) continue;",
            fails = "the built-in field must accept restore points through radius 2 and refuse beyond it",
            on = "2026-11-27")
    @Test
    public void aDeclaredRestoreUsesTheTwoBlockFieldBoundary() throws Exception {
        Events client = clientEvents();
        long loading = client.mark();
        buildShip(site());
        String ship = scenarioShipId;
        try {
            client.awaitRecordWithFields(loading, "ship_loaded",
                    "the boundary experiment needs its actual loaded craft", CAPTURE_BUDGET_TICKS,
                    "vsShip", ship);
            PilotSeat seat = PilotSeat.byId(c -> read(c).raw(), 0, ship)
                    .requireFound("the seat locates the floor in the craft frame");
            Reply floor = Reply.of(read("stellurgytest block at 0 " + (seat.seatX + 2) + " "
                    + (seat.seatY - 1) + " " + (seat.seatZ + 2)).raw());
            scenario().requireArranged("the boundary points must be above a real full floor cell: " + floor,
                    "minecraft:iron_block".equals(floor.text("block")));
            // The centre column is horizontally sqrt(1.5^2 + 1.5^2) away, beyond radius 2.
            // Everything else above this corner that could reach the points must actually be air.
            for (int dx = 0; dx <= 4; dx++) {
                for (int dz = 0; dz <= 4; dz++) {
                    if (dx != 0 || dz != 0) {
                        for (int dy = 0; dy <= 4; dy++) {
                            Reply cell = Reply.of(read("stellurgytest block at 0 " + (seat.seatX + dx)
                                    + " " + (seat.seatY + dy) + " " + (seat.seatZ + dz)).raw());
                            scenario().requireArranged("another block must not shorten the measured floor distance: "
                                    + cell, cell.bool("isAir"));
                        }
                    }
                }
            }
            restoreAtFieldBoundary(ship, seat, 1.9, "applied");
            restoreAtFieldBoundary(ship, seat, 2.0, "applied");
            restoreAtFieldBoundary(ship, seat, 2.1, "refused-by-deck");
        } finally {
            try {
                act("stellurgytest player release");
            } finally {
                Disposal.ship(c -> arrange(c).raw(), serverEvents(), 0, ship);
            }
        }
    }

    private void restoreAtFieldBoundary(String ship, PilotSeat seat, double distanceAboveFloor,
                                        String expectedOutcome) throws Exception {
        Events client = clientEvents();
        long receipt = client.mark();
        Reply armed = Reply.of(arrange("stellurgytest player hold-on-deck " + ship + " "
                + (seat.seatX + 2.5) + " " + (seat.seatY + distanceAboveFloor) + " "
                + (seat.seatZ + 2.5)).raw());
        scenario().requireArranged("the boundary restore must use a real server intent: " + armed,
                armed.bool("held") && ship.equals(armed.text("heldFor")));
        client.awaitRecordWithFields(receipt, "deck_seed_arrived",
                "the boundary restore must reach this client", CAPTURE_BUDGET_TICKS,
                "ship", ship, "restore", "true");
        String decisions = client.awaitMatching(receipt, "ship_frame_seed",
                history -> !Events.recordsWhereAll(history, "ship", ship, "outcome", "applied").isEmpty()
                        || !Events.recordsWhereAll(history, "ship", ship, "outcome", "refused-by-deck").isEmpty(),
                "an applied or refused decision", "the loaded field must decide the boundary restore",
                CAPTURE_BUDGET_TICKS);
        assertTrue("the built-in field must accept restore points through radius 2 and refuse beyond it: distance="
                        + distanceAboveFloor + " expected=" + expectedOutcome + " decisions=" + decisions,
                !Events.recordsWhereAll(decisions, "ship", ship, "outcome", expectedOutcome).isEmpty());
    }

    /** A loaded craft can still refuse a restore point outside its field; re-sends cannot keep it alive. */
    @Pins({"HOLD-4", "HOLD-5"})
    @RedWitness(member = "DeckFrameTick#holdSeeded",
            at = "|| !DeckBoarding.craftFieldReaches(entity, shipId, new double[]{subX, subY, subZ})",
            replacedBy = "", fails = "the loaded client must refuse the out-of-field restore", on = "2026-11-27")
    @RedWitness(member = "DeckHold#onPlayerTick", at = "if (--hold.ticksLeft <= 0) {",
            replacedBy = "if (Boolean.FALSE) {", fails = "the server must end the request its loaded client refused",
            on = "2026-11-27")
    @Test
    public void aLoadedClientRefusesAnOutOfFieldRestoreAndItsServerRequestEnds() throws Exception {
        Events client = clientEvents();
        Events server = serverEvents();
        long loading = client.mark();
        buildShip(site());
        client.awaitRecordWithFields(loading, "ship_loaded",
                "this refusal must be decided by a client that already loaded its craft",
                CAPTURE_BUDGET_TICKS, "vsShip", scenarioShipId);
        PilotSeat seat = PilotSeat.byId(c -> read(c).raw(), 0, scenarioShipId)
                .requireFound("the loaded craft whose old deck point is no longer in its field");
        int body = DeckCapture.read(c -> read(c).raw()).entityId;
        String recorder = dev.stannismod.stellurgy.test.trace.MovementExchangeWindow.class.getName();
        int clientWindow = bot().invokeStaticInt(recorder, "openClient").get("returned").getAsInt();
        int serverWindow = -1;
        try {
            serverWindow = Reply.of(read("stellurgytest invoke-static " + recorder + " openServer 0 " + body)
                    .raw()).integer("returned");
            long receipt = client.mark();
            long declared = server.markInstrumented();
            // A 30-block offset is outside this 5x5 fixture and its radius-2 field, still in client range.
            Reply armed = Reply.of(arrange("stellurgytest player hold-on-deck " + scenarioShipId + " "
                    + (seat.seatX + 30.5) + " " + (seat.seatY + 0.1) + " " + (seat.seatZ + 1.5)).raw());
            scenario().requireArranged("the real server intent must be armed: " + armed,
                    armed.bool("ok") && armed.bool("held") && scenarioShipId.equals(armed.text("heldFor")));
            Reply delivered = Reply.of(client.awaitRecordWithFields(receipt, "deck_seed_arrived",
                    "the restore must reach its actual loaded client", CAPTURE_BUDGET_TICKS,
                    "ship", scenarioShipId, "restore", "true"));
            long request = delivered.longInteger("intent");
            Reply refused = Reply.of(client.awaitRecordWithFields(receipt, "ship_frame_seed",
                    "the loaded client must refuse the out-of-field restore", CAPTURE_BUDGET_TICKS,
                    "ship", scenarioShipId, "outcome", "refused-by-deck"));
            Reply first = Reply.of(client.awaitRecordWithFields(receipt, "first_refused_movement_sent",
                    "the first movement after actual refusal must be observed", CAPTURE_BUDGET_TICKS,
                    "ship", scenarioShipId));
            scenario().requireArranged("the first refusal exchange must have unique movement metadata: " + first,
                    first.bool("unique"));
            assertTrue("the refusing client must send WORLD ownership: " + first,
                    first.text("wire").startsWith("null|")
                            && new com.google.gson.JsonParser().parse(first.raw()).getAsJsonObject()
                                    .get("aboard").isJsonNull());
            Reply received = Reply.of(server.awaitRecordWithFields(declared, "movement_exchange_received",
                    "the server must process that exact first refusal packet", CAPTURE_BUDGET_TICKS,
                    "wire", first.text("wire")));
            assertTrue("the first refusal exchange must leave the server in WORLD: " + received,
                    received.bool("ownerKnown")
                            && new com.google.gson.JsonParser().parse(received.raw()).getAsJsonObject()
                                    .get("aboard").isJsonNull()
                            && new com.google.gson.JsonParser().parse(received.raw()).getAsJsonObject()
                                    .get("declaredOwner").isJsonNull());
            Reply terminal = Reply.of(server.awaitRecordWithFields(declared, "deck_hold_ended",
                    "the server must end the request its loaded client refused", HOLD_END_BUDGET_TICKS,
                    "who", BOT, "intent", String.valueOf(request)));
            assertEquals("the refused server request must reach its give-up outcome", "expired", terminal.text("outcome"));
            String outcomes = client.since(refused.longInteger("seq"), "ship_frame_seed");
            Events.assertInstrumentRan(outcomes, "deck_seed_events", "the refused client's subsequent copies");
            java.util.List<String> retained = Events.records(outcomes);
            scenario().requireArranged("the complete suffix must retain the actual refusal: " + outcomes,
                    !retained.isEmpty() && Reply.of(retained.get(0)).longInteger("seq") == refused.longInteger("seq"));
            assertEquals("re-sends must not give a refused client request another ending", 1,
                    Events.recordsWhereAll(outcomes, "ship", scenarioShipId, "outcome", "refused-by-deck").size());
            assertTrue("the refused request must never apply through a later copy: " + outcomes,
                    Events.recordsWhereAll(outcomes, "ship", scenarioShipId, "outcome", "applied").isEmpty());
            Reply live = Reply.of(read("stellurgytest player deck-hold").raw());
            DeckCapture actual = DeckCapture.read(c -> read(c).raw());
            assertTrue("a loaded client refusal must leave no live server intent or deck owner: " + live + actual,
                    !live.bool("held") && !actual.alreadyTracked);
        } finally {
            try {
                bot().invokeStaticInt(recorder, "closeClient", clientWindow);
                if (serverWindow >= 0) {
                    read("stellurgytest invoke-static " + recorder + " closeServer " + serverWindow);
                }
            } finally {
                act("stellurgytest player release");
            }
        }
    }

    /**
     * The client never loads this craft during the request's lifetime. Once its real pending
     * request expires, a server-only deck episode cannot remain the player's movement owner.
     * The first post-expiry send is correlated by unchanged metadata. A duplicate earlier payload
     * refuses the premise rather than substituting a later packet. Later loading and an actual
     * copy of the ended request must not revive that old promise.
     */
    @Pins({"HOLD-4", "HOLD-5"})
    @RedWitness(member = "DeckBoarding#installPendingSeed",
            at = "if (slot != null && intentSequence <= slot.intentSequence) {",
            replacedBy = "if (slot != null && (intentSequence < slot.intentSequence || intentSequence == slot.intentSequence && !slot.ended)) {",
            fails = "late loading must not let an expired request recapture its body", on = "2026-11-27")
    @RedWitness(member = "MixinNetHandlerDeckMovementBound#stellurgyDeckMovementBound",
            at = "DeckFrameTick.acceptClientOwner(subject, ((DeckMovementPacket) packet).stellurgy$deckOwnerShipId());",
            replacedBy = "", fails = "the first post-expiry movement exchange must agree with the unheld client",
            on = "2026-11-27")
    @Test
    @Wait(shape = Wait.Shape.STIMULUS, at = "bot().waitWorldTicks(80);",
            why = "ordinary forward input carries the unheld player away before late loading; displacement is measured separately")
    @Wait(shape = Wait.Shape.STIMULUS, at = "bot().holdKey(Keyboard.KEY_W);",
            why = "the unheld player walks away under normal input before the old craft loads")
    public void aRestoreThatExpiresBeforeClientLoadingDoesNotLeaveAServerOnlyDeckOwner() throws Exception {
        leaveTheAssemblyOutOfClientRange();
        String waitingFor = assembleServerCraft(site());
        ClientWindow deferred = ClientWindow.open(bot(),
                dev.stannismod.stellurgy.test.trace.ShipLoadDecisionHold.class.getName());
        String recorder = dev.stannismod.stellurgy.test.trace.MovementExchangeWindow.class.getName();
        int clientRecording = -1;
        int serverRecording = -1;
        try {
            int body = DeckCapture.read(c -> read(c).raw()).entityId;
            clientRecording = bot().invokeStaticInt(recorder, "openClient").get("returned").getAsInt();
            serverRecording = Reply.of(read("stellurgytest invoke-static " + recorder
                    + " openServer 0 " + body).raw()).integer("returned");
            PilotSeat seat = PilotSeat.byId(c -> read(c).raw(), 0, waitingFor)
                    .requireFound("the deck whose client loading will remain deferred until expiry");
            Events client = clientEvents();
            Events server = serverEvents();
            long initialClient = client.mark();
            long initialServer = server.markInstrumented();
            Reply promise = Reply.of(arrange("stellurgytest player hold-on-deck " + waitingFor + " "
                    + (seat.seatX + 1.5) + " " + (seat.seatY + 0.1) + " " + (seat.seatZ + 1.5)).raw());
            scenario().requireArranged("this request must start as an actual declared hold: " + promise,
                    promise.bool("ok") && promise.bool("held")
                            && waitingFor.equals(promise.text("heldFor")));
            client.awaitRecordWithFields(initialClient, "ship_frame_seed",
                    "the client must receive the restore without its ship being loaded",
                    CAPTURE_BUDGET_TICKS, "ship", waitingFor, "outcome", "pending-not-loaded");
            Reply expiry = Reply.of(client.awaitRecordWithFields(initialClient, "ship_frame_seed",
                    "the unaccepted restore must actually reach its client expiry",
                    2 * HOLD_END_BUDGET_TICKS, "ship", waitingFor, "outcome", "expired"));
            Reply first = Reply.of(client.awaitRecordWithFields(initialClient, "first_expired_movement_sent",
                    "the actual first movement send after expiry must be observed", CAPTURE_BUDGET_TICKS,
                    "ship", waitingFor));
            scenario().requireArranged("the first post-expiry metadata must identify one exchange: " + first,
                    first.bool("unique"));
            assertTrue("the first post-expiry client packet must come from an unheld body: " + first,
                    new com.google.gson.JsonParser().parse(first.raw()).getAsJsonObject()
                            .get("aboard").isJsonNull());
            String wire = first.text("wire");
            String handled = server.awaitMatching(initialServer, "movement_exchange_received",
                    history -> !Events.recordsWhereAll(history, "wire", wire).isEmpty(),
                    "the exact unchanged movement metadata of the first post-expiry send",
                    "the server must process the actual first post-expiry movement packet", CAPTURE_BUDGET_TICKS);
            Reply received = Reply.of(Events.recordsWhereAll(handled, "wire", wire).get(0));
            assertTrue("the first post-expiry movement exchange must agree with the unheld client: "
                            + received + " | client first: " + first,
                    new com.google.gson.JsonParser().parse(received.raw()).getAsJsonObject()
                            .get("aboard").isJsonNull());
            String clientEntries = client.since(initialClient, "deck_entered");
            Events.assertInstrumentRan(clientEntries, "deck_capture_events",
                    "no client deck owner during deferred initial loading");
            scenario().requireArranged("the client must never have acquired the unloaded deck: " + clientEntries,
                    Events.recordsWhereAll(clientEntries, "who", BOT, "ship", waitingFor).isEmpty());
            DeckCapture after = DeckCapture.read(c -> read(c).raw());
            assertTrue("the server must relinquish the owner its client never acquired: " + after,
                    !after.alreadyTracked);
            String delivered = client.awaitRecordWithFields(initialClient, "deck_seed_arrived",
                    "the late copy must retain the original delivered identity", CAPTURE_BUDGET_TICKS,
                    "ship", waitingFor, "restore", "true");
            long request = Reply.of(delivered).longInteger("intent");
            com.google.gson.JsonObject beforeWalk = bot().reportState();
            bot().holdKey(Keyboard.KEY_W);
            try {
                bot().waitWorldTicks(80);
            } finally {
                bot().releaseKey(Keyboard.KEY_W);
            }
            com.google.gson.JsonObject afterWalk = bot().reportState();
            double walked = Math.hypot(afterWalk.get("playerX").getAsDouble() - beforeWalk.get("playerX").getAsDouble(),
                    afterWalk.get("playerZ").getAsDouble() - beforeWalk.get("playerZ").getAsDouble());
            // The fixture spans 5x5 horizontally: its diagonal, field radius 2 and body margin fit inside 10.
            scenario().requireArranged("the ordinary walk must clear the unloaded craft's capture region: " + walked,
                    walked > 10.0);
            long loading = client.mark();
            int skipped = Integer.parseInt(deferred.call("release"));
            scenario().requireArranged("initial loading must really have stayed deferred through expiry", skipped > 0);
            client.awaitRecordWithFields(loading, "ship_loaded",
                    "the craft must actually load after this request expired", CAPTURE_BUDGET_TICKS,
                    "vsShip", waitingFor);
            String beforeCopy = client.since(initialClient, "deck_entered");
            scenario().requireArranged("late loading must find this body outside natural deck capture: " + beforeCopy,
                    Events.recordsWhereAll(beforeCopy, "who", BOT, "ship", waitingFor).isEmpty()
                            && Events.droppedOf(beforeCopy, "deck_entered") == 0);
            long copied = resendRestoreSeed(waitingFor, initialClient);
            String completed = client.awaitRecordWithFields(copied, "deck_seed_handled",
                    "the loaded client must finish handling the actual old copy", CAPTURE_BUDGET_TICKS,
                    "ship", waitingFor, "intent", String.valueOf(request), "recipientMatches", "true");
            assertTrue("late loading must not let an expired request recapture its body: " + completed,
                    new com.google.gson.JsonParser().parse(completed).getAsJsonObject().get("aboard").isJsonNull());
            String outcomes = client.since(expiry.longInteger("seq"), "ship_frame_seed");
            Events.assertInstrumentRan(outcomes, "deck_seed_events", "the ended request after late loading");
            // The ring may have lost old pending retries. Retaining expiry proves this later suffix is complete.
            java.util.List<String> retained = Events.records(outcomes);
            scenario().requireArranged("the complete terminal suffix must still start at the observed expiry: " + outcomes,
                    !retained.isEmpty() && Reply.of(retained.get(0)).longInteger("seq") == expiry.longInteger("seq"));
            assertEquals("the late-loaded expired request must keep one expiry and no application", 1,
                    Events.recordsWhereAll(outcomes, "ship", waitingFor, "outcome", "expired").size());
            assertTrue("the late-loaded expired request must keep one expiry and no application: " + outcomes,
                    Events.recordsWhereAll(outcomes, "ship", waitingFor, "outcome", "applied").isEmpty());
        } finally {
            try {
                if (clientRecording >= 0) {
                    bot().invokeStaticInt(recorder, "closeClient", clientRecording);
                }
                if (serverRecording >= 0) {
                    read("stellurgytest invoke-static " + recorder + " closeServer " + serverRecording);
                }
                deferred.close();
                act("stellurgytest player release");
            } finally {
                Disposal.ship(c -> arrange(c).raw(), serverEvents(), 0, waitingFor);
            }
        }
    }

    @Pins({"HOLD-2", "HOLD-4"})
    @RedWitness(member = "DeckBoarding#finishPendingSeed",
            at = "noteSeedOutcome(body, slot.shipId, outcome);", replacedBy = "",
            fails = "death must record the pending seed's VOID outcome", on = "2026-11-27")
    @RedWitness(member = "DeckBoarding#finishDeadSeed", at = "finishPendingSeed(body, slot, \"void-dead\");",
            replacedBy = "finishPendingSeed(body, slot, \"void-dead\"); pendingSeedsIn(body.world).remove(slot);",
            fails = "the pending seed must end only once while the dead client keeps ticking", on = "2026-11-27")
    @RedWitness(member = "DeckBoarding#pendingSeedOf", at = "owner == body", replacedBy = "owner.equals(body)",
            fails = "the client must actually wait for this craft", on = "2026-11-27")
    @Test
    public void aPendingRestoreSeedEndsOnceWhenItsPlayerDies() throws Exception {
        leaveTheAssemblyOutOfClientRange();
        String shipId = assembleServerCraft(site());
        long seed = sendPendingRestore(shipId);
        long screen = clientEvents().mark();
        try {
            Reply killed = Reply.of(arrange("stellurgytest player set-health 0").raw());
            scenario().requireArranged("the pending seed's body must reach zero health: " + killed,
                    killed.bool("ok") && killed.number("health") == 0);
            clientEvents().awaitRecordWithFields(seed, "ship_frame_seed",
                    "death must record the pending seed's VOID outcome", 100,
                    "ship", shipId, "outcome", "void-dead");
            long resent = resendRestoreSeed(shipId, seed);
            clientEvents().awaitRecordWithFields(resent, "deck_seed_arrived",
                    "the dead client must receive a real re-send of the same request", 100, "ship", shipId);
            clientEvents().await(screen, "death_screen_ready", "the dead client must continue to its ready screen", 100);
            java.util.List<String> ends = Events.recordsWhereAll(clientEvents().since(seed, "ship_frame_seed"),
                    "ship", shipId, "outcome", "void-dead");
            assertEquals("the pending seed must end only once while the dead client keeps ticking", 1, ends.size());
        } finally {
            try {
                respawnSharedAccount(screen, 0);
                long fresh = sendPendingRestore(shipId);
                clientEvents().awaitRecordWithFields(fresh, "ship_frame_seed",
                        "the respawned body's own new request must reach its own end", 100,
                        "ship", shipId, "outcome", "expired");
            } finally {
                Disposal.ship(c -> arrange(c).raw(), serverEvents(), 0, shipId);
            }
        }
    }

    @Pins("HOLD-4")
    @RedWitness(member = "DeckBoarding#finishPendingSeed",
            at = "noteSeedOutcome(body, slot.shipId, outcome);",
            replacedBy = "", fails = "replacement must record the previous pending seed's VOID outcome",
            on = "2026-11-27")
    @RedWitness(member = "DeckBoarding#installPendingSeed",
            at = "intentSequence <= slot.intentSequence", replacedBy = "intentSequence == slot.intentSequence",
            fails = "an older replaced request must not open another pending wait", on = "2026-11-27")
    @Test
    public void aNewPendingRestoreEndsTheUnfinishedOneItReplaces() throws Exception {
        leaveTheAssemblyOutOfClientRange();
        String first = assembleServerCraft(site());
        String second = null;
        try {
            int halo = 2;
            second = assembleServerCraft(plot().siteAt(
                    dev.stannismod.stellurgy.test.Plot.FIXTURE_INSET + FixtureSite.PAD + 2 * halo + 1,
                    dev.stannismod.stellurgy.test.Plot.FIXTURE_INSET));
            long seed = sendPendingRestore(first);
            sendPendingRestore(second);
            clientEvents().awaitRecordWithFields(seed, "ship_frame_seed",
                    "replacement must record the previous pending seed's VOID outcome", 100,
                    "ship", first, "outcome", "void-replaced");
            java.util.List<String> ends = Events.recordsWhereAll(clientEvents().since(seed, "ship_frame_seed"),
                    "ship", first, "outcome", "void-replaced");
            assertEquals("the replaced pending seed must have one terminal outcome", 1, ends.size());
            long resent = resendRestoreSeed(first, seed);
            clientEvents().awaitRecordWithFields(resent, "deck_seed_arrived",
                    "the replaced request must really be delivered after its successor", 100, "ship", first);
            assertEquals("an older replaced request must not open another pending wait", 0,
                    Events.recordsWhereAll(clientEvents().since(resent, "ship_frame_seed"),
                            "ship", first, "outcome", "pending-not-loaded").size());
        } finally {
            try {
                if (second != null) {
                    Disposal.ship(c -> arrange(c).raw(), serverEvents(), 0, second);
                }
            } finally {
                Disposal.ship(c -> arrange(c).raw(), serverEvents(), 0, first);
            }
        }
    }

    @Pins("HOLD-4")
    @RedWitness(member = "DeckBoarding#tryApplyPendingSeed",
            at = "finishPendingSeed(body, slot, \"expired\");",
            replacedBy = "pendingSeedsIn(body.world).remove(slot); noteSeedOutcome(body, slot.shipId, \"expired\");",
            fails = "a delivered copy of an expired request must not open another pending wait", on = "2026-11-27")
    @Test
    public void anExpiredPendingRestoreDoesNotStartAgainWhenItsRequestIsDeliveredAgain() throws Exception {
        leaveTheAssemblyOutOfClientRange();
        String shipId = assembleServerCraft(site());
        try {
            long seed = sendPendingRestore(shipId);
            clientEvents().awaitRecordWithFields(seed, "ship_frame_seed",
                    "the unresolved restore must reach its EXPIRED outcome", 100,
                    "ship", shipId, "outcome", "expired");
            long resent = resendRestoreSeed(shipId, seed);
            clientEvents().awaitRecordWithFields(resent, "deck_seed_arrived",
                    "the expired request must actually be delivered again", 100, "ship", shipId);
            assertEquals("a delivered copy of an expired request must not open another pending wait", 0,
                    Events.recordsWhereAll(clientEvents().since(resent, "ship_frame_seed"),
                            "ship", shipId, "outcome", "pending-not-loaded").size());
            assertEquals("the expired intent must have exactly one terminal outcome", 1,
                    Events.recordsWhereAll(clientEvents().since(seed, "ship_frame_seed"),
                            "ship", shipId, "outcome", "expired").size());
            long fresh = sendPendingRestore(shipId);
            clientEvents().awaitRecordWithFields(fresh, "ship_frame_seed",
                    "a new request for the same craft must still be allowed and reach its own end", 100,
                    "ship", shipId, "outcome", "expired");
            assertEquals("the two distinct intents must each end once", 2,
                    Events.recordsWhereAll(clientEvents().since(seed, "ship_frame_seed"),
                            "ship", shipId, "outcome", "expired").size());
        } finally {
            Disposal.ship(c -> arrange(c).raw(), serverEvents(), 0, shipId);
        }
    }

    @Pins("HOLD-4")
    @RedWitness(member = "DeckBoarding#onWorldUnload",
            at = "finishPendingSeed(body, slot, \"void-world-unloaded\");", replacedBy = "",
            fails = "world unload must record the pending restore's VOID outcome", on = "2026-11-27")
    @RedWitness(member = "DeckBoarding#finishPendingSeed", at = "if (!slot.ended)", replacedBy = "if (Boolean.TRUE)",
            fails = "an already expired request must not gain another terminal outcome on unload", on = "2026-11-27")
    @Test
    public void aPendingRestoreEndsOnceWhenItsWorldUnloads() throws Exception {
        leaveTheAssemblyOutOfClientRange();
        String shipId = assembleServerCraft(site());
        try {
            long seed = sendPendingRestore(shipId);
            long reconnect = clientEvents().mark();
            bot().reconnect();
            bot().waitForWorld();
            clientEvents().await(reconnect, "client_dimension_changed",
                    "the reconnect must install an actual new client world", 200);
            clientEvents().awaitRecordWithFields(seed, "ship_frame_seed",
                    "world unload must record the pending restore's VOID outcome", 100,
                    "ship", shipId, "outcome", "void-world-unloaded");
            assertEquals("the outgoing world's intent must end once across reconnect", 1,
                    Events.recordsWhereAll(clientEvents().since(seed, "ship_frame_seed"),
                            "ship", shipId, "outcome", "void-world-unloaded").size());
            long fresh = sendPendingRestore(shipId);
            clientEvents().awaitRecordWithFields(fresh, "ship_frame_seed",
                    "the new world's request must have its own lifetime", 100,
                    "ship", shipId, "outcome", "expired");
            long expiredWorld = clientEvents().mark();
            bot().reconnect();
            bot().waitForWorld();
            clientEvents().await(expiredWorld, "client_dimension_changed",
                    "the expired request's world must actually unload too", 200);
            assertEquals("an already expired request must not gain another terminal outcome on unload", 1,
                    Events.recordsWhereAll(clientEvents().since(seed, "ship_frame_seed"),
                            "ship", shipId, "outcome", "void-world-unloaded").size());
        } finally {
            Disposal.ship(c -> arrange(c).raw(), serverEvents(), 0, shipId);
        }
    }

    @Pins("HOLD-2")
    @RedWitness(member = "MixinNetHandlerClientTeleportCount#stellurgy$countTeleport",
            at = "if (automatic == null || !automatic)", replacedBy = "if (Boolean.FALSE)",
            fails = "a new foreign teleport to the previous client target must void its pending restore",
            on = "2026-11-27")
    @Test
    public void aForeignTeleportToThePreviousClientTargetVoidsAPendingRestore() throws Exception {
        FixtureSite assembly = site();
        int floorX = assembly.x + 600;
        int floorZ = assembly.z + 600;
        Reply floor = Reply.of(arrange("stellurgytest fill 0 " + (floorX - 2) + " 119 " + (floorZ - 2) + " "
                + (floorX + 2) + " 119 " + (floorZ + 2) + " minecraft:stone").raw());
        scenario().requireArranged("the distant floor must actually be placed: " + floor, floor.ok());
        double targetX = floorX + 0.5;
        double targetZ = floorZ + 0.5;
        standOnFloorTheClientHolds(targetX, 120.0, targetZ, 0f, 0f,
                "the initial placement must use a floor the client has outside craft streaming range");
        double[] point = clientPos();
        scenario().requireArranged("the body must stand on the floor at the first teleport's exact target: "
                        + java.util.Arrays.toString(point),
                point[0] == targetX && point[1] == 120.0 && point[2] == targetZ);
        String shipId = assembleServerCraft(assembly);
        try {
            long seed = sendPendingRestore(shipId);
            arrange("tp @a " + targetX + " 120 " + targetZ);
            clientEvents().awaitRecordWithFields(seed, "ship_frame_seed",
                    "a new foreign teleport to the previous client target must void its pending restore",
                    100, "ship", shipId, "outcome", "void-teleported");
        } finally {
            Disposal.ship(c -> arrange(c).raw(), serverEvents(), 0, shipId);
        }
    }

    /** Keep the real client outside the assembly's chunk range; the pending-not-loaded edge proves it. */
    private void leaveTheAssemblyOutOfClientRange() throws Exception {
        FixtureSite assembly = site();
        long away = clientEvents().mark();
        arrange("tp @a " + (assembly.x + 600) + " 120 " + (assembly.z + 600));
        awaitClientPlacedNear(away, assembly.x + 600, assembly.z + 600,
                "the observer must leave before a server-only craft is assembled");
    }

    /** Assemble real server geometry without taking the client to the ship's blocks. */
    private String assembleServerCraft(FixtureSite assembly) throws Exception {
        int[] builder = RocketFixture.placeAt(assembly, c -> arrange(c).raw(), VARIANT, 2, 12,
                "the server-side craft and assembly tower, with no body or rolling envelope");
        Events events = serverEvents();
        long pressed = events.markInstrumented();
        String reply = act("stellurgytest rocket assemble 0 " + builder[0] + " " + builder[1] + " " + builder[2]).raw();
        ShipBirth birth = ShipBirth.ofPress(events, pressed, 0, builder, reply, 200,
                "the actual server craft a client seed will wait for");
        birth.awaitUsable(c -> read(c).raw(), events, 200);
        return birth.physicsId;
    }

    /** Send through the real packet handler and await the client's positive unresolved-slot observation. */
    private long sendPendingRestore(String shipId) throws Exception {
        long seed = sendRestoreSeed(shipId);
        clientEvents().awaitRecordWithFields(seed, "ship_frame_seed", "the client must actually wait for this craft",
                100, "ship", shipId, "outcome", "pending-not-loaded");
        return seed;
    }

    private long sendRestoreSeed(String shipId) throws Exception {
        PilotSeat seat = PilotSeat.byId(c -> read(c).raw(), 0, shipId)
                .requireFound("the actual server-side deck point of the pending request");
        long seed = clientEvents().mark();
        Reply sent = Reply.of(act("stellurgytest player send-restore-seed " + shipId + " "
                + (seat.seatX + 1.5) + " " + (seat.seatY + 0.1) + " " + (seat.seatZ + 1.5)).raw());
        scenario().requireArranged("the ordinary restore packet must be sent: " + sent, sent.bool("ok"));
        return seed;
    }

    private long resendRestoreSeed(String shipId, long originalMark) throws Exception {
        String original = clientEvents().awaitRecordWithFields(originalMark, "deck_seed_arrived",
                "the re-send must name the request this client actually received", 100, "ship", shipId);
        long intent = (long) Events.number(original, "intent");
        PilotSeat seat = PilotSeat.byId(c -> read(c).raw(), 0, shipId)
                .requireFound("the original restore target");
        long resent = clientEvents().mark();
        Reply sent = Reply.of(act("stellurgytest player send-restore-seed " + shipId + " "
                + (seat.seatX + 1.5) + " " + (seat.seatY + 0.1) + " " + (seat.seatZ + 1.5)
                + " " + intent).raw());
        scenario().requireArranged("the same request must be re-sent: " + sent,
                sent.bool("ok") && sent.number("intent") == intent);
        return resent;
    }

    /** Recovery creates a real new player entity and leaves the shared account usable. */
    private void respawnSharedAccount(long screen, int dimension) throws Exception {
        clientEvents().await(screen, "death_screen_ready", "the real respawn button must be enabled", 100);
        long respawn = clientEvents().mark();
        bot().clickButtonById(0);
        awaitClientDim(respawn, dimension, "the client must receive its respawn");
        Reply living = Reply.of(read("stellurgytest player deck-hold").raw());
        scenario().requireArranged("the shared account must have a new living body: " + living,
                living.bool("alive") && !living.bool("held"));
    }

    /** HOLD-2 applies while a crossing's departure intent has no ship to resolve against. */
    @Pins("HOLD-2")
    @RedWitness(member = "DeckHold#onPlayerTick", at = "if (!hold.stillFor(player))",
            replacedBy = "if (Boolean.FALSE)", fails = "a foreign teleport must void the unresolved hold",
            on = "2026-11-27")
    @Test
    public void aForeignTeleportVoidsAnUnresolvedDeclaredHold() throws Exception {
        Events events = serverEvents();
        Reply before = armUnresolvedHold(events);
        long foreign = events.mark();
        arrange("tp @a " + before.number("posX") + " " + (before.number("posY") + 10)
                + " " + before.number("posZ"));
        events.awaitRecordWithFields(foreign, "deck_hold_ended",
                "a foreign teleport must void the unresolved hold", 40, "who", BOT, "why", "void");
        Reply after = Reply.of(read("stellurgytest player deck-hold").raw());
        assertTrue("the foreign teleport must leave no live unresolved intent: " + after,
                !after.bool("held"));
        scenario().requireArranged("the actual server teleport must have advanced its body stamp: " + after,
                after.integer("teleports") > before.integer("teleports"));
    }

    @Pins("HOLD-2")
    @RedWitness(member = "MixinNetHandlerServerTeleportCount#stellurgy$countTeleport",
            at = "if (player != null && stellurgy$automaticTeleportDepth == 0)",
            replacedBy = "if (player != null && stellurgy$automaticTeleportDepth == 0"
                    + " && (x != player.posX || y != player.posY || z != player.posZ))",
            fails = "a foreign teleport to the same point must void the unresolved hold", on = "2026-11-27")
    @Test
    public void aForeignTeleportToTheSamePointVoidsAnUnresolvedDeclaredHold() throws Exception {
        Events events = serverEvents();
        Reply before = armUnresolvedHold(events);
        try {
            long foreign = events.mark();
            arrange("tp " + BOT + " " + BOT);
            events.awaitRecordWithFields(foreign, "deck_hold_ended",
                    "a foreign teleport to the same point must void the unresolved hold", 40,
                    "who", BOT, "why", "void");
            Reply after = Reply.of(read("stellurgytest player deck-hold").raw());
            assertTrue("the deliberate same-point teleport must leave no old intent: " + after,
                    !after.bool("held"));
            scenario().requireArranged("the new foreign teleport must advance the body stamp: " + after,
                    after.integer("teleports") > before.integer("teleports"));
        } finally {
            act("stellurgytest player release");
        }
    }

    @Pins({"HOLD-2", "HOLD-7"})
    @RedWitness(member = "DeckHold#onPlayerTick", at = "if (!hold.stillFor(player))",
            replacedBy = "if (Boolean.FALSE)", fails = "a new mount must void the unresolved hold",
            on = "2026-11-27")
    @Test
    public void aNewMountVoidsAnUnresolvedDeclaredHold() throws Exception {
        Events events = serverEvents();
        Reply before = armUnresolvedHold(events);
        int boat = -1;
        try {
            Reply spawned = Reply.of(arrange("stellurgytest vs drop-entity " + before.integer("dim")
                    + " minecraft:boat " + before.number("posX") + " " + before.number("posY")
                    + " " + before.number("posZ")).raw());
            scenario().requireArranged("the independent mount must exist: " + spawned,
                    spawned.bool("ok") && spawned.bool("found"));
            boat = spawned.integer("entityId");
            long mounted = events.mark();
            Reply seated = Reply.of(arrange("stellurgytest player mount-entity " + boat).raw());
            scenario().requireArranged("the player must actually mount this boat: " + seated,
                    seated.bool("ok") && seated.bool("mounted") && seated.integer("ridingEntityId") == boat);
            events.awaitRecordWithFields(mounted, "deck_hold_ended", "a new mount must void the unresolved hold",
                    40, "who", BOT, "why", "void");
            Reply after = Reply.of(read("stellurgytest player deck-hold").raw());
            assertTrue("the mount must own the player with no surviving declared intent: " + after,
                    !after.bool("held") && after.integer("ridingEntityId") == boat);
        } finally {
            if (boat >= 0) {
                arrange("stellurgytest player dismount");
                Reply removed = Reply.of(arrange("stellurgytest entity remove " + before.integer("dim")
                        + " " + boat).raw());
                scenario().requireArranged("dispose the scenario's mount by identity: " + removed, removed.bool("ok"));
            }
        }
    }

    @Pins("HOLD-2")
    @RedWitness(member = "DeckHold#onPlayerTick", at = "if (!hold.stillFor(player))",
            replacedBy = "if (Boolean.FALSE)", fails = "death must void the unresolved hold",
            on = "2026-11-27")
    @Test
    public void deathVoidsAnUnresolvedDeclaredHold() throws Exception {
        Events events = serverEvents();
        Reply before = armUnresolvedHold(events);
        long died = events.mark();
        long screen = clientEvents().mark();
        try {
            Reply killed = Reply.of(arrange("stellurgytest player set-health 0").raw());
            scenario().requireArranged("the body must actually reach zero health: " + killed,
                    killed.bool("ok") && killed.number("health") == 0);
            events.awaitRecordWithFields(died, "deck_hold_ended", "death must void the unresolved hold",
                    40, "who", BOT, "why", "void");
            Reply after = Reply.of(read("stellurgytest player deck-hold").raw());
            assertTrue("the dead body must have no surviving declared intent: " + after,
                    !after.bool("alive") && !after.bool("held"));
        } finally {
            // Respawn replaces the entity; setting its old health back would poison the shared player.
            act("stellurgytest player release");
            respawnSharedAccount(screen, before.integer("dim"));
        }
    }

    @Pins("HOLD-2")
    @RedWitness(member = "DeckHold#onPlayerTick", at = "if (!hold.stillFor(player))",
            replacedBy = "if (Boolean.FALSE)", fails = "a foreign dimension transfer must void the unresolved hold",
            on = "2026-11-27")
    @Test
    public void aForeignDimensionTransferVoidsAnUnresolvedDeclaredHold() throws Exception {
        Events events = serverEvents();
        Reply before = armUnresolvedHold(events);
        scenario().requireArranged("this scenario departs the ordinary overworld: " + before,
                before.integer("dim") == 0);
        long transfer = events.mark();
        long clientTransfer = clientEvents().mark();
        try {
            Reply sent = Reply.of(arrange("stellurgytest tp -1 " + BOT).raw());
            scenario().requireArranged("the real player must be transferred to the Nether: " + sent,
                    sent.bool("ok") && sent.integer("fromDim") == 0 && sent.integer("toDim") == -1);
            awaitClientDim(clientTransfer, -1, "the client must enter the destination world");
            events.awaitRecordWithFields(transfer, "deck_hold_ended",
                    "a foreign dimension transfer must void the unresolved hold", 40, "who", BOT, "why", "void");
            Reply after = Reply.of(read("stellurgytest player deck-hold").raw());
            assertTrue("the body in the other dimension must have no surviving departure intent: " + after,
                    after.integer("dim") == -1 && !after.bool("held"));
        } finally {
            act("stellurgytest player release");
            long home = clientEvents().mark();
            Reply returned = Reply.of(arrange("stellurgytest space enter " + BOT + " 0 "
                    + before.number("posX") + " " + before.number("posY") + " " + before.number("posZ")).raw());
            scenario().requireArranged("return the shared account to its original world: " + returned,
                    returned.bool("ok") && returned.integer("dim") == 0);
            awaitClientDim(home, 0, "the shared client must return to the overworld");
        }
    }

    @Pins("HOLD-2")
    @RedWitness(member = "DeckHold#onPlayerTick", at = "if (!hold.stillFor(player))",
            replacedBy = "if (Boolean.FALSE)", fails = "a foreign teleport before the first pin must void the resolved hold",
            on = "2026-11-27")
    @Test
    public void aForeignTeleportBeforeItsFirstPinVoidsAResolvedDeclaredHold() throws Exception {
        buildShip(site());
        PilotSeat seat = PilotSeat.byId(c -> read(c).raw(), 0, scenarioShipId)
                .requireFound("the resolved intent's actual deck anchor");
        Reply start = Reply.of(read("stellurgytest player deck-hold").raw());
        Events events = serverEvents();
        long installed = events.markInstrumented();
        Reply disturbed = Reply.of(arrange("stellurgytest player resolved-hold-then-teleport " + scenarioShipId
                + " " + (seat.seatX + 1.5) + " " + (seat.seatY + 0.1) + " " + (seat.seatZ + 1.5)
                + " " + start.number("posX") + " " + (start.number("posY") + 10)
                + " " + start.number("posZ")).raw());
        scenario().requireArranged("the resolved intent must be installed then teleported before any tick: " + disturbed,
                disturbed.bool("ok") && disturbed.bool("held")
                        && disturbed.integer("teleportsAfter") > disturbed.integer("teleportsBefore"));
        events.awaitRecordWithFields(installed, "deck_hold_ended",
                "a foreign teleport before the first pin must void the resolved hold", 40,
                "who", BOT, "why", "void");
        Reply after = Reply.of(read("stellurgytest player deck-hold").raw());
        assertTrue("a resolved intent may not survive the foreign write before its first pin: " + after,
                !after.bool("held"));
    }

    @Pins("HOLD-4")
    @RedWitness(member = "Holds#install",
            at = "noteIntentEnded(previous.body, previous.captureIntentSequence, \"void\", \"replaced\");",
            replacedBy = "", fails = "replacement must record one VOID for the old intent", on = "2026-11-27")
    @RedWitness(member = "Holds#install",
            at = "noteIntentEnded(previous.body, previous.captureIntentSequence, \"void\", \"replaced\");",
            replacedBy = "noteIntentEnded(previous.body, previous.captureIntentSequence, \"void\", \"replaced\");"
                    + " noteIntentEnded(previous.body, previous.captureIntentSequence, \"void\", \"replaced\");",
            fails = "replacement must record one VOID for the old intent", on = "2026-11-27")
    @RedWitness(member = "Holds#releaseHold",
            at = "noteIntentEnded(removed.body, removed.captureIntentSequence, \"void\", \"released\");",
            replacedBy = "", fails = "explicit release must record one VOID for its intent", on = "2026-11-27")
    @RedWitness(member = "Holds#releaseHold", at = "Hold removed = byPlayer.remove(player.getUniqueID());",
            replacedBy = "Hold removed = byPlayer.get(player.getUniqueID());",
            fails = "explicit release must leave no live declared intent", on = "2026-11-27")
    @RedWitness(member = "Hold#rememberPresence",
            at = "captureIntentSequence = ((DeckHeld) player).stellurgy$nextCaptureIntent();",
            replacedBy = "captureIntentSequence = 1;",
            fails = "the successor must have a distinct newer request identity", on = "2026-11-27")
    @Test
    public void aDeclaredIntentEndsOnceWhenReplacedAndWhenExplicitlyReleased() throws Exception {
        act("stellurgytest player release");
        Events events = serverEvents();
        long began = events.markInstrumented();
        Reply first = Reply.of(arrange("stellurgytest player pin-in-place").raw());
        scenario().requireArranged("the first declared intent must actually be installed: " + first,
                first.ok() && first.bool("held"));
        String firstHistory = events.since(began, "deck_hold_started");
        Events.assertInstrumentRan(firstHistory, "deck_hold_events", "the declared intent's start");
        java.util.List<String> starts = Events.recordsWhereAll(firstHistory, "who", BOT);
        scenario().requireArranged("the first installation must name one intent: " + firstHistory,
                starts.size() == 1);
        long firstIntent = Reply.of(starts.get(0)).longInteger("intent");

        long replaced = events.mark();
        Reply second = Reply.of(arrange("stellurgytest player pin-in-place").raw());
        scenario().requireArranged("the successor must actually be installed: " + second,
                second.ok() && second.bool("held"));
        String replacementEnds = events.since(replaced, "deck_hold_ended");
        scenario().requireArranged("the replacement history must be complete: " + replacementEnds,
                Events.droppedOf(replacementEnds, "deck_hold_ended") == 0);
        assertEquals("replacement must record one VOID for the old intent", 1,
                Events.recordsWhereAll(replacementEnds, "who", BOT, "intent", String.valueOf(firstIntent),
                        "outcome", "void", "why", "replaced").size());
        String successorHistory = events.since(replaced, "deck_hold_started");
        java.util.List<String> successors = Events.recordsWhereAll(successorHistory, "who", BOT);
        scenario().requireArranged("the successor must have its own start record: " + successorHistory,
                successors.size() == 1);
        long secondIntent = Reply.of(successors.get(0)).longInteger("intent");
        assertTrue("the successor must have a distinct newer request identity", secondIntent > firstIntent);
        Reply active = Reply.of(read("stellurgytest player deck-hold").raw());
        assertTrue("ending the old intent must leave its successor live: " + active, active.bool("held"));

        act("stellurgytest player release");
        String releaseEnds = events.since(replaced, "deck_hold_ended");
        assertEquals("explicit release must record one VOID for its intent", 1,
                Events.recordsWhereAll(releaseEnds, "who", BOT, "intent", String.valueOf(secondIntent),
                        "outcome", "void", "why", "released").size());
        Reply released = Reply.of(read("stellurgytest player deck-hold").raw());
        assertTrue("explicit release must leave no live declared intent: " + released, !released.bool("held"));
        act("stellurgytest player release");
        String allEnds = events.since(began, "deck_hold_ended");
        scenario().requireArranged("the terminal history must be complete: " + allEnds,
                Events.droppedOf(allEnds, "deck_hold_ended") == 0);
        assertEquals("the replaced intent must have exactly one terminal outcome", 1,
                Events.recordsWhereAll(allEnds, "who", BOT, "intent", String.valueOf(firstIntent)).size());
        assertEquals("repeated release must not add a second terminal outcome", 1,
                Events.recordsWhereAll(allEnds, "who", BOT, "intent", String.valueOf(secondIntent)).size());
    }

    @Pins("HOLD-4")
    @RedWitness(member = "DeckHold#endHold",
            at = "noteIntentEnded(removed.body, removed.captureIntentSequence, outcome, reason);",
            replacedBy = "", fails = "a logout with a live declared intent must record one end", on = "2026-11-27")
    @RedWitness(member = "DeckHold#endHold",
            at = "if (removed != null) { noteIntentEnded(removed.body, removed.captureIntentSequence, outcome, reason); }",
            replacedBy = "if (removed != null) { noteIntentEnded(removed.body, removed.captureIntentSequence, outcome, reason); }"
                    + " else { noteIntentEnded((EntityPlayerMP) player, 0L, outcome, reason); }",
            fails = "an empty logout must not report a declared intent ending", on = "2026-11-27")
    @RedWitness(member = "DeckHold#endHold",
            at = "noteIntentEnded(removed.body, removed.captureIntentSequence, outcome, reason);",
            replacedBy = "noteIntentEnded(removed.body, removed.captureIntentSequence + 1, outcome, reason);",
            fails = "the real logout must end the actual outgoing request as VOID", on = "2026-11-27")
    @Test
    public void aLogoutEndsOnlyTheDeclaredIntentItActuallyRemoves() throws Exception {
        act("stellurgytest player release");
        Events events = serverEvents();
        long installed = events.markInstrumented();
        Reply armed = Reply.of(arrange("stellurgytest player pin-in-place").raw());
        scenario().requireArranged("the outgoing body must have a declared intent: " + armed,
                armed.ok() && armed.bool("held"));
        java.util.List<String> starts = Events.recordsWhereAll(
                events.since(installed, "deck_hold_started"), "who", BOT);
        scenario().requireArranged("the outgoing request must have one observed identity", starts.size() == 1);
        long intent = Reply.of(starts.get(0)).longInteger("intent");
        long firstLogout = events.mark();
        bot().reconnect();
        events.awaitRecordWithField(firstLogout, "player_logged_out", "who", BOT,
                "the first connection must actually log out", 200);
        events.awaitRecordWithField(firstLogout, "deck_hold_login", "who", BOT,
                "the new server presence must actually log in", 200);
        bot().waitForWorld();
        String firstEnds = events.since(firstLogout, "deck_hold_ended");
        Events.assertInstrumentRan(firstEnds, "deck_hold_events", "the real logout's declared outcome");
        assertEquals("a logout with a live declared intent must record one end", 1,
                Events.recordsWhereAll(firstEnds, "who", BOT, "why", "loggedOut").size());

        act("stellurgytest player release");
        Reply empty = Reply.of(read("stellurgytest player deck-hold").raw());
        scenario().requireArranged("the next logout must start without a declared intent: " + empty,
                !empty.bool("held"));
        long emptyLogout = events.mark();
        bot().reconnect();
        events.awaitRecordWithField(emptyLogout, "player_logged_out", "who", BOT,
                "the empty-slot connection must actually log out", 200);
        events.awaitRecordWithField(emptyLogout, "deck_hold_login", "who", BOT,
                "the account must return after the empty logout", 200);
        bot().waitForWorld();
        String emptyEnds = events.since(emptyLogout, "deck_hold_ended");
        scenario().requireArranged("the empty logout's history must be complete: " + emptyEnds,
                Events.droppedOf(emptyEnds, "deck_hold_ended") == 0);
        assertEquals("an empty logout must not report a declared intent ending", 0,
                Events.recordsWhereAll(emptyEnds, "who", BOT, "why", "loggedOut").size());
        assertEquals("the real logout must end the actual outgoing request as VOID", 1,
                Events.recordsWhereAll(firstEnds, "who", BOT, "intent", String.valueOf(intent),
                        "outcome", "void", "why", "loggedOut").size());
    }

    @Pins("HOLD-4")
    @RedWitness(member = "DeckHold#giveUp", at = "endHold(player, \"expired\", \"expired\");",
            replacedBy = "", fails = "the unresolved declared intent must reach its expiry outcome",
            on = "2026-11-27")
    @RedWitness(member = "DeckHold#giveUp", at = "endHold(player, \"expired\", \"expired\");",
            replacedBy = "noteIntentEnded(player, hold.captureIntentSequence, \"expired\", \"expired\");",
            fails = "expiry must remove the actual declared intent", on = "2026-11-27")
    @RedWitness(member = "DeckHold#giveUp", at = "endHold(player, \"expired\", \"expired\");",
            replacedBy = "endHold(player, \"void\", \"expired\");",
            fails = "expiry must identify its own request as EXPIRED exactly once", on = "2026-11-27")
    @RedWitness(member = "Holds#releaseHold", at = "if (removed == null) { return false; }",
            replacedBy = "if (removed == null) { noteIntentEnded((EntityPlayerMP) player, 0L,"
                    + " \"void\", \"released\"); return false; }",
            fails = "releasing an expired intent must add no second terminal outcome", on = "2026-11-27")
    @Test
    public void anUnresolvedDeclaredIntentExpiresOnceAndIsNoLongerHeld() throws Exception {
        act("stellurgytest player release");
        Events events = serverEvents();
        long began = events.markInstrumented();
        try {
            Reply installed = Reply.of(arrange("stellurgytest player pin-in-place").raw());
            scenario().requireArranged("the expiring intent must actually exist: " + installed,
                    installed.ok() && installed.bool("held"));
            String history = events.since(began, "deck_hold_started");
            Events.assertInstrumentRan(history, "deck_hold_events", "the expiring intent's start");
            java.util.List<String> starts = Events.recordsWhereAll(history, "who", BOT);
            scenario().requireArranged("one installation must identify the expiring request: " + history,
                    starts.size() == 1 && Events.droppedOf(history, "deck_hold_started") == 0);
            long intent = Reply.of(starts.get(0)).longInteger("intent");
            events.awaitRecordWithFields(began, "deck_hold_ended",
                    "the unresolved declared intent must reach its expiry outcome",
                    HOLD_END_BUDGET_TICKS, "who", BOT, "why", "expired");
            Reply after = Reply.of(read("stellurgytest player deck-hold").raw());
            assertTrue("expiry must remove the actual declared intent: " + after, !after.bool("held"));
            act("stellurgytest player release");
            String ends = events.since(began, "deck_hold_ended");
            scenario().requireArranged("the expiry history must be complete: " + ends,
                    Events.droppedOf(ends, "deck_hold_ended") == 0);
            assertEquals("expiry must identify its own request as EXPIRED exactly once", 1,
                    Events.recordsWhereAll(ends, "who", BOT, "intent", String.valueOf(intent),
                            "outcome", "expired", "why", "expired").size());
            assertEquals("releasing an expired intent must add no second terminal outcome", 1,
                    Events.recordsWhereAll(ends, "who", BOT).size());
        } finally {
            act("stellurgytest player release");
        }
    }

    /** Arrange the real departure intent and observe it on a live, unmounted body before disturbing it. */
    private Reply armUnresolvedHold(Events events) throws Exception {
        long installed = events.markInstrumented();
        Reply armed = Reply.of(arrange("stellurgytest player pin-in-place").raw());
        scenario().requireArranged("the crossing-departure intent must be armed: " + armed,
                armed.bool("ok") && armed.bool("held"));
        events.awaitRecordWithFields(installed, "deck_hold_pin", "the unresolved hold must actually run",
                40, "who", BOT, "where", "inPlace");
        Reply before = Reply.of(read("stellurgytest player deck-hold").raw());
        scenario().requireArranged("the intent must still await its ship on a live, unmounted player: " + before,
                before.bool("held") && !before.has("heldFor") && before.bool("alive")
                        && before.integer("ridingEntityId") == -1);
        return before;
    }

    /** The account every client harness launches under; the server keys his data by it. */
    private static final String BOT = "ForgeTestClient";

    private static final String SHIP_FRAME_X = "bodyShipFrameX";
    private static final String SHIP_FRAME_Y = "bodyShipFrameY";
    private static final String SHIP_FRAME_Z = "bodyShipFrameZ";

    /**
     * The ship's OWN rotation must never count as someone else moving the crew member.
     *
     * <p>This test fails if production breaks the contract that <b>a body standing on a deck stays
     * captured, and stays put in the ship frame, while the ship rotates under it</b> - at any rotation
     * rate, with no input at all.</p>
     *
     * <p><b>Why this leg exists, and why it is on a planet.</b> The maintainer reported being dragged
     * along his deck after a login in space, on a ship that was inverted. His own session log named the
     * mechanism: the external-move guard released the deck capture 25 times in ~50 s with
     * {@code externalMove(sub)} deltas up to 0.43 blocks/tick against its 0.2-block slack, while the
     * ship's attitude was settling at a 53.6 deg tilt - and between the release and the re-capture the
     * body belongs to vanilla and the physics mod, so it slides. The guard's own javadoc names this case
     * in advance: the slack absorbs "about one tick of ship motion at the body's radius from the
     * rotation centre ... a far-from-centre pilot on a violently spinning ship is the one case where it
     * could still approach the slack".</p>
     *
     * <p>So the DRIVER is ship rotation at radius - not the space cell, not the relog, not the login
     * restore, all of which merely accompanied it in the report. Reproducing the driver puts the subject
     * where rolling a ship is already proven to work, and it removes three variables from the
     * arrangement. A space-cell version would additionally need a way to rotate a ship inside a cell,
     * which the harness currently does not have.</p>
     *
     * <p>The idle window before the roll is the control: the guard must be quiet while nothing rotates,
     * or a count taken during the roll is not attributable to the roll.</p>
     */
    @Pins("CREW-C15")
    @Regions(of = "CREW-C15", value = "local player")
    @RedWitness(member = "DeckFrameTick#followShipPoses",
            at = "entity.setPosition(pos[0], pos[1], pos[2]);",
            replacedBy = "entity.setPosition((pos[0] + entity.posX) / 2, (pos[1] + entity.posY) / 2, (pos[2] + entity.posZ) / 2);",
            fails = "a crew member must stand on his deck point at the pose the ship holds NOW", on = "2026-11-27")
    @Test
    public void aCrewMemberStandingOnADeckIsNotReleasedWhileTheShipRolls() throws Exception {
        requireHeIsHeldThroughARoll(site(), "ordinary world coordinates");
    }

    // A "far from origin" variant of this leg was tried and is REFUTED, so it is not here: the
    // 5120001.5 / 51200.9 coordinates in the reporter's log are the ship's SUBSPACE point, not a world
    // position. Measured - a ship built at world 6720 reports its crew at B=5120000.000, 51200.000 in
    // exactly the same range, because that is simply where Valkyrien Skies parks a subspace. There is
    // no coordinate-magnitude variable to vary.
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(30);",
            why = "an absence; `resolved=` in the message is the window's measured width. Overshoot only lengthens"
                    + " a control that must stay at zero — the strict direction.")
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(ROLL_WINDOW_TICKS);",
            why = "not a poll. The header used to exit on `upY > -0.9`, which is the arrangement gate below — so"
                    + " its green said \"some sample was inverted\" and could not be disproved. An attitude"
                    + " converging under the hold IS a physical value, and the hold never decides it has"
                    + " arrived, so there is no link to await; but a loop that re-reads until the value is"
                    + " acceptable is a poll whatever the value is made of. Give the roll its ticks, then read."
                    + " The window is the roll's own time rather than a budget: the hold slews at about 2"
                    + " rad/s, so half a turn is ~31 ticks, and an attitude this far past the reference reseed"
                    + " is ADOPTED and then HELD — a window longer than the slew cannot walk back out of the"
                    + " state. Overshoot adds held-attitude ticks to a window whose pins are zeros and maxima —"
                    + " the strict direction.")
    @Wait(shape = Wait.Shape.WINDOW, at = "liftClearOfThePad(scenarioShipId, rollClearanceBlocks);",
            why = "the shared lift measures the craft after a fixed stretch running unparked, so a pose"
                    + " that reverted to the launchpad fails its altitude gate before the roll begins;")
    private void requireHeIsHeldThroughARoll(FixtureSite site, String where) throws Exception {
        // The caller asks the allocator for this site; it used to pass two coordinates it had chosen,
        // and the Y was a bare `final int by = 64;` until 2026-09-14 — a staging decision with no
        // name, which the fixture-site counter's own patterns could not see either.
        final int bx = site.x, by = site.y, bz = site.z;

        buildShip(site);
        // The 24-block assembly envelope includes the hull and crew's sweep. On its launchpad a
        // roll carries this body through WORLD launchpad blocks, which DeckWorldCollision.afterCarry
        // must push out of the body; free-space retention needs the whole swept body above them.
        final int rollClearanceBlocks = 24;
        liftClearOfThePad(scenarioShipId, rollClearanceBlocks);
        PilotSeat seat = PilotSeat.byId(c -> read(c).raw(), 0, scenarioShipId)
                .requireFound("the standing body's actual clear deck cell");
        Reply floor = Reply.of(read("stellurgytest block at 0 " + (seat.seatX + 1) + " "
                + (seat.seatY - 1) + " " + (seat.seatZ + 1)).raw());
        scenario().requireArranged("the standing cell must have a real deck floor: " + floor,
                "minecraft:iron_block".equals(floor.text("block")));
        for (int dy = 0; dy < 2; dy++) {
            Reply room = Reply.of(read("stellurgytest block at 0 " + (seat.seatX + 1) + " "
                    + (seat.seatY + dy) + " " + (seat.seatZ + 1)).raw());
            scenario().requireArranged("the body must start beside the seat, with free headroom: " + room,
                    room.bool("isAir"));
        }
        Reply standing = Reply.of(read("stellurgytest vs to-world 0 id " + scenarioShipId + " "
                + (seat.seatX + 1.5) + " " + (seat.seatY + 0.1) + " " + (seat.seatZ + 1.5)).raw());
        scenario().requireArranged("the clear standing cell must map through this craft: " + standing,
                standing.bool("ok"));
        Reply rollCentre = Reply.of(shipInfo());
        double footRadius = distance(new double[] {standing.number("worldX"), standing.number("worldY"),
                standing.number("worldZ")}, new double[] {rollCentre.number("posX"),
                rollCentre.number("posY"), rollCentre.number("posZ")});
        // Two blocks bound every point of a standing player's box relative to his feet.
        double lowestSweptBodyY = rollCentre.number("posY") - footRadius - 2.0;
        scenario().requireArranged("the entire rotating body must clear the world's launchpad: lowest="
                        + lowestSweptBodyY + " padTop=" + (by + 1), lowestSweptBodyY > by + 1);
        // The mark BEFORE he is put on the deck. A capture is an EPISODE the resolver opens when a
        // body meets a deck, and the 80-tick sleep this replaces could only ask whether it happened
        // to be open when it finally looked - an episode that opened and closed inside the sleep,
        // or one that never opened at all, are the same reading to it.
        //
        // ...and the wait is over the EPISODE, not over the record: `deck_entered` is production's
        // per-tick commit, so a wait on one returns for a capture the deck may already have let go
        // of, and the one-shot read a line below then answers with no anchor at all. Measured here
        // on 2026-09-15, in the tick-burst leg. `awaitCaptureHeldBy` states the whole chain.
        Events events = serverEvents();
        long captureMark = events.markInstrumented();
        long clientContact = clientEvents().mark();
        arrange("tp @a " + standing.number("worldX") + " " + standing.number("worldY")
                + " " + standing.number("worldZ") + " 0 0");
        ShipIdentity.awaitCaptureHeldBy(events, captureMark, scenarioShipId,
                "the crew member must be TAKEN by THIS ship's deck"
                + " after being put on it - nothing below is about a deck capture until there is"
                + " one", CAPTURE_BUDGET_TICKS);
        // Read ONCE, and proved to be about THIS ship: the two execs this replaces
        // printed one sample and asserted a second, and neither said which craft
        // held the body.
        DeckCapture deckCapture = deckCaptureOfThisShip(scenarioShipId,
                "the capture this assertion reads must be on this scenario's own ship");
        scenario().requireArranged("he must be captured on the deck before anything rotates: "
                        + deckCapture.raw(),
                deckCapture.alreadyTracked);
        clientEvents().awaitRecordWithFields(clientContact, "deck_contact",
                "the local body must land on the clear floor before the rotation experiment", 100,
                "ship", scenarioShipId);

        // CONTROL: a still ship must produce no releases and no travel. Without it, a nonzero count
        // during the roll could belong to the arrangement (the walk onto the deck, the settle) rather
        // than to the rotation.
        //
        // Counted off the client's own RELEASE RECORDS, each carrying production's reason for it.
        // What stood here was a difference of two reads of a production counter, and the reader
        // answers -1 when the field cannot be read at all: an unreadable instrument produced
        // -1 - -1 == 0 and every zero-release pin in this class went green on it, saying nothing.
        long restReleaseMark = clientEvents().mark();
        long restMark = lastClientTick();
        advanceServerAndClient(30);
        String restHistory = clientTickHistory();
        String restReleases = clientReleases(restReleaseMark, "the still-ship control window");
        long dropsDuringRest = guardReleases(restReleases);
        double restTravel = bodyPointTravel(restHistory, restMark);

        // THE DRIVER: roll the ship under him, and measure WHILE it turns - the release happens during
        // the attitude change, not after it.
        double h = Math.toRadians(170.0) / 2.0;
        double upYBefore = upYOf(shipInfo());
        scenario().requireArranged("the attitude hold must accept the roll command",
                Reply.of(arrange("stellurgytest vs point-by-id 0 " + scenarioShipId + " "
                        + Math.cos(h) + " " + Math.sin(h) + " 0.0 0.0").raw()).bool("commanded"));
        long rollMark = lastClientTick();
        long rollReleaseMark = clientEvents().mark();
        // The per-tick pose trace, armed on the axis this scenario turns on: a body sliding across a
        // rotating deck is an ANGLE going wrong, and a column of vertical positions cannot show it.
        long poseTraceMark = clientEvents().mark();
        ClientWindow poseTrace = ClientWindow.open(bot(),
                "dev.stannismod.stellurgy.test.trace.DeckPoseTraceWindow", 200);
        advanceServerAndClient(ROLL_WINDOW_TICKS);
        // The shared reading, which uses the full expression 1 - 2(qx^2 + qz^2). The single-axis
        // shortcut this leg carried answers a confident 1.0 for a ship that rolled about a different
        // axis, and would fail this ARRANGEMENT gate for the wrong reason.
        double upY = upYOf(shipInfo());
        poseTrace.close();
        String rollHistory = clientTickHistory();
        double rollSeatMiss = seatMiss(rollHistory, rollMark);
        // A zero deckStep is ambiguous on its own — a pass that never ran and a pass that ran on a
        // still ship both leave it there. This is the number that separates them.
        // Bodies re-seated DURING THIS ROLL, from the pass's own records. The counter this replaces
        // was a lifetime total, so on a shared client the sensitivity gate below — "the mechanism
        // must have run at all" — was satisfied by any earlier scenario's re-seat, which is a
        // statement about the JVM and not about this roll.
        // The deck's own step out from under a standing body: the displacement the leg below has to
        // be able to see, so it is measured rather than assumed. Taken as the LARGEST step over the
        // passes inside this roll's own marks, because it peaks mid-roll — the pass that ends the
        // turn carries the rate the craft finished at, which is zero. It used to be sampled off a
        // latest-value field, which answers with the last pass on either side whenever that was.
        long reseated = 0L;
        double deckStep = 0.0;
        for (String pass : Events.records(
                clientEvents().since(rollReleaseMark, "deck_reseat_pass"))) {
            reseated += (long) Events.number(pass, "bodies");
            double step = Events.number(pass, "maxStep");
            if (step > deckStep) {
                deckStep = step;
            }
        }
        String rollReleases = clientReleases(rollReleaseMark, "the roll");
        long dropsDuringRoll = guardReleases(rollReleases);
        double rollTravel = bodyPointTravel(rollHistory, rollMark);
        System.out.println("[roll-local-travel] found=" + rollTravel
                + " held=" + heldPointTravel(rollHistory, rollMark));
        int resolvedDuringRoll = resolvedSince(rollHistory, rollMark);

        String observed = "\n  at rest (client ticks after " + restMark + "):      drops="
                + dropsDuringRest + " bodyTravel=" + restTravel
                + " resolved=" + resolvedSince(restHistory, restMark)
                + "\n  during roll (client ticks after " + rollMark + "):  drops=" + dropsDuringRoll
                + " bodyTravel=" + rollTravel
                + " resolved=" + resolvedDuringRoll + " upY went " + upYBefore + " -> " + upY
                + "\n  seat:         miss=" + rollSeatMiss + " deckStep=" + deckStep
                + " reseated=" + reseated
                + "\n  releases at rest:     " + restReleases
                + "\n  releases in the roll: " + rollReleases
                + "\n" + mover();
        System.out.println("[roll-hold]" + observed
                + "\n[roll-hold] pose trace :: " + clientEvents().since(poseTraceMark, "client_deck_pose_tick"));

        scenario().requireArranged("the ship must actually have rotated, or nothing was driven (upY"
                + " went " + upYBefore + " -> " + upY + " across " + ROLL_WINDOW_TICKS + " ticks: equal"
                + " means the hold never started, different means it was still slewing)" + observed,
                upY < INVERTED_UP_Y);
        scenario().requireArranged("the client must have resolved the body through the roll, or a clean "
                + "result describes the instrument" + observed, resolvedDuringRoll >= RESOLVED_TICKS_MIN);
        assertEquals("CONTROL: the guard must be quiet while the ship is still - otherwise the count "
                + "during the roll is not attributable to the rotation" + observed,
                0L, dropsDuringRest);

        assertEquals("the ship's own rotation must not count as someone else moving the crew member: "
                        + "the external-move guard released the capture " + dropsDuringRoll + " time(s) "
                        + "while the ship rolled under a body with no input. Between a release and the "
                        + "re-capture the body belongs to vanilla and the physics mod, which is what a "
                        + "player feels as being dragged along his own deck." + observed,
                0L, dropsDuringRoll);
        assertTrue("and he must not travel along the deck while it rotates under him (moved "
                        + rollTravel + " blocks in the ship frame, bar " + SHIP_FRAME_DRIFT_TOLERANCE + ")"
                        + observed,
                rollTravel < SHIP_FRAME_DRIFT_TOLERANCE);

        // SENSITIVITY, stated before the verdict: the leg below is only worth reading if the deck
        // genuinely stepped out from under him by more than the bar it is judged against. On this
        // 5x5 fixture the body stands under two blocks from the roll axis, so the displacement is
        // small in absolute terms however fast the craft turns - a bar chosen without this witness
        // would be a bar the scenario cannot fail.
        scenario().requireArranged("the mechanism that keeps him in step must have run at all, or a "
                        + "zero deckStep below is the absence of a pass rather than a still ship "
                        + "(reseated=" + reseated + ")" + observed,
                reseated > 0L);
        scenario().requireArranged("the deck must have stepped out from under him by several times "
                        + "the bar, or this fixture cannot exhibit the lag at all (deckStep="
                        + deckStep + ", bar=" + SEAT_MISS_TOLERANCE + ")" + observed,
                deckStep > DECK_STEP_SLACK_MULTIPLE * SEAT_MISS_TOLERANCE);
        assertTrue("a crew member must stand on his deck point at the pose the ship holds NOW, not "
                        + "at the one it held a tick ago: he was found " + rollSeatMiss + " blocks "
                        + "off the point this class committed for him (bar " + SEAT_MISS_TOLERANCE
                        + "), while the deck was stepping " + deckStep + " blocks a tick under him. "
                        + "That lag is what a player sees as his own body sliding around the deck "
                        + "and snapping back, twenty times a second, and it grows with his distance "
                        + "from the axis the craft is turning about." + observed,
                rollSeatMiss < SEAT_MISS_TOLERANCE);
    }

    /**
     * How far a carried body's own ship-frame point may travel across an observation window in which
     * the body itself gave no input, in blocks.
     *
     * <p>Named for the QUANTITY and not for an occasion, because two legs measure it: a ship rotating
     * under a standing body, and a body that relogged and stands still. The second used to compare
     * against a bare {@code 0.2} written at its assertion — the same digits as
     * {@link #GUARD_SLACK_BLOCKS}, which is a PER-TICK slack and therefore a different kind of
     * quantity. A path across a window and a rate per tick are not interchangeable however well the
     * numbers agree.</p>
     */
    private static final double SHIP_FRAME_DRIFT_TOLERANCE = 0.35D;

    /**
     * How far a body may be found from the deck point committed for it, in blocks.
     *
     * <p>Twenty times the record's own resolution (the per-tick history prints three decimals), and
     * a fifth of what the same body measured before the deck was made to carry it in step: 0.197
     * blocks a tick at 2 rad/s, two blocks off the axis. A bar between those two numbers separates
     * "in step" from "one tick behind" on this fixture; it says nothing about a wider craft, where
     * the same defect is the same angle through a longer arm.</p>
     */
    private static final double SEAT_MISS_TOLERANCE = 0.02D;

    /**
     * How far past vertical the craft must be for an inverted-deck leg to mean anything — the
     * world-frame Y of the deck normal.
     *
     * <p>The TEST'S OWN arrangement fact: production holds whatever attitude it was pointed at and
     * has no opinion about "inverted". At -0.9 the hull is about 155 degrees over, which is where
     * a body that is NOT being carried falls off rather than sliding.</p>
     */
    private static final double INVERTED_UP_Y = -0.9D;

    /**
     * How many client ticks must have RESOLVED the body through a window before any count taken over
     * that window can be read.
     *
     * <p>The TEST'S OWN, and it is an instrument check rather than a contract: a clean result over
     * a window the resolver never ran in describes the instrument, not the subject. Twenty ticks is
     * a second of resolution.</p>
     */
    private static final int RESOLVED_TICKS_MIN = 20;

    /**
     * How many of those ticks must have carried a WALK INPUT before a walk can be judged.
     *
     * <p>The TEST'S OWN: half of {@link #RESOLVED_TICKS_MIN}, because the key is pressed inside the
     * window rather than held across all of it. What it refuses is a key that never reached the
     * client's movement path at all.</p>
     */
    private static final int INPUT_TICKS_MIN = 10;

    /**
     * How many times {@link #SEAT_MISS_TOLERANCE} the deck must step out from under the body for
     * this fixture to exhibit the lag at all.
     *
     * <p>The TEST'S OWN sensitivity bar, and a MULTIPLE rather than a distance on purpose: it is
     * stated against the very bar the subject is then judged by, which is what makes a pass mean
     * the arrangement was hard rather than easy. Written as a bare {@code 5.0} beside that bar
     * until 2026-09-21, where it read as a number of blocks.</p>
     */
    private static final double DECK_STEP_SLACK_MULTIPLE = 5.0;

    /**
     * How far from his own deck spot a restored body may be and still count as AT it, in blocks.
     *
     * <p>The TEST'S OWN: a block and a half is about a body's width, so what it refuses is a body
     * that fell off the deck or came back somewhere else entirely.</p>
     */
    private static final double BACK_AT_HIS_SPOT_BLOCKS = 1.5;

    /**
     * How far the crew member must walk on the deck before logging out, in blocks.
     *
     * <p>The TEST'S OWN sensitivity bar: the leg's whole subject is coming back to a place he
     * WALKED to, so he has to have gone somewhere first.</p>
     */
    private static final double WALKED_ON_DECK_BLOCKS = 0.75;

    /**
     * How far a restored body may move ALONG THE DECK NORMAL before it counts as sinking through
     * it, in blocks.
     *
     * <p>The TEST'S OWN, and a separate constant from {@link #WALKED_ON_DECK_BLOCKS} although the
     * two carry the same number today: one is a distance ACROSS the deck that must be exceeded, the
     * other a distance THROUGH it that must not be. Merging them would tie a sensitivity bar to a
     * contract bound.</p>
     */
    private static final double DID_NOT_SINK_BLOCKS = 0.75;

    /**
     * How far from its own build base the ship may have loaded, in blocks.
     *
     * <p>The TEST'S OWN: a craft settles and drifts between assembly and the first read, and
     * twenty-four blocks is well inside its own plot while being far under the distance to any
     * neighbour's. What it pins is that the identity resolved to the craft THIS scenario built.</p>
     */
    private static final double LOADED_AT_ITS_BASE_BLOCKS = 24.0;

    /**
     * How long a commanded half-turn is given to finish, in ticks.
     *
     * <p>The attitude hold slews at about 2 rad/s, so half a turn takes roughly 31 ticks; this is
     * about two and a half times that. Two legs command the same 170-degree roll and both wait
     * exactly this long, because it is a property of the hold and not of either occasion.</p>
     *
     * <p>This number does not denote how long we are willing to wait — it denotes how far the craft
     * turns, which is a fixed amount per tick. What protects the wait under load is the other half
     * of the arrangement: the attitude is ADOPTED and then HELD, so a window longer than the slew
     * reads the same state as one exactly its length.</p>
     */
    private static final int ROLL_WINDOW_TICKS = 80;

    /**
     * A crew member WALKING his own deck must never be released by the external-move guard.
     *
     * <p>This test fails if production breaks the contract that <b>the guard releases a deck capture
     * only on movement the ship-frame resolver did not itself produce</b>. A walk that the resolver
     * swept and committed is movement it produced; treating it as a foreign teleport hands the body
     * back to vanilla and to the physics mod for the ticks between the release and the re-capture,
     * which is what a player feels as being dragged along his own deck.</p>
     *
     * <p><b>Why the stimulus is a walk, and why the ship is upright and still.</b> Taken from the
     * distribution in the reporter's own session log rather than from one quoted line: of the 174
     * {@code externalMove(sub)} releases in it, <b>every one is {@code remote=true}</b> (the CLIENT's
     * copy of the local player - the server's copy is a follower and rebases instead of dropping),
     * <b>148 are at {@code tiltDeg} of 1.1 deg or less</b>, and <b>150 report {@code shipObstacles}
     * of 1 or more</b>, i.e. an upright ship and a body with deck support under it. {@code carrySeen}
     * is 0.0 at nearly all of them, so the ship was not moving either. Each burst is bracketed by
     * {@code [FF-TRACE/WALK] forward=0.98} lines: the body was WALKING.</p>
     *
     * <p>The releases' own numbers name the shape: the released {@code dSub} equals, in magnitude and
     * with the opposite sign, the SERVER's {@code MoverType.PLAYER} step on the same tick (e.g. server
     * {@code d=(-0.0516, -9.9e-5, 0.20830)} against client {@code dSub=(0.0516, -2e-10, -0.20830)}),
     * with {@code frameMoved} at zero. The body's live point sits exactly one walk step BEHIND the
     * point this class committed - the "walking thrash whose entityMoved exactly negated this commit's
     * motion" the resolver's own drag-suppression comment names.</p>
     *
     * <p>The idle window before the walk is the control - a body on a moving platform needs its own
     * no-change leg in the SAME run, or a green walk leg cannot be told from an instrument that never
     * fires - and it doubles as the sensitivity witness. The walk is taken in short bursts with a 180-degree turn between them, because the
     * fixture's deck is 5x5: one long hold would walk him off it and the leg would measure the edge
     * rather than the guard.</p>
     */
    @Pins("HOLD-1")
    @Test
    public void aCrewMemberWalkingHisOwnDeckIsNeverReleasedByTheExternalMoveGuard() throws Exception {
        requireHeIsHeldThroughAWalk(site(), "ordinary world coordinates");
    }

    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(40);",
            why = "an absence; `resolved=` in the message is the window's measured width. Overshoot only lengthens"
                    + " a control that must stay at zero — the strict direction.")
    private void requireHeIsHeldThroughAWalk(FixtureSite site, String where) throws Exception {
        // Allocated, not chosen; see the sibling above for why the Y was a nameless `by = 64`.
        final int bx = site.x, by = site.y, bz = site.z;

        buildShip(site);
        leaveTheAssemblyOutOfClientRange();
        Events events = serverEvents();
        long captureMark = events.markInstrumented();
        putOnTheDeckBesideTheSeat(0.5);
        ShipIdentity.awaitCaptureHeldBy(events, captureMark, scenarioShipId,
                "the crew member must be TAKEN by THIS ship's deck"
                + " before he walks on it (" + where + ")", CAPTURE_BUDGET_TICKS);
        // Read ONCE, and proved to be about THIS ship: the two execs this replaces
        // printed one sample and asserted a second, and neither said which craft
        // held the body.
        DeckCapture deckCapture2 = deckCaptureOfThisShip(scenarioShipId,
                "the capture this assertion reads must be on this scenario's own ship");
        scenario().requireArranged("he must be captured on the deck before he walks (" + where + "): "
                        + deckCapture2.raw(),
                deckCapture2.alreadyTracked);

        // CONTROL, same body, same deck, same window length, stimulus absent. Counted off the
        // client's own release records - see the roll leg for why a difference of two counter reads
        // could not fail.
        long idleReleaseMark = clientEvents().mark();
        long idleMark = lastClientTick();
        advanceServerAndClient(40);
        String idleHistory = clientTickHistory();
        String idleReleases = clientReleases(idleReleaseMark, "the standing-still control window");
        long dropsIdle = guardReleases(idleReleases);
        int resolvedIdle = resolvedSince(idleHistory, idleMark);

        // THE STIMULUS: a real key on the real client input surface, in bursts that keep him on a
        // 5x5 deck. The turn between bursts is a real look, so each burst walks the way he faces.
        long walkMark = lastClientTick();
        long walkReleaseMark = clientEvents().mark();
        double walked = walkInBursts();
        String walkHistory = clientTickHistory();
        String walkReleases = clientReleases(walkReleaseMark, "a walk the resolver swept and committed");
        long dropsWalk = guardReleases(walkReleases);
        int resolvedWalk = resolvedSince(walkHistory, walkMark);
        int inputTicks = inputTicksSince(walkHistory, walkMark);
        int offDeckTicks = offDeckTicksSince(walkHistory, walkMark);
        DeckCapture capAfter = DeckCapture.read(c -> read(c).raw());

        String observed = "\n  " + where
                + "\n  idle (control, client ticks after " + idleMark + "): drops=" + dropsIdle
                + " resolved=" + resolvedIdle
                + "\n  walking (client ticks after " + walkMark + "):        drops=" + dropsWalk
                + " resolved=" + resolvedWalk
                + " inputTicks=" + inputTicks + " offDeckTicks=" + offDeckTicks
                + " walked=" + walked
                + "\n  releases while idle:    " + idleReleases
                + "\n  releases while walking: " + walkReleases
                + "\n  capture after=" + capAfter.raw()
                + "\n" + mover()
                + "\n  CLIENT per-tick record:\n" + walkHistory;
        System.out.println("[walk-hold]" + observed);

        // ARRANGEMENT first, so a clean result can never be the instrument's silence.
        scenario().requireArranged("the client must have resolved the body through both windows, or "
                + "neither count means anything" + observed, resolvedIdle >= RESOLVED_TICKS_MIN && resolvedWalk >= RESOLVED_TICKS_MIN);
        scenario().requireArranged("the resolver must have SEEN the walk input, or the key never "
                + "reached the client's movement path" + observed, inputTicks >= INPUT_TICKS_MIN);
        scenario().requireArranged("he must actually have covered ground on the deck" + observed,
                walked > 1.0);
        scenario().requireArranged("he must have stayed ON the deck for the whole walk - a body that "
                + "walked off the edge is measuring the edge, not the guard" + observed,
                offDeckTicks == 0);
        scenario().requireArranged("he must still be captured ABOARD at the end" + observed,
                capAfter.alreadyTracked);
        scenario().requireArranged("...and ABOARD THE DECK HE WALKED ON — a body that ended the walk"
                + " held by a neighbouring hull satisfies the line above, and the drop counts below"
                + " would then be about a deck he is no longer on" + observed,
                capAfter.anchoredOn(scenarioShipId));
        assertEquals("CONTROL: the guard must be quiet while he stands still - otherwise the count "
                + "during the walk is not attributable to the walk" + observed, 0L, dropsIdle);

        assertEquals("a crew member's own walk must not count as someone else moving him: the "
                + "external-move guard released the deck capture " + dropsWalk + " time(s) across "
                + resolvedWalk + " resolved ticks of walking on a still, upright deck. Between a "
                + "release and the re-capture the body belongs to vanilla and to the physics mod, "
                + "which is what a player feels as being dragged along his own deck." + observed,
                0L, dropsWalk);
    }

    /**
     * Put him a tenth of a block over the deck, one cell off the seat along +X. The walks go along Z,
     * and from here every cell they cross is bare deck. The ship's pose is not a deck point: on the
     * with-pilot-deck craft the centre of mass sits under the seat's column, and a walk from there
     * steps onto the pilot seat, an eighth of a block over the deck, where he is not on the deck
     * (measured 2026-10-15: offDeckTicks=2, both at the seat's height).
     */
    private void putOnTheDeckBesideTheSeat(double forwardOffsetBlocks) throws Exception {
        PilotSeat seat = PilotSeat.byId(c -> read(c).raw(), 0, scenarioShipId)
                .requireFound("the seat names this ship's deck in its subspace");
        // The seat stands on the deck, so the deck's top is the seat block's own floor.
        Reply at = Reply.of(read("stellurgytest vs to-world 0 id " + scenarioShipId + " "
                + (seat.seatX + 1.5) + " " + (seat.seatY + 0.1) + " " + (seat.seatZ + forwardOffsetBlocks)).raw());
        scenario().requireArranged("the deck point beside the seat must map to the world through this"
                + " ship: " + at, at.ok());
        arrange("tp @a " + at.number("worldX") + " " + at.number("worldY") + " " + at.number("worldZ") + " 0 0");
    }

    /** Walk bursts, and ticks per burst: short enough that the body stays on a 5x5 deck, and enough
     *  of them that a per-tick misfire cannot hide in a single burst. */
    private static final int WALK_BURSTS = 4;
    /** Six, measured: ten carried him 2.3 blocks per burst and off a deck whose half-width is 2.5,
     *  and the leg then measured the deck edge instead of the guard. */
    private static final int WALK_BURST_TICKS = 6;

    /** Walk him back and forth across the deck with a real key; returns the ground he covered. */
    @Wait(shape = Wait.Shape.STIMULUS, at = "for (int burst = 0; burst < WALK_BURSTS; burst++) {",
            why = "each burst turns the body and holds W for WALK_BURST_TICKS — the loop is the walk itself, and"
                    + " the ground covered is summed from the two position reads around each burst. It exits on"
                    + " its count alone; nothing in it is a verdict.")
    private double walkInBursts() throws Exception {
        double walked = 0.0;
        for (int burst = 0; burst < WALK_BURSTS; burst++) {
            bot().setLook(burst % 2 == 0 ? 0f : 180f, 0f);
            bot().waitWorldTicks(4);
            double[] from = clientPos();
            long beforeTick = lastClientTick();
            bot().holdKey(Keyboard.KEY_W);
            bot().waitWorldTicks(WALK_BURST_TICKS);
            bot().releaseKey(Keyboard.KEY_W);
            double[] to = clientPos();
            walked += distance(from, to);
            System.out.println("[walk-burst] index=" + burst + " fromWorld=" + java.util.Arrays.toString(from)
                    + " toWorld=" + java.util.Arrays.toString(to)
                    + " resolvedUpdates=" + (lastClientTick() - beforeTick));
        }
        return walked;
    }

    /**
     * A server tick BURST must not cost a crew member his deck capture.
     *
     * <p>This test fails if production breaks the contract that <b>the external-move guard's
     * per-tick allowance means the same thing across a tick that really took three seconds as across
     * one that took fifty milliseconds</b>. The guard compares a raw subspace delta against a flat
     * 0.2 blocks and calls anything larger a foreign teleport; across a skipped-tick burst the two
     * sides of the same body legitimately arrive that far apart, and the release hands a body the
     * resolver was holding back to vanilla and to the physics mod.</p>
     *
     * <p><b>Why this stimulus, out of everything the report mentioned.</b> Correlation over the whole
     * reporter's log, not one line: <b>150 of the 174</b> {@code externalMove(sub)} releases fall
     * within 20 seconds of a {@code "Can't keep up! ... skipping N tick(s)"} warning, 30 of them
     * within 5 - and the eleven stalls in those logs skip 53 to 64 ticks each. The tilt, the space
     * cell, the inverted deck and the relog are all things the reporter happened to be doing; the
     * stall is the thing that keeps arriving just before the releases. So the stall is the driver and
     * the rest are conditions, and this leg reproduces the driver on the plainest possible subject:
     * an upright, stationary ship on a planet, exactly the arrangement whose walking leg is green.</p>
     *
     * <p>The walk is part of the stimulus, not decoration, and the leg carries BOTH halves of it as
     * separate windows: a freeze with the body standing still, and a freeze with the key held ACROSS
     * it. Only the second one lets the two sides diverge - the client keeps ticking and keeps walking
     * him while the server's copy stands frozen, so the resumed loop has to absorb the whole
     * accumulated step at once. A freeze on a body that was not moving has nothing to catch up on,
     * which is why it is the control rather than the stimulus.</p>
     */
    @NotYetRed(prose = "the CONTROL verdict (\"CONTROL A: the guard must be quiet for the same walk without a"
            + " stall\") has not been seen red against the current code: the deck frame holds the walker now and"
            + " releases him only at {@code DeckFrameTick#release} at {@code noteReleased(entity, reason)}, and no"
            + " break there has been run. The guard this javadoc describes was removed on 2026-09-16, so the"
            + " count asks whether ANY release happens during an ordinary walk. The old witness, 2026-09-28, was"
            + " taken on the travel resolver deleted on 2026-10-06: a flat 0.05-block step guard re-added to its"
            + " tick on the client, firing once, gave \"CONTROL A: the guard must be quiet for the same walk"
            + " without a stall\"; the same guard firing on every step failed the arrangement first (\"the client"
            + " must have resolved the body through every window\").")
    @Pins("HOLD-1")
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(20);",
            why = "the stall probe answers only once the loop resumes, so these ticks are the post-resume half of"
                    + " the window, where the two sides re-converge and any release would land. Overshoot only"
                    + " lengthens it.")
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(15);",
            why = "`resolved=` in the message is its measured width. Overshoot only lengthens the watch for a"
                    + " release that must not come.")
    public void aCrewMemberIsNotReleasedWhenTheServerSkipsATickBurst() throws Exception {
        final FixtureSite site = site();
        final int bx = site.x, by = site.y, bz = site.z;

        buildShip(site);
        Events events = serverEvents();
        long captureMark = events.markInstrumented();
        long clientContact = clientEvents().mark();
        putOnTheDeckBesideTheSeat(-1.5);
        ShipIdentity.awaitCaptureHeldBy(events, captureMark, scenarioShipId,
                "the crew member must be TAKEN by THIS ship's deck"
                + " before the server is made to stall under him", CAPTURE_BUDGET_TICKS);
        clientEvents().awaitRecordWithFields(clientContact, "deck_contact",
                "the no-stall control must start after the local body lands on the deck", 100,
                "ship", scenarioShipId);
        // Read ONCE, and proved to be about THIS ship: the two execs this replaces
        // printed one sample and asserted a second, and neither said which craft
        // held the body.
        DeckCapture deckCapture3 = deckCaptureOfThisShip(scenarioShipId,
                "the capture this assertion reads must be on this scenario's own ship");
        scenario().requireArranged("he must be captured on the deck before the server stalls: "
                        + deckCapture3.raw(),
                deckCapture3.alreadyTracked);

        // CONTROL: the same body, the same deck, the same walk - without the stall. The walking leg
        // measures this too, but it has to be in THIS run: a control from another boot has a
        // different ship pose and a different settle history.
        // Counted off the client's own release records - see the roll leg for why a difference of
        // two counter reads could not fail.
        // No idle lead-in before the walk: the window's own witness is `resolvedControl`, which the
        // walk alone fills, and the capture it needs is the link above — the server's copy of a
        // walking player moves on the client's position packets, so it cannot reach the deck
        // before the client's body has.
        long controlReleaseMark = clientEvents().mark();
        long controlMark = lastClientTick();
        double controlWalked = walkInBursts();
        String controlHistory = clientTickHistory();
        String controlReleases = clientReleases(controlReleaseMark, "the same walk WITHOUT a stall");
        long dropsControl = guardReleases(controlReleases);
        int resolvedControl = resolvedSince(controlHistory, controlMark);

        // CONTROL B: the stall with the body STANDING STILL. Measured because it separates the two
        // halves of the driver - a frozen tick loop on its own, versus a frozen tick loop while the
        // client keeps resolving movement the server has not applied yet.
        long idleStallMark = lastClientTick();
        long idleStallReleaseMark = clientEvents().mark();
        String idleStall = arrange("stellurgytest server stall " + STALL_MS).raw();
        advanceServerAndClient(20);
        String idleStallReleases = clientReleases(idleStallReleaseMark,
                "the same freeze with him standing still");
        long dropsIdleStall = guardReleases(idleStallReleases);
        int resolvedIdleStall = resolvedSince(clientTickHistory(), idleStallMark);

        // THE DRIVER: the key is HELD ACROSS the freeze. The client keeps ticking and keeps walking
        // him while the server's copy of him stands frozen; when the loop resumes, one server tick
        // has to absorb everything the client did meanwhile. That accumulated step is what the
        // reporter's log shows the guard measuring against its flat per-tick 0.2 blocks.
        //
        // The no-stall bursts can leave him anywhere along the finite lane. Establish the far-end
        // start again, outside the measured window, so a reverse approach cannot walk him off it.
        long driverContact = clientEvents().mark();
        putOnTheDeckBesideTheSeat(-1.5);
        clientEvents().awaitRecordWithFields(driverContact, "deck_contact",
                "the moving-stall window must start with the local body landed on its runway", 100,
                "ship", scenarioShipId);
        bot().setLook(0f, 0f);
        long stallMark = lastClientTick();
        long stallReleaseMark = clientEvents().mark();
        double[] beforeStalledWalk = clientPos();
        bot().holdKey(Keyboard.KEY_W);
        String stall = arrange("stellurgytest server stall " + WALK_STALL_MS).raw();
        // Released the instant the loop resumes, and the window closed with it. The releases this leg
        // is about arrive as the two sides re-converge, within a tick or two of the resume; every
        // further tick with the key held only spends runway. Under parallel load the round trips
        // stretch, and a 1000 ms freeze with six trailing ticks walked him 6.0 blocks off a deck
        // 5 across - the leg then measured the deck edge and said so (offDeckTicks=3).
        bot().releaseKey(Keyboard.KEY_W);
        double stalledWalked = distance(beforeStalledWalk, clientPos());
        // The window stays open a while longer with the key DOWN: the re-convergence takes a few
        // ticks, and a window that closes on the release tick is too short to be witnessed (14
        // resolved ticks, against the 20 every other window in this class is held to). Nothing walks
        // here, so the runway is not spent.
        advanceServerAndClient(15);
        String stallHistory = clientTickHistory();
        String stallReleases = clientReleases(stallReleaseMark, "a walk held ACROSS the freeze");
        long dropsAfterStall = guardReleases(stallReleases);
        int resolvedAfterStall = resolvedSince(stallHistory, stallMark);
        int offDeckAfterStall = offDeckTicksSince(stallHistory, stallMark);
        DeckCapture capAfter = DeckCapture.read(c -> read(c).raw());

        String observed = "\n  control A, walk, no stall (client ticks after " + controlMark + "):   drops="
                + dropsControl + " resolved=" + resolvedControl + " walked=" + controlWalked
                + "\n  control B, stall while idle (client ticks after " + idleStallMark + "): drops="
                + dropsIdleStall + " resolved="
                + resolvedIdleStall + "  " + idleStall.substring(Math.max(0, idleStall.indexOf('{')))
                + "\n  walk ACROSS the stall (client ticks after " + stallMark + "):       drops="
                + dropsAfterStall + " resolved="
                + resolvedAfterStall + " walked=" + stalledWalked
                + " offDeckTicks=" + offDeckAfterStall
                + "\n  stall probe: " + stall
                + "\n  releases, control A:      " + controlReleases
                + "\n  releases, control B:      " + idleStallReleases
                + "\n  releases across the walk: " + stallReleases
                + "\n  capture after=" + capAfter.raw()
                + "\n" + mover();
        System.out.println("[tick-burst]" + observed);

        scenario().requireArranged("both freezes must really have SKIPPED ticks, or nothing was driven - "
                        + "a stall that advanced the world clock normally is not a stall" + observed,
                Reply.of(stall).ok() && stalledTicks(stall) <= WALK_STALL_MS / 200
                        && Reply.of(idleStall).ok()
                        && stalledTicks(idleStall) <= STALL_MS / 200);
        scenario().requireArranged("the client must have resolved the body through every window"
                        + observed,
                resolvedControl >= RESOLVED_TICKS_MIN && resolvedIdleStall >= RESOLVED_TICKS_MIN
                        && resolvedAfterStall >= RESOLVED_TICKS_MIN);
        scenario().requireArranged("he must have covered ground both times he walked - the walk"
                        + " across the freeze has to drive the two sides at least "
                        + STIMULUS_SLACK_MULTIPLE + "x the guard's own slack (" + GUARD_SLACK_BLOCKS
                        + " blocks), i.e. more than " + STIMULUS_BLOCKS + ", or the resumed loop has"
                        + " nothing to absorb and the pin below is arithmetic rather than a contract"
                        + observed,
                controlWalked > 1.0 && stalledWalked > STIMULUS_BLOCKS);
        // ON THE DECK, read as the deck's own verdict: a release for having LEFT it. Ticks in the air
        // are not that — measured 2026-10-04, the walk ran into the seat column and vanilla's
        // auto-jump put him on top of it, eight airborne ticks and never off the craft (a body the
        // deck frame holds walks by vanilla's own travel, auto-jump included). `offDeckTicks` stays in
        // the message as a reading.
        long leftTheDeck = Events.records(stallReleases).stream()
                .filter(r -> "noDeckBelow".equals(Events.text(r, "reason"))
                        || "leftShipRegion".equals(Events.text(r, "reason")))
                .count();
        scenario().requireArranged("he must have stayed ON the deck across the stall - a body that "
                + "walked off the edge is measuring the edge, not the guard" + observed,
                leftTheDeck == 0);
        assertEquals("CONTROL A: the guard must be quiet for the same walk without a stall, or the "
                + "count across the stall is not attributable to it" + observed, 0L, dropsControl);

        assertEquals("a skipped-tick burst must not cost a crew member his deck capture: the "
                + "external-move guard released him " + dropsAfterStall + " time(s) when the server "
                + "froze for " + WALK_STALL_MS + " ms with his walk key held - against "
                + dropsControl + " for the same walk with no freeze, and " + dropsIdleStall
                + " for the same freeze with him standing still. Its allowance is per TICK and flat, "
                + "so everything the client resolved while the loop was frozen arrives in one server "
                + "tick and is measured against the budget of a tick that took 50 ms." + observed,
                0L, dropsAfterStall);
    }

    /** How long the server's tick loop is frozen: the reporter's own stalls ran 2.87-3.22 s and
     *  skipped 53-64 ticks. */
    private static final int STALL_MS = 3000;

    /** The freeze he WALKS across is shorter, and the reason is the fixture's runway rather than the
     *  mechanism: at ~0.117 blocks per client tick a full three-second freeze carries him seven
     *  blocks, and this deck is five across. Ten skipped ticks already put ten times the guard's
     *  per-tick assumption into one server tick, and leave slop for the round trips to stretch
     *  under parallel load. */
    private static final int WALK_STALL_MS = 500;

    /**
     * The slack the external-move guard allows before it calls a step a foreign teleport, in blocks
     * — the quantity this leg's stimulus has to beat, and the only one it has to beat.
     *
     * <p>Named here because the arrangement gate below is DERIVED from it rather than guessed. What
     * stood there was a flat "he must have walked more than one block", a number nothing in the
     * mechanism asks for: it happened to sit just above what a 500 ms freeze buys a body starting
     * from a standstill, so the leg rejected runs that had produced the stimulus perfectly well.
     * Measured 2026-09-06 — {@code walked=0.978} across the freeze, against a control walk of 4.13
     * over four times as many key-down ticks, with {@code offDeckTicks=0} and 27 resolved ticks in
     * the window: a body that walked nearly five times the guard's slack and was called a body that
     * did not walk.</p>
     *
     * <p>It is deliberately not read off production: the guard's epsilon is private, and a test that
     * reached in for it would fail on the day the field is renamed rather than on the day the
     * contract breaks. The number is the one the leg's own prose already quotes.</p>
     */
    private static final double GUARD_SLACK_BLOCKS = 0.2;

    /** How many times the slack the walk must cover, so the divergence is unmistakably the walk's
     *  and not a rounding of the deck's carry. */
    private static final int STIMULUS_SLACK_MULTIPLE = 3;

    /** The arrangement floor the two numbers above produce. */
    private static final double STIMULUS_BLOCKS = STIMULUS_SLACK_MULTIPLE * GUARD_SLACK_BLOCKS;

    /** Ticks the world clock advanced across the stall probe's window - the witness that it really
     *  froze the loop rather than sleeping a command thread beside it. */
    private static long stalledTicks(String stallJson) {
        Reply mReply = Reply.of(stallJson);
        return mReply.has("ticksAdvanced") ? (long) mReply.number("ticksAdvanced") : Long.MAX_VALUE;
    }

    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(ROLL_WINDOW_TICKS);",
            why = "overshoot is lenient, and the gate it feeds is the arrangement for the relog, not the relog's"
                    + " verdict.")
    public void aPlayerWhoRelogsOnAnInvertedDeckStaysAboardIt() throws Exception {
        final FixtureSite site = site();
        final int bx = site.x, by = site.y, bz = site.z;

        // Capture the client player on the OPEN top deck while the ship is upright, then roll the
        // ship to inverted UNDER him - the capture carries his deck spot through the roll, leaving
        // him standing on the deck of an inverted ship (hanging under the hull in world terms).
        Events events = serverEvents();
        long captureMark = events.markInstrumented();
        double[] ship = buildShip(site);
        arrange("tp @a " + ship[0] + " " + (ship[1] + 4) + " " + ship[2] + " 0 0");
        ShipIdentity.awaitCaptureHeldBy(events, captureMark, scenarioShipId,
                "the player must be TAKEN by THIS ship's deck while the"
                + " ship is still upright - the capture is what carries his deck spot through the"
                + " roll", CAPTURE_BUDGET_TICKS);
        // Read ONCE, and proved to be about THIS ship: the two execs this replaces
        // printed one sample and asserted a second, and neither said which craft
        // held the body.
        DeckCapture deckCapture4 = deckCaptureOfThisShip(scenarioShipId,
                "the capture this assertion reads must be on this scenario's own ship");
        assertTrue("the player must be captured on the deck before the roll: "
                + deckCapture4.raw(),
                deckCapture4.alreadyTracked);

        double h = Math.toRadians(170.0) / 2.0;
        assertTrue("attitude hold must accept the inversion",
                Reply.of(arrange("stellurgytest vs point-by-id 0 " + scenarioShipId + " "
                        + Math.cos(h) + " " + Math.sin(h) + " 0.0 0.0").raw()).bool("commanded"));
        // An attitude CONVERGING under the hold is a physical value and not a link — production
        // never decides it has arrived — so this is a WINDOW and one read. It was a poll whose exit
        // condition is the gate below, which is the one shape question 2 does not license however
        // physical the value: its green says "some sample was inverted". The same window as the
        // roll leg above, for the same reason: the hold slews at ~2 rad/s, half a turn is ~31
        // ticks, and the attitude is HELD once reached.
        //
        // Read through the shared upYOf, which uses the full expression: the single-axis shortcut
        // this leg carried (1 - 2*qx^2) answers a confident 1.0 for a ship that rolled about a
        // different axis, and the sibling deck-crew leg records exactly that mistake.
        // READ BOTH ENDS of the window, so a red says WHICH failure it is. Measured 2026-09-15 in a
        // full-tier gate: this leg failed at upY=0.9999929 — not part-way through a slew that needed
        // longer, but a ship that had not moved AT ALL, with `commanded:true` in hand. A one-ended
        // read cannot tell "the hold is still slewing" from "the hold never started", and those have
        // opposite fixes: the first is a window too short, the second is a command that was accepted
        // and did nothing, which no wait can repair.
        double upYBefore = upYOf(shipInfo());
        advanceServerAndClient(ROLL_WINDOW_TICKS);
        double upY = upYOf(shipInfo());
        assertTrue("the ship must be (near-)inverted for the relog to be able to drop the player"
                + " (upY went " + upYBefore + " -> " + upY + " across " + ROLL_WINDOW_TICKS
                + " ticks). If those two are equal the attitude hold never started and the window is"
                + " innocent; if they differ it was still slewing and the window is short.",
                upY < INVERTED_UP_Y);
        DeckCapture capBefore = DeckCapture.read(c -> read(c).raw());
        assertTrue("the player must still be captured on the inverted deck before the relog: "
                + capBefore.raw(), capBefore.alreadyTracked);
        // The BEFORE half of "his capture came back on his ship" — pinned here so the after half has
        // something to be equal to, rather than merely being captured by whatever is around.
        capBefore.requireAnchoredOn( scenarioShipId,
                "the capture the relog must restore is the one on THIS scenario's inverted deck");
        double preY = bot().reportState().get("playerY").getAsDouble();

        // The REAL relog: full server logout (player data saved) + fresh login. Both marks first -
        // the client JVM is REUSED across a reconnect, so its log still holds this session and zero
        // would be the whole scenario rather than the relog.
        long relogMark = events.markInstrumented();
        long clientRelogMark = clientEvents().mark();
        bot().reconnect();
        bot().waitForWorld();
        // The rejoined client must be given a world, and the resolver must TAKE him again. The two
        // are read off the two logs separately: cross-side order within a tick is undefined.
        clientEvents().await(clientRelogMark, "client_dimension_changed",
                "the reconnected client must be given a world before anything can be asked about"
                        + " where it put him", CAPTURE_BUDGET_TICKS);
        // Carrying HIS ship's name, not merely of this type: "the deck TOOK him again" is a claim
        // about the deck he logged out on, and a record written by any other hull's capture would
        // satisfy a type-only wait and start the mode loop below at the wrong moment.
        ShipIdentity.awaitCaptureHeldBy(events, relogMark, scenarioShipId,
                "after the relog HIS deck must TAKE him again -"
                + " a body nobody captured is one vanilla and the physics mod are holding, which"
                + " under an inverted hull is a fall", CAPTURE_BUDGET_TICKS);
        // ABOARD specifically. A hull-stand catch (falling under the inverted hull until the hull
        // geometry stops the body somewhere) is exactly the captured-but-world-camera desync of the
        // original report, and it must NOT satisfy this contract — so the capture above is the link
        // that he was taken, and this is the link that says in WHICH mode.
        String modes = awaitCommittedAboardOnHisShip(events, relogMark, clientRelogMark,
                "after a relog on an inverted deck the player must be captured ABOARD again, not"
                        + " held with world semantics wherever the inverted hull stopped him");
        DeckCapture capNow = DeckCapture.read(c -> read(c).raw());
        double postY = bot().reportState().get("playerY").getAsDouble();
        System.out.println("[relog] preY=" + preY + " postY=" + postY + " dY=" + (postY - preY)
                + " modes=" + modes);
        System.out.println("[relog] cap=" + capNow.raw());
        // What the client DID with the deck hold's restore seed - APPLY, KEEP_PREEXISTING,
        // ALREADY_SEEDED, EXPIRE or WAIT. The five-way verdict is the difference between "he was
        // put back on his deck point" and "the hold expired and vanilla had him", and nothing else
        // in this run distinguishes them.
        System.out.println("[relog] client seed decisions :: " + clientSeedDecisions(clientRelogMark));

        // Relog persistence. The ABOARD half is the link above — it fails there, with the sequence
        // of modes production committed — so what is left is the other half: he is still AT the
        // deck spot he logged out on, never handed to world gravity for a visible fall.
        // WHAT ENDED THE EPISODE, and it takes BOTH records to answer. `deck_released` names a
        // release and its reason — but an episode can also end with no release at all: a capture
        // that OVERWRITES the state ends the previous one silently, and the only tell is the `from`
        // field of the `deck_entered` naming the new holder. Reading the releases alone would
        // report "nothing released him" for a body that was taken off his ship by a second capture.
        // TWO MARKS AND NOT ONE. The client and the server keep SEPARATE sequences, so a server
        // mark read against the client log answers about the wrong numbering; each side is read
        // with its own.
        assertTrue("after a relog the player must still be AT his deck spot, not fallen off "
                + "(preY=" + preY + " postY=" + postY + "): " + capNow.raw()
                + "\n  CLIENT releases since the relog: "
                + clientEvents().since(clientRelogMark, "deck_released")
                + "\n  CLIENT captures since the relog (read `from` for a silent hand-over): "
                + clientEvents().since(clientRelogMark, "deck_entered")
                + "\n  SERVER releases since the relog: " + events.since(relogMark, "deck_released")
                + "\n  SERVER captures since the relog: " + events.since(relogMark, "deck_entered"),
                Math.abs(postY - preY) < BACK_AT_HIS_SPOT_BLOCKS);
    }

    /**
     * A deadline for a returning crew member's deck hold to END, in server ticks. Not a guess at how
     * long a capture takes: the hold gives itself up at 200 ticks ({@code DeckHold#HOLD_WINDOW_TICKS})
     * and writes an end record then too, so a healthy and a broken hold both end inside it.
     */
    private static final int HOLD_END_BUDGET_TICKS = 240;

    /**
     * A declared deck hold puts a crew member on its deck point by ONE teleport, and his
     * client applies it ONCE. After that the hold only asks his client to take him, and his client
     * treats every re-send as the request it already answered — so neither side ever teleports him
     * again, and the hold never stands between him and his own clicks (a server that has sent a
     * teleport drops the player's block clicks until his client confirms it).
     *
     * <p>The target is in the actual field. Its incoming block data is held until repeated copies
     * arrive, so this exercises a real waiting intent rather than a point no deck may take.
     * Another copy is delivered after success to expose a second application even if the server
     * already stopped asking.</p>
     */
    @RedWitness(verdict = "by one teleport", member = "DeckHold#onPlayerTick",
            at = "if (!hold.pinned)", replacedBy = "if (Boolean.TRUE)",
            fails = "a declared hold must put him on its deck point by one teleport, then only ask", on = "2026-11-27")
    @RedWitness(verdict = "his client must apply it once", member = "DeckBoarding#tryApplyPendingSeed",
            at = "boolean taken = DeckFrameTick.holdSeeded(body, slot.intentSequence, slot.shipId, slot.subX, slot.subY, slot.subZ, world);"
                    + " slot.ended = true;",
            replacedBy = "boolean taken = DeckFrameTick.holdSeeded(body, slot.intentSequence, slot.shipId, slot.subX, slot.subY, slot.subZ,"
                    + " world); pendingSeedsIn(body.world).remove(slot); if (taken) { DeckFrameTick.episodeOf(body).seedIntentSequence = 0; }",
            fails = "...and his client must apply it once, however many times it is asked", on = "2026-11-27")
    @RedWitness(member = "MixinNetHandlerServerTeleportCount#stellurgy$sendTeleportOrigin",
            at = "stellurgy$automaticTeleportDepth != 0", replacedBy = "false",
            fails = "his client must take the hold's point at all", on = "2026-11-27")
    @RedWitness(member = "MixinNetHandlerClientTeleportCount#stellurgy$rememberTeleportOrigin",
            at = "stellurgy$teleportOrigins.put(teleportId, automatic);", replacedBy = "",
            fails = "his client must take the hold's point at all", on = "2026-11-27")
    @Pins({"HOLD-2", "HOLD-3"})
    @Test
    public void aDeclaredHoldPutsHimOnItsDeckPointByOneTeleport() throws Exception {
        leaveTheAssemblyOutOfClientRange();
        String ship = assembleServerCraft(site());
        scenario().requireArranged("the repeated-request experiment must start without an older server capture",
                !DeckCapture.read(c -> read(c).raw()).alreadyTracked);
        PilotSeat seat = PilotSeat.byId(c -> read(c).raw(), 0, ship)
                .requireFound("the seat names this ship's deck in its subspace");
        ClientWindow chunks = ClientWindow.openWithFactory(bot(),
                dev.stannismod.stellurgy.test.trace.ClientChunkArrivalHold.class.getName(),
                "openAroundBlockCell", seat.seatX + 1, seat.seatZ + 1, 2);
        Events events = serverEvents();
        Events client = clientEvents();
        long holdMark = events.markInstrumented();
        long clientHoldMark = client.mark();
        try {
        Reply armed = Reply.of(arrange("stellurgytest player hold-on-deck " + ship + " "
                + (seat.seatX + 1.5) + " " + (seat.seatY + 0.1) + " " + (seat.seatZ + 1.5)).raw());
        scenario().requireArranged("the hold must be armed on this ship: " + armed,
                armed.bool("held") && ship.equals(armed.text("heldFor")));
        Reply delivered = Reply.of(client.awaitRecordWithFields(clientHoldMark, "deck_seed_arrived",
                "the waiting hold's real request must reach the client", CAPTURE_BUDGET_TICKS,
                "ship", ship, "restore", "true"));
        long request = delivered.longInteger("intent");
        events.awaitMatching(holdMark, "deck_hold_asked",
                history -> Events.recordsWhere(history, "who", BOT).size() > 1,
                "more than one server request", "the hold must ask again without teleporting again",
                CAPTURE_BUDGET_TICKS);
        String waitingPins = events.since(holdMark, "deck_hold_pin");
        assertTrue("a declared hold must put him on its deck point by one teleport, then only ask: "
                        + waitingPins,
                Events.recordsWhereAll(waitingPins, "who", BOT, "where", "deckPoint").size() == 1);
        client.awaitRecordWithFields(clientHoldMark, "ship_frame_seed",
                "his client must take the hold's point at all: first it waits for missing block data",
                CAPTURE_BUDGET_TICKS, "ship", ship, "outcome", "pending-field-data");
        client.awaitMatching(clientHoldMark, "deck_seed_arrived",
                history -> Events.recordsWhereAll(history, "ship", ship, "intent", String.valueOf(request)).size() > 1,
                "more than one actual copy of the same request", "the waiting hold must really ask repeatedly",
                CAPTURE_BUDGET_TICKS);
        int delayed = Integer.parseInt(chunks.call("release"));
        scenario().requireArranged("the valid target must really have waited on chunk packets", delayed > 0);

        // LINK: the hold's own end, whichever way it ends.
        String end = events.awaitRecordWithField(holdMark, "deck_hold_ended", "who", BOT,
                "the hold must end", HOLD_END_BUDGET_TICKS);
        int asked = Events.recordsWhere(events.since(holdMark, "deck_hold_asked"), "who", BOT).size();
        // The hold must have spent more than one tick on its point — one that ended on its first tick
        // keeps "one teleport" whatever it would have done on the next.
        scenario().requireArranged("the hold must ask his client on more than one tick before it ends"
                + " (asked " + asked + " times; it ended " + end + ")", asked > 1);
        String pins = events.since(holdMark, "deck_hold_pin");
        int teleports = Events.recordsWhereAll(pins, "who", BOT, "where", "deckPoint").size();
        assertTrue("a declared hold must put him on its deck point by one teleport, then only ask: "
                        + teleports + " teleports over the " + asked + " ticks it asked; " + pins,
                teleports == 1);
        String seeds = client.since(clientHoldMark, "ship_frame_seed");
        Events.assertInstrumentRan(seeds, "ship_frame_seed_events", "his client applied the hold's point");
        int applied = Events.recordsWhereAll(seeds, "ship", ship, "outcome", "applied").size();
        scenario().requireArranged("his client must take the hold's point at all: " + seeds, applied >= 1);
        long duplicate = resendRestoreSeed(ship, clientHoldMark);
        client.awaitRecordWithFields(duplicate, "deck_seed_handled",
                "the old request must actually finish handling after the successful capture", CAPTURE_BUDGET_TICKS,
                "ship", ship, "intent", String.valueOf(request), "recipientMatches", "true");
        seeds = client.since(clientHoldMark, "ship_frame_seed");
        applied = Events.recordsWhereAll(seeds, "ship", ship, "outcome", "applied").size();
        assertTrue("...and his client must apply it once, however many times it is asked: applied "
                + applied + " times over " + asked + " requests; " + seeds, applied == 1);
        } finally {
            try {
                chunks.close();
                act("stellurgytest player release");
            } finally {
                Disposal.ship(c -> arrange(c).raw(), events, 0, ship);
            }
        }
    }

    /**
     * A crew member who logs out WHILE WALKING must come back STANDING STILL on the spot the durable
     * record names — not sliding on in the direction he was going.
     *
     * <p><b>What this pins that the inverted-deck leg cannot.</b> That leg logs out a body at rest,
     * so the only thing it can catch is a lost position. A walking body carries something else
     * across the logout: its MOTION. The deck resolver writes the body's velocity onto the server
     * entity every tick it commits, vanilla saves that into the player file, and the fresh entity
     * comes back holding it. If the restore lets the client's own first-contact capture take the
     * body — instead of applying the deck point the record names — that velocity is inherited as
     * ship-relative motion and the crew member skates across his own deck after logging in, with no
     * input. Reported from a real session on 2026-07-27.</p>
     *
     * <p>The ship is PARKED for this leg on purpose: a stationary deck makes "the spot he left" a
     * fixed world position, so a drift of a couple of blocks cannot be confused with the deck having
     * carried him somewhere. The walk itself is witnessed (he must actually cover ground before the
     * logout), because a leg where the body never moved would pass without exercising anything.</p>
     */
    @Pins("CREW-C14")
    @Regions(of = "CREW-C14", value = "upright walking")
    @RedWitness(member = "DeckHold#onPlayerTick",
            at = "hold.shipId, hold.subX, hold.subY, hold.subZ, true",
            replacedBy = "null, hold.subX, hold.subY, hold.subZ, true",
            fails = "after the relog the client must apply the restore seed", on = "2026-11-27")
    @RedWitness(member = "DeckFrameTick#runInDeckFrame", at = "String shipId = episode.shipId;",
            replacedBy = "if (episode.seedAnchored) { episode.localMotionZ = 0.01; } String shipId = episode.shipId;",
            fails = "a crew member restored onto his deck must not SLIDE along it",
            on = "2026-11-27")
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(30);",
            why = "the creep across it is what the post-relog pin quotes; staying put is not an event.")
    @Wait(shape = Wait.Shape.STIMULUS, at = "bot().waitWorldTicks(12);",
            why = "W held — an input, not a wait.")
    @Wait(shape = Wait.Shape.WINDOW, at = "for (int i = 1; i < trace.length; i++) {",
            why = "staying put is the absence of motion, not a thing production commits, so no record could stand"
                    + " in for the reads; the samples between them are the trace a failure prints. What it"
                    + " cannot see: motion that went and came back inside one 5-tick step.")
    public void aCrewMemberWhoLogsOutWalkingComesBackStandingStillOnHisDeckSpot() throws Exception {
        final FixtureSite site = site();
        buildShip(site);
        leaveTheAssemblyOutOfClientRange();
        Reply pose = Reply.of(shipInfo());
        scenario().requireArranged("park the deck for the walking logout",
                Reply.of(arrange("stellurgytest vs teleport-ship-by-id 0 " + scenarioShipId + " "
                        + pose.number(POS_X) + " " + pose.number(POS_Y) + " " + pose.number(POS_Z)).raw()).bool("ok"));
        PilotSeat seat = PilotSeat.byId(c -> read(c).raw(), 0, scenarioShipId)
                .requireFound("the walk's runway must be located from the actual deck, not its mass centre");
        for (int dz = -2; dz <= 2; dz++) {
            Reply floor = Reply.of(read("stellurgytest block at 0 " + (seat.seatX + 1) + " "
                    + (seat.seatY - 1) + " " + (seat.seatZ + dz)).raw());
            scenario().requireArranged("the five-cell walking lane must have its actual floor: " + floor,
                    "minecraft:iron_block".equals(floor.text("block")));
        }
        // The fixture spans seatZ-2 through seatZ+2. This start leaves 4.5 blocks ahead of the body;
        // starting at the mass centre left too little runway for the walk and its coast into logout.
        Reply walkStart = Reply.of(read("stellurgytest vs to-world 0 id " + scenarioShipId + " "
                + (seat.seatX + 1.5) + " " + (seat.seatY + 0.1) + " " + (seat.seatZ - 1.5)).raw());
        scenario().requireArranged("the runway start must resolve on this craft: " + walkStart, walkStart.bool("ok"));
        Events events = serverEvents();
        long captureMark = events.markInstrumented();
        arrange("tp @a " + walkStart.number("worldX") + " " + walkStart.number("worldY")
                + " " + walkStart.number("worldZ") + " 0 0");
        ShipIdentity.awaitCaptureHeldBy(events, captureMark, scenarioShipId,
                "the player must be TAKEN by THIS ship's deck before he"
                + " walks on it - the walk he logs out carrying is only meaningful under a capture",
                CAPTURE_BUDGET_TICKS);
        // Read ONCE, and proved to be about THIS ship: the two execs this replaces
        // printed one sample and asserted a second, and neither said which craft
        // held the body.
        DeckCapture deckCapture5 = deckCaptureOfThisShip(scenarioShipId,
                "the capture this assertion reads must be on this scenario's own ship");
        assertTrue("the player must be captured on the deck before he walks: "
                + deckCapture5.raw(),
                deckCapture5.alreadyTracked);

        // A pre-relog baseline separates any idle creep from motion introduced by the restore.
        double[] idle0 = deckPoint();
        advanceServerAndClient(30);
        double[] idle1 = deckPoint();
        double idleCreep = alongDeck(idle0, idle1);
        System.out.println("[walk-relog] CONTROL idle creep along the deck over 30 ticks = "
                + idleCreep + " (" + fmt(idle0) + " -> " + fmt(idle1) + ")");

        double[] beforeWalk = clientPos();
        bot().holdKey(Keyboard.KEY_W);
        bot().waitWorldTicks(12);
        bot().releaseKey(Keyboard.KEY_W);
        double[] walking = clientPos();
        // No gap before the logout. The subject of this leg is an inherited VELOCITY, not an
        // inherited INPUT, and the release above already ended the input: `releaseKey` clears the
        // binding on the client thread before it answers, so no key is held across the reconnect
        // (the harness reuses one client JVM). A walking player's input never reaches the server at
        // all — it moves on the client's position packets — so there is nothing further to wait for,
        // and every tick spent here only bleeds off the velocity this leg exists to carry.
        // ARRANGEMENT WITNESS: he has to be genuinely under way, or the motion this leg is about
        // never exists and a green below would mean nothing.
        assertTrue("the crew member must actually cover ground on the deck before logging out "
                + "(moved " + distance(beforeWalk, walking) + " blocks)",
                distance(beforeWalk, walking) > WALKED_ON_DECK_BLOCKS);

        // Log out WHILE the body still carries that walk. The release above only stops the input;
        // the velocity is still on the entity for several ticks of drag, and it is what gets saved.
        //
        // The reference is the SERVER's position, read as the last thing before the reconnect —
        // NOT an earlier client sample. The body is still decelerating, so a sample taken before it
        // stopped names a spot he had not reached yet; measuring against one made the restore look
        // 1.3 blocks wrong when it was landing him exactly where he logged out. Even this reference
        // lags by the command's own round trip, which is why the comparison against it is a bound on
        // gross misplacement, and the TIGHT pins are the two drift windows below — drift being what
        // was actually reported from play.
        double[] logoutOffset = deckPoint();

        // Both marks before the reconnect - the client JVM is reused across it, so its own log
        // still holds the walk and zero would be the whole scenario rather than the relog.
        long relogMark = events.markInstrumented();
        long clientRelogMark = clientEvents().mark();
        bot().reconnect();
        bot().waitForWorld();
        clientEvents().await(clientRelogMark, "client_dimension_changed",
                "the reconnected client must be given a world before anything can be asked about"
                        + " where it put him", CAPTURE_BUDGET_TICKS);
        // Carrying HIS ship's name — the message already says "on something that is not this deck",
        // and a type-only wait cannot tell that case from a pass.
        events.awaitField(relogMark, "deck_entered","ship", scenarioShipId,
                "after the relog HIS deck must TAKE him again -"
                + " otherwise the drift windows below measure a body vanilla and the physics mod"
                + " are holding, on something that is not this deck", CAPTURE_BUDGET_TICKS);

        // ABOARD specifically: the capture above is the link that he was taken, and this is the
        // link that says in which MODE - a hull-stand catch is a capture too, and it is not this
        // contract. On HIS ship, because a capture on a neighbour's hull commits `aboard` in
        // exactly the same shape, and then "he did not drift" would only mean he is standing on
        // something else.
        awaitCommittedAboardOnHisShip(events, relogMark, clientRelogMark,
                "after the relog he must be captured ABOARD the deck again, or 'he did not drift'"
                        + " would just mean he is standing on something else");

        // HOW he was put back, not only that he was: the server's restore seed names his deck spot,
        // and the client must apply it. Without it the capture above is the client's own deck
        // catching a body falling from that spot - a race it sometimes wins - so a seed that never
        // reaches a player passes the link above on a good run. A restore seed outranks any capture
        // the client made for itself, so its verdict is APPLY.
        clientEvents().awaitMatching(clientRelogMark, "deck_seed_decided",
                seen -> "APPLY".equals(Events.lastField(seen, "decision")),
                "the client APPLYING the deck hold's restore seed",
                "after the relog the client must apply the restore seed the server sent for his deck"
                        + " spot (`deck_seed_arrived` says whether it reached a player at all)",
                CAPTURE_BUDGET_TICKS);

        // Everything the tight pins below measure is taken from the CLIENT's own per-tick record,
        // which starts here: the client owns this body's movement, and the server-side probe reads
        // the server's copy of it.
        long fromTick = lastClientTick();

        // Measured in the SHIP FRAME, one snapshot per sample (see deckPoint's note on the three
        // instruments that were wrong before it). The whole observation is TRACED rather than
        // sampled at two points: what a residual velocity looks like - a decaying slide - and what a
        // late re-capture looks like - a step - are indistinguishable from two readings, and the
        // difference decides which writer to go after.
        double[][] trace = new double[11][];
        String[] who = new String[11];
        trace[0] = deckPoint();
        who[0] = mover();
        for (int i = 1; i < trace.length; i++) {
            advanceServerAndClient(5);
            trace[i] = deckPoint();
            who[i] = mover();
        }
        StringBuilder path = new StringBuilder();
        for (int i = 0; i < trace.length; i++) {
            path.append(String.format(java.util.Locale.ROOT, "%nt=%-3d %s  step=%.4f  %s",
                    i * 5, fmt(trace[i]), i == 0 ? 0.0 : distance(trace[i - 1], trace[i]), who[i]));
        }
        // What the client DID with the deck hold's restore seed, as its own five-way verdict -
        // APPLY, KEEP_PREEXISTING, ALREADY_SEEDED, EXPIRE or WAIT - every decision it took since
        // the reconnect, in order. This replaces a production static that kept only the last one
        // and could not say when it was taken.
        String seeds = clientSeedDecisions(clientRelogMark);
        String seedOutcome = Events.lastField(seeds, "decision");
        System.out.println("[walk-relog] logoutDeckPoint=" + fmt(logoutOffset) + " seedOutcome="
                + seedOutcome + " arrived=" + clientEvents().since(clientRelogMark, "deck_seed_arrived")
                + " decisions=" + seeds + " trace:" + path);
        System.out.println("[walk-relog] CLIENT per-tick history (B = the client body's own "
                + "ship-frame point):\n" + clientTickHistory());

        double[] justAfter = trace[0];
        double[] oneSecondLater = trace[4];
        double[] later = trace[10];
        double slid = distance(justAfter, oneSecondLater);

        // Split by axis, because the two are different claims. ALONG the deck is the contract this
        // leg exists for - a body that inherited the walk it logged out on travels there, and that
        // is what was reported from play. ACROSS it (the deck normal, ship-frame Y) a restored body
        // legitimately settles the last fraction onto the surface it was placed just above; measured
        // at ~0.02 blocks/tick, decaying. Pinning the two together would either let a skate hide
        // inside a settle tolerance or fail the leg for a body doing exactly the right thing.
        assertTrue("a crew member restored onto his deck must not SLIDE along it: he is given a "
                + "recorded position, not re-acquired from the velocity vanilla handed his fresh "
                + "entity (moved " + alongDeck(justAfter, oneSecondLater) + " blocks along the deck "
                + "in 20 ticks with no input; the client's own seed verdicts since the relog were "
                + seeds + ", the last of them " + seedOutcome + ")" + path,
                alongDeck(justAfter, oneSecondLater) < SHIP_FRAME_DRIFT_TOLERANCE);
        assertTrue("and he must not sink through it either (moved "
                + Math.abs(justAfter[1] - oneSecondLater[1]) + " blocks along the deck normal)" + path,
                Math.abs(justAfter[1] - oneSecondLater[1]) < DID_NOT_SINK_BLOCKS);

        // And he must STAY put - not merely have stopped by then.
        double afterCreep = alongDeck(oneSecondLater, later);
        assertTrue("a restored crew member must not creep along the deck once he has landed on it "
                + "(after the relog he moved " + afterCreep
                + " blocks along the deck in 30 ticks; the same body before the relog moved "
                + idleCreep + " over the same window)" + path, afterCreep < SHIP_FRAME_DRIFT_TOLERANCE);

        // The CLIENT-side pin, and the reason it exists alongside the sampled trace above.
        //
        // ONE deck point. The client is where this body's movement is decided, and what it
        // decides each tick is a ship-frame point. Held still, that point must not travel: a body
        // given a recorded position keeps it. The reading is the client's own committed point, so
        // it carries none of the ship-transform skew that contaminates any position re-derived from
        // world coordinates while the ship is moving - and the ship IS moving here, for the first
        // second or so after a rejoin, which is exactly when this used to break.
        String history = clientTickHistory();
        double heldTravel = heldPointTravel(history, fromTick);
        int covered = resolvedSince(history, fromTick);
        System.out.println("[walk-relog] CLIENT held-point travel along the deck = " + heldTravel
                + " over " + covered + " held ticks");
        // WITNESS: "it did not travel" and "nothing was recorded" are the same number otherwise.
        assertTrue("the client must have resolved the body through the observation window, or the "
                + "two pins below cannot fail (" + covered + " ticks recorded)\n" + history,
                covered > RESOLVED_TICKS_MIN);
        assertTrue("the deck point the client holds him at must not travel along the deck with no "
                + "input (moved " + heldTravel + " blocks, bar " + SHIP_FRAME_DRIFT_TOLERANCE + ")\n"
                + history, heldTravel < SHIP_FRAME_DRIFT_TOLERANCE);

        // Gross-misplacement bound: he has to come back on the deck spot he left, not somewhere
        // else on the ship. Loose on purpose - the reference is read one command before the logout
        // and the body is still decelerating, so a few tenths of a block are the instrument's.
        assertTrue("he must come back where he logged out (deck point " + fmt(logoutOffset)
                + "), not " + distance(logoutOffset, later) + " blocks away at " + fmt(later),
                distance(logoutOffset, later) < BACK_AT_HIS_SPOT_BLOCKS);
    }

    // ---- helpers (self-contained, mirroring the other tier-2 e2e classes) ----------------------

    /**
     * The BODY's live position in the ship frame — the crew member himself, mapped through his
     * anchor ship's transform at the moment of asking.
     *
     * <p>Three instruments were tried before this one and each was wrong in its own way, which is
     * worth keeping written down: a WORLD position counts the ship carrying the body as the body
     * moving; a world position differenced against a separately-sampled ship pose counts the ship's
     * own station-keeping step (~1.5 blocks between two samples taken ticks apart) as the body
     * sliding; and the CAPTURE's committed point freezes while anything else holds the body, so a
     * pinned body reads as perfectly still. This one is a single snapshot, in the right frame,
     * derived from the body's own coordinates every time it is asked.</p>
     */
    private double[] deckPoint() throws Exception {
        DeckCapture cap = DeckCapture.read(c -> read(c).raw());
        assertTrue("the deck capture must be live to report a ship-frame point: " + cap.raw(),
                cap.alreadyTracked);
        // In WHOSE ship frame. The three numbers below are subspace coordinates of the ANCHOR ship,
        // so a capture that has moved to a neighbouring hull does not make this reading wrong-looking
        // — it silently re-expresses it in another frame, and every drift the callers compute across
        // two such samples is then a difference between two different coordinate systems.
        cap.requireAnchoredOn( scenarioShipId,
                "a ship-frame point is only comparable while it stays in ONE ship's frame");
        return new double[]{cap.bodyShipFrameX(), cap.bodyShipFrameY(),
                cap.bodyShipFrameZ()};
    }

    /**
     * WHO is moving the body, as counters rather than inference: how many ticks the ship-frame
     * resolver has committed, how many it has DECLINED (leaving the body to vanilla and to the
     * physics mod's own mover). A drift while `declined` climbs is a resolver that stepped back.
     */
    private String mover() throws Exception {
        // The SERVER's most recent resolved tick and its most recent guard pass, each as its own
        // record. Everything this used to read out of a probe
        // reply one field at a time is on those records, and each arrives NAMING the body and the
        // tick it belongs to. The reply could offer neither: it published whatever the last
        // resolution on the server had left in a static, so on a world with a second body aboard
        // anything the loop below compared across two samples could be two different subjects. The
        // probe verb it came from no longer exists.
        String srvTick = Events.lastRecord(serverEvents().since(0, "ship_frame_tick"));
        String srvGuard = Events.lastRecord(serverEvents().since(0, "deck_guard_pass"));
        return "SRV[guard=" + (srvGuard == null ? "(no pass)" : srvGuard)
                + " tick=" + (srvTick == null
                        ? "(the server has resolved no tick at all)" : Events.text(srvTick, "line"))
                + "]";
                // No client half sampled per iteration any more. It was three lifetime, JVM-global
                // counters, and on a shared client none of them described this body; the client's
                // own per-tick record and its releases are read once, at the end, where a round trip
                // does not stretch the timeline being sampled (clientTickHistory).
    }

    /**
     * The CLIENT's own per-tick record of the resolution, read as one field. The sampled trace above
     * cannot answer this leg's question on its own: it costs a round trip per field, so its
     * "5 ticks" are really 5 ticks plus the reads, and anything that settles between two samples is
     * invisible. This is the client body's ship-frame point every tick it was resolved.
     */
    private String clientTickHistory() throws Exception {
        return clientEvents().since(0, "ship_frame_tick");
    }

    /** The resolved-tick counter of one record — the window's own clock. */
    private static long tickOf(String record) {
        return (long) Events.number(record, "resolvedTick");
    }

    /** One ship-frame point of a record: {@code bodyLocal} (found) or {@code held} (committed). */
    private static double[] pointOf(String record, String prefix) {
        return new double[]{Events.number(record, prefix + "X"), Events.number(record, prefix + "Y"),
                Events.number(record, prefix + "Z")};
    }

    /**
     * Four patterns stood here — one per QUESTION, because group numbers are positional and a reader
     * wanting a different field of the same line needed its own expression. Their own comment said
     * as much: *"a separate pattern rather than extra groups … so the existing helpers' group
     * numbers stay where they are."* Read by field name, that reason is gone and so are they.
     */
    private static final String BODY_LOCAL = "bodyLocal";
    private static final String HELD = "held";

    /** How far the BODY travelled along the deck in the window: first tick after {@code fromTick} to
     *  the farthest one, so a body that wanders out and back cannot pass. */
    private double bodyPointTravel(String history, long fromTick) {
        double[] first = null;
        double worst = 0.0;
        for (String record : Events.records(history)) {
            if (tickOf(record) <= fromTick) {
                continue;
            }
            double[] point = pointOf(record, BODY_LOCAL);
            if (first == null) {
                first = point;
            } else {
                worst = Math.max(worst, alongDeck(first, point));
            }
        }
        return worst;
    }

    /**
     * The worst distance, over the window, between where a body was FOUND at the top of its
     * movement tick and the deck point this class had committed for it.
     *
     * <p>Both points are in the ship frame, so a deck carrying a body honestly contributes nothing:
     * what is left is the body standing somewhere its own deck point is not. A ship's pose advances
     * at the END of a tick, after the entities have already moved, so a body that is not put back
     * afterwards is found exactly one tick of ship motion away from its seat — every tick, for as
     * long as the craft keeps moving.</p>
     *
     * <p>Distinct from {@link #bodyPointTravel}, which asks whether the body WANDERED and compares
     * each sample against the first one. A steady one-tick lag does not wander: it is the same
     * offset every tick, and the wander measure sees only the ramp into it.</p>
     */
    private double seatMiss(String history, long fromTick) {
        double worst = 0.0;
        String worstRecord = null;
        double largestOwnStep = 0.0;
        String largestOwnStepRecord = null;
        for (String record : Events.records(history)) {
            if (tickOf(record) <= fromTick) {
                continue;
            }
            scenario().requireArranged("pose placement needs both points from before the body's own update: " + record,
                    "true".equals(Events.text(record, "poseStartResolved")));
            double miss = Events.number(record, "poseStartMiss");
            double ownStep = Events.number(record, "heldUpdateStep");
            if (ownStep > largestOwnStep) {
                largestOwnStep = ownStep;
                largestOwnStepRecord = record;
            }
            if (miss > worst) {
                worst = miss;
                worstRecord = record;
            }
        }
        System.out.println("[roll-pose-start] worst=" + worstRecord);
        System.out.println("[roll-own-step] largest=" + largestOwnStepRecord);
        return worst;
    }

    /**
     * The same line read for what came INTO the tick rather than where the body ended up: the walk
     * inputs the resolver saw, and whether it had the deck under the feet.
     *
     * <p>Both are arrangement witnesses for the walking leg, and both were needed the hard way: a
     * clean drop count means nothing if the key never reached the resolver, and a body that has
     * walked off a 5x5 deck is measuring the deck edge rather than the guard.</p>
     */
    /** Ticks after {@code fromTick} in which the resolver saw a nonzero walk input. */
    private int inputTicksSince(String history, long fromTick) {
        int n = 0;
        for (String record : Events.records(history)) {
            if (tickOf(record) > fromTick
                    && (Events.number(record, "inStrafe") != 0.0
                            || Events.number(record, "inForward") != 0.0)) {
                n++;
            }
        }
        return n;
    }

    /** Ticks after {@code fromTick} the body spent without the deck under it. */
    private int offDeckTicksSince(String history, long fromTick) {
        int n = 0;
        for (String record : Events.records(history)) {
            if (tickOf(record) > fromTick && "false".equals(Events.text(record, "onDeck"))) {
                n++;
            }
        }
        return n;
    }

    /** The most recent resolved-tick number in the client's record — the mark an observation starts
     *  from, so the pins never read ticks from before the window (the record survives the relog:
     *  the harness reuses one client JVM). */
    private long lastClientTick() throws Exception {
        long last = -1;
        for (String record : Events.records(clientTickHistory())) {
            last = tickOf(record);
        }
        return last;
    }

    /** How far the committed deck point travelled ALONG the deck across the window — first commit
     *  after {@code fromTick} to the farthest one, not merely the last, so a body that wanders out
     *  and back cannot pass. */
    private double heldPointTravel(String history, long fromTick) {
        double[] first = null;
        double worst = 0.0;
        for (String record : Events.records(history)) {
            if (tickOf(record) <= fromTick) {
                continue;
            }
            double[] held = pointOf(record, HELD);
            if (first == null) {
                first = held;
            } else {
                worst = Math.max(worst, alongDeck(first, held));
            }
        }
        return worst;
    }

    /** How many ticks the window actually covers — a witness that the pins above had something to
     *  look at, since "no travel" and "no ticks recorded" read the same. */
    private int resolvedSince(String history, long fromTick) {
        int n = 0;
        for (String record : Events.records(history)) {
            if (tickOf(record) > fromTick) {
                n++;
            }
        }
        return n;
    }

    /** A field of a probe reply FOR A MESSAGE — never a reading; see {@code Reply.reported}. */
    private static String readString(String json, String key) {
        return Reply.of(json).reported(key);
    }

    /** The client's own rendered position. */
    private double[] clientPos() throws Exception {
        com.google.gson.JsonObject state = bot().reportState();
        return new double[]{state.get("playerX").getAsDouble(),
                state.get("playerY").getAsDouble(), state.get("playerZ").getAsDouble()};
    }

    private static String fmt(double[] p) {
        return "[" + p[0] + "," + p[1] + "," + p[2] + "]";
    }

    /**
     * How long a deck may take to TAKE a body put on it, in ticks.
     *
     * <p>A deadline for a discrete event, where the 80-tick sleeps this replaces were a guess at
     * how long it usually takes. Early-exit, so a healthy run pays what the capture actually costs
     * and a broken one still gets past a chunk stream on a loaded box before it is called a red.</p>
     */
    private static final int CAPTURE_BUDGET_TICKS = 200;

    /**
     * Wait until production's LAST committed capture mode for THIS scenario's ship is
     * {@code aboard}.
     *
     * <p><b>Replaces a 40-step probe poll whose exit condition was re-asserted verbatim after it</b>
     * — so that assertion could not fail except by the budget running out, and its message then
     * blamed the deck for a timeout. Both sites carried the same argument for polling: that the mode
     * is "a MODE the resolver picks per tick rather than a link". The first half is true and the
     * conclusion no longer follows: production COMMITS the mode itself at every transition, and the
     * record carries the ship, so the settled answer is a condition over the log rather than a state
     * to sample. A promotion (hull-stand caught first, aboard a few ticks later) is exactly what
     * "the LAST record for this ship" expresses.</p>
     *
     * <p>Filtered on the SHIP, which is what makes it a persistence claim: a capture by any hull
     * that happens to be in the airspace commits {@code aboard} in the same shape, and on a shared
     * world there is always a neighbour's craft. {@code VSCrewInteriorBoarding} has a sibling helper
     * with NO ship filter — deliberately, because there it is the body's own last mode that is the
     * subject and the ship is fixed by construction. Fold the two only if a third caller appears.</p>
     */
    private String awaitCommittedAboardOnHisShip(Events log, long mark, long clientMark, String what)
            throws Exception {
        try {
            return log.awaitMatching(mark, "deck_mode_committed", reply -> {
                java.util.List<String> mine = Events.recordsWhere(reply, "ship", scenarioShipId);
                return !mine.isEmpty()
                        && "aboard".equals(Events.text(mine.get(mine.size() - 1), "mode"));
            }, "committing `aboard` as the LAST mode for " + scenarioShipId, what,
                    CAPTURE_BUDGET_TICKS);
        } catch (AssertionError never) {
            // Which silence: nothing committed a mode at all, or something committed a different
            // one. They ask for opposite investigations, and an empty window reads as the second.
            Events.assertInstrumentRan(log.since(mark, "deck_mode_committed"), "deck_mode_events",
                    "a capture MODE was committed at all after the relog");
            // The server adopts each position his client claims, so a server that lets him go below
            // his deck is usually a client that was not holding him: what the CLIENT decided about
            // the restore seed, and whom it took and let go, is the other half of the story.
            throw new AssertionError(never.getMessage() + " | server verdict "
                    + read("stellurgytest vs deck-capture").raw()
                    + " | CLIENT seeds arrived: " + clientEvents().since(clientMark, "deck_seed_arrived")
                    + " | CLIENT seed verdicts: " + clientSeedDecisions(clientMark)
                    + " | CLIENT captures: " + clientEvents().since(clientMark, "deck_entered")
                    + " | CLIENT releases: " + clientEvents().since(clientMark, "deck_released")
                    + " | CLIENT teleports applied: "
                    + clientEvents().since(clientMark, "client_pos_look_applied"));
        }
    }

    // The two logs are separate instruments with separate sequences: serverEvents() reads the server's
    // through the probe channel, clientEvents() the client's through the bot. A client link is
    // therefore always awaited BESIDE a server one and never inside the same chain - cross-side
    // order within a tick is undefined.

    /** Every verdict the client took on a pending deck seed since {@code mark}, in order. */
    private String clientSeedDecisions(long mark) throws Exception {
        return clientEvents().since(mark, "deck_seed_decided");
    }

    /**
     * Every deck capture the CLIENT ended inside a window, in order, each carrying production's own
     * reason for ending it - and the proof that anybody was recording at all.
     *
     * <p>{@link Events#assertInstrumentRan} is the load-bearing half. Every guard pin in this class
     * is a ZERO, and "the guard released him zero times" and "the observation point never wove" are
     * the same empty reply. The counter these calls replace could not even say that much: its reader
     * answers {@code -1} for a field it cannot read and every count was a DIFFERENCE of two reads,
     * so an unreadable instrument produced a clean {@code 0} and the pin went green on it.</p>
     */
    private String clientReleases(long mark, String whatFor) throws Exception {
        String releases = clientEvents().since(mark, "deck_released");
        Events.assertInstrumentRan(releases, "deck_capture_events",
                "the client's deck capture was, or was not, cycled during " + whatFor);
        return releases;
    }

    /**
     * How many of those releases were the EXTERNAL-MOVE guard's - the mechanism every leg here is
     * about. A GEOMETRIC release (walked off the deck, no hull contact) is legitimate and is
     * deliberately not counted; it still shows in the reply the caller prints.
     */
    private static long guardReleases(String releases) {
        return Events.countRecordsWithField(releases, "reason");
    }

    /** Build a ship at this base and wait for it to load with the client present; returns its world pos. */
    private double[] buildShip(FixtureSite site) throws Exception {
        // The site owns the coordinates; these aliases keep the body below unchanged.
        final int bx = site.x, by = site.y, bz = site.z;
        long awayMark = clientEvents().mark();
        arrange("tp @a " + (bx + 600) + " 120 " + (bz + 600) + " 0 0");
        awaitClientPlacedNear(awayMark, bx + 600, bz + 600,
                "the assembly below must run with no observer near it, and the observer is a client");

        // The registry's own record of the ship being ADDED, read from a mark taken BEFORE the
        // assembler is told. What it replaces was a count of every ship on the world, differenced
        // across the assembly: on a shared client that count is answered by every neighbour that
        // ever assembled one, it cannot say WHICH ship arrived, and a spawn that happened between
        // two of its samples is indistinguishable from one that never happened.
        Events events = serverEvents();
        long spawnMark = events.markInstrumented();
        ShipAssembly assembleBuilt = assembleFixture(site);
        String assemble = assembleBuilt.reply;
        assertTrue("a with-pilot-seat build must route to a ship: " + assembleBuilt,
                assembleBuilt.madeNoRocket());
        // The IDENTITY, off that same record: this scenario built the ship, so it is TOLD which
        // ship that is, and nothing below re-derives it from a position.
        scenarioShipId = awaitShipSpawned(events, spawnMark, "a with-pilot-seat build must become a"
                + " ship in the physics mod's own registry - not a rocket, and not nothing");

        long approachMark = clientEvents().mark();
        arrange("tp @a " + (bx + 0.5) + " " + (by + 6) + " " + (bz + 0.5) + " 0 0");
        awaitClientPlacedNear(approachMark, bx + 0.5, bz + 0.5,
                "the client's ARRIVAL is what pulls the ship's chunks, so the readiness link below"
                        + " is waiting on something only an arrived client can cause");

        // USABLE - and that is ALL that is waited for here. The SPAWN above was the link, and it
        // gave the identity; what it does not give is the physics object being loaded and drivable,
        // which is the fact the whole class's later readings rest on. That fact is production's own
        // edge - it is published once per load and recorded as ship_usable - so it is AWAITED off
        // the same mark taken before the assembly, not polled: what this replaces polled ship-info
        // for managed:true, which is a literal true in the reply builder and meant only that the
        // lookup found a ship, so the wait was a wait on nothing.
        awaitShipUsable(events, spawnMark, scenarioShipId);
        // The POSITION still has to be asked for - the event carries the ship and its dimension and
        // no coordinate - and it is asked BY ID: a subject that has climbed out of a radius and a
        // neighbour's craft that has drifted into one are both answers a by-identity question
        // cannot give.
        String info = shipInfoById(scenarioShipId);
        double[] where = {readDouble(info, POS_X), readDouble(info, POS_Y), readDouble(info, POS_Z)};
        assertTrue("the ship this scenario built must have loaded AT ITS OWN BASE - the identity is"
                        + " the assembly's own record, so this pins where the fixture came up rather"
                        + " than which ship answered: " + info,
                distance(where, new double[]{bx, by, bz}) < LOADED_AT_ITS_BASE_BLOCKS);
        return where;
    }

    private ShipAssembly assembleFixture(FixtureSite site) throws Exception {
        // The site owns the coordinates; these aliases keep the body below unchanged.
        final int baseX = site.x, baseY = site.y, baseZ = site.z;
        // FIRST link: the volume is EMPTY, measured by the air fill's own `placed`. Open air, so
        // this ASSERTS rather than digging the shaft it replaces — whose rim put world terrain under
        // a crew member standing on his own deck, which is the state this class carries across a
        // relog and would therefore have carried the defect across too.
        //
        // HEIGHT 24 is the ENVELOPE: hull, deck, a body standing and walking on it, and the room the
        // hull rolls through.
        return ShipAssembly.at(site, c -> arrange(c).raw(), c -> act(c).raw(), serverEvents(), VARIANT, 2, 24,
                "the hull, the deck the crew member is held on, and the air he walks and rolls through");
    }

    /** This scenario's ship, asked by identity — no distance term to be wrong about. */
    private String shipInfo() throws Exception {
        assertTrue("shipInfo() before buildShip() captured an identity", scenarioShipId != null);
        return shipInfoById(scenarioShipId);
    }

    private double readDouble(String json, String field) {
        // absence is the answer, and WHICH answer is the CALLER's: this verb is handed a
        // FIELD name, so it cannot know what a missing one means — and the callers here
        // include waits, which read the shape that does not carry the field yet.
        double value = Reply.of(json).numberOr(field, Double.NaN);
        return value;
    }

    /** Distance ALONG the deck - the ship-frame horizontal plane, with the deck normal dropped. */
    private static double alongDeck(double[] a, double[] b) {
        double dx = a[0] - b[0], dz = a[2] - b[2];
        return Math.sqrt(dx * dx + dz * dz);
    }

    private static double distance(double[] a, double[] b) {
        double dx = a[0] - b[0], dy = a[1] - b[1], dz = a[2] - b[2];
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }
}
