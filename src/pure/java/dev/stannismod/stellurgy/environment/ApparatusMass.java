package dev.stannismod.stellurgy.environment;

import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * One point-like component of the apparatus's own mass, stated as a mass and an offset from the
 * sample point (the reading's position, the instrument's centre), metres in the frame the reading
 * is asked in. Immutable.
 *
 * <p>These masses are the matter systematic of a differential reading (C33's DIFF-6): their
 * classical tidal projection along the reading axis is a term the reduction must subtract, and
 * it is not small — a point-like 1 kg component 1 m from the sample point contributes an axial
 * gradient of 2G·m/d³ = 1.33e-10 s⁻², four hundred times the one-hour floor, while 1 mm of
 * motion along the separation changes it by 6G·m·δ/d⁴ = 4.00e-13 s⁻² — the one-hour signal scale
 * itself. The masses and their positions are the caller's statement of the apparatus; whatever
 * is not stated is not modelled.</p>
 */
public final class ApparatusMass {

    private final double massKg;
    private final Vector3d offsetM;

    private ApparatusMass(double massKg, Vector3d offsetM) {
        this.massKg = massKg;
        this.offsetM = offsetM;
    }

    /**
     * A component stated by its mass and its offset from the sample point.
     *
     * @param massKg  the component's mass, kilograms; must be positive
     * @param offsetM the component's position relative to the sample point, metres; must be
     *                nonzero — a component exactly at the sample point has no finite gradient to
     *                state, and the point-mass model refuses it rather than invent one
     */
    public static ApparatusMass of(double massKg, Vector3dc offsetM) {
        if (!(massKg > 0d) || offsetM == null || offsetM.lengthSquared() == 0d) {
            throw new IllegalArgumentException(
                    "an apparatus component needs a positive mass and a nonzero offset from the sample point");
        }
        return new ApparatusMass(massKg, new Vector3d(offsetM));
    }

    /** The component's mass, kilograms. */
    public double massKg() {
        return massKg;
    }

    /** The component's offset from the sample point, metres, in the frame the reading is asked in. */
    public Vector3dc offsetM() {
        return new Vector3d(offsetM);
    }
}
