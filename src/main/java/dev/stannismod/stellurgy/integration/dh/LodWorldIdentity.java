package dev.stannismod.stellurgy.integration.dh;

import dev.stannismod.stellurgy.world.WorldRuntime;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Base64;
import java.util.UUID;
import java.util.function.Supplier;

/** An immutable identity owned by the actual World; rebinding a slot cannot retarget old work. */
public final class LodWorldIdentity {
    private final String key;
    private final String clientCacheKey;

    private LodWorldIdentity(String key) {
        this.key = java.util.Objects.requireNonNull(key, "logical LOD identity");
        this.clientCacheKey = null;
    }

    private LodWorldIdentity(LodIdentity identity) {
        key = identity.logicalKey;
        clientCacheKey = identity.cacheKey;
    }

    public static String captureClient(World world, Supplier<LodIdentity> resolve) {
        LodWorldIdentity identity = WorldRuntime.of(world, LodWorldIdentity.class,
                () -> new LodWorldIdentity(resolve.get()));
        if (identity.clientCacheKey == null) {
            throw new IllegalStateException("Client world was given a server-only LOD identity");
        }
        return identity.clientCacheKey;
    }

    public static String capture(World world, Supplier<String> resolve) {
        return WorldRuntime.of(world, LodWorldIdentity.class, () -> new LodWorldIdentity(resolve.get())).key;
    }

    public static String existing(World world) {
        LodWorldIdentity identity = WorldRuntime.existing(world, LodWorldIdentity.class);
        if (identity == null) {
            throw new IllegalStateException("World has no captured logical LOD identity: " + world.provider.getDimension());
        }
        return identity.key;
    }

    public static String server(WorldServer world) {
        return capture(world, () -> {
            Path root = world.getSaveHandler().getWorldDirectory().toPath().toAbsolutePath().normalize();
            Path chunks = world.getChunkSaveLocation().toPath().toAbsolutePath().normalize();
            if (!chunks.startsWith(root)) {
                throw new IllegalStateException("LOD chunk store is outside its world save: " + chunks);
            }
            String store = root.relativize(chunks).toString().replace('\\', '/');
            return forStore(LodSaveIdentity.getOrCreate(world), LodSaveIdentity.getOrCreateStore(world), store);
        });
    }

    public static String forStore(UUID save, UUID incarnation, String relativeStore) {
        String address = save.toString() + "/" + incarnation.toString() + "/" + relativeStore;
        try {
            return "stellurgy_" + Base64.getUrlEncoder().withoutPadding().encodeToString(
                    java.security.MessageDigest.getInstance("SHA-256").digest(address.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 is required to name LOD cache stores", unavailable);
        }
    }
}
