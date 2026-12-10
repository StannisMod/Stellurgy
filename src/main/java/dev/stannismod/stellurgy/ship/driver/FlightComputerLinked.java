package dev.stannismod.stellurgy.ship.driver;

import net.minecraft.util.math.BlockPos;

/** A component link that survives rigid relocation of a ship's blocks. */
public interface FlightComputerLinked {
    void linkToFlightComputer(BlockPos computer);
    BlockPos getFlightComputerPos();
}
