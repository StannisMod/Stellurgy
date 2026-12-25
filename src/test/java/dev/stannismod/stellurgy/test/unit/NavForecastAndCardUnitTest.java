package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.navigation.NavCardFormat;
import dev.stannismod.stellurgy.navigation.NavDossierLines;
import dev.stannismod.stellurgy.navigation.NavForecastLines;
import dev.stannismod.stellurgy.navigation.NavLineSpec;
import dev.stannismod.stellurgy.navigation.NavPhase;
import dev.stannismod.stellurgy.space.GalacticCoord;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.universe.InfoTier;
import dev.stannismod.stellurgy.universe.PlanetInfoField;
import dev.stannismod.stellurgy.universe.SystemBodyKind;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The right panel's pure line laws — the forecast's honesty rules, the dossier's tier ladder and
 * malformed-value skips, the card's unit boundary — and the phase that smears the console's
 * periodic server work over its period.
 */
public class NavForecastAndCardUnitTest {

    /**
     * MECH-HYP-15 (the pure half): the forecast lines decided from one snapshot. Off the ship there
     * is one hard line; with no snapshot one muted line; a direct crossing gets the direct-mode
     * lines and never an ETA or flight-energy line; whatever the mode, the verdict is last and is
     * the panel's only verdict.
     */
    @Test
    @Pins("MECH-HYP-15")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavForecastLines#build",
            at = "if (in.hasTarget && !in.directCrossing) {",
            replacedBy = "if (in.hasTarget && in.directCrossing) {",
            fails = "a direct crossing spends one burst and takes no time: its forecast must not carry an ETA line",
            on = "2026-12-23", verdict = "direct-mode-shows-eta")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavForecastLines#build",
            note = "appended a flightcost line inside the direct-crossing branch of NavForecastLines.build",
            fails = "java.lang.AssertionError: a direct crossing spends one burst and takes no time: its forecast must not carry a flight-energy line",
            on = "2026-12-25", verdict = "direct-mode-shows-flight-energy")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavForecastLines#build",
            note = "changed the direct-mode marker line key in NavForecastLines.build from mode_direct to mode_wrong",
            fails = "java.lang.AssertionError at dev.stannismod.stellurgy.test.unit.NavForecastAndCardUnitTest.forecastLinesFollowTheDirectAndHyperspaceModes(NavForecastAndCardUnitTest.java:56)",
            on = "2026-12-25", verdict = "direct-mode-missing-mode-key")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavForecastLines#build",
            note = "changed the direct_instant line key in NavForecastLines.build to a wrong key",
            fails = "java.lang.AssertionError at dev.stannismod.stellurgy.test.unit.NavForecastAndCardUnitTest.forecastLinesFollowTheDirectAndHyperspaceModes(NavForecastAndCardUnitTest.java:57)",
            on = "2026-12-25", verdict = "direct-mode-missing-instant-key")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavForecastLines#build",
            note = "changed the direct_burst_only line key in NavForecastLines.build to a wrong key",
            fails = "java.lang.AssertionError at dev.stannismod.stellurgy.test.unit.NavForecastAndCardUnitTest.forecastLinesFollowTheDirectAndHyperspaceModes(NavForecastAndCardUnitTest.java:58)",
            on = "2026-12-25", verdict = "direct-mode-missing-burst-only-key")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavForecastLines#build",
            note = "changed no-snapshot line colour role in NavForecastLines.build from muted to text",
            fails = "java.lang.AssertionError: expected:<[NavLineSpec[RAW msg.navcomputer.noforecast role=muted]]> but was:<[NavLineSpec[RAW msg.navcomputer.noforecast role=text]]>",
            on = "2026-12-25", verdict = "no-snapshot-line-role-not-muted")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavForecastLines#build",
            note = "changed unlinked not-on-ship line colour role in NavForecastLines.build from hard to adv",
            fails = "java.lang.AssertionError: expected:<[NavLineSpec[RAW msg.navcomputer.notonship role=hard verdict]]> but was:<[NavLineSpec[RAW msg.navcomputer.notonship role=adv verdict]]>",
            on = "2026-12-25", verdict = "off-ship-line-role-not-hard")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavForecastLines#build",
            note = "shifted drivePower value by +1 in the drivepower label of NavForecastLines.build",
            fails = "java.lang.AssertionError: expected:<[NavLineSpec[LABEL msg.navcomputer.drivepower '2400' role=text], NavLineSpec[LABEL msg.navcomputer.burst '32000/40000' role=text], NavLineSpec[LABEL msg.navcomputer.capacitors '4 (80000)' role=text], NavLineSpec[LABEL msg.navcomputer.cooldown '12s' role=text], NavLineSpec[LABEL msg.navcomputer.eta '45s' role=text], NavLineSpec[LABEL msg.navcomputer.flightcost '9000/12000' role=text], NavLineSpec[LABEL msg.navcomputer.hullexposed '3' role=text], NavLineSpec[RAW msg.jumpgate.energyshortfall role=adv verdict]]> but was:<[NavLineSpec[LABEL msg.navcomputer.drivepower '2401' role=text], NavLineSpec[LABEL msg.navcomputer.burst '32000/40000' role=text], NavLineSpec[LABEL msg.navcomputer.capacitors '4 (80000)' role=text], NavLineSpec[LABEL msg.navcomputer.cooldown '12s' role=text], NavLineSpec[LABEL msg.navcomputer.eta '45s' role=text], NavLineSpec[LABEL msg.navcomputer.flightcost '9000/12000' role=text], NavLineSpec[LABEL msg.navcomputer.hullexposed '3' role=text], NavLineSpec[RAW msg.jumpgate.energyshortfall role=adv verdict]]>",
            on = "2026-12-25", verdict = "hyperspace-drive-power-value")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavForecastLines#toneRole",
            note = "changed toneRole for verdictTone 0 from ready to adv",
            fails = "java.lang.AssertionError: expected:<[NavLineSpec[LABEL msg.navcomputer.drivepower '2400' role=text], NavLineSpec[LABEL msg.navcomputer.burst '32000/40000' role=text], NavLineSpec[LABEL msg.navcomputer.capacitors '4 (80000)' role=text], NavLineSpec[LABEL msg.navcomputer.cooldown '12s' role=text], NavLineSpec[RAW msg.navcomputer.mode_direct role=text], NavLineSpec[RAW msg.navcomputer.direct_instant role=text], NavLineSpec[RAW msg.navcomputer.direct_burst_only role=text], NavLineSpec[RAW msg.navcomputer.ready role=ready verdict]]> but was:<[NavLineSpec[LABEL msg.navcomputer.drivepower '2400' role=text], NavLineSpec[LABEL msg.navcomputer.burst '32000/40000' role=text], NavLineSpec[LABEL msg.navcomputer.capacitors '4 (80000)' role=text], NavLineSpec[LABEL msg.navcomputer.cooldown '12s' role=text], NavLineSpec[RAW msg.navcomputer.mode_direct role=text], NavLineSpec[RAW msg.navcomputer.direct_instant role=text], NavLineSpec[RAW msg.navcomputer.direct_burst_only role=text], NavLineSpec[RAW msg.navcomputer.ready role=adv verdict]]>",
            on = "2026-12-25", verdict = "verdict-tone-zero-not-ready-role")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavForecastLines#toneRole",
            note = "changed toneRole fallback colour role for hard tone from hard to ready",
            fails = "java.lang.AssertionError: tone two is the hard role expected:<NavLineSpec[RAW msg.jumpgate.energyshortfall role=hard verdict]> but was:<NavLineSpec[RAW msg.jumpgate.energyshortfall role=ready verdict]>",
            on = "2026-12-25", verdict = "verdict-tone-two-not-hard-role")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavLineSpec#render",
            note = "replaced translator.apply(key) with key itself in NavLineSpec.render so rendered forecast lines carry raw keys",
            fails = "java.lang.AssertionError: expected:<[Drive power: 2400, Capacitor: 32000/40000, Capacitors (capacity): 4 (80000), Ready in: 12s, Flight time: 45s, Energy for the flight: 9000/12000, Hull outside the window (blocks): 3, Not enough stored energy]> but was:<[msg.navcomputer.drivepower 2400, msg.navcomputer.burst 32000/40000, msg.navcomputer.capacitors 4 (80000), msg.navcomputer.cooldown 12s, msg.navcomputer.eta 45s, msg.navcomputer.flightcost 9000/12000, msg.navcomputer.hullexposed 3, msg.jumpgate.energyshortfall]>",
            on = "2026-12-25", verdict = "forecast-render-returns-raw-keys")
    public void forecastLinesFollowTheDirectAndHyperspaceModes() {
        List<NavLineSpec> direct = NavForecastLines.build(tableInput(
                true, true, true, true, true, true, true, true, "msg.jumpgate.energyshortfall", 1));
        assertFalse("a direct crossing spends one burst and takes no time: its forecast must not carry an ETA line",
                hasKey(direct, "msg.navcomputer.eta"));
        assertFalse("a direct crossing spends one burst and takes no time: its forecast must not carry a flight-energy line",
                hasKey(direct, "msg.navcomputer.flightcost"));
        assertTrue(hasKey(direct, "msg.navcomputer.mode_direct"));
        assertTrue(hasKey(direct, "msg.navcomputer.direct_instant"));
        assertTrue(hasKey(direct, "msg.navcomputer.direct_burst_only"));

        List<NavLineSpec> noSnapshot = NavForecastLines.build(tableInput(
                false, true, true, true, true, true, true, true, null, 0));
        assertEquals(Collections.singletonList(NavLineSpec.raw("msg.navcomputer.noforecast", "muted", false)),
                noSnapshot);
        assertFalse("the no-forecast line is a state, not a verdict", noSnapshot.get(0).isVerdict());

        List<NavLineSpec> unlinked = NavForecastLines.build(tableInput(
                true, false, true, true, true, true, true, true, null, 0));
        assertEquals(Collections.singletonList(NavLineSpec.raw("msg.navcomputer.notonship", "hard", true)),
                unlinked);
        assertTrue("the not-on-ship line is itself the verdict", unlinked.get(0).isVerdict());

        List<NavLineSpec> hyperspace = NavForecastLines.build(tableInput(
                true, true, true, true, false, true, true, true, "msg.jumpgate.energyshortfall", 1));
        assertEquals(Arrays.asList(
                NavLineSpec.label("msg.navcomputer.drivepower", "2400", "text"),
                NavLineSpec.label("msg.navcomputer.burst", "32000/40000", "text"),
                NavLineSpec.label("msg.navcomputer.capacitors", "4 (80000)", "text"),
                NavLineSpec.label("msg.navcomputer.cooldown", "12s", "text"),
                NavLineSpec.label("msg.navcomputer.eta", "45s", "text"),
                NavLineSpec.label("msg.navcomputer.flightcost", "9000/12000", "text"),
                NavLineSpec.label("msg.navcomputer.hullexposed", "3", "text"),
                NavLineSpec.raw("msg.jumpgate.energyshortfall", "adv", true)), hyperspace);
        int verdicts = 0;
        for (NavLineSpec line : hyperspace) {
            if (line.isVerdict()) {
                verdicts++;
            }
        }
        assertEquals("the linked forecast carries exactly one verdict", 1, verdicts);
        assertTrue("the verdict is the last line of the linked forecast",
                hyperspace.get(hyperspace.size() - 1).isVerdict());

        List<NavLineSpec> directMode = NavForecastLines.build(tableInput(
                true, true, true, true, true, false, false, false, null, 0));
        assertEquals(Arrays.asList(
                NavLineSpec.label("msg.navcomputer.drivepower", "2400", "text"),
                NavLineSpec.label("msg.navcomputer.burst", "32000/40000", "text"),
                NavLineSpec.label("msg.navcomputer.capacitors", "4 (80000)", "text"),
                NavLineSpec.label("msg.navcomputer.cooldown", "12s", "text"),
                NavLineSpec.raw("msg.navcomputer.mode_direct", "text", false),
                NavLineSpec.raw("msg.navcomputer.direct_instant", "text", false),
                NavLineSpec.raw("msg.navcomputer.direct_burst_only", "text", false),
                NavLineSpec.raw("msg.navcomputer.ready", "ready", true)), directMode);

        List<NavLineSpec> ready = NavForecastLines.build(tableInput(
                true, true, false, false, false, false, false, false, null, 0));
        assertEquals("a snapshot that carried no verdict key stands on the ready key",
                NavLineSpec.raw("msg.navcomputer.ready", "ready", true),
                ready.get(ready.size() - 1));
        List<NavLineSpec> hard = NavForecastLines.build(tableInput(
                true, true, false, false, false, false, false, false, "msg.jumpgate.energyshortfall", 2));
        assertEquals("tone two is the hard role",
                NavLineSpec.raw("msg.jumpgate.energyshortfall", "hard", true),
                hard.get(hard.size() - 1));

        Map<String, String> tr = new HashMap<String, String>();
        tr.put("msg.navcomputer.drivepower", "Drive power:");
        tr.put("msg.navcomputer.burst", "Capacitor:");
        tr.put("msg.navcomputer.capacitors", "Capacitors (capacity):");
        tr.put("msg.navcomputer.cooldown", "Ready in:");
        tr.put("msg.navcomputer.eta", "Flight time:");
        tr.put("msg.navcomputer.flightcost", "Energy for the flight:");
        tr.put("msg.navcomputer.hullexposed", "Hull outside the window (blocks):");
        tr.put("msg.jumpgate.energyshortfall", "Not enough stored energy");
        List<String> rendered = new ArrayList<String>();
        for (NavLineSpec line : hyperspace) {
            rendered.add(line.render(key -> tr.get(key)));
        }
        assertEquals(Arrays.asList("Drive power: 2400", "Capacitor: 32000/40000",
                "Capacitors (capacity): 4 (80000)", "Ready in: 12s", "Flight time: 45s",
                "Energy for the flight: 9000/12000", "Hull outside the window (blocks): 3",
                "Not enough stored energy"), rendered);
    }

    /**
     * MECH-NVG-10 (the pure half): the dossier packs at most four lines, top-down with no holes,
     * each field only when the reply's tier has earned it and its value parses — a forged reply
     * that smuggles a biomes count past a telescope-tier selection shows nothing, and a malformed
     * value is skipped, never guessed.
     */
    @Test
    @Pins("MECH-NVG-10")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavDossierLines#pack",
            at = "if (fields.containsKey(PlanetInfoField.BIOMES) && PlanetInfoField.isVisible(PlanetInfoField.BIOMES, t)) {",
            replacedBy = "if (fields.containsKey(PlanetInfoField.BIOMES)) {",
            fails = "biomes are earned at approach tier: a telescope-tier dossier must not carry a biomes line",
            on = "2026-12-23", verdict = "telescope-biomes-visibility-bypassed")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavDossierLines#pack",
            note = "changed the pressure line key in NavDossierLines.pack from dossier_pressure to dossier_mass",
            fails = "org.junit.ComparisonFailure: expected:<...navcomputer.dossier_[pressure]> but was:<...navcomputer.dossier_[mass]>",
            on = "2026-12-25", verdict = "dossier-pressure-wrong-key")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavDossierLines#pack",
            note = "inverted the containsKey gate on dossier TEMPERATURE in NavDossierLines.pack so present temperature is skipped",
            fails = "java.lang.AssertionError: expected:<4> but was:<3>",
            on = "2026-12-25", verdict = "dossier-temperature-never-packed")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavDossierLines#pack",
            note = "swapped the temperature and mass blocks in NavDossierLines.pack so mass is packed before temperature",
            fails = "java.lang.AssertionError: expected:<[Pressure: 0.95 atm, Temp.: 268 K, Mass: 1.50 (Earth=1), Biomes: 14]> but was:<[Pressure: 0.95 atm, Mass: 1.50 (Earth=1), Temp.: 268 K, Biomes: 14]>",
            on = "2026-12-25", verdict = "dossier-field-order-mass-before-temp")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavDossierLines#pack",
            note = "made the pressure parse catch in NavDossierLines.pack add a placeholder pressure line instead of skipping",
            fails = "java.lang.AssertionError at dev.stannismod.stellurgy.test.unit.NavForecastAndCardUnitTest.dossierLinesRespectTheTierLadderAndSkipMalformedValues(NavForecastAndCardUnitTest.java:190)",
            on = "2026-12-25", verdict = "malformed-pressure-emits-line")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavDossierLines#pack",
            note = "dropped the isNaN guard from the mass finiteness check in NavDossierLines.pack",
            fails = "java.lang.AssertionError: a NaN mass is not a measurement",
            on = "2026-12-25", verdict = "nan-mass-packed-as-measurement")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavDossierLines#pack",
            note = "dropped the isInfinite guard from the mass finiteness check in NavDossierLines.pack",
            fails = "java.lang.AssertionError at dev.stannismod.stellurgy.test.unit.NavForecastAndCardUnitTest.dossierLinesRespectTheTierLadderAndSkipMalformedValues(NavForecastAndCardUnitTest.java:198)",
            on = "2026-12-25", verdict = "infinite-mass-packed-as-measurement")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavDossierLines#pack",
            note = "defaulted a null mass string to 1 before Double.parseDouble in NavDossierLines.pack instead of skipping",
            fails = "java.lang.AssertionError: a null value is skipped, not rendered",
            on = "2026-12-25", verdict = "null-mass-defaulted-to-one")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavDossierLines#pack",
            note = "changed NavDossierLines.pack null tier fallback from TELESCOPE to ORBIT",
            fails = "java.lang.AssertionError: a null tier is read as the coarsest one expected:<1> but was:<2>",
            on = "2026-12-25", verdict = "null-tier-treated-as-orbit")
    public void dossierLinesRespectTheTierLadderAndSkipMalformedValues() {
        Map<PlanetInfoField, String> smuggled = new HashMap<PlanetInfoField, String>();
        smuggled.put(PlanetInfoField.ATMOSPHERE_DENSITY, "95");
        smuggled.put(PlanetInfoField.BIOMES, "14");
        List<NavLineSpec> telescope = NavDossierLines.pack(InfoTier.TELESCOPE, smuggled);
        assertEquals("biomes are earned at approach tier: a telescope-tier dossier must not carry a biomes line",
                1, telescope.size());
        assertEquals("msg.navcomputer.dossier_pressure", telescope.get(0).key());
        assertEquals(Collections.emptyList(),
                NavDossierLines.pack(InfoTier.TELESCOPE, null));

        Map<PlanetInfoField, String> full = new HashMap<PlanetInfoField, String>();
        full.put(PlanetInfoField.ATMOSPHERE_DENSITY, "95");
        full.put(PlanetInfoField.TEMPERATURE, "268");
        full.put(PlanetInfoField.MASS, "1.5");
        full.put(PlanetInfoField.BIOMES, "14");
        assertEquals(4, NavDossierLines.pack(InfoTier.ORBIT, full).size());
        assertEquals("biomes are earned exactly at approach tier", 4,
                NavDossierLines.pack(InfoTier.APPROACH, full).size());
        Map<String, String> tr = new HashMap<String, String>();
        tr.put("msg.navcomputer.dossier_pressure", "Pressure: %s atm");
        tr.put("msg.navcomputer.dossier_temp", "Temp.: %s K");
        tr.put("msg.navcomputer.dossier_mass", "Mass: %s (Earth=1)");
        tr.put("msg.navcomputer.dossier_biomes", "Biomes: %s");
        List<String> rendered = new ArrayList<String>();
        for (NavLineSpec line : NavDossierLines.pack(InfoTier.ORBIT, full)) {
            rendered.add(line.render(key -> tr.get(key)));
        }
        assertEquals(Arrays.asList("Pressure: 0.95 atm", "Temp.: 268 K",
                "Mass: 1.50 (Earth=1)", "Biomes: 14"), rendered);

        Map<PlanetInfoField, String> sparse = new HashMap<PlanetInfoField, String>();
        sparse.put(PlanetInfoField.MASS, "2");
        sparse.put(PlanetInfoField.TEMPERATURE, "268");
        List<NavLineSpec> compacted = NavDossierLines.pack(InfoTier.ORBIT, sparse);
        assertEquals(2, compacted.size());
        assertEquals("a skipped field leaves no hole: temperature precedes mass with nothing between",
                Arrays.asList("msg.navcomputer.dossier_temp", "msg.navcomputer.dossier_mass"),
                keysOf(compacted));

        Map<PlanetInfoField, String> malformed = new HashMap<PlanetInfoField, String>();
        malformed.put(PlanetInfoField.ATMOSPHERE_DENSITY, "abc");
        assertTrue(NavDossierLines.pack(InfoTier.TELESCOPE, malformed).isEmpty());
        malformed.put(PlanetInfoField.ATMOSPHERE_DENSITY, " 95a ");
        assertTrue(NavDossierLines.pack(InfoTier.TELESCOPE, malformed).isEmpty());
        malformed.put(PlanetInfoField.ATMOSPHERE_DENSITY, "");
        assertTrue(NavDossierLines.pack(InfoTier.TELESCOPE, malformed).isEmpty());
        malformed.put(PlanetInfoField.MASS, "NaN");
        assertTrue("a NaN mass is not a measurement", NavDossierLines.pack(InfoTier.TELESCOPE, malformed).isEmpty());
        malformed.put(PlanetInfoField.MASS, "Infinity");
        assertTrue(NavDossierLines.pack(InfoTier.TELESCOPE, malformed).isEmpty());
        malformed.put(PlanetInfoField.MASS, "-Infinity");
        assertTrue(NavDossierLines.pack(InfoTier.TELESCOPE, malformed).isEmpty());
        malformed.put(PlanetInfoField.MASS, null);
        assertTrue("a null value is skipped, not rendered", NavDossierLines.pack(InfoTier.TELESCOPE, malformed).isEmpty());
        malformed.put(PlanetInfoField.MASS, "2");
        assertEquals(1, NavDossierLines.pack(InfoTier.TELESCOPE, malformed).size());

        Locale original = Locale.getDefault();
        try {
            Locale.setDefault(Locale.GERMANY);
            List<NavLineSpec> german = NavDossierLines.pack(InfoTier.TELESCOPE,
                    Collections.singletonMap(PlanetInfoField.MASS, "1.5"));
            assertEquals("the decimal point is the line law's, not the machine locale's",
                    "Mass: 1.50 (Earth=1)", german.get(0).render(key -> tr.get(key)));
        } finally {
            Locale.setDefault(original);
        }
        assertEquals("a null tier is read as the coarsest one", 1,
                NavDossierLines.pack(null, smuggled).size());
    }

    /**
     * INV-NVG-22: the card's distance line switches to light-years at exactly one light-year, so
     * the AU form never rounds to zero; the kind and tier keys cover every body kind and tier; the
     * numbers are formatted by the line's law, not the machine's locale.
     */
    @Test
    @Pins("INV-NVG-22")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavCardFormat#distanceLineSpec",
            at = "if (distanceBlocks < blocksPerLy) {",
            replacedBy = "if (distanceBlocks <= blocksPerLy) {",
            fails = "at exactly one light-year of separation the card distance line switches to light-years",
            on = "2026-12-23", verdict = "card-au-ly-boundary-off-by-one")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavCardFormat#distanceLineSpec",
            note = "changed the under-one-light-year branch of distanceLineSpec to emit the dist_ly key instead of dist_au",
            fails = "org.junit.ComparisonFailure: expected:<...sg.navcomputer.dist_[au]> but was:<...sg.navcomputer.dist_[ly]>",
            on = "2026-12-25", verdict = "card-au-branch-uses-ly-key")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavCardFormat#distanceLineSpec",
            note = "formatted the AU value in distanceLineSpec with Locale.GERMANY instead of Locale.ROOT",
            fails = "org.junit.ComparisonFailure: the decimal point is the line law's, not the machine locale's expected:<Distance: 0[.]47 AU> but was:<Distance: 0[,]47 AU>",
            on = "2026-12-25", verdict = "card-au-decimal-uses-default-locale")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavCardFormat#distanceLineSpec",
            note = "changed distanceLineSpec null-ship branch to emit dist_ly key instead of dist_unknown",
            fails = "org.junit.ComparisonFailure: without a ship coordinate the card says unknown, not zero expected:<Distance[ unknown]> but was:<Distance[: %s ly]>",
            on = "2026-12-25", verdict = "card-null-ship-not-unknown-key")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavCardFormat#kindKey",
            note = "changed kindKey STAR branch to return the planet key instead of kind_star",
            fails = "org.junit.ComparisonFailure: expected:<...sg.navcomputer.kind_[star]> but was:<...sg.navcomputer.kind_[planet]>",
            on = "2026-12-25", verdict = "card-kind-star-key")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavCardFormat#kindKey",
            note = "changed kindKey null fallback from PLANET to STAR",
            fails = "org.junit.ComparisonFailure: a null kind falls back to the planet key expected:<...sg.navcomputer.kind_[planet]> but was:<...sg.navcomputer.kind_[star]>",
            on = "2026-12-25", verdict = "card-null-kind-defaults-star")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavCardFormat#tierKey",
            note = "changed tierKey TELESCOPE branch to return tier_orbit key instead of tier_telescope",
            fails = "org.junit.ComparisonFailure: expected:<...sg.navcomputer.tier_[telescope]> but was:<...sg.navcomputer.tier_[orbit]>",
            on = "2026-12-25", verdict = "card-tier-telescope-key")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavCardFormat#tierKey",
            note = "changed tierKey null fallback from TELESCOPE to ORBIT",
            fails = "org.junit.ComparisonFailure: a null tier falls back to the telescope key expected:<...sg.navcomputer.tier_[telescope]> but was:<...sg.navcomputer.tier_[orbit]>",
            on = "2026-12-25", verdict = "card-null-tier-defaults-orbit")
    public void cardDistanceSwitchesToLightYearsAtOneLy() {
        GalacticCoord ship = GalacticCoord.ofSectorLocal(0L, 0L, 0L, 0L, 0L, 0L);
        GalacticCoord oneCellEast = GalacticCoord.ofSectorLocal(1L, 0L, 0L, 0L, 0L, 0L);
        double blocksPerAu = 16000000.0;
        double blocksPerLy = GalacticCoord.CELL;
        assertEquals("at exactly one light-year of separation the card distance line switches to light-years",
                "msg.navcomputer.dist_ly",
                NavCardFormat.distanceLineSpec(ship, oneCellEast, blocksPerAu, blocksPerLy).key());
        GalacticCoord near = GalacticCoord.ofSectorLocal(0L, 0L, 0L, 15000000L, 0L, 0L);
        assertEquals("msg.navcomputer.dist_au",
                NavCardFormat.distanceLineSpec(ship, near, blocksPerAu, blocksPerLy).key());
        assertEquals("a boundary a hair the other way is still AU", "msg.navcomputer.dist_au",
                NavCardFormat.distanceLineSpec(ship, oneCellEast, blocksPerAu, GalacticCoord.CELL + 1.0).key());
        assertEquals("a boundary a hair this way is light-years", "msg.navcomputer.dist_ly",
                NavCardFormat.distanceLineSpec(ship, oneCellEast, blocksPerAu, GalacticCoord.CELL - 1.0).key());

        Locale original = Locale.getDefault();
        try {
            Locale.setDefault(Locale.GERMANY);
            Map<String, String> tr = new HashMap<String, String>();
            tr.put("msg.navcomputer.dist_au", "Distance: %s AU");
            tr.put("msg.navcomputer.dist_ly", "Distance: %s ly");
            tr.put("msg.navcomputer.dist_unknown", "Distance unknown");
            assertEquals("the decimal point is the line law's, not the machine locale's",
                    "Distance: 0.47 AU",
                    NavCardFormat.distanceLineSpec(ship, near, 32000000.0, blocksPerLy)
                            .render(key -> tr.get(key)));
            assertEquals("Distance: 2.00 ly",
                    NavCardFormat.distanceLineSpec(ship, oneCellEast, blocksPerAu, 16000000.0)
                            .render(key -> tr.get(key)));
            assertEquals("without a ship coordinate the card says unknown, not zero",
                    "Distance unknown",
                    NavCardFormat.distanceLineSpec(null, near, blocksPerAu, blocksPerLy)
                            .render(key -> tr.get(key)));
        } finally {
            Locale.setDefault(original);
        }

        assertEquals("msg.navcomputer.kind_star", NavCardFormat.kindKey(SystemBodyKind.STAR));
        assertEquals("msg.navcomputer.kind_planet", NavCardFormat.kindKey(SystemBodyKind.PLANET));
        assertEquals("msg.navcomputer.kind_moon", NavCardFormat.kindKey(SystemBodyKind.MOON));
        assertEquals("msg.navcomputer.kind_belt", NavCardFormat.kindKey(SystemBodyKind.ASTEROID_BELT));
        assertEquals("msg.navcomputer.kind_station", NavCardFormat.kindKey(SystemBodyKind.STATION_SLOT));
        assertEquals("msg.navcomputer.kind_gas", NavCardFormat.kindKey(SystemBodyKind.GAS_GIANT));
        assertEquals("msg.navcomputer.kind_rogue", NavCardFormat.kindKey(SystemBodyKind.ROGUE_PLANET));
        assertEquals("a null kind falls back to the planet key",
                "msg.navcomputer.kind_planet", NavCardFormat.kindKey(null));
        assertEquals("msg.navcomputer.tier_telescope", NavCardFormat.tierKey(InfoTier.TELESCOPE));
        assertEquals("msg.navcomputer.tier_approach", NavCardFormat.tierKey(InfoTier.APPROACH));
        assertEquals("msg.navcomputer.tier_orbit", NavCardFormat.tierKey(InfoTier.ORBIT));
        assertEquals("a null tier falls back to the telescope key",
                "msg.navcomputer.tier_telescope", NavCardFormat.tierKey(null));
    }

    /**
     * INV-NVG-23: the console's periodic work fires at a phase fixed by its block position, so
     * neighbouring consoles do not fire on the same tick and a console's rhythm survives a restart.
     * The phase is always inside {@code [0, period)} for every int position, the extremes included.
     */
    @Test
    @Pins("INV-NVG-23")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavPhase#phase",
            at = "return (int) Math.floorMod(x * 31L + y * 17L + z * 13L, (long) period);",
            replacedBy = "return 0;",
            fails = "adjacent x positions take different phases modulo twenty because thirty-one and twenty are coprime",
            on = "2026-12-23", verdict = "phase-smear-collapsed-to-zero")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavPhase#phase",
            note = "dropped the y term from NavPhase.phase position hash so y neighbours share a phase",
            fails = "java.lang.AssertionError: adjacent y positions take different phases modulo twenty",
            on = "2026-12-25", verdict = "phase-neighbouring-y-same-phase")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavPhase#phase",
            note = "dropped the z term from NavPhase.phase position hash so z neighbours share a phase",
            fails = "java.lang.AssertionError: adjacent z positions take different phases modulo twenty",
            on = "2026-12-25", verdict = "phase-neighbouring-z-same-phase")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavPhase#phase",
            note = "added period to floorMod result in NavPhase.phase so phases fall in [period, 2*period) instead of [0, period)",
            fails = "java.lang.AssertionError: seed 10000: the phase stays inside [0, period) even at the int extremes",
            on = "2026-12-25", verdict = "phase-outside-period-range")
    public void phaseSmearKeepsNeighbouringConsolesOffTheSameTick() {
        assertTrue("adjacent x positions take different phases modulo twenty because thirty-one and twenty are coprime",
                NavPhase.phase(1, 0, 0, 20) != NavPhase.phase(0, 0, 0, 20));
        assertTrue("adjacent y positions take different phases modulo twenty",
                NavPhase.phase(0, 1, 0, 20) != NavPhase.phase(0, 0, 0, 20));
        assertTrue("adjacent z positions take different phases modulo twenty",
                NavPhase.phase(0, 0, 1, 20) != NavPhase.phase(0, 0, 0, 20));

        long seed = 10000L;
        Random random = new Random(seed);
        int[] extremes = {Integer.MIN_VALUE, Integer.MAX_VALUE, 0, -1, 1};
        for (int i = 0; i < 10000; i++) {
            int x = random.nextInt(6) == 0 ? extremes[random.nextInt(extremes.length)] : random.nextInt();
            int y = random.nextInt(6) == 0 ? extremes[random.nextInt(extremes.length)] : random.nextInt();
            int z = random.nextInt(6) == 0 ? extremes[random.nextInt(extremes.length)] : random.nextInt();
            int period = 1 + random.nextInt(1000);
            int phase = NavPhase.phase(x, y, z, period);
            assertTrue("seed 10000: the phase stays inside [0, period) even at the int extremes",
                    phase >= 0 && phase < period);
            assertEquals("seed 10000: the phase is a stable function of position and period",
                    phase, NavPhase.phase(x, y, z, period));
        }
        for (int i = 0; i < 1000; i++) {
            int x = random.nextInt(1001) - 500;
            int y = random.nextInt(1001) - 500;
            int z = random.nextInt(1001) - 500;
            assertTrue("seed 10000: neighbouring consoles never share a tick of a period-twenty cycle",
                    NavPhase.phase(x, y, z, 20) != NavPhase.phase(x + 1, y, z, 20));
        }
    }

    /**
     * INV-NVG-22: the distance runs through both cells' frames, so a galactic ship coordinate and
     * a zoned body entry (a pair whose lattices differ) always yield a number: the entry's zone
     * width and local offset both count, in AU under a light-year and in light-years past it.
     */
    @Test
    @Pins("INV-NVG-22")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavCardFormat#distanceLineSpec",
            at = "double distanceBlocks = dev.stannismod.stellurgy.space.CellFrames.STATIC.distanceBetween(shipCoord, pinCoord, 0L);",
            replacedBy = "double distanceBlocks = shipCoord.staticFrameDistanceTo(pinCoord.galacticCell().cellCentre());",
            fails = "the card's AU distance counts a zoned pin's zone-relative blocks and local offset against a galactic ship cell",
            on = "2026-12-24", verdict = "card-distance-collapsed-onto-the-zone-anchor-cell")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavCardFormat#distanceLineSpec",
            note = "divided light-year branch distance by blocksPerAu instead of blocksPerLy in distanceLineSpec",
            fails = "org.junit.ComparisonFailure: past a light-year the cross-lattice pair keeps its zone-relative blocks in the ly form expected:<Distance: [310.26] ly> but was:<Distance: [517093.79] ly>",
            on = "2026-12-25", verdict = "card-ly-value-scaled-by-au-divisor")
    public void cardDistanceMeasuresCrossLatticePairsThroughCellFrames() {
        Map<String, String> tr = new HashMap<String, String>();
        tr.put("msg.navcomputer.dist_au", "Distance: %s AU");
        tr.put("msg.navcomputer.dist_ly", "Distance: %s ly");
        GalacticCoord ship = GalacticCoord.ofSectorLocal(19L, 0L, 0L, 1000L, 0L, 0L);
        GalacticCoord zonedPin = GalacticCoord.inZone("19_0_0", 7200L, 1L, 2L, 3L, 100L, 200L, 300L);
        // The pin stands one zone cell (7200 blocks) east plus 100 local, two north plus 200 and
        // three deep plus 300 inside its anchor cell, against a ship 1000 blocks into that cell:
        // 6300/14600/21900 blocks through both frames, 45.1066... AU at 600 blocks per AU.
        assertEquals("the card's AU distance counts a zoned pin's zone-relative blocks and local"
                        + " offset against a galactic ship cell",
                "Distance: 45.11 AU",
                NavCardFormat.distanceLineSpec(ship, zonedPin, 600.0, 1000000.0)
                        .render(key -> tr.get(key)));
        GalacticCoord shipAtCellOrigin = GalacticCoord.ofSectorLocal(19L, 0L, 0L, 0L, 0L, 0L);
        GalacticCoord distantPin = GalacticCoord.inZone("25_3_7", 7200L, 1L, 0L, 0L, 500L, 0L, 0L);
        // Six galactic cells east of the ship's cell plus one zone cell and 500 local, three
        // cells north and seven deep: 310.2562... light-years at a million blocks per ly, past
        // the boundary with the zone-relative blocks still counted.
        assertEquals("past a light-year the cross-lattice pair keeps its zone-relative blocks in"
                        + " the ly form",
                "Distance: 310.26 ly",
                NavCardFormat.distanceLineSpec(shipAtCellOrigin, distantPin, 600.0, 1000000.0)
                        .render(key -> tr.get(key)));
    }

    /**
     * One forecast snapshot of the decision table: the numbers are the table's constants (a 2400
     * drive, a 32000-of-40000 burst, four capacitors of 80000, a 12 s cooldown, a 45 s ETA, 9000
     * of 12000 flight energy, 3 uncovered hull blocks) and the booleans say which lines the
     * snapshot carried.
     */
    private static NavForecastLines.NavForecastInput tableInput(boolean snapshotPresent, boolean linked,
            boolean hasCooldown, boolean hasTarget, boolean directCrossing, boolean hasEta,
            boolean hasFlightCost, boolean hasHullExposed, String verdictKey, int verdictTone) {
        return new NavForecastLines.NavForecastInput(snapshotPresent, linked,
                2400L, 32000L, 40000L, 4, 80000L,
                hasCooldown, 12L,
                hasTarget, directCrossing,
                hasEta, 45L,
                hasFlightCost, 9000L, 12000L,
                hasHullExposed, 3L,
                verdictKey, verdictTone);
    }

    private static boolean hasKey(List<NavLineSpec> lines, String key) {
        for (NavLineSpec line : lines) {
            if (line.key().equals(key)) {
                return true;
            }
        }
        return false;
    }

    private static List<String> keysOf(List<NavLineSpec> lines) {
        List<String> keys = new ArrayList<String>(lines.size());
        for (NavLineSpec line : lines) {
            keys.add(line.key());
        }
        return keys;
    }
}
