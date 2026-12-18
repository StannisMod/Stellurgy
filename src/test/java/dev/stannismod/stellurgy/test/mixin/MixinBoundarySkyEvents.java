package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.client.render.planet.BoundarySky;
import dev.stannismod.stellurgy.network.PacketSystemBodiesSync;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.BufferBuilder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * What the slot-world sky renderer DREW on a frame, as a client event: {@code sky_frame_drawn}.
 *
 * <h2>The fact it observes</h2>
 *
 * <p>{@link BoundarySky#render} is the whole sky of a settled tier-2 ship: the backdrop (clouds and
 * the starfield), one descent-boundary ring per body that has a shell, and one billboard per synced
 * body, with a label under it when labels are on. Each of those is a call production makes and a
 * verdict production returns — {@code drawBackdrop} answers how many clouds it emitted,
 * {@code drawBoundary} whether it drew a ring, {@code drawBody} whether it wrote a label — and the
 * event is those verdicts added up over ONE frame, published at the frame's end. It records on the
 * CLIENT only: the class exists on no other side.</p>
 *
 * <h2>Payload</h2>
 *
 * <p>{@code dim} — the dimension the frame was drawn in, off the frame's own {@code WorldClient};
 * {@code bodies} — billboards attempted (one {@code drawBody} call per synced body);
 * {@code nebulae} — clouds the backdrop emitted; {@code boundaries} — rings drawn;
 * {@code labels} — labels written; {@code edge} — why THIS frame was recorded (below).</p>
 *
 * <h2>An edge, not a heartbeat</h2>
 *
 * <p>The seam runs every frame, and a per-frame record would turn the ring over in seconds and bury
 * every other chain's readout under sky frames. A record is therefore taken only when the frame's
 * tuple ({@code dim, bodies, nebulae, boundaries, labels}) DIFFERS from the last one recorded
 * ({@code "edge":"changed"}), or when the renderer RESUMED after not having drawn for more than
 * {@link #RESUME_GAP_TICKS} of the client world's clock, which is the frame on which the sky pass
 * came back after being gated off, e.g. by the render distance ({@code "edge":"resumed"}). The first
 * frame a world's renderer draws is a resume. The gap threshold is
 * a guess about how a hitch differs from an off-renderer and is confirmed only on a run.</p>
 *
 * <h2>What it is SILENT about</h2>
 *
 * <ul>
 * <li>A hyperspace frame. {@code render} takes an early return there (the corridor is drawn
 *     instead, {@code HyperspaceTunnel.render}), and this mixin injects at TAIL — the single final
 *     return — so a transit frame never records. {@code MixinHyperspaceTunnelDiag} is the corridor's
 *     witness.</li>
 * <li>A steady frame. Two identical frames in a row produce ONE record; "the renderer drew a frame
 *     since my mark" in a steady sky is not a question this event answers — the frame count
 *     {@code MixinBoundarySkyDiag} feeds into an open {@code RenderFrameWindow} is, and the
 *     instrument {@code sky_frame_events} says the seam has run at all.</li>
 * <li>A shared client whose new scenario draws exactly the sky the previous one ended in, in the
 *     SAME world, without the renderer ever pausing: no change, no resume, no record. The
 *     last-recorded tuple is a field of the renderer — one per slot world, since each world's
 *     provider builds its own — so a new world starts from a resume, and the same world carries its
 *     memory across a scenario boundary. A resume is a hint, never a premise: what a test asserts on
 *     is the tuple, and {@code edge} only says why the record was kept.</li>
 * <li>Whether a body was VISIBLE. {@code drawBody} returns whether a LABEL was written, so a body
 *     drawn with labels off counts in {@code bodies} and not in {@code labels}; a body so close its
 *     bearing degenerates ({@code len < 1e-6}) counts in {@code bodies} though nothing was
 *     emitted for it. Pixels are not observed here at all.</li>
 * </ul>
 *
 * <p>Sits BESIDE {@code MixinBoundarySkyDiag}, which counts frames into an open
 * {@code RenderFrameWindow}; neither needs the other.</p>
 */
@Mixin(BoundarySky.class)
public abstract class MixinBoundarySkyEvents {

    private static final String INSTRUMENT = "sky_frame_events";

    /** Client-world ticks without a drawn frame after which the next frame is a RESUME, not a hitch. */
    private static final long RESUME_GAP_TICKS = 20L;

    // Fields of THIS renderer — one per slot world, built by that world's provider — so the memory
    // lives and dies with the world whose sky it describes.

    // In-flight tallies for the frame being drawn right now; reset at render HEAD, read at TAIL.
    @Unique
    private int stellurgyTest$bodiesThisFrame;
    @Unique
    private int stellurgyTest$nebulaeThisFrame;
    @Unique
    private int stellurgyTest$boundariesThisFrame;
    @Unique
    private int stellurgyTest$labelsThisFrame;
    @Unique
    private final List<String> stellurgyTest$labelTexts = new java.util.ArrayList<>();
    @Unique
    private final List<String> stellurgyTest$backdropOrder = new java.util.ArrayList<>();
    @Unique
    private String stellurgyTest$lastDetails;
    @Unique
    private com.google.gson.JsonElement stellurgyTest$cloudInputs;

    // The last tuple that was recorded, so a steady sky records nothing.
    @Unique
    private boolean stellurgyTest$everRecorded;
    @Unique
    private int stellurgyTest$lastDim;
    @Unique
    private int stellurgyTest$lastBodies;
    @Unique
    private int stellurgyTest$lastNebulae;
    @Unique
    private int stellurgyTest$lastBoundaries;
    @Unique
    private int stellurgyTest$lastLabels;

    // When this renderer last reached TAIL, on its world's clock — the resume edge.
    @Unique
    private long stellurgyTest$lastFrameTime;

    @Inject(method = "render", at = @At("HEAD"))
    private void stellurgyTest$frameBegun(float partialTicks, WorldClient world, Minecraft mc,
                                   CallbackInfo ci) {
        TestTrace.instrumentHere(INSTRUMENT);
        if (world != null && world.provider != null) {
            dev.stannismod.stellurgy.test.trace.SkyFrameWindow.beginFrame(world.provider.getDimension());
        }
        stellurgyTest$bodiesThisFrame = 0;
        stellurgyTest$nebulaeThisFrame = 0;
        stellurgyTest$boundariesThisFrame = 0;
        stellurgyTest$labelsThisFrame = 0;
        stellurgyTest$labelTexts.clear();
        stellurgyTest$backdropOrder.clear();
        stellurgyTest$cloudInputs = com.google.gson.JsonNull.INSTANCE;
    }

    @Inject(method = "drawBackdrop", at = @At("HEAD"))
    private void stellurgyTest$cloudInputs(List<PacketSystemBodiesSync.RenderNebula> clouds,
                                          CallbackInfoReturnable<Integer> cir) {
        stellurgyTest$cloudInputs = new com.google.gson.Gson().toJsonTree(clouds);
    }

    @Inject(method = "isDark", at = @At("RETURN"))
    private static void stellurgyTest$classified(PacketSystemBodiesSync.RenderNebula cloud,
                                                 CallbackInfoReturnable<Boolean> cir) {
        dev.stannismod.stellurgy.test.trace.SkyFrameWindow.classified(cloud.appearanceOrdinal, cir.getReturnValue());
    }

    @org.spongepowered.asm.mixin.injection.ModifyArg(method = "drawLabel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/FontRenderer;drawString(Ljava/lang/String;FFIZ)I"), index = 0)
    private String stellurgyTest$labelSubmitted(String text) {
        stellurgyTest$labelTexts.add(text);
        return text;
    }

    @Inject(method = "drawBackdrop", at = @At(value = "INVOKE",
            target = "Lorg/lwjgl/opengl/GL11;glCallList(I)V"))
    private void stellurgyTest$starsSubmitted(List<PacketSystemBodiesSync.RenderNebula> clouds,
                                             CallbackInfoReturnable<Integer> cir) {
        stellurgyTest$backdropOrder.add("stars");
    }

    @Inject(method = "drawNebula", at = @At("RETURN"))
    private void stellurgyTest$cloudSubmitted(BufferBuilder buffer, PacketSystemBodiesSync.RenderNebula cloud,
                                             CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValue()) stellurgyTest$backdropOrder.add("cloud:" + cloud.appearanceOrdinal);
    }

    @Inject(method = "drawBackdrop", at = @At("RETURN"))
    private void stellurgyTest$backdropDrawn(List<PacketSystemBodiesSync.RenderNebula> clouds,
                                      CallbackInfoReturnable<Integer> cir) {
        dev.stannismod.stellurgy.test.trace.HyperspaceSkyWindow.cellBackdrop();
        stellurgyTest$nebulaeThisFrame = cir.getReturnValue();
    }

    @Inject(method = "drawBoundary", at = @At("RETURN"))
    private void stellurgyTest$boundaryDrawn(BufferBuilder buffer,
                                      PacketSystemBodiesSync.RenderBody body,
                                      CallbackInfoReturnable<Boolean> cir) {
        // RETURN fires at every exit, and the early ones answer false: read the verdict, not the fact
        // of returning.
        if (cir.getReturnValue()) {
            stellurgyTest$boundariesThisFrame++;
        }
    }

    @Inject(method = "drawBody", at = @At("RETURN"))
    private void stellurgyTest$bodyDrawn(BufferBuilder buffer,
                                  PacketSystemBodiesSync.RenderBody body, boolean labels,
                                  CallbackInfoReturnable<Boolean> cir) {
        dev.stannismod.stellurgy.test.trace.SkyFrameWindow.drawn(body);
        stellurgyTest$bodiesThisFrame++;
        if (cir.getReturnValue()) {
            stellurgyTest$labelsThisFrame++;
        }
    }

    /**
     * TAIL, not RETURN: what a frame drew is final only once the frame is, and the hyperspace exit
     * above the body loops is deliberately not a sky frame.
     */
    @Inject(method = "render", at = @At("TAIL"))
    private void stellurgyTest$frameEnded(float partialTicks, WorldClient world, Minecraft mc,
                                   CallbackInfo ci) {
        if (world == null || world.provider == null) {
            return;
        }
        int dim = world.provider.getDimension();
        long now = world.getTotalWorldTime();
        com.google.gson.JsonObject details = new com.google.gson.JsonObject();
        details.add("labelTexts", new com.google.gson.Gson().toJsonTree(stellurgyTest$labelTexts));
        details.add("backdropOrder", new com.google.gson.Gson().toJsonTree(stellurgyTest$backdropOrder));
        details.add("cloudInputs", stellurgyTest$cloudInputs);
        String detailsJson = details.toString();
        dev.stannismod.stellurgy.test.trace.SkyFrameWindow.completed(dim, stellurgyTest$bodiesThisFrame,
                stellurgyTest$nebulaeThisFrame, stellurgyTest$labelsThisFrame, details);

        boolean resumed = !stellurgyTest$everRecorded
                || now - stellurgyTest$lastFrameTime > RESUME_GAP_TICKS
                || now < stellurgyTest$lastFrameTime;
        stellurgyTest$lastFrameTime = now;

        boolean changed = !stellurgyTest$everRecorded || dim != stellurgyTest$lastDim
                || stellurgyTest$bodiesThisFrame != stellurgyTest$lastBodies
                || stellurgyTest$nebulaeThisFrame != stellurgyTest$lastNebulae
                || stellurgyTest$boundariesThisFrame != stellurgyTest$lastBoundaries
                || stellurgyTest$labelsThisFrame != stellurgyTest$lastLabels
                || !detailsJson.equals(stellurgyTest$lastDetails);
        if (!changed && !resumed) {
            return;
        }

        stellurgyTest$everRecorded = true;
        stellurgyTest$lastDim = dim;
        stellurgyTest$lastBodies = stellurgyTest$bodiesThisFrame;
        stellurgyTest$lastNebulae = stellurgyTest$nebulaeThisFrame;
        stellurgyTest$lastBoundaries = stellurgyTest$boundariesThisFrame;
        stellurgyTest$lastLabels = stellurgyTest$labelsThisFrame;
        stellurgyTest$lastDetails = detailsJson;

        TestTrace.recordHere("sky_frame_drawn", "\"dim\":" + dim
                + ",\"bodies\":" + stellurgyTest$bodiesThisFrame
                + ",\"nebulae\":" + stellurgyTest$nebulaeThisFrame
                + ",\"boundaries\":" + stellurgyTest$boundariesThisFrame
                + ",\"labels\":" + stellurgyTest$labelsThisFrame
                + "," + detailsJson.substring(1, detailsJson.length() - 1)
                + ",\"edge\":\"" + (changed ? "changed" : "resumed") + "\"");
    }
}
