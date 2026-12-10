package dev.stannismod.stellurgy.test.trace;

import dev.stannismod.stellurgy.entity.EntityDummy;
import net.minecraft.entity.Entity;

/**
 * A scenario-owned foreign engine input at a live dismount-window step.
 * The instrument never calls the window's terminal decision.
 * This staging avoids racing an external command against the short delivery window.
 */
public final class DismountWindowInput implements TraceWindow {
    /** Immutable action values, created by class initialisation for the class lifetime. */
    private enum Action { REMOVE, REMOUNT, OCCUPY, ELYTRA }

    private final int dimension;
    private final int dummyId;
    private final Action action;
    private boolean fired;
    private int occupantId = -1;

    private DismountWindowInput(int dimension, int dummyId, Action action) {
        this.dimension = dimension;
        this.dummyId = dummyId;
        this.action = action;
    }

    public static int openRemoval(int dimension, int dummyId) {
        return SideTrace.here().open(new DismountWindowInput(dimension, dummyId, Action.REMOVE));
    }

    public static int openRemount(int dimension, int dummyId) {
        return SideTrace.here().open(new DismountWindowInput(dimension, dummyId, Action.REMOUNT));
    }

    public static int openOtherOccupant(int dimension, int dummyId) {
        return SideTrace.here().open(new DismountWindowInput(dimension, dummyId, Action.OCCUPY));
    }

    public static int openElytraFlight(int dimension, int dummyId) {
        return SideTrace.here().open(new DismountWindowInput(dimension, dummyId, Action.ELYTRA));
    }

    public static int occupantId(int handle) {
        return SideTrace.here().window(handle, DismountWindowInput.class).occupantId;
    }

    public static boolean close(int handle) {
        return SideTrace.here().close(handle, DismountWindowInput.class).fired;
    }

    /** The engine flag must be present when the window reads it, before another living update clears it. */
    public static void beforeWindowStep(EntityDummy dummy, Entity pilot, long intent) {
        for (DismountWindowInput input : SideTrace.of(dummy.world).windows(DismountWindowInput.class)) {
            if (!input.fired && input.action == Action.ELYTRA && dummy.dimension == input.dimension
                    && dummy.getEntityId() == input.dummyId
                    && pilot instanceof net.minecraft.entity.player.EntityPlayerMP) {
                input.fired = true;
                net.minecraft.entity.player.EntityPlayerMP player = (net.minecraft.entity.player.EntityPlayerMP) pilot;
                player.setElytraFlying();
                TestTrace.record(pilot, "dismount_elytra_input", "\"dummy\":" + dummy.getEntityId()
                        + ",\"intent\":" + intent + ",\"flying\":" + player.isElytraFlying());
            }
        }
    }

    public static void afterWindowStep(EntityDummy dummy, Entity pilot, long intent) {
        TestTrace.instrument(dummy, "dismount_window_input_events");
        for (DismountWindowInput input : SideTrace.of(dummy.world).windows(DismountWindowInput.class)) {
            if (!input.fired && input.action != Action.ELYTRA
                    && dummy.dimension == input.dimension && dummy.getEntityId() == input.dummyId) {
                input.fired = true;
                if (input.action == Action.REMOUNT) {
                    pilot.startRiding(dummy, true);
                    TestTrace.record(pilot, "dismount_remount_input",
                            "\"dummy\":" + dummy.getEntityId() + ",\"intent\":" + intent
                                    + ",\"mounted\":" + (pilot.getRidingEntity() == dummy));
                } else if (input.action == Action.REMOVE) {
                    dummy.world.removeEntity(dummy);
                    TestTrace.record(pilot, "dismount_removal_input",
                        "\"dummy\":" + dummy.getEntityId() + ",\"intent\":" + intent
                                + ",\"dead\":" + dummy.isDead);
                } else if (input.action == Action.OCCUPY) {
                    net.minecraft.entity.item.EntityArmorStand occupant =
                            new net.minecraft.entity.item.EntityArmorStand(dummy.world);
                    occupant.setPosition(dummy.posX, dummy.posY, dummy.posZ);
                    boolean spawned = dummy.world.spawnEntity(occupant);
                    if (spawned) {
                        input.occupantId = occupant.getEntityId();
                        occupant.startRiding(dummy, true);
                    }
                    TestTrace.record(pilot, "dismount_occupant_input",
                            "\"dummy\":" + dummy.getEntityId() + ",\"intent\":" + intent
                                    + ",\"occupant\":" + occupant.getEntityId()
                                    + ",\"occupantUuid\":\"" + occupant.getUniqueID() + "\""
                                    + ",\"spawned\":" + spawned
                                    + ",\"mounted\":" + (occupant.getRidingEntity() == dummy));
                }
            }
        }
    }
}
