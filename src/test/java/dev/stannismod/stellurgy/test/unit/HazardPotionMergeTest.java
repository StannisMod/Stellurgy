package dev.stannismod.stellurgy.test.unit;

/**
 * MECH-ATM-16c's pure merge law, independent of the live application test. Map keys here are authored
 * integers, not registry lookups. The private pure boundary needs neither a world nor a game boot.
 */
public class HazardPotionMergeTest {
    @dev.stannismod.stellurgy.test.contract.Pins("MECH-ATM-16c")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "HazardExposure#keepStrongest",
            at = "if (amplifier == HazardEffect.NONE)", replacedBy = "if (Boolean.TRUE)",
            fails = "potion merge must retain the strongest request and preserve other kinds", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "HazardExposure#keepStrongest",
            at = "if (amplifier == HazardEffect.NONE)", replacedBy = "if (Boolean.FALSE)",
            fails = "potion merge must retain the strongest request and preserve other kinds", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "HazardExposure#keepStrongest",
            at = "amplifier > held", replacedBy = "amplifier < held",
            fails = "potion merge must retain the strongest request and preserve other kinds", on = "2026-11-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "HazardExposure#keepStrongest",
            at = "into.put(potionId, amplifier);", replacedBy = "into.clear(); into.put(potionId, amplifier);",
            fails = "potion merge must retain the strongest request and preserve other kinds", on = "2026-11-28")
    @org.junit.Test
    public void mergeKeepsTheStrongestRequestAndPreservesOtherPotionKinds() throws Exception {
        java.lang.reflect.Method merge = dev.stannismod.stellurgy.atmosphere.hazard.HazardExposure.class
                .getDeclaredMethod("keepStrongest", java.util.Map.class, int.class, int.class);
        merge.setAccessible(true);
        java.lang.reflect.Field absent = dev.stannismod.stellurgy.atmosphere.hazard.HazardEffect.class.getDeclaredField("NONE");
        absent.setAccessible(true);
        int none = absent.getInt(null);
        int primary = 0, other = 1, otherAmplifier = 23;
        int[] seeds = {Integer.MIN_VALUE, -2, 0, 1, 3, Integer.MAX_VALUE};
        int[] requests = {none, Integer.MIN_VALUE, -2, 0, 1, 3, Integer.MAX_VALUE, none};
        for (int start = -1; start < seeds.length; start++) {
            java.util.Map<Integer, Integer> actual = new java.util.HashMap<>();
            actual.put(other, otherAmplifier);
            java.util.List<Integer> eligible = new java.util.ArrayList<>();
            if (start >= 0) {
                actual.put(primary, seeds[start]);
                eligible.add(seeds[start]);
            }
            for (int incoming : requests) {
                if (incoming != none) eligible.add(incoming);
                java.util.Map<Integer, Integer> expected = new java.util.HashMap<>();
                expected.put(other, otherAmplifier);
                if (!eligible.isEmpty()) expected.put(primary, java.util.Collections.max(eligible));
                merge.invoke(null, actual, primary, incoming);
                org.junit.Assert.assertEquals("potion merge must retain the strongest request and preserve other kinds", expected, actual);
            }
        }
    }
}
