package dev.stannismod.stellurgy.test.unit;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.stannismod.stellurgy.ship.archetype.CraftArchetype;
import dev.stannismod.stellurgy.ship.archetype.CraftArchetypes;
import dev.stannismod.stellurgy.ship.decision.DecisionBehaviour;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.Assert.*;

/** External authoring contracts; these tests do not claim physical construction or arrival. */
public class CraftArchetypeTest {
    @Rule public TemporaryFolder externalFiles = new TemporaryFolder();

    /** Inputs are authored from the JSON contract; this is data generation, not a world fixture. */
    private JsonObject description(int index) {
        JsonObject json = new JsonParser().parse("{"
                + "\"id\":\"pack:craft_" + index + "\","
                + "\"generator\":{\"type\":\"stellurgy:box\",\"width\":17,\"height\":7,\"length\":25,"
                + "\"shellThickness\":1,\"shell\":{\"block\":\"minecraft:iron_block\",\"properties\":{}}},"
                + "\"driver\":\"CORE\",\"parts\":[{\"role\":\"pack:computer\",\"mountClass\":\"stellurgy:block\","
                + "\"count\":1,\"state\":{\"block\":\"stellurgy:advancedflightcomputer\",\"properties\":{\"facing\":\"north\"}},\"tileNbt\":\"{}\"}],"
                + "\"doctrine\":{\"minimumIntervalTicks\":20,\"cadenceTicks\":100,"
                + "\"tolerance\":{\"firstDamageFraction\":0.2,\"secondDamageFraction\":0.4,\"forgivenessFractionPerTick\":0},"
                + "\"partThresholds\":{},\"rungs\":[{\"label\":\"first authored rung\",\"when\":[{\"kind\":\"CLASS\",\"class\":\"RED\"}],"
                + "\"commands\":{\"name\":\"pack:attack\",\"motion\":\"HOLD_CONTACT\",\"rangeBlocks\":75,"
                + "\"weapons\":\"ENGAGE\",\"sensors\":\"ACTIVE\",\"classification\":\"RETAIN\",\"maximumContactAgeTicks\":80}},"
                + "{\"label\":\"otherwise patrol\",\"when\":[],\"commands\":{\"name\":\"pack:patrol\",\"motion\":\"HOLD_POSITION\","
                + "\"rangeBlocks\":0,\"weapons\":\"HOLD_FIRE\",\"sensors\":\"PASSIVE\",\"classification\":\"RETAIN\",\"maximumContactAgeTicks\":0}}]}}")
                .getAsJsonObject();
        json.getAsJsonArray("parts").get(0).getAsJsonObject().addProperty("count", index % 11 + 1);
        json.getAsJsonObject("generator").addProperty("width", index % 49 + 5);
        if (index % 2 != 0) {
            json.addProperty("driver", "CREWED");
            json.addProperty("crewNbt", "{}");
        }
        return json;
    }

