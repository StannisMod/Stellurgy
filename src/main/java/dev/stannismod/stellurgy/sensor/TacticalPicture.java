package dev.stannismod.stellurgy.sensor;

import dev.stannismod.stellurgy.api.event.ContactKnowledgeEvent;
import dev.stannismod.stellurgy.api.event.PictureEvent;
import dev.stannismod.stellurgy.api.sensor.*;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.fml.common.eventhandler.Event;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import java.util.*;
import java.util.function.Consumer;

/**
 * The installation's own information boundary: measurements in, immutable contacts and edges out.
 * No world, target object, faction or owner is available to its classification rules.
 */
public final class TacticalPicture {
    private final InstallationId observer;
    private final Consumer<Event> events;
    private final Runnable memoryChanged;
    private final Map<String, Source> sources = new TreeMap<>();
    private final Map<String, Memory> memories = new TreeMap<>();
    private final Map<String, PictureContact> held = new TreeMap<>();
    private ContactTolerance tolerance;
    private long toleranceStamp = Long.MIN_VALUE;
    private long lastTick;
    private final Map<dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem,
            dev.stannismod.stellurgy.api.event.ShipConditionEvent.Condition> ownConditions =
            new EnumMap<>(dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem.class);
    private OptionalDouble ownStrength = OptionalDouble.empty();

    void updateOwnState(Map<dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem,
            dev.stannismod.stellurgy.api.event.ShipConditionEvent.Condition> conditions, double strength) {
        ownConditions.clear();
        ownConditions.putAll(conditions);
        ownStrength = OptionalDouble.of(strength);
    }

    public TacticalSituation situation() {
        return new TacticalSituation(snapshot(), ownConditions, ownStrength);
    }

    public TacticalPicture(InstallationId observer, ContactTolerance tolerance, Consumer<Event> events,
                           Runnable memoryChanged) {
        this.observer = Objects.requireNonNull(observer);
        this.tolerance = Objects.requireNonNull(tolerance);
        this.events = Objects.requireNonNull(events);
        this.memoryChanged = Objects.requireNonNull(memoryChanged);
    }

    /**
     * Replace ONE sensor's sweep. Other sensors keep their independent hold periods.
     */
    public void publishCurrent(String source, List<ContactObservation> observations, long tick, int holdTicks) {
        publishRecorded(source, observations, tick, tick + Math.max(0, holdTicks), tick);
    }

    /**
     * Transfer a live sensor's retained read without refreshing the measurement or its lease.
     */
    public void publishRecorded(String source, List<ContactObservation> observations, long observedTick,
                                long expiryTick, long currentTick) {
        advance(currentTick);
        if (expiryTick < currentTick) {
            sources.remove(source);
        } else {
            sources.put(source, new Source(observations, observedTick, expiryTick));
        }
        reconcile(currentTick, PictureEvent.Cause.CREDENTIAL);
    }

    public void removeSource(String source, long tick) {
        advance(tick);
        sources.remove(source);
        reconcile(tick, PictureEvent.Cause.CREDENTIAL);
    }

    public void dropSources(long tick) {
        advance(tick);
        sources.clear();
        reconcile(tick, PictureEvent.Cause.CREDENTIAL);
    }

    /**
     * Expire abandoned sources and forgive damage without inventing new observations.
     */
    public void advance(long tick) {
        if (tick < lastTick) {
            throw new IllegalArgumentException("picture clock moved backwards");
        }
        if (tick == lastTick) {
            return;
        }
        long elapsed = tick - lastTick;
        boolean changed = false;
        for (Memory memory : memories.values()) {
            double before = memory.damage;
            memory.damage = Math.max(0.0D, memory.damage
                    - elapsed * tolerance.forgivenessFractionPerTick);
            changed |= memory.damage != before;
        }
        if (changed) {
            memoryChanged.run();
        }
        lastTick = tick;
        boolean expired = sources.values().removeIf(source -> tick > source.expiry);
        if (changed || expired) {
            reconcile(tick, PictureEvent.Cause.ARCHETYPE_RULE);
        }
    }

    public void setTolerance(ContactTolerance tolerance, long tick) {
        advance(tick);
        this.tolerance = Objects.requireNonNull(tolerance);
        toleranceStamp = tick;
        memoryChanged.run();
        reconcile(tick, PictureEvent.Cause.ARCHETYPE_RULE);
    }

