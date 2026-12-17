package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import net.minecraft.util.math.BlockPos;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.Test;
import org.valkyrienskies.mod.common.ships.ship_transform.ShipTransform;
import org.valkyrienskies.mod.common.util.ShipAwareDistance;

import java.util.Random;
import java.util.function.Function;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * INV-VSK-20: an entity's squared distance to a point or a block keeps vanilla's meaning, and a point a
 * loaded ship manages is also measured where the ship has it, the nearer counting.
 *
 * <p>Swept over generated cases in four regions, each counted from the distances the subject was asked
 * about: near by its own address (no ship); far with no ship; far with a ship that places it nearer;
 * far with a ship that places it farther. The expected answer is computed from the case's declared
 * geometry — the point the ship was built to place, never the subject's transform — so a defect in the
 * transform cannot cancel out.</p>
 *
 * <p>Not seen here: which ship production looks up for a block (the mixin's lookup in the world), and
 * which pose of it (this tick's).</p>
 */
public class ShipAwareDistanceTest {

    /** A constant: the seed, so a red reproduces bit for bit. */
    private static final long SEED = 0x5A1D15L;

    /** A constant: cases per sweep — four regions, each drawn with probability 1/4. */
    private static final int CASES = 2000;

    /**
     * A constant: the least count of each region. Its expectation is CASES/4 = 500 with a standard
     * deviation near 19, so 300 fails only on a broken generator.
     */
    private static final int MIN_PER_REGION = 300;

    /** A constant: the contract's 8 blocks — inside it the ship need not be asked. */
    private static final double NEAR_BLOCKS = 8.0D;

    /**
     * A constant: the error tolerated in a squared distance, in blocks squared. A shipyard coordinate is
     * near 2^25, where a double carries about 7e-9 of a block; a few matrix products leave an error well
     * under 1e-6 of a block squared, which no caller comparing against a squared reach can notice.
     */
    private static final double TOLERANCE_SQ = 1e-6D;

    /** A constant: where the shipyard is, far past every world position (INV-VSK-07). */
    private static final double SHIPYARD = 19_200_000.0D;

    private enum Region { NEAR, FAR_NO_SHIP, FAR_SHIP_NEARER, FAR_SHIP_FARTHER }

    /** One generated question: where the entity stands, what it asks about, and what a ship does with it. */
    private static final class Case {
        Region region;
        Vector3d entity;
        Vector3d point;
        BlockPos managed;
        ShipTransform ship;
        Vector3d placed;

        double expected(Vector3d measuredTo) {
            double plain = entity.distanceSquared(measuredTo);
            if (ship == null) {
                return plain;
            }
            return Math.min(plain, entity.distanceSquared(placed));
        }

        @Override
        public String toString() {
            return region + " entity=" + entity + " point=" + point + " managed=" + managed
                    + " placedByShip=" + placed;
        }
    }

    @RedWitness(member = "ShipAwareDistance#toPoint",
            at = "return Math.min(plain, toShipPlaced(ex, ey, ez, x, y, z, placement.apply(new BlockPos(x, y, z))));",
            replacedBy = "return plain;",
            fails = "INV-VSK-20",
            on = "2026-10-29")
    @Pins({"INV-VSK-20", "INV-VSK-50"})
    @Test
    public void aDistanceToAPointIsVanillasOrTheNearerOneAShipGivesIt() {
        Random random = new Random(SEED);
        int[] visited = new int[Region.values().length];
        for (int i = 0; i < CASES; i++) {
            Case c = draw(random, false);
            Vector3d at = c.point;
            double answer = ShipAwareDistance.toPoint(c.entity.x, c.entity.y, c.entity.z,
                    at.x, at.y, at.z, placementOf(c));
            verify(c, c.expected(at), answer);
            visited[c.region.ordinal()]++;
        }
        requireEveryRegion(visited);
    }

    @RedWitness(member = "ShipAwareDistance#toBlock",
            at = "double plain = squared(ex - pos.getX(), ey - pos.getY(), ez - pos.getZ());",
            replacedBy = "double plain = Math.sqrt(squared(ex - pos.getX(), ey - pos.getY(), ez - pos.getZ()));",
            fails = "INV-VSK-20",
            on = "2026-10-29")
    @Pins({"INV-VSK-20", "INV-VSK-50"})
    @Test
    public void aDistanceToABlockIsVanillasOrTheNearerOneAShipGivesIt() {
        Random random = new Random(SEED + 1);
        int[] visited = new int[Region.values().length];
        for (int i = 0; i < CASES; i++) {
            Case c = draw(random, true);
            double answer = ShipAwareDistance.toBlock(c.entity.x, c.entity.y, c.entity.z, c.managed,
                    placementOf(c));
            Vector3d corner = new Vector3d(c.managed.getX(), c.managed.getY(), c.managed.getZ());
            verify(c, c.expected(corner), answer);
            visited[c.region.ordinal()]++;
        }
        requireEveryRegion(visited);
    }

    /** The law, at one case: the answer is the expected squared distance, never vanilla's linear one. */
    private static void verify(Case c, double expected, double answer) {
        assertEquals("INV-VSK-20: the squared distance must be vanilla's, or the nearer one a ship"
                + " managing the point gives it — " + c, expected, answer, TOLERANCE_SQ);
    }

    private static void requireEveryRegion(int[] visited) {
        for (Region region : Region.values()) {
            assertTrue("arrangement: the sweep must visit " + region + " at least " + MIN_PER_REGION
                    + " times, visited " + visited[region.ordinal()], visited[region.ordinal()] >= MIN_PER_REGION);
        }
    }

    /** The lookup production is handed: the case's ship, for the one block it manages, and nothing else. */
    private static Function<BlockPos, ShipTransform> placementOf(Case c) {
        return pos -> pos.equals(c.managed) ? c.ship : null;
    }

    /**
     * One case of a region drawn at random. For a block, the entity's distance is set from the block's
     * minimum corner (vanilla's measure) and the ship places the block's centre; for a point, both are
     * the point itself.
     */
    private static Case draw(Random random, boolean block) {
        Case c = new Case();
        c.region = Region.values()[random.nextInt(Region.values().length)];
        boolean inShipyard = c.region == Region.FAR_SHIP_NEARER || c.region == Region.FAR_SHIP_FARTHER;
        Vector3d base = inShipyard
                ? new Vector3d(SHIPYARD + random.nextDouble() * 4096, 16 + random.nextDouble() * 200,
                SHIPYARD + random.nextDouble() * 4096)
                : new Vector3d((random.nextDouble() - 0.5) * 6000, random.nextDouble() * 255,
                (random.nextDouble() - 0.5) * 6000);
        c.managed = new BlockPos(base.x, base.y, base.z);
        c.point = block ? new Vector3d(c.managed.getX(), c.managed.getY(), c.managed.getZ()) : base;
        Vector3d placedFrom = block
                ? new Vector3d(c.managed.getX() + 0.5, c.managed.getY() + 0.5, c.managed.getZ() + 0.5)
                : base;

        switch (c.region) {
            case NEAR:
                c.entity = offset(random, c.point, random.nextDouble() * (NEAR_BLOCKS - 0.01));
                break;
            case FAR_NO_SHIP:
                c.entity = offset(random, c.point, NEAR_BLOCKS + 0.01 + random.nextDouble() * 200);
                break;
            case FAR_SHIP_NEARER:
                c.entity = new Vector3d((random.nextDouble() - 0.5) * 6000, random.nextDouble() * 255,
                        (random.nextDouble() - 0.5) * 6000);
                c.placed = offset(random, c.entity, random.nextDouble() * 20);
                c.ship = shipPlacing(random, placedFrom, c.placed);
                break;
            case FAR_SHIP_FARTHER:
                c.entity = offset(random, c.point, NEAR_BLOCKS + 0.01 + random.nextDouble() * 40);
                c.placed = new Vector3d((random.nextDouble() - 0.5) * 6000, random.nextDouble() * 255,
                        (random.nextDouble() - 0.5) * 6000);
                c.ship = shipPlacing(random, placedFrom, c.placed);
                break;
            default:
                throw new IllegalStateException(c.region.toString());
        }
        return c;
    }

    /**
     * A ship, at a random attitude about a random centre of mass, posed so that it places the subspace
     * point {@code from} at the world point {@code to}: its position is {@code to − q·(from − centre)}.
     */
    private static ShipTransform shipPlacing(Random random, Vector3d from, Vector3d to) {
        Quaterniond attitude = new Quaterniond().rotateXYZ(random.nextDouble() * 2 * Math.PI,
                random.nextDouble() * 2 * Math.PI, random.nextDouble() * 2 * Math.PI);
        Vector3d centre = offset(random, from, random.nextDouble() * 30);
        Vector3d arm = attitude.transform(new Vector3d(from).sub(centre));
        return new ShipTransform(new Vector3d(to).sub(arm), attitude, centre);
    }

    /** A point {@code distance} from {@code from} in a random direction. */
    private static Vector3d offset(Random random, Vector3d from, double distance) {
        Vector3d direction = new Vector3d(random.nextGaussian(), random.nextGaussian(), random.nextGaussian());
        if (direction.lengthSquared() == 0) {
            direction.set(1, 0, 0);
        }
        return direction.normalize().mul(distance).add(from);
    }
}
