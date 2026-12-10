package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.gravity.GravityField;
import dev.stannismod.stellurgy.gravity.BodyFrame;
import dev.stannismod.stellurgy.gravity.BodyFrameContacts;
import dev.stannismod.stellurgy.util.OrientedBox;
import dev.stannismod.stellurgy.api.FreeFlightPhysics.Quat;
import dev.stannismod.stellurgy.gravity.GravitySource;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.Vec3d;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * The laws of a gravity field and of the resultant of several (system doc gravity-field, INV-GRV-01..03),
 * swept over generated sources and points.
 *
 * <p>Every expected value comes from the clause and the experiment's declared inputs: depth inside a box
 * from its faces, the nearest point of an axis by a cross product, the slope bounds from the blend width
 * and the magnitude. Where a sum is checked for equality, the sources are uniform, so each one's force is
 * the vector the test handed it.</p>
 *
 * <p><b>Does not see</b>: which sources a world holds or in which frame each is read (INV-GRV-04, the
 * server tier), and what a body does with the resultant.</p>
 */
public class GravityFieldLawsTest {

    /**
     * INV-GRV-09's contact law, independently resolved on a horizontal host plane. All signs and
     * right/oblique body turns, inward/outward/tangent movement, and one/two/three simultaneous
     * plane constraints are entered explicitly. This pure law does not see the native move wiring.
     */
    @Pins("INV-GRV-09")
    @Regions(of = "INV-GRV-09", value = {"identity", "quarter turn", "oblique", "tangent contact", "continuous support", "contact damping"})
    @RedWitness(member = "BodyFrameContacts#moveWithStep",
            at = "Move down = slide(body.offset(up.displacement.add(across.displacement)), obstacles, new Vec3d(0, desired.y - up.displacement.y, 0));",
            replacedBy = "Move down = new Move(new Vec3d(0, desired.y - up.displacement.y, 0), direct.normals);",
            fails = "INV-GRV-09 a continuous support plane cannot grant step progress", on = "2026-12-08")
    @RedWitness(member = "BodyFrameContacts#dampOnContact",
            at = "return velocity.scale(tangentMultiplier).add(normalPart.scale(normalMultiplier - tangentMultiplier));",
            replacedBy = "return new Vec3d(velocity.x * tangentMultiplier, velocity.y * normalMultiplier, velocity.z * tangentMultiplier);",
            fails = "INV-GRV-09 contact damping must preserve the normal/tangent split:", on = "2026-12-08")
    @RedWitness(member = "BodyFrameContacts#slide", at = "Vec3d projected = project(tail, normals);",
            replacedBy = "Vec3d projected = Vec3d.ZERO;", fails = "INV-GRV-09 tangent at", on = "2026-12-08")
    @RedWitness(member = "BodyFrameContacts#slide", at = "return new Move(moved, normals);",
            replacedBy = "return new Move(moved, java.util.Collections.emptyList());",
            fails = "INV-GRV-09 velocity must obey the same contact cone", on = "2026-12-08")
    @Test
    public void bodyContactsPreserveTheUnobstructedTangentAtEveryTurn() {
        int entered = 0;
        Random rotations = new Random(591946L);
        for (int orientation = 0; orientation < 153; orientation++) {
            double angle = orientation < 25 ? Math.toRadians(-180 + orientation * 15)
                    : (rotations.nextDouble() * 2 - 1) * Math.PI;
            double azimuth = orientation < 25 ? 0 : rotations.nextDouble() * 2 * Math.PI;
            double c = Math.cos(angle), s = Math.sin(angle), u = Math.cos(azimuth), v = Math.sin(azimuth);
            Vec3d hostUpInBody = new Vec3d(s * u, c, s * v);
            Vec3d hostXInBody = new Vec3d(c * u * u + v * v, -s * u, (c - 1) * u * v);
            Vec3d hostZInBody = new Vec3d((c - 1) * u * v, -s * v, c * v * v + u * u);
            double bottom = -0.3 * (Math.abs(hostUpInBody.x) + Math.abs(hostUpInBody.z))
                    + Math.min(0, 1.8 * hostUpInBody.y);
            AxisAlignedBB body = new AxisAlignedBB(-0.3, 0, -0.3, 0.3, 1.8, 0.3).offset(hostUpInBody.scale(-bottom));
            OrientedBox floor = new OrientedBox(-0.5 * hostUpInBody.x, -0.5 * hostUpInBody.y, -0.5 * hostUpInBody.z,
                    new double[][]{{hostXInBody.x, hostXInBody.y, hostXInBody.z},
                            {hostUpInBody.x, hostUpInBody.y, hostUpInBody.z},
                            {hostZInBody.x, hostZInBody.y, hostZInBody.z}}, new double[]{8, 0.5, 8});
            for (double x : new double[]{-0.4, 0, 0.4}) for (double y : new double[]{-0.2, 0, 0.2})
                    for (double z : new double[]{-0.17, 0, 0.17}) {
                Vec3d desired = hostXInBody.scale(x).add(hostUpInBody.scale(y)).add(hostZInBody.scale(z));
                BodyFrameContacts.Move result = BodyFrameContacts.slide(body, Collections.singletonList(floor), desired);
                entered++;
                double expectedY = Math.max(0, y);
                Vec3d expected = hostXInBody.scale(x).add(hostUpInBody.scale(expectedY)).add(hostZInBody.scale(z));
                assertTrue("INV-GRV-09 tangent at angle=" + angle + ", azimuth=" + azimuth + ", desired=" + desired + ", got="
                        + result.displacement + ", expected=" + expected,
                        result.displacement.subtract(expected).lengthVector() <= 4 * OrientedBox.CONTACT);
                assertTrue("INV-GRV-09 velocity must obey the same contact cone",
                        result.clipVelocity(desired).subtract(expected).lengthVector() <= 4 * OrientedBox.CONTACT);
                BodyFrameContacts.Move assisted = BodyFrameContacts.moveWithStep(body, Collections.singletonList(floor), desired, 0.6, true);
                assertTrue("INV-GRV-09 a continuous support plane cannot grant step progress: angle=" + angle
                        + ", azimuth=" + azimuth + ", desired=" + desired + ", got=" + assisted.displacement + ", expected=" + expected,
                        assisted.displacement.subtract(expected).lengthVector() <= 4 * OrientedBox.CONTACT);
                for (double tangent : new double[]{-0.1, 0, (double) (0.6F * 0.91F), 0.91, 1, 1.3}) {
                    double normalMultiplier = 0.9800000190734863;
                    Vec3d damped = BodyFrameContacts.dampOnContact(desired, hostUpInBody, tangent, normalMultiplier);
                    Vec3d expectedDamping = hostXInBody.scale(x * tangent)
                            .add(hostUpInBody.scale(y * normalMultiplier)).add(hostZInBody.scale(z * tangent));
                    // The rigid-basis bound plus the scaled vector sums: 32 ulps of their scale.
                    double dampingRoundoff = 32 * Math.ulp(Math.max(1, desired.lengthVector()
                            * (Math.abs(tangent) + Math.abs(normalMultiplier))));
                    assertTrue("INV-GRV-09 contact damping must preserve the normal/tangent split: angle=" + angle
                            + ", azimuth=" + azimuth + ", tangent multiplier=" + tangent + ", velocity=" + desired + ", got=" + damped,
                            damped.subtract(expectedDamping).lengthVector() <= dampingRoundoff);
                }
            }
        }
        org.junit.Assert.assertEquals("every declared turn and all three velocity signs must enter the solver", 4131, entered);
        AxisAlignedBB body = new AxisAlignedBB(0, 0, 0, 1, 1, 1);
        for (int planes = 1; planes <= 3; planes++) {
            List<OrientedBox> scene = new ArrayList<>();
            scene.add(new OrientedBox(-0.5, 0.5, 0.5, new double[][]{{1, 0, 0}, {0, 1, 0}, {0, 0, 1}}, new double[]{0.5, 8, 8}));
            if (planes >= 2) scene.add(new OrientedBox(0.5, -0.5, 0.5,
                    new double[][]{{1, 0, 0}, {0, 1, 0}, {0, 0, 1}}, new double[]{8, 0.5, 8}));
            if (planes == 3) scene.add(new OrientedBox(0.5, 0.5, -0.5,
                    new double[][]{{1, 0, 0}, {0, 1, 0}, {0, 0, 1}}, new double[]{8, 8, 0.5}));
            BodyFrameContacts.Move result = BodyFrameContacts.slide(body, scene, new Vec3d(-0.2, -0.3, -0.4));
            Vec3d expected = new Vec3d(0, planes >= 2 ? 0 : -0.3, planes == 3 ? 0 : -0.4);
            assertTrue("INV-GRV-09 joint contact planes=" + planes + ": " + result.displacement,
                    result.displacement.subtract(expected).lengthVector() <= 4 * OrientedBox.CONTACT);
        }
    }

