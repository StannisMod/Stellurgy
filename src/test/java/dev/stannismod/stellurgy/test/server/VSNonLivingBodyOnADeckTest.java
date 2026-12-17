package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.Reply;

import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import dev.stannismod.stellurgy.test.contract.NotYetRed;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Wait;

/**
 * <b>A deck holds a body by its state, not its class</b>: a non-living body other than an item - an XP
 * orb, a falling block, primed TNT, a minecart, a boat, an arrow - is the deck's as a stand or an item is,
 * and its own update runs in the deck's frame.
 *
 * <p>Server tier: none of these bodies has a client that owns its movement, so the server places it
 * entirely and a server test is the honest path.</p>
 *
 * <p>NEW-GROUP: a craft's deck holding the non-living bodies other than items. The living group holds
 * bodies that move by a living body's rules and the item group holds items by theirs; each class here
 * moves by its own update, which is what a deck that holds by state must run in its frame.</p>
 */
public class VSNonLivingBodyOnADeckTest extends AbstractDeckBodyTest {

    /**
     * How far above the deck a body is put, in blocks: inside the deck's 0.30 standing probe, so the deck
     * may take it on its first update, and short enough that it lands within a few ticks of falling.
     */
    private static final double DROP_HEIGHT = 0.1;

    /**
     * How long a body put {@link #DROP_HEIGHT} above the deck is given to be taken and to land, in server
     * ticks. An XP orb gains 0.03 blocks a tick of downward speed and loses 2% of it a tick, so it covers
     * 0.1 blocks on its third tick; a falling block gains 0.04 and covers it on its second. The window is
     * three times the slower and one more.
     */
    private static final int LAND_TICKS = 10;

    /** The radius within which an XP orb steers toward a player, in blocks (vanilla's own constant). */
    private static final double ORB_REACH = 8.0;

    /**
     * How far a point on the 5x5 deck can move in the world while the deck rolls to 60 degrees, in blocks:
     * no further than the deck's half diagonal turned through 60 degrees, whose chord equals its radius.
     * A constant: a double computed once from two literals.
     */
    private static final double DECK_SWING = Math.sqrt(2.0) * 2.5;

    @RedWitness(verdict = "must be held by the deck it landed on", member = "DeckFrameTick#admissible",
            at = "!(entity instanceof EntityLivingBase) ||", replacedBy = "entity instanceof EntityLivingBase &&",
            fails = "an XP orb dropped on a deck must be held by it: held by none",
            on = "2026-10-29")
    @NotYetRed(prose = "the REST verdict, asserted after the hold, has not been seen red: the one break that"
            + " reaches the orb is the admission above, and under it the orb is not held, so the scenario"
            + " ends at the hold verdict before the deck rolls.")
    @Pins({"ENT-1", "ENT-3"})
    @Test
    public void anXpOrbDroppedOnADeckIsHeldAndStaysWhereItLandedWhileTheDeckRollsTo60Degrees() throws Exception {
        // R11-OK: the hold is DeckFrameTick#admissible's decision, asserted in heldAndAtRestWhileTheDeckRolls.
        // An orb steers toward a player within its reach, from wherever the deck carries it: nobody may be
        // that near, or what moves it is the player and not the deck.
        heldAndAtRestWhileTheDeckRolls("minecraft:xp_orb", "an XP orb", ORB_REACH + DECK_SWING, 0, 0.0);
    }

