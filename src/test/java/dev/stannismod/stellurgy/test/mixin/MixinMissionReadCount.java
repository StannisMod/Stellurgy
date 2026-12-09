package dev.stannismod.stellurgy.test.mixin;

@org.spongepowered.asm.mixin.Mixin(value = dev.stannismod.stellurgy.mission.MissionResourceCollection.class, remap = false)
public abstract class MixinMissionReadCount implements dev.stannismod.stellurgy.test.trace.MissionReadCount {
    @org.spongepowered.asm.mixin.Unique private int stellurgyTest$reads;

    @org.spongepowered.asm.mixin.injection.Inject(method = "readFromNBT", at = @org.spongepowered.asm.mixin.injection.At("HEAD"), require = 1)
    private void stellurgyTest$reading(net.minecraft.nbt.NBTTagCompound nbt, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        stellurgyTest$reads++;
    }

    @Override public int stellurgyTest$readCount() { return stellurgyTest$reads; }
}
