package dev.stannismod.stellurgy.test.client;

import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.tile.satellite.TileSatelliteTerminal;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.PlayerState;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Wait;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import dev.stannismod.stellurgy.test.GameTicks;

/**
 * Satellites as a real client meets them: a satellite the server adds reaching the client's galaxy, a
 * sync packet naming a type the client's registry does not hold, and a deploy whose chassis no longer
 * resolves.
 *
 * <p>NEW-GROUP: the satellite's client-side contracts. No existing client group holds them —
 * {@code ItemRightClickClientGroupTest} is the right-click of a held item, and
 * {@code SpaceSubsystemClientSyncGroupTest} is the space cell, slot and clock; both scenarios here
 * were single-scenario classes, each paying its own client boot.</p>
 *
 * <p>What each scenario leaves in the shared world: the deploy scenario spawns a rocket at the player
 * and seats him in it, and dismounts him before it ends; the rocket, named by the probe's reply, is
 * disposed of by that id when the scenario ends; the satellite the reaching scenario adds is marked dead
 * when it ends, which the server's dimension tick removes. Every observation is scoped by a mark taken
 * before its stimulus.</p>
 */
@org.junit.FixMethodOrder(org.junit.runners.MethodSorters.NAME_ASCENDING)
public class SatelliteClientGroupTest extends AbstractSharedClientTest {

    /** Server recipe declarations, personal stock and supplied hardware reaching the actual preparation screen. */
    @Test
    @Pins({"INV-SAT-50", "INV-RCP-05", "INV-RCP-06"})
    @RedWitness(member = "TileSatelliteBuilder#useNetworkData",
            at = "reply.setLong(\"request\", nbt.getLong(\"request\"));",
            replacedBy = "reply.setLong(\"request\", nbt.getLong(\"request\")); reply.getCompoundTag(\"recipe\").setInteger(\"powerFePerTick\", 0);",
            fails = "preparation: reported power came from the registered process", on = "2026-11-04")
    public void bPreparationReadsNativeRecipesAndDatedPersonalStock() throws Exception {
        scenario().arranging("a formed compact builder with no chassis and an explicitly empty personal inventory");
        dev.stannismod.stellurgy.test.FixtureSite place = site();
        place.requireClear(c -> arrange(c).raw(), 0, 3, "preparation screen and separate chest");
        String at = place.dim + " " + (place.x + 1) + " " + (place.y + 1) + " " + (place.z + 1);
        arrange("clear @a");
        arrange("stellurgytest fill " + place.dim + " " + place.x + " " + place.y + " " + place.z
                + " " + (place.x + 3) + " " + place.y + " " + (place.z + 3) + " minecraft:stone");
        arrange("stellurgytest place " + at + " stellurgy:satellitebuilder");
        arrange("stellurgytest place " + place.dim + " " + (place.x + 1) + " " + place.y + " " + (place.z + 1)
                + " libvulpes:forgepowerinput");
        scenario().requireArranged("native two-block builder formed", act("stellurgytest machine try-complete " + at).bool("isComplete"));
        scenario().describeOnFailureWith("stellurgytest satellite-builder info " + at, "stellurgytest machine info " + at);
        standOnFloorTheClientHolds(place.x + 1.5, place.y + 1, place.z + 3.5, 180f, 0f, "read the real preparation screen");
        Events client = clientEvents();
        long opening = client.mark();
        bot().interactBlock(place.x + 1, place.y + 1, place.z + 1);
        client.awaitRecordWithField(opening, "client_gui_opened", "gui", "GuiModular", "builder screen", 200);
        long source = serverEvents().markInstrumented();
        long copy = client.mark();
        bot().clickButtonById(2);
        com.google.gson.JsonObject empty = registeredPreparation(source, copy, place.x + 1,
                "stellurgy:satelliteprimaryfunction");
        assertEquals("preparation: a missing chassis is distinguished", "NO_CHASSIS", empty.get("readiness").getAsString());
        assertTrue("preparation: missing hardware is unknown, not a fabricated zero mass", !empty.has("massKg"));
        com.google.gson.JsonArray ingredients = empty.getAsJsonArray("inputs");
        java.util.Map<String, com.google.gson.JsonObject> supplied = new java.util.LinkedHashMap<>();
        for (com.google.gson.JsonElement input : ingredients) {
            com.google.gson.JsonObject variant = input.getAsJsonArray().get(0).getAsJsonObject();
            assertEquals("preparation: empty personal inventory stays empty", 0L, variant.get("owned").getAsLong());
            supplied.put(variant.get("item").getAsString() + ":" + variant.get("meta").getAsInt(), variant);
        }
        com.google.gson.JsonObject first = ingredients.get(0).getAsJsonArray().get(0).getAsJsonObject();
        String chest = place.dim + " " + (place.x + 3) + " " + (place.y + 1) + " " + (place.z + 3);
        arrange("stellurgytest place " + chest + " minecraft:chest");
        arrange("stellurgytest hatch fill " + chest + " 0 " + first.get("item").getAsString() + " 64 " + first.get("meta").getAsInt());
        source = serverEvents().markInstrumented();
        copy = client.mark();
        bot().clickButtonById(20);
        com.google.gson.JsonObject chestOnly = registeredPreparation(source, copy, place.x + 1, "stellurgy:satelliteprimaryfunction");
        assertEquals("preparation: a nearby chest is not counted as personal stock", 0L,
                chestOnly.getAsJsonArray("inputs").get(0).getAsJsonArray().get(0).getAsJsonObject().get("owned").getAsLong());
        for (com.google.gson.JsonObject variant : supplied.values()) {
            arrange("give @a " + variant.get("item").getAsString() + " " + (variant.get("count").getAsInt() + 1)
                    + " " + variant.get("meta").getAsInt());
        }
        scenario().asserting("native registered recipe and personal quantities reach the client's copy");
        source = serverEvents().markInstrumented();
        copy = client.mark();
        bot().clickButtonById(20);
        com.google.gson.JsonObject owned = registeredPreparation(source, copy, place.x + 1, "stellurgy:satelliteprimaryfunction");
        for (com.google.gson.JsonElement input : owned.getAsJsonArray("inputs")) {
            com.google.gson.JsonObject variant = input.getAsJsonArray().get(0).getAsJsonObject();
            com.google.gson.JsonObject given = supplied.get(variant.get("item").getAsString() + ":" + variant.get("meta").getAsInt());
            assertEquals("preparation: refresh reads the actual personal inventory", given.get("count").getAsLong() + 1L,
                    variant.get("owned").getAsLong());
        }
        captureSeriesScreen("probe-preparation-dosimeter");
        source = serverEvents().markInstrumented();
        copy = client.mark();
        bot().clickButtonById(30);
        com.google.gson.JsonObject ingredient = registeredPreparation(source, copy, place.x + 1, first.get("item").getAsString());
        assertEquals("preparation: ingredient navigation retains the requested quantity", first.get("count").getAsInt(),
                ingredient.get("requestedCount").getAsInt());
        assertEquals("preparation: ingredient navigation retains the variant", first.get("meta").getAsInt(),
                ingredient.get("requestedMeta").getAsInt());
        source = serverEvents().markInstrumented();
        copy = client.mark();
        bot().clickButtonById(25);
        com.google.gson.JsonObject returned = registeredPreparation(source, copy, place.x + 1, "stellurgy:satelliteprimaryfunction");
        assertEquals("preparation: navigating sources does not consume personal stock", owned.get("inputs"), returned.get("inputs"));
        source = serverEvents().markInstrumented();
        copy = client.mark();
        bot().clickButtonById(22);
        com.google.gson.JsonObject sheet = registeredPreparation(source, copy, place.x + 1, "libvulpes:productsheet");
        captureSeriesScreen("probe-preparation-sheet");
        long back = client.mark();
        bot().clickButtonById(3);
        client.awaitRecordWithField(back, "client_gui_opened", "gui", "GuiModular", "return to supplied slots", 200);
        arrange("stellurgytest hatch fill " + at + " 11 stellurgy:satellite 1 0");
        source = serverEvents().markInstrumented();
        copy = client.mark();
        bot().clickButtonById(2);
        com.google.gson.JsonObject noPrimary = registeredPreparation(source, copy, place.x + 1, "stellurgy:satelliteprimaryfunction");
        assertEquals("preparation: missing primary has its own refusal", "NO_PRIMARY", noPrimary.get("readiness").getAsString());
        back = client.mark();
        bot().clickButtonById(3);
        client.awaitRecordWithField(back, "client_gui_opened", "gui", "GuiModular", "supply the primary", 200);
        arrange("stellurgytest hatch fill " + at + " 0 stellurgy:satelliteprimaryfunction 1 7");
        source = serverEvents().markInstrumented();
        copy = client.mark();
        bot().clickButtonById(2);
        com.google.gson.JsonObject noPower = registeredPreparation(source, copy, place.x + 1, "stellurgy:satelliteprimaryfunction");
        assertEquals("preparation: missing generation has its own refusal", "NO_POWER", noPower.get("readiness").getAsString());
        double unshielded = noPower.get("massKg").getAsDouble();
        back = client.mark();
        bot().clickButtonById(3);
        client.awaitRecordWithField(back, "client_gui_opened", "gui", "GuiModular", "supply power and shielding", 200);
        arrange("stellurgytest hatch fill " + at + " 1 stellurgy:satellitepowersource 1 0");
        arrange("stellurgytest hatch fill " + at + " 3 " + sheet.get("requestedItem").getAsString() + " 1 " + sheet.get("requestedMeta").getAsInt());
        source = serverEvents().markInstrumented();
        copy = client.mark();
        bot().clickButtonById(2);
        com.google.gson.JsonObject noChip = registeredPreparation(source, copy, place.x + 1, "stellurgy:satelliteprimaryfunction");
        assertEquals("preparation: missing controller has its own refusal", "NO_CONTROLLER", noChip.get("readiness").getAsString());
        assertTrue("preparation: the ordinary native sheet supplies shielding", noChip.get("shielded").getAsBoolean());
        assertTrue("preparation: installed hardware adds configured mass", noChip.get("massKg").getAsDouble() > unshielded);
        back = client.mark();
        bot().clickButtonById(3);
        client.awaitRecordWithField(back, "client_gui_opened", "gui", "GuiModular", "supply controller", 200);
        arrange("stellurgytest hatch fill " + at + " 8 stellurgy:satelliteidchip 1 0");
        source = serverEvents().markInstrumented();
        copy = client.mark();
        bot().clickButtonById(2);
        com.google.gson.JsonObject ready = registeredPreparation(source, copy, place.x + 1, "stellurgy:satelliteprimaryfunction");
        assertEquals("preparation: a complete supplied configuration can be assembled", "READY", ready.get("readiness").getAsString());
        captureSeriesScreen("probe-preparation-hardware");
        back = client.mark();
        bot().clickButtonById(3);
        client.awaitRecordWithField(back, "client_gui_opened", "gui", "GuiModular", "assemble the reported hardware", 200);
        long building = serverEvents().markInstrumented();
        bot().clickButtonById(0);
        serverEvents().awaitRecordWithField(building, "satellite_builder_pressed", "x", place.x + 1, "Build accepted the reported configuration", 200);
        assertEquals("preparation: reported mass is the actual assembly's mass", ready.get("massKg").getAsDouble(),
                read("stellurgytest satellite-builder info " + at).number("holdingWeight"), Math.ulp(ready.get("massKg").getAsFloat()));
        source = serverEvents().markInstrumented();
        copy = client.mark();
        bot().clickButtonById(2);
        com.google.gson.JsonObject busy = registeredPreparation(source, copy, place.x + 1, "stellurgy:satelliteprimaryfunction");
        assertEquals("preparation: a pending assembly is reported as busy", "BUSY", busy.get("readiness").getAsString());
    }

    /** Compare independent native producer fields with the frame the real client has applied. */
    private com.google.gson.JsonObject registeredPreparation(long sourceMark, long copyMark, int x, String item) throws Exception {
        String copy = clientEvents().awaitRecordWithFields(copyMark, "probe_preparation_applied", "preparation copy", 200,
                "x", Integer.toString(x), "requestedItem", item, "applied", "true");
        com.google.gson.JsonObject received = new com.google.gson.JsonParser().parse(copy).getAsJsonObject();
        int metadata = received.get("requestedMeta").getAsInt();
        String sourceReply = serverEvents().awaitMatching(sourceMark, "probe_preparation_source", reply -> {
            for (String record : Events.records(reply)) {
                if (preparationSourceProduces(new com.google.gson.JsonParser().parse(record).getAsJsonObject(), item, metadata)) return true;
            }
            return false;
        }, "the registered producer of the requested item and variant", "registered producer", 200);
        com.google.gson.JsonObject declared = null;
        // Query inspection reads matching native machine declarations in order. These UI steps request
        // the first route; no manufacturing machine runs alongside this read-only fixture.
        for (String record : Events.records(sourceReply)) {
            com.google.gson.JsonObject candidate = new com.google.gson.JsonParser().parse(record).getAsJsonObject();
            if (declared == null && preparationSourceProduces(candidate, item, metadata)) declared = candidate;
        }
        assertTrue("preparation: the native producer record was selected", declared != null);
        assertEquals("preparation: a new target starts at its first declared route", 0, received.get("selectedRecipe").getAsInt());
        assertTrue("preparation: its native source was observed independently", declared.get("sourceAvailable").getAsBoolean());
        assertEquals("preparation: reported power came from the registered process", declared.get("powerFePerTick"), received.get("powerFePerTick"));
        assertEquals("preparation: reported time came from the registered process", declared.get("timeTicks"), received.get("timeTicks"));
        com.google.gson.JsonArray inputs = declared.getAsJsonArray("inputs");
        assertEquals("preparation: every declared ingredient position reached the client", inputs.size(), received.getAsJsonArray("inputs").size());
        for (int slot = 0; slot < inputs.size(); slot++) {
            com.google.gson.JsonArray variants = inputs.get(slot).getAsJsonArray();
            com.google.gson.JsonArray arrived = received.getAsJsonArray("inputs").get(slot).getAsJsonArray();
            assertEquals("preparation: every accepted variant reached the client", variants.size(), arrived.size());
            for (int i = 0; i < variants.size(); i++) {
                com.google.gson.JsonObject expected = variants.get(i).getAsJsonObject();
                com.google.gson.JsonObject actual = arrived.get(i).getAsJsonObject();
                for (String field : new String[]{"item", "meta", "count"}) {
                    assertEquals("preparation: ingredient " + field + " came from the registered process", expected.get(field), actual.get(field));
                }
            }
        }
        assertEquals("preparation: outputs came from declarations, not a price copy", declared.get("outputs"), received.get("outputs"));
        assertEquals("preparation: fluid requirements reached the client", declared.get("fluids"), received.get("fluids"));
        return received;
    }

    private boolean preparationSourceProduces(com.google.gson.JsonObject source, String item, int metadata) {
        if (!source.get("sourceAvailable").getAsBoolean()) return false;
        for (com.google.gson.JsonElement output : source.getAsJsonArray("outputs")) {
            com.google.gson.JsonObject stack = output.getAsJsonObject();
            if (stack.get("item").getAsString().equals(item) && stack.get("meta").getAsInt() == metadata) return true;
        }
        return false;
    }

