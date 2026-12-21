package dev.stannismod.stellurgy.environment;

import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.util.Optional;

/**
 * The differential-response law (C33's DIFF-1): ONE law for every site, never one per placement.
 * It predicts what a gradiometer reads — the residual gradient along an axis n after the
 * classical tidal projection is subtracted — from the environment a sampler reports and the
 * apparatus the caller stated.
 *
 * <p><b>The law.</b> The weak response of the vacuum degree of freedom is
 * Ψ*q = A_g K + A_e I with K = T:T (the tidal contraction) and I = B² − E²/c² (the Maxwell
 * scalar; the providers of this generation report quasi-static magnetic fields only, so E ≡ 0
 * and I = B² — the electric term is carried in the form, not yet in a provider). The reading is
 * y = A_g X_g + A_e X_e with X_g = −n n ∂²K and X_e = −n n ∂²I, the projections computed here as
 * central second differences of K and I over a caller-stated step. Three samples serve both
 * terms. The omitted sources — E·B, plasma-dependent coefficients, nonlocal corrections — are
 * named hypotheses to test, never effects disproved; the reading carries the regime ratios so
 * the caller judges where the algebraic form applies.</p>
 *
 * <p><b>The two regimes.</b> A source of scale L ≫ ℓ (a tail's sheet, a saddle's tidal field)
 * is read through the algebraic relation above. A compact source (an engineered coil, of scale
 * ≪ ℓ) is read through the retarded operator instead: its response is the Green convolution of
 * its source region, suppressed by its compactness — the SAME law, one operator, two limits,
 * decided by the nonlocal ratio the reading itself carries. The two overloads are the two
 * limits, not two laws.</p>
 *
 * <p><b>The matter source.</b> J_matter = −ρ Ψ*∕ε* is a term of the forward model, stated in the
 * calibration's javadoc with its domain: bulk density is far outside the weak branch, the term
 * is a statement about the density at the sample point (zero at the vacuum points the natural
 * sites read at), and the apparatus enters the observable chain through its classical tidal
 * projection — the systematic this law computes and the reduction subtracts (C33's DIFF-6).</p>
 *
 * <p><b>The controls.</b> A reading is taken under one {@link ControlConfiguration}; the natural
 * overload takes NOMINAL and FIELD_OFF (the ambient-field nulling — y(NOMINAL) − y(FIELD_OFF) is
 * exactly A_e X_e, the electromagnetic term isolated) and refuses the two engineered-source
 * configurations. The coil overload takes all four; the linear parts of its readings satisfy
 * y(N) + y(REVERSED) = 2(y(FIELD_OFF) + y(DUMMY)) exactly — the cross term with the ambient
 * cancels in the sum — while the nonlinear parts mix, which is not a defect but the measurable
 * nonlinearity itself: the sweep separates the linear (∝ current²) and nonlinear (∝ current⁴)
 * parts by taking readings at two currents, the same reduction the measured sweep performs.</p>
 *
 * <p>A reading is five sampler queries at most (three along the step, one at the next tick for
 * the temporal ratio, one at the coil's centre for the ambient cross term) — a point query,
 * never a simulation; unobserved space acquires no ticking state or grid. Immutable after
 * construction; the sampler is read, never stored.</p>
 */
public final class DifferentialResponse {

    private final VacuumCalibration calibration;
    private final double secondsPerTick;
    private final ApparatusMass[] apparatus;

    private DifferentialResponse(VacuumCalibration calibration, double secondsPerTick,
                                 ApparatusMass[] apparatus) {
        this.calibration = calibration;
        this.secondsPerTick = secondsPerTick;
        this.apparatus = apparatus;
    }

    /**
     * The law over one calibration, one clock and one apparatus statement.
     *
     * @param calibration    the universe calibration
     * @param secondsPerTick the sampler chain's tick length in seconds, stated explicitly — the
     *                       tick is conventional (the environment chain's day-based clock is
     *                       3.6 s; other chains tick differently) and the law never guesses it
     * @param apparatus      the apparatus's point masses, whose classical tidal projection is
     *                       the reading's matter systematic; empty states no masses, and
     *                       whatever is not stated is not modelled
     */
    public static DifferentialResponse of(VacuumCalibration calibration, double secondsPerTick,
                                          ApparatusMass... apparatus) {
        if (calibration == null || !(secondsPerTick > 0d)) {
            throw new IllegalArgumentException("the law needs a calibration and a positive tick length");
        }
        for (ApparatusMass mass : apparatus) {
            if (mass == null) {
                throw new IllegalArgumentException("an apparatus component may not be null");
            }
        }
        return new DifferentialResponse(calibration, secondsPerTick, apparatus.clone());
    }

