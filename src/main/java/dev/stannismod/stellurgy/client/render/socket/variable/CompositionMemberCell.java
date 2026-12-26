package dev.stannismod.stellurgy.client.render.socket.variable;

import dev.stannismod.stellurgy.client.render.socket.PartVisualKey;

import java.util.Objects;

/**
 * One credited member block of a live composition, addressed relative to its controller by integer
 * block offsets and identified by real block registry id plus explicit variant. Immutable value:
 * equal members have equal hashes and canonical sorting never depends on walk or hash iteration order.
 */
public final class CompositionMemberCell implements Comparable<CompositionMemberCell> {

    private final int dx;
    private final int dy;
    private final int dz;
    private final String registryId;
    private final String variant;

    public CompositionMemberCell(int dx, int dy, int dz, String registryId, String variant) {
        if (registryId == null || registryId.trim().isEmpty()) {
            throw new IllegalArgumentException("registryId: must be non-blank");
        }
        if (variant == null || variant.trim().isEmpty()) {
            throw new IllegalArgumentException("variant: must be non-blank");
        }
        this.dx = dx;
        this.dy = dy;
        this.dz = dz;
        this.registryId = registryId;
        this.variant = variant;
    }

    public int getDx() {
        return dx;
    }

    public int getDy() {
        return dy;
    }

    public int getDz() {
        return dz;
    }

    public String getRegistryId() {
        return registryId;
    }

    public String getVariant() {
        return variant;
    }

    public PartVisualKey getKey() {
        return new PartVisualKey(registryId, variant);
    }

    /** Position-only identity, ignoring id/variant, for occupancy checks. */
    public boolean samePosition(CompositionMemberCell other) {
        return other != null && dx == other.dx && dy == other.dy && dz == other.dz;
    }

    public String positionKey() {
        return dx + "," + dy + "," + dz;
    }

    @Override
    public int compareTo(CompositionMemberCell o) {
        if (dx != o.dx) {
            return Integer.compare(dx, o.dx);
        }
        if (dy != o.dy) {
            return Integer.compare(dy, o.dy);
        }
        if (dz != o.dz) {
            return Integer.compare(dz, o.dz);
        }
        int id = registryId.compareTo(o.registryId);
        if (id != 0) {
            return id;
        }
        return variant.compareTo(o.variant);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof CompositionMemberCell)) {
            return false;
        }
        CompositionMemberCell other = (CompositionMemberCell) o;
        return dx == other.dx && dy == other.dy && dz == other.dz
                && registryId.equals(other.registryId) && variant.equals(other.variant);
    }

    @Override
    public int hashCode() {
        return Objects.hash(dx, dy, dz, registryId, variant);
    }

    @Override
    public String toString() {
        return "(" + dx + "," + dy + "," + dz + ":" + registryId + "/" + variant + ")";
    }
}
