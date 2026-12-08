package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.ship.guidance.MotionIntent;
import dev.stannismod.stellurgy.test.trace.DriverPortFixture;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.tile.multiblock.TileShipAiCore;
import net.minecraft.world.WorldServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/** World-owned fixture state; no state survives this world's lifetime. Absent from e2e children. */
@Mixin(WorldServer.class)
public abstract class MixinDriverPortFixtureWorld implements DriverPortFixture {
    @Unique private final Map<String, Held> stellurgyTest$heldPorts = new LinkedHashMap<>();

    @Override
    public void stellurgyTest$retainPort(String handle, TileShipAiCore host, MotionIntent input) {
        stellurgyTest$heldPorts.put(handle, new Held(host, input));
    }

    @Override
    public void stellurgyTest$forgetPort(String handle) {
        stellurgyTest$heldPorts.remove(handle);
    }

    @Override
    public void stellurgyTest$useRetainedPorts() {
        WorldServer world = (WorldServer) (Object) this;
        TestTrace.instrumentHere("driver_port_fixture");
        if (stellurgyTest$heldPorts.isEmpty()) {
            TestTrace.recordServer("driver_port_fixture_empty", "\"pending\":0");
        }
        Iterator<Map.Entry<String, Held>> pending = stellurgyTest$heldPorts.entrySet().iterator();
        while (pending.hasNext()) {
            Map.Entry<String, Held> request = pending.next();
            Held held = request.getValue();
            boolean current = world.isBlockLoaded(held.host.getPos())
                    && world.getTileEntity(held.host.getPos()) == held.host;
            boolean invalid = held.host.isInvalid(), complete = held.host.isComplete();
            // The addon client holds only this published command capability for its action.
            boolean admitted = held.port.issueMotion(held.input);
            com.google.gson.JsonObject reading = new com.google.gson.JsonObject();
            reading.addProperty("handle", request.getKey());
            reading.addProperty("currentInstance", current);
            reading.addProperty("invalid", invalid);
            reading.addProperty("complete", complete);
            reading.addProperty("admitted", admitted);
            pending.remove();
            String json = reading.toString();
            TestTrace.recordServer("driver_retained_order", json.substring(1, json.length() - 1));
        }
    }
}
