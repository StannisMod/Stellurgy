package dev.stannismod.stellurgy.environment;

/**
 * The universe's calibration of the scalar vacuum degree of freedom — the explicit constants the
 * differential-response law reads (C33's DIFF-4). Every number is an anchor stated with its
 * derivation; none is presented as derived from real gravitation, and none was chosen to force
 * any verdict about strong-field sites.
 *
 * <p><b>The field.</b> A dimensionless coordinate q (zero the unexcited minimum, one the
 * metastable excited minimum) obeys
 * τ²q̈ + 2γτq̇ − ℓ²∇²q + W′(q) = J, with W(q) = q²(1−q)² + δq²(3−2q) and
 * J = s_g K + s_e I + J_matter — K the classical tidal contraction T:T [s⁻⁴], I the Maxwell
 * scalar B² − E²/c² [T²], and J_matter the matter source below. In the adiabatic local regime
 * (ℓ ≪ source scale, τ ≪ event scale) the weak response is Ψ*q = A_g K + A_e I and the residual
 * gradient a gradiometer reads is y = A_g X_g + A_e X_e, the −n n second derivatives of K and I.
 * The truncated source list — E·B, plasma-dependent coefficients, nonlocal corrections — is a
 * named omission, an hypothesis to test, never an effect disproved.</p>
 *
 * <p><b>The anchors of {@link #UNIVERSE}.</b>
 * <ul>
 * <li>τ = 3.6 s — one tick of the environment chain's day-based clock (one game day is one
 * Earth day): the field tracks its sources within one tick, and no measurement in this game
 * resolves faster. With ℓ this fixes c_phi.</li>
 * <li>ℓ = 1e6 m — one decade under the home tail's sheet half-thickness (9.626e6 m), so the
 * nonlocal correction at the sheet, (ℓ/δ)², is about one percent; the screening length
 * λ = ℓ/√m = 5.77e5 m.</li>
 * <li>c_phi = ℓ/τ = 2.778e5 m/s — equal to v_min, the baseline hyperdrive speed of one million
 * blocks per 3.6 s tick. This is the one-field-constant consistency obligation (C25's HYPER-28:
 * one constant sets v_min, wake loudness and c_phi): c_phi ≈ v_min is checked, not
 * independently retuned. c_phi·3.6 s = 1e6 m to 1e-9.</li>
 * <li>γ = 0.05 — the undriven relaxation e-folds in τ/γ = 72 s (20 ticks), and the driven
 * quasi-static error at the home tail's flap frequency (T = 3600 s) is 2γωτ/m = 2.1e-4: the
 * damping is slow enough to dissipate and fast enough to follow. Dissipation goes to the
 * apparatus's ordinary thermal reservoir; γ is never inferred from gradiometer noise.</li>
 * <li>δ = 1/6 — W″(0) = 3 and W″(1) = 1: the excited minimum's curvature is of the ground's
 * order, the normalization that keeps both branches of the polynomial meaningful.</li>
 * <li>A_g = 7.4e20 m² s² — the saddle's axial X_g (−1.357e-33 s⁻⁴ m⁻² at the Earth/Moon
 * force-zero) reads y = −1.004e-12 s⁻², three times the one-hour floor: the gravitational term
 * sits inside the instrument window at the archetype site.</li>
 * <li>A_e = 1.9e17 m² s⁻² T⁻² — the home tail's sheet-centre X_e (−5.25e-30 T² m⁻²) reads
 * y = −9.98e-13 s⁻², likewise three times the floor.</li>
 * <li>Ψ* = 5.4137079609505e13 m² s² — from the fold anchor: the homogeneous electromagnetic-only
 * branch folds at B = 6 mT, so Ψ* = m A_e B²fold/J₊. The check: Ψ*∕c² = 6.0e-4, a weak-field
 * metric perturbation at the fold, small as a weak-field number should be.</li>
 * <li>ε* = 85.9436692696235 J/m³ — the excited phase's energy density at the fold equals the
 * magnetic energy density there (ε*·δ = B²fold/2µ₀); the interaction energy at the fold
 * (ε* q₋ J₊ = 9.21 J/m³) is the same order as the magnetic 14.3 J/m³, so the energy ledger
 * closes without an unexplained surplus.</li>
 * </ul></p>
 *
 * <p><b>The weak-scale degeneracy</b> (C33's DIFF-5). Replacing (Ψ*, s_g, s_e) by (hΨ*, s_g/h,
 * s_e/h) leaves A_g and A_e — and every linear reading — exactly unchanged, while the
 * homogeneous fold field scales by √h and the first nonlinear correction to an engineered
 * source's reading scales by 1/h. A counterfactual calibration built this way demonstrates the
 * degeneracy exactly, and only a nonlinear measurement breaks it: more identical weak records
 * never can.</p>
 *
 * <p><b>The matter source and its domain.</b> J_matter = −ρ Ψ*∕ε* for prescribed nonrelativistic
 * density ρ. Under these anchors Ψ*∕ε* = 6.30e11 m³/kg, so any bulk density drives |J_matter|
 * far past the fold source (water already gives 6.3e14 against J₊ = 0.379): bulk matter is
 * outside the weak branch, full stop. The term is therefore a statement about the density AT the
 * sample point — zero at the vacuum points the natural sites and the apparatus's interior
 * readings are taken at — and the apparatus enters the observable chain through its classical
 * tidal projection instead (C33's DIFF-6). The domain boundary is stated, not argued away.</p>
 *
 * <p>Immutable. Where each constant lives: all of them are world constants of the vacuum, the
 * same in every save and not tunable per server or per body — they are stated here and nowhere
 * else, which is what keeps one law answering every site.</p>
 */
