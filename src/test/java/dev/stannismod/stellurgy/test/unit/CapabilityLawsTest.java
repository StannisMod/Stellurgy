package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.armor.ItemSpaceArmor;
import dev.stannismod.stellurgy.capability.CapabilityProtectiveArmor;
import dev.stannismod.stellurgy.test.MinecraftBootstrap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import net.minecraft.inventory.EntityEquipmentSlot;
import net.minecraft.item.ItemArmor;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.event.AttachCapabilitiesEvent;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.Collections;

import static org.junit.Assert.assertEquals;

/**
 * The laws of the {@code capability} subsystem (docs/system/20-subsystems/capability.md) that a test
 * can enter without a running game: the attach handler is called directly with an event the test
 * builds, on a suit item the test constructs.
 *
 * <p>What it does not see: whether Forge actually delivers the event to the handler (the handler's
 * registration on the event bus happens at mod construction, which only a boot performs), and
 * whether the four registered suit pieces resolve the capability in a running game.</p>
 */
public class CapabilityLawsTest {

    @BeforeClass
    public static void bootstrap() {
        MinecraftBootstrap.ensure();
    }

    /**
     * INV-CAP-02: the protective-armor provider is attached to a suit stack under the literal key
     * {@code stellurgy:ProtectiveArmor} - the name dependent mods look it up by. The expected key is
     * built from the clause's literal, not from production, and the verdict compares the whole key set,
     * so the provider must be there (not merely some other key absent).
     */
    @Pins("INV-CAP-02")
    @RedWitness(member = "CapabilityProtectiveArmor#KEY", at = "\"stellurgy:ProtectiveArmor\"",
            replacedBy = "\"stellurgy:protective_armor\"",
            fails = "INV-CAP-02 the suit's provider is not under the contractual key", on = "2026-10-21")
    @Test
    public void suitProviderIsAttachedUnderTheContractualKey() {
        ResourceLocation contractual = new ResourceLocation("stellurgy:ProtectiveArmor");
        CapabilityProtectiveArmor handler = new CapabilityProtectiveArmor();

        ItemSpaceArmor suitPiece = new ItemSpaceArmor(ItemArmor.ArmorMaterial.LEATHER, EntityEquipmentSlot.CHEST, 1);
        AttachCapabilitiesEvent<ItemStack> suitEvent =
                new AttachCapabilitiesEvent<>(ItemStack.class, new ItemStack(suitPiece));
        handler.attachCapabilities(suitEvent);

        assertEquals("INV-CAP-02 the suit's provider is not under the contractual key: "
                        + suitEvent.getCapabilities().keySet(),
                Collections.singleton(contractual), suitEvent.getCapabilities().keySet());
    }
}
