package dev.stannismod.stellurgy.test.contract;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure static judge for INV-BLK-09: blocks whose blockstate-referenced world geometry is not a full
 * 0..16 solid cube must not carry full-cube {@code Block} flags ({@code isOpaqueCube=true},
 * {@code isFullCube=true}, {@code lightOpacity != 0} or effective neighbour face culling).
 *
 * <p>Nothing here boots Minecraft, loads mod classes or touches mod singletons. Model JSON and
 * blockstate JSON are read as strict single-object JSON; Java flags are resolved by walking each
 * class's {@code extends} chain from indexed Java source text up to (not including) vanilla {@code Block},
 * applying {@code Block}'s own constructor virtual-dispatch rule for {@code lightOpacity}
 * ({@code fullBlock = getDefaultState().isOpaqueCube(); lightOpacity = fullBlock ? 255 : 0}) and
 * constructor {@code setLightOpacity(int)} overrides. Any unmapped blockstate, broken {@code extends}
 * chain to {@code Block}, non-constant flag expression, unresolvable model reference, or anonymous
 * subclass body at a non-cube instantiation site fails closed as a problem entry.</p>
 *
 * <p>Blind spots (also stated in the subsystem doc): geometry comes from blockstate model references
 * only, never TESR / renderer-drawn {@code .obj} geometry or draw matrices; flags are resolved statically
 * from single-return source methods rather than evaluated per blockstate value (state-dependent flag
 * methods are refused on non-cube-bearing blocks); {@code getRenderLayer} and collision bounding boxes
 * are outside this judge.</p>
 */
public final class BlockFlagCheck {

    private static final Pattern CLASS_RE = Pattern.compile(
            "\\bclass\\s+([A-Za-z_]\\w*)(?:\\s*<[^>{]*>)?(?:\\s+extends\\s+([A-Za-z_]\\w*)(?:\\s*<[^>{]*>)?)?");
    private static final Pattern METHOD_RE = Pattern.compile(
            "(?:^|\\n)[ \\t]*(?:@\\w+(?:\\([^)]*\\))?\\s*)*(?:public|protected|private)?\\s*"
                    + "(?:static\\s+|final\\s+|synchronized\\s+|abstract\\s+|native\\s+)*"
                    + "([A-Za-z_]\\w*(?:\\s*<[^;{}()]*>)?(?:\\s*\\[\\s*\\])*)\\s+([a-zA-Z_]\\w*)\\s*\\(([^;{}]*)\\)"
                    + "\\s*(?:throws\\s+[^{]+)?\\{");
    private static final Pattern RETURN_RE = Pattern.compile("\\breturn\\s+([^;]+);");
    private static final Pattern NEW_RE = Pattern.compile(
            "\\bnew\\s+((?:[A-Za-z_]\\w*\\.)*[A-Za-z_]\\w*)\\s*(?:<[^>(]*>)?\\s*\\(");
    private static final Pattern ASSIGN_RE = Pattern.compile(
            "(?<![<>!=])((?:[A-Za-z_]\\w*\\.)*[A-Za-z_]\\w*)\\s*=\\s*(?![=])");
    private static final Pattern FOR_IF_WHILE_TAIL_RE = Pattern.compile("\\b(for|if|while)\\s*\\([^()]*$");
    private static final Pattern SET_UNLOC_RE = Pattern.compile("\\bsetUnlocalizedName\\s*\\(\\s*\"([^\"]+)\"\\s*\\)");
    private static final Pattern SET_LIGHT_OPACITY_RE = Pattern.compile("\\bsetLightOpacity\\s*\\(\\s*([^);]+)\\)");
    private static final Pattern SET_REG_IN_CTOR_RE = Pattern.compile("\\bsetRegistryName\\s*\\(([^;]+)\\)");
    private static final Pattern DOT_SET_REG_RE = Pattern.compile("\\.setRegistryName\\s*\\(");
    private static final Pattern HOLDER_FIELD_RE = Pattern.compile("(?:StellurgyBlocks|LibVulpesBlocks)\\.(\\w+)");
    private static final Pattern HOLDER_BLOCK_FIELD_RE = Pattern.compile(
            "(?:StellurgyBlocks|LibVulpesBlocks)\\.(?!registerBlock\\b)(\\w+)");
    private static final Pattern BARE_BLOCK_FIELD_RE = Pattern.compile("\\b(block[A-Za-z_]\\w*)\\s*\\.setRegistryName");
    private static final Pattern TRAILING_IDENT_RE = Pattern.compile("([A-Za-z_]\\w*)$");
    private static final Pattern AFFS_BLOCK_INIT_RE = Pattern.compile(
            "\\b(BLOCK_[A-Z_]+)\\s*=\\s*new\\s+(\\w+)\\s*\\(([^;]+)\\)\\s*;");
    private static final Pattern SUPER_LIT_RE = Pattern.compile("\\bsuper\\s*\\(\\s*\"([^\"]+)\"");
    private static final Pattern ORE_BS_RE = Pattern.compile("^(ore|metal|coil)(\\d+)$");
    private static final Pattern INT_RE = Pattern.compile("\\d+");
    private static final Pattern PACKAGE_RE = Pattern.compile("\\bpackage\\s+([\\w.]+)\\s*;");
    private static final Pattern FIELD_NB_RE = Pattern.compile("\\buseNeighborBrightness\\s*=\\s*(true|false)\\s*;");

    private static final String BLOCK_SUPER = "Block";
    private static final int MIN_CORPUS_BLOCKSTATES = 150;
    private static final int MIN_CORPUS_MODELS = 150;
    private static final int MIN_VANILLA_BLOCK_SOURCES = 50;

    private BlockFlagCheck() {
    }

    // ------------------------------------------------------------------
    // Public entry points (pure where given maps)
    // ------------------------------------------------------------------

    /**
     * Runs INV-BLK-09 over the real repository working tree (working directory = project root, as in
     * {@code testUnit} and the project's Gradle JavaExec checks). Includes non-trivial corpus floor
     * guards so an empty or half-loaded corpus fails loudly instead of passing vacuously.
     */
    public static List<String> corpusProblems() {
        List<String> problems = new ArrayList<>();
        File rootDir = new File("").getAbsoluteFile();

        Map<String, String> blockstates = new TreeMap<>();
        Map<String, String> models = new TreeMap<>();
        Map<String, String> objs = new TreeMap<>();
        Map<String, String> javaSources = new TreeMap<>();

        String[][] resourceRoots = {
                {"src/main/resources", "src/main/resources"},
                {"valkyrienskies/src/main/resources", "valkyrienskies/src/main/resources"}
        };
        for (String[] rr : resourceRoots) {
            File assetsDir = new File(rootDir, rr[1] + File.separator + "assets");
            if (!assetsDir.isDirectory()) {
                problems.add("missing resources assets directory: " + assetsDir.getPath());
                continue;
            }
            File[] domains = assetsDir.listFiles();
            if (domains == null) {
                problems.add("unreadable resources assets directory: " + assetsDir.getPath());
                continue;
            }
            for (File domDir : domains) {
                if (!domDir.isDirectory()) {
                    continue;
                }
                String domain = domDir.getName().toLowerCase(Locale.ROOT);
                File bsDir = new File(domDir, "blockstates");
                if (bsDir.isDirectory()) {
                    File[] bsFiles = bsDir.listFiles();
                    if (bsFiles != null) {
                        for (File f : bsFiles) {
                            if (f.isFile() && f.getName().endsWith(".json")) {
                                String base = f.getName().substring(0, f.getName().length() - 5).toLowerCase(Locale.ROOT);
                                try {
                                    blockstates.put(domain + ":" + base, readUtf8(f.toPath()));
                                } catch (IOException e) {
                                    problems.add("unreadable blockstate " + f.getPath() + ": " + e);
                                }
                            }
                        }
                    }
                }
                File modelsDir = new File(domDir, "models");
                if (modelsDir.isDirectory()) {
                    collectModModels(modelsDir.toPath(), domain, models, objs, problems);
                }
            }
        }

        int vanillaJavaCount = 0;
        File vanillaBlockJavaDir = new File(rootDir, "build/rfg/minecraft-src/java/net/minecraft/block");
        File[] vanillaJavaFiles = vanillaBlockJavaDir.isDirectory() ? vanillaBlockJavaDir.listFiles() : null;
        if (vanillaJavaFiles == null) {
            problems.add("vanilla net/minecraft/block Java source directory is absent (needed to resolve vanilla block flag chains): "
                    + vanillaBlockJavaDir.getPath());
        } else {
            for (File f : vanillaJavaFiles) {
                if (f.isFile() && f.getName().endsWith(".java")) {
                    try {
                        javaSources.put("build/rfg/minecraft-src/java/net/minecraft/block/" + f.getName(), readUtf8(f.toPath()));
                        vanillaJavaCount++;
                    } catch (IOException e) {
                        problems.add("unreadable vanilla block source " + f.getPath() + ": " + e);
                    }
                }
            }
        }

        File[] modJavaRoots = {
                new File(rootDir, "src/main/java"),
                new File(rootDir, "src/pure/java"),
                new File(rootDir, "valkyrienskies/src/main/java")
        };
        for (File modRoot : modJavaRoots) {
            if (modRoot.isDirectory()) {
                collectJavaSources(modRoot, rootDir, javaSources, problems);
            }
        }

        loadVanillaReferenceModels(models, problems);

        if (blockstates.size() < MIN_CORPUS_BLOCKSTATES) {
            problems.add("corpus blockstate floor failed: expected at least " + MIN_CORPUS_BLOCKSTATES
                    + " blockstates, found " + blockstates.size());
        }
        if (models.size() < MIN_CORPUS_MODELS) {
            problems.add("corpus model JSON floor failed: expected at least " + MIN_CORPUS_MODELS
                    + " model JSONs (mod + vanilla reference), found " + models.size());
        }
        if (vanillaJavaCount < MIN_VANILLA_BLOCK_SOURCES) {
            problems.add("vanilla block Java source floor failed: expected at least " + MIN_VANILLA_BLOCK_SOURCES
                    + ", found " + vanillaJavaCount);
        }

        problems.addAll(corpusProblemsFrom(blockstates, models, objs, javaSources));
        Collections.sort(problems);
        return problems;
    }

