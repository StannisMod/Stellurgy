package dev.stannismod.stellurgy.world.provider;

import dev.stannismod.stellurgy.Stellurgy;
import dev.stannismod.stellurgy.api.StellurgyBiomes;
import dev.stannismod.stellurgy.api.StellurgyConfiguration;
import dev.stannismod.stellurgy.api.stations.ISpaceObject;
import dev.stannismod.stellurgy.client.render.planet.RenderSpaceSky;
import dev.stannismod.stellurgy.client.render.planet.RenderSpaceTravelSky;
import dev.stannismod.stellurgy.dimension.DimensionManager;
import dev.stannismod.stellurgy.dimension.DimensionProperties;
import dev.stannismod.stellurgy.entity.EntityRocket;
import dev.stannismod.stellurgy.stations.SpaceObjectManager;
import dev.stannismod.stellurgy.stations.SpaceStationObject;
import dev.stannismod.stellurgy.util.AstronomicalBodyHelper;
import dev.stannismod.stellurgy.world.ChunkProviderSpace;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.biome.BiomeProviderSingle;
import net.minecraft.world.gen.IChunkGenerator;
import net.minecraftforge.client.IRenderHandler;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import javax.annotation.Nullable;

public class WorldProviderSpace extends WorldProviderPlanet {
    private IRenderHandler skyRender;

    @Override
    public double getHorizon() {
        return 0;
    }

    //TODO: figure out celestial angle from coords

    @Override
    public boolean isPlanet() {
        return false;
    }


    public int getAverageGroundLevel() {
        return 0;
    }

    @Override
    public IChunkGenerator createChunkGenerator() {
        return new ChunkProviderSpace(this.world, this.world.getSeed());
    }

    @Override
    @SideOnly(Side.CLIENT)
    public IRenderHandler getSkyRenderer() {

        //Maybe a little hacky
        EntityPlayerSP player = Minecraft.getMinecraft().player;
        if (player != null) {
            Entity e = player.getRidingEntity();
            if (e instanceof EntityRocket) {
                if (((EntityRocket) e).getInSpaceFlight()) {
                    if (!(skyRender instanceof RenderSpaceTravelSky))
                        skyRender = new RenderSpaceTravelSky();
                    return skyRender;
                }
            }
        }


        if (StellurgyConfiguration.getCurrentConfig().stationSkyOverride)
            return (skyRender == null || !(skyRender instanceof RenderSpaceSky)) ? skyRender = new RenderSpaceSky() : skyRender;

        return super.getSkyRenderer();
    }

    @Override
    public float getAtmosphereDensity(BlockPos pos) {
        return 0;
    }

    @Override
    public float calculateCelestialAngle(long worldTime, float p_76563_3_) {
        return Stellurgy.proxy.calculateCelestialAngleSpaceStation();
    }

    @Override
    public float getSunBrightness(float partialTicks) {
        DimensionProperties properties = getDimensionProperties(Minecraft.getMinecraft().player.getPosition());
        SpaceStationObject spaceStation = (SpaceStationObject) getSpaceObject(Minecraft.getMinecraft().player.getPosition());

        if (spaceStation != null) {
            //Vary brightness depending upon sun luminosity and planet distance
            //This takes into account how eyes work, that they're not linear in sensing light
            float preWarpBrightnessMultiplier = (float) AstronomicalBodyHelper.getPlanetaryLightLevelMultiplier(AstronomicalBodyHelper.getStellarBrightness(properties.getStar(), properties.getSolarOrbitalDistance()));
            //Warp is no light, because there are no stars
            return (spaceStation.isWarping()) ? (float) 0.0 : preWarpBrightnessMultiplier * world.getSunBrightnessBody(partialTicks);
        }
        return 0;
    }

    @Override
    protected void init() {
        this.hasSkyLight = true;
        world.getWorldInfo().setTerrainType(Stellurgy.instance.spaceWorldType);

        this.biomeProvider = new BiomeProviderSingle(StellurgyBiomes.spaceBiome);//new ChunkManagerPlanet(worldObj, worldObj.getWorldInfo().getGeneratorOptions(), DimensionManager.getInstance().getDimensionProperties(worldObj.provider.getDimension()).getBiomes());

    }

    public ISpaceObject getSpaceObject(BlockPos pos) {
        // Stations live only in the station dimension. Slot worlds share this provider through
        // WorldProviderSpaceSlot and their block coords are CELL coords, so a position whose cell
        // happens to match a station's spiral grid cell resolved to that station here — handing a
        // loose body in an empty cell the station's device gravity and brightness, because the
        // lookup was world-blind. Asking from any other dimension answers no station.
        if (getDimension() != StellurgyConfiguration.getCurrentConfig().spaceDimId) {
            return null;
        }
        return SpaceObjectManager.getSpaceManager().getSpaceStationFromBlockCoords(pos);
    }

    @Override
    public double getGravitationalMultiplier(@Nullable BlockPos pos) {
        boolean stationDim = getDimension() == StellurgyConfiguration.getCurrentConfig().spaceDimId;
        if (!stationDim) {
            // A slot world — this provider or its WorldProviderSpaceSlot subclass, on a pool dim:
            // the framing body's captured law (C24 BODY-19), radial about the world's origin, where
            // the body sits, so the world's block coords ARE the distance from it, one chart block
            // (250 m) at a time. A cell with no law is weightless by absence: void, hyperspace, a
            // scratch store, a body that is not a sphere.
            dev.stannismod.stellurgy.environment.PointMassGravity law =
                    dev.stannismod.stellurgy.space.CellGravity.lawFor(world);
            if (law == null) {
                return 0.0d;
            }
            if (pos == null) {
                // The position-less baseline read: the law's surface value, the strongest gravity
                // the dimension offers — the convention a planet's dimension baseline keeps.
                return law.surfacePerG();
            }
            double distanceBlocks = Math.sqrt(pos.getX() * (double) pos.getX()
                    + pos.getY() * (double) pos.getY()
                    + pos.getZ() * (double) pos.getZ());
            return law.perGAt(distanceBlocks * AstronomicalBodyHelper.METRES_PER_CHART_BLOCK);
        }
        // The station dimension: a station's own device gravity inside its footprint, nothing
        // outside it. The flat tenth-of-a-gee open space used to answer here was a stand-in — open
        // space is not a body, and there is nothing to fall towards.
        if (pos != null) {
            ISpaceObject station = getSpaceObject(pos);
            if (station != null) {
                return station.getProperties().getGravitationalMultiplier();
            }
        }
        return 0.0d;
    }

    @Override
    public DimensionProperties getDimensionProperties(@Nullable BlockPos pos) {
        if (pos != null) {
            ISpaceObject spaceObject = getSpaceObject(pos);
            if (spaceObject != null)
                return (DimensionProperties) spaceObject.getProperties();
        }
        return DimensionManager.getInstance().getDefaultSpaceProperties();
    }
}
