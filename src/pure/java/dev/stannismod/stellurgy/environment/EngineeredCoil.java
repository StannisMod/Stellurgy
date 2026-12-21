package dev.stannismod.stellurgy.environment;

/**
 * An engineered source for the differential response: a circular coil of radius R carrying
 * ampere-turns, the controlled placement whose source is engineered rather than natural (C33's
 * DIFF-7). The same law reads it as reads the natural sites — through the retarded operator, not
 * the algebraic relation, because a metre-scale source is deep inside the nonlocal regime
 * (ℓ/R ≈ 2e6 ≫ 1): its response is suppressed by the source's compactness, never approaching the
 * homogeneous fold at any attainable current.
 *
 * <p><b>The model.</b> The loop's field is the exact elliptic-integral field (complete integrals
 * by the AGM iteration, machine-exact; on the axis it reduces to the closed form
 * µ₀NI R²/2(R²+z²)^{3/2}), tabulated over the modelling region — a cylinder of radius and
 * half-height {@link #reachM()}, 12 radii, beyond which the dipole tail contributes under 0.2 %
 * of the field-energy integral. Three source shapes live in that region, each convolved with the
 * static Green function e^{−κr}/(4πℓ²r) into an axis profile, tabulated out to four reaches and
 * continued by its own monopole (the far form is the table's total, so the continuation is
 * seamless to the multipoles):
 * <ul>
 * <li>the coil's own B² (per ampere-turn squared) — the even-in-current source;</li>
 * <li>the coil's B_z (per ampere-turn) — the shape the AMBIENT field's cross term
 * 2(B_env·axis)B_z couples to, odd in the current, cancelled by reversal;</li>
 * <li>the uniform ambient B² over the region — the ambient's own collected source, present
 * whenever the apparatus's ambient nulling is off.</li>
 * </ul>
 * The reading evaluates these at any current by scaling: the profiles are geometry, the current
 * is arithmetic. A point query costs table lookups.</p>
 *
 * <p><b>Reciprocal obligations.</b> The electromagnetic source is the TOTAL field including
 * cross terms — the three shapes above, never a separately added positive coil-energy token.
 * Nothing replenishes the coil's field energy without a supply: the stored magnetic energy is
 * computed from the same table (∫B²/2µ₀ dV), and {@link #availableFieldT()} is the field at
 * which it hits the stated energy budget — the caller's statement of what the laboratory's
 * supply and cooling sustain. {@link #neededFieldT} is the field at which the first nonlinear
 * coefficient's reading reaches a stated signal-to-noise over a stated floor. The two are
 * COMPUTED before any strong-field decision is taken; neither is an assumption. The phi side's
 * ledger — phase and interaction energy densities, damping dissipation, and the reaction load on
 * the platform — is {@link #ledger}. Dissipation goes to the apparatus's ordinary thermal
 * reservoir, named once: it. The coil's electrical drive is whatever supply commands the
 * current; the dummy-load control matches it without the field.</p>
 *
 * <p><b>Placement.</b> Readings are taken on the coil's axis, at a stand-off of at least the
 * reach — outside the source region, where the vacuum relation the on-axis reduction uses for
 * the transverse curvature holds; inside it, it does not, and this model refuses the stand-off
 * rather than extend the relation past its domain. The apparatus's masses are the law's, not the
 * coil's. Immutable; the tables are built once at construction.</p>
 */
public final class EngineeredCoil {

    /** µ₀/4π, T·m/A — the loop field's coupling constant. */
    private static final double MU0_OVER_4PI = 1e-7d;
    /** µ₀, T·m/A. */
    private static final double MU0 = 4d * Math.PI * MU0_OVER_4PI;

    /** Radial cells of the field tables. A bound on work, not a physical quantity. */
    private static final int RADIAL_CELLS = 96;
    /** Axial cells of the field tables (the region is symmetric in z). A bound on work. */
    private static final int AXIAL_CELLS = 192;
    /** Points of each axis profile table, out to four reaches. A bound on work. */
    private static final int PROFILE_POINTS = 128;
    /** The modelling region's radius and half-height, in coil radii: the dipole tail beyond it
     *  contributes under 0.2 % of the field-energy integral. */
    private static final double REACH_RADII = 12d;

