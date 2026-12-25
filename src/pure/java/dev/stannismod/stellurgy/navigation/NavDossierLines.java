package dev.stannismod.stellurgy.navigation;

import dev.stannismod.stellurgy.universe.InfoTier;
import dev.stannismod.stellurgy.universe.PlanetInfoField;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pack a redacted dossier — the fields a body-info reply carried — into the console's display
 * lines: at most four, top-down with no holes, each a number that was actually resolved.
 *
 * <p>Two gates stand before a field becomes a line, and both are load-bearing. The map must
 * <b>contain</b> the field (the server's redaction decided what the pilot earned), and the field
 * must be <b>visible at the tier</b> the reply carries — a forged reply that smuggles a
 * biomes count past a telescope-tier selection still shows nothing, because the tier ladder is
 * checked here, on the displaying side, not only where the reply was built.</p>
 *
 * <p>A value that does not parse as its declared numeric type is skipped, not guessed: a dossier
 * line exists to inform, and a line built from a malformed value would assert something nobody
 * measured. Pressure is stored in hundredths of an atmosphere and shown in atmospheres.</p>
 */
public final class NavDossierLines {

    private NavDossierLines() {
    }

    /**
     * The dossier lines for a reply carrying {@code tier} and {@code fields}: pressure, then
     * temperature, then mass, then biomes — each only when present in the map and visible at the
     * tier, each skipped cleanly when its value does not parse (or is {@code NaN}/{@code Infinity}
     * for mass). Returns an unpadded list of {@code 0..4} specs; the panel assigns them to its
     * four slots in order.
     */
    public static List<NavLineSpec> pack(InfoTier tier, Map<PlanetInfoField, String> fields) {
        if (fields == null) {
            return Collections.emptyList();
        }
        InfoTier t = tier == null ? InfoTier.TELESCOPE : tier;
        List<NavLineSpec> out = new ArrayList<NavLineSpec>(4);
        if (fields.containsKey(PlanetInfoField.ATMOSPHERE_DENSITY) && PlanetInfoField.isVisible(PlanetInfoField.ATMOSPHERE_DENSITY, t)) {
            try {
                int d = Integer.parseInt(fields.get(PlanetInfoField.ATMOSPHERE_DENSITY).trim());
                out.add(NavLineSpec.fmt("msg.navcomputer.dossier_pressure", "text",
                        String.format(Locale.ROOT, "%.2f", d / 100.0)));
            } catch (NumberFormatException | NullPointerException skipped) {
                // a value that does not parse is not a measurement; skip the line
            }
        }
        if (fields.containsKey(PlanetInfoField.TEMPERATURE) && PlanetInfoField.isVisible(PlanetInfoField.TEMPERATURE, t)) {
            try {
                int k = Integer.parseInt(fields.get(PlanetInfoField.TEMPERATURE).trim());
                out.add(NavLineSpec.fmt("msg.navcomputer.dossier_temp", "text", Integer.toString(k)));
            } catch (NumberFormatException | NullPointerException skipped) {
                // not a measurement
            }
        }
        if (fields.containsKey(PlanetInfoField.MASS) && PlanetInfoField.isVisible(PlanetInfoField.MASS, t)) {
            try {
                double m = Double.parseDouble(fields.get(PlanetInfoField.MASS).trim());
                if (!Double.isNaN(m) && !Double.isInfinite(m)) {
                    out.add(NavLineSpec.fmt("msg.navcomputer.dossier_mass", "text",
                            String.format(Locale.ROOT, "%.2f", m)));
                }
            } catch (NumberFormatException | NullPointerException skipped) {
                // not a measurement
            }
        }
        if (fields.containsKey(PlanetInfoField.BIOMES) && PlanetInfoField.isVisible(PlanetInfoField.BIOMES, t)) {
            try {
                int b = Integer.parseInt(fields.get(PlanetInfoField.BIOMES).trim());
                out.add(NavLineSpec.fmt("msg.navcomputer.dossier_biomes", "text", Integer.toString(b)));
            } catch (NumberFormatException | NullPointerException skipped) {
                // not a measurement
            }
        }
        return Collections.unmodifiableList(out);
    }
}
