package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.TestBindingsCheck;
import dev.stannismod.stellurgy.test.contract.WitnessLocator;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * A red-witness record is a complete replayable {@code @RedWitness} or a {@code @LegacyWitness} that says
 * something, and the build says which part a malformed one lacks: a replayable record needs every part a
 * tool must have to apply the break and compare the failure. That a record cannot be in both forms is a
 * matter of type (the replayable annotation has no prose member), so no check is left to test for it.
 *
 * <p>And a replayable record names ONE place (MECH-TST-10): each law below is checked on both sides -- the
 * address that must reach its fragment does, and the one that must not, does not -- over source written
 * into a scratch tree, so the place is known without reading the locator. Not seen: a source shape the
 * fixtures do not hold (a local class, a lambda's body, an annotation's arguments).</p>
 */
public class RedWitnessRecordFormTest {

    private static final String UNSET = RedWitness.NOT_GIVEN;

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    @RedWitness(verdict = "a complete replayable record", member = "TestBindingsCheck#recordProblem",
            at = "if (!DATE.matcher(on).matches()) {", replacedBy = "if (DATE.matcher(on).matches()) {",
            fails = "a complete replayable record was refused", on = "2026-10-08")
    @RedWitness(verdict = "a dropped fragment", member = "TestBindingsCheck#recordProblem",
            at = "if (RedWitness.NOT_GIVEN.equals(replacedBy)) {",
            replacedBy = "if (replacedBy.isEmpty() || RedWitness.NOT_GIVEN.equals(replacedBy)) {",
            fails = "a dropped fragment (replaced by nothing) was refused", on = "2026-10-08")
    @RedWitness(verdict = "a prose record", member = "TestBindingsCheck#legacyProblem",
            at = "if (prose.trim().isEmpty()) {", replacedBy = "if (!prose.isEmpty()) {",
            fails = "a prose record was refused", on = "2026-10-12")
    public void aCompleteReplayableRecordAndAProseRecordAreBothAccepted() {
        assertNull("a complete replayable record was refused",
                TestBindingsCheck.recordProblem("", "TileX#update", "if (a)", "if (!a)", "the gate held", "2026-10-08"));
        assertNull("a dropped fragment (replaced by nothing) was refused",
                TestBindingsCheck.recordProblem("", "TileX#update", "a();", "", "the gate held", "2026-10-08"));
        assertNull("a prose record was refused",
                TestBindingsCheck.legacyProblem("with {@code X#y} made true, fails \"q\""));
    }

    @Test
    @RedWitness(verdict = "no replacement", member = "TestBindingsCheck#recordProblem",
            at = "if (RedWitness.NOT_GIVEN.equals(replacedBy)) {", replacedBy = "if (Boolean.FALSE) {",
            fails = "a record with no replacement was accepted", on = "2026-10-19")
    @RedWitness(verdict = "no full date", member = "TestBindingsCheck#recordProblem",
            at = "if (!DATE.matcher(on).matches()) {", replacedBy = "if (Boolean.FALSE) {",
            fails = "a record with no full date was accepted", on = "2026-10-19")
    @RedWitness(verdict = "a line, not a member", member = "TestBindingsCheck#recordProblem",
            at = "if (!MEMBER.matcher(member).matches()) {", replacedBy = "if (Boolean.FALSE) {",
            fails = "a record naming a line, not a member, was accepted", on = "2026-10-19")
    @RedWitness(verdict = "an empty record", member = "TestBindingsCheck#recordProblem", at = "if (!structured) {",
            replacedBy = "if (Boolean.FALSE) {", fails = "an empty record was accepted", on = "2026-10-19")
    @RedWitness(verdict = "a prose record that says nothing", member = "TestBindingsCheck#legacyProblem",
            at = "if (prose.trim().isEmpty()) {", replacedBy = "if (Boolean.FALSE) {",
            fails = "a prose record that says nothing was accepted", on = "2026-10-19")
    public void aRecordInNeitherFormSaysWhatItLacks() {
        String noReplacement = TestBindingsCheck.recordProblem("", "TileX#update", "if (a)", UNSET, "held", "2026-10-08");
        assertTrue("a record with no replacement was accepted, or not told so: " + noReplacement,
                noReplacement != null && noReplacement.contains("replacedBy"));
        String badDate = TestBindingsCheck.recordProblem("", "TileX#update", "if (a)", "x", "held", "2026-10");
        assertTrue("a record with no full date was accepted, or not told so: " + badDate,
                badDate != null && badDate.contains("yyyy-mm-dd"));
        String noSymbol = TestBindingsCheck.recordProblem("", "TileX.java:12", "if (a)", "x", "held", "2026-10-08");
        assertTrue("a record naming a line, not a member, was accepted: " + noSymbol,
                noSymbol != null && noSymbol.contains("member"));
        String empty = TestBindingsCheck.recordProblem("", "", "", UNSET, "", "");
        assertTrue("an empty record was accepted: " + empty, empty != null && empty.contains("empty"));
        String silent = TestBindingsCheck.legacyProblem(" ");
        assertTrue("a prose record that says nothing was accepted: " + silent,
                silent != null && silent.contains("says nothing"));
    }

