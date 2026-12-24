package dev.stannismod.stellurgy.inventory.nav;

/**
 * The console's palette: the pure line laws name a colour by role, and this is the one place a
 * role name becomes an RGB value. A tone decision (a verdict is "hard") is made in the pure code
 * and survives a palette change; only the colour it lands on lives here.
 */
final class NavPalette {

    private NavPalette() {
    }

    /** The RGB value of a palette role; an unknown role is body text, never invisible. */
    static int roleRgb(String role) {
        if (role == null) {
            return 0xFFE8EEF5;
        }
        switch (role) {
            case "muted": return 0xFFAFC0D2;
            case "accent": return 0xFF8AD8FF;
            case "hard": return 0xFFFF8585;
            case "adv": return 0xFFFFD966;
            case "ready": return 0xFF7BE495;
            default: return 0xFFE8EEF5;
        }
    }
}