    public void adoptTolerance(ContactTolerance tolerance, long stamp, long tick) {
        if (stamp > toleranceStamp) {
            setTolerance(tolerance, tick);
            toleranceStamp = stamp;
        }
    }

    public ContactTolerance tolerance() {
        return tolerance;
    }

    public long toleranceStamp() {
        return toleranceStamp;
    }

    /**
     * Forget remembered acts and received knowledge; fresh measurements and credentials remain.
     */
    public void resetMemory(long tick) {
        advance(tick);
        memories.clear();
        memoryChanged.run();
        reconcile(tick, PictureEvent.Cause.ARCHETYPE_RULE);
    }

    public List<PictureContact> snapshot() {
        return Collections.unmodifiableList(new ArrayList<>(held.values()));
    }

    /**
     * A launch is observed only from a held extent and along a ray crossing our own extent.
     */
    public void observeLaunch(Vec3d launchOrigin, Vec3d velocity, AxisAlignedBB ownExtent,
                              double energy, long tick) {
        advance(tick);
        if (contains(ownExtent, launchOrigin) || velocity.lengthSquared() == 0.0D) {
            return;
        }
        boolean seen = held.values().stream().anyMatch(contact ->
                contains(contact.track.getExtent(), launchOrigin));
        Vec3d centre = new Vec3d((ownExtent.minX + ownExtent.maxX) * 0.5D,
                (ownExtent.minY + ownExtent.maxY) * 0.5D, (ownExtent.minZ + ownExtent.maxZ) * 0.5D);
        double diagonal = new Vec3d(ownExtent.maxX - ownExtent.minX, ownExtent.maxY - ownExtent.minY,
                ownExtent.maxZ - ownExtent.minZ).lengthVector();
        Vec3d end = launchOrigin.add(velocity.normalize().scale(centre.distanceTo(launchOrigin) + diagonal));
        if (seen && ownExtent.calculateIntercept(launchOrigin, end) != null) {
            observe(PictureEvent.Act.ROUND_LAUNCHED, launchOrigin, launchOrigin, energy, 0.0D, 0, tick);
        }
    }

    /**
     * Attribute only by a unique measured hull extent containing the launch origin. Overlapping
     * extents are ambiguous; an entity held only as a point cannot prove a muzzle was inside it.
     */
    public void observe(PictureEvent.Act kind, Vec3d launchOrigin, Vec3d point, double energy,
                        double damageFraction, int subsystemsLost, long tick) {
        advance(tick);
        String subject = null;
        for (PictureContact contact : held.values()) {
            AxisAlignedBB extent = contact.track.getExtent();
            if (contains(extent, launchOrigin)) {
                if (subject != null) {
                    subject = null;
                    break;
                }
                subject = contact.subjectId;
            }
        }
        if (subject == null) {
            events.accept(new PictureEvent.ActObserved(observer, null, kind, point, energy));
            return;
        }
        Memory memory = memories.get(subject);
        ContactClass beforeAct = held.get(subject).classification;
        memory.damage += Math.max(0.0D, damageFraction);
        if (subsystemsLost > 0) {
            ContactClass damaged = classify(memory.measuredClass, memory);
            int rank = damaged == ContactClass.RED ? 2 : damaged == ContactClass.YELLOW ? 1 : 0;
            memory.lossRank = Math.min(2, rank + subsystemsLost);
        }
        memory.acted = true;
        memoryChanged.run();
        if (kind == PictureEvent.Act.ROUND_LAUNCHED && beforeAct != ContactClass.GREEN) {
            memory.unfriendlyLaunch = true;
        }
        PictureContact atAct = new PictureContact(held.get(subject).track,
                classify(memory.measuredClass, memory), held.get(subject).observedTick, true, memory.damage);
        events.accept(new PictureEvent.ActObserved(observer, subject, kind, point, energy));
        reconcile(tick, PictureEvent.Cause.ACT);
        askKnowledge(subject, atAct);
        reconcile(tick, PictureEvent.Cause.KNOWLEDGE);
    }

    private boolean contains(AxisAlignedBB extent, Vec3d point) {
        return extent != null && point != null && point.x >= extent.minX && point.x <= extent.maxX
                && point.y >= extent.minY && point.y <= extent.maxY
                && point.z >= extent.minZ && point.z <= extent.maxZ;
    }

