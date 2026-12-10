package dev.stannismod.stellurgy.test.trace;

import java.lang.ref.WeakReference;
import dev.stannismod.stellurgy.gravity.GravityResolution;
import dev.stannismod.stellurgy.integration.vs.DeckHeld;
import dev.stannismod.stellurgy.network.DeckMountPacket;
import dev.stannismod.stellurgy.test.mixin.MountHandoffReading;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.network.play.server.SPacketSetPassengers;

/** Missing real chunk data at an actual mount handoff, then controlled passenger transactions. */
public final class PendingMountSeedWindow implements TraceWindow {
    private final int entityId, chunkX, chunkZ, lastChunkZ;
    private WeakReference<Entity> body;
    private SPacketSetPassengers original;
    private MountHandoffReading point;
    private boolean pendingObserved, cycled;
    private int outcomeCount;
    private String lastOutcome;

    private PendingMountSeedWindow(int entityId, int chunkX, int chunkZ, int lastChunkZ) {
        this.entityId = entityId;
        this.chunkX = chunkX;
        this.chunkZ = chunkZ;
        this.lastChunkZ = lastChunkZ;
    }

    public static int openForControllerCycle(int entityId, int chunkX, int chunkZ, int lastChunkZ) {
        if (lastChunkZ < chunkZ) throw new IllegalArgumentException("chunk range is reversed");
        return SideTrace.client().open(new PendingMountSeedWindow(entityId, chunkX, chunkZ, lastChunkZ));
    }

    public static int close(int handle) {
        return SideTrace.client().close(handle, PendingMountSeedWindow.class).outcomeCount;
    }

    /** BEHAVIOUR: remove actual provider chunks before production consumes the original handoff. */
    public static void handoffInput(Entity candidate, SPacketSetPassengers packet) {
        Object handoff = ((DeckMountPacket) packet).stellurgy$deckMountHandoff();
        if (handoff == null || !candidate.canPassengerSteer()) return;
        MountHandoffReading declared = (MountHandoffReading) handoff;
        for (PendingMountSeedWindow window : SideTrace.client().windows(PendingMountSeedWindow.class)) {
            if (window.original != null || candidate.getEntityId() != window.entityId
                    || !declared.stellurgyTest$body().equals(candidate.getUniqueID())) continue;
            window.body = new WeakReference<Entity>(candidate);
            window.original = packet;
            window.point = declared;
            for (int z = window.chunkZ; z <= window.lastChunkZ; z++) {
                Minecraft.getMinecraft().world.getChunkProvider().unloadChunk(window.chunkX, z);
            }
            TestTrace.instrument(candidate.world, "pending_mount_seed_events");
            TestTrace.record(candidate, "pending_mount_seed_input", "\"e\":" + window.entityId
                    + ",\"intent\":" + declared.stellurgyTest$intent() + ",\"fieldKnown\":" + window.fieldKnown(candidate));
        }
    }

    /** OBSERVATION: actual seed publisher, filtered to the original body and request order. */
    public static void seedOutcome(Entity candidate, String ship, String outcome) {
        for (PendingMountSeedWindow window : SideTrace.client().windows(PendingMountSeedWindow.class)) {
            if (window.body == null || window.body.get() != candidate || !window.point.stellurgyTest$ship().equals(ship)
                    || ((DeckHeld) candidate).stellurgy$latestClientPlacementIntent() != window.point.stellurgyTest$intent()) continue;
            window.lastOutcome = outcome;
            window.outcomeCount++;
            if ("pending-field-data".equals(outcome)) window.pendingObserved = true;
        }
    }

    private boolean fieldKnown(Entity candidate) {
        return GravityResolution.craftFieldCoverage(candidate.world, point.stellurgyTest$ship(),
                new net.minecraft.util.math.Vec3d(point.stellurgyTest$x(), point.stellurgyTest$y(), point.stellurgyTest$z()),
                dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig().shipGravityByDefault).isPresent();
    }

    /** BEHAVIOUR: run once after an actual pending-field-data observation, before another bridge round trip. */
    public static void clientTick() {
        Minecraft client = Minecraft.getMinecraft();
        if (client.world == null || client.player == null || client.getConnection() == null) return;
        for (PendingMountSeedWindow window : SideTrace.client().windows(PendingMountSeedWindow.class)) {
            if (!window.pendingObserved || window.cycled) continue;
            window.cycled = true;
            Entity candidate = window.body.get();
            if (candidate == null || candidate.world != client.world) throw new IllegalStateException("pending handoff body replaced");
            Entity before = candidate.getControllingPassenger();
            boolean fieldKnown = window.fieldKnown(candidate);
            int start = window.outcomeCount;
            PassengerPacketInput.withoutDeckHandoff(window.entityId, new int[]{client.player.getEntityId()}).processPacket(client.getConnection());
            int refreshOutcomes = window.outcomeCount - start;
            PassengerPacketInput.withoutDeckHandoff(window.entityId, new int[0]).processPacket(client.getConnection());
            boolean lost = candidate.getControllingPassenger() == null;
            int lossOutcomes = window.outcomeCount - start;
            String lossOutcome = window.lastOutcome;
            PassengerPacketInput.withoutDeckHandoff(window.entityId, new int[]{client.player.getEntityId()}).processPacket(client.getConnection());
            window.original.processPacket(client.getConnection());
            TestTrace.record(candidate, "pending_mount_seed_cycle", "\"e\":" + window.entityId
                    + ",\"intent\":" + window.point.stellurgyTest$intent() + ",\"pendingObserved\":true"
                    + ",\"fieldKnown\":" + fieldKnown + ",\"refreshOutcomes\":" + refreshOutcomes
                    + ",\"lost\":" + lost + ",\"sameController\":" + (before == candidate.getControllingPassenger())
                    + ",\"localControl\":" + candidate.canPassengerSteer() + ",\"lossOutcomes\":" + lossOutcomes
                    + ",\"lossOutcome\":\"" + TestTrace.json(lossOutcome) + "\",\"finalOutcomes\":" + (window.outcomeCount - start));
        }
    }
}
