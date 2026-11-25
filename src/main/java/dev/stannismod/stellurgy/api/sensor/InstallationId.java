package dev.stannismod.stellurgy.api.sensor;

import net.minecraft.util.math.BlockPos;

import java.util.Objects;

/**
 * An observer's address, carrying no reference to its world or to another craft.
 */
public final class InstallationId {
    public final int dimension;
    public final String ship;
    public final BlockPos anchor;

    private InstallationId(int dimension, String ship, BlockPos anchor) {
        this.dimension = dimension;
        this.ship = ship;
        this.anchor = anchor;
    }

    public static InstallationId aboard(int dimension, String ship) {
        return new InstallationId(dimension, Objects.requireNonNull(ship), null);
    }

    public static InstallationId ground(int dimension, BlockPos anchor) {
        return new InstallationId(dimension, null, Objects.requireNonNull(anchor).toImmutable());
    }

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof InstallationId)) {
            return false;
        }
        InstallationId that = (InstallationId) other;
        return dimension == that.dimension && Objects.equals(ship, that.ship)
                && Objects.equals(anchor, that.anchor);
    }

    @Override
    public int hashCode() {
        return Objects.hash(dimension, ship, anchor);
    }
}