    private void askKnowledge(String subject, PictureContact snapshot) {
        ContactKnowledgeEvent event = new ContactKnowledgeEvent(observer, snapshot);
        events.accept(event);
        if (!event.contributions().isEmpty()) {
            Memory memory = memories.computeIfAbsent(subject, key -> new Memory());
            event.contributions().forEach((source, knowledge) -> memory.knowledge.put(source,
                    EnumSet.of(knowledge)));
            if (held.containsKey(subject)) {
                applyKnowledge(memory.measuredClass, memory);
            }
            memoryChanged.run();
        }
    }

    private void reconcile(long tick, PictureEvent.Cause cause) {
        Map<String, ContactObservation> observations = new TreeMap<>();
        Map<String, Long> observedAt = new HashMap<>();
        Map<String, Map<String, CredentialRead>> credentials = new HashMap<>();
        for (Source source : sources.values()) {
            for (ContactObservation observation : source.observations) {
                String subject = observation.track.getContactKey();
                if (observation.credential != ContactObservation.Credential.UNMEASURED) {
                    Map<String, CredentialRead> contexts = credentials.computeIfAbsent(subject, key -> new HashMap<>());
                    CredentialRead previousRead = contexts.get(observation.credentialContext);
                    if (previousRead == null || source.tick > previousRead.tick
                            || source.tick == previousRead.tick && observation.credential == ContactObservation.Credential.MATCHED) {
                        contexts.put(observation.credentialContext, new CredentialRead(observation.credential, source.tick));
                    }
                }
                ContactObservation previous = observations.get(subject);
                if (previous == null || source.tick > observedAt.get(subject)
                        || (source.tick == observedAt.get(subject)
                        && observation.track.getQuality() > previous.track.getQuality())) {
                    observations.put(subject, observation);
                    observedAt.put(subject, source.tick);
                }
            }
        }
        for (String subject : new ArrayList<>(held.keySet())) {
            if (!observations.containsKey(subject)) {
                events.accept(new PictureEvent.ContactLost(observer, held.remove(subject)));
            }
        }
        for (Map.Entry<String, ContactObservation> entry : observations.entrySet()) {
            String subject = entry.getKey();
            ContactObservation observation = entry.getValue();
            Memory memory = memories.computeIfAbsent(subject, key -> new Memory());
            ContactClass previousMeasurement = memory.measuredClass;
            boolean friend = credentials.containsKey(subject) && credentials.get(subject).values().stream()
                    .anyMatch(read -> read.credential == ContactObservation.Credential.MATCHED);
            ContactClass measured = friend ? ContactClass.GREEN : observation.uncredentialedClass;
            memory.measuredClass = measured;
            applyKnowledge(measured, memory);
            ContactClass classification = classify(measured, memory);
            PictureContact previous = held.put(subject, new PictureContact(observation.track,
                    classification, observedAt.get(subject), memory.acted, memory.damage));
            if (previous == null) {
                events.accept(new PictureEvent.ContactAppeared(observer, held.get(subject)));
                askKnowledge(subject, held.get(subject));
                ContactClass informed = classify(measured, memory);
                if (informed != classification) {
                    held.put(subject, new PictureContact(observation.track, informed,
                            observedAt.get(subject), memory.acted, memory.damage));
                    events.accept(new PictureEvent.ClassChanged(observer, subject, classification,
                            informed, PictureEvent.Cause.KNOWLEDGE));
                }
            } else if (previous.classification != classification) {
                events.accept(new PictureEvent.ClassChanged(observer, subject, previous.classification,
                        classification, previousMeasurement != measured
                        && (previousMeasurement == ContactClass.GREEN || measured == ContactClass.GREEN)
                        ? PictureEvent.Cause.CREDENTIAL : cause));
            }
            if (previous != null && (previous.observedTick != observedAt.get(subject) || previous.track != observation.track))
                events.accept(new PictureEvent.MeasurementChanged(observer, previous, held.get(subject)));
        }
    }