    /**
     * A reading at a natural site: the algebraic regime's prediction at {@code positionM},
     * {@code tick}, along {@code n}, from three samples straddling the point.
     *
     * @param sampler  the environment to read — the truth chain or the knowledge model, the same
     *                 law for both
     * @param positionM the point to read, metres in the sampler's frame
     * @param tick      the moment, in the sampler chain's clock
     * @param n         the reading axis, in the sampler's frame; any nonzero vector, normalised
     *                  here — reversing it does not reverse a tensor projection
     * @param stepM     the second-difference step, metres; the caller's discretisation choice
     *                  (10 km holds the saddle's and the sheet's discretisation under 1e-6
     *                  relative)
     * @param control   NOMINAL, or FIELD_OFF to null the ambient field over the apparatus and
     *                  isolate the electromagnetic term exactly
     */
    public DifferentialReading reading(EnvironmentSampler sampler, Vector3dc positionM, long tick,
                                        Vector3dc n, double stepM, ControlConfiguration control) {
        if (sampler == null || positionM == null || n == null || !(stepM > 0d)) {
            throw new IllegalArgumentException(
                    "a reading needs a sampler, a position, an axis and a positive step");
        }
        if (control == ControlConfiguration.REVERSED_CURRENT || control == ControlConfiguration.DUMMY_LOAD) {
            throw new IllegalArgumentException(
                    "the natural placements have no current to reverse and no load to dummy;"
                            + " the engineered-source overload takes those controls");
        }
        Vector3d nHat = new Vector3d(n).normalize();
        LocalEnvironment minus = sampler.sample(new Vector3d(positionM).fma(-stepM, nHat), tick);
        LocalEnvironment at = sampler.sample(new Vector3d(positionM), tick);
        LocalEnvironment plus = sampler.sample(new Vector3d(positionM).fma(stepM, nHat), tick);
        double kMinus = tidalK(minus);
        double kAt = tidalK(at);
        double kPlus = tidalK(plus);
        double xG = -(kPlus - 2d * kAt + kMinus) / (stepM * stepM);
        double iMinus = maxwellI(minus, control);
        double iAt = maxwellI(at, control);
        double iPlus = maxwellI(plus, control);
        double xE = -(iPlus - 2d * iAt + iMinus) / (stepM * stepM);
        double yPhi = calibration.aGM2S2() * xG + calibration.aEM2S2T2() * xE;
        double matter = matterSystematic(nHat);
        double nonlocal = calibration.ellM() / sourceScaleM(at, xG, kAt, xE, iAt);
        double temporal = calibration.tauS() / eventScaleS(sampler, new Vector3d(positionM), tick, at, kAt);
        return DifferentialReading.of(xG, xE, yPhi, matter, nonlocal, temporal, control);
    }

