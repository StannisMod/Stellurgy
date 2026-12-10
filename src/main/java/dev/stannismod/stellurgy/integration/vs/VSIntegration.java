package dev.stannismod.stellurgy.integration.vs;

import dev.stannismod.stellurgy.api.FreeFlightPhysics;
import dev.stannismod.stellurgy.entity.IFlightBackend;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * The Stellurgy-facing side of the Valkyrien Skies port.
 *
 * <p>The substrate is compiled into this jar (vendored under {@code valkyrienskies/}); it is not an
 * optional dependency, and no caller branches on its presence.</p>
 *
 * <p><b>Boundary rule — do not break:</b> this class MUST NOT reference any
 * {@code org.valkyrienskies.*} type — not by import, not by a fully qualified name, not through the
 * signature of a bridge member it calls. Every VS-touching call goes through {@link VSBridge}, and a
 * bridge member the facade calls answers in Stellurgy or JDK types. A unit test reads this class's
 * compiled constant pool and fails on any substrate type in it.</p>
 *
 * <p><b>What that rule no longer buys, said plainly.</b> It used to end "…so a VS-importing class
 * is never loaded on a Stellurgy install without VS", and the bridge was reached only behind an
 * availability probe. There is no such install: the substrate is compiled into this jar and Stellurgy does
 * not treat it as an optional dependency. The probe is gone. The separation is kept because it is a
 * clean seam and the test pins it — not because anything downstream depends on the bridge staying
 * unloaded.</p>
 */
public final class VSIntegration {

    /** Valkyrien Skies Core mod id (the 1.12.2 line). */
    public static final String MODID = "valkyrienskies";

    /** Effectively final, process lifetime: built once at class initialisation. */
    private static final Logger LOGGER = LogManager.getLogger("stellurgy/vs");

    private VSIntegration() {}

    // THERE IS NO `isAvailable()` HERE ANY MORE, and a new one is a defect, not an omission.
    //
    // It was a `Class.forName` probe for a class compiled into this very jar, so it answered yes in
    // every build this repository produces. Eighty-six call sites branched on it and each returned a
    // well-formed substitute — null, -1, false, an empty map — so no caller could tell "the
    // substrate is absent" from a real answer, and had one of those branches ever fired nothing
    // would have said so. The last of them, a smoke test and a diagnostic field, went with the
    // method itself: a build somebody removed the substrate from is broken, not configured, and it
    // now fails at class load where the cause is legible. Removed 2026-09-22.

    /**
     * Initialise the VS integration. Call once during Stellurgy init.
     *
     * <p>It used to open with a "not present — features disabled" branch. The substrate is compiled
     * into this jar, so that branch could only be reached by a jar somebody had taken it out of:
     * a broken build, which no early return makes correct.</p>
     */
    public static void init() {
        VSBridge.onValkyrienSkiesPresent(LOGGER);
        // Put the crew back on the deck after the substrate has moved its ships (see
        // DeckFollowsItsShip). The client's counterpart is registered by the client proxy, because
        // Forge fires no world tick event on that side; both are pure Stellurgy types, so this line loads
        // nothing VS-importing of its own.
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.register(new DeckFollowsItsShip());
        // A body a deck holds collides with the world's blocks too, turned into the deck's frame.
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.register(new DeckWorldCollision());
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.register(new DeckHostSync());
        // Two craft stop when they meet. Its own module, deletable in one piece — see its javadoc
        // for what it deliberately does not do.
        ShipMeetingStop.register();
    }

    /**
     * Every LOADED ship in {@code world} as identity → world bounding box; empty when it holds none.
     */
    public static java.util.Map<String, net.minecraft.util.math.AxisAlignedBB> loadedShipBoxes(
            World world) {
        return VSBridge.loadedShipBoxes(world);
    }

    /**
     * Bring the ship named by {@code shipId} to rest — both velocities zeroed. A WRITE the substrate
     * overwrites on its next physics step, so a caller that means "stay stopped" says it every tick;
     * {@code VSBridge.haltShipById} carries the measurement.
     */
    public static boolean haltShip(World world, String shipId) {
        return VSBridge.haltShipById(world, shipId);
    }

    /**
     * Assemble the craft standing in the given block footprint into a movable ship, under the
     * identity its own flight computer carries.
     *
     * <h2>ONE SHIP, ONE IDENTITY — and this signature is how that is enforced</h2>
     *
     * <p>The substrate's uuid IS the craft's durable name, so nothing has to translate between two
     * values and no lookup can be answered about the wrong craft. The name lives in exactly one
     * place — the flight computer's own NBT — and <b>this method finds it</b>: the footprint is
     * scanned for the computer, the computer is the assembly anchor, and its name is the identity.</p>
     *
     * <p><b>There is no anchor parameter and no identity parameter, deliberately.</b> Both existed
     * and both were how the rule got broken: a caller passed a block that was not the computer (and
     * silently got a substrate-minted id), or handed an identity in (and could hand in the wrong
     * one, or forget). Measured 2026-09-11: a test fixture anchored on a deck block with its
     * computer two blocks away, took a substrate-only id, and then handed its tests BOTH values with
     * a note explaining which question takes which — a divergence dressed up as an API. A rule a
     * caller cannot see it has broken is not enforceable by convention, so the convention is gone
     * and the search is in here.</p>
     *
     * <p>{@code null} when the footprint holds no flight computer — blocks with no computer are not
     * a tier-2 craft, and assembling them would produce a ship nothing in the game can name. Only
     * vanilla/Stellurgy types appear in this signature: every VS-importing call stays inside
     * {@link VSBridge}, which is a seam, not a gate.</p>
     */
    public static java.util.UUID assembleTier2Ship(
            World world, dev.stannismod.stellurgy.util.StorageChunk pasted,
            int x0, int y0, int z0) {
        return assembleInFootprint(world, pasted, x0, y0, z0,
                dev.stannismod.stellurgy.api.event.ShipLifecycleEvent.Cause.ASSEMBLED);
    }

    /**
     * The re-assembly half of a crossing: {@link #assembleTier2Ship(World,
     * dev.stannismod.stellurgy.util.StorageChunk, int, int, int)} for a craft that ALREADY
     * EXISTED and whose blocks have just been pasted here.
     *
     * <p>Identical in every mechanical respect, identity included — the name is read off the
     * pasted flight computer either way. The only difference is what the resulting ship-was-named
     * announcement says about WHY the ship appeared. Nothing downstream of the assembly can work
     * that out for itself: a paste and a new build arrive as the same blocks through the same call,
     * and the distinction decides whether a consumer mints a durable record for a new vessel or
     * reattaches to the one this vessel already had. So the caller who knows says it here, rather
     * than letting each consumer guess from whatever proxy is to hand.</p>
     */
    public static java.util.UUID pasteTier2Ship(
            World world, dev.stannismod.stellurgy.util.StorageChunk pasted,
            int x0, int y0, int z0) {
        return assembleInFootprint(world, pasted, x0, y0, z0,
                dev.stannismod.stellurgy.api.event.ShipLifecycleEvent.Cause.PASTED);
    }

    /**
     * Assemble a craft BUILT where it stands — the assembler's case — into a movable ship. The same as
     * {@link #assembleTier2Ship}, with the footprint taken from the world instead of from a snapshot:
     * {@code region} is the box the caller scanned, and it is FITTED here to the non-air blocks inside
     * it, so the caller does no extent arithmetic of its own and the blocks are never copied — the
     * substrate relocates the real ones. {@code null} when the region holds no flight computer.
     */
    public static java.util.UUID assembleBuiltTier2Ship(World world, net.minecraft.util.math.AxisAlignedBB region) {
        net.minecraft.world.gen.structure.StructureBoundingBox footprint = fittedToBlocks(world, region);
        if (footprint == null) {
            LOGGER.error("[SPACE] refusing to assemble a tier-2 ship in {} in dim {}: the region holds no"
                    + " blocks at all.", region, world == null ? "null" : world.provider.getDimension());
            return null;
        }
        return assembleWithin(world, footprint,
                dev.stannismod.stellurgy.api.event.ShipLifecycleEvent.Cause.ASSEMBLED);
    }

    private static java.util.UUID assembleInFootprint(
            World world, dev.stannismod.stellurgy.util.StorageChunk pasted,
            int x0, int y0, int z0,
            dev.stannismod.stellurgy.api.event.ShipLifecycleEvent.Cause cause) {
        if (pasted == null) {
            return null;
        }
        return assembleWithin(world, footprintOf(pasted, x0, y0, z0), cause);
    }

    private static java.util.UUID assembleWithin(
            World world, net.minecraft.world.gen.structure.StructureBoundingBox footprint,
            dev.stannismod.stellurgy.api.event.ShipLifecycleEvent.Cause cause) {
        BlockPos afcPos = flightComputerInFootprint(world, footprint);
        if (afcPos == null) {
            LOGGER.error("[SPACE] refusing to assemble a tier-2 ship from the blocks at {} in dim {}:"
                            + " no flight computer stands in that footprint, so the craft would have no"
                            + " name and would take a substrate-minted id that nothing else in the game"
                            + " knows.",
                    footprint, world == null ? "null" : world.provider.getDimension());
            return null;
        }
        // The same footprint BOUNDS the ship: the substrate's block search may not leave it. The ship
        // is what was pasted here, and nothing that merely touches it — a launch pad reached through
        // the snow on its rim, a tree — the search used to take until it hit the size cap.
        return assembleTier2ShipAt(world, afcPos, cause, footprint);
    }

    /** Why the substrate would not make a ship of a built craft. */
    public enum AssemblyRefusal {
        /** More blocks than the substrate's ship size limit. */
        TOO_LARGE,
        /** The hull continues past the substrate's detection reach from its flight computer, so the
         *  search would find only part of it. Refused rather than built truncated. */
        REACH_EXCEEDED,
        /** The region holds no flight computer, so the craft has nothing to be named by. */
        NO_FLIGHT_COMPUTER
    }

    /**
     * Would {@link #assembleBuiltTier2Ship} with these arguments make a ship, or would the substrate drop
     * it? {@code null} when it would make one.
     *
     * <p>Asked BEFORE assembling, by the one caller with a player to tell: the substrate decides a spawn a
     * tick after it is queued and, refusing, drops it with nothing anyone sees — the assembler said
     * "assembled" and there was no ship. The question runs the substrate's own search and rule on the same
     * fitted footprint the assembly would bound itself to, on the world as it stands.</p>
     */
    public static AssemblyRefusal builtTier2ShipRefusal(World world, net.minecraft.util.math.AxisAlignedBB region) {
        net.minecraft.world.gen.structure.StructureBoundingBox footprint = fittedToBlocks(world, region);
        BlockPos afcPos = footprint == null ? null : flightComputerInFootprint(world, footprint);
        if (afcPos == null) {
            return AssemblyRefusal.NO_FLIGHT_COMPUTER;
        }
        return VSBridge.assemblyRefusal(world, afcPos, footprint);
    }

    /**
     * The tightest box around the non-air blocks of {@code region}, inclusive, or {@code null} when it
     * holds none — the same fit a snapshot copy makes, without copying anything. Both block coordinates of
     * the region are inclusive, as the assembler's scan box is.
     */
    private static net.minecraft.world.gen.structure.StructureBoundingBox fittedToBlocks(
            World world, net.minecraft.util.math.AxisAlignedBB region) {
        if (world == null || region == null) {
            return null;
        }
        net.minecraft.world.gen.structure.StructureBoundingBox fit = null;
        for (int x = (int) region.minX; x <= region.maxX; x++) {
            for (int z = (int) region.minZ; z <= region.maxZ; z++) {
                for (int y = (int) region.minY; y <= region.maxY; y++) {
                    BlockPos p = new BlockPos(x, y, z);
                    net.minecraft.block.state.IBlockState state = world.getBlockState(p);
                    if (state.getBlock().isAir(state, world, p)) {
                        continue;
                    }
                    if (fit == null) {
                        fit = new net.minecraft.world.gen.structure.StructureBoundingBox(x, y, z, x, y, z);
                    } else {
                        fit.expandTo(new net.minecraft.world.gen.structure.StructureBoundingBox(x, y, z, x, y, z));
                    }
                }
            }
        }
        return fit;
    }

