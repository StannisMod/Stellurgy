package dev.stannismod.stellurgy.mixin;

import dev.stannismod.stellurgy.gravity.WorldBodyFrameTick;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.math.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Slice;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityLivingBase.class)
public abstract class MixinLivingBodyFrame {
    @ModifyConstant(method = "travel", constant = @Constant(doubleValue = 0.9800000190734863D, ordinal = 1), require = 1)
    private double stellurgy$beginContactDamping(double multiplier) {
        WorldBodyFrameTick.beginLivingDamping((EntityLivingBase) (Object) this, multiplier);
        return multiplier;
    }

    @ModifyVariable(method = "travel", index = 4, at = @At(value = "LOAD", ordinal = 0), require = 1,
            slice = @Slice(from = @At(value = "CONSTANT", args = "doubleValue=0.9800000190734863", ordinal = 1),
                    to = @At(value = "INVOKE", target = "Lnet/minecraft/util/math/BlockPos$PooledMutableBlockPos;release()V")))
    private float stellurgy$contactTangentDamping(float multiplier) {
        WorldBodyFrameTick.readLivingTangentDamping((EntityLivingBase) (Object) this, multiplier);
        return multiplier;
    }

    @Inject(method = "travel", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/math/BlockPos$PooledMutableBlockPos;release()V"), require = 1)
    private void stellurgy$finishContactDamping(float strafe, float vertical, float forward, CallbackInfo ci) {
        WorldBodyFrameTick.finishLivingDamping((EntityLivingBase) (Object) this);
    }

    @ModifyConstant(method = "travel", constant = @Constant(doubleValue = 0.08D), require = 1)
    private double stellurgy$airGravity(double pull) {
        return WorldBodyFrameTick.livingGravityMagnitude((EntityLivingBase) (Object) this, pull);
    }

    @ModifyConstant(method = "travel", constant = @Constant(doubleValue = -0.08D), require = 1)
    private double stellurgy$elytraGravity(double pull) {
        return -WorldBodyFrameTick.livingGravityMagnitude((EntityLivingBase) (Object) this, -pull);
    }

    @ModifyConstant(method = "travel", constant = @Constant(doubleValue = 0.02D), require = 2)
    private double stellurgy$fluidGravity(double pull) {
        return WorldBodyFrameTick.livingGravityMagnitude((EntityLivingBase) (Object) this, pull);
    }
    @Redirect(method = "travel", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/math/BlockPos$PooledMutableBlockPos;retain(DDD)Lnet/minecraft/util/math/BlockPos$PooledMutableBlockPos;"))
    private BlockPos.PooledMutableBlockPos stellurgy$floor(double x, double y, double z) {
        EntityLivingBase body = (EntityLivingBase) (Object) this;
        if (!WorldBodyFrameTick.updating(body)) return BlockPos.PooledMutableBlockPos.retain(x, y, z);
        net.minecraft.util.math.Vec3d floor = WorldBodyFrameTick.floorPointHostBlocks(body, 1.0);
        return BlockPos.PooledMutableBlockPos.retain(floor.x, floor.y, floor.z);
    }

    @Redirect(method = "travel", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/math/BlockPos$PooledMutableBlockPos;setPos(DDD)Lnet/minecraft/util/math/BlockPos$PooledMutableBlockPos;"))
    private BlockPos.PooledMutableBlockPos stellurgy$floorAfterInput(BlockPos.PooledMutableBlockPos position, double x, double y, double z) {
        EntityLivingBase body = (EntityLivingBase) (Object) this;
        if (!WorldBodyFrameTick.updating(body)) return position.setPos(x, y, z);
        net.minecraft.util.math.Vec3d floor = WorldBodyFrameTick.floorPointHostBlocks(body, 1.0);
        return position.setPos(floor.x, floor.y, floor.z);
    }

    @Redirect(method = {"moveRelative", "jump"}, at = @At(value = "FIELD", target = "Lnet/minecraft/entity/EntityLivingBase;rotationYaw:F", opcode = 180))
    private float stellurgy$heading(EntityLivingBase body) {
        return WorldBodyFrameTick.headingBodyDegrees(body, body.rotationYaw);
    }
}
