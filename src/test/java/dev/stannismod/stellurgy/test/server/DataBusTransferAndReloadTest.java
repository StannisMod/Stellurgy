package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.*;

public class DataBusTransferAndReloadTest extends AbstractSharedServerTest {
    @Pins("INV-INFRA-19")
    @RedWitness(member = "TileDataBus#loadData", at = "chip.getData(),", replacedBy = "0,",
            fails = "the bus must gain or lose exactly the accepted data", on = "2026-11-27")
    @RedWitness(member = "TileDataBus#loadData", at = "item.removeData(itemStack, moved, DataStorage.DataType.UNDEFINED);",
            replacedBy = "", fails = "the chip must keep exactly its untransferred data", on = "2026-11-27")
    @RedWitness(member = "TileDataBus#loadData", at = "item.removeData(itemStack, moved, DataStorage.DataType.UNDEFINED);",
            replacedBy = "item.removeData(itemStack, chip.getData(), DataStorage.DataType.UNDEFINED);",
            fails = "the chip must keep exactly its untransferred data", on = "2026-11-27")
    @RedWitness(member = "TileDataBus#storeData", at = "this.data.getData(),", replacedBy = "0,",
            fails = "the bus must gain or lose exactly the accepted data", on = "2026-11-27")
    @RedWitness(member = "TileDataBus#storeData", at = "this.data.removeData(added, true);", replacedBy = "",
            fails = "the bus must gain or lose exactly the accepted data", on = "2026-11-27")
    @RedWitness(member = "TileDataBus#storeData", at = "this.data.removeData(added, true);",
            replacedBy = "this.data.removeData(this.data.getData(), true);",
            fails = "the bus must gain or lose exactly the accepted data", on = "2026-11-27")
    @RedWitness(member = "DataStorage#addData", at = "if (!accepts) return 0;",
            replacedBy = "if (Boolean.FALSE) return 0;",
            fails = "the bus must gain or lose exactly the accepted data", on = "2026-11-27")
    @RedWitness(member = "TileDataBus#loadData", at = "inventory.setInventorySlotContents(1, decrStackSize(0, 1));",
            replacedBy = "", fails = "the transferred chip must emerge in the output slot", on = "2026-11-27")
    @RedWitness(member = "TileDataBus#storeData", at = "inventory.setInventorySlotContents(1, decrStackSize(0, 1));",
            replacedBy = "", fails = "the transferred chip must emerge in the output slot", on = "2026-11-27")
    @RedWitness(member = "TileDataBus#loadData", at = "decrStackSize(0, 1)",
            replacedBy = "inventory.getStackInSlot(0).copy()",
            fails = "the input slot must release the transferred chip", on = "2026-11-27")
    @RedWitness(member = "TileDataBus#storeData", at = "decrStackSize(0, 1)",
            replacedBy = "inventory.getStackInSlot(0).copy()",
            fails = "the input slot must release the transferred chip", on = "2026-11-27")
    @RedWitness(member = "TileDataBus#loadData", at = "inventory.setInventorySlotContents(1, decrStackSize(0, 1));",
            replacedBy = "ItemStack duplicated = decrStackSize(0, 1); duplicated.setCount(2); inventory.setInventorySlotContents(1, duplicated);",
            fails = "the transfer must not duplicate its data chip", on = "2026-11-27")
    @RedWitness(member = "TileDataBus#storeData", at = "inventory.setInventorySlotContents(1, decrStackSize(0, 1));",
            replacedBy = "ItemStack duplicated = decrStackSize(0, 1); duplicated.setCount(2); inventory.setInventorySlotContents(1, duplicated);",
            fails = "the transfer must not duplicate its data chip", on = "2026-11-27")
    @Test
    public void automaticTransfersConserveBothEndsForFullPartialAndRefusedAcceptance() throws Exception {
        int chipMax = -1;
        for (int region = 0; region < 6; region++) {
            String at = plot().dim + " " + plot().x(region * 3) + " "
                    + dev.stannismod.stellurgy.test.FixtureSite.OPEN_AIR_Y + " " + plot().z(0);
            arrange("stellurgytest place " + at + " stellurgy:loader 0").requireOk();
            int busMax = read("stellurgytest hatch data-info " + at).integer("max");
            int beforeBus = region == 0 ? 0 : region == 1 ? busMax - 7 : region == 2 ? 10 : region == 3 ? 37 : busMax;
            int beforeChip = region < 3 ? 37 : region == 3 ? 0 : region == 4 ? chipMax - 7 : 1;
            int accepted = region == 0 || region == 3 ? 37 : region == 1 || region == 4 ? 7 : 0;
            String type = region == 2 || region == 5 ? "TEMPERATURE" : "DISTANCE";
            arrange("stellurgytest infra databus-set-data " + at + " DISTANCE " + beforeBus).requireOk();
            requireArranged("the actual bus must hold the requested starting amount",
                    read("stellurgytest hatch data-info " + at).integer("data") == beforeBus);
            Reply inserted = act("stellurgytest hatch insert-data-chip " + at + " 0 stellurgy:dataUnit "
                    + beforeChip + " " + type + " 0");
            inserted.requireOk();
            requireArranged("the supplied chip must hold the requested starting amount",
                    inserted.integer("offeredData") == beforeChip);
            chipMax = inserted.integer("offeredMax");
            Reply after = read("stellurgytest hatch data-info " + at);
            Reply output = after.element("slots", "slot", "1");
            assertFalse("the transferred chip must emerge in the output slot: " + after, output.bool("empty"));
            assertTrue("the input slot must release the transferred chip: " + after,
                    after.element("slots", "slot", "0").bool("empty"));
            boolean loading = region < 3;
            assertEquals("the bus must gain or lose exactly the accepted data: region " + region + " " + after,
                    beforeBus + (loading ? accepted : -accepted), after.integer("data"));
            assertEquals("the chip must keep exactly its untransferred data: region " + region + " " + after,
                    beforeChip + (loading ? -accepted : accepted), output.integer("data"));
            assertEquals("the transfer must not duplicate its data chip", 1, output.integer("count"));
        }
    }

