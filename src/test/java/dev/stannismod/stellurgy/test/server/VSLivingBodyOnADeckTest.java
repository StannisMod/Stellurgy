package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.api.FreeFlightPhysics;
import dev.stannismod.stellurgy.test.ConfigFlag;
import dev.stannismod.stellurgy.test.CraftGravityDevice;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.Window;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.ShipInfo;

import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertTrue;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.NotYetRed;
import dev.stannismod.stellurgy.test.contract.RedWitness;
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
                + turning.omega + ")", turning.omega > ROLL_RATE / 4.0);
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
            at = "if (dev.stannismod.stellurgy.integration.vs.DeckFrameTick.holds(entity))", replacedBy = "if (false)",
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

    // -- a mob's own movement keeps it on the deck ---------------------------------------------

    /**
     * A cow running about a deck tilted 60 deg is, wherever it ran, still on the deck.
     *
     * <p>Not witnessed red. With {@code DeckFrameTick:370} admitting no living body it fails as an
     * ARRANGEMENT - under the travel resolver the cow could not run at all (0.29 along the slope, its
     * body never turning), because its pathfinder plans in the world, where the tilted deck is not -
     * and an arrangement failure is not this verdict failing. The inversion owed is one that lets a
     * running cow leave the deck.</p>
     */
    @Pins("ENT-3")
    @Test
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), COW_WINDOW_TICKS);",
            why = "the cow's own AI, running from the fire, for the whole window.")
    public void aCowRunningAboutADeckRolled60DegreesIsStillOnTheDeck() throws Exception {
        Craft craft = buildCraft();
        rollTo(craft, 60.0);
        int cowId = putOnDeck(craft, "minecraft:cow", 1.5, 1.5);
        double[] landed = onTheDeckTop(craft, cowId, "the tilted deck");
        panic(cowId);
        GameTicks.advance(client(), GameTicks.server(), COW_WINDOW_TICKS);
        requireStillOnTheDeck(craft, cowId, landed, COW_WINDOW_TICKS, "tilted60");
    }

    /**
     * A cow running about a deck while the craft rolls over is, afterwards, still on the deck.
     *
     * <p>Not witnessed red: the travel resolver passed it too (ran 3.08, on the deck). The inversion
     * owed is one that lets a running cow leave the deck.</p>
     */
    @Pins({"ENT-3", "ENT-8"})
    @Test
    public void aCowRunningAboutADeckIsStillOnItAfterTheCraftRollsOver() throws Exception {
        Craft craft = buildCraft();
        int cowId = putOnDeck(craft, "minecraft:cow", 1.5, 1.5);
        double[] landed = onTheDeckTop(craft, cowId, "the level deck");
        panic(cowId);
        rollTo(craft, 150.0);
        requireArranged("the deck must have rolled past a right angle (deck-up world Y " + deckUpY(craft)
                + ")", deckUpY(craft) < -0.5);
        requireStillOnTheDeck(craft, cowId, landed, SLEW_TICKS, "rollover");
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
    private void requireStillOnTheDeck(Craft craft, int cowId, double[] landed, int window, String label)
            throws Exception {
        double[] later = deckPoint(craft, cowId);
        simulatedBetween(landed, later, window);
        Reply r = Reply.of(read("stellurgytest vs player-ship-data 0 " + cowId + " " + craft.shipId).raw());
        double height = later[1] - craft.seat.seatY;
        double offX = Math.abs(later[0] - (craft.seat.seatX + 0.5));
        double offZ = Math.abs(later[2] - (craft.seat.seatZ + 0.5));
        String evidence = evidence(landed, later, craft, cowId) + " onGround=" + r.bool("playerOnGround")
                + " yaw=" + r.textOr("rotationYaw", "?") + " hasPath=" + r.textOr("hasPath", "?");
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

    /** Set the cow on fire, so that its own AI runs it about the deck. */
    private void panic(int cowId) throws Exception {
        Reply lit = Reply.of(arrange("stellurgytest entity ignite 0 " + cowId + " " + PANIC_SECONDS).raw());
        requireArranged("the cow must be burning: " + lit, lit.bool("burning"));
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
     * holds), and no deck holds a body on the outer hull — the physics substrate collides it, with its
     * own noise. Measured 2026-10-07 on the substrate: along 7.8e-7 hovering and 1.56e-6 flying, across
     * 3e-13; the smallest real defect, a stand crept along the hull by the since-deleted hull-stand,
     * 0.0063. The bound sits about 60x above the first and 60x below the second.
     */
    private static final double OUTER_HULL_STILL = 1.0e-4;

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
            at = "final double origDx = dx;", replacedBy = "if (true) return null; final double origDx = dx;",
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
            at = "final double origDx = dx;", replacedBy = "if (true) return null; final double origDx = dx;",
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
        onTheDeckTop(craft, standId, "the deck's edge");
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
            at = "if (DeckBoarding.worldMediumReaches(entity, shipId, local)) {", replacedBy = "if (false) {",
            fails = "a held body the world's water reaches on an open deck must be let go to the world (C30 ENT-1, R4)",
            on = "2026-10-19")
    @RedWitness(verdict = "must not be taken back", member = "DeckFrameTick#admissionFor",
            at = "if (DeckBoarding.worldMediumReaches(entity, shipId, local)) {", replacedBy = "if (false) {",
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
     * The climbing scenario's settle and window, shorter because its slide is about three and a half times
     * as fast: 8 ticks leave 0.546^8 = 7.9e-3 of the start, under half of {@link #SLIDE_TOLERANCE}, and the
     * stand crosses about three blocks of the deck between its drop and the window's end.
     */
    private static final int CLIMB_SETTLE_TICKS = 8;
    private static final int CLIMB_WINDOW_TICKS = 6;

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
     * scenario's few dozen ticks, so its thrust stays at its limit and its acceleration is constant
     * across the window, which the scenario checks rather than assumes.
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
        rollTo(craft, 180.0);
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

    /**
     * Pins C8 CREW-C5's thrust term ({@code a_ship}): the downhill scenario's craft, now CLIMBING at its
     * thrust limit. What the stand feels is the world's gravity less the craft's own acceleration, so the
     * climb adds to the pull along the deck in proportion — {@code (g_world − a_ship)} turned into the
     * deck's frame, with {@code a_ship} the craft's acceleration as its own velocity measures it across
     * the same window. A joint: the craft's motion is the physics engine's, the stand's slide is the deck
     * frame's, and the verdict compares the two.
     *
     * <p>Premises read, not assumed: the climb is steady (its acceleration is at least half a g and the
     * craft has not reached the climb it was told to), and the deck kept its roll across the window.
     * Does not see a sideways or a braking thrust, only one whose share along the deck the slide shows.</p>
     *
     * <p>The craft carries a gravity device ({@link #fitAGravityDevice}), whose field into the deck adds
     * nothing along it.</p>
     */
    @RedWitness(verdict = "must let a stand slide as the climb adds", member = "DeckGravity#inertialOnDeck",
            at = "double[] a = CraftAcceleration.of(world).linear(world, craft);",
            replacedBy = "double[] a = null;",
            fails = "with no gravity of its own, a climbing craft's rolled deck must let a stand slide",
            on = "2026-10-19")
    @Pins("CREW-C5")
    @Test
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), CLIMB_SETTLE_TICKS);",
            why = "the dose that lets the slide's start die away (CLIMB_SETTLE_TICKS); the window after it is the reading")
    @Wait(shape = Wait.Shape.WINDOW, at = "Window<double[]> climbing = Window.over(",
            why = "the craft's acceleration and the stand's slide are both rates over one stretch, read at its two ends")
    public void aStandOnTheRolledDeckOfAClimbingCraftSlidesAsTheClimbAddsToItsWeight() throws Exception {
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
                Window<double[]> climbing = Window.over(() -> standAndCraft(craft, stand), client(),
                        GameTicks.server(), ticks -> GameTicks.advance(client(), GameTicks.server(), ticks),
                        CLIMB_WINDOW_TICKS);
                requireHeldBy(craft, stand, "the slide must be the deck's own: the stand is still held");

                double span = climbing.tickSpan();
                double[] accel = {
                        climbing.change(r -> r[4]) * SECONDS_PER_TICK / span,
                        climbing.change(r -> r[5]) * SECONDS_PER_TICK / span,
                        climbing.change(r -> r[6]) * SECONDS_PER_TICK / span};
                double climbRate = Math.sqrt(accel[0] * accel[0] + accel[1] * accel[1] + accel[2] * accel[2]);
                requireArranged("the craft must be climbing at its thrust limit across the window, at least half a"
                        + " g (" + climbRate / ONE_G + " g, " + climbing + ")", climbRate >= 0.5 * ONE_G);
                ShipInfo pose = ShipInfo.byId(c -> read(c).raw(), 0, craft.shipId);
                requireArranged("the craft must not have reached its commanded climb, or its acceleration fell"
                        + " inside the window (" + pose.velY + " of " + CLIMB_COMMAND + " blocks/s)",
                        pose.velY < 0.9 * CLIMB_COMMAND);
                requireArranged("the deck must have kept its roll while it climbed (deck-up world Y " + deckUpY(craft)
                        + ", wanted " + Math.cos(Math.toRadians(SLIDE_ROLL_DEG)) + ")",
                        Math.abs(deckUpY(craft) - Math.cos(Math.toRadians(SLIDE_ROLL_DEG))) <= DECK_UP_Y_TOLERANCE);

                double[] felt = toDeck(pose, -accel[0] / ONE_G, -1.0 - accel[1] / ONE_G, -accel[2] / ONE_G);
                double[] expected = steadySlide(felt);
                assertSlide("with no gravity of its own, a climbing craft's rolled deck must let a stand slide as the"
                        + " climb adds to the world's gravity", climbing, CLIMB_WINDOW_TICKS, expected);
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

        int placed = buildWallOnTheDeck(craft);
        requireArranged("the wall must stand across the stand's lane: " + placed + " cells", placed >= 2);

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
            assertTrue("the world's stone standing on the deck must stop a stand sliding into it, and the deck keep"
                    + " it: held by " + hold.textOr("deckHeldBy", "none") + " (" + stopped + ")",
                    craft.shipId.equals(hold.textOr("deckHeldBy", "")));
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
     * many were placed. The deck's frame is read as a rigid map out of three points of the craft's own
     * {@code to-world}, and inverted here.
     */
    private int buildWallOnTheDeck(Craft craft) throws Exception {
        double[] o = toWorld(craft, 0, 0, 0);
        double[][] basis = new double[3][];
        for (int i = 0; i < 3; i++) {
            double[] w = toWorld(craft, i == 0 ? 1 : 0, i == 1 ? 1 : 0, i == 2 ? 1 : 0);
            basis[i] = new double[]{w[0] - o[0], w[1] - o[1], w[2] - o[2]};
        }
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
        int placed = 0;
        for (int x = (int) Math.floor(lo[0]); x <= (int) Math.floor(hi[0]); x++) {
            for (int y = (int) Math.floor(lo[1]); y <= (int) Math.floor(hi[1]); y++) {
                for (int z = (int) Math.floor(lo[2]); z <= (int) Math.floor(hi[2]); z++) {
                    if (cellOnTheDeckInTheLane(o, basis, x, y, z)) {
                        arrange("stellurgytest place 0 " + x + " " + y + " " + z + " minecraft:stone").requireOk();
                        placed++;
                    }
                }
            }
        }
        return placed;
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
            at = "return local != null && dev.stannismod.stellurgy.gravity.GravityResolution.craftFieldCovers(",
            replacedBy = "return true || dev.stannismod.stellurgy.gravity.GravityResolution.craftFieldCovers(",
            fails = "with no ship gravity, a craft with no gravity device must hold nobody", on = "2026-10-21")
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
            at = "if (!DeckBoarding.craftFieldReaches(entity, shipId, local)) {", replacedBy = "if (false) {",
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

    /**
     * Pins C8 CREW-C17 (the hold is the craft's field): a craft's field holds only the bodies its region covers.
     * The deck is extended by a strip of stone along +X and a gravity device stands at the strip's far end, so
     * its region (at least ten blocks around it) covers the strip's far part and not the deck. With no built-in
     * ship gravity, a stand let go on the strip inside the region is taken ({@code deck_entered}); a stand let go
     * on the deck, outside it, is not — read over the same chain, from an instrumented mark, with the deck's
     * admission instrument asserted to have run in it.
     *
     * <p>Premises read through production's own resolution: a field where the first stand is let go, none where
     * the second is. Does not see the region's blended edge (the stands stand well inside it and well outside),
     * nor a body that walks across the edge — the keep there is the release the device-broken scenario pins.</p>
     */
    @RedWitness(member = "GravityResolution#craftFieldCovers",
            at = "&& entry.getValue().coverage(subspacePoint) > 0",
            replacedBy = "&& entry.getValue().coverage(subspacePoint) >= 0",
            fails = "a craft's field must hold no body outside its region", on = "2026-10-21")
    @Pins("CREW-C17")
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.advance(client(), GameTicks.server(), OUTSIDE_WINDOW_TICKS);",
            why = "no deck taking the outside stand is a state over a stretch; a capture would publish deck_entered")
    public void aCraftsFieldHoldsOnlyTheBodiesItsRegionCovers() throws Exception {
        Craft craft = buildCraft();
        int x0 = (int) Math.floor(craft.seat.seatX), deckY = (int) Math.floor(craft.seat.seatY) - 1,
                z0 = (int) Math.floor(craft.seat.seatZ);
        arrange("stellurgytest fill 0 " + (x0 + STRIP_FROM) + " " + deckY + " " + z0 + " " + (x0 + STRIP_TO) + " "
                + deckY + " " + (z0 + 1) + " minecraft:stone").requireOk();
        CraftGravityDevice device = CraftGravityDevice.offTheSeat(c -> read(c).raw(), c -> arrange(c).raw(),
                c -> act(c).raw(), deckLog, RELEASE_LINK_TICKS, 0, craft.seat.seatX, craft.seat.seatY,
                craft.seat.seatZ, FAR_DEVICE_OFF_THE_SEAT, DEVICE_HUNDREDTHS);
        double[] inside = toWorld(craft, INSIDE_DX, 0.05, 1.0);
        double[] outside = toWorld(craft, OUTSIDE_DX, 0.05, 1.0);
        device.requireFieldAt(c -> read(c).raw(), inside[0], inside[1], inside[2], "on the strip, inside its region");
        device.requireNoFieldAt(c -> read(c).raw(), outside[0], outside[1], outside[2], "on the deck, outside it");

        try (ConfigFlag noShipGravity = ConfigFlag.set(commands(), "shipGravityByDefault", false)) {
            long mark = deckLog.markInstrumented();
            int out = arrange("stellurgytest vs drop-stand 0 " + outside[0] + " " + outside[1] + " " + outside[2])
                    .integer("entityId");
            int in = arrange("stellurgytest vs drop-stand 0 " + inside[0] + " " + inside[1] + " " + inside[2])
                    .integer("entityId");
            deckLog.awaitRecordWithFields(mark, "deck_entered", "a craft's field must hold a body inside its region",
                    RELEASE_LINK_TICKS, "e", String.valueOf(in));
            GameTicks.advance(client(), GameTicks.server(), OUTSIDE_WINDOW_TICKS);
            String window = deckLog.since(mark);
            Events.assertInstrumentRan(window, "deck_capture_events",
                    "that no deck took the outside stand is read from the log the deck's admission writes to");
            java.util.List<String> taken = Events.recordsWhereAll(window, "type", "deck_entered", "e",
                    String.valueOf(out));
            assertTrue("a craft's field must hold no body outside its region: " + taken, taken.isEmpty());
        }
    }

    /** The strip extending the deck along +X, from and to this many blocks off the seat, in its deck layer. */
    private static final int STRIP_FROM = 3;
    private static final int STRIP_TO = 14;

    /**
     * The far device: its controller this far off the seat, two past the strip's end so its cross stands clear
     * of it. Its region (the block grown by its reach, ten at least) spans 6 to 27 off the seat — the deck's far
     * edge is at 2.5, so no point of the deck is in it.
     */
    private static final int FAR_DEVICE_OFF_THE_SEAT = 16;

    /** Where the inside stand is let go: on the strip, six inside the region's near face. */
    private static final double INSIDE_DX = 12.0;

    /** Where the outside stand is let go: on the deck, five short of the region's near face. */
    private static final double OUTSIDE_DX = 1.0;

    /** The stretch the outside stand is watched after the inside one was taken: it lies on the deck from the start. */
    private static final int OUTSIDE_WINDOW_TICKS = 40;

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

    /** One read of the stand on the deck and one of the craft: {x, y, z, ticksExisted, velX, velY, velZ}. */
    private double[] standAndCraft(Craft craft, int stand) throws Exception {
        double[] p = deckPoint(craft, stand);
        ShipInfo ship = ShipInfo.byId(c -> read(c).raw(), 0, craft.shipId);
        return new double[]{p[0], p[1], p[2], p[3], ship.velX, ship.velY, ship.velZ};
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
}
