package dev.stannismod.stellurgy.ship.decision;

import dev.stannismod.stellurgy.api.sensor.PictureContact;
import net.minecraftforge.fml.common.eventhandler.Event;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/** Pure selector and bounded scheduler. Its only output capability accepts ordinary command sets. */
public final class DecisionProcess {
    public interface Commands { Admission issue(Selection selection); }
    public enum Wake { INITIAL, PREDICATE_EVENT, HOST_RESUMED, CADENCE }
    public enum Command { MOTION, WEAPONS, SENSORS, CLASSIFICATION }
    public enum Outcome { ADMITTED, PARTIAL, REFUSED, UNAVAILABLE, UNOBSERVED, STALE_OBSERVATION, NOT_DELEGATED }

    public static final class Admission {
        public final Map<Command, Outcome> outcomes;
        public Admission(Map<Command, Outcome> outcomes) {
            Map<Command, Outcome> copy = new EnumMap<>(Command.class);
            copy.putAll(outcomes);
            for (Outcome outcome : copy.values()) Objects.requireNonNull(outcome);
            this.outcomes = Collections.unmodifiableMap(copy);
        }
    }

    public static final class Attempt {
        public final int rung;
        public final String label;
        public final Optional<String> contact;
        public final List<DecisionPredicate.Reading> readings;
        public final boolean matched;
        private Attempt(int rung, String label, PictureContact contact, List<DecisionPredicate.Reading> readings, boolean requiresContact) {
            this.rung = rung;
            this.label = label;
            this.contact = contact == null ? Optional.empty() : Optional.of(contact.subjectId);
            this.readings = Collections.unmodifiableList(new ArrayList<>(readings));
            this.matched = (!requiresContact || contact != null) && readings.stream().allMatch(reading -> reading.matched);
        }
    }

    public static final class Selection {
        public final DecisionInput input;
        public final int rung;
        public final String label;
        public final DecisionBehaviour behaviour;
        public final Optional<PictureContact> contact;
        public final List<Attempt> attempts;
        private Selection(DecisionInput input, int rung, String label, DecisionBehaviour behaviour,
                          PictureContact contact, List<Attempt> attempts) {
            this.input = input;
            this.rung = rung;
            this.label = label;
            this.behaviour = behaviour;
            this.contact = Optional.ofNullable(contact);
            this.attempts = Collections.unmodifiableList(new ArrayList<>(attempts));
        }
    }

    public static final class Audit {
        public final DecisionInput input;
        /** Empty means NO_MATCH, never an implicit behaviour or a successful command. */
        public final Optional<Selection> selection;
        public final List<Attempt> attempts;
        public final Admission admission;
        public final boolean eventWake;
        public final java.util.Set<Wake> wakes;
        private Audit(DecisionInput input, Selection selection, List<Attempt> attempts,
                      Admission admission, java.util.Set<Wake> wakes) {
            this.input = input;
            this.selection = Optional.ofNullable(selection);
            this.attempts = Collections.unmodifiableList(new ArrayList<>(attempts));
            this.admission = admission;
            this.wakes = Collections.unmodifiableSet(java.util.EnumSet.copyOf(wakes));
            this.eventWake = wakes.contains(Wake.PREDICATE_EVENT);
        }
    }

    private final DecisionLadder ladder;
    private final Commands commands;
    private final Consumer<Audit> auditSink;
    private final long senderPhaseSeed;
    private boolean dirty = true;
    private boolean armed;
    private boolean initial = true;
    private long wakeAt = Long.MAX_VALUE;
    private final java.util.Set<Wake> pendingWakes = java.util.EnumSet.of(Wake.INITIAL);
    private long nextAllowed = Long.MIN_VALUE;
    private long nextCadence = Long.MIN_VALUE;
    private long lastInputTick = Long.MIN_VALUE;
    private long decisions;
    private Audit lastAudit;

