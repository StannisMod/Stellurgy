package dev.stannismod.stellurgy.gravity;

import net.minecraft.util.math.Vec3d;

/** The resultant of several gravity fields at one point. */
public final class GravityField {

    private GravityField() {}

    /**
     * The body force at {@code p}, in g, on the axes of the frame every source and {@code p} are given in:
     * the sum of each source's force weighted by its coverage there. Forces add; none overrides another
     * (system doc gravity-field, INV-GRV-03).
     */
    public static Vec3d resultant(Iterable<GravitySource> sources, Vec3d p) {
        double x = 0, y = 0, z = 0;
        for (GravitySource source : sources) {
            Vec3d c = source.contribution(p);
            x += c.x;
            y += c.y;
            z += c.z;
        }
        return new Vec3d(x, y, z);
    }
}
