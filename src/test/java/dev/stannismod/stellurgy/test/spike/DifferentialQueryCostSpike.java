package dev.stannismod.stellurgy.test.spike;

import dev.stannismod.stellurgy.environment.CoefficientIdentification;
import dev.stannismod.stellurgy.environment.CompanionPosition;
import dev.stannismod.stellurgy.environment.ControlConfiguration;
import dev.stannismod.stellurgy.environment.DifferentialReading;
import dev.stannismod.stellurgy.environment.DifferentialResponse;
import dev.stannismod.stellurgy.environment.EngineeredCoil;
import dev.stannismod.stellurgy.environment.EnvironmentSampler;
import dev.stannismod.stellurgy.environment.GradiometerNoise;
import dev.stannismod.stellurgy.environment.GravityCompanion;
import dev.stannismod.stellurgy.environment.GravityFamily;
import dev.stannismod.stellurgy.environment.Magnetotail;
import dev.stannismod.stellurgy.environment.MagnetotailDerivation;
import dev.stannismod.stellurgy.environment.MagnetotailPredicate;
import dev.stannismod.stellurgy.environment.PlanetEnvironment;
import dev.stannismod.stellurgy.environment.PlanetaryDipole;
import dev.stannismod.stellurgy.environment.SaddlePredicate;
import dev.stannismod.stellurgy.environment.TwoBodySaddle;
import dev.stannismod.stellurgy.environment.VacuumCalibration;
import org.joml.Vector3d;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * SPIKE, not a test: measures the point-query cost of the differential-response law layer over the
 * environment providers — the sampler queries each operation costs, and the wall time it takes.
 * Asserts nothing about physics; no test task runs it. A {@code main} that writes
 * {@code logs/spike-differential-query-cost.txt}.
 *
 * <p>Run from the repo root:
 * {@code gradlew spikeMain -PspikeMainClass=dev.stannismod.stellurgy.test.spike.DifferentialQueryCostSpike}.</p>
 *
 * <p><b>The budget being measured is the law layer's own</b> (the differential contract's query
 * clause, the environment subsystem's bounded-query invariant): one sampler query per sample or
 * per predicate evaluation, four per natural reading (three along the step, one at the next tick),
 * five per coil reading (the coil's centre added), none per coefficient identification. Query
 * counts are exact and machine-independent, so the spike CHECKS them and throws on a breach.</p>
 *
 * <p><b>Wall-time ceilings are stated in advance and loose on purpose</b>: 5 ms per query-bearing
 * operation, 2 s for the coil's one-time table build. They exist to catch accidental per-volume
 * scaling — a grid or a per-tick simulation appearing where a point query belongs — never to judge
 * machine speed; the operations measured run in microseconds.</p>
 *
 * <p><b>Unobserved space acquires nothing</b>: the environment chain exposes no tick and no
 * advance — nothing is evaluated anywhere nobody reads — and the law keeps no state between
 * queries. The closing block reads the same natural reading a thousand times: the query count must
 * stay four per reading throughout, the answer must come back identical every time, and the
 * per-operation time of the last hundred is reported beside the first hundred for the reader to
 * judge that nothing accumulated.</p>
 */
public final class DifferentialQueryCostSpike {

    /** µ₀, T·m/A. */
    private static final double MU0 = 4d * Math.PI * 1e-7d;
    /** Earth's mean radius, m. */
    private static final double EARTH_RADIUS_M = 6.371e6d;
    /** One game day, ticks — the environment chain's clock, 3.6 s per tick. */
    private static final long DAY_TICKS = 24_000L;
    private static final double SECONDS_PER_TICK = 3.6d;

    /** DE440: Earth's and Luna's gravitational parameters and mean separation — the checkpoint pair. */
    private static final double MU_EARTH_DE440 = 398600.435507e9d;
    private static final double MU_LUNA_DE440 = 4902.800118e9d;
    private static final double EARTH_LUNA_SEPARATION_M = 384400e3d;

    /** The hand-built Earth dipole's moment, A·m², and the wind pressure that fixes its nose, Pa. */
    private static final double DIPOLE_MOMENT_AM2 = 7.72e22d;
    private static final double WIND_PRESSURE_PA = 2e-9d;

    /** The reference laboratory coil: half-metre radius, the closure statement's energy budget. */
    private static final double COIL_RADIUS_M = 0.5d;
    private static final double COIL_ENERGY_BUDGET_J = 3.98e5d;
    /** The coil's operating point for the reading row: a tenth of a tesla at the centre. */
    private static final double COIL_CENTRE_FIELD_T = 0.1d;

    /** The reading step and the predicate's instrument baseline, m. */
    private static final double STEP_M = 10e3d;
    private static final double BASELINE_M = 0.5d;

    /** Wall-time ceiling per query-bearing operation, µs — catches per-volume scaling, not speed. */
    private static final double CAP_US_PER_QUERY_OP = 5_000d;
    /** Wall-time ceiling for the coil's one-time table build, µs. */
    private static final double CAP_US_PER_CONSTRUCTION = 2_000_000d;

    private DifferentialQueryCostSpike() {
    }

    public static void main(String[] args) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add("Spike: the point-query cost of the differential-response law layer");
        lines.add("Budget: 1 sampler query per sample or predicate, 4 per natural reading, 5 per coil");
        lines.add("reading, 0 per identification - query counts are CHECKED, a breach throws");
        lines.add("Wall ceilings: " + (long) CAP_US_PER_QUERY_OP + " us per query op, "
                + (long) (CAP_US_PER_CONSTRUCTION / 1000d) + " ms per table build - loose on purpose,");
        lines.add("they catch accidental per-volume scaling (a grid), never machine speed");

        PlanetEnvironment saddleEnv = gravityOnly(earthLunaFamily());
        PlanetEnvironment sheetEnv = sheetEnvironment();
        PlanetEnvironment manyMemberEnv = gravityOnly(twelveCompanionFamily());
        DifferentialResponse law = DifferentialResponse.of(VacuumCalibration.UNIVERSE, SECONDS_PER_TICK);

        double saddleXM = TwoBodySaddle.forceZeroDistanceM(MU_EARTH_DE440, MU_LUNA_DE440,
                EARTH_LUNA_SEPARATION_M);
        Vector3d saddle = new Vector3d(saddleXM, 0d, 0d);
        Vector3d sheet = new Vector3d(-20d * EARTH_RADIUS_M, 0d, 0d);
        Vector3d x = new Vector3d(1d, 0d, 0d);
        Vector3d z = new Vector3d(0d, 0d, 1d);

        lines.add("");
        lines.add("Environments: the DE440 Earth-Luna pair, gravity only (the saddle checkpoint); a");
        lines.add("hand-built Earth dipole with its derived tail (the sheet site at -20 Earth radii);");
        lines.add("a 13-member gravity chain (the member sum is the only per-point scaling)");
        lines.add("Coil: radius " + COIL_RADIUS_M + " m, budget " + COIL_ENERGY_BUDGET_J
                + " J, " + COIL_CENTRE_FIELD_T + " T centre field, " + 12d * COIL_RADIUS_M
                + " m stand-off, on axis");
        lines.add("Law: the universe calibration over the " + SECONDS_PER_TICK + " s tick; step "
                + STEP_M + " m; predicate baseline " + BASELINE_M + " m");

        // The counting samplers: every query the law layer issues goes through one of these.
        long[] queries = {0L};
        EnvironmentSampler countedSaddle = (position, tick) -> {
            queries[0]++;
            return saddleEnv.sample(position, tick);
        };
        EnvironmentSampler countedSheet = (position, tick) -> {
            queries[0]++;
            return sheetEnv.sample(position, tick);
        };
        EnvironmentSampler countedMany = (position, tick) -> {
            queries[0]++;
            return manyMemberEnv.sample(position, tick);
        };

        boolean saddleVerdict = SaddlePredicate.qualifies(saddleEnv.sample(saddle, 0L), BASELINE_M);
        boolean tailVerdict = MagnetotailPredicate.qualifies(sheetEnv.sample(sheet, 0L), BASELINE_M);

        EngineeredCoil coil = EngineeredCoil.of(COIL_RADIUS_M, COIL_ENERGY_BUDGET_J,
                VacuumCalibration.UNIVERSE);
        double ampereTurns = 2d * COIL_RADIUS_M * COIL_CENTRE_FIELD_T / MU0;
        double standoffM = 12d * COIL_RADIUS_M;

        // The identification series: ten real readings, five on the saddle axis and five through
        // the sheet column, built once — the identify operation itself touches no sampler.
        double halfThicknessM = sheetEnv.sample(sheet, 0L).magnetotail()
                .orElseThrow(() -> new IllegalStateException("the sheet site carries no tail member"))
                .sheetHalfThicknessM();
        double floorS2 = GradiometerNoise.floorOverS2(GradiometerNoise.REFERENCE_WINDOW_S);
        List<CoefficientIdentification.Observation> series = new ArrayList<>();
        for (double fraction : new double[]{0.7d, 0.85d, 1.0d, 1.15d, 1.3d}) {
            DifferentialReading r = law.reading(countedSaddle,
                    new Vector3d(fraction * saddleXM, 0d, 0d), 0L, x, STEP_M,
                    ControlConfiguration.NOMINAL);
            series.add(CoefficientIdentification.Observation.of(r.xGS4PerM2(), r.xET2PerM2(), r.yPhiS2()));
        }
        for (double height : new double[]{0d, 0.7d, -0.7d, 1.5d, -1.5d}) {
            DifferentialReading r = law.reading(countedSheet,
                    new Vector3d(sheet.x, 0d, height * halfThicknessM), 0L, z, STEP_M,
                    ControlConfiguration.NOMINAL);
            series.add(CoefficientIdentification.Observation.of(r.xGS4PerM2(), r.xET2PerM2(), r.yPhiS2()));
        }
        String identifyNote = "verdict="
                + CoefficientIdentification.identify(series, floorS2).verdict();

        lines.add("");
        lines.add(String.format(Locale.ROOT, "%-24s %7s %7s %10s  %s",
                "config", "queries", "reps", "us/op", "note"));
        measure(lines, "sample saddle", queries, 1, 1_000, 20_000, CAP_US_PER_QUERY_OP,
                () -> countedSaddle.sample(saddle, 0L), "one provider query");
        measure(lines, "sample sheet", queries, 1, 1_000, 20_000, CAP_US_PER_QUERY_OP,
                () -> countedSheet.sample(sheet, 0L), "dipole + tail + family");
        measure(lines, "sample 13-member", queries, 1, 1_000, 20_000, CAP_US_PER_QUERY_OP,
                () -> countedMany.sample(saddle, 0L), "the member sum is per-point work");
        measure(lines, "predicate saddle", queries, 1, 500, 10_000, CAP_US_PER_QUERY_OP,
                () -> SaddlePredicate.qualifies(countedSaddle.sample(saddle, 0L), BASELINE_M),
                "qualifies=" + saddleVerdict);
        measure(lines, "predicate tail", queries, 1, 500, 10_000, CAP_US_PER_QUERY_OP,
                () -> MagnetotailPredicate.qualifies(countedSheet.sample(sheet, 0L), BASELINE_M),
                "qualifies=" + tailVerdict);
        measure(lines, "reading saddle", queries, 4, 200, 5_000, CAP_US_PER_QUERY_OP,
                () -> law.reading(countedSaddle, saddle, 0L, x, STEP_M, ControlConfiguration.NOMINAL),
                "the natural reading");
        measure(lines, "reading sheet", queries, 4, 200, 5_000, CAP_US_PER_QUERY_OP,
                () -> law.reading(countedSheet, sheet, 0L, z, STEP_M, ControlConfiguration.NOMINAL),
                "the natural reading");
        measure(lines, "reading coil", queries, 5, 200, 5_000, CAP_US_PER_QUERY_OP,
                () -> law.reading(coil, countedSaddle, saddle, x, standoffM, 0L, x, STEP_M,
                        ampereTurns, ControlConfiguration.NOMINAL),
                "the retarded operator");
        measure(lines, "coil table build", queries, 0, 2, 20, CAP_US_PER_CONSTRUCTION,
                () -> EngineeredCoil.of(COIL_RADIUS_M, COIL_ENERGY_BUDGET_J, VacuumCalibration.UNIVERSE),
                "one-time, at construction");
        measure(lines, "identify 10 records", queries, 0, 1_000, 20_000, CAP_US_PER_QUERY_OP,
                () -> CoefficientIdentification.identify(series, floorS2), identifyNote);

        // Statelessness: a thousand timed readings plus their two bookend checks — the count
        // stays four each, the answer is
        // identical every time, and the reader judges from the two hundred timed whether anything
        // accumulated. The first hundred ride the JVM's warm-up, so they are the SLOW side.
        queries[0] = 0L;
        double yFirst = law.reading(countedSaddle, saddle, 0L, x, STEP_M,
                ControlConfiguration.NOMINAL).yPhiS2();
        long firstStart = System.nanoTime();
        for (int i = 0; i < 100; i++) {
            law.reading(countedSaddle, saddle, 0L, x, STEP_M, ControlConfiguration.NOMINAL);
        }
        double firstHundredUs = (System.nanoTime() - firstStart) / 1e3d / 100d;
        for (int i = 0; i < 800; i++) {
            law.reading(countedSaddle, saddle, 0L, x, STEP_M, ControlConfiguration.NOMINAL);
        }
        long lastStart = System.nanoTime();
        for (int i = 0; i < 100; i++) {
            law.reading(countedSaddle, saddle, 0L, x, STEP_M, ControlConfiguration.NOMINAL);
        }
        double lastHundredUs = (System.nanoTime() - lastStart) / 1e3d / 100d;
        double yLast = law.reading(countedSaddle, saddle, 0L, x, STEP_M,
                ControlConfiguration.NOMINAL).yPhiS2();
        if (queries[0] != 4_008L) {
            throw new IllegalStateException(
                    "a thousand timed readings and their bookends cost " + queries[0]
                            + " queries, budget 4008");
        }
        if (yFirst != yLast) {
            throw new IllegalStateException("the same reading asked twice answered differently");
        }
        lines.add("");
        lines.add("Statelessness: 1002 readings (the thousand timed and their two bookend"
                + " checks) cost " + queries[0]
                + " queries (four each, held); the answer came back identical every time");
        lines.add(String.format(Locale.ROOT,
                "  per-op time: first hundred %.2f us, last hundred %.2f us - the reader judges"
                        + " that nothing accumulated", firstHundredUs, lastHundredUs));
        lines.add("Unobserved space: the environment chain exposes no tick and no advance - nothing");
        lines.add("is evaluated anywhere nobody reads; every cost above is per-query");

        Path out = Paths.get("logs", "spike-differential-query-cost.txt");
        Files.createDirectories(out.getParent());
        Files.write(out, lines, StandardCharsets.UTF_8);
        for (String line : lines) {
            System.out.println(line);
        }
        System.out.println("written to " + out);
    }

    /**
     * One configuration: count the sampler queries a single operation issues (checked against the
     * budget — a query count is exact), warm up, then time {@code reps} operations and check the
     * loose ceiling that stands where a grid would.
     */
    private static void measure(List<String> lines, String name, long[] queries, int budgetQueries,
                                int warmup, int reps, double capUs, Runnable op, String note) {
        queries[0] = 0L;
        op.run();
        long perOp = queries[0];
        if (perOp != budgetQueries) {
            throw new IllegalStateException(name + ": " + perOp + " sampler queries per operation,"
                    + " budget " + budgetQueries);
        }
        for (int i = 0; i < warmup; i++) {
            op.run();
        }
        long start = System.nanoTime();
        for (int i = 0; i < reps; i++) {
            op.run();
        }
        double usPerOp = (System.nanoTime() - start) / 1e3d / reps;
        if (usPerOp > capUs) {
            throw new IllegalStateException(name + ": " + usPerOp + " us per operation, ceiling "
                    + (long) capUs);
        }
        lines.add(String.format(Locale.ROOT, "%-24s %7d %7d %10.2f  %s", name, perOp, reps, usPerOp, note));
    }

    /** The DE440 Earth-Luna chain: Earth at the origin, Luna fixed on +x. */
    private static GravityFamily earthLunaFamily() {
        return GravityFamily.of(MU_EARTH_DE440, Collections.singletonList(GravityCompanion.fixed(
                MU_LUNA_DE440, new Vector3d(EARTH_LUNA_SEPARATION_M, 0d, 0d))));
    }

    /** A thirteen-member chain: Earth and twelve fixed companions spread about it. */
    private static GravityFamily twelveCompanionFamily() {
        List<GravityCompanion> companions = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            double angle = i * Math.PI / 5d;
            double distanceM = 5e8d + i * 4e8d;
            companions.add(GravityCompanion.fixed(1e12d + i * 7.7e11d, new Vector3d(
                    distanceM * Math.cos(angle), distanceM * Math.sin(angle),
                    3e8d * Math.sin(2d * angle))));
        }
        return GravityFamily.of(MU_EARTH_DE440, companions);
    }

    /** The environment of a family with no field and no tail. */
    private static PlanetEnvironment gravityOnly(GravityFamily family) {
        return PlanetEnvironment.of(Optional.empty(), Optional.of(family), Optional.empty(),
                DAY_TICKS, 0d);
    }

    /** A star fixed one AU out along +x — the tail runs anti-sunward down −x. */
    private static CompanionPosition starOneAuAlongX() {
        return tick -> new Vector3d(1.496e11d, 0d, 0d);
    }

    /** The sheet fixture: a hand-built Earth dipole with its derived tail and the DE440 family. */
    private static PlanetEnvironment sheetEnvironment() {
        PlanetaryDipole dipole = PlanetaryDipole.of(DIPOLE_MOMENT_AM2, new Vector3d(0d, 0d, 1d),
                new Vector3d(), EARTH_RADIUS_M, 0d, WIND_PRESSURE_PA);
        Magnetotail tail = MagnetotailDerivation.derive(dipole, starOneAuAlongX(), 1L, 0d, 3.6d)
                .orElseThrow(() -> new IllegalStateException("the dipole rises no tail"));
        return PlanetEnvironment.of(Optional.of(dipole), Optional.of(earthLunaFamily()),
                Optional.of(tail), DAY_TICKS, 0d);
    }
}
