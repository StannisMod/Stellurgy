package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.test.contract.PinMap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import org.junit.Test;

import java.util.*;

import static org.junit.Assert.*;

/**
 * How the build judges a contract clause from what the compiled tests carry: a clause is pinned only
 * through a method it NAMES that itself carries the anchor and a red witness, its listed regions are a
 * closed list nothing inside a region can cut short, and the order of the clauses is required, never
 * skipped. A clause is defined by its list item or by the heading that opens with its anchor -- the
 * heading owning its whole section -- and a [T] clause whose pin is missing is debt the rebase carried,
 * held by a list that only shrinks. Each scenario is one of the forms an adversarial reading found the
 * javadoc checker letting through (a neighbour's anchor, a "not yet red" record, a region list cut at
 * its first full stop, an age check dropped when git could not answer), stated as facts about methods
 * -- which is all {@link PinMap} is ever given.
 */
public class PinMapTest {

    private static final String WITNESSED = "AlphaTest";
    /** A constant: {@code Collections.emptyMap()} refuses every write. */
    private static final Map<String, Set<String>> NO_REGIONS = Collections.emptyMap();

    /** A method a test task runs as a test. */
    private static PinMap.MethodFacts method(Set<String> pins, int witnesses, Map<String, Set<String>> regions) {
        return new PinMap.MethodFacts(pins, witnesses, regions, true);
    }

    /** A method no test task runs as a test — not a {@code @Test}, ignored, or in a class no task includes. */
    private static PinMap.MethodFacts notRun(Set<String> pins, int witnesses) {
        return new PinMap.MethodFacts(pins, witnesses, NO_REGIONS, false);
    }

    private static Set<String> set(String... values) {
        return new LinkedHashSet<>(Arrays.asList(values));
    }

    private static Map<String, Set<String>> visits(String anchor, String... regions) {
        Map<String, Set<String>> out = new HashMap<>();
        out.put(anchor, set(regions));
        return out;
    }

    /** A corpus of one class, {@link #WITNESSED} in {@link #PACKAGE}, with the given methods. */
    private static PinMap.Tests corpus(Map<String, PinMap.MethodFacts> methods) {
        return corpus(methods, Collections.singletonList(PACKAGE + WITNESSED));
    }

    /** The same methods, answered for every one of {@code classes} — which all carry the simple name. */
    private static PinMap.Tests corpus(Map<String, PinMap.MethodFacts> methods, List<String> classes) {
        return new PinMap.Tests() {
            @Override
            public List<String> classesNamed(String simpleName) {
                return WITNESSED.equals(simpleName) ? classes : Collections.<String>emptyList();
            }

            @Override
            public List<PinMap.MethodFacts> methods(String qualifiedName, String name) {
                PinMap.MethodFacts f = classes.contains(qualifiedName) ? methods.get(name) : null;
                return f == null ? Collections.<PinMap.MethodFacts>emptyList() : Collections.singletonList(f);
            }
        };
    }

    private static final String PACKAGE = "dev.stannismod.stellurgy.test.unit.";

    /** Every clause of one doc, judged against the corpus, each defined in the publishing commit. */
    private static Map<String, PinMap.Verdict> judge(String doc, Map<String, PinMap.MethodFacts> methods) {
        return judge(doc, methods, Collections.<String>emptySet());
    }

    /** The same, with the anchors the carried list holds: the [T] debt a rebase carried. */
    private static Map<String, PinMap.Verdict> judge(String doc, Map<String, PinMap.MethodFacts> methods,
            Set<String> carried) {
        Map<String, String> docs = new LinkedHashMap<>();
        docs.put("a.md", doc);
        Map<String, PinMap.Clause> defs = PinMap.parse(docs);
        Map<String, Integer> ages = new HashMap<>();
        for (String anchor : defs.keySet()) {
            ages.put(anchor, 0);
        }
        return PinMap.classify(defs, corpus(methods), ages, carried);
    }

    private static PinMap.Verdict assertState(Map<String, PinMap.Verdict> state, String anchor, PinMap.State expected) {
        PinMap.Verdict v = state.get(anchor);
        assertTrue(anchor + " was not judged at all", v != null);
        assertEquals(anchor + " is " + v.state + (v.why == null ? "" : " (" + v.why + ")"), expected, v.state);
        return v;
    }

