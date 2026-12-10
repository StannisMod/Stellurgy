package dev.stannismod.stellurgy.mixin;

import dev.stannismod.stellurgy.gravity.BodyFrameMove;
import dev.stannismod.stellurgy.gravity.WorldBodyFrameTick;
import net.minecraft.entity.Entity;
import net.minecraft.entity.MoverType;
import net.minecraft.block.Block;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.List;

@Mixin(Entity.class)
public abstract class MixinEntityBodyFrameMove {
    @Redirect(method = "move", at = @At(value = "FIELD", target = "Lnet/minecraft/entity/Entity;posX:D", opcode = 180))
    private double stellurgy$moveX(Entity body) { return BodyFrameMove.scope(body) == null ? body.posX : BodyFrameMove.scope(body).x(); }

    @Redirect(method = "move", at = @At(value = "FIELD", target = "Lnet/minecraft/entity/Entity;posY:D", opcode = 180))
    private double stellurgy$moveY(Entity body) { return BodyFrameMove.scope(body) == null ? body.posY : BodyFrameMove.scope(body).y(); }

    @Redirect(method = "move", at = @At(value = "FIELD", target = "Lnet/minecraft/entity/Entity;posZ:D", opcode = 180))
    private double stellurgy$moveZ(Entity body) { return BodyFrameMove.scope(body) == null ? body.posZ : BodyFrameMove.scope(body).z(); }

