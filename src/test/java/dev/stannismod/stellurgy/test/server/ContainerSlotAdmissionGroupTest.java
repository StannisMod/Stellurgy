package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.libvulpes.inventory.GuiHandler;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;

/**
 * What a slot of a machine's screen lets in when a player clicks a stack into it — the slot classes
 * and the inventories behind them that decide admission ({@code isItemValid},
 * {@code isItemValidForSlot}) and how many of a stack a slot takes ({@code getItemStackLimit},
 * {@code getSlotStackLimit}).
 *
 * <p>NEW-GROUP: no server group holds the screen's half of an inventory. The machine groups put
 * stacks into tiles through probes that write the inventory directly, which never asks a slot
 * anything; {@code ClientPacketSenderServerGroupTest} opens screens only to see which packets the
 * server believes. Here every stack enters through the open container's own {@code slotClick}, the
 * method the click packet's handler calls, so the slot's decision is the one a player's click meets.</p>
 *
 * <p><b>How a click is made here, and what that cannot see.</b> {@code stellurgytest client screen}
 * builds the server half of the machine's GUI through the mod's GUI handler as the headless test
 * player's open container; {@code client cursor} puts a stack on his cursor (ARRANGE: what a click
 * carries); {@code client click} hands one click to {@code Container#slotClick} as
 * {@code NetHandlerPlayServer#processClickWindow} does; {@code client slots} reads his cursor and every
 * slot's stack through the slots, in one reply. Not exercised: the click packet's framing and its
 * window-id and transaction checks, the client's own prediction of the click, and opening the screen
 * by a click on the block.</p>
 */
public class ContainerSlotAdmissionGroupTest extends AbstractSharedServerTest {

    /** The libVulpes screen with the player's inventory below it — the id both machines here register. */
    private static final int MODULAR_SCREEN = GuiHandler.guiId.MODULAR.ordinal();

