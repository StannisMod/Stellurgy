package dev.stannismod.stellurgy.environment;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The magnetotail's stochastic event schedule: an exact discrete homogeneous Poisson point process on
 * the environment clock, evaluated as a stateless pure function of {@code (seed, tick)} — a query, never
 * a ticking simulation and never a stored log of what happened.
 *
 * <p><b>Construction of the schedule.</b> Time is partitioned into fixed quanta of {@code Q =
 * durationTicks} environment ticks (one characteristic event duration {@code durationS} per quantum). Each
 * quantum {@code q} draws an exact Poisson count {@code n} with mean {@code mu = ratePerSecond * Q *
 * secondsPerTick} from domain-separated SplitMix64 uniform draws of {@code (seed, q)} alone, and places its
 * {@code n} events at {@code q*Q + floor(u_j * Q)} with independent uniforms {@code u_j}. Because each
 * quantum's draws depend only on that quantum's index and the seed, the set of start ticks in any half-open
 * interval {@code [from, to)} is exact and independent of how the query is sliced: for every {@code a <= b <= c}
 * the starts in {@code [a, b)} and in {@code [b, c)} are disjoint and their union is exactly the starts in
 * {@code [a, c)}. Save/reload and server restart evaluate the identical function — an event is never rerolled,
 * and an event whose interval has passed is simply not live at a later tick.</p>
 *
 * <p><b>Query cost.</b> {@link #envelopeAt(long)} and {@link #eventLiveAt(long)} ask only for starts in
 * {@code [tick - durationTicks + 1, tick]} (at most two adjacent quanta overlap a span of length
 * {@code durationTicks}), so the work of one local sample is bounded independently of how much time has
 * elapsed. No observer or instrument implies no work at all: nothing here ticks. All quantities are SI
 * seconds for rates and durations, environment ticks for tick arguments.</p>
 */
public final class TailEventModel {

    private static final long GOLDEN_GAMMA = 0x9E3779B97F4A7C15L;
    private static final long DOMAIN_SALT = 0x54A17E11C0FFEE21L;
    private static final long KNUTH_STREAM_SALT = 0x2F6B1A39D4C5E701L;
    private static final long PTRS_U_STREAM_SALT = 0x63A95C8E1B2049D3L;
    private static final long PTRS_V_STREAM_SALT = 0x7B3D2E610F8A5C41L;
    private static final long POSITION_STREAM_SALT = 0x19E4B7A3C6D28055L;

    private final long seed;
    private final double ratePerSecond;
    private final double durationS;
    private final double secondsPerTick;
    private final long durationTicks;
    private final double muPerQuantum;

    private TailEventModel(long seed, double ratePerSecond, double durationS, double secondsPerTick,
                           long durationTicks) {
        this.seed = seed;
        this.ratePerSecond = ratePerSecond;
        this.durationS = durationS;
        this.secondsPerTick = secondsPerTick;
        this.durationTicks = durationTicks;
        this.muPerQuantum = ratePerSecond * durationTicks * secondsPerTick;
    }

    /**
     * A tail event model for one body. {@code ratePerSecond} is in events per physical second ({@code >= 0},
     * finite; zero rate yields zero events at every tick without a special case in the schedule),
     * {@code durationS} is the characteristic event duration in physical seconds ({@code > 0}, finite) and
     * sets the quantum length {@code durationTicks = max(1, round(durationS / secondsPerTick))}, and
     * {@code secondsPerTick} is physical seconds per environment tick ({@code > 0}, finite).
     */
    public static TailEventModel of(long seed, double ratePerSecond, double durationS, double secondsPerTick) {
        if (Double.isNaN(ratePerSecond) || Double.isInfinite(ratePerSecond) || ratePerSecond < 0d) {
            throw new IllegalArgumentException("tail event rate must be finite and non-negative s^-1: " + ratePerSecond);
        }
        if (Double.isNaN(durationS) || Double.isInfinite(durationS) || !(durationS > 0d)) {
            throw new IllegalArgumentException("tail event duration must be positive finite seconds: " + durationS);
        }
        if (Double.isNaN(secondsPerTick) || Double.isInfinite(secondsPerTick) || !(secondsPerTick > 0d)) {
            throw new IllegalArgumentException("seconds per tick must be positive finite seconds: " + secondsPerTick);
        }
        long ticks = Math.max(1L, Math.round(durationS / secondsPerTick));
        double mu = ratePerSecond * ticks * secondsPerTick;
        if (Double.isNaN(mu) || Double.isInfinite(mu)) {
            throw new IllegalArgumentException("tail event quantum mean must be finite, got " + mu);
        }
        return new TailEventModel(seed, ratePerSecond, durationS, secondsPerTick, ticks);
    }

    /** The seed of this tail's schedule and hash domain. */
    public long seed() {
        return seed;
    }

    /** Expected events per physical second (s⁻¹). */
    public double ratePerSecond() {
        return ratePerSecond;
    }

    /** Characteristic event duration in seconds — also the quantum length's physical duration. */
    public double durationS() {
        return durationS;
    }

    /** Physical seconds per environment tick on this clock. */
    public double secondsPerTick() {
        return secondsPerTick;
    }

    /** Quantum length in environment ticks ({@code Q}); an event starting at {@code s} is live on {@code [s, s + Q)}. */
    public long durationTicks() {
        return durationTicks;
    }

    /**
     * Every event start tick {@code s} with {@code fromInclusive <= s < toExclusive}, sorted ascending.
     * Empty when {@code toExclusive <= fromInclusive}. Starts are exact for every interval slicing:
     * {@code [a, b)} and {@code [b, c)} partition {@code [a, c)}.
     */
    public List<Long> eventStartsBetween(long fromInclusive, long toExclusive) {
        if (toExclusive <= fromInclusive) {
            return Collections.emptyList();
        }
        long firstQuantum = Math.floorDiv(fromInclusive, durationTicks);
        if (firstQuantum > Long.MIN_VALUE) {
            firstQuantum = firstQuantum - 1L;
        }
        long lastQuantum = Math.floorDiv(toExclusive - 1L, durationTicks);
        List<Long> starts = new ArrayList<>();
        if (muPerQuantum == 0d) {
            return starts;
        }
        for (long q = firstQuantum; q <= lastQuantum; q++) {
            int n = drawPoisson(q);
            for (int j = 0; j < n; j++) {
                long s = eventStartAt(q, j);
                if (s >= fromInclusive && s < toExclusive) {
                    starts.add(s);
                }
            }
            if (q == Long.MAX_VALUE) {
                break;
            }
        }
        Collections.sort(starts);
        return starts;
    }

    /**
     * Whether at least one event's interval {@code [s, s + durationTicks)} contains {@code tick} — exact
     * interval membership (an event is live at its start tick even though its envelope there is zero).
     */
    public boolean eventLiveAt(long tick) {
        if (muPerQuantum == 0d) {
            return false;
        }
        long from = tick >= Long.MIN_VALUE + durationTicks ? tick - durationTicks + 1L : Long.MIN_VALUE;
        long firstQuantum = Math.floorDiv(from, durationTicks);
        long lastQuantum = Math.floorDiv(tick, durationTicks);
        for (long q = firstQuantum; q <= lastQuantum; q++) {
            int n = drawPoisson(q);
            for (int j = 0; j < n; j++) {
                long s = eventStartAt(q, j);
                if (s <= tick && tick - s < durationTicks) {
                    return true;
                }
            }
            if (q == lastQuantum) {
                break;
            }
        }
        return false;
    }

    /**
     * The smooth event envelope at {@code tick}, dimensionless in {@code [0, 1]}: each live event
     * contributes {@code w_i = sin²(π·(tick − s_i)/Q)} and overlapping events combine as
     * {@code 1 − Π(1 − w_i)} in canonical (quantum index, draw index) order — bit-identical for every
     * caller and query sequence, and never negative. Zero when no event is live at {@code tick}; zero
     * at an event's exact start tick while {@link #eventLiveAt} is true there. Bounded work: only the
     * at most two quanta that can start an event reaching {@code tick} are evaluated.
     */
    public double envelopeAt(long tick) {
        if (muPerQuantum == 0d) {
            return 0d;
        }
        long from = tick >= Long.MIN_VALUE + durationTicks ? tick - durationTicks + 1L : Long.MIN_VALUE;
        long firstQuantum = Math.floorDiv(from, durationTicks);
        long lastQuantum = Math.floorDiv(tick, durationTicks);
        double oneMinusProduct = 1d;
        for (long q = firstQuantum; q <= lastQuantum; q++) {
            int n = drawPoisson(q);
            for (int j = 0; j < n; j++) {
                long s = eventStartAt(q, j);
                if (s <= tick && tick - s < durationTicks) {
                    double phase = (double) (tick - s) / (double) durationTicks;
                    double sin = Math.sin(Math.PI * phase);
                    double w = sin * sin;
                    oneMinusProduct *= (1d - w);
                }
            }
            if (q == lastQuantum) {
                break;
            }
        }
        double envelope = 1d - oneMinusProduct;
        return envelope < 0d ? 0d : envelope;
    }

    /** Start tick of draw {@code j} in quantum {@code q} — the single source of event positions. */
    private long eventStartAt(long q, int j) {
        long quantumStart = q * durationTicks;
        double u = uniform01(seed, q, POSITION_STREAM_SALT + j, 0L);
        long offset = (long) (u * (double) durationTicks);
        if (offset >= durationTicks) {
            offset = durationTicks - 1L;
        }
        return quantumStart + offset;
    }

    /** Exact Poisson draw of mean {@code muPerQuantum} from deterministic uniforms of quantum {@code q}. */
    private int drawPoisson(long q) {
        if (muPerQuantum < 10d) {
            double limit = Math.exp(-muPerQuantum);
            double product = 1d;
            int k = 0;
            while (true) {
                k++;
                product *= uniform01(seed, q, KNUTH_STREAM_SALT, k);
                if (product <= limit) {
                    return k - 1;
                }
            }
        }
        // Hörmann's PTRS transformed rejection (valid for mu >= 10, where Knuth's product could underflow).
        double b = 0.931d + 2.53d * Math.sqrt(muPerQuantum);
        double a = -0.059d + 0.02483d * b;
        double invalpha = 1.1239d + 1.1328d / (b - 3.4d);
        double vr = 0.9277d - 3.6224d / (b - 2d);
        double logMu = Math.log(muPerQuantum);
        for (long attempt = 0L; ; attempt++) {
            double u = uniform01(seed, q, PTRS_U_STREAM_SALT, attempt) - 0.5d;
            double v = uniform01(seed, q, PTRS_V_STREAM_SALT, attempt);
            double us = 0.5d - Math.abs(u);
            if (us <= 0d) {
                continue;
            }
            double kReal = Math.floor((2d * a / us + b) * u + muPerQuantum + 0.43d);
            if (kReal < 0d) {
                continue;
            }
            if (us >= 0.07d && v <= vr) {
                return (int) Math.min(Integer.MAX_VALUE, kReal);
            }
            if (us < 0.013d && v > us) {
                continue;
            }
            double logDenominator = Math.log(v * invalpha / (a / (us * us) + b));
            double logFactorial = logGamma(kReal + 1d);
            if (logDenominator <= -muPerQuantum + kReal * logMu - logFactorial) {
                return (int) Math.min(Integer.MAX_VALUE, kReal);
            }
        }
    }

    /** Lanczos approximation of log Γ(x), relative error below 1e-14 on the domain PTRS evaluates. */
    private static double logGamma(double x) {
        final double[] coefficients = {
                676.5203681218851d, -1259.1392167224028d, 771.32342877765313d,
                -176.61502916214059d, 12.507343278686905d, -0.13857109526572012d,
                9.9843695780195716e-6d, 1.5056327351493116e-7d
        };
        if (x < 0.5d) {
            return Math.log(Math.PI / Math.sin(Math.PI * x)) - logGamma(1d - x);
        }
        double z = x - 1d;
        double sum = 0.99999999999980993d;
        for (int i = 0; i < coefficients.length; i++) {
            sum += coefficients[i] / (z + i + 1d);
        }
        double t = z + coefficients.length - 0.5d;
        return 0.5d * Math.log(2d * Math.PI) + (z + 0.5d) * Math.log(t) - t + Math.log(sum);
    }

    /** Deterministic uniform double in {@code [0, 1)} from domain-separated SplitMix64 mixing. */
    private static double uniform01(long seed, long quantum, long streamSalt, long index) {
        long state = splitMix64(seed ^ GOLDEN_GAMMA)
                ^ splitMix64(quantum * GOLDEN_GAMMA + DOMAIN_SALT)
                ^ splitMix64(streamSalt + index * 0x517CC1B727220A95L);
        long mixed = splitMix64(state);
        return (mixed >>> 11) * 0x1.0p-53d;
    }

    /** SplitMix64 64-bit avalanche mixer. */
    private static long splitMix64(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }
}
