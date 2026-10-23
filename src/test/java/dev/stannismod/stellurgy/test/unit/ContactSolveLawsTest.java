package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import org.joml.Matrix3d;
import org.joml.Matrix3dc;
import org.joml.Vector3d;
import org.junit.Test;
import org.valkyrienskies.mod.common.collision.ContactIslands;
import org.valkyrienskies.mod.common.collision.ContactSolve;
import org.valkyrienskies.mod.common.collision.WorldPhysicsCollider;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Supplier;

import static org.junit.Assert.assertTrue;

/**
 * The LAWS of the physics substrate's contact solve ({@code valkyrienskies} INV-VSK-14 to INV-VSK-16, INV-VSK-24 to
 * INV-VSK-26, INV-VSK-28): when a contact bounces, that a hull standing on its support stays where it stands, that
 * two hulls push each other apart and keep their momentum, that a stack of hulls is solved as one, how many passes a
 * solve is given, and what supports a hull.
 *
 * <p>The subject is {@link ContactSolve#solve} and {@link ContactSolve#restitutionThreshold}, called as the
 * collider calls them: the contacts of a step, each carrying over the push the same contact ended the previous
 * step with, visited in a shuffled order. What is NOT production here, and is the experiment's own: the hull
 * (a box of declared mass and inertia), its contact points on its underside, and gravity added to its velocity
 * once per step — the stimulus. Positions are not integrated: the contacts keep the depth they were given, so
 * a step is the same question asked again with the answer the last one left behind.</p>
 *
 * <p>Not seen: the narrow phase that finds the contacts and their depths, the threads, and the integrator
 * ({@code WorldPhysicsCollider}, {@code PhysicsCalculations}). A real hull on a real pad is the harness's
 * ({@code TierTwoCraftFlightModelGroupTest#anAssembledShipStaysWhereItWasBuilt}).</p>
 */
public class ContactSolveLawsTest {

    /** A constant: the engine's step, 1/60 of an engine second ({@code VSConfig.getTimeSimulatedPerTick}). */
    private static final double DT = 1.0D / 60.0D;

    /** A constant: the engine's standard gravity, blocks per engine second² ({@code PhysicsUnits.ENGINE_GRAVITY}). */
    private static final double G = dev.stannismod.stellurgy.integration.vs.PhysicsUnits.ENGINE_GRAVITY;

    /**
     * A constant: the passes the collider gives the solve of one hull on terrain — its island's ceiling at a mass
     * ratio of one ({@link ContactSolve#passCeiling}); these laws run every one of them, never stopping early, which
     * is INV-VSK-26's subject.
     */
    private static final int PASSES = ContactSolve.passCeiling(1.0D);

    /**
     * A constant: the hull, a 3 × 1 × 3 block slab of 9 tonnes — an experiment input; every verdict is a
     * velocity, which mass and size scale out of.
     */
    private static final double MASS = 9000.0D;

    /**
     * A constant: how deep the hull's underside sits in its support, blocks — an experiment input, of the order
     * a resting hull settles at (the engine's position correction pushes it out at twice its depth a second).
     */
    private static final double DEPTH = 0.002D;

    /**
     * A constant: "does not creep", from the contract — under one texture pixel (1/16 block) of drift in an
     * hour, so no velocity across the support above {@code (1/16) / 3600} blocks per engine second, and no turn
     * that moves the slab's farthest point that fast.
     */
    private static final double CREEP = (1.0D / 16.0D) / 3600.0D;

    /** A constant: one minute of steps at rest — 3 600 calls of the law, each judged. */
    private static final int MINUTE = 3600;

    /**
     * A constant: the sideways nudge, blocks per engine second — between what kinetic friction can take out in
     * one step ({@code 0.15·g·dt} = 0.08) and what the static cone can ({@code 0.74·g·dt} = 0.39), so only a
     * static cone stops it in a step.
     */
    private static final double NUDGE = 0.2D;

    /**
     * A constant: a contact solve answer of a bounce is {@code e × closing} up; "does not bounce" allows a hundredth of the
     * smallest bounce in the region, and "bounces" asks for the bounce to a hundredth of itself.
     */
    private static final double BOUNCE_SHARE = 0.01D;

    /** The slab's underside sample points, relative to its geometric centre: four under each of nine blocks. */
    private static List<Vector3d> underside() {
        List<Vector3d> points = new ArrayList<>();
        for (int bx = -1; bx <= 1; bx++) {
            for (int bz = -1; bz <= 1; bz++) {
                for (int sx = -1; sx <= 1; sx += 2) {
                    for (int sz = -1; sz <= 1; sz += 2) {
                        points.add(new Vector3d(bx + 0.25D * sx, -0.5D, bz + 0.25D * sz));
                    }
                }
            }
        }
        return points;
    }

    /** The slab's inverse inertia about its centre of mass (a solid 3 × 1 × 3 box). */
    private static Matrix3dc invInertia() {
        double ixx = MASS * (1.0D + 9.0D) / 12.0D;
        double iyy = MASS * (9.0D + 9.0D) / 12.0D;
        double izz = MASS * (9.0D + 1.0D) / 12.0D;
        return new Matrix3d(1.0D / ixx, 0, 0, 0, 1.0D / iyy, 0, 0, 0, 1.0D / izz);
    }

    /** The step's contacts, the points taken relative to {@code com}, each carrying what it ended last step with. */
    private static List<ContactSolve.Contact> contacts(Vector3d com, Map<ContactSolve.Key, ContactSolve.Contact> last,
                                                       Random order) {
        List<Vector3d> points = underside();
        List<ContactSolve.Contact> step = new ArrayList<>();
        for (int i = 0; i < points.size(); i++) {
            ContactSolve.Key key = new ContactSolve.Key(i, 0, ContactSolve.face(down()));
            ContactSolve.Contact c = new ContactSolve.Contact(key,
                    points.get(i).sub(com, new Vector3d()), down(), DEPTH);
            ContactSolve.Contact previous = last.get(key);
            if (previous != null) {
                c.carryOver(previous);
            }
            step.add(c);
        }
        Collections.shuffle(step, order);
        return step;
    }

    private static void step(List<ContactSolve.Contact> contacts, Vector3d v, Vector3d w, double gravity) {
        ContactSolve.solve(contacts, v, w, 1.0D / MASS, invInertia(),
                ContactSolve.restitutionThreshold(gravity, DT), WorldPhysicsCollider.COEFFICIENT_OF_RESTITUTION,
                WorldPhysicsCollider.KINETIC_FRICTION_COEFFICIENT, PASSES);
    }

    /** The fastest any point of the slab moves ACROSS the support (x, z) — linear plus the turn at its far corner. */
    private static double creep(Vector3d v, Vector3d w) {
        double across = Math.sqrt(v.x * v.x + v.z * v.z);
        double farthest = Math.sqrt(1.5D * 1.5D + 0.5D * 0.5D + 1.5D * 1.5D) + 0.5D;
        return across + w.length() * farthest;
    }

    /**
     * INV-VSK-15, at rest: a hull standing on its support stays where it stands, every step for a minute,
     * whatever order its contacts are visited in — with its centre of mass off the middle of its footprint, so
     * the contacts must carry it unequally and a solve that lets one of them take the weight turns it.
     */
    @Pins("INV-VSK-15")
    @Regions(of = "INV-VSK-15", value = {"at rest"})
    @RedWitness(member = "ContactSolve#solve",
            at = "double pushed = Math.max(0.0D, c.pushed + (normal - c.target) / c.normalInvMass);",
            replacedBy = "double pushed = c.pushed + Math.max(0.0D, (normal - c.target) / c.normalInvMass);",
            fails = "INV-VSK-15 at rest", on = "2026-10-19")
    @Test
    public void aHullAtRestOnItsSupportStaysWhereItStands() {
        standAMinute("at rest", new Vector3d());
    }

    /**
     * INV-VSK-15, nudged: the same hull, moving sideways at {@link #NUDGE} as it settles, stops in the step and
     * stays stopped — which only a static cone does: kinetic friction alone takes less than half of it a step.
     */
    @Pins("INV-VSK-15")
    @Regions(of = "INV-VSK-15", value = {"nudged"})
    @RedWitness(member = "ContactSolve#solve", at = "if (magnitude > STATIC_FRICTION_COEFFICIENT * c.pushed) {",
            replacedBy = "if (magnitude > 0.0D) {", fails = "INV-VSK-15 nudged", on = "2026-10-19")
    @Test
    public void aHullNudgedOnItsSupportStopsInTheStep() {
        standAMinute("nudged", new Vector3d(NUDGE, 0.0D, 0.0D));
    }

