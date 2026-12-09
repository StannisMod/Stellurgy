package dev.stannismod.stellurgy.gravity;

import dev.stannismod.stellurgy.integration.vs.DeckFrameTick;
import dev.stannismod.stellurgy.integration.vs.VSIntegration;
import dev.stannismod.stellurgy.tile.multiblock.TileAreaGravityController;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.Map;

/**
 * The field sum a world's sources make at a point or at a body, each source read in the frame it stands
 * in (system doc gravity-field, MECH-GRV-03/04).
 */
public final class GravityResolution {

    private GravityResolution() {}

    /**
     * The field sum at {@code worldPoint}, in g, on world axes. A source on a craft is read at the point's
     * image in the craft's subspace and its contribution turned back onto world axes.
     *
     * <p>When a source's craft identity or pose is unavailable, this legacy vector view returns only
     * known contributions and reports that degradation once per source and world. Callers that need
     * completeness or coverage use {@link #fieldsAt}; a partial zero does not establish no field.</p>
     */
    public static Vec3d fieldAt(World world, Vec3d worldPoint) {
        return knownContribution(world, fieldsAt(world, worldPoint, worldPoint));
    }

    /** Each craft pose is read once for both points; coverage and force retain their distinct meanings. */
    public static GravityFieldSample fieldsAt(World world, Vec3d feetWorldBlocks, Vec3d forcePointWorldBlocks) {
        return readFields(world, feetWorldBlocks, forcePointWorldBlocks, new java.util.HashMap<>());
    }

    private static GravityFieldSample readFields(World world, Vec3d feetWorldBlocks, Vec3d forcePointWorldBlocks,
            java.util.Map<String, java.util.Optional<BodyFrame>> frames) {
        java.util.Map<GravityHost, Vec3d> contributions = new java.util.LinkedHashMap<>();
        java.util.Map<BlockPos, GravityHost> covering = new java.util.LinkedHashMap<>();
        java.util.Map<BlockPos, java.util.Optional<GravityHost>> unavailable = new java.util.LinkedHashMap<>();
        double x = 0, y = 0, z = 0;
        int sourceCount = 0;
        for (Map.Entry<BlockPos, GravitySource> entry : GravitySources.of(world).entries()) {
            sourceCount++;
            BlockPos emitter = entry.getKey();
            GravitySource source = entry.getValue();
            GravityHost host;
            Vec3d localFeet, localForcePoint, contribution;
            if (!VSIntegration.isBlockInShipyard(emitter)) {
                host = GravityHost.world();
                localFeet = feetWorldBlocks;
                localForcePoint = forcePointWorldBlocks;
                contribution = source.contribution(localForcePoint);
            } else {
                String craft = VSIntegration.registeredShipIdManagingBlock(world, emitter);
                if (craft == null) {
                    unavailable.put(emitter.toImmutable(), java.util.Optional.empty());
                    continue;
                }
                host = GravityHost.craft(java.util.UUID.fromString(craft));
                java.util.Optional<BodyFrame> frame = frames.computeIfAbsent(craft,
                        id -> VSIntegration.shipBodyFrameFor(world, id));
                if (!frame.isPresent()) {
                    unavailable.put(emitter.toImmutable(), java.util.Optional.of(host));
                    continue;
                }
                localFeet = frame.get().hostPointInBodyBlocks(feetWorldBlocks);
                localForcePoint = frame.get().hostPointInBodyBlocks(forcePointWorldBlocks);
                Vec3d inCraft = source.contribution(localForcePoint);
                contribution = frame.get().bodyDirectionInHost(inCraft);
            }
            if (source.coverage(localFeet) > 0) covering.put(emitter.toImmutable(), host);
            Vec3d before = contributions.get(host);
            contributions.put(host, before == null ? contribution : before.add(contribution));
            x += contribution.x;
            y += contribution.y;
            z += contribution.z;
        }
        return new GravityFieldSample(feetWorldBlocks, forcePointWorldBlocks, sourceCount,
                new Vec3d(x, y, z), contributions, covering, unavailable);
    }

    static Vec3d knownContribution(World world, GravityFieldSample sample) {
        for (Map.Entry<BlockPos, java.util.Optional<GravityHost>> missing : sample.unavailableEmitters().entrySet()) {
            if (GravitySources.of(world).firstUnavailableFieldFrameReport(missing.getKey(), missing.getValue())) {
                dev.stannismod.stellurgy.Stellurgy.logger.warn("[SPACE] field frame unavailable at {} for {}:"
                        + " only known contributions are returned; neither a zero total nor loss of the prior host is established",
                        missing.getKey(), missing.getValue());
            }
        }
        return sample.knownFieldWorldG();
    }

