package dev.stannismod.stellurgy.test.client;

import com.github.stannismod.forge.testing.TestArtefacts;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;
import org.lwjgl.input.Keyboard;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * NEW-GROUP: the two V0 chemistry B replacement model assets - the chemical reactor's
 * {@code chemicalreactor.obj} (single group {@code Hull}) and the crystalliser's
 * {@code crystalliser.obj} (groups {@code Hull} and running-only {@code Liquid}) - loaded by
 * their live renderers on formed machines running real registered recipes. Each method pins
 * its own pre-seeded render invariant through armed per-render submission counts, a read-only
 * group census of the live {@code WavefrontObject}, and the liquid Y-scale call forwarded by
 * the crystalliser renderer, plus lit 1280x720 framebuffer captures for design review.
 *
 * <p>Observation chain: floor, sea-lantern light ring and one glass camera pad are laid before the
 * physical structure fixture. Both structures are formed through the production
 * {@code attemptCompleteStructure(IBlockState)} entry via {@code machine try-complete}
 * (role act), so an automatic formation retry before the observation mark cannot leave
 * the server formation link waiting for an already-published record, and bare-hand click
 * on an already-complete controller cannot open a GUI instead. Armed {@code MachineRenderArming} windows
 * publish one {@code machine_render_snapshot} per armed TESR call; the read-only census
 * mixin publishes one flat {@code m4_chem_b_census} record per renderer return (including
 * early readiness-guard returns). Captures pair fixed-camera states without wall-clock
 * sleeps or settle loops.</p>
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class V0ChemBModelCaptureGroupTest extends AbstractSharedClientTest {

    private static final int LINK_TICKS = 240;
    private static final int FLOOR_TOP = 150;
    private static final double EYE_HEIGHT = 1.62D;
    private static final String ARMING = "dev.stannismod.stellurgy.test.trace.MachineRenderArming";
    private static final String CAPTURE_RES = "dev.stannismod.stellurgy.test.client.CaptureResolution";

    @Override
    protected String subsystem() {
        return "v0-chem-b-models";
    }

    @Override
    protected boolean clientNeedsFramebuffer() {
        return true;
    }

    @Test
    @Pins("INV-CLR-35")
    @RedWitness(member = "RendererChemicalReactor#render",
            at = "if (!multiBlockTile.canRender())", replacedBy = "if (Boolean.FALSE)",
            fails = "M4CR unready draws zero parts", on = "2026-12-23")
    public void chemicalReactorModelMatchesContract() throws Exception {
        int ox = plot().originX;
        int oz = plot().originZ;
        int cx = ox + 24;
        int cy = FLOOR_TOP + 1;
        int cz = oz + 28;
        String sx = String.valueOf(cx);
        String sy = String.valueOf(cy);
        String sz = String.valueOf(cz);

        int prevDist = bot().setRenderDistance(8).get("previous").getAsInt();
        boolean prevHud = bot().setHudHidden(true).get("previous").getAsBoolean();
        int prevRes = resizeToReviewSize();
        try {
            arrange("time set 6000");
            arrange("gamerule doDaylightCycle false");
            arrange("weather clear");

            scenario().arranging("lay lit reactor platform and NORTH structure fixture");
            requireArranged("reactor camera and machine footprint inside own plot",
                    plot().containsBox(ox + 4, oz + 4, ox + 59, oz + 59)
                            && plot().containsBox(cx - 14, cz - 16, cx + 14, cz + 14));
            arrange("stellurgytest fill 0 " + (ox + 4) + " 149 " + (oz + 4) + " "
                    + (ox + 59) + " 149 " + (oz + 59) + " minecraft:stone").requireOk("reactor stone platform");
            arrange("stellurgytest fill 0 " + (ox + 4) + " 150 " + (oz + 4) + " "
                    + (ox + 59) + " 168 " + (oz + 30) + " minecraft:air").requireOk("reactor air volume clear A");
            arrange("stellurgytest fill 0 " + (ox + 4) + " 150 " + (oz + 31) + " "
                    + (ox + 59) + " 168 " + (oz + 59) + " minecraft:air").requireOk("reactor air volume clear B");

            fillLine(cx - 5, 149, cz - 5, cx + 5, 149, cz - 5, "minecraft:sea_lantern", "reactor north light");
            fillLine(cx - 5, 149, cz + 6, cx + 5, 149, cz + 6, "minecraft:sea_lantern", "reactor south light");
            fillLine(cx - 5, 149, cz - 4, cx - 5, 149, cz + 5, "minecraft:sea_lantern", "reactor west light");
            fillLine(cx + 6, 149, cz - 4, cx + 6, 149, cz + 5, "minecraft:sea_lantern", "reactor east light");

            Reply fix = arrange("stellurgytest fixture machine chemical-reactor 0 " + cx + " " + cy + " " + cz)
                    .requireOk("chemical reactor physical structure fixture");
            requireArranged("every reactor structure cell must resolve: " + fix.raw(),
                    fix.has("unresolved") && fix.integer("unresolved") == 0);
            scenario().describeOnFailureWith("stellurgytest machine info 0 " + cx + " " + cy + " " + cz,
                    "stellurgytest machine recipe-readout 0 " + cx + " " + cy + " " + cz);

            standOnFloorTheClientHolds(cx + 0.5D, FLOOR_TOP, cz - 3.0D, 0.0F, 0.0F,
                    "player north of reactor controller so client holds and renders site");
            aimFromReportedEye(cx + 0.5D, cy + 0.5D, cz + 0.5D);
            long sform = serverEvents().mark();
            long cform = clientEvents().mark();
            Reply tr = act("stellurgytest machine try-complete 0 " + cx + " " + cy + " " + cz);
            tr.requireOk("reactor attemptCompleteStructure through probe entry");
            requireArranged("reactor try-complete reports complete", tr.boolOr("isComplete", false));
            serverEvents().awaitRecordWithFields(sform, "multiblock_formation",
                    "server reactor formation decision", LINK_TICKS,
                    "x", sx, "y", sy, "z", sz, "complete", "true");
            clientEvents().awaitMatching(cform, "m4_chem_b_census",
                    one -> Events.anyRecordHasAll(one, "x", sx, "y", sy, "z", sz,
                            "complete", "true", "sawCanRender", "true"),
                    "formed client reactor census with complete and sawCanRender true",
                    "reactor client readiness after try-complete", LINK_TICKS);
            closeScreenIfOpen("verify no screen is open before reactor captures");

            Reply infoFormed = read("stellurgytest machine info 0 " + cx + " " + cy + " " + cz);
            requireArranged("reactor complete on server after try-complete", !infoFormed.has("error")
                    && infoFormed.boolOr("isComplete", false));
            arrange("stellurgytest machine set-enabled 0 " + cx + " " + cy + " " + cz + " false")
                    .requireOk("keep reactor disabled during idle observations");

            scenario().measuring("reactor canRender false window submits zero model parts");
            String[] unready = armedFrame(cx, cy, cz, 0, "reactor unready ready=0");
            assertEquals("M4CR unready draws zero parts", 0, (int) Events.number(unready[0], "parts"));
            assertEquals("unready census must also count zero part submissions",
                    0, (int) Events.number(unready[1], "submissions"));
            assertTrue("snapshot records armed canRender override false",
                    "false".equals(Events.text(unready[0], "ready")));
            assertEquals("reactor live model carries exactly one group", 1,
                    (int) Events.number(unready[1], "groupCount"));

            scenario().measuring("reactor idle ready=1 draws textured Hull");
            Reply rec = chooseRecipe("TileChemicalReactor", true);
            Reply[] inStacks = rec.elements("ingredients");
            String inItem = inStacks[0].text("item");
            int inCount = inStacks[0].integer("count");
            int inMeta = Math.max(0, inStacks[0].integer("meta"));
            requireArranged("chosen reactor recipe ingredient count positive", inCount >= 1);
            int[] inputPos = fix.requireBlockPos("inputPos");
            arrange("stellurgytest hatch fill 0 " + inputPos[0] + " " + inputPos[1] + " " + inputPos[2]
                    + " 0 " + inItem + " " + inCount + " " + inMeta)
                    .requireOk("fill reactor item input hatch");
            Reply[] fluids = rec.elements("fluidIngredients");
            int[][] liquidIn = fix.blockPosArrayOrEmpty("liquidInputPositions");
            for (int i = 0; i < fluids.length; i++) {
                String fluidName = fluids[i].text("fluid");
                int amount = fluids[i].integer("amount");
                int inject = Math.max(amount * 10, 200);
                for (int k = 0; k < liquidIn.length; k++) {
                    Reply fr = arrange("stellurgytest fluid inject 0 " + liquidIn[k][0] + " " + liquidIn[k][1]
                            + " " + liquidIn[k][2] + " " + fluidName + " " + inject)
                            .requireOk("inject reactor fluid ingredient");
                    requireArranged("reactor fluid hatch accepted one recipe's worth of fluid", fr.integer("filled") >= amount);
                }
            }

            standOnFloorTheClientHolds(cx - 3.5D, FLOOR_TOP, cz - 3.5D, 0.0F, 0.0F,
                    "reactor north 3/4 camera on floor");
            aimFromReportedEye(cx + 0.5D, cy - 0.35D, cz + 1.0D);
            String[] idle34 = armedFrame(cx, cy, cz, 1, "reactor idle 3/4 ready=1");
            assertHullOnlyFrame(idle34, "reactor idle 3/4");
            String imgIdle34 = captureShot("reactor_idle_north34", "m4_reactor_idle_north34.png");

            standOnFloorTheClientHolds(cx + 0.5D, FLOOR_TOP, cz + 5.5D, 0.0F, 0.0F,
                    "reactor canonical front camera");
            aimFromReportedEye(cx + 0.5D, cy - 0.35D, cz + 1.0D);
            String[] idleFront = armedFrame(cx, cy, cz, 1, "reactor idle canonical front ready=1");
            assertHullOnlyFrame(idleFront, "reactor idle canonical front");
            String imgIdleFront = captureShot("reactor_idle_front", "m4_reactor_idle_front.png");

            standOnFloorTheClientHolds(cx + 0.5D, FLOOR_TOP, cz - 2.5D, 0.0F, 0.0F,
                    "reactor north manifold fascia camera");
            aimFromReportedEye(cx + 0.5D, cy - 0.65D, cz + 0.5D);
            String[] idleFascia = armedFrame(cx, cy, cz, 1, "reactor idle fascia ready=1");
            assertHullOnlyFrame(idleFascia, "reactor idle fascia");
            String imgIdleFascia = captureShot("reactor_idle_fascia", "m4_reactor_idle_fascia.png");

            standOnFloorTheClientHolds(cx + 10.5D, FLOOR_TOP, cz + 13.5D, 0.0F, 0.0F,
                    "reactor standard 16-block distance camera");
            aimFromReportedEye(cx + 0.5D, cy - 0.35D, cz + 1.0D);
            double dist16 = eyeDistanceTo(cx + 0.5D, cy - 0.35D, cz + 1.0D);
            requireArranged("reactor 16-block view eye distance within tolerance: " + dist16,
                    dist16 >= 15.5D && dist16 <= 16.5D);
            String[] idle16 = armedFrame(cx, cy, cz, 1, "reactor idle 16-block ready=1");
            assertHullOnlyFrame(idle16, "reactor idle 16-block");
            String imgIdle16 = captureShot("reactor_idle_16block", "m4_reactor_idle_16block.png");

            scenario().measuring("reactor running real recipe still draws Hull");
            standOnFloorTheClientHolds(cx - 3.5D, FLOOR_TOP, cz - 3.5D, 0.0F, 0.0F,
                    "reactor running camera back on unmoved north 3/4 pose");
            aimFromReportedEye(cx + 0.5D, cy - 0.35D, cz + 1.0D);
            long crun = clientEvents().mark();
            arrange("stellurgytest machine set-enabled 0 " + cx + " " + cy + " " + cz + " true")
                    .requireOk("enable reactor recipe processing");
            clientEvents().awaitMatching(crun, "m4_chem_b_census",
                    one -> {
                        String last = Events.lastRecord(one);
                        return last != null
                                && sx.equals(Events.text(last, "x"))
                                && sy.equals(Events.text(last, "y"))
                                && sz.equals(Events.text(last, "z"))
                                && "true".equals(Events.text(last, "clientRunning"))
                                && "true".equals(Events.text(last, "outputsNonEmpty"))
                                && "true".equals(Events.text(last, "sawCanRender"));
                    },
                    "client reactor running with non-empty outputs and canRender true",
                    "reactor running client render state", LINK_TICKS);

            Reply infoRun = read("stellurgytest machine info 0 " + cx + " " + cy + " " + cz);
            assertTrue("server reactor isRunning after recipe start", !infoRun.has("error")
                    && infoRun.boolOr("isRunning", false));
            Reply ro = read("stellurgytest machine recipe-readout 0 " + cx + " " + cy + " " + cz);
            assertTrue("reactor recipe readout active with non-empty item output",
                    ro.ok() && ro.boolOr("active", false) && ro.boolOr("hasItemOutput", false));
            assertEquals("reactor running recipe is the chosen survival recipe's output",
                    rec.elements("outputs")[0].text("item"), ro.text("itemOutput"));

            String[] run34 = armedFrame(cx, cy, cz, 1, "reactor running ready=1");
            assertHullOnlyFrame(run34, "reactor running");
            assertTrue("census sees client reactor running at running capture",
                    "true".equals(Events.text(run34[1], "clientRunning")));
            String imgRun34 = captureShot("reactor_running_north34", "m4_reactor_running_north34.png");

            Reply infoAfter = read("stellurgytest machine info 0 " + cx + " " + cy + " " + cz);
            assertTrue("reactor recipe still running after running capture",
                    !infoAfter.has("error") && infoAfter.boolOr("isRunning", false));

            JsonObject summary = new JsonObject();
            summary.addProperty("controller", sx + "," + sy + "," + sz);
            summary.addProperty("recipeIndex", rec.integer("recipeIndex"));
            summary.addProperty("recipeTotal", rec.integer("totalRecipes"));
            summary.addProperty("recipeTime", rec.integer("time"));
            summary.addProperty("recipeInputItem", inItem);
            summary.addProperty("recipeOutputItem", rec.elements("outputs")[0].text("item"));
            summary.addProperty("recipeReadout", ro.raw());
            summary.addProperty("unreadySnapshot", unready[0]);
            summary.addProperty("unreadyCensus", unready[1]);
            summary.addProperty("idle34Snapshot", idle34[0]);
            summary.addProperty("idle34Census", idle34[1]);
            summary.addProperty("runSnapshot", run34[0]);
            summary.addProperty("runCensus", run34[1]);
            summary.addProperty("dist16", dist16);
            summary.addProperty("image_idle_34", imgIdle34);
            summary.addProperty("image_idle_front", imgIdleFront);
            summary.addProperty("image_idle_fascia", imgIdleFascia);
            summary.addProperty("image_idle_16", imgIdle16);
            summary.addProperty("image_run_34", imgRun34);
            TestArtefacts.writeText("m4-chem-b-ingame", "chemicalreactor_observed.json", summary.toString());
        } finally {
            arrange("gamerule doDaylightCycle true");
            bot().invokeStaticInt(CAPTURE_RES, "resizeTo", prevRes / 100000, prevRes % 100000);
            bot().setRenderDistance(prevDist);
            bot().setHudHidden(prevHud);
        }
    }

    @Test
    @Pins("INV-CLR-36")
    @RedWitness(member = "RendererCrystallizer#render",
            at = "if (!multiBlockTile.canRender())", replacedBy = "if (Boolean.FALSE)",
            fails = "M4CRY unready draws zero parts", on = "2026-12-23")
    @RedWitness(member = "RendererCrystallizer#render",
            at = "if (multiBlockTile.isRunning())", replacedBy = "if (Boolean.FALSE)",
            fails = "M4CRY running draws Hull and Liquid", on = "2026-12-23")
    public void crystalliserModelMatchesContract() throws Exception {
        int ox = plot().originX;
        int oz = plot().originZ;
        int cx = ox + 22;
        int cy = FLOOR_TOP;
        int cz = oz + 28;
        String sx = String.valueOf(cx);
        String sy = String.valueOf(cy);
        String sz = String.valueOf(cz);

        int prevDist = bot().setRenderDistance(8).get("previous").getAsInt();
        boolean prevHud = bot().setHudHidden(true).get("previous").getAsBoolean();
        int prevRes = resizeToReviewSize();
        try {
            arrange("time set 6000");
            arrange("gamerule doDaylightCycle false");
            arrange("weather clear");

            scenario().arranging("lay lit crystalliser platform, glass 3/4 camera pad and NORTH structure fixture");
            requireArranged("crystalliser camera and machine footprint inside own plot",
                    plot().containsBox(ox + 4, oz + 4, ox + 59, oz + 59)
                            && plot().containsBox(cx - 14, cz - 16, ox + 44, cz + 14));
            arrange("stellurgytest fill 0 " + (ox + 4) + " 149 " + (oz + 4) + " "
                    + (ox + 59) + " 149 " + (oz + 59) + " minecraft:stone").requireOk("crystalliser stone platform");
            arrange("stellurgytest fill 0 " + (ox + 4) + " 150 " + (oz + 4) + " "
                    + (ox + 59) + " 168 " + (oz + 30) + " minecraft:air").requireOk("crystalliser air volume clear A");
            arrange("stellurgytest fill 0 " + (ox + 4) + " 150 " + (oz + 31) + " "
                    + (ox + 59) + " 168 " + (oz + 59) + " minecraft:air").requireOk("crystalliser air volume clear B");

            fillLine(cx - 5, 149, cz - 5, cx + 5, 149, cz - 5, "minecraft:sea_lantern", "crystalliser north light");
            fillLine(cx - 5, 149, cz + 6, cx + 5, 149, cz + 6, "minecraft:sea_lantern", "crystalliser south light");
            fillLine(cx - 5, 149, cz - 4, cx - 5, 149, cz + 5, "minecraft:sea_lantern", "crystalliser west light");
            fillLine(cx + 6, 149, cz - 4, cx + 6, 149, cz + 5, "minecraft:sea_lantern", "crystalliser east light");

            fillLine(cx - 3, 150, cz - 3, cx - 3, 152, cz - 3, "minecraft:glass", "crystalliser 3/4 glass camera pad");

            Reply fix = arrange("stellurgytest fixture machine crystallizer 0 " + cx + " " + cy + " " + cz)
                    .requireOk("crystalliser physical structure fixture");
            requireArranged("every crystalliser structure cell must resolve: " + fix.raw(),
                    fix.has("unresolved") && fix.integer("unresolved") == 0);
            scenario().describeOnFailureWith("stellurgytest machine info 0 " + cx + " " + cy + " " + cz,
                    "stellurgytest machine recipe-readout 0 " + cx + " " + cy + " " + cz);

            standOnFloorTheClientHolds(cx + 0.5D, FLOOR_TOP, cz - 3.0D, 0.0F, 0.0F,
                    "player north of crystalliser controller so client holds and renders site");
            aimFromReportedEye(cx + 0.5D, cy + 0.5D, cz + 0.5D);
            long sform = serverEvents().mark();
            long cform = clientEvents().mark();
            Reply tr = act("stellurgytest machine try-complete 0 " + cx + " " + cy + " " + cz);
            tr.requireOk("crystalliser attemptCompleteStructure through probe entry");
            requireArranged("crystalliser try-complete reports complete", tr.boolOr("isComplete", false));
            serverEvents().awaitRecordWithFields(sform, "multiblock_formation",
                    "server crystalliser formation decision", LINK_TICKS,
                    "x", sx, "y", sy, "z", sz, "complete", "true");
            clientEvents().awaitMatching(cform, "m4_chem_b_census",
                    one -> Events.anyRecordHasAll(one, "x", sx, "y", sy, "z", sz,
                            "complete", "true", "sawCanRender", "true"),
                    "formed client crystalliser census with complete and sawCanRender true",
                    "crystalliser client readiness after try-complete", LINK_TICKS);
            closeScreenIfOpen("verify no screen is open before crystalliser captures");

            Reply infoFormed = read("stellurgytest machine info 0 " + cx + " " + cy + " " + cz);
            requireArranged("crystalliser complete on server after try-complete", !infoFormed.has("error")
                    && infoFormed.boolOr("isComplete", false));
            arrange("stellurgytest machine set-enabled 0 " + cx + " " + cy + " " + cz + " false")
                    .requireOk("keep crystalliser disabled during idle observations");

            scenario().measuring("crystalliser canRender false window submits zero model parts");
            String[] unready = armedFrame(cx, cy, cz, 0, "crystalliser unready ready=0");
            assertEquals("M4CRY unready draws zero parts", 0, (int) Events.number(unready[0], "parts"));
            assertEquals("unready crystalliser census must also count zero submissions",
                    0, (int) Events.number(unready[1], "submissions"));
            assertTrue("crystalliser snapshot records armed canRender override false",
                    "false".equals(Events.text(unready[0], "ready")));
            assertEquals("crystalliser live model carries Hull and Liquid groups", 2,
                    (int) Events.number(unready[1], "groupCount"));

            scenario().measuring("crystalliser idle draws Hull only without Liquid scale");
            Reply gc = read("stellurgytest config get crystalliserMaximumGravity");
            scenario().record("crystalliserMaximumGravity", gc.textOr("value", "unknown"));
            Reply rec = chooseRecipe("TileCrystallizer", false);
            Reply[] inStacks = rec.elements("ingredients");
            String inItem = inStacks[0].text("item");
            int inCount = inStacks[0].integer("count");
            int inMeta = Math.max(0, inStacks[0].integer("meta"));
            requireArranged("chosen crystalliser recipe ingredient count positive", inCount >= 1);
            int[] inputPos = fix.requireBlockPos("inputPos");
            arrange("stellurgytest hatch fill 0 " + inputPos[0] + " " + inputPos[1] + " " + inputPos[2]
                    + " 0 " + inItem + " " + inCount + " " + inMeta)
                    .requireOk("fill crystalliser item input hatch");
            Reply infoIdle = read("stellurgytest machine info 0 " + cx + " " + cy + " " + cz);
            assertFalse("crystalliser idle before enabling is not running",
                    infoIdle.boolOr("isRunning", true));

            standOnFloorTheClientHolds(cx + 0.5D, FLOOR_TOP, cz - 3.5D, 0.0F, 0.0F,
                    "crystalliser front fascia camera");
            aimFromReportedEye(cx + 0.5D, cy + 0.8D, cz + 1.0D);
            String[] idleFascia = armedFrame(cx, cy, cz, 1, "crystalliser idle fascia ready=1");
            assertCrystalliserIdleFrame(idleFascia, "crystalliser idle fascia");
            String imgFascia = captureShot("crystalliser_idle_front_fascia", "m4_crystalliser_idle_front_fascia.png");

            standOnFloorTheClientHolds(cx - 3.5D, FLOOR_TOP, cz + 0.5D, 0.0F, 0.0F,
                    "crystalliser canonical end front camera");
            aimFromReportedEye(cx + 0.5D, cy + 1.0D, cz + 1.0D);
            String[] idleEnd = armedFrame(cx, cy, cz, 1, "crystalliser idle end front ready=1");
            assertCrystalliserIdleFrame(idleEnd, "crystalliser idle end front");
            String imgEnd = captureShot("crystalliser_idle_end_canonical", "m4_crystalliser_idle_end_canonical.png");

            standOnFloorTheClientHolds(cx + 10.5D, FLOOR_TOP, cz + 13.5D, 0.0F, 0.0F,
                    "crystalliser standard 16-block distance camera");
            aimFromReportedEye(cx + 0.5D, cy + 1.1D, cz + 1.0D);
            double dist16 = eyeDistanceTo(cx + 0.5D, cy + 1.1D, cz + 1.0D);
            requireArranged("crystalliser 16-block view eye distance within tolerance: " + dist16,
                    dist16 >= 15.5D && dist16 <= 16.5D);
            String[] idle16 = armedFrame(cx, cy, cz, 1, "crystalliser idle 16-block ready=1");
            assertCrystalliserIdleFrame(idle16, "crystalliser idle 16-block");
            String imgIdle16 = captureShot("crystalliser_idle_16block", "m4_crystalliser_idle_16block.png");

            standOnFloorTheClientHolds(cx - 2.5D, 153.0D, cz - 2.5D, 0.0F, 0.0F,
                    "crystalliser fixed elevated 3/4 camera for idle and motion pair");
            aimFromReportedEye(cx + 0.5D, cy + 1.15D, cz + 1.0D);
            String[] idle34 = armedFrame(cx, cy, cz, 1, "crystalliser idle 3/4 on fixed camera ready=1");
            assertCrystalliserIdleFrame(idle34, "crystalliser idle 3/4 on fixed camera");
            String imgIdle34 = captureShot("crystalliser_idle_34", "m4_crystalliser_idle_34.png");

            scenario().measuring("crystalliser running recipe draws Hull and Y-scaled Liquid");
            long crun = clientEvents().mark();
            arrange("stellurgytest machine set-enabled 0 " + cx + " " + cy + " " + cz + " true")
                    .requireOk("enable crystalliser recipe processing");
            clientEvents().awaitMatching(crun, "m4_chem_b_census",
                    one -> {
                        String last = Events.lastRecord(one);
                        return last != null
                                && sx.equals(Events.text(last, "x"))
                                && sy.equals(Events.text(last, "y"))
                                && sz.equals(Events.text(last, "z"))
                                && "true".equals(Events.text(last, "clientRunning"))
                                && "true".equals(Events.text(last, "outputsNonEmpty"))
                                && "true".equals(Events.text(last, "sawCanRender"));
                    },
                    "client crystalliser running with non-empty outputs and canRender true",
                    "crystalliser running client render state", LINK_TICKS);

            Reply infoRun = read("stellurgytest machine info 0 " + cx + " " + cy + " " + cz);
            assertTrue("server crystalliser isRunning after recipe start", !infoRun.has("error")
                    && infoRun.boolOr("isRunning", false));
            double serverProgressA = infoRun.number("progress");
            double totalProgressA = infoRun.number("totalProgress");
            requireArranged("crystalliser totalProgress positive while running", totalProgressA > 0.0D);
            Reply ro = read("stellurgytest machine recipe-readout 0 " + cx + " " + cy + " " + cz);
            assertTrue("crystalliser recipe readout active with item output",
                    ro.ok() && ro.boolOr("active", false) && ro.boolOr("hasItemOutput", false));
            assertEquals("crystalliser running recipe is the chosen recipe's output",
                    rec.elements("outputs")[0].text("item"), ro.text("itemOutput"));

            String[] runA = captureCrystalliserInProgressBand(cx, cy, cz, 0.06D, 0.30D,
                    totalProgressA, "running A bath filled");
            assertCrystalliserRunningFrame(runA, "crystalliser running A");
            String imgRunA = captureShot("crystalliser_running_A", "m4_crystalliser_running_A.png");

            String[] runB = captureCrystalliserInProgressBand(cx, cy, cz, 0.62D, 0.88D,
                    totalProgressA, "running B bath drained");
            assertCrystalliserRunningFrame(runB, "crystalliser running B");
            String imgRunB = captureShot("crystalliser_running_B", "m4_crystalliser_running_B.png");

            double progressA = Events.number(runA[1], "progress");
            double progressB = Events.number(runB[1], "progress");
            double scaleYA = Events.number(runA[1], "scaleY");
            double scaleYB = Events.number(runB[1], "scaleY");
            assertTrue("client recipe progress advances between running A and B: " + progressA + " -> " + progressB,
                    progressB > progressA);
            assertTrue("Liquid Y scale drops as recipe progresses: " + scaleYA + " -> " + scaleYB,
                    scaleYA > scaleYB);

            Reply infoB = read("stellurgytest machine info 0 " + cx + " " + cy + " " + cz);
            assertTrue("server crystalliser still running at running B", !infoB.has("error")
                    && infoB.boolOr("isRunning", false));
            double serverProgressB = infoB.number("progress");
            assertTrue("server progress advances in production ticks proving gravity gate passed: "
                            + serverProgressA + " -> " + serverProgressB,
                    serverProgressB > serverProgressA);

            scenario().measuring("pair side-by-side capture with formed reactor neighbour");
            int rx = ox + 38;
            int ry = FLOOR_TOP + 1;
            int rz = cz;
            Reply pairFix = arrange("stellurgytest fixture machine chemical-reactor 0 " + rx + " " + ry + " " + rz)
                    .requireOk("pair reactor physical structure fixture");
            requireArranged("pair reactor structure cells resolve",
                    pairFix.has("unresolved") && pairFix.integer("unresolved") == 0);
            long rpForm = serverEvents().mark();
            long rpClientMark = clientEvents().mark();
            act("stellurgytest machine try-complete 0 " + rx + " " + ry + " " + rz)
                    .requireOk("pair reactor try-complete");
            serverEvents().awaitRecordWithFields(rpForm, "multiblock_formation",
                    "pair reactor server formation decision", LINK_TICKS,
                    "x", String.valueOf(rx), "y", String.valueOf(ry), "z", String.valueOf(rz), "complete", "true");
            clientEvents().awaitMatching(rpClientMark, "m4_chem_b_census",
                    one -> Events.anyRecordHasAll(one, "x", String.valueOf(rx), "y", String.valueOf(ry),
                            "z", String.valueOf(rz), "complete", "true", "sawCanRender", "true"),
                    "pair reactor client census complete and sawCanRender true",
                    "pair reactor client readiness", LINK_TICKS);
            String pairCryState = read("stellurgytest machine info 0 " + cx + " " + cy + " " + cz).raw();

            standOnFloorTheClientHolds(ox + 30.5D, FLOOR_TOP, cz + 13.5D, 0.0F, 0.0F,
                    "pair side-by-side camera south of both machines");
            aimFromReportedEye(ox + 30.5D, 151.0D, cz + 1.0D);
            String[] pairCryFrame = armedFrame(cx, cy, cz, 1, "pair frame crystalliser");
            String[] pairReFrame = armedFrame(rx, ry, rz, 1, "pair frame reactor");
            assertTrue("pair crystalliser submits Hull", (int) Events.number(pairCryFrame[0], "parts") >= 1);
            assertEquals("pair reactor submits Hull only", 1, (int) Events.number(pairReFrame[0], "parts"));
            String imgPair = captureShot("pair_side_by_side", "m4_pair_side_by_side.png");

            JsonObject summary = new JsonObject();
            summary.addProperty("controller", sx + "," + sy + "," + sz);
            summary.addProperty("gravityConfig", gc.textOr("value", "unknown"));
            summary.addProperty("recipeIndex", rec.integer("recipeIndex"));
            summary.addProperty("recipeTotal", rec.integer("totalRecipes"));
            summary.addProperty("recipeTime", rec.integer("time"));
            summary.addProperty("recipeInputItem", inItem);
            summary.addProperty("recipeOutputItem", rec.elements("outputs")[0].text("item"));
            summary.addProperty("recipeReadout", ro.raw());
            summary.addProperty("unreadySnapshot", unready[0]);
            summary.addProperty("unreadyCensus", unready[1]);
            summary.addProperty("idle34Snapshot", idle34[0]);
            summary.addProperty("idle34Census", idle34[1]);
            summary.addProperty("runASnapshot", runA[0]);
            summary.addProperty("runACensus", runA[1]);
            summary.addProperty("runBSnapshot", runB[0]);
            summary.addProperty("runBCensus", runB[1]);
            summary.addProperty("serverProgressA", serverProgressA);
            summary.addProperty("serverProgressB", serverProgressB);
            summary.addProperty("dist16", dist16);
            summary.addProperty("image_idle_34", imgIdle34);
            summary.addProperty("image_idle_fascia", imgFascia);
            summary.addProperty("image_idle_end", imgEnd);
            summary.addProperty("image_idle_16", imgIdle16);
            summary.addProperty("image_run_A", imgRunA);
            summary.addProperty("image_run_B", imgRunB);
            summary.addProperty("image_pair", imgPair);
            summary.addProperty("pairCryState", pairCryState);
            TestArtefacts.writeText("m4-chem-b-ingame", "crystalliser_observed.json", summary.toString());
        } finally {
            arrange("gamerule doDaylightCycle true");
            bot().invokeStaticInt(CAPTURE_RES, "resizeTo", prevRes / 100000, prevRes % 100000);
            bot().setRenderDistance(prevDist);
            bot().setHudHidden(prevHud);
        }
    }

    private String[] captureCrystalliserInProgressBand(int cx, int cy, int cz, double lo, double hi,
                                                       double totalProgress, String what) throws Exception {
        long mark = clientEvents().mark();
        String sx = String.valueOf(cx);
        String sy = String.valueOf(cy);
        String sz = String.valueOf(cz);
        int budget = (int) Math.ceil(hi * totalProgress) + 120;
        clientEvents().awaitMatching(mark, "m4_chem_b_census",
                one -> {
                    String last = Events.lastRecord(one);
                    if (last == null) {
                        return false;
                    }
                    double t = Events.number(last, "totalProgress");
                    double p = Events.number(last, "progress");
                    return sx.equals(Events.text(last, "x"))
                            && sy.equals(Events.text(last, "y"))
                            && sz.equals(Events.text(last, "z"))
                            && "true".equals(Events.text(last, "clientRunning"))
                            && "true".equals(Events.text(last, "outputsNonEmpty"))
                            && "true".equals(Events.text(last, "sawCanRender"))
                            && t > 0.0D && p >= lo * t && p <= hi * t;
                },
                "client crystalliser running census with progress fraction in [" + lo + ", " + hi + "]",
                what, budget);
        return armedFrame(cx, cy, cz, 1, what + " armed frame");
    }

    private void assertHullOnlyFrame(String[] frame, String label) {
        assertEquals(label + " ready=1 must submit exactly one model part", 1, (int) Events.number(frame[0], "parts"));
        assertEquals(label + " census submission count matches armed snapshot", 1,
                (int) Events.number(frame[1], "submissions"));
        assertEquals(label + " live model has exactly one group (Hull)", 1,
                (int) Events.number(frame[1], "groupCount"));
        assertTrue(label + " Hull group present", "true".equals(Events.text(frame[1], "hullPresent")));
        assertFalse(label + " no Liquid group exists in reactor OBJ",
                "true".equals(Events.text(frame[1], "liquidPresent")));
        assertTrue(label + " Hull group has faces", Events.number(frame[1], "hullFaces") > 0.0D);
        assertTrue(label + " Hull group is UV-textured POSITION_TEX_NORMAL",
                "true".equals(Events.text(frame[1], "hullTextured")));
        assertEquals(label + " has zero untextured groups", 0, (int) Events.number(frame[1], "untextured"));
        assertFalse(label + " never applies Liquid Y scale",
                "true".equals(Events.text(frame[1], "scaleYSeen")));
    }

    private void assertCrystalliserIdleFrame(String[] frame, String label) {
        assertEquals(label + " idle must submit exactly Hull (one part)", 1, (int) Events.number(frame[0], "parts"));
        assertEquals(label + " idle census submission count is one", 1,
                (int) Events.number(frame[1], "submissions"));
        assertEquals(label + " crystalliser OBJ carries two groups Hull and Liquid", 2,
                (int) Events.number(frame[1], "groupCount"));
        assertTrue(label + " Hull present and non-empty", "true".equals(Events.text(frame[1], "hullPresent"))
                && Events.number(frame[1], "hullFaces") > 0.0D);
        assertTrue(label + " Hull group UV-textured", "true".equals(Events.text(frame[1], "hullTextured")));
        assertTrue(label + " Liquid group present and non-empty in model", "true".equals(Events.text(frame[1], "liquidPresent"))
                && Events.number(frame[1], "liquidFaces") > 0.0D);
        assertTrue(label + " Liquid group UV-textured so Liquid drawMode is POSITION_TEX_NORMAL",
                "true".equals(Events.text(frame[1], "liquidTextured")));
        assertEquals(label + " zero untextured groups", 0, (int) Events.number(frame[1], "untextured"));
        assertFalse(label + " idle branch never calls glScaled for Liquid",
                "true".equals(Events.text(frame[1], "scaleYSeen")));
        assertFalse(label + " idle clientRunning is false",
                "true".equals(Events.text(frame[1], "clientRunning")));
        assertFalse(label + " idle outputs are empty/null",
                "true".equals(Events.text(frame[1], "outputsNonEmpty")));
    }

    private void assertCrystalliserRunningFrame(String[] frame, String label) {
        int parts = (int) Events.number(frame[0], "parts");
        assertEquals("M4CRY running draws Hull and Liquid", 2, parts);
        assertEquals(label + " running census submission count is two (Hull then Liquid)", 2,
                (int) Events.number(frame[1], "submissions"));
        assertEquals(label + " running live model group count two", 2,
                (int) Events.number(frame[1], "groupCount"));
        assertTrue(label + " both groups non-empty and UV-textured",
                Events.number(frame[1], "hullFaces") > 0.0D && Events.number(frame[1], "liquidFaces") > 0.0D
                        && "true".equals(Events.text(frame[1], "hullTextured"))
                        && "true".equals(Events.text(frame[1], "liquidTextured")));
        assertEquals(label + " zero untextured groups", 0, (int) Events.number(frame[1], "untextured"));
        assertTrue(label + " Liquid Y scale transform was called", "true".equals(Events.text(frame[1], "scaleYSeen")));
        double p = Events.number(frame[1], "progress");
        double t = Events.number(frame[1], "totalProgress");
        assertTrue(label + " running totalProgress positive", t > 0.0D);
        double fraction = p / t;
        double expectedScaleY = fraction < 0.05D ? 20.0D * fraction : (1.1D - fraction * 1.111D);
        double actualScaleY = Events.number(frame[1], "scaleY");
        assertTrue(label + " Liquid scaleY matches renderer curve: expected " + expectedScaleY + " got " + actualScaleY,
                Math.abs(actualScaleY - expectedScaleY) < 0.005D && actualScaleY > 0.0D);
        assertTrue(label + " clientRunning true at running frame",
                "true".equals(Events.text(frame[1], "clientRunning")));
        assertTrue(label + " outputsNonEmpty true at running frame",
                "true".equals(Events.text(frame[1], "outputsNonEmpty")));
    }

    private String[] armedFrame(int x, int y, int z, int ready, String what) throws Exception {
        long mark = clientEvents().mark();
        int handle = bot().invokeStaticInt(ARMING, "open", x, y, z, ready).get("returned").getAsInt();
        String snap;
        String census = null;
        try {
            snap = clientEvents().awaitRecordWithFields(mark, "machine_render_snapshot",
                    what + " armed snapshot", LINK_TICKS, "handle", String.valueOf(handle));
            requireArranged(what + ": armed snapshot ready flag matches requested override: " + snap,
                    String.valueOf(ready == 1).equals(Events.text(snap, "ready")));
            long sSeq = (long) Events.number(snap, "seq");
            String raw = clientEvents().since(mark, "m4_chem_b_census");
            List<String> list = Events.recordsWhereAll(raw, "x", String.valueOf(x),
                    "y", String.valueOf(y), "z", String.valueOf(z));
            long bestSeq = Long.MAX_VALUE;
            JsonParser parser = new JsonParser();
            for (String rec : list) {
                long q = parser.parse(rec).getAsJsonObject().get("seq").getAsLong();
                if (q >= sSeq && q < bestSeq) {
                    bestSeq = q;
                    census = rec;
                }
            }
            requireArranged(what + ": census record found for armed render at seq >= " + sSeq, census != null);
        } finally {
            bot().invokeStaticInt(ARMING, "close", handle);
        }
        return new String[]{snap, census};
    }

    private Reply chooseRecipe(String simpleClass, boolean reactor) throws Exception {
        Reply first = read("stellurgytest machine recipe-info " + simpleClass + " 0");
        requireArranged("recipes registered for " + simpleClass + ": " + first.raw(),
                !first.has("error") && first.has("totalRecipes"));
        int total = first.integer("totalRecipes");
        int chosen = -1;
        int bestScore = -1;
        for (int i = 0; i < total; i++) {
            Reply r = read("stellurgytest machine recipe-info " + simpleClass + " " + i);
            int score = -1;
            if (!r.has("error") && r.has("ingredients") && r.has("outputs") && r.has("fluidIngredients")
                    && r.arrayLength("ingredients") == 1 && r.arrayLength("outputs") > 0
                    && r.arrayLength("fluidIngredients") <= (reactor ? 1 : 0)) {
                boolean fluidOk = r.arrayLength("fluidIngredients") == 0
                        || "nitrogen".equals(r.elements("fluidIngredients")[0].text("fluid"));
                String outItem = r.elements("outputs")[0].text("item");
                boolean plainOut = outItem != null && outItem.indexOf("armor") < 0
                        && outItem.indexOf("helmet") < 0 && outItem.indexOf("boots") < 0
                        && outItem.indexOf("leggings") < 0 && outItem.indexOf("chestplate") < 0;
                int t = r.integer("time");
                if (fluidOk && plainOut && t >= 80) {
                    if (reactor) {
                        score = "minecraft:bone".equals(r.elements("ingredients")[0].text("item"))
                                ? (100000 + t) : t;
                    } else {
                        score = (t >= 120 && t <= 600) ? (100000 - Math.abs(t - 300)) : t;
                    }
                }
            }
            if (score > bestScore) {
                bestScore = score;
                chosen = i;
            }
        }
        requireArranged("a simple non-sealing recipe exists for " + simpleClass + " of " + total, chosen >= 0);
        Reply chosenReply = read("stellurgytest machine recipe-info " + simpleClass + " " + chosen);
        scenario().record(simpleClass + "_chosen_recipe_index", chosen);
        scenario().record(simpleClass + "_recipe_info", chosenReply.raw());
        return chosenReply;
    }

    private int resizeToReviewSize() throws Exception {
        JsonObject reply = bot().invokeStaticInt(CAPTURE_RES, "resizeTo", 1280, 720);
        requireArranged("CaptureResolution.resizeTo returned packed previous size", reply != null && reply.has("returned"));
        int fov = bot().invokeStaticInt(CAPTURE_RES, "fovTenths").get("returned").getAsInt();
        assertEquals("review standard FOV is vanilla 70 degrees (700 tenths)", 700, fov);
        return reply.get("returned").getAsInt();
    }

    private String captureShot(String bareName, String fileName) throws Exception {
        bot().setHudHidden(true);
        JsonObject shot = bot().screenshot(bareName);
        requireArranged(fileName + " exists and non-empty: " + shot, shot != null
                && shot.get("exists").getAsBoolean() && shot.get("bytes").getAsLong() > 0L);
        requireArranged(fileName + " came from framebuffer: " + shot,
                shot.has("framebuffer") && shot.get("framebuffer").getAsBoolean());
        assertEquals(fileName + " width is review 1280", 1280, shot.get("width").getAsInt());
        assertEquals(fileName + " height is review 720", 720, shot.get("height").getAsInt());
        Path kept = TestArtefacts.keepCopy("m4-chem-b-ingame", fileName,
                Paths.get(shot.get("path").getAsString()));
        scenario().record("artefact_" + fileName, kept.toString());
        return kept.toAbsolutePath().toString();
    }

    private void fillLine(int x1, int y1, int z1, int x2, int y2, int z2, String block, String what)
            throws Exception {
        arrange("stellurgytest fill 0 " + x1 + " " + y1 + " " + z1 + " " + x2 + " " + y2 + " " + z2 + " " + block)
                .requireOk(what);
    }

    private void aimFromReportedEye(double tx, double ty, double tz) throws Exception {
        JsonObject self = bot().reportState();
        requireArranged("player position reported for aiming", self != null
                && self.has("playerX") && self.has("playerY") && self.has("playerZ"));
        double eyeX = self.get("playerX").getAsDouble();
        double eyeY = self.get("playerY").getAsDouble() + EYE_HEIGHT;
        double eyeZ = self.get("playerZ").getAsDouble();
        double dx = tx - eyeX;
        double dy = ty - eyeY;
        double dz = tz - eyeZ;
        bot().input().setLook((float) Math.toDegrees(Math.atan2(-dx, dz)),
                (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz))));
    }

    private double eyeDistanceTo(double tx, double ty, double tz) throws Exception {
        JsonObject self = bot().reportState();
        requireArranged("player position reported for distance check", self != null && self.has("playerX"));
        double dx = tx - self.get("playerX").getAsDouble();
        double dy = ty - (self.get("playerY").getAsDouble() + EYE_HEIGHT);
        double dz = tz - self.get("playerZ").getAsDouble();
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private void closeScreenIfOpen(String what) throws Exception {
        JsonObject state = bot().reportState();
        String screen = fieldOf(state, "screen");
        if (screen != null && !screen.isEmpty()) {
            long mark = clientEvents().mark();
            bot().input().pressScreenKey(Keyboard.KEY_ESCAPE);
            clientEvents().awaitMatching(mark, "client_gui_opened",
                    seen -> Events.anyRecordHas(seen, "gui", "none"),
                    "gui none after ESC", what, LINK_TICKS);
        }
        JsonObject after = bot().reportState();
        assertTrue("no GUI screen open for world capture: " + fieldOf(after, "screen"),
                fieldOf(after, "screen") != null && fieldOf(after, "screen").isEmpty());
    }

    private static String fieldOf(JsonObject obj, String field) {
        return obj != null && obj.has(field) && obj.get(field).isJsonPrimitive()
                ? obj.get(field).getAsString() : null;
    }

    private static int intField(JsonObject obj, String field) {
        return obj != null && obj.has(field) ? obj.get(field).getAsInt() : Integer.MIN_VALUE;
    }
}
