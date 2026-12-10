package dev.stannismod.stellurgy.test.trace;

import net.minecraft.entity.EntityLivingBase;

import java.util.List;
import java.util.Locale;

/**
 * What the model-rotation gate decided about one body, over a window a test opens and closes.
 *
 * <p><b>The question.</b> A body standing on a rolled deck must be DRAWN ship-aligned; a body on
 * world terrain beside that ship must not. Every such decision is
 * {@code ShipFrameCamera.modelRotationFor}, which takes the body and returns the rotation, so
 * watching that method sees the decisions with the same numbers production used to accumulate — and
 * the argument is what lets the local player be told from a remote body.</p>
 *
 * <p><b>Three counts, because three different zeroes.</b> {@code calls} is the gate being reached at
 * all: {@code MixinRenderLivingBaseShipRoll} is {@code require = 0}, so a render mod that rewrites
 * {@code applyRotations} disables the whole feature without a word, and zero calls means there is no
 * gate rather than a gate that declined. {@code samples} is decisions about the named remote body
 * in the world where this window opened: calls without samples means the hook ran but did not
 * decide about the subject. {@code rotated} is the decisions that pushed a
 * non-identity rotation for the named body, which is the thing under test. Calls from other bodies
 * prove the hook is live but cannot contribute to this body's verdict.</p>
 *
 * <p><b>Why an accumulator and not a record per decision.</b> The gate is consulted once per drawn
 * body per frame. A record each would turn its own 256-deep ring over in a second or two and a
 * reader asking about a sixty-tick window would be reading the tail. The window's SUMMARY is the
 * record, written once at {@link #close(int)}.</p>
 *
 * <p><b>A mid-window reading is a RECORD.</b> {@link #peek(int)} writes the window's numbers without
 * ending it. A field read across the socket cannot be attributed to a moment, so "the client did not
 * answer" and "the gate has decided nothing yet" would arrive as the same zero. And the window's
 * first decision about its named body is an edge of its own, {@code remote_model_first_sample}
 * carrying the body's id — what a scenario waits for, for ITS subject, before it starts
 * measuring.</p>
 *
 * <p><b>Whose it is.</b> An instance per window, created by the scenario that asks, registered with
 * the client's {@link SideTrace} and addressed by the handle {@link #open(int)} returned. The gate feeds
 * every open window; two scenarios never share a count.</p>
 *
 * <p>Client render thread only. Test source set: absent from a released jar.</p>
 */
public final class RemoteModelWindow implements TraceWindow {

    private final int subjectEntityId;
    private final net.minecraft.world.World sourceWorld;
    private final java.util.UUID observedCraft;
    private java.util.UUID peerCraft;
    private long peerKnownFieldSamples;
    private long peerCoveredFieldSamples;
    private String lastPeerFieldState;

    private RemoteModelWindow(int subjectEntityId, java.util.UUID observedCraft) {
        this.subjectEntityId = subjectEntityId;
        this.sourceWorld = net.minecraft.client.Minecraft.getMinecraft().world;
        this.observedCraft = observedCraft;
    }

    /** Trace budget in characters — the FAILING case names its first few subjects and then stops.
     *  A green run never appends at all; a red one diagnoses without unbounded churn. */
    private static final int TRACE_BUDGET = 400;

    /** Decisions about this window's subject. */
    private long samples;

    private long calls;
    private long rotated;
    private double maxDeg;
    private String trace = "";
    private long knownFieldSamples;
    private long coveredFieldSamples;
    private long containedSamples;
    private long worldStoneSamples;
    private long coveredPoseSamples;
    private long outsideFieldSamples;
    private long coveredRotatedSamples;
    private long outsideRotatedSamples;
    private long lastCoveredTick = Long.MIN_VALUE;
    private long firstOutsideAfterCoverageGapTicks = -1;
    private long invalidRotationSamples;
    private double maxCoveredRotationErrorRadians;
    private boolean worstCoveredRotationAbsent;
    private double maxTickPoseGapRadians;
    private double maxOutsideRotationRadians;
    private String lastFieldState;

    /** Observe only this body's model decisions; answers the window handle. */
    public static int open(int subjectEntityId) {
        return SideTrace.client().open(new RemoteModelWindow(subjectEntityId, null));
    }

    /** Includes this body's actual field/geometry premises, for the explicitly named craft. */
    public static int openWithCraftField(int subjectEntityId, int uuidHighHigh, int uuidHighLow,
            int uuidLowHigh, int uuidLowLow) {
        java.util.UUID ship = new java.util.UUID(((long) uuidHighHigh << 32) | (uuidHighLow & 0xffffffffL),
                ((long) uuidLowHigh << 32) | (uuidLowLow & 0xffffffffL));
        return SideTrace.client().open(new RemoteModelWindow(subjectEntityId, ship));
    }

