package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.AssembledCraft;
import dev.stannismod.stellurgy.test.CraftGravityDevice;
import dev.stannismod.stellurgy.test.PilotSeat;
import dev.stannismod.stellurgy.test.Disposal;
import dev.stannismod.stellurgy.test.EntityState;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.Window;
import dev.stannismod.stellurgy.test.WorldGravityDevice;
import dev.stannismod.stellurgy.test.WorldBodyMoveHistory;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import dev.stannismod.stellurgy.test.contract.Wait;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertTrue;

/**
 * A gravity source acts where it stands, in its own frame, through the one gravity resolution (system doc
 * gravity-field, INV-GRV-04; `C30` ENT-7's gravity half).
 *
 * <p><b>A new group.</b> The field's law is pinned in the fast tier (`GravityFieldLawsTest`); what is left
 * for a boot is the wiring — an area gravity block places its field, the resolution finds it in the frame
 * it stands in, and the gravity application moves a body by it. No existing group holds that cluster: the
 * area block's own group asks whether its multiblock forms, and the deck groups whether a deck holds a
 * body.</p>
 *
 * <p><b>Does not see</b>: the field's own shape law (the fast tier's), a client's prediction of the same
 * motion, and how the block is configured from its GUI — a probe presses the GUI's server handler.</p>
 */
public class GravityFieldSourceTest extends AbstractSharedServerTest {

    /**
     * A supported native body first has half-g down, then a real half-g east source turns its
     * down by 45 degrees. The same stone support must exclude the new shape and allow its east
     * tangent. Twelve moves expose persistent burial and a solver that simply arrests body Y;
     * the two-second link deadline bounds observation, not a physical settling criterion.
     * SYS wiring exception: real source registration, native travel and block collision are the joint.
     * Does not see player controls, a rotating craft or the radial-field path.
     */
    @Pins("INV-GRV-09")
    @Regions(of = "INV-GRV-09", value = {"oblique", "frame change on support", "tangent contact", "upstream support", "contact damping", "support block"})
    @RedWitness(member = "MixinLivingBodyFrame#stellurgy$finishContactDamping",
            at = "WorldBodyFrameTick.finishLivingDamping((EntityLivingBase) (Object) this);", replacedBy = "",
            fails = "WORLD upstream motion remains on the same supporting plane:", on = "2026-12-08")
    @RedWitness(member = "BodyFrameMove#applyGroundContact",
            at = "if (scope != null && scope.contacts != null) body.onGround = scope.contacts.supportNormal().isPresent();",
            replacedBy = "", fails = "WORLD upstream supporting contact remains ground with positive body Y:", on = "2026-12-08")
    @RedWitness(member = "WorldBodyFrameTick#activate", at = "BodyFrameMove.resolveShapeOverlap(body);", replacedBy = "",
            fails = "WORLD frame change must not bury the new body shape in existing support:", on = "2026-12-08")
    @RedWitness(member = "BodyFrameContacts#slide", at = "Vec3d projected = project(tail, normals);",
            replacedBy = "Vec3d projected = Vec3d.ZERO;",
            fails = "WORLD oblique support preserves the requested tangent on every move:", on = "2026-12-08")
    @Test
    public void aWorldBodyTurnsOnExistingSupportAndSlidesAlongItsTangent() throws Exception {
        FixtureSite site = clearedSite(13, 18, "existing stone support under a changing WORLD resultant");
        int cx = site.x, cy = site.y + 2, cz = site.z, floorTop = cy + 4;
        WorldGravityDevice up = null, east = null;
        int body = -1;
        Events events = new Events(c -> read(c).raw(), n -> GameTicks.advance(client(), GameTicks.world(site.dim), n),
                evictionReports());
        try {
            arrange("stellurgytest chunk hold " + site.dim + " " + cx + " " + cy + " " + cz + " 3").requireOk();
            up = WorldGravityDevice.place(commands(), site.dim, cx, cy, cz, "up", 50);
            arrange("stellurgytest arrange gravity-field " + site.dim + " " + cx + " " + cy + " " + cz + " up 50 12").requireOk();
            Reply floor = arrange("stellurgytest fill " + site.dim + " " + (cx + 1) + " " + (floorTop - 1) + " "
                    + (cz - 2) + " " + (cx + 10) + " " + (floorTop - 1) + " " + (cz + 2) + " minecraft:stone").requireOk();
            requireArranged("the declared support must contain fifty stone cells", floor.integer("placed") == 50);
            body = arrange("stellurgytest vs drop-living " + site.dim + " minecraft:armor_stand "
                    + (cx + 3.5) + " " + floorTop + " " + (cz + 0.5)).requireOk().integer("entityId");
            java.util.List<String> supported = WorldBodyMoveHistory.capture(commands(), events, site.dim, body, 6, 40);
            com.google.gson.JsonObject resting = new com.google.gson.JsonParser().parse(supported.get(5)).getAsJsonObject();
            requireArranged("before the field changes the same native body must stand on its floor: " + resting,
                    resting.get("onGround").getAsBoolean() && Math.abs(sampleNumbers(resting, "bounds")[1] - floorTop) < 1e-6);
            east = WorldGravityDevice.place(commands(), site.dim, cx, cy, cz + 5, "east", 50);
            arrange("stellurgytest arrange gravity-field " + site.dim + " " + cx + " " + cy + " " + (cz + 5)
                    + " east 50 12").requireOk();
            java.util.List<String> turning = WorldBodyMoveHistory.capture(commands(), events, site.dim, body, 12, 40);
            double tolerance = 2 * dev.stannismod.stellurgy.util.OrientedBox.CONTACT + 32 * Math.ulp((double) cx);
            com.google.gson.JsonObject first = new com.google.gson.JsonParser().parse(turning.get(0)).getAsJsonObject();
            com.google.gson.JsonObject last = new com.google.gson.JsonParser().parse(turning.get(11)).getAsJsonObject();
            requireArranged("the turning interval must include twelve actual native moves",
                    last.get("ticksExisted").getAsInt() - first.get("ticksExisted").getAsInt() >= 11);
            for (String event : turning) {
                com.google.gson.JsonObject row = new com.google.gson.JsonParser().parse(event).getAsJsonObject();
                double[] box = sampleNumbers(row, "bounds");
                assertTrue("WORLD frame change must not bury the new body shape in existing support: " + row,
                        box[1] >= floorTop - tolerance);
                org.junit.Assert.assertEquals("WORLD oblique contact must remain on its support: " + row,
                        floorTop, box[1], tolerance);
                assertTrue("WORLD supporting contact must actually reach the landed handler: " + row, row.has("landedBlock"));
                org.junit.Assert.assertEquals("WORLD oblique contact must land on the actual supporting block: " + row,
                        "minecraft:stone", row.get("landedBlock").getAsString());
                double[] requested = sampleNumbers(row, "requestedBodyDelta"), start = sampleNumbers(row, "begin"),
                        end = sampleNumbers(row, "position");
                double tangentX = (requested[0] - requested[1]) / Math.sqrt(2);
                org.junit.Assert.assertEquals("WORLD oblique support preserves the requested tangent on every move: " + row,
                        tangentX, end[0] - start[0], tolerance);
            }
            assertTrue("WORLD oblique support must preserve eastward tangent movement: " + last,
                    sampleNumbers(last, "position")[0] - sampleNumbers(first, "begin")[0] > 0.05);
            // Relocation leaves room for the externally supplied westward momentum on this same
            // floor. It changes no frame or owner; the following native moves decide contact.
            arrange("stellurgytest entity set-pos " + site.dim + " " + body + " " + (cx + 8) + " "
                    + sampleNumbers(last, "position")[1] + " " + (cz + 0.5)).requireOk();
            arrange("stellurgytest entity set-motion " + site.dim + " " + body + " -0.6 -0.08 0").requireOk();
            java.util.List<String> upstream = WorldBodyMoveHistory.capture(commands(), events, site.dim, body, 6, 40);
            int positiveBodyY = 0;
            for (String event : upstream) {
                com.google.gson.JsonObject row = new com.google.gson.JsonParser().parse(event).getAsJsonObject();
                if (sampleNumbers(row, "requestedBodyDelta")[1] > 0.01) positiveBodyY++;
            }
            requireArranged("the real westward momentum must exercise positive body-Y requests", positiveBodyY > 0);
            for (String event : upstream) {
                com.google.gson.JsonObject row = new com.google.gson.JsonParser().parse(event).getAsJsonObject();
                org.junit.Assert.assertEquals("WORLD upstream motion remains on the same supporting plane: " + row,
                        floorTop, sampleNumbers(row, "bounds")[1], tolerance);
                boolean walked = false;
                for (com.google.gson.JsonElement callback : row.getAsJsonArray("callbacks")) {
                    if ("walk".equals(callback.getAsJsonObject().get("kind").getAsString())) walked = true;
                }
                assertTrue("WORLD upstream supporting contact remains ground with positive body Y: " + row,
                        row.get("onGround").getAsBoolean() && walked);
                double[] requested = sampleNumbers(row, "requestedBodyDelta");
                org.junit.Assert.assertEquals("WORLD upstream contact preserves its full requested tangent: " + row,
                        (requested[0] - requested[1]) / Math.sqrt(2),
                        sampleNumbers(row, "position")[0] - sampleNumbers(row, "begin")[0], tolerance);
            }
        } finally {
            try {
                if (body != -1) arrange("stellurgytest entity remove " + site.dim + " " + body).requireOk();
            } finally {
                try { if (east != null) east.remove(commands()); }
                finally {
                    try { if (up != null) up.remove(commands()); }
                    finally { arrange("stellurgytest chunk release").requireOk(); }
                }
            }
        }
    }

