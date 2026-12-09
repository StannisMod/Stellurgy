package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.ScenarioRockets;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.After;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.*;

public class ServiceStationStandaloneTransactionTest extends AbstractSharedServerTest {
    private final ScenarioRockets rockets = ScenarioRockets.of(commands(), evictionReports());
    private final List<String> heldChunks = new ArrayList<>();

    /** The smallest ingredient count that makes a partial supply meaningful: one full slot and one
     * short one, so the queued verdict below cannot pass on a single lucky row. Count in ingredient
     * slots. Source: the partial-supply design of the transaction scenario. */
    private static final int MIN_PARTIAL_SUPPLY_INGREDIENTS = 2;
    private boolean ownsLinkerUser;

    @After
    public void releaseOwnedFixtures() throws Exception {
        try {
            if (ownsLinkerUser) act("stellurgytest player release").requireOk();
            rockets.disposeStanding();
        } finally {
            for (String chunk : heldChunks) arrange("stellurgytest chunk release " + chunk).requireOk();
        }
    }

    @Pins({"INV-INFRA-06", "INV-INFRA-07"})
    @RedWitness(together = {
            @RedWitness.Site(member = "TileRocketServiceStation#performFunction", at = "if (linkedRocket instanceof EntityRocket)", replacedBy = "if (Boolean.TRUE)"),
            @RedWitness.Site(member = "TileRocketServiceStation#performFunction", at = "getEquivalentPower() && linkedRocket != null", replacedBy = "getEquivalentPower()"),
            @RedWitness.Site(member = "TileRocketServiceStation#tryStandaloneRepair", at = "if (partsToRepair.isEmpty()) { return false; }", replacedBy = "if (Boolean.FALSE) { return false; }")},
            fails = "an unlinked powered station must finish without an error", on = "2026-11-27")
    @RedWitness(member = "TileRocketServiceStation#unlinkRocket", at = "linkedRocket = null;", replacedBy = "",
            fails = "disconnecting must release the linked rocket", on = "2026-11-27")
    @RedWitness(member = "TileRocketServiceStation#unlinkRocket", at = "dropRepairStats();", replacedBy = "",
            fails = "disconnecting must clear the old repair queue", on = "2026-11-27")
    @Test
    public void unlinkedWorkIsSafeAndDisconnectReleasesAnExistingRepairQueue() throws Exception {
        FixtureSite site = site();
        String at = placePoweredStation(site);
        assertEquals("the fresh station must have no linked rocket", -1, state(at).integer("linkedRocketId"));
        assertEquals("the fresh station must have no repair queue", 0, state(at).integer("partsToRepairCount"));
        assertTrue("an unlinked powered station must finish without an error",
                act("stellurgytest infra service-perform-function " + at).ok());
        assertEquals("unlinked work must leave the queue empty", 0, state(at).integer("partsToRepairCount"));
        int rocket = rockets.assembleAt(site, command -> act(command).raw(), "simple", 2, 10,
                "the worn craft whose repair ownership will be released");
        arrange("stellurgytest infra inject-broken-part " + rocket + " 5").requireOk();
        arrange("stellurgytest infra link " + at + " " + rocket).requireOk();
        requireArranged("a real worn part must be queued before disconnecting", state(at).integer("partsToRepairCount") == 1);
        act("stellurgytest player ensure-fake " + site.dim + " " + site.x + " " + (site.y + 1) + " " + site.z).requireOk();
        ownsLinkerUser = true;
        act("stellurgytest infra service-start-link " + at).requireOk();
        Reply disconnected = state(at);
        assertEquals("disconnecting must release the linked rocket", -1, disconnected.integer("linkedRocketId"));
        assertEquals("disconnecting must clear the old repair queue", 0, disconnected.integer("partsToRepairCount"));
        assertTrue("an unlinked powered station must finish without an error",
                act("stellurgytest infra service-perform-function " + at).ok());
        assertEquals("unlinked work must not revive the old queue", 0, state(at).integer("partsToRepairCount"));
    }