    @Test
    @RedWitness(member = "PinMap#whyNotPinned", at = "f.pins.contains(c.anchor) && f.witnesses > 0",
            replacedBy = "false", fails = "INV-A-01 is BROKEN", on = "2026-10-08")
    public void aClauseIsPinnedByTheNamedMethodThatCarriesItsAnchorAndAWitness() {
        Map<String, PinMap.MethodFacts> methods = new HashMap<>();
        methods.put("pinsIt", method(set("INV-A-01"), 1, NO_REGIONS));
        assertState(judge("- **INV-A-01** `[T]` pinned (`test/unit/AlphaTest#pinsIt`).\n", methods),
                "INV-A-01", PinMap.State.PINNED);
    }

    @Test
    @RedWitness(member = "PinMap#whyNotPinned", at = "f.pins.contains(c.anchor) && f.witnesses > 0",
            replacedBy = "f.witnesses > 0", fails = "INV-A-02 is PINNED", on = "2026-10-08")
    public void aNeighboursAnchorDoesNotPinTheMethodTheClauseNames() {
        Map<String, PinMap.MethodFacts> methods = new HashMap<>();
        // The neighbour carries the anchor and a witness; the named method was witnessed for something else.
        methods.put("neighbour", method(set("INV-A-02"), 1, NO_REGIONS));
        methods.put("named", method(set("INV-A-99"), 1, NO_REGIONS));
        assertState(judge("- **INV-A-02** `[T]` names the method beside the pin (`AlphaTest#named`).\n", methods),
                "INV-A-02", PinMap.State.BROKEN);
    }

    @Test
    @RedWitness(member = "PinMap#whyNotPinned", at = "f.pins.contains(c.anchor) && f.witnesses > 0",
            replacedBy = "f.pins.contains(c.anchor)", fails = "INV-A-05 is PINNED", on = "2026-10-08")
    public void aMethodWithAnAnchorAndNoRedWitnessPinsNothing() {
        Map<String, PinMap.MethodFacts> methods = new HashMap<>();
        // Its only record was an attempt that stayed green: no witness at all.
        methods.put("triedButGreen", method(set("INV-A-05"), 0, NO_REGIONS));
        assertState(judge("- **INV-A-05** `[T]` (`AlphaTest#triedButGreen`).\n", methods),
                "INV-A-05", PinMap.State.BROKEN);
    }

    @Test
    @RedWitness(member = "PinMap#oneClass", at = "return \"names \" + simpleName + \", which is no compiled test class\";",
            replacedBy = "return \"names a class that is missing\";",
            fails = "the refusal must name the class that is not there", on = "2026-10-09")
    public void aClauseNamingAClassNoTestDeclaresIsRefusedByThatName() {
        PinMap.Verdict v = assertState(judge("- **INV-A-04** `[T]` names a ghost (`GhostTest#x`).\n",
                new HashMap<>()), "INV-A-04", PinMap.State.BROKEN);
        assertTrue("the refusal must name the class that is not there: " + v.why,
                v.why.contains("GhostTest, which is no compiled test class"));
    }

    @Test
    @RedWitness(verdict = "the half-visited clause is refused", member = "PinMap#whyNotPinned",
            at = "missing.removeAll(visited);", replacedBy = "missing.clear();", fails = "INV-A-06 is PINNED",
            on = "2026-10-08")
    @RedWitness(verdict = "the refusal names the region whole", member = "PinMap#regions",
            at = "out.add(span.group(1).trim());", replacedBy = "out.add(span.group(1).split(\"\\\\.\")[0].trim());",
            fails = "the unvisited region must be named whole", on = "2026-10-08")
    public void aListedRegionWithAFullStopInsideItIsOwedLikeAnyOther() {
        Map<String, PinMap.MethodFacts> methods = new HashMap<>();
        methods.put("half", method(set("INV-A-06"), 1, visits("INV-A-06", "empty")));
        PinMap.Verdict half = assertState(judge(
                "- **INV-A-06** `[T]` every fill. REGIONS: `0.5 full`, `empty`. (`AlphaTest#half`).\n", methods),
                "INV-A-06", PinMap.State.BROKEN);
        assertTrue("the unvisited region must be named whole: " + half.why,
                half.why.endsWith("not visited by its named methods: 0.5 full"));
    }