    /**
     * A shallow overlap introduced by turning an upright body on a wide plane must leave the
     * whole support, including tile seams. Both turn signs and several body dimensions are used.
     * This law covers translation out of a union; it does not specify the path of a full inversion.
     */
    @Pins("INV-GRV-09")
    @Regions(of = "INV-GRV-09", value = {"identity", "quarter turn", "oblique", "frame change on support"})
    @RedWitness(member = "BodyFrameContacts#depenetration", at = "return best;", replacedBy = "return Vec3d.ZERO;",
            fails = "INV-GRV-09 support union escape", on = "2026-12-08")
    @RedWitness(member = "BodyFrameContacts#depenetration", at = "if (interval.enter <= exit && interval.exit >= exit)",
            replacedBy = "if (interval.enter <= 0 && interval.exit >= 0)",
            fails = "INV-GRV-09 support union escape", on = "2026-12-08")
    @Test
    public void aTurnedBodyEscapesTheWholeSupportRatherThanOneFloorTile() {
        int overlaps = 0, clear = 0;
        for (int degrees = -90; degrees <= 90; degrees += 15) {
            double angle = Math.toRadians(degrees), c = Math.cos(angle), s = Math.sin(angle);
            for (double width : new double[]{0.3, 0.6, 1.2}) for (double height : new double[]{0.5, 1.8, 3}) {
                AxisAlignedBB body = new AxisAlignedBB(-width / 2, 0, -width / 2, width / 2, height, width / 2);
                for (boolean tiled : new boolean[]{false, true}) {
                    List<OrientedBox> scene = new ArrayList<>();
                    if (tiled) {
                        for (int x = -4; x < 4; x++) for (int z = -4; z < 4; z++) {
                            scene.add(new OrientedBox(c * (x + 0.5) - 0.5 * s, -s * (x + 0.5) - 0.5 * c, z + 0.5,
                                    new double[][]{{c, -s, 0}, {s, c, 0}, {0, 0, 1}}, new double[]{0.5, 0.5, 0.5}));
                        }
                    } else scene.add(new OrientedBox(-0.5 * s, -0.5 * c, 0,
                            new double[][]{{c, -s, 0}, {s, c, 0}, {0, 0, 1}}, new double[]{8, 0.5, 8}));
                    double penetration = width / 2 * Math.abs(s);
                    Vec3d shift = BodyFrameContacts.depenetration(body, scene);
                    if (penetration <= OrientedBox.CONTACT) clear++; else overlaps++;
                    Vec3d expected = new Vec3d(s, c, 0).scale(penetration <= OrientedBox.CONTACT ? 0
                            : penetration + OrientedBox.CONTACT);
                    assertTrue("INV-GRV-09 support union escape at " + degrees + " degrees, tiled=" + tiled
                            + ", got=" + shift + ", expected=" + expected,
                            shift.subtract(expected).lengthVector() <= 4 * OrientedBox.CONTACT);
                    for (OrientedBox obstacle : scene) assertTrue("INV-GRV-09 escape must clear every support tile",
                            !obstacle.intersects(body.offset(shift)));
                }
            }
        }
        org.junit.Assert.assertEquals("all identity entries are initially clear", 18, clear);
        org.junit.Assert.assertEquals("both signs of every shallow turn overlap at entry", 216, overlaps);
        List<OrientedBox> chain = new ArrayList<>();
        for (int x = -2; x <= 2; x++) chain.add(new OrientedBox(x, 0, 0,
                new double[][]{{1, 0, 0}, {0, 1, 0}, {0, 0, 1}}, new double[]{0.5, 8, 8}));
        Vec3d exit = BodyFrameContacts.depenetration(new AxisAlignedBB(-0.1, -0.1, -0.1, 0.1, 0.1, 0.1), chain);
        org.junit.Assert.assertEquals("INV-GRV-09 union escape must leave the entire connected chain",
                2.6 + OrientedBox.CONTACT, Math.abs(exit.x), 4 * OrientedBox.CONTACT);
    }

    /** A step must improve requested horizontal progress and have support at its new height. */
    @Pins("INV-GRV-09")
    @Regions(of = "INV-GRV-09", value = {"identity", "tangent contact"})
    @RedWitness(member = "BodyFrameContacts#moveWithStep", at = "return new Move(stepped, normals);", replacedBy = "return direct;",
            fails = "INV-GRV-09 step clearance:", on = "2026-12-08")
    @RedWitness(member = "BodyFrameContacts#moveWithStep", at = "Move up = slide(body, obstacles, new Vec3d(0, stepHeightBlocks, 0));",
            replacedBy = "Move up = new Move(new Vec3d(0, stepHeightBlocks, 0), java.util.Collections.emptyList());",
            fails = "INV-GRV-09 step clearance:", on = "2026-12-08")
    @Test
    public void bodyContactsStepOnlyWithClearanceAndSupport() {
        AxisAlignedBB body = new AxisAlignedBB(-0.3, 0, -0.3, 0.3, 1.8, 0.3);
        for (double direction : new double[]{-1, 1}) for (boolean grounded : new boolean[]{false, true})
                for (boolean ceiling : new boolean[]{false, true}) for (double height : new double[]{0.25, 0.5, 0.75}) {
            List<OrientedBox> scene = new ArrayList<>();
            scene.add(new OrientedBox(0, -0.5, 0, new double[][]{{1, 0, 0}, {0, 1, 0}, {0, 0, 1}}, new double[]{8, 0.5, 8}));
            scene.add(new OrientedBox(direction * 1.1, height / 2, 0,
                    new double[][]{{1, 0, 0}, {0, 1, 0}, {0, 0, 1}}, new double[]{0.5, height / 2, 2}));
            if (ceiling) scene.add(new OrientedBox(0, 2.5, 0,
                    new double[][]{{1, 0, 0}, {0, 1, 0}, {0, 0, 1}}, new double[]{8, 0.5, 8}));
            Vec3d desired = new Vec3d(direction, grounded ? -0.08 : 0.08, 0);
            BodyFrameContacts.Move result = BodyFrameContacts.moveWithStep(body, scene, desired, 0.6, grounded);
            boolean canStep = grounded && !ceiling && height <= 0.6;
            Vec3d expected = canStep ? new Vec3d(direction, height, 0)
                    : new Vec3d(direction * 0.3, grounded ? 0 : 0.08, 0);
            assertTrue("INV-GRV-09 step clearance: direction=" + direction + ", grounded=" + grounded
                    + ", ceiling=" + ceiling + ", height=" + height + ", got=" + result.displacement,
                    result.displacement.subtract(expected).lengthVector() <= 4 * OrientedBox.CONTACT);
        }
    }

