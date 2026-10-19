package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.AssembledCraft;
import dev.stannismod.stellurgy.test.Disposal;
import dev.stannismod.stellurgy.test.EntityState;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.Window;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import dev.stannismod.stellurgy.test.contract.Wait;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertTrue;

/**
 * A gravity source acts where it stands, in its own frame, through the one gravity resolution (system doc
 * gravity-field, INV-GRV-04; `C30` ENT-7's gravity half).
 *
 * <p><b>A new group.</b> The field's law is pinned in the fast tier (`GravityFieldLawsTest`); what is left
 * for a boot is the wiring — an area gravity block places its field, the resolution finds it in the frame
 * it stands in, and the gravity application moves a body by it. No existing group holds that cluster: the
 * area block's own group asks whether its multiblock forms, and the deck groups whether a deck holds a
 * body.</p>
 *
 * <p><b>Does not see</b>: the field's own shape law (the fast tier's), a client's prediction of the same
 * motion, and how the block is configured from its GUI — a probe presses the GUI's server handler.</p>
 */
public class GravityFieldSourceTest extends AbstractSharedServerTest {

    /**
     * A constant: the field's target, in hundredths of a g — the experiment's dose. Half a g pushes a
     * body far enough in a short window to read, and keeps one application (0.04 blocks/tick² for a living
     * body) clear of both none and two.
     */
    private static final int FIELD_HUNDREDTHS = 50;

    /**
     * A constant: the field's magnitude the target names, in g. Its ramp to that target is the block's
     * own; the arrangement reads that it got there.
     */
    private static final double FIELD_G = FIELD_HUNDREDTHS / 100.0;

    /**
     * A constant: how many updates the block is given to ramp from rest to its target — the experiment's
     * dose, derived from the block's ramp of 0.001 g per update (`TileAreaGravityController#update`) as
     * the target over that step, with a fifth more so a ramp that lands a step late still arrives. The
     * arrangement then reads where the ramp stands rather than trusting this.
     */
    private static final int RAMP_UPDATES = (int) Math.ceil(FIELD_G / 0.001 * 1.2);

    /**
     * A constant: what one g does to a living body in one tick — vanilla's own pull, 0.08 blocks per
     * tick, outside our code. The contract scales a field by the body's class pull per g.
     */
    private static final double LIVING_PULL_PER_TICK = 0.08;

    /**
     * A constant: vanilla's damping of a living body's horizontal velocity per tick on a stone floor
     * (`EntityLivingBase#travel`: the floor's slipperiness, 0.6 for stone as for any block that does not
     * change it, times 0.91, both FLOATS multiplied as floats). Part of the law the window's two readings
     * are inverted through to recover the acceleration the field gave. A floor and not the air: a body
     * standing stays in the field's box for as long as a window takes, where a falling one leaves it.
     */
    private static final double FLOOR_DAMPING = 0.6F * 0.91F;

    /**
     * A constant: the band, as fractions of one field's worth, inside which the recovered acceleration
     * reads as ONE application. Its edges are set by what it must tell apart — no field (0) and the field
     * applied twice (2) — with the middle wide enough for production's own living pull per g (0.0755,
     * 5.6 % under vanilla's) and the float rounding of the motion it is read through.
     */
    private static final double ONE_FIELD_LOW = 0.75;
    private static final double ONE_FIELD_HIGH = 1.25;

    /**
     * A constant: the ticks between the two reads of the window — the experiment's dose. The law below
     * holds over any span the clock reports; this only has to be long enough for the position to change by
     * many times its rounding, which one tick already gives.
     */
    private static final int WINDOW_TICKS = 12;

    /**
     * A constant: where the body in the field stands, in blocks east of the block. Its floor runs from here
     * to {@link #INSIDE_FLOOR_END}; at the terminal speed one field gives on stone, 1.2 × 0.0378 blocks per
     * tick, a body crosses that in about 150 ticks, several windows' worth.
     */
    private static final int INSIDE_OFFSET = 4;
    private static final int INSIDE_FLOOR_END = 12;

    /**
     * A constant: where the control body stands, in blocks east of the block — outside the field's box
     * (whose half-side the block reports, 15 at the default slider) by more than a blend width.
     */
    private static final int OUTSIDE_OFFSET = 22;

    /** A constant: how far above the block the two floors are laid, clear of its multiblock. */
    private static final int FLOOR_RISE = 4;

