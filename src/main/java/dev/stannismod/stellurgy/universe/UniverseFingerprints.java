package dev.stannismod.stellurgy.universe;

import dev.stannismod.stellurgy.api.dimension.solar.StellarBody;
import dev.stannismod.stellurgy.space.GalacticCoord;

/**
 * The identity of a world model, taken by MEASURING it — the fingerprint family a save's stamp is
 * compared against (universe-model.md &sect;7). Each measurer runs fixed inputs through the real
 * implementation and hashes the answers, so it works for any implementation and catches an internal
 * constant that moved while whatever list it publishes stayed the same.
 *
 * <p>Three measurers, three subjects: the metric and expansion ({@link #lawsFingerprintOf}), the body
 * derivation ({@link #derivationFingerprintOf}), and the pack's {@code <galaxyGen>} configuration
 * ({@link #fingerprintOf}). The save stores what it was made under; the load re-measures what this
 * build ships and refuses a mismatch — the refusal and its remedies live where the stamp is compared,
 * on the store.</p>
 */
public final class UniverseFingerprints {

    private UniverseFingerprints() {
    }

    /**
     * The identity of a set of laws, taken by MEASURING them rather than by listing their constants.
     *
     * <p>Fixed inputs through every conversion, plus the expansion at fixed ticks, hashed. Two reasons
     * it is done this way. It works for any implementation, so a schema version 2 with its own metric
     * needs no fingerprinting code of its own. And it catches what a declaration cannot: an
     * implementation whose internal constant moved while whatever list it publishes stayed the same.
     */
    public static String lawsFingerprintOf(IUniverseLaws laws) {
        StringBuilder sb = new StringBuilder(256);
        sb.append("laws1;");
        double[] lightYears = {0.1d, 1d, 4.23d, 100d, 50_000d};
        for (double ly : lightYears) {
            sb.append(laws.cellsForLightYears(ly)).append(',').append(laws.cellsAt(ly)).append(';');
        }
        long[] cells = {1L, 1_000_000L, 5_002_361L};
        for (long c : cells) {
            sb.append(Fingerprint.bits(laws.lightYearsForCells(c))).append(',')
                    .append(Fingerprint.bits(laws.orbitUnitsForCells(c))).append(',')
                    .append(laws.seatMarginCells(c)).append(';');
        }
        sb.append(Fingerprint.bits(laws.lightYearsPerTick(1d))).append(';');
        sb.append(laws.cellsForOrbitUnits(1d)).append(';');
        sb.append(Fingerprint.bits(laws.retinueReachLy(1d))).append(';');
        for (long tick : new long[]{0L, 24_000L, 24_000_000L}) {
            sb.append(Fingerprint.bits(laws.scaleFactorAt(tick))).append(';');
        }
        sb.append(laws.driftHorizonTicks());
        return Fingerprint.hex16(sb.toString());
    }

    /**
     * What a version's BODY DERIVATION answers, measured the same way its laws are: fixed inputs
     * through the real implementation, hashed.
     *
     * <p><b>Why this exists.</b> {@link #lawsFingerprintOf} measures {@code IUniverseLaws} — cells,
     * light years, orbit units, the drift horizon. A {@link UniverseSchema} has TWO halves, and a
     * world's BODIES come through the other one: {@code generator(config)}, which reaches
     * {@code IBodyDerivation}. So a version whose planets were re-derived — a different pressure, a
     * different type, a different temperature — left the laws fingerprint byte-identical, and the
     * guard built to refuse "a released schema edited in place" had nothing to say about the edit
     * that actually happened.</p>
     *
     * <p>Rogue derivation is the probe because it needs no star: it exercises radius, mass, gravity,
     * pressure, temperature, type and terrain from a seed and a cell alone, which is the whole of
     * what moved. The residual-temperature and metallicity laws are added because they are pure and
     * cheap and a change to either moves every world.</p>
     */
    public static String derivationFingerprintOf(IBodyDerivation derivation) {
        // The probe's own report sink: what it derives is not this galaxy's, so neither are its reports.
        ReportOnce probeReports = new ReportOnce();
        StringBuilder sb = new StringBuilder(256);
        sb.append("derive1;");
        long[] seeds = {1L, 987654321L};
        long[] cells = {0L, 5_002_361L};
        for (long seed : seeds) {
            for (long cell : cells) {
                GalacticCoord at = GalacticCoord.ofSectorLocal(cell, -cell, cell / 2L, 0, 0, 0);
                sb.append(Fingerprint.bits(derivation.metallicityOf(seed, at))).append(',');
                for (int variant = 0; variant < 3; variant++) {
                    for (double giantFraction : new double[]{0.0d, 1.0d}) {
                        BodyProfile p = derivation.deriveRogue(seed, at, variant, giantFraction, probeReports);
                        sb.append(p.typeName()).append(',')
                                .append(Fingerprint.bits(p.massEarths())).append(',')
                                .append(Fingerprint.bits(p.radiusEarths())).append(',')
                                .append(p.gravityPercent()).append(',')
                                .append(p.pressure()).append(',')
                                .append(p.temperatureKelvin()).append(',')
                                .append(p.hasOxygen()).append(',')
                                .append(p.tidallyLocked()).append(',')
                                .append(p.hasRings()).append(';');
                    }
                }
            }
        }
        for (double[] body : new double[][]{{1.0d, 1.0d}, {318.0d, 11.0d}, {0.1d, 0.3d}}) {
            sb.append(derivation.residualTemperature(body[0], body[1])).append(';');
        }
        // A BOUND body as well as a rogue one. The rogue path takes its temperature from
        // `residualTemperature` and never touches the greenhouse correlation, so a probe made only of
        // rogues would leave the whole star-warmed half of the derivation unmeasured — which is the
        // same mistake one level down as measuring `laws()` and calling it the schema.
        StellarBody sun = new StellarBody();
        sun.setTemperature(5778);
        sun.setSize(1.0f);
        sun.setMass(1.0f);
        for (int orbit : new int[]{25, 100, 400, 1600}) {
            sb.append(derivation.bareTemperature(sun, orbit)).append(',')
                    .append(derivation.tidallyLockedAt(sun, orbit)).append(';');
            BodyProfile p = derivation.derive(4242L, GalacticCoord.ORIGIN,
                    GalacticCoord.ofSectorLocal(7L, 7L, 7L, 0, 0, 0), 0, sun, false, orbit, probeReports);
            sb.append(p.typeName()).append(',')
                    .append(p.pressure()).append(',')
                    .append(p.temperatureKelvin()).append(',')
                    .append(p.hasOxygen()).append(';');
        }
        sb.append(derivation.referenceDistance(sun)).append(';')
                .append(Fingerprint.bits(derivation.innerOrbit(sun))).append(',')
                .append(Fingerprint.bits(derivation.outerOrbit(sun))).append(';');
        return Fingerprint.hex16(sb.toString());
    }

    /** What THIS build's newest schema derives bodies with. */
    public static String currentDerivationFingerprint() {
        return derivationFingerprintOf(UniverseSchemas.builtIn().current().bodyDerivation());
    }

    /**
     * The fingerprint of a pack's {@code <galaxyGen>} configuration — what a save's config stamp holds
     * and a load compares it against.
     */
    public static String fingerprintOf(GalaxyGenConfig config) {
        if (config == null) {
            throw new IllegalArgumentException("a galaxy configuration is required: a pack with no "
                    + "<galaxyGen> is given GalaxyGenConfig.defaults()");
        }
        return config.fingerprint();
    }
}
