package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.space.AbsolutePos;
import dev.stannismod.stellurgy.space.BlockDelta;
import dev.stannismod.stellurgy.space.GalacticCoord;
import dev.stannismod.stellurgy.space.ReferenceFrames;
import dev.stannismod.stellurgy.test.MinecraftBootstrap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.universe.BodyEphemeris;
import dev.stannismod.stellurgy.universe.CellFrame;
import dev.stannismod.stellurgy.universe.ClusteredGalaxyGenerator;
import dev.stannismod.stellurgy.universe.GalaxyGenConfig;
import dev.stannismod.stellurgy.universe.ReportOnce;
import dev.stannismod.stellurgy.universe.SystemBody;
import dev.stannismod.stellurgy.universe.SystemBodyKind;
import dev.stannismod.stellurgy.universe.UniverseRegistry;
import dev.stannismod.stellurgy.util.AstronomicalBodyHelper;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.*;

/**
 * Which body a craft's motion is measured against (C19 FRAME-2/FRAME-3), on real Sol numbers.
 *
 * <p>Pure arithmetic — no world, no dimension properties, no bootstrap. The bodies are built by hand
 * so the masses and separations under test are the real ones and not whatever a fixture generator
 * happened to produce.</p>
 */
public class ReferenceFramesTest {

    /** Earth masses in a solar mass, and Luna's and Earth's bulk — the real values. */
    private static final double SOL_MASS_EARTHS = AstronomicalBodyHelper.EARTH_MASSES_PER_SOLAR_MASS;
    private static final double EARTH_MASS_EARTHS = 1d;
    private static final double LUNA_MASS_EARTHS = 0.0123d;

    /** One AU and Luna's orbit, in chart blocks. */
    private static final double AU_BLOCKS =
            (double) AstronomicalBodyHelper.BLOCKS_PER_DISTANCE_UNIT
                    * AstronomicalBodyHelper.DISTANCE_UNITS_PER_AU;
    private static final double LUNA_ORBIT_BLOCKS =
            (double) AstronomicalBodyHelper.MOON_REFERENCE_UNITS
                    * AstronomicalBodyHelper.BLOCKS_PER_DISTANCE_UNIT;

    /** How far a metre-stated reference value is in chart blocks. */
    private static double kmInBlocks(double km) {
        return km * 1000d / AstronomicalBodyHelper.METRES_PER_CHART_BLOCK;
    }

    /**
     * The Laplace radius this code uses reproduces the published spheres of influence.
     *
     * <p>This test fails if production breaks the contract that <b>a body's sphere of influence is
     * computed from a mass RATIO and an orbital radius</b> (C19 FRAME-3). The reference values are
     * the ones C19 tabulates — Earth 926 000 km, Luna 66 000 km — and they are quoted from outside
     * this codebase, so a formula that drifted to read a radius or a surface gravity would miss them
     * however self-consistent it stayed.</p>
     */
    @RedWitness(verdict = "the orbital radius", member = "ReferenceFrames#orbitalRadiusBlocks",
            at = "return body.absoluteAt(tick).distanceTo(primary.absoluteAt(tick))",
            replacedBy = "return body.absoluteAt(tick).distanceTo(primary.absoluteAt(tick)) / 1000",
            fails = "Earth's sphere of influence, against the published 926 000 km", on = "2026-10-17")
    @RedWitness(verdict = "the Laplace law", member = "ReferenceFrames#soiRadius",
            at = "return orbitalRadius * Math.pow(massEarths / primaryMassEarths, LAPLACE_EXPONENT)",
            replacedBy = "return 10 * orbitalRadius * Math.pow(massEarths / primaryMassEarths, LAPLACE_EXPONENT)",
            fails = "Earth's sphere of influence, against the published 926 000 km", on = "2026-10-17")
    @Test
    public void aSpheresRadiusMatchesThePublishedValueForEarthAndForLuna() {
        SystemBody sol = sol();
        SystemBody earth = earth();
        SystemBody luna = luna();

        double earthSoi = ReferenceFrames.soiRadiusBlocks(earth, sol, 0L);
        double lunaSoi = ReferenceFrames.soiRadiusBlocks(luna, earth, 0L);

        System.out.println("[soi] earth=" + earthSoi + " blocks (" + earthSoi * 250d / 1000d
                + " km), luna=" + lunaSoi + " blocks (" + lunaSoi * 250d / 1000d + " km)");

        assertEquals("Earth's sphere of influence, against the published 926 000 km",
                kmInBlocks(926_000d), earthSoi, kmInBlocks(30_000d));
        assertEquals("Luna's sphere of influence, against the published 66 000 km",
                kmInBlocks(66_000d), lunaSoi, kmInBlocks(3_000d));
    }

