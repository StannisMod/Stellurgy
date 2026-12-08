package dev.stannismod.stellurgy.sensor;

import dev.stannismod.stellurgy.api.IShipActuatorBlock;
import dev.stannismod.stellurgy.api.event.ShipConditionEvent;
import dev.stannismod.stellurgy.affs.te.TileEntityFieldGenerator;
import dev.stannismod.stellurgy.affs.world.shield.ShieldNetworkManager;
import dev.stannismod.stellurgy.damage.DamageState;
import dev.stannismod.stellurgy.damage.StructureDamageEngine;
import dev.stannismod.stellurgy.subsystem.heat.HeatNetwork;
import dev.stannismod.stellurgy.subsystem.network.ISubsystemNetworkNode;
import dev.stannismod.stellurgy.subsystem.network.ISubsystemSource;
import dev.stannismod.stellurgy.tile.TileWirelessTransceiver;
import dev.stannismod.stellurgy.tile.atmosphere.TileLifeSupportPlant;
import dev.stannismod.stellurgy.tile.atmosphere.TileOxygenVent;
import dev.stannismod.stellurgy.tile.sensor.TileFireControlSensor;
import dev.stannismod.stellurgy.tile.weapon.TileTurret;
import dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer;
import dev.stannismod.stellurgy.weapon.WeaponNetworkDomain;
import net.minecraft.block.Block;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.util.*;

/**
 * The installation's own measured parts. Removed parts stay in its design until replaced.
 */
final class InstallationHardware {
    private final Map<ShipConditionEvent.Subsystem, Map<BlockPos, Block>> parts =
            new EnumMap<>(ShipConditionEvent.Subsystem.class);
    private final Map<BlockPos, Double> fullImpactCostByPosition = new HashMap<>();
    private final Map<ShipConditionEvent.Subsystem, ShipConditionEvent.Condition> conditions =
            new EnumMap<>(ShipConditionEvent.Subsystem.class);
    private double strength;
    private AxisAlignedBB bounds;
    private Set<BlockPos> currentMembers;
    private boolean conditionsInitialized;
    private final Map<ShipConditionEvent.Subsystem, List<Double>> previousParts = new EnumMap<>(ShipConditionEvent.Subsystem.class);

    Set<ShipConditionEvent.Subsystem> replacePartSurvey(Map<ShipConditionEvent.Subsystem, List<Double>> survey) {
        Set<ShipConditionEvent.Subsystem> changed = EnumSet.noneOf(ShipConditionEvent.Subsystem.class);
        changed.addAll(previousParts.keySet());
        changed.addAll(survey.keySet());
        changed.removeIf(key -> Objects.equals(previousParts.get(key), survey.get(key)));
        previousParts.clear();
        previousParts.putAll(survey);
        return changed;
    }

    void initializeConditions(Map<ShipConditionEvent.Subsystem, ShipConditionEvent.Condition> measured) {
        if (!conditionsInitialized) {
            conditions.putAll(measured);
            conditionsInitialized = true;
        }
    }

    void scope(Set<BlockPos> currentMembers) {
        this.currentMembers = new HashSet<>(currentMembers);
        bounds = null;
        for (BlockPos position : currentMembers) {
            AxisAlignedBB cube = new AxisAlignedBB(position);
            bounds = bounds == null ? cube : bounds.union(cube);
        }
    }

