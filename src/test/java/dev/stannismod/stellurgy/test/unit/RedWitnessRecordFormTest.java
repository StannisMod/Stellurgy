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
 * A red-witness record is a human witness ({@code member}, {@code note} saying what change was made, {@code fails}
 * and {@code on}), a machine record carrying {@code replacedBy} for a manual diagnostic run, or a {@code
 * @LegacyWitness} prose record that says something; no witness record is required to be replayable by a gate,
 * and the build says which part a malformed one lacks. Prose witnesses have no debt list and never owe
 * conversion. (MECH-TST-10) covers resource key and package-led addressing, and refuses a constant condition
 * inside a supplied {@code replacedBy}. How a Java member is addressed is {@code WitnessReplayTest}'s.</p>
 */
public class RedWitnessRecordFormTest {

    /** A witness names its declaring type as well as its method; nested declarations are different decisions. */
    @Test
    @dev.stannismod.stellurgy.test.contract.Pins("INV-TST-15")
    @dev.stannismod.stellurgy.test.contract.Regions(of = "INV-TST-15",
            value = {"outer type", "nested type", "qualified nested type", "other top-level type"})
    @RedWitness(member = "MemberAddress.Source#memberLevelOf",
            at = "return t == owner || (t != null && t.constant && t.parent == owner);",
            replacedBy = "return t != null || (t != null && t.constant && t.parent == owner);",
            fails = "the outer type must locate its own decision", on = "2026-12-12")
    public void aWitnessLocatesTheMethodOfItsNamedDeclaringType() throws Exception {
        write("src/main/java/Outer.java", "class Outer { static class Inner { int read() { return 2; } } "
                + "int read() { return 1; } } class Other { int read() { return 3; } }");
        assertLocates("the outer type must locate its own decision", "Outer#read", "return 1;");
        assertDoesNotLocate("the outer type must locate its own decision", "Outer#read", "return 2;");
        assertLocates("the nested type must locate its own decision", "Inner#read", "return 2;");
        assertDoesNotLocate("the nested type must locate its own decision", "Inner#read", "return 1;");
        assertLocates("the qualified nested type must locate its own decision", "Outer.Inner#read", "return 2;");
        assertDoesNotLocate("the qualified nested type must locate its own decision", "Outer.Inner#read", "return 1;");
        assertLocates("another top-level type must locate its own decision", "Other#read", "return 3;");
        assertDoesNotLocate("another top-level type must locate its own decision", "Other#read", "return 1;");
    }

    private static final String UNSET = RedWitness.NOT_GIVEN;

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    @RedWitness(verdict = "a human note record", member = "TestBindingsCheck#recordProblem",
            note = "inverted the note/replacedBy missing check so complete records report a missing note",
            fails = "a complete replayable record was refused", on = "2026-12-24")
    @RedWitness(verdict = "a dropped fragment", member = "TestBindingsCheck#recordProblem",
            note = "treated an empty replacedBy as NOT_GIVEN instead of a supplied drop",
            fails = "a dropped fragment (replaced by nothing) was refused", on = "2026-10-08")
    @RedWitness(verdict = "a prose record", member = "TestBindingsCheck#legacyProblem",
            note = "made legacyProblem reject non-blank prose as blank",
            fails = "a prose record was refused", on = "2026-12-24")
    public void aCompleteReplayableRecordAndAProseRecordAreBothAccepted() {
        assertNull("a complete replayable record was refused",
                TestBindingsCheck.recordProblem("", "TileX#update", "if (a)", "if (!a)", "the gate held", "2026-10-08", ""));
        assertNull("a human note record with no at and no replacedBy was refused",
                TestBindingsCheck.recordProblem("", "TileX#update", "", UNSET, "the gate held", "2026-12-24",
                        "inverted the reach comparison from <= to >="));
        assertNull("a dropped fragment (replaced by nothing) was refused",
                TestBindingsCheck.recordProblem("", "TileX#update", "a();", "", "the gate held", "2026-10-08", ""));
        assertNull("a prose record was refused",
                TestBindingsCheck.legacyProblem("with {@code X#y} made true, fails \"q\""));
    }

    @Test
    @RedWitness(verdict = "no how", member = "TestBindingsCheck#recordProblem",
            note = "made the check that requires either a note or a replacement never fire",
            fails = "a record with no note and no replacement was accepted", on = "2026-12-24")
    @RedWitness(verdict = "no full date", member = "TestBindingsCheck#recordProblem",
            note = "removed the yyyy-mm-dd format requirement on on",
            fails = "a record with no full date was accepted", on = "2026-10-19")
    @RedWitness(verdict = "a line, not a member", member = "TestBindingsCheck#recordProblem",
            note = "skipped the MEMBER pattern check on member",
            fails = "a record naming a line, not a member, was accepted", on = "2026-10-19")
    @RedWitness(verdict = "an empty record", member = "TestBindingsCheck#recordProblem",
            note = "removed the early return that refuses a fully empty record",
            fails = "an empty record was accepted", on = "2026-10-19")
    @RedWitness(verdict = "a prose record that says nothing", member = "TestBindingsCheck#legacyProblem",
            note = "changed prose.trim().isEmpty() to prose.isEmpty() so a space-only prose passes",
            fails = "a prose record that says nothing was accepted", on = "2026-12-24")
    public void aRecordInNeitherFormSaysWhatItLacks() {
        String noHow = TestBindingsCheck.recordProblem("", "TileX#update", "if (a)", UNSET, "held", "2026-10-08", "");
        assertTrue("a record with no note and no replacement was accepted, or not told so: " + noHow,
                noHow != null && noHow.contains("note"));
        String noFails = TestBindingsCheck.recordProblem("", "TileX#update", "", UNSET, " ", "2026-10-08",
                "inverted the reach comparison");
        assertTrue("a witness with no fails was accepted, or not told so: " + noFails,
                noFails != null && noFails.contains("fails"));
        String badDate = TestBindingsCheck.recordProblem("", "TileX#update", "if (a)", "x", "held", "2026-10", "");
        assertTrue("a record with no full date was accepted, or not told so: " + badDate,
                badDate != null && badDate.contains("yyyy-mm-dd"));
        String noSymbol = TestBindingsCheck.recordProblem("", "TileX.java:12", "if (a)", "x", "held", "2026-10-08", "");
        assertTrue("a record naming a line, not a member, was accepted: " + noSymbol,
                noSymbol != null && noSymbol.contains("member"));
        String empty = TestBindingsCheck.recordProblem("", "", "", UNSET, "", "", "");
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
            note = "removed the refusal of a constant condition inside a supplied replacedBy",
            fails = "a constant condition was accepted", on = "2026-12-24")
    @RedWitness(verdict = "Boolean.TRUE", member = "TestBindingsCheck#recordProblem",
            note = "made the constant-condition pattern also match Boolean.TRUE",
            fails = "a condition through Boolean.TRUE was refused", on = "2026-10-19")
    public void aConstantConditionIsRefusedAndTheSameDecisionThroughBooleanTrueIsNot() {
        String constant = TestBindingsCheck.recordProblem("", "TileX#update", "if (a)", "if (true) return;", "held",
                "2026-10-19", "");
        assertTrue("a constant condition was accepted: " + constant, constant != null && constant.contains("constant"));
        assertNull("a condition through Boolean.TRUE was refused", TestBindingsCheck.recordProblem("", "TileX#update",
                "if (a)", "if (Boolean.TRUE) return;", "held", "2026-10-19", ""));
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