    /** A constant: the sweep's seed, so a red reproduces bit for bit. */
    private static final long SEED = 594L;

    /**
     * A constant: cases per sweep. Each case visits every region its law names; 4000 gives every region
     * thousands of visits, far above the minimums below.
     */
    private static final int CASES = 4000;

    /**
     * A constant: the least visits a region must get to count as swept. A tenth of the cases: a region a
     * generator reaches less often than that is one it reaches by accident.
     */
    private static final int MIN_VISITS = CASES / 10;

    /**
     * A constant: the equality tolerance on a force, in g, relative to the magnitudes involved. The
     * contract allows no error; this is floating point. The largest defect it hides, 1e-12 g held for a
     * day of play (1 728 000 ticks) at the largest class pull (0.08 blocks per tick per g), moves a body
     * 0.5·1e-12·0.08·1 728 000² ≈ 0.12 blocks — far under a block, so a sum that is wrong is still seen.
     */
    private static final double FORCE_TOLERANCE = 1e-12;

    /**
     * A constant: the relative slack on a slope bound. The bounds are exact; the slack absorbs the
     * rounding of two evaluations and one subtraction, which is a few ulps.
     */
    private static final double SLOPE_SLACK = 1e-9;

    /** INV-GRV-01: coverage is 1 deep inside, 0 on the surface and outside, in [0, 1], never steeper than 2/b. */
    @Pins("INV-GRV-01")
    @Regions(of = "INV-GRV-01", value = {"deep inside", "inside the blend", "on the surface", "outside"})
    @RedWitness(verdict = "deep inside", member = "GravitySource#coverage", at = "depth >= blend",
            replacedBy = "depth >= 2 * blend", fails = "INV-GRV-01 deep inside", on = "2026-10-19")
    @RedWitness(verdict = "on the surface and outside", member = "GravitySource#coverage", at = "depth <= 0",
            replacedBy = "depth < -blend", fails = "INV-GRV-01 on the surface and outside", on = "2026-10-19")
    @RedWitness(verdict = "slope", member = "GravitySource#coverage", at = "t * t * (3 - 2 * t)",
            replacedBy = "t * t * t * t * (5 - 4 * t)", fails = "INV-GRV-01 slope", on = "2026-10-19")
    @Test
    public void coverageIsOneDeepInsideZeroOutsideAndNeverSteep() {
        Random rnd = new Random(SEED);
        Verdicts verdicts = new Verdicts("INV-GRV-01", "deep inside", "on the surface and outside", "range",
                "slope");
        Map<String, Integer> visits = new LinkedHashMap<>();
        int steepPairs = 0;

        for (int i = 0; i < CASES; i++) {
            AxisAlignedBB box = randomBox(rnd);
            double blend = randomBlend(rnd);
            GravitySource source = GravitySource.uniform(new Vec3d(0, -1, 0), box, blend);
            String at = "case " + i + " box " + box + " blend " + blend;

            // One point of each kind the clause names, built for that kind.
            Vec3d deep = pointAtDepth(rnd, box, blend + rnd.nextDouble() * blend);
            if (deep != null) {
                count(visits, "deep inside");
                double w = source.coverage(deep);
                verdicts.check("deep inside", w == 1, at + " p " + deep + " coverage " + w);
            }
            Vec3d inBlend = pointAtDepth(rnd, box, (0.01 + 0.98 * rnd.nextDouble()) * blend);
            if (inBlend != null) {
                count(visits, "inside the blend");
                double w = source.coverage(inBlend);
                verdicts.check("range", w >= 0 && w <= 1, at + " p " + inBlend + " coverage " + w);
            }
            Vec3d surface = pointOnSurface(rnd, box);
            count(visits, "on the surface");
            double ws = source.coverage(surface);
            verdicts.check("on the surface and outside", ws == 0, at + " p " + surface + " coverage " + ws);
            Vec3d outside = pointOutside(rnd, box, blend);
            count(visits, "outside");
            double wo = source.coverage(outside);
            verdicts.check("on the surface and outside", wo == 0, at + " p " + outside + " coverage " + wo);

            // The slope: pairs straddling the blend, each step a fraction of it.
            for (int k = 0; k < 8; k++) {
                Vec3d p = pointAtDepth(rnd, box, (rnd.nextDouble() * 1.5 - 0.25) * blend);
                if (p == null) {
                    p = pointOnSurface(rnd, box);
                }
                Vec3d q = p.add(randomUnit(rnd).scale(rnd.nextDouble() * blend / 4));
                double wp = source.coverage(p), wq = source.coverage(q);
                double bound = 2 / blend * dist(p, q);
                verdicts.check("range", wp >= 0 && wp <= 1, at + " p " + p + " coverage " + wp);
                verdicts.check("slope", Math.abs(wp - wq) <= bound * (1 + SLOPE_SLACK) + FORCE_TOLERANCE,
                        at + " p " + p + " q " + q + " coverage " + wp + " -> " + wq + " bound " + bound);
                if (Math.abs(wp - wq) > 0.5 * bound) {
                    steepPairs++;
                }
            }
        }

        requireVisited(visits, "deep inside", "inside the blend", "on the surface", "outside");
        assertTrue("arrangement: the slope law must be loaded — pairs whose coverage changed by more than half"
                + " the bound: " + steepPairs, steepPairs >= MIN_VISITS);

        verdicts.assertAll();
    }

