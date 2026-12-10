package dev.stannismod.stellurgy.command.test;

import dev.stannismod.stellurgy.entity.EntityLaserNode;
import dev.stannismod.stellurgy.tile.multiblock.orbitallaserdrill.TileOrbitalLaserDrill;
import net.minecraftforge.common.ForgeChunkManager;

import java.lang.reflect.Field;
import java.util.LinkedHashMap;
import java.util.Map;

/** A captured resource identity, retained while its owning callback executes. */
public final class DrillResourceSnapshot {
    private final String strategy;
    private final ForgeChunkManager.Ticket ticket;
    private final EntityLaserNode laser;
    private final boolean allocatedBefore;
    private final boolean forcedBefore;
    private final String error;

    private DrillResourceSnapshot(String strategy, ForgeChunkManager.Ticket ticket, EntityLaserNode laser,
                                  boolean allocatedBefore, boolean forcedBefore, String error) {
        this.strategy = strategy;
        this.ticket = ticket;
        this.laser = laser;
        this.allocatedBefore = allocatedBefore;
        this.forcedBefore = forcedBefore;
        this.error = error;
    }

    public static DrillResourceSnapshot capture(TileOrbitalLaserDrill tile) {
        String strategyName = "unresolved";
        try {
            Field selected = TileOrbitalLaserDrill.class.getDeclaredField("drill");
            selected.setAccessible(true);
            Object strategy = selected.get(tile);
            if (strategy == null) throw new IllegalStateException("the controller has no selected strategy");
            strategyName = strategy.getClass().getName();
            Field resource = strategy.getClass().getDeclaredField("ticketLaser");
            Field node = strategy.getClass().getDeclaredField("laser");
            resource.setAccessible(true);
            node.setAccessible(true);
            ForgeChunkManager.Ticket ticket = (ForgeChunkManager.Ticket) resource.get(strategy);
            EntityLaserNode laser = (EntityLaserNode) node.get(strategy);
            return new DrillResourceSnapshot(strategyName, ticket, laser, allocated(ticket), forced(ticket), null);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return new DrillResourceSnapshot(strategyName, null, null, false, false, failure.toString());
        }
    }

    private static boolean allocated(ForgeChunkManager.Ticket ticket) throws ReflectiveOperationException {
        if (ticket == null) return false;
        Field field = ForgeChunkManager.class.getDeclaredField("tickets");
        field.setAccessible(true);
        Map<?, ?> worlds = (Map<?, ?>) field.get(null);
        Object entries = worlds.get(ticket.world);
        return entries != null && ((com.google.common.collect.Multimap<?, ?>) entries).containsValue(ticket);
    }

    private static boolean forced(ForgeChunkManager.Ticket ticket) {
        return ticket != null && ForgeChunkManager.getPersistentChunksFor(ticket.world).containsValue(ticket);
    }

    public Map<String, Object> fields() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("strategy", strategy);
        result.put("ticketReadable", error == null);
        if (error != null) {
            result.put("ticketError", error);
            return result;
        }
        try {
            result.put("ticketPresent", ticket != null);
            result.put("allocatedBefore", allocatedBefore);
            result.put("forcedBefore", forcedBefore);
            result.put("allocatedNow", allocated(ticket));
            result.put("forcedNow", forced(ticket));
            result.put("laserPresent", laser != null);
            if (laser != null) {
                result.put("laserUuid", laser.getUniqueID().toString());
                result.put("laserDeadNow", laser.isDead);
            }
        } catch (ReflectiveOperationException | RuntimeException failure) {
            result.clear();
            result.put("strategy", strategy);
            result.put("ticketReadable", false);
            result.put("ticketError", failure.toString());
        }
        return result;
    }
}