    void include(World world, BlockPos pos) {
        if (!world.isBlockLoaded(pos)
                || !StructureDamageEngine.isStructure(world, pos, world.getBlockState(pos))) {
            return;
        }
        Block block = world.getBlockState(pos).getBlock();
        TileEntity tile = world.getTileEntity(pos);
        double fullCost = (double) StructureDamageEngine.stageCost(world, pos) * DamageState.getMaxStage(world, pos);
        if (tile instanceof TileEntityFieldGenerator) {
            fullCost += ((TileEntityFieldGenerator) tile).getMaxEnergyStored();
        }
        Double previousCost = fullImpactCostByPosition.put(pos.toImmutable(), fullCost);
        strength += fullCost - (previousCost == null ? 0.0D : previousCost);
        EnumSet<ShipConditionEvent.Subsystem> roles = EnumSet.noneOf(ShipConditionEvent.Subsystem.class);
        if (block instanceof IShipActuatorBlock || tile instanceof TileAdvancedFlightComputer) {
            roles.add(ShipConditionEvent.Subsystem.MOTION);
        }
        if (tile instanceof TileTurret || tile instanceof dev.stannismod.stellurgy.tile.weapon.TileWeaponConsole) {
            roles.add(ShipConditionEvent.Subsystem.WEAPONS);
        }
        if (tile instanceof TileFireControlSensor) {
            roles.add(ShipConditionEvent.Subsystem.SENSORS);
        }
        if (tile instanceof TileWirelessTransceiver) {
            roles.add(ShipConditionEvent.Subsystem.COMMS);
        }
        if (tile instanceof TileLifeSupportPlant || tile instanceof TileOxygenVent) {
            roles.add(ShipConditionEvent.Subsystem.CREW);
        }
        if (tile instanceof ISubsystemNetworkNode) {
            ISubsystemNetworkNode node = (ISubsystemNetworkNode) tile;
            if (node.getNetworkDomain() == ShieldNetworkManager.DOMAIN) {
                roles.add(ShipConditionEvent.Subsystem.SHIELD);
            }
            if (node.getNetworkDomain() == HeatNetwork.DOMAIN) {
                roles.add(ShipConditionEvent.Subsystem.THERMAL);
            }
            if (node instanceof ISubsystemSource && node.getNetworkDomain() == WeaponNetworkDomain.INSTANCE) {
                roles.add(ShipConditionEvent.Subsystem.POWER);
            }
        }
        for (ShipConditionEvent.Subsystem role : roles) {
            parts.computeIfAbsent(role, key -> new HashMap<>()).put(pos.toImmutable(), block);
        }
    }

    Map<ShipConditionEvent.Subsystem, ShipConditionEvent.Condition> measure(World world) {
        return playerConditions(measureParts(world));
    }

    Map<ShipConditionEvent.Subsystem, ShipConditionEvent.Condition> playerConditions(
            Map<ShipConditionEvent.Subsystem, List<Double>> parts) {
        Map<ShipConditionEvent.Subsystem, ShipConditionEvent.Condition> measured =
                new EnumMap<>(ShipConditionEvent.Subsystem.class);
        parts.forEach((subsystem, damage) -> measured.put(subsystem, SubsystemCondition.ofDamage(damage)));
        return measured;
    }

    Map<ShipConditionEvent.Subsystem, List<Double>> measureParts(World world) {
        Map<ShipConditionEvent.Subsystem, List<Double>> measured = new EnumMap<>(ShipConditionEvent.Subsystem.class);
        subsystems:
        for (Map.Entry<ShipConditionEvent.Subsystem, Map<BlockPos, Block>> subsystem : parts.entrySet()) {
            List<Double> damage = new ArrayList<>();
            for (Map.Entry<BlockPos, Block> part : subsystem.getValue().entrySet()) {
                if (currentMembers != null && !currentMembers.contains(part.getKey())) {
                    damage.add(1.0D);
                    continue;
                }
                if (!world.isBlockLoaded(part.getKey())) {
                    continue subsystems;
                }
                damage.add(world.getBlockState(part.getKey()).getBlock() == part.getValue()
                        ? DamageState.getDamageFraction(world, part.getKey()) : 1.0D);
            }
            measured.put(subsystem.getKey(), Collections.unmodifiableList(damage));
        }
        return measured;
    }

    Map<ShipConditionEvent.Subsystem, ShipConditionEvent.Condition> replaceConditions(
            Map<ShipConditionEvent.Subsystem, ShipConditionEvent.Condition> measured) {
        Map<ShipConditionEvent.Subsystem, ShipConditionEvent.Condition> previous = new EnumMap<>(conditions);
        conditions.clear();
        conditions.putAll(measured);
        conditionsInitialized = true;
        return previous;
    }

    double strength() {
        return strength;
    }

    AxisAlignedBB bounds() {
        return bounds;
    }
}