    /** Native Build input, configured hardware mass, powered completion and the first item's actual client tooltip. */
    @Test
    @Pins({"INV-SAT-47", "INV-SAT-48", "INV-SAT-49"})
    @RedWitness(verdict = "mass", member = "SatelliteAssembly#assembledPropertiesOf",
            at = "modules.getWeight() + Stellurgy.weights().getWeight(chassis) + Stellurgy.weights().getWeight(parts.getStackInSlot(0))",
            replacedBy = "modules.getWeight()",
            fails = "builder: pending hardware includes chassis, primary and every module", on = "2026-11-04")
    @RedWitness(verdict = "inventory", member = "TileSatelliteBuilder#getSizeInventory",
            at = "return chassisSlot + 1;", replacedBy = "return inventory.getSizeInventory();",
            fails = "builder: all twelve logical positions are visible", on = "2026-11-04")
    @RedWitness(verdict = "pending access", member = "TileSatelliteBuilder#canExtractItem",
            at = "return index >= 0 && index < getSizeInventory() && index != holdingSlot;", replacedBy = "return true;",
            fails = "builder: pending assembly cannot bypass powered completion through automation", on = "2026-11-04")
    @RedWitness(verdict = "zero identity", member = "ItemSatellite#addInformation",
            at = "props != null && props.getId() >= 0", replacedBy = "props != null && props.getId() > 0",
            fails = "builder: the first assembly identifies itself in its actual tooltip", on = "2026-11-04")
    public void aBuilderBudgetsTheChassisAndPrimaryAsWellAsItsModules() throws Exception {
        scenario().arranging("the compact builder with a chassis, dosimeter, panel, battery and ID chip");
        dev.stannismod.stellurgy.test.FixtureSite place = site();
        place.requireClear(c -> arrange(c).raw(), 0, 3, "the builder and its operator's floor");
        String at = place.dim + " " + (place.x + 1) + " " + (place.y + 1) + " " + (place.z + 1);
        arrange("stellurgytest fill " + place.dim + " " + place.x + " " + place.y + " " + place.z
                + " " + (place.x + 3) + " " + place.y + " " + (place.z + 3) + " minecraft:stone");
        arrange("stellurgytest place " + at + " stellurgy:satellitebuilder");
        String plug = place.dim + " " + (place.x + 1) + " " + place.y + " " + (place.z + 1);
        arrange("stellurgytest place " + plug + " libvulpes:forgepowerinput");
        scenario().requireArranged("the native two-block builder is formed",
                act("stellurgytest machine try-complete " + at).bool("isComplete"));
        scenario().describeOnFailureWith("stellurgytest satellite-builder info " + at,
                "stellurgytest machine info " + at, "stellurgytest machine controller-state " + at);
        assertEquals("builder: all twelve logical positions are visible", 12,
                read("stellurgytest satellite-builder info " + at).integer("inventorySize"));
        arrange("stellurgytest hatch fill " + at + " 11 stellurgy:satellite 1 0");
        arrange("stellurgytest hatch fill " + at + " 0 stellurgy:satelliteprimaryfunction 1 7");
        arrange("stellurgytest hatch fill " + at + " 1 stellurgy:satellitepowersource 1 0");
        arrange("stellurgytest hatch fill " + at + " 2 libvulpes:battery 1 0");
        arrange("stellurgytest hatch fill " + at + " 8 stellurgy:satelliteidchip 1 0");
        Reply supplied = read("stellurgytest satellite-builder info " + at);
        double expected = supplied.number("chassisWeight");
        assertTrue("builder: the actual chassis has configured mass", expected > 0d);
        for (String part : supplied.objectArray("inputs")) expected += Reply.of(part).number("weight");
        assertEquals("builder: three supplied parts were independently weighed", 3, supplied.arrayLength("inputs"));
        standOnFloorTheClientHolds(place.x + 1.5, place.y + 1, place.z + 3.5, 180f, 0f,
                "reach the builder's real Build button");
        Events client = clientEvents();
        long opening = client.mark();
        bot().interactBlock(place.x + 1, place.y + 1, place.z + 1);
        client.awaitRecordWithField(opening, "client_gui_opened", "gui", "GuiModular", "builder screen", 200);
        long previewSource = serverEvents().markInstrumented();
        long previewCopy = client.mark();
        bot().clickButtonById(2);
        registeredPreparation(previewSource, previewCopy, place.x + 1, "stellurgy:satelliteprimaryfunction");
        com.google.gson.JsonObject preview = new com.google.gson.JsonParser().parse(bot().invokeStaticInt(
                "dev.stannismod.stellurgy.test.client.SatelliteBuilderView", "supplied", place.x + 1,
                place.y + 1, place.z + 1).get("returned").getAsString()).getAsJsonObject();
        long backToBuild = client.mark();
        bot().clickButtonById(3);
        client.awaitRecordWithField(backToBuild, "client_gui_opened", "gui", "GuiModular", "build after preview", 200);
        long building = serverEvents().markInstrumented();
        bot().clickButtonById(0);
        // Packet application is observed on the native builder's entry, not by polling its output slot.
        serverEvents().awaitRecordWithField(building, "satellite_builder_pressed", "x", place.x + 1,
                "native build button received", 200);
        Reply assembled = read("stellurgytest satellite-builder info " + at);
        assertTrue("builder: pending assembly cannot bypass powered completion through automation", !assembled.bool("pendingExtractable"));
        assertEquals("builder: pending hardware includes chassis, primary and every module", expected,
                assembled.number("holdingWeight"), Math.ulp((float) expected));
        assertTrue("builder: the preview used the actual received chassis", preview.get("present").getAsBoolean());
        assertEquals("builder: an unassigned chassis has no identity", -1L, preview.get("id").getAsLong());
        boolean previewWeighed = false;
        for (com.google.gson.JsonElement line : preview.getAsJsonArray("tooltip")) {
            previewWeighed |= line.getAsString().equals(preview.get("weightLabel").getAsString() + Float.toString((float) expected));
        }
        assertTrue("builder: unassigned preview reports the complete hardware mass", previewWeighed);
        assertTrue("builder: the native allocator assigned an identity", assembled.longInteger("holdingId") >= 0L);
        int outputSlot = -1;
        for (com.google.gson.JsonElement entry : bot().reportSlots().getAsJsonArray("slots")) {
            com.google.gson.JsonObject slot = entry.getAsJsonObject();
            if (!slot.get("playerSlot").getAsBoolean() && slot.get("index").getAsInt() == 7) {
                outputSlot = slot.get("slot").getAsInt();
            }
        }
        scenario().requireArranged("the actual container exposes its output slot", outputSlot >= 0);
        Reply work = read("stellurgytest machine info " + at);
        int remaining = work.integer("totalProgress") - work.integer("progress");
        scenario().requireArranged("the queued assembly has work remaining", remaining > 0);
        arrange("stellurgytest energy inject " + plug + " 10000");
        long finishing = client.mark();
        act("stellurgytest tile force-tick " + at + " " + remaining);
        client.awaitRecordWithFields(finishing, "client_slot_set", "finished satellite reached the client", 200,
                "slot", Integer.toString(outputSlot), "item", "stellurgy:satellite");
        com.google.gson.JsonObject viewed = new com.google.gson.JsonParser().parse(bot().invokeStaticInt(
                "dev.stannismod.stellurgy.test.client.SatelliteBuilderView", "output", place.x + 1,
                place.y + 1, place.z + 1).get("returned").getAsString()).getAsJsonObject();
        assertTrue("builder: the client holds the finished output", viewed.get("present").getAsBoolean());
        assertEquals("builder: the completed mass survives the client handoff", expected,
                viewed.get("mass").getAsDouble(), Math.ulp((float) expected));
        assertEquals("builder: this scenario covers the native first identity", 0L, viewed.get("id").getAsLong());
        boolean identifies = false;
        boolean unassembled = false;
        for (com.google.gson.JsonElement line : viewed.getAsJsonArray("tooltip")) {
            identifies |= line.getAsString().equals("ID: " + viewed.get("id").getAsLong());
            unassembled |= line.getAsString().endsWith(viewed.get("unassembledLabel").getAsString());
        }
        assertTrue("builder: the first assembly identifies itself in its actual tooltip", identifies);
        assertTrue("builder: an assigned zero identity is not labelled unassembled", !unassembled);
    }

    /**
     * Mechanics wiring of explicit snapshots: an actual contact supplies equipment and measured channels,
     * the screen saves them on the server, and the bounded archive comes back to this client's tile.
     * The rocket/deployment and elapsed orbital time are arranged; this is not a fuelled-launch e2e.
     */
    @Test
    @Pins({"INV-SAT-44", "INV-SAT-45"})
    @RedWitness(member = "TileSatelliteTerminal#equipmentAtContact",
            at = "equipment.setBoolean(\"shielded\", shielded);",
            replacedBy = "equipment.setBoolean(\"shielded\", false);",
            fails = "series: actual repair reached the next contact", on = "2026-11-04")
    public void terminalSeriesKeepTheContactEquipmentAfterARepair() throws Exception {
        scenario().arranging("one native dosimeter in orbit and its powered terminal");
        dev.stannismod.stellurgy.test.FixtureSite place = site();
        place.requireClear(c -> arrange(c).raw(), 0, 3, "the terminal and deployment storage");
        String terminal = place.dim + " " + (place.x + 1) + " " + (place.y + 1) + " " + (place.z + 1);
        arrange("stellurgytest fill " + place.dim + " " + place.x + " " + place.y + " " + place.z
                + " " + (place.x + 3) + " " + place.y + " " + (place.z + 3) + " minecraft:stone");
        arrange("stellurgytest place " + terminal + " stellurgy:satellitecontrolcenter");
        arrange("stellurgytest energy inject " + terminal + " 10000");
        standOnFloorTheClientHolds(place.x + 1.5, place.y + 1, place.z + 3.5, 180f, 0f,
                "stand within reach of the terminal");
        Reply launch = arrange("stellurgytest satellite rocket-with " + place.dim + " " + (place.x + 4)
                + " " + (place.y + 1) + " " + (place.z + 4) + " 10000 0 7 0 battery");
        int rocket = launch.integer("rocketId");
        disposeOfRocketAtEnd(rocket);
        long satellite = launch.longInteger("satId");
        scenario().describeOnFailureWith("stellurgytest satellite life " + satellite,
                "stellurgytest satellite place " + satellite,
                "stellurgytest satellite-terminal info " + terminal);
        arrange("stellurgytest rocket force-orbit-reached " + rocket);
        try {
            long epoch = read("stellurgytest satellite place " + satellite).longInteger("epoch");
            long step = read("stellurgytest satellite life " + satellite).longInteger("segmentTicks");
            // Supply two complete intervals even if this release starts in eclipse: upkeep + detector.
            long charge = arrange("stellurgytest satellite force-charge " + place.dim + " " + satellite + " 10000")
                    .longInteger("stored");
            scenario().requireArranged("stored energy covers two eclipse samples", charge >= 4L * step);
            arrange("stellurgytest space set-clock " + (epoch + 2L * step));
            arrange("stellurgytest satellite-terminal load-chip " + terminal + " " + satellite);
            Reply initialContact = read("stellurgytest satellite-terminal info " + terminal);
            scenario().requireArranged("the terminal really received dosimeter rows: " + initialContact.raw(),
                    initialContact.arrayLength("rows") >= 2);

            Events client = clientEvents();
            long opening = client.mark();
            bot().interactBlock(place.x + 1, place.y + 1, place.z + 1);
            client.awaitRecordWithField(opening, "client_gui_opened", "gui", "GuiModular", "terminal screen", 200);
            long readoutPage = client.mark();
            bot().clickButtonById(2);
            client.awaitRecordWithField(readoutPage, "client_gui_opened", "gui", "GuiModularFullScreen", "readout screen", 200);
            long archivePage = client.mark();
            bot().clickButtonById(5);
            client.awaitRecordWithField(archivePage, "client_gui_opened", "gui",
                    "GuiModularFullScreen", "series screen", 200);
            client.awaitRecordWithField(archivePage, "terminal_archive_applied", "available", true,
                    "initial archive body", 200);

            scenario().asserting("save the unshielded contact, repair, and save a separately dated contact");
            com.google.gson.JsonObject first = saveSeriesThroughScreen(client);
            com.google.gson.JsonObject a = first.getAsJsonArray("entries").get(0).getAsJsonObject();
            assertEquals("series: source identity came through contact and the archive packet", satellite,
                    a.get("satellite").getAsLong());
            assertTrue("series: unshielded contact has covered paired measurements", a.has("coveredTicks"));
            assertEquals("series: initial contact had no shield", false, a.get("shielded").getAsBoolean());
            assertEquals("series: unshielded estimate is the measured sum",
                    a.get("protonGy").getAsDouble() + a.get("electronGy").getAsDouble(),
                    a.get("internalGy").getAsDouble(), 1e-12);

            act("stellurgytest satellite repair " + satellite + " 3 shield");
            arrange("stellurgytest satellite force-charge " + place.dim + " " + satellite + " 10000");
            long afterRepair = read("stellurgytest space clock").longInteger("spaceClock");
            arrange("stellurgytest space set-clock " + (afterRepair + 3L * step));
            arrange("stellurgytest satellite-terminal load-chip " + terminal + " " + satellite);
            long refresh = client.mark();
            // The changed live table is an ordinary update, not another full history transfer.
            bot().closeScreen();
            bot().interactBlock(place.x + 1, place.y + 1, place.z + 1);
            client.awaitRecordWithField(refresh, "client_gui_opened", "gui", "GuiModular", "terminal after repair", 200);
            long secondReadout = client.mark();
            bot().clickButtonById(2);
            client.awaitRecordWithField(secondReadout, "client_gui_opened", "gui", "GuiModularFullScreen", "readout after repair", 200);
            long secondArchive = client.mark();
            bot().clickButtonById(5);
            client.awaitRecordWithField(secondArchive, "client_gui_opened", "gui", "GuiModularFullScreen", "archive after repair", 200);
            com.google.gson.JsonObject second = saveSeriesThroughScreen(client);
            assertEquals("series: saving a new contact retained both observations", 2,
                    second.getAsJsonArray("entries").size());
            assertEquals("series: later repair cannot rewrite an archived observation", a,
                    second.getAsJsonArray("entries").get(0).getAsJsonObject());
            com.google.gson.JsonObject b = second.getAsJsonArray("entries").get(1).getAsJsonObject();
            assertEquals("series: actual repair reached the next contact", true, b.get("shielded").getAsBoolean());
            assertTrue("series: repair starts a later equipment interval", b.get("since").getAsLong() > a.get("since").getAsLong());
            assertTrue("series: new equipment is not applied to old samples", b.get("coveredTicks").getAsLong() <= 3L * step);
            assertEquals("series: shield estimate uses each measured channel",
                    b.get("protonGy").getAsDouble() / dev.stannismod.stellurgy.satellite.RadiationWear.SHIELD_PROTON_FACTOR
                            + b.get("electronGy").getAsDouble() / dev.stannismod.stellurgy.satellite.RadiationWear.SHIELD_ELECTRON_FACTOR,
                    b.get("internalGy").getAsDouble(), 1e-12);
            bot().clickButtonById(1);
            bot().clickButtonById(3);
            bot().clickButtonById(3);
            captureSeriesScreen("satellite-series-comparison");
            bot().clickButtonById(6);
            captureSeriesScreen("satellite-series-parts");
            bot().clickButtonById(6);
            captureSeriesScreen("satellite-series-readings");
            bot().clickButtonById(6);
            bot().clickButtonById(8);
            bot().clickButtonById(8);
            bot().clickButtonById(8);
            bot().clickButtonById(8);
            bot().clickButtonById(8);
            bot().clickButtonById(8);
            captureSeriesScreen("satellite-series-comparison-scrolled");
            long deleting = client.mark();
            bot().clickButtonById(4);
            String deleted = client.awaitRecordWithField(deleting, "terminal_archive_applied", "result", "DELETED",
                    "delete only the selected archived series", 200);
            com.google.gson.JsonArray remaining = new com.google.gson.JsonParser().parse(deleted)
                    .getAsJsonObject().getAsJsonArray("entries");
            assertEquals("series: delete removes exactly one selected observation", 1, remaining.size());
            assertEquals("series: delete preserves the other observation", b, remaining.get(0).getAsJsonObject());
            assertTrue("series: deleting a record does not delete its satellite",
                    read("stellurgytest satellite life " + satellite).bool("present"));
        } finally {
            arrange("stellurgytest satellite set-dead " + place.dim + " " + satellite);
        }
    }

    /** Preserve the real rendered GUI outside the disposable client's game directory. */
    @Wait(shape = Wait.Shape.STIMULUS, at = "bot().waitTicks(3)",
            why = "Three rendered frames populate the newly enabled framebuffer; no game verdict waits here.")
    private void captureSeriesScreen(String name) throws Exception {
        boolean framebuffer = bot().setFramebuffer(true).get("previous").getAsBoolean();
        boolean hud = bot().setHudHidden(true).get("previous").getAsBoolean();
        try {
            bot().waitTicks(3);
            com.google.gson.JsonObject screenshot = bot().screenshot(name);
            com.github.stannismod.forge.testing.TestArtefacts.keepCopy("economics-review", name + ".png",
                    java.nio.file.Paths.get(screenshot.get("path").getAsString()));
        } finally {
            bot().setFramebuffer(framebuffer);
            bot().setHudHidden(hud);
        }
    }

    /** One real Save-current button action, observed after the resulting archive packet is applied. */
    private com.google.gson.JsonObject saveSeriesThroughScreen(Events client) throws Exception {
        long saving = client.mark();
        bot().clickButtonById(9);
        String record = client.awaitRecordWithField(saving, "terminal_archive_applied", "result", "SAVED",
                "saved series returned to its viewer", 200);
        return new com.google.gson.JsonParser().parse(record).getAsJsonObject();
    }

    @Override
    protected void seedGameDirectory(GameDirSeed seed) {
        seed.planetDefs("<galaxy><star name=\"Sol\" temp=\"100\" size=\"1\" numPlanets=\"0\" numGasGiants=\"0\">"
                + "<planet name=\"Earth\" DIMID=\"0\"><mass>1</mass><radius>1</radius><atmosphere>"
                + "<gas name=\"nitrogen\" ppm=\"790000\"/><gas name=\"oxygen\" ppm=\"210000\"/></atmosphere></planet>"
                + "<planet name=\"Remote\" DIMID=\"200\"><mass>1</mass><radius>1</radius><atmosphere>"
                + "<gas name=\"nitrogen\" ppm=\"1000000\"/></atmosphere></planet></star></galaxy>", getClass());
    }