    /** A minute of steps of the off-centre slab on its support from {@code v}, the law judged after every one. */
    private static void standAMinute(String region, Vector3d v) {
        Vector3d com = new Vector3d(0.3D, 0.0D, -0.2D);
        Random order = new Random(823L);
        Vector3d w = new Vector3d();
        Map<ContactSolve.Key, ContactSolve.Contact> last = new HashMap<>();
        for (int s = 0; s < MINUTE; s++) {
            v.y -= G * DT;
            List<ContactSolve.Contact> contacts = contacts(com, last, order);
            step(contacts, v, w, G);
            last.clear();
            double carried = 0.0D;
            for (ContactSolve.Contact c : contacts) {
                last.put(c.key(), c);
                carried += c.pushed();
            }
            // The positive half of "stays where it stands": the support really carried the hull this step —
            // at least its weight over the step (to the rounding of a sum of 36 pushes, far inside a part in
            // 1e9), or it would be falling, not standing.
            requireRegion(region + ", step " + s + ": the contacts must carry the hull's weight, pushing "
                    + carried + " against " + MASS * G * DT, carried >= MASS * G * DT * (1.0D - 1.0e-9D));
            assertTrue("INV-VSK-15 " + region + ": step " + s + " leaves the hull moving across its support at "
                    + creep(v, w) + " blocks/s (v " + v + ", w " + w + "), above the creep bound " + CREEP,
                    creep(v, w) <= CREEP);
        }
    }

    /**
     * INV-VSK-14: a hull settling onto its support — arriving at two steps of gravity, the most a resting hull
     * brings (one step, and one more when a contact is found only once a point has sunk) — leaves without a
     * bounce; dropped onto it at four steps' worth it bounces at the coefficient of restitution; and where
     * gravity is weak, the engine's own slop of 0.5 still governs.
     */
    @Pins("INV-VSK-14")
    @Regions(of = "INV-VSK-14", value = {"settling", "dropped", "weak gravity"})
    @RedWitness(verdict = "INV-VSK-14 settling", member = "ContactSolve#restitutionThreshold",
            at = "3.0D * Math.abs(gravity) * dt", replacedBy = "0.0D", fails = "INV-VSK-14 settling",
            on = "2026-10-19")
    @RedWitness(verdict = "INV-VSK-14 dropped", member = "ContactSolve#solve",
            at = "double bounce = closing > restitutionThreshold ? restitution : 0.0D;",
            replacedBy = "double bounce = 0.0D;", fails = "INV-VSK-14 dropped", on = "2026-10-19")
    @RedWitness(verdict = "INV-VSK-14 weak gravity", member = "ContactSolve#restitutionThreshold",
            at = "Math.max(ENGINE_SLOP, 3.0D * Math.abs(gravity) * dt)", replacedBy = "3.0D * Math.abs(gravity) * dt",
            fails = "INV-VSK-14 weak gravity", on = "2026-10-19")
    @Test
    public void aHullSettlingOntoItsSupportDoesNotBounceAndOneDroppedOntoItDoes() {
        double e = WorldPhysicsCollider.COEFFICIENT_OF_RESTITUTION;
        double correction = ContactSolve.POSITION_CORRECTION * DEPTH;

        double settling = 2.0D * G * DT;
        double settled = after(settling, G);
        assertTrue("INV-VSK-14 settling: arriving at " + settling + " blocks/s under g " + G + " the hull leaves"
                        + " at " + settled + "; settling it leaves at its position correction " + correction,
                Math.abs(settled - correction) <= BOUNCE_SHARE * e * settling);

        double dropped = 4.0D * G * DT;
        double bounced = after(dropped, G);
        double expected = correction + e * (dropped + correction);
        assertTrue("INV-VSK-14 dropped: arriving at " + dropped + " blocks/s it must bounce to " + expected
                        + ", and left at " + bounced,
                Math.abs(bounced - expected) <= BOUNCE_SHARE * e * dropped);

        double weakG = G / 4.0D;
        double weakArrival = 0.45D;
        requireRegion("weak gravity: three steps of the weak field must lie below the arrival, and the arrival"
                + " below the engine's slop", 3.0D * weakG * DT < weakArrival && weakArrival < ContactSolve.ENGINE_SLOP);
        double weak = after(weakArrival, weakG);
        assertTrue("INV-VSK-14 weak gravity: arriving at " + weakArrival + " under g " + weakG + " the hull leaves at "
                        + weak + "; below the engine's slop it leaves at its position correction " + correction,
                Math.abs(weak - correction) <= BOUNCE_SHARE * e * weakArrival);
    }

    /**
     * INV-VSK-16: one point of the hull pushed against one face is ONE contact of the step however many world
     * blocks report it, and the solve answers the merged step as it answers every report.
     *
     * <p>The reports are laid as a floor makes them: each underside point of the centred slab reported by between
     * one and five world blocks — five being the blocks under and beside a resting hull block whose neighbourhood
     * reaches its point — each report the same point and face. Three regions: every report of a point at one depth;
     * a point's reports at several depths, the deepest reported LAST, so a merge that keeps whichever came first is
     * caught; and the points on the slab's +x edge pressed against a wall as well as the floor — two faces of one
     * point, two contacts.</p>
     *
     * <p>Two verdicts, per region and per arrival. The MERGE: the step holds one contact for each distinct point and
     * face the arrangement declared. The EQUIVALENCE: from each of three arrivals — settling at two steps of gravity,
     * dropped at four, and nudged sideways while settling — the hull's velocity and turn after the merged step is
     * solved to convergence equal those after every report is, to within the creep bound INV-VSK-15 is judged by: a
     * difference any larger is one a resting hull could show. Both sides are production's own solve; the comparison
     * is relative, and the solve is the quantity that cancels by design. The liveness half: both solves carried the
     * hull — at least its weight over the step was pushed — so neither side agrees by doing nothing.</p>
     *
     * <p>Not judged here: the collider's own eight passes, at which neither side has converged — what a hull does
     * there step after step is INV-VSK-15's; and the equivalence in the two-faces region, where the solve reaches no
     * conclusion at all (a hull pressed into a floor and a wall at once: its answer wanders by ~1e-2 blocks/s from 8 to
     * 16 000 passes, merged or not), so there only the merge is judged.</p>
     */
    @Pins("INV-VSK-16")
    @Regions(of = "INV-VSK-16", value = {"one depth", "several depths", "two faces"})
    @RedWitness(verdict = "INV-VSK-16 merge", member = "ContactSolve#equals",
            at = "return hull == k.hull && corner == k.corner && face == k.face;", replacedBy = "return this == k;",
            fails = "INV-VSK-16 merge", on = "2026-10-21")
    @RedWitness(verdict = "INV-VSK-16 equivalence", member = "ContactSolve#offer",
            at = "if (held == null || contact.depth > held.depth) {", replacedBy = "if (held == null) {",
            fails = "INV-VSK-16 equivalence", on = "2026-10-21")
    @Test
    public void aPointReportedByManyBlocksIsOneContact() {
        int judged = 0;
        judged += judgeTheMerge("one depth", false, false);
        judged += judgeTheMerge("several depths", true, false);
        judged += judgeTheMerge("two faces", false, true);
        requireRegion("three regions, three arrivals each, must each have been judged: " + judged, judged == 9);
    }

    /**
     * The step of {@link #aPointReportedByManyBlocksIsOneContact} in one region, from each of its three arrivals,
     * judged; answers how many arrivals were judged.
     */
    private static int judgeTheMerge(String region, boolean severalDepths, boolean wall) {
        Vector3d[] arrivals = {new Vector3d(0.0D, -2.0D * G * DT, 0.0D), new Vector3d(0.0D, -4.0D * G * DT, 0.0D),
                new Vector3d(NUDGE, -2.0D * G * DT, 0.0D)};
        int judged = 0;
        Supplier<List<ContactSolve.Contact>> everyReport = () -> reports(severalDepths, wall);
        Supplier<List<ContactSolve.Contact>> mergedStep = () -> {
            ContactSolve.StepContacts step = new ContactSolve.StepContacts();
            for (ContactSolve.Contact report : reports(severalDepths, wall)) {
                step.offer(report);
            }
            return step.contacts();
        };
        for (Vector3d arrival : arrivals) {
            List<ContactSolve.Contact> every = everyReport.get();
            List<ContactSolve.Contact> merged = mergedStep.get();
            // The arrangement's own count: 36 underside points against the floor, and the six on the +x edge
            // against the wall when there is one.
            int distinct = 36 + (wall ? 6 : 0);
            requireRegion(region + ": the reports must name some point more than once (" + every.size() + " reports of "
                    + distinct + " points and faces)", every.size() > distinct);
            assertTrue("INV-VSK-16 merge, " + region + ": " + every.size() + " reports of " + distinct
                    + " distinct points and faces left " + merged.size() + " contacts", merged.size() == distinct);

            judged++;
            if (wall) {
                // Against a floor and a wall at once the solve reaches no conclusion to compare: its answer to one
                // step wanders by ~1e-2 blocks/s however many passes it is given, merged or not (measured
                // 2026-10-21: 8 to 16 000 passes). Only the merge is judged here.
                continue;
            }
            double[] everyAnswer = converged(everyReport, arrival, region + ", every report");
            double[] mergedAnswer = converged(mergedStep, arrival, region + ", merged");
            double apart = apart(everyAnswer, mergedAnswer);
            assertTrue("INV-VSK-16 equivalence, " + region + ", arriving at " + arrival + ": the merged step leaves the"
                    + " hull at " + java.util.Arrays.toString(mergedAnswer) + ", every report at "
                    + java.util.Arrays.toString(everyAnswer) + " — " + apart + " blocks/s apart at its farthest point,"
                    + " above the creep bound " + CREEP, apart <= CREEP);
        }
        return judged;
    }

