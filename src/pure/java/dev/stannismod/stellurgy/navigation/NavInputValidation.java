package dev.stannismod.stellurgy.navigation;

import java.util.OptionalInt;
import java.util.OptionalLong;

/**
 * Strict parsing of the numbers a pilot types into the navigation console: a sector coordinate or
 * a sync channel either parses exactly or is refused — it is never coerced to a default.
 *
 * <p>The console aims a ship with what the pilot typed. A lenient parser that answered {@code 0}
 * for {@code "12a"} would silently aim the ship at the galactic origin, which is a real
 * destination nobody chose; the refusal, by contrast, is information the pilot can act on. So
 * both parsers return an optional: absence is a first-class answer, and the console's job on
 * absence is to mark the offending box and send nothing.</p>
 */
public final class NavInputValidation {

    private NavInputValidation() {
    }

    /**
     * Parse a strict {@code long} sector coordinate. Returns {@link OptionalLong#empty()} when
     * {@code raw} is {@code null}, blank after trimming, or not an exact decimal {@code long}
     * literal — never a default value.
     */
    public static OptionalLong parseLongStrict(String raw) {
        OptionalLong out = OptionalLong.empty();
        if (raw != null && !raw.trim().isEmpty()) {
            try {
                out = OptionalLong.of(Long.parseLong(raw.trim()));
            } catch (NumberFormatException ignored) {
                // absence is out (OptionalLong.empty()), never 0
            }
        }
        return out;
    }

    /**
     * Parse a strict {@code int} sync channel. Same rule as {@link #parseLongStrict}: absence is
     * {@link OptionalInt#empty()}, never a default.
     */
    public static OptionalInt parseChannelStrict(String raw) {
        OptionalInt out = OptionalInt.empty();
        if (raw != null && !raw.trim().isEmpty()) {
            try {
                out = OptionalInt.of(Integer.parseInt(raw.trim()));
            } catch (NumberFormatException ignored) {
                // absence is out (OptionalInt.empty()), never 0
            }
        }
        return out;
    }

    /**
     * The per-box failure mask for the three sector fields: bit {@code 1} when {@code x} does not
     * parse, bit {@code 2} for {@code y}, bit {@code 4} for {@code z}. Each box is marked on its
     * own, so the pilot sees which field is wrong rather than that something is.
     */
    public static int sectorErrorMask(String x, String y, String z) {
        int mask = 0;
        if (!parseLongStrict(x).isPresent()) {
            mask |= 1;
        }
        if (!parseLongStrict(y).isPresent()) {
            mask |= 2;
        }
        if (!parseLongStrict(z).isPresent()) {
            mask |= 4;
        }
        return mask;
    }
}
