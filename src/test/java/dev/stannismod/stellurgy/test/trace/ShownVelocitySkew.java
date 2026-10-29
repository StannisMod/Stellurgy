package dev.stannismod.stellurgy.test.trace;

import java.util.List;

/**
 * A vertical error in every craft's SHOWN velocity on this client while the window is open, added
 * where the interpolator answers it — see {@code MixinShownVelocitySkew}.
 *
 * <p>The shown velocity is the step the shown pose just took, and it differs from the craft's
 * DECLARED velocity whenever the interpolator is retiring a mispredicted pose. In play that is a few
 * ticks after a pose arrives wrong, and whether a given client tick falls inside them is not the
 * scenario's to decide. This holds the difference open for as long as the scenario needs it.</p>
 *
 * <p>Client thread only. Test source set: absent from a released jar.</p>
 */
public final class ShownVelocitySkew implements TraceWindow {

    private final int hundredthsPerTickY;

    private ShownVelocitySkew(int hundredthsPerTickY) {
        this.hundredthsPerTickY = hundredthsPerTickY;
    }

    /** Open a skew of {@code hundredthsPerTickY} hundredths of a block a tick, upward positive. */
    public static int open(int hundredthsPerTickY) {
        return SideTrace.client().open(new ShownVelocitySkew(hundredthsPerTickY));
    }

    /** End the window; answers the skew it held. */
    public static int close(int handle) {
        return SideTrace.client().close(handle, ShownVelocitySkew.class).hundredthsPerTickY;
    }

    /** The skew every open window adds, in blocks a tick; 0 when none is open. */
    public static double blocksPerTickY() {
        List<ShownVelocitySkew> open = SideTrace.client().windows(ShownVelocitySkew.class);
        int sum = 0;
        for (int i = 0; i < open.size(); i++) {
            sum += open.get(i).hundredthsPerTickY;
        }
        return sum / 100.0;
    }
}
