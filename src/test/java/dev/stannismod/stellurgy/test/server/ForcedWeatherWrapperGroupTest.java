package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.DimWeather;
import dev.stannismod.stellurgy.test.client.GameDirSeed;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertFalse;

/**
 * The per-dimension {@code WorldInfo} wrapper under the operator's FORCE flag
 * ({@code forcePlanetWeatherWorldInfoWrapper}): the decisions {@code PlanetWeatherManager#shouldWrap} still
 * makes when the flag tells it to wrap every secondary dimension.
 *
 * <p><b>Why a group of its own.</b> The premise is a flag read when a world LOADS, and the overworld loads
 * once, at boot — so the flag has to be in the config the server starts with, and it then changes the wrap
 * decision for every world this server ever loads. {@link PerDimWorldInfoMasterToggleTest} judges the
 * wrapper with the flag at its shipped default, and a forced flag would answer its planet check for it; the
 * two premises cannot share one server.</p>
 *
 * <p>What it does not see: whether a wrapped or unwrapped world's weather then behaves differently (that is
 * the weather cycle's own contract), and the client's view of either world.</p>
 */
public class ForcedWeatherWrapperGroupTest extends AbstractSharedServerTest {

    /** The nether: a secondary dimension that is no Stellurgy planet, so only the force flag wraps it. */
    private static final int NETHER = -1;
    private static final int OVERWORLD = 0;

    @Override
    protected void seedGameDirectory(GameDirSeed seed) {
        seed.config("planet", "B:forcePlanetWeatherWorldInfoWrapper", true, ForcedWeatherWrapperGroupTest.class);
    }

    /** One world's sky as the probe reads it, refusing a world it could not bring up. */
    private DimWeather weather(int dim) throws Exception {
        return DimWeather.forDim(c -> arrange(c).raw(), dim).requireDim(dim);
    }

    /**
     * Pins INV-WGEN-16's first half: the wrapper decision never wraps the overworld or the space dimension,
     * even when the force flag asks it to wrap every secondary world. The nether, which nothing but the
     * flag would wrap, is read first on the same instrument: it shows the flag is in force and that the
     * reading can tell a wrapped world from an unwrapped one.
     */
    @Pins("INV-WGEN-16")
    @RedWitness(verdict = "the overworld", member = "PlanetWeatherManager#shouldWrap",
            at = "if (dim == 0) return false;", replacedBy = "",
            fails = "the overworld must keep the save's own WorldInfo", on = "2026-10-26")
    @RedWitness(verdict = "the space dimension", member = "PlanetWeatherManager#shouldWrap",
            at = "if (dim == cfg.spaceDimId) return false;", replacedBy = "",
            fails = "the space dimension must keep an unwrapped WorldInfo", on = "2026-10-26")
    @Test
    public void theForcedWrapperLeavesTheOverworldAndTheSpaceDimensionUnwrapped() throws Exception {
        int spaceDim = read("stellurgytest client space-dim").integer("spaceDimId");
        requireArranged("the space dimension must be a world of its own, not the overworld or the nether: "
                + spaceDim, spaceDim != OVERWORLD && spaceDim != NETHER);

        DimWeather nether = weather(NETHER);
        requireArranged("the force flag must be in force, or nothing below is about it: the nether, which only"
                + " the flag wraps, reads " + nether.worldInfoClass(), nether.usesStellurgyWorldInfo());

        DimWeather overworld = weather(OVERWORLD);
        assertFalse("the overworld must keep the save's own WorldInfo under the force flag, got "
                + overworld.worldInfoClass(), overworld.usesStellurgyWorldInfo());

        DimWeather space = weather(spaceDim);
        assertFalse("the space dimension must keep an unwrapped WorldInfo under the force flag (dim "
                + spaceDim + "), got " + space.worldInfoClass(), space.usesStellurgyWorldInfo());
    }
}