    /**
     * One g east plus one g up cancels Earth's down and makes a vertical WORLD wall the floor.
     * The body crosses an actual chunk boundary while landing. Thirty-two native moves cover
     * the 9.5-block approach at 0.08 blocks/tick squared and six resting updates; the callback
     * records expose transient wrong coordinates even when a move's final return repairs them.
     */
    @Pins({"INV-GRV-09", "INV-GRV-10"})
    @Regions(of = "INV-GRV-09", value = {"quarter turn", "block callback", "chunk registration"})
    @Regions(of = "INV-GRV-10", value = {"world baseline", "field resultant", "zero resultant", "native phase", "body axes"})
    @RedWitness(member = "BodyFrameMove#solveNativeMove", at = "Vec3d desired = scope.nativeDisplacement;",
            replacedBy = "Vec3d desired = new Vec3d(query.minX - box.minX + query.maxX - box.maxX, query.minY - box.minY + query.maxY - box.maxY, query.minZ - box.minZ + query.maxZ - box.maxZ);",
            fails = "WORLD body must rest against the wall:", on = "2026-12-08")
    @RedWitness(member = "BodyFrameMove#restorePosition", at = "WorldBodyFrameTick.restoreHostBounds(body);",
            replacedBy = "body.setEntityBoundingBox(new AxisAlignedBB(body.posX - body.width / 2.0, body.posY, body.posZ - body.width / 2.0, body.posX + body.width / 2.0, body.posY + body.height, body.posZ + body.width / 2.0));",
            fails = "WORLD body-oriented host bounds at callback", on = "2026-12-08")
    @RedWitness(member = "MixinEntityBodyFrameMove#stellurgy$restoreHostBeforeChunkRegistration",
            at = "body.world.updateEntityWithOptionalForce(body, false);", replacedBy = "",
            fails = "WORLD chunk registration must precede the callback", on = "2026-12-08")
    @RedWitness(member = "WorldBodyFrameTick#livingGravityMagnitude", at = "return -nativePullBlocksPerTickSquared * gravity.y;",
            replacedBy = "return nativePullBlocksPerTickSquared;", fails = "WORLD zero resultant has no gravity drift", on = "2026-12-08")
    @RedWitness(member = "GravityHandler#apply", at = "if (entity instanceof EntityLivingBase) return;", replacedBy = "",
            fails = "WORLD zero resultant has no gravity drift", on = "2026-12-08")
    @RedWitness(member = "BodyFrame#alignedToResultantG", at = "if (scale == 0.0) return this;",
            replacedBy = "if (scale == 0.0) return new BodyFrame(bodyAnchorBlocks, hostAnchorBlocks, Quat.IDENTITY);",
            fails = "WORLD zero resultant retains the previous body frame", on = "2026-12-08")
    @Test
    public void aWorldFieldBodyLandsOnAWallWithHostCoordinatesAtEveryCallback() throws Exception {
        FixtureSite site = clearedSite(13, 18, "a WORLD wall across a chunk boundary and two uniform fields");
        int boundary = ((site.x >> 4) + 1) << 4;
        int cx = boundary - 12, cy = site.y + 2, cz = site.z;
        int wallX = boundary;
        Events events = new Events(c -> read(c).raw(), n -> GameTicks.advance(client(), GameTicks.world(site.dim), n),
                evictionReports());
        WorldGravityDevice east = null, up = null;
        int body = -1;
        try {
            arrange("stellurgytest chunk hold " + site.dim + " " + cx + " " + cy + " " + cz + " 3").requireOk();
            east = WorldGravityDevice.place(commands(), site.dim, cx, cy, cz, "east", 100);
            up = WorldGravityDevice.place(commands(), site.dim, cx, cy, cz + 5, "up", 100);
            Reply wall = arrange("stellurgytest fill " + site.dim + " " + wallX + " " + (cy + 1) + " "
                    + (cz - 2) + " " + wallX + " " + (cy + 8) + " " + (cz + 2) + " minecraft:stone").requireOk();
            requireArranged("the wall must contain all forty declared cells", wall.integer("placed") == 40);
            Reply spawn = arrange("stellurgytest vs drop-living " + site.dim + " minecraft:armor_stand "
                    + (cx + 2.5) + " " + (cy + 4) + " " + (cz + 0.5)).requireOk();
            body = spawn.integer("entityId");
            requireArranged("the world's lookup must find the falling body", spawn.bool("found"));
            java.util.List<String> moves = WorldBodyMoveHistory.capture(commands(), events, site.dim, body, 32, 80);
            com.google.gson.JsonObject first = new com.google.gson.JsonParser().parse(moves.get(0)).getAsJsonObject();
            com.google.gson.JsonObject last = new com.google.gson.JsonParser().parse(moves.get(31)).getAsJsonObject();
            requireArranged("the world body must actually tick throughout the interval",
                    last.get("ticksExisted").getAsInt() - first.get("ticksExisted").getAsInt() >= 31);
            requireArranged("the body must start before the boundary, away from its wall",
                    sampleNumbers(first, "begin")[0] < boundary - 1);
            boolean crossed = false;
            int landed = 0, registrations = 0;
            double tolerance = dev.stannismod.stellurgy.util.OrientedBox.CONTACT * 2
                    + 32 * Math.ulp(Math.max(Math.abs(cx), Math.abs(cz)));
            for (int i = 0; i < moves.size(); i++) {
                com.google.gson.JsonObject row = new com.google.gson.JsonParser().parse(moves.get(i)).getAsJsonObject();
                double[] origin = sampleNumbers(row, "begin"), delta = sampleNumbers(row, "bodyDelta");
                double[] position = sampleNumbers(row, "position");
                double[] expected = {origin[0] - delta[1], origin[1] + delta[0], origin[2] + delta[2]};
                for (int axis = 0; axis < 3; axis++) org.junit.Assert.assertEquals("WORLD frame resolves the body step on host axes: "
                        + row, expected[axis], position[axis], tolerance);
                assertTrue("WORLD wall must block the body's down: " + row, position[0] <= wallX + tolerance);
                if (i >= moves.size() - 6) {
                    org.junit.Assert.assertEquals("WORLD body must rest against the wall: " + row, wallX, position[0], tolerance);
                    assertTrue("WORLD wall is the body's ground: " + row, row.get("onGround").getAsBoolean());
                }
                for (com.google.gson.JsonElement entry : row.getAsJsonArray("callbacks")) {
                    com.google.gson.JsonObject callback = entry.getAsJsonObject();
                    double[] point = sampleNumbers(callback, "position"), box = sampleNumbers(callback, "bounds");
                    String context = "WORLD body-oriented host bounds at callback: " + callback;
                    for (int axis = 0; axis < 3; axis++) org.junit.Assert.assertEquals("WORLD callback sees the resolved host point: "
                            + callback, position[axis], point[axis], tolerance);
                    double width = row.get("widthBlocks").getAsDouble(), height = row.get("heightBlocks").getAsDouble();
                    double[] expectedBox = {point[0] - height, point[1] - width / 2, point[2] - width / 2,
                            point[0], point[1] + width / 2, point[2] + width / 2};
                    for (int axis = 0; axis < 6; axis++) org.junit.Assert.assertEquals(context, expectedBox[axis], box[axis], tolerance);
                    org.junit.Assert.assertEquals("WORLD chunk registration must precede the callback: " + callback,
                            (int) Math.floor(point[0] / 16), callback.get("chunkX").getAsInt());
                    org.junit.Assert.assertEquals("WORLD vertical chunk registration uses host height: " + callback,
                            (int) Math.floor(point[1] / 16), callback.get("chunkY").getAsInt());
                    if ("chunk".equals(callback.get("kind").getAsString())) registrations++;
                    if ("landed".equals(callback.get("kind").getAsString())) landed++;
                    if (row.get("beginChunkX").getAsInt() != (int) Math.floor(point[0] / 16)) crossed = true;
                }
            }
            assertTrue("WORLD body must cross the measured chunk boundary during a move", crossed);
            assertTrue("WORLD body must publish Forge registration during its moves", registrations >= 32);
            assertTrue("WORLD wall must invoke actual landed callbacks", landed >= 6);
            east.remove(commands());
            east = null;
            arrange("stellurgytest entity set-pos " + site.dim + " " + body + " " + (cx + 2.5) + " "
                    + (cy + 4) + " " + (cz + 0.5)).requireOk();
            arrange("stellurgytest entity set-motion " + site.dim + " " + body + " 0 0 0").requireOk();
            java.util.List<String> floating = WorldBodyMoveHistory.capture(commands(), events, site.dim, body, 12, 40);
            com.google.gson.JsonObject floatStart = new com.google.gson.JsonParser().parse(floating.get(0)).getAsJsonObject();
            double[] rest = sampleNumbers(floatStart, "begin");
            requireArranged("the zero-resultant body must be clear of its old wall", rest[0] < wallX - 5);
            com.google.gson.JsonObject floatEnd = new com.google.gson.JsonParser().parse(floating.get(11)).getAsJsonObject();
            requireArranged("the zero-resultant interval must contain native body updates",
                    floatEnd.get("ticksExisted").getAsInt() - floatStart.get("ticksExisted").getAsInt() >= 11);
            for (String event : floating) {
                com.google.gson.JsonObject row = new com.google.gson.JsonParser().parse(event).getAsJsonObject();
                double[] point = sampleNumbers(row, "position"), box = sampleNumbers(row, "bounds");
                for (int axis = 0; axis < 3; axis++) org.junit.Assert.assertEquals("WORLD zero resultant has no gravity drift: "
                        + row, rest[axis], point[axis], tolerance);
                org.junit.Assert.assertEquals("WORLD zero resultant retains the previous body frame: " + row,
                        row.get("heightBlocks").getAsDouble(), box[3] - box[0], tolerance);
            }
        } finally {
            try {
                if (body != -1) arrange("stellurgytest entity remove " + site.dim + " " + body).requireOk();
            } finally {
                try {
                    if (east != null) east.remove(commands());
                } finally {
                    try { if (up != null) up.remove(commands()); }
                    finally { arrange("stellurgytest chunk release").requireOk(); }
                }
            }
        }
    }