public final class VacuumCalibration {

    /**
     * The universe this mod runs: every anchor above, stated once. A static reference to a
     * genuinely immutable object, written once at class initialisation and only read.
     */
    public static final VacuumCalibration UNIVERSE = of(
            3.6d, 1e6d, 0.05d, 1d / 6d,
            7.4e20d, 1.9e17d,
            5.413707960950529e13d, 85.94366926962348d);

    private final double tauS;
    private final double ellM;
    private final double gamma;
    private final double delta;
    private final double aGM2S2;
    private final double aEM2S2T2;
    private final double psiStarM2PerS2;
    private final double epsilonStarJPerM3;

    private VacuumCalibration(double tauS, double ellM, double gamma, double delta, double aGM2S2,
                              double aEM2S2T2, double psiStarM2PerS2, double epsilonStarJPerM3) {
        this.tauS = tauS;
        this.ellM = ellM;
        this.gamma = gamma;
        this.delta = delta;
        this.aGM2S2 = aGM2S2;
        this.aEM2S2T2 = aEM2S2T2;
        this.psiStarM2PerS2 = psiStarM2PerS2;
        this.epsilonStarJPerM3 = epsilonStarJPerM3;
    }

    /**
     * A calibration stated by its physical constants. The counterfactual way to build one —
     * scaling Ψ* and ε* together with A_g, A_e fixed — is exactly the weak-scale degeneracy
     * demonstration and is legal here on purpose.
     *
     * @param tauS              the field's relaxation time τ, seconds; positive
     * @param ellM              the nonlocal length ℓ, metres; positive
     * @param gamma             the damping γ, dimensionless; non-negative
     * @param delta             the potential's mixing δ, dimensionless; in (0, 1/3) — the domain
     *                          where both minima of W exist and are curved
     * @param aGM2S2            the gravitational response amplitude A_g, m² s²; non-negative
     * @param aEM2S2T2          the electromagnetic response amplitude A_e, m² s⁻² T⁻²;
     *                          non-negative
     * @param psiStarM2PerS2    the field-to-metric scale Ψ*, m²/s²; positive
     * @param epsilonStarJPerM3 the energy-density scale ε*, J/m³; positive
     */
    public static VacuumCalibration of(double tauS, double ellM, double gamma, double delta,
                                       double aGM2S2, double aEM2S2T2,
                                       double psiStarM2PerS2, double epsilonStarJPerM3) {
        if (!(tauS > 0d) || !(ellM > 0d) || !(gamma >= 0d) || !(delta > 0d) || !(delta < 1d / 3d)
                || !(aGM2S2 >= 0d) || !(aEM2S2T2 >= 0d)
                || !(psiStarM2PerS2 > 0d) || !(epsilonStarJPerM3 > 0d)) {
            throw new IllegalArgumentException("a calibration needs positive tau, ell, Psi*, epsilon*;"
                    + " non-negative gamma and response amplitudes; and delta in (0, 1/3)");
        }
        return new VacuumCalibration(tauS, ellM, gamma, delta, aGM2S2, aEM2S2T2,
                psiStarM2PerS2, epsilonStarJPerM3);
    }

    /** The relaxation time τ, seconds. */
    public double tauS() {
        return tauS;
    }

    /** The nonlocal length ℓ, metres. */
    public double ellM() {
        return ellM;
    }

    /** The damping γ, dimensionless. Dissipation goes to the apparatus's thermal reservoir. */
    public double gamma() {
        return gamma;
    }

    /** The potential's mixing δ, dimensionless. */
    public double delta() {
        return delta;
    }

    /** The gravitational response amplitude A_g, m² s². */
    public double aGM2S2() {
        return aGM2S2;
    }

    /** The electromagnetic response amplitude A_e, m² s⁻² T⁻². */
    public double aEM2S2T2() {
        return aEM2S2T2;
    }

    /** The field-to-metric scale Ψ*, m²/s². */
    public double psiStarM2PerS2() {
        return psiStarM2PerS2;
    }

    /** The energy-density scale ε*, J/m³. */
    public double epsilonStarJPerM3() {
        return epsilonStarJPerM3;
    }

