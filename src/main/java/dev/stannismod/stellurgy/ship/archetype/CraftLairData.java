package dev.stannismod.stellurgy.ship.archetype;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import dev.stannismod.stellurgy.space.GalacticCoord;
import dev.stannismod.stellurgy.universe.UniverseRegistry;
import net.minecraft.nbt.NBTBase;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.world.World;
import net.minecraft.world.storage.MapStorage;
import net.minecraft.world.storage.WorldSavedData;
import net.minecraftforge.common.util.Constants;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.Optional;

/** Overworld-owned logical lairs. No discovery or persistence operation materializes a slot world. */
public final class CraftLairData extends WorldSavedData {
    /** A save-schema constant, used only as this WorldSavedData's storage name. */
    public static final String STORAGE_KEY = "stellurgy_craft_lairs";

    private final Map<GalacticCoord, Lair> lairs = new LinkedHashMap<>();
    private final Set<String> scannedSystems = new HashSet<>();
    private CraftLairRule rule;
    private double lastDensity = Double.NaN;
    // MapStorage catches decoding/IO errors and can return an unread object. Never accept that as empty stock.
    private boolean decoded;

    public CraftLairData() { super(STORAGE_KEY); }
    public CraftLairData(String name) { super(name); }

    public static CraftLairData get(World overworld) {
        if (overworld == null || overworld.isRemote || overworld.provider.getDimension() != 0)
            throw new IllegalArgumentException("craft lair storage requires the server overworld");
        MapStorage storage = overworld.getMapStorage();
        if (storage == null) throw new IllegalStateException("overworld map storage unavailable for craft lairs");
        WorldSavedData existing = storage.getOrLoadData(CraftLairData.class, STORAGE_KEY);
        if (existing instanceof CraftLairData) {
            CraftLairData data = (CraftLairData) existing;
            if (!data.decoded) throw new IllegalStateException("saved craft lairs could not be decoded; refusing an empty replacement");
            return data;
        }
        if (existing != null) throw new IllegalStateException("wrong saved-data type for craft lairs");
        CraftLairData data = new CraftLairData();
        data.decoded = true;
        storage.setData(STORAGE_KEY, data);
        return data;
    }