    /**
     * Whether a field standing on craft {@code craft} acts at {@code subspacePoint}, a point of that craft's
     * subspace: some source whose emitter the craft manages covers it at all, whatever its magnitude. A
     * source in the world, or on another craft, is not this craft's field however it covers the point.
     */
    public static boolean craftFieldCovers(World world, String craft, Vec3d subspacePoint) {
        for (Map.Entry<BlockPos, GravitySource> entry : GravitySources.of(world).entries()) {
            BlockPos emitter = entry.getKey();
            if (VSIntegration.isBlockInShipyard(emitter)
                    && craft.equals(VSIntegration.registeredShipIdManagingBlock(world, emitter))
                    && entry.getValue().coverage(subspacePoint) > 0) {
                return true;
            }
        }
        return false;
    }

    /** Union of explicit emitters and the requested built-in source, without treating unloaded data as empty. */
    public static java.util.Optional<Boolean> craftFieldCoverage(World world, String craft,
            Vec3d subspacePoint, boolean includeBuiltIn) {
        if (world == null || craft == null || subspacePoint == null) return java.util.Optional.empty();
        if (craftFieldCovers(world, craft, subspacePoint)) return java.util.Optional.of(true);
        java.util.Optional<Boolean> builtIn = java.util.Optional.of(false);
        if (includeBuiltIn) {
            final double builtInFieldRadiusBlocks = 2.0;
            builtIn = VSIntegration.shipBlocksWithinDistance(world, craft, subspacePoint, builtInFieldRadiusBlocks);
            if (builtIn.isPresent() && builtIn.get()) return builtIn;
        }
        // An unseen emitter can cover this point even when all nearby block cells are known empty.
        if (builtIn.isPresent()) {
            java.util.Optional<java.util.List<net.minecraft.tileentity.TileEntity>> tiles =
                    VSIntegration.shipTileEntitiesIfChunksLoaded(world, craft);
            if (tiles.isPresent()) {
                boolean emittersResolved = true;
                for (net.minecraft.tileentity.TileEntity tile : tiles.get()) {
                    if (tile instanceof TileAreaGravityController
                            && !((TileAreaGravityController) tile).hasResolvedFieldState()) {
                        emittersResolved = false;
                        break;
                    }
                }
                if (emittersResolved) return builtIn;
            }
        }
        if (GravitySources.of(world).firstUnavailableCraftReport(craft)) {
            dev.stannismod.stellurgy.Stellurgy.logger.warn("[SPACE] craft field coverage unavailable for {} on {} at {}:"
                    + " ship/chunk/emitter data is incomplete; refusing admission does not establish absence of a field",
                    craft, world.isRemote ? "client" : "server", subspacePoint);
        }
        return java.util.Optional.empty();
    }

    /**
     * The field sum at the middle of {@code body}'s box, in g, on the axes of the frame its update runs in
     * NOW: its deck's while a deck runs it there ({@link DeckFrameTick#inDeckFrame}), the world's
     * otherwise. Applied as a velocity along those same axes, it is the field's whole effect on the body.
     */
    public static Vec3d fieldOnBody(Entity body) {
        if (WorldBodyFrameTick.updating(body)) return WorldBodyFrameTick.cachedFieldBodyG(body);
        World world = body.world;
        if (!DeckFrameTick.inDeckFrame(body)) {
            GravityFieldSample prepared = WorldBodyFrameTick.preparedWorldFields(body);
            if (prepared != null) return knownContribution(world, prepared);
        }
        Vec3d field = knownContribution(world, sampleOnBody(body));
        if (!DeckFrameTick.inDeckFrame(body)) {
            return field;
        }
        // In the deck frame the body's position is a subspace point of the craft that holds it, which maps
        // to the world for as long as that update runs: the deck lets the body go before running it when
        // the craft does not map.
        String craft = DeckFrameTick.heldShipId(body);
        if (field.equals(Vec3d.ZERO)) {
            return Vec3d.ZERO;
        }
        double[] onDeck = VSIntegration.rotateToShipFrameFor(world, craft, field.x, field.y, field.z);
        if (onDeck == null) {
            throw new IllegalStateException("craft " + craft + " maps a point but not a direction: " + body);
        }
        return new Vec3d(onDeck[0], onDeck[1], onDeck[2]);
    }

    /** This actual body's feet and force point, in one field read on world axes. */
    public static GravityFieldSample sampleOnBody(Entity body) {
        Vec3d feet = new Vec3d(body.posX, body.posY, body.posZ);
        Vec3d middle = DeckFrameTick.inDeckFrame(body)
                ? new Vec3d(body.posX, body.posY + body.height / 2.0, body.posZ)
                : WorldBodyFrameTick.forcePointWorldBlocks(body);
        java.util.Map<String, java.util.Optional<BodyFrame>> frames = new java.util.HashMap<>();
        if (DeckFrameTick.inDeckFrame(body)) {
            String craft = DeckFrameTick.heldShipId(body);
            java.util.Optional<BodyFrame> host = VSIntegration.shipBodyFrameFor(body.world, craft);
            frames.put(craft, host);
            if (!host.isPresent()) throw new IllegalStateException("held body has no host pose: " + craft);
            feet = host.get().bodyPointInHostBlocks(feet);
            middle = host.get().bodyPointInHostBlocks(middle);
        }
        return readFields(body.world, feet, middle, frames);
    }
}
