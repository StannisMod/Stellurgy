package dev.stannismod.stellurgy.command.test;

import dev.stannismod.stellurgy.integration.vs.FlightComputerMassSource;
import dev.stannismod.stellurgy.ship.mass.ShipMassFrame;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityArmorStand;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.gen.ChunkProviderServer;

import java.util.ArrayList;
import java.util.UUID;

/** A disk-backed chunk-load stimulus inside a full mass read; no entity-list edits stand in for a load. */
final class MassReloadProbe {
    private MassReloadProbe() {
    }

    static String sample(WorldServer world, UUID ship, int cx, int cz, double y, boolean drop) throws Exception {
        ChunkProviderServer provider = world.getChunkProvider();
        net.minecraft.util.math.ChunkPos chunkPos = new net.minecraft.util.math.ChunkPos(cx, cz);
        if (world.getPersistentChunks().containsKey(chunkPos)) {
            return "{\"error\":\"the reload chunk is held by a ticket\"}";
        }
        world.getChunkFromChunkCoords(cx - 1, cz);
        Chunk target = world.getChunkFromChunkCoords(cx, cz);
        EntityArmorStand marker = new EntityArmorStand(world, cx * 16 + 8.0D, y, cz * 16 + 8.0D);
        EntityArmorStand visitor = new EntityArmorStand(world, cx * 16 - 0.05D, y, cz * 16 + 8.0D);
        UUID markerId = marker.getUniqueID();
        UUID visitorId = visitor.getUniqueID();
        try {
            if (!world.spawnEntity(marker)) {
                return "{\"error\":\"marker spawn was refused\"}";
            }
            if (drop) {
                world.saveAllChunks(true, null);
                provider.queueUnload(target);
                long key = net.minecraft.util.math.ChunkPos.asLong(cx, cz);
                for (int drain = 0; drain < 8 && provider.id2ChunkMap.containsKey(key); drain++) {
                    provider.tick();
                }
                if (provider.id2ChunkMap.containsKey(key)) {
                    return "{\"error\":\"the chunk did not unload\"}";
                }
                // The normal unload sweep must remove the old marker before the new copy can load.
                world.updateEntities();
                if (provider.id2ChunkMap.containsKey(key) || world.getEntityFromUuid(markerId) != null) {
                    return "{\"error\":\"the unloaded marker has not left the world\"}";
                }
            }
            world.getChunkFromChunkCoords(cx - 1, cz);
            if (!world.spawnEntity(visitor)) {
                return "{\"error\":\"border visitor spawn was refused\"}";
            }
            int before = world.loadedEntityList.size();
            boolean loadedBefore = provider.id2ChunkMap.containsKey(net.minecraft.util.math.ChunkPos.asLong(cx, cz));
            ShipMassFrame frame = null;
            String thrown = null;
            java.lang.reflect.Method watch = world.getClass().getMethod("stellurgyTest$watchMassLoads", boolean.class);
            watch.invoke(world, true);
            try {
                frame = new FlightComputerMassSource(world).massFrameOfPhysicsShip(ship);
            } catch (RuntimeException failure) {
                thrown = failure.getClass().getSimpleName();
            } finally {
                watch.invoke(world, false);
            }
            int after = world.loadedEntityList.size();
            Entity currentMarker = world.getEntityFromUuid(markerId);
            return "{\"ok\":true,\"completed\":" + (thrown == null)
                    + ",\"hasFrame\":" + (frame != null)
                    + ",\"massKg\":" + (frame == null ? "null" : frame.getTotalMass())
                    + ",\"thrown\":" + (thrown == null ? "null" : "\"" + thrown + "\"")
                    + ",\"loadedBefore\":" + loadedBefore
                    + ",\"loadedAfter\":" + provider.id2ChunkMap.containsKey(net.minecraft.util.math.ChunkPos.asLong(cx, cz))
                    + ",\"before\":" + before + ",\"after\":" + after
                    + ",\"markerReloaded\":" + (currentMarker != null && currentMarker != marker)
                    + ",\"marker\":\"" + markerId + "\"}";
        } finally {
            for (Entity body : new ArrayList<>(world.loadedEntityList)) {
                if (markerId.equals(body.getUniqueID()) || visitorId.equals(body.getUniqueID())) {
                    world.removeEntityDangerously(body);
                }
            }
        }
    }
}
