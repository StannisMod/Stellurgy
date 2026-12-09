package dev.stannismod.stellurgy.gravity;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** A field host key within one world's sample; it carries neither a body nor cross-world authority. */
public final class GravityHost {
    public enum Kind { WORLD, CRAFT }

    private final Kind kind;
    private final UUID craftId;

    private GravityHost(Kind kind, UUID craftId) {
        this.kind = kind;
        this.craftId = craftId;
    }

    public static GravityHost world() {
        return new GravityHost(Kind.WORLD, null);
    }

    public static GravityHost craft(UUID craftId) {
        return new GravityHost(Kind.CRAFT, Objects.requireNonNull(craftId, "craftId"));
    }

    public Kind kind() {
        return kind;
    }

    public Optional<UUID> craftId() {
        return Optional.ofNullable(craftId);
    }

    @Override
    public boolean equals(Object value) {
        if (!(value instanceof GravityHost)) return false;
        GravityHost other = (GravityHost) value;
        return kind == other.kind && Objects.equals(craftId, other.craftId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(kind, craftId);
    }

    @Override
    public String toString() {
        return kind == Kind.WORLD ? "WORLD" : "CRAFT:" + craftId;
    }
}