    /**
     * A satellite chassis in a satellite builder takes, in its core slot, only a primary-function
     * part, and in each of its six module slots only a power source, a battery or a data store — a
     * stack of anything else clicked onto an empty slot stays on the cursor.
     *
     * <p>The parts used are the ones the mod registers with each property (the
     * {@code SatelliteRegistry.registerSatelliteProperty} calls in the mod's init: primary function meta 0 is a satellite TYPE, power
     * source meta 0 generates power, libVulpes' battery meta 0 stores it, the data unit holds data), plus
     * stone, which carries no satellite property at all. The module slots visited are the first, the
     * last and three between; each stack is clicked onto an EMPTY slot, so "admitted" and "refused" are
     * the only two outcomes a correct game produces, and anything else is reported as what it was.</p>
     *
     * <p>Regions not visited: a slot already holding something (a click there swaps or merges, which is
     * vanilla's decision once admission is asked), and a module slot offered a primary part while the
     * core is empty.</p>
     */
    @Test
    @Pins("INV-ITM-13")
    @RedWitness(member = "ItemSatellite.SatelliteModuleInventory#isItemValidForSlot",
            at = "return SatelliteProperties.Property.MAIN.isOfType(f);", replacedBy = "return Boolean.TRUE;",
            fails = "the chassis slots admit exactly what the contract names", on = "2026-10-26")
    @RedWitness(member = "ItemSatellite.SatelliteModuleInventory#isItemValidForSlot",
            at = "if (p == null) return false;", replacedBy = "if (p == null) return Boolean.TRUE;",
            fails = "the chassis slots admit exactly what the contract names", on = "2026-10-26")
    @RedWitness(member = "ItemSatellite.SatelliteModuleInventory#isItemValidForSlot",
            at = "SatelliteProperties.Property.DATA.isOfType(f)",
            replacedBy = "SatelliteProperties.Property.MAIN.isOfType(f)",
            fails = "the chassis slots admit exactly what the contract names", on = "2026-12-17")
    public void aSatelliteChassisSlotAdmitsOnlyThePartsItsRoleNames() throws Exception {
        FixtureSite site = clearedSite(1, 2, "the satellite builder");
        act("stellurgytest player ensure-fake " + site.dim + " " + site.x + " " + (site.y + 1) + " " + site.z)
                .requireOk("the headless player beside the builder");
        arrange("stellurgytest place " + site.dim + " " + site.x + " " + site.y + " " + site.z
                + " stellurgy:satellitebuilder").requireOk("the satellite builder");
        try {
            arrange("stellurgytest client screen " + MODULAR_SCREEN + " " + site.dim + " " + site.x + " "
                    + site.y + " " + site.z).requireOk("the builder's screen open for the player");

            // The chassis goes in its own slot first: the module slots are slots OF the chassis.
            int chassisSlot = slotOf(screen(), "TileSatelliteBuilder", 11);
            arrange("stellurgytest client cursor stellurgy:satellite 1").requireOk("a chassis on the cursor");
            act("stellurgytest client click " + chassisSlot + " 0 PICKUP").requireOk("the chassis clicked in");
            Reply withChassis = screen();
            requireArranged("a chassis must stand in the builder before its slots are asked anything: "
                    + withChassis.raw(), "stellurgy:satellite".equals(
                    withChassis.element("slots", "slot", String.valueOf(chassisSlot)).text("stackItem")));

            Map<String, Outcome> expected = new LinkedHashMap<>();
            Map<String, Outcome> actual = new LinkedHashMap<>();
            // Every row is offered to an empty slot and leaves it empty again.
            offer(expected, actual, 0, "stellurgy:satellitepowersource", 0, Outcome.REFUSED);
            offer(expected, actual, 0, "minecraft:stone", 0, Outcome.REFUSED);
            offer(expected, actual, 0, "stellurgy:satelliteprimaryfunction", 0, Outcome.ADMITTED);
            offer(expected, actual, 1, "stellurgy:satellitepowersource", 0, Outcome.ADMITTED);
            offer(expected, actual, 6, "libvulpes:battery", 0, Outcome.ADMITTED);
            offer(expected, actual, 3, "stellurgy:dataunit", 0, Outcome.ADMITTED);
            offer(expected, actual, 4, "stellurgy:satelliteprimaryfunction", 0, Outcome.REFUSED);
            offer(expected, actual, 5, "minecraft:stone", 0, Outcome.REFUSED);

            assertEquals("the chassis slots admit exactly what the contract names", expected, actual);
        } finally {
            arrange("stellurgytest client cursor minecraft:air 0");
            arrange("stellurgytest client close-screen");
            arrange("stellurgytest place " + site.dim + " " + site.x + " " + site.y + " " + site.z + " minecraft:air");
        }
    }

