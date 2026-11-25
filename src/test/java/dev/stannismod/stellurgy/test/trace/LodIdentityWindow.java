package dev.stannismod.stellurgy.test.trace;

import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.integration.dh.LodWorldIdentity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.util.math.BlockPos;

/** Reads actual worlds, existing DH wrappers and their database files; never creates a DH level. */
public final class LodIdentityWindow implements TraceWindow {
    private final WorldClient oldWorld;
    private final Object oldWrapper;
    private final boolean dhPresent;
    private final String oldDatabase;
    private final BlockPos marker;

    private LodIdentityWindow(int x, int y, int z) throws Exception {
        marker = new BlockPos(x, y, z);
        oldWorld = Minecraft.getMinecraft().world;
        dhPresent = net.minecraftforge.fml.common.Loader.isModLoaded("distanthorizons");
        oldWrapper = dhPresent ? Dh.wrapper(oldWorld) : null;
        oldDatabase = oldWrapper == null ? "" : Dh.database(oldWrapper);
    }

    public static int open(int x, int y, int z) throws Exception {
        return SideTrace.client().open(new LodIdentityWindow(x, y, z));
    }

    public static String peek(int handle) throws Exception {
        LodIdentityWindow window = SideTrace.client().window(handle, LodIdentityWindow.class);
        WorldClient world = Minecraft.getMinecraft().world;
        Object wrapper = window.dhPresent ? Dh.wrapper(world) : null;
        String database = wrapper == null ? "" : Dh.database(wrapper);
        JsonObject record = new JsonObject();
        record.addProperty("dim", world.provider.getDimension());
        record.addProperty("spectator", Minecraft.getMinecraft().player.isSpectator());
        record.addProperty("key", LodWorldIdentity.existing(world));
        record.addProperty("oldKey", LodWorldIdentity.existing(window.oldWorld));
        record.addProperty("dhPresent", window.dhPresent);
        record.addProperty("dhReady", wrapper != null && !database.isEmpty());
        record.addProperty("dhKey", wrapper == null ? "" : Dh.key(wrapper));
        record.addProperty("oldDhKey", window.oldWrapper == null ? "" : Dh.key(window.oldWrapper));
        record.addProperty("database", database);
        record.addProperty("oldDatabase", window.oldDatabase);
        record.addProperty("loaded", world.getChunkProvider().getLoadedChunk(window.marker.getX() >> 4,
                window.marker.getZ() >> 4) != null);
        record.addProperty("block", world.getBlockState(window.marker).getBlock().getRegistryName().toString());
        return record.toString();
    }

    public static int close(int handle) {
        SideTrace.client().close(handle, LodIdentityWindow.class);
        return handle;
    }

    /** Isolated linkage: no DH type appears in the outer window's fields or method signatures. */
    private static final class Dh {
        private static Object wrapper(WorldClient world) {
            for (com.seibel.distanthorizons.api.interfaces.world.IDhApiLevelWrapper wrapper
                    : com.seibel.distanthorizons.api.DhApi.Delayed.worldProxy.getAllLoadedLevelWrappers()) {
                if (wrapper.getWrappedMcObject() == world
                        || wrapper.getDhIdentifier().equals(LodWorldIdentity.existing(world))) {
                    return wrapper;
                }
            }
            return null;
        }

        private static String key(Object wrapper) {
            return ((com.seibel.distanthorizons.api.interfaces.world.IDhApiLevelWrapper) wrapper).getDhIdentifier();
        }

        private static String database(Object wrapper) {
            Object folder = ((com.seibel.distanthorizons.api.interfaces.world.IDhApiLevelWrapper) wrapper).getDhSaveFolder();
            return folder == null ? "" : folder.toString() + "/DistantHorizons.sqlite";
        }
    }
}
