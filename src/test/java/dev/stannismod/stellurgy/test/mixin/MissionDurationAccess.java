package dev.stannismod.stellurgy.test.mixin;

@org.spongepowered.asm.mixin.Mixin(value = dev.stannismod.stellurgy.mission.MissionResourceCollection.class, remap = false)
public interface MissionDurationAccess {
    @org.spongepowered.asm.mixin.gen.Accessor("duration") long stellurgyTest$duration();
}