    /**
     * The region a pasted snapshot's blocks occupy, inclusive. The EXTENT IS DERIVED, never passed: every
     * caller has just pasted this snapshot at this origin, so its own sizes ARE the footprint — and a
     * caller that computed them could get them wrong, which one promptly did: deriving the width from the
     * assembler's scan box instead of from the snapshot reded all five ground-flight scenarios, because
     * the scan missed the layer the flight computer stood in. (The assembler no longer comes this way: it
     * hands its region to {@link #assembleBuiltTier2Ship}, which fits it to the blocks itself.)
     */
    private static net.minecraft.world.gen.structure.StructureBoundingBox footprintOf(
            dev.stannismod.stellurgy.util.StorageChunk pasted, int x0, int y0, int z0) {
        return new net.minecraft.world.gen.structure.StructureBoundingBox(x0, y0, z0,
                x0 + pasted.getSizeX() - 1, y0 + pasted.getSizeY() - 1, z0 + pasted.getSizeZ() - 1);
    }

    /**
     * The durable name a craft about to be assembled at {@code anchorPos} already carries, read off
     * the flight computer standing there, or {@code null} when that block is not one.
     *
     * <p>A NEW build is anchored on its own flight computer, so its name never has to be handed in:
     * the ship is asked what it is called. That the caller had to supply it is how the name went
     * unbound for every craft that had not yet crossed — the assembler minted the id, dropped the
     * value, and passed the two-argument form.</p>
     */
    private static java.util.UUID durableNameAtAnchor(World world, BlockPos anchorPos) {
        net.minecraft.tileentity.TileEntity te =
                world == null || anchorPos == null ? null : world.getTileEntity(anchorPos);
        return te instanceof dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer
                ? ((dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer) te).getOrCreateShipId()
                : null;
    }

    /**
     * The flight computer inside a just-pasted footprint, for a caller that has blocks in a world and
     * needs the ANCHOR to be the craft's own computer.
     *
     * <p>Every assembly is anchored on the flight computer, because that is where the craft's name
     * lives (see {@link #assembleTier2Ship}). A new build has that for free — the assembler stands on
     * it. A paste does not: it lands a box of blocks, and the computer is somewhere inside. So the
     * box is scanned, once, for the one tile that names the ship.</p>
     *
     * <p>Scanned rather than remembered on purpose: a snapshot's block layout is the snapshot's
     * business, and a caller that carried an offset would be a second place for the layout to be
     * wrong. Returns {@code null} when the footprint holds no flight computer, which means the blocks
     * are not a tier-2 craft and nothing should be assembled from them.</p>
     */
    private static BlockPos flightComputerInFootprint(World world,
                                                     net.minecraft.world.gen.structure.StructureBoundingBox footprint) {
        if (world == null) {
            return null;
        }
        for (int y = footprint.minY; y <= footprint.maxY; y++) {
            for (int x = footprint.minX; x <= footprint.maxX; x++) {
                for (int z = footprint.minZ; z <= footprint.maxZ; z++) {
                    BlockPos p = new BlockPos(x, y, z);
                    if (world.getTileEntity(p)
                            instanceof dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer) {
                        return p;
                    }
                }
            }
        }
        return null;
    }

    /**
     * The assembly itself, once the craft's own flight computer has been FOUND. Private: the only
     * way in is the footprint form above, which is what keeps "the anchor is the computer" true.
     */
    private static java.util.UUID assembleTier2ShipAt(
            World world, BlockPos anchorPos,
            dev.stannismod.stellurgy.api.event.ShipLifecycleEvent.Cause cause,
            net.minecraft.world.gen.structure.StructureBoundingBox footprint) {
        java.util.UUID durable = durableNameAtAnchor(world, anchorPos);
        // ONE SHIP, ONE IDENTITY. The substrate's uuid IS the craft's durable name, so nothing has to
        // translate between two values and no lookup can be answered about the wrong craft. Before
        // this, the substrate minted its own uuid per assembly — which is exactly why Stellurgy had to keep
        // a second id at all (the assembler says so where it mints: "the physics mod's own UUID is
        // re-minted per re-assembly and must never key durable state"). Handing the durable name down
        // as the identity removes the re-minting instead of compensating for it.
        //
        // The one case where the name is not free is a DUPLICATED flight computer: a cloned tile
        // carries the original's id, and the duplicate is a different craft with a name it has no
        // claim to. It is re-minted here rather than assembled under a borrowed identity — the
        // substrate would otherwise throw when the spawn is drained, and the alternative (letting it
        // mint a fresh uuid of its own) is precisely the silent divergence this change abolishes.
        if (durable != null && VSBridge.identityHeldByLiveShip(world, durable)) {
            net.minecraft.tileentity.TileEntity te = world.getTileEntity(anchorPos);
            if (te instanceof dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer) {
                java.util.UUID fresh = ((dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer) te)
                        .mintNewShipId();
                LOGGER.warn("[SPACE] the durable name {} is held by a LIVE ship in dim {}; this craft's"
                                + " flight computer was duplicated, so it is re-minted as {} and"
                                + " assembles as its own ship.",
                        durable, world.provider.getDimension(), fresh);
                durable = fresh;
            } else {
                LOGGER.error("[SPACE] the durable name {} is held by a LIVE ship in dim {} and this"
                                + " anchor is not a flight computer, so it cannot be re-minted; the"
                                + " assembly falls back to a substrate-minted identity and this craft's"
                                + " two ids will DIFFER.", durable, world.provider.getDimension());
                durable = null;
            }
        }
        // REFUSED rather than assembled under a substrate-minted identity. One ship, one identity is
        // the rule above; the only way to break it is to reach here with no name from either source,
        // and then the substrate mints its own and the craft leaves with two ids nothing reconciles.
        // That used to be a silent fallback, and it cost a session: a test fixture anchored its
        // assembly on a deck block instead of on the flight computer standing two blocks away, got a
        // substrate-only id, and then handed its tests BOTH values with a note about which question
        // takes which. The rule is not enforceable by convention — a caller cannot see that it broke
        // it — so it is enforced here.
        //
        // Every legitimate caller already satisfies this. A new build anchors on its own flight
        // computer (`TileRocketAssemblingMachine`), so the name is read off the anchor; a crossing
        // anchors on the first pasted block and HANDS THE NAME IN, because it is carrying the same
        // ship across. A caller that can do neither is not assembling a ship whose identity anyone
        // can ask about.
        if (durable == null) {
            // Unreachable through the footprint form, which only calls this with a computer's own
            // position. Kept as a refusal rather than a fallback: if a future path reaches here
            // without a name, the craft must not be assembled under a substrate-minted id.
            LOGGER.error("[SPACE] refusing to assemble a tier-2 ship at {} in dim {}: that block is"
                            + " not a flight computer, so the craft has no name to be assembled"
                            + " under.",
                    anchorPos, world == null ? "null" : world.provider.getDimension());
            return null;
        }
        // The identity IS the durable name. There is no second value and no caller-supplied one.
        return VSBridge.assembleTier2Ship(world, anchorPos, LOGGER, durable, cause, footprint);
    }

    /**
     * The subspace shipyard box of the ship NAMED by {@code shipUuid}, or {@code null} when the
     * physics mod is absent or this world holds no such ship.
     *
     * <p>Prefer this over {@link #shipyardBoundsAt} wherever the caller KNOWS which ship it means.
     * The position-keyed form answers for whatever craft is nearest — with no distance bound — so in
     * a world holding more than one ship it can hand back a stranger's shipyard, and every scan
     * built on that box then searches the wrong craft.</p>
     */
    public static AxisAlignedBB shipyardBoundsOf(World world, java.util.UUID shipUuid) {
        return VSBridge.shipyardBoundsOf(world, shipUuid);
    }

    /**
     * The WORLD-frame bounding box of the ship named by {@code shipUuid}, or {@code null} when the
     * physics mod is absent or this world's registry does not know that ship.
     *
     * <p>The hull's extent where it is RENDERED and collided, as against {@link #shipyardBoundsOf},
     * which is the far-off subspace region its blocks are stored in. A caller asking "what is aboard
     * this craft" wants this one: an entity stands in the world, not in the shipyard.</p>
     */
    public static AxisAlignedBB shipWorldBoundsOf(World world, java.util.UUID shipUuid) {
        if (shipUuid == null) {
            return null;
        }
        return VSBridge.shipWorldBoundsOf(world, shipUuid);
    }

    /**
     * RIGID-TELEPORT the ship NAMED by {@code shipUuid} to {@code (x,y,z)}: the world-frame pose moves,
     * the subspace blocks stay put. {@code false} when the physics mod is absent or no such ship is
     * registered here.
     */
    public static boolean teleportShipToByUuid(World world, java.util.UUID shipUuid,
                                               double x, double y, double z) {
        return VSBridge.teleportShipToByUuid(world, shipUuid, x, y, z);
    }

    /**
     * PARK (disable physics on, so it holds position) the ship NAMED by {@code shipUuid}.
     *
     * <p>Prefer this over {@link #parkShipAt} wherever the caller knows which ship it means — which
     * is every caller that has just crossed one, since a crossing hands back the identity it created.
     * The position-keyed form parks whatever craft is nearest, and a hyperspace lane or an arrival
     * point that has been used before is exactly where a second one is standing.</p>
     */
    public static boolean parkShip(World world, java.util.UUID shipUuid) {
        return VSBridge.parkShip(world, shipUuid);
    }

    /** UNPARK (re-enable physics on) the ship NAMED by {@code shipUuid}. */
    public static boolean unparkShip(World world, java.util.UUID shipUuid) {
        return VSBridge.unparkShip(world, shipUuid);
    }

    // `describeShipAt` IS GONE, removed 2026-09-14 with the rest of the positional resolves. It
    // named the ship a POSITION lookup resolves to, and its two callers printed that beside the ship
    // they MEANT so a reader could see the two diverge. That is a real thing to want and it was the
    // wrong way to get it: the answer came from a nearest lookup, which is a distance to a hull that
    // has no extent in the world, so on the day the two differed the line could not be trusted
    // either. A give-up report says which ship it was asking about by NAMING it — the id is in hand
    // at every one of these sites — not by asking the world who happens to be around.

    /**
     * The physics mod's hard ceiling for ship altitude (world Y) in {@code world}. Any gate that fires
     * on "the ship climbed past altitude H" must derive its H BELOW this value: the clamp is applied
     * every physics step, so a trigger line at or above it is physically unreachable and the gate
     * silently never fires.
     */
    public static double shipYPositionMaximum(net.minecraft.world.World world) {
        return VSBridge.shipYPositionMaximum(world);
    }

    /**
     * Widen {@code world}'s ship altitude band so it covers at least {@code [floor, ceiling]} (each
     * end moves only if the current value is narrower) - see
     * {@link VSBridge#coverShipAltitudeBand} for why this must be deterministic rather than
     * teleport-ratcheted.
     *
     * <p>Both ends, not just the top: the cell's pose band is centred on the world origin, so half
     * of it is at negative Y. A ceiling-only call leaves the substrate's stock floor sitting under
     * the lower half of every cell, where it does not refuse anything — it CLAMPS, on the next
     * physics step, which is the shape a reader cannot tell from a ship that simply stopped
     * descending.</p>
     */
    public static void coverShipAltitudeBand(net.minecraft.world.World world, double floor, double ceiling) {
        VSBridge.coverShipAltitudeBand(world, floor, ceiling);
    }

