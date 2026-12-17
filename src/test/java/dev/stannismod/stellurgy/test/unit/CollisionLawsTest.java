package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import org.joml.Matrix3d;
import org.joml.Matrix3dc;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.Test;
import org.valkyrienskies.mod.common.collision.ContactIslands;
import org.valkyrienskies.mod.common.collision.ContactSolve;
import org.valkyrienskies.mod.common.collision.HullDistance;
import org.valkyrienskies.mod.common.collision.ShipPairCollider;
import org.valkyrienskies.mod.common.collision.TerrainShape;
import org.valkyrienskies.mod.common.collision.WorldPhysicsCollider;
import org.valkyrienskies.mod.common.ships.ship_transform.ShipTransform;
import org.valkyrienskies.api.TransformType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * The LAWS of the physics substrate's collision ({@code valkyrienskies} INV-VSK-14 to INV-VSK-22, INV-VSK-24 to
 * INV-VSK-29, INV-VSK-33, INV-VSK-34), in two parts.
 *
 * <p>THE SOLVE — when a contact bounces, that a hull standing on its support stays where it stands, that two hulls
 * push each other apart and keep their momentum, that a stack of hulls is solved as one, how many passes a solve is
 * given, what supports a hull, and that a gap closes no faster than itself and hands an impact on to the step that
 * touches. The subject is {@link ContactSolve#solve} and {@link ContactSolve#restitutionThreshold}, called as the
 * collider calls them: the contacts of a step, each carrying over the push the same contact ended the previous step
 * with, visited in a shuffled order — and the support the collider counts a hull by, the pushes a solve left
 * ({@link WorldPhysicsCollider.Support#of}) beside the stand a held hull keeps on its support
 * ({@link WorldPhysicsCollider.Support#standing}). What is NOT production here, and is the experiment's own: the hull (a box of
 * declared mass and inertia), its contact points on its underside, and gravity added to its velocity once per step —
 * the stimulus. Positions are not integrated: the contacts keep the depth they were given, so a step is the same
 * question asked again with the answer the last one left behind — except in a {@link Flight} (INV-VSK-33, -34), whose
 * hulls are baked and searched by production and whose steps the test integrates.</p>
 *
 * <p>THE SHAPES — a hull's envelope, how near its baked distance is to the true one, which way it says is out, and
 * its surface points; the terrain's distance computed on the spot, and the points its convex edges offer; where two
 * hulls meet, and when two ships meet. The subjects are {@link HullDistance}, {@link TerrainShape} and
 * {@link ShipPairCollider}. The ORACLE is the experiment's own: every hull is built so its envelope is known by
 * construction — a shell whose enclosed interior the test names, or a height field, which encloses no air — and the
 * expected distance is a brute-force minimum over that declared cell set, sharing nothing with the bake.</p>
 *
 * <p>Not seen: where production's cells come from (a ship's blocks), the terrain collider's own search, which reads a
 * world ({@code WorldPhysicsCollider#findContacts}), the threads, and the integrator ({@code PhysicsCalculations}). A
 * real hull on a real pad is the harness's ({@code TierTwoCraftFlightModelGroupTest}).</p>
 */
public class CollisionLawsTest {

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
     * A constant: how far a held hull's points stand above their support, blocks — an experiment input, within
     * the step's skin (a contact at all, INV-VSK-33), of the order a hull held at its surface keeps.
     */
    private static final double HELD_GAP = 0.002D;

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
        ContactSolve.solve(contacts, v, w, 1.0D / MASS, invInertia(), DT,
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
    @RedWitness(member = "ContactSolve#solve(List,double,double,double,double,int,boolean)",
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
    @RedWitness(member = "ContactSolve#solve(List,double,double,double,double,int,boolean)",
            at = "if (magnitude > STATIC_FRICTION_COEFFICIENT * c.pushed) {",
            replacedBy = "if (magnitude > 0.0D) {", fails = "INV-VSK-15 nudged", on = "2026-10-19")
    @Test
    public void aHullNudgedOnItsSupportStopsInTheStep() {
        standAMinute("nudged", new Vector3d(NUDGE, 0.0D, 0.0D));
    }

    /**
     * The contacts of a hull held over a support: the underside points, a {@code gap} still open along
     * {@code axis} into it, bound to {@code body} and pushing nothing.
     */
    private static List<ContactSolve.Contact> heldContacts(ContactSolve.Body body, Vector3d axis, double gap) {
        List<Vector3d> points = underside();
        List<ContactSolve.Contact> step = new ArrayList<>();
        for (int i = 0; i < points.size(); i++) {
            step.add(new ContactSolve.Contact(new ContactSolve.Key(i, 0, ContactSolve.face(down())),
                    new Vector3d(points.get(i)), axis, gap).between(body, null));
        }
        return step;
    }

    /**
     * INV-VSK-28's resting half: a hull held at its support's surface — its contacts lying the way gravity
     * pulls and pushing nothing, because whatever holds it keeps gravity off it — is carried by the stand: the
     * support taken for such a step is the contacts it stands on, not NONE. The hold that keeps a craft
     * motionless over its pad is this hull (SHIPCTL-21's idle hold), and its burn turns on exactly this count.
     * A hull closing on its support faster than the rest bound — one engine second of free fall — stands on
     * nothing, and a hull whose contacts lie across gravity (a wall it brushes) stands on nothing either,
     * pushed or not.
     */
    @Pins("INV-VSK-28")
    @Regions(of = "INV-VSK-28", value = {"held at the surface", "falling onto it", "brushing a wall"})
    @RedWitness(member = "WorldPhysicsCollider.Support#standing",
            at = "if (selfSide ? c.axis.dot(gravity) <= 0.0D : -c.axis.dot(gravity) <= 0.0D) {",
            replacedBy = "if (Boolean.FALSE) {",
            fails = "INV-VSK-28 brushing a wall", on = "2026-12-16")
    @Test
    public void aHullHeldAtItsSupportsSurfaceIsCarriedAndOneFallingOntoItIsNot() {
        Vector3d gravity = new Vector3d(0.0D, -G, 0.0D);
        ContactSolve.Body held = new ContactSolve.Body(new Vector3d(), new Vector3d(),
                1.0D / MASS, invInertia(), 0.0D);
        List<ContactSolve.Contact> floor = heldContacts(held, down(), -HELD_GAP);
        List<ContactSolve.Contact> wall = heldContacts(held, east(), -HELD_GAP);
        assertEquals("INV-VSK-28 held at the surface: every contact under gravity carries the hull", floor.size(),
                WorldPhysicsCollider.Support.standing(held, floor, gravity, DT).count());
        ContactSolve.Body falling = new ContactSolve.Body(new Vector3d(0.0D, -G, 0.0D), new Vector3d(),
                1.0D / MASS, invInertia(), 0.0D);
        List<ContactSolve.Contact> floorOfTheFalling = heldContacts(falling, down(), -HELD_GAP);
        assertEquals("INV-VSK-28 falling onto it, one engine second of free fall: nothing carries", 0,
                WorldPhysicsCollider.Support.standing(falling, floorOfTheFalling, gravity, DT).count());
        assertEquals("INV-VSK-28 brushing a wall: nothing carries", 0,
                WorldPhysicsCollider.Support.standing(held, wall, gravity, DT).count());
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
    @RedWitness(verdict = "INV-VSK-14 dropped", member = "ContactSolve#solve(List,double,double,double,double,int,boolean)",
            at = "c.target = -POSITION_CORRECTION * sunk - restitution * closing;",
            replacedBy = "c.target = -POSITION_CORRECTION * sunk;", fails = "INV-VSK-14 dropped", on = "2026-10-23")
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
    @RedWitness(verdict = "INV-VSK-16 merge", member = "ContactSolve.Key#equals",
            at = "return hull == k.hull && corner == k.corner && face == k.face;", replacedBy = "return this == k;",
            fails = "INV-VSK-16 merge", on = "2026-10-21")
    @RedWitness(verdict = "INV-VSK-16 equivalence", member = "ContactSolve.StepContacts#offer",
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
        ContactSolve.solve(fresh, v, w, 1.0D / MASS, invInertia(), DT, ContactSolve.restitutionThreshold(G, DT),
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

    /**
     * INV-VSK-37: a detached impulse must equal the solved momentum change, in either search direction.
     * Six cardinal directions precede ninety seeded oblique ones. Unit inverse inertia is an experiment
     * input; a two-block reach bounds these bodies, and no convergence cutoff is used in the solve.
     */
    @Pins("INV-VSK-37")
    @Regions(of = "INV-VSK-37", value = {"terrain", "ship pair", "reverse contact", "friction", "no impulse", "normal direction"})
    @RedWitness(verdict = "reported momentum", member = "ContactSolve#impulsePoint",
            at = "double sign = reverse ? -1.0D : 1.0D;", replacedBy = "double sign = 1.0D;",
            fails = "reported momentum", on = "2026-11-25")
    @RedWitness(verdict = "reported momentum", member = "ContactSolve#impulsePoint",
            at = "sign * c.friction.x, sign * c.friction.y, sign * c.friction.z",
            replacedBy = "0.0D, 0.0D, 0.0D", fails = "reported momentum", on = "2026-11-25")
    @RedWitness(verdict = "reported world point", member = "ContactSolve#impulsePoint",
            at = "Vector3dc arm = reverse ? c.inOther : c.inBody;", replacedBy = "Vector3dc arm = c.inBody;",
            fails = "reported world point", on = "2026-11-25")
    @RedWitness(verdict = "no transferred impulse", member = "ContactSolve#impulsePoint",
            at = "if (c.pushed == 0.0D && c.friction.lengthSquared() == 0.0D) {", replacedBy = "if (Boolean.FALSE) {",
            fails = "no transferred impulse", on = "2026-11-25")
    @Test
    public void collisionImpulseReportsAccountForTheSolvedMomentum() {
        java.util.Random random = new java.util.Random(371125L);
        int terrain = 0, paired = 0, reversed = 0, friction = 0, aligned = 0, oblique = 0;
        for (int sample = 0; sample < 96; sample++) {
            boolean ground = sample % 4 == 0;
            double sign = sample % 2 == 0 ? 1 : -1;
            Vector3d axis = sample < 6 ? new Vector3d(sample / 2 == 0 ? sign : 0,
                    sample / 2 == 1 ? sign : 0, sample / 2 == 2 ? sign : 0)
                    : new Vector3d(random.nextDouble() - .5, random.nextDouble() - .5, random.nextDouble() - .5).normalize();
            Vector3d tangent = axis.cross(new Vector3d(.3, .7, -.2), new Vector3d()).normalize();
            double mass = 1 + random.nextDouble() * 20, otherMass = 1 + random.nextDouble() * 20;
            Vector3d v = new Vector3d(axis).mul(8).fma(3, tangent);
            Vector3d ov = new Vector3d(axis).mul(-2);
            ContactSolve.Body body = new ContactSolve.Body(v, new Vector3d(), 1 / mass, new Matrix3d().identity(), 2);
            ContactSolve.Body other = ground ? null : new ContactSolve.Body(ov, new Vector3d(),
                    1 / otherMass, new Matrix3d().identity(), 2);
            Vector3d before = new Vector3d(v).mul(mass), otherBefore = new Vector3d(ov).mul(otherMass);
            Vector3d centre = new Vector3d(4000 + sample, 150, -4000 - sample);
            java.util.List<ContactSolve.Contact> direct = new java.util.ArrayList<>();
            java.util.List<ContactSolve.Contact> reverse = new java.util.ArrayList<>();
            java.util.List<ContactSolve.Contact> contacts = new java.util.ArrayList<>();
            for (int p = 0; p <= sample % 3; p++) {
                Vector3d arm = new Vector3d(axis).mul(.5).fma(.1 * p, tangent);
                Vector3d otherArm = new Vector3d(arm).sub(axis);
                boolean backwards = !ground && (sample + p) % 2 == 0;
                ContactSolve.Key key = new ContactSolve.Key(p, 0, 0);
                ContactSolve.Contact c = ground ? new ContactSolve.Contact(key, arm, axis, 0)
                        : backwards ? new ContactSolve.Contact(key, otherArm, arm, new Vector3d(axis).negate(), 0)
                        : new ContactSolve.Contact(key, arm, otherArm, axis, 0);
                c.between(backwards ? other : body, backwards ? body : other);
                (backwards ? reverse : direct).add(c);
                contacts.add(c);
                reversed += backwards ? 1 : 0;
            }
            ContactSolve.solve(contacts, DT, ContactSolve.restitutionThreshold(0, DT), .52, .5, 32, false);
            java.util.UUID id = new java.util.UUID(1, sample), otherId = ground ? null : new java.util.UUID(2, sample);
            int nonzero = (axis.x != 0 ? 1 : 0) + (axis.y != 0 ? 1 : 0) + (axis.z != 0 ? 1 : 0);
            aligned += nonzero == 1 ? 1 : 0;
            oblique += nonzero > 1 ? 1 : 0;
            dev.stannismod.stellurgy.api.event.ShipCollisionImpulseEvent.Report report =
                    ContactSolve.impulseReport(id, otherId, centre, sample + 1L, DT, direct, reverse).get();
            Vector3d reported = new Vector3d(report.impulseX, report.impulseY, report.impulseZ);
            Vector3d changed = new Vector3d(v).mul(mass).sub(before);
            double tolerance = MOMENTUM_ROUNDING * Math.max(1, before.length());
            assertTrue("reported momentum: sample=" + sample + " axis=" + axis + " mass=" + mass
                            + " terrain=" + ground + " reported=" + reported + " actual=" + changed,
                    reported.distance(changed) <= tolerance);
            if (!ground) {
                assertTrue("reported opposite momentum: " + sample,
                        reported.add(new Vector3d(ov).mul(otherMass).sub(otherBefore), new Vector3d()).length() <= tolerance);
            }
            for (dev.stannismod.stellurgy.api.event.ShipCollisionImpulseEvent.Point p : report.points) {
                Vector3d offset = new Vector3d(p.x, p.y, p.z).sub(centre);
                assertTrue("reported world point: " + sample + " " + offset,
                        Math.abs(offset.dot(axis) - .5) <= GRID_ROUNDING
                                && Math.abs(offset.dot(tangent)) <= .2 + GRID_ROUNDING);
                friction += p.frictionX * p.frictionX + p.frictionY * p.frictionY + p.frictionZ * p.frictionZ > 0 ? 1 : 0;
            }
            terrain += ground ? 1 : 0;
            paired += ground ? 0 : 1;
        }
        requireRegion("impulse regions: terrain=" + terrain + " pair=" + paired + " reverse=" + reversed
                        + " friction=" + friction,
                terrain == 24 && paired == 72 && reversed >= 36 && friction >= 48 && aligned == 6 && oblique == 90);
        ContactSolve.Contact untouched = new ContactSolve.Contact(new ContactSolve.Key(0, 0, 0),
                new Vector3d(0, -.5, 0), new Vector3d(0, -1, 0), -1);
        untouched.between(new ContactSolve.Body(new Vector3d(), new Vector3d(), 1,
                new Matrix3d().identity(), 2), null);
        ContactSolve.solve(java.util.Collections.singletonList(untouched), DT,
                ContactSolve.restitutionThreshold(0, DT), .52, .5, 32, false);
        assertTrue("no transferred impulse must produce no report", !ContactSolve.impulseReport(
                new java.util.UUID(1, 1), null, new Vector3d(), 1L, DT,
                java.util.Collections.singletonList(untouched), java.util.Collections.emptyList()).isPresent());
    }

    /** INV-VSK-37: a publication owns its points; subsequent producer edits cannot rewrite an earlier step. */
    @Pins("INV-VSK-37")
    @Regions(of = "INV-VSK-37", value = {"later step"})
    @RedWitness(verdict = "a later step cannot change", member = "ShipCollisionImpulseEvent.Report#Report",
            at = "new java.util.ArrayList<>(points)", replacedBy = "points",
            fails = "a later step cannot change", on = "2026-11-25")
    @RedWitness(verdict = "a later step cannot change", member = "ShipCollisionImpulseEvent.Report#Report",
            at = "normal += Math.sqrt(p.normalX * p.normalX + p.normalY * p.normalY + p.normalZ * p.normalZ);",
            replacedBy = "normal += 0;", fails = "a later step cannot change", on = "2026-11-25")
    @Test
    public void aCollisionImpulseReportKeepsItsCompletedStepsPoints() {
        java.util.List<dev.stannismod.stellurgy.api.event.ShipCollisionImpulseEvent.Point> points = new java.util.ArrayList<>();
        points.add(new dev.stannismod.stellurgy.api.event.ShipCollisionImpulseEvent.Point(4, 5, 6, 1, 2, 3, .5, -.5, 0));
        dev.stannismod.stellurgy.api.event.ShipCollisionImpulseEvent.Report first =
                new dev.stannismod.stellurgy.api.event.ShipCollisionImpulseEvent.Report(new java.util.UUID(1, 1), null, 1L, DT, points);
        points.clear();
        points.add(new dev.stannismod.stellurgy.api.event.ShipCollisionImpulseEvent.Point(7, 8, 9, -2, -4, -6, 0, 0, .5));
        dev.stannismod.stellurgy.api.event.ShipCollisionImpulseEvent.Report second =
                new dev.stannismod.stellurgy.api.event.ShipCollisionImpulseEvent.Report(first.ship, null, 2L, DT, points);
        assertTrue("a later step cannot change an earlier report's points or sum",
                first.points.size() == 1 && first.points.get(0).x == 4 && first.impulseX == 1.5
                        && first.impulseY == 1.5 && first.impulseZ == 3
                        && first.normalImpulse == Math.sqrt(14)
                        && second.points.get(0).x == 7 && second.impulseX == -2);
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
        ContactSolve.solve(contacts, DT, ContactSolve.restitutionThreshold(0.0D, DT),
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
    @RedWitness(verdict = "INV-VSK-24 momentum", member = "ContactSolve#apply(Contact,Vector3dc,Vector3d)",
            at = "c.other.v.fma(-c.other.invMass, impulse);", replacedBy = "",
            fails = "INV-VSK-24 momentum", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-24 relative", member = "ContactSolve#relativeVelocity",
            at = "if (c.other != null) {", replacedBy = "if (Boolean.FALSE) {",
            fails = "INV-VSK-24 relative", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-24 both or neither", member = "ContactSolve#solve(List,double,double,double,double,int,boolean)",
            at = "&& (c.other == null || -c.axis.dot(c.inOther) > 0.0D)", replacedBy = "",
            fails = "INV-VSK-24 both or neither", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-24 terrain", member = "ContactSolve#invMass(Contact,Vector3dc,Vector3d)",
            at = "c.other == null ? self",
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
        ContactSolve.solve(one, DT, ContactSolve.restitutionThreshold(0.0D, DT), e,
                WorldPhysicsCollider.KINETIC_FRICTION_COEFFICIENT, PASSES, false);
        Slab nearControl = new Slab(MASS, 3, 1, 3, new Vector3d(0, 0, 0));
        Slab farControl = new Slab(MASS, 3, 1, 3, new Vector3d(3.0D, 0, 0));
        nearControl.v.set(2, 0, 0);
        farControl.v.set(-2, 0, 0);
        List<ContactSolve.Contact> control = new ArrayList<>();
        control.add(between(nearControl, farControl, point, new Vector3d(1, 0, 0), 2, 0, null));
        ContactSolve.solve(control, DT, ContactSolve.restitutionThreshold(0.0D, DT), e,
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
        ContactSolve.solve(terrain, DT, ContactSolve.restitutionThreshold(G, DT), e,
                WorldPhysicsCollider.KINETIC_FRICTION_COEFFICIENT, PASSES, false);
        ContactSolve.solve(againstInfinite, DT, ContactSolve.restitutionThreshold(G, DT), e,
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
                island.solve(DT, ContactSolve.restitutionThreshold(G, DT), WorldPhysicsCollider.COEFFICIENT_OF_RESTITUTION,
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
                    island.solve(DT, ContactSolve.restitutionThreshold(G, DT), WorldPhysicsCollider.COEFFICIENT_OF_RESTITUTION,
                            WorldPhysicsCollider.KINETIC_FRICTION_COEFFICIENT);
                }
                lastAlone.get(k).clear();
                for (ContactSolve.Contact c : a) {
                    lastAlone.get(k).put(c.key(), c);
                }
            }
            for (ContactIslands.Island island : ContactIslands.of(java.util.Arrays.asList(together[0].body,
                    together[1].body), both)) {
                island.solve(DT, ContactSolve.restitutionThreshold(G, DT), WorldPhysicsCollider.COEFFICIENT_OF_RESTITUTION,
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
            at = "if (bodies.get(i).moved > SETTLED_SPEED) {", replacedBy = "if (Boolean.TRUE) {",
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
                ran = island.solve(DT, ContactSolve.restitutionThreshold(G, DT),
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
    @RedWitness(verdict = "INV-VSK-28 counted", member = "WorldPhysicsCollider.Support#of",
            at = "} else if (c.other() == body && -c.axis.dot(gravity) > 0.0D) {",
            replacedBy = "} else if (c.other() == body && c.axis.dot(gravity) > 0.0D) {",
            fails = "INV-VSK-28 counted", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-28 velocity", member = "WorldPhysicsCollider.Support#of",
            at = "sum.add(c.self().velocityAt(c.inBody, at));", replacedBy = "",
            fails = "INV-VSK-28 velocity", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-28 rest", member = "WorldPhysicsCollider.Support#holdsAtRest",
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
                island.solve(DT, ContactSolve.restitutionThreshold(gravity.length(), DT),
                        WorldPhysicsCollider.COEFFICIENT_OF_RESTITUTION, WorldPhysicsCollider.KINETIC_FRICTION_COEFFICIENT);
            }
            return s;
        }
    }

    // ---- gaps: speculative contacts and the bounce they hand on (INV-VSK-33, INV-VSK-34) ---------------------------

    /** A constant: what "at the surface" is judged to — a texture pixel, 1/16 block, the least a player can see. */
    private static final double PIXEL = 1.0D / 16.0D;

    /**
     * A constant: the phases of a step a fast flight is started at — eight, so the gap left before the step that
     * reaches the other hull takes every eighth of a step's travel, the one a tunnel lives in among them.
     */
    private static final int PHASES = 8;

    /** A constant: the fastest flight the acceptance names, plate into wall, blocks per engine second (ruled 2026-10-22). */
    private static final double ACCEPTED_SPEED = 300.0D;

    /** A constant: how far the kinetic energy a head-on hit keeps may lie from (1 + e²) / 2 — 0.05, the acceptance ruled. */
    private static final double KE_ALLOWANCE = 0.05D;

    /**
     * A constant: the most steps a flight is given, three engine seconds — a flight here reaches the other hull within
     * a second and has parted from it, or passed it, within the next.
     */
    private static final int FLIGHT_STEPS = 180;

    /**
     * INV-VSK-33: a point within the step's skin of another hull is a gap of the step, a point beyond it nothing; a
     * gap the point would close in the step is closed at the surface, one it would not is left as it was; and a fast
     * plate flown into a wall from every phase of the step neither passes through nor tunnels.
     *
     * <p>Two one-block plates, 1 × 5 × 5, faces squarely across x, equal masses, zero gravity, through the steps a
     * physics loop takes ({@link Flight}). BEYOND THE SKIN: at rest, the skin is production's margin, and the plates
     * stand one and a half margins apart — no contact. WITHIN THE SKIN: at rest half a margin apart — every point of each
     * facing face (100 each way, four on each of 25 faces, by construction) is a gap as deep as the plates are apart.
     * NOT CLOSING: approaching at a speed that covers half the gap in a step — gaps, and the bodies' velocities left
     * exactly as they arrived. CLOSING IN THE STEP: at a block a step, half a block apart — after the step the plates
     * are at each other's surface, to a texture pixel, where with nothing done they would overlap by half a block.
     * PLATE INTO WALL: from 60 to the 300 the acceptance names, each from {@link #PHASES} phases, the plate never ends
     * beyond the wall, with a touch or without one.</p>
     */
    @Pins("INV-VSK-33")
    @Regions(of = "INV-VSK-33", value = {"beyond the skin", "within the skin", "not closing", "closing in the step",
            "plate into wall"})
    @RedWitness(verdict = "INV-VSK-33 beyond the skin", member = "ContactSolve#skin",
            at = "return Math.min(band, speed * dt + SKIN_MARGIN);",
            replacedBy = "return Math.min(band, speed * dt + 2.0D * SKIN_MARGIN);",
            fails = "INV-VSK-33 beyond the skin", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-33 within the skin", member = "ShipPairCollider#pointsOfIn",
            at = "if (!(d < skin) || gradient.lengthSquared() == 0.0D) {",
            replacedBy = "if (!(d < 0.0D) || gradient.lengthSquared() == 0.0D) {",
            fails = "INV-VSK-33 within the skin", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-33 not closing", member = "ContactSolve#solve(List,double,double,double,double,int,boolean)",
            at = "c.target = c.depth < 0.0D ? -c.depth / dt : -POSITION_CORRECTION * c.depth;",
            replacedBy = "c.target = c.depth < 0.0D ? 0.0D : -POSITION_CORRECTION * c.depth;",
            fails = "INV-VSK-33 not closing", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-33 closing in the step", member = "ContactSolve#solve(List,double,double,double,double,int,boolean)",
            at = "c.target = c.depth < 0.0D ? -c.depth / dt : -POSITION_CORRECTION * c.depth;",
            replacedBy = "c.target = c.depth < 0.0D ? -2.0D * c.depth / dt : -POSITION_CORRECTION * c.depth;",
            fails = "INV-VSK-33 closing in the step", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-33 plate into wall", member = "ContactSolve#skin",
            at = "return Math.min(band, speed * dt + SKIN_MARGIN);",
            replacedBy = "return Math.min(Math.min(band, 1.5D), speed * dt + SKIN_MARGIN);",
            fails = "INV-VSK-33 plate into wall", on = "2026-10-23")
    @Test
    public void aGapClosesNoFasterThanItselfAndAFastHullDoesNotPassThrough() {
        double margin = ContactSolve.SKIN_MARGIN;

        Flight beyond = Flight.plates(1.5D * margin, 0.0D);
        beyond.step();
        assertTrue("INV-VSK-33 beyond the skin: plates at rest " + 1.5D * margin + " apart, past the skin of " + margin
                + ", must make no contact; they made " + beyond.contacts.size(), beyond.contacts.isEmpty());

        double near = margin / 2.0D;
        Flight within = Flight.plates(near, 0.0D);
        within.step();
        int deep = 0;
        int alignedInterior = 0;
        for (ContactSolve.Contact c : within.contacts) {
            deep += Math.abs(c.depth() + near) <= GRID_ROUNDING && Math.abs(c.axis().x) > 0.0D ? 1 : 0;
            if (c.inBody().y * 2 != Math.rint(c.inBody().y * 2)
                    && Math.abs(Math.abs(c.axis().x) - 1.0D) <= GRID_ROUNDING) alignedInterior++;
        }
        assertTrue("INV-VSK-33 within the skin: plates at rest " + near + " apart must meet at every point of each "
                + "facing face (" + 2 * FACING_POINTS + "), each a gap of -" + near + " along x; " + deep + " of "
                + within.contacts.size() + " were", within.contacts.size() == 2 * FACING_POINTS
                && deep == 2 * FACING_POINTS && alignedInterior == 2 * 25 * 4);

        double slow = 0.5D * 0.04D / DT;
        Flight open = Flight.plates(0.04D, slow);
        Vector3d arrivedA = new Vector3d(open.v[0]);
        Vector3d arrivedB = new Vector3d(open.v[1]);
        open.step();
        requireRegion("not closing: plates 0.04 apart closing half of it in the step must have gaps (" + open.gaps + ")",
                open.gaps > 0);
        assertTrue("INV-VSK-33 not closing: a gap the step does not close must leave the velocities as they arrived; "
                        + arrivedA + " / " + arrivedB + " became " + open.solvedV[0] + " / " + open.solvedV[1],
                open.solvedV[0].equals(arrivedA) && open.solvedV[1].equals(arrivedB));

        Flight closing = Flight.plates(0.5D, 1.0D / DT);
        closing.step();
        requireRegion("closing in the step: half a block apart at a block a step, the plates must have met as gaps ("
                + closing.gaps + ")", closing.gaps > 0 && !closing.touched);
        assertTrue("INV-VSK-33 closing in the step: half a block apart at a block a step, the plates must end the "
                + "step at each other's surface, to a texture pixel; they are " + closing.gap() + " apart",
                Math.abs(closing.gap()) <= PIXEL);

        int passed = 0;
        int tunnelled = 0;
        int flights = 0;
        int met = 0;
        int gapsClosed = 0;
        StringBuilder failed = new StringBuilder();
        for (double speed : new double[]{60.0D, 150.0D, 223.6D, ACCEPTED_SPEED}) {
            for (int k = 0; k < PHASES; k++) {
                double start = speed * DT * (2.0D + k / (double) PHASES);
                Flight f = Flight.plates(start, speed);
                for (int s = 0; s < FLIGHT_STEPS; s++) {
                    f.step();
                }
                flights++;
                met += f.everTouched || f.everClosedAGap ? 1 : 0;
                gapsClosed += f.everClosedAGap ? 1 : 0;
                boolean through = f.at[0].x > f.at[1].x;
                if (through) {
                    if (f.everTouched || f.everClosedAGap) {
                        passed++;
                    } else {
                        tunnelled++;
                    }
                    failed.append(String.format(" %.1f b/s phase %d;", speed, k));
                }
            }
        }
        assertTrue("INV-VSK-33 plate into wall: no plate may end beyond the wall; " + passed + " passed through, "
                + tunnelled + " tunnelled:" + failed, passed == 0 && tunnelled == 0);
        requireRegion("plate into wall: every flight must have met the wall, most by a gap closed by its rows (" + met
                + " met, " + gapsClosed + " by a gap, of " + flights + ")", met == flights && gapsClosed > flights / 2);
    }

    /**
     * INV-VSK-34: a gap the solve closed above the threshold bounces on the next step at the coefficient of
     * restitution times the speed it closed at, and one closed below it does not; a gap left open hands nothing on;
     * and equal hulls meeting head-on keep (1 + e²) / 2 of their kinetic energy.
     *
     * <p>Two slabs, 5 × 2 × 5, faces squarely across x, equal masses, zero gravity — so the threshold is the engine's
     * slop ({@link ContactSolve#restitutionThreshold} at no gravity) — through the steps a physics loop takes
     * ({@link Flight}). SETTLING: at half the threshold, a gap it closes in the step: the step after, no bounce. LEFT
     * OPEN: flown in from afar, so the gap is left open on step after step while it closes at an impact's speed; on the
     * step it closes the slabs end at each other's surface, to a texture pixel — not turned back short of it, which is
     * what a bounce handed on from an open gap would do. IMPACT: the step after, they part at e times the speed the gap
     * closed at, within what the energy allowance leaves e ({@link #KE_ALLOWANCE} over e). HEAD-ON: from just past the
     * threshold to the fastest the hull's band leaves the skin, each flight keeps (1 + e²) / 2 of its kinetic energy to
     * {@link #KE_ALLOWANCE}, e being production's coefficient, the ruled 0.635 at 0.52.</p>
     */
    @Pins("INV-VSK-34")
    @Regions(of = "INV-VSK-34", value = {"settling", "left open", "impact", "head-on"})
    @RedWitness(verdict = "INV-VSK-34 settling", member = "ContactSolve#solve(List,double,double,double,double,int,boolean)",
            at = "if (closing > restitutionThreshold) {",
            replacedBy = "if (closing > 0.0D) {", fails = "INV-VSK-34 settling", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-34 left open", member = "ContactSolve.Contact#carryOver",
            at = "impact = previous.depth < 0.0D && previous.pushed > 0.0D ? previous.approach : 0.0D;",
            replacedBy = "impact = previous.depth < 0.0D ? previous.approach : 0.0D;",
            fails = "INV-VSK-34 left open", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-34 impact", member = "ContactSolve.Contact#carryOver",
            at = "impact = previous.depth < 0.0D && previous.pushed > 0.0D ? previous.approach : 0.0D;",
            replacedBy = "impact = 0.0D;", fails = "INV-VSK-34 impact", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-34 head-on", member = "ContactSolve#skin",
            at = "return Math.min(band, speed * dt + SKIN_MARGIN);",
            replacedBy = "return Math.min(Math.min(band, 1.0D), speed * dt + SKIN_MARGIN);",
            fails = "INV-VSK-34 head-on", on = "2026-10-23")
    @Test
    public void aGapThatClosesOnAnImpactBouncesOnTheNextStep() {
        double e = WorldPhysicsCollider.COEFFICIENT_OF_RESTITUTION;
        double threshold = ContactSolve.restitutionThreshold(0.0D, DT);

        double settle = threshold / 2.0D;
        Flight settling = Flight.slabs(settle * DT / 2.0D, settle);
        settling.step();
        requireRegion("settling: a gap closed at half the threshold must have been closed by its rows ("
                + settling.gapClosed + ")", settling.gapClosed);
        settling.step();
        assertTrue("INV-VSK-34 settling: closed at " + settle + ", under the threshold of " + threshold + ", the slabs "
                + "must not part the step after; they part at " + -settling.relativeOut(),
                -settling.relativeOut() <= BOUNCE_SHARE * e * settle);

        double impactSpeed = 40.0D;
        // Started so that, five steps in, the gap lies inside the skin and beyond the step's travel: open at speed.
        Flight flown = Flight.slabs(impactSpeed * DT * 6.04D, impactSpeed);
        int openSteps = 0;
        double closedAt = Double.NaN;
        double gapAfterClosing = Double.NaN;
        double partedAt = Double.NaN;
        for (int s = 0; s < FLIGHT_STEPS && Double.isNaN(partedAt); s++) {
            flown.step();
            if (!Double.isNaN(closedAt)) {
                partedAt = -flown.relativeOut();
            } else if (flown.gapClosed) {
                closedAt = flown.relativeIn;
                gapAfterClosing = flown.gap();
            } else if (flown.gaps > 0 && flown.relativeIn > threshold) {
                openSteps++;
            }
        }
        requireRegion("left open: flown in at " + impactSpeed + ", the gap must have been left open at an impact's "
                + "speed on some step, then closed (" + openSteps + " open, closed at " + closedAt + ")",
                openSteps > 0 && closedAt > threshold);
        assertTrue("INV-VSK-34 left open: on the step their gap closed the slabs must end at each other's surface, to a "
                + "texture pixel; they are " + gapAfterClosing + " apart", Math.abs(gapAfterClosing) <= PIXEL);
        assertTrue("INV-VSK-34 impact: closed at " + closedAt + ", the slabs must part the step after at " + e
                + " of it, to " + KE_ALLOWANCE / e + "; they part at " + partedAt / closedAt + " of it",
                Math.abs(partedAt / closedAt - e) <= KE_ALLOWANCE / e);

        double kept = (1.0D + e * e) / 2.0D;
        double fastest = (WorldPhysicsCollider.HULL_BAND - ContactSolve.SKIN_MARGIN) / DT;
        StringBuilder off = new StringBuilder();
        int hits = 0;
        for (double speed : new double[]{2.0D * threshold, 10.0D, 40.0D, 100.0D, 200.0D, 0.95D * fastest}) {
            Flight f = Flight.slabs(speed * DT * 2.37D, speed);
            double before = f.kineticEnergy();
            for (int s = 0; s < FLIGHT_STEPS; s++) {
                f.step();
            }
            hits += f.everClosedAGap ? 1 : 0;
            double ratio = f.kineticEnergy() / before;
            if (!(Math.abs(ratio - kept) <= KE_ALLOWANCE) || !(f.at[0].x < f.at[1].x)) {
                off.append(String.format(" %.1f b/s kept %.4f, %s;", speed, ratio,
                        f.at[0].x < f.at[1].x ? "apart" : "passed through"));
            }
        }
        assertTrue("INV-VSK-34 head-on: equal slabs must keep " + kept + " of their kinetic energy, to " + KE_ALLOWANCE
                + ", and stay on their own sides:" + off, off.length() == 0);
        requireRegion("head-on: every flight's gap must have been closed by its rows (" + hits + " of 6)", hits == 6);
    }

    /**
     * A constant: how near a gap's depth comes to the construction's — a distance stored as a float in the grid, a few
     * blocks across, is exact to a part in 2^24 of it, and a flat face's distance is interpolated exactly.
     */
    private static final double GRID_ROUNDING = 1.0e-5D;

    /** A constant: a 5 × 5 face has 100 quarter points and a 6 × 6 lattice of distinct vertices. */
    private static final int FACING_POINTS = 100 + 36;

    /**
     * Two box hulls baked by production with production's band, flown at each other along x in zero gravity through
     * the steps a physics loop takes: their encounter found and searched by production ({@link ShipPairCollider}) at
     * the skin production gives the pair, every contact bound to its bodies and solved as one island
     * ({@link ContactIslands}), the encounter ended — and then the step integrated, which is the experiment's own:
     * each hull moved by its velocity and turned by its turn over the step, its inertia turned with it. Equal masses,
     * so a hit's momentum and energy have their textbook form. The first hull starts on the minus side.
     */
    private static final class Flight {
        final ShipPairCollider pairs = new ShipPairCollider();
        final List<UUID> ids = Arrays.asList(new UUID(0L, 1L), new UUID(0L, 2L));
        final HullDistance[] hull = new HullDistance[2];
        final Vector3d[] size = new Vector3d[2];
        final Vector3d[] at = {new Vector3d(), new Vector3d()};
        final Quaterniond[] turn = {new Quaterniond(), new Quaterniond()};
        final Vector3d[] v = {new Vector3d(), new Vector3d()};
        final Vector3d[] w = {new Vector3d(), new Vector3d()};
        /** The velocities as the last step's solve left them, before they were integrated. */
        final Vector3d[] solvedV = {new Vector3d(), new Vector3d()};
        List<ContactSolve.Contact> contacts = new ArrayList<>();
        /** The first hull's velocity along x less the second's, as the last step arrived, and as its solve left it. */
        double relativeIn;
        double relativeOut;
        /** Of the last step: how many contacts were gaps; whether any point was inside; whether a gap's row pushed. */
        int gaps;
        boolean touched;
        boolean gapClosed;
        boolean everTouched;
        boolean everClosedAGap;

        private Flight(int nx, int ny, int nz, double gap, double speed) {
            for (int i = 0; i < 2; i++) {
                hull[i] = HullDistance.bake(0, 0, 0, nx, ny, nz, (x, y, z) -> true, WorldPhysicsCollider.HULL_BAND);
                size[i] = new Vector3d(nx, ny, nz);
            }
            at[0].set(-(nx + gap), 0, 0);
            v[0].set(speed, 0, 0);
        }

        /** Two 1 × 5 × 5 plates {@code gap} apart, the first closing on the second at {@code speed}. */
        static Flight plates(double gap, double speed) {
            return new Flight(1, 5, 5, gap, speed);
        }

        /** Two 5 × 2 × 5 slabs {@code gap} apart, the first closing on the second at {@code speed}. */
        static Flight slabs(double gap, double speed) {
            return new Flight(5, 2, 5, gap, speed);
        }

        /** The gap along x between the first hull's leading face and the second's trailing one; below zero, overlap. */
        double gap() {
            return (at[1].x - size[1].x / 2.0D) - (at[0].x + size[0].x / 2.0D);
        }

        double relativeOut() {
            return relativeOut;
        }

        /** Both hulls' kinetic energy, moving and turning. */
        double kineticEnergy() {
            double sum = 0.0D;
            for (int i = 0; i < 2; i++) {
                Vector3d iw = inertia(i).transform(w[i], new Vector3d());
                sum += 0.5D * MASS * v[i].lengthSquared() + 0.5D * w[i].dot(iw);
            }
            return sum;
        }

        /** Hull {@code i}'s inertia about its centre of mass in the world: a solid box of {@link #MASS}, turned. */
        Matrix3d inertia(int i) {
            Vector3d s = size[i];
            Matrix3d local = new Matrix3d(MASS * (s.y * s.y + s.z * s.z) / 12.0D, 0, 0,
                    0, MASS * (s.x * s.x + s.z * s.z) / 12.0D, 0, 0, 0, MASS * (s.x * s.x + s.y * s.y) / 12.0D);
            Matrix3d r = new Matrix3d().set(turn[i]);
            return new Matrix3d(r).mul(local).mul(new Matrix3d(r).transpose());
        }

        void step() {
            List<ShipTransform> poses = new ArrayList<>();
            List<ContactSolve.Body> bodies = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                Vector3d centre = new Vector3d(size[i]).mul(0.5D);
                poses.add(new ShipTransform(at[i], turn[i], centre));
                bodies.add(new ContactSolve.Body(v[i], w[i], 1.0D / MASS, inertia(i).invert(), centre.length()));
            }
            relativeIn = v[0].x - v[1].x;
            List<ContactSolve.Contact> all = new ArrayList<>();
            for (ShipPairCollider.Encounter e : pairs.beginStep(ids, Arrays.asList(hull), poses, bodies, DT, true)) {
                e.search();
                for (ContactSolve.Contact c : e.firstInSecond()) {
                    all.add(c.between(bodies.get(e.firstIndex()), bodies.get(e.secondIndex())));
                }
                for (ContactSolve.Contact c : e.secondInFirst()) {
                    all.add(c.between(bodies.get(e.secondIndex()), bodies.get(e.firstIndex())));
                }
            }
            for (ContactIslands.Island island : ContactIslands.of(bodies, all)) {
                island.solve(DT, ContactSolve.restitutionThreshold(0.0D, DT),
                        WorldPhysicsCollider.COEFFICIENT_OF_RESTITUTION, WorldPhysicsCollider.KINETIC_FRICTION_COEFFICIENT);
            }
            pairs.endStep();
            contacts = all;
            gaps = 0;
            touched = false;
            gapClosed = false;
            for (ContactSolve.Contact c : all) {
                gaps += c.depth() < 0.0D ? 1 : 0;
                touched |= c.depth() >= 0.0D;
                gapClosed |= c.depth() < 0.0D && c.pushed() > 0.0D;
            }
            everTouched |= touched;
            everClosedAGap |= gapClosed;
            relativeOut = v[0].x - v[1].x;
            for (int i = 0; i < 2; i++) {
                solvedV[i].set(v[i]);
                at[i].fma(DT, v[i]);
                double angle = w[i].length() * DT;
                if (angle > 0.0D) {
                    Vector3d axis = new Vector3d(w[i]).normalize();
                    new Quaterniond().rotationAxis(angle, axis.x, axis.y, axis.z).mul(turn[i], turn[i]);
                }
            }
        }
    }


    // ---- the shapes: a hull's baked distance, the terrain's, and two hulls' contacts (INV-VSK-17 to -22, -27, -29) ----

    /** A constant: the band the grid is baked to, blocks — an experiment input, of the order a contact skin needs. */
    private static final double BAND = 3.0D;

    /**
     * A constant: the precision the grid claims for a node — it stores floats, a 24-bit mantissa, so a distance
     * up to the band carries a rounding of {@code BAND · 2⁻²⁴} = 1.8e-7; a hundred times that, 1.8e-5, still hides
     * nothing a contact feels (a texture pixel is 1/16 block).
     */
    private static final double FLOAT = 100.0D * BAND / (1 << 24);

    /** A constant: the contract's bound between nodes, half a grid cell's diagonal. */
    private static final double BETWEEN = HullDistance.SPACING * Math.sqrt(3.0D) / 2.0D;

    /** A constant: hulls in the sweep — a seed each, so a red names the one it broke on. */
    private static final int HULLS = 40;

    /** A constant: random points asked of every hull of the sweep. */
    private static final int POINTS = 400;

    /** A constant: the side of every swept hull's box, blocks — an experiment input. */
    private static final int SIZE = 10;

    /**
     * INV-VSK-17: the distance is signed to the ENVELOPE. A closed shell's interior is enclosed air and inside;
     * an interior cell whose only contact with outside air is along an edge is enclosed too (air moves face to
     * face); the same shell with one face block removed is an open cavity and outside; a block is inside; a point
     * past the box is outside.
     */
    @Pins("INV-VSK-17")
    @Regions(of = "INV-VSK-17", value = {"solid", "enclosed air", "open cavity", "outside"})
    @RedWitness(verdict = "INV-VSK-17 enclosed air", member = "HullDistance#envelope",
            at = "envelope[c] = solid[c] || !outside[((x + 1) * ey + y + 1) * ez + z + 1];",
            replacedBy = "envelope[c] = solid[c];", fails = "INV-VSK-17 enclosed air", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-17 open cavity", member = "HullDistance#envelope",
            at = "for (int face = 0; face < 6; face++) {", replacedBy = "for (int face = 0; face < 0; face++) {",
            fails = "INV-VSK-17 open cavity", on = "2026-10-23")
    @Test
    public void theDistanceIsSignedToTheEnvelope() {
        // R11-OK: the sign is HullDistance#bake's envelope decision (HullDistance#envelope), asserted in signIs.
        Set<Long> shell = shell(5);
        HullDistance closed = bake(shell);
        signIs("solid", closed, 0.5D, 2.5D, 2.5D, -1);
        signIs("enclosed air", closed, 2.5D, 2.5D, 2.5D, -1);

        // An edge block of the shell gone: the air at (0,0,2) is outside air now, and the interior cell (1,1,2)
        // meets it only along an edge, every one of its faces still against a block.
        Set<Long> edgeLeak = new HashSet<>(shell);
        edgeLeak.remove(key(0, 0, 2));
        signIs("enclosed air", bake(edgeLeak), 1.5D, 1.5D, 2.5D, -1);

        Set<Long> open = new HashSet<>(shell);
        open.remove(key(2, 4, 2));
        signIs("open cavity", bake(open), 2.5D, 2.5D, 2.5D, +1);
        signIs("outside", closed, -1.5D, 2.5D, 2.5D, +1);
    }

    /**
     * INV-VSK-18: the distance is exact at every node within the band, exact where a point's whole cell lies
     * nearest the inside of one face, within half a cell's diagonal anywhere between nodes; beyond the band it
     * keeps its sign and reads no nearer than the band less half a cell's diagonal, and more than a cell's diagonal
     * past it, the band itself — swept over height fields, which enclose no air, so the envelope is the blocks.
     */
    @Pins("INV-VSK-18")
    @Regions(of = "INV-VSK-18", value = {"node", "off a face", "between nodes", "beyond the band"})
    @RedWitness(verdict = "INV-VSK-18 node", member = "HullDistance#bake",
            at = "double d = toEnvelope[i] > 0.0D ? Math.sqrt(toEnvelope[i]) : -Math.sqrt(toAir[i]);",
            replacedBy = "double d = toEnvelope[i] > 0.0D ? toEnvelope[i] : -Math.sqrt(toAir[i]);",
            fails = "INV-VSK-18 node", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-18 between nodes", member = "HullDistance#at",
            at = "return c0 + (c1 - c0) * tx;", replacedBy = "return c0;", fails = "INV-VSK-18 between nodes",
            on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-18 off a face", member = "HullDistance#at",
            at = "double c0 = c00 + (c01 - c00) * ty;", replacedBy = "double c0 = c00;",
            fails = "INV-VSK-18 off a face", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-18 beyond the band", member = "HullDistance#at", at = "return band;",
            replacedBy = "return 0.0D;", fails = "INV-VSK-18 beyond the band", on = "2026-10-23")
    @Test
    public void theDistanceIsExactWhereItMustBeAndBoundedElsewhere() {
        int nodes = 0;
        int faces = 0;
        int between = 0;
        int beyond = 0;
        int farBeyond = 0;
        // One pass per region, in this order, each over every hull: a witness that breaks one region's decision
        // is caught first by that region's verdict.
        for (int seed = 0; seed < HULLS; seed++) {
            Set<Long> cells = heightField(new Random(seed));
            HullDistance hull = bake(cells);
            for (double[] p : points(seed)) {
                // The node nearest each drawn point.
                double nx = Math.round(p[0] / HullDistance.SPACING) * HullDistance.SPACING;
                double ny = Math.round(p[1] / HullDistance.SPACING) * HullDistance.SPACING;
                double nz = Math.round(p[2] / HullDistance.SPACING) * HullDistance.SPACING;
                double truth = exact(cells, nx, ny, nz);
                if (Math.abs(truth) > BAND) {
                    continue;
                }
                nodes++;
                double read = hull.at(nx, ny, nz, null);
                assertTrue("INV-VSK-18 node: hull " + seed + " at node (" + nx + ", " + ny + ", " + nz
                        + ") reads " + read + " where the envelope is " + truth, Math.abs(read - truth) <= FLOAT);
            }
        }
        for (int seed = 0; seed < HULLS; seed++) {
            Random random = new Random(seed);
            Set<Long> cells = heightField(random);
            HullDistance hull = bake(cells);
            // Straight above a column top with a ring of equal neighbours, by a random height up to the band — where
            // the oracle says the point's whole grid cell (its eight nodes) lies nearest that flat top.
            for (int cx = 1; cx < SIZE - 1; cx++) {
                for (int cz = 1; cz < SIZE - 1; cz++) {
                    int top = topOf(cells, cx, cz);
                    if (!plateau(cells, cx, cz, top)) {
                        continue;
                    }
                    double h = random.nextDouble() * BAND;
                    double x = cx + 0.25D + 0.5D * random.nextDouble();
                    double z = cz + 0.25D + 0.5D * random.nextDouble();
                    if (!cellNearestTheTop(cells, x, top + 1 + h, z, top + 1)) {
                        continue;
                    }
                    faces++;
                    double read = hull.at(x, top + 1 + h, z, null);
                    assertTrue("INV-VSK-18 off a face: hull " + seed + " at (" + x + ", " + (top + 1 + h) + ", " + z
                            + "), " + h + " above a flat top, reads " + read, Math.abs(read - h) <= FLOAT);
                }
            }
        }
        for (int seed = 0; seed < HULLS; seed++) {
            Set<Long> cells = heightField(new Random(seed));
            HullDistance hull = bake(cells);
            for (double[] p : points(seed)) {
                double truth = exact(cells, p[0], p[1], p[2]);
                if (Math.abs(truth) > BAND) {
                    continue;
                }
                between++;
                double read = hull.at(p[0], p[1], p[2], null);
                assertTrue("INV-VSK-18 between nodes: hull " + seed + " at (" + p[0] + ", " + p[1] + ", " + p[2]
                                + ") reads " + read + " where the envelope is " + truth,
                        Math.abs(read - truth) <= BETWEEN + FLOAT);
            }
        }
        for (int seed = 0; seed < HULLS; seed++) {
            Set<Long> cells = heightField(new Random(seed));
            HullDistance hull = bake(cells);
            for (double[] p : points(seed)) {
                double truth = exact(cells, p[0], p[1], p[2]);
                if (Math.abs(truth) <= BAND) {
                    continue;
                }
                beyond++;
                double read = hull.at(p[0], p[1], p[2], null);
                boolean far = Math.abs(truth) > BAND + 2.0D * BETWEEN;
                if (far) {
                    farBeyond++;
                }
                assertTrue("INV-VSK-18 beyond the band: hull " + seed + " at (" + p[0] + ", " + p[1] + ", " + p[2]
                                + ") is " + truth + " from its envelope and reads " + read,
                        Math.signum(read) == Math.signum(truth) && Math.abs(read) >= BAND - BETWEEN - FLOAT
                                && (!far || Math.abs(Math.abs(read) - BAND) <= FLOAT));
            }
        }
        // Arrival: every region visited — the random regions at least a fifth of the points each, a face judged on
        // average once per hull, and a tenth of the points more than a cell's diagonal past the band.
        assertTrue("arrival: node " + nodes, nodes >= HULLS * POINTS / 5);
        assertTrue("arrival: off a face " + faces, faces >= HULLS);
        assertTrue("arrival: between nodes " + between, between >= HULLS * POINTS / 5);
        assertTrue("arrival: beyond the band " + beyond, beyond >= HULLS * POINTS / 5);
        assertTrue("arrival: more than a cell's diagonal past the band " + farBeyond, farBeyond >= HULLS * POINTS / 10);
    }

    /**
     * The points drawn for hull {@code seed}: over its box grown by twice the band on every side, so every region
     * is drawn, from a stream of their own so a region's pass sees the same points as every other.
     */
    private static double[][] points(int seed) {
        Random random = new Random(1_000_000L + seed);
        double[][] points = new double[POINTS][];
        for (int p = 0; p < POINTS; p++) {
            points[p] = new double[]{
                    -2 * BAND + random.nextDouble() * (SIZE + 4 * BAND),
                    -2 * BAND + random.nextDouble() * (SIZE + 4 * BAND),
                    -2 * BAND + random.nextDouble() * (SIZE + 4 * BAND)};
        }
        return points;
    }

    /**
     * INV-VSK-19: straight off the inside of each of a cube's six faces the gradient is that face's outward unit
     * normal.
     */
    @Pins("INV-VSK-19")
    @Regions(of = "INV-VSK-19", value = {"six faces"})
    @RedWitness(member = "HullDistance#at", at = "gradient.set((c1 - c0) / SPACING,",
            replacedBy = "gradient.set((c0 - c1) / SPACING,", fails = "INV-VSK-19 six faces", on = "2026-10-23")
    @Test
    public void offAFaceTheGradientIsItsNormal() {
        Set<Long> cube = new HashSet<>();
        for (int x = 0; x < 6; x++) {
            for (int y = 0; y < 6; y++) {
                for (int z = 0; z < 6; z++) {
                    cube.add(key(x, y, z));
                }
            }
        }
        HullDistance hull = bake(cube);
        double[][] normals = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        Random random = new Random(19L);
        int judged = 0;
        for (double[] n : normals) {
            int axis = n[0] != 0 ? 0 : n[1] != 0 ? 1 : 2;
            for (int p = 0; p < 50; p++) {
                // A point over the face's interior, a block clear of its edges, at a height up to the band.
                double[] at = new double[3];
                for (int a = 0; a < 3; a++) {
                    at[a] = 1.0D + 4.0D * random.nextDouble();
                }
                double h = random.nextDouble() * BAND;
                at[axis] = n[axis] > 0 ? 6.0D + h : -h;
                Vector3d gradient = new Vector3d();
                hull.at(at[0], at[1], at[2], gradient);
                judged++;
                assertTrue("INV-VSK-19 six faces: off the (" + n[0] + ", " + n[1] + ", " + n[2] + ") face at ("
                                + at[0] + ", " + at[1] + ", " + at[2] + ") the gradient is " + gradient,
                        gradient.distance(n[0], n[1], n[2]) <= FLOAT / HullDistance.SPACING);
            }
        }
        assertTrue("arrival: points judged " + judged, judged == 300);
    }

    /** The sample set must see a hull's extreme point for every support direction (INV-VSK-20/35). */
    @Pins("INV-VSK-20")
    @Regions(of = "INV-VSK-20", value = {"support angle"})
    @RedWitness(verdict = "INV-VSK-20 support angle", member = "HullDistance#surface(int,int,int,int,int,int,boolean[])",
            at = "for (int corner = 0; corner < 4; corner++) {",
            replacedBy = "for (int corner = 0; corner < 0; corner++) {",
            fails = "INV-VSK-20 support angle", on = "2026-11-04")
    @Test
    public void surfaceSamplesReachEverySupportPlane() {
        int oblique = 0;
        for (int seed = 0; seed < 32; seed++) {
            Random random = new Random(900L + seed);
            Set<Long> cells = new HashSet<>();
            for (int x = 0; x < 4; x++) {
                for (int z = 0; z < 4; z++) {
                    int height = 1 + random.nextInt(4);
                    for (int y = 0; y < height; y++) cells.add(key(x, y, z));
                }
            }
            HullDistance hull = bake(cells);
            for (int direction = 0; direction < 64; direction++) {
                Vector3d normal = direction == 0 ? new Vector3d(1, 1, 1).normalize()
                        : new Vector3d(random.nextDouble() * 2 - 1, random.nextDouble() * 2 - 1,
                                random.nextDouble() * 2 - 1).normalize();
                double expected = Double.POSITIVE_INFINITY;
                for (long cell : cells) {
                    double x = cellX(cell) + (normal.x < 0 ? 1 : 0);
                    double y = cellY(cell) + (normal.y < 0 ? 1 : 0);
                    double z = cellZ(cell) + (normal.z < 0 ? 1 : 0);
                    expected = Math.min(expected, normal.x * x + normal.y * y + normal.z * z);
                }
                double sampled = Double.POSITIVE_INFINITY;
                for (HullDistance.SurfacePoint p : hull.surfacePoints()) {
                    sampled = Math.min(sampled, normal.x * p.x() + normal.y * p.y() + normal.z * p.z());
                }
                assertTrue("INV-VSK-20 support angle: seed " + seed + " normal " + normal
                                + " leaves the envelope " + (sampled - expected) + " blocks ahead of its samples",
                        Math.abs(sampled - expected) <= PIXEL);
                if (Math.abs(normal.x) > 0.1 && Math.abs(normal.y) > 0.1 && Math.abs(normal.z) > 0.1) oblique++;
            }
        }
        assertTrue("the support sweep must exercise oblique normals in every hull", oblique >= 32);
    }

    /**
     * INV-VSK-20: a hull's surface points are four on every exposed face of its envelope, at the face's quarter
     * points plus the distinct vertices of those faces, and none elsewhere — over a closed shell, the same shell opened,
     * and the swept height fields. The expected set is built from the envelope each hull is known to have.
     */
    @Pins("INV-VSK-20")
    @Regions(of = "INV-VSK-20", value = {"exposed face", "face against the envelope", "enclosed air"})
    @RedWitness(verdict = "INV-VSK-20 exposed face", member = "HullDistance#surface(int,int,int,int,int,int,boolean[])",
            at = "for (int quarter = 0; quarter < 4; quarter++) {", replacedBy = "for (int quarter = 0; quarter < 3; quarter++) {",
            fails = "INV-VSK-20 exposed face", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-20 face against the envelope",
            member = "HullDistance#surface(int,int,int,int,int,int,boolean[])",
            at = "if (neighbour) {", replacedBy = "if (Boolean.FALSE) {", fails = "INV-VSK-20 face against the envelope",
            on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-20 enclosed air", member = "HullDistance#envelope",
            at = "envelope[c] = solid[c] || !outside[((x + 1) * ey + y + 1) * ez + z + 1];",
            replacedBy = "envelope[c] = solid[c];", fails = "INV-VSK-20 enclosed air", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-20 shared vertex", member = "HullDistance#surface(int,int,int,int,int,int,boolean[])",
            at = "if (!vertices[vertex]) {", replacedBy = "if (Boolean.TRUE) {",
            fails = "INV-VSK-20 exposed face: shared vertices must be offered once", on = "2026-11-04")
    @Test
    public void surfacePointsCoverEveryExposedFaceAndNothingElse() {
        // R11-OK: the point set is HullDistance#surface's decision, asserted in pointsMatch.
        Set<Long> shell = shell(5);
        Set<Long> interior = new HashSet<>();
        for (int x = 1; x < 4; x++) {
            for (int y = 1; y < 4; y++) {
                for (int z = 1; z < 4; z++) {
                    interior.add(key(x, y, z));
                }
            }
        }
        Set<Long> closedEnvelope = new HashSet<>(shell);
        closedEnvelope.addAll(interior);
        int faces = pointsMatch("closed shell", bake(shell), closedEnvelope, interior);

        Set<Long> open = new HashSet<>(shell);
        open.remove(key(2, 4, 2));
        faces += pointsMatch("open shell", bake(open), open, new HashSet<>());
        for (int seed = 0; seed < HULLS; seed++) {
            Set<Long> cells = heightField(new Random(seed));
            faces += pointsMatch("height field " + seed, bake(cells), cells, new HashSet<>());
        }
        assertTrue("arrival: exposed faces judged " + faces, faces >= HULLS * SIZE * SIZE);
    }

    /**
     * Checks a hull's surface points against the faces of {@code envelope} that face out of it: every expected point
     * present, and no other — an extra point named by what lies across its face, a block of
     * the hull or enclosed air ({@code enclosed}, which the envelope contains). Answers how many faces were expected.
     */
    private static int pointsMatch(String hull, HullDistance subject, Set<Long> envelope, Set<Long> enclosed) {
        Set<String> expected = new HashSet<>();
        int faces = 0;
        for (long cell : envelope) {
            int cx = cellX(cell);
            int cy = cellY(cell);
            int cz = cellZ(cell);
            for (int face = 0; face < 6; face++) {
                int[] n = normalOf(face);
                if (envelope.contains(key(cx + n[0], cy + n[1], cz + n[2]))) {
                    continue;
                }
                faces++;
                for (double u : new double[]{0.25D, 0.75D}) {
                    for (double v : new double[]{0.25D, 0.75D}) {
                        expected.add(onFace(cx, cy, cz, n, u, v));
                    }
                }
                for (double u : new double[]{0.0D, 1.0D}) {
                    for (double v : new double[]{0.0D, 1.0D}) expected.add(onFace(cx, cy, cz, n, u, v));
                }
            }
        }
        Set<String> actual = new HashSet<>();
        for (HullDistance.SurfacePoint p : subject.surfacePoints()) {
            actual.add(point(p.x(), p.y(), p.z()));
        }
        for (String e : expected) {
            assertTrue("INV-VSK-20 exposed face: the " + hull + " has no surface point at " + e, actual.contains(e));
        }
        // An extra point is named by what lies across its face: a block of the hull first, then enclosed air.
        for (boolean acrossEnclosedAir : new boolean[]{false, true}) {
            for (HullDistance.SurfacePoint p : subject.surfacePoints()) {
                String at = point(p.x(), p.y(), p.z());
                if (expected.contains(at)) {
                    continue;
                }
                if (p.index() >= 24) continue;
                int[] n = normalOf(p.index() / 4);
                boolean enclosedAcross = enclosed.contains(key(p.cellX() + n[0], p.cellY() + n[1], p.cellZ() + n[2]));
                if (enclosedAcross != acrossEnclosedAir) {
                    continue;
                }
                assertTrue("INV-VSK-20 " + (acrossEnclosedAir ? "enclosed air" : "face against the envelope")
                        + ": the " + hull + " has a surface point at " + at
                        + " on a face that does not face out of its envelope", false);
            }
        }
        for (HullDistance.SurfacePoint p : subject.surfacePoints()) {
            assertTrue("INV-VSK-20 exposed face: unexpected boundary vertex " + point(p.x(), p.y(), p.z()),
                    expected.contains(point(p.x(), p.y(), p.z())));
        }
        assertEquals("INV-VSK-20 exposed face: shared vertices must be offered once", actual.size(),
                subject.surfacePoints().size());
        return faces;
    }

    private static int cellX(long k) {
        return (int) (k >> 20) - 512;
    }

    private static int cellY(long k) {
        return (int) ((k >> 10) & 1023) - 512;
    }

    private static int cellZ(long k) {
        return (int) (k & 1023) - 512;
    }

    /** The normal of face {@code face}, numbered as {@code ContactSolve#face} numbers them: −x, +x, −y, +y, −z, +z. */
    private static int[] normalOf(int face) {
        int[] n = new int[3];
        n[face / 2] = face % 2 == 1 ? 1 : -1;
        return n;
    }

    /** The point on the face of cell {@code (x, y, z)} with outward normal {@code n}, at {@code (u, v)} across it. */
    private static String onFace(int x, int y, int z, int[] n, double u, double v) {
        int axis = n[0] != 0 ? 0 : n[1] != 0 ? 1 : 2;
        double[] p = {x, y, z};
        int first = axis == 0 ? 1 : 0;
        int second = axis == 2 ? 1 : 2;
        p[axis] += n[axis] > 0 ? 1.0D : 0.0D;
        p[first] += u;
        p[second] += v;
        return point(p[0], p[1], p[2]);
    }

    private static String point(double x, double y, double z) {
        return x + "," + y + "," + z;
    }

    /**
     * INV-VSK-21: terrain's distance is the exact signed distance to the union of its solid blocks within the reach
     * asked, with its gradient the way out, and the reach with its sign past it — swept over random block fields,
     * judged by a brute-force oracle over every block of the field (everything outside the field is open).
     */
    @Pins("INV-VSK-21")
    @Regions(of = "INV-VSK-21", value = {"in air", "in a block", "past the reach"})
    @RedWitness(verdict = "INV-VSK-21 in air", member = "TerrainShape#distance",
            at = "double sign = inside ? -1.0D : 1.0D;", replacedBy = "double sign = -1.0D;",
            fails = "INV-VSK-21 in air", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-21 in a block", member = "TerrainShape#distance",
            at = "return inside ? -distance : distance;", replacedBy = "return distance;",
            fails = "INV-VSK-21 in a block", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-21 past the reach", member = "TerrainShape#distance",
            at = "double best = reach * reach;", replacedBy = "double best = Double.MAX_VALUE;",
            fails = "INV-VSK-21 past the reach", on = "2026-10-23")
    @Test
    public void theTerrainDistanceIsExactWithinItsReach() {
        int inAir = 0;
        int inBlock = 0;
        int past = 0;
        for (int seed = 0; seed < HULLS; seed++) {
            Random random = new Random(2_000_000L + seed);
            Set<Long> blocks = new HashSet<>();
            double density = 0.1D + 0.6D * random.nextDouble();
            for (int x = 0; x < SIZE; x++) {
                for (int y = 0; y < SIZE; y++) {
                    for (int z = 0; z < SIZE; z++) {
                        if (random.nextDouble() < density) {
                            blocks.add(key(x, y, z));
                        }
                    }
                }
            }
            TerrainShape.Solid solid = (x, y, z) -> blocks.contains(key(x, y, z));
            for (int p = 0; p < POINTS; p++) {
                // Over the field grown by twice the reach, so points past the reach are drawn as well as near ones.
                double x = -2 * REACH + random.nextDouble() * (SIZE + 4 * REACH);
                double y = -2 * REACH + random.nextDouble() * (SIZE + 4 * REACH);
                double z = -2 * REACH + random.nextDouble() * (SIZE + 4 * REACH);
                double truth = exact(blocks, x, y, z);
                Vector3d gradient = new Vector3d();
                double read = TerrainShape.distance(solid, x, y, z, REACH, gradient);
                if (Math.abs(truth) > REACH) {
                    past++;
                    assertTrue("INV-VSK-21 past the reach: field " + seed + " at (" + x + ", " + y + ", " + z
                                    + ") is " + truth + " from its blocks and reads " + read,
                            Math.abs(read - Math.signum(truth) * REACH) <= EXACT);
                    continue;
                }
                String region = truth < 0.0D ? "in a block" : "in air";
                if (truth < 0.0D) {
                    inBlock++;
                } else {
                    inAir++;
                }
                assertTrue("INV-VSK-21 " + region + ": field " + seed + " at (" + x + ", " + y + ", " + z + ") is "
                        + truth + " from its blocks and reads " + read, Math.abs(read - truth) <= EXACT);
                // The way out: a short step along the gradient moves the oracle's distance up by that step.
                if (Math.abs(truth) > 2.0D * STEP) {
                    double after = exact(blocks, x + STEP * gradient.x, y + STEP * gradient.y, z + STEP * gradient.z);
                    assertTrue("INV-VSK-21 " + region + ": field " + seed + " at (" + x + ", " + y + ", " + z
                            + ") the gradient " + gradient + " is not the way out (" + truth + " then " + after + ")",
                            Math.abs(after - truth - STEP) <= 0.01D * STEP && Math.abs(gradient.length() - 1.0D) <= EXACT);
                }
            }
        }
        // Arrival: a fifth of the draw falls in the field's box, about half of that in a block; a twenty-fifth of the
        // points each way is a floor that a draw reaching one region by chance alone would not pass.
        assertTrue("arrival: in air " + inAir, inAir >= HULLS * POINTS / 25);
        assertTrue("arrival: in a block " + inBlock, inBlock >= HULLS * POINTS / 25);
        assertTrue("arrival: past the reach " + past, past >= HULLS * POINTS / 25);
    }

    /** A constant: the reach terrain is asked to, blocks — an experiment input, below the field's half-width. */
    private static final double REACH = 1.5D;

    /** A constant: doubles throughout the terrain distance, so a few ulps of the largest distance asked. */
    private static final double EXACT = 1e-12;

    /**
     * A constant: the step the gradient is judged over, blocks — short against the distances judged, so a straight
     * line from the point stays nearest the same feature of the oracle's union.
     */
    private static final double STEP = 1e-7;

    /**
     * INV-VSK-22: a solid block offers points at the quarter points of every convex edge and none other — alone in
     * the air (all twelve edges), against a wall (the four edges on the wall's face give none), in the middle of a
     * one-layer floor (none), and with a block across one edge's corner (that edge gives none).
     */
    @Pins("INV-VSK-22")
    @Regions(of = "INV-VSK-22", value = {"convex edge", "edge into a wall", "edge on a flat floor", "inner corner"})
    @RedWitness(verdict = "INV-VSK-22 convex edge", member = "TerrainShape#forEachConvexEdgePoint",
            at = "p[along] += quarter == 0 ? 0.25D : 0.75D;", replacedBy = "p[along] += 0.5D;",
            fails = "INV-VSK-22 convex edge", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-22 edge into a wall", member = "TerrainShape#forEachConvexEdgePoint",
            at = "if (solid.solid(x + da[0], y + da[1], z + da[2])", replacedBy = "if (false",
            fails = "INV-VSK-22 edge into a wall", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-22 inner corner", member = "TerrainShape#forEachConvexEdgePoint",
            at = "|| solid.solid(x + da[0] + db[0], y + da[1] + db[1], z + da[2] + db[2])) {", replacedBy = ") {",
            fails = "INV-VSK-22 inner corner", on = "2026-10-23")
    @Test
    public void convexEdgesAndOnlyThoseOfferPoints() {
        // R11-OK: the offered points are TerrainShape#forEachConvexEdgePoint's decision, asserted in edgesAre.
        Set<Long> alone = new HashSet<>();
        alone.add(key(0, 0, 0));
        edgesAre("convex edge", alone, cubeEdgePoints(edge -> true));

        // A wall block against +x: every edge with an end on the +x face gives none.
        Set<Long> wall = new HashSet<>(alone);
        wall.add(key(1, 0, 0));
        edgesAre("edge into a wall", wall, cubeEdgePoints(edge -> edge[0] != 1));

        // The middle of a 3 × 3 one-layer floor: each edge has a face against a neighbour.
        Set<Long> floor = new HashSet<>();
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                floor.add(key(x, 0, z));
            }
        }
        edgesAre("edge on a flat floor", floor, new HashSet<>());

        // A block across the corner of the (+x, +y) edge, both faces of that edge open.
        Set<Long> corner = new HashSet<>(alone);
        corner.add(key(1, 1, 0));
        edgesAre("inner corner", corner, cubeEdgePoints(edge -> !(edge[0] == 1 && edge[1] == 1)));
    }

    /**
     * The quarter points of the edges of the unit cube at the origin that {@code keep} accepts; an edge is given as
     * its fixed coordinates, {@code -1} on the axis it runs along.
     */
    private static Set<String> cubeEdgePoints(java.util.function.Predicate<int[]> keep) {
        Set<String> points = new HashSet<>();
        for (int along = 0; along < 3; along++) {
            for (int a = 0; a <= 1; a++) {
                for (int b = 0; b <= 1; b++) {
                    int[] edge = new int[3];
                    edge[along] = -1;
                    edge[(along + 1) % 3] = a;
                    edge[(along + 2) % 3] = b;
                    if (!keep.test(edge)) {
                        continue;
                    }
                    for (double q : new double[]{0.25D, 0.75D}) {
                        double[] p = {edge[0], edge[1], edge[2]};
                        p[along] = q;
                        points.add(point(p[0], p[1], p[2]));
                    }
                }
            }
        }
        return points;
    }

    private static void edgesAre(String region, Set<Long> blocks, Set<String> expected) {
        Set<String> offered = new HashSet<>();
        TerrainShape.forEachConvexEdgePoint((x, y, z) -> blocks.contains(key(x, y, z)), 0, 0, 0,
                (x, y, z, index) -> offered.add(point(x, y, z)));
        assertTrue("INV-VSK-22 " + region + ": the block at the origin offers " + offered + ", expected " + expected,
                offered.equals(expected));
    }

    /** A closed cubic shell of side {@code n}: every cell on the box's surface, the interior enclosed air. */
    private static Set<Long> shell(int n) {
        Set<Long> cells = new HashSet<>();
        for (int x = 0; x < n; x++) {
            for (int y = 0; y < n; y++) {
                for (int z = 0; z < n; z++) {
                    if (x == 0 || y == 0 || z == 0 || x == n - 1 || y == n - 1 || z == n - 1) {
                        cells.add(key(x, y, z));
                    }
                }
            }
        }
        return cells;
    }

    /**
     * Columns filled from the floor of the box to a random height (some empty), terraced in random runs of one to
     * four columns along each axis so flat tops wide enough to have an inside occur as well as single spikes: no
     * air is enclosed.
     */
    private static Set<Long> heightField(Random random) {
        int[] runX = runs(random);
        int[] runZ = runs(random);
        int[][] terrace = new int[SIZE][SIZE];
        for (int[] row : terrace) {
            for (int i = 0; i < SIZE; i++) {
                row[i] = random.nextInt(SIZE + 1);
            }
        }
        Set<Long> cells = new HashSet<>();
        for (int x = 0; x < SIZE; x++) {
            for (int z = 0; z < SIZE; z++) {
                int height = terrace[runX[x]][runZ[z]];
                for (int y = 0; y < height; y++) {
                    cells.add(key(x, y, z));
                }
            }
        }
        return cells;
    }

    /** Which run each column index falls in: runs of one to four, numbered from zero. */
    private static int[] runs(Random random) {
        int[] run = new int[SIZE];
        int index = 0;
        int i = 0;
        while (i < SIZE) {
            int length = 1 + random.nextInt(4);
            for (int k = 0; k < length && i < SIZE; k++) {
                run[i++] = index;
            }
            index++;
        }
        return run;
    }

    private static int topOf(Set<Long> cells, int x, int z) {
        int top = -1;
        for (int y = 0; y < SIZE; y++) {
            if (cells.contains(key(x, y, z))) {
                top = y;
            }
        }
        return top;
    }

    /** Whether the column's top has a ring of equal neighbours, so its face is flat a block around. */
    private static boolean plateau(Set<Long> cells, int x, int z, int top) {
        if (top < 0) {
            return false;
        }
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (topOf(cells, x + dx, z + dz) != top) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Whether every node of the grid cell holding {@code (x, y, z)} is, by the oracle, exactly its height above the
     * plane {@code y = face} — the cell lies nearest that face.
     */
    private static boolean cellNearestTheTop(Set<Long> cells, double x, double y, double z, double face) {
        double s = HullDistance.SPACING;
        double x0 = Math.floor(x / s) * s;
        double y0 = Math.floor(y / s) * s;
        double z0 = Math.floor(z / s) * s;
        for (int i = 0; i <= 1; i++) {
            for (int j = 0; j <= 1; j++) {
                for (int k = 0; k <= 1; k++) {
                    double ny = y0 + j * s;
                    if (Math.abs(exact(cells, x0 + i * s, ny, z0 + k * s) - (ny - face)) > 1e-12) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    /** Baked over the box {@code [0, SIZE)³} every hull here lives in. */
    private static HullDistance bake(Set<Long> cells) {
        return HullDistance.bake(0, 0, 0, SIZE, SIZE, SIZE, (x, y, z) -> cells.contains(key(x, y, z)), BAND);
    }

    private static void signIs(String region, HullDistance hull, double x, double y, double z, int sign) {
        double read = hull.at(x, y, z, null);
        assertTrue("INV-VSK-17 " + region + ": at (" + x + ", " + y + ", " + z + ") the distance reads " + read
                + ", expected " + (sign < 0 ? "inside" : "outside"), Math.signum(read) == sign);
    }

    /**
     * The oracle: the exact signed distance to the union of {@code cells}, by brute force over the box and a ring
     * of air around it (everything outside the box is air, and the ring is the nearest of it to any point inside).
     */
    private static double exact(Set<Long> cells, double x, double y, double z) {
        double toCells = Double.MAX_VALUE;
        double toAir = Double.MAX_VALUE;
        for (int i = -1; i <= SIZE; i++) {
            for (int j = -1; j <= SIZE; j++) {
                for (int k = -1; k <= SIZE; k++) {
                    double dx = Math.max(0.0D, Math.abs(x - i - 0.5D) - 0.5D);
                    double dy = Math.max(0.0D, Math.abs(y - j - 0.5D) - 0.5D);
                    double dz = Math.max(0.0D, Math.abs(z - k - 0.5D) - 0.5D);
                    double d = dx * dx + dy * dy + dz * dz;
                    if (cells.contains(key(i, j, k))) {
                        toCells = Math.min(toCells, d);
                    } else {
                        toAir = Math.min(toAir, d);
                    }
                }
            }
        }
        return toCells > 0.0D ? Math.sqrt(toCells) : -Math.sqrt(toAir);
    }

    private static long key(int x, int y, int z) {
        return ((long) (x + 512) << 20) | ((long) (y + 512) << 10) | (z + 512);
    }

    // ---- two hulls ----------------------------------------------------------------------------------------------

    /** A constant: how far one hull is sunk into another, blocks — less than a quarter block, so no side point sinks. */
    private static final double SINK = 0.1D;

    /** A constant: the gap between two hulls held apart, blocks. */
    private static final double GAP = 0.1D;

    /** A constant: how close a contact's axis and depth must come to the construction's — the rounding of a few
     *  transforms of world coordinates near a hundred blocks, each exact to a part in 1e16. */
    private static final double TURNED_ROUNDING = 1.0e-9D;

    /** A constant: by construction, the slab's top points under the cube's edge and inside it — x = 0.25, |z| < 1. */
    private static final int UNDER_THE_EDGE = 4;

    /** A constant: the quarter points of a 3 × 3 face plus its four interior vertices, strictly inside the other hull. */
    private static final int FACE_POINTS = 36 + 4;

    /** A constant: by construction, a 3 × 3 face's points at least a grid spacing inside the other slab's sides, both ways. */
    private static final int WELL_INSIDE_BOTH_WAYS = 2 * (16 + 4);

    /** A constant: the steps of the resting stretch that touch — every second one of ten. */
    private static final int TOUCHING_STEPS = 5;

    /**
     * A constant: a gap between two hulls inside the skin of a pair at rest — half of production's skin margin, the
     * whole of the skin when neither hull moves.
     */
    private static final double OPEN_GAP = ContactSolve.SKIN_MARGIN / 2.0D;


    /** A constant: a closing speed, blocks per engine second, that closes {@link #OPEN_GAP} four times over in a step. */
    private static final double CLOSING = 4.0D * OPEN_GAP / DT;

    /** A constant: how exactly an arrangement's own position is checked — a few double operations near a block. */
    private static final double PLACED_ROUNDING = 1.0e-12D;

    /** A solid box hull of {@code nx × ny × nz} blocks, from the subspace origin, baked with production's band. */
    private static HullDistance box(int nx, int ny, int nz) {
        return HullDistance.bake(0, 0, 0, nx, ny, nz, (x, y, z) -> true, WorldPhysicsCollider.HULL_BAND);
    }

    /** A pose putting the box's middle {@code (nx/2, ny/2, nz/2)} — its centre of mass — at {@code at}, turned by {@code q}. */
    private static ShipTransform pose(Vector3d at, Quaterniond q, int nx, int ny, int nz) {
        return new ShipTransform(at.x, at.y, at.z, q, new Vector3d(nx / 2.0D, ny / 2.0D, nz / 2.0D));
    }

    /**
     * INV-VSK-27: two hulls meet at each one's surface points inside the other, along the other's way out turned into
     * the world, as deep as each point lies.
     *
     * <p>In this order, so the inversion of each verdict reddens that verdict first. APART: two 3 × 1 × 3 slabs a
     * {@link #GAP} apart, turned, so each one's world box takes in points of the other outside its hull — none.
     * EDGE ON FACE: a 2 × 2 × 2 cube turned 45° to stand on an edge sunk {@link #SINK} into a slab's top — its three
     * edge vertices sink, and four slab points lie inside the cube. Both hulls must report their own contacts.
     * FACE ON FACE: a slab sunk {@link #SINK} into another's top; face-interior samples sink and boundary vertices
     * touch the sides. TURNED: the same pair, both turned by one rotation and carried far from the origin: the
     * same contacts, their axes turned with them.</p>
     *
     * <p>The oracle is the construction; the distances come from production's bake. INV-VSK-18 makes a distance exact
     * where its grid cell lies nearest one face — every point at least a grid spacing inside the other hull's sides,
     * judged exactly — and bounds the rest by half a cell's diagonal, which is what they are judged
     * by.</p>
     */
    @Pins("INV-VSK-27")
    @Regions(of = "INV-VSK-27", value = {"face on face", "edge on face", "turned", "apart"})
    @RedWitness(verdict = "INV-VSK-27 face on face", member = "ShipPairCollider#pointsOfIn",
            at = "axis, -d);", replacedBy = "axis, -d * 0.5D);", fails = "INV-VSK-27 face on face",
            on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-27 edge on face", member = "ShipPairCollider#findContacts",
            at = "pointsOfIn(second, secondPose, first, firstPose, skin, SECOND_IN_FIRST, previous, secondInFirst);",
            replacedBy = "", fails = "INV-VSK-27 edge on face", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-27 turned", member = "ShipPairCollider#pointsOfIn",
            at = "otherPose.transformDirection(axis, TransformType.SUBSPACE_TO_GLOBAL);", replacedBy = "",
            fails = "INV-VSK-27 turned", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-27 apart", member = "ShipPairCollider#pointsOfIn",
            at = "if (!(d < skin) || gradient.lengthSquared() == 0.0D) {",
            replacedBy = "if (gradient.lengthSquared() == 0.0D) {", fails = "INV-VSK-27 apart", on = "2026-10-23")
    @Test
    public void twoHullsMeetAtEachOnesPointsInTheOther() {
        HullDistance slab = box(3, 1, 3);
        Quaterniond level = new Quaterniond();
        Quaterniond turn = new Quaterniond().rotationAxis(Math.toRadians(30.0D), 1.0D / Math.sqrt(2.0D),
                1.0D / Math.sqrt(2.0D), 0.0D);
        Vector3d far = new Vector3d(100.0D, 64.0D, -50.0D);

        // Apart: the turned pair, so each one's world box takes in points of the other that lie outside its hull.
        ContactSolve.StepContacts upper = new ContactSolve.StepContacts();
        ContactSolve.StepContacts lower = new ContactSolve.StepContacts();
        ShipPairCollider.findContacts(slab, pose(turn.transform(new Vector3d(0, 1.0D + GAP, 0)).add(far), turn, 3, 1, 3),
                slab, pose(new Vector3d(far), turn, 3, 1, 3), 0.0D, new HashMap<>(), upper, lower);
        assertTrue("INV-VSK-27 apart: two slabs " + GAP + " apart must make no contact; they made "
                + upper.contacts().size() + " and " + lower.contacts().size(), upper.contacts().isEmpty()
                && lower.contacts().isEmpty());

        // Edge on face: the cube's lowest edge (subspace x = y = 0) turned to stand under its centre.
        HullDistance cube = box(2, 2, 2);
        ShipTransform floor = pose(new Vector3d(), level, 3, 1, 3);
        ShipTransform onEdge = pose(new Vector3d(0.25D, 0.5D + Math.sqrt(2.0D) - SINK, 0.0D),
                new Quaterniond().rotationZ(Math.toRadians(45.0D)), 2, 2, 2);
        Vector3d lowest = new Vector3d(0, 0, 1);
        onEdge.transformPosition(lowest, TransformType.SUBSPACE_TO_GLOBAL);
        requireArranged("edge on face: the cube's lowest edge must stand " + SINK + " into the slab's top at x = 0.25 ("
                + lowest + ")", Math.abs(lowest.x - 0.25D) < PLACED_ROUNDING
                && Math.abs(lowest.y - (0.5D - SINK)) < PLACED_ROUNDING);
        ContactSolve.StepContacts cubeInSlab = new ContactSolve.StepContacts();
        ContactSolve.StepContacts slabInCube = new ContactSolve.StepContacts();
        ShipPairCollider.findContacts(cube, onEdge, slab, floor, 0.0D, new HashMap<>(), cubeInSlab, slabInCube);
        java.util.List<ContactSolve.Contact> fromSlab = slabInCube.contacts();
        boolean intoTheCube = true;
        for (ContactSolve.Contact c : fromSlab) {
            intoTheCube &= c.axis().y > 0 && c.depth() > 0;
        }
        assertTrue("INV-VSK-27 edge on face: the cube's three edge vertices must sink (" + cubeInSlab.contacts().size() + "), and the"
                        + " four slab points under its edge must each push out of the cube (" + fromSlab.size()
                        + " contacts, each up and sunk: " + intoTheCube + ")",
                cubeInSlab.contacts().size() == 3 && fromSlab.size() == UNDER_THE_EDGE && intoTheCube);

        facesMeet("face on face", slab, new Vector3d(), level);
        facesMeet("turned", slab, far, turn);
    }

    /**
     * The face-on-face pair transformed together. Boundary vertices can be tangent within transform rounding;
     * face-interior points must retain their penetration and their own turned normal.
     */
    private static void facesMeet(String region, HullDistance slab, Vector3d at, Quaterniond q) {
        Vector3d upperAt = q.transform(new Vector3d(0, 1.0D - SINK, 0)).add(at);
        ShipTransform upperPose = pose(upperAt, q, 3, 1, 3);
        ShipTransform lowerPose = pose(new Vector3d(at), q, 3, 1, 3);
        ContactSolve.StepContacts upper = new ContactSolve.StepContacts();
        ContactSolve.StepContacts lower = new ContactSolve.StepContacts();
        ShipPairCollider.findContacts(slab, upperPose, slab, lowerPose, 0.0D, new HashMap<>(), upper, lower);
        String verdict = "turned".equals(region) ? "INV-VSK-27 turned" : "INV-VSK-27 face on face";
        long upperInside = upper.contacts().stream().filter(c -> c.depth() > TURNED_ROUNDING).count();
        long lowerInside = lower.contacts().stream().filter(c -> c.depth() > TURNED_ROUNDING).count();
        assertTrue(verdict + ": face-interior samples must meet the other hull, with only tangent boundary vertices"
                        + " additional; they made " + upper.contacts().size() + " and " + lower.contacts().size(),
                upperInside == FACE_POINTS && lowerInside == FACE_POINTS
                        && upper.contacts().size() <= 36 + 16 && lower.contacts().size() <= 36 + 16);
        int exact = judgeFace(verdict, "an underside point", upper.contacts(), upperAt, lowerPose,
                q.transform(new Vector3d(0, -1, 0)));
        exact += judgeFace(verdict, "a top point", lower.contacts(), at, upperPose, q.transform(new Vector3d(0, 1, 0)));
        requireArranged(region + ": 20 points each way must lie a grid spacing inside the other slab's sides (" + exact
                + ")", exact == WELL_INSIDE_BOTH_WAYS);
    }

    /**
     * Judges one way of a face-on-face pair: every contact pushes along {@code into} (its axis within the angle and its
     * depth within the bound INV-VSK-18 gives the distance between nodes), and where its point lies at least a grid
     * spacing inside every side of the other hull — so its grid cell lies nearest that hull's face — exactly so, at
     * exactly {@link #SINK}. Answers how many it judged exactly.
     */
    private static int judgeFace(String verdict, String what, List<ContactSolve.Contact> contacts, Vector3d ownCentre,
                                 ShipTransform otherPose, Vector3d into) {
        int exact = 0;
        for (ContactSolve.Contact c : contacts) {
            Vector3d inOther = c.inBody().add(ownCentre);
            otherPose.transformPosition(inOther, TransformType.GLOBAL_TO_SUBSPACE);
            boolean wellInside = inOther.x >= HullDistance.SPACING && inOther.x <= 3.0D - HullDistance.SPACING
                    && inOther.z >= HullDistance.SPACING && inOther.z <= 3.0D - HullDistance.SPACING;
            if (wellInside) {
                exact++;
                assertTrue(verdict + ": " + what + " well inside the other slab must push along " + into + ", " + SINK
                                + " deep; it pushes along " + c.axis() + ", " + c.depth() + " deep",
                        c.axis().distance(into) <= TURNED_ROUNDING && Math.abs(c.depth() - SINK) <= TURNED_ROUNDING);
            } else {
                assertTrue(verdict + ": " + what + " near the other slab's side must still push into it, along " + into
                                + " within the grid's bound, no deeper than " + (SINK + BETWEEN) + "; it pushes along "
                                + c.axis() + ", " + c.depth() + " deep",
                        c.axis().dot(into) > 0 && c.depth() > 0 && c.depth() <= SINK + BETWEEN);
            }
        }
        return exact;
    }

    /**
     * INV-VSK-29: two ships meet once per encounter, on its first step with a touch.
     *
     * <p>Two 3 × 1 × 3 slabs, one above the other, through the steps a physics loop takes ({@link
     * ShipPairCollider#beginStep}, each encounter's search, {@link ShipPairCollider#endStep}) and the game thread's
     * drain. The upper one is moved between steps: far ({@code 3} blocks up, beyond the boxes' block of reach), NEAR
     * BUT APART (half a block over the lower one's top: an encounter, no touch), FIRST TOUCH (sunk {@link #SINK}: one
     * meeting, naming the lesser identity first), RESTING (sunk and lifted off by {@link #GAP} in turn for ten steps:
     * the touch comes and goes inside one encounter — no meeting), PARTED AND BACK (far, then sunk again: one meeting),
     * SWITCHED OFF (far, then sunk with collision switched off: none — and switched back on while still touching: one,
     * which shows it was the switch). And the two sides of a gap: GAP LEFT OPEN (the pair at rest {@link #OPEN_GAP}
     * apart, within its skin: gaps, nothing inside, no meeting) and GAP CLOSED (a fresh encounter, the upper slab
     * falling at {@link #CLOSING}, which closes that gap within the step: gaps, nothing inside — one meeting, the solve
     * having had to close it). Each step's contacts are solved as one island, as the physics loop solves them.</p>
     */
    @Pins("INV-VSK-29")
    @Regions(of = "INV-VSK-29", value = {"first touch", "resting", "parted and back", "near but apart", "switched off",
            "gap left open", "gap closed"})
    @RedWitness(verdict = "INV-VSK-29 gap left open", member = "ShipPairCollider#touches",
            at = "return c.depth() >= 0.0D || c.pushed() > 0.0D;", replacedBy = "return true;",
            fails = "INV-VSK-29 gap left open", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-29 gap closed", member = "ShipPairCollider#touches",
            at = "return c.depth() >= 0.0D || c.pushed() > 0.0D;", replacedBy = "return c.depth() >= 0.0D;",
            fails = "INV-VSK-29 gap closed", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-29 first touch", member = "ShipPairCollider#endStep",
            at = "meetings.add(new UUID[]{e.pair.first, e.pair.second});", replacedBy = "",
            fails = "INV-VSK-29 first touch", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-29 resting", member = "ShipPairCollider#endStep",
            at = "if (!e.met && touched) {", replacedBy = "if (touched) {",
            fails = "INV-VSK-29 resting", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-29 near but apart", member = "ShipPairCollider#endStep",
            at = "if (!e.met && touched) {", replacedBy = "if (!e.met) {",
            fails = "INV-VSK-29 near but apart", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-29 parted and back", member = "ShipPairCollider#beginStep",
            at = "encounters.clear();", replacedBy = "", fails = "INV-VSK-29 parted and back", on = "2026-10-23")
    @RedWitness(verdict = "INV-VSK-29 switched off", member = "ShipPairCollider#beginStep", at = "if (collide) {",
            replacedBy = "if (Boolean.TRUE) {", fails = "INV-VSK-29 switched off", on = "2026-10-23")
    @Test
    public void twoShipsMeetOncePerEncounter() {
        HullDistance slab = box(3, 1, 3);
        UUID lesser = new UUID(0L, 1L);
        UUID greater = new UUID(0L, 2L);
        ShipPairCollider pairs = new ShipPairCollider();
        Encounters run = new Encounters(pairs, slab, Arrays.asList(greater, lesser));

        run.step(3.0D, 0.0D, true);
        requireArranged("far: three blocks up the pair is no encounter (" + run.encounters + ")", run.encounters == 0);
        List<UUID[]> met = run.step(0.5D, 0.0D, true);
        requireArranged("near but apart: half a block over the top the pair is an encounter (" + run.encounters + ")",
                run.encounters == 1);
        assertTrue("INV-VSK-29 near but apart: boxes near, hulls apart: no meeting; there were " + met.size(),
                met.isEmpty());
        met = run.step(OPEN_GAP, 0.0D, true);
        requireArranged("gap left open: the pair at rest within its skin must have gaps and nothing inside ("
                + run.gaps + " gaps, touched " + run.touched + ")", run.gaps > 0 && !run.touched);
        assertTrue("INV-VSK-29 gap left open: a gap the step leaves open is no touch; there were " + met.size()
                + " meetings", met.isEmpty());
        met = run.step(-SINK, 0.0D, true);
        assertTrue("INV-VSK-29 first touch: the first touch of the encounter must be one meeting naming " + lesser
                        + " then " + greater + "; there were " + met.size() + (met.isEmpty() ? "" : ": "
                        + met.get(0)[0] + ", " + met.get(0)[1]),
                met.size() == 1 && lesser.equals(met.get(0)[0]) && greater.equals(met.get(0)[1]));
        int again = 0;
        int touching = 0;
        for (int s = 0; s < 10; s++) {
            boolean sunk = s % 2 == 1;
            again += run.step(sunk ? -SINK : GAP, 0.0D, true).size();
            touching += sunk && run.touched ? 1 : 0;
        }
        requireArranged("resting: the touch must have come and gone, five touching steps (" + touching + ")",
                touching == TOUCHING_STEPS);
        assertTrue("INV-VSK-29 resting: a touch coming and going in one encounter is no further meeting; there were "
                + again, again == 0);
        run.step(3.0D, 0.0D, true);
        met = run.step(-SINK, 0.0D, true);
        assertTrue("INV-VSK-29 parted and back: parted and touching again, the pair meets again, once; it met "
                + met.size() + " times", met.size() == 1);
        run.step(3.0D, 0.0D, true);
        int off = 0;
        for (int s = 0; s < 3; s++) {
            off += run.step(-SINK, 0.0D, false).size();
        }
        assertTrue("INV-VSK-29 switched off: with ship collision off nothing meets; there were " + off + " meetings",
                off == 0);
        met = run.step(-SINK, 0.0D, true);
        requireArranged("switched off: switched back on, still touching, the pair must meet (" + met.size() + ")",
                met.size() == 1);
        run.step(3.0D, 0.0D, true);
        met = run.step(OPEN_GAP, CLOSING, true);
        requireArranged("gap closed: the closing pair must have gaps and nothing inside (" + run.gaps + " gaps, touched "
                + run.touched + ")", run.gaps > 0 && !run.touched);
        assertTrue("INV-VSK-29 gap closed: a gap the step's solve had to close is a touch, one meeting; there were "
                + met.size(), met.size() == 1);
    }

    /** The steps of {@link #twoShipsMeetOncePerEncounter}: a lower slab at the origin and an upper one moved between steps. */
    /** INV-VSK-36: a single-cell edit reaches the next step without queuing a whole-hull bake. */
    @Pins("INV-VSK-36")
    @Regions(of = "INV-VSK-36", value = {"local edit"})
    @RedWitness(member = "HullDistance#rebake", at = "(float) Math.max(-band, Math.min(band, d))",
            replacedBy = "0.0F", fails = "INV-VSK-36 box [8,10]", on = "2026-11-04")
    @RedWitness(member = "HullDistance#rebake", at = "float[] updated = distance.clone();",
            replacedBy = "float[] updated = distance;", fails = "INV-VSK-36 box [8,9]", on = "2026-11-04")
    @RedWitness(member = "HullDistance#rebake",
            at = "Collections.unmodifiableList(surface(next.minX, next.minY, next.minZ, next.sizeX, next.sizeY, next.sizeZ, next.envelope))",
            replacedBy = "surface", fails = "the added cell changes the envelope's exposed faces", on = "2026-11-04")
    @Test
    public void aLocalHullEditKeepsTheUnchangedGridAndUpdatesItsSurface() {
        for (double band : new double[]{0.5D, 2.0D, 6.0D}) {
            HullBakes bakes = new HullBakes(band);
            boolean[] source = {true};
            org.valkyrienskies.mod.common.collision.HullDistance.Snapshot first = HullDistance.Snapshot.capture(
                    0, 0, 0, 17, 17, 17, (x, y, z) -> source[0] && x == 8 && y == 8 && z == 8);
            bakes.subject.publish(first);
            assertEquals("the first grid is not ready before its bake", null, bakes.subject.step());
            source[0] = false;
            bakes.tasks.remove().run();
            HullDistance original = bakes.subject.step();
            assertRebuiltBox(original, 8, 9, band);
            bakes.subject.publish(HullDistance.Snapshot.capture(0, 0, 0, 17, 17, 17,
                    (x, y, z) -> x >= 8 && x < 10 && y == 8 && z == 8));
            HullDistance added = bakes.subject.step();
            assertTrue("a one-cell edit must be available in this step", bakes.tasks.isEmpty());
            assertRebuiltBox(added, 8, 10, band);
            assertEquals("the added cell changes the envelope's exposed faces and vertices", 52, added.surfacePoints().size());
            assertRebuiltBox(original, 8, 9, band);
            bakes.subject.publish(first);
            HullDistance removed = bakes.subject.step();
            assertTrue("a removed cell also updates locally", bakes.tasks.isEmpty());
            assertRebuiltBox(removed, 8, 9, band);
            assertEquals("the removed cell leaves the cube's six faces and eight vertices", 32, removed.surfacePoints().size());
            assertTrue("the bakes must not degrade", bakes.failures.isEmpty());
        }
    }

    /** Independent box SDF at lattice nodes; the update and the full bake are never each other's oracle. */
    private static void assertRebuiltBox(HullDistance hull, int lowX, int highX, double band) {
        assertTrue("the hull must have a complete grid", hull != null);
        for (double x = 6; x <= 12; x += 0.5D) {
            for (double y = 6; y <= 10; y += 0.5D) {
                for (double z = 6; z <= 10; z += 0.5D) {
                    double dx = Math.max(lowX - x, x - highX);
                    double dy = Math.max(8 - y, y - 9);
                    double dz = Math.max(8 - z, z - 9);
                    double outside = Math.sqrt(Math.pow(Math.max(0, dx), 2)
                            + Math.pow(Math.max(0, dy), 2) + Math.pow(Math.max(0, dz), 2));
                    double signed = outside + Math.min(0, Math.max(dx, Math.max(dy, dz)));
                    double expected = Math.max(-band, Math.min(band, signed));
                    assertEquals("INV-VSK-36 box [" + lowX + "," + highX + "] at " + x + "," + y + "," + z,
                            expected, hull.at(x, y, z, null), 2.0D * Math.ulp((float) expected));
                }
            }
        }
    }

    /** INV-VSK-36: one opening changes the classification of the entire cabin, including distant cells. */
    @Pins("INV-VSK-36")
    @Regions(of = "INV-VSK-36", value = {"opened cabin", "closed cabin", "large edit pending"})
    @RedWitness(member = "HullRebuild#step", at = "published = new Published(baking.snapshot, flight.get());",
            replacedBy = "published = published == null ? new Published(baking.snapshot, flight.get()) : published;",
            fails = "the distant centre of an open cabin is outside the envelope", on = "2026-11-04")
    @RedWitness(member = "HullRebuild#step",
            at = "if (!flight.isDone()) { return published == null ? null : published.grid; }",
            replacedBy = "if (!flight.isDone()) { return null; }",
            fails = "a large edit keeps its preceding complete grid while baking", on = "2026-11-04")
    @Test
    public void openingAndClosingACabinReclassifiesItsDistantInterior() {
        HullBakes bakes = new HullBakes(2.0D);
        HullDistance.Snapshot closed = HullDistance.Snapshot.capture(0, 0, 0, 17, 17, 17,
                (x, y, z) -> x >= 4 && x <= 10 && y >= 4 && y <= 10 && z >= 4 && z <= 10
                        && (x == 4 || x == 10 || y == 4 || y == 10 || z == 4 || z == 10));
        bakes.subject.publish(closed);
        bakes.subject.step();
        bakes.tasks.remove().run();
        HullDistance sealed = bakes.subject.step();
        assertEquals("a sealed cabin's centre is envelope", -2.0D, sealed.at(7.5D, 7.5D, 7.5D, null), 0.0D);
        bakes.subject.publish(HullDistance.Snapshot.capture(0, 0, 0, 17, 17, 17,
                (x, y, z) -> closed.solid(x, y, z)
                        && (x == 4 || x == 10 || y == 4 || y == 10 || z == 4 || z == 10)
                        && !(x == 4 && y == 7 && z == 7)));
        bakes.subject.step();
        assertTrue("a large edit keeps its preceding complete grid while baking", bakes.subject.step() == sealed);
        assertEquals("the old grid is not partly opened", -2.0D, sealed.at(7.5D, 7.5D, 7.5D, null), 0.0D);
        bakes.tasks.remove().run();
        HullDistance open = bakes.subject.step();
        assertEquals("the distant centre of an open cabin is outside the envelope", 2.0D,
                open.at(7.5D, 7.5D, 7.5D, null), 0.0D);
        bakes.subject.publish(closed);
        assertTrue("closing the cabin also keeps the old complete grid until ready", bakes.subject.step() == open);
        bakes.tasks.remove().run();
        assertEquals("closing refills the distant interior", -2.0D,
                bakes.subject.step().at(7.5D, 7.5D, 7.5D, null), 0.0D);
        assertTrue("the bakes must not degrade", bakes.failures.isEmpty());
    }

    /** INV-VSK-36: deterministic publication interleavings, including replacement and removal during a bake. */
    @Pins("INV-VSK-36")
    @Regions(of = "INV-VSK-36", value = {"edit during bake", "empty hull"})
    @RedWitness(member = "HullRebuild#step",
            at = "int[] changed = next.base == current ? next.changed : next.snapshot.changedFrom(current == null ? null : current.snapshot);",
            replacedBy = "int[] changed = next.changed;",
            fails = "INV-VSK-36 box [8,9]", on = "2026-11-04")
    @RedWitness(member = "HullRebuild#step", at = "if (next.snapshot.isEmpty()) {", replacedBy = "if (Boolean.FALSE) {",
            fails = "a hull removed during a bake must not reappear", on = "2026-11-04")
    @Test
    public void aHullEditArrivingDuringABakeIsNotLost() {
        HullBakes bakes = new HullBakes(2.0D);
        HullDistance.Snapshot cube = HullDistance.Snapshot.capture(0, 0, 0, 17, 17, 17,
                (x, y, z) -> x == 8 && y == 8 && z == 8);
        bakes.subject.publish(cube);
        bakes.subject.step();
        bakes.tasks.remove().run();
        HullDistance original = bakes.subject.step();
        bakes.subject.publish(HullDistance.Snapshot.capture(0, 0, 0, 17, 17, 17,
                (x, y, z) -> x >= 4 && x <= 12 && y == 8 && z == 8));
        assertTrue("the large edit must keep the previous grid", bakes.subject.step() == original);
        bakes.subject.publish(cube);
        bakes.tasks.remove().run();
        bakes.subject.step();
        Runnable replacement = bakes.tasks.poll();
        if (replacement != null) {
            replacement.run();
        }
        assertRebuiltBox(bakes.subject.step(), 8, 9, 2.0D);
        bakes.subject.publish(HullDistance.Snapshot.capture(0, 0, 0, 17, 17, 17,
                (x, y, z) -> x >= 4 && x <= 12 && y == 8 && z == 8));
        bakes.subject.step();
        bakes.subject.publish(HullDistance.Snapshot.empty());
        bakes.tasks.remove().run();
        assertEquals("a hull removed during a bake must not reappear", null, bakes.subject.step());
        assertTrue("removal needs no bake", bakes.tasks.isEmpty());
        assertTrue("the bakes must not degrade", bakes.failures.isEmpty());
    }

    /** INV-VSK-36: a stopped executor reports the unrepresented geometry once and retains the old grid. */
    @Pins("INV-VSK-36")
    @Regions(of = "INV-VSK-36", value = {"failed bake"})
    @RedWitness(member = "HullRebuild#step", at = "handled = next; failed.accept(e);", replacedBy = "handled = next;",
            fails = "the failed publication must announce degradation", on = "2026-11-04")
    @Test
    public void aRejectedHullBakeReportsItsDegradationOnce() {
        HullBakes bakes = new HullBakes(2.0D);
        bakes.subject.publish(HullDistance.Snapshot.capture(0, 0, 0, 1, 1, 1, (x, y, z) -> true));
        bakes.subject.step();
        bakes.tasks.remove().run();
        HullDistance original = bakes.subject.step();
        bakes.reject = true;
        bakes.subject.publish(HullDistance.Snapshot.capture(0, 0, 0, 8, 8, 8, (x, y, z) -> true));
        assertTrue("a rejected bake retains the preceding grid", bakes.subject.step() == original);
        assertEquals("the failed publication must announce degradation", 1, bakes.failures.size());
        assertTrue("the failure names executor rejection",
                bakes.failures.get(0) instanceof java.util.concurrent.RejectedExecutionException);
        assertTrue("the next step retains that same complete grid", bakes.subject.step() == original);
        assertEquals("the same failed publication is reported only once", 1, bakes.failures.size());
    }

    /** A controllable executor lets one thread enumerate publication and completion order without racing. */
    private static final class HullBakes {
        private final java.util.Queue<Runnable> tasks = new java.util.ArrayDeque<>();
        private final List<Throwable> failures = new ArrayList<>();
        private final org.valkyrienskies.mod.common.collision.HullRebuild subject;
        private boolean reject;

        HullBakes(double band) {
            subject = new org.valkyrienskies.mod.common.collision.HullRebuild(task -> {
                if (reject) {
                    throw new java.util.concurrent.RejectedExecutionException("the executor was stopped");
                }
                tasks.add(task);
            }, band, failures::add);
        }
    }

    private static final class Encounters {
        private final ShipPairCollider pairs;
        private final List<HullDistance> hulls;
        private final List<UUID> ids;
        int encounters;
        /** Whether a point of either slab lay inside the other this step. */
        boolean touched;
        /** How many of this step's contacts were gaps, the point not yet inside the other. */
        int gaps;

        Encounters(ShipPairCollider pairs, HullDistance slab, List<UUID> ids) {
            this.pairs = pairs;
            this.hulls = Arrays.asList(slab, slab);
            this.ids = ids;
        }

        /**
         * One step with the upper slab's underside {@code over} above the lower one's top and falling onto it at
         * {@code closing}, its contacts solved as the physics loop solves an island; the meetings it made.
         */
        List<UUID[]> step(double over, double closing, boolean collide) {
            Quaterniond level = new Quaterniond();
            List<ShipTransform> poses = Arrays.asList(pose(new Vector3d(0, 1.0D + over, 0), level, 3, 1, 3),
                    pose(new Vector3d(), level, 3, 1, 3));
            Matrix3d unit = new Matrix3d();
            List<ContactSolve.Body> bodies = Arrays.asList(
                    new ContactSolve.Body(new Vector3d(0, -closing, 0), new Vector3d(), 1.0D, unit, 0.0D),
                    new ContactSolve.Body(new Vector3d(), new Vector3d(), 1.0D, unit, 0.0D));
            List<ShipPairCollider.Encounter> found = pairs.beginStep(ids, hulls, poses, bodies, DT, collide);
            encounters = found.size();
            touched = false;
            gaps = 0;
            List<ContactSolve.Contact> island = new ArrayList<>();
            for (ShipPairCollider.Encounter e : found) {
                e.search();
                for (ContactSolve.Contact c : e.firstInSecond()) {
                    island.add(c.between(bodies.get(e.firstIndex()), bodies.get(e.secondIndex())));
                }
                for (ContactSolve.Contact c : e.secondInFirst()) {
                    island.add(c.between(bodies.get(e.secondIndex()), bodies.get(e.firstIndex())));
                }
            }
            for (ContactSolve.Contact c : island) {
                touched |= c.depth() >= 0.0D;
                gaps += c.depth() < 0.0D ? 1 : 0;
            }
            if (!island.isEmpty()) {
                ContactSolve.solve(island, DT, ContactSolve.ENGINE_SLOP, WorldPhysicsCollider.COEFFICIENT_OF_RESTITUTION,
                        WorldPhysicsCollider.KINETIC_FRICTION_COEFFICIENT, ContactSolve.BASE_PASSES, false);
            }
            pairs.endStep();
            List<UUID[]> met = new ArrayList<>();
            pairs.drainMeetings((a, b) -> met.add(new UUID[]{a, b}));
            return met;
        }
    }
}
