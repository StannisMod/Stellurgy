package dev.stannismod.stellurgy.test.client;

import com.github.stannismod.forge.testing.TestArtefacts;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.Plot;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Assert;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * NEW-GROUP: V1 solar-array and beacon TESR model asset and draw-branch contracts. No existing
 * shared group holds this cluster: LatheAnimationClientGroupTest pins universal readiness and
 * lathe pose (INV-CLR-17, INV-CLR-18), and V0MetalworkingModelCaptureGroupTest pins cutting and
 * rolling workpiece models (INV-CLR-28); neither pins the solar-array and beacon model groups,
 * swatch UVs, draw calls or beacon branch behaviour (INV-CLR-31, INV-CLR-32).
 *
 * Wiring this group does NOT see: the player input pipeline (fixtures, formation through the
 * try-complete probe verb and enable toggles are arranged by probe roles, never by player clicks),
 * unformed or half-built structure validation paths (readiness windows toggle canRender on an
 * already formed client tile and restore it on the same render), and pixel-exact spin rotation
 * (ring rotation is observed at GL11.glRotated inside RenderBeacon.render, while screenshots
 * record idle and active world views for visual review).
 *
 * Client readiness note read at source: TileMultiBlock.onDataPacket syncs canRender but not the
 * completeStructure field, so client assertions use canRender() (the ready field and the arming
 * window's own match condition), while server formation is asserted from try-complete and
 * consumer-info. Expected group names and AABBs are taken from the pre-existing asset contracts
 * (expected_group_aabb with tolerance 0.002 m and exact group lists), not from a test run.
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class V1PowerBeaconModelCaptureGroupTest extends AbstractSharedClientTest {

    @Override
    protected String subsystem() {
        return "v1-power-beacon-models";
    }

    @Override
    protected boolean clientNeedsFramebuffer() {
        return true;
    }

    @Override
    protected Plot.Lane lane() {
        // 22-block solar array plus a side-by-side beacon and viewing pads need a wider plot
        // than the 64-block default; stride equals plot size so plots never overlap.
        return new Plot.Lane(4000, 4000, 128, 128);
    }

    /**
     * INV-CLR-31: solar_array.obj carries non-empty UV-textured swatch groups (asset contract
     * groups Hull and Collector) drawn whole via renderAll() on a formed solar array with
     * canRender() true and not drawn when canRender() is false.
     */
    @Test
    @Pins("INV-CLR-31")
    @RedWitness(member = "RendererSolarArray#render",
            at = "if (!multiBlockTile.canRender())",
            replacedBy = "if (Boolean.FALSE)",
            fails = "M2 solar unready window must draw nothing",
            on = "2026-12-23")
    public void solarArrayModelMatchesContract() throws Exception {
        int budgetTicks = 200;
        scenario().arranging("clear solar-array working volume, lay deck and build NORTH fixture");
        clientEvents().mark();

        FixtureSite s = plot().siteAt(40, 30);
        s.requireClear(command -> arrange(command).raw(), 22, 10,
                "solar-array working volume above deck and around viewing pads");

        int cx = s.x;
        int cy = s.y;
        int cz = s.z;

        placeStone(cx - 5, cz - 3, cx + 5, cz + 24, cy - 1);
        placeStone(cx - 14, cz - 11, cx - 8, cz - 5, cy - 1);
        placeStone(cx + 16, cz + 10, cx + 21, cz + 15, cy - 1);
        placeStone(cx - 7, cz - 7, cx - 3, cz - 3, cy - 1);

        Reply fix = arrange("stellurgytest fixture multiblock solar-array 0 " + cx + " " + cy + " " + cz);
        fix.requireOk();
        int[] cp = fix.blockPos("controllerPos");
        scenario().requireArranged("solar fixture controller at requested block",
                cp[0] == cx && cp[1] == cy && cp[2] == cz);

        Reply tc = act("stellurgytest machine try-complete 0 " + cx + " " + cy + " " + cz);
        tc.requireOk();
        scenario().requireArranged("server solar-array formed on try-complete", tc.bool("isComplete"));

        // Triggers a fresh update packet carrying canRender and enabled to the client tile.
        Reply en = arrange("stellurgytest machine set-enabled 0 " + cx + " " + cy + " " + cz + " true");
        en.requireOk();
        scenario().requireArranged("server solar-array enabled flag set", en.bool("enabled"));

        // Stand near the machine aiming at it before opening renderer windows, so the client
        // receives the controller chunk and the TESR lies inside the camera frustum.
        aimFromFloor(cx - 9.5, cy, cz - 6.5, cx + 0.5, cy + 1.05, cz + 10.0,
                "initial solar viewing stance");

        Reply day0 = arrange("stellurgytest dim time 0");
        scenario().requireArranged("overworld day clock readable", !day0.has("error"));
        long savedDayTime = (long) day0.number("worldTime");
        long dayLength = (long) day0.number("rotationalPeriod");
        scenario().requireArranged("body rotational period sane", dayLength > 1000L);
        long noonTicks = Math.round(dayLength * 0.25);
        int prevDist = bot().setRenderDistance(8).get("previous").getAsInt();
        boolean prevHud = bot().setHudHidden(true).get("previous").getAsBoolean();
        try {
            // TimeCommandGuard moves the space clock forward to the body's next reading of target ticks.
            arrange("time set " + noonTicks);
            Reply day1 = arrange("stellurgytest dim time 0");
            long dayNow = (long) day1.number("worldTime");
            scenario().requireArranged("noon daylight arranged for game-lit model captures",
                    day1.bool("isDaytime") && Math.floorMod(dayNow - noonTicks, dayLength) < 120L);

            scenario().measuring("formed solar ready pass, loaded group census and renderAll count");
            long m1 = clientEvents().mark();
            String snap1;
            int h1 = openRenderWindow(cx, cy, cz, 1);
            try {
                snap1 = clientEvents().awaitRecordWithFields(m1, "machine_render_snapshot",
                        "M2 solar initial ready snapshot", budgetTicks, "handle", String.valueOf(h1));
            } finally {
                closeRenderWindow(h1);
            }
            Assert.assertEquals("M2 solar initial snapshot ready flag", "true", Events.text(snap1, "ready"));
            // RendererSolarArray.render calls model.renderAll() once and no other draw call (read whole method).
            Assert.assertEquals("M2 solar formed ready renderAll count", 1, (int) Events.number(snap1, "parts"));

            String census1 = clientEvents().awaitRecordWithFields(m1, "m2_model_draw",
                    "M2 solar formed ready census", budgetTicks,
                    "x", String.valueOf(cx), "y", String.valueOf(cy), "z", String.valueOf(cz), "canRender", "true");
            requireTexturedAsset(census1, new String[]{"Hull", "Collector"});
            JsonObject c1 = new JsonParser().parse(census1).getAsJsonObject();
            JsonObject hull = groupNamed(c1, "Hull");
            JsonObject collector = groupNamed(c1, "Collector");
            requireAabb(hull, -20.92, 0.02, -1.94, 1.0, 1.29, 0.94, 0.002, "solar Hull raw AABB");
            requireAabb(collector, -20.9, 1.05, -1.98566, -0.1, 1.74206, 0.98566, 0.002,
                    "solar Collector raw AABB");

            scenario().measuring("unready window on the same formed client tile");
            long m0 = clientEvents().mark();
            String snap0;
            int h0 = openRenderWindow(cx, cy, cz, 0);
            try {
                snap0 = clientEvents().awaitRecordWithFields(m0, "machine_render_snapshot",
                        "M2 solar unready window snapshot", budgetTicks, "handle", String.valueOf(h0));
            } finally {
                closeRenderWindow(h0);
            }
            Assert.assertEquals("M2 solar unready snapshot ready flag", "false", Events.text(snap0, "ready"));
            Assert.assertEquals("M2 solar unready window must draw nothing", 0, (int) Events.number(snap0, "parts"));

            scenario().asserting("restored readiness restores the whole model draw");
            long m2 = clientEvents().mark();
            String snap2;
            int h2 = openRenderWindow(cx, cy, cz, 1);
            try {
                snap2 = clientEvents().awaitRecordWithFields(m2, "machine_render_snapshot",
                        "M2 solar restored ready snapshot", budgetTicks, "handle", String.valueOf(h2));
            } finally {
                closeRenderWindow(h2);
            }
            Assert.assertEquals("M2 solar restored snapshot ready flag", "true", Events.text(snap2, "ready"));
            Assert.assertEquals("M2 solar restored renderAll count", 1, (int) Events.number(snap2, "parts"));

            scenario().measuring("capture formed solar-array world views on the client framebuffer");
            shootFromFloor("m2_solar_ingame_34", cx - 9.5, cy, cz - 6.5, cx + 0.5, cy + 1.05, cz + 10.0);
            shootFromFloor("m2_solar_ingame_gameplay", cx + 17.5, cy, cz + 12.5, cx + 0.5, cy + 1.05, cz + 11.5);
            shootFromFloor("m2_solar_ingame_close", cx - 3.5, cy, cz - 3.5, cx + 0.5, cy + 0.85, cz + 1.2);
        } finally {
            arrange("time set " + savedDayTime);
            bot().setRenderDistance(prevDist);
            bot().setHudHidden(prevHud);
        }
    }

    /**
     * INV-CLR-32: beacon.obj carries exactly Base, OuterSpin, InnerSpin on beacon.png, non-empty
     * and UV-textured; Base always, OuterSpin and InnerSpin drawn on a formed beacon with
     * canRender() true and rotated about Y on getMachineEnabled() branches (code read at
     * RenderBeacon.java:43-56: renderOnly calls sit outside the single-statement if bodies, so
     * all three draw whenever canRender() is true, while glRotated runs only when enabled), and
     * nothing is drawn when canRender() is false.
     */
    @Test
    @Pins("INV-CLR-32")
    @RedWitness(member = "RenderBeacon#render",
            at = "if (!multiBlockTile.canRender())",
            replacedBy = "if (Boolean.FALSE)",
            fails = "M2 beacon unready window must draw nothing",
            on = "2026-12-23")
    @RedWitness(member = "RenderBeacon#render",
            at = "if (multiBlockTile.getMachineEnabled()) GL11.glRotated((System.currentTimeMillis() & 0xFFFF) / 20d, 0, 1, 0);",
            replacedBy = "if (Boolean.FALSE) GL11.glRotated((System.currentTimeMillis() & 0xFFFF) / 20d, 0, 1, 0);",
            fails = "M2 beacon enabled outer ring rotation",
            on = "2026-12-23")
    public void beaconModelMatchesContract() throws Exception {
        int budgetTicks = 200;
        scenario().arranging("clear beacon and pair solar volumes, build both NORTH multiblocks");
        clientEvents().mark();

        int ox = plot().originX;
        int oz = plot().originZ;
        FixtureSite b = plot().siteAt(36, 30);
        b.requireClear(command -> arrange(command).raw(), 10, 10,
                "beacon working volume around cross foot and pole");

        int bcx = b.x;
        int bcy = b.y;
        int bcz = b.z;

        int pcx = ox + 58;
        int pcy = bcy;
        int pcz = oz + 30;
        // Clear and measure the pair solar air volume away from the beacon's claimed box.
        Reply pairAir = arrange("stellurgytest fill 0 " + (pcx - 3) + " " + (pcy + 1) + " " + (pcz - 3)
                + " " + (pcx + 4) + " " + (pcy + 10) + " " + (pcz + 24) + " minecraft:air");
        pairAir.requireOk();
        int pairDisplaced = pairAir.integer("placed");
        scenario().requireArranged("pair solar air working volume starts clear", pairDisplaced == 0);

        placeStone(bcx - 4, bcz - 2, bcx + 4, bcz + 5, bcy - 1);
        placeStone(bcx - 9, bcz - 9, bcx - 4, bcz - 4, bcy - 1);
        placeStone(pcx - 4, pcz - 3, pcx + 4, pcz + 23, pcy - 1);
        placeStone(ox + 44, oz + 3, ox + 51, oz + 9, bcy - 1);

        Reply pairFix = arrange("stellurgytest fixture multiblock solar-array 0 " + pcx + " " + pcy + " " + pcz);
        pairFix.requireOk();
        Reply pairTc = act("stellurgytest machine try-complete 0 " + pcx + " " + pcy + " " + pcz);
        pairTc.requireOk();
        scenario().requireArranged("server pair solar formed for side-by-side view", pairTc.bool("isComplete"));
        Reply pairEn = arrange("stellurgytest machine set-enabled 0 " + pcx + " " + pcy + " " + pcz + " true");
        pairEn.requireOk();

        Reply fix = arrange("stellurgytest fixture multiblock beacon 0 " + bcx + " " + bcy + " " + bcz);
        fix.requireOk();
        int[] bcp = fix.blockPos("controllerPos");
        int[] tip = fix.blockPos("tipPos");
        scenario().requireArranged("beacon fixture controller and tip positions",
                bcp[0] == bcx && bcp[1] == bcy && bcp[2] == bcz
                        && tip[0] == bcx && tip[1] == bcy + 4 && tip[2] == bcz + 1);

        Reply tc = act("stellurgytest machine try-complete 0 " + bcx + " " + bcy + " " + bcz);
        tc.requireOk();
        scenario().requireArranged("server beacon formed on try-complete", tc.bool("isComplete"));

        Reply dis = arrange("stellurgytest machine set-enabled 0 " + bcx + " " + bcy + " " + bcz + " false");
        dis.requireOk();
        scenario().requireArranged("server beacon disabled arrangement", !dis.bool("enabled"));
        Reply info0 = read("stellurgytest machine consumer-info 0 " + bcx + " " + bcy + " " + bcz);
        info0.requireOk();
        scenario().requireArranged("server consumer-info reports formed and disabled",
                info0.bool("formed") && !info0.bool("enabled"));

        aimFromFloor(bcx - 5.5, bcy, bcz - 5.5, bcx + 0.5, bcy + 2.5, bcz + 1.5,
                "initial beacon viewing stance");

        Reply day0 = arrange("stellurgytest dim time 0");
        scenario().requireArranged("overworld day clock readable before beacon views", !day0.has("error"));
        long savedDayTime = (long) day0.number("worldTime");
        long dayLength = (long) day0.number("rotationalPeriod");
        scenario().requireArranged("body rotational period sane before beacon views", dayLength > 1000L);
        long noonTicks = Math.round(dayLength * 0.25);
        int prevDist = bot().setRenderDistance(8).get("previous").getAsInt();
        boolean prevHud = bot().setHudHidden(true).get("previous").getAsBoolean();
        try {
            arrange("time set " + noonTicks);
            Reply day1 = arrange("stellurgytest dim time 0");
            long dayNow = (long) day1.number("worldTime");
            scenario().requireArranged("noon daylight arranged for beacon game-lit captures",
                    day1.bool("isDaytime") && Math.floorMod(dayNow - noonTicks, dayLength) < 120L);

            scenario().measuring("formed disabled beacon ready pass and exact three-group census");
            long m1 = clientEvents().mark();
            String snap1;
            int h1 = openRenderWindow(bcx, bcy, bcz, 1);
            try {
                snap1 = clientEvents().awaitRecordWithFields(m1, "machine_render_snapshot",
                        "M2 beacon initial ready snapshot", budgetTicks, "handle", String.valueOf(h1));
            } finally {
                closeRenderWindow(h1);
            }
            Assert.assertEquals("M2 beacon initial snapshot ready flag", "true", Events.text(snap1, "ready"));
            Assert.assertEquals("M2 beacon formed ready renderOnly count", 3, (int) Events.number(snap1, "parts"));

            String census1 = clientEvents().awaitRecordWithFields(m1, "m2_model_draw",
                    "M2 beacon formed ready census", budgetTicks,
                    "x", String.valueOf(bcx), "y", String.valueOf(bcy), "z", String.valueOf(bcz),
                    "canRender", "true", "enabled", "false");
            requireTexturedAsset(census1, new String[]{"Base", "OuterSpin", "InnerSpin"});
            JsonObject c1 = new JsonParser().parse(census1).getAsJsonObject();
            requireAabb(groupNamed(c1, "Base"), -0.46, 0.02, -1.46, 2.46, 4.3, 1.46, 0.002, "beacon Base raw AABB");
            requireAabb(groupNamed(c1, "OuterSpin"), -0.98, 2.86, -0.98, 0.98, 3.41, 0.98, 0.002,
                    "beacon OuterSpin raw AABB");
            requireAabb(groupNamed(c1, "InnerSpin"), -0.45399, 3.58, -0.45399, 0.45399, 4.14, 0.45399, 0.002,
                    "beacon InnerSpin raw AABB");
            // Spin groups must be centred on raw (0,0) so T(1,0,0) puts their rotation axis on
            // Base pole axis (1.0, 0.0), which maps onto the pole shaft and tip block centres.
            Assert.assertEquals("M2 beacon Base pole raw X centre", 1.0,
                    (groupNamed(c1, "Base").get("minX").getAsDouble() + groupNamed(c1, "Base").get("maxX").getAsDouble()) * 0.5, 0.01);
            Assert.assertEquals("M2 beacon Base pole raw Z centre", 0.0,
                    (groupNamed(c1, "Base").get("minZ").getAsDouble() + groupNamed(c1, "Base").get("maxZ").getAsDouble()) * 0.5, 0.01);

            scenario().measuring("beacon unready window on formed client tile");
            long m0 = clientEvents().mark();
            String snap0;
            int h0 = openRenderWindow(bcx, bcy, bcz, 0);
            try {
                snap0 = clientEvents().awaitRecordWithFields(m0, "machine_render_snapshot",
                        "M2 beacon unready window snapshot", budgetTicks, "handle", String.valueOf(h0));
            } finally {
                closeRenderWindow(h0);
            }
            Assert.assertEquals("M2 beacon unready snapshot ready flag", "false", Events.text(snap0, "ready"));
            Assert.assertEquals("M2 beacon unready window must draw nothing", 0, (int) Events.number(snap0, "parts"));

            scenario().asserting("beacon restored ready pass and disabled ring stillness");
            long m2 = clientEvents().mark();
            String snap2;
            int h2 = openRenderWindow(bcx, bcy, bcz, 1);
            try {
                snap2 = clientEvents().awaitRecordWithFields(m2, "machine_render_snapshot",
                        "M2 beacon restored ready snapshot", budgetTicks, "handle", String.valueOf(h2));
            } finally {
                closeRenderWindow(h2);
            }
            Assert.assertEquals("M2 beacon restored snapshot ready flag", "true", Events.text(snap2, "ready"));
            Assert.assertEquals("M2 beacon restored renderOnly count", 3, (int) Events.number(snap2, "parts"));

            long mDis = clientEvents().mark();
            String snapDis;
            int hDis = openRenderWindow(bcx, bcy, bcz, 1);
            try {
                snapDis = clientEvents().awaitRecordWithFields(mDis, "machine_render_snapshot",
                        "M2 beacon disabled spin-silence snapshot", budgetTicks, "handle", String.valueOf(hDis));
            } finally {
                closeRenderWindow(hDis);
            }
            Assert.assertEquals("M2 beacon disabled ready flag", "true", Events.text(snapDis, "ready"));
            Assert.assertEquals("M2 beacon disabled still draws three groups", 3, (int) Events.number(snapDis, "parts"));
            String censusDis = clientEvents().awaitRecordWithFields(mDis, "m2_model_draw",
                    "M2 beacon disabled census after mark", budgetTicks,
                    "x", String.valueOf(bcx), "y", String.valueOf(bcy), "z", String.valueOf(bcz), "enabled", "false");
            Assert.assertEquals("M2 beacon disabled census group count", 3,
                    new JsonParser().parse(censusDis).getAsJsonObject().get("groupCount").getAsInt());
            String xs = String.valueOf(bcx);
            String ys = String.valueOf(bcy);
            String zs = String.valueOf(bcz);
            List<String> outerDisabled = Events.recordsWhereAll(clientEvents().since(mDis, "m2_beacon_outer_spin"),
                    "x", xs, "y", ys, "z", zs);
            List<String> innerDisabled = Events.recordsWhereAll(clientEvents().since(mDis, "m2_beacon_inner_spin"),
                    "x", xs, "y", ys, "z", zs);
            Assert.assertTrue("M2 beacon disabled outer ring must not rotate", outerDisabled.isEmpty());
            Assert.assertTrue("M2 beacon disabled inner ring must not rotate", innerDisabled.isEmpty());

            scenario().measuring("capture idle formed beacon world view");
            shootFromFloor("m2_beacon_ingame_idle", bcx - 5.5, bcy, bcz - 5.5, bcx + 0.5, bcy + 2.5, bcz + 1.5);
            shootFromFloor("m2_beacon_ingame_head_idle", bcx - 2.5, bcy, bcz - 1.5, bcx + 0.5, bcy + 3.2, bcz + 1.5);

            scenario().measuring("enable beacon and observe client branch and spin records");
            long preEn = clientEvents().mark();
            Reply en = arrange("stellurgytest machine set-enabled 0 " + bcx + " " + bcy + " " + bcz + " true");
            en.requireOk();
            scenario().requireArranged("server beacon enabled set", en.bool("enabled"));
            Reply info1 = read("stellurgytest machine consumer-info 0 " + bcx + " " + bcy + " " + bcz);
            info1.requireOk();
            scenario().requireArranged("server consumer-info reports enabled and formed",
                    info1.bool("enabled") && info1.bool("formed"));

            clientEvents().awaitRecordWithFields(preEn, "m2_model_draw", "M2 beacon client enabled census",
                    budgetTicks, "x", xs, "y", ys, "z", zs, "enabled", "true", "canRender", "true");

            scenario().asserting("enabled branch rotates both rings about Y on canRender true and draws all three");
            long mSpin = clientEvents().mark();
            int hS = openRenderWindow(bcx, bcy, bcz, 1);
            String snapS;
            String innerRec;
            List<String> outerRecs;
            try {
                snapS = clientEvents().awaitRecordWithFields(mSpin, "machine_render_snapshot",
                        "M2 beacon enabled snapshot", budgetTicks, "handle", String.valueOf(hS));
                innerRec = clientEvents().awaitRecordWithFields(mSpin, "m2_beacon_inner_spin",
                        "M2 beacon enabled inner ring rotation", budgetTicks, "x", xs, "y", ys, "z", zs);
                outerRecs = Events.recordsWhereAll(clientEvents().since(mSpin, "m2_beacon_outer_spin"),
                        "x", xs, "y", ys, "z", zs);
            } finally {
                closeRenderWindow(hS);
            }
            Assert.assertEquals("M2 beacon enabled snapshot ready flag", "true", Events.text(snapS, "ready"));
            Assert.assertEquals("M2 beacon enabled renderOnly count", 3, (int) Events.number(snapS, "parts"));
            Assert.assertFalse("M2 beacon enabled outer ring rotation", outerRecs.isEmpty());
            String outerRec = outerRecs.get(outerRecs.size() - 1);

            Assert.assertEquals("M2 beacon outer spin axis X", 0.0, Events.number(outerRec, "axisX"), 1e-9);
            Assert.assertEquals("M2 beacon outer spin axis Y", 1.0, Events.number(outerRec, "axisY"), 1e-9);
            Assert.assertEquals("M2 beacon outer spin axis Z", 0.0, Events.number(outerRec, "axisZ"), 1e-9);
            Assert.assertTrue("M2 beacon outer spin non-negative angle",
                    !Double.isNaN(Events.number(outerRec, "angle")) && Events.number(outerRec, "angle") >= 0.0);
            Assert.assertEquals("M2 beacon outer spin recorded under canRender true", "true",
                    Events.text(outerRec, "canRender"));

            Assert.assertEquals("M2 beacon inner spin axis X", 0.0, Events.number(innerRec, "axisX"), 1e-9);
            Assert.assertEquals("M2 beacon inner spin axis Y", 1.0, Events.number(innerRec, "axisY"), 1e-9);
            Assert.assertEquals("M2 beacon inner spin axis Z", 0.0, Events.number(innerRec, "axisZ"), 1e-9);
            Assert.assertTrue("M2 beacon inner spin non-positive counter-rotation angle",
                    !Double.isNaN(Events.number(innerRec, "angle")) && Events.number(innerRec, "angle") <= 0.0);
            Assert.assertEquals("M2 beacon inner spin recorded under canRender true", "true",
                    Events.text(innerRec, "canRender"));

            scenario().measuring("capture active enabled beacon and side-by-side pair world views");
            shootFromFloor("m2_beacon_ingame_enabled", bcx - 5.5, bcy, bcz - 5.5, bcx + 0.5, bcy + 2.5, bcz + 1.5);
            shootFromFloor("m2_beacon_ingame_head_enabled", bcx - 2.5, bcy, bcz - 1.5, bcx + 0.5, bcy + 3.2, bcz + 1.5);

            // Positive liveness that both pair subjects are rendering before the shared frame.
            long mPair = clientEvents().mark();
            int hP = openRenderWindow(pcx, pcy, pcz, 1);
            String snapP;
            try {
                snapP = clientEvents().awaitRecordWithFields(mPair, "machine_render_snapshot",
                        "M2 pair solar ready snapshot", budgetTicks, "handle", String.valueOf(hP));
            } finally {
                closeRenderWindow(hP);
            }
            Assert.assertEquals("M2 pair solar snapshot ready flag", "true", Events.text(snapP, "ready"));
            Assert.assertEquals("M2 pair solar renderAll count", 1, (int) Events.number(snapP, "parts"));
            clientEvents().awaitRecordWithFields(mPair, "m2_model_draw", "M2 pair beacon rendering census",
                    budgetTicks, "x", xs, "y", ys, "z", zs, "canRender", "true");

            shootFromFloor("m2_beacon_pair_ingame", ox + 47.5, bcy, oz + 8.5, ox + 47.5, bcy + 2.2, oz + 31.5);
        } finally {
            arrange("time set " + savedDayTime);
            bot().setRenderDistance(prevDist);
            bot().setHudHidden(prevHud);
        }
    }

    private void placeStone(int x1, int z1, int x2, int z2, int y) throws Exception {
        Reply r = arrange("stellurgytest fill 0 " + x1 + " " + y + " " + z1 + " " + x2 + " " + y + " " + z2
                + " minecraft:stone");
        r.requireOk();
    }

    private int openRenderWindow(int x, int y, int z, int ready) throws Exception {
        return bot().invokeStaticInt("dev.stannismod.stellurgy.test.trace.MachineRenderArming", "open", x, y, z, ready)
                .get("returned").getAsInt();
    }

    private void closeRenderWindow(int handle) throws Exception {
        bot().invokeStaticInt("dev.stannismod.stellurgy.test.trace.MachineRenderArming", "close", handle);
    }

    private void aimFromFloor(double px, double py, double pz, double tx, double ty, double tz,
                              String what) throws Exception {
        float[] angles = anglesFromEye(px, py + 1.6, pz, tx, ty, tz);
        standOnFloorTheClientHolds(px, py, pz, angles[0], angles[1], what);
        bot().setLook(angles[0], angles[1]);
        JsonObject st = bot().reportState();
        float eyeY = st.get("playerY").getAsFloat() + st.get("playerEyeHeightBlocks").getAsFloat();
        float[] refined = anglesFromEye(st.get("playerX").getAsFloat(), eyeY, st.get("playerZ").getAsFloat(),
                tx, ty, tz);
        bot().setLook(refined[0], refined[1]);
        JsonObject check = bot().reportState();
        scenario().requireArranged(what + ": player stands on pad near target height",
                Math.abs(check.get("playerY").getAsFloat() - (float) py) < 0.6f);
        scenario().requireArranged(what + ": client look applied",
                angleDiff(check.get("playerYaw").getAsFloat(), refined[0]) < 1.0f
                        && Math.abs(check.get("playerPitch").getAsFloat() - refined[1]) < 1.0f);
    }

    private void shootFromFloor(String name, double px, double py, double pz,
                                double tx, double ty, double tz) throws Exception {
        aimFromFloor(px, py, pz, tx, ty, tz, "camera stance for " + name);
        bot().setHudHidden(true);
        JsonObject shot = bot().screenshot(name);
        boolean ok = shot.get("exists").getAsBoolean()
                && shot.get("bytes").getAsLong() > 0L
                && shot.get("framebuffer").getAsBoolean();
        scenario().requireArranged("screenshot instrument captured framebuffer frame " + name, ok);
        Path kept = TestArtefacts.keepCopy("m2ingame", name + ".png", Paths.get(shot.get("path").getAsString()));
        scenario().requireArranged("screenshot artefact copy exists for " + name, Files.exists(kept));
        scenario().record("shot_" + name, kept.toAbsolutePath().toString());
    }

    private static float[] anglesFromEye(double ex, double ey, double ez, double tx, double ty, double tz) {
        double dx = tx - ex;
        double dz = tz - ez;
        double dy = ty - ey;
        double horiz = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        float pitch = (float) (-Math.toDegrees(Math.atan2(dy, horiz)));
        return new float[]{yaw, pitch};
    }

    private static float angleDiff(float a, float b) {
        float d = (a - b) % 360.0f;
        if (d > 180.0f) {
            d -= 360.0f;
        }
        if (d < -180.0f) {
            d += 360.0f;
        }
        return Math.abs(d);
    }

    private static void requireTexturedAsset(String censusRec, String[] expectedGroups) {
        JsonObject c = new JsonParser().parse(censusRec).getAsJsonObject();
        Assert.assertFalse("loaded model is not a degraded null model", c.get("modelNull").getAsBoolean());
        Assert.assertEquals("exact loaded group count", expectedGroups.length, c.get("groupCount").getAsInt());
        Assert.assertEquals("no untextured groups", 0, c.get("untexturedGroups").getAsInt());
        Assert.assertEquals("no untextured faces", 0, c.get("untexturedFaces").getAsInt());
        Assert.assertEquals("no empty or non-drawable groups", 0, c.get("nonDrawableGroups").getAsInt());

        JsonArray groups = c.getAsJsonArray("groups");
        Assert.assertEquals("groups array length matches groupCount", expectedGroups.length, groups.size());
        Set<String> seen = new HashSet<>();
        for (JsonElement e : groups) {
            JsonObject g = e.getAsJsonObject();
            String name = g.get("name").getAsString();
            seen.add(name);
            Assert.assertTrue("group " + name + " has faces", g.get("faces").getAsInt() > 0);
            Assert.assertTrue("group " + name + " drawMode is POSITION_TEX_NORMAL", g.get("textured").getAsBoolean());
            Assert.assertTrue("group " + name + " glDrawingMode set", g.get("glMode").getAsInt() != -1);
            double minU = g.get("minU").getAsDouble();
            double maxU = g.get("maxU").getAsDouble();
            double minV = g.get("minV").getAsDouble();
            double maxV = g.get("maxV").getAsDouble();
            Assert.assertTrue("group " + name + " UVs interior to atlas swatches",
                    minU > 0.001 && maxU < 0.999 && minV > 0.001 && maxV < 0.999 && minU <= maxU && minV <= maxV);
        }
        Assert.assertEquals("group name set equals asset contract", new HashSet<>(Arrays.asList(expectedGroups)), seen);
    }

    private static JsonObject groupNamed(JsonObject census, String name) {
        JsonObject found = null;
        for (JsonElement e : census.getAsJsonArray("groups")) {
            JsonObject g = e.getAsJsonObject();
            if (name.equals(g.get("name").getAsString())) {
                found = g;
            }
        }
        Assert.assertNotNull("group present in census: " + name, found);
        return found;
    }

    private static void requireAabb(JsonObject group, double minX, double minY, double minZ,
                                    double maxX, double maxY, double maxZ, double tol, String what) {
        Assert.assertEquals(what + " minX", minX, group.get("minX").getAsDouble(), tol);
        Assert.assertEquals(what + " minY", minY, group.get("minY").getAsDouble(), tol);
        Assert.assertEquals(what + " minZ", minZ, group.get("minZ").getAsDouble(), tol);
        Assert.assertEquals(what + " maxX", maxX, group.get("maxX").getAsDouble(), tol);
        Assert.assertEquals(what + " maxY", maxY, group.get("maxY").getAsDouble(), tol);
        Assert.assertEquals(what + " maxZ", maxZ, group.get("maxZ").getAsDouble(), tol);
    }
}
