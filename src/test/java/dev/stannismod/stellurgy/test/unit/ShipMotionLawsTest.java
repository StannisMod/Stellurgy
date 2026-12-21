package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.ship.control.*;
import dev.stannismod.stellurgy.ship.mass.MassContributor;
import dev.stannismod.stellurgy.ship.mass.MassContributor.Kind;
import dev.stannismod.stellurgy.ship.mass.ShipMassFrame;
import dev.stannismod.stellurgy.ship.mass.ShipMassFrameBuilder;
import dev.stannismod.stellurgy.test.CleanCommandLaw;
import dev.stannismod.stellurgy.test.ShipMotionCases;
import dev.stannismod.stellurgy.test.contract.LegacyWitness;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.Vec3i;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.*;

/**
 * The LAWS of ship-flight-model's kernel, one class for the owner (the contract levels and grouping
 * of the fast-tier rules): each method pins one contract, however much of the kernel checking it
 * needs wired. Its JOINTS with the readout and the mass frame are in
 * {@code integration/ShipMotionJointsTest}.
 *
 * <p>The capability solve's laws come first, on hand-placed hulls in this class's own frame; the
 * scheme's laws after, on {@link ShipMotionCases} hulls built from production's devices.</p>
 *
 * <p>What a hull can do is decided by where its devices are, and these pin the promises that follow:
 * a hull is as strong in a direction as it can be CLEANLY, a sign is not a symmetry, a wheel turns
 * but does not push and cannot hold forever, rotation is an acceleration on this hull's inertia, a
 * combined command never asks a device for more than it has, and the same hull gives the same
 * answer however its devices were listed.
 *
 * <p>The frame throughout: the helm faces +Z, up is +Y, so right is -X. Thrust {@code T} is an
 * arbitrary round number; every verdict is a relationship between figures of one hull.</p>
 */
public class ShipMotionLawsTest {

    private static final double T = 100_000.0D;
    /**
     * Measured 2026-09-30 with this set to zero: 7 of 11 methods pass exactly, and the first verdict
     * to differ in each of the other four is off by 1.5e-16 relative (200000.00000000003 against
     * 200000). Verdicts after a method's first were not reached by that run. So this bar is slack for
     * rounding, seven orders below any error a verdict here exists to catch.
     */
    private static final double EPS = 1.0e-9D;

    /** A constant: a {@code ControlFrame} copies its axes and hands them out read-only. */
    private static final ControlFrame HELM =
            ControlFrame.of(new Vector3d(0, 0, 1), new Vector3d(-1, 0, 0), new Vector3d(0, 1, 0));

    private static ActuatorId id(int x, int y, int z) {
        return new ActuatorId(x, y, z, 0);
    }

    /** A 5x1x5 slab of equal blocks centred on the origin: a hull with an honest inertia. */
    private static ShipMassFrame slab() {
        ShipMassFrameBuilder b = new ShipMassFrameBuilder();
        for (int x = -2; x <= 2; x++) {
            for (int z = -2; z <= 2; z++) {
                b.add(MassContributor.ofBlock(x, 0, z, 500.0D, Kind.STRUCTURAL));
            }
        }
        return b.build();
    }

    private static Actuator engine(int x, int y, int z, double fx, double fy, double fz) {
        return Actuator.pointForce(id(x, y, z), new Vector3d(x, y, z), new Vector3d(fx, fy, fz));
    }

    /** A sideways engine sharing a corner with a forward one: a second device in the same block. */
    private static Actuator sideEngine(int x, int z, double fx) {
        return Actuator.pointForce(new ActuatorId(x, 0, z, 1), new Vector3d(x, 0, z), new Vector3d(fx, 0, 0));
    }

    private static List<Actuator> wheel(int x, int y, int z, double torque, double capacity) {
        List<Actuator> out = new ArrayList<>();
        out.add(Actuator.pureTorque(new ActuatorId(x, y, z, 0), new Vector3d(torque, 0, 0), capacity));
        out.add(Actuator.pureTorque(new ActuatorId(x, y, z, 1), new Vector3d(0, torque, 0), capacity));
        out.add(Actuator.pureTorque(new ActuatorId(x, y, z, 2), new Vector3d(0, 0, torque), capacity));
        return out;
    }

    /**
     * The maintainer's own example, and the reason there are twelve directions: two engines aft and
     * one forward, all on the centre line, push forward twice as hard as they brake.
     *
     * Pins INV-SFM-02 (a sign is not a symmetry: two aft and one fore engine give surge 2T to T).
     */
    @Pins("INV-SFM-02")
    @RedWitness(verdict = "forward", member = "ShipCapability#solveOne(List,ShipMassFrame,ControlFrame,ControlDirection,boolean,boolean)", at = "java.util.Arrays.fill(upper, 1.0D);",
            replacedBy = "java.util.Arrays.fill(upper, 0.5D);", fails = "forward is twice the one braking engine",
            on = "2026-10-17")
    @RedWitness(verdict = "braking", member = "ShipCapability#solveOne(List,ShipMassFrame,ControlFrame,ControlDirection,boolean,boolean)", at = "if (!direction.isPositive())",
            replacedBy = "if (Boolean.FALSE)", fails = "braking is the one forward engine", on = "2026-10-19")
    @Test
    public void aSignIsNotASymmetry() {
        List<Actuator> hull = new ArrayList<>();
        hull.add(engine(-1, 0, -2, 0, 0, T));
        hull.add(engine(1, 0, -2, 0, 0, T));
        hull.add(engine(0, 0, 2, 0, 0, -T));
        ShipCapability cap = ShipCapability.solve(hull, slab(), HELM);
        assertEquals("forward is twice the one braking engine: both aft engines, balanced about the centre line",
                2.0D * T, cap.authority(ControlDirection.SURGE_POSITIVE, Endurance.SUSTAINED), T * EPS);
        assertEquals("braking is the one forward engine",
                T, cap.authority(ControlDirection.SURGE_NEGATIVE, Endurance.SUSTAINED), T * EPS);
    }

    /**
     * Bad geometry is weak, never spinny: an engine off the centre line makes torque with every
     * newton, and with nothing to balance it the hull may not use it for clean forward flight. Raw
     * thrust is two engines; clean thrust is the one on the line.
     *
     * Pins INV-SFM-03 (a bad build is weak, never spinny).
     */
    @Pins("INV-SFM-03")
    @RedWitness(member = "Actuator#wrenchOf", at = "Vector3d torque = arm.cross(force, new Vector3d()).add(maxTorque);",
            replacedBy = "Vector3d torque = new Vector3d(maxTorque);",
            fails = "only the centred engine delivers clean forward thrust", on = "2026-10-17")
    @Test
    public void anOffCentreEngineIsNotCleanThrust() {
        List<Actuator> hull = new ArrayList<>();
        hull.add(engine(0, 0, -2, 0, 0, T));
        hull.add(engine(2, 0, -2, 0, 0, T));
        ShipCapability cap = ShipCapability.solve(hull, slab(), HELM);
        assertEquals("only the centred engine delivers clean forward thrust",
                T, cap.authority(ControlDirection.SURGE_POSITIVE, Endurance.SUSTAINED), T * EPS);
    }

    /**
     * A hull's handling follows its cargo. Two engines abreast balance about a centred mass; load the
     * right side and the centre of mass moves toward it, the left engine's lever arm grows, and clean
     * forward thrust falls to the pair's new balance: {@code u_L · 1.5 = u_R · 0.5}, so 4/3 T.
     *
     * <p>Pins STAT-19 (recipes are derived state under a revision graph: a load moves the centre of
     * mass and the recipes follow it).</p>
     */
    @Pins("STAT-19")
    @RedWitness(verdict = "centred", member = "ShipCapability#solveOne(List,ShipMassFrame,ControlFrame,ControlDirection,boolean,boolean)", at = "java.util.Arrays.fill(upper, 1.0D);",
            replacedBy = "java.util.Arrays.fill(upper, 0.5D);", fails = "centred, both engines push fully", on = "2026-10-17")
    @RedWitness(verdict = "loaded right", member = "Actuator#wrenchOf", at = "Vector3d arm = new Vector3d(position).sub(centre);",
            replacedBy = "Vector3d arm = new Vector3d(position);", fails = "loaded right, the balance is", on = "2026-10-17")
    @Test
    public void loadingOneSideMovesTheBalance() {
        List<Actuator> hull = new ArrayList<>();
        hull.add(engine(1, 0, -2, 0, 0, T));  // left of the helm: +X is left when right is -X
        hull.add(engine(-1, 0, -2, 0, 0, T)); // right
        ShipMassFrame centred = new ShipMassFrameBuilder()
                .add(MassContributor.ofBlock(0, 0, 0, 1000.0D, Kind.STRUCTURAL)).build();
        ShipMassFrame loadedRight = new ShipMassFrameBuilder()
                .add(MassContributor.ofBlock(0, 0, 0, 1000.0D, Kind.STRUCTURAL))
                .add(MassContributor.ofBlock(-1, 0, 0, 1000.0D, Kind.CONTENT)).build();
        assertEquals("centred, both engines push fully",
                2.0D * T, ShipCapability.solve(hull, centred, HELM)
                        .authority(ControlDirection.SURGE_POSITIVE, Endurance.SUSTAINED), T * EPS);
        assertEquals("loaded right, the balance is u_L*1.5 = u_R*0.5",
                4.0D / 3.0D * T, ShipCapability.solve(hull, loadedRight, HELM)
                        .authority(ControlDirection.SURGE_POSITIVE, Endurance.SUSTAINED), T * EPS);
    }

    /**
     * A reaction wheel turns the hull and pushes it nowhere, and it cannot hold a turn forever: its
     * authority is BURST, with an endurance of exactly capacity over torque.
     *
     * Pins INV-SFM-04 (a wheel turns and never pushes, and a full wheel turns no more).
     */
    @Pins("INV-SFM-04")
    @RedWitness(verdict = "pushes nowhere", member = "Actuator#wrenchOf",
            at = "Vector3d torque = arm.cross(force, new Vector3d()).add(maxTorque);"
                    + " return new double[] {force.x(), force.y(), force.z(),",
            replacedBy = "Vector3d torque = arm.cross(maxTorque, new Vector3d());"
                    + " return new double[] {maxTorque.x(), maxTorque.y(), maxTorque.z(),",
            fails = "a wheel pushes nowhere", on = "2026-10-17")
    @RedWitness(verdict = "nothing forever", member = "Actuator#isSustained", at = "return Double.isInfinite(momentumCapacity);",
            replacedBy = "return true;", fails = "a wheel alone holds nothing forever", on = "2026-10-17")
    @RedWitness(verdict = "turns for a while", member = "ShipCapability#solve", at = ": solveOne(fixed, mass, frame, d, false);",
            replacedBy = ": solveOne(fixed, mass, frame, d, true);", fails = "but it turns the hull for a while",
            on = "2026-10-17")
    @RedWitness(verdict = "endurance", member = "ShipCapability#solveOne(List,ShipMassFrame,ControlFrame,ControlDirection,boolean,boolean)",
            at = "double rate = Math.abs(throttles[i]) * act.maxTorque().length();",
            replacedBy = "double rate = Math.abs(throttles[i]);", fails = "yaw endurance is capacity / torque",
            on = "2026-10-17")
    @Test
    public void aWheelTurnsButDoesNotPush() {
        double torque = 5_000.0D;
        double capacity = 20_000.0D;
        ShipCapability cap = ShipCapability.solve(wheel(0, 1, 0, torque, capacity), slab(), HELM);
        for (ControlDirection d : ControlDirection.values()) {
            if (d.axis().isRotation()) {
                assertEquals(d + ": a wheel alone holds nothing forever",
                        0.0D, cap.authority(d, Endurance.SUSTAINED), 0.0D);
                assertTrue(d + ": but it turns the hull for a while",
                        cap.authority(d, Endurance.BURST) > 0.0D);
            } else {
                assertEquals(d + ": a wheel pushes nowhere",
                        0.0D, cap.authority(d, Endurance.BURST), 0.0D);
            }
        }
        // the slab is symmetric about Y, so pure yaw uses the Y wheel alone, at full torque
        assertEquals("yaw endurance is capacity / torque",
                capacity / torque, cap.burstSeconds(ControlDirection.YAW_POSITIVE), EPS);
    }

