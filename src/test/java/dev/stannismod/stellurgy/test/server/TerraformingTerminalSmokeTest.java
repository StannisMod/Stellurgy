package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.MachineInfo;
import dev.stannismod.stellurgy.test.Reply;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * {@code TileTerraformingTerminal} smoke contracts.
 *
 * <p>The terraforming terminal is the player-facing block that takes
 * a BiomeChanger satellite chip in its inventory slot 0 and (under
 * redstone power) drives biome mutation on the current dim. Existing
 * coverage:</p>
 *
 * <ul>
 *   <li>{@code TileMachineDepthTest} pins the block's registry name +
 *       tile-class identity.</li>
 *   <li>{@code SatelliteTypeBehaviourTest} pins the biome-changer
 *       satellite's tickEntity / queue behaviour.</li>
 * </ul>
 *
 * <p>The gap was the terminal's <b>intermediary role</b>: place the
 * block &rarr; wire to satellite + redstone &rarr; drive biome mutation.</p>
 *
 * <p>This test pins the SMOKE surface that doesn't require a real
 * BiomeChanger chip fixture:</p>
 *
 * <ul>
 *   <li>Block places + reports the right tile class.</li>
 *   <li>Tick without inventory contents (no chip) &rarr; no crash + tile
 *       remains queryable.</li>
 *   <li>Tick with redstone but no chip &rarr; still no crash (the
 *       {@code hasValidBiomeChanger} guard short-circuits the
 *       satellite-energy-drain branch).</li>
 * </ul>
 *
 * <p>The deeper "chip-in-slot + redstone + power &rarr; biome actually
 * changes" contract needs a BiomeChanger satellite chip with NBT-
 * embedded satellite-id pointing at a registered satellite with a
 * loaded battery. That fixture would duplicate
 * {@code SatelliteTypeBehaviourTest}'s setup; deferred to a follow-up
 * if a regression in the bridge-layer ever motivates the deeper pin.</p>
 */
public class TerraformingTerminalSmokeTest extends AbstractSharedServerTest {
    @dev.stannismod.stellurgy.test.contract.Pins("INV-SAT-09")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "TileTerraformingTerminal#hasCapability",
            at = "if (capability == CapabilityEnergy.ENERGY) return false;",
            replacedBy = "if (capability == CapabilityEnergy.ENERGY) return true;",
            fails = "the terminal must not advertise an energy capability", on = "2026-11-25")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "TileTerraformingTerminal#getCapability",
            at = "if (capability == CapabilityEnergy.ENERGY) return null;",
            replacedBy = "if (capability == CapabilityEnergy.ENERGY) return super.getCapability(capability, facing);",
            fails = "the terminal must not supply an energy capability", on = "2026-11-25")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "TileTerraformingTerminal#hasCapability",
            at = "if (TeslaHandler.hasTeslaCapability(this, capability)) return false;",
            replacedBy = "if (TeslaHandler.hasTeslaCapability(this, capability)) return true;",
            fails = "the terminal must not advertise an energy capability", on = "2026-11-25")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "TileTerraformingTerminal#getCapability",
            at = "if (TeslaHandler.hasTeslaCapability(this, capability)) return null;",
            replacedBy = "if (TeslaHandler.hasTeslaCapability(this, capability)) return super.getCapability(capability, facing);",
            fails = "the terminal must not supply an energy capability", on = "2026-11-25")
    @Test public void energyPipesCannotSeeAnyTerminalEnergyCapabilityOnAnyFace() throws Exception {
        String location = plot().dim + " " + plot().x(0) + " " + dev.stannismod.stellurgy.test.FixtureSite.OPEN_AIR_Y + " " + plot().z(0);
        arrange("stellurgytest place " + location + " stellurgy:terraformingTerminal").requireOk();
        com.google.gson.JsonObject capabilities = new com.google.gson.JsonParser().parse(
                read("stellurgytest energy capabilities " + location).raw()).getAsJsonObject();
        for (String name : new String[]{"forge", "teslaConsumer", "teslaProducer", "teslaHolder"}) {
            com.google.gson.JsonObject capability = capabilities.getAsJsonObject(name);
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the actual energy API must be loaded: " + name,
                    capability.get("registered").getAsBoolean());
            for (com.google.gson.JsonElement advertised : capability.getAsJsonArray("advertised")) {
                org.junit.Assert.assertFalse("the terminal must not advertise an energy capability: " + name, advertised.getAsBoolean());
            }
            for (com.google.gson.JsonElement supplied : capability.getAsJsonArray("supplied")) {
                org.junit.Assert.assertFalse("the terminal must not supply an energy capability: " + name, supplied.getAsBoolean());
            }
        }
    }

    private static final int CY = FixtureSite.OPEN_AIR_Y;
    private static final int CZ = 9500;
    private static final int CX_BASIC    = 9500;
    private static final int CX_REDSTONE = 9700;

    @Test
    public void terminalPlacesAndTicksWithEmptyInventoryWithoutCrash() throws Exception {
        String place = arrange("stellurgytest place 0 " + CX_BASIC + " " + CY + " " + CZ
                + " stellurgy:terraformingTerminal").raw();
        assertTrue("terminal must place: " + place,
                Reply.of(place).bool("placed"));

        String info = read("stellurgytest machine info 0 " + CX_BASIC + " " + CY + " " + CZ).raw();
        assertEquals("block must produce TileTerraformingTerminal: " + info,
                "TileTerraformingTerminal", MachineInfo.of(info).tileSimpleName());

        // 40 force-ticks — drives the natural update() loop through
        // hasValidBiomeChanger=false branch repeatedly. No NPE if the
        // null-chip guards in update():135 and 141 hold.
        String tick = act("stellurgytest tile force-tick 0 " + CX_BASIC + " " + CY + " "
                + CZ + " 40").raw();
        assertTrue("force-tick on empty terminal must succeed: " + tick,
                Reply.of(tick).ok());

        String postInfo = read("stellurgytest machine info 0 " + CX_BASIC + " " + CY + " "
                + CZ).raw();
        assertEquals("tile must remain TileTerraformingTerminal after ticking: "
                        + postInfo,
                "TileTerraformingTerminal", MachineInfo.of(postInfo).tileSimpleName());
    }

    @Test
    public void terminalAdjacentToRedstoneTicksWithoutCrash() throws Exception {
        String place = arrange("stellurgytest place 0 " + CX_REDSTONE + " " + CY + " " + CZ
                + " stellurgy:terraformingTerminal").raw();
        assertTrue("terminal must place: " + place,
                Reply.of(place).bool("placed"));

        // Place a redstone block adjacent so isBlockIndirectlyGettingPowered
        // returns true. This pushes the terminal into the
        // "hasValidBiomeChanger && has_redstone" branch — guard must fail
        // (no chip in slot 0) and not crash.
        arrange("stellurgytest place 0 " + (CX_REDSTONE + 1) + " " + CY + " " + CZ
                + " minecraft:redstone_block").raw();

        String tick = act("stellurgytest tile force-tick 0 " + CX_REDSTONE + " " + CY + " "
                + CZ + " 40").raw();
        assertTrue("force-tick on redstone-powered empty terminal must succeed: "
                        + tick,
                Reply.of(tick).ok());

        String postInfo = read("stellurgytest machine info 0 " + CX_REDSTONE + " " + CY + " "
                + CZ).raw();
        assertEquals("tile must survive redstone-powered tick burst: " + postInfo,
                "TileTerraformingTerminal", MachineInfo.of(postInfo).tileSimpleName());
    }
}
