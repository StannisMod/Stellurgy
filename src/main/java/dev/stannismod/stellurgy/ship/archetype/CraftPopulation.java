package dev.stannismod.stellurgy.ship.archetype;

import net.minecraft.nbt.NBTBase;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagString;
import net.minecraftforge.common.util.Constants;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** One lair's logical stock. The server thread owns it; no operation loads or creates a world. */
public final class CraftPopulation {
    public enum PhysicalState { UNBOUND, QUEUED, NAMED }
    private final Map<String, Integer> capacities;
    private final Map<String, Integer> fresh = new LinkedHashMap<>();
    private final Map<Long, Sortie> active = new LinkedHashMap<>();
    private final Map<Long, Sortie> folded = new LinkedHashMap<>();
    private final Deque<String> losses = new ArrayDeque<>();
    private long nextSerial = 1;
    private long lastTick;
    private long refillTicks;
    private long partialTicks;
    private boolean enabled;

    public CraftPopulation(Map<String, Integer> capacities, long now, boolean enabled, long refillTicks) {
        if (now < 0 || refillTicks < 0) throw new IllegalArgumentException("negative population clock or refill period");
        Map<String, Integer> copy = new LinkedHashMap<>();
        capacities.forEach((id, count) -> {
            if (id == null || id.isEmpty() || count == null || count < 0)
                throw new IllegalArgumentException("invalid population entry " + id);
            copy.put(id, count);
        });
        this.capacities = Collections.unmodifiableMap(copy);
        fresh.putAll(copy);
        this.lastTick = now;
        this.enabled = enabled;
        this.refillTicks = refillTicks;
    }

    /** A fresh hull must be built from its archetype; it has no folded survivor payload. */
    public Optional<Sortie> reserveFresh(String archetype, long now) {
        requireArchetype(archetype);
        advance(now);
        if (!enabled || fresh.get(archetype) == 0) return Optional.empty();
        long following = Math.addExact(nextSerial, 1);
        Sortie sortie = new Sortie(nextSerial, archetype, null, null, PhysicalState.UNBOUND);
        nextSerial = following;
        fresh.put(archetype, fresh.get(archetype) - 1);
        active.put(sortie.serial, sortie);
        return Optional.of(sortie);
    }

    /** Select a specific survivor explicitly, without hiding a fresh-versus-survivor priority. */
    public Optional<Sortie> reserveFolded(long serial, long now) {
        Sortie sortie = folded.get(serial);
        if (sortie == null) throw new IllegalArgumentException("unknown folded sortie " + serial);
        advance(now);
        if (!enabled) return Optional.empty();
        long following = Math.addExact(nextSerial, 1);
        Sortie departure = new Sortie(nextSerial, sortie.archetype, sortie.survivorState, sortie.shipId, PhysicalState.UNBOUND);
        nextSerial = following;
        folded.remove(serial);
        active.put(departure.serial, departure);
        return Optional.of(departure);
    }

    /** Construction never happened: restore the exact stock consumed by this reservation. */
    public void cancelDeparture(long serial, long now) {
        Sortie sortie = requireActive(serial);
        if (sortie.physicalState == PhysicalState.NAMED)
            throw new IllegalArgumentException("a named ship is not an unbuilt departure " + serial);
        advance(now);
        active.remove(serial);
        if (sortie.survivorState == null) fresh.put(sortie.archetype, fresh.get(sortie.archetype) + 1);
        else folded.put(serial, new Sortie(serial, sortie.archetype, sortie.survivorState, sortie.shipId, PhysicalState.UNBOUND));
    }

    /** The queue's returned UUID is the vessel's durable name, not a second alias. */
    public void bindShip(long serial, UUID shipId) {
        Objects.requireNonNull(shipId);
        Sortie sortie = requireActive(serial);
        if (sortie.physicalState != PhysicalState.UNBOUND)
            throw new IllegalArgumentException("sortie is already physically queued " + serial);
        if (sortie.shipId != null && !sortie.shipId.equals(shipId))
            throw new IllegalArgumentException("a survivor cannot acquire another ship identity " + serial);
        for (Sortie other : active.values()) if (other.serial != serial && shipId.equals(other.shipId))
            throw new IllegalArgumentException("ship identity already belongs to another active sortie " + shipId);
        for (Sortie other : folded.values()) if (shipId.equals(other.shipId))
            throw new IllegalArgumentException("ship identity already belongs to a folded survivor " + shipId);
        active.put(serial, new Sortie(serial, sortie.archetype, sortie.survivorState, shipId, PhysicalState.QUEUED));
    }

