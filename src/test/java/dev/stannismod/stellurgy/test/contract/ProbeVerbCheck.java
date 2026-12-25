package dev.stannismod.stellurgy.test.contract;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Offline cross-check between probe commands written in {@code src/test} and the probe's command tables:
 * {@code TestProbeCommand}'s top-level {@code switch (args[0].toLowerCase())} case labels and
 * {@code ProbeVerbKind.of(String[])} (invoked directly on its own enum class, which holds no game statics).
 * Runs inside {@code checkTestBindings} with no server, client or game boot.
 *
 * <p><b>What is read and what is not.</b> String concatenation expressions starting with {@code stellurgytest}
 * that sit directly inside the argument list of a probe-executing helper call ({@code read}, {@code arrange},
 * {@code act}, {@code exec}, {@code execute}, {@code command}, {@code arranged}, {@code send},
 * {@code serverCommand}, {@code clientCommand}) are read. Annotations, comments, char literals, label strings
 * (for example the first argument of {@code Reply.of}) and negative tests ({@code expectServerRefusal}, which
 * expects a refusal and may name an unclassified verb on purpose) are not judged. A pure literal command is
 * checked against {@code ProbeVerbKind.of} for {@code UNCLASSIFIED}; a command with a dynamic tail is checked
 * on its leading complete words against the top-level groups (a verb whose words live in a runtime variable
 * cannot be classified without running it).</p>
 */
public final class ProbeVerbCheck {

    private static final String PROBE_PREFIX = "stellurgytest";
    private static final String VERB_KIND_CLASS = "dev.stannismod.stellurgy.command.test.ProbeVerbKind";

    /** A constant: a compiled {@link Pattern} is immutable. */
    private static final Pattern FIRST_WORD = Pattern.compile("[A-Za-z0-9_-]+");

    private ProbeVerbCheck() {
    }

    /** The result of scanning one Java source text, with counts for everything skipped. */
    public static final class Scan {
        public final List<String> problems;
        public final int literalChecked;
        public final int dynamicChecked;
        public final int refusalSkipped;
        public final int nonCommandSkipped;

        Scan(List<String> problems, int literalChecked, int dynamicChecked, int refusalSkipped,
             int nonCommandSkipped) {
            this.problems = Collections.unmodifiableList(new ArrayList<>(problems));
            this.literalChecked = literalChecked;
            this.dynamicChecked = dynamicChecked;
            this.refusalSkipped = refusalSkipped;
            this.nonCommandSkipped = nonCommandSkipped;
        }
    }

    /**
     * Reads the top-level {@code case "..."} labels of {@code switch (args[0].toLowerCase())} in
     * {@code TestProbeCommand.java}: labels at brace depth 1 of that switch only (nested switches and cases
     * after its closing brace do not belong to it), returned lowercase.
     */
    public static Set<String> topLevelCases(String testProbeCommandSource) {
        List<String[]> t = lexJava(testProbeCommandSource);
        Set<String> out = new TreeSet<>();
        for (int i = 0; i + 11 < t.size(); i++) {
            if (!isId(t, i, "switch") || !isP(t, i + 1, "(") || !isId(t, i + 2, "args")
                    || !isP(t, i + 3, "[") || !"N".equals(t.get(i + 4)[0]) || !"0".equals(t.get(i + 4)[1])
                    || !isP(t, i + 5, "]")
                    || !isP(t, i + 6, ".") || !isId(t, i + 7, "toLowerCase") || !isP(t, i + 8, "(")
                    || !isP(t, i + 9, ")") || !isP(t, i + 10, ")") || !isP(t, i + 11, "{")) {
                continue;
            }
            int depth = 0;
            for (int k = i + 11; k < t.size(); k++) {
                if (isP(t, k, "{")) {
                    depth++;
                } else if (isP(t, k, "}")) {
                    depth--;
                    if (depth == 0) {
                        break;
                    }
                } else if (depth == 1 && isId(t, k, "case") && k + 1 < t.size()
                        && "STR".equals(t.get(k + 1)[0])) {
                    out.add(t.get(k + 1)[1].toLowerCase(Locale.ROOT));
                }
            }
            break;
        }
        return out;
    }