    /**
     * The subspace shipyard bounding box (world coordinates) of the loaded VS ship whose world BB
     * contains {@code (x,y,z)}, or {@code null} when no ship is there. A ship's blocks
     * live in this far-off shipyard region, not at the rendered position — the per-ship "crossing"
     * snapshots THIS box. Only vanilla/Stellurgy types appear in the signature.
     */
    public static AxisAlignedBB shipyardBoundsAt(World world, double x, double y, double z) {
        return VSBridge.shipyardBoundsAt(world, x, y, z);
    }

    /**
     * PARK the VS ship whose world BB contains {@code (x,y,z)}: disable its physics so it holds position
     * (used while a ship is in transit — {@code ShipTransit} advances its coordinate logically, not by
     * physically flying). Returns false when no ship is there.
     */
    public static boolean parkShipAt(World world, double x, double y, double z) {
        return VSBridge.parkShipAt(world, x, y, z);
    }

    /** UNPARK (re-enable physics on) the VS ship at {@code (x,y,z)}. See {@link #parkShipAt}. */
    public static boolean unparkShipAt(World world, double x, double y, double z) {
        return VSBridge.unparkShipAt(world, x, y, z);
    }

    /**
     * Result of a {@link #crossShip} per-ship crossing: the destination anchor block the re-assembly was
     * seeded on ({@code null} = the crossing failed and no ship was created), and the ship's actual Y band
     * in the source shipyard (diagnostics).
     */
    public static final class CrossResult {
        /** The destination anchor the ship was re-assembled on, or {@code null} if the crossing failed. */
        public final BlockPos anchor;
        /**
         * The DESTINATION ship's own identity, minted when the re-assembly was queued, or
         * {@code null} if the crossing failed. Everything the settle does afterwards — the pose
         * teleport, the shipyard the re-seat scans, the unpark — must be keyed on this and not on a
         * position: the destination may already hold other ships, and a nearest-ship lookup at the
         * arrival point will happily answer for one of them.
         */
        public final java.util.UUID shipUuid;
        public final int minShipY;
        public final int maxShipY;
        /**
         * Why the crossing was refused BEFORE anything was cut — the substrate would not have built
         * the hull at the far end — or {@code null} when it was not refused. A refused crossing
         * leaves the source ship exactly as it was.
         */
        public final String refusal;

        CrossResult(BlockPos anchor, java.util.UUID shipUuid, int minShipY, int maxShipY) {
            this(anchor, shipUuid, minShipY, maxShipY, null);
        }

        CrossResult(BlockPos anchor, java.util.UUID shipUuid, int minShipY, int maxShipY, String refusal) {
            this.anchor = anchor;
            this.shipUuid = shipUuid;
            this.minShipY = minShipY;
            this.maxShipY = maxShipY;
            this.refusal = refusal;
        }

        /**
         * {@code true} iff a ship was re-assembled at the destination: blocks were pasted AND an
         * assembly was queued under a name. Pasted blocks the assembly would not take are loose
         * blocks, not a ship.
         */
        public boolean ok() {
            return anchor != null && shipUuid != null;
        }
    }

    /**
     * Why the substrate would refuse to build a ship anchored on the flight computer at
     * {@code afcPos}, or {@code null} when it would build it. A hull that grew past what one ship can
     * be after it was assembled is the case: it still flies, and it cannot be carried as one ship.
     */
    public static String assemblyRefusalAt(World world, BlockPos afcPos) {
        net.minecraft.world.gen.structure.StructureBoundingBox footprint = VSBridge.shipyardFootprint(world, afcPos);
        if (footprint == null) {
            // No ship manages that block, so there is no hull to carry and nothing for the far end to
            // rebuild: this question has no refusal to give. Whether such a computer may jump at all is
            // the other clauses' to decide.
            return null;
        }
        AssemblyRefusal refusal = VSBridge.assemblyRefusal(world, afcPos, footprint);
        return refusal == null ? null : VSBridge.describe(refusal);
    }

    /**
     * The per-ship "crossing": move ONE VS ship's blocks + TEs from a source world region
     * into a destination world (which may differ — origin cell &harr; hyperspace &harr; target cell), and
     * re-assemble it there. This is the recipe proven by {@code VSShipCrossingSpikeTest}, factored out so
     * production transit and the {@code /stellurgytest vs ship-repack} probe share one code path:
     * <ol>
     *   <li>find the ship's subspace shipyard bounds (XZ claim, full column) at the source;</li>
     *   <li>scan the shipyard for the ship's actual Y band (the full 256 column would clip on paste) —
     *       the region is void but for this ship, so any non-air block is a ship block;</li>
     *   <li>snapshot a TIGHT box of its blocks/TEs by CUTTING them, and paste it into clear sky at the
     *       destination (so the flood-fill grabs only the ship, never the destination terrain);</li>
     *   <li>anchor by scanning the pasted sky band (no cut&rarr;paste offset math — claims span multiple
     *       chunks) and re-assemble the ship there.</li>
     * </ol>
     * Riders are NOT moved here (they differ per caller: same-world reposition vs. cross-world transfer);
     * the caller enumerates and moves them around this call. Returns a {@link CrossResult}; a failed
     * crossing leaves {@code anchor == null}. Requires the destination sky at {@code (dstX,dstY,dstZ)} to
     * be clear.
     */
    public static CrossResult crossShip(World srcWorld, double sx, double sy, double sz,
                                        World dstWorld, int dstX, int dstY, int dstZ) {
        return crossShip(srcWorld, sx, sy, sz, null, dstWorld, dstX, dstY, dstZ);
    }

