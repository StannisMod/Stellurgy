package dev.stannismod.stellurgy.ship.driver;

import dev.stannismod.stellurgy.api.sensor.PictureContact;
import dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem;
import dev.stannismod.stellurgy.integration.vs.VSIntegration;
import dev.stannismod.stellurgy.sensor.TacticalPicture;
import dev.stannismod.stellurgy.ship.decision.DecisionBehaviour;
import dev.stannismod.stellurgy.ship.decision.DecisionProcess;
import dev.stannismod.stellurgy.ship.decision.DecisionProcess.Command;
import dev.stannismod.stellurgy.ship.decision.DecisionProcess.Outcome;
import dev.stannismod.stellurgy.ship.guidance.GuidanceTarget;
import dev.stannismod.stellurgy.ship.guidance.MotionIntent;
import dev.stannismod.stellurgy.space.GalacticCoord;
import dev.stannismod.stellurgy.space.SpaceSlotPool;
import dev.stannismod.stellurgy.space.WorldProviderSpaceSlot;
import dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer;
import dev.stannismod.stellurgy.tile.sensor.TileFireControlSensor;
import dev.stannismod.stellurgy.tile.weapon.TileWeaponConsole;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Player and autonomous commands use this executor. It surveys only the commanded hull's hardware. */
public final class ShipIntentCommands {
    private ShipIntentCommands() { }

    public static java.util.Set<Subsystem> controllableSlots() {
        return java.util.EnumSet.of(Subsystem.MOTION, Subsystem.WEAPONS, Subsystem.SENSORS);
    }

    private static final class Hardware {
        final List<TileWeaponConsole> consoles = new ArrayList<>();
        final List<TileFireControlSensor> sensors = new ArrayList<>();
        boolean unseen;
    }

    public static Optional<TileAdvancedFlightComputer> computerAtOwnHull(World world, BlockPos station) {
        String ship = VSIntegration.shipIdOfBlock(world, station);
        if (ship == null) return Optional.empty();
        List<TileAdvancedFlightComputer> found = new ArrayList<>();
        boolean observed = VSIntegration.visitShipBlocks(world, UUID.fromString(ship), pos -> {
            if (world.isBlockLoaded(pos) && world.getTileEntity(pos) instanceof TileAdvancedFlightComputer)
                found.add((TileAdvancedFlightComputer) world.getTileEntity(pos));
        });
        return observed && found.size() == 1 ? Optional.of(found.get(0)) : Optional.empty();
    }

