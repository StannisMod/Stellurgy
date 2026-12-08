package dev.stannismod.stellurgy.ship.decision;

import dev.stannismod.stellurgy.api.event.PictureEvent;
import dev.stannismod.stellurgy.api.event.ShipConditionEvent;
import dev.stannismod.stellurgy.api.sensor.ContactClass;
import dev.stannismod.stellurgy.api.sensor.PictureContact;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.fml.common.eventhandler.Event;
import java.util.Objects;
import java.util.OptionalDouble;

/** Closed data vocabulary: no arbitrary callback, identifier operand or live object can be authored. */
public final class DecisionPredicate {
    public enum Quantity { RANGE_BLOCKS, QUALITY, AGE_TICKS, CLOSING_BLOCKS_PER_TICK, CONTACT_COUNT, HITS_IN_WINDOW }
    public enum Comparison {
        LESS, AT_MOST, EQUAL, AT_LEAST, GREATER;
        boolean accepts(double value, double threshold) {
            switch (this) {
                case LESS: return value < threshold;
                case AT_MOST: return value <= threshold;
                case EQUAL: return value == threshold;
                case AT_LEAST: return value >= threshold;
                case GREATER: return value > threshold;
                default: throw new AssertionError(this);
            }
        }
    }
    private enum Kind { QUANTITY, CLASS, CONDITION, OBSERVED_ACT }
    private final Kind kind;
    private final Quantity quantity;
    private final Comparison comparison;
    private final double threshold;
    private final long windowTicks;
    private final ContactClass classification;
    private final ShipConditionEvent.Subsystem subsystem;
    private final ShipConditionEvent.Condition condition;

    private DecisionPredicate(Kind kind, Quantity quantity, Comparison comparison, double threshold,
                              long windowTicks, ContactClass classification,
                              ShipConditionEvent.Subsystem subsystem, ShipConditionEvent.Condition condition) {
        this.kind = kind;
        this.quantity = quantity;
        this.comparison = comparison;
        this.threshold = threshold;
        this.windowTicks = windowTicks;
        this.classification = classification;
        this.subsystem = subsystem;
        this.condition = condition;
    }

    public static DecisionPredicate measured(Quantity quantity, Comparison comparison, double threshold) {
        if (!Double.isFinite(threshold) || quantity == Quantity.HITS_IN_WINDOW)
            throw new IllegalArgumentException("a finite threshold and an explicit hit window are required");
        return new DecisionPredicate(Kind.QUANTITY, Objects.requireNonNull(quantity),
                Objects.requireNonNull(comparison), threshold, 0, null, null, null);
    }

    public static DecisionPredicate hitsInWindow(Comparison comparison, int count, long windowTicks) {
        if (count < 0 || windowTicks < 0) throw new IllegalArgumentException("negative hit history bound");
        return new DecisionPredicate(Kind.QUANTITY, Quantity.HITS_IN_WINDOW,
                Objects.requireNonNull(comparison), count, windowTicks, null, null, null);
    }

    public static DecisionPredicate contactClass(ContactClass classification) {
        return new DecisionPredicate(Kind.CLASS, null, null, 0, 0,
                Objects.requireNonNull(classification), null, null);
    }

    public static DecisionPredicate subsystem(ShipConditionEvent.Subsystem subsystem,
                                               ShipConditionEvent.Condition condition) {
        return new DecisionPredicate(Kind.CONDITION, null, null, 0, 0, null,
                Objects.requireNonNull(subsystem), Objects.requireNonNull(condition));
    }

    public static DecisionPredicate observedAct() {
        return new DecisionPredicate(Kind.OBSERVED_ACT, null, null, 0, 0, null, null, null);
    }

    public boolean requiresContact() {
        return kind == Kind.CLASS || kind == Kind.OBSERVED_ACT || kind == Kind.QUANTITY
                && quantity != Quantity.CONTACT_COUNT && quantity != Quantity.HITS_IN_WINDOW;
    }

    /** Dependencies are owned by the same vocabulary item that reads the corresponding fact. */
    public boolean wakesFor(Event event) {
        if (kind == Kind.CONDITION) {
            return event instanceof ShipConditionEvent.SubsystemChanged
                    && ((ShipConditionEvent.SubsystemChanged) event).subsystem == subsystem
                    || event instanceof ShipConditionEvent.PartsChanged
                    && ((ShipConditionEvent.PartsChanged) event).subsystem == subsystem;
        }
        if (quantity == Quantity.HITS_IN_WINDOW) return event instanceof ShipConditionEvent.HitTaken;
        return event instanceof PictureEvent;
    }

    public long historyWindowTicks() { return quantity == Quantity.HITS_IN_WINDOW ? windowTicks : 0; }
    public boolean usesHitHistory() { return quantity == Quantity.HITS_IN_WINDOW; }

    public java.util.Optional<ShipConditionEvent.Subsystem> conditionSubsystem() {
        return kind == Kind.CONDITION ? java.util.Optional.of(subsystem) : java.util.Optional.empty();
    }