    @Pins("INV-INFRA-09")
    @RedWitness(member = "TileRocketServiceStation#consumeStandaloneMaterials", at = "if (!simulate)", replacedBy = "if (Boolean.TRUE)",
            fails = "insufficient materials must not be consumed", on = "2026-11-27")
    @RedWitness(member = "TileRocketServiceStation#tryStandaloneRepair",
            at = "if (!consumeStandaloneMaterials(recipe, worn, mult, true))",
            replacedBy = "if (Boolean.FALSE)", fails = "insufficient materials must leave the part queued", on = "2026-11-27")
    @RedWitness(member = "TileRocketServiceStation#tryStandaloneRepair", at = "consumeStandaloneMaterials(recipe, worn, mult, false);",
            replacedBy = "", fails = "a completed standalone repair must pay its material cost", on = "2026-11-27")
    @RedWitness(member = "TileRocketServiceStation#tryStandaloneRepair", at = "part.setStage(0);", replacedBy = "",
            fails = "the successful control must actually restore the worn part", on = "2026-11-27")
    @Test
    public void insufficientMaterialsStayUntouchedAndOnlyACompletePaymentRepairsThePart() throws Exception {
        FixtureSite site = site();
        String at = placePoweredStation(site);
        int rocket = rockets.assembleAt(site, command -> act(command).raw(), "simple", 2, 10,
                "the worn craft repaired from the station's own materials");
        Reply injected = arrange("stellurgytest infra inject-broken-part " + rocket + " 5");
        injected.requireOk();
        int[] partPos = injected.blockPos("partPos");
        String partKey = partPos[0] + "," + partPos[1] + "," + partPos[2];
        Events events = new Events(command -> read(command).raw(),
                ticks -> GameTicks.advanceWorld(client(), site.dim, ticks), evictionReports());
        long initialMark = events.mark();
        arrange("stellurgytest infra link " + at + " " + rocket).requireOk();
        Reply emptyAttempt = work(events, initialMark, site, rocket, new ArrayList<String>());
        assertEquals("insufficient materials must leave the part queued", 1, emptyAttempt.integer("queueAfter"));
        List<String> recipes = Events.recordsWhereAll(events.since(initialMark, "service_recipe_selected"),
                "x", Integer.toString(site.x + 16), "worldTick", emptyAttempt.text("worldTick"), "rocket", Integer.toString(rocket));
        requireArranged("the attempt must expose its actual selected repair recipe", recipes.size() == 1);
        Reply selected = Reply.of(recipes.get(0));
        requireArranged("this worn part must have a registered repair recipe", selected.bool("found"));
        List<Material> materials = materials(selected);
        int slots = read("stellurgytest infra service-repair-info " + at + " " + rocket).objectArray("slots").length;
        requireArranged("a partially supplied transaction needs at least two material ingredients",
                materials.size() >= MIN_PARTIAL_SUPPLY_INGREDIENTS && materials.size() <= slots);
        List<String> partialInputs = new ArrayList<>();
        long partialMark = events.mark();
        for (int slot = 0; slot < materials.size(); slot++) {
            Material material = materials.get(slot);
            int supplied = material.neededItems - (slot == materials.size() - 1 ? 1 : 0);
            fill(at, slot, material, supplied);
            partialInputs.add("input" + slot);
            partialInputs.add(Integer.toString(supplied));
        }
        Reply partial = work(events, partialMark, site, rocket, partialInputs);
        for (int slot = 0; slot < materials.size(); slot++) {
            assertEquals("insufficient materials must not be consumed: " + partial,
                    partial.integer("input" + slot), partial.integer("output" + slot));
        }
        assertEquals("insufficient materials must leave the part queued", 1, partial.integer("queueAfter"));
        assertEquals("an unpaid repair must leave the wear unchanged", 5, partStage(at, rocket, partKey));
        List<String> fullInputs = new ArrayList<>();
        long fullMark = events.mark();
        for (int slot = 0; slot < materials.size(); slot++) {
            fill(at, slot, materials.get(slot), materials.get(slot).neededItems);
            fullInputs.add("input" + slot);
            fullInputs.add(Integer.toString(materials.get(slot).neededItems));
        }
        Reply paid = work(events, fullMark, site, rocket, fullInputs);
        for (int slot = 0; slot < materials.size(); slot++) {
            assertEquals("a completed standalone repair must pay its material cost", 0, paid.integer("output" + slot));
        }
        assertEquals("the successful control must actually restore the worn part", 0, partStage(at, rocket, partKey));
        assertEquals("a paid repair must leave the queue", 0, paid.integer("queueAfter"));
    }

