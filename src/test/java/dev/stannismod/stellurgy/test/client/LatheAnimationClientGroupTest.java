package dev.stannismod.stellurgy.test.client;

import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.trace.LathePoseArming;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;
import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertTrue;

/**
 * NEW-GROUP: the lathe's drawn progress pose, rather than recipes, inventories or its GUI.
 * A real structure is formed by a client click. Work-tick snapshots use the tile's progress setters
 * for one real TESR call and are restored afterwards. Actual GL transforms are observed, not a second
 * copy of the arithmetic; material colour and final pixels are outside the verdict.
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class LatheAnimationClientGroupTest extends AbstractSharedClientTest {
    private static final int LINK_TICKS = 200;
    @Override protected String subsystem() { return "lathe-animation"; }

    @Pins("INV-CLR-17")
    @RedWitness(member = "RendererLathe#render", at = "if (!multiBlockTile.canRender())", replacedBy = "if (Boolean.FALSE)",
            fails = "an unready machine must draw no model parts", on = "2026-11-04")
    @RedWitness(member = "RenderBeacon#render", at = "if (!multiBlockTile.canRender())", replacedBy = "if (Boolean.FALSE)",
            fails = "an unready machine must draw no model parts", on = "2026-11-04")
    @Test public void latheAndBeaconModelsRequireClientRenderReadiness() throws Exception {
        guardedModel("machine lathe", site().x + 3, site().y + 1, site().z + 3);
        guardedModel("multiblock beacon", site().x + 23, site().y + 1, site().z + 3);
    }
    @Pins("INV-CLR-17")
    @RedWitness(member = "RenderAreaGravityController#render", at = "if (!multiBlockTile.canRender())", replacedBy = "if (Boolean.FALSE)",
            fails = "an unready machine must draw no model parts", on = "2026-12-07")
    @RedWitness(member = "RendererElectrolyser#render", at = "if (!multiBlockTile.canRender())", replacedBy = "if (Boolean.FALSE)",
            fails = "an unready machine must draw no model parts", on = "2026-12-07")
    @RedWitness(member = "RenderTerraformerAtm#render", at = "if (!multiBlockTile.canRender())", replacedBy = "if (Boolean.FALSE)",
            fails = "an unready machine must draw no model parts", on = "2026-12-07")
    @RedWitness(member = "RendererPrecisionLaserEtcher#render", at = "if (!multiBlockTile.canRender())", replacedBy = "if (Boolean.FALSE)",
            fails = "an unready machine must draw no model parts", on = "2026-12-07")
    @RedWitness(member = "RendererCuttingMachine#render", at = "if (!multiBlockTile.canRender())", replacedBy = "if (Boolean.FALSE)",
            fails = "an unready machine must draw no model parts", on = "2026-12-07")
    @RedWitness(member = "RenderOrbitalLaserDrill#render", at = "if (!multiBlockTile.canRender())", replacedBy = "if (Boolean.FALSE)",
            fails = "an unready machine must draw no model parts", on = "2026-12-07")
    @RedWitness(member = "RendererCrystallizer#render", at = "if (!multiBlockTile.canRender())", replacedBy = "if (Boolean.FALSE)",
            fails = "an unready machine must draw no model parts", on = "2026-12-07")
    @RedWitness(member = "RendererPrecisionAssembler#render", at = "if (!multiBlockTile.canRender())", replacedBy = "if (Boolean.FALSE)",
            fails = "an unready machine must draw no model parts", on = "2026-12-07")
    @RedWitness(member = "RendererSpaceElevator#render", at = "if (!multiBlockTile.canRender())", replacedBy = "if (Boolean.FALSE)",
            fails = "an unready machine must draw no model parts", on = "2026-12-07")
    @RedWitness(member = "RendererChemicalReactor#render", at = "if (!multiBlockTile.canRender())", replacedBy = "if (Boolean.FALSE)",
            fails = "an unready machine must draw no model parts", on = "2026-12-07")
    @RedWitness(member = "RendererObservatory#render", at = "if (!multiBlockTile.canRender())", replacedBy = "if (Boolean.FALSE)",
            fails = "an unready machine must draw no model parts", on = "2026-12-07")
    @RedWitness(member = "RendererSolarArray#render", at = "if (!multiBlockTile.canRender())", replacedBy = "if (Boolean.FALSE)",
            fails = "an unready machine must draw no model parts", on = "2026-12-07")
    @RedWitness(member = "RenderCentrifuge#render", at = "if (!multiBlockTile.canRender())", replacedBy = "if (Boolean.FALSE)",
            fails = "an unready machine must draw no model parts", on = "2026-12-07")
    @RedWitness(member = "RendererRollingMachine#render", at = "if (!multiBlockTile.canRender())", replacedBy = "if (Boolean.FALSE)",
            fails = "an unready machine must draw no model parts", on = "2026-12-07")
    @RedWitness(member = "RendererMicrowaveReciever#render", at = "if (!multiBlockTile.canRender())", replacedBy = "if (Boolean.FALSE)",
            fails = "an unready machine must draw no model parts", on = "2026-12-07")
    @RedWitness(member = "RendererRailgun#render", at = "if (!multiBlockTile.canRender())", replacedBy = "if (Boolean.FALSE)",
            fails = "an unready machine must draw no model parts", on = "2026-12-07")
    @RedWitness(member = "RenderBiomeScanner#render", at = "if (!multiBlockTile.canRender())", replacedBy = "if (Boolean.FALSE)",
            fails = "an unready machine must draw no model parts", on = "2026-12-07")
    @RedWitness(member = "RenderAstrobodyDataProcessor#render", at = "if (!multiBlockTile.canRender())", replacedBy = "if (Boolean.FALSE)",
            fails = "an unready machine must draw no model parts", on = "2026-12-07")
    @RedWitness(member = "RenderBlackHoleGenerator#render", at = "if (!multiBlockTile.canRender())", replacedBy = "if (Boolean.FALSE)",
            fails = "an unready machine must draw no model parts", on = "2026-12-07")
    @Test public void everyOtherRegisteredMachineModelRequiresClientRenderReadiness() throws Exception {
        for (String fixture : new String[]{"machine electrolyser", "machine precision-laser-etcher",
                "machine cutting", "machine crystallizer", "machine precision-assembler",
                "machine chemical-reactor", "machine centrifuge", "machine rolling-machine",
                "multiblock gravity-controller", "multiblock terraformer", "multiblock orbital-laser-drill",
                "multiblock space-elevator", "multiblock observatory", "multiblock solar-array",
                "multiblock microwave-receiver", "multiblock railgun", "multiblock biome-scanner",
                "multiblock planet-analyser", "multiblock blackhole-gen"}) {
            System.out.println("MACHINE readiness fixture: " + fixture);
            guardedModel(fixture, site().x + 3, site().y + 1, site().z + 3);
        }
    }

    private void guardedModel(String fixture, int x, int y, int z) throws Exception {
        arrange("stellurgytest fill 0 " + (x - 7) + " " + (y - 1) + " " + (z - 7) + " "
                + (x + 7) + " " + (y + 6) + " " + (z + 7) + " minecraft:air");
        arrange("stellurgytest fill 0 " + (x - 7) + " " + (y - 2) + " " + (z - 7) + " "
                + (x + 7) + " " + (y - 2) + " " + (z + 7) + " minecraft:stone");
        arrange("stellurgytest fixture " + fixture + " 0 " + x + " " + y + " " + z).requireOk("the machine's complete physical structure");
        standOnFloorTheClientHolds(x + 0.5D, y - 1, z - 3D, 0F, 0F, "the model camera's floor");
        bot().interactBlock(x, y, z);
        String ready = guardedFrame(x, y, z, true);
        requireArranged("the physically formed ready control must draw its model: " + ready, Events.number(ready, "parts") > 0);
        String unready = guardedFrame(x, y, z, false);
        org.junit.Assert.assertEquals("an unready machine must draw no model parts: " + unready, 0D, Events.number(unready, "parts"), 0D);
        String restored = guardedFrame(x, y, z, true);
        assertTrue("restoring client readiness must restore the model: " + restored, Events.number(restored, "parts") > 0);
    }
    private String guardedFrame(int x, int y, int z, boolean ready) throws Exception {
        String arming = dev.stannismod.stellurgy.test.trace.MachineRenderArming.class.getName();
        long mark = clientEvents().mark();
        int handle = Integer.parseInt(bot().invokeStaticInt(arming, "open", x, y, z, ready ? 1 : 0).get("returned").getAsString());
        try {
            String frame = clientEvents().awaitRecordWithFields(mark, "machine_render_snapshot", "the real machine renderer must run",
                    LINK_TICKS, "handle", String.valueOf(handle));
            requireArranged("the complete model must receive the selected readiness: " + frame,
                    String.valueOf(ready).equals(Events.text(frame, "ready")) && "true".equals(Events.text(frame, "complete")));
            System.out.println("FIXTURE model readiness: " + frame);
            return frame;
        } finally { bot().invokeStaticInt(arming, "close", handle); }
    }

    @Pins("INV-CLR-18")
    @RedWitness(verdict = "duration independence", member = "RendererLathe#render",
            at = "float progress = multiBlockTile.getProgress(0) / (float) multiBlockTile.getTotalProgress(0);",
            replacedBy = "float progress = multiBlockTile.getProgress(0);",
            fails = "lathe pose must depend on the fraction, not recipe duration", on = "2026-11-04")
    @RedWitness(verdict = "progress animates", member = "RendererLathe#render",
            at = "float progress = multiBlockTile.getProgress(0) / (float) multiBlockTile.getTotalProgress(0);",
            replacedBy = "float progress = 0F;",
            fails = "lathe pose must change as work advances", on = "2026-11-04")
    @Test public void theDrawnPoseUsesTheWorkFractionAcrossDurationsAndTheReturnStroke() throws Exception {
        FixtureSite site = site();
        site.makeRoom(command -> arrange(command).raw(), 6, 5, "the lathe model and the camera's clear working area");
        arrange("stellurgytest fill 0 " + (site.x - 6) + " " + (site.y - 1) + " " + (site.z - 6) + " "
                + (site.x + 6) + " " + (site.y - 1) + " " + (site.z + 6) + " minecraft:stone").requireOk("the camera floor");
        int x = site.x + 3, y = site.y + 1, z = site.z + 3;
        long entered = clientEvents().mark();
        Reply built = arrange("stellurgytest fixture machine lathe 0 " + x + " " + y + " " + z).requireOk("the lathe structure");
        requireArranged("every structure cell must resolve: " + built, built.integer("unresolved") == 0);
        standOnFloorTheClientHolds(x + 0.5D, site.y, z - 3D, 0F, 0F, "the camera beside the lathe");
        bot().interactBlock(x, y, z);
        clientEvents().awaitRecordWithFields(entered, "lathe_render_ready", "the formed client model must be ready",
                LINK_TICKS, "x", String.valueOf(x), "y", String.valueOf(y), "z", String.valueOf(z), "complete", "true", "canRender", "true");
        compareDurations(x, y, z, 0);
        float[] early = compareDurations(x, y, z, 20);
        compareDurations(x, y, z, 95);
        float[] returning = compareDurations(x, y, z, 98);
        compareDurations(x, y, z, 100);
        assertTrue("lathe pose must change as work advances", early[0] != returning[0]
                && early[1] != returning[1] && early[2] != returning[2]);
    }

    /** Equal rational percentages represented by two explicit durations, 100 and 200 work ticks. */
    private float[] compareDurations(int x, int y, int z, int percent) throws Exception {
        float[] original = pose(x, y, z, percent, 100);
        float[] doubled = pose(x, y, z, percent * 2, 200);
        assertArrayEquals("lathe pose must depend on the fraction, not recipe duration at " + percent + "%",
                original, doubled, 0F);
        return original;
    }

    private float[] pose(int x, int y, int z, int elapsed, int total) throws Exception {
        Events client = clientEvents();
        long mark = client.mark();
        int handle = Integer.parseInt(bot().invokeStaticInt(LathePoseArming.class.getName(), "open", 0, x, y, z, elapsed, total)
                .get("returned").getAsString());
        try {
            String frame = client.awaitRecordWithFields(mark, "lathe_pose", "the armed real renderer must complete its pose",
                    LINK_TICKS, "handle", String.valueOf(handle));
            requireArranged("the renderer must receive exactly the armed work snapshot: " + frame,
                    Events.number(frame, "elapsedWorkTicks") == elapsed && Events.number(frame, "totalWorkTicks") == total
                            && "true".equals(Events.text(frame, "complete")) && "true".equals(Events.text(frame, "canRender")));
            System.out.println("FIXTURE lathe pose: " + frame);
            float[] measured = new float[]{(float) Events.number(frame, "toolZModelBlocks"),
                    (float) Events.number(frame, "shaftDegrees"), (float) Events.number(frame, "rodDegrees")};
            requireArranged("every animated GL channel must have a finite observation: " + frame,
                    Float.isFinite(measured[0]) && Float.isFinite(measured[1]) && Float.isFinite(measured[2]));
            return measured;
        } finally {
            bot().invokeStaticInt(LathePoseArming.class.getName(), "close", handle);
        }
    }
}
