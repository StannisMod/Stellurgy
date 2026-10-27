package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.EnergyStore;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.FluidStored;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * TilePump drains an adjacent
 * Forge-fluid source block into its internal tank.
 *
 * <p>Production:
 * {@link dev.stannismod.stellurgy.tile.TilePump#performFunction} calls
 * {@code getNextBlockLocation} which walks straight down from the pump
 * through air until it hits a non-air block, then — only if that block
 * {@code instanceof IFluidBlock} — drains it via {@code IFluidBlock.drain}
 * into the tank. Drain frequency depends on stored energy: at full
 * energy {@code getFrequencyFromPower} returns 1 (fires every tick).</p>
 *
 * <p><b>Why a Stellurgy fluid, not vanilla water:</b> the pump gates every
 * drain on {@code worldBlock instanceof IFluidBlock} (TilePump lines
 * 102 / 120 / 158). Vanilla {@code Blocks.WATER} is a {@code BlockLiquid}
 * and does NOT implement Forge's {@code IFluidBlock} — so the pump can
 * never drain vanilla water (this is why the original water-based draft
 * was @Ignore'd: it misdiagnosed the empty tank as a placement issue
 * when the block simply isn't an IFluidBlock). Stellurgy's own fluids
 * ({@code stellurgy:rocketFuel} etc.) extend
 * {@code BlockFluidClassic} &rarr; ARE {@code IFluidBlock}, and a meta-0
 * placement is a drainable source ({@code BlockFluidClassic.canDrain}
 * returns true for LEVEL==0). Observed: the pump does
 * not drain vanilla water.</p>
 *
 * <p>Pinned: a powered pump with a Stellurgy Forge-fluid source block below
 * it has &gt;0 mB in its tank after a tick budget. Player-visible:
 * pump's tank GUI fills up.</p>
 */
public class TilePumpFillsFromAdjacentWaterSourceTest extends AbstractSharedServerTest {

    private static final int PX = 6300;
    private static final int PY = FixtureSite.OPEN_AIR_Y;
    private static final int PZ = 6300;


    /** Pins INV-INFRA-22 (A pump above an adjacent water source fills its tank ( 0 mB) within ~60 ticks). */
    @Pins("INV-INFRA-22")
    @RedWitness(member = "TilePump#performFunction", at = "if (fStack != null) tank.fill(fStack, true);",
            replacedBy = "",
            fails = "pump's tank must contain fluid after 60 ticks", on = "2026-10-19")
    @Test
    public void poweredPumpDrainsAdjacentFluidSource() throws Exception {
        // Place pump.
        ok("stellurgytest place 0 " + PX + " " + PY + " " + PZ
                + " stellurgy:blockPump");

        // Place a Stellurgy Forge-fluid source (rocketFuel, non-gaseous) directly
        // below. meta 0 = source block (LEVEL==0 -> canDrain true). Unlike
        // vanilla water, this IS an IFluidBlock so the pump's drain gate
        // passes.
        ok("stellurgytest place 0 " + PX + " " + (PY - 1) + " " + PZ
                + " stellurgy:rocketFuel");

        // Inject 1000 RF — pump's max energy (constructor super(1000)).
        // Full energy -> getFrequencyFromPower() returns 1 -> canPerformFunction
        // passes the worldTime % freq gate every tick.
        ok("stellurgytest energy inject 0 " + PX + " " + PY + " " + PZ + " 1000");

        // Force-tick the pump. Each qualifying tick drains the source into
        // the tank.
        Reply ticked = act("stellurgytest tile force-tick 0 " + PX + " " + PY + " " + PZ + " 60");
        assertTrue("probe must succeed: resp=" + ticked, ticked.ok());

        // Read pump's tank state via the standard fluid stored probe.
        String stored = read("stellurgytest fluid stored 0 "
                + PX + " " + PY + " " + PZ).raw();
        // The first tank holding any fluid at all: the band pinned below is "> 0", not a particular
        // fluid, so the reader asks each tank rather than matching one expression across two fields.
        FluidStored tanks = FluidStored.of(stored);
        int amount = 0;
        for (int i = 0; i < tanks.count(); i++) {
            if (tanks.fluid(i) != null) {
                amount = tanks.amount(i);
                break;
            }
        }
        assertTrue("pump's tank must contain fluid after 60 ticks "
                        + "(the player-visible 'pump fills from adjacent "
                        + "fluid source' contract); stored=" + stored,
                amount > 0);
        assertTrue("fluid amount must be > 0; actual=" + amount,
                amount > 0);
    }

    /**
     * Pump updates driven per act: more than twice the pump's own working interval
     * ({@code TilePump.PUMP_INTERVAL_TICKS}, 25), so a run of consecutive updates crosses at least two of
     * the ticks on which it decides whether to work — whatever its own tick counter stood at.
     */
    private static final int PUMP_UPDATES = 60;

    /**
     * A pump spends energy only when it has a source to drain (INV-INFRA-23): over the stone it stands
     * above it keeps every unit it holds, and the same pump, the stone under it swapped for a water source,
     * spends.
     *
     * <p>The pump is powered (1000 units, far above one operation), its tank is empty and nothing powers
     * it by redstone, so on each of its working ticks the only gate left is the source. The act is the
     * pump's own update ({@code tile force-tick}, {@value #PUMP_UPDATES} in a row), and the energy is read
     * immediately before and after it. The spending half is the precondition that makes the keeping half
     * mean something: it is the same instrument on the same pump, showing a working tick DOES spend.</p>
     *
     * <p>What this does not see: how much one operation costs (a tuned number, not the contract), the
     * drain itself (INV-INFRA-22's subject), or a source that is there but out of reach.</p>
     */
    @Pins("INV-INFRA-23")
    @RedWitness(verdict = "keeps", member = "TilePump#canPerformFunction", at = "return !cache.isEmpty();",
            replacedBy = "return true;",
            fails = "a pump with no source below it must keep its energy", on = "2026-10-26")
    @RedWitness(verdict = "spends", member = "TilePump#canPerformFunction", at = "return !cache.isEmpty();",
            replacedBy = "return false;",
            fails = "the same pump over a water source must spend energy", on = "2026-10-26")
    @Test
    public void aPumpSpendsNoEnergyUntilItHasASourceToDrain() throws Exception {
        FixtureSite site = clearedSite(0, 4, "a pump over a stone floor");
        int floorY = site.y + 1;
        int pumpY = site.y + 3;
        int x = site.x + 2;
        int z = site.z + 2;
        arrange("stellurgytest fill " + site.dim + " " + site.x + " " + site.y + " " + site.z + " "
                + (site.x + 4) + " " + floorY + " " + (site.z + 4) + " minecraft:stone")
                .requireOk("the stone the pump stands above");
        arrange("stellurgytest place " + site.dim + " " + x + " " + pumpY + " " + z + " stellurgy:blockPump")
                .requireOk("the pump");
        arrange("stellurgytest energy inject " + site.dim + " " + x + " " + pumpY + " " + z + " 1000")
                .requireOk("the pump's energy");
        FluidStored tank = FluidStored.of(read("stellurgytest fluid stored " + site.dim + " " + x + " " + pumpY
                + " " + z).raw());
        requireArranged("the pump's tank must start empty, so a full tank cannot be what stops it: " + tank,
                tank.count() > 0 && tank.fluid(0) == null);

        long beforeStone = pumpEnergy(site.dim, x, pumpY, z);
        // Whether this is enough for an operation is not asserted here with a number of its own: the spending
        // half below runs on this same store, so a store too small to work would show there.
        requireArranged("the pump must hold energy: " + beforeStone, beforeStone > 0);
        act("stellurgytest tile force-tick " + site.dim + " " + x + " " + pumpY + " " + z + " " + PUMP_UPDATES)
                .requireOk("the pump's updates over stone");
        long afterStone = pumpEnergy(site.dim, x, pumpY, z);

        arrange("stellurgytest place " + site.dim + " " + x + " " + floorY + " " + z + " minecraft:water")
                .requireOk("a water source under the pump");
        long beforeWater = pumpEnergy(site.dim, x, pumpY, z);
        act("stellurgytest tile force-tick " + site.dim + " " + x + " " + pumpY + " " + z + " " + PUMP_UPDATES)
                .requireOk("the pump's updates over water");
        long afterWater = pumpEnergy(site.dim, x, pumpY, z);

        assertEquals("a pump with no source below it must keep its energy over " + PUMP_UPDATES + " updates",
                beforeStone, afterStone);
        assertTrue("the same pump over a water source must spend energy over " + PUMP_UPDATES + " updates ("
                + beforeWater + " -> " + afterWater + ")", afterWater < beforeWater);
    }

    private long pumpEnergy(int dim, int x, int y, int z) throws Exception {
        return EnergyStore.at(c -> read(c).raw(), dim, x, y, z).requireEnergy("the pump's store").stored();
    }

    private void ok(String cmd) throws Exception {
        String resp = arrange(cmd).raw();
        assertTrue("probe must succeed: cmd='" + cmd + "' resp=" + resp,
                Reply.of(resp).ok());
    }
}