    /** The same explicit local classification command an operator can issue; credentials are not overridden. */
    public boolean markHostile(String subject, long tick, OrderProvenance source) {
        Objects.requireNonNull(source);
        advance(tick);
        Memory memory = memories.get(subject);
        PictureContact contact = held.get(subject);
        if (memory == null || contact == null || memory.measuredClass != ContactClass.YELLOW
                || contact.classification != ContactClass.YELLOW) return false;
        memory.knowledgeClass = ContactClass.RED;
        memoryChanged.run();
        reconcile(tick, source == OrderProvenance.PLAYER ? PictureEvent.Cause.PLAYER_ORDER : PictureEvent.Cause.ARCHETYPE_RULE);
        return true;
    }

    private ContactClass classify(ContactClass measured, Memory memory) {
        boolean first = memory.damage > 0.0D && memory.damage >= tolerance.firstStepFraction;
        boolean second = memory.damage > 0.0D && memory.damage >= tolerance.secondStepFraction;
        if (second || memory.lossRank >= 2) {
            return ContactClass.RED;
        }
        if (measured == ContactClass.GREEN) {
            return first || memory.lossRank > 0
                    ? memory.unfriendlyLaunch ? ContactClass.RED : ContactClass.YELLOW : ContactClass.GREEN;
        }
        if (memory.unfriendlyLaunch || memory.knowledgeClass == ContactClass.RED) {
            return ContactClass.RED;
        }
        if (memory.knowledgeClass == ContactClass.GREEN) {
            return first || memory.lossRank > 0 ? ContactClass.YELLOW : ContactClass.GREEN;
        }
        if (measured == ContactClass.YELLOW && first) {
            return ContactClass.RED;
        }
        return first || memory.lossRank > 0 ? ContactClass.YELLOW : measured;
    }

    private void applyKnowledge(ContactClass measured, Memory memory) {
        if (classify(measured, memory) != ContactClass.YELLOW
                || memory.lossRank > 0 || memory.damage > 0.0D && memory.damage >= tolerance.firstStepFraction) {
            return;
        }
        boolean friendly = memory.knowledge.values().stream().anyMatch(values ->
                values.contains(ContactKnowledgeEvent.Knowledge.FRIENDLY));
        boolean hostile = memory.knowledge.values().stream().anyMatch(values ->
                values.contains(ContactKnowledgeEvent.Knowledge.HOSTILE));
        if (friendly != hostile) {
            memory.knowledgeClass = hostile ? ContactClass.RED : ContactClass.GREEN;
            memoryChanged.run();
        }
    }

    public boolean rejectsCredential(String subject) {
        Memory memory = memories.get(subject);
        return memory != null && classify(ContactClass.GREEN, memory) != ContactClass.GREEN;
    }

