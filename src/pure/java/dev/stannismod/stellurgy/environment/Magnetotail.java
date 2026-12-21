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

    private Magnetotail(double noseM, double lobeFieldT, double lengthM, double eventDurationS,
                        double sheetHalfThicknessM, double tailRadiusM, double sheetDensityPerCm3,
                        double lobeDensityPerCm3, double sheetFlowKmPerS, double fieldVariability,
                        CompanionPosition sunward) {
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
    }

    /**
     * A tail stated by its physical parameters — the derivation's way of building one; every
     * parameter is a named quantity, and {@code sunward} is the law the tail reads the star's
     * position through.
     */
    static Magnetotail of(double noseM, double lobeFieldT, double lengthM, double eventDurationS,
                          double sheetHalfThicknessM, double tailRadiusM, double sheetDensityPerCm3,
                          double lobeDensityPerCm3, double sheetFlowKmPerS, double fieldVariability,
                          CompanionPosition sunward) {
        return new Magnetotail(noseM, lobeFieldT, lengthM, eventDurationS, sheetHalfThicknessM,
                tailRadiusM, sheetDensityPerCm3, lobeDensityPerCm3, sheetFlowKmPerS,
                fieldVariability, sunward);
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
        double tanh = Math.tanh(sheetCoordinate / sheetHalfThicknessM);
        double sechSquared = 1d - tanh * tanh;
        // On the dipole's north side the lobe field points sunward — the stretched line runs from
        // the south pole out and back into the north — which is the tanh's sign below.
        Vector3d field = new Vector3d(tailAxis).mul(-lobeFieldT * tanh);
        double plasmaDensityPerCm3 = lobeDensityPerCm3
                + (sheetDensityPerCm3 - lobeDensityPerCm3) * sechSquared;
        return Optional.of(LocalMagnetotail.of(field, plasmaDensityPerCm3,
                sheetFlowKmPerS * sechSquared, fieldVariability, lengthM, eventDurationS,
                sheetHalfThicknessM));
    }
}
