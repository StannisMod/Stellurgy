package dev.stannismod.stellurgy.test.trace;

import net.minecraft.util.math.Vec3d;

/** Test-only access to forge one immutable packet declaration, never the body's position. */
public interface VehicleClaimMutation {
    void stellurgyTest$replaceDeckPoint(Vec3d point);
}
