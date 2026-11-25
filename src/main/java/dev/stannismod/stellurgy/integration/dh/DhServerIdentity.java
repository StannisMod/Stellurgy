package dev.stannismod.stellurgy.integration.dh;

import net.minecraft.world.WorldServer;
import net.minecraftforge.fml.common.Loader;

public final class DhServerIdentity {
    private DhServerIdentity() { }

    public static LodIdentity snapshot(WorldServer world, String logicalKey) {
        return Loader.isModLoaded("distanthorizons") ? Present.snapshot(world, logicalKey)
                : LodIdentity.withoutDhServer(logicalKey);
    }

    private static final class Present {
        private static LodIdentity snapshot(WorldServer world, String logicalKey) {
            return LodIdentity.withDhServer(logicalKey,
                    com.seibel.distanthorizons.common.wrappers.world.ServerLevelWrapper.getWrapper(world)
                            .getKeyedLevelDimensionName());
        }
    }
}