    /**
     * Pure corpus judge over explicit maps (no file I/O). Used by {@link #corpusProblems()} and by
     * synthetic mini-corpora in unit tests. Deterministic: sorts keys and returns a sorted problem list.
     *
     * @param blockstateJsonByKey key {@code domain:filebase} (lowercased), value blockstate JSON text
     * @param modelJsonByKey      key {@code domain:path/after/models/without/.json}, value model JSON text
     * @param objTextByPathAfterModels key {@code domain:relative/path/under/models/} including {@code .obj}, value OBJ text
     * @param javaSourcesByPath   path-like key (e.g. {@code src/main/java/.../Stellurgy.java}) to Java source text;
     *                            must also carry vanilla {@code net/minecraft/block/*.java} sources for chains
     *                            that pass through vanilla block classes (absent vanilla classes fail closed)
     */
    public static List<String> corpusProblemsFrom(Map<String, String> blockstateJsonByKey,
                                                  Map<String, String> modelJsonByKey,
                                                  Map<String, String> objTextByPathAfterModels,
                                                  Map<String, String> javaSourcesByPath) {
        List<String> problems = new ArrayList<>();
        if (blockstateJsonByKey == null || blockstateJsonByKey.isEmpty()) {
            problems.add("blockstate map is empty: nothing was measured");
            return problems;
        }
        Map<String, String> bsMap = new TreeMap<>();
        if (blockstateJsonByKey != null) {
            for (Map.Entry<String, String> e : blockstateJsonByKey.entrySet()) {
                bsMap.put(e.getKey().toLowerCase(Locale.ROOT), e.getValue());
            }
        }
        Map<String, String> modelMap = new TreeMap<>();
        if (modelJsonByKey != null) {
            for (Map.Entry<String, String> e : modelJsonByKey.entrySet()) {
                modelMap.put(e.getKey().toLowerCase(Locale.ROOT), e.getValue());
            }
        }
        Map<String, String> objMap = new TreeMap<>();
        if (objTextByPathAfterModels != null) {
            for (Map.Entry<String, String> e : objTextByPathAfterModels.entrySet()) {
                objMap.put(e.getKey().toLowerCase(Locale.ROOT), e.getValue());
            }
        }
        Map<String, String> javaMap = new TreeMap<>();
        if (javaSourcesByPath != null) {
            javaMap.putAll(javaSourcesByPath);
        }

        Map<String, ClassInfo> classes = buildJavaIndex(javaMap);

        // Field initializers for holders StellurgyBlocks / LibVulpesBlocks
        Map<String, FieldInit> fieldByFull = new HashMap<>();
        Map<String, FieldInit> fieldByBareCandidate = new HashMap<>();
        Set<String> ambiguousBare = new HashSet<>();
        Map<String, String> stellurgyLikeFiles = new TreeMap<>();
        Map<String, String> libvulpesLikeFiles = new TreeMap<>();

        for (Map.Entry<String, String> e : javaMap.entrySet()) {
            String key = slash(e.getKey());
            if (!key.endsWith(".java")) {
                continue;
            }
            if (key.endsWith("Stellurgy.java") && key.contains("dev/stannismod/stellurgy/Stellurgy.java")) {
                stellurgyLikeFiles.put(key, e.getValue());
            } else if (key.endsWith("libvulpes/LibVulpes.java")) {
                libvulpesLikeFiles.put(key, e.getValue());
            }
        }

        List<String[]> holderFiles = new ArrayList<>();
        for (String k : stellurgyLikeFiles.keySet()) {
            holderFiles.add(new String[]{k, "stellurgy"});
        }
        for (String k : libvulpesLikeFiles.keySet()) {
            holderFiles.add(new String[]{k, "libvulpes"});
        }

        for (String[] hf : holderFiles) {
            String stripped = AssetBindingsCheck.stripJavaComments(hf[0].length() > 0 ? javaMap.get(hf[0]) : "");
            for (Assignment a : findAssignments(stripped)) {
                NewMatch nm = firstBlockNew(classes, a.rhs);
                if (nm != null) {
                    FieldInit fi = new FieldInit(nm.cls, a.lhs, a.rhs, hf[0], lineOf(stripped, a.start), nm.args,
                            firstUnloc(a.rhs));
                    putFieldInit(fieldByFull, fieldByBareCandidate, ambiguousBare, fi);
                }
            }
        }
        for (Map.Entry<String, String> e : javaMap.entrySet()) {
            String key = slash(e.getKey());
            if (key.endsWith("LibVulpesBlocks.java")) {
                String stripped = AssetBindingsCheck.stripJavaComments(e.getValue());
                for (Assignment a : findAssignments(stripped)) {
                    NewMatch nm = firstBlockNew(classes, a.rhs);
                    if (nm != null) {
                        FieldInit fi = new FieldInit(nm.cls, a.lhs, a.rhs, key, lineOf(stripped, a.start), nm.args, null);
                        putFieldInit(fieldByFull, fieldByBareCandidate, ambiguousBare, fi);
                    }
                }
            }
        }

        // Registry-name mapping from setRegistryName statements
        Map<String, RegInfo> regMap = new TreeMap<>();
        Set<String> mappingConflicts = new TreeSet<>();

        for (String[] hf : holderFiles) {
            String path = hf[0];
            String domain = hf[1];
            String stripped = AssetBindingsCheck.stripJavaComments(javaMap.get(path));
            for (Span st : splitCallStatements(stripped)) {
                String stmt = st.text;
                if (!stmt.contains("setRegistryName")) {
                    continue;
                }
                Matcher m = DOT_SET_REG_RE.matcher(stmt);
                while (m.find()) {
                    int openP = stmt.indexOf('(', m.start());
                    int closeP = openP >= 0 ? matchingDelim(stmt, openP, '(', ')') : -1;
                    if (closeP < 0) {
                        continue;
                    }
                    String argsTxt = stmt.substring(openP + 1, closeP);
                    String reg = parseRegArgs(argsTxt, domain, null);
                    if (reg == null && argsTxt.contains("getUnlocalizedName")) {
                        String fname = null;
                        Matcher hm = HOLDER_BLOCK_FIELD_RE.matcher(stmt);
                        if (hm.find()) {
                            fname = hm.group(1);
                        } else {
                            Matcher bm = BARE_BLOCK_FIELD_RE.matcher(stmt);
                            if (bm.find()) {
                                fname = bm.group(1);
                            }
                        }
                        if (fname != null) {
                            FieldInit fi = fieldByBareCandidate.get(fname);
                            if (ambiguousBare.contains(fname)) {
                                fi = null;
                            }
                            if (fi != null) {
                                String unloc = fi.unloc;
                                if (unloc == null) {
                                    List<String[]> ctorUnlocs = ctorUnlocs(classes, fi.cls);
                                    if (!ctorUnlocs.isEmpty()) {
                                        unloc = ctorUnlocs.get(ctorUnlocs.size() - 1)[1];
                                    }
                                }
                                if (unloc != null) {
                                    String rp = unloc.contains(":") ? unloc.substring(unloc.lastIndexOf(':') + 1) : unloc;
                                    reg = domain.toLowerCase(Locale.ROOT) + ":" + rp.toLowerCase(Locale.ROOT);
                                }
                            }
                        }
                    }
                    if (reg == null) {
                        continue;
                    }
                    String chosenCls = null;
                    String chosenCargs = null;
                    boolean anonBody = false;
                    String viaField = null;

                    String preRecv = stmt.substring(Math.max(0, m.start() - 300), m.start());
                    Matcher fm = HOLDER_FIELD_RE.matcher(preRecv);
                    String lastHolderField = null;
                    while (fm.find()) {
                        lastHolderField = fm.group(1);
                    }
                    if (lastHolderField != null) {
                        FieldInit fi = lookupField(fieldByFull, fieldByBareCandidate, ambiguousBare,
                                holderOf(preRecv, lastHolderField) + "." + lastHolderField, lastHolderField);
                        if (fi != null) {
                            chosenCls = fi.cls;
                            chosenCargs = fi.ctorArgs;
                            anonBody = hasAnonymousBodyAfterNew(fi.rhs, fi.cls);
                            viaField = lastHolderField;
                        }
                    }
                    if (chosenCls == null) {
                        String pre = stmt.substring(Math.max(0, m.start() - 80), m.start()).trim();
                        Matcher tm = TRAILING_IDENT_RE.matcher(pre);
                        if (tm.find()) {
                            String tok = tm.group(1);
                            FieldInit fi = lookupField(fieldByFull, fieldByBareCandidate, ambiguousBare, null, tok);
                            if (fi != null) {
                                chosenCls = fi.cls;
                                chosenCargs = fi.ctorArgs;
                                anonBody = hasAnonymousBodyAfterNew(fi.rhs, fi.cls);
                                viaField = tok;
                            }
                        }
                    }
                    if (chosenCls == null) {
                        NewMatch nm = firstBlockNew(classes, stmt);
                        if (nm != null) {
                            chosenCls = nm.cls;
                            chosenCargs = nm.args;
                            int afterNewClose = nm.closeParenIdx;
                            int q = afterNewClose + 1;
                            while (q < stmt.length() && Character.isWhitespace(stmt.charAt(q))) {
                                q++;
                            }
                            anonBody = q < stmt.length() && stmt.charAt(q) == '{';
                        }
                    }
                    if (chosenCls != null) {
                        int lineNo = lineOf(stripped, st.start + m.start());
                        String shortName = new File(path).getName();
                        String via = shortName + ":" + lineNo + (viaField != null ? " field " + viaField : " inline new");
                        putReg(regMap, mappingConflicts, reg, new RegInfo(chosenCls, via, chosenCargs, anonBody));
                    }
                }
            }
        }

        // MaterialRegistry BlockOre oreN/metalN/coilN blockstates
        for (String key : bsMap.keySet()) {
            int colon = key.indexOf(':');
            String domain = colon >= 0 ? key.substring(0, colon) : "minecraft";
            String base = colon >= 0 ? key.substring(colon + 1) : key;
            if (ORE_BS_RE.matcher(base).matches()) {
                putReg(regMap, mappingConflicts, key, new RegInfo("BlockOre",
                        "MaterialRegistry BlockOre blockstate " + domain + ":" + base, "", false));
            }
        }

        // AFFS BLOCK_* fields whose constructors call setRegistryName
        for (Map.Entry<String, String> e : javaMap.entrySet()) {
            String path = slash(e.getKey());
            if (path.endsWith("affs/AdvancedForceFieldSystem.java")) {
                String stripped = AssetBindingsCheck.stripJavaComments(e.getValue());
                Matcher m = AFFS_BLOCK_INIT_RE.matcher(stripped);
                while (m.find()) {
                    String cls = m.group(2);
                    String args = m.group(3);
                    ClassInfo ci = classes.get(cls);
                    if (ci == null) {
                        continue;
                    }
                    List<String> pnames = new ArrayList<>();
                    if (!ci.ctors.isEmpty()) {
                        for (String p : splitTopLevel(ci.ctors.get(0).params, ',')) {
                            String[] parts = p.trim().split("\\s+");
                            pnames.add(parts[parts.length - 1]);
                        }
                    }
                    List<String> argParts = splitTopLevel(args, ',');
                    Map<String, String> pvars = new HashMap<>();
                    for (int i = 0; i < Math.min(pnames.size(), argParts.size()); i++) {
                        String v = argParts.get(i).trim();
                        if (v.length() >= 2 && v.startsWith("\"") && v.endsWith("\"")) {
                            v = v.substring(1, v.length() - 1);
                        }
                        pvars.put(pnames.get(i), v);
                    }
                    String resolvedReg = null;
                    for (CtorInfo ct : ci.ctors) {
                        Matcher rm = SET_REG_IN_CTOR_RE.matcher(ct.body);
                        while (rm.find()) {
                            List<String> parts = splitTopLevel(rm.group(1), ',');
                            if (!parts.isEmpty()) {
                                String d = parts.size() == 2 ? evalStrExpr(parts.get(0), "affs", pvars) : "affs";
                                String p = evalStrExpr(parts.get(parts.size() - 1), "affs", pvars);
                                if (p != null) {
                                    resolvedReg = (d == null ? "affs" : d).toLowerCase(Locale.ROOT) + ":"
                                            + p.toLowerCase(Locale.ROOT);
                                }
                            }
                        }
                    }
                    if (resolvedReg == null && !argParts.isEmpty()) {
                        String p0 = argParts.get(0).trim().replace("\"", "").toLowerCase(Locale.ROOT);
                        resolvedReg = "affs:" + p0;
                    }
                    if (resolvedReg != null) {
                        putReg(regMap, mappingConflicts, resolvedReg, new RegInfo(cls,
                                "AFFS initContent " + path + ":" + lineOf(stripped, m.start()) + " " + m.group(1),
                                args, false));
                    }
                }
            }
        }

        // Vendored VS BaseBlock subclasses with literal super("<name>", ...) registry names
        for (String clsName : new TreeSet<>(classes.keySet())) {
            ClassInfo ci = classes.get(clsName);
            if (ci == null || ci.pkg == null || !ci.pkg.startsWith("org.valkyrienskies")) {
                continue;
            }
            if (!extendsThrough(classes, clsName, "BaseBlock")) {
                continue;
            }
            for (CtorInfo ct : ci.ctors) {
                Matcher sm = SUPER_LIT_RE.matcher(ct.body);
                if (sm.find()) {
                    String reg = "valkyrienskies:" + sm.group(1).toLowerCase(Locale.ROOT);
                    putReg(regMap, mappingConflicts, reg, new RegInfo(clsName,
                            "VS BaseBlock ctor " + new File(ci.path).getName() + " " + clsName, "", false));
                    break;
                }
            }
        }

        problems.addAll(mappingConflicts);

        // Per-run local caches (never static): model parse cache and resolved model/OBJ full-cube verdicts
        Map<String, JsonObject> modelCache = new HashMap<>();
        Map<String, Boolean> modelFullCache = new HashMap<>();
        Map<String, String> modelGeomDesc = new HashMap<>();
        Map<String, Boolean> objFullCache = new HashMap<>();
        Map<String, String> objByBasename = new HashMap<>();
        Map<String, List<String>> objBasenameLists = new HashMap<>();
        for (String k : objMap.keySet()) {
            int colon = k.indexOf(':');
            String dom = colon >= 0 ? k.substring(0, colon) : "minecraft";
            String rel = colon >= 0 ? k.substring(colon + 1) : k;
            int slash = rel.lastIndexOf('/');
            String fileName = slash >= 0 ? rel.substring(slash + 1) : rel;
            String bkey = dom + ":*" + fileName;
            List<String> list = objBasenameLists.get(bkey);
            if (list == null) {
                list = new ArrayList<>();
                objBasenameLists.put(bkey, list);
            }
            list.add(k);
        }
        for (Map.Entry<String, List<String>> e : objBasenameLists.entrySet()) {
            if (e.getValue().size() == 1) {
                objByBasename.put(e.getKey(), e.getValue().get(0));
            }
        }

        for (Map.Entry<String, String> bsEntry : bsMap.entrySet()) {
            String key = bsEntry.getKey();
            String domain = key.contains(":") ? key.substring(0, key.indexOf(':')) : "minecraft";
            String bsJson = bsEntry.getValue();
            String syntax = AssetBindingsCheck.singleObjectProblem(bsJson);
            if (syntax != null) {
                problems.add(key + ": blockstate JSON invalid: " + syntax);
                continue;
            }
            JsonObject bsObj = new JsonParser().parse(bsJson).getAsJsonObject();
            List<String> refs = collectWorldModelRefs(bsObj);

            boolean hasFluidBuiltin = false;
            int geomCount = 0;
            boolean anyNonCube = false;
            boolean anyUnresolved = false;
            List<String> nonCubeLabels = new ArrayList<>();

            for (String ref : refs) {
                if ("forge:fluid".equalsIgnoreCase(ref.trim())) {
                    hasFluidBuiltin = true;
                    continue;
                }
                if (ref.toLowerCase(Locale.ROOT).endsWith(".obj")) {
                    String objKey = findObjKey(ref, objMap, objByBasename);
                    if (objKey == null) {
                        problems.add(key + ": referenced .obj model missing from packaged models tree: " + ref);
                        anyUnresolved = true;
                        continue;
                    }
                    final String ok = objKey;
                    Boolean full = objFullCache.get(ok);
                    if (full == null) {
                        full = objFormsFullCube(objMap.get(ok));
                        objFullCache.put(ok, full);
                    }
                    geomCount++;
                    if (!full) {
                        anyNonCube = true;
                        nonCubeLabels.add("obj " + ok);
                    }
                } else {
                    String mkey = normalizeBlockstateModelKey(ref);
                    ElementsResult resolved = resolveElements(modelMap, modelCache, mkey, new HashSet<String>());
                    if (resolved.fluid) {
                        hasFluidBuiltin = true;
                        continue;
                    }
                    if (resolved.elements == null) {
                        problems.add(key + ": world model " + mkey + " has no elements geometry: " + resolved.error);
                        anyUnresolved = true;
                        continue;
                    }
                    Boolean full = modelFullCache.get(mkey);
                    if (full == null) {
                        full = elementsArrayFormsFullCube(resolved.elements);
                        modelFullCache.put(mkey, full);
                    }
                    geomCount++;
                    if (!full) {
                        anyNonCube = true;
                        nonCubeLabels.add(mkey);
                    }
                }
            }

            if (hasFluidBuiltin && geomCount == 0 && !anyUnresolved) {
                Set<String> fluidClasses = new TreeSet<>();
                for (FieldInit fi : new HashSet<>(fieldByFull.values())) {
                    if (extendsThrough(classes, fi.cls, "BlockFluidBase")) {
                        fluidClasses.add(fi.cls);
                    }
                }
                if (fluidClasses.isEmpty()) {
                    problems.add(key + ": forge:fluid blockstate found no BlockFluidBase subclasses in field assignments");
                }
                for (String fc : fluidClasses) {
                    String chainErr = chainProblem(classes, fc);
                    if (chainErr != null) {
                        problems.add(key + ": fluid class " + fc + " chain problem: " + chainErr);
                        continue;
                    }
                    String opq = resolveFlag(classes, fc, "isOpaqueCube", 1, "true");
                    if (!"false".equals(opq)) {
                        problems.add(key + ": forge:fluid block class " + fc + " resolves isOpaqueCube=" + opq
                                + " (expected false)");
                    }
                }
                continue;
            }

            if (geomCount == 0) {
                if (!anyUnresolved) {
                    problems.add(key + ": blockstate resolves no elements/.obj world model geometry and is not forge:fluid");
                }
                continue;
            }

            RegInfo ri = regMap.get(key);
            if (ri == null) {
                problems.add(key + ": blockstate registry name is not mapped to a Block class in Java sources");
                continue;
            }
            String chainErr = chainProblem(classes, ri.cls);
            if (chainErr != null) {
                problems.add(key + ": mapped class " + ri.cls + " (" + ri.via + ") has broken chain to Block: " + chainErr);
                continue;
            }

            if (anyNonCube) {
                if (ri.anonBody) {
                    problems.add(key + ": non-cube-bearing block (" + ri.via + ") uses an anonymous subclass body at new "
                            + ri.cls + " which static flag resolution does not parse");
                }
                String label = key + " (cls " + ri.cls + ", " + ri.via + ", non-cube models " + nonCubeLabels + ")";
                problems.addAll(flagProblemsWithClasses(label, classes, ri.cls, false));
            }
        }

        Collections.sort(problems);
        return problems;
    }

