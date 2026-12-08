package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.ship.driver.FlightComputerLinked;
import dev.stannismod.stellurgy.ship.driver.ShipControlStations;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Observes hardware admission after the real ItemBlock placement and after production arbitration. */
@Mixin(ShipControlStations.class)
public abstract class MixinShipControlStationsEvents {
    @Inject(method = "placed", at = @At("RETURN"))
    private static void placed(World world, BlockPos pos, EntityLivingBase placer, CallbackInfo ci) {
        if (world.isRemote) return;
        TileEntity tile = world.getTileEntity(pos);
        BlockPos linked = tile instanceof FlightComputerLinked
                ? ((FlightComputerLinked) tile).getFlightComputerPos() : null;
        TestTrace.instrument(world, "ship_control_station_placement");
        TestTrace.record(world, "ship_control_station_placement", "\"at\":\"" + xyz(pos)
                + "\",\"tile\":\"" + (tile == null ? "" : tile.getClass().getSimpleName())
                + "\",\"computer\":\"" + (linked == null ? "" : xyz(linked)) + "\"");
    }

    @Inject(method = "refuse", at = @At("HEAD"))
    private static void refused(World world, BlockPos pos, EntityLivingBase placer, String key, CallbackInfo ci) {
        TestTrace.instrument(world, "ship_control_station_refusal");
        TestTrace.record(world, "ship_control_station_refusal", "\"at\":\"" + xyz(pos)
                + "\",\"reason\":\"" + TestTrace.json(key) + "\"");
    }

    private static String xyz(BlockPos pos) { return pos.getX() + "," + pos.getY() + "," + pos.getZ(); }
}
