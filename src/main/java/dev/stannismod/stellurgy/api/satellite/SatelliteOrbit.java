package dev.stannismod.stellurgy.api.satellite;

import dev.stannismod.stellurgy.environment.BodyRotation;
import dev.stannismod.stellurgy.environment.Trajectory;
import dev.stannismod.stellurgy.util.AstronomicalBodyHelper;
import net.minecraft.nbt.NBTTagCompound;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * A satellite's circular orbit about its body: radius, inclination, the longitude of the ascending node,
 * the argument of latitude at the epoch, and the tick it was put there. Only these are held; where the
 * satellite is along the orbit — its phase
 * — is computed from them and the clock, so nothing ticks.
 *
 * <p>Positions are in the body-centred frame whose axes do not turn with the body, z along the spin
 * axis — the frame the environment is asked in.</p>
 */
public final class SatelliteOrbit implements Trajectory {

    /** Earth's standard gravitational parameter, m³/s² (IERS conventions). A body's is this times its mass in Earth masses. */
    public static final double EARTH_MU_M3_S2 = 3.986_004_418e14d;

    /**
     * Below this sine an inclination counts as equatorial: exactly 0 or 180 as a typed integer degree
     * converts, or within double rounding of them. The nearest a typed degree gets to zero without
     * being it is sin(1°) ≈ 0.0175, five orders above this.
     */
    private static final double EQUATORIAL_SIN = 1.0e-9d;
    /**
     * How far past 1 the ratio |z|/sin i may sit for float noise before the position counts as outside
     * the plane. A typed degree of inclination quantizes the admissible latitude in sines by 0.008 at
     * the least, so anything past this tolerance is a real violation.
     */
    private static final double ADMISSIBLE_NOISE = 1.0e-9d;

    private final double radiusM;
    private final double inclinationRad;
    private final double nodeRad;
    private final double muM3S2;
    private final long epochTick;
    private final double epochPhaseRad;

    private SatelliteOrbit(double radiusM, double inclinationRad, double nodeRad, double muM3S2,
                           long epochTick, double epochPhaseRad) {
        if (!(radiusM > 0d) || !(muM3S2 > 0d)) {
            throw new IllegalArgumentException("an orbit needs a positive radius and body: r=" + radiusM + " mu=" + muM3S2);
        }
        this.radiusM = radiusM;
        this.inclinationRad = inclinationRad;
        this.nodeRad = nodeRad;
        this.muM3S2 = muM3S2;
        this.epochTick = epochTick;
        this.epochPhaseRad = epochPhaseRad;
    }

    /**
     * The orbit a satellite released at {@code tick} is put on: radius {@code radiusM} from the body's
     * centre, inclined by {@code inclinationRad}, about a body of gravitational parameter {@code muM3S2}.
     * Its ascending node lies under the body's meridian 0 at that tick and the satellite starts at the
     * node: a planet-side world gives a launch pad no latitude or longitude to start above.
     */
    public static SatelliteOrbit releasedAt(double radiusM, double inclinationRad, double muM3S2,
                                            BodyRotation rotation, long tick) {
        return new SatelliteOrbit(radiusM, inclinationRad, rotation.angleAt(tick), muM3S2, tick, 0d);
    }

    /**
     * The orbit a satellite released THROUGH a position is put on: the plane inclined by
     * {@code inclinationRad} that contains {@code positionM} — metres from the body's centre, z along
     * the spin axis — with the satellite starting AT that position. The node is computed to put the
     * plane through the position; the ascending branch is taken (the satellite crosses the equator
     * northbound at the node, so at release it sits on the rising half when the position allows both),
     * and is not a choice the caller makes.
     *
     * <p>The inclination must be one the position's latitude admits — in {@code [|φ|, 180°−|φ|]}, the
     * plane's normal making that angle with the spin axis — or the factory refuses: an inclination
     * the plane cannot hold is not representable in these elements. An equatorial inclination
     * (exactly 0 or 180) keeps {@link #releasedAt}'s node rule — under the body's meridian 0 at the
     * release tick — and puts the phase at the position's longitude from it, so the two factories
     * agree on the equator.</p>
     *
     * @throws IllegalArgumentException when the inclination is outside {@code [0, 180°]} or the
     *                                  position's latitude is outside what it admits
     */
    public static SatelliteOrbit releasedThrough(Vector3dc positionM, double inclinationRad, double muM3S2,
                                                 BodyRotation rotation, long tick) {
        if (!(inclinationRad >= 0d) || !(inclinationRad <= Math.PI)) {
            throw new IllegalArgumentException("an inclination of " + Math.toDegrees(inclinationRad)
                    + "° is outside the 0–180° a plane can be inclined by");
        }
        double radiusM = positionM.length();
        double sinI = Math.sin(inclinationRad);
        double cosI = Math.cos(inclinationRad);
        double px = positionM.x() / radiusM;
        double py = positionM.y() / radiusM;
        double pz = positionM.z() / radiusM;
        if (sinI < EQUATORIAL_SIN) {
            // The plane IS the equator, so the node is every direction in it: keep releasedAt's rule
            // (under the body's meridian 0 at the release tick) and carry the position's longitude in
            // the phase. A retrograde equatorial plane (i = 180°) runs its phase backwards, so the
            // position's angle is node − u rather than node + u.
            if (Math.abs(pz) > EQUATORIAL_SIN) {
                throw outsideAdmissible(inclinationRad, pz);
            }
            double longitude = Math.atan2(py, px);
            double node = rotation.angleAt(tick);
            double u0 = cosI >= 0d ? longitude - node : node - longitude;
            return new SatelliteOrbit(radiusM, inclinationRad, node, muM3S2, tick, u0);
        }
        // The plane's z at phase u is sin(u)·sin(i), so the position fixes sin(u0); the ascending
        // branch (cos u0 ≥ 0) picks one of the two phases with that sine. The node then follows from
        // the equatorial projection: the in-plane components are the projection turned by the node.
        double sinU = pz / sinI;
        if (Math.abs(sinU) > 1d + ADMISSIBLE_NOISE) {
            throw outsideAdmissible(inclinationRad, pz);
        }
        sinU = Math.max(-1d, Math.min(1d, sinU));
        double u0 = Math.asin(sinU);
        double node = Math.atan2(py, px) - Math.atan2(sinU * cosI, Math.cos(u0));
        return new SatelliteOrbit(radiusM, inclinationRad, node, muM3S2, tick, u0);
    }