    /** c_phi = ℓ/τ, m/s. */
    public double cPhiMPerS() {
        return ellM / tauS;
    }

    /**
     * The screening length λ = ℓ/√m, metres — the range over which the static response of a
     * localized source decays.
     */
    public double screeningLengthM() {
        return ellM / Math.sqrt(linearResponseRate());
    }

    /**
     * The ground branch's linear restoring rate m = W″(0) = 2 + 6δ, dimensionless: the rate the
     * weak response Ψ*q = (m/… )·J divides by.
     */
    public double linearResponseRate() {
        return 2d + 6d * delta;
    }

    /**
     * The quadratic rate a = 6 + 6δ of the W′ expansion (W′(q) = m q − a q² + 4 q³),
     * dimensionless — the first nonlinear coefficient an engineered-source sweep resolves.
     */
    public double quadraticResponseRate() {
        return 6d + 6d * delta;
    }

    /**
     * The electromagnetic source coupling s_e = m A_e/Ψ*, T⁻²: the coefficient turning a Maxwell
     * scalar into the dimensionless drive J.
     */
    public double emSourceCouplingPerT2() {
        return linearResponseRate() * aEM2S2T2 / psiStarM2PerS2;
    }

    /**
     * The tidal source coupling s_g = m A_g/Ψ*, s⁴: the coefficient turning a tidal contraction
     * into the dimensionless drive J.
     */
    public double tidalSourceCouplingS4() {
        return linearResponseRate() * aGM2S2 / psiStarM2PerS2;
    }

    /** W(q) = q²(1−q)² + δq²(3−2q), dimensionless. */
    public double potentialW(double q) {
        double oneMinusQ = 1d - q;
        return q * q * oneMinusQ * oneMinusQ + delta * q * q * (3d - 2d * q);
    }

    /** W′(q) = 2q(1−q)(1−2q+3δ) = m q − a q² + 4 q³, dimensionless. */
    public double dPotentialW(double q) {
        return linearResponseRate() * q - quadraticResponseRate() * q * q + 4d * q * q * q;
    }

    /** W″(q) = m − 2a q + 12 q², dimensionless. */
    public double d2PotentialW(double q) {
        return linearResponseRate() - 2d * quadraticResponseRate() * q + 12d * q * q;
    }

    /**
     * The ground branch's fold amplitude q₋ — the lower spinodal, where W″ vanishes and the
     * ground branch ends: (a − √(a²−12m))/12. Always real (a² − 12m = 12 + 36δ² &gt; 0).
     */
    public double qFold() {
        double a = quadraticResponseRate();
        return (a - Math.sqrt(a * a - 12d * linearResponseRate())) / 12d;
    }

    /**
     * The fold source J₊ = W′(q₋), dimensionless: the drive at which the homogeneous ground
     * branch is destroyed. For the universe's δ = 1/6 this is 0.3790378 at q₋ = 0.2828707.
     */
    public double foldSourceJ() {
        return dPotentialW(qFold());
    }

    /**
     * The homogeneous electromagnetic-only fold field, tesla: the uniform B whose Maxwell scalar
     * drives J to J₊, √(J₊ Ψ*∕(m A_e)). This is the fold ANCHOR — the quantity the calibration
     * fixes Ψ* from — and a property of the homogeneous branch only: a compact source of the
     * same field is retarded-suppressed by (source size/ℓ)² and never approaches the fold at any
     * attainable current. Returns 0 when A_e is 0 (no electromagnetic coupling: no fold field to
     * state).
     */
    public double homogeneousFoldFieldT() {
        if (!(aEM2S2T2 > 0d)) {
            return 0d;
        }
        return Math.sqrt(foldSourceJ() * psiStarM2PerS2
                / (linearResponseRate() * aEM2S2T2));
    }

    /**
     * The ground-branch amplitude q for a stated dimensionless drive, by bisection on
     * W′(q) = J over [0, q₋) — the adiabatic root, the profile an engineered-source sweep
     * measures. The branch is monotone there, so the bisection is exact to machine precision in
     * 80 halvings.
     *
     * @param sourceJ the dimensionless drive J; must lie in [0, J₊) — below zero q leaves the
     *                coordinate's range, and at or past the fold the ground branch no longer
     *                exists and the response is dynamic, not algebraic: the crossing is an event
     *                the adiabatic root cannot represent, and this method refuses it rather than
     *                return a smooth stand-in past a destruction
     */
    public double groundBranchQ(double sourceJ) {
        if (!(sourceJ >= 0d) || !(sourceJ < foldSourceJ())) {
            throw new IllegalArgumentException(
                    "the ground branch exists for drives in [0, J_fold); past the fold the response is dynamic");
        }
        double lo = 0d;
        double hi = qFold();
        for (int i = 0; i < 80; i++) {
            double mid = 0.5d * (lo + hi);
            if (dPotentialW(mid) < sourceJ) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        return 0.5d * (lo + hi);
    }
}
