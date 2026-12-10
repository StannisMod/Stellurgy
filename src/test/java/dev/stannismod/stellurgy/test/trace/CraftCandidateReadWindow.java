package dev.stannismod.stellurgy.test.trace;

import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.integration.vs.VSIntegration;
import net.minecraft.client.Minecraft;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.world.World;
import org.valkyrienskies.mod.common.ships.ship_world.PhysicsObject;
import org.valkyrienskies.mod.common.util.ValkyrienUtils;

import java.util.Map;
import java.util.Optional;

/** A real client backend read with explicitly armed, synchronous provider failures. */
public final class CraftCandidateReadWindow implements TraceWindow {
    private World world = Minecraft.getMinecraft().world;
    private World previousWorld;
    private boolean reading;
    private boolean failurePending;
    private boolean iterationFailurePending;
    private Boolean backendEmpty;
    private int injected;
    private int warnings;
    private int reads;
    private int boundsBeforeFailure;

    public static int open() {
        return SideTrace.client().open(new CraftCandidateReadWindow());
    }

    public static int close(int handle) {
        SideTrace.client().close(handle, CraftCandidateReadWindow.class);
        return 0;
    }

    public static int failNext(int handle) {
        SideTrace.client().window(handle, CraftCandidateReadWindow.class).failurePending = true;
        return 0;
    }

    public static int failDuringIteration(int handle) {
        SideTrace.client().window(handle, CraftCandidateReadWindow.class).iterationFailurePending = true;
        return 0;
    }

    public static int followReplacementWorld(int handle) {
        CraftCandidateReadWindow window = SideTrace.client().window(handle, CraftCandidateReadWindow.class);
        window.previousWorld = window.world;
        window.world = Minecraft.getMinecraft().world;
        window.injected = 0;
        window.warnings = 0;
        window.reads = 0;
        return 0;
    }

    /** The deliberate wrong world for a source inversion of the warning registry's ownership. */
    public static World worldForScopeCounterfactual() {
        for (CraftCandidateReadWindow window : SideTrace.client().windows(CraftCandidateReadWindow.class)) {
            if (window.reading) return window.previousWorld == null ? window.world : window.previousWorld;
        }
        throw new IllegalStateException("the scope inversion requires an explicit candidate read");
    }

    public static int read(int handle) {
        CraftCandidateReadWindow window = SideTrace.client().window(handle, CraftCandidateReadWindow.class);
        window.backendEmpty = null;
        window.boundsBeforeFailure = 0;
        window.reading = true;
        Optional<Map<String, AxisAlignedBB>> snapshot;
        try {
            snapshot = VSIntegration.loadedShipWorldBoundsIfAvailable(window.world);
        } finally {
            window.reading = false;
        }
        JsonObject result = new JsonObject();
        result.addProperty("dim", window.world.provider.getDimension());
        if (window.previousWorld != null) result.addProperty("sameWorldAsPrevious", window.world == window.previousWorld);
        result.addProperty("available", snapshot.isPresent());
        if (snapshot.isPresent()) result.addProperty("empty", snapshot.get().isEmpty());
        if (window.backendEmpty != null) result.addProperty("backendEmpty", window.backendEmpty);
        result.addProperty("injected", window.injected);
        result.addProperty("warnings", window.warnings);
        result.addProperty("reads", ++window.reads);
        result.addProperty("boundsBeforeFailure", window.boundsBeforeFailure);
        String json = result.toString();
        TestTrace.recordHere("craft_candidate_read", json.substring(1, json.length() - 1));
        return window.reads;
    }

    /** Keeps unrelated gameplay reads unmodified, even while the next explicit read is armed. */
    public static Iterable<PhysicsObject> backend(World world) {
        for (CraftCandidateReadWindow window : SideTrace.client().windows(CraftCandidateReadWindow.class)) {
            if (window.world == world && window.reading && window.failurePending) {
                window.failurePending = false;
                window.injected++;
                throw new IllegalStateException("injected client craft candidate read failure");
            }
        }
        Iterable<PhysicsObject> actual = ValkyrienUtils.getPhysosLoadedInWorld(world);
        for (CraftCandidateReadWindow window : SideTrace.client().windows(CraftCandidateReadWindow.class)) {
            if (window.world == world && window.reading) {
                window.backendEmpty = !actual.iterator().hasNext();
                if (window.iterationFailurePending) {
                    window.iterationFailurePending = false;
                    return () -> new java.util.Iterator<PhysicsObject>() {
                        private final java.util.Iterator<PhysicsObject> source = actual.iterator();
                        private boolean passedBound;
                        public boolean hasNext() {
                            if (passedBound) {
                                window.injected++;
                                throw new IllegalStateException("injected failure after a real craft bound");
                            }
                            return source.hasNext();
                        }
                        public PhysicsObject next() {
                            PhysicsObject next = source.next();
                            if (next.getShipBB() != null) {
                                window.boundsBeforeFailure++;
                                passedBound = true;
                            }
                            return next;
                        }
                    };
                }
            }
        }
        return actual;
    }

    /** Observes the actual warning invocation after the production once-per-cause filter. */
    public static void warned(World world, String operation) {
        for (CraftCandidateReadWindow window : SideTrace.client().windows(CraftCandidateReadWindow.class)) {
            if (window.world == world && window.reading && "loadedShipWorldBounds".equals(operation)) window.warnings++;
        }
    }
}