    /**
     * The shared field read is observed during a real cow update, with real WORLD/CRAFT emitters.
     * No AI holds the sampling points fixed; this pins source resolution, not locomotion. Six
     * updates give a history rather than one lucky read; the event deadline is 40 ticks, two
     * seconds of native updates. Expected forces use the declared device settings and the raw
     * substrate pose, independently of BodyFrame's mapping and GravitySource's evaluation.
     */
    @Pins("INV-GRV-08")
    @Regions(of = "INV-GRV-08", value = {"mixed source hosts", "feet and force point differ",
            "unavailable source pose", "unavailable source identity", "recovery", "WORLD fallback reuse"})
    @RedWitness(verdict = "world coverage", member = "GravityResolution#readFields",
            at = "source.coverage(localFeet)", replacedBy = "source.coverage(localForcePoint)",
            fails = "INV-GRV-08 feet and force point differ/recovery:", on = "2026-12-08")
    @RedWitness(verdict = "craft force", member = "GravityResolution#readFields",
            at = "frame.get().bodyDirectionInHost(inCraft)", replacedBy = "inCraft",
            fails = "INV-GRV-08 mixed source hosts:", on = "2026-12-08")
    @RedWitness(verdict = "force point", member = "WorldBodyFrameTick#forcePointWorldBlocks",
            at = "new Vec3d(0, body.height / 2.0, 0)", replacedBy = "Vec3d.ZERO",
            fails = "INV-GRV-08 mixed source hosts:", on = "2026-12-08")
    @RedWitness(member = "GravityResolution#fieldOnBody", at = "if (prepared != null) return knownContribution(world, prepared);",
            replacedBy = "", fails = "INV-GRV-08 one field read per native update", on = "2026-12-08")
    @RedWitness(verdict = "completeness", member = "GravityResolution#readFields",
            at = "unavailable.put(emitter.toImmutable(), java.util.Optional.of(host));", replacedBy = "",
            fails = "INV-GRV-08 unavailable source pose:", on = "2026-12-08")
    @RedWitness(verdict = "unknown source identity", member = "GravityResolution#readFields",
            at = "unavailable.put(emitter.toImmutable(), java.util.Optional.empty());", replacedBy = "",
            fails = "INV-GRV-08 unavailable source identity:", on = "2026-12-08")
    @RedWitness(verdict = "source identity", member = "GravityResolution#readFields",
            at = "contributions.put(host, before == null ? contribution : before.add(contribution));",
            replacedBy = "contributions.put(GravityHost.world(), before == null ? contribution : before.add(contribution));",
            fails = "INV-GRV-08 mixed source hosts:", on = "2026-12-08")
    @RedWitness(verdict = "resultant", member = "GravityResolution#readFields",
            at = "x += contribution.x;", replacedBy = "x += 0;",
            fails = "INV-GRV-08 mixed source hosts:", on = "2026-12-08")
    @RedWitness(verdict = "shared pose", member = "GravityResolution#readFields",
            at = "frames.computeIfAbsent(craft, id -> VSIntegration.shipBodyFrameFor(world, id))",
            replacedBy = "VSIntegration.shipBodyFrameFor(world, craft)",
            fails = "INV-GRV-08 mixed source hosts:", on = "2026-12-08")
    @Wait(shape = Wait.Shape.WINDOW, at = "Window.over(() -> read(",
            why = "the attitude is a physical value; compare the actual poses before and after a 60-tick torque interval")
    @Test
    public void oneBodyReadKeepsSourceHostsCoverageAndForceTogether() throws Exception {
        FixtureSite site = site();
        Events events = new Events(c -> read(c).raw(), n -> GameTicks.advance(client(), GameTicks.world(site.dim), n),
                evictionReports());
        Reply fixture = AssembledCraft.lay(site, c -> arrange(c).raw(), "with-pilot-deck", 10, 40,
                "a turned craft field overlapping a world field");
        AssembledCraft craft = AssembledCraft.assemble(site, c -> act(c).raw(), events, fixture,
                "the craft supplying the overlapping sources");
        int body = -1;
        int wx = 0, wy = 0, wz = 0;
        boolean worldDevice = false;
        try {
            // Vanilla requires every chunk within 32 blocks before updating a non-player body.
            arrange("stellurgytest chunk hold " + site.dim + " " + site.x + " " + site.y + " " + site.z + " 3")
                    .requireOk();
            arrange("stellurgytest vs teleport-ship-by-id " + site.dim + " " + craft.physicsId + " "
                    + site.x + " " + (site.y + 24) + " " + site.z).requireOk();
            PilotSeat seat = PilotSeat.of(read("stellurgytest vs find-seat " + site.dim + " id "
                    + craft.physicsId).raw()).requireFound("the assembled source craft");
            // Two devices four blocks apart require two source mappings but one shared craft pose.
            CraftGravityDevice[] devices = new CraftGravityDevice[2];
            Reply[] craftSettings = new Reply[2];
            double doseG = (double) (float) 0.01;
            for (int i = 0; i < devices.length; i++) {
                devices[i] = CraftGravityDevice.besideTheDeck(c -> read(c).raw(), c -> arrange(c).raw(),
                        c -> act(c).raw(), events, 40, site.dim, seat.seatX, seat.seatY, seat.seatZ + 4 * i, 1);
                String craftCell = site.dim + " " + devices[i].x + " " + devices[i].y + " " + devices[i].z;
                act("stellurgytest tile force-tick " + craftCell + " 20").requireOk();
                craftSettings[i] = read("stellurgytest tile gravity-field " + craftCell);
                requireArranged("the craft source must reach the declared hundredth-g setting: " + craftSettings[i],
                        Math.abs(craftSettings[i].number("currGravity") - doseG) < 1e-9);
            }
            requireArranged("the craft must accept the declared roll target", arrange("stellurgytest vs point-by-id "
                    + site.dim + " " + craft.physicsId + " " + Math.cos(Math.PI / 12) + " "
                    + Math.sin(Math.PI / 12) + " 0 0").bool("commanded"));
            Window<Reply> turning = Window.over(() -> read("stellurgytest vs ship-info " + site.dim
                            + " id " + craft.physicsId), client(), GameTicks.world(site.dim),
                    n -> GameTicks.advance(client(), GameTicks.world(site.dim), n), 60);
            requireArranged("the torque interval must advance the physical pose: " + turning,
                    turning.tickSpan() >= 60 && Math.abs(turning.change(r -> r.number("qx"))) > 0.1);
            seat = PilotSeat.of(read("stellurgytest vs find-seat " + site.dim + " id "
                    + craft.physicsId).raw()).requireFound("the turned source craft");
            wx = (int) Math.floor(seat.shipWorldX) + 10;
            wy = (int) Math.floor(seat.shipWorldY);
            wz = (int) Math.floor(seat.shipWorldZ);
            WorldGravityDevice worldEmitter = WorldGravityDevice.place(commands(), site.dim, wx, wy, wz, "east", 1);
            worldDevice = true;
            Reply worldSetting = worldEmitter.setting;
            requireArranged("the world source must reach the declared hundredth-g setting: " + worldSetting,
                    Math.abs(worldSetting.number("currGravity") - doseG) < 1e-9);
            double x = wx + 2.5, z = wz + 0.5;
            arrange("stellurgytest place " + site.dim + " " + (wx + 2) + " " + (wy + 2) + " "
                    + wz + " minecraft:stone").requireOk();
            Reply spawned = arrange("stellurgytest vs drop-living " + site.dim + " minecraft:cow "
                    + x + " " + (wy + 3) + " " + z + " no-ai").requireOk();
            body = spawned.integer("entityId");
            requireArranged("the native world must resolve the sampling body", spawned.bool("found"));
            int reach = worldSetting.integer("reachBlocks");
            int blend = worldSetting.integer("blend");
            verifySharedSamples(events, craft, body, false, false, false, devices, craftSettings, wx, wy, wz, reach, blend, doseG);

            // A bottom slab puts the feet half a block below the field's lower face while the
            // cow's force point is above it; world support also excludes deck admission.
            arrange("stellurgytest place " + site.dim + " " + (wx + 2) + " " + (wy - reach - 1)
                    + " " + wz + " minecraft:stone_slab").requireOk();
            arrange("stellurgytest entity set-pos " + site.dim + " " + body + " " + x + " "
                    + (wy - reach - 0.5) + " " + z).requireOk();
            verifySharedSamples(events, craft, body, false, false, true, devices, craftSettings, wx, wy, wz, reach, blend, doseG);
            verifySharedSamples(events, craft, body, true, false, true, devices, craftSettings, wx, wy, wz, reach, blend, doseG);
            verifySharedSamples(events, craft, body, false, true, true, devices, craftSettings, wx, wy, wz, reach, blend, doseG);
            verifySharedSamples(events, craft, body, false, false, true, devices, craftSettings, wx, wy, wz, reach, blend, doseG);
        } finally {
            try {
                try {
                    if (body != -1) arrange("stellurgytest entity remove " + site.dim + " " + body).requireOk();
                } finally {
                    if (worldDevice) arrange("stellurgytest place " + site.dim + " " + wx + " " + wy + " " + wz
                            + " minecraft:air").requireOk();
                }
            } finally {
                try {
                    Disposal.ship(c -> arrange(c).raw(), events, site.dim, craft.physicsId);
                } finally {
                    arrange("stellurgytest chunk release").requireOk();
                }
            }
        }
    }

