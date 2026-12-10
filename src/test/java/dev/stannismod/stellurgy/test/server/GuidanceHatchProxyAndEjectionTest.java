package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.*;

public class GuidanceHatchProxyAndEjectionTest extends AbstractSharedServerTest {
    private final dev.stannismod.stellurgy.test.ScenarioRockets rockets =
            dev.stannismod.stellurgy.test.ScenarioRockets.of(commands(), evictionReports());
    private boolean ownsLinkerUser;

    @org.junit.After
    public void disposeOfOwnedRockets() throws Exception {
        if (ownsLinkerUser) act("stellurgytest player release").requireOk();
        rockets.disposeStanding();
    }

    @Pins("INV-INFRA-17")
    @RedWitness(member = "TileGuidanceComputerAccessHatch#getStackInSlot", at = "return ItemStack.EMPTY;",
            replacedBy = "return new ItemStack(net.minecraft.init.Items.STICK);",
            fails = "an unlinked hatch must expose an empty slot", on = "2026-11-27")
    @RedWitness(member = "TileGuidanceComputerAccessHatch#getStackInSlot", at = "return guidanceComputer.getStackInSlot(index);",
            replacedBy = "return ItemStack.EMPTY;", fails = "the hatch must read the rocket's actual chip", on = "2026-11-27")
    @RedWitness(member = "TileGuidanceComputerAccessHatch#setInventorySlotContents", at = "guidanceComputer.setInventorySlotContents(index, stack);",
            replacedBy = "", fails = "a hatch write must reach the rocket's computer", on = "2026-11-27")
    @RedWitness(member = "TileGuidanceComputerAccessHatch#decrStackSize", at = "return guidanceComputer.decrStackSize(index, count);",
            replacedBy = "return ItemStack.EMPTY;", fails = "decrement must return the rocket's chip", on = "2026-11-27")
    @RedWitness(member = "TileGuidanceComputerAccessHatch#removeStackFromSlot", at = "return guidanceComputer.removeStackFromSlot(index);",
            replacedBy = "return ItemStack.EMPTY;", fails = "remove must return the rocket's chip", on = "2026-11-27")
    @RedWitness(member = "TileInventoryHatch#clear", at = "inventory.clear();",
            replacedBy = "for (int slot = 0; slot < inventory.getSizeInventory(); slot++) inventory.setInventorySlotContents(slot, ItemStack.EMPTY);",
            fails = "known defect: the shared inventory clear currently retains its chip", on = "2026-11-27")
    @RedWitness(member = "TileGuidanceComputerAccessHatch#isItemValidForSlot", at = "return false;", replacedBy = "return true;",
            fails = "an unlinked hatch must reject slot admission", on = "2026-11-27")
    @RedWitness(member = "TileGuidanceComputerAccessHatch#isItemValidForSlot", at = "return guidanceComputer.isItemValidForSlot(index, stack);",
            replacedBy = "return true;", fails = "the hatch must forward the rocket's admission rule", on = "2026-11-27")
    @RedWitness(member = "TileGuidanceComputerAccessHatch#decrStackSize", at = "return ItemStack.EMPTY;",
            replacedBy = "return new ItemStack(net.minecraft.init.Items.STICK);",
            fails = "an unlinked hatch must not return a decremented chip", on = "2026-11-27")
    @RedWitness(member = "TileGuidanceComputerAccessHatch#removeStackFromSlot", at = "return ItemStack.EMPTY;",
            replacedBy = "return new ItemStack(net.minecraft.init.Items.STICK);",
            fails = "an unlinked hatch must not return a removed chip", on = "2026-11-27")
    @RedWitness(member = "TileGuidanceComputerAccessHatch#decrStackSize", at = "return guidanceComputer.decrStackSize(index, count);",
            replacedBy = "return guidanceComputer.getStackInSlot(index).copy();",
            fails = "decrement must remove the chip from the rocket", on = "2026-11-27")
    @RedWitness(member = "TileGuidanceComputerAccessHatch#removeStackFromSlot", at = "return guidanceComputer.removeStackFromSlot(index);",
            replacedBy = "return guidanceComputer.getStackInSlot(index).copy();",
            fails = "remove must empty the rocket's chip slot", on = "2026-11-27")
    @Test
    public void everySlotOperationUsesTheLinkedComputerAndAnUnlinkedHatchStoresNothing() throws Exception {
        FixtureSite site = site();
        supplyLinkerUser(site);
        int rocket = rockets.assembleAt(site, command -> act(command).raw(), "simple", 2, 10,
                "the guidance computer whose slot the hatch proxies");
        String at = site.dim + " " + (site.x + 12) + " " + (site.y + 1) + " " + site.z;
        arrange("stellurgytest place " + at + " stellurgy:loader 6").requireOk();
        arrange("stellurgytest infra guidance-settings " + at + " 0").requireOk();
        arrange("stellurgytest infra guidance-rocket-chip " + rocket + " stellurgy:planetIdChip").requireOk();
        Reply unlinked = info(at, rocket, "stellurgy:planetIdChip");
        requireArranged("the independent computer must contain its staged chip", !unlinked.bool("rocketEmpty"));
        assertTrue("an unlinked hatch must expose an empty slot", unlinked.bool("proxyEmpty"));
        assertFalse("an unlinked hatch must reject slot admission", unlinked.bool("valid"));
        act("stellurgytest infra guidance-write " + at + " stellurgy:spaceStationChip").requireOk();
        assertEquals("an unlinked write must not change the rocket", "stellurgy:planetidchip",
                info(at, rocket, "stellurgy:planetIdChip").text("rocketItem"));
        assertTrue("an unlinked hatch must not return a decremented chip",
                act("stellurgytest infra guidance-take " + at + " decrement").bool("empty"));
        assertTrue("an unlinked hatch must not return a removed chip",
                act("stellurgytest infra guidance-take " + at + " remove").bool("empty"));
        act("stellurgytest infra guidance-take " + at + " clear").requireOk();
        assertEquals("an unlinked clear must leave the independent rocket alone", "stellurgy:planetidchip",
                info(at, rocket, "stellurgy:planetIdChip").text("rocketItem"));
        arrange("stellurgytest infra link " + at + " " + rocket).requireOk();
        assertEquals("the hatch must read the rocket's actual chip", "stellurgy:planetidchip",
                info(at, rocket, "stellurgy:planetIdChip").text("proxyItem"));
        for (String item : new String[]{"stellurgy:planetIdChip", "minecraft:stone"}) {
            Reply admission = info(at, rocket, item);
            assertEquals("the hatch must forward the rocket's admission rule", admission.bool("rocketValid"), admission.bool("valid"));
        }
        act("stellurgytest infra guidance-write " + at + " stellurgy:spaceStationChip").requireOk();
        assertEquals("a hatch write must reach the rocket's computer", "stellurgy:spacestationchip",
                info(at, rocket, "stellurgy:spaceStationChip").text("rocketItem"));
        assertEquals("decrement must return the rocket's chip", "stellurgy:spacestationchip",
                act("stellurgytest infra guidance-take " + at + " decrement").text("item"));
        assertTrue("decrement must remove the chip from the rocket", info(at, rocket, "minecraft:stone").bool("rocketEmpty"));
        arrange("stellurgytest infra guidance-rocket-chip " + rocket + " stellurgy:planetIdChip").requireOk();
        assertEquals("remove must return the rocket's chip", "stellurgy:planetidchip",
                act("stellurgytest infra guidance-take " + at + " remove").text("item"));
        assertTrue("remove must empty the rocket's chip slot", info(at, rocket, "minecraft:stone").bool("rocketEmpty"));
        arrange("stellurgytest infra guidance-rocket-chip " + rocket + " stellurgy:planetIdChip").requireOk();
        act("stellurgytest infra guidance-take " + at + " clear").requireOk();
        assertFalse("known defect: the shared inventory clear currently retains its chip", info(at, rocket, "minecraft:stone").bool("rocketEmpty"));
        act("stellurgytest infra guidance-start-link " + at).requireOk();
        assertTrue("an unlinked hatch must expose an empty slot", info(at, rocket, "minecraft:stone").bool("proxyEmpty"));
    }