    /**
     * A field's initializer, an enum constant's arguments and body, and a constructor written after its
     * javadoc are each a member a record can name (MECH-TST-10).
     */
    @Test
    @Pins("MECH-TST-10")
    @RedWitness(verdict = "a field", member = "WitnessLocator#fieldSpans",
            at = "boolean field = !constant && (c == ';' || c == ',' || (c == '=' && !s.startsWith(\"==\", next)));",
            replacedBy = "boolean field = Boolean.FALSE;",
            fails = "a field's initializer is not a member", on = "2026-10-19")
    @RedWitness(verdict = "an enum constant", member = "WitnessLocator#fieldSpans",
            at = "boolean constant = m.start() < constantsEnd &&", replacedBy = "boolean constant = Boolean.FALSE &&",
            fails = "an enum constant's body is not a member", on = "2026-10-19")
    @RedWitness(verdict = "a constructor after its javadoc", member = "WitnessLocator#declarationLead",
            at = "return c == '>' || c == ']' || c == ')' || c == ';' || c == '{' || c == '}';",
            replacedBy = "return c == '>' || c == ']' || c == ')';",
            fails = "a package-private constructor after its javadoc is not a member", on = "2026-10-19")
    public void aFieldAConstantAndAConstructorAfterItsJavadocAreMembers() throws IOException {
        source("ctl/Gas.java", "package ctl;\n"
                + "import java.util.List;\n"
                + "public class Gas {\n"
                + "    static final List<Gas> ALL = list(HELIUM, WATER);\n"
                + "    final int weight;\n"
                + "    /** A gas of its weight. */\n"
                + "    Gas(int weight) {\n"
                + "        this.weight = weight * 4;\n"
                + "    }\n"
                + "    enum Kind {\n"
                + "        INERT(0), TOXIC(2) { boolean hurts() { return level > 0; } };\n"
                + "        Kind(int level) { }\n"
                + "    }\n"
                + "}\n");
        assertLocates("a field's initializer is not a member", "Gas#ALL", "WATER");
        assertLocates("an enum constant's body is not a member", "Gas.Kind#TOXIC", "return level > 0;");
        assertLocates("a package-private constructor after its javadoc is not a member", "Gas#Gas",
                "this.weight = weight * 4;");
    }

