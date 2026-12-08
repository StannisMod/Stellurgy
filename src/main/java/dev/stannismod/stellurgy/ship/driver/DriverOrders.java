package dev.stannismod.stellurgy.ship.driver;

import dev.stannismod.stellurgy.ship.guidance.MotionIntent;

/** Restricted command capability: no world, target objects, raw pilot input or force writer. */
@FunctionalInterface
public interface DriverOrders {
    /** Admission is checked against the host's current physical state on every submission. */
    boolean issueMotion(MotionIntent intent);
}
