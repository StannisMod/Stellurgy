package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.api.FreeFlightPhysics;
import dev.stannismod.stellurgy.test.ConfigFlag;
import dev.stannismod.stellurgy.test.CraftGravityDevice;
import dev.stannismod.stellurgy.test.ArrangementFailure;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.Window;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.ShipInfo;
import dev.stannismod.stellurgy.test.Disposal;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.PilotSeat;
import dev.stannismod.stellurgy.test.Plot;
import dev.stannismod.stellurgy.test.RocketFixture;
import dev.stannismod.stellurgy.test.ServerWindow;
import dev.stannismod.stellurgy.test.ShipBirth;

import org.junit.Test;
import org.valkyrienskies.mod.common.ships.entity_interaction.EntityCollisionInjector;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.NotYetRed;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import dev.stannismod.stellurgy.test.contract.Wait;

/**
 * <b>A living body on a deck stands on it as it would stand on the ground</b>, whatever the craft's
 * attitude: it falls toward the deck and rests there, stays put while the craft turns under it, and a
 * mob's own walking keeps it on the deck.
 *
 * <h2>Why two subjects</h2>
 *
 * A mob wanders by itself, so how far it moved along the deck is its own business and says nothing
 * about the deck. A mob with its AI switched off does not simulate at all - vanilla skips its whole
 * movement - and would read perfectly still on any deck. So the question "does the deck hold a living
 * body still" is asked of an ARMOR STAND, which has no AI but does move itself (its own gravity, drag
 * and ground friction, a living body's), and the question "does a mob's own movement keep it on the
 * deck" is asked of a COW.
 *
 * <p>Server tier: neither subject has a client that owns its movement, so the server places it
 * entirely and a server test is the honest path.</p>
 *
 * <p>NEW-GROUP: a craft's deck holding the living bodies other than players on it. No server group
 * holds a deck's hold on a body: the jump and crossing groups carry bodies with the craft between
 * cells, which is a different mechanism from the deck's own frame, and an item is held by its own
 * rules in {@link VSItemOnADeckTest}.</p>
 */
public class VSLivingBodyOnADeckTest extends AbstractDeckBodyTest {

    /** HOLD-1: an incoming field cannot steal a body from its still-eligible host. */
    @Pins("HOLD-1")
    @RedWitness(member = "DeckFrameTick#runInDeckFrame", at = "String shipId = episode.shipId;",
            replacedBy = "java.util.List<String> otherHosts = VSIntegration.shipIdsAt(world, entity.posX, entity.posY, entity.posZ);"
                    + " otherHosts.remove(episode.shipId); if (!otherHosts.isEmpty()) { release(entity, \"fieldReselected\");"
                    + " episode = open(entity, otherHosts.get(0)); } String shipId = episode.shipId;",
            fails = "every held update must retain the initially chosen eligible owner", on = "2026-11-27")
    @Test
    public void aSecondDeckAtTheSameFeetDoesNotStealAnExistingHold() throws Exception {
        assertStableOwnerAtSharedEdge(false);
    }

    /** HOLD-1: either initial host is valid, but that body's choice must then remain fixed. */
    @Pins("HOLD-1")
    @RedWitness(member = "DeckFrameTick#runInDeckFrame", at = "String shipId = episode.shipId;",
            replacedBy = "java.util.List<String> otherHosts = VSIntegration.shipIdsAt(world, entity.posX, entity.posY, entity.posZ);"
                    + " otherHosts.remove(episode.shipId); if (!otherHosts.isEmpty()) { release(entity, \"fieldReselected\");"
                    + " episode = open(entity, otherHosts.get(0)); } String shipId = episode.shipId;",
            fails = "every held update must retain the initially chosen eligible owner", on = "2026-11-27")
    @Test
    public void aBodyFirstMeetingTwoDecksKeepsTheHostItInitiallyChose() throws Exception {
        assertStableOwnerAtSharedEdge(true);
    }