    @Test
    @RedWitness(member = "PinMap#whyNotPinned", at = "visited.addAll(regions);", replacedBy = "",
            fails = "INV-A-07 is BROKEN", on = "2026-10-08")
    public void aClauseWhoseEveryRegionIsVisitedIsPinned() {
        Map<String, PinMap.MethodFacts> methods = new HashMap<>();
        methods.put("whole", method(set("INV-A-07"), 1, visits("INV-A-07", "0.5 full", "empty")));
        assertState(judge("- **INV-A-07** `[T]` every fill. REGIONS: `0.5 full`, `empty`. (`AlphaTest#whole`).\n",
                methods), "INV-A-07", PinMap.State.PINNED);
    }

    @Test
    @RedWitness(member = "PinMap#regions", at = "return null;", replacedBy = "return out;",
            fails = "the refusal must name the form", on = "2026-10-08")
    public void aRegionListThatIsNotCodeSpansIsRefusedRatherThanReadPartly() {
        Map<String, PinMap.MethodFacts> methods = new HashMap<>();
        methods.put("half", method(set("INV-A-08"), 1, visits("INV-A-08", "0")));
        PinMap.Verdict v = assertState(judge(
                "- **INV-A-08** `[T]` every fill. REGIONS: 0.5 full, empty. (`AlphaTest#half`).\n", methods),
                "INV-A-08", PinMap.State.BROKEN);
        assertTrue("the refusal must name the form: " + v.why, v.why.contains("code spans"));
    }

    @Test
    @RedWitness(member = "PinMap#whyNotPinned", at = "unknown.removeAll(wanted);", replacedBy = "unknown.clear();",
            fails = "the refusal must name the stray region", on = "2026-10-08")
    public void aVisitedRegionTheClauseDoesNotListIsRefused() {
        Map<String, PinMap.MethodFacts> methods = new HashMap<>();
        methods.put("typo", method(set("INV-A-09"), 1, visits("INV-A-09", "empty", "ful")));
        PinMap.Verdict v = assertState(judge(
                "- **INV-A-09** `[T]` every fill. REGIONS: `empty`, `full`. (`AlphaTest#typo`).\n", methods),
                "INV-A-09", PinMap.State.BROKEN);
        assertTrue("the refusal must name the stray region: " + v.why, v.why.endsWith("does not list: ful"));
    }

    @Test
    @RedWitness(verdict = "a clause serving a younger one", member = "PinMap#judgeOwn",
            at = "if (theirs == null || (mine != null && theirs >= mine)) {", replacedBy = "if (theirs == null) {",
            fails = "INV-A-11 is OWED", on = "2026-10-08")
    @RedWitness(verdict = "an unread order", member = "PinMap#classify", at = "throw new IllegalArgumentException(",
            replacedBy = "ages = java.util.Collections.emptyMap(); new IllegalArgumentException(",
            fails = "a clause order that could not be read was skipped instead of refused", on = "2026-10-08")
    public void aClauseServingAYoungerOneIsRefusedAndAnUnreadOrderIsNeverSkipped() {
        Map<String, String> docs = new LinkedHashMap<>();
        docs.put("a.md", "- **INV-A-10** `[A][SYS]` serves an older clause. FOR: INV-A-12.\n"
                + "- **INV-A-11** `[A][SYS]` serves a younger clause. FOR: INV-A-13.\n"
                + "- **INV-A-12** `[A][BEH]` written first.\n"
                + "- **INV-A-13** `[A][BEH]` written after INV-A-11.\n");
        Map<String, PinMap.Clause> defs = PinMap.parse(docs);
        Map<String, Integer> ages = new HashMap<>();
        ages.put("INV-A-12", 1);
        ages.put("INV-A-10", 2);
        ages.put("INV-A-11", 2);
        ages.put("INV-A-13", 3);
        Map<String, PinMap.Verdict> state = PinMap.classify(defs, corpus(new HashMap<>()), ages,
                Collections.<String>emptySet());
        assertState(state, "INV-A-10", PinMap.State.OWED);
        assertState(state, "INV-A-11", PinMap.State.BROKEN);
        try {
            PinMap.classify(defs, corpus(new HashMap<>()), null, Collections.<String>emptySet());
            fail("a clause order that could not be read was skipped instead of refused");
        } catch (IllegalArgumentException expected) {
            assertTrue("the refusal must say the order is required: " + expected.getMessage(),
                    expected.getMessage().contains("required"));
        }
    }