    /**
     * A data slot takes only something that stores data, and never more than one of it — whether a
     * player clicks a stack of two onto it or shift-clicks the stack of two up from his inventory.
     *
     * <p>The machine is the satellite terminal, whose screen has one data slot. The data item is the big
     * data bus as an item, because it is a data store that stacks: the data unit itself stacks to one,
     * so a slot capping it at one would be indistinguishable from the item capping itself. A click is
     * asked of the slot's per-stack limit ({@code getItemStackLimit}), a shift-click of its slot limit
     * ({@code getSlotStackLimit}) — the two ways vanilla's container asks how many fit.</p>
     *
     * <p>Not visited: a data item that already carries data (it stacks to one by itself), and a
     * shift-click whose stack the data slot refuses.</p>
     */
    @Test
    @Pins("INV-IVC-05")
    @RedWitness(verdict = "refused", member = "SlotData#isItemValid",
            at = "stack.getItem() instanceof IDataItem", replacedBy = "Boolean.TRUE",
            fails = "a data slot leaves a stack of stone on the cursor", on = "2026-10-26")
    @RedWitness(verdict = "clicked", member = "SlotData#getItemStackLimit", at = "return 1;",
            replacedBy = "return 64;",
            fails = "a stack of two data buses clicked onto the data slot puts exactly one in it", on = "2026-10-26")
    @RedWitness(verdict = "shift-clicked", member = "SlotData#getSlotStackLimit", at = "return 1;",
            replacedBy = "return 64;",
            fails = "a stack of two data buses shift-clicked up from the inventory puts exactly one in the data slot",
            on = "2026-10-26")
    public void aDataSlotTakesOnlyADataStoreAndOnlyOneOfIt() throws Exception {
        FixtureSite site = clearedSite(1, 2, "the satellite terminal");
        act("stellurgytest player ensure-fake " + site.dim + " " + site.x + " " + (site.y + 1) + " " + site.z)
                .requireOk("the headless player beside the terminal");
        arrange("stellurgytest place " + site.dim + " " + site.x + " " + site.y + " " + site.z
                + " stellurgy:satellitecontrolcenter").requireOk("the satellite terminal");
        try {
            arrange("stellurgytest client screen " + MODULAR_SCREEN + " " + site.dim + " " + site.x + " "
                    + site.y + " " + site.z).requireOk("the terminal's screen open for the player");
            int dataSlot = slotOf(screen(), "TileSatelliteTerminal", 1);

            // refused: a stack of two stone stays whole on the cursor.
            arrange("stellurgytest client cursor minecraft:stone 2").requireOk("stone on the cursor");
            act("stellurgytest client click " + dataSlot + " 0 PICKUP").requireOk("the click on the data slot");
            Reply afterStone = screen();
            Reply stoneSlot = afterStone.element("slots", "slot", String.valueOf(dataSlot));
            assertEquals("a data slot leaves a stack of stone on the cursor: " + afterStone.raw(),
                    "|0|minecraft:stone|2",
                    stoneSlot.text("stackItem") + "|" + stoneSlot.integer("stackCount") + "|"
                            + afterStone.text("cursorItem") + "|" + afterStone.integer("cursorCount"));

            // clicked: two data buses onto the empty slot; one goes in, one stays on the cursor.
            arrange("stellurgytest client cursor stellurgy:databusbig 2").requireOk("two data buses on the cursor");
            act("stellurgytest client click " + dataSlot + " 0 PICKUP").requireOk("the click on the data slot");
            Reply afterClick = screen();
            Reply clickedSlot = afterClick.element("slots", "slot", String.valueOf(dataSlot));
            assertEquals("a stack of two data buses clicked onto the data slot puts exactly one in it: "
                            + afterClick.raw(),
                    "stellurgy:databusbig|1|stellurgy:databusbig|1",
                    clickedSlot.text("stackItem") + "|" + clickedSlot.integer("stackCount") + "|"
                            + afterClick.text("cursorItem") + "|" + afterClick.integer("cursorCount"));

            // Empty the data slot again: an empty cursor picks it up, and the cursor is then cleared.
            arrange("stellurgytest client cursor minecraft:air 0");
            act("stellurgytest client click " + dataSlot + " 0 PICKUP").requireOk("taking the data bus back");
            arrange("stellurgytest client cursor minecraft:air 0");

            // shift-clicked: two data buses laid in an empty inventory slot, then shift-clicked up.
            int pocket = slotOf(screen(), "InventoryPlayer", 9);
            Reply before = screen();
            requireArranged("the data slot and the inventory slot must both be empty before the shift-click: "
                            + before.raw(),
                    before.element("slots", "slot", String.valueOf(dataSlot)).integer("stackCount") == 0
                            && before.element("slots", "slot", String.valueOf(pocket)).integer("stackCount") == 0);
            arrange("stellurgytest client cursor stellurgy:databusbig 2").requireOk("two data buses on the cursor");
            act("stellurgytest client click " + pocket + " 0 PICKUP").requireOk("laying them in the inventory");
            Reply laid = screen();
            requireArranged("the inventory slot must hold the two data buses before they are shift-clicked: "
                    + laid.raw(), laid.element("slots", "slot", String.valueOf(pocket)).integer("stackCount") == 2);
            act("stellurgytest client click " + pocket + " 0 QUICK_MOVE").requireOk("the shift-click");
            Reply afterShift = screen();
            Reply shiftedSlot = afterShift.element("slots", "slot", String.valueOf(dataSlot));
            assertEquals("a stack of two data buses shift-clicked up from the inventory puts exactly one in"
                            + " the data slot: " + afterShift.raw(),
                    "stellurgy:databusbig|1",
                    shiftedSlot.text("stackItem") + "|" + shiftedSlot.integer("stackCount"));
        } finally {
            arrange("stellurgytest client cursor minecraft:air 0");
            arrange("stellurgytest client close-screen");
            arrange("stellurgytest place " + site.dim + " " + site.x + " " + site.y + " " + site.z + " minecraft:air");
        }
    }