    /**
     * A constant: the passes a step is solved with to be CONVERGED — an experiment input. The law of INV-VSK-16 is
     * about what the solve concludes, and at the collider's own eight passes neither the merged step nor every report
     * has finished concluding (measured 2026-10-21 in this class: at eight passes the two answers to one fresh step
     * stood 3.5e-5 blocks/s apart, twice the creep bound). {@link #converged} checks that this many is enough, against
     * twice as many.
     */
    private static final int CONVERGED_PASSES = 2000;
    /**
     * The hull's velocity and turn, {@code [vx, vy, vz, wx, wy, wz]}, after a fresh {@code step} is solved to
     * convergence from {@code arrival}. Arranged, not judged: the answer must not move by more than a hundredth of
     * the creep bound when the passes are doubled, and the solve must have carried the hull, at least its weight over
     * the step — so no side agrees with the other by doing nothing.
     */
    private static double[] converged(Supplier<List<ContactSolve.Contact>> step, Vector3d arrival, String what) {
        double[] answer = solvedFresh(step, arrival, CONVERGED_PASSES);
        double[] longer = solvedFresh(step, arrival, 2 * CONVERGED_PASSES);
        requireRegion(what + ": the solve must have converged — doubling its passes moved its answer by "
                + apart(answer, longer), apart(answer, longer) <= CREEP / 100.0D);
        requireRegion(what + ": the solve must carry the hull, pushing at least its weight over the step ("
                + answer[6] + " against " + MASS * G * DT + ")", answer[6] >= MASS * G * DT);
        return answer;
    }

    /** {@link #converged}'s one solve: {@code [vx, vy, vz, wx, wy, wz, total push]}. */
    private static double[] solvedFresh(Supplier<List<ContactSolve.Contact>> step, Vector3d arrival, int passes) {
        List<ContactSolve.Contact> fresh = step.get();
        Vector3d v = new Vector3d(arrival);
        Vector3d w = new Vector3d();
        ContactSolve.solve(fresh, v, w, 1.0D / MASS, invInertia(), ContactSolve.restitutionThreshold(G, DT),
                WorldPhysicsCollider.COEFFICIENT_OF_RESTITUTION, WorldPhysicsCollider.KINETIC_FRICTION_COEFFICIENT,
                passes);
        return new double[]{v.x, v.y, v.z, w.x, w.y, w.z, pushed(fresh)};
    }

    /** How far apart two answers leave the slab's farthest point, blocks per engine second. */
    private static double apart(double[] a, double[] b) {
        double dv = Math.sqrt(square(a[0] - b[0]) + square(a[1] - b[1]) + square(a[2] - b[2]));
        double dw = Math.sqrt(square(a[3] - b[3]) + square(a[4] - b[4]) + square(a[5] - b[5]));
        return dv + dw * farthestPoint();
    }

    private static double square(double x) {
        return x * x;
    }

    /**
     * Fresh reports of the centred slab's step: each underside point {@code i} reported by {@code 1 + i % 5} world
     * blocks against the floor — at {@link #DEPTH}, or at {@code DEPTH × (1 + j)} for its {@code j}-th report when
     * {@code severalDepths} — and, with a {@code wall}, each point on the slab's +x edge reported twice against it.
     */
    private static List<ContactSolve.Contact> reports(boolean severalDepths, boolean wall) {
        List<Vector3d> points = underside();
        List<ContactSolve.Contact> out = new ArrayList<>();
        for (int i = 0; i < points.size(); i++) {
            // A key of its own for every report, as the collider makes one per report: one point and face are one
            // contact by the key's VALUE, never by sharing an object.
            for (int j = 0; j < 1 + i % 5; j++) {
                out.add(new ContactSolve.Contact(new ContactSolve.Key(i / 4, i % 4, ContactSolve.face(down())),
                        points.get(i), down(), severalDepths ? DEPTH * (1 + j) : DEPTH));
            }
            if (wall && points.get(i).x > 1.0D) {
                for (int j = 0; j < 2; j++) {
                    out.add(new ContactSolve.Contact(new ContactSolve.Key(i / 4, i % 4, ContactSolve.face(east())),
                            points.get(i), east(), DEPTH));
                }
            }
        }
        return out;
    }

    /** The total push a solved step's contacts applied. */
    private static double pushed(List<ContactSolve.Contact> contacts) {
        double total = 0.0D;
        for (ContactSolve.Contact c : contacts) {
            total += c.pushed();
        }
        return total;
    }

    /** The slab's farthest point from its centre, blocks: a corner of its 3 × 1 × 3 box. */
    private static double farthestPoint() {
        return Math.sqrt(1.5D * 1.5D + 0.5D * 0.5D + 1.5D * 1.5D);
    }

    /** A contact's axis against the floor: from the hull into the block under it. */
    private static Vector3d down() {
        return new Vector3d(0.0D, -1.0D, 0.0D);
    }

    /** A contact's axis against a wall on the slab's +x side. */
    private static Vector3d east() {
        return new Vector3d(1.0D, 0.0D, 0.0D);
    }

    /** The vertical speed the centred slab leaves with, arriving straight down at {@code closing} onto fresh contacts. */
    private static double after(double closing, double gravity) {
        Vector3d v = new Vector3d(0.0D, -closing, 0.0D);
        Vector3d w = new Vector3d();
        step(contacts(new Vector3d(), new HashMap<ContactSolve.Key, ContactSolve.Contact>(), new Random(14L)), v, w,
                gravity);
        return v.y;
    }

    private static void requireRegion(String what, boolean holds) {
        if (!holds) {
            throw new IllegalStateException("arranged: " + what);
        }
    }

    // ---- two hulls, islands, passes, support --------------------------------------------------------------------

    /**
     * An experiment's hull: a solid box of {@code nx × ny × nz} blocks and declared mass, its centre of mass at its
     * middle, placed in the world at {@code com}, axis-aligned. Everything the oracles use — mass, inertia, position —
     * is declared here; the solve sees only the {@link ContactSolve.Body} built from it.
     */
    private static final class Slab {
        final double mass;
        final double nx;
        final double ny;
        final double nz;
        final Vector3d com;
        final Vector3d v = new Vector3d();
        final Vector3d w = new Vector3d();
        final ContactSolve.Body body;

        Slab(double mass, int nx, int ny, int nz, Vector3d com) {
            this.mass = mass;
            this.nx = nx;
            this.ny = ny;
            this.nz = nz;
            this.com = com;
            this.body = new ContactSolve.Body(v, w, 1.0D / mass, inverseInertia(), reach());
        }

        /** A solid box's principal moments about its centre: {@code m (b² + c²) / 12} on each axis. */
        double[] inertia() {
            return new double[]{mass * (ny * ny + nz * nz) / 12.0D, mass * (nx * nx + nz * nz) / 12.0D,
                    mass * (nx * nx + ny * ny) / 12.0D};
        }

        Matrix3dc inverseInertia() {
            double[] i = inertia();
            return new Matrix3d(1.0D / i[0], 0, 0, 0, 1.0D / i[1], 0, 0, 0, 1.0D / i[2]);
        }

        /** How far the box's corner lies from its centre of mass. */
        double reach() {
            return 0.5D * Math.sqrt(nx * nx + ny * ny + nz * nz);
        }

        /** Its momentum, kilogram-blocks per engine second. */
        Vector3d momentum() {
            return new Vector3d(v).mul(mass);
        }

        /** Its angular momentum about the world origin: {@code com × m v + I w}. */
        Vector3d angularMomentum() {
            double[] i = inertia();
            return com.cross(momentum(), new Vector3d()).add(i[0] * w.x, i[1] * w.y, i[2] * w.z);
        }

        /** How large its momentum and angular momentum can be at this speed: the scale their rounding is judged on. */
        double momentumScale() {
            double[] i = inertia();
            return mass * v.length() * (com.length() + reach()) + Math.max(i[0], Math.max(i[1], i[2])) * w.length();
        }

