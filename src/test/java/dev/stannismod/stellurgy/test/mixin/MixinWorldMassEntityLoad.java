package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.entity.Entity;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Records an entity addition's actual caller chain inside an explicitly watched mass read. The flag
 * belongs to this world and the probe brackets it with finally, so ordinary spawns pay no stack walk.
 */
@Mixin(World.class)
public abstract class MixinWorldMassEntityLoad {
    @Unique
    private boolean stellurgyTest$watchMassLoads;

    @Unique
    public void stellurgyTest$watchMassLoads(boolean watch) {
        stellurgyTest$watchMassLoads = watch;
        if (watch) {
            TestTrace.instrument((World) (Object) this, "crew_mass_entity_load");
        }
    }

    @Inject(method = "onEntityAdded", at = @At("HEAD"), require = 1)
    private void stellurgyTest$entityLoadedDuringCrewRead(Entity entity, CallbackInfo ci) {
        World world = (World) (Object) this;
        if (world.isRemote || !stellurgyTest$watchMassLoads) {
            return;
        }
        boolean crew = false;
        boolean lava = false;
        boolean chunk = false;
        StringBuilder chain = new StringBuilder();
        for (StackTraceElement frame : Thread.currentThread().getStackTrace()) {
            crew |= frame.getClassName().equals("dev.stannismod.stellurgy.integration.vs.ShipHullMass")
                    && frame.getMethodName().equals("addCrew");
            lava |= frame.getClassName().equals("net.minecraft.entity.Entity")
                    && frame.getMethodName().equals("isInLava");
            chunk |= frame.getClassName().equals("net.minecraft.world.chunk.Chunk")
                    && frame.getMethodName().equals("onLoad");
            if (chain.length() > 0) {
                chain.append(',');
            }
            chain.append('"').append(TestTrace.json(frame.getClassName() + "#" + frame.getMethodName())).append('"');
        }
        if (crew) {
            TestTrace.instrument(world, "crew_mass_entity_load");
            TestTrace.record(world, "crew_mass_entity_loaded", "\"entity\":\"" + entity.getUniqueID()
                    + "\",\"viaLava\":" + lava + ",\"chunkLoad\":" + chunk
                    + ",\"thread\":\"" + TestTrace.json(Thread.currentThread().getName())
                    + "\",\"chain\":[" + chain + "]");
        }
    }
}
