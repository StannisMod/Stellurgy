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
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * A red-witness record may name several replacements at once ({@code RedWitness#together}) -- for a
 * contract held by two independent defences, each enough alone, where no single break reddens the verdict.
 * What the build decides about such a record: its FORM (the bindings check), where its sites are (the
 * replayer's locator), and whether a replay of it REPRODUCED (the replayer's judge). Each decision is asked
 * directly; how a single site is addressed is {@code WitnessReplayTest}'s.
 */
public class TogetherWitnessTest {

    private static final String UNSET = RedWitness.NOT_GIVEN;

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private static String[] site(String member, String at, String replacedBy) {
        return new String[]{member, at, replacedBy};
    }

    /** A complete two-site record, the positive control every refusal below is a departure from. */
    private static List<String[]> twoSites() {
        return Arrays.asList(site("Chunk#cut", "inv.clear();", ""), site("Chunk#cut", "item.setDead();", ""));
    }

    /**
     * Pins INV-TST-15: a together record has two or more sites, says them in its sites alone, names each
     * fragment once, and holds each site to the single form's rules; a complete one is accepted.
     */
    @Test
    @Pins("INV-TST-15")
    @RedWitness(verdict = "a complete record", member = "TestBindingsCheck#eitherFormProblem",
            at = "if (fails.trim().isEmpty()) {", replacedBy = "if (Boolean.TRUE) {",
            fails = "a complete two-site record was refused", on = "2026-10-26")
    @RedWitness(verdict = "one site", member = "TestBindingsCheck#eitherFormProblem",
            at = "if (together.size() < 2) {", replacedBy = "if (Boolean.FALSE) {",
            fails = "a together record of one site was accepted", on = "2026-10-26")
    @RedWitness(verdict = "sites said twice", member = "TestBindingsCheck#eitherFormProblem",
            at = "if (!member.isEmpty() || !at.isEmpty() || !RedWitness.NOT_GIVEN.equals(replacedBy)) {",
            replacedBy = "if (Boolean.FALSE) {",
            fails = "a record naming a site at the top and in its sites was accepted", on = "2026-10-26")
    @RedWitness(verdict = "one fragment twice", member = "TestBindingsCheck#eitherFormProblem",
            at = "} else if (!seen.add(site[0] + \"#\" + site[1].replaceAll(\"\\\\s+\", \"\"))) {",
            replacedBy = "} else if (Boolean.FALSE) {",
            fails = "a record naming one fragment of one member twice was accepted", on = "2026-10-26")
    @RedWitness(verdict = "a constant in a site", member = "TestBindingsCheck#eitherFormProblem",
            at = "if (CONSTANT_CONDITION.matcher(site[2]).find()) {", replacedBy = "if (Boolean.FALSE) {",
            fails = "a site replacing with a constant condition was accepted", on = "2026-10-26")
    @RedWitness(verdict = "a site without a member", member = "TestBindingsCheck#eitherFormProblem",
            at = "if (!MEMBER.matcher(site[0]).matches()) {", replacedBy = "if (Boolean.FALSE) {",
            fails = "a site naming a line, not a member, was accepted", on = "2026-10-26")
    public void aTogetherRecordHasTwoOrMoreWellFormedSitesSaidOnce() {
        assertNull("a complete two-site record was refused",
                TestBindingsCheck.eitherFormProblem("", "", "", UNSET, twoSites(), "a dupe lay", "2026-10-26"));

        String one = TestBindingsCheck.eitherFormProblem("", "", "", UNSET,
                Collections.singletonList(site("Chunk#cut", "inv.clear();", "")), "a dupe lay", "2026-10-26");
        assertTrue("a together record of one site was accepted: " + one, one != null && one.contains("second site"));

        String twice = TestBindingsCheck.eitherFormProblem("", "Chunk#cut", "inv.clear();", "", twoSites(),
                "a dupe lay", "2026-10-26");
        assertTrue("a record naming a site at the top and in its sites was accepted: " + twice,
                twice != null && twice.contains("unset"));

        String repeated = TestBindingsCheck.eitherFormProblem("", "", "", UNSET,
                Arrays.asList(site("Chunk#cut", "inv.clear();", ""), site("Chunk#cut", "inv . clear();", "x();")),
                "a dupe lay", "2026-10-26");
        assertTrue("a record naming one fragment of one member twice was accepted: " + repeated,
                repeated != null && repeated.contains("site 2's own fragment"));

        String constant = TestBindingsCheck.eitherFormProblem("", "", "", UNSET,
                Arrays.asList(site("Chunk#cut", "inv.clear();", ""), site("Chunk#cut", "if (a) {", "if (false) {")),
                "a dupe lay", "2026-10-26");
        assertTrue("a site replacing with a constant condition was accepted: " + constant,
                constant != null && constant.contains("site 2's replacedBy"));

        String line = TestBindingsCheck.eitherFormProblem("", "", "", UNSET,
                Arrays.asList(site("Chunk.java:12", "inv.clear();", ""), site("Chunk#cut", "item.setDead();", "")),
                "a dupe lay", "2026-10-26");
        assertTrue("a site naming a line, not a member, was accepted: " + line,
                line != null && line.contains("site 1's member"));
    }

    /**
     * Pins INV-TST-16: a together record REPRODUCES only when its sites applied together fail with its quote
     * AND each applied alone leaves the method green; a site that reddens alone refuses it.
     */
    @Test
    @Pins("INV-TST-16")
    @RedWitness(verdict = "reproduced", member = "WitnessReplay#judge", at = "return \"REPRODUCED\";",
            replacedBy = "return \"NOT-RED\";",
            fails = "together red and each site alone green did not reproduce", on = "2026-10-26")
    @RedWitness(verdict = "a site red alone", member = "WitnessReplay#judge", at = "if (f != null) {",
            replacedBy = "if (Boolean.FALSE) {",
            fails = "a record whose second site reddened alone was not refused", on = "2026-10-26")
    @RedWitness(verdict = "green together", member = "WitnessReplay#judge",
            at = "return \"NOT-RED the method passed with the replacement(s) applied\";",
            replacedBy = "return \"REPRODUCED\";",
            fails = "a record whose sites left the method green together was not NOT-RED", on = "2026-10-26")
    @RedWitness(verdict = "another failure", member = "WitnessReplay#judge",
            at = "if (!norm(together).contains(q)) {", replacedBy = "if (Boolean.FALSE) {",
            fails = "a record failing with another message was not DIFFERENT", on = "2026-10-26")
    public void aTogetherRecordReproducesOnlyRedTogetherAndGreenAlone() {
        String quote = "a dupe lay beside the pad";
        assertEquals("together red and each site alone green did not reproduce", "REPRODUCED",
                WitnessReplay.judge("a dupe lay beside the pad: 3 items", quote, Arrays.asList(null, null)));

        String redAlone = WitnessReplay.judge("a dupe lay beside the pad: 3 items", quote,
                Arrays.asList(null, "a dupe lay beside the pad: 1 item"));
        assertTrue("a record whose second site reddened alone was not refused: " + redAlone,
                redAlone.startsWith("REFUSED") && redAlone.contains("site 2"));

        String green = WitnessReplay.judge(null, quote, Collections.<String>emptyList());
        assertTrue("a record whose sites left the method green together was not NOT-RED: " + green,
                green.startsWith("NOT-RED"));

        String other = WitnessReplay.judge("the pad is not clear", quote, Arrays.asList(null, null));
        assertTrue("a record failing with another message was not DIFFERENT: " + other, other.startsWith("DIFFERENT"));
    }

    /** A constant: a String is immutable -- the synthetic member whose two defences the sites name. */
    private static final String CHUNK = String.join("\n",
            "package x;",
            "public class Chunk {",
            "    void cut(Inv inv, Item item) {",
            "        inv.clear();",
            "        item.setDead();",
            "    }",
            "}");

    /**
     * Pins INV-TST-15: the sites of a together record locate each in its own member, and two sites whose
     * fragments overlap in one file are refused -- both could not be applied at once.
     */
    @Test
    @Pins("INV-TST-15")
    @RedWitness(verdict = "overlap", member = "WitnessReplay#locateSites",
            at = "if (a.file.equals(b.file) && a.start < b.end && b.start < a.end) {",
            replacedBy = "if (Boolean.FALSE) {",
            fails = "two overlapping sites were not refused", on = "2026-10-26")
    @RedWitness(verdict = "names the site", member = "WitnessReplay#locateSites",
            at = "return sites.size() == 1 ? f.problem : \"site \" + (i + 1)", replacedBy = "return f.problem",
            fails = "a site that does not locate was not named", on = "2026-10-26")
    public void overlappingSitesAreRefusedAndAMissingSiteIsNamed() throws IOException {
        Path root = folder.getRoot().toPath();
        Path file = root.resolve("src/main/java/x/Chunk.java");
        Files.createDirectories(file.getParent());
        Files.write(file, CHUNK.getBytes(StandardCharsets.UTF_8));

        assertNull("two distinct sites of one member did not locate",
                WitnessReplay.locateTogether(root, twoSites()));
        String overlap = WitnessReplay.locateTogether(root,
                Arrays.asList(site("Chunk#cut", "inv.clear();", ""), site("Chunk#cut", "clear();", "")));
        assertTrue("two overlapping sites were not refused: " + overlap, overlap != null && overlap.contains("overlap"));
        String missing = WitnessReplay.locateTogether(root,
                Arrays.asList(site("Chunk#cut", "inv.clear();", ""), site("Chunk#cut", "drop();", "")));
        assertTrue("a site that does not locate was not named: " + missing,
                missing != null && missing.startsWith("site 2"));
    }
}
