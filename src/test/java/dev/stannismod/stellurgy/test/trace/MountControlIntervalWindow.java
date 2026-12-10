package dev.stannismod.stellurgy.test.trace;

import java.lang.ref.WeakReference;
import dev.stannismod.stellurgy.network.DeckMountHandoff;
import dev.stannismod.stellurgy.test.mixin.MountHandoffReading;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.play.server.SPacketSetPassengers;
import net.minecraft.world.World;

/** Server-owned control input and observation of actual handoff declarations across body updates. */
public final class MountControlIntervalWindow implements TraceWindow {
    private final WeakReference<Entity> body;
    private final WeakReference<World> world;
    private WeakReference<Entity> firstDriver;
    private long firstIntent, latestIntent, afterCycleIntent;
    private int publications, publicationsAfterCycle;
    private boolean cycleAttempted, cycleSampled, refreshAttempted, refreshSampled;
    private boolean lost, remounted, sameDriver, refreshSent;
    private long cycleTickBefore, cycleTickAfter;

    private MountControlIntervalWindow(Entity body) {
        this.body = new WeakReference<Entity>(body);
        this.world = new WeakReference<World>(body.world);
    }

    public static int openServer(int dimension, int entityId) {
        net.minecraft.world.WorldServer world = net.minecraftforge.fml.common.FMLCommonHandler.instance()
                .getMinecraftServerInstance().getWorld(dimension);
        Entity body = world == null ? null : world.getEntityByID(entityId);
        if (body == null) throw new IllegalArgumentException("no body " + entityId + " in dimension " + dimension);
        return SideTrace.of(world).open(new MountControlIntervalWindow(body));
    }

    public static int closeServer(int handle) {
        return SideTrace.here().close(handle, MountControlIntervalWindow.class).publications;
    }

    private boolean matches(Entity candidate) {
        return body.get() == candidate && world.get() == candidate.world;
    }

    /** OBSERVATION: declarations returned to the actual passenger-packet constructor. */
    public static void published(Entity candidate, DeckMountHandoff handoff) {
        if (handoff == null) return;
        long sequence = ((MountHandoffReading) (Object) handoff).stellurgyTest$intent();
        for (MountControlIntervalWindow window : SideTrace.of(candidate.world).windows(MountControlIntervalWindow.class)) {
            if (!window.matches(candidate)) continue;
            if (window.firstIntent == 0) {
                window.firstIntent = sequence;
                window.firstDriver = new WeakReference<Entity>(candidate.getControllingPassenger());
            }
            window.latestIntent = sequence;
            window.publications++;
        }
    }

    /** BEHAVIOUR: a real loss/return in one update, followed by a real unchanged-controller refresh. */
    public static void beforeUpdate(Entity candidate) {
        if (candidate.world == null || candidate.world.isRemote) return;
        for (MountControlIntervalWindow window : SideTrace.of(candidate.world).windows(MountControlIntervalWindow.class)) {
            if (!window.matches(candidate) || window.firstIntent == 0) continue;
            Entity driver = candidate.getControllingPassenger();
            if (!window.cycleAttempted) {
                window.cycleAttempted = true;
                window.cycleTickBefore = candidate.world.getTotalWorldTime();
                if (driver instanceof EntityPlayerMP && driver == window.firstDriver.get()) {
                    driver.dismountRidingEntity();
                    window.lost = candidate.getControllingPassenger() == null;
                    window.remounted = driver.startRiding(candidate, true);
                    window.sameDriver = candidate.getControllingPassenger() == driver;
                }
                window.cycleTickAfter = candidate.world.getTotalWorldTime();
            } else if (window.cycleSampled && !window.refreshAttempted) {
                window.refreshAttempted = true;
                if (driver instanceof EntityPlayerMP && driver == window.firstDriver.get()) {
                    ((EntityPlayerMP) driver).connection.sendPacket(new SPacketSetPassengers(candidate));
                    window.refreshSent = true;
                }
            }
        }
    }

    /** OBSERVATION: the update's handoff decision has finished even if it emitted no new packet. */
    public static void afterUpdate(Entity candidate) {
        if (candidate.world == null || candidate.world.isRemote) return;
        for (MountControlIntervalWindow window : SideTrace.of(candidate.world).windows(MountControlIntervalWindow.class)) {
            if (!window.matches(candidate)) continue;
            TestTrace.instrument(candidate, "server_mount_control_interval_events");
            if (window.cycleAttempted && !window.cycleSampled) {
                window.cycleSampled = true;
                window.afterCycleIntent = window.latestIntent;
                window.publicationsAfterCycle = window.publications;
                TestTrace.record(candidate, "server_mount_control_cycle", "\"e\":" + candidate.getEntityId()
                        + ",\"firstIntent\":" + window.firstIntent + ",\"afterIntent\":" + window.afterCycleIntent
                        + ",\"lost\":" + window.lost + ",\"remounted\":" + window.remounted
                        + ",\"sameDriver\":" + window.sameDriver + ",\"tickBefore\":" + window.cycleTickBefore
                        + ",\"tickAfter\":" + window.cycleTickAfter);
            } else if (window.refreshAttempted && !window.refreshSampled) {
                window.refreshSampled = true;
                TestTrace.record(candidate, "server_mount_control_refresh", "\"e\":" + candidate.getEntityId()
                        + ",\"cycleIntent\":" + window.afterCycleIntent + ",\"refreshIntent\":" + window.latestIntent
                        + ",\"sent\":" + window.refreshSent
                        + ",\"publications\":" + (window.publications - window.publicationsAfterCycle));
            }
        }
    }
}