    /**
     * A craft close to a moon is in the MOON's frame, not its planet's — the nesting C19 FRAME-2
     * asks for and the defect measured in {@code ParkedCraftKeepsStationTest}.
     */
    @RedWitness(member = "ReferenceFrames#orbitalRadiusBlocks",
            at = "return body.absoluteAt(tick).distanceTo(primary.absoluteAt(tick))",
            replacedBy = "return body.absoluteAt(tick).distanceTo(primary.absoluteAt(tick)) / 1000",
            fails = "a craft 20 000 blocks from Luna is inside Luna's", on = "2026-10-17")
    @Test
    public void aCraftInsideAMoonsSphereIsInTheMoonsFrame() {
        SystemBody earth = earth();
        SystemBody luna = luna();
        List<SystemBody> cell = Arrays.asList(earth, luna);

        // A craft one Luna-radius out from Luna, along the axis it is displaced on.
        AbsolutePos nearLuna = luna.absoluteAt(0L).plus(20_000L, 0L, 0L);
        SystemBody frame = ReferenceFrames.frameOf(nearLuna, cell, earth, 0L);

        assertNotNull(frame);
        assertSame("a craft 20 000 blocks from Luna is inside Luna's 264 000-block sphere and must "
                + "be in its frame, not in Earth's", luna, frame);
    }

    /**
     * A craft far from every moon falls back to the planet, which is the right answer and not a fallback.
     */
    @RedWitness(member = "ReferenceFrames#soiRadius",
            at = "return orbitalRadius * Math.pow(massEarths / primaryMassEarths, LAPLACE_EXPONENT)",
            replacedBy = "return 10 * orbitalRadius * Math.pow(massEarths / primaryMassEarths, LAPLACE_EXPONENT)",
            fails = "a craft beside Earth and far from Luna is in Earth's frame", on = "2026-10-17")
    @Test
    public void aCraftOutsideEveryMoonsSphereIsInThePlanetsFrame() {
        SystemBody earth = earth();
        SystemBody luna = luna();
        List<SystemBody> cell = Arrays.asList(earth, luna);

        AbsolutePos nearEarth = earth.absoluteAt(0L).plus(30_000L, 0L, 0L);
        assertSame("a craft beside Earth and far from Luna is in Earth's frame",
                earth, ReferenceFrames.frameOf(nearEarth, cell, earth, 0L));
    }

    /**
     * NEITHER a planet NOR a moon moves inside its own cell — and for a moon that is the fix, not a
     * loss of information.
     *
     * <p>The two used to be the halves of the measured defect: zero for a planet, the moon's orbital
     * speed for a moon, and that speed was the number a craft had to MATCH to hold station beside
     * it. It could not match it — the game's Luna moves 14.75 blocks per tick and the physics
     * substrate freezes a ship above 11.18 — so the answer was to move the CELL instead, which is
     * what a moon owning its own cell does. A body that sits at its own frame's origin has nothing
     * to match, and the speed a craft would have needed is nobody's problem.</p>
     *
     * <p>What still moves is read off the FRAME, and this pins that too: the moon's cell goes round
     * its planet at the moon's own orbital speed — the same number, now describing the cell rather
     * than the body inside it.</p>
     */
    @RedWitness(member = "BodyEphemeris#velocityBlocksPerTickAt",
            at = "double inPlane = distUnits * Math.cos(Math.toRadians(phiDegrees)) * unitBlocks",
            replacedBy = "double inPlane = distUnits * Math.cos(Math.toRadians(phiDegrees)) * unitBlocks / 2",
            fails = "a moon's CELL travels at the moon's orbital speed about its parent", on = "2026-10-17")
    @Test
    public void neitherAPlanetNorAMoonMovesInsideItsOwnCellWhileTheMoonsCellCarriesTheOrbit() {
        SystemBody earth = earth();
        SystemBody luna = luna();
        long quarterPeriod = (long) (LUNA_PERIOD_TICKS / 4d);

        assertTrue("a planet does not move inside its own cell",
                earth.inCellOffsetAt(0L).isZero() && earth.inCellOffsetAt(quarterPeriod).isZero());
        assertTrue("and neither does a moon, because its cell rides it",
                luna.inCellOffsetAt(0L).isZero() && luna.inCellOffsetAt(quarterPeriod).isZero());

        double[] cellV = luna.frame().law().velocityBlocksPerTickAt(0L);
        double moonSpeed = Math.sqrt(cellV[0] * cellV[0] + cellV[1] * cellV[1] + cellV[2] * cellV[2]);

        System.out.println("[frame-velocity] moon cell=" + Arrays.toString(cellV)
                + " speed=" + moonSpeed);

        // The expected speed is the orbit's own: circumference over period, both of which the
        // ephemeris states. Computed rather than quoted, so the bar cannot drift away from the
        // fixture it is judging.
        //
        // The bar is a TENTH of a per cent, and it is tight on purpose: this rate used to be taken
        // by differencing two of the ephemeris's positions, which are rounded to whole blocks, and
        // that returned exactly 15.0 against a true 14.7344. A one-per-cent bar would have passed
        // that reading — the quantisation is only 1.8 % at Luna's speed — while the same half-block
        // step is the entire quantity for a body moving a fraction of a block per tick.
        double expected = 2d * Math.PI * LUNA_ORBIT_BLOCKS / LUNA_PERIOD_TICKS;
        assertEquals("a moon's CELL travels at the moon's orbital speed about its parent",
                expected, moonSpeed, expected * 0.001d);
    }

    // ---- C19 FRAME-3: what a sphere of influence is a function OF -----------------------------