    private final double radiusM;
    private final double energyBudgetJ;
    private final double reachM;
    private final VacuumCalibration calibration;
    /** ∫B²dV per ampere-turn squared over the region, T² m³ — the even source's total. */
    private final double b2IntegralT2M3;
    /** ∫B_z dV per ampere-turn over the region, T m³ — the cross source's total (B_ρ integrates
     *  to zero by the region's up-down symmetry, so the axial component is the whole of it). */
    private final double bzIntegralTM3;
    /** The region's volume, m³ — what the uniform ambient source occupies. */
    private final double regionVolumeM3;
    /** The coil's B² axis profile per ampere-turn squared, T², on the z-grid. */
    private final double[] coilProfileT2;
    /** The coil's B_z axis profile per ampere-turn, T, on the z-grid. */
    private final double[] crossProfileT;
    /** The uniform box's axis profile, dimensionless, on the z-grid. */
    private final double[] boxProfile;

    private EngineeredCoil(double radiusM, double energyBudgetJ, double b2IntegralT2M3,
                           double bzIntegralTM3, double regionVolumeM3, double[] coilProfileT2,
                           double[] crossProfileT, double[] boxProfile, VacuumCalibration calibration) {
        this.radiusM = radiusM;
        this.energyBudgetJ = energyBudgetJ;
        this.reachM = REACH_RADII * radiusM;
        this.calibration = calibration;
        this.b2IntegralT2M3 = b2IntegralT2M3;
        this.bzIntegralTM3 = bzIntegralTM3;
        this.regionVolumeM3 = regionVolumeM3;
        this.coilProfileT2 = coilProfileT2;
        this.crossProfileT = crossProfileT;
        this.boxProfile = boxProfile;
    }

    /**
     * A coil stated by its geometry, the laboratory's energy budget, and the calibration its
     * Green function is taken from. The profiles fold the calibration's ℓ and m in at
     * construction; evaluating a reading at any current is then table lookups and arithmetic.
     * The weak-scale degeneracy family (Ψ* and the couplings scaled together, A_g, A_e, ℓ, m
     * fixed) gives identical tables, which is exactly what makes the degeneracy demonstration
     * honest: same coil, same linear readings, different nonlinear scale.
     *
     * @param radiusM       the loop's radius, metres; positive
     * @param energyBudgetJ the field energy the laboratory's supply and cooling sustain, joules
     *                      (the stored energy the coil may reach, ∫B²/2µ₀ dV); positive
     * @param calibration   the universe calibration the response is read against
     */
    public static EngineeredCoil of(double radiusM, double energyBudgetJ,
                                    VacuumCalibration calibration) {
        if (!(radiusM > 0d) || !(energyBudgetJ > 0d) || calibration == null) {
            throw new IllegalArgumentException(
                    "a coil needs a positive radius, a positive energy budget and a calibration");
        }
        double reach = REACH_RADII * radiusM;
        // The loop's field components per ampere-turn, on the region's cell midpoints.
        double dRho = reach / RADIAL_CELLS;
        double dZ = 2d * reach / AXIAL_CELLS;
        double[][] b2 = new double[RADIAL_CELLS][AXIAL_CELLS];
        double[][] bz = new double[RADIAL_CELLS][AXIAL_CELLS];
        double b2Integral = 0d;
        double bzIntegral = 0d;
        for (int i = 0; i < RADIAL_CELLS; i++) {
            double rho = (i + 0.5d) * dRho;
            double cellVolume = 2d * Math.PI * rho * dRho * dZ;
            for (int j = 0; j < AXIAL_CELLS; j++) {
                double z = (j + 0.5d) * dZ - reach;
                double[] field = loopField(rho, z, radiusM);
                double bSquared = field[0] * field[0] + field[1] * field[1];
                b2[i][j] = bSquared;
                bz[i][j] = field[1];
                b2Integral += bSquared * cellVolume;
                bzIntegral += field[1] * cellVolume;
            }
        }
        double regionVolume = 2d * Math.PI * reach * reach * reach;
        double zTable = 4d * reach;
        double ell = calibration.ellM();
        double kappa = Math.sqrt(calibration.linearResponseRate()) / ell;
        double[] coil = new double[PROFILE_POINTS];
        double[] cross = new double[PROFILE_POINTS];
        double[] box = new double[PROFILE_POINTS];
        for (int k = 0; k < PROFILE_POINTS; k++) {
            double z = k * zTable / (PROFILE_POINTS - 1);
            double coilAt = 0d;
            double crossAt = 0d;
            double boxAt = 0d;
            for (int i = 0; i < RADIAL_CELLS; i++) {
                double rho = (i + 0.5d) * dRho;
                double cellVolume = 2d * Math.PI * rho * dRho * dZ;
                for (int j = 0; j < AXIAL_CELLS; j++) {
                    double zp = (j + 0.5d) * dZ - reach;
                    double r = Math.sqrt((z - zp) * (z - zp) + rho * rho);
                    double green = greenFunction(r, ell, kappa);
                    coilAt += b2[i][j] * green * cellVolume;
                    crossAt += bz[i][j] * green * cellVolume;
                    boxAt += green * cellVolume;
                }
            }
            coil[k] = coilAt;
            cross[k] = crossAt;
            box[k] = boxAt;
        }
        return new EngineeredCoil(radiusM, energyBudgetJ, b2Integral, bzIntegral, regionVolume,
                coil, cross, box, calibration);
    }