    /**
     * Pure geometry predicate for an {@code elements} model resolved through {@code modelJsonByKey}
     * (canonical keys {@code domain:path}). Returns true iff outer rotated bounds, all 64 subcell
     * sample centres and all 6 outer face grids are full cube per INV-BLK-09. Throws
     * {@link IllegalArgumentException} if the model or its parent chain cannot supply {@code elements}
     * (missing JSON, cycle, non-standard loader, or no elements).
     */
    public static boolean elementsFormFullCube(Map<String, String> modelJsonByKey, String modelKey) {
        if (modelJsonByKey == null) {
            throw new IllegalArgumentException("modelJsonByKey is null");
        }
        String normalized = normalizeCanonicalModelKey(modelKey);
        Map<String, String> normMap = new HashMap<>();
        for (Map.Entry<String, String> e : modelJsonByKey.entrySet()) {
            normMap.put(e.getKey().toLowerCase(Locale.ROOT), e.getValue());
        }
        ElementsResult res = resolveElements(normMap, new HashMap<String, JsonObject>(), normalized, new HashSet<String>());
        if (res.elements == null) {
            throw new IllegalArgumentException("model " + normalized + " has no elements: " + res.error);
        }
        return elementsArrayFormsFullCube(res.elements);
    }

    /** Pure geometry predicate for a Wavefront {@code .obj} model's text (INV-BLK-09 criterion). */
    public static boolean objFormsFullCube(String objText) {
        ObjGeom g = parseObjGeometry(objText);
        return g.fullCube;
    }

