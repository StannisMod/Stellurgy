package dev.stannismod.stellurgy.integration.dh;

/** Logical ownership and the native cache namespace are transferred as one immutable fact. */
public final class LodIdentity {
    public final String logicalKey;
    public final String cacheKey;
    public final boolean dhServer;

    private LodIdentity(String logicalKey, String cacheKey, boolean dhServer) {
        this.logicalKey = java.util.Objects.requireNonNull(logicalKey);
        this.cacheKey = java.util.Objects.requireNonNull(cacheKey);
        this.dhServer = dhServer;
    }

    public static LodIdentity withoutDhServer(String logicalKey) {
        return new LodIdentity(logicalKey, logicalKey, false);
    }

    public static LodIdentity withDhServer(String logicalKey, String nativeCacheKey) {
        return new LodIdentity(logicalKey, nativeCacheKey, true);
    }
}