    /** A real lifecycle edge completes only the reservation associated with exactly that ship. */
    public void shipNamed(long serial, UUID shipId) {
        Sortie sortie = requireActive(serial);
        if (sortie.physicalState == PhysicalState.UNBOUND || !Objects.equals(sortie.shipId, shipId))
            throw new IllegalArgumentException("ship appearance does not match this queued sortie " + serial);
        active.put(serial, new Sortie(serial, sortie.archetype, sortie.survivorState, shipId, PhysicalState.NAMED));
    }

    public Optional<Sortie> sortieOf(UUID shipId) {
        Objects.requireNonNull(shipId);
        return active.values().stream().filter(sortie -> shipId.equals(sortie.shipId)).findFirst();
    }

    /** The physical owner must establish untouched status and supply its complete resumable state. */
    public void foldUntouched(long serial, long now, NBTTagCompound survivorState) {
        Sortie sortie = requireActive(serial);
        if (sortie.physicalState == PhysicalState.QUEUED)
            throw new IllegalArgumentException("a queued ship has not appeared to be folded " + serial);
        Sortie survivor = new Sortie(serial, sortie.archetype, Objects.requireNonNull(survivorState), sortie.shipId, PhysicalState.UNBOUND);
        advance(now);
        active.remove(serial);
        folded.put(serial, survivor);
    }

    /** A destroyed or touched craft leaves the lair stock; touched physical ships remain ordinary ships. */
    public void releaseAsLoss(long serial, long now) {
        Sortie sortie = requireActive(serial);
        advance(now);
        active.remove(serial);
        losses.addLast(sortie.archetype);
    }

    /** Refill elapsed deficits only. A sortie is still population, and full stock earns no credit. */
    public void advance(long now) {
        if (now < lastTick) throw new IllegalArgumentException("population clock moved backwards");
        long elapsed = now - lastTick;
        lastTick = now;
        if (losses.isEmpty()) { partialTicks = 0; return; }
        if (!enabled || refillTicks == 0) return;
        long remaining = refillTicks - partialTicks;
        if (elapsed < remaining) { partialTicks += elapsed; return; }
        elapsed -= remaining;
        replaceFirstLoss();
        while (!losses.isEmpty() && elapsed >= refillTicks) {
            elapsed -= refillTicks;
            replaceFirstLoss();
        }
        partialTicks = losses.isEmpty() ? 0 : elapsed;
    }

    /** Settle the old rate first. A changed rate starts a fresh interval, never retroactive credit. */
    public void configure(long now, boolean enabled, long refillTicks) {
        if (refillTicks < 0) throw new IllegalArgumentException("negative refill period");
        advance(now);
        if (this.refillTicks != refillTicks) partialTicks = 0;
        this.refillTicks = refillTicks;
        this.enabled = enabled;
    }

    public Map<String, Integer> freshStock() { return Collections.unmodifiableMap(new LinkedHashMap<>(fresh)); }
    public Map<Long, Sortie> activeSorties() { return Collections.unmodifiableMap(new LinkedHashMap<>(active)); }
    public Map<Long, Sortie> foldedSurvivors() { return Collections.unmodifiableMap(new LinkedHashMap<>(folded)); }

    public Map<String, Integer> missingStock() {
        Map<String, Integer> missing = new LinkedHashMap<>();
        capacities.keySet().forEach(id -> missing.put(id, 0));
        losses.forEach(id -> missing.put(id, missing.get(id) + 1));
        return Collections.unmodifiableMap(missing);
    }

    private void replaceFirstLoss() {
        String id = losses.removeFirst();
        fresh.put(id, fresh.get(id) + 1);
    }

    private void requireArchetype(String id) {
        if (!capacities.containsKey(id)) throw new IllegalArgumentException("unknown population archetype " + id);
    }

    private Sortie requireActive(long serial) {
        Sortie sortie = active.get(serial);
        if (sortie == null) throw new IllegalArgumentException("unknown active sortie " + serial);
        return sortie;
    }

