package dev.stannismod.stellurgy.environment;

import org.joml.Matrix3d;
import org.joml.Matrix3dc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * The gravity family at one point: the net gravitational acceleration and the tidal tensor, in the
 * frame the sample was asked in, all SI. Immutable.
 *
 * <p>The two magnitudes are derived on read and never stored — they are descriptors of the sample
 * (the net pull's magnitude |g| and the tidal-gradient magnitude, the Frobenius norm of the tensor),
 * so a consumer reading them pays one square root and no state exists for them to go stale in.</p>
 */
public final class LocalGravity {

    private final Vector3d acceleration;
    private final Matrix3d tidal;

    private LocalGravity(Vector3d acceleration, Matrix3d tidal) {
        this.acceleration = acceleration;
        this.tidal = tidal;
    }

    static LocalGravity of(Vector3dc acceleration, Matrix3dc tidal) {
        return new LocalGravity(new Vector3d(acceleration), new Matrix3d(tidal));
    }

    /** The net gravitational acceleration here, m/s², in the frame the sample was asked in. */
    public Vector3dc acceleration() {
        return new Vector3d(acceleration);
    }

    /**
     * The gravitational tidal tensor here, s⁻², same frame: the gradient of the net acceleration,
     * symmetric with zero trace. A structure of extent {@code h} feels, relative to its centre, the
     * acceleration {@code T·h} — the differential a gradiometer reads over its baseline.
     */
    public Matrix3dc tidalTensor() {
        return new Matrix3d(tidal);
    }

    /** |g| here, m/s² — the net pull's magnitude, derived from the stored acceleration. */
    public double accelerationMagnitude() {
        return acceleration.length();
    }

    /**
     * The tidal-gradient magnitude here, s⁻² — the Frobenius norm of the tidal tensor, the
     * rotation-invariant reading of how hard the field differentiates across a structure. About a
     * single mass on its axis the tensor is {@code diag(2s, −s, −s)} and this is {@code |s|·√6}.
     */
    public double tidalGradientMagnitude() {
        return Math.sqrt(tidal.m00 * tidal.m00 + tidal.m11 * tidal.m11 + tidal.m22 * tidal.m22
                + 2d * (tidal.m01 * tidal.m01 + tidal.m02 * tidal.m02 + tidal.m12 * tidal.m12));
    }
}