    /** Reads the real terminal module after window synchronization; placement and chip loading are arrangement. */
    @Pins("INV-SAT-07")
    @RedWitness(member = "TileSatelliteTerminal#writeTerminalData",
            at = "nbt.setByte(\"outcome\", (byte) outcome.ordinal());",
            replacedBy = "nbt.setByte(\"outcome\", (byte) Outcome.RECEIVED.ordinal());",
            fails = "an unchipped terminal must display no link", on = "2026-12-12")
    @RedWitness(member = "TileSatelliteTerminal#settle",
            at = "outcome = next;",
            replacedBy = "outcome = next == Outcome.NO_POWER ? Outcome.RECEIVED : next;",
            fails = "an unpowered terminal must display the power refusal", on = "2026-12-12")
    @RedWitness(member = "TileSatelliteTerminal#tryContact",
            at = "return Outcome.OUT_OF_RANGE;", replacedBy = "return Outcome.RECEIVED;",
            fails = "a satellite in another planetary system must display out of range", on = "2026-12-12")
    @RedWitness(member = "TileSatelliteTerminal#tryContact",
            at = "return contact.broughtAnything() ? Outcome.RECEIVED : Outcome.NOTHING_NEW;",
            replacedBy = "return Outcome.RECEIVED;",
            fails = "a powered terminal in local contact with a fresh satellite must display nothing new", on = "2026-12-12")
    @RedWitness(member = "TileSatelliteTerminal#erase",
            at = "removeSatellite(sat.getId())", replacedBy = "getSatellite(sat.getId())",
            fails = "erasing must remove the addressed satellite from its dimension", on = "2026-12-17")
    @RedWitness(member = "TileSatelliteTerminal#erase", at = "idchip.erase(stack);", replacedBy = "",
            fails = "erasing must blank the chip identity", on = "2026-12-17")
    @Test
    public void theRealTerminalDisplaysEveryLinkStateAndErasesItsOwnSatellite() throws Exception {
        dev.stannismod.stellurgy.test.FixtureSite site = site();
        String at = site.dim + " " + site.x + " " + site.y + " " + site.z;
        site.requireClear(command -> arrange(command).raw(), 3, 4, "the terminal work area");
        arrange("stellurgytest fill " + site.dim + " " + (site.x - 3) + " " + (site.y - 1) + " " + (site.z - 3)
                + " " + (site.x + 3) + " " + (site.y - 1) + " " + (site.z + 3) + " minecraft:stone").requireOk();
        arrange("stellurgytest place " + at + " stellurgy:satelliteControlCenter").requireOk();
        standOnFloorTheClientHolds(site.x + 0.5, site.y, site.z + 2.5, 180, 0,
                "the pilot must stand beside the terminal");
        // The local satellite must get past the orbit gate, and the create verb never sets one: it is
        // released through the rocket's own deployment, the one production path that does. Released
        // equatorial at 10000 km it starts over meridian 0, in sight of this plot for about 1400
        // ticks before the drift carries it past the horizon.
        Reply launch = arrange("stellurgytest satellite rocket-with " + site.dim + " " + (site.x + 2)
                + " " + site.y + " " + (site.z + 2) + " 10000 0 0 0 data").requireOk();
        int rocket = launch.integer("rocketId");
        disposeOfRocketAtEnd(rocket);
        String local = launch.text("satId");
        act("stellurgytest satellite deploy " + rocket).requireOk();
        scenario().requireArranged("the release must have put the local satellite on an orbit",
                read("stellurgytest satellite place " + local).bool("hasOrbit"));
        // The remote stays verb-minted on purpose: its display outcome (OUT_OF_RANGE) is decided by
        // the planetary-system range check BEFORE the orbit gate, and the create verb's answer says
        // honestly what was minted — no orbit.
        Reply remoteMinted = arrange("stellurgytest satellite create 200 optical 0 0 100 1");
        scenario().requireArranged("the create verb must say its minted satellite has no orbit: " + remoteMinted,
                remoteMinted.ok() && !remoteMinted.bool("hasOrbit"));
        String remote = remoteMinted.text("id");
        try {
            openTerminalStatusAt(site, TileSatelliteTerminal.Outcome.NO_SATELLITE,
                    "an unchipped terminal must display no link");
            bot().closeScreen();
            arrange("stellurgytest satellite-terminal load-chip " + at + " " + local).requireOk();
            arrange("stellurgytest machine stored-energy " + at + " 0").requireOk();
            openTerminalStatusAt(site, TileSatelliteTerminal.Outcome.NO_POWER,
                    "an unpowered terminal must display the power refusal");
            bot().closeScreen();
            arrange("stellurgytest energy inject " + at + " 100").requireOk();
            openTerminalStatusAt(site, TileSatelliteTerminal.Outcome.NOTHING_NEW,
                    "a powered terminal in local contact with a fresh satellite must display nothing new");
            bot().closeScreen();
            arrange("stellurgytest satellite-terminal load-chip " + at + " " + remote).requireOk();
            scenario().requireArranged("the remote chip must resolve a satellite in the other system",
                    read("stellurgytest satellite terminal-info " + at).integer("linkedDim") == 200);
            openTerminalStatusAt(site, TileSatelliteTerminal.Outcome.OUT_OF_RANGE,
                    "a satellite in another planetary system must display out of range");
            long erased = serverEvents().mark();
            bot().clickButtonById(1);
            Reply eraseAsk = Reply.of(serverEvents().awaitRecordWithFields(erased, "satellite_terminal_request",
                    "the server must finish this terminal's erase request", 200,
                    "x", Integer.toString(site.x), "y", Integer.toString(site.y), "z", Integer.toString(site.z), "packet", "101"));
            assertEquals("the info verb must report the price the terminal itself charges, not a number of its own",
                    eraseAsk.integer("powerPerOperation"),
                    read("stellurgytest satellite-terminal info " + at).integer("powerPerOperation"));
            Reply removed = read("stellurgytest satellite info 200 " + remote);
            assertTrue("erasing must remove the addressed satellite from its dimension",
                    removed.refused() && "satellite not found".equals(removed.error()));
            assertEquals("erasing must blank the chip identity", -1L,
                    read("stellurgytest satellite-terminal info " + at).longInteger("slotSatId"));
        } finally {
            bot().closeScreen();
            arrange("stellurgytest satellite set-dead " + site.dim + " " + local);
            arrange("stellurgytest satellite set-dead 200 " + remote);
        }
    }

    /**
     * Actual connect requests and the terminal's own polls, over one eligibility matrix. A try costs its
     * power whether the satellite answers or not — pinned here on both doors: the Download button's asked
     * contact, paying inside its own request, and the 16-tick poll, whose power the machine framework has
     * charged before the poll's body runs. A store that cannot pay is refused on either door without
     * spending or receiving.
     */
    @Pins("INV-SAT-08")
    @RedWitness(member = "TileSatelliteTerminal#tryContact",
            at = "dataSat.performAction(null, world, pos);", replacedBy = "",
            fails = "only an eligible satellite may transfer its data to the terminal", on = "2026-12-12")
    @RedWitness(member = "TileSatelliteTerminal#contactNow",
            at = "energy.extractEnergy(getPowerPerOperation(), false);", replacedBy = "",
            fails = "an asked contact the terminal can pay for costs its power", on = "2026-12-12")
    @RedWitness(member = "TileSatelliteTerminal#contactNow",
            at = "if (getUniversalEnergyStored() < getPowerPerOperation()) {", replacedBy = "if (Boolean.FALSE) {",
            fails = "a try the terminal cannot pay for receives nothing", on = "2026-12-12")
    @RedWitness(member = "TileEntityRFConsumer#update",
            at = "if(!world.isRemote) this.energy.extractEnergy(costPerOperationFe, false);", replacedBy = "",
            fails = "the terminal's own poll costs its power before it runs", on = "2026-12-12")
    @RedWitness(member = "TileEntityRFConsumer#update",
            at = "if(hasEnoughEnergy(costPerOperationFe)) {", replacedBy = "if(Boolean.TRUE) {",
            fails = "a poll the terminal cannot pay for must settle NO POWER", on = "2026-12-12")
    @RedWitness(member = "SatelliteData#performAction",
            at = "data.removeData(dataInv.addData(data.getData(), data.getDataType(), EnumFacing.DOWN, true), true);",
            replacedBy = "dataInv.addData(data.getData(), data.getDataType(), EnumFacing.DOWN, true);",
            fails = "a download must remove exactly the data accepted by the terminal", on = "2026-11-26")
    @Wait(shape = Wait.Shape.STIMULUS, at = "for (int region = 0; region < 8; region++)",
            why = "each iteration supplies a different eligibility input to an asked contact or the terminal's own poll;"
                    + " its completion is linked independently of the expected decision, with no early exit")
    @Test
    public void aDownloadRequiresADataSatelliteInRangeAndEnoughTerminalPower() throws Exception {
        int points = 37;
        int halo = 3;
        int stride = dev.stannismod.stellurgy.test.FixtureSite.PAD + 2 * halo + 1;
        // Headroom above one try's cost: with a chip in, the terminal keeps polling every 16 ticks and each
        // poll spends the same cost, so an asked contact's own spend is read as the delta between its two
        // records — never as an absolute store a background poll may already have drawn.
        int headroomTries = 60;
        for (int region = 0; region < 8; region++) {
            int condition = region % 4;
            boolean automatic = region >= 4;
            dev.stannismod.stellurgy.test.FixtureSite site = plot().siteAt(
                    halo + (region % 2) * stride, halo + (region / 2) * stride);
            String at = site.dim + " " + site.x + " " + site.y + " " + site.z;
            String x = Integer.toString(site.x);
            String y = Integer.toString(site.y);
            String z = Integer.toString(site.z);
            site.requireClear(command -> arrange(command).raw(), halo, 4, "an isolated terminal region");
            arrange("stellurgytest fill " + site.dim + " " + (site.x - halo) + " " + (site.y - 1) + " " + (site.z - halo)
                    + " " + (site.x + halo) + " " + (site.y - 1) + " " + (site.z + halo) + " minecraft:stone").requireOk();
            arrange("stellurgytest place " + at + " stellurgy:satelliteControlCenter").requireOk();
            standOnFloorTheClientHolds(site.x + 0.5, site.y, site.z + 2.5, 180, 0, "stand beside this region's terminal");
            int satelliteDim = condition == 2 ? 200 : site.dim;
            boolean dataSatellite = condition != 3;
            String satellite;
            if (condition == 2) {
                // The other world's satellite is asked only its range, a question the terminal
                // answers before it asks about an orbit, so the create verb's orbit-less satellite
                // serves that arm as it stands.
                satellite = arrange("stellurgytest satellite create " + satelliteDim + " "
                        + (dataSatellite ? "optical" : "solarEnergy") + " 0 0 100 1").text("id");
            } else {
                // Every other arm must get past the orbit gate, and the create verb never sets an
                // orbit: the satellite is released through the rocket's own deployment, the one
                // production path that does. Released equatorial at 10000 km it starts over
                // meridian 0, in sight of this plot's sites for about 1400 ticks before the drift
                // that then carries it past the horizon.
                Reply launch = arrange("stellurgytest satellite rocket-with " + site.dim + " " + (site.x + 2)
                        + " " + site.y + " " + (site.z + 2) + " 10000 0 "
                        + (dataSatellite ? 0 : 3) + " 0 data").requireOk();
                int rocket = launch.integer("rocketId");
                disposeOfRocketAtEnd(rocket);
                satellite = launch.text("satId");
                act("stellurgytest satellite deploy " + rocket).requireOk();
                scenario().requireArranged("the release must have put the satellite on an orbit: region " + region,
                        read("stellurgytest satellite place " + satellite).bool("hasOrbit"));
            }
            try {
                if (dataSatellite) {
                    scenario().requireArranged("the owned optical satellite must hold the input data",
                            arrange("stellurgytest satellite data-store " + satelliteDim + " " + satellite + " "
                                    + points + " DISTANCE").bool("accepted"));
                }
                // The chip's insertion is tried at once against an empty store, so it can only refuse; every
                // try this region reads afterwards is the one its own stimulus asked for.
                arrange("stellurgytest satellite-terminal load-chip " + at + " " + satellite).requireOk();
                openTerminalStatusAt(site, TileSatelliteTerminal.Outcome.NO_POWER,
                        "the chip's insertion is tried at once against the empty power store, so the"
                                + " screen opens on the power refusal");
                // No verb reads the terminal's price back, so the region asks one and reads the price
                // off the settled refusal: the connect button against the still-empty store spends
                // nothing, and the record the settled ask writes names what it would have charged.
                long priced = serverEvents().mark();
                bot().clickButtonById(0);
                Reply ask = Reply.of(serverEvents().awaitRecordWithFields(priced, "satellite_terminal_request",
                        "the refused connect ask must settle, naming its price", 200,
                        "x", x, "y", y, "z", z));
                int cost = ask.integer("powerPerOperation");
                scenario().requireArranged("a positive operation cost must separate the power boundary", cost > 0);
                // condition 1 parks the store below one try's cost; the other conditions hold headroom for
                // the background polls the chip keeps running.
                int supplied = condition == 1 ? cost - 1 : cost * headroomTries;
                long requested = serverEvents().mark();
                arrange("stellurgytest machine stored-energy " + at + " " + supplied).requireOk();
                int dataAfter;
                if (automatic) {
                    if (condition == 1) {
                        // A poll the store cannot pay for settles NO_POWER without running its body. The
                        // cadence is proved by two refusals, and the poll's own records are counted over
                        // that same window — the negative beside its positive.
                        String refusal = serverEvents().awaitRecordWithFields(requested, "terminal_try",
                                "a poll the terminal cannot pay for must settle NO POWER", 200,
                                "x", x, "y", y, "z", z, "outcome", "NO_POWER");
                        long cadence = serverEvents().mark();
                        serverEvents().awaitRecordWithFields(cadence, "terminal_try",
                                "the poll's cadence must keep refusing while it cannot pay", 200,
                                "x", x, "y", y, "z", z, "outcome", "NO_POWER");
                        assertEquals("a poll the terminal cannot pay for must not run its body: "
                                        + "no poll record of this terminal may exist while its cadence refuses: region " + region,
                                0, Events.recordsWhereAll(serverEvents().since(requested, "satellite_auto_started"),
                                        "x", x, "y", y, "z", z).size());
                        assertEquals("a poll the terminal cannot pay for must not run its body: "
                                        + "no finished poll record of this terminal either: region " + region,
                                0, Events.recordsWhereAll(serverEvents().since(requested, "satellite_auto_finished"),
                                        "x", x, "y", y, "z", z).size());
                        dataAfter = Reply.of(refusal).integer("terminalData");
                    } else {
                        Reply completed = Reply.of(serverEvents().awaitRecordWithFields(requested, "satellite_auto_finished",
                                "this terminal's own poll must finish", 200, "x", x, "y", y, "z", z));
                        java.util.List<String> starts = Events.recordsWhereAll(
                                serverEvents().since(requested, "satellite_auto_started"), "x", x,
                                "worldTick", completed.text("worldTick"));
                        scenario().requireArranged("one poll must expose its power input", starts.size() == 1);
                        Reply started = Reply.of(starts.get(0));
                        assertEquals("the terminal's own poll costs its power before it runs: region " + region,
                                supplied - cost, started.integer("energy"));
                        assertEquals("the poll's body spends nothing beyond its caller's charge: region " + region,
                                started.integer("energy"), completed.integer("energy"));
                        assertEquals("the first poll after the store was filled must meet an empty buffer: region " + region,
                                0, started.integer("data"));
                        dataAfter = completed.integer("data");
                    }
                } else {
                    bot().clickButtonById(0);
                    Reply completed = Reply.of(serverEvents().awaitRecordWithFields(requested, "satellite_terminal_request",
                            "this terminal's actual download attempt must finish", 200, "x", x, "y", y, "z", z));
                    java.util.List<String> starts = Events.recordsWhereAll(
                            serverEvents().since(requested, "satellite_terminal_request_started"), "x", x,
                            "worldTick", completed.text("worldTick"));
                    scenario().requireArranged("one actual request must expose its power input", starts.size() == 1);
                    Reply started = Reply.of(starts.get(0));
                    int spent = started.integer("energy") - completed.integer("energy");
                    if (condition == 1) {
                        assertEquals("an asked contact the terminal cannot pay for is refused without spending: region "
                                + region, 0, spent);
                    } else {
                        assertEquals("an asked contact the terminal can pay for costs its power: region " + region,
                                cost, spent);
                    }
                    dataAfter = completed.integer("data");
                }
                boolean accepted = condition == 0;
                if (condition == 1) {
                    assertEquals("a try the terminal cannot pay for receives nothing: region " + region, 0, dataAfter);
                } else {
                    assertEquals("only an eligible satellite may transfer its data to the terminal: region " + region,
                            accepted ? points : 0, dataAfter);
                }
                if (dataSatellite) {
                    assertEquals("a download must remove exactly the data accepted by the terminal",
                            accepted ? 0 : points, read("stellurgytest satellite data " + satelliteDim + " " + satellite).integer("data"));
                }
            } finally {
                bot().closeScreen();
                arrange("stellurgytest satellite set-dead " + satelliteDim + " " + satellite);
                // A chip left in a paid terminal keeps polling for the rest of the class, so the
                // store is drained to keep this region's terminal quiet behind its region.
                arrange("stellurgytest machine stored-energy " + at + " 0");
            }
        }
    }