    @Pins("INV-INFRA-20")
    @RedWitness(member = "TileDataBusBig#readFromNBTHelper", at = "enforceBigCapacity();", replacedBy = "",
            fails = "a loaded big bus must use the current configured capacity", on = "2026-11-27")
    @RedWitness(together = {
            @RedWitness.Site(member = "DataStorage#setMaxData", at = "if (data > maxData) data = maxData;", replacedBy = ""),
            @RedWitness.Site(member = "TileDataBusBig#enforceBigCapacity",
                    at = "if (this.data.getData() > max) { this.data.setData(max, this.data.getDataType()); }", replacedBy = "")},
            fails = "a loaded big bus must clamp overfull stored data", on = "2026-11-27")
    @RedWitness(member = "TileDataBusBig#readFromNBTHelper", at = "super.readFromNBTHelper(nbtTagCompound);",
            replacedBy = "super.readFromNBTHelper(nbtTagCompound); this.data.setDataType(dev.stannismod.stellurgy.api.DataStorage.DataType.UNDEFINED);",
            fails = "a load must retain the stored data type", on = "2026-11-27")
    @Test
    public void everyDiskLoadReappliesCapacityAndClampsTheStoredData() throws Exception {
        String original = read("stellurgytest config get dataBusBigMultiplier").text("value");
        int x = plot().x(0);
        int z = plot().z(0);
        String at = plot().dim + " " + x + " " + dev.stannismod.stellurgy.test.FixtureSite.OPEN_AIR_Y + " " + z;
        String ordinary = plot().dim + " " + plot().x(3) + " " + dev.stannismod.stellurgy.test.FixtureSite.OPEN_AIR_Y + " " + z;
        try {
            arrange("stellurgytest place " + ordinary + " stellurgy:loader 0").requireOk();
            int baseMax = read("stellurgytest hatch data-info " + ordinary).integer("max");
            arrange("stellurgytest config set dataBusBigMultiplier 5").requireOk();
            arrange("stellurgytest place " + at + " stellurgy:databusbig").requireOk();
            int capacity = read("stellurgytest hatch data-info " + at).integer("max");
            requireArranged("the starting bus must be larger than the smaller reload region", capacity > baseMax);
            int[] multipliers = {1, 3, 0, 21};
            int[] clampedMultipliers = {1, 3, 1, 20};
            for (int region = 0; region < multipliers.length; region++) {
                arrange("stellurgytest infra databus-set-data " + at + " DISTANCE " + capacity).requireOk();
                int before = read("stellurgytest hatch data-info " + at).integer("data");
                requireArranged("the saved bus must actually hold its full old capacity", before == capacity);
                arrange("stellurgytest config set dataBusBigMultiplier " + multipliers[region]).requireOk();
                Reply cycled = arrange("stellurgytest chunk cycle " + plot().dim + " " + (x >> 4) + " " + (z >> 4));
                cycled.requireOk();
                requireArranged("the chunk must really leave memory and reload", cycled.bool("dropped")
                        && cycled.bool("reloaded") && !cycled.bool("sameInstance"));
                Reply loaded = read("stellurgytest hatch data-info " + at);
                capacity = baseMax * clampedMultipliers[region];
                assertEquals("a loaded big bus must use the current configured capacity: " + loaded,
                        capacity, loaded.integer("max"));
                assertEquals("a loaded big bus must clamp overfull stored data: " + loaded,
                        Math.min(before, capacity), loaded.integer("data"));
                assertEquals("a load must retain the stored data type", "DISTANCE", loaded.text("type"));
            }
        } finally {
            arrange("stellurgytest config set dataBusBigMultiplier " + original).requireOk();
        }
    }
}