    /**
     * The wheel's one job in translation: an off-centre engine plus a wheel to null its torque gives
     * clean forward thrust — for the seconds the wheel can absorb the moment, and not in general.
     */
    @RedWitness(verdict = "not sustained", member = "ShipCapability#solve", at = ": solveOne(fixed, mass, frame, d, true);",
            replacedBy = ": solveOne(fixed, mass, frame, d, false);", fails = "none of it is sustained", on = "2026-10-17")
    @RedWitness(verdict = "the full engine", member = "ShipCapability#solve", at = ": solveOne(fixed, mass, frame, d, false);",
            replacedBy = ": solveOne(fixed, mass, frame, d, true);", fails = "a wheel buys the full engine for a while",
            on = "2026-10-17")
    @RedWitness(verdict = "for a while", member = "ShipCapability#solveOne(List,ShipMassFrame,ControlFrame,ControlDirection,boolean,boolean)",
            at = "double rate = Math.abs(throttles[i]) * act.maxTorque().length();",
            replacedBy = "double rate = Math.abs(throttles[i]);", fails = "for capacity over the moment it nulls",
            on = "2026-10-17")
    @Test
    public void aWheelBuysCleanThrustForAWhile() {
        List<Actuator> hull = new ArrayList<>();
        hull.add(engine(2, 0, -2, 0, 0, T)); // off the centre line: torque about Y of 2T
        hull.addAll(wheel(0, 1, 0, 4.0D * T, 10.0D * T));
        ShipCapability cap = ShipCapability.solve(hull, slab(), HELM);
        assertEquals("none of it is sustained",
                0.0D, cap.authority(ControlDirection.SURGE_POSITIVE, Endurance.SUSTAINED), 0.0D);
        assertEquals("a wheel buys the full engine for a while",
                T, cap.authority(ControlDirection.SURGE_POSITIVE, Endurance.BURST), T * EPS);
        assertEquals("for capacity over the moment it nulls: 10T / 2T",
                5.0D, cap.burstSeconds(ControlDirection.SURGE_POSITIVE), EPS);
    }

    /**
     * Rotation is an acceleration on THIS hull: the same devices turn a hull with twice the inertia
     * half as fast, while the torque behind it is the same.
     *
     * <p>Pins STAT-17 (torque authority and angular performance are different quantities).</p>
     */
    @Pins("STAT-17")
    @RedWitness(verdict = "half as fast", member = "ShipCapability#solveOne(List,ShipMassFrame,ControlFrame,ControlDirection,boolean,boolean)",
            at = "Vector3d t = mass.getInertia().transform(new Vector3d(axis));", replacedBy = "Vector3d t = new Vector3d(axis);",
            fails = "twice the inertia turns half as fast", on = "2026-10-17")
    @RedWitness(verdict = "the same torque", member = "ShipCapability#torque",
            at = "return authority(direction, endurance) * inertiaAlong(frame.axis(direction.axis())).length();",
            replacedBy = "return authority(direction, endurance);", fails = "behind the same torque", on = "2026-10-17")
    @Test
    public void rotationIsAnAccelerationOnThisHull() {
        List<Actuator> wheels = wheel(0, 0, 0, 5_000.0D, 1.0e9D);
        ShipMassFrameBuilder light = new ShipMassFrameBuilder();
        ShipMassFrameBuilder heavy = new ShipMassFrameBuilder();
        for (int x = -2; x <= 2; x++) {
            light.add(MassContributor.ofBlock(x, 0, 0, 500.0D, Kind.STRUCTURAL));
            heavy.add(MassContributor.ofBlock(x, 0, 0, 1000.0D, Kind.STRUCTURAL));
        }
        ShipCapability l = ShipCapability.solve(wheels, light.build(), HELM);
        ShipCapability h = ShipCapability.solve(wheels, heavy.build(), HELM);
        assertEquals("twice the inertia turns half as fast",
                l.authority(ControlDirection.YAW_POSITIVE, Endurance.BURST) / 2.0D,
                h.authority(ControlDirection.YAW_POSITIVE, Endurance.BURST), EPS);
        assertEquals("behind the same torque",
                l.torque(ControlDirection.YAW_POSITIVE, Endurance.BURST),
                h.torque(ControlDirection.YAW_POSITIVE, Endurance.BURST), EPS * 5_000.0D);
    }

    /**
     * Forward, right and yaw together, each within its own authority but more than the shared
     * engines can give at once: no device is driven past full, and what the hull delivers keeps the
     * proportions asked for.
     *
     * <p>The hull is four corner engines pushing forward and four pushing right, so forward and right
     * share nothing but yaw shares everything. Asked for 80% forward, 80% right, 80% yaw, the recipes
     * sum past one and the whole command is scaled.</p>
     *
     * <p>Pins INV-SFM-06 (a combined command never drives a device past full and keeps the requested
     * proportions) and STAT-18 (multi-axis commands compose, then saturate globally — the λ-law
     * itself).</p>
     */
    @Pins({"INV-SFM-06", "STAT-18"})
    @LegacyWitness(prose = "one break per verdict, 2026-09-30 — \"no device past full\" is held by TWO"
            + " mechanisms — {@code CleanAxisScheme#allocate} at {@code if (lambda < 1.0D)}'s global factor and {@code MomentumStore#liveRange} at {@code range[i][1] = 1.0D;}'s live"
            + " range — and only both broken fail it, with 1.6; {@code CleanAxisScheme#allocate} at {@code if (lambda < 1.0D)} with the saturation"
            + " flag not raised fails \"reports saturation\"; {@code CleanAxisScheme#allocate} at {@code if (lambda < 1.0D)} with the global factor"
            + " skipped (the live range then clips) fails \"the proportions asked for\" with 3.2 against 2.0, and"
            + " so does {@code CleanAxisScheme#allocate} at {@code u[i] *= lambda;} clipping each over-full device instead of scaling the command.")
    @RedWitness(verdict = "reports saturation", member = "CleanAxisScheme#allocate",
            at = "if (lambda < 1.0D) { saturated = true;", replacedBy = "if (lambda < 1.0D) {",
            fails = "the command was more than the hull had, so it reports saturation", on = "2026-10-17")
    @RedWitness(verdict = "the proportions, scaled", member = "CleanAxisScheme#allocate", at = "if (lambda < 1.0D)",
            replacedBy = "if (Boolean.FALSE)", fails = "the proportions asked for", on = "2026-10-19")
    @RedWitness(verdict = "the proportions, not clipped", member = "CleanAxisScheme#allocate", at = "u[i] *= lambda;",
            replacedBy = "u[i] = Math.min(u[i], 1.0D);", fails = "the proportions asked for", on = "2026-10-17")
    @Test
    public void aCombinedCommandIsScaledNotClipped() {
        List<Actuator> hull = new ArrayList<>();
        hull.add(engine(2, 0, -2, 0, 0, T));
        hull.add(engine(-2, 0, -2, 0, 0, T));
        hull.add(engine(2, 0, 2, 0, 0, T));
        hull.add(engine(-2, 0, 2, 0, 0, T));
        hull.add(sideEngine(2, 2, -T));
        hull.add(sideEngine(2, -2, -T));
        hull.add(sideEngine(-2, 2, T));
        hull.add(sideEngine(-2, -2, T));
        ShipMassFrame mass = slab();
        ShipCapability cap = ShipCapability.solve(hull, mass, HELM);
        double m = mass.getTotalMass();
        double surge = cap.authority(ControlDirection.SURGE_POSITIVE, Endurance.SUSTAINED);
        double sway = cap.authority(ControlDirection.SWAY_POSITIVE, Endurance.SUSTAINED);
        double yaw = cap.authority(ControlDirection.YAW_POSITIVE, Endurance.SUSTAINED);
        Vector3d accel = new Vector3d(0, 0, 0.8D * surge / m).add(new Vector3d(-0.8D * sway / m, 0, 0));
        Vector3d alpha = new Vector3d(0, 0.8D * yaw, 0);
        ActuatorCommand cmd = ControlScheme.cleanAxes().allocateUnmeteredCruiseAsSolved(cap, accel, alpha, new MomentumStore(), 0.05D);
        for (int i = 0; i < hull.size(); i++) {
            assertTrue("no device past full: #" + i + " at " + cmd.throttle(i), cmd.throttle(i) <= 1.0D + EPS);
        }
        assertTrue("the command was more than the hull had, so it reports saturation", cmd.isSaturated());
        double deliveredSurge = cmd.force().z();
        double deliveredSway = -cmd.force().x();
        assertEquals("the proportions asked for: forward over right as asked",
                surge / sway, deliveredSurge / deliveredSway, EPS);
    }

    /**
     * A wheel that has given all the momentum it can hold gives no more in that sense, and is free
     * in the other. Conservation, booked per device.
     *
     * Pins INV-SFM-04 (a wheel turns and never pushes, and a full wheel turns no more).
     */
    @Pins("INV-SFM-04")
    @RedWitness(verdict = "fresh", member = "MomentumStore#liveRange",
            at = "range[i][1] = Math.max(0.0D, Math.min(1.0D, (cap - now) / rate));", replacedBy = "range[i][1] = 0.0D;",
            fails = "fresh, the wheel gives its full torque", on = "2026-10-17")
    @RedWitness(verdict = "full", member = "MomentumStore#liveRange", at = "double now = given(a.id());",
            replacedBy = "double now = 0.0D;", fails = "a full wheel turns nothing more", on = "2026-10-17")
    @RedWitness(verdict = "says so", member = "CleanAxisScheme#allocate",
            at = "if (!(recipe.authority > 0.0D)) { saturated = true; continue; }",
            replacedBy = "if (!(recipe.authority > 0.0D)) { continue; }", fails = "and says it delivered less than asked",
            on = "2026-10-17")
    @RedWitness(verdict = "unwinds", member = "MomentumStore#liveRange",
            at = "range[i][0] = Math.min(0.0D, Math.max(a.minThrottle(), (-cap - now) / rate));",
            replacedBy = "range[i][0] = 0.0D;", fails = "but it can unwind", on = "2026-10-17")
    @Test
    public void aFullWheelTurnsNothingMore() {
        double torque = 5_000.0D;
        double capacity = 1_000.0D; // 0.2 s of full torque
        ShipCapability cap = ShipCapability.solve(wheel(0, 0, 0, torque, capacity), slab(), HELM);
        MomentumStore store = new MomentumStore();
        ControlScheme scheme = ControlScheme.cleanAxes();
        Vector3d wantYaw = new Vector3d(0, cap.authority(ControlDirection.YAW_POSITIVE, Endurance.BURST), 0);
        ActuatorCommand first = scheme.allocateUnmeteredCruiseAsSolved(cap, new Vector3d(), wantYaw, store, 0.1D);
        assertEquals("fresh, the wheel gives its full torque", torque, first.torque().y(), torque * EPS);
        scheme.allocateUnmeteredCruiseAsSolved(cap, new Vector3d(), wantYaw, store, 0.1D); // now full: 0.2 s at 5000
        ActuatorCommand full = scheme.allocateUnmeteredCruiseAsSolved(cap, new Vector3d(), wantYaw, store, 0.1D);
        assertEquals("a full wheel turns nothing more", 0.0D, full.torque().y(), torque * EPS);
        assertTrue("and says it delivered less than asked", full.isSaturated());
        ActuatorCommand back = scheme.allocateUnmeteredCruiseAsSolved(cap, new Vector3d(), wantYaw.negate(new Vector3d()), store, 0.1D);
        assertEquals("but it can unwind", -torque, back.torque().y(), torque * EPS);
    }

