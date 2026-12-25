package dev.stannismod.stellurgy.navigation;

import dev.stannismod.stellurgy.space.GalacticCoord;
import dev.stannismod.stellurgy.universe.InfoTier;
import dev.stannismod.stellurgy.universe.SystemBodyKind;

import java.util.Locale;

/**
 * The selection card's kind, tier and distance lines — the right-panel text that names WHAT the
 * selected entry is and HOW FAR it stands from the ship.
 *
 * <p>The distance line has a unit boundary, and the boundary is load-bearing: a separation under
 * one light-year is an intra-system hop that makes sense in AU, and rendering it as
 * {@code 0.00 ly} would tell the pilot the target is next to him when it may be a whole system
 * away. At exactly one light-year the line switches to ly, so the AU form never rounds to zero.</p>
 */
public final class NavCardFormat {

    private NavCardFormat() {
    }

    /**
     * The localisation key naming {@code kind} on the card ({@code msg.navcomputer.kind_*}); a
     * {@code null} kind falls back to the planet key, matching the entry constructor's own
     * fallback.
     */
    public static String kindKey(SystemBodyKind kind) {
        if (kind == null) {
            kind = SystemBodyKind.PLANET;
        }
        switch (kind) {
            case STAR: return "msg.navcomputer.kind_star";
            case PLANET: return "msg.navcomputer.kind_planet";
            case MOON: return "msg.navcomputer.kind_moon";
            case ASTEROID_BELT: return "msg.navcomputer.kind_belt";
            case STATION_SLOT: return "msg.navcomputer.kind_station";
            case GAS_GIANT: return "msg.navcomputer.kind_gas";
            case ROGUE_PLANET: return "msg.navcomputer.kind_rogue";
            default: return "msg.navcomputer.kind_planet";
        }
    }

    /**
     * The localisation key naming {@code tier} on the card ({@code msg.navcomputer.tier_*}); a
     * {@code null} tier falls back to the telescope key.
     */
    public static String tierKey(InfoTier tier) {
        if (tier == null) {
            tier = InfoTier.TELESCOPE;
        }
        switch (tier) {
            case TELESCOPE: return "msg.navcomputer.tier_telescope";
            case APPROACH: return "msg.navcomputer.tier_approach";
            case ORBIT: return "msg.navcomputer.tier_orbit";
            default: return "msg.navcomputer.tier_telescope";
        }
    }

    /**
     * The card's distance line: {@code dist_au} when the static-frame separation from
     * {@code shipCoord} to {@code pinCoord} is under {@code blocksPerLy}, else {@code dist_ly};
     * {@code dist_unknown} when there is no ship coordinate to measure from. The separation runs
     * through both cells' frames ({@code CellFrames.STATIC}), so a zoned entry always yields a
     * number; it is pre-formatted {@code %.2f} in {@link Locale#ROOT}, by the line's law alone.
     */
    public static NavLineSpec distanceLineSpec(GalacticCoord shipCoord, GalacticCoord pinCoord,
                                               double blocksPerAu, double blocksPerLy) {
        if (shipCoord == null) {
            return NavLineSpec.raw("msg.navcomputer.dist_unknown", "muted", false);
        }
        double distanceBlocks = dev.stannismod.stellurgy.space.CellFrames.STATIC.distanceBetween(shipCoord, pinCoord, 0L);
        if (distanceBlocks < blocksPerLy) {
            return NavLineSpec.fmt("msg.navcomputer.dist_au", "text",
                    String.format(Locale.ROOT, "%.2f", distanceBlocks / blocksPerAu));
        }
        return NavLineSpec.fmt("msg.navcomputer.dist_ly", "text",
                String.format(Locale.ROOT, "%.2f", distanceBlocks / blocksPerLy));
    }
}
