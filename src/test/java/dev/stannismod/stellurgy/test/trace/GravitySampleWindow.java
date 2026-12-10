package dev.stannismod.stellurgy.test.trace;

import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.gravity.BodyFrame;
import dev.stannismod.stellurgy.gravity.GravityFieldSample;
import dev.stannismod.stellurgy.gravity.GravityHost;
import dev.stannismod.stellurgy.integration.vs.DeckFrameTick;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import org.joml.Quaterniond;
import org.valkyrienskies.mod.common.ships.ship_transform.ShipTransform;
import org.valkyrienskies.mod.common.ships.ship_world.PhysicsObject;
import org.valkyrienskies.mod.common.util.ValkyrienUtils;
import org.valkyrienskies.api.TransformType;

import java.lang.ref.WeakReference;
import java.util.Optional;
import java.util.UUID;

/** Observes real body gravity reads; an unavailable-source input is scoped to that read alone. */
public final class GravitySampleWindow implements TraceWindow {
    private final WeakReference<Entity> body;
    private final WeakReference<World> world;
    private final UUID craft;
    private final boolean hidePose, hideIdentity;
    private final int requiredSamples;
    private final JsonArray samples = new JsonArray();
    private boolean reading, done;
    private int masked, poseReads, maskedIdentities;

    private GravitySampleWindow(Entity body, UUID craft, int requiredSamples, boolean hidePose, boolean hideIdentity) {
        this.body = new WeakReference<>(body);
        this.world = new WeakReference<>(body.world);
        this.craft = craft;
        this.requiredSamples = requiredSamples;
        this.hidePose = hidePose;
        this.hideIdentity = hideIdentity;
    }

    public static int openServer(int dimension, int entityId, int requiredSamples, int hidePose,
            int uuidA, int uuidB, int uuidC, int uuidD) {
        if (hidePose != 0 && hidePose != 1) throw new IllegalArgumentException("pose mode must be explicit");
        return open(dimension, entityId, requiredSamples, hidePose == 1, false, uuidA, uuidB, uuidC, uuidD);
    }

    public static int openWithUnavailableCraftIdentityServer(int dimension, int entityId, int requiredSamples,
            int uuidA, int uuidB, int uuidC, int uuidD) {
        return open(dimension, entityId, requiredSamples, false, true, uuidA, uuidB, uuidC, uuidD);
    }

    private static int open(int dimension, int entityId, int requiredSamples, boolean hidePose, boolean hideIdentity,
            int uuidA, int uuidB, int uuidC, int uuidD) {
        World world = net.minecraftforge.common.DimensionManager.getWorld(dimension);
        Entity body = world == null ? null : world.getEntityByID(entityId);
        if (body == null || requiredSamples <= 0) {
            throw new IllegalArgumentException("an actual body and a positive sample count are required");
        }
        UUID craft = new UUID(((long) uuidA << 32) | (uuidB & 0xffffffffL),
                ((long) uuidC << 32) | (uuidD & 0xffffffffL));
        return SideTrace.of(world).open(new GravitySampleWindow(body, craft, requiredSamples, hidePose, hideIdentity));
    }

    public static int closeServer(int handle) {
        GravitySampleWindow window = SideTrace.here().close(handle, GravitySampleWindow.class);
        window.reading = false;
        return window.samples.size();
    }

    public static void begin(Entity entity) {
        TestTrace.instrument(entity, "gravity_sample_input");
        if (entity.world.isRemote) return;
        for (GravitySampleWindow window : SideTrace.of(entity.world).windows(GravitySampleWindow.class)) {
            if (window.body.get() != entity || window.world.get() != entity.world || window.done) continue;
            window.masked = 0;
            window.poseReads = 0;
            window.maskedIdentities = 0;
            window.reading = true;
        }
    }

    public static Optional<BodyFrame> frame(World world, String craft, Optional<BodyFrame> actual) {
        if (world.isRemote) return actual;
        for (GravitySampleWindow window : SideTrace.of(world).windows(GravitySampleWindow.class)) {
            if (window.world.get() == world && window.reading && window.craft.toString().equals(craft)) {
                window.poseReads++;
                if (window.hidePose && actual.isPresent()) {
                    window.masked++;
                    return Optional.empty();
                }
            }
        }
        return actual;
    }