    /**
     * The static Green function of the linearized field operator, m⁻³: e^{−κr}/(4πℓ²r) with
     * κ = √m/ℓ — the construction calibration's own ℓ and m, folded into the profiles once.
     */
    private double greenFunction(double r) {
        return greenFunction(r, calibration.ellM(),
                Math.sqrt(calibration.linearResponseRate()) / calibration.ellM());
    }

    /** The Green function at a stated calibration's ℓ and κ. */
    private static double greenFunction(double r, double ellM, double kappa) {
        return Math.exp(-kappa * r) / (4d * Math.PI * ellM * ellM * r);
    }

    /**
     * The loop's field (B_ρ, B_z) per ampere-turn at (ρ, z), tesla, by the AGM elliptic-integral
     * formulas. On the axis the closed form µ₀R²/2(R²+z²)^{3/2}; the AGM branch's ρ→0 limit
     * equals it (K, E → π/2 as m → 0, and both π's cancel the 1/2π prefactor).
     */
    private static double[] loopField(double rho, double z, double radiusM) {
        if (rho < 1e-9d * radiusM) {
            return new double[]{0d, MU0 * radiusM * radiusM / (2d * Math.pow(radiusM * radiusM + z * z, 1.5d))};
        }
        double alpha2 = (radiusM + rho) * (radiusM + rho) + z * z;
        double beta2 = (radiusM - rho) * (radiusM - rho) + z * z;
        double k2 = 4d * radiusM * rho / alpha2;
        double[] ke = ellipticKE(k2);
        double k = ke[0];
        double e = ke[1];
        double sqrtAlpha = Math.sqrt(alpha2);
        double bRho = MU0 * z / (2d * Math.PI * rho * sqrtAlpha)
                * (-k + (radiusM * radiusM + rho * rho + z * z) / beta2 * e);
        double bZ = MU0 / (2d * Math.PI * sqrtAlpha)
                * (k + (radiusM * radiusM - rho * rho - z * z) / beta2 * e);
        return new double[]{bRho, bZ};
    }

