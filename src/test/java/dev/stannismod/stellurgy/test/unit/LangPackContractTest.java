package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.affs.config.ModConfig;
import dev.stannismod.stellurgy.api.propulsion.ContainmentDraw;
import dev.stannismod.stellurgy.test.contract.LangPackCheck;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import net.minecraft.client.resources.IResourcePack;
import net.minecraft.client.resources.LegacyV2Adapter;
import net.minecraft.client.resources.Locale;
import net.minecraft.client.resources.SimpleReloadableResourceManager;
import net.minecraft.client.resources.data.LanguageMetadataSection;
import net.minecraft.client.resources.data.LanguageMetadataSectionSerializer;
import net.minecraft.client.resources.data.MetadataSerializer;
import net.minecraft.client.resources.data.PackMetadataSection;
import net.minecraft.client.resources.data.PackMetadataSectionSerializer;
import net.minecraftforge.fml.client.FMLFileResourcePack;
import net.minecraftforge.fml.client.FMLFolderResourcePack;
import net.minecraftforge.fml.common.DummyModContainer;
import net.minecraftforge.fml.common.ModMetadata;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Pins the C7 pack/locale load and catalogue completeness clauses ({@code INV-LANG-01}..
 * {@code INV-LANG-04}) without any Minecraft boot.
 *
 * <p>Corpus methods read {@code src/main/resources}, {@code valkyrienskies/src/main/resources},
 * processed {@code build/resources/main}, {@code src/main/java} and vanilla glyph metrics from the
 * test classpath. Real pack loading runs through Forge's {@link FMLFileResourcePack} /
 * {@link FMLFolderResourcePack} over vanilla's {@link SimpleReloadableResourceManager} and
 * {@link Locale} instance objects — never through the global {@code LanguageMap}/{@code I18n}
 * singletons, so tests mutate no JVM-wide locale state. Planted-defect methods feed synthetic maps
 * straight into {@link LangPackCheck}'s pure functions. Static lang resource verification runs no
 * client boot; the player-facing load symptom is pinned directly at the pack and {@code Locale}
 * layer that produces {@code LanguageMap} contents (stated client-e2e exception for item 8's lang
 * delta: the pack metadata / filename defect is wholly upstream of world ticks and is exercised
 * here on the game's real pack and {@code Locale} classes).</p>
 */
public class LangPackContractTest {

    @Rule
    public final TemporaryFolder tempFolder = new TemporaryFolder();

    /** A compile-time constant: symmetric inner margin inside a 176 px AFFS window (C7 INV-LANG-04). */
    private static final int WINDOW_INNER_BUDGET_PX = 160;

    private static final Pattern I18N_FORMAT_LITERAL =
            Pattern.compile("I18n\\.format\\s*\\(\\s*\"([^\"]+)\"");

    // ------------------------------------------------------------------
    // INV-LANG-01
    // ------------------------------------------------------------------

    @Test
    @Pins("INV-LANG-01")
    @Regions(of = "INV-LANG-01", value = {"pack format 3", "lowercase locale filenames", "uk_ua code"})
    @RedWitness(
            member = "assets/stellurgy/lang/en_us.lang#itemGroup.stellurgy",
            note = "clean-tree reproduction before the lang fix: root pack.mcmeta was absent so real FMLFileResourcePack and FMLFolderResourcePack reported packFormat 2, and locale filenames were uppercase en_US.lang/ru_RU.lang/ua_UA.lang etc. instead of lowercase codes with uk_ua.lang",
            fails = "java.lang.AssertionError: INV-LANG-01 violations (52): src/main/resources/pack.mcmeta is absent | "
                    + "build/resources/main/pack.mcmeta is absent | source filenames: domain libvulpes lang filename "
                    + "en_US.lang is not all-lowercase | source filenames: domain libvulpes lang filename es_ES.lang is "
                    + "not all-lowercase | source filenames: domain libvulpes lang filename fr_FR.lang is not "
                    + "all-lowercase | source filenames: domain libvulpes lang filename ru_RU.lang is not all-lowercase | "
                    + "source filenames: domain libvulpes lang filename zh_CN.lang is not all-lowercase | source "
                    + "filenames: domain libvulpes lang files lack en_us.lang (Locale loads en_us first) | source "
                    + "filenames: domain libvulpes lang file set mismatch: missing [en_us.lang, es_es.lang, fr_fr.lang, "
                    + "ru_ru.lang, zh_cn.lang], unexpected [en_US.lang, es_ES.lang, fr_FR.lang, ru_RU.lang, zh_CN.lang] | "
                    + "source filenames: domain stellurgy lang filename de_DE.lang is not all-lowercase | source "
                    + "filenames: domain stellurgy lang filename en_US.lang is not all-lowercase | source filenames: "
                    + "domain stellurgy lang filename es_ES.lang is not all-lowercase | ... and 40 more",
            on = "2026-12-26")
    public void packMetadataAndLocaleFilenamesBind() throws Exception {
        List<String> problems = new ArrayList<>();
        File mainResDir = new File("src/main/resources");
        File vsResDir = new File("valkyrienskies/src/main/resources");
        File processedDir = new File("build/resources/main");

        File srcPackMcmeta = new File(mainResDir, "pack.mcmeta");
        if (!srcPackMcmeta.isFile()) {
            problems.add("src/main/resources/pack.mcmeta is absent");
        } else {
            for (String p : LangPackCheck.packMetadataProblems(readUtf8(srcPackMcmeta))) {
                problems.add("src pack.mcmeta: " + p);
            }
        }
        File procPackMcmeta = new File(processedDir, "pack.mcmeta");
        if (!procPackMcmeta.isFile()) {
            problems.add("build/resources/main/pack.mcmeta is absent");
        } else {
            for (String p : LangPackCheck.packMetadataProblems(readUtf8(procPackMcmeta))) {
                problems.add("processed pack.mcmeta: " + p);
            }
        }

        Map<String, Set<String>> expectedLocales = LangPackCheck.documentedLocaleCodes();
        Map<String, List<String>> srcFiles = collectLangFileNames(new File(mainResDir, "assets"));
        mergeDomainFileNames(srcFiles, collectLangFileNames(new File(vsResDir, "assets")));
        for (String p : LangPackCheck.langFilenameProblems(srcFiles, expectedLocales)) {
            problems.add("source filenames: " + p);
        }
        Map<String, List<String>> procFiles = collectLangFileNames(new File(processedDir, "assets"));
        for (String p : LangPackCheck.langFilenameProblems(procFiles, expectedLocales)) {
            problems.add("processed filenames: " + p);
        }

        // uk_ua locale code pinned explicitly (never ua_ua), and the file is present on disk.
        assertTrue("documented stellurgy locales include uk_ua and exclude ua_ua",
                expectedLocales.get("stellurgy").contains("uk_ua")
                        && !expectedLocales.get("stellurgy").contains("ua_ua"));
        File ukLangFile = new File(mainResDir, "assets/stellurgy/lang/uk_ua.lang");
        if (!ukLangFile.isFile()) {
            problems.add("assets/stellurgy/lang/uk_ua.lang file missing");
        }
        File staleUaFile = new File(mainResDir, "assets/stellurgy/lang/ua_ua.lang");
        if (staleUaFile.isFile()) {
            problems.add("assets/stellurgy/lang/ua_ua.lang exists instead of vanilla uk_ua.lang");
        }

        MetadataSerializer ms = metadataSerializer();
        File zipFile = tempFolder.newFile("source-resources.zip");
        writeResourceZip(zipFile, mainResDir, vsResDir);

        FMLFileResourcePack zipPack = new FMLFileResourcePack(containerFor(zipFile, true));
        try {
            PackMetadataSection zipMeta = (PackMetadataSection) zipPack.getPackMetadata(ms, "pack");
            if (zipMeta == null || zipMeta.getPackFormat() != 3) {
                problems.add("real FMLFileResourcePack over source zip reported pack_format "
                        + (zipMeta == null ? "null" : zipMeta.getPackFormat()) + ", expected 3");
            }
            FMLFolderResourcePack folderPack = new FMLFolderResourcePack(containerFor(processedDir, false));
            PackMetadataSection folderMeta = (PackMetadataSection) folderPack.getPackMetadata(ms, "pack");
            if (folderMeta == null || folderMeta.getPackFormat() != 3) {
                problems.add("real FMLFolderResourcePack over build/resources/main reported pack_format "
                        + (folderMeta == null ? "null" : folderMeta.getPackFormat()) + ", expected 3");
            }
        } finally {
            zipPack.close();
        }

        assertTrue("INV-LANG-01 violations (" + problems.size() + "): "
                + preview(problems, 12), problems.isEmpty());
    }

    @Test
    @Pins("INV-LANG-01")
    @Regions(of = "INV-LANG-01", value = {"planted filename and pack format offences"})
    @RedWitness(
            member = "LangPackCheck#packMetadataProblems",
            note = "in LangPackCheck.packMetadataProblems replaced condition format != EXPECTED_PACK_FORMAT || prim.getAsDouble() != EXPECTED_PACK_FORMAT with format > 100 so pack_format 1 and 2 were accepted as non-legacy",
            fails = "java.lang.AssertionError: bad pack.mcmeta must be refused, accepted: {\"pack\":{\"pack_format\":1}}",
            on = "2026-12-26")
    public void packMetadataCheckerRefusesNonThreeAndMissingPackFormat() {
        String clean = "{\"pack\":{\"description\":\"Stellurgy resource pack\",\"pack_format\":3}}";
        assertTrue("pack_format 3 object must be accepted: " + LangPackCheck.packMetadataProblems(clean),
                LangPackCheck.packMetadataProblems(clean).isEmpty());

        List<String> badInputs = Arrays.asList(
                null,
                "",
                "   ",
                "not json at all",
                "[]",
                "{}",
                "{\"pack\":[]}",
                "{\"pack\":{}}",
                "{\"pack\":{\"pack_format\":1}}",
                "{\"pack\":{\"pack_format\":2}}",
                "{\"pack\":{\"pack_format\":4}}",
                "{\"pack\":{\"pack_format\":\"3\"}}",
                "{\"pack\":{\"pack_format\":3.5}}"
        );
        for (String bad : badInputs) {
            List<String> problems = LangPackCheck.packMetadataProblems(bad);
            assertFalse("bad pack.mcmeta must be refused, accepted: " + bad, problems.isEmpty());
        }
        assertFalse("pack_format 2 refusal names pack_format 2",
                LangPackCheck.packMetadataProblems("{\"pack\":{\"pack_format\":2}}").get(0)
                        .indexOf("pack_format") < 0);
    }

    @Test
    @Pins("INV-LANG-01")
    @Regions(of = "INV-LANG-01", value = {"planted filename and pack format offences"})
    @RedWitness(
            member = "LangPackCheck#langFilenameProblems",
            note = "in LangPackCheck.langFilenameProblems replaced the return of the accumulated problems list with an early return of a new empty ArrayList so no filename violation was ever reported",
            fails = "java.lang.AssertionError: en_US.lang accepted",
            on = "2026-12-26")
    public void localeFilenameCheckerRefusesUppercaseAndWrongLocaleCode() {
        Map<String, Set<String>> expected = LangPackCheck.documentedLocaleCodes();
        Map<String, List<String>> clean = new TreeMap<>();
        for (Map.Entry<String, Set<String>> e : expected.entrySet()) {
            List<String> names = new ArrayList<>();
            for (String code : e.getValue()) {
                names.add(code + ".lang");
            }
            clean.put(e.getKey(), names);
        }
        assertTrue("clean documented filename map accepted: "
                        + LangPackCheck.langFilenameProblems(clean, expected),
                LangPackCheck.langFilenameProblems(clean, expected).isEmpty());

        // 1. en_US.lang instead of en_us.lang
        Map<String, List<String> > badEn = copyFileMap(clean);
        List<String> affsEnUsOnly = new ArrayList<>();
        affsEnUsOnly.add("en_US.lang");
        badEn.put("affs", affsEnUsOnly);
        List<String> problems1 = LangPackCheck.langFilenameProblems(badEn, expected);
        assertFalse("en_US.lang accepted", problems1.isEmpty());

        // 2. extra uppercase ru_RU.lang beside lowercase files
        Map<String, List<String>> badRu = copyFileMap(clean);
        List<String> affsWithUpperRu = new ArrayList<>(clean.get("affs"));
        affsWithUpperRu.add("ru_RU.lang");
        badRu.put("affs", affsWithUpperRu);
        assertFalse("extra ru_RU.lang accepted", LangPackCheck.langFilenameProblems(badRu, expected).isEmpty());

        // 3. ua_ua.lang instead of vanilla uk_ua.lang
        Map<String, List<String>> badUa = copyFileMap(clean);
        List<String> stellurgyUa = new ArrayList<>(clean.get("stellurgy"));
        stellurgyUa.remove("uk_ua.lang");
        stellurgyUa.add("ua_ua.lang");
        badUa.put("stellurgy", stellurgyUa);
        List<String> uaProblems = LangPackCheck.langFilenameProblems(badUa, expected);
        assertFalse("ua_ua.lang accepted in place of uk_ua.lang", uaProblems.isEmpty());
        assertTrue("ua_ua problem names uk_ua set mismatch: " + uaProblems,
                containsSubstring(uaProblems, "uk_ua.lang") && containsSubstring(uaProblems, "ua_ua.lang"));

        // 4. unknown domain (expected set null) still must ship en_us.lang and lowercase names
        Map<String, List<String>> unknownDomainOnlyUpper = new TreeMap<>();
        unknownDomainOnlyUpper.put("newmod", new ArrayList<>(Arrays.asList("en_US.lang", "foo.lang")));
        List<String> unknownProblems = LangPackCheck.langFilenameProblems(unknownDomainOnlyUpper, null);
        assertFalse("unknown domain with missing en_us.lang and bad names accepted", unknownProblems.isEmpty());
        assertTrue("unknown domain names en_us.lang absence: " + unknownProblems,
                containsSubstring(unknownProblems, "en_us.lang"));
    }

    // ------------------------------------------------------------------
    // INV-LANG-02
    // ------------------------------------------------------------------

    @Test
    @Pins("INV-LANG-02")
    @Regions(of = "INV-LANG-02", value = {
            "english affs and stellurgy resolution",
            "russian affs and stellurgy resolution",
            "other shipped locales load",
            "legacy v2 adapter negative control"})
    @RedWitness(
            member = "assets/affs/lang/en_us.lang#itemGroup.tabAffs",
            note = "clean-tree reproduction before the lang fix: pack had no root pack.mcmeta (pack_format 2), stellurgy/libvulpes/valkyrienskies lang filenames were uppercase so an unwrapped Locale load missed them, and affs ru_ru.lang lacked 17 of its 83 en_us keys",
            fails = "java.lang.AssertionError: INV-LANG-02 Locale resolution violations (30): zip en_us chat key "
                    + "msg.shipentry.arrived resolved to [<absent>], expected en_us value | zip en_us chat key "
                    + "msg.shipdescent.arrived resolved to [<absent>], expected en_us value | zip ru_ru key "
                    + "chat.affs.containment_loading_warning gave [Containment wall loading is past its rated share], "
                    + "ru_ru.lang value=[<missing row>] | zip ru_ru key chat.affs.containment_lost gave [Containment "
                    + "field lost - the chamber is exposed], ru_ru.lang value=[<missing row>] | zip ru_ru key "
                    + "chat.affs.containment_store_warning gave [Containment store is draining - the wall will fail], "
                    + "ru_ru.lang value=[<missing row>] | zip ru_ru key gui.affs.containment_draw gave [Draw], "
                    + "ru_ru.lang value=[<missing row>] | zip ru_ru key gui.affs.containment_fe gave [FE converted], "
                    + "ru_ru.lang value=[<missing row>] | zip ru_ru key gui.affs.containment_loading gave [Wall loading], "
                    + "ru_ru.lang value=[<missing row>] | zip ru_ru key gui.affs.containment_store gave [Store], "
                    + "ru_ru.lang value=[<missing row>] | zip ru_ru key gui.affs.containment_wall gave [Wall], "
                    + "ru_ru.lang value=[<missing row>] | ... and 20 more",
            on = "2026-12-26")
    public void shippedCataloguesResolveThroughRealLocaleOverZipAndFolder() throws Exception {
        MetadataSerializer ms = metadataSerializer();
        File mainResDir = new File("src/main/resources");
        File vsResDir = new File("valkyrienskies/src/main/resources");
        File processedDir = new File("build/resources/main");
        File zipFile = tempFolder.newFile("locale-resources.zip");
        writeResourceZip(zipFile, mainResDir, vsResDir);

        Map<String, String> affsEnMap = readDomainLang("affs", "en_us.lang");
        Map<String, String> affsRuMap = readDomainLang("affs", "ru_ru.lang");
        Map<String, String> stellurgyEnMap = readDomainLang("stellurgy", "en_us.lang");
        Map<String, String> stellurgyRuMap = readDomainLang("stellurgy", "ru_ru.lang");

        assertTrue("affs en_us catalogue non-trivial floor, got " + affsEnMap.size(), affsEnMap.size() >= 60);

        Map<String, String> affsJava = readAffsJavaSources();
        Set<String> derivedAffsKeys = LangPackCheck.affsDerivedDisplayKeys(affsJava);
        assertTrue("derived affs keys non-trivial floor (28 at adoption: 9 block + 16 tier + 2 item + 1 tab), got "
                        + derivedAffsKeys.size(), derivedAffsKeys.size() >= 28);

        FMLFileResourcePack zipPack = new FMLFileResourcePack(containerFor(zipFile, true));
        try {
            List<String> problems = new ArrayList<>();
            // Run unwrapped on both zip and folder pack forms (pack_format 3 path in Forge).
            runLocaleCorpusChecks("zip", zipPack, ms, affsEnMap, affsRuMap, stellurgyEnMap, stellurgyRuMap,
                    derivedAffsKeys, problems);

            SimpleReloadableResourceManager folderRm = new SimpleReloadableResourceManager(ms);
            FMLFolderResourcePack folderPack = new FMLFolderResourcePack(containerFor(processedDir, false));
            folderRm.reloadResources(Collections.<IResourcePack>singletonList(folderPack));
            for (String domain : Arrays.asList("stellurgy", "libvulpes", "affs", "valkyrienskies")) {
                if (!folderRm.getResourceDomains().contains(domain)) {
                    problems.add("folder resource manager lacks domain " + domain);
                }
            }
            Locale folderEn = new Locale();
            folderEn.loadLocaleDataFiles(folderRm, Collections.singletonList("en_us"));
            Locale folderRu = new Locale();
            folderRu.loadLocaleDataFiles(folderRm, Arrays.asList("en_us", "ru_ru"));
            checkLocaleMapMatches(folderEn, affsEnMap, "folder en_us", false, problems);
            checkLocaleMapMatches(folderRu, affsRuMap, "folder ru_ru affs", true, problems);
            for (String chatKey : Arrays.asList("msg.shipentry.arrived", "msg.shipdescent.arrived")) {
                String ruVal = stellurgyRuMap.get(chatKey);
                if (ruVal != null && !ruVal.contains("%")) {
                    String got = folderRu.hasKey(chatKey)
                            ? folderRu.formatMessage(chatKey, new Object[0]) : "<absent>";
                    if (!ruVal.equals(got)) {
                        problems.add("folder ru_ru " + chatKey + " resolved to [" + got
                                + "] instead of ru_ru.lang [" + ruVal + "]");
                    }
                }
            }

            // Other shipped locale codes each contribute their own file values into Locale.
            Set<String> checkedCodes = new TreeSet<>();
            for (Map.Entry<String, Set<String>> domainEntry : LangPackCheck.documentedLocaleCodes().entrySet()) {
                for (String code : domainEntry.getValue()) {
                    if ("en_us".equals(code) || !checkedCodes.add(code)) {
                        continue;
                    }
                    checkDistinctiveLocaleValue(code, zipPack, ms, problems);
                }
            }

            assertTrue("INV-LANG-02 Locale resolution violations (" + problems.size() + "): "
                    + preview(problems, 10), problems.isEmpty());

            // Negative control on the very same pack object: LegacyV2Adapter path rewriting
            // makes affs keys vanish, proving the assertions above observe real pack path lookups.
            IResourcePack wrapped = new LegacyV2Adapter(zipPack);
            SimpleReloadableResourceManager legacyRm = new SimpleReloadableResourceManager(ms);
            legacyRm.reloadResources(Collections.singletonList(wrapped));
            Locale legacyLocale = new Locale();
            legacyLocale.loadLocaleDataFiles(legacyRm, Collections.singletonList("en_us"));
            assertFalse("negative control failed: LegacyV2Adapter unexpectedly loaded itemGroup.tabAffs",
                    legacyLocale.hasKey("itemGroup.tabAffs"));
            assertFalse("negative control failed: LegacyV2Adapter unexpectedly loaded tile.field_generator.name",
                    legacyLocale.hasKey("tile.field_generator.name"));
        } finally {
            zipPack.close();
        }
    }

    // ------------------------------------------------------------------
    // INV-LANG-03
    // ------------------------------------------------------------------

    @Test
    @Pins("INV-LANG-03")
    @Regions(of = "INV-LANG-03", value = {
            "literal and helper call keys",
            "affs derived display keys",
            "russian coverage ratchet"})
    @RedWitness(
            member = "assets/affs/lang/ru_ru.lang#tile.containment_unit.name",
            note = "clean-tree reproduction before the lang fix: affs ru_ru.lang lacked 17 en_us keys (containment unit names, accumulator name, 8 gui.affs.containment_* labels and 3 chat.affs.containment_* messages) while affs is held at zero missing keys",
            fails = "java.lang.AssertionError: INV-LANG-03 completeness violations (7): missing derived key "
                    + "tile.containment_unit.name in affs ru_ru | missing derived key "
                    + "tile.containment_unit.tier0.name in affs ru_ru | missing derived key "
                    + "tile.containment_unit.tier1.name in affs ru_ru | missing derived key "
                    + "tile.containment_unit.tier2.name in affs ru_ru | missing derived key "
                    + "tile.containment_unit.tier3.name in affs ru_ru | missing derived key "
                    + "tile.shield_accumulator.name in affs ru_ru | domain affs ru_ru misses 17 en_us keys "
                    + "(allowed ceiling 0): [chat.affs.containment_loading_warning, chat.affs.containment_lost, "
                    + "chat.affs.containment_store_warning, gui.affs.containment_draw, gui.affs.containment_fe, "
                    + "gui.affs.containment_loading, gui.affs.containment_store, gui.affs.containment_wall, "
                    + "gui.affs.containment_wall_down, gui.affs.containment_wall_up, gui.affs.containment_warning, "
                    + "tile.containment_unit.name, tile.containment_unit.tier0.name, "
                    + "tile.containment_unit.tier1.name, tile.containment_unit.tier2.name, "
                    + "tile.containment_unit.tier3.name, tile.shield_accumulator.name]",
            on = "2026-12-26")
    public void localizationLiteralsDerivedKeysAndRussianCoverageBind() throws Exception {
        List<String> problems = new ArrayList<>();

        Map<String, Map<String, String>> enByDomain = new TreeMap<>();
        Map<String, Map<String, String>> ruByDomain = new TreeMap<>();
        for (String domain : LangPackCheck.documentedLocaleCodes().keySet()) {
            File langDir = domainLangDir(domain);
            enByDomain.put(domain, LangPackCheck.parseLangMap(readUtf8(new File(langDir, "en_us.lang"))));
            File ruFile = new File(langDir, "ru_ru.lang");
            if (ruFile.isFile()) {
                ruByDomain.put(domain, LangPackCheck.parseLangMap(readUtf8(ruFile)));
            }
        }

        Set<String> catalogue = new TreeSet<>();
        for (Map<String, String> en : enByDomain.values()) {
            catalogue.addAll(en.keySet());
        }
        InputStream vanillaStream = LangPackCheck.class.getResourceAsStream("/assets/minecraft/lang/en_us.lang");
        assertNotNull("vanilla assets/minecraft/lang/en_us.lang on test classpath", vanillaStream);
        String vanillaText;
        try {
            vanillaText = readStreamUtf8(vanillaStream);
        } finally {
            vanillaStream.close();
        }
        catalogue.addAll(LangPackCheck.parseLangMap(vanillaText).keySet());

        Map<String, String> javaSources = new TreeMap<>();
        collectJavaFiles(new File("src/main/java"), javaSources);
        assertTrue("java source scan found non-trivial file count: " + javaSources.size(),
                javaSources.size() > 500);

        Map<String, String> exemptions = new LinkedHashMap<>();
        exemptions.put("tooltip.stellurgy.none", LangPackCheck.GUARDED_TOOLTIP_NONE_REASON);
        for (String p : LangPackCheck.literalKeyProblems(javaSources, catalogue, exemptions)) {
            problems.add("literal: " + p);
        }

        Map<String, String> affsJava = readAffsJavaSources();
        Set<String> derivedKeys = LangPackCheck.affsDerivedDisplayKeys(affsJava);
        List<String> requiredSamples = Arrays.asList(
                "itemGroup.tabAffs", "item.code_device.name", "item.laser_gun.name",
                "tile.containment_unit.tier3.name", "tile.field_generator.tier0.name",
                "tile.shield_accumulator.name");
        for (String sample : requiredSamples) {
            if (!derivedKeys.contains(sample)) {
                problems.add("derived key extractor missed expected sample key " + sample);
            }
        }
        for (String extraSample : Arrays.asList("tile.shield_cable.tier2.name", "tile.shield_generator.tier1.name")) {
            if (!derivedKeys.contains(extraSample)) {
                problems.add("derived key extractor missed expected sample key " + extraSample);
            }
        }
        if (derivedKeys.size() < 28) {
            problems.add("derived affs key set below adoption floor 28: " + derivedKeys.size());
        }
        for (String p : LangPackCheck.missingDerivedKeyProblems(derivedKeys,
                enByDomain.get("affs").keySet(), "affs en_us")) {
            problems.add(p);
        }
        for (String p : LangPackCheck.missingDerivedKeyProblems(derivedKeys,
                ruByDomain.get("affs") == null ? Collections.<String>emptySet()
                        : ruByDomain.get("affs").keySet(), "affs ru_ru")) {
            problems.add(p);
        }

        for (Map.Entry<String, Map<String, String>> e : ruByDomain.entrySet()) {
            String domain = e.getKey();
            int ceiling = LangPackCheck.defaultRussianMissingCeiling(domain);
            for (String p : LangPackCheck.russianCoverageProblems(domain,
                    enByDomain.get(domain), e.getValue(), ceiling)) {
                problems.add(p);
            }
        }
        if (LangPackCheck.defaultRussianMissingCeiling("affs") != 0
                || LangPackCheck.defaultRussianMissingCeiling("stellurgy") != 940
                || LangPackCheck.defaultRussianMissingCeiling("libvulpes") != 25
                || LangPackCheck.defaultRussianMissingCeiling("valkyrienskies") != 0) {
            problems.add("defaultRussianMissingCeiling ratchet constants changed from adopted values: affs="
                    + LangPackCheck.defaultRussianMissingCeiling("affs") + " stellurgy="
                    + LangPackCheck.defaultRussianMissingCeiling("stellurgy") + " libvulpes="
                    + LangPackCheck.defaultRussianMissingCeiling("libvulpes"));
        }

        assertTrue("INV-LANG-03 completeness violations (" + problems.size() + "): "
                + preview(problems, 10), problems.isEmpty());
    }

    @Test
    @Pins("INV-LANG-03")
    @Regions(of = "INV-LANG-03", value = {"planted missing keys and stale exemptions"})
    @RedWitness(
            member = "LangPackCheck#literalKeyProblems",
            note = "in LangPackCheck.literalKeyProblems replaced the key-skip filter condition with key.length() >= 0 so missing literal keys were silently skipped",
            fails = "java.lang.AssertionError: wrapper getLocalizedString( missing literal not caught",
            on = "2026-12-26")
    public void langKeyAndCoverageCheckerRefusesPlantedDefects() {
        Set<String> catalogue = new TreeSet<>(Arrays.asList("msg.known", "options.on"));
        String[] wrapperPrefixes = {
                "getLocalizedString(", "I18n.format(", "translateToLocal(",
                "new TextComponentTranslation(", "tr(", "messagePilot(", "reportToCrew("
        };
        for (int i = 0; i < wrapperPrefixes.length; i++) {
            String key = "msg.planted_missing_" + i;
            String src = "class W { void f() { " + wrapperPrefixes[i] + "\"" + key + "\"); } }";
            Map<String, String> sources = new TreeMap<>();
            sources.put("dev/stannismod/stellurgy/x/W.java", src);
            List<String> problems = LangPackCheck.literalKeyProblems(sources, catalogue, new LinkedHashMap<String, String>());
            assertFalse("wrapper " + wrapperPrefixes[i] + " missing literal not caught", problems.isEmpty());
            assertTrue("problem names missing key " + key + ": " + problems, containsSubstring(problems, key));
        }

        // affs key-prefixed literal outside the seven call wrappers is caught in affs/ only.
        Map<String, String> affsLiteralOnly = new TreeMap<>();
        affsLiteralOnly.put("dev/stannismod/stellurgy/affs/te/Planted.java",
                "class Planted { Object f() { return customSink(\"gui.affs.planted_helper_key\"); } }");
        assertFalse("affs helper literal missed",
                LangPackCheck.literalKeyProblems(affsLiteralOnly, catalogue,
                        new LinkedHashMap<String, String>()).isEmpty());
        Map<String, String> nonAffsLiteralOnly = new TreeMap<>();
        nonAffsLiteralOnly.put("dev/stannismod/stellurgy/tile/Planted.java",
                "class Planted { Object f() { return customSink(\"gui.affs.planted_helper_key\"); } }");
        assertTrue("non-affs helper literal is outside the affs literal rule scope",
                LangPackCheck.literalKeyProblems(nonAffsLiteralOnly, catalogue,
                        new LinkedHashMap<String, String>()).isEmpty());

        // Concatenation prefixes, dotless strings, known vanilla keys and comments are not misses.
        Map<String, String> allowedShapes = new TreeMap<>();
        allowedShapes.put("dev/stannismod/stellurgy/x/Shapes.java",
                "class Shapes { void f() { I18n.format(\"msg.prefix.\" + part); "
                        + "I18n.format(\"options.on\"); tr(\"plainword\"); "
                        + "// I18n.format(\"msg.commented_line_missing\")\n"
                        + "/* reportToCrew(\"msg.commented_block_missing\") */ } }");
        assertTrue("allowed literal shapes flagged: " + LangPackCheck.literalKeyProblems(allowedShapes, catalogue,
                        new LinkedHashMap<String, String>()),
                LangPackCheck.literalKeyProblems(allowedShapes, catalogue,
                        new LinkedHashMap<String, String>()).isEmpty());

        // Exemption two-way ratchet: valid guarded exemption passes, stale/reasonless refused.
        Map<String, String> guardedSrc = new TreeMap<>();
        guardedSrc.put("dev/stannismod/stellurgy/x/G.java",
                "class G { void f() { I18n.format(\"msg.guarded.optional\"); } }");
        Map<String, String> goodExempt = new LinkedHashMap<>();
        goodExempt.put("msg.guarded.optional", "guarded by I18n.hasKey in G");
        assertTrue("valid guarded exemption refused: " + LangPackCheck.literalKeyProblems(guardedSrc, catalogue, goodExempt),
                LangPackCheck.literalKeyProblems(guardedSrc, catalogue, goodExempt).isEmpty());

        Map<String, String> blankReason = new LinkedHashMap<>();
        blankReason.put("msg.guarded.optional", "  ");
        assertFalse("blank exemption reason accepted",
                LangPackCheck.literalKeyProblems(guardedSrc, catalogue, blankReason).isEmpty());
        assertFalse("catalogue-defined exemption accepted",
                LangPackCheck.literalKeyProblems(guardedSrc, Collections.singleton("msg.guarded.optional"),
                        Collections.singletonMap("msg.guarded.optional", "has reason")).isEmpty());
        assertFalse("orphan exemption on unused key accepted",
                LangPackCheck.literalKeyProblems(guardedSrc, catalogue,
                        Collections.singletonMap("msg.guarded.other", "has reason")).isEmpty());

        // ru_ru ratchet boundaries and non-mutation of inputs.
        Map<String, String> enTwo = new LinkedHashMap<>();
        enTwo.put("a.k", "A"); enTwo.put("b.k", "B");
        Map<String, String> ruOne = new LinkedHashMap<>();
        ruOne.put("a.k", "А");
        assertEquals("one key missing from inputs", 1, LangPackCheck.missingRussianKeys(enTwo, ruOne).size());
        assertEquals("input en map not mutated", 2, enTwo.size());
        assertEquals("input ru map not mutated", 1, ruOne.size());
        assertFalse("1 missing under ceiling 0 accepted",
                LangPackCheck.russianCoverageProblems("affs", enTwo, ruOne, 0).isEmpty());
        assertTrue("1 missing under ceiling 1 accepted",
                LangPackCheck.russianCoverageProblems("affs", enTwo, ruOne, 1).isEmpty());
        Map<String, String> ruEmpty = new TreeMap<>();
        assertFalse("2 missing under ceiling 1 accepted",
                LangPackCheck.russianCoverageProblems("affs", enTwo, ruEmpty, 1).isEmpty());
        assertFalse("negative ceiling accepted",
                LangPackCheck.russianCoverageProblems("affs", enTwo, ruOne, -1).isEmpty());

        List<String> derivedMisses = LangPackCheck.missingDerivedKeyProblems(
                Arrays.asList("item.a.name", "item.b.name"), Collections.singleton("item.a.name"), "synthetic");
        assertEquals("exactly one missing derived key reported", 1, derivedMisses.size());
        assertTrue("missing derived key names item.b.name and label",
                derivedMisses.get(0).contains("item.b.name") && derivedMisses.get(0).contains("synthetic"));
    }

    // ------------------------------------------------------------------
    // INV-LANG-04
    // ------------------------------------------------------------------

    @Test
    @Pins("INV-LANG-04")
    @Regions(of = "INV-LANG-04", value = {"english lines fit", "russian lines fit and resolve"})
    @RedWitness(
            member = "assets/affs/lang/en_us.lang#gui.affs.containment_warning",
            note = "clean-tree reproduction before the lang fix: EN gui.affs.containment_warning value was a 59-character sentence overflowing the 160px inner budget, GuiContainmentUnit appended a redundant storePercent suffix to the store row, and 8 of GuiContainmentUnit's keys lacked ru_ru rows so Russian fell back to English values",
            fails = "java.lang.AssertionError: INV-LANG-04 containment GUI width/resolution violations (12): "
                    + "GuiContainmentUnit store row still appends redundant storePercent suffix | en line warning "
                    + "exceeds 160px: nonUnicode=273px, unicode=216px, text=[Warning: the wall is near its limit or "
                    + "the store is failing] | ru key gui.affs.containment_draw did not render its ru_ru value: "
                    + "got [Draw], ru_ru.lang value=[<missing row>] | ru key gui.affs.containment_fe did not render "
                    + "its ru_ru value: got [FE converted], ru_ru.lang value=[<missing row>] | ru key "
                    + "gui.affs.containment_loading did not render its ru_ru value: got [Wall loading], "
                    + "ru_ru.lang value=[<missing row>] | ru key gui.affs.containment_store did not render its "
                    + "ru_ru value: got [Store], ru_ru.lang value=[<missing row>] | ... and 6 more",
            on = "2026-12-26")
    public void containmentUnitLinesFitWindowWidthInEnglishAndRussian() throws Exception {
        File guiJavaFile = new File("src/main/java/dev/stannismod/stellurgy/affs/gui/GuiContainmentUnit.java");
        assertTrue("GuiContainmentUnit.java present", guiJavaFile.isFile());
        Set<String> guiKeys = new TreeSet<>();
        Matcher m = I18N_FORMAT_LITERAL.matcher(readUtf8(guiJavaFile));
        while (m.find()) {
            guiKeys.add(m.group(1));
        }
        assertEquals("GuiContainmentUnit I18n.format key set count (title + 5 stat labels + 2 wall states + warning)",
                9, guiKeys.size());
        String guiJavaSource = readUtf8(guiJavaFile);

        byte[] glyphSizes = loadVanillaGlyphSizes();
        int[] asciiWidths = LangPackCheck.asciiCharWidths(loadVanillaAsciiPng());

        MetadataSerializer ms = metadataSerializer();
        File zipFile = tempFolder.newFile("gui-width-resources.zip");
        writeResourceZip(zipFile, new File("src/main/resources"), new File("valkyrienskies/src/main/resources"));
        FMLFileResourcePack zipPack = new FMLFileResourcePack(containerFor(zipFile, true));
        try {
            SimpleReloadableResourceManager rm = new SimpleReloadableResourceManager(ms);
            rm.reloadResources(Collections.<IResourcePack>singletonList(zipPack));
            Locale enLocale = new Locale();
            enLocale.loadLocaleDataFiles(rm, Collections.singletonList("en_us"));
            Locale ruLocale = new Locale();
            ruLocale.loadLocaleDataFiles(rm, Arrays.asList("en_us", "ru_ru"));

            Map<String, String> ruFileMap = readDomainLang("affs", "ru_ru.lang");
            List<String> problems = new ArrayList<>();
            Matcher storeRow = STORE_ROW_DRAWSTAT.matcher(guiJavaSource);
            if (!storeRow.find()) {
                problems.add("GuiContainmentUnit store drawStat call not found in expected form");
            } else {
                String valueExpr = storeRow.group(1);
                if (valueExpr.contains("%") || !valueExpr.contains("\" / \"")) {
                    problems.add("GuiContainmentUnit store row must render '<storeSe> / <capacitySe>' without a "
                            + "percentage suffix, found value expression [" + valueExpr.trim() + "]");
                }
            }
            checkContainmentLinesForLocale("en", enLocale, null, guiKeys, glyphSizes, asciiWidths, problems);
            checkContainmentLinesForLocale("ru", ruLocale, ruFileMap, guiKeys, glyphSizes, asciiWidths, problems);

            assertTrue("INV-LANG-04 containment GUI width/resolution violations (" + problems.size() + "): "
                    + preview(problems, 6), problems.isEmpty());
        } finally {
            zipPack.close();
        }
    }

    @Test
    @Pins("INV-LANG-04")
    @Regions(of = "INV-LANG-04", value = {"planted wide string refused"})
    @RedWitness(
            member = "LangPackCheck#exceedsWidthBudget",
            note = "in LangPackCheck.exceedsWidthBudget changed > budgetPx to > budgetPx + 100000 so strings far wider than budget were reported as fitting",
            fails = "java.lang.AssertionError: 100 'W' characters far exceed 160px budget",
            on = "2026-12-26")
    public void containmentWidthOracleMeasuresVanillaGlyphsAndFlagsWideLines() throws Exception {
        byte[] glyphSizes = loadVanillaGlyphSizes();
        assertTrue("glyph_sizes.bin carries unicode table bytes, got " + glyphSizes.length,
                glyphSizes.length >= 65536);
        int[] asciiWidths = LangPackCheck.asciiCharWidths(loadVanillaAsciiPng());
        assertEquals("asciiCharWidths has 256 entries", 256, asciiWidths.length);

        // Vanilla getStringWidth laws (FontRenderer.java:600-683).
        assertEquals("null width is 0", 0, LangPackCheck.vanillaStringWidth(null, glyphSizes, asciiWidths, false));
        assertEquals("space width is 4 non-unicode", 4,
                LangPackCheck.vanillaStringWidth(" ", glyphSizes, asciiWidths, false));
        assertEquals("space width is 4 unicode", 4,
                LangPackCheck.vanillaStringWidth(" ", glyphSizes, asciiWidths, true));
        assertEquals("ASCII 'A' in vanilla ascii.png is 6 px advance", 6,
                LangPackCheck.vanillaStringWidth("A", glyphSizes, asciiWidths, false));
        assertEquals("colour code §a adds zero width", 
                LangPackCheck.vanillaStringWidth("A", glyphSizes, asciiWidths, false),
                LangPackCheck.vanillaStringWidth("\u00a7aA", glyphSizes, asciiWidths, false));
        assertEquals("italic format code §l adds +1 per positive-width char in vanilla getStringWidth",
                2 * LangPackCheck.vanillaStringWidth("A", glyphSizes, asciiWidths, false) + 2,
                LangPackCheck.vanillaStringWidth("\u00a7lAA", glyphSizes, asciiWidths, false));

        // Synthetic glyph_sizes entries pin (l - k) / 2 + 1 independent of the ASCII table string.
        byte[] synth = new byte[65536];
        // 'К' U+041A: start column k=3, last column raw nibble 9 -> l = 10 -> (10-3)/2 + 1 = 4.
        synth[0x041A] = (byte) ((3 << 4) | 9);
        assertEquals("synthetic unicode glyph width formula", 4,
                LangPackCheck.vanillaStringWidth("\u041a", synth, asciiWidths, true));
        assertEquals("zero glyph_sizes entry gives width 0", 0,
                LangPackCheck.vanillaStringWidth("\u4e2d", synth, asciiWidths, true));

        // Budget predicate boundaries and wide-line refusal.
        assertFalse("short label fits 160px budget",
                LangPackCheck.exceedsWidthBudget("Wall/store critical!", WINDOW_INNER_BUDGET_PX, glyphSizes, asciiWidths));
        StringBuilder wide = new StringBuilder();
        for (int i = 0; i < 100; i++) {
            wide.append('W');
        }
        assertTrue("100 'W' characters far exceed 160px budget",
                LangPackCheck.exceedsWidthBudget(wide.toString(), WINDOW_INNER_BUDGET_PX, glyphSizes, asciiWidths));

        String sample = "Wall/store critical!";
        int maxWidth = Math.max(
                LangPackCheck.vanillaStringWidth(sample, glyphSizes, asciiWidths, false),
                LangPackCheck.vanillaStringWidth(sample, glyphSizes, asciiWidths, true));
        assertFalse("string exactly at budget fits", LangPackCheck.exceedsWidthBudget(sample,
                maxWidth, glyphSizes, asciiWidths));
        assertTrue("string one pixel over budget refused", LangPackCheck.exceedsWidthBudget(sample,
                maxWidth - 1, glyphSizes, asciiWidths));
    }

    // ------------------------------------------------------------------
    // Helpers (input loading and line assembly per the cited production GUI lines)
    // ------------------------------------------------------------------

    private static final Pattern STORE_ROW_DRAWSTAT = Pattern.compile(
            "drawStat\\s*\\(\\s*I18n\\.format\\s*\\(\\s*\"gui\\.affs\\.containment_store\"\\s*\\)\\s*,"
                    + "(.*?)\\s*,\\s*rowY\\s*\\(\\s*3\\s*\\)\\s*\\)\\s*;",
            Pattern.DOTALL);

    private static void checkContainmentLinesForLocale(String label, Locale locale,
                                                       Map<String, String> ruFileMap,
                                                       Set<String> guiKeys,
                                                       byte[] glyphSizes, int[] asciiWidths,
                                                       List<String> problems) {
        Map<String, String> resolved = new TreeMap<>();
        for (String key : guiKeys) {
            if (!locale.hasKey(key)) {
                problems.add(label + " Locale missing key " + key);
                continue;
            }
            String value = locale.formatMessage(key, new Object[0]);
            if (value.equals(key) || value.startsWith("Format error:")) {
                problems.add(label + " Locale rendered raw/error text for " + key + ": " + value);
                continue;
            }
            resolved.put(key, value);
            if (ruFileMap != null) {
                String expectedRu = ruFileMap.get(key);
                if (expectedRu == null || !value.equals(expectedRu)) {
                    problems.add(label + " key " + key + " did not render its ru_ru value: got [" + value
                            + "], ru_ru.lang value=[" + (expectedRu == null ? "<missing row>" : expectedRu) + "]");
                }
            }
        }

        String titleKey = "tile.containment_unit.name";
        List<String[]> lines = new ArrayList<>();
        if (resolved.containsKey(titleKey)) {
            lines.add(new String[]{"title", resolved.get(titleKey)});
        }
        String wallLabel = resolved.get("gui.affs.containment_wall");
        if (wallLabel != null) {
            for (String stateKey : Arrays.asList("gui.affs.containment_wall_up", "gui.affs.containment_wall_down")) {
                if (resolved.containsKey(stateKey)) {
                    // drawStat law (GuiAffsBase.java:52-54): label + ": " + value.
                    lines.add(new String[]{"wall:" + stateKey, wallLabel + ": " + resolved.get(stateKey)});
                }
            }
        }
        String loadingLabel = resolved.get("gui.affs.containment_loading");
        if (loadingLabel != null) {
            for (int pct : new int[]{0, 100}) {
                lines.add(new String[]{"loading:" + pct, loadingLabel + ": " + pct + "%"});
            }
        }
        // Store value law (GuiContainmentUnit store row): "<storeSe> / <storeCapacitySe>" on one drawStat line.
        String storeLabel = resolved.get("gui.affs.containment_store");
        if (storeLabel != null) {
            for (int tier = 0; tier < 4; tier++) {
                double tierFactor = 1.0D + ModConfig.emitterThroughputTierStep * tier;
                double capacity = ContainmentDraw.storeCapacity(ModConfig.containmentStorePerUnit, tierFactor);
                for (double store : new double[]{0.0D, capacity}) {
                    String value = (int) store + " / " + (int) capacity;
                    lines.add(new String[]{"store:t" + tier + ":" + (int) store,
                            storeLabel + ": " + value});
                }
            }
        }
        String drawLabel = resolved.get("gui.affs.containment_draw");
        String feLabel = resolved.get("gui.affs.containment_fe");
        for (int tier = 0; tier < 4; tier++) {
            double tierFactor = 1.0D + ModConfig.emitterThroughputTierStep * tier;
            int rate = (int) (ModConfig.containmentConversionPerTick * tierFactor);
            if (drawLabel != null) {
                lines.add(new String[]{"draw:t" + tier, drawLabel + ": " + rate + " SE/t"});
            }
            if (feLabel != null) {
                lines.add(new String[]{"fe:t" + tier, feLabel + ": " + rate + " FE/t"});
            }
        }
        if (resolved.containsKey("gui.affs.containment_warning")) {
            lines.add(new String[]{"warning", resolved.get("gui.affs.containment_warning")});
        }

        for (String[] line : lines) {
            String text = line[1];
            int nonUni = LangPackCheck.vanillaStringWidth(text, glyphSizes, asciiWidths, false);
            int uni = LangPackCheck.vanillaStringWidth(text, glyphSizes, asciiWidths, true);
            if (nonUni > WINDOW_INNER_BUDGET_PX || uni > WINDOW_INNER_BUDGET_PX) {
                problems.add(label + " line " + line[0] + " exceeds " + WINDOW_INNER_BUDGET_PX
                        + "px: nonUnicode=" + nonUni + "px, unicode=" + uni + "px, text=[" + text + "]");
            }
        }
    }

    private static void runLocaleCorpusChecks(String label, IResourcePack pack, MetadataSerializer ms,
                                              Map<String, String> affsEnMap, Map<String, String> affsRuMap,
                                              Map<String, String> stellurgyEnMap, Map<String, String> stellurgyRuMap,
                                              Set<String> derivedAffsKeys, List<String> problems) throws IOException {
        SimpleReloadableResourceManager rm = new SimpleReloadableResourceManager(ms);
        rm.reloadResources(Collections.singletonList(pack));
        for (String domain : Arrays.asList("stellurgy", "libvulpes", "affs", "valkyrienskies")) {
            if (!rm.getResourceDomains().contains(domain)) {
                problems.add(label + " resource manager domains lack " + domain + ": " + rm.getResourceDomains());
            }
        }

        Locale enLocale = new Locale();
        enLocale.loadLocaleDataFiles(rm, Collections.singletonList("en_us"));
        Locale ruLocale = new Locale();
        ruLocale.loadLocaleDataFiles(rm, Arrays.asList("en_us", "ru_ru"));

        checkLocaleMapMatches(enLocale, affsEnMap, label + " en_us affs", false, problems);
        for (String key : derivedAffsKeys) {
            if (!enLocale.hasKey(key)) {
                problems.add(label + " en_us lacks derived affs display key " + key);
            }
        }
        for (String chatKey : Arrays.asList("msg.shipentry.arrived", "msg.shipdescent.arrived")) {
            String expectedEn = stellurgyEnMap.get(chatKey);
            if (!enLocale.hasKey(chatKey) || (expectedEn != null && !expectedEn.contains("%")
                    && !expectedEn.equals(enLocale.formatMessage(chatKey, new Object[0])))) {
                problems.add(label + " en_us chat key " + chatKey + " resolved to ["
                        + (enLocale.hasKey(chatKey) ? enLocale.formatMessage(chatKey, new Object[0]) : "<absent>")
                        + "], expected en_us value");
            }
        }

        checkLocaleMapMatches(ruLocale, affsRuMap, label + " ru_ru affs", true, problems);
        for (String key : affsEnMap.keySet()) {
            if (!ruLocale.hasKey(key)) {
                problems.add(label + " ru_ru Locale lacks affs key " + key);
                continue;
            }
            String got = ruLocale.formatMessage(key, new Object[0]);
            String expectedRu = affsRuMap.get(key);
            if (expectedRu == null || !expectedRu.equals(got)) {
                problems.add(label + " ru_ru key " + key + " gave [" + got
                        + "], ru_ru.lang value=[" + (expectedRu == null ? "<missing row>" : expectedRu) + "]");
            }
        }
        for (String chatKey : Arrays.asList("msg.shipentry.arrived", "msg.shipdescent.arrived")) {
            String expectedRu = stellurgyRuMap.get(chatKey);
            String got = ruLocale.hasKey(chatKey)
                    ? ruLocale.formatMessage(chatKey, new Object[0]) : "<absent>";
            if (expectedRu == null || !expectedRu.equals(got)) {
                problems.add(label + " ru_ru chat key " + chatKey + " resolved to [" + got
                        + "], expected ru_ru sentence [" + expectedRu + "]");
            }
        }
    }

    private static void checkLocaleMapMatches(Locale locale, Map<String, String> expectedMap,
                                              String label, boolean exactNonPercent,
                                              List<String> problems) {
        int present = 0;
        for (Map.Entry<String, String> e : expectedMap.entrySet()) {
            String key = e.getKey();
            if (!locale.hasKey(key)) {
                problems.add(label + " Locale missing key " + key);
                continue;
            }
            present++;
            String got = locale.formatMessage(key, new Object[0]);
            if (got.equals(key) || got.startsWith("Format error:")) {
                problems.add(label + " key " + key + " failed to render: [" + got + "]");
            } else if (exactNonPercent && e.getValue() != null && !e.getValue().contains("%")
                    && !e.getValue().equals(got)) {
                problems.add(label + " key " + key + " gave [" + got + "], expected [" + e.getValue() + "]");
            }
        }
        if (expectedMap.size() >= 60 && present < expectedMap.size()) {
            problems.add(label + " resolved " + present + " of " + expectedMap.size() + " expected keys");
        }
    }

    /**
     * For one non-en_us locale code, finds a key defined ONLY in one domain's catalogues across all
     * domains (so cross-domain merge order cannot decide its winner) with a backslash-free,
     * percent-free value differing from en_us, and checks Locale returns that exact value.
     */
    private static void checkDistinctiveLocaleValue(String code, IResourcePack pack, MetadataSerializer ms,
                                                     List<String> problems) throws IOException {
        List<File> langDirs = new ArrayList<>();
        for (String domain : Arrays.asList("stellurgy", "libvulpes", "affs", "valkyrienskies")) {
            langDirs.add(domainLangDir(domain));
        }
        Map<String, Map<String, String>> enMaps = new TreeMap<>();
        Map<String, Map<String, String>> locMaps = new TreeMap<>();
        for (File dir : langDirs) {
            String domain = dir.getParentFile().getName();
            File enF = new File(dir, "en_us.lang");
            File locF = new File(dir, code + ".lang");
            enMaps.put(domain, enF.isFile() ? LangPackCheck.parseLangMap(readUtf8(enF))
                    : Collections.<String, String>emptyMap());
            locMaps.put(domain, locF.isFile() ? LangPackCheck.parseLangMap(readUtf8(locF))
                    : Collections.<String, String>emptyMap());
        }

        String foundKey = null;
        String foundVal = null;
        outer:
        for (Map.Entry<String, Map<String, String>> e : locMaps.entrySet()) {
            String domain = e.getKey();
            Map<String, String> locMap = e.getValue();
            Map<String, String> domainEn = enMaps.get(domain);
            for (Map.Entry<String, String> kv : new TreeMap<>(locMap).entrySet()) {
                String key = kv.getKey();
                String val = kv.getValue();
                if (val == null || val.isEmpty() || val.contains("%") || val.contains("\\")
                        || val.startsWith(" ") || val.endsWith(" ")) {
                    continue;
                }
                if (!domainEn.containsKey(key) || val.equals(domainEn.get(key))) {
                    continue;
                }
                boolean uniqueToDomain = true;
                for (Map.Entry<String, Map<String, String>> other : enMaps.entrySet()) {
                    String otherDomain = other.getKey();
                    if (otherDomain.equals(domain)) {
                        continue;
                    }
                    if (other.getValue().containsKey(key) || locMaps.get(otherDomain).containsKey(key)) {
                        uniqueToDomain = false;
                        break;
                    }
                }
                if (uniqueToDomain) {
                    foundKey = key;
                    foundVal = val;
                    break outer;
                }
            }
        }
        if (foundKey == null) {
            problems.add("locale " + code + " has no domain-unique non-en_us distinctive value key");
            return;
        }

        SimpleReloadableResourceManager rm = new SimpleReloadableResourceManager(ms);
        rm.reloadResources(Collections.singletonList(pack));
        Locale loc = new Locale();
        loc.loadLocaleDataFiles(rm, Arrays.asList("en_us", code));
        String got = loc.hasKey(foundKey) ? loc.formatMessage(foundKey, new Object[0]) : "<absent>";
        if (!loc.hasKey(foundKey) || !foundVal.equals(got)) {
            problems.add("locale " + code + " distinctive key " + foundKey + " resolved to [" + got
                    + "], expected [" + foundVal + "]");
        }
    }

    private static File domainLangDir(String domain) {
        if ("valkyrienskies".equals(domain)) {
            return new File("valkyrienskies/src/main/resources/assets/valkyrienskies/lang");
        }
        return new File("src/main/resources/assets/" + domain + "/lang");
    }

    private static Map<String, String> readDomainLang(String domain, String fileName) throws IOException {
        return LangPackCheck.parseLangMap(readUtf8(new File(domainLangDir(domain), fileName)));
    }

    private static Map<String, String> readAffsJavaSources() throws IOException {
        Map<String, String> out = new TreeMap<>();
        File root = new File("src/main/java/dev/stannismod/stellurgy/affs");
        try (Stream<Path> stream = Files.walk(root.toPath())) {
            for (Path p : (Iterable<Path>) stream::iterator) {
                if (Files.isRegularFile(p) && p.toString().endsWith(".java")) {
                    String name = p.getFileName().toString();
                    out.put(name.substring(0, name.length() - ".java".length()), readUtf8(p.toFile()));
                }
            }
        }
        return out;
    }

    private static void collectJavaFiles(File root, final Map<String, String> out) throws IOException {
        try (Stream<Path> stream = Files.walk(root.toPath())) {
            for (Path p : (Iterable<Path>) stream::iterator) {
                if (Files.isRegularFile(p) && p.toString().endsWith(".java")) {
                    String rel = root.toPath().relativize(p).toString().replace('\\', '/');
                    out.put(rel, readUtf8(p.toFile()));
                }
            }
        }
    }

    private static Map<String, List<String>> collectLangFileNames(File assetsDir) {
        Map<String, List<String>> out = new TreeMap<>();
        File[] domains = assetsDir.listFiles();
        if (domains == null) {
            return out;
        }
        Arrays.sort(domains);
        for (File domainDir : domains) {
            File langDir = new File(domainDir, "lang");
            if (!langDir.isDirectory()) {
                continue;
            }
            List<String> names = new ArrayList<>();
            File[] files = langDir.listFiles();
            if (files != null) {
                Arrays.sort(files);
                for (File f : files) {
                    if (f.isFile() && f.getName().endsWith(".lang")) {
                        names.add(f.getName());
                    }
                }
            }
            out.put(domainDir.getName(), names);
        }
        return out;
    }

    private static void mergeDomainFileNames(Map<String, List<String>> target,
                                             Map<String, List<String>> addition) {
        for (Map.Entry<String, List<String>> e : addition.entrySet()) {
            List<String> list = target.get(e.getKey());
            if (list == null) {
                target.put(e.getKey(), new ArrayList<>(e.getValue()));
            } else {
                list.addAll(e.getValue());
            }
        }
    }

    private static Map<String, List<String>> copyFileMap(Map<String, List<String>> src) {
        Map<String, List<String>> out = new TreeMap<>();
        for (Map.Entry<String, List<String>> e : src.entrySet()) {
            out.put(e.getKey(), new ArrayList<>(e.getValue()));
        }
        return out;
    }

    private static boolean containsSubstring(List<String> lines, String needle) {
        for (String line : lines) {
            if (line.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private static String preview(List<String> items, int limit) {
        int n = Math.min(limit, items.size());
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) {
            if (i > 0) {
                sb.append(" | ");
            }
            sb.append(items.get(i));
        }
        if (items.size() > n) {
            sb.append(" | ... and ").append(items.size() - n).append(" more");
        }
        return sb.toString();
    }

    private static MetadataSerializer metadataSerializer() {
        MetadataSerializer ms = new MetadataSerializer();
        ms.registerMetadataSectionType(new PackMetadataSectionSerializer(), PackMetadataSection.class);
        ms.registerMetadataSectionType(new LanguageMetadataSectionSerializer(), LanguageMetadataSection.class);
        return ms;
    }

    private static DummyModContainer containerFor(final File source, final boolean jar) {
        DummyModContainer container = new DummyModContainer(new ModMetadata()) {
            @Override
            public File getSource() {
                return source;
            }

            @Override
            public String getName() {
                return "StellurgyLangContractPack";
            }

            @Override
            public Class<?> getCustomResourcePackClass() {
                return jar ? FMLFileResourcePack.class : FMLFolderResourcePack.class;
            }
        };
        container.getMetadata().modId = "stellurgy";
        container.getMetadata().name = "Stellurgy";
        return container;
    }

    private static void writeResourceZip(File zipFile, File... resourceRoots) throws IOException {
        ZipOutputStream out = new ZipOutputStream(new FileOutputStream(zipFile));
        try {
            Set<String> written = new TreeSet<>();
            for (File root : resourceRoots) {
                try (Stream<Path> stream = Files.walk(root.toPath())) {
                    for (Path p : (Iterable<Path>) stream::iterator) {
                        if (Files.isRegularFile(p)) {
                            String rel = root.toPath().relativize(p).toString().replace('\\', '/');
                            if (written.add(rel)) {
                                out.putNextEntry(new ZipEntry(rel));
                                out.write(Files.readAllBytes(p));
                                out.closeEntry();
                            }
                        }
                    }
                }
            }
        } finally {
            out.close();
        }
    }

    private static byte[] loadVanillaGlyphSizes() throws IOException {
        return loadClasspathBytes("/assets/minecraft/font/glyph_sizes.bin");
    }

    private static BufferedImage loadVanillaAsciiPng() throws IOException {
        InputStream in = LangPackContractTest.class.getResourceAsStream("/assets/minecraft/textures/font/ascii.png");
        assertNotNull("vanilla ascii.png on classpath", in);
        try {
            BufferedImage img = ImageIO.read(in);
            assertNotNull("vanilla ascii.png decoded", img);
            return img;
        } finally {
            in.close();
        }
    }

    private static byte[] loadClasspathBytes(String resource) throws IOException {
        InputStream in = LangPackContractTest.class.getResourceAsStream(resource);
        assertNotNull("classpath resource present: " + resource, in);
        try {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] tmp = new byte[4096];
            int n;
            while ((n = in.read(tmp)) != -1) {
                buf.write(tmp, 0, n);
            }
            return buf.toByteArray();
        } finally {
            in.close();
        }
    }

    private static String readUtf8(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private static String readStreamUtf8(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] tmp = new byte[4096];
        int n;
        while ((n = in.read(tmp)) != -1) {
            buf.write(tmp, 0, n);
        }
        return new String(buf.toByteArray(), StandardCharsets.UTF_8);
    }
}