    @Pins("INV-GRV-04")
    @Regions(of = "INV-GRV-04", value = {"world source, world body"})
    @RedWitness(verdict = "inside", member = "GravityHandler#apply", at = "entity.motionX += pull * field.x;",
            replacedBy = "", fails = "INV-GRV-04 inside", on = "2026-10-19")
    @RedWitness(verdict = "inside", member = "GravityHandler#apply", at = "entity.motionX += pull * field.x;",
            replacedBy = "entity.motionX += 2 * pull * field.x;", fails = "INV-GRV-04 inside", on = "2026-10-19")
    @RedWitness(verdict = "outside", member = "TileAreaGravityController#field", at = ".grow(getRadius())",
            replacedBy = ".grow(4 * getRadius())", fails = "INV-GRV-04 outside", on = "2026-10-19")
    @Wait(shape = Wait.Shape.WINDOW, at = "Window.over(",
            why = "the subject is a velocity the field changes every tick; nothing is published when it does,"
                    + " so the two reads and the ticks between them ARE the measurement")
    @Test
    public void aWorldFieldPushesAFreeBodyAlongItsDirectionOnlyInsideIt() throws Exception {
        FixtureSite site = clearedSite(20, 14, "an area gravity block in the world, a body in its field and"
                + " one beyond it");
        int dim = site.dim;
        int cx = site.x, cy = site.y + 2, cz = site.z;
        arrange("stellurgytest chunk hold " + dim + " " + (cx + 12) + " " + cy + " " + cz + " 4").requireOk();
        try {
            arrange("stellurgytest fixture multiblock gravity-controller " + dim + " " + cx + " " + cy + " " + cz)
                    .requireOk();
            requireArranged("the block's multiblock must form",
                    act("stellurgytest machine try-complete " + dim + " " + cx + " " + cy + " " + cz).bool("isComplete"));
            arrange("stellurgytest energy inject " + dim + " " + cx + " " + (cy - 1) + " " + cz + " 100000").requireOk();
            arrange("stellurgytest machine set-enabled " + dim + " " + cx + " " + cy + " " + cz + " true").requireOk();
            arrange("stellurgytest arrange gravity-field " + dim + " " + cx + " " + cy + " " + cz + " east "
                    + FIELD_HUNDREDTHS).requireOk();
            act("stellurgytest tile force-tick " + dim + " " + cx + " " + cy + " " + cz + " " + RAMP_UPDATES).requireOk();
            Reply block = read("stellurgytest tile gravity-field " + dim + " " + cx + " " + cy + " " + cz);
            requireArranged("the block must have ramped to its target and pull east alone: " + block,
                    block.number("currGravity") == FIELD_G
                            && java.util.Arrays.equals(new int[]{0, 0, 0, 0, 0, 1}, block.intArray("sides")));
            double reach = block.number("reachBlocks");
            requireArranged("the body in the field must stay a blend width inside its box, and the control body"
                            + " stand beyond it by more than one: reach " + reach,
                    INSIDE_FLOOR_END + 1 < reach + 1 - 2 && OUTSIDE_OFFSET > reach + 1 + 2);

            int floorY = cy + FLOOR_RISE;
            arrange("stellurgytest fill " + dim + " " + (cx + INSIDE_OFFSET - 1) + " " + floorY + " " + (cz - 1) + " "
                    + (cx + INSIDE_FLOOR_END) + " " + floorY + " " + (cz + 1) + " minecraft:stone").requireOk();
            arrange("stellurgytest fill " + dim + " " + (cx + OUTSIDE_OFFSET - 1) + " " + floorY + " " + (cz - 1) + " "
                    + (cx + OUTSIDE_OFFSET + 2) + " " + floorY + " " + (cz + 1) + " minecraft:stone").requireOk();
            int inside = act("stellurgytest entity spawn " + dim + " " + (cx + INSIDE_OFFSET + 0.5) + " "
                    + (floorY + 1) + " " + (cz + 0.5) + " minecraft:armor_stand").integer("entityId");
            int outside = act("stellurgytest entity spawn " + dim + " " + (cx + OUTSIDE_OFFSET + 0.5) + " "
                    + (floorY + 1) + " " + (cz + 0.5) + " minecraft:armor_stand").integer("entityId");

            Window<Bodies> window = Window.over(
                    () -> new Bodies(
                            EntityState.byId(c -> read(c).raw(), dim, inside).requireAlive("the body in the field"),
                            EntityState.byId(c -> read(c).raw(), dim, outside).requireAlive("the body beyond it")),
                    client(), GameTicks.world(dim), n -> GameTicks.advanceWorld(client(), dim, n), WINDOW_TICKS);

            long span = window.tickSpan();
            int updatesIn = (int) window.change(s -> s.of(0).ticksExisted());
            int updatesOut = (int) window.change(s -> s.of(1).ticksExisted());
            requireArranged("both bodies must have been updated once on every tick of the window: updates "
                    + updatesIn + " and " + updatesOut + " over " + span + " ticks — " + window,
                    updatesIn == span && updatesOut == span);

            double expected = FIELD_G * LIVING_PULL_PER_TICK;
            double given = accelerationGiven(window, 0, updatesIn);
            assertTrue("INV-GRV-04 inside: a body in a field of " + FIELD_G + " g east must gain ONE field's worth of"
                            + " velocity east per tick, " + expected + " blocks/tick² by vanilla's living pull; it gained "
                            + given + " — " + window,
                    given >= ONE_FIELD_LOW * expected && given <= ONE_FIELD_HIGH * expected);
            double beyond = accelerationGiven(window, 1, updatesOut);
            assertTrue("INV-GRV-04 outside: a body beyond the field's box must gain nothing east; it gained "
                    + beyond + " blocks/tick² — " + window, beyond == 0);
        } finally {
            arrange("stellurgytest chunk release").requireOk();
        }
    }

