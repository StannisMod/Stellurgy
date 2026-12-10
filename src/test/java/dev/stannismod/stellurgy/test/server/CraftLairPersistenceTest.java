package dev.stannismod.stellurgy.test.server;

import com.github.stannismod.forge.testing.junit.AbstractMechanicsTest;
import com.github.stannismod.forge.testing.server.RealDedicatedServerHarness;
import com.github.stannismod.forge.testing.server.ServerRoot;
import com.github.stannismod.forge.testing.server.TestClient;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.stannismod.stellurgy.ship.archetype.CraftLairData;
import dev.stannismod.stellurgy.test.ArrangementFailure;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.EvictionReports;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.client.GameDirSeed;
import dev.stannismod.stellurgy.test.contract.OwnBoot;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import net.minecraft.nbt.JsonToNBT;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.*;

/** Real save/restart is the subject, so stopping a server shared with other methods would invalidate them. */
@OwnBoot(reason = OwnBoot.Reason.SERVER_RESTART)
public class CraftLairPersistenceTest extends AbstractMechanicsTest {
    /**
     * INV-CRAFT-06/07 world seams: external selector -> loaded-cell tick -> overworld data -> restart.
     * The pure habitat/refill sweeps live in the fast owner; this stages full density and actual
     * generated belts and actual ship lifecycle edges. It does not prove automatic lair realization,
     * cell-claim handoff, touch detection or arrival.
     */
    @Test
    @Pins({"INV-CRAFT-05", "INV-CRAFT-06", "INV-CRAFT-07"})
    @Regions(of = "INV-CRAFT-05", value = {"physical identity", "queued appearance"})
    @Regions(of = "INV-CRAFT-06", value = {"full density"})
    @Regions(of = "INV-CRAFT-07", value = {"new site", "repeat discovery", "saved survivors and losses", "unread disk", "physical handoff"})
    @RedWitness(member = "Stellurgy#serverStarted", at = "\"craft-lairs.json\"",
            replacedBy = "\"missing-craft-lairs.json\"", fails = "Eligible belts create logical lairs", on = "2026-12-08")
    @RedWitness(member = "SpaceSubsystemEvents#onServerTick",
            at = "dev.stannismod.stellurgy.ship.archetype.CraftLairData.get(overworld).tick( dev.stannismod.stellurgy.universe.UniverseRegistry.get(overworld), mgr.loadedCells().keySet(), SpaceSubsystem.spaceClock(), config.craftLairDensity, config.craftLairRefillTicks);",
            replacedBy = "", fails = "Eligible belts create logical lairs", on = "2026-12-08")
    @RedWitness(member = "CraftLairData#get", at = "storage.setData(STORAGE_KEY, data);",
            replacedBy = "", fails = "Eligible belts create logical lairs", on = "2026-12-08")
    @RedWitness(member = "CraftLairData#writeToNBT", at = "out.setTag(\"lairs\", records);",
            replacedBy = "out.setTag(\"lairs\", new net.minecraft.nbt.NBTTagList());",
            fails = "Saved lairs survive a real restart", on = "2026-12-08")
    @RedWitness(member = "CraftLairData#discover", at = "if (existing != null) return existing;",
            replacedBy = "", fails = "Loss leaves one replacement debt", on = "2026-12-08")
    @RedWitness(member = "CraftLairData#get",
            at = "if (!data.decoded) throw new IllegalStateException(\"saved craft lairs could not be decoded; refusing an empty replacement\");",
            replacedBy = "", fails = "Unread saved lairs must not boot as an empty population", on = "2026-12-08")
    @RedWitness(member = "SpaceSubsystemEvents#onLairShipNamed", at = ".physicalShipNamed(event.durableId)",
            replacedBy = ".physicalShipNamed(new java.util.UUID(0, 0))", fails = "The real naming edge completes its associated sortie", on = "2026-12-08")
    @RedWitness(member = "SpaceSubsystemEvents#onShipUnnamed", at = ".physicalShipLost(event.durableId, SpaceSubsystem.spaceClock())",
            replacedBy = ".physicalShipLost(new java.util.UUID(0, 0), SpaceSubsystem.spaceClock())", fails = "The real terminal edge charges its own loss", on = "2026-12-08")
    public void generatedLairsUseNoExtraSlotAndSurviveARealRestartWithTheirLosses() throws Exception {
        GameDirSeed seed = GameDirSeed.forTheSharedHarness();
        seed.craftArchetype("idle-core.json", new String(Files.readAllBytes(
                Paths.get("docs/examples/craft-archetypes/idle-core.json")), StandardCharsets.UTF_8), getClass());
        JsonObject rule = new JsonObject();
        // Broad habitat is an explicit wiring fixture: every real belt with known stellar data qualifies.
        rule.addProperty("minimumStellarDistanceUnits", 1);
        rule.addProperty("maximumStellarIrradianceEarths", Double.MAX_VALUE);
        JsonObject stock = new JsonObject();
        stock.addProperty("example:idle_core", 3);
        rule.add("population", stock);
        seed.craftLairRule(rule.toString(), getClass());
        // Forge quotes category names containing spaces; these are raw file tokens in GameDirSeed.
        seed.config("\"world and ore generation\"", "D:craftLairDensity", 1, getClass());
        seed.config("\"world and ore generation\"", "I:craftLairRefillTicks", 0, getClass());
        ServerRoot root = ServerRoot.fresh("forge-craft-lair-restart-").seed(seed);
        Map<JsonObject, Reply> saved;
        JsonObject changedSite;
        String sectors;
        try {
            try (RealDedicatedServerHarness first = RealDedicatedServerHarness.startWith(harnessBoot(), root, false)) {
                TestClient client = first.client();
                Reply baseline = read(client, "stellurgytest craft-lair-reading");
                ArrangementFailure.requireArranged("This fresh world must have no bound cells or discovered lairs: " + baseline,
                        baseline.integer("loadedCells") == 0 && baseline.objectArray("records").length == 0);
                ArrangementFailure.requireArranged("The declared full-density/no-refill inputs must load: " + baseline,
                        baseline.number("density") == 1 && baseline.longInteger("refillTicks") == 0);
                // A radius of one surveys the 27 neighbouring coarse territories through the real habitat.
                Reply prediction = read(client, "stellurgytest craft-lair-find 1");
                ArrangementFailure.requireArranged("The external habitat must select at least one actual belt: " + prediction,
                        prediction.bool("found") && prediction.bool("configuredFile") && prediction.objectArray("fileCandidates").length > 0);
                Reply anchor = Reply.of(prediction.object("anchor"));
                sectors = anchor.longInteger("sx") + " " + anchor.longInteger("sy") + " " + anchor.longInteger("sz");
                activateSystem(client, sectors);
                Reply discovered = read(client, "stellurgytest craft-lair-reading");
                Map<JsonObject, Reply> actual = records(discovered);
                assertEquals("Eligible belts create logical lairs", prediction.objectArray("fileCandidates").length, actual.size());
                for (String candidate : prediction.objectArray("fileCandidates"))
                    assertTrue("Selector addresses reach the world store", actual.containsKey(new JsonParser().parse(candidate).getAsJsonObject()));
                assertEquals("Idle populations allocate no slot beyond the input cell", baseline.integer("loadedCells") + 1, discovered.integer("loadedCells"));
                assertEquals("Idle populations create no physical ledger ship", baseline.integer("ledgerShips"), discovered.integer("ledgerShips"));
                checkPhysicalHandoff(client, anchor.text("cell"));
                changedSite = actual.keySet().iterator().next();
                Reply position = Reply.of(changedSite.toString());
                arrange(client, "stellurgytest craft-lair-fixture " + position.text("cell") + " "
                        + position.integer("lx") + " " + position.integer("ly") + " " + position.integer("lz")
                        + " example:idle_core {energy:77,history:\"contact-9\"}");
                saved = records(read(client, "stellurgytest craft-lair-reading"));
                checkSpentStock(saved.get(changedSite));
                arrange(client, "stellurgytest space release " + sectors);
            }
            assertTrue("The overworld wrote the real lair data file", root.exists(
                    ServerRoot.LEVEL_NAME + "/data/" + CraftLairData.STORAGE_KEY + ".dat"));
            root.keepAside("before-lair-restart");
            try (RealDedicatedServerHarness second = RealDedicatedServerHarness.startWith(harnessBoot(), root, false)) {
                Reply restored = read(second.client(), "stellurgytest craft-lair-reading");
                Map<JsonObject, Reply> loaded = records(restored);
                assertEquals("Saved lairs survive a real restart", saved.keySet(), loaded.keySet());
                for (JsonObject site : saved.keySet()) {
                    Reply before = saved.get(site), after = loaded.get(site);
                    assertEquals("Restart preserves available stock", json(before.object("fresh")), json(after.object("fresh")));
                    assertEquals("Restart preserves replacement debt", json(before.object("missing")), json(after.object("missing")));
                }
                checkSpentStock(loaded.get(changedSite));
                assertEquals("Restarted idle populations hold no cells", 0, restored.integer("loadedCells"));
                assertEquals("Restarted idle populations create no physical ships", 0, restored.integer("ledgerShips"));
                activateSystem(second.client(), sectors);
                Map<JsonObject, Reply> rediscovered = records(read(second.client(), "stellurgytest craft-lair-reading"));
                assertEquals("Repeat discovery preserves the same named sites", saved.keySet(), rediscovered.keySet());
                checkSpentStock(rediscovered.get(changedSite));
                arrange(second.client(), "stellurgytest space release " + sectors);
            }
            root.keepAside("before-unread-lair-save");
            root.editBinaryWhileDown(SavedWorldNbtEdit.craftLairs(savedRoot -> {
                savedRoot.getCompoundTag("data").setString("lairs", "not a record list");
                return savedRoot;
            }));
            boolean bootedWithUnreadSave = false;
            try (RealDedicatedServerHarness refused = RealDedicatedServerHarness.startWith(harnessBoot(), root, false)) {
                // The vanilla ready message precedes FMLServerStarted. A bridge read requires its completion.
                read(refused.client(), "stellurgytest craft-lair-reading");
                bootedWithUnreadSave = true;
            } catch (java.io.IOException | AssertionError expectedRefusal) {
                System.out.println("Unread-save boot outcome: " + expectedRefusal);
            }
            assertFalse("Unread saved lairs must not boot as an empty population", bootedWithUnreadSave);
            String failedBootLog = new String(Files.readAllBytes(
                    RealDedicatedServerHarness.preservedLogPath()), StandardCharsets.UTF_8);
            assertTrue("The refusal must name the actual unread world store, not an unrelated boot failure",
                    failedBootLog.contains("saved craft lairs could not be decoded; refusing an empty replacement"));
        } finally {
            root.delete();
        }
    }