    /**
     * Pure flag-law check for one resolved class name against Java source texts. When
     * {@code fullCubeGeometry} is true, returns an empty list (full-cube blocks may be opaque and light
     * blocking). When false, requires {@code isOpaqueCube=false}, {@code isFullCube=false},
     * {@code lightOpacity=0} and effective {@code doesSideBlockRendering=false} along a complete chain
     * to {@code Block}.
     */
    public static List<String> flagProblems(String label, Map<String, String> javaSourcesByPath,
                                            String className, boolean fullCubeGeometry) {
        if (fullCubeGeometry) {
            return Collections.emptyList();
        }
        Map<String, String> javaMap = javaSourcesByPath == null
                ? Collections.<String, String>emptyMap() : javaSourcesByPath;
        Map<String, ClassInfo> classes = buildJavaIndex(javaMap);
        return flagProblemsWithClasses(label, classes, className, false);
    }

    // ------------------------------------------------------------------
    // Flag resolution along the Java extends chain
    // ------------------------------------------------------------------

    private static List<String> flagProblemsWithClasses(String label, Map<String, ClassInfo> classes,
                                                        String className, boolean fullCubeGeometry) {
        if (fullCubeGeometry) {
            return Collections.emptyList();
        }
        String chainErr = chainProblem(classes, className);
        if (chainErr != null) {
            return Collections.singletonList(label + ": " + chainErr);
        }
        String opq = resolveFlag(classes, className, "isOpaqueCube", 1, "true");
        String full = resolveFlag(classes, className, "isFullCube", 1, "true");
        String dsbr = resolveFlag(classes, className, "doesSideBlockRendering", 4, opq);
        Integer lo = resolveLightOpacity(classes, className, opq);

        List<String> out = new ArrayList<>();
        if (!"false".equals(opq)) {
            out.add(label + ": isOpaqueCube resolves to " + opq + " (expected false)");
        }
        if (!"false".equals(full)) {
            out.add(label + ": isFullCube resolves to " + full + " (expected false)");
        }
        if (lo == null || lo.intValue() != 0) {
            out.add(label + ": lightOpacity resolves to " + (lo == null ? "unknown" : String.valueOf(lo))
                    + " (expected 0)");
        }
        if (!"false".equals(dsbr)) {
            out.add(label + ": doesSideBlockRendering resolves to " + dsbr + " (expected false)");
        }
        return out;
    }

    private static String resolveFlag(Map<String, ClassInfo> classes, String cls, String mname, int paramCount,
                                      String defaultWhenAbsent) {
        MethodMatch mm = resolveMethod(classes, cls, mname, paramCount);
        if (mm == null) {
            return defaultWhenAbsent;
        }
        String ret = methodReturns(mm.method);
        return ret == null ? "<no-return>" : ret;
    }

    private static Integer resolveLightOpacity(Map<String, ClassInfo> classes, String cls, String opq) {
        Integer lo;
        if ("false".equals(opq)) {
            lo = Integer.valueOf(0);
        } else if ("true".equals(opq)) {
            lo = Integer.valueOf(255);
        } else {
            lo = null;
        }
        for (String c : chainFromBlock(classes, cls)) {
            ClassInfo ci = classes.get(c);
            if (ci == null || ci.ctors.isEmpty()) {
                continue;
            }
            boolean anyCtorSets = false;
            boolean allCtorsSameSingleArg = true;
            String singleArg = null;
            for (CtorInfo ct : ci.ctors) {
                Set<String> argsInCtor = new TreeSet<>();
                Matcher m = SET_LIGHT_OPACITY_RE.matcher(ct.body);
                while (m.find()) {
                    argsInCtor.add(m.group(1).replaceAll("\\s+", ""));
                }
                if (argsInCtor.isEmpty()) {
                    allCtorsSameSingleArg = false;
                } else {
                    anyCtorSets = true;
                    if (argsInCtor.size() != 1) {
                        allCtorsSameSingleArg = false;
                    } else {
                        String only = argsInCtor.iterator().next();
                        if (singleArg == null) {
                            singleArg = only;
                        } else if (!singleArg.equals(only)) {
                            allCtorsSameSingleArg = false;
                        }
                    }
                }
            }
            if (!anyCtorSets) {
                // No constructor of this class sets light opacity: keep the value inherited from above.
                continue;
            }
            if (!allCtorsSameSingleArg || singleArg == null) {
                lo = null;
            } else if (INT_RE.matcher(singleArg).matches()) {
                try {
                    lo = Integer.valueOf(Integer.parseInt(singleArg));
                } catch (NumberFormatException e) {
                    lo = null;
                }
            } else {
                lo = null;
            }
        }
        return lo;
    }

    private static String chainProblem(Map<String, ClassInfo> classes, String cls) {
        if (cls == null || cls.isEmpty()) {
            return "null/empty class name cannot be resolved to Block";
        }
        Set<String> seen = new HashSet<>();
        String cur = cls;
        while (cur != null && !BLOCK_SUPER.equals(cur)) {
            if (!seen.add(cur)) {
                return "cyclic extends chain at " + cur + " (starting from " + cls + ")";
            }
            ClassInfo info = classes.get(cur);
            if (info == null) {
                return "class " + cur + " in extends chain of " + cls + " is missing from indexed Java sources";
            }
            cur = info.superName;
        }
        if (cur == null) {
            return "extends chain of " + cls + " never reaches Block";
        }
        return null;
    }

    private static MethodMatch resolveMethod(Map<String, ClassInfo> classes, String cls, String mname, int paramCount) {
        String cur = cls;
        Set<String> seen = new HashSet<>();
        while (cur != null && !BLOCK_SUPER.equals(cur) && seen.add(cur)) {
            ClassInfo info = classes.get(cur);
            if (info == null) {
                return null;
            }
            for (MethodInfo mi : info.methods) {
                if (mi.name.equals(mname) && splitTopLevel(mi.params, ',').size() == paramCount) {
                    return new MethodMatch(mi, info);
                }
            }
            cur = info.superName;
        }
        return null;
    }

    private static String methodReturns(MethodInfo m) {
        if (m == null) {
            return null;
        }
        Set<String> rets = new TreeSet<>();
        Matcher rm = RETURN_RE.matcher(m.body);
        while (rm.find()) {
            rets.add(rm.group(1).replaceAll("\\s+", " ").trim());
        }
        if (rets.isEmpty()) {
            return null;
        }
        if (rets.size() == 1) {
            return rets.iterator().next();
        }
        return "MULTI:" + join("|", rets);
    }

    private static List<String> chainFromBlock(Map<String, ClassInfo> classes, String cls) {
        List<String> chain = new ArrayList<>();
        String cur = cls;
        Set<String> seen = new HashSet<>();
        while (cur != null && !BLOCK_SUPER.equals(cur) && seen.add(cur)) {
            chain.add(cur);
            ClassInfo info = classes.get(cur);
            if (info == null) {
                break;
            }
            cur = info.superName;
        }
        Collections.reverse(chain);
        return chain;
    }

    private static boolean extendsThrough(Map<String, ClassInfo> classes, String cls, String ancestor) {
        String cur = cls;
        Set<String> seen = new HashSet<>();
        while (cur != null && seen.add(cur)) {
            if (cur.equals(ancestor)) {
                return true;
            }
            if (BLOCK_SUPER.equals(cur)) {
                return false;
            }
            ClassInfo info = classes.get(cur);
            if (info == null) {
                return false;
            }
            cur = info.superName;
        }
        return false;
    }

    private static List<String[]> ctorUnlocs(Map<String, ClassInfo> classes, String cls) {
        List<String[]> out = new ArrayList<>();
        for (String c : chainFromBlock(classes, cls)) {
            ClassInfo info = classes.get(c);
            if (info == null) {
                continue;
            }
            for (CtorInfo ct : info.ctors) {
                Matcher m = SET_UNLOC_RE.matcher(ct.body);
                while (m.find()) {
                    out.add(new String[]{c, m.group(1)});
                }
            }
        }
        return out;
    }

    private static Map<String, ClassInfo> buildJavaIndex(Map<String, String> javaSourcesByPath) {
        List<String> paths = new ArrayList<>(javaSourcesByPath.keySet());
        Collections.sort(paths, new Comparator<String>() {
            @Override
            public int compare(String a, String b) {
                boolean ma = isModJavaPath(a);
                boolean mb = isModJavaPath(b);
                if (ma != mb) {
                    return ma ? 1 : -1;
                }
                return a.compareTo(b);
            }
        });

        Map<String, ClassInfo> classes = new LinkedHashMap<>();
        for (String p : paths) {
            if (!p.endsWith(".java")) {
                continue;
            }
            String raw = javaSourcesByPath.get(p);
            if (raw == null) {
                continue;
            }
            String txt = AssetBindingsCheck.stripJavaComments(raw);
            String pkg = "";
            Matcher pm = PACKAGE_RE.matcher(txt);
            if (pm.find()) {
                pkg = pm.group(1);
            }
            boolean mod = isModJavaPath(p);
            Matcher cm = CLASS_RE.matcher(txt);
            while (cm.find()) {
                String cname = cm.group(1);
                if (BLOCK_SUPER.equals(cname)) {
                    continue;
                }
                String superName = cm.group(2) == null ? "Object" : cm.group(2);
                int bstart = txt.indexOf('{', cm.end());
                if (bstart < 0 || bstart - cm.end() > 300) {
                    continue;
                }
                int bend = matchingDelim(txt, bstart, '{', '}');
                if (bend < 0) {
                    continue;
                }
                if (classes.containsKey(cname) && !mod) {
                    continue;
                }
                String body = txt.substring(bstart, bend + 1);
                List<MethodInfo> methods = new ArrayList<>();
                Matcher mm = METHOD_RE.matcher(body);
                while (mm.find()) {
                    if (exactBraceDepth(body.substring(0, mm.start())) != 1) {
                        continue;
                    }
                    int openB = body.indexOf('{', mm.end() - 1);
                    int closeB = openB >= 0 ? matchingDelim(body, openB, '{', '}') : -1;
                    if (closeB < 0) {
                        continue;
                    }
                    methods.add(new MethodInfo(mm.group(2), mm.group(3).trim(),
                            body.substring(openB + 1, closeB), lineOf(txt, bstart + mm.start())));
                }
                List<CtorInfo> ctors = new ArrayList<>();
                Pattern ctorRe = Pattern.compile("(?:^|\\n)[ \\t]*(?:public|protected|private)?\\s*"
                        + Pattern.quote(cname) + "\\s*\\(([^;{}]*)\\)\\s*\\{");
                Matcher cm2 = ctorRe.matcher(body);
                while (cm2.find()) {
                    if (exactBraceDepth(body.substring(0, cm2.start())) != 1) {
                        continue;
                    }
                    int openB = body.indexOf('{', cm2.end() - 1);
                    int closeB = openB >= 0 ? matchingDelim(body, openB, '{', '}') : -1;
                    if (closeB < 0) {
                        continue;
                    }
                    ctors.add(new CtorInfo(cm2.group(1).trim(), body.substring(openB + 1, closeB)));
                }
                ClassInfo ci = new ClassInfo();
                ci.name = cname;
                ci.superName = superName;
                ci.pkg = pkg;
                ci.path = p;
                ci.methods = methods;
                ci.ctors = ctors;
                classes.put(cname, ci);
            }
        }

        // Forge BlockFluidBase / BlockFluidClassic live in a jar; their flag overrides were verified by javap
        // (isOpaqueCube=false, isFullCube=false on BlockFluidBase, which the Block constructor reads virtually).
        ClassInfo fb = new ClassInfo();
        fb.name = "BlockFluidBase";
        fb.superName = BLOCK_SUPER;
        fb.pkg = "net.minecraftforge.fluids";
        fb.path = "<forge-BlockFluidBase>";
        fb.methods = new ArrayList<>();
        fb.methods.add(new MethodInfo("isOpaqueCube", "IBlockState state", "return false;", 1));
        fb.methods.add(new MethodInfo("isFullCube", "IBlockState state", "return false;", 1));
        fb.ctors = new ArrayList<>();
        classes.put("BlockFluidBase", fb);

        ClassInfo fc = new ClassInfo();
        fc.name = "BlockFluidClassic";
        fc.superName = "BlockFluidBase";
        fc.pkg = "net.minecraftforge.fluids";
        fc.path = "<forge-BlockFluidClassic>";
        fc.methods = new ArrayList<>();
        fc.ctors = new ArrayList<>();
        classes.put("BlockFluidClassic", fc);

        return classes;
    }