    private void verifySharedSamples(Events events, AssembledCraft craft, int body, boolean hidePose,
            boolean hideIdentity, boolean edge, CraftGravityDevice[] devices, Reply[] craftSettings, int wx, int wy, int wz,
            int reach, int blend, double doseG) throws Exception {
        java.util.UUID uuid = java.util.UUID.fromString(craft.physicsId);
        long high = uuid.getMostSignificantBits(), low = uuid.getLeastSignificantBits();
        long mark = events.markInstrumented();
        String factory = hideIdentity ? "openWithUnavailableCraftIdentityServer " : "openServer ";
        int handle = read("stellurgytest invoke-static dev.stannismod.stellurgy.test.trace.GravitySampleWindow " + factory
                + craft.dim + " " + body + " 6 " + (hideIdentity ? "" : (hidePose ? 1 : 0) + " ") + (int) (high >> 32) + " "
                + (int) high + " " + (int) (low >> 32) + " " + (int) low).integer("returned");
        try {
            String record = events.awaitRecordWithFields(mark, "gravity_sample_window",
                    "the actual body update must finish its field-read history", 40,
                    "e", String.valueOf(body), "ship", craft.physicsId);
            com.google.gson.JsonArray rows = new com.google.gson.JsonParser().parse(record).getAsJsonObject()
                    .getAsJsonArray("samples");
            requireArranged("the recorder must observe six native body updates", rows.size() == 6);
            int firstTick = rows.get(0).getAsJsonObject().get("ticksExisted").getAsInt();
            int lastTick = rows.get(5).getAsJsonObject().get("ticksExisted").getAsInt();
            requireArranged("native body updates must advance throughout the history", lastTick > firstTick);
            int previousTick = firstTick - 1;
            for (com.google.gson.JsonElement element : rows) {
                com.google.gson.JsonObject row = element.getAsJsonObject();
                int tick = row.get("ticksExisted").getAsInt();
                assertTrue("INV-GRV-08 one field read per native update: " + row, tick > previousTick);
                previousTick = tick;
                String context = "INV-GRV-08 " + (hideIdentity ? "unavailable source identity" : hidePose ? "unavailable source pose" : edge
                        ? "feet and force point differ/recovery" : "mixed source hosts") + ": " + row;
                requireArranged("the subject must retain WORLD support: " + row, !row.get("inDeckFrame").getAsBoolean());
                requireArranged("the raw craft must remain present: " + row, row.get("actualCraftPresent").getAsBoolean());
                double[] q = sampleNumbers(row, "rotation"), feet = sampleNumbers(row, "feet");
                double[] point = sampleNumbers(row, "forcePoint");
                requireArranged("the real craft must have an oblique pose: " + row, Math.abs(q[1]) > 0.1
                        && Math.abs(q[1]) < 0.5);
                double[] actualFeet = sampleNumbers(row, "bodyFeet");
                double[] up = row.get("bodyFrameRotation").isJsonNull() ? new double[]{0, 1, 0}
                        : sampleRotate(sampleNumbers(row, "bodyFrameRotation"), new double[]{0, 1, 0});
                for (int axis = 0; axis < 3; axis++) {
                    org.junit.Assert.assertEquals(context + " feet", actualFeet[axis], feet[axis], 1e-9);
                    org.junit.Assert.assertEquals(context + " force point", feet[axis]
                            + up[axis] * row.get("heightBlocks").getAsDouble() / 2, point[axis], 1e-9);
                }
                double worldWeight = sampleCoverage(point, new double[]{wx, wy, wz}, reach, blend);
                requireArranged("the force point must lie inside the world field: " + row, worldWeight > 0);
                requireArranged("the edge phase must straddle the field surface: " + row,
                        !edge || (feet[1] < wy - reach && point[1] > wy - reach));
                org.junit.Assert.assertEquals(context + " world coverage", edge ? 0 : 1,
                        row.get("worldCoverage").getAsInt());
                org.junit.Assert.assertEquals(context + " completeness", !(hidePose || hideIdentity), row.get("complete").getAsBoolean());
                org.junit.Assert.assertEquals(context + " missing identity", hidePose ? devices.length : 0,
                        row.get("unavailableCraft").getAsInt());
                org.junit.Assert.assertEquals(context + " unavailable sources", hidePose || hideIdentity ? devices.length : 0,
                        row.get("unavailable").getAsInt());
                requireArranged("the missing-pose input must reach the real pose read: " + row,
                        row.get("masked").getAsInt() == (hidePose ? 1 : 0));
                requireArranged("the missing-identity input must reach both real ownership reads: " + row,
                        row.get("maskedIdentities").getAsInt() == (hideIdentity ? devices.length : 0));
                org.junit.Assert.assertEquals(context + " shared pose", hideIdentity ? 0 : 1, row.get("poseReads").getAsInt());
                org.junit.Assert.assertEquals(context + " unknown identities", hideIdentity ? devices.length : 0,
                        row.get("unavailableIdentity").getAsInt());
                double[] expectedCraft = new double[3];
                double forceErrorG = 1e-12;
                if (!(hidePose || hideIdentity)) {
                    double[] local = point.clone(), position = sampleNumbers(row, "position"), center = sampleNumbers(row, "center");
                    double largestCoordinate = 0;
                    for (int axis = 0; axis < 3; axis++) largestCoordinate = Math.max(largestCoordinate,
                            Math.max(Math.abs(center[axis]), Math.max(Math.abs(position[axis]), Math.abs(point[axis]))));
                    // INV-GRV-06 allows 32 coordinate ulps; INV-GRV-01 bounds coverage's slope
                    // by 2/blend. Propagate that error for every declared craft source.
                    for (Reply setting : craftSettings) forceErrorG += doseG
                            * (32 * Math.ulp(largestCoordinate) * 2 / setting.integer("blend") + 1e-12);
                    for (int axis = 0; axis < 3; axis++) local[axis] -= position[axis];
                    local = sampleRotate(new double[]{q[0], -q[1], -q[2], -q[3]}, local);
                    for (int axis = 0; axis < 3; axis++) local[axis] += center[axis];
                    double[] localFeet = new double[]{feet[0] - position[0], feet[1] - position[1], feet[2] - position[2]};
                    localFeet = sampleRotate(new double[]{q[0], -q[1], -q[2], -q[3]}, localFeet);
                    for (int axis = 0; axis < 3; axis++) localFeet[axis] += center[axis];
                    double weight = 0;
                    int expectedCoverage = 0;
                    for (int i = 0; i < devices.length; i++) {
                        double contribution = sampleCoverage(local, new double[]{devices[i].x, devices[i].y, devices[i].z},
                                craftSettings[i].integer("reachBlocks"), craftSettings[i].integer("blend"));
                        requireArranged("the body must receive each actual craft field: " + row, contribution > 0);
                        weight += contribution;
                        if (sampleCoverage(localFeet, new double[]{devices[i].x, devices[i].y, devices[i].z},
                                craftSettings[i].integer("reachBlocks"), craftSettings[i].integer("blend")) > 0) expectedCoverage++;
                    }
                    org.junit.Assert.assertEquals(context + " craft coverage", expectedCoverage, row.get("craftCoverage").getAsInt());
                    expectedCraft = sampleRotate(q, new double[]{0, -doseG * weight, 0});
                    assertTrue(context + " source identity", row.get("craftForce").isJsonArray());
                    double[] gotCraft = sampleNumbers(row, "craftForce");
                    for (int axis = 0; axis < 3; axis++) org.junit.Assert.assertEquals(context + " craft force",
                            expectedCraft[axis], gotCraft[axis], forceErrorG);
                } else {
                    assertTrue(context + " unresolved craft must not become a known zero",
                            row.get("craftForce").isJsonNull());
                    org.junit.Assert.assertEquals(context + " unresolved coverage", 0, row.get("craftCoverage").getAsInt());
                }
                double[] worldForce = sampleNumbers(row, "worldForce"), sum = sampleNumbers(row, "sum");
                for (int axis = 0; axis < 3; axis++) {
                    double expectedWorld = axis == 0 ? doseG * worldWeight : 0;
                    org.junit.Assert.assertEquals(context + " world force", expectedWorld, worldForce[axis], 1e-12);
                    org.junit.Assert.assertEquals(context + " resultant", expectedWorld + expectedCraft[axis], sum[axis], forceErrorG);
                }
            }
        } finally {
            read("stellurgytest invoke-static dev.stannismod.stellurgy.test.trace.GravitySampleWindow closeServer " + handle)
                    .requireOk();
        }
    }