    @Test
    @RedWitness(verdict = "a pin that names it back", member = "PinMap#judgeUnpinned",
            at = "if (f.runs && f.pins.contains(c.anchor)) {", replacedBy = "if (Boolean.FALSE) {", fails = "INV-A-21 is BROKEN",
            on = "2026-10-19")
    @RedWitness(verdict = "a dated ruling", member = "PinMap#judgeUnpinned", at = "if (RULING.matcher(reason).find()) {",
            replacedBy = "if (Boolean.FALSE) {", fails = "INV-A-22 is BROKEN", on = "2026-10-19")
    @RedWitness(verdict = "a pin that does not name it back", member = "PinMap#judgeUnpinned",
            at = "if (f.runs && f.pins.contains(c.anchor)) {", replacedBy = "if (Boolean.TRUE) {", fails = "INV-A-24 is UNPINNED",
            on = "2026-10-19")
    @RedWitness(verdict = "a reason off the list", member = "PinMap#judgeUnpinned",
            at = "return new Verdict(State.BROKEN, c.doc, \"UNPINNED: without a dated ruling or a 'pinned by <ANCHOR>'\");",
            replacedBy = "return new Verdict(State.UNPINNED, c.doc, null);", fails = "INV-A-25 is UNPINNED",
            on = "2026-10-08")
    public void anUnpinnedClauseNeedsADatedRulingOrAPinThatNamesItBack() {
        Map<String, PinMap.MethodFacts> methods = new HashMap<>();
        methods.put("pinsBoth", method(set("INV-A-20", "INV-A-21"), 1, NO_REGIONS));
        methods.put("pinsOne", method(set("INV-A-23"), 1, NO_REGIONS));
        Map<String, PinMap.Verdict> state = judge(
                "- **INV-A-20** `[T]` (`AlphaTest#pinsBoth`).\n"
                        + "- **INV-A-21** `[V]` UNPINNED: pinned by INV-A-20 on another tier.\n"
                        + "- **INV-A-22** `[A]` UNPINNED: maintainer ruling 2026-10-07 \"not user-facing\".\n"
                        + "- **INV-A-23** `[T]` (`AlphaTest#pinsOne`).\n"
                        + "- **INV-A-24** `[V]` UNPINNED: pinned by INV-A-23 on another tier.\n"
                        + "- **INV-A-25** `[A]` UNPINNED: no tier can observe it.\n",
                methods);
        assertState(state, "INV-A-21", PinMap.State.UNPINNED);
        assertState(state, "INV-A-22", PinMap.State.UNPINNED);
        assertState(state, "INV-A-24", PinMap.State.BROKEN);
        assertState(state, "INV-A-25", PinMap.State.BROKEN);
    }

    @Test
    @RedWitness(verdict = "a title that wraps", member = "PinMap#parse", at = "!lines[j].trim().isEmpty()",
            replacedBy = "false", fails = "INV-A-30 is OWED", on = "2026-10-08")
    @RedWitness(verdict = "a planned clause", member = "PinMap#judgeOwn",
            at = "if (tags.contains(\"PLANNED\") && !tags.contains(\"T\")) {", replacedBy = "if (Boolean.FALSE) {",
            fails = "INV-A-31 is OWED", on = "2026-10-19")
    public void aWrappedTitleIsOneClauseAndAPlannedOneOwesNothing() {
        Map<String, PinMap.MethodFacts> methods = new HashMap<>();
        methods.put("pinsIt", method(set("INV-A-30"), 1, NO_REGIONS));
        Map<String, PinMap.Verdict> state = judge(
                "- **INV-A-30 (a title that wraps\n  onto the next line)** `[T]` (`AlphaTest#pinsIt`).\n"
                        + "- **INV-A-31** `[PLANNED][BEH]` a mechanic not built yet.\n",
                methods);
        assertState(state, "INV-A-30", PinMap.State.PINNED);
        assertState(state, "INV-A-31", PinMap.State.PLANNED);
    }