    public static DecisionProcess.Admission issue(World world, TileAdvancedFlightComputer computer,
            DriverOrders motionPort, BooleanSupplier eligible, TacticalPicture picture,
            DecisionBehaviour orders, PictureContact contact, Vec3d ownPosition, long tick,
            dev.stannismod.stellurgy.api.sensor.OrderProvenance source) {
        Map<Command, Outcome> results = new EnumMap<>(Command.class);
        boolean fresh = contact != null && tick >= contact.observedTick
                && tick - contact.observedTick <= orders.maximumContactAgeTicks;
        if (orders.classification == DecisionBehaviour.Classification.MARK_HOSTILE) {
            results.put(Command.CLASSIFICATION, !eligible.getAsBoolean() ? Outcome.REFUSED
                    : !fresh ? Outcome.STALE_OBSERVATION
                    : picture.markHostile(contact.subjectId, tick, source) ? Outcome.ADMITTED : Outcome.REFUSED);
        }
        if (orders.motion != DecisionBehaviour.Motion.RETAIN) {
            Outcome result;
            if (computer.commandWriter(Subsystem.MOTION) != source) result = Outcome.NOT_DELEGATED;
            else if (!eligible.getAsBoolean()) result = Outcome.REFUSED;
            else if (orders.motion == DecisionBehaviour.Motion.ROUTE)
                result = motionPort.issueMotion(orders.route) ? Outcome.ADMITTED : Outcome.REFUSED;
            else {
                GalacticCoord cell = world.provider instanceof WorldProviderSpaceSlot
                        ? SpaceSlotPool.cellCoordFor(world.provider.getDimension()) : null;
                if (world.provider instanceof WorldProviderSpaceSlot && cell == null) result = Outcome.UNOBSERVED;
                else if (orders.motion != DecisionBehaviour.Motion.HOLD_POSITION && !fresh) result = Outcome.STALE_OBSERVATION;
                else if (orders.motion != DecisionBehaviour.Motion.HOLD_POSITION
                        && contact.observedTick > Long.MAX_VALUE - orders.maximumContactAgeTicks) result = Outcome.REFUSED;
                else if (orders.motion != DecisionBehaviour.Motion.HOLD_POSITION
                        && contact.track.getExtent() == null && !contact.track.isSurface()) result = Outcome.UNOBSERVED;
                else {
                    GuidanceTarget target = orders.motion == DecisionBehaviour.Motion.HOLD_POSITION
                            ? GuidanceTarget.region(world.provider.getDimension(), cell, ownPosition)
                            : GuidanceTarget.measured(world.provider.getDimension(), cell, contact.track,
                                    Math.addExact(contact.observedTick, orders.maximumContactAgeTicks));
                    MotionIntent intent = orders.motion == DecisionBehaviour.Motion.GO_TO_CONTACT
                            ? MotionIntent.goTo(target) : MotionIntent.hold(target, orders.rangeBlocks);
                    result = motionPort.issueMotion(intent) ? Outcome.ADMITTED : Outcome.REFUSED;
                }
            }
            results.put(Command.MOTION, result);
        }
        if (orders.weapons != DecisionBehaviour.Weapons.RETAIN || orders.sensors != null) {
            Hardware own = new Hardware();
            String ship = VSIntegration.shipIdOfBlock(world, computer.getPos());
            boolean observed = ship != null && VSIntegration.visitShipBlocks(world, UUID.fromString(ship), pos -> {
                if (!world.isBlockLoaded(pos)) { own.unseen = true; return; }
                TileEntity tile = world.getTileEntity(pos);
                if (tile instanceof TileWeaponConsole) own.consoles.add((TileWeaponConsole) tile);
                if (tile instanceof TileFireControlSensor) own.sensors.add((TileFireControlSensor) tile);
            });
            if (orders.weapons != DecisionBehaviour.Weapons.RETAIN
                    && computer.commandWriter(Subsystem.WEAPONS) == source) {
                int admitted = 0;
                for (TileWeaponConsole console : own.consoles) {
                    if (eligible.getAsBoolean() && (orders.weapons != DecisionBehaviour.Weapons.ENGAGE || fresh)
                            && console.issueWeaponIntent(orders.weapons, contact == null ? null : contact.subjectId, source)) admitted++;
                }
                results.put(Command.WEAPONS, !eligible.getAsBoolean() ? Outcome.REFUSED
                        : orders.weapons == DecisionBehaviour.Weapons.ENGAGE && !fresh ? Outcome.STALE_OBSERVATION
                        : !observed || own.unseen ? admitted > 0 ? Outcome.PARTIAL : Outcome.UNOBSERVED
                        : own.consoles.isEmpty() ? Outcome.UNAVAILABLE
                        : admitted == own.consoles.size() ? Outcome.ADMITTED : admitted > 0 ? Outcome.PARTIAL : Outcome.REFUSED);
            }
            if (orders.weapons != DecisionBehaviour.Weapons.RETAIN
                    && computer.commandWriter(Subsystem.WEAPONS) != source) results.put(Command.WEAPONS, Outcome.NOT_DELEGATED);
            if (orders.sensors != null && computer.commandWriter(Subsystem.SENSORS) == source) {
                int admitted = 0;
                for (TileFireControlSensor sensor : own.sensors) if (eligible.getAsBoolean()) {
                    sensor.setMode(orders.sensors);
                    admitted++;
                }
                results.put(Command.SENSORS, !eligible.getAsBoolean() ? Outcome.REFUSED
                        : !observed || own.unseen ? admitted > 0 ? Outcome.PARTIAL : Outcome.UNOBSERVED
                        : own.sensors.isEmpty() ? Outcome.UNAVAILABLE : admitted == own.sensors.size()
                        ? Outcome.ADMITTED : admitted > 0 ? Outcome.PARTIAL : Outcome.REFUSED);
            }
            if (orders.sensors != null && computer.commandWriter(Subsystem.SENSORS) != source)
                results.put(Command.SENSORS, Outcome.NOT_DELEGATED);
        }
        return new DecisionProcess.Admission(results);
    }
}