    /** Instrument: a numeric array from one actual event, with no fixture or oracle policy. */
    private double[] sampleNumbers(com.google.gson.JsonObject row, String key) {
        com.google.gson.JsonArray array = row.getAsJsonArray(key);
        double[] values = new double[array.size()];
        for (int i = 0; i < values.length; i++) values[i] = array.get(i).getAsDouble();
        return values;
    }

    private double sampleCoverage(double[] point, double[] emitter, double reach, double blend) {
        double distance = Double.POSITIVE_INFINITY;
        for (int axis = 0; axis < 3; axis++) distance = Math.min(distance,
                Math.min(point[axis] - (emitter[axis] - reach), emitter[axis] + 1 + reach - point[axis]));
        double t = Math.max(0, Math.min(1, distance / blend));
        return t * t * (3 - 2 * t);
    }

    private double[] sampleRotate(double[] q, double[] v) {
        double w = q[0], x = q[1], y = q[2], z = q[3];
        return new double[]{(1 - 2 * (y * y + z * z)) * v[0] + 2 * (x * y - w * z) * v[1] + 2 * (x * z + w * y) * v[2],
                2 * (x * y + w * z) * v[0] + (1 - 2 * (x * x + z * z)) * v[1] + 2 * (y * z - w * x) * v[2],
                2 * (x * z - w * y) * v[0] + 2 * (y * z + w * x) * v[1] + (1 - 2 * (x * x + y * y)) * v[2]};
    }

    /**
     * A constant: the field's target, in hundredths of a g — the experiment's dose. Half a g pushes a
     * body far enough in a short window to read, and keeps one application (0.04 blocks/tick² for a living
     * body) clear of both none and two.
     */
    private static final int FIELD_HUNDREDTHS = 50;

    /**
     * A constant: the field's magnitude the target names, in g. Its ramp to that target is the block's
     * own; the arrangement reads that it got there.
     */
    private static final double FIELD_G = FIELD_HUNDREDTHS / 100.0;

    /**
     * A constant: how many updates the block is given to ramp from rest to its target — the experiment's
     * dose, derived from the block's ramp of 0.001 g per update (`TileAreaGravityController#update`) as
     * the target over that step, with a fifth more so a ramp that lands a step late still arrives. The
     * arrangement then reads where the ramp stands rather than trusting this.
     */
    private static final int RAMP_UPDATES = (int) Math.ceil(FIELD_G / 0.001 * 1.2);

    /**
     * A constant: what one g does to a living body in one tick — vanilla's own pull, 0.08 blocks per
     * tick, outside our code. The contract scales a field by the body's class pull per g.
     */
    private static final double LIVING_PULL_PER_TICK = 0.08;

    /**
     * A constant: vanilla's damping of a living body's horizontal velocity per tick on a stone floor
     * (`EntityLivingBase#travel`: the floor's slipperiness, 0.6 for stone as for any block that does not
     * change it, times 0.91, both FLOATS multiplied as floats). Part of the law the window's two readings
     * are inverted through to recover the acceleration the field gave. A floor and not the air: a body
     * standing stays in the field's box for as long as a window takes, where a falling one leaves it.
     */
    private static final double FLOOR_DAMPING = 0.6F * 0.91F;

    /**
     * A constant: the band, as fractions of one field's worth, inside which the recovered acceleration
     * reads as ONE application. Its edges are set by what it must tell apart — no field (0) and the field
     * applied twice (2) — with the middle wide enough for production's own living pull per g (0.0755,
     * 5.6 % under vanilla's) and the float rounding of the motion it is read through.
     */
    private static final double ONE_FIELD_LOW = 0.75;
    private static final double ONE_FIELD_HIGH = 1.25;

    /**
     * A constant: the ticks between the two reads of the window — the experiment's dose. The law below
     * holds over any span the clock reports; this only has to be long enough for the position to change by
     * many times its rounding, which one tick already gives.
     */
    private static final int WINDOW_TICKS = 12;

    /**
     * A constant: where the body in the field stands, in blocks east of the block. Its floor runs from here
     * to {@link #INSIDE_FLOOR_END}; at the terminal speed one field gives on stone, 1.2 × 0.0378 blocks per
     * tick, a body crosses that in about 150 ticks, several windows' worth.
     */
    private static final int INSIDE_OFFSET = 4;
    private static final int INSIDE_FLOOR_END = 12;

    /**
     * A constant: where the control body stands, in blocks east of the block — outside the field's box
     * (whose half-side the block reports, 15 at the default slider) by more than a blend width.
     */
    private static final int OUTSIDE_OFFSET = 22;

    /** A constant: how far above the block the two floors are laid, clear of its multiblock. */
    private static final int FLOOR_RISE = 4;

    @Pins("INV-GRV-04")
    @Regions(of = "INV-GRV-04", value = {"world source, world body"})
    @RedWitness(verdict = "inside", member = "WorldBodyFrameTick#update",
            at = "GravityResolution.knownContribution(body.world, fields)", replacedBy = "Vec3d.ZERO",
            fails = "INV-GRV-04 inside", on = "2026-12-08")
    @RedWitness(verdict = "inside", member = "WorldBodyFrameTick#readLivingTangentDamping",
            at = "state.tangentDamping = nativeTangentMultiplier;", replacedBy = "state.tangentDamping = 0;",
            fails = "INV-GRV-04 inside", on = "2026-12-08")
    @RedWitness(verdict = "inside", member = "GravityHandler#apply", at = "entity.motionX += pull * field.x;",
            replacedBy = "entity.motionX += 2 * pull * field.x;", fails = "INV-GRV-04 inside", on = "2026-10-19")
    @RedWitness(verdict = "outside", member = "TileAreaGravityController#field", at = ".grow(getRadius())",
            replacedBy = ".grow(4 * getRadius())", fails = "INV-GRV-04 outside", on = "2026-10-19")
    @Wait(shape = Wait.Shape.WINDOW, at = "Window.over(",
            why = "the subject is a velocity the field changes every tick; nothing is published when it does,"
                    + " so the two reads and the ticks between them ARE the measurement")
    @Test
    public void aWorldFieldPushesAFreeBodyAlongItsDirectionOnlyInsideIt() throws Exception {
        FixtureSite site = clearedSite(20, 14, "an area gravity block in the world, a body in its field and"
                + " one beyond it");
        int dim = site.dim;
        int cx = site.x, cy = site.y + 2, cz = site.z;
        arrange("stellurgytest chunk hold " + dim + " " + (cx + 12) + " " + cy + " " + cz + " 4").requireOk();
        try {
            arrange("stellurgytest fixture multiblock gravity-controller " + dim + " " + cx + " " + cy + " " + cz)
                    .requireOk();
            requireArranged("the block's multiblock must form",
                    act("stellurgytest machine try-complete " + dim + " " + cx + " " + cy + " " + cz).bool("isComplete"));
            arrange("stellurgytest energy inject " + dim + " " + cx + " " + (cy - 1) + " " + cz + " 100000").requireOk();
            arrange("stellurgytest machine set-enabled " + dim + " " + cx + " " + cy + " " + cz + " true").requireOk();
            arrange("stellurgytest arrange gravity-field " + dim + " " + cx + " " + cy + " " + cz + " east "
                    + FIELD_HUNDREDTHS).requireOk();
            act("stellurgytest tile force-tick " + dim + " " + cx + " " + cy + " " + cz + " " + RAMP_UPDATES).requireOk();
            Reply block = read("stellurgytest tile gravity-field " + dim + " " + cx + " " + cy + " " + cz);
            requireArranged("the block must have ramped to its target and pull east alone: " + block,
                    block.number("currGravity") == FIELD_G
                            && java.util.Arrays.equals(new int[]{0, 0, 0, 0, 0, 1}, block.intArray("sides")));
            double reach = block.number("reachBlocks");
            requireArranged("the body in the field must stay a blend width inside its box, and the control body"
                            + " stand beyond it by more than one: reach " + reach,
                    INSIDE_FLOOR_END + 1 < reach + 1 - 2 && OUTSIDE_OFFSET > reach + 1 + 2);

            int floorY = cy + FLOOR_RISE;
            arrange("stellurgytest fill " + dim + " " + (cx + INSIDE_OFFSET - 1) + " " + floorY + " " + (cz - 1) + " "
                    + (cx + INSIDE_FLOOR_END) + " " + floorY + " " + (cz + 1) + " minecraft:stone").requireOk();
            arrange("stellurgytest fill " + dim + " " + (cx + OUTSIDE_OFFSET - 1) + " " + floorY + " " + (cz - 1) + " "
                    + (cx + OUTSIDE_OFFSET + 2) + " " + floorY + " " + (cz + 1) + " minecraft:stone").requireOk();
            int inside = arrange("stellurgytest entity spawn " + dim + " " + (cx + INSIDE_OFFSET + 0.5) + " "
                    + (floorY + 1) + " " + (cz + 0.5) + " minecraft:armor_stand").integer("entityId");
            int outside = arrange("stellurgytest entity spawn " + dim + " " + (cx + OUTSIDE_OFFSET + 0.5) + " "
                    + (floorY + 1) + " " + (cz + 0.5) + " minecraft:armor_stand").integer("entityId");

            // Traverse the initial zero move, first gravity impulse, contact and one further
            // native move before using the constant-floor-friction recurrence. This is not settling.
            Events supportEvents = new Events(c -> read(c).raw(), n -> GameTicks.advanceWorld(client(), dim, n), evictionReports());
            java.util.List<String> support = WorldBodyMoveHistory.capture(commands(), supportEvents, dim, inside, 4, 40);
            com.google.gson.JsonObject supported = new com.google.gson.JsonParser().parse(support.get(3)).getAsJsonObject();
            requireArranged("the WORLD body must be on the declared stone before measuring its floor recurrence: " + supported,
                    supported.get("onGround").getAsBoolean()
                            && Math.abs(sampleNumbers(supported, "bounds")[1] - (floorY + 1))
                                    <= 2 * dev.stannismod.stellurgy.util.OrientedBox.CONTACT + 32 * Math.ulp((double) cx));

            Window<Bodies> window = Window.over(
                    () -> new Bodies(
                            EntityState.byId(c -> read(c).raw(), dim, inside).requireAlive("the body in the field"),
                            EntityState.byId(c -> read(c).raw(), dim, outside).requireAlive("the body beyond it")),
                    client(), GameTicks.world(dim), n -> GameTicks.advanceWorld(client(), dim, n), WINDOW_TICKS);

            long span = window.tickSpan();
            int updatesIn = (int) window.change(s -> s.of(0).ticksExisted());
            int updatesOut = (int) window.change(s -> s.of(1).ticksExisted());
            requireArranged("both bodies must have been updated once on every tick of the window: updates "
                    + updatesIn + " and " + updatesOut + " over " + span + " ticks — " + window,
                    updatesIn == span && updatesOut == span);

            double expected = FIELD_G * LIVING_PULL_PER_TICK;
            double given = accelerationGiven(window, 0, updatesIn);
            assertTrue("INV-GRV-04 inside: a body in a field of " + FIELD_G + " g east must gain ONE field's worth of"
                            + " velocity east per tick, " + expected + " blocks/tick² by vanilla's living pull; it gained "
                            + given + " — " + window,
                    given >= ONE_FIELD_LOW * expected && given <= ONE_FIELD_HIGH * expected);
            double beyond = accelerationGiven(window, 1, updatesOut);
            assertTrue("INV-GRV-04 outside: a body beyond the field's box must gain nothing east; it gained "
                    + beyond + " blocks/tick² — " + window, beyond == 0);
        } finally {
            arrange("stellurgytest chunk release").requireOk();
        }
    }