    /** Both field premises are sampled at the same actual model decision. */
    public static int openWithTwoCraftFields(int subjectEntityId, int hostHighHigh, int hostHighLow,
            int hostLowHigh, int hostLowLow, int peerHighHigh, int peerHighLow, int peerLowHigh, int peerLowLow) {
        java.util.UUID host = new java.util.UUID(((long) hostHighHigh << 32) | (hostHighLow & 0xffffffffL),
                ((long) hostLowHigh << 32) | (hostLowLow & 0xffffffffL));
        RemoteModelWindow window = new RemoteModelWindow(subjectEntityId, host);
        window.peerCraft = new java.util.UUID(((long) peerHighHigh << 32) | (peerHighLow & 0xffffffffL),
                ((long) peerLowHigh << 32) | (peerLowLow & 0xffffffffL));
        return SideTrace.client().open(window);
    }

    /** End the window and record its summary as {@code remote_model_window}; returns the decisions
     *  it saw about its subject. */
    public static int close(int handle) {
        return SideTrace.client().close(handle, RemoteModelWindow.class).record();
    }

    /** Write the window's numbers as they stand, without ending it — for a reader polling for the
     *  first sample. Same record type as {@link #close(int)}: the reader asks for the last one in its
     *  own window either way, and a different type would make "the last reading" depend on which
     *  call produced it. */
    public static int peek(int handle) {
        return SideTrace.client().window(handle, RemoteModelWindow.class).record();
    }

    /** Reads geometry without asking the model gate or seeding its remembered field host. */
    public static int inspectField(int handle) {
        RemoteModelWindow window = SideTrace.client().window(handle, RemoteModelWindow.class);
        net.minecraft.entity.Entity entity = window.sourceWorld.getEntityByID(window.subjectEntityId);
        if (!(entity instanceof EntityLivingBase) || window.observedCraft == null) {
            throw new IllegalStateException("the field inspection requires its actual living body and named craft");
        }
        com.google.gson.JsonObject reading = CraftFieldReading.atBody((EntityLivingBase) entity, window.observedCraft);
        reading.addProperty("renderSamplesSoFar", window.samples);
        String json = reading.toString();
        TestTrace.recordHere("remote_model_field_inspection", json.substring(1, json.length() - 1));
        return 0;
    }

    private int record() {
        String geometry = observedCraft == null ? "" : ",\"ship\":\"" + observedCraft + "\""
                + ",\"knownFieldSamples\":" + knownFieldSamples + ",\"coveredFieldSamples\":" + coveredFieldSamples
                + ",\"containedSamples\":" + containedSamples + ",\"worldStoneSamples\":" + worldStoneSamples
                + ",\"coveredPoseSamples\":" + coveredPoseSamples + ",\"outsideFieldSamples\":" + outsideFieldSamples
                + ",\"coveredRotatedSamples\":" + coveredRotatedSamples
                + ",\"outsideRotatedSamples\":" + outsideRotatedSamples
                + ",\"firstOutsideAfterCoverageGapTicks\":" + firstOutsideAfterCoverageGapTicks
                + ",\"invalidRotationSamples\":" + invalidRotationSamples
                + ",\"maxCoveredRotationErrorRadians\":" + maxCoveredRotationErrorRadians
                + ",\"worstCoveredRotationAbsent\":" + worstCoveredRotationAbsent
                + ",\"maxTickPoseGapRadians\":" + maxTickPoseGapRadians
                + ",\"maxOutsideRotationRadians\":" + maxOutsideRotationRadians;
        if (peerCraft != null) geometry += ",\"peerShip\":\"" + peerCraft + "\",\"peerKnownFieldSamples\":"
                + peerKnownFieldSamples + ",\"peerCoveredFieldSamples\":" + peerCoveredFieldSamples;
        TestTrace.recordHere("remote_model_window", String.format(Locale.ROOT,
                "\"e\":%d,\"calls\":%d,\"samples\":%d,\"rotated\":%d,\"maxDeg\":%.2f"
                        + ",\"trace\":\"%s\"" + geometry,
                subjectEntityId, calls, samples, rotated, maxDeg, TestTrace.json(trace)));
        return (int) samples;
    }

    /**
     * One decision, from the gate's own return value, to every open window.
     *
     * @param entity the body the gate was asked about
     * @param local  whether that body is this client's own player — decided by the caller, which
     *               has the client's player at hand
     * @param rotation the axis-angle the gate returned, or null for no/identity rotation
     */
    public static void sample(EntityLivingBase entity, boolean local, double[] rotation) {
        List<RemoteModelWindow> open = SideTrace.client().windows(RemoteModelWindow.class);
        for (int i = 0; i < open.size(); i++) {
            open.get(i).add(entity, local, rotation);
        }
    }