    /**
     * A constant: the updates a body on stone needs to reach its terminal speed under a constant push —
     * the experiment's dose, derived from the floor's damping: what is left of any earlier velocity after
     * n updates is dⁿ, and n is taken so that dⁿ < 1e-6, under the read's own rounding.
     */
    private static final int SETTLE_UPDATES = (int) Math.ceil(Math.log(1e-6) / Math.log(FLOOR_DAMPING));

    /**
     * A constant: a link's deadline, in ticks — the deck decides whether it takes a body on that body's
     * first update; forty ticks only bounds how late a loaded server runs that update.
     */
    private static final int ADMISSION_LINK_TICKS = 40;

    /**
     * A constant: where the body is put down aboard, in blocks along the deck's X from the flight
     * computer. The strip it stands on runs from the deck's edge ({@link #STRIP_FROM}) to past the block's
     * multiblock ({@link #STRIP_TO}); a field pulling toward −X slides it back toward the deck, about
     * 0.045 blocks a tick at terminal speed, so it stays on the strip for well over a hundred ticks.
     */
    private static final double ABOARD_X = 12.5;
    private static final int STRIP_FROM = 4;
    private static final int STRIP_TO = 18;
    /** A constant: the block's controller aboard, along the deck's X from the flight computer. */
    private static final int ABOARD_BLOCK_X = 16;
    /** A constant: the lane the strip and the body stand in, along the deck's Z from the flight computer. */
    private static final int LANE_Z = 2;

