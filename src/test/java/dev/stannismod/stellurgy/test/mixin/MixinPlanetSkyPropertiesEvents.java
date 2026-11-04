package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.client.render.planet.RenderPlanetarySky;
import dev.stannismod.stellurgy.dimension.DimensionProperties;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** The properties object actually used by the sky's atmospheric draw, after every provider/fallback branch. */
@Mixin(RenderPlanetarySky.class)
public abstract class MixinPlanetSkyPropertiesEvents {
    @Unique private int stellurgyTest$lastWorld = Integer.MIN_VALUE;
    @Unique private int stellurgyTest$lastProperties = Integer.MIN_VALUE;

    @Redirect(method = "render", at = @At(value = "INVOKE",
            target = "Ldev/stannismod/stellurgy/dimension/DimensionProperties;getAtmosphereDensity()I"), require = 1)
    private int stellurgyTest$propertiesUsed(DimensionProperties selected) {
        int density = selected.getAtmosphereDensity();
        int dimension = Minecraft.getMinecraft().world.provider.getDimension();
        int body = selected.getId();
        TestTrace.instrumentHere("planet_sky_properties_events");
        if (dimension != stellurgyTest$lastWorld || body != stellurgyTest$lastProperties) {
            stellurgyTest$lastWorld = dimension;
            stellurgyTest$lastProperties = body;
            TestTrace.recordHere("client_sky_properties", "\"dim\":" + dimension + ",\"propertiesDim\":" + body
                    + ",\"density\":" + density);
        }
        return density;
    }
}
