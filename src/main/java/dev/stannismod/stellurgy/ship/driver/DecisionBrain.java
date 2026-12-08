package dev.stannismod.stellurgy.ship.driver;

import dev.stannismod.stellurgy.Stellurgy;
import dev.stannismod.stellurgy.api.event.DecisionEvent;
import dev.stannismod.stellurgy.api.event.ShipConditionEvent;
import dev.stannismod.stellurgy.api.sensor.*;
import dev.stannismod.stellurgy.integration.vs.VSIntegration;
import dev.stannismod.stellurgy.sensor.TacticalPicture;
import dev.stannismod.stellurgy.sensor.TacticalPictures;
import dev.stannismod.stellurgy.ship.decision.*;
import dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkManager;
import dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.Event;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Physical-host adapter. Only snapshots and a restricted output port reach its pure selector. */
public final class DecisionBrain {
    public enum Status { UNCONFIGURED, INACTIVE, UNOBSERVED, READY, INVALID_PROGRAM }
    private DecisionDoctrine doctrine;
    private DecisionProcess process;
    private DecisionWakes registry;
    private InstallationId observer;
    private InstallationId evaluatingObserver;
    private String evaluatingDriver;
    private final List<Long> hits = new ArrayList<>();
    private long historyObservedSince = Long.MIN_VALUE;
    private final CommandPort port = new CommandPort();
    private boolean installTolerance;
    private long notBefore = Long.MIN_VALUE;
    private long decisions;
    private Status status = Status.UNCONFIGURED;

    private static final class CommandPort implements DecisionProcess.Commands {
        private World world;
        private TileAdvancedFlightComputer computer;
        private DriverOrders motion;
        private BooleanSupplier eligible;
        private TacticalPicture picture;
        @Override public DecisionProcess.Admission issue(DecisionProcess.Selection selection) {
            return ShipIntentCommands.issue(world, computer, motion, eligible, picture, selection.behaviour,
                    selection.contact.orElse(null), selection.input.ownPosition, selection.input.tick, OrderProvenance.AUTONOMOUS);
        }
        void clear() { world = null; computer = null; motion = null; eligible = null; picture = null; }
    }

    public void configure(DecisionDoctrine doctrine) {
        suspend();
        this.doctrine = Objects.requireNonNull(doctrine);
        process = null;
        installTolerance = true;
        status = Status.INACTIVE;
    }

    public void suspend() {
        if (registry != null) registry.unbind(this);
        registry = null;
        observer = null;
        historyObservedSince = Long.MIN_VALUE;
        port.clear();
        if (doctrine != null) status = Status.INACTIVE;
    }

    void observe(Event event, long tick) {
        if (process == null) return;
        if (event instanceof ShipConditionEvent.HitTaken && doctrine.ladder.usesHitHistory()) hits.add(tick);
        process.observe(event, tick);
    }