    public DecisionProcess(DecisionLadder ladder, long senderPhaseSeed, Commands commands, Consumer<Audit> auditSink) {
        this.ladder = Objects.requireNonNull(ladder);
        this.senderPhaseSeed = senderPhaseSeed;
        this.commands = Objects.requireNonNull(commands);
        this.auditSink = Objects.requireNonNull(auditSink);
    }

    public void observe(Event event, long tick) {
        if (ladder.wakesFor(Objects.requireNonNull(event))) wake(Wake.PREDICATE_EVENT, tick);
    }

    /** Host availability is a structural gate, independent of any authored predicate. */
    public void resume(long tick) { wake(Wake.HOST_RESUMED, tick); }

    private void arm(long tick) {
        if (armed) return;
        armed = true;
        wakeAt = Math.addExact(tick, Math.floorMod(senderPhaseSeed, ladder.minimumIntervalTicks));
    }

    private void wake(Wake reason, long tick) {
        arm(tick);
        if (!dirty) wakeAt = Math.max(nextAllowed,
                Math.addExact(tick, Math.floorMod(senderPhaseSeed, ladder.minimumIntervalTicks)));
        dirty = true;
        pendingWakes.add(reason);
    }

    public boolean isDue(long tick) {
        arm(tick);
        return tick >= nextAllowed && (dirty && tick >= wakeAt || !initial && tick >= nextCadence);
    }

    /** Returns whether a selection was evaluated, not whether an order was admitted. */
    public boolean tick(DecisionInput input) {
        if (input.tick < lastInputTick) throw new IllegalArgumentException("decision clock moved backwards");
        lastInputTick = input.tick;
        if (!isDue(input.tick)) return false;
        java.util.Set<Wake> wakes = java.util.EnumSet.copyOf(pendingWakes);
        if (!initial && input.tick >= nextCadence) wakes.add(Wake.CADENCE);
        pendingWakes.clear();
        dirty = false;
        initial = false;
        nextAllowed = Math.addExact(input.tick, ladder.minimumIntervalTicks);
        nextCadence = Math.addExact(input.tick, ladder.cadenceTicks
                - Math.floorMod(input.tick - Math.floorMod(senderPhaseSeed, ladder.cadenceTicks), ladder.cadenceTicks));
        decisions++;
        List<PictureContact> contacts = new ArrayList<>(input.situation.contacts);
        contacts.sort(Comparator.comparingDouble((PictureContact c) -> c.track.getDistance())
                .thenComparing(c -> c.subjectId));
        List<Attempt> attempts = new ArrayList<>();
        Selection selected = null;
        for (int index = 0; index < ladder.rungs.size() && selected == null; index++) {
            DecisionLadder.Rung rung = ladder.rungs.get(index);
            if (!rung.requiresContact()) {
                Attempt attempt = attempt(input, index, rung, null);
                attempts.add(attempt);
                if (attempt.matched) selected = new Selection(input, index, rung.label, rung.behaviour, null, attempts);
            } else {
                if (contacts.isEmpty()) attempts.add(attempt(input, index, rung, null));
                for (PictureContact contact : contacts) {
                    Attempt attempt = attempt(input, index, rung, contact);
                    attempts.add(attempt);
                    if (attempt.matched) {
                        selected = new Selection(input, index, rung.label, rung.behaviour, contact, attempts);
                        break;
                    }
                }
            }
        }
        Admission admission = selected == null ? new Admission(Collections.emptyMap())
                : Objects.requireNonNull(commands.issue(selected));
        lastAudit = new Audit(input, selected, attempts, admission, wakes);
        auditSink.accept(lastAudit);
        return true;
    }

    private Attempt attempt(DecisionInput input, int index, DecisionLadder.Rung rung, PictureContact contact) {
        List<DecisionPredicate.Reading> readings = new ArrayList<>();
        for (DecisionPredicate predicate : rung.predicates) readings.add(predicate.read(input, contact));
        return new Attempt(index, rung.label, contact, readings, rung.requiresContact());
    }

    public long decisions() { return decisions; }
    public Optional<Audit> lastAudit() { return Optional.ofNullable(lastAudit); }
}