    /** How many generated (mass, primary mass, distance, radius) cases the FRAME-3 law is checked on. */
    private static final int FRAME3_CASES = 400;

    /** The FRAME-3 draw's seed: fixed, so a red reproduces bit for bit. */
    private static final long FRAME3_SEED = 0x5011L;

    /**
     * The relative error two evaluations of ONE sphere may differ by and still be one value: a ratio of
     * two products and a power, each correctly rounded, so a handful of ulps (about 1e-15). 1e-12 leaves
     * three orders of margin; the largest disagreement it hides on the largest sphere drawn here
     * (1.5e7 blocks) is 1.5e-5 of a block.
     */
    private static final double SAME_SPHERE = 1e-12d;

    /** Floor on how many realised cases each of the four regions must contribute: a third of the
     * ~120 a region receives when the draw lands where it aims, so a defect confined to one region
     * cannot hide in a handful of cases. Count in realised frame-2 cases. Source: the arrangement
     * note above (PAIRS * POSITIONS_PER_PAIR / 4 / 3). */
    private static final int MIN_VISITS_PER_REGION = 40;

    /**
     * C19 FRAME-3 as a LAW over generated bodies: a sphere of influence is a function of the MASS RATIO
     * and the ORBITAL RADIUS, and of nothing else — never of the body's own radius, never of its surface
     * gravity — and a body with no bulk has none.
     *
     * <p>Stated so that both radii the clause admits (Laplace and Hill) satisfy it, because the choice
     * between them is a tuning decision: each is {@code a·f(m/M)} with {@code f} increasing. So the
     * verdicts are relations between production's own answers for related bodies, never a value
     * re-computed by a formula in this test:</p>
     * <ul>
     *   <li><b>ratio</b> — scaling both masses by one factor leaves the sphere unchanged;</li>
     *   <li><b>radius</b> — the body's own radius changes nothing;</li>
     *   <li><b>gravity</b> — two bodies of EQUAL surface gravity ({@code m/R²}) but different mass have
     *   different spheres, the heavier the larger;</li>
     *   <li><b>distance</b> — twice as far out is twice the sphere;</li>
     *   <li><b>no bulk</b> — a body whose mass is not stated has no sphere;</li>
     *   <li><b>liveness</b> — every body with bulk that is lighter than its primary HAS a sphere. The
     *   five relations above all hold for a law that answers zero everywhere.</li>
     * </ul>
     *
     * <p>Built through production's own body factories ({@code SystemBody.fixedAt}, {@code withBulk}),
     * the subject entered at {@code ReferenceFrames.soiRadiusBlocks} — the call the zone lattice and the
     * crossing make. Visits masses over nine decades and distances over three; every case is one where
     * each relation's term is non-zero (the masses differ, the radii differ, the distance doubles).</p>
     */
    @Pins("FRAME-3")
    @RedWitness(verdict = "ratio", member = "ReferenceFrames#soiRadius",
            at = "Math.pow(massEarths / primaryMassEarths, LAPLACE_EXPONENT)",
            replacedBy = "Math.pow(massEarths, LAPLACE_EXPONENT)",
            fails = "[ratio] scaling both masses by one factor moved the sphere", on = "2026-10-21")
    @RedWitness(verdict = "radius", member = "ReferenceFrames#soiRadiusBlocks",
            at = "double m = body.massEarths();",
            replacedBy = "double m = body.massEarths() / (body.radiusEarths() * body.radiusEarths());",
            fails = "[radius] the body's own radius moved its sphere", on = "2026-10-21")
    @RedWitness(verdict = "gravity", member = "ReferenceFrames#soiRadiusBlocks",
            at = "double m = body.massEarths();",
            replacedBy = "double m = body.massEarths() / (body.radiusEarths() * body.radiusEarths());",
            fails = "[gravity] two bodies of equal surface gravity", on = "2026-10-21")
    @RedWitness(verdict = "distance", member = "ReferenceFrames#soiRadiusBlocks",
            at = "double a = orbitalRadiusBlocks(body, primary, tick);",
            replacedBy = "double a = Math.sqrt(orbitalRadiusBlocks(body, primary, tick));",
            fails = "[distance] twice as far out is not twice the sphere", on = "2026-10-21")
    @RedWitness(verdict = "no bulk", member = "ReferenceFrames#soiRadiusBlocks",
            at = "double m = body.massEarths();",
            replacedBy = "double m = Math.max(body.massEarths(), 1e-6);",
            fails = "[no bulk] a body with no stated mass has a sphere", on = "2026-10-21")
    @RedWitness(verdict = "liveness", member = "ReferenceFrames#soiRadius",
            at = "return orbitalRadius * Math.pow(massEarths / primaryMassEarths, LAPLACE_EXPONENT);",
            replacedBy = "return 0d;",
            fails = "[liveness] a body with bulk, lighter than its primary, has no sphere", on = "2026-10-21")
    @Test
    public void aSpheresRadiusIsAFunctionOfTheMassRatioAndTheDistanceAlone() {
        java.util.Random rnd = new java.util.Random(FRAME3_SEED);
        List<String> broken = new java.util.ArrayList<>();
        int checked = 0;
        for (int i = 0; i < FRAME3_CASES; i++) {
            double primaryMass = Math.pow(10d, rnd.nextDouble() * 6d);         // 1 .. 1e6 Earth masses
            double mass = primaryMass * Math.pow(10d, -1d - rnd.nextDouble() * 8d); // 1e-9 .. 1e-1 of it
            double radius = 0.05d + rnd.nextDouble() * 20d;
            double otherRadius = radius * (1.5d + rnd.nextDouble() * 3d);
            double scale = Math.pow(10d, -3d + rnd.nextDouble() * 6d);
            long[] offset = direction(rnd, 20_000d + rnd.nextDouble() * 7_000_000d);
            String c = "case " + i + " (m=" + mass + ", M=" + primaryMass + ", R=" + radius + ", offset="
                    + Arrays.toString(offset) + ")";

            SystemBody primary = still(new long[3], primaryMass, 5d);
            double soi = ReferenceFrames.soiRadiusBlocks(still(offset, mass, radius), primary, 0L);

            if (!(soi > 0d)) {
                broken.add("[liveness] a body with bulk, lighter than its primary, has no sphere: " + c);
                continue;
            }
            checked++;
            double scaled = ReferenceFrames.soiRadiusBlocks(still(offset, mass * scale, radius),
                    still(new long[3], primaryMass * scale, 5d), 0L);
            if (!sameSphere(soi, scaled)) {
                broken.add("[ratio] scaling both masses by one factor moved the sphere: " + soi + " -> "
                        + scaled + " at x" + scale + ", " + c);
            }
            double otherSize = ReferenceFrames.soiRadiusBlocks(still(offset, mass, otherRadius), primary, 0L);
            if (!sameSphere(soi, otherSize)) {
                broken.add("[radius] the body's own radius moved its sphere: " + soi + " -> " + otherSize
                        + " at R=" + otherRadius + ", " + c);
            }
            double sameGravity = ReferenceFrames.soiRadiusBlocks(
                    still(offset, mass * 4d, radius * 2d), primary, 0L);
            if (!(sameGravity > soi * (1d + SAME_SPHERE))) {
                broken.add("[gravity] two bodies of equal surface gravity, one four times the mass, have "
                        + soi + " and " + sameGravity + " — the heavier must reach further, " + c);
            }
            long[] twice = {offset[0] * 2L, offset[1] * 2L, offset[2] * 2L};
            double farther = ReferenceFrames.soiRadiusBlocks(still(twice, mass, radius), primary, 0L);
            if (!sameSphere(2d * soi, farther)) {
                broken.add("[distance] twice as far out is not twice the sphere: " + soi + " -> " + farther
                        + ", " + c);
            }
            double unstated = ReferenceFrames.soiRadiusBlocks(still(offset, 0d, radius), primary, 0L);
            if (unstated != 0d) {
                broken.add("[no bulk] a body with no stated mass has a sphere: " + unstated + ", " + c);
            }
        }

        // A law that refused every case would leave the five relations unchecked; [liveness] is the
        // verdict on that, and every case it passed was related.
        System.out.println("[frame-3] cases related: " + checked + " of " + FRAME3_CASES);
        assertTrue("C19 FRAME-3 broken in " + broken.size() + " places:\n" + String.join("\n",
                broken.subList(0, Math.min(broken.size(), 12))), broken.isEmpty());
    }