    NBTTagCompound writeMemory() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setLong("tick", lastTick);
        tag.setLong("policyStamp", toleranceStamp);
        tag.setDouble("first", tolerance.firstStepFraction);
        tag.setDouble("second", tolerance.secondStepFraction);
        tag.setDouble("forgiveness", tolerance.forgivenessFractionPerTick);
        NBTTagList subjects = new NBTTagList();
        memories.forEach((subject, memory) -> {
            if (!memory.acted && memory.knowledge.isEmpty() && memory.knowledgeClass == null
                    && memory.damage == 0 && memory.lossRank == 0) {
                return;
            }
            NBTTagCompound entry = new NBTTagCompound();
            entry.setString("subject", subject);
            entry.setDouble("damage", memory.damage);
            entry.setBoolean("acted", memory.acted);
            entry.setBoolean("unfriendlyLaunch", memory.unfriendlyLaunch);
            entry.setInteger("lossRank", memory.lossRank);
            if (memory.knowledgeClass != null) {
                entry.setString("knowledgeClass", memory.knowledgeClass.name());
            }
            NBTTagList knowledge = new NBTTagList();
            memory.knowledge.forEach((source, values) -> values.forEach(value -> {
                NBTTagCompound contribution = new NBTTagCompound();
                contribution.setString("source", source);
                contribution.setString("value", value.name());
                knowledge.appendTag(contribution);
            }));
            entry.setTag("knowledge", knowledge);
            subjects.appendTag(entry);
        });
        tag.setTag("subjects", subjects);
        return tag;
    }

    void readMemory(NBTTagCompound tag) {
        lastTick = tag.getLong("tick");
        toleranceStamp = tag.getLong("policyStamp");
        tolerance = new ContactTolerance(tag.getDouble("first"), tag.getDouble("second"),
                tag.getDouble("forgiveness"));
        memories.clear();
        NBTTagList subjects = tag.getTagList("subjects", 10);
        for (int index = 0; index < subjects.tagCount(); index++) {
            NBTTagCompound entry = subjects.getCompoundTagAt(index);
            Memory memory = new Memory();
            memory.damage = entry.getDouble("damage");
            memory.acted = entry.getBoolean("acted");
            memory.unfriendlyLaunch = entry.getBoolean("unfriendlyLaunch");
            memory.lossRank = entry.getInteger("lossRank");
            memory.knowledgeClass = entry.hasKey("knowledgeClass")
                    ? ContactClass.valueOf(entry.getString("knowledgeClass")) : null;
            NBTTagList knowledge = entry.getTagList("knowledge", 10);
            for (int item = 0; item < knowledge.tagCount(); item++) {
                NBTTagCompound contribution = knowledge.getCompoundTagAt(item);
                memory.knowledge.computeIfAbsent(contribution.getString("source"), key ->
                        EnumSet.noneOf(ContactKnowledgeEvent.Knowledge.class)).add(
                        ContactKnowledgeEvent.Knowledge.valueOf(contribution.getString("value")));
            }
            memories.put(entry.getString("subject"), memory);
        }
    }

    void mergeMemory(NBTTagCompound source, long tick) {
        advance(tick);
        long sourceTick = source.getLong("tick");
        if (sourceTick > tick) {
            throw new IllegalArgumentException("merged memory is dated after the server clock");
        }
        NBTTagList subjects = source.getTagList("subjects", 10);
        double forgiveness = source.getDouble("forgiveness");
        for (int index = 0; index < subjects.tagCount(); index++) {
            NBTTagCompound incoming = subjects.getCompoundTagAt(index);
            Memory memory = memories.computeIfAbsent(incoming.getString("subject"), key -> new Memory());
            double damage = Math.max(0.0D, incoming.getDouble("damage") - (tick - sourceTick) * forgiveness);
            memory.damage = Math.max(memory.damage, damage);
            memory.lossRank = Math.max(memory.lossRank, incoming.getInteger("lossRank"));
            memory.acted |= incoming.getBoolean("acted");
            memory.unfriendlyLaunch |= incoming.getBoolean("unfriendlyLaunch");
            if (incoming.hasKey("knowledgeClass")) {
                ContactClass known = ContactClass.valueOf(incoming.getString("knowledgeClass"));
                if (known == ContactClass.RED || memory.knowledgeClass == null) {
                    memory.knowledgeClass = known;
                }
            }
            NBTTagList knowledge = incoming.getTagList("knowledge", 10);
            for (int item = 0; item < knowledge.tagCount(); item++) {
                NBTTagCompound contribution = knowledge.getCompoundTagAt(item);
                memory.knowledge.computeIfAbsent(contribution.getString("source"), key ->
                        EnumSet.noneOf(ContactKnowledgeEvent.Knowledge.class)).add(
                        ContactKnowledgeEvent.Knowledge.valueOf(contribution.getString("value")));
            }
        }
        adoptTolerance(new ContactTolerance(source.getDouble("first"), source.getDouble("second"), forgiveness),
                source.getLong("policyStamp"), tick);
        memoryChanged.run();
        reconcile(tick, PictureEvent.Cause.KNOWLEDGE);
    }

    private static final class CredentialRead {
        private final ContactObservation.Credential credential;
        private final long tick;

        private CredentialRead(ContactObservation.Credential credential, long tick) {
            this.credential = credential;
            this.tick = tick;
        }
    }

    private static final class Source {
        private final List<ContactObservation> observations;
        private final long tick;
        private final long expiry;

        private Source(List<ContactObservation> observations, long tick, long expiry) {
            this.observations = new ArrayList<>(observations);
            this.tick = tick;
            this.expiry = expiry;
        }
    }

    private static final class Memory {
        private double damage;
        private boolean acted;
        private boolean unfriendlyLaunch;
        private int lossRank;
        private ContactClass measuredClass;
        private ContactClass knowledgeClass;
        private final Map<String, EnumSet<ContactKnowledgeEvent.Knowledge>> knowledge = new LinkedHashMap<>();
    }
}
