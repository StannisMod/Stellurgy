package dev.stannismod.stellurgy.ship.decision;

import net.minecraftforge.fml.common.eventhandler.Event;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** Authored order is the only priority. The external archetype format does not belong here. */
public final class DecisionLadder {
    public final List<Rung> rungs;
    public final int minimumIntervalTicks;
    public final int cadenceTicks;

    public DecisionLadder(List<Rung> rungs, int minimumIntervalTicks, int cadenceTicks) {
        if (minimumIntervalTicks < 2 || cadenceTicks < minimumIntervalTicks || rungs.isEmpty())
            throw new IllegalArgumentException("decisions need a non-per-tick interval, cadence and rungs");
        this.rungs = Collections.unmodifiableList(new ArrayList<>(rungs));
        for (Rung rung : this.rungs) Objects.requireNonNull(rung);
        this.minimumIntervalTicks = minimumIntervalTicks;
        this.cadenceTicks = cadenceTicks;
    }

    public boolean wakesFor(Event event) {
        for (Rung rung : rungs) for (DecisionPredicate predicate : rung.predicates)
            if (predicate.wakesFor(event)) return true;
        return false;
    }

    public long historyWindowTicks() {
        long window = 0;
        for (Rung rung : rungs) for (DecisionPredicate predicate : rung.predicates)
            window = Math.max(window, predicate.historyWindowTicks());
        return window;
    }

    public boolean usesHitHistory() {
        return rungs.stream().anyMatch(rung -> rung.predicates.stream().anyMatch(DecisionPredicate::usesHitHistory));
    }

    public net.minecraft.nbt.NBTTagCompound write() {
        net.minecraft.nbt.NBTTagCompound tag = new net.minecraft.nbt.NBTTagCompound();
        tag.setInteger("minimumIntervalTicks", minimumIntervalTicks);
        tag.setInteger("cadenceTicks", cadenceTicks);
        net.minecraft.nbt.NBTTagList rows = new net.minecraft.nbt.NBTTagList();
        for (Rung rung : rungs) {
            net.minecraft.nbt.NBTTagCompound row = new net.minecraft.nbt.NBTTagCompound();
            row.setString("label", rung.label);
            row.setTag("behaviour", rung.behaviour.write());
            net.minecraft.nbt.NBTTagList predicates = new net.minecraft.nbt.NBTTagList();
            for (DecisionPredicate predicate : rung.predicates) predicates.appendTag(predicate.write());
            row.setTag("predicates", predicates);
            rows.appendTag(row);
        }
        tag.setTag("rungs", rows);
        return tag;
    }

    /** Internal save representation. Malformed programs are refused, never replaced by another policy. */
    public static DecisionLadder read(net.minecraft.nbt.NBTTagCompound tag) {
        if (!tag.hasKey("rungs", 9) || !tag.hasKey("minimumIntervalTicks", 3) || !tag.hasKey("cadenceTicks", 3))
            throw new IllegalArgumentException("saved ladder lacks explicit rungs or timing");
        List<Rung> rungs = new ArrayList<>();
        net.minecraft.nbt.NBTTagList rows = tag.getTagList("rungs", 10);
        for (int i = 0; i < rows.tagCount(); i++) {
            net.minecraft.nbt.NBTTagCompound row = rows.getCompoundTagAt(i);
            if (!row.hasKey("predicates", 9) || !row.hasKey("behaviour", 10))
                throw new IllegalArgumentException("saved rung lacks explicit predicates or behaviour");
            List<DecisionPredicate> predicates = new ArrayList<>();
            net.minecraft.nbt.NBTTagList terms = row.getTagList("predicates", 10);
            for (int p = 0; p < terms.tagCount(); p++) predicates.add(DecisionPredicate.read(terms.getCompoundTagAt(p)));
            rungs.add(new Rung(row.getString("label"), predicates, DecisionBehaviour.read(row.getCompoundTag("behaviour"))));
        }
        return new DecisionLadder(rungs, tag.getInteger("minimumIntervalTicks"), tag.getInteger("cadenceTicks"));
    }

    public static final class Rung {
        public final String label;
        public final List<DecisionPredicate> predicates;
        public final DecisionBehaviour behaviour;
        public Rung(String label, List<DecisionPredicate> predicates, DecisionBehaviour behaviour) {
            if (label == null || label.isEmpty()) throw new IllegalArgumentException("rung needs an audit label");
            this.label = label;
            this.predicates = Collections.unmodifiableList(new ArrayList<>(predicates));
            for (DecisionPredicate predicate : this.predicates) Objects.requireNonNull(predicate);
            this.behaviour = Objects.requireNonNull(behaviour);
            if (behaviour.route != null && behaviour.route.target().tracksLiveSubject())
                throw new IllegalArgumentException("autonomous routes cannot follow a live subject");
        }
        boolean requiresContact() {
            return behaviour.requiresContact() || predicates.stream().anyMatch(DecisionPredicate::requiresContact);
        }
    }
}