    /**
     * Every overload of a name is searched, and the fragment says which; a signature keeps only its own
     * overload, and a fragment in two overloads is no address (MECH-TST-10).
     */
    @Test
    @Pins("MECH-TST-10")
    @RedWitness(verdict = "the second overload", member = "WitnessLocator#methodSpans",
            at = "out.add(new int[]{i + 1, matching(s, i, '{', '}')});",
            replacedBy = "if (out.isEmpty()) { out.add(new int[]{i + 1, matching(s, i, '{', '}')}); }",
            fails = "the second overload was not searched", on = "2026-10-19")
    @RedWitness(verdict = "a signature finds its overload", member = "WitnessLocator#parameterTypes",
            at = "boolean declared = idents.size() > 1 && type.matches(\".*\\\\s[A-Za-z_$][\\\\w$]*$\");",
            replacedBy = "boolean declared = Boolean.FALSE;",
            fails = "a signature did not find its overload", on = "2026-10-19")
    @RedWitness(verdict = "a signature excludes the others", member = "WitnessLocator#methodSpans",
            at = "if (signature != null && !parameterTypes(s.substring(open + 1, close)).equals(parameterTypes(signature))) {",
            replacedBy = "if (Boolean.FALSE) {",
            fails = "a signature let another overload's fragment through", on = "2026-10-19")
    @RedWitness(verdict = "a fragment in two overloads", member = "WitnessLocator#fragmentIn",
            at = "if (hits.size() != 1) {", replacedBy = "if (hits.isEmpty()) {",
            fails = "a fragment in two overloads was taken as one place", on = "2026-10-19")
    public void anOverloadIsTheOneItsFragmentOrItsSignatureNames() throws IOException {
        source("ctl/Star.java", "package ctl;\n"
                + "class Star {\n"
                + "    double size;\n"
                + "    double luminosity(Star s) { return s.size * 2; }\n"
                + "    double luminosity(final java.util.List<Body> bodies, int n) { return bodies.size() * 3; }\n"
                + "}\n");
        assertLocates("the second overload was not searched", "Star#luminosity", "bodies.size() * 3");
        assertLocates("a signature did not find its overload", "Star#luminosity(List, int)", "bodies.size() * 3");
        assertDoesNotLocate("a signature let another overload's fragment through", "Star#luminosity(Star)",
                "bodies.size() * 3");
        assertDoesNotLocate("a fragment in two overloads was taken as one place", "Star#luminosity", "return");
    }

    /**
     * A nested named type's member is its own, reached by its path and never by its outer type's name; an
     * anonymous class's method belongs to the named type around it (MECH-TST-10).
     */
    @Test
    @Pins("MECH-TST-10")
    @RedWitness(verdict = "the outer type", member = "WitnessLocator#methodSpans",
            at = "if (innermost(src, m.start(), null) != type || !declarationLead(s, m.start())) {",
            replacedBy = "if (!declarationLead(s, m.start())) {",
            fails = "the outer type took its nested type's member", on = "2026-10-19")
    @RedWitness(verdict = "a nested path", member = "WitnessLocator#resolveType",
            at = "for (String seg : segs.subList(1, segs.size())) {",
            replacedBy = "for (String seg : segs.subList(segs.size(), segs.size())) {",
            fails = "a nested path did not reach its member", on = "2026-10-19")
    @RedWitness(verdict = "an anonymous class", member = "WitnessLocator#methodSpans",
            at = "if (innermost(src, m.start(), null) != type || !declarationLead(s, m.start())) {",
            replacedBy = "if (innermost(src, m.start(), null) != type || !atTypeLevel(s, type.open, m.start())"
                    + " || !declarationLead(s, m.start())) {",
            fails = "an anonymous class's method was not its named type's", on = "2026-10-19")
    public void aNestedTypesMemberIsItsOwnAndAnAnonymousClassesIsItsNamedTypes() throws IOException {
        source("ctl/Network.java", "package ctl;\n"
                + "class Network {\n"
                + "    void solve() { outer(); }\n"
                + "    Runnable rule = new Runnable() { public void run() { anonymous(); } };\n"
                + "    static class Topology {\n"
                + "        void solve() { inner(); }\n"
                + "    }\n"
                + "}\n");
        assertDoesNotLocate("the outer type took its nested type's member", "Network#solve", "inner();");
        assertLocates("a nested path did not reach its member", "Network.Topology#solve", "inner();");
        assertLocates("an anonymous class's method was not its named type's", "Network#run", "anonymous();");
    }

