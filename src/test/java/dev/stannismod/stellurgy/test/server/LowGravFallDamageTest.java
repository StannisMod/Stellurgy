package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.client.GameDirSeed;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * {@code PlanetEventHandler.fallEvent} fall-distance scaling — server tier.
 * Relabeled down the pyramid from the old client-harness
 * {@code LowGravFallDamageE2ETest} the contract
 * (LivingFallEvent.distance × gravity multiplier on IPlanetaryProvider dims,
 * untouched elsewhere) is server-authoritative event-handler logic, and the
 * old client test drove it exclusively through the {@code try-fall} probe
 * anyway. Player supply: {@code ensure-fake}.
 *
 * <p>One server for the class, over the galaxy {@link Galaxy} declares; the fall-distance scenarios only
 * station the fake player and read one posted event. The class also holds what else the low-gravity world
 * decides about falling: how fast non-living entities fall in it (the gravity hook on the entity classes
 * that skip {@code Entity#onUpdate}).</p>
 */
public class LowGravFallDamageTest extends AbstractSharedServerTest {

    private static final int DIM_LOW_GRAV = 9701;
    private static final String IS_PLANETARY = "isPlanetaryProvider";
    private static final String INPUT_DIST = "inputDistance";
    private static final String RESULT_DIST = "resultDistance";
    private static final String GRAVITY = "gravityMultiplier";

    @Override
    protected void seedGameDirectory(GameDirSeed seed) {
        new Galaxy().seed(seed);
    }

    /** One low-gravity planet at gravity multiplier 17 (0.17 g). */
    public static final class Galaxy implements WorldSeed {
        @Override
        public void seed(GameDirSeed seed) {
            seed.planetDefs("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                    + "<galaxy>\n"
                    + "    <star name=\"Sol\" temp=\"100\" x=\"0\" y=\"0\" size=\"1.0\" "
                    + "          isBlackHole=\"false\" diskAngle=\"70\" "
                    + "          numPlanets=\"1\" numGasGiants=\"0\">\n"
                    + "        <planet name=\"LowGravPlanet\" DIMID=\"" + DIM_LOW_GRAV + "\">\n"
                    + "            <mass>1.0</mass>\n"
                    + "            <radius>1.0</radius>\n"
                    + "            <isKnown>true</isKnown>\n"
                    + "            <fogColor>0.5,0.5,0.5</fogColor>\n"
                    + "            <skyColor>0.4,0.6,0.9</skyColor>\n"
                    + "            <gravitationalMultiplier>17</gravitationalMultiplier>\n"
                    + "            <orbitalDistance>" + dev.stannismod.stellurgy.util.AstronomicalBodyHelper.DISTANCE_UNITS_PER_AU + "</orbitalDistance>\n"
                    + "            <orbitalTheta>0</orbitalTheta>\n"
                    + "            <orbitalPhi>0</orbitalPhi>\n"
                    + "            <retrograde>false</retrograde>\n"
                    + "            <averageTemperature>250</averageTemperature>\n"
                    + "            <rotationalPeriod>24000</rotationalPeriod>\n"
                    + "            <atmosphereDensity>100</atmosphereDensity>\n"
                    + "            <generateCraters>false</generateCraters>\n"
                    + "            <generateCaves>true</generateCaves>\n"
                    + "            <generateVolcanos>false</generateVolcanos>\n"
                    + "        </planet>\n"
                    + "    </star>\n"
                    + "</galaxy>\n", LowGravFallDamageTest.class);
        }
    }

    /**
     * Stations the fake player in {@code dim}. Nothing is waited for after it: {@code ensure-fake}
     * initialises the dimension and moves the player into it on the server thread before it
     * replies, and {@code try-fall} posts its event synchronously against that same player — the
     * next command reads the write itself.
     */
    private void stationFake(int dim) throws Exception {
        String fake = act("stellurgytest player ensure-fake " + dim + " 8.5 120 8.5").raw();
        assertTrue("ensure-fake must succeed: " + fake, Reply.of(fake).ok());
    }

    /** Overworld: not an IPlanetaryProvider &rarr; distance untouched. */
    @Test
    public void overworldDoesNotScaleFallDistance() throws Exception {
        stationFake(0);
        String resp = act("stellurgytest player try-fall 20").raw();
        assertEquals("overworld must NOT be an IPlanetaryProvider; " + resp,
                false, boolField(IS_PLANETARY, resp));
        assertEquals("overworld fall distance must be unchanged by the Stellurgy handler; " + resp,
                doubleField(INPUT_DIST, resp), doubleField(RESULT_DIST, resp), 0.001);
    }

    /** Low-grav Stellurgy dim: distance × multiplier (17 &rarr; 0.17). */
    @Test
    public void lowGravDimScalesFallDistanceByGravityMultiplier() throws Exception {
        stationFake(DIM_LOW_GRAV);
        String resp = act("stellurgytest player try-fall 20").raw();
        assertEquals("low-grav Stellurgy dim must report as IPlanetaryProvider; " + resp,
                true, boolField(IS_PLANETARY, resp));
        double input = doubleField(INPUT_DIST, resp);
        double result = doubleField(RESULT_DIST, resp);
        double gravity = doubleField(GRAVITY, resp);
        assertEquals("gravity multiplier must be ~0.17; " + resp, 0.17, gravity, 0.02);
        assertEquals("low-grav Stellurgy dim must scale fall distance by gravity; " + resp,
                input * gravity, result, 0.05);
        assertTrue("scaled distance must be strictly less than input; input=" + input
                + " result=" + result, result < input);
    }

    /**
     * Vanilla's per-tick gravity for a primed TNT, a falling block and a minecart — the same literal in all
     * three {@code onUpdate}s (decompiled source under {@code build/rfg/minecraft-src}). A physical constant
     * of the game these entities live in, not a number of ours.
     */
    private static final double VANILLA_FALL_PER_TICK = 0.03999999910593033D;

    /**
     * A primed TNT, a falling block and a minecart in a low-gravity Stellurgy world fall with that world's
     * gravity: each tick takes the world's multiplier times vanilla's own fall from their motion — INV-MIX-04,
     * the hook woven into the three entity classes that do not call {@code Entity#onUpdate}.
     *
     * <p>How the acceleration is read. Each of the three updates its downward motion as
     * {@code v' = drag × (v − a)} — drag is vanilla's per class (0.98 for TNT and a falling block, a minecart's
     * {@code getDragAir()} 0.95 in the air), {@code a} is what the gravity decision and vanilla together
     * take. So {@code v / drag^t} drops by {@code a · drag^-j} on tick {@code j}, and over a window
     * {@code a = −Δ(v / drag^t) / Δ(Σ_{j<t} drag^-j)}: two functions of ONE read each (motion and the entity's
     * own update count, {@code ticksExisted}, from one {@code entity info}), combined over the two reads of a
     * {@link dev.stannismod.stellurgy.test.Window}. The expected {@code a} is the world's multiplier, read
     * from production ({@code planet info}), times vanilla's fall.</p>
     *
     * <p>Each entity is spawned high in the open air over a chunk held loaded (a ticket, so the world updates
     * its entities with no player in it) and read across 20 of its own updates, inside the TNT's fuse and
     * before anything reaches ground. Regions not visited: a vanilla world (the hook's other branch), an
     * entity aboard a ship (the deck's own gravity), and any entity class other than these three.</p>
     */
    @Pins("INV-MIX-04")
    @RedWitness(member = "MixinEntityGravity#ar$applyGravity",
            at = "GravityHandler.applyGravity((Entity) (Object) this);", replacedBy = "",
            fails = "TNT, a falling block and a minecart fall with the low-gravity world's gravity", on = "2026-10-26")
    @Test
    public void tntAFallingBlockAndAMinecartFallWithTheirWorldsGravity() throws Exception {
        double gravity = Reply.of(read("stellurgytest planet info " + DIM_LOW_GRAV).raw()).number("gravity");
        requireArranged("the low-gravity world must have a gravity below one, or nothing tells it from vanilla: "
                + gravity, gravity > 0 && gravity < 1);
        double expected = gravity * VANILLA_FALL_PER_TICK;
        int y = dev.stannismod.stellurgy.test.FixtureSite.OPEN_AIR_Y;
        arrange("stellurgytest chunk forceload " + DIM_LOW_GRAV + " 0 0").requireOk("the chunk held loaded");
        try {
            arrange("stellurgytest place " + DIM_LOW_GRAV + " 12 " + y + " 8 minecraft:stone")
                    .requireOk("the block a falling block lifts out of the world");
            java.util.Map<String, Double> measured = new java.util.LinkedHashMap<>();
            measured.put("tnt", accelerationOf(spawn("4.5 " + y + " 8.5 minecraft:tnt"), 0.9800000190734863D));
            measured.put("falling_block", accelerationOf(
                    spawn("12.5 " + y + " 8.5 minecraft:falling_block minecraft:stone"), 0.9800000190734863D));
            measured.put("minecart", accelerationOf(spawn("8.5 " + y + " 8.5 minecraft:minecart"),
                    0.94999998807907104D));
            boolean all = true;
            for (double a : measured.values()) {
                // Floating arithmetic over ~20 updates; a vanilla fall would miss by (1 - gravity), a part in one.
                all &= Math.abs(a - expected) <= 1e-6 * expected;
            }
            assertTrue("TNT, a falling block and a minecart fall with the low-gravity world's gravity: expected "
                    + expected + " per tick (gravity " + gravity + "), measured " + measured, all);
        } finally {
            arrange("stellurgytest chunk release " + DIM_LOW_GRAV + " 0 0");
        }
    }

    /** Spawn one entity in the low-gravity world, and its id. */
    private int spawn(String where) throws Exception {
        Reply spawned = arrange("stellurgytest entity spawn " + DIM_LOW_GRAV + " " + where).requireOk("the spawn");
        requireArranged("the entity must be in the world: " + spawned.raw(), spawned.bool("spawned"));
        return spawned.integer("entityId");
    }

    /** What a tick takes from this entity's downward motion, over 20 of its own updates (see the test). */
    @dev.stannismod.stellurgy.test.contract.Wait(shape = dev.stannismod.stellurgy.test.contract.Wait.Shape.WINDOW,
            at = "Window.over(", why = "the acceleration is a change of motion over updates the entity really had"
            + " — a value read twice, judged on both reads; no record names a tick's motion")
    private double accelerationOf(int entity, double drag) throws Exception {
        dev.stannismod.stellurgy.test.Window<Reply> window = dev.stannismod.stellurgy.test.Window.over(
                () -> {
                    Reply info = Reply.of(read("stellurgytest entity info " + DIM_LOW_GRAV + " " + entity).raw());
                    requireArranged("the entity must still be alive and falling: " + info.raw(),
                            info.bool("isAlive") && !info.bool("isDead"));
                    return info;
                },
                client(), dev.stannismod.stellurgy.test.GameTicks.world(DIM_LOW_GRAV),
                n -> dev.stannismod.stellurgy.test.GameTicks.advanceWorld(client(), DIM_LOW_GRAV, n), 20);
        double scaledMotion = window.change(r -> r.number("motionY") / Math.pow(drag, r.integer("ticksExisted")));
        double weight = window.change(r -> (Math.pow(drag, -r.integer("ticksExisted")) - 1) / (1 / drag - 1));
        requireArranged("the entity must have updated during the window: " + window, weight > 0);
        return -scaledMotion / weight;
    }

    private static boolean boolField(String field, String src) {
        Reply reply = Reply.of(src);
        assertTrue("field `" + field + "` not found in: " + src, reply.has(field));
        return reply.bool(field);
    }

    private static double doubleField(String field, String src) {
        double value = Reply.of(src).number(field);
        return value;
    }
}