    private static boolean isModJavaPath(String p) {
        String s = slash(p);
        return s.startsWith("src/") || s.startsWith("valkyrienskies/") || s.contains("/src/main/java/");
    }

    // ------------------------------------------------------------------
    // Java source structural helpers
    // ------------------------------------------------------------------

    private static int lineOf(String text, int pos) {
        int n = 1;
        int limit = Math.min(pos, text.length());
        for (int i = 0; i < limit; i++) {
            if (text.charAt(i) == '\n') {
                n++;
            }
        }
        return n;
    }

    private static int matchingDelim(String text, int openIdx, char oc, char cc) {
        int depth = 0;
        boolean inStr = false;
        boolean inChr = false;
        for (int i = openIdx; i < text.length(); i++) {
            char c = text.charAt(i);
            if (inStr) {
                if (c == '\\') {
                    i++;
                } else if (c == '"') {
                    inStr = false;
                }
                continue;
            }
            if (inChr) {
                if (c == '\\') {
                    i++;
                } else if (c == '\'') {
                    inChr = false;
                }
                continue;
            }
            if (c == '"') {
                inStr = true;
            } else if (c == '\'') {
                inChr = true;
            } else if (c == oc) {
                depth++;
            } else if (c == cc) {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static int exactBraceDepth(String s) {
        int depth = 0;
        boolean inStr = false;
        boolean inChr = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (inStr) {
                if (c == '\\') {
                    i++;
                } else if (c == '"') {
                    inStr = false;
                }
                continue;
            }
            if (inChr) {
                if (c == '\\') {
                    i++;
                } else if (c == '\'') {
                    inChr = false;
                }
                continue;
            }
            if (c == '"') {
                inStr = true;
            } else if (c == '\'') {
                inChr = true;
            } else if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
            }
        }
        return depth;
    }

    private static List<String> splitTopLevel(String s, char sep) {
        List<String> parts = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        int pd = 0;
        int bd = 0;
        boolean inStr = false;
        boolean inChr = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (inStr) {
                cur.append(c);
                if (c == '\\' && i + 1 < s.length()) {
                    cur.append(s.charAt(++i));
                } else if (c == '"') {
                    inStr = false;
                }
                continue;
            }
            if (inChr) {
                cur.append(c);
                if (c == '\\' && i + 1 < s.length()) {
                    cur.append(s.charAt(++i));
                } else if (c == '\'') {
                    inChr = false;
                }
                continue;
            }
            if (c == '"') {
                inStr = true;
            } else if (c == '\'') {
                inChr = true;
            } else if (c == '(' || c == '[') {
                pd++;
            } else if (c == ')' || c == ']') {
                pd--;
            } else if (c == '{') {
                bd++;
            } else if (c == '}') {
                bd--;
            }
            if (c == sep && pd == 0 && bd == 0) {
                String t = cur.toString().trim();
                if (!t.isEmpty()) {
                    parts.add(t);
                }
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        String t = cur.toString().trim();
        if (!t.isEmpty()) {
            parts.add(t);
        }
        return parts;
    }

    private static List<Span> splitCallStatements(String text) {
        // Split on ';' at parenthesis depth 0 (inside method bodies brace depth is >= 1, so only parens gate).
        List<Span> out = new ArrayList<>();
        int start = 0;
        int pd = 0;
        boolean inStr = false;
        boolean inChr = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (inStr) {
                if (c == '\\') {
                    i++;
                } else if (c == '"') {
                    inStr = false;
                }
                continue;
            }
            if (inChr) {
                if (c == '\\') {
                    i++;
                } else if (c == '\'') {
                    inChr = false;
                }
                continue;
            }
            if (c == '"') {
                inStr = true;
            } else if (c == '\'') {
                inChr = true;
            } else if (c == '(') {
                pd++;
            } else if (c == ')') {
                pd = Math.max(0, pd - 1);
            } else if (c == ';' && pd == 0) {
                out.add(new Span(start, text.substring(start, i + 1)));
                start = i + 1;
            }
        }
        return out;
    }

    private static List<Assignment> findAssignments(String text) {
        List<Assignment> res = new ArrayList<>();
        int n = text.length();
        Matcher m = ASSIGN_RE.matcher(text);
        while (m.find()) {
            String lhs = m.group(1);
            int start = m.end();
            int p = start;
            int pd = 0;
            int bd = 0;
            boolean inStr = false;
            boolean inChr = false;
            while (p < n) {
                char c = text.charAt(p);
                if (inStr) {
                    if (c == '\\') {
                        p++;
                    } else if (c == '"') {
                        inStr = false;
                    }
                    p++;
                    continue;
                }
                if (inChr) {
                    if (c == '\\') {
                        p++;
                    } else if (c == '\'') {
                        inChr = false;
                    }
                    p++;
                    continue;
                }
                if (c == '"') {
                    inStr = true;
                } else if (c == '\'') {
                    inChr = true;
                } else if (c == '(') {
                    pd++;
                } else if (c == ')') {
                    if (pd == 0) {
                        break;
                    }
                    pd--;
                } else if (c == '{') {
                    bd++;
                } else if (c == '}') {
                    if (bd == 0) {
                        break;
                    }
                    bd--;
                } else if (c == ';' && pd == 0 && bd == 0) {
                    break;
                }
                p++;
            }
            if (p < n && text.charAt(p) == ';') {
                String pre = text.substring(Math.max(0, m.start() - 25), m.start());
                if (!FOR_IF_WHILE_TAIL_RE.matcher(pre).find()) {
                    res.add(new Assignment(m.start(), lhs, text.substring(start, p)));
                }
            }
        }
        return res;
    }

    private static NewMatch firstBlockNew(Map<String, ClassInfo> classes, String rhs) {
        Matcher nm = NEW_RE.matcher(rhs);
        while (nm.find()) {
            String dotted = nm.group(1);
            String cname = dotted.substring(dotted.lastIndexOf('.') + 1);
            if (isBlockClass(classes, cname)) {
                int openP = rhs.indexOf('(', nm.end() - 1);
                int closeP = openP >= 0 ? matchingDelim(rhs, openP, '(', ')') : -1;
                String cargs = closeP > 0 ? rhs.substring(openP + 1, closeP) : "";
                return new NewMatch(cname, cargs, nm.start(), closeP);
            }
        }
        return null;
    }

    private static boolean isBlockClass(Map<String, ClassInfo> classes, String cname) {
        if ("Block".equals(cname) || "BlockOre".equals(cname)) {
            return true;
        }
        if ("BlockPos".equals(cname) || "BlockStateContainer".equals(cname) || "BlockStateBase".equals(cname)) {
            return false;
        }
        ClassInfo ci = classes.get(cname);
        if (ci == null) {
            return cname.startsWith("Block");
        }
        return extendsThrough(classes, ci.superName, BLOCK_SUPER);
    }

    private static boolean hasAnonymousBodyAfterNew(String rhs, String expectedCls) {
        Pattern p = Pattern.compile("\\bnew\\s+(?:[A-Za-z_]\\w*\\.)*" + Pattern.quote(expectedCls) + "\\s*\\(");
        Matcher m = p.matcher(rhs);
        if (m.find()) {
            int openP = rhs.indexOf('(', m.end() - 1);
            int closeP = openP >= 0 ? matchingDelim(rhs, openP, '(', ')') : -1;
            if (closeP > 0) {
                int q = closeP + 1;
                while (q < rhs.length() && Character.isWhitespace(rhs.charAt(q))) {
                    q++;
                }
                return q < rhs.length() && rhs.charAt(q) == '{';
            }
        }
        return false;
    }

    private static String firstUnloc(String rhs) {
        Matcher m = SET_UNLOC_RE.matcher(rhs);
        return m.find() ? m.group(1) : null;
    }

    private static void putFieldInit(Map<String, FieldInit> byFull, Map<String, FieldInit> byBare,
                                     Set<String> ambiguousBare, FieldInit fi) {
        String bare = fi.lhs.substring(fi.lhs.lastIndexOf('.') + 1);
        byFull.put(fi.lhs, fi);
        if (ambiguousBare.contains(bare)) {
            byBare.remove(bare);
        } else if (byBare.containsKey(bare) && !byBare.get(bare).lhs.equals(fi.lhs)) {
            byBare.remove(bare);
            ambiguousBare.add(bare);
        } else {
            byBare.put(bare, fi);
        }
    }

    private static FieldInit lookupField(Map<String, FieldInit> byFull, Map<String, FieldInit> byBare,
                                         Set<String> ambiguousBare, String fullLhs, String bare) {
        if (fullLhs != null && byFull.containsKey(fullLhs)) {
            return byFull.get(fullLhs);
        }
        if (bare != null && !ambiguousBare.contains(bare)) {
            return byBare.get(bare);
        }
        return null;
    }

    private static String holderOf(String preRecv, String fieldName) {
        int idx = preRecv.lastIndexOf("." + fieldName);
        if (idx < 0) {
            return "StellurgyBlocks";
        }
        int dot = preRecv.lastIndexOf('.', idx - 1);
        if (dot < 0) {
            return preRecv.substring(0, idx).trim();
        }
        return preRecv.substring(dot + 1, idx).trim();
    }

    private static void putReg(Map<String, RegInfo> map, Set<String> conflicts, String reg, RegInfo info) {
        RegInfo prev = map.get(reg);
        if (prev != null && !prev.cls.equals(info.cls)) {
            conflicts.add("conflicting Block class mappings for " + reg + ": " + prev.cls + " (" + prev.via + ") vs "
                    + info.cls + " (" + info.via + ")");
            return;
        }
        map.put(reg, info);
    }

    private static String evalStrExpr(String expr, String defaultDomain, Map<String, String> extraVars) {
        String e = expr.trim();
        if (extraVars != null && extraVars.containsKey(e)) {
            return extraVars.get(e);
        }
        if ("modId".equals(e) || "MODID".equals(e) || "REGISTRY_DOMAIN".equals(e)) {
            return defaultDomain;
        }
        if ("Constants.modId".equals(e)) {
            return "stellurgy";
        }
        if ("LibVulpes.REGISTRY_DOMAIN".equals(e)) {
            return "libvulpes";
        }
        if ("AdvancedForceFieldSystem.MODID".equals(e)) {
            return "affs";
        }
        if ("ValkyrienSkiesMod.MOD_ID".equals(e)) {
            return "valkyrienskies";
        }
        if (e.startsWith("\"") && e.endsWith("\"") && e.length() >= 2 && !e.substring(1, e.length() - 1).contains("\"")) {
            return e.substring(1, e.length() - 1);
        }
        List<String> parts = splitTopLevel(e, '+');
        if (parts.size() > 1) {
            StringBuilder out = new StringBuilder();
            for (String p : parts) {
                String v = evalStrExpr(p, defaultDomain, extraVars);
                if (v == null) {
                    return null;
                }
                out.append(v);
            }
            return out.toString();
        }
        return null;
    }

    private static String parseRegArgs(String argsTxt, String defaultDomain, Map<String, String> extraVars) {
        List<String> args = splitTopLevel(argsTxt, ',');
        if (args.size() == 1) {
            String p = evalStrExpr(args.get(0), defaultDomain, extraVars);
            return p == null ? null : defaultDomain.toLowerCase(Locale.ROOT) + ":" + p.toLowerCase(Locale.ROOT);
        }
        if (args.size() == 2) {
            String d = evalStrExpr(args.get(0), defaultDomain, extraVars);
            String p = evalStrExpr(args.get(1), defaultDomain, extraVars);
            if (d != null && p != null) {
                return d.toLowerCase(Locale.ROOT) + ":" + p.toLowerCase(Locale.ROOT);
            }
        }
        return null;
    }

    // ------------------------------------------------------------------
    // Blockstate and model geometry resolution
    // ------------------------------------------------------------------

    private static List<String> collectWorldModelRefs(JsonObject bsObj) {
        Set<String> out = new TreeSet<>();
        JsonObject dflt = bsObj.get("defaults") != null && bsObj.get("defaults").isJsonObject()
                ? bsObj.get("defaults").getAsJsonObject() : null;
        if (dflt != null) {
            addEntryModelStrings(dflt, out);
        }
        JsonObject variants = bsObj.get("variants") != null && bsObj.get("variants").isJsonObject()
                ? bsObj.get("variants").getAsJsonObject() : null;
        if (variants != null) {
            for (Map.Entry<String, JsonElement> e : variants.entrySet()) {
                String k = e.getKey();
                if ("forge_marker".equals(k) || "defaults".equals(k) || "inventory".equals(k)) {
                    continue;
                }
                walkVariantEntry(e.getValue(), out);
            }
        }
        JsonElement mp = bsObj.get("multipart");
        if (mp != null && mp.isJsonArray()) {
            for (JsonElement part : mp.getAsJsonArray()) {
                if (part != null && part.isJsonObject() && part.getAsJsonObject().has("apply")) {
                    walkVariantEntry(part.getAsJsonObject().get("apply"), out);
                }
            }
        }
        if (out.isEmpty() && bsObj.get("model") != null && bsObj.get("model").isJsonPrimitive()) {
            addModelString(bsObj.get("model").getAsString(), out);
        }
        return new ArrayList<>(out);
    }

    private static void addEntryModelStrings(JsonObject obj, Set<String> out) {
        if (obj.get("model") != null && obj.get("model").isJsonPrimitive()) {
            addModelString(obj.get("model").getAsString(), out);
        }
        if (obj.get("submodel") != null && obj.get("submodel").isJsonObject()) {
            for (Map.Entry<String, JsonElement> e : obj.get("submodel").getAsJsonObject().entrySet()) {
                walkVariantEntry(e.getValue(), out);
            }
        }
    }

    private static void walkVariantEntry(JsonElement e, Set<String> out) {
        if (e == null || e.isJsonNull()) {
            return;
        }
        if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()) {
            addModelString(e.getAsString(), out);
        } else if (e.isJsonArray()) {
            for (JsonElement x : e.getAsJsonArray()) {
                walkVariantEntry(x, out);
            }
        } else if (e.isJsonObject()) {
            addEntryModelStrings(e.getAsJsonObject(), out);
        }
    }

