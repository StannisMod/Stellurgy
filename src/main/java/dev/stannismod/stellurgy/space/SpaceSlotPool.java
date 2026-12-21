package dev.stannismod.stellurgy.space;

import dev.stannismod.stellurgy.Stellurgy;
import net.minecraft.world.DimensionType;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.DimensionManager;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * A fixed pool of pre-registered empty-space worlds ("slots") that are rebound to different
 * logical space cells at runtime by retargeting where each slot reads and writes chunks — the
 * storage mechanism for the movable-ship space subsystem.
 *
 * <p>Mechanism: a slot's chunk directory is derived from its provider's
 * {@link WorldProviderSpaceSlot#getSaveFolder()}, which this pool points at the BOUND CELL's
 * folder. Rebinding a slot to a new cell = flush + unload the world, then re-init it against the
 * new cell (MC's {@code AnvilSaveHandler} rebuilds the chunk loader from the new
 * {@code getSaveFolder()}; Valkyrien Skies' own per-world save serialises / restores its ships).
 * {@link DimensionManager#unloadWorld(int)} only QUEUES the unload (processed at the end of the
 * server tick), so a rebind is done as {@link #unload(int)} then, a tick later, {@link #load(int,
 * String)} — the caller (test) provides the tick gap.</p>
 */
public final class SpaceSlotPool {

    /** One per server, held by its {@link dev.stannismod.stellurgy.ServerState}. */
    public SpaceSlotPool() {}

    /** This server's slot dimension ids, chosen against its own planets. */
    private final List<Integer> slotDims = new CopyOnWriteArrayList<>();

    /** Register the slot {@link DimensionType}. Pre-init, once, on both sides. */
    public static void registerType() {
        if (slotType != null) {
            throw new IllegalStateException("the space slot dimension type is registered once, in pre-init");
        }
        // keepLoaded = false: no spawn-chunk force-load (which lagged the server). Lifecycle is
        // controlled EXPLICITLY (load / synchronous unload); load() takes a per-dimension keep-loaded
        // hold, so a bound slot is not eligible for Forge's auto-unload sweep.
        slotType = DimensionType.register(
                "stellurgyspacepoolslot", "stellurgyspacepoolslot", nextFreeDimensionTypeId(),
                WorldProviderSpaceSlot.class, false);
    }

    /** Withdraw this server's slot registrations; the next server picks its own ids. */
    public void release() {
        for (Integer d : slotDims) {
            if (DimensionManager.isDimensionRegistered(d)) {
                DimensionManager.unregisterDimension(d);
            }
        }
    }

    /**
     * The shared slot {@link DimensionType} (provider = {@link WorldProviderSpaceSlot}).
     *
     * <p>OWNER: the LOADER; LIFETIME: the launch. A {@code DimensionType} registration is permanent
     * in 1.12 — Forge has no way to withdraw one — so once this JVM has registered the type, the
     * type exists whether we hold a reference or not, and the reference is the same object for every
     * server the launch runs. That is why nothing clears it at server stop: forgetting it would only
     * make the next server-start try to register a name Forge already has.</p>
     *
     * <p>Effectively final, process lifetime: written once by the mod in pre-init
     * ({@link #registerType()}) on both sides; a client only checks the server's id against it.
     * Approved 2026-10-01.</p>
     */
    public static DimensionType slotType;

    /**
     * A {@link DimensionType} id guaranteed free right now: one past the highest currently-registered
     * type id. Called in pre-init, so it never collides with a type registered before it — unlike a
     * hardcoded id. Call sequentially (the caller registers the type before the next call scans, so
     * two consecutive calls yield distinct ids).
     */
    public static int nextFreeDimensionTypeId() {
        int max = Integer.MIN_VALUE;
        for (DimensionType t : DimensionType.values()) {
            if (t.getId() > max) {
                max = t.getId();
            }
        }
        return max + 1;
    }

    /**
     * A dimension id nothing in this game already owns — the id every space dimension (a pool slot,
     * hyperspace) is minted from.
     *
     * <p>Forge's own {@code getNextFreeDimId} is not enough, because Stellurgy keeps a SECOND
     * id space Forge cannot see: every catalogued body has a dimension id, but only the ones with a
     * surface are registered with Forge — a gas giant is a real body, addressable and jumpable to,
     * whose id Forge therefore reports as free. Taking it hands one number to two owners: the
     * universe registry goes on describing dim 3 as a body of the home system while the world behind
     * dim 3 is an empty space slot, so a ship that flies to that body "lands" in a void. Asking Stellurgy's
     * own {@code DimensionManager} asks BOTH registries at once, which is the only way to get an
     * honest answer.</p>
     *
     * <p>Server thread only, and non-reserving: the caller must register the id it is handed before
     * asking again.</p>
     */
    public static int nextFreeDimensionId() {
        int id = dev.stannismod.stellurgy.dimension.DimensionManager.getInstance().getNextFreeDim(2);
        if (id == dev.stannismod.stellurgy.api.Constants.INVALID_PLANET) {
            // Stellurgy's scan is bounded; fall back rather than refuse to register a pool at all.
            return DimensionManager.getNextFreeDimId();
        }
        return id;
    }

    /**
     * The running server's bindings. A slot world exists only on a running server, so there is
     * always a subsystem to ask; a call with none is a call between servers, and it fails here.
     */
    private static SlotBindings bindings() {
        return Stellurgy.spaceSubsystem().slotBindings;
    }

    /** The STORE bound to slot {@code dimId}, or {@code null} if unbound. Read by the provider, which
     *  wants a folder name and nothing else. */
    public static String cellKeyFor(int dimId) {
        return bindings().storeFor(dimId);
    }

    /**
     * The CELL slot {@code dimId} is bound to, whole — width included — or {@code null} when the slot
     * is unbound or bound to a scratch store that names no cell.
     *
     * <p>This is what a caller doing arithmetic asks for. Rebuilding a coordinate from
     * {@link #cellKeyFor} instead loses a zoned lattice's width by construction, and that width
     * cannot be put back (see {@link SlotBindings}).</p>
     */
    public static GalacticCoord cellCoordFor(int dimId) {
        return bindings().cellFor(dimId);
    }

    /** Bind slot {@code dimId} to {@code cell} (takes effect on the next {@link #load}). */
    public static void setCell(int dimId, GalacticCoord cell) {
        bindings().bindCell(dimId, cell);
    }

    /**
     * Bind slot {@code dimId} to a SCRATCH store named {@code storeName}, which names no cell.
     *
     * <p>Separate from {@link #setCell} and named for what it is, so that binding a slot to something
     * that is not a cell is a thing a caller chooses out loud rather than a string that happens not
     * to parse. Every caller today is a test probe staging a world.</p>
     */
    public static void setScratchStore(int dimId, String storeName) {
        bindings().bindScratch(dimId, storeName);
    }

    /** Registered slot dimension ids (snapshot). */
    public List<Integer> slotDims() {
        return new CopyOnWriteArrayList<>(slotDims);
    }

    /**
     * Ensure this server's pool holds at least {@code n} slot dimensions, returning the pool's
     * dimension ids. <b>Idempotent within a server:</b> a pool already registered is REUSED — a second
     * call mints nothing and returns the existing ids, so the server-start hook and a test driving that
     * hook itself cannot shift the slot ids out from under what is bound to them. A caller that wants
     * {@code n} ADDITIONAL scratch dimensions says so via {@link #registerAdditionalSlots(int)}.
     */
    public synchronized int[] registerPool(int n) {
        if (!slotDims.isEmpty()) {
            int[] existing = new int[slotDims.size()];
            for (int i = 0; i < existing.length; i++) {
                existing[i] = slotDims.get(i);
            }
            // Re-broadcast anyway: the caller's contract is "after this returns, the pool is
            // registered AND every online client knows it", and a late second call may be the first
            // one with players online.
            broadcastSlotDims();
            return existing;
        }
        return registerAdditionalSlots(n);
    }

    /**
     * Register {@code n} FRESH slot dimensions (not yet initialised) for this server, appending them
     * to the pool. Returns the newly minted dimension ids — never previously registered ones. Server
     * thread only.
     *
     * <p>This is the non-idempotent primitive: each call grows the pool. Use {@link #registerPool}
     * unless you specifically need dimensions disjoint from whatever is already registered.</p>
     */
    public synchronized int[] registerAdditionalSlots(int n) {
        int[] ids = new int[n];
        for (int i = 0; i < n; i++) {
            int id = nextFreeDimensionId();
            DimensionManager.registerDimension(id, slotType);
            slotDims.add(id);
            ids[i] = id;
        }
        // Sync the (grown) pool to every online client BEFORE anything can move a player into a fresh
        // slot — the client half of slot-dim registration. Registration at server start broadcasts to
        // nobody (no players yet); late joiners are covered by the login sync in SpaceSubsystem.
        broadcastSlotDims();
        return ids;
    }

    /** Send the current slot-dim snapshot to every online player. Safe no-op with no server/players. */
    public static void broadcastSlotDims() {
        try {
            net.minecraft.server.MinecraftServer server =
                    net.minecraftforge.fml.common.FMLCommonHandler.instance().getMinecraftServerInstance();
            if (server == null) {
                return;
            }
            dev.stannismod.stellurgy.network.PacketSlotDimSync sync =
                    dev.stannismod.stellurgy.network.PacketSlotDimSync.current();
            if (sync.isEmpty()) {
                return;
            }
            for (net.minecraft.entity.player.EntityPlayerMP p : server.getPlayerList().getPlayers()) {
                dev.stannismod.stellurgy.libvulpes.network.PacketHandler.sendToPlayer(sync, p);
            }
        } catch (Throwable t) {
            Stellurgy.logger.warn("[SPACE] slot-dim client sync failed", t);
        }
    }

    /**
     * The framing body's gravity law for {@code cell}, captured at bind time (C24 BODY-19): the
     * body's own surface gravity and radius, taken from the body's REALIZED dimension when it has
     * one — so a craft crossing the shell reads the same numbers on both sides of it — and from the
     * body's bulk otherwise. A cell with no framing body has no law; a framing body that is not a
     * sphere (no radius of its own) defines none either. Null either way: weightless by absence.
     */
    private static dev.stannismod.stellurgy.environment.PointMassGravity cellLawOf(
            net.minecraft.server.MinecraftServer server, GalacticCoord cell) {
        if (cell == null) {
            return null;
        }
        dev.stannismod.stellurgy.universe.UniverseRegistry registry =
                dev.stannismod.stellurgy.universe.UniverseRegistry.get(server);
        dev.stannismod.stellurgy.universe.SystemBody frame = SpaceSubsystem.frameBodyAt(registry, cell);
        if (frame == null) {
            return null;
        }
        double radiusEarths = frame.radiusEarths();
        double surfacePerG;
        // The realized dimension when the body has one: an authored gravity and an authored radius
        // stand, and the cell agrees with the surface a descent lands on. Without one, the body's
        // own bulk states the surface gravity, exactly as the passport derives it.
        dev.stannismod.stellurgy.dimension.DimensionProperties realized =
                frame.dimId() != dev.stannismod.stellurgy.api.Constants.INVALID_PLANET
                        ? dev.stannismod.stellurgy.dimension.DimensionManager.getInstance()
                                .getDimensionPropertiesOrNull(frame.dimId())
                        : null;
        if (realized != null) {
            surfacePerG = realized.getGravitationalMultiplier();
            radiusEarths = realized.getRadius();
        } else {
            surfacePerG = dev.stannismod.stellurgy.dimension.BodyPassport.derivedGravity(
                    frame.massEarths(), radiusEarths);
        }
        if (!(radiusEarths > 0d)) {
            return null;
        }
        return dev.stannismod.stellurgy.environment.PointMassGravity.of(surfacePerG,
                radiusEarths * dev.stannismod.stellurgy.util.AstronomicalBodyHelper.EARTH_RADIUS_METRES);
    }

    /**
     * Capture the cell's law into the world the slot just built, and tell every client what it is.
     * A world this slot's EARLIER binding left a law under — the same world object, when the rebind
     * reached an already-initialised dimension — has that law removed rather than left answering
     * for a cell it was not captured against. The broadcast is the full snapshot, so a client
     * clears what the server no longer holds.
     */
    private static void captureCellLaw(WorldServer world, GalacticCoord cell) {
        if (world != null) {
            dev.stannismod.stellurgy.environment.PointMassGravity law = cellLawOf(
                    net.minecraftforge.fml.common.FMLCommonHandler.instance().getMinecraftServerInstance(), cell);
            if (law != null) {
                dev.stannismod.stellurgy.world.WorldRuntime.install(world,
                        dev.stannismod.stellurgy.environment.PointMassGravity.class, law);
            } else {
                dev.stannismod.stellurgy.world.WorldRuntime.remove(world,
                        dev.stannismod.stellurgy.environment.PointMassGravity.class);
            }
        }
        broadcastCellLaws();
    }

    /**
     * Send every loaded slot world's captured law to every online player, always as the whole
     * snapshot — even empty, which is how a client comes to clear an entry whose slot was unbound.
     * Safe no-op with no server/players.
     */
    public static void broadcastCellLaws() {
        try {
            net.minecraft.server.MinecraftServer server =
                    net.minecraftforge.fml.common.FMLCommonHandler.instance().getMinecraftServerInstance();
            dev.stannismod.stellurgy.network.PacketCellGravitySync sync =
                    dev.stannismod.stellurgy.network.PacketCellGravitySync.current(server);
            if (server == null) {
                return;
            }
            for (net.minecraft.entity.player.EntityPlayerMP p : server.getPlayerList().getPlayers()) {
                dev.stannismod.stellurgy.libvulpes.network.PacketHandler.sendToPlayer(sync, p);
            }
        } catch (Throwable t) {
            Stellurgy.logger.warn("[SPACE] cell-law client sync failed", t);
        }
    }

    /**
     * Bind slot {@code dimId} to {@code cellKey} and (re)initialise its world, so the chunk loader
     * is built against the cell's folder. Returns the world (or {@code null} if init failed).
     */
    public static WorldServer load(int dimId, GalacticCoord cell) {
        setCell(dimId, cell);
        WorldServer world = initSlotWorld(dimId);
        captureCellLaw(world, cell);
        return world;
    }

    /**
     * Bind slot {@code dimId} to a SCRATCH store and (re)initialise its world, exactly as
     * {@link #load} does — for a caller staging a world under a name that is not a cell.
     */
    public static WorldServer loadScratch(int dimId, String storeName) {
        setScratchStore(dimId, storeName);
        WorldServer world = initSlotWorld(dimId);
        // A scratch store names no cell: no framing body, no law — weightless by absence.
        captureCellLaw(world, null);
        return world;
    }

    private static WorldServer initSlotWorld(int dimId) {
        DimensionManager.initDimension(dimId);
        // Hold the world for as long as the cell is bound to this slot. Without the hold, Forge's
        // tick-end sweep takes any slot that is player-less and has run out of chunks - which is the
        // ordinary state of a cell whose last occupant has left, since eviction here is deliberately
        // lazy. The controller's binding then names a dimension with no world, and every reader that
        // derives a ship's world from it gets null. Cleared again by unload / discard, so the pool's
        // own rebind still works; the shared hyperspace world holds itself the same way.
        DimensionManager.keepDimensionLoaded(dimId, true);
        return DimensionManager.getWorld(dimId);
    }

    /**
     * Flush slot {@code dimId} to its CURRENT cell folder and remove its world SYNCHRONOUSLY (the
     * same save + {@code setWorld(null)} sequence Forge's {@code unloadWorlds()} runs at tick end),
     * so a rebind needs no tick gap: {@link #load} on the next line reconstructs the world against
     * the new cell. Server thread only; the slot must have no occupants.
     */
    public static void unload(int dimId) {
        // Clear any "keep loaded" hold (e.g. left by a cross-dim teleport into the slot) so the
        // synchronous removal below is not blocked.
        DimensionManager.keepDimensionLoaded(dimId, false);
        WorldServer world = DimensionManager.getWorld(dimId);
        if (world == null) {
            return;
        }
        try {
            world.saveAllChunks(true, null);
            world.flush();
        } catch (Exception e) {
            Stellurgy.logger.error("[SPACE-SPIKE] flush failed for slot " + dimId, e);
        }
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(
                new net.minecraftforge.event.world.WorldEvent.Unload(world));
        DimensionManager.setWorld(dimId, null, world.getMinecraftServer());
        // The world is gone from the server's list, so the snapshot below no longer names it: every
        // client clears the law this slot carried, rather than holding it against an empty slot.
        broadcastCellLaws();
    }

    /**
     * Remove slot {@code dimId}'s world WITHOUT persisting (no {@code saveAllChunks}) and delete its
     * bound cell's on-disk folder. Used to evict a CLEAN, regenerable cell: nothing is worth keeping,
     * and the folder is dropped so a later visit regenerates the cell from scratch. Server thread
     * only; the slot must have no occupants.
     */
    public static void discard(int dimId) {
        DimensionManager.keepDimensionLoaded(dimId, false);
        WorldServer world = DimensionManager.getWorld(dimId);
        String cellKey = cellKeyFor(dimId);
        net.minecraft.server.MinecraftServer server = world != null ? world.getMinecraftServer() : null;
        if (world != null) {
            net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(
                    new net.minecraftforge.event.world.WorldEvent.Unload(world));
            DimensionManager.setWorld(dimId, null, server);
        }
        if (server != null && cellKey != null) {
            deleteDir(cellDir(server, cellKey));
        }
        // The evicted cell's law leaves with its world, and the clients hear that the same way.
        broadcastCellLaws();
    }

    /**
     * Delete {@code cellKey}'s content from the on-disk cell store (garbage collection). The cell must
     * not be currently bound to any slot. An absent folder is already deleted; a failed deletion
     * throws CellStoreDeletionException so GC cannot report success or forget its visit record.
     */
    public static void deleteStore(String cellKey) {
        net.minecraft.server.MinecraftServer server =
                net.minecraftforge.fml.common.FMLCommonHandler.instance().getMinecraftServerInstance();
        if (server == null || cellKey == null || !deleteDir(cellDir(server, cellKey))) {
            throw new CellStoreDeletionException(cellKey);
        }
    }

    /**
     * Whether {@code cellKey} has content in the on-disk cell store — i.e. its folder exists.
     *
     * <p>This is the DERIVED answer to "has this cell ever been persisted", and it is deliberately
     * read from the filesystem rather than from an in-memory flag: an in-memory flag is empty after
     * a restart, which would make a cell a player has BUILT IN look regenerable and get its folder
     * deleted on the first eviction of the new session. The folder is the durable truth, so it is
     * the thing to ask. Same derive-don't-store discipline as the world seed.</p>
     */
    public static boolean hasStoredCell(String cellKey) {
        net.minecraft.server.MinecraftServer server =
                net.minecraftforge.fml.common.FMLCommonHandler.instance().getMinecraftServerInstance();
        if (server == null || cellKey == null) {
            return false;
        }
        return hasRegionData(cellDir(server, cellKey));
    }

    /**
     * Whether a cell folder actually holds saved chunks, rather than merely existing.
     *
     * <p>The distinction is the whole point: Minecraft's save handler {@code mkdirs()} a dimension's
     * chunk folder the moment it builds a chunk loader for it, so the folder springs into existence on
     * the first LOAD — before anything has been written and even for a cell that turns out to be empty
     * void. Treating "the folder is there" as "there is content here" would make every cell ever
     * visited look permanently worth keeping, which quietly disables the eviction of regenerable
     * cells. Region files are only written by an actual save, so they are the honest witness.</p>
     */
    private static boolean hasRegionData(java.io.File cellFolder) {
        java.io.File[] regions = new java.io.File(cellFolder, "region").listFiles();
        if (regions == null) {
            return false;
        }
        for (java.io.File f : regions) {
            if (f.isFile() && f.length() > 0L) {
                return true;
            }
        }
        return false;
    }

    /**
     * Every cell key with reclaimable files, recovered by scanning the store folder for
     * {@code cell_<key>} entries. Lets garbage collection see cells that were persisted by an
     * EARLIER session and have not been visited yet in this one — without this the store grows
     * without bound across restarts, because the in-memory metadata only knows cells seen since
     * startup. Empty when the server or the store folder is absent.
     */
    public static java.util.List<String> storedCellKeys() {
        java.util.List<String> keys = new java.util.ArrayList<>();
        net.minecraft.server.MinecraftServer server =
                net.minecraftforge.fml.common.FMLCommonHandler.instance().getMinecraftServerInstance();
        if (server == null) {
            return keys;
        }
        java.io.File worldDir = server.getEntityWorld().getSaveHandler().getWorldDirectory();
        java.io.File[] entries = new java.io.File(worldDir, "advRocketry/spacepool").listFiles();
        if (entries == null) {
            return keys;
        }
        for (java.io.File f : entries) {
            // GC must also reach addon cache files left after a partial deletion or an empty-world visit.
            // hasStoredCell remains the separate region-data decision used to preserve player content.
            java.io.File[] contents = f.isDirectory() ? f.listFiles() : null;
            if (f.getName().startsWith("cell_") && contents != null && contents.length > 0) {
                keys.add(f.getName().substring("cell_".length()));
            }
        }
        return keys;
    }

    /**
     * The on-disk chunk subfolder (relative to the world save dir) of an UNBOUND slot dimension — a
     * per-slot scratch folder, and the shared hyperspace world. Single source of truth for the unbound
     * path, shared by {@link WorldProviderSpaceSlot#getSaveFolder()} and {@link #deleteUnboundSlotStore},
     * so the hyperspace wipe provably targets exactly the folder the provider reads/writes.
     */
    public static String unboundSlotSubfolder(int dimId) {
        return "advRocketry/spacepool/slot" + dimId;
    }

    /**
     * The on-disk chunk subfolder of the shared HYPERSPACE world — a constant, named after what the
     * world IS rather than after the dimension id it happens to hold this boot.
     *
     * <p>That distinction is the whole of hyperspace's durability. Its id is minted per boot by a
     * free-id scan, so a folder named after the id relocates the world's content on any boot where
     * the scan lands elsewhere: the ships would still be on disk and the world would come back empty
     * beside them. The pool's cells already work this way — {@code cell_<key>} — for the same
     * reason, and this is the same fix applied to the one world that was still keyed by its id.</p>
     */
    public static String hyperspaceSubfolder() {
        return "advRocketry/hyperspace";
    }

    /**
     * Does this save already hold a hyperspace world? Answers from the FOLDER, so it can be asked at
     * boot without loading the dimension — which is the point: a boot must decide whether it is worth
     * loading hyperspace before anything has looked inside it, and loading it to find out would pin an
     * empty world on every save that has never seen a jump.
     *
     * <p>{@code false} is a proof that nothing is parked: hyperspace only ever gets a folder by being
     * loaded, and it only ever gets loaded by a crossing.</p>
     */
    public static boolean hyperspaceStoreExists() {
        net.minecraft.server.MinecraftServer server =
                net.minecraftforge.fml.common.FMLCommonHandler.instance().getMinecraftServerInstance();
        if (server == null) {
            return false;
        }
        java.io.File worldDir = server.getEntityWorld().getSaveHandler().getWorldDirectory();
        return new java.io.File(worldDir, hyperspaceSubfolder()).isDirectory();
    }

    public static void deleteUnboundSlotStore(int dimId) {
        net.minecraft.server.MinecraftServer server =
                net.minecraftforge.fml.common.FMLCommonHandler.instance().getMinecraftServerInstance();
        if (server != null) {
            java.io.File worldDir = server.getEntityWorld().getSaveHandler().getWorldDirectory();
            deleteDir(new java.io.File(worldDir, unboundSlotSubfolder(dimId)));
        }
    }

    /** The on-disk folder backing {@code cellKey}, matching {@link WorldProviderSpaceSlot#getSaveFolder()}. */
    private static java.io.File cellDir(net.minecraft.server.MinecraftServer server, String cellKey) {
        java.io.File worldDir = server.getEntityWorld().getSaveHandler().getWorldDirectory();
        return new java.io.File(worldDir, "advRocketry/spacepool/cell_" + cellKey);
    }

    private static boolean deleteDir(java.io.File dir) {
        try {
            if (dir.exists()) {
                org.apache.commons.io.FileUtils.deleteDirectory(dir);
            }
            return !dir.exists();
        } catch (Exception e) {
            Stellurgy.logger.error("[SPACE] failed to delete cell dir " + dir, e);
            return false;
        }
    }
}