        /** The fastest any of its points moves across a horizontal support: linear in x and z, and the turn at its corner. */
        double creep() {
            return Math.sqrt(v.x * v.x + v.z * v.z) + w.length() * reach();
        }

        /** The quarter points of the box's face across axis {@code axis} (0, 1, 2) on its {@code positive} side, in the world. */
        List<Vector3d> face(int axis, boolean positive) {
            double[] n = {nx, ny, nz};
            int u = axis == 0 ? 1 : 0;
            int t = axis == 2 ? 1 : 2;
            List<Vector3d> points = new ArrayList<>();
            for (int a = 0; a < (int) n[u]; a++) {
                for (int b = 0; b < (int) n[t]; b++) {
                    for (int q = 0; q < 4; q++) {
                        double[] p = new double[3];
                        p[axis] = (positive ? 0.5D : -0.5D) * n[axis];
                        p[u] = -0.5D * n[u] + a + ((q & 1) == 0 ? 0.25D : 0.75D);
                        p[t] = -0.5D * n[t] + b + ((q & 2) == 0 ? 0.25D : 0.75D);
                        points.add(new Vector3d(p[0], p[1], p[2]).add(com));
                    }
                }
            }
            return points;
        }
    }

    /** A contact of {@code self}'s point {@code at} against terrain, along {@code axis}; its key names the point. */
    private static ContactSolve.Contact onTerrain(Slab self, Vector3d at, Vector3d axis, int kind, int index,
                                                  Map<ContactSolve.Key, ContactSolve.Contact> last) {
        ContactSolve.Contact c = new ContactSolve.Contact(new ContactSolve.Key(index, 0, kind),
                at.sub(self.com, new Vector3d()), axis, DEPTH);
        carry(c, last);
        return c.between(self.body, null);
    }

    /** A contact of {@code self}'s point {@code at} inside {@code other}, along {@code axis} from {@code self} into it. */
    private static ContactSolve.Contact between(Slab self, Slab other, Vector3d at, Vector3d axis, int kind, int index,
                                                Map<ContactSolve.Key, ContactSolve.Contact> last) {
        ContactSolve.Contact c = new ContactSolve.Contact(new ContactSolve.Key(index, 0, kind),
                at.sub(self.com, new Vector3d()), at.sub(other.com, new Vector3d()), axis, DEPTH);
        carry(c, last);
        return c.between(self.body, other.body);
    }

    private static void carry(ContactSolve.Contact c, Map<ContactSolve.Key, ContactSolve.Contact> last) {
        if (last != null) {
            ContactSolve.Contact previous = last.get(c.key());
            if (previous != null) {
                c.carryOver(previous);
            }
        }
    }

    /**
     * Two hulls face to face across {@code a}'s +x face: each of {@code a}'s face points inside {@code b}, and each of
     * {@code b}'s −x face points inside {@code a}, where the two faces overlap — as a collider testing both ways finds
     * them.
     */
    private static List<ContactSolve.Contact> faceToFace(Slab a, Slab b) {
        List<ContactSolve.Contact> contacts = new ArrayList<>();
        int i = 0;
        for (Vector3d p : a.face(0, true)) {
            if (Math.abs(p.z - b.com.z) < 0.5D * b.nz && Math.abs(p.y - b.com.y) < 0.5D * b.ny) {
                contacts.add(between(a, b, p, new Vector3d(1, 0, 0), 2, i++, null));
            }
        }
        for (Vector3d p : b.face(0, false)) {
            if (Math.abs(p.z - a.com.z) < 0.5D * a.nz && Math.abs(p.y - a.com.y) < 0.5D * a.ny) {
                contacts.add(between(b, a, p, new Vector3d(-1, 0, 0), 3, i++, null));
            }
        }
        return contacts;
    }

    /** A constant: what a pair's momentum may move by in a solve, as a share of its scale — the rounding of a sum of
     *  some thousands of double-precision impulses, each exact to a part in 1e16; a lost impulse costs whole parts. */
    private static final double MOMENTUM_ROUNDING = 1.0e-9D;

    /**
     * Whether the solve of {@code contacts} kept the pair's linear momentum and its angular momentum about the world
     * origin, solving to convergence; answers the solve's verdict message, or null.
     */
    private static String keepsMomentum(String region, Slab a, Slab b, List<ContactSolve.Contact> contacts) {
        Vector3d p0 = a.momentum().add(b.momentum());
        Vector3d l0 = a.angularMomentum().add(b.angularMomentum());
        double scale0 = a.momentumScale() + b.momentumScale();
        ContactSolve.solve(contacts, ContactSolve.restitutionThreshold(0.0D, DT),
                WorldPhysicsCollider.COEFFICIENT_OF_RESTITUTION, WorldPhysicsCollider.KINETIC_FRICTION_COEFFICIENT,
                CONVERGED_PASSES, false);
        Vector3d p1 = a.momentum().add(b.momentum());
        Vector3d l1 = a.angularMomentum().add(b.angularMomentum());
        double scale = Math.max(scale0, a.momentumScale() + b.momentumScale());
        double dp = p1.distance(p0);
        double dl = l1.distance(l0);
        assertTrue("INV-VSK-24 momentum, " + region + ": the solve moved the pair's momentum by " + dp
                        + " and its angular momentum by " + dl + " (" + p0 + " -> " + p1 + ", " + l0 + " -> " + l1
                        + "), above " + MOMENTUM_ROUNDING + " of its scale " + scale,
                dp <= MOMENTUM_ROUNDING * scale && dl <= MOMENTUM_ROUNDING * scale);
        return region;
    }

