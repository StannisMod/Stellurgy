package dev.stannismod.stellurgy.client.render.socket;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Immutable socket JSON fragment: one slot interface (`socket`) plus the detail part descriptors
 * (`parts`) bundled with it. A fragment never declares a host template or member cell; instance
 * sockets are derived from explicit caller-supplied instance identity, cell, anchor and forward.
 */
public final class SocketFragment {

    private final String name;
    private final SocketSpec socket;
    private final List<PartDescriptor> parts;

    SocketFragment(String name, SocketSpec socket, List<PartDescriptor> parts) {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("fragment: must be non-blank");
        }
        if (socket == null) {
            throw new IllegalArgumentException("socket: must be non-null");
        }
        if (parts == null) {
            throw new IllegalArgumentException("parts: must be non-null");
        }
        this.name = name;
        this.socket = socket;
        this.parts = Collections.unmodifiableList(new ArrayList<PartDescriptor>(parts));
    }

    public String getName() {
        return name;
    }

    public SocketSpec getSocket() {
        return socket;
    }

    public List<PartDescriptor> getParts() {
        return parts;
    }

    /**
     * Instantiates this slot interface at an explicit host anchor and cell. The fragment's local
     * `translation` is a parent-frame offset added to the cell-centred origin, so
     * `mapLocal(0.5,0.5,0.5)` equals `anchor + fragment.translation` for any orthonormal basis.
     */
    public SocketSpec instantiate(String instanceId, int[] instanceCell, double[] anchor,
                                  double[] forward) {
        if (instanceCell == null || instanceCell.length != 3) {
            throw new IllegalArgumentException("instanceCell: must be an integer triple of length 3");
        }
        if (!finiteTriple(anchor)) {
            throw new IllegalArgumentException("anchor: must be three finite doubles");
        }
        if (!finiteTriple(forward)) {
            throw new IllegalArgumentException("forward: must be three finite doubles");
        }
        double[] up = socket.getUp();
        double[] right = cross(up, forward);
        double[] localOffset = socket.getTranslation();
        double[] translation = new double[3];
        for (int i = 0; i < 3; i++) {
            translation[i] = anchor[i] - 0.5D * (right[i] + up[i] + forward[i]) + localOffset[i];
        }
        return new SocketSpec(instanceId, socket.getFrame().name(), instanceCell, translation,
                forward, up, socket.getSizeClass().name(), socket.getEnvelopeMin(),
                socket.getEnvelopeMax(), socket.getAcceptsVisualRoles());
    }

    private static boolean finiteTriple(double[] v) {
        if (v == null || v.length != 3) {
            return false;
        }
        for (int i = 0; i < 3; i++) {
            if (Double.isNaN(v[i]) || Double.isInfinite(v[i])) {
                return false;
            }
        }
        return true;
    }

    private static double[] cross(double[] a, double[] b) {
        return new double[]{
                a[1] * b[2] - a[2] * b[1],
                a[2] * b[0] - a[0] * b[2],
                a[0] * b[1] - a[1] * b[0]
        };
    }
}