    /**
     * Opens the terminal's screen and waits for the outcome of its last try, as the client copy the
     * screen draws from holds it. The wait matches the expected outcome, so a screen that opens on a
     * stale outcome does not satisfy it: the record it awaits is the opening's or the settled push's,
     * whichever carries that outcome. Placement and chip loading are arrangement.
     */
    private void openTerminalStatusAt(dev.stannismod.stellurgy.test.FixtureSite site,
            TileSatelliteTerminal.Outcome expected, String because) throws Exception {
        bot().closeScreen();
        long opened = clientEvents().mark();
        bot().interactBlock(site.x, site.y, site.z);
        clientEvents().awaitRecordWithFields(opened, "satellite_terminal_status", because, 200,
                "x", Integer.toString(site.x), "y", Integer.toString(site.y), "z", Integer.toString(site.z),
                "status", Integer.toString(expected.ordinal()));
    }

    @Override
    protected String subsystem() {
        return "satellite-client";
    }

    /**
     * A satellite the server adds to the dimension the client stands in is in the client's copy of that
     * dimension, under its own id, once the client has applied the server's {@code PacketSatellite}
     * (INV-NW-11).
     *
     * <p>Contract: this fails if production stops putting the satellite a {@code PacketSatellite} carries
     * into the client's galaxy, or puts it under another dimension.</p>
     *
     * <p>The server's own {@code DimensionProperties#addSatellite} broadcasts the packet; a probe only
     * builds the satellite it is handed ({@code satellite create}). The verdict is read where the client
     * applied the packet ({@code client_satellite_packet_applied}, written as
     * {@code PacketSatellite#executeClient} returns), not by a later read of the galaxy: a satellite the
     * client lacks also arrives with the dimension's periodic update, and a later read would answer for
     * whichever of the two came first.</p>
     *
     * <p>What it does not see: the periodic update's own path ({@code PacketSatellitesUpdate}); a satellite
     * of a dimension the client's galaxy does not hold; and a packet decoded before the client has a galaxy
     * at all, which no arrangement of this harness can time.</p>
     *
     * <p>Leaves nothing: the satellite is marked dead when the scenario ends, and the server's tick of its
     * dimension removes a dead ticking satellite — an optical one ticks.</p>
     */
    @Pins("INV-NW-11")
    @RedWitness(member = "PacketSatellite#executeClient", at = "prop.addSatellite(satellite);", replacedBy = "",
            fails = "the dimension the server added it to, and only that one, must hold it in the client's galaxy",
            on = "2026-10-17")
    @Test
    public void aSatelliteTheServerAddsIsInTheClientsCopyOfItsWorld() throws Exception {
        // A type production registers (Stellurgy's registerSatellite("optical", SatelliteOptical.class)), and
        // one that ticks (SatelliteBase#canTick), so marking it dead is enough for the server to remove it.
        final String type = "optical";
        // The deadline of one server-to-client packet being applied on the client's game thread. Expiry means
        // the packet was never applied, which the failure says; it is no verdict.
        final int appliedBudgetTicks = 200;
        final int dim = plot().dim;

        scenario().arranging("the server adds an optical satellite to the dimension the client stands in");
        long mark = clientEvents().mark();
        Reply created = arrange("stellurgytest satellite create " + dim + " " + type);
        scenario().requireArranged("the server must add the satellite: " + created,
                created.has("id") && created.integer("dim") == dim);
        String id = created.text("id");
        try {
            scenario().asserting("the client's galaxy holds the satellite, in its dimension, once the packet ran");
            String applied = clientEvents().awaitRecordWithField(mark, "client_satellite_packet_applied",
                    "satellite", id, "the client must apply the satellite packet the server broadcast",
                    appliedBudgetTicks);
            assertEquals("once the client applied the packet carrying satellite " + id + ", the dimension the"
                            + " server added it to, and only that one, must hold it in the client's galaxy; the"
                            + " record of that moment: " + applied,
                    java.util.Arrays.toString(new int[]{dim}),
                    java.util.Arrays.toString(Reply.of(applied).intArray("heldIn")));
        } finally {
            Reply dead = arrange("stellurgytest satellite set-dead " + dim + " " + id);
            scenario().requireArranged("the scenario's satellite must be marked dead: " + dead, dead.ok());
        }
    }

