package dev.stannismod.stellurgy.api.propulsion;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * What a plasma chamber's construction is WORTH as containment, priced once at assembly and on
 * structural change — never per tick (C32). The chamber is modelled by this estimate, not by a
 * simulated field: its geometry (the field surface and the enclosed volume) and the containment
 * units standing in its wall together fix three things — whether the wall covers the chamber at
 * all, how much loading the wall can hold, and how dense the plasma inside may run.
 *
 * <p>The density cap is the radiation law the plasma itself obeys: free-free loss
 * {@code P_rad/V = c_b·Z²·n_e·n_i·√(T_e[eV])} W/m³ for a hydrogenic plasma (Z=1, n_e = n_i). The
 * wall holds while the ABSORBED share of that loss stays under the wall's capacity, which gives
 * {@code n_max = √(w_cap·A_field / (a_frac·c_b·√T·V))}. The cap FALLS as the working point rises at
 * fixed {@code w_cap}, which is the wall-support law's own falsifier: no plasma gets cheaper to
 * hold by being hotter.</p>
 *
 * <p>Every quantity is SI: square metres, cubic metres, watts, watts per square metre, particles
 * per cubic metre. No number lives here — each caller passes the machine's own knobs, so the same
 * laws price a torch chamber and a walled reactor chamber.</p>
 */
public final class ContainmentEstimate {

    private final double fieldAreaSquareMetres;
    private final double volumeCubicMetres;
    private final int units;
    private final List<Double> unitTierFactors;
    private final double coveragePerUnitSquareMetres;
    private final double wallCapacityBaseWattsPerSquareMetre;

    private ContainmentEstimate(double fieldAreaSquareMetres, double volumeCubicMetres,
                                List<Double> unitTierFactors, double coveragePerUnitSquareMetres,
                                double wallCapacityBaseWattsPerSquareMetre) {
        if (!(fieldAreaSquareMetres >= 0) || !(volumeCubicMetres >= 0)
                || !(coveragePerUnitSquareMetres > 0) || !(wallCapacityBaseWattsPerSquareMetre > 0)) {
            throw new IllegalArgumentException("not a chamber: A_field=" + fieldAreaSquareMetres
                    + " V=" + volumeCubicMetres + " C_cov=" + coveragePerUnitSquareMetres
                    + " w_cap=" + wallCapacityBaseWattsPerSquareMetre);
        }
        for (double factor : unitTierFactors) {
            if (!(factor > 0)) {
                throw new IllegalArgumentException("a unit's tier factor is positive: " + factor);
            }
        }
        this.fieldAreaSquareMetres = fieldAreaSquareMetres;
        this.volumeCubicMetres = volumeCubicMetres;
        this.units = unitTierFactors.size();
        this.unitTierFactors = Collections.unmodifiableList(unitTierFactors);
        this.coveragePerUnitSquareMetres = coveragePerUnitSquareMetres;
        this.wallCapacityBaseWattsPerSquareMetre = wallCapacityBaseWattsPerSquareMetre;
    }

    /**
     * The estimate of a chamber whose wall holds {@code unitTierFactors} containment units (each the
     * emitter tier law's multiplier for that unit's tier), at the machine's own knobs.
     *
     * @param fieldAreaSquareMetres  the inner boundary of the enclosed volume
     * @param volumeCubicMetres      the enclosed volume
     * @param coveragePerUnitSquareMetres  how much field surface one tier-1 unit coherently supports
     * @param wallCapacityBaseWattsPerSquareMetre  the wall's loading cap per tier-1 unit
     */
    public static ContainmentEstimate of(double fieldAreaSquareMetres, double volumeCubicMetres,
                                         double coveragePerUnitSquareMetres,
                                         double wallCapacityBaseWattsPerSquareMetre,
                                         double... unitTierFactors) {
        List<Double> factors = new ArrayList<>(unitTierFactors.length);
        for (double factor : unitTierFactors) {
            factors.add(factor);
        }
        return new ContainmentEstimate(fieldAreaSquareMetres, volumeCubicMetres, factors,
                coveragePerUnitSquareMetres, wallCapacityBaseWattsPerSquareMetre);
    }