    /**
     * The answer is a function of the hull, not of the order its devices were found in: shuffling
     * the list gives the identical recipes, to the last bit. Otherwise a relog, or the other side of
     * the connection, would fly a different ship.
     *
     * <p>Pins INV-SFM-05 (recipes are bit-identical under any listing order) and STAT-16 (clean
     * authority is a deterministic allocation: identical hull state gives identical recipes).</p>
     */
    @Pins({"INV-SFM-05", "STAT-16"})
    @RedWitness(member = "ShipCapability#solve", at = "sorted.sort((a, b) -> a.id().compareTo(b.id()));", replacedBy = "",
            fails = "after shuffle 0", on = "2026-10-17")
    @Test
    public void theAnswerDoesNotDependOnListingOrder() {
        Random rng = new Random(7);
        List<Actuator> hull = randomHull(rng, 10, true);
        ShipMassFrame mass = slab();
        ShipCapability reference = ShipCapability.solve(hull, mass, HELM);
        for (int shuffle = 0; shuffle < 5; shuffle++) {
            List<Actuator> copy = new ArrayList<>(hull);
            Collections.shuffle(copy, new Random(shuffle));
            ShipCapability again = ShipCapability.solve(copy, mass, HELM);
            for (ControlDirection d : ControlDirection.values()) {
                for (Endurance e : Endurance.values()) {
                    assertEquals(d + " " + e + " after shuffle " + shuffle,
                            reference.explain(d, e), again.explain(d, e));
                }
            }
        }
    }

    /**
     * The constraints are the contract, over hulls nobody designed: on 500 random layouts every
     * direction's recipe keeps every throttle in its range and does ONLY what it names — the
     * wrench it produces, read back through a combined command, has no component off its axis.
     *
     * <p>Read through the public scheme on purpose: a one-axis demand at exactly the axis's
     * authority is the recipe itself, so this checks the delivered wrench and not the solver's own
     * bookkeeping.</p>
     *
     * Pins INV-SFM-01 (every recipe keeps each throttle in range and does only what it names).
     */
    @Pins("INV-SFM-01")
    @LegacyWitness(prose = "one break per verdict, 2026-09-30 — {@code ShipCapability#solveOne} at {@code return new Recipe(throttles, s, seconds);} negating the"
            + " authority fails \"never negative\"; \"throttle in range\" is held by the solver's bound"
            + " ({@code ShipCapability#solveOne} at {@code java.util.Arrays.fill(upper, 1.0D);}, {@code ShipCapability#solveOne} at {@code double x = Math.max(0.0D, Math.min(1.0D, result.x[j]));}), the scheme's global factor ({@code CleanAxisScheme#allocate} at {@code u[i] *= lambda;})"
            + " and the live range ({@code MomentumStore#liveRange} at {@code range[i][1] = 1.0D;}) — all four broken fail it with 2.0 on layout 0;"
            + " {@code ShipCapability#solveOne} at {@code a[k][j] = w[k] / (k < 3 ? forceScale : torqueScale);} dropping the sideways-force row with {@code ShipCapability#solveOne} at {@code if (forceResidual > AllocationTolerances.FORCE_RESIDUAL * forceScale}'s check skipped"
            + " fails \"nothing off its axis, force\" with 4.3e4 on layout 1; the same two lines zeroing the torque"
            + " rows fail \"nothing off its axis, torque\" with 2.5e5 on layout 0; {@code ShipCapability#solve} at {@code boolean massless = !(mass.getTotalMass() > AllocationTolerances.MASS_EPSILON);}"
            + " treating every hull as massless (zero authority everywhere, so every check above is skipped)"
            + " fails \"must not be an empty sample\" with 0 of 6000. Healthy, measured 2026-09-30: 3470 recipes"
            + " checked.")
    @RedWitness(verdict = "never negative", member = "ShipCapability#solveOne(List,ShipMassFrame,ControlFrame,ControlDirection,boolean,boolean)", at = "return new Recipe(throttles, s, seconds);",
            replacedBy = "return new Recipe(throttles, -s, seconds);", fails = "never negative", on = "2026-10-17")
    @RedWitness(verdict = "not an empty sample", member = "ShipCapability#solve",
            at = "boolean massless = !(mass.getTotalMass() > AllocationTolerances.MASS_EPSILON);",
            replacedBy = "boolean massless = true;", fails = "the recipes checked must not be an empty sample",
            on = "2026-10-17")
    @Test
    public void everyRecipeStaysInRangeAndDoesOnlyWhatItNames() {
        Random rng = new Random(20260930L);
        ShipMassFrame mass = slab();
        double worstForce = 0.0D;
        double worstTorque = 0.0D;
        int checked = 0;
        for (int layout = 0; layout < 500; layout++) {
            List<Actuator> hull = randomHull(rng, 1 + rng.nextInt(14), rng.nextBoolean());
            ShipCapability cap = ShipCapability.solve(hull, mass, HELM);
            for (ControlDirection d : ControlDirection.values()) {
                double authority = cap.authority(d, Endurance.BURST);
                assertTrue(d + " authority is never negative", authority >= 0.0D);
                if (authority == 0.0D) {
                    continue;
                }
                checked++;
                Vector3d axis = new Vector3d(HELM.axis(d.axis()));
                if (!d.isPositive()) {
                    axis.negate();
                }
                Vector3d accel = new Vector3d();
                Vector3d alpha = new Vector3d();
                if (d.axis().isRotation()) {
                    alpha.set(axis).mul(authority);
                } else {
                    accel.set(axis).mul(authority / mass.getTotalMass());
                }
                MomentumStore unlimited = new MomentumStore();
                ActuatorCommand cmd = ControlScheme.cleanAxes().allocateUnmeteredCruiseAsSolved(cap, accel, alpha, unlimited, 0.0D);
                for (int i = 0; i < cap.actuators().size(); i++) {
                    double u = cmd.throttle(i);
                    double min = cap.actuators().get(i).minThrottle();
                    assertTrue("layout " + layout + " " + d + ": throttle in range, got " + u,
                            u >= min - EPS && u <= 1.0D + EPS);
                }
                Vector3d offForce;
                Vector3d offTorque;
                if (d.axis().isRotation()) {
                    offForce = new Vector3d(cmd.force());
                    Vector3d wanted = mass.getInertia().transform(new Vector3d(axis)).mul(authority);
                    offTorque = new Vector3d(cmd.torque()).sub(wanted);
                } else {
                    offForce = new Vector3d(cmd.force()).sub(new Vector3d(axis).mul(authority));
                    offTorque = new Vector3d(cmd.torque());
                }
                // The bars are production's own tolerance (AllocationTolerances, 1e-6 of the largest
                // column) carried into these units: forces are bounded by the largest device figure,
                // and a torque column by that figure times the longest lever arm on this slab, under
                // 4 m — hence the x2 and x8 slack. Measured 2026-09-30 over these 500 layouts: worst
                // residual 1.9e-15 (force) and 6.6e-16 (torque) of that scale.
                double scale = largestForce(hull);
                worstForce = Math.max(worstForce, offForce.length() / scale);
                worstTorque = Math.max(worstTorque, offTorque.length() / (scale * 4.0D));
                assertTrue("layout " + layout + " " + d + ": nothing off its axis, force residual "
                        + offForce.length(), offForce.length() <= 1.0e-6D * scale * 2.0D);
                assertTrue("layout " + layout + " " + d + ": nothing off its axis, torque residual "
                        + offTorque.length(), offTorque.length() <= 1.0e-6D * scale * 8.0D);
            }
        }
        System.out.println("[capability] worst relative residual over 500 layouts: force "
                + worstForce + ", torque " + worstTorque + ", recipes checked " + checked);
        // Every verdict above is skipped for a direction the hull cannot deliver, so an allocator
        // that answered zero everywhere would pass them all. The sample must not be empty.
        assertTrue("the recipes checked must not be an empty sample: " + checked
                + " of " + (500 * ControlDirection.values().length), checked > 0);
    }

    private static double largestForce(List<Actuator> hull) {
        double s = 0.0D;
        for (Actuator a : hull) {
            s = Math.max(s, Math.max(a.maxForce().length(), a.maxTorque().length()));
        }
        return s;
    }

    /** Engines on the slab's footprint, each pushing along one of the six block faces; maybe a wheel. */
    private static List<Actuator> randomHull(Random rng, int engines, boolean withWheel) {
        List<Actuator> hull = new ArrayList<>();
        List<ActuatorId> used = new ArrayList<>();
        int[][] faces = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        while (hull.size() < engines) {
            int x = rng.nextInt(5) - 2;
            int y = rng.nextInt(3) - 1;
            int z = rng.nextInt(5) - 2;
            ActuatorId aid = id(x, y, z);
            if (used.contains(aid)) {
                continue;
            }
            used.add(aid);
            int[] f = faces[rng.nextInt(6)];
            double thrust = T * (0.5D + rng.nextDouble());
            hull.add(Actuator.pointForce(aid, new Vector3d(x, y, z),
                    new Vector3d(f[0] * thrust, f[1] * thrust, f[2] * thrust)));
        }
        if (withWheel) {
            hull.addAll(wheel(0, 2, 0, T * rng.nextDouble(), 1.0e6D));
        }
        return hull;
    }

    /**
     * A spent wheel does not leave the hull tumbling: while the wheel can absorb the moment, the burst
     * recipe fires the off-centre engine too and pushes 2T cleanly; once the wheel is full in the
     * sense that recipe needs, the command falls back to the sustained recipe — the centred engine
     * alone, T, still clean — instead of firing the off-centre engine with nothing nulling its moment.
     *
     * <p>Found 2026-09-30 by the e2e pass: a laden craft commanded forward past its sustained figure
     * tumbled (ω to 1.7 rad/s) once its wheel had been spent.</p>
     *
     * <p>Pins STAT-19 (recipes are derived state under a revision graph: operational state changed —
     * the wheel spent — and the live command falls back to the clean recipe for the new state).</p>
     */
    @Pins("STAT-19")
    @RedWitness(verdict = "clean", member = "CleanAxisScheme#allocate",
            at = "recipe = burstIfItCanDeliver(capability, direction, recipe, amount, u, live);",
            replacedBy = "recipe = capability.recipe(direction, Endurance.BURST);",
            fails = "a spent wheel leaves the push clean", on = "2026-10-17")
    @RedWitness(verdict = "the sustained figure", member = "CleanAxisScheme#burstIfItCanDeliver", at = "return sustained;",
            replacedBy = "return Recipe.none(burst.throttles.length);", fails = "and delivers the sustained figure",
            on = "2026-10-17")
    @RedWitness(verdict = "says so", member = "CleanAxisScheme#allocate", at = "fraction = 1.0D; saturated = true;",
            replacedBy = "fraction = 1.0D;", fails = "and says it delivered less than asked", on = "2026-10-17")
    @Test
    public void aSpentWheelFallsBackToTheCleanRecipe() {
        List<Actuator> hull = new ArrayList<>();
        hull.add(engine(0, 0, -2, 0, 0, T));
        hull.add(engine(2, 0, -2, 0, 0, T)); // off-centre: a moment of 2T about Y the wheel must null
        hull.addAll(wheel(0, 1, 0, 4.0D * T, 10.0D * T));
        ShipMassFrame mass = slab();
        ShipCapability cap = ShipCapability.solve(hull, mass, HELM);
        double want = 2.0D * T / mass.getTotalMass();
        ControlScheme scheme = ControlScheme.cleanAxes();

        ActuatorCommand fresh = scheme.allocateUnmeteredCruiseAsSolved(cap, new Vector3d(0, 0, want), new Vector3d(), new MomentumStore(), 0.05D);
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged(
                "the control leg: a fresh wheel lets the burst recipe push 2T (got " + fresh.force().z() + ")",
                Math.abs(fresh.force().z() - 2.0D * T) < T * EPS && fresh.torque().length() < T * EPS);

        MomentumStore full = new MomentumStore();
        for (int i = 0; i < cap.actuators().size(); i++) {
            Actuator a = cap.actuators().get(i);
            if (!a.isSustained()) {
                full.restore(a.id(), a.momentumCapacity()); // full in the positive sense on every axis
            }
        }
        ActuatorCommand spent = scheme.allocateUnmeteredCruiseAsSolved(cap, new Vector3d(0, 0, want), new Vector3d(), full, 0.05D);
        assertEquals("a spent wheel leaves the push clean", 0.0D, spent.torque().length(), T * EPS);
        assertEquals("and delivers the sustained figure: the centred engine alone",
                cap.authority(ControlDirection.SURGE_POSITIVE, Endurance.SUSTAINED), spent.force().z(), T * EPS);
        assertTrue("and says it delivered less than asked", spent.isSaturated());
    }

