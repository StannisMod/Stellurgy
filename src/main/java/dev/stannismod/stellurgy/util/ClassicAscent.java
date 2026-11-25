package dev.stannismod.stellurgy.util;

import java.util.function.IntToDoubleFunction;

/** The discrete vertical climb used to price a classic rocket's remaining ascent. */
public final class ClassicAscent {
    private ClassicAscent() { }

    /** Forecast the fuel and installed rates actually carried by a classic rocket. */
    public static boolean loadedFuelReachesLine(dev.stannismod.stellurgy.api.StatsRocket stats,
            dev.stannismod.stellurgy.api.fuel.FuelRegistry.FuelType main, float gravityMultiplier,
            double heightBlocks, double velocityBlocksPerTick) {
        if (!dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig().rocketRequireFuel) return true;
        if (main == null || stats.getThrustToWeightRatio(gravityMultiplier) <= 1) return false;
        final int mainHave = stats.getFuelAmount(main);
        final int mainRate = stats.getFuelRate(main);
        final boolean bipropellant = main == dev.stannismod.stellurgy.api.fuel.FuelRegistry.FuelType.LIQUID_BIPROPELLANT;
        final dev.stannismod.stellurgy.api.fuel.FuelRegistry.FuelType oxidizer =
                dev.stannismod.stellurgy.api.fuel.FuelRegistry.FuelType.LIQUID_OXIDIZER;
        final int oxHave = stats.getFuelAmount(oxidizer);
        final int oxRate = stats.getFuelRate(oxidizer);
        if (mainHave > 0 && (mainRate <= 0 || bipropellant && oxHave > 0 && oxRate <= 0)) {
            dev.stannismod.stellurgy.Stellurgy.logger.warn("Classic ascent range is unknown for non-positive burn rates ({}, {}); allowing the attempt without a range guarantee", mainRate, oxRate);
            return true;
        }
        int poweredTicks = mainHave <= 0 ? 0 : (int) ((mainHave + (long) mainRate - 1) / mainRate);
        if (bipropellant) {
            poweredTicks = Math.min(poweredTicks, oxHave <= 0 ? 0 : (int) ((oxHave + (long) oxRate - 1) / oxRate));
        }
        final dev.stannismod.stellurgy.api.StatsRocket remaining = stats.copy();
        return reachesTransferLine(heightBlocks, velocityBlocksPerTick,
                dev.stannismod.stellurgy.api.StatsRocket.GRAVITY_BLOCKS_PER_TICK_SQUARED * gravityMultiplier,
                poweredTicks, step -> {
                    remaining.setFuelAmount(main, (int) (mainHave - (long) mainRate * step));
                    if (bipropellant) remaining.setFuelAmount(oxidizer, (int) (oxHave - (long) oxRate * step));
                    return remaining.getAcceleration(gravityMultiplier);
                });
    }

    /**
     * Before fuelling, judge whether any registered compatible fluid pair can
     * reach the line with full tanks. This does not select a fuel for the player.
     */
    public static boolean someFullFuelReachesLine(dev.stannismod.stellurgy.api.StatsRocket stats,
            dev.stannismod.stellurgy.api.fuel.FuelRegistry.FuelType main, float gravityMultiplier,
            double heightBlocks) {
        dev.stannismod.stellurgy.api.fuel.FuelRegistry fuels = dev.stannismod.stellurgy.api.fuel.FuelRegistry.instance;
        for (net.minecraftforge.fluids.Fluid fluid : fuels.getFluids(main)) {
            dev.stannismod.stellurgy.api.StatsRocket full = stats.withTanksFull();
            if (main == dev.stannismod.stellurgy.api.fuel.FuelRegistry.FuelType.NUCLEAR_WORKING_FLUID) {
                full.setWorkingFluid(fluid.getName());
            } else {
                full.setFuelFluid(fluid.getName());
            }
            full.setFuelRate(main, (int) (stats.getBaseFuelRate(main) * fuels.getMultiplier(main, fluid)));
            if (main == dev.stannismod.stellurgy.api.fuel.FuelRegistry.FuelType.LIQUID_BIPROPELLANT) {
                dev.stannismod.stellurgy.api.fuel.FuelRegistry.FuelType oxidizer =
                        dev.stannismod.stellurgy.api.fuel.FuelRegistry.FuelType.LIQUID_OXIDIZER;
                for (net.minecraftforge.fluids.Fluid ox : fuels.getFluids(oxidizer)) {
                    full.setOxidizerFluid(ox.getName());
                    full.setFuelRate(oxidizer, (int) (stats.getBaseFuelRate(oxidizer) * fuels.getMultiplier(oxidizer, ox)));
                    if (loadedFuelReachesLine(full, main, gravityMultiplier, heightBlocks, 0)) return true;
                }
            } else if (loadedFuelReachesLine(full, main, gravityMultiplier, heightBlocks, 0)) return true;
        }
        return false;
    }

    /**
     * Powered steps burn before accelerating, followed by unpowered upward coast.
     * The caller supplies the acceleration after each numbered burn, starting at 1.
     * Height is displacement to the transfer line, velocity is blocks/tick and
     * gravity is blocks/tick squared. Crossing, rather than equality, reaches it.
     */
    public static boolean reachesTransferLine(double heightBlocks, double velocityBlocksPerTick,
            double gravityBlocksPerTickSquared, int poweredTicks,
            IntToDoubleFunction accelerationAfterBurn) {
        if (!Double.isFinite(heightBlocks) || !Double.isFinite(velocityBlocksPerTick)
                || !Double.isFinite(gravityBlocksPerTickSquared)
                || gravityBlocksPerTickSquared < 0 || poweredTicks < 0) {
            throw new IllegalArgumentException("invalid ascent quantities");
        }
        double climbed = 0;
        double velocity = velocityBlocksPerTick;
        for (int step = 0; step < poweredTicks; step++) {
            double acceleration = accelerationAfterBurn.applyAsDouble(step + 1);
            if (!Double.isFinite(acceleration)) {
                throw new IllegalArgumentException("non-finite powered acceleration");
            }
            velocity += acceleration;
            climbed += velocity;
            if (climbed > heightBlocks) return true;
        }
        if (climbed > heightBlocks) return true;
        if (velocity <= 0) return false;
        if (gravityBlocksPerTickSquared == 0) return true;
        double risingTicks = Math.max(0, Math.ceil(velocity / gravityBlocksPerTickSquared) - 1);
        double coast = risingTicks * velocity
                - gravityBlocksPerTickSquared * risingTicks * (risingTicks + 1) / 2;
        return climbed + coast > heightBlocks;
    }
}