    /** m², the field surface — the inner boundary of the enclosed volume. */
    public double fieldArea() {
        return fieldAreaSquareMetres;
    }

    /** m³, the enclosed volume. */
    public double volume() {
        return volumeCubicMetres;
    }

    /** How many containment units stand in the wall. */
    public int units() {
        return units;
    }

    /**
     * How many units the chamber is SHORT of coverage: {@code ⌈A_field / C_cov⌉ − units}, never
     * below zero. Zero means the wall covers the chamber; a positive number is the assembly
     * refusal's own text — the build is refused NAMING the shortfall, in units a player can place.
     */
    public int coverageShortfallUnits() {
        if (units == 0) {
            return (int) Math.ceil(fieldAreaSquareMetres / coveragePerUnitSquareMetres);
        }
        return Math.max(0, (int) Math.ceil(fieldAreaSquareMetres / coveragePerUnitSquareMetres) - units);
    }

    /** Whether the wall covers the chamber: every unit's reach sums to the field surface. */
    public boolean isCovered() {
        return coverageShortfallUnits() == 0;
    }

    /**
     * W/m² of absorbed loading the chamber's wall holds. The WEAKEST unit bounds it: a wall is a
     * chain, and one weak section is where it yields — so the minimum tier factor prices the whole
     * chamber, whatever its neighbours.
     */
    public double wallCapacityWattsPerSquareMetre() {
        if (units == 0) {
            return 0;
        }
        double weakest = Double.POSITIVE_INFINITY;
        for (double factor : unitTierFactors) {
            weakest = Math.min(weakest, factor);
        }
        return wallCapacityBaseWattsPerSquareMetre * weakest;
    }

    /**
     * m⁻³, the densest hydrogenic plasma the chamber may hold at a working point of
     * {@code electronVolts}: the free-free radiation the wall absorbs, at this density, is exactly
     * its capacity.
     *
     * @param absorbedFraction the share of the radiation the wall's program absorbs
     * @param bremsstrahlungCoefficient the free-free coefficient, W·m³ at T in eV
     */
    public double maxDensityPerCubicMetre(double electronVolts, double absorbedFraction,
                                          double bremsstrahlungCoefficient) {
        if (units == 0 || volumeCubicMetres <= 0 || !(electronVolts > 0) || !(absorbedFraction > 0)
                || !(bremsstrahlungCoefficient > 0)) {
            return 0;
        }
        return Math.sqrt(wallCapacityWattsPerSquareMetre() * fieldAreaSquareMetres
                / (absorbedFraction * bremsstrahlungCoefficient * Math.sqrt(electronVolts) * volumeCubicMetres));
    }

    /**
     * kg/s, the plasma flow a throat of {@code throatAreaSquareMetres} passes at density
     * {@code density}: {@code ṁ = n·m_p·A_t·v_e}. This is the containment-capped family's first leg
     * — the flow is capped by the density the wall holds, NOT by the structure (the
     * {@code ṁ_max = F_max / v_e} identity does not hold here).
     *
     * @param particleMassKg the plasma species' particle mass
     */
    public static double throatMassFlowCap(double densityPerCubicMetre, double particleMassKg,
                                           double throatAreaSquareMetres, double exhaustVelocity) {
        if (!(densityPerCubicMetre >= 0) || !(particleMassKg > 0) || !(throatAreaSquareMetres > 0)
                || !(exhaustVelocity > 0)) {
            throw new IllegalArgumentException("not a throat: n=" + densityPerCubicMetre
                    + " m_p=" + particleMassKg + " A_t=" + throatAreaSquareMetres + " v_e=" + exhaustVelocity);
        }
        return densityPerCubicMetre * particleMassKg * throatAreaSquareMetres * exhaustVelocity;
    }
}
