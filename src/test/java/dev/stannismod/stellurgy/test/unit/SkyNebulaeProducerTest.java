package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.network.PacketSystemBodiesSync.RenderNebula;
import dev.stannismod.stellurgy.space.GalacticCoord;
import dev.stannismod.stellurgy.space.SkyNebulaeProducer;
import dev.stannismod.stellurgy.universe.*;
import org.junit.Test;

import java.util.*;

import static org.junit.Assert.*;

/**
 * What the sky is told about the clouds around a cell.
 *
 * <p>These pin the promises a viewer can check: a cloud lies in the direction it really lies in, it
 * LOOKS bigger from closer, a viewer inside one has it all around him, a cloud too small to be a
 * landmark is left out rather than drawn as a speck, and a generator with no clusters produces an
 * empty sky rather than a fabricated one. They do not pin the reach, the filter threshold or the cap
 * — those are render tunables and moving them must not turn a test red.</p>
 */
public class SkyNebulaeProducerTest {

    @dev.stannismod.stellurgy.test.contract.Pins("CON-C14-19")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "SkyNebulaeProducer#renderOf",
            at = "nx = dx / distance;", replacedBy = "nx = -dx / distance;",
            fails = "cloud geometry preserves direction angular extent appearance and thickness", on = "2026-12-07")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "SkyNebulaeProducer#renderOf",
            at = "Math.asin(nebula.radiusLy() / distance)", replacedBy = "Math.atan(nebula.radiusLy() / distance)",
            fails = "cloud geometry preserves direction angular extent appearance and thickness", on = "2026-12-07")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "SkyNebulaeProducer#renderOf",
            at = "angularRadius = Math.PI / 2d;", replacedBy = "angularRadius = Math.PI / 4d;",
            fails = "cloud geometry preserves direction angular extent appearance and thickness", on = "2026-12-07")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "SkyNebulaeProducer#renderOf",
            at = "angularRadius < MIN_ANGULAR_RADIUS", replacedBy = "angularRadius < MIN_ANGULAR_RADIUS / 2D",
            fails = "cloud geometry preserves direction angular extent appearance and thickness", on = "2026-12-07")
    @Test
    public void cloudGeometryCoversEveryOctantTheLodBoundaryAndTheInsideLimit() {
        Random random = new Random(629L);
        boolean correct = true;
        int octants = 0, inside = 0, filtered = 0, visible = 0;
        double threshold = SkyNebulaeProducer.MIN_ANGULAR_RADIUS;
        // Straddle LOD by less than one float quantum, the precision carried by RenderNebula.
        double epsilon = Math.ulp((float) threshold) / 4D;
        double[] angles = {threshold / 2D, threshold - epsilon, threshold + epsilon, threshold * 2D, Math.PI / 6D};
        for (int i = 0; i < 256; i++) {
            double dx = random.nextDouble() * 2D - 1D, dy = random.nextDouble() * 2D - 1D, dz = random.nextDouble() * 2D - 1D;
            octants |= 1 << ((dx >= 0 ? 1 : 0) | (dy >= 0 ? 2 : 0) | (dz >= 0 ? 4 : 0));
            double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
            double distance = Math.max(100D, 1D / threshold);
            dx *= distance / length; dy *= distance / length; dz *= distance / length;
            distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
            double radius = i % 7 == 5 ? distance : i % 7 == 6 ? distance * 2D
                    : distance * Math.sin(angles[i % 7]);
            Nebula.Appearance appearance = Nebula.Appearance.values()[i % Nebula.Appearance.values().length];
            double density = random.nextDouble();
            Nebula cloud = new Nebula(null, appearance, dx, dy, dz, radius, density, UniverseLawsV0.INSTANCE);
            double angle = radius >= distance ? Math.PI / 2D : Math.asin(radius / distance);
            RenderNebula actual = SkyNebulaeProducer.renderOf(cloud, 0D, 0D, 0D);
            if (angle < threshold) {
                filtered++;
                correct &= actual == null;
            } else {
                visible++;
                if (radius >= distance) inside++;
                // Eight ulps cover the double-to-float projection and the normalized vector's rounding.
                double tolerance = 8D * Math.ulp(1F);
                correct &= actual != null && Math.abs(actual.dirX - dx / distance) < tolerance
                        && Math.abs(actual.dirY - dy / distance) < tolerance && Math.abs(actual.dirZ - dz / distance) < tolerance
                        && Math.abs(actual.angularRadius - angle) < 8D * Math.ulp((float) angle)
                        && actual.appearanceOrdinal == appearance.ordinal() && actual.opacity == (float) density;
            }
        }
        RenderNebula centre = SkyNebulaeProducer.renderOf(cloudAt(0D, 0D, 0D, 1D), 0D, 0D, 0D);
        correct &= centre != null && Float.isFinite(centre.dirX) && Float.isFinite(centre.dirY) && Float.isFinite(centre.dirZ)
                && Math.abs(centre.dirX * centre.dirX + centre.dirY * centre.dirY + centre.dirZ * centre.dirZ - 1F) < 8F * Math.ulp(1F)
                && centre.angularRadius == (float) (Math.PI / 2D);
        if (octants != 255 || inside == 0 || visible == 0 || filtered == 0)
            throw new IllegalStateException("The geometry fixture did not reach its declared regions");
        System.out.println("CLOUD geometry octants=" + octants + " inside=" + inside + " visible=" + visible + " filtered=" + filtered);
        assertTrue("cloud geometry preserves direction angular extent appearance and thickness", correct);
    }

    @dev.stannismod.stellurgy.test.contract.Pins("CON-C14-19")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "SkyNebulaeProducer#around",
            at = "Float.compare(b.angularRadius, a.angularRadius)", replacedBy = "Float.compare(a.angularRadius, b.angularRadius)",
            fails = "the cap keeps the largest visible landmarks in descending order", on = "2026-12-07")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "SkyNebulaeProducer#around",
            at = "return out.size() <= MAX_PER_CELL ? out : new ArrayList<>(out.subList(0, MAX_PER_CELL));",
            replacedBy = "return out;", fails = "the cap keeps the largest visible landmarks in descending order", on = "2026-12-07")
    @Test
    public void theCapKeepsTheLargestCloudsIndependentOfGeneratorOrder() {
        List<Nebula> clouds = new ArrayList<>();
        List<Float> expected = new ArrayList<>();
        for (int i = 1; i <= SkyNebulaeProducer.MAX_PER_CELL + 6; i++) {
            double angle = SkyNebulaeProducer.MIN_ANGULAR_RADIUS
                    + (Math.PI / 2D - SkyNebulaeProducer.MIN_ANGULAR_RADIUS) * i / (SkyNebulaeProducer.MAX_PER_CELL + 7D);
            clouds.add(cloudAt(0D, 0D, 100D, 100D * Math.sin(angle)));
            expected.add((float) angle);
        }
        Collections.sort(expected, Collections.reverseOrder());
        expected = new ArrayList<>(expected.subList(0, SkyNebulaeProducer.MAX_PER_CELL));
        boolean correct = true;
        for (int seed = 0; seed < 16; seed++) {
            Collections.shuffle(clouds, new Random(seed));
            List<RenderNebula> actual = SkyNebulaeProducer.around(generatorOf(clouds), seed, GalacticCoord.ORIGIN);
            correct &= actual.size() == expected.size();
            for (int i = 0; i < Math.min(actual.size(), expected.size()); i++)
                correct &= Math.abs(actual.get(i).angularRadius - expected.get(i)) <= 8F * Math.ulp(expected.get(i));
        }
        assertTrue("the cap keeps the largest visible landmarks in descending order", correct);
    }

    @dev.stannismod.stellurgy.test.contract.Pins("CON-C14-19")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "SkyNebulaeProducer#around",
            at = "GalacticCoord c = cell.cellCentre();", replacedBy = "GalacticCoord c = GalacticCoord.ORIGIN;",
            fails = "cloud bearings use the occupied cell and are invariant under motion within it", on = "2026-12-07")
    @Test
    public void cloudBearingsBelongToTheCellRatherThanTheShipsLocalPosition() {
        long sx = UniverseScale.cellsAt(200D), sy = UniverseScale.cellsAt(-100D), sz = UniverseScale.cellsAt(300D);
        IUniverseLaws laws = UniverseLawsV0.INSTANCE;
        double length = Math.sqrt(100D * 100D + 200D * 200D + 300D * 300D);
        Nebula cloud = cloudAt(laws.lightYearsForCells(sx) + 100D, laws.lightYearsForCells(sy) + 200D,
                laws.lightYearsForCells(sz) - 300D, length * Math.sin((SkyNebulaeProducer.MIN_ANGULAR_RADIUS + Math.PI / 2D) / 2D));
        boolean correct = true;
        for (long local : new long[]{-GalacticCoord.HALF_CELL, -1L, 0L, 1L, GalacticCoord.HALF_CELL - 1L}) {
            List<RenderNebula> actual = SkyNebulaeProducer.around(generatorOf(Collections.singletonList(cloud)), 629L,
                    GalacticCoord.ofSectorLocal(sx, sy, sz, local, local, local));
            correct &= actual.size() == 1;
            if (!actual.isEmpty()) {
                RenderNebula drawn = actual.get(0);
                correct &= Math.abs(drawn.dirX - 100D / length) <= 8D * Math.ulp(1F)
                        && Math.abs(drawn.dirY - 200D / length) <= 8D * Math.ulp(1F)
                        && Math.abs(drawn.dirZ + 300D / length) <= 8D * Math.ulp(1F);
            }
        }
        assertTrue("cloud bearings use the occupied cell and are invariant under motion within it", correct);
    }

    /** A cloud seated at a stated point, with a stated size. The cluster behind it is not read here. */
    private static Nebula cloudAt(double xLy, double yLy, double zLy, double radiusLy) {
        return new Nebula(null, Nebula.Appearance.EMISSION, xLy, yLy, zLy, radiusLy, 0.8d, UniverseLawsV0.INSTANCE);
    }

    /** A generator that answers with exactly these clouds, whatever is asked. */
    private static IGalaxyGenerator generatorOf(final List<Nebula> clouds) {
        return new IGalaxyGenerator() {
            @Override
            public Optional<PlanetarySystem> systemAt(long seed, GalacticCoord coord) {
                return Optional.empty();
            }

            @Override
            public Map<GalacticCoord, PlanetarySystem> systemsInRegion(long seed, GalacticCoord min,
                                                                  GalacticCoord max) {
                return Collections.emptyMap();
            }

            @Override
            public List<Nebula> nebulaeAround(long seed, GalacticCoord cell, double radiusLy) {
                return new ArrayList<>(clouds);
            }
        };
    }

    /** The cell whose centre sits {@code ly} light years out along +X. */
    private static GalacticCoord cellAtLightYears(double ly) {
        return GalacticCoord.ofSectorLocal(UniverseScale.cellsAt(ly), 0L, 0L, 0L, 0L, 0L);
    }

    @Test
    public void aCloudLiesInTheDirectionItReallyLies() {
        // The one thing a landmark has to get right: look that way and it is there.
        List<RenderNebula> sky = SkyNebulaeProducer.around(
                generatorOf(Arrays.asList(cloudAt(0d, 0d, 200d, 40d))), 1L, GalacticCoord.ORIGIN);

        assertEquals("the one cloud in reach must be in the sky", 1, sky.size());
        RenderNebula drawn = sky.get(0);
        assertEquals("a cloud straight along +Z must be drawn straight along +Z", 1.0F, drawn.dirZ, 1.0E-4F);
        assertEquals(0.0F, drawn.dirX, 1.0E-4F);
        assertEquals(0.0F, drawn.dirY, 1.0E-4F);
    }

    @Test
    public void aCloudLooksBiggerFromCloser() {
        // What makes it a landmark rather than a decal: it opens as you close on it, so a pilot can
        // tell whether he is approaching one.
        // The cloud sits along +X because that is the axis the observer moves along; put it anywhere
        // else and stepping "closer" walks past it, which is what the first version of this did.
        List<Nebula> one = Arrays.asList(cloudAt(400d, 0d, 0d, 50d));
        float far = SkyNebulaeProducer.around(generatorOf(one), 1L, GalacticCoord.ORIGIN)
                .get(0).angularRadius;
        float near = SkyNebulaeProducer.around(generatorOf(one), 1L, cellAtLightYears(200d))
                .get(0).angularRadius;

        assertTrue("a cloud must subtend more from closer: far=" + far + " near=" + near, near > far);
    }

    @Test
    public void insideACloudItIsAllAroundYou() {
        // The honest limit rather than an overflow: at zero distance the half-angle would diverge if
        // it were computed on a plane, and a ship that flew into a cloud would see a NaN-sized hole.
        RenderNebula inside = SkyNebulaeProducer.renderOf(cloudAt(0d, 0d, 10d, 100d), 0d, 0d, 0d);

        assertNotNull("a viewer inside a cloud still has a sky", inside);
        assertEquals("and the cloud fills half of it", (float) (Math.PI / 2d), inside.angularRadius,
                1.0E-4F);
    }

    @Test
    public void aCloudTooSmallToBeALandmarkIsNotDrawn() {
        // The LOD rule, stated as the thing it protects: a few pixels of haze is not a landmark, and
        // drawing it costs a fan for something nobody can navigate by.
        double farAway = 100_000d;
        assertNull("a distant speck must be left out",
                SkyNebulaeProducer.renderOf(cloudAt(0d, 0d, farAway, 1d), 0d, 0d, 0d));
        assertNotNull("while the same cloud near enough to see must not be",
                SkyNebulaeProducer.renderOf(cloudAt(0d, 0d, 50d, 1d), 0d, 0d, 0d));
    }

    @dev.stannismod.stellurgy.test.contract.Pins("CON-C14-19")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "SkyNebulaeProducer#around",
            at = "if (found == null || found.isEmpty()) { return Collections.emptyList(); }",
            replacedBy = "if (found == null || found.isEmpty()) { return Collections.singletonList(new RenderNebula(0F, 1F, 0F, 0.2F, 0, 0.5F)); }",
            fails = "void must yield no clouds", on = "2026-12-07")
    @Test
    public void aGeneratorWithNoCloudsGivesAnEmptySkyAndNotAFabricatedOne() {
        // The negative case the whole feed has to keep: a universe with no clusters has no gas, and
        // an empty sky must stay empty rather than acquire a default cloud.
        assertTrue("void must yield no clouds",
                SkyNebulaeProducer.around(generatorOf(Collections.singletonList(cloudAt(0D, 0D, 100D,
                        100D * Math.sin(2D * SkyNebulaeProducer.MIN_ANGULAR_RADIUS)))), 1L, GalacticCoord.ORIGIN).size() == 1
                && SkyNebulaeProducer.around(generatorOf(Collections.<Nebula>emptyList()), 1L,
                        GalacticCoord.ORIGIN).isEmpty() &&
                SkyNebulaeProducer.around(null, 1L, GalacticCoord.ORIGIN).isEmpty());
    }

    @Test
    public void theSkyIsOrderedLargestFirstSoTheCapDropsTheLeastVisible() {
        // The cap is a bound on work, and a bound on work must never decide WHICH landmark survives
        // by accident of enumeration order.
        List<Nebula> many = new ArrayList<>();
        for (int i = 1; i <= SkyNebulaeProducer.MAX_PER_CELL + 6; i++) {
            many.add(cloudAt(0d, 0d, 100d * i, 30d * i * 0.5d));
        }
        List<RenderNebula> sky = SkyNebulaeProducer.around(generatorOf(many), 1L, GalacticCoord.ORIGIN);

        assertTrue("the sky must be capped: " + sky.size(), sky.size() <= SkyNebulaeProducer.MAX_PER_CELL);
        for (int i = 1; i < sky.size(); i++) {
            assertTrue("clouds must be ordered largest first",
                    sky.get(i - 1).angularRadius >= sky.get(i).angularRadius);
        }
    }

    @Test
    public void whatIsSeatedAndWhatIsDrawnAreSeparatelyReadable() {
        // So a reader can tell a working LOD filter from a missing cloud — the distinction the probe
        // reply reports and a test would otherwise have to guess at.
        List<Nebula> mixed = Arrays.asList(cloudAt(0d, 0d, 200d, 40d), cloudAt(0d, 0d, 200_000d, 1d));
        IGalaxyGenerator gen = generatorOf(mixed);

        assertEquals("both are out there", 2, SkyNebulaeProducer.countAround(gen, 1L, GalacticCoord.ORIGIN));
        assertEquals("only one is worth drawing", 1,
                SkyNebulaeProducer.around(gen, 1L, GalacticCoord.ORIGIN).size());
    }
}
