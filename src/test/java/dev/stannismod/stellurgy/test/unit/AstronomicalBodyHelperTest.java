package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.api.dimension.solar.StellarBody;
import dev.stannismod.stellurgy.test.contract.LegacyWitness;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.util.AstronomicalBodyHelper;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Pure-math astronomy helpers.
 *
 * Excluded from these tests: {@code getOrbitalTheta} / {@code getMoonOrbitalTheta} —
 * they call {@code Stellurgy.proxy.getWorldTimeUniversal} which requires
 * the proxy to be initialized; loading {@code Stellurgy.class} triggers
 * {@code FluidRegistry.enableUniversalBucket()} which can only run after Forge
 * bootstrap. Wrap-around coverage for those methods lives in
 * {@code integration/AstronomicalBodyHelperOrbitalThetaTest} where
 * {@code MinecraftBootstrap} has prepared the registry state.
 */
public class AstronomicalBodyHelperTest {

    /**
     * The configuration in force is read on the way (with no proxy it is the process's own defaults), and
     * reading it loads the mod class, whose static initializer reaches vanilla's registries.
     */
    @org.junit.BeforeClass
    public static void bootstrapVanilla() {
        dev.stannismod.stellurgy.test.MinecraftBootstrap.ensure();
    }

    /**
     * What a close companion does to the light, as a FACTOR of the lone star's.
     *
     * <p>The TEST'S OWN, and the pair is the claim: a companion beside the star nearly doubles the
     * light (so the reading must be past 1.9) while a distant one adds only a little (so it must
     * stay under 1.1). Neither is a production constant — they are the shape the law must have.</p>
     */
    private static final double CLOSE_COMPANION_FACTOR = 1.9;
    /** @see #CLOSE_COMPANION_FACTOR */
    private static final double DISTANT_COMPANION_FACTOR = 1.1;

    /** Two ordinary stars, as a factor — the brightness a DIMMED pair must never reach. */
    private static final double TWO_ORDINARY_STARS = 2;

    /**
     * One astronomical unit, in the field's own units — every distance below is written against it.
     *
     * <p>They were literals: {@code 100} for an AU, {@code 50} for half of one. That was readable
     * while a distance unit WAS a hundredth of an AU and became silently wrong the moment the unit
     * became a length (100 km): {@code 50} then means 5 000 km, which is inside the star. Written
     * against the constant, these cases say what they mean and survive the next change of unit.</p>
     */
    private static final int AU = AstronomicalBodyHelper.DISTANCE_UNITS_PER_AU;

    /** The red witnesses' fragment: the planet's orbit converted to AU at the current distance unit. */
    private static final String OLD_DISTANCE_UNIT_AT =
            "float planetaryOrbitalRadius = orbitalDistance / (float) DISTANCE_UNITS_PER_AU;";

    /** Its replacement: the old unit, when a distance unit meant a hundredth of an AU. */
    private static final String OLD_DISTANCE_UNIT = "float planetaryOrbitalRadius = orbitalDistance / (float) 100;";

    private static StellarBody sunLikeStar() {
        StellarBody star = new StellarBody();
        // Defaults: size=1.0, blackHole=false, subStars=[]. Set temperature to a Sol-like value.
        star.setTemperature(100); // normalizedStarTemperature = 1.0 in getStellarBrightness math
        return star;
    }

    /**
     * A body's apparent size falls inversely with its distance, in AU.
     */
    @RedWitness(member = "AstronomicalBodyHelper#getBodySizeMultiplier",
            at = "return (float) DISTANCE_UNITS_PER_AU / orbitalDistance", replacedBy = "return 100f / orbitalDistance",
            fails = "expected:<1.0> but was:<6.684585969196633E-5>", on = "2026-10-17")
    @Test
    public void bodySizeMultiplierIsInverselyProportionalToDistance() {
        // At 100 distance (1 AU equivalent) the multiplier is 1.
        assertEquals(1.0f, AstronomicalBodyHelper.getBodySizeMultiplier((float) (AU)), 1e-6);
        // Doubling the orbital distance halves the apparent size.
        assertEquals(0.5f, AstronomicalBodyHelper.getBodySizeMultiplier((float) (AU * 2)), 1e-6);
        // Quartering the apparent size at four times the distance — the same inverse law from the
        // other side. Sampled at a WHOLE number of AU, because a distance unit is 100 km and an AU
        // is an odd number of them: half an AU is not expressible, and a pin written there measures
        // the rounding rather than the law (it came back 2.0000014 against a bar of 1e-6).
        assertEquals(0.25f, AstronomicalBodyHelper.getBodySizeMultiplier((float) (AU * 4)), 1e-6);
    }

    /**
     * The sky draws our Moon, and Earth from the Moon, at the size it drew them while Luna stood at
     * 150 — {@code 100 / 150} — though her distance is now her real one.
     *
     * <p>Acceptance, stated before the code: a moon at {@code MOON_REFERENCE_UNITS} reads 2/3 within
     * float rounding (1e-6). Through the planet law it reads 389; through the law as it stood before
     * Luna's distance was corrected, 100 / 7 688.</p>
     */
    @RedWitness(member = "AstronomicalBodyHelper#getMoonSizeMultiplier",
            at = "return MOON_VIEW_UNITS_AT_BASE_SKY_SIZE / (float) moonViewUnits(moonOrbitalDistance)",
            replacedBy = "return getBodySizeMultiplier(moonOrbitalDistance)",
            fails = "a moon at Luna's distance must draw at 100/150", on = "2026-10-17")
    @Test
    public void theSkyDrawsLunaAtTheSizeItDrewHerWhenSheStoodAt150() {
        assertEquals("a moon at Luna's distance must draw at 100/150", 100f / 150f,
                AstronomicalBodyHelper.getMoonSizeMultiplier(AstronomicalBodyHelper.MOON_REFERENCE_UNITS),
                1e-6);
    }

