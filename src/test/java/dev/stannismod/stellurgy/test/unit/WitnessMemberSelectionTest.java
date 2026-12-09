package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import org.junit.Test;
import java.lang.reflect.Method;
import static org.junit.Assert.assertTrue;

/** A record selects a declared nested type, independently of its sibling's member name. */
public class WitnessMemberSelectionTest {
    @Pins("INV-TST-11")
    @Regions(of = "INV-TST-11", value = {"nested target", "sibling target"})
    @RedWitness(member = "WitnessReplay#declaredMemberBody", at = "int opening = src.indexOf('{', declared.end());",
            replacedBy = "int opening = src.indexOf('{');",
            fails = "a nested target must locate its own member rather than its earlier sibling", on = "2026-12-08")
    @Test
    public void aNestedTargetSelectsItsOwnMemberRatherThanItsSiblings() throws Exception {
        String source = "class Box { class Left { int same() { return 11; } }"
                + " class Right { int same() { return 22; } } }";
        Method select = Class.forName("dev.stannismod.stellurgy.test.contract.WitnessReplay")
                .getDeclaredMethod("declaredMemberBody", String.class, String.class, String.class);
        select.setAccessible(true);
        int[] right = (int[]) select.invoke(null, source, "Right", "same");
        int[] left = (int[]) select.invoke(null, source, "Left", "same");
        int leftToken = source.indexOf("11"), rightToken = source.indexOf("22");
        assertTrue("a nested target must locate its own member rather than its earlier sibling",
                right != null && right[0] <= rightToken && rightToken < right[1]
                        && !(right[0] <= leftToken && leftToken < right[1]));
        assertTrue("the sibling target must still locate its own member",
                left != null && left[0] <= leftToken && leftToken < left[1]
                        && !(left[0] <= rightToken && rightToken < left[1]));
    }
}
