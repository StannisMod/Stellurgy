package dev.stannismod.stellurgy.navigation;

import java.util.Locale;
import java.util.function.Function;

/**
 * One display line of the navigation console's right panel, as a <b>pure</b> value: a localisation
 * key, a rendering mode, and the already-formatted arguments that go with it.
 *
 * <p>The console localises nothing at the point where a line is decided. Every line is built here,
 * on whichever side decides it (the pure forecast/dossier/card laws), and is handed to the screen
 * as data; the screen turns it into pixels by applying a translator to the key. That split is what
 * keeps the line laws testable without a Minecraft boot and what keeps unlocalised {@code msg.*}
 * keys off the screen: the translator is applied exactly once, to the key, and never to an
 * argument.</p>
 *
 * <p>Three modes, because the lang catalogue carries two different shapes and confusing them
 * misrenders both (a key whose value has no {@code %s} must never be handed arguments, and a key
 * whose value has one must never be skipped):
 * <ul>
 *   <li>{@link Mode#RAW} — the whole line is the translated key. Used for verdicts and status
 *       lines whose values are complete sentences.</li>
 *   <li>{@link Mode#LABEL} — the translated key is a label ending in a colon and the line is that
 *       label, one space, then a {@code suffix} the pure code built from numbers
 *       ({@code "32000/40000"}, {@code "4 (80000)"}, {@code "12s"}).</li>
 *   <li>{@link Mode#FMT} — the translated key carries {@code %s} placeholders and the line is
 *       {@code String.format} of it with the pre-formatted {@code args}.</li>
 * </ul></p>
 *
 * <p>Immutable. The {@code colorRole} is a palette role name ({@code "text"}, {@code "muted"},
 * {@code "accent"}, {@code "hard"}, {@code "adv"}, {@code "ready"}); the screen owns the mapping
 * from role to RGB, so a tone decision (a verdict is {@code "hard"}) survives a palette change.</p>
 */
public final class NavLineSpec {

    /** How {@link #render(Function)} combines the key, the suffix and the arguments. */
    public enum Mode { RAW, LABEL, FMT }

    final String key;
    final String[] args;
    final String suffix;
    final Mode mode;
    final String colorRole;
    final boolean isVerdict;

    private NavLineSpec(Mode mode, String key, String suffix, String[] args, String colorRole, boolean isVerdict) {
        this.mode = mode;
        this.key = key;
        this.suffix = suffix;
        this.args = args;
        this.colorRole = colorRole;
        this.isVerdict = isVerdict;
    }

    /** A line that is exactly the translated {@code key}; verdicts and standalone status lines. */
    public static NavLineSpec raw(String key, String colorRole, boolean isVerdict) {
        return new NavLineSpec(Mode.RAW, key, null, new String[0], colorRole, isVerdict);
    }

    /** A label line: translated {@code key}, one space, then the pure-built {@code suffix}. */
    public static NavLineSpec label(String key, String suffix, String colorRole) {
        return new NavLineSpec(Mode.LABEL, key, suffix, new String[0], colorRole, false);
    }

    /** A formatted line: {@code String.format} of the translated {@code key} with {@code args}. */
    public static NavLineSpec fmt(String key, String colorRole, String... args) {
        return new NavLineSpec(Mode.FMT, key, null, args.clone(), colorRole, false);
    }

    /**
     * Render this line through {@code translator}, which is applied to the key only — never to an
     * argument, so a pre-localised argument is never localised a second time and a number is never
     * handed to a translator at all.
     */
    public String render(Function<String, String> translator) {
        String tr = translator.apply(key);
        if (mode == Mode.RAW) {
            return tr;
        }
        if (mode == Mode.LABEL) {
            return tr + " " + suffix;
        }
        return String.format(Locale.ROOT, tr, (Object[]) args);
    }

    /** The localisation key this line renders through. */
    public String key() {
        return key;
    }

    /** The palette role the line is drawn in. */
    public String colorRole() {
        return colorRole;
    }

    /** Whether this line is the panel's verdict — the line a scroll model keeps visible. */
    public boolean isVerdict() {
        return isVerdict;
    }

    /** The rendering mode, for tests that pin which shape a decided line takes. */
    public Mode mode() {
        return mode;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof NavLineSpec)) {
            return false;
        }
        NavLineSpec other = (NavLineSpec) o;
        return mode == other.mode
                && isVerdict == other.isVerdict
                && key.equals(other.key)
                && java.util.Objects.equals(suffix, other.suffix)
                && java.util.Arrays.equals(args, other.args)
                && colorRole.equals(other.colorRole);
    }

    @Override
    public int hashCode() {
        int h = mode.hashCode();
        h = 31 * h + key.hashCode();
        h = 31 * h + (suffix == null ? 0 : suffix.hashCode());
        h = 31 * h + java.util.Arrays.hashCode(args);
        h = 31 * h + colorRole.hashCode();
        return 31 * h + (isVerdict ? 1 : 0);
    }

    @Override
    public String toString() {
        return "NavLineSpec[" + mode + " " + key + (suffix == null ? "" : " '" + suffix + "'")
                + " role=" + colorRole + (isVerdict ? " verdict" : "") + "]";
    }
}