    /**
     * The decision reads real support boxes and field coverage in admissionFor, so it needs a world.
     * Two parked 5x5 decks meet at an edge without overlapping hull blocks. An armor stand's vanilla
     * width is 0.5 (EntityArmorStand constructor); half of its footprint rests on each deck. This
     * exercises built-in craft fields, not world-host fields or the player's input/network path.
     */
    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.advance(client(), GameTicks.server(), 20);",
            why = "observe ownership across one second of real body updates; the entire edge chain is read")
    private void assertStableOwnerAtSharedEdge(boolean overlapAtBirth) throws Exception {
        Craft first = buildCraft();
        String peerId = null;
        int body = -1;
        try {
            int halo = 4;
            FixtureSite peerSite = plot().siteAt(Plot.FIXTURE_INSET + FixtureSite.PAD + 2 * halo + 1,
                    Plot.FIXTURE_INSET);
            int[] builder = RocketFixture.placeAt(peerSite, c -> arrange(c).raw(), "with-pilot-deck",
                    halo, 12, "a second independent field host, initially clear of the first craft");
            long assembly = deckLog.mark();
            String pressed = act("stellurgytest rocket assemble 0 " + builder[0] + " " + builder[1] + " "
                    + builder[2]).raw();
            ShipBirth peerBirth = ShipBirth.ofPress(deckLog, assembly, 0, builder, pressed, 200,
                    "the independently assembled second field host");
            peerId = peerBirth.physicsId;
            peerBirth.awaitUsable(c -> read(c).raw(), deckLog, 200);
            Craft peer = new Craft(peerId, PilotSeat.byId(c -> read(c).raw(), 0, peerId)
                    .requireFound("the second deck's coordinate anchor"));
            ShipInfo firstPose = ShipInfo.byId(c -> read(c).raw(), 0, first.shipId);
            requireArranged("park the first host before comparing the two support planes",
                    arrange("stellurgytest vs teleport-ship-by-id 0 " + first.shipId + " "
                            + firstPose.x + " " + firstPose.y + " " + firstPose.z).bool("ok"));
            if (overlapAtBirth) {
                parkDeckAtAdjacentEdge(first, peer);
            }
            double[] edge = toWorld(first, 3.0, 0.1, 1.5);
            long birth = deckLog.markInstrumented();
            Reply born = arrange("stellurgytest vs drop-living 0 minecraft:armor_stand "
                    + edge[0] + " " + edge[1] + " " + edge[2] + " ai");
            requireArranged("the overlap subject must exist", born.bool("ok") && born.bool("found"));
            body = born.integer("entityId");
            String entered = deckLog.awaitRecordWithFields(birth, "deck_entered",
                    "one of the actual decks must take the body", 200, "e", Integer.toString(body));
            String owner = Events.text(entered, "ship");
            requireArranged("the initial owner must be one of this scenario's hosts",
                    first.shipId.equals(owner) || (overlapAtBirth && peerId.equals(owner)));
            deckLog.awaitRecordWithFields(birth, "deck_contact", "the body must land before the overlap window",
                    100, "e", Integer.toString(body));
            long overlap = overlapAtBirth ? birth : deckLog.markInstrumented();
            if (!overlapAtBirth) {
                parkDeckAtAdjacentEdge(first, peer);
            }
            Reply before = read("stellurgytest vs player-ship-data 0 " + body + " " + first.shipId + " " + peerId);
            GameTicks.advance(client(), GameTicks.server(), 20);
            java.util.List<String> updates = Events.recordsWhere(deckLog.since(overlap, "deck_carry"),
                    "e", Integer.toString(body));
            requireArranged("the held-update recorder must cover the entire 20-tick window", updates.size() >= 20);
            for (String update : updates) {
                assertTrue("every held update must retain the initially chosen eligible owner: " + update,
                        owner.equals(Events.text(update, "ship")));
            }
            requireSharedSupport(before, first, peer, assembly, "the read before the ownership window");
            java.util.List<String> releases = Events.recordsWhere(deckLog.since(overlap, "deck_released"),
                    "e", Integer.toString(body));
            java.util.List<String> entries = Events.recordsWhere(deckLog.since(overlap, "deck_entered"),
                    "e", Integer.toString(body));
            assertTrue("overlapping fields must not replace or race an eligible owner: " + releases + entries,
                    releases.isEmpty() && entries.size() == (overlapAtBirth ? 1 : 0));
            Reply after = read("stellurgytest vs player-ship-data 0 " + body + " " + first.shipId + " " + peerId);
            assertTrue("the body must keep its initially chosen field host: " + after,
                    owner.equals(after.text("deckHeldBy")));
            requireSharedSupport(after, first, peer, assembly, "the read after the ownership window");
            requireArranged("the subject must really update throughout the ownership window: " + after,
                    after.integer("ticksExisted") - before.integer("ticksExisted") >= 20);
        } finally {
            if (body >= 0) {
                requireArranged("remove the overlap subject by identity",
                        arrange("stellurgytest entity remove 0 " + body).bool("ok"));
            }
            if (peerId != null) {
                Disposal.ship(c -> arrange(c).raw(), deckLog, 0, peerId);
            }
        }
    }

    private void parkDeckAtAdjacentEdge(Craft first, Craft peer) throws Exception {
        // The fixture's floor spans seatX-2 through seatX+2, so five blocks puts the faces together.
        double[] wanted = toWorld(first, 5.0, 0, 0);
        double[] current = toWorld(peer, 0, 0, 0);
        // The parked pose must REST on something. Production resumes a piloted craft's physics one
        // tick after any teleport - TileAdvancedFlightComputer's unconditional enable, measured in
        // the wave-8 flag census: the park lives exactly one tick - and a resumed craft obeys
        // gravity. The first craft rests on the launchpad its fixture laid; the peer's park target
        // reaches past that pad's edge into the gap between the two assembly sites, and a peer
        // resumed over open air tips off and falls (measured: 26-52 blocks, rolled off the pad
        // edge), so the shared edge this scenario is about never exists. One layer of world blocks
        // level with that launchpad - the peer then rests on it exactly as the first rests on its
        // own pad, and the straddle tolerances below keep their meaning.
        double[] rest = toWorld(first, 0, 0, 0);
        int deckY = (int) Math.floor(rest[1]);
        int padTop = Integer.MIN_VALUE;
        for (int y = deckY - 1; y >= deckY - 6 && padTop == Integer.MIN_VALUE; y--) {
            Reply cell = read("stellurgytest block at 0 " + (int) Math.floor(rest[0]) + " " + y
                    + " " + (int) Math.floor(rest[2]));
            if (!"minecraft:air".equals(cell.textOr("block", "minecraft:air"))) {
                padTop = y;
            }
        }
        requireArranged("the first craft's launchpad must be locatable beneath its resting pose (scanned"
                + " down from deck Y " + deckY + " at " + rest[0] + "," + rest[2] + ")", padTop != Integer.MIN_VALUE);
        requireArranged("the shared edge must stand on support level with the first craft's launchpad"
                        + " (one layer at Y " + padTop + " under the peer's parked footprint)",
                arrange("stellurgytest fill 0 " + (int) Math.floor(wanted[0] - 3) + " " + padTop + " "
                        + (int) Math.floor(wanted[2] - 3) + " " + (int) Math.floor(wanted[0] + 3) + " " + padTop
                        + " " + (int) Math.floor(wanted[2] + 3) + " minecraft:iron_block").bool("ok"));
        ShipInfo pose = ShipInfo.byId(c -> read(c).raw(), 0, peer.shipId);
        requireArranged("the second parked deck must meet the first at their shared edge (the peer before the"
                        + " park " + pose.raw() + ", deck-up Y " + pose.upY() + ")",
                arrange("stellurgytest vs teleport-ship-by-id 0 " + peer.shipId + " "
                        + (pose.x + wanted[0] - current[0]) + " " + (pose.y + wanted[1] - current[1]) + " "
                        + (pose.z + wanted[2] - current[2])).bool("ok"));
        // The peer's landed pose and attitude after the park: the teleport's bridge write is exact by
        // construction, so a peer that lands tilted or away from the commanded delta names the driver
        // of every coplanarity failure below - static tilt at birth, or post-write motion through the
        // physics pipeline's adoption of the transform.
        String parked = read("stellurgytest vs ship-info 0 id " + peer.shipId).raw();
        Reply firstFloor = read("stellurgytest block at 0 " + (first.seat.seatX + 2) + " "
                + (first.seat.seatY - 1) + " " + (first.seat.seatZ + 1));
        Reply peerFloor = read("stellurgytest block at 0 " + (peer.seat.seatX - 2) + " "
                + (peer.seat.seatY - 1) + " " + (peer.seat.seatZ + 1));
        requireArranged("both actual support blocks must exist, not merely their coordinate frames (the peer"
                + " after the park " + parked + ", deck-up Y " + ShipInfo.upYOrNaN(parked) + ")",
                "minecraft:iron_block".equals(firstFloor.text("block"))
                        && "minecraft:iron_block".equals(peerFloor.text("block")));
        for (int dy = 0; dy < 2; dy++) {
            Reply firstSpace = read("stellurgytest block at 0 " + (first.seat.seatX + 2) + " "
                    + (first.seat.seatY + dy) + " " + (first.seat.seatZ + 1));
            Reply peerSpace = read("stellurgytest block at 0 " + (peer.seat.seatX - 2) + " "
                    + (peer.seat.seatY + dy) + " " + (peer.seat.seatZ + 1));
            requireArranged("both halves of the stand's 1.975-block height must be free",
                    firstSpace.bool("isAir") && peerSpace.bool("isAir"));
        }
    }

    private void requireSharedSupport(Reply body, Craft first, Craft peer, long since, String when)
            throws Exception {
        // Both decks' pose and attitude at the failing read: the straddle verdict maps the body into
        // BOTH frames, so which frame is off - and by position or by tilt - is what this evidence
        // names. Raw replies, never refused: a peer the world stopped holding is itself an answer.
        String firstNow = read("stellurgytest vs ship-info 0 id " + first.shipId).raw();
        String peerNow = read("stellurgytest vs ship-info 0 id " + peer.shipId).raw();
        requireArranged("both named frames must resolve in the same body snapshot: " + body,
                body.bool("shipResolved:" + first.shipId) && body.bool("shipResolved:" + peer.shipId));
        // The four deviations the conjunct below tests, spelled out beside the raw values: WHICH
        // frame missed, and by how much, is the difference between a park that never put the two
        // planes together (the pre-window read fails) and a body or deck that moved between the
        // reads (the post-window one does).
        String straddle = " (" + when + ": first-edge off "
                + (body.number("bodyShipFrameX:" + first.shipId) - (first.seat.seatX + 3))
                + ", peer-edge off " + (body.number("bodyShipFrameX:" + peer.shipId) - (peer.seat.seatX - 2))
                + ", first-plane off " + (body.number("bodyShipFrameY:" + first.shipId) - first.seat.seatY)
                + ", peer-plane off " + (body.number("bodyShipFrameY:" + peer.shipId) - peer.seat.seatY) + ")";
        // 0.25 is this actor's half-width; 0.05 is DeckBoarding.STANDING_TOLERANCE.
        requireArranged("the body's footprint must straddle both floor edges at standing height" + straddle
                + ": " + body
                + " (the first " + firstNow + ", deck-up Y " + ShipInfo.upYOrNaN(firstNow)
                + "; the peer " + peerNow + ", deck-up Y " + ShipInfo.upYOrNaN(peerNow) + ")"
                + " | " + physicsTimeline(since, first.shipId, peer.shipId),
                Math.abs(body.number("bodyShipFrameX:" + first.shipId) - (first.seat.seatX + 3)) < 0.25
                        && Math.abs(body.number("bodyShipFrameX:" + peer.shipId) - (peer.seat.seatX - 2)) < 0.25
                        && Math.abs(body.number("bodyShipFrameY:" + first.shipId) - first.seat.seatY) < 0.05
                        && Math.abs(body.number("bodyShipFrameY:" + peer.shipId) - peer.seat.seatY) < 0.05);
    }

    /**
     * The physics-flag timeline of the named ships since the mark: the teleport writes, the pose
     * adoptions, every flag transition with the caller that made it, and the pose-and-velocity each
     * ship carried on its first tick back under the solver. Raw records, never refused - an empty
     * list for a type is itself an answer (nothing of that kind ran), and the four-causes preamble
     * on the event log's reply tells an absent instrument from an absent event.
     */
    private String physicsTimeline(long since, String... shipIds) throws Exception {
        StringBuilder out = new StringBuilder();
        for (String type : new String[]{"ship_physics_flag", "ship_physics_resumed",
                "ship_pose_adopted", "ship_teleport_adopted", "ship_pose_teleported"}) {
            String all = deckLog.since(since, type);
            java.util.List<String> ofShips = new java.util.ArrayList<>();
            for (String shipId : shipIds) {
                ofShips.addAll(Events.recordsWhereAll(all, "vsShip", shipId));
            }
            if (out.length() > 0) {
                out.append("; ");
            }
            out.append(type).append(": ").append(ofShips);
        }
        return out.toString();
    }

    /** How long a body put a tenth of a block above the deck is given to land on it. */
    private static final int LAND_TICKS = 20;

    /** How long the cow's own AI is watched on the deck, in server ticks. */
    private static final int COW_WINDOW_TICKS = 200;

    /**
     * How long the cow burns, in seconds. A burning animal panics and runs, which is the one way to
     * have a mob move itself without a player to react to; left alone, a cow's wander fires at 1/120
     * per tick and measured 2026-09-29 three cows in a row never walked at all. Fire costs it one
     * health a second of its ten.
     */
    private static final int PANIC_SECONDS = 5;

    /**
     * How far along the deck the running cow must have got for the scenario to be about a mob moving
     * itself: a third of a block, well past float noise and short of any one panic run.
     */
    private static final double COW_MUST_RUN = 0.3;

    /** Half the deck's side: the with-pilot-deck deck is 5x5 blocks with the seat at its centre. */
    private static final double DECK_HALF_WIDTH = 2.5;

    // -- a living body with no will of its own rests on the deck, at any attitude ---------------

    @NotYetRed(prose = "neither verdict has been seen red against the current code. The old ALONG witness,"
            + " 2026-09-29, was taken on the form before players were admitted, and while a travel resolver (since"
            + " deleted) could hold the stand: {@code DeckFrameTick#admissible} at"
            + " {@code return entity instanceof EntityLivingBase} answering false (no living body admitted, so the"
            + " travel resolver held the stand) - along 0.136. The ACROSS verdict runs after along and read 6e-12"
            + " in that same run.")
    @Pins("ENT-3")
    @Test
    public void anArmorStandOnADeckRolled30DegreesStaysWhereItLanded() throws Exception {
        standRestsOnADeckRolledBy(30.0);
    }

    @NotYetRed(prose = "neither verdict has been seen red against the current code. The old ALONG witness,"
            + " 2026-09-29, was taken on the form before players were admitted, and while a travel resolver (since"
            + " deleted) could hold the stand: {@code DeckFrameTick#admissible} at"
            + " {@code return entity instanceof EntityLivingBase} answering false (no living body admitted, so the"
            + " travel resolver held the stand) - along 0.136. The ACROSS verdict runs after along and read 1e-12"
            + " in that same run.")
    @Pins("ENT-3")
    @Test
    public void anArmorStandOnADeckRolled60DegreesStaysWhereItLanded() throws Exception {
        standRestsOnADeckRolledBy(60.0);
    }

    /**
     * The deck rolls over while the stand is on it: past a right angle world-down points away from
     * the deck, so "falls toward the deck" and "falls toward the world" give different answers.
     */
    @RedWitness(verdict = "must not slide along it while the craft rolls over", member = "DeckFrameTick#runInDeckFrame",
            at = "entity.motionX - episode.writtenX, entity.motionY - episode.writtenY,"
                    + " entity.motionZ - episode.writtenZ",
            replacedBy = "entity.motionX, entity.motionY, entity.motionZ",
            fails = "an armor stand on a deck must not slide along it while the craft rolls over: it moved",
            on = "2026-09-29")
    @NotYetRed(prose = "THE ACROSS verdict, asserted first, has not been seen red: it passed (2e-11) under the"
            + " break of {@code DeckFrameTick#runInDeckFrame} above, and (7e-12) on 2026-09-29 under a break taken"
            + " on the form before players were admitted, which is not a witness of the current code either:"
            + " {@code DeckFrameTick#admissible} at {@code return entity instanceof EntityLivingBase} answering"
            + " false (no living body admitted) - along 0.226.")
    @Pins({"ENT-3", "ENT-8"})
    @dev.stannismod.stellurgy.test.contract.Regions(of = "ENT-8", value = "held body")
    @Test
    public void anArmorStandOnADeckStaysOnItWhileTheCraftRollsOver() throws Exception {
        Craft craft = buildCraft();
        int standId = putOnDeck(craft, "minecraft:armor_stand", 1.5, 0.5);
        double[] landed = onTheDeckTop(craft, standId, "the level deck");

        rollTo(craft, 150.0);
        requireArranged("the deck must have rolled past a right angle, or world-down and deck-down"
                + " still agree and nothing below can fail (deck-up world Y " + deckUpY(craft) + ")",
                deckUpY(craft) < -0.5);

        double[] later = deckPoint(craft, standId);
        simulatedBetween(landed, later, SLEW_TICKS);
        String evidence = evidence(landed, later, craft, standId);
        System.out.println("[deck-living] standRollover along=" + along(landed, later) + " across="
                + across(landed, later) + evidence);
        assertTrue("an armor stand on a deck must still be standing on it after the craft rolls over: it"
                + " is " + across(landed, later) + " blocks off the top face;" + evidence,
                across(landed, later) <= AT_REST);
        assertTrue("an armor stand on a deck must not slide along it while the craft rolls over: it moved "
                + along(landed, later) + " blocks along the deck;" + evidence, along(landed, later) <= AT_REST);
    }

    /**
     * An omega at or above this, in rad/s, counts as the craft still turning: three thousand times
     * the |omega| a hull at rest under its hold reads (3.3e-7, measured 2026-12-16 off a hovering
     * craft), forty times under the slowest measured crawl (0.044). The quarter of the COMMANDED
     * rate this replaced promised what the control contract never does: the magnitude a hull
     * delivers is its own authority, so a loaded hull spins slower than commanded and its readout
     * says so.
     */
    private static final double TURNING_OMEGA_FLOOR = 1.0e-3;

    /**
     * The craft keeps rolling at a steady rate under the stand; read while it is still turning.
     */
    @NotYetRed(prose = "neither verdict has been seen red against the current code. The old ALONG reading,"
            + " 2026-09-29, was taken on the form before players were admitted: {@code DeckFrameTick#admissible}"
            + " at {@code return entity instanceof EntityLivingBase} answering false (no living body admitted) -"
            + " along 0.0054. That run was read against the earlier 0.05 bound and PASSED there; it would be red"
            + " against {@code AT_REST} as now measured. The ACROSS verdict has not been seen red.")
    @Pins({"ENT-3", "ENT-8"})
    @Test
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), REST_WINDOW_TICKS);",
            why = "a stretch of steady rolling; the read is taken with the craft still turning.")
    public void anArmorStandOnADeckStaysOnItWhileTheCraftKeepsRolling() throws Exception {
        Craft craft = buildCraft();
        int standId = putOnDeck(craft, "minecraft:armor_stand", 1.5, 0.5);
        double[] landed = onTheDeckTop(craft, standId, "the level deck");

        double upBefore = deckUpY(craft);
        Reply spun = Reply.of(arrange("stellurgytest vs force-rot-by-id 0 " + craft.shipId + " "
                + ROLL_RATE + " 0 0").raw());
        requireArranged("the craft must accept the roll command: " + spun, spun.bool("afcResolved"));
        GameTicks.advance(client(), GameTicks.server(), REST_WINDOW_TICKS);
        double[] later = deckPoint(craft, standId);
        ShipInfo turning = ShipInfo.byId(c -> read(c).raw(), 0, craft.shipId);
        simulatedBetween(landed, later, REST_WINDOW_TICKS);
        requireArranged("the craft must still be turning when the stand is read (omega "
                + turning.omega + ")", turning.omega > TURNING_OMEGA_FLOOR);
        requireArranged("the deck must have turned well away from level (deck-up world Y " + upBefore
                + " -> " + deckUpY(craft) + ")", Math.abs(deckUpY(craft) - upBefore) > 0.5);

        String evidence = evidence(landed, later, craft, standId) + " omega=" + turning.omega;
        System.out.println("[deck-living] standRolling along=" + along(landed, later) + " across="
                + across(landed, later) + evidence);
        arrange("stellurgytest vs force-clear-by-id 0 " + craft.shipId);
        assertTrue("an armor stand on a rolling deck must stay on its top face: " + across(landed, later)
                + " blocks off;" + evidence, across(landed, later) <= AT_REST);
        assertTrue("an armor stand on a rolling deck must not slide along it: " + along(landed, later)
                + " blocks;" + evidence, along(landed, later) <= AT_REST);
    }

    /**
     * The deck is level and the world around it has no gravity. A craft carries its own for what
     * stands on its deck, so a stand let go a tenth of a block above it falls onto it. The landing
     * is the subject, so it is asserted, not gated.
     */
    @RedWitness(member = "GravityHandler#apply",
            at = "if (dev.stannismod.stellurgy.integration.vs.DeckFrameTick.holds(entity))", replacedBy = "if (Boolean.FALSE)",
            fails = "an armor stand let go a tenth of a block above a deck, in a world without gravity, must fall"
                    + " onto the deck: it is", on = "2026-09-29")
    @Pins("ENT-3")
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.advance(client(), GameTicks.server(), REST_WINDOW_TICKS);",
            why = "the fall takes a couple of ticks; overshoot only gives a hanging stand longer.")
    public void anArmorStandLetGoAboveADeckInAWorldWithoutGravityFallsOntoIt() throws Exception {
        withOverworldGravity(0.0, () -> {
            Craft craft = buildCraft();
            int standId = putOnDeck(craft, "minecraft:armor_stand", 1.5, 0.5);
            double[] first = deckPoint(craft, standId);
            GameTicks.advance(client(), GameTicks.server(), REST_WINDOW_TICKS);
            double[] later = deckPoint(craft, standId);
            simulatedBetween(first, later, REST_WINDOW_TICKS);
            double offTheFace = Math.abs(later[1] - craft.seat.seatY);
            String evidence = evidence(first, later, craft, standId);
            System.out.println("[deck-living] standZeroG offTheFace=" + offTheFace + evidence);
            assertTrue("an armor stand let go a tenth of a block above a deck, in a world without gravity,"
                    + " must fall onto the deck: it is " + offTheFace + " blocks off the top face;" + evidence,
                    offTheFace <= AT_REST);
        });
    }

    /**
     * Pins C8 CREW-C17 (a deck holds where its field reaches): a stand is held on an active deck,
     * relocated {@link #RELEASE_HEIGHT} blocks above it - outside the field, whose radius is two -
     * and let go for want of one ({@code deck_released}, reason {@code noField}). Falling back under
     * the field at two thirds of a block a tick it crosses the plain probe's whole window between
     * two sweeps, so only the probe's motion-extended reach can take it: the take-back link must
     * name the stand while its feet are still in flight above the surface, and the deck - not the
     * world's collision, which would land a body the probe declined - lands it on its top face.
     * First contact is the feet in the field (C17's C1(b)); the falling half of that term is this
     * reach.
     */
    @RedWitness(member = "DeckFrameTick#admissionFor",
            at = "double reach = SUPPORT_PROBE + Math.max(0.0, -motion[1]);",
            replacedBy = "double reach = SUPPORT_PROBE;",
            fails = "a stand falling back under the field must be taken in mid-fall, above the plain"
                    + " probe's whole window: taken at",
            on = "2026-12-19")
    @Pins("CREW-C17")
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.advance(client(), GameTicks.server(), REST_WINDOW_TICKS);",
            why = "the deck lands what it took in flight; the rest it lands at is read between two reads.")
    public void anArmorStandLetGoOutsideTheFieldIsTakenAgainInMidFallWhenItFallsBackUnderIt()
            throws Exception {
        Craft craft = buildCraft();
        int stand = standOnTheDeck(craft, 1.5, 0.5);
        requireHeldBy(craft, stand, "CONTROL: the deck must hold the stand before it is relocated, or"
                + " the release below is not the field's");

        double[] releaseAt = toWorld(craft, 1.5, RELEASE_HEIGHT, 0.5);
        long releaseMark = deckLog.markInstrumented();
        Reply moved = arrange("stellurgytest entity set-pos 0 " + stand + " " + releaseAt[0] + " "
                + releaseAt[1] + " " + releaseAt[2]);
        requireArranged("the relocation must have found and moved the stand: " + moved, moved.bool("ok"));
        deckLog.awaitRecordWithFields(releaseMark, "deck_released",
                "a stand relocated outside the field must be let go for want of one",
                RELEASE_LINK_TICKS, "e", String.valueOf(stand), "reason", "noField");

        long refallMark = deckLog.markInstrumented();
        String retaken = deckLog.awaitRecordWithFields(refallMark, "deck_entered",
                "a stand falling back under the field must be taken again",
                REFALL_LINK_TICKS, "e", String.valueOf(stand));
        double takenAt = Events.number(retaken, "worldY");
        double surface = toWorld(craft, 1.5, 0.0, 0.5)[1];
        assertTrue("a stand falling back under the field must be taken in mid-fall, above the plain"
                        + " probe's whole window: taken at worldY " + takenAt + " with the surface at "
                        + surface + ", and " + IN_FLIGHT_MARGIN + " up is already a landed take",
                takenAt > surface + IN_FLIGHT_MARGIN);

        double[] first = deckPoint(craft, stand);
        GameTicks.advance(client(), GameTicks.server(), REST_WINDOW_TICKS);
        double[] later = deckPoint(craft, stand);
        simulatedBetween(first, later, REST_WINDOW_TICKS);
        System.out.println("[deck-living] standRefall takenAt=" + takenAt + " surface=" + surface
                + " offTheFace=" + Math.abs(later[1] - craft.seat.seatY));
        assertTrue("a stand taken back in mid-fall must be landed by the deck on its top face: it"
                        + " rests " + Math.abs(later[1] - craft.seat.seatY) + " blocks off it",
                Math.abs(later[1] - craft.seat.seatY) <= AT_REST);
    }

    /**
     * How high above the deck's top face the stand is relocated before the deck lets it go, in
     * blocks: outside the field, whose radius is two (C17), with room for the fall back in to
     * reach two thirds of a block a tick - fast enough that the plain probe's window is crossed
     * between two sweeps.
     */
    private static final double RELEASE_HEIGHT = 4.0;

    /**
     * How high above the surface the take-back link must still find the stand, in blocks: one plain
     * probe ({@code DeckFrameTick}'s support probe is 0.30). A take at or below it cannot be told
     * from a landed take; above it, only the falling extension reached.
     */
    private static final double IN_FLIGHT_MARGIN = 0.30;

    /**
     * Deadline for the take-back link, in server ticks: the fall from {@link #RELEASE_HEIGHT} at
     * one g reaches the deck in about eleven. A link, not a dose.
     */
    private static final int REFALL_LINK_TICKS = 60;

    // -- a mob's own movement keeps it on the deck ---------------------------------------------

    /**
     * A cow running about a deck tilted 60 deg is, wherever it ran, still on the deck — inside its rail
     * ({@link #railTheDeck}).
     *
     */
    @NotYetRed(prose = "with no living body admitted ({@code DeckFrameTick#admissible} at {@code return entity"
            + " instanceof EntityLivingBase && (!entity.world.isRemote || isLocalPlayer(entity))} answering false),"
            + " 2026-10-21, the unheld cow slides down the 60 deg deck onto its rail and fails the ARRANGEMENT that"
            + " it landed on the deck's top face, before this verdict is reached; an arrangement failure is not this"
            + " verdict failing. The inversion owed lets a held cow leave a railed deck.")
    @Pins("ENT-3")
    @Test
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), COW_WINDOW_TICKS);",
            why = "the cow's own AI, running from the fire, for the whole window.")
    public void aCowRunningAboutADeckRolled60DegreesIsStillOnTheDeck() throws Exception {
        Craft craft = buildCraft();
        railTheDeck(craft);
        rollTo(craft, 60.0);
        int cowId = putOnDeck(craft, "minecraft:cow", 1.5, 1.5);
        double[] landed = onTheDeckTop(craft, cowId, "the tilted deck");
        long burnedAt = panic(cowId);
        GameTicks.advance(client(), GameTicks.server(), COW_WINDOW_TICKS);
        requireStillOnTheDeck(craft, cowId, landed, COW_WINDOW_TICKS, "tilted60", burnedAt);
    }

    /**
     * A cow running about a deck while the craft rolls over is, afterwards, still on the deck — a deck with a
     * rail ({@link #railTheDeck}): over an open edge a running mob is let go to the world, as it should be.
     *
     */
    @RedWitness(member = "DeckFrameTick#admissible",
            at = "|| !DeckBoarding.isExcludedFromCapture((EntityLivingBase) entity)", replacedBy = "|| false",
            fails = "a cow on a deck must not have been thrown up off it: 1.43 blocks above it", on = "2026-10-29")
    @Pins({"ENT-3", "ENT-8"})
    @Test
    public void aCowRunningAboutADeckIsStillOnItAfterTheCraftRollsOver() throws Exception {
        Craft craft = buildCraft();
        railTheDeck(craft);
        int cowId = putOnDeck(craft, "minecraft:cow", 1.5, 1.5);
        double[] landed = onTheDeckTop(craft, cowId, "the level deck");
        long burnedAt = panic(cowId);
        rollTo(craft, 150.0);
        requireArranged("the deck must have rolled past a right angle (deck-up world Y " + deckUpY(craft)
                + ")", deckUpY(craft) < -0.5);
        requireStillOnTheDeck(craft, cowId, landed, SLEW_TICKS, "rollover", burnedAt);
    }

    // -- the environment: the world's facts at the world point, the craft's at its own (ENT-9) ---------

    /** The sky's light under an open sky, vanilla's maximum. */
    private static final int FULL_SKY_LIGHT = 15;

    /**
     * The most sky light the world's stone may leave at a shaded body's eyes. A zombie catches fire only
     * where its brightness exceeds half (`EntityZombie.onLivingUpdate`), which vanilla's overworld brightness
     * table reaches at a light of 13; 10 keeps the shade three levels clear of it.
     */
    private static final int SHADED_SKY_LIGHT = 10;

    /**
     * How far above the deck's top the world's stone is laid, in blocks: over a body and the deck's two-high
     * rail, and clear of every block of the craft.
     */
    private static final double STONE_OVER_THE_DECK = 5.0;

    /**
     * How far the world's stone reaches from the seat each way, in blocks. Sky light creeps in under a roof
     * one level a block from its open edge, so a body at most 2.5 from the seat inside the rail is at least
     * four and a half blocks in, under {@link #SHADED_SKY_LIGHT}; the premise reads it.
     */
    private static final int STONE_HALF_WIDTH = 12;

    /** Where a body's eyes are read above its feet, in blocks: a zombie's and a snow golem's are 1.74 and 1.7. */
    private static final double EYE_ABOVE_FEET = 1.5;

    /** Server ticks for a zombie in full daylight to catch fire: a deadline on the record, about sixteen times its expected wait. */
    private static final int IGNITE_LINK_TICKS = 400;

    /**
     * The stretch a shaded zombie is watched for fire, in server ticks. In full light vanilla sets it alight on
     * a tick with chance (1.0 - 0.4) * 2 / 30 = 0.04, so 300 ticks miss that with chance 0.96^300, ~5e-6.
     */
    private static final int SHADE_WINDOW_TICKS = 300;

    /** Server ticks for a wet snow golem to be hurt: a deadline on the record, which vanilla writes every tick it is wet. */
    private static final int WET_LINK_TICKS = 100;

    /** The stretch a sheltered snow golem is watched for water, in server ticks: two seconds of every-tick checks. */
    private static final int DRY_WINDOW_TICKS = 40;

    /** How long the scenario's weather is set to last, in server ticks: longer than any scenario. */
    private static final int WEATHER_TICKS = 12000;

    /** Noon, in the world's own time. */
    private static final int NOON = 6000;

    /**
     * A zombie held on an open deck in daylight catches fire. The control of the scenario below: what
     * that one's absence of fire means is that this one, in the same daylight with only the world's
     * stone added, burns.
     */
    @Pins("ENT-9")
    @Test
    public void aZombieOnAnOpenDeckCatchesFireInDaylight() throws Exception {
        Craft craft = buildCraft();
        railTheDeck(craft);
        try (Weather day = clearNoon()) {
            int zombie = putOnDeck(craft, "minecraft:zombie", 1.5, 1.5);
            onTheDeckTop(craft, zombie, "the open deck");
            Reply sky = worldEnvironmentAtTheEyes(craft, zombie);
            requireArranged("the zombie must be under the open sky of a clear day where the craft is: " + sky,
                    sky.bool("isDaytime") && sky.integer("skyLight") == FULL_SKY_LIGHT && !sky.bool("isRainingAt"));
            long mark = deckLog.markInstrumented();
            deckLog.awaitRecordWithFields(mark, "entity_ignited",
                    "a zombie held on an open deck in daylight must catch fire", IGNITE_LINK_TICKS,
                    "e", String.valueOf(zombie));
        }
    }

    /**
     * A zombie held on a deck under the WORLD's stone, in daylight, does not catch fire: the light of the sky
     * over it is the world's at the world point the craft carries it over, and there the stone shades it.
     * The deck itself is open - in the craft's own subspace the sky is full - so a body that read its light
     * where its update runs would burn here as in the open (the scenario above).
     */
    @RedWitness(verdict = "must not catch fire", member = "DeckFrameTick#worldFactPoint",
            at = "String shipId = swapsOf(world).environmentCrafts.get().peek();",
            replacedBy = "String shipId = null;",
            fails = "a zombie held on a deck under the world's stone must not catch fire in daylight", on = "2026-11-04")
    @Pins("ENT-9")
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.advance(client(), GameTicks.server(), SHADE_WINDOW_TICKS);",
            why = "an absence over a stretch: a zombie in full light catches fire on a tick drawn at random, about"
                    + " one in twenty-five; SHADE_WINDOW_TICKS leaves that a chance of ~5e-6 of not happening, and"
                    + " overshoot only lengthens it.")
    public void aZombieOnADeckUnderTheWorldsStoneDoesNotCatchFireInDaylight() throws Exception {
        Craft craft = buildCraft();
        railTheDeck(craft);
        stoneOverTheDeck(craft);
        try (Weather day = clearNoon()) {
            int zombie = putOnDeck(craft, "minecraft:zombie", 1.5, 1.5);
            onTheDeckTop(craft, zombie, "the deck under the world's stone");
            Reply sky = worldEnvironmentAtTheEyes(craft, zombie);
            requireArranged("the world's stone must shade the zombie where the craft is in the world, on a clear"
                            + " day: " + sky,
                    sky.bool("isDaytime") && sky.integer("skyLight") <= SHADED_SKY_LIGHT && !sky.bool("canSeeSky"));
            long mark = deckLog.markInstrumented();
            double[] before = deckPoint(craft, zombie);
            GameTicks.advance(client(), GameTicks.server(), SHADE_WINDOW_TICKS);
            double[] after = deckPoint(craft, zombie);
            simulatedBetween(before, after, SHADE_WINDOW_TICKS);
            requireHeldBy(craft, zombie, "the zombie must still be on the deck, or the light it read is the world's"
                    + " own");
            String ignited = deckLog.since(mark, "entity_ignited");
            Events.assertInstrumentRan(ignited, "entity_ignited_events",
                    "nothing set any body on fire over the window");
            assertTrue("a zombie held on a deck under the world's stone must not catch fire in daylight: " + ignited,
                    Events.recordsWhere(ignited, "e", String.valueOf(zombie)).isEmpty());
        }
    }

    /**
     * A snow golem held on an open deck in the world's rain is wet: it takes the drowning damage vanilla gives
     * a wet snow golem. The control of the two scenarios below.
     */
    @Pins("ENT-9")
    @Test
    public void aSnowGolemOnAnOpenDeckIsWetInTheRain() throws Exception {
        Craft craft = buildCraft();
        railTheDeck(craft);
        try (Weather rain = rainingNoonOver(craft)) {
            // From before the golem exists: a wet snow golem has four hearts and drowns in about forty ticks, so
            // a mark taken after the landing and the premise reads can fall after its death (measured 2026-10-29,
            // removed dead 28 records before such a mark).
            long mark = deckLog.markInstrumented();
            int golem = putOnDeck(craft, "minecraft:snowman", 1.5, 1.5);
            requireTakenSince(golem, mark);
            Reply sky = worldEnvironmentAtTheEyes(craft, golem);
            requireArranged("it must rain where the craft is in the world: " + sky, sky.bool("isRainingAt"));
            // Wet while HELD: from the deck's taking of it, not from rain met while it was still falling in the
            // world. The two records are of one server log, one numbering.
            long taken = (long) Events.number(Events.recordsWhere(deckLog.since(mark, "deck_entered"), "e",
                    String.valueOf(golem)).get(0), "seq");
            deckLog.awaitRecordWithFields(taken + 1, "living_hurt",
                    "a snow golem held on an open deck in the rain must be wet", WET_LINK_TICKS,
                    "e", String.valueOf(golem), "damage", "drown");
        }
    }

    /**
     * A snow golem held on a deck under the WORLD's stone stays dry in the world's rain: whether it rains on
     * a body is the world's fact at the world point, and there the stone keeps it off. In the craft's own
     * subspace the deck is open, so a body that asked where its update runs would be wet as in the open.
     */
    @RedWitness(verdict = "must stay dry", member = "MixinWorldEnvironmentAtWorldPoint#stellurgy$rainAtWorldPoint",
            at = "stellurgy$rawCanSeeSky(pos) && stellurgy$rawRainingAt(at)", replacedBy = "stellurgy$rawCanSeeSky(pos)",
            fails = "a snow golem held under the world's stone must stay dry in the rain: [{\"seq\"", on = "2026-11-04")
    @Pins("ENT-9")
    @Test
    public void aSnowGolemOnADeckUnderTheWorldsStoneStaysDryInTheRain() throws Exception {
        Craft craft = buildCraft();
        railTheDeck(craft);
        stoneOverTheDeck(craft);
        try (Weather rain = rainingNoonOver(craft)) {
            Reply sky = worldEnvironmentOver(craft, GOLEM_DX, GOLEM_DZ);
            requireArranged("the world's stone must keep the rain off the deck where the craft is: " + sky,
                    !sky.bool("canSeeSky") && !sky.bool("isRainingAt"));
            assertDry(craft, "under the world's stone");
        }
    }

    /**
     * A snow golem held under the CRAFT's own roof stays dry in the world's rain: whether the craft encloses a
     * body is read where its update runs, in the craft's subspace, and there the roof is over it. The world
     * point is open, so a body that asked only the world would be wet.
     */
    @RedWitness(verdict = "must stay dry", member = "MixinWorldEnvironmentAtWorldPoint#stellurgy$rainAtWorldPoint",
            at = "stellurgy$rawCanSeeSky(pos) && stellurgy$rawRainingAt(at)", replacedBy = "stellurgy$rawRainingAt(at)",
            fails = "a snow golem held under the craft's roof must stay dry in the rain: [{\"seq\"", on = "2026-11-04")
    @Pins("ENT-9")
    @Test
    public void aSnowGolemUnderTheCraftsRoofStaysDryInTheRain() throws Exception {
        Craft craft = buildCraft("with-roofed-deck");
        railTheDeck(craft);
        try (Weather rain = rainingNoonOver(craft)) {
            String roof = craftBlockOver(new double[]{craft.seat.seatX + GOLEM_DX, craft.seat.seatY,
                    craft.seat.seatZ + GOLEM_DZ});
            requireArranged("the roof over the deck must be the CRAFT's, a block of its subspace: " + roof,
                    roof != null);
            Reply sky = worldEnvironmentOver(craft, GOLEM_DX, GOLEM_DZ);
            requireArranged("it must rain on the world point the craft carries the deck over: " + sky,
                    sky.bool("isRainingAt"));
            assertDry(craft, "under the craft's roof");
        }
    }

    /** Where on the deck, from the seat, the snow golems are put: inside the rail, clear of the seat. */
    private static final double GOLEM_DX = 1.5;
    private static final double GOLEM_DZ = 1.5;

    /**
     * Put a snow golem on the deck in the rain and watch it for {@link #DRY_WINDOW_TICKS}: the verdict is that
     * nothing drowned it while the deck held it. Read before the gates of the window, because a wet golem
     * drowns in about forty ticks and a gate that reads it first would fail on its absence instead.
     */
    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.advance(client(), GameTicks.server(), DRY_WINDOW_TICKS);",
            why = "an absence over a stretch: a wet snow golem is hurt on every tick it is wet, so a window of"
                    + " two seconds sees it many times over; overshoot only lengthens it.")
    private void assertDry(Craft craft, String where) throws Exception {
        long mark = deckLog.markInstrumented();
        int golem = putOnDeck(craft, "minecraft:snowman", GOLEM_DX, GOLEM_DZ);
        requireTakenSince(golem, mark);
        long taken = (long) Events.number(Events.recordsWhere(deckLog.since(mark, "deck_entered"), "e",
                String.valueOf(golem)).get(0), "seq");
        Reply first = Reply.of(read("stellurgytest entity info 0 " + golem).raw());
        GameTicks.advance(client(), GameTicks.server(), DRY_WINDOW_TICKS);
        String hurt = deckLog.since(taken + 1, "living_hurt");
        Events.assertInstrumentRan(hurt, "living_hurt_events", "nothing hurt any body over the window");
        java.util.List<String> drowned = Events.recordsWhereAll(hurt, "e", String.valueOf(golem), "damage", "drown");
        assertTrue("a snow golem held " + where + " must stay dry in the rain: " + drowned, drowned.isEmpty());
        Reply second = Reply.of(read("stellurgytest entity info 0 " + golem).raw());
        requireArranged("the world must have been simulating the golem across the window, or its dryness is"
                        + " about nothing: " + first + " -> " + second,
                second.bool("isAlive") && second.number("ticksExisted") - first.number("ticksExisted")
                        >= DRY_WINDOW_TICKS / 2.0);
        requireHeldBy(craft, golem, "the golem must still be on the deck, or the rain it met is the world's own");
    }

    /** The world's own environment at the world point the craft carries the deck point {@code (dx, dz)} over, at eye height. */
    private Reply worldEnvironmentOver(Craft craft, double dx, double dz) throws Exception {
        double[] eyes = toWorld(craft, dx, EYE_ABOVE_FEET, dz);
        return Reply.of(read("stellurgytest block light-at 0 " + (int) Math.floor(eyes[0]) + " "
                + (int) Math.floor(eyes[1]) + " " + (int) Math.floor(eyes[2])).raw());
    }

    /**
     * The world's stone over the deck: a square of it {@link #STONE_OVER_THE_DECK} above the deck's top,
     * {@link #STONE_HALF_WIDTH} out from the seat each way, laid in the WORLD where the craft stands - not
     * a block of the craft. Premise: the cell over the seat is stone.
     */
    private void stoneOverTheDeck(Craft craft) throws Exception {
        double[] c = toWorld(craft, 0.0, STONE_OVER_THE_DECK, 0.0);
        int x = (int) Math.floor(c[0]), y = (int) Math.floor(c[1]), z = (int) Math.floor(c[2]);
        int h = STONE_HALF_WIDTH;
        arrange("fill " + (x - h) + " " + y + " " + (z - h) + " " + (x + h) + " " + y + " " + (z + h) + " minecraft:stone");
        Reply cell = read("stellurgytest block at 0 " + x + " " + y + " " + z);
        requireArranged("the world's stone must be laid over the deck: " + cell,
                "minecraft:stone".equals(cell.textOr("block", "")));
    }

    /**
     * The first block of the craft's subspace over the deck point {@code p}, within {@link #ROOF_SEARCH}
     * blocks, as {@code block@y}; {@code null} when the column is open.
     */
    private String craftBlockOver(double[] p) throws Exception {
        int x = (int) Math.floor(p[0]), y = (int) Math.floor(p[1]), z = (int) Math.floor(p[2]);
        String found = null;
        for (int up = ROOF_SEARCH; up >= 2; up--) {
            Reply cell = Reply.of(read("stellurgytest block at 0 " + x + " " + (y + up) + " " + z).raw());
            if (!cell.boolOr("isAir", true)) {
                found = cell.textOr("block", "?") + "@" + (y + up);
            }
        }
        return found;
    }

    /** How far over the deck the roof is looked for, in blocks: the roofed fixture's sits nine up. */
    private static final int ROOF_SEARCH = 10;

    /** The world's own environment at the world point of the body's eyes - where the craft carries them. */
    private Reply worldEnvironmentAtTheEyes(Craft craft, int bodyId) throws Exception {
        double[] p = deckPoint(craft, bodyId);
        Reply info = Reply.of(read("stellurgytest entity info 0 " + bodyId).raw());
        double[] eyes = toWorld(craft, p[0] - craft.seat.seatX, p[1] - craft.seat.seatY + EYE_ABOVE_FEET,
                p[2] - craft.seat.seatZ);
        requireArranged("the body must be readable: " + info, info.bool("isAlive"));
        return Reply.of(read("stellurgytest block light-at 0 " + (int) Math.floor(eyes[0]) + " "
                + (int) Math.floor(eyes[1]) + " " + (int) Math.floor(eyes[2])).raw());
    }

    /** Noon under a clear sky, for the scenario's length. */
    private Weather clearNoon() throws Exception {
        return new Weather("clear");
    }

    /**
     * Noon in the rain over plains where the craft stands, for the scenario's length. Plains because rain
     * falls only where the biome rains, and the biome under a scenario's plot is the seed's: measured
     * 2026-10-29, a plot at x 4920 read open sky and no rain in the rain.
     */
    private Weather rainingNoonOver(Craft craft) throws Exception {
        double[] c = toWorld(craft, 0.0, 0.0, 0.0);
        Reply plains = Reply.of(arrange("stellurgytest block set-biome 0 " + (int) Math.floor(c[0]) + " "
                + (int) Math.floor(c[2]) + " " + RAIN_BIOME_RADIUS + " minecraft:plains").raw());
        requireArranged("the ground under the craft must be plains: " + plains, plains.ok());
        return new Weather("rain");
    }

    /** How far from the seat the plains are laid, in blocks: past the world's stone and the deck's rail. */
    private static final int RAIN_BIOME_RADIUS = 16;

    /**
     * The overworld's weather and time set for one scenario; the weather is put back to clear after it, since
     * the overworld is shared by every scenario of the class and rain darkens the sky for all of them.
     */
    private final class Weather implements AutoCloseable {
        private Weather(String weather) throws Exception {
            Reply set = Reply.of(arrange("stellurgytest weather set 0 " + weather + " " + WEATHER_TICKS + " now").raw());
            requireArranged("the world's weather must be set to " + weather + ": " + set, set.ok());
            arrange("time set " + NOON);
        }

        @Override
        public void close() throws Exception {
            arrange("stellurgytest weather set 0 clear " + WEATHER_TICKS + " now");
        }
    }

    /**
     * A single world block stops direct sun without making the ambient sky dark. No AI keeps the
     * zombie below that one column; sunburn is outside the AI branch in EntityZombie.onLivingUpdate.
     * At brightness >= 0.75, a wrong visible-sky reading ignites with probability >= 0.0233 each tick;
     * 600 ticks miss it with probability below 7e-7. The tick counter still has to advance.
     */
    @Pins("ENT-9")
    @RedWitness(member = "MixinWorldEnvironmentAtWorldPoint#stellurgy$skyVisibilityAtWorldPoint",
            at = "stellurgy$rawCanSeeSky(pos) && stellurgy$rawCanSeeSky(at)",
            replacedBy = "stellurgy$rawCanSeeSky(pos)",
            fails = "a small world roof must block direct sunlight even with bright ambient sky", on = "2026-11-04")
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.advance(client(), GameTicks.server(), 600);",
            why = "the negative sunburn chain is observed over a dose derived from vanilla's per-tick chance")
    public void aSmallWorldRoofStopsDirectSunEvenWhenAmbientSkyLightIsBright() throws Exception {
        Craft craft = buildCraft();
        double[] drop = toWorld(craft, 1.5, 0.1, 1.5);
        double[] eyes = toWorld(craft, 1.5, 0.1 + 1.74, 1.5);
        int x = (int) Math.floor(eyes[0]), z = (int) Math.floor(eyes[2]);
        int roofY = (int) Math.ceil(eyes[1]) + 2;
        requireArranged("a single world block must roof the zombie's column",
                arrange("stellurgytest fill 0 " + x + " " + roofY + " " + z + " "
                        + x + " " + roofY + " " + z + " minecraft:stone").integer("placed") == 1);
        int body = -1;
        try (Weather dry = clearNoon()) {
            Reply sky = read("stellurgytest block light-at 0 " + x + " " + (int) Math.floor(eyes[1]) + " " + z);
            requireArranged("the roof must block the direct ray but keep bright ambient light: " + sky,
                    !sky.bool("canSeeSky") && sky.number("brightness") >= 0.75);
            long mark = deckLog.markInstrumented();
            Reply born = arrange("stellurgytest vs drop-living 0 minecraft:zombie " + drop[0] + " " + drop[1]
                    + " " + drop[2] + " no-ai");
            requireArranged("the stationary sunburn subject must exist: " + born,
                    born.bool("ok") && born.bool("found") && born.bool("aiDisabled"));
            body = born.integer("entityId");
            deckLog.awaitRecordWithFields(mark, "deck_entered", "the deck must own this sunburn subject", 100,
                    "e", Integer.toString(body), "ship", craft.shipId);
            GameTicks.advance(client(), GameTicks.server(), 600);
            java.util.List<String> fire = Events.recordsWhere(deckLog.since(mark, "entity_ignited"),
                    "e", Integer.toString(body));
            for (String event : fire) {
                requireArranged("an ignited subject must still actually be below the world roof: " + event,
                        "false".equals(Events.text(event, "worldCanSeeSky")));
            }
            assertTrue("a small world roof must block direct sunlight even with bright ambient sky: " + fire,
                    fire.isEmpty());
            Reply alive = read("stellurgytest entity info 0 " + body);
            requireArranged("the stationary zombie must have been updated throughout the window: " + alive,
                    alive.bool("isAlive") && alive.integer("ticksExisted") >= 600);
        } finally {
            if (body >= 0) {
                requireArranged("remove the sunburn subject by its id", arrange("stellurgytest entity remove 0 " + body).bool("ok"));
            }
        }
    }

    /** The heat check must use the body's world biome even on a rolled deck. */
    @Pins("ENT-9")
    @RedWitness(member = "MixinSnowmanWorldClimate#stellurgy$biomeAtBodyHeight",
            at = "new BlockPos(pos.getX(), self.posY, pos.getZ())", replacedBy = "pos",
            fails = "a golem in a hot world must melt on the rolled deck", on = "2026-11-04")
    @Test
    public void aSnowGolemOnARolledDeckMeltsInTheWorldsDesert() throws Exception {
        assertGolemClimate(true);
    }

    /** A hot shipyard column must not melt a body carried over a cool world biome. */
    @Pins("ENT-9")
    @RedWitness(member = "MixinSnowmanWorldClimate#stellurgy$biomeAtBodyHeight",
            at = "new BlockPos(pos.getX(), self.posY, pos.getZ())", replacedBy = "pos",
            fails = "a cool world must not cause heat damage", on = "2026-11-04")
    @Test
    public void aSnowGolemOnARolledDeckStaysCoolInTheWorldsPlains() throws Exception {
        assertGolemClimate(false);
    }

    private void assertGolemClimate(boolean hotWorld) throws Exception {
        Craft craft = buildCraft();
        railTheDeck(craft);
        long settled = deckLog.mark();
        rollTo(craft, 5.0);
        double[] actual = toWorld(craft, 1.5, 0, 1.5);
        double[] columnZero = toWorld(craft, 1.5, -craft.seat.seatY, 1.5);
        double columnShift = Math.hypot(actual[0] - columnZero[0], actual[2] - columnZero[2]);
        requireArranged("the zero-height column must map away from the body's point, inside its own plot: "
                + columnShift, columnShift > 8 && columnShift < 14);
        double[] centre = toWorld(craft, 0, 0, 0);
        requireArranged("the surrounding world climate must be established",
                arrange("stellurgytest block set-biome 0 " + (int) Math.floor(centre[0]) + " "
                        + (int) Math.floor(centre[2]) + " 16 minecraft:plains").bool("ok"));
        String worldBiome = hotWorld ? "minecraft:desert" : "minecraft:plains";
        String otherBiome = hotWorld ? "minecraft:plains" : "minecraft:desert";
        requireArranged("the body's world climate must be set",
                arrange("stellurgytest block set-biome 0 " + (int) Math.floor(actual[0]) + " "
                        + (int) Math.floor(actual[2]) + " 5 " + worldBiome).bool("ok"));
        requireArranged("the incorrectly projected column must have the opposite climate",
                arrange("stellurgytest block set-biome 0 " + (int) Math.floor(columnZero[0]) + " "
                        + (int) Math.floor(columnZero[2]) + " 3 " + otherBiome).bool("ok"));
        requireArranged("the shipyard itself must have the opposite climate",
                arrange("stellurgytest block set-biome 0 " + craft.seat.seatX + " " + craft.seat.seatZ
                        + " 5 " + otherBiome).bool("ok"));
        Reply climate = read("stellurgytest block biome-at 0 " + (int) Math.floor(actual[0]) + " "
                + (int) Math.floor(actual[1]) + " " + (int) Math.floor(actual[2]));
        requireArranged("the body's world temperature must straddle the snow golem's 1.0 threshold: " + climate,
                hotWorld ? climate.number("biomeTemperature") > 1.0 : climate.number("biomeTemperature") < 1.0);
        observeGolemHeat(craft, hotWorld, settled);
    }

    /** Savanna is cool above Y=184 by vanilla's lapse law, while the same biome at shipyard Y=128 is hot. */
    @Pins("ENT-9")
    @RedWitness(member = "MixinSnowmanWorldClimate#stellurgy$temperatureAtWorldPoint",
            at = "at == null ? pos : at", replacedBy = "pos",
            fails = "a cool world must not cause heat damage", on = "2026-11-04")
    @Test
    public void aSnowGolemUsesItsWorldAltitudeForBiomeTemperature() throws Exception {
        Craft craft = buildCraft();
        railTheDeck(craft);
        ShipInfo pose = ShipInfo.byId(c -> read(c).raw(), 0, craft.shipId);
        long park = deckLog.mark();
        // The arrival pose at Y 200 must REST on something. Production resumes a piloted craft's
        // physics one tick after any teleport (measured in the wave-8 flag census) and a craft
        // resumed in mid-air falls - the last runs watched this one fall 130 blocks to the terrain
        // while the golem it was to own fell beside it, never captured. One layer of world blocks
        // at the height the craft's own launchpad would rest it on: the deck then holds the
        // world-altitude band this scenario is about, level, for as long as the observation needs.
        double[] rest = toWorld(craft, 0, 0, 0);
        int deckY = (int) Math.floor(rest[1]);
        int padTop = Integer.MIN_VALUE;
        for (int y = deckY - 1; y >= deckY - 6 && padTop == Integer.MIN_VALUE; y--) {
            Reply cell = read("stellurgytest block at 0 " + (int) Math.floor(rest[0]) + " " + y
                    + " " + (int) Math.floor(rest[2]));
            if (!"minecraft:air".equals(cell.textOr("block", "minecraft:air"))) {
                padTop = y;
            }
        }
        requireArranged("the craft's launchpad must be locatable beneath its resting pose (scanned down"
                + " from deck Y " + deckY + " at " + rest[0] + "," + rest[2] + ")", padTop != Integer.MIN_VALUE);
        // pose.y rests the craft's centre one half-hull above the pad's surface (padTop + 1); the
        // teleport lifts the centre to 200, so the hull's bottom arrives at 200 - that half. The
        // layer's top block sits one block below where the bottom arrives, and the craft settles
        // the fraction onto it - never spawning inside the support.
        int layerY = (int) Math.floor(200 - (pose.y - padTop - 1)) - 1;
        requireArranged("the altitude-band pose must stand on support (one layer at Y " + layerY
                        + " under the craft's parked footprint at " + pose.x + "," + pose.z + ")",
                arrange("stellurgytest fill 0 " + (int) Math.floor(pose.x - 4) + " " + layerY + " "
                        + (int) Math.floor(pose.z - 4) + " " + (int) Math.floor(pose.x + 4) + " " + layerY + " "
                        + (int) Math.floor(pose.z + 4) + " minecraft:iron_block").bool("ok"));
        requireArranged("the craft must be placed in the cool world altitude band",
                arrange("stellurgytest vs teleport-ship-by-id 0 " + craft.shipId + " "
                        + pose.x + " 200 " + pose.z).bool("ok"));
        double[] point = toWorld(craft, 1.5, 0, 1.5);
        requireArranged("the world must have savanna at the body",
                arrange("stellurgytest block set-biome 0 " + (int) Math.floor(point[0]) + " "
                        + (int) Math.floor(point[2]) + " 5 minecraft:savanna").bool("ok"));
        requireArranged("the shipyard must have the same biome, isolating the altitude difference",
                arrange("stellurgytest block set-biome 0 " + craft.seat.seatX + " " + craft.seat.seatZ
                        + " 5 minecraft:savanna").bool("ok"));
        Reply world = read("stellurgytest block biome-at 0 " + (int) Math.floor(point[0]) + " "
                + (int) Math.floor(point[1]) + " " + (int) Math.floor(point[2]));
        Reply yard = read("stellurgytest block biome-at 0 " + (craft.seat.seatX + 1) + " "
                + craft.seat.seatY + " " + (craft.seat.seatZ + 1));
        requireArranged("the same savanna must be cool in the world and hot in the shipyard: " + world + " / " + yard,
                world.number("biomeTemperature") < 1.0 && yard.number("biomeTemperature") > 1.0);
        observeGolemHeat(craft, false, park);
    }

    /** Observes the whole heat-damage chain from birth, including a body that dies before a later read. */
    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.advance(client(), GameTicks.server(), 40);",
            why = "two seconds of per-tick temperature checks; the verdict reads the whole damage chain"
                    + " since creation, then requires that this body was simulated throughout")
    private void observeGolemHeat(Craft craft, boolean hotWorld, long since) throws Exception {
        int body = -1;
        try (Weather dry = clearNoon()) {
            long mark = deckLog.markInstrumented();
            double[] drop = toWorld(craft, 1.5, 0.1, 1.5);
            Reply born = arrange("stellurgytest vs drop-living 0 minecraft:snowman "
                    + drop[0] + " " + drop[1] + " " + drop[2] + " ai");
            requireArranged("the golem must be created with normal AI: " + born,
                    born.bool("ok") && born.bool("found") && !born.bool("dead"));
            body = born.integer("entityId");
            try {
                deckLog.awaitRecordWithFields(mark, "deck_entered", "the deck must own this golem", 100,
                        "e", Integer.toString(body), "ship", craft.shipId);
            } catch (AssertionError neverOwned) {
                // Read at the moment the window closed, not from memory: where the golem ended and
                // whether it was simulated at all; the craft's pose and whether the world still held
                // it (an unloaded craft has no physics object, so no hull collider stops a falling
                // body at its image; parked alone does not unload); and the hurt it took - the three
                // facts that discriminate why nothing stopped it at the deck's image.
                Reply golem = read("stellurgytest entity info 0 " + body);
                String craftNow = read("stellurgytest vs ship-info 0 id " + craft.shipId).raw();
                String hurts = Events.recordsWhereAll(deckLog.since(mark, "living_hurt"),
                        "e", Integer.toString(body)).toString();
                throw new AssertionError(neverOwned.getMessage() + "; at the closed window: the golem " + golem
                        + ", the craft " + craftNow + " (deck-up Y " + ShipInfo.upYOrNaN(craftNow) + ")"
                        + ", its hurts " + hurts
                        + " | " + physicsTimeline(since, craft.shipId), neverOwned);
            }
            if (hotWorld) {
                String hurt = deckLog.awaitRecordWithFields(mark, "living_hurt",
                        "a golem in a hot world must melt on the rolled deck", 100,
                        "e", Integer.toString(body), "damage", "onFire");
                assertTrue("the world's hot biome must apply vanilla's heat damage: " + hurt,
                        Events.number(hurt, "amount") == 1.0);
            } else {
                GameTicks.advance(client(), GameTicks.server(), 40);
                java.util.List<String> heat = Events.recordsWhereAll(deckLog.since(mark, "living_hurt"),
                        "e", Integer.toString(body), "damage", "onFire");
                assertTrue("a cool world must not cause heat damage from a hot shipyard or zero-height column: "
                        + heat + (heat.isEmpty() ? "" : heatSourceAtTheClosedWindow(craft, body, mark, since)),
                        heat.isEmpty());
                Reply alive = read("stellurgytest entity info 0 " + body);
                requireArranged("the golem must have been simulated across the cool window: " + alive,
                        alive.bool("isAlive") && alive.integer("ticksExisted") >= 40);
            }
        } finally {
            if (body >= 0) {
                requireArranged("the climate subject must be cleaned up by its id",
                        arrange("stellurgytest entity remove 0 " + body).bool("ok"));
            }
        }
    }

    /**
     * Where a golem that took heat damage in a cool world actually stood when the window closed, and
     * what answers at the addresses its heat check reads: every hurt it took (a fall names a fall),
     * the deck's own account of taking and releasing it, its position and motion, the craft's pose,
     * the biome and temperature at its CURRENT world address, the same at its subspace address (the
     * yard column the biome object comes from, and the altitude the check reads when the world point
     * cannot be mapped), and the craft's physics timeline. Built only once the verdict is red, and
     * every read in it is raw and ungated: a golem that burned to death is itself an answer, and a
     * refusal raised inside a diagnostic would replace the failure it exists to name.
     */
    private String heatSourceAtTheClosedWindow(Craft craft, int body, long mark, long since) throws Exception {
        String id = Integer.toString(body);
        StringBuilder out = new StringBuilder("; at the closed window: every hurt "
                + Events.recordsWhere(deckLog.since(mark, "living_hurt"), "e", id)
                + ", the deck's holds " + Events.recordsWhere(deckLog.since(mark, "deck_entered"), "e", id)
                + " and releases " + Events.recordsWhere(deckLog.since(mark, "deck_released"), "e", id));
        Reply golem = Reply.of(read("stellurgytest entity info 0 " + body).raw());
        out.append(", the golem ").append(golem)
                .append(", the craft ").append(read("stellurgytest vs ship-info 0 id " + craft.shipId).raw());
        if (golem.has("posX")) {
            Reply hold = Reply.of(read("stellurgytest vs player-ship-data 0 " + body + " " + craft.shipId).raw());
            out.append(", the hold ").append(hold)
                    .append(", the world at the golem's address ")
                    .append(read("stellurgytest block biome-at 0 " + (int) Math.floor(golem.number("posX"))
                            + " " + (int) Math.floor(golem.number("posY")) + " "
                            + (int) Math.floor(golem.number("posZ"))).raw());
            if (hold.has("bodyShipFrameX")) {
                out.append(", the yard at the golem's subspace address ")
                        .append(read("stellurgytest block biome-at 0 "
                                + (int) Math.floor(hold.number("bodyShipFrameX")) + " "
                                + (int) Math.floor(hold.number("bodyShipFrameY")) + " "
                                + (int) Math.floor(hold.number("bodyShipFrameZ"))).raw());
            }
        }
        out.append(" | ").append(physicsTimeline(since, craft.shipId));
        return out.toString();
    }

    // -- arrangement and the reading shared by the cow scenarios ------------------------------------

    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.advance(client(), GameTicks.server(), REST_WINDOW_TICKS);",
            why = "two reads in the ship's frame with a stretch of standing between them; overshoot gives a"
                    + " sliding stand longer to slide, so it can only turn a green red.")
    private void standRestsOnADeckRolledBy(double rollDeg) throws Exception {
        Craft craft = buildCraft();
        rollTo(craft, rollDeg);
        int standId = putOnDeck(craft, "minecraft:armor_stand", 1.5, 0.5);
        double[] landed = onTheDeckTop(craft, standId, "the tilted deck");

        GameTicks.advance(client(), GameTicks.server(), REST_WINDOW_TICKS);
        double[] later = deckPoint(craft, standId);
        simulatedBetween(landed, later, REST_WINDOW_TICKS);
        String evidence = evidence(landed, later, craft, standId);
        System.out.println("[deck-living] standRoll=" + rollDeg + " along=" + along(landed, later)
                + " across=" + across(landed, later) + evidence);
        assertTrue("an armor stand on a tilted deck must not slide along it: it moved " + along(landed, later)
                + " blocks in " + REST_WINDOW_TICKS + " ticks;" + evidence, along(landed, later) <= AT_REST);
        assertTrue("an armor stand on a tilted deck must stay on its top face: " + across(landed, later)
                + " blocks off;" + evidence, across(landed, later) <= AT_REST);
    }

    /**
     * Wherever the cow's AI took it, it stands on this craft's deck: on the ground, not below the
     * deck's top face and not far above it, and inside the deck's footprint. Its path is not read.
     */
    private void requireStillOnTheDeck(Craft craft, int cowId, double[] landed, int window, String label,
            long burnedAt) throws Exception {
        double[] later = deckPoint(craft, cowId);
        simulatedBetween(landed, later, window);
        Reply r = Reply.of(read("stellurgytest vs player-ship-data 0 " + cowId + " " + craft.shipId).raw());
        double height = later[1] - craft.seat.seatY;
        double offX = Math.abs(later[0] - (craft.seat.seatX + 0.5));
        double offZ = Math.abs(later[2] - (craft.seat.seatZ + 0.5));
        String evidence = evidence(landed, later, craft, cowId) + " onGround=" + r.bool("playerOnGround")
                + " yaw=" + r.textOr("rotationYaw", "?") + " hasPath=" + r.textOr("hasPath", "?")
                + cowPanicSince(burnedAt, cowId);
        System.out.println("[deck-living] cow" + label + " height=" + height + " offX=" + offX + " offZ="
                + offZ + " along=" + along(landed, later) + evidence);
        requireArranged("the cow must have moved itself, or nothing here is about a mob's own movement"
                + " (it is " + along(landed, later) + " blocks along the deck from where it landed);" + evidence,
                along(landed, later) >= COW_MUST_RUN);
        assertTrue("a cow on a deck must still be standing on something after " + window + " ticks;"
                + evidence, r.bool("playerOnGround"));
        assertTrue("a cow on a deck must not be below its top face: " + height + " blocks from it;"
                + evidence, height >= -AT_REST);
        assertTrue("a cow on a deck must not have been thrown up off it: " + height + " blocks above it;"
                + evidence, height <= 1.0 + AT_REST);
        assertTrue("a cow on a deck must still be over the deck: " + offX + " / " + offZ
                + " blocks from its centre, half-width " + DECK_HALF_WIDTH + ";" + evidence,
                offX <= DECK_HALF_WIDTH && offZ <= DECK_HALF_WIDTH);
    }

    /**
     * The cow's own premise, read off the records since its burn began: how long the fire actually
     * hurt it (a panic dose that ended early leaves the AI nothing to run from), whether the deck
     * let it go during the window (with production's own reason), and whether its held position
     * ever moved between two held ticks. The end read's {@code hasPath} cannot tell a path never
     * granted from one finished; a trajectory whose widest step is float noise can, because a path
     * that was ever followed moves the body that took it.
     */
    private String cowPanicSince(long since, int cowId) throws Exception {
        String id = Integer.toString(cowId);
        java.util.List<String> burns = Events.recordsWhereAll(deckLog.since(since, "living_hurt"),
                "e", id, "damage", "onFire");
        java.util.List<String> releases = Events.recordsWhere(deckLog.since(since, "deck_released"), "e", id);
        java.util.List<String> carried = Events.recordsWhere(deckLog.since(since, "deck_carry"), "e", id);
        double widest = 0.0;
        for (int i = 1; i < carried.size(); i++) {
            double[] a = localOf(carried.get(i - 1));
            double[] b = localOf(carried.get(i));
            if (a != null && b != null) {
                widest = Math.max(widest, Math.hypot(Math.hypot(b[0] - a[0], b[1] - a[1]), b[2] - a[2]));
            }
        }
        return " burns=" + burns + " releases=" + releases + " heldTicks=" + carried.size()
                + " firstLocal=" + (carried.isEmpty() ? "none" : Events.text(carried.get(0), "local"))
                + " lastLocal=" + (carried.isEmpty() ? "none" : Events.text(carried.get(carried.size() - 1), "local"))
                + " widestHeldStep=" + widest;
    }

    /** One deck_carry record's {@code local} position as {x, y, z}, or null when it carries none readable. */
    private static double[] localOf(String record) {
        String local = Events.text(record, "local");
        if (local == null) {
            return null;
        }
        String[] parts = local.split(",");
        if (parts.length != 3) {
            return null;
        }
        try {
            return new double[]{Double.parseDouble(parts[0]), Double.parseDouble(parts[1]),
                    Double.parseDouble(parts[2])};
        } catch (NumberFormatException notANumber) {
            return null;
        }
    }

    /**
     * Set the cow on fire, so that its own AI runs it about the deck. The mark returned is from
     * before the burn: the records since it are the burn's own account - how long the fire actually
     * hurt the cow, and whether its held position ever changed - which is the premise the running
     * verdicts below stand on.
     */
    private long panic(int cowId) throws Exception {
        long mark = deckLog.markInstrumented();
        Reply lit = Reply.of(arrange("stellurgytest entity ignite 0 " + cowId + " " + PANIC_SECONDS).raw());
        requireArranged("the cow must be burning: " + lit, lit.bool("burning"));
        return mark;
    }

    // -- a living body on the OUTER hull stays where it landed ------------------------------------

    /**
     * The craft's velocity while a body lies on its outer hull, blocks per second along world X: over
     * the window the craft moves about ten blocks, twice the deck's width, so a body the hull does not
     * carry ends up over nothing.
     */
    private static final String HULL_FLIGHT_VELOCITY = "2.0 0.0 0.0";

    /** The window must have carried the craft further than its own deck is wide (5 blocks). */
    private static final double HULL_FLIGHT_MIN_TRAVEL = 2.0 * DECK_HALF_WIDTH;

    /** How far off the outer face a stand "on it" may lie. Measured 2026-10-07: 0.0036 resting on the
     *  face; 1.0 with the substrate's ship collision broken (it fell to the next surface, a block on). */
    private static final double ON_THE_OUTER_FACE_BLOCKS = 0.5;

    /**
     * How far a stand lying still on the OUTER hull may move in a window, along the face or across it.
     * Not {@code AT_REST}: that bound is a deck's (the transform's round-trip error on a body the deck
     * holds), and no deck holds a body on the outer hull — the physics substrate collides it, and the
     * tolerance is the significance that substrate itself declares for position differences
     * ({@code EntityCollisionInjector#errorSignificance}, read from it, never copied): a difference
     * below it is not worth correcting, so a tighter bound demands precision the substrate's own
     * contract does not promise. Measured 2026-10-07 on the substrate: along 7.8e-7 hovering and
     * 1.56e-6 flying, across 3e-13; measured 2026-12-15 red: across 1.36e-4 hovering and 7.06e-4
     * flying, both below the declared significance. The smallest real defect, a stand crept along the
     * hull by the since-deleted hull-stand, 0.0063, and the old red witness 0.0096, both stay above
     * the bound, so the gate still catches them.
     */
    private static final double OUTER_HULL_STILL = EntityCollisionInjector.errorSignificance;

    /** Deck-up world Y below which the craft still counts as upside down. Measured 2026-10-07: -0.9999
     *  held at the commanded 180 deg roll. */
    private static final double UPSIDE_DOWN_UP_Y = -0.9;

    /**
     * An armor stand lying on the OUTER hull of an upside-down craft - the underside of its deck,
     * which faces the sky - stays where it landed while the craft hovers.
     *
     * <p>Whatever holds it there is not asserted: on the outer hull a living body keeps world
     * semantics (it is not the deck's), and which mechanism collides it with the hull is the
     * question the readings printed beside the verdict answer.</p>
     */
    @RedWitness(verdict = "must come to rest on it", member = "EntityCollisionInjector#alterEntityMovement",
            at = "final double origDx = dx;", replacedBy = "if (Boolean.TRUE) return null; final double origDx = dx;",
            fails = "a stand put on the hull's outer face must come to rest on it (ship-frame Y 128.0, face 127.0)",
            on = "2026-10-07")
    @NotYetRed(prose = "THE ALONG verdict has not been seen red against the current code, where the outer hull"
            + " is held by {@code EntityCollisionInjector#alterEntityMovement}. The old witness, 2026-10-07, was"
            + " the tree before that change (HEAD fdc813556), where a hull-stand, since deleted, crept the stand"
            + " along the hull: \"a living body on the outer hull must not slide along it: 0.009586752811068293"
            + " blocks\".")
    @Pins("ENT-7")
    @Test
    public void anArmorStandOnTheOuterHullOfAnInvertedCraftStaysWhereItLanded() throws Exception {
        // R11-OK: the outer hull's hold of a living body - the substrate's
        // EntityCollisionInjector#alterEntityMovement; asserted in standOnTheOuterHull.
        standOnTheOuterHull(null);
    }

    /**
     * As above, while the craft flies sideways under the stand.
     */
    @RedWitness(verdict = "must come to rest on it", member = "EntityCollisionInjector#alterEntityMovement",
            at = "final double origDx = dx;", replacedBy = "if (Boolean.TRUE) return null; final double origDx = dx;",
            fails = "a stand put on the hull's outer face must come to rest on it (ship-frame Y 127.9999999999998,"
                    + " face 127.0)", on = "2026-10-07")
    @NotYetRed(prose = "THE ALONG verdict has not been seen red against the current code, where the outer hull"
            + " is held by {@code EntityCollisionInjector#alterEntityMovement}. The old witness, 2026-10-07, was"
            + " the tree before that change (HEAD fdc813556): \"a living body on the outer hull must not slide"
            + " along it: 0.006340703694149852 blocks\".")
    @Pins("ENT-7")
    @Test
    public void anArmorStandOnTheOuterHullOfAFlyingInvertedCraftRidesWithIt() throws Exception {
        // R11-OK: as above, with the craft's carry of the body in flight; asserted in standOnTheOuterHull.
        standOnTheOuterHull(HULL_FLIGHT_VELOCITY);
    }

    // -- one mover per tick: the substrate's carry keeps off a body the deck holds ------------------

    /**
     * The craft's speed once the deck has taken the body, blocks per second along world X, away from
     * where the world support stood. Any non-zero translation makes the substrate's carry of a body
     * associated with the craft non-zero (it moves the body by the craft's own between-tick motion,
     * here 0.05 blocks a tick, five orders above {@link #AT_REST}); slow enough that a body carried
     * twice over the substrate's whole association lifetime (one block) is still on the deck.
     */
    private static final double CARRY_FLIGHT_SPEED = 1.0;

    /** How far below the feet the deck frame looks for a floor, and for world terrain that declines a body ({@code DeckFrameTick.SUPPORT_PROBE}). */
    private static final double DECK_SUPPORT_PROBE = 0.30;

    /**
     * How many ticks the substrate keeps carrying a body after it last touched a hull
     * ({@code VSConfig.ticksToStickToShip}).
     */
    private static final int SUBSTRATE_STICK_TICKS = 20;

    /**
     * How long the substrate's carry is watched from the jump, in server ticks: three times its
     * association lifetime, so the whole stretch in which it would still carry the stand lies inside.
     */
    private static final int CARRY_WINDOW_TICKS = 3 * SUBSTRATE_STICK_TICKS;

    /**
     * The upward velocity the stand leaves the edge with, blocks per tick. At a living body's 0.08
     * blocks/tick^2 and 0.98 drag it rises about six ticks (1.3 blocks) - time for the support to be
     * taken away and the craft to start under it - and is back at the deck after about twelve, inside
     * the substrate's 20 ticks, so the deck takes it in the air with the association still alive.
     */
    private static final double JUMP_MOTION = 0.5;

    /**
     * How far below the deck's top the world support's top is put, in blocks. Inside the deck
     * frame's support probe ({@code DeckFrameTick.SUPPORT_PROBE}, 0.30) - so a body over it is on
     * world terrain and the deck declines it - and above zero, so the body rests on the deck and the
     * substrate collides it with the hull. The support is built to within 1/16 of this (a snow layer
     * is 1/8 high), so its top lies 0.09 to 0.21 below the deck.
     */
    private static final double SUPPORT_BELOW_DECK_TOP = 0.15;

    /**
     * How far off the deck's top face a body may lie when the SUBSTRATE's collision landed it — the
     * world-support straddle's stand, half over the deck, half over a world block the deck frame
     * declined it for (worldTerrain), so the deck's own measured {@code AT_REST} (1.9e-8 on bodies it
     * holds) is not its tolerance. The substrate landed the stand 7.6e-6 above the face (measured
     * 2026-12-15, red against {@code AT_REST}), below the significance its injector declares for
     * position differences — read from it, never copied.
     */
    private static final double SUBSTRATE_LANDING_SLOP = EntityCollisionInjector.errorSignificance;

    /** How far a deck axis may lean off the world's for the craft to count as axis-aligned. */
    private static final double AXIS_ALIGNED = 1.0e-3;

    /** The server's log, read for the substrate carry's own records about the held body. */
    private final Events carryLog =
            new Events(c -> read(c).raw(), ticks -> GameTicks.advanceWorld(client(), 0, ticks), evictionReports());

    /**
     * An armor stand a deck takes is moved by the deck alone from then on: the physics substrate's
     * carry, which moves a body for a while after it last touched a hull, never moves it once the
     * deck holds it - though the substrate had associated it with this craft the moment before, and
     * the craft is flying.
     *
     * <p>The substrate carries a body only while it remembers a hull the body touched, and it forgets
     * one the moment the body's own update ends on something - which a held body's update, run on
     * the deck, does every tick it lies there. So the one state in which the decision can be seen is a
     * body the deck takes IN THE AIR, soon after the substrate collided it with the hull: a mob
     * jumping from a pier onto a deck. Arranged so: the stand stands on the deck's edge with its other
     * half over a world block just below the deck's top, so the deck declines it (a body over world
     * terrain is the world's) and the substrate collides it with the hull; it is given a jump, the
     * block is taken away and the craft flies, and the deck takes it on the way down. Measured
     * 2026-10-17: a body lowered onto a deck from above never gets an association at all (the deck
     * takes it before it touches), and one that steps off the support onto the deck loses it on its
     * first held update, so neither could show the substrate carrying it, held or not.</p>
     *
     * <p>Read where the substrate decides: its per-body carry step and the one call that moves a body
     * ({@code MixinSubstrateCarryEvents}). Not seen here: the client's own copy of the carry
     * ({@code EventsClient}), which moves the client's copy of a body; a player, whose movement the
     * server replays rather than runs; a body boarding from another craft's hull, or from this one's
     * outer hull.</p>
     */
    @RedWitness(member = "DeckFrameTick#mapOut", at = "VSIntegration.suppressShipDrag(entity);", replacedBy = "",
            fails = "a body a deck holds must be moved by the deck alone (C30 ENT-7): the substrate's carry moved"
                    + " the held stand 1 times", on = "2026-10-17")
    @Pins("ENT-7")
    @Test
    @Wait(shape = Wait.Shape.STIMULUS, at = "GameTicks.advance(client(), GameTicks.server(), LAND_TICKS);",
            why = "a tenth of a block at a living body's 0.08 blocks/tick^2 is about two ticks; what a landing"
                    + " leaves depends on which mechanism holds the body, so a link on it would decide by mechanism.")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), CARRY_WINDOW_TICKS);",
            why = "the flight is the dose: the substrate's carry runs every tick of it, and the verdict is over"
                    + " every carry record of the stretch, not a state at its end.")
    public void anArmorStandTheDeckTakesFromAWorldSupportIsNeverCarriedByTheSubstrate() throws Exception {
        Craft craft = buildCraft();
        // The deck's +X and -X edges (5x5, the seat's column 2 blocks from the -X edge), on the row
        // beside the seat's. A craft stands where its physics put it, so an edge is rarely on a block
        // boundary; a world block reaching under the deck would sit inside the hull and the world's
        // collision would shove the craft. So the support goes in the first whole column OUTSIDE an
        // edge, on the side where the gap to it is under half a block, and the stand (half a block
        // wide) is centred over the gap: one half over the deck, the other over the support.
        double[] plusEdge = toWorld(craft, 3.0, 0.0, -0.5);
        double[] oneOut = toWorld(craft, 4.0, 0.0, -0.5);
        requireArranged("the craft must stand axis-aligned, its deck +X along world +X (one block out maps to "
                + (oneOut[0] - plusEdge[0]) + "," + (oneOut[1] - plusEdge[1]) + "," + (oneOut[2] - plusEdge[2]) + ")",
                Math.abs(oneOut[0] - plusEdge[0] - 1.0) <= AXIS_ALIGNED && Math.abs(oneOut[1] - plusEdge[1]) <= AXIS_ALIGNED
                        && Math.abs(oneOut[2] - plusEdge[2]) <= AXIS_ALIGNED);
        double plusGap = Math.ceil(plusEdge[0]) - plusEdge[0];
        int side = plusGap < 0.5 ? 1 : -1;
        double edgeX = side > 0 ? 3.0 : -2.0;
        double[] edgeTop = toWorld(craft, edgeX, 0.0, -0.5);
        double gap = side > 0 ? plusGap : edgeTop[0] - Math.floor(edgeTop[0]);
        requireArranged("one of the deck's X edges must lie under half a block from a block boundary (gap " + gap
                + ")", gap < 0.5);
        int bx = side > 0 ? (int) Math.ceil(edgeTop[0]) : (int) Math.floor(edgeTop[0]) - 1;
        int bz = (int) Math.floor(edgeTop[2]);
        double standX = edgeX + side * gap / 2.0;
        double supportTop = edgeTop[1] - SUPPORT_BELOW_DECK_TOP;
        int y0 = (int) Math.floor(supportTop);
        int layers = (int) Math.round((supportTop - y0) * 8.0);
        // A snow layer of meta m collides m/8 high and needs a solid block under it.
        int stoneY = layers == 8 ? y0 : y0 - 1;
        String snow = layers == 0 || layers == 8 ? null : "setblock " + bx + " " + y0 + " " + bz
                + " minecraft:snow_layer " + layers;
        arrange("setblock " + bx + " " + stoneY + " " + bz + " minecraft:stone");
        if (snow != null) {
            arrange(snow);
        }
        double builtTop = layers == 8 ? y0 + 1.0 : snow == null ? y0 : y0 + layers / 8.0;
        requireArranged("the world support must stand inside the deck's support probe and below its top (top "
                + builtTop + ", deck top " + edgeTop[1] + ")",
                builtTop < edgeTop[1] && edgeTop[1] - builtTop < DECK_SUPPORT_PROBE);

        long mark = carryLog.markInstrumented();
        double[] at = toWorld(craft, standX, 0.1, -0.5);
        Reply spawned = Reply.of(arrange("stellurgytest entity spawn 0 " + at[0] + " " + at[1] + " " + at[2]
                + " minecraft:armor_stand").raw());
        requireArranged("the armor stand must have been spawned: " + spawned, spawned.boolOr("spawned", false));
        int standId = spawned.integer("entityId");
        String id = String.valueOf(standId);
        GameTicks.advance(client(), GameTicks.server(), LAND_TICKS);
        requireTicked(craft, standId);
        onTheDeckTop(craft, standId, "the deck's edge", SUBSTRATE_LANDING_SLOP);
        String touches = carryLog.since(mark, "entity_touched_ship");
        Events.assertInstrumentRan(touches, "entity_ship_touch_events",
                "the substrate associated the stand with the craft");
        requireArranged("the substrate must have associated the stand with THIS craft as it landed on the edge,"
                + " or it would never carry it, held or not: " + touches,
                Events.anyRecordHasAll(touches, "entity", id, "vsShip", craft.shipId));
        String before = carryLog.since(mark, "substrate_carry_visit");
        requireArranged("the deck must have declined the stand over the world support, or it took a body the"
                + " substrate had never been allowed to carry: " + before,
                Events.recordsWhere(before, "e", id).isEmpty());

        long taken = carryLog.mark();
        double jumpedAt = deckPoint(craft, standId)[3];
        Reply jumped = Reply.of(arrange("stellurgytest entity set-motion 0 " + standId + " 0.0 " + JUMP_MOTION
                + " 0.0").raw());
        requireArranged("the stand must have been given its jump: " + jumped, jumped.ok());
        if (snow != null) {
            arrange("setblock " + bx + " " + y0 + " " + bz + " minecraft:air");
        }
        arrange("setblock " + bx + " " + stoneY + " " + bz + " minecraft:air");
        Reply flown = Reply.of(arrange("stellurgytest vs force-vel-by-id 0 " + craft.shipId + " "
                + (-side * CARRY_FLIGHT_SPEED) + " 0.0 0.0").raw());
        requireArranged("the craft must accept the flight command: " + flown, flown.bool("afcResolved"));
        double shipXBefore = ShipInfo.byId(c -> read(c).raw(), 0, craft.shipId).x;
        GameTicks.advance(client(), GameTicks.server(), CARRY_WINDOW_TICKS);
        double flownX = ShipInfo.byId(c -> read(c).raw(), 0, craft.shipId).x - shipXBefore;
        arrange("stellurgytest vs force-clear-by-id 0 " + craft.shipId);

        String visits = carryLog.since(taken, "substrate_carry_visit");
        String applied = carryLog.since(taken, "substrate_carry_applied");
        Events.assertInstrumentRan(visits, "substrate_carry_events",
                "the substrate's carry never moved the held stand");
        // A quarter of the commanded travel: the craft starts from rest and ramps up (measured 2026-10-17,
        // healthy: 1.70 of 3.0), and all this premise needs is that its pose was moving between ticks.
        double commanded = CARRY_FLIGHT_SPEED * CARRY_WINDOW_TICKS / 20.0;
        requireArranged("the craft must have flown while the stand lay on it (moved " + flownX + " blocks of a"
                + " commanded " + commanded + ")", Math.abs(flownX) >= commanded / 4.0);
        java.util.List<String> heldVisits = Events.recordsWhereAll(visits, "e", id, "heldShip", craft.shipId);
        requireArranged("the deck must have held the stand for most of the window, or a carry it escaped is"
                + " about nothing (held at " + heldVisits.size() + " of " + CARRY_WINDOW_TICKS + " carry steps): "
                + visits, heldVisits.size() >= CARRY_WINDOW_TICKS / 2);
        // The one state in which the substrate would carry a held body: taken by the deck while still in
        // the air, within the substrate's association lifetime of its last touch (the jump) - once a
        // held body's own update ends on the deck, the substrate's own bookkeeping forgets the hull.
        String firstHeld = heldVisits.get(0);
        double heldAfter = Events.number(firstHeld, "ticks") - jumpedAt;
        requireArranged("the deck must have taken the stand in the air, within " + SUBSTRATE_STICK_TICKS
                + " ticks of its jump off the hull (taken " + heldAfter + " ticks after): " + firstHeld,
                "false".equals(Events.text(firstHeld, "onGround")) && heldAfter < SUBSTRATE_STICK_TICKS);

        java.util.List<String> carriedWhileHeld = Events.recordsWhereAll(applied, "e", id, "held", "true");
        System.out.println("[deck-living] substrateCarry heldVisits=" + heldVisits.size() + " carriedWhileHeld="
                + carriedWhileHeld.size() + " flownX=" + flownX + " firstVisit="
                + (heldVisits.isEmpty() ? "none" : heldVisits.get(0)));
        assertTrue("a body a deck holds must be moved by the deck alone (C30 ENT-7): the substrate's carry"
                + " moved the held stand " + carriedWhileHeld.size() + " times: " + carriedWhileHeld,
                carriedWhileHeld.isEmpty());
    }

    // -- an enclosed interior takes a body with nothing under its feet (C8 CREW-C12) ---------------

    /**
     * How long a body let go mid-cavity is given to be taken and seated, in server ticks: a chicken,
     * flapping, falls at about 0.11 blocks a tick at most ((v - 0.08) * 0.98 * 0.6 = v), so the two
     * blocks to a deck take it about twenty ticks; five times that.
     */
    private static final int CAVITY_SETTLE_TICKS = 100;

    /** The highest layer above the deck searched for the roof's underside, in blocks. */
    private static final int ROOF_SEARCH_LAYERS = 8;

    /** The chicken's height, blocks ({@code EntityChicken}'s size): the cavity must take it twice over. */
    private static final double CHICKEN_HEIGHT = 0.7;

    /** The server's log, read for the deck's own record of taking the body. */
    private final Events boardingLog =
            new Events(c -> read(c).raw(), ticks -> GameTicks.advanceWorld(client(), 0, ticks), evictionReports());

    /**
     * A living body let go in the middle of an upside-down craft's enclosed cabin - nothing under
     * its feet, a roof over its head - is taken by the deck and seated on it: it ends standing on
     * the deck, held, against the world's gravity, which pulls it toward the roof.
     *
     * <p>Only the enclosure takes it: it hangs half the cabin's height above the deck, out of reach
     * of the standing probe (0.30 below the feet) and declared by nothing, so the deck that holds it
     * at the end is the interior gate's ({@code DeckBoarding#interiorCandidate}, asked by the deck's
     * admission). Without that gate the world drops it onto the roof's inner face, where in the
     * craft's frame there is no floor beneath it and nothing takes it.</p>
     *
     * <p>A chicken and not an armor stand: upside down, a body's world box hangs from its feet toward
     * the deck while its box in the craft's frame stands up toward the roof, and only a body shorter
     * than half the cabin fits both ways round. Its AI is on - a mob with it off does not move at
     * all - and how it wanders on the deck is not read. Not seen here: a player, whose client admits
     * him; the roofed keep past the deck frame's six-block floor probe.</p>
     */
    @RedWitness(verdict = "must be held by this craft's deck", member = "DeckFrameTick#admissionFor",
            at = "? DeckBoarding.interiorCandidate((EntityLivingBase) entity) : null;", replacedBy = "? null : null;",
            fails = "a body inside an enclosed cabin must be held by this craft's deck even with nothing under its"
                    + " feet (C8 CREW-C12): heldBy=none", on = "2026-10-18")
    @NotYetRed(prose = "the seating verdict: the same inversion stops at the hold verdict before it, the chicken"
            + " lying on the roof's inner face at 3.997 above the deck (2026-10-18).")
    @Pins("CREW-C12")
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.advance(client(), GameTicks.server(), CAVITY_SETTLE_TICKS);",
            why = "where the body comes to rest is a converging value with no announcement of its end; the"
                    + " stretch is spent in full and the body read once after, its own tick count read at both"
                    + " ends to show the world simulated it.")
    public void aChickenLetGoInsideAnInvertedCabinIsSeatedOnTheDeck() throws Exception {
        Craft craft = buildCraft("with-roofed-deck");
        rollTo(craft, 180.0);
        // The cabin's height at the cell one off the seat on each axis, read layer by layer from the
        // deck's top in the craft's subspace: the first block that is not air is the roof's underside.
        int cellX = (int) Math.floor(craft.seat.seatX + 1.5);
        int cellZ = (int) Math.floor(craft.seat.seatZ - 0.5);
        int deckTop = (int) Math.round(craft.seat.seatY);
        int roofAt = -1;
        String column = "";
        for (int k = 0; k < ROOF_SEARCH_LAYERS; k++) {
            Reply block = Reply.of(read("stellurgytest block at 0 " + cellX + " " + (deckTop + k) + " " + cellZ).raw());
            String id = block.textOr("block", "?");
            column += k + "=" + id + " ";
            if (roofAt < 0 && !"minecraft:air".equals(id)) {
                roofAt = k;
            }
        }
        requireArranged("the cabin must be open above the deck and roofed within " + ROOF_SEARCH_LAYERS
                + " blocks, at least twice a chicken high (" + column + ")", roofAt >= 2.0 * CHICKEN_HEIGHT + 0.1);
        double feet = roofAt / 2.0;

        long mark = boardingLog.markInstrumented();
        double[] at = toWorld(craft, 1.5, feet, -0.5);
        Reply spawned = Reply.of(arrange("stellurgytest vs drop-living 0 minecraft:chicken " + at[0] + " " + at[1]
                + " " + at[2] + " ai").raw());
        requireArranged("the chicken must have been spawned: " + spawned, spawned.boolOr("found", false));
        int chickenId = spawned.integer("entityId");
        double[] first = deckPoint(craft, chickenId);
        // Upside down its world box hangs CHICKEN_HEIGHT from its feet toward the deck, which also puts
        // the feet past the standing probe's 0.30.
        requireArranged("the chicken must hang mid-cabin, its world box clear of the deck and out of the standing"
                + " probe's reach (deck-frame height above the deck " + (first[1] - craft.seat.seatY) + ")",
                first[1] - craft.seat.seatY > CHICKEN_HEIGHT && first[1] - craft.seat.seatY + CHICKEN_HEIGHT < roofAt);
        GameTicks.advance(client(), GameTicks.server(), CAVITY_SETTLE_TICKS);
        requireTicked(craft, chickenId);
        double[] settled = deckPoint(craft, chickenId);
        simulatedBetween(first, settled, CAVITY_SETTLE_TICKS);
        Reply held = Reply.of(read("stellurgytest vs player-ship-data 0 " + chickenId + " " + craft.shipId).raw());
        requireArranged("the craft must still be upside down (deck-up world Y " + deckUpY(craft) + ")",
                deckUpY(craft) < UPSIDE_DOWN_UP_Y);

        String claims = boardingLog.since(mark, "interior_claimed");
        String entered = boardingLog.since(mark, "deck_entered");
        System.out.println("[deck-living] cabin roofAt=" + roofAt + " letGoAt=" + (first[1] - craft.seat.seatY)
                + " settledAt=" + (settled[1] - craft.seat.seatY) + " heldBy=" + held.textOr("deckHeldBy", "none")
                + " interiorClaims=" + Events.recordsWhere(claims, "e", String.valueOf(chickenId)).size()
                + " entered=" + Events.recordsWhere(entered, "e", String.valueOf(chickenId)));
        assertTrue("a body inside an enclosed cabin must be held by this craft's deck even with nothing under its"
                + " feet (C8 CREW-C12): heldBy=" + held.textOr("deckHeldBy", "none") + " " + held,
                craft.shipId.equals(held.textOr("deckHeldBy", null)));
        assertTrue("the deck's gravity must seat it on the deck, against the world's (deck-frame height above"
                + " the deck " + (settled[1] - craft.seat.seatY) + ", the roof's underside at " + roofAt + ")",
                Math.abs(settled[1] - craft.seat.seatY) <= AT_REST);
    }

    // -- a medium aboard is the craft's; only another owner ends a hold (C30 ENT-1, R4) ------------

    /**
     * How long a held body is watched in a medium or a state, in server ticks. Which states end a
     * hold is judged on every update of the body, so a state that ends it does so on the body's first
     * update in it; three seconds also outlasts the levitation dose below.
     */
    private static final int MEDIUM_WINDOW_TICKS = 60;

    /** The levitation dose, ticks: about 1.8 blocks of rise, inside the deck frame's six-block floor probe. */
    private static final int LEVITATION_TICKS = 40;

    /** The cell of the deck the medium cases use, from the seat's corner: one off the seat on each axis. */
    private static final double MEDIUM_CELL_DX = 1.5;
    private static final double MEDIUM_CELL_DZ = -0.5;

    /**
     * Put a living body of {@code type} on the medium cases' deck cell and gate that the deck holds it
     * there - the positive precondition every "it stays held" verdict below needs.
     */
    private int heldOnTheMediumCell(Craft craft, String type) throws Exception {
        int id = putOnDeck(craft, type, MEDIUM_CELL_DX, MEDIUM_CELL_DZ);
        Reply r = Reply.of(read("stellurgytest vs player-ship-data 0 " + id + " " + craft.shipId).raw());
        requireArranged("the deck must hold the " + type + " before the medium is introduced: " + r,
                craft.shipId.equals(r.textOr("deckHeldBy", null)));
        return id;
    }

    /** Premise: a deck took body {@code id} at some point since {@code mark} (the deck frame's own record). */
    private void requireTakenSince(int id, long mark) throws Exception {
        String entered = boardingLog.since(mark, "deck_entered");
        requireArranged("a deck must have taken the body, or \"it was never let go\" is about nothing: " + entered,
                !Events.recordsWhere(entered, "e", String.valueOf(id)).isEmpty());
    }

    /** The subspace block cell the medium cases use, at {@code layer} blocks from the deck's top. */
    private int[] mediumCell(Craft craft, int layer) {
        return new int[]{(int) Math.floor(craft.seat.seatX + MEDIUM_CELL_DX),
                (int) Math.round(craft.seat.seatY) + layer, (int) Math.floor(craft.seat.seatZ + MEDIUM_CELL_DZ)};
    }

    /** One block id at a subspace or world cell. */
    private String blockAt(int[] cell) throws Exception {
        return Reply.of(read("stellurgytest block at 0 " + cell[0] + " " + cell[1] + " " + cell[2]).raw())
                .textOr("block", "?");
    }

    /**
     * Verdict: since {@code mark} - taken while the deck held the body - no deck has let it go. The
     * window is spent by the caller; the release record is the deck frame's own, written at the one
     * place a hold ends.
     */
    private void assertNeverLetGo(Craft craft, int id, long mark, String clause) throws Exception {
        requireTicked(craft, id);
        String released = boardingLog.since(mark, "deck_released");
        Events.assertInstrumentRan(released, "deck_capture_events", "the deck never let the body go");
        java.util.List<String> mine = Events.recordsWhere(released, "e", String.valueOf(id));
        Reply now = Reply.of(read("stellurgytest vs player-ship-data 0 " + id + " " + craft.shipId).raw());
        System.out.println("[deck-living] medium releases=" + mine + " now=" + now);
        assertTrue(clause + ": the deck let the body go " + mine, mine.isEmpty());
    }

    /**
     * A body in the craft's own water stays held: S's water acts on it in S's frame, through its own
     * update. Arranged as a one-block pool sunk into the deck - water where a deck block was, stone
     * under it, the deck's own blocks around it - so it cannot spread.
     */
    @RedWitness(member = "DeckBoarding#excludedStateOf", at = "if (entity.isRiding() || entity.isElytraFlying()) {",
            replacedBy = "if (entity.isRiding() || entity.isElytraFlying() || entity.isInWater()) {",
            fails = "a body in the craft's own water must stay held (C30 ENT-1, R4): the deck let the body go",
            on = "2026-10-19")
    @Pins("ENT-1")
    @Test
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), MEDIUM_WINDOW_TICKS);",
            why = "the stretch is the dose: the hold is judged on every update in the water, and the verdict is"
                    + " over every release record of it.")
    public void anArmorStandInAPoolAboardStaysHeld() throws Exception {
        Craft craft = buildCraft();
        int[] pool = mediumCell(craft, -1);
        int[] floor = mediumCell(craft, -2);
        arrange("setblock " + floor[0] + " " + floor[1] + " " + floor[2] + " minecraft:stone");
        arrange("setblock " + pool[0] + " " + pool[1] + " " + pool[2] + " minecraft:water");
        requireArranged("the pool must be water over stone (" + blockAt(pool) + " over " + blockAt(floor) + ")",
                "minecraft:water".equals(blockAt(pool)) && "minecraft:stone".equals(blockAt(floor)));
        // Marked BEFORE the stand lands: it lands in the water, so a release on landing is the defect.
        long mark = boardingLog.markInstrumented();
        int id = putOnDeck(craft, "minecraft:armor_stand", MEDIUM_CELL_DX, MEDIUM_CELL_DZ);
        GameTicks.advance(client(), GameTicks.server(), MEDIUM_WINDOW_TICKS);
        requireTakenSince(id, mark);
        assertNeverLetGo(craft, id, mark, "a body in the craft's own water must stay held (C30 ENT-1, R4)");
    }

    /** A body on the craft's own ladder stays held: S's ladder acts on it in S's frame. */
    @NotYetRed(prose = "green before the R4 change as after it (measured 2026-10-19): the old exclusion asked"
            + " {@code isOnLadder} at the body's WORLD position, where the craft's ladder is not, so it never let a"
            + " body on a craft's ladder go. No plausible regression of our code reaches this verdict; it stands as"
            + " the measurement that a ladder aboard is the craft's.")
    @Pins("ENT-1")
    @Test
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), MEDIUM_WINDOW_TICKS);",
            why = "the stretch is the dose: the hold is judged on every update on the ladder.")
    public void anArmorStandOnALadderAboardStaysHeld() throws Exception {
        Craft craft = buildCraft();
        int[] ladder = mediumCell(craft, 0);
        int[] wall = {ladder[0] + 1, ladder[1], ladder[2]};
        arrange("setblock " + wall[0] + " " + wall[1] + " " + wall[2] + " minecraft:stone");
        // Facing west (meta 4): its back against the stone at +X.
        arrange("setblock " + ladder[0] + " " + ladder[1] + " " + ladder[2] + " minecraft:ladder 4");
        requireArranged("the ladder must stand on the deck against its wall (" + blockAt(ladder) + " beside "
                + blockAt(wall) + ")", "minecraft:ladder".equals(blockAt(ladder)) && "minecraft:stone".equals(blockAt(wall)));
        // Marked BEFORE the stand lands: it lands on the ladder, so a release on landing is the defect.
        long mark = boardingLog.markInstrumented();
        int id = putOnDeck(craft, "minecraft:armor_stand", MEDIUM_CELL_DX, MEDIUM_CELL_DZ);
        GameTicks.advance(client(), GameTicks.server(), MEDIUM_WINDOW_TICKS);
        requireTakenSince(id, mark);
        assertNeverLetGo(craft, id, mark, "a body on the craft's own ladder must stay held (C30 ENT-1, R4)");
    }

    /** A levitating body stays held: levitation runs in S's frame, along the deck's up. */
    @RedWitness(member = "DeckBoarding#excludedStateOf", at = "if (entity.isRiding() || entity.isElytraFlying()) {",
            replacedBy = "if (entity.isRiding() || entity.isElytraFlying()"
                    + " || entity.isPotionActive(net.minecraft.init.MobEffects.LEVITATION)) {",
            fails = "a levitating body must stay held (C30 ENT-1, R4): the deck let the body go", on = "2026-10-19")
    @Pins("ENT-1")
    @Test
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), MEDIUM_WINDOW_TICKS);",
            why = "the stretch is the dose: the hold is judged on every update while the effect runs.")
    public void aCowLevitatingOnADeckStaysHeld() throws Exception {
        Craft craft = buildCraft();
        int id = heldOnTheMediumCell(craft, "minecraft:cow");
        long mark = boardingLog.markInstrumented();
        Reply effect = Reply.of(arrange("stellurgytest entity add-effect 0 " + id + " minecraft:levitation "
                + LEVITATION_TICKS).raw());
        requireArranged("the cow must be levitating: " + effect, effect.bool("active"));
        GameTicks.advance(client(), GameTicks.server(), MEDIUM_WINDOW_TICKS);
        assertNeverLetGo(craft, id, mark, "a levitating body must stay held (C30 ENT-1, R4)");
    }

    /** A body with no gravity stays held: it runs in S's frame, keeping the deck's orientation. */
    @RedWitness(member = "DeckBoarding#excludedStateOf", at = "if (entity.isRiding() || entity.isElytraFlying()) {",
            replacedBy = "if (entity.isRiding() || entity.isElytraFlying() || entity.hasNoGravity()) {",
            fails = "a body with no gravity must stay held (C30 ENT-1, R4): the deck let the body go", on = "2026-10-19")
    @Pins("ENT-1")
    @Test
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), MEDIUM_WINDOW_TICKS);",
            why = "the stretch is the dose: the hold is judged on every update with no gravity.")
    public void anArmorStandWithNoGravityOnADeckStaysHeld() throws Exception {
        Craft craft = buildCraft();
        int id = heldOnTheMediumCell(craft, "minecraft:armor_stand");
        long mark = boardingLog.markInstrumented();
        Reply off = Reply.of(arrange("stellurgytest entity set-no-gravity 0 " + id + " true").raw());
        requireArranged("the stand must have no gravity: " + off, off.bool("hasNoGravity"));
        GameTicks.advance(client(), GameTicks.server(), MEDIUM_WINDOW_TICKS);
        assertNeverLetGo(craft, id, mark, "a body with no gravity must stay held (C30 ENT-1, R4)");
    }

    /**
     * World water where the body stands in the WORLD: one source block at the cell the held body's world
     * position falls in, on {@code craft}, which hovers. Returns that world cell, for its removal.
     */
    private int[] worldWaterAt(Craft craft, int id) throws Exception {
        Reply r = Reply.of(read("stellurgytest vs player-ship-data 0 " + id + " " + craft.shipId).raw());
        int[] cell = {(int) Math.floor(r.number("playerX")), (int) Math.floor(r.number("playerY") + 0.1),
                (int) Math.floor(r.number("playerZ"))};
        arrange("setblock " + cell[0] + " " + cell[1] + " " + cell[2] + " minecraft:water");
        requireArranged("a world water source must stand where the body is in the world (" + blockAt(cell) + ")",
                "minecraft:water".equals(blockAt(cell)));
        return cell;
    }

    /**
     * World water acts on a held body where the craft does not enclose it: an armor stand on an OPEN
     * deck that the world's water reaches is let go to the world, reason {@code worldMedium}.
     */
    @RedWitness(verdict = "must be let go to the world", member = "DeckFrameTick#runInDeckFrame",
            at = "if (DeckBoarding.worldMediumReaches(entity, shipId, local)) {", replacedBy = "if (Boolean.FALSE) {",
            fails = "a held body the world's water reaches on an open deck must be let go to the world (C30 ENT-1, R4)",
            on = "2026-10-19")
    @RedWitness(verdict = "must not be taken back", member = "DeckFrameTick#admissionFor",
            at = "if (DeckBoarding.worldMediumReaches(entity, shipId, local)) {", replacedBy = "if (Boolean.FALSE) {",
            fails = "a body let go to the world's water must not be taken back while the water still reaches it:"
                    + " released 66 times, taken again 66 times", on = "2026-10-19")
    @Pins("ENT-1")
    @Test
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), MEDIUM_WINDOW_TICKS);",
            why = "the stretch is the dose: the body stands in the world's water for all of it, and the verdict"
                    + " reads every release record of it.")
    public void anArmorStandOnAnOpenDeckInTheWorldsWaterIsLetGoToTheWorld() throws Exception {
        Craft craft = buildCraft();
        int id = heldOnTheMediumCell(craft, "minecraft:armor_stand");
        long mark = boardingLog.markInstrumented();
        int[] water = worldWaterAt(craft, id);
        try {
            GameTicks.advance(client(), GameTicks.server(), MEDIUM_WINDOW_TICKS);
            requireTicked(craft, id);
            String released = boardingLog.since(mark, "deck_released");
            Events.assertInstrumentRan(released, "deck_capture_events", "the deck let the body go to the world");
            java.util.List<String> mine = Events.recordsWhereAll(released, "e", String.valueOf(id),
                    "reason", "worldMedium");
            System.out.println("[deck-living] worldWaterOpen releases=" + Events.recordsWhere(released, "e",
                    String.valueOf(id)));
            assertTrue("a held body the world's water reaches on an open deck must be let go to the world"
                    + " (C30 ENT-1, R4): " + released, !mine.isEmpty());
            // Let go means STAYS let go: a deck that takes it straight back and lets it go again is
            // two owners fighting over it every tick, not a hand-over.
            String retaken = boardingLog.since(mark, "deck_entered");
            java.util.List<String> again = Events.recordsWhere(retaken, "e", String.valueOf(id));
            assertTrue("a body let go to the world's water must not be taken back while the water still reaches"
                    + " it: released " + Events.recordsWhere(released, "e", String.valueOf(id)).size()
                    + " times, taken again " + again.size() + " times", again.isEmpty());
        } finally {
            arrange("setblock " + water[0] + " " + water[1] + " " + water[2] + " minecraft:air");
        }
    }

    /**
     * Under the craft's roof the world's water does not reach a held body: an armor stand on a cabin's
     * deck, where the world has water, stays held.
     */
    @RedWitness(member = "DeckBoarding#worldMediumReaches",
            at = "return !DeckFrameTick.craftCovers(entity.world, entity, local[0], local[1], local[2]);",
            replacedBy = "return true;",
            fails = "a body under the craft's roof must stay held where the world has water (C30 ENT-1, R4)",
            on = "2026-10-19")
    @Pins("ENT-1")
    @Test
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), MEDIUM_WINDOW_TICKS);",
            why = "the stretch is the dose: the body stands where the world has water for all of it.")
    public void anArmorStandUnderTheCraftsRoofWhereTheWorldHasWaterStaysHeld() throws Exception {
        Craft craft = buildCraft("with-roofed-deck");
        int id = heldOnTheMediumCell(craft, "minecraft:armor_stand");
        long mark = boardingLog.markInstrumented();
        int[] water = worldWaterAt(craft, id);
        try {
            GameTicks.advance(client(), GameTicks.server(), MEDIUM_WINDOW_TICKS);
            assertNeverLetGo(craft, id, mark, "a body under the craft's roof must stay held where the world has"
                    + " water (C30 ENT-1, R4)");
        } finally {
            arrange("setblock " + water[0] + " " + water[1] + " " + water[2] + " minecraft:air");
        }
    }

    /** Server ticks for the deck to let go of a body falling out through a hole in it: a deadline on the record. */
    private static final int HOLE_RELEASE_LINK_TICKS = 200;

    /**
     * The release record's height resolution, blocks: it is written to six significant figures
     * ({@code TestTrace.fmt}), so a world height under 10 000 is rounded to 0.01 at worst. A body let go
     * just past the craft's bottom may read up to this above it; one let go at the hole reads a whole
     * deck block or more above it.
     */
    private static final double RELEASE_HEIGHT_RESOLUTION = 0.01;

    /**
     * A living body under a craft's roof is not let go for want of a floor while it is still inside
     * the craft: a chicken standing on a cabin's deck when the deck block under it is taken away falls
     * through the hole and is released only once it has left the craft's block region - never at the
     * hole, where no floor lies within the deck frame's six-block probe below it.
     *
     * <p>The decision is the keep's second branch, {@code DeckBoarding#deckMayKeep}: inside the craft's
     * own block region under a roof. Upright, so the world's gravity and the deck's pull the same way and
     * the fall is the chicken's own. Read from the deck frame's release record, whose height says where
     * it was let go. Not seen here: a body that stays inside a roofed cavity taller than the probe, which
     * no fixture builds; a player.</p>
     */
    @RedWitness(member = "DeckBoarding#deckMayKeep", at = "&& hasRoofAboveAt(entity, shipId, local);",
            replacedBy = "&& false;",
            fails = "a body under the craft's roof must not be let go for want of a floor while it is inside the"
                    + " craft (C8 CREW-C12)", on = "2026-10-18")
    @Pins("CREW-C12")
    @Test
    @Wait(shape = Wait.Shape.STIMULUS, at = "GameTicks.advance(client(), GameTicks.server(), LAND_TICKS);",
            why = "a tenth of a block at a living body's 0.08 blocks/tick^2 is about two ticks; the hold that"
                    + " follows is read as a premise.")
    public void aChickenFallingThroughAHoleInACabinDeckIsHeldUntilItLeavesTheCraft() throws Exception {
        Craft craft = buildCraft("with-roofed-deck");
        Reply spot = Reply.of(read("stellurgytest vs deck-spot 0 id " + craft.shipId).raw());
        requireArranged("the deck must have a free cell beside the seat: " + spot, spot.ok());
        int cx = spot.integer("subX");
        int cy = spot.integer("subY");
        int cz = spot.integer("subZ");
        int regionBottom = cy - spot.integer("offY");
        // The column through the cell: the deck block under it, nothing below it down to the region's
        // bottom, and a roof above - read whole, then judged.
        String under = "";
        boolean clearBelow = true;
        for (int y = cy - 2; y >= regionBottom; y--) {
            String id = Reply.of(read("stellurgytest block at 0 " + cx + " " + y + " " + cz).raw()).textOr("block", "?");
            under += y + "=" + id + " ";
            clearBelow &= "minecraft:air".equals(id);
        }
        String deckBlock = Reply.of(read("stellurgytest block at 0 " + cx + " " + (cy - 1) + " " + cz).raw())
                .textOr("block", "?");
        String above = "";
        boolean roofed = false;
        for (int k = 1; k <= ROOF_SEARCH_LAYERS; k++) {
            String id = Reply.of(read("stellurgytest block at 0 " + cx + " " + (cy + k) + " " + cz).raw()).textOr("block", "?");
            above += (cy + k) + "=" + id + " ";
            roofed |= !"minecraft:air".equals(id);
        }
        requireArranged("the cell must stand on a deck block, over nothing down to the craft's bottom (layer "
                + regionBottom + "), under a roof: deck " + deckBlock + "; below " + under + "; above " + above,
                !"minecraft:air".equals(deckBlock) && clearBelow && roofed && regionBottom < cy - 1);

        double dx = cx + 0.5 - craft.seat.seatX;
        double dz = cz + 0.5 - craft.seat.seatZ;
        double[] at = toWorld(craft, dx, 0.1, dz);
        Reply spawned = Reply.of(arrange("stellurgytest vs drop-living 0 minecraft:chicken " + at[0] + " " + at[1]
                + " " + at[2] + " ai").raw());
        requireArranged("the chicken must have been spawned: " + spawned, spawned.boolOr("found", false));
        int chickenId = spawned.integer("entityId");
        GameTicks.advance(client(), GameTicks.server(), LAND_TICKS);
        requireTicked(craft, chickenId);
        Reply before = Reply.of(read("stellurgytest vs player-ship-data 0 " + chickenId + " " + craft.shipId).raw());
        requireArranged("the deck must hold the chicken standing on it before the hole opens: " + before,
                craft.shipId.equals(before.textOr("deckHeldBy", null)));

        long mark = boardingLog.markInstrumented();
        arrange("setblock " + cx + " " + (cy - 1) + " " + cz + " minecraft:air");
        String released = boardingLog.awaitField(mark, "deck_released", "e", chickenId,
                "the chicken falls out through the hole, so the deck must let it go at some point",
                HOLE_RELEASE_LINK_TICKS);
        String release = Events.recordsWhere(released, "e", String.valueOf(chickenId)).get(0);
        requireArranged("the craft must still stand upright (deck-up world Y " + deckUpY(craft) + ")",
                deckUpY(craft) > 1.0 - DECK_UP_Y_TOLERANCE);
        double deckTopWorld = toWorld(craft, dx, 0.0, dz)[1];
        double letGoAt = Events.number(release, "y") - deckTopWorld;
        double bottomAt = regionBottom - craft.seat.seatY;
        System.out.println("[deck-living] hole letGoAt=" + letGoAt + " regionBottom=" + bottomAt + " release=" + release);
        assertTrue("a body under the craft's roof must not be let go for want of a floor while it is inside the"
                + " craft (C8 CREW-C12): let go " + letGoAt + " from the deck's top, the craft's bottom at "
                + bottomAt + ": " + release, letGoAt <= bottomAt + RELEASE_HEIGHT_RESOLUTION);
    }

    @Wait(shape = Wait.Shape.STIMULUS, at = "GameTicks.advance(client(), GameTicks.server(), LAND_TICKS);",
            why = "a tenth of a block at a living body's 0.08 blocks/tick^2 is about two ticks.")
    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.advance(client(), GameTicks.server(), REST_WINDOW_TICKS);",
            why = "between `landed` above and `later` below, whose difference is asserted; flying, it is also the"
                    + " EXPERIMENT, the flight being the dose.")
    private void standOnTheOuterHull(String velocity) throws Exception {
        Craft craft = buildCraft();
        rollTo(craft, 180.0);
        // The middle of the deck's -Z edge: its column holds nothing below the deck, and neither do
        // its neighbours' (the with-pilot-deck fixture hangs its motors under the four corners, its
        // engines and tanks on the seat's row and its reaction wheel beside the seat at +Z), so on the
        // inverted craft the outer face over this cell is the deck block's underside, at ship-frame
        // Y seatY - 1.
        double face = craft.seat.seatY - 1.0;
        double[] at = toWorld(craft, 0.5, -1.0, -1.5);
        Reply spawned = Reply.of(arrange("stellurgytest vs drop-living 0 minecraft:armor_stand " + at[0] + " "
                + (at[1] + 0.1) + " " + at[2]).raw());
        requireArranged("the armor stand must have been spawned: " + spawned, spawned.boolOr("found", false));
        int standId = spawned.integer("entityId");
        GameTicks.advance(client(), GameTicks.server(), LAND_TICKS);
        requireTicked(craft, standId);
        double[] landed = deckPoint(craft, standId);
        Reply rest = Reply.of(read("stellurgytest vs player-ship-data 0 " + standId + " " + craft.shipId).raw());
        double gap = face - landed[1];
        // On THIS face and no other: the next surface in any direction is a block away. A VERDICT, not
        // an arrangement: it was spawned a tenth of a block over the face, so the hull taking it and
        // holding it there is the subject - a face that lets it through has failed before the window.
        assertTrue("a stand put on the hull's outer face must come to rest on it (ship-frame Y "
                + landed[1] + ", face " + face + "): " + rest,
                rest.bool("playerOnGround") && Math.abs(gap) < ON_THE_OUTER_FACE_BLOCKS);

        double shipXBefore = ShipInfo.byId(c -> read(c).raw(), 0, craft.shipId).x;
        if (velocity != null) {
            Reply flown = Reply.of(arrange("stellurgytest vs force-vel-by-id 0 " + craft.shipId + " " + velocity).raw());
            requireArranged("the craft must accept the flight command: " + flown, flown.bool("afcResolved"));
        }
        GameTicks.advance(client(), GameTicks.server(), REST_WINDOW_TICKS);
        double[] later = deckPoint(craft, standId);
        simulatedBetween(landed, later, REST_WINDOW_TICKS);
        double flownX = ShipInfo.byId(c -> read(c).raw(), 0, craft.shipId).x - shipXBefore;
        String evidence = evidence(landed, later, craft, standId) + " gap=" + gap + " craftMovedX=" + flownX;
        System.out.println("[deck-living] hull" + (velocity == null ? "Static" : "Flying") + " along="
                + along(landed, later) + " across=" + across(landed, later) + evidence);
        requireArranged("the craft must still be upside down (deck-up world Y " + deckUpY(craft) + ")",
                deckUpY(craft) < UPSIDE_DOWN_UP_Y);
        if (velocity != null) {
            requireArranged("the craft must have flown further than its deck is wide while the stand lay"
                    + " on it;" + evidence, Math.abs(flownX) > HULL_FLIGHT_MIN_TRAVEL);
        }
        arrange("stellurgytest vs force-clear-by-id 0 " + craft.shipId);
        assertTrue("a living body on the outer hull must stay on it: " + across(landed, later)
                + " blocks off where it lay;" + evidence, across(landed, later) <= OUTER_HULL_STILL);
        assertTrue("a living body on the outer hull must not slide along it: " + along(landed, later)
                + " blocks;" + evidence, along(landed, later) <= OUTER_HULL_STILL);
    }

    /** The rail's ring, in cells from the seat's: one past the deck's own cells, which run to two. */
    private static final int RAIL_RING = 3;

    /**
     * Rail the 5x5 deck with fence two high, one cell outside its edge, so a mob running about it stays on it:
     * the deck has no rail of its own, and a burning cow left to its AI walked off the open edge in 2 of 4 runs
     * (measured 2026-10-21, 3.0 and 4.0 off the centre against a half-width of 2.5, let go to the world as the
     * hold should). Outside the edge, not on it: a rail on the deck's own rim left the cow seven cells and it
     * did not run (0.07 along the deck, measured the same day). Two high because a cow standing on the flight
     * computer, a block up, jumps 1.25 and would clear one fence's 1.5. Laid with vanilla's {@code keep}, which
     * fills air only; premise: no rail cell is left open on either course.
     */
    private void railTheDeck(Craft craft) throws Exception {
        int x0 = (int) Math.floor(craft.seat.seatX), y0 = (int) Math.floor(craft.seat.seatY),
                z0 = (int) Math.floor(craft.seat.seatZ);
        int r = RAIL_RING;
        for (int y = y0; y <= y0 + 1; y++) {
            arrange("fill " + (x0 - r) + " " + y + " " + (z0 - r) + " " + (x0 + r) + " " + y + " " + (z0 - r)
                    + " minecraft:fence 0 keep");
            arrange("fill " + (x0 - r) + " " + y + " " + (z0 + r) + " " + (x0 + r) + " " + y + " " + (z0 + r)
                    + " minecraft:fence 0 keep");
            arrange("fill " + (x0 - r) + " " + y + " " + (z0 - r + 1) + " " + (x0 - r) + " " + y + " " + (z0 + r - 1)
                    + " minecraft:fence 0 keep");
            arrange("fill " + (x0 + r) + " " + y + " " + (z0 - r + 1) + " " + (x0 + r) + " " + y + " " + (z0 + r - 1)
                    + " minecraft:fence 0 keep");
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.abs(dx) == r || Math.abs(dz) == r) {
                        Reply cell = read("stellurgytest block at 0 " + (x0 + dx) + " " + y + " " + (z0 + dz));
                        requireArranged("the deck's rail must be closed, or a running mob can leave it: " + cell,
                                !"minecraft:air".equals(cell.textOr("block", "minecraft:air")));
                    }
                }
            }
        }
    }

    /**
     * Put a living body of {@code type} a tenth of a block above the deck cell {@code (dx, dz)} from
     * the seat, and give it time to land. A STIMULUS of fixed length, for the same reason as the item
     * drop: what a landing leaves behind depends on which mechanism holds the body, so a link on it
     * would decide the verdict by mechanism. Every caller follows it with a reading of where it is.
     */
    @Wait(shape = Wait.Shape.STIMULUS, at = "GameTicks.advance(client(), GameTicks.server(), LAND_TICKS);",
            why = "a tenth of a block at a living body's 0.08 blocks/tick^2 is about two ticks.")
    private int putOnDeck(Craft craft, String type, double dx, double dz) throws Exception {
        double[] at = toWorld(craft, dx, 0.1, dz);
        // A mob through drop-living, with its AI left ON: the plain spawn verb leaves an animal to
        // the harness's spawn-animals=false, which vanilla enforces by killing it on its first
        // update, and drop-living's default switches the AI off, which stops all its movement.
        Reply spawned = Reply.of(type.equals("minecraft:armor_stand")
                ? arrange("stellurgytest entity spawn 0 " + at[0] + " " + at[1] + " " + at[2] + " " + type).raw()
                : arrange("stellurgytest vs drop-living 0 " + type + " " + at[0] + " " + at[1] + " " + at[2]
                        + " ai").raw());
        requireArranged("the " + type + " must have been spawned: " + spawned,
                spawned.boolOr("spawned", false) || spawned.boolOr("found", false));
        int id = spawned.integer("entityId");
        GameTicks.advance(client(), GameTicks.server(), LAND_TICKS);
        requireTicked(craft, id);
        if (!type.equals("minecraft:armor_stand")) {
            Reply mob = Reply.of(read("stellurgytest vs player-ship-data 0 " + id + " " + craft.shipId).raw());
            requireArranged("the " + type + "'s AI must be running, or it does not move itself at all and"
                    + " reads still on anything: " + mob, !mob.bool("aiDisabled"));
            System.out.println("[deck-living] mobLanded yaw=" + mob.textOr("rotationYaw", "?"));
        }
        return id;
    }

    // -- what a body aboard feels when the craft has no gravity of its own -------------------------

    /**
     * Vanilla's own damping of a living body's sideways motion each tick after its move, on an iron
     * floor: the block's slipperiness times 0.91 ({@code EntityLivingBase.travel}). Iron keeps
     * {@code Block}'s default slipperiness, 0.6 — only ice, packed ice and slime set another — and the
     * pilot-deck fixture lays its deck in iron, which {@link #requireIronUnder} checks where it is used.
     * Taken in float, as vanilla computes it.
     */
    private static final double IRON_FRICTION = 0.6F * 0.91F;

    /** One g, as vanilla pulls a living body: blocks per tick per tick ({@code EntityLivingBase.travel}). */
    private static final double ONE_G = 0.08;

    /** How far a measured slide may be from the one the clause predicts, as a fraction of it. */
    private static final double SLIDE_TOLERANCE = 0.02;

    /** The roll the downhill scenarios hold the deck at: steep enough to slide, shallow enough to stay grounded. */
    private static final double SLIDE_ROLL_DEG = 30.0;

    /**
     * Ticks a body sliding on the deck is left before the window opens. Its step converges on the steady
     * one as the friction to the n-th power: after 10 ticks 0.546^10 = 2.4e-3 of the start is left, an
     * eighth of {@link #SLIDE_TOLERANCE}.
     */
    private static final int SLIDE_SETTLE_TICKS = 10;

    /** The window a sliding body is measured over, in server ticks: about half a block at one g. */
    private static final int SLIDE_WINDOW_TICKS = 10;

    /**
     * The initial climbing stimulus. The verdict integrates the transient from its measured starting
     * velocity, rather than assuming that this dose has established a steady slide.
     */
    private static final int CLIMB_SETTLE_TICKS = 8;

    /**
     * Where across the deck a sliding stand starts, from the seat: the uphill side. Rolled +30 degrees about
     * X the world's down runs toward +Z on the deck, so a stand put at -1.8 has four blocks of iron ahead of
     * it before the deck's edge at +2.5 less its own half-width.
     */
    private static final double UPHILL_DZ = -1.8;

    /** Deadline for an overturned deck to let go of a body that falls away from it: a link, not a dose. */
    private static final int RELEASE_LINK_TICKS = 100;

    /**
     * The climb the craft is told to reach, in blocks per WALL second: well above what it gets to in the
     * scenario's few dozen ticks. The acceleration is observed on every tick; thrust saturation does
     * not imply that it is constant.
     */
    private static final double CLIMB_COMMAND = 80.0;

    /** Wall seconds per tick: the physics engine's velocities are per wall second ({@code VSBridge}). */
    private static final double SECONDS_PER_TICK = 0.05;

    /**
     * Pins C8 CREW-C5 (no built-in ship gravity): a craft hovering in a world of one g, rolled 30 degrees,
     * with gravity of its own nowhere. The world's gravity, turned into the deck's frame, has a share
     * ALONG the deck of {@code sin(roll)} g, so a stand on it slides downhill — as vanilla slides a
     * living body on iron under that pull: a steady step of {@code f·a/(1−f)} a tick, {@code a} the pull
     * along the deck and {@code f} the iron's damping. The prediction is computed from the deck's
     * attitude measured in the window, and its direction too.
     *
     * <p>Control, on the same craft and the same stand: with built-in gravity, before the switch, the
     * stand rests ({@link #AT_REST}). Does not see the thrust term ({@code a_ship}): the craft hovers.
     * Does not see a body no deck holds.</p>
     *
     * <p>The craft carries a gravity device ({@link #fitAGravityDevice}): without one it holds nobody once
     * the switch is off (CREW-C17). Its field is into the deck, so the share along the deck is the world's
     * alone.</p>
     */
    @RedWitness(verdict = "must let a stand slide downhill", member = "DeckGravity#inertialOnDeck",
            at = "double[] onDeck = VSIntegration.rotateToShipFrameFor(world, craft, x, y, z);",
            replacedBy = "double[] onDeck = {x, y, z};",
            fails = "with no gravity of its own, a craft's rolled deck must let a stand slide downhill",
            on = "2026-10-19")
    @RedWitness(verdict = "must let a stand slide downhill", member = "GravityHandler#framePhase",
            at = "return new double[]{horizontal, 0.98F, horizontal};",
            replacedBy = "return new double[]{1, 0.98F, 1};",
            fails = "with no gravity of its own, a craft's rolled deck must let a stand slide downhill",
            on = "2026-10-19")
    @Pins("CREW-C5")
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "Window<double[]> resting = Window.over(",
            why = "a rest is a value read twice over a stretch the scenario spends in full; nothing announces it")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), SLIDE_SETTLE_TICKS);",
            why = "the dose that lets the slide's start die away (SLIDE_SETTLE_TICKS); the window after it is the reading")
    @Wait(shape = Wait.Shape.WINDOW, at = "Window<double[]> sliding = Window.over(",
            why = "a steady slide is a rate, read as the change of two positions over the ticks the body was simulated")
    public void aStandOnARolledDeckSlidesDownhillWhenTheCraftHasNoGravityOfItsOwn() throws Exception {
        requireOneGOverworld();
        Craft craft = buildCraft();
        int stand = standOnTheDeck(craft, 1.0, UPHILL_DZ);
        fitAGravityDevice(craft, stand);
        rollTo(craft, SLIDE_ROLL_DEG);
        onTheDeckTop(craft, stand, "the rolled deck");
        requireIronUnder(craft, stand);

        Window<double[]> resting = Window.over(() -> deckPoint(craft, stand), client(), GameTicks.server(),
                ticks -> GameTicks.advance(client(), GameTicks.server(), ticks), SLIDE_WINDOW_TICKS);
        requireArranged("the world must have simulated the stand across the control window: " + resting,
                resting.change(p -> p[3]) >= SLIDE_WINDOW_TICKS / 2.0);
        double restAlong = Math.hypot(resting.change(p -> p[0]), resting.change(p -> p[2]));
        assertTrue("CONTROL: with the craft's built-in gravity, a stand on its rolled deck must rest, or the"
                + " slide below is not the switch's (" + restAlong + " blocks along it, " + resting + ")",
                restAlong <= AT_REST);

        try (ConfigFlag noShipGravity = ConfigFlag.set(commands(), "shipGravityByDefault", false)) {
            GameTicks.advance(client(), GameTicks.server(), SLIDE_SETTLE_TICKS);
            Window<double[]> sliding = Window.over(() -> deckPoint(craft, stand), client(), GameTicks.server(),
                    ticks -> GameTicks.advance(client(), GameTicks.server(), ticks), SLIDE_WINDOW_TICKS);
            ShipInfo pose = ShipInfo.byId(c -> read(c).raw(), 0, craft.shipId);
            requireHeldBy(craft, stand, "the slide must be the deck's own: the stand is still held");

            double[] down = toDeck(pose, 0.0, -1.0, 0.0);
            double[] expected = steadySlide(down);
            assertSlide("with no gravity of its own, a craft's rolled deck must let a stand slide downhill"
                    + " under the world's gravity", sliding, SLIDE_WINDOW_TICKS, expected);
        }
    }

    /**
     * Pins C8 CREW-C5 (no built-in ship gravity): a craft hovering upside down in a world of one g. The
     * world's gravity points AWAY from the deck in its frame, and nothing of the craft's holds the body
     * to it, so the stand falls away and the deck lets it go — the link {@code deck_released}, naming
     * the stand.
     *
     * <p>Control, on the same craft and the same stand: with built-in gravity, before the switch, the
     * deck holds it through a window, read off the hold itself. Does not see how fast it falls: the
     * downhill scenario reads a magnitude, this one the direction of the pull across the deck.</p>
     *
     * <p>The craft carries a gravity device ({@link #fitAGravityDevice}), or the deck would let the stand go
     * for want of a field (CREW-C17) and the take-back would go unread; its {@link #DEVICE_HUNDREDTHS} into
     * the deck are far below the one g the stand falls away by.</p>
     */
    @RedWitness(verdict = "must let its crew fall away from the deck", member = "GravityHandler#apply",
            at = "entity.motionY += phase[1] * frame * (felt.y + 1);",
            replacedBy = "entity.motionY += phase[1] * frame * felt.y;",
            fails = "with no gravity of its own, an overturned craft must let its crew fall away from the deck",
            on = "2026-10-19")
    @Pins("CREW-C5")
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "Window<double[]> held = Window.over(",
            why = "a rest is a value read twice over a stretch the scenario spends in full; nothing announces it")
    public void anOverturnedCraftWithNoGravityOfItsOwnLetsItsCrewFallAway() throws Exception {
        Craft craft = buildCraft();
        int stand = standOnTheDeck(craft, 1.0, 1.0);
        fitAGravityDevice(craft, stand);
        double deckAboveCentre = toWorld(craft, 0.0, 0.0, 0.0)[1]
                - ShipInfo.byId(c -> read(c).raw(), 0, craft.shipId).y;
        liftOffThePad(craft);
        rollTo(craft, 180.0);
        requireRoomUnderTheOverturnedDeckToFallAway(craft, deckAboveCentre);
        onTheDeckTop(craft, stand, "the overturned deck");

        Window<double[]> held = Window.over(() -> deckPoint(craft, stand), client(), GameTicks.server(),
                ticks -> GameTicks.advance(client(), GameTicks.server(), ticks), SLIDE_WINDOW_TICKS);
        requireArranged("the world must have simulated the stand across the control window: " + held,
                held.change(p -> p[3]) >= SLIDE_WINDOW_TICKS / 2.0);
        requireHeldBy(craft, stand, "CONTROL: with the craft's built-in gravity its overturned deck holds the"
                + " stand, or the release below is not the switch's");
        assertTrue("CONTROL: with the craft's built-in gravity, a stand on its overturned deck must rest ("
                + held + ")", Math.abs(held.change(p -> p[1])) <= AT_REST);

        long mark = deckLog.markInstrumented();
        try (ConfigFlag noShipGravity = ConfigFlag.set(commands(), "shipGravityByDefault", false)) {
            deckLog.awaitRecordWithFields(mark, "deck_released",
                    "with no gravity of its own, an overturned craft must let its crew fall away from the deck",
                    RELEASE_LINK_TICKS, "e", String.valueOf(stand));
        }
    }

    /** How fast the craft climbs off its pad before it is turned over, in blocks per wall second. */
    private static final double LIFT_SPEED = 2.0;

    /**
     * How long it climbs, in server ticks. Measured 2026-10-29: 40 ticks lifted the craft about 2.3 blocks, and
     * the stand falling away from its overturned deck landed on the pad 1.2 blocks down and stayed held; 150
     * ticks gave it room to fall until the deck let it go. The room is gated, not assumed:
     * {@link #requireRoomUnderTheOverturnedDeckToFallAway}.
     */
    private static final int LIFT_TICKS = 150;

    /**
     * How far a stand falls away from the overturned deck before the deck lets it go, in blocks. Measured
     * 2026-10-29 on this scenario: released {@code leftShipRegion} 5.1 blocks below the deck.
     */
    private static final double FALL_TO_RELEASE = 5.1;

    /**
     * How far above the pad's top a stand falling away must still be when the deck lets it go, in blocks. The
     * pad is a world block: a stand the turn carries into it is let go crushed (ENT-10) - measured 2026-10-29
     * with the craft turned over where it was built, the head hung 0.07 INTO the pad - and one that lands on it
     * first is held again. Half a block is many times the slew's own settle.
     */
    private static final double PAD_CLEARANCE = 0.5;

    /**
     * Climb off the pad the craft was built on. Turned over where it stands, its deck carries what stands on it
     * down past the pad's top.
     */
    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.advance(client(), GameTicks.server(), LIFT_TICKS);",
            why = "a climb is a distance covered over a stretch the scenario spends in full; the height it reached is"
                    + " gated after the turn, where it matters.")
    private void liftOffThePad(Craft craft) throws Exception {
        Reply climb = Reply.of(arrange("stellurgytest vs force-vel-by-id 0 " + craft.shipId + " 0 " + LIFT_SPEED
                + " 0").raw());
        requireArranged("the craft's computer must take the climb: " + climb, climb.bool("afcResolved"));
        GameTicks.advance(client(), GameTicks.server(), LIFT_TICKS);
        // The computer HOLDS a commanded velocity until it is cleared, and what a body on the deck feels is
        // the world's gravity less the craft's own acceleration: a climb left running would be in every
        // reading after it.
        Reply cleared = Reply.of(arrange("stellurgytest vs force-clear-by-id 0 " + craft.shipId).raw());
        requireArranged("the climb must be cleared: " + cleared, cleared.bool("afcResolved"));
    }

    /**
     * Gate: a stand on the deck of the craft turned over has room under it to fall until the deck lets it go -
     * its head {@link #FALL_TO_RELEASE} plus {@link #PAD_CLEARANCE} above the pad's top, with the deck
     * {@code deckAboveCentre} below the craft's centre and the stand its height below that. Less, and the pad
     * either crushes the stand or catches it, and the release below is never about gravity.
     */
    private void requireRoomUnderTheOverturnedDeckToFallAway(Craft craft, double deckAboveCentre)
            throws Exception {
        double centre = ShipInfo.byId(c -> read(c).raw(), 0, craft.shipId).y;
        double head = centre - deckAboveCentre - STAND_HEIGHT;
        double padTop = site().y + 1;
        requireArranged("a stand on the overturned deck must have room to fall away until the deck lets it go,"
                + " or the pad crushes or catches it first (head at " + head + ", pad top " + padTop + ")",
                head >= padTop + FALL_TO_RELEASE + PAD_CLEARANCE);
    }

    /**
     * Pins C8 CREW-C5's thrust term. The craft's per-tick acceleration is read at its provider's return,
     * before DeckGravity subtracts it. The body's deck position and remaining motion are read at the
     * end of its own update. The prediction integrates each input through iron friction from the first
     * recorded velocity; it does not read the felt-gravity output it is meant to verify.
     *
     * <p>Each window needs a continuous chain of grounded, held updates and sampled acceleration. The
     * predicted thrust share must exceed the verdict's tolerance, so a coast cannot pass as a climb.
     * Both 6- and 15-tick doses are exercised, including every extra tick the harness actually advances.
     * Does not see sideways or braking thrust.</p>
     *
     * <p>The craft carries a gravity device ({@link #fitAGravityDevice}), whose field into the deck adds
     * nothing along it.</p>
     */
    @RedWitness(member = "DeckGravity#inertialOnDeck", at = "y -= a[1] / StatsRocket.GRAVITY_BLOCKS_PER_TICK_SQUARED;",
            replacedBy = "y -= 0.0;", fails = "with no gravity of its own, a climbing craft's rolled deck must let a stand slide",
            on = "2026-11-04")
    @Pins("CREW-C5")
    @Test
    public void aStandOnTheRolledDeckOfAClimbingCraftSlidesAsTheClimbAddsToItsWeight() throws Exception {
        climbingSlideOver(6);
    }

    /** The same thrust-term verdict over the longer observation dose, on its own plot. */
    @RedWitness(member = "DeckGravity#inertialOnDeck", at = "y -= a[1] / StatsRocket.GRAVITY_BLOCKS_PER_TICK_SQUARED;",
            replacedBy = "y -= 0.0;", fails = "with no gravity of its own, a climbing craft's rolled deck must let a stand slide",
            on = "2026-11-04")
    @Pins("CREW-C5")
    @Test
    public void aStandOnTheRolledDeckOfAClimbingCraftSlidesAsTheClimbAddsOverALongerWindow() throws Exception {
        climbingSlideOver(15);
    }

    /** Arranges a climb and measures its body/input chain over the explicitly requested dose. */
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), CLIMB_SETTLE_TICKS);",
            why = "the dose that lets the slide's start die away (CLIMB_SETTLE_TICKS); the window after it is the reading")
    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.advance(client(), GameTicks.server(), windowTicks);",
            why = "the first and last per-tick body records bound the measured displacement; every intervening"
                    + " acceleration input is integrated over that same recorded chain")
    private void climbingSlideOver(int windowTicks) throws Exception {
        requireOneGOverworld();
        Craft craft = buildCraft();
        int stand = standOnTheDeck(craft, 1.0, UPHILL_DZ);
        fitAGravityDevice(craft, stand);
        rollTo(craft, SLIDE_ROLL_DEG);
        onTheDeckTop(craft, stand, "the rolled deck");
        requireIronUnder(craft, stand);
        ShipInfo start = ShipInfo.byId(c -> read(c).raw(), 0, craft.shipId);

        try (ConfigFlag noShipGravity = ConfigFlag.set(commands(), "shipGravityByDefault", false)) {
            requireArranged("the computer must take the climb at the held roll",
                    arrange("stellurgytest vs force-vel-pose-by-id 0 " + craft.shipId + " 0 " + CLIMB_COMMAND
                            + " 0 " + start.qw + " " + start.qx + " " + start.qy + " " + start.qz).bool("commanded"));
            try {
                GameTicks.advance(client(), GameTicks.server(), CLIMB_SETTLE_TICKS);
                long mark = deckLog.markInstrumented();
                GameTicks.advance(client(), GameTicks.server(), windowTicks);
                requireHeldBy(craft, stand, "the slide must be the deck's own: the stand is still held");
                ShipInfo pose = ShipInfo.byId(c -> read(c).raw(), 0, craft.shipId);
                requireArranged("the craft must not have reached its commanded climb, or its acceleration fell"
                        + " inside the window (" + pose.velY + " of " + CLIMB_COMMAND + " blocks/s)",
                        pose.velY < 0.9 * CLIMB_COMMAND);
                requireArranged("the deck must have kept its roll while it climbed (deck-up world Y " + deckUpY(craft)
                        + ", wanted " + Math.cos(Math.toRadians(SLIDE_ROLL_DEG)) + ")",
                        Math.abs(deckUpY(craft) - Math.cos(Math.toRadians(SLIDE_ROLL_DEG))) <= DECK_UP_Y_TOLERANCE);

                assertClimbingSlide(craft, stand, mark, windowTicks);
            } finally {
                arrange("stellurgytest vs point-by-id 0 " + craft.shipId + " " + start.qw + " " + start.qx + " "
                        + start.qy + " " + start.qz);
            }
        }
    }

    /**
     * Pins integration-vs MECH-VSI-23: a body a deck holds collides with the WORLD's blocks where it really
     * is, turned into the deck's frame. The downhill scenario's stand, sliding on the 30° deck, meets a wall
     * of world stone that stands ON the deck — above its top, across the stand's lane, clear of every block
     * of the craft — and stops against it, held and at rest. Without the world's blocks in the deck's
     * collision the stand slides through the stone, off the deck's edge.
     *
     * <p>The wall is chosen from the deck's own frame: every world cell whose eight corners all lie above the
     * deck's top, inside its footprint ahead of the stand and across the stand's lane — read through the
     * craft's own world mapping, three points of it inverted (a rigid map). So no cell of it touches the
     * craft, and the physics substrate has nothing of the world to push the craft with. At 30° each cell is
     * a TURNED box in the deck's frame, so the law of a turned obstacle (INV-VSI-19) is what stops the stand.
     * Does not see depenetration (not built), nor a world block under a body no deck of the craft holds up.</p>
     *
     * <p>The craft carries a gravity device ({@link #fitAGravityDevice}) so that its deck holds the stand
     * with the switch off; its field is into the deck and adds nothing to the slide.</p>
     */
    @RedWitness(verdict = "and the deck keep it", member = "DeckWorldCollision#onCollisionBoxes",
            at = "out.add(turned);", replacedBy = "",
            fails = "the world's stone standing on the deck must stop a stand sliding into it", on = "2026-10-21")
    @Pins("MECH-VSI-23")
    @Test
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), SLIDE_SETTLE_TICKS);",
            why = "the dose that lets the slide's start die away (SLIDE_SETTLE_TICKS); the window after it is the reading")
    @Wait(shape = Wait.Shape.WINDOW, at = "Window<double[]> approaching = Window.over(",
            why = "the slide toward the wall is a rate, read as the change of two positions")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), WALL_REACH_TICKS);",
            why = "the dose that carries the stand to the wall: its distance over the slowest slide, twice")
    @Wait(shape = Wait.Shape.WINDOW, at = "Window<double[]> stopped = Window.over(",
            why = "a rest is a value read twice over a stretch the scenario spends in full; nothing announces it")
    public void aStandSlidingOnARolledDeckStopsAgainstTheWorldsStoneStandingOnIt() throws Exception {
        requireOneGOverworld();
        Craft craft = buildCraft();
        int stand = standOnTheDeck(craft, 1.0, WALL_START_DZ);
        fitAGravityDevice(craft, stand);
        rollTo(craft, SLIDE_ROLL_DEG);
        onTheDeckTop(craft, stand, "the rolled deck");
        requireIronUnder(craft, stand);

        java.util.List<int[]> wall = buildWallOnTheDeck(craft);
        String wallAtBuild = wallInTheDeckFrame(craft, wall);
        requireArranged("the wall must stand across the stand's lane: " + wallAtBuild, wall.size() >= 2);

        try (ConfigFlag noShipGravity = ConfigFlag.set(commands(), "shipGravityByDefault", false)) {
            GameTicks.advance(client(), GameTicks.server(), SLIDE_SETTLE_TICKS);
            Window<double[]> approaching = Window.over(() -> deckPoint(craft, stand), client(), GameTicks.server(),
                    ticks -> GameTicks.advance(client(), GameTicks.server(), ticks), SLIDE_WINDOW_TICKS);
            double ticked = approaching.change(p -> p[3]);
            requireArranged("the stand must be sliding toward the wall before it reaches it (" + approaching + ")",
                    ticked >= SLIDE_WINDOW_TICKS / 2.0 && approaching.change(p -> p[2]) / ticked > 0.5 * steadySlide(
                            new double[]{0, 0, Math.sin(Math.toRadians(SLIDE_ROLL_DEG))})[2]);

            GameTicks.advance(client(), GameTicks.server(), WALL_REACH_TICKS);
            Window<double[]> stopped = Window.over(() -> deckPoint(craft, stand), client(), GameTicks.server(),
                    ticks -> GameTicks.advance(client(), GameTicks.server(), ticks), SLIDE_WINDOW_TICKS);
            Reply hold = read("stellurgytest vs player-ship-data 0 " + stand + " " + craft.shipId);
            if (!craft.shipId.equals(hold.textOr("deckHeldBy", ""))) {
                // Whether the stone was still across the lane when the stand went past it, or the deck had
                // moved out from under the wall: the two readings of one release, told apart.
                fail("the world's stone standing on the deck must stop a stand sliding into it, and the deck keep"
                        + " it: held by " + hold.textOr("deckHeldBy", "none") + " (approaching " + approaching
                        + "; stopped " + stopped + "; the wall in the deck's frame at build " + wallAtBuild
                        + ", now " + wallInTheDeckFrame(craft, wall) + ")");
            }
            requireArranged("the world must have simulated the stand across the window: " + stopped,
                    stopped.change(p -> p[3]) >= SLIDE_WINDOW_TICKS / 2.0);
            double along = Math.hypot(stopped.change(p -> p[0]), stopped.change(p -> p[2]));
            assertTrue("the world's stone standing on the deck must stop a stand sliding into it: it moved " + along
                    + " blocks along the deck (" + stopped + ")", along <= AT_REST);
        }
    }

    /**
     * Where across the deck the stand that slides into the wall starts, from the seat's corner: a block uphill
     * of the seat's row, so it slides about two blocks before it meets stone at {@link #WALL_NEAR_DZ}.
     */
    private static final double WALL_START_DZ = -1.0;

    /**
     * The nearest a wall cell may come to the seat's row, across the deck, from the seat's corner: the seat
     * and the flight computer stand in the row from 0 to 1, so 1.2 keeps every cell clear of the craft.
     */
    private static final double WALL_NEAR_DZ = 1.2;

    /**
     * The farthest a wall cell's near face may be across the deck: a stand stopped by it stands a quarter
     * block nearer, at 2.15 or less, well short of the deck's far edge at 3.
     */
    private static final double WALL_FAR_DZ = 2.4;

    /** The highest a wall cell's lowest corner may be above the deck: well under the stand's own 1.975. */
    private static final double WALL_LOWEST = 1.5;

    /**
     * Ticks given for the stand to reach the wall: the farthest it can be from the wall, about two and a
     * half blocks, over the 30° slide's steady step (~0.048), twice.
     */
    private static final int WALL_REACH_TICKS = 110;

    /**
     * Place world stone in every cell whose eight corners, in the deck's frame, lie above the deck's top, at
     * least {@link #WALL_NEAR_DZ} across it and not past its far edge, and in the stand's lane; answers how
     * the cells placed. The deck's frame is read as a rigid map out of three points of the craft's own
     * {@code to-world}, and inverted here.
     */
    private java.util.List<int[]> buildWallOnTheDeck(Craft craft) throws Exception {
        double[] o = toWorld(craft, 0, 0, 0);
        double[][] basis = deckBasis(craft, o);
        double[] lo = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY};
        double[] hi = {Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
        for (int i = 0; i < 8; i++) {
            double[] d = {(i & 1) == 0 ? -0.5 : 2.5, (i & 2) == 0 ? 0 : 3.5, (i & 4) == 0 ? WALL_NEAR_DZ : 4};
            for (int k = 0; k < 3; k++) {
                double w = o[k] + d[0] * basis[0][k] + d[1] * basis[1][k] + d[2] * basis[2][k];
                lo[k] = Math.min(lo[k], w);
                hi[k] = Math.max(hi[k], w);
            }
        }
        java.util.List<int[]> placed = new java.util.ArrayList<>();
        for (int x = (int) Math.floor(lo[0]); x <= (int) Math.floor(hi[0]); x++) {
            for (int y = (int) Math.floor(lo[1]); y <= (int) Math.floor(hi[1]); y++) {
                for (int z = (int) Math.floor(lo[2]); z <= (int) Math.floor(hi[2]); z++) {
                    if (cellOnTheDeckInTheLane(o, basis, x, y, z)) {
                        arrange("stellurgytest place 0 " + x + " " + y + " " + z + " minecraft:stone").requireOk();
                        placed.add(new int[]{x, y, z});
                    }
                }
            }
        }
        return placed;
    }

    /** The deck's three unit axes in the world, read through this craft's {@code to-world} from {@code o}. */
    private double[][] deckBasis(Craft craft, double[] o) throws Exception {
        double[][] basis = new double[3][];
        for (int i = 0; i < 3; i++) {
            double[] w = toWorld(craft, i == 0 ? 1 : 0, i == 1 ? 1 : 0, i == 2 ? 1 : 0);
            basis[i] = new double[]{w[0] - o[0], w[1] - o[1], w[2] - o[2]};
        }
        return basis;
    }

    /**
     * Each wall cell as the deck sees it now: its world cell, then the span of its eight corners across the
     * deck (x), above it (y) and along the stand's lane (z), from the seat's corner.
     */
    private String wallInTheDeckFrame(Craft craft, java.util.List<int[]> wall) throws Exception {
        double[] o = toWorld(craft, 0, 0, 0);
        double[][] basis = deckBasis(craft, o);
        StringBuilder out = new StringBuilder(wall.size() + " cells");
        for (int[] c : wall) {
            double[] s = cellSpan(o, basis, c[0], c[1], c[2]);
            out.append(String.format(java.util.Locale.ROOT, "; (%d,%d,%d) x %.2f..%.2f y %.2f..%.2f z %.2f..%.2f",
                    c[0], c[1], c[2], s[0], s[3], s[1], s[4], s[2], s[5]));
        }
        return out.toString();
    }

    /**
     * World cell (x, y, z) as the deck sees it: the span of its eight corners on the deck's three axes, from
     * {@code o} — {lowX, lowY, lowZ, highX, highY, highZ}. The basis is orthonormal, so its inverse is its
     * transpose.
     */
    private static double[] cellSpan(double[] o, double[][] basis, int x, int y, int z) {
        double[] s = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
        for (int i = 0; i < 8; i++) {
            double[] r = {x + (i & 1) - o[0], y + ((i >> 1) & 1) - o[1], z + ((i >> 2) & 1) - o[2]};
            for (int k = 0; k < 3; k++) {
                double d = r[0] * basis[k][0] + r[1] * basis[k][1] + r[2] * basis[k][2];
                s[k] = Math.min(s[k], d);
                s[k + 3] = Math.max(s[k + 3], d);
            }
        }
        return s;
    }

    /**
     * Whether world cell (x, y, z), in the deck's frame, can stand in the wall: wholly above the deck's top and
     * at least {@link #WALL_NEAR_DZ} across it (so it touches no block of the craft — the seat and the
     * computer stand nearer), low enough that the stand cannot pass beneath it, near enough that the stand
     * meets it while still over the deck, and across the stand's lane.
     */
    private static boolean cellOnTheDeckInTheLane(double[] o, double[][] basis, int x, int y, int z) {
        double laneLo = Double.POSITIVE_INFINITY, laneHi = Double.NEGATIVE_INFINITY;
        double lowest = Double.POSITIVE_INFINITY, nearest = Double.POSITIVE_INFINITY;
        for (int i = 0; i < 8; i++) {
            double[] w = {x + (i & 1), y + ((i >> 1) & 1), z + ((i >> 2) & 1)};
            double[] r = {w[0] - o[0], w[1] - o[1], w[2] - o[2]};
            // The basis is orthonormal, so its inverse is its transpose.
            double dx = r[0] * basis[0][0] + r[1] * basis[0][1] + r[2] * basis[0][2];
            double dy = r[0] * basis[1][0] + r[1] * basis[1][1] + r[2] * basis[1][2];
            double dz = r[0] * basis[2][0] + r[1] * basis[2][1] + r[2] * basis[2][2];
            if (dy < 0.05 || dz < WALL_NEAR_DZ || dx < -0.3 || dx > 2.3) {
                return false;
            }
            laneLo = Math.min(laneLo, dx);
            laneHi = Math.max(laneHi, dx);
            lowest = Math.min(lowest, dy);
            nearest = Math.min(nearest, dz);
        }
        if (lowest > WALL_LOWEST || nearest > WALL_FAR_DZ) {
            return false;
        }
        // The cell crosses the stand's lane (its box spans 0.75 to 1.25 across the deck): world cells sit on
        // the world's grid, a fraction off the deck's, so two neighbours share the lane between them.
        return laneLo < 1.25 && laneHi > 0.75;
    }

    /**
     * Pins C30 ENT-10, its own movement: a stand sliding down the 30° deck into a world block that hangs over
     * it — the block's underside slanting down toward the stand, so the stand's top edge meets it first —
     * stops there, held and at rest, its front short of the block. That is where vanilla's step up goes
     * wrong: its rise is clipped against the body widened by the step, which a turned box reads as already
     * entered, and without ENT-10 the stand ends each tick a step deeper in the stone and slides on through
     * it, off the deck's edge.
     *
     * <p>The overhang is ONE row of cells across the stand's lane, chosen in the deck's frame so that its
     * lowest corner is {@link #OVERHANG_LOWEST_MIN} to {@link #OVERHANG_LOWEST_MAX} above the deck — under the
     * stand's top — and the corner nearest the stand is above that top: the shape the step trips on, by
     * construction rather than by where the world's grid happens to fall. Nothing else stands in the lane,
     * and every corner is clear of the craft. Does not see a carried block or a squeeze (their own
     * scenarios), a player, or the client.</p>
     */
    @RedWitness(verdict = "and the deck keep it", member = "DeckFrameTick#runInDeckFrame",
            at = "DeckWorldCollision.cutAtWorldContact(entity, shipId, local[0], local[1], local[2]);", replacedBy = "",
            fails = "a stand sliding under a world block's overhang must stop at it, and the deck keep it",
            on = "2026-10-24")
    @Pins("ENT-10")
    @Regions(of = "ENT-10", value = {"own movement"})
    @Test
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), SLIDE_SETTLE_TICKS);",
            why = "the dose that lets the slide's start die away (SLIDE_SETTLE_TICKS); the window after it is the reading")
    @Wait(shape = Wait.Shape.WINDOW, at = "Window<double[]> sliding = Window.over(",
            why = "the slide toward the overhang is a rate, read as the change of two positions")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), OVERHANG_REACH_TICKS);",
            why = "the dose that carries the stand to the overhang: its farthest distance over half the slide, twice")
    @Wait(shape = Wait.Shape.WINDOW, at = "Window<double[]> resting = Window.over(",
            why = "a rest is a value read twice over a stretch the scenario spends in full; nothing announces it")
    public void aStandSlidingUnderAWorldBlocksOverhangOnARolledDeckStopsAtIt() throws Exception {
        requireOneGOverworld();
        Craft craft = buildCraft();
        int stand = standOnTheDeck(craft, OVERHANG_LANE_DX, OVERHANG_START_DZ);
        fitAGravityDevice(craft, stand);
        rollTo(craft, SLIDE_ROLL_DEG);
        onTheDeckTop(craft, stand, "the rolled deck");
        requireIronUnder(craft, stand);

        double[] o = toWorld(craft, 0, 0, 0);
        double[][] basis = deckBasis(craft, o);
        java.util.List<int[]> row = overhangRow(o, basis);
        requireArranged("an overhang must stand across the stand's lane, its lowest corner "
                + OVERHANG_LOWEST_MIN + " to " + OVERHANG_LOWEST_MAX + " above the deck and its nearest above the"
                + " stand's top", !row.isEmpty());
        double frontLimit = Double.POSITIVE_INFINITY;
        for (int[] c : row) {
            arrange("stellurgytest place 0 " + c[0] + " " + c[1] + " " + c[2] + " minecraft:stone").requireOk();
            frontLimit = Math.min(frontLimit, cornerOf(o, basis, c, false));
        }

        try (ConfigFlag noShipGravity = ConfigFlag.set(commands(), "shipGravityByDefault", false)) {
            GameTicks.advance(client(), GameTicks.server(), SLIDE_SETTLE_TICKS);
            Window<double[]> sliding = Window.over(() -> deckPoint(craft, stand), client(), GameTicks.server(),
                    ticks -> GameTicks.advance(client(), GameTicks.server(), ticks), SLIDE_WINDOW_TICKS);
            double ticked = sliding.change(p -> p[3]);
            requireArranged("the stand must be sliding toward the overhang before it reaches it (" + sliding + ")",
                    ticked >= SLIDE_WINDOW_TICKS / 2.0 && sliding.change(p -> p[2]) / ticked > 0.5 * steadySlide(
                            new double[]{0, 0, Math.sin(Math.toRadians(SLIDE_ROLL_DEG))})[2]);

            GameTicks.advance(client(), GameTicks.server(), OVERHANG_REACH_TICKS);
            Window<double[]> resting = Window.over(() -> deckPoint(craft, stand), client(), GameTicks.server(),
                    ticks -> GameTicks.advance(client(), GameTicks.server(), ticks), SLIDE_WINDOW_TICKS);
            Reply hold = read("stellurgytest vs player-ship-data 0 " + stand + " " + craft.shipId);
            assertTrue("a stand sliding under a world block's overhang must stop at it, and the deck keep it: held"
                    + " by " + hold.textOr("deckHeldBy", "none") + " (" + resting + ")",
                    craft.shipId.equals(hold.textOr("deckHeldBy", "")));
            requireArranged("the world must have simulated the stand across the window: " + resting,
                    resting.change(p -> p[3]) >= SLIDE_WINDOW_TICKS / 2.0);
            double along = Math.hypot(resting.change(p -> p[0]), resting.change(p -> p[2]));
            assertTrue("a stand sliding under a world block's overhang must stop at it: it moved " + along
                    + " blocks along the deck (" + resting + ")", along <= AT_REST);
            double front = deckPoint(craft, stand)[2] - craft.seat.seatZ + STAND_HALF_WIDTH;
            assertTrue("a stand sliding under a world block's overhang must stop short of the block: its front is"
                    + " at " + front + " across the deck, the block's lowest corner at " + frontLimit,
                    front <= frontLimit);
        }
    }

    /** Across the deck from the seat's corner, the middle of the lane the overhang's stand slides in: clear of the seat. */
    private static final double OVERHANG_LANE_DX = 2.0;

    /** Where across the deck the overhang's stand starts, from the seat's corner. */
    private static final double OVERHANG_START_DZ = -1.0;

    /**
     * The lowest the overhang's lowest corner may be above the deck: high enough that the corner nearest the
     * stand — 0.866 higher on a 30° deck — clears the stand's top by more than the roll's own tolerance moves it.
     */
    private static final double OVERHANG_LOWEST_MIN = 1.3;

    /** The highest the overhang's lowest corner may be: well under the stand's top, so the two must meet. */
    private static final double OVERHANG_LOWEST_MAX = 1.7;

    /** The nearest the overhang may come across the deck: past the seat's row, which ends at 1. */
    private static final double OVERHANG_NEAR_DZ = 1.2;

    /** The farthest the overhang's nearest corner may be: a stand stopped by it stands well short of the edge at 3. */
    private static final double OVERHANG_FAR_DZ = 2.2;

    /**
     * Ticks for the stand to reach the overhang: at most {@link #OVERHANG_FAR_DZ} plus half a block of slant
     * from where it starts — 3.7 blocks — over half the 30° slide's steady step (~0.048), twice.
     */
    private static final int OVERHANG_REACH_TICKS = 310;

    /** An armor stand's size, vanilla's: {@code EntityArmorStand} sets 0.5 wide and 1.975 high. */
    private static final double STAND_HALF_WIDTH = 0.25;
    private static final double STAND_HEIGHT = 1.975F;

    /**
     * The overhang for the stand's lane: the world cells of the nearest row — one world height and depth —
     * whose every cell crossing the lane hangs over the stand as the overhang scenario needs; empty when no
     * row on the deck does.
     */
    private static java.util.List<int[]> overhangRow(double[] o, double[][] basis) {
        java.util.List<int[]> best = new java.util.ArrayList<>();
        double bestNear = Double.POSITIVE_INFINITY;
        int x0 = (int) Math.floor(Math.min(o[0], o[0] + 4 * basis[0][0])) - 2;
        int y0 = (int) Math.floor(o[1]) - 3, z0 = (int) Math.floor(o[2]) - 4;
        for (int y = y0; y <= y0 + 9; y++) {
            for (int z = z0; z <= z0 + 9; z++) {
                java.util.List<int[]> row = new java.util.ArrayList<>();
                double near = Double.POSITIVE_INFINITY;
                boolean fits = true;
                for (int x = x0; x <= x0 + 9 && fits; x++) {
                    double[] s = cellSpan(o, basis, x, y, z);
                    if (s[0] >= OVERHANG_LANE_DX + STAND_HALF_WIDTH || s[3] <= OVERHANG_LANE_DX - STAND_HALF_WIDTH) {
                        continue;
                    }
                    fits = s[1] >= OVERHANG_LOWEST_MIN && s[1] <= OVERHANG_LOWEST_MAX && s[2] >= OVERHANG_NEAR_DZ
                            && s[2] <= OVERHANG_FAR_DZ && cornerOf(o, basis, new int[]{x, y, z}, true) > STAND_HEIGHT;
                    row.add(new int[]{x, y, z});
                    near = Math.min(near, s[2]);
                }
                if (fits && !row.isEmpty() && near < bestNear) {
                    best = row;
                    bestNear = near;
                }
            }
        }
        return best;
    }

    /**
     * Of cell {@code c}'s corners as the deck sees them: the HEIGHT above the deck of the one nearest the
     * stand across the deck ({@code heightOfNearest}), or the distance across the deck of its LOWEST one.
     */
    private static double cornerOf(double[] o, double[][] basis, int[] c, boolean heightOfNearest) {
        double bestKey = Double.POSITIVE_INFINITY, answer = Double.NaN;
        for (int i = 0; i < 8; i++) {
            double[] r = {c[0] + (i & 1) - o[0], c[1] + ((i >> 1) & 1) - o[1], c[2] + ((i >> 2) & 1) - o[2]};
            double dy = r[0] * basis[1][0] + r[1] * basis[1][1] + r[2] * basis[1][2];
            double dz = r[0] * basis[2][0] + r[1] * basis[2][1] + r[2] * basis[2][2];
            double key = heightOfNearest ? dz : dy;
            if (key < bestKey) {
                bestKey = key;
                answer = heightOfNearest ? dy : dz;
            }
        }
        return answer;
    }

    /**
     * Pins C30 ENT-10, a carried block: a stand at rest on a level deck, and a world block standing over the
     * deck beside it — clear of every block of the craft — that the craft's own motion carries across the
     * deck into the stand. The stand is pushed ahead of the block, held, and at the end stands wholly on its
     * own side of the block's near face, which has travelled past where the stand began. Without ENT-10 the
     * deck keeps the stand where it was and the block passes through it.
     *
     * <p>The block stands on the stand's +X side and the craft is driven by the attitude-holding velocity
     * command, slowly, along the deck's +X — away from the launch site's tower, which stands against the deck's
     * −X edge — so the block reaches the stand and goes on by {@link #PUSH_BEYOND}; then stopped. Does not see
     * a block the craft's turning carries (only its travel), a squeeze (its own scenario), a player, or the
     * client.</p>
     */
    @RedWitness(verdict = "never pass through it", member = "DeckFrameTick#runInDeckFrame",
            at = "local = DeckWorldCollision.afterCarry(entity, shipId, from, stood, local, motion);", replacedBy = "",
            fails = "a world block the craft carries into a stand must push it ahead, never pass through it",
            on = "2026-10-24")
    @Pins("ENT-10")
    @Regions(of = "ENT-10", value = {"carried block"})
    @Test
    public void aWorldBlockACraftCarriesIntoAStandOnItsDeckPushesTheStandAhead() throws Exception {
        requireOneGOverworld();
        Craft craft = buildCraft();
        int stand = standOnTheDeck(craft, CARRY_STAND_DX, CARRY_STAND_DZ);
        fitAGravityDevice(craft, stand);
        rollTo(craft, 0.0);
        requireArranged("the deck must be level, so the block's faces are the deck's (deck-up world Y "
                + deckUpY(craft) + ")", deckUpY(craft) >= LEVEL_UP_Y);
        onTheDeckTop(craft, stand, "the level deck");

        try (ConfigFlag noShipGravity = ConfigFlag.set(commands(), "shipGravityByDefault", false)) {
            double startMaxX = deckPoint(craft, stand)[0] - craft.seat.seatX + STAND_HALF_WIDTH;
            double[] o = toWorld(craft, 0, 0, 0);
            double[][] basis = deckBasis(craft, o);
            java.util.List<int[]> block = blockBesideTheStand(o, basis, startMaxX, CARRY_STAND_DZ);
            for (int[] c : block) {
                arrange("stellurgytest place 0 " + c[0] + " " + c[1] + " " + c[2] + " minecraft:stone").requireOk();
            }
            carryTheBlockTo(craft, basis, block, 0, startMaxX - PUSH_BEYOND);

            double maxX = deckPoint(craft, stand)[0] - craft.seat.seatX + STAND_HALF_WIDTH;
            double face = lowFace(craft, block, 0);
            requireArranged("the craft must have carried the block past where the stand began (its face at " + face
                    + ", the stand began at " + startMaxX + ")", face <= startMaxX - PUSH_BEYOND / 2.0);
            Reply hold = read("stellurgytest vs player-ship-data 0 " + stand + " " + craft.shipId);
            assertTrue("a world block the craft carries into a stand must push it, and the deck keep it: held by "
                    + hold.textOr("deckHeldBy", "none"), craft.shipId.equals(hold.textOr("deckHeldBy", "")));
            assertTrue("a world block the craft carries into a stand must push it ahead, never pass through it: the"
                    + " stand's near side is at " + maxX + " across the deck, the block's face at " + face,
                    maxX <= face + CARRY_TOLERANCE);
        }
    }

    /**
     * Pins C30 ENT-10, a squeeze: a world block hanging over a stand on a level deck, which the craft's own climb
     * brings down onto it. The block pushes the stand into the deck, which takes the whole push, so the stand is
     * left between the world and the craft and the deck lets it go to the world — the link {@code deck_released}
     * naming the stand, reason {@code crushed}. And with the block still in it, no deck takes it back: no
     * {@code deck_entered} names it from before the climb to the end of the scenario.
     *
     * <p>Positive precondition on the same instrument: the deck took the stand ({@code deck_entered}). The block
     * is stopped {@link #SQUEEZE_DEPTH} into the stand's height and well clear of the deck, so the craft never
     * meets it. Does not see a squeeze against a block standing on the deck (the deck is the craft block here),
     * what the world then does with a body inside its block (vanilla's), a player, or the client.</p>
     */
    @RedWitness(verdict = "must be let go crushed", member = "DeckWorldCollision#afterCarry",
            at = "if (inside == null) {", replacedBy = "if (Boolean.TRUE) {",
            fails = "a stand a world block presses into the deck must be let go crushed", on = "2026-10-24")
    @RedWitness(verdict = "must not be taken back", member = "DeckFrameTick#admissionFor",
            at = "if (!world.getCollisionBoxes(null, box).isEmpty()) {", replacedBy = "if (Boolean.FALSE) {",
            fails = "a stand crushed into a world block must not be taken back by the deck", on = "2026-10-25")
    @Pins("ENT-10")
    @Regions(of = "ENT-10", value = {"squeezed", "inside a world block"})
    @Test
    public void aStandAWorldBlockPressesIntoTheDeckIsLetGoCrushed() throws Exception {
        requireOneGOverworld();
        Craft craft = buildCraft();
        int stand = standOnTheDeck(craft, SQUEEZE_STAND_DX, SQUEEZE_STAND_DZ);
        fitAGravityDevice(craft, stand);
        rollTo(craft, 0.0);
        requireArranged("the deck must be level, so the block's faces are the deck's (deck-up world Y "
                + deckUpY(craft) + ")", deckUpY(craft) >= LEVEL_UP_Y);
        onTheDeckTop(craft, stand, "the level deck");

        try (ConfigFlag noShipGravity = ConfigFlag.set(commands(), "shipGravityByDefault", false)) {
            double[] p = deckPoint(craft, stand);
            double[] o = toWorld(craft, 0, 0, 0);
            double[][] basis = deckBasis(craft, o);
            java.util.List<int[]> block = blockAboveTheStand(o, basis, p[0] - craft.seat.seatX,
                    p[2] - craft.seat.seatZ);
            for (int[] c : block) {
                arrange("stellurgytest place 0 " + c[0] + " " + c[1] + " " + c[2] + " minecraft:stone").requireOk();
            }
            long mark = deckLog.markInstrumented();
            carryTheBlockTo(craft, basis, block, 1, STAND_HEIGHT - SQUEEZE_DEPTH);

            double reached = lowFace(craft, block, 1);
            requireArranged("the block must have come down past the stand's top (its bottom at " + reached
                    + " above the deck, the stand's top at " + STAND_HEIGHT + ")", reached <= STAND_HEIGHT - 0.05);
            String released = Events.recordsWhereAll(deckLog.since(mark, "deck_released"), "e",
                    String.valueOf(stand)).toString();
            // The two facts that tell the no-release apart: a world position write mapped the stand
            // in (the crush branch is skipped for a written body, and the records name the writer),
            // or the branch ran and afterCarry declined to crush - which is a different defect.
            String writes = Events.recordsWhereAll(deckLog.since(mark, "deck_world_write"), "e",
                    String.valueOf(stand)).toString();
            String gates = Events.recordsWhereAll(deckLog.since(mark, "deck_crush_gate"), "e",
                    String.valueOf(stand)).toString();
            // The decisions under the gates: a squeeze that never releases reads here as WHICH branch
            // declined each tick, not as an unanswered question.
            String carriesRaw = deckLog.since(mark, "after_carry");
            String carryDecisions = "after_carry ran "
                    + Events.recordsWhereAll(carriesRaw, "e", String.valueOf(stand)).size() + " times for it, crushing "
                    + Events.recordsWhereAll(carriesRaw, "e", String.valueOf(stand), "out", "crushed")
                    + ", moving " + Events.recordsWhereAll(carriesRaw, "e", String.valueOf(stand), "out", "moved")
                    + ", the crossing question asked "
                    + (Events.recordsWhereAll(deckLog.since(mark, "carry_entered"), "found", "no").size()
                    + Events.recordsWhereAll(deckLog.since(mark, "carry_entered"), "found", "yes").size())
                    + " times, found " + Events.recordsWhereAll(deckLog.since(mark, "carry_entered"), "found", "yes")
                    + ", push passes " + deckLog.since(mark, "carry_pass");
            boolean crushed = !Events.recordsWhereAll(deckLog.since(mark, "deck_released"), "e",
                    String.valueOf(stand), "reason", "crushed").isEmpty();
            assertTrue("a stand a world block presses into the deck must be let go crushed: the stand's releases "
                    + released + ", its deck point " + java.util.Arrays.toString(deckPoint(craft, stand))
                    + ", the block's bottom at " + reached + ", world writes on it through the window " + writes
                    + ", crush gates that ran for it " + gates + ", " + carryDecisions, crushed);

            double[] after = deckPoint(craft, stand);
            requireArranged("the block must still be in the stand at the end (the stand's top at "
                    + (after[1] - craft.seat.seatY + STAND_HEIGHT) + " above the deck, the block's bottom at " + reached
                    + ", the stand moved across the deck by " + Math.hypot(after[0] - p[0], after[2] - p[2]) + ")",
                    after[1] - craft.seat.seatY + STAND_HEIGHT > reached
                            && Math.hypot(after[0] - p[0], after[2] - p[2]) < STAND_HALF_WIDTH);
            String reentered = Events.recordsWhereAll(deckLog.since(mark, "deck_entered"), "e",
                    String.valueOf(stand)).toString();
            assertTrue("a stand crushed into a world block must not be taken back by the deck while the block is in"
                    + " it: entered again " + reentered, "[]".equals(reentered));
        }
    }

    /**
     * Pins C30 ENT-10, a block the craft's TURNING carries: a stand at rest on a level deck, and a world block
     * standing over the deck beside it, which the craft's yaw sweeps along an arc across the deck — the block
     * turning against the deck's axes as it goes — into the stand. The stand is pushed ahead of the block, held,
     * and at the end stands outside it, while the block stands over where the stand began. Without ENT-10 the
     * deck keeps the stand where it was and the block turns into it.
     *
     * <p>The craft is first driven {@link #SITE_CLEARANCE} along +X, away from the launch site, whose tower and
     * builder its corners would meet as it turns; the block is placed after that, on the stand's +X side. The
     * yaw is the one that brings the block's middle, about the craft's position (the point it turns about), to
     * the bearing of where the stand began. The verdict is how deep the stand's footprint and the block's
     * overlap on the deck's plane. Does not see a turn about a tilted axis, a squeeze, a player, or the
     * client.</p>
     */
    @RedWitness(verdict = "never turn into it", member = "DeckWorldCollision#afterCarry",
            at = "OrientedBox entered = enteredByTheTurn(world, from, start, stood, end);",
            replacedBy = "OrientedBox entered = null;",
            fails = "a world block the craft's turn carries into a stand must push it ahead, never turn into it",
            on = "2026-10-26")
    @Pins("ENT-10")
    @Regions(of = "ENT-10", value = {"carried block"})
    @Test
    public void aWorldBlockACraftsTurnCarriesIntoAStandOnItsDeckPushesTheStandAhead() throws Exception {
        requireOneGOverworld();
        Craft craft = buildCraft();
        int stand = standOnTheDeck(craft, TURN_STAND_DX, TURN_STAND_DZ);
        fitAGravityDevice(craft, stand);
        rollTo(craft, 0.0);
        requireArranged("the deck must be level, so the block stands on it as a square (deck-up world Y "
                + deckUpY(craft) + ")", deckUpY(craft) >= LEVEL_UP_Y);
        onTheDeckTop(craft, stand, "the level deck");

        try (ConfigFlag noShipGravity = ConfigFlag.set(commands(), "shipGravityByDefault", false)) {
            double[][] away = deckBasis(craft, toWorld(craft, 0, 0, 0));
            Window.Read<Double> behind = () -> {
                ShipInfo s = ShipInfo.byId(c -> read(c).raw(), 0, craft.shipId);
                return -(s.x * away[0][0] + s.y * away[0][1] + s.z * away[0][2]);
            };
            travelUntil(craft, away, 0, behind, behind.read() - SITE_CLEARANCE,
                    "the craft must be leaving the launch site");

            double[] o = toWorld(craft, 0, 0, 0);
            double[][] basis = deckBasis(craft, o);
            double[] p = deckPoint(craft, stand);
            double sx = p[0] - craft.seat.seatX, sz = p[2] - craft.seat.seatZ;
            java.util.List<int[]> block = blockBesideTheStand(o, basis, sx + STAND_HALF_WIDTH, sz);
            for (int[] c : block) {
                arrange("stellurgytest place 0 " + c[0] + " " + c[1] + " " + c[2] + " minecraft:stone").requireOk();
            }
            ShipInfo pose = ShipInfo.byId(c -> read(c).raw(), 0, craft.shipId);
            double[] pivot = onTheDeck(o, basis, pose.x, pose.y, pose.z);
            double[] middle = new double[3];
            for (int[] c : block) {
                double[] m = onTheDeck(o, basis, c[0] + 0.5, c[1] + 0.5, c[2] + 0.5);
                for (int k = 0; k < 3; k++) {
                    middle[k] += m[k] / block.size();
                }
            }
            double turn = Math.toDegrees(Math.atan2(middle[0] - pivot[0], middle[2] - pivot[2])
                    - Math.atan2(sx - pivot[0], sz - pivot[2]));
            requireArranged("the yaw that brings the block over the stand must be a turn the deck can take ("
                    + turn + " degrees about deck point " + java.util.Arrays.toString(pivot) + ")",
                    turn >= 5.0 && turn <= 90.0);
            FreeFlightPhysics.Quat to = FreeFlightPhysics.Quat.fromAxisAngle(0, 1, 0, turn)
                    .mul(new FreeFlightPhysics.Quat(pose.qw, pose.qx, pose.qy, pose.qz));
            long turning = deckLog.markInstrumented();
            requireArranged("the attitude hold must accept the yaw", arrange("stellurgytest vs point-by-id 0 "
                    + craft.shipId + " " + to.w + " " + to.x + " " + to.y + " " + to.z).bool("commanded"));
            slewTo(craft.shipId, q -> arcBetween(q, to) <= SLEW_ARRIVED_RAD,
                    "a probe-held yaw of this ship within " + SLEW_ARRIVED_RAD + " rad of the turn that"
                            + " brings the block over where the stand began",
                    "the yaw that brings the block over where the stand began must be reached");

            double[] o2 = toWorld(craft, 0, 0, 0);
            double[][] basis2 = deckBasis(craft, o2);
            double overStart = footprintOverlap(o2, basis2, block, sx, sz);
            requireArranged("the turn must have brought the block over where the stand began (their footprints"
                    + " overlap by " + overStart + ")", overStart >= TURN_OVER_START);
            double bottom = lowFace(craft, block, 1);
            double[] q = deckPoint(craft, stand);
            double feet = q[1] - craft.seat.seatY;
            requireArranged("the block must still stand at the stand's height after the turn (its bottom "
                    + bottom + " above the deck, the stand from " + feet + " to " + (feet + STAND_HEIGHT) + ")",
                    bottom > feet && bottom < feet + STAND_HEIGHT - 0.1);
            String edges = Events.recordsWhereAll(deckLog.since(turning, "deck_released"), "e", String.valueOf(stand))
                    + " " + Events.recordsWhereAll(deckLog.since(turning, "deck_entered"), "e", String.valueOf(stand));
            Reply hold = read("stellurgytest vs player-ship-data 0 " + stand + " " + craft.shipId);
            assertTrue("a world block the craft's turn carries into a stand must push it, and the deck keep it: held"
                    + " by " + hold.textOr("deckHeldBy", "none") + "; its edges in the turn " + edges,
                    craft.shipId.equals(hold.textOr("deckHeldBy", "")));
            double inside = footprintOverlap(o2, basis2, block, q[0] - craft.seat.seatX, q[2] - craft.seat.seatZ);
            assertTrue("a world block the craft's turn carries into a stand must push it ahead, never turn into it:"
                    + " their footprints overlap by " + inside + " (the stand at " + java.util.Arrays.toString(q)
                    + ", it began at " + sx + ", " + sz + "; the turn " + turn + " degrees about "
                    + java.util.Arrays.toString(pivot) + "; the block " + wallInTheDeckFrame(craft, block)
                    + "; its edges in the turn " + edges + ")", inside <= CARRY_TOLERANCE);
        }
    }

    /** Where the turned-into stand starts, from the seat's corner: the carried block's clear row. */
    private static final double TURN_STAND_DX = 0.5;
    private static final double TURN_STAND_DZ = 2.5;

    /**
     * How far along +X the craft is driven before it turns: its 5x5 deck's corners sweep 3.5 blocks from its
     * middle, and the launch site's tower and builder stand within 2.5 to 3.2 of it.
     */
    private static final double SITE_CLEARANCE = 3.0;

    /**
     * How deep the turned block must stand over where the stand began: well inside the stand's half block, so
     * a stand the deck kept where it was is plainly inside the block.
     */
    private static final double TURN_OVER_START = 0.2;

    /** World point {@code (wx, wy, wz)} on the deck's axes, from {@code o}. */
    private static double[] onTheDeck(double[] o, double[][] basis, double wx, double wy, double wz) {
        double[] r = {wx - o[0], wy - o[1], wz - o[2]};
        double[] d = new double[3];
        for (int k = 0; k < 3; k++) {
            d[k] = r[0] * basis[k][0] + r[1] * basis[k][1] + r[2] * basis[k][2];
        }
        return d;
    }

    /**
     * How deep the footprint of a stand standing at {@code (dx, dz)} from the seat's corner and that of any one
     * of {@code cells} overlap on the deck's plane, in blocks: of the four axes that can separate two squares —
     * the deck's two and the cell's two — the least overlap along any; negative is the gap between them. The
     * deeper of the cells. The deck is level, so a world cell stands on it as a square.
     */
    private static double footprintOverlap(double[] o, double[][] basis, java.util.List<int[]> cells, double dx,
                                           double dz) {
        double[][] stand = {{dx - STAND_HALF_WIDTH, dz - STAND_HALF_WIDTH}, {dx + STAND_HALF_WIDTH, dz - STAND_HALF_WIDTH},
                {dx + STAND_HALF_WIDTH, dz + STAND_HALF_WIDTH}, {dx - STAND_HALF_WIDTH, dz + STAND_HALF_WIDTH}};
        double deepest = Double.NEGATIVE_INFINITY;
        for (int[] c : cells) {
            double[][] cell = new double[4][];
            for (int i = 0; i < 4; i++) {
                double[] d = onTheDeck(o, basis, c[0] + (i == 1 || i == 2 ? 1 : 0), c[1],
                        c[2] + (i >= 2 ? 1 : 0));
                cell[i] = new double[]{d[0], d[2]};
            }
            double[][] axes = {{1, 0}, {0, 1}, unit(cell[1], cell[0]), unit(cell[3], cell[0])};
            double least = Double.POSITIVE_INFINITY;
            for (double[] a : axes) {
                double[] s = projected(stand, a), k = projected(cell, a);
                least = Math.min(least, Math.min(s[1], k[1]) - Math.max(s[0], k[0]));
            }
            deepest = Math.max(deepest, least);
        }
        return deepest;
    }

    private static double[] unit(double[] to, double[] from) {
        double x = to[0] - from[0], z = to[1] - from[1], n = Math.hypot(x, z);
        return new double[]{x / n, z / n};
    }

    /** The span {lo, hi} of {@code corners} along {@code axis}. */
    private static double[] projected(double[][] corners, double[] axis) {
        double lo = Double.POSITIVE_INFINITY, hi = Double.NEGATIVE_INFINITY;
        for (double[] c : corners) {
            double v = c[0] * axis[0] + c[1] * axis[1];
            lo = Math.min(lo, v);
            hi = Math.max(hi, v);
        }
        return new double[]{lo, hi};
    }

    /**
     * Pins C30 ENT-10, a squeeze against a block standing ON the deck: a stand beside the hold's chest, and a
     * world block on its other side that the craft's travel carries into it. The block pushes the stand along
     * the deck until the chest stops it; the chest then takes the whole push, so the stand is left between the
     * world and the craft and the deck lets it go — the first {@code deck_released} naming the stand after the
     * travel began says {@code crushed}.
     *
     * <p>The chest stands at the seat's +X ({@code with-pilot-deck-and-hold}), the stand in the chest's row on
     * its +X side, and the block on the stand's +X side; the craft is driven along +X, away from the launch
     * site's tower, so the block comes along −X — through the stand's place and to {@link #SQUEEZE_DEPTH} short
     * of where a stand stopped against the chest would end, never to the chest itself. Positive precondition on
     * the same instrument: the deck took the stand ({@code deck_entered}). Does not see a squeeze into the deck
     * (its own scenario), what the world then does with the stand, a player, or the client.</p>
     */
    @RedWitness(member = "DeckWorldCollision#afterCarry",
            at = "List<AxisAlignedBB> own = body.world.getCollisionBoxes(null, end.grow(PUSH_REACH + length(push)));",
            replacedBy = "List<AxisAlignedBB> own = new ArrayList<>();",
            fails = "a stand a world block presses against a chest on the deck must be let go crushed",
            on = "2026-10-26")
    @Pins("ENT-10")
    @Regions(of = "ENT-10", value = {"squeezed"})
    @Test
    public void aStandAWorldBlockPressesAgainstAChestOnTheDeckIsLetGoCrushed() throws Exception {
        // SILENCE-IS-THE-ANSWER: an empty release window fails the verdict below, never passes it.
        requireOneGOverworld();
        Craft craft = buildCraft("with-pilot-deck-and-hold");
        Reply chest = read("stellurgytest block at 0 " + (craft.seat.seatX + 1) + " " + craft.seat.seatY + " "
                + craft.seat.seatZ);
        requireArranged("the hold's chest must stand on the deck at the seat's +X: " + chest,
                "minecraft:chest".equals(chest.textOr("block", "")));
        int stand = standOnTheDeck(craft, CHEST_SQUEEZE_STAND_DX, CHEST_SQUEEZE_STAND_DZ);
        fitAGravityDevice(craft, stand);
        rollTo(craft, 0.0);
        requireArranged("the deck must be level, so the block's faces are the deck's (deck-up world Y "
                + deckUpY(craft) + ")", deckUpY(craft) >= LEVEL_UP_Y);
        onTheDeckTop(craft, stand, "the level deck");

        try (ConfigFlag noShipGravity = ConfigFlag.set(commands(), "shipGravityByDefault", false)) {
            double startMaxX = deckPoint(craft, stand)[0] - craft.seat.seatX + STAND_HALF_WIDTH;
            double[] o = toWorld(craft, 0, 0, 0);
            double[][] basis = deckBasis(craft, o);
            java.util.List<int[]> block = blockBesideTheStand(o, basis, startMaxX, CHEST_SQUEEZE_STAND_DZ);
            for (int[] c : block) {
                arrange("stellurgytest place 0 " + c[0] + " " + c[1] + " " + c[2] + " minecraft:stone").requireOk();
            }
            double stopped = CHEST_FAR_FACE + 2 * STAND_HALF_WIDTH;
            long mark = deckLog.markInstrumented();
            carryTheBlockTo(craft, basis, block, 0, stopped - SQUEEZE_DEPTH);

            double face = lowFace(craft, block, 0);
            requireArranged("the block must have come past where a stand stopped against the chest ends (its face at "
                    + face + ", that stand's near side at " + stopped + ")", face <= stopped - 0.05);
            java.util.List<String> releases = Events.recordsWhereAll(deckLog.since(mark, "deck_released"), "e",
                    String.valueOf(stand));
            // As in the deck-squeeze form: writes name the writer that mapped the stand in, gates
            // say the crush branch itself ran.
            String writes = Events.recordsWhereAll(deckLog.since(mark, "deck_world_write"), "e",
                    String.valueOf(stand)).toString();
            String gates = Events.recordsWhereAll(deckLog.since(mark, "deck_crush_gate"), "e",
                    String.valueOf(stand)).toString();
            // As in the deck-squeeze form: writes name the writer that mapped the stand in, gates
            // say the crush branch itself ran, and the carry decisions say which branch declined.
            String carriesRaw = deckLog.since(mark, "after_carry");
            String carryDecisions = "after_carry ran "
                    + Events.recordsWhereAll(carriesRaw, "e", String.valueOf(stand)).size() + " times for it, crushing "
                    + Events.recordsWhereAll(carriesRaw, "e", String.valueOf(stand), "out", "crushed")
                    + ", moving " + Events.recordsWhereAll(carriesRaw, "e", String.valueOf(stand), "out", "moved")
                    + ", the crossing question asked "
                    + (Events.recordsWhereAll(deckLog.since(mark, "carry_entered"), "found", "no").size()
                    + Events.recordsWhereAll(deckLog.since(mark, "carry_entered"), "found", "yes").size())
                    + " times, found " + Events.recordsWhereAll(deckLog.since(mark, "carry_entered"), "found", "yes")
                    + ", push passes " + deckLog.since(mark, "carry_pass");
            assertTrue("a stand a world block presses against a chest on the deck must be let go crushed: the stand's"
                    + " releases " + releases + ", its deck point " + java.util.Arrays.toString(deckPoint(craft, stand))
                    + ", the block's face at " + face + ", world writes on it through the window " + writes
                    + ", crush gates that ran for it " + gates + ", " + carryDecisions, !releases.isEmpty()
                    && "crushed".equals(Events.text(releases.get(0), "reason")));
        }
    }

    /**
     * Where the chest-squeezed stand starts, from the seat's corner: in the chest's row, its −X side a quarter
     * block clear of the chest's +X face — so the block pushes it before the squeeze — and short of the deck's
     * +X edge at 3.
     */
    private static final double CHEST_SQUEEZE_STAND_DX = 2.5;
    private static final double CHEST_SQUEEZE_STAND_DZ = 0.5;

    /**
     * The hold chest's +X face, from the seat's corner: its cell is the seat's +1, and a lone chest's box ends
     * 0.9375 into it (vanilla {@code BlockChest.NOT_CONNECTED_AABB}).
     */
    private static final double CHEST_FAR_FACE = 1.9375;

    /**
     * Where the carried block's stand starts, from the seat's corner: in a row far enough from the seat's that
     * no cell of a block crossing it reaches the seat's row, which ends at 1, and with a block of deck to give
     * on its −X side.
     */
    private static final double CARRY_STAND_DX = 0.5;
    private static final double CARRY_STAND_DZ = 2.5;

    /** Where the squeezed stand starts: in the same clear row, so nothing of the craft stands over it. */
    private static final double SQUEEZE_STAND_DX = 0.5;
    private static final double SQUEEZE_STAND_DZ = 2.5;

    /**
     * How far into the stand's height the squeezing block is brought down: past the squeeze, which comes at
     * its top, and a block and a half clear of the deck, so the stop's run-on cannot bring it to the craft.
     */
    private static final double SQUEEZE_DEPTH = 0.3;

    /** How far past where the stand began the carried block is driven. */
    private static final double PUSH_BEYOND = 1.0;

    /** The deck-up world Y of a deck level within a degree: a block's corners then stand within 0.02 of its faces. */
    private static final double LEVEL_UP_Y = 0.99985;

    /**
     * How far the stand may seem to stand inside the carried block's face: the 0.02 a degree of tilt moves a
     * corner past the face, and a tick of the craft's travel; a block that passed through leaves half a block.
     */
    private static final double CARRY_TOLERANCE = 0.05;

    /** The commanded speed of the carrying craft, blocks a second: an eightieth of a block a tick. */
    private static final double CARRY_SPEED = 0.25;

    /**
     * The commanded speed of the lift that clears a hull of the world before a travel is armed, blocks a second.
     * A pad's contact can only push a hull away from it, so any vertical command parts them however firmly the
     * solve's friction held them; this speed sets only how long the parting takes, and with it the dose the lift
     * commits before its gate names the hull free — a skin's depth plus the await's read cadence when the hull
     * was touching, the command's latency alone when it was already clear — which stays far under the tightest
     * margin a consuming arrange leaves (the climbing squeeze's block, 0.1 above the stand its crush comes to).
     */
    private static final double CARRY_LIFT_SPEED = 0.125;

    /**
     * Ticks the clearing lift's gate will wait over. A touching hull parts within a skin (0.05 blocks) at
     * {@link #CARRY_LIFT_SPEED} in a handful of ticks, and the await reads every five; a hull that cannot part
     * from the world inside this fails as an arrangement naming the settle chain that held it.
     */
    private static final int LIFT_CLEAR_BUDGET_TICKS = 100;

    /**
     * Ticks given the craft to reach its speed before the block's rate is read. Measured 2026-10-24 at twice
     * this speed: a dose that assumed the commanded speed from the first tick fell about 0.75 blocks short, about
     * three seconds of acceleration's worth; this is that, at the slower speed, with room.
     */
    private static final int CARRY_ACCEL_TICKS = 60;

    /** Ticks the block's rate across the deck is read over. */
    private static final int CARRY_RATE_TICKS = 10;

    /** Ticks for the craft to come to rest after the stop: the acceleration's own time, and as much again. */
    private static final int CARRY_STOP_TICKS = 120;

    /**
     * The largest stretch {@link #travelUntil}'s arrival link will wait over, in server ticks.
     * Derived, not chosen: the clearance it travels is {@link #SITE_CLEARANCE} = 3 blocks, and the
     * slowest measured crawl (the railed turn-carry craft, 6.577e-4 blocks a tick — its hull's
     * announced authority limit, not a defect) asks 3/6.577e-4 ≈ 4 560 ticks for it; the budget
     * holds a third again. A travel that cannot arrive inside it fails as an arrangement naming
     * its measured rate.
     */
    private static final int TRAVEL_BUDGET_TICKS = 6000;

    /**
     * How far above the deck the carried block's bottom is at least. Measured 2026-10-24: at 0.05 the craft
     * was knocked off its travel — its path turned upward and slowed twentyfold — the tick the block came wholly
     * over the deck, which is the substrate meeting a world block that close to the craft. Half a block keeps it
     * clear, and a block from there to 1.5 still meets the 1.975-high stand.
     */
    private static final double BLOCK_CLEARS_DECK = 0.5;

    /**
     * The world cells of a block standing over the deck on the stand's +X side: the one column whose face toward
     * the stand is 0.1 to 1.1 past {@code standMaxX}, at the one height whose bottom clears the deck by
     * {@link #BLOCK_CLEARS_DECK} to a block more — under the stand's top — and every depth crossing the stand's
     * row at {@code dz}.
     */
    private java.util.List<int[]> blockBesideTheStand(double[] o, double[][] basis, double standMaxX, double dz) {
        java.util.List<int[]> cells = new java.util.ArrayList<>();
        int x0 = (int) Math.floor(o[0]) - 4, y0 = (int) Math.floor(o[1]) - 2, z0 = (int) Math.floor(o[2]) - 4;
        for (int x = x0; x <= x0 + 10; x++) {
            for (int y = y0; y <= y0 + 5; y++) {
                for (int z = z0; z <= z0 + 9; z++) {
                    double[] s = cellSpan(o, basis, x, y, z);
                    boolean beside = s[0] >= standMaxX + 0.1 && s[0] < standMaxX + 1.1;
                    boolean over = s[1] >= BLOCK_CLEARS_DECK && s[1] < BLOCK_CLEARS_DECK + 1.0;
                    boolean inRow = s[2] < dz + STAND_HALF_WIDTH && s[5] > dz - STAND_HALF_WIDTH;
                    if (beside && over && inRow) {
                        cells.add(new int[]{x, y, z});
                    }
                }
            }
        }
        requireArranged("a block must stand over the deck beside the stand, in its row: " + cells.size() + " cells",
                !cells.isEmpty());
        return cells;
    }

    /**
     * The world cells of a block hanging over a stand standing at {@code (dx, dz)} from the seat's corner: the
     * one height whose bottom is 0.1 to 1.1 above the stand's top, and every cell across and along the deck that
     * meets the stand's footprint.
     */
    private java.util.List<int[]> blockAboveTheStand(double[] o, double[][] basis, double dx, double dz) {
        java.util.List<int[]> cells = new java.util.ArrayList<>();
        int x0 = (int) Math.floor(o[0]) - 4, y0 = (int) Math.floor(o[1]) - 1, z0 = (int) Math.floor(o[2]) - 4;
        for (int x = x0; x <= x0 + 10; x++) {
            for (int y = y0; y <= y0 + 6; y++) {
                for (int z = z0; z <= z0 + 9; z++) {
                    double[] s = cellSpan(o, basis, x, y, z);
                    boolean above = s[1] >= STAND_HEIGHT + 0.1 && s[1] < STAND_HEIGHT + 1.1;
                    boolean over = s[0] < dx + STAND_HALF_WIDTH && s[3] > dx - STAND_HALF_WIDTH
                            && s[2] < dz + STAND_HALF_WIDTH && s[5] > dz - STAND_HALF_WIDTH;
                    if (above && over) {
                        cells.add(new int[]{x, y, z});
                    }
                }
            }
        }
        requireArranged("a block must hang over the stand: " + cells.size() + " cells", !cells.isEmpty());
        return cells;
    }

    /**
     * Drive the craft, holding its pose, at {@link #CARRY_SPEED} along the deck's +{@code axis} — so the world,
     * and {@code block} with it, moves along the deck's −{@code axis} — until the block's low face on that axis
     * is at {@code target} from the seat's corner, and stop it ({@link #travelUntil}).
     */
    private void carryTheBlockTo(Craft craft, double[][] basis, java.util.List<int[]> block, int axis,
                                 double target) throws Exception {
        travelUntil(craft, basis, axis, () -> lowFace(craft, block, axis), target,
                "the craft must be carrying the block toward the stand");
    }

    /**
     * Drive the craft, holding its pose, at {@link #CARRY_SPEED} along the deck's +{@code axis} until
     * {@code falling} — a reading the travel lowers — is at {@code target}, and stop it. The arrival is
     * a LINK, not a dose: the ship moves on the substrate's own wall-clocked physics thread, so a
     * stretch of game ticks advances it by however many physics steps happened to fit in the wall time
     * those ticks took, and a dose computed from a window-measured rate gambles on that coupling —
     * measured 2026-12-16, a class run's computed dose landed the carried block 0.32 blocks short of
     * the verdict's own floor (0.82 short of the commanded target) while the hull reported full
     * delivery. The wait links on the position the flight computer's own tick publishes
     * ({@code afc_position}), carried into the caller's reading by the offset the held pose makes
     * constant: a world-fixed block's deck-frame face falls exactly as the ship's datum rises along
     * the carry axis, so {@code face + datum·dir} does not move while the block stands in the world,
     * and the arrival {@code face <= target} is {@code datum·dir >= face + datum·dir - target}. The
     * window before it stays for what it is for — the gate's floor and the message's named rate.
     */
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), CARRY_ACCEL_TICKS);",
            why = "the dose of the craft's acceleration from rest; the rate is read after it")
    @Wait(shape = Wait.Shape.WINDOW, at = "Window<Double> moving = Window.over(",
            why = "the reading's rate, the change of two reads over the ticks that passed")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), CARRY_STOP_TICKS);",
            why = "the dose that lets the craft come to rest after the stop; what is read after it is a finished travel")
    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.advance(client(), GameTicks.server(), 20);",
            why = "the gap between the two phys-diag reads at a timed-out travel: their difference in the computer's"
                    + " own step counter is the measurement, a solver still stepping the craft against one that"
                    + " dropped it, and no record carries it because phys-diag cannot be sampled on the way - it"
                    + " force-loads the computer's chunk, and the watcher must not be a load source in the very"
                    + " travel it watches.")
    private void travelUntil(Craft craft, double[][] basis, int axis, Window.Read<Double> falling, double target,
                             String why) throws Exception {
        ShipInfo pose = ShipInfo.byId(c -> read(c).raw(), 0, craft.shipId);
        // The travel runs under a physics-step window so the force census can flow: a craft that
        // stalls mid-travel is told apart at the timeout between a solver that stopped stepping it
        // (no force records at all) and a drive that stopped pushing (records whose force is zero),
        // and those records flow only while a window is open on the world.
        Reply watched = Reply.of(read("stellurgytest vs flight-model-by-id 0 " + craft.shipId).raw());
        requireArranged(why + " — the travelling craft's flight computer must resolve to be watched: "
                + watched, watched.boolOr("found", false));
        ServerWindow forces = ServerWindow.open(c -> read(c).raw(),
                "dev.stannismod.stellurgy.test.trace.PhysicsStepWindow", 0,
                watched.integer("afcX"), watched.integer("afcY"), watched.integer("afcZ"));
        Events positions = new Events(c -> read(c).raw(),
                ticks -> GameTicks.advance(client(), GameTicks.server(), ticks), evictionReports());
        try {
            // The travel is armed only once the hull is CLEAR of the world, and the lift is what
            // makes it so. A hull still touching its pad when the drive engages is held there by
            // the contact solve's friction: measured 2026-12-17, a landed craft delivered the full
            // surge every step against contacts that never opened (64983 of them over 35272
            // collider ticks, the bottom edge unmoved) and never travelled, while an airborne one
            // carried the same load at the commanded speed. A pad's contact can only push a hull
            // away from it, so a vertical command always parts them; the travel's own velocity
            // then takes over from the lift's.
            long liftMark = positions.markInstrumented();
            requireArranged("the computer must take the clearing lift at the held pose", arrange("stellurgytest vs"
                    + " force-vel-pose-by-id 0 " + craft.shipId + " 0.0 " + CARRY_LIFT_SPEED + " 0.0 " + pose.qw
                    + " " + pose.qx + " " + pose.qy + " " + pose.qz).bool("commanded"));
            positions.awaitMatching(liftMark, "collider_settle",
                    reply -> Events.recordsWhereAll(reply, "vsShip", craft.shipId).stream()
                            .anyMatch(r -> Events.number(r, "own") == 0.0),
                    "for this craft, a settled collider step holding none of its hull",
                    why + " — the craft must lift clear of the world before the travel is armed: a hull"
                            + " still touching its pad is held by the contact solve's friction against the"
                            + " drive's whole authority",
                    LIFT_CLEAR_BUDGET_TICKS);
            requireArranged("the computer must take the travel at the held pose", arrange("stellurgytest vs"
                    + " force-vel-pose-by-id 0 " + craft.shipId + " " + (basis[axis][0] * CARRY_SPEED) + " "
                    + (basis[axis][1] * CARRY_SPEED) + " " + (basis[axis][2] * CARRY_SPEED) + " " + pose.qw + " "
                    + pose.qx + " " + pose.qy + " " + pose.qz).bool("commanded"));
            GameTicks.advance(client(), GameTicks.server(), CARRY_ACCEL_TICKS);
            Window<Double> moving = Window.over(falling, client(), GameTicks.server(),
                    ticks -> GameTicks.advance(client(), GameTicks.server(), ticks), CARRY_RATE_TICKS);
            double rate = -moving.rate(f -> f);
            // The gate the control contract leaves us (C9 SHIPCTL-2): the per-axis magnitude a hull
            // delivers is its own clean authority in the signed direction, so a LOADED hull answers a
            // commanded speed with whatever its actuators hold, and the world answers the hull with
            // whatever it is pushing through — measured 2026-12-16, the turn-carry craft travelled at
            // ~5% of the commanded speed in a class run while reporting FULL delivery (saturated
            // false): the drag was contact, not authority, and no flag announces the world pushing
            // back because nothing is degrading. What the arrange may demand is that the craft MOVES
            // (this floor, with the falling read signing the direction); when the rate is slow, the
            // message NAMES the hull's own delivery state beside it, so the slow travel is read, not
            // guessed, and the arrival link below bounds the travel's stretch.
            boolean saturated = Reply.of(read("stellurgytest vs flight-model-by-id 0 " + craft.shipId).raw())
                    .bool("saturated");
            System.out.println("[deck-living] travel rate=" + rate + " of the commanded "
                    + (CARRY_SPEED * SECONDS_PER_TICK) + " a tick, saturated=" + saturated);
            requireArranged(why + ", the craft must travel (its rate " + rate + " a tick against the "
                    + (CARRY_SPEED * SECONDS_PER_TICK) + " commanded, " + moving + ", the hull reporting "
                    + (saturated ? "less than asked — its own announced authority limit" : "full delivery")
                    + ")", rate > 0.0);
            double faceNow = falling.read();
            ShipInfo now = ShipInfo.byId(c -> read(c).raw(), 0, craft.shipId);
            double[] dir = basis[axis];
            double datumNow = now.x * dir[0] + now.y * dir[1] + now.z * dir[2];
            double arriveAt = faceNow + datumNow - target;
            long mark = positions.markInstrumented();
            try {
                ArrangementFailure.arranged(() -> positions.awaitMatching(mark, "afc_position",
                        reply -> {
                            for (String record : Events.recordsWhereAll(reply, "vsShip", craft.shipId, "via", "probe")) {
                                double along = Events.number(record, "x") * dir[0]
                                        + Events.number(record, "y") * dir[1] + Events.number(record, "z") * dir[2];
                                if (along >= arriveAt) {
                                    return true;
                                }
                            }
                            return false;
                        },
                        "a probe-driven position of this ship with its datum at " + arriveAt + " along the carry axis",
                        why + ", the craft must arrive (its reading at " + faceNow + " falling to " + target
                                + " at the measured " + rate + " a tick)",
                        TRAVEL_BUDGET_TICKS));
            } catch (ArrangementFailure stalled) {
                // Read here and not inside the wait on purpose: phys-diag force-loads the computer's
                // chunk, so sampling it along the way would make the watcher a load source in the very
                // travel it watches. Two reads 20 ticks apart - controllerTicks rising between them
                // means the solver kept stepping the craft and the drive stopped pushing; flat means
                // the physics loop's own gates dropped the ship; and the force census the window made
                // flow names which of the two the stall was.
                //
                // The window is CLOSED before anything else so its own summary joins the message: the
                // velocity the solver carried at the window's FIRST step against its last (a craft
                // born already held reads slow from the first sample; a craft that travelled and
                // stopped reads fast then zero), the collider's steps against the ones that found
                // contacts, and the underside's lowest standing - the three facts that separate a
                // hull pinned by contact from one whose drive never reached it, which no force record
                // can name because the census sees the push, not the pin. The finally's own close is
                // idempotent, so closing here costs nothing.
                forces.close();
                String diag = "stellurgytest vs phys-diag 0 " + craft.shipId + " " + watched.integer("afcX") + " "
                        + watched.integer("afcY") + " " + watched.integer("afcZ");
                Reply gates = Reply.of(read(diag).raw());
                long stepped = gates.integerOr("controllerTicks", -1);
                GameTicks.advance(client(), GameTicks.server(), 20);
                Reply gatesAgain = Reply.of(read(diag).raw());
                throw new ArrangementFailure(stalled.getMessage()
                        + " | the craft's physics, read at the timeout and 20 ticks later: " + gates.raw()
                        + " then " + gatesAgain.raw() + " (controllerTicks " + stepped + " -> "
                        + gatesAgain.integerOr("controllerTicks", -1) + ")"
                        + " | the forces the solver was handed for this craft since the mark: "
                        + Events.recordsWhereAll(positions.since(mark, "ship_force_applied"),
                                "vsShip", craft.shipId)
                        + " | the lift-and-travel's own window, written at the timeout: "
                        + Events.recordsWhereAll(positions.since(mark, "physics_step_window"),
                                "afcX", String.valueOf(watched.integer("afcX"))));
            }
            stopTheCraft(craft);
            GameTicks.advance(client(), GameTicks.server(), CARRY_STOP_TICKS);
        } finally {
            forces.close();
        }
    }

    /** The low face of {@code block} on the deck's {@code axis}, from the seat's corner, as the deck sees it now. */
    private double lowFace(Craft craft, java.util.List<int[]> block, int axis) throws Exception {
        double[] o = toWorld(craft, 0, 0, 0);
        double[][] basis = deckBasis(craft, o);
        double face = Double.POSITIVE_INFINITY;
        for (int[] c : block) {
            face = Math.min(face, cellSpan(o, basis, c[0], c[1], c[2])[axis]);
        }
        return face;
    }

    /** Command the craft to stand still at the pose it holds. */
    private void stopTheCraft(Craft craft) throws Exception {
        ShipInfo pose = ShipInfo.byId(c -> read(c).raw(), 0, craft.shipId);
        requireArranged("the computer must take the stop", arrange("stellurgytest vs force-vel-pose-by-id 0 "
                + craft.shipId + " 0 0 0 " + pose.qw + " " + pose.qx + " " + pose.qy + " " + pose.qz).bool("commanded"));
    }

    /**
     * Pins C8 CREW-C17 (the hold is the craft's field): with no built-in ship gravity a craft that carries no
     * gravity device has no field, so its deck holds nobody — a stand the deck holds while the config gives
     * every craft one g is let go the moment it stops, for want of a field: the link {@code deck_released}
     * naming the stand and that reason.
     *
     * <p>Positive precondition on the same instrument: the deck took the stand ({@code deck_entered}) and holds
     * it before the switch. Does not see where the stand goes once let go (the physics substrate's), a player,
     * nor the client's own hold of its player.</p>
     */
    @RedWitness(member = "DeckBoarding#craftFieldReaches",
            at = "return craftFieldCoverage(entity, shipId, local).orElse(false);",
            replacedBy = "return true;",
            fails = "with no ship gravity, a craft with no gravity device must hold nobody", on = "2026-11-27")
    @Pins("CREW-C17")
    @Test
    public void aCraftWithNoGravityDeviceHoldsNobodyWithoutShipGravity() throws Exception {
        Craft craft = buildCraft();
        int stand = standOnTheDeck(craft, 1.0, 1.0);
        requireHeldBy(craft, stand, "CONTROL: with built-in ship gravity the deck holds the stand, or the release"
                + " below is not the switch's");

        long mark = deckLog.markInstrumented();
        try (ConfigFlag noShipGravity = ConfigFlag.set(commands(), "shipGravityByDefault", false)) {
            deckLog.awaitRecordWithFields(mark, "deck_released",
                    "with no ship gravity, a craft with no gravity device must hold nobody",
                    RELEASE_LINK_TICKS, "e", String.valueOf(stand), "reason", "noField");
        }
    }

    /**
     * Pins C8 CREW-C17 (the hold is the craft's field): with no built-in ship gravity an area gravity block
     * standing on the craft is its gravity device, and its field holds the crew it covers — a stand on the deck
     * stays held across a window after the switch — and its crew goes when the block does: the block broken, the
     * deck lets the stand go for want of a field.
     *
     * <p>The device's field points into the deck ({@link #fitAGravityDevice}). The held verdict is a chain:
     * no {@code deck_released} naming the stand from an instrumented mark, and the hold read off the stand at
     * the window's end. Does not see a field that covers only part of a deck (the block's reach is at least ten
     * blocks, past every edge of this one), a field on another craft or in the world, nor the client's half.</p>
     */
    @RedWitness(verdict = "must hold the crew it covers", member = "GravityResolution#craftFieldCovers",
            at = "&& entry.getValue().coverage(subspacePoint) > 0", replacedBy = "&& false",
            fails = "a gravity block on a craft must hold the crew it covers", on = "2026-10-21")
    @RedWitness(verdict = "must let its crew go when the block goes", member = "DeckFrameTick#runInDeckFrame",
            at = "if (!DeckBoarding.craftFieldReaches(entity, shipId, local)) {", replacedBy = "if (Boolean.FALSE) {",
            fails = "a craft whose gravity block is broken must let its crew go", on = "2026-10-21")
    @Pins("CREW-C17")
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.advance(client(), GameTicks.server(), FIELD_HOLD_WINDOW_TICKS);",
            why = "staying held is a state over a stretch; the release a failure would publish is read over all of it")
    public void aGravityBlockOnTheCraftHoldsTheCrewItCoversAndLetsItGoWhenItGoes() throws Exception {
        Craft craft = buildCraft();
        int stand = standOnTheDeck(craft, 1.0, 1.0);
        CraftGravityDevice device = fitAGravityDevice(craft, stand);

        long mark = deckLog.markInstrumented();
        try (ConfigFlag noShipGravity = ConfigFlag.set(commands(), "shipGravityByDefault", false)) {
            GameTicks.advance(client(), GameTicks.server(), FIELD_HOLD_WINDOW_TICKS);
            Reply hold = read("stellurgytest vs player-ship-data 0 " + stand + " " + craft.shipId);
            boolean released = !Events.recordsWhere(deckLog.since(mark, "deck_released"), "e",
                    String.valueOf(stand)).isEmpty();
            assertTrue("a gravity block on a craft must hold the crew it covers: held by "
                    + hold.textOr("deckHeldBy", "none") + ", released in the window " + released,
                    !released && craft.shipId.equals(hold.textOr("deckHeldBy", "")));

            long broken = deckLog.markInstrumented();
            device.breakIt(c -> arrange(c).raw());
            deckLog.awaitRecordWithFields(broken, "deck_released",
                    "a craft whose gravity block is broken must let its crew go",
                    RELEASE_LINK_TICKS, "e", String.valueOf(stand), "reason", "noField");
        }
    }

    /** The window a stand on a deck with a gravity device is watched staying held, in server ticks. */
    private static final int FIELD_HOLD_WINDOW_TICKS = 60;

    /**
     * The device's pull, in hundredths of a g: into the deck, so it adds nothing ALONG the deck — the share the
     * slide scenarios predict — and far below the one g an overturned deck's crew must fall away against.
     */
    private static final int DEVICE_HUNDREDTHS = 10;

    /**
     * A craft with a gravity device of its own ({@link CraftGravityDevice#besideTheDeck}), pulling
     * {@link #DEVICE_HUNDREDTHS} into the deck; and the premise that production's own resolution reads its
     * field where {@code stand} stands.
     */
    private CraftGravityDevice fitAGravityDevice(Craft craft, int stand) throws Exception {
        CraftGravityDevice device = CraftGravityDevice.besideTheDeck(c -> read(c).raw(), c -> arrange(c).raw(),
                c -> act(c).raw(), deckLog, RELEASE_LINK_TICKS, 0, craft.seat.seatX, craft.seat.seatY,
                craft.seat.seatZ, DEVICE_HUNDREDTHS);
        double[] p = deckPoint(craft, stand);
        double[] w = toWorld(craft, p[0] - craft.seat.seatX, p[1] - craft.seat.seatY, p[2] - craft.seat.seatZ);
        device.requireFieldAt(c -> read(c).raw(), w[0], w[1], w[2], "where the stand stands");
        return device;
    }

    /** The server's log, read for the deck frame's records about this scenario's body. */
    private final Events deckLog =
            new Events(c -> read(c).raw(), ticks -> GameTicks.advanceWorld(client(), 0, ticks), evictionReports());

    /**
     * A stand let go a twentieth of a block above the deck at {@code (dx, dz)} from the seat, and held by
     * it: the link {@code deck_entered} naming it.
     */
    private int standOnTheDeck(Craft craft, double dx, double dz) throws Exception {
        double[] at = toWorld(craft, dx, 0.05, dz);
        long mark = deckLog.markInstrumented();
        Reply dropped = arrange("stellurgytest vs drop-stand 0 " + at[0] + " " + at[1] + " " + at[2]);
        int id = dropped.integer("entityId");
        deckLog.awaitRecordWithFields(mark, "deck_entered", "the deck must take the stand let go above it",
                RELEASE_LINK_TICKS, "e", String.valueOf(id));
        requireTicked(craft, id);
        return id;
    }

    /**
     * Premise: the overworld's gravity is one g, the world's gravity every prediction here is computed
     * with. A scenario of this class sets it and puts it back ({@link #withOverworldGravity}).
     */
    private void requireOneGOverworld() throws Exception {
        double g = read("stellurgytest planet info 0").number("gravity");
        requireArranged("the overworld's gravity multiplier must read 1 (reads " + g + ")", Math.abs(g - 1.0) <= 1e-4);
    }

    /** Premise: the block under the stand is iron, the floor {@link #IRON_FRICTION} is the damping of. */
    private void requireIronUnder(Craft craft, int stand) throws Exception {
        double[] p = deckPoint(craft, stand);
        Reply under = read("stellurgytest block at 0 " + (int) Math.floor(p[0]) + " " + (int) Math.floor(p[1] - 0.01)
                + " " + (int) Math.floor(p[2]));
        requireArranged("the stand must stand on iron, whose damping the predicted slide is computed with: " + under,
                "minecraft:iron_block".equals(under.textOr("block", "")));
    }

    /** Premise: the deck that holds {@code stand} now is {@code craft}'s, read off the hold itself. */
    private void requireHeldBy(Craft craft, int stand, String why) throws Exception {
        Reply r = read("stellurgytest vs player-ship-data 0 " + stand + " " + craft.shipId);
        requireArranged(why + ": " + r, craft.shipId.equals(r.textOr("deckHeldBy", "")));
    }

    private void assertClimbingSlide(Craft craft, int stand, long mark, int requestedTicks) throws Exception {
        String bodyReply = deckLog.since(mark, "deck_body_step");
        String accelerationReply = deckLog.since(mark, "craft_acceleration");
        java.util.Map<Long, String> accelerationByTick = new java.util.HashMap<>();
        for (String record : Events.records(accelerationReply)) {
            if (craft.shipId.equals(Events.text(record, "ship"))) {
                accelerationByTick.put((long) Events.number(record, "worldTick"), record);
            }
        }
        java.util.List<String> steps = Events.recordsWhere(bodyReply, "e", Integer.toString(stand));
        requireArranged("a continuous body chain must cover the requested dose: " + bodyReply,
                steps.size() >= requestedTicks);
        String first = steps.get(0);
        requireArranged("the initial condition must be grounded with readable motion: " + first,
                "true".equals(Events.text(first, "grounded"))
                        && "true".equals(Events.text(first, "motionResolved"))
                        && craft.shipId.equals(Events.text(first, "ship")));
        double motionX = Events.number(first, "motionX"), motionZ = Events.number(first, "motionZ");
        double coastingX = motionX, coastingZ = motionZ;
        double expectedX = 0, expectedZ = 0, noThrustX = 0, noThrustZ = 0;
        long previousTick = (long) Events.number(first, "worldTick");
        double previousBodyTick = Events.number(first, "bodyTick");
        for (int i = 1; i < steps.size(); i++) {
            String step = steps.get(i);
            long tick = (long) Events.number(step, "worldTick");
            requireArranged("every simulated body tick must be present: " + step,
                    tick == previousTick + 1 && Events.number(step, "bodyTick") == previousBodyTick + 1);
            requireArranged("the stand must remain grounded with readable motion: " + step,
                    "true".equals(Events.text(step, "grounded"))
                            && "true".equals(Events.text(step, "motionResolved"))
                            && craft.shipId.equals(Events.text(step, "ship")));
            String input = accelerationByTick.get(tick);
            requireArranged("the craft acceleration must be sampled for body tick " + tick + ": " + accelerationReply,
                    input != null && "true".equals(Events.text(input, "sampled")));
            FreeFlightPhysics.Quat inverse = new FreeFlightPhysics.Quat(Events.number(input, "qw"),
                    -Events.number(input, "qx"), -Events.number(input, "qy"), -Events.number(input, "qz"));
            double[] felt = inverse.rotate(-Events.number(input, "ax") / ONE_G,
                    -1.0 - Events.number(input, "ay") / ONE_G, -Events.number(input, "az") / ONE_G);
            double[] worldOnly = inverse.rotate(0, -1, 0);
            double stepX = motionX + IRON_FRICTION * ONE_G * felt[0];
            double stepZ = motionZ + IRON_FRICTION * ONE_G * felt[2];
            expectedX += stepX;
            expectedZ += stepZ;
            motionX = IRON_FRICTION * stepX;
            motionZ = IRON_FRICTION * stepZ;
            double coastX = coastingX + IRON_FRICTION * ONE_G * worldOnly[0];
            double coastZ = coastingZ + IRON_FRICTION * ONE_G * worldOnly[2];
            noThrustX += coastX;
            noThrustZ += coastZ;
            coastingX = IRON_FRICTION * coastX;
            coastingZ = IRON_FRICTION * coastZ;
            previousTick = tick;
            previousBodyTick = Events.number(step, "bodyTick");
        }
        String last = steps.get(steps.size() - 1);
        double actualX = Events.number(last, "x") - Events.number(first, "x");
        double actualZ = Events.number(last, "z") - Events.number(first, "z");
        double predicted = Math.hypot(expectedX, expectedZ);
        requireArranged("the measured thrust must be distinguishable from coasting",
                Math.hypot(expectedX - noThrustX, expectedZ - noThrustZ) > 4 * SLIDE_TOLERANCE * predicted);
        double error = Math.hypot(actualX - expectedX, actualZ - expectedZ);
        System.out.println("[climbing-slide] requested=" + requestedTicks + " recorded=" + steps.size()
                + " actual=(" + actualX + "," + actualZ + ") predicted=(" + expectedX + "," + expectedZ
                + ") relativeError=" + error / predicted);
        assertTrue("with no gravity of its own, a climbing craft's rolled deck must let a stand slide as the"
                + " climb adds to the world's gravity: error=" + error / predicted + " first=" + first
                + " last=" + last, error <= SLIDE_TOLERANCE * predicted);
    }

    /** A world-frame vector on the axes of {@code pose}'s deck: the inverse of its body-to-world turn. */
    private static double[] toDeck(ShipInfo pose, double x, double y, double z) {
        return new FreeFlightPhysics.Quat(pose.qw, -pose.qx, -pose.qy, -pose.qz).rotate(x, y, z);
    }

    /**
     * The steady step a tick of a living body on iron under a pull of {@code felt} g, on the deck's axes:
     * vanilla's sideways law — the pull lands after the move and the iron damps it — gives {@code f·a/(1−f)}
     * along the deck; across it the body is on the floor and does not move.
     */
    private static double[] steadySlide(double[] felt) {
        double k = IRON_FRICTION * ONE_G / (1.0 - IRON_FRICTION);
        return new double[]{k * felt[0], 0.0, k * felt[2]};
    }

    /** The verdict of a slide: the step a simulated tick along the deck, against {@code expected}. */
    private static void assertSlide(String what, Window<double[]> w, int window, double[] expected) {
        double ticked = w.change(p -> p[3]);
        requireArranged("the world must have simulated the stand across the window: " + w, ticked >= window / 2.0);
        double sx = w.change(p -> p[0]) / ticked;
        double sz = w.change(p -> p[2]) / ticked;
        double wanted = Math.hypot(expected[0], expected[2]);
        double off = Math.hypot(sx - expected[0], sz - expected[2]);
        assertTrue(what + ": a step of (" + sx + ", " + sz + ") blocks a tick along the deck, predicted ("
                + expected[0] + ", " + expected[2] + "), off by " + off / wanted + " of it (" + w + ")",
                off <= SLIDE_TOLERANCE * wanted);
    }

    // -- foreign pushes: a pusher on the deck, a pusher in the world (ENT-2 / ENT-6) -----------------

    /** Server ticks for a stand let go a tenth of a block over the deck to touch it: a deadline on the record. */
    private static final int TOUCH_LINK_TICKS = 100;

    /**
     * Server ticks a piston is given for its whole stroke once it is powered. Vanilla schedules the
     * stroke as a block event of the tick the power arrives, then advances its head half a block a tick
     * ({@code TileEntityPiston#update}, {@code progress} by 0.5), so two ticks move it and a third puts the
     * head block down; ten leave room for the event's tick, and the head is read as a premise after.
     */
    private static final int PISTON_STROKE_TICKS = 10;

    /**
     * How far beyond the face a pushing block stops vanilla's push, and so how exactly the stand's end
     * point is predicted: each step of the stroke pushes the box clear of the head plus this margin
     * ({@code TileEntityPiston#moveCollidedEntities}, {@code Math.min(d1, d0) + 0.01D}), so the last step
     * leaves it there whatever the first step left.
     */
    private static final double PISTON_CLEARANCE = 0.01;

    /** The push sideways or off the floor still allowed: none is made, so only the mapping's noise is. */
    private static final double PUSH_OFF_AXIS = 1.0e-3;

    private final Events pushLog =
            new Events(c -> read(c).raw(), ticks -> GameTicks.advanceWorld(client(), 0, ticks), evictionReports());

    /**
     * A piston standing on a rolled deck pushes a stand the deck holds along the DECK's axis, by its
     * stroke, and the stand stays held.
     *
     * <p>The piston is a block of the craft, so its stroke is a displacement in the craft's subspace: its
     * head comes out along the deck's +Z and a body in its way is pushed clear of the head's face (ENT-6,
     * a pusher on S pushes along S's coordinates), the push collided by the deck's own blocks (ENT-2). On
     * a deck rolled 30 degrees about X the deck's +Z climbs out of the world's level, so a push made along
     * the world's +Z would leave the stand off the line this test predicts.</p>
     *
     * <p>Geometry, in the craft's subspace from the seat block (s): the piston on the deck one block to the
     * seat's +X and two to its -Z, facing +Z; the stand on the next cell, its middle at (s + 1.5, s + 0.5
     * - 1). The extended head fills that cell and its face is the seat's own Z, so the stand's near face
     * ends {@link #PISTON_CLEARANCE} past it: the middle at {@code seatZ + 0.25 + 0.01}. Nothing else stands
     * on that row of the deck (the flight computer is on the seat's -X).</p>
     *
     * <p>Does not see: a piston on ANOTHER craft, and a pusher in the world (its own method).</p>
     */
    @RedWitness(member = "DeckFrameTick#answerInDeckFrame", at = "found.add(answered);", replacedBy = "",
            fails = "the stroke must push the stand clear of the head along the deck's +Z", on = "2026-10-27")
    @Pins("ENT-6")
    @Regions(of = "ENT-6", value = {"pusher aboard"})
    @Test
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), PISTON_STROKE_TICKS);",
            why = "vanilla's stroke publishes nothing a test can link on; it is a fixed number of ticks from the"
                    + " power, and the extended head is read after as the premise that it ran.")
    public void aPistonOnARolledDeckPushesAStandItHoldsAlongTheDeck() throws Exception {
        Craft craft = buildCraft();
        rollTo(craft, 30.0);
        int sx = craft.seat.seatX, sy = craft.seat.seatY, sz = craft.seat.seatZ;
        int[] piston = {sx + 1, sy, sz - 2};
        int[] head = {sx + 1, sy, sz - 1};
        for (int[] cell : new int[][]{piston, head, {sx + 1, sy, sz}, {sx + 1, sy + 1, sz - 2}}) {
            String there = blockAt(cell);
            requireArranged("the piston's row of the deck must be clear: " + there, "minecraft:air".equals(there));
        }
        // Facing +Z (meta 3, south).
        requireArranged("the piston must stand on the deck", Reply.of(arrange("stellurgytest place 0 " + piston[0]
                + " " + piston[1] + " " + piston[2] + " minecraft:piston 3").raw()).bool("placed"));

        long dropped = pushLog.mark();
        double[] at = toWorld(craft, 1.5, 0.1, -0.5);
        int stand = Reply.of(arrange("stellurgytest vs drop-stand 0 " + at[0] + " " + at[1] + " " + at[2]).raw())
                .integer("entityId");
        pushLog.awaitRecordWithFields(dropped, "deck_contact", "the stand let go over the deck must come down on it",
                TOUCH_LINK_TICKS, "e", String.valueOf(stand), "ship", craft.shipId);
        requireTicked(craft, stand);
        double[] before = onTheDeckTop(craft, stand, "the rolled deck");
        requireArranged("the stand must rest in front of the piston, its middle on the cell's (" + before[0] + ", "
                        + before[2] + ")",
                Math.abs(before[0] - (sx + 1.5)) <= STAND_HALF_WIDTH && Math.abs(before[2] - (sz - 0.5)) <= STAND_HALF_WIDTH);

        requireArranged("the power must stand on the piston", Reply.of(arrange("stellurgytest place 0 " + piston[0]
                + " " + (piston[1] + 1) + " " + piston[2] + " minecraft:redstone_block").raw()).bool("placed"));
        GameTicks.advance(client(), GameTicks.server(), PISTON_STROKE_TICKS);
        String stroke = blockAt(head);
        requireArranged("the piston must have made its stroke: its head stands on the next cell (" + stroke + ")",
                "minecraft:piston_head".equals(stroke));

        // Where the stand is and who holds it, from ONE read.
        Reply held = Reply.of(read("stellurgytest vs player-ship-data 0 " + stand + " " + craft.shipId).raw());
        double[] after = {held.number("bodyShipFrameX"), held.number("bodyShipFrameY"), held.number("bodyShipFrameZ")};
        String evidence = evidence(before, after, craft, stand) + " read=" + held;
        double wantedZ = sz + STAND_HALF_WIDTH + PISTON_CLEARANCE;
        assertTrue("the stroke must push the stand clear of the head along the deck's +Z, to " + wantedZ + ";"
                + evidence, Math.abs(after[2] - wantedZ) <= PISTON_CLEARANCE);
        assertTrue("the push is along the deck's Z alone: neither sideways nor off the floor;" + evidence,
                Math.abs(after[0] - before[0]) <= PUSH_OFF_AXIS && Math.abs(after[1] - before[1]) <= PUSH_OFF_AXIS);
        assertTrue("the deck must still hold the stand it pushed;" + evidence,
                craft.shipId.equals(held.textOr("deckHeldBy", "none")));
    }

    /** How far vanilla's head advances in one tick of its stroke ({@code TileEntityPiston#update}, {@code 0.5F}). */
    private static final double PISTON_STEP = 0.5;

    /**
     * How far off its prediction the stand may end after a world piston's stroke. The prediction
     * folds the deck's attitude, read once before the stroke, into two pushes; the attitude hold hunts
     * by about a milliradian, which moves the prediction by about that fraction of the half-block push.
     */
    private static final double WORLD_PUSH_TOLERANCE = 0.01;

    /**
     * How far short of a whole world block face the stand's trailing face is put: enough that a stand
     * landing a hair off its drop point still stands clear of the piston's face, little enough that the
     * first tick of the stroke already pushes it.
     */
    private static final double TRAILING_GAP = 0.05;

    /** The deck Z offsets from the seat, on the stand's row, its middle may be put at: inside the deck's 5 cells. */
    private static final double STAND_ROW_FROM = 0.5;
    private static final double STAND_ROW_TO = 2.0;

    /**
     * A piston standing in the WORLD pushes a stand a rolled deck holds by the world's displacement
     * taken into the deck's frame: the part of it into the deck is stopped by the deck's floor, and the
     * part along the deck moves the stand along the deck.
     *
     * <p>The push is horizontal along the world's Z, toward the side where the deck, rolled about X,
     * rises: a world displacement {@code d·u} is, in the deck's frame, {@code d·(u·deckY)} into the floor
     * - which the floor stops (ENT-2) - and {@code d·(u·deckZ)} along it (ENT-6). Moved that way, the
     * stand's world box advances along {@code u} by only {@code d·(u·deckZ)²} a push, so the next tick of
     * the stroke pushes it again by what is left; the expected end is computed by running vanilla's stroke
     * rule ({@code TileEntityPiston#moveCollidedEntities}: the box pushed to {@code min(overlap, 0.5) +
     * 0.01} past each new face of the head) over the two ticks of the stroke with that feedback. A body
     * pushed along the world instead runs into the rising deck.</p>
     *
     * <p>Geometry: the stand on the deck cell one +X and one +Z of the seat; the piston in the world, at
     * the stand's height, in the cell beside the stand's box on the side the push comes from.</p>
     *
     * <p>Does not see: a pusher aboard (its own method), a pusher on another craft (out of C30).</p>
     */
    @RedWitness(member = "DeckFrameTick#moveHeld", at = "if (episode == null || episode.writing) {",
            replacedBy = "if (episode == null || episode.writing || type != MoverType.PLAYER) {",
            fails = "the world's push must move the stand along the deck by its part along the deck", on = "2026-10-27")
    @Pins("ENT-6")
    @Regions(of = "ENT-6", value = {"pusher in the world"})
    @Test
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), PISTON_STROKE_TICKS);",
            why = "vanilla's stroke publishes nothing a test can link on; it is a fixed number of ticks from the"
                    + " power, and the extended head is read after as the premise that it ran.")
    public void aPistonInTheWorldPushesAStandADeckHoldsAlongTheDeck() throws Exception {
        Craft craft = buildCraft();
        rollTo(craft, 30.0);

        // The deck's axes in the world, and the push: along the world's Z, the way that leads into the floor.
        double[] origin = toWorld(craft, 0.0, 0.0, 0.0);
        double[] up = toWorld(craft, 0.0, 1.0, 0.0);
        double[] along = toWorld(craft, 0.0, 0.0, 1.0);
        double upZ = up[2] - origin[2];
        double alongZ = along[2] - origin[2];
        int s = upZ > 0.0 ? -1 : 1;
        double intoFloor = s * upZ;
        double onDeck = s * alongZ;
        requireArranged("the world push must lead into the deck's floor (u·deckY " + intoFloor + ")",
                intoFloor < -0.25);

        // Where on the deck the stand goes: on the row one +X of the seat, at the deck Z that puts the face
        // of its box the head will meet TRAILING_GAP short of a whole world block - so the piston's face can
        // stand on that block face and its stroke sweeps the stand from the first tick.
        double[] onRow = toWorld(craft, 1.5, 0.0, 0.0);
        double trailingAt0 = onRow[2] - s * STAND_HALF_WIDTH;
        double dz = Double.NaN;
        for (int n = (int) Math.floor(trailingAt0) - 3; n <= (int) Math.floor(trailingAt0) + 3; n++) {
            double candidate = (n + s * TRAILING_GAP - trailingAt0) / alongZ;
            if (candidate >= STAND_ROW_FROM && candidate <= STAND_ROW_TO) {
                dz = candidate;
            }
        }
        requireArranged("a deck Z on the stand's row must put its trailing face short of a world block face",
                !Double.isNaN(dz));

        long dropped = pushLog.mark();
        double[] at = toWorld(craft, 1.5, 0.1, dz);
        int stand = Reply.of(arrange("stellurgytest vs drop-stand 0 " + at[0] + " " + at[1] + " " + at[2]).raw())
                .integer("entityId");
        pushLog.awaitRecordWithFields(dropped, "deck_contact", "the stand let go over the deck must come down on it",
                TOUCH_LINK_TICKS, "e", String.valueOf(stand), "ship", craft.shipId);
        requireTicked(craft, stand);
        onTheDeckTop(craft, stand, "the rolled deck");

        Reply start = Reply.of(read("stellurgytest vs player-ship-data 0 " + stand + " " + craft.shipId).raw());
        double[] before = {start.number("bodyShipFrameX"), start.number("bodyShipFrameY"), start.number("bodyShipFrameZ")};
        double worldZ = start.number("playerZ");
        // The face of the stand the head meets, and the face of the piston it stands against.
        double trailing = worldZ - s * STAND_HALF_WIDTH;
        int face = s > 0 ? (int) Math.floor(trailing) : (int) Math.ceil(trailing);
        int[] piston = {(int) Math.floor(start.number("playerX")), (int) Math.floor(start.number("playerY") + 1.0),
                s > 0 ? face - 1 : face};
        int[] head = {piston[0], piston[1], piston[2] + s};
        for (int[] cell : new int[][]{piston, head, {piston[0], piston[1] + 1, piston[2]}}) {
            String there = blockAt(cell);
            requireArranged("the world beside the stand must be clear for the piston: " + there,
                    "minecraft:air".equals(there));
        }
        requireArranged("the piston must stand in the world beside the stand", Reply.of(arrange("stellurgytest place 0 "
                + piston[0] + " " + piston[1] + " " + piston[2] + " minecraft:piston " + (s > 0 ? 3 : 2)).raw())
                .bool("placed"));

        // Vanilla's stroke over its two ticks, with the deck's floor taking what leads into it.
        double pushed = 0.0;
        double t = trailing;
        for (double step : new double[]{PISTON_STEP, 2.0 * PISTON_STEP}) {
            double overlap = s * (face + s * step - t);
            if (overlap > 0.0) {
                double d = Math.min(overlap, PISTON_STEP) + PISTON_CLEARANCE;
                pushed += d;
                t += s * onDeck * onDeck * d;
            }
        }
        double wantedAlong = pushed * onDeck;
        requireArranged("the stroke must reach the stand at all (predicted push " + pushed + ")", pushed > PISTON_STEP);

        requireArranged("the power must stand on the piston", Reply.of(arrange("stellurgytest place 0 " + piston[0]
                + " " + (piston[1] + 1) + " " + piston[2] + " minecraft:redstone_block").raw()).bool("placed"));
        GameTicks.advance(client(), GameTicks.server(), PISTON_STROKE_TICKS);
        String stroke = blockAt(head);
        requireArranged("the piston must have made its stroke: its head stands on the next cell (" + stroke + ")",
                "minecraft:piston_head".equals(stroke));

        Reply held = Reply.of(read("stellurgytest vs player-ship-data 0 " + stand + " " + craft.shipId).raw());
        double[] after = {held.number("bodyShipFrameX"), held.number("bodyShipFrameY"), held.number("bodyShipFrameZ")};
        String evidence = evidence(before, after, craft, stand) + " push u=" + s + "Z u·deckY=" + intoFloor
                + " u·deckZ=" + onDeck + " predicted push " + pushed + " read=" + held;
        assertTrue("the world's push must move the stand along the deck by its part along the deck, "
                + wantedAlong + ";" + evidence, Math.abs((after[2] - before[2]) - wantedAlong) <= WORLD_PUSH_TOLERANCE);
        assertTrue("the part of the push into the deck must be stopped by its floor, and none goes sideways;" + evidence,
                Math.abs(after[1] - before[1]) <= PUSH_OFF_AXIS && Math.abs(after[0] - before[0]) <= PUSH_OFF_AXIS);
        assertTrue("the deck must still hold the stand the world pushed;" + evidence,
                craft.shipId.equals(held.textOr("deckHeldBy", "none")));
    }

    /** How far an open shulker box's lid stands out of its block ({@code TileEntityShulkerBox#getBoundingBox}, {@code 0.5F}). */
    private static final double LID_TRAVEL = 0.5;

    /**
     * Server ticks a shulker box is given to open once a player opens it. Vanilla queues the opening as a
     * block event of that tick and then raises the lid a tenth of its travel a tick
     * ({@code TileEntityShulkerBox#updateAnimation}, {@code progress} by 0.1), so eleven ticks open it; twenty
     * leave the stand the ticks to come down onto the lid, and the lid is read as a premise after.
     */
    private static final int LID_OPEN_TICKS = 20;

    /**
     * A shulker box standing on a rolled deck lifts a stand the deck holds on its lid along the DECK's up as
     * the lid opens, and the stand ends standing on the open lid, still held.
     *
     * <p>The box is a block of the craft, so its lid comes out along the deck's +Y in the craft's subspace,
     * and each tick vanilla moves a body over it clear of the lid ({@code TileEntityShulkerBox
     * #moveCollidedEntities}: to the lid's top plus 0.01, along the box's facing). Its query is made in the
     * craft's frame, so it must find the stand at its deck point (ENT-6), and the move resolves against the
     * craft's blocks (ENT-2). A stand the box does not lift is overtaken by the growing lid and stands
     * inside it, or falls through it, so its end height is not the open lid's.</p>
     *
     * <p>Geometry, in the craft's subspace from the seat block (s): the box on the deck one block to the
     * seat's +X and two to its -Z, facing up; the stand dropped onto the middle of its lid. Shut, the lid's
     * top is the deck's top plus one; open, plus {@link #LID_TRAVEL} more.</p>
     *
     * <p>Does not see: the right-click that shows the box's window (the box is opened as its container
     * opens it), a box on ANOTHER craft, and a box in the world.</p>
     */
    @RedWitness(member = "DeckFrameTick#answerInDeckFrame", at = "found.add(answered);", replacedBy = "",
            fails = "the opening lid must lift the stand along the deck's up onto the open lid", on = "2026-10-27")
    @Pins("ENT-6")
    @Regions(of = "ENT-6", value = {"pusher aboard"})
    @Test
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), LID_OPEN_TICKS);",
            why = "vanilla's opening publishes nothing a test can link on; it is a fixed number of ticks from the"
                    + " open, and the open lid is read after as the premise that it ran.")
    public void aShulkerBoxOnARolledDeckLiftsAStandItHoldsOnItsLidAlongTheDeck() throws Exception {
        Craft craft = buildCraft();
        rollTo(craft, 30.0);
        int sx = craft.seat.seatX, sy = craft.seat.seatY, sz = craft.seat.seatZ;
        int[] box = {sx + 1, sy, sz - 2};
        for (int[] cell : new int[][]{box, {box[0], sy + 1, box[2]}, {box[0], sy + 2, box[2]}, {box[0], sy + 3, box[2]}}) {
            String there = blockAt(cell);
            requireArranged("the box's column on the deck must be clear: " + there, "minecraft:air".equals(there));
        }
        // Facing up (meta 1).
        requireArranged("the shulker box must stand on the deck", Reply.of(arrange("stellurgytest place 0 " + box[0]
                + " " + box[1] + " " + box[2] + " minecraft:purple_shulker_box 1").raw()).bool("placed"));

        long dropped = pushLog.mark();
        double[] at = toWorld(craft, 1.5, 1.1, -1.5);
        int stand = Reply.of(arrange("stellurgytest vs drop-stand 0 " + at[0] + " " + at[1] + " " + at[2]).raw())
                .integer("entityId");
        pushLog.awaitRecordWithFields(dropped, "deck_contact", "the stand let go over the box must come down on it",
                TOUCH_LINK_TICKS, "e", String.valueOf(stand), "ship", craft.shipId);
        requireTicked(craft, stand);
        requireHeldBy(craft, stand, "the deck must hold the stand on its box");
        double[] before = deckPoint(craft, stand);
        double shut = sy + 1.0;
        requireArranged("the stand must rest on the middle of the shut lid (" + before[0] + ", " + before[1] + ", "
                        + before[2] + ")",
                Math.abs(before[1] - shut) <= AT_REST && Math.abs(before[0] - (sx + 1.5)) <= STAND_HALF_WIDTH
                        && Math.abs(before[2] - (sz - 1.5)) <= STAND_HALF_WIDTH);

        Reply opened = Reply.of(act("stellurgytest tile open-inventory 0 " + box[0] + " " + box[1] + " " + box[2]).raw());
        requireArranged("a player must have opened the box: " + opened, opened.ok());
        GameTicks.advance(client(), GameTicks.server(), LID_OPEN_TICKS);
        Reply lid = Reply.of(read("stellurgytest tile shulker-lid 0 " + box[0] + " " + box[1] + " " + box[2]).raw());
        requireArranged("the box's lid must be open: " + lid, "OPENED".equals(lid.textOr("status", "")));

        Reply held = Reply.of(read("stellurgytest vs player-ship-data 0 " + stand + " " + craft.shipId).raw());
        double[] after = {held.number("bodyShipFrameX"), held.number("bodyShipFrameY"), held.number("bodyShipFrameZ")};
        String evidence = evidence(before, after, craft, stand) + " lid=" + lid + " read=" + held;
        double wantedY = shut + LID_TRAVEL;
        assertTrue("the opening lid must lift the stand along the deck's up onto the open lid, to " + wantedY + ";"
                + evidence, Math.abs(after[1] - wantedY) <= AT_REST);
        assertTrue("the lift is along the deck's up alone: the stand does not move across the lid;" + evidence,
                Math.abs(after[0] - before[0]) <= PUSH_OFF_AXIS && Math.abs(after[2] - before[2]) <= PUSH_OFF_AXIS);
        assertTrue("the deck must still hold the stand the box lifted;" + evidence,
                craft.shipId.equals(held.textOr("deckHeldBy", "none")));
    }

    // -- a held mount (ENT-8) ------------------------------------------------------------------------

    /**
     * A cow a stand rides, on a deck that then rolls to 60 degrees, stays on the deck, held, and the stand
     * stays on it.
     *
     * <p>Being ridden hands the RIDER to its vehicle, never the vehicle to the world (ENT-1): the cow is
     * held like any body, re-imaged through the craft's pose each tick (ENT-8), and vanilla's rider glue
     * puts the stand on it where it stands. 60 degrees is past the steepest face a body the substrate
     * collides stands on ({@code VSMath.STANDING_TOLERANCE}, about 40 degrees), so a cow the deck let go
     * slides off the deck's top face.</p>
     *
     * <p>The cow's AI is on - a mob with it off does not fall at all, held or not - so it may walk about
     * the deck; a stand cannot steer it.</p>
     *
     * <p>Does not see: a player riding (a client's own body), a mount steered by its rider, and a rider
     * the deck held before it mounted.</p>
     */
    @RedWitness(member = "DeckFrameTick#admissible", at = "entity.isDead ||",
            replacedBy = "entity.isDead || entity.isBeingRidden() ||",
            fails = "the deck must hold the cow a stand rides", on = "2026-10-29")
    @Pins("ENT-8")
    @Regions(of = "ENT-8", value = {"held mount"})
    @Test
    public void aCowAStandRidesStaysOnADeckRolledTo60DegreesAndTheStandOnIt() throws Exception {
        Craft craft = buildCraft();
        int cow = putOnDeck(craft, "minecraft:cow", 1.5, -0.5);
        requireHeldBy(craft, cow, "the deck must hold the cow standing on it");
        double[] before = onTheDeckTop(craft, cow, "the level deck");

        double[] over = toWorld(craft, 1.5, 2.0, -0.5);
        int stand = Reply.of(arrange("stellurgytest entity spawn 0 " + over[0] + " " + over[1] + " " + over[2]
                + " minecraft:armor_stand").raw()).integer("entityId");
        Reply mounted = Reply.of(arrange("stellurgytest entity ride 0 " + stand + " " + cow).raw());
        requireArranged("the stand must ride the cow: " + mounted, mounted.bool("riding"));

        rollTo(craft, 60.0);

        Reply mount = Reply.of(read("stellurgytest vs player-ship-data 0 " + cow + " " + craft.shipId).raw());
        Reply rider = Reply.of(read("stellurgytest vs player-ship-data 0 " + stand + " " + craft.shipId).raw());
        double[] after = {mount.number("bodyShipFrameX"), mount.number("bodyShipFrameY"), mount.number("bodyShipFrameZ")};
        String evidence = evidence(before, after, craft, cow) + " mount=" + mount + " rider=" + rider;
        assertTrue("the deck must hold the cow a stand rides;" + evidence,
                craft.shipId.equals(mount.textOr("deckHeldBy", "none")));
        assertTrue("the ridden cow must stand on the deck's top face;" + evidence,
                Math.abs(after[1] - craft.seat.seatY) <= AT_REST);
        assertTrue("the stand must still ride the cow;" + evidence, rider.integer("ridingEntityId") == cow);
        assertTrue("the deck must not hold the rider: its vehicle places it;" + evidence,
                "none".equals(rider.textOr("deckHeldBy", "none")));
    }

    /**
     * A stand riding a cow the deck holds is on the cow where the cow stands NOW, while the craft
     * keeps rolling: placed by its vehicle after the deck re-images the cow through the craft's new
     * pose, never left where the cow was before it.
     *
     * <p>Read between two ticks, where both have finished moving: the stand's position and the cow's
     * from one read. Vanilla's glue puts a rider straight over its mount's point on the world's X and Z
     * ({@code Entity#updatePassenger}); the cow, on a deck rolling about X at {@link #ROLL_RATE}, moves
     * through the world by a few hundredths of a block a tick, which a rider a tick behind it shows.</p>
     *
     * <p>Does not see: the client's drawing of the rider, and a rider of a rider.</p>
     */
    @RedWitness(member = "DeckFrameTick#followShipPoses", at = "placeRiders(entity);", replacedBy = "",
            fails = "the stand must be over the cow where the cow stands now", on = "2026-10-28")
    @Pins("ENT-8")
    @Regions(of = "ENT-8", value = {"held mount"})
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.advance(client(), GameTicks.server(), SPIN_TICKS);",
            why = "the craft is set turning and given a few ticks to; its rate is read after as the premise.")
    public void aStandRidingACowADeckHoldsIsOnTheCowWhereItStandsWhileTheCraftRolls() throws Exception {
        Craft craft = buildCraft();
        int cow = putOnDeck(craft, "minecraft:cow", 1.5, -0.5);
        requireHeldBy(craft, cow, "the deck must hold the cow standing on it");
        double[] over = toWorld(craft, 1.5, 2.0, -0.5);
        int stand = Reply.of(arrange("stellurgytest entity spawn 0 " + over[0] + " " + over[1] + " " + over[2]
                + " minecraft:armor_stand").raw()).integer("entityId");
        requireArranged("the stand must ride the cow", Reply.of(arrange("stellurgytest entity ride 0 " + stand + " "
                + cow).raw()).bool("riding"));

        Reply spun = Reply.of(arrange("stellurgytest vs force-rot-by-id 0 " + craft.shipId + " " + ROLL_RATE
                + " 0 0").raw());
        requireArranged("the craft's computer must take the roll command: " + spun, spun.bool("afcResolved"));
        GameTicks.advance(client(), GameTicks.server(), SPIN_TICKS);
        ShipInfo turning = ShipInfo.byId(c -> read(c).raw(), 0, craft.shipId);
        requireArranged("the craft must be rolling (omega " + turning.omega + ")", turning.omega > ROLL_RATE / 4.0);
        requireHeldBy(craft, cow, "the deck must still hold the cow");

        Reply rider = Reply.of(read("stellurgytest vs player-ship-data 0 " + stand + " " + craft.shipId).raw());
        requireArranged("the stand must still ride the cow: " + rider, rider.integer("ridingEntityId") == cow);
        double dx = rider.number("playerX") - rider.number("ridingX");
        double dz = rider.number("playerZ") - rider.number("ridingZ");
        arrange("stellurgytest vs force-clear-by-id 0 " + craft.shipId);
        assertTrue("the stand must be over the cow where the cow stands now (off by " + dx + ", " + dz + " on the"
                + " world's X, Z; " + turning + "; rider=" + rider + ")", Math.abs(dx) <= AT_REST && Math.abs(dz) <= AT_REST);
    }

    /**
     * Server ticks the craft's computer is given to bring it up to its roll rate before the rider is read;
     * the rate is read after as the premise, so a slow spin-up fails the arrangement, never the subject.
     */
    private static final int SPIN_TICKS = 40;
}