    /**
     * INV-SAT-17: a player's right-click on a satellite standing in its live cell opens the builder's part
     * panel on it, and a power part put into that panel raises the satellite's generation by the part's own.
     *
     * <p>The satellite is released by the production deploy from a rocket a probe arranged, its cell is held
     * live, and the player is put beside its point on a block laid for him — a cell is a void. The click is
     * the real use key, aimed by the client's own look at the satellite's centre; the part is moved by the
     * container's own slot clicks. The generations are the parts' registered ones — the small panel 4, the
     * large 40 — inputs of the experiment, so the swap must leave 44.</p>
     *
     * <p>What it does not see: the render (how the parts face), which is appearance; the primary function's
     * slot, which the panel shows and refuses; the attitude the client is sent.</p>
     */
    @Pins("INV-SAT-17")
    @RedWitness(verdict = "opens", member = "EntitySatellite#processInitialInteract",
            at = "player.openGui(Stellurgy.instance, GuiHandler.guiId.MODULAR.ordinal(), world, getEntityId(), -1, 0);",
            replacedBy = "", fails = "the right-click must open the satellite's panel", on = "2026-10-21")
    @RedWitness(verdict = "takes effect", member = "OrbitalPartsInventory#store",
            at = "satellite.setProperties(chassis);", replacedBy = "",
            fails = "INV-SAT-17: the swapped part did not take effect", on = "2026-10-21")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "bot().waitWorldTicks(1);",
            why = "one client tick is the dose by construction: the client re-picks its crosshair at the start"
                    + " of each tick, so the look set before it is the one picked after it; no record names a pick")
    @Wait(shape = Wait.Shape.STIMULUS, at = "advanceServerAndClient(useKeyHeldTicks);",
            why = "the use key is held for a few ticks so the client's keybind poll sees its press edge; the"
                    + " verdict is linked on the server's container record after it")
    @Test
    public void aClickOpensTheSatellitesPanelAndASwappedPartTakesEffect() throws Exception {
        // itemSatellitePrimaryFunction 1 (composition) with itemSatellitePowerSource 0 (the small panel).
        final int composition = 1;
        final int smallPanel = 0;
        // The parts' registered generations (Stellurgy's registerSatelliteProperty): 4 and 40 RF/t.
        final int smallPanelGeneration = 4;
        final int largePanelGeneration = 40;
        // Deadlines for one discrete hand-off each: a respawn, a chunk's satellite standing up, a container
        // opening, a packet applied. Expiry says the thing never happened.
        final int linkBudgetTicks = 200;
        // How long the use key is held: a press edge must be seen by the client's keybind poll.
        final int useKeyHeldTicks = 4;
        // The player stands two blocks along +Z from the satellite, which stands with its feet at its point.
        final double standOff = 2d;
        final double eyeHeight = 1.62d;
        // The floor is laid ON the point plane and the player stands on it, one block above the
        // satellite's feet. Under the point plane is not a place a floor can go: this scenario's point
        // sits at world y 0 (the orbit's standing offset has no spin-axis component - the cell Y of the
        // point is 0 in every run), the build height starts at y 0, and a fill below it is refused
        // position by position while the fill verb still answers ok - an arrangement with no floor,
        // weightless until the cell's captured law (C24 BODY-19) asks the player to stand on one.
        final int standAbovePoint = 1;

        scenario().arranging("a satellite released and standing in its live cell, the player beside it");
        dev.stannismod.stellurgy.test.FixtureSite site = site();
        site.requireClear(c -> arrange(c).raw(), 1, 3, "a rocket holding a guidance computer and one satellite hatch");
        Reply rocket = arrange("stellurgytest satellite rocket-with " + site.dim + " " + site.x + " " + site.y + " "
                + site.z + " line 51.6 " + composition + " " + smallPanel).requireOk("arranging the rocket");
        long satId = rocket.longInteger("satId");
        act("stellurgytest satellite deploy " + rocket.integer("rocketId")).requireOk("deploying the hatch");
        // Removed now, while its chunk is still loaded: the player is about to leave this world, and an
        // unloaded rocket can no longer be named by its entity id.
        dev.stannismod.stellurgy.test.Disposal.rocket(c -> arrange(c).raw(), rocket.integer("rocketId"));
        Reply placed = read("stellurgytest satellite place " + satId);
        scenario().requireArranged("the satellite must be released with a point: " + placed,
                placed.bool("present") && placed.has("point"));
        Reply point = Reply.of(placed.object("point"));
        scenario().requireArranged("its cell must be galactic to be held by its sectors: " + point,
                point.text("cell").indexOf('.') < 0);
        int x = point.integer("x");
        int y = point.integer("y");
        int z = point.integer("z");
        Reply occupied = arrange("stellurgytest space occupy " + point.longInteger("sx") + " "
                + point.longInteger("sy") + " " + point.longInteger("sz")).requireOk("holding the cell live");
        int slotDim = occupied.integer("slotDim");
        try {
            Reply floor = arrange("stellurgytest fill " + slotDim + " " + (x - 1) + " " + y + " " + (z + 1) + " " + x + " "
                    + y + " " + (z + 2) + " minecraft:stone").requireOk("a block for the player to stand on");
            // The floor is load-bearing — the player stands on it for the whole scenario — so the
            // fill's own placed count is checked against the region's volume: a fill over a region
            // the world could not hold once answered ok here and left the player over no floor.
            final int floorVolume = 2 * 1 * 2; // (x-1..x) by (y..y) by (z+1..z+2)
            scenario().requireArranged("the standing floor must be laid in full, not merely accepted: " + floor.raw(),
                    floor.integer("placed") == floorVolume);
            emptyTheHandOnClient("the hand must hold only the part about to be given");
            String bot = PlayerState.botName(c -> read(c).raw());
            Events server = serverEvents();
            long serverMark = server.mark();
            long clientMark = clientEvents().mark();
            arrange("stellurgytest space enter " + bot + " " + slotDim + " " + x + " " + (y + standAbovePoint) + " "
                    + (z + standOff)).requireOk("putting the player beside the satellite");
            awaitClientDim(clientMark, slotDim, "the player must arrive in the satellite's cell");
            // The placement packet sets the look as well as the position: aiming before the client has
            // applied it lets it overwrite the aim.
            awaitClientPlacedNear(clientMark, x, z + standOff, "the player must stand beside the satellite");
            server.awaitRecordWithFields(serverMark, "entity_joined_world",
                    "the satellite must stand up once the player's arrival loads its chunk", linkBudgetTicks,
                    "cls", "EntitySatellite", "dim", String.valueOf(slotDim));
            // The crosshair can only meet what the client holds: the server's entity reaches it with the tracker.
            clientEvents().awaitRecordWithFields(clientMark, "entity_joined_world",
                    "the client must be sent the satellite before it can be aimed at", linkBudgetTicks,
                    "cls", "EntitySatellite", "dim", String.valueOf(slotDim));
            arrange("give " + bot + " stellurgy:satellitePowerSource 1 1");

            // Aimed by the server's own position-look write: a correction the server sends later carries the
            // rotation it holds, which is this one, where a look set on the client alone would be overwritten.
            float pitch = (float) Math.toDegrees(Math.atan2(standAbovePoint + eyeHeight - 0.5d, standOff));
            long beforeAim = clientEvents().mark();
            arrange("tp " + bot + " " + x + " " + (y + standAbovePoint) + " " + (z + standOff) + " 180 " + pitch);
            awaitClientLookApplied(beforeAim, "the client must apply the aim at the satellite");
            // The client picks what its crosshair is on at the start of each of its own ticks, so the
            // look applied just now is picked one client tick later and not before.
            bot().waitWorldTicks(1);
            JsonObject aim = bot().reportMouseOver();
            scenario().requireArranged("the crosshair must be on the satellite before the click: " + aim,
                    aim.has("typeOfHit") && "ENTITY".equals(aim.get("typeOfHit").getAsString()));

            scenario().asserting("the right-click opens the satellite's panel");
            long beforeClick = server.mark();
            bot().input().setKey(-99, true);
            advanceServerAndClient(useKeyHeldTicks);
            bot().input().setKey(-99, false);
            server.awaitRecordWithFields(beforeClick, "container_opened",
                    "the right-click must open the satellite's panel", linkBudgetTicks,
                    "who", bot, "container", "ContainerModular");

            scenario().asserting("a large panel put into the panel raises the satellite's generation");
            JsonObject slots = bot().reportSlots();
            int from = -1;
            int to = -1;
            for (com.google.gson.JsonElement e : slots.getAsJsonArray("slots")) {
                JsonObject slot = e.getAsJsonObject();
                boolean ofPlayer = slot.get("playerSlot").getAsBoolean();
                boolean filled = slot.get("hasStack").getAsBoolean();
                if (ofPlayer && filled && slot.get("item").getAsString().equalsIgnoreCase("stellurgy:satellitePowerSource")) {
                    from = slot.get("slot").getAsInt();
                } else if (!ofPlayer && !filled && to < 0 && slot.get("slot").getAsInt() > 0) {
                    to = slot.get("slot").getAsInt();
                }
            }
            scenario().requireArranged("the panel must show an empty part slot and the player's large panel: "
                    + slots, from >= 0 && to >= 0);
            long beforeSwap = clientEvents().mark();
            bot().clickSlot(from, 0, "PICKUP");
            bot().clickSlot(to, 0, "PICKUP");
            clientEvents().awaitRecordWithField(beforeSwap, "client_satellite_packet_applied", "satellite",
                    String.valueOf(satId), "the swapped part must be sent to the client as the satellite's new make-up",
                    linkBudgetTicks);
            Reply after = read("stellurgytest satellite place " + satId);
            assertEquals("INV-SAT-17: the swapped part did not take effect: " + after,
                    smallPanelGeneration + largePanelGeneration, after.integer("powerGeneration"));
        } finally {
            bot().closeScreen();
            arrange("stellurgytest space release " + point.longInteger("sx") + " " + point.longInteger("sy") + " "
                    + point.longInteger("sz"));
            Reply left = read("stellurgytest satellite place " + satId);
            if (left.bool("present")) {
                arrange("stellurgytest satellite set-dead " + left.integer("dim") + " " + satId);
            }
        }
    }

    /**
     * A satellite sync packet whose type the client cannot resolve is dropped, and the client stays
     * in the world.
     *
     * <p>{@code PacketSatellite.executeClient} calls {@code SatelliteRegistry.createFromNBT}; for a type
     * the client's registry does not know (a join with a different mod set) {@code getNewSatellite}
     * answers null, and the NPE used to escape the packet handler and disconnect the client. Now
     * {@code createFromNBT} answers null and {@code executeClient} skips it.</p>
     *
     * <p>The absence is only worth as much as the presence beside it: the client's own registry lookup
     * of the bogus type, coming back unresolved, is asserted FIRST — "the client did not disconnect" is
     * also satisfied by a packet that never arrived. Then the disconnects are COUNTED over the window,
     * because a disconnect and a reconnect between two samples read as a client that never left.</p>
     */
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndAllClientTicks(settleTicks);",
            why = "a disconnect is the event that must NOT happen, so there is no record to link on; the pre-fix"
                    + " NPE disconnected a tick or two after the decode, well inside this window. The client"
                    + " half counts every tick, world or not: a disconnect is exactly what would take the world"
                    + " away.")
    public void unknownSatelliteTypeOnWireDoesNotCrashClient() throws Exception {
        // The type the probe puts on the wire when none is given — nothing is registered under it.
        final String bogusType = "stellurgy:unregistered.satellite.type.repro";
        // A deadline for one packet's round trip and decode.
        final int decodeBudgetTicks = 120;
        // How long the connection is watched AFTER the decode: the pre-fix NPE escaped on the netty
        // thread and the disconnect followed the decode by a tick or two. A window, not a search.
        final int settleTicks = 60;

        scenario().asserting("an unresolvable satellite type on the wire is dropped by the client");
        long clientMark = clientEvents().mark();
        String announce = act("stellurgytest satellite announce-unknown 0").raw();
        assertTrue("announce-unknown probe must succeed: " + announce, Reply.of(announce).ok());

        // BOTH fields on ONE record: the type alone is satisfied by a lookup that RESOLVED, the
        // outcome alone by any other type failing to resolve.
        clientEvents().awaitMatching(clientMark, "satellite_nbt_resolved",
                reply -> Events.anyRecordHasAll(reply, "dataType", bogusType, "resolved", "false"),
                "carrying dataType = " + bogusType + " and resolved = false",
                "an unknown satellite type must be LOOKED UP on the client and come back"
                        + " unresolved — that is the branch readClient must then drop",
                decodeBudgetTicks);

        advanceServerAndAllClientTicks(settleTicks);

        // SILENCE-IS-THE-ANSWER: the disconnect seam runs only on a disconnect, so no instrument check
        // can apply to it; the log is proved listening by the mark (it refuses an unarmed log) and by
        // the mixin-recorded lookup above landing in this same log inside this same window.
        String disconnects = clientEvents().since(clientMark, "client_disconnected");
        assertEquals("an unknown satellite type on the wire must NOT disconnect the client:"
                        + " PacketSatellite.executeClient skips the null createFromNBT answers for it. The"
                        + " client recorded a disconnection: " + disconnects,
                0, Events.records(disconnects).size());

        JsonObject end = bot().reportState();
        String screen = end.has("screen") ? end.get("screen").getAsString() : "";
        assertTrue("the client left the world after the unknown-type packet: " + end,
                end.get("worldReady").getAsBoolean() && !screen.toLowerCase().contains("disconnect"));
    }

    /**
     * A satellite whose chassis no longer resolves is not deployed silently: the pilot is told.
     *
     * <p>On orbit reach {@code EntityRocket.unpackSatellites} deploys each hatch; a chassis whose
     * {@code getSatellite()} is null and is not a station fell through every branch with no feedback.
     * A rocket reaching orbit with such a chassis is not producible in one config, so the
     * {@code satellite deploy-unresolved} probe seats THIS client on a rocket and calls the public
     * {@code EntityRocket.deploySatelliteFromHatch} with a bare chassis.</p>
     *
     * <p>Two links, one per side, and they fail differently: production choosing to send the notice
     * ({@code chat_message_sent}, carrying the key it chose) and the pilot's client being handed the
     * resolved line ({@code client_chat_received}). A notice composed and never delivered, and one
     * never composed, are different defects.</p>
     */
    @Test
    public void unresolvedSatelliteDeployNotifiesPilot() throws Exception {
        // The message production commits to when a hatch's type no longer resolves.
        final String deployFailedKey = "msg.rocket.satelliteDeployFailed";
        // What the pilot reads once the client resolved the key (en_us: "A satellite could not be
        // deployed: its type is no longer available…").
        final String deployFailedText = "could not be deployed";
        // A deadline for two discrete hand-offs — compose, send, decode, display.
        final int messageBudgetTicks = 100;

        scenario().asserting("a deploy that cannot resolve its satellite tells the pilot");
        // markInstrumented: the server link is recorded by a test-only MIXIN, so an empty log has a
        // second silent cause — the mixin never woven — and both must be ruled out.
        Events events = serverEvents();
        long serverMark = events.markInstrumented();
        long clientMark = clientEvents().mark();
        try {
            String resp = act("stellurgytest satellite deploy-unresolved").raw();
            assertTrue("deploy-unresolved probe must succeed: " + resp, Reply.of(resp).ok());
            disposeOfRocketAtEnd(Reply.of("stellurgytest satellite deploy-unresolved", resp).integer("rocketId"));
            assertTrue("the probe must have mounted the pilot: " + resp, Reply.of(resp).bool("mounted"));

            // Carrying the key, not the type alone: any other message in the window would satisfy a
            // type-only wait.
            events.awaitField(serverMark, "chat_message_sent", "key", deployFailedKey,
                    "an unresolvable satellite chassis must make the rocket TELL its pilot rather than"
                            + " fail silently", messageBudgetTicks);
            // A substring of the `text` FIELD: the line the player sees is assembled by the game, so
            // pinning the whole string would pin the formatting.
            clientEvents().awaitMatching(clientMark, "client_chat_received",
                    reply -> Events.anyRecordFieldContains(reply, "text", deployFailedText),
                    "whose text carries \"" + deployFailedText + "\"",
                    "the notice production sent must reach the pilot's chat as readable text",
                    messageBudgetTicks);
        } finally {
            arrange("stellurgytest player dismount");
        }
    }

    /**
     * The copy of a satellite terminal the client draws both pages from holds, after the server's update for
     * a contact, what the server's terminal held when it sent that update (`satellite` MECH-SAT-32, the
     * client half).
     *
     * <p>Contract: this fails if the update the server sends for a terminal stops carrying the terminal's
     * outcome, its last contact or its rows to the client watching it.</p>
     *
     * <p>Joint, read at both ends: {@code terminal_update_sent} is the server's terminal as vanilla builds
     * its update packet ({@code PlayerChunkMapEntry#sendBlockEntity}), read off the terminal and not the
     * packet; {@code terminal_copy_applied} is the client's copy as {@code onDataPacket} returns. The two are
     * paired by order: both marks are taken before the terminal exists, its plot is this scenario's own, and
     * one connection carries one watcher's updates in the order they were sent — so the n-th update sent
     * for this place is the n-th applied. A production chip insertion makes the contact; the satellite is
     * released over the terminal by the production deploy from a rocket a probe arranged.</p>
     *
     * <p>What it does not see: the text the two pages draw from the copy; the copy a client takes from a
     * whole chunk (the update TAG); a contact that brought rows, unless the first one did — a satellite
     * released a moment ago has gathered little.</p>
     *
     * <p>Leaves: the terminal block in its plot; the rocket, disposed of by its id when the scenario ends;
     * the satellite, marked dead in the {@code finally}.</p>
     */
    @Pins("MECH-SAT-32")
    @RedWitness(member = "TileSatelliteTerminal#getUpdatePacket",
            at = "return new SPacketUpdateTileEntity(pos, 0, getUpdateTag());",
            replacedBy = "return new SPacketUpdateTileEntity(pos, 0, new NBTTagCompound());",
            fails = "MECH-SAT-32: the client's copy", on = "2026-10-22")
    @Test
    public void theTerminalsCopyOnTheClientIsWhatTheServerSentForIt() throws Exception {
        // Deadline of the first contact's update being sent: the chip is tried as it goes in, and the update
        // leaves with the next pass of the chunk map. Expiry means no contact was made — the arrangement's
        // failure, said so below; it is no verdict.
        final int contactSentBudgetTicks = 200;
        // Deadline of the sent updates being applied on the client: one server-to-client packet each.
        final int appliedBudgetTicks = 200;
        final int dim = plot().dim;
        scenario().requireArranged("the plot must be on Earth, the world the satellite is released over: dim "
                + dim, dim == 0);
        final int[] pad = {site().x, site().y, site().z};
        final int[] at = {site().x + 3, site().y, site().z};
        final String x = String.valueOf(at[0]), y = String.valueOf(at[1]), z = String.valueOf(at[2]);
        final String place = dim + " " + at[0] + " " + at[1] + " " + at[2];

        Events server = serverEvents();
        Events client = clientEvents();
        long serverMark = server.markInstrumented();
        long clientMark = client.mark();
        long satId = -1L;
        try {
            scenario().arranging("a powered terminal beside the player, and a satellite released over it");
            Reply placed = arrange("stellurgytest place " + place + " stellurgy:satelliteControlCenter");
            scenario().requireArranged("the terminal must be placed: " + placed.raw(), placed.bool("placed"));
            arrange("stellurgytest energy inject " + place + " 5000").requireOk("power");
            Reply rocket = arrange("stellurgytest satellite rocket-with 0 " + pad[0] + " " + pad[1] + " " + pad[2]
                    + " line 0 0 0 data").requireOk("rocket-with");
            disposeOfRocketAtEnd(rocket.integer("rocketId"));
            satId = rocket.longInteger("satId");
            act("stellurgytest satellite deploy " + rocket.integer("rocketId")).requireOk("deploy");
            Reply orbit = read("stellurgytest satellite place " + satId);
            scenario().requireArranged("the deploy must put the satellite on an orbit: " + orbit.raw(),
                    orbit.bool("hasOrbit"));

            scenario().arranging("the chip goes into the terminal, which tries the satellite at once");
            arrange("stellurgytest satellite-terminal load-chip " + place + " " + satId).requireOk("load chip");

            scenario().measuring("the update the server sent for the contact, and the copy the client applied");
            String sentReply = server.awaitMatching(serverMark, "terminal_update_sent",
                    r -> firstContact(Events.recordsWhereAll(r, "dim", String.valueOf(dim), "x", x, "y", y, "z", z)) >= 0,
                    "an update for this terminal carrying a contact", "the update sent for the chip's first contact",
                    contactSentBudgetTicks);
            List<String> sent = Events.recordsWhereAll(sentReply, "dim", String.valueOf(dim), "x", x, "y", y, "z", z);
            int n = firstContact(sent);
            String appliedReply = client.awaitMatching(clientMark, "terminal_copy_applied",
                    r -> Events.recordsWhereAll(r, "x", x, "y", y, "z", z).size() > n,
                    "the " + (n + 1) + " updates sent for this terminal applied",
                    "the client applying the updates the server sent for this terminal", appliedBudgetTicks);
            Events.assertInstrumentRan(appliedReply, "terminal_copy_applied", "the client's copy must be observed");
            String copy = Events.recordsWhereAll(appliedReply, "x", x, "y", y, "z", z).get(n);
            String from = sent.get(n);

            assertEquals("MECH-SAT-32: the client's copy — outcome; sent " + from + " | applied " + copy,
                    Events.text(from, "outcome"), Events.text(copy, "outcome"));
            for (String field : new String[]{"received", "lostAboard", "partsFailed", "readings", "missed",
                    "powerPerTick", "aboard", "capacity", "terminalData", "rows", "rowsDigest"}) {
                assertEquals("MECH-SAT-32: the client's copy — " + field + "; sent " + from + " | applied " + copy,
                        Events.number(from, field), Events.number(copy, field), 0d);
            }
        } finally {
            if (satId >= 0) {
                arrange("stellurgytest satellite set-dead 0 " + satId);
            }
        }
    }

    /** The index of the first record that shows a contact — the satellite in sight and answering — or -1. */
    private static int firstContact(List<String> records) {
        for (int i = 0; i < records.size(); i++) {
            String outcome = Events.text(records.get(i), "outcome");
            if ("RECEIVED".equals(outcome) || "NOTHING_NEW".equals(outcome)) {
                return i;
            }
        }
        return -1;
    }


    /**
     * MECH-SAT-35: physical part servicing through the open satellite container on the client clears the
     * differential protective latch without erasing pre-swap entries and, once range admits the residual again,
     * differential recording resumes on new segments. Latch clear trigger under test is server store on real
     * part change from container slot clicks (never a probe repair verb or direct latch call). Differential
     * range base is held at 0 during the clicks and settle windows so newly cleared state cannot re-trip before
     * being read, then raised wide for the resume window.
     *
     * <p>What this does not see: range module count raising the limit (server orbit range test), pure latch
     * stream semantics (unit latch law), pixel colours of the panel, and readout row display (terminal tests).</p>
     */
    @Pins("MECH-SAT-35")
    @RedWitness(member = "OrbitalPartsInventory#store",
                note = "In OrbitalPartsInventory.store, omit clearing the protective latch when changed parts are stored.",
                fails = "servicing in parts panel clears latch and resumes diff",
                on = "2026-12-25")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(preLatchTicks);",
            why = "server ticks after advancing space clock by four segment lengths let production bringUpToNow take those segments and latch on overrange before servicing")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "bot().waitWorldTicks(1);",
            why = "client and server ticks after the aim is applied let the client crosshair picker select the satellite entity before the use key press")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(useKeyHeldTicks);",
            why = "use key held over several client and server ticks so the right-click through the input loop reaches the entity and opens its container")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(fromClickSettleTicks);",
            why = "server ticks after the first slot click let the click packet execute on the server container and write the part change through store")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(swapSettleTicks);",
            why = "server ticks after placing the stack into its target slot let the second click execute on store; base range is zero so latch cannot re-trip")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(resumeTicks);",
            why = "server ticks after raising range and advancing space clock let production take new segments after servicing; differential counts are read after the window")
    @Test
    public void physicalServicingInSatelliteContainerClearsOverrangeLatchAndResumesDifferential() throws Exception {
        String failsServicing = "servicing in parts panel clears latch and resumes diff";
        long satId = Long.MIN_VALUE;
        Reply point = null;
        int slotDim = -1;
        boolean liveCell = false;
        try {
            scenario().arranging("a released dosimeter satellite standing in a live cell beside the player");
            dev.stannismod.stellurgy.test.FixtureSite site = site();
            site.requireClear(c -> arrange(c).raw(), 1, 3, "rocket fixture and standing floor");
            Reply rocket = arrange("stellurgytest satellite rocket-with " + site.dim + " " + site.x + " "
                    + site.y + " " + site.z + " 10000 51.6 7 1 battery").requireOk("arranging dosimeter rocket");
            satId = rocket.longInteger("satId");
            act("stellurgytest satellite deploy " + rocket.integer("rocketId")).requireOk("deploying satellite");
            dev.stannismod.stellurgy.test.Disposal.rocket(c -> arrange(c).raw(), rocket.integer("rocketId"));
            Reply placed = read("stellurgytest satellite place " + satId);
            scenario().requireArranged("satellite released onto an orbit with a standing point: " + placed.raw(),
                    placed.bool("present") && placed.bool("hasOrbit")
                            && !"null".equals(placed.object("point")));
            point = Reply.of(placed.object("point"));
            String cell = point.text("cell");
            scenario().requireArranged("standing cell is a galactic cell: " + cell, cell.indexOf('.') < 0);
            long serverPlaceMark = serverEvents().mark();
            long clientPlaceMark = clientEvents().mark();
            Reply occupied = arrange("stellurgytest space occupy " + point.longInteger("sx") + " "
                    + point.longInteger("sy") + " " + point.longInteger("sz")).requireOk("holding cell live");
            slotDim = occupied.integer("slotDim");
            liveCell = true;
            int px = point.integer("x");
            int py = point.integer("y");
            int pz = point.integer("z");
            arrange("stellurgytest chunk forceload " + slotDim + " " + (px >> 4) + " " + (pz >> 4))
                    .requireOk("forcing satellite chunk");
            Reply floor = arrange("stellurgytest fill " + slotDim + " " + (px - 2) + " " + py + " " + (pz - 2)
                    + " " + (px + 2) + " " + py + " " + (pz + 3) + " minecraft:stone").requireOk("standing floor");
            final int floorVolume = 5 * 1 * 6;
            scenario().requireArranged("floor placed in full: " + floor.raw(),
                    floor.integer("placed") == floorVolume);

            String bot = PlayerState.botName(c -> read(c).raw());
            arrange("stellurgytest space enter " + bot + " " + slotDim + " " + px + " " + (py + 1) + " " + (pz + 2))
                    .requireOk("moving player into satellite cell beside satellite");
            awaitClientDim(clientPlaceMark, slotDim, "client must apply transfer into satellite cell");
            awaitClientPlacedNear(clientPlaceMark, px, pz + 2, "client must apply placement beside satellite");
            serverEvents().awaitRecordWithFields(serverPlaceMark, "entity_joined_world",
                    "satellite entity must stand in the loaded slot world", 200,
                    "cls", "EntitySatellite", "dim", String.valueOf(slotDim));
            clientEvents().awaitRecordWithFields(clientPlaceMark, "entity_joined_world",
                    "client must receive the satellite entity before aiming at it", 200,
                    "cls", "EntitySatellite", "dim", String.valueOf(slotDim));

            setTrackedConfig("satelliteDifferentialBaseRangeS2", "1.0e-30");
            setTrackedConfig("satelliteDifferentialRangePerModuleS2", "0.0");
            setTrackedConfig("satelliteRadiationWear", "false");
            setTrackedConfig("satelliteRadiationWearScale", "0.0");
            arrange("stellurgytest satellite force-charge " + placed.integer("dim") + " " + satId + " 10000")
                    .requireOk("charging satellite battery before latch");
            long step = read("stellurgytest satellite life " + satId).longInteger("segmentTicks");
            scenario().requireArranged("segment length readable and positive", step > 0L);
            long clockPre = read("stellurgytest space clock").longInteger("spaceClock");
            arrange("stellurgytest space set-clock " + (clockPre + 4L * step))
                    .requireOk("advancing space clock by four segments before latch");
            int preLatchTicks = 60;
            advanceServerAndClient(preLatchTicks);
            Reply lifeBefore = read("stellurgytest satellite life " + satId);
            long diffBeforeSwap = lifeBefore.longInteger("differentialRecorded");
            assertTrue(failsServicing, lifeBefore.bool("differentialTripped") && diffBeforeSwap >= 1L);

            setTrackedConfig("satelliteDifferentialBaseRangeS2", "0.0");
            Reply near = read("stellurgytest entity near " + slotDim + " " + px + " " + (py + 2) + " " + pz
                    + " 64 EntitySatellite").requireOk("reading live satellite entity position");
            Reply[] nearList = near.elements("entities");
            scenario().requireArranged("one live satellite entity near point: " + near.raw(),
                    nearList != null && nearList.length >= 1);
            double eX = nearList[0].number("x"), eY = nearList[0].number("y"), eZ = nearList[0].number("z");
            int satEntityId = nearList[0].integer("id");
            int fx = (int) Math.floor(eX), fz = (int) Math.floor(eZ);
            int fy = Math.max(0, (int) Math.floor(eY));
            arrange("stellurgytest fill " + slotDim + " " + (fx - 2) + " " + fy + " " + fz
                    + " " + (fx + 2) + " " + (fy + 2) + " " + (fz + 3) + " minecraft:air").requireOk("clear aim corridor");
            arrange("stellurgytest fill " + slotDim + " " + (fx - 1) + " " + fy + " " + (fz + 4)
                    + " " + (fx + 1) + " " + fy + " " + (fz + 6) + " minecraft:stone").requireOk("aim standing platform");
            emptyTheHandOnClient("the hand must be empty before aiming at the satellite");
            double standX = eX, standY = fy + 1.0d, standZ = fz + 4.5d;
            double eyeY = standY + 1.62d;
            double dx = eX - standX, dy = (eY + 0.5d) - eyeY, dz = eZ - standZ;
            float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
            float pitch = (float) Math.toDegrees(Math.atan2(-dy, Math.sqrt(dx * dx + dz * dz)));
            standOnFloorTheClientHolds(standX, standY, standZ, yaw, pitch, "stand on floor aiming at satellite");
            bot().waitWorldTicks(1);
            JsonObject aim = bot().reportMouseOver();
            scenario().requireArranged("crosshair must be on satellite entity before use key: " + aim.toString(),
                    aim.has("typeOfHit") && "ENTITY".equals(aim.get("typeOfHit").getAsString())
                            && aim.get("entityId").getAsInt() == satEntityId);

            long serverOpenMark = serverEvents().mark();
            long clientOpenMark = clientEvents().mark();
            int useKeyHeldTicks = 4;
            bot().input().setKey(-99, true);
            advanceServerAndClient(useKeyHeldTicks);
            bot().input().setKey(-99, false);
            serverEvents().awaitRecordWithFields(serverOpenMark, "container_opened",
                    "right-click must open satellite parts container on server", 200,
                    "who", bot, "container", "ContainerModular");
            clientEvents().awaitRecordWithField(clientOpenMark, "client_gui_opened", "gui", "GuiModular",
                    "satellite parts GUI opens on client", 200);

            JsonObject slots = bot().reportSlots();
            int fromSlot = -1;
            int toSlot = -1;
            for (com.google.gson.JsonElement e : slots.getAsJsonArray("slots")) {
                JsonObject slot = e.getAsJsonObject();
                if (!slot.get("playerSlot").getAsBoolean()) {
                    int index = slot.get("index").getAsInt();
                    if (index == 1) {
                        fromSlot = slot.get("slot").getAsInt();
                    } else if (index == 3 && !slot.get("hasStack").getAsBoolean()) {
                        toSlot = slot.get("slot").getAsInt();
                    }
                }
            }
            scenario().requireArranged("slot 1 must exist and slot 3 must be an empty chassis slot: " + slots.toString(),
                    fromSlot >= 0 && toSlot >= 0);

            long packetMark = clientEvents().mark();
            bot().input().clickSlotAt(fromSlot, 0);
            int fromClickSettleTicks = 20;
            advanceServerAndClient(fromClickSettleTicks);
            bot().input().clickSlotAt(toSlot, 0);
            int swapSettleTicks = 20;
            advanceServerAndClient(swapSettleTicks);
            clientEvents().awaitRecordWithField(packetMark, "client_satellite_packet_applied", "satellite",
                    String.valueOf(satId), "a satellite packet for the serviced satellite reaches the client", 200);

            Reply lifeAfterSwap = read("stellurgytest satellite life " + satId);
            boolean slot3HasPower = false;
            boolean slot1HasPower = false;
            for (Reply part : lifeAfterSwap.elements("parts")) {
                int partSlot = part.integer("slot");
                boolean isPower = part.text("item").equalsIgnoreCase("stellurgy:satellitepowersource");
                if (partSlot == 3 && isPower) {
                    slot3HasPower = true;
                }
                if (partSlot == 1 && isPower) {
                    slot1HasPower = true;
                }
            }
            assertTrue(failsServicing, slot3HasPower && !slot1HasPower);
            assertTrue(failsServicing, !lifeAfterSwap.bool("differentialTripped"));
            assertEquals(failsServicing, diffBeforeSwap, lifeAfterSwap.longInteger("differentialRecorded"));

            setTrackedConfig("satelliteDifferentialBaseRangeS2", "1.0e6");
            arrange("stellurgytest satellite force-charge " + placed.integer("dim") + " " + satId + " 10000")
                    .requireOk("charging battery before resume");
            long clockRes = read("stellurgytest space clock").longInteger("spaceClock");
            arrange("stellurgytest space set-clock " + (clockRes + 4L * step))
                    .requireOk("advancing space clock by four segments after servicing");
            int resumeTicks = 80;
            advanceServerAndClient(resumeTicks);
            Reply lifeResumed = read("stellurgytest satellite life " + satId);
            assertTrue(failsServicing, lifeResumed.longInteger("differentialRecorded") > diffBeforeSwap);
            assertTrue(failsServicing, !lifeResumed.bool("differentialTripped") && lifeResumed.bool("functioning"));
        } finally {
            try {
                bot().input().setKey(-99, false);
            } catch (Exception ignored) {
            }
            try {
                bot().closeScreen();
            } catch (Exception ignored) {
            }
            restoreW3Config();
            if (point != null && liveCell) {
                try {
                    arrange("stellurgytest chunk release " + slotDim + " " + (point.integer("x") >> 4) + " "
                            + (point.integer("z") >> 4));
                } catch (Exception ignored) {
                }
                try {
                    arrange("stellurgytest space release " + point.longInteger("sx") + " "
                            + point.longInteger("sy") + " " + point.longInteger("sz"));
                } catch (Exception ignored) {
                }
            }
            if (satId != Long.MIN_VALUE) {
                try {
                    Reply pl = read("stellurgytest satellite place " + satId);
                    if (pl.bool("present")) {
                        arrange("stellurgytest satellite set-dead " + pl.integer("dim") + " " + satId);
                    }
                } catch (Exception ignored) {
                }
            }
        }
    }

    /**
     * MECH-SAT-36: holding R on the client input pipeline within the configured radius of a live orbiting
     * satellite for at least the configured real-time hold seconds delivers exactly one physical flight
     * recorder copy flagged rescued with the satellite's retained differential entries, without consuming
     * or stopping the source satellite's stream, and further holding past delivery delivers no second copy.
     *
     * <p>What this does not see: OS hardware keyboard interrupts and repeat (VirtualInput drives the game's
     * keyboard poll and KeyInputEvent loop), and a pilot aboard a moving VS ship's subspace frame (rescue
     * distance is measured in player.world; R also binds vertical-up thrust while piloting).</p>
     */
    @Pins("MECH-SAT-36")
    @RedWitness(member = "ServerState#tickSatelliteRescue",
                note = "In ServerState.tickSatelliteRescue, set state.delivered to false after a successful rescue delivery so further holding delivers again.",
                fails = "holding R near a satellite rescues one retained copy",
                on = "2026-12-25")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(preAccrualTicks);",
            why = "server ticks after advancing space clock by four segments let production bringUpToNow accrue retained differential entries on the satellite before rescue")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(fullHoldTicks);",
            why = "R held over more than twice the configured real-second hold duration (40 game ticks) so hold progress reaches the threshold and delivers once")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(extraHoldTicks);",
            why = "continued unbroken R hold past the first delivery window tests that one visit delivers at most one copy while delivered stays latched")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(releaseSettleTicks);",
            why = "server ticks after R release let the key-up packet land on the server before counts are read and cleanup runs")
    @Test
    public void holdingRTurnsASatellitesRetainedRecordIntoOneNonConsumingRescueCopy() throws Exception {
        String failsFull = "holding R near a satellite rescues one retained copy";
        long[] ids = null;
        try {
            setTrackedConfig("satelliteRescueRadiusBlocks", "32.0");
            setTrackedConfig("satelliteRescueHoldSeconds", "2.0");
            setTrackedConfig("satelliteDifferentialBaseRangeS2", "1.0e6");
            setTrackedConfig("satelliteDifferentialRangePerModuleS2", "0.0");
            setTrackedConfig("satelliteRadiationWear", "false");
            setTrackedConfig("satelliteRadiationWearScale", "0.0");
            ids = w3StageDosimeterBesidePlayer();
            long satId = ids[0];
            long step = read("stellurgytest satellite life " + satId).longInteger("segmentTicks");
            scenario().requireArranged("segment ticks positive", step > 0L);
            arrange("stellurgytest satellite force-charge " + ids[8] + " " + satId + " 10000").requireOk("charge battery");
            long clock0 = read("stellurgytest space clock").longInteger("spaceClock");
            arrange("stellurgytest space set-clock " + (clock0 + 4L * step))
                    .requireOk("advance space clock four segments");
            int preAccrualTicks = 60;
            advanceServerAndClient(preAccrualTicks);
            Reply lifeBefore = read("stellurgytest satellite life " + satId);
            long diffRetainedBefore = lifeBefore.longInteger("differentialRecorded")
                    - lifeBefore.longInteger("differentialDropped");
            scenario().requireArranged("source satellite holds retained untripped differential entries: "
                    + lifeBefore.raw(), lifeBefore.bool("present") && lifeBefore.bool("functioning")
                    && diffRetainedBefore > 0L && !lifeBefore.bool("differentialTripped"));

            long beforeCount = countRecordersInMain();
            scenario().requireArranged("baseline holds no flight recorders: " + beforeCount, beforeCount == 0L);

            bot().input().setKey(org.lwjgl.input.Keyboard.KEY_R, true);
            int fullHoldTicks = 70;
            advanceServerAndClient(fullHoldTicks);
            long firstCount = countRecordersInMain();
            int extraHoldTicks = 40;
            advanceServerAndClient(extraHoldTicks);
            long secondCount = countRecordersInMain();
            bot().input().setKey(org.lwjgl.input.Keyboard.KEY_R, false);
            int releaseSettleTicks = 12;
            advanceServerAndClient(releaseSettleTicks);

            assertEquals(failsFull, beforeCount + 1L, firstCount);
            assertEquals(failsFull, beforeCount + 1L, secondCount);
            JsonObject tag = firstRecorderTagIn(bot().reportPlayerItems());
            assertTrue(failsFull, tag != null && tag.has("record"));
            JsonObject rec = tag.getAsJsonObject("record");
            assertTrue(failsFull, rec.has("rescued") && rec.get("rescued").getAsInt() != 0);
            assertTrue(failsFull, rec.has("differential")
                    && rec.getAsJsonObject("differential").getAsJsonArray("entries").size() >= diffRetainedBefore);
            Reply lifeAfter = read("stellurgytest satellite life " + satId);
            assertTrue(failsFull, lifeAfter.bool("present") && lifeAfter.bool("functioning"));
            assertTrue(failsFull, lifeAfter.longInteger("differentialRecorded")
                    - lifeAfter.longInteger("differentialDropped") >= diffRetainedBefore);
        } finally {
            try {
                bot().input().setKey(org.lwjgl.input.Keyboard.KEY_R, false);
            } catch (Exception ignored) {
            }
            try {
                bot().closeScreen();
            } catch (Exception ignored) {
            }
            restoreW3Config();
            cleanupW3Stage(ids);
        }
    }

    /**
     * MECH-SAT-36: releasing R well before the configured hold time delivers zero rescue recorder copies,
     * resets the partial hold in place without consuming the attempt, and a subsequent continuous full hold
     * in the same spot delivers exactly one copy.
     *
     * <p>What this does not see: OS hardware keyboard interrupts and repeat, and re-arm after leaving the
     * rescue radius (unit/server semantics stated in MECH-SAT-36).</p>
     */
    @Pins("MECH-SAT-36")
    @RedWitness(member = "ServerState#tickSatelliteRescue",
                note = "In ServerState.tickSatelliteRescue, replace state.heldTicks >= requiredHoldTicks with (state.heldTicks >= 1L) so delivery fires after one held tick.",
                fails = "early release delivers no rescue recorder copy",
                on = "2026-12-25")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(preAccrualTicksEarly);",
            why = "server ticks after advancing space clock by four segments let production accrue retained differential entries on source before the attempt")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(earlyHoldTicks);",
            why = "R held for 25 game ticks against a configured 80-tick (4.0 real second) threshold so release arrives strictly before completion")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(keyUpSettleTicksEarly);",
            why = "server ticks after early R release let the key-up packet reach the server so hold progress stops before counting")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(retryHoldTicksEarly);",
            why = "R held again in the same place past 110 ticks lets a fresh full hold reach the 80-tick threshold and deliver one copy")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(retrySettleTicksEarly);",
            why = "server ticks after the retry's R release let the key-up packet land on the server before the final count is read")
    @Test
    public void releasedBeforeTheHoldTimeDeliversNoRescueCopy() throws Exception {
        String failsEarly = "early release delivers no rescue recorder copy";
        long[] ids = null;
        try {
            setTrackedConfig("satelliteRescueRadiusBlocks", "32.0");
            setTrackedConfig("satelliteRescueHoldSeconds", "4.0");
            setTrackedConfig("satelliteDifferentialBaseRangeS2", "1.0e6");
            setTrackedConfig("satelliteDifferentialRangePerModuleS2", "0.0");
            setTrackedConfig("satelliteRadiationWear", "false");
            setTrackedConfig("satelliteRadiationWearScale", "0.0");
            ids = w3StageDosimeterBesidePlayer();
            long satId = ids[0];
            long step = read("stellurgytest satellite life " + satId).longInteger("segmentTicks");
            scenario().requireArranged("segment ticks positive", step > 0L);
            arrange("stellurgytest satellite force-charge " + ids[8] + " " + satId + " 10000").requireOk("charge battery");
            long clock0 = read("stellurgytest space clock").longInteger("spaceClock");
            arrange("stellurgytest space set-clock " + (clock0 + 4L * step))
                    .requireOk("advance space clock four segments");
            int preAccrualTicksEarly = 60;
            advanceServerAndClient(preAccrualTicksEarly);
            Reply lifeBefore = read("stellurgytest satellite life " + satId);
            scenario().requireArranged("source satellite functioning with retained diff: " + lifeBefore.raw(),
                    lifeBefore.bool("functioning") && lifeBefore.longInteger("differentialRecorded") > 0L);

            long beforeCount = countRecordersInMain();
            scenario().requireArranged("baseline holds no flight recorders: " + beforeCount, beforeCount == 0L);

            bot().input().setKey(org.lwjgl.input.Keyboard.KEY_R, true);
            int earlyHoldTicks = 25;
            advanceServerAndClient(earlyHoldTicks);
            bot().input().setKey(org.lwjgl.input.Keyboard.KEY_R, false);
            int keyUpSettleTicksEarly = 15;
            advanceServerAndClient(keyUpSettleTicksEarly);
            long afterEarlyCount = countRecordersInMain();
            assertEquals(failsEarly, beforeCount, afterEarlyCount);

            bot().input().setKey(org.lwjgl.input.Keyboard.KEY_R, true);
            int retryHoldTicksEarly = 115;
            advanceServerAndClient(retryHoldTicksEarly);
            bot().input().setKey(org.lwjgl.input.Keyboard.KEY_R, false);
            int retrySettleTicksEarly = 12;
            advanceServerAndClient(retrySettleTicksEarly);
            long afterRetryCount = countRecordersInMain();
            assertEquals(failsEarly, beforeCount + 1L, afterRetryCount);
        } finally {
            try {
                bot().input().setKey(org.lwjgl.input.Keyboard.KEY_R, false);
            } catch (Exception ignored) {
            }
            try {
                bot().closeScreen();
            } catch (Exception ignored) {
            }
            restoreW3Config();
            cleanupW3Stage(ids);
        }
    }

    /**
     * SEG-6: a physical flight recorder earned by a real R-hold rescue carries its retained differential
     * entries in item NBT, and placing that item into a real terminal's data slot 1 through client mouse
     * slot clicks drives holdRecord so the rescued fromProbe differential rows appear both in server
     * satellite-terminal info and on the client's synced terminal readout copy.
     *
     * <p>What this does not see: picking a stack up from a world block by hand and item tooltip rendering.</p>
     */
    @Pins("SEG-6")
    @RedWitness(member = "ItemFlightRecorder#recordOf",
                note = "In ItemFlightRecorder.recordOf, return Optional.empty() instead of reading ProbeRecord from the stack tag.",
                fails = "rescued recorder diff rows reach terminal and client",
                on = "2026-12-25")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(preAccrualTicksRecorder);",
            why = "server ticks after advancing space clock by four segments let production accrue retained differential entries before the rescue hold")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(holdTicksForRecorder);",
            why = "R held over 65 ticks past the configured 40-tick (2.0 s) threshold so the real rescue delivers a physical recorder into the player's inventory")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(recorderSlotSettleTicks);",
            why = "server ticks after the two container clicks let the server place the recorder into data slot 1, run recorderChanged and send the updated terminal tag")
    @Test
    public void aRescuedFlightRecorderShowsItsDiffRowsOnTheTerminal() throws Exception {
        String failsRecTerm = "rescued recorder diff rows reach terminal and client";
        long[] ids = null;
        try {
            setTrackedConfig("satelliteRescueRadiusBlocks", "32.0");
            setTrackedConfig("satelliteRescueHoldSeconds", "2.0");
            setTrackedConfig("satelliteDifferentialBaseRangeS2", "1.0e6");
            setTrackedConfig("satelliteDifferentialRangePerModuleS2", "0.0");
            setTrackedConfig("satelliteRadiationWear", "false");
            setTrackedConfig("satelliteRadiationWearScale", "0.0");
            ids = w3StageDosimeterBesidePlayer();
            long satId = ids[0];
            long bodyDim = ids[8];
            long step = read("stellurgytest satellite life " + satId).longInteger("segmentTicks");
            scenario().requireArranged("segment ticks positive", step > 0L);
            arrange("stellurgytest satellite force-charge " + bodyDim + " " + satId + " 10000").requireOk("charge battery");
            long clock0 = read("stellurgytest space clock").longInteger("spaceClock");
            arrange("stellurgytest space set-clock " + (clock0 + 4L * step))
                    .requireOk("advance space clock four segments");
            int preAccrualTicksRecorder = 60;
            advanceServerAndClient(preAccrualTicksRecorder);

            bot().input().setKey(org.lwjgl.input.Keyboard.KEY_R, true);
            int holdTicksForRecorder = 65;
            advanceServerAndClient(holdTicksForRecorder);
            bot().input().setKey(org.lwjgl.input.Keyboard.KEY_R, false);

            JsonObject tag = firstRecorderTagIn(bot().reportPlayerItems());
            scenario().requireArranged("real R-hold rescue produced a recorder carrying record NBT", tag != null);
            scenario().requireArranged("rescued recorder tag has record.differential.entries and rescued flag: "
                    + tag.toString(), tag.has("record")
                    && tag.getAsJsonObject("record").has("differential")
                    && tag.getAsJsonObject("record").getAsJsonObject("differential").has("entries")
                    && tag.getAsJsonObject("record").get("rescued") != null
                    && tag.getAsJsonObject("record").get("rescued").getAsInt() != 0);
            final int nItem = tag.getAsJsonObject("record").getAsJsonObject("differential")
                    .getAsJsonArray("entries").size();
            scenario().requireArranged("rescued item NBT holds differential entries: " + nItem, nItem > 0);

            dev.stannismod.stellurgy.test.FixtureSite site = site();
            site.requireClear(c -> arrange(c).raw(), 0, 4, "terminal fixture for rescued recorder");
            int dim = site.dim;
            final int tx = site.x + 1, ty = site.y + 1, tz = site.z + 1;
            Reply tFloor = arrange("stellurgytest fill " + dim + " " + site.x + " " + site.y + " " + site.z
                    + " " + (site.x + 3) + " " + site.y + " " + (site.z + 3) + " minecraft:stone").requireOk("terminal floor");
            scenario().requireArranged("terminal floor placed in full: " + tFloor.raw(), tFloor.integer("placed") == 16);
            Reply termPlace = arrange("stellurgytest place " + dim + " " + tx + " " + ty + " " + tz
                    + " stellurgy:satellitecontrolcenter").requireOk("placing terminal");
            scenario().requireArranged("terminal block placed: " + termPlace.raw(), termPlace.bool("placed"));
            arrange("stellurgytest energy inject " + dim + " " + tx + " " + ty + " " + tz + " 10000")
                    .requireOk("powering terminal");

            String bot = PlayerState.botName(c -> read(c).raw());
            long dimMark = clientEvents().mark();
            long enterMark = clientEvents().mark();
            arrange("stellurgytest space enter " + bot + " " + dim + " " + tx + " " + ty + " " + (tz + 2))
                    .requireOk("bring player back to plot world beside terminal");
            awaitClientDim(dimMark, dim, "client back in plot world beside terminal");
            awaitClientPlacedNear(enterMark, tx, tz + 2, "client placed beside terminal");
            long openMark = clientEvents().mark();
            bot().interactBlock(tx, ty, tz);
            clientEvents().awaitRecordWithField(openMark, "client_gui_opened", "gui", "GuiModular",
                    "terminal screen open", 200);

            JsonObject slots = bot().reportSlots();
            int fromSlot = -1;
            int toSlot = -1;
            for (com.google.gson.JsonElement e : slots.getAsJsonArray("slots")) {
                JsonObject s = e.getAsJsonObject();
                if (s.get("playerSlot").getAsBoolean() && s.get("hasStack").getAsBoolean()
                        && "stellurgy:flightrecorder".equalsIgnoreCase(s.get("item").getAsString())) {
                    fromSlot = s.get("slot").getAsInt();
                } else if (!s.get("playerSlot").getAsBoolean() && s.get("index").getAsInt() == 1
                        && !s.get("hasStack").getAsBoolean()) {
                    toSlot = s.get("slot").getAsInt();
                }
            }
            scenario().requireArranged("recorder in player inventory and empty terminal data slot 1 exist: "
                    + slots.toString(), fromSlot >= 0 && toSlot >= 0 && fromSlot != toSlot);

            long copyMark = clientEvents().mark();
            bot().input().clickSlotAt(fromSlot, 0);
            bot().input().clickSlotAt(toSlot, 0);
            int recorderSlotSettleTicks = 25;
            advanceServerAndClient(recorderSlotSettleTicks);
            JsonObject slotsAfterPut = bot().reportSlots();
            boolean recorderInDataSlot = false;
            for (com.google.gson.JsonElement e : slotsAfterPut.getAsJsonArray("slots")) {
                JsonObject s = e.getAsJsonObject();
                if (!s.get("playerSlot").getAsBoolean() && s.get("index").getAsInt() == 1
                        && s.get("hasStack").getAsBoolean()
                        && "stellurgy:flightrecorder".equalsIgnoreCase(s.get("item").getAsString())) {
                    recorderInDataSlot = true;
                }
            }
            scenario().requireArranged("the clicks placed the flight recorder into terminal data slot 1: "
                    + slotsAfterPut.toString(), recorderInDataSlot);
            String appliedReply = clientEvents().since(copyMark, "terminal_copy_applied");
            Events.assertInstrumentRan(appliedReply, "terminal_copy_applied", failsRecTerm);

            Reply info = read("stellurgytest satellite-terminal info " + dim + " " + tx + " " + ty + " " + tz)
                    .requireOk("reading terminal info");
            long serverRescuedDiff = 0L;
            for (Reply row : info.elements("rows")) {
                if ("DIFFERENTIAL".equals(row.text("kind")) && row.bool("fromProbe") && row.bool("rescued")) {
                    serverRescuedDiff++;
                }
            }
            List<String> appliedRecords = Events.recordsWhereAll(appliedReply, "dim", String.valueOf(dim),
                    "x", String.valueOf(tx), "y", String.valueOf(ty), "z", String.valueOf(tz));
            String lastCopy = appliedRecords.get(appliedRecords.size() - 1);
            long clientRescuedDiff = (long) Events.number(lastCopy, "rescuedDiffRows");
            long clientProbeDiff = (long) Events.number(lastCopy, "probeDiffRows");
            long clientDiffRows = (long) Events.number(lastCopy, "diffRows");

            assertEquals(failsRecTerm, (long) nItem, serverRescuedDiff);
            assertEquals(failsRecTerm, (long) nItem, clientRescuedDiff);
            assertEquals(failsRecTerm, (long) nItem, clientProbeDiff);
            assertEquals(failsRecTerm, (long) nItem, clientDiffRows);
        } finally {
            try {
                bot().input().setKey(org.lwjgl.input.Keyboard.KEY_R, false);
            } catch (Exception ignored) {
            }
            try {
                bot().closeScreen();
            } catch (Exception ignored) {
            }
            restoreW3Config();
            cleanupW3Stage(ids);
        }
    }

    /**
     * MECH-SAT-32: satellite differential rows brought in by a real contact reach the client's terminal
     * readout copy with the same counts, overrange counts, rescued counts and content digest (which folds
     * residual, range, regressors and flags).
     *
     * <p>What this does not see: pixel colours and layout of the page (render appearance left to human
     * acceptance) and a flight recorder's rows on the wire (covered by the recorder row test).</p>
     */
    @Pins("MECH-SAT-32")
    @RedWitness(member = "TerminalReadout#writeRows",
            note = "In TerminalReadout.writeRows, omit writing the residual double tag on rows.",
            fails = "server and client terminal diff copies match", on = "2026-12-25",
            verdict = "row residual survives wire codec")
    @RedWitness(member = "TileSatelliteTerminal#tryContact",
            note = "In TileSatelliteTerminal.tryContact, pass a null DifferentialReadings to TerminalReadout.take instead of sat.differentialReadings().",
            fails = "server and client terminal diff copies match", on = "2026-12-25",
            verdict = "contact brings satellite differential entries")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advanceObserved(serverClient(), GameTicks.server(), contactWindowTicks);",
            why = "real server ticks let the terminal's 16-tick poll run tryContact and bring accrued satellite differential entries into readout.rows before the push under test")
    @Test
    public void aDifferentialCopyReachesTheClientsTerminalWithItsResidualAndRangeValues() throws Exception {
        String failsWire = "server and client terminal diff copies match";
        long satId = -1L;
        long bodyDim = 0L;
        try {
            setTrackedConfig("satelliteDifferentialBaseRangeS2", "1.0e-30");
            setTrackedConfig("satelliteDifferentialRangePerModuleS2", "0.0");
            setTrackedConfig("satelliteRadiationWear", "false");
            setTrackedConfig("satelliteRadiationWearScale", "0.0");
            setTrackedConfig("terminalReadoutTailRows", "32");

            dev.stannismod.stellurgy.test.FixtureSite place = site();
            place.requireClear(c -> arrange(c).raw(), 0, 4, "wire terminal and rocket fixture");
            String terminalPos = place.dim + " " + (place.x + 1) + " " + (place.y + 1) + " " + (place.z + 1);
            arrange("stellurgytest fill " + place.dim + " " + place.x + " " + place.y + " " + place.z
                    + " " + (place.x + 3) + " " + place.y + " " + (place.z + 3) + " minecraft:stone").requireOk("terminal floor");
            Reply placedTerm = arrange("stellurgytest place " + terminalPos + " stellurgy:satelliteControlCenter")
                    .requireOk("placing terminal");
            scenario().requireArranged("terminal placed: " + placedTerm.raw(), placedTerm.bool("placed"));
            arrange("stellurgytest energy inject " + terminalPos + " 5000").requireOk("powering terminal");
            standOnFloorTheClientHolds(place.x + 1.5d, place.y + 1.0d, place.z + 3.5d, 180f, 0f,
                    "stand within reach of terminal");

            Reply launch = arrange("stellurgytest satellite rocket-with " + place.dim + " " + (place.x + 4)
                    + " " + (place.y + 1) + " " + (place.z + 4) + " 10000 0 7 0 battery").requireOk("dosimeter rocket");
            satId = launch.longInteger("satId");
            act("stellurgytest satellite deploy " + launch.integer("rocketId")).requireOk("deploy dosimeter");
            dev.stannismod.stellurgy.test.Disposal.rocket(c -> arrange(c).raw(), launch.integer("rocketId"));
            Reply orbit = read("stellurgytest satellite place " + satId).requireOk("satellite place");
            scenario().requireArranged("dosimeter on orbit: " + orbit.raw(), orbit.bool("hasOrbit"));
            bodyDim = orbit.integer("dim");
            long epoch = orbit.longInteger("epoch");
            long step = read("stellurgytest satellite life " + satId).longInteger("segmentTicks");
            scenario().requireArranged("segment ticks positive", step > 0L);
            long charge = arrange("stellurgytest satellite force-charge " + bodyDim + " " + satId + " 10000")
                    .requireOk("charge satellite").longInteger("stored");
            scenario().requireArranged("stored energy covers four segments including eclipse: " + charge,
                    charge >= 4L * step);
            arrange("stellurgytest space set-clock " + (epoch + 2L * step)).requireOk("advance space clock two segments");
            arrange("stellurgytest satellite-terminal load-chip " + terminalPos + " " + satId).requireOk("load chip");

            int contactWindowTicks = 200;
            GameTicks.advanceObserved(serverClient(), GameTicks.server(), contactWindowTicks);

            Reply beforePush = read("stellurgytest satellite-terminal info " + terminalPos).requireOk("terminal info");
            long termDiffBefore = 0L, termOverBefore = 0L;
            for (Reply row : beforePush.elements("rows")) {
                if ("DIFFERENTIAL".equals(row.text("kind"))) {
                    termDiffBefore++;
                    if (row.bool("overrange")) {
                        termOverBefore++;
                    }
                }
            }
            assertTrue(failsWire, termDiffBefore >= 1L && termOverBefore >= 1L);

            String bot = PlayerState.botName(c -> read(c).raw());
            arrange("give " + bot + " stellurgy:dataunit 1 0");

            Events serverLog = serverEvents();
            Events clientLog = clientEvents();
            long openMark = clientLog.mark();
            bot().interactBlock(place.x + 1, place.y + 1, place.z + 1);
            clientLog.awaitRecordWithField(openMark, "client_gui_opened", "gui", "GuiModular", failsWire, 200);

            JsonObject slots = bot().reportSlots();
            int fromSlot = -1;
            int toSlot = -1;
            for (com.google.gson.JsonElement e : slots.getAsJsonArray("slots")) {
                JsonObject s = e.getAsJsonObject();
                if (s.get("playerSlot").getAsBoolean() && s.get("hasStack").getAsBoolean()
                        && "stellurgy:dataunit".equalsIgnoreCase(s.get("item").getAsString()) && fromSlot < 0) {
                    fromSlot = s.get("slot").getAsInt();
                } else if (!s.get("playerSlot").getAsBoolean() && s.get("index").getAsInt() == 1
                        && !s.get("hasStack").getAsBoolean()) {
                    toSlot = s.get("slot").getAsInt();
                }
            }
            scenario().requireArranged("data unit in inventory and empty data slot 1 present: " + slots,
                    fromSlot >= 0 && toSlot >= 0 && fromSlot != toSlot);

            String dx = String.valueOf(place.x + 1), dy = String.valueOf(place.y + 1), dz = String.valueOf(place.z + 1);
            String dDim = String.valueOf(place.dim);
            long sentMark = serverLog.mark();
            long copyMark = clientLog.mark();
            bot().input().clickSlotAt(fromSlot, 0);
            bot().input().clickSlotAt(toSlot, 0);

            String sentReply = serverLog.awaitMatching(sentMark, "terminal_update_sent",
                    r -> !Events.recordsWhereAll(r, "dim", dDim, "x", dx, "y", dy, "z", dz).isEmpty(),
                    "terminal update sent for this terminal", failsWire, 200);
            Events.assertInstrumentRan(sentReply, "terminal_update_sent", failsWire);
            String appliedReply = clientLog.awaitMatching(copyMark, "terminal_copy_applied",
                    r -> !Events.recordsWhereAll(r, "dim", dDim, "x", dx, "y", dy, "z", dz).isEmpty(),
                    "terminal copy applied for this terminal", failsWire, 200);
            Events.assertInstrumentRan(appliedReply, "terminal_copy_applied", failsWire);

            List<String> sentRecords = Events.recordsWhereAll(sentReply, "dim", dDim, "x", dx, "y", dy, "z", dz);
            List<String> copyRecords = Events.recordsWhereAll(appliedReply, "dim", dDim, "x", dx, "y", dy, "z", dz);
            String lastSent = sentRecords.get(sentRecords.size() - 1);
            String lastCopy = copyRecords.get(copyRecords.size() - 1);

            long sentDiff = (long) Events.number(lastSent, "diffRows");
            long sentOver = (long) Events.number(lastSent, "overrangeRows");
            assertTrue(failsWire, sentDiff > 0L);
            assertTrue(failsWire, sentOver > 0L);
            assertEquals(failsWire, Events.number(lastSent, "diffRows"), Events.number(lastCopy, "diffRows"), 0d);
            assertEquals(failsWire, Events.number(lastSent, "overrangeRows"), Events.number(lastCopy, "overrangeRows"), 0d);
            assertEquals(failsWire, Events.number(lastSent, "diffDigest"), Events.number(lastCopy, "diffDigest"), 0d);
            assertEquals(failsWire, Events.number(lastSent, "rescuedDiffRows"), Events.number(lastCopy, "rescuedDiffRows"), 0d);
        } finally {
            try {
                bot().closeScreen();
            } catch (Exception ignored) {
            }
            restoreW3Config();
            if (satId >= 0L) {
                try {
                    arrange("stellurgytest satellite set-dead " + bodyDim + " " + satId);
                } catch (Exception ignored) {
                }
            }
        }
    }

    /**
     * SEG-6: on the open readout page, the trimmed string handed to FontRenderer.drawString for an
     * overrange differential log row carries both the OVER_RANGE marker and the s^-2 unit after trim.
     *
     * <p>What this does not see: glyph pixels, colour and horizontal scroll position (render appearance
     * left to human acceptance).</p>
     */
    @Pins("SEG-6")
    @RedWitness(member = "ModuleSatelliteReadout#valueOf",
            note = "In ModuleSatelliteReadout.valueOf, return row.valueText() on an overrange differential row instead of the OVER_RANGE label with s^-2 unit.",
            fails = "readout log draws overrange channel with s^-2 unit", on = "2026-12-25",
            verdict = "overrange marker drawn on row")
    @RedWitness(member = "ModuleSatelliteReadout#valueOf",
            note = "In ModuleSatelliteReadout.valueOf, drop the s^-2 unit suffix on an overrange differential row so only the OVER_RANGE label is returned.",
            fails = "readout log draws overrange channel with s^-2 unit", on = "2026-12-25",
            verdict = "s^-2 unit drawn on overrange row")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(holdTicksForRecorder);",
            why = "R held for 4 ticks past the configured 1-tick (0.05 s) rescue hold threshold so production rescue delivers one snapshot of the latched record")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(recorderSlotSettleTicks);",
            why = "server ticks after the two slot clicks let the server place the recorder into data slot 1, run holdRecord and send its copy to the client")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(renderWindowTicks);",
            why = "render frames over the window draw the open readout page's log rows through the observation hook; records are read once after the window")
    @Test
    public void theReadoutPageDrawsTheOverrangeChannelWithItsUnits() throws Exception {
        String failsDrawn = "readout log draws overrange channel with s^-2 unit";
        long[] ids = null;
        try {
            setTrackedConfig("satelliteRescueRadiusBlocks", "32.0");
            setTrackedConfig("satelliteRescueHoldSeconds", "0.05");
            setTrackedConfig("satelliteDifferentialBaseRangeS2", "1.0e6");
            setTrackedConfig("satelliteDifferentialRangePerModuleS2", "0.0");
            setTrackedConfig("satelliteRadiationWear", "false");
            setTrackedConfig("satelliteRadiationWearScale", "0.0");

            ids = w3StageDosimeterBesidePlayer();
            long satId = ids[0];
            Reply life0 = read("stellurgytest satellite life " + satId).requireOk("reading satellite life");
            long step = life0.longInteger("segmentTicks");
            scenario().requireArranged("satellite untripped before the final segment and segment length > 20 ticks: "
                    + life0.raw(), !life0.bool("differentialTripped") && step > 20L);
            long epoch = read("stellurgytest satellite place " + satId).requireOk("reading epoch").longInteger("epoch");

            setTrackedConfig("satelliteDifferentialBaseRangeS2", "1.0e-30");
            boolean overrangeLatched = false;
            for (int attempt = 0; attempt < 64; attempt++) {
                Reply lifeNow = read("stellurgytest satellite life " + satId).requireOk("life before segment");
                if (lifeNow.bool("differentialTripped") && lifeNow.longInteger("differentialOverrange") >= 1L) {
                    overrangeLatched = true;
                    break;
                }
                long sNow = lifeNow.longInteger("segments");
                arrange("stellurgytest space set-clock " + (epoch + (sNow + 1L) * step))
                        .requireOk("move space clock to next exact segment boundary");
                act("stellurgytest satellite accrue " + satId + " " + ((sNow + 1L) * step))
                        .requireOk("accrue one segment to its boundary");
                Reply lifeSeg = read("stellurgytest satellite life " + satId).requireOk("life after segment");
                if (lifeSeg.bool("differentialTripped") && lifeSeg.longInteger("differentialOverrange") >= 1L) {
                    overrangeLatched = true;
                    break;
                }
            }
            scenario().requireArranged("an overrange differential segment latched within 64 segments", overrangeLatched);

            bot().input().setKey(org.lwjgl.input.Keyboard.KEY_R, true);
            int holdTicksForRecorder = 4;
            advanceServerAndClient(holdTicksForRecorder);
            bot().input().setKey(org.lwjgl.input.Keyboard.KEY_R, false);
            Reply lifeAtSnapshot = read("stellurgytest satellite life " + satId).requireOk("life after snapshot");
            scenario().requireArranged("overrange latch still latched at snapshot: " + lifeAtSnapshot.raw(),
                    lifeAtSnapshot.bool("differentialTripped") && lifeAtSnapshot.longInteger("differentialOverrange") >= 1L);

            JsonObject tag = firstRecorderTagIn(bot().reportPlayerItems());
            scenario().requireArranged("real R-hold rescue produced a recorder with a differential stream: "
                    + tag, tag != null && tag.has("record")
                    && tag.getAsJsonObject("record").has("differential"));
            com.google.gson.JsonArray diffEntries = tag.getAsJsonObject("record")
                    .getAsJsonObject("differential").getAsJsonArray("entries");
            scenario().requireArranged("the last retained differential entry of the rescued record is overrange: "
                    + tag, diffEntries.size() > 0
                    && diffEntries.get(diffEntries.size() - 1).getAsJsonObject().get("overrange") != null
                    && diffEntries.get(diffEntries.size() - 1).getAsJsonObject().get("overrange").getAsInt() != 0);

            dev.stannismod.stellurgy.test.FixtureSite place = site();
            place.requireClear(c -> arrange(c).raw(), 3, 4, "terminal fixture for drawn overrange row");
            int dim = place.dim;
            final int tx = place.x + 1, ty = place.y + 1, tz = place.z + 1;
            Reply tFloor = arrange("stellurgytest fill " + dim + " " + place.x + " " + place.y + " " + place.z
                    + " " + (place.x + 3) + " " + place.y + " " + (place.z + 3) + " minecraft:stone")
                    .requireOk("terminal floor");
            scenario().requireArranged("terminal floor placed in full: " + tFloor.raw(), tFloor.integer("placed") == 16);
            Reply termPlace = arrange("stellurgytest place " + dim + " " + tx + " " + ty + " " + tz
                    + " stellurgy:satellitecontrolcenter").requireOk("placing terminal");
            scenario().requireArranged("terminal block placed: " + termPlace.raw(), termPlace.bool("placed"));
            arrange("stellurgytest energy inject " + dim + " " + tx + " " + ty + " " + tz + " 10000")
                    .requireOk("powering terminal");

            String bot = PlayerState.botName(c -> read(c).raw());
            long dimMark = clientEvents().mark();
            arrange("stellurgytest space enter " + bot + " " + dim + " " + (tx + 0.5d) + " " + ty + " " + (tz + 2.5d))
                    .requireOk("bring player back to plot world beside terminal");
            awaitClientDim(dimMark, dim, "client back in plot world beside terminal");
            awaitClientPlacedNear(dimMark, tx + 0.5d, tz + 2.5d, "client placed beside terminal");

            long openMark = clientEvents().mark();
            bot().interactBlock(tx, ty, tz);
            clientEvents().awaitRecordWithField(openMark, "client_gui_opened", "gui", "GuiModular",
                    "terminal screen open", 200);

            JsonObject slots = bot().reportSlots();
            int fromSlot = -1;
            int toSlot = -1;
            for (com.google.gson.JsonElement e : slots.getAsJsonArray("slots")) {
                JsonObject s = e.getAsJsonObject();
                if (s.get("playerSlot").getAsBoolean() && s.get("hasStack").getAsBoolean()
                        && "stellurgy:flightrecorder".equalsIgnoreCase(s.get("item").getAsString())) {
                    fromSlot = s.get("slot").getAsInt();
                } else if (!s.get("playerSlot").getAsBoolean() && s.get("index").getAsInt() == 1
                        && !s.get("hasStack").getAsBoolean()) {
                    toSlot = s.get("slot").getAsInt();
                }
            }
            scenario().requireArranged("recorder in player inventory and empty terminal data slot 1 exist: "
                    + slots.toString(), fromSlot >= 0 && toSlot >= 0 && fromSlot != toSlot);

            long copyMark = clientEvents().mark();
            bot().input().clickSlotAt(fromSlot, 0);
            bot().input().clickSlotAt(toSlot, 0);
            int recorderSlotSettleTicks = 25;
            advanceServerAndClient(recorderSlotSettleTicks);

            Reply info = read("stellurgytest satellite-terminal info " + dim + " " + tx + " " + ty + " " + tz)
                    .requireOk("reading terminal info");
            Reply[] infoRows = info.elements("rows");
            int overrangeRowFromEnd = -1;
            for (int r = infoRows.length - 1; r >= 0; r--) {
                Reply row = infoRows[r];
                if ("DIFFERENTIAL".equals(row.text("kind")) && row.bool("overrange") && row.bool("rescued")) {
                    overrangeRowFromEnd = infoRows.length - 1 - r;
                    break;
                }
            }
            scenario().requireArranged("an overrange rescued differential row is within the drawn tail of the server terminal readout: "
                            + "indexFromEnd=" + overrangeRowFromEnd,
                    overrangeRowFromEnd >= 0 && overrangeRowFromEnd < 8);

            String dDim = String.valueOf(dim);
            String dx = String.valueOf(tx), dy = String.valueOf(ty), dz = String.valueOf(tz);
            String appliedReply = clientEvents().since(copyMark, "terminal_copy_applied");
            Events.assertInstrumentRan(appliedReply, "terminal_copy_applied", failsDrawn);
            List<String> copyRecords = Events.recordsWhereAll(appliedReply, "dim", dDim, "x", dx, "y", dy, "z", dz);
            scenario().requireArranged("client terminal copy received at least one probe differential row: "
                    + copyRecords.size(), !copyRecords.isEmpty()
                    && Events.number(copyRecords.get(copyRecords.size() - 1), "probeDiffRows") >= 1L);

            long pageMark = clientEvents().mark();
            bot().clickButtonById(2);
            clientEvents().awaitRecordWithField(pageMark, "client_gui_opened", "gui", "GuiModularFullScreen",
                    "readout page opens", 200);

            Events clientLog = clientEvents();
            long drawMark = clientLog.mark();
            int renderWindowTicks = 30;
            advanceServerAndClient(renderWindowTicks);

            String drawn = clientLog.since(drawMark, "satellite_readout_row_drawn");
            Events.assertInstrumentRan(drawn, "satellite_readout_row_drawn", failsDrawn);
            boolean found = false;
            for (String rec : Events.records(drawn)) {
                String text = Events.text(rec, "text");
                if (text != null && text.contains("OVER_RANGE") && text.contains("s^-2")) {
                    found = true;
                    break;
                }
            }
            assertTrue(failsDrawn + " - drawn tail: " + Events.tail(drawn, 3), found);
        } finally {
            try {
                bot().input().setKey(org.lwjgl.input.Keyboard.KEY_R, false);
            } catch (Exception ignored) {
            }
            try {
                bot().closeScreen();
            } catch (Exception ignored) {
            }
            restoreW3Config();
            cleanupW3Stage(ids);
        }
    }

    private final java.util.Map<String, String> w3SavedConfig = new java.util.HashMap<>();

    private void setTrackedConfig(String key, String value) throws Exception {
        if (!w3SavedConfig.containsKey(key)) {
            w3SavedConfig.put(key, read("stellurgytest config get " + key).requireOk("reading " + key).text("value"));
        }
        arrange("stellurgytest config set " + key + " " + value).requireOk("setting " + key);
    }

    private void restoreW3Config() {
        String[] keys = {"satelliteDifferentialBaseRangeS2", "satelliteDifferentialRangePerModuleS2",
                "satelliteRadiationWear", "satelliteRadiationWearScale",
                "satelliteRescueRadiusBlocks", "satelliteRescueHoldSeconds", "terminalReadoutTailRows"};
        for (String key : keys) {
            String prev = w3SavedConfig.get(key);
            if (prev != null) {
                try {
                    arrange("stellurgytest config set " + key + " " + prev);
                } catch (Exception ignored) {
                }
            }
        }
        w3SavedConfig.clear();
    }

    @org.junit.After
    public void restoreW3ConfigAfter() {
        restoreW3Config();
    }

    private long countRecordersInMain() throws Exception {
        return countRecordersIn(bot().reportPlayerItems());
    }

    private static long countRecordersIn(JsonObject items) {
        long n = 0L;
        for (com.google.gson.JsonElement e : items.getAsJsonArray("main")) {
            JsonObject s = e.getAsJsonObject();
            if (s.get("count").getAsInt() > 0
                    && "stellurgy:flightrecorder".equalsIgnoreCase(s.get("id").getAsString())) {
                n++;
            }
        }
        return n;
    }

    private static JsonObject firstRecorderTagIn(JsonObject items) {
        for (com.google.gson.JsonElement e : items.getAsJsonArray("main")) {
            JsonObject s = e.getAsJsonObject();
            if (s.get("count").getAsInt() > 0
                    && "stellurgy:flightrecorder".equalsIgnoreCase(s.get("id").getAsString())
                    && s.get("tag") != null && s.get("tag").isJsonObject()) {
                return s.getAsJsonObject("tag");
            }
        }
        return null;
    }

    /**
     * Arranges a live dosimeter standing in a forceloaded galactic cell and the player in creative mode
     * on a stone floor at the point's Y plane one block above its feet, beside it and inside rescue radius.
     * Returns {satId, slotDim, px, py, pz, sx, sy, sz, bodyDim}.
     */
    private long[] w3StageDosimeterBesidePlayer() throws Exception {
        dev.stannismod.stellurgy.test.FixtureSite site = site();
        site.requireClear(c -> arrange(c).raw(), 1, 3, "dosimeter rocket fixture");
        Reply rocket = arrange("stellurgytest satellite rocket-with " + site.dim + " " + site.x + " "
                + site.y + " " + site.z + " line 0 7 1 battery").requireOk("arranging dosimeter rocket");
        long satId = rocket.longInteger("satId");
        int rocketId = rocket.integer("rocketId");
        act("stellurgytest satellite deploy " + rocketId).requireOk("deploying satellite");
        dev.stannismod.stellurgy.test.Disposal.rocket(c -> arrange(c).raw(), rocketId);

        Reply placed = read("stellurgytest satellite place " + satId);
        scenario().requireArranged("satellite must stand on an orbit with a point: " + placed.raw(),
                placed.bool("present") && placed.bool("hasOrbit")
                        && !"null".equals(placed.object("point")));
        Reply point = Reply.of(placed.object("point"));
        scenario().requireArranged("cell is a galactic cell: " + point.text("cell"),
                point.text("cell").indexOf('.') < 0);
        long sx = point.longInteger("sx"), sy = point.longInteger("sy"), sz = point.longInteger("sz");
        int px = point.integer("x"), py = point.integer("y"), pz = point.integer("z");
        int bodyDim = placed.integer("dim");

        long serverMark = serverEvents().mark();
        long clientMark = clientEvents().mark();
        Reply occupied = arrange("stellurgytest space occupy " + sx + " " + sy + " " + sz)
                .requireOk("holding cell live");
        int slotDim = occupied.integer("slotDim");
        arrange("stellurgytest chunk forceload " + slotDim + " " + (px >> 4) + " " + (pz >> 4))
                .requireOk("forcing satellite chunk");
        Reply floor = arrange("stellurgytest fill " + slotDim + " " + (px - 1) + " " + py + " " + (pz + 1)
                + " " + (px + 1) + " " + py + " " + (pz + 3) + " minecraft:stone").requireOk("standing floor");
        scenario().requireArranged("floor volume placed: " + floor.raw(), floor.integer("placed") == 9);

        String bot = PlayerState.botName(c -> read(c).raw());
        arrange("clear " + bot);
        bot().closeScreen();
        arrange("stellurgytest space enter " + bot + " " + slotDim + " " + px + " " + (py + 1) + " " + (pz + 2))
                .requireOk("entering satellite cell beside satellite");
        awaitClientDim(clientMark, slotDim, "client must arrive in satellite cell");
        awaitClientPlacedNear(clientMark, px, pz + 2, "client must place beside satellite");
        serverEvents().awaitRecordWithFields(serverMark, "entity_joined_world",
                "satellite entity must stand in loaded slot world", 200,
                "cls", "EntitySatellite", "dim", String.valueOf(slotDim));
        clientEvents().awaitRecordWithFields(clientMark, "entity_joined_world",
                "client must receive satellite entity", 200,
                "cls", "EntitySatellite", "dim", String.valueOf(slotDim));
        standOnFloorTheClientHolds(px, py + 1.0d, pz + 2.5d, 180f, 0f, "stand beside satellite on floor");

        Reply status = read("stellurgytest player suit-diag").requireOk("reading player mode");
        Reply worldCheck = read("stellurgytest player world-check " + px + " " + py + " " + pz).requireOk("player world");
        scenario().requireArranged("player alive, non-spectator, in satellite slot world: "
                        + status.raw() + " / " + worldCheck.raw(),
                !status.bool("spectator") && worldCheck.integer("dim") == slotDim && worldCheck.bool("sameInstance"));
        Reply standing = read("stellurgytest satellite place " + satId).requireOk("reading satellite standing");
        scenario().requireArranged("satellite entity stands at its point: " + standing.raw(),
                standing.bool("present") && standing.has("entities") && standing.integer("entities") >= 1);
        return new long[]{satId, slotDim, px, py, pz, sx, sy, sz, bodyDim};
    }

    private void cleanupW3Stage(long[] ids) {
        if (ids == null || ids.length < 9) {
            return;
        }
        long satId = ids[0], slotDim = ids[1], px = ids[2], pz = ids[4], bodyDim = ids[8];
        try {
            arrange("stellurgytest space release " + ids[5] + " " + ids[6] + " " + ids[7]);
        } catch (Exception ignored) {
        }
        try {
            arrange("stellurgytest chunk release " + slotDim + " " + (px >> 4) + " " + (pz >> 4));
        } catch (Exception ignored) {
        }
        try {
            Reply pl = read("stellurgytest satellite place " + satId);
            if (pl.bool("present")) {
                arrange("stellurgytest satellite set-dead " + pl.integer("dim") + " " + satId);
            }
        } catch (Exception ignored) {
        }
    }
}
