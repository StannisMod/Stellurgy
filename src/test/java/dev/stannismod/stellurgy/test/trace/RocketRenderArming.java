package dev.stannismod.stellurgy.test.trace;

import dev.stannismod.stellurgy.api.FreeFlightPhysics;
import dev.stannismod.stellurgy.api.IInfrastructure;
import dev.stannismod.stellurgy.api.RocketFlightMode;
import dev.stannismod.stellurgy.entity.EntityRocket;
import dev.stannismod.stellurgy.test.mixin.MixinRocketRenderAccess;
import dev.stannismod.stellurgy.tile.infrastructure.TileFuelingStation;
import dev.stannismod.stellurgy.util.StorageChunk;
import net.minecraft.util.math.BlockPos;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.List;

/** A real entity's next draw receives one explicit snapshot, then gets its original state back. */
public final class RocketRenderArming implements TraceWindow {
    private final int entityId, storageState, flight, previousPitch, currentPitch, partialPercent;
    private int handle, lists, invalidLists, tethers;
    private boolean pending = true;
    private StorageChunk storage;
    private boolean finalized, oldFlight;
    private RocketFlightMode oldMode;
    private FreeFlightPhysics.Quat previous, current;
    private List<IInfrastructure> infrastructure;
    private final FloatBuffer before = BufferUtils.createFloatBuffer(16);
    private final FloatBuffer drawn = BufferUtils.createFloatBuffer(16);
    private double noseX = Double.NaN, noseY = Double.NaN, noseZ = Double.NaN;
    private double rightX = Double.NaN, rightY = Double.NaN, rightZ = Double.NaN;
    private double downX = Double.NaN, downY = Double.NaN, downZ = Double.NaN;

    private RocketRenderArming(int entityId, int storageState, int flight, int previousPitch, int currentPitch, int partialPercent) {
        this.entityId = entityId; this.storageState = storageState; this.flight = flight;
        this.previousPitch = previousPitch; this.currentPitch = currentPitch; this.partialPercent = partialPercent;
    }
    public static int open(int entityId, int storageState, int flight, int previousPitch, int currentPitch, int partialPercent) {
        RocketRenderArming request = new RocketRenderArming(entityId, storageState, flight, previousPitch, currentPitch, partialPercent);
        request.handle = SideTrace.client().open(request);
        return request.handle;
    }
    public static int close(int handle) {
        return SideTrace.client().close(handle, RocketRenderArming.class).pending ? 0 : 1;
    }
    public static RocketRenderArming take(EntityRocket rocket) {
        for (RocketRenderArming request : SideTrace.client().windows(RocketRenderArming.class)) {
            if (!request.pending || rocket.getEntityId() != request.entityId) continue;
            if (rocket.storage == null || !rocket.storage.finalized) continue;
            request.pending = false;
            request.storage = rocket.storage;
            request.finalized = request.storage.finalized;
            request.oldFlight = rocket.isInFlight(); request.oldMode = rocket.getFlightMode();
            request.previous = rocket.getPrevFfQuat(); request.current = rocket.getFfQuat();
            request.infrastructure = new ArrayList<>(rocket.getConnectedInfrastructure());
            TileFuelingStation tether = new TileFuelingStation();
            tether.setWorld(rocket.world);
            tether.setPos(new BlockPos(rocket.posX + 4, rocket.posY, rocket.posZ));
            rocket.getConnectedInfrastructure().clear();
            rocket.getConnectedInfrastructure().add(tether);
            rocket.setFlightMode(RocketFlightMode.FREE_FLIGHT);
            rocket.setInFlight(request.flight != 0);
            MixinRocketRenderAccess access = (MixinRocketRenderAccess) rocket;
            access.stellurgyTest$setPrevious(FreeFlightPhysics.Quat.fromAxisAngle(1, 0, 0, request.previousPitch));
            access.stellurgyTest$setCurrent(FreeFlightPhysics.Quat.fromAxisAngle(1, 0, 0, request.currentPitch));
            GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, request.before);
            if (request.storageState == 0) rocket.storage = null;
            if (request.storageState == 1) rocket.storage.finalized = false;
            return request;
        }
        return null;
    }
    public float partialTicks() { return partialPercent / 100F; }
    public void tether(int mode) { if (mode == GL11.GL_LINE_LOOP) tethers++; }
    public void model(int list) {
        if (list <= 0 || list != storage.world.displayListIndex) { invalidLists++; return; }
        lists++;
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, drawn);
        // Cancel the camera rotation by projecting the drawn axes onto the entry basis.
        // The upright model's +Y is the nose; +X is right and +Z is body-down.
        noseX = before.get(0) * drawn.get(4) + before.get(1) * drawn.get(5) + before.get(2) * drawn.get(6);
        noseY = before.get(4) * drawn.get(4) + before.get(5) * drawn.get(5) + before.get(6) * drawn.get(6);
        noseZ = before.get(8) * drawn.get(4) + before.get(9) * drawn.get(5) + before.get(10) * drawn.get(6);
        rightX = before.get(0) * drawn.get(0) + before.get(1) * drawn.get(1) + before.get(2) * drawn.get(2);
        rightY = before.get(4) * drawn.get(0) + before.get(5) * drawn.get(1) + before.get(6) * drawn.get(2);
        rightZ = before.get(8) * drawn.get(0) + before.get(9) * drawn.get(1) + before.get(10) * drawn.get(2);
        downX = before.get(0) * drawn.get(8) + before.get(1) * drawn.get(9) + before.get(2) * drawn.get(10);
        downY = before.get(4) * drawn.get(8) + before.get(5) * drawn.get(9) + before.get(6) * drawn.get(10);
        downZ = before.get(8) * drawn.get(8) + before.get(9) * drawn.get(9) + before.get(10) * drawn.get(10);
    }
    public void finish(EntityRocket rocket) {
        try {
            TestTrace.recordHere("rocket_render_snapshot", "\"handle\":" + handle + ",\"entity\":" + entityId
                    + ",\"storageState\":" + storageState + ",\"flight\":" + flight + ",\"lists\":" + lists
                    + ",\"invalidLists\":" + invalidLists + ",\"tethers\":" + tethers + ",\"noseX\":" + finite(noseX) + ",\"noseY\":" + finite(noseY)
                    + ",\"noseZ\":" + finite(noseZ) + ",\"rightX\":" + finite(rightX) + ",\"rightY\":" + finite(rightY)
                    + ",\"rightZ\":" + finite(rightZ) + ",\"downX\":" + finite(downX) + ",\"downY\":" + finite(downY)
                    + ",\"downZ\":" + finite(downZ));
        } finally {
            rocket.storage = storage; storage.finalized = finalized;
            rocket.setInFlight(oldFlight); rocket.setFlightMode(oldMode);
            ((MixinRocketRenderAccess) rocket).stellurgyTest$setPrevious(previous);
            ((MixinRocketRenderAccess) rocket).stellurgyTest$setCurrent(current);
            rocket.getConnectedInfrastructure().clear(); rocket.getConnectedInfrastructure().addAll(infrastructure);
        }
    }
    private static String finite(double value) { return Double.isFinite(value) ? Double.toString(value) : "null"; }
}