    /**
     * Side engines at the four corners, pushing across the hull: a clean couple about yaw in both
     * senses, 4T of sustained torque each way, and no clean push at all. The hull the desaturation
     * scenarios unload a wheel on.
     */
    private static List<Actuator> yawCouple() {
        List<Actuator> hull = new ArrayList<>();
        hull.add(sideEngine(2, 2, -T));
        hull.add(sideEngine(2, -2, -T));
        hull.add(sideEngine(-2, 2, T));
        hull.add(sideEngine(-2, -2, T));
        return hull;
    }

    /** The index, in {@code cap}'s allocation order, of the device named {@code id}. */
    private static int indexOf(ShipCapability cap, ActuatorId id) {
        for (int i = 0; i < cap.actuators().size(); i++) {
            if (cap.actuators().get(i).id().equals(id)) {
                return i;
            }
        }
        throw new AssertionError("no device " + id + " in " + cap.actuators());
    }

    /**
     * An idle wheel is given back its momentum by the thrusters, and the hull feels none of it: with
     * nothing commanded, a yaw wheel holding 2.53 s of its own torque is run back to empty — every step
     * nearer, never past — while the net force and torque on the hull stay at zero. The sustained
     * couple cancels what the unwinding wheel would do to the hull.
     *
     * <p>The negative half, in the same method: on a hull with NOTHING but wheels — no sustained
     * torque to cancel the unwinding with — the wheel keeps what it holds, because unloading it would
     * turn the hull.</p>
     *
     * Pins INV-SFM-11 (a wheel the command leaves idle is given back its momentum).
     */
    @Pins("INV-SFM-11")
    @RedWitness(verdict = "emptied", member = "CleanAxisScheme#allocate", at = "desaturate(capability, u, momentum, dt);",
            replacedBy = "", fails = "every step brings it nearer empty", on = "2026-10-17")
    @RedWitness(verdict = "turned about nothing", member = "CleanAxisScheme#desaturate", at = "delta[k] += holding[k];",
            replacedBy = "", fails = "and turned about nothing", on = "2026-10-17")
    @RedWitness(verdict = "never past empty", member = "CleanAxisScheme#desaturate", at = "Math.min(1.0D, -held / rate))",
            replacedBy = "Math.min(1.0D, Math.signum(-held)))", fails = "the wheel never unloads past empty", on = "2026-10-17")
    @RedWitness(verdict = "keeps what it holds", member = "CleanAxisScheme#desaturate", at = "if (holding == null) {",
            replacedBy = "if (holding == null) { holding = new double[n]; } if (Boolean.FALSE) {",
            fails = "a wheel nothing can hold the hull against keeps what it holds", on = "2026-10-19")
    @Test
    public void anIdleWheelIsGivenBackByTheThrustersWithoutTurningTheHull() {
        double torque = 2.0D * T; // inside the couple's 4T, so the thrusters can cancel all of it
        List<Actuator> hull = yawCouple();
        hull.addAll(wheel(0, 1, 0, torque, 10.0D * T));
        ShipCapability cap = ShipCapability.solve(hull, slab(), HELM);
        ActuatorId yawWheel = new ActuatorId(0, 1, 0, 1);
        // 2.53 s of full torque, well inside capacity — and not a whole number of 0.05 s steps, so the
        // last step must stop at empty rather than land on it by arithmetic.
        double held = 2.53D * torque;
        MomentumStore store = new MomentumStore();
        store.restore(yawWheel, held);
        ControlScheme scheme = ControlScheme.cleanAxes();

        double before = held;
        boolean emptied = false;
        for (int step = 0; step < 1000 && !emptied; step++) {
            ActuatorCommand idle = scheme.allocateUnmeteredCruiseAsSolved(cap, new Vector3d(), new Vector3d(), store, 0.05D);
            double now = store.given(yawWheel);
            assertEquals("step " + step + ": the hull is pushed nowhere while the wheel unloads",
                    0.0D, idle.force().length(), T * EPS);
            assertEquals("step " + step + ": and turned about nothing",
                    0.0D, idle.torque().length(), T * EPS);
            assertTrue("step " + step + ": the wheel never unloads past empty: " + now, now >= 0.0D);
            assertTrue("step " + step + ": every step brings it nearer empty: " + before + " -> " + now,
                    now < before);
            before = now;
            emptied = now == 0.0D;
        }
        assertTrue("the idle wheel is emptied, ending at " + before, emptied);

        // NEGATIVE HALF: nothing aboard can cancel the unwinding, so the wheel keeps its momentum.
        ShipCapability wheelsOnly = ShipCapability.solve(wheel(0, 1, 0, torque, 10.0D * T), slab(), HELM);
        MomentumStore kept = new MomentumStore();
        kept.restore(yawWheel, held);
        ActuatorCommand alone = scheme.allocateUnmeteredCruiseAsSolved(wheelsOnly, new Vector3d(), new Vector3d(), kept, 0.05D);
        assertEquals("a wheel nothing can hold the hull against keeps what it holds",
                held, kept.given(yawWheel), 0.0D);
        assertEquals("and the hull is left alone", 0.0D, alone.torque().length(), 0.0D);
    }

    /**
     * A wheel the command is using is not unloaded under it: a yaw command past the couple's
     * sustained figure leans on the wheel, and the throttles it gets are the same whether the wheel
     * starts empty or half full — unloading does not fight a burst.
     *
     * <p>The positive half, in the same method: the same half-full wheel with NOTHING commanded is
     * unloaded, so the equality above is not a hull on which nothing ever unloads.</p>
     *
     * Pins INV-SFM-11 (a wheel the command uses is not unloaded).
     */
    @Pins("INV-SFM-11")
    @RedWitness(verdict = "not unloaded in use", member = "CleanAxisScheme#desaturate",
            at = "if (wheel.isSustained() || u[i] != 0.0D)", replacedBy = "if (wheel.isSustained())",
            fails = "gets the same throttle whatever the wheel already holds", on = "2026-10-17")
    @RedWitness(verdict = "unloaded idle", member = "CleanAxisScheme#allocate", at = "desaturate(capability, u, momentum, dt);",
            replacedBy = "", fails = "with nothing commanded the same wheel is unloaded", on = "2026-10-17")
    @Test
    public void aWheelInUseIsNotUnloadedUnderTheCommand() {
        double torque = 2.0D * T;
        List<Actuator> hull = yawCouple();
        hull.addAll(wheel(0, 1, 0, torque, 10.0D * T));
        ShipCapability cap = ShipCapability.solve(hull, slab(), HELM);
        ActuatorId yawWheel = new ActuatorId(0, 1, 0, 1);
        int wheelIndex = indexOf(cap, yawWheel);
        double half = 5.0D * T;
        ControlScheme scheme = ControlScheme.cleanAxes();
        Vector3d burstYaw = new Vector3d(0,
                0.9D * cap.authority(ControlDirection.YAW_POSITIVE, Endurance.BURST), 0);
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged(
                "the command must be past the sustained yaw, or it does not use the wheel",
                burstYaw.y > cap.authority(ControlDirection.YAW_POSITIVE, Endurance.SUSTAINED));

        ActuatorCommand fromEmpty = scheme.allocateUnmeteredCruiseAsSolved(cap, new Vector3d(), burstYaw, new MomentumStore(), 0.05D);
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged(
                "the burst must lean on the yaw wheel", fromEmpty.throttle(wheelIndex) != 0.0D);
        MomentumStore halfFull = new MomentumStore();
        halfFull.restore(yawWheel, half);
        ActuatorCommand fromHalf = scheme.allocateUnmeteredCruiseAsSolved(cap, new Vector3d(), burstYaw, halfFull, 0.05D);
        for (int i = 0; i < cap.actuators().size(); i++) {
            assertEquals("device #" + i + " gets the same throttle whatever the wheel already holds",
                    fromEmpty.throttle(i), fromHalf.throttle(i), EPS);
        }

        // POSITIVE HALF: the same half-full wheel, nothing commanded, IS unloaded.
        MomentumStore idle = new MomentumStore();
        idle.restore(yawWheel, half);
        scheme.allocateUnmeteredCruiseAsSolved(cap, new Vector3d(), new Vector3d(), idle, 0.05D);
        assertTrue("with nothing commanded the same wheel is unloaded: " + idle.given(yawWheel),
                idle.given(yawWheel) < half);
    }

    /**
     * A hull with no mass is not a hull that can be given an acceleration.
     *
     * <p>The control's own witness: with {@code ShipCapability#solve} at {@code boolean massless = !(mass.getTotalMass() > AllocationTolerances.MASS_EPSILON);}
     * answering massless for every hull, the scenario stops at "the same engine on a hull with mass
     * must have authority" — the verdict alone would have stayed green — 2026-10-04.</p>
     */
    @RedWitness(member = "ShipCapability#solve", at = "boolean massless = !(mass.getTotalMass() > AllocationTolerances.MASS_EPSILON);",
            replacedBy = "boolean massless = false;", fails = "no mass, no authority", on = "2026-10-17")
    @Test
    public void aMasslessHullHasNoAuthority() {
        List<Actuator> hull = new ArrayList<>();
        hull.add(engine(0, 0, -2, 0, 0, T));
        // CONTROL, same engine: on a hull with mass it pushes. Without this an allocator that answered
        // nothing for every hull would pass the verdict below.
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged(
                "the same engine on a hull with mass must have authority",
                ShipCapability.solve(hull, slab(), HELM)
                        .authority(ControlDirection.SURGE_POSITIVE, Endurance.BURST) > 0.0D);
        ShipCapability cap = ShipCapability.solve(hull, ShipMassFrame.empty(), HELM);
        assertFalse("no mass, no authority",
                cap.authority(ControlDirection.SURGE_POSITIVE, Endurance.BURST) > 0.0D);
    }

    // ---- 1. the law, everywhere -------------------------------------------------------------------

    /** How many generated hulls the sweep solves. */
    private static final int HULLS = 300;

    /** How many commands each hull is given, each from its own wheel state. */
    private static final int COMMANDS = 12;

    /** How many physics steps each command is held: long enough to carry a wheel across its range. */
    private static final int HOLD_STEPS = 90;