    /** INV-GRV-02: each shape pulls where it names, at its magnitude, linear inside its core, never steep. */
    @Pins("INV-GRV-02")
    @Regions(of = "INV-GRV-02", value = {"uniform", "radial", "line", "plane", "inside the core"})
    @RedWitness(verdict = "uniform", member = "GravitySource#force", at = "direction.scale(magnitude)",
            replacedBy = "direction", fails = "INV-GRV-02 uniform", on = "2026-10-19")
    @RedWitness(verdict = "inside the core", member = "GravitySource#force",
            at = "Math.max(length(toward), blend)", replacedBy = "length(toward)",
            fails = "INV-GRV-02 inside the core", on = "2026-10-19")
    @RedWitness(verdict = "line", member = "GravitySource#force",
            at = "toward.subtract(direction.scale(direction.dotProduct(toward)))", replacedBy = "toward",
            fails = "INV-GRV-02 line", on = "2026-10-19")
    @RedWitness(verdict = "plane", member = "GravitySource#force", at = "-magnitude", replacedBy = "magnitude",
            fails = "INV-GRV-02 plane", on = "2026-10-19")
    @Test
    public void eachShapePullsWhereItNamesAtItsMagnitude() {
        Random rnd = new Random(SEED + 1);
        Verdicts verdicts = new Verdicts("INV-GRV-02", "uniform", "radial", "line", "plane", "inside the core",
                "slope");
        Map<String, Integer> visits = new LinkedHashMap<>();
        AxisAlignedBB everywhere = new AxisAlignedBB(-1e4, -1e4, -1e4, 1e4, 1e4, 1e4);

        for (int i = 0; i < CASES; i++) {
            double blend = randomBlend(rnd);
            double m = (rnd.nextDouble() * 2 - 1) * 4;
            Vec3d anchor = randomPoint(rnd, 50);
            Vec3d dir = randomUnit(rnd).scale(0.1 + rnd.nextDouble() * 5);
            String at = "case " + i + " m " + m + " anchor " + anchor + " dir " + dir + " blend " + blend;

            // Uniform: the vector handed in, everywhere.
            Vec3d v = dir.scale(m);
            GravitySource uniform = GravitySource.uniform(v, everywhere, blend);
            Vec3d pu = randomPoint(rnd, 100);
            count(visits, "uniform");
            verdicts.check("uniform", near(uniform.force(pu), v, Math.abs(m) * len(dir)),
                    at + " p " + pu + " force " + uniform.force(pu) + " expected " + v);

            // Radial: toward the centre at |m| beyond the core, linear to zero inside it.
            GravitySource radial = GravitySource.radial(anchor, m, everywhere, blend);
            double r = rnd.nextDouble() * 3 * blend;
            Vec3d pr = anchor.add(randomUnit(rnd).scale(r));
            Vec3d fr = radial.force(pr);
            String core = r < blend ? "inside the core" : "radial";
            count(visits, r < blend ? "inside the core" : "radial");
            verdicts.check(core, pullsToward(fr, anchor.subtract(pr), m, Math.min(1, r / blend)),
                    at + " shape radial r " + r + " p " + pr + " force " + fr);

            // Line: perpendicular to the axis, and following it from p reaches the axis.
            GravitySource line = GravitySource.towardLine(anchor, dir, m, everywhere, blend);
            Vec3d axis = unit(dir);
            double d = rnd.nextDouble() * 3 * blend;
            Vec3d across = perpendicularUnit(rnd, axis);
            Vec3d pl = anchor.add(axis.scale((rnd.nextDouble() * 2 - 1) * 30)).add(across.scale(d));
            Vec3d fl = line.force(pl);
            Vec3d footward = anchor.add(axis.scale(axis.dotProduct(pl.subtract(anchor)))).subtract(pl);
            count(visits, d < blend ? "inside the core" : "line");
            verdicts.check(d < blend ? "inside the core" : "line",
                    Math.abs(fl.dotProduct(axis)) <= FORCE_TOLERANCE * Math.max(1, Math.abs(m)) * 1e3
                            && pullsToward(fl, footward, m, Math.min(1, d / blend)),
                    at + " shape line d " + d + " p " + pl + " force " + fl);
            if (d >= blend) {
                verdicts.check("line", distanceToAxis(pl.add(unit(fl).scale(Math.signum(m) * d)), anchor, axis)
                                <= 1e-9 * Math.max(1, len(pl)),
                        at + " shape line: following the force does not reach the axis, p " + pl + " force " + fl);
            }

            // Plane: along the normal, toward the plane, linear inside the core.
            GravitySource plane = GravitySource.towardPlane(anchor, dir, m, everywhere, blend);
            Vec3d normal = unit(dir);
            double s = (rnd.nextDouble() * 2 - 1) * 3 * blend;
            Vec3d pp = anchor.add(perpendicularUnit(rnd, normal).scale(rnd.nextDouble() * 30))
                    .add(normal.scale(s));
            Vec3d fp = plane.force(pp);
            count(visits, Math.abs(s) < blend ? "inside the core" : "plane");
            verdicts.check(Math.abs(s) < blend ? "inside the core" : "plane",
                    pullsToward(fp, normal.scale(-s), m, Math.min(1, Math.abs(s) / blend)),
                    at + " shape plane s " + s + " p " + pp + " force " + fp);

            // The slope, for every shape, on pairs a fraction of the blend apart, near the singular set.
            for (GravitySource shape : new GravitySource[]{uniform, radial, line, plane}) {
                Vec3d p = anchor.add(randomUnit(rnd).scale(rnd.nextDouble() * 2 * blend));
                Vec3d q = p.add(randomUnit(rnd).scale(rnd.nextDouble() * blend / 3));
                double change = len(shape.force(p).subtract(shape.force(q)));
                double bound = Math.abs(m) * (shape == uniform ? len(dir) : 1) / blend * dist(p, q);
                verdicts.check("slope", change <= bound * (1 + SLOPE_SLACK) + FORCE_TOLERANCE,
                        at + " " + shape + " p " + p + " q " + q + " change " + change + " bound " + bound);
            }
        }

        requireVisited(visits, "uniform", "radial", "line", "plane", "inside the core");
        verdicts.assertAll();
    }