    /**
     * The same crossing, naming the ship to cross by IDENTITY.
     *
     * <p>{@code srcShipUuid} decides which craft is cut. Given one, the shipyard comes from
     * {@link #shipyardBoundsOf} and the identity to re-assemble under is that uuid — no position is
     * consulted for either, and {@code (sx,sy,sz)} is kept only to say WHERE in the logs.</p>
     *
     * <p><b>Why the positional form is not enough.</b> It resolves the yard through
     * {@link #shipyardBoundsAt}, whose own contract is that it "answers for whatever craft is nearest
     * — with no distance bound", so on a world holding a second craft (or a blockless remnant of one)
     * it hands back a stranger's box. What the caller then sees is a shipyard that "holds no blocks",
     * because the ship whose blocks are really there has a different claim — and its jump silently
     * does not happen while the source sits untouched. Measured on the jump departure.</p>
     *
     * <p>{@code null} means "resolve by position", which the overload above passes: a caller that
     * genuinely has no identity yet is asking a different, weaker question and should say so here.</p>
     */
    public static CrossResult crossShip(World srcWorld, double sx, double sy, double sz,
                                        java.util.UUID srcShipUuid,
                                        World dstWorld, int dstX, int dstY, int dstZ) {
        // Three different ways this returns "no ship", each with its own cause and its own cost.
        // They used to be one silent null, so a caller could only report that a crossing failed -
        // never which half of it, and never that the ship had already been cut. (A fourth, "the
        // substrate is absent", is gone: it is compiled into this jar.)
        AxisAlignedBB yard = srcShipUuid != null
                ? shipyardBoundsOf(srcWorld, srcShipUuid) : shipyardBoundsAt(srcWorld, sx, sy, sz);
        if (yard == null) {
            LOGGER.warn("[SPACE] crossShip: {} in dim {} - nothing to cross, the source is untouched",
                    srcShipUuid != null
                            ? "ship " + srcShipUuid + " is not registered here"
                            : "no ship claims (" + sx + "," + sy + "," + sz + ")",
                    srcWorld.provider.getDimension());
            return new CrossResult(null, null, 0, 0);
        }
        int yMinX = (int) yard.minX, yMinZ = (int) yard.minZ;
        int yMaxX = (int) yard.maxX, yMaxZ = (int) yard.maxZ;
        // The shipyard region holds only this ship, so any non-air block in it is a ship block. Find the
        // ship's real Y band (the claim gives only XZ; the full-height column would clip on paste).
        int[] band = scanShipBlockYBand(srcWorld, yMinX, yMaxX, yMinZ, yMaxZ);
        if (band == null) {
            LOGGER.warn("[SPACE] crossShip: the subspace shipyard [{}..{}]x[{}..{}] of the ship at "
                            + "({},{},{}) in dim {} holds no blocks - nothing to cross, the source is "
                            + "untouched",
                    yMinX, yMaxX, yMinZ, yMaxZ, sx, sy, sz, srcWorld.provider.getDimension());
            return new CrossResult(null, null, 0, 0); // source shipyard empty
        }
        int minShipY = band[0], maxShipY = band[1];
        // Ask the substrate, BEFORE the cut, whether it will build this hull at the far end: once the
        // source is cut, a refusal there leaves the ship as loose blocks registered nowhere. The far
        // end assembles on the flight computer it finds first in the pasted box, and the paste keeps
        // the layout, so the first one found here is the anchor it will use.
        // The source box is the footprint the far end bounds its search to: the paste keeps its size.
        net.minecraft.world.gen.structure.StructureBoundingBox sourceFootprint =
                new net.minecraft.world.gen.structure.StructureBoundingBox(
                        yMinX, minShipY, yMinZ, yMaxX - 1, maxShipY, yMaxZ - 1);
        BlockPos sourceComputer = flightComputerInFootprint(srcWorld, sourceFootprint);
        AssemblyRefusal assemblyRefusal = sourceComputer == null ? AssemblyRefusal.NO_FLIGHT_COMPUTER
                : VSBridge.assemblyRefusal(srcWorld, sourceComputer, sourceFootprint);
        String refusal = assemblyRefusal == null ? null : VSBridge.describe(assemblyRefusal);
        if (refusal != null) {
            LOGGER.warn("[SPACE] crossShip: ship {} in dim {} cannot be carried - {}. Nothing was cut; the"
                            + " ship stays where it is.",
                    srcShipUuid != null ? srcShipUuid : "at (" + sx + "," + sy + "," + sz + ")",
                    srcWorld.provider.getDimension(), refusal);
            return new CrossResult(null, null, minShipY, maxShipY, refusal);
        }
        // The source ship is deliberately NOT deregistered before the cut, and the order is the whole
        // point. Valkyrien Skies maintains a ship's block set from a chunk hook that resolves the ship
        // THROUGH the per-world registry, so a ship taken out of that registry first is a ship whose
        // block set the cut below no longer updates: it never looks empty, VS's own destroy pass
        // therefore never fires for it, and its physics object is stranded in the loaded set for the
        // life of the world - one left behind per crossing, and the load/unload pass cannot see it
        // either because that one iterates the registry it was just removed from.
        // Cut while it is still registered and the accounting runs: the block set empties, the destroy
        // pass collects it on the next world tick and performs the deregistration itself. Its
        // copy-blocks-back step is guarded on the block set being non-empty, so nothing is resurrected.
        //
        // A source nothing was holding loaded - a crewless or offline departure - is registered but
        // blockless after the cut, and a position lookup can no longer tell it from any other ship.
        // It is collected by more than one hand: the substrate's world-tick pass walks the whole
        // REGISTRY and takes any record that is dead or owns no blocks (WorldServerShipManager.tick),
        // the spawn drain drops this identity's own blockless remnant (dropOwnBlocklessRemnant), a
        // same-world arrival adopts it (VSBridge.adoptOwnRemnant), and it is marked dead by name below.
        // Measured 2026-09-28 on a same-world crossing: removing the mark alone, or the mark and the
        // adoption, still left no entry behind; with all four removed one stayed.
        //
        // This name is also the ship's IDENTITY, and the re-assembly at the destination keeps it (see
        // the assemble call below): the craft that lands is the same ship it was before the cut, so
        // nothing downstream has to re-find it by position. It is resolved by the SAME lookup that
        // chose the shipyard box being cut, so it can never name a different ship than the one this
        // crossing is moving - if that lookup is wrong the crossing is already moving the wrong craft,
        // and keeping the identity adds no risk of its own.
        // Named by the caller when it knows which ship it means; otherwise recovered from the same
        // point the yard above came from, so the two can never disagree with each other (they can
        // still both be about the wrong ship — that is what the identity-keyed form removes).
        java.util.UUID srcShipId = srcShipUuid != null
                ? srcShipUuid : VSBridge.queryableShipUuidAt(srcWorld, sx, sy, sz);
        // The ship's DURABLE name, read off the source record while it still exists, so it can be put
        // on the record that replaces it. Nothing else carries it across: the re-assembly below mints
        // a record whose name is empty, and the only other writer is the craft's own flight computer
        // on a tick - which a hull that arrives with nobody near it does not get. The name is then
        // gone for good, and every lookup keyed by it silently degrades to "whichever craft is
        // nearest" in a world that may hold several. Null propagates as null: a craft that was never
        // named crosses exactly as it did before.
        java.util.UUID srcDurableName = VSBridge.durableIdOf(srcWorld, srcShipId);
        // DECLARE the departure before cutting. The cut is what makes this world's registry drop the
        // craft, and that drop is indistinguishable from a destruction to anything merely watching -
        // so the classification is made HERE, by the code that knows where the ship is going, and the
        // ship manager announces the removal as a departure to dim N rather than a destruction.
        // Without this a crossing tells every consumer that the craft it is carrying, crew aboard,
        // has ceased to exist.
        VSBridge.declareDeparture(srcWorld, srcShipId,
                dstWorld == null ? srcWorld.provider.getDimension()
                        : dstWorld.provider.getDimension());
        // Cut a TIGHT box (not the 256-tall column) and paste into clear sky at dstY (above the
        // destination terrain), so FIND_ALL_BLOCKS grabs only the ship.
        AxisAlignedBB tight = new AxisAlignedBB(yMinX, minShipY, yMinZ, yMaxX, maxShipY + 1, yMaxZ);
        dev.stannismod.stellurgy.util.StorageChunk snap =
                dev.stannismod.stellurgy.util.StorageChunk.cutWorldBB(srcWorld, tight);
        if (snap == null) {
            // Nothing was cut, so nothing will leave the registry on account of this crossing. Take
            // the mark back, or a genuine later destruction of this craft would be reported as a
            // departure to a cell it never reached.
            VSBridge.abandonDeparture(srcWorld, srcShipId);
        }
        // Declare the source FINISHED. It is collected on the next tick of this world whether or not
        // anything had it loaded — which is the case that used to have no collector at all and left a
        // blockless record answering position lookups for the life of the world. Nothing here decides
        // WHEN or in what order; that stays the substrate's, which is the only place it is understood.
        VSBridge.discardShip(srcWorld, srcShipId);
        // The cut took the seat BLOCKS; the dummies bound to them are entities and survive it. On a
        // crossing they must not: the ship is re-assembled in ANOTHER world and its riders are re-seated
        // there on fresh dummies, so a source-side dummy is a chair whose ship no longer exists - and
        // one that clears the flight computer's pilot input every tick if a rider is ever put back near
        // it. Deliberately NOT in the generic cut: an assembly relocation re-pastes the same seat and
        // must leave its pilot seated, which is exactly what BlockPilotSeat.breakBlock's
        // isRelocationInProgress guard buys. A crossing is the case where nothing comes back.
        //
        // Matched by the SEAT BINDING, not by position: a dummy is glued to its ship's world position,
        // which for a managed ship is nowhere near the subspace shipyard box, so an AABB query over the
        // cut box would find none of them.
        for (dev.stannismod.stellurgy.entity.EntityDummy dummy
                : srcWorld.getEntities(dev.stannismod.stellurgy.entity.EntityDummy.class,
                        d -> boundToCutBlocks(d == null ? null : d.getSeatPos(), tight))) {
            dummy.removePassengers();
            dummy.setDead();
        }
        // Force-load the destination paste footprint's chunks first: a freshly-materialized cell world
        // may not have them loaded, in which case setBlockState/isAirBlock see an unloaded (all-air)
        // region and the anchor scan below finds nothing.
        int dstCxMin = dstX >> 4, dstCxMax = (dstX + (yMaxX - yMinX)) >> 4;
        int dstCzMin = dstZ >> 4, dstCzMax = (dstZ + (yMaxZ - yMinZ)) >> 4;
        for (int cx = dstCxMin; cx <= dstCxMax; cx++) {
            for (int cz = dstCzMin; cz <= dstCzMax; cz++) {
                dstWorld.getChunkProvider().provideChunk(cx, cz);
            }
        }
        snap.pasteInWorld(dstWorld, dstX, dstY, dstZ);
        // The paste landed in clear sky, so the first non-air block in the footprint IS a ship block —
        // no offset arithmetic, no risk of anchoring on the destination's terrain.
        int width = yMaxX - yMinX, depth = yMaxZ - yMinZ, height = (maxShipY - minShipY) + 3;
        BlockPos anchor = null;
        outer:
        for (int ey = 0; ey < height; ey++) {
            for (int ex = 0; ex < width; ex++) {
                for (int ez = 0; ez < depth; ez++) {
                    BlockPos p = new BlockPos(dstX + ex, dstY + ey, dstZ + ez);
                    if (!dstWorld.isAirBlock(p)) {
                        anchor = p;
                        break outer;
                    }
                }
            }
        }
        java.util.UUID shipUuid = null;
        if (anchor != null) {
            // Re-assemble under the identity the ship crossed with. Same world as the source on a
            // same-world reposition, where this ship's own blockless remnant is what holds the
            // identity - it is adopted rather than collided with.
            // The paste footprint. The identity is no longer carried across by hand: the craft's
            // flight computer crossed WITH its blocks and still holds the name, so the assembly
            // reads it there — which is the same value `srcDurableName` used to carry, from the
            // same tile, with no call site able to forget it. A paste, not a build: the naming
            // announcement says so, so a consumer reattaches instead of minting a second record.
            shipUuid = pasteTier2Ship(dstWorld, snap, dstX, dstY, dstZ);
            if (shipUuid == null) {
                LOGGER.error("[SPACE] crossShip: pasted the ship from dim {} into dim {} at ({},{},{}) but"
                                + " the assembly took nothing - the source was ALREADY cut, so the ship is"
                                + " now loose blocks at the paste site and is registered nowhere",
                        srcWorld.provider.getDimension(), dstWorld.provider.getDimension(),
                        dstX, dstY, dstZ);
            }
        } else {
            // The only DESTRUCTIVE failure of the four: the source has already been cut by this point,
            // so the ship exists as loose blocks at the paste site and nowhere else. Logged at ERROR
            // with the exact box that was searched, because a silent null here reads downstream as
            // "the jump did not happen" while a ship has in fact been taken apart.
            LOGGER.error("[SPACE] crossShip: pasted the ship from dim {} into dim {} at ({},{},{}) but "
                            + "the anchor scan of the {}x{}x{} paste box found only air - the source was "
                            + "ALREADY cut, so the ship is now loose blocks at the paste site and is "
                            + "registered nowhere",
                    srcWorld.provider.getDimension(), dstWorld.provider.getDimension(),
                    dstX, dstY, dstZ, width, height, depth);
        }
        return new CrossResult(anchor, shipUuid, minShipY, maxShipY);
    }

    /**
     * Non-destructively snapshot the VS ship whose world BB contains {@code (x,y,z)} as a
     * {@code StorageChunk} NBT: the same subspace shipyard + Y-band scan {@link #crossShip} cuts, but via a
     * non-destructive {@code copyWorldBB} (the ship stays parked, unlike the {@code cutWorldBB} in a
     * crossing). The transit persistence re-cuts a parked hyperspace ship this way at each save point so an
     * in-flight jump survives a restart. Returns {@code null} when the shipyard is empty.
     */
    public static net.minecraft.nbt.NBTTagCompound snapshotShipAt(World world, double x, double y, double z) {
        return snapshotOfYard(world, shipyardBoundsAt(world, x, y, z));
    }

    /**
     * The same snapshot, of the ship NAMED by {@code shipUuid} — and the one to reach for whenever the
     * caller knows which ship it means.
     *
     * <p>What the position-keyed form snapshots is whatever craft is nearest the point, with no
     * distance bound. A transit re-cuts its parked hull at every save point, and hyperspace lanes are
     * reused: snapshotting by position there stores one ship's blocks against another ship's jump,
     * and the restart that reads it back pastes the wrong craft into the destination.</p>
     */
    public static net.minecraft.nbt.NBTTagCompound snapshotShipOf(World world,
            java.util.UUID shipUuid) {
        return snapshotOfYard(world, shipyardBoundsOf(world, shipUuid));
    }

    /** The snapshot both forms share, over an already-chosen subspace shipyard box. */
    private static net.minecraft.nbt.NBTTagCompound snapshotOfYard(World world, AxisAlignedBB yard) {
        if (yard == null) {
            return null;
        }
        int yMinX = (int) yard.minX, yMinZ = (int) yard.minZ;
        int yMaxX = (int) yard.maxX, yMaxZ = (int) yard.maxZ;
        // Scan (and force-load) the shipyard for the ship's actual Y band, then copy a TIGHT box - a
        // full-height column would carry 256 layers of void into the snapshot NBT.
        int[] band = scanShipBlockYBand(world, yMinX, yMaxX, yMinZ, yMaxZ);
        if (band == null) {
            return null; // shipyard empty (no ship there)
        }
        AxisAlignedBB tight = new AxisAlignedBB(yMinX, band[0], yMinZ, yMaxX, band[1] + 1, yMaxZ);
        dev.stannismod.stellurgy.util.StorageChunk snap =
                dev.stannismod.stellurgy.util.StorageChunk.copyWorldBB(world, tight);
        net.minecraft.nbt.NBTTagCompound nbt = new net.minecraft.nbt.NBTTagCompound();
        snap.writeToNBT(nbt);
        return nbt;
    }

    /**
     * Paste a {@code StorageChunk} snapshot NBT (from {@link #snapshotShipAt}) into clear sky at
     * {@code (dstX,dstY,dstZ)} in {@code dstWorld} and re-assemble it into a VS ship - the block half of a
     * RESTORED transit's arrival, which has no live source ship to {@link #crossShip}. Mirrors crossShip's
     * paste tail (force-load the footprint, paste, anchor on the first non-air block, assemble); keep the
     * two in step. Returns the ship's anchor and the identity it was assembled under, or {@code null}
     * when the snapshot is empty.
     *
     * <p>Unlike {@link #crossShip} this one has no ship to take an identity FROM - it builds a ship out
     * of stored blocks - so the identity it returns is always a fresh one, and its caller must adopt it
     * rather than keep whatever the ship was called before the restart.</p>
     */
    public static CrossResult pasteAndAssemble(World dstWorld, net.minecraft.nbt.NBTTagCompound snapshot,
                                               int dstX, int dstY, int dstZ) {
        if (snapshot == null) {
            return new CrossResult(null, null, 0, 0);
        }
        dev.stannismod.stellurgy.util.StorageChunk snap =
                new dev.stannismod.stellurgy.util.StorageChunk();
        snap.readFromNBT(snapshot);
        int width = snap.getSizeX(), depth = snap.getSizeZ(), height = snap.getSizeY() + 2;
        if (width <= 0 || snap.getSizeY() <= 0 || depth <= 0) {
            return new CrossResult(null, null, 0, 0); // empty snapshot
        }
        // Force-load the destination paste footprint's chunks first (a freshly-materialized cell world may
        // not have them loaded, in which case setBlockState/isAirBlock see an unloaded all-air region).
        int dstCxMin = dstX >> 4, dstCxMax = (dstX + width) >> 4;
        int dstCzMin = dstZ >> 4, dstCzMax = (dstZ + depth) >> 4;
        for (int cx = dstCxMin; cx <= dstCxMax; cx++) {
            for (int cz = dstCzMin; cz <= dstCzMax; cz++) {
                dstWorld.getChunkProvider().provideChunk(cx, cz);
            }
        }
        snap.pasteInWorld(dstWorld, dstX, dstY, dstZ);
        // The paste landed in clear sky, so the first non-air block in the footprint IS a ship block.
        BlockPos anchor = null;
        outer:
        for (int ey = 0; ey < height; ey++) {
            for (int ex = 0; ex < width; ex++) {
                for (int ez = 0; ez < depth; ez++) {
                    BlockPos p = new BlockPos(dstX + ex, dstY + ey, dstZ + ez);
                    if (!dstWorld.isAirBlock(p)) {
                        anchor = p;
                        break outer;
                    }
                }
            }
        }
        // The footprint, and this one CHANGES BEHAVIOUR: a restored ship now comes back as
        // ITSELF. This path used to anchor on the first non-air block and document the result as
        // "the identity it returns is always a fresh one, and its caller must adopt it" — on the
        // reasoning that the ship it names died with the hyperspace world. The substrate's object
        // did; the NAME did not. It is in the flight computer's own NBT (`shipId`) and the snapshot
        // carries tile entities, so the name was sitting in the pasted blocks the whole time and
        // the ledger row keyed on it now resolves again. A paste, not a build: these blocks came
        // out of a snapshot of a craft that already existed, and the naming announcement says so.
        java.util.UUID shipUuid = pasteTier2Ship(dstWorld, snap, dstX, dstY, dstZ);
        return new CrossResult(anchor, shipUuid, dstY, dstY + snap.getSizeY());
    }

