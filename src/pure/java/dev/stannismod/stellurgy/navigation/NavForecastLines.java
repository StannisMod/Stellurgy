package dev.stannismod.stellurgy.navigation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The forecast panel's lines, decided purely from one snapshot of the machine's state — the panel
 * localises and wraps them, this class decides what they are.
 *
 * <p>The rules the lines follow are the forecast's honesty rules. Off the ship there is exactly
 * one line: not-on-ship, in the hard colour — no drive numbers and no invented verdict for a
 * console that has nothing to report. With no snapshot at all there is exactly one muted
 * no-forecast line. A <b>direct</b> crossing is priced differently from a hyperspace transit — it
 * spends one burst and takes no time — so it gets the direct-mode lines and never an ETA or a
 * flight-energy line; a hyperspace target gets both when the snapshot carried them. Whatever the
 * mode, when the console is linked the <b>verdict is the last line</b>: it is the sentence the
 * panel's bottom-pinned scroll exists to keep on screen.</p>
 */
public final class NavForecastLines {

    private NavForecastLines() {
    }

    /**
     * The ordered forecast lines for {@code in}: the one-line forms when there is no snapshot or no
     * link, and the full drive/target/hull/verdict ladder when linked. The returned list is
     * unmodifiable.
     */
    public static List<NavLineSpec> build(NavForecastInput in) {
        if (!in.snapshotPresent) {
            return Collections.singletonList(
                    NavLineSpec.raw("msg.navcomputer.noforecast", "muted", false));
        }
        if (!in.linked) {
            return Collections.singletonList(
                    NavLineSpec.raw("msg.navcomputer.notonship", "hard", true));
        }
        List<NavLineSpec> out = new ArrayList<NavLineSpec>(10);
        out.add(NavLineSpec.label("msg.navcomputer.drivepower", String.valueOf(in.drivePower), "text"));
        out.add(NavLineSpec.label("msg.navcomputer.burst", in.capCharge + "/" + in.burstCost, "text"));
        out.add(NavLineSpec.label("msg.navcomputer.capacitors",
                in.capCount + " (" + in.capCapacity + ")", "text"));
        if (in.hasCooldown) {
            out.add(NavLineSpec.label("msg.navcomputer.cooldown", in.cooldownSec + "s", "text"));
        }
        if (in.hasTarget && in.directCrossing) {
            out.add(NavLineSpec.raw("msg.navcomputer.mode_direct", "text", false));
            out.add(NavLineSpec.raw("msg.navcomputer.direct_instant", "text", false));
            out.add(NavLineSpec.raw("msg.navcomputer.direct_burst_only", "text", false));
        }
        if (in.hasTarget && !in.directCrossing) {
            if (in.hasEta) {
                out.add(NavLineSpec.label("msg.navcomputer.eta", in.etaSec + "s", "text"));
            }
            if (in.hasFlightCost) {
                out.add(NavLineSpec.label("msg.navcomputer.flightcost",
                        in.storedEnergy + "/" + in.flightCost, "text"));
            }
        }
        if (in.hasHullExposed) {
            out.add(NavLineSpec.label("msg.navcomputer.hullexposed",
                    String.valueOf(in.uncoveredBlocks), "text"));
        }
        out.add(NavLineSpec.raw(verdictKey(in.verdictKey), toneRole(in.verdictTone), true));
        return Collections.unmodifiableList(out);
    }

    /** The verdict key, with the ready key standing in for a snapshot that carried none. */
    private static String verdictKey(String key) {
        return key == null ? "msg.navcomputer.ready" : key;
    }

    /** The verdict's colour role from its tone: {@code 0} ready, {@code 1} advisory, else hard. */
    private static String toneRole(int verdictTone) {
        if (verdictTone == 0) {
            return "ready";
        }
        if (verdictTone == 1) {
            return "adv";
        }
        return "hard";
    }

    /**
     * One forecast snapshot as the pure core reads it — every field the line decision needs, named
     * exactly as the persisted {@code navForecastData} compound names it, plus
     * {@code snapshotPresent} for "the compound was there at all". Immutable; the screen-side
     * adapter fills it from the synced compound, and nothing else constructs one.
     */
    public static final class NavForecastInput {
        /** Whether a forecast compound existed to read. */
        public final boolean snapshotPresent;
        /** Whether the console is linked to a flight computer. */
        public final boolean linked;
        public final long drivePower;
        public final long capCharge;
        public final long burstCost;
        public final int capCount;
        public final long capCapacity;
        public final boolean hasCooldown;
        public final long cooldownSec;
        public final boolean hasTarget;
        public final boolean directCrossing;
        public final boolean hasEta;
        public final long etaSec;
        public final boolean hasFlightCost;
        public final long storedEnergy;
        public final long flightCost;
        public final boolean hasHullExposed;
        public final long uncoveredBlocks;
        /** The verdict's localisation key. */
        public final String verdictKey;
        /** The verdict's tone: {@code 0} ready, {@code 1} advisory, {@code 2} hard. */
        public final int verdictTone;

        public NavForecastInput(boolean snapshotPresent, boolean linked,
                                long drivePower, long capCharge, long burstCost,
                                int capCount, long capCapacity,
                                boolean hasCooldown, long cooldownSec,
                                boolean hasTarget, boolean directCrossing,
                                boolean hasEta, long etaSec,
                                boolean hasFlightCost, long storedEnergy, long flightCost,
                                boolean hasHullExposed, long uncoveredBlocks,
                                String verdictKey, int verdictTone) {
            this.snapshotPresent = snapshotPresent;
            this.linked = linked;
            this.drivePower = drivePower;
            this.capCharge = capCharge;
            this.burstCost = burstCost;
            this.capCount = capCount;
            this.capCapacity = capCapacity;
            this.hasCooldown = hasCooldown;
            this.cooldownSec = cooldownSec;
            this.hasTarget = hasTarget;
            this.directCrossing = directCrossing;
            this.hasEta = hasEta;
            this.etaSec = etaSec;
            this.hasFlightCost = hasFlightCost;
            this.storedEnergy = storedEnergy;
            this.flightCost = flightCost;
            this.hasHullExposed = hasHullExposed;
            this.uncoveredBlocks = uncoveredBlocks;
            this.verdictKey = verdictKey;
            this.verdictTone = verdictTone;
        }
    }
}