    @Redirect(method = "move", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/World;getCollisionBoxes(Lnet/minecraft/entity/Entity;Lnet/minecraft/util/math/AxisAlignedBB;)Ljava/util/List;", ordinal = 3))
    private List<AxisAlignedBB> stellurgy$bodyBoxes(World world, Entity body, AxisAlignedBB query) {
        return BodyFrameMove.solveNativeMove(world, body, query);
    }

    @Inject(method = "move", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/World;getCollisionBoxes(Lnet/minecraft/entity/Entity;Lnet/minecraft/util/math/AxisAlignedBB;)Ljava/util/List;", ordinal = 3))
    private void stellurgy$captureNativeDisplacement(MoverType type, double x, double y, double z, CallbackInfo ci) {
        BodyFrameMove.prepareNativeMove((Entity) (Object) this, x, y, z);
    }

    @Redirect(method = "move", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/World;getCollisionBoxes(Lnet/minecraft/entity/Entity;Lnet/minecraft/util/math/AxisAlignedBB;)Ljava/util/List;", ordinal = 0))
    private List<AxisAlignedBB> stellurgy$sneakXBoxes(World world, Entity body, AxisAlignedBB query) {
        return BodyFrameMove.colliding(body) ? BodyFrameMove.obstacles(world, body, query) : world.getCollisionBoxes(body, query);
    }

    @Redirect(method = "move", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/World;getCollisionBoxes(Lnet/minecraft/entity/Entity;Lnet/minecraft/util/math/AxisAlignedBB;)Ljava/util/List;", ordinal = 1))
    private List<AxisAlignedBB> stellurgy$sneakZBoxes(World world, Entity body, AxisAlignedBB query) {
        return BodyFrameMove.colliding(body) ? BodyFrameMove.obstacles(world, body, query) : world.getCollisionBoxes(body, query);
    }

    @Redirect(method = "move", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/World;getCollisionBoxes(Lnet/minecraft/entity/Entity;Lnet/minecraft/util/math/AxisAlignedBB;)Ljava/util/List;", ordinal = 2))
    private List<AxisAlignedBB> stellurgy$sneakCornerBoxes(World world, Entity body, AxisAlignedBB query) {
        return BodyFrameMove.colliding(body) ? BodyFrameMove.obstacles(world, body, query) : world.getCollisionBoxes(body, query);
    }

    @ModifyVariable(method = "move", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/World;getCollisionBoxes(Lnet/minecraft/entity/Entity;Lnet/minecraft/util/math/AxisAlignedBB;)Ljava/util/List;", ordinal = 3, shift = At.Shift.AFTER), argsOnly = true, ordinal = 0)
    private double stellurgy$resolvedX(double ordinary) { return BodyFrameMove.resolvedComponent((Entity) (Object) this, ordinary, 0); }

    @ModifyVariable(method = "move", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/World;getCollisionBoxes(Lnet/minecraft/entity/Entity;Lnet/minecraft/util/math/AxisAlignedBB;)Ljava/util/List;", ordinal = 3, shift = At.Shift.AFTER), argsOnly = true, ordinal = 1)
    private double stellurgy$resolvedY(double ordinary) { return BodyFrameMove.resolvedComponent((Entity) (Object) this, ordinary, 1); }

    @ModifyVariable(method = "move", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/World;getCollisionBoxes(Lnet/minecraft/entity/Entity;Lnet/minecraft/util/math/AxisAlignedBB;)Ljava/util/List;", ordinal = 3, shift = At.Shift.AFTER), argsOnly = true, ordinal = 2)
    private double stellurgy$resolvedZ(double ordinary) { return BodyFrameMove.resolvedComponent((Entity) (Object) this, ordinary, 2); }

    @Redirect(method = "move", at = @At(value = "FIELD", target = "Lnet/minecraft/entity/Entity;stepHeight:F", opcode = 180))
    private float stellurgy$resolvedStep(Entity body) { return BodyFrameMove.hasResolvedContacts(body) ? 0 : body.stepHeight; }

    @Redirect(method = "move", at = @At(value = "FIELD", target = "Lnet/minecraft/entity/Entity;motionX:D", opcode = 181))
    private void stellurgy$contactVelocityX(Entity body, double value) { if (!BodyFrameMove.hasResolvedContacts(body)) body.motionX = value; }

    @Redirect(method = "move", at = @At(value = "FIELD", target = "Lnet/minecraft/entity/Entity;motionZ:D", opcode = 181))
    private void stellurgy$contactVelocityZ(Entity body, double value) { if (!BodyFrameMove.hasResolvedContacts(body)) body.motionZ = value; }

    @Redirect(method = "move", at = @At(value = "INVOKE", target = "Lnet/minecraft/block/Block;onLanded(Lnet/minecraft/world/World;Lnet/minecraft/entity/Entity;)V"))
    private void stellurgy$landOnContactNormal(Block block, World world, Entity body) { BodyFrameMove.landed(block, world, body); }

    @Redirect(method = "move", at = @At(value = "NEW", target = "(III)Lnet/minecraft/util/math/BlockPos;"))
    private BlockPos stellurgy$floor(int x, int y, int z) {
        Entity body = (Entity) (Object) this;
        BodyFrameMove.applyGroundContact(body);
        return BodyFrameMove.scope(body) == null ? new BlockPos(x, y, z) : BodyFrameMove.floor(body);
    }

    @Redirect(method = "move", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/math/BlockPos;down()Lnet/minecraft/util/math/BlockPos;"))
    private BlockPos stellurgy$fenceBelow(BlockPos floor) {
        Entity body = (Entity) (Object) this;
        return BodyFrameMove.scope(body) == null ? floor.down()
                : new BlockPos(WorldBodyFrameTick.floorPointHostBlocks(body, 1.20000000298023224D));
    }

    @Inject(method = "resetPositionToBB", at = @At("HEAD"), cancellable = true)
    private void stellurgy$restoreHostBeforeChunkRegistration(CallbackInfo ci) {
        Entity body = (Entity) (Object) this;
        if (!BodyFrameMove.colliding(body)) return;
        BodyFrameMove.restorePosition(body);
        if (body.isAddedToWorld() && !body.world.isRemote) body.world.updateEntityWithOptionalForce(body, false);
        ci.cancel();
    }

    @Redirect(method = "moveRelative", at = @At(value = "FIELD", target = "Lnet/minecraft/entity/Entity;rotationYaw:F", opcode = 180))
    private float stellurgy$bodyHeading(Entity body) {
        return WorldBodyFrameTick.headingBodyDegrees(body, body.rotationYaw);
    }
}