    /**
     * A reading of an engineered source: the retarded regime's prediction for {@code coil} at
     * {@code ampereTurnsA}, read by a gradiometer on the coil's axis at {@code standoffM} from
     * the coil's centre. The ambient field the laboratory supplies enters through its axial
     * component at the coil's centre (the cross term's coupling) and through the site's own
     * curvature projections at the gradiometer.
     *
     * @param coil          the engineered source, built on the same calibration as this law
     * @param lab           the laboratory's environment sampler
     * @param coilCentreM   the coil's centre, metres in the sampler's frame
     * @param axisM         the coil's axis, any nonzero vector in the sampler's frame,
     *                      normalised here; the gradiometer sits at centre + standoff·axis
     * @param standoffM     the gradiometer's axial stand-off, metres; at least the coil's reach
     *                      — outside the source region, where the on-axis reduction's transverse
     *                      relation holds
     * @param tick          the moment, in the sampler chain's clock
     * @param n             the reading axis, in the sampler's frame; any nonzero vector
     * @param stepM         the second-difference step for the site's curvature projections,
     *                       metres
     * @param ampereTurnsA  the commanded current-times-turns, A·turns; its sign is the
     *                      configuration's (reversed under REVERSED_CURRENT)
     * @param control       any of the four configurations
     */
    public DifferentialReading reading(EngineeredCoil coil, EnvironmentSampler lab,
                                       Vector3dc coilCentreM, Vector3dc axisM, double standoffM,
                                       long tick, Vector3dc n, double stepM, double ampereTurnsA,
                                       ControlConfiguration control) {
        if (coil == null || lab == null || coilCentreM == null || axisM == null || n == null
                || !(standoffM >= coil.reachM()) || !(stepM > 0d)) {
            throw new IllegalArgumentException(
                    "a coil reading needs a coil, a lab sampler, a centre, an axis, a stand-off at least"
                            + " the coil's reach, a reading axis and a positive step");
        }
        Vector3d axisHat = new Vector3d(axisM).normalize();
        Vector3d nHat = new Vector3d(n).normalize();
        Vector3d gradiometer = new Vector3d(coilCentreM).fma(standoffM, axisHat);
        // The site's curvature projections and the apparatus systematic, exactly as at a natural
        // site — one law, one reading type.
        DifferentialReading site = reading(lab, gradiometer, tick, nHat, stepM,
                control == ControlConfiguration.FIELD_OFF ? ControlConfiguration.FIELD_OFF
                        : ControlConfiguration.NOMINAL);
        // The ambient field at the coil's centre: the cross term's coupling. Absent means none.
        LocalEnvironment atCoil = lab.sample(new Vector3d(coilCentreM), tick);
        double bEnvAxis = 0d;
        Optional<org.joml.Vector3dc> ambient = atCoil.magneticField();
        if (ambient.isPresent() && control != ControlConfiguration.FIELD_OFF) {
            bEnvAxis = new Vector3d(ambient.get()).dot(axisHat);
        }
        double ni = control == ControlConfiguration.REVERSED_CURRENT ? -ampereTurnsA : ampereTurnsA;
        boolean coilOn = control != ControlConfiguration.DUMMY_LOAD;
        boolean crossOn = control == ControlConfiguration.NOMINAL || control == ControlConfiguration.REVERSED_CURRENT;
        boolean boxOn = crossOn || control == ControlConfiguration.DUMMY_LOAD;
        double se = calibration.emSourceCouplingPerT2();
        // The retarded response on the axis: linear superposition of the three source shapes
        // (each a T²-scaled drive, folded by s_e into the dimensionless q), plus the first
        // nonlinear correction (a/m) q_interior q — see the coil's javadoc.
        double step = standoffM / 12d;
        double[] q = new double[3];
        for (int i = 0; i < 3; i++) {
            double z = standoffM + (i - 1) * step;
            double qLinear = se * ((coilOn ? coil.coilProfileT2(z) * ni * ni : 0d)
                    + (crossOn ? 2d * bEnvAxis * ni * coil.crossProfileT(z) : 0d)
                    + (boxOn ? bEnvAxis * bEnvAxis * coil.boxProfile(z) : 0d));
            double qInterior = se * ((coilOn ? coil.coilProfileT2(0d) * ni * ni : 0d)
                    + (crossOn ? 2d * bEnvAxis * ni * coil.crossProfileT(0d) : 0d)
                    + (boxOn ? bEnvAxis * bEnvAxis * coil.boxProfile(0d) : 0d));
            q[i] = qLinear * (1d + calibration.quadraticResponseRate()
                    / calibration.linearResponseRate() * qInterior);
        }
        double qZZ = (q[2] - 2d * q[1] + q[0]) / (step * step);
        // The transverse curvature from the vacuum Yukawa relation, valid outside the source
        // region — the stand-off domain's whole point.
        double qRhoRho = (calibration.linearResponseRate() * q[1]
                / (calibration.ellM() * calibration.ellM()) - qZZ) / 2d;
        double nAxis = nHat.dot(axisHat);
        // The site's GRAVITATIONAL term joins the retarded response — a different source, no
        // overlap. The site's electromagnetic term does not: the ambient's phi response is the
        // region's retarded treatment's business (the box term above), and adding the algebraic
        // A_e X_e on top of it would count one source twice.
        double yPhi = -calibration.psiStarM2PerS2()
                * (nAxis * nAxis * qZZ + (1d - nAxis * nAxis) * qRhoRho)
                + calibration.aGM2S2() * site.xGS4PerM2();
        // The coil's own scale joins the site's in the nonlocal statement: a compact source
        // states the retarded regime it is in.
        double sourceScale = Math.min(site.nonlocalRatio() == 0d
                ? Double.POSITIVE_INFINITY : calibration.ellM() / site.nonlocalRatio(), coil.radiusM());
        double nonlocal = calibration.ellM() / sourceScale;
        return DifferentialReading.of(site.xGS4PerM2(), site.xET2PerM2(), yPhi,
                site.matterSystematicS2(), nonlocal, site.temporalRatio(), control);
    }