    /**
     * INV-VSK-24: two hulls push each other apart with equal and opposite impulses, against both their effective masses,
     * the laws applied to their relative motion — and a contact against terrain is one against infinite mass.
     *
     * <p>Five regions. HEAD-ON: two equal slabs closing at four blocks per second, face to face: momentum kept, and
     * they leave each other at the coefficient of restitution times their closing speed, as the law of INV-VSK-14
     * says of a contact closing that fast — which only a closing speed taken between BOTH hulls' points gives. GLANCING: unequal
     * slabs, offset and sliding past each other: momentum and angular momentum kept while the push turns them.
     * RESTING: two slabs touching at rest: kept, and they part only at the position correction, without a bounce.
     * BEYOND A CENTRE: a contact whose point lies past the other hull's centre of mass, as seen from that hull, moves
     * neither — while the same contact with that centre on the near side moves both. AGAINST TERRAIN: a hull dropped
     * onto terrain contacts answers exactly as onto the same contacts against a hull of infinite mass and inertia.</p>
     *
     * <p>Zero gravity, so momentum is the pair's alone. The solve is run to convergence where the verdict is what it
     * concludes; the terrain region runs the collider's own passes, since it compares two runs of the same count.
     * INV-VSK-32 (momentum is conserved when two ships collide, a player's sight of it) is this law's.</p>
     */
    @Pins({"INV-VSK-24", "INV-VSK-32"})
    @Regions(of = "INV-VSK-24", value = {"head-on", "glancing", "resting", "beyond a centre", "against terrain"})
    @RedWitness(verdict = "INV-VSK-24 momentum", member = "ContactSolve#apply",
            at = "c.other.v.fma(-c.other.invMass, impulse);", replacedBy = "",
            fails = "INV-VSK-24 momentum", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-24 relative", member = "ContactSolve#relativeVelocity",
            at = "if (c.other != null) {", replacedBy = "if (false) {",
            fails = "INV-VSK-24 relative", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-24 both or neither", member = "ContactSolve#solve",
            at = "&& (c.other == null || -c.axis.dot(c.inOther) > 0.0D)", replacedBy = "",
            fails = "INV-VSK-24 both or neither", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-24 terrain", member = "ContactSolve#invMass", at = "c.other == null ? self",
            replacedBy = "c.other == null ? 2.0D * self", fails = "INV-VSK-24 terrain", on = "2026-10-23")
    @Test
    public void twoHullsPushEachOtherApartAndKeepTheirMomentum() {
        double e = WorldPhysicsCollider.COEFFICIENT_OF_RESTITUTION;
        int judged = 0;

        // Head-on: equal slabs, the +x face of one against the -x face of the other.
        Slab a = new Slab(MASS, 3, 1, 3, new Vector3d(0, 0, 0));
        Slab b = new Slab(MASS, 3, 1, 3, new Vector3d(3, 0, 0));
        a.v.set(2, 0, 0);
        b.v.set(-2, 0, 0);
        List<ContactSolve.Contact> headOn = faceToFace(a, b);
        requireRegion("head-on: both faces must meet, twelve points each way (" + headOn.size() + ")", headOn.size() == 24);
        double closing = 4.0D + ContactSolve.POSITION_CORRECTION * DEPTH;
        keepsMomentum("head-on", a, b, headOn);
        double leaving = b.v.x - a.v.x;
        double expected = ContactSolve.POSITION_CORRECTION * DEPTH + e * closing;
        assertTrue("INV-VSK-24 relative, head-on: closing at " + closing + " the pair must part at " + expected
                        + ", e times its closing speed over both hulls' mass; it parts at " + leaving + " (a " + a.v + " "
                        + a.w + ", b " + b.v + " " + b.w + ")",
                Math.abs(leaving - expected) <= BOUNCE_SHARE * e * closing && a.w.length() * a.reach() <= BOUNCE_SHARE * e
                        * closing);
        judged++;

        // Glancing: the heavier one offset along z, the two sliding past each other.
        a = new Slab(MASS, 3, 1, 3, new Vector3d(0, 0, 0));
        b = new Slab(3.0D * MASS, 3, 1, 3, new Vector3d(3, 0, 1));
        a.v.set(2, 0, 1.5);
        b.v.set(-1, 0, -0.5);
        List<ContactSolve.Contact> glancing = faceToFace(a, b);
        requireRegion("glancing: the faces must meet where they overlap, eight points each way (" + glancing.size()
                + ")", glancing.size() == 16);
        keepsMomentum("glancing", a, b, glancing);
        requireRegion("glancing: the off-centre push must turn them (" + a.w + ", " + b.w + ")",
                a.w.length() > 0.0D && b.w.length() > 0.0D);
        judged++;

        // Resting: touching, still.
        a = new Slab(MASS, 3, 1, 3, new Vector3d(0, 0, 0));
        b = new Slab(MASS, 3, 1, 3, new Vector3d(3, 0, 0));
        keepsMomentum("resting", a, b, faceToFace(a, b));
        double parting = b.v.x - a.v.x;
        double correction = ContactSolve.POSITION_CORRECTION * DEPTH;
        assertTrue("INV-VSK-24 relative, resting: touching at rest the pair must part at its position correction "
                + correction + " and no faster; it parts at " + parting, Math.abs(parting - correction)
                <= BOUNCE_SHARE * e * ContactSolve.restitutionThreshold(0.0D, DT));
        judged++;

        // Beyond a centre: one contact at (1.5, 0, 0) along +x, the other hull's centre past it — then on the near side.
        Vector3d point = new Vector3d(1.5D, 0, 0);
        Slab near = new Slab(MASS, 3, 1, 3, new Vector3d(0, 0, 0));
        Slab beyond = new Slab(MASS, 3, 1, 3, new Vector3d(1.0D, 0, 0));
        near.v.set(2, 0, 0);
        beyond.v.set(-2, 0, 0);
        List<ContactSolve.Contact> one = new ArrayList<>();
        one.add(between(near, beyond, point, new Vector3d(1, 0, 0), 2, 0, null));
        ContactSolve.solve(one, ContactSolve.restitutionThreshold(0.0D, DT), e,
                WorldPhysicsCollider.KINETIC_FRICTION_COEFFICIENT, PASSES, false);
        Slab nearControl = new Slab(MASS, 3, 1, 3, new Vector3d(0, 0, 0));
        Slab farControl = new Slab(MASS, 3, 1, 3, new Vector3d(3.0D, 0, 0));
        nearControl.v.set(2, 0, 0);
        farControl.v.set(-2, 0, 0);
        List<ContactSolve.Contact> control = new ArrayList<>();
        control.add(between(nearControl, farControl, point, new Vector3d(1, 0, 0), 2, 0, null));
        ContactSolve.solve(control, ContactSolve.restitutionThreshold(0.0D, DT), e,
                WorldPhysicsCollider.KINETIC_FRICTION_COEFFICIENT, PASSES, false);
        requireRegion("beyond a centre: the same contact with the other centre on the near side must push both ("
                + nearControl.v + ", " + farControl.v + ")", nearControl.v.x < 2.0D && farControl.v.x > -2.0D);
        assertTrue("INV-VSK-24 both or neither: a contact lying past the other hull's centre of mass must move neither"
                        + " hull; it left them at " + near.v + " " + near.w + " and " + beyond.v + " " + beyond.w,
                same(near.v, new Vector3d(2, 0, 0)) && same(beyond.v, new Vector3d(-2, 0, 0))
                        && near.w.lengthSquared() == 0 && beyond.w.lengthSquared() == 0);
        judged++;

        // Against terrain: a hull dropped onto its floor, once against terrain, once against a hull of infinite mass.
        Slab onGround = new Slab(MASS, 3, 1, 3, new Vector3d(0, 0, 0));
        Slab onInfinite = new Slab(MASS, 3, 1, 3, new Vector3d(0, 0, 0));
        Vector3d ground = new Vector3d(0, -10, 0);
        Vector3d groundV = new Vector3d();
        Vector3d groundW = new Vector3d();
        ContactSolve.Body infinite = new ContactSolve.Body(groundV, groundW, 0.0D, new Matrix3d().zero(), 0.0D);
        List<ContactSolve.Contact> terrain = new ArrayList<>();
        List<ContactSolve.Contact> againstInfinite = new ArrayList<>();
        int index = 0;
        for (Vector3d p : onGround.face(1, false)) {
            terrain.add(onTerrain(onGround, p, down(), 0, index, null));
            againstInfinite.add(new ContactSolve.Contact(new ContactSolve.Key(index, 0, 0),
                    p.sub(onInfinite.com, new Vector3d()), p.sub(ground, new Vector3d()), down(), DEPTH)
                    .between(onInfinite.body, infinite));
            index++;
        }
        for (Slab s : new Slab[]{onGround, onInfinite}) {
            s.v.set(0.3D, -3.0D, 0.1D);
            s.w.set(0.1D, 0.0D, 0.2D);
        }
        ContactSolve.solve(terrain, ContactSolve.restitutionThreshold(G, DT), e,
                WorldPhysicsCollider.KINETIC_FRICTION_COEFFICIENT, PASSES, false);
        ContactSolve.solve(againstInfinite, ContactSolve.restitutionThreshold(G, DT), e,
                WorldPhysicsCollider.KINETIC_FRICTION_COEFFICIENT, PASSES, false);
        requireRegion("against terrain: the drop must have been answered (" + onGround.v + ")", onGround.v.y > -3.0D);
        assertTrue("INV-VSK-24 terrain: dropped onto terrain the hull leaves at " + onGround.v + " " + onGround.w
                        + ", onto a hull of infinite mass at " + onInfinite.v + " " + onInfinite.w
                        + " (the infinite hull itself at " + groundV + " " + groundW + ")",
                same(onGround.v, onInfinite.v) && same(onGround.w, onInfinite.w) && groundV.lengthSquared() == 0
                        && groundW.lengthSquared() == 0);
        judged++;
        requireRegion("five regions must each have been judged: " + judged, judged == 5);
    }

    /**
     * A constant: the acceptance ruled for a stack, blocks — the heavy hull's centre of mass travelling across the light
     * one from the first second to the tenth, as the spike that set the number measured it (the top's horizontal travel
     * in the bottom's frame, t = 1..10 s).
     */
    private static final double STACK_DRIFT = 1.0e-3D;

    /** A constant: the first second of steps, the settling the acceptance leaves out. */
    private static final int FIRST_SECOND = 60;

    /** A constant: ten seconds of steps, the span that acceptance is stated over. */
    private static final int TEN_SECONDS = 600;

    /** A constant: the mass ratio the acceptance is stated at, heavy resting on light. */
    private static final double HEAVY_ON_LIGHT = 10.0D;