    @Test
    @Pins("INV-CRAFT-01")
    @Regions(of = "INV-CRAFT-01", value = {"valid description"})
    @RedWitness(member = "Part#Part", at = "count = positive(json, \"count\");", replacedBy = "count = 1;",
            fails = "the authored mount count changed", on = "2026-12-08")
    @RedWitness(member = "CraftArchetype#doctrine",
            at = "rungs.add(new DecisionLadder.Rung(string(row, \"label\"), predicates, commands(object(row, \"commands\"))));",
            replacedBy = "rungs.add(0, new DecisionLadder.Rung(string(row, \"label\"), predicates, commands(object(row, \"commands\"))));",
            fails = "the authored first rung changed", on = "2026-12-08")
    public void countedEquipmentAndOrderedDoctrineComeFromTheExternalDescription() {
        int nonSingleton = 0;
        for (int index = 0; index < 256; index++) {
            JsonObject input = description(index);
            CraftArchetype parsed = CraftArchetype.read(input);
            assertEquals("external id changed at case=" + index, "pack:craft_" + index, parsed.id);
            assertEquals("external hull width changed at case=" + index, index % 49 + 5, parsed.width);
            assertEquals("the authored mount count changed at case=" + index, index % 11 + 1, parsed.parts.get(0).count);
            if (index % 11 != 0) nonSingleton++;
            assertEquals("the authored first rung changed at case=" + index, "first authored rung", parsed.doctrine.ladder.rungs.get(0).label);
            assertEquals("the authored second rung changed at case=" + index, "otherwise patrol", parsed.doctrine.ladder.rungs.get(1).label);
            assertEquals(DecisionBehaviour.Motion.HOLD_CONTACT, parsed.doctrine.ladder.rungs.get(0).behaviour.motion);
            assertEquals("part state was not retained", "north", parsed.parts.get(0).state.properties.get("facing"));
            input.getAsJsonArray("parts").get(0).getAsJsonObject().getAsJsonObject("state")
                    .getAsJsonObject("properties").addProperty("facing", "south");
            assertEquals("a parsed description must not retain mutable authoring JSON", "north", parsed.parts.get(0).state.properties.get("facing"));
        }
        assertTrue("the count-preservation law must see non-singleton mounts", nonSingleton >= 200);
    }

    @Test
    @Pins("INV-CRAFT-01")
    @Regions(of = "INV-CRAFT-01", value = {"missing field", "unknown field", "invalid quantity", "invalid program"})
    @RedWitness(member = "CraftArchetype#fields",
            at = "if (!accepted.contains(entry.getKey())) throw new IllegalArgumentException(\"unknown field \" + entry.getKey());",
            replacedBy = "", fails = "unknown authoring field must be refused", on = "2026-12-08")
    @RedWitness(member = "CraftArchetype#positive", at = "if (value <= 0) throw new IllegalArgumentException(key + \" must be positive\");",
            replacedBy = "", fails = "invalid authoring quantity must be refused", on = "2026-12-08")
    @RedWitness(member = "CraftArchetype#doctrine", at = "positive(json, \"minimumIntervalTicks\")",
            replacedBy = "Math.max(2, positive(json, \"minimumIntervalTicks\"))",
            fails = "invalid program must be refused", on = "2026-12-08")
    public void invalidInputsNeverTurnIntoAReplacementCraftOrPolicy() {
        List<Consumer<JsonObject>> unknown = new ArrayList<>();
        unknown.add(json -> json.addProperty("allegiance", "untrusted"));
        unknown.add(json -> json.getAsJsonObject("generator").addProperty("ambientSpawn", true));
        unknown.add(json -> json.getAsJsonArray("parts").get(0).getAsJsonObject().addProperty("script", "untrusted"));
        unknown.add(json -> json.getAsJsonObject("doctrine").addProperty("targetIdentity", "untrusted"));
        unknown.add(json -> json.getAsJsonObject("doctrine").getAsJsonArray("rungs").get(0).getAsJsonObject()
                .getAsJsonObject("commands").addProperty("liveTarget", "untrusted"));
        for (int index = 0; index < unknown.size(); index++) {
            JsonObject input = description(index);
            unknown.get(index).accept(input);
            refuses(input, "unknown authoring field must be refused", index);
        }
        for (String missing : new String[]{"id", "generator", "driver", "parts", "doctrine"}) {
            JsonObject input = description(0);
            input.remove(missing);
            refuses(input, "missing authoring field must be refused: " + missing, 0);
        }
        for (int count : new int[]{0, -1, Integer.MIN_VALUE}) {
            JsonObject input = description(0);
            input.getAsJsonArray("parts").get(0).getAsJsonObject().addProperty("count", count);
            refuses(input, "invalid authoring quantity must be refused", count);
        }
        JsonObject fractional = description(0);
        fractional.getAsJsonObject("generator").addProperty("width", 9.5);
        refuses(fractional, "fractional block dimensions must be refused", 0);
        JsonObject cadence = description(0);
        cadence.getAsJsonObject("doctrine").addProperty("minimumIntervalTicks", 1);
        refuses(cadence, "invalid program must be refused", 0);
        JsonObject route = description(0);
        JsonObject commands = route.getAsJsonObject("doctrine").getAsJsonArray("rungs").get(0).getAsJsonObject().getAsJsonObject("commands");
        commands.addProperty("motion", "ROUTE");
        commands.add("route", new JsonParser().parse("{\"verb\":\"GO_TO\",\"target\":{\"kind\":\"SHIP\",\"identity\":\"untrusted\"}}"));
        refuses(route, "live-subject route must be refused", 0);
    }

