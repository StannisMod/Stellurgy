package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.universe.InfoTier;
import dev.stannismod.stellurgy.universe.PlanetInfoField;
import org.junit.Test;

import java.util.Arrays;
import java.util.EnumSet;

import static org.junit.Assert.*;

/**
 * The graded-discovery ladder: proximity grants information (ADDR-15), and that grant is ORDERED -
 * a higher tier reveals a superset of a lower one, and each field opens at its declared minimum
 * tier and not before. These pin the classification schema the redaction consults
 * ({@code NavInfoRedaction}), not any scanner's reach: the tier lattice is the universe layer's
 * own law, stated by {@link InfoTier} and {@link PlanetInfoField} themselves.
 */
public class GradedDiscoveryLadderTest {

    /** One declared field per tier - sentinels of the classification schema itself. */
    private static final PlanetInfoField AFAR_FIELD = PlanetInfoField.COORDINATE;
    /** @see #AFAR_FIELD */
    private static final PlanetInfoField APPROACH_FIELD = PlanetInfoField.TERRAIN_TYPE;
    /** @see #AFAR_FIELD */
    private static final PlanetInfoField ORBIT_FIELD = PlanetInfoField.RESOURCES;

    /**
     * Why this pins ADDR-15: the clause's reveal half is a distance-gated grant, and a grant gated
     * by tiers is only a grant while the tiers are ordered - a tier that hid what a lower one had
     * revealed would take information away as a pilot approaches.
     */
    @Pins("ADDR-15")
    @Test
    public void aHigherTierRevealsASupersetOfTheLowerOne() {
        EnumSet<PlanetInfoField> afar = PlanetInfoField.fieldsVisibleAt(InfoTier.TELESCOPE);
        EnumSet<PlanetInfoField> approach = PlanetInfoField.fieldsVisibleAt(InfoTier.APPROACH);
        EnumSet<PlanetInfoField> orbit = PlanetInfoField.fieldsVisibleAt(InfoTier.ORBIT);

        assertTrue("proximity grants information in ordered tiers: the telescope tier reveals something",
                !afar.isEmpty());
        assertTrue("proximity grants information in ordered tiers: approach may not hide what the telescope revealed",
                approach.containsAll(afar));
        assertTrue("proximity grants information in ordered tiers: orbit may not hide what approach revealed",
                orbit.containsAll(approach));
        assertTrue("proximity grants information in ordered tiers: orbit is the full detail",
                orbit.containsAll(Arrays.asList(PlanetInfoField.values())));
        assertTrue("proximity grants information in ordered tiers: " + AFAR_FIELD + " is telescope-reachable",
                afar.contains(AFAR_FIELD));
        assertTrue("proximity grants information in ordered tiers: " + APPROACH_FIELD + " opens only on approach",
                !afar.contains(APPROACH_FIELD) && approach.contains(APPROACH_FIELD));
        assertTrue("proximity grants information in ordered tiers: " + ORBIT_FIELD + " opens only at orbit",
                !approach.contains(ORBIT_FIELD) && orbit.contains(ORBIT_FIELD));
    }

    /**
     * Why this pins ADDR-15: the gate itself. A field the schema tags with a minimum tier is
     * invisible below it and visible from it - the boundary the redaction consults, so orbit-only
     * detail is never handed out at telescope distance.
     */
    @Pins("ADDR-15")
    @RedWitness(member = "InfoTier#atLeast", at = "return this.ordinal() >= other.ordinal();",
            replacedBy = "return this.ordinal() > other.ordinal();",
            fails = "a field opens at its declared minimum tier", on = "2026-12-14")
    @Test
    public void aFieldOpensAtItsDeclaredMinimumTierAndNotBefore() {
        assertTrue("a field opens at its declared minimum tier: " + AFAR_FIELD + " at TELESCOPE",
                PlanetInfoField.isVisible(AFAR_FIELD, InfoTier.TELESCOPE));
        assertFalse("a field opens at its declared minimum tier, never before: " + APPROACH_FIELD + " at TELESCOPE",
                PlanetInfoField.isVisible(APPROACH_FIELD, InfoTier.TELESCOPE));
        assertTrue("a field opens at its declared minimum tier: " + APPROACH_FIELD + " at APPROACH",
                PlanetInfoField.isVisible(APPROACH_FIELD, InfoTier.APPROACH));
        assertFalse("a field opens at its declared minimum tier, never before: " + ORBIT_FIELD + " at APPROACH",
                PlanetInfoField.isVisible(ORBIT_FIELD, InfoTier.APPROACH));
        assertTrue("a field opens at its declared minimum tier: " + ORBIT_FIELD + " at ORBIT",
                PlanetInfoField.isVisible(ORBIT_FIELD, InfoTier.ORBIT));
    }
}
