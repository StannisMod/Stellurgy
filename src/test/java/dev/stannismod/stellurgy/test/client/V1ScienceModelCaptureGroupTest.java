package dev.stannismod.stellurgy.test.client;

import com.github.stannismod.forge.testing.TestArtefacts;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Assert;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * NEW-GROUP: V1 science TESR model contracts ({@code INV-CLR-29}, {@code INV-CLR-30}). Existing client
 * model groups pin machine recipe-progress poses or panel draws on process machines; none holds the
 * observatory shutter/telescope group selection across open progress and readiness or the biome
 * scanner's whole-model UV-swatched draw contract, so this group holds that science-render cluster
 * on one shared client pair.
 *
 * <p>Mechanics-test wiring: probe verbs lay and complete the multiblock structures and set enable,
 * clock and weather inputs; the client TESRs act on their own render frames. This group does not
 * see the player's hammer/right-click formation path or GUI toggle path, nor render appearance
 * scoring beyond the captured frames.</p>
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class V1ScienceModelCaptureGroupTest extends AbstractSharedClientTest {

    @Override
    protected String subsystem() {
        return "v1-science-models";
    }

    @Override
    protected boolean clientNeedsFramebuffer() {
        return true;
    }

    @Test
    @Pins("INV-CLR-30")
    @RedWitness(member = "RenderBiomeScanner#render", at = "if (!multiBlockTile.canRender())",
            replacedBy = "if (Boolean.FALSE)", fails = "INVCLR30 unready parts",
            verdict = "biome scanner unready guard suppresses renderAll on unready formed tile",
            on = "2026-12-23")
    @RedWitness(member = "RenderBiomeScanner#render", at = "if (!multiBlockTile.canRender())",
            replacedBy = "if (Boolean.TRUE)", fails = "INVCLR30 ready parts",
            verdict = "biome scanner formed ready guard draws whole model once via renderAll",
            on = "2026-12-23")
    public void biomeScannerModelMatchesContract() throws Exception {
        int dim = site().dim;
        int x0 = plot().originX;
        int z0 = plot().originZ;
        final int cx = x0 + 20;
        final int cy = 150;
        final int cz = z0 + 22;
        int prevRenderDistance = -1;
        int[] prevPad = new int[]{-1, -1, -1};
        try {
            scenario().arranging("stage plot for formed biome scanner and clear apron");
            fillBox(dim, x0 + 12, cy - 3, z0 + 14, x0 + 44, cy + 16, z0 + 32, "minecraft:air");
            fillBox(dim, x0 + 14, cy - 4, z0 + 16, x0 + 43, cy - 4, z0 + 30, "minecraft:stone");

            Reply fixture = arrange("stellurgytest fixture multiblock biome-scanner " + dim + " "
                    + cx + " " + cy + " " + cz).requireOk();
            int[] bb = fixture.intArray("boundingBox");
            scenario().requireArranged("biome scanner fixture placed every cell (unresolved=0): " + fixture.raw(),
                    fixture.integer("unresolved") == 0);
            scenario().requireArranged("biome scanner fixture bounding box matches structure layout: "
                    + fixture.raw(), bb.length == 6
                    && bb[0] == cx - 2 && bb[1] == cy - 3 && bb[2] == cz - 2
                    && bb[3] == cx + 2 && bb[4] == cy && bb[5] == cz + 2);
            scenario().record("biomeScanner_controller", cx + "," + cy + "," + cz);

            moveCameraPad(dim, prevPad, x0 + 20, cy + 6, z0 + 10);
            float[] initialLook = lookAngles(x0 + 20.5, cy + 7.62, z0 + 10.5,
                    cx + 0.5, cy + 0.5, cz + 0.5);
            standOnFloorTheClientHolds(x0 + 20.5, cy + 6, z0 + 10.5,
                    initialLook[0], initialLook[1], "initial viewpoint beside biome scanner");
            bot().setLook(initialLook[0], initialLook[1]);
            prevRenderDistance = bot().setRenderDistance(8).get("previous").getAsInt();

            scenario().measuring("complete biome scanner structure on server and on client");
            long formMark = clientEvents().mark();
            Reply formed = act("stellurgytest machine try-complete " + dim + " " + cx + " " + cy + " " + cz);
            scenario().requireArranged("biome scanner attemptCompleteStructure formed structure: "
                    + formed.raw(), formed.requireOk().bool("isComplete") && formed.bool("attempted"));
            clientEvents().awaitMatching(formMark, "m1_biomescanner_census",
                    since -> censusAt(since, cx, cy, cz, true, -1.0) != null,
                    "canRender=true at " + cx + "," + cy + "," + cz,
                    "client biome scanner canRender true after formation", 300);

            scenario().asserting("INV-CLR-30 loaded groups are non-empty and UV-textured");
            long censusMark = clientEvents().mark();
            String censusSince = clientEvents().awaitMatching(censusMark, "m1_biomescanner_census",
                    since -> censusAt(since, cx, cy, cz, true, -1.0) != null,
                    "fresh canRender=true census at " + cx + "," + cy + "," + cz,
                    "loaded biome scanner OBJ census", 200);
            String censusRec = censusAt(censusSince, cx, cy, cz, true, -1.0);
            JsonObject cObj = new JsonParser().parse(censusRec).getAsJsonObject();
            JsonArray groups = cObj.getAsJsonArray("groups");
            int groupCount = cObj.get("groupCount").getAsInt();
            int untextured = cObj.get("untextured").getAsInt();
            boolean hasBase = false, hasMount = false, hasHead = false, allNamesOk = true;
            boolean allNonempty = true, allTextured = true, allUv = true, allExtent = true;
            for (int i = 0; i < groups.size(); i++) {
                JsonObject g = groups.get(i).getAsJsonObject();
                String gn = g.get("name").getAsString();
                hasBase |= "Base".equals(gn);
                hasMount |= "Mount".equals(gn);
                hasHead |= "SensorHead".equals(gn);
                allNamesOk &= "Base".equals(gn) || "Mount".equals(gn) || "SensorHead".equals(gn);
                allNonempty &= g.get("faces").getAsInt() > 0;
                allTextured &= g.get("textured").getAsBoolean();
                JsonArray uv = g.getAsJsonArray("uv");
                double minU = uv.get(0).getAsDouble(), maxU = uv.get(1).getAsDouble();
                double minV = uv.get(2).getAsDouble(), maxV = uv.get(3).getAsDouble();
                allUv &= minU >= 0.0 && maxU <= 1.0 && minV >= 0.0 && maxV <= 1.0
                        && maxU >= minU && maxV >= minV;
                JsonArray mn = g.getAsJsonArray("min");
                JsonArray mx = g.getAsJsonArray("max");
                allExtent &= mx.get(0).getAsDouble() > mn.get(0).getAsDouble()
                        && mx.get(1).getAsDouble() > mn.get(1).getAsDouble()
                        && mx.get(2).getAsDouble() > mn.get(2).getAsDouble();
            }
            Assert.assertEquals("biome scanner loaded group count must be three", 3, groupCount);
            Assert.assertEquals("biome scanner exact group set Base, Mount, SensorHead",
                    true, hasBase && hasMount && hasHead && allNamesOk && groups.size() == 3);
            Assert.assertEquals("biome scanner untextured group count must be zero", 0, untextured);
            Assert.assertTrue("biome scanner every group non-empty, POSITION_TEX_NORMAL, swatch UVs and volume",
                    allNonempty && allTextured && allUv && allExtent);

            scenario().asserting("INV-CLR-30 draws renderAll only when formed canRender is true");
            String unready = armedSnapshot(cx, cy, cz, 0);
            Assert.assertEquals("INVCLR30 unready parts: " + unready,
                    0, (int) Events.number(unready, "parts"));

            String ready = armedSnapshot(cx, cy, cz, 1);
            Assert.assertEquals("INVCLR30 ready parts: " + ready,
                    1, (int) Events.number(ready, "parts"));
            Assert.assertTrue("biome scanner ready snapshot observed canRender true",
                    Boolean.parseBoolean(Events.text(ready, "ready")));
            Assert.assertEquals("biome scanner renderAll draws one whole model submission per call",
                    1, (int) Events.number(ready, "parts"));

            scenario().step(scenario().phase(), "capture in-game biome scanner views and family pair");
            setSkyPhaseTarget(false);
            captureShot(dim, prevPad, "bio_formed_34", x0 + 16, cy + 3, z0 + 16,
                    cx + 0.5, cy - 0.1, cz + 0.5, "m1_biomescanner_census", cx, cy, cz, -1.0);
            captureShot(dim, prevPad, "bio_front_operator", x0 + 20, cy + 3, z0 + 15,
                    cx + 0.5, cy + 0.3, cz + 0.5, "m1_biomescanner_census", cx, cy, cz, -1.0);
            captureShot(dim, prevPad, "bio_focal_closeup", x0 + 25, cy + 5, z0 + 18,
                    cx + 0.5, cy + 2.1, cz + 0.5, "m1_biomescanner_census", cx, cy, cz, -1.0);
            captureShot(dim, prevPad, "bio_scale_16m", x0 + 30, cy + 8, z0 + 30,
                    cx + 0.5, cy - 0.3, cz + 0.5, "m1_biomescanner_census", cx, cy, cz, -1.0);

            int ox = x0 + 38, oy = cy - 2, oz = z0 + 22;
            Reply obsFixture = arrange("stellurgytest fixture multiblock observatory " + dim + " "
                    + ox + " " + oy + " " + oz).requireOk();
            scenario().requireArranged("family observatory fixture placed: " + obsFixture.raw(),
                    obsFixture.ok());
            Reply obsFormed = act("stellurgytest machine try-complete " + dim + " " + ox + " " + oy + " " + oz);
            scenario().requireArranged("family observatory formed on server: " + obsFormed.raw(),
                    obsFormed.requireOk().bool("isComplete"));
            clientEvents().awaitMatching(clientEvents().mark(), "m1_observatory_census",
                    since -> censusAt(since, ox, oy, oz, true, -1.0) != null,
                    "family observatory canRender=true at " + ox + "," + oy + "," + oz,
                    "client family observatory canRender true", 300);
            captureShot(dim, prevPad, "family_pair_34", x0 + 29, 151, z0 + 38,
                    x0 + 29.5, cy - 0.5, z0 + 23.5, "m1_biomescanner_census", cx, cy, cz, -1.0);

            if (prevPad[1] >= 0) {
                fillBox(dim, prevPad[0] - 1, prevPad[1] - 1, prevPad[2] - 1,
                        prevPad[0] + 1, prevPad[1] + 3, prevPad[2] + 1, "minecraft:air");
                prevPad[1] = -1;
            }
        } finally {
            if (prevRenderDistance >= 0) {
                bot().setRenderDistance(prevRenderDistance);
            }
            bot().setHudHidden(false);
            arrange("stellurgytest weather set " + dim + " clear 100000 now");
            bot().resetClientState();
        }
    }

    @Test
    @Pins("INV-CLR-29")
    @RedWitness(member = "RendererObservatory#render", at = "if (!multiBlockTile.canRender())",
            replacedBy = "if (Boolean.FALSE)", fails = "INVCLR29 unready parts",
            verdict = "observatory canRender guard suppresses all group draws when unready",
            on = "2026-12-23")
    @RedWitness(member = "RendererObservatory#render", at = "if (offset != 0f)",
            replacedBy = "if (Boolean.FALSE)", fails = "INVCLR29 open parts",
            verdict = "observatory non-zero open progress branch draws scope axis and sliding casings",
            on = "2026-12-23")
    public void observatoryModelMatchesContract() throws Exception {
        int dim = site().dim;
        int x0 = plot().originX;
        int z0 = plot().originZ;
        final int cx = x0 + 22;
        final int cy = 150;
        final int cz = z0 + 20;
        int prevRenderDistance = -1;
        int[] prevPad = new int[]{-1, -1, -1};
        try {
            scenario().arranging("stage open-air observatory footprint and apron");
            fillBox(dim, cx - 7, cy - 1, cz - 4, cx + 7, cy + 14, cz + 10, "minecraft:air");
            fillBox(dim, cx - 1, cy + 15, cz - 1, cx + 1, cy + 60, cz + 1, "minecraft:air");

            Reply fixture = arrange("stellurgytest fixture multiblock observatory " + dim + " "
                    + cx + " " + cy + " " + cz).requireOk();
            scenario().requireArranged("observatory fixture placed controller at expected pos: "
                    + fixture.raw(), fixture.requireBlockPos("controllerPos")[0] == cx
                    && fixture.requireBlockPos("controllerPos")[1] == cy
                    && fixture.requireBlockPos("controllerPos")[2] == cz);
            fillBox(dim, cx - 5, cy - 2, cz - 3, cx + 5, cy - 2, cz + 8, "minecraft:stone");
            scenario().record("observatory_controller", cx + "," + cy + "," + cz);

            moveCameraPad(dim, prevPad, x0 + 14, cy + 9, z0 + 13);
            float[] initialLook = lookAngles(x0 + 14.5, cy + 10.62, z0 + 13.5,
                    cx + 0.5, cy + 1.2, cz + 2.5);
            standOnFloorTheClientHolds(x0 + 14.5, cy + 9, z0 + 13.5,
                    initialLook[0], initialLook[1], "initial viewpoint beside observatory");
            bot().setLook(initialLook[0], initialLook[1]);
            prevRenderDistance = bot().setRenderDistance(8).get("previous").getAsInt();

            scenario().measuring("complete observatory on server and observe closed client render");
            long formMark = clientEvents().mark();
            Reply formed = act("stellurgytest machine try-complete " + dim + " " + cx + " " + cy + " " + cz);
            scenario().requireArranged("observatory attemptCompleteStructure formed structure: "
                    + formed.raw(), formed.requireOk().bool("isComplete") && formed.bool("attempted"));
            String closedSince = clientEvents().awaitMatching(formMark, "m1_observatory_census",
                    since -> censusAt(since, cx, cy, cz, true, -1.0) != null
                            && Events.number(censusAt(since, cx, cy, cz, true, -1.0), "openProgress") == 0.0,
                    "canRender=true and openProgress=0 at " + cx + "," + cy + "," + cz,
                    "formed closed observatory client census", 300);
            String closedRec = censusAt(closedSince, cx, cy, cz, true, -1.0);
            Assert.assertEquals("observatory initial closed open progress must be zero",
                    0.0, Events.number(closedRec, "openProgress"), 1e-6);

            scenario().asserting("INV-CLR-29 loaded model has five named UV-textured groups");
            JsonObject cObj = new JsonParser().parse(closedRec).getAsJsonObject();
            JsonArray groups = cObj.getAsJsonArray("groups");
            int groupCount = cObj.get("groupCount").getAsInt();
            int untextured = cObj.get("untextured").getAsInt();
            boolean hasBase = false, hasScope = false, hasAxis = false, hasCm = false, hasCp = false;
            boolean allNamesOk = true, allNonempty = true, allTextured = true, allUv = true, allExtent = true;
            for (int i = 0; i < groups.size(); i++) {
                JsonObject g = groups.get(i).getAsJsonObject();
                String gn = g.get("name").getAsString();
                hasBase |= "Base".equals(gn);
                hasScope |= "Scope".equals(gn);
                hasAxis |= "Axis".equals(gn);
                hasCm |= "CasingXMinus".equals(gn);
                hasCp |= "CasingXPlus".equals(gn);
                allNamesOk &= "Base".equals(gn) || "Scope".equals(gn) || "Axis".equals(gn)
                        || "CasingXMinus".equals(gn) || "CasingXPlus".equals(gn);
                allNonempty &= g.get("faces").getAsInt() > 0;
                allTextured &= g.get("textured").getAsBoolean();
                JsonArray uv = g.getAsJsonArray("uv");
                double minU = uv.get(0).getAsDouble(), maxU = uv.get(1).getAsDouble();
                double minV = uv.get(2).getAsDouble(), maxV = uv.get(3).getAsDouble();
                allUv &= minU >= 0.0 && maxU <= 1.0 && minV >= 0.0 && maxV <= 1.0
                        && maxU >= minU && maxV >= minV;
                JsonArray mn = g.getAsJsonArray("min");
                JsonArray mx = g.getAsJsonArray("max");
                allExtent &= mx.get(0).getAsDouble() > mn.get(0).getAsDouble()
                        && mx.get(1).getAsDouble() > mn.get(1).getAsDouble()
                        && mx.get(2).getAsDouble() > mn.get(2).getAsDouble();
            }
            Assert.assertEquals("observatory loaded group count must be five", 5, groupCount);
            Assert.assertEquals("observatory exact five group names",
                    true, hasBase && hasScope && hasAxis && hasCm && hasCp && allNamesOk && groups.size() == 5);
            Assert.assertEquals("observatory untextured group count must be zero", 0, untextured);
            Assert.assertTrue("observatory every group non-empty, POSITION_TEX_NORMAL, swatch UVs and volume",
                    allNonempty && allTextured && allUv && allExtent);

            scenario().asserting("INV-CLR-29 draw branch selection at closed and unready states");
            String closedSnap = armedSnapshot(cx, cy, cz, 1);
            Assert.assertEquals("observatory closed zero open progress draws three base/casing groups: "
                    + closedSnap, 3, (int) Events.number(closedSnap, "parts"));

            String unready = armedSnapshot(cx, cy, cz, 0);
            Assert.assertEquals("INVCLR29 unready parts: " + unready,
                    0, (int) Events.number(unready, "parts"));

            scenario().arranging("clear weather, golden-hour non-daytime sky and machine enabled to open");
            arrange("stellurgytest weather set " + dim + " clear 200000 now").requireOk();
            setSkyPhaseTarget(true);
            Reply env = read("stellurgytest block light-at " + dim + " " + cx + " " + (cy + 1) + " " + cz);
            scenario().record("open_environment_read", env.raw());
            Reply enabled = arrange("stellurgytest machine set-enabled " + dim + " " + cx + " " + cy + " " + cz + " true");
            scenario().requireArranged("observatory machine set-enabled true took effect: " + enabled.raw(),
                    enabled.requireOk().bool("enabled"));

            clientEvents().awaitMatching(clientEvents().mark(), "m1_observatory_census",
                    since -> censusAt(since, cx, cy, cz, true, 0.999) != null,
                    "canRender=true and openProgress>=0.999 at " + cx + "," + cy + "," + cz,
                    "client observatory reaches fully open openProgress", 600);

            scenario().asserting("INV-CLR-29 open progress branch draws base plus scope axis and casings");
            String openSnap = armedSnapshot(cx, cy, cz, 1);
            Assert.assertEquals("INVCLR29 open parts: " + openSnap,
                    5, (int) Events.number(openSnap, "parts"));

            scenario().step(scenario().phase(), "capture in-game open observatory views");
            captureShot(dim, prevPad, "obs_open_34", x0 + 14, cy + 9, z0 + 13,
                    cx + 0.5, cy + 1.2, cz + 2.5, "m1_observatory_census", cx, cy, cz, 0.999);
            captureShot(dim, prevPad, "obs_open_front", x0 + 22, cy + 4, z0 + 11,
                    cx + 0.5, cy + 1.3, cz + 2.5, "m1_observatory_census", cx, cy, cz, 0.999);
            captureShot(dim, prevPad, "obs_open_lens_closeup", x0 + 22, cy + 5, z0 + 16,
                    cx + 0.5, cy + 3.49, cz + 1.17, "m1_observatory_census", cx, cy, cz, 0.999);
            captureShot(dim, prevPad, "obs_open_high_front", x0 + 22, cy + 14, z0 + 11,
                    cx + 0.5, cy + 1.6, cz + 2.2, "m1_observatory_census", cx, cy, cz, 0.999);
            captureShot(dim, prevPad, "obs_open_scale_16m", x0 + 31, cy + 5, z0 + 10,
                    cx + 0.5, cy + 1.2, cz + 2.5, "m1_observatory_census", cx, cy, cz, 0.999);

            scenario().arranging("disable observatory and restore day to close shutters again");
            long closeMark = clientEvents().mark();
            arrange("stellurgytest machine set-enabled " + dim + " " + cx + " " + cy + " " + cz + " false")
                    .requireOk();
            clientEvents().awaitMatching(closeMark, "m1_observatory_census",
                    since -> censusAtZeroProgress(since, cx, cy, cz) != null,
                    "openProgress=0.0 census after closeMark at " + cx + "," + cy + "," + cz,
                    "client observatory openProgress returns to zero", 600);

            String closedAgain = armedSnapshot(cx, cy, cz, 1);
            Assert.assertEquals("observatory re-closed zero open progress draws three groups: "
                    + closedAgain, 3, (int) Events.number(closedAgain, "parts"));

            setSkyPhaseTarget(true);
            captureShot(dim, prevPad, "obs_closed_34", x0 + 14, cy + 9, z0 + 13,
                    cx + 0.5, cy + 1.2, cz + 2.5, "m1_observatory_census", cx, cy, cz, -1.0);
            captureShot(dim, prevPad, "obs_closed_front", x0 + 22, cy + 4, z0 + 11,
                    cx + 0.5, cy + 1.3, cz + 2.5, "m1_observatory_census", cx, cy, cz, -1.0);
            captureShot(dim, prevPad, "obs_closed_scale_16m", x0 + 31, cy + 5, z0 + 10,
                    cx + 0.5, cy + 1.2, cz + 2.5, "m1_observatory_census", cx, cy, cz, -1.0);
            setSkyPhaseTarget(false);
            captureShot(dim, prevPad, "obs_closed_noon_34", x0 + 14, cy + 9, z0 + 13,
                    cx + 0.5, cy + 1.2, cz + 2.5, "m1_observatory_census", cx, cy, cz, -1.0);

            if (prevPad[1] >= 0) {
                fillBox(dim, prevPad[0] - 1, prevPad[1] - 1, prevPad[2] - 1,
                        prevPad[0] + 1, prevPad[1] + 3, prevPad[2] + 1, "minecraft:air");
                prevPad[1] = -1;
            }
        } finally {
            if (prevRenderDistance >= 0) {
                bot().setRenderDistance(prevRenderDistance);
            }
            bot().setHudHidden(false);
            arrange("stellurgytest weather set " + dim + " clear 100000 now");
            bot().resetClientState();
        }
    }

    private static int skySubtractedAt(long worldTimeModPeriod, long period) {
        float f1 = (float) ((worldTimeModPeriod + 1L) % period) / (float) period - 0.25F;
        if (f1 < 0.0F) {
            f1 += 1.0F;
        }
        if (f1 > 1.0F) {
            f1 -= 1.0F;
        }
        float f2 = f1;
        float curved = 1.0F - (float) ((Math.cos((double) f1 * Math.PI) + 1.0D) / 2.0D);
        float celestial = f2 + (curved - f2) / 3.0F;
        float inner = 1.0F - (net.minecraft.util.math.MathHelper.cos(
                celestial * ((float) Math.PI * 2.0F)) * 2.0F + 0.5F);
        float clamped = inner < 0.0F ? 0.0F : (inner > 1.0F ? 1.0F : inner);
        return (int) ((1.0F - (1.0F - clamped)) * 11.0F);
    }

    private void setSkyPhaseTarget(boolean wantNight) throws Exception {
        Reply t = arrange("stellurgytest dim time " + site().dim);
        scenario().requireArranged("dim time answered worldTime and rotationalPeriod: " + t.raw(),
                t.has("worldTime") && t.has("rotationalPeriod") && t.integer("rotationalPeriod") > 0);
        final long period = t.integer("rotationalPeriod");
        final int wantValue = wantNight ? 4 : 0;
        long startAnchor = 0L;
        boolean anchorFound = false;
        for (long i = 0; i < period; i++) {
            if (!anchorFound && skySubtractedAt(i, period) == 0) {
                startAnchor = i;
                anchorFound = true;
            }
        }
        long bestStart = 0L, bestLen = -1L;
        long curStart = -1L, curLen = 0L;
        for (long off = 0; off <= period; off++) {
            long j = Math.floorMod(startAnchor + off, period);
            boolean hit = off < period && skySubtractedAt(j, period) == wantValue;
            if (hit && curStart < 0L) {
                curStart = j;
                curLen = 1L;
            } else if (hit) {
                curLen++;
            } else if (curStart >= 0L) {
                if (curLen > bestLen) {
                    bestLen = curLen;
                    bestStart = curStart;
                }
                curStart = -1L;
                curLen = 0L;
            }
        }
        scenario().requireArranged("sky phase band exists for want=" + wantNight + " period=" + period,
                bestLen > 0L);
        long targetMod = wantNight
                ? Math.floorMod(bestStart + Math.min(20L, bestLen / 4L), period)
                : Math.floorMod(bestStart + bestLen / 2L, period);
        long curMod = Math.floorMod(t.longInteger("worldTime"), period);
        long delta = Math.floorMod(targetMod - curMod, period);
        arrange("time add " + delta);
        scenario().record(wantNight ? "night_phase_set" : "noon_phase_set",
                "period=" + period + " targetMod=" + targetMod + " bandLen=" + bestLen
                        + " expectedSubtracted=" + skySubtractedAt(targetMod, period) + " add=" + delta);
    }

    private static String censusAt(String sinceReply, int x, int y, int z,
                                   boolean needCanRender, double minOpen) {
        String best = null;
        List<String> all = Events.records(sinceReply);
        for (int i = 0; i < all.size(); i++) {
            String r = all.get(i);
            boolean posMatch = (int) Events.number(r, "x") == x
                    && (int) Events.number(r, "y") == y
                    && (int) Events.number(r, "z") == z;
            boolean readyMatch = !needCanRender || Boolean.parseBoolean(Events.text(r, "canRender"));
            boolean openMatch = minOpen < 0.0 || Events.number(r, "openProgress") >= minOpen;
            if (posMatch && readyMatch && openMatch) {
                best = r;
            }
        }
        return best;
    }

    private static String censusAtZeroProgress(String sinceReply, int x, int y, int z) {
        String best = null;
        List<String> all = Events.records(sinceReply);
        for (int i = 0; i < all.size(); i++) {
            String r = all.get(i);
            if ((int) Events.number(r, "x") == x
                    && (int) Events.number(r, "y") == y
                    && (int) Events.number(r, "z") == z
                    && Events.number(r, "openProgress") == 0.0) {
                best = r;
            }
        }
        return best;
    }

    private String armedSnapshot(int cx, int cy, int cz, int readyFlag) throws Exception {
        int handle = -1;
        boolean closed = false;
        String rec = null;
        JsonObject closeReply = null;
        try {
            long mark = clientEvents().mark();
            JsonObject opened = bot().invokeStaticInt(
                    "dev.stannismod.stellurgy.test.trace.MachineRenderArming", "open", cx, cy, cz, readyFlag);
            scenario().requireArranged("MachineRenderArming.open accepted: " + opened,
                    opened != null && opened.has("ok") && opened.get("ok").getAsBoolean()
                            && opened.has("returned"));
            final int openedHandle = Integer.parseInt(opened.get("returned").getAsString());
            handle = openedHandle;
            String since = clientEvents().awaitMatching(mark, "machine_render_snapshot",
                    reply -> !Events.recordsWhere(reply, "handle", String.valueOf(openedHandle)).isEmpty(),
                    "handle = " + openedHandle,
                    "armed machine_render_snapshot for handle " + openedHandle, 200);
            List<String> matches = Events.recordsWhere(since, "handle", String.valueOf(openedHandle));
            scenario().requireArranged("snapshot record present for handle " + openedHandle,
                    !matches.isEmpty());
            rec = matches.get(matches.size() - 1);
            closeReply = bot().invokeStaticInt(
                    "dev.stannismod.stellurgy.test.trace.MachineRenderArming", "close", openedHandle);
            closed = true;
        } finally {
            if (!closed && handle >= 0) {
                bot().invokeStaticInt(
                        "dev.stannismod.stellurgy.test.trace.MachineRenderArming", "close", handle);
            }
        }
        scenario().requireArranged("arming window consumed by an actual target render (close=1): "
                + closeReply, closeReply != null && closeReply.has("returned")
                && Integer.parseInt(closeReply.get("returned").getAsString()) == 1);
        return rec;
    }

    private void captureShot(int dim, int[] prevPad, String name, int fx, int footY, int fz,
                             double tx, double ty, double tz,
                             String censusType, int targetX, int targetY, int targetZ, double minOpen)
            throws Exception {
        moveCameraPad(dim, prevPad, fx, footY, fz);
        double camX = fx + 0.5, camZ = fz + 0.5, eyeY = footY + 1.62;
        float[] look = lookAngles(camX, eyeY, camZ, tx, ty, tz);
        standOnFloorTheClientHolds(camX, footY, camZ, look[0], look[1], "camera viewpoint for " + name);
        bot().setLook(look[0], look[1]);
        scenario().requireArranged("camera pad clear of controller sky column for " + name,
                minOpen < 0.9 || Math.abs(fx - targetX) > 1 || Math.abs(fz - targetZ) > 1);
        clientEvents().awaitMatching(clientEvents().mark(), censusType,
                since -> censusAt(since, targetX, targetY, targetZ, true, minOpen) != null,
                "post-camera TESR frame at " + targetX + "," + targetY + "," + targetZ,
                "TESR rendered from viewpoint of " + name, 200);
        bot().setHudHidden(true);
        JsonObject shot = bot().screenshot(name);
        scenario().requireArranged("screenshot captured from readable framebuffer (" + name + "): " + shot,
                shot != null && shot.has("exists") && shot.get("exists").getAsBoolean()
                        && shot.has("bytes") && shot.get("bytes").getAsLong() > 0
                        && shot.has("framebuffer") && shot.get("framebuffer").getAsBoolean());
        Path kept = TestArtefacts.keepCopy("v1science", name + ".png",
                Paths.get(shot.get("path").getAsString()));
        double dx = tx - camX, dy = ty - eyeY, dz = tz - camZ;
        scenario().record(name + "_png", kept.toString());
        scenario().record(name + "_eye", camX + "," + eyeY + "," + camZ
                + " yaw=" + Math.round(look[0] * 10.0) / 10.0
                + " pitch=" + Math.round(look[1] * 10.0) / 10.0
                + " dist=" + Math.round(Math.sqrt(dx * dx + dy * dy + dz * dz) * 100.0) / 100.0 + "m");
    }

    private static float[] lookAngles(double ex, double ey, double ez, double tx, double ty, double tz) {
        double dx = tx - ex, dy = ty - ey, dz = tz - ez;
        double horiz = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) Math.toDegrees(Math.atan2(-dy, horiz));
        return new float[]{yaw, pitch};
    }

    private void moveCameraPad(int dim, int[] prevPad, int fx, int footY, int fz) throws Exception {
        if (prevPad[1] >= 0) {
            fillBox(dim, prevPad[0], prevPad[1] - 1, prevPad[2],
                    prevPad[0], prevPad[1] + 3, prevPad[2], "minecraft:air");
        }
        fillBox(dim, fx, footY, fz, fx, footY + 3, fz, "minecraft:air");
        fillBox(dim, fx, footY - 1, fz, fx, footY - 1, fz, "minecraft:stone");
        prevPad[0] = fx;
        prevPad[1] = footY;
        prevPad[2] = fz;
    }

    private void fillBox(int dim, int x1, int y1, int z1, int x2, int y2, int z2, String blockId)
            throws Exception {
        long vol = (long) (Math.abs(x2 - x1) + 1) * (Math.abs(y2 - y1) + 1) * (Math.abs(z2 - z1) + 1);
        scenario().requireArranged("fill box stays inside own plot: (" + x1 + "," + y1 + "," + z1
                + ")..(" + x2 + "," + y2 + "," + z2 + ")",
                plot().containsBox(Math.min(x1, x2), Math.min(z1, z2),
                        Math.max(x1, x2), Math.max(z1, z2)));
        scenario().requireArranged("fill box volume within probe cap: " + vol, vol <= 32768L);
        arrange("stellurgytest fill " + dim + " " + x1 + " " + y1 + " " + z1 + " "
                + x2 + " " + y2 + " " + z2 + " " + blockId).requireOk();
    }
}
