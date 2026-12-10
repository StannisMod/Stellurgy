package dev.stannismod.stellurgy.ship.assembly;

import dev.stannismod.stellurgy.Stellurgy;
import dev.stannismod.stellurgy.entity.EntityCrewMember;
import dev.stannismod.stellurgy.entity.EntityDummy;
import dev.stannismod.stellurgy.integration.vs.VSIntegration;
import dev.stannismod.stellurgy.ship.driver.FlightComputerLinked;
import dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer;
import dev.stannismod.stellurgy.tile.TileNavigationComputer;
import dev.stannismod.stellurgy.tile.TilePilotSeat;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Turns a built block structure into a linked, named craft, retaining its seated bodies. */
public final class ShipAssembly {
    private ShipAssembly() { }

    /**
     * The pad assembler and generated craft enter through this same operation. The region's block
     * coordinates are inclusive, as in the ordinary assembler scan. A substrate refusal returns
     * null without changing component links; invalid hardware is refused before any handover.
     */
    public static UUID build(World world, AxisAlignedBB region) {
        if (!(world instanceof WorldServer)) throw new IllegalArgumentException("assembly needs a server world");
        List<TileEntity> components = new ArrayList<>();
        TileAdvancedFlightComputer computer = null;
        BlockPos seat = null;
        for (BlockPos position : BlockPos.getAllInBox(new BlockPos(region.minX, region.minY, region.minZ),
                new BlockPos(region.maxX, region.maxY, region.maxZ))) {
            if (!world.isBlockLoaded(position)) throw new IllegalArgumentException("unobserved assembly block " + position);
            TileEntity tile = world.getTileEntity(position);
            if (tile instanceof TileAdvancedFlightComputer) {
                if (computer != null) throw new IllegalArgumentException("more than one flight computer");
                computer = (TileAdvancedFlightComputer) tile;
            }
            if (tile instanceof TilePilotSeat) {
                if (seat != null) throw new IllegalArgumentException("more than one pilot seat");
                seat = position.toImmutable();
            }
            if (tile instanceof FlightComputerLinked || tile instanceof TileNavigationComputer) components.add(tile);
        }
        if (computer == null) throw new IllegalArgumentException("no flight computer");
        VSIntegration.AssemblyRefusal refusal = VSIntegration.builtTier2ShipRefusal(world, region);
        if (refusal != null) {
            Stellurgy.logger.warn("Refused craft assembly in dim {} at {}: {}",
                    world.provider.getDimension(), region, refusal);
            return null;
        }
        BlockPos anchor = computer.getPos();
        for (TileEntity component : components) {
            if (component instanceof FlightComputerLinked) ((FlightComputerLinked) component).linkToFlightComputer(anchor);
            else ((TileNavigationComputer) component).linkToFlightComputer(anchor);
        }
        computer.setHullExtent((int) region.minX - anchor.getX(), (int) region.minY - anchor.getY(),
                (int) region.minZ - anchor.getZ(), (int) region.maxX - anchor.getX(),
                (int) region.maxY - anchor.getY(), (int) region.maxZ - anchor.getZ());
        UUID assembled = VSIntegration.assembleBuiltTier2Ship(world, region);
        if (assembled == null) return null;
        if (seat != null) retainSeatedBodies((WorldServer) world, region, seat, anchor, assembled);
        return assembled;
    }

    private static void retainSeatedBodies(WorldServer world, AxisAlignedBB region, BlockPos seat,
                                           BlockPos anchor, UUID identity) {
        for (EntityDummy mount : world.getEntitiesWithinAABB(EntityDummy.class, region.grow(2.0))) {
            if (!seat.equals(mount.getSeatPos())) continue;
            for (Entity passenger : mount.getPassengers()) {
                if (passenger instanceof EntityPlayerMP) {
                    Stellurgy.spaceSubsystem().crewRebind.enqueue(world, (EntityPlayerMP) passenger,
                            mount.getEntityId(), anchor, anchor.getX() - seat.getX(),
                            anchor.getY() - seat.getY(), anchor.getZ() - seat.getZ(), identity);
                } else if (passenger instanceof EntityCrewMember) {
                    Stellurgy.spaceSubsystem().crewRebind.enqueueCrew(world, (EntityCrewMember) passenger,
                            mount.getEntityId(), anchor, anchor.getX() - seat.getX(),
                            anchor.getY() - seat.getY(), anchor.getZ() - seat.getZ(), identity);
                }
            }
        }
    }
}
