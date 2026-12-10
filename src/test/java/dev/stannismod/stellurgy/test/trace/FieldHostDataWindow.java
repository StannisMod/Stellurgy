package dev.stannismod.stellurgy.test.trace;

import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.integration.vs.DeckHeld;
import dev.stannismod.stellurgy.integration.vs.VSIntegration;
import dev.stannismod.stellurgy.gravity.GravitySource;
import dev.stannismod.stellurgy.gravity.GravitySources;
import dev.stannismod.stellurgy.tile.multiblock.TileAreaGravityController;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.util.math.BlockPos;
import org.valkyrienskies.mod.common.ships.ship_world.PhysicsObject;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Withholds provider data only inside this body's actual remote field-host decision. */
public final class FieldHostDataWindow implements TraceWindow {
    private final WeakReference<EntityLivingBase> body;
    private final String host;
    private final UUID peer;
    private String fault;
    private boolean reading;
    private boolean awaitingModel;
    private String selected;
    private int hitsThisDecision;
    private int samples;
    private int injectedSamples;
    private int selectedSamples;
    private int rotatedSamples;
    private int publishedHostSamples;
    private int underlyingOverlapSamples;
    private boolean sourceWithheld;
    private boolean stateWithheld;
    private int withheldSourceSamples;
    private int unresolvedEmitterSamples;

    private FieldHostDataWindow(EntityLivingBase body, UUID peer) {
        this.body = new WeakReference<>(body);
        this.host = ((DeckHeld) body).stellurgy$publishedDeckHostShipId();
        this.peer = peer;
        if (host == null || host.equals(peer.toString())) {
            throw new IllegalStateException("the data gap requires an existing published host and a distinct peer");
        }
    }

    public static int openForBodyWithPeer(int entityId, int peerHighHigh, int peerHighLow,
            int peerLowHigh, int peerLowLow) {
        Entity entity = Minecraft.getMinecraft().world.getEntityByID(entityId);
        if (!(entity instanceof EntityLivingBase)) throw new IllegalStateException("the addressed living body is absent");
        UUID peer = new UUID(((long) peerHighHigh << 32) | (peerHighLow & 0xffffffffL),
                ((long) peerLowHigh << 32) | (peerLowLow & 0xffffffffL));
        return SideTrace.client().open(new FieldHostDataWindow((EntityLivingBase) entity, peer));
    }

    public static int hideCandidateSnapshot(int handle) {
        SideTrace.client().window(handle, FieldHostDataWindow.class).fault = "candidates";
        return 0;
    }

    public static int hideHostPhysics(int handle) {
        SideTrace.client().window(handle, FieldHostDataWindow.class).fault = "physics";
        return 0;
    }

    public static int hideHostChunks(int handle) {
        SideTrace.client().window(handle, FieldHostDataWindow.class).fault = "chunks";
        return 0;
    }

    /** An initial emitter has neither a published source nor a resolved active/inactive state. */
    public static int hideEmitterState(int handle) {
        SideTrace.client().window(handle, FieldHostDataWindow.class).fault = "emitter";
        return 0;
    }

    public static int close(int handle) {
        FieldHostDataWindow window = SideTrace.client().close(handle, FieldHostDataWindow.class);
        EntityLivingBase body = window.body.get();
        JsonObject result = new JsonObject();
        result.addProperty("e", body == null ? -1 : body.getEntityId());
        result.addProperty("ship", window.host);
        result.addProperty("peerShip", window.peer.toString());
        result.addProperty("fault", window.fault);
        result.addProperty("samples", window.samples);
        result.addProperty("injectedSamples", window.injectedSamples);
        result.addProperty("selectedSamples", window.selectedSamples);
        result.addProperty("rotatedSamples", window.rotatedSamples);
        result.addProperty("publishedHostSamples", window.publishedHostSamples);
        result.addProperty("underlyingOverlapSamples", window.underlyingOverlapSamples);
        result.addProperty("withheldSourceSamples", window.withheldSourceSamples);
        result.addProperty("unresolvedEmitterSamples", window.unresolvedEmitterSamples);
        result.addProperty("unfinished", window.reading || window.awaitingModel);
        String json = result.toString();
        TestTrace.recordHere("field_host_data_window", json.substring(1, json.length() - 1));
        return window.samples;
    }

    public static void begin(Entity entity) {
        for (FieldHostDataWindow window : SideTrace.client().windows(FieldHostDataWindow.class)) {
            if (window.body.get() == entity && window.fault != null) {
                window.reading = true;
                window.hitsThisDecision = 0;
                window.sourceWithheld = false;
                window.stateWithheld = false;
            }
        }
    }

