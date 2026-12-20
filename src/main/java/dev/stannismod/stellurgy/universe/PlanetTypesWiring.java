package dev.stannismod.stellurgy.universe;

import java.util.List;

/**
 * Production wiring for {@link PlanetTypes}: the availability probe that resolves a foreign
 * {@code WorldType} name against the running modset's registry.
 *
 * <p>{@link PlanetTypes} itself is boot-independent and answers availability with "no foreign
 * generator exists" — the honest answer when there is no registry to ask. Every table a running
 * modset types its worlds from comes through here, so an authored {@code <gen worldType="...">}
 * entry is judged by what is actually installed, exactly as it was when the probe lived on the
 * table itself.</p>
 */
public final class PlanetTypesWiring {

    private PlanetTypesWiring() {
    }

    /** The code-shipped table, judging terrain availability against the running modset. */
    public static PlanetTypes stock() {
        return PlanetTypes.stock().withWorldTypeAvailability(PlanetTypesWiring::worldTypeIsRegistered);
    }

    /**
     * The table a planet file authors (its {@code <planetType>} elements), judging terrain
     * availability against the running modset; {@code null} or empty means the code-shipped table.
     */
    public static PlanetTypes authored(List<PlanetTypePreset> authored) {
        return PlanetTypes.authored(authored)
                .withWorldTypeAvailability(PlanetTypesWiring::worldTypeIsRegistered);
    }

    /**
     * Production availability probe, injected through the table's existing seam. Kept main-side so
     * the boot-independent table never loads a Minecraft registry class; a headless derivation that
     * reaches this anyway is answered, not crashed.
     */
    private static boolean worldTypeIsRegistered(String name) {
        if (name == null || name.trim().isEmpty()) {
            return false;
        }
        try {
            // The SAME resolver TerrainResolution uses when it actually installs the generator — a
            // filter that admitted a name the installer then rejects would be worse than no filter.
            return net.minecraft.world.WorldType.parseWorldType(name.trim()) != null;
        } catch (Throwable t) {
            // No registry in this context (a headless derivation) — treat the generator as absent
            // rather than pretending it is there and handing a realized world a name nothing answers.
            return false;
        }
    }
}