    /**
     * INV-VSK-25: ships joined by contacts are one island, solved as one; terrain joins nothing.
     *
     * <p>STACKED: a light 5 × 2 × 5 slab on terrain and one ten times heavier resting on it a block off its centre,
     * every step for ten seconds through the islands production forms ({@link ContactIslands#of}) and their solve
     * ({@link ContactIslands.Island#solve}) — the passes and the early stop the collider uses. The contacts are what
     * a collider testing both ways finds: the light slab's floor against terrain, the heavy one's underside in the
     * light one and the light one's top in the heavy one. Positions are not integrated (the class note), so a travel is
     * the sum of a velocity over the steps. Verdict: the two are one island, and the heavy slab's centre of mass
     * travels across the light one — its velocity less the light slab's at the same point — by no more than the
     * acceptance from the first second to the tenth. Its liveness: over the ten seconds the terrain carried both
     * slabs' weight and the light slab carried the heavy one's, each to within what an early stop may leave
     * ({@link ContactSolve#SETTLED_SPEED} a step).</p>
     *
     * <p>SIDE BY SIDE: two slabs, fifty to one, on the same ground and touching nothing else, falling onto it from
     * different velocities: each is answered, step for step, exactly as it is when it is the only hull of its step.
     * INV-VSK-31 (a heavy craft rests on a light one, a player's sight of it) is the stacked region's.</p>
     */
    @Pins({"INV-VSK-25", "INV-VSK-31"})
    @Regions(of = "INV-VSK-25", value = {"stacked", "side by side"})
    @RedWitness(verdict = "INV-VSK-25 stacked", member = "ContactIslands#of",
            at = "int other = c.other() == null ? self : indexOf(index, c.other());", replacedBy = "int other = self;",
            fails = "INV-VSK-25 stacked", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-25 side by side", member = "ContactIslands#of", at = "c.other() == null ? self",
            replacedBy = "c.other() == null ? 0", fails = "INV-VSK-25 side by side", on = "2026-10-23")
    @Test
    public void aStackOfHullsIsSolvedAsOne() {
        Slab light = new Slab(MASS, 5, 2, 5, new Vector3d(0, 1, 0));
        Slab heavy = new Slab(HEAVY_ON_LIGHT * MASS, 5, 2, 5, new Vector3d(1, 3, 0));
        List<ContactSolve.Body> bodies = java.util.Arrays.asList(light.body, heavy.body);
        Map<ContactSolve.Key, ContactSolve.Contact> last = new HashMap<>();
        // The heavy hull's travel across the light one, and the light one's across the terrain, from the first second.
        Vector3d across = new Vector3d();
        Vector3d overTerrain = new Vector3d();
        double onTerrain = 0.0D;
        double onTheLight = 0.0D;
        int islandsOfOne = 0;
        for (int s = 0; s < TEN_SECONDS; s++) {
            light.v.y -= G * DT;
            heavy.v.y -= G * DT;
            List<ContactSolve.Contact> terrain = new ArrayList<>();
            List<ContactSolve.Contact> pair = new ArrayList<>();
            int i = 0;
            for (Vector3d p : light.face(1, false)) {
                terrain.add(onTerrain(light, p, down(), 0, i++, last));
            }
            for (Vector3d p : heavy.face(1, false)) {
                if (Math.abs(p.x - light.com.x) < 2.5D) {
                    pair.add(between(heavy, light, p, down(), 2, i++, last));
                }
            }
            for (Vector3d p : light.face(1, true)) {
                if (Math.abs(p.x - heavy.com.x) < 2.5D) {
                    pair.add(between(light, heavy, p, new Vector3d(0, 1, 0), 3, i++, last));
                }
            }
            List<ContactSolve.Contact> contacts = new ArrayList<>(terrain);
            contacts.addAll(pair);
            List<ContactIslands.Island> islands = ContactIslands.of(bodies, contacts);
            islandsOfOne += islands.size() == 1 ? 1 : 0;
            for (ContactIslands.Island island : islands) {
                island.solve(ContactSolve.restitutionThreshold(G, DT), WorldPhysicsCollider.COEFFICIENT_OF_RESTITUTION,
                        WorldPhysicsCollider.KINETIC_FRICTION_COEFFICIENT);
            }
            last.clear();
            for (ContactSolve.Contact c : contacts) {
                last.put(c.key(), c);
            }
            onTerrain += pushed(terrain);
            onTheLight += pushed(pair);
            if (s >= FIRST_SECOND) {
                // The heavy centre's velocity less the light hull's velocity at that same point.
                Vector3d carried = light.w.cross(heavy.com.sub(light.com, new Vector3d()), new Vector3d()).add(light.v);
                across.add(new Vector3d(heavy.v).sub(carried).mul(DT));
                overTerrain.add(new Vector3d(light.v).mul(DT));
            }
        }
        double seconds = TEN_SECONDS * DT;
        // Within what the solve claims for an early stop: each step may leave a body a SETTLED_SPEED short.
        double shortBy = ContactSolve.SETTLED_SPEED * seconds;
        requireRegion("stacked: over ten seconds the terrain must carry both slabs (" + onTerrain + " against "
                + (light.mass + heavy.mass) * G * seconds + ") and the light slab the heavy one (" + onTheLight
                + " against " + heavy.mass * G * seconds + ")", onTerrain >= (light.mass + heavy.mass) * (G * seconds
                - shortBy) && onTheLight >= heavy.mass * (G * seconds - shortBy));
        double travel = Math.hypot(across.x, across.z);
        assertTrue("INV-VSK-25 stacked: a slab resting a block off-centre on one " + HEAVY_ON_LIGHT + " times lighter"
                        + " must hold — " + islandsOfOne + " of " + TEN_SECONDS + " steps solved them as one island, and"
                        + " its centre of mass travelled " + travel + " blocks across the light slab from the first"
                        + " second to the tenth, against " + STACK_DRIFT,
                islandsOfOne == TEN_SECONDS && travel <= STACK_DRIFT);
        System.out.println("[measure] INV-VSK-25 stacked " + HEAVY_ON_LIGHT + ":1, one block off-centre: the heavy slab"
                + " travelled " + travel + " across the light one, the light one " + Math.hypot(overTerrain.x,
                overTerrain.z) + " over the terrain, from the first second to the tenth");

        sideBySide();
    }

    /** {@link #aStackOfHullsIsSolvedAsOne}'s second region: two hulls on one ground, each answered as alone. */
    private static void sideBySide() {
        Slab[] together = {new Slab(MASS, 5, 2, 5, new Vector3d(-10, 1, 0)),
                new Slab(50.0D * MASS, 5, 2, 5, new Vector3d(10, 1, 0))};
        Slab[] alone = {new Slab(MASS, 5, 2, 5, new Vector3d(-10, 1, 0)),
                new Slab(50.0D * MASS, 5, 2, 5, new Vector3d(10, 1, 0))};
        double[][] start = {{0.05D, -0.4D, 0.0D, 0.0D, 0.1D, 0.02D}, {-0.02D, -0.6D, 0.03D, 0.01D, 0.0D, -0.05D}};
        for (int k = 0; k < 2; k++) {
            together[k].v.set(start[k][0], start[k][1], start[k][2]);
            together[k].w.set(start[k][3], start[k][4], start[k][5]);
            alone[k].v.set(together[k].v);
            alone[k].w.set(together[k].w);
        }
        java.util.List<Map<ContactSolve.Key, ContactSolve.Contact>> lastTogether = java.util.Arrays.asList(
                new HashMap<ContactSolve.Key, ContactSolve.Contact>(), new HashMap<ContactSolve.Key, ContactSolve.Contact>());
        java.util.List<Map<ContactSolve.Key, ContactSolve.Contact>> lastAlone = java.util.Arrays.asList(
                new HashMap<ContactSolve.Key, ContactSolve.Contact>(), new HashMap<ContactSolve.Key, ContactSolve.Contact>());
        for (int s = 0; s < 10; s++) {
            List<ContactSolve.Contact> both = new ArrayList<>();
            List<List<ContactSolve.Contact>> mine = new ArrayList<>();
            for (int k = 0; k < 2; k++) {
                together[k].v.y -= G * DT;
                alone[k].v.y -= G * DT;
                List<ContactSolve.Contact> t = new ArrayList<>();
                List<ContactSolve.Contact> a = new ArrayList<>();
                int i = 0;
                for (Vector3d p : together[k].face(1, false)) {
                    t.add(onTerrain(together[k], p, down(), 0, i, lastTogether.get(k)));
                    a.add(onTerrain(alone[k], new Vector3d(p), down(), 0, i, lastAlone.get(k)));
                    i++;
                }
                both.addAll(t);
                mine.add(t);
                for (ContactIslands.Island island : ContactIslands.of(java.util.Collections.singletonList(alone[k].body),
                        a)) {
                    island.solve(ContactSolve.restitutionThreshold(G, DT), WorldPhysicsCollider.COEFFICIENT_OF_RESTITUTION,
                            WorldPhysicsCollider.KINETIC_FRICTION_COEFFICIENT);
                }
                lastAlone.get(k).clear();
                for (ContactSolve.Contact c : a) {
                    lastAlone.get(k).put(c.key(), c);
                }
            }
            for (ContactIslands.Island island : ContactIslands.of(java.util.Arrays.asList(together[0].body,
                    together[1].body), both)) {
                island.solve(ContactSolve.restitutionThreshold(G, DT), WorldPhysicsCollider.COEFFICIENT_OF_RESTITUTION,
                        WorldPhysicsCollider.KINETIC_FRICTION_COEFFICIENT);
            }
            for (int k = 0; k < 2; k++) {
                lastTogether.get(k).clear();
                for (ContactSolve.Contact c : mine.get(k)) {
                    lastTogether.get(k).put(c.key(), c);
                }
                assertTrue("INV-VSK-25 side by side: step " + s + ", hull " + k + " standing beside another on one ground"
                                + " was left at " + together[k].v + " " + together[k].w + ", and alone at " + alone[k].v
                                + " " + alone[k].w,
                        same(together[k].v, alone[k].v) && same(together[k].w, alone[k].w));
            }
        }
    }

    /** A constant: the ratios a ceiling is asked at, from one to ten thousand, eleven to a decade. */
    private static final int RATIOS = 45;