    @Test
    @RedWitness(member = "PinMap#whyNotPinned", at = "if (!f.runs) {", replacedBy = "if (Boolean.FALSE) {",
            fails = "INV-A-40 is PINNED", on = "2026-10-19")
    public void aPinOnAMethodNoTaskRunsPinsNothingAndSaysWhy() {
        Map<String, PinMap.MethodFacts> methods = new HashMap<>();
        // The anchor and the witness are there; the method is no test a task runs.
        methods.put("helper", notRun(set("INV-A-40"), 1));
        PinMap.Verdict v = assertState(judge("- **INV-A-40** `[T]` (`AlphaTest#helper`).\n", methods),
                "INV-A-40", PinMap.State.BROKEN);
        assertTrue("the refusal must say no task runs it: " + v.why, v.why.contains("no test task runs it"));
    }

    @Test
    @RedWitness(member = "PinMap#oneClass", at = "if (named.size() > 1) {", replacedBy = "if (Boolean.FALSE) {",
            fails = "INV-A-41 is PINNED", on = "2026-10-19")
    public void aSimpleNameTwoClassesShareIsRefusedRatherThanMerged() {
        Map<String, PinMap.MethodFacts> methods = new HashMap<>();
        methods.put("pinsIt", method(set("INV-A-41"), 1, NO_REGIONS));
        Map<String, String> docs = new LinkedHashMap<>();
        docs.put("a.md", "- **INV-A-41** `[T]` (`AlphaTest#pinsIt`).\n");
        Map<String, PinMap.Clause> defs = PinMap.parse(docs);
        Map<String, Integer> ages = new HashMap<>();
        ages.put("INV-A-41", 0);
        PinMap.Verdict v = assertState(PinMap.classify(defs, corpus(methods, Arrays.asList(
                        PACKAGE + WITNESSED, "dev.stannismod.stellurgy.test.integration." + WITNESSED)), ages,
                Collections.<String>emptySet()), "INV-A-41", PinMap.State.BROKEN);
        assertTrue("the refusal must name both classes: " + v.why,
                v.why.contains("2 compiled test classes"));
    }

    /**
     * Two classes share a simple name; a clause that cites it under the directory of one of them is
     * pinned by that one, and a clause citing it under a directory neither lives in is still refused.
     */
    @Test
    @Pins("INV-TST-09")
    @RedWitness(member = "PinMap#oneClass", at = "if (qualified.endsWith(suffix)) {", replacedBy = "if (Boolean.TRUE) {",
            fails = "INV-A-42 is BROKEN", on = "2026-10-19")
    public void aSharedSimpleNameCitedUnderOneClasssDirectoryIsThatClass() {
        Map<String, PinMap.MethodFacts> methods = new HashMap<>();
        methods.put("pinsIt", method(set("INV-A-42", "INV-A-43"), 1, NO_REGIONS));
        Map<String, String> docs = new LinkedHashMap<>();
        docs.put("a.md", "- **INV-A-42** `[T]` (`integration/AlphaTest#pinsIt`).\n"
                + "- **INV-A-43** `[T]` (`server/AlphaTest#pinsIt`).\n");
        Map<String, PinMap.Clause> defs = PinMap.parse(docs);
        Map<String, Integer> ages = new HashMap<>();
        ages.put("INV-A-42", 0);
        ages.put("INV-A-43", 0);
        Map<String, PinMap.Verdict> state = PinMap.classify(defs, corpus(methods, Arrays.asList(
                PACKAGE + WITNESSED, "dev.stannismod.stellurgy.test.integration." + WITNESSED)), ages,
                Collections.<String>emptySet());
        assertState(state, "INV-A-42", PinMap.State.PINNED);
        assertState(state, "INV-A-43", PinMap.State.BROKEN);
    }