    /**
     * The complete elliptic integrals K(m), E(m) by the AGM iteration, exact to machine
     * precision in the iteration count used.
     */
    private static double[] ellipticKE(double m) {
        double a = 1d;
        double b = Math.sqrt(1d - m);
        // E = K(1 - m/2 - Σ_{n≥1} 2^{n-1} c_n²) with c_0² = m, c_{n+1} = (a_n - b_n)/2; the
        // loop below accumulates exactly that Σ, so `sum` starts at the c_0 term m/2.
        double sum = 0.5d * m;
        for (int i = 0; i < 60; i++) {
            double c = 0.5d * (a - b);
            sum += (1L << i) * c * c;
            double an = 0.5d * (a + b);
            b = Math.sqrt(a * b);
            a = an;
            if (c < 1e-16d) {
                break;
            }
        }
        double k = Math.PI / (2d * a);
        return new double[]{k, k * (1d - sum)};
    }

    /** The loop's radius, metres. */
    public double radiusM() {
        return radiusM;
    }

    /** The modelling region's radius and half-height, metres: the stand-off domain's floor. */
    public double reachM() {
        return reachM;
    }

    /** The region's volume, m³ — the volume the uniform ambient source occupies. */
    public double regionVolumeM3() {
        return regionVolumeM3;
    }

    /** ∫B²dV per ampere-turn squared over the region, T² m³. */
    public double b2IntegralT2M3() {
        return b2IntegralT2M3;
    }

    /** ∫B_z dV per ampere-turn over the region, T m³. */
    public double bzIntegralTM3() {
        return bzIntegralTM3;
    }

    /**
     * The coil's B² axis profile per ampere-turn squared, T², at axial distance {@code zM} ≥ 0
     * from the centre: the tabulated Green convolution, continued past four reaches by its own
     * monopole (the table's total integral — seamless to the multipoles, which decay as
     * (region/z)²).
     */
    public double coilProfileT2(double zM) {
        double zTable = 4d * reachM;
        if (zM > zTable) {
            return b2IntegralT2M3 * greenFunction(zM);
        }
        return interpolate(coilProfileT2, zM * (PROFILE_POINTS - 1) / zTable);
    }

    /**
     * The coil's B_z axis profile per ampere-turn, T, at {@code zM} ≥ 0 — the shape the ambient
     * cross term couples to. Same table-and-monopole continuation.
     */
    public double crossProfileT(double zM) {
        double zTable = 4d * reachM;
        if (zM > zTable) {
            return bzIntegralTM3 * greenFunction(zM);
        }
        return interpolate(crossProfileT, zM * (PROFILE_POINTS - 1) / zTable);
    }

    /**
     * The uniform region source's axis profile, dimensionless, at {@code zM} ≥ 0 — the ambient
     * field's own collected shape. Same continuation.
     */
    public double boxProfile(double zM) {
        double zTable = 4d * reachM;
        if (zM > zTable) {
            return regionVolumeM3 * greenFunction(zM);
        }
        return interpolate(boxProfile, zM * (PROFILE_POINTS - 1) / zTable);
    }

    private static double interpolate(double[] table, double at) {
        if (at <= 0d) {
            return table[0];
        }
        if (at >= table.length - 1) {
            return table[table.length - 1];
        }
        int i = (int) at;
        return table[i] + (at - i) * (table[i + 1] - table[i]);
    }

    /**
     * The coil's stored magnetic energy at {@code ampereTurnsA}, joules: ∫B²/2µ₀ dV over the
     * region from the same table the profiles use. Excludes coil losses and fringe field — the
     * budget statement's own scope.
     */
    public double magneticEnergyJ(double ampereTurnsA) {
        return b2IntegralT2M3 * ampereTurnsA * ampereTurnsA / (2d * MU0);
    }

    /**
     * The centre field, tesla, at {@code ampereTurnsA}: the on-axis closed form at z = 0,
     * µ₀NI/2R. The field scale the availability statements are quoted in.
     */
    public double centreFieldT(double ampereTurnsA) {
        return MU0 * ampereTurnsA / (2d * radiusM);
    }