    /**
     * Any other moon is drawn in proportion to its own distance, on the same reference: a moon at
     * half Luna's distance stands at 75 on the moon-view scale and draws at {@code 100 / 75}.
     *
     * <p>Acceptance, stated before the code: a moon at {@code MOON_REFERENCE_UNITS / 2} (1 922 units,
     * exact) reads 4/3 within 1e-6. A law that ignored the distance and drew every moon as Luna would
     * read 2/3.</p>
     */
    @RedWitness(verdict = "the moon's own distance", member = "AstronomicalBodyHelper#moonViewUnits",
            at = "return MOON_VIEW_UNITS_AT_LUNA * (orbitalDistance / (double) MOON_REFERENCE_UNITS)",
            replacedBy = "return MOON_VIEW_UNITS_AT_LUNA",
            fails = "a moon at half Luna's distance must draw at 100/75 expected:<1.3333333730697632> but was:<0.6666666865348816>",
            on = "2026-10-17")
    @RedWitness(verdict = "the moon law", member = "AstronomicalBodyHelper#getMoonSizeMultiplier",
            at = "return MOON_VIEW_UNITS_AT_BASE_SKY_SIZE / (float) moonViewUnits(moonOrbitalDistance)",
            replacedBy = "return getBodySizeMultiplier(moonOrbitalDistance)",
            fails = "a moon at half Luna's distance must draw at 100/75 expected:<1.3333333730697632> but was:<778.344970703125>",
            on = "2026-10-17")
    @Test
    public void aMoonAtHalfLunasDistanceDrawsTwiceHerSize() {
        assertEquals("a moon at half Luna's distance must draw at 100/75", 100f / 75f,
                AstronomicalBodyHelper.getMoonSizeMultiplier(AstronomicalBodyHelper.MOON_REFERENCE_UNITS / 2),
                1e-6);
    }

    /**
     * One AU around one solar mass is the 48-day year.
     *
     * Pins INV-NAV-03 (orbital period grows with distance and brightness is monotone, one at Earth, reduced for black holes).
     */
    @Pins("INV-NAV-03")
    @RedWitness(member = "AstronomicalBodyHelper#getOrbitalPeriod",
            at = "orbitalDistance / (double) DISTANCE_UNITS_PER_AU, 3)", replacedBy = "orbitalDistance / 100d, 3)",
            fails = "expected:<48.0> but was:<8.782729013584356E7>", on = "2026-10-17")
    @Test
    public void orbitalPeriodAtEarthDistanceIsBaseline() {
        // At 100 distance and solarSize=1.0, the formula reduces to 48 days (one MC year).
        assertEquals(48.0, AstronomicalBodyHelper.getOrbitalPeriod(AU, 1.0f), 1e-9);
    }

    /**
     * Pins INV-NAV-03 (orbital period grows with distance and brightness is monotone, one at Earth, reduced for black holes).
     */
    @Pins("INV-NAV-03")
    @RedWitness(member = "AstronomicalBodyHelper#getOrbitalPeriod",
            at = "orbitalDistance / (double) DISTANCE_UNITS_PER_AU, 3)",
            replacedBy = "orbitalDistance / (double) DISTANCE_UNITS_PER_AU, -3)",
            fails = "inner planet must orbit faster than Earth", on = "2026-10-17")
    @Test
    public void orbitalPeriodGrowsWithDistance() {
        double inner = AstronomicalBodyHelper.getOrbitalPeriod(AU * 50 / 100, 1.0f);
        double earth = AstronomicalBodyHelper.getOrbitalPeriod(AU, 1.0f);
        double outer = AstronomicalBodyHelper.getOrbitalPeriod(AU * 2, 1.0f);

        assertTrue("inner planet must orbit faster than Earth", inner < earth);
        assertTrue("outer planet must orbit slower than Earth", outer > earth);
    }

    @Test
    public void moonOrbitalPeriodAtBaselineDistanceMatchesShortMonth() {
        // At its own distance from a one-Earth parent, the Moon takes the Moon's own month.
        //
        // This used to read "8 days at 100 units", and that value was a function of the WRONG
        // orbit: the law measured a moon's distance against the astronomical unit (100 units = 1 AU)
        // while the layout measures it in 200-chart-block moon-units. The two only ever agreed
        // because the shipped Moon carried a distance 51 times too small; at its real distance the
        // old reference answered 5 392 days.
        assertEquals(AstronomicalBodyHelper.DAYS_PER_LUNAR_MONTH,
                AstronomicalBodyHelper.getMoonOrbitalPeriod(
                        AstronomicalBodyHelper.MOON_REFERENCE_UNITS, 1.0f), 1e-9);
    }

    /**
     * Pins INV-NAV-03 (orbital period grows with distance and brightness is monotone, one at Earth, reduced for black holes).
     */
    @Pins("INV-NAV-03")
    @RedWitness(member = "AstronomicalBodyHelper#fluxOf", at = "return luminosity / Math.pow(orbitalRadiusAu, 2)",
            replacedBy = "return luminosity / Math.pow(orbitalRadiusAu, -2)",
            fails = "brightness must drop with distance", on = "2026-10-17")
    @Test
    public void stellarBrightnessMonotonicWithDistance() {
        StellarBody star = sunLikeStar();
        double atOneAu = AstronomicalBodyHelper.getStellarBrightness(star, AU);
        double atTwoAu = AstronomicalBodyHelper.getStellarBrightness(star, AU * 2);
        double atHalfAu = AstronomicalBodyHelper.getStellarBrightness(star, AU * 50 / 100);

        assertTrue("brightness must drop with distance", atTwoAu < atOneAu);
        assertTrue("brightness must rise as we approach the star", atHalfAu > atOneAu);
    }

