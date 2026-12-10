package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.command.test.TestProbeCommand;
import dev.stannismod.stellurgy.ship.guidance.GuidanceTarget;
import dev.stannismod.stellurgy.ship.guidance.MotionIntent;
import dev.stannismod.stellurgy.test.trace.DriverPortFixture;
import dev.stannismod.stellurgy.tile.multiblock.TileShipAiCore;
import net.minecraft.command.ICommandSender;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.world.WorldServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** ARRANGE captures a public port and raw input; it never submits an order. Mechanics children only. */
@Mixin(value = TestProbeCommand.class, remap = false)
public abstract class MixinDriverPortFixtureArrangement {
    @Inject(method = "handleDriver", at = @At("HEAD"), cancellable = true, remap = false)
    private void stagePort(MinecraftServer server, ICommandSender sender, String[] args, CallbackInfo callback) {
        if (args.length != 7 || !"retain-orbit-order".equals(args[0])) return;
        WorldServer world = server.getWorld(Integer.parseInt(args[1]));
        TileEntity tile = world == null ? null : world.getTileEntity(new BlockPos(Integer.parseInt(args[2]),
                Integer.parseInt(args[3]), Integer.parseInt(args[4])));
        if (!(tile instanceof TileShipAiCore)) {
            sender.sendMessage(new TextComponentString("{\"error\":\"fixture requires a loaded AI core\"}"));
        } else {
            ((DriverPortFixture) world).stellurgyTest$retainPort(args[5], (TileShipAiCore) tile,
                    MotionIntent.goTo(GuidanceTarget.orbit(Integer.parseInt(args[6]))));
            sender.sendMessage(new TextComponentString("{\"ok\":true}"));
        }
        callback.cancel();
    }

    @Inject(method = "handleDriver", at = @At("RETURN"), remap = false)
    private void forgetPort(MinecraftServer server, ICommandSender sender, String[] args, CallbackInfo callback) {
        if (args.length != 2 || !"forget".equals(args[0])) return;
        for (WorldServer world : server.worlds) {
            if (world != null) ((DriverPortFixture) world).stellurgyTest$forgetPort(args[1]);
        }
    }
}