    public void update(World world, TileAdvancedFlightComputer computer, BooleanSupplier eligible, DriverOrders motion, String driver) {
        if (world.isRemote) return;
        if (doctrine == null || computer == null || !eligible.getAsBoolean()) { suspend(); return; }
        String ship = VSIntegration.shipIdOfBlock(world, computer.getPos());
        if (ship == null) { suspend(); status = Status.UNOBSERVED; return; }
        SubsystemNetworkManager networks = SubsystemNetworkManager.of(world);
        long now = TacticalPictures.clock(world);
        InstallationId address = InstallationId.aboard(world.provider.getDimension(), ship);
        if (registry != networks.decisionWakes() || !address.equals(observer)) {
            suspend();
            registry = networks.decisionWakes();
            observer = address;
            historyObservedSince = now;
            registry.bind(this, address);
            if (process != null) process.resume(now);
        }
        if (process == null) process = new DecisionProcess(doctrine.ladder, Objects.hash(ship, driver), port, audit -> {
            Stellurgy.logger.info("[DECISION] {}", DecisionAuditJson.write(evaluatingObserver, evaluatingDriver, audit));
            MinecraftForge.EVENT_BUS.post(new DecisionEvent(evaluatingObserver, evaluatingDriver, audit));
        });
        boolean due = process.isDue(now);
        if (now < notBefore || !due) return;
        double[] position = VSIntegration.getShipWorldPosition(world, computer.getPos());
        double[] velocity = position == null ? null : VSIntegration.shipVelocityAtPointFor(world, ship,
                position[0], position[1], position[2]);
        if (position == null || velocity == null) { status = Status.UNOBSERVED; return; }
        TacticalPicture picture = networks.tacticalPictures().forDriver(world, ship, doctrine.tolerance);
        if (installTolerance) { picture.setTolerance(doctrine.tolerance, now); installTolerance = false; }
        picture.advance(now);
        TacticalSituation held = picture.situation();
        TacticalSituation assessed = new TacticalSituation(held.contacts,
                doctrine.assess(networks.tacticalPictures().ownParts(world, ship)), held.fullStrength);
        hits.removeIf(tick -> tick > now || now - tick > doctrine.ladder.historyWindowTicks());
        port.world = world;
        port.computer = computer;
        port.eligible = eligible;
        port.motion = motion;
        port.picture = picture;
        evaluatingObserver = address;
        evaluatingDriver = Objects.requireNonNull(driver);
        DecisionInput input = new DecisionInput(now, assessed, new Vec3d(position[0], position[1], position[2]),
                new Vec3d(velocity[0], velocity[1], velocity[2]), hits,
                historyObservedSince == Long.MIN_VALUE ? OptionalLong.empty() : OptionalLong.of(historyObservedSince));
        if (process.tick(input)) {
            notBefore = Math.addExact(now, doctrine.ladder.minimumIntervalTicks);
            decisions++;
        }
        if (eligible.getAsBoolean()) status = Status.READY;
        else suspend();
    }

    public Status status() { return status; }
    public Optional<DecisionDoctrine> doctrine() { return Optional.ofNullable(doctrine); }
    public long decisions() { return decisions; }
    public Optional<DecisionProcess.Audit> audit() { return process == null ? Optional.empty() : process.lastAudit(); }
    public Optional<com.google.gson.JsonObject> auditJson() {
        return audit().map(audit -> DecisionAuditJson.write(evaluatingObserver, evaluatingDriver, audit));
    }

    public void write(NBTTagCompound tag) {
        if (doctrine != null) tag.setTag("decisionDoctrine", doctrine.write());
        tag.setLong("decisionNotBefore", notBefore);
        tag.setLong("decisionCount", decisions);
        net.minecraft.nbt.NBTTagList savedHits = new net.minecraft.nbt.NBTTagList();
        for (long tick : hits) savedHits.appendTag(new net.minecraft.nbt.NBTTagLong(tick));
        tag.setTag("decisionHitTicks", savedHits);
    }

    public void read(NBTTagCompound tag) {
        suspend();
        doctrine = null;
        process = null;
        hits.clear();
        status = Status.UNCONFIGURED;
        if (tag.hasKey("decisionDoctrine", 10)) {
            try { configure(DecisionDoctrine.read(tag.getCompoundTag("decisionDoctrine"))); }
            catch (IllegalArgumentException malformed) {
                status = Status.INVALID_PROGRAM;
                Stellurgy.logger.warn("Refused saved decision doctrine; no policy substituted", malformed);
            }
        }
        notBefore = tag.hasKey("decisionNotBefore", 4) ? tag.getLong("decisionNotBefore") : Long.MIN_VALUE;
        decisions = tag.getLong("decisionCount");
        net.minecraft.nbt.NBTTagList savedHits = tag.getTagList("decisionHitTicks", 4);
        for (int i = 0; i < savedHits.tagCount(); i++) hits.add(((net.minecraft.nbt.NBTTagLong) savedHits.get(i)).getLong());
    }
}