    /**
     * The block-space height (Y span, in blocks) of the VS ship whose world BB contains {@code (x,y,z)},
     * or {@code -1} when no ship is there, or its shipyard is empty. A descent paste-height
     * finder needs this BEFORE the crossing to keep the pasted ship under the destination build height
     * (a paste that clips at Y=256 breaks the {@code FIND_ALL_BLOCKS} flood-fill). Same subspace scan
     * {@link #crossShip} runs internally.
     */
    public static int shipBlockHeight(World world, double x, double y, double z) {
        return shipBlockHeightIn(world, shipyardBoundsAt(world, x, y, z));
    }

    /**
     * The same height, of an ALREADY-CHOSEN shipyard box — the form a caller uses when it has resolved
     * the yard of the ship it means (via {@link #shipyardBoundsOf}) and must not have a second reading
     * silently taken of a different craft. Two measurements of "the ship" that resolve it separately
     * are two chances to disagree.
     */
    public static int shipBlockHeightIn(World world, AxisAlignedBB yard) {
        if (yard == null) {
            return -1;
        }
        int[] band = scanShipBlockYBand(world, (int) yard.minX, (int) yard.maxX,
                (int) yard.minZ, (int) yard.maxZ);
        return band == null ? -1 : (band[1] - band[0]) + 1;
    }

    /**
     * Scan the subspace shipyard XZ footprint over the full {@code 0..256} column for the ship's actual
     * Y band ({@code {minY, maxY}}), or {@code null} when the region holds no blocks. The shipyard holds
     * only this one ship, so any non-air block is a ship block. Shared by {@link #crossShip} (tight cut)
     * and {@link #shipBlockHeight}.
     */
    /**
     * The identity (VS ship uuid, as a string) of the ship that OWNS a subspace block position, or
     * {@code null} when the position belongs to no loaded ship.
     *
     * <p>Answered from the ship's chunk claim — which contains the block or does not — so it is an
     * identity and not a proximity. A caller holding one block of a ship (a pilot seat, a hatch) uses
     * this to say which ship that block belongs to on a world where several ships are loaded at once
     * and their subspace yards are neighbours.</p>
     */
    public static String shipIdOwningBlock(World world, net.minecraft.util.math.BlockPos pos) {
        return VSBridge.shipIdOwningBlock(world, pos);
    }

    /**
     * A single subspace block position of the ship NAMED by {@code shipUuid}, located through the
     * queryable ship registry and a force-loaded scan of its shipyard, or {@code null} when that
     * shipyard is empty.
     */
    public static net.minecraft.util.math.BlockPos shipBlockOf(World world, java.util.UUID shipUuid) {
        if (shipUuid == null) {
            return null;
        }
        return shipBlockInYard(world, shipyardBoundsOf(world, shipUuid));
    }

    /** The first non-air block inside {@code yard}, force-loading its subspace chunks first. */
    private static net.minecraft.util.math.BlockPos shipBlockInYard(World world, AxisAlignedBB yard) {
        if (yard == null) {
            return null;
        }
        int minX = (int) yard.minX, maxX = (int) yard.maxX;
        int minZ = (int) yard.minZ, maxZ = (int) yard.maxZ;
        // Force-load the shipyard chunks first: a headless server holds the ship's physo loaded but its
        // far subspace chunks may not be chunk-loaded, so an un-loaded scan reads all-air.
        if (world instanceof net.minecraft.world.WorldServer) {
            net.minecraft.world.WorldServer ws = (net.minecraft.world.WorldServer) world;
            for (int cx = minX >> 4; cx <= (maxX >> 4); cx++) {
                for (int cz = minZ >> 4; cz <= (maxZ >> 4); cz++) {
                    ws.getChunkProvider().provideChunk(cx, cz);
                }
            }
        }
        for (int wx = minX; wx < maxX; wx++) {
            for (int wy = 0; wy < 256; wy++) {
                for (int wz = minZ; wz < maxZ; wz++) {
                    BlockPos p = new BlockPos(wx, wy, wz);
                    if (!world.isAirBlock(p)) {
                        return p;
                    }
                }
            }
        }
        return null;
    }

    /**
     * The SUBSPACE {@link BlockPos} of the {@code TileAdvancedFlightComputer} on the VS ship whose world BB
     * contains {@code (x,y,z)}, or {@code null} when no ship is there / it carries no flight
     * computer. Same queryable, force-loaded subspace scan as {@link #shipBlockOf}, but matched by tile type
     * instead of "first non-air". The transit depart path holds only a world-frame ship anchor (unlike entry
     * and descent, which run from the AFC tile itself and get its position for free), so it must recover the
     * AFC block - which {@code CrewTransfer.capture} filters the ship's seats against - by scanning the
     * shipyard. Force-loading the far subspace chunks first also makes a subsequent per-seat
     * {@code getTileEntity(seatPos)} resolve, so a depart-time crew capture works even though the nearby
     * pilot only chunk-loaded the ship's RENDER region, not its subspace shipyard.
     */
    public static BlockPos flightComputerAt(net.minecraft.world.WorldServer world,
            double x, double y, double z) {
        return flightComputerInYard(world, shipyardBoundsAt(world, x, y, z));
    }

    /**
     * The SUBSPACE {@link BlockPos} of the flight computer on the ship NAMED by {@code shipUuid} — the
     * identity-keyed twin of {@link #flightComputerAt}, and the one to reach for whenever the caller
     * knows which ship it means.
     *
     * <p>{@link #flightComputerAt} is a scan built on {@link #shipyardBoundsAt}, whose own contract
     * warns that the position-keyed box "answers for whatever craft is nearest — with no distance
     * bound", so in a world holding more than one ship that scan searches a stranger's craft and
     * happily returns a real, wrong flight computer. A caller that then writes to it gets a successful
     * call and no effect on the ship it meant.</p>
     *
     * <p>Answers for a LOADED ship only, from the physics engine's own record of the ship's force
     * controllers (see {@link VSBridge#flightComputerOfLoadedShip}) — no shipyard walk, no chunk
     * loading. An unloaded ship answers {@code null}.</p>
     */
    public static BlockPos flightComputerOf(net.minecraft.world.WorldServer world,
            java.util.UUID shipUuid) {
        return VSBridge.flightComputerOfLoadedShip(world, shipUuid);
    }

    /**
     * The flight computer of the ship a caller NAMES, by whichever identity it holds — and never a
     * stranger's.
     *
     * <p>Tries the physics id first ({@link #flightComputerOf}), which is an identity outright. Where
     * there is none — a crossing whose destination hull the physics mod minted no id for — it falls
     * back to the positional scan at {@code (x,y,z)} and then <b>verifies</b>: the computer it found
     * has to call itself {@code durableShipId} in its own NBT, which is the one thing about a craft
     * that survives every re-assembly. A mismatch answers {@code null} and says so, because the
     * alternative is a real, wrong flight computer that every caller downstream treats as success.</p>
     *
     * <p><b>Why this exists.</b> Arrival points are DETERMINISTIC — a cell-seam carry always lands the
     * same depth inside the face it came in by — so every craft that ever crosses into a cell arrives
     * where the last one did, and "the flight computer at the arrival anchor" names the resident
     * rather than the newcomer as soon as a cell has been visited twice. The crew re-seat learned this
     * already and keys on identity; the paths that put back what was ABOARD did not, and handed one
     * ship's cargo to another.</p>
     *
     * @param vsShipUuid    the physics mod's id for the ship, or {@code null} if the caller has none
     * @param durableShipId the ship's durable Stellurgy id — what the fallback is checked against; a
     *                      {@code null} here disables the fallback entirely rather than accepting
     *                      whatever the scan reaches
     */
    public static BlockPos flightComputerOfNamedShip(net.minecraft.world.WorldServer world,
            java.util.UUID vsShipUuid, java.util.UUID durableShipId, double x, double y, double z) {
        if (world == null) {
            return null;
        }
        if (vsShipUuid != null) {
            BlockPos byIdentity = flightComputerOf(world, vsShipUuid);
            if (byIdentity != null) {
                return byIdentity;
            }
        }
        if (durableShipId == null) {
            return null;
        }
        BlockPos byPosition = flightComputerAt(world, x, y, z);
        net.minecraft.tileentity.TileEntity te =
                byPosition == null ? null : world.getTileEntity(byPosition);
        java.util.UUID found = te instanceof dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer
                ? ((dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer) te).shipIdOrNull()
                : null;
        if (durableShipId.equals(found)) {
            return byPosition;
        }
        if (byPosition != null) {
            // Loud, and it names both: a scan that reached a real computer belonging to somebody else
            // is the failure this method exists to stop, and it is invisible from the caller's side.
            LOGGER.warn("[VS] the flight computer at ({},{},{}) in dim {} belongs to ship {}, not to "
                    + "{} - refusing to answer with a stranger's craft", x, y, z,
                    world.provider.getDimension(), found, durableShipId);
        }
        return null;
    }

    /** The flight-computer scan both resolvers share, over an already-chosen subspace shipyard box. */
    private static BlockPos flightComputerInYard(net.minecraft.world.WorldServer world,
            AxisAlignedBB yard) {
        if (yard == null) {
            return null;
        }
        int minX = (int) yard.minX, maxX = (int) yard.maxX;
        int minZ = (int) yard.minZ, maxZ = (int) yard.maxZ;
        // Force-load the shipyard chunks first (a headless server holds the physo loaded but may not
        // chunk-load its far subspace region, so an un-loaded scan finds no tile) - same reason as shipBlockOf.
        for (int cx = minX >> 4; cx <= (maxX >> 4); cx++) {
            for (int cz = minZ >> 4; cz <= (maxZ >> 4); cz++) {
                world.getChunkProvider().provideChunk(cx, cz);
            }
        }
        for (int wx = minX; wx < maxX; wx++) {
            for (int wy = 0; wy < 256; wy++) {
                for (int wz = minZ; wz < maxZ; wz++) {
                    BlockPos p = new BlockPos(wx, wy, wz);
                    net.minecraft.tileentity.TileEntity te = world.getTileEntity(p);
                    if (te instanceof dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer) {
                        return p;
                    }
                }
            }
        }
        return null;
    }