    /**
     * The refusal for a position no plane this inclined can contain: the admissible inclinations from
     * a latitude, in words a log and a player can be shown. North is −z, the frame
     * {@code Downlink.under} measures latitude in.
     */
    private static IllegalArgumentException outsideAdmissible(double inclinationRad, double pz) {
        double latitudeDeg = Math.toDegrees(Math.asin(Math.max(-1d, Math.min(1d, -pz))));
        double absDeg = Math.abs(latitudeDeg);
        return new IllegalArgumentException("an inclination of " + Math.round(Math.toDegrees(inclinationRad))
                + "° cannot hold a release at latitude " + Math.round(latitudeDeg)
                + "°: the inclination must be between " + Math.round(absDeg)
                + "° and " + Math.round(180d - absDeg) + "°");
    }

    public double radiusM() {
        return radiusM;
    }

    public double inclinationRad() {
        return inclinationRad;
    }

    public long epochTick() {
        return epochTick;
    }

    /** Angular rate along the orbit, radians per tick. */
    private double meanMotionPerTick() {
        return Math.sqrt(muM3S2 / (radiusM * radiusM * radiusM)) * AstronomicalBodyHelper.SECONDS_PER_TICK;
    }

    /** Where along the orbit the satellite is at {@code tick}: the angle from the ascending node, in {@code [0, 2π)}. */
    public double phaseAt(long tick) {
        double turns = (epochPhaseRad + meanMotionPerTick() * (tick - epochTick)) / (2d * Math.PI);
        return 2d * Math.PI * (turns - Math.floor(turns));
    }

    @Override
    public Vector3dc positionAt(long tick) {
        double u = phaseAt(tick);
        double cosU = Math.cos(u);
        double sinU = Math.sin(u);
        double cosO = Math.cos(nodeRad);
        double sinO = Math.sin(nodeRad);
        double cosI = Math.cos(inclinationRad);
        return new Vector3d(cosO * cosU - sinO * sinU * cosI,
                sinO * cosU + cosO * sinU * cosI,
                sinU * Math.sin(inclinationRad)).mul(radiusM);
    }

    @Override
    public long periodTicks() {
        return periodTicksOf(radiusM, muM3S2);
    }

    /** The period of a circular orbit of {@code radiusM} about a body of {@code muM3S2}, in ticks. */
    public static long periodTicksOf(double radiusM, double muM3S2) {
        double meanMotion = Math.sqrt(muM3S2 / (radiusM * radiusM * radiusM)) * AstronomicalBodyHelper.SECONDS_PER_TICK;
        return Math.max(1L, Math.round(2d * Math.PI / meanMotion));
    }

    /**
     * Where the satellite stands in its body's cell, metres from the body's centre in the same frame: its
     * place on the orbit at release. The cell's frame flies the orbit, so this does not move with the phase.
     */
    public Vector3dc standingOffset() {
        return positionAt(epochTick);
    }

    public void writeToNBT(NBTTagCompound nbt) {
        nbt.setDouble("radius", radiusM);
        nbt.setDouble("inclination", inclinationRad);
        nbt.setDouble("node", nodeRad);
        nbt.setDouble("mu", muM3S2);
        nbt.setLong("epoch", epochTick);
        // Omitted at zero: every orbit the node-start factory writes (the rocket's release path) has
        // no phase of its own, and its saves stay byte-identical.
        if (epochPhaseRad != 0d) {
            nbt.setDouble("u0", epochPhaseRad);
        }
    }

    public static SatelliteOrbit readFromNBT(NBTTagCompound nbt) {
        return new SatelliteOrbit(nbt.getDouble("radius"), nbt.getDouble("inclination"), nbt.getDouble("node"),
                nbt.getDouble("mu"), nbt.getLong("epoch"), nbt.hasKey("u0") ? nbt.getDouble("u0") : 0d);
    }
}