    /** Complete same-build representation, without a migration/version marker or absence defaults. */
    public NBTTagCompound writeToNBT() {
        NBTTagCompound out = new NBTTagCompound();
        out.setLong("lastTick", lastTick);
        out.setLong("refillTicks", refillTicks);
        out.setLong("partialTicks", partialTicks);
        out.setLong("nextSerial", nextSerial);
        out.setBoolean("enabled", enabled);
        NBTTagList stock = new NBTTagList();
        capacities.forEach((id, count) -> {
            NBTTagCompound entry = new NBTTagCompound();
            entry.setString("archetype", id);
            entry.setInteger("capacity", count);
            entry.setInteger("fresh", fresh.get(id));
            stock.appendTag(entry);
        });
        out.setTag("stock", stock);
        out.setTag("active", writeSorties(active));
        out.setTag("folded", writeSorties(folded));
        NBTTagList missing = new NBTTagList();
        losses.forEach(id -> missing.appendTag(new NBTTagString(id)));
        out.setTag("losses", missing);
        return out;
    }

    public static CraftPopulation readFromNBT(NBTTagCompound in) {
        long now = requiredLong(in, "lastTick");
        long period = requiredLong(in, "refillTicks");
        Map<String, Integer> capacities = new LinkedHashMap<>();
        Map<String, Integer> fresh = new LinkedHashMap<>();
        for (NBTBase tag : requiredList(in, "stock", Constants.NBT.TAG_COMPOUND)) {
            NBTTagCompound entry = (NBTTagCompound) tag;
            String id = requiredString(entry, "archetype");
            requireTag(entry, "capacity", Constants.NBT.TAG_INT);
            requireTag(entry, "fresh", Constants.NBT.TAG_INT);
            if (capacities.putIfAbsent(id, entry.getInteger("capacity")) != null)
                throw new IllegalArgumentException("duplicate population archetype " + id);
            fresh.put(id, entry.getInteger("fresh"));
        }
        CraftPopulation population = new CraftPopulation(capacities, now, requiredBoolean(in, "enabled"), period);
        population.fresh.putAll(fresh);
        population.nextSerial = requiredLong(in, "nextSerial");
        population.partialTicks = requiredLong(in, "partialTicks");
        population.readSorties(in, "active", population.active, false);
        population.readSorties(in, "folded", population.folded, true);
        for (NBTBase tag : requiredList(in, "losses", Constants.NBT.TAG_STRING)) {
            String id = ((NBTTagString) tag).getString();
            population.requireArchetype(id);
            population.losses.addLast(id);
        }
        population.validateSavedPartition();
        return population;
    }

    private void validateSavedPartition() {
        if (nextSerial < 1 || partialTicks < 0 || (refillTicks == 0 ? partialTicks != 0 : partialTicks >= refillTicks)
                || (losses.isEmpty() && partialTicks != 0))
            throw new IllegalArgumentException("invalid population interval or serial counter");
        Map<String, Long> totals = new LinkedHashMap<>();
        fresh.forEach((id, count) -> {
            if (count < 0) throw new IllegalArgumentException("negative fresh stock " + id);
            totals.put(id, (long) count);
        });
        active.values().forEach(sortie -> totals.put(sortie.archetype, totals.get(sortie.archetype) + 1));
        folded.values().forEach(sortie -> {
            if (active.containsKey(sortie.serial)) throw new IllegalArgumentException("duplicate sortie identity " + sortie.serial);
            totals.put(sortie.archetype, totals.get(sortie.archetype) + 1);
        });
        losses.forEach(id -> totals.put(id, totals.get(id) + 1));
        capacities.forEach((id, count) -> {
            if (totals.get(id) != count.longValue()) throw new IllegalArgumentException("contradictory population stock " + id);
        });
        Set<UUID> ships = new HashSet<>();
        for (Map<Long, Sortie> sorties : java.util.Arrays.asList(active, folded)) {
            for (Sortie sortie : sorties.values()) {
                if (sortie.shipId != null && !ships.add(sortie.shipId))
                    throw new IllegalArgumentException("duplicate physical ship identity " + sortie.shipId);
            }
        }
    }