    private static void addModelString(String s, Set<String> out) {
        if (s != null && !s.trim().isEmpty()) {
            out.add(s.trim());
        }
    }

    private static String[] splitRl(String s, String defaultDom) {
        String low = s.toLowerCase(Locale.ROOT);
        int c = low.indexOf(':');
        if (c < 0) {
            return new String[]{defaultDom, low};
        }
        String d = low.substring(0, c);
        return new String[]{d.isEmpty() ? defaultDom : d, low.substring(c + 1)};
    }

    private static String normalizeCanonicalModelKey(String modelKey) {
        String[] dl = splitRl(modelKey, "minecraft");
        String p = dl[1];
        if (p.startsWith("models/")) {
            p = p.substring("models/".length());
        }
        if (p.endsWith(".json")) {
            p = p.substring(0, p.length() - 5);
        }
        return dl[0] + ":" + p;
    }

    private static String normalizeBlockstateModelKey(String ref) {
        String[] dl = splitRl(ref.trim(), "minecraft");
        String p = dl[1];
        if (p.startsWith("models/")) {
            p = p.substring("models/".length());
        }
        if (p.endsWith(".json")) {
            p = p.substring(0, p.length() - 5);
        }
        if (!p.startsWith("block/") && !p.startsWith("item/")) {
            p = "block/" + p;
        }
        return dl[0] + ":" + p;
    }

    private static String parentModelKey(String par) {
        String[] dl = splitRl(par, "minecraft");
        String p = dl[1];
        if (p.startsWith("models/")) {
            p = p.substring("models/".length());
        }
        if (p.endsWith(".json")) {
            p = p.substring(0, p.length() - 5);
        }
        if (!p.contains("/") && !p.startsWith("builtin/")) {
            p = "block/" + p;
        }
        return dl[0] + ":" + p;
    }

    private static final class ElementsResult {
        final JsonArray elements;
        final boolean fluid;
        final String error;

        ElementsResult(JsonArray elements, boolean fluid, String error) {
            this.elements = elements;
            this.fluid = fluid;
            this.error = error;
        }

        static ElementsResult ok(JsonArray elements) {
            return new ElementsResult(elements, false, null);
        }

        static ElementsResult fluid() {
            return new ElementsResult(null, true, null);
        }

        static ElementsResult error(String msg) {
            return new ElementsResult(null, false, msg);
        }
    }

    private static ElementsResult resolveElements(Map<String, String> modelJsonByKey, Map<String, JsonObject> cache,
                                                  String mkey, Set<String> seen) {
        String normKey = normalizeCanonicalModelKey(mkey);
        if (normKey.equals("forge:block/fluid")) {
            return ElementsResult.fluid();
        }
        if (!seen.add(normKey)) {
            return ElementsResult.error("parent cycle at " + normKey);
        }
        JsonObject obj;
        if (cache.containsKey(normKey)) {
            obj = cache.get(normKey);
        } else {
            String text = modelJsonByKey.get(normKey);
            if (text == null) {
                return ElementsResult.error("model JSON absent from model map");
            }
            String syntax = AssetBindingsCheck.singleObjectProblem(text);
            if (syntax != null) {
                return ElementsResult.error(syntax);
            }
            try {
                obj = new JsonParser().parse(text).getAsJsonObject();
            } catch (Exception e) {
                return ElementsResult.error("JSON parse failed: " + e.getMessage());
            }
            cache.put(normKey, obj);
        }
        JsonElement loader = obj.get("loader");
        if (loader != null && loader.isJsonPrimitive() && loader.getAsJsonPrimitive().isString()) {
            String l = loader.getAsString();
            if (!"forge:standalone".equals(l) && !"forge:normal".equals(l)) {
                return ElementsResult.error("non-standard Forge loader '" + l + "' (geometry is not plain elements)");
            }
        }
        JsonElement els = obj.get("elements");
        if (els != null && els.isJsonArray()) {
            return ElementsResult.ok(els.getAsJsonArray());
        }
        JsonElement par = obj.get("parent");
        if (par != null && par.isJsonPrimitive() && par.getAsJsonPrimitive().isString()) {
            String parStr = par.getAsString();
            String pl = parStr.toLowerCase(Locale.ROOT);
            if (!pl.startsWith("builtin/") && !pl.contains(":builtin/")) {
                String pk = parentModelKey(parStr);
                ElementsResult r = resolveElements(modelJsonByKey, cache, pk, seen);
                if (r.error != null) {
                    return ElementsResult.error("parent " + pk + " failed: " + r.error);
                }
                return r;
            }
            return ElementsResult.error("parent is builtin (" + parStr + ") without own elements");
        }
        return ElementsResult.error("neither elements array nor parent on chain");
    }