    private static boolean sameSphere(double a, double b) {
        return Math.abs(a - b) <= SAME_SPHERE * Math.max(Math.abs(a), Math.abs(b));
    }

    /** A body standing still at {@code offset} from the origin cell's centre, with the stated bulk. */
    private static SystemBody still(long[] offset, double massEarths, double radiusEarths) {
        return SystemBody.fixedAt(GalacticCoord.ORIGIN.withLocal(offset[0], offset[1], offset[2]),
                SystemBodyKind.PLANET, -1, 1).withBulk(massEarths, radiusEarths);
    }

    /** A block offset of length about {@code length} in a direction uniform on the sphere. */
    private static long[] direction(java.util.Random rnd, double length) {
        double z = rnd.nextDouble() * 2d - 1d;
        double phi = rnd.nextDouble() * 2d * Math.PI;
        double s = Math.sqrt(1d - z * z);
        return new long[]{Math.round(length * s * Math.cos(phi)), Math.round(length * s * Math.sin(phi)),
                Math.round(length * z)};
    }

    // ---- C19 FRAME-2 and FRAME-11: membership, on production-generated systems ----------------

    /** The galaxy seeds the generated systems are drawn under: fixed, so a red reproduces. */
    private static final long GALAXY_SEED_A = 1L;
    private static final long GALAXY_SEED_B = 2L;

    /**
     * Half the edge, in galactic cells, of the box around each seed's home-galaxy centre the systems are
     * taken from. An input of the experiment: a few mean star separations (about 3.5 million cells
     * each at the shipped metric), which held hundreds of systems with moons when measured 2026-10-21.
     */
    private static final long SEARCH_HALF_EDGE_CELLS = 3_000_000L;

    /** How many planet-and-moon pairs the membership laws are checked on. */
    private static final int PAIRS = 24;