    @Pins("INV-GRV-04")
    @Regions(of = "INV-GRV-04", value = {"craft source, held body"})
    @RedWitness(verdict = "aboard", member = "GravityResolution#fieldAt",
            at = "VSIntegration.toShipFrameFor(world, craft, worldPoint.x, worldPoint.y, worldPoint.z)",
            replacedBy = "new double[]{worldPoint.x, worldPoint.y, worldPoint.z}", fails = "INV-GRV-04 aboard",
            on = "2026-10-19")
    @RedWitness(verdict = "aboard", member = "GravityHandler#apply", at = "entity.motionX += pull * field.x;",
            replacedBy = "", fails = "INV-GRV-04 aboard", on = "2026-10-19")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advanceWorld(client(), dim, SETTLE_UPDATES)",
            why = "the dose that brings the body to its terminal speed on the strip; the verdict is the window"
                    + " after it, and no record says a speed has stopped changing")
    @Wait(shape = Wait.Shape.WINDOW, at = "Window<Reply> window = Window.over(",
            why = "the subject is the body's steady speed along the deck; nothing is published while it holds,"
                    + " so the two reads and the ticks between them ARE the measurement")
    @Test
    public void aFieldAboardPushesAHeldBodyAlongTheDeck() throws Exception {
        String what = "an area gravity block aboard a craft, and a body its deck holds in the block's field";
        FixtureSite site = site();
        int dim = site.dim;
        Events events = new Events(c -> read(c).raw(), n -> GameTicks.advance(client(), GameTicks.server(), n),
                evictionReports());
        Reply fixture = AssembledCraft.lay(site, c -> arrange(c).raw(), "with-pilot-deck", 20, 10, what);
        AssembledCraft craft = AssembledCraft.assemble(site, c -> act(c).raw(), events, fixture, what);
        arrange("stellurgytest chunk hold " + dim + " " + site.x + " " + site.y + " " + site.z + " 4").requireOk();
        try {
            int ax = craft.afcX, ay = craft.afcY, az = craft.afcZ;
            // A stone strip continuing the deck (whose top is the flight computer's own level) along +X,
            // and the block's multiblock standing on its far end, all built in the craft's subspace.
            arrange("stellurgytest fill " + dim + " " + (ax + STRIP_FROM) + " " + (ay - 1) + " " + (az + LANE_Z - 1)
                    + " " + (ax + STRIP_TO) + " " + (ay - 1) + " " + (az + LANE_Z + 1) + " minecraft:stone").requireOk();
            int bx = ax + ABOARD_BLOCK_X, by = ay + 1, bz = az + LANE_Z;
            arrange("stellurgytest fixture multiblock gravity-controller " + dim + " " + bx + " " + by + " " + bz)
                    .requireOk();
            requireArranged("the block's multiblock must form aboard",
                    act("stellurgytest machine try-complete " + dim + " " + bx + " " + by + " " + bz).bool("isComplete"));
            arrange("stellurgytest energy inject " + dim + " " + bx + " " + (by - 1) + " " + bz + " 100000").requireOk();
            arrange("stellurgytest machine set-enabled " + dim + " " + bx + " " + by + " " + bz + " true").requireOk();
            arrange("stellurgytest arrange gravity-field " + dim + " " + bx + " " + by + " " + bz + " west "
                    + FIELD_HUNDREDTHS).requireOk();
            act("stellurgytest tile force-tick " + dim + " " + bx + " " + by + " " + bz + " " + RAMP_UPDATES).requireOk();
            Reply block = read("stellurgytest tile gravity-field " + dim + " " + bx + " " + by + " " + bz);
            requireArranged("the block aboard must have ramped to its target and pull toward the deck's −X alone: "
                            + block, block.number("currGravity") == FIELD_G
                            && java.util.Arrays.equals(new int[]{0, 0, 0, 0, 1, 0}, block.intArray("sides")));
            double reach = block.number("reachBlocks");
            requireArranged("the strip the body slides along must lie a blend width inside the field's box: reach "
                    + reach, ABOARD_BLOCK_X - STRIP_FROM < reach - 2);

            Reply drop = read("stellurgytest vs to-world " + dim + " id " + craft.physicsId + " " + (ax + ABOARD_X)
                    + " " + (ay + 0.05) + " " + (az + LANE_Z + 0.5)).requireOk();
            long mark = events.mark();
            int body = arrange("stellurgytest vs drop-stand " + dim + " " + drop.number("worldX") + " "
                    + drop.number("worldY") + " " + drop.number("worldZ")).integer("entityId");
            events.awaitRecordWithFields(mark, "deck_entered", what + " — the craft's deck must take the body put"
                    + " down on its strip", ADMISSION_LINK_TICKS, "e", String.valueOf(body), "ship", craft.physicsId);
            GameTicks.advanceWorld(client(), dim, SETTLE_UPDATES);

            String state = "stellurgytest vs player-ship-data " + dim + " " + body + " " + craft.physicsId;
            Window<Reply> window = Window.over(() -> read(state), client(), GameTicks.world(dim),
                    n -> GameTicks.advanceWorld(client(), dim, n), WINDOW_TICKS);
            long span = window.tickSpan();
            // NaN unless the deck held the body at BOTH reads: a change of the two answers whether both did.
            boolean heldThroughout = !Double.isNaN(window.change(
                    r -> craft.physicsId.equals(r.textOr("deckHeldBy", null)) ? 0 : Double.NaN));
            int updates = (int) window.change(r -> r.integer("ticksExisted"));
            requireArranged("the deck must hold the body at both reads, and it must have been updated once a tick: "
                    + updates + " updates over " + span + " ticks — " + window, heldThroughout && updates == span);

            // At terminal speed each update moves the body by the push plus what was left of the last one,
            // u = a + d·u, so its steady step along the deck is a / (1 − d).
            double expected = FIELD_G * LIVING_PULL_PER_TICK;
            double step = -window.rate(r -> r.number("bodyShipFrameX"));
            double given = step * (1 - FLOOR_DAMPING);
            assertTrue("INV-GRV-04 aboard: a body the deck holds in the craft's own field of " + FIELD_G + " g along"
                            + " the deck's −X must slide that way at the steady speed one field's worth gives on stone,"
                            + " " + expected + " blocks/tick² by vanilla's living pull; its speed along the deck gives "
                            + given + " — " + window,
                    given >= ONE_FIELD_LOW * expected && given <= ONE_FIELD_HIGH * expected);
        } finally {
            arrange("stellurgytest chunk release").requireOk();
            Disposal.ship(c -> arrange(c).raw(), events, dim, craft.physicsId);
        }
    }

    /**
     * A constant: the world field's target in the held-body scenario, in hundredths of a g — the experiment's
     * dose. Weaker than {@link #FIELD_HUNDREDTHS} so that a body slides only about two blocks across the
     * settle and the window, which a 5×5 deck holds, and still several times the read's rounding per tick.
     */
    private static final int WORLD_FIELD_HUNDREDTHS = 20;

    /**
     * A constant: the block's radius slider at its top, the threshold the block's reach is set against —
     * production's own bound (`TileAreaGravityController#getTotalProgress`, slider 1). Reach 32 lets a block
     * hanging under the launchpad cover a craft hovering above it, however the craft has turned.
     */
    private static final int RADIUS_SLIDER_TOP = 22;

    /**
     * A constant: the ticks a craft is given to turn a quarter about its vertical axis under an attitude hold and
     * settle there — the experiment's dose. Measured 2026-10-19: 60 ticks reached the quarter in one run and
     * stood at ~71° in the next (deck X still 0.32 along world X), so the hold had not settled; widened to 150,
     * and only ever widened. The arrangement measures the turn either way.
     */
    private static final int QUARTER_TURN_TICKS = 150;

    /**
     * A constant: how far the turned deck's X may still point along world X, as a cosine — 0.2 is 78° of
     * turn or more, past which a field along world X has a component along the deck's Z of at least 0.98 of
     * itself and, unrotated, would land on the deck's X instead.
     */
    private static final double TURNED_ENOUGH = 0.2;

    /**
     * A constant: the largest step along the deck's X the verdict accepts, as a fraction of one field's
     * worth along its Z: the field's leak through a turn short of a quarter (sin 12° ≈ 0.21 at the turn the
     * arrangement accepts), rounded up.
     */
    private static final double ACROSS_LEAK = 0.25;

    @Pins("INV-GRV-04")
    @Regions(of = "INV-GRV-04", value = {"world source, held body"})
    @RedWitness(verdict = "on the deck's axes", member = "GravityResolution#fieldOnBody",
            at = "VSIntegration.rotateToShipFrameFor(world, craft, field.x, field.y, field.z)",
            replacedBy = "new double[]{field.x, field.y, field.z}", fails = "INV-GRV-04 on the deck's axes",
            on = "2026-10-19")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advanceWorld(client(), dim, QUARTER_TURN_TICKS)",
            why = "the dose that turns the craft a quarter; the arrangement measures the turn it produced")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advanceWorld(client(), dim, SETTLE_UPDATES)",
            why = "the dose that brings the body to its terminal speed on the deck; the verdict is the window"
                    + " after it, and no record says a speed has stopped changing")
    @Wait(shape = Wait.Shape.WINDOW, at = "Window<Reply> window = Window.over(",
            why = "the subject is the body's steady speed along the deck; nothing is published while it holds,"
                    + " so the two reads and the ticks between them ARE the measurement")
    @Test
    public void aWorldFieldReachesAHeldBodyOnTheDecksAxes() throws Exception {
        String what = "an area gravity block in the world under a craft turned a quarter, and a body its deck holds";
        FixtureSite site = site();
        int dim = site.dim;
        Events events = new Events(c -> read(c).raw(), n -> GameTicks.advance(client(), GameTicks.server(), n),
                evictionReports());
        Reply fixture = AssembledCraft.lay(site, c -> arrange(c).raw(), "with-pilot-deck", 20, 10, what);
        AssembledCraft craft = AssembledCraft.assemble(site, c -> act(c).raw(), events, fixture, what);
        arrange("stellurgytest chunk hold " + dim + " " + site.x + " " + site.y + " " + site.z + " 4").requireOk();
        try {
            int ax = craft.afcX, ay = craft.afcY, az = craft.afcZ;
            // A quarter turn about the vertical: deck-down stays world-down, and the deck's X and Z trade places.
            requireArranged("the craft's flight computer must take the attitude command",
                    arrange("stellurgytest vs point-by-id " + dim + " " + craft.physicsId + " " + Math.sqrt(0.5)
                            + " 0 " + Math.sqrt(0.5) + " 0").bool("commanded"));
            GameTicks.advanceWorld(client(), dim, QUARTER_TURN_TICKS);
            double laneX = ax + 2.5, onDeck = ay + 0.05;
            Vec3 origin = worldOf(dim, craft, laneX, onDeck, az);
            Vec3 deckX = worldOf(dim, craft, laneX + 1, onDeck, az).minus(origin);
            Vec3 deckZ = worldOf(dim, craft, laneX, onDeck, az + 1).minus(origin);
            requireArranged("the craft must have turned a quarter about the vertical: deck X in the world " + deckX
                            + ", deck Z " + deckZ,
                    Math.abs(deckX.x) < TURNED_ENOUGH && Math.abs(deckX.y) < 0.1 && Math.abs(deckZ.y) < 0.1);

            // The world face that pulls a body along the deck's −Z, back across the deck from its +Z edge.
            String[] faces = {"east", "west", "south", "north"};
            double[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
            int best = 0;
            for (int i = 1; i < faces.length; i++) {
                if (-(dirs[i][0] * deckZ.x + dirs[i][1] * deckZ.z) > -(dirs[best][0] * deckZ.x + dirs[best][1] * deckZ.z)) {
                    best = i;
                }
            }
            int bx = site.x + 2, by = site.y - 12, bz = site.z + 2;
            arrange("stellurgytest fixture multiblock gravity-controller " + dim + " " + bx + " " + by + " " + bz)
                    .requireOk();
            requireArranged("the world block's multiblock must form",
                    act("stellurgytest machine try-complete " + dim + " " + bx + " " + by + " " + bz).bool("isComplete"));
            arrange("stellurgytest energy inject " + dim + " " + bx + " " + (by - 1) + " " + bz + " 100000").requireOk();
            arrange("stellurgytest machine set-enabled " + dim + " " + bx + " " + by + " " + bz + " true").requireOk();
            arrange("stellurgytest arrange gravity-field " + dim + " " + bx + " " + by + " " + bz + " " + faces[best]
                    + " " + WORLD_FIELD_HUNDREDTHS + " " + RADIUS_SLIDER_TOP).requireOk();
            double fieldG = WORLD_FIELD_HUNDREDTHS / 100.0;
            act("stellurgytest tile force-tick " + dim + " " + bx + " " + by + " " + bz + " "
                    + (int) Math.ceil(fieldG / 0.001 * 1.2)).requireOk();
            Reply block = read("stellurgytest tile gravity-field " + dim + " " + bx + " " + by + " " + bz);
            double reach = block.number("reachBlocks");
            requireArranged("the world block must have ramped to its target, and its box must hold the craft a blend"
                            + " width inside: " + block + " — the deck stands " + (origin.y - by) + " above it",
                    block.number("currGravity") == fieldG && origin.y - by < reach - 2
                            && Math.abs(origin.x - bx) < reach - 2 && Math.abs(origin.z - bz) < reach - 2);

            Vec3 drop = worldOf(dim, craft, laneX, onDeck, az + 2.5);
            long mark = events.mark();
            int body = arrange("stellurgytest vs drop-stand " + dim + " " + drop.x + " " + drop.y + " " + drop.z)
                    .integer("entityId");
            events.awaitRecordWithFields(mark, "deck_entered", what + " — the craft's deck must take the body put"
                    + " down on it", ADMISSION_LINK_TICKS, "e", String.valueOf(body), "ship", craft.physicsId);
            GameTicks.advanceWorld(client(), dim, SETTLE_UPDATES);

            String state = "stellurgytest vs player-ship-data " + dim + " " + body + " " + craft.physicsId;
            Window<Reply> window = Window.over(() -> read(state), client(), GameTicks.world(dim),
                    n -> GameTicks.advanceWorld(client(), dim, n), WINDOW_TICKS);
            long span = window.tickSpan();
            boolean heldThroughout = !Double.isNaN(window.change(
                    r -> craft.physicsId.equals(r.textOr("deckHeldBy", null)) ? 0 : Double.NaN));
            int updates = (int) window.change(r -> r.integer("ticksExisted"));
            requireArranged("the deck must hold the body at both reads, and it must have been updated once a tick: "
                    + updates + " updates over " + span + " ticks — " + window, heldThroughout && updates == span);

            double expected = fieldG * LIVING_PULL_PER_TICK;
            double along = -window.rate(r -> r.number("bodyShipFrameZ")) * (1 - FLOOR_DAMPING);
            double across = Math.abs(window.rate(r -> r.number("bodyShipFrameX"))) * (1 - FLOOR_DAMPING);
            assertTrue("INV-GRV-04 on the deck's axes: a world field of " + fieldG + " g pulling " + faces[best]
                            + " — along the turned deck's −Z — must move a body the deck holds that way by one field's"
                            + " worth, " + expected + " blocks/tick² by vanilla's living pull, and not along the deck's X;"
                            + " along −Z it gives " + along + ", across " + across + " — " + window,
                    along >= ONE_FIELD_LOW * expected && along <= ONE_FIELD_HIGH * expected
                            && across <= ACROSS_LEAK * expected);
        } finally {
            arrange("stellurgytest chunk release").requireOk();
            Disposal.ship(c -> arrange(c).raw(), events, dim, craft.physicsId);
        }
    }

    /**
     * A constant: how far from the block's centre the field is read, in blocks — the experiment's choice: at
     * least a blend width from every shape's centre, axis or plane where the expected force is full, and at
     * least a blend width inside the box (half-side 15 at the default slider), so coverage is 1 there.
     */
    private static final double READ_OFFSET = 5;

    @Pins("INV-MBM-25")
    @Regions(of = "INV-MBM-25", value = {"uniform", "toward a point", "away from a point", "toward a line",
            "toward a plane"})
    @RedWitness(verdict = "uniform", member = "TileAreaGravityController#field",
            at = "Vec3d force = new Vec3d(x, y, z).scale(m);", replacedBy = "Vec3d force = new Vec3d(x, y, z).scale(-m);",
            fails = "INV-MBM-25 uniform", on = "2026-10-19")
    @RedWitness(verdict = "away from a point", member = "TileAreaGravityController#field",
            at = "GravitySource.radial(centre, -m, region, blend)", replacedBy = "GravitySource.radial(centre, m, region, blend)",
            fails = "INV-MBM-25 away from a point", on = "2026-10-19")
    @RedWitness(verdict = "toward a line", member = "TileAreaGravityController#field",
            at = "GravitySource.towardLine(centre, axis, m, region, blend)",
            replacedBy = "GravitySource.towardPlane(centre, axis, m, region, blend)", fails = "INV-MBM-25 toward a line",
            on = "2026-10-19")
    @Test
    public void theShapeTheBlockIsSetToIsTheShapeOfItsField() throws Exception {
        FixtureSite site = clearedSite(20, 14, "an area gravity block in the world, set to each of its shapes");
        int dim = site.dim;
        int cx = site.x, cy = site.y + 2, cz = site.z;
        double ox = cx + 0.5, oy = cy + 0.5, oz = cz + 0.5;
        double m = FIELD_G, r = READ_OFFSET;
        arrange("stellurgytest chunk hold " + dim + " " + cx + " " + cy + " " + cz + " 2").requireOk();
        try {
            arrange("stellurgytest fixture multiblock gravity-controller " + dim + " " + cx + " " + cy + " " + cz)
                    .requireOk();
            requireArranged("the block's multiblock must form",
                    act("stellurgytest machine try-complete " + dim + " " + cx + " " + cy + " " + cz).bool("isComplete"));
            arrange("stellurgytest energy inject " + dim + " " + cx + " " + (cy - 1) + " " + cz + " 100000").requireOk();
            arrange("stellurgytest machine set-enabled " + dim + " " + cx + " " + cy + " " + cz + " true").requireOk();

            // Per shape, the east face on: the force expected at three points r from the centre along X, Y, Z,
            // straight from the clause — the block's magnitude along the face, toward or away from the centre,
            // toward the X axis through it, toward the plane through it normal to X.
            String[] shapes = {"uniform", "toward_point", "away_from_point", "toward_line", "toward_plane"};
            String[] regions = {"uniform", "toward a point", "away from a point", "toward a line", "toward a plane"};
            double[][][] expected = {
                    {{m, 0, 0}, {m, 0, 0}, {m, 0, 0}},
                    {{-m, 0, 0}, {0, -m, 0}, {0, 0, -m}},
                    {{m, 0, 0}, {0, m, 0}, {0, 0, m}},
                    {{0, 0, 0}, {0, -m, 0}, {0, 0, -m}},
                    {{-m, 0, 0}, {0, 0, 0}, {0, 0, 0}}};
            double[][] at = {{ox + r, oy, oz}, {ox, oy + r, oz}, {ox, oy, oz + r}};
            java.util.Map<String, String> wrong = new java.util.LinkedHashMap<>();
            for (int s = 0; s < shapes.length; s++) {
                arrange("stellurgytest arrange gravity-field " + dim + " " + cx + " " + cy + " " + cz + " east "
                        + FIELD_HUNDREDTHS + " 5 " + shapes[s]).requireOk();
                act("stellurgytest tile force-tick " + dim + " " + cx + " " + cy + " " + cz + " " + RAMP_UPDATES)
                        .requireOk();
                Reply block = read("stellurgytest tile gravity-field " + dim + " " + cx + " " + cy + " " + cz);
                requireArranged("the block must stand at its target, set to " + shapes[s] + ": " + block,
                        block.number("currGravity") == FIELD_G && block.number("shape") == s
                                && block.number("reachBlocks") - r >= 2 + block.number("blend"));
                for (int p = 0; p < at.length; p++) {
                    Reply f = read("stellurgytest gravity field-at " + dim + " " + at[p][0] + " " + at[p][1] + " "
                            + at[p][2]).requireOk();
                    double[] got = {f.number("x"), f.number("y"), f.number("z")};
                    for (int k = 0; k < 3; k++) {
                        if (Math.abs(got[k] - expected[s][p][k]) > 1e-9 && !wrong.containsKey(regions[s])) {
                            wrong.put(regions[s], "at " + java.util.Arrays.toString(at[p]) + " the field is "
                                    + java.util.Arrays.toString(got) + ", the clause gives "
                                    + java.util.Arrays.toString(expected[s][p]));
                        }
                    }
                }
            }
            for (String region : regions) {
                assertTrue("INV-MBM-25 " + region + ": the block set to this shape must sustain a field of it — "
                        + wrong.get(region), !wrong.containsKey(region));
            }
        } finally {
            arrange("stellurgytest chunk release").requireOk();
        }
    }

    /** A point of the craft's subspace where the world sees it now. */
    private Vec3 worldOf(int dim, AssembledCraft craft, double x, double y, double z) throws Exception {
        Reply w = read("stellurgytest vs to-world " + dim + " id " + craft.physicsId + " " + x + " " + y + " " + z)
                .requireOk();
        return new Vec3(w.number("worldX"), w.number("worldY"), w.number("worldZ"));
    }

    /** A world point or direction, as the probe reports one. */
    private static final class Vec3 {
        final double x, y, z;

        Vec3(double x, double y, double z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        Vec3 minus(Vec3 o) {
            return new Vec3(x - o.x, y - o.y, z - o.z);
        }

        @Override
        public String toString() {
            return "(" + x + ", " + y + ", " + z + ")";
        }
    }

    /** One read of the two bodies, printed whole in a verdict's message. */
    private static final class Bodies {
        private final EntityState[] states;

        Bodies(EntityState... states) {
            this.states = states;
        }

        EntityState of(int which) {
            return states[which];
        }

        @Override
        public String toString() {
            StringBuilder out = new StringBuilder();
            for (EntityState s : states) {
                out.append(out.length() == 0 ? "[" : "; ").append("x=").append(s.posX()).append(" vx=")
                        .append(s.motionX()).append(" ticks=").append(s.ticksExisted());
            }
            return out.append("]").toString();
        }
    }

    /**
     * The eastward acceleration {@code a} body {@code which} was given per update across the window,
     * recovered through vanilla's law for a living body standing on a floor: each update the push is added,
     * the body moves by the sum, and the sum is damped by d. Over k updates from an unknown v0 that gives
     * two equations in the window's two CHANGES —
     * <pre>
     *   Δx = v0·G + a·H,   G = Σ_{i<k} dⁱ,   H = Σ_{i<k} (1 + d·(1 − dⁱ)/(1 − d))
     *   Δv = v0·(dᵏ − 1) + a·S,   S = d·(1 − dᵏ)/(1 − d)
     * </pre>
     * — solved for a, so no single read of the window is ever taken.
     */
    private static double accelerationGiven(Window<Bodies> window, int which, int k) {
        double d = FLOOR_DAMPING;
        double g = 0, h = 0;
        for (int i = 0; i < k; i++) {
            g += Math.pow(d, i);
            h += 1 + d * (1 - Math.pow(d, i)) / (1 - d);
        }
        double c = Math.pow(d, k) - 1;
        double s = d * (1 - Math.pow(d, k)) / (1 - d);
        double dx = window.change(r -> r.of(which).posX());
        double dv = window.change(r -> r.of(which).motionX());
        return (g * dv - c * dx) / (g * s - c * h);
    }
}
