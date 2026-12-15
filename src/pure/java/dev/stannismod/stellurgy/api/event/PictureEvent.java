package dev.stannismod.stellurgy.api.event;

import dev.stannismod.stellurgy.api.sensor.ContactClass;
import dev.stannismod.stellurgy.api.sensor.InstallationId;
import dev.stannismod.stellurgy.api.sensor.PictureContact;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.fml.common.eventhandler.Event;

/**
 * Provisional pre-release API. Server game-thread edges, after the fact, never cancellable.
 * Concrete because Forge EventBus.java:130 instantiates the subscribed event type during registration.
 */
public class PictureEvent extends Event {
    public enum Cause {CREDENTIAL, ACT, KNOWLEDGE, ARCHETYPE_RULE, PLAYER_ORDER}

    public enum Act {HIT_TAKEN, ROUND_LAUNCHED}

    public final InstallationId observer;

    protected PictureEvent(InstallationId observer) {
        this.observer = observer;
    }

    public static final class ContactAppeared extends PictureEvent {
        public final PictureContact contact;

        public ContactAppeared(InstallationId observer, PictureContact contact) {
            super(observer);
            this.contact = contact;
        }
    }

    /**
     * Loss states no cause: the observer cannot tell destruction from disappearance.
     */
    public static final class ContactLost extends PictureEvent {
        public final PictureContact last;

        public ContactLost(InstallationId observer, PictureContact last) {
            super(observer);
            this.last = last;
        }
    }

    /** A new held measurement, including refreshes of range/quality without a class transition. */
    public static final class MeasurementChanged extends PictureEvent {
        public final PictureContact previous;
        public final PictureContact current;
        public MeasurementChanged(InstallationId observer, PictureContact previous, PictureContact current) {
            super(observer);
            this.previous = previous;
            this.current = current;
        }
    }

    public static final class ClassChanged extends PictureEvent {
        public final String subject;
        public final ContactClass from;
        public final ContactClass to;
        public final Cause cause;

        public ClassChanged(InstallationId observer, String subject, ContactClass from,
                            ContactClass to, Cause cause) {
            super(observer);
            this.subject = subject;
            this.from = from;
            this.to = to;
            this.cause = cause;
        }
    }

    public static final class ActObserved extends PictureEvent {
        /**
         * Null means that geometry could not attribute the act to exactly one held subject.
         */
        public final String subject;
        public final Act kind;
        public final Vec3d point;
        public final double energy;

        public ActObserved(InstallationId observer, String subject, Act kind, Vec3d point,
                           double energy) {
            super(observer);
            this.subject = subject;
            this.kind = kind;
            this.point = point;
            this.energy = energy;
        }
    }
}