    /** INV-GRV-03: the resultant is the coverage-weighted vector sum — forces add — and never jumps. */
    @Pins("INV-GRV-03")
    @Regions(of = "INV-GRV-03", value = {"no source", "one source", "two overlapping in opposite directions",
            "across an edge", "outside every region"})
    @RedWitness(verdict = "outside every region", member = "GravityField#resultant",
            at = "Vec3d c = source.contribution(p);", replacedBy = "Vec3d c = source.force(p);",
            fails = "INV-GRV-03 outside every region", on = "2026-10-19")
    @RedWitness(verdict = "overlap adds", member = "GravityField#resultant", at = "x += c.x;",
            replacedBy = "x = c.x;", fails = "INV-GRV-03 overlap adds", on = "2026-10-19")
    @RedWitness(verdict = "jump", member = "GravitySource#coverage", at = "return t * t * (3 - 2 * t);",
            replacedBy = "return 1;", fails = "INV-GRV-03 jump", on = "2026-10-19")
    @Test
    public void theResultantIsTheWeightedSumAndNeverJumps() {
        Random rnd = new Random(SEED + 2);
        Verdicts verdicts = new Verdicts("INV-GRV-03", "no source", "outside every region", "overlap adds",
                "one source", "order", "jump");
        Map<String, Integer> visits = new LinkedHashMap<>();
        int changingSteps = 0;

        for (int i = 0; i < CASES; i++) {
            String at = "case " + i;

            // No source: nothing, anywhere.
            Vec3d anywhere = randomPoint(rnd, 100);
            count(visits, "no source");
            Vec3d none = GravityField.resultant(Collections.<GravitySource>emptyList(), anywhere);
            verdicts.check("no source", none.equals(Vec3d.ZERO), at + " p " + anywhere + " resultant " + none);

            // Two uniform fields of opposite direction whose boxes overlap.
            AxisAlignedBB a = randomBox(rnd);
            double blendA = randomBlend(rnd), blendB = randomBlend(rnd);
            Vec3d va = randomUnit(rnd).scale(0.1 + rnd.nextDouble() * 3);
            Vec3d vb = va.scale(-(0.1 + rnd.nextDouble() * 2));
            Vec3d overlapCentre = pointAtDepth(rnd, a, rnd.nextDouble() * 2);
            if (overlapCentre == null) {
                overlapCentre = a.getCenter();
            }
            AxisAlignedBB b = new AxisAlignedBB(overlapCentre, overlapCentre)
                    .grow(0.5 + rnd.nextDouble() * 15, 0.5 + rnd.nextDouble() * 15, 0.5 + rnd.nextDouble() * 15);
            GravitySource sa = GravitySource.uniform(va, a, blendA);
            GravitySource sb = GravitySource.uniform(vb, b, blendB);
            List<GravitySource> pair = new ArrayList<>();
            pair.add(sa);
            pair.add(sb);
            String pairAt = at + " A " + va + " in " + a + " blend " + blendA + "; B " + vb + " in " + b
                    + " blend " + blendB;
            double scale = len(va) + len(vb);

            // Deep inside both: the forces add, and partly cancel.
            Vec3d both = pointAtDepth(rnd, a.intersect(b), Math.max(blendA, blendB) * (1 + rnd.nextDouble()));
            if (both != null && depth(a, both) >= blendA && depth(b, both) >= blendB) {
                count(visits, "two overlapping in opposite directions");
                Vec3d got = GravityField.resultant(pair, both);
                verdicts.check("overlap adds", near(got, va.add(vb), scale),
                        pairAt + " p " + both + " resultant " + got + " expected " + va.add(vb));
            }

            // Deep inside one alone: that one's force.
            Vec3d onlyA = pointAtDepth(rnd, a, blendA * (1 + rnd.nextDouble()));
            if (onlyA != null && !b.contains(onlyA) && !onSurface(b, onlyA)) {
                count(visits, "one source");
                Vec3d got = GravityField.resultant(pair, onlyA);
                verdicts.check("one source", near(got, va, scale), pairAt + " p " + onlyA + " resultant " + got);
            }

            // Outside both: nothing.
            Vec3d out = pointOutside(rnd, a.union(b), 1);
            count(visits, "outside every region");
            Vec3d gotOut = GravityField.resultant(pair, out);
            verdicts.check("outside every region", gotOut.equals(Vec3d.ZERO),
                    pairAt + " p " + out + " resultant " + gotOut);

            // A mixed set of every shape around the pair, in two orders, and the slope along short steps.
            List<GravitySource> mixed = new ArrayList<>(pair);
            double lipschitz = 3 * len(va) / blendA + 3 * len(vb) / blendB;
            double magnitudes = scale;
            for (int k = 0, n = rnd.nextInt(3); k < n; k++) {
                double m = (rnd.nextDouble() * 2 - 1) * 3;
                double blend = randomBlend(rnd);
                AxisAlignedBB box = randomBoxAround(rnd, overlapCentre);
                Vec3d anchor = overlapCentre.add(randomUnit(rnd).scale(rnd.nextDouble() * 4));
                Vec3d dir = randomUnit(rnd);
                switch (rnd.nextInt(3)) {
                    case 0:
                        mixed.add(GravitySource.radial(anchor, m, box, blend));
                        break;
                    case 1:
                        mixed.add(GravitySource.towardLine(anchor, dir, m, box, blend));
                        break;
                    default:
                        mixed.add(GravitySource.towardPlane(anchor, dir, m, box, blend));
                        break;
                }
                lipschitz += 3 * Math.abs(m) / blend;
                magnitudes += Math.abs(m);
            }
            List<GravitySource> reversed = new ArrayList<>(mixed);
            Collections.reverse(reversed);
            Vec3d p = overlapCentre.add(randomUnit(rnd).scale(rnd.nextDouble() * 20));
            Vec3d forward = GravityField.resultant(mixed, p), backward = GravityField.resultant(reversed, p);
            verdicts.check("order", near(forward, backward, magnitudes),
                    pairAt + " p " + p + " " + forward + " vs reversed " + backward);
            // The walk starts beside one region's surface, where a step is most likely to cross an edge.
            p = pointOnSurface(rnd, mixed.get(rnd.nextInt(mixed.size())).region())
                    .add(randomUnit(rnd).scale(rnd.nextDouble() * 0.5));
            for (int k = 0; k < 6; k++) {
                Vec3d q = p.add(randomUnit(rnd).scale(rnd.nextDouble() * 0.25));
                Vec3d gp = GravityField.resultant(mixed, p), gq = GravityField.resultant(mixed, q);
                double change = len(gp.subtract(gq));
                double bound = lipschitz * dist(p, q);
                if (crossesAnEdge(mixed, p, q)) {
                    count(visits, "across an edge");
                }
                if (change > 0) {
                    changingSteps++;
                }
                verdicts.check("jump", change <= bound * (1 + SLOPE_SLACK) + FORCE_TOLERANCE * magnitudes,
                        pairAt + " +" + (mixed.size() - 2) + " shaped, p " + p + " q " + q + " change " + change
                                + " bound " + bound);
                p = q;
            }
        }

        requireVisited(visits, "no source", "one source", "two overlapping in opposite directions",
                "across an edge", "outside every region");
        assertTrue("arrangement: the jump law must be loaded — steps along which the resultant changed: "
                + changingSteps, changingSteps >= MIN_VISITS);
        verdicts.assertAll();
    }

    /**
     * Each body class the law is asked about, the pull vanilla's own update gives it in one g — the literal at
     * {@code build/rfg/minecraft-src} of the class named, or of the superclass whose update it runs — and the
     * region of INV-GRV-05 it stands in. Subclasses are included so the law is asked of what a world actually
     * spawns, not only of the class a table names.
     */
    private static java.util.List<Object[]> vanillaPulls() {
        return java.util.Arrays.asList(
                    // EntityItem / EntityMinecart / EntityFallingBlock / EntityTNTPrimed: motionY -= 0.03999999910593033D
                    new Object[]{net.minecraft.entity.item.EntityItem.class, 0.03999999910593033D, "cargo"},
                    new Object[]{net.minecraft.entity.item.EntityMinecartChest.class, 0.03999999910593033D, "cargo"},
                    new Object[]{net.minecraft.entity.item.EntityFallingBlock.class, 0.03999999910593033D, "cargo"},
                    new Object[]{net.minecraft.entity.item.EntityTNTPrimed.class, 0.03999999910593033D, "cargo"},
                    // EntityBoat#updateMotion: d1 = -0.03999999910593033D
                    new Object[]{net.minecraft.entity.item.EntityBoat.class, 0.03999999910593033D, "cargo"},
                    // EntityArrow#onUpdate: motionY -= 0.05000000074505806D
                    new Object[]{net.minecraft.entity.projectile.EntityTippedArrow.class, 0.05000000074505806D, "arrow"},
                    new Object[]{net.minecraft.entity.projectile.EntitySpectralArrow.class, 0.05000000074505806D, "arrow"},
                    // EntityThrowable#getGravityVelocity: 0.03F
                    new Object[]{net.minecraft.entity.projectile.EntitySnowball.class, (double) 0.03F, "throwable"},
                    new Object[]{net.minecraft.entity.item.EntityEnderPearl.class, (double) 0.03F, "throwable"},
                    // EntityPotion#getGravityVelocity: 0.05F; EntityExpBottle#getGravityVelocity: 0.07F
                    new Object[]{net.minecraft.entity.projectile.EntityPotion.class, (double) 0.05F, "heavy throwable"},
                    new Object[]{net.minecraft.entity.item.EntityExpBottle.class, (double) 0.07F, "heavy throwable"},
                    // EntityXPOrb#onUpdate: motionY -= 0.029999999329447746D
                    new Object[]{net.minecraft.entity.item.EntityXPOrb.class, 0.029999999329447746D, "experience orb"},
                    // EntityFishHook#onUpdate: motionY -= 0.03D
                    new Object[]{net.minecraft.entity.projectile.EntityFishHook.class, 0.03D, "fishing hook"},
                    // EntityLlamaSpit#onUpdate: motionY -= 0.05999999865889549D
                    new Object[]{net.minecraft.entity.projectile.EntityLlamaSpit.class, 0.05999999865889549D, "llama spit"},
                    // No motionY -= in their updates: they fly straight, or by their own acceleration fields.
                    new Object[]{net.minecraft.entity.projectile.EntityLargeFireball.class, 0D, "weightless"},
                    new Object[]{net.minecraft.entity.projectile.EntityWitherSkull.class, 0D, "weightless"},
                    new Object[]{net.minecraft.entity.item.EntityFireworkRocket.class, 0D, "weightless"},
                    new Object[]{net.minecraft.entity.item.EntityEnderEye.class, 0D, "weightless"});
    }

