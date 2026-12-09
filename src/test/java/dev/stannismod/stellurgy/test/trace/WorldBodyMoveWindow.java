package dev.stannismod.stellurgy.test.trace;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.gravity.BodyFrameMove;
import dev.stannismod.stellurgy.gravity.WorldBodyFrameTick;
import net.minecraft.entity.Entity;
import net.minecraft.block.Block;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.world.World;
import java.lang.ref.WeakReference;

/** Actual move, block callback and Forge registration observations for one field-framed body. */
public final class WorldBodyMoveWindow implements TraceWindow {
    private final WeakReference<Entity> body;
    private final WeakReference<World> world;
    private final int required;
    private int handle, samples;
    private boolean moving;
    private JsonObject row;
    private JsonArray callbacks;

    private WorldBodyMoveWindow(Entity body, int required) {
        this.body = new WeakReference<>(body);
        this.world = new WeakReference<>(body.world);
        this.required = required;
    }

    public static int openServer(int dimension, int entityId, int samples) {
        World world = net.minecraftforge.common.DimensionManager.getWorld(dimension);
        Entity body = world == null ? null : world.getEntityByID(entityId);
        if (body == null || samples <= 0) throw new IllegalArgumentException("an actual body and a positive move count are required");
        WorldBodyMoveWindow window = new WorldBodyMoveWindow(body, samples);
        window.handle = SideTrace.of(world).open(window);
        return window.handle;
    }

    public static int closeServer(int handle) {
        return SideTrace.here().close(handle, WorldBodyMoveWindow.class).samples;
    }

    private boolean matches(Entity body) {
        return body == this.body.get() && body.world == world.get();
    }

    public static void begin(Entity body, double x, double y, double z) {
        TestTrace.instrument(body, "world_body_move_begin");
        if (body.world.isRemote || !WorldBodyFrameTick.updating(body) || BodyFrameMove.scope(body) != null) return;
        for (WorldBodyMoveWindow window : SideTrace.of(body.world).windows(WorldBodyMoveWindow.class)) {
            if (!window.matches(body) || window.samples >= window.required) continue;
            window.moving = true;
            window.row = new JsonObject();
            window.row.add("begin", position(body));
            JsonArray requested = new JsonArray();
            requested.add(x); requested.add(y); requested.add(z);
            window.row.add("requestedBodyDelta", requested);
            window.row.addProperty("beginChunkX", body.chunkCoordX);
            window.callbacks = new JsonArray();
        }
    }

    public static void resolved(Entity body) {
        TestTrace.instrument(body, "world_body_move_resolved");
        if (body.world.isRemote) return;
        BodyFrameMove.Scope scope = BodyFrameMove.scope(body);
        if (scope == null) return;
        for (WorldBodyMoveWindow window : SideTrace.of(body.world).windows(WorldBodyMoveWindow.class)) {
            if (!window.matches(body) || !window.moving) continue;
            JsonArray delta = new JsonArray();
            delta.add(scope.x()); delta.add(scope.y()); delta.add(scope.z());
            window.row.add("bodyDelta", delta);
        }
    }

    public static void callback(Entity body, String kind) {
        TestTrace.instrument(body, "world_body_move_callback");
        if (body.world.isRemote || BodyFrameMove.scope(body) == null || BodyFrameMove.colliding(body)) return;
        for (WorldBodyMoveWindow window : SideTrace.of(body.world).windows(WorldBodyMoveWindow.class)) {
            if (!window.matches(body) || !window.moving) continue;
            JsonObject point = new JsonObject();
            point.addProperty("kind", kind);
            point.add("position", position(body));
            point.add("bounds", bounds(body));
            point.addProperty("chunkX", body.chunkCoordX);
            point.addProperty("chunkY", body.chunkCoordY);
            point.addProperty("chunkZ", body.chunkCoordZ);
            window.callbacks.add(point);
        }
    }

    public static void after(Entity body, boolean handled) {
        if (!handled || body.world.isRemote) return;
        for (WorldBodyMoveWindow window : SideTrace.of(body.world).windows(WorldBodyMoveWindow.class)) {
            if (!window.matches(body) || !window.moving) continue;
            window.moving = false;
            window.row.add("position", position(body));
            window.row.add("bounds", bounds(body));
            window.row.add("callbacks", window.callbacks);
            window.row.addProperty("onGround", body.onGround);
            window.row.addProperty("ticksExisted", body.ticksExisted);
            window.row.addProperty("widthBlocks", (double) body.width);
            window.row.addProperty("heightBlocks", (double) body.height);
            window.row.addProperty("e", body.getEntityId());
            window.row.addProperty("window", window.handle);
            TestTrace.record(body, "world_body_move", window.row.toString().substring(1, window.row.toString().length() - 1));
            if (++window.samples == window.required) {
                TestTrace.record(body, "world_body_move_window", "\"e\":" + body.getEntityId()
                        + ",\"window\":" + window.handle + ",\"samples\":" + window.samples);
            }
        }
    }

    public static void landedTarget(Entity body, Block block) {
        TestTrace.instrument(body, "world_body_landed_target");
        if (body.world.isRemote) return;
        for (WorldBodyMoveWindow window : SideTrace.of(body.world).windows(WorldBodyMoveWindow.class)) {
            if (!window.matches(body) || !window.moving) continue;
            window.row.addProperty("landedBlock", block.getRegistryName() == null ? null : block.getRegistryName().toString());
        }
    }

    private static JsonArray position(Entity body) {
        JsonArray point = new JsonArray();
        point.add(body.posX); point.add(body.posY); point.add(body.posZ);
        return point;
    }

    private static JsonArray bounds(Entity body) {
        AxisAlignedBB box = body.getEntityBoundingBox();
        JsonArray out = new JsonArray();
        out.add(box.minX); out.add(box.minY); out.add(box.minZ);
        out.add(box.maxX); out.add(box.maxY); out.add(box.maxZ);
        return out;
    }
}
