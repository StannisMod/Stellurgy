package dev.stannismod.stellurgy.event;

import dev.stannismod.stellurgy.Stellurgy;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.World;
import net.minecraftforge.common.ForgeChunkManager;
import net.minecraftforge.common.ForgeChunkManager.LoadingCallback;
import net.minecraftforge.common.ForgeChunkManager.Ticket;

import java.util.List;

public class WorldEvents implements LoadingCallback {

    private static final String MOD_DATA_COMPARATOR_HOLD = "comparatorHold";

    @Override
    public void ticketsLoaded(List<Ticket> tickets, World world) {
        if (world == null || world.isRemote || tickets == null) {
            return;
        }
        for (Ticket ticket : tickets) {
            if (ticket == null || ticket.getModData() == null) {
                continue;
            }
            NBTTagCompound modData = ticket.getModData();
            if (!modData.getBoolean(MOD_DATA_COMPARATOR_HOLD)) {
                continue;
            }
            // Re-force the persisted chunk box immediately: Forge re-puts reloaded tickets in its live
            // table before this callback, so forceChunk takes effect now and keeps the chunks loaded
            // until the controller's own chunk loads and the tile adopts the ticket.
            int minCx = modData.getInteger("minCx");
            int maxCx = modData.getInteger("maxCx");
            int minCz = modData.getInteger("minCz");
            int maxCz = modData.getInteger("maxCz");
            if (maxCx >= minCx && maxCz >= minCz && maxCx - minCx <= 8 && maxCz - minCz <= 8) {
                for (int cx = minCx; cx <= maxCx; cx++) {
                    for (int cz = minCz; cz <= maxCz; cz++) {
                        ForgeChunkManager.forceChunk(ticket, new ChunkPos(cx, cz));
                    }
                }
            }
            try {
                Stellurgy.serverState().registerRestoredComparatorHold(world.provider.getDimension(),
                        modData.getInteger("x"), modData.getInteger("y"), modData.getInteger("z"), ticket);
            } catch (IllegalStateException noServerStateYet) {
                // ServerState is built as the server starts; if a world reports tickets before that,
                // the chunks above are already forced by Forge, only the grace-cleanup entry is absent.
            }
        }
    }
}