    private static int[] scanShipBlockYBand(World world, int minX, int maxX, int minZ, int maxZ) {
        // Force-load the shipyard chunks first so the scan reads the ship's real blocks, not an
        // unloaded all-air region (a headless server may hold the physo loaded but not chunk-load its
        // far subspace shipyard). A no-op for chunks already loaded (e.g. an active planet-side ship).
        if (world instanceof net.minecraft.world.WorldServer) {
            net.minecraft.world.WorldServer ws = (net.minecraft.world.WorldServer) world;
            for (int cx = minX >> 4; cx <= (maxX >> 4); cx++) {
                for (int cz = minZ >> 4; cz <= (maxZ >> 4); cz++) {
                    ws.getChunkProvider().provideChunk(cx, cz);
                }
            }
        }
        int minShipY = Integer.MAX_VALUE, maxShipY = Integer.MIN_VALUE;
        for (int wx = minX; wx < maxX; wx++) {
            for (int wy = 0; wy < 256; wy++) {
                for (int wz = minZ; wz < maxZ; wz++) {
                    if (!world.isAirBlock(new BlockPos(wx, wy, wz))) {
                        if (wy < minShipY) minShipY = wy;
                        if (wy > maxShipY) maxShipY = wy;
                    }
                }
            }
        }
        return minShipY == Integer.MAX_VALUE ? null : new int[]{minShipY, maxShipY};
    }

    /**
     * Create a flight backend that drives the Valkyrien Skies ship anchored at
     * {@code anchorPos} as a velocity setpoint (model A), or {@code null} when VS is
     * absent. The return type is the Stellurgy-core {@link IFlightBackend}, so a caller in
     * Stellurgy core (e.g. the Advanced Flight Computer tile) never references a VS type —
     * the VS-importing {@code VSFlightBackend} is loaded only past this gate.
     */
    public static IFlightBackend createShipFlightBackend(World world, BlockPos anchorPos) {
        return new VSFlightBackend(world, anchorPos);
    }

    /**
     * The body&rarr;world attitude of the Valkyrien Skies ship managing the block at
     * {@code pos}, or {@code null} when no ship manages it. Returns
     * the Stellurgy-core {@link FreeFlightPhysics.Quat} so a caller in Stellurgy core never sees a
     * VS type. Free Flight integrates the pilot's body rates over this each tick.
     */
    public static FreeFlightPhysics.Quat getShipAttitude(World world, BlockPos pos) {
        return VSBridge.getShipAttitude(world, pos);
    }

    /** The attitude the ship managing {@code pos} had at the previous game tick, or {@code null}. */
    public static FreeFlightPhysics.Quat getShipPrevAttitude(World world, BlockPos pos) {
        return quat(VSBridge.shipPrevAttitude(world, pos));
    }

    /**
     * The attitude of the ship managing {@code pos} at {@code partialTicks} between its previous and
     * current game tick, or {@code null} if no ship manages it. What a camera locked to the ship
     * draws: the raw attitude steps at 20 Hz, and a station-keeping ship's hunting then shows as
     * jitter at any frame rate.
     */
    public static FreeFlightPhysics.Quat getShipAttitude(World world, BlockPos pos, float partialTicks) {
        FreeFlightPhysics.Quat cur = VSBridge.getShipAttitude(world, pos);
        FreeFlightPhysics.Quat prev = getShipPrevAttitude(world, pos);
        return cur == null || prev == null ? null : FreeFlightPhysics.slerp(prev, cur, partialTicks);
    }

    /** {@link #getShipAttitude(World, BlockPos, float)} for the ship {@code shipId}. */
    public static FreeFlightPhysics.Quat shipAttitudeForId(World world, String shipId, float partialTicks) {
        if (shipId == null) {
            return null;
        }
        FreeFlightPhysics.Quat cur = shipAttitudeForId(world, shipId);
        FreeFlightPhysics.Quat prev = quat(VSBridge.shipPrevAttitudeForId(world, shipId));
        return cur == null || prev == null ? null : FreeFlightPhysics.slerp(prev, cur, partialTicks);
    }

    private static FreeFlightPhysics.Quat quat(double[] q) {
        return q == null ? null : new FreeFlightPhysics.Quat(q[0], q[1], q[2], q[3]);
    }

    /**
     * Move a point or a direction between the world frame and the frame of the ship {@code entity}
     * is aboard. In the ship's own frame the deck is axis-aligned and "down" is plain {@code -Y}, so
     * an aboard entity's movement can be resolved there with ordinary rules and mapped back. Each
     * returns {@code null} when the entity is aboard no loaded ship, so callers fall
     * back to vanilla movement. Only Stellurgy-core/MC types cross the gate.
     */
    public static double[] toShipFrame(net.minecraft.entity.Entity e, double x, double y, double z) {
        return (e == null) ? null : VSBridge.toShipFrame(e, x, y, z);
    }

    /** Ship-frame point to world point. See {@link #toShipFrame}. */
    public static double[] toWorldFrame(net.minecraft.entity.Entity e, double x, double y, double z) {
        return (e == null) ? null : VSBridge.toWorldFrame(e, x, y, z);
    }

    /** World direction to ship-frame direction (rotation only). See {@link #toShipFrame}. */
    public static double[] rotateToShipFrame(net.minecraft.entity.Entity e, double x, double y, double z) {
        return (e == null) ? null : VSBridge.rotateToShipFrame(e, x, y, z);
    }

    /** Ship-frame direction to world direction (rotation only). See {@link #toShipFrame}. */
    public static double[] rotateToWorldFrame(net.minecraft.entity.Entity e, double x, double y, double z) {
        return (e == null) ? null : VSBridge.rotateToWorldFrame(e, x, y, z);
    }

    // ---- Anchored (by-ship-id) frame access. A capture episode resolves every transform through
    // the ship it was captured on (its ShipData UUID string), never by re-picking a ship from
    // world-AABB containment mid-episode. Each returns null when THAT ship is not
    // loaded, so callers release/fall back to vanilla. Only Stellurgy-core/MC types cross the gate.

    /** UUID string of the ship whose SUBSPACE claim manages {@code pos} (unambiguous — claims of
     *  distinct ships never overlap), or {@code null}. The anchor resolver for a seat-based seed. */
    public static String shipIdManagingBlock(World world, BlockPos pos) {
        return (world == null || pos == null)
                ? null : VSBridge.shipIdManagingBlock(world, pos);
    }

    /**
     * Whether this block sits in the shipyard and NO ship claims it — the window in which a machine
     * aboard a ship must do nothing at all.
     *
     * <h3>Why the window exists</h3>
     * <p>A ship's chunks and its ship object do not arrive together. The manager queues a background
     * load and the chunks come into memory before the {@code PhysicsObject} exists, and a shipyard
     * chunk can also be pulled in by anything that force-loads a region. In that window the blocks
     * are there, their tiles tick, and every coordinate they hold is a SHIPYARD address — millions
     * of blocks from where the ship actually is. A machine that acts on those numbers is acting on a
     * position no player can reach.</p>
     *
     * <h3>The rule</h3>
     * <p>Nothing aboard a ship runs until the ship is named. Not "runs carefully", not "runs with a
     * fallback": a subsystem that cannot say where it is has nothing correct to do, and the cheapest
     * correct behaviour is to wait. This is the one question it has to ask to know that.</p>
     */
    public static boolean isOnUnnamedShip(World world, BlockPos pos) {
        return isBlockInShipyard(pos) && registeredShipIdManagingBlock(world, pos) == null;
    }

    /**
     * Whether {@code pos} is inside the shipyard region — the far-off block range VS keeps ship
     * blocks in. Answered from the allocator's constants alone, with no ship registry consulted.
     */
    public static boolean isBlockInShipyard(BlockPos pos) {
        return VSBridge.isBlockInShipyard(pos);
    }

    /** UUID string of the ship whose subspace claim manages {@code pos} as the REGISTRY knows it —
     *  answered whether or not that ship is currently simulated. Use this for questions about a
     *  ship's IDENTITY; {@link #shipIdManagingBlock} answers about its live physics and is null for
     *  every ship nobody is standing near. */
    public static String registeredShipIdManagingBlock(World world, BlockPos pos) {
        return (world == null || pos == null)
                ? null : VSBridge.registeredShipIdManagingBlock(world, pos);
    }

    /** Whether the ship {@code shipUuid} still has a live registry record, loaded or not; {@code null}
     *  when the registry could not be asked. */
    public static Boolean shipRecordLive(World world, java.util.UUID shipUuid) {
        return (world == null || shipUuid == null) ? null : VSBridge.shipRecordLive(world, shipUuid);
    }

    /** UUID strings of every loaded ship whose grown world AABB contains {@code (x,y,z)} — the
     *  first-contact candidate list (possibly empty; never null). */
    public static java.util.List<String> shipIdsAt(World world, double x, double y, double z) {
        return (world == null)
                ? java.util.Collections.<String>emptyList() : VSBridge.shipIdsAt(world, x, y, z);
    }

    /** Every loaded ship's grown world AABB, by uuid string — the candidate list for a swept SEGMENT
     *  rather than a point (possibly empty; never null). */
    public static java.util.Map<String, AxisAlignedBB> loadedShipWorldBounds(World world) {
        return (world == null)
                ? java.util.Collections.<String, AxisAlignedBB>emptyMap()
                : VSBridge.loadedShipWorldBounds(world);
    }

    /** A known snapshot (possibly empty), or no snapshot when the backend cannot answer. */
    public static java.util.Optional<java.util.Map<String, AxisAlignedBB>> loadedShipWorldBoundsIfAvailable(World world) {
        return world == null ? java.util.Optional.empty()
                : VSBridge.loadedShipWorldBoundsIfAvailable(world);
    }

    /** The anchored craft's immutable game-pose frame, absent when its real pose cannot be read. */
    public static java.util.Optional<dev.stannismod.stellurgy.gravity.BodyFrame> shipBodyFrameFor(World world, String shipId) {
        return world == null ? java.util.Optional.empty() : VSBridge.shipBodyFrameFor(world, shipId);
    }

    /** World point to ship-frame point, for the anchored ship. See the anchored-access note. */
    public static double[] toShipFrameFor(World world, String shipId, double x, double y, double z) {
        return (world == null) ? null : VSBridge.toShipFrameFor(world, shipId, x, y, z);
    }

    /** Ship-frame point to world point, for the anchored ship. */
    public static double[] toWorldFrameFor(World world, String shipId, double x, double y, double z) {
        return (world == null) ? null : VSBridge.toWorldFrameFor(world, shipId, x, y, z);
    }

    /** Ship-frame point to world point through the ship's RENDER pose — where the renderer draws
     *  that point this frame, as opposed to where the game-tick transform places it. Client-side
     *  observable (null on a dedicated server or when the ship is not loaded). */
    public static double[] renderToWorldFrameFor(World world, String shipId, double x, double y, double z) {
        return (world == null)
                ? null : VSBridge.renderToWorldFrameFor(world, shipId, x, y, z);
    }

    /** World direction to ship-frame direction (rotation only), for the anchored ship. */
    public static double[] rotateToShipFrameFor(World world, String shipId, double x, double y, double z) {
        return (world == null) ? null : VSBridge.rotateToShipFrameFor(world, shipId, x, y, z);
    }

    /** Ship-frame direction to world direction (rotation only), for the anchored ship. */
    public static double[] rotateToWorldFrameFor(World world, String shipId, double x, double y, double z) {
        return (world == null) ? null : VSBridge.rotateToWorldFrameFor(world, shipId, x, y, z);
    }

    /** The world-frame velocity of the ship {@code shipId} at a world point, in BLOCKS PER TICK — its
     *  linear velocity plus its rotation's tangential velocity there — or null when that ship is not
     *  loaded on this side. A deck's carry, a hull-borne round's carry and a ship-mounted gun's own
     *  motion all read this one number. */
    public static double[] shipVelocityAtPointFor(World world, String shipId, double x, double y, double z) {
        return (world == null)
                ? null : VSBridge.shipVelocityAtPointFor(world, shipId, x, y, z);
    }

    /** The velocity {@code shipId} DECLARED at a world point, in BLOCKS PER TICK, or null when that ship
     *  is not loaded on this side: {@link #shipVelocityAtPointFor} without the rate a client's shown
     *  pose adds while retiring its own prediction error. The craft's motion that a body's own velocity
     *  is measured against. */
    public static double[] declaredShipVelocityAtPointFor(World world, String shipId, double x, double y, double z) {
        return (world == null)
                ? null : VSBridge.declaredShipVelocityAtPointFor(world, shipId, x, y, z);
    }

