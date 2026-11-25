package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.TestBindingsCheck;
import org.junit.Test;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * A red-witness record is a complete replayable {@code @RedWitness} or a {@code @LegacyWitness} that says
 * something, and the build says which part a malformed one lacks: a replayable record needs every part a
 * tool must have to apply the break and compare the failure. That a record cannot be in both forms is a
 * matter of type (the replayable annotation has no prose member), so no check is left to test for it.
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
            at = "if (RedWitness.NOT_GIVEN.equals(replacedBy)) {", replacedBy = "if (false) {",
            fails = "a record with no replacement was accepted", on = "2026-10-08")
    @RedWitness(verdict = "no full date", member = "TestBindingsCheck#recordProblem",
            at = "if (!DATE.matcher(on).matches()) {", replacedBy = "if (false) {",
            fails = "a record with no full date was accepted", on = "2026-10-08")
    @RedWitness(verdict = "a line, not a member", member = "TestBindingsCheck#recordProblem",
            at = "if (!MEMBER.matcher(member).matches()) {", replacedBy = "if (false) {",
            fails = "a record naming a line, not a member, was accepted", on = "2026-10-08")
    @RedWitness(verdict = "an empty record", member = "TestBindingsCheck#recordProblem", at = "if (!structured) {",
            replacedBy = "if (false) {", fails = "an empty record was accepted", on = "2026-10-08")
    @RedWitness(verdict = "a prose record that says nothing", member = "TestBindingsCheck#legacyProblem",
            at = "if (prose.trim().isEmpty()) {", replacedBy = "if (false) {",
            fails = "a prose record that says nothing was accepted", on = "2026-10-12")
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
}