    /**
     * A constant: the base count, Box2D's recommended velocity iterations ("The suggested iteration count for Box2D
     * is 8 for velocity", Box2D v2 manual), which the ruling took as the passes of a solve within ten to one.
     */
    private static final int BOX2D_PASSES = 8;

    /** A constant: the passes measured to hold a heavy slab resting off-centre on one a hundred times lighter (spike
     *  2026-10-19: 32 held at a drift of 1e-4 blocks over ten seconds, 8 collapsed). */
    private static final int HELD_AT_A_HUNDRED = 32;

    /**
     * INV-VSK-26: the passes of a solve come from its island's mass ratio, and it stops when a pass has nothing left
     * a player could see.
     *
     * <p>BASE and GROWING: the ceiling over ratios from one to ten thousand is the base count to ten to one, never less
     * anywhere, never falling as the ratio grows, and at a hundred to one no less than the passes measured to hold
     * there. PAST WHAT IT HOLDS: a ratio is told past the largest its ceiling is known to hold exactly when it is
     * above a hundred. AT REST: the off-centre slab of INV-VSK-15 standing a minute on its support, solved as the
     * collider solves an island — its ceiling, stopping when settled: it stays within the creep bound every step, and
     * after its first second every step stops before its ceiling.</p>
     */
    @Pins("INV-VSK-26")
    @Regions(of = "INV-VSK-26", value = {"base", "growing", "at rest", "past what it holds"})
    @RedWitness(verdict = "INV-VSK-26 base", member = "ContactSolve#passCeiling",
            at = "if (!(massRatio > BASE_RATIO)) {", replacedBy = "if (!(massRatio > 1.0D)) {",
            fails = "INV-VSK-26 base", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-26 growing", member = "ContactSolve#passCeiling",
            at = "double passes = BASE_PASSES * Math.pow(4.0D, Math.log10(massRatio / BASE_RATIO));",
            replacedBy = "double passes = BASE_PASSES;", fails = "INV-VSK-26 growing", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-26 past what it holds", member = "ContactSolve#pastWhatItHolds",
            at = "return massRatio > KNOWN_TO_HOLD_RATIO;", replacedBy = "return false;",
            fails = "INV-VSK-26 past what it holds", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-26 at rest", member = "ContactSolve#settled",
            at = "if (bodies.get(i).moved > SETTLED_SPEED) {", replacedBy = "if (bodies.get(i).moved > 1.0e9D * SETTLED_SPEED) {",
            fails = "INV-VSK-26 at rest", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-26 work saved", member = "ContactSolve#settled",
            at = "if (bodies.get(i).moved > SETTLED_SPEED) {", replacedBy = "if (true) {",
            fails = "INV-VSK-26 work saved", on = "2026-10-23")
    @Test
    public void aSolveIsGivenThePassesItsMassRatioNeedsAndStopsWhenSettled() {
        int previous = 0;
        int base = 0;
        for (int k = 0; k < RATIOS; k++) {
            double ratio = Math.pow(10.0D, k / 11.0D);
            int ceiling = ContactSolve.passCeiling(ratio);
            if (ratio <= 10.0D) {
                assertTrue("INV-VSK-26 base: at a mass ratio of " + ratio + " the ceiling must be the base " + BOX2D_PASSES
                        + "; it is " + ceiling, ceiling == BOX2D_PASSES);
                base++;
            }
            assertTrue("INV-VSK-26 growing: at a mass ratio of " + ratio + " the ceiling " + ceiling + " must be no less"
                    + " than the base and than the " + previous + " of a smaller ratio", ceiling >= BOX2D_PASSES
                    && ceiling >= previous);
            previous = ceiling;
        }
        requireRegion("base: some ratios within ten to one must have been asked (" + base + ")", base >= 11);
        assertTrue("INV-VSK-26 growing: at a hundred to one the ceiling must be no less than the " + HELD_AT_A_HUNDRED
                + " passes measured to hold there; it is " + ContactSolve.passCeiling(100.0D),
                ContactSolve.passCeiling(100.0D) >= HELD_AT_A_HUNDRED);

        double[] within = {1.0D, 10.0D, 99.0D, 100.0D};
        double[] past = {100.000001D, 101.0D, 1000.0D, 1.0e6D};
        for (double r : within) {
            assertTrue("INV-VSK-26 past what it holds: a ratio of " + r + " is within what it holds",
                    !ContactSolve.pastWhatItHolds(r));
        }
        for (double r : past) {
            assertTrue("INV-VSK-26 past what it holds: a ratio of " + r + " is past what it holds",
                    ContactSolve.pastWhatItHolds(r));
        }

        // At rest, as the collider solves an island of one hull.
        Slab slab = new Slab(MASS, 3, 1, 3, new Vector3d(0.3D, 0.0D, -0.2D));
        Vector3d footprintCentre = new Vector3d(0, 0, 0);
        List<ContactSolve.Body> bodies = java.util.Collections.singletonList(slab.body);
        Map<ContactSolve.Key, ContactSolve.Contact> last = new HashMap<>();
        Random order = new Random(823L);
        int ceiling = ContactSolve.passCeiling(1.0D);
        int stoppedEarly = 0;
        int judgedForWork = 0;
        for (int s = 0; s < MINUTE; s++) {
            slab.v.y -= G * DT;
            List<ContactSolve.Contact> contacts = new ArrayList<>();
            int i = 0;
            // The slab's own footprint, centred off its centre of mass.
            Slab footprint = new Slab(MASS, 3, 1, 3, footprintCentre);
            for (Vector3d p : footprint.face(1, false)) {
                contacts.add(onTerrain(slab, p, down(), 0, i++, last));
            }
            Collections.shuffle(contacts, order);
            int ran = 0;
            for (ContactIslands.Island island : ContactIslands.of(bodies, contacts)) {
                ran = island.solve(ContactSolve.restitutionThreshold(G, DT),
                        WorldPhysicsCollider.COEFFICIENT_OF_RESTITUTION, WorldPhysicsCollider.KINETIC_FRICTION_COEFFICIENT);
            }
            last.clear();
            for (ContactSolve.Contact c : contacts) {
                last.put(c.key(), c);
            }
            double carried = pushed(contacts);
            // Within what the solve claims for an early stop: a body left at most SETTLED_SPEED short.
            requireRegion("at rest, step " + s + ": the contacts must carry the hull's weight (" + carried + ")",
                    carried >= MASS * (G * DT - ContactSolve.SETTLED_SPEED));
            assertTrue("INV-VSK-26 at rest: stopping when settled, step " + s + " leaves the hull moving across its support"
                    + " at " + creep(slab.v, slab.w) + " blocks/s (v " + slab.v + ", w " + slab.w + ", " + ran
                    + " passes), above the creep bound " + CREEP, creep(slab.v, slab.w) <= CREEP);
            if (s >= 60) {
                judgedForWork++;
                stoppedEarly += ran < ceiling ? 1 : 0;
            }
        }
        assertTrue("INV-VSK-26 work saved: at rest after its first second, a hull must be answered in fewer passes than"
                + " its ceiling " + ceiling + " every step; " + stoppedEarly + " of " + judgedForWork + " steps were",
                stoppedEarly == judgedForWork);
    }

