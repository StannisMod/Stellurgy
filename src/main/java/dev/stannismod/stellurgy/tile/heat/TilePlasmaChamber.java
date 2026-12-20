package dev.stannismod.stellurgy.tile.heat;

import dev.stannismod.stellurgy.api.StellurgyConfiguration;
import dev.stannismod.stellurgy.subsystem.heat.HeatNetwork;

/**
 * The thermal mass of one plasma-chamber wall block: what the torch's absorbed share lands in
 * while the field holds, and what the incident share cooks once it does not. A lump of
 * titanium aluminide sized by its own config knob, at the pipe's own scale — a chamber is
 * structure first and plumbing second, and a loop that cools it keeps the whole wall.
 */
public class TilePlasmaChamber extends TileHeatLoopBlock {

    @Override
    public int getHeatCapacity() {
        if (!HeatNetwork.enabled()) {
            return 0;
        }
        return Math.max(0, StellurgyConfiguration.getCurrentConfig().shipHeatPlasmaChamberCapacity);
    }
}