    /**
     * Every hull, every wheel state, every command, every step: the command is delivered cleanly, or
     * less and said so.
     *
     * <p>Generated hulls (seeded) carry 1 to 14 motors anywhere on a 5×3×5 frame, facing any way, and
     * usually a wheel. Each command asks for one to three axes at once, at a multiple of the axis's
     * authority from {@link ShipMotionCases#demand}, and is held for {@link #HOLD_STEPS} steps from a wheel state that
     * is empty, full in either sense, short of full by LESS than one step's worth, or anywhere between —
     * the in-between is where a burst recipe's wheel runs out mid-step, which is the state an in-world
     * kick of a laden craft came from (2026-10-07) and the one an endpoint-only test never visits.</p>
     *
     * <p>Contract: this fails if the clean-axis scheme ever delivers a component nobody asked for, more
     * than was asked, the wrong sign, less without saying so, a throttle out of range or a wheel past
     * its capacity.</p>
     *
     * Pins INV-SFM-12 (a command is delivered exactly, or less and flagged saturated).
     */
    @Pins("INV-SFM-12")
    @Regions(of = "INV-SFM-12", value = {"delivered whole", "saturated", "an empty wheel", "a full wheel", "a wheel inside its last step", "two axes sharing a wheel"})
    @RedWitness(verdict = "this step's share", member = "CleanAxisScheme#burstIfItCanDeliver",
            at = "if (next > live[i][1] || next < live[i][0])",
            replacedBy = "if (t > 0.0D ? !(live[i][1] > 0.0D) : !(live[i][0] < 0.0D))",
            fails = "was not asked for and moved anyway", on = "2026-10-17")
    @RedWitness(verdict = "on top of the other axes", member = "CleanAxisScheme#burstIfItCanDeliver",
            at = "double next = committed[i] + t;", replacedBy = "double next = t;",
            fails = "delivered the wrong way", on = "2026-10-17")
    @Test
    public void everyCommandIsDeliveredCleanlyOrLessAndSaidSo() {
        Random rng = new Random(0x5EED609L);
        ControlScheme scheme = ControlScheme.cleanAxes();
        int steps = 0;
        int saturatedSteps = 0;
        int sliverCalls = 0;
        int sharedWheelCalls = 0;
        int emptyWheelCalls = 0;
        int fullWheelCalls = 0;
        int wheelSteps = 0;
        for (int h = 0; h < HULLS; h++) {
            ShipMotionCases.Hull hull = ShipMotionCases.randomHull(rng, "generated hull #" + h);
            ShipCapability cap = ShipCapability.solve(hull.actuators, hull.mass, ShipMotionCases.HELM);
            for (int k = 0; k < COMMANDS; k++) {
                MomentumStore momentum = new MomentumStore();
                ShipMotionCases.randomWheelState(rng, cap, momentum);
                Vector3d lin = new Vector3d();
                Vector3d ang = new Vector3d();
                String asked = ShipMotionCases.randomCommand(rng, cap, lin, ang);
                int axesAsked = asked.split(" ").length;
                for (int s = 0; s < HOLD_STEPS; s++) {
                    String before = CleanCommandLaw.wheels(cap, momentum);
                    boolean inLastStep = ShipMotionCases.aWheelIsInsideItsLastStep(cap, momentum);
                    if (ShipMotionCases.aWheelIsEmpty(cap, momentum)) {
                        emptyWheelCalls++;
                    }
                    if (ShipMotionCases.aWheelIsFull(cap, momentum)) {
                        fullWheelCalls++;
                    }
                    ActuatorCommand c = scheme.allocateUnmeteredCruiseAsSolved(cap, lin, ang, momentum, ShipMotionCases.DT);
                    try {
                        CleanCommandLaw.requireHonest(hull.name + ", command " + k + " (" + asked + "), step " + s,
                                hull, cap, lin, ang, c, momentum);
                    } catch (AssertionError broken) {
                        throw new AssertionError(broken.getMessage() + " | saturated " + c.isSaturated()
                                + " | wheels before the step: " + before + " | after: " + CleanCommandLaw.wheels(cap, momentum)
                                + " | wheel throttles: " + CleanCommandLaw.wheelThrottles(cap, c), broken);
                    }
                    steps++;
                    if (c.isSaturated()) {
                        saturatedSteps++;
                    }
                    if (CleanCommandLaw.usesAWheel(cap, c)) {
                        wheelSteps++;
                        if (inLastStep) {
                            sliverCalls++;
                        }
                        if (axesAsked > 1) {
                            sharedWheelCalls++;
                        }
                    }
                }
            }
        }
        System.out.println("[kernel] steps " + steps + ", saturated " + saturatedSteps
                + ", using a wheel " + wheelSteps + ", of them inside a wheel's last step " + sliverCalls
                + ", with more than one axis asked " + sharedWheelCalls + ", from an empty wheel "
                + emptyWheelCalls + ", from a full wheel " + fullWheelCalls);
        // The law above holds trivially on a sweep that never saturated, never used a wheel, never
        // drew on a wheel inside its last step, or never had two axes sharing one — counted from the
        // state the scheme was called in, not from what the generator meant to draw.
        requireArranged("the sweep must visit the states the law is about — saturated " + saturatedSteps
                        + " of " + steps + ", wheel calls " + wheelSteps + ", of them inside a wheel's last step "
                        + sliverCalls + " (at least " + MIN_REGION_CALLS + "), sharing a wheel between axes "
                        + sharedWheelCalls + " (at least " + MIN_REGION_CALLS + "), from an empty wheel "
                        + emptyWheelCalls + ", from a full wheel " + fullWheelCalls + " (each at least "
                        + MIN_REGION_CALLS + ")",
                saturatedSteps > 0 && saturatedSteps < steps && sliverCalls >= MIN_REGION_CALLS
                        && sharedWheelCalls >= MIN_REGION_CALLS && emptyWheelCalls >= MIN_REGION_CALLS
                        && fullWheelCalls >= MIN_REGION_CALLS);
    }

    /**
     * The fewest calls the sweep must make in each of its counted regions — a wheel drawn on inside its
     * last step, a wheel shared by several asked axes, an empty wheel, a full wheel. One per hull on
     * average: about 70% of hulls carry a wheel, each gets {@value #COMMANDS} commands, and each wheel
     * axis starts inside its last step with probability 1/3, empty with 1/6 and full with 1/3
     * ({@link ShipMotionCases#randomWheelState}), so starts alone are expected near
     * 300 × 0.7 × 12 × (1 − (2/3)³) ≈ 1 770 for the last step and the full wheel and
     * 300 × 0.7 × 12 × (1 − (5/6)³) ≈ 1 060 for the empty one; a floor of {@value #HULLS} is under a third
     * of the smallest.
     */
    private static final int MIN_REGION_CALLS = HULLS;

    // ---- 1b. the liveness twin ---------------------------------------------------------------------

    /** EXPERIMENT: commands per translation direction in the liveness sweep, each from its own wheel state. */
    private static final int LIVENESS_COMMANDS = 40;

    /** EXPERIMENT: steps each liveness command is held. */
    private static final int LIVENESS_HOLD_STEPS = 30;

    /**
     * What the hull can hold is delivered — exactly, and without a saturation flag — from any wheel
     * state: the liveness twin of {@link #everyCommandIsDeliveredCleanlyOrLessAndSaidSo}, without which a
     * scheme that answers "nothing, saturated" to everything would satisfy the law.
     *
     * <p>The judge of "can hold" is NOT the scheme's own figure: it is the symmetric hull's geometry
     * ({@link ShipMotionCases#symmetricAuthority}) — every block mirrored about the deck's centre, so each translation
     * is pushed by exactly the motors facing that way, through the centre of mass, with nothing to null.
     * Commands along one translation axis at a quarter, half and all (less the solve's residual) of that
     * figure, from wheel states drawn as in the sweep, held {@value #LIVENESS_HOLD_STEPS} steps.</p>
     *
     * <p>Contract: ship-flight-model INV-SFM-12, its "delivered exactly" half — this fails if the
     * scheme delivers less than a feasible command, or flags a feasible command saturated.</p>
     *
     * Pins INV-SFM-12 (a command the hull can hold is delivered exactly from any wheel state).
     */
    @Pins("INV-SFM-12")
    @RedWitness(member = "CleanAxisScheme#allocate", at = "if (!(recipe.authority > 0.0D))", replacedBy = "if (Boolean.TRUE)",
            fails = "a command the hull can hold was flagged saturated", on = "2026-10-19")
    @Test
    public void whatTheHullCanHoldIsDeliveredExactlyFromAnyWheelState() {
        ShipMotionCases.Hull hull = ShipMotionCases.symmetricHull();
        ShipCapability cap = ShipCapability.solve(hull.actuators, hull.mass, ShipMotionCases.HELM);
        ControlScheme scheme = ControlScheme.cleanAxes();
        Random rng = new Random(0x11FE609L);
        double mass = cap.mass().getTotalMass();
        double[] fractions = {0.25D, 0.5D, 1.0D - CleanCommandLaw.RESIDUAL};
        int exact = 0;
        for (ControlDirection d : ControlDirection.values()) {
            if (d.axis().isRotation()) {
                continue;
            }
            double newtons = ShipMotionCases.symmetricAuthority(d);
            for (int k = 0; k < LIVENESS_COMMANDS; k++) {
                MomentumStore momentum = new MomentumStore();
                ShipMotionCases.randomWheelState(rng, cap, momentum);
                double fraction = fractions[k % fractions.length];
                Vector3d lin = new Vector3d(ShipMotionCases.HELM.axis(d.axis()))
                        .mul((d.isPositive() ? 1.0D : -1.0D) * fraction * newtons / mass);
                Vector3d ang = new Vector3d();
                for (int s = 0; s < LIVENESS_HOLD_STEPS; s++) {
                    ActuatorCommand c = scheme.allocateUnmeteredCruiseAsSolved(cap, lin, ang, momentum, ShipMotionCases.DT);
                    String where = hull.name + ", " + d + " at " + fraction + " of the geometric "
                            + newtons + " N, command " + k + ", step " + s;
                    CleanCommandLaw.requireHonest(where, hull, cap, lin, ang, c, momentum);
                    assertTrue(where + ": a command the hull can hold was flagged saturated — force "
                            + c.force(), !c.isSaturated());
                    exact++;
                }
            }
        }
        requireArranged("the liveness sweep must have delivered something: " + exact, exact > 0);
    }

    // ---- 2. a burst, in time ----------------------------------------------------------------------

    /**
     * A burst lasts what the readout says, then the sustained figure holds; and a wheel left idle is
     * bought back by the thrusters, after which the burst is there again.
     *
     * <p>The hull: a centred and an off-centre forward motor, whose moment a small yaw couple can null
     * only in part — so the sustained surge is a fraction of the two motors and the burst is both,
     * the wheel nulling the rest. Surge is asked past the burst figure and held; then nothing is asked
     * until the wheel is empty; then surge is asked again.</p>
     *
     * <p>Contract: this fails if the scheme stops delivering the burst for the seconds the readout
     * promises, delivers less than the sustained figure once it is spent, fails to give an idle wheel
     * back, or does not offer the burst again once it has.</p>
     *
     * <p>Pins STAT-15 (authority is twelve signed directions, each SUSTAINED or BURST: a burst lasts
     * the seconds the readout promises, then the sustained figure holds).</p>
     */
    @Pins("STAT-15")
    @RedWitness(verdict = "the readout's seconds", member = "ShipCapability#solveOne(List,ShipMassFrame,ControlFrame,ControlDirection,boolean,boolean)",
            at = "seconds = Math.min(seconds, act.momentumCapacity() / rate);",
            replacedBy = "seconds = Math.min(seconds, 2.0D * act.momentumCapacity() / rate);",
            fails = "the burst lasts the seconds the capability reports for it", on = "2026-12-21")
    @RedWitness(member = "CleanAxisScheme#burstIfItCanDeliver", at = "if (next > live[i][1] || next < live[i][0])",
            replacedBy = "if (t > 0.0D ? !(live[i][1] > 0.0D) : !(live[i][0] < 0.0D))",
            fails = "YAW was not asked for and moved anyway", on = "2026-10-17")
    @Test
    public void aBurstLastsItsReadoutSecondsThenTheSustainedFigureHoldsAndAnIdleWheelBuysItBack() {
        ShipMotionCases.Hull hull = ShipMotionCases.burstHull();
        ShipCapability cap = ShipCapability.solve(hull.actuators, hull.mass, ShipMotionCases.HELM);
        ControlScheme scheme = ControlScheme.cleanAxes();
        MomentumStore momentum = new MomentumStore();
        double mass = cap.mass().getTotalMass();
        double sustained = cap.authority(ControlDirection.SURGE_POSITIVE, Endurance.SUSTAINED);
        double burst = cap.authority(ControlDirection.SURGE_POSITIVE, Endurance.BURST);
        double seconds = cap.burstSeconds(ControlDirection.SURGE_POSITIVE);
        requireArranged("the hull must hold a burst above its sustained surge for a finite time — "
                        + "sustained " + sustained + " N, burst " + burst + " N, " + seconds + " s",
                sustained > 0.0D && burst > sustained * 1.01D && seconds > 10.0D * ShipMotionCases.DT
                        && !Double.isInfinite(seconds));
        double tol = CleanCommandLaw.RESIDUAL * CleanCommandLaw.forceScale(cap);
        Vector3d surge = new Vector3d(ShipMotionCases.HELM.axis(ControlAxis.SURGE)).mul(1.5D * burst / mass);
        Vector3d none = new Vector3d();

        // The FIRST unbroken run of burst steps: once spent, a wheel the couple partly buys back may
        // lend a later step again, which is the scheme working and not the burst lasting longer.
        int burstSteps = 0;
        boolean running = true;
        int phase1 = (int) Math.ceil(seconds / ShipMotionCases.DT) + 60;
        for (int s = 0; s < phase1; s++) {
            ActuatorCommand c = scheme.allocateUnmeteredCruiseAsSolved(cap, surge, none, momentum, ShipMotionCases.DT);
            CleanCommandLaw.requireHonest(hull.name + ", the first burst, step " + s, hull, cap, surge, none, c, momentum);
            double got = c.force().dot(ShipMotionCases.HELM.axis(ControlAxis.SURGE));
            assertTrue("step " + s + ": an over-demand never gets less than the sustained figure "
                    + sustained + " N, got " + got, got >= sustained - tol);
            if (running && Math.abs(got - burst) <= tol) {
                burstSteps++;
            } else {
                running = false;
            }
        }
        assertEquals("the burst lasts the seconds the capability reports for it (" + seconds + " s): "
                + burstSteps + " steps of " + ShipMotionCases.DT + " s", seconds, burstSteps * ShipMotionCases.DT, ShipMotionCases.DT);

        int phase2 = (int) Math.ceil(30.0D / ShipMotionCases.DT);
        double held = CleanCommandLaw.wheelMomentum(cap, momentum);
        requireArranged("the burst must have left the wheel holding momentum: " + held, held > 0.0D);
        for (int s = 0; s < phase2 && held > 0.0D; s++) {
            ActuatorCommand c = scheme.allocateUnmeteredCruiseAsSolved(cap, none, none, momentum, ShipMotionCases.DT);
            CleanCommandLaw.requireHonest(hull.name + ", the idle wheel, step " + s, hull, cap, none, none, c, momentum);
            double now = CleanCommandLaw.wheelMomentum(cap, momentum);
            assertTrue("step " + s + ": an idle wheel is only ever given back: " + held + " -> " + now,
                    now <= held);
            held = now;
        }
        assertEquals("an idle wheel is given back completely within 30 s", 0.0D, held, 0.0D);

        ActuatorCommand again = scheme.allocateUnmeteredCruiseAsSolved(cap, surge, none, momentum, ShipMotionCases.DT);
        CleanCommandLaw.requireHonest(hull.name + ", the second burst", hull, cap, surge, none, again, momentum);
        assertEquals("with the wheel bought back the burst is there again", burst,
                again.force().dot(ShipMotionCases.HELM.axis(ControlAxis.SURGE)), tol);
    }

