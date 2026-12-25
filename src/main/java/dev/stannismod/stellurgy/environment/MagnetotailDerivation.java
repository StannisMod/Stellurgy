package dev.stannismod.stellurgy.environment;

import java.util.Optional;

/**
 * Where a body's magnetotail comes from: everything is read off the dipole the body's environment
 * already derived, so the tail and the magnetopause are one model and not two that can disagree.
 *
 * <p><b>The tail's reach</b> — its coherent-region scale {@code L} and event duration {@code tau}
 * — is a two-point power law fitted through two measured anchors: an Earth-like bulk, whose
 * derivation stands its nose at 9.443 Earth radii, maps to a 100-Earth-radius tail whose events
 * live an hour, and a Jupiter-like bulk (318 M⊕, 11.2 R⊕, a 9 840-tick turn, 5.2 AU), whose nose
 * the same derivation stands at 39.31 of its own radii, maps to a 9000-radius tail with three-day
 * events. The two fit constants below solve exactly those two equations; the pinned test re-derives
 * both ends through the public derivation so the constants cannot drift from the anchors they
 * state. Between the anchors the law interpolates and outside them it extrapolates — a coarse
 * parametric shape by design, and
 * no body type is ever consulted: a strongly magnetised moon derives the same tail a giant does.</p>
 *
 * <p><b>The event rate</b> is also a two-point power law of {@code L}, fitted through measured tail
 * recurrence: an Earth-like magnetotail (whose substorm quasiperiod averages about five hours — 4.8
 * substorms a day — while individual events live one hour) to a Jupiter-like tail whose quasiperiodic
 * substorm cycle runs about three days (one event per three days, against a three-day event duration).
 * Fitting both as power laws of the tail's coherent length {@code L} interpolates in the same regime
 * as the length and duration laws without consulting a body type, and the rate times duration ratio
 * ({@code rate · tau}) falls out at 0.2 for Earth and 1.0 for Jupiter. A body's derived tail uses
 * {@link #deriveForBody} (rate from {@code L}, seed from the body's environment seed); callers asking
 * for an explicit schedule (quiet tests, fixed-rate law checks) use {@link #derive} with the rate
 * stated explicitly — no overload picks a rate silently.</p>
 *
 * <p><b>The tail's local field</b> is a fixed fraction of the compressed nose field, measured
 * against Earth's lobes (10–20 nT against a ~70 nT nose); because the nose field is the wind's own
 * pressure balance, the local field is the same order at every body — scale and duration are what
 * grow, not the local jump. <b>The variability</b> is the measured local jump at a dipolarization
 * front (|ΔB| above 4 nT at 42% of fronts) stated relative to the lobe field — the relative lobe
 * amplitude an event adds at envelope peak. <b>The plasma</b> carries
 * Earth-measured sheet and lobe values, blended across the sheet the way the Harris equilibrium
 * blends them; these are real-world anchors from outside this corpus, named here rather than hidden.
 * <b>The sheet's half-thickness and the tail's radius</b> are fixed fractions of the nose, anchored
 * on Earth's sheet (~1.5 R⊕) against its ~9.4 R⊕ nose and on a tail roughly twice as wide as its
 * nose.</p>
 */
public final class MagnetotailDerivation {

    /** μ0 / 4π, in T·m/A — the same coupling constant the dipole's own field uses. */
    private static final double MU0_OVER_4PI = 1e-7d;
    /**
     * The lobe field as a fraction of the compressed nose field. Earth's lobes read 10–20 nT
     * against a ~70 nT nose field; 0.22 sits inside that, and through the stand-off's own pressure
     * balance it is the square root of the fraction of the wind's pressure the lobes carry.
     */
    private static final double LOBE_FIELD_FRACTION_OF_NOSE = 0.22d;
    /**
     * The measured local field jump at a dipolarization front — |ΔB| above 4 nT at 42% of fronts —
     * which is the same order at every body's tail.
     */
    private static final double FRONT_JUMP_T = 4e-9d;

    /**
     * The length law's exponent, fitted through the two anchors the class comment states (the
     * Earth-like and Jupiter-like bulks, through this mod's own dipole derivation and stand-off).
     */
    private static final double LENGTH_EXPONENT = 1.8000057549930246d;
    /** The length law's scale, metres, fitted through the same two anchors. */
    private static final double LENGTH_SCALE_M = 6.329296107917211e-06d;
    /**
     * The event-duration law's exponent over the tail's length, fitted through the same anchors:
     * an hour at the Earth-like tail, three days at the Jupiter-like one.
     */
    private static final double DURATION_EXPONENT = 0.6183975040040746d;
    /** The event-duration law's scale, seconds, fitted through the same two anchors. */
    private static final double DURATION_SCALE_S = 0.01293607405334941d;
    /**
     * The event-rate law's exponent over tail length {@code L}, fitted through two anchors of measured
     * substorm recurrence: 4.8 events/day (mean interval 5 h) at Earth's {@code L = 100 R⊕}, and 1/3
     * events/day (mean interval 3 days, the Jupiter-like quasiperiod) at {@code L = 9000 · 11.2 R⊕}.
     * Negative: a longer, more coherent tail produces fewer, larger reorganisations.
     */
    private static final double RATE_EXPONENT = -0.38567594936287164d;
    /** The event-rate law's scale, events per second, fitted through the same two recurrence anchors. */
    private static final double RATE_SCALE_PER_S = 0.13813337447711585d;