    private String placePoweredStation(FixtureSite site) throws Exception {
        for (int cx = (site.x - 4) >> 4; cx <= (site.x + 27) >> 4; cx++) {
            for (int cz = (site.z - 5) >> 4; cz <= (site.z + 12) >> 4; cz++) {
                String chunk = site.dim + " " + cx + " " + cz;
                arrange("stellurgytest chunk forceload " + chunk).requireOk();
                heldChunks.add(chunk);
            }
        }
        FixtureSite.openAir(site.dim, site.x + 16, site.z).requireClear(command -> arrange(command).raw(), 5, 5,
                "the standalone station and its assembler scan must have no other machine in range");
        String at = site.dim + " " + (site.x + 16) + " " + (site.y + 1) + " " + site.z;
        arrange("stellurgytest place " + at + " stellurgy:serviceStation").requireOk();
        arrange("stellurgytest place " + site.dim + " " + (site.x + 17) + " " + (site.y + 1) + " " + site.z + " minecraft:redstone_block").requireOk();
        arrange("stellurgytest energy inject " + at + " 10000").requireOk();
        requireArranged("the station must actually receive redstone power",
                read("stellurgytest infra service-repair-info " + at + " none").bool("powered"));
        return at;
    }

    private Reply state(String at) throws Exception {
        return read("stellurgytest infra service-state " + at);
    }

    private Reply work(Events events, long mark, FixtureSite site, int rocket, List<String> inputs) throws Exception {
        List<String> fields = new ArrayList<>();
        java.util.Collections.addAll(fields, "dim", Integer.toString(site.dim), "x", Integer.toString(site.x + 16),
                "y", Integer.toString(site.y + 1), "z", Integer.toString(site.z), "rocket", Integer.toString(rocket), "queueBefore", "1");
        fields.addAll(inputs);
        return Reply.of(events.awaitRecordWithFields(mark, "service_work_completed",
                "the owned station must complete an actual work attempt with these supplied inputs", 120,
                fields.toArray(new String[0])));
    }

    private List<Material> materials(Reply selected) {
        List<Material> materials = new ArrayList<>();
        com.google.gson.JsonArray inputs = new com.google.gson.JsonParser().parse(selected.raw()).getAsJsonObject().getAsJsonArray("inputs");
        double multiplier = Double.parseDouble(selected.text("multiplier"));
        for (com.google.gson.JsonElement slot : inputs) {
            com.google.gson.JsonArray variants = slot.getAsJsonArray();
            boolean partSlot = false;
            for (com.google.gson.JsonElement variant : variants) {
                Reply item = Reply.of(variant.toString());
                // the producer always writes wornItem and wornMeta on the selected recipe and item,
                // meta and count on every ingredient variant, so a row without them is not one this
                // producer makes
                if (item.text("item").equals(selected.text("wornItem")) && item.integer("meta") == selected.integer("wornMeta")) partSlot = true;
            }
            if (!partSlot && variants.size() > 0) {
                Reply first = Reply.of(variants.get(0).toString());
                int needed = (int) Math.ceil(first.integer("count") * multiplier);
                requireArranged("a charged ingredient needs a positive material quantity", needed > 0);
                materials.add(new Material(first.text("item"), first.integer("meta"), needed));
            }
        }
        return materials;
    }

    private void fill(String at, int slot, Material material, int count) throws Exception {
        Reply supplied = arrange("stellurgytest infra service-repair-fill " + at + " " + slot + " " + material.item
                + " " + count + " " + material.meta);
        supplied.requireOk();
        requireArranged("the real material slot must hold the requested quantity", supplied.integer("count") == count);
    }

    private int partStage(String at, int rocket, String key) throws Exception {
        return read("stellurgytest infra service-repair-info " + at + " " + rocket).element("parts", "key", key).integer("stage");
    }

    private final class Material {
        final String item;
        final int meta;
        final int neededItems;

        Material(String item, int meta, int neededItems) {
            this.item = item;
            this.meta = meta;
            this.neededItems = neededItems;
        }
    }
}
