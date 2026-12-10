package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.TestBindingsCheck;
import dev.stannismod.stellurgy.test.contract.WitnessReplay;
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
 * <p>And what a record may name beyond a Java member, and what it may not replace with (MECH-TST-10): a
 * resource key is its own line's value, and a package-led type is the one in that package, each checked on both
 * sides over files written into a scratch tree; a constant condition is refused. How a Java member is addressed is {@code WitnessReplayTest}'s.</p>
 */
public class RedWitnessRecordFormTest {

    /** A witness names its declaring type as well as its method; nested declarations are different decisions. */
    @Test
    @dev.stannismod.stellurgy.test.contract.Pins("INV-TST-15")
    @dev.stannismod.stellurgy.test.contract.Regions(of = "INV-TST-15",
            value = {"outer type", "nested type", "qualified nested type", "other top-level type"})
    @RedWitness(member = "WitnessReplay#memberBody", at = "ownerDepth != 1", replacedBy = "false",
            fails = "the outer type must locate its own decision", on = "2026-11-04")
    public void aWitnessLocatesTheMethodOfItsNamedDeclaringType() throws Exception {
        String source = "class Outer { static class Inner { int read() { return 2; } } "
                + "int read() { return 1; } } class Other { int read() { return 3; } }";
        Class<?> replay = Class.forName("dev.stannismod.stellurgy.test.contract.WitnessReplay");
        java.lang.reflect.Method locate = replay.getDeclaredMethod("memberBody", String.class, String.class);
        locate.setAccessible(true);
        int[] outer = (int[]) locate.invoke(null, source, "Outer#read");
        int[] inner = (int[]) locate.invoke(null, source, "Inner#read");
        int[] qualified = (int[]) locate.invoke(null, source, "Outer$Inner#read");
        int[] other = (int[]) locate.invoke(null, source, "Other#read");
        org.junit.Assert.assertEquals("the outer type must locate its own decision", "return 1;",
                source.substring(outer[0], outer[1]).trim());
        org.junit.Assert.assertEquals("the nested type must locate its own decision", "return 2;",
                source.substring(inner[0], inner[1]).trim());
        org.junit.Assert.assertEquals("the qualified nested type must locate its own decision", "return 2;",
                source.substring(qualified[0], qualified[1]).trim());
        org.junit.Assert.assertEquals("another top-level type must locate its own decision", "return 3;",
                source.substring(other[0], other[1]).trim());
    }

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

    /** A lang key names its own line's value, and no other line (MECH-TST-10). */
    @Test
    @Pins("MECH-TST-10")
    @RedWitness(verdict = "its value", member = "WitnessReplay#resourceSpan",
            at = "return new int[]{line.end(), eol < 0 ? f.src.length() : eol};",
            replacedBy = "return new int[]{line.end(), line.end()};",
            fails = "a lang key's value was not its member", on = "2026-10-20")
    @RedWitness(verdict = "no other line", member = "WitnessReplay#resourceSpan",
            at = "return new int[]{line.end(), eol < 0 ? f.src.length() : eol};",
            replacedBy = "return new int[]{line.end(), f.src.length()};",
            fails = "another key's line was searched", on = "2026-10-20")
    public void aLangKeyIsItsOwnLinesValue() throws IOException {
        write("src/main/resources/assets/ctl/lang/en_US.lang", "msg.ctl.hot=Too hot\nmsg.ctl.cold=Too cold\n");
        assertLocates("a lang key's value was not its member", "assets/ctl/lang/en_US.lang#msg.ctl.hot", "Too hot");
        assertDoesNotLocate("another key's line was searched", "assets/ctl/lang/en_US.lang#msg.ctl.hot", "Too cold");
    }

    /**
     * A type whose simple name two files bear answers no address, and the same type led by its package
     * answers the one in that package (MECH-TST-10).
     */
    @Test
    @Pins("MECH-TST-10")
    @RedWitness(verdict = "kept to its package", member = "WitnessReplay#typeFile", at = "pkg.isEmpty() ||",
            replacedBy = "Boolean.TRUE ||", fails = "a package-led type did not name the one in its package",
            on = "2026-10-20")
    @RedWitness(verdict = "the package is not a type", member = "WitnessReplay#memberSpan",
            at = "type = type.substring(lead.end());", replacedBy = "",
            fails = "a package-led type did not name the one in its package", on = "2026-10-20")
    public void aPackageLedTypeNamesTheOneInItsPackage() throws IOException {
        write("src/main/java/ctl/near/Gate.java", "package ctl.near;\nclass Gate {\n    int open() { return 1; }\n}\n");
        write("src/main/java/ctl/far/Gate.java", "package ctl.far;\nclass Gate {\n    int open() { return 2; }\n}\n");
        assertDoesNotLocate("a simple name two files bear was resolved to one of them", "Gate#open", "return");
        assertLocates("a package-led type did not name the one in its package", "ctl.near.Gate#open", "return 1;");
        assertDoesNotLocate("a package-led type reached into another package", "ctl.near.Gate#open", "return 2;");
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

    private void write(String path, String text) throws IOException {
        Path file = folder.getRoot().toPath().resolve(path);
        Files.createDirectories(file.getParent());
        Files.write(file, text.getBytes(StandardCharsets.UTF_8));
    }

    private void assertLocates(String message, String member, String at) throws IOException {
        String problem = WitnessReplay.locate(folder.getRoot().toPath(), member, at);
        assertNull(message + ": " + problem, problem);
    }

    private void assertDoesNotLocate(String message, String member, String at) throws IOException {
        assertTrue(message, WitnessReplay.locate(folder.getRoot().toPath(), member, at) != null);
    }
}