    @Pins("INV-INFRA-18")
    @RedWitness(member = "TileGuidanceComputerAccessHatch#linkRocket", at = "buttonState[buttonSatellite]",
            replacedBy = "Boolean.TRUE", fails = "only the enabled chip type may be ejected", on = "2026-11-27")
    @RedWitness(member = "TileGuidanceComputerAccessHatch#linkRocket", at = "buttonState[buttonPlanet]",
            replacedBy = "Boolean.TRUE", fails = "only the enabled chip type may be ejected", on = "2026-11-27")
    @RedWitness(member = "TileGuidanceComputerAccessHatch#linkRocket", at = "buttonState[buttonStation]",
            replacedBy = "Boolean.TRUE", fails = "only the enabled chip type may be ejected", on = "2026-11-27")
    @RedWitness(member = "TileGuidanceComputerAccessHatch#linkRocket", at = "buttonState[buttonAutoEject]",
            replacedBy = "Boolean.TRUE", fails = "only the enabled chip type may be ejected", on = "2026-11-27")
    @RedWitness(member = "TileGuidanceComputerAccessHatch#linkRocket", at = "ejectChipFrom(guidanceComputer);", replacedBy = "",
            fails = "only the enabled chip type may be ejected", on = "2026-11-27")
    @RedWitness(together = {
            @RedWitness.Site(member = "EntityRocketBase#linkInfrastructure", at = "!connectedInfrastructure.contains(tile) &&", replacedBy = ""),
            @RedWitness.Site(member = "TileGuidanceComputerAccessHatch#linkRocket", at = "!chipEjected &&", replacedBy = "")},
            fails = "repeating a link must not eject a second chip", on = "2026-11-27")
    @RedWitness(member = "TileGuidanceComputerAccessHatch#unlinkRocket", at = "chipEjected = false;", replacedBy = "",
            fails = "a new link after disconnect must allow its own ejection", on = "2026-11-27")
    @RedWitness(member = "TileGuidanceComputerAccessHatch#ejectChipFrom",
            at = "ZUtils.mergeInventory(guidanceComputer.getStackInSlot(0), (IInventory) tile);", replacedBy = "",
            fails = "an ejected chip must reach the adjacent inventory", on = "2026-11-27")
    @RedWitness(member = "TileGuidanceComputerAccessHatch#ejectChipFrom",
            at = "guidanceComputer.removeStackFromSlot(0);", replacedBy = "",
            fails = "only the enabled chip type may be ejected", on = "2026-11-27")
    @Test
    public void chipTypeSwitchesAndTheLinkLifetimeLimitAutomaticEjection() throws Exception {
        FixtureSite site = site();
        supplyLinkerUser(site);
        int rocket = rockets.assembleAt(site, command -> act(command).raw(), "simple", 2, 10,
                "the landed rocket whose chip may be automatically ejected");
        String[] chips = {"stellurgy:satelliteIdChip", "stellurgy:planetIdChip", "stellurgy:spaceStationChip"};
        for (int region = 0; region < 8; region++) {
            int x = plot().x(region * 4);
            int y = site.y + 1;
            int z = plot().z(12);
            String at = site.dim + " " + x + " " + y + " " + z;
            String chest = site.dim + " " + (x + 1) + " " + y + " " + z;
            String chip = region < 6 ? chips[region / 2] : region == 6 ? chips[1] : "stellurgy:asteroidChip";
            int bit = region < 6 ? 1 << (region / 2 + 1) : 4;
            boolean eject = region < 6 && region % 2 == 0;
            int mask = region < 6 ? 1 | (eject ? bit : 14 & ~bit) : region == 6 ? 4 : 15;
            arrange("stellurgytest place " + at + " stellurgy:loader 6").requireOk();
            arrange("stellurgytest place " + chest + " minecraft:chest").requireOk();
            arrange("stellurgytest infra guidance-settings " + at + " " + mask).requireOk();
            arrange("stellurgytest infra guidance-rocket-chip " + rocket + " " + chip).requireOk();
            arrange("stellurgytest infra link " + at + " " + rocket).requireOk();
            Reply after = info(at, rocket, chip);
            assertEquals("only the enabled chip type may be ejected: region " + region, eject, after.bool("rocketEmpty"));
            assertEquals("an ejected chip must reach the adjacent inventory", eject ? 1 : 0, itemCount(chest));
            if (eject) {
                arrange("stellurgytest infra guidance-rocket-chip " + rocket + " " + chip).requireOk();
                arrange("stellurgytest infra link " + at + " " + rocket).requireOk();
                assertFalse("repeating a link must not eject a second chip", info(at, rocket, chip).bool("rocketEmpty"));
                assertEquals("repeating a link must not add another chip to the inventory", 1, itemCount(chest));
                act("stellurgytest infra guidance-start-link " + at).requireOk();
                arrange("stellurgytest infra link " + at + " " + rocket).requireOk();
                assertTrue("a new link after disconnect must allow its own ejection", info(at, rocket, chip).bool("rocketEmpty"));
                assertEquals("the new link's ejected chip must reach the inventory", 2, itemCount(chest));
            }
            act("stellurgytest infra guidance-start-link " + at).requireOk();
        }
    }

    private void supplyLinkerUser(FixtureSite site) throws Exception {
        act("stellurgytest player ensure-fake " + site.dim + " " + site.x + " " + (site.y + 1) + " " + site.z).requireOk();
        ownsLinkerUser = true;
    }

    private Reply info(String at, int rocket, String item) throws Exception {
        return read("stellurgytest infra guidance-info " + at + " " + rocket + " " + item);
    }

    private int itemCount(String at) throws Exception {
        int count = 0;
        for (String slot : read("stellurgytest hatch read " + at).objectArray("slots")) {
            count += Reply.of(slot).integer("count");
        }
        return count;
    }
}
