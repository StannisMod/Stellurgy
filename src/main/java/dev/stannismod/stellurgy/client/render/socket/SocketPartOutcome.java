package dev.stannismod.stellurgy.client.render.socket;

/**
 * Immutable result of resolving one socket's occupant: either a concrete descriptor reference with no
 * stand-in, or a failed outcome with null model and a non-blank reason code. A failed outcome never
 * masquerades as an empty-slot success.
 */
public final class SocketPartOutcome {

    public static final String REASON_EMPTY_OCCUPANT = "EMPTY_OCCUPANT";

    private final String machineId;
    private final String socketId;
    private final PartVisualKey key;
    private final boolean success;
    private final String model;
    private final PartBand band;
    private final int expectedTriangles;
    private final String reasonCode;

    private SocketPartOutcome(String machineId, String socketId, PartVisualKey key, boolean success,
                              String model, PartBand band, int expectedTriangles, String reasonCode) {
        this.machineId = machineId;
        this.socketId = socketId;
        this.key = key;
        this.success = success;
        this.model = model;
        this.band = band;
        this.expectedTriangles = expectedTriangles;
        this.reasonCode = reasonCode;
    }

    public static SocketPartOutcome resolved(String machineId, String socketId, PartVisualKey key,
                                             String model, PartBand band, int expectedTriangles) {
        if (model == null || model.trim().isEmpty()) {
            throw new IllegalArgumentException("model: resolved outcome needs a non-blank model location");
        }
        if (band == null) {
            throw new IllegalArgumentException("band: resolved outcome needs a band");
        }
        if (expectedTriangles <= 0) {
            throw new IllegalArgumentException("expectedTriangles: resolved outcome needs positive triangles");
        }
        return new SocketPartOutcome(machineId, socketId, key, true, model, band, expectedTriangles, "OK");
    }

    public static SocketPartOutcome failed(String machineId, String socketId, PartVisualKey key,
                                           String reasonCode) {
        if (reasonCode == null || reasonCode.trim().isEmpty()) {
            throw new IllegalArgumentException("reasonCode: failed outcome needs a non-blank reason code");
        }
        return new SocketPartOutcome(machineId, socketId, key, false, null, null, 0, reasonCode);
    }

    public String getMachineId() {
        return machineId;
    }

    public String getSocketId() {
        return socketId;
    }

    public PartVisualKey getKey() {
        return key;
    }

    public boolean isSuccess() {
        return success;
    }

    public String getModel() {
        return model;
    }

    public PartBand getBand() {
        return band;
    }

    public int getExpectedTriangles() {
        return expectedTriangles;
    }

    public String getReasonCode() {
        return reasonCode;
    }

    /** Canonical value identity of this outcome, independent of socket position and machine location. */
    public String outcomeIdentity() {
        String keyId = key == null ? null : key.getRegistryId();
        String keyVar = key == null ? null : key.getVariant();
        StringBuilder sb = new StringBuilder();
        sb.append(success ? "1" : "0").append(';');
        appendField(sb, model);
        appendField(sb, band == null ? null : band.name());
        sb.append(expectedTriangles).append(';');
        appendField(sb, reasonCode);
        appendField(sb, keyId);
        appendField(sb, keyVar);
        return sb.toString();
    }

    private static void appendField(StringBuilder sb, String value) {
        if (value == null) {
            sb.append("-1:");
        } else {
            sb.append(value.length()).append(':').append(value);
        }
    }
}
