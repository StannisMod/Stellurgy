package dev.stannismod.stellurgy.navigation;

import java.math.BigDecimal;

/**
 * The grid-step and HUD scale readout laws of the star map: which step the grid lines snap to at a
 * given pixels-per-unit, and how that step is written.
 *
 * <p>A grid is readable when one step spans neither a crumb nor the whole plot, so the step is
 * chosen from a fixed ladder of sensible world distances — the first whose on-screen size lands
 * in a readable pixel band. The HUD readout then names that step in world units
 * ({@code "Scale: 4 ly"} / {@code "Scale: 0.5 AU"}), which is why the label is built here as a
 * stripped decimal: {@code 4.0} must read {@code "4"} and {@code 0.50} must read {@code "0.5"},
 * with no locale comma ever entering a number the pilot compares against the grid.</p>
 */
public final class NavScaleFormat {

    private NavScaleFormat() {
    }

    /**
     * The chart-mode grid step, in light-years: the first ladder candidate whose on-screen size
     * at {@code chartPxPerLy} lies in the readable band, or the candidate closest to the band when
     * none does. The ladder is ascending, so "first in band" and "closest below" agree whenever
     * the scale is inside the ladder's reach.
     */
    public static double gridStepLy(double chartPxPerLy) {
        double[] candidates = {0.5, 1.0, 2.0, 4.0, 8.0, 16.0, 32.0};
        return firstInBand(candidates, chartPxPerLy);
    }

    /**
     * The system-mode grid step, in AU: same rule as {@link #gridStepLy(double)} over the AU
     * ladder, at {@code systemPxPerAu} pixels per AU.
     */
    public static double gridStepAu(double systemPxPerAu) {
        double[] candidates = {0.05, 0.1, 0.25, 0.5, 1.0, 2.0, 5.0};
        return firstInBand(candidates, systemPxPerAu);
    }

    /**
     * The step as the HUD writes it: a plain decimal string with trailing zeros stripped
     * ({@code 4.0} → {@code "4"}, {@code 0.50} → {@code "0.5"}). Built from
     * {@link BigDecimal#valueOf(double)}, which passes through the shortest decimal the value
     * prints as, so a binary artefact never reaches the readout.
     */
    public static String gridStepLabel(double step) {
        return BigDecimal.valueOf(step).stripTrailingZeros().toPlainString();
    }

    /**
     * The HUD readout key for a scale mode: {@code msg.navcomputer.scale_ly} in chart mode,
     * {@code msg.navcomputer.scale_au} in system mode.
     */
    public static String hudScaleKey(NavMapProjection.ScaleMode mode) {
        return mode == NavMapProjection.ScaleMode.CHART
                ? "msg.navcomputer.scale_ly"
                : "msg.navcomputer.scale_au";
    }

    /**
     * First candidate whose {@code step * pxPerUnit} lies in the readable band, else the candidate
     * whose size is nearest the band (ties keep the earlier, coarser-reading candidate).
     */
    private static double firstInBand(double[] candidates, double pxPerUnit) {
        for (double step : candidates) {
            double size = step * pxPerUnit;
            if (size >= 32.0 && size <= 96.0) {
                return step;
            }
        }
        double best = candidates[0];
        double bestDistance = Double.MAX_VALUE;
        for (double step : candidates) {
            double size = step * pxPerUnit;
            double distance = size < 32.0 ? 32.0 - size : size - 96.0;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = step;
            }
        }
        return best;
    }
}
