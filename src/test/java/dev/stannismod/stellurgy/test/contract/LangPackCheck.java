package dev.stannismod.stellurgy.test.contract;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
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
import net.minecraftforge.fml.common.DummyModContainer;
import net.minecraftforge.fml.common.ModMetadata;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;

/**
 * Pure judge for the lang / resource-pack load contract ({@code INV-LANG-01}..{@code INV-LANG-04}
 * of {@code docs/system/30-contracts/C7-lang-assets.md}).
 *
 * <p>One judge serves both Gradle's {@code checkLangKeys} task (via {@link #main(String[])}, which
 * runs over the source roots, processed resources and the freshly built jar) and unit tests in
 * {@code testUnit}, which call the pure decision methods directly on synthetic inputs without any
 * Minecraft boot. Every decision method takes its inputs explicitly, mutates none of them and holds
 * no mutable static state.</p>
 *
 * <p><b>What it cannot see:</b> keys computed at runtime by non-literal expressions outside the
 * derived AFFS rules; non-AFFS {@code getName()}/{@code getModularInventoryName()} string returns
 * that are not literal call arguments; custom resource packs replacing vanilla fonts; visual
 * placement on screen (width is measured against vanilla glyph metrics only).</p>
 */
public final class LangPackCheck {

    /** Vanilla 1.12 pack format: never 2, which Forge wraps in LegacyV2Adapter. A compile-time constant. */
    public static final int EXPECTED_PACK_FORMAT = 3;

    /** A constant: a compiled Pattern is immutable. */
    private static final Pattern LOCALE_FILENAME =
            Pattern.compile("^[a-z]{2,3}_[a-z]{2}\\.lang$");

    /** A constant: a compiled Pattern is immutable. */
    private static final Pattern BLOCK_CONSTRUCTION =
            Pattern.compile("\\bnew\\s+(Block\\w+)\\s*\\(\\s*\"([a-z0-9_]+)\"\\s*,");

    /** A constant: a compiled Pattern is immutable. */
    private static final Pattern SET_UNLOCALIZED_LITERAL =
            Pattern.compile("\\bsetUnlocalizedName\\s*\\(\\s*\"([^\"]+)\"");

    /** A constant: a compiled Pattern is immutable. */
    private static final Pattern CREATIVE_TAB_LITERAL =
            Pattern.compile("\\bnew\\s+CreativeTabs\\s*\\(\\s*\"([^\"]+)\"");

    /** A constant: a compiled Pattern is immutable. */
    private static final Pattern AFFS_KEY_LITERAL =
            Pattern.compile("\"((?:gui|tile|item|chat|itemGroup|key)\\.[A-Za-z0-9_.:-]+)\"");

    /** A constant: a compiled Pattern is immutable. */
    private static final Pattern TIER_COUNT_DECL =
            Pattern.compile("\\bint\\s+TIER_COUNT\\s*=\\s*(\\d+)");

    /** Literal key calls: the six classic localization entry points plus reportToCrew. */
    private static List<Pattern> literalCallPatterns() {
        return Arrays.asList(
                Pattern.compile("getLocalizedString\\s*\\(\\s*\"([^\"]+)\""),
                Pattern.compile("I18n\\s*\\.\\s*format\\s*\\(\\s*\"([^\"]+)\""),
                Pattern.compile("translateToLocal\\s*\\(\\s*\"([^\"]+)\""),
                Pattern.compile("new\\s+TextComponentTranslation\\s*\\(\\s*\"([^\"]+)\""),
                Pattern.compile("\\btr\\s*\\(\\s*\"([^\"]+)\""),
                Pattern.compile("\\bmessagePilot\\s*\\(\\s*\"([^\"]+)\""),
                Pattern.compile("\\breportToCrew\\s*\\(\\s*\"([^\"]+)\"")
        );
    }

    /** The legacy exemption's reason text — every exemption carries a non-blank reason. */
    public static final String GUARDED_TOOLTIP_NONE_REASON =
            "optional by design: TooltipInjector guards it with I18n.hasKey";

    /**
     * Vanilla's ASCII character lookup table string from {@code FontRenderer.getCharWidth}
     * ({@code FontRenderer.java:664}). A compile-time String constant.
     */
    private static final String GLYPH_CHARS =
            "\u00c0\u00c1\u00c2\u00c8\u00ca\u00cb\u00cd\u00d3\u00d4\u00d5\u00da\u00df\u00e3\u00f5\u011f\u0130\u0131\u0152\u0153\u015e\u015f\u0174\u0175\u017e\u0207\u0000\u0000\u0000\u0000\u0000\u0000\u0000 !\"#$%&'()*+,-./0123456789:;<=>?@ABCDEFGHIJKLMNOPQRSTUVWXYZ[\\]^_`abcdefghijklmnopqrstuvwxyz{|}~\u0000\u00c7\u00fc\u00e9\u00e2\u00e4\u00e0\u00e5\u00e7\u00ea\u00eb\u00e8\u00ef\u00ee\u00ec\u00c4\u00c5\u00c9\u00e6\u00c6\u00f4\u00f6\u00f2\u00fb\u00f9\u00ff\u00d6\u00dc\u00f8\u00a3\u00d8\u00d7\u0192\u00e1\u00ed\u00f3\u00fa\u00f1\u00d1\u00aa\u00ba\u00bf\u00ae\u00ac\u00bd\u00bc\u00a1\u00ab\u00bb\u2591\u2592\u2593\u2502\u2524\u2561\u2562\u2556\u2555\u2563\u2551\u2557\u255d\u255c\u255b\u2510\u2514\u2534\u252c\u251c\u2500\u253c\u255e\u255f\u255a\u2554\u2569\u2566\u2560\u2550\u256c\u2567\u2568\u2564\u2565\u2559\u2558\u2552\u2553\u256b\u256a\u2518\u250c\u2588\u2584\u258c\u2590\u2580\u03b1\u03b2\u0393\u03c0\u03a3\u03c3\u03bc\u03c4\u03a6\u0398\u03a9\u03b4\u221e\u2205\u2208\u2229\u2261\u00b1\u2265\u2264\u2320\u2321\u00f7\u2248\u00b0\u2219\u00b7\u221a\u207f\u00b2\u25a0\u0000";