    // --- every anchor form the docs use is a clause -----------------------------------------------------------

    @Test
    @dev.stannismod.stellurgy.test.contract.Pins("INV-TST-10")
    @RedWitness(verdict = "a letter before the digits", member = "PinMap#ANCHOR", at = "-[A-Z]?[0-9]+[a-zA-Z]?",
            replacedBy = "-[0-9]+[a-zA-Z]?", fails = "CREW-C1 was not judged at all", on = "2026-10-17")
    @RedWitness(verdict = "a capital after the digits", member = "PinMap#ANCHOR", at = "-[A-Z]?[0-9]+[a-zA-Z]?",
            replacedBy = "-[A-Z]?[0-9]+[a-z]?", fails = "INV-STN-0A was not judged at all", on = "2026-10-17")
    public void anAnchorWithALetterBeforeOrAfterItsDigitsIsAClause() {
        Map<String, PinMap.MethodFacts> methods = new HashMap<>();
        methods.put("pinsIt", method(set("CREW-C1"), 1, NO_REGIONS));
        Map<String, PinMap.Verdict> state = judge("- **CREW-C1 (boarding)** `[T]` (`AlphaTest#pinsIt`).\n\n"
                + "- **INV-STN-0A [V]** one source of truth.\n", methods);
        assertState(state, "CREW-C1", PinMap.State.PINNED);
        assertState(state, "INV-STN-0A", PinMap.State.OWED);
    }

    // --- a clause built part way: PLANNED regions and the PARTIAL state ---------------------------------------

    @Test
    @dev.stannismod.stellurgy.test.contract.Pins("INV-TST-17")
    @RedWitness(member = "PinMap#judgeOwn", at = "planned(c.body).isEmpty() ? State.PINNED : State.PARTIAL",
            replacedBy = "State.PINNED", fails = "INV-A-50 is PINNED", on = "2026-10-17")
    public void aClauseWhoseBuiltRegionsAreVisitedAndWhoseRestIsPlannedIsPartial() {
        Map<String, PinMap.MethodFacts> methods = new HashMap<>();
        methods.put("seat", method(set("INV-A-50"), 1, visits("INV-A-50", "bound seat")));
        assertState(judge("- **INV-A-50** `[T]` every rider. REGIONS: `bound seat`, `held mount` PLANNED."
                + " (`AlphaTest#seat`).\n", methods), "INV-A-50", PinMap.State.PARTIAL);
    }

    @Test
    @dev.stannismod.stellurgy.test.contract.Pins("INV-TST-17")
    @RedWitness(member = "PinMap#whyNotPinned", at = "missing.removeAll(planned);", replacedBy = "missing.clear();",
            fails = "INV-A-51 is PARTIAL", on = "2026-10-17")
    public void aBuiltRegionNoMethodVisitsIsStillRefusedBesideAPlannedOne() {
        Map<String, PinMap.MethodFacts> methods = new HashMap<>();
        methods.put("seat", method(set("INV-A-51"), 1, visits("INV-A-51", "bound seat")));
        PinMap.Verdict v = assertState(judge("- **INV-A-51** `[T]` every rider. REGIONS: `bound seat`, `held body`,"
                + " `held mount` PLANNED. (`AlphaTest#seat`).\n", methods), "INV-A-51", PinMap.State.BROKEN);
        assertTrue("the refusal must name the built region nobody visits: " + v.why,
                v.why.endsWith("not visited by its named methods: held body"));
    }

    @Test
    @dev.stannismod.stellurgy.test.contract.Pins("INV-TST-17")
    @RedWitness(member = "PinMap#whyNotPinned", at = "built.retainAll(visited);", replacedBy = "built.clear();",
            fails = "INV-A-52 is PARTIAL", on = "2026-10-17")
    public void aRegionMarkedPlannedThatAMethodVisitsIsRefusedAsBuilt() {
        Map<String, PinMap.MethodFacts> methods = new HashMap<>();
        methods.put("both", method(set("INV-A-52"), 1, visits("INV-A-52", "bound seat", "held mount")));
        PinMap.Verdict v = assertState(judge("- **INV-A-52** `[T]` every rider. REGIONS: `bound seat`, `held mount`"
                + " PLANNED. (`AlphaTest#both`).\n", methods), "INV-A-52", PinMap.State.BROKEN);
        assertTrue("the refusal must name the region that is built after all: " + v.why,
                v.why.endsWith("so they are built: held mount"));
    }

