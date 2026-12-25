package dev.stannismod.stellurgy.navigation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.ToIntFunction;

/**
 * Place the star map's labels so that no two overlap, none covers a pin, and none leaves the safe
 * area — the pure law behind a map that stays readable however dense the sky gets.
 *
 * <p>Each label is a job pinned to its cluster's anchor; placement tries eight fixed candidate
 * offsets around the pin (right, left, above, below, then the four tighter corners) and takes the
 * first that (a) lies inside the safe rectangle, (b) overlaps no occupied rectangle — the labels
 * already placed plus the extra occupancy the screen declares (the 3D triad) — and (c) keeps a
 * three-pixel clearance from every pin point. A job whose every candidate fails is <b>culled</b>:
 * its pin stays drawn and hit-testable, only its text is dropped — an unreadable label helps
 * nobody, and moving pins to make room for text would lie about where things are.</p>
 *
 * <p>The caller hands the jobs over already ordered — the selected entry's label first, then the
 * ship marker, then clusters in list order — so the label a pilot is currently reading is the one
 * that never gets crowded out; placement itself is order-blind and walks the list exactly as
 * given, which is why the parameter is named {@code jobsInOrder}. The function is pure: nothing
 * the caller passes is mutated, and the same jobs always place the same way.</p>
 */
public final class NavLabelPlacement {

    /** The height every label rect occupies — one text row. */
    public static final int LABEL_H = 8;

    /** The clearance a label must keep from every pin point, in pixels. */
    public static final int PIN_CLEARANCE_PX = 3;

    private NavLabelPlacement() {
    }

    /**
     * One label to place: the text, the pin it belongs to (canvas-local), the priority it places
     * at (lower first), its colour role, and the {@code jobTag} that ties a placed cluster label
     * back to its cluster's label entry index.
     */
    public static final class LabelJob {
        /**
         * The caller's ordering key: lower values place earlier. Placement walks the list exactly
         * as given, so this field is the contract the caller sorts its own job list by.
         */
        public final int priority;
        /** The label text, already built (a name, or a name with a member-count suffix). */
        public final String text;
        /** The pin's canvas-local x. */
        public final double pinX;
        /** The pin's canvas-local y. */
        public final double pinY;
        /** The clearance radius around the pin, in pixels. */
        public final int clearanceRadius;
        /** The palette role the placed label is drawn in. */
        public final String colorRole;
        /** Whether this job is the selected entry's own label. */
        public final boolean selectedLabel;
        /**
         * The cluster link carried onto the placed label: the cluster's label entry index for
         * cluster jobs, {@code -1} when the job has no cluster.
         */
        public final int jobTag;

        public LabelJob(int priority, String text, double pinX, double pinY, int clearanceRadius,
                        String colorRole, boolean selectedLabel, int jobTag) {
            this.priority = priority;
            this.text = text;
            this.pinX = pinX;
            this.pinY = pinY;
            this.clearanceRadius = clearanceRadius;
            this.colorRole = colorRole;
            this.selectedLabel = selectedLabel;
            this.jobTag = jobTag;
        }

        /** The form for a job with no cluster to link: {@code jobTag} is {@code -1}. */
        public LabelJob(int priority, String text, double pinX, double pinY, int clearanceRadius,
                        String colorRole, boolean selectedLabel) {
            this(priority, text, pinX, pinY, clearanceRadius, colorRole, selectedLabel, -1);
        }
    }

    /** A placed label: the text, its canvas-local rect, its role, and its cluster link. */
    public static final class PlacedLabel {
        public final String text;
        public final int x;
        public final int y;
        public final int width;
        public final int height;
        public final String colorRole;
        public final boolean selectedLabel;
        public final int jobTag;

        PlacedLabel(String text, int x, int y, int width, int height,
                    String colorRole, boolean selectedLabel, int jobTag) {
            this.text = text;
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.colorRole = colorRole;
            this.selectedLabel = selectedLabel;
            this.jobTag = jobTag;
        }
    }

    /** The outcome: the labels that placed, and the texts of the jobs that were culled. */
    public static final class Result {
        public final List<PlacedLabel> placed;
        public final List<String> culled;

