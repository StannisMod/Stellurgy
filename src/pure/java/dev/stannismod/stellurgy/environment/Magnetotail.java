package dev.stannismod.stellurgy.environment;

import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.util.Optional;

/**
 * A body's magnetotail: the field, plasma and scales the wind drags out on the anti-stellar side of
 * its magnetosphere, modelled as one analytic Harris current sheet — a query at a point, never a
 * simulation. Immutable.
 *
 * <p>The tail is the DIPOLE's: it starts at the Chapman–Ferraro nose the dipole's stand-off already
 * is, its lobe field is a fixed fraction of the compressed nose field (so the local field is the
 * same order at every body — a giant's tail is longer and longer-lived, not locally stronger), and
 * its sheet normal is the dipole axis's component perpendicular to the tail axis, so the sheet
 * flaps as the body turns the dipole round. The axis itself points away from wherever
 * {@code sunward} puts the star at the asked tick.</p>
 *
 * <p>All quantities SI except the plasma densities, which are stated in cm⁻³ — the unit their
 * measurements are quoted in.</p>
 */
public final class Magnetotail {

    private final double noseM;
    private final double lobeFieldT;
    private final double lengthM;
    private final double eventDurationS;
    private final double sheetHalfThicknessM;
    private final double tailRadiusM;
    private final double sheetDensityPerCm3;
    private final double lobeDensityPerCm3;
    private final double sheetFlowKmPerS;
    private final double fieldVariability;
    private final CompanionPosition sunward;
    private final TailEventModel events;

    private Magnetotail(double noseM, double lobeFieldT, double lengthM, double eventDurationS,
                        double sheetHalfThicknessM, double tailRadiusM, double sheetDensityPerCm3,
                        double lobeDensityPerCm3, double sheetFlowKmPerS, double fieldVariability,
                        CompanionPosition sunward, TailEventModel events) {
        this.noseM = noseM;
        this.lobeFieldT = lobeFieldT;
        this.lengthM = lengthM;
        this.eventDurationS = eventDurationS;
        this.sheetHalfThicknessM = sheetHalfThicknessM;
        this.tailRadiusM = tailRadiusM;
        this.sheetDensityPerCm3 = sheetDensityPerCm3;
        this.lobeDensityPerCm3 = lobeDensityPerCm3;
        this.sheetFlowKmPerS = sheetFlowKmPerS;
        this.fieldVariability = fieldVariability;
        this.sunward = sunward;
        this.events = events;
    }

    /**
     * A tail stated by its physical parameters — the derivation's way of building one; every
     * parameter is a named quantity, {@code sunward} is the law the tail reads the star's
     * position through, and {@code events} is the tail's pure event schedule and rate law (must not be
     * null; pass a model of rate 0 for a quiet tail with no events).
     */
    static Magnetotail of(double noseM, double lobeFieldT, double lengthM, double eventDurationS,
                          double sheetHalfThicknessM, double tailRadiusM, double sheetDensityPerCm3,
                          double lobeDensityPerCm3, double sheetFlowKmPerS, double fieldVariability,
                          CompanionPosition sunward, TailEventModel events) {
        if (events == null) {
            throw new IllegalArgumentException("a tail needs its event model (rate 0 for no events)");
        }
        return new Magnetotail(noseM, lobeFieldT, lengthM, eventDurationS, sheetHalfThicknessM,
                tailRadiusM, sheetDensityPerCm3, lobeDensityPerCm3, sheetFlowKmPerS,
                fieldVariability, sunward, events);
    }

    /**
     * This tail's event law (rate, duration quantum and seeded schedule). Exposed for environment
     * law inspection and rate/probability readouts; an instrument's recording trigger never reads it
     * — it reads local samples only.
     */
    public TailEventModel events() {
        return events;
    }

    /**
     * The tail's stand-off distance from the body's centre, metres — where along the tail axis the
     * tail begins. Read by readouts that name a point inside the tail by its reach; never consulted
     * by a recording decision.
     */
    public double noseM() {
        return noseM;
    }

    /**
     * The tail's length along its own axis, metres — from the nose to the far end of the modelled
     * tail. Read by readouts that name a point inside the tail as a fraction of its reach; never
     * consulted by a recording decision.
     */
    public double lengthM() {
        return lengthM;
    }

    /**
     * The tail at {@code position} (metres from the body's centre, the frame the sample is asked
     * in) at {@code tick}, with the dipole's axis at that tick in the same frame — the sheet's
     * normal is read from it. Empty when the point is in no tail: outside the tail's reach, when
     * the star's position law answers nothing to point away from, or when the dipole axis lies
     * along the tail axis (a pole-on body), which leaves the sheet no direction to face — all
     * absences about the place, never stand-in values.
     */
    public Optional<LocalMagnetotail> at(Vector3dc position, long tick, Vector3dc dipoleAxisInertial) {
        Vector3d sunwardNow = new Vector3d(sunward.at(tick));
        double starDistance = sunwardNow.length();
        if (!(starDistance > 0d)) {
            return Optional.empty();
        }
        Vector3d tailAxis = sunwardNow.div(starDistance).negate();
        double along = position.dot(tailAxis);
        if (along < noseM || along > noseM + lengthM) {
            return Optional.empty();
        }
        Vector3d across = new Vector3d(position).fma(-along, tailAxis);
        if (across.length() > tailRadiusM) {
            return Optional.empty();
        }
        // The sheet normal is the dipole axis's component perpendicular to the tail axis; with the
        // axis along the tail there is no sheet to orient and the model says nothing rather than
        // invent a direction.
        Vector3d normal = new Vector3d(dipoleAxisInertial)
                .fma(-dipoleAxisInertial.dot(tailAxis), tailAxis);
        double normalLength = normal.length();
        if (normalLength < 1e-9d) {
            return Optional.empty();
        }
        normal.div(normalLength);
        double sheetCoordinate = position.dot(normal);
        // Event modulation changes the instantaneous profile width and lobe amplitude only; the named
        // structural scales reported below (L, tau, delta, variability) stay what the tail IS so the
        // site predicate and source/event scales read one structure, not a flickering structure.
        double envelope = events.envelopeAt(tick);
        double effectiveHalfThicknessM = sheetHalfThicknessM * (1d - 0.5d * envelope);
        double effectiveLobeFieldT = lobeFieldT * (1d + fieldVariability * envelope);
        double tanh = Math.tanh(sheetCoordinate / effectiveHalfThicknessM);
        double sechSquared = 1d - tanh * tanh;
        // On the dipole's north side the lobe field points sunward — the stretched line runs from
        // the south pole out and back into the north — which is the tanh's sign below.
        Vector3d field = new Vector3d(tailAxis).mul(-effectiveLobeFieldT * tanh);
        double plasmaDensityPerCm3 = lobeDensityPerCm3
                + (sheetDensityPerCm3 - lobeDensityPerCm3) * sechSquared;
        double flowKmPerS = sheetFlowKmPerS * (1d + 2d * envelope) * sechSquared;
        return Optional.of(LocalMagnetotail.of(field, plasmaDensityPerCm3,
                flowKmPerS, fieldVariability, lengthM, eventDurationS,
                sheetHalfThicknessM));
    }
}
