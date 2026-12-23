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
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;

import java.nio.file.Paths;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * NEW-GROUP: solo railgun V1 model asset and TESR contract group on one shared client boot.
 * Covers the exact two-group Base/Barrel swatch-textured model, the readiness guard, the non-recoil
 * whole-model submission and the live recoil two-group submission of the railgun renderer.
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class RailgunModelCaptureGroupTest extends AbstractSharedClientTest {

    @Override
    protected String subsystem() {
        return "railgun-model";
    }

    @Override
    protected boolean clientNeedsFramebuffer() {
        return true;
    }

    /**
     * Pins INV-CLR-40: a formed railgun's model exposes exactly Base and Barrel with swatch UVs; an
     * unready window draws nothing; an idle window outside recoil draws one whole-model submission;
     * and a live powered fire moves the client recoil stamp and draws Base and Barrel separately.
     */
    @Test
    @Pins("INV-CLR-40")
    @RedWitness(member = "RendererRailgun#render",
            at = "if (!multiBlockTile.canRender())",
            replacedBy = "if (Boolean.FALSE)",
            fails = "INV-CLR-40 unready window parts",
            on = "2026-12-23",
            verdict = "canRender guard bypassed lets unready railgun draw model parts")
    @RedWitness(member = "RendererRailgun#render",
            at = "if (tile.getWorld().getTotalWorldTime() - multiBlockTile.recoil - 20 <= 0)",
            replacedBy = "if (Boolean.TRUE)",
            fails = "INV-CLR-40 idle window parts",
            on = "2026-12-23",
            verdict = "forced recoil condition draws two group submissions instead of whole model")
    public void railgunModelMatchesContract() throws Exception {
        int previousRenderDistance = bot().setRenderDistance(8).get("previous").getAsInt();
        boolean previousHudHidden = bot().setHudHidden(true).get("previous").getAsBoolean();
        try {
            scenario().arranging("clear two disjoint sites on this plot and place NORTH railgun fixtures");
            Plot plot = plot();
            FixtureSite sourceSite = plot.siteAt(20, 20);
            FixtureSite destSite = plot.siteAt(46, 46);
            sourceSite.makeRoom(c -> arrange(c).raw(), 7, 18, "source railgun working volume");
            destSite.makeRoom(c -> arrange(c).raw(), 7, 18, "destination railgun working volume");

            Reply fxSource = arrange("stellurgytest fixture multiblock railgun 0 "
                    + sourceSite.x + " " + sourceSite.y + " " + sourceSite.z).requireOk();
            int[] ctrlSource = fxSource.blockPos("controllerPos");
            final int cx = ctrlSource[0];
            final int cy = ctrlSource[1];
            final int cz = ctrlSource[2];

            Reply fxDest = arrange("stellurgytest fixture multiblock railgun 0 "
                    + destSite.x + " " + destSite.y + " " + destSite.z).requireOk();
            int[] ctrlDest = fxDest.blockPos("controllerPos");
            final int dcx = ctrlDest[0];
            final int dcy = ctrlDest[1];
            final int dcz = ctrlDest[2];

            Reply formSource = act("stellurgytest machine try-complete 0 " + cx + " " + cy + " " + cz).requireOk();
            scenario().requireArranged("source railgun structure formed by production validation",
                    formSource.bool("isComplete"));
            Reply formDest = act("stellurgytest machine try-complete 0 " + dcx + " " + dcy + " " + dcz).requireOk();
            scenario().requireArranged("destination railgun structure formed by production validation",
                    formDest.bool("isComplete"));
            arrange("stellurgytest machine set-enabled 0 " + cx + " " + cy + " " + cz + " false").requireOk();

            double axisX = cx + 0.5;
            double axisZ = cz + 3.5;
            // Move the viewer beside the source railgun first so client chunks load and the TESR renders.
            standOnViewingPad(cy + 7, 11.0, -9.0, axisX, cy + 4.9, axisZ, cx, cy, cz,
                    "full mast three-quarter viewing pad");
            setNoonSolarTimeAndLinkClient(cx, cy, cz);

            long readyMark = clientEvents().mark();
            String readyCensus = clientEvents().awaitRecordWithFields(readyMark, "m7_railgun_census",
                    "client holds a render-ready railgun at controller position", 200,
                    "x", String.valueOf(cx), "y", String.valueOf(cy), "z", String.valueOf(cz),
                    "canRender", "true");
            // Renderer readiness on the client is canRender() (INV-CLR-40); server formation was
            // established by try-complete. Client isComplete() is not synced by handleUpdateTag.
            scenario().requireArranged("client railgun reports canRender true before armed windows",
                    "true".equals(Events.text(readyCensus, "canRender")));

            scenario().measuring("observing armed TESR submissions and loaded model group census");
            long markIdle = clientEvents().mark();
            int handleIdle = bot().invokeStaticInt("dev.stannismod.stellurgy.test.trace.MachineRenderArming",
                    "open", cx, cy, cz, 1).get("returned").getAsInt();
            String snapIdle;
            String censusIdle;
            try {
                snapIdle = clientEvents().awaitRecordWithFields(markIdle, "machine_render_snapshot",
                        "idle armed render on formed source railgun", 200, "handle", String.valueOf(handleIdle));
                censusIdle = clientEvents().awaitRecordWithFields(markIdle, "m7_railgun_census",
                        "group census from ready renders of source railgun", 200,
                        "x", String.valueOf(cx), "y", String.valueOf(cy), "z", String.valueOf(cz),
                        "canRender", "true");
            } finally {
                bot().invokeStaticInt("dev.stannismod.stellurgy.test.trace.MachineRenderArming", "close", handleIdle);
            }
            double recoilIdle = Events.number(censusIdle, "recoil");
            double worldTimeIdle = Events.number(censusIdle, "worldTime");
            scenario().requireArranged("source railgun has never recoiled before idle branch window",
                    recoilIdle == 0.0 && (worldTimeIdle - recoilIdle) > 20.0);

            long markUnready = clientEvents().mark();
            int handleUnready = bot().invokeStaticInt("dev.stannismod.stellurgy.test.trace.MachineRenderArming",
                    "open", cx, cy, cz, 0).get("returned").getAsInt();
            String snapUnready;
            try {
                snapUnready = clientEvents().awaitRecordWithFields(markUnready, "machine_render_snapshot",
                        "unready armed render on formed source railgun", 200, "handle", String.valueOf(handleUnready));
            } finally {
                bot().invokeStaticInt("dev.stannismod.stellurgy.test.trace.MachineRenderArming", "close", handleUnready);
            }

            long markRestored = clientEvents().mark();
            int handleRestored = bot().invokeStaticInt("dev.stannismod.stellurgy.test.trace.MachineRenderArming",
                    "open", cx, cy, cz, 1).get("returned").getAsInt();
            String snapRestored;
            try {
                snapRestored = clientEvents().awaitRecordWithFields(markRestored, "machine_render_snapshot",
                        "restored ready armed render on source railgun", 200, "handle", String.valueOf(handleRestored));
            } finally {
                bot().invokeStaticInt("dev.stannismod.stellurgy.test.trace.MachineRenderArming", "close", handleRestored);
            }

            scenario().asserting("INV-CLR-40 model groups, idle renderAll and readiness branch contract");
            int groupCount = (int) Events.number(censusIdle, "groupCount");
            assertEquals("INV-CLR-40 loaded group count", 2, groupCount);
            assertEquals("INV-CLR-40 untextured group count", 0, (int) Events.number(censusIdle, "untextured"));
            JsonArray groups = new JsonParser().parse(censusIdle).getAsJsonObject().getAsJsonArray("groups");
            assertEquals("INV-CLR-40 census groups array size", 2, groups.size());
            int baseFaces = 0;
            int barrelFaces = 0;
            boolean baseTextured = false;
            boolean barrelTextured = false;
            boolean onlyKnownGroups = true;
            for (JsonElement el : groups) {
                JsonObject g = el.getAsJsonObject();
                String name = g.get("name").getAsString();
                int faces = g.get("faces").getAsInt();
                boolean textured = g.get("textured").getAsBoolean();
                if ("Base".equals(name)) {
                    baseFaces = faces;
                    baseTextured = textured;
                } else if ("Barrel".equals(name)) {
                    barrelFaces = faces;
                    barrelTextured = textured;
                } else {
                    onlyKnownGroups = false;
                }
            }
            assertTrue("INV-CLR-40 exact group names Base and Barrel only", onlyKnownGroups);
            assertTrue("INV-CLR-40 Base group non-empty and textured", baseFaces > 0 && baseTextured);
            assertTrue("INV-CLR-40 Barrel group non-empty and textured", barrelFaces > 0 && barrelTextured);

            int partsIdle = (int) Events.number(snapIdle, "parts");
            assertEquals("INV-CLR-40 idle window parts", 1, partsIdle);
            assertEquals("INV-CLR-40 idle snapshot ready flag", "true", Events.text(snapIdle, "ready"));

            int partsUnready = (int) Events.number(snapUnready, "parts");
            assertEquals("INV-CLR-40 unready window parts", 0, partsUnready);
            assertEquals("INV-CLR-40 unready snapshot ready flag", "false", Events.text(snapUnready, "ready"));

            int partsRestored = (int) Events.number(snapRestored, "parts");
            assertEquals("INV-CLR-40 restored ready window parts", 1, partsRestored);
            assertEquals("INV-CLR-40 restored ready window flag", "true", Events.text(snapRestored, "ready"));

            float[] fullPose = standOnViewingPad(cy + 7, 11.0, -9.0, axisX, cy + 4.9, axisZ, cx, cy, cz,
                    "full mast three-quarter viewing pad");
            keepShot("railgun_idle_full_34", "railgun_idle_full_34", fullPose);

            float[] borePose = standOnViewingPad(cy + 12, -2.0, 2.0, axisX, cy + 10.35, axisZ, cx, cy, cz,
                    "elevated muzzle bore viewing pad");
            keepShot("railgun_muzzle_open_bore", "railgun_muzzle_open_bore", borePose);

            float[] mechPose = standOnViewingPad(cy + 3, -7.0, 7.0, axisX, cy + 5.1, axisZ, cx, cy, cz,
                    "barrel mechanism side viewing pad");
            keepShot("railgun_idle_mechanism", "railgun_idle_mechanism", mechPose);

            scenario().arranging("charge power plugs and load linked cargo while machine stays disabled");
            for (int plugOffsetX = 1; plugOffsetX >= -1; plugOffsetX--) {
                Reply pc = arrange("stellurgytest machine plug-capacity 0 "
                        + (cx + plugOffsetX) + " " + cy + " " + (cz + 6) + " 2000000");
                scenario().requireArranged("power plug capacity raised at x offset " + plugOffsetX,
                        !pc.has("error") && pc.ok());
            }
            Reply filledIdle = act("stellurgytest machine consumer-update-with-energy 0 "
                    + cx + " " + cy + " " + cz + " 2000000").requireOk();
            scenario().requireArranged("railgun battery filled while disabled without firing",
                    filledIdle.integer("storedAfterFe") >= 100000
                            && filledIdle.integer("storedAfterFe") == filledIdle.integer("storedBeforeFe"));
            Reply prep1 = arrange("stellurgytest infra railgun-prepare-cargo 0 "
                    + cx + " " + cy + " " + cz + " 0 " + dcx + " " + dcy + " " + dcz
                    + " minecraft:iron_ingot 4").requireOk();
            scenario().requireArranged("linker and cargo arranged for first live fire",
                    prep1.bool("linkerSet") && prep1.bool("loadedInput") && prep1.integer("inPortCount") > 0);

            standOnFloorTheClientHolds(mechPose[0], mechPose[1], mechPose[2], mechPose[3], mechPose[4],
                    "re-aim on barrel cradle close viewing pad before first fire");
            aimAndSettleLook(mechPose[3], mechPose[4], cx, cy, cz);

            long recMark1 = clientEvents().mark();
            arrange("stellurgytest machine set-enabled 0 " + cx + " " + cy + " " + cz + " true").requireOk();
            act("stellurgytest machine consumer-update-with-energy 0 "
                    + cx + " " + cy + " " + cz + " 2000000").requireOk();
            arrange("stellurgytest machine set-enabled 0 " + cx + " " + cy + " " + cz + " false").requireOk();

            String recReply1 = clientEvents().awaitMatchingEvery(recMark1, "m7_railgun_census",
                    reply -> findRecoilCensus(reply, cx, cy, cz, 1L, 4.0) != null,
                    "client railgun recoil stamp set with dt inside [0, 4]",
                    "first live fire recoil observed on client tile", 120, 2);
            String recRecord1 = findRecoilCensus(recReply1, cx, cy, cz, 1L, 4.0);
            scenario().requireArranged("recoil census record present after matched link", recRecord1 != null);
            long recoilStamp1 = (long) Events.number(recRecord1, "recoil");

            scenario().asserting("INV-CLR-40 live recoil sync and recoil window render capture");
            assertTrue("INV-CLR-40 live fire set nonzero client recoil stamp", recoilStamp1 > 0);
            keepShot("railgun_recoil_mechanism", "railgun_recoil_mechanism", mechPose);
            long postShotMark = clientEvents().mark();
            String afterShotCensus = clientEvents().awaitRecordWithFields(postShotMark, "m7_railgun_census",
                    "census render after live recoil screenshot carrying same recoil stamp", 200,
                    "x", String.valueOf(cx), "y", String.valueOf(cy), "z", String.valueOf(cz),
                    "recoil", String.valueOf(recoilStamp1));
            double dtAfterShot = Events.number(afterShotCensus, "worldTime")
                    - Events.number(afterShotCensus, "recoil");
            assertTrue("INV-CLR-40 live recoil screenshot inside 20 tick window", dtAfterShot <= 20.0 && dtAfterShot >= 0.0);

            scenario().arranging("load second cargo stack for armed live recoil submission count");
            Reply prep2 = arrange("stellurgytest infra railgun-prepare-cargo 0 "
                    + cx + " " + cy + " " + cz + " 0 " + dcx + " " + dcy + " " + dcz
                    + " minecraft:iron_ingot 4").requireOk();
            scenario().requireArranged("second cargo load arranged for armed recoil window",
                    prep2.bool("linkerSet") && prep2.bool("loadedInput"));

            long recMark2 = clientEvents().mark();
            arrange("stellurgytest machine set-enabled 0 " + cx + " " + cy + " " + cz + " true").requireOk();
            act("stellurgytest machine consumer-update-with-energy 0 "
                    + cx + " " + cy + " " + cz + " 2000000").requireOk();
            arrange("stellurgytest machine set-enabled 0 " + cx + " " + cy + " " + cz + " false").requireOk();

            final long minSecondRecoil = recoilStamp1 + 1;
            String recReply2 = clientEvents().awaitMatchingEvery(recMark2, "m7_railgun_census",
                    reply -> findRecoilCensus(reply, cx, cy, cz, minSecondRecoil, 6.0) != null,
                    "client railgun second recoil stamp set with dt inside [0, 6]",
                    "second live fire recoil observed on client tile", 120, 2);
            String recRecord2 = findRecoilCensus(recReply2, cx, cy, cz, minSecondRecoil, 6.0);
            scenario().requireArranged("second recoil census record present after matched link", recRecord2 != null);
            final long recoilStamp2 = (long) Events.number(recRecord2, "recoil");

            long markSnapLive = clientEvents().mark();
            int handleLive = bot().invokeStaticInt("dev.stannismod.stellurgy.test.trace.MachineRenderArming",
                    "open", cx, cy, cz, 1).get("returned").getAsInt();
            String snapLive;
            try {
                snapLive = clientEvents().awaitRecordWithFields(markSnapLive, "machine_render_snapshot",
                        "armed render during live second recoil window", 30, "handle", String.valueOf(handleLive));
            } finally {
                bot().invokeStaticInt("dev.stannismod.stellurgy.test.trace.MachineRenderArming", "close", handleLive);
            }
            long postSnapMark = clientEvents().mark();
            String afterSnapCensus = clientEvents().awaitRecordWithFields(postSnapMark, "m7_railgun_census",
                    "census render after armed live recoil snapshot carrying second recoil stamp", 200,
                    "x", String.valueOf(cx), "y", String.valueOf(cy), "z", String.valueOf(cz),
                    "recoil", String.valueOf(recoilStamp2));

            scenario().asserting("INV-CLR-40 live recoil draws Base and Barrel as two group submissions");
            double dtAfterSnap = Events.number(afterSnapCensus, "worldTime")
                    - Events.number(afterSnapCensus, "recoil");
            int partsLive = (int) Events.number(snapLive, "parts");
            assertTrue("INV-CLR-40 second live fire advanced client recoil stamp", recoilStamp2 > recoilStamp1);
            assertTrue("INV-CLR-40 armed recoil render inside 20 tick window", dtAfterSnap <= 20.0 && dtAfterSnap >= 0.0);
            assertEquals("INV-CLR-40 live recoil armed parts", 2, partsLive);
        } finally {
            bot().setRenderDistance(previousRenderDistance);
            bot().setHudHidden(previousHudHidden);
        }
    }

    private float[] standOnViewingPad(int padY, double awayX, double awayZ,
                                      double targetX, double targetY, double targetZ,
                                      int cx, int cy, int cz, String what) throws Exception {
        double wantedX = targetX + awayX;
        double wantedZ = targetZ + awayZ;
        int bx = (int) Math.floor(wantedX);
        int bz = (int) Math.floor(wantedZ);
        int xLo = awayX >= 0 ? bx : bx - 5;
        int xHi = awayX >= 0 ? bx + 5 : bx;
        int zLo = awayZ >= 0 ? bz : bz - 5;
        int zHi = awayZ >= 0 ? bz + 5 : bz;
        arrange("stellurgytest fill 0 " + xLo + " " + padY + " " + zLo
                + " " + xHi + " " + padY + " " + zHi + " minecraft:barrier").requireOk();
        float feetX = (float) (bx + 0.5);
        float feetY = (float) (padY + 1.0);
        float feetZ = (float) (bz + 0.5);
        double dx = targetX - feetX;
        double dz = targetZ - feetZ;
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) Math.toDegrees(Math.atan2((feetY + 1.62) - targetY, Math.sqrt(dx * dx + dz * dz)));
        standOnFloorTheClientHolds(feetX, feetY, feetZ, yaw, pitch, what);
        aimAndSettleLook(yaw, pitch, cx, cy, cz);
        return new float[]{feetX, feetY, feetZ, yaw, pitch};
    }

    private void aimAndSettleLook(float yaw, float pitch, int cx, int cy, int cz) throws Exception {
        long beforeAim = clientEvents().mark();
        String preAim = clientEvents().awaitRecordWithFields(beforeAim, "m7_railgun_census",
                "client render before aim change on source railgun", 100,
                "x", String.valueOf(cx), "y", String.valueOf(cy), "z", String.valueOf(cz), "canRender", "true");
        int settledTick = (int) Events.number(preAim, "tick") + 2;
        bot().setLook(yaw, pitch);
        long afterAim = clientEvents().mark();
        clientEvents().awaitRecordWithFields(afterAim, "m7_railgun_census",
                "client render two ticks after aim change applied on source railgun", 100,
                "x", String.valueOf(cx), "y", String.valueOf(cy), "z", String.valueOf(cz),
                "tick", String.valueOf(settledTick));
    }

    private void keepShot(String shotName, String fileBase, float[] pose) throws Exception {
        bot().setHudHidden(true);
        JsonObject state = bot().reportState();
        double px = state.get("playerX").getAsDouble();
        double py = state.get("playerY").getAsDouble();
        double pz = state.get("playerZ").getAsDouble();
        double pyaw = state.get("playerYaw").getAsDouble();
        double ppitch = state.get("playerPitch").getAsDouble();
        double yawDiff = Math.abs(((pyaw - pose[3]) % 360.0 + 540.0) % 360.0 - 180.0);
        scenario().requireArranged("camera holds intended viewing pose for " + shotName
                        + " expectedFeet=(" + pose[0] + "," + pose[1] + "," + pose[2] + ")"
                        + " expectedYawPitch=(" + pose[3] + "," + pose[4] + ") actual=" + state,
                Math.abs(px - pose[0]) <= 1.0
                        && Math.abs(py - pose[1]) <= 1.5
                        && Math.abs(pz - pose[2]) <= 1.0
                        && yawDiff <= 2.0
                        && Math.abs(ppitch - pose[4]) <= 2.0);
        JsonObject shot = bot().screenshot(shotName);
        scenario().requireArranged("screenshot instrument produced a non-empty FBO capture for " + shotName,
                shot.get("exists").getAsBoolean()
                        && shot.get("bytes").getAsInt() > 0
                        && shot.get("framebuffer").getAsBoolean());
        TestArtefacts.keepCopy("railgun-model-m7", fileBase + ".png", Paths.get(shot.get("path").getAsString()));
    }

    private void setNoonSolarTimeAndLinkClient(int cx, int cy, int cz) throws Exception {
        JsonObject dimTime = new JsonParser().parse(arrange("stellurgytest dim time 0").raw()).getAsJsonObject();
        long spaceClockNow = dimTime.get("spaceClock").getAsLong();
        long timeOfDayNow = Math.floorMod(dimTime.get("worldTime").getAsLong(), 24000L);
        long targetSpaceClock = spaceClockNow + Math.floorMod(6000L - timeOfDayNow, 24000L);
        long clockMark = clientEvents().mark();
        arrange("stellurgytest space set-clock " + targetSpaceClock).requireOk();
        try {
            clientEvents().awaitMatchingEvery(clockMark, "m7_railgun_census",
                    reply -> clientDaytimeCensus(reply, cx, cy, cz) != null,
                    "source railgun client renders with local solar daytime tod in [4500, 9000]",
                    "client world holds bright solar daytime for railgun screenshots", 500, 2);
        } catch (AssertionError miss) {
            String tail = clientEvents().since(clockMark, "m7_railgun_census");
            throw new AssertionError(miss.getMessage() + " | m7_railgun_census tail: "
                    + tail.substring(Math.max(0, tail.length() - 1600)), miss);
        }
    }

    private String clientDaytimeCensus(String sinceReply, int x, int y, int z) {
        for (String record : Events.records(sinceReply)) {
            if (Events.number(record, "x") != x
                    || Events.number(record, "y") != y
                    || Events.number(record, "z") != z) {
                continue;
            }
            double tod = Events.number(record, "tod");
            if (!Double.isNaN(tod) && Math.floorMod((long) tod, 24000L) >= 4500L
                    && Math.floorMod((long) tod, 24000L) <= 9000L) {
                return record;
            }
        }
        return null;
    }

    private String findRecoilCensus(String sinceReply, int x, int y, int z, long minRecoil, double maxDt) {
        for (String record : Events.records(sinceReply)) {
            if (Events.number(record, "x") != x
                    || Events.number(record, "y") != y
                    || Events.number(record, "z") != z) {
                continue;
            }
            double recoil = Events.number(record, "recoil");
            double dt = Events.number(record, "worldTime") - recoil;
            if (!Double.isNaN(recoil) && !Double.isNaN(dt)
                    && recoil >= minRecoil && dt >= 0.0 && dt <= maxDt) {
                return record;
            }
        }
        return null;
    }
}