    private void add(EntityLivingBase entity, boolean local, double[] rotation) {
        calls++;
        if (entity == null || local || entity.world != sourceWorld || entity.getEntityId() != subjectEntityId) {
            return;
        }
        samples++;
        if (peerCraft != null) {
            com.google.gson.JsonObject peer = CraftFieldReading.atBody(entity, peerCraft);
            boolean known = peer.get("fieldKnown").getAsBoolean();
            boolean covered = known && peer.get("fieldCovered").getAsBoolean();
            if (known) peerKnownFieldSamples++;
            if (covered) peerCoveredFieldSamples++;
            String state = known + ":" + covered;
            if (!state.equals(lastPeerFieldState)) {
                lastPeerFieldState = state;
                String json = peer.toString();
                TestTrace.recordHere("remote_model_peer_field_state", json.substring(1, json.length() - 1));
            }
        }
        if (observedCraft != null) {
            com.google.gson.JsonObject field = CraftFieldReading.atBody(entity, observedCraft);
            boolean known = field.get("fieldKnown").getAsBoolean();
            boolean covered = known && field.get("fieldCovered").getAsBoolean();
            boolean contained = field.get("aabbKnown").getAsBoolean() && field.get("insideRawAabb").getAsBoolean();
            boolean stone = field.get("onWorldStone").getAsBoolean();
            if (known) knownFieldSamples++;
            if (covered) coveredFieldSamples++;
            if (covered) {
                lastCoveredTick = entity.world.getTotalWorldTime();
                if (rotation != null) coveredRotatedSamples++;
            } else if (known) {
                if (rotation != null) outsideRotatedSamples++;
                if (lastCoveredTick != Long.MIN_VALUE && firstOutsideAfterCoverageGapTicks < 0) {
                    firstOutsideAfterCoverageGapTicks = entity.world.getTotalWorldTime() - lastCoveredTick;
                }
            }
            if (contained) containedSamples++;
            if (stone) worldStoneSamples++;
            if (known) observeOrientation(field, covered, rotation);
            if (covered && field.has("tickPoseGapRadians")) {
                maxTickPoseGapRadians = Math.max(maxTickPoseGapRadians, field.get("tickPoseGapRadians").getAsDouble());
            }
            String state = field.get("craftLoaded") + ":" + field.get("aabbKnown") + ":"
                    + known + ":" + covered + ":" + contained + ":" + stone;
            if (!state.equals(lastFieldState)) {
                lastFieldState = state;
                String json = field.toString();
                TestTrace.recordHere("remote_model_field_state", json.substring(1, json.length() - 1));
            }
        }
        if (samples == 1) {
            TestTrace.recordHere("remote_model_first_sample", "\"e\":" + entity.getEntityId());
        }
        if (rotation == null) {
            return; // the common (and correct) case
        }
        rotated++;
        if (rotation[0] > maxDeg) {
            maxDeg = rotation[0];
        }
        if (trace.length() < TRACE_BUDGET) {
            trace = trace + String.format(Locale.ROOT, "[%s@%.1f,%.1f,%.1f=%.0fdeg]",
                    entity.getName(), entity.posX, entity.posY, entity.posZ, rotation[0]);
        }
    }

    private void observeOrientation(com.google.gson.JsonObject field, boolean covered, double[] rotation) {
        double[] shown = quaternionOf(rotation);
        if (shown == null) {
            invalidRotationSamples++;
            return;
        }
        if (!covered) {
            outsideFieldSamples++;
            maxOutsideRotationRadians = Math.max(maxOutsideRotationRadians,
                    2.0 * Math.acos(Math.min(1.0, Math.abs(shown[0]))));
        } else if (field.get("poseKnown").getAsBoolean()) {
            double w = field.get("qw").getAsDouble(), x = field.get("qx").getAsDouble();
            double y = field.get("qy").getAsDouble(), z = field.get("qz").getAsDouble();
            double norm = Math.sqrt(w * w + x * x + y * y + z * z);
            double dot = Math.abs((shown[0] * w + shown[1] * x + shown[2] * y + shown[3] * z) / norm);
            if (!Double.isFinite(dot)) {
                invalidRotationSamples++;
                return;
            }
            coveredPoseSamples++;
            double error = 2.0 * Math.acos(Math.min(1.0, dot));
            if (error > maxCoveredRotationErrorRadians) {
                maxCoveredRotationErrorRadians = error;
                worstCoveredRotationAbsent = rotation == null;
            }
        }
    }

    private static double[] quaternionOf(double[] rotation) {
        if (rotation == null) return new double[]{1.0, 0.0, 0.0, 0.0};
        if (rotation.length != 4) return null;
        for (double value : rotation) if (!Double.isFinite(value)) return null;
        double axisLength = Math.sqrt(rotation[1] * rotation[1] + rotation[2] * rotation[2]
                + rotation[3] * rotation[3]);
        if (!Double.isFinite(axisLength)) return null;
        if (axisLength == 0.0) return rotation[0] == 0.0 ? new double[]{1.0, 0.0, 0.0, 0.0} : null;
        double halfAngle = Math.toRadians(rotation[0]) * 0.5;
        double sine = Math.sin(halfAngle) / axisLength;
        return new double[]{Math.cos(halfAngle), rotation[1] * sine, rotation[2] * sine, rotation[3] * sine};
    }
}