    /**
     * A constant: the updates a body on stone needs to reach its terminal speed under a constant push —
     * the experiment's dose, derived from the floor's damping: what is left of any earlier velocity after
     * n updates is dⁿ, and n is taken so that dⁿ < 1e-6, under the read's own rounding.
     */
    private static final int SETTLE_UPDATES = (int) Math.ceil(Math.log(1e-6) / Math.log(FLOOR_DAMPING));

    /**
     * A constant: a link's deadline, in ticks — the deck decides whether it takes a body on that body's
     * first update; forty ticks only bounds how late a loaded server runs that update.
     */
    private static final int ADMISSION_LINK_TICKS = 40;

    /**
     * A constant: where the body is put down aboard, in blocks along the deck's X from the flight
     * computer. The strip it stands on runs from the deck's edge ({@link #STRIP_FROM}) to past the block's
     * multiblock ({@link #STRIP_TO}); a field pulling toward −X slides it back toward the deck, about
     * 0.045 blocks a tick at terminal speed, so it stays on the strip for well over a hundred ticks.
     */
    private static final double ABOARD_X = 12.5;
    private static final int STRIP_FROM = 4;
    private static final int STRIP_TO = 18;
    /** A constant: the block's controller aboard, along the deck's X from the flight computer. */
    private static final int ABOARD_BLOCK_X = 16;
    /** A constant: the lane the strip and the body stand in, along the deck's Z from the flight computer. */
    private static final int LANE_Z = 2;

