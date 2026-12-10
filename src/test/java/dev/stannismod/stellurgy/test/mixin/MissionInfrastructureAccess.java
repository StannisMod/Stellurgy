package dev.stannismod.stellurgy.test.mixin;

@org.spongepowered.asm.mixin.Mixin(value = dev.stannismod.stellurgy.mission.MissionResourceCollection.class, remap = false)
public interface MissionInfrastructureAccess {
    @org.spongepowered.asm.mixin.gen.Accessor("infrastructureCoords")
    java.util.LinkedList<dev.stannismod.stellurgy.libvulpes.util.HashedBlockPosition> stellurgyTest$infrastructure();
    @org.spongepowered.asm.mixin.gen.Accessor("invalidRocketStorage") boolean stellurgyTest$invalidStorage();
}