    /**
     * A call site is not a declaration, nor is an anonymous class's creation a constructor; an occurrence
     * that starts in a comment is not one, and a local variable is not a field (MECH-TST-10).
     */
    @Test
    @Pins("MECH-TST-10")
    @RedWitness(verdict = "a call site", member = "WitnessLocator#methodSpans",
            at = "int close = matching(s, open, '(', ')');", replacedBy = "int close = s.lastIndexOf(')', s.indexOf('{', open));",
            fails = "a call site was taken for a declaration", on = "2026-10-19")
    @RedWitness(verdict = "a comment", member = "WitnessLocator#fragmentIn",
            at = "if (code.charAt(m.start()) == text.charAt(m.start())) {", replacedBy = "if (Boolean.TRUE) {",
            fails = "an occurrence in a comment was counted", on = "2026-10-19")
    @RedWitness(verdict = "a local variable", member = "WitnessLocator#fieldSpans",
            at = "if (!atTypeLevel(s, type.open, m.start())) {", replacedBy = "if (Boolean.FALSE) {",
            fails = "a local variable was taken for a field", on = "2026-10-19")
    @RedWitness(verdict = "an anonymous creation", member = "WitnessLocator#declarationLead",
            at = "return !\"new\".equals(word) && !\"return\".equals(word) && !\"throw\".equals(word) && !\"else\".equals(word);",
            replacedBy = "return true;", fails = "an anonymous class's creation was taken for a constructor",
            on = "2026-10-19")
    public void aCallSiteACommentAndALocalAreNeverDeclarations() throws IOException {
        source("ctl/Gun.java", "package ctl;\n"
                + "class Gun {\n"
                + "    boolean ok;\n"
                + "    Object decoy = new Gun() { boolean jammed() { return jam(); } };\n"
                + "    void fire() {\n"
                + "        if (!canFire()) { refuse(); }\n"
                + "        prime(); if (ok) { refuse(); }\n"
                + "        int shots = 1;\n"
                + "    }\n"
                + "    void prime() { }\n"
                + "    boolean canFire() {\n"
                + "        // return ok;\n"
                + "        return ok;\n"
                + "    }\n"
                + "}\n");
        assertDoesNotLocate("a call site was taken for a declaration", "Gun#canFire", "refuse();");
        assertDoesNotLocate("a call site was taken for a declaration", "Gun#prime", "refuse();");
        assertLocates("an occurrence in a comment was counted", "Gun#canFire", "return ok;");
        assertDoesNotLocate("a local variable was taken for a field", "Gun#shots", "1");
        assertDoesNotLocate("an anonymous class's creation was taken for a constructor", "Gun#Gun", "return jam();");
    }

    /**
     * A simple name declared in two files answers no address, and a path through the enclosing type --
     * or one led by the package -- answers exactly one (MECH-TST-10).
     */
    @Test
    @Pins("MECH-TST-10")
    @RedWitness(verdict = "a name declared twice", member = "WitnessLocator#locate",
            at = "if (types.size() > 1) {", replacedBy = "if (Boolean.FALSE) {",
            fails = "a name declared in two files was resolved to one of them", on = "2026-10-19")
    @RedWitness(verdict = "an enclosing path", member = "WitnessLocator#resolveType",
            at = "for (String seg : segs.subList(1, segs.size())) {",
            replacedBy = "for (String seg : segs.subList(segs.size(), segs.size())) {",
            fails = "a path did not resolve a name declared twice", on = "2026-10-19")
    @RedWitness(verdict = "a package-led path", member = "WitnessLocator#resolveType",
            at = "while (segs.size() > 1 && Character.isLowerCase(segs.get(0).charAt(0))) {",
            replacedBy = "while (Boolean.FALSE) {",
            fails = "a package-led path did not resolve", on = "2026-10-19")
    public void aSimpleNameDeclaredTwiceNeedsItsPath() throws IOException {
        String verdict = "    static class Verdict { boolean needsConfirmation() { return confirmed; } }\n";
        source("ctl/Hyperdrive.java", "package ctl;\nclass Hyperdrive {\n" + verdict + "}\n");
        source("ctl/Gate.java", "package ctl;\nclass Gate {\n" + verdict + "}\n");
        assertDoesNotLocate("a name declared in two files was resolved to one of them",
                "Verdict#needsConfirmation", "return confirmed;");
        assertLocates("a path did not resolve a name declared twice", "Hyperdrive.Verdict#needsConfirmation",
                "return confirmed;");
        assertLocates("a package-led path did not resolve", "ctl.Gate.Verdict#needsConfirmation",
                "return confirmed;");
    }