    /** Instrument: stage a queued hull and observe actual substrate edges; no synthetic lifecycle publication. */
    private void checkPhysicalHandoff(TestClient client, String cell) throws Exception {
        Events events = new Events(command -> String.join("\n", client.read(command)),
                ticks -> GameTicks.advance(client, GameTicks.server(), ticks), new EvictionReports());
        long mark = events.markInstrumented();
        Reply queued = arrange(client, "stellurgytest craft-lair-queue-fixture " + cell + " example:idle_core 1000 200 1000");
        String ship = queued.text("ship");
        // A queued assembly and a marked discard are consumed by the next world tick; Events samples in steps of five.
        events.awaitRecordWithFields(mark, "ship_lifecycle", "the arranged hull's actual naming", 5,
                "edge", "named", "durable", ship, "cause", "ASSEMBLED");
        JsonObject position = json(queued.object("position"));
        Reply named = records(read(client, "stellurgytest craft-lair-reading")).get(position);
        assertEquals("The real naming edge completes its associated sortie", "NAMED", Reply.of(named.objectArray("activeShips")[0]).text("phase"));
        mark = events.mark();
        arrange(client, "stellurgytest vs destroy-ship " + queued.integer("dim") + " " + ship);
        events.awaitRecordWithFields(mark, "ship_lifecycle", "the arranged hull's actual terminal edge", 5,
                "edge", "unnamed", "durable", ship, "cause", "DESTROYED");
        Reply lost = records(read(client, "stellurgytest craft-lair-reading")).get(position);
        assertEquals("The real terminal edge charges its own loss", 1, Reply.of(lost.object("missing")).integer("example:idle_core"));
        assertEquals("A terminal ship leaves no active association", 0, lost.integer("active"));
    }