    // ---- 5. hulls that cannot ---------------------------------------------------------------------

    /**
     * A hull with nothing that pushes delivers nothing and says so; a hull whose only device is a wheel
     * turns for its wheel's seconds and never pushes; and a full wheel still turns the other way.
     *
     * <p>Contract: this fails if a hull without the means is credited with motion, a wheel produces a
     * force, or a wheel full in one sense is refused the sense that unwinds it.</p>
     */
    @Test
    public void aHullWithoutTheMeansDeliversNothingAndSaysSo() {
        ControlScheme scheme = ControlScheme.cleanAxes();

        ShipMotionCases.Hull bare = ShipMotionCases.bareHull();
        ShipCapability bareCap = ShipCapability.solve(bare.actuators, bare.mass, ShipMotionCases.HELM);
        for (ControlDirection d : ControlDirection.values()) {
            Vector3d lin = new Vector3d();
            Vector3d ang = new Vector3d();
            (d.axis().isRotation() ? ang : lin).set(ShipMotionCases.HELM.axis(d.axis())).mul(d.isPositive() ? 1.0D : -1.0D);
            ActuatorCommand c = scheme.allocateUnmeteredCruiseAsSolved(bareCap, lin, ang, new MomentumStore(), ShipMotionCases.DT);
            assertEquals(bare.name + ": " + d + " pushes nothing", 0.0D, c.force().length(), 0.0D);
            assertEquals(bare.name + ": " + d + " turns nothing", 0.0D, c.torque().length(), 0.0D);
            assertTrue(bare.name + ": " + d + " says it delivered less", c.isSaturated());
        }

        ShipMotionCases.Hull wheel = ShipMotionCases.wheelOnlyHull();
        ShipCapability wheelCap = ShipCapability.solve(wheel.actuators, wheel.mass, ShipMotionCases.HELM);
        ShipReadout readout = ShipFlightModel.solve(1L, wheel.mass, wheel.actuators, wheel.actuators, ShipMotionCases.HELM)
                .readout(ShipMotionCases.G);
        for (ControlDirection d : ControlDirection.values()) {
            if (d.axis().isRotation()) {
                assertEquals(wheel.name + ": " + d + " is a burst only", ShipReadout.Warning.BURST_ONLY,
                        readout.warningFor(ShipReadout.View.LIVE, d));
                assertTrue(wheel.name + ": " + d + " lasts a finite time",
                        !Double.isInfinite(wheelCap.burstSeconds(d)));
            } else {
                assertEquals(wheel.name + ": " + d + " has no authority", ShipReadout.Warning.NO_AUTHORITY,
                        readout.warningFor(ShipReadout.View.LIVE, d));
            }
        }

        // A wheel full in one sense: the other sense still delivers, and the full one delivers nothing.
        for (ControlAxis axis : ControlAxis.values()) {
            if (!axis.isRotation()) {
                continue;
            }
            double delivered = 0.0D;
            for (boolean positive : new boolean[]{true, false}) {
                MomentumStore full = new MomentumStore();
                for (Actuator a : wheelCap.actuators()) {
                    full.restore(a.id(), a.momentumCapacity());
                }
                Vector3d ang = new Vector3d(ShipMotionCases.HELM.axis(axis)).mul(positive ? 1.0D : -1.0D)
                        .mul(wheelCap.authority(ControlDirection.of(axis, positive), Endurance.BURST));
                Vector3d lin = new Vector3d();
                ActuatorCommand c = scheme.allocateUnmeteredCruiseAsSolved(wheelCap, lin, ang, full, ShipMotionCases.DT);
                CleanCommandLaw.requireHonest(wheel.name + ", " + axis + (positive ? "+" : "-") + " from a full wheel",
                        wheel, wheelCap, lin, ang, c, full);
                delivered = Math.max(delivered, c.torque().length());
            }
            assertTrue(wheel.name + ": a wheel full in one sense still turns " + axis + " the other way",
                    delivered > 0.0D);
        }
    }

    /**
     * Pins INV-SFM-15's tested half: a command, once published, cannot change under the physics thread
     * that flies it — neither through the arrays its publisher built it from and goes on holding, nor
     * through the arrays a reader is handed. Every part present, so each of the three can be reached.
     *
     * <p>Silent about the other half of the clause — the one reference and the single read in the
     * controller — which no fast test can reach.</p>
     */
    @Pins("INV-SFM-15")
    @RedWitness(verdict = "the copy in", member = "FlightCommand#copy", at = "return part.clone();", replacedBy = "return part;",
            fails = "INV-SFM-15: the velocity a step flies is the one published", on = "2026-10-17")
    @RedWitness(verdict = "the copy out", member = "FlightCommand#velocity()", at = "velocity.clone()", replacedBy = "velocity",
            fails = "INV-SFM-15: the velocity a step flies is the one published", on = "2026-10-17")
    @Test
    public void aPublishedCommandCannotChangeUnderItsReader() {
        double[] velocity = {1.0D, -2.0D, 3.0D};
        double[] rate = {0.25D, 0.0D, -0.5D};
        double[] attitude = {0.5D, 0.5D, -0.5D, 0.5D};
        FlightCommand published = FlightCommand.of(velocity, rate, attitude);

        velocity[0] = 99.0D;
        rate[1] = 99.0D;
        attitude[3] = 99.0D;
        published.velocity()[1] = 77.0D;
        published.angularVelocity()[2] = 77.0D;
        published.attitude()[0] = 77.0D;

        assertArrayEquals("INV-SFM-15: the velocity a step flies is the one published",
                new double[]{1.0D, -2.0D, 3.0D}, published.velocity(), 0.0D);
        assertArrayEquals("INV-SFM-15: the angular velocity a step flies is the one published",
                new double[]{0.25D, 0.0D, -0.5D}, published.angularVelocity(), 0.0D);
        assertArrayEquals("INV-SFM-15: the attitude a step flies is the one published",
                new double[]{0.5D, 0.5D, -0.5D, 0.5D}, published.attitude(), 0.0D);
    }

    // ── C10 ship stats: the stat-surface laws (STAT-1, STAT-7, STAT-7b) ───────────────────────────
    //
    // These methods build their hulls through production's own factories — ChemicalMotor.at,
    // ReactionWheel.at, the mass frame builder fed blocks at their cell centres as the hull walk feeds
    // them — and solve in production's helm frame (ControlFrame.HELM: forward +Z, right +X, up +Y).
    // Every expected value is computed from the declared inputs: block masses, block positions and the
    // thrust each motor is built with.

    /**
     * Relative precision a clean recipe claims for itself: the allocation's residual bound, 1e-6 of
     * the largest actuator figure (AllocationTolerances.FORCE_RESIDUAL). Adequate here: the figures
     * compared are single-step authorities, and an error of 1e-6 of a motor is far below the
     * difference any verdict below separates (a whole motor, or a factor of a hull's mass).
     */
    private static final double STAT_RESIDUAL = 1.0e-6D;

    /**
     * A 3x3x3 cube of equal blocks around block (0, 0, 0), each priced {@code blockKg}, entered at its
     * cell centre: centre of mass (0.5, 0.5, 0.5), and an inertia the same about every axis through it.
     */
    private static ShipMassFrame statCube(double blockKg) {
        ShipMassFrameBuilder b = new ShipMassFrameBuilder();
        for (int x = -1; x <= 1; x++) {
            for (int y = -1; y <= 1; y++) {
                for (int z = -1; z <= 1; z++) {
                    b.add(MassContributor.ofBlock(x + 0.5D, y + 0.5D, z + 0.5D, blockKg, Kind.STRUCTURAL));
                }
            }
        }
        return b.build();
    }

    /**
     * STAT-1: a hull's flight figures are derived from THAT hull. The same motors on a hull k times as
     * heavy accelerate it k times less, and twice the motors twice as much — the acceleration is the
     * motors' force over the declared mass, never a figure every craft shares; the same wheel turns a
     * hull of k times the inertia k times more slowly, behind the same torque.
     */
    @Pins("STAT-1")
    @RedWitness(verdict = "linear", member = "ShipReadout#acceleration", at = "return m > 0.0D ? f / m : 0.0D;",
            replacedBy = "return f;", fails = "STAT-1: surge is the motors' force over this hull's mass",
            on = "2026-10-21")
    @RedWitness(verdict = "angular", member = "ShipCapability#solveOne(List,ShipMassFrame,ControlFrame,ControlDirection,boolean,boolean)",
            at = "Vector3d t = mass.getInertia().transform(new Vector3d(axis));", replacedBy = "Vector3d t = new Vector3d(axis);",
            fails = "STAT-1: yaw on a hull of k times the inertia is k times slower", on = "2026-10-21")
    @RedWitness(verdict = "torque", member = "ShipCapability#torque",
            at = "return authority(direction, endurance) * inertiaAlong(frame.axis(direction.axis())).length();",
            replacedBy = "return authority(direction, endurance);",
            fails = "STAT-1: behind the wheel's own torque, whatever the hull", on = "2026-10-21")
    @Test
    public void aHullsFiguresAreItsOwnNeverAConstant() {
        double thrust = 490_500.0D; // input: a basic motor's rating (C10 STAT-6's thrust table)
        double blockKg = 1_000.0D;  // input: one block's price in the experiment's hull
        int blocks = 27;
        double[] scales = {0.5D, 1.0D, 2.0D, 3.0D, 7.5D};

        List<Actuator> two = new ArrayList<>();
        two.add(ChemicalMotor.at(-1, 0, -3, 0, 0, -1, thrust));
        two.add(ChemicalMotor.at(1, 0, -3, 0, 0, -1, thrust));
        List<Actuator> four = new ArrayList<>(two);
        four.add(ChemicalMotor.at(0, -1, -3, 0, 0, -1, thrust));
        four.add(ChemicalMotor.at(0, 1, -3, 0, 0, -1, thrust));
        for (double k : scales) {
            ShipMassFrame hull = statCube(k * blockKg);
            double mass = k * blockKg * blocks;
            for (List<Actuator> motors : java.util.Arrays.asList(two, four)) {
                ShipReadout readout = ShipFlightModel.solve(1L, hull, motors, motors, ControlFrame.HELM).readout(0.0D);
                double expected = motors.size() * thrust / mass;
                assertEquals("STAT-1: surge is the motors' force over this hull's mass (" + motors.size()
                                + " motors, scale " + k + ")",
                        expected, readout.acceleration(ShipReadout.View.LIVE, ControlDirection.SURGE_POSITIVE,
                                Endurance.SUSTAINED), expected * STAT_RESIDUAL);
            }
        }

        List<Actuator> wheel = ReactionWheel.at(0, 0, 0);
        ShipReadout unit = ShipFlightModel.solve(1L, statCube(blockKg), wheel, wheel, ControlFrame.HELM).readout(0.0D);
        double unitYaw = unit.acceleration(ShipReadout.View.LIVE, ControlDirection.YAW_POSITIVE, Endurance.BURST);
        requireArranged("the wheel turns the unit hull at all", unitYaw > 0.0);
        for (double k : scales) {
            ShipReadout readout = ShipFlightModel.solve(1L, statCube(k * blockKg), wheel, wheel, ControlFrame.HELM)
                    .readout(0.0D);
            assertEquals("STAT-1: yaw on a hull of k times the inertia is k times slower (k=" + k + ")",
                    unitYaw / k, readout.acceleration(ShipReadout.View.LIVE, ControlDirection.YAW_POSITIVE,
                            Endurance.BURST), unitYaw / k * STAT_RESIDUAL);
            assertEquals("STAT-1: behind the wheel's own torque, whatever the hull (k=" + k + ")",
                    ReactionWheel.TORQUE, readout.torque(ShipReadout.View.LIVE, ControlDirection.YAW_POSITIVE,
                            Endurance.BURST), ReactionWheel.TORQUE * STAT_RESIDUAL);
        }
    }

