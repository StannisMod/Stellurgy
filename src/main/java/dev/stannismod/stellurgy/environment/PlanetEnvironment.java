package dev.stannismod.stellurgy.environment;

import dev.stannismod.stellurgy.util.AstronomicalBodyHelper;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.util.Optional;

/**
 * The environment about one body: its magnetic field, the radiation that field traps, its gravity
 * family and its magnetotail, sampled at a point and a moment, or accrued along a path.
 *
 * <p>Asked in the body-centred frame whose axes do not turn with the body, z along the spin axis. The
 * field is fixed to the body, so the body's rotation carries it round: the same point reads differently
 * an hour later. The gravity family's companions and the tail's star are read through their own laws at
 * the asked tick. A query, never a store — nothing here ticks.</p>
 */
public final class PlanetEnvironment {

    /**
     * Samples taken per period of the path when accruing dose. A low orbit crosses its high-dose
     * segment in about a tenth of a period, so 64 put six or more samples inside it. A bound on work,
     * not a physical quantity.
     */
    private static final int SAMPLES_PER_PERIOD = 64;

    /** The body's field, or {@code null} for a body that keeps none. */
    private final PlanetaryDipole dipole;
    private final BodyRotation rotation;
    /** The body's gravity and the companions the chain named, or {@code null} where none was named. */
    private final GravityFamily gravity;
    /** The body's magnetotail, or {@code null} for a body with no magnetosphere above its surface. */
    private final Magnetotail magnetotail;

    private PlanetEnvironment(PlanetaryDipole dipole, GravityFamily gravity, Magnetotail magnetotail,
                              BodyRotation rotation) {
        this.dipole = dipole;
        this.gravity = gravity;
        this.magnetotail = magnetotail;
        this.rotation = rotation;
    }

    /**
     * The environment of a body with these providers — a field ({@code dipole}), a gravity family
     * ({@code gravity}) and a magnetotail ({@code magnetotail}), each optional because each is a fact
     * about the body — turning once every {@code siderealTicks} ({@link BodyRotation}: positive with
     * its orbits), at rotation angle {@code rotationPhaseRad} at tick zero.
     *
     * <p>A magnetotail without a dipole is refused: the tail is the dipole's, stretched anti-sunward
     * of the magnetopause the dipole's own stand-off is, and a tail handed no dipole would be a
     * well-formed object that could never answer.</p>
     */
    public static PlanetEnvironment of(Optional<PlanetaryDipole> dipole, Optional<GravityFamily> gravity,
                                       Optional<Magnetotail> magnetotail, double siderealTicks,
                                       double rotationPhaseRad) {
        PlanetaryDipole field = dipole.orElse(null);
        Magnetotail tail = magnetotail.orElse(null);
        if (tail != null && field == null) {
            throw new IllegalArgumentException("a magnetotail is the dipole's tail; a body with no "
                    + "dipole has none");
        }
        return new PlanetEnvironment(field, gravity.orElse(null), tail,
                BodyRotation.of(siderealTicks, rotationPhaseRad));
    }

    /**
     * What is present at {@code position} (metres from the body's centre) at {@code tick}. Each
     * family answers for itself: a body with no field reports none and still reports its gravity, a
     * body with a field reports the dose its field traps and, where the point is in its tail, the
     * total field the dipole and the tail make together.
     */
    public LocalEnvironment sample(Vector3dc position, long tick) {
        double angle = rotationAngle(tick);
        Vector3d bodyFixed = new Vector3d(position).rotateZ(-angle);
        Vector3d field = null;
        TrappedDose trappedDose = null;
        if (dipole != null) {
            field = dipole.fieldAt(bodyFixed, new Vector3d()).rotateZ(angle);
            trappedDose = dipole.trappedDoseRate(bodyFixed);
        }
        LocalGravity hereGravity = gravity == null ? null : gravity.at(position, tick);
        LocalMagnetotail tail = null;
        if (magnetotail != null) {
            // The sheet's normal is the dipole axis's, so the tail reads the axis where the body's
            // turn has carried it at this tick — the same rotation the field above got.
            Vector3dc axisInertial = new Vector3d(dipole.axis()).rotateZ(angle);
            tail = magnetotail.at(position, tick, axisInertial).orElse(null);
            if (tail != null) {
                if (field == null) {
                    field = new Vector3d(tail.field());
                } else {
                    field.add(tail.field());
                }
            }
        }
        if (field == null && trappedDose == null && hereGravity == null && tail == null) {
            return LocalEnvironment.nothing();
        }
        return LocalEnvironment.of(field, trappedDose, hereGravity, tail);
    }

    /**
     * The trapped-particle dose taken along {@code path} from {@code fromTick} to {@code toTick}, Gy in
     * silicon behind the reference shield. Each period of the path is resolved by a fixed number of
     * samples, so the work grows with the interval and never with the tick rate. About a body with no
     * field nothing is trapped, so nothing is accrued: zero, as the physical dose it is.
     */
    public double accruedDose(Trajectory path, long fromTick, long toTick) {
        if (dipole == null) {
            return 0d;
        }
        long step = Math.max(1L, path.periodTicks() / SAMPLES_PER_PERIOD);
        double dose = 0d;
        for (long t = fromTick; t < toTick; t += step) {
            long span = Math.min(step, toTick - t);
            long mid = t + span / 2L;
            Vector3d bodyFixed = new Vector3d(path.positionAt(mid)).rotateZ(-rotationAngle(mid));
            dose += dipole.trappedDoseRate(bodyFixed).totalGyPerS() * span * AstronomicalBodyHelper.SECONDS_PER_TICK;
        }
        return dose;
    }

    /**
     * This body's magnetotail model (scales, Harris profile and event law), or empty where its
     * magnetosphere rises no tail above the surface. Distinct from {@code sample(p, t).magnetotail()},
     * which is the local member at one point and moment; a recording trigger never reads this model.
     */
    public Optional<Magnetotail> magnetotailModel() {
        return Optional.ofNullable(magnetotail);
    }

    private double rotationAngle(long tick) {
        return rotation.angleAt(tick);
    }
}