    private LangPackCheck() {
    }

    /**
     * Judges root {@code pack.mcmeta} text: must be one JSON object whose {@code pack} object
     * carries integer {@code pack_format} equal to {@link #EXPECTED_PACK_FORMAT} (3), never 2
     * (the format that makes Forge wrap the pack in {@code LegacyV2Adapter},
     * {@code FMLClientHandler.java:637-642}).
     */
    public static List<String> packMetadataProblems(String packMcmetaJson) {
        List<String> problems = new ArrayList<>();
        if (packMcmetaJson == null || packMcmetaJson.trim().isEmpty()) {
            problems.add("pack.mcmeta is missing or empty");
            return problems;
        }
        final JsonElement root;
        try {
            root = new JsonParser().parse(packMcmetaJson);
        } catch (RuntimeException e) {
            problems.add("pack.mcmeta is not valid JSON: " + e.getClass().getSimpleName());
            return problems;
        }
        if (root == null || !root.isJsonObject()) {
            problems.add("pack.mcmeta root is not a JSON object");
            return problems;
        }
        JsonObject rootObj = root.getAsJsonObject();
        JsonElement packEl = rootObj.get("pack");
        if (packEl == null || !packEl.isJsonObject()) {
            problems.add("pack.mcmeta has no \"pack\" JSON object section");
            return problems;
        }
        JsonElement formatEl = packEl.getAsJsonObject().get("pack_format");
        if (formatEl == null || !formatEl.isJsonPrimitive()) {
            problems.add("pack.mcmeta pack section has no pack_format primitive");
            return problems;
        }
        JsonPrimitive prim = formatEl.getAsJsonPrimitive();
        if (!prim.isNumber()) {
            problems.add("pack.mcmeta pack_format is not a JSON integer number: " + prim);
            return problems;
        }
        int format = prim.getAsInt();
        if (format != EXPECTED_PACK_FORMAT || prim.getAsDouble() != EXPECTED_PACK_FORMAT) {
            problems.add("pack.mcmeta pack_format is " + prim.getAsString()
                    + ", expected " + EXPECTED_PACK_FORMAT
                    + " (pack_format 2 wraps the pack in LegacyV2Adapter, rewriting locale country codes to uppercase)");
        }
        return problems;
    }

    /**
     * Judges each domain's {@code .lang} filenames against the lowercase locale rule and each
     * domain's expected locale-code set. {@code null} expected set for a domain applies the
     * general lowercase + {@code en_us.lang} rule without pinning its exact locale set.
     */
    public static List<String> langFilenameProblems(Map<String, List<String>> actualByDomain,
                                                    Map<String, Set<String>> expectedCodesByDomain) {
        List<String> problems = new ArrayList<>();
        Set<String> domains = new TreeSet<>();
        if (actualByDomain != null) domains.addAll(actualByDomain.keySet());
        if (expectedCodesByDomain != null) domains.addAll(expectedCodesByDomain.keySet());

        for (String domain : domains) {
            List<String> actualList = actualByDomain == null ? null : actualByDomain.get(domain);
            List<String> actual = actualList == null
                    ? Collections.<String>emptyList() : actualList;
            Set<String> actualSet = new TreeSet<>(actual);

            if (actual.isEmpty()) {
                problems.add("domain " + domain + " ships no .lang files");
                continue;
            }
            for (String name : actualSet) {
                if (name == null || !name.equals(name.toLowerCase(java.util.Locale.ROOT))) {
                    problems.add("domain " + domain + " lang filename " + name + " is not all-lowercase");
                } else if (!LOCALE_FILENAME.matcher(name).matches()) {
                    problems.add("domain " + domain + " lang filename " + name
                            + " does not match <lowercase lang>_<lowercase region>.lang");
                }
            }
            if (!actualSet.contains("en_us.lang")) {
                problems.add("domain " + domain + " lang files lack en_us.lang (Locale loads en_us first)");
            }
            Set<String> expectedCodes = expectedCodesByDomain == null
                    ? null : expectedCodesByDomain.get(domain);
            if (expectedCodes != null) {
                Set<String> expectedFiles = new TreeSet<>();
                for (String code : expectedCodes) {
                    expectedFiles.add(code + ".lang");
                }
                Set<String> missing = new TreeSet<>(expectedFiles);
                missing.removeAll(actualSet);
                Set<String> extra = new TreeSet<>(actualSet);
                extra.removeAll(expectedFiles);
                if (!missing.isEmpty() || !extra.isEmpty()) {
                    problems.add("domain " + domain + " lang file set mismatch: missing " + missing
                            + ", unexpected " + extra);
                }
            }
        }
        return problems;
    }

    /** Sorted keys present in {@code enUs} but absent from {@code ruRu}. Never mutates inputs. */
    public static List<String> missingRussianKeys(Map<String, String> enUs, Map<String, String> ruRu) {
        Set<String> missing = new TreeSet<>();
        if (enUs != null) missing.addAll(enUs.keySet());
        if (ruRu != null) missing.removeAll(ruRu.keySet());
        return new ArrayList<>(missing);
    }

    /**
     * Judges {@code ru_ru} coverage of {@code en_us} against an explicit non-negative ceiling on
     * missing keys. {@code maxAllowedMissing} is an explicit input so callers choose strict zero or
     * a legacy ratchet without the pure law hiding a default.
     */
    public static List<String> russianCoverageProblems(String domain,
                                                       Map<String, String> enUs,
                                                       Map<String, String> ruRu,
                                                       int maxAllowedMissing) {
        List<String> problems = new ArrayList<>();
        if (maxAllowedMissing < 0) {
            problems.add("negative ru_ru missing-key ceiling for domain " + domain);
            return problems;
        }
        List<String> missing = missingRussianKeys(enUs, ruRu);
        if (missing.size() > maxAllowedMissing) {
            List<String> sample = missing.subList(0, Math.min(30, missing.size()));
            problems.add("domain " + domain + " ru_ru misses " + missing.size()
                    + " en_us keys (allowed ceiling " + maxAllowedMissing + "): " + sample
                    + (missing.size() > sample.size() ? " and " + (missing.size() - sample.size()) + " more" : ""));
        }
        return problems;
    }