    /** How many positions each pair is asked about by the FRAME-2 sweep. */
    private static final int POSITIONS_PER_PAIR = 60;

    /** The span of ticks a case's moment is drawn from: many orbits of the fastest moons. */
    private static final long TICK_SPAN = 20_000_000L;

    /** The FRAME-2 draw's seed. */
    private static final long FRAME2_SEED = 0xF2L;

    /**
     * C19 FRAME-2 as a LAW on production-generated systems: a craft's frame is the INNERMOST sphere of
     * influence containing it, decided by geometry at a tick and by nothing else — in particular not by
     * the address it happens to hold.
     *
     * <p>Each case puts a craft at one absolute position at one tick and hands the production decision
     * ({@code SpaceSubsystem.zoneMembershipIn}) that same position under TWO addresses: in the planet's
     * own galactic cell (every craft fresh from the planet holds that), and in the moon's zone. Where the
     * craft ENDS — the address the decision hands back, or the one it held when it answers "leave it" —
     * names its frame. The verdict: both addresses end in the frame geometry says, the moon inside its
     * sphere and the planet outside every moon's.</p>
     *
     * <p>The sphere radius the craft is placed against is production's own threshold
     * ({@code ZoneScale.extentRadiusBlocks}); its law is FRAME-3's, pinned above. Positions in the
     * hysteresis band are not asked: there the decision deliberately leaves a craft where it is, which
     * is the seam's own clause. The bodies, their names, lattices and motion are the generator's and the
     * registry's — nothing here is hand-built.</p>
     *
     * <p>Regions visited, counted from the distance actually realised: deep inside / deep outside the
     * moon's sphere, and the slice just inside / just outside the band (within a few band-widths of it),
     * each from both addresses. <b>Not visited</b>: a planet whose moon is not lighter than it (a third of
     * the generator's moons): such a moon has no sphere by FRAME-3, production gives it a whole cell's
     * reach instead, and it captures a craft standing at its own planet. That is a defect, reported, and
     * a case of it here would be red.</p>
     */
    @Pins("FRAME-2")
    @RedWitness(verdict = "inward", member = "SpaceSubsystem#zoneMembershipIn",
            at = "!CellSeam.hasEnteredZone(craftAt.distanceTo(childAt), childRadius)",
            replacedBy = "Boolean.TRUE",
            fails = "[inward] a craft inside a moon's sphere did not end in the moon's frame", on = "2026-10-21")
    @RedWitness(verdict = "outward", member = "SpaceSubsystem#zoneMembershipIn",
            at = "!CellSeam.hasLeftZone(craftAt.distanceTo(zoneBody.absoluteAt(tick)), zoneRadius)",
            replacedBy = "Boolean.TRUE",
            fails = "[outward] a craft outside every moon's sphere did not end in the planet's frame",
            on = "2026-10-21")
    @Test
    public void aCraftsFrameIsTheInnermostSphereContainingItWhateverAddressItHeld() {
        List<Pair> pairs = generatedPairs();
        java.util.Random rnd = new java.util.Random(FRAME2_SEED);
        double band = dev.stannismod.stellurgy.space.CellSeam.SPHERE_REENTRY_FRACTION;
        List<String> broken = new java.util.ArrayList<>();
        int[] visits = new int[REGION_NAMES.length()];
        int skippedNearASibling = 0;

        for (Pair p : pairs) {
            for (int i = 0; i < POSITIONS_PER_PAIR; i++) {
                long tick = (long) (rnd.nextDouble() * TICK_SPAN);
                int drawn = i % 4;
                double q = drawn == 0 ? 0.05d + rnd.nextDouble() * 0.9d          // deep inside
                        : drawn == 1 ? 1.05d + rnd.nextDouble() * 1.5d           // deep outside
                        : drawn == 2 ? 1d - band * (3d + rnd.nextDouble() * 3d)  // just inside the band
                        : 1d + band * (3d + rnd.nextDouble() * 3d);              // just outside it
                double radius = dev.stannismod.stellurgy.space.ZoneScale.extentRadiusBlocks(p.moon, p.parent, tick);
                AbsolutePos moonAt = p.moon.absoluteAt(tick);
                long[] off = direction(rnd, q * radius);
                AbsolutePos craft = moonAt.plus(off[0], off[1], off[2]);
                double realised = craft.distanceTo(moonAt) / radius;

                boolean nearASibling = false;
                for (SystemBody sibling : p.children) {
                    if (sibling == p.moon) {
                        continue;
                    }
                    double r = dev.stannismod.stellurgy.space.ZoneScale.extentRadiusBlocks(sibling, p.parent, tick);
                    if (craft.distanceTo(sibling.absoluteAt(tick)) < r * (1d + 10d * band)) {
                        nearASibling = true;
                    }
                }
                if (nearASibling) {
                    skippedNearASibling++;
                    continue;
                }
                int region = realised < 1d - 2d * band ? (realised < 1d - 6.5d * band ? 0 : 2)
                        : realised > 1d + 2d * band ? (realised > 1d + 6.5d * band ? 1 : 3) : -1;
                if (region < 0) {
                    continue; // rounding put it into the band itself: not this law's question
                }
                SystemBody expected = realised < 1d ? p.moon : p.parent;
                String verdict = realised < 1d ? "[inward] a craft inside a moon's sphere did not end in the moon's frame"
                        : "[outward] a craft outside every moon's sphere did not end in the planet's frame";

                GalacticCoord planetCell = p.parent.name().cellCentre();
                BlockDelta fromPlanetCell = craft.minus(p.reg.originAt(planetCell, tick));
                GalacticCoord inPlanetCell = planetCell.withLocal(
                        fromPlanetCell.dx(), fromPlanetCell.dy(), fromPlanetCell.dz());
                GalacticCoord inMoonZone = dev.stannismod.stellurgy.space.ZoneScale.addressOnLattice(
                        p.moon.name().cellKey(),
                        dev.stannismod.stellurgy.space.SpaceSubsystem.latticeWidthOfZone(p.reg, p.moon.name(), tick),
                        craft.minus(moonAt));

                for (GalacticCoord held : new GalacticCoord[]{inPlanetCell, inMoonZone}) {
                    visits[region * 2 + (held == inPlanetCell ? 0 : 1)]++;
                    SystemBody ended = frameEndedIn(p, held, tick);
                    if (ended != expected) {
                        broken.add(verdict + ": held " + held.cellKey() + ", ended in "
                                + (ended == null ? "no body of the pair" : ended.name().cellKey()) + ", expected "
                                + expected.name().cellKey() + " — craft " + realised + " radii from the moon (radius "
                                + radius + ") at tick " + tick);
                    }
                }
            }
        }

        // Arrangement: every region was visited from both addresses, often enough that a defect confined
        // to one region could not hide in a handful of cases. 40 = a third of the 120 a region receives
        // when the draw lands where it aims (PAIRS * POSITIONS_PER_PAIR / 4 / 3 would be its floor if two
        // thirds of the planned cases were lost to siblings and rounding).
        System.out.println("[frame-2] visits=" + Arrays.toString(visits) + " skippedBesideASibling="
                + skippedNearASibling);
        for (int r = 0; r < visits.length; r++) {
            requireArranged("region " + REGION_NAMES.charAt(r) + " (" + regionName(r) + ") visited only " + visits[r]
                    + " times; skipped beside a sibling " + skippedNearASibling, visits[r] >= MIN_VISITS_PER_REGION);
        }

        assertTrue("C19 FRAME-2 broken in " + broken.size() + " cases:\n" + String.join("\n",
                broken.subList(0, Math.min(broken.size(), 12))), broken.isEmpty());
    }