    /** INV-GRV-05: a body is pulled per g as vanilla pulls its class in one g, and not at all if vanilla does not. */
    @Pins("INV-GRV-05")
    @Regions(of = "INV-GRV-05", value = {"cargo", "arrow", "throwable", "heavy throwable", "experience orb",
            "fishing hook", "llama spit", "weightless"})
    @RedWitness(member = "BodyPull#perG", at = "EntityXPOrb.class.isAssignableFrom(type)", replacedBy = "false",
            fails = "INV-GRV-05", on = "2026-10-19")
    @RedWitness(member = "BodyPull#perG", at = "return 0.05F;", replacedBy = "return 0.03F;",
            fails = "INV-GRV-05", on = "2026-10-19")
    @Test
    public void everyBodyIsPulledAsVanillaPullsItsClass() {
        Map<String, Integer> visits = new LinkedHashMap<>();
        StringBuilder wrong = new StringBuilder();
        for (Object[] row : vanillaPulls()) {
            @SuppressWarnings("unchecked")
            Class<? extends net.minecraft.entity.Entity> type = (Class<? extends net.minecraft.entity.Entity>) row[0];
            double vanilla = (Double) row[1];
            count(visits, (String) row[2]);
            double pull = dev.stannismod.stellurgy.gravity.BodyPull.perG(type);
            if (pull != vanilla) {
                wrong.append(type.getSimpleName()).append(" pulled ").append(pull).append(" per g, vanilla gives ")
                        .append(vanilla).append("; ");
            }
        }
        for (String region : new String[]{"cargo", "arrow", "throwable", "heavy throwable", "experience orb",
                "fishing hook", "llama spit", "weightless"}) {
            assertTrue("arrangement: region '" + region + "' has no class in the list — " + visits,
                    visits.containsKey(region));
        }

        assertTrue("INV-GRV-05: every body must be pulled per g exactly as vanilla pulls its class: " + wrong,
                wrong.length() == 0);
    }

    // ---- the experiment's own geometry: depth from faces, axes by cross products ----

    /** How far {@code p} lies inside {@code box}, from its nearest face; negative or zero when it does not. */
    private static double depth(AxisAlignedBB box, Vec3d p) {
        return Math.min(Math.min(Math.min(p.x - box.minX, box.maxX - p.x), Math.min(p.y - box.minY, box.maxY - p.y)),
                Math.min(p.z - box.minZ, box.maxZ - p.z));
    }

    private static boolean onSurface(AxisAlignedBB box, Vec3d p) {
        return depth(box, p) == 0;
    }

    /** A point of {@code box} at exactly {@code d} from its nearest face, or null when the box is too thin. */
    private static Vec3d pointAtDepth(Random rnd, AxisAlignedBB box, double d) {
        if (box == null || box.maxX - box.minX < 2 * d || box.maxY - box.minY < 2 * d || box.maxZ - box.minZ < 2 * d) {
            return null;
        }
        double x = box.minX + d + rnd.nextDouble() * (box.maxX - box.minX - 2 * d);
        double y = box.minY + d + rnd.nextDouble() * (box.maxY - box.minY - 2 * d);
        double z = box.minZ + d + rnd.nextDouble() * (box.maxZ - box.minZ - 2 * d);
        switch (rnd.nextInt(6)) {
            case 0: x = box.minX + d; break;
            case 1: x = box.maxX - d; break;
            case 2: y = box.minY + d; break;
            case 3: y = box.maxY - d; break;
            case 4: z = box.minZ + d; break;
            default: z = box.maxZ - d; break;
        }
        Vec3d p = new Vec3d(x, y, z);
        return depth(box, p) > d * (1 + 1e-9) + 1e-12 || depth(box, p) < d * (1 - 1e-9) - 1e-12 ? null : p;
    }

    private static Vec3d pointOnSurface(Random rnd, AxisAlignedBB box) {
        double x = box.minX + rnd.nextDouble() * (box.maxX - box.minX);
        double y = box.minY + rnd.nextDouble() * (box.maxY - box.minY);
        double z = box.minZ + rnd.nextDouble() * (box.maxZ - box.minZ);
        switch (rnd.nextInt(6)) {
            case 0: x = box.minX; break;
            case 1: x = box.maxX; break;
            case 2: y = box.minY; break;
            case 3: y = box.maxY; break;
            case 4: z = box.minZ; break;
            default: z = box.maxZ; break;
        }
        return new Vec3d(x, y, z);
    }

    /** A point outside {@code box}, between a hair and {@code reach} plus a few blocks beyond a face. */
    private static Vec3d pointOutside(Random rnd, AxisAlignedBB box, double reach) {
        Vec3d s = pointOnSurface(rnd, box);
        double beyond = 1e-6 + rnd.nextDouble() * (reach + 3);
        if (s.x == box.minX) return s.addVector(-beyond, 0, 0);
        if (s.x == box.maxX) return s.addVector(beyond, 0, 0);
        if (s.y == box.minY) return s.addVector(0, -beyond, 0);
        if (s.y == box.maxY) return s.addVector(0, beyond, 0);
        if (s.z == box.minZ) return s.addVector(0, 0, -beyond);
        return s.addVector(0, 0, beyond);
    }

    private static boolean crossesAnEdge(List<GravitySource> sources, Vec3d p, Vec3d q) {
        for (GravitySource s : sources) {
            AxisAlignedBB box = s.region();
            if ((depth(box, p) > 0) != (depth(box, q) > 0)) {
                return true;
            }
        }
        return false;
    }

    private static double distanceToAxis(Vec3d p, Vec3d anchor, Vec3d axis) {
        return len(p.subtract(anchor).crossProduct(axis));
    }

    /**
     * Whether {@code f} points along {@code toward} (against it for a negative magnitude) with length
     * |m|·fraction: parallel by its cross product, the right way by its dot, the right length.
     */
    private static boolean pullsToward(Vec3d f, Vec3d toward, double m, double fraction) {
        double expected = Math.abs(m) * fraction;
        double tol = FORCE_TOLERANCE * 1e3 * Math.max(1, Math.abs(m));
        if (Math.abs(len(f) - expected) > tol) {
            return false;
        }
        if (expected <= tol || len(toward) == 0) {
            return true;
        }
        Vec3d unit = unit(toward);
        return len(f.crossProduct(unit)) <= tol && Math.signum(f.dotProduct(unit)) == Math.signum(m);
    }

