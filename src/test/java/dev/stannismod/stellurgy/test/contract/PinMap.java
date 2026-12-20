package dev.stannismod.stellurgy.test.contract;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The map between contract clauses ({@code docs/system}) and the test methods that pin them, judged in
 * both directions.
 *
 * <p>A CLAUSE is an {@code INV-} invariant or a contract clause ({@code HEAT-7}, {@code CON-C14-11}),
 * defined as a list item that opens with its bold anchor or as a heading whose text opens with the
 * anchor followed by whitespace or the end of the line; a {@code MECH-} entry is counted, never owed.
 * Each clause is in one state:</p>
 * <ul>
 *   <li>PINNED -- tagged {@code [T]}, names test METHODS ({@code ClassTest#method}, or
 *       {@code …#method} continuing the previous class; a bare class pins nothing), every named class
 *       and method exists, and at least one named method carries {@link Pins} with the anchor AND a
 *       witness, a {@link RedWitness} or a {@link LegacyWitness}. A clause listing {@code REGIONS:} is pinned only when those methods'
 *       {@link Regions} cover every listed region.</li>
 *   <li>PARTIAL -- as PINNED, for a clause whose {@code REGIONS:} marks some regions {@code PLANNED}: every
 *       region NOT so marked is visited, no PLANNED one is (a visited region is built, and saying otherwise is
 *       BROKEN), and at least one region is not PLANNED. Counted apart from PINNED, so a clause built half way
 *       is neither zero nor whole.</li>
 *   <li>UNPINNED -- carries {@code UNPINNED:} with a dated maintainer ruling, or "pinned by
 *       {@code <ANCHOR>}" where that anchor is PINNED and one of its named methods pins this one too.</li>
 *   <li>BROKEN -- the evidence does not hold (a missing test or method, no pin, no witness, an
 *       unvisited or misspelt region, a malformed region list, a reason off the closed list, or a
 *       {@code FOR:} anchor not committed before the clause).</li>
 *   <li>OWED -- none of the above: debt, reported, never a failure. CARRIED -- a {@code [T]} clause
 *       whose pin evidence is missing while its anchor is held by the carried list: the debt of the
 *       rebase that taught the map its definition form, reported as its own state so it shrinks
 *       visibly as it is disposed. PLANNED -- tagged {@code [PLANNED]}
 *       for a mechanic not built yet. RETIRED, MECH -- counted.</li>
 * </ul>
 *
 * <p>The test side is given as {@link MethodFacts}, read off the compiled classes by reflection
 * ({@link TestBindingsCheck}); nothing here reads a comment.</p>
 *
 * <p>WHAT THIS DOES NOT SEE: whether a test really guards the clause it names (the red witness is that
 * evidence, and replaying it is a tool's job); whether a clause with a quantifier lists its regions at
 * all; the age of a {@code FOR:} that cites a ruling or a design document rather than an anchor; a
 * clause defined in any form other than a bold list item or a heading that opens with its anchor.</p>
 */
public final class PinMap {

    /** The state of one clause. */
    public enum State { PINNED, PARTIAL, UNPINNED, BROKEN, OWED, CARRIED, PLANNED, RETIRED, MECH }

    /**
     * An anchor: a prefix, any middle segments, and a final segment of digits — which may open with ONE
     * capital, as C8's {@code CREW-C1} does, and close with one letter of either case, as
     * {@code MECH-ATM-16b} and {@code INV-STN-0A} do. Without those letters the pattern never matched a
     * crew clause or that station invariant, so they stood outside the map: not pinned, not owed, not
     * refused.
     */
    static final String ANCHOR = "[A-Z][A-Z0-9]*(?:-[A-Z0-9]+)*-[A-Z]?[0-9]+[a-zA-Z]?";
    /** A constant: a compiled {@link Pattern} is immutable (every matcher holds its own state). */
    private static final Pattern DEF = Pattern.compile("^[ \\t]*-[ \\t]*\\*\\*(" + ANCHOR + ")\\b(.*)$");
    /**
     * A clause defined as a heading: its text opens with the anchor, followed by whitespace or the end
     * of the line. The trailing shape is the definition's, not the anchor's -- a heading whose anchor
     * runs on into a longer token ({@code CLOCK-6..9}, a range) names no clause, and reading it as one
     * would mint a clause the doc never wrote.
     * A constant: a compiled {@link Pattern} is immutable.
     */
    private static final Pattern HEADING = Pattern.compile("^#{1,6}[ \\t]*(" + ANCHOR + ")(?:[ \\t]+(.*))?$");
    /** A constant: a compiled {@link Pattern} is immutable. */
    private static final Pattern TAGS = Pattern.compile("\\[([^\\]\\n]*)\\]");
    /** A constant: a compiled {@link Pattern} is immutable. */
    private static final Pattern TEST_REF = Pattern.compile("(?:([\\w./]*)/)?([A-Z]\\w*Test)(?:#(\\w+))?|…#(\\w+)");
    /** A constant: a compiled {@link Pattern} is immutable. */
    private static final Pattern UNPINNED = Pattern.compile("UNPINNED:\\s*(.*)", Pattern.DOTALL);
    /** A constant: a compiled {@link Pattern} is immutable. */
    private static final Pattern RULING = Pattern.compile("maintainer ruling\\s+\\d{4}-\\d{2}-\\d{2}",
            Pattern.CASE_INSENSITIVE);
    /** A constant: a compiled {@link Pattern} is immutable. */
    private static final Pattern PINNED_BY = Pattern.compile("pinned by\\s+`?(" + ANCHOR + ")`?",
            Pattern.CASE_INSENSITIVE);
    /** A constant: a compiled {@link Pattern} is immutable. */
    private static final Pattern CITE = Pattern.compile("\\b(" + ANCHOR + ")\\b");
    /** A constant: a compiled {@link Pattern} is immutable. */
    private static final Pattern FOR = Pattern.compile("\\bFOR:\\s*(.*)", Pattern.DOTALL);
    /** A constant: a compiled {@link Pattern} is immutable. */
    private static final Pattern RETIRED = Pattern.compile("^\\s*(?:—|-)?\\s*retired\\b");
    /**
     * `REGIONS:` followed by one or more code spans, comma-separated; the list is every span.
     * A constant: a compiled {@link Pattern} is immutable.
     */
    private static final Pattern REGIONS_OPEN = Pattern.compile("\\bREGIONS:");
    /** A constant: a compiled {@link Pattern} is immutable. */
    private static final Pattern REGION_SPAN = Pattern.compile("\\s*`([^`\\n]+)`(?:\\s+PLANNED\\b)?\\s*(,)?");
    /**
     * A region the clause owes and the code does not build yet: its span followed by {@code PLANNED}.
     * A constant: a compiled {@link Pattern} is immutable.
     */
    private static final Pattern PLANNED_SPAN = Pattern.compile("`([^`\\n]+)`\\s+PLANNED\\b");

    private PinMap() {
    }

    /** One clause as its doc defines it: the text inside the bold, and the rest of the item. */
    public static final class Clause {
        final String anchor;
        final String doc;
        final String inside;
        final String body;

        Clause(String anchor, String doc, String inside, String body) {
            this.anchor = anchor;
            this.doc = doc;
            this.inside = inside;
            this.body = body;
        }
    }

    /** What the compiled tests say about one method. */
    public static final class MethodFacts {
        final Set<String> pins;
        final int witnesses;
        final Map<String, Set<String>> regions;
        final boolean runs;

        /**
         * @param pins      the anchors of its {@link Pins}
         * @param witnesses how many {@link RedWitness} and {@link LegacyWitness} records it carries ({@link NotYetRed}
         *                  is not one)
         * @param regions   per anchor, the regions its {@link Regions} name
         * @param runs      whether a test task RUNS it as a test: a {@code @Test} not {@code @Ignore}d, in a
         *                  concrete class a task includes (or, declared in an abstract class, inherited by one)
         */
        public MethodFacts(Set<String> pins, int witnesses, Map<String, Set<String>> regions, boolean runs) {
            this.pins = pins;
            this.witnesses = witnesses;
            this.regions = regions;
            this.runs = runs;
        }
    }

    /**
     * The test side. A clause names a test by its SIMPLE name, so the corpus answers which compiled classes
     * carry that name — more than one is an ambiguity, refused and never merged, unless the clause cited the
     * name under a directory that picks exactly one of them.
     */
    public interface Tests {
        /** The qualified names of every compiled test class with this simple name. */
        List<String> classesNamed(String simpleName);

        /** The facts of every declared method of that name in the class of that qualified name. */
        List<MethodFacts> methods(String qualifiedName, String method);
    }

    /**
     * The one class a simple name means, or why it means none or several. Where two classes share the
     * name, the directory the clause cited it under ({@code integration/PacketSerializationTest}) picks
     * the one whose package ends in that path; a path that picks none or several decides nothing.
     */
    private static String oneClass(Tests tests, String simpleName, String path, String[] out) {
        List<String> named = tests.classesNamed(simpleName);
        if (named.isEmpty()) {
            return "names " + simpleName + ", which is no compiled test class";
        }
        if (named.size() > 1 && path != null) {
            String suffix = "." + path.replace('/', '.') + "." + simpleName;
            List<String> under = new ArrayList<>();
            for (String qualified : named) {
                if (qualified.endsWith(suffix)) {
                    under.add(qualified);
                }
            }
            if (under.size() == 1) {
                out[0] = under.get(0);
                return null;
            }
        }
        if (named.size() > 1) {
            return "names " + simpleName + (path == null ? "" : " under " + path + "/") + ", which is "
                    + named.size() + " compiled test classes " + named
                    + " -- a clause cannot say which, so neither pins it; cite it by its directory,"
                    + " as in unit/" + simpleName;
        }
        out[0] = named.get(0);
        return null;
    }

    /** One clause's verdict, and why when it is BROKEN. */
    public static final class Verdict {
        public final State state;
        public final String doc;
        public final String why;

        Verdict(State state, String doc, String why) {
            this.state = state;
            this.doc = doc;
            this.why = why;
        }
    }

    /**
     * Parses every clause definition -- a bold list item, or a heading whose text opens with its
     * anchor -- the first definition of an anchor winning. A list item owns its item, up to a blank
     * line; a heading owns its whole SECTION, blank lines included, up to the next heading of any
     * level or the next clause definition, because the prose under a heading is the clause's, and a
     * definition nested in the section begins a clause of its own.
     */
    public static Map<String, Clause> parse(Map<String, String> docs) {
        Map<String, Clause> out = new LinkedHashMap<>();
        for (Map.Entry<String, String> doc : docs.entrySet()) {
            String[] lines = doc.getValue().split("\n", -1);
            int i = 0;
            while (i < lines.length) {
                Matcher item = DEF.matcher(lines[i]);
                Matcher head = HEADING.matcher(lines[i]);
                if (item.matches()) {
                    StringBuilder block = new StringBuilder(item.group(2));
                    int j = i + 1;
                    while (j < lines.length && !lines[j].trim().isEmpty() && !DEF.matcher(lines[j]).matches()
                            && !lines[j].replaceAll("^\\s+", "").startsWith("#")) {
                        block.append('\n').append(lines[j]);
                        j++;
                    }
                    String text = block.toString();
                    int bold = text.indexOf("**");
                    String inside = bold < 0 ? text : text.substring(0, bold);
                    String body = bold < 0 ? "" : text.substring(bold + 2);
                    if (!out.containsKey(item.group(1))) {
                        out.put(item.group(1), new Clause(item.group(1), doc.getKey(), inside, body));
                    }
                    i = j;
                } else if (head.matches()) {
                    String rest = head.group(2) == null ? "" : head.group(2);
                    StringBuilder block = new StringBuilder(rest);
                    int j = i + 1;
                    while (j < lines.length && !DEF.matcher(lines[j]).matches()
                            && !isHeading(lines[j])) {
                        block.append('\n').append(lines[j]);
                        j++;
                    }
                    // The heading has no bold to split at, so its definition line is the title (read in
                    // full for its tags, wherever on the line they sit) and opens the body, exactly as
                    // an item's text after its closing bold opens the body of a list item.
                    if (!out.containsKey(head.group(1))) {
                        out.put(head.group(1), new Clause(head.group(1), doc.getKey(), rest, block.toString()));
                    }
                    i = j;
                } else {
                    i++;
                }
            }
        }
        return out;
    }

    /** Any line that opens a markdown heading, of any level, whether or not it defines a clause. */
    private static boolean isHeading(String line) {
        return line.replaceAll("^\\s+", "").startsWith("#");
    }

    /**
     * The regions a clause lists: empty when it has no {@code REGIONS:}; {@code null} when it has one
     * whose list is not one or more comma-separated code spans ending at the first thing that is not one.
     * A region is a code span so that nothing inside it -- a {@code .}, a comma -- can end the list early.
     */
    static Set<String> regions(String body) {
        Matcher open = REGIONS_OPEN.matcher(body);
        if (!open.find()) {
            return Collections.emptySet();
        }
        Set<String> out = new LinkedHashSet<>();
        Matcher span = REGION_SPAN.matcher(body);
        int at = open.end();
        boolean more = true;
        while (more) {
            span.region(at, body.length());
            if (!span.lookingAt()) {
                break;
            }
            out.add(span.group(1).trim());
            more = span.group(2) != null;
            at = span.end();
        }
        if (out.isEmpty() || more) {
            return null;
        }
        return out;
    }

    /**
     * The regions of a clause's {@code REGIONS:} list that are marked {@code PLANNED} — owed by the clause,
     * not built by the code yet. Read only after {@link #regions} has accepted the list's form.
     */
    static Set<String> planned(String body) {
        Matcher open = REGIONS_OPEN.matcher(body);
        Set<String> out = new LinkedHashSet<>();
        if (!open.find()) {
            return out;
        }
        Matcher span = PLANNED_SPAN.matcher(body);
        span.region(open.end(), body.length());
        while (span.find()) {
            out.add(span.group(1).trim());
        }
        return out;
    }

    private static List<String> tags(Clause c) {
        List<String> out = new ArrayList<>();
        Matcher m = TAGS.matcher(c.inside);
        while (m.find()) {
            out.add(m.group(1));
        }
        m = TAGS.matcher(c.body.substring(0, Math.min(40, c.body.length())));
        while (m.find()) {
            out.add(m.group(1));
        }
        return out;
    }

    /** (class, method-or-null) pairs a clause names, a {@code …#m} continuing the class before it. */
    /** Each test a text names, as {simple name, method or null, the directory it was cited under or null}. */
    static List<String[]> testRefs(String text) {
        List<String[]> out = new ArrayList<>();
        String last = null;
        String lastPath = null;
        Matcher m = TEST_REF.matcher(text);
        while (m.find()) {
            if (m.group(2) != null) {
                last = m.group(2);
                lastPath = m.group(1);
                out.add(new String[]{last, m.group(3), lastPath});
            } else if (m.group(4) != null && last != null) {
                out.add(new String[]{last, m.group(4), lastPath});
            }
        }
        return out;
    }

    private static List<String> forAnchors(String body, Set<String> known) {
        Matcher m = FOR.matcher(body);
        if (!m.find()) {
            return Collections.emptyList();
        }
        String sentence = m.group(1).split("(?<=[.;])\\s", 2)[0];
        List<String> out = new ArrayList<>();
        Matcher c = CITE.matcher(sentence);
        while (c.find()) {
            if (known.contains(c.group(1))) {
                out.add(c.group(1));
            }
        }
        return out;
    }

    /**
     * Classifies every clause.
     *
     * @param ages per anchor, the index of the commit that first defined it (0 = the oldest such commit,
     *             whose internal order is not recorded; absent = not committed). Required: a map
     *             of the clause order that could not be read is a failure of the caller, never a skip.
     * @param carried the anchors held by the committed carried list: the [T] clauses whose pin evidence
     *                was missing when the map learned their definition form, whose debt that rebase
     *                carries. Required for the same reason -- a list that could not be read is a
     *                failure of the caller, never a silent empty one.
     */
    public static Map<String, Verdict> classify(Map<String, Clause> defs, Tests tests, Map<String, Integer> ages,
            Set<String> carried) {
        if (ages == null || carried == null) {
            throw new IllegalArgumentException("the age of every clause and the carried list are required;"
                    + " an input that could not be read is a failure, never a skip");
        }
        Map<String, Verdict> state = new LinkedHashMap<>();
        for (Clause c : defs.values()) {
            state.put(c.anchor, judgeOwn(c, defs, tests, ages, carried));
        }
        for (Clause c : defs.values()) {
            if (state.get(c.anchor) == null) {
                state.put(c.anchor, judgeUnpinned(c, defs, tests, state));
            }
        }
        return state;
    }

    private static Verdict judgeOwn(Clause c, Map<String, Clause> defs, Tests tests, Map<String, Integer> ages,
            Set<String> carried) {
        if (c.anchor.startsWith("MECH-")) {
            return new Verdict(State.MECH, c.doc, null);
        }
        if (RETIRED.matcher(c.body).find()) {
            return new Verdict(State.RETIRED, c.doc, null);
        }
        Integer mine = ages.get(c.anchor);
        if (mine == null || mine != 0) {
            List<String> younger = new ArrayList<>();
            for (String a : forAnchors(c.body, defs.keySet())) {
                Integer theirs = ages.get(a);
                if (theirs == null || (mine != null && theirs >= mine)) {
                    younger.add(a);
                }
            }
            if (!younger.isEmpty()) {
                return new Verdict(State.BROKEN, c.doc, "FOR: cites " + String.join(", ", younger)
                        + ", not committed before this clause");
            }
        }
        List<String> tags = tags(c);
        if (tags.contains("PLANNED") && !tags.contains("T")) {
            return new Verdict(State.PLANNED, c.doc, null);
        }
        if (!tags.contains("T")) {
            return null;
        }
        NoPin no = whyNotPinned(c, tests);
        if (no != null) {
            if (no.missingEvidence && carried.contains(c.anchor)) {
                return new Verdict(State.CARRIED, c.doc, no.why);
            }
            return new Verdict(State.BROKEN, c.doc, no.why);
        }
        return new Verdict(planned(c.body).isEmpty() ? State.PINNED : State.PARTIAL, c.doc, null);
    }

    /**
     * Why a [T] clause's evidence does not hold: the refusal, and whether all that is missing is the
     * pin itself -- the one debt a rebase can carry. A refusal about the SHAPE of the evidence (a class
     * or method that is not there, a method no task runs, a region list that does not hold) is never
     * carriable: carrying it would forgive a breakage, not a gap.
     */
    private static final class NoPin {
        final String why;
        final boolean missingEvidence;

        NoPin(String why, boolean missingEvidence) {
            this.why = why;
            this.missingEvidence = missingEvidence;
        }
    }

    private static NoPin whyNotPinned(Clause c, Tests tests) {
        List<String[]> refs = testRefs(c.body);
        if (refs.isEmpty()) {
            return new NoPin("tagged [T] but names no test", true);
        }
        boolean evidence = false;
        boolean pinnedButNotRun = false;
        Set<String> visited = new TreeSet<>();
        Set<String> named = new TreeSet<>();
        for (String[] ref : refs) {
            String[] qualified = new String[1];
            String unresolved = oneClass(tests, ref[0], ref[2], qualified);
            if (unresolved != null) {
                return new NoPin(unresolved, false);
            }
            if (ref[1] == null) {
                continue;
            }
            List<MethodFacts> methods = tests.methods(qualified[0], ref[1]);
            if (methods.isEmpty()) {
                return new NoPin("names " + ref[0] + "#" + ref[1] + ", which has no such method", false);
            }
            for (MethodFacts f : methods) {
                Set<String> regions = f.regions.get(c.anchor);
                if (regions != null) {
                    named.addAll(regions);
                }
                if (f.pins.contains(c.anchor) && f.witnesses > 0) {
                    if (!f.runs) {
                        pinnedButNotRun = true;
                        continue;
                    }
                    evidence = true;
                    if (regions != null) {
                        visited.addAll(regions);
                    }
                }
            }
        }
        if (!evidence) {
            return pinnedButNotRun
                    ? new NoPin("the named method carries @Pins(\"" + c.anchor + "\") and a witness, but no test task"
                            + " runs it as a test (not a @Test, @Ignore'd, or in a class no task includes)", false)
                    : new NoPin("no named method carries @Pins(\"" + c.anchor + "\") together with a witness"
                            + " (@RedWitness or @LegacyWitness)", true);
        }
        Set<String> wanted = regions(c.body);
        if (wanted == null) {
            return new NoPin("REGIONS: is not a list of code spans (`a`, `b`, `c`)", false);
        }
        Set<String> unknown = new TreeSet<>(named);
        unknown.removeAll(wanted);
        if (!unknown.isEmpty()) {
            return new NoPin("@Regions names regions the clause does not list: " + String.join(", ", unknown), false);
        }
        Set<String> planned = planned(c.body);
        if (!wanted.isEmpty() && planned.containsAll(wanted)) {
            return new NoPin("every region is PLANNED: nothing of it is built, so the clause is [PLANNED], not [T]",
                    false);
        }
        Set<String> built = new TreeSet<>(planned);
        built.retainAll(visited);
        if (!built.isEmpty()) {
            return new NoPin("regions marked PLANNED are visited by its named methods, so they are built: "
                    + String.join(", ", built), false);
        }
        Set<String> missing = new TreeSet<>(wanted);
        missing.removeAll(visited);
        missing.removeAll(planned);
        if (!missing.isEmpty()) {
            return new NoPin("regions not visited by its named methods: " + String.join(", ", missing), false);
        }
        return null;
    }

    private static Verdict judgeUnpinned(Clause c, Map<String, Clause> defs, Tests tests, Map<String, Verdict> state) {
        Matcher m = UNPINNED.matcher(c.body);
        if (!m.find()) {
            return new Verdict(State.OWED, c.doc, null);
        }
        String reason = m.group(1);
        if (RULING.matcher(reason).find()) {
            return new Verdict(State.UNPINNED, c.doc, null);
        }
        Matcher by = PINNED_BY.matcher(reason);
        if (!by.find()) {
            return new Verdict(State.BROKEN, c.doc, "UNPINNED: without a dated ruling or a 'pinned by <ANCHOR>'");
        }
        String other = by.group(1);
        Verdict theirs = state.get(other);
        if (theirs == null || theirs.state != State.PINNED) {
            return new Verdict(State.BROKEN, c.doc, "pinned by " + other + ", which is not a PINNED clause");
        }
        for (String[] ref : testRefs(defs.get(other).body)) {
            String[] qualified = new String[1];
            if (ref[1] == null || oneClass(tests, ref[0], ref[2], qualified) != null) {
                continue;
            }
            for (MethodFacts f : tests.methods(qualified[0], ref[1])) {
                if (f.runs && f.pins.contains(c.anchor)) {
                    return new Verdict(State.UNPINNED, c.doc, null);
                }
            }
        }
        return new Verdict(State.BROKEN, c.doc, "pinned by " + other + ", whose test does not pin " + c.anchor + " too");
    }
}