        Result(List<PlacedLabel> placed, List<String> culled) {
            this.placed = placed;
            this.culled = culled;
        }
    }

    /**
     * Place every job (never mutating any argument), walking {@code jobsInOrder} exactly as
     * given: each takes the first of its eight candidates that lies inside {@code safeRect}
     * ({@code {x, y, w, h}}, canvas-local), overlaps no rectangle in {@code extraOccupied} or
     * among the labels already placed, and clears every point in {@code pinPoints} by
     * {@link #PIN_CLEARANCE_PX}. Widths come from {@code textWidthFn}; the label height is
     * {@link #LABEL_H}.
     */
    public static Result placeAll(List<LabelJob> jobsInOrder, int[] safeRect,
                                  List<int[]> extraOccupied, List<double[]> pinPoints,
                                  ToIntFunction<String> textWidthFn) {
        List<LabelJob> jobs = new ArrayList<LabelJob>(
                jobsInOrder == null ? Collections.<LabelJob>emptyList() : jobsInOrder);
        List<int[]> occupied = new ArrayList<int[]>();
        if (extraOccupied != null) {
            occupied.addAll(extraOccupied);
        }
        List<PlacedLabel> placed = new ArrayList<PlacedLabel>();
        List<String> culled = new ArrayList<String>();
        for (LabelJob job : jobs) {
            int w = textWidthFn.applyAsInt(job.text);
            int r = job.clearanceRadius;
            int lx = 0;
            int ly = 0;
            boolean accepted = false;
            double[][] candidates = {
                    {job.pinX + r + 4, job.pinY - 4},
                    {job.pinX - w - r - 4, job.pinY - 4},
                    {job.pinX - w / 2.0, job.pinY - r - 12},
                    {job.pinX - w / 2.0, job.pinY + r + 4},
                    {job.pinX + r + 4, job.pinY - 14},
                    {job.pinX - w - r - 4, job.pinY - 14},
                    {job.pinX + r + 4, job.pinY + 6},
                    {job.pinX - w - r - 4, job.pinY + 6},
            };
            for (double[] candidate : candidates) {
                int cx = (int) Math.round(candidate[0]);
                int cy = (int) Math.round(candidate[1]);
                if (cx < safeRect[0] || cy < safeRect[1]
                        || cx + w > safeRect[0] + safeRect[2]
                        || cy + LABEL_H > safeRect[1] + safeRect[3]) {
                    continue;
                }
                if (rectsOverlap(cx, cy, w, occupied)) {
                    continue;
                }
                if (pinTooClose(cx, cy, w, pinPoints)) {
                    continue;
                }
                lx = cx;
                ly = cy;
                accepted = true;
                break;
            }
            if (accepted) {
                occupied.add(new int[] {lx, ly, w, LABEL_H});
                placed.add(new PlacedLabel(job.text, lx, ly, w, LABEL_H,
                        job.colorRole, job.selectedLabel, job.jobTag));
            } else {
                culled.add(job.text);
            }
        }
        return new Result(Collections.unmodifiableList(placed), Collections.unmodifiableList(culled));
    }

    /** Whether the {@code w}-wide, {@link #LABEL_H}-tall label at {@code (cx, cy)} overlaps any occupied rect. */
    private static boolean rectsOverlap(int cx, int cy, int w, List<int[]> occupied) {
        for (int[] rect : occupied) {
            if (cx < rect[0] + rect[2] && rect[0] < cx + w
                    && cy < rect[1] + rect[3] && rect[1] < cy + LABEL_H) {
                return true;
            }
        }
        return false;
    }

    /** Whether any pin point sits inside the label's rect grown by {@link #PIN_CLEARANCE_PX}. */
    private static boolean pinTooClose(int cx, int cy, int w, List<double[]> pinPoints) {
        if (pinPoints == null) {
            return false;
        }
        for (double[] pin : pinPoints) {
            if (cx - PIN_CLEARANCE_PX <= pin[0] && pin[0] <= cx + w + PIN_CLEARANCE_PX
                    && cy - PIN_CLEARANCE_PX <= pin[1] && pin[1] <= cy + LABEL_H + PIN_CLEARANCE_PX) {
                return true;
            }
        }
        return false;
    }
}
