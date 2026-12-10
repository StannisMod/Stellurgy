package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertTrue;

/**
 * NEW-GROUP: orbital registry write admission across its station and satellite tabs.
 * Raw packet entries operate on real scanned targets and inventories. Terminal recognition and
 * builder assembly are different mechanics and have no registry selection or write transaction.
 */
public class OrbitalRegistryWriteGroupTest extends AbstractSharedServerTest {
    private static final class WriteCase {
        final String name, target, input, output, selection;
        final int inputCount, outputCount;
        final boolean allowed;
        WriteCase(String name, String target, String input, int inputCount, String output, int outputCount,
                  String selection, boolean allowed) {
            this.name = name; this.target = target; this.input = input; this.inputCount = inputCount;
            this.output = output; this.outputCount = outputCount; this.selection = selection; this.allowed = allowed;
        }
    }

    @Pins("INV-STN-27")
    @RedWitness(member = "TileOrbitalRegistry#writeChipForCurrentTab", at = "if (!checkWrite().ok) return;", replacedBy = "",
            fails = "a rejected registry write must leave both slots intact and return normally", on = "2026-12-07")
    @RedWitness(member = "TileOrbitalRegistry#checkWrite", at = "if (!out.isEmpty())", replacedBy = "if (Boolean.FALSE)",
            fails = "a rejected registry write must leave both slots intact and return normally: satellite-output", on = "2026-12-07")
    @RedWitness(member = "TileOrbitalRegistry#checkWrite", at = "in.getCount() != 1", replacedBy = "in.getCount() < 1",
            fails = "a rejected registry write must leave both slots intact and return normally: satellite-many", on = "2026-12-07")
    @RedWitness(member = "TileOrbitalRegistry#checkWrite", at = "if (sat == null)", replacedBy = "if (Boolean.FALSE)",
            fails = "a rejected registry write must leave both slots intact and return normally: satellite-no-selection", on = "2026-12-07")
    @RedWitness(member = "TileOrbitalRegistry#checkWrite", at = "if (!(sat instanceof dev.stannismod.stellurgy.satellite.SatelliteOreMapping))", replacedBy = "if (Boolean.FALSE)",
            fails = "a rejected registry write must leave both slots intact and return normally: scanner-wrong-target", on = "2026-12-07")
    @RedWitness(member = "TileOrbitalRegistry#checkWrite", at = "if (!isIdChip || !sat.isAcceptableControllerItemStack(in))", replacedBy = "if (Boolean.FALSE)",
            fails = "a rejected registry write must leave both slots intact and return normally: satellite-wrong-item", on = "2026-12-07")
    @RedWitness(member = "TileOrbitalRegistry#checkWrite", at = "if (!isIdChip || !sat.isAcceptableControllerItemStack(in))", replacedBy = "if (!isIdChip)",
            fails = "a rejected registry write must leave both slots intact and return normally: id-wrong-controller", on = "2026-12-07")
    @RedWitness(member = "TileOrbitalRegistry#checkWrite", at = "if (!(in.getItem() instanceof ItemStationChip))", replacedBy = "if (Boolean.FALSE)",
            fails = "a rejected registry write must leave both slots intact and return normally: station-wrong-item", on = "2026-12-07")
    @RedWitness(member = "TileOrbitalRegistry#checkWrite", at = "if (currentStation == null)", replacedBy = "if (Boolean.FALSE)",
            fails = "a rejected registry write must leave both slots intact and return normally: station-no-selection", on = "2026-12-07")
    @RedWitness(member = "TileOrbitalRegistry#checkWrite", at = "if (currentStation.getOrbitingPlanetId() == dev.stannismod.stellurgy.api.Constants.INVALID_PLANET)", replacedBy = "if (Boolean.FALSE)",
            fails = "a rejected registry write must leave both slots intact and return normally: station-pending", on = "2026-12-07")
    @RedWitness(member = "TileOrbitalRegistry#writeSatelliteChipFromSelection", at = "decrStackSize(SLOT_CHIP_IN, 1)", replacedBy = "getStackInSlot(SLOT_CHIP_IN).copy()",
            fails = "an allowed registry write must consume one chip and program its selected target: satellite-ready", on = "2026-12-07")
    @RedWitness(member = "TileOrbitalRegistry#writeSatelliteChipFromSelection", at = "setInventorySlotContents(SLOT_CHIP_OUT, programmed);", replacedBy = "",
            fails = "an allowed registry write must consume one chip and program its selected target: satellite-ready", on = "2026-12-07")
    @RedWitness(member = "TileOrbitalRegistry#writeSatelliteChipFromSelection", at = "scanner.setSatelliteID(source, selectedSatId);", replacedBy = "scanner.setSatelliteID(source, selectedSatId + 1);",
            fails = "an allowed registry write must consume one chip and program its selected target: scanner-ready", on = "2026-12-07")
    @RedWitness(member = "TileOrbitalRegistry#writeStationChipFromSelection", at = "decrStackSize(SLOT_CHIP_IN, 1)", replacedBy = "getStackInSlot(SLOT_CHIP_IN).copy()",
            fails = "an allowed registry write must consume one chip and program its selected target: station-ready", on = "2026-12-07")
    @RedWitness(member = "TileOrbitalRegistry#writeStationChipFromSelection", at = "chipItem.setUUID(sourceChip, selectedStationId);", replacedBy = "chipItem.setUUID(sourceChip, selectedStationId + 1);",
            fails = "an allowed registry write must consume one chip and program its selected target: station-ready", on = "2026-12-07")
    @Test
    public void eachRegistryWriteRequiresOneCompatibleChipAnEmptyOutputAndAValidTarget() throws Exception {
        WriteCase[] cases = {
            new WriteCase("satellite-ready", "optical", "stellurgy:satelliteidchip", 1, "minecraft:air", 0, "selected", true),
            new WriteCase("scanner-ready", "oreScanner", "stellurgy:orescanner", 1, "minecraft:air", 0, "selected", true),
            new WriteCase("station-ready", "station", "stellurgy:spacestationchip", 1, "minecraft:air", 0, "selected", true),
            new WriteCase("satellite-output", "optical", "stellurgy:satelliteidchip", 1, "minecraft:stone", 1, "selected", false),
            new WriteCase("satellite-empty", "optical", "minecraft:air", 0, "minecraft:air", 0, "selected", false),
            new WriteCase("satellite-many", "optical", "stellurgy:satelliteidchip", 2, "minecraft:air", 0, "selected", false),
            new WriteCase("satellite-wrong-item", "optical", "minecraft:stone", 1, "minecraft:air", 0, "selected", false),
            new WriteCase("scanner-wrong-target", "optical", "stellurgy:orescanner", 1, "minecraft:air", 0, "selected", false),
            new WriteCase("id-wrong-controller", "oreScanner", "stellurgy:satelliteidchip", 1, "minecraft:air", 0, "selected", false),
            new WriteCase("satellite-no-selection", "optical", "stellurgy:satelliteidchip", 1, "minecraft:air", 0, "none", false),
            new WriteCase("satellite-removed", "optical", "stellurgy:satelliteidchip", 1, "minecraft:air", 0, "removed", false),
            new WriteCase("station-output", "station", "stellurgy:spacestationchip", 1, "minecraft:stone", 1, "selected", false),
            new WriteCase("station-empty", "station", "minecraft:air", 0, "minecraft:air", 0, "selected", false),
            new WriteCase("station-many", "station", "stellurgy:spacestationchip", 2, "minecraft:air", 0, "selected", false),
            new WriteCase("station-wrong-item", "station", "stellurgy:satelliteidchip", 1, "minecraft:air", 0, "selected", false),
            new WriteCase("station-no-selection", "station", "stellurgy:spacestationchip", 1, "minecraft:air", 0, "none", false),
            new WriteCase("station-pending", "pending", "stellurgy:spacestationchip", 1, "minecraft:air", 0, "selected", false),
            new WriteCase("station-removed", "station", "stellurgy:spacestationchip", 1, "minecraft:air", 0, "removed", false)
        };
        FixtureSite site = site();
        for (int n = 0; n < cases.length; n++) {
            WriteCase row = cases[n];
            String where = site.dim + " " + (site.x + n * 2) + " " + site.y + " " + site.z;
            boolean station = "station".equals(row.target) || "pending".equals(row.target);
            // Keep a distinct target registered: a missing chip id can decode as zero, so resolving
            // that default must not accidentally find the selected target and qualify the writer.
            long anchor = station ? arrange("stellurgytest station create 0").requireOk().integer("id")
                    : arrange("stellurgytest satellite create 0 optical 1 0 1 1").requireOk().longInteger("id");
            long target;
            if (station) {
                Reply created = arrange("pending".equals(row.target) ? "stellurgytest orbital-registry create-pending 0"
                        : "stellurgytest station create 0").requireOk();
                target = created.integer("id");
                if ("pending".equals(row.target)) requireArranged("the target has not been launched",
                        created.integer("parent") == dev.stannismod.stellurgy.api.Constants.INVALID_PLANET);
            } else {
                target = arrange("stellurgytest satellite create 0 " + row.target + " 1 0 1 1").requireOk().longInteger("id");
            }
            requireArranged("the selected target differs from both a missing id and the live control", target != 0 && target != anchor);
            boolean removed = false;
            try {
                arrange("stellurgytest place " + where + " stellurgy:orbitalRegistry").requireOk();
                Reply connected = act("stellurgytest player ensure-fake " + where + " connected").requireOk();
                requireArranged("the packet actor has a recording connection", connected.bool("connected"));
                Reply state = read("stellurgytest orbital-registry state " + where).requireOk();
                String actor = state.text("headlessActor");
                configure(where, actor, "tab " + (station ? 1 : 0));
                configure(where, actor, "scan");
                state = read("stellurgytest orbital-registry state " + where).requireOk();
                Reply listed = state.element(station ? "stations" : "satellites", "id", String.valueOf(target));
                if (!"none".equals(row.selection)) configure(where, actor,
                        (station ? "station " : "satellite ") + listed.integer("button"));
                arrange("stellurgytest orbital-registry slot " + where + " " + state.integer("inputSlot") + " " + row.input + " " + row.inputCount).requireOk();
                arrange("stellurgytest orbital-registry slot " + where + " " + state.integer("outputSlot") + " " + row.output + " " + row.outputCount).requireOk();
                Reply before = read("stellurgytest orbital-registry state " + where).requireOk();
                requireArranged("the declared chip quantities are actually present for " + row.name,
                        Reply.of(before.object("input")).integer("count") == row.inputCount
                        && Reply.of(before.object("output")).integer("count") == row.outputCount);
                long selected = before.longInteger(station ? "selectedStation" : "selectedSatellite");
                requireArranged("the selection premise is explicit for " + row.name,
                        "none".equals(row.selection) ? selected < 0 : selected == target);
                if ("removed".equals(row.selection)) {
                    if (station) arrange("stellurgytest station forget " + target).requireOk();
                    else requireArranged("the selected satellite was removed from its host", arrange(
                            "stellurgytest orbital-registry forget-satellite 0 " + target).requireOk().bool("removed"));
                    removed = true;
                }
                Reply after = act("stellurgytest orbital-registry packet " + where + " " + actor + " write").requireOk();
                System.out.println("REGISTRY write " + row.name + " target=" + target + " before=" + before.raw() + " after=" + after.raw());
                if (row.allowed) {
                    Reply input = Reply.of(after.object("input")), output = Reply.of(after.object("output"));
                    String targetField = station ? "station" : "satellite";
                    assertTrue("an allowed registry write must consume one chip and program its selected target: " + row.name,
                            after.bool("callReturned") && input.bool("empty") && output.integer("count") == 1
                            && row.input.equals(output.text("item")) && output.has(targetField) && output.longInteger(targetField) == target);
                } else {
                    assertTrue("a rejected registry write must leave both slots intact and return normally: " + row.name,
                            after.bool("callReturned") && before.object("input").equals(after.object("input"))
                            && before.object("output").equals(after.object("output")));
                }
            } finally {
                arrange("stellurgytest place " + where + " minecraft:air").requireOk();
                if (!removed) {
                    if (station) arrange("stellurgytest station forget " + target).requireOk();
                    else arrange("stellurgytest orbital-registry forget-satellite 0 " + target).requireOk();
                }
                if (station) arrange("stellurgytest station forget " + anchor).requireOk();
                else arrange("stellurgytest orbital-registry forget-satellite 0 " + anchor).requireOk();
            }
        }
    }

    private void configure(String where, String actor, String operation) throws Exception {
        Reply packet = act("stellurgytest orbital-registry packet " + where + " " + actor + " " + operation).requireOk();
        requireArranged("the fixture packet returns normally: " + operation + " " + packet.raw(), packet.bool("callReturned"));
    }
}
