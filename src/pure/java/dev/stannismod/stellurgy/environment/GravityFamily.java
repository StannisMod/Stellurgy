package dev.stannismod.stellurgy.environment;

import org.joml.Matrix3d;
import org.joml.Matrix3dc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The gravity about one body: its own pull plus every companion the provider chain named, summed as
 * point masses. What it answers at a point is the environment sample's gravity pair — the net
 * gravitational acceleration (vector, m/s²) and the 3×3 tidal tensor (s⁻²), both in the inertial
 * body-centred frame the sample is asked in, never the co-rotating effective potential: the net
 * resultant is what the saddle's low common-mode force is, and the differential observable is
 * frame-independent in the Newtonian limit anyway.
 *
 * <p>The body itself is not a companion: it stands at the frame's origin by construction and never
 * moves in it, so its mu is the family's own and its position is the zero vector. A companion at
 * the origin is legal — its pull then adds to the body's own, which is what a barycentred pair
 * actually does. A query, never a store: nothing here ticks, and positions are read through each
 * companion's law at the asked tick. Immutable.</p>
 */
public final class GravityFamily {

    private final double ownMuM3S2;
    private final List<GravityCompanion> companions;

    private GravityFamily(double ownMuM3S2, List<GravityCompanion> companions) {
        this.ownMuM3S2 = ownMuM3S2;
        this.companions = companions;
    }

    /**
     * The gravity family of a body of gravitational parameter {@code ownMuM3S2} (m³/s², positive)
     * and the companions {@code companions} name. A body whose mass nobody stated has no family —
     * the wiring refuses such a body long before this, and a stand-in mass here would put a
     * well-formed boundary where the honest answer is absence.
     */
    public static GravityFamily of(double ownMuM3S2, List<GravityCompanion> companions) {
        if (!(ownMuM3S2 > 0d)) {
            throw new IllegalArgumentException("the body's own mu must be positive, not " + ownMuM3S2);
        }
        List<GravityCompanion> named = new ArrayList<>();
        for (GravityCompanion companion : companions) {
            if (companion == null) {
                throw new IllegalArgumentException("a null companion is not a named mass");
            }
            named.add(companion);
        }
        return new GravityFamily(ownMuM3S2, Collections.unmodifiableList(named));
    }

    /**
     * The gravity at {@code position} (metres from the body's centre, the frame the sample is asked
     * in) at {@code tick}: every named mass's pull summed.
     */
    public LocalGravity at(Vector3dc position, long tick) {
        Vector3d acceleration = new Vector3d();
        Matrix3d tidal = new Matrix3d().zero();
        accumulate(ownMuM3S2, position, acceleration, tidal);
        for (GravityCompanion companion : companions) {
            // The separation points from the mass to the sample point; both the pull and the tidal
            // terms below read it in that direction, so a companion behind the body pulls the same
            // way it does in the sky.
            accumulate(companion.mu(), new Vector3d(position).sub(companion.positionAt(tick)),
                    acceleration, tidal);
        }
        return LocalGravity.of(acceleration, tidal);
    }

    /**
     * One point mass's contribution, {@code separation} being the sample point minus the mass's
     * position: the pull {@code −mu·d/r³} toward the mass, and the tidal tensor
     * {@code mu·(3·d̂d̂ᵀ − I)/r³} — the gradient of that pull, whose trace is zero as Newtonian
     * gravity's divergence demands.
     */
    private static void accumulate(double mu, Vector3dc separation, Vector3d acceleration, Matrix3d tidal) {
        double r2 = separation.lengthSquared();
        if (!(r2 > 0d)) {
            throw new IllegalArgumentException("the sample point sits at a named mass's centre, "
                    + "where its field is not a number");
        }
        double r = Math.sqrt(r2);
        double overR3 = mu / (r2 * r);
        acceleration.fma(-overR3, separation);
        double overR5 = overR3 / r2;
        double x = separation.x();
        double y = separation.y();
        double z = separation.z();
        tidal.m00 += 3d * overR5 * x * x - overR3;
        tidal.m11 += 3d * overR5 * y * y - overR3;
        tidal.m22 += 3d * overR5 * z * z - overR3;
        // JOML stores both triangles separately; the tensor is symmetric, so both are written.
        tidal.m01 += 3d * overR5 * x * y;
        tidal.m10 = tidal.m01;
        tidal.m02 += 3d * overR5 * x * z;
        tidal.m20 = tidal.m02;
        tidal.m12 += 3d * overR5 * y * z;
        tidal.m21 = tidal.m12;
    }
}
