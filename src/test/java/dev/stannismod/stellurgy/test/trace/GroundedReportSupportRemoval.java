package dev.stannismod.stellurgy.test.trace;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.network.play.client.CPacketPlayer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.AxisAlignedBB;

import dev.stannismod.stellurgy.network.DeckMovementPacket;

/** One external block change after a real grounded position report, owned by the scenario. */
public final class GroundedReportSupportRemoval implements TraceWindow {
    private final int dimension;
    private final int entityId;
    private final BlockPos support;
    private boolean fired;

    private GroundedReportSupportRemoval(int dimension, int entityId, BlockPos support) {
        this.dimension = dimension;
        this.entityId = entityId;
        this.support = support;
    }

    public static int open(int dimension, int entityId, int x, int y, int z) {
        return SideTrace.here().open(new GroundedReportSupportRemoval(dimension, entityId, new BlockPos(x, y, z)));
    }

    public static boolean close(int handle) {
        return SideTrace.here().close(handle, GroundedReportSupportRemoval.class).fired;
    }

    public static void afterMovement(EntityPlayerMP player, CPacketPlayer packet) {
        if (!(packet instanceof CPacketPlayer.Position || packet instanceof CPacketPlayer.PositionRotation)
                || !packet.isOnGround()
                || ((DeckMovementPacket) packet).stellurgy$deckOwnerShipId() != null) {
            return;
        }
        AxisAlignedBB body = player.getEntityBoundingBox();
        AxisAlignedBB feet = new AxisAlignedBB(body.minX, body.minY - 0.0625, body.minZ,
                body.maxX, body.minY, body.maxZ);
        for (GroundedReportSupportRemoval input : SideTrace.of(player.world).windows(GroundedReportSupportRemoval.class)) {
            if (!input.fired && player.dimension == input.dimension && player.getEntityId() == input.entityId
                    && feet.intersects(new AxisAlignedBB(input.support))
                    && player.world.getBlockState(input.support).getBlock() == Blocks.STONE) {
                input.fired = true;
                boolean removed = player.world.setBlockToAir(input.support);
                TestTrace.record(player, "grounded_report_support_removed", "\"e\":" + input.entityId
                        + ",\"x\":" + input.support.getX() + ",\"y\":" + input.support.getY()
                        + ",\"z\":" + input.support.getZ() + ",\"removed\":" + removed);
            }
        }
    }
}
