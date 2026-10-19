package dev.stannismod.stellurgy.test.contract;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Where a red-witness record points: the one place in the tree its {@code member} and {@code at} name, or why
 * there is none. Every reader of a record -- the bindings check that locates them all, the replay that applies
 * them -- asks this, so a record means one thing to all of them.
 *
 * <p><b>The address.</b> {@code Type#name} names every declaration called {@code name} whose innermost NAMED
 * enclosing type is {@code Type}: its methods and constructors (every overload), its fields (the declaration
 * through the {@code ,} or {@code ;} that ends it, so a fragment can be a constant or a table row), its enum
 * constants (arguments and body). A member of a nested named type belongs to that type, never to its outer one;
 * a method of an anonymous class or of an enum constant's body belongs to the named type around it, and is
 * reached through the member that contains it. {@code Type} is a simple name -- a top-level type first, else
 * the one nested type of that name -- or a path {@code Outer.Inner}, optionally led by a package
 * ({@code dev.x.Outer.Inner}), for a name declared more than once. {@code Type#name(A, B)} keeps only the
 * methods and constructors whose parameter types are those simple names, in order ({@code ()} for none;
 * generics are ignored). A resource is {@code path#key} under {@code src/main/resources}: in a {@code .lang},
 * {@code .cfg} or {@code .properties} file the value of that key's line, in any other the whole file, which must
 * contain the key.</p>
 *
 * <p><b>The fragment.</b> {@code at}, whitespace-insensitive, must occur exactly ONCE across everything the
 * address names. An occurrence that starts inside a comment is not one, and no declaration is found inside a
 * comment; a fragment may end in a comment it copied. Several overloads are thus one search, and the fragment
 * says which of them it is in.</p>
 *
 * <p><b>What it does not see.</b> A comment between two tokens is not whitespace, so a fragment copied across
 * one matches only with the comment in it. A declaration is found by its shape in the source, not by a
 * compiler: a name declared inside a local class is that class's.</p>
 */
public final class WitnessLocator {

    /** What a record points at: the file its member is in, and its fragment's single occurrence there. */
    public static final class Located {
        /** The file of the member's type or resource; null when no type or resource answers the address. */
        public final Path file;
        /** The fragment's span in {@link #file}; both -1 unless {@link #problem} is null. */
        public final int start;
        public final int end;
        /** Null when the fragment occurs exactly once; otherwise why the record does not locate. */
        public final String problem;

        private Located(Path file, int start, int end, String problem) {
            this.file = file;
            this.start = start;
            this.end = end;
            this.problem = problem;
        }
    }

    /** Where a member may be declared: the roots the test runtime compiles, the test root last. */
    private static String[] roots() {
        return new String[]{"src/main/java", "valkyrienskies/src/main/java", "testframework/src/main/java",
                "src/test/java"};
    }

    /**
     * A named type's declaration, in source with comments and literals blanked. A constant: a compiled
     * {@link Pattern} is immutable.
     */
    private static final Pattern TYPE_DECL = Pattern.compile("(?<![\\w$.])(class|interface|enum)\\s+([A-Za-z_$][\\w$]*)");

    /** A constant: a compiled {@link Pattern} is immutable. */
    private static final Pattern IDENT = Pattern.compile("[A-Za-z_$][\\w$]*");

    private final Path root;
    /** Every file of the roots that declares a named type, by that type's simple name; built once, on first use. */
    private Map<String, List<Path>> declaring;

    public WitnessLocator(Path root) {
        this.root = root;
    }

    /** Where {@code member} and {@code at} point; see the class javadoc for the address. */
    public Located locate(String member, String at) throws IOException {
        int hash = member.lastIndexOf('#');
        if (hash < 0) {
            return new Located(null, -1, -1, "MISSING no # in " + member);
        }
        String owner = member.substring(0, hash);
        String name = member.substring(hash + 1);
        if (owner.contains("/")) {
            return locateResource(owner, name, at);
        }
        String signature = null;
        int paren = name.indexOf('(');
        if (paren >= 0) {
            signature = name.substring(paren + 1, name.lastIndexOf(')'));
            name = name.substring(0, paren).trim();
        }
        List<Type> types = resolveType(owner);
        if (types.isEmpty()) {
            return new Located(null, -1, -1, "MISSING no type " + owner);
        }
        if (types.size() > 1) {
            return new Located(null, -1, -1, "AMBIGUOUS type " + owner + " is declared in " + types.stream()
                    .map(t -> root.relativize(t.file).toString().replace('\\', '/')).collect(Collectors.joining(", "))
                    + " -- address it by its enclosing type, Outer." + owner.substring(owner.lastIndexOf('.') + 1));
        }
        Type type = types.get(0);
        Source src = type.source;
        List<int[]> spans = new ArrayList<>(methodSpans(src, type, name, signature));
        if (signature == null) {
            spans.addAll(fieldSpans(src, type, name));
        }
        if (spans.isEmpty()) {
            return new Located(type.file, -1, -1, "MISSING no member " + member);
        }
        return fragmentIn(type.file, src.text, src.code, spans, at, member);
    }

    /**
     * The fragment's occurrences in {@code text} within the spans, an occurrence that STARTS in a comment
     * ({@code code} differs from {@code text} there) not counted. The text, not the blanked code, is searched:
     * a fragment may end in a comment it copied, and a comment between two tokens is not whitespace between
     * them.
     */
    private Located fragmentIn(Path file, String text, String code, List<int[]> spans, String at, String member) {
        // NOT-A-PROBE-REPLY: Java source -- the record's fragment, whitespace-insensitive, inside its member.
        Pattern fragment = Pattern.compile(Arrays.stream(at.trim().split("\\s+")).map(Pattern::quote)
                .collect(Collectors.joining("\\s*")));
        List<int[]> hits = new ArrayList<>();
        for (int[] span : merged(spans)) {
            Matcher m = fragment.matcher(text);
            m.region(span[0], span[1]);
            while (m.find()) {
                if (code.charAt(m.start()) == text.charAt(m.start())) {
                    hits.add(new int[]{m.start(), m.end()});
                }
            }
        }
        if (hits.size() != 1) {
            return new Located(file, -1, -1, (hits.isEmpty() ? "MISSING" : "AMBIGUOUS") + " the fragment occurs "
                    + hits.size() + " times in " + member);
        }
        return new Located(file, hits.get(0)[0], hits.get(0)[1], null);
    }

    /** Overlapping spans as one (an enum constant's body is also its declaration's), in order. */
    private static List<int[]> merged(List<int[]> spans) {
        List<int[]> sorted = new ArrayList<>(spans);
        sorted.sort((a, b) -> Integer.compare(a[0], b[0]));
        List<int[]> out = new ArrayList<>();
        for (int[] s : sorted) {
            int[] last = out.isEmpty() ? null : out.get(out.size() - 1);
            if (last != null && s[0] <= last[1]) {
                last[1] = Math.max(last[1], s[1]);
            } else {
                out.add(new int[]{s[0], s[1]});
            }
        }
        return out;
    }

    private Located locateResource(String path, String key, String at) throws IOException {
        Path file = root.resolve("src/main/resources").resolve(path);
        if (!Files.isRegularFile(file)) {
            return new Located(null, -1, -1, "MISSING no resource src/main/resources/" + path);
        }
        String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        int[] span;
        if (path.endsWith(".lang") || path.endsWith(".cfg") || path.endsWith(".properties")) {
            Matcher line = Pattern.compile("(?m)^[ \\t]*" + Pattern.quote(key) + "[ \\t]*=").matcher(text);
            if (!line.find()) {
                return new Located(file, -1, -1, "MISSING no key " + key + " in " + path);
            }
            int eol = text.indexOf('\n', line.end());
            span = new int[]{line.end(), eol < 0 ? text.length() : eol};
        } else {
            if (!text.contains(key)) {
                return new Located(file, -1, -1, "MISSING no key " + key + " in " + path);
            }
            span = new int[]{0, text.length()};
        }
        return fragmentIn(file, text, text, Collections.singletonList(span), at, path + "#" + key);
    }

    // ---- types ----------------------------------------------------------------------------------------------

    /** One file's source in the two views a search needs, offsets equal to the file's. */
    private static final class Source {
        /** The file as it is: where a fragment is searched. */
        final String text;
        /** Comments blanked: where a fragment's start is told from a comment's. */
        final String code;
        /** Comments and the contents of string and char literals blanked: where structure is read. */
        final String skel;
        final List<Type> types = new ArrayList<>();

        Source(String text) {
            this.text = text;
            this.code = blank(text, false);
            this.skel = blank(text, true);
        }
    }

    /** A named type's declaration: its body's braces, and the named type it is declared in. */
    private static final class Type {
        Path file;
        Source source;
        String name;
        boolean isEnum;
        int open;
        int close;
        Type parent;
    }

    private List<Type> resolveType(String owner) throws IOException {
        List<String> segs = new ArrayList<>(Arrays.asList(owner.split("\\.")));
        StringBuilder pkg = new StringBuilder();
        while (segs.size() > 1 && Character.isLowerCase(segs.get(0).charAt(0))) {
            pkg.append(segs.remove(0)).append('/');
        }
        List<Type> current = new ArrayList<>();
        if (pkg.length() > 0) {
            for (String base : roots()) {
                Path file = root.resolve(base).resolve(pkg + segs.get(0) + ".java");
                if (Files.isRegularFile(file)) {
                    for (Type t : parse(file).types) {
                        if (t.parent == null && t.name.equals(segs.get(0))) {
                            current.add(t);
                        }
                    }
                }
            }
        } else {
            List<Type> top = new ArrayList<>();
            List<Type> nested = new ArrayList<>();
            for (Path file : declaring().getOrDefault(segs.get(0), Collections.emptyList())) {
                for (Type t : parse(file).types) {
                    if (t.name.equals(segs.get(0))) {
                        (t.parent == null ? top : nested).add(t);
                    }
                }
            }
            current = top.isEmpty() ? nested : top;
        }
        for (String seg : segs.subList(1, segs.size())) {
            List<Type> next = new ArrayList<>();
            for (Type outer : current) {
                for (Type t : outer.source.types) {
                    if (t.parent == outer && t.name.equals(seg)) {
                        next.add(t);
                    }
                }
            }
            current = next;
        }
        return current;
    }

    private Map<String, List<Path>> declaring() throws IOException {
        if (declaring == null) {
            Map<String, List<Path>> index = new HashMap<>();
            for (String base : roots()) {
                Path dir = root.resolve(base);
                if (!Files.isDirectory(dir)) {
                    continue;
                }
                List<Path> files;
                try (Stream<Path> walk = Files.walk(dir)) {
                    files = walk.filter(p -> p.toString().endsWith(".java")).collect(Collectors.toList());
                }
                for (Path file : files) {
                    String skel = blank(new String(Files.readAllBytes(file), StandardCharsets.UTF_8), true);
                    Matcher m = TYPE_DECL.matcher(skel);
                    while (m.find()) {
                        List<Path> list = index.computeIfAbsent(m.group(2), k -> new ArrayList<>());
                        if (!list.contains(file)) {
                            list.add(file);
                        }
                    }
                }
            }
            declaring = index;
        }
        return declaring;
    }

    private static Source parse(Path file) throws IOException {
        Source src = new Source(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
        Matcher m = TYPE_DECL.matcher(src.skel);
        while (m.find()) {
            int open = src.skel.indexOf('{', m.end());
            if (open < 0) {
                continue;
            }
            Type t = new Type();
            t.file = file;
            t.source = src;
            t.name = m.group(2);
            t.isEnum = "enum".equals(m.group(1));
            t.open = open;
            t.close = matching(src.skel, open, '{', '}');
            src.types.add(t);
        }
        for (Type t : src.types) {
            t.parent = innermost(src, t.open - 1, t);
        }
        return src;
    }

    /** The innermost named type whose body contains {@code pos}, other than {@code self}; null at top level. */
    private static Type innermost(Source src, int pos, Type self) {
        Type best = null;
        for (Type t : src.types) {
            if (t != self && t.open < pos && pos < t.close && (best == null || t.open > best.open)) {
                best = t;
            }
        }
        return best;
    }

    // ---- members --------------------------------------------------------------------------------------------

    /** The bodies of {@code type}'s methods and constructors called {@code name}, narrowed by {@code signature}. */
    private static List<int[]> methodSpans(Source src, Type type, String name, String signature) {
        String s = src.skel;
        List<int[]> out = new ArrayList<>();
        Matcher m = Pattern.compile("(?<![\\w$.])" + Pattern.quote(name) + "\\s*\\(").matcher(s);
        m.region(type.open + 1, type.close);
        while (m.find()) {
            if (innermost(src, m.start(), null) != type || !declarationLead(s, m.start())) {
                continue;
            }
            int open = m.end() - 1;
            int close = matching(s, open, '(', ')');
            int i = skipSpace(s, close + 1);
            if (s.startsWith("throws", i)) {
                while (i < s.length() && s.charAt(i) != '{' && s.charAt(i) != ';') {
                    i++;
                }
            }
            if (i >= s.length() || s.charAt(i) != '{') {
                continue;
            }
            if (signature != null && !parameterTypes(s.substring(open + 1, close)).equals(parameterTypes(signature))) {
                continue;
            }
            out.add(new int[]{i + 1, matching(s, i, '{', '}')});
        }
        return out;
    }

    /**
     * Whether the name at {@code at} stands where a declaration's name does: after a type, a modifier or an
     * annotation, or first in its member -- never after an operator, a {@code (} or a {@code ,} (a call), and
     * never after {@code new} (an anonymous class's creation).
     */
    private static boolean declarationLead(String s, int at) {
        int i = at - 1;
        while (i >= 0 && Character.isWhitespace(s.charAt(i))) {
            i--;
        }
        if (i < 0) {
            return true;
        }
        char c = s.charAt(i);
        if (Character.isJavaIdentifierPart(c)) {
            int w = i;
            while (w >= 0 && Character.isJavaIdentifierPart(s.charAt(w))) {
                w--;
            }
            String word = s.substring(w + 1, i + 1);
            return !"new".equals(word) && !"return".equals(word) && !"throw".equals(word) && !"else".equals(word);
        }
        return c == '>' || c == ']' || c == ')' || c == ';' || c == '{' || c == '}';
    }

    /**
     * {@code type}'s fields called {@code name} (the declaration through the {@code ,} or {@code ;} ending it)
     * and, in an enum, its constant of that name (arguments and body). Only at the type body's own level, so a
     * local variable or a parameter of that name is never one.
     */
    private static List<int[]> fieldSpans(Source src, Type type, String name) {
        String s = src.skel;
        int constantsEnd = type.isEnum ? statementEnd(s, type.open + 1, type.close, true) : type.open;
        List<int[]> out = new ArrayList<>();
        Matcher m = Pattern.compile("(?<![\\w$.])" + Pattern.quote(name) + "(?![\\w$])").matcher(s);
        m.region(type.open + 1, type.close);
        while (m.find()) {
            if (!atTypeLevel(s, type.open, m.start())) {
                continue;
            }
            int next = skipSpace(s, m.end());
            char c = next < s.length() ? s.charAt(next) : ';';
            boolean constant = m.start() < constantsEnd && (c == '(' || c == '{' || c == ',' || c == ';' || c == '}');
            boolean field = !constant && (c == ';' || c == ',' || (c == '=' && !s.startsWith("==", next)));
            if (constant || field) {
                out.add(new int[]{m.start(), statementEnd(s, m.start(), type.close, false)});
            }
        }
        return out;
    }

    /** Whether {@code pos} is directly in the body opened at {@code open}: one brace deep, no bracket open. */
    private static boolean atTypeLevel(String s, int open, int pos) {
        int braces = 0;
        int parens = 0;
        for (int i = open; i < pos; i++) {
            char c = s.charAt(i);
            braces += c == '{' ? 1 : c == '}' ? -1 : 0;
            parens += c == '(' || c == '[' ? 1 : c == ')' || c == ']' ? -1 : 0;
        }
        return braces == 1 && parens == 0;
    }

    /**
     * Just past the {@code ;} (or, for a field, the {@code ,}) ending the declaration at {@code from}, at bracket
     * depth zero; {@code limit} when none does. {@code constantsOnly}: the end of an enum's constant list, its
     * {@code ;}, or {@code limit}.
     */
    private static int statementEnd(String s, int from, int limit, boolean constantsOnly) {
        int depth = 0;
        int angle = 0;
        for (int i = from; i < limit; i++) {
            char c = s.charAt(i);
            if (c == '(' || c == '{' || c == '[') {
                depth++;
            } else if (c == ')' || c == '}' || c == ']') {
                depth--;
            } else if (c == '<') {
                angle++;
            } else if (c == '>' && angle > 0) {
                angle--;
            } else if (depth == 0 && (c == ';' || (!constantsOnly && c == ',' && angle == 0))) {
                return constantsOnly ? i : i + 1;
            }
        }
        return limit;
    }

    /** The simple names of a parameter list's types, generics, annotations, modifiers and names dropped. */
    private static List<String> parameterTypes(String params) {
        String flat = stripGenerics(params).replaceAll("@[\\w$.]+(\\s*\\([^)]*\\))?", " ")
                .replaceAll("\\bfinal\\b", " ").trim();
        List<String> out = new ArrayList<>();
        if (flat.isEmpty()) {
            return out;
        }
        for (String p : flat.split(",")) {
            String type = p.trim().replaceAll("\\s*(\\[\\s*]|\\.\\.\\.)\\s*", "$1 ").trim();
            Matcher words = IDENT.matcher(type);
            List<String> idents = new ArrayList<>();
            while (words.find()) {
                idents.add(words.group());
            }
            // "Type name" declares; "Type" alone is how an address writes it.
            boolean declared = idents.size() > 1 && type.matches(".*\\s[A-Za-z_$][\\w$]*$");
            String t = declared ? type.substring(0, type.lastIndexOf(' ')).trim() : type;
            t = t.replaceAll("\\s+", "");
            out.add(t.substring(t.lastIndexOf('.', t.endsWith("...") ? t.length() - 4 : t.length() - 1) + 1));
        }
        return out;
    }

    private static String stripGenerics(String s) {
        StringBuilder out = new StringBuilder();
        int depth = 0;
        for (char c : s.toCharArray()) {
            if (c == '<') {
                depth++;
            } else if (c == '>') {
                depth--;
            } else if (depth == 0) {
                out.append(c);
            }
        }
        return out.toString();
    }

    // ---- text -----------------------------------------------------------------------------------------------

    private static int skipSpace(String s, int i) {
        while (i < s.length() && Character.isWhitespace(s.charAt(i))) {
            i++;
        }
        return i;
    }

    /** The index of the bracket closing the one at {@code open}; the text's length when it never closes. */
    private static int matching(String s, int open, char in, char out) {
        int depth = 0;
        for (int i = open; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == in) {
                depth++;
            } else if (c == out && --depth == 0) {
                return i;
            }
        }
        return s.length();
    }

    /**
     * {@code src} with every comment blanked to spaces (line breaks kept), and with {@code literals} the
     * contents of every string and char literal too; offsets are unchanged.
     */
    static String blank(String src, boolean literals) {
        char[] out = src.toCharArray();
        int n = src.length();
        int i = 0;
        while (i < n) {
            char c = src.charAt(i);
            if (c == '"' || c == '\'') {
                int j = i + 1;
                while (j < n && src.charAt(j) != c && src.charAt(j) != '\n') {
                    j += src.charAt(j) == '\\' ? 2 : 1;
                }
                if (literals) {
                    for (int k = i + 1; k < Math.min(j, n); k++) {
                        out[k] = ' ';
                    }
                }
                i = j + 1;
            } else if (src.startsWith("//", i)) {
                int j = src.indexOf('\n', i);
                j = j < 0 ? n : j;
                Arrays.fill(out, i, j, ' ');
                i = j;
            } else if (src.startsWith("/*", i)) {
                int j = src.indexOf("*/", i + 2);
                j = j < 0 ? n : j + 2;
                for (int k = i; k < j; k++) {
                    out[k] = src.charAt(k) == '\n' ? '\n' : ' ';
                }
                i = j;
            } else {
                i++;
            }
        }
        return new String(out);
    }
}