    @Pins("INV-GRV-04")
    @Regions(of = "INV-GRV-04", value = {"craft source, held body"})
    @RedWitness(verdict = "aboard", member = "GravityResolution#readFields",
            at = "frame.get().hostPointInBodyBlocks(forcePointWorldBlocks)", replacedBy = "forcePointWorldBlocks",
            fails = "INV-GRV-04 aboard", on = "2026-12-08")
    @RedWitness(verdict = "aboard", member = "GravityHandler#apply", at = "entity.motionX += pull * field.x;",
            replacedBy = "", fails = "INV-GRV-04 aboard", on = "2026-10-19")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advanceWorld(client(), dim, SETTLE_UPDATES)",
            why = "the dose that brings the body to its terminal speed on the strip; the verdict is the window"
                    + " after it, and no record says a speed has stopped changing")
    @Wait(shape = Wait.Shape.WINDOW, at = "Window<Reply> window = Window.over(",
            why = "the subject is the body's steady speed along the deck; nothing is published while it holds,"
                    + " so the two reads and the ticks between them ARE the measurement")
    @Test
    public void aFieldAboardPushesAHeldBodyAlongTheDeck() throws Exception {
        String what = "an area gravity block aboard a craft, and a body its deck holds in the block's field";
        FixtureSite site = site();
        int dim = site.dim;
        Events events = new Events(c -> read(c).raw(), n -> GameTicks.advance(client(), GameTicks.server(), n),
                evictionReports());
        Reply fixture = AssembledCraft.lay(site, c -> arrange(c).raw(), "with-pilot-deck", 20, 10, what);
        AssembledCraft craft = AssembledCraft.assemble(site, c -> act(c).raw(), events, fixture, what);
        arrange("stellurgytest chunk hold " + dim + " " + site.x + " " + site.y + " " + site.z + " 4").requireOk();
        try {
            int ax = craft.afcX, ay = craft.afcY, az = craft.afcZ;
            // A stone strip continuing the deck (whose top is the flight computer's own level) along +X,
            // and the block's multiblock standing on its far end, all built in the craft's subspace.
            arrange("stellurgytest fill " + dim + " " + (ax + STRIP_FROM) + " " + (ay - 1) + " " + (az + LANE_Z - 1)
                    + " " + (ax + STRIP_TO) + " " + (ay - 1) + " " + (az + LANE_Z + 1) + " minecraft:stone").requireOk();
            int bx = ax + ABOARD_BLOCK_X, by = ay + 1, bz = az + LANE_Z;
            arrange("stellurgytest fixture multiblock gravity-controller " + dim + " " + bx + " " + by + " " + bz)
                    .requireOk();
            requireArranged("the block's multiblock must form aboard",
                    act("stellurgytest machine try-complete " + dim + " " + bx + " " + by + " " + bz).bool("isComplete"));
            arrange("stellurgytest energy inject " + dim + " " + bx + " " + (by - 1) + " " + bz + " 100000").requireOk();
            arrange("stellurgytest machine set-enabled " + dim + " " + bx + " " + by + " " + bz + " true").requireOk();
            arrange("stellurgytest arrange gravity-field " + dim + " " + bx + " " + by + " " + bz + " west "
                    + FIELD_HUNDREDTHS).requireOk();
            act("stellurgytest tile force-tick " + dim + " " + bx + " " + by + " " + bz + " " + RAMP_UPDATES).requireOk();
            Reply block = read("stellurgytest tile gravity-field " + dim + " " + bx + " " + by + " " + bz);
            requireArranged("the block aboard must have ramped to its target and pull toward the deck's −X alone: "
                            + block, block.number("currGravity") == FIELD_G
                            && java.util.Arrays.equals(new int[]{0, 0, 0, 0, 1, 0}, block.intArray("sides")));
            double reach = block.number("reachBlocks");
            requireArranged("the strip the body slides along must lie a blend width inside the field's box: reach "
                    + reach, ABOARD_BLOCK_X - STRIP_FROM < reach - 2);

            Reply drop = read("stellurgytest vs to-world " + dim + " id " + craft.physicsId + " " + (ax + ABOARD_X)
                    + " " + (ay + 0.05) + " " + (az + LANE_Z + 0.5)).requireOk();
            long mark = events.mark();
            int body = arrange("stellurgytest vs drop-stand " + dim + " " + drop.number("worldX") + " "
                    + drop.number("worldY") + " " + drop.number("worldZ")).integer("entityId");
            events.awaitRecordWithFields(mark, "deck_entered", what + " — the craft's deck must take the body put"
                    + " down on its strip", ADMISSION_LINK_TICKS, "e", String.valueOf(body), "ship", craft.physicsId);
            GameTicks.advanceWorld(client(), dim, SETTLE_UPDATES);

            String state = "stellurgytest vs player-ship-data " + dim + " " + body + " " + craft.physicsId;
            Window<Reply> window = Window.over(() -> read(state), client(), GameTicks.world(dim),
                    n -> GameTicks.advanceWorld(client(), dim, n), WINDOW_TICKS);
            long span = window.tickSpan();
            // NaN unless the deck held the body at BOTH reads: a change of the two answers whether both did.
            boolean heldThroughout = !Double.isNaN(window.change(
                    r -> craft.physicsId.equals(r.textOr("deckHeldBy", null)) ? 0 : Double.NaN));
            int updates = (int) window.change(r -> r.integer("ticksExisted"));
            requireArranged("the deck must hold the body at both reads, and it must have been updated once a tick: "
                    + updates + " updates over " + span + " ticks — " + window, heldThroughout && updates == span);

            // At terminal speed each update moves the body by the push plus what was left of the last one,
            // u = a + d·u, so its steady step along the deck is a / (1 − d).
            double expected = FIELD_G * LIVING_PULL_PER_TICK;
            double step = -window.rate(r -> r.number("bodyShipFrameX"));
            double given = step * (1 - FLOOR_DAMPING);
            assertTrue("INV-GRV-04 aboard: a body the deck holds in the craft's own field of " + FIELD_G + " g along"
                            + " the deck's −X must slide that way at the steady speed one field's worth gives on stone,"
                            + " " + expected + " blocks/tick² by vanilla's living pull; its speed along the deck gives "
                            + given + " — " + window,
                    given >= ONE_FIELD_LOW * expected && given <= ONE_FIELD_HIGH * expected);
        } finally {
            arrange("stellurgytest chunk release").requireOk();
            Disposal.ship(c -> arrange(c).raw(), events, dim, craft.physicsId);
        }
    }

    /**
     * A constant: the world field's target in the held-body scenario, in hundredths of a g — the experiment's
     * dose. Weaker than {@link #FIELD_HUNDREDTHS} so that a body slides only about two blocks across the
     * settle and the window, which a 5×5 deck holds, and still several times the read's rounding per tick.
     */
    private static final int WORLD_FIELD_HUNDREDTHS = 20;

    /**
     * A constant: the block's radius slider at its top, the threshold the block's reach is set against —
     * production's own bound (`TileAreaGravityController#getTotalProgress`, slider 1). Reach 32 lets a block
     * hanging under the launchpad cover a craft hovering above it, however the craft has turned.
     */
    private static final int RADIUS_SLIDER_TOP = 22;

    /**
     * A constant: the ticks a craft is given to turn a quarter about its vertical axis under an attitude hold and
     * settle there — the experiment's dose. Measured 2026-10-19: 60 ticks reached the quarter in one run and
     * stood at ~71° in the next (deck X still 0.32 along world X), so the hold had not settled; widened to 150,
     * and only ever widened. The arrangement measures the turn either way.
     */
    private static final int QUARTER_TURN_TICKS = 150;

    /**
     * A constant: how far the turned deck's X may still point along world X, as a cosine — 0.2 is 78° of
     * turn or more, past which a field along world X has a component along the deck's Z of at least 0.98 of
     * itself and, unrotated, would land on the deck's X instead.
     */
    private static final double TURNED_ENOUGH = 0.2;

    /**
     * A constant: the largest step along the deck's X the verdict accepts, as a fraction of one field's
     * worth along its Z: the field's leak through a turn short of a quarter (sin 12° ≈ 0.21 at the turn the
     * arrangement accepts), rounded up.
     */
    private static final double ACROSS_LEAK = 0.25;

    @Pins("INV-GRV-04")
    @Regions(of = "INV-GRV-04", value = {"world source, held body"})
    @RedWitness(verdict = "on the deck's axes", member = "GravityResolution#fieldOnBody",
            at = "VSIntegration.rotateToShipFrameFor(world, craft, field.x, field.y, field.z)",
            replacedBy = "new double[]{field.x, field.y, field.z}", fails = "INV-GRV-04 on the deck's axes",
            on = "2026-10-19")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advanceWorld(client(), dim, QUARTER_TURN_TICKS)",
            why = "the dose that turns the craft a quarter; the arrangement measures the turn it produced")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advanceWorld(client(), dim, SETTLE_UPDATES)",
            why = "the dose that brings the body to its terminal speed on the deck; the verdict is the window"
                    + " after it, and no record says a speed has stopped changing")
    @Wait(shape = Wait.Shape.WINDOW, at = "Window<Reply> window = Window.over(",
            why = "the subject is the body's steady speed along the deck; nothing is published while it holds,"
                    + " so the two reads and the ticks between them ARE the measurement")
    @Test
    public void aWorldFieldReachesAHeldBodyOnTheDecksAxes() throws Exception {
        String what = "an area gravity block in the world under a craft turned a quarter, and a body its deck holds";
        FixtureSite site = site();
        int dim = site.dim;
        Events events = new Events(c -> read(c).raw(), n -> GameTicks.advance(client(), GameTicks.server(), n),
                evictionReports());
        Reply fixture = AssembledCraft.lay(site, c -> arrange(c).raw(), "with-pilot-deck", 20, 10, what);
        AssembledCraft craft = AssembledCraft.assemble(site, c -> act(c).raw(), events, fixture, what);
        arrange("stellurgytest chunk hold " + dim + " " + site.x + " " + site.y + " " + site.z + " 4").requireOk();
        try {
            int ax = craft.afcX, ay = craft.afcY, az = craft.afcZ;
            // A quarter turn about the vertical: deck-down stays world-down, and the deck's X and Z trade places.
            requireArranged("the craft's flight computer must take the attitude command",
                    arrange("stellurgytest vs point-by-id " + dim + " " + craft.physicsId + " " + Math.sqrt(0.5)
                            + " 0 " + Math.sqrt(0.5) + " 0").bool("commanded"));
            GameTicks.advanceWorld(client(), dim, QUARTER_TURN_TICKS);
            double laneX = ax + 2.5, onDeck = ay + 0.05;
            Vec3 origin = worldOf(dim, craft, laneX, onDeck, az);
            Vec3 deckX = worldOf(dim, craft, laneX + 1, onDeck, az).minus(origin);
            Vec3 deckZ = worldOf(dim, craft, laneX, onDeck, az + 1).minus(origin);
            requireArranged("the craft must have turned a quarter about the vertical: deck X in the world " + deckX
                            + ", deck Z " + deckZ,
                    Math.abs(deckX.x) < TURNED_ENOUGH && Math.abs(deckX.y) < 0.1 && Math.abs(deckZ.y) < 0.1);

            // The world face that pulls a body along the deck's −Z, back across the deck from its +Z edge.
            String[] faces = {"east", "west", "south", "north"};
            double[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
            int best = 0;
            for (int i = 1; i < faces.length; i++) {
                if (-(dirs[i][0] * deckZ.x + dirs[i][1] * deckZ.z) > -(dirs[best][0] * deckZ.x + dirs[best][1] * deckZ.z)) {
                    best = i;
                }
            }
            // Initial simultaneous coverage may select either host. Establish this scenario's
            // craft owner before the WORLD source arrives, so it measures a field on a held body.
            Vec3 drop = worldOf(dim, craft, laneX, onDeck, az + 2.5);
            long mark = events.mark();
            int body = arrange("stellurgytest vs drop-stand " + dim + " " + drop.x + " " + drop.y + " " + drop.z)
                    .integer("entityId");
            events.awaitRecordWithFields(mark, "deck_entered", what + " — the craft's deck must take the body put"
                    + " down on it", ADMISSION_LINK_TICKS, "e", String.valueOf(body), "ship", craft.physicsId);
            int bx = site.x + 2, by = site.y - 12, bz = site.z + 2;
            arrange("stellurgytest fixture multiblock gravity-controller " + dim + " " + bx + " " + by + " " + bz)
                    .requireOk();
            requireArranged("the world block's multiblock must form",
                    act("stellurgytest machine try-complete " + dim + " " + bx + " " + by + " " + bz).bool("isComplete"));
            arrange("stellurgytest energy inject " + dim + " " + bx + " " + (by - 1) + " " + bz + " 100000").requireOk();
            arrange("stellurgytest machine set-enabled " + dim + " " + bx + " " + by + " " + bz + " true").requireOk();
            arrange("stellurgytest arrange gravity-field " + dim + " " + bx + " " + by + " " + bz + " " + faces[best]
                    + " " + WORLD_FIELD_HUNDREDTHS + " " + RADIUS_SLIDER_TOP).requireOk();
            double fieldG = WORLD_FIELD_HUNDREDTHS / 100.0;
            act("stellurgytest tile force-tick " + dim + " " + bx + " " + by + " " + bz + " "
                    + (int) Math.ceil(fieldG / 0.001 * 1.2)).requireOk();
            Reply block = read("stellurgytest tile gravity-field " + dim + " " + bx + " " + by + " " + bz);
            double reach = block.number("reachBlocks");
            requireArranged("the world block must have ramped to its target, and its box must hold the craft a blend"
                            + " width inside: " + block + " — the deck stands " + (origin.y - by) + " above it",
                    block.number("currGravity") == fieldG && origin.y - by < reach - 2
                            && Math.abs(origin.x - bx) < reach - 2 && Math.abs(origin.z - bz) < reach - 2);

            GameTicks.advanceWorld(client(), dim, SETTLE_UPDATES);

            String state = "stellurgytest vs player-ship-data " + dim + " " + body + " " + craft.physicsId;
            Window<Reply> window = Window.over(() -> read(state), client(), GameTicks.world(dim),
                    n -> GameTicks.advanceWorld(client(), dim, n), WINDOW_TICKS);
            long span = window.tickSpan();
            boolean heldThroughout = !Double.isNaN(window.change(
                    r -> craft.physicsId.equals(r.textOr("deckHeldBy", null)) ? 0 : Double.NaN));
            int updates = (int) window.change(r -> r.integer("ticksExisted"));
            requireArranged("the deck must hold the body at both reads, and it must have been updated once a tick: "
                    + updates + " updates over " + span + " ticks — " + window, heldThroughout && updates == span);

            double expected = fieldG * LIVING_PULL_PER_TICK;
            double along = -window.rate(r -> r.number("bodyShipFrameZ")) * (1 - FLOOR_DAMPING);
            double across = Math.abs(window.rate(r -> r.number("bodyShipFrameX"))) * (1 - FLOOR_DAMPING);
            assertTrue("INV-GRV-04 on the deck's axes: a world field of " + fieldG + " g pulling " + faces[best]
                            + " — along the turned deck's −Z — must move a body the deck holds that way by one field's"
                            + " worth, " + expected + " blocks/tick² by vanilla's living pull, and not along the deck's X;"
                            + " along −Z it gives " + along + ", across " + across + " — " + window,
                    along >= ONE_FIELD_LOW * expected && along <= ONE_FIELD_HIGH * expected
                            && across <= ACROSS_LEAK * expected);
        } finally {
            arrange("stellurgytest chunk release").requireOk();
            Disposal.ship(c -> arrange(c).raw(), events, dim, craft.physicsId);
        }
    }

    /**
     * A constant: how far from the block's centre the field is read, in blocks — the experiment's choice: at
     * least a blend width from every shape's centre, axis or plane where the expected force is full, and at
     * least a blend width inside the box (half-side 15 at the default slider), so coverage is 1 there.
     */
    private static final double READ_OFFSET = 5;

    @Pins("INV-MBM-25")
    @Regions(of = "INV-MBM-25", value = {"uniform", "toward a point", "away from a point", "toward a line",
            "toward a plane"})
    @RedWitness(verdict = "uniform", member = "TileAreaGravityController#field",
            at = "Vec3d force = new Vec3d(x, y, z).scale(m);", replacedBy = "Vec3d force = new Vec3d(x, y, z).scale(-m);",
            fails = "INV-MBM-25 uniform", on = "2026-10-19")
    @RedWitness(verdict = "away from a point", member = "TileAreaGravityController#field",
            at = "GravitySource.radial(centre, -m, region, blend)", replacedBy = "GravitySource.radial(centre, m, region, blend)",
            fails = "INV-MBM-25 away from a point", on = "2026-10-19")
    @RedWitness(verdict = "toward a line", member = "TileAreaGravityController#field",
            at = "GravitySource.towardLine(centre, axis, m, region, blend)",
            replacedBy = "GravitySource.towardPlane(centre, axis, m, region, blend)", fails = "INV-MBM-25 toward a line",
            on = "2026-10-19")
    @Test
    public void theShapeTheBlockIsSetToIsTheShapeOfItsField() throws Exception {
        FixtureSite site = clearedSite(20, 14, "an area gravity block in the world, set to each of its shapes");
        int dim = site.dim;
        int cx = site.x, cy = site.y + 2, cz = site.z;
        double ox = cx + 0.5, oy = cy + 0.5, oz = cz + 0.5;
        double m = FIELD_G, r = READ_OFFSET;
        arrange("stellurgytest chunk hold " + dim + " " + cx + " " + cy + " " + cz + " 2").requireOk();
        try {
            arrange("stellurgytest fixture multiblock gravity-controller " + dim + " " + cx + " " + cy + " " + cz)
                    .requireOk();
            requireArranged("the block's multiblock must form",
                    act("stellurgytest machine try-complete " + dim + " " + cx + " " + cy + " " + cz).bool("isComplete"));
            arrange("stellurgytest energy inject " + dim + " " + cx + " " + (cy - 1) + " " + cz + " 100000").requireOk();
            arrange("stellurgytest machine set-enabled " + dim + " " + cx + " " + cy + " " + cz + " true").requireOk();

            // Per shape, the east face on: the force expected at three points r from the centre along X, Y, Z,
            // straight from the clause — the block's magnitude along the face, toward or away from the centre,
            // toward the X axis through it, toward the plane through it normal to X.
            String[] shapes = {"uniform", "toward_point", "away_from_point", "toward_line", "toward_plane"};
            String[] regions = {"uniform", "toward a point", "away from a point", "toward a line", "toward a plane"};
            double[][][] expected = {
                    {{m, 0, 0}, {m, 0, 0}, {m, 0, 0}},
                    {{-m, 0, 0}, {0, -m, 0}, {0, 0, -m}},
                    {{m, 0, 0}, {0, m, 0}, {0, 0, m}},
                    {{0, 0, 0}, {0, -m, 0}, {0, 0, -m}},
                    {{-m, 0, 0}, {0, 0, 0}, {0, 0, 0}}};
            double[][] at = {{ox + r, oy, oz}, {ox, oy + r, oz}, {ox, oy, oz + r}};
            java.util.Map<String, String> wrong = new java.util.LinkedHashMap<>();
            for (int s = 0; s < shapes.length; s++) {
                arrange("stellurgytest arrange gravity-field " + dim + " " + cx + " " + cy + " " + cz + " east "
                        + FIELD_HUNDREDTHS + " 5 " + shapes[s]).requireOk();
                act("stellurgytest tile force-tick " + dim + " " + cx + " " + cy + " " + cz + " " + RAMP_UPDATES)
                        .requireOk();
                Reply block = read("stellurgytest tile gravity-field " + dim + " " + cx + " " + cy + " " + cz);
                requireArranged("the block must stand at its target, set to " + shapes[s] + ": " + block,
                        block.number("currGravity") == FIELD_G && block.number("shape") == s
                                && block.number("reachBlocks") - r >= 2 + block.number("blend"));
                for (int p = 0; p < at.length; p++) {
                    Reply f = read("stellurgytest gravity field-at " + dim + " " + at[p][0] + " " + at[p][1] + " "
                            + at[p][2]).requireOk();
                    double[] got = {f.number("x"), f.number("y"), f.number("z")};
                    for (int k = 0; k < 3; k++) {
                        if (Math.abs(got[k] - expected[s][p][k]) > 1e-9 && !wrong.containsKey(regions[s])) {
                            wrong.put(regions[s], "at " + java.util.Arrays.toString(at[p]) + " the field is "
                                    + java.util.Arrays.toString(got) + ", the clause gives "
                                    + java.util.Arrays.toString(expected[s][p]));
                        }
                    }
                }
            }
            for (String region : regions) {
                assertTrue("INV-MBM-25 " + region + ": the block set to this shape must sustain a field of it — "
                        + wrong.get(region), !wrong.containsKey(region));
            }
        } finally {
            arrange("stellurgytest chunk release").requireOk();
        }
    }

    /** A point of the craft's subspace where the world sees it now. */
    private Vec3 worldOf(int dim, AssembledCraft craft, double x, double y, double z) throws Exception {
        Reply w = read("stellurgytest vs to-world " + dim + " id " + craft.physicsId + " " + x + " " + y + " " + z)
                .requireOk();
        return new Vec3(w.number("worldX"), w.number("worldY"), w.number("worldZ"));
    }

    /** A world point or direction, as the probe reports one. */
    private static final class Vec3 {
        final double x, y, z;

        Vec3(double x, double y, double z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        Vec3 minus(Vec3 o) {
            return new Vec3(x - o.x, y - o.y, z - o.z);
        }

        @Override
        public String toString() {
            return "(" + x + ", " + y + ", " + z + ")";
        }
    }

    /** One read of the two bodies, printed whole in a verdict's message. */
    private static final class Bodies {
        private final EntityState[] states;

        Bodies(EntityState... states) {
            this.states = states;
        }

        EntityState of(int which) {
            return states[which];
        }

        @Override
        public String toString() {
            StringBuilder out = new StringBuilder();
            for (EntityState s : states) {
                out.append(out.length() == 0 ? "[" : "; ").append("x=").append(s.posX()).append(" vx=")
                        .append(s.motionX()).append(" ticks=").append(s.ticksExisted());
            }
            return out.append("]").toString();
        }
    }

    /**
     * The eastward acceleration {@code a} body {@code which} was given per update across the window,
     * recovered through the native phase of a living body standing on a floor: each update moves by v,
     * then adds the push and damps the sum by d. Over k updates from an unknown v0 that gives
     * two equations in the window's two CHANGES —
     * <pre>
     *   Δx = v0·G + a·H,   G = Σ_{i<k} dⁱ,   H = Σ_{i<k} d·(1 − dⁱ)/(1 − d)
     *   Δv = v0·(dᵏ − 1) + a·S,   S = d·(1 − dᵏ)/(1 − d)
     * </pre>
     * — solved for a, so no single read of the window is ever taken.
     */
    private static double accelerationGiven(Window<Bodies> window, int which, int k) {
        double d = FLOOR_DAMPING;
        double g = 0, h = 0;
        for (int i = 0; i < k; i++) {
            g += Math.pow(d, i);
            h += d * (1 - Math.pow(d, i)) / (1 - d);
        }
        double c = Math.pow(d, k) - 1;
        double s = d * (1 - Math.pow(d, k)) / (1 - d);
        double dx = window.change(r -> r.of(which).posX());
        double dv = window.change(r -> r.of(which).motionX());
        return (g * dv - c * dx) / (g * s - c * h);
    }
}