    private static String findObjKey(String ref, Map<String, String> objMap, Map<String, String> objByBasename) {
        String[] dl = splitRl(ref, "minecraft");
        String d = dl[0];
        String p = dl[1];
        List<String> candPaths = new ArrayList<>();
        candPaths.add(p);
        if (!p.startsWith("models/")) {
            candPaths.add("models/" + p);
            candPaths.add("block/models/" + p);
            candPaths.add("block/" + p);
        }
        for (String cp : candPaths) {
            String cp2 = cp.startsWith("models/") ? cp.substring("models/".length()) : cp;
            String k = d + ":" + cp2.toLowerCase(Locale.ROOT);
            if (objMap.containsKey(k)) {
                return k;
            }
        }
        String base = p.substring(p.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
        return objByBasename.get(d + ":*" + base);
    }

    private static final class OBB {
        final double[] center;
        final double[] half;
        final double[][] axes;

        OBB(double[] center, double[] half, double[][] axes) {
            this.center = center;
            this.half = half;
            this.axes = axes;
        }
    }

    private static double[] rotPoint(double[] pt, double[] origin, String axis, double angleDeg) {
        double a = Math.toRadians(angleDeg);
        double cos = Math.cos(a);
        double sin = Math.sin(a);
        double x = pt[0] - origin[0];
        double y = pt[1] - origin[1];
        double z = pt[2] - origin[2];
        if ("x".equals(axis)) {
            return new double[]{x + origin[0], y * cos - z * sin + origin[1], y * sin + z * cos + origin[2]};
        }
        if ("y".equals(axis)) {
            return new double[]{x * cos + z * sin + origin[0], y + origin[1], -x * sin + z * cos + origin[2]};
        }
        return new double[]{x * cos - y * sin + origin[0], x * sin + y * cos + origin[1], z + origin[2]};
    }

    private static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    private static boolean pointInObb(double[] pt, OBB o) {
        double[] d = {pt[0] - o.center[0], pt[1] - o.center[1], pt[2] - o.center[2]};
        for (int i = 0; i < 3; i++) {
            if (Math.abs(dot(d, o.axes[i])) > o.half[i] + 1e-4) {
                return false;
            }
        }
        return true;
    }

    private static double[] jsonTriple(JsonElement el, double d0, double d1, double d2) {
        if (el != null && el.isJsonArray() && el.getAsJsonArray().size() >= 3) {
            JsonArray a = el.getAsJsonArray();
            return new double[]{a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble()};
        }
        return new double[]{d0, d1, d2};
    }

    private static List<OBB> parseElementObbs(JsonArray elements) {
        List<OBB> obbs = new ArrayList<>();
        double[][] unitAxes = {{1, 0, 0}, {0, 1, 0}, {0, 0, 1}};
        for (JsonElement e : elements) {
            JsonObject el = e.getAsJsonObject();
            double[] frm = jsonTriple(el.get("from"), 0, 0, 0);
            double[] to = jsonTriple(el.get("to"), 16, 16, 16);
            double[] lo = {Math.min(frm[0], to[0]), Math.min(frm[1], to[1]), Math.min(frm[2], to[2])};
            double[] hi = {Math.max(frm[0], to[0]), Math.max(frm[1], to[1]), Math.max(frm[2], to[2])};
            double[] center = {(lo[0] + hi[0]) / 2.0, (lo[1] + hi[1]) / 2.0, (lo[2] + hi[2]) / 2.0};
            double[] half = {(hi[0] - lo[0]) / 2.0, (hi[1] - lo[1]) / 2.0, (hi[2] - lo[2]) / 2.0};
            double[][] axes = {unitAxes[0].clone(), unitAxes[1].clone(), unitAxes[2].clone()};

            JsonObject rot = el.get("rotation") != null && el.get("rotation").isJsonObject()
                    ? el.get("rotation").getAsJsonObject() : null;
            double ang = rot != null && rot.get("angle") != null ? rot.get("angle").getAsDouble() : 0.0;
            if (rot != null && ang != 0.0) {
                String axis = rot.get("axis") != null ? rot.get("axis").getAsString() : "y";
                double[] origin = jsonTriple(rot.get("origin"), 8, 8, 8);
                center = rotPoint(center, origin, axis, ang);
                double[][] newAxes = new double[3][];
                for (int i = 0; i < 3; i++) {
                    double[] p0 = rotPoint(new double[]{0, 0, 0}, new double[]{0, 0, 0}, axis, ang);
                    double[] p1 = rotPoint(unitAxes[i], new double[]{0, 0, 0}, axis, ang);
                    newAxes[i] = new double[]{p1[0] - p0[0], p1[1] - p0[1], p1[2] - p0[2]};
                }
                axes = newAxes;
            }
            obbs.add(new OBB(center, half, axes));
        }
        return obbs;
    }

    private static boolean elementsArrayFormsFullCube(JsonArray elements) {
        List<OBB> obbs = parseElementObbs(elements);
        if (obbs.isEmpty()) {
            return false;
        }
        double[] minv = {16, 16, 16};
        double[] maxv = {0, 0, 0};
        for (JsonElement e : elements) {
            JsonObject el = e.getAsJsonObject();
            double[] frm = jsonTriple(el.get("from"), 0, 0, 0);
            double[] to = jsonTriple(el.get("to"), 16, 16, 16);
            JsonObject rot = el.get("rotation") != null && el.get("rotation").isJsonObject()
                    ? el.get("rotation").getAsJsonObject() : null;
            double ang = rot != null && rot.get("angle") != null ? rot.get("angle").getAsDouble() : 0.0;
            String axis = rot != null && rot.get("axis") != null ? rot.get("axis").getAsString() : "y";
            double[] origin = jsonTriple(rot != null ? rot.get("origin") : null, 8, 8, 8);
            for (int xi = 0; xi < 2; xi++) {
                for (int yi = 0; yi < 2; yi++) {
                    for (int zi = 0; zi < 2; zi++) {
                        double[] p = {xi == 0 ? frm[0] : to[0], yi == 0 ? frm[1] : to[1], zi == 0 ? frm[2] : to[2]};
                        if (ang != 0.0) {
                            p = rotPoint(p, origin, axis, ang);
                        }
                        for (int i = 0; i < 3; i++) {
                            minv[i] = Math.min(minv[i], p[i]);
                            maxv[i] = Math.max(maxv[i], p[i]);
                        }
                    }
                }
            }
        }
        double[] b = new double[6];
        for (int i = 0; i < 3; i++) {
            b[i] = Math.round(minv[i] * 100.0) / 100.0;
            b[i + 3] = Math.round(maxv[i] * 100.0) / 100.0;
        }
        if (!(b[0] == 0.0 && b[1] == 0.0 && b[2] == 0.0 && b[3] == 16.0 && b[4] == 16.0 && b[5] == 16.0)) {
            return false;
        }
        for (int ix = 0; ix < 4; ix++) {
            for (int iy = 0; iy < 4; iy++) {
                for (int iz = 0; iz < 4; iz++) {
                    double[] pt = {ix * 4 + 2.0, iy * 4 + 2.0, iz * 4 + 2.0};
                    if (!coveredByAnyObb(pt, obbs)) {
                        return false;
                    }
                }
            }
        }
        // Six faces: (axis index, plane value)
        int[][] faces = {{1, 0}, {1, 16}, {0, 0}, {0, 16}, {2, 0}, {2, 16}};
        for (int[] f : faces) {
            int ax = f[0];
            double val = f[1];
            int[] others = ax == 1 ? new int[]{0, 2} : ax == 0 ? new int[]{1, 2} : new int[]{0, 1};
            for (int u = 0; u < 16; u++) {
                for (int v = 0; v < 16; v++) {
                    double[] pt = {0, 0, 0};
                    pt[ax] = val == 0.0 ? val + 0.05 : val - 0.05;
                    pt[others[0]] = u + 0.5;
                    pt[others[1]] = v + 0.5;
                    if (!coveredByAnyObb(pt, obbs)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private static boolean coveredByAnyObb(double[] pt, List<OBB> obbs) {
        for (OBB o : obbs) {
            if (pointInObb(pt, o)) {
                return true;
            }
        }
        return false;
    }

    private static final class ObjGeom {
        boolean fullCube;
        String frame;
    }

    private static ObjGeom parseObjGeometry(String objText) {
        ObjGeom out = new ObjGeom();
        out.fullCube = false;
        if (objText == null) {
            return out;
        }
        List<double[]> verts = new ArrayList<>();
        List<int[]> tris = new ArrayList<>();
        for (String line : objText.split("\n")) {
            String s = line.trim();
            if (s.startsWith("v ")) {
                String[] ps = s.split("\\s+");
                if (ps.length >= 4) {
                    try {
                        verts.add(new double[]{Double.parseDouble(ps[1]), Double.parseDouble(ps[2]),
                                Double.parseDouble(ps[3])});
                    } catch (NumberFormatException e) {
                        return out;
                    }
                }
            } else if (s.startsWith("f ")) {
                String[] toks = s.split("\\s+");
                List<Integer> idx = new ArrayList<>();
                for (int i = 1; i < toks.length; i++) {
                    if (toks[i].isEmpty()) {
                        continue;
                    }
                    String[] vt = toks[i].split("/");
                    try {
                        int vi = Integer.parseInt(vt[0]);
                        if (vi < 0) {
                            vi = verts.size() + 1 + vi;
                        }
                        idx.add(vi - 1);
                    } catch (NumberFormatException e) {
                        return out;
                    }
                }
                for (int k = 1; k + 1 < idx.size(); k++) {
                    tris.add(new int[]{idx.get(0), idx.get(k), idx.get(k + 1)});
                }
            }
        }
        if (verts.isEmpty() || tris.isEmpty()) {
            return out;
        }
        for (int[] t : tris) {
            for (int vi : t) {
                if (vi < 0 || vi >= verts.size()) {
                    return out;
                }
            }
        }
        double[] mn = {Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE};
        double[] mx = {-Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        for (double[] v : verts) {
            for (int i = 0; i < 3; i++) {
                mn[i] = Math.min(mn[i], v[i]);
                mx[i] = Math.max(mx[i], v[i]);
            }
        }
        double scale;
        double off;
        if (mx[1] <= 1.05 && mn[1] >= -0.05 && mx[0] <= 1.05 && mx[2] <= 1.05) {
            scale = 16.0;
            off = 0.0;
            out.frame = "0..1*16";
        } else if (Math.abs(mn[0] + 0.5) < 0.05 && Math.abs(mx[0] - 0.5) < 0.05) {
            scale = 16.0;
            off = 8.0;
            out.frame = "-0.5..0.5*16+8";
        } else {
            scale = 1.0;
            off = 0.0;
            out.frame = "raw";
        }
        List<double[]> trisFlat = new ArrayList<>(tris.size() * 3);
        for (int[] t : tris) {
            for (int vi : t) {
                double[] v = verts.get(vi);
                trisFlat.add(new double[]{v[0] * scale + off, v[1] * scale + off, v[2] * scale + off});
            }
        }
        for (int i = 0; i < 3; i++) {
            double a = Math.round(mn[i] * scale * 100.0 + off * 100.0) / 100.0;
            double b = Math.round(mx[i] * scale * 100.0 + off * 100.0) / 100.0;
            if (a != 0.0 || b != 16.0) {
                return out;
            }
        }
        for (int ix = 0; ix < 4; ix++) {
            for (int iy = 0; iy < 4; iy++) {
                for (int iz = 0; iz < 4; iz++) {
                    if (!rayHitsPlusX(ix * 4 + 2.137, iy * 4 + 1.913, iz * 4 + 2.271, trisFlat)) {
                        return out;
                    }
                }
            }
        }
        int[][] faces = {{1, 0}, {1, 16}, {0, 0}, {0, 16}, {2, 0}, {2, 16}};
        for (int[] f : faces) {
            int ax = f[0];
            double val = f[1];
            int[] others = ax == 1 ? new int[]{0, 2} : ax == 0 ? new int[]{1, 2} : new int[]{0, 1};
            for (int u = 0; u < 8; u++) {
                for (int v = 0; v < 8; v++) {
                    double[] pt = {0, 0, 0};
                    pt[ax] = val == 0.0 ? val + 0.13 : val - 0.13;
                    pt[others[0]] = u * 2 + 0.713;
                    pt[others[1]] = v * 2 + 1.137;
                    if (!rayHitsPlusX(pt[0], pt[1], pt[2], trisFlat)) {
                        return out;
                    }
                }
            }
        }
        out.fullCube = true;
        return out;
    }

    private static boolean rayHitsPlusX(double px, double py, double pz, List<double[]> tris3d) {
        int cnt = 0;
        for (int i = 0; i < tris3d.size(); i += 3) {
            double[] a = tris3d.get(i);
            double[] b = tris3d.get(i + 1);
            double[] c = tris3d.get(i + 2);
            double e1x = b[0] - a[0];
            double e1y = b[1] - a[1];
            double e1z = b[2] - a[2];
            double e2x = c[0] - a[0];
            double e2y = c[1] - a[1];
            double e2z = c[2] - a[2];
            double hy = -e2z;
            double hz = e2y;
            double aa = e1x * 0.0 + e1y * hy + e1z * hz;
            if (Math.abs(aa) < 1e-12) {
                continue;
            }
            double f = 1.0 / aa;
            double svx = px - a[0];
            double svy = py - a[1];
            double svz = pz - a[2];
            double u = f * (svx * 0.0 + svy * hy + svz * hz);
            if (u < 0.0 || u > 1.0) {
                continue;
            }
            double qx = svy * e1z - svz * e1y;
            double qy = svz * e1x - svx * e1z;
            double qz = svx * e1y - svy * e1x;
            double v = f * qx;
            if (v < 0.0 || u + v > 1.0) {
                continue;
            }
            double t = f * (e2x * qx + e2y * qy + e2z * qz);
            if (t > 1e-9) {
                cnt++;
            }
        }
        return cnt % 2 == 1;
    }

    // ------------------------------------------------------------------
    // Disk loading for corpusProblems
    // ------------------------------------------------------------------

    private static void collectModModels(Path modelsDir, String domain, Map<String, String> models,
                                         Map<String, String> objs, List<String> problems) {
        try {
            List<Path> all = listFilesRecursively(modelsDir);
            for (Path p : all) {
                String name = p.getFileName().toString();
                String rel = modelsDir.relativize(p).toString().replace('\\', '/');
                if (name.endsWith(".json")) {
                    String key = domain + ":" + rel.substring(0, rel.length() - 5).toLowerCase(Locale.ROOT);
                    models.put(key, readUtf8(p));
                } else if (name.toLowerCase(Locale.ROOT).endsWith(".obj")) {
                    objs.put(domain + ":" + rel.toLowerCase(Locale.ROOT), readUtf8(p));
                }
            }
        } catch (IOException e) {
            problems.add("failed walking models directory " + modelsDir + ": " + e);
        }
    }

    private static void collectJavaSources(File dir, File projectRoot, Map<String, String> out, List<String> problems) {
        try {
            String rootSlash = slash(projectRoot.getCanonicalPath()) + "/";
            for (Path p : listFilesRecursively(dir.toPath())) {
                if (p.toString().endsWith(".java")) {
                    String full = slash(p.toFile().getCanonicalPath());
                    String rel = full.startsWith(rootSlash) ? full.substring(rootSlash.length()) : slash(p.toString());
                    out.put(rel, readUtf8(p));
                }
            }
        } catch (IOException e) {
            problems.add("failed walking java directory " + dir + ": " + e);
        }
    }

    private static void loadVanillaReferenceModels(Map<String, String> models, List<String> problems) {
        File rfgRes = new File("build/rfg/minecraft-src/resources/assets/minecraft/models");
        if (rfgRes.isDirectory()) {
            try {
                Path base = rfgRes.toPath();
                for (Path p : listFilesRecursively(base)) {
                    if (p.toString().endsWith(".json")) {
                        String rel = base.relativize(p).toString().replace('\\', '/');
                        String key = "minecraft:" + rel.substring(0, rel.length() - 5).toLowerCase(Locale.ROOT);
                        if (!models.containsKey(key)) {
                            models.put(key, readUtf8(p));
                        }
                    }
                }
            } catch (IOException e) {
                problems.add("failed reading vanilla rfg reference models: " + e);
            }
        }
        // Also supplement from test classpath (directory or jar resource root) so vanilla models are present
        // even when build/rfg paths move.
        try {
            String cp = System.getProperty("java.class.path", "");
            for (String entry : cp.split(Pattern.quote(File.pathSeparator))) {
                if (entry.endsWith(".jar")) {
                    File jf = new File(entry);
                    if (!jf.isFile()) {
                        continue;
                    }
                    try (JarFile jar = new JarFile(jf)) {
                        java.util.Enumeration<JarEntry> en = jar.entries();
                        while (en.hasMoreElements()) {
                            JarEntry je = en.nextElement();
                            String name = je.getName();
                            if (!je.isDirectory() && name.startsWith("assets/minecraft/models/") && name.endsWith(".json")) {
                                String key = "minecraft:" + name.substring("assets/minecraft/models/".length(),
                                        name.length() - 5).toLowerCase(Locale.ROOT);
                                if (!models.containsKey(key)) {
                                    try (InputStream in = jar.getInputStream(je)) {
                                        models.put(key, readStreamUtf8(in));
                                    }
                                }
                            }
                        }
                    } catch (IOException e) {
                        // Not every classpath jar is readable as a zip (e.g. manifest-only jars); ignore non-zip entries.
                    }
                } else {
                    File dir = new File(entry);
                    File mdir = new File(dir, "assets/minecraft/models");
                    if (mdir.isDirectory()) {
                        Path base = mdir.toPath();
                        for (Path p : listFilesRecursively(base)) {
                            if (p.toString().endsWith(".json")) {
                                String rel = base.relativize(p).toString().replace('\\', '/');
                                String key = "minecraft:" + rel.substring(0, rel.length() - 5).toLowerCase(Locale.ROOT);
                                if (!models.containsKey(key)) {
                                    models.put(key, readUtf8(p));
                                }
                            }
                        }
                    }
                }
            }
        } catch (IOException e) {
            problems.add("failed scanning classpath for vanilla reference models: " + e);
        }
    }

    private static List<Path> listFilesRecursively(Path dir) throws IOException {
        List<Path> out = new ArrayList<>();
        java.util.stream.Stream<Path> stream = Files.walk(dir);
        try {
            java.util.Iterator<Path> it = stream.iterator();
            while (it.hasNext()) {
                Path p = it.next();
                if (Files.isRegularFile(p)) {
                    out.add(p);
                }
            }
        } finally {
            stream.close();
        }
        Collections.sort(out);
        return out;
    }

    private static String readUtf8(Path p) throws IOException {
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    private static String readStreamUtf8(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) >= 0) {
            bos.write(buf, 0, n);
        }
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String slash(String s) {
        return s.replace('\\', '/');
    }

    private static String join(String sep, Collection<String> items) {
        StringBuilder sb = new StringBuilder();
        for (String s : items) {
            if (sb.length() > 0) {
                sb.append(sep);
            }
            sb.append(s);
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------
    // Small internal value holders (instance state only, zero statics)
    // ------------------------------------------------------------------

    private static final class MethodInfo {
        final String name;
        final String params;
        final String body;
        final int line;

        MethodInfo(String name, String params, String body, int line) {
            this.name = name;
            this.params = params;
            this.body = body;
            this.line = line;
        }
    }

    private static final class CtorInfo {
        final String params;
        final String body;

        CtorInfo(String params, String body) {
            this.params = params;
            this.body = body;
        }
    }

    private static final class ClassInfo {
        String name;
        String superName;
        String pkg;
        String path;
        List<MethodInfo> methods;
        List<CtorInfo> ctors;
    }

    private static final class MethodMatch {
        final MethodInfo method;
        final ClassInfo owner;

        MethodMatch(MethodInfo method, ClassInfo owner) {
            this.method = method;
            this.owner = owner;
        }
    }

    private static final class Assignment {
        final int start;
        final String lhs;
        final String rhs;

        Assignment(int start, String lhs, String rhs) {
            this.start = start;
            this.lhs = lhs;
            this.rhs = rhs;
        }
    }

    private static final class Span {
        final int start;
        final String text;

        Span(int start, String text) {
            this.start = start;
            this.text = text;
        }
    }

    private static final class NewMatch {
        final String cls;
        final String args;
        final int startIdx;
        final int closeParenIdx;

        NewMatch(String cls, String args, int startIdx, int closeParenIdx) {
            this.cls = cls;
            this.args = args;
            this.startIdx = startIdx;
            this.closeParenIdx = closeParenIdx;
        }
    }

    private static final class FieldInit {
        final String cls;
        final String lhs;
        final String rhs;
        final String path;
        final int line;
        final String ctorArgs;
        final String unloc;

        FieldInit(String cls, String lhs, String rhs, String path, int line, String ctorArgs, String unloc) {
            this.cls = cls;
            this.lhs = lhs;
            this.rhs = rhs;
            this.path = path;
            this.line = line;
            this.ctorArgs = ctorArgs;
            this.unloc = unloc;
        }
    }

    private static final class RegInfo {
        final String cls;
        final String via;
        final String ctorArgs;
        final boolean anonBody;

        RegInfo(String cls, String via, String ctorArgs, boolean anonBody) {
            this.cls = cls;
            this.via = via;
            this.ctorArgs = ctorArgs;
            this.anonBody = anonBody;
        }
    }
}