    private void readSorties(NBTTagCompound in, String key, Map<Long, Sortie> target, boolean mustBeSurvivor) {
        for (NBTBase tag : requiredList(in, key, Constants.NBT.TAG_COMPOUND)) {
            NBTTagCompound entry = (NBTTagCompound) tag;
            long serial = requiredLong(entry, "serial");
            String id = requiredString(entry, "archetype");
            requireArchetype(id);
            boolean fresh = requiredBoolean(entry, "fresh");
            if (serial < 1 || serial >= nextSerial || (mustBeSurvivor && fresh))
                throw new IllegalArgumentException("invalid saved sortie " + serial);
            if (!fresh) requireTag(entry, "state", Constants.NBT.TAG_COMPOUND);
            else if (entry.hasKey("state")) throw new IllegalArgumentException("fresh sortie has survivor state");
            PhysicalState physicalState = PhysicalState.valueOf(requiredString(entry, "physicalState"));
            UUID shipId = null;
            if (entry.hasKey("ship")) {
                String name = requiredString(entry, "ship");
                shipId = UUID.fromString(name);
                if (!shipId.toString().equals(name)) throw new IllegalArgumentException("noncanonical physical ship identity");
            }
            if ((physicalState != PhysicalState.UNBOUND && shipId == null)
                    || (mustBeSurvivor && physicalState != PhysicalState.UNBOUND)
                    || (fresh && physicalState == PhysicalState.UNBOUND && shipId != null))
                throw new IllegalArgumentException("contradictory physical sortie state " + serial);
            Sortie sortie = new Sortie(serial, id, fresh ? null : entry.getCompoundTag("state"), shipId, physicalState);
            if (target.putIfAbsent(serial, sortie) != null) throw new IllegalArgumentException("duplicate sortie identity " + serial);
        }
    }

    private static NBTTagList writeSorties(Map<Long, Sortie> sorties) {
        NBTTagList out = new NBTTagList();
        sorties.values().forEach(sortie -> {
            NBTTagCompound entry = new NBTTagCompound();
            entry.setLong("serial", sortie.serial);
            entry.setString("archetype", sortie.archetype);
            entry.setBoolean("fresh", sortie.survivorState == null);
            entry.setString("physicalState", sortie.physicalState.name());
            if (sortie.shipId != null) entry.setString("ship", sortie.shipId.toString());
            if (sortie.survivorState != null) entry.setTag("state", sortie.survivorState.copy());
            out.appendTag(entry);
        });
        return out;
    }

    private static NBTTagList requiredList(NBTTagCompound in, String key, int type) {
        requireTag(in, key, Constants.NBT.TAG_LIST);
        NBTTagList list = (NBTTagList) in.getTag(key);
        if (!list.hasNoTags() && list.getTagType() != type) throw new IllegalArgumentException("wrong population list type " + key);
        return list;
    }

    private static long requiredLong(NBTTagCompound in, String key) {
        requireTag(in, key, Constants.NBT.TAG_LONG);
        return in.getLong(key);
    }

    private static String requiredString(NBTTagCompound in, String key) {
        requireTag(in, key, Constants.NBT.TAG_STRING);
        return in.getString(key);
    }

    private static boolean requiredBoolean(NBTTagCompound in, String key) {
        requireTag(in, key, Constants.NBT.TAG_BYTE);
        byte value = in.getByte(key);
        if (value != 0 && value != 1) throw new IllegalArgumentException("invalid population boolean " + key);
        return value == 1;
    }

    private static void requireTag(NBTTagCompound in, String key, int type) {
        if (!in.hasKey(key, type)) throw new IllegalArgumentException("missing or mistyped population field " + key);
    }

    /** Immutable reservation; returned state is copied in both directions. */
    public static final class Sortie {
        public final long serial;
        public final String archetype;
        private final NBTTagCompound survivorState;
        private final UUID shipId;
        public final PhysicalState physicalState;

        private Sortie(long serial, String archetype, NBTTagCompound survivorState, UUID shipId, PhysicalState physicalState) {
            this.serial = serial;
            this.archetype = archetype;
            this.survivorState = survivorState == null ? null : survivorState.copy();
            this.shipId = shipId;
            this.physicalState = physicalState;
        }

        public Optional<UUID> shipId() { return Optional.ofNullable(shipId); }

        public Optional<NBTTagCompound> survivorState() {
            return Optional.ofNullable(survivorState == null ? null : survivorState.copy());
        }
    }
}
