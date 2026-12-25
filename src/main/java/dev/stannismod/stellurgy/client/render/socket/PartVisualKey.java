package dev.stannismod.stellurgy.client.render.socket;

import java.util.Objects;

/**
 * Visual identity of an occupant: real registry id plus explicit block-state variant string, never a
 * time multiplier, power, progress or inferred tier ordinal. Null fields are permitted so a failed
 * resolution outcome can carry the offending key verbatim.
 */
public final class PartVisualKey {

    private final String registryId;
    private final String variant;

    public PartVisualKey(String registryId, String variant) {
        this.registryId = registryId;
        this.variant = variant;
    }

    public String getRegistryId() {
        return registryId;
    }

    public String getVariant() {
        return variant;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof PartVisualKey)) {
            return false;
        }
        PartVisualKey other = (PartVisualKey) o;
        return Objects.equals(registryId, other.registryId) && Objects.equals(variant, other.variant);
    }

    @Override
    public int hashCode() {
        return Objects.hash(registryId, variant);
    }

    @Override
    public String toString() {
        return "PartVisualKey{" + registryId + "|" + variant + "}";
    }
}