    /**
     * A sunlike star lights a world at one AU with brightness 1.
     *
     * Pins INV-NAV-03 (orbital period grows with distance and brightness is monotone, one at Earth, reduced for black holes).
     */
    @Pins("INV-NAV-03")
    @RedWitness(member = "AstronomicalBodyHelper#getStellarBrightness",
            at = "float planetaryOrbitalRadius = orbitalDistance / (float) DISTANCE_UNITS_PER_AU",
            replacedBy = "float planetaryOrbitalRadius = orbitalDistance / 100f",
            fails = "expected:<1.0> but was:<4.468368725849103E-9>", on = "2026-10-17")
    @Test
    public void stellarBrightnessAtEarthBaselineEqualsOne() {
        // sunLike: size=1.0, temperature=100 -> normalized=1.0, distance=100 -> AU=1.
        // Formula reduces to (1.0 * (1 * 1) / 1) = 1.0.
        assertEquals(1.0, AstronomicalBodyHelper.getStellarBrightness(sunLikeStar(), AU), 1e-9);
    }

    /**
     * Pins INV-NAV-03 (orbital period grows with distance and brightness is monotone, one at Earth, reduced for black holes).
     */
    @Pins("INV-NAV-03")
    @RedWitness(member = "AstronomicalBodyHelper#fluxOf", at = "luminosity *= 0.25d", replacedBy = "luminosity *= 1d",
            fails = "expected:<0.25> but was:<1.0>", on = "2026-10-17")
    @Test
    public void blackHoleStarReducesBrightness() {
        StellarBody star = sunLikeStar();
        double normal = AstronomicalBodyHelper.getStellarBrightness(star, AU);

        StellarBody blackHole = sunLikeStar();
        blackHole.setBlackHole(true);
        double dimmed = AstronomicalBodyHelper.getStellarBrightness(blackHole, AU);

        // A black hole emits a quarter of what its size and temperature would otherwise give.
        assertEquals(normal * 0.25, dimmed, 1e-9);
    }

    /**
     * Every star in a system lights the worlds in it. Before this was true, the companion list was
     * walked only to decide a boolean and no companion ever contributed a photon.
     *
     * Pins INV-NAV-07 (every star lights the world and a black hole is never treated as though it had stopped being one).
     */
    @Pins("INV-NAV-07")
    @RedWitness(member = "AstronomicalBodyHelper#getStellarBrightness", at = "for (StellarBody member : systemOf(star))",
            replacedBy = "for (StellarBody member : java.util.Collections.singletonList(star))",
            fails = "two identical stars in the same place light a world twice as brightly expected:<2.0> but was:<1.0>",
            on = "2026-10-17")
    @Test
    public void everyStarInASystemContributesItsOwnLight() {
        double alone = AstronomicalBodyHelper.getStellarBrightness(sunLikeStar(), AU);

        StellarBody contactPair = sunLikeStar();
        StellarBody touching = sunLikeStar();
        touching.setOrbitalDistance(0); // the degenerate case: both stars at the same place
        contactPair.addSubStar(touching);

        assertEquals("two identical stars in the same place light a world twice as brightly",
                2 * alone, AstronomicalBodyHelper.getStellarBrightness(contactPair, AU), 1e-9);
    }

    /**
     * <p>The fixture's distances are written as the quantities they are, through
     * {@code DISTANCE_UNITS_PER_AU}. Until 2026-09-30 they were the bare {@code 5} and {@code 2_000} —
     * hundredths of an AU, the unit {@code StellarBody.offsetFromSystemAu} also still divided by, so
     * fixture and reader agreed and the test pinned a reader 14 960× wrong.</p>
     */
    @RedWitness(verdict = "a distant one adds only a little", member = "AstronomicalBodyHelper#fluxOf",
            at = "return luminosity / Math.pow(orbitalRadiusAu, 2)",
            replacedBy = "return luminosity / Math.pow(orbitalRadiusAu, -2)",
            fails = "a distant one adds only a little", on = "2026-10-17")
    @RedWitness(verdict = "a close companion nearly doubles the light", member = "StellarBody#offsetFromSystemAu",
            at = "/ (double) dev.stannismod.stellurgy.util.AstronomicalBodyHelper.DISTANCE_UNITS_PER_AU",
            replacedBy = "/ 100d", fails = "a close companion nearly doubles the light", on = "2026-10-17")
    @Test
    public void aCompanionsContributionFallsOffWithItsOwnDistance() {
        // The defect: every companion used to be fed the PRIMARY's distance, so a companion twenty AU
        // away warmed a world exactly as much as one sitting beside its star. A separation that costs
        // nothing is a separation the model does not really have.
        double alone = AstronomicalBodyHelper.getStellarBrightness(sunLikeStar(), AU);

        StellarBody close = sunLikeStar();
        StellarBody nearby = sunLikeStar();
        nearby.setOrbitalDistance((int) Math.round(0.05d * AstronomicalBodyHelper.DISTANCE_UNITS_PER_AU));
        close.addSubStar(nearby);

        StellarBody wide = sunLikeStar();
        StellarBody distant = sunLikeStar();
        // 20 AU, an Alpha-Centauri-like pair
        distant.setOrbitalDistance(20 * AstronomicalBodyHelper.DISTANCE_UNITS_PER_AU);
        wide.addSubStar(distant);

        double closeBrightness = AstronomicalBodyHelper.getStellarBrightness(close, AU);
        double wideBrightness = AstronomicalBodyHelper.getStellarBrightness(wide, AU);

        assertTrue("a close companion nearly doubles the light", closeBrightness > CLOSE_COMPANION_FACTOR * alone);
        assertTrue("a distant one adds only a little", wideBrightness < DISTANT_COMPANION_FACTOR * alone);
        assertTrue("but it is never nothing", wideBrightness > alone);
    }