    /**
     * Non-growing legacy {@code ru_ru} debt ceiling per domain: zero for {@code affs} and every
     * domain without an explicit legacy allowance, fixed legacy ceilings for {@code stellurgy}
     * and {@code libvulpes} that may only shrink as translations land.
     */
    public static int defaultRussianMissingCeiling(String domain) {
        if ("stellurgy".equals(domain)) {
            return 940;
        }
        if ("libvulpes".equals(domain)) {
            return 25;
        }
        return 0;
    }

    /**
     * Judges localization string literals across Java sources. {@code javaSourceByRelativePath}
     * maps relative Java path (with {@code /} separators) to source text. Checks comment-stripped
     * text for the seven literal call patterns, plus key-prefixed string literals in files under
     * {@code /affs/}. Exemptions are a two-way ratchet: non-blank reason, key absent from
     * {@code catalogueKeys}, and literal still present in at least one source file.
     */
    public static List<String> literalKeyProblems(Map<String, String> javaSourceByRelativePath,
                                                  Set<String> catalogueKeys,
                                                  Map<String, String> exemptions) {
        Set<String> problems = new TreeSet<>();
        Set<String> allMatchedLiterals = new TreeSet<>();
        Set<String> catalogue = catalogueKeys == null ? Collections.<String>emptySet() : catalogueKeys;
        Map<String, String> exempt = exemptions == null
                ? Collections.<String, String>emptyMap() : exemptions;
        List<Pattern> calls = literalCallPatterns();

        if (javaSourceByRelativePath != null) {
            Map<String, String> sortedSources = new TreeMap<>(javaSourceByRelativePath);
            for (Map.Entry<String, String> entry : sortedSources.entrySet()) {
                String path = entry.getKey().replace('\\', '/');
                String code = stripJavaComments(entry.getValue());
                Set<String> foundInFile = new TreeSet<>();

                for (Pattern pattern : calls) {
                    Matcher m = pattern.matcher(code);
                    while (m.find()) {
                        foundInFile.add(m.group(1));
                    }
                }
                if (path.contains("/affs/") || path.startsWith("affs/")) {
                    Matcher m = AFFS_KEY_LITERAL.matcher(code);
                    while (m.find()) {
                        foundInFile.add(m.group(1));
                    }
                }

                for (String key : foundInFile) {
                    allMatchedLiterals.add(key);
                    if (key.endsWith(".") || !key.contains(".") || exempt.containsKey(key) || catalogue.contains(key)) {
                        continue;
                    }
                    problems.add("localization literal " + key + " in " + path
                            + " resolves in no shipped en_us or vanilla en_us catalogue");
                }
            }
        }

        for (Map.Entry<String, String> entry : exempt.entrySet()) {
            String key = entry.getKey();
            String reason = entry.getValue();
            if (reason == null || reason.trim().isEmpty()) {
                problems.add("exemption " + key + " has a blank reason");
            }
            if (catalogue.contains(key)) {
                problems.add("exemption " + key + " is stale: a shipped catalogue now defines it");
            }
            if (!allMatchedLiterals.contains(key)) {
                problems.add("exemption " + key + " is stale: no source file passes it as a literal any more");
            }
        }
        List<String> sorted = new ArrayList<>(problems);
        Collections.sort(sorted);
        return sorted;
    }

    /**
     * Derives expected lang display keys for the {@code affs} content from its Java sources keyed
     * by simple class name: every registered block's {@code tile.<unloc>.name}, tiered
     * {@code ItemBlockTiered} keys {@code tile.<path>.tier<t>.name} for each tier below the
     * block's resolved {@code TIER_COUNT}, non-block {@code item.<unloc>.name} keys and
     * {@code itemGroup.<label>} tab titles. Applies vanilla's unlocalized-name rules
     * ({@code Block.java:993-995}, {@code Item.java:364-366,461-464}, {@code ItemBlock.java:137-148},
     * {@code ItemBlockTiered.java:28-31}). Returns an unmodifiable set; never mutates the input map.
     */
    public static Set<String> affsDerivedDisplayKeys(Map<String, String> affsJavaBySimpleClassName) {
        Set<String> keys = new TreeSet<>();
        if (affsJavaBySimpleClassName == null) {
            return Collections.unmodifiableSet(keys);
        }
        Map<String, String> sources = new TreeMap<>();
        for (Map.Entry<String, String> e : affsJavaBySimpleClassName.entrySet()) {
            sources.put(e.getKey(), stripJavaComments(e.getValue()));
        }

        String afs = sources.get("AdvancedForceFieldSystem");
        if (afs != null) {
            Matcher m = BLOCK_CONSTRUCTION.matcher(afs);
            while (m.find()) {
                String blockClass = m.group(1);
                String path = m.group(2);
                String bs = sources.get(blockClass);
                String unloc = path;
                if (bs != null) {
                    Matcher u = SET_UNLOCALIZED_LITERAL.matcher(bs);
                    if (u.find()) {
                        unloc = u.group(1);
                    }
                }
                keys.add("tile." + unloc + ".name");

                boolean customItemBlock = bs != null
                        && Pattern.compile("\\bclass\\s+" + Pattern.quote(blockClass)
                                + "\\b[^{]*\\bIHasItemBlock\\b").matcher(bs).find();
                if (customItemBlock) {
                    int at = bs.indexOf("createItemBlock");
                    String window = at >= 0 ? bs.substring(at, Math.min(bs.length(), at + 600)) : "";
                    Matcher r = Pattern.compile("\\breturn\\s+new\\s+(\\w+)\\s*\\(").matcher(window);
                    if (r.find()) {
                        String itemClass = r.group(1);
                        boolean tiered = "ItemBlockTiered".equals(itemClass)
                                || (sources.get(itemClass) != null
                                    && Pattern.compile("\\bclass\\s+" + Pattern.quote(itemClass)
                                            + "\\b[^{]*\\bextends\\s+ItemBlockTiered\\b")
                                        .matcher(sources.get(itemClass)).find());
                        if (tiered) {
                            Integer tierCount = resolveTierCount(sources, bs, window);
                            if (tierCount != null && tierCount > 0) {
                                for (int t = 0; t < tierCount; t++) {
                                    keys.add("tile." + path + ".tier" + t + ".name");
                                }
                            }
                        }
                    }
                }
            }

            Matcher tab = CREATIVE_TAB_LITERAL.matcher(afs);
            while (tab.find()) {
                keys.add("itemGroup." + tab.group(1));
            }
        }

        for (Map.Entry<String, String> e : sources.entrySet()) {
            String code = e.getValue();
            if (Pattern.compile("\\bclass\\s+\\w+\\s+extends\\s+Item\\b").matcher(code).find()) {
                Matcher u = SET_UNLOCALIZED_LITERAL.matcher(code);
                while (u.find()) {
                    keys.add("item." + u.group(1) + ".name");
                }
            }
            Matcher tab = CREATIVE_TAB_LITERAL.matcher(code);
            while (tab.find()) {
                keys.add("itemGroup." + tab.group(1));
            }
        }
        return Collections.unmodifiableSet(keys);
    }