    /** Region codes, two per region (held in the planet's cell, held in the moon's zone). */
    private static final String REGION_NAMES = "abcdefgh";

    private static String regionName(int r) {
        String[] where = {"deep inside", "deep outside", "just inside the band", "just outside the band"};
        return where[r / 2] + (r % 2 == 0 ? ", held in the planet's cell" : ", held in the moon's zone");
    }

    /**
     * The body of the pair whose frame a craft holding {@code held} ends in after production's
     * membership decision at {@code tick}: the address it is handed, or the one it held when told to stay.
     * The frame of an address is the body whose zone it is in — a galactic address is in the zone of the
     * body standing in that cell.
     */
    private static SystemBody frameEndedIn(Pair p, GalacticCoord held, long tick) {
        GalacticCoord answer = dev.stannismod.stellurgy.space.SpaceSubsystem.zoneMembershipIn(p.reg, held, tick);
        GalacticCoord ended = answer != null ? answer : held;
        String zone = ended.zone() == null ? ended.cellCentre().cellKey() : ended.zone();
        if (zone.equals(p.parent.name().cellKey())) {
            return p.parent;
        }
        if (zone.equals(p.moon.name().cellKey())) {
            return p.moon;
        }
        return null;
    }

    /** A dose: how many candidate moments are tried, per pair, for one where the moon has moved off. */
    private static final int MOMENT_TRIES = 64;