    /** Instrument: bind one input system and link its actual completed callback, never a population outcome. */
    private void activateSystem(TestClient client, String sectors) throws Exception {
        Events events = new Events(command -> String.join("\n", client.read(command)),
                ticks -> GameTicks.advance(client, GameTicks.server(), ticks), new EvictionReports());
        long mark = events.markInstrumented();
        Reply occupied = arrange(client, "stellurgytest space occupy " + sectors);
        ArrangementFailure.requireArranged("The input cell must be live: " + occupied, occupied.bool("ok") && occupied.bool("worldLoaded"));
        // Events.await samples in five-tick steps; one sample covers the next completed END callback.
        events.await(mark, "craft_lair_tick", "The loaded-cell discovery phase completes", 5);
    }

    /** Instrument: parse the recorder's actual population partition without invoking its disk writer. */
    private Map<JsonObject, Reply> records(Reply observation) {
        Map<JsonObject, Reply> out = new LinkedHashMap<>();
        for (String item : observation.objectArray("records")) {
            Reply record = Reply.of(item);
            JsonObject position = json(record.object("position"));
            assertNull("A world store exposes one record per named address", out.put(position, record));
        }
        return out;
    }

    private void checkSpentStock(Reply record) throws Exception {
        assertNotNull("The arranged lair remains addressable", record);
        assertEquals("Loss leaves one replacement debt", 1, Reply.of(record.object("missing")).integer("example:idle_core"));
        assertEquals("Loss and folded survivor leave one fresh craft", 1, Reply.of(record.object("fresh")).integer("example:idle_core"));
        assertEquals("A folded survivor is not refilled as fresh", 1, record.objectArray("folded").length);
        Reply survivor = Reply.of(record.objectArray("folded")[0]);
        net.minecraft.nbt.NBTTagCompound state = JsonToNBT.getTagFromJson(survivor.text("stateNbt"));
        assertEquals("Folded state preserves spent resources", 77, state.getInteger("energy"));
        assertEquals("Folded state preserves contact history", "contact-9", state.getString("history"));
    }

    private Reply read(TestClient client, String command) throws Exception {
        return Reply.answering(command, client.read(command)).requireOk();
    }

    private Reply arrange(TestClient client, String command) throws Exception {
        return Reply.answering(command, client.arrange(command)).requireOk();
    }

    private JsonObject json(String text) { return new JsonParser().parse(text).getAsJsonObject(); }
}
