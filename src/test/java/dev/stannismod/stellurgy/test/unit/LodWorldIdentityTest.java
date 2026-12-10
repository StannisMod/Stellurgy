package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.integration.dh.LodSaveIdentity;
import dev.stannismod.stellurgy.integration.dh.LodWorldIdentity;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import net.minecraft.nbt.NBTTagCompound;
import org.junit.Test;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static org.junit.Assert.*;

public class LodWorldIdentityTest {
    @Pins("INV-SPC-25")
    @RedWitness(member = "LodIdentity#withDhServer",
            at = "new LodIdentity(logicalKey, nativeCacheKey, true)",
            replacedBy = "new LodIdentity(logicalKey, logicalKey, true)", fails = "INV-SPC-25", on = "2026-11-04")
    @RedWitness(member = "LodIdentity#withoutDhServer",
            at = "new LodIdentity(logicalKey, logicalKey, false)",
            replacedBy = "new LodIdentity(logicalKey, logicalKey, true)", fails = "INV-SPC-25", on = "2026-11-04")
    @Test
    public void nativeNamespaceIsPreservedAndClientOnlyModeIsExplicit() {
        dev.stannismod.stellurgy.integration.dh.LodIdentity clientOnly =
                dev.stannismod.stellurgy.integration.dh.LodIdentity.withoutDhServer("cell-A");
        assertFalse("INV-SPC-25: client-only mode is explicit", clientOnly.dhServer);
        assertEquals("INV-SPC-25: client-only cache uses the logical identity", "cell-A", clientOnly.cacheKey);
        dev.stannismod.stellurgy.integration.dh.LodIdentity paired =
                dev.stannismod.stellurgy.integration.dh.LodIdentity.withDhServer("cell-A", "custom-server@native-prefix@cell-A");
        assertTrue("INV-SPC-25: paired mode is explicit", paired.dhServer);
        assertEquals("INV-SPC-25: native DH namespace is not guessed or discarded",
                "custom-server@native-prefix@cell-A", paired.cacheKey);
        assertEquals("INV-SPC-25: logical ownership is independent of that namespace", "cell-A", paired.logicalKey);
    }

    @Pins("INV-SPC-25")
    @RedWitness(member = "LodWorldIdentity#forStore", at = "+ relativeStore",
            replacedBy = "+ \"\"", fails = "INV-SPC-25", on = "2026-11-04")
    @RedWitness(member = "LodWorldIdentity#forStore", at = "save.toString()",
            replacedBy = "\"stellurgy@\"", fails = "INV-SPC-25", on = "2026-11-04")
    @RedWitness(member = "LodWorldIdentity#forStore", at = "incarnation.toString()",
            replacedBy = "\"\"", fails = "INV-SPC-25", on = "2026-11-04")
    @Test
    public void differentSavesAndLogicalStoresNeverShareAKey() {
        Set<String> identities = new HashSet<>();
        String[] stores = {"advRocketry/spacepool/cell_1_0_0", "advRocketry/spacepool/cell_2_0_0",
                "advRocketry/spacepool/hyperspace", "advRocketry/DIM9301"};
        for (String save : new String[] {"08ff935f-67bf-4dbb-bf77-91d775fb612b", "23a57384-72c9-4895-858f-dfe70afaf111"}) {
            for (String store : stores) {
                for (String incarnation : new String[] {"0b180e35-f490-4ec7-95e5-5c88611c614a", "09f25eab-ef48-4ea8-86dc-ce9d29f67a95"}) {
                    String key = LodWorldIdentity.forStore(UUID.fromString(save), UUID.fromString(incarnation), store);
                    assertTrue("INV-SPC-25: different save/store/incarnation triples remain distinct", identities.add(key));
                    assertEquals("INV-SPC-25: returning to a retained store reuses its identity", key,
                            LodWorldIdentity.forStore(UUID.fromString(save), UUID.fromString(incarnation), store));
                    assertTrue("INV-SPC-25: cache identity is a single portable filename", key.matches("[A-Za-z0-9_@-]+"));
                    assertTrue("INV-SPC-25: a deep store path cannot make Windows cache filenames grow", key.length() <= 64);
                }
            }
        }
        assertEquals("INV-SPC-25: every declared triple was visited", 16, identities.size());
    }

    @Pins("INV-SPC-25")
    @RedWitness(member = "LodSaveIdentity#writeToNBT", at = "identity.toString()",
            replacedBy = "new java.util.UUID(0L, 0L).toString()", fails = "INV-SPC-25", on = "2026-11-04")
    @Test
    public void theSaveIdentityRoundTripsWithoutChanging() {
        String identity = "08ff935f-67bf-4dbb-bf77-91d775fb612b";
        NBTTagCompound input = new NBTTagCompound();
        input.setString("identity", identity);
        LodSaveIdentity data = new LodSaveIdentity("test");
        data.readFromNBT(input);
        LodSaveIdentity restored = new LodSaveIdentity("test");
        restored.readFromNBT(data.writeToNBT(new NBTTagCompound()));
        assertEquals("INV-SPC-25: the persistent save identity survives reload", identity,
                restored.writeToNBT(new NBTTagCompound()).getString("identity"));
    }
}