    /** Reports each expected derived key absent from {@code catalogueKeys}, sorted by key. */
    public static List<String> missingDerivedKeyProblems(Collection<String> expectedKeys,
                                                         Set<String> catalogueKeys,
                                                         String catalogueLabel) {
        List<String> problems = new ArrayList<>();
        if (expectedKeys == null) {
            return problems;
        }
        Set<String> sorted = new TreeSet<>(expectedKeys);
        for (String key : sorted) {
            if (catalogueKeys == null || !catalogueKeys.contains(key)) {
                problems.add("missing derived key " + key + " in " + catalogueLabel);
            }
        }
        return problems;
    }

    /**
     * Vanilla {@code FontRenderer.readFontTexture} glyph advance table computed from the pixel
     * alpha of vanilla {@code textures/font/ascii.png} ({@code FontRenderer.java:153-188}).
     * Pure AWT image math — no TextureManager, GL or Minecraft instance.
     */
    public static int[] asciiCharWidths(BufferedImage ascii) {
        int width = ascii.getWidth();
        int height = ascii.getHeight();
        int cellW = width / 16;
        int cellH = height / 16;
        float scale = 8.0F / (float) cellW;
        int[] charWidth = new int[256];

        for (int i = 0; i < 256; ++i) {
            int colInGrid = i % 16;
            int rowInGrid = i / 16;
            if (i == 32) {
                charWidth[i] = 4;
            }
            int lastCol;
            for (lastCol = cellW - 1; lastCol >= 0; --lastCol) {
                boolean blank = true;
                for (int y = 0; y < cellH && blank; ++y) {
                    int pixel = ascii.getRGB(colInGrid * cellW + lastCol, rowInGrid * cellH + y);
                    if ((pixel >> 24 & 255) != 0) {
                        blank = false;
                    }
                }
                if (!blank) {
                    break;
                }
            }
            ++lastCol;
            charWidth[i] = (int) (0.5D + (double) ((float) lastCol * scale)) + 1;
        }
        return charWidth;
    }

    /**
     * Vanilla {@code FontRenderer.getStringWidth} / {@code getCharWidth} law
     * ({@code FontRenderer.java:600-683}) computed from vanilla {@code font/glyph_sizes.bin} bytes
     * and {@link #asciiCharWidths(BufferedImage)} output, for either unicode or non-unicode mode.
     */
    public static int vanillaStringWidth(String text, byte[] glyphSizes, int[] asciiCharWidth,
                                         boolean unicodeFlag) {
        if (text == null) {
            return 0;
        }
        int total = 0;
        boolean italic = false;
        for (int j = 0; j < text.length(); ++j) {
            char c = text.charAt(j);
            int w = charWidth(c, glyphSizes, asciiCharWidth, unicodeFlag);
            if (w < 0 && j < text.length() - 1) {
                ++j;
                c = text.charAt(j);
                if (c == 'l' || c == 'L') {
                    italic = true;
                } else if (c == 'r' || c == 'R') {
                    italic = false;
                }
                w = 0;
            }
            total += w;
            if (italic && w > 0) {
                ++total;
            }
        }
        return total;
    }

    /** True if the string exceeds {@code budgetPx} under EITHER non-unicode or unicode metrics. */
    public static boolean exceedsWidthBudget(String text, int budgetPx, byte[] glyphSizes,
                                             int[] asciiCharWidth) {
        return vanillaStringWidth(text, glyphSizes, asciiCharWidth, false) > budgetPx
                || vanillaStringWidth(text, glyphSizes, asciiCharWidth, true) > budgetPx;
    }

    private static int charWidth(char character, byte[] glyphSizes, int[] asciiCharWidth,
                                 boolean unicodeFlag) {
        if (character == 160) {
            return 4;
        }
        if (character == 167) {
            return -1;
        }
        if (character == ' ') {
            return 4;
        }
        int idx = GLYPH_CHARS.indexOf(character);
        if (character > 0 && idx != -1 && !unicodeFlag) {
            return asciiCharWidth[idx];
        }
        int code = character;
        if (glyphSizes != null && code < glyphSizes.length) {
            int j = glyphSizes[code] & 255;
            if (j != 0) {
                int k = j >>> 4;
                int l = (j & 15) + 1;
                return (l - k) / 2 + 1;
            }
        }
        return 0;
    }

    private static Integer resolveTierCount(Map<String, String> sources, String blockSource,
                                            String createWindow) {
        Matcher inBlock = TIER_COUNT_DECL.matcher(blockSource);
        if (inBlock.find()) {
            return Integer.valueOf(inBlock.group(1));
        }
        Matcher qualified = Pattern.compile("(\\w+)\\.TIER_COUNT").matcher(createWindow);
        if (qualified.find()) {
            String ownerSource = sources.get(qualified.group(1));
            if (ownerSource != null) {
                Matcher inOwner = TIER_COUNT_DECL.matcher(ownerSource);
                if (inOwner.find()) {
                    return Integer.valueOf(inOwner.group(1));
                }
            }
        }
        String generatorSource = sources.get("BlockFieldGenerator");
        if (generatorSource != null) {
            Matcher inGen = TIER_COUNT_DECL.matcher(generatorSource);
            if (inGen.find()) {
                return Integer.valueOf(inGen.group(1));
            }
        }
        return null;
    }

