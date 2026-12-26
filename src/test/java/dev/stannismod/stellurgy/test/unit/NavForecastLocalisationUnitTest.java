package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.navigation.NavForecastLines;
import dev.stannismod.stellurgy.navigation.NavLineSpec;
import dev.stannismod.stellurgy.test.MinecraftBootstrap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * MECH-HYP-15 localisation law at the member the client forecast box calls to render each line:
 * {@link NavLineSpec#render} applies a catalogue translator to the line's key and combines it with
 * the pure-built suffix or arguments, never handing a raw {@code msg.*} key to the player. Real
 * {@code en_us.lang} and {@code ru_ru.lang} catalogues from the classpath are read into local maps
 * with vanilla's line syntax; no global language map or static locale is mutated.
 */
public class NavForecastLocalisationUnitTest {

    @BeforeClass
    public static void bootstrapVanilla() {
        MinecraftBootstrap.ensure();
    }

    @Test
    @Pins("MECH-HYP-15")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavLineSpec#render",
            note = "replaced translator.apply(key) with the key itself in NavLineSpec.render so lines are built from raw lang keys",
            fails = "java.lang.AssertionError: EN forecast label renders catalogue text, not a raw key: msg.navcomputer.drivepower 2400",
            on = "2026-12-25", verdict = "render-uses-raw-key-instead-of-translation")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavLineSpec#render",
            note = "dropped the translated label and separator from NavLineSpec.render LABEL branch so it returns only the numeric suffix",
            fails = "java.lang.AssertionError: RU forecast label starts with its ru_RU.lang label text",
            on = "2026-12-25", verdict = "label-render-omits-catalogue-label")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavLineSpec#render",
            note = "removed the single space separator between label and suffix in NavLineSpec.render LABEL branch",
            fails = "org.junit.ComparisonFailure: RU forecast label keeps one space between label and numeric suffix expected:<Мощность привода:[ ]2400> but was:<Мощность привода:[]2400>",
            on = "2026-12-25", verdict = "label-render-missing-space-separator")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavLineSpec#render",
            note = "returned the unformatted translated template in NavLineSpec.render FMT branch without substituting args",
            fails = "org.junit.ComparisonFailure: FMT distance renders EN catalogue template with its argument substituted expected:<Distance: [2.50] ly> but was:<Distance: [%s] ly>",
            on = "2026-12-25", verdict = "fmt-render-leaves-placeholder")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavLineSpec#render",
            note = "made NavLineSpec.render RAW branch return the raw key instead of its translated catalogue sentence",
            fails = "org.junit.ComparisonFailure: linked forecast verdict renders the EN catalogue verdict sentence expected:<[Warning: not enough energy aboard for the whole flight]> but was:<[msg.jumpgate.energyshortfall]>",
            on = "2026-12-25", verdict = "raw-verdict-returns-lang-key")
    public void forecastLinesLocaliseFromCataloguesWithoutRawKeys() throws IOException {
        Map<String, String> en = readCatalogue("assets/stellurgy/lang/en_us.lang");
        Map<String, String> ru = readCatalogue("assets/stellurgy/lang/ru_ru.lang");
        // Missing keys fall back to the key itself, exactly as vanilla's locale translator does.
        Function<String, String> enTr = key -> en.getOrDefault(key, key);
        Function<String, String> ruTr = key -> ru.getOrDefault(key, key);

        // Experiment fixture doses: non-zero snapshot values chosen for this scenario; expected
        // suffixes ("2400", "2.50") are written from those declared inputs, never from a test run.
        NavForecastLines.NavForecastInput input = new NavForecastLines.NavForecastInput(
                true, true, 2400L, 32000L, 40000L, 4, 80000L,
                true, 12L, true, false, true, 45L,
                true, 9000L, 12000L, true, 3L,
                "msg.jumpgate.energyshortfall", 2);
        List<NavLineSpec> specs = NavForecastLines.build(input);
        List<String> enLines = renderAll(specs, enTr);
        List<String> ruLines = renderAll(specs, ruTr);

        assertFalse("EN forecast label renders catalogue text, not a raw key: " + enLines.get(0),
                enLines.get(0).startsWith("msg."));
        assertTrue("RU forecast label starts with its ru_RU.lang label text",
                ruLines.get(0).startsWith(ru.get("msg.navcomputer.drivepower")));
        assertEquals("RU forecast label keeps one space between label and numeric suffix",
                ru.get("msg.navcomputer.drivepower") + " 2400", ruLines.get(0));

        NavLineSpec fmtSpec = NavLineSpec.fmt("msg.navcomputer.dist_ly", "text", "2.50");
        String fmtEn = fmtSpec.render(enTr);
        assertEquals("FMT distance renders EN catalogue template with its argument substituted",
                en.get("msg.navcomputer.dist_ly").replace("%s", "2.50"), fmtEn);

        NavLineSpec verdictSpec = specs.get(specs.size() - 1);
        String verdictEn = verdictSpec.render(enTr);
        assertEquals("linked forecast verdict renders the EN catalogue verdict sentence",
                en.get("msg.jumpgate.energyshortfall"), verdictEn);
    }

    private static List<String> renderAll(List<NavLineSpec> specs, Function<String, String> tr) {
        List<String> out = new ArrayList<>(specs.size());
        for (NavLineSpec spec : specs) {
            out.add(spec.render(tr));
        }
        return out;
    }

    /** Vanilla .lang syntax: UTF-8 lines, skip empty and '#' comment lines, split on first '='. */
    private static Map<String, String> readCatalogue(String resourcePath) throws IOException {
        InputStream in = NavForecastLocalisationUnitTest.class.getClassLoader().getResourceAsStream(resourcePath);
        if (in == null) {
            throw new IOException("catalogue resource not on classpath: " + resourcePath);
        }
        Map<String, String> map = new HashMap<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (!line.isEmpty() && line.charAt(0) != '#') {
                    int eq = line.indexOf('=');
                    if (eq >= 0) {
                        map.put(line.substring(0, eq), line.substring(eq + 1));
                    }
                }
            }
        }
        return map;
    }
}
