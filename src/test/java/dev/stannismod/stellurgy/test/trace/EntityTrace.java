package dev.stannismod.stellurgy.test.trace;

import net.minecraft.entity.Entity;
import net.minecraft.inventory.Container;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.function.Supplier;

/**
 * What an edge recorder remembers about ONE body, held by that body — implemented on {@code Entity} by
 * {@code MixinEntityTraceMemory}.
 *
 * <p>A recorder that writes "this changed" needs the previous value per body. That memory used to
 * live in static weak maps keyed by the entity, one per recorder, for the life of the JVM; the entity
 * is the owner the key was standing in for, and memory kept on it is created with the body and gone
 * with it. One lazily-created slot per entity, one memory object per recorder class in it.</p>
 *
 * <p>Test source set: absent from a released jar.</p>
 */
public interface EntityTrace {

    /** This body's one instance of a recorder's memory, created on first use. */
    <T> T stellurgyTest$memory(Class<T> type, Supplier<T> create);

    /** {@link #stellurgyTest$memory} on {@code entity}. */
    static <T> T memory(Entity entity, Class<T> type, Supplier<T> create) {
        return ((EntityTrace) entity).stellurgyTest$memory(type, create);
    }

    /** The deck-contact recorder's memory: whether the body was on the ground the last tick the deck
     *  frame looked at it — held, or asked about admitting it — so a landing is recorded as an edge. */
    final class DeckGate {
        /** Whether the body was grounded the previous tick the deck frame saw it; null before the first. */
        public Boolean groundedAtLastTravel;
    }

    /** Where the deck frame found a body when its update in the deck's frame began: its WORLD
     *  position, before the update moved it into the shipyard. */
    final class DeckFrameUpdate {
        public double startX, startY, startZ;
        public String poseShipAtStart;
        public double[] bodyLocalAtStart;
        public double[] heldLocalAtStart;
    }

    /** What a server player's update in the deck's frame was handed: the deck point and deck-frame
     *  velocity it started from, and whether he stood on something going in. */
    final class DeckPlayerUpdate {
        public double inX, inY, inZ, inMotionX, inMotionY, inMotionZ;
        /** His WORLD velocity as the update found it, before it was rotated into the deck's frame. */
        public double worldMotionX, worldMotionY, worldMotionZ;
        public boolean groundIn;
        /** His world velocity as a movement packet found it, before the packet's own move. */
        public double claimHeadMotionX, claimHeadMotionY, claimHeadMotionZ;
        /** What the packet declared: the ship it named, its touch count, and its point's height in it. */
        public String claimShip;
        public int claimTicksSinceTouched;
        public double claimInShipY;
        /** One replayed movement step: world velocity at its head, then the deck-frame velocity and
         *  position just before and just after its {@code move}. */
        public double stepHeadMotionX, stepHeadMotionY, stepHeadMotionZ;
        public double stepPreMotionX, stepPreMotionY, stepPreMotionZ, stepPreX, stepPreY, stepPreZ;
        public double stepPostMotionX, stepPostMotionY, stepPostMotionZ, stepPostX, stepPostY, stepPostZ;
        public boolean stepMoved;
    }

    /** The suit-immunity recorder's memory: the last decision recorded, per atmosphere. */
    final class SuitDecisions {
        public final HashMap<String, Boolean> byAtmosphere = new HashMap<>();
    }

    /** The container-interaction recorder's memory: the container last checked and the answer. */
    final class ContainerInteract {
        public WeakReference<Container> container;
        public Boolean allowed;
    }
}
