package dev.stannismod.stellurgy.test.contract;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.google.gson.TypeAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure, non-booting judge of asset, model, recipe and texture format/binding laws. It never opens a
 * client, server or registry and never writes to any file or global state: callers pass source text,
 * JSON text or exact-case relative asset path sets and read back problem lists. Empty problem lists
 * mean the checked input satisfies the rule; known pre-existing defects are excused only by an
 * explicit reasoned debt map held to a ratchet in both directions by {@link #applyDebt}.
 *
 * <p>Reference rules mirrored from the loaders that actually run the game:</p>
 * <ul>
 *   <li>{@code ResourceLocation} lowercases its path (and domain) and defaults domain to
 *       {@code minecraft}; a jar lookup is case-sensitive, so asset existence is tested against an
 *       exact-case set of relative paths ({@code assets/...}) by lowercased key, never against
 *       {@code Files.exists} on a case-insensitive desktop filesystem.</li>
 *   <li>Model JSONs load at {@code assets/<domain>/models/<path>.json}; item model variants strip
 *       {@code #variant} and resolve under {@code models/item/<path>.json}; {@code parent} resolves
 *       to {@code models/<parentPath>.json} and {@code missingno} texture placeholders are vanilla's
 *       own template result, not a texture file.</li>
 *   <li>Blockstate {@code model} strings pass Forge's {@code block/} prefix and {@code models/} path
 *       rule; {@code .obj} models load only for domains registered with {@code OBJLoader.addDomain}
 *       and {@code forge:fluid} is Forge's fluid loader target.</li>
 *   <li>{@code WavefrontObject.renderOnly} / {@code renderPart} match group names case-insensitively,
 *       so a group literal absent from the bound {@code .obj} draws nothing at all.</li>
 *   <li>Forge's recipe loader reads one JSON object through Gson's {@code TypeAdapter.read} without
 *       checking {@code END_DOCUMENT}: a second concatenated root is silently dropped in-game. The
 *       checker refuses it as a malformed recipe file instead of inheriting the silent drop.</li>
 * </ul>
 */
public final class AssetBindingsCheck {

    /** A constant: Gson is immutable once built at class initialisation and never mutated. */
    private static final Gson GSON = new Gson();

    /** A constant: compiled Pattern is immutable, built once at class initialisation. */
    private static final Pattern GROUP_LINE = Pattern.compile("[go] [\\w\\d\\.]+ *");

    /** A constant: compiled Pattern is immutable, built once at class initialisation. */
    private static final Pattern RESOURCE_OBJ_LITERAL = Pattern.compile("new\\s+ResourceLocation\\s*\\(\\s*\"([^\"\\n]+\\.obj)\"\\s*\\)");

    /** A constant: compiled Pattern is immutable, built once at class initialisation. */
    private static final Pattern TEXTURE_LITERAL = Pattern.compile(
            "\"([a-zA-Z0-9_.-]+:textures/[^\"\\n]+?\\.(?:png|jpg))\"", Pattern.CASE_INSENSITIVE);

    /** A constant: compiled Pattern is immutable, built once at class initialisation. */
    private static final Pattern ASSIGN_MODEL_LITERAL = Pattern.compile(
            "\\b(\\w+)\\s*=\\s*(?:ModelResourceLoader\\.load|WavefrontObject\\.(?:required|load)|new\\s+WavefrontObject)"
                    + "\\s*\\(\\s*new\\s+ResourceLocation\\s*\\(\\s*\"([^\"\\n]+\\.obj)\"");

    /** A constant: compiled Pattern is immutable, built once at class initialisation. */
    private static final Pattern ASSIGN_MODEL_PARAM = Pattern.compile(
            "\\b(\\w+)\\s*=\\s*ModelResourceLoader\\.load\\s*\\(\\s*new\\s+ResourceLocation\\s*\\(\\s*(\\w+)\\s*\\)");

    /** A constant: compiled Pattern is immutable, built once at class initialisation. */
    private static final Pattern RENDER_GROUP_CALL = Pattern.compile("(\\w+)\\.(renderOnly|renderPart)\\s*\\(([^)]*)\\)");

    /** A constant: compiled Pattern is immutable, built once at class initialisation. */
    private static final Pattern STRING_LITERAL = Pattern.compile("\"([^\"\\n]*)\"");

    /** A constant: compiled Pattern is immutable, built once at class initialisation. */
    private static final Pattern MRL_LITERAL = Pattern.compile("new\\s+ModelResourceLocation\\s*\\(\\s*\"([^\"\\n]+)\"");

    /** A constant: compiled Pattern is immutable, built once at class initialisation. */
    private static final Pattern HOLDER_FIELD_TOKEN = Pattern.compile("(?:StellurgyItems|LibVulpesItems)\\.(\\w+)");

    /** A constant: compiled Pattern is immutable, built once at class initialisation. */
    private static final Pattern STELLURGY_ITEM_REG = Pattern.compile("StellurgyItems\\.(\\w+)\\.setRegistryName\\(");

    /** A constant: compiled Pattern is immutable, built once at class initialisation. */
    private static final Pattern LIBVULPES_ITEM_REG = Pattern.compile("LibVulpesBlocks\\.registerItem\\(\\s*LibVulpesItems\\.(\\w+)");

    /** A constant: unmodifiable set built once at class initialisation from Forge's built-in recipe factory registrations. */
    private static final Set<String> BUILT_IN_RECIPE_TYPES = Collections.unmodifiableSet(new TreeSet<>(Arrays.asList(
            "minecraft:crafting_shaped", "minecraft:crafting_shapeless", "forge:ore_shaped", "forge:ore_shapeless")));

    private AssetBindingsCheck() {
    }

    /** The four recipe types Forge's {@code CraftingHelper} registers in code (its {@code registerR} set). */
    public static Set<String> builtInRecipeTypes() {
        return BUILT_IN_RECIPE_TYPES;
    }

    /**
     * Strict single-object JSON law: lenient=false (no comments, no unquoted names, no trailing
     * commas), root must be a JSON object, and nothing non-whitespace may follow it. Returns null when
     * satisfied and a non-empty reason when violated.
     */
    public static String singleObjectProblem(String text) {
        List<String> errs = new ArrayList<>();
        readSingleObject(text, errs);
        return errs.isEmpty() ? null : errs.get(0);
    }

    private static JsonObject readSingleObject(String text, List<String> errorsOut) {
        if (text == null) {
            errorsOut.add("strict JSON parse failed: text is null");
            return null;
        }
        JsonReader reader = new JsonReader(new StringReader(text));
        reader.setLenient(false);
        try {
            TypeAdapter<JsonElement> adapter = GSON.getAdapter(JsonElement.class);
            JsonElement el = adapter.read(reader);
            if (el == null || el.isJsonNull() || !el.isJsonObject()) {
                errorsOut.add("JSON root is not an object");
                return null;
            }
            JsonToken next = reader.peek();
            if (next != JsonToken.END_DOCUMENT) {
                errorsOut.add("trailing content after the root JSON object (found " + next + " instead of end of document)");
                return null;
            }
            return el.getAsJsonObject();
        } catch (Exception e) {
            errorsOut.add("strict JSON parse failed or trailing content: " + e.getClass().getSimpleName() + ": " + e.getMessage());
            return null;
        }
    }

    private static String str(JsonObject obj, String key) {
        if (obj == null) {
            return null;
        }
        JsonElement el = obj.get(key);
        if (el != null && el.isJsonPrimitive() && el.getAsJsonPrimitive().isString()) {
            return el.getAsString();
        }
        return null;
    }

    /** Splits a {@code ResourceLocation}-style string into lowercased {domain, path}, default domain {@code minecraft}. */
    private static String[] splitLocation(String s) {
        String low = s.toLowerCase(Locale.ROOT);
        int colon = low.indexOf(':');
        if (colon < 0) {
            return new String[]{"minecraft", low};
        }
        String domain = low.substring(0, colon);
        String path = low.substring(colon + 1);
        return new String[]{domain.isEmpty() ? "minecraft" : domain, path};
    }

    private static String normalizeModelKey(String domain, String modelPathAfterModels) {
        String p = modelPathAfterModels.toLowerCase(Locale.ROOT);
        if (p.startsWith("models/")) {
            p = p.substring("models/".length());
        }
        if (p.endsWith(".json")) {
            p = p.substring(0, p.length() - ".json".length());
        }
        return domain.toLowerCase(Locale.ROOT) + ":" + p;
    }

    /**
     * Canonical model identity {@code <domain>:<model path after models/ without .json>}, e.g.
     * {@code minecraft:block/cube_all} or {@code stellurgy:item/memorycrystal}.
     */
    public static String modelKey(String domain, String modelPathAfterModels) {
        return normalizeModelKey(domain, modelPathAfterModels);
    }

    /** Human-readable label of a canonical model key: {@code <domain>:models/<path>.json}. */
    public static String modelLabel(String modelKey) {
        int colon = modelKey.indexOf(':');
        String domain = modelKey.substring(0, colon);
        String path = modelKey.substring(colon + 1);
        return domain + ":models/" + path + ".json";
    }

    /**
     * In-memory model view: {@code checkedModelJsonByKey} holds the repo's own model JSON texts (the
     * ones judged and reported), {@code referenceModelJsonByKey} holds additional models that only
     * serve as parent/texture targets (vanilla models, never judged as ours), and
     * {@code availableAssets} holds exact-case relative {@code assets/...} paths. Immutable after
     * construction; performs no I/O of its own.
     */
    public static final class ModelIndex {
        private final Map<String, JsonObject> models;
        private final Map<String, String> syntaxErrors;
        private final Set<String> checkedKeys;
        private final Set<String> availableAssets;

        public ModelIndex(Map<String, String> checkedModelJsonByKey,
                          Map<String, String> referenceModelJsonByKey,
                          Set<String> availableAssets) {
            Map<String, JsonObject> all = new TreeMap<>();
            Map<String, String> bad = new TreeMap<>();
            for (Map.Entry<String, String> e : checkedModelJsonByKey.entrySet()) {
                List<String> errs = new ArrayList<>();
                JsonObject obj = readSingleObject(e.getValue(), errs);
                String key = e.getKey().toLowerCase(Locale.ROOT);
                if (obj == null) {
                    bad.put(key, String.join("; ", errs));
                } else {
                    all.put(key, obj);
                }
            }
            for (Map.Entry<String, String> e : referenceModelJsonByKey.entrySet()) {
                String key = e.getKey().toLowerCase(Locale.ROOT);
                if (all.containsKey(key) || bad.containsKey(key)) {
                    continue;
                }
                List<String> errs = new ArrayList<>();
                JsonObject obj = readSingleObject(e.getValue(), errs);
                if (obj != null) {
                    all.put(key, obj);
                }
            }
            this.models = Collections.unmodifiableMap(all);
            this.syntaxErrors = Collections.unmodifiableMap(bad);
            Set<String> keys = new TreeSet<>();
            for (String k : checkedModelJsonByKey.keySet()) {
                keys.add(k.toLowerCase(Locale.ROOT));
            }
            this.checkedKeys = Collections.unmodifiableSet(keys);
            this.availableAssets = Collections.unmodifiableSet(new TreeSet<>(availableAssets));
        }

        /** Canonical keys of the checked (repo-owned) models, sorted. */
        public Set<String> keys() {
            return checkedKeys;
        }

        Set<String> availableAssets() {
            return availableAssets;
        }

        JsonObject model(String key) {
            return models.get(key);
        }

        boolean hasModel(String key) {
            return models.containsKey(key);
        }

        String syntaxError(String key) {
            return syntaxErrors.get(key);
        }
    }

    private static String parentModelKey(JsonObject modelObj) {
        String p = str(modelObj, "parent");
        if (p == null || p.isEmpty()) {
            return null;
        }
        String pl = p.toLowerCase(Locale.ROOT);
        if (pl.startsWith("builtin/")) {
            return null;
        }
        String[] d = splitLocation(pl);
        return d[0] + ":" + d[1];
    }

    /** Resolves a texture reference with the same bookkeep and parent-chain semantics as vanilla ModelBlock. */
    private static final class TextureResolver {
        private final ModelIndex index;
        private final String rootKey;
        private String modelExtKey;

        TextureResolver(ModelIndex index, String rootKey) {
            this.index = index;
            this.rootKey = rootKey;
            this.modelExtKey = "\0none";
        }

        String resolve(String modelKey, String texName) {
            if (texName == null) {
                return "missingno";
            }
            if (!texName.startsWith("#")) {
                return texName;
            }
            if (modelKey.equals(modelExtKey)) {
                return "missingno";
            }
            String s = null;
            JsonObject modelObj = index.model(modelKey);
            if (modelObj != null) {
                JsonElement tmap = modelObj.get("textures");
                if (tmap != null && tmap.isJsonObject()) {
                    JsonElement v = tmap.getAsJsonObject().get(texName.substring(1));
                    if (v != null && v.isJsonPrimitive() && v.getAsJsonPrimitive().isString()) {
                        s = v.getAsString();
                    }
                }
            }
            if (s == null) {
                String pk = parentModelKey(modelObj);
                if (pk != null && index.hasModel(pk)) {
                    s = resolve(pk, texName);
                }
            }
            modelExtKey = modelKey;
            if (s != null && s.startsWith("#")) {
                s = resolve(rootKey, s);
            }
            return s != null && !s.startsWith("#") ? s : "missingno";
        }
    }

    private static String textureAssetPath(String resolvedTexture) {
        String[] d = splitLocation(resolvedTexture);
        return "assets/" + d[0] + "/textures/" + d[1] + ".png";
    }

    private static void collectFaceTextureRefs(JsonElement node, Set<String> refs) {
        if (node == null) {
            return;
        }
        if (node.isJsonObject()) {
            for (Map.Entry<String, JsonElement> e : node.getAsJsonObject().entrySet()) {
                if ("texture".equals(e.getKey()) && e.getValue() != null
                        && e.getValue().isJsonPrimitive() && e.getValue().getAsJsonPrimitive().isString()) {
                    refs.add(e.getValue().getAsString());
                } else {
                    collectFaceTextureRefs(e.getValue(), refs);
                }
            }
        } else if (node.isJsonArray()) {
            for (JsonElement child : node.getAsJsonArray()) {
                collectFaceTextureRefs(child, refs);
            }
        }
    }

    /**
     * Model JSON format and binding law for one model key: strict single-object JSON, acyclic
     * resolvable {@code parent}, existing direct {@code textures} PNG targets, existing resolved
     * face/particle texture PNGs (vanilla {@code missingno} placeholders allowed), and existing
     * {@code overrides[].model} targets. Returns a problem list (empty when sound).
     */
    public static List<String> modelProblems(ModelIndex idx, String modelKey) {
        String key = modelKey.toLowerCase(Locale.ROOT);
        String syntax = idx.syntaxError(key);
        if (syntax != null) {
            return new ArrayList<>(Collections.singletonList("model JSON syntax/single-root: " + syntax));
        }
        JsonObject d = idx.model(key);
        if (d == null) {
            return new ArrayList<>(Collections.singletonList("model not present in index: " + key));
        }
        Set<String> out = new TreeSet<>();
        String p = str(d, "parent");
        if (p != null && !p.isEmpty()) {
            String pk = parentModelKey(d);
            if (pk != null) {
                Set<String> seen = new HashSet<>();
                seen.add(key);
                String cur = pk;
                while (cur != null) {
                    if (!seen.add(cur)) {
                        out.add("parent cycle reaches repeated model " + cur);
                        break;
                    }
                    if (!idx.hasModel(cur)) {
                        out.add("parent model does not resolve to a packaged model JSON: " + cur);
                        break;
                    }
                    cur = parentModelKey(idx.model(cur));
                }
            }
        }
        JsonElement textures = d.get("textures");
        if (textures != null && textures.isJsonObject()) {
            for (Map.Entry<String, JsonElement> e : textures.getAsJsonObject().entrySet()) {
                JsonElement v = e.getValue();
                if (v != null && v.isJsonPrimitive() && v.getAsJsonPrimitive().isString()) {
                    String val = v.getAsString();
                    if (!val.isEmpty() && !val.startsWith("#")) {
                        String assetPath = textureAssetPath(val);
                        if (!idx.availableAssets().contains(assetPath)) {
                            out.add("texture '" + e.getKey() + "' names missing PNG resource: " + val
                                    + " (expected exact-case " + assetPath + ")");
                        }
                    }
                }
            }
        }
        Set<String> refs = new TreeSet<>();
        collectFaceTextureRefs(d, refs);
        if (textures != null && textures.isJsonObject() && textures.getAsJsonObject().has("particle")) {
            refs.add("#particle");
        }
        for (String ref : refs) {
            String withHash = ref.startsWith("#") ? ref : "#" + ref;
            String resolved = new TextureResolver(idx, key).resolve(key, withHash);
            if (!"missingno".equals(resolved)) {
                String assetPath = textureAssetPath(resolved);
                if (!idx.availableAssets().contains(assetPath)) {
                    out.add("face texture reference " + ref + " resolves to missing PNG: " + resolved
                            + " (expected exact-case " + assetPath + ")");
                }
            }
        }
        JsonElement overrides = d.get("overrides");
        if (overrides != null && overrides.isJsonArray()) {
            for (JsonElement o : overrides.getAsJsonArray()) {
                if (o != null && o.isJsonObject()) {
                    String modelRef = str(o.getAsJsonObject(), "model");
                    if (modelRef != null && !modelRef.isEmpty()) {
                        String[] dloc = splitLocation(modelRef);
                        String expected = "assets/" + dloc[0] + "/models/" + dloc[1] + ".json";
                        if (!dloc[1].startsWith("builtin/") && !idx.availableAssets().contains(expected)) {
                            out.add("override model does not exist: " + modelRef + " (expected exact-case " + expected + ")");
                        }
                    }
                }
            }
        }
        return new ArrayList<>(out);
    }

    /** Computes {@link #modelProblems} for every checked model key, keyed by {@link #modelLabel(String)}. */
    public static Map<String, List<String>> modelProblemsByLabel(ModelIndex idx) {
        Map<String, List<String>> out = new TreeMap<>();
        for (String key : idx.keys()) {
            out.put(modelLabel(key), modelProblems(idx, key));
        }
        return out;
    }

    /**
     * Explicit debt ratchet shared by all asset checks: a subject with problems fails unless its key
     * is in {@code knownDebt}; a key in {@code knownDebt} fails when its subject is clean (the fix
     * must delete the debt line), absent from the scanned subjects (stale entry), or carrying a blank
     * reason. Answers sorted problem lines; empty means the corpus and its debt map agree exactly.
     */
    public static List<String> applyDebt(Map<String, List<String>> problemsByKey,
                                         Map<String, String> knownDebt, String kindLabel) {
        Set<String> out = new TreeSet<>();
        for (Map.Entry<String, List<String>> e : problemsByKey.entrySet()) {
            String key = e.getKey();
            List<String> probs = e.getValue();
            boolean bad = probs != null && !probs.isEmpty();
            boolean listed = knownDebt.containsKey(key);
            if (bad && !listed) {
                out.add(kindLabel + " violation: " + key + " -- " + String.join("; ", probs));
            } else if (!bad && listed) {
                out.add(kindLabel + " debt entry no longer violates; delete it from the debt map: " + key);
            }
        }
        for (Map.Entry<String, String> e : knownDebt.entrySet()) {
            String key = e.getKey();
            String reason = e.getValue();
            if (reason == null || reason.trim().isEmpty()) {
                out.add(kindLabel + " debt entry carries an empty reason: " + key);
            }
            if (!problemsByKey.containsKey(key)) {
                out.add(kindLabel + " debt entry names a subject that is no longer scanned; delete or fix it: " + key);
            }
        }
        return new ArrayList<>(out);
    }

    private static void collectModelStrings(JsonElement node, List<String> out) {
        if (node == null) {
            return;
        }
        if (node.isJsonObject()) {
            for (Map.Entry<String, JsonElement> e : node.getAsJsonObject().entrySet()) {
                JsonElement v = e.getValue();
                if ("model".equals(e.getKey()) && v != null && v.isJsonPrimitive() && v.getAsJsonPrimitive().isString()) {
                    out.add(v.getAsString());
                } else if (!"textures".equals(e.getKey())) {
                    collectModelStrings(v, out);
                }
            }
        } else if (node.isJsonArray()) {
            for (JsonElement child : node.getAsJsonArray()) {
                collectModelStrings(child, out);
            }
        }
    }

    /**
     * Blockstate format/binding law: strict single-object JSON and every {@code model} string
     * resolving per Forge's blockstate rule to a packaged block model JSON, an {@code .obj} in an
     * OBJLoader-enabled domain, or Forge's {@code forge:fluid} model. Blockstate {@code textures}
     * maps are deliberately not checked because custom OBJ loaders read non-vanilla keys there.
     */
    public static List<String> blockstateProblems(String label, String jsonText,
                                                  Set<String> availableAssets, Set<String> objEnabledDomains) {
        List<String> parseErrs = new ArrayList<>();
        JsonObject root = readSingleObject(jsonText, parseErrs);
        if (root == null) {
            List<String> out = new ArrayList<>();
            for (String e : parseErrs) {
                out.add(label + ": " + e);
            }
            return out;
        }
        List<String> refs = new ArrayList<>();
        collectModelStrings(root, refs);
        Set<String> out = new TreeSet<>();
        for (String m : refs) {
            String[] dl = splitLocation(m);
            String md = dl[0];
            String mp = dl[1];
            String actual = "models/block/" + mp;
            if ("forge".equals(md) && "fluid".equals(mp)) {
                continue;
            }
            if (actual.endsWith(".obj")) {
                String assetPath = "assets/" + md + "/" + actual;
                if (!objEnabledDomains.contains(md) || !availableAssets.contains(assetPath)) {
                    out.add(label + ": .obj blockstate model not loadable: " + m + " (domain OBJ-enabled="
                            + objEnabledDomains.contains(md) + ", exact-case asset " + assetPath + " present="
                            + availableAssets.contains(assetPath) + ")");
                }
            } else {
                String assetPath = "assets/" + md + "/" + actual + ".json";
                if (!availableAssets.contains(assetPath)) {
                    out.add(label + ": blockstate model JSON missing: " + m + " (expected exact-case " + assetPath + ")");
                }
            }
        }
        return new ArrayList<>(out);
    }

    /**
     * Group names a {@code WavefrontObject} parse produces from OBJ text, lowercased for case-insensitive
     * comparison: each raw line is whitespace-collapsed and trimmed as its reader does
     * ({@code replaceAll("\\s+", " ").trim()}), {@code o }/{@code g } lines matching its group-line
     * pattern contribute the text after the first space, and the implicit {@code Default} group exists
     * when faces precede any opened group.
     */
    public static Set<String> objGroups(String objText) {
        Set<String> out = new TreeSet<>();
        boolean groupOpen = false;
        for (String raw : objText.split("\n", -1)) {
            String line = raw.replaceAll("\\s+", " ").trim();
            if (GROUP_LINE.matcher(line).matches()) {
                String name = line.substring(line.indexOf(' ') + 1);
                if (!name.isEmpty()) {
                    out.add(name.toLowerCase(Locale.ROOT));
                    groupOpen = true;
                }
            } else if (line.startsWith("f ") && !groupOpen) {
                out.add("default");
            }
        }
        return out;
    }

    /** One literal {@code renderOnly}/{@code renderPart} group argument at a source location, bound to its receiver's model. */
    public static final class GroupCall {
        public final String fileLabel;
        public final String method;
        /** Canonical {@code domain:path.obj} (lowercased), or null when the receiver does not bind to one .obj. */
        public final String objId;
        public final String groupName;
        public final int line;

        public GroupCall(String fileLabel, String method, String objId, String groupName, int line) {
            this.fileLabel = fileLabel;
            this.method = method;
            this.objId = objId;
            this.groupName = groupName;
            this.line = line;
        }
    }

    /**
     * Strips Java line and block comments outside string and character literals, replacing comment
     * characters with spaces and keeping newlines so reported line numbers stay those of the file.
     */
    public static String stripJavaComments(String src) {
        StringBuilder out = new StringBuilder(src.length());
        int i = 0;
        int n = src.length();
        while (i < n) {
            char c = src.charAt(i);
            char next = i + 1 < n ? src.charAt(i + 1) : '\0';
            if (c == '"' || c == '\'') {
                char quote = c;
                out.append(c);
                i++;
                while (i < n) {
                    char q = src.charAt(i);
                    out.append(q);
                    i++;
                    if (q == '\\' && i < n) {
                        out.append(src.charAt(i));
                        i++;
                    } else if (q == quote) {
                        break;
                    }
                }
            } else if (c == '/' && next == '/') {
                while (i < n && src.charAt(i) != '\n') {
                    out.append(' ');
                    i++;
                }
            } else if (c == '/' && next == '*') {
                out.append(' ').append(' ');
                i += 2;
                while (i < n) {
                    if (src.charAt(i) == '*' && i + 1 < n && src.charAt(i + 1) == '/') {
                        out.append(' ').append(' ');
                        i += 2;
                        break;
                    }
                    out.append(src.charAt(i) == '\n' ? '\n' : ' ');
                    i++;
                }
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    /** Balanced-parenthesis argument texts of every call of {@code callPrefix} (e.g. {@code "new Foo"} or a method name). */
    private static List<String> callArgumentTexts(String src, String callPrefix, boolean methodNameOnly) {
        List<String> out = new ArrayList<>();
        int pos = 0;
        int len = callPrefix.length();
        while (pos < src.length()) {
            int i = src.indexOf(callPrefix, pos);
            if (i < 0) {
                break;
            }
            boolean boundaryOk = i == 0 || (!Character.isLetterOrDigit(src.charAt(i - 1)) && src.charAt(i - 1) != '_');
            if (methodNameOnly && boundaryOk && !isCallSiteRatherThanDeclaration(src, i)) {
                boundaryOk = false;
            }
            int j = i + len;
            while (j < src.length() && Character.isWhitespace(src.charAt(j))) {
                j++;
            }
            if (boundaryOk && j < src.length() && src.charAt(j) == '(') {
                int end = matchingCloseParen(src, j);
                if (end > j) {
                    out.add(src.substring(j + 1, end));
                    pos = end + 1;
                    continue;
                }
            }
            pos = i + Math.max(1, len);
        }
        return out;
    }

    /** A method declaration has a return type token right before its name; a call has {@code .}, whitespace after a brace/semicolon, or nothing. */
    private static boolean isCallSiteRatherThanDeclaration(String src, int nameStart) {
        int j = nameStart - 1;
        while (j >= 0 && (src.charAt(j) == ' ' || src.charAt(j) == '\t')) {
            j--;
        }
        if (j < 0 || src.charAt(j) == '.' || src.charAt(j) == '\n' || src.charAt(j) == '\r') {
            return true;
        }
        char c = src.charAt(j);
        return c == '{' || c == ';' || c == '(' || c == ')' || c == ',' || c == '>';
    }

    private static int matchingCloseParen(String src, int openParen) {
        int depth = 0;
        boolean inStr = false;
        int n = src.length();
        for (int k = openParen; k < n; k++) {
            char c = src.charAt(k);
            if (inStr) {
                if (c == '\\') {
                    k++;
                } else if (c == '"') {
                    inStr = false;
                }
            } else if (c == '"') {
                inStr = true;
            } else if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
                if (depth == 0) {
                    return k;
                }
            }
        }
        return -1;
    }

    private static String firstTopLevelArgument(String args) {
        int depth = 0;
        boolean inStr = false;
        for (int i = 0; i < args.length(); i++) {
            char c = args.charAt(i);
            if (inStr) {
                if (c == '\\') {
                    i++;
                } else if (c == '"') {
                    inStr = false;
                }
            } else if (c == '"') {
                inStr = true;
            } else if (c == '(' || c == '<' || c == '[') {
                depth++;
            } else if (c == ')' || c == '>' || c == ']') {
                depth--;
            } else if (c == ',' && depth == 0) {
                return args.substring(0, i).trim();
            }
        }
        return args.trim();
    }

    /**
     * Extracts every literal group name passed to {@code receiver.renderOnly(...)} or
     * {@code receiver.renderPart(...)} and binds it to the single {@code .obj} assigned to that receiver
     * variable in its file (literal assignment, or a constructor-parameter model whose constructor is
     * invoked with one distinct {@code .obj} literal across the codebase). A receiver bound to zero or
     * more than one model yields {@link GroupCall#objId} null so it is refused rather than skipped.
     */
    public static List<GroupCall> extractRendererGroupCalls(Map<String, String> javaSourcesByRelPath) {
        Map<String, String> clean = new TreeMap<>();
        for (Map.Entry<String, String> e : javaSourcesByRelPath.entrySet()) {
            clean.put(e.getKey(), stripJavaComments(e.getValue()));
        }
        List<GroupCall> out = new ArrayList<>();
        for (Map.Entry<String, String> e : clean.entrySet()) {
            String fileRel = e.getKey();
            String src = e.getValue();
            String simpleName = fileRel.substring(fileRel.lastIndexOf('/') + 1);
            if (simpleName.endsWith(".java")) {
                simpleName = simpleName.substring(0, simpleName.length() - 5);
            }
            Map<String, Set<String>> varModels = new TreeMap<>();
            Matcher am = ASSIGN_MODEL_LITERAL.matcher(src);
            while (am.find()) {
                Set<String> ids = varModels.get(am.group(1));
                if (ids == null) {
                    ids = new TreeSet<>();
                    varModels.put(am.group(1), ids);
                }
                String[] dl = splitLocation(am.group(2));
                ids.add(dl[0] + ":" + dl[1]);
            }
            Matcher pm = ASSIGN_MODEL_PARAM.matcher(src);
            while (pm.find()) {
                String var = pm.group(1);
                if (varModels.containsKey(var)) {
                    continue;
                }
                Set<String> ctorObjs = new TreeSet<>();
                for (String other : clean.values()) {
                    for (String args : callArgumentTexts(other, "new " + simpleName, false)) {
                        Matcher olm = Pattern.compile("\"([^\"\\n]+\\.obj)\"").matcher(args);
                        while (olm.find()) {
                            String[] dl = splitLocation(olm.group(1));
                            ctorObjs.add(dl[0] + ":" + dl[1]);
                        }
                    }
                }
                varModels.put(var, ctorObjs);
            }
            Matcher cm = RENDER_GROUP_CALL.matcher(src);
            while (cm.find()) {
                String var = cm.group(1);
                String method = cm.group(2);
                Set<String> ids = varModels.get(var);
                String objId = ids != null && ids.size() == 1 ? ids.iterator().next() : null;
                int line = 1;
                for (int i = 0; i < cm.start(); i++) {
                    if (src.charAt(i) == '\n') {
                        line++;
                    }
                }
                Matcher sm = STRING_LITERAL.matcher(cm.group(3));
                while (sm.find()) {
                    out.add(new GroupCall(fileRel, method, objId, sm.group(1), line));
                }
            }
        }
        return out;
    }

    /**
     * Group selector law: each literal group argument names a group of its bound {@code .obj}, and no
     * literal call sits on a receiver that cannot be bound to exactly one packaged {@code .obj}.
     */
    public static List<String> renderGroupCallProblems(List<GroupCall> calls,
                                                       Map<String, Set<String>> objGroupsById) {
        Set<String> out = new TreeSet<>();
        for (GroupCall c : calls) {
            if (c.objId == null) {
                out.add(c.fileLabel + ":" + c.line + " " + c.method + "(\"" + c.groupName
                        + "\") receiver does not bind to exactly one .obj model");
                continue;
            }
            Set<String> groups = objGroupsById.get(c.objId);
            if (groups == null) {
                out.add(c.fileLabel + ":" + c.line + " " + c.method + " targets missing .obj model " + c.objId);
            } else if (!groups.contains(c.groupName.toLowerCase(Locale.ROOT))) {
                Set<String> sortedGroups = new TreeSet<>(groups);
                out.add(c.fileLabel + ":" + c.line + " " + c.method + "(\"" + c.groupName
                        + "\") names no group of " + c.objId + "; present groups: " + sortedGroups);
            }
        }
        return new ArrayList<>(out);
    }

    /** All {@code new ResourceLocation("<...>.obj")} string literals across Java sources, sorted and deduplicated. */
    public static List<String> resourceObjLiterals(Map<String, String> javaSourcesByRelPath) {
        Set<String> out = new TreeSet<>();
        for (String src : javaSourcesByRelPath.values()) {
            Matcher m = RESOURCE_OBJ_LITERAL.matcher(stripJavaComments(src));
            while (m.find()) {
                out.add(m.group(1));
            }
        }
        return new ArrayList<>(out);
    }

    /** Every extracted {@code .obj} {@code ResourceLocation} literal must exist at its lowercased packaged path. */
    public static List<String> objLiteralProblems(List<String> objLiterals, Set<String> availableAssets) {
        Set<String> out = new TreeSet<>();
        for (String lit : objLiterals) {
            String[] dl = splitLocation(lit);
            String assetPath = "assets/" + dl[0] + "/" + dl[1];
            if (!availableAssets.contains(assetPath)) {
                out.add(".obj literal does not resolve to an exact-case packaged asset: " + lit
                        + " (expected " + assetPath + ")");
            }
        }
        return new ArrayList<>(out);
    }

    /**
     * Explicit-domain {@code "<domain>:textures/...png|jpg"} string literals in Java code: maps each
     * distinct literal to its problem list (empty when the exact-case packaged file exists). Bare
     * domainless {@code textures/...} literals are left out because helper classes supply their own
     * domain before building a {@code ResourceLocation}.
     */
    public static Map<String, List<String>> javaTextureProblemsByLiteral(Map<String, String> javaSourcesByRelPath,
                                                                         Set<String> availableAssets) {
        Map<String, List<String>> out = new TreeMap<>();
        for (String src : javaSourcesByRelPath.values()) {
            Matcher m = TEXTURE_LITERAL.matcher(stripJavaComments(src));
            while (m.find()) {
                String lit = m.group(1);
                String[] dl = splitLocation(lit);
                String assetPath = "assets/" + dl[0] + "/" + dl[1];
                List<String> probs = new ArrayList<>();
                if (!availableAssets.contains(assetPath)) {
                    probs.add("texture literal names a non-existent exact-case packaged PNG/JPG: " + lit
                            + " (expected " + assetPath + ")");
                }
                out.put(lit, probs);
            }
        }
        return out;
    }

    /** Fields of {@code StellurgyItems} registered with {@code setRegistryName(...)} in the mod's item registration source. */
    public static Set<String> stellurgyRegisteredItemFields(String stellurgyJava) {
        Set<String> out = new TreeSet<>();
        Matcher m = STELLURGY_ITEM_REG.matcher(stripJavaComments(stellurgyJava));
        while (m.find()) {
            out.add(m.group(1));
        }
        return out;
    }

    /** Fields of {@code LibVulpesItems} passed to {@code LibVulpesBlocks.registerItem(...)} in LibVulpes item registration. */
    public static Set<String> libVulpesRegisteredItemFields(String libVulpesJava) {
        Set<String> out = new TreeSet<>();
        Matcher m = LIBVULPES_ITEM_REG.matcher(stripJavaComments(libVulpesJava));
        while (m.find()) {
            out.add(m.group(1));
        }
        return out;
    }

    /**
     * Holder item fields ({@code StellurgyItems.<f>} or {@code LibVulpesItems.<f>}) named in the first
     * (item) argument of a {@code setCustomModelResourceLocation} or {@code setCustomMeshDefinition}
     * call across Java sources. That mirrors Forge's {@code ModelLoader.onRegisterItems}, which only
     * fills {@code ItemModelMesher} from those two collections.
     */
    public static Set<String> modelBoundHolderFields(Map<String, String> javaSourcesByRelPath) {
        Set<String> out = new TreeSet<>();
        for (String raw : javaSourcesByRelPath.values()) {
            String src = stripJavaComments(raw);
            for (String method : Arrays.asList("setCustomModelResourceLocation", "setCustomMeshDefinition")) {
                for (String args : callArgumentTexts(src, method, true)) {
                    Matcher m = HOLDER_FIELD_TOKEN.matcher(firstTopLevelArgument(args));
                    while (m.find()) {
                        out.add(m.group(1));
                    }
                }
            }
        }
        return out;
    }

    /** Maps each registered holder item field to its problem list: empty when model-bound, non-empty when unbound. */
    public static Map<String, List<String>> itemUnboundProblems(Set<String> registeredFields, Set<String> boundFields) {
        Map<String, List<String>> out = new TreeMap<>();
        for (String f : registeredFields) {
            List<String> probs = new ArrayList<>();
            if (!boundFields.contains(f)) {
                probs.add("registered item field " + f + " has no ModelLoader model binding; ItemModelMesher "
                        + "falls back to the missing model even if a models/item file exists on disk");
            }
            out.put(f, probs);
        }
        return out;
    }

    /**
     * Every literal {@code new ModelResourceLocation("<path>")} inside a
     * {@code setCustomModelResourceLocation} call must map, after {@code #variant} strip and
     * lowercasing, to an exact-case {@code assets/<domain>/models/item/<path>.json}. Returns all
     * distinct literals mapped to their problem lists (empty when present).
     */
    public static Map<String, List<String>> modelLocationTargetProblems(Map<String, String> javaSourcesByRelPath,
                                                                        Set<String> availableAssets) {
        Map<String, List<String>> out = new TreeMap<>();
        for (String raw : javaSourcesByRelPath.values()) {
            String src = stripJavaComments(raw);
            for (String args : callArgumentTexts(src, "setCustomModelResourceLocation", true)) {
                Matcher m = MRL_LITERAL.matcher(args);
                while (m.find()) {
                    String lit = m.group(1);
                    String base = lit.replaceAll("#.*", "");
                    String[] dl = splitLocation(base);
                    String assetPath = "assets/" + dl[0] + "/models/item/" + dl[1] + ".json";
                    List<String> probs = new ArrayList<>();
                    if (!availableAssets.contains(assetPath)) {
                        probs.add("ModelResourceLocation literal names no exact-case models/item JSON: " + lit
                                + " (expected " + assetPath + ")");
                    }
                    out.put(lit, probs);
                }
            }
        }
        return out;
    }

    /**
     * Recipe JSON law for one recipe file: strict single-object JSON, a non-empty {@code type} whose
     * full id ({@code <folderDomain>:} prepended when no colon) is in {@code knownFullTypes};
     * {@code minecraft:crafting_shaped} obeys Forge's row/column (1..3), width-uniformity and key
     * bijection rules plus non-empty {@code result.item}; {@code minecraft:crafting_shapeless} has 1..9
     * ingredients plus {@code result.item}; machine factory types in {@code machineFullTypes} carry
     * numeric {@code time} and {@code energy}. Stated limit: does not prove OreDictionary names
     * resolve, item registry names exist, or FML-time recipe execution succeeds.
     */
    public static List<String> recipeProblems(String folderDomain, String jsonText,
                                              Set<String> knownFullTypes, Set<String> machineFullTypes) {
        List<String> parseErrs = new ArrayList<>();
        JsonObject d = readSingleObject(jsonText, parseErrs);
        if (d == null) {
            List<String> out = new ArrayList<>();
            for (String e : parseErrs) {
                out.add("recipe file format: " + e);
            }
            return out;
        }
        List<String> out = new ArrayList<>();
        String type = str(d, "type");
        if (type == null || type.isEmpty()) {
            out.add("recipe type must be a non-empty string");
            return out;
        }
        String tl = type.toLowerCase(Locale.ROOT);
        String fd = folderDomain.toLowerCase(Locale.ROOT);
        String full = tl.indexOf(':') >= 0 ? tl : (fd + ":" + tl);
        if (!knownFullTypes.contains(full)) {
            out.add("recipe type is not a built-in or _factories.json recipe type: " + full);
        }
        if ("minecraft:crafting_shaped".equals(full)) {
            JsonElement patEl = d.get("pattern");
            List<String> rows = new ArrayList<>();
            if (patEl != null && patEl.isJsonArray()) {
                for (JsonElement r : patEl.getAsJsonArray()) {
                    if (r != null && r.isJsonPrimitive() && r.getAsJsonPrimitive().isString()) {
                        rows.add(r.getAsString());
                    } else {
                        rows.add(null);
                    }
                }
            }
            if (rows.isEmpty() || rows.size() > 3 || rows.contains(null)) {
                out.add("shaped pattern must have 1..3 string rows");
            } else {
                int w = rows.get(0).length();
                boolean widthOk = w >= 1 && w <= 3;
                for (String row : rows) {
                    if (row.length() != w || row.length() < 1 || row.length() > 3) {
                        widthOk = false;
                    }
                }
                if (!widthOk) {
                    out.add("shaped pattern rows must all have the same width of 1..3 characters: " + rows);
                }
            }
            JsonElement keyEl = d.get("key");
            Set<String> keySet = new TreeSet<>();
            if (keyEl != null && keyEl.isJsonObject()) {
                for (Map.Entry<String, JsonElement> e : keyEl.getAsJsonObject().entrySet()) {
                    keySet.add(e.getKey());
                    if (e.getKey().length() != 1 || " ".equals(e.getKey())) {
                        out.add("shaped key entry must be one non-space character: '" + e.getKey() + "'");
                    }
                }
            } else {
                out.add("shaped key must be a JSON object");
            }
            if (!rows.isEmpty() && !rows.contains(null)) {
                Set<String> used = new TreeSet<>();
                for (String row : rows) {
                    for (int i = 0; i < row.length(); i++) {
                        char c = row.charAt(i);
                        if (c != ' ') {
                            used.add(String.valueOf(c));
                        }
                    }
                }
                Set<String> missingInKey = new TreeSet<>(used);
                missingInKey.removeAll(keySet);
                Set<String> unusedInPattern = new TreeSet<>(keySet);
                unusedInPattern.removeAll(used);
                if (!missingInKey.isEmpty() || !unusedInPattern.isEmpty()) {
                    out.add("shaped pattern/key symbol mismatch: symbols missing from key=" + missingInKey
                            + ", keys unused by pattern=" + unusedInPattern);
                }
            }
            checkResultItem(d, out);
        } else if ("minecraft:crafting_shapeless".equals(full)) {
            JsonElement ingEl = d.get("ingredients");
            if (ingEl == null || !ingEl.isJsonArray()) {
                out.add("shapeless ingredients must be a JSON array of 1..9 entries");
            } else {
                int n = ingEl.getAsJsonArray().size();
                if (n < 1 || n > 9) {
                    out.add("shapeless ingredients must have 1..9 entries, found " + n);
                }
            }
            checkResultItem(d, out);
        }
        if (machineFullTypes.contains(full)) {
            for (String req : Arrays.asList("time", "energy")) {
                JsonElement v = d.get(req);
                if (v == null || !v.isJsonPrimitive() || !v.getAsJsonPrimitive().isNumber()) {
                    out.add("machine recipe requires numeric '" + req + "'");
                }
            }
        }
        return out;
    }

    private static void checkResultItem(JsonObject d, List<String> out) {
        JsonElement res = d.get("result");
        String item = res != null && res.isJsonObject() ? str(res.getAsJsonObject(), "item") : null;
        if (item == null || item.isEmpty()) {
            out.add("recipe result must be an object with a non-empty string 'item'");
        }
    }

    /**
     * Checks an {@code _factories.json} text: strict single-object JSON and, when {@code "recipes"} is
     * present, an object mapping short ids to class-name strings where each class has an entry in
     * {@code classSourcesByFqn} (caller supplies production Java source by FQN, omitting missing
     * files) and its source names {@code RecipeMachineFactory} or {@code IRecipeFactory}.
     */
    public static List<String> factoriesProblems(String folderDomain, String jsonText,
                                                 Map<String, String> classSourcesByFqn) {
        List<String> parseErrs = new ArrayList<>();
        JsonObject root = readSingleObject(jsonText, parseErrs);
        if (root == null) {
            List<String> out = new ArrayList<>();
            for (String e : parseErrs) {
                out.add("_factories.json format: " + e);
            }
            return out;
        }
        List<String> out = new ArrayList<>();
        JsonElement rec = root.get("recipes");
        if (rec == null) {
            return out;
        }
        if (!rec.isJsonObject()) {
            out.add("_factories.json 'recipes' must be a JSON object");
            return out;
        }
        for (Map.Entry<String, JsonElement> e : rec.getAsJsonObject().entrySet()) {
            String key = e.getKey();
            JsonElement v = e.getValue();
            if (v == null || !v.isJsonPrimitive() || !v.getAsJsonPrimitive().isString()
                    || v.getAsString().isEmpty()) {
                out.add("_factories.json recipes['" + key + "'] must be a non-empty factory class name string");
                continue;
            }
            String fqn = v.getAsString();
            String src = classSourcesByFqn.get(fqn);
            if (src == null) {
                out.add("_factories.json factory class has no production .java file: " + fqn);
            } else if (!src.contains("RecipeMachineFactory") && !src.contains("IRecipeFactory")) {
                out.add("_factories.json class is not a recipe factory (no RecipeMachineFactory/IRecipeFactory): " + fqn);
            }
        }
        return out;
    }

    /** Full lowercased recipe {@code type} ids ({@code <domain>:<id>}) declared in an {@code _factories.json} {@code recipes} map. */
    public static Set<String> factoryRecipeFullTypes(String folderDomain, String factoriesJsonText) {
        List<String> errs = new ArrayList<>();
        JsonObject root = readSingleObject(factoriesJsonText, errs);
        Set<String> out = new TreeSet<>();
        if (root == null) {
            return out;
        }
        JsonElement rec = root.get("recipes");
        if (rec == null || !rec.isJsonObject()) {
            return out;
        }
        String fd = folderDomain.toLowerCase(Locale.ROOT);
        for (Map.Entry<String, JsonElement> en : rec.getAsJsonObject().entrySet()) {
            out.add(fd + ":" + en.getKey().toLowerCase(Locale.ROOT));
        }
        return out;
    }

    /**
     * Supplies text of a packaged asset ({@code assets/...}) to pure checks that must read child
     * model, {@code .obj} or {@code .mtl} contents. The checker never touches files itself; returns
     * {@code null} when the asset cannot be read.
     */
    public interface AssetTextSource {
        String textOf(String assetRelPath);
    }

    /**
     * Variant-resolution and variant-texture law for one {@code blockstates/*.json} file, mirroring
     * {@code BlockStateLoader}, {@code ForgeBlockStateV1}, vanilla {@code ModelBlockDefinition} and
     * {@code WeightedRandomModel}/{@code ForgeVariant} child loading:
     * <ul>
     *   <li>one strict JSON object; Forge-1 {@code variants} object present; vanilla files rejected by
     *       {@code ModelBlockDefinition} (neither non-empty {@code variants} nor non-empty
     *       {@code multipart}) refused;</li>
     *   <li>Forge-1 {@code variants} entry values parse without throwing: no empty {@code {}}
     *       ({@code NoSuchElementException} on the first entry), no non-object inner condensed values,
     *       no empty arrays, and no nested object treated as a single Variant whose keys Forge drops
     *       (miswritten condensed map such as {@code "facing": {"down": [{}]}});</li>
     *   <li>{@code mapVariants} expansion (sorted condensed permutations, {@code specified} override
     *       and inheritance, then {@code defaults} sync and one-hop {@code #texture} map references)
     *       matches {@code ForgeBlockStateV1.Deserializer};</li>
     *   <li>every resolved variant model is non-missing and loads (existing block model JSON or an
     *       {@code .obj} in an OBJLoader domain; {@code forge:fluid} is the fluid loader target), and
     *       every non-{@code #} texture sprite the loaded model requests (vanilla
     *       {@code retexture} + {@code getTextures()}, or {@code OBJModel} {@code .mtl} materials after
     *       {@code makeLibWithReplacements}) exists as a packaged {@code .png}.</li>
     * </ul>
     * Submodel part inner {@code model} strings and model JSON {@code parent}/{@code textures} laws
     * remain covered by {@link #blockstateProblems} and {@link #modelProblems}. Does not compute
     * block {@code IBlockState} sets or render appearance.
     */
    public static List<String> blockstateVariantProblems(String label, String jsonText,
                                                         Set<String> availableAssets,
                                                         Set<String> objEnabledDomains,
                                                         AssetTextSource texts) {
        List<String> parseErrs = new ArrayList<>();
        JsonObject root = readSingleObject(jsonText, parseErrs);
        Set<String> out = new TreeSet<>();
        if (root == null) {
            for (String e : parseErrs) {
                out.add(label + ": " + e);
            }
            return new ArrayList<>(out);
        }
        Set<String> variantKeysAllowed = forgeVariantFieldNames();
        VariantTable table = expandBlockstateVariants(root, label, variantKeysAllowed, true);

        for (String e : table.problems) {
            out.add(label + ": " + e);
        }
        for (Map.Entry<String, List<BsVariant>> en : table.variants.entrySet()) {
            String key = en.getKey();
            for (BsVariant v : en.getValue()) {
                if (v.model == null || "builtin".equals(splitLocation(v.model)[0])) {
                    if (!v.hasParts) {
                        out.add(label + ": variant '" + key + "' resolves to missing model (no model on the variant or in defaults)");
                    }
                    continue;
                }
                String[] ml = splitLocation(v.model);
                String md = ml[0];
                String locPath = ml[1];
                String actualPath = locPath.startsWith("builtin/") ? locPath : "models/" + locPath;

                if ("forge".equals(md) && ("fluid".equals(actualPath) || "models/block/fluid".equals(actualPath)
                        || "models/item/fluid".equals(actualPath))) {
                    // ModelFluid.FluidLoader returns ModelFluid whose getTextures() come from the Fluid,
                    // not from blockstate variant textures.
                    continue;
                }

                if (actualPath.endsWith(".obj")) {
                    checkObjVariantChild(label, key, md, actualPath, v.textures, availableAssets,
                            objEnabledDomains, texts, out);
                } else {
                    String modelAsset = "assets/" + md + "/" + actualPath + ".json";
                    if (!availableAssets.contains(modelAsset)) {
                        out.add(label + ": variant '" + key + "' model JSON missing: " + v.model
                                + " (expected exact-case " + modelAsset + ")");
                        continue;
                    }
                    if (texts != null) {
                        String modelText = texts.textOf(modelAsset);
                        List<String> mErrs = new ArrayList<>();
                        JsonObject modelObj = modelText == null ? null : readSingleObject(modelText, mErrs);
                        if (modelObj == null) {
                            out.add(label + ": variant '" + key + "' referenced model JSON unreadable: " + modelAsset);
                        } else {
                            Map<String, String> modelTex = stringMap(modelObj.get("textures"));
                            Map<String, String> newTex = new LinkedHashMap<>(modelTex);
                            if (!v.textures.isEmpty()) {
                                // VanillaModelWrapper.retexture (ModelLoader.java:519-571)
                                for (Map.Entry<String, String> te : v.textures.entrySet()) {
                                    if ("".equals(te.getValue())) {
                                        newTex.remove(te.getKey());
                                    } else {
                                        newTex.put(te.getKey(), te.getValue());
                                    }
                                }
                                Map<String, String> remapped = new TreeMap<>();
                                for (Map.Entry<String, String> ne : newTex.entrySet()) {
                                    String val = ne.getValue();
                                    if (val != null && val.startsWith("#")) {
                                        String k = val.substring(1);
                                        if (newTex.containsKey(k)) {
                                            remapped.put(ne.getKey(), newTex.get(k));
                                        }
                                    }
                                }
                                newTex.putAll(remapped);
                            }
                            Set<String> reportedTex = new TreeSet<>();
                            for (Map.Entry<String, String> ne : newTex.entrySet()) {
                                if (!v.textures.containsKey(ne.getKey())) {
                                    continue; // model's own textures are judged by modelProblems
                                }
                                String s = ne.getValue();
                                if (s == null || s.isEmpty() || s.startsWith("#") || !reportedTex.add(s)) {
                                    continue;
                                }
                                String[] d = splitLocation(s);
                                String texAsset = "assets/" + d[0] + "/textures/" + d[1] + ".png";
                                if (!availableAssets.contains(texAsset)) {
                                    out.add(label + ": variant '" + key + "' texture '" + s
                                            + "' names no packaged PNG (expected " + texAsset + ")");
                                }
                            }
                        }
                    }
                }
            }
        }
        return new ArrayList<>(out);
    }

    /**
     * Required model variant keys (as {@code ModelResourceLocation.getVariant()} lowercased strings
     * from an {@code IStateMapper} or fluid mesh registration) must be present in the blockstate's
     * expanded {@code mapVariants}, unless {@code allowMultipart} is true and the blockstate carries a
     * non-empty vanilla {@code multipart} section (which {@code VariantLoader} falls back to).
     */
    public static List<String> missingVariantKeysProblems(String label, String jsonText,
                                                          Set<String> requiredVariantKeys,
                                                          boolean allowMultipart) {
        List<String> parseErrs = new ArrayList<>();
        JsonObject root = readSingleObject(jsonText, parseErrs);
        Set<String> out = new TreeSet<>();
        if (root == null) {
            for (String e : parseErrs) {
                out.add(label + ": " + e);
            }
            return new ArrayList<>(out);
        }
        VariantTable table = expandBlockstateVariants(root, label, forgeVariantFieldNames(), false);
        for (String req : requiredVariantKeys) {
            String rk = req.toLowerCase(Locale.ROOT);
            if (!table.variants.containsKey(rk)) {
                if (allowMultipart && table.usableMultipart) {
                    continue;
                }
                out.add(label + ": required variant '" + rk + "' missing from expanded blockstate variants ("
                        + table.variants.size() + " keys present)");
            }
        }
        return new ArrayList<>(out);
    }

    /**
     * Required variant keys per blockstate location ({@code domain:path}, e.g. {@code stellurgy:fluid})
     * produced by the fluid model binding: {@code registerFluidModel(... StellurgyBlocks.<field>)}
     * calls in the client proxy mapped through the block's {@code StellurgyFluids.<fluidField>}
     * constructor to its {@code new Fluid("<name>", ...)} name. The variant string is
     * {@code <name>} lowercased, because {@code FluidStateMapper} returns
     * {@code new ModelResourceLocation("<domain>:fluid", fluid.getName())} for every block state.
     */
    public static Map<String, Set<String>> fluidModelRequiredVariants(String clientProxyJava,
                                                                      String stellurgyJava) {
        Map<String, Set<String>> out = new TreeMap<>();
        Map<String, String> blockFieldToFluidName = new TreeMap<>();

        String st = stripJavaComments(stellurgyJava);
        Pattern blockAssign = Pattern.compile(
                "StellurgyBlocks\\.(\\w+)\\s*=\\s*new\\s+\\w+\\s*\\(\\s*StellurgyFluids\\.(\\w+)\\s*,");
        Matcher bm = blockAssign.matcher(st);
        Map<String, String> blockToFluidField = new TreeMap<>();
        while (bm.find()) {
            blockToFluidField.put(bm.group(1), bm.group(2));
        }
        Pattern fluidAssign = Pattern.compile(
                "StellurgyFluids\\.(\\w+)\\s*=\\s*new\\s+Fluid\\s*\\(\\s*\"([^\"]+)\"");
        Matcher fm = fluidAssign.matcher(st);
        Map<String, String> fluidFieldToName = new TreeMap<>();
        while (fm.find()) {
            fluidFieldToName.put(fm.group(1), fm.group(2));
        }
        for (Map.Entry<String, String> e : blockToFluidField.entrySet()) {
            String fname = fluidFieldToName.get(e.getValue());
            if (fname != null) {
                blockFieldToFluidName.put(e.getKey(), fname);
            }
        }

        String cp = stripJavaComments(clientProxyJava);
        Matcher rm = Pattern.compile("registerFluidModel\\s*\\(\\s*\\(IFluidBlock\\)\\s*StellurgyBlocks\\.(\\w+)\\s*\\)")
                .matcher(cp);
        Set<String> targetMrlBase = new TreeSet<>();
        Matcher baseM = Pattern.compile("new\\s+ModelResourceLocation\\s*\\(\\s*\"([^\"]+)\"\\s*,\\s*fluidBlock\\.getFluid\\(\\)\\.getName\\(\\)\\s*\\)")
                .matcher(cp);
        while (baseM.find()) {
            targetMrlBase.add(baseM.group(1));
        }
        while (rm.find()) {
            String fname = blockFieldToFluidName.get(rm.group(1));
            if (fname == null) {
                continue;
            }
            for (String base : targetMrlBase) {
                String[] dl = splitLocation(base);
                String bsLoc = dl[0] + ":" + dl[1];
                Set<String> set = out.get(bsLoc);
                if (set == null) {
                    set = new TreeSet<>();
                    out.put(bsLoc, set);
                }
                set.add(fname.toLowerCase(Locale.ROOT));
            }
        }
        return out;
    }

    private static Set<String> forgeVariantFieldNames() {
        return new HashSet<>(Arrays.asList("model", "textures", "x", "y", "transform", "uvlock",
                "smooth_lighting", "gui3d", "weight", "submodel", "custom"));
    }

    private static final class BsVariant {
        String model;
        boolean modelSet;
        Map<String, String> textures = new LinkedHashMap<>();
        boolean hasParts;

        BsVariant copy() {
            BsVariant c = new BsVariant();
            c.model = model;
            c.modelSet = modelSet;
            c.textures = new LinkedHashMap<>(textures);
            c.hasParts = hasParts;
            return c;
        }
    }

    private static BsVariant syncBsVariant(BsVariant child, BsVariant parent) {
        if (parent == null) {
            return child;
        }
        if (!child.modelSet) {
            child.model = parent.model;
            child.modelSet = parent.modelSet;
        }
        for (Map.Entry<String, String> e : parent.textures.entrySet()) {
            if (!child.textures.containsKey(e.getKey())) {
                child.textures.put(e.getKey(), e.getValue());
            }
        }
        child.hasParts = child.hasParts || parent.hasParts;
        return child;
    }

    private static final class VariantTable {
        final Map<String, List<BsVariant>> variants = new LinkedHashMap<>();
        final List<String> problems = new ArrayList<>();
        boolean usableMultipart;
    }

    private static int forgeMarkerOf(JsonObject root) {
        JsonElement el = root.get("forge_marker");
        if (el == null || !el.isJsonPrimitive()) {
            return -1;
        }
        try {
            return el.getAsInt();
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static String[] splitWs2(String line) {
        String t = line.trim();
        int i = 0;
        while (i < t.length() && !Character.isWhitespace(t.charAt(i))) {
            i++;
        }
        if (i == t.length()) {
            return new String[]{t};
        }
        int j = i;
        while (j < t.length() && Character.isWhitespace(t.charAt(j))) {
            j++;
        }
        return new String[]{t.substring(0, i), t.substring(j)};
    }

    private static Map<String, String> stringMap(JsonElement el) {
        Map<String, String> out = new LinkedHashMap<>();
        if (el != null && el.isJsonObject()) {
            for (Map.Entry<String, JsonElement> e : el.getAsJsonObject().entrySet()) {
                JsonElement v = e.getValue();
                if (v != null && v.isJsonPrimitive()) {
                    out.put(e.getKey(), v.getAsString());
                }
            }
        }
        return out;
    }

    private static BsVariant parseForgeVariant(JsonElement el, String where, List<String> errs,
                                               Set<String> allowedFields, boolean checkUnknownNested,
                                               String topKey) {
        BsVariant v = new BsVariant();
        if (el == null || !el.isJsonObject()) {
            errs.add(where + ": variant entry must be a JSON object");
            return v;
        }
        JsonObject obj = el.getAsJsonObject();
        if (checkUnknownNested) {
            boolean anyKnown = false;
            boolean anyNested = false;
            for (Map.Entry<String, JsonElement> e : obj.entrySet()) {
                if (allowedFields.contains(e.getKey())) {
                    anyKnown = true;
                }
                if (e.getValue() != null && (e.getValue().isJsonObject() || e.getValue().isJsonArray())) {
                    anyNested = true;
                }
            }
            if (!anyKnown && anyNested) {
                errs.add(where + ": value is parsed by Forge as ONE Variant object, but none of"
                        + " its keys are Variant fields and its values are nested objects/arrays; its keys are"
                        + " silently dropped and no property=value variants are produced");
            }
        }

        if (obj.has("model")) {
            JsonElement mv = obj.get("model");
            v.modelSet = true;
            if (mv == null || mv.isJsonNull()) {
                v.model = null;
            } else if (mv.isJsonPrimitive() && mv.getAsJsonPrimitive().isString()) {
                String[] dl = splitLocation(mv.getAsString());
                v.model = dl[0] + ":block/" + dl[1];
            } else {
                errs.add(where + ": 'model' must be a string or null");
                v.model = null;
            }
        }
        if (obj.has("textures")) {
            JsonElement tv = obj.get("textures");
            if (tv == null || !tv.isJsonObject()) {
                errs.add(where + ": 'textures' must be an object");
            } else {
                for (Map.Entry<String, JsonElement> e : tv.getAsJsonObject().entrySet()) {
                    JsonElement val = e.getValue();
                    if (val == null || val.isJsonNull()) {
                        v.textures.put(e.getKey(), "");
                    } else if (val.isJsonPrimitive()) {
                        v.textures.put(e.getKey(), val.getAsString());
                    } else {
                        errs.add(where + ": texture '" + e.getKey() + "' must be a string");
                    }
                }
            }
        }
        if (obj.has("custom") && (obj.get("custom") == null || !obj.get("custom").isJsonObject())) {
            errs.add(where + ": 'custom' must be an object");
        }
        if (obj.has("submodel")) {
            v.hasParts = true;
            JsonElement sm = obj.get("submodel");
            if (sm != null && !sm.isJsonPrimitive() && !sm.isJsonObject()) {
                errs.add(where + ": 'submodel' must be a string or object");
            }
        }
        return v;
    }

    private static BsVariant parseVanillaVariant(JsonElement el, String where, List<String> errs) {
        BsVariant v = new BsVariant();
        if (el == null || !el.isJsonObject()) {
            errs.add(where + ": vanilla variant must be a JSON object");
            return v;
        }
        JsonObject obj = el.getAsJsonObject();
        JsonElement mv = obj.get("model");
        if (mv == null || !mv.isJsonPrimitive() || !mv.getAsJsonPrimitive().isString()) {
            errs.add(where + ": vanilla variant requires string 'model'");
            return v;
        }
        String[] dl = splitLocation(mv.getAsString());
        v.model = dl[0] + ":block/" + dl[1];
        v.modelSet = true;
        return v;
    }

    private static void addPermutations(List<String> sorted, Map<String, Map<String, BsVariant>> base,
                                        int depth, String prefix, BsVariant parent,
                                        Map<String, List<BsVariant>> out) {
        if (depth == sorted.size()) {
            if (parent != null) {
                List<BsVariant> list = out.get(prefix);
                if (list == null) {
                    list = new ArrayList<>();
                    out.put(prefix, list);
                }
                list.add(parent);
            }
            return;
        }
        String name = sorted.get(depth);
        for (Map.Entry<String, BsVariant> e : base.get(name).entrySet()) {
            BsVariant nextHead = parent == null ? e.getValue().copy() : syncBsVariant(parent.copy(), e.getValue());
            addPermutations(sorted, base, depth + 1,
                    prefix + (depth == 0 ? "" : ",") + name + "=" + e.getKey(), nextHead, out);
        }
    }

    private static VariantTable expandBlockstateVariants(JsonObject root, String label,
                                                         Set<String> allowedFields, boolean fullChecks) {
        VariantTable table = new VariantTable();
        List<String> errs = table.problems;
        boolean forge1 = forgeMarkerOf(root) == 1;

        if (forge1) {
            BsVariant defaults = null;
            if (root.has("defaults")) {
                JsonElement dv = root.get("defaults");
                if (dv != null && dv.isJsonObject()) {
                    defaults = parseForgeVariant(dv, "defaults", errs, allowedFields, false, "defaults");
                } else {
                    errs.add("defaults must be a JSON object");
                }
            }
            JsonElement vj = root.get("variants");
            if (vj == null || !vj.isJsonObject()) {
                errs.add("forge_marker: 1 blockstate requires 'variants' as a JSON object");
                return table;
            }
            Map<String, Map<String, BsVariant>> condensed = new LinkedHashMap<>();
            Map<String, List<BsVariant>> specified = new LinkedHashMap<>();

            for (Map.Entry<String, JsonElement> e : vj.getAsJsonObject().entrySet()) {
                String k = e.getKey();
                JsonElement val = e.getValue();
                if (val != null && val.isJsonArray()) {
                    JsonArray arr = val.getAsJsonArray();
                    if (arr.size() == 0) {
                        errs.add("variants['" + k + "'] is an empty array");
                        continue;
                    }
                    List<BsVariant> list = specified.get(k);
                    if (list == null) {
                        list = new ArrayList<>();
                        specified.put(k, list);
                    }
                    for (int i = 0; i < arr.size(); i++) {
                        list.add(parseForgeVariant(arr.get(i), "variants['" + k + "'][" + i + "]",
                                errs, allowedFields, false, k));
                    }
                } else if (val != null && val.isJsonObject()) {
                    JsonObject obj = val.getAsJsonObject();
                    if (obj.entrySet().isEmpty()) {
                        errs.add("variants['" + k + "'] is an empty object {} which throws NoSuchElementException in"
                                + " ForgeBlockStateV1.Deserializer and fails the whole blockstate definition");
                        continue;
                    }
                    JsonElement firstVal = obj.entrySet().iterator().next().getValue();
                    if (firstVal != null && firstVal.isJsonObject()) {
                        Map<String, BsVariant> subs = new LinkedHashMap<>();
                        for (Map.Entry<String, JsonElement> se : obj.entrySet()) {
                            JsonElement subVal = se.getValue();
                            if (subVal == null || !subVal.isJsonObject()) {
                                errs.add("variants['" + k + "']['" + se.getKey() + "'] is a non-object inner value in a"
                                        + " condensed variant map; Forge deserializes inner values as variant objects");
                            }
                            subs.put(se.getKey(), parseForgeVariant(subVal,
                                    "variants['" + k + "']['" + se.getKey() + "']",
                                    errs, allowedFields, false, k + "=" + se.getKey()));
                        }
                        condensed.put(k, subs);
                    } else {
                        List<BsVariant> list = specified.get(k);
                        if (list == null) {
                            list = new ArrayList<>();
                            specified.put(k, list);
                        }
                        list.add(parseForgeVariant(obj, "variants['" + k + "']", errs,
                                allowedFields, true, k));
                    }
                } else {
                    errs.add("variants['" + k + "'] must be an object or array");
                }
            }

            List<String> sortedProps = new ArrayList<>(condensed.keySet());
            Collections.sort(sortedProps);
            Map<String, List<BsVariant>> perms = new LinkedHashMap<>();
            addPermutations(sortedProps, condensed, 0, "", null, perms);

            for (Map.Entry<String, List<BsVariant>> e : specified.entrySet()) {
                String key = e.getKey();
                List<BsVariant> baseVars = perms.get(key);
                List<BsVariant> addVars = new ArrayList<>();
                for (BsVariant specVar : e.getValue()) {
                    if (baseVars != null && !baseVars.isEmpty()) {
                        for (BsVariant baseVar : baseVars) {
                            addVars.add(syncBsVariant(specVar.copy(), baseVar));
                        }
                    } else {
                        addVars.add(specVar);
                    }
                }
                perms.put(key, addVars);
            }

            for (Map.Entry<String, List<BsVariant>> e : perms.entrySet()) {
                String key = e.getKey();
                List<BsVariant> outList = new ArrayList<>();
                for (BsVariant v0 : e.getValue()) {
                    BsVariant v = v0.copy();
                    syncBsVariant(v, defaults);
                    // ForgeBlockStateV1 texture #reference resolution (one hop over entrySet)
                    if (!v.textures.isEmpty()) {
                        List<String> tkeys = new ArrayList<>(v.textures.keySet());
                        for (String tk : tkeys) {
                            String tv = v.textures.get(tk);
                            if (tv != null && tv.startsWith("#")) {
                                String ref = v.textures.get(tv.substring(1));
                                if (ref == null) {
                                    errs.add("permutation '" + key + "' texture '" + tk + "' value '" + tv
                                            + "' cannot be resolved in the variant textures map (Forge throws JsonParseException)");
                                } else {
                                    v.textures.put(tk, ref);
                                }
                            }
                        }
                    }
                    outList.add(v);
                }
                table.variants.put(key, outList);
            }
            return table;
        }

        // Vanilla ModelBlockDefinition format
        boolean hasNonEmptyMultipart = false;
        if (root.has("multipart")) {
            JsonElement mp = root.get("multipart");
            if (mp != null && mp.isJsonArray() && mp.getAsJsonArray().size() > 0) {
                hasNonEmptyMultipart = true;
            }
        }
        table.usableMultipart = hasNonEmptyMultipart;
        Map<String, List<BsVariant>> mapVars = new LinkedHashMap<>();
        if (root.has("variants")) {
            JsonElement vj = root.get("variants");
            if (vj == null || !vj.isJsonObject()) {
                errs.add("'variants' must be a JSON object");
            } else {
                for (Map.Entry<String, JsonElement> e : vj.getAsJsonObject().entrySet()) {
                    String k = e.getKey();
                    JsonElement val = e.getValue();
                    List<BsVariant> list = new ArrayList<>();
                    if (val != null && val.isJsonArray()) {
                        JsonArray arr = val.getAsJsonArray();
                        if (arr.size() == 0 && fullChecks) {
                            errs.add("vanilla variants['" + k + "'] is an empty array");
                        }
                        for (int i = 0; i < arr.size(); i++) {
                            list.add(parseVanillaVariant(arr.get(i), "variants['" + k + "'][" + i + "]", errs));
                        }
                    } else if (val != null && val.isJsonObject()) {
                        list.add(parseVanillaVariant(val, "variants['" + k + "']", errs));
                    } else {
                        errs.add("vanilla variants['" + k + "'] must be an object or array");
                    }
                    mapVars.put(k, list);
                }
            }
        }
        if (mapVars.isEmpty() && !hasNonEmptyMultipart && fullChecks) {
            errs.add("ModelBlockDefinition rejects blockstate with neither 'variants' nor non-empty 'multipart'");
        }
        table.variants.putAll(mapVars);
        return table;
    }

    private static void checkObjVariantChild(String label, String key, String md, String actualPath,
                                             Map<String, String> variantTextures,
                                             Set<String> availableAssets, Set<String> objEnabledDomains,
                                             AssetTextSource texts, Set<String> out) {
        if (!objEnabledDomains.contains(md)) {
            out.add(label + ": variant '" + key + "' .obj model in domain without OBJLoader addDomain: "
                    + md + ":" + actualPath);
        }
        String objAsset = "assets/" + md + "/" + actualPath;
        String objAssetUsed = null;
        if (availableAssets.contains(objAsset)) {
            objAssetUsed = objAsset;
        } else if (actualPath.startsWith("models/block/")) {
            String alt = "assets/" + md + "/models/item/" + actualPath.substring("models/block/".length());
            if (availableAssets.contains(alt)) {
                objAssetUsed = alt;
            }
        }
        if (objAssetUsed == null) {
            out.add(label + ": variant '" + key + "' .obj file missing: " + objAsset);
            return;
        }
        if (texts == null) {
            return;
        }
        String objText = texts.textOf(objAssetUsed);
        if (objText == null) {
            out.add(label + ": variant '" + key + "' .obj unreadable: " + objAssetUsed);
            return;
        }
        String domainPrefix = "assets/" + md + "/";
        String fromPath = objAssetUsed.startsWith(domainPrefix)
                ? objAssetUsed.substring(domainPrefix.length()) : actualPath;
        String fromDir = fromPath.contains("/")
                ? fromPath.substring(0, fromPath.lastIndexOf('/') + 1) : "";

        // MaterialLibrary.parseMaterials runs once per mtllib line, clearing materials first.
        LinkedHashMap<String, ObjMat> materials = null;
        String[] objLines = objText.split("\\r?\\n");
        for (String rawLine : objLines) {
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            String[] fields = splitWs2(line);
            if (fields.length < 2 || !"mtllib".equalsIgnoreCase(fields[0])) {
                continue;
            }
            String mtlPath = fields[1];
            if (!mtlPath.contains("/")) {
                mtlPath = fromDir + mtlPath;
            }
            String[] mdl = splitLocation(md + ":" + mtlPath);
            String mtlAsset = "assets/" + mdl[0] + "/" + mdl[1];
            materials = new LinkedHashMap<>();
            materials.put("OBJModel.White.Texture.Name", new ObjMat("builtin/white", true, false));
            materials.put("OBJModel.Default.Texture.Name", new ObjMat("builtin/white", true, false));
            if (!availableAssets.contains(mtlAsset)) {
                out.add(label + ": variant '" + key + "' .obj references missing .mtl: " + mtlAsset);
                continue;
            }
            String mtlText = texts.textOf(mtlAsset);
            if (mtlText == null) {
                out.add(label + ": variant '" + key + "' .mtl unreadable: " + mtlAsset);
                continue;
            }
            ObjMat current = new ObjMat("builtin/white", true, false);
            current.name = "OBJModel.White.Texture.Name";
            for (String rawMtlLine : mtlText.split("\\r?\\n")) {
                String ml = rawMtlLine.trim();
                if (ml.isEmpty() || ml.startsWith("#")) {
                    continue;
                }
                String[] mf = splitWs2(ml);
                String mk = mf[0];
                String data = mf.length > 1 ? mf[1] : "";
                if ("newmtl".equalsIgnoreCase(mk)) {
                    current = new ObjMat("builtin/white", true, false);
                    current.name = data;
                    materials.put(data, current);
                } else if ("map_Kd".equalsIgnoreCase(mk) || "map_Ka".equalsIgnoreCase(mk)
                        || "map_Ks".equalsIgnoreCase(mk)) {
                    if ("map_Kd".equalsIgnoreCase(mk) || !current.hasSetTexture) {
                        String texturePath = data;
                        if (data.contains(" ")) {
                            String[] parts = data.trim().split("\\s+");
                            texturePath = parts[parts.length - 1];
                        }
                        current.texPath = texturePath;
                        current.white = false;
                        current.hasSetTexture = true;
                    }
                }
            }
        }
        if (materials == null) {
            return;
        }

        // MaterialLibrary.makeLibWithReplacements (OBJModel.java:401-439) then OBJModel.getTextures (99-111)
        Set<String> finalTextures = new TreeSet<>();
        for (Map.Entry<String, ObjMat> e : materials.entrySet()) {
            String matKey = e.getKey();
            ObjMat mat = e.getValue();
            String keyMat = matKey.startsWith("#") ? matKey : "#" + matKey;
            String kt = mat.texPath.endsWith(".png") ? mat.texPath.substring(0, mat.texPath.length() - 4) : mat.texPath;
            String keyTex = kt.startsWith("#") ? kt : "#" + kt;
            String finalPath = mat.texPath;
            boolean finalWhite = mat.white;
            if (variantTextures.containsKey(keyMat)) {
                finalPath = variantTextures.get(keyMat);
                finalWhite = false;
            } else if (variantTextures.containsKey(keyTex)) {
                finalPath = variantTextures.get(keyTex);
                finalWhite = false;
            }
            if (!finalWhite) {
                finalTextures.add(finalPath == null ? "\u0000null" : finalPath);
            }
        }
        for (String fp : finalTextures) {
            if ("\u0000null".equals(fp)) {
                out.add(label + ": variant '" + key + "' OBJ material resolved to a null texture replacement");
                continue;
            }
            if (fp.startsWith("#")) {
                out.add(label + ": variant '" + key + "' OBJ material has unresolved '#' texture path: " + fp);
                continue;
            }
            String[] d = splitLocation(fp);
            String texAsset = "assets/" + d[0] + "/textures/" + d[1] + ".png";
            if (!availableAssets.contains(texAsset)) {
                out.add(label + ": variant '" + key + "' OBJ texture '" + fp
                        + "' names no packaged PNG (expected " + texAsset + ")");
            }
        }
    }

    private static final class ObjMat {
        String name;
        String texPath;
        boolean white;
        boolean hasSetTexture;

        ObjMat(String texPath, boolean white, boolean hasSetTexture) {
            this.texPath = texPath;
            this.white = white;
            this.hasSetTexture = hasSetTexture;
        }
    }
}