    /**
     * STAT-7: rotation is BUILT from where the motors stand. Two motors pushing opposite ways a lever
     * {@code d} either side of the centre of mass turn the hull with exactly {@code 2·d·T} — the torque
     * of their thrust applied at their own points — and nothing else aboard grants it.
     */
    @Pins("STAT-7")
    @RedWitness(member = "Actuator#wrenchOf", at = "Vector3d torque = arm.cross(force, new Vector3d()).add(maxTorque);",
            replacedBy = "Vector3d torque = new Vector3d(maxTorque);",
            fails = "STAT-7: a couple of lever", on = "2026-10-21")
    @Test
    public void aCoupleTurnsTheHullByItsLeverArm() {
        double thrust = 490_500.0D; // input: a basic motor's rating (C10 STAT-6's thrust table)
        ShipMassFrame hull = statCube(1_000.0D);
        for (int d = 1; d <= 8; d++) {
            List<Actuator> couple = new ArrayList<>();
            // +Z thrust at +d along X and -Z thrust at -d: (d,0,0) x (0,0,T) + (-d,0,0) x (0,0,-T) = (0,-2dT,0)
            couple.add(ChemicalMotor.at(d, 0, 0, 0, 0, -1, thrust));
            couple.add(ChemicalMotor.at(-d, 0, 0, 0, 0, 1, thrust));
            ShipReadout readout = ShipFlightModel.solve(1L, hull, couple, couple, ControlFrame.HELM).readout(0.0D);
            double expected = 2.0D * d * thrust;
            assertEquals("STAT-7: a couple of lever " + d + " turns the hull about -up with 2·d·T",
                    expected, readout.torque(ShipReadout.View.LIVE, ControlDirection.YAW_NEGATIVE, Endurance.SUSTAINED),
                    expected * STAT_RESIDUAL);
        }
    }

    /** Hulls the true-centre-of-mass sweep draws: enough for each of its two regions to be met often. */
    private static final int BALANCE_CASES = 400;

    /**
     * A region is visited at least this often: a quarter of a uniform share of the two regions, so a
     * generator that stopped reaching one would show long before the region fell silent.
     */
    private static final int BALANCE_MIN_PER_REGION = BALANCE_CASES / 8;

    /**
     * STAT-7, about the TRUE centre of mass: two forward motors balance about wherever the hull's mass
     * actually is. With a row of blocks and a cargo block drawn anywhere, the centre of mass lies at a
     * distance {@code a} behind one motor's line and {@code b} before the other's; clean forward thrust
     * is then {@code T·(1 + min(a,b)/max(a,b))} while the centre lies between them, and none once it
     * lies outside — computed from the declared masses and positions, never from the frame the solver
     * was handed.
     *
     * <p>Visits: the centre between the motors, and the centre beyond either one, each counted.</p>
     */
    @Pins("STAT-7")
    @RedWitness(member = "Actuator#wrenchOf", at = "Vector3d arm = new Vector3d(position).sub(centre);",
            replacedBy = "Vector3d arm = new Vector3d(position);",
            fails = "STAT-7: clean surge balances about the true centre of mass", on = "2026-10-21")
    @Test
    public void forwardThrustBalancesAboutTheTrueCentreOfMass() {
        double thrust = 490_500.0D; // input: a basic motor's rating (C10 STAT-6's thrust table)
        Random rng = new Random(0x57A77L);
        int between = 0;
        int beyond = 0;
        for (int c = 0; c < BALANCE_CASES; c++) {
            int left = -6 + rng.nextInt(6);            // -6..-1
            int right = left + 1 + rng.nextInt(7);     // left+1..left+7
            int cargoAt = -9 + rng.nextInt(19);        // -9..9
            double cargoKg = 50.0D + rng.nextDouble() * 8_000.0D;

            ShipMassFrameBuilder b = new ShipMassFrameBuilder();
            double moment = 0.0D;
            double total = 0.0D;
            for (int x = -3; x <= 3; x++) {
                b.add(MassContributor.ofBlock(x + 0.5D, 0.5D, 0.5D, 500.0D, Kind.STRUCTURAL));
                moment += 500.0D * (x + 0.5D);
                total += 500.0D;
            }
            b.add(MassContributor.ofBlock(cargoAt + 0.5D, 0.5D, 0.5D, cargoKg, Kind.CONTENT));
            moment += cargoKg * (cargoAt + 0.5D);
            total += cargoKg;
            double centreX = moment / total;

            List<Actuator> motors = new ArrayList<>();
            motors.add(ChemicalMotor.at(left, 0, -3, 0, 0, -1, thrust));
            motors.add(ChemicalMotor.at(right, 0, -3, 0, 0, -1, thrust));
            double a = centreX - (left + 0.5D);
            double bArm = (right + 0.5D) - centreX;
            double expected;
            if (a >= 0.0D && bArm >= 0.0D) {
                between++;
                expected = thrust * (1.0D + Math.min(a, bArm) / Math.max(a, bArm));
            } else {
                beyond++;
                expected = 0.0D;
            }
            ShipReadout readout = ShipFlightModel.solve(1L, b.build(), motors, motors, ControlFrame.HELM)
                    .readout(0.0D);
            assertEquals("STAT-7: clean surge balances about the true centre of mass (case " + c + ": motors at "
                            + left + " and " + right + ", cargo " + cargoKg + " kg at " + cargoAt
                            + ", centre x " + centreX + ")",
                    expected, readout.authority(ShipReadout.View.LIVE, ControlDirection.SURGE_POSITIVE,
                            Endurance.SUSTAINED), thrust * STAT_RESIDUAL);
        }
        requireArranged("arrival: the centre fell between the motors " + between + " times, at least "
                + BALANCE_MIN_PER_REGION, between >= BALANCE_MIN_PER_REGION);
        requireArranged("arrival: the centre fell beyond a motor " + beyond + " times, at least "
                + BALANCE_MIN_PER_REGION, beyond >= BALANCE_MIN_PER_REGION);
    }

    /**
     * STAT-7b: a command is a share of the SIGNED axis's own authority. On a hull with two motors aft
     * and one forward, a forward command for a fraction f of what pushing forward can give is
     * delivered as {@code f·2T}, and a backward one as {@code f·T} — each sign's share of its own
     * figure, and a share the hull holds is not reported as less.
     *
     * <p>Fractions stop short of one by more than the residual, so a figure divided and multiplied back
     * cannot land an ulp past the authority and read as saturated. That the command acts on no axis it
     * does not name is INV-SFM-12's law, pinned beside it.</p>
     */
    @Pins("STAT-7b")
    @RedWitness(verdict = "share", member = "CleanAxisScheme#allocate",
            at = "ControlDirection direction = ControlDirection.of(axis, want > 0.0D);",
            replacedBy = "ControlDirection direction = ControlDirection.of(axis, Boolean.TRUE);",
            fails = "STAT-7b: a backward command is its share of the backward authority", on = "2026-10-21")
    @RedWitness(verdict = "not saturated", member = "CleanAxisScheme#allocate", at = "if (fraction > 1.0D)",
            replacedBy = "if (Boolean.TRUE)", fails = "STAT-7b: a share the hull holds is not flagged saturated",
            on = "2026-10-21")
    @Test
    public void eachSignDeliversItsShareOfItsOwnAuthority() {
        double thrust = 490_500.0D; // input: a basic motor's rating (C10 STAT-6's thrust table)
        double mass = 27 * 1_000.0D;
        List<Actuator> hull = new ArrayList<>();
        hull.add(ChemicalMotor.at(-1, 0, -3, 0, 0, -1, thrust));
        hull.add(ChemicalMotor.at(1, 0, -3, 0, 0, -1, thrust));
        hull.add(ChemicalMotor.at(0, 0, 3, 0, 0, 1, thrust));
        ShipCapability live = ShipFlightModel.solve(1L, statCube(1_000.0D), hull, hull, ControlFrame.HELM).live();
        Vector3d forward = new Vector3d(ControlFrame.HELM.axis(ControlAxis.SURGE));
        double[] fractions = {0.01D, 0.25D, 0.5D, 0.75D, 0.999D};
        double dt = 0.05D; // input: one game tick's hold; no stored-momentum device aboard depends on it

        for (double f : fractions) {
            for (int sign : new int[] {1, -1}) {
                double authority = sign > 0 ? 2.0D * thrust : thrust;
                double force = sign * f * authority;
                ActuatorCommand command = ControlScheme.cleanAxes().allocateUnmeteredCruiseAsSolved(live,
                        new Vector3d(forward).mul(force / mass), new Vector3d(), new MomentumStore(), dt);
                String what = (sign > 0 ? "a forward" : "a backward") + " command is its share of the "
                        + (sign > 0 ? "forward" : "backward") + " authority (f=" + f + ")";
                assertFalse("STAT-7b: a share the hull holds is not flagged saturated (f=" + f + ", sign "
                        + sign + ")", command.isSaturated());
                assertEquals("STAT-7b: " + what, force, command.force().dot(forward), thrust * STAT_RESIDUAL);
            }
        }
    }