    /**
     * A world of the companion is lit by the primary too.
     */
    @RedWitness(member = "AstronomicalBodyHelper#getStellarBrightness", at = "for (StellarBody member : systemOf(star))",
            replacedBy = "for (StellarBody member : java.util.Collections.singletonList(star))",
            fails = "a world of the companion sees both stars expected:<2.0> but was:<1.0>", on = "2026-10-17")
    @Test
    public void aWorldOfTheCompanionIsLitByThePrimaryToo() {
        // An S-type planet is a planet in a binary, not a planet with one sun that happens to have a
        // bright neighbour. The walk therefore starts at the system's root, not at the star the
        // planet is bound to.
        double alone = AstronomicalBodyHelper.getStellarBrightness(sunLikeStar(), AU);

        StellarBody primary = sunLikeStar();
        StellarBody companion = sunLikeStar();
        companion.setOrbitalDistance(0);
        primary.addSubStar(companion);

        assertEquals("a world of the companion sees both stars", 2 * alone,
                AstronomicalBodyHelper.getStellarBrightness(companion, AU), 1e-9);
    }

    /**
     * A companion does not repeal the primary's nature.
     *
     * <p>The case this pins used to invert: any ordinary companion cleared the black-hole flag, after
     * which the luminosity was taken from the BLACK HOLE's own size and temperature at FULL strength —
     * so a black hole with a companion came out brighter than a bare one and lit by the wrong body,
     * while the companion contributed nothing.</p>
     *
     * Pins INV-NAV-07 (every star lights the world and a black hole is never treated as though it had stopped being one).
     */
    @Pins("INV-NAV-07")
    @RedWitness(member = "AstronomicalBodyHelper#fluxOf", at = "luminosity *= 0.25d", replacedBy = "luminosity *= 1d",
            fails = "the hole stays dimmed: the pair is never as bright as two ordinary stars", on = "2026-10-17")
    @Test
    public void aCompanionDoesNotTurnABlackHoleBackIntoAStar() {
        double sunAlone = AstronomicalBodyHelper.getStellarBrightness(sunLikeStar(), AU);

        StellarBody bareHole = sunLikeStar();
        bareHole.setBlackHole(true);
        double holeAlone = AstronomicalBodyHelper.getStellarBrightness(bareHole, AU);

        StellarBody holeWithCompanion = sunLikeStar();
        holeWithCompanion.setBlackHole(true);
        StellarBody companion = sunLikeStar();
        companion.setOrbitalDistance(0); // separation is not what this test is about
        holeWithCompanion.addSubStar(companion);
        double together = AstronomicalBodyHelper.getStellarBrightness(holeWithCompanion, AU);

        assertEquals("a black hole and its companion each light the world on their own terms",
                holeAlone + sunAlone, together, 1e-9);
        assertTrue("the hole stays dimmed: the pair is never as bright as two ordinary stars",
                together < TWO_ORDINARY_STARS * sunAlone);
    }

    @Test
    public void planetaryLightLevelMultiplierBaselineIsOne() {
        assertEquals(1.0, AstronomicalBodyHelper.getPlanetaryLightLevelMultiplier(1.0), 1e-9);
    }

    @Test
    public void planetaryLightLevelGrowsSlowerThanInsolation() {
        // Eye-perceived brightness ~ 1.5x per 2x flux; the function is the natural log model.
        // Doubling flux must increase perceived brightness by ~1.5x.
        double doubleFlux = AstronomicalBodyHelper.getPlanetaryLightLevelMultiplier(2.0);
        assertEquals(1.5, doubleFlux, 1e-9);

        // Halving flux must drop perceived brightness to 1/1.5.
        double halfFlux = AstronomicalBodyHelper.getPlanetaryLightLevelMultiplier(0.5);
        assertEquals(1.0 / 1.5, halfFlux, 1e-9);
    }

    @RedWitness(member = "AstronomicalBodyHelper#getAverageTemperature(StellarBody,long,int,double)",
            at = "averageWithoutAtmosphere * Math.max(1, 1.125d * Math.pow(atmospheres, 0.25))",
            replacedBy = "averageWithoutAtmosphere",
            fails = "thicker atmosphere must imply higher surface temperature", on = "2026-10-19")
    @Test
    public void averageTemperatureIsThicknessSensitive() {
        StellarBody star = sunLikeStar();
        int thinAtmosphereTemp = AstronomicalBodyHelper.getAverageTemperature(star, AU, 100);
        int thickAtmosphereTemp = AstronomicalBodyHelper.getAverageTemperature(star, AU, 1600);

        // A thick atmosphere heats the planet via the greenhouse multiplier in the formula.
        assertTrue("thicker atmosphere must imply higher surface temperature",
                thickAtmosphereTemp > thinAtmosphereTemp);
    }

    @RedWitness(member = "AstronomicalBodyHelper#fluxOf", at = "return luminosity / Math.pow(orbitalRadiusAu, 2)",
            replacedBy = "return luminosity / Math.pow(orbitalRadiusAu, -2)",
            fails = "planet farther from the star must be cooler", on = "2026-10-19")
    @Test
    public void averageTemperatureIsDistanceSensitive() {
        StellarBody star = sunLikeStar();
        int innerPlanet = AstronomicalBodyHelper.getAverageTemperature(star, AU * 50 / 100, 100);
        int outerPlanet = AstronomicalBodyHelper.getAverageTemperature(star, AU * 2, 100);

        assertTrue("planet farther from the star must be cooler", outerPlanet < innerPlanet);
    }

