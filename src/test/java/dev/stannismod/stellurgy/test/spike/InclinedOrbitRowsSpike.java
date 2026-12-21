package dev.stannismod.stellurgy.test.spike;

import dev.stannismod.stellurgy.api.StellurgyConfiguration;
import dev.stannismod.stellurgy.api.satellite.SatelliteOrbit;
import dev.stannismod.stellurgy.environment.BodyRotation;
import dev.stannismod.stellurgy.environment.PlanetaryDipole;
import dev.stannismod.stellurgy.environment.PlanetEnvironment;
import dev.stannismod.stellurgy.environment.SolarDay;
import dev.stannismod.stellurgy.satellite.DoseReadings;
import dev.stannismod.stellurgy.satellite.Downlink;
import dev.stannismod.stellurgy.satellite.HeldModel;
import dev.stannismod.stellurgy.satellite.SatelliteAccrual;
import dev.stannismod.stellurgy.satellite.SatelliteDosimeter;
import dev.stannismod.stellurgy.space.DescentShell;
import dev.stannismod.stellurgy.tile.satellite.TerminalReadout;
import dev.stannismod.stellurgy.util.AstronomicalBodyHelper;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * SPIKE, not a test: measures how many rows a terminal must hold before every region cell an orbit
 * crosses holds enough readings for the held model's REGIONAL basis, per inclination — the number the
 * terminal's row bound is judged against. Asserts nothing; no test task runs it. A {@code main} that
 * writes {@code logs/spike-inclined-rows.txt}.
 *
 * <p>Run from the repo root:
 * {@code gradlew spikeMain -PspikeMainClass=dev.stannismod.stellurgy.test.spike.InclinedOrbitRowsSpike}.</p>
 *
 * <p><b>What "enough" counts, read in the model</b> ({@link HeldModel#expect}): a reading's expectation
 * comes from its region while the region holds at least one OTHER value-carrying reading, so the
 * primary threshold is <b>2 readings per crossed cell</b> — from there on no reading of a crossed cell
 * is expected from the whole-orbit fallback; the secondary threshold is <b>3 per cell</b>, where the
 * regional expectation also carries its standard error (given behind two readings or more). Since the
 * readout became a segmented picture, the aggregates the map is drawn from never slide, so the
 * cumulative closure is what the MAP holds, however few rows the tail keeps; the judged bound is the
 * raw tail's knob, {@link StellurgyConfiguration#DEFAULT_TERMINAL_READOUT_TAIL_ROWS} = 256 rows by
 * default, and the window columns measure what that tail's detail window closes.</p>
 *
 * <p><b>The reading stream is production's own</b>: {@link SatelliteAccrual#advance} on the fixed
 * segment grid ({@link SatelliteAccrual#segmentTicks}), a dosimeter payload
 * ({@link SatelliteDosimeter#DRAW_PER_TICK}, no data collection), wear switched off, a battery and a
 * 4-unit panel, and the star along the orbit's normal so no eclipse ever gates the instrument — the
 * best case, so the measured counts are lower bounds of what a real build needs. Each reading is
 * placed by {@link TerminalReadout.GroundTrack#under} at its own tick and folded into
 * {@link HeldModel#regionOf}: the same chain the terminal's rows go through. Every reading is counted
 * as a held row, i.e. the terminal is assumed to contact often enough that nothing is missed aboard.</p>
 *
 * <p><b>The body is the canonical Earth analogue</b>: one Earth mass and radius
 * ({@link SatelliteOrbit#EARTH_MU_M3_S2}, {@link AstronomicalBodyHelper#EARTH_RADIUS_METRES}), a
 * 24 000-tick solar day (the orbit convention: one game day stands for one Earth day), a star orbit of
 * {@link AstronomicalBodyHelper#TICKS_PER_YEAR} (the calendar's year at the 1 AU / mass-1 anchor) —
 * the sidereal turn {@link SolarDay#rotation()} implies is what the downlink turns by. The default
 * altitude is the release default, {@link DescentShell#orbitLineWorldY} of one Earth radius. The
 * environment carries a dipole (an Earth-like moment; the values do not matter to the count, only
 * that a field is present, so no reading is "absent here"). A healthy satellite is assumed: failures
 * would only add rows that carry no reading.</p>
 *
 * <p>Cap stated in advance: one million readings per configuration; a closure not reached by the cap
 * is reported as {@code >cap}, never extrapolated.</p>
 */
public final class InclinedOrbitRowsSpike {

    /** Readings folded per configuration before the spike gives up: the cap stated in the javadoc. */
    private static final long READINGS_CAP = 1_000_000L;
    /** Segments consumed per advance call: one grid-orbit of the fixed segment grid. */
    private static final long SEGMENTS_PER_CALL = 64L;
    /** The body's radius in Earth radii — the canonical analogue. */
    private static final double RADIUS_EARTHS = 1d;
    /** The body's mass in Earth masses — the canonical analogue. */
    private static final double MASS_EARTHS = 1d;
    /** The solar day, ticks — the orbit convention's Earth day. */
    private static final double SOLAR_DAY_TICKS = 24000d;
    /** The battery the experiment gives the satellite, power units: large enough that the draw is always covered. */
    private static final double BATTERY = 1000d;
    /** The panel the experiment gives the satellite, units per tick in light: the basic build's four. */
    private static final double PANEL_PER_TICK = 4d;
    /** An Earth-like dipole moment, A·m² — only the PRESENCE of a field matters to the count. */
    private static final double DIPOLE_MOMENT_AM2 = 7.8e22d;
    /** Stellar wind dynamic pressure, Pa — an Earth-like value, fixing the magnetosphere's stand-off. */
    private static final double WIND_PRESSURE_PA = 2e-9d;
    /** The absorbing altitude, metres: below the default orbit line, so the orbit stays outside it. */
    private static final double ABSORBING_ALTITUDE_M = 80_000d;

    private InclinedOrbitRowsSpike() {
    }

    public static void main(String[] args) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add("Spike: rows an inclined orbit needs before every crossed cell holds enough readings");
        lines.add("Enough = 2 readings per cell (regional basis); secondary 3 (basis with standard error)");
        lines.add("Cumulative = the never-sliding aggregates (the map); window = the raw tail's detail window");
        lines.add("Judged against the tail's default = " + StellurgyConfiguration.DEFAULT_TERMINAL_READOUT_TAIL_ROWS + " rows");
        lines.add("Cap per configuration: " + READINGS_CAP + " readings");
        double radiusM = RADIUS_EARTHS * AstronomicalBodyHelper.EARTH_RADIUS_METRES;
        double mu = SatelliteOrbit.EARTH_MU_M3_S2 * MASS_EARTHS;
        BodyRotation rotation = SolarDay.of(SOLAR_DAY_TICKS, false, AstronomicalBodyHelper.TICKS_PER_YEAR,
                false, 0d).rotation();
        double defaultAltitudeM = DescentShell.orbitLineWorldY(RADIUS_EARTHS);
        lines.add(String.format(Locale.ROOT,
                "Body: mass %.3f Earths, radius %.0f m, solar day %.0f ticks, sidereal turn %.3f ticks",
                MASS_EARTHS, radiusM, SOLAR_DAY_TICKS, rotation.siderealTicks()));
        lines.add(String.format(Locale.ROOT, "Default release altitude (the body's orbit line): %.0f m",
                defaultAltitudeM));
        double syncAltitudeM = Math.cbrt(mu * Math.pow(rotation.siderealTicks()
                * AstronomicalBodyHelper.SECONDS_PER_TICK / (2d * Math.PI), 2d)) - radiusM;
        lines.add(String.format(Locale.ROOT, "Synchronous altitude (period = sidereal turn): %.0f m",
                syncAltitudeM));
        lines.add("");
        lines.add("config                                   T_orb  step  drift   rowsTo    rowsTo  tail256   tailClose  cells  folded     ms");
        lines.add("                                                       ticks ticks cells     >=2       >=3   firstClose below2          read");

        // The inclination sweep at the default release altitude, then the altitude sweep at two
        // representative inclinations, then one release-tick control.
        double[] inclinationsDeg = {0d, 2d, 2.5d, 3d, 4d, 5d, 10d, 15d, 30d, 45d, 51.6d, 60d, 75d, 90d, 120d, 150d};
        for (double incDeg : inclinationsDeg) {
            measure(lines, radiusM, mu, rotation, defaultAltitudeM, incDeg, 0L);
        }
        double[] altitudesM = {defaultAltitudeM, 400_000d, 2_000_000d, 10_000_000d, syncAltitudeM, 100_000_000d};
        double[] sweepInclinationsDeg = {51.6d, 90d};
        for (double incDeg : sweepInclinationsDeg) {
            for (double altitudeM : altitudesM) {
                if (altitudeM == defaultAltitudeM) {
                    continue; // already measured in the inclination sweep
                }
                measure(lines, radiusM, mu, rotation, altitudeM, incDeg, 0L);
            }
        }
        // Release-tick control: the epoch only rotates the walk's starting longitude, so the closure
        // counts should agree with the epoch-zero run to within quantization; this row checks that.
        measure(lines, radiusM, mu, rotation, defaultAltitudeM, 51.6d, 7_000L);

        Path out = Paths.get("logs", "spike-inclined-rows.txt");
        Files.createDirectories(out.getParent());
        Files.write(out, lines, StandardCharsets.UTF_8);
        for (String line : lines) {
            System.out.println(line);
        }
        System.out.println("written to " + out);
    }

    /** One configuration: fold production's reading stream until closure or the cap, and report one row. */
    private static void measure(List<String> lines, double radiusM, double mu, BodyRotation rotation,
                                double altitudeM, double inclinationDeg, long epochTick) {
        long start = System.nanoTime();
        SatelliteOrbit orbit = SatelliteOrbit.releasedAt(radiusM + altitudeM,
                Math.toRadians(inclinationDeg), mu, rotation, epochTick);
        long step = SatelliteAccrual.segmentTicks(orbit);
        long periodTicks = orbit.periodTicks();
        double driftCells = SEGMENTS_PER_CALL
                * (periodTicks / (double) rotation.siderealTicks());

        // The star along the orbit plane's normal keeps every segment sunlit: the orbit's angular
        // momentum for a node at the frame's x axis, (0, -sin i, cos i).
        double sinI = Math.sin(Math.toRadians(inclinationDeg));
        double cosI = Math.cos(Math.toRadians(inclinationDeg));
        Vector3dc normal = new Vector3d(0d, -sinI, cosI);
        PlanetEnvironment environment = PlanetEnvironment.of(
                Optional.of(PlanetaryDipole.of(DIPOLE_MOMENT_AM2, new Vector3d(0d, 0d, 1d), new Vector3d(),
                        radiusM, ABSORBING_ALTITUDE_M, WIND_PRESSURE_PA)),
                Optional.empty(), Optional.empty(),
                rotation.siderealTicks(), 0d);
        SatelliteAccrual.Body body = new SatelliteAccrual.Body(orbit, Optional.of(environment),
                tick -> Optional.of(normal), radiusM);
        List<SatelliteAccrual.Part> parts = new ArrayList<>();
        parts.add(new SatelliteAccrual.Part(0, SatelliteAccrual.PartKind.ELECTRONICS, true, 0d, 0, 0d));
        parts.add(new SatelliteAccrual.Part(1, SatelliteAccrual.PartKind.POWER_GENERATION, false,
                PANEL_PER_TICK, 0, 0d));
        SatelliteAccrual.Payload payload = new SatelliteAccrual.Payload(false, true, 0d,
                SatelliteDosimeter.DRAW_PER_TICK);
        SatelliteAccrual.State state = new SatelliteAccrual.State(0L, BATTERY, BATTERY, 0L, 0d,
                new dev.stannismod.stellurgy.satellite.FailureJournal(), new DoseReadings());
        SatelliteAccrual.Rules rules = new SatelliteAccrual.Rules(false, 1d);

        TerminalReadout.GroundTrack track = TerminalReadout.GroundTrack.under(orbit, rotation);

        Counter cumulative = new Counter();
        Counter window = new Counter();
        Deque<Long> windowRegions = new ArrayDeque<>();
        long folded = 0L;
        long prevRecorded = 0L;
        long windowFirstClose = -1L;
        for (long call = 1L; cumulative.closed3() < 0L || windowFirstClose < 0L; call++) {
            if (folded >= READINGS_CAP) {
                break;
            }
            long now = epochTick + call * SEGMENTS_PER_CALL * step;
            SatelliteAccrual.advance(body, parts, payload, state, rules, 1L, now);
            List<DoseReadings.Reading> fresh = state.readings().since(prevRecorded);
            prevRecorded = state.readings().recorded();
            for (DoseReadings.Reading reading : fresh) {
                folded++;
                HeldModel.Region region = HeldModel.regionOf(track.at(reading.tick));
                cumulative.add(regionKey(region));
                long key = regionKey(region);
                windowRegions.addLast(key);
                window.add(key);
                if (windowRegions.size() > StellurgyConfiguration.DEFAULT_TERMINAL_READOUT_TAIL_ROWS) {
                    window.remove(windowRegions.removeFirst());
                }
                if (windowRegions.size() == StellurgyConfiguration.DEFAULT_TERMINAL_READOUT_TAIL_ROWS
                        && window.below2() == 0L
                        && windowFirstClose < 0L) {
                    windowFirstClose = folded;
                }
            }
        }
        long ms = (System.nanoTime() - start) / 1_000_000L;
        String label = String.format(Locale.ROOT, "i=%5.1fdeg alt=%9.0fm epoch=%5d", inclinationDeg,
                altitudeM, epochTick);
        lines.add(String.format(Locale.ROOT,
                "%-38s %6d %5d %6.2f %9s %8s %10s %8d %6d %6d %6d",
                label, periodTicks, step, driftCells,
                cumulative.closed2() < 0L ? ">cap" : String.valueOf(cumulative.closed2()),
                cumulative.closed3() < 0L ? ">cap" : String.valueOf(cumulative.closed3()),
                windowFirstClose < 0L ? ">cap" : String.valueOf(windowFirstClose),
                window.below2(), cumulative.distinct(), folded, ms));
    }

    /** Counts readings per region cell, tracking when every cell seen holds at least 2 and at least 3. */
    private static final class Counter {
        private final Map<Long, Integer> perCell = new HashMap<>();
        private long distinct;
        private long below2;
        private long below3;
        private long total;
        private long closed2 = -1L;
        private long closed3 = -1L;

        void add(long cell) {
            total++;
            Integer count = perCell.get(cell);
            int now = count == null ? 1 : count + 1;
            perCell.put(cell, now);
            if (now == 1) {
                distinct++;
                below2++;
                below3++;
            } else if (now == 2) {
                below2--;
            } else if (now == 3) {
                below3--;
            }
            if (closed2 < 0L && below2 == 0L) {
                closed2 = total;
            }
            if (closed3 < 0L && below3 == 0L) {
                closed3 = total;
            }
        }

        void remove(long cell) {
            Integer count = perCell.get(cell);
            int now = count == null ? 0 : count - 1;
            if (now == 0) {
                perCell.remove(cell);
                distinct--;
                below2--;
                below3--;
            } else {
                perCell.put(cell, now);
                if (now == 1) {
                    below2++;
                } else if (now == 2) {
                    below3++;
                }
            }
        }

        long below2() {
            return below2;
        }

        long distinct() {
            return distinct;
        }

        long closed2() {
            return closed2;
        }

        long closed3() {
            return closed3;
        }
    }

    private static long regionKey(HeldModel.Region region) {
        return ((long) region.north << 8) | region.east;
    }
}