    public static String identity(World world, String actual) {
        if (world.isRemote) return actual;
        for (GravitySampleWindow window : SideTrace.of(world).windows(GravitySampleWindow.class)) {
            if (window.world.get() == world && window.reading && window.hideIdentity
                    && window.craft.toString().equals(actual)) {
                window.maskedIdentities++;
                return null;
            }
        }
        return actual;
    }

    public static void sampled(Entity entity, GravityFieldSample sample) {
        if (entity.world.isRemote) return;
        for (GravitySampleWindow window : SideTrace.of(entity.world).windows(GravitySampleWindow.class)) {
            if (window.body.get() != entity || window.world.get() != entity.world || !window.reading) continue;
            window.reading = false;
            JsonObject row = new JsonObject();
            row.addProperty("ticksExisted", entity.ticksExisted);
            row.addProperty("heightBlocks", (double) entity.height);
            row.addProperty("inDeckFrame", DeckFrameTick.inDeckFrame(entity));
            row.addProperty("complete", sample.complete());
            row.addProperty("sources", sample.sourceCount());
            row.addProperty("masked", window.masked);
            row.addProperty("poseReads", window.poseReads);
            row.addProperty("maskedIdentities", window.maskedIdentities);
            row.add("bodyFeet", vector(new Vec3d(entity.posX, entity.posY, entity.posZ)));
            row.add("feet", vector(sample.feetWorldBlocks()));
            row.add("forcePoint", vector(sample.forcePointWorldBlocks()));
            BodyFrame bodyFrame = dev.stannismod.stellurgy.gravity.WorldBodyFrameTick.atFeet(entity);
            if (bodyFrame == null) {
                row.add("bodyFrameRotation", JsonNull.INSTANCE);
            } else {
                dev.stannismod.stellurgy.api.FreeFlightPhysics.Quat q = bodyFrame.rotationToHost();
                JsonArray rotation = new JsonArray();
                rotation.add(q.w); rotation.add(q.x); rotation.add(q.y); rotation.add(q.z);
                row.add("bodyFrameRotation", rotation);
            }
            row.add("sum", vector(sample.knownFieldWorldG()));
            row.add("worldForce", vector(sample.contributionsWorldG().get(GravityHost.world())));
            row.add("craftForce", vector(sample.contributionsWorldG().get(GravityHost.craft(window.craft))));
            row.addProperty("worldCoverage", sample.coveringEmitters().values().stream()
                    .filter(h -> h.kind() == GravityHost.Kind.WORLD).count());
            row.addProperty("craftCoverage", sample.coveringEmitters().values().stream()
                    .filter(h -> h.equals(GravityHost.craft(window.craft))).count());
            row.addProperty("unavailable", sample.unavailableEmitters().size());
            row.addProperty("unavailableCraft", sample.unavailableEmitters().values().stream()
                    .filter(h -> h.isPresent() && h.get().equals(GravityHost.craft(window.craft))).count());
            row.addProperty("unavailableIdentity", sample.unavailableEmitters().values().stream().filter(h -> !h.isPresent()).count());
            PhysicsObject actual = ValkyrienUtils.getPhysObjWorld(entity.world).getPhysObjectFromUUID(window.craft);
            row.addProperty("actualCraftPresent", actual != null);
            if (actual != null) {
                ShipTransform pose = actual.getShipData().getShipTransform();
                Quaterniond q = pose.rotationQuaternion(TransformType.SUBSPACE_TO_GLOBAL);
                JsonArray rotation = new JsonArray();
                rotation.add(q.w); rotation.add(q.x); rotation.add(q.y); rotation.add(q.z);
                row.add("rotation", rotation);
                row.add("position", vector(new Vec3d(pose.getPosX(), pose.getPosY(), pose.getPosZ())));
                row.add("center", vector(new Vec3d(pose.getCenterCoord().x(), pose.getCenterCoord().y(), pose.getCenterCoord().z())));
            }
            window.samples.add(row);
            if (window.samples.size() == window.requiredSamples) {
                window.done = true;
                TestTrace.record(entity, "gravity_sample_window", "\"e\":" + entity.getEntityId()
                        + ",\"ship\":\"" + window.craft + "\",\"samples\":" + window.samples);
            }
        }
    }

    private static com.google.gson.JsonElement vector(Vec3d vector) {
        if (vector == null) return JsonNull.INSTANCE;
        JsonArray array = new JsonArray();
        array.add(vector.x); array.add(vector.y); array.add(vector.z);
        return array;
    }
}