    /**
     * Removes {@code //} and {@code /* ... *&#47;} comments while preserving string/char literal
     * contents and every newline (so line positions in the returned text match the source).
     */
    public static String stripJavaComments(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(text.length());
        boolean inBlock = false;
        for (int lineStart = 0; lineStart <= text.length();) {
            int lineEnd = text.indexOf('\n', lineStart);
            String line = lineEnd < 0 ? text.substring(lineStart) : text.substring(lineStart, lineEnd);
            StringBuilder kept = new StringBuilder();
            boolean inStr = false;
            boolean inChr = false;
            for (int i = 0; i < line.length();) {
                char c = line.charAt(i);
                char next = i + 1 < line.length() ? line.charAt(i + 1) : '\0';
                if (inBlock) {
                    if (c == '*' && next == '/') {
                        inBlock = false;
                        i += 2;
                    } else {
                        i += 1;
                    }
                } else if (inStr || inChr) {
                    if (c == '\\' && i + 1 < line.length()) {
                        kept.append(c).append(next);
                        i += 2;
                    } else {
                        if (inStr && c == '"') {
                            inStr = false;
                        }
                        if (inChr && c == '\'') {
                            inChr = false;
                        }
                        kept.append(c);
                        i += 1;
                    }
                } else if (c == '/' && next == '/') {
                    break;
                } else if (c == '/' && next == '*') {
                    inBlock = true;
                    i += 2;
                } else {
                    if (c == '"') {
                        inStr = true;
                    } else if (c == '\'') {
                        inChr = true;
                    }
                    kept.append(c);
                    i += 1;
                }
            }
            out.append(kept);
            if (lineEnd < 0) {
                break;
            }
            out.append('\n');
            lineStart = lineEnd + 1;
        }
        return out.toString();
    }

    /** Parses a {@code .lang} text into key -> value with the same line shape Locale reads. */
    public static Map<String, String> parseLangMap(String text) {
        Map<String, String> map = new TreeMap<>();
        if (text == null) {
            return map;
        }
        for (String raw : text.split("\\r?\\n", -1)) {
            String line = raw.trim();
            int eq = line.indexOf('=');
            if (!line.isEmpty() && !line.startsWith("#") && eq > 0) {
                map.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
            }
        }
        return map;
    }

    // ------------------------------------------------------------------
    // Gradle JavaExec entry point (checkLangKeys): source + processed + jar + Locale smoke
    // ------------------------------------------------------------------

    private static final class JarModContainer extends DummyModContainer {
        private final File sourceFile;

        JarModContainer(File jarFile) {
            super(new ModMetadata());
            this.sourceFile = jarFile;
            ModMetadata md = getMetadata();
            md.modId = "stellurgy";
            md.name = "Stellurgy";
        }

        @Override
        public File getSource() {
            return sourceFile;
        }

        @Override
        public String getName() {
            return "Stellurgy";
        }

        @Override
        public Class<?> getCustomResourcePackClass() {
            return FMLFileResourcePack.class;
        }
    }

    /** Expected documented locale codes per domain (C7 INV-LANG-01). Fresh mutable map per call. */
    public static Map<String, Set<String>> documentedLocaleCodes() {
        Map<String, Set<String>> map = new LinkedHashMap<>();
        map.put("stellurgy", new TreeSet<>(Arrays.asList(
                "de_de", "en_us", "es_es", "fi_fi", "fr_fr", "pt_br", "ru_ru", "uk_ua", "zh_cn")));
        map.put("libvulpes", new TreeSet<>(Arrays.asList(
                "en_us", "es_es", "fr_fr", "ru_ru", "zh_cn")));
        map.put("affs", new TreeSet<>(Arrays.asList("en_us", "ru_ru")));
        map.put("valkyrienskies", new TreeSet<>(Arrays.asList(
                "en_pt", "en_us", "fr_fr", "zh_cn")));
        return map;
    }

    private static void collectProblems(Collection<String> target, String scope, List<String> found) {
        for (String s : found) {
            target.add("[" + scope + "] " + s);
        }
    }

    private static String readUtf8(Path path) throws IOException {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }

    private static String readStreamUtf8(InputStream in) throws IOException {
        try {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] tmp = new byte[4096];
            int n;
            while ((n = in.read(tmp)) != -1) {
                buf.write(tmp, 0, n);
            }
            return new String(buf.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            in.close();
        }
    }

    private static void collectSourceLangFiles(Path assetsDir,
                                               Map<String, List<String>> fileNamesByDomain,
                                               Map<String, Map<String, String>> enByDomain,
                                               Map<String, Map<String, String>> ruByDomain) throws IOException {
        if (!Files.isDirectory(assetsDir)) {
            return;
        }
        File[] domainDirs = assetsDir.toFile().listFiles();
        if (domainDirs == null) {
            return;
        }
        Arrays.sort(domainDirs);
        for (File domainDir : domainDirs) {
            File langDir = new File(domainDir, "lang");
            if (!langDir.isDirectory()) {
                continue;
            }
            String domain = domainDir.getName();
            List<String> names = new ArrayList<>();
            File[] langFiles = langDir.listFiles();
            if (langFiles != null) {
                Arrays.sort(langFiles);
                for (File lf : langFiles) {
                    if (lf.isFile() && lf.getName().endsWith(".lang")) {
                        names.add(lf.getName());
                    }
                }
            }
            fileNamesByDomain.put(domain, names);
            for (String name : names) {
                Map<String, String> parsed = parseLangMap(readUtf8(new File(langDir, name).toPath()));
                if ("en_us.lang".equals(name)) {
                    enByDomain.put(domain, parsed);
                } else if ("ru_ru.lang".equals(name)) {
                    ruByDomain.put(domain, parsed);
                }
            }
        }
    }

