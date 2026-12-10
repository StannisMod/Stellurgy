package dev.stannismod.stellurgy.command.test;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import dev.stannismod.stellurgy.Stellurgy;
import dev.stannismod.stellurgy.api.StellurgyConfiguration;
import dev.stannismod.stellurgy.ship.archetype.CraftLairData;
import dev.stannismod.stellurgy.ship.archetype.CraftLairRule;
import dev.stannismod.stellurgy.ship.archetype.CraftPopulation;
import dev.stannismod.stellurgy.space.GalacticCoord;
import dev.stannismod.stellurgy.space.SpaceSubsystem;
import dev.stannismod.stellurgy.universe.UniverseRegistry;
import net.minecraft.nbt.JsonToNBT;
import net.minecraft.nbt.NBTException;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.WorldServer;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Reads live lair records independently of their disk writer; fixtures arrange logical save input only. */
public final class CraftLairReading {
    public static Map<String, Object> read(WorldServer overworld, GalacticCoord query) {
        CraftLairData data = CraftLairData.get(overworld);
        SpaceSubsystem space = Stellurgy.spaceSubsystem();
        if (space == null) throw new IllegalStateException("space subsystem unavailable for lair observation");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("clock", SpaceSubsystem.spaceClock());
        out.put("loadedCells", space.manager.loadedCellCount());
        out.put("ledgerShips", space.ledger.snapshot().size());
        out.put("density", StellurgyConfiguration.getCurrentConfig().craftLairDensity);
        out.put("refillTicks", StellurgyConfiguration.getCurrentConfig().craftLairRefillTicks);
        List<Map<String, Object>> records = new ArrayList<>();
        for (CraftLairData.Lair lair : data.snapshot()) {
            Map<String, Object> record = new LinkedHashMap<>();
            record.put("position", position(lair.site));
            record.put("fresh", lair.population.freshStock());
            record.put("missing", lair.population.missingStock());
            record.put("active", lair.population.activeSorties().size());
            List<Map<String, Object>> physical = new ArrayList<>();
            for (CraftPopulation.Sortie sortie : lair.population.activeSorties().values()) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("serial", sortie.serial);
                item.put("phase", sortie.physicalState.name());
                sortie.shipId().ifPresent(id -> item.put("ship", id.toString()));
                physical.add(item);
            }
            record.put("activeShips", physical);
            List<Map<String, Object>> folded = new ArrayList<>();
            for (CraftPopulation.Sortie survivor : lair.population.foldedSurvivors().values()) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("serial", survivor.serial);
                item.put("archetype", survivor.archetype);
                item.put("stateNbt", survivor.survivorState().get().toString());
                folded.add(item);
            }
            record.put("folded", folded);
            records.add(record);
        }
        out.put("records", records);
        Path file = Paths.get("config", StellurgyConfiguration.configFolder, "craft-lairs.json");
        out.put("configuredFile", Files.isRegularFile(file));
        List<Map<String, Object>> candidates = new ArrayList<>();
        if (query != null && Files.isRegularFile(file)) {
            // This is the file's selector output, independently of whether startup installed it in the store.
            try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                JsonElement json = new JsonParser().parse(reader);
                if (!json.isJsonObject()) throw new IllegalArgumentException("lair stock file must contain an object");
                CraftLairRule rule = CraftLairRule.read(json.getAsJsonObject(), Stellurgy.serverState().craftArchetypes);
                UniverseRegistry universe = UniverseRegistry.get(overworld);
                java.util.Optional<GalacticCoord> anchor = universe.anchorForCell(query);
                if (anchor.isPresent()) {
                    out.put("anchor", position(anchor.get()));
                    for (GalacticCoord site : rule.sites(universe.worldSeed(), anchor.get(), universe.systemBodiesAt(anchor.get()),
                            universe.starAt(anchor.get()).orElse(null), StellurgyConfiguration.getCurrentConfig().craftLairDensity))
                        candidates.add(position(site));
                }
            } catch (IOException failed) {
                throw new IllegalStateException("Could not read lair stock observation " + file, failed);
            }
        }
        out.put("fileCandidates", candidates);
        return out;
    }

    /** Find fixture input by the actual habitat predicate, rather than assuming a landable world has a belt. */
    public static Map<String, Object> find(WorldServer overworld, int territoryRadius) {
        if (territoryRadius < 0) throw new IllegalArgumentException("negative lair search radius");
        UniverseRegistry universe = UniverseRegistry.get(overworld);
        long spacing = universe.generator().minSpacingCells();
        for (long x = -((long) territoryRadius); x <= territoryRadius; x++) {
            for (long y = -((long) territoryRadius); y <= territoryRadius; y++) {
                for (long z = -((long) territoryRadius); z <= territoryRadius; z++) {
                    GalacticCoord query = GalacticCoord.ofSectorLocal(Math.multiplyExact(x, spacing),
                            Math.multiplyExact(y, spacing), Math.multiplyExact(z, spacing), 0, 0, 0);
                    Map<String, Object> reading = read(overworld, query);
                    if (!((List<?>) reading.get("fileCandidates")).isEmpty()) {
                        reading.put("found", true);
                        return reading;
                    }
                }
            }
        }
        Map<String, Object> reading = read(overworld, null);
        reading.put("found", false);
        return reading;
    }

    /** Arrange a lost member and a folded survivor. The tested act is a subsequent real world save/restart. */
    public static void arrangeSavedStock(WorldServer overworld, String cell, int x, int y, int z,
                                         String archetype, String survivorNbt) {
        CraftLairData data = CraftLairData.get(overworld);
        CraftLairData.Lair selected = null;
        for (CraftLairData.Lair lair : data.snapshot()) {
            if (lair.site.cellKey().equals(cell) && lair.site.localX() == x && lair.site.localY() == y && lair.site.localZ() == z) {
                if (selected != null) throw new IllegalArgumentException("ambiguous lair fixture identity");
                selected = lair;
            }
        }
        if (selected == null) throw new IllegalArgumentException("unknown lair fixture identity");
        NBTTagCompound state;
        try { state = JsonToNBT.getTagFromJson(survivorNbt); }
        catch (NBTException malformed) { throw new IllegalArgumentException("invalid survivor fixture SNBT", malformed); }
        Integer fresh = selected.population.freshStock().get(archetype);
        if (fresh == null || fresh < 2) throw new IllegalArgumentException("lair fixture requires two fresh members of " + archetype);
        long now = SpaceSubsystem.spaceClock();
        long lost = selected.population.reserveFresh(archetype, now)
                .orElseThrow(() -> new IllegalArgumentException("lair fixture stock is disabled")).serial;
        selected.population.releaseAsLoss(lost, now);
        long survivor = selected.population.reserveFresh(archetype, now)
                .orElseThrow(() -> new IllegalArgumentException("lair fixture stock is disabled")).serial;
        selected.population.foldUntouched(survivor, now, state);
        data.markDirty();
    }

    private static Map<String, Object> position(GalacticCoord site) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("cell", site.cellKey());
        out.put("zone", site.zone());
        out.put("cellBlocks", site.cellBlocks());
        out.put("sx", site.sectorX()); out.put("sy", site.sectorY()); out.put("sz", site.sectorZ());
        out.put("lx", site.localX()); out.put("ly", site.localY()); out.put("lz", site.localZ());
        return out;
    }

    /** Arrange a real queued hull and its stock association in one game-thread command, before its naming. */
    public static Map<String, Object> arrangeQueuedStock(WorldServer overworld, String cell, String archetype, int x, int y, int z) {
        SpaceSubsystem space = Stellurgy.spaceSubsystem();
        if (space == null) throw new IllegalArgumentException("queued stock fixture requires a bound cell");
        GalacticCoord frame = space.manager.loadedCells().keySet().stream().filter(candidate -> candidate.cellKey().equals(cell))
                .findFirst().orElseThrow(() -> new IllegalArgumentException("queued stock fixture cell is not bound"));
        int dim = space.manager.slotDimOf(frame);
        WorldServer world = net.minecraftforge.common.DimensionManager.getWorld(dim);
        if (world == null) throw new IllegalArgumentException("queued stock fixture cell is not loaded");
        GalacticCoord site = GalacticCoord.inZone(frame.zone(), frame.cellBlocks(), frame.sectorX(), frame.sectorY(), frame.sectorZ(), x, y, z);
        CraftLairData data = CraftLairData.get(overworld);
        if (data.snapshot().stream().anyMatch(lair -> lair.site.equals(site)))
            throw new IllegalArgumentException("queued stock fixture requires a fresh lair address");
        Map<String, Integer> stock = new LinkedHashMap<>();
        stock.put(archetype, 1);
        long now = SpaceSubsystem.spaceClock();
        CraftPopulation population = data.discover(site, stock, now, 0).population;
        long serial = population.reserveFresh(archetype, now).get().serial;
        java.util.UUID queued = Stellurgy.serverState().craftArchetypes.assemble(world, new net.minecraft.util.math.BlockPos(x, y, z), archetype);
        data.bindShip(site, serial, queued);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("ship", queued.toString());
        out.put("dim", dim);
        out.put("position", position(site));
        return out;
    }
}