    /** What a click of a stack onto an empty slot came to. */
    private enum Outcome { ADMITTED, REFUSED, OTHER }

    /** One row of an admission table: offer a single item to the builder's slot and record the outcome. */
    private void offer(Map<String, Outcome> expected, Map<String, Outcome> actual, int index, String item,
                       int meta, Outcome contract) throws Exception {
        String row = "slot " + index + " offered " + item + "#" + meta;
        expected.put(row, contract);
        actual.put(row, clickOnto("TileSatelliteBuilder", index, item, meta));
    }

    /**
     * Put one of {@code item} on the cursor, click it onto the empty slot that is {@code index} of the
     * {@code inventory}, and read what the click did, from one reading of the screen. A slot that was
     * not empty before is an arrangement failure: the click would then be a swap.
     */
    private Outcome clickOnto(String inventory, int index, String item, int meta) throws Exception {
        Reply before = screen();
        int slot = slotOf(before, inventory, index);
        requireArranged(inventory + " slot " + index + " must be empty before it is offered " + item + ": "
                + before.raw(), before.element("slots", "slot", String.valueOf(slot)).integer("stackCount") == 0);
        arrange("stellurgytest client cursor " + item + " 1 " + meta).requireOk("one " + item + " on the cursor");
        act("stellurgytest client click " + slot + " 0 PICKUP").requireOk("the click on " + inventory + " slot " + index);
        Reply after = screen();
        Reply target = after.element("slots", "slot", String.valueOf(slot));
        boolean inSlot = item.equals(target.text("stackItem")) && target.integer("stackCount") == 1;
        boolean onCursor = item.equals(after.text("cursorItem")) && after.integer("cursorCount") == 1;
        Outcome outcome = inSlot && after.integer("cursorCount") == 0 ? Outcome.ADMITTED
                : onCursor && target.integer("stackCount") == 0 ? Outcome.REFUSED
                : Outcome.OTHER;
        // Every row starts from an empty slot and an empty cursor, whatever this one did: an empty cursor's
        // click takes back whatever went in (and does nothing on an empty slot), then the cursor is emptied.
        arrange("stellurgytest client cursor minecraft:air 0");
        act("stellurgytest client click " + slot + " 0 PICKUP").requireOk("taking back what went in");
        arrange("stellurgytest client cursor minecraft:air 0");
        return outcome;
    }

    /** The headless player's open screen: his cursor and every slot. */
    private Reply screen() throws Exception {
        return read("stellurgytest client slots").requireOk("the open screen");
    }

    /** The container slot number of {@code index} in the inventory whose class is {@code inventory}. */
    private static int slotOf(Reply screen, String inventory, int index) {
        return screen.elementWhereAll("slots", "inventory", inventory, "index", String.valueOf(index))
                .integer("slot");
    }