    /** Declare where the player this client plays stands on {@code shipId}'s deck, in its frame, for the
     *  movement packet he sends this tick: the server then maps the point through its own pose rather
     *  than re-deriving it from a world position computed through this client's. */
    public static void declareMovementClaim(net.minecraft.entity.Entity entity, String shipId,
                                            double x, double y, double z) {
        VSBridge.declareMovementClaim(entity, shipId, x, y, z);
    }

    /** Clear the physics mod's own entity-to-ship association (its {@code EntityDraggable} drag
     *  anchor) for a body Stellurgy resolves ship-locally — the drag is a second mover that fights the
     *  ship-frame resolution from a stale anchor the suppressed collision injector can never
     *  refresh. Called every resolved tick; a no-op (false) when the entity is not
     *  draggable, or the association is already clear. */
    public static boolean suppressShipDrag(net.minecraft.entity.Entity entity) {
        return entity != null && VSBridge.clearEntityShipAssociation(entity);
    }

    /** The anchored ship's stay region in SUBSPACE, grown by {@code margin} — the release-hysteresis
     *  bound for an aboard body (attitude-invariant; boundary at least {@code margin} from every hull
     *  block). Null when the ship is not loaded. */
    public static net.minecraft.util.math.AxisAlignedBB subspaceStayRegion(World world, String shipId, double margin) {
        return (world == null)
                ? null : VSBridge.subspaceStayRegion(world, shipId, margin);
    }

    /** How many blocks the ship's own data says it owns ({@code ShipData.blockPositions}), or -1
     *  when the ship is not loaded on this side. The authoritative assembled-block
     *  count — a fixture that should have N blocks but reports fewer lost them at assembly. */
    public static int shipBlockCount(World world, String shipId) {
        return (world == null) ? -1 : VSBridge.shipBlockCount(world, shipId);
    }

    /** Known radius coverage of this craft's non-air block cells; empty while required chunks are absent. */
    public static java.util.Optional<Boolean> shipBlocksWithinDistance(World world, String shipId,
            net.minecraft.util.math.Vec3d subspacePoint, double radiusBlocks) {
        return world == null ? java.util.Optional.empty()
                : VSBridge.shipBlocksWithinDistance(world, shipId, subspacePoint, radiusBlocks);
    }

    /** Complete tile snapshot only when every claimed chunk is present; never loads a missing chunk. */
    public static java.util.Optional<java.util.List<net.minecraft.tileentity.TileEntity>> shipTileEntitiesIfChunksLoaded(
            World world, String shipId) {
        return world == null ? java.util.Optional.empty() : VSBridge.shipTileEntitiesIfChunksLoaded(world, shipId);
    }

    /**
     * Read-only diagnostic of what Valkyrien Skies already knows about {@code entity}'s relationship
     * to a ship: its last-touched ship, whether VS counts it as standing on that ship
     * ({@code ticksPartOfGround}), the motion VS imparts to it, whether VS considers it mounted, and
     * its position mapped into the ship's subspace. Returns a plain JDK map, or {@code null} when VS
     * is absent or cannot be consulted. Used to decide how much of a ship-local movement frame VS
     * already supplies before Stellurgy builds its own. Only Stellurgy-core/MC types cross the gate.
     */
    public static java.util.Map<String, Object> getEntityShipMovementData(net.minecraft.entity.Entity entity) {
        if (entity == null) {
            return null;
        }
        return VSBridge.entityShipMovementData(entity);
    }

    /**
     * Read-only transform-consistency diagnostic for the ship {@code entity} is aboard: whether the VS
     * vector rotate (the MOVEMENT frame) and the attitude quaternion (the CAMERA/gravity frame) agree,
     * plus the position/rotation round-trip errors. A plain JDK map, or {@code null} when the entity is aboard no loaded ship. Only Stellurgy-core/MC types cross the gate.
     */
    public static java.util.Map<String, Object> transformConsistency(net.minecraft.entity.Entity entity) {
        if (entity == null) {
            return null;
        }
        return VSBridge.transformConsistency(entity);
    }

    /**
     * The world-frame position {@code [x,y,z]} of the ship managing the block at {@code pos} (its
     * transform position), or {@code null} when no ship manages it. Managed-block
     * keyed like {@link #getShipAttitude} — on a shared server each flight computer reads its OWN
     * ship, never a neighbour's. The tier-2 entry ceiling check reads this each pilot tick. Only
     * Stellurgy-core/MC types cross the gate.
     */
    public static double[] getShipWorldPosition(World world, BlockPos pos) {
        return VSBridge.shipWorldPosition(world, pos);
    }

    /**
     * The world-frame linear velocity {@code [x,y,z]} (blocks/second) of the ship managing the block
     * at {@code pos}, or {@code null} when no ship manages it. Used to capture the
     * live velocity as a Flight-Assist setpoint on re-enable. Only Stellurgy-core/MC types cross the gate.
     */
    public static double[] getShipVelocity(World world, BlockPos pos) {
        return VSBridge.shipLinearVelocity(world, pos);
    }


    /**
     * The body&rarr;world attitude of the loaded ship the point {@code (x,y,z)} is aboard, or
     * {@code null} when the point is aboard no ship. Located by containment, so it
     * answers for a crew member standing anywhere on the deck, not only for a block on the ship.
     * Resolves on both sides. Only Stellurgy-core/MC types cross the gate.
     */
    public static FreeFlightPhysics.Quat shipAttitudeAt(World world, double x, double y, double z) {
        double[] q = VSBridge.shipAttitudeAt(world, x, y, z);
        return q == null ? null : new FreeFlightPhysics.Quat(q[0], q[1], q[2], q[3]);
    }

    /**
     * The body&rarr;world attitude of the ship {@code shipId}, or {@code null} when that ship is not loaded on this side. Use this - not {@link #shipAttitudeAt} - whenever the
     * ship is already known by id: containment answers for whatever box a point falls inside, which
     * is a different question and a large air volume around the hull.
     */
    public static FreeFlightPhysics.Quat shipAttitudeForId(World world, String shipId) {
        if (shipId == null) {
            return null;
        }
        double[] q = VSBridge.shipAttitudeForId(world, shipId);
        return q == null ? null : new FreeFlightPhysics.Quat(q[0], q[1], q[2], q[3]);
    }

    /** The attitude of the ship {@code entity} is aboard, or {@code null}. See {@link #shipAttitudeAt}. */
    public static FreeFlightPhysics.Quat shipAttitudeFor(net.minecraft.entity.Entity entity) {
        if (entity == null || entity.world == null) {
            return null;
        }
        return shipAttitudeAt(entity.world, entity.posX, entity.posY, entity.posZ);
    }

    // THE NEAREST-SHIP LOOKUPS ARE GONE — removed 2026-09-14 on the maintainer's ruling, and the
    // reason is geometric rather than stylistic: a ship's blocks live in its SUBSPACE, so in the
    // world it has a pose and no extent a distance could be measured to. "The ship nearest this
    // point" therefore compares a number against a quantity that describes nothing, and a BOUND on
    // it is not a mitigation — it is a threshold on the same meaningless number. Unbounded, the
    // lookup cannot fail and so cannot warn: it once mounted a pilot onto a craft 16,000,000 blocks
    // away and the reply was shaped exactly like success.
    //
    // A ship is named by its id. Where a caller has only a place, the honest question is CONTAINMENT
    // ({@link #shipIdsAt}), and its answer is a LIST whose size the caller must look at — two hulls
    // can occupy one space. A diagnostic of the form "did my ship end up where I put it" resolves
    // the ship by id FIRST and then reads its pose; there is no other order that says anything.

    /**
     * The world position {@code [x, y, z]} of the pilot seat at ship-subspace {@code seatPos},
     * or {@code null} when no ship manages the seat. Lets a seated rider be glued
     * to its ship's live world location every tick (the seat block itself lives in a distant,
     * stationary shipyard subspace). Only Stellurgy-core/MC types cross the gate.
     */
    public static double[] getSeatWorldPosition(World world, BlockPos seatPos) {
        return VSBridge.seatWorldPosition(world, seatPos);
    }

    /**
     * The world position {@code [x, y, z]} of the pilot seat at ship-subspace {@code seatPos} on a ship the
     * registry knows — <b>loaded or not</b> — or {@code null} when no registered ship owns
     * that block. Use this wherever the question is "where is this seat" rather than "is this rider still
     * on a live ship": a ship's loaded state is decided by player proximity and re-decided every tick, so a
     * step that has nobody near it yet (a crew re-seat on arrival carries the crew there itself) must not
     * be gated on it. See {@link #getSeatWorldPosition} for the liveness-sensitive variant.
     */
    public static double[] getRegisteredSeatWorldPosition(World world, BlockPos seatPos) {
        return VSBridge.registeredSeatWorldPosition(world, seatPos);
    }

    /**
     * The world position {@code [x, y, z]} of the SUBSPACE point {@code (sx, sy, sz)} on the ship
     * that manages {@code managedBlock}, asked of the registry so it answers for an UNLOADED ship
     * too; {@code null} when no registered ship owns that block.
     *
     * <p>The continuous counterpart of {@link #getRegisteredSeatWorldPosition}: where that one puts
     * a rider on a seat BLOCK, this one puts a crew member on his feet back at the deck point he
     * was standing on. Both are keyed on a block the ship owns, so the frame the caller must supply
     * is the same one — a managed SUBSPACE block, never a world anchor.</p>
     */
    public static double[] getRegisteredSubspacePointWorldPosition(World world, BlockPos managedBlock,
                                                                   double sx, double sy, double sz) {
        return VSBridge.registeredSubspacePointToWorld(world, managedBlock, sx, sy, sz);
    }

    /**
     * Every ship the registry knows in {@code world}, as uuid -> world position; empty when the
     * physics mod is absent. Registry-keyed, so it answers for ships nobody is near.
     */
    /**
     * Every ship in {@code world}'s REGISTRY — loaded or not, with blocks or without — each as a flat
     * map of primitives: {@code id}, {@code durableId}, {@code blocks}, {@code loaded}, {@code dead}.
     *
     * <p>The registry is the half no instrument could see: every other reading in the tree is about
     * LOADED ships, so a blockless craft nothing had loaded was invisible while still answering
     * position lookups and holding a lane. Only Stellurgy-core types cross the gate.</p>
     */
    public static java.util.List<java.util.Map<String, Object>> registeredShips(World world) {
        if (world == null) {
            return java.util.Collections.emptyList();
        }
        return VSBridge.registeredShips(world);
    }

    public static java.util.Map<java.util.UUID, double[]> registeredShipPoses(World world) {
        if (world == null) {
            return java.util.Collections.emptyMap();
        }
        return VSBridge.registeredShipPoses(world);
    }

    /**
     * The physics mod's ship uuid for the craft carrying Stellurgy's DURABLE ship id {@code durableId}, or
     * {@code null} when {@code world} holds no such craft.
     *
     * <p>This is the translation between the two identities a tier-2 ship has, and the reason a
     * caller that KNOWS which ship it means no longer has to ask which one is nearest a point. The
     * durable id is minted by the ship's flight computer and persisted because it outlives a
     * re-assembly; everything in the physics mod is keyed by its own uuid. Indexed on that side, so
     * this costs one probe.</p>
     *
     * <p><b>The index is a CACHE, and a miss is answered from the source of truth.</b> The durable id
     * lives in the flight computer's own NBT — that is the canonical copy, it rides every relocation
     * and every crossing verbatim, and the record on the physics side is a reverse index kept beside
     * it so this question costs one probe instead of a shipyard scan. Two copies of one fact can
     * disagree, and one did: the assembler minted the id and never bound it, so every craft that had
     * not yet crossed was unfindable by its own name. So a miss here does NOT answer {@code null} —
     * it walks this world's ships, reads each one's computer, and REPAIRS the index from what it
     * finds. A call site that forgets to bind therefore costs one scan, not a wrong answer.</p>
     *
     * <p>Answers {@code null} only when no craft in {@code world} carries that name — which is every
     * craft Stellurgy does not own. A caller must treat that as "could not establish", never as "not this
     * ship".</p>
     */
    public static java.util.UUID shipUuidOfDurableId(World world, String durableId) {
        if (world == null || durableId == null) {
            return null;
        }
        try {
            java.util.UUID wanted = java.util.UUID.fromString(durableId);
            java.util.UUID indexed = VSBridge.shipUuidOfDurableId(world, wanted);
            return indexed != null ? indexed : rebindFromFlightComputers(world, wanted);
        } catch (IllegalArgumentException notAnIdentity) {
            return null; // a synthetic id names no ship; the caller falls back as before
        }
    }