    private static void collectJavaSources(Path javaRoot, Map<String, String> out) throws IOException {
        if (!Files.isDirectory(javaRoot)) {
            return;
        }
        try (java.util.stream.Stream<Path> stream = Files.walk(javaRoot)) {
            for (Path p : (Iterable<Path>) stream::iterator) {
                if (Files.isRegularFile(p) && p.toString().endsWith(".java")) {
                    String rel = javaRoot.relativize(p).toString().replace('\\', '/');
                    out.put(rel, readUtf8(p));
                }
            }
        }
    }

    private static Set<String> runSelfControls() {
        Set<String> failures = new TreeSet<>();

        String goodPack = "{\"pack\":{\"description\":\"ok\",\"pack_format\":3}}";
        if (!packMetadataProblems(goodPack).isEmpty()) {
            failures.add("control: valid pack_format 3 rejected");
        }
        for (String bad : Arrays.asList(
                null,
                "",
                "{}",
                "{\"pack\":{\"pack_format\":2}}",
                "{\"pack\":{\"pack_format\":1}}",
                "{\"pack\":{\"pack_format\":\"3\"}}",
                "not json")) {
            if (packMetadataProblems(bad).isEmpty()) {
                failures.add("control: bad pack.mcmeta accepted: " + bad);
            }
        }

        Map<String, Set<String>> expected = documentedLocaleCodes();
        Map<String, List<String>> cleanNames = new TreeMap<>();
        for (Map.Entry<String, Set<String>> e : expected.entrySet()) {
            Set<String> files = new TreeSet<>();
            for (String code : e.getValue()) {
                files.add(code + ".lang");
            }
            cleanNames.put(e.getKey(), new ArrayList<>(files));
        }
        if (!langFilenameProblems(cleanNames, expected).isEmpty()) {
            failures.add("control: clean lowercase documented filenames rejected");
        }
        Map<String, List<String>> badNames = new TreeMap<>(cleanNames);
        List<String> stellurgyBad = new ArrayList<>(cleanNames.get("stellurgy"));
        stellurgyBad.add("ru_RU.lang");
        badNames.put("stellurgy", stellurgyBad);
        if (langFilenameProblems(badNames, expected).isEmpty()) {
            failures.add("control: uppercase ru_RU.lang filename accepted");
        }

        Map<String, String> enOne = new TreeMap<>();
        enOne.put("tile.x.name", "X");
        Map<String, String> ruEmpty = new TreeMap<>();
        if (russianCoverageProblems("affs", enOne, ruEmpty, 0).isEmpty()) {
            failures.add("control: missing ru key accepted under zero ceiling");
        }
        if (!russianCoverageProblems("stellurgy", enOne, ruEmpty, 1).isEmpty()) {
            failures.add("control: single missing ru key refused under ceiling 1");
        }

        Map<String, String> litSrc = new TreeMap<>();
        litSrc.put("dev/a/B.java", "class B { void f() { reportToCrew(\"chat.planted_missing_key\"); } }");
        Map<String, String> noExempt = new LinkedHashMap<>();
        if (literalKeyProblems(litSrc, Collections.<String>emptySet(), noExempt).size() != 1) {
            failures.add("control: reportToCrew missing literal not caught exactly once");
        }
        Map<String, String> badExempt = new LinkedHashMap<>();
        badExempt.put("msg.already.in.catalogue", "");
        if (literalKeyProblems(litSrc, Collections.singleton("msg.already.in.catalogue"), badExempt).size() < 2) {
            failures.add("control: blank-reason and catalogue-defined exemption not both refused");
        }
        return failures;
    }

