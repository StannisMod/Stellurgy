package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.*;

public class PowerPortPointerPersistenceTest extends AbstractSharedServerTest {
    @Pins("INV-LVP-20")
    @RedWitness(member = "TilePointer#getMasterBlock", at = "masterBlock = this.world.getTileEntity(masterBlockPos);",
            replacedBy = "masterBlock = null;", fails = "a lazily resolved pointer must find the world master", on = "2026-11-27")
    @RedWitness(member = "TilePointer#getMasterBlock", at = "masterBlock == null || masterBlock.isInvalid()",
            replacedBy = "masterBlock == null", fails = "an invalid cached master must be replaced by the current world tile", on = "2026-11-27")
    @RedWitness(member = "TilePointer#writeToNBTHelper", at = "nbtTagCompound.setInteger(\"masterX\", masterBlockPos.getX());", replacedBy = "",
            fails = "the pointer must retain all master coordinates across reload", on = "2026-11-27")
    @RedWitness(member = "TilePointer#writeToNBTHelper", at = "nbtTagCompound.setInteger(\"masterY\", masterBlockPos.getY());", replacedBy = "",
            fails = "the pointer must retain all master coordinates across reload", on = "2026-11-27")
    @RedWitness(member = "TilePointer#writeToNBTHelper", at = "nbtTagCompound.setInteger(\"masterZ\", masterBlockPos.getZ());", replacedBy = "",
            fails = "the pointer must retain all master coordinates across reload", on = "2026-11-27")
    @RedWitness(member = "TilePointer#readFromNBTHelper", at = "nbtTagCompound.getInteger(\"masterY\")", replacedBy = "0",
            fails = "the pointer must retain all master coordinates across reload", on = "2026-11-27")
    @RedWitness(member = "TilePointer#readFromNBTHelper", at = "nbtTagCompound.getInteger(\"masterZ\"));",
            replacedBy = "nbtTagCompound.getInteger(\"masterZ\")); if (world != null) getMasterBlock();",
            fails = "reading coordinates on a live tile must leave the master unresolved", on = "2026-11-27")
    @RedWitness(member = "TilePointer#writeToNBTHelper", at = "return nbtTagCompound;",
            replacedBy = "if (masterBlock != null) nbtTagCompound.setTag(\"masterPayload\", masterBlock.writeToNBT(new NBTTagCompound())); return nbtTagCompound;",
            fails = "the pointer must persist coordinates independently of the master's payload", on = "2026-11-27")
    @Test
    public void coordinatesSurviveReloadWithoutSerializingOrEagerlyResolvingTheMaster() throws Exception {
        int x = plot().x(0), y = FixtureSite.OPEN_AIR_Y, z = plot().z(0);
        String port = plot().dim + " " + x + " " + y + " " + z;
        String master = plot().dim + " " + (x + 3) + " " + (y + 1) + " " + (z + 2);
        arrange("stellurgytest place " + port + " libvulpes:forgepowerinput").requireOk();
        arrange("stellurgytest place " + master + " stellurgy:rollingMachine").requireOk();
        arrange("stellurgytest machine pointer-bind " + port + " " + (x + 3) + " " + (y + 1) + " " + (z + 2)).requireOk();
        Reply bound = read("stellurgytest machine pointer-info " + port);
        requireArranged("binding a real unformed controller must leave its pointer cache empty", bound.bool("hasMaster") && !bound.bool("cached"));
        assertTrue("a lazily resolved pointer must find the world master", act("stellurgytest machine pointer-resolve " + port).bool("resolvedCurrent"));
        Reply before = read("stellurgytest machine pointer-info " + port);
        arrange("stellurgytest machine set-enabled " + master + " true").requireOk();
        Reply changed = read("stellurgytest machine pointer-info " + port);
        requireArranged("the master's own saved payload must actually change", !before.text("masterNbt").equals(changed.text("masterNbt")));
        assertEquals("the pointer must persist coordinates independently of the master's payload", before.text("ownNbt"), changed.text("ownNbt"));
        arrange("stellurgytest place " + master + " minecraft:air").requireOk();
        arrange("stellurgytest place " + master + " stellurgy:rollingMachine").requireOk();
        Reply stale = read("stellurgytest machine pointer-info " + port);
        requireArranged("replacing the master must invalidate the cached object", stale.bool("cached") && stale.bool("cachedInvalid"));
        assertTrue("an invalid cached master must be replaced by the current world tile",
                act("stellurgytest machine pointer-resolve " + port).bool("resolvedCurrent"));
        Reply cycle = arrange("stellurgytest chunk cycle " + plot().dim + " " + (x >> 4) + " " + (z >> 4));
        cycle.requireOk();
        requireArranged("the actual pointer chunk must unload and reload", cycle.bool("dropped") && cycle.bool("reloaded") && !cycle.bool("sameInstance"));
        Reply loaded = read("stellurgytest machine pointer-info " + port);
        assertArrayEquals("the pointer must retain all master coordinates across reload", new int[]{x + 3, y + 1, z + 2}, loaded.blockPos("masterPos"));
        act("stellurgytest machine pointer-read-update " + port).requireOk();
        assertFalse("reading coordinates on a live tile must leave the master unresolved",
                read("stellurgytest machine pointer-info " + port).bool("cached"));
    }
}