    /**
     * INV-ITM-13: a comparator range module is admitted in chassis module slots 1-6 and refused in core slot 0,
     * while core and module slots still admit their existing roles and refuse non-module stacks.
     *
     * <p>What this does NOT see: click packet framing, window-id and transaction-id checks and client-side
     * prediction, because admission is exercised through Container#slotClick via the harness's slot-click verb
     * on the headless player's open builder (class contract {@code How a click is made here}).</p>
     */
    @Pins("INV-ITM-13")
    @RedWitness(member = "ItemSatellite.SatelliteModuleInventory#isItemValidForSlot",
                note = "In ItemSatellite.SatelliteModuleInventory.isItemValidForSlot, drop RANGE property admission on module slots by replacing SatelliteProperties.Property.RANGE.isOfType(f) with (Boolean.FALSE).",
                fails = "range module fits slots 1-6 and not slot 0",
                on = "2026-12-25")
    @Test
    public void aRangeModuleFitsChassisModuleSlotsAndNotTheCoreSlot() throws Exception {
        String failsRangeSlot = "range module fits slots 1-6 and not slot 0";
        FixtureSite site = clearedSite(1, 2, "the range module admission builder");
        act("stellurgytest player ensure-fake " + site.dim + " " + site.x + " " + (site.y + 1) + " " + site.z)
                .requireOk("the headless player beside the builder");
        arrange("stellurgytest place " + site.dim + " " + site.x + " " + site.y + " " + site.z
                + " stellurgy:satellitebuilder").requireOk("the satellite builder");
        try {
            arrange("stellurgytest client screen " + MODULAR_SCREEN + " " + site.dim + " " + site.x + " "
                    + site.y + " " + site.z).requireOk("the builder's screen open for the player");
            int chassisSlot = slotOf(screen(), "TileSatelliteBuilder", 11);
            arrange("stellurgytest client cursor stellurgy:satellite 1").requireOk("a chassis on the cursor");
            act("stellurgytest client click " + chassisSlot + " 0 PICKUP").requireOk("the chassis clicked in");
            Reply withChassis = screen();
            requireArranged("a chassis must stand in the builder before its slots are offered parts: "
                    + withChassis.raw(), "stellurgy:satellite".equals(
                    withChassis.element("slots", "slot", String.valueOf(chassisSlot)).text("stackItem")));

            java.util.Map<String, Outcome> expected = new java.util.LinkedHashMap<>();
            java.util.Map<String, Outcome> actual = new java.util.LinkedHashMap<>();
            offer(expected, actual, 0, "stellurgy:comparatorrange", 0, Outcome.REFUSED);
            offer(expected, actual, 1, "stellurgy:comparatorrange", 0, Outcome.ADMITTED);
            offer(expected, actual, 2, "stellurgy:comparatorrange", 0, Outcome.ADMITTED);
            offer(expected, actual, 3, "stellurgy:comparatorrange", 0, Outcome.ADMITTED);
            offer(expected, actual, 4, "stellurgy:comparatorrange", 0, Outcome.ADMITTED);
            offer(expected, actual, 5, "stellurgy:comparatorrange", 0, Outcome.ADMITTED);
            offer(expected, actual, 6, "stellurgy:comparatorrange", 0, Outcome.ADMITTED);
            offer(expected, actual, 0, "stellurgy:satelliteprimaryfunction", 0, Outcome.ADMITTED);
            offer(expected, actual, 1, "minecraft:stone", 0, Outcome.REFUSED);
            offer(expected, actual, 1, "stellurgy:satellitepowersource", 0, Outcome.ADMITTED);

            assertEquals(failsRangeSlot, expected, actual);
        } finally {
            arrange("stellurgytest client cursor minecraft:air 0");
            arrange("stellurgytest client close-screen");
            arrange("stellurgytest place " + site.dim + " " + site.x + " " + site.y + " " + site.z + " minecraft:air");
        }
    }
}
