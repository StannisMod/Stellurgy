package dev.stannismod.stellurgy.api.event;

import dev.stannismod.stellurgy.api.sensor.InstallationId;
import dev.stannismod.stellurgy.ship.decision.DecisionProcess;
import net.minecraftforge.fml.common.eventhandler.Event;
import java.util.Objects;

/** Provisional API: a server game-thread selection after the fact, never cancellable. */
public final class DecisionEvent extends Event {
    public final InstallationId observer;
    public final String driver;
    public final DecisionProcess.Audit audit;
    public DecisionEvent(InstallationId observer, String driver, DecisionProcess.Audit audit) {
        this.observer = Objects.requireNonNull(observer);
        this.driver = Objects.requireNonNull(driver);
        this.audit = Objects.requireNonNull(audit);
    }
}
