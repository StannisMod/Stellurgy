package dev.stannismod.stellurgy.test.client;

import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.entity.Entity;

/**
 * Client-thread instruments for the seat mount/rider tick-delivery mechanics test, called only through
 * {@code ClientBot.invokeStaticInt} on rows registered in {@code ClientInstruments#mechanicsRows()}.
 *
 * <p>{@link #snapshotOnClient} reads the live {@link WorldClient} once on the client thread so one
 * reply carries every field about a mount and its first passenger from the same instant (R16). It
 * writes no field anywhere. {@link #unloadClientChunkOnClient} arranges the post-unload state S by
 * calling vanilla's own client chunk-unload entry point ({@code WorldClient.doPreChunk} with
 * {@code loadChunk = false}, the method the server-to-client chunk-unload packet handler calls), so
 * production's {@code Chunk.onUnload} hand-off and {@code EntityDummy.unloadChunkEntities} run as
 * production code rather than being called by the test.</p>
 */
public final class ClientSeatTickInstrument {

    private ClientSeatTickInstrument() {
    }

    /** One atomic client-thread snapshot of a mount (by entity id) and its first passenger. */
    public static String snapshotOnClient(int mountId) {
        WorldClient world = Minecraft.getMinecraft().world;
        JsonObject out = new JsonObject();
        if (world == null) {
            out.addProperty("worldPresent", false);
            return out.toString();
        }
        out.addProperty("worldPresent", true);
        out.addProperty("worldDim", world.provider.getDimension());

        Entity mount = null;
        int mountCount = 0;
        for (Entity candidate : world.loadedEntityList) {
            if (candidate != null && candidate.getEntityId() == mountId) {
                mountCount++;
                if (mount == null) {
                    mount = candidate;
                }
            }
        }
        Entity rider = mount == null || mount.getPassengers().isEmpty()
                ? null : mount.getPassengers().get(0);
        int riderCount = 0;
        if (rider != null) {
            for (Entity candidate : world.loadedEntityList) {
                if (candidate != null && candidate.getEntityId() == rider.getEntityId()) {
                    riderCount++;
                }
            }
        }

        out.addProperty("mountFound", mount != null);
        out.addProperty("mountEntityId", mount == null ? -1 : mount.getEntityId());
        out.addProperty("mountCountInLoadedList", mountCount);
        out.addProperty("mountInLoadedList", mount != null && world.loadedEntityList.contains(mount));
        out.addProperty("mountTicks", mount == null ? -1L : (long) mount.ticksExisted);
        out.addProperty("mountAddedToChunk", mount != null && mount.addedToChunk);
        int mountCx = mount == null ? 0 : (int) Math.floor(mount.posX / 16.0d);
        int mountCz = mount == null ? 0 : (int) Math.floor(mount.posZ / 16.0d);
        out.addProperty("mountChunkInMapping", mount != null
                && world.getChunkProvider().getLoadedChunk(mountCx, mountCz) != null);

        out.addProperty("riderPresent", rider != null);
        out.addProperty("riderId", rider == null ? -1 : rider.getEntityId());
        out.addProperty("riderCountInLoadedList", riderCount);
        out.addProperty("riderInLoadedList", rider != null && world.loadedEntityList.contains(rider));
        out.addProperty("riderTicks", rider == null ? -1L : (long) rider.ticksExisted);
        out.addProperty("riderAddedToChunk", rider != null && rider.addedToChunk);
        int riderCx = rider == null ? 0 : (int) Math.floor(rider.posX / 16.0d);
        int riderCz = rider == null ? 0 : (int) Math.floor(rider.posZ / 16.0d);
        out.addProperty("riderChunkInMapping", rider != null
                && world.getChunkProvider().getLoadedChunk(riderCx, riderCz) != null);
        out.addProperty("ridingLinked", mount != null && rider != null
                && rider.getRidingEntity() == mount && mount.isPassenger(rider));
        out.addProperty("riderIsMainPlayer", rider != null && rider == Minecraft.getMinecraft().player);
        out.addProperty("playerEntityId",
                Minecraft.getMinecraft().player == null ? -1 : Minecraft.getMinecraft().player.getEntityId());
        return out.toString();
    }

    /** Arranges S: runs vanilla's client chunk-unload entry point on the client thread. */
    public static String unloadClientChunkOnClient(int chunkX, int chunkZ) {
        Minecraft.getMinecraft().world.doPreChunk(chunkX, chunkZ, false);
        return "ok";
    }
}
