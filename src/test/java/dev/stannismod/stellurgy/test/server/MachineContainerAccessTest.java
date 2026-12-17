package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.After;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * INV-LVP-37 and INV-HLP-02: a screen belongs to a live nearby tile or to the rocket holding that tile.
 * The decisions read world and storage identity, so they need the server. Modular screens are built
 * through the GUI handler and chests through their production container. This does not see the opening
 * click, rocket button packets, client rendering or the
 * player tick's eventual close. No pure arithmetic is decided by these checks.
 */
public class MachineContainerAccessTest extends AbstractSharedServerTest {

    private Integer rocketId;

    @After
    public void discardRocket() throws Exception {
        if (rocketId != null) {
            arrange("stellurgytest rocket remove " + rocketId).requireOk();
        }
    }

    @Pins("INV-LVP-37")
    @RedWitness(together = {
            @RedWitness.Site(member = "PacketSenderCheck#withinContainerReach",
                    at = "pos.getZ() + 0.5D) <= CONTAINER_REACH_SQ", replacedBy = "pos.getZ() + 0.5D) >= 0"),
            @RedWitness.Site(member = "MachineReach#reaches(EntityPlayer,TileEntity)",
                    at = "tile.getPos().getZ() + 0.5D) <= REACH_SQ", replacedBy = "tile.getPos().getZ() + 0.5D) >= 0")},
            fails = "INV-LVP-37: walking past machine reach refuses its screen", on = "2026-12-17")
    @Test
    public void aWorldMachineNeedsReachAndItsOriginalTile() throws Exception {
        FixtureSite s = site();
        s.requireClear(command -> arrange(command).raw(), 1, 2, "the machine and its copied rocket tile");
        String address = s.dim + " " + s.x + " " + s.y + " " + s.z;
        arrange("stellurgytest place " + address + " libvulpes:coalGenerator").requireOk();
        move(s, 2);
        arrange("stellurgytest client screen 0 " + address).requireOk();
        assertTrue("INV-LVP-37: a nearby live machine is usable", check());
        move(s, 20);
        assertFalse("INV-LVP-37: walking past machine reach refuses its screen", check());
        move(s, 2);
        assertTrue("INV-LVP-37: reach is evaluated at the player's current position", check());
        arrange("stellurgytest place " + address + " minecraft:air").requireOk();
        arrange("stellurgytest place " + address + " libvulpes:coalGenerator").requireOk();
        assertFalse("INV-LVP-37: a replacement machine is not the screen's original inventory", check());
    }

    @Pins({"INV-LVP-37", "INV-HLP-02"})
    @RedWitness(member = "EntityRocket#canPlayerUseStorageTile",
            at = "&& (isPassenger(player) || withinContainerRange(player));", replacedBy = ";",
            fails = "INV-HLP-02", on = "2026-11-04")
    @Test
    public void aRocketTileUsesTheRocketRangeInsteadOfItsLocalAddress() throws Exception {
        FixtureSite s = site();
        s.requireClear(command -> arrange(command).raw(), 1, 2, "the machine and its copied rocket tile");
        String address = s.dim + " " + s.x + " " + s.y + " " + s.z;
        arrange("stellurgytest place " + address + " libvulpes:coalGenerator").requireOk();
        move(s, 2);
        rocketId = arrange("stellurgytest client rocket-tile-screen " + address).requireOk().integer("rocket");
        assertTrue("INV-HLP-02: a tile at a rocket's local origin is usable near that rocket", check());
        move(s, 20);
        assertTrue("INV-HLP-02: the existing rocket range is preserved beyond world-machine reach", check());
        move(s, 80);
        assertFalse("INV-HLP-02: leaving the rocket's range refuses its storage screen", check());
    }

    @Pins("INV-HLP-02")
    @RedWitness(member = "RocketInventoryHelper#shouldAllowContainerInteract",
            at = "return container.canInteractWith(player);", replacedBy = "return true;",
            fails = "INV-HLP-02", on = "2026-11-04")
    @Test
    public void aRocketScreenGrantsNothingToTheNextWorldMachine() throws Exception {
        FixtureSite s = site();
        s.requireClear(command -> arrange(command).raw(), 1, 2, "the machine and its copied rocket tile");
        String address = s.dim + " " + s.x + " " + s.y + " " + s.z;
        arrange("stellurgytest place " + address + " libvulpes:coalGenerator").requireOk();
        move(s, 2);
        rocketId = arrange("stellurgytest client rocket-tile-screen " + address).requireOk().integer("rocket");
        assertTrue("INV-HLP-02: the rocket storage screen starts usable", check());
        arrange("stellurgytest client screen 0 " + address).requireOk();
        assertTrue("INV-HLP-02: the next ordinary machine is usable while nearby", check());
        move(s, 20);
        assertFalse("INV-HLP-02: a prior rocket screen grants no access to another machine", check());
    }

    private void move(FixtureSite s, int offset) throws Exception {
        act("stellurgytest player ensure-fake " + s.dim + " " + (s.x + offset)
                + " " + (s.y + 0.5D) + " " + (s.z + 0.5D)).requireOk();
    }

    @Pins("INV-HLP-02")
    @RedWitness(member = "RocketInventoryHelper#shouldAllowContainerInteract",
            at = "&& (!(container instanceof ContainerModular) || container.canInteractWith(player));",
            replacedBy = "&& container.canInteractWith(player);",
            fails = "INV-HLP-02", on = "2026-11-04")
    @Test
    public void aVanillaChestInRocketStorageMeasuresItsOwner() throws Exception {
        FixtureSite s = site();
        s.requireClear(command -> arrange(command).raw(), 1, 2, "the chest copied into a rocket");
        String address = s.dim + " " + s.x + " " + s.y + " " + s.z;
        arrange("stellurgytest place " + address + " minecraft:chest").requireOk();
        move(s, 2);
        rocketId = arrange("stellurgytest client rocket-tile-screen " + address).requireOk().integer("rocket");
        assertTrue("INV-HLP-02: a vanilla chest uses its rocket, not local block zero", check());
        move(s, 20);
        assertTrue("INV-HLP-02: a stored chest retains the existing rocket-screen reach", check());
        move(s, 80);
        assertFalse("INV-HLP-02: a stored chest is unavailable beyond its owner", check());
    }

    private boolean check() throws Exception {
        Reply reply = act("stellurgytest client check-screen");
        reply.requireOk();
        return reply.bool("allowed");
    }
}
