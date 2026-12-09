package dev.stannismod.stellurgy.test.server;

import com.github.stannismod.forge.testing.junit.AbstractMechanicsTest;
import com.github.stannismod.forge.testing.server.RealDedicatedServerHarness;
import com.github.stannismod.forge.testing.server.ServerRoot;
import com.github.stannismod.forge.testing.server.TestClient;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.client.GameDirSeed;
import dev.stannismod.stellurgy.test.contract.OwnBoot;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertTrue;

/** The library assigns its multiplier once during preInit from a separate startup file. */
@OwnBoot(reason = OwnBoot.Reason.STARTUP_FILE)
public class MultiblockStartupPowerMultiplierTest extends AbstractMechanicsTest {
    private final int startupPowerMultiplier = 3;
    private TestClient client;

    @Pins("INV-LVP-14")
    @RedWitness(member = "TileMultiPowerConsumer#requiredPowerPerTick", at = "powerPerTick*getPowerMultiplier()", replacedBy = "powerPerTick",
            fails = "insufficient scaled power must leave work and storage unchanged", on = "2026-11-27")
    @RedWitness(member = "TileMultiblockMachine#update", at = "hasEnergy(requiredPowerPerTick())", replacedBy = "hasEnergy(powerPerTick)",
            fails = "insufficient scaled power must leave work and storage unchanged", on = "2026-11-27")
    @RedWitness(member = "TileMultiPowerConsumer#update", at = "hasEnergy(requiredPowerPerTick())", replacedBy = "hasEnergy(powerPerTick)",
            fails = "insufficient scaled power must leave work and storage unchanged", on = "2026-11-27")
    @RedWitness(member = "TileMultiPowerConsumer#usedPowerPerTick", at = "return requiredPowerPerTick();", replacedBy = "return powerPerTick;",
            fails = "funded work must advance once and pay the scaled cost", on = "2026-11-27")
    @RedWitness(member = "TileAtmosphereTerraformer#onRunningPoweredTick", at = "useEnergy(usedPowerPerTick());", replacedBy = "useEnergy(powerPerTick);",
            fails = "funded work must advance once and pay the scaled cost", on = "2026-11-27")
    @RedWitness(member = "TileMultiPowerConsumer#onRunningPoweredTick", at = "currentTime++;", replacedBy = "",
            fails = "funded work must advance once and pay the scaled cost", on = "2026-11-27")
    @RedWitness(member = "TileAtmosphereTerraformer#onRunningPoweredTick", at = "currentTime++;", replacedBy = "",
            fails = "funded work must advance once and pay the scaled cost", on = "2026-11-27")
    @RedWitness(member = "TileAstrobodyDataProcessor#update", at = "this.hasEnergy(this.requiredPowerPerTick())", replacedBy = "this.hasEnergy(this.powerPerTick)",
            fails = "insufficient scaled power must leave work and storage unchanged", on = "2026-11-27")
    @RedWitness(member = "TileAstrobodyDataProcessor#update", at = "this.useEnergy(this.usedPowerPerTick());", replacedBy = "this.useEnergy(this.powerPerTick);",
            fails = "funded work must advance once and pay the scaled cost", on = "2026-11-27")
    @RedWitness(member = "TileAstrobodyDataProcessor#onRunningPoweredTick", at = "atmosphereProgress++;", replacedBy = "atmosphereProgress += 0;",
            fails = "funded work must advance once and pay the scaled cost", on = "2026-11-27")
    @Test
    public void aStartupMultiplierControlsAdmissionAndSpendingForRecipesAndTerraforming() throws Exception {
        ServerRoot root = ServerRoot.fresh("multiblock-power-multiplier-").seed(new GameDirSeed()
                .libVulpesConfig("general", "I:PowerMultiplier", startupPowerMultiplier, getClass())
                .config("general", "B:EnableTerraforming", true, getClass())
                .config("general", "B:TerraformerRequiresFluids", false, getClass()));
        try (RealDedicatedServerHarness server = RealDedicatedServerHarness.startWith(harnessBoot(), root, true)) {
            client = server.client();
            for (int region = 0; region < 3; region++) {
                boolean recipeMachine = region == 0;
                boolean researchMachine = region == 2;
                FixtureSite site = FixtureSite.openAir(0, 4096 + region * 96, 4096);
                for (int cx = (site.x - 32) >> 4; cx <= (site.x + 32) >> 4; cx++) {
                    for (int cz = (site.z - 32) >> 4; cz <= (site.z + 32) >> 4; cz++) {
                        arrange("stellurgytest chunk forceload 0 " + cx + " " + cz).requireOk();
                    }
                }
                site.requireClear(command -> arrange(command).raw(), 20, 12, "the powered fixture and all its ports stand in open air");
                MachineRecipeEndToEndKit.FixturePositions recipePorts = null;
                Reply built;
                if (recipeMachine) {
                    recipePorts = MachineRecipeEndToEndKit.placeFixture(client, "lathe", site.x, site.y, site.z);
                    built = Reply.of(recipePorts.fullResp);
                } else {
                    built = arrange("stellurgytest fixture multiblock " + (researchMachine ? "planet-analyser" : "terraformer")
                            + " 0 " + site.x + " " + site.y + " " + site.z);
                }
                built.requireOk();
                if (!researchMachine) {
                    for (int[] port : built.blockPosArray("powerPositions")) {
                        arrange("stellurgytest place 0 " + port[0] + " " + port[1] + " " + port[2] + " libvulpes:forgepowerinput").requireOk();
                    }
                }
                int[] pos = built.requireBlockPos("controllerPos");
                String at = "0 " + pos[0] + " " + pos[1] + " " + pos[2];
                Reply complete = act("stellurgytest machine try-complete " + at);
                complete.requireOk();
                requireArranged("the actual multiblock must form", complete.bool("isComplete"));
                act("stellurgytest machine consumer-update-with-energy " + at + " 0").requireOk();
                if (recipeMachine) {
                    MachineRecipeEndToEndKit.supplyFirstRecipe(client, "lathe", "TileLathe", recipePorts);
                }
                if (researchMachine) {
                    for (int dx = -1; dx <= 1; dx++) {
                        arrange("stellurgytest infra databus-set-data 0 " + (pos[0] + dx) + " " + (pos[1] - 1)
                                + " " + (pos[2] + 1) + " COMPOSITION 30").requireOk();
                    }
                    arrange("stellurgytest infra astrobody-load-chip " + at).requireOk();
                    act("stellurgytest infra astrobody-set-research " + at + " 1").requireOk();
                }
                arrange("stellurgytest machine set-enabled " + at + " true").requireOk();
                Reply ready = read("stellurgytest machine consumer-info " + at);
                ready.requireOk();
                requireArranged("the actual startup configuration must provide the declared nonidentity multiplier",
                        Double.compare(ready.number("multiplier"), startupPowerMultiplier) == 0);
                requireArranged("the formed consumer must have active work with room for counterfactual extra ticks",
                        ready.bool("formed") && ready.bool("enabled") && ready.integer("baseFePerTick") > 0
                                && (researchMachine || ready.integer("completionTicks") - ready.integer("progressTicks") > 1));
                int baseCost = ready.integer("baseFePerTick");
                int scaledCost = Math.multiplyExact(baseCost, startupPowerMultiplier);
                int underfunded = Math.multiplyExact(baseCost, startupPowerMultiplier - 1);
                Reply blocked = act("stellurgytest machine consumer-update-with-energy " + at + " " + underfunded);
                blocked.requireOk();
                requireArranged("the active consumer's ordinary ports must hold the exact underfunded charge",
                        blocked.bool("runningBefore") && blocked.bool("formedBefore") && blocked.integer("storedBeforeFe") == underfunded);
                assertTrue("insufficient scaled power must leave work and storage unchanged: " + blocked.raw(),
                        blocked.integer(researchMachine ? "compositionAfterTicks" : "progressAfterTicks")
                                == blocked.integer(researchMachine ? "compositionBeforeTicks" : "progressBeforeTicks")
                                && blocked.integer("storedAfterFe") == blocked.integer("storedBeforeFe"));
                Reply funded = act("stellurgytest machine consumer-update-with-energy " + at + " " + scaledCost);
                funded.requireOk();
                requireArranged("a funded update must begin with an active consumer and its exact charge",
                        funded.bool("runningBefore") && funded.bool("formedBefore") && funded.integer("storedBeforeFe") == scaledCost);
                if (researchMachine) {
                    requireArranged("research must have an armed composition step before its completion boundary",
                            funded.integer("compositionBeforeTicks") >= 0
                                    && funded.integer("compositionBeforeTicks") < funded.integer("compositionCompletionTicks"));
                }
                assertTrue("funded work must advance once and pay the scaled cost: " + funded.raw(),
                        funded.integer(researchMachine ? "compositionAfterTicks" : "progressAfterTicks")
                                == funded.integer(researchMachine ? "compositionBeforeTicks" : "progressBeforeTicks") + 1
                                && funded.integer("storedBeforeFe") - funded.integer("storedAfterFe") == scaledCost);
                arrange("stellurgytest machine set-enabled " + at + " false").requireOk();
                if (researchMachine) act("stellurgytest infra astrobody-set-research " + at + " 0").requireOk();
            }
        } finally {
            root.delete();
        }
    }

    private Reply read(String command) throws Exception { return Reply.answering(command, client.read(command)); }
    private Reply arrange(String command) throws Exception { return Reply.answering(command, client.arrange(command)); }
    private Reply act(String command) throws Exception { return Reply.answering(command, client.act(command)); }
}