    @Test
    @dev.stannismod.stellurgy.test.contract.Pins("INV-TST-17")
    @RedWitness(member = "PinMap#whyNotPinned", at = "if (!wanted.isEmpty() && planned.containsAll(wanted)) {",
            replacedBy = "if (Boolean.FALSE) {", fails = "INV-A-53 is PARTIAL", on = "2026-10-17")
    public void aClauseWhoseEveryRegionIsPlannedIsNotPartial() {
        Map<String, PinMap.MethodFacts> methods = new HashMap<>();
        methods.put("none", method(set("INV-A-53"), 1, NO_REGIONS));
        assertState(judge("- **INV-A-53** `[T]` every rider. REGIONS: `held mount` PLANNED. (`AlphaTest#none`).\n",
                methods), "INV-A-53", PinMap.State.BROKEN);
    }

    // --- a clause defined as a heading is a clause of the map -------------------------------------------------

    @Test
    @Pins("INV-TST-22")
    @Regions(of = "INV-TST-22", value = {"tag-led heading", "title-led heading"})
    @RedWitness(member = "PinMap#parse", at = "else if (head.matches()) {", replacedBy = "else if (Boolean.FALSE) {",
            fails = "INV-H-01 was not judged at all", on = "2026-12-20")
    public void aHeadingThatOpensWithItsAnchorIsAClause() {
        Map<String, PinMap.MethodFacts> methods = new HashMap<>();
        methods.put("pinsIt", method(set("INV-H-01"), 1, NO_REGIONS));
        Map<String, PinMap.Verdict> state = judge(
                "### INV-H-01 `[V]``[T]` — Gravity is a per-world field.\n"
                        + "\n"
                        + "Prose of the section, naming its pin (`AlphaTest#pinsIt`).\n"
                        + "## MECH-H-01 — a counted mechanic `[V]`\n",
                methods);
        assertState(state, "INV-H-01", PinMap.State.PINNED);
        assertState(state, "MECH-H-01", PinMap.State.MECH);
    }

    @Test
    @Pins("INV-TST-22")
    @Regions(of = "INV-TST-22", value = {"runs on into a longer token"})
    @RedWitness(member = "PinMap#HEADING", at = "(?:[ \\\\t]+(.*))?$", replacedBy = "(.*)$",
            fails = "CLOCK-H-6 was judged as a clause", on = "2026-12-20")
    public void aHeadingWhoseAnchorRunsOnIntoALargerTokenIsNotAClause() {
        Map<String, PinMap.Verdict> state = judge(
                "## CLOCK-H-6..9 — the distance from the code (design stage)\n"
                        + "\n"
                        + "Prose under a range heading, which belongs to no clause.\n",
                new HashMap<>());
        assertTrue("CLOCK-H-6 was judged as a clause", state.get("CLOCK-H-6") == null);
    }

    @Test
    @Pins("INV-TST-22")
    @Regions(of = "INV-TST-22", value = {"title-led heading"})
    @RedWitness(member = "PinMap#tags", at = "Matcher m = TAGS.matcher(c.inside);",
            replacedBy = "Matcher m = TAGS.matcher(\"\");", fails = "INV-H-02 is OWED", on = "2026-12-20")
    public void aTagAtTheEndOfALongHeadingTitleIsRead() {
        Map<String, PinMap.MethodFacts> methods = new HashMap<>();
        methods.put("pinsIt", method(set("INV-H-02"), 1, NO_REGIONS));
        assertState(judge("## INV-H-02 — a title long enough to push its tag past the fortieth character `[T]`\n"
                + "(`AlphaTest#pinsIt`).\n", methods), "INV-H-02", PinMap.State.PINNED);
    }