    /**
     * Entry point for Gradle {@code checkLangKeys}. Args: {@code [0]} repository root directory,
     * {@code [1]} freshly built mod jar path.
     */
    public static void main(String[] args) throws Exception {
        List<String> problems = new ArrayList<>();
        Set<String> controlFailures = runSelfControls();
        for (String c : controlFailures) {
            problems.add("[checker self-control broken] " + c);
        }

        File repoRoot = new File(args[0]);
        File jarFile = new File(args[1]);
        Map<String, Set<String>> expectedLocales = documentedLocaleCodes();

        // 1. Source roots: pack.mcmeta, lang filenames, catalogues
        Path mainRes = new File(repoRoot, "src/main/resources").toPath();
        Path vsRes = new File(repoRoot, "valkyrienskies/src/main/resources").toPath();
        Path mainPackMcmeta = mainRes.resolve("pack.mcmeta");
        if (!Files.isRegularFile(mainPackMcmeta)) {
            problems.add("src/main/resources/pack.mcmeta does not exist");
        } else {
            collectProblems(problems, "src pack.mcmeta",
                    packMetadataProblems(readUtf8(mainPackMcmeta)));
        }

        Map<String, List<String>> srcFiles = new TreeMap<>();
        Map<String, Map<String, String>> srcEn = new TreeMap<>();
        Map<String, Map<String, String>> srcRu = new TreeMap<>();
        collectSourceLangFiles(mainRes.resolve("assets"), srcFiles, srcEn, srcRu);
        collectSourceLangFiles(vsRes.resolve("assets"), srcFiles, srcEn, srcRu);
        collectProblems(problems, "source lang filenames", langFilenameProblems(srcFiles, expectedLocales));

        Set<String> mergedSourceEn = new TreeSet<>();
        for (Map<String, String> en : srcEn.values()) {
            mergedSourceEn.addAll(en.keySet());
        }
        for (Map.Entry<String, Map<String, String>> e : srcRu.entrySet()) {
            collectProblems(problems, "source " + e.getKey() + " ru_ru",
                    russianCoverageProblems(e.getKey(), srcEn.get(e.getKey()), e.getValue(),
                            defaultRussianMissingCeiling(e.getKey())));
        }

        // 2. Vanilla en_us from test classpath + literal scan over src/main/java
        String vanillaEnText = readStreamUtf8(
                LangPackCheck.class.getResourceAsStream("/assets/minecraft/lang/en_us.lang"));
        Set<String> catalogue = new TreeSet<>(mergedSourceEn);
        catalogue.addAll(parseLangMap(vanillaEnText).keySet());

        Map<String, String> javaSources = new TreeMap<>();
        collectJavaSources(new File(repoRoot, "src/main/java").toPath(), javaSources);
        Map<String, String> exemptions = new LinkedHashMap<>();
        exemptions.put("tooltip.stellurgy.none", GUARDED_TOOLTIP_NONE_REASON);
        collectProblems(problems, "java literals",
                literalKeyProblems(javaSources, catalogue, exemptions));

        // 3. Derived AFFS display keys in source and (below) in jar
        Map<String, String> affsJava = new TreeMap<>();
        Path affsJavaRoot = new File(repoRoot, "src/main/java/dev/stannismod/stellurgy/affs").toPath();
        if (Files.isDirectory(affsJavaRoot)) {
            try (java.util.stream.Stream<Path> stream = Files.walk(affsJavaRoot)) {
                for (Path p : (Iterable<Path>) stream::iterator) {
                    if (Files.isRegularFile(p) && p.toString().endsWith(".java")) {
                        String name = p.getFileName().toString();
                        affsJava.put(name.substring(0, name.length() - ".java".length()), readUtf8(p));
                    }
                }
            }
        }
        Set<String> derivedAffsKeys = affsDerivedDisplayKeys(affsJava);
        if (derivedAffsKeys.isEmpty()) {
            problems.add("derived AFFS display key extraction produced zero keys");
        }
        collectProblems(problems, "source affs en_us derived",
                missingDerivedKeyProblems(derivedAffsKeys, srcEn.get("affs") == null
                        ? Collections.<String>emptySet() : srcEn.get("affs").keySet(), "source affs en_us"));
        collectProblems(problems, "source affs ru_ru derived",
                missingDerivedKeyProblems(derivedAffsKeys, srcRu.get("affs") == null
                        ? Collections.<String>emptySet() : srcRu.get("affs").keySet(), "source affs ru_ru"));

        // 4. Processed resource output (build/resources/main) — fresh because checkLangKeys dependsOn jar
        Path processedRes = new File(repoRoot, "build/resources/main").toPath();
        Path procPackMcmeta = processedRes.resolve("pack.mcmeta");
        if (!Files.isRegularFile(procPackMcmeta)) {
            problems.add("processed build/resources/main/pack.mcmeta does not exist");
        } else {
            collectProblems(problems, "processed pack.mcmeta",
                    packMetadataProblems(readUtf8(procPackMcmeta)));
        }
        Map<String, List<String>> procFiles = new TreeMap<>();
        Map<String, Map<String, String>> procEn = new TreeMap<>();
        Map<String, Map<String, String>> procRu = new TreeMap<>();
        collectSourceLangFiles(processedRes.resolve("assets"), procFiles, procEn, procRu);
        collectProblems(problems, "processed lang filenames",
                langFilenameProblems(procFiles, expectedLocales));

        // 5. Built jar zip entries and real Locale load through FMLFileResourcePack
        Set<String> jarMergedEn = new TreeSet<>();
        try (ZipFile zip = new ZipFile(jarFile)) {
            java.util.zip.ZipEntry packEntry = zip.getEntry("pack.mcmeta");
            if (packEntry == null) {
                problems.add("built jar has no root pack.mcmeta entry: " + jarFile);
            } else {
                collectProblems(problems, "jar pack.mcmeta",
                        packMetadataProblems(readStreamUtf8(zip.getInputStream(packEntry))));
            }

            Map<String, List<String>> jarFiles = new TreeMap<>();
            Map<String, Map<String, String>> jarEn = new TreeMap<>();
            Map<String, Map<String, String>> jarRu = new TreeMap<>();
            java.util.Enumeration<? extends java.util.zip.ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                String name = entries.nextElement().getName();
                if (name.startsWith("assets/") && name.endsWith(".lang") && !name.endsWith("/")) {
                    String[] parts = name.split("/");
                    if (parts.length == 4 && "lang".equals(parts[2])) {
                        String domain = parts[1];
                        String fileName = parts[3];
                        List<String> list = jarFiles.get(domain);
                        if (list == null) {
                            list = new ArrayList<>();
                            jarFiles.put(domain, list);
                        }
                        list.add(fileName);
                        Map<String, String> parsed = parseLangMap(readStreamUtf8(zip.getInputStream(
                                zip.getEntry(name))));
                        if ("en_us.lang".equals(fileName)) {
                            jarEn.put(domain, parsed);
                        } else if ("ru_ru.lang".equals(fileName)) {
                            jarRu.put(domain, parsed);
                        }
                    }
                }
            }
            collectProblems(problems, "jar lang filenames", langFilenameProblems(jarFiles, expectedLocales));
            for (Map<String, String> en : jarEn.values()) {
                jarMergedEn.addAll(en.keySet());
            }
            if (!jarMergedEn.equals(mergedSourceEn)) {
                Set<String> onlyInSource = new TreeSet<>(mergedSourceEn);
                onlyInSource.removeAll(jarMergedEn);
                Set<String> onlyInJar = new TreeSet<>(jarMergedEn);
                onlyInJar.removeAll(mergedSourceEn);
                problems.add("built jar en_us key set differs from source en_us: missing in jar "
                        + onlyInSource + ", extra in jar " + onlyInJar);
            }
            for (Map.Entry<String, Map<String, String>> e : jarRu.entrySet()) {
                collectProblems(problems, "jar " + e.getKey() + " ru_ru",
                        russianCoverageProblems(e.getKey(), jarEn.get(e.getKey()), e.getValue(),
                                defaultRussianMissingCeiling(e.getKey())));
            }
            collectProblems(problems, "jar affs en_us derived",
                    missingDerivedKeyProblems(derivedAffsKeys, jarEn.get("affs") == null
                            ? Collections.<String>emptySet() : jarEn.get("affs").keySet(), "jar affs en_us"));
            collectProblems(problems, "jar affs ru_ru derived",
                    missingDerivedKeyProblems(derivedAffsKeys, jarRu.get("affs") == null
                            ? Collections.<String>emptySet() : jarRu.get("affs").keySet(), "jar affs ru_ru"));
        }