    /** Lengths to double precision: {@code Vec3d}'s own take a float square root, 1e-7 off. */
    private static double len(Vec3d v) {
        return Math.sqrt(v.x * v.x + v.y * v.y + v.z * v.z);
    }

    private static Vec3d unit(Vec3d v) {
        return v.scale(1 / len(v));
    }

    private static double dist(Vec3d a, Vec3d b) {
        return len(a.subtract(b));
    }

    private static boolean near(Vec3d a, Vec3d b, double scale) {
        return len(a.subtract(b)) <= FORCE_TOLERANCE * Math.max(1, scale);
    }

    // ---- generators ----

    private static AxisAlignedBB randomBox(Random rnd) {
        Vec3d c = randomPoint(rnd, 50);
        return new AxisAlignedBB(c, c).grow(0.25 + rnd.nextDouble() * 20, 0.25 + rnd.nextDouble() * 20,
                0.25 + rnd.nextDouble() * 20);
    }

    private static AxisAlignedBB randomBoxAround(Random rnd, Vec3d c) {
        return new AxisAlignedBB(c, c).offset(randomUnit(rnd).scale(rnd.nextDouble() * 5))
                .grow(1 + rnd.nextDouble() * 10, 1 + rnd.nextDouble() * 10, 1 + rnd.nextDouble() * 10);
    }

    /** A blend width from 0.05 to 8 blocks, spread evenly in its logarithm. */
    private static double randomBlend(Random rnd) {
        return 0.05 * Math.pow(160, rnd.nextDouble());
    }

    private static Vec3d randomPoint(Random rnd, double reach) {
        return new Vec3d((rnd.nextDouble() * 2 - 1) * reach, (rnd.nextDouble() * 2 - 1) * reach,
                (rnd.nextDouble() * 2 - 1) * reach);
    }

    private static Vec3d randomUnit(Random rnd) {
        Vec3d v;
        do {
            v = randomPoint(rnd, 1);
        } while (len(v) < 0.1 || len(v) > 1);
        return unit(v);
    }

    private static Vec3d perpendicularUnit(Random rnd, Vec3d unit) {
        Vec3d v;
        do {
            v = randomUnit(rnd).crossProduct(unit);
        } while (len(v) < 0.1);
        return unit(v);
    }

    private static void count(Map<String, Integer> visits, String region) {
        visits.merge(region, 1, Integer::sum);
    }

    /** INV-GRV-06: all direction regions, translated coordinates, scale extremes and a two-turn history. */
    @Pins("INV-GRV-06")
    @Regions(of = "INV-GRV-06", value = {"unchanged down", "oblique down", "antipodal down", "zero resultant",
            "translated anchors", "extreme finite magnitude", "invalid input"})
    @RedWitness(member = "BodyFrame#alignedToResultantG", at = "change.mul(rotationToHost)", replacedBy = "rotationToHost",
            fails = "body down must follow the nonzero resultant", on = "2026-12-08")
    @RedWitness(member = "BodyFrame#alignedToResultantG", at = "if (sine <= crossRoundoff)", replacedBy = "if (sine == 0.0)",
            fails = "body down must follow the nonzero resultant", on = "2026-12-08")
    @RedWitness(member = "BodyFrame#alignedToResultantG", at = "if (scale == 0.0) return this;",
            replacedBy = "if (scale == 0.0) return new BodyFrame(bodyAnchorBlocks, hostAnchorBlocks, Quat.IDENTITY);",
            fails = "zero resultant must retain the previous frame", on = "2026-12-08")
    @RedWitness(member = "BodyFrame#bodyPointInHostBlocks", at = "bodyPointBlocks.subtract(bodyAnchorBlocks)", replacedBy = "bodyPointBlocks",
            fails = "point mapping must use both anchors and the stated rotation", on = "2026-12-08")
    @RedWitness(member = "BodyFrame#BodyFrame", at = "this.rotationToHost = unit(rotationToHost);", replacedBy = "this.rotationToHost = rotationToHost;",
            fails = "frame rotation must stay unit for finite nonzero input", on = "2026-12-08")
    @RedWitness(member = "BodyFrame#unit", at = "if (scale == 0.0) throw new IllegalArgumentException(\"a body frame requires a nonzero rotation\");",
            replacedBy = "if (scale == 0.0) return Quat.IDENTITY;",
            fails = "invalid frame data must be refused instead of becoming a plausible frame", on = "2026-12-08")
    @Test
    public void aBodyFrameIsRigidAndTransportsItsDownAlongTheResultant() {
        int aligned = 0, oblique = 0, antipodal = 0, zero = 0, translated = 0, extreme = 0;
        for (int degrees = 0; degrees < 360; degrees += 15) {
            double a = Math.toRadians(degrees), n = Math.sqrt(14);
            Vec3d axis = new Vec3d(1 / n, 2 / n, 3 / n);
            BodyFrame frame = new BodyFrame(new Vec3d(28000000, 150, -28000000),
                    new Vec3d(-12345, 71, 6789), Quat.fromAxisAngle(axis.x, axis.y, axis.z, degrees));
            verifyRigidBodyFrame(frame, axis, a);
            translated++;
            Vec3d up = frame.bodyDirectionInHost(new Vec3d(0, 1, 0));
            verifyFrameDown(frame.alignedToResultantG(up.scale(-1)), up.scale(-1), "unchanged down");
            aligned++;
            BodyFrame reversed = frame.alignedToResultantG(up);
            verifyFrameDown(reversed, up, "antipodal down");
            assertFrameVector("an antipodal frame must retain its previous right axis",
                    frame.bodyDirectionInHost(new Vec3d(1, 0, 0)), reversed.bodyDirectionInHost(new Vec3d(1, 0, 0)), 1e-12);
            antipodal++;
            BodyFrame floated = frame.alignedToResultantG(Vec3d.ZERO);
            assertFrameVector("zero resultant must retain the previous frame", up,
                    floated.bodyDirectionInHost(new Vec3d(0, 1, 0)), 1e-12);
            zero++;
            verifyFrameDown(frame.alignedToResultantG(new Vec3d(2, -3, 5)), new Vec3d(2, -3, 5), "oblique down");
            oblique++;
            for (double magnitude : new double[]{Double.MIN_VALUE, 1e-300, 1, 1e300}) {
                for (int sign : new int[]{-1, 1}) {
                    Vec3d force = new Vec3d(sign * magnitude, 0, 0);
                    verifyFrameDown(frame.alignedToResultantG(force), new Vec3d(sign, 0, 0), "finite magnitude " + magnitude);
                    extreme++;
                }
            }
        }
        // A stateful transport must agree on every step, not only after the final revolution.
        BodyFrame transported = new BodyFrame(Vec3d.ZERO, Vec3d.ZERO, Quat.IDENTITY);
        for (int step = 0; step <= 1440; step++) {
            double angle = step * Math.PI / 360;
            Vec3d force = new Vec3d(Math.sin(angle), -Math.cos(angle), 0);
            transported = transported.alignedToResultantG(force);
            verifyFrameDown(transported, force, "two-turn history at " + step);
            assertFrameVector("transport must not add twist while following a planar gradient",
                    new Vec3d(Math.cos(angle), Math.sin(angle), 0),
                    transported.bodyDirectionInHost(new Vec3d(1, 0, 0)), 1e-12);
        }
        verifyFrameDown(new BodyFrame(Vec3d.ZERO, Vec3d.ZERO, new Quat(Double.MIN_VALUE, 0, 0, 0)),
                new Vec3d(0, -1, 0), "subnormal nonzero quaternion");
        verifyFrameDown(new BodyFrame(Vec3d.ZERO, Vec3d.ZERO, new Quat(0, 1e300, 0, 0)),
                new Vec3d(0, 1, 0), "large nonzero quaternion");
        verifyFrameDown(new BodyFrame(Vec3d.ZERO, Vec3d.ZERO, Quat.IDENTITY)
                .alignedToResultantG(new Vec3d(Double.MIN_VALUE, 1, 0)),
                new Vec3d(Double.MIN_VALUE, 1, 0), "near antipode with subnormal cross product");
        for (double lateral : new double[]{1e-16, 1e-14, 1e-10, -1e-16, -1e-14, -1e-10}) {
            Vec3d force = new Vec3d(lateral, 1, 0);
            verifyFrameDown(new BodyFrame(Vec3d.ZERO, Vec3d.ZERO, Quat.IDENTITY).alignedToResultantG(force),
                    force, "both sides of the antipodal roundoff envelope " + lateral);
        }
        requireInvalidFrame(() -> new BodyFrame(Vec3d.ZERO, Vec3d.ZERO, new Quat(0, 0, 0, 0)));
        requireInvalidFrame(() -> new BodyFrame(Vec3d.ZERO, Vec3d.ZERO, null));
        requireInvalidFrame(() -> new BodyFrame(Vec3d.ZERO, Vec3d.ZERO, new Quat(Double.NaN, 0, 0, 0)));
        requireInvalidFrame(() -> new BodyFrame(null, Vec3d.ZERO, Quat.IDENTITY));
        requireInvalidFrame(() -> new BodyFrame(Vec3d.ZERO, new Vec3d(Double.POSITIVE_INFINITY, 0, 0), Quat.IDENTITY));
        requireInvalidFrame(() -> transportedFrameWithInvalidForce(new Vec3d(Double.NaN, 0, 0)));
        requireInvalidFrame(() -> transportedFrameWithInvalidForce(new Vec3d(0, Double.NEGATIVE_INFINITY, 0)));
        requireInvalidFrame(() -> transportedFrameWithInvalidForce(null));
        assertTrue("all 24 initial attitudes must visit every ordinary frame region",
                aligned == 24 && oblique == 24 && antipodal == 24 && zero == 24 && translated == 24);
        assertTrue("both signs of all four force scales must be exercised at every attitude", extreme == 24 * 4 * 2);
    }