    /**
     * INV-SFM-19: a held throttle asks for the hull's own sustained authority in each held signed
     * direction, scaled by the deflection, and nothing on an axis not held; it reads no velocity, so no
     * speed can enter it. Swept over 300 generated hulls, the symmetric hull, the wheel-only hull and the
     * bare hull, each under every combination of the deflections below on the three axes. The expected
     * acceleration is computed from the clause alone, off the hull's live readout — the figures the
     * clause names — and the helm frame the readout's directions are laid out in.
     *
     * <p>Regions, counted at the call: {@code nothing held} (all three deflections zero), {@code one axis
     * held}, {@code three axes held}, {@code a held direction with no sustained authority} (its readout
     * figure is zero: the wheel-only and bare hulls, and many generated ones), {@code past full
     * deflection} (a deflection outside [-1, 1], which is full). Liveness: the count of calls that asked
     * for a non-zero acceleration has a minimum.</p>
     */
    @Test
    @Pins("INV-SFM-19")
    @RedWitness(member = "ShipThrust#add", at = "ControlDirection.of(axis, held > 0.0D)",
            replacedBy = "ControlDirection.of(axis, true)", fails = "INV-SFM-19", on = "2026-10-27")
    public void aHeldThrottleAsksForTheHullsAuthorityAndNoSpeed() {
        List<ShipMotionCases.Hull> hulls = new ArrayList<>();
        Random rng = new Random(19L);
        for (int i = 0; i < 300; i++) {
            hulls.add(ShipMotionCases.randomHull(rng, "random hull " + i));
        }
        hulls.add(ShipMotionCases.symmetricHull());
        hulls.add(ShipMotionCases.wheelOnlyHull());
        hulls.add(ShipMotionCases.bareHull());
        double[] deflections = {0.0D, 1.0D, -1.0D, 0.35D, -0.6D, 1.7D, -2.0D};
        ControlAxis[] axes = {ControlAxis.SURGE, ControlAxis.SWAY, ControlAxis.HEAVE};
        int nothingHeld = 0;
        int oneAxis = 0;
        int threeAxes = 0;
        int noAuthority = 0;
        int pastFull = 0;
        int asked = 0;
        for (ShipMotionCases.Hull hull : hulls) {
            ShipReadout readout = ShipFlightModel.solve(1L, hull.mass, hull.actuators, hull.actuators,
                    ShipMotionCases.HELM).readout(ShipMotionCases.G);
            for (double f : deflections) {
                for (double r : deflections) {
                    for (double u : deflections) {
                        double[] throttle = {f, r, u};
                        Vector3d expected = new Vector3d();
                        int held = 0;
                        for (int i = 0; i < 3; i++) {
                            double d = throttle[i];
                            if (d == 0.0D) {
                                continue;
                            }
                            held++;
                            if (Math.abs(d) > 1.0D) {
                                pastFull++;
                            }
                            double full = d > 0.0D ? 1.0D : -1.0D;
                            double scaled = Math.abs(d) > 1.0D ? full : d;
                            double figure = readout.acceleration(ShipReadout.View.LIVE,
                                    ControlDirection.of(axes[i], d > 0.0D), Endurance.SUSTAINED);
                            if (figure == 0.0D) {
                                noAuthority++;
                            }
                            expected.fma(scaled * figure, ShipMotionCases.HELM.axis(axes[i]));
                        }
                        if (held == 0) {
                            nothingHeld++;
                        } else if (held == 1) {
                            oneAxis++;
                        } else if (held == 3) {
                            threeAxes++;
                        }
                        Vector3d got = ShipThrust.wanted(throttle, readout, ShipMotionCases.HELM);
                        if (got.lengthSquared() > 0.0D) {
                            asked++;
                        }
                        // The liveness half, judged by the symmetric hull's geometry rather than its readout:
                        // opposed motor pairs on every axis give it sustained authority in all six translations.
                        if (hull.name.equals("symmetric hull") && held > 0) {
                            assertTrue("INV-SFM-19: a held throttle on a hull that can push every way asks for"
                                    + " something — throttle " + java.util.Arrays.toString(throttle) + ", got " + got,
                                    got.lengthSquared() > 0.0D);
                        }
                        double tolerance = 1e-12D * Math.max(1.0D, expected.length());
                        assertTrue("INV-SFM-19: a held throttle asks for the hull's sustained authority in the held"
                                        + " directions and nothing else — " + hull.name + ", throttle "
                                        + java.util.Arrays.toString(throttle) + ": expected " + expected + ", got " + got,
                                got.distance(expected) <= tolerance);
                    }
                }
            }
        }
        int perHull = deflections.length * deflections.length * deflections.length;
        requireArranged("the sweep must hold nothing once per hull: " + nothingHeld, nothingHeld >= hulls.size());
        requireArranged("the sweep must hold one axis on every hull: " + oneAxis, oneAxis >= hulls.size());
        requireArranged("the sweep must hold three axes on every hull: " + threeAxes, threeAxes >= hulls.size());
        requireArranged("the sweep must hold a direction with no sustained authority: " + noAuthority,
                noAuthority >= 2 * perHull);
        requireArranged("the sweep must deflect past full on every hull: " + pastFull, pastFull >= hulls.size());
        requireArranged("the sweep must ask for something at least on the symmetric hull's held calls: " + asked,
                asked >= perHull - 1);
    }

    /**
     * INV-SFM-17, over its whole domain: every mounting face against every set of faces the world could
     * call free (6 × 64 cases), each at a block drawn anywhere a ship can stand, both signs included. The
     * expected forces come from the clause alone — one per listed face but the mounting one, along the
     * face's own direction reversed, at the block's centre, of the rated thrust.
     *
     * <p>Regions, counted at the call: {@code no free nozzle} (nothing listed, or only the mounting face),
     * {@code every face free} (all six listed — the mounting face among them), {@code the mounting face
     * listed free} (any set that holds it). Each is visited by every mounting face, so at least 6 times.</p>
     */
    @Test
    @Pins("INV-SFM-17")
    @RedWitness(member = "OmniThruster#at", at = "nozzle == mount || ", replacedBy = "",
            fails = "INV-SFM-17: one force per free nozzle, the mounting face never", on = "2026-10-26")
    @Regions(of = "INV-SFM-17", value = {"no free nozzle", "every face free", "the mounting face listed free"})
    public void anOmniThrusterPushesAwayFromEachFreeNozzleOnly() {
        EnumFacing[] faces = EnumFacing.VALUES;
        Random draw = new Random(17L);
        int noneFree = 0;
        int allFree = 0;
        int mountListed = 0;
        for (EnumFacing mount : faces) {
            for (int mask = 0; mask < 64; mask++) {
                Set<EnumFacing> listed = EnumSet.noneOf(EnumFacing.class);
                for (EnumFacing face : faces) {
                    if ((mask & (1 << face.getIndex())) != 0) {
                        listed.add(face);
                    }
                }
                int x = draw.nextInt(60_000_001) - 30_000_000;
                int y = draw.nextInt(512) - 64;
                int z = draw.nextInt(60_000_001) - 30_000_000;
                String where = "mount " + mount + ", listed " + listed + ", block (" + x + ", " + y + ", " + z + ")";

                Set<EnumFacing> pushing = EnumSet.noneOf(EnumFacing.class);
                pushing.addAll(listed);
                pushing.remove(mount);
                if (pushing.isEmpty()) {
                    noneFree++;
                }
                if (listed.size() == faces.length) {
                    allFree++;
                }
                if (listed.contains(mount)) {
                    mountListed++;
                }

                List<Actuator> forces = OmniThruster.at(x, y, z, mount, listed);
                assertEquals("INV-SFM-17: one force per free nozzle, the mounting face never — " + where,
                        pushing.size(), forces.size());
                Set<ActuatorId> ids = new HashSet<>();
                Set<EnumFacing> seen = EnumSet.noneOf(EnumFacing.class);
                for (Actuator force : forces) {
                    assertTrue("INV-SFM-17: no two forces share an identity — " + where + ", " + force.id(),
                            ids.add(force.id()));
                    assertEquals("INV-SFM-17: a nozzle only pushes — " + where, 0.0D, force.minThrottle(), 0.0D);
                    Vector3dc at = force.position();
                    assertEquals("INV-SFM-17: applied at the block's centre (x) — " + where, x + 0.5D, at.x(), 0.0D);
                    assertEquals("INV-SFM-17: applied at the block's centre (y) — " + where, y + 0.5D, at.y(), 0.0D);
                    assertEquals("INV-SFM-17: applied at the block's centre (z) — " + where, z + 0.5D, at.z(), 0.0D);
                    Vector3dc push = force.maxForce();
                    EnumFacing nozzle = null;
                    for (EnumFacing face : pushing) {
                        Vec3i d = face.getDirectionVec();
                        if (push.x() == -d.getX() * OmniThruster.THRUST_PER_NOZZLE_N
                                && push.y() == -d.getY() * OmniThruster.THRUST_PER_NOZZLE_N
                                && push.z() == -d.getZ() * OmniThruster.THRUST_PER_NOZZLE_N) {
                            nozzle = face;
                        }
                    }
                    assertNotNull("INV-SFM-17: every force is a free nozzle's rated push away from it — " + where
                            + ", got " + push, nozzle);
                    assertTrue("INV-SFM-17: one force per nozzle — " + where + ", " + nozzle + " twice",
                            seen.add(nozzle));
                }
            }
        }
        requireArranged("the sweep must visit a thruster with no free nozzle from every mount: " + noneFree,
                noneFree >= faces.length);
        requireArranged("the sweep must visit every face free from every mount: " + allFree,
                allFree >= faces.length);
        requireArranged("the sweep must list the mounting face free from every mount: " + mountListed,
                mountListed >= faces.length);
    }

    /**
     * INV-SFM-21: a round the flight computer runs on a period is phased by the ship's own identity,
     * never by the shared clock. The mass round and the load round ask the one question
     * ({@code FlightComputerCadence#identityRoundDue}), so the law is pinned where both can see it:
     * over one period every ship fires exactly once, on the tick its own seed names; two ships share
     * a tick only when their seeds are congruent modulo the period; and a ship's consecutive rounds
     * are one period apart, never jittered. A shared-clock phase would stack a fleet's hull walks
     * onto the one tick it picks and leave the rest of the period idle.
     *
     * <p>The period is the mass round's; the law holds for any period, and a period of one is the
     * degenerate region where every tick is the round's tick.</p>
     */
    @Pins("INV-SFM-21")
    @Regions(of = "INV-SFM-21", value = {"a seed congruent to 0", "a seed congruent to 1",
            "a seed congruent to period - 1", "a negative seed", "period 1", "the mass round's period"})
    @RedWitness(verdict = "phase", member = "FlightComputerCadence#identityRoundDue",
            at = "long phase = Math.floorMod(seed, periodTicks);",
            replacedBy = "long phase = 0L;",
            fails = "the fire lands on the tick where (now + seed) % period == 0",
            on = "2026-12-14")
    @Test
    public void aShipsRoundFiresOnItsOwnPhaseNotTheSharedClock() {
        final int massRound = 100; // the period MECH-SFM-02's round runs on; the law holds for any period

        for (long seed : new long[] {0L, 1L, 99L, 7L, -13L}) {
            int fires = 0;
            long firedAt = -1L;
            for (long now = 0L; now < massRound; now++) {
                if (FlightComputerCadence.identityRoundDue(now, seed, massRound)) {
                    fires++;
                    firedAt = now;
                }
            }
            assertEquals("INV-SFM-21: one fire per ship per period, seed " + seed, 1, fires);
            assertEquals("INV-SFM-21: the fire lands on the tick where (now + seed) % period == 0, seed " + seed,
                    Math.floorMod(-seed, massRound), firedAt);
        }

        boolean everWithNext = false;
        boolean everWithCongruent = false;
        for (long now = 0L; now < massRound; now++) {
            boolean five = FlightComputerCadence.identityRoundDue(now, 5L, massRound);
            if (five && FlightComputerCadence.identityRoundDue(now, 6L, massRound)) {
                everWithNext = true;
            }
            if (five && FlightComputerCadence.identityRoundDue(now, 105L, massRound)) {
                everWithCongruent = true;
            }
        }
        assertFalse("INV-SFM-21: seeds 5 and 6 are not congruent and never share a tick", everWithNext);
        assertTrue("INV-SFM-21: seeds 5 and 105 are congruent and do share their tick", everWithCongruent);

        long previous = Long.MIN_VALUE; // no round seen yet
        int rounds = 0;
        for (long now = 0L; now < 5L * massRound; now++) {
            if (!FlightComputerCadence.identityRoundDue(now, 42L, massRound)) {
                continue;
            }
            if (previous != Long.MIN_VALUE) {
                assertEquals("INV-SFM-21: consecutive rounds one period apart, never jittered",
                        (long) massRound, now - previous);
            }
            previous = now;
            rounds++;
        }
        assertEquals("INV-SFM-21: five periods hold five rounds", 5, rounds);

        for (long seed : new long[] {0L, 1L, -1L}) {
            for (long now = 0L; now < 3L; now++) {
                assertTrue("INV-SFM-21: period 1 fires every tick, whatever the seed",
                        FlightComputerCadence.identityRoundDue(now, seed, 1));
            }
        }
    }
}