    /** The tidal contraction K = T:T at one sample, s⁻⁴; refuses a sample without the gravity
     *  member — a site the mass chain does not name has no reading to predict. */
    private double tidalK(LocalEnvironment environment) {
        Optional<LocalGravity> gravity = environment.gravity();
        if (!gravity.isPresent()) {
            throw new IllegalArgumentException(
                    "the differential reading needs the gravity member at every sample;"
                            + " the provider chain named no mass there");
        }
        double gradient = gravity.get().tidalGradientMagnitude();
        return gradient * gradient;
    }

    /** The Maxwell scalar I = B² at one sample, T²; under FIELD_OFF the ambient field is nulled
     *  over the apparatus and the electromagnetic source is zero. An absent magnetic field is
     *  the fact that there is none — B = 0 — not a stand-in. */
    private double maxwellI(LocalEnvironment environment, ControlConfiguration control) {
        if (control == ControlConfiguration.FIELD_OFF) {
            return 0d;
        }
        Optional<Vector3dc> field = environment.magneticField();
        return field.isPresent() ? field.get().lengthSquared() : 0d;
    }

    /** The classical tidal projection of the stated apparatus masses along the reading axis,
     *  s⁻²: Σ G m (3(n·d̂)²−1)/d³ — G stated locally, the universal constant, not a project
     *  decision. */
    private double matterSystematic(Vector3d nHat) {
        double g = 6.674e-11d;
        double sum = 0d;
        for (ApparatusMass mass : apparatus) {
            Vector3d offset = new Vector3d(mass.offsetM());
            double d = offset.length();
            double nDotDHat = nHat.dot(offset) / d;
            sum += mass.massKg() * (3d * nDotDHat * nDotDHat - 1d) / (d * d * d);
        }
        return g * sum;
    }

    /**
     * The tightest source scale the sample reveals, metres: the tail member's stated sheet
     * half-thickness where a member is present — the provider NAMING its source's scale — and,
     * where no member names one, the curvature inferences √(value/|curvature|) for the K and I
     * channels. The inference is a fallback on purpose, never a min against the named scale: at
     * the home sheet the total-field scalar carries the dipole's background magnitude while the
     * curvature is the sheet's own, and the inferred I-scale comes out a decade under the member's
     * δ — polluted by a component that contributes magnitude without curvature, which is exactly
     * the case the named scale exists to answer. +∞ when nothing curvatures and no member is
     * present — the reading's nonlocal ratio is then 0, which is the correction it would receive
     * being zero.
     */
    private double sourceScaleM(LocalEnvironment at, double xG, double kAt, double xE, double iAt) {
        double scale = Double.POSITIVE_INFINITY;
        Optional<LocalMagnetotail> tail = at.magnetotail();
        if (tail.isPresent()) {
            scale = tail.get().sheetHalfThicknessM();
        } else if (xE != 0d && iAt > 0d) {
            scale = Math.min(scale, Math.sqrt(iAt / Math.abs(xE)));
        }
        if (xG != 0d && kAt > 0d) {
            scale = Math.min(scale, Math.sqrt(kAt / Math.abs(xG)));
        }
        return scale;
    }

    /**
     * The fastest event scale the sample reveals, seconds: the tail's stated event duration when
     * present, and the tidal field's own evolution between this tick and the next (K at the same
     * point one tick on, over the stated tick length). +∞ when nothing evolves — the temporal
     * ratio is 0: the sources the model knows are static.
     */
    private double eventScaleS(EnvironmentSampler sampler, Vector3dc positionM, long tick,
                               LocalEnvironment at, double kAt) {
        double event = Double.POSITIVE_INFINITY;
        Optional<LocalMagnetotail> tail = at.magnetotail();
        if (tail.isPresent()) {
            event = Math.min(event, tail.get().eventDurationS());
        }
        LocalEnvironment next = sampler.sample(positionM, tick + 1L);
        Optional<LocalGravity> nextGravity = next.gravity();
        if (nextGravity.isPresent() && kAt > 0d) {
            double kNext = nextGravity.get().tidalGradientMagnitude();
            kNext *= kNext;
            if (kNext != kAt) {
                event = Math.min(event, kAt * secondsPerTick / Math.abs(kNext - kAt));
            }
        }
        return event;
    }
}
