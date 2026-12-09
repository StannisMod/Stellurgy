package dev.stannismod.stellurgy.gravity;

import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** One loaded-registry read: coverage at the feet and field contributions at the force point. */
public final class GravityFieldSample {
    private final Vec3d feetWorldBlocks;
    private final Vec3d forcePointWorldBlocks;
    private final int sourceCount;
    private final Vec3d knownFieldWorldG;
    private final Map<GravityHost, Vec3d> contributionsWorldG;
    private final Map<BlockPos, GravityHost> coveringEmitters;
    private final Map<BlockPos, Optional<GravityHost>> unavailableEmitters;

    GravityFieldSample(Vec3d feetWorldBlocks, Vec3d forcePointWorldBlocks, int sourceCount,
            Vec3d knownFieldWorldG, Map<GravityHost, Vec3d> contributionsWorldG,
            Map<BlockPos, GravityHost> coveringEmitters, Map<BlockPos, Optional<GravityHost>> unavailableEmitters) {
        this.feetWorldBlocks = feetWorldBlocks;
        this.forcePointWorldBlocks = forcePointWorldBlocks;
        this.sourceCount = sourceCount;
        this.knownFieldWorldG = knownFieldWorldG;
        this.contributionsWorldG = Collections.unmodifiableMap(new LinkedHashMap<>(contributionsWorldG));
        this.coveringEmitters = Collections.unmodifiableMap(new LinkedHashMap<>(coveringEmitters));
        this.unavailableEmitters = Collections.unmodifiableMap(new LinkedHashMap<>(unavailableEmitters));
    }

    public Vec3d feetWorldBlocks() {
        return feetWorldBlocks;
    }

    public Vec3d forcePointWorldBlocks() {
        return forcePointWorldBlocks;
    }

    public int sourceCount() {
        return sourceCount;
    }

    /** No environmental gravity, acceleration of a host, or implicit built-in source is included. */
    public Vec3d knownFieldWorldG() {
        return knownFieldWorldG;
    }

    public Map<GravityHost, Vec3d> contributionsWorldG() {
        return contributionsWorldG;
    }

    /** Positive coverage only; missing entries do not establish absence in unloaded world data. */
    public Map<BlockPos, GravityHost> coveringEmitters() {
        return coveringEmitters;
    }

    /** An empty host means an unresolved craft identity, never a world source. */
    public Map<BlockPos, Optional<GravityHost>> unavailableEmitters() {
        return unavailableEmitters;
    }

    /** Completeness of this loaded registry read, not a claim that every world chunk is loaded. */
    public boolean complete() {
        return unavailableEmitters.isEmpty();
    }
}