    /**
     * INSTRUMENT of this group, for a body that rests where it lands: drop a registered non-living body of
     * {@code type} at rest just above a free cell of the level deck, and assert the two things a deck that
     * holds by state owes it - that, once landed, the deck HOLDS it (ENT-1), and that it stays where it
     * landed, along the deck and across it, while the deck rolls to 60 degrees (ENT-3). Past the substrate's
     * own 40-degree standing limit, so a body nothing holds does not keep its place.
     *
     * @param clearOfPlayers how far from the drop point the nearest player must be, for a body a player
     *                       moves at a distance
     * @param cellsOut       how many cells further out from the seat than the free cell beside it the body is
     *                       dropped, for a body wider than a block that would otherwise overlap the seat
     * @param restsAbove     how far above the deck's top face the body's feet come to rest, in blocks: zero
     *                       for a body that stands on it
     */
    private void heldAndAtRestWhileTheDeckRolls(String type, String body, double clearOfPlayers, int cellsOut,
                                                double restsAbove) throws Exception {
        Craft craft = buildCraft();
        Reply spot = deckCell(craft, cellsOut);
        requireArranged("the craft must have a free deck cell to drop " + body + " on: " + spot, spot.ok());

        Reply dropped = Reply.of(arrange("stellurgytest vs drop-entity 0 " + type + " " + spot.number("x") + " "
                + (spot.number("y") + DROP_HEIGHT) + " " + spot.number("z")).raw());
        requireArranged(body + " must be in the world: " + dropped, dropped.bool("found"));
        int id = dropped.integer("entityId");
        // The verb writes null for no player at all.
        requireArranged("no player may be within " + clearOfPlayers + " of " + body + ": " + dropped,
                !dropped.has("nearestPlayer") || dropped.number("nearestPlayer") > clearOfPlayers);

        landingWindow();
        Reply taken = bodyData(craft, id);
        assertEquals(body + " dropped on a deck must be held by it: held by " + taken.textOr("deckHeldBy", "none")
                + "; " + taken, craft.shipId, taken.textOr("deckHeldBy", "none"));
        double[] landed = deckPoint(craft, id);
        requireArranged(body + " must have come to rest " + restsAbove + " above the level deck's top face: it is "
                + (landed[1] - craft.seat.seatY) + " above it",
                Math.abs(landed[1] - craft.seat.seatY - restsAbove) <= AT_REST);

        rollTo(craft, 60.0);
        double[] later = deckPoint(craft, id);
        simulatedBetween(landed, later, SLEW_TICKS);
        String evidence = evidence(landed, later, craft, id);
        assertTrue(body + " on a deck must still lie on it after the deck rolls to 60 degrees: it is "
                + across(landed, later) + " blocks off the top face;" + evidence, across(landed, later) <= AT_REST);
        assertTrue(body + " on a deck must not slide along it while the deck rolls to 60 degrees: it moved "
                + along(landed, later) + " blocks along the deck;" + evidence, along(landed, later) <= AT_REST);
    }

    // -- a minecart off its rails rests on a deck as on the ground ----------------------------------------------------

    @RedWitness(verdict = "must be held by the deck it landed on", member = "DeckFrameTick#admissible",
            at = "!(entity instanceof EntityLivingBase) ||", replacedBy = "entity instanceof EntityLivingBase &&",
            fails = "a minecart dropped on a deck must be held by it: held by none",
            on = "2026-10-29")
    @NotYetRed(prose = "the REST verdict, asserted after the hold, has not been seen red: under the admission break"
            + " above the minecart is not held, so the scenario ends at the hold verdict before the deck rolls.")
    @Pins({"ENT-1", "ENT-3"})
    @Test
    public void aMinecartDroppedOnADeckIsHeldAndStaysWhereItLandedWhileTheDeckRollsTo60Degrees() throws Exception {
        // R11-OK: the hold is DeckFrameTick#admissible's decision, asserted in heldAndAtRestWhileTheDeckRolls.
        // A minecart is moved by a player only by touch, and none is on the deck.
        heldAndAtRestWhileTheDeckRolls("minecraft:minecart", "a minecart", 0.0, 0, 0.0);
    }

    // -- a minecart written off its deck by a teleport keeps the write --------------------------------------------------

    /**
     * How far the write carries the cart past the craft, in blocks: many times past the stay
     * region's margin, so a hold that answered the write by keeping the cart and one the write took
     * are told apart by one coarse position read.
     */
    private static final int CARRY_DX = 4_500;