    /**
     * Judges the literal {@code stellurgytest ...} commands in {@code javaSource} against {@code topLevelGroups}
     * and {@code ProbeVerbKind.of}. Calls the production {@code ProbeVerbKind.of} through reflection on its
     * enum type (never {@code TestProbeCommand}, which carries Minecraft handlers).
     */
    public static Scan inspectSource(String javaSource, Set<String> topLevelGroups) {
        List<String[]> toks = stripAnnotations(lexJava(javaSource));
        Method of = probeVerbOfMethod();
        List<String> problems = new ArrayList<>();
        int literal = 0;
        int dynamic = 0;
        int refusal = 0;
        int nonCommand = 0;

        for (int i = 0; i < toks.size(); i++) {
            if (!"STR".equals(toks.get(i)[0])) {
                continue;
            }
            String text = toks.get(i)[1];
            if (!text.startsWith(PROBE_PREFIX + " ") && !text.equals(PROBE_PREFIX)) {
                continue;
            }
            String callName = enclosingCallName(toks, i);
            if (callName == null || !isCommandCall(callName)) {
                nonCommand++;
                continue;
            }
            if ("expectServerRefusal".equals(callName)) {
                refusal++;
                continue;
            }
            StringBuilder sb = new StringBuilder(text);
            boolean hasDynamicTail = false;
            int j = i;
            while (j + 2 < toks.size() && isP(toks, j + 1, "+")) {
                String[] rhs = toks.get(j + 2);
                if ("STR".equals(rhs[0])) {
                    sb.append(rhs[1]);
                    j += 2;
                } else {
                    hasDynamicTail = true;
                    break;
                }
            }
            String literalPart = sb.toString();
            String completePart = literalPart;
            if (hasDynamicTail) {
                int lastSpace = literalPart.lastIndexOf(' ');
                completePart = lastSpace >= 0 ? literalPart.substring(0, lastSpace) : "";
            }
            if (completePart.length() <= PROBE_PREFIX.length()) {
                continue;
            }
            String rest = completePart.substring(PROBE_PREFIX.length()).trim();
            if (rest.isEmpty()) {
                continue;
            }
            String[] words = rest.split("\\s+");
            String top = words[0].toLowerCase(Locale.ROOT);
            boolean badTop = !topLevelGroups.contains(top) || !FIRST_WORD.matcher(words[0]).matches();
            if (badTop) {
                problems.add("probe command literal '" + literalPart + "' has top-level group '" + words[0]
                        + "' which is not a top-level case of TestProbeCommand");
                continue;
            }
            if (!hasDynamicTail) {
                literal++;
                String kindName = invokeVerbKind(of, words);
                if ("UNCLASSIFIED".equals(kindName)) {
                    problems.add("probe command literal '" + literalPart + "' classifies as UNCLASSIFIED in"
                            + " ProbeVerbKind (words after stellurgytest: " + rest + ")");
                }
            } else {
                dynamic++;
            }
        }
        return new Scan(problems, literal, dynamic, refusal, nonCommand);
    }

