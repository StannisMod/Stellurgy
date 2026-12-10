package dev.stannismod.stellurgy.command.test;

import micdoodle8.mods.galacticraft.api.event.oxygen.GCCoreOxygenSuffocationEvent;
import net.minecraft.entity.EntityLivingBase;
import net.minecraftforge.common.MinecraftForge;

/**
 * The probe's reach into GalactiCraft, in a class of its own so that no GalactiCraft type is loaded on a
 * server without the mod: {@code TestProbeCommand} calls in here only after {@code Loader.isModLoaded}
 * answered yes (the rule every foreign entry point of the mod keeps).
 */
final class GalacticraftProbe {

    private GalacticraftProbe() {
    }

    /**
     * Post GalactiCraft's own "this entity is about to suffocate" event for {@code entity} on the Forge bus,
     * as GalactiCraft's oxygen tick posts it, and answer whether a subscriber CANCELLED it -- which decides,
     * in GalactiCraft, whether the suffocation damage follows. The probe decides nothing: whoever is
     * subscribed does.
     */
    static boolean suffocationCancelled(EntityLivingBase entity) {
        GCCoreOxygenSuffocationEvent.Pre event = new GCCoreOxygenSuffocationEvent.Pre(entity);
        MinecraftForge.EVENT_BUS.post(event);
        return event.isCanceled();
    }
}