    private static void transportedFrameWithInvalidForce(Vec3d force) {
        new BodyFrame(Vec3d.ZERO, Vec3d.ZERO, Quat.IDENTITY).alignedToResultantG(force);
    }

    private static void requireInvalidFrame(Runnable operation) {
        try {
            operation.run();
            fail("invalid frame data must be refused instead of becoming a plausible frame");
        } catch (IllegalArgumentException expected) {
            // The refusal is the contract; an unrelated runtime exception must still fail.
        }
    }

    private static void verifyFrameDown(BodyFrame frame, Vec3d force, String region) {
        Quat rotation = frame.rotationToHost();
        double norm = rotation.w * rotation.w + rotation.x * rotation.x + rotation.y * rotation.y + rotation.z * rotation.z;
        assertTrue("frame rotation must stay unit for finite nonzero input: " + region, Math.abs(norm - 1) <= 1e-12);
        double scale = Math.max(Math.abs(force.x), Math.max(Math.abs(force.y), Math.abs(force.z)));
        Vec3d scaled = force.scale(1 / scale);
        double length = Math.sqrt(scaled.dotProduct(scaled));
        assertFrameVector("body down must follow the nonzero resultant: " + region,
                scaled.scale(1 / length), frame.bodyDirectionInHost(new Vec3d(0, -1, 0)), 1e-12);
    }

    private static void verifyRigidBodyFrame(BodyFrame frame, Vec3d axis, double angle) {
        Vec3d offset = new Vec3d(0.75, -1.25, 2.5);
        Vec3d turned = offset.scale(Math.cos(angle)).add(axis.crossProduct(offset).scale(Math.sin(angle)))
                .add(axis.scale(axis.dotProduct(offset) * (1 - Math.cos(angle))));
        Vec3d input = new Vec3d(28000000.75, 148.75, -27999997.5);
        Vec3d mapped = frame.bodyPointInHostBlocks(input);
        double pointBound = 32 * Math.ulp(28000000.0);
        assertFrameVector("point mapping must use both anchors and the stated rotation",
                new Vec3d(-12345, 71, 6789).add(turned), mapped, pointBound);
        assertFrameVector("point mapping must have a rigid inverse", input, frame.hostPointInBodyBlocks(mapped), pointBound);
        assertFrameVector("direction mapping must omit anchor translation", turned, frame.bodyDirectionInHost(offset), 1e-12);
        assertFrameVector("direction mapping must have a rigid inverse", offset,
                frame.hostDirectionInBody(frame.bodyDirectionInHost(offset)), 1e-12);
        Vec3d x = frame.bodyDirectionInHost(new Vec3d(1, 0, 0));
        Vec3d y = frame.bodyDirectionInHost(new Vec3d(0, 1, 0));
        Vec3d z = frame.bodyDirectionInHost(new Vec3d(0, 0, 1));
        assertFrameVector("a body frame must preserve handedness", z, x.crossProduct(y), 1e-12);
    }

    private static void assertFrameVector(String message, Vec3d expected, Vec3d actual, double tolerance) {
        assertTrue(message + ": expected=" + expected + " actual=" + actual,
                Math.abs(expected.x - actual.x) <= tolerance && Math.abs(expected.y - actual.y) <= tolerance
                        && Math.abs(expected.z - actual.z) <= tolerance);
    }

    private static void requireVisited(Map<String, Integer> visits, String... regions) {
        for (String region : regions) {
            int n = visits.getOrDefault(region, 0);
            assertTrue("arrangement: region '" + region + "' visited " + n + " times, fewer than " + MIN_VISITS
                    + " — " + visits, n >= MIN_VISITS);
        }
    }

    /**
     * The first failure of each verdict, asserted after the sweep in the order the verdicts were named,
     * so a break that reddens several still names first the one it was aimed at.
     */
    private static final class Verdicts {
        private final String anchor;
        private final Map<String, String> firstFailure = new LinkedHashMap<>();

        Verdicts(String anchor, String... order) {
            this.anchor = anchor;
            for (String verdict : order) {
                firstFailure.put(verdict, null);
            }
        }

        void check(String verdict, boolean holds, String detail) {
            if (!firstFailure.containsKey(verdict)) {
                throw new IllegalArgumentException("unnamed verdict " + verdict);
            }
            if (!holds && firstFailure.get(verdict) == null) {
                firstFailure.put(verdict, detail);
            }
        }

        void assertAll() {
            for (Map.Entry<String, String> e : firstFailure.entrySet()) {
                if (e.getValue() != null) {
                    fail(anchor + " " + e.getKey() + ": " + e.getValue());
                }
            }
        }
    }
}