    public static void selected(Entity entity, String selected) {
        for (FieldHostDataWindow window : SideTrace.client().windows(FieldHostDataWindow.class)) {
            if (window.body.get() == entity && window.reading) {
                window.awaitingModel = true;
                window.selected = selected;
            }
        }
    }

    public static void model(EntityLivingBase entity, double[] rotation) {
        for (FieldHostDataWindow window : SideTrace.client().windows(FieldHostDataWindow.class)) {
            if (window.body.get() != entity || !window.awaitingModel) continue;
            window.reading = false;
            window.awaitingModel = false;
            window.samples++;
            if (window.hitsThisDecision > 0) window.injectedSamples++;
            if (window.sourceWithheld) window.withheldSourceSamples++;
            if (window.stateWithheld) window.unresolvedEmitterSamples++;
            if (window.selected != null) window.selectedSamples++;
            if (rotation != null) window.rotatedSamples++;
            if (window.host.equals(((DeckHeld) entity).stellurgy$publishedDeckHostShipId())) window.publishedHostSamples++;
            // Read the real providers after the fault scope closes, on this same model call.
            JsonObject host = CraftFieldReading.atBody(entity, UUID.fromString(window.host));
            JsonObject peer = CraftFieldReading.atBody(entity, window.peer);
            if (host.get("fieldKnown").getAsBoolean() && host.get("fieldCovered").getAsBoolean()
                    && peer.get("fieldKnown").getAsBoolean() && peer.get("fieldCovered").getAsBoolean()) {
                window.underlyingOverlapSamples++;
            }
        }
    }

    public static Iterable<PhysicsObject> candidates(World world, Iterable<PhysicsObject> actual) {
        for (FieldHostDataWindow window : SideTrace.client().windows(FieldHostDataWindow.class)) {
            EntityLivingBase body = window.body.get();
            if (!window.reading || body == null || body.world != world) continue;
            if ("candidates".equals(window.fault)) {
                window.hitsThisDecision++;
                throw new IllegalStateException("armed remote model candidate snapshot outage");
            }
            if ("physics".equals(window.fault)) {
                List<PhysicsObject> visible = new ArrayList<>();
                for (PhysicsObject craft : actual) {
                    if (window.host.equals(craft.getShipData().getUuid().toString())) window.hitsThisDecision++;
                    else visible.add(craft);
                }
                return visible;
            }
        }
        return actual;
    }

    public static Chunk chunk(World world, String ship, IChunkProvider provider, int x, int z) {
        Chunk actual = provider.getLoadedChunk(x, z);
        for (FieldHostDataWindow window : SideTrace.client().windows(FieldHostDataWindow.class)) {
            EntityLivingBase body = window.body.get();
            if (window.reading && body != null && body.world == world && window.host.equals(ship)
                    && "chunks".equals(window.fault)) {
                if (actual != null) window.hitsThisDecision++;
                return null;
            }
        }
        return actual;
    }

    public static Collection<Map.Entry<BlockPos, GravitySource>> sources(GravitySources owner,
            Collection<Map.Entry<BlockPos, GravitySource>> actual) {
        for (FieldHostDataWindow window : SideTrace.client().windows(FieldHostDataWindow.class)) {
            EntityLivingBase body = window.body.get();
            if (!window.reading || body == null || !"emitter".equals(window.fault)
                    || GravitySources.of(body.world) != owner) continue;
            List<Map.Entry<BlockPos, GravitySource>> visible = new ArrayList<>();
            for (Map.Entry<BlockPos, GravitySource> source : actual) {
                if (window.host.equals(VSIntegration.registeredShipIdManagingBlock(body.world, source.getKey()))) {
                    window.sourceWithheld = true;
                    window.hitsThisDecision++;
                } else visible.add(source);
            }
            return visible;
        }
        return actual;
    }

    public static boolean emitterResolved(TileAreaGravityController emitter, boolean actual) {
        for (FieldHostDataWindow window : SideTrace.client().windows(FieldHostDataWindow.class)) {
            EntityLivingBase body = window.body.get();
            if (window.reading && body != null && body.world == emitter.getWorld()
                    && "emitter".equals(window.fault)
                    && window.host.equals(VSIntegration.registeredShipIdManagingBlock(body.world, emitter.getPos()))) {
                if (actual) {
                    window.stateWithheld = true;
                    window.hitsThisDecision++;
                }
                return false;
            }
        }
        return actual;
    }
}
