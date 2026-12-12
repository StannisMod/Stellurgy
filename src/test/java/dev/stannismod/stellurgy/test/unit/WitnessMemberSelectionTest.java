package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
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
 * A record selects a declared nested type, independently of its sibling's member name: the member is
 * read off a scratch tree, so the selection under test is the one a replaying build makes.
 */
public class WitnessMemberSelectionTest {
    @Pins("INV-TST-18")
    @Regions(of = "INV-TST-18", value = {"nested target", "sibling target"})
    @RedWitness(member = "MemberAddress.Decl#chainEndsWith",
            at = "if (d == null || !d.name.equals(chain.get(i))) {",
            replacedBy = "if (d == null) {",
            fails = "a nested target must locate its own member rather than its earlier sibling", on = "2026-12-12")
    @Test
    public void aNestedTargetSelectsItsOwnMemberRatherThanItsSiblings() throws Exception {
        write("src/main/java/Box.java", "class Box { class Left { int same() { return 11; } }"
                + " class Right { int same() { return 22; } } }");
        assertLocates("a nested target must locate its own member rather than its earlier sibling",
                "Right#same", "return 22;");
        assertDoesNotLocate("a nested target must locate its own member rather than its earlier sibling",
                "Right#same", "return 11;");
        assertLocates("the sibling target must still locate its own member", "Left#same", "return 11;");
        assertDoesNotLocate("the sibling target must still locate its own member", "Left#same", "return 22;");
    }

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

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