    /**
     * C19 FRAME-11: a handover is EVALUATED at the tick of the clock the crossing is given — the space
     * clock — and not at any other.
     *
     * <p>Entered where production decides it: {@code CellCrossingController.carryDestination}, built with
     * a clock answering a moment {@code T} and the membership decision bound to a registry of generated
     * systems exactly as the subsystem binds it. A craft is put where a moon stands AT {@code T} (as an
     * offset in its planet's cell, which is what a pose is); it must be carried into that moon's zone.
     * And a craft put where the moon stood at tick 0 — a place the moon has since left by more than three
     * of its spheres, relative to its planet — must NOT be: judged at {@code T} it is in no moon's sphere.
     * Each half goes red if the decision is evaluated at a moment other than the clock's.</p>
     *
     * <p><b>What this does not see</b>: which clock production hands the controller. The subsystem's one
     * construction site binds the space clock when given none, and building that site needs the server
     * state; this test pins that the controller judges at the clock it holds, and only there.</p>
     */
    @Pins("FRAME-11")
    @RedWitness(member = "CellCrossingController#carryDestination", at = "clock.getAsLong()",
            replacedBy = "0L",
            fails = "FRAME-11: the crossing did not judge membership at its clock's tick", on = "2026-10-21")
    @Test
    public void aHandoverIsJudgedAtTheClocksTickAndAtNoOther() {
        List<Pair> pairs = generatedPairs();
        List<String> broken = new java.util.ArrayList<>();
        int judged = 0;
        for (Pair p : pairs) {
            long step = TICK_SPAN / MOMENT_TRIES;
            long moment = -1L;
            AbsolutePos planetCellAt0 = p.reg.originAt(p.parent.name().cellCentre(), 0L);
            BlockDelta moonOffsetAt0 = p.moon.absoluteAt(0L).minus(planetCellAt0);
            for (int k = 1; k <= MOMENT_TRIES && moment < 0L; k++) {
                long t = k * step;
                BlockDelta moonOffsetAtT = p.moon.absoluteAt(t).minus(p.reg.originAt(p.parent.name().cellCentre(), t));
                double moved = Math.sqrt(sq(moonOffsetAtT.dx() - moonOffsetAt0.dx())
                        + sq(moonOffsetAtT.dy() - moonOffsetAt0.dy()) + sq(moonOffsetAtT.dz() - moonOffsetAt0.dz()));
                double radius = Math.max(dev.stannismod.stellurgy.space.ZoneScale.extentRadiusBlocks(p.moon, p.parent, t),
                        dev.stannismod.stellurgy.space.ZoneScale.extentRadiusBlocks(p.moon, p.parent, 0L));
                if (moved > 3d * radius) {
                    moment = t;
                }
            }
            if (moment < 0L) {
                continue;
            }
            final long t = moment;
            dev.stannismod.stellurgy.space.CellCrossingController crossing =
                    new dev.stannismod.stellurgy.space.CellCrossingController(null,
                            new dev.stannismod.stellurgy.space.ShipLedger(null), null, () -> t,
                            (coord, tick) -> dev.stannismod.stellurgy.space.SpaceSubsystem.zoneMembershipIn(
                                    p.reg, coord, tick));
            GalacticCoord planetCell = p.parent.name().cellCentre();
            BlockDelta moonNow = p.moon.absoluteAt(t).minus(p.reg.originAt(planetCell, t));
            GalacticCoord carried = crossing.carryDestination(planetCell,
                    new double[]{moonNow.dx(), moonNow.dy(), moonNow.dz()});
            GalacticCoord left = crossing.carryDestination(planetCell,
                    new double[]{moonOffsetAt0.dx(), moonOffsetAt0.dy(), moonOffsetAt0.dz()});
            judged++;
            String c = "moon " + p.moon.name().cellKey() + ", clock at " + t;
            if (carried == null || !p.moon.name().cellKey().equals(carried.zone())) {
                broken.add("a craft where the moon stands at the clock's tick was "
                        + (carried == null ? "left where it was" : "addressed " + carried.cellKey()) + "; " + c);
            }
            if (left != null && p.moon.name().cellKey().equals(left.zone())) {
                broken.add("a craft where the moon stood at tick 0, long since left, was carried into the moon's"
                        + " zone (" + left.cellKey() + "); " + c);
            }
        }

        System.out.println("[frame-11] pairs judged=" + judged + " of " + pairs.size());
        requireArranged("only " + judged + " of " + pairs.size() + " pairs had a moment where their moon had moved"
                + " off by three spheres; the law was barely asked", judged >= PAIRS / 2);
        assertTrue("FRAME-11: the crossing did not judge membership at its clock's tick, in " + broken.size()
                + " of " + judged + " pairs:\n" + String.join("\n", broken), broken.isEmpty());
    }

    private static double sq(double v) {
        return v * v;
    }

    /** One planet of a generated system, one of its moons, all of its moons, and the registry naming them. */
    private static final class Pair {
        final UniverseRegistry reg;
        final SystemBody parent;
        final SystemBody moon;
        final List<SystemBody> children;

        Pair(UniverseRegistry reg, SystemBody parent, SystemBody moon, List<SystemBody> children) {
            this.reg = reg;
            this.parent = parent;
            this.moon = moon;
            this.children = children;
        }
    }