    private void refuses(JsonObject input, String message, int index) {
        boolean refused = false;
        try { CraftArchetype.read(input); }
        catch (IllegalArgumentException expected) { refused = true; }
        assertTrue(message + " case=" + index, refused);
    }

    @Test
    @Pins("INV-CRAFT-01")
    @Regions(of = "INV-CRAFT-01", value = {"valid description", "invalid program"})
    @RedWitness(member = "CraftArchetype#route",
            at = "if (!cell.isJsonNull() && frame == null) throw new IllegalArgumentException(\"invalid route cell key\");",
            replacedBy = "", fails = "an invalid cell key must not become an unframed route", on = "2026-12-08")
    public void malformedCellNamesDoNotEraseTheAuthoredReferenceFrame() {
        for (String key : new String[]{"", "0_0", "x_2_3", "1_2_3_4", "9223372036854775808_0_0", "0_1_"}) {
            JsonObject input = description(0);
            JsonObject command = input.getAsJsonObject("doctrine").getAsJsonArray("rungs").get(0).getAsJsonObject().getAsJsonObject("commands");
            command.addProperty("motion", "ROUTE");
            JsonObject route = new JsonParser().parse("{\"verb\":\"GO_TO\",\"target\":{\"kind\":\"REGION\",\"dimension\":0,"
                    + "\"cell\":null,\"x\":10,\"y\":64,\"z\":20}}").getAsJsonObject();
            route.getAsJsonObject("target").addProperty("cell", key);
            command.add("route", route);
            refuses(input, "an invalid cell key must not become an unframed route: " + key, 0);
        }
        for (String key : new String[]{null, "0_0_0", "1_-2_3"}) {
            JsonObject input = description(0);
            JsonObject command = input.getAsJsonObject("doctrine").getAsJsonArray("rungs").get(0).getAsJsonObject().getAsJsonObject("commands");
            command.addProperty("motion", "ROUTE");
            JsonObject route = new JsonParser().parse("{\"verb\":\"GO_TO\",\"target\":{\"kind\":\"REGION\",\"dimension\":0,"
                    + "\"cell\":null,\"x\":10,\"y\":64,\"z\":20}}").getAsJsonObject();
            if (key != null) route.getAsJsonObject("target").addProperty("cell", key);
            command.add("route", route);
            assertNotNull("explicit null and valid logical cells must remain representable: " + key,
                    CraftArchetype.read(input).doctrine.ladder.rungs.get(0).behaviour.route);
        }
    }