    /** The plasma sheet's half-thickness as a fraction of the nose — Earth's ~1.5 R⊕ on a 9.4 R⊕ nose. */
    private static final double SHEET_THICKNESS_PER_NOSE = 0.16d;
    /** The tail's radius as a fraction of the nose — a tail roughly twice as wide as its nose. */
    private static final double TAIL_RADIUS_PER_NOSE = 2d;

    /** The plasma sheet's density, cm⁻³ — Earth's sheet, measured (0.3–1, midpoint taken). */
    private static final double SHEET_DENSITY_PER_CM3 = 0.5d;
    /** The lobes' density, cm⁻³ — Earth's lobes, measured (0.01–0.1, midpoint taken). */
    private static final double LOBE_DENSITY_PER_CM3 = 0.05d;
    /** The plasma sheet's quiet anti-sunward bursty flow, km/s — Earth's measured flows, a few hundred. */
    private static final double SHEET_FLOW_KM_PER_S = 300d;

    private MagnetotailDerivation() {
    }

    /**
     * Expected events per physical second ({@code s⁻¹}) for a tail whose coherent-region length is
     * {@code lengthM} metres ({@code > 0}). Two-point power law through 4.8 events/day at Earth's
     * {@code L = 100 R⊕} and 1/3 event/day (one per three days) at {@code L = 9000 R_j}.
     */
    public static double eventRatePerSecond(double lengthM) {
        if (!(lengthM > 0d) || Double.isNaN(lengthM) || Double.isInfinite(lengthM)) {
            throw new IllegalArgumentException("tail length must be positive finite metres: " + lengthM);
        }
        return RATE_SCALE_PER_S * Math.pow(lengthM, RATE_EXPONENT);
    }

    /**
     * The tail of a body whose environment already derived {@code dipole}, reading the star's
     * position through {@code sunward} — the tail points away from wherever that law puts the star
     * at the asked tick. The event schedule has the stated rate {@code eventRatePerSecond} (in s⁻¹,
     * {@code >= 0}, finite; 0 is a quiet tail with no events) seeded by {@code eventSeed}, with one
     * environment tick equal to {@code secondsPerTick} physical seconds ({@code > 0}). Empty when
     * the dipole's magnetosphere does not rise above the body's surface (the stand-off is under one
     * radius): a magnetopause underground leaves nothing for a tail to hang from.
     */
    public static Optional<Magnetotail> derive(PlanetaryDipole dipole, CompanionPosition sunward,
                                               long eventSeed, double eventRatePerSecond,
                                               double secondsPerTick) {
        if (dipole == null) {
            throw new IllegalArgumentException("a tail is derived from a body's dipole, which is missing");
        }
        if (sunward == null) {
            throw new IllegalArgumentException("a tail needs the star's position law");
        }
        double noseM = dipole.standoffM();
        if (noseM <= dipole.bodyRadiusM()) {
            return Optional.empty();
        }
        double lengthM = lengthMOfNose(noseM);
        TailEventModel events = TailEventModel.of(eventSeed, eventRatePerSecond,
                DURATION_SCALE_S * Math.pow(lengthM, DURATION_EXPONENT), secondsPerTick);
        return Optional.of(buildTail(dipole, sunward, noseM, lengthM, events));
    }

    /**
     * The tail a body actually has in the world: the same dipole, star position, seed and tick length
     * as the body's environment derivation, with its event rate taken from the tail's own coherent
     * length by {@link #eventRatePerSecond(double)} — one source for the relation between a tail's
     * size and how often it substorms.
     */
    public static Optional<Magnetotail> deriveForBody(PlanetaryDipole dipole, CompanionPosition sunward,
                                                      long eventSeed, double secondsPerTick) {
        if (dipole == null) {
            throw new IllegalArgumentException("a tail is derived from a body's dipole, which is missing");
        }
        if (sunward == null) {
            throw new IllegalArgumentException("a tail needs the star's position law");
        }
        double noseM = dipole.standoffM();
        if (noseM <= dipole.bodyRadiusM()) {
            return Optional.empty();
        }
        double lengthM = lengthMOfNose(noseM);
        double ratePerSecond = eventRatePerSecond(lengthM);
        TailEventModel events = TailEventModel.of(eventSeed, ratePerSecond,
                DURATION_SCALE_S * Math.pow(lengthM, DURATION_EXPONENT), secondsPerTick);
        return Optional.of(buildTail(dipole, sunward, noseM, lengthM, events));
    }

    private static double lengthMOfNose(double noseM) {
        return LENGTH_SCALE_M * Math.pow(noseM, LENGTH_EXPONENT);
    }

    private static Magnetotail buildTail(PlanetaryDipole dipole, CompanionPosition sunward,
                                         double noseM, double lengthM, TailEventModel events) {
        // The nose field is the dipole's own field at the stand-off, doubled by compression — the
        // same Chapman–Ferraro balance that put the stand-off where it is.
        double noseFieldT = 2d * MU0_OVER_4PI * dipole.momentAm2() / (noseM * noseM * noseM);
        double lobeFieldT = LOBE_FIELD_FRACTION_OF_NOSE * noseFieldT;
        double eventDurationS = events.durationS();
        return Magnetotail.of(noseM, lobeFieldT, lengthM, eventDurationS,
                SHEET_THICKNESS_PER_NOSE * noseM, TAIL_RADIUS_PER_NOSE * noseM,
                SHEET_DENSITY_PER_CM3, LOBE_DENSITY_PER_CM3, SHEET_FLOW_KM_PER_S,
                FRONT_JUMP_T / lobeFieldT, sunward, events);
    }
}