    /**
     * The durable id carried on the RECORD of the craft {@code vsShipUuid}, or {@code null}. The same
     * question {@link #shipUuidOfDurableId} answers from the other end, and reading both separates a
     * craft that was never bound from a binding the lookup cannot find.
     */
    /**
     * The index repair: find the ship in {@code world} whose FLIGHT COMPUTER carries {@code wanted},
     * bind it, and answer. {@code null} when no craft here does.
     *
     * <p>Deliberately the expensive path, and deliberately only on a miss. It resolves each candidate's
     * computer, which force-loads that ship's subspace shipyard — affordable because a slot world holds
     * a craft or two and hyperspace a handful of lanes, and because it happens once: the binding it
     * writes is what every later question reads.</p>
     */
    private static java.util.UUID rebindFromFlightComputers(World world, java.util.UUID wanted) {
        if (!(world instanceof net.minecraft.world.WorldServer)) {
            return null;
        }
        net.minecraft.world.WorldServer server = (net.minecraft.world.WorldServer) world;
        for (java.util.UUID candidate : registeredShipPoses(world).keySet()) {
            BlockPos afc = flightComputerOf(server, candidate);
            net.minecraft.tileentity.TileEntity te = afc == null ? null : server.getTileEntity(afc);
            if (!(te instanceof dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer)) {
                continue;
            }
            java.util.UUID named = ((dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer) te)
                    .shipIdOrNull();
            if (wanted.equals(named)) {
                LOGGER.info("[VS] ship {} in dim {} carries durable id {} on its flight computer but "
                                + "was not indexed under it; binding it now", candidate,
                        server.provider.getDimension(), wanted);
                VSBridge.bindDurableId(world, candidate, wanted);
                return candidate;
            }
        }
        return null;
    }

    public static java.util.UUID durableIdOfShip(World world, java.util.UUID vsShipUuid) {
        return (world == null || vsShipUuid == null)
                ? null : VSBridge.durableIdOf(world, vsShipUuid);
    }

    /**
     * Bind Stellurgy's durable ship id {@code durableId} to the craft {@code vsShipUuid}, so
     * {@link #shipUuidOfDurableId} can translate between them.
     *
     * <p>Called wherever a tier-2 craft becomes (or becomes again) the ship a durable id names: at
     * assembly, and after a crossing re-assembles it at the far end. Cheap and idempotent, so binding
     * again on a ship that already carries it costs nothing.</p>
     *
     * @return {@code true} when the ship was found and bound
     */
    public static boolean bindDurableShipId(World world, java.util.UUID vsShipUuid,
                                            java.util.UUID durableId) {
        return world != null && vsShipUuid != null
                && VSBridge.bindDurableId(world, vsShipUuid, durableId);
    }

    /**
     * The uuid of the registered ship parked within {@code HyperspaceTiles.SPACING_BLOCKS / 4} of
     * {@code (x,y,z)}, or {@code null}. For a PARKED ship, whose transform does not move and whose
     * neighbours are a lane apart; never for a lookup where "nearest" could mean anything.
     */
    public static java.util.UUID shipUuidAt(World world, double x, double y, double z) {
        if (world == null) {
            return null;
        }
        return VSBridge.shipUuidNear(world, x, y, z,
                dev.stannismod.stellurgy.space.HyperspaceTiles.SPACING_BLOCKS / 4.0);
    }

    /**
     * Mark the registered ship {@code uuid} finished, loaded or not, so the substrate collects it on
     * its next tick and DISCARDS its blocks. {@code false} when {@code world} registers no such ship.
     */
    public static boolean discardShip(World world, java.util.UUID uuid) {
        return world != null && VSBridge.discardShip(world, uuid);
    }

    /**
     * Whether Valkyrien Skies ship support (its per-world ship manager) is attached to
     * {@code world}. Used by the space slot-pool spike to confirm VS lights up on a
     * dynamically-created pool world, not just the vanilla/Stellurgy dimensions. {@code false} when VS
     * is absent or its manager is not present. Only Stellurgy-core/MC types cross the gate.
     */
    public static boolean hasShipSupport(World world) {
        return VSBridge.hasShipSupport(world);
    }

    /**
     * Enable physics on the ship managing the block at {@code pos} (a safe no-op when VS is
     * absent or no ship manages it). Only Stellurgy-core/MC types cross the gate.
     */
    public static void ensureShipPhysicsEnabled(World world, BlockPos pos) {
        VSBridge.ensureShipPhysicsEnabled(world, pos);
    }

    /**
     * Where the REGISTERED ship {@code shipUuid} stands in {@code world} — its transform position off its
     * registry record, loaded or not — or {@code null} when this world registers no such ship.
     */
    public static double[] registeredShipPosition(World world, java.util.UUID shipUuid) {
        return shipUuid == null ? null : VSBridge.registeredShipPosition(world, shipUuid);
    }

    /**
     * Whether {@code world}'s ship registry holds the ship {@code shipUuid}, loaded or not. A lookup by
     * identity: it says nothing about any other ship the registry holds.
     */
    public static boolean isShipRegistered(World world, java.util.UUID shipUuid) {
        return VSBridge.isShipRegistered(world, shipUuid);
    }

    /**
     * TEST-ONLY: send {@code to} the substrate's ship-index message naming {@code ship} as loaded (or, with
     * {@code load} false, unloaded) in {@code dimension}, outside the substrate's own schedule — so a probe
     * can deliver an index entry the server would not have sent at that moment.
     */
    public static void sendShipIndexEntry(net.minecraft.entity.player.EntityPlayerMP to, int dimension,
                                          java.util.UUID ship, boolean load) {
        VSBridge.sendShipIndexEntry(to, dimension, ship, load);
    }

    /**
     * TEST-ONLY FAULT INJECTION: register a blockless, unloaded ship record in {@code world}.
     *
     * <p>Answers {@code [uuid, registeredRightAfterTheAdd]} ({@code "true"}/{@code "false"}), or
     * {@code null} when the add did not take — absence rather than a fabricated pair, because a caller
     * that got {@code ["", "false"]} could not tell "no physics mod" from "the plant did nothing".</p>
     */
    public static String[] strandBlocklessRecord(World world, net.minecraft.util.math.BlockPos anchor) {
        return VSBridge.strandBlocklessRecord(world, anchor);
    }


    /**
     * Force every known ship in {@code world} loaded and physics-enabled (headless/no-observer
     * equivalent of a nearby player loading it).
     *
     * @return {@code [requested, alreadyLoaded]} — a load is queued only for a ship that has no
     *         physics object yet, so a caller can tell "nothing needed loading" from "there was
     *         nothing here"; {@code null} when no ship was named.
     */
    /**
     * Enable physics on the registered ship {@code uuid} and request its load when it is not loaded:
     * {@code -1} when {@code world} registers no such ship, {@code 0} when it was already loaded,
     * {@code 1} when a load was requested.
     */
    public static int loadShip(World world, java.util.UUID uuid) {
        return world == null || uuid == null ? -1 : VSBridge.loadShip(world, uuid);
    }

    public static int[] loadAllShips(World world) {
        return VSBridge.loadAllShipsCounted(world);
    }

    /**
     * The physics record of the ship NAMED by {@code shipId}, as {@code [mass, comX, comY, comZ]} in
     * its own frame, or {@code null} when this world holds no such ship.
     *
     * <p>Exists so a test can see the number the mass model wrote: the whole server suite stayed green
     * through the change that replaced how every block's mass is decided, because nothing in it ever
     * asked a ship what it weighed.</p>
     */
    public static double[] shipInertiaById(World world, String shipId) {
        return VSBridge.shipInertiaById(world, shipId);
    }

    /**
     * State of the loaded ship named by {@code shipId} as
     * {@code [posX,posY,posZ, qw,qx,qy,qz, velX,velY,velZ]}, or {@code null} when that ship is not loaded here. Position-independent — which is the whole point: this is how a
     * ship is asked about, now that the nearest-ship lookups are gone.
     */
    public static double[] shipStateById(World world, String shipId) {
        return VSBridge.shipStateById(world, shipId);
    }

    /**
     * The world-frame angular velocity {@code [x,y,z]} (rad/s) of the ship named by
     * {@code shipId}, or {@code null} when that ship is not loaded here.
     */
    public static double[] shipAngularVelocityById(World world, String shipId) {
        return VSBridge.shipAngularVelocityById(world, shipId);
    }

    /**
     * Set the linear-velocity setpoint (blocks/second, world frame) of the loaded ship named by
     * {@code shipId}; a safe no-op returning false when that id names no ship
     * loaded here.
     */
    public static boolean pushShipById(World world, String shipId,
                                       double vx, double vy, double vz) {
        return VSBridge.pushShipById(world, shipId, vx, vy, vz);
    }

    /**
     * TEST-ONLY: directly set the angular velocity (rad/s, world frame) of the ship named by
     * {@code shipId}, bypassing the flight controller, so a test can spin a ship to a fully
     * inverted attitude via free physics. A safe no-op returning false when that
     * id names no ship loaded here.
     */
    public static boolean spinShipById(World world, String shipId,
                                       double wx, double wy, double wz) {
        return VSBridge.spinShipById(world, shipId, wx, wy, wz);
    }

    /**
     * The gates VS applies before ticking a ship's physics, plus its controller count — see
     * {@code VSBridge.shipPhysicsGatesById}. {@code null} when the id names no ship
     * loaded here.
     */
    public static int[] shipPhysicsGatesById(World world, String shipId) {
        return VSBridge.shipPhysicsGatesById(world, shipId);
    }

    /**
     * Enable physics on the ship named by {@code shipId} — what a bare assembled ship needs before
     * its flight computer's controller is stepped at all. A safe no-op returning false when VS is
     * absent or that id names no ship loaded here.
     */
    public static boolean enableShipPhysicsById(World world, String shipId) {
        return VSBridge.enableShipPhysicsById(world, shipId);
    }

    /**
     * Is a seat dummy bound to blocks a crossing is taking away — i.e. does the SEAT it is glued to
     * lie inside {@code cutBox}?
     *
     * <p>This is the whole of "nothing comes back bound to what was removed", and it is a decision
     * about the seat, never about the dummy. A dummy rides at its ship's WORLD position, which for a
     * managed ship is megablocks from the subspace shipyard the cut box covers, so asking where the
     * dummy is finds none of them and leaves every rider mounted on a chair whose ship has gone.</p>
     *
     * <p>A dummy with no seat binding is never matched: it is bound to nothing, so nothing the cut
     * removes can be what it is bound to.</p>
     */
    public static boolean boundToCutBlocks(net.minecraft.util.math.BlockPos seatPos,
                                           net.minecraft.util.math.AxisAlignedBB cutBox) {
        if (seatPos == null || cutBox == null) {
            return false;
        }
        return cutBox.contains(new net.minecraft.util.math.Vec3d(
                seatPos.getX() + 0.5D, seatPos.getY() + 0.5D, seatPos.getZ() + 0.5D));
    }
}
