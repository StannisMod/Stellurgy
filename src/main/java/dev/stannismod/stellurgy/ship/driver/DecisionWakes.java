package dev.stannismod.stellurgy.ship.driver;

import dev.stannismod.stellurgy.api.sensor.InstallationId;
import net.minecraftforge.fml.common.eventhandler.Event;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Map;

/** Server-owned event routing. Hosts unregister on removal/unload, and worlds release their bindings. */
public final class DecisionWakes {
    private final Map<DecisionBrain, InstallationId> brains = new IdentityHashMap<>();
    public void bind(DecisionBrain brain, InstallationId observer) { brains.put(brain, observer); }
    public void unbind(DecisionBrain brain) { brains.remove(brain); }
    public void observe(InstallationId observer, Event event, long tick) {
        for (Map.Entry<DecisionBrain, InstallationId> entry : new ArrayList<>(brains.entrySet()))
            if (entry.getValue().equals(observer)) entry.getKey().observe(event, tick);
    }
    public void release(int dimension) { brains.entrySet().removeIf(entry -> entry.getValue().dimension == dimension); }
}