    /**
     * Where the write puts the cart down, in world Y: high enough that the released cart is still
     * falling when the verdict reads it, so the read measures a fall and cannot mistake arrival for
     * a landing.
     */
    private static final int WRITE_Y = 200;

    /**
     * The measuring window, in server ticks: long enough for the released cart's own fall to show
     * any horizontal push a defective release gave it. A cart thrown does not come back.
     */
    private static final int FALL_WINDOW_TICKS = 20;

    /**
     * What the cart may wander horizontally in that window, in blocks: it is falling straight down
     * in still air with no input, so anything past a block is something moving it.
     */
    private static final double ALLOWED_HORIZONTAL_DRIFT = 1.0;

    /** The cart this scenario wrote off its deck, removed again when the scenario ends. */
    private int writtenCart;

    /**
     * <b>A foreign position write on a held minecart reaches the deck's write admission</b>: a
     * teleport that takes a cart standing on a craft past the stay region releases it, at the
     * write's position.
     *
     * <p>A minecart is the one deck body whose {@code setPosition} is its own - the vanilla override
     * writes position and bounding box without calling super, so the admission woven into
     * {@code Entity.setPosition} never ran for a cart and the deck answered a teleport by re-seating
     * it at its deck point while the write was gone, until {@code MixinEntityMinecartDeckWrite} ran
     * the same admission on the override itself. The write is the verb's teleport shape (through
     * {@code setPositionAndUpdate}, which goes around {@code move()} and leaves the ship association
     * exactly as it was), and the deck answers it in the cart's OWN update, so the destination's
     * chunk is force-loaded: the world simulates a non-player body only when its chunk is forced or
     * its whole 32-block surround is loaded, and a cart written into an unticked chunk never runs
     * that update - the write goes unanswered while the end-of-tick carry keeps standing the cart at
     * its deck point, which is a trap this scenario is not about.</p>
     *
     * <p>What this scenario does NOT see: the input pipeline - the write enters through a verb, not
     * a player's act; and the deck's answer on the client, which no client owns for a cart.</p>
     */
    @RedWitness(member = "MixinEntityMinecartDeckWrite#stellurgy$noteCartPositionWrite",
            at = "DeckFrameTick.noteWrite((Entity) (Object) this);", replacedBy = "",
            fails = "a minecart written off its deck must be released at the write", on = "2026-12-17")
    @Pins({"HOLD-3", "ENT-4"})
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.advance(client(), GameTicks.server(), FALL_WINDOW_TICKS);",
            why = "the cart's position was read where the write left it and is read again after this"
                    + " stretch of the cart falling; the verdict is the horizontal distance between the"
                    + " two reads, and its message names both. The bar is an UPPER bound, so overshoot"
                    + " gives a thrown cart longer to travel and can only turn a green red.")
    public void aMinecartWrittenOffItsDeckByATeleportKeepsTheWrite() throws Exception {
        Craft craft = buildCraft();
        Reply spot = deckCell(craft, 0);
        requireArranged("the craft must have a free deck cell to drop the minecart on: " + spot, spot.ok());
        Reply dropped = Reply.of(arrange("stellurgytest vs drop-entity 0 minecraft:minecart " + spot.number("x")
                + " " + (spot.number("y") + DROP_HEIGHT) + " " + spot.number("z")).raw());
        requireArranged("the minecart must be in the world: " + dropped, dropped.bool("found"));
        writtenCart = dropped.integer("entityId");
        try {
            landingWindow();

            // CONTROL 1 - the deck really did take the cart: a body nothing holds cannot be written
            // off it, and everything below would measure nothing.
            Reply taken = bodyData(craft, writtenCart);
            assertEquals("a minecart dropped on a deck must be held by it before anything is written"
                            + " off it: held by " + taken.textOr("deckHeldBy", "none"),
                    craft.shipId, taken.textOr("deckHeldBy", "none"));

            int srcX = (int) Math.floor(craft.seat.shipWorldX);
            int srcZ = (int) Math.floor(craft.seat.shipWorldZ);
            int dstX = srcX + CARRY_DX;
            int dstZ = srcZ;
            assertTrue("the destination chunk was not force-loaded, so the world would never simulate"
                            + " the cart there and the write would never be answered",
                    Reply.of(arrange("stellurgytest chunk forceload 0 " + (dstX >> 4) + " " + (dstZ >> 4)).raw()).ok());

            // The write: the verb's teleport shape, which reaches the cart's own setPosition
            // override through setPositionAndUpdate - around move(), so the association the deck
            // must answer for is exactly the one it held. The reply names where the write landed, so
            // a relocation the world refused is told apart from one that took.
            Reply moved = Reply.of(arrange("stellurgytest entity set-pos 0 " + writtenCart + " " + dstX + " "
                    + WRITE_Y + " " + dstZ).raw());
            requireArranged("the position write itself failed, so the hold was never asked anything: "
                    + moved, moved.ok());
            requireArranged("the write must have landed the cart at its destination: it reports "
                    + moved.number("posX") + " instead of " + dstX, Math.abs(moved.number("posX") - dstX) < 1.0);

            // Read where the write left the cart, once the deck's next pass has answered it:
            // consecutive probe commands are separated by a complete server pass, so this read
            // follows the answer.
            String afterWrite = read("stellurgytest vs player-ship-data 0 " + writtenCart).raw();
            double writeX = Reply.of(afterWrite).number("playerX");
            double writeZ = Reply.of(afterWrite).number("playerZ");
            int tickedAt = Reply.of(afterWrite).integer("ticksExisted");

            // CONTROL 2 - the hold really did end. A cart still held after a write that far past
            // the stay region is a write the deck answered by keeping, and everything below would
            // measure a carried cart, not a released one.
            assertTrue("a minecart written off its deck must be released at the write: it is still held"
                    + " (shipLoaded true, the write past the stay region kept it): " + afterWrite,
                    !Reply.of(afterWrite).bool("shipLoaded"));
            // CONTROL 3 - the write really did take: the cart stands in the destination's
            // neighbourhood, not back on the deck's point. A hold that answered the write by
            // re-seating the cart where it stood reads here as a cart at the craft.
            assertTrue("the write did not take the minecart to its destination: it stands at " + writeX
                    + " instead of near " + dstX + " (" + afterWrite + ")",
                    Math.abs(writeX - dstX) < CARRY_DX / 2.0);

            GameTicks.advance(client(), GameTicks.server(), FALL_WINDOW_TICKS);

            // THE VERDICT: the release hands the cart to the world where the write put it, and the
            // world's own fall is straight down. The ticked gate beside it is the stillness proof:
            // a cart the world is not ticking reads perfectly still too.
            String after = read("stellurgytest vs player-ship-data 0 " + writtenCart).raw();
            double drift = Math.hypot(Reply.of(after).number("playerX") - writeX,
                    Reply.of(after).number("playerZ") - writeZ);
            int tickedAfter = Reply.of(after).integer("ticksExisted");
            requireArranged("the world must have been simulating the cart across the window, or a"
                    + " reading of \"it stayed put\" is about nothing (ticked " + (tickedAfter - tickedAt)
                    + " of " + FALL_WINDOW_TICKS + ")", tickedAfter - tickedAt >= FALL_WINDOW_TICKS / 2.0);
            assertTrue("a minecart written off its ship must stay where the write landed it, not be"
                            + " thrown or written back: it drifted " + drift + " blocks horizontally in "
                            + FALL_WINDOW_TICKS + " ticks of falling (allowed " + ALLOWED_HORIZONTAL_DRIFT
                            + "); writeTargetX=" + dstX + " writeX=" + writeX + " afterWrite=" + afterWrite
                            + " after=" + after,
                    drift <= ALLOWED_HORIZONTAL_DRIFT);
        } finally {
            arrange("stellurgytest entity remove 0 " + writtenCart);
            writtenCart = 0;
        }
    }

    // -- a boat on dry land rests on a deck as on the ground -----------------------------------------------------------

    @RedWitness(verdict = "must be held by the deck it landed on", member = "DeckFrameTick#admissible",
            at = "!(entity instanceof EntityLivingBase) ||", replacedBy = "entity instanceof EntityLivingBase &&",
            fails = "a boat dropped on a deck must be held by it: held by none",
            on = "2026-10-29")
    @NotYetRed(prose = "the REST verdict, asserted after the hold, has not been seen red: under the admission break"
            + " above the boat is not held, so the scenario ends at the hold verdict before the deck rolls.")
    @Pins({"ENT-1", "ENT-3"})
    @Test
    public void aBoatDroppedOnADeckIsHeldAndStaysWhereItLandedWhileTheDeckRollsTo60Degrees() throws Exception {
        // R11-OK: the hold is DeckFrameTick#admissible's decision, asserted in heldAndAtRestWhileTheDeckRolls.
        // A boat is moved by a player only by touch or from its seat, and none is on the deck. It is 1.375
        // blocks wide, so it lies a cell further from the seat than the free cell beside it.
        heldAndAtRestWhileTheDeckRolls("minecraft:boat", "a boat", 0.0, 1, 0.0);
    }

    // -- an arrow that falls onto a deck sticks in it and stays where it stuck ----------------------------------------

    /**
     * How far above the face of the block it hits an arrow coming straight down stops, in blocks: vanilla
     * backs a stuck arrow off its hit point by this much along its path ({@code EntityArrow#onHit}).
     */
    private static final double ARROW_BACK_OFF = 0.05;

    @RedWitness(verdict = "must be held by the deck it landed on", member = "DeckFrameTick#admissible",
            at = "!(entity instanceof EntityLivingBase) ||", replacedBy = "entity instanceof EntityLivingBase &&",
            fails = "an arrow dropped on a deck must be held by it: held by none",
            on = "2026-10-29")
    @NotYetRed(prose = "the REST verdict, asserted after the hold, has not been seen red: under the admission break"
            + " above the arrow is not held, so the scenario ends at the hold verdict before the deck rolls.")
    @Pins({"ENT-1", "ENT-3"})
    @Test
    public void anArrowFallingOntoADeckIsHeldAndStaysWhereItStuckWhileTheDeckRollsTo60Degrees() throws Exception {
        // R11-OK: the hold is DeckFrameTick#admissible's decision, asserted in heldAndAtRestWhileTheDeckRolls.
        // An arrow is moved by a player only by its hit, and nobody shoots it.
        heldAndAtRestWhileTheDeckRolls("minecraft:arrow", "an arrow", 0.0, 0, ARROW_BACK_OFF);
    }

    /**
     * The free deck cell beside the seat, or the one {@code cellsOut} further from the seat in the same
     * direction - gated on that cell being empty with a solid floor - as {@code deck-spot} reports a cell.
     */
    private Reply deckCell(Craft craft, int cellsOut) throws Exception {
        Reply beside = Reply.of(read("stellurgytest vs deck-spot 0 id " + craft.shipId).raw());
        if (cellsOut == 0 || !beside.ok()) {
            return beside;
        }
        int[] step = sideStep(beside.text("side"));
        Reply out = Reply.of(read("stellurgytest vs deck-spot 0 id " + craft.shipId + " at "
                + (beside.integer("offX") + cellsOut * step[0]) + " " + beside.integer("offY") + " "
                + (beside.integer("offZ") + cellsOut * step[1])).raw());
        requireArranged("the cell " + cellsOut + " further from the seat must be on the deck: " + out,
                out.ok() && out.bool("floorSolid"));
        String cell = out.integer("subX") + " " + out.integer("subY") + " " + out.integer("subZ");
        requireArranged("the cell " + cellsOut + " further from the seat must be empty: " + blockAt(cell),
                blockAt(cell).bool("isAir"));
        return out;
    }

    /** The unit step on the deck, {x, z}, toward the horizontal side {@code deck-spot} names. */
    private static int[] sideStep(String side) {
        switch (side) {
            case "north": return new int[]{0, -1};
            case "south": return new int[]{0, 1};
            case "west": return new int[]{-1, 0};
            case "east": return new int[]{1, 0};
            default: throw new AssertionError("deck-spot named no horizontal side: " + side);
        }
    }

    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.advance(client(), GameTicks.server(), LAND_TICKS);",
            why = "the deck takes a body on its update and the body lands by its own falling, and neither announces"
                    + " itself to a body the deck refused, so the stretch is spent in full and what the landing"
                    + " left is read once after it.")
    private void landingWindow() throws Exception {
        GameTicks.advance(client(), GameTicks.server(), LAND_TICKS);
    }

    // -- a falling block that lands on a deck becomes a block of the craft ---------------------------------------------

    @RedWitness(verdict = "must land as a block of the craft", member = "DeckFrameTick#admissible",
            at = "!(entity instanceof EntityLivingBase) ||", replacedBy = "entity instanceof EntityLivingBase &&",
            fails = "sand falling onto a deck must land as a block of the craft, in the deck cell it fell into: the"
                    + " cell holds {\"pos\":[19200001,128,307199],\"block\":\"minecraft:air\"",
            on = "2026-10-29")
    @Pins("ENT-1")
    @Test
    public void sandFallingOntoADeckRolled30DegreesBecomesABlockOfTheCraft() throws Exception {
        Craft craft = buildCraft();
        rollTo(craft, 30.0);
        Reply spot = Reply.of(read("stellurgytest vs deck-spot 0 id " + craft.shipId).raw());
        requireArranged("the craft must have a free deck cell to drop the sand on: " + spot, spot.ok());
        String cell = spot.integer("subX") + " " + spot.integer("subY") + " " + spot.integer("subZ");
        requireArranged("the deck cell the sand falls into must be empty before it falls: " + blockAt(cell),
                "minecraft:air".equals(blockAt(cell).text("block")));

        Reply sand = Reply.of(arrange("stellurgytest vs drop-falling-block 0 minecraft:sand " + spot.number("x") + " "
                + (spot.number("y") + DROP_HEIGHT) + " " + spot.number("z")).raw());
        requireArranged("the falling sand must be in the world: " + sand, sand.bool("found"));

        landingWindow();
        Reply landed = blockAt(cell);
        assertEquals("sand falling onto a deck must land as a block of the craft, in the deck cell it fell into:"
                + " the cell holds " + landed, "minecraft:sand", landed.text("block"));
    }

    // -- primed TNT aboard is an explosion aboard ----------------------------------------------------------------------

    /**
     * How long primed TNT burns before it explodes, in server ticks: vanilla's fuse for TNT that nothing lit
     * shorter ({@code EntityTNTPrimed}'s own default).
     */
    private static final int TNT_FUSE_TICKS = 80;

    /**
     * How far above the deck the world's stone stands, in blocks. An explosion of TNT's power 4 breaks stone
     * at that distance on nearly every ray that reaches it: a ray starting at 4 x (0.7..1.3) loses 0.225 per
     * 0.3-block step through air and 1.89 entering stone, so at 1.9 blocks (six steps) it arrives with 1.45 to
     * 3.85 against that 1.89.
     */
    private static final int STONE_ABOVE_DECK = 2;

    @RedWitness(verdict = "must leave the world's stone above it standing", member = "DeckFrameTick#admissible",
            at = "!(entity instanceof EntityLivingBase) ||", replacedBy = "entity instanceof EntityLivingBase &&",
            fails = "primed TNT exploding on a deck must leave the world's stone above it standing: the cell holds"
                    + " {\"pos\":[4215,157,4022],\"block\":\"minecraft:air\"",
            on = "2026-10-29")
    @NotYetRed(prose = "the CRAFT verdict, asserted after the world one, is not red under the admission break:"
            + " the substrate repeats every world explosion in the subspace of the crafts near it, so TNT the deck"
            + " does not hold breaks the deck too.")
    @RedWitness(member = "MixinWorldEnvironmentAtWorldPoint#stellurgy$engineSkyVisibility",
            at = "return ((DeckFrameWorld) world).stellurgy$rawCanSeeSky(pos);",
            replacedBy = "return world.canSeeSky(pos);",
            fails = "the light engine must see raw open craft sky", on = "2026-11-04")
    @Pins({"ENT-1", "ENT-9"})
    @Test
    public void primedTntOnADeckExplodesAboardAndLeavesTheWorldsStoneAboveItStanding() throws Exception {
        dev.stannismod.stellurgy.test.Events light = new dev.stannismod.stellurgy.test.Events(
                c -> read(c).raw(), ticks -> GameTicks.advance(client(), GameTicks.server(), ticks), evictionReports());
        Craft craft = buildCraft();
        Reply spot = Reply.of(read("stellurgytest vs deck-spot 0 id " + craft.shipId).raw());
        requireArranged("the craft must have a free deck cell to put the TNT on: " + spot, spot.ok());
        String deckBlock = spot.integer("subX") + " " + (spot.integer("subY") - 1) + " " + spot.integer("subZ");
        requireArranged("the TNT must stand on a block of the craft: " + blockAt(deckBlock),
                !blockAt(deckBlock).bool("isAir"));
        String stone = (int) Math.floor(spot.number("x")) + " "
                + ((int) Math.floor(spot.number("y")) + STONE_ABOVE_DECK) + " " + (int) Math.floor(spot.number("z"));
        arrange("setblock " + stone + " minecraft:stone");
        try {
            requireArranged("the world's stone must stand above the deck: " + blockAt(stone),
                    "minecraft:stone".equals(blockAt(stone).text("block")));

            long lightMark = light.markInstrumented();
            Reply tnt = Reply.of(arrange("stellurgytest vs drop-entity 0 minecraft:tnt " + spot.number("x") + " "
                    + (spot.number("y") + DROP_HEIGHT) + " " + spot.number("z")).raw());
            requireArranged("the primed TNT must be in the world: " + tnt, tnt.bool("found"));

            fuseWindow();
            java.util.List<String> sky = dev.stannismod.stellurgy.test.Events.recordsWhere(
                    light.since(lightMark, "engine_sky"), "ship", craft.shipId);
            requireArranged("the explosion must relight open craft sky below the world's stone", !sky.isEmpty());
            for (String sample : sky) {
                assertEquals("the light engine must see raw open craft sky, not the world's roof: " + sample,
                        15.0, dev.stannismod.stellurgy.test.Events.number(sample, "sky"), 0.0);
            }
            Reply world = blockAt(stone);
            assertEquals("primed TNT exploding on a deck must leave the world's stone above it standing: the cell"
                    + " holds " + world, "minecraft:stone", world.text("block"));
            Reply aboard = blockAt(deckBlock);
            assertTrue("primed TNT exploding on a deck must break the craft's block under it: the cell holds "
                    + aboard, aboard.bool("isAir"));
        } finally {
            arrange("setblock " + stone + " minecraft:air");
        }
    }

    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.advance(client(), GameTicks.server(), TNT_FUSE_TICKS + LAND_TICKS);",
            why = "the explosion is the fuse running out, which nothing announces to a test, so the fuse and a"
                    + " landing's worth beyond it are spent in full and what the explosion left is read once after.")
    private void fuseWindow() throws Exception {
        GameTicks.advance(client(), GameTicks.server(), TNT_FUSE_TICKS + LAND_TICKS);
    }

    private Reply blockAt(String cell) throws Exception {
        return Reply.of(read("stellurgytest block at 0 " + cell).raw());
    }

    private Reply bodyData(Craft craft, int bodyId) throws Exception {
        return Reply.of(read("stellurgytest vs player-ship-data 0 " + bodyId + " " + craft.shipId).raw());
    }
}