    /**
     * Scans every {@code .java} under {@code src/test/java} against the top-level groups of
     * {@code TestProbeCommand.java}, appending each problem to {@code failures} and returning a summary line
     * with exact counts and the check's stated limits.
     */
    public static String check(Path root, List<String> failures) {
        Path commandFile = root.resolve("src/main/java/dev/stannismod/stellurgy/command/test/TestProbeCommand.java");
        Set<String> topGroups;
        try {
            if (!Files.isRegularFile(commandFile)) {
                failures.add("probe verb check: " + commandFile + " does not exist -- top-level groups unread");
                return "probe verbs: FAILED (TestProbeCommand.java not found)";
            }
            topGroups = topLevelCases(new String(Files.readAllBytes(commandFile), StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException ex) {
            failures.add("probe verb check: failed reading top-level groups from TestProbeCommand: " + ex);
            return "probe verbs: FAILED (TestProbeCommand unreadable)";
        }
        if (topGroups.isEmpty()) {
            failures.add("probe verb check: no top-level case labels read from switch (args[0].toLowerCase())"
                    + " in TestProbeCommand.java -- refusing to judge against an empty group set");
            return "probe verbs: FAILED (0 top-level groups read)";
        }

        List<Path> files = new ArrayList<>();
        Path testRoot = root.resolve("src/test/java");
        if (!Files.isDirectory(testRoot)) {
            failures.add("probe verb check: " + testRoot + " is not a directory -- no tests were scanned");
            return "probe verbs: FAILED (src/test/java missing)";
        }
        try (Stream<Path> s = Files.walk(testRoot)) {
            for (Path p : (Iterable<Path>) s.filter(p -> p.toString().endsWith(".java"))::iterator) {
                files.add(p);
            }
        } catch (IOException ex) {
            failures.add("probe verb check: walking src/test/java failed: " + ex);
        }
        Collections.sort(files);

        int filesScanned = 0;
        int literal = 0;
        int dynamic = 0;
        int refusal = 0;
        int nonCommand = 0;
        int problems = 0;
        for (Path p : files) {
            Scan scan;
            try {
                scan = inspectSource(new String(Files.readAllBytes(p), StandardCharsets.UTF_8), topGroups);
            } catch (IOException | RuntimeException ex) {
                failures.add("probe verb check failed on " + testRoot.relativize(p) + ": " + ex.getMessage());
                problems++;
                continue;
            }
            filesScanned++;
            literal += scan.literalChecked;
            dynamic += scan.dynamicChecked;
            refusal += scan.refusalSkipped;
            nonCommand += scan.nonCommandSkipped;
            for (String prob : scan.problems) {
                problems++;
                failures.add("probe verb " + testRoot.relativize(p).toString().replace('\\', '/') + ": " + prob);
            }
        }
        return String.format("probe verbs: %d files, %d top-level groups from TestProbeCommand, %d pure literal"
                        + " commands checked via ProbeVerbKind.of + %d dynamic commands checked on leading"
                        + " complete words (%d expectServerRefusal skipped, %d non-command/label strings"
                        + " skipped), problems=%d; NOT followed: commands assigned to local variables or"
                        + " verbs assembled entirely in runtime variables",
                filesScanned, topGroups.size(), literal, dynamic, refusal, nonCommand, problems);
    }

    private static Method probeVerbOfMethod() {
        try {
            Class<?> cls = Class.forName(VERB_KIND_CLASS, true, ProbeVerbCheck.class.getClassLoader());
            Method m = cls.getDeclaredMethod("of", String[].class);
            m.setAccessible(true);
            return m;
        } catch (ClassNotFoundException | NoSuchMethodException ex) {
            throw new IllegalStateException("cannot load " + VERB_KIND_CLASS + "#of(String[]) -- "
                    + "ProbeVerbKind must be on the test classpath and keep its verb table", ex);
        }
    }

    private static String invokeVerbKind(Method of, String[] words) {
        try {
            Object kind = of.invoke(null, (Object) words);
            return String.valueOf(kind);
        } catch (IllegalAccessException | InvocationTargetException ex) {
            throw new IllegalStateException("ProbeVerbKind.of threw for " + String.join(" ", words), ex);
        }
    }

    private static boolean isCommandCall(String name) {
        return "read".equals(name) || "arrange".equals(name) || "act".equals(name) || "exec".equals(name)
                || "execute".equals(name) || "command".equals(name) || "arranged".equals(name)
                || "send".equals(name) || "serverCommand".equals(name) || "clientCommand".equals(name)
                || "expectServerRefusal".equals(name);
    }

    private static boolean isP(List<String[]> toks, int idx, String text) {
        return "P".equals(toks.get(idx)[0]) && text.equals(toks.get(idx)[1]);
    }

    private static boolean isId(List<String[]> toks, int idx, String text) {
        return "ID".equals(toks.get(idx)[0]) && text.equals(toks.get(idx)[1]);
    }

    private static String enclosingCallName(List<String[]> toks, int from) {
        int depth = 0;
        for (int k = from - 1; k >= 0; k--) {
            if (isP(toks, k, ")")) {
                depth++;
            } else if (isP(toks, k, "(")) {
                if (depth == 0) {
                    if (k > 0 && "ID".equals(toks.get(k - 1)[0])) {
                        return toks.get(k - 1)[1];
                    }
                    return null;
                }
                depth--;
            } else if (depth == 0 && (isP(toks, k, ";") || isP(toks, k, "{") || isP(toks, k, "}"))) {
                return null;
            }
        }
        return null;
    }

    /** Removes {@code @Name(...)} spans from a token stream so annotation strings are never read as commands. */
    private static List<String[]> stripAnnotations(List<String[]> toks) {
        List<String[]> out = new ArrayList<>();
        int i = 0;
        while (i < toks.size()) {
            if (!isP(toks, i, "@")) {
                out.add(toks.get(i));
                i++;
                continue;
            }
            int j = i + 1;
            if (j < toks.size() && "ID".equals(toks.get(j)[0])) {
                j++;
                while (j + 1 < toks.size() && isP(toks, j, ".") && "ID".equals(toks.get(j + 1)[0])) {
                    j += 2;
                }
            }
            if (j < toks.size() && isP(toks, j, "(")) {
                int depth = 0;
                while (j < toks.size()) {
                    if (isP(toks, j, "(")) {
                        depth++;
                    } else if (isP(toks, j, ")")) {
                        depth--;
                        if (depth == 0) {
                            j++;
                            break;
                        }
                    }
                    j++;
                }
            }
            i = j;
        }
        return out;
    }

    /** Tokens as {@code {kind, text}} with kind {@code STR}, {@code ID} or {@code P}; comments omitted. */
    private static List<String[]> lexJava(String src) {
        List<String[]> out = new ArrayList<>();
        int i = 0;
        int n = src.length();
        while (i < n) {
            char c = src.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
                continue;
            }
            if (c == '/' && i + 1 < n && src.charAt(i + 1) == '/') {
                while (i < n && src.charAt(i) != '\n') {
                    i++;
                }
                continue;
            }
            if (c == '/' && i + 1 < n && src.charAt(i + 1) == '*') {
                int e = src.indexOf("*/", i + 2);
                i = e < 0 ? n : e + 2;
                continue;
            }
            if (c == '"') {
                StringBuilder sb = new StringBuilder();
                i++;
                while (i < n) {
                    char ch = src.charAt(i);
                    if (ch == '\\') {
                        if (i + 1 < n) {
                            char nx = src.charAt(i + 1);
                            if (nx == 'n' || nx == 't' || nx == 'r') {
                                sb.append(' ');
                            } else if (nx == 'u' && i + 5 < n) {
                                try {
                                    sb.append((char) Integer.parseInt(src.substring(i + 2, i + 6), 16));
                                    i += 4;
                                } catch (NumberFormatException ex) {
                                    sb.append('u');
                                }
                            } else {
                                sb.append(nx);
                            }
                        }
                        i += 2;
                    } else if (ch == '"') {
                        i++;
                        break;
                    } else {
                        sb.append(ch);
                        i++;
                    }
                }
                out.add(new String[]{"STR", sb.toString()});
                continue;
            }
            if (c == '\'') {
                i++;
                while (i < n) {
                    char ch = src.charAt(i);
                    if (ch == '\\') {
                        i += 2;
                    } else if (ch == '\'') {
                        i++;
                        break;
                    } else {
                        i++;
                    }
                }
                out.add(new String[]{"P", "'c'"});
                continue;
            }
            if (Character.isDigit(c)) {
                int st = i++;
                while (i < n && (Character.isLetterOrDigit(src.charAt(i)) || src.charAt(i) == '.'
                        || src.charAt(i) == '_')) {
                    i++;
                }
                out.add(new String[]{"N", src.substring(st, i)});
                continue;
            }
            if (Character.isJavaIdentifierStart(c)) {
                int st = i++;
                while (i < n && Character.isJavaIdentifierPart(src.charAt(i))) {
                    i++;
                }
                out.add(new String[]{"ID", src.substring(st, i)});
                continue;
            }
            out.add(new String[]{"P", String.valueOf(c)});
            i++;
        }
        return out;
    }
}
