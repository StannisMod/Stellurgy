package dev.stannismod.stellurgy.test.trace;

import dev.stannismod.stellurgy.ship.driver.DriverOrders;
import dev.stannismod.stellurgy.ship.guidance.MotionIntent;
import dev.stannismod.stellurgy.tile.multiblock.TileShipAiCore;

/** Mechanics-only addon client: stage a published port, exercise it through a real item-use packet. */
public interface DriverPortFixture {
    void stellurgyTest$retainPort(String handle, TileShipAiCore host, MotionIntent input);
    void stellurgyTest$forgetPort(String handle);
    void stellurgyTest$useRetainedPorts();

    final class Held {
        public final TileShipAiCore host;
        public final DriverOrders port;
        public final MotionIntent input;

        public Held(TileShipAiCore host, MotionIntent input) {
            this.host = host;
            this.port = host.orders();
            this.input = input;
        }
    }
}