    /**
     * The first {@link #PAIRS} planet-and-moon pairs the production generator places around each seed's
     * home galaxy, taken in cell-key order so the set is the same on every run: a planet named in the
     * galactic lattice that defines a frame, whose every moon is lighter than it (see the FRAME-2 javadoc
     * for why the others are left out), and one of those moons.
     */
    private static List<Pair> generatedPairs() {
        MinecraftBootstrap.ensure();
        List<Pair> out = new java.util.ArrayList<>();
        for (long seed : new long[]{GALAXY_SEED_A, GALAXY_SEED_B}) {
            ReportOnce reports = new ReportOnce();
            ClusteredGalaxyGenerator generator = new ClusteredGalaxyGenerator(reports, GalaxyGenConfig.defaults());
            UniverseRegistry reg = new UniverseRegistry();
            reg.bindReports(reports);
            reg.attachGenerator(generator);
            reg.bindWorldSeed(seed);
            GalacticCoord centre = generator.galaxies().home(seed).centre();
            long h = SEARCH_HALF_EDGE_CELLS;
            java.util.TreeMap<String, GalacticCoord> anchors = new java.util.TreeMap<>();
            for (GalacticCoord a : generator.systemsInRegion(seed,
                    GalacticCoord.ofSectorLocal(centre.sectorX() - h, centre.sectorY() - h, centre.sectorZ() - h, 0, 0, 0),
                    GalacticCoord.ofSectorLocal(centre.sectorX() + h, centre.sectorY() + h, centre.sectorZ() + h, 0, 0, 0))
                    .keySet()) {
                anchors.put(a.cellKey(), a);
            }
            for (GalacticCoord anchor : anchors.values()) {
                List<SystemBody> all = reg.systemBodiesAt(anchor);
                for (SystemBody planet : all) {
                    if (planet.name().zone() != null || !planet.definesFrame() || !(planet.massEarths() > 0d)) {
                        continue;
                    }
                    List<SystemBody> moons = new java.util.ArrayList<>();
                    boolean everyMoonLighter = true;
                    for (SystemBody b : all) {
                        if (planet.name().cellKey().equals(b.name().zone())) {
                            moons.add(b);
                            everyMoonLighter &= b.massEarths() > 0d && b.massEarths() < planet.massEarths();
                        }
                    }
                    if (moons.isEmpty() || !everyMoonLighter) {
                        continue;
                    }
                    for (SystemBody moon : moons) {
                        if (moon.definesFrame() && countFrom(out, reg) < PAIRS / 2) {
                            out.add(new Pair(reg, planet, moon, moons));
                            break; // one moon per planet: the next pair is another system's
                        }
                    }
                }
            }
        }
        requireArranged("the generator gave only " + out.size() + " planet-and-moon pairs; wanted " + PAIRS,
                out.size() == PAIRS);
        return out;
    }

    private static int countFrom(List<Pair> pairs, UniverseRegistry reg) {
        int n = 0;
        for (Pair p : pairs) {
            if (p.reg == reg) {
                n++;
            }
        }
        return n;
    }

    // ---- fixture ------------------------------------------------------------------------------

    /**
     * A constant: {@code GalacticCoord} is an immutable value: every field final, nothing mutable reachable.
     */
    private static final GalacticCoord ANCHOR = GalacticCoord.ORIGIN;
    private static final double EARTH_PERIOD_TICKS = 365.25d * 24_000d;
    private static final double LUNA_PERIOD_TICKS =
            AstronomicalBodyHelper.DAYS_PER_LUNAR_MONTH * 24_000d;

    private static SystemBody sol() {
        return SystemBody.fixedAt(ANCHOR, SystemBodyKind.STAR, -1, 1)
                .withBulk(SOL_MASS_EARTHS, 109.17d);
    }

    /** Earth: one AU out, its cell riding its own orbit, standing still inside that cell. */
    private static SystemBody earth() {
        BodyEphemeris orbit = BodyEphemeris.orbit(
                AstronomicalBodyHelper.DISTANCE_UNITS_PER_AU, 0d, 0d, false, EARTH_PERIOD_TICKS,
                AstronomicalBodyHelper.BLOCKS_PER_DISTANCE_UNIT);
        return new SystemBody(ANCHOR, CellFrame.of(AbsolutePos.ofCellName(ANCHOR), orbit),
                BodyEphemeris.STATIC, SystemBodyKind.PLANET, 0, 1, 100, 1d, EARTH_MASS_EARTHS);
    }

    /**
     * Luna: a cell of its own, NESTED in Earth's frame, standing still inside that cell.
     *
     * <p>Built the way production builds one, and the shape is load-bearing rather than tidy. It
     * used to be Earth's cell, Earth's frame and a live offset inside it — the pre-zone shape — and
     * a fixture that kept it would go on answering questions about a moon the game no longer makes:
     * `frameOf` would still find the right sphere, so the legs would stay green while measuring a
     * body whose in-cell offset production has since fixed at zero.</p>
     *
     * <p>The NAME is Earth's cell for the same reason it is not the point here: this class tests
     * sphere-of-influence arithmetic, which reads `absoluteAt` and mass, and never a cell key. What
     * matters is that the two agree on where the moon IS — Earth's position plus the moon's orbit —
     * and the nested frame is what makes that true with a zero offset.</p>
     */
    private static SystemBody luna() {
        BodyEphemeris earthOrbit = BodyEphemeris.orbit(
                AstronomicalBodyHelper.DISTANCE_UNITS_PER_AU, 0d, 0d, false, EARTH_PERIOD_TICKS,
                AstronomicalBodyHelper.BLOCKS_PER_DISTANCE_UNIT);
        BodyEphemeris moonOrbit = BodyEphemeris.orbit(
                AstronomicalBodyHelper.MOON_REFERENCE_UNITS, 0d, 0d, false, LUNA_PERIOD_TICKS,
                AstronomicalBodyHelper.BLOCKS_PER_DISTANCE_UNIT);
        CellFrame earthFrame = CellFrame.of(AbsolutePos.ofCellName(ANCHOR), earthOrbit);
        return new SystemBody(ANCHOR, CellFrame.within(earthFrame, moonOrbit), BodyEphemeris.STATIC,
                SystemBodyKind.MOON, 1, 1, 100, 0.2727d, LUNA_MASS_EARTHS);
    }
}
