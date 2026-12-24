package dev.stannismod.stellurgy.test.contract;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * A MANUAL diagnostic tool only, never a gate: replays machine-replayable red-witness records that a person
 * explicitly asks it to run. Nothing in the build wires it into test tasks, {@code check}, {@code build},
 * merges or reviews. A witness record in its normal human form (a {@code note} telling what was broken, with
 * no machine {@code at} and {@code replacedBy}) and a {@code @LegacyWitness} prose record are NOT replayed:
 * they are skipped and counted in a separate line, because witness testimony is judged by reading it
 * against the code, never by an automatic re-run.
 *
 * <p><b>Only machine-replayable records run.</b> A single-site record runs only when its row carries both a
 * non-empty {@code at} and a non-null {@code replacedBy} in the dump; otherwise it is counted as skipped.
 *
 * <p><b>Two ways to run a method.</b> In process (the fast tiers, a plain JUnit method with no game running):
 * the replaced source file is compiled by itself into a scratch directory and the method runs in a class
 * loader that puts that directory FIRST, so the working tree is never written. {@code --gradle} (the harness
 * tiers, whose methods boot servers and clients only their Gradle task knows how to start): the file is written
 * with the replacement, the record's tier task runs the one method, and the file's exact bytes are put back in
 * a {@code finally} -- the tree is edited for the length of one run. A harness run boots a game for every
 * record and is never started by any gate.</p>
 *
 * <p><b>A together record</b> ({@code RedWitness#together}) is run once with every site applied, which must
 * fail with its quote, and then once per site with that site alone, each of which must PASS: a site that
 * reddens the method alone refuses the record ({@link #judge}). Sites in one file are applied into one text;
 * sites in several files are written, or compiled, together.</p>
 *
 * <p>Records come from the dump {@code checkTestBindings} writes ({@code build/reports/test-bindings/
 * test-bindings.json}); running it by hand after an edit without refreshing the dump reads the old dump.
 * Exit: 0 when every executed record REPRODUCED (skipped human notes never affect the exit code), 1
 * otherwise. A run that matched nothing to execute prints {@code 0 record(s), 0 not REPRODUCED} and exits 0.</p>
 *
 * <p><b>What it does not see.</b> Whether the replacement is a SEMANTIC inversion of the member's decision
 * (a reader's question); a record whose quote is so short that any failure contains it.</p>
 */
public final class WitnessReplay {

    /**
     * How many records one JVM replays in process. Each in-process record loads the whole test runtime -- the
     * game included -- into a class loader of its own, and the loaders are not collected: measured 2026-10-17,
     * ~390 records filled the default 1 GB compressed class space and the run sat in back-to-back full GCs.
     * Past this many, the replay forks one JVM per slice, so what one run holds is bounded by the slice.
     */
    private static final int RECORDS_PER_JVM = 100;

    /** The branch a change is measured against, as the bindings check measures debt growth. */
    private static final String MERGE_TARGET = "origin/1.12";

    /**
     * The package that leads a record's type, its lower-case segments before the first type name. A constant: a
     * compiled {@link Pattern} is immutable.
     */
    static final Pattern PACKAGE_LEAD = Pattern.compile("^((?:[a-z_$][\\w$]*\\.)*[a-z_$][\\w$]*)\\.(?=[A-Z_$])");

    /** Where a member may be declared: the roots the test runtime compiles, the test root last. */
    private static String[] roots() {
        return new String[]{"src/main/java", "src/pure/java", "valkyrienskies/src/main/java",
                "testframework/src/main/java", "src/test/java"};
    }

    private final Path root;
    private final List<String> tiers;
    private final boolean throughGradle;
    private final boolean changedOnly;
    /** This JVM's share, {slice, of}; {0, 1} for the whole set. */
    private final int[] slice;
    /** {@code --test TestClass#method}: replay that method's records alone; null for every record. */
    private String onlyTest;

    private WitnessReplay(Path root, List<String> tiers, boolean throughGradle) {
        this(root, tiers, throughGradle, false, new int[]{0, 1}, null);
    }

    private WitnessReplay(Path root, List<String> tiers, boolean throughGradle, List<String> methods) {
        this(root, tiers, throughGradle, false, new int[]{0, 1}, methods);
    }

    private WitnessReplay(Path root, List<String> tiers, boolean throughGradle, boolean changedOnly, int[] slice) {
        this(root, tiers, throughGradle, changedOnly, slice, null);
    }

    /** {@code TestClass#method} of the records to replay, or null for every record of the tiers. */
    private final List<String> methods;

    private WitnessReplay(Path root, List<String> tiers, boolean throughGradle, boolean changedOnly, int[] slice,
                          List<String> methods) {
        this.root = root;
        this.tiers = tiers;
        this.throughGradle = throughGradle;
        this.changedOnly = changedOnly;
        this.slice = slice;
        this.methods = methods;
    }

    /**
     * {@code --tiers t,…} (required), {@code --gradle} (through each tier's task), {@code --root DIR},
     * {@code --changed} (only the records whose test file or member's file differs from the merge base with
     * {@value #MERGE_TARGET}, the working tree and untracked files included) and {@code --slice K/N} (the K-th
     * of N equal shares of the record list; what a forked child is handed) and {@code --test Class#method}
     * (only that test method's records: one witness re-taken by hand, through the same path the build takes).
     */
    public static void main(String[] args) throws Exception {
        Path root = Paths.get("").toAbsolutePath();
        List<String> tiers = new ArrayList<>();
        boolean gradle = false;
        boolean changed = false;
        int[] slice = null;
        String only = null;
        List<String> methods = null;
        for (int i = 0; i < args.length; i++) {
            if ("--tiers".equals(args[i])) {
                tiers.addAll(Arrays.asList(args[++i].split(",")));
            } else if ("--gradle".equals(args[i])) {
                gradle = true;
            } else if ("--root".equals(args[i])) {
                root = Paths.get(args[++i]).toAbsolutePath();
            } else if ("--changed".equals(args[i])) {
                changed = true;
            } else if ("--slice".equals(args[i])) {
                String[] kn = args[++i].split("/");
                slice = new int[]{Integer.parseInt(kn[0]), Integer.parseInt(kn[1])};
            } else if ("--test".equals(args[i])) {
                only = args[++i];
            } else if ("--methods".equals(args[i])) {
                methods = Arrays.asList(args[++i].split(","));
            } else {
                throw new IllegalArgumentException("unknown argument `" + args[i] + "`: --tiers, --gradle, --root,"
                        + " --changed, --slice, --test, --methods");
            }
        }
        if (tiers.isEmpty()) {
            throw new IllegalArgumentException("--tiers unit,integration|server,client,milestone is required");
        }
        if (methods != null) {
            System.exit(new WitnessReplay(root, tiers, gradle, methods).run() ? 0 : 1);
        }
        if (slice != null) {
            WitnessReplay mine = new WitnessReplay(root, tiers, gradle, changed, slice);
            mine.onlyTest = only;
            System.exit(mine.run() ? 0 : 1);
        }
        WitnessReplay whole = new WitnessReplay(root, tiers, gradle, changed, new int[]{0, 1});
        whole.onlyTest = only;
        int count = whole.records().size();
        if (gradle || count <= RECORDS_PER_JVM) {
            System.exit(whole.run() ? 0 : 1);
        }
        System.exit(whole.forkSlices(args, (count + RECORDS_PER_JVM - 1) / RECORDS_PER_JVM) ? 0 : 1);
    }

    /**
     * Replays the record list in {@code slices} child JVMs, one after another, each on this JVM's classpath and
     * arguments plus its {@code --slice}; their rows are passed through, and the summary is the children's sum.
     */
    private boolean forkSlices(String[] args, int slices) throws Exception {
        String java = Paths.get(System.getProperty("java.home"), "bin", "java").toString();
        int total = 0;
        int bad = 0;
        boolean ok = true;
        for (int k = 0; k < slices; k++) {
            List<String> cmd = new ArrayList<>(Arrays.asList(java, "-cp", System.getProperty("java.class.path"),
                    "-Dstellurgy.tests=" + System.getProperty("stellurgy.tests", "true"), WitnessReplay.class.getName()));
            cmd.addAll(Arrays.asList(args));
            cmd.addAll(Arrays.asList("--root", root.toString(), "--slice", k + "/" + slices));
            Process p = new ProcessBuilder(cmd).directory(root.toFile()).redirectErrorStream(true).start();
            try (java.io.BufferedReader out = new java.io.BufferedReader(
                    new java.io.InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = out.readLine()) != null) {
                    Matcher summary = SUMMARY.matcher(line);
                    if (summary.find()) {
                        total += Integer.parseInt(summary.group(1));
                        bad += Integer.parseInt(summary.group(2));
                    } else {
                        System.out.println(line);
                    }
                }
            }
            ok &= p.waitFor() == 0;
        }
        System.out.println("witness replay (" + String.join(",", tiers) + (changedOnly ? ", changed" : "") + "): "
                + total + " record(s), " + bad + " not REPRODUCED, in " + slices + " JVMs");
        return ok && bad == 0;
    }

    /**
     * A slice's summary line, read back by the parent: the records it replayed and how many were not REPRODUCED.
     * A constant: a compiled {@link Pattern} is immutable (every matcher holds its own state).
     */
    private static final Pattern SUMMARY = Pattern.compile("^witness replay \\([^)]*\\): (\\d+) record\\(s\\), (\\d+) not REPRODUCED");

    /**
     * Whether a record naming {@code member} ({@code Type#name}, {@code Outer.Inner#name},
     * {@code Type#name(T1,T2)}, {@code Type#FIELD}) with fragment {@code at} locates in the tree under
     * {@code root}: null when the fragment occurs exactly once in the one member the record names; otherwise
     * why not -- MISSING, AMBIGUOUS, or REFUSED when the record names no single member (an overloaded name with
     * no parameter list, a type name declared in several places).
     */
    public static String locate(Path root, String member, String at) throws IOException {
        return new WitnessReplay(root, new ArrayList<>(), false, null).find(member, at).problem;
    }

    /**
     * Whether a TOGETHER record's sites ({@code {member, at, replacedBy}} each) locate under {@code root}: null
     * when every site's fragment occurs exactly once in the one member it names and no two sites' fragments
     * overlap in one file -- both replacements could not then be applied at once; otherwise why not, naming
     * the site.
     */
    public static String locateTogether(Path root, List<String[]> sites) throws IOException {
        WitnessReplay replay = new WitnessReplay(root, new ArrayList<>(), false);
        List<Found> found = new ArrayList<>();
        return replay.locateSites(sites, found);
    }

    /** Null when every site of the record locates and no two overlap; otherwise why not. */
    private String locate(Record r) throws IOException {
        return locateSites(r.sites, new ArrayList<>());
    }

    /** Finds every site into {@code found} (in order); null when all locate and none overlaps another. */
    private String locateSites(List<String[]> sites, List<Found> found) throws IOException {
        for (int i = 0; i < sites.size(); i++) {
            Found f = find(sites.get(i)[0], sites.get(i)[1]);
            if (f.problem != null) {
                return sites.size() == 1 ? f.problem : "site " + (i + 1) + " (" + sites.get(i)[0] + " `"
                        + sites.get(i)[1] + "`): " + f.problem;
            }
            found.add(f);
        }
        for (int i = 0; i < found.size(); i++) {
            for (int j = i + 1; j < found.size(); j++) {
                Found a = found.get(i);
                Found b = found.get(j);
                if (a.file.equals(b.file) && a.start < b.end && b.start < a.end) {
                    return "REFUSED sites " + (i + 1) + " and " + (j + 1) + " overlap in "
                            + root.relativize(a.file).toString().replace('\\', '/')
                            + " -- two replacements of one span cannot both be applied";
                }
            }
        }
        return null;
    }

    /**
     * The replaced text of every file the chosen sites touch: within one file the sites are applied from the
     * last span to the first, so an earlier span's offsets still hold when it is reached.
     */
    private static Map<Path, String> applied(List<Found> found, List<String[]> sites, List<Integer> which) {
        Map<Path, List<Integer>> byFile = new java.util.LinkedHashMap<>();
        for (int i : which) {
            byFile.computeIfAbsent(found.get(i).file, k -> new ArrayList<>()).add(i);
        }
        Map<Path, String> out = new java.util.LinkedHashMap<>();
        for (Map.Entry<Path, List<Integer>> file : byFile.entrySet()) {
            List<Integer> idx = new ArrayList<>(file.getValue());
            idx.sort((a, b) -> Integer.compare(found.get(b).start, found.get(a).start));
            String src = found.get(idx.get(0)).src;
            for (int i : idx) {
                Found f = found.get(i);
                src = src.substring(0, f.start) + sites.get(i)[2] + src.substring(f.end);
            }
            out.put(file.getKey(), src);
        }
        return out;
    }

    /**
     * The verdict on a record, from the method's failure with every site applied ({@code together}, null when
     * it passed) and with each site applied alone ({@code alone}, in site order, null where it passed; empty
     * for a single-site record, and cut short after the first that failed). REPRODUCED needs the together
     * failure to contain the record's {@code quote} AND every site alone to leave the method green: a site
     * that reddens it alone refuses the record, because one replacement is enough and that is a single record.
     */
    public static String judge(String together, String quote, List<String> alone) {
        if (together == null) {
            return "NOT-RED the method passed with the replacement(s) applied";
        }
        String q = norm(quote.replaceAll("[.… ]+$", ""));
        q = q.substring(0, Math.min(60, q.length()));
        if (!norm(together).contains(q)) {
            return "DIFFERENT failed with: " + together.substring(0, Math.min(200, together.length()));
        }
        for (int i = 0; i < alone.size(); i++) {
            String f = alone.get(i);
            if (f != null) {
                return "REFUSED one replacement is enough: site " + (i + 1) + " alone reddened the method (failed"
                        + " with: " + f.substring(0, Math.min(160, f.length())) + ") -- that is a single record,"
                        + " not a together one";
            }
        }
        return "REPRODUCED";
    }

    /** Where a record's fragment is: its file, that file's text and the fragment's span -- or the problem. */
    private static final class Found {
        Path file;
        String src;
        int start;
        int end;
        String problem;
    }

    private Found find(String member, String at) throws IOException {
        Found f = new Found();
        int hash = member.indexOf('#');
        if (hash < 0) {
            f.problem = "REFUSED `" + member + "` names no member (Type#member)";
            return f;
        }
        String type = member.substring(0, hash);
        int[] span = type.contains("/") ? resourceSpan(f, type, member.substring(hash + 1)) : memberSpan(f, type,
                member.substring(hash + 1));
        if (span == null) {
            return f;
        }
        // NOT-A-PROBE-REPLY: Java source or a resource -- the record's fragment, whitespace-insensitive, inside its member.
        Matcher m = Pattern.compile(Arrays.stream(at.trim().split("\\s+")).map(Pattern::quote)
                .collect(Collectors.joining("\\s*"))).matcher(f.src);
        m.region(span[0], span[1]);
        int hits = 0;
        while (m.find()) {
            if (hits++ == 0) {
                f.start = m.start();
                f.end = m.end();
            }
        }
        if (hits != 1) {
            f.problem = (hits == 0 ? "MISSING" : "AMBIGUOUS") + " the fragment occurs " + hits + " times";
        }
        return f;
    }

    /**
     * The span of a Java member, its file read into {@code f}; null with {@code f.problem} set when there is none.
     * A type led by its package ({@code dev.x.Outer#m}) is looked for in that package alone.
     */
    private int[] memberSpan(Found f, String type, String member) throws IOException {
        Matcher lead = PACKAGE_LEAD.matcher(type);
        String pkg = "";
        if (lead.find()) {
            pkg = lead.group(1);
            type = type.substring(lead.end());
        }
        Object where = typeFile(type, pkg);
        if (where instanceof String) {
            f.problem = (String) where;
            return null;
        }
        f.file = (Path) where;
        f.src = new String(Files.readAllBytes(f.file), StandardCharsets.UTF_8);
        MemberAddress span = MemberAddress.resolve(f.src, type, member);
        if (span.refusal != null) {
            f.problem = (span.refusal.startsWith("no ") ? "MISSING " : "REFUSED ") + span.refusal;
            return null;
        }
        return new int[]{span.start, span.end};
    }

    /**
     * The span of a resource's key, {@code path#key} under {@code src/main/resources}: in a {@code .lang},
     * {@code .cfg} or {@code .properties} file the value of that key's line, in any other the whole file, which
     * must contain the key. Null with {@code f.problem} set when there is none.
     */
    private int[] resourceSpan(Found f, String path, String key) throws IOException {
        Path file = root.resolve("src/main/resources").resolve(path);
        if (!Files.isRegularFile(file)) {
            f.problem = "MISSING no resource src/main/resources/" + path;
            return null;
        }
        f.file = file;
        f.src = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        if (path.endsWith(".lang") || path.endsWith(".cfg") || path.endsWith(".properties")) {
            Matcher line = Pattern.compile("(?m)^[ \\t]*" + Pattern.quote(key) + "[ \\t]*=").matcher(f.src);
            if (!line.find()) {
                f.problem = "MISSING no key " + key + " in " + path;
                return null;
            }
            int eol = f.src.indexOf('\n', line.end());
            return new int[]{line.end(), eol < 0 ? f.src.length() : eol};
        }
        if (!f.src.contains(key)) {
            f.problem = "MISSING no key " + key + " in " + path;
            return null;
        }
        return new int[]{0, f.src.length()};
    }

    /**
     * One replayable record: its test, its sites ({@code {member, at, replacedBy}} -- one for the single-site
     * form, two or more for a together record) and the quote it carries.
     */
    private static final class Record {
        String testClass;
        String method;
        String file;
        String tier;
        List<String[]> sites = new ArrayList<>();
        boolean together;
        String fails;

        /** The sites as a reader names them: {@code Member `at`}, joined by {@code +} for a together record. */
        String label() {
            return sites.stream().map(s -> s[0] + " `" + s[1] + "`").collect(Collectors.joining(" + "));
        }

        String members() {
            return sites.stream().map(s -> s[0]).collect(Collectors.joining(" + "));
        }
    }

    private String labelForSkippedCount() {
        return "skipped human-form record(s) without a machine replacement -- not replayed, judged by review";
    }

    private boolean run() throws Exception {
        List<Record> records = records();
        int bad = 0;
        for (Record r : records) {
            String verdict;
            try {
                verdict = replay(r);
            } catch (Exception | AssertionError e) {
                verdict = "ERROR " + e;
            }
            bad += verdict.startsWith("REPRODUCED") ? 0 : 1;
            System.out.println(String.format(Locale.ROOT, "  %-70s %s", r.testClass + "#" + r.method + " ["
                    + (r.together ? "together: " : "") + r.members() + "]", verdict));
        }
        if (skippedHuman > 0) {
            System.out.println(skippedHuman + " " + labelForSkippedCount());
        }
        System.out.println("witness replay (" + String.join(",", tiers) + (changedOnly ? ", changed" : "") + "): "
                + records.size() + " record(s), " + bad + " not REPRODUCED");
        return bad == 0;
    }

    /** The record list this JVM replays: the tiers' records, narrowed to the changed ones and to its slice. */
    private List<Record> records() throws IOException {
        List<Record> all = allRecords();
        if (onlyTest != null) {
            all.removeIf(r -> !(r.testClass + "#" + r.method).equals(onlyTest));
        }
        if (changedOnly) {
            java.util.Set<String> changed = changedFiles();
            if (changed == null) {
                System.out.println("witness replay: the merge base with " + MERGE_TARGET + " could not be read, so"
                        + " every record is replayed -- an unchanged record is not known to be unchanged");
            } else {
                List<Record> kept = new ArrayList<>();
                for (Record r : all) {
                    boolean touched = changed.contains(relative(Paths.get(r.file)));
                    for (String[] site : r.sites) {
                        Path member = find(site[0], site[1]).file;
                        touched |= member != null && changed.contains(relative(member));
                    }
                    if (touched) {
                        kept.add(r);
                    }
                }
                all = kept;
            }
        }
        List<Record> mine = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) {
            if (i * slice[1] / Math.max(1, all.size()) == slice[0]) {
                mine.add(all.get(i));
            }
        }
        return mine;
    }

    private String relative(Path p) {
        Path abs = p.isAbsolute() ? p : root.resolve(p);
        return root.relativize(abs.normalize()).toString().replace('\\', '/');
    }

    /**
     * Every file that differs from the merge base with {@value #MERGE_TARGET}: committed since it, changed in the
     * working tree, or untracked. Null when git cannot answer, which the caller reports and treats as "all".
     */
    private java.util.Set<String> changedFiles() {
        try {
            String base = git("merge-base", "HEAD", MERGE_TARGET).trim();
            if (base.isEmpty()) {
                return null;
            }
            java.util.Set<String> out = new java.util.HashSet<>();
            for (String listing : new String[]{git("diff", "--name-only", base), git("ls-files", "--others", "--exclude-standard")}) {
                for (String line : listing.split("\\R")) {
                    if (!line.trim().isEmpty()) {
                        out.add(line.trim());
                    }
                }
            }
            return out;
        } catch (IOException | InterruptedException e) {
            return null;
        }
    }

    private String git(String... args) throws IOException, InterruptedException {
        List<String> cmd = new ArrayList<>();
        cmd.add("git");
        cmd.addAll(Arrays.asList(args));
        Process p = new ProcessBuilder(cmd).directory(root.toFile()).redirectErrorStream(false).start();
        byte[] out = readAll(p.getInputStream());
        if (p.waitFor() != 0) {
            throw new IOException("git " + String.join(" ", args) + " failed");
        }
        return new String(out, StandardCharsets.UTF_8);
    }

    private static byte[] readAll(java.io.InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        int n;
        while ((n = in.read(chunk)) > 0) {
            buf.write(chunk, 0, n);
        }
        return buf.toByteArray();
    }

    private int skippedHuman;

    private List<Record> allRecords() throws IOException {
        Path dump = root.resolve("build/reports/test-bindings/test-bindings.json");
        JsonElement parsed = new JsonParser().parse(new String(Files.readAllBytes(dump), StandardCharsets.UTF_8));
        JsonArray rows = parsed.isJsonArray() ? parsed.getAsJsonArray() : parsed.getAsJsonObject().getAsJsonArray("rows");
        List<Record> out = new ArrayList<>();
        skippedHuman = 0;
        for (JsonElement e : rows) {
            JsonObject row = e.getAsJsonObject();
            boolean together = row.has("sites") && row.get("sites").isJsonArray();
            if (!"RedWitness".equals(field(row, "kind"))) {
                continue;
            }
            String file = field(row, "file");
            String tier = file == null ? null : tierOf(file);
            if (tier == null || !tiers.contains(tier)) {
                continue;
            }
            String cls = field(row, "class");
            String method = field(row, "method");
            String shortCls = cls.substring(cls.lastIndexOf('.') + 1).split("\\$")[0];
            if (onlyTest != null && !(shortCls + "#" + method).equals(onlyTest)) {
                continue;
            }
            if (methods != null && !methods.contains(shortCls + "#" + method)) {
                continue;
            }
            String at = field(row, "at");
            String replacedBy = field(row, "replacedBy");
            boolean machine = together || (replacedBy != null && at != null && !at.trim().isEmpty());
            if (!machine) {
                skippedHuman++;
                continue;
            }
            Record r = new Record();
            r.testClass = shortCls;
            r.method = method;
            r.file = file;
            r.tier = tier;
            r.together = together;
            if (together) {
                for (JsonElement s : row.getAsJsonArray("sites")) {
                    JsonObject site = s.getAsJsonObject();
                    r.sites.add(new String[]{field(site, "member"), field(site, "at"), field(site, "replacedBy")});
                }
            } else {
                r.sites.add(new String[]{field(row, "member"), at, replacedBy});
            }
            r.fails = field(row, "fails");
            out.add(r);
        }
        return out;
    }

    private static String field(JsonObject row, String name) {
        JsonElement v = row.get(name);
        return v == null || v.isJsonNull() ? null : v.getAsString();
    }

    private static String tierOf(String file) {
        for (String t : new String[]{"unit", "integration", "server", "client", "milestone"}) {
            if (file.replace('\\', '/').contains("/test/" + t + "/")) {
                return t;
            }
        }
        return null;
    }

    /**
     * Applies the record's sites together and runs its method; for a together record that reproduced, then
     * applies each site alone and runs it again, stopping at the first that fails. {@link #judge} decides.
     */
    private String replay(Record r) throws Exception {
        List<Found> found = new ArrayList<>();
        String problem = locateSites(r.sites, found);
        if (problem != null) {
            return problem;
        }
        List<Integer> every = new ArrayList<>();
        for (int i = 0; i < r.sites.size(); i++) {
            every.add(i);
        }
        String failure;
        try {
            failure = run(applied(found, r.sites, every), r);
        } catch (Uncompilable e) {
            return "UNCOMPILABLE the replacement" + (r.together ? "s applied together do" : " does") + " not compile: "
                    + e.getMessage();
        }
        List<String> alone = new ArrayList<>();
        if (r.together && judge(failure, r.fails, alone).startsWith("REPRODUCED")) {
            for (int i = 0; i < r.sites.size(); i++) {
                String single;
                try {
                    single = run(applied(found, r.sites, java.util.Collections.singletonList(i)), r);
                } catch (Uncompilable e) {
                    return "UNCOMPILABLE site " + (i + 1) + " applied alone does not compile: " + e.getMessage();
                }
                alone.add(single);
                if (single != null) {
                    break;
                }
            }
        }
        String verdict = judge(failure, r.fails, alone);
        return r.together && verdict.equals("REPRODUCED")
                ? verdict + " (red together; each of the " + alone.size() + " sites alone left it green)" : verdict;
    }

    /** The record's method run over the replaced files: its failure message, or null when it passed. */
    private String run(Map<Path, String> replaced, Record r) throws Exception {
        return throughGradle ? throughGradle(replaced, r) : inProcess(replaced, r);
    }

    private static String norm(String s) {
        return s.replaceAll("\\s+", " ").trim();
    }

    /** The replacement did not compile: a verdict of its own, never read as the test's failure. */
    private static final class Uncompilable extends Exception {
        Uncompilable(String detail) {
            super(detail);
        }
    }

    /** Every source file of the compiled roots, by the simple names of the types it declares; built once. */
    private Map<String, List<Path>> declaring;

    /**
     * The file that holds the type a record names (its outermost name, for an {@code Outer.Inner} chain), or
     * why there is no single one. A type is the file that bears its name; a nested type, with no file of its
     * own, is the one file that declares it. Two files bearing the name, or -- for a nested type -- two files
     * declaring it, are REFUSED, naming them: the record names it through a type that is unique, or leads it
     * with its package ({@code pkg}, empty for none), which keeps only the files in that package's directory.
     */
    private Object typeFile(String type, String pkg) throws IOException {
        String outer = type.split("\\.")[0];
        if (declaring == null) {
            declaring = new HashMap<>();
            for (String base : roots()) {
                Path dir = root.resolve(base);
                if (!Files.isDirectory(dir)) {
                    continue;
                }
                try (Stream<Path> walk = Files.walk(dir)) {
                    for (Path p : walk.filter(q -> q.toString().endsWith(".java")).collect(Collectors.toList())) {
                        String src = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
                        for (String name : new LinkedHashSet<>(MemberAddress.declaredTypes(src))) {
                            declaring.computeIfAbsent(name, k -> new ArrayList<>()).add(p);
                        }
                    }
                }
            }
        }
        String dir = "/" + pkg.replace('.', '/');
        List<Path> all = declaring.getOrDefault(outer, new ArrayList<>()).stream()
                .filter(p -> pkg.isEmpty() || p.getParent().toString().replace('\\', '/').endsWith(dir))
                .collect(Collectors.toList());
        List<Path> named = all.stream().filter(p -> p.getFileName().toString().equals(outer + ".java"))
                .collect(Collectors.toList());
        List<Path> pick = named.isEmpty() ? all : named;
        if (pick.size() == 1) {
            return pick.get(0);
        }
        if (pick.isEmpty()) {
            return "MISSING no type " + outer;
        }
        return "REFUSED the type " + outer + " is declared in " + pick.size() + " files ("
                + pick.stream().map(p -> root.relativize(p).toString().replace('\\', '/'))
                .collect(Collectors.joining(", ")) + ") -- name it through a type that is unique, as Outer."
                + outer + "#member, or lead it with its package, as pkg." + outer + "#member";
    }

    /**
     * The failure message of the record's method with the replaced files loaded first; null if it passed. The
     * replaced source files are compiled together, and alone, into the scratch classes; a resource is copied
     * there under its own path.
     */
    private String inProcess(Map<Path, String> replacedFiles, Record r) throws Exception {
        Path scratch = Files.createTempDirectory("witness-replay");
        try {
            Path classes = Files.createDirectories(scratch.resolve("classes"));
            String classpath = System.getProperty("java.class.path");
            List<String> sources = new ArrayList<>();
            for (Map.Entry<Path, String> entry : replacedFiles.entrySet()) {
                Path file = entry.getKey();
                String replaced = entry.getValue();
                if (file.toString().endsWith(".java")) {
                    Path srcDir = scratch.resolve("src").resolve(packageOf(replaced).replace('.', File.separatorChar));
                    Files.createDirectories(srcDir);
                    Path copy = srcDir.resolve(file.getFileName());
                    Files.write(copy, replaced.getBytes(StandardCharsets.UTF_8));
                    sources.add(copy.toString());
                } else {
                    Path copy = classes.resolve(root.resolve("src/main/resources").relativize(file).toString());
                    Files.createDirectories(copy.getParent());
                    Files.write(copy, replaced.getBytes(StandardCharsets.UTF_8));
                }
            }
            if (!sources.isEmpty()) {
                JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
                if (javac == null) {
                    throw new IllegalStateException("no system Java compiler: the replay runs on a JDK");
                }
                List<String> args = new ArrayList<>(Arrays.asList("-d", classes.toString(), "-cp", classpath,
                        "-encoding", "UTF-8", "-nowarn", "-proc:none"));
                args.addAll(sources);
                ByteArrayOutputStream errors = new ByteArrayOutputStream();
                int code = javac.run(null, null, errors, args.toArray(new String[0]));
                if (code != 0) {
                    throw new Uncompilable(firstError(new String(errors.toByteArray(), StandardCharsets.UTF_8)));
                }
            }
            List<URL> urls = new ArrayList<>();
            urls.add(classes.toUri().toURL());
            for (String entry : classpath.split(File.pathSeparator)) {
                urls.add(new File(entry).toURI().toURL());
            }
            try (URLClassLoader loader = new URLClassLoader(urls.toArray(new URL[0]),
                    ClassLoader.getSystemClassLoader().getParent())) {
                Class<?> request = loader.loadClass("org.junit.runner.Request");
                Object req = request.getMethod("method", Class.class, String.class)
                        .invoke(null, loader.loadClass(testClassName(r)), r.method);
                Object core = loader.loadClass("org.junit.runner.JUnitCore").newInstance();
                Object result = core.getClass().getMethod("run", request).invoke(core, req);
                List<?> failures = (List<?>) result.getClass().getMethod("getFailures").invoke(result);
                if (failures.isEmpty()) {
                    return null;
                }
                Object first = failures.get(0);
                Method message = first.getClass().getMethod("getMessage");
                return String.valueOf(message.invoke(first));
            }
        } finally {
            deleteTree(scratch);
        }
    }

    /**
     * The failure message of the record's method run by its Gradle task over the replaced files; null if it
     * passed. Every file is put back to its exact bytes after the run.
     */
    private String throughGradle(Map<Path, String> replacedFiles, Record r) throws Exception {
        // The server tier's GalactiCraft package runs in a task of its own, the one whose children carry the mod.
        String task = "unit".equals(r.tier) ? "testUnit" : "integration".equals(r.tier) ? "testIntegration"
                : r.file.replace('\\', '/').contains("/test/server/galacticraft/") ? "testServerGalacticraft"
                : "server".equals(r.tier) ? "testServer" : "client".equals(r.tier) ? "testClient" : "testMilestone";
        Path xml = root.resolve("build/test-results/" + task + "/TEST-" + testClassName(r) + ".xml");
        Files.deleteIfExists(xml);
        Path log = log(r);
        Map<Path, byte[]> originals = new java.util.LinkedHashMap<>();
        for (Path file : replacedFiles.keySet()) {
            originals.put(file, Files.readAllBytes(file));
        }
        try {
            for (Map.Entry<Path, String> entry : replacedFiles.entrySet()) {
                Files.write(entry.getKey(), entry.getValue().getBytes(StandardCharsets.UTF_8));
            }
            // The wrapper itself, each argument its own: a whole command line handed to a shell gets its quotes
            // re-quoted on the way, and on Windows the shell then finds no `gradlew.bat` at all.
            String wrapper = root.resolve(File.separatorChar == '\\' ? "gradlew.bat" : "gradlew").toString();
            List<String> cmd = new ArrayList<>(Arrays.asList(wrapper, task, "--tests", "*" + r.testClass + "." + r.method,
                    "--rerun", "-x", "checkTestBindings", "--no-daemon"));
            // The parent build forwards the caller's client pins (window, scale, FBO, language) as
            // witness.* system properties because a child gradle here sees neither this JVM's -P flags
            // nor its ORG_GRADLE_PROJECT_* environment (measured: the outer build maps the env var to
            // the project property, the child still boots 640x480). Without them a window-dependent
            // client record replays at the child's default window and reports DIFFERENT on cursor
            // geometry alone. Absent pins add nothing, so a default replay's command line is unchanged.
            for (String knob : new String[] {"clientWindowWidth", "clientWindowHeight", "clientGuiScale",
                    "clientFbo", "clientLang"}) {
                String pinned = System.getProperty("witness." + knob);
                if (pinned != null && !pinned.isEmpty()) {
                    cmd.add("-P" + knob + "=" + pinned);
                }
            }
            Process p = new ProcessBuilder(cmd).directory(root.toFile()).redirectErrorStream(true)
                    .redirectOutput(log.toFile()).start();
            if (!p.waitFor(40, TimeUnit.MINUTES)) {
                String killed = killDescendants();
                p.destroyForcibly();
                throw new IllegalStateException("the run exceeded 40 minutes; " + killed);
            }
        } finally {
            for (Map.Entry<Path, byte[]> entry : originals.entrySet()) {
                Files.write(entry.getKey(), entry.getValue());
            }
        }
        if (!Files.isRegularFile(xml)) {
            String output = Files.isRegularFile(log) ? new String(Files.readAllBytes(log), StandardCharsets.UTF_8) : "";
            if (output.contains("Compilation failed")) {
                throw new Uncompilable(firstError(output));
            }
            throw new IllegalStateException("no result for " + testClassName(r) + " (a task that failed first; see "
                    + root.relativize(log) + ")");
        }
        NodeList cases = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml.toFile())
                .getElementsByTagName("testcase");
        for (int i = 0; i < cases.getLength(); i++) {
            Element testcase = (Element) cases.item(i);
            if (!r.method.equals(testcase.getAttribute("name"))) {
                continue;
            }
            NodeList failures = testcase.getElementsByTagName("failure");
            return failures.getLength() == 0 ? null : ((Element) failures.item(0)).getAttribute("message");
        }
        throw new IllegalStateException("the method did not run");
    }

    private Path log(Record r) {
        return root.resolve("build/witness-replay-" + r.testClass + ".log");
    }

    /** The first line of a compiler's output that names an error, else the output's start. */
    private static String firstError(String output) {
        for (String line : output.split("\\R")) {
            if (line.contains("error:")) {
                return line.trim();
            }
        }
        return output.substring(0, Math.min(300, output.length())).trim();
    }

    /**
     * Kills every process this JVM started, children's children included, and says how many. A Gradle run past
     * its cap leaves its daemon, its test JVM and the game it booted running when only the wrapper is destroyed,
     * and every run after it then fails at once on the locks they hold. Java 8 gives no child's id, so the tree
     * is read from the operating system, rooted at this JVM's own.
     */
    private String killDescendants() {
        try {
            String self = java.lang.management.ManagementFactory.getRuntimeMXBean().getName().split("@")[0];
            boolean windows = File.separatorChar == '\\';
            String listing = new String(readAll(new ProcessBuilder(windows
                    ? Arrays.asList("powershell", "-NoProfile", "-Command",
                    "Get-CimInstance Win32_Process | ForEach-Object { '{0} {1}' -f $_.ProcessId, $_.ParentProcessId }")
                    : Arrays.asList("ps", "-A", "-o", "pid=", "-o", "ppid=")).start().getInputStream()),
                    StandardCharsets.UTF_8);
            java.util.Map<String, List<String>> children = new java.util.HashMap<>();
            for (String line : listing.split("\\R")) {
                String[] pp = line.trim().split("\\s+");
                if (pp.length == 2) {
                    children.computeIfAbsent(pp[1], k -> new ArrayList<>()).add(pp[0]);
                }
            }
            List<String> tree = new ArrayList<>();
            java.util.Deque<String> todo = new java.util.ArrayDeque<>(children.getOrDefault(self, new ArrayList<>()));
            while (!todo.isEmpty()) {
                String pid = todo.pop();
                if (!tree.contains(pid)) {
                    tree.add(pid);
                    todo.addAll(children.getOrDefault(pid, new ArrayList<>()));
                }
            }
            if (tree.isEmpty()) {
                return "it had started no process still running";
            }
            List<String> kill = new ArrayList<>(windows ? Arrays.asList("taskkill", "/F") : Arrays.asList("kill", "-9"));
            for (String pid : tree) {
                kill.addAll(windows ? Arrays.asList("/PID", pid) : java.util.Collections.singletonList(pid));
            }
            new ProcessBuilder(kill).redirectErrorStream(true).start().waitFor(1, TimeUnit.MINUTES);
            return "killed the " + tree.size() + " process(es) it had started";
        } catch (IOException | InterruptedException | RuntimeException e) {
            return "the processes it started could not be killed (" + e + "); they may still hold the build's locks";
        }
    }

    private String testClassName(Record r) {
        String path = r.file.replace('\\', '/');
        String rel = path.substring(path.indexOf("src/test/java/") + "src/test/java/".length());
        return rel.substring(0, rel.length() - ".java".length()).replace('/', '.');
    }

    private static String packageOf(String src) {
        // NOT-A-PROBE-REPLY: Java source -- its package declaration.
        Matcher m = Pattern.compile("^\\s*package\\s+([\\w.]+)\\s*;", Pattern.MULTILINE).matcher(src);
        return m.find() ? m.group(1) : "";
    }

    private static void deleteTree(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            for (Path p : walk.sorted((a, b) -> b.getNameCount() - a.getNameCount()).collect(Collectors.toList())) {
                Files.deleteIfExists(p);
            }
        }
    }
}