    @RedWitness(member = "AstronomicalBodyHelper#fluxOf", at = "return luminosity / Math.pow(orbitalRadiusAu, 2)",
            replacedBy = "return luminosity / Math.pow(orbitalRadiusAu, -2)",
            fails = "PLM at d=747989 was 0.44444410352775, expected within [2.2, 2.3]", on = "2026-10-17")
    @Test
    public void planetaryLightMultiplierWithinExpectedBounds() {
        // for a sun-like baseline, sweep across astronomical
        // distances and assert the eye-perceived light multiplier stays inside
        // a narrow band around the analytic value 1.5^log2(stellarBrightness).
        // The model collapses to PLM = 1.5^(2 * log2(100/d)) = (1.5)^(2*log2(100/d)).
        StellarBody star = sunLikeStar();
        int[] distances = {AU / 2, AU, AU * 2, AU * 4};
        double[] expectedMin = {2.20, 0.99, 0.440, 0.196};
        double[] expectedMax = {2.30, 1.01, 0.449, 0.199};
        for (int i = 0; i < distances.length; i++) {
            double sbm = AstronomicalBodyHelper.getStellarBrightness(star, distances[i]);
            double plm = AstronomicalBodyHelper.getPlanetaryLightLevelMultiplier(sbm);
            assertTrue(
                    "PLM at d=" + distances[i] + " was " + plm
                            + ", expected within [" + expectedMin[i] + ", " + expectedMax[i] + "]",
                    plm >= expectedMin[i] && plm <= expectedMax[i]);
        }
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // The reference frame, pinned by VALUE.
    //
    // The assertions above are mostly relative — thicker is warmer, farther is cooler — and a
    // relative assertion cannot notice that a scale constant moved: rescale the atmosphere axis and
    // "thicker is warmer" still holds while every temperature is wrong. These pin the absolute
    // numbers instead, each derived from the frame's own definitions (100 distance units = 1 AU,
    // 48 days = a year, 8 = a lunar month) rather than recorded from a run.
    //
    // They exist so that naming the scale constants can be shown to change nothing — and they stay
    // afterwards as the guard for the next edit. The temperature ones matter most: the distance
    // scale and the atmosphere scale are both 100 and live four lines apart, so a well-meant
    // search-and-replace can silently corrupt one of them.
    // ─────────────────────────────────────────────────────────────────────────────

    /**
     * A world's temperature follows its ALBEDO, which its type states. The formula used to hard-code
     * 0.3 for every surface, so an ice world and a lava world at the same distance were the same
     * temperature — and the physical direction matters: more reflective means colder, which is what
     * keeps ice being ice.
     *
     * Pins INV-NAV-10 (A darker world runs hotter and a more reflective one colder, and the albedo-less call still means Earth's albedo).
     */
    @Pins("INV-NAV-10")
    @RedWitness(verdict = "a darker surface runs hotter", member = "AstronomicalBodyHelper#getStellarBrightness",
            at = OLD_DISTANCE_UNIT_AT, replacedBy = OLD_DISTANCE_UNIT,
            fails = "a darker surface absorbs more and runs hotter", on = "2026-10-19")
    @Test
    public void albedoCoolsAWorldAndTheDefaultIsEarths() {
        StellarBody star = sunLikeStar();
        int dark = AstronomicalBodyHelper.getAverageTemperature(star, AU, 0, 0.10d);
        int earthLike = AstronomicalBodyHelper.getAverageTemperature(star, AU, 0, 0.30d);
        int icy = AstronomicalBodyHelper.getAverageTemperature(star, AU, 0, 0.60d);

        assertTrue("a darker surface absorbs more and runs hotter", dark > earthLike);
        assertTrue("a more reflective surface runs colder", icy < earthLike);
        assertEquals("the albedo-less form must still mean Earth's albedo",
                AstronomicalBodyHelper.getAverageTemperature(star, AU, 0), earthLike);
    }

    /**
     * Kepler's third law, exactly: {@code P ∝ a^1.5 / sqrt(M)}.
     */
    @RedWitness(member = "AstronomicalBodyHelper#getOrbitalPeriod",
            at = "orbitalDistance / (double) DISTANCE_UNITS_PER_AU, 3)", replacedBy = "orbitalDistance / 100d, 3)",
            fails = "expected:<384.0> but was:<7.026183210867485E8>", on = "2026-10-17")
    @Test
    public void orbitalPeriodFollowsTheThreeHalvesPowerLawExactly() {
        // Four times the distance is eight times the period.
        assertEquals(384.0, AstronomicalBodyHelper.getOrbitalPeriod(AU * 4, 1.0f), 1e-9);
        // A heavier star pulls the same distance into a shorter year, as sqrt(M) — Kepler's third law,
        // P = 48 * a^1.5 / sqrt(M) = 48 * 2^1.5 / sqrt(2) = 96 exactly. The second argument is a MASS
        // in solar masses; while it was read as a RADIUS this line expected a different number
        // entirely. Two AU rather than the 1.5 it used to sample, because an AU is an odd number of
        // 100 km units and 1.5 of them rounds — which showed up as a mismatch in the eighth digit
        // and would otherwise have been answered by widening the bar until the law stopped being pinned.
        assertEquals(96.0, AstronomicalBodyHelper.getOrbitalPeriod(AU * 2, 2.0f), 1e-9);
    }

    /**
     * A star's year is set by its MASS. A star that states no mass supplies one from its radius through
     * the main-sequence relation, which is exact for Sol — and is emphatically not the radius itself.
     *
     * Pins INV-NAV-09 (A planet's year follows its star's mass).
     */
    @Pins("INV-NAV-09")
    @RedWitness(member = "AstronomicalBodyHelper#getOrbitalPeriod",
            at = "orbitalDistance / (double) DISTANCE_UNITS_PER_AU, 3)", replacedBy = "orbitalDistance / 100d, 3)",
            fails = "expected:<48.0> but was:<8.782729013584356E7>", on = "2026-10-17")
    @Test
    public void aYearIsKeyedOnStellarMassAndAStarWithoutOneDerivesItFromItsRadius() {
        StellarBody sol = sunLikeStar(); // size 1.0
        assertEquals("Sol's mass and radius are both 1, so nothing can tell them apart here",
                1.0, sol.getMass(), 1e-6);
        assertEquals(48.0, AstronomicalBodyHelper.getOrbitalPeriod(AU, sol.getMass()), 1e-9);

        StellarBody big = sunLikeStar();
        big.setSize(2.0f);
        // R = 2 gives M = 2^1.25 = 2.3784, so the year is 48/sqrt(2.3784) days. The mass is a float, so
        // the exact figure below carries that narrowing — deliberately, per this file's header.
        assertEquals(2.378414230005442, big.getMass(), 1e-6);
        assertEquals(31.124149808586335, AstronomicalBodyHelper.getOrbitalPeriod(AU, big.getMass()), 1e-9);
        // A star two Sol-radii across is HEAVIER than two solar masses, so keying the year on its mass
        // gives a shorter year than substituting the radius would. Any star but Sol separates the two.
        assertTrue("a two-radius star masses more than two Suns", big.getMass() > big.getSize());
        assertTrue("so its year is shorter than a radius substitution gives",
                AstronomicalBodyHelper.getOrbitalPeriod(AU, big.getMass())
                        < AstronomicalBodyHelper.getOrbitalPeriod(AU, big.getSize()));

        StellarBody stated = sunLikeStar();
        stated.setSize(2.0f);
        stated.setMass(4.0f);
        assertEquals("a stated mass wins over the derivation", 4.0, stated.getMass(), 1e-6);
    }

    /** Pins INV-NAV-08 (a moon's period follows its parent's mass). */
    @Pins("INV-NAV-08")
    @RedWitness(member = "AstronomicalBodyHelper#getMoonOrbitalPeriod", at = "/ planetaryMass", replacedBy = "",
            fails = "expected:<13.66> but was:<27.32>", on = "2026-10-19")
    @Test
    public void moonPeriodScalesWithParentMassAndDistanceExactly() {
        // The SCALING is what this pins, and it is unchanged by the reference the law is anchored on:
        // four times the parent mass halves the period, and twice the distance multiplies it by
        // 2^1.5. Only the anchor moved (see the test above for why), so these read as ratios against
        // the reference rather than as the absolute numbers they used to be.
        final double month = AstronomicalBodyHelper.DAYS_PER_LUNAR_MONTH;
        final float reference = AstronomicalBodyHelper.MOON_REFERENCE_UNITS;
        assertEquals(month / 2.0, AstronomicalBodyHelper.getMoonOrbitalPeriod(reference, 4.0f), 1e-9);
        assertEquals(month * Math.pow(2.0, 1.5),
                AstronomicalBodyHelper.getMoonOrbitalPeriod(reference * 2f, 1.0f), 1e-9);
    }

    /**
     * One AU under one atmosphere is 287 K.
     */
    @RedWitness(member = "AstronomicalBodyHelper#getStellarBrightness", at = OLD_DISTANCE_UNIT_AT,
            replacedBy = OLD_DISTANCE_UNIT, fails = "expected:<287>", on = "2026-10-19")
    @Test
    public void temperatureAtOneAuUnderOneAtmosphereIsPinned() {
        // 1 AU, one atmosphere: the radiative balance times the greenhouse term.
        assertEquals(287, AstronomicalBodyHelper.getAverageTemperature(sunLikeStar(), AU, 100));
    }

    /**
     * A vacuum world at one AU gets the bare radiative balance, 255 K.
     */
    @RedWitness(member = "AstronomicalBodyHelper#getStellarBrightness", at = OLD_DISTANCE_UNIT_AT,
            replacedBy = OLD_DISTANCE_UNIT, fails = "expected:<255>", on = "2026-10-19")
    @Test
    public void aVacuumWorldGetsTheBareRadiativeBalance() {
        // atmPressure 0 falls to the max(1, ...) floor — no greenhouse lift at all.
        assertEquals(255, AstronomicalBodyHelper.getAverageTemperature(sunLikeStar(), AU, 0));
    }

    /**
     * Four AU under one atmosphere is 143 K.
     */
    @RedWitness(member = "AstronomicalBodyHelper#getStellarBrightness", at = OLD_DISTANCE_UNIT_AT,
            replacedBy = OLD_DISTANCE_UNIT, fails = "expected:<143>", on = "2026-10-19")
    @Test
    public void temperatureAtFourAuIsPinned() {
        assertEquals(143, AstronomicalBodyHelper.getAverageTemperature(sunLikeStar(), AU * 4, 100));
    }

    /**
     * Brightness falls with the square of distance, exactly.
     */
    @RedWitness(member = "AstronomicalBodyHelper#getStellarBrightness",
            at = "float planetaryOrbitalRadius = orbitalDistance / (float) DISTANCE_UNITS_PER_AU",
            replacedBy = "float planetaryOrbitalRadius = orbitalDistance / 100f",
            fails = "expected:<0.25> but was:<1.1170921814622757E-9>", on = "2026-10-17")
    @Test
    public void brightnessFallsWithTheSquareOfDistanceExactly() {
        assertEquals(0.25, AstronomicalBodyHelper.getStellarBrightness(sunLikeStar(), AU * 2), 1e-9);
    }

    // The tick-taking overloads of the theta helpers do NOT touch the mod proxy — only the no-arg
    // forms do, which is what the class note above excludes. They carry the same law, so the wrap
    // is checkable here as well as in the integration test.

    /**
     * The orbital angle wraps once per period.
     */
    @RedWitness(member = "AstronomicalBodyHelper#getOrbitalPeriod",
            at = "orbitalDistance / (double) DISTANCE_UNITS_PER_AU, 3)", replacedBy = "orbitalDistance / 100d, 3)",
            fails = "expected:<1.5707963267948966> but was:<8.584828652863555E-7>", on = "2026-10-17")
    @Test
    public void orbitalThetaWrapsOncePerPeriod() {
        long periodTicks = (long) (48.0 * 24000.0);
        assertEquals(0.0, AstronomicalBodyHelper.getOrbitalThetaAt(AU, 1.0f, 0L), 1e-9);
        assertEquals(Math.PI / 2.0,
                AstronomicalBodyHelper.getOrbitalThetaAt(AU, 1.0f, periodTicks / 4L), 1e-9);
        assertEquals(0.0, AstronomicalBodyHelper.getOrbitalThetaAt(AU, 1.0f, periodTicks), 1e-9);
    }

    /**
     * A degenerate orbit answers a real angle, never NaN.
     *
     * <p>The ZERO-DISTANCE legs are the ones the guards exist for: a period of 0 makes
     * {@code tick % period} NaN. The massless-parent leg is a different claim — a moon of a body with
     * no mass never moves, because its period is {@code Infinity} — and the guard is NOT what holds
     * it: {@code tick % Infinity / Infinity} is already 0 (measured 2026-09-29: with the moon guard
     * removed, that leg stayed green).</p>
     */
    @RedWitness(verdict = "a zero period is not NaN", member = "AstronomicalBodyHelper#getMoonOrbitalThetaAt",
            at = "if (!(periodTicks > 0d) || Double.isInfinite(periodTicks))", replacedBy = "if (Boolean.FALSE)",
            fails = "a moon at zero distance has a zero period, and must not answer NaN expected:<0.0> but was:<NaN>",
            on = "2026-10-19")
    @RedWitness(verdict = "a massless parent holds its moon still", member = "AstronomicalBodyHelper#getMoonOrbitalPeriod",
            at = "/ planetaryMass, 0.5d)", replacedBy = "/ Math.max(planetaryMass, 0.05f), 0.5d)",
            fails = "expected:<0.0> but was:<3.4454888921967097E-6>", on = "2026-10-17")
    @Test
    public void aDegenerateOrbitStaysAddressableRatherThanNaN() {
        assertEquals(0.0, AstronomicalBodyHelper.getOrbitalThetaAt(0, 1.0f, 12345L), 1e-9);
        assertEquals("a moon at zero distance has a zero period, and must not answer NaN", 0.0,
                AstronomicalBodyHelper.getMoonOrbitalThetaAt(0, 1.0f, 12345L), 1e-9);
        assertEquals(0.0, AstronomicalBodyHelper.getMoonOrbitalThetaAt(AU, 0f, 12345L), 1e-9);
    }

    /**
     * The low-orbit views size a body by a HEIGHT — a station's altitude, the 190 a station sky puts
     * its sun at, the player's height above the horizon — and draw it as they did before the
     * distance unit became a length: base size at a height of 100, inversely with height.
     *
     * <p>Acceptance, stated before the code: 1 at 100, 100/190 at the station sky's sun height, and
     * 0.5 at 200. The numbers are the pre-change law {@code 100 / h}, which is what these views drew
     * while {@code getBodySizeMultiplier}'s numerator was 100; that numerator is now
     * {@link AstronomicalBodyHelper#DISTANCE_UNITS_PER_AU}, which no height is in.</p>
     *
     * <p>What this does not see: that the renderers call this law. They are client GL code and no
     * tier here reads a drawn size.</p>
     */
    @RedWitness(member = "AstronomicalBodyHelper#getSizeMultiplierAtHeight", at = "return REFERENCE_VIEW_HEIGHT / height",
            replacedBy = "return getBodySizeMultiplier(height)",
            fails = "size at heights 100, 190, 200: [14959.79, 7873.5737, 7479.895]", on = "2026-10-17")
    @Test
    public void aLowOrbitViewSizesABodyByHeightNotByTheDistanceUnit() {
        // One verdict over the three samples. The slack is ZERO: the law is one float division,
        // 100f / h, and each expected value is that same division (or exact in float).
        float[] expected = {1.0f, 100f / 190f, 0.5f};
        float[] actual = {
                AstronomicalBodyHelper.getSizeMultiplierAtHeight(100f),
                AstronomicalBodyHelper.getSizeMultiplierAtHeight(190f),
                AstronomicalBodyHelper.getSizeMultiplierAtHeight(200f)};
        org.junit.Assert.assertArrayEquals("size at heights 100, 190, 200: "
                + java.util.Arrays.toString(actual), expected, actual, 0f);
    }

    /**
     * The floor the insolation law guarantees, from INV-NAV-04: never zero, never NaN, never infinite,
     * never below {@code 1e-9}. The figure is the clause's own; it is the bound every consumer that
     * takes a logarithm of the answer (the eye's light level) or divides by it rests on.
     */
    private static final double BRIGHTNESS_FLOOR = 1.0e-9d;

    /** INV-NAV-04's law, one verifier: the answer is a finite number at or above the floor. */
    private static void assertBrightnessIsUsable(String kase, double brightness) {
        assertTrue("INV-NAV-04: getStellarBrightness answered " + brightness + " for " + kase
                        + " -- it must be finite and at least " + BRIGHTNESS_FLOOR,
                Double.isFinite(brightness) && brightness >= BRIGHTNESS_FLOOR);
    }

    /**
     * INV-NAV-04, the safety half: whatever the star and the orbit, the insolation is a usable number.
     *
     * <p>Generated over the whole input domain, the absurd included, by class: no star at all; an orbit
     * at or below zero; a dark star (zero size, or zero temperature) whose physical flux is exactly 0; a
     * star whose size is NaN; a star whose size is infinite (whose flux is infinite, or NaN where the
     * temperature is 0); a real star so far out that its flux falls below the floor; and an ordinary
     * star at an ordinary orbit, the case that keeps the sweep honest about the floor not being the
     * only answer. Each class is counted at the call and must be visited at least
     * {@link #MIN_VISITS_PER_CLASS} times. Black holes and their ordinary twins are both drawn.</p>
     *
     * <p>What this does not see: the liveness half (the floor never swallows a real answer) is
     * {@link #anOrdinaryStarsLightIsTheInverseSquareOfItsDistanceAndTheFloorDoesNotTouchIt}.</p>
     */
    @Pins("INV-NAV-04")
    @RedWitness(verdict = "not a number", member = "AstronomicalBodyHelper#getStellarBrightness",
            at = "!Double.isFinite(brightness) ||", replacedBy = "",
            fails = "INV-NAV-04: getStellarBrightness answered NaN", on = "2026-10-21")
    @RedWitness(verdict = "zero", member = "AstronomicalBodyHelper#getStellarBrightness",
            at = "|| brightness < MIN_BRIGHTNESS", replacedBy = "",
            fails = "INV-NAV-04: getStellarBrightness answered 0.0", on = "2026-10-21")
    @Test
    public void noStarAndNoOrbitCanMakeTheInsolationZeroOrNotANumber() {
        int au = AstronomicalBodyHelper.DISTANCE_UNITS_PER_AU;
        float[] sizes = {0f, 1e-30f, 1f, 40f, Float.MAX_VALUE, Float.NaN, Float.POSITIVE_INFINITY};
        int[] temperatures = {0, 1, AstronomicalBodyHelper.TEMPERATURE_UNITS_PER_SOL, 1_000, Integer.MAX_VALUE, -50};
        long[] distances = {Long.MIN_VALUE, -1L, 0L, 1L, au, 30L * au, 1_000_000L * au, Long.MAX_VALUE};

        int noStar = 0;
        int noOrbit = 0;
        int dark = 0;
        int nanSize = 0;
        int infiniteSize = 0;
        int ordinary = 0;
        for (long distance : distances) {
            assertBrightnessIsUsable("no star at distance " + distance,
                    AstronomicalBodyHelper.getStellarBrightness(null, distance));
            noStar++;
            for (float size : sizes) {
                for (int temperature : temperatures) {
                    for (boolean blackHole : new boolean[]{false, true}) {
                        StellarBody star = new StellarBody();
                        star.setSize(size);
                        star.setTemperature(temperature);
                        star.setBlackHole(blackHole);
                        String kase = "size " + size + ", temperature " + temperature + ", black hole "
                                + blackHole + ", distance " + distance;

                        double brightness = AstronomicalBodyHelper.getStellarBrightness(star, distance);

                        assertBrightnessIsUsable(kase, brightness);
                        if (distance <= 0) {
                            noOrbit++;
                        } else if (Float.isNaN(size)) {
                            nanSize++;
                        } else if (Float.isInfinite(size)) {
                            infiniteSize++;
                        } else if (size == 0f || temperature == 0) {
                            dark++;
                        } else {
                            ordinary++;
                        }
                    }
                }
            }
        }

        // Arrival: the sweep reached every class the law is about.
        requireArranged("visits: no star " + noStar, noStar >= MIN_VISITS_PER_CLASS);
        requireArranged("visits: no orbit " + noOrbit, noOrbit >= MIN_VISITS_PER_CLASS);
        requireArranged("visits: dark star " + dark, dark >= MIN_VISITS_PER_CLASS);
        requireArranged("visits: NaN size " + nanSize, nanSize >= MIN_VISITS_PER_CLASS);
        requireArranged("visits: infinite size " + infiniteSize, infiniteSize >= MIN_VISITS_PER_CLASS);
        requireArranged("visits: ordinary " + ordinary, ordinary >= MIN_VISITS_PER_CLASS);
    }

    /**
     * The least number of calls each input class of the floor sweep must receive. Derived from the
     * sweep's size: the smallest class, "no star", gets one call per drawn distance (8), so 8 is what
     * the grid delivers when nothing is skipped; any class below it means a branch of the generator
     * stopped reaching the subject.
     */
    private static final int MIN_VISITS_PER_CLASS = 8;

    /**
     * INV-NAV-04, the liveness half: the floor is a guard, not an answer. For a star with exactly Sol's
     * size and temperature (no companions, no black hole) the light at {@code d} AU is {@code 1 / d^2}
     * of the light at one AU -- the inverse-square law, with INV-NAV-03's "1 at Earth baseline" as its
     * unit -- and that is what comes back, including just above the floor, where a guard that clamped
     * too eagerly would answer the floor instead.
     *
     * <p>The oracle is the physics, not the subject: the expected value is {@code 1 / d^2} computed here
     * from the declared distance. The tolerance is the precision the code claims for the orbit: it
     * converts the distance to AU in {@code float} (a relative error of at most 2^-24 per rounding,
     * squared into the answer), so {@code 1e-6} relative is two orders above what the conversion can
     * cost and below anything a wrong exponent or a clamp could produce.</p>
     */
    @Pins("INV-NAV-04")
    @RedWitness(member = "AstronomicalBodyHelper#getStellarBrightness", at = "return brightness;",
            replacedBy = "return MIN_BRIGHTNESS;", fails = "INV-NAV-04 liveness: a Sol at 0.5 AU", on = "2026-10-21")
    @Test
    public void anOrdinaryStarsLightIsTheInverseSquareOfItsDistanceAndTheFloorDoesNotTouchIt() {
        double relativeTolerance = 1e-6d;
        // The last two sit just either side of the floor: 1/d^2 = 2e-9 and 0.5e-9.
        double[] distancesAu = {0.5d, 1d, 2d, 10d, 1_000d, Math.sqrt(1d / 2e-9d), Math.sqrt(1d / 0.5e-9d)};
        StellarBody sol = new StellarBody();
        sol.setSize(1f);
        sol.setTemperature(AstronomicalBodyHelper.TEMPERATURE_UNITS_PER_SOL);

        int aboveTheFloor = 0;
        for (double au : distancesAu) {
            // An orbit is a whole number of distance units, so the orbit actually placed is the rounded
            // one, and the expected light is computed from THAT orbit (in AU, by the unit's definition)
            // -- rounding to the unit is the experiment's quantisation, not the subject's error.
            long distance = Math.round(au * AstronomicalBodyHelper.DISTANCE_UNITS_PER_AU);
            double placedAu = distance / (double) AstronomicalBodyHelper.DISTANCE_UNITS_PER_AU;
            double physical = 1d / (placedAu * placedAu);
            double expected = Math.max(physical, BRIGHTNESS_FLOOR);

            double brightness = AstronomicalBodyHelper.getStellarBrightness(sol, distance);

            assertEquals("INV-NAV-04 liveness: a Sol at " + au + " AU must deliver 1/d^2 = " + physical
                            + " (or the floor where that is below it), got " + brightness,
                    expected, brightness, expected * relativeTolerance);
            if (physical > BRIGHTNESS_FLOOR) {
                aboveTheFloor++;
            }
        }
        requireArranged("every distance but the last is above the floor: " + aboveTheFloor + " of "
                + distancesAu.length, distancesAu.length - 1 == aboveTheFloor);
    }

}