    /**
     * INV-VSK-28: a deck supports what stands on it, and rest is relative to the support.
     *
     * <p>A deck slab on terrain and a craft slab on its deck, solved under gravity as one island (production's
     * {@link ContactIslands}); the support of each is then asked ({@link WorldPhysicsCollider.Support#of}). ON
     * TERRAIN: the deck is supported by its floor contacts, every pushed one, and by nothing from the craft; a wall
     * contact it is pushed by sideways counts for nothing; its support stands still, and it rests exactly when its own
     * speed is within two steps of free fall. ON A DECK: the craft is supported by every pushed contact between it and
     * the deck, both ways, at the deck's velocity there. UNDER A DECK: the deck is not supported by the craft above
     * it. ON A MOVING DECK: the same, the deck moving and turning — the support moves at the deck's velocity plus its
     * turn at the points, computed here from the deck's own motion; a craft moving with it rests, one standing still
     * while the deck moves does not. ZERO G: nothing supports anything.</p>
     */
    @Pins("INV-VSK-28")
    @Regions(of = "INV-VSK-28", value = {"on terrain", "on a deck", "under a deck", "on a moving deck", "zero g"})
    @RedWitness(verdict = "INV-VSK-28 counted", member = "WorldPhysicsCollider#of",
            at = "} else if (c.other() == body && -c.axis.dot(gravity) > 0.0D) {",
            replacedBy = "} else if (c.other() == body && c.axis.dot(gravity) > 0.0D) {",
            fails = "INV-VSK-28 counted", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-28 velocity", member = "WorldPhysicsCollider#of",
            at = "sum.add(c.self().velocityAt(c.inBody, at));", replacedBy = "",
            fails = "INV-VSK-28 velocity", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-28 rest", member = "WorldPhysicsCollider#holdsAtRest",
            at = "double dx = velocity.x() - vx / count;", replacedBy = "double dx = velocity.x();",
            fails = "INV-VSK-28 rest", on = "2026-10-23")
    @Test
    public void aDeckSupportsWhatStandsOnItAndRestIsRelativeToIt() {
        Vector3d gravity = new Vector3d(0, -G, 0);
        double bound = 2.0D * G * DT;

        DeckAndCraft still = DeckAndCraft.solved(new Vector3d(), new Vector3d(), gravity);
        WorldPhysicsCollider.Support deck = WorldPhysicsCollider.Support.of(still.deck.body, still.contacts, gravity);
        WorldPhysicsCollider.Support craft = WorldPhysicsCollider.Support.of(still.craft.body, still.contacts, gravity);
        requireRegion("on terrain: the deck's floor contacts must have pushed (" + pushed(still.floor) + ") and its wall"
                + " contacts too (" + pushed(still.wall) + ")", pushedCount(still.floor) > 0 && pushedCount(still.wall) > 0);
        assertTrue("INV-VSK-28 counted, on terrain and under a deck: the deck is carried by its " + pushedCount(still.floor)
                        + " pushed floor contacts and by nothing else; its support counts " + deck.count(),
                deck.count() == pushedCount(still.floor));
        assertTrue("INV-VSK-28 velocity, on terrain: terrain stands still; the deck's support moves at " + deck.velocity(),
                deck.velocity().lengthSquared() == 0);
        int craftPushed = pushedCount(still.pair);
        requireRegion("on a deck: the craft's contacts with the deck must have pushed (" + craftPushed + ")",
                craftPushed > 0);
        assertTrue("INV-VSK-28 counted, on a deck: the craft is carried by its " + craftPushed + " pushed contacts with the"
                + " deck, both ways; its support counts " + craft.count(), craft.count() == craftPushed);
        double[] speeds = {0.0D, 0.5D * bound, bound * (1.0D - 1.0e-9D), bound * (1.0D + 1.0e-9D), 2.0D * bound};
        for (double speed : speeds) {
            Vector3d v = new Vector3d(0.6D, -0.8D, 0.0D).mul(speed);
            boolean was = v.lengthSquared() <= bound * bound;
            assertTrue("INV-VSK-28 rest, on terrain: at " + speed + " blocks/s against " + bound + " a craft rests exactly"
                    + " when its own speed is within two steps of free fall (" + was + ")", deck.holdsAtRest(v, G, DT) == was);
        }

        Vector3d deckV = new Vector3d(5.0D, 0.0D, 1.0D);
        Vector3d deckW = new Vector3d(0.0D, 0.5D, 0.0D);
        DeckAndCraft moving = DeckAndCraft.solved(deckV, deckW, gravity);
        WorldPhysicsCollider.Support onMoving = WorldPhysicsCollider.Support.of(moving.craft.body, moving.contacts, gravity);
        // The oracle: the deck's own velocity, after the solve, plus its turn, at each pushed contact's point.
        Vector3d expected = new Vector3d();
        int n = 0;
        for (int k = 0; k < moving.pair.size(); k++) {
            if (moving.pair.get(k).pushed() > 0.0D) {
                Vector3d arm = moving.pairPoints.get(k).sub(moving.deck.com, new Vector3d());
                expected.add(moving.deck.w.cross(arm, new Vector3d()).add(moving.deck.v));
                n++;
            }
        }
        expected.div(n);
        requireRegion("on a moving deck: the deck must be moving and turning after the solve (" + moving.deck.v + ", "
                + moving.deck.w + ")", moving.deck.v.length() > 2.0D * bound && moving.deck.w.length() > 0.0D);
        assertTrue("INV-VSK-28 velocity, on a moving deck: the support must move at the deck's velocity and turn at the"
                        + " points, " + expected + "; it moves at " + onMoving.velocity(),
                onMoving.velocity().distance(expected) <= VELOCITY_ROUNDING * expected.length());
        assertTrue("INV-VSK-28 rest, on a moving deck: a craft moving with the deck rests on it, one standing still while"
                        + " it moves at " + expected + " does not",
                onMoving.holdsAtRest(new Vector3d(expected).add(0.4D * bound, 0.0D, 0.0D), G, DT)
                        && !onMoving.holdsAtRest(new Vector3d(), G, DT));

        DeckAndCraft weightless = DeckAndCraft.solved(new Vector3d(), new Vector3d(), new Vector3d());
        WorldPhysicsCollider.Support none = WorldPhysicsCollider.Support.of(weightless.craft.body, weightless.contacts,
                new Vector3d());
        requireRegion("zero g: the contacts must still have pushed (position correction): " + pushed(weightless.pair),
                pushedCount(weightless.pair) > 0);
        assertTrue("INV-VSK-28 counted, zero g: nothing supports anything without gravity; the craft's support counts "
                + none.count(), none.count() == 0 && !none.holdsAtRest(new Vector3d(), 0.0D, DT));
    }

    /**
     * A constant: how closely the support's mean velocity must match the oracle's, as a share of it — a mean of some
     * tens of sums, each exact to a part in 1e16, computed in a different order on each side.
     */
    private static final double VELOCITY_ROUNDING = 1.0e-12D;

    /** Whether two vectors are the same numbers, a zero of either sign being one zero. */
    private static boolean same(Vector3d a, Vector3d b) {
        return a.x == b.x && a.y == b.y && a.z == b.z;
    }

    /** How many of {@code contacts} pushed. */
    private static int pushedCount(List<ContactSolve.Contact> contacts) {
        int n = 0;
        for (ContactSolve.Contact c : contacts) {
            n += c.pushed() > 0.0D ? 1 : 0;
        }
        return n;
    }

    /**
     * A deck slab (5 × 1 × 5) standing on terrain and pressed sideways by a wall, and a craft slab (3 × 1 × 3) standing
     * on its deck, solved once as one island under {@code gravity}, the deck arriving at {@code deckV}, {@code deckW}
     * and the craft moving with it.
     */
    private static final class DeckAndCraft {
        final Slab deck = new Slab(9.0D * MASS, 5, 1, 5, new Vector3d(0, 0.5D, 0));
        final Slab craft = new Slab(MASS, 3, 1, 3, new Vector3d(0.5D, 1.5D, 0.5D));
        final List<ContactSolve.Contact> floor = new ArrayList<>();
        final List<ContactSolve.Contact> wall = new ArrayList<>();
        final List<ContactSolve.Contact> pair = new ArrayList<>();
        /** Where each of {@link #pair} lies in the world, in its order. */
        final List<Vector3d> pairPoints = new ArrayList<>();
        final List<ContactSolve.Contact> contacts = new ArrayList<>();

        static DeckAndCraft solved(Vector3d deckV, Vector3d deckW, Vector3d gravity) {
            DeckAndCraft s = new DeckAndCraft();
            s.deck.v.set(deckV).add(new Vector3d(gravity).mul(DT));
            s.deck.w.set(deckW);
            s.deck.w.cross(s.craft.com.sub(s.deck.com, new Vector3d()), s.craft.v).add(deckV).add(new Vector3d(gravity)
                    .mul(DT));
            s.craft.w.set(deckW);
            int i = 0;
            for (Vector3d p : s.deck.face(1, false)) {
                s.floor.add(onTerrain(s.deck, p, down(), 0, i++, null));
            }
            for (Vector3d p : s.deck.face(0, false)) {
                s.wall.add(onTerrain(s.deck, p, new Vector3d(-1, 0, 0), 1, i++, null));
            }
            for (Vector3d p : s.craft.face(1, false)) {
                s.pair.add(between(s.craft, s.deck, p, down(), 2, i++, null));
                s.pairPoints.add(p);
            }
            for (Vector3d p : s.deck.face(1, true)) {
                if (Math.abs(p.x - s.craft.com.x) < 1.5D && Math.abs(p.z - s.craft.com.z) < 1.5D) {
                    s.pair.add(between(s.deck, s.craft, p, new Vector3d(0, 1, 0), 3, i++, null));
                    s.pairPoints.add(p);
                }
            }
            s.contacts.addAll(s.floor);
            s.contacts.addAll(s.wall);
            s.contacts.addAll(s.pair);
            for (ContactIslands.Island island : ContactIslands.of(java.util.Arrays.asList(s.deck.body, s.craft.body),
                    s.contacts)) {
                island.solve(ContactSolve.restitutionThreshold(gravity.length(), DT),
                        WorldPhysicsCollider.COEFFICIENT_OF_RESTITUTION, WorldPhysicsCollider.KINETIC_FRICTION_COEFFICIENT);
            }
            return s;
        }
    }
}