    @Test
    @Pins("INV-TST-22")
    @Regions(of = "INV-TST-22", value = {"blank line inside the section"})
    @RedWitness(member = "PinMap#parse", at = "&& !isHeading(lines[j])) {",
            replacedBy = "&& !lines[j].trim().isEmpty() && !isHeading(lines[j])) {",
            fails = "INV-H-03 is BROKEN", on = "2026-12-20")
    public void aHeadingClauseOwnsItsSectionThroughBlankLines() {
        Map<String, PinMap.MethodFacts> methods = new HashMap<>();
        methods.put("pinsIt", method(set("INV-H-03"), 1, NO_REGIONS));
        assertState(judge("### INV-H-03 `[T]` — a clause whose witness sits a paragraph down.\n"
                + "\n"
                + "A paragraph of prose.\n"
                + "\n"
                + "Witnessed (`AlphaTest#pinsIt`).\n"
                + "## The next section\n", methods), "INV-H-03", PinMap.State.PINNED);
    }

    @Test
    @Pins("INV-TST-22")
    @Regions(of = "INV-TST-22", value = {"nested clause definition"})
    @RedWitness(member = "PinMap#parse", at = "while (j < lines.length && !DEF.matcher(lines[j]).matches()",
            replacedBy = "while (j < lines.length", fails = "INV-H-05 is BROKEN", on = "2026-12-20")
    public void aHeadingSectionEndsAtANestedClauseDefinition() {
        Map<String, PinMap.MethodFacts> methods = new HashMap<>();
        methods.put("pinsIt", method(set("INV-H-05"), 1, NO_REGIONS));
        Map<String, PinMap.Verdict> state = judge(
                "## INV-H-05 `[T]` — a section that ends at a nested clause (`AlphaTest#pinsIt`).\n"
                        + "Intro prose.\n"
                        + "- **INV-H-06** `[V]` a nested clause. REGIONS: `a`, `b`.\n"
                        + "## The next section\n",
                methods);
        assertState(state, "INV-H-05", PinMap.State.PINNED);
        assertState(state, "INV-H-06", PinMap.State.OWED);
    }

    // --- a [T] clause whose pin is missing: carried debt, held by a list that only shrinks ---------------------

    @Test
    @Pins("INV-TST-23")
    @Regions(of = "INV-TST-23", value = {"held by the list", "not held"})
    @RedWitness(member = "PinMap#judgeOwn", at = "if (no.missingEvidence && carried.contains(c.anchor)) {",
            replacedBy = "if (Boolean.FALSE) {", fails = "INV-H-07 is BROKEN", on = "2026-12-20")
    @RedWitness(member = "PinMap#classify", at = "if (ages == null || carried == null) {",
            replacedBy = "if (carried == null) { carried = new java.util.HashSet<String>(); } if (ages == null) {",
            fails = "an unread carried list was skipped instead of refused", on = "2026-12-20")
    public void aCarriedClauseIsReportedDebtNotABrokenOne() {
        Map<String, PinMap.MethodFacts> methods = new HashMap<>();
        methods.put("pinsIt", method(set("INV-H-08"), 1, NO_REGIONS));
        Map<String, PinMap.Verdict> held = judge(
                "- **INV-H-07** `[T]` names no test.\n"
                        + "- **INV-H-08** `[T]` (`AlphaTest#pinsIt`).\n",
                methods, set("INV-H-07"));
        assertState(held, "INV-H-07", PinMap.State.CARRIED);
        assertState(held, "INV-H-08", PinMap.State.PINNED);
        assertState(judge("- **INV-H-07** `[T]` names no test.\n", methods),
                "INV-H-07", PinMap.State.BROKEN);
        Map<String, String> docs = new LinkedHashMap<>();
        docs.put("a.md", "- **INV-H-07** `[T]` names no test.\n");
        Map<String, PinMap.Clause> defs = PinMap.parse(docs);
        Map<String, Integer> ages = new HashMap<>();
        ages.put("INV-H-07", 0);
        try {
            PinMap.classify(defs, corpus(methods), ages, null);
            fail("an unread carried list was skipped instead of refused");
        } catch (IllegalArgumentException expected) {
            assertTrue("the refusal must say the list is required: " + expected.getMessage(),
                    expected.getMessage().contains("required"));
        }
    }
}