    /**
     * B_available, tesla: the centre field at which the stored magnetic energy hits the stated
     * energy budget — the field the laboratory's supply and cooling sustain. COMPUTED from the
     * coil's own table, never assumed.
     */
    public double availableFieldT() {
        double ampereTurnsAtOneTesla = 2d * radiusM / MU0;
        double energyAtOneTesla = magneticEnergyJ(ampereTurnsAtOneTesla);
        return Math.sqrt(energyBudgetJ / energyAtOneTesla);
    }

    /**
     * B_needed, tesla: the centre field at which the first nonlinear coefficient's axial reading
     * at {@code standoffM} reaches {@code snr} times {@code floorS2}. The reading's nonlinear part
     * is the linear part rescaled by (a/m)·q_interior — the perturbative first correction, whose
     * amplitude carries the interior response and whose profile tracks the linear one (both are
     * the region's Green tail); the region's shape factor (of order one) is not resolved by this
     * statement, and B_needed is a fourth-root quantity, insensitive to it at the factor level.
     * Both the linear and nonlinear parts scale as even powers of the current, so the solve is
     * closed-form. For the reference metre coil (R = 0.5 m, budget 3.98e5 J) at the minimum
     * stand-off this returns about 0.04 T against {@link #availableFieldT()}'s 0.64 T: the sweep
     * is attainable with a wide margin, and the strong-field question is not forced by hardware.
     *
     * @param standoffM   the gradiometer's axial stand-off, metres; at least the reach
     * @param floorS2     the noise floor the signal is judged against, s⁻²
     * @param snr         the required signal-to-noise ratio on the nonlinear term; positive
     */
    public double neededFieldT(double standoffM, double floorS2, double snr) {
        if (!(standoffM >= reachM) || !(floorS2 > 0d) || !(snr > 0d)) {
            throw new IllegalArgumentException(
                    "B_needed needs a stand-off at least the reach, a positive floor and a positive snr");
        }
        double step = standoffM / 12d;
        double se = calibration.emSourceCouplingPerT2();
        double psi = calibration.psiStarM2PerS2();
        // The linear axial curvature per ampere-turn squared at the stand-off.
        double qPlus = se * coilProfileT2(standoffM + step);
        double qAt = se * coilProfileT2(standoffM);
        double qMinus = se * coilProfileT2(standoffM - step);
        double curvaturePerA2 = (qPlus - 2d * qAt + qMinus) / (step * step);
        double y1PerA2 = -psi * curvaturePerA2;
        // The nonlinear rescaling per ampere-turn squared: (a/m) times the interior response.
        double interiorPerA2 = se * coilProfileT2(0d);
        double y2PerA4 = y1PerA2 * calibration.quadraticResponseRate()
                / calibration.linearResponseRate() * interiorPerA2;
        // y2(B) = y2PerA4 * (NI(B))^4 with NI(B) = 2R B / mu0; solve for the field.
        double ampereTurnsPerTesla = 2d * radiusM / MU0;
        double y2AtOneTesla = y2PerA4 * Math.pow(ampereTurnsPerTesla, 4d);
        return Math.pow(snr * floorS2 / Math.abs(y2AtOneTesla), 0.25d);
    }

