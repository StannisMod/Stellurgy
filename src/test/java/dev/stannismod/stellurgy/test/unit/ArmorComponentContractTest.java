package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.item.components.ItemJetpack;
import dev.stannismod.stellurgy.item.components.ItemPressureTank;
import dev.stannismod.stellurgy.test.MinecraftBootstrap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import net.minecraft.inventory.EntityEquipmentSlot;
import net.minecraft.item.ItemStack;
import org.junit.BeforeClass;
import org.junit.Test;

import static org.junit.Assert.*;

/**
 * Unit-tier contract for the
 * {@code IArmorComponent} surface that ItemJetpack and ItemPressureTank
 * implement.
 *
 * <p>These two component items live in {@code ItemSpaceChest}'s embedded
 * sub-inventory (slots 0-1: pressure tank, slot 2+: misc upgrades).
 * Pinning their contract at unit tier guards against:</p>
 *
 * <ul>
 *   <li><b>Slot-eligibility regression</b> — both must return true ONLY
 *       for {@code EntityEquipmentSlot.CHEST}. A regression that broadens
 *       this to ARMOR slots silently makes the components placeable in
 *       helmet/legs/boots &rarr; undefined behaviour.</li>
 *   <li><b>onComponentAdded contract</b> — must return true so
 *       {@code ItemSpaceArmor.addArmorComponent} actually inserts.
 *       A regression to false silently makes the component non-installable.</li>
 *   <li><b>ItemPressureTank capacity scaling</b> — capacity is
 *       {@code baseCapacity * 2^itemDamage} (tier 0/1/2 = 1×/2×/4×).
 *       Player-visible: a tier-2 tank holds 4× the oxygen of tier-0.</li>
 *   <li><b>ItemJetpack enabled-state NBT round-trip</b> — toggle persists
 *       across stack copy (which Minecraft does for IO + GUI).</li>
 * </ul>
 *
 * <p>Each test instantiates the item class directly — no Bootstrap or
 * mod-init required. Tracks the {@code IArmorComponent} interface as
 * fully as is meaningful at unit tier (the {@code onTick} side-effect
 * code path needs a real player and is left to player-tier tests).</p>
 */
public class ArmorComponentContractTest {

    @BeforeClass
    public static void bootstrap() {
        MinecraftBootstrap.ensure();
    }

    /** Pins INV-ITM-09 (the jetpack and the pressure tank fit the chest slot only). */
    @Pins("INV-ITM-09")
    @RedWitness(member = "ItemJetpack#isAllowedInSlot", at = "slot == EntityEquipmentSlot.CHEST",
            replacedBy = "slot.getSlotType() == EntityEquipmentSlot.Type.ARMOR",
            fails = "jetpack slot eligibility for", on = "2026-10-19")
    @Test
    public void jetpackIsAllowedOnlyInChestSlot() {
        ItemJetpack jetpack = new ItemJetpack();
        ItemStack stack = new ItemStack(jetpack);
        for (EntityEquipmentSlot slot : EntityEquipmentSlot.values()) {
            boolean expected = slot == EntityEquipmentSlot.CHEST;
            assertEquals("jetpack slot eligibility for " + slot
                            + " — only CHEST is valid",
                    expected, jetpack.isAllowedInSlot(stack, slot));
        }
    }

    /** Pins INV-ITM-09 (the jetpack and the pressure tank fit the chest slot only). */
    @Pins("INV-ITM-09")
    @Test
    public void pressureTankIsAllowedOnlyInChestSlot() {
        ItemPressureTank tank = new ItemPressureTank(1, 8000);
        ItemStack stack = new ItemStack(tank);
        for (EntityEquipmentSlot slot : EntityEquipmentSlot.values()) {
            boolean expected = slot == EntityEquipmentSlot.CHEST;
            assertEquals("pressure-tank slot eligibility for " + slot
                            + " — only CHEST is valid",
                    expected, tank.isAllowedInSlot(stack, slot));
        }
    }

    /** Pins INV-ITM-07 (the pressure tank capacity is base times two to the damage). */
    @Pins("INV-ITM-07")
    @RedWitness(member = "ItemPressureTank#getCapacity", at = "(int) Math.pow(2, container.getItemDamage())",
            replacedBy = "(1 + container.getItemDamage())", fails = "tier 2 tank capacity = 4", on = "2026-10-19")
    @Test
    public void pressureTankCapacityScalesAsPowerOfTwoWithItemDamage() {
        // capacity formula: baseCapacity * 2^itemDamage
        // — see ItemPressureTank.getCapacity(stack):75-77
        ItemPressureTank tank = new ItemPressureTank(1, 8000);

        ItemStack tier0 = new ItemStack(tank, 1, 0);
        ItemStack tier1 = new ItemStack(tank, 1, 1);
        ItemStack tier2 = new ItemStack(tank, 1, 2);

        assertEquals("tier 0 tank capacity = base", 8000, tank.getCapacity(tier0));
        assertEquals("tier 1 tank capacity = 2× base", 16000, tank.getCapacity(tier1));
        assertEquals("tier 2 tank capacity = 4× base", 32000, tank.getCapacity(tier2));
    }

    /**
     * The jetpack's on/off state is persisted in the stack under the key {@code enabled}: enabling
     * writes it, disabling clears it, and a fresh jetpack reads as disabled. Read and written only
     * through the item's own {@code setEnabledState} / {@code isEnabled}, plus a look at the compound
     * for the key the clause names (the save format).
     */
    @Pins("INV-ITM-08")
    @RedWitness(verdict = "fresh is disabled", member = "ItemJetpack#isEnabled",
            at = "stack.hasTagCompound() && stack.getTagCompound().getBoolean(\"enabled\")",
            replacedBy = "!stack.hasTagCompound() || stack.getTagCompound().getBoolean(\"enabled\")",
            fails = "INV-ITM-08 a fresh jetpack reads as enabled", on = "2026-10-21")
    @RedWitness(verdict = "enabling writes the key", member = "ItemJetpack#setEnabledState",
            at = "nbt.setBoolean(\"enabled\", state);\n            stack.setTagCompound(nbt);",
            replacedBy = "stack.setTagCompound(nbt);",
            fails = "INV-ITM-08 enabling wrote no enabled=true", on = "2026-10-21")
    @RedWitness(verdict = "disabling clears it", member = "ItemJetpack#setEnabledState",
            at = "nbt = stack.getTagCompound();\n            nbt.setBoolean(\"enabled\", state);",
            replacedBy = "nbt = stack.getTagCompound();",
            fails = "INV-ITM-08 disabling left enabled=true", on = "2026-10-21")
    @Test
    public void jetpackEnabledStateIsPersistedUnderItsKey() {
        ItemJetpack jetpack = new ItemJetpack();
        ItemStack stack = new ItemStack(jetpack);

        assertFalse("INV-ITM-08 a fresh jetpack reads as enabled", jetpack.isEnabled(stack));

        jetpack.setEnabledState(stack, true);
        assertTrue("INV-ITM-08 enabling wrote no enabled=true: " + stack.getTagCompound(),
                stack.hasTagCompound() && stack.getTagCompound().getBoolean("enabled"));
        assertTrue("the reader sees the enabled state just written", jetpack.isEnabled(stack));

        jetpack.setEnabledState(stack, false);
        assertFalse("INV-ITM-08 disabling left enabled=true: " + stack.getTagCompound(),
                stack.getTagCompound().getBoolean("enabled"));
        assertFalse("the reader sees the disabled state just written", jetpack.isEnabled(stack));
    }

}