        LocaleSmokeResult smoke = smokeLocaleOverJar(jarFile);
        problems.addAll(smoke.problems);

        if (!problems.isEmpty()) {
            System.err.println("checkLangKeys FAILED with " + problems.size() + " problem(s):");
            for (String p : problems) {
                System.err.println("  " + p);
            }
            System.exit(1);
            return;
        }

        System.out.println("checkLangKeys: every literal key in " + javaSources.size() + " source files resolves");
        System.out.println("checkLangKeys: pack_format=3 pack.mcmeta, lowercase locale filenames across "
                + expectedLocales.size() + " documented domains (source, processed and jar), affs ru_ru 0 missing ("
                + derivedAffsKeys.size() + " derived affs keys in en_us and ru_ru), legacy ru ceilings stellurgy<="
                + defaultRussianMissingCeiling("stellurgy") + " libvulpes<="
                + defaultRussianMissingCeiling("libvulpes")
                + ", real Locale over built jar resolves all affs and stellurgy chat keys and LegacyV2Adapter negative control loses affs");
    }

    private static final class LocaleSmokeResult {
        final List<String> problems = new ArrayList<>();
    }

    /** Real Forge pack + vanilla Locale over the built jar, unwrapped (pack_format 3 path). */
    private static LocaleSmokeResult smokeLocaleOverJar(File jarFile) {
        LocaleSmokeResult out = new LocaleSmokeResult();
        MetadataSerializer ms = new MetadataSerializer();
        ms.registerMetadataSectionType(new PackMetadataSectionSerializer(), PackMetadataSection.class);
        ms.registerMetadataSectionType(new LanguageMetadataSectionSerializer(), LanguageMetadataSection.class);

        FMLFileResourcePack fmlPack = new FMLFileResourcePack(new JarModContainer(jarFile));
        try {
            PackMetadataSection meta = (PackMetadataSection) fmlPack.getPackMetadata(ms, "pack");
            if (meta == null || meta.getPackFormat() != EXPECTED_PACK_FORMAT) {
                out.problems.add("jar FMLFileResourcePack pack metadata format is "
                        + (meta == null ? "null" : meta.getPackFormat()) + ", expected "
                        + EXPECTED_PACK_FORMAT);
            }

            SimpleReloadableResourceManager rm = new SimpleReloadableResourceManager(ms);
            rm.reloadResources(Collections.<IResourcePack>singletonList(fmlPack));
            for (String domain : Arrays.asList("stellurgy", "libvulpes", "affs", "valkyrienskies")) {
                if (!rm.getResourceDomains().contains(domain)) {
                    out.problems.add("SimpleReloadableResourceManager over jar lacks domain " + domain
                            + ": has " + rm.getResourceDomains());
                }
            }

            Locale enLocale = new Locale();
            enLocale.loadLocaleDataFiles(rm, Collections.singletonList("en_us"));
            Locale ruLocale = new Locale();
            ruLocale.loadLocaleDataFiles(rm, Arrays.asList("en_us", "ru_ru"));

            String[] requiredEnKeys = {
                    "itemGroup.tabAffs", "tile.field_generator.name", "tile.shield_accumulator.name",
                    "tile.containment_unit.tier0.name", "item.code_device.name", "item.laser_gun.name"
            };
            for (String key : requiredEnKeys) {
                checkLocaleResolves(enLocale, key, "jar en_us", out.problems);
            }
            if (!"Stellurgy Shields".equals(enLocale.formatMessage("itemGroup.tabAffs", new Object[0]))) {
                out.problems.add("jar en_us itemGroup.tabAffs resolved to ["
                        + enLocale.formatMessage("itemGroup.tabAffs", new Object[0])
                        + "], expected [Stellurgy Shields]");
            }

            String[] requiredRuKeys = {
                    "itemGroup.tabAffs", "tile.shield_accumulator.name", "tile.containment_unit.name",
                    "tile.containment_unit.tier0.name", "gui.affs.containment_warning",
                    "chat.affs.containment_lost", "msg.shipentry.arrived", "msg.shipdescent.arrived"
            };
            for (String key : requiredRuKeys) {
                checkLocaleResolves(ruLocale, key, "jar en_us+ru_ru", out.problems);
            }
            if (ruLocale.hasKey("itemGroup.tabAffs")
                    && !"Щиты Stellurgy".equals(ruLocale.formatMessage("itemGroup.tabAffs", new Object[0]))) {
                out.problems.add("jar ru_ru itemGroup.tabAffs did not resolve to its Russian label: ["
                        + ruLocale.formatMessage("itemGroup.tabAffs", new Object[0]) + "]");
            }

            // Negative control: the exact LegacyV2Adapter wrapper Forge uses at pack_format 2 must
            // still break lowercase affs loading, proving this smoke distinguishes the two states.
            IResourcePack legacyWrapped = new LegacyV2Adapter(fmlPack);
            SimpleReloadableResourceManager legacyRm = new SimpleReloadableResourceManager(ms);
            legacyRm.reloadResources(Collections.singletonList(legacyWrapped));
            Locale legacyLocale = new Locale();
            legacyLocale.loadLocaleDataFiles(legacyRm, Collections.singletonList("en_us"));
            if (legacyLocale.hasKey("itemGroup.tabAffs")
                    || legacyLocale.hasKey("tile.field_generator.name")) {
                out.problems.add("LegacyV2Adapter negative control unexpectedly loaded affs keys over jar");
            }
        } catch (Exception e) {
            out.problems.add("jar Locale smoke threw " + e.getClass().getSimpleName() + ": " + e.getMessage());
        } finally {
            try {
                fmlPack.close();
            } catch (IOException ignored) {
                // best-effort close of jar handle after smoke
            }
        }
        return out;
    }

    private static void checkLocaleResolves(Locale locale, String key, String label, List<String> problems) {
        if (!locale.hasKey(key)) {
            problems.add(label + " Locale lacks key " + key);
            return;
        }
        String value = locale.formatMessage(key, new Object[0]);
        if (key.equals(value) || value.startsWith("Format error:")) {
            problems.add(label + " Locale failed to render key " + key + ": [" + value + "]");
        }
    }
}