    /** Missing pack content is announced; it never silently selects all registered craft. */
    public void loadRule(Path file, CraftArchetypes archetypes) throws IOException {
        if (!Files.exists(file)) {
            rule = null;
            dev.stannismod.stellurgy.Stellurgy.logger.info("No craft lair stock configured at {}; lair generation is inactive and saved populations are retained disabled", file);
        } else {
            try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                JsonElement root = new JsonParser().parse(reader);
                if (!root.isJsonObject()) throw new IllegalArgumentException("craft lair rule must contain an object");
                rule = CraftLairRule.read(root.getAsJsonObject(), archetypes);
            } catch (RuntimeException invalid) {
                throw new IllegalArgumentException("Refused craft lair stock " + file, invalid);
            }
        }
        scannedSystems.clear();
    }

    /** The caller supplies already loaded cells; finding the rest of their system needs no World. */
    public void tick(UniverseRegistry universe, Iterable<GalacticCoord> loadedCells, long now,
                     double density, long refillTicks) {
        if (!Double.isFinite(density) || density < 0 || density > 1) throw new IllegalArgumentException("lair density outside [0,1]");
        if (refillTicks < 0) throw new IllegalArgumentException("negative lair refill period");
        if (density != lastDensity) { scannedSystems.clear(); lastDensity = density; }
        boolean enabled = rule != null && density > 0;
        if (enabled) {
            Set<String> boundSystems = new HashSet<>();
            for (GalacticCoord cell : loadedCells) {
                java.util.Optional<GalacticCoord> anchor = universe.anchorForCell(cell);
                if (!anchor.isPresent()) continue;
                boundSystems.add(anchor.get().cellKey());
                if (scannedSystems.contains(anchor.get().cellKey())) continue;
                for (GalacticCoord site : rule.sites(universe.worldSeed(), anchor.get(),
                        universe.systemBodiesAt(anchor.get()), universe.starAt(anchor.get()).orElse(null), density))
                    discover(site, rule.population(), now, refillTicks);
                scannedSystems.add(anchor.get().cellKey());
            }
            scannedSystems.retainAll(boundSystems);
        }
        for (Lair lair : lairs.values()) {
            boolean stockConfigured = enabled && rule.population().keySet().containsAll(lair.population.freshStock().keySet());
            lair.population.configure(now, stockConfigured, refillTicks);
        }
        if (!lairs.isEmpty()) markDirty();
    }

    public Lair discover(GalacticCoord site, Map<String, Integer> stock, long now, long refillTicks) {
        Lair existing = lairs.get(site);
        if (existing != null) return existing;
        Lair lair = new Lair(site, new CraftPopulation(stock, now, true, refillTicks));
        lairs.put(site, lair);
        markDirty();
        return lair;
    }

    public List<Lair> snapshot() { return Collections.unmodifiableList(new ArrayList<>(lairs.values())); }

    /** Queue completion is keyed by both the exact lair and its current logical reservation. */
    public void bindShip(GalacticCoord site, long serial, UUID shipId) {
        java.util.Objects.requireNonNull(shipId);
        Lair lair = lairs.get(site);
        if (lair == null) throw new IllegalArgumentException("unknown craft lair " + site);
        for (Lair other : lairs.values()) if (other != lair) {
            for (CraftPopulation.Sortie sortie : other.population.activeSorties().values())
                if (sortie.shipId().filter(shipId::equals).isPresent())
                    throw new IllegalArgumentException("physical ship already belongs to another lair " + shipId);
            for (CraftPopulation.Sortie sortie : other.population.foldedSurvivors().values())
                if (sortie.shipId().filter(shipId::equals).isPresent())
                    throw new IllegalArgumentException("physical ship already belongs to another lair " + shipId);
        }
        lair.population.bindShip(serial, shipId);
        markDirty();
    }

    public boolean physicalShipNamed(UUID shipId) {
        for (Lair lair : lairs.values()) {
            Optional<CraftPopulation.Sortie> sortie = lair.population.sortieOf(shipId);
            if (sortie.isPresent()) {
                lair.population.shipNamed(sortie.get().serial, shipId);
                markDirty();
                return true;
            }
        }
        return false;
    }

    /** A terminal lifecycle edge consumes its own reservation once; unrelated ships are ignored. */
    public boolean physicalShipLost(UUID shipId, long now) {
        for (Lair lair : lairs.values()) {
            Optional<CraftPopulation.Sortie> sortie = lair.population.sortieOf(shipId);
            if (sortie.isPresent()) {
                lair.population.releaseAsLoss(sortie.get().serial, now);
                markDirty();
                return true;
            }
        }
        return false;
    }

    @Override
    public NBTTagCompound writeToNBT(NBTTagCompound out) {
        NBTTagList records = new NBTTagList();
        for (Lair lair : lairs.values()) {
            NBTTagCompound record = new NBTTagCompound();
            lair.site.writeToNBT(record);
            record.setTag("population", lair.population.writeToNBT());
            records.appendTag(record);
        }
        out.setTag("lairs", records);
        return out;
    }

    @Override
    public void readFromNBT(NBTTagCompound in) {
        require(in, "lairs", Constants.NBT.TAG_LIST);
        NBTTagList list = (NBTTagList) in.getTag("lairs");
        if (!list.hasNoTags() && list.getTagType() != Constants.NBT.TAG_COMPOUND)
            throw new IllegalArgumentException("invalid craft lair record list");
        Map<GalacticCoord, Lair> candidate = new LinkedHashMap<>();
        for (NBTBase tag : list) {
            NBTTagCompound record = (NBTTagCompound) tag;
            GalacticCoord site = readSite(record);
            require(record, "population", Constants.NBT.TAG_COMPOUND);
            Lair lair = new Lair(site, CraftPopulation.readFromNBT(record.getCompoundTag("population")));
            if (candidate.putIfAbsent(site, lair) != null) throw new IllegalArgumentException("duplicate craft lair site " + site);
        }
        Set<UUID> ships = new HashSet<>();
        for (Lair lair : candidate.values()) {
            List<CraftPopulation.Sortie> population = new ArrayList<>(lair.population.activeSorties().values());
            population.addAll(lair.population.foldedSurvivors().values());
            for (CraftPopulation.Sortie sortie : population) if (sortie.shipId().isPresent() && !ships.add(sortie.shipId().get()))
                throw new IllegalArgumentException("duplicate physical ship across craft lairs " + sortie.shipId().get());
        }
        lairs.clear();
        lairs.putAll(candidate);
        scannedSystems.clear();
        decoded = true;
    }

    private static GalacticCoord readSite(NBTTagCompound record) {
        require(record, "galacticCoord", Constants.NBT.TAG_COMPOUND);
        NBTTagCompound coord = record.getCompoundTag("galacticCoord");
        for (String key : new String[]{"sx", "sy", "sz"}) require(coord, key, Constants.NBT.TAG_LONG);
        for (String key : new String[]{"lx", "ly", "lz"}) require(coord, key, Constants.NBT.TAG_INT);
        if (coord.hasKey("zone")) {
            require(coord, "zone", Constants.NBT.TAG_STRING);
            require(coord, "cw", Constants.NBT.TAG_LONG);
            if (coord.getString("zone").isEmpty() || coord.getLong("cw") <= 0)
                throw new IllegalArgumentException("invalid craft lair coordinate frame");
            String zone = coord.getString("zone");
            while (zone != null) {
                GalacticCoord parent = GalacticCoord.fromCellKey(zone);
                if (parent == null || !parent.cellKey().equals(zone))
                    throw new IllegalArgumentException("invalid craft lair parent frame " + zone);
                zone = parent.zone();
            }
        } else if (coord.hasKey("cw")) {
            throw new IllegalArgumentException("craft lair cell width without a zone");
        }
        GalacticCoord site = GalacticCoord.readFromNBT(record);
        GalacticCoord canonical = GalacticCoord.inZone(site.zone(), site.cellBlocks(), site.sectorX(), site.sectorY(),
                site.sectorZ(), site.localX(), site.localY(), site.localZ());
        if (!canonical.equals(site) || site.localX() != coord.getInteger("lx") || site.localY() != coord.getInteger("ly") || site.localZ() != coord.getInteger("lz"))
            throw new IllegalArgumentException("noncanonical craft lair coordinate");
        return canonical;
    }

    private static void require(NBTTagCompound in, String key, int type) {
        if (!in.hasKey(key, type)) throw new IllegalArgumentException("missing or mistyped craft lair field " + key);
    }

    public static final class Lair {
        public final GalacticCoord site;
        public final CraftPopulation population;
        private Lair(GalacticCoord site, CraftPopulation population) {
            this.site = java.util.Objects.requireNonNull(site);
            this.population = population;
        }
    }
}