    /**
     * The energy and reaction ledger of the coil's phi state at a commanded current (C33's
     * DIFF-7): the reciprocal obligations, stated as computed quantities with their units. Phase
     * and interaction terms are DENSITIES at the coil (the interior response is a plateau over
     * the source region; no effective-volume fiction is invented to integrate them); the
     * magnetic energy is the exact volume integral from the table; the damping dissipation is
     * the density rate at a stated ramp time, going to the apparatus's ordinary thermal
     * reservoir; the reaction load is the phi hill's acceleration on a platform at the stated
     * stand-off — the structure's own obligation, modelled, not waved at.
     *
     * @param ampereTurnsA the commanded current-times-turns, A·turns
     * @param rampTimeS    the sweep's current ramp time, seconds — the q̇ the dissipation is
     *                     evaluated at; positive
     * @param standoffM    the platform's axial stand-off the reaction is stated at, metres; at
     *                     least the reach
     */
    public EnergyLedger ledger(double ampereTurnsA, double rampTimeS, double standoffM) {
        if (!(ampereTurnsA > 0d) || !(rampTimeS > 0d) || !(standoffM >= reachM)) {
            throw new IllegalArgumentException(
                    "the ledger needs a positive current and ramp time and a stand-off at least the reach");
        }
        double se = calibration.emSourceCouplingPerT2();
        double psi = calibration.psiStarM2PerS2();
        double epsilonStar = calibration.epsilonStarJPerM3();
        double qInterior = se * coilProfileT2(0d) * ampereTurnsA * ampereTurnsA;
        double driveInterior = se * b2IntegralT2M3 * ampereTurnsA * ampereTurnsA / regionVolumeM3;
        double step = standoffM / 12d;
        double qRate = (psi / step)
                * (coilProfileT2(standoffM + step) - coilProfileT2(standoffM - step)) * se
                * ampereTurnsA * ampereTurnsA * 0.5d;
        return new EnergyLedger(
                magneticEnergyJ(ampereTurnsA),
                epsilonStar * calibration.potentialW(qInterior),
                -epsilonStar * qInterior * driveInterior,
                2d * epsilonStar * calibration.gamma() * calibration.tauS()
                        * (qInterior / rampTimeS) * (qInterior / rampTimeS),
                -qRate);
    }

    /** The coil's phi ledger at one commanded current. Immutable; see {@link EngineeredCoil#ledger}. */
    public static final class EnergyLedger {
        /** Stored magnetic energy, J — the exact table integral. */
        private final double magneticEnergyJ;
        /** Phi phase energy density at the coil, J/m³: ε* W(q_interior). */
        private final double phaseEnergyDensityJPerM3;
        /** Source interaction energy density at the coil, J/m³: −ε* q_interior J_interior. */
        private final double interactionEnergyDensityJPerM3;
        /** Damping dissipation density rate at the stated ramp, W/m³: 2ε* γ τ q̇², to the
         *  apparatus's thermal reservoir. */
        private final double dampingDissipationDensityWPerM3;
        /** The phi hill's acceleration on a platform at the stated stand-off, m/s² (positive is
         *  up the axis, away from the coil — the hill repels). */
        private final double phiAccelerationMPerS2;

        private EnergyLedger(double magneticEnergyJ, double phaseEnergyDensityJPerM3,
                             double interactionEnergyDensityJPerM3,
                             double dampingDissipationDensityWPerM3,
                             double phiAccelerationMPerS2) {
            this.magneticEnergyJ = magneticEnergyJ;
            this.phaseEnergyDensityJPerM3 = phaseEnergyDensityJPerM3;
            this.interactionEnergyDensityJPerM3 = interactionEnergyDensityJPerM3;
            this.dampingDissipationDensityWPerM3 = dampingDissipationDensityWPerM3;
            this.phiAccelerationMPerS2 = phiAccelerationMPerS2;
        }

        /** Stored magnetic energy, J. */
        public double magneticEnergyJ() {
            return magneticEnergyJ;
        }

        /** Phi phase energy density at the coil, J/m³. */
        public double phaseEnergyDensityJPerM3() {
            return phaseEnergyDensityJPerM3;
        }

        /** Source interaction energy density at the coil, J/m³. */
        public double interactionEnergyDensityJPerM3() {
            return interactionEnergyDensityJPerM3;
        }

        /** Damping dissipation density rate, W/m³, to the apparatus's thermal reservoir. */
        public double dampingDissipationDensityWPerM3() {
            return dampingDissipationDensityWPerM3;
        }

        /** The phi hill's acceleration on the platform, m/s². */
        public double phiAccelerationMPerS2() {
            return phiAccelerationMPerS2;
        }
    }
}