    net.minecraft.nbt.NBTTagCompound write() {
        net.minecraft.nbt.NBTTagCompound tag = new net.minecraft.nbt.NBTTagCompound();
        tag.setString("kind", kind.name());
        if (kind == Kind.QUANTITY) {
            tag.setString("quantity", quantity.name());
            tag.setString("comparison", comparison.name());
            tag.setDouble("threshold", threshold);
            tag.setLong("windowTicks", windowTicks);
        } else if (kind == Kind.CLASS) tag.setString("class", classification.name());
        else if (kind == Kind.CONDITION) {
            tag.setString("subsystem", subsystem.name());
            tag.setString("condition", condition.name());
        }
        return tag;
    }

    static DecisionPredicate read(net.minecraft.nbt.NBTTagCompound tag) {
        switch (Kind.valueOf(tag.getString("kind"))) {
            case CLASS: return contactClass(ContactClass.valueOf(tag.getString("class")));
            case CONDITION: return subsystem(ShipConditionEvent.Subsystem.valueOf(tag.getString("subsystem")),
                    ShipConditionEvent.Condition.valueOf(tag.getString("condition")));
            case OBSERVED_ACT: return observedAct();
            case QUANTITY:
                if (!tag.hasKey("threshold", 6) || !tag.hasKey("windowTicks", 4))
                    throw new IllegalArgumentException("saved quantity lacks explicit threshold or window");
                Quantity quantity = Quantity.valueOf(tag.getString("quantity"));
                Comparison comparison = Comparison.valueOf(tag.getString("comparison"));
                double threshold = tag.getDouble("threshold");
                if (quantity == Quantity.HITS_IN_WINDOW && (!Double.isFinite(threshold)
                        || threshold != Math.rint(threshold) || threshold < 0 || threshold > Integer.MAX_VALUE))
                    throw new IllegalArgumentException("saved hit threshold must be a nonnegative integer");
                return quantity == Quantity.HITS_IN_WINDOW ? hitsInWindow(comparison,
                        (int) tag.getDouble("threshold"), tag.getLong("windowTicks"))
                        : measured(quantity, comparison, tag.getDouble("threshold"));
            default: throw new IllegalArgumentException("unknown predicate");
        }
    }

    public Reading read(DecisionInput input, PictureContact contact) {
        if (requiresContact() && contact == null) return new Reading(toString(), "unobserved", false);
        if (kind == Kind.CLASS) return new Reading(toString(), contact.classification.name(), contact.classification == classification);
        if (kind == Kind.OBSERVED_ACT) return new Reading(toString(), Boolean.toString(contact.actObserved), contact.actObserved);
        if (kind == Kind.CONDITION) {
            ShipConditionEvent.Condition held = input.situation.subsystems.get(subsystem);
            return new Reading(toString(), held == null ? "unobserved" : held.name(), held == condition);
        }
        if (quantity == Quantity.HITS_IN_WINDOW) {
            long observed = input.hitTicks.stream().filter(t -> t <= input.tick && input.tick - t <= windowTicks).count();
            boolean complete = input.historyObservedSince.isPresent()
                    && input.tick >= input.historyObservedSince.getAsLong()
                    && input.tick - input.historyObservedSince.getAsLong() >= windowTicks;
            boolean matched = comparison.accepts(observed, threshold)
                    && (complete || comparison == Comparison.AT_LEAST || comparison == Comparison.GREATER);
            return new Reading(toString(), complete ? Long.toString(observed) : "at least " + observed + "; incomplete window", matched);
        }
        OptionalDouble value = number(input, contact);
        return new Reading(toString(), value.isPresent() ? Double.toString(value.getAsDouble()) : "unobserved",
                value.isPresent() && comparison.accepts(value.getAsDouble(), threshold));
    }

    private OptionalDouble number(DecisionInput input, PictureContact contact) {
        double value;
        switch (quantity) {
            case RANGE_BLOCKS: value = contact.track.getDistance(); break;
            case QUALITY: value = contact.track.getQuality(); break;
            case AGE_TICKS: value = input.tick - contact.observedTick; break;
            case CONTACT_COUNT: value = input.situation.contacts.size(); break;
            case CLOSING_BLOCKS_PER_TICK:
                Vec3d toward = contact.track.getPosition().subtract(input.ownPosition);
                double distance = toward.lengthVector();
                if (!(distance > 0)) return OptionalDouble.empty();
                value = input.ownVelocity.subtract(contact.track.getVelocity()).dotProduct(toward.scale(1.0 / distance));
                break;
            default: throw new AssertionError(quantity);
        }
        return Double.isFinite(value) && (quantity != Quantity.AGE_TICKS || value >= 0)
                ? OptionalDouble.of(value) : OptionalDouble.empty();
    }

    @Override public String toString() {
        switch (kind) {
            case CLASS: return "class = " + classification;
            case CONDITION: return subsystem + " = " + condition;
            case OBSERVED_ACT: return "observed act";
            case QUANTITY: return quantity + " " + comparison + " " + threshold
                    + (quantity == Quantity.HITS_IN_WINDOW ? " within " + windowTicks + " ticks" : "");
            default: throw new AssertionError(kind);
        }
    }

    public static final class Reading {
        public final String predicate;
        public final String observed;
        public final boolean matched;
        private Reading(String predicate, String observed, boolean matched) {
            this.predicate = predicate;
            this.observed = observed;
            this.matched = matched;
        }
    }
}