    /** A lang key names its own line's value, and no other line (MECH-TST-10). */
    @Test
    @Pins("MECH-TST-10")
    @RedWitness(verdict = "its value", member = "WitnessLocator#locateResource",
            at = "span = new int[]{line.end(), eol < 0 ? text.length() : eol};",
            replacedBy = "span = new int[]{line.end(), line.end()};",
            fails = "a lang key's value was not its member", on = "2026-10-19")
    @RedWitness(verdict = "no other line", member = "WitnessLocator#locateResource",
            at = "span = new int[]{line.end(), eol < 0 ? text.length() : eol};",
            replacedBy = "span = new int[]{line.end(), text.length()};",
            fails = "another key's line was searched", on = "2026-10-19")
    public void aLangKeyIsItsOwnLinesValue() throws IOException {
        write("src/main/resources/assets/ctl/lang/en_US.lang", "msg.ctl.hot=Too hot\nmsg.ctl.cold=Too cold\n");
        assertLocates("a lang key's value was not its member", "assets/ctl/lang/en_US.lang#msg.ctl.hot", "Too hot");
        assertDoesNotLocate("another key's line was searched", "assets/ctl/lang/en_US.lang#msg.ctl.hot", "Too cold");
    }

    /**
     * A replacement whose condition is a compile-time constant is refused, and the same decision through
     * {@code Boolean.TRUE} is not (MECH-TST-10): javac drops what a constant rules out.
     */
    @Test
    @Pins("MECH-TST-10")
    @RedWitness(verdict = "a constant", member = "TestBindingsCheck#recordProblem",
            at = "} else if (CONSTANT_CONDITION.matcher(replacedBy).find()) {", replacedBy = "} else if (Boolean.FALSE) {",
            fails = "a constant condition was accepted", on = "2026-10-19")
    @RedWitness(verdict = "Boolean.TRUE", member = "TestBindingsCheck#recordProblem",
            at = "} else if (CONSTANT_CONDITION.matcher(replacedBy).find()) {",
            replacedBy = "} else if (replacedBy.contains(\"if\")) {",
            fails = "a condition through Boolean.TRUE was refused", on = "2026-10-19")
    public void aConstantConditionIsRefusedAndTheSameDecisionThroughBooleanTrueIsNot() {
        String constant = TestBindingsCheck.recordProblem("", "TileX#update", "if (a)", "if (true) return;", "held",
                "2026-10-19");
        assertTrue("a constant condition was accepted: " + constant, constant != null && constant.contains("constant"));
        assertNull("a condition through Boolean.TRUE was refused", TestBindingsCheck.recordProblem("", "TileX#update",
                "if (a)", "if (Boolean.TRUE) return;", "held", "2026-10-19"));
    }

    private void source(String path, String text) throws IOException {
        write("src/main/java/" + path, text);
    }

    private void write(String path, String text) throws IOException {
        Path file = folder.getRoot().toPath().resolve(path);
        Files.createDirectories(file.getParent());
        Files.write(file, text.getBytes(StandardCharsets.UTF_8));
    }

    private void assertLocates(String message, String member, String at) throws IOException {
        WitnessLocator.Located where = new WitnessLocator(folder.getRoot().toPath()).locate(member, at);
        assertNull(message + ": " + where.problem, where.problem);
    }

    private void assertDoesNotLocate(String message, String member, String at) throws IOException {
        WitnessLocator.Located where = new WitnessLocator(folder.getRoot().toPath()).locate(member, at);
        assertTrue(message, where.problem != null);
    }
}