    @Test
    @Pins("INV-CRAFT-02")
    @Regions(of = "INV-CRAFT-02", value = {"external file", "code registration", "missing id"})
    @RedWitness(member = "CraftArchetypes#load", at = "definitions.putAll(candidate);", replacedBy = "",
            fails = "external file must reach the same registry", on = "2026-12-08")
    @RedWitness(member = "CraftArchetypes#get", at = "return Optional.ofNullable(definitions.get(id));",
            replacedBy = "return Optional.ofNullable(definitions.getOrDefault(id, definitions.values().stream().findFirst().orElse(null)));",
            fails = "missing id acquired a fallback", on = "2026-12-08")
    public void codeAndAnExternalUtf8FileUseOneRegistryWithoutMissingIdFallbacks() throws Exception {
        CraftArchetypes registry = new CraftArchetypes();
        assertFalse("an empty registry must keep a missing id absent", registry.get("pack:absent").isPresent());
        CraftArchetype code = CraftArchetype.read(description(0));
        registry.register(code);
        Path directory = externalFiles.newFolder("craft-descriptions").toPath();
        JsonObject external = description(1);
        external.getAsJsonObject("doctrine").getAsJsonArray("rungs").get(0).getAsJsonObject().addProperty("label", "patrol \u03c0");
        Files.write(directory.resolve("external.json"), external.toString().getBytes(StandardCharsets.UTF_8));
        registry.load(directory);
        assertTrue("external file must reach the same registry", registry.get("pack:craft_1").isPresent());
        assertSame("code registration was replaced", code, registry.get("pack:craft_0").get());
        assertEquals("external UTF-8 data changed", "patrol \u03c0", registry.get("pack:craft_1").get().doctrine.ladder.rungs.get(0).label);
        for (int index = 2; index < 20; index++) assertFalse("missing id acquired a fallback " + index, registry.get("pack:craft_" + index).isPresent());
    }

    @Test
    @Pins("INV-CRAFT-02")
    @Regions(of = "INV-CRAFT-02", value = {"code registration", "duplicate id", "malformed batch"})
    @RedWitness(member = "CraftArchetypes#load", at = "candidate.putIfAbsent(definition.id, definition)",
            replacedBy = "definitions.putIfAbsent(definition.id, definition)",
            fails = "a refused batch leaked an earlier file", on = "2026-12-08")
    @RedWitness(member = "CraftArchetypes#register",
            at = "if (definitions.containsKey(definition.id)) throw new IllegalArgumentException(\"duplicate craft archetype \" + definition.id);",
            replacedBy = "", fails = "duplicate code registration must be refused", on = "2026-12-08")
    @RedWitness(member = "CraftArchetypes#load", at = "if (candidate.putIfAbsent(definition.id, definition) != null)",
            replacedBy = "if (candidate.putIfAbsent(definition.id, definition) != null && false)",
            fails = "duplicate file id must refuse the batch", on = "2026-12-08")
    public void aBadLaterFileCannotPartiallyInstallTheDirectory() throws Exception {
        CraftArchetypes registry = new CraftArchetypes();
        CraftArchetype code = CraftArchetype.read(description(0));
        registry.register(code);
        Path directory = externalFiles.newFolder("atomic-batch").toPath();
        Files.write(directory.resolve("00-valid.json"), description(1).toString().getBytes(StandardCharsets.UTF_8));
        JsonObject malformed = description(2);
        malformed.addProperty("unknown", true);
        Files.write(directory.resolve("01-invalid.json"), malformed.toString().getBytes(StandardCharsets.UTF_8));
        boolean refused = false;
        try { registry.load(directory); }
        catch (IllegalArgumentException expected) { refused = true; }
        assertTrue("malformed batch must be refused", refused);
        assertFalse("a refused batch leaked an earlier file", registry.get("pack:craft_1").isPresent());
        assertSame("prior code definition changed during a refused load", code, registry.get(code.id).get());
        refused = false;
        try { registry.register(CraftArchetype.read(description(0))); }
        catch (IllegalArgumentException expected) { refused = true; }
        assertTrue("duplicate code registration must be refused", refused);
        Files.write(directory.resolve("01-invalid.json"), description(0).toString().getBytes(StandardCharsets.UTF_8));
        refused = false;
        try { registry.load(directory); }
        catch (IllegalArgumentException expected) { refused = true; }
        assertTrue("duplicate file id must refuse the batch", refused);
        assertEquals("refused loads must retain exactly the original code registration", 1, registry.snapshot().size());
    }
}
