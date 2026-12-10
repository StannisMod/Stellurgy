package dev.stannismod.stellurgy.test.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.ShipAssembly;
import dev.stannismod.stellurgy.test.ShipIdentity;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import java.util.UUID;
import java.util.Arrays;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;
import static org.junit.Assert.*;

/**
 * INV-VSK-22/23 need real client packet tasks, world replacements and receiving handlers;
 * an untransformed fast tier cannot exercise that decision. This shared group owns client replication
 * delivery, distinct from entity/deck lifecycle groups and the server-only connection queue group.
 * It does not test the input pipeline into assembly or transfer, or the ship's physical flight.
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class ShipReplicationConnectionIsolationTest extends AbstractSharedVsClientTest {
    /** A constant: the named client arming instrument, without mutable state. */
    private static final String WINDOW = "dev.stannismod.stellurgy.test.trace.ShipReplicationTaskWindow";

    @Override
    protected String subsystem() {
        return "ship-replication-connection-isolation";
    }

    @Test
    @Pins("INV-VSK-22")
    @Regions(of = "INV-VSK-22", value = "current delivery")
    @RedWitness(member = "ShipIndexDataMessageHandler#onMessage",
            at = "for (ShipData shipData : message.indexedData) {",
            replacedBy = "for (ShipData shipData : java.util.Collections.<ShipData>emptyList()) {",
            fails = "a current index must still apply every real registry entry", on = "2026-12-07")
    @RedWitness(member = "ShipIndexDataMessageHandler#onMessage", at = "physObjectWorld.queueShipLoad(loadID);",
            replacedBy = "", fails = "a current index must still queue every real load", on = "2026-12-07")
    @RedWitness(member = "ShipIndexDataMessageHandler#onMessage", at = "physObjectWorld.queueShipUnload(unloadID);",
            replacedBy = "", fails = "a current index must still queue every real unload", on = "2026-12-07")
    public void aCurrentIndexStillAppliesItsActualEntries() throws Exception {
        indexAfterTransition("current");
    }

    @Test
    @Pins("INV-VSK-22")
    @Regions(of = "INV-VSK-22", value = "different dimension on the same connection")
    @RedWitness(member = "ShipIndexDataMessageHandler#onMessage",
            at = "world.provider.getDimension() != message.dimensionID ||", replacedBy = "",
            fails = "an outgoing index must neither affect the current world nor throw", on = "2026-12-07")
    public void anOldWorldIndexCannotWriteIntoAnotherDimension() throws Exception {
        indexAfterTransition("dimension");
    }

    @Test
    @Pins("INV-VSK-22")
    @Regions(of = "INV-VSK-22", value = "new connection in the same dimension")
    @RedWitness(member = "ShipIndexDataMessageHandler#onMessage",
            at = "|| Minecraft.getMinecraft().getConnection() != connection", replacedBy = "",
            fails = "an outgoing index must neither affect the current world nor throw", on = "2026-12-07")
    public void aPriorConnectionsIndexCannotWriteAfterReconnect() throws Exception {
        indexAfterTransition("reconnect");
    }

    @Test
    @Pins("INV-VSK-22")
    @Regions(of = "INV-VSK-22", value = "world absent")
    @RedWitness(member = "ShipIndexDataMessageHandler#onMessage", at = "world == null ||", replacedBy = "",
            fails = "an outgoing index must neither affect the current world nor throw", on = "2026-12-07")
    public void anIndexRetiredWithItsWorldDoesNotThrow() throws Exception {
        indexAfterTransition("unload");
    }

    /** One input instrument: retain this ship's real task, perform the named transition, release it. */
    private void indexAfterTransition(String transition) throws Exception {
        ReplicationSubject subject = buildSubject();
        FixtureSite site = subject.site;
        String ship = subject.ship;
        String player = subject.player;
        UUID uuid = UUID.fromString(ship);
        long mark = clientConnectionEvents().mark();
        JsonObject opened = bot().invokeStaticInt(WINDOW, "openIndex", (int) (uuid.getMostSignificantBits() >>> 32),
                (int) uuid.getMostSignificantBits(), (int) (uuid.getLeastSignificantBits() >>> 32),
                (int) uuid.getLeastSignificantBits());
        int handle = opened.get("returned").getAsInt();
        boolean disconnected = false;
        try {
            Reply held = Reply.of(clientConnectionEvents().awaitRecordWithFields(mark, "ship_index_task_held",
                    "this ship's actual decoded index must reach the original scheduling seam", 200,
                    "handle", String.valueOf(handle), "ship", ship));
            scenario().requireArranged("the retained real packet must contain index data: " + held,
                    held.integer("entries") > 0 && held.integer("dimension") == site.dim);
            if ("current".equals(transition)) {
                // A test-owned 512-block input clears today's 160-block unwatch radius; the actual
                // unload and reload records, not that distance, establish both queue-input premises.
                long away = clientConnectionEvents().mark();
                arrange("tp " + player + " " + (site.x + 512) + " " + (site.y + 10) + " " + site.z);
                clientConnectionEvents().awaitRecordWithFields(away, "ship_index_task_buffered",
                        "the real watcher exit must produce this ship's unload", 200,
                        "handle", String.valueOf(handle), "ship", ship, "unload", "true");
                long back = clientConnectionEvents().mark();
                arrange("tp " + player + " " + (site.x + 2) + " " + (site.y + 10) + " " + (site.z + 2));
                clientConnectionEvents().awaitRecordWithFields(back, "ship_index_task_buffered",
                        "the real watcher return must produce this ship's reload", 200,
                        "handle", String.valueOf(handle), "ship", ship, "load", "true");
            } else if ("dimension".equals(transition)) {
                long changed = clientConnectionEvents().mark();
                arrange("stellurgytest space enter " + player + " -1 " + site.x + " " + site.y + " " + site.z);
                clientConnectionEvents().awaitRecordWithFields(changed, "client_dimension_changed",
                        "the actual player transfer must replace the client world", 200, "dim", "-1");
                bot().waitForWorld();
            } else if ("reconnect".equals(transition)) {
                long changed = clientConnectionEvents().mark();
                bot().reconnect();
                clientConnectionEvents().awaitRecordWithFields(changed, "client_dimension_changed",
                        "the new connection must join the same dimension", 200, "dim", String.valueOf(site.dim));
                bot().waitForWorld();
            }
            long releaseMark = clientConnectionEvents().mark();
            if ("unload".equals(transition)) {
                bot().invokeStaticInt(WINDOW, "releaseOnWorldUnload", handle);
                bot().disconnect();
                disconnected = true;
            } else {
                bot().invokeStaticInt(WINDOW, "release", handle);
            }
            Reply outcome = Reply.of(clientConnectionEvents().awaitRecordWithFields(releaseMark,
                    "ship_index_tasks_completed", "the actual retained handler batch must complete", 200,
                    "handle", String.valueOf(handle), "ship", ship));
            System.out.println("index delivery " + transition + ": " + outcome);
            scenario().requireArranged("at least one real indexed job must have run: " + outcome,
                    outcome.integer("jobs") > 0 && outcome.integer("expectedEntries") > 0);
            if ("current".equals(transition)) {
                scenario().requireArranged("current delivery must keep the original presence: " + outcome,
                        outcome.bool("worldPresent") && outcome.bool("sameWorld") && outcome.bool("sameConnection"));
                scenario().requireArranged("current delivery must include actual load and unload instructions: " + outcome,
                        outcome.integer("expectedLoads") > 0 && outcome.integer("expectedUnloads") > 0);
                assertTrue("a current index must still apply every real registry entry: " + outcome,
                        outcome.integer("errors") == 0 && outcome.bool("registeredAfter")
                                && outcome.integer("registryWrites") == outcome.integer("expectedEntries"));
                assertTrue("a current index must still queue every real load: " + outcome,
                        outcome.integer("errors") == 0 && outcome.integer("loads") == outcome.integer("expectedLoads"));
                assertTrue("a current index must still queue every real unload: " + outcome,
                        outcome.integer("errors") == 0 && outcome.integer("unloads") == outcome.integer("expectedUnloads"));
            } else {
                if ("dimension".equals(transition)) {
                    scenario().requireArranged("dimension rejection must be on the same receiving connection: " + outcome,
                            outcome.bool("worldPresent") && outcome.bool("sameConnection") && !outcome.bool("sameWorld")
                                    && outcome.integer("dimension") != outcome.integer("sourceDimension"));
                } else if ("reconnect".equals(transition)) {
                    scenario().requireArranged("connection rejection must face the same dimension on a new handler: " + outcome,
                            outcome.bool("worldPresent") && !outcome.bool("sameConnection") && !outcome.bool("sameWorld")
                                    && outcome.integer("dimension") == outcome.integer("sourceDimension"));
                } else {
                    scenario().requireArranged("world-unload rejection must have no current world: " + outcome,
                            !outcome.bool("worldPresent"));
                }
                assertTrue("an outgoing index must neither affect the current world nor throw: " + outcome,
                        outcome.integer("errors") == 0 && outcome.integer("registryWrites") == 0
                                && outcome.integer("loads") == 0 && outcome.integer("unloads") == 0
                                && outcome.bool("registeredBefore") == outcome.bool("registeredAfter"));
            }
        } finally {
            bot().invokeStaticInt(WINDOW, "close", handle);
            if (disconnected) {
                bot().connect();
                bot().waitForWorld();
            }
            long home = clientConnectionEvents().mark();
            arrange("stellurgytest space enter " + player + " " + site.dim
                    + " " + (site.x + 2) + " " + (site.y + 10) + " " + (site.z + 2));
            if ("dimension".equals(transition)) {
                clientConnectionEvents().awaitRecordWithFields(home, "client_dimension_changed",
                        "return the shared client to its source dimension", 200, "dim", String.valueOf(site.dim));
                bot().waitForWorld();
            }
        }
    }

    @Test
    @Pins("INV-VSK-23")
    @Regions(of = "INV-VSK-23", value = "current linear motion")
    @RedWitness(member = "ShipTransformUpdateMessageHandler#onMessage",
            at = "interpolator.onNewTransformPacket(shipTransform, shipBB, update.linearX, update.linearY, update.linearZ, update.angularX, update.angularY, update.angularZ, message.getServerTick());",
            replacedBy = "", fails = "a current pose must deliver its interpolation and declared motion", on = "2026-12-08")
    @RedWitness(member = "ShipTransformUpdateMessageHandler#onMessage",
            at = "physicsData.setLinearVelocity(new Vector3d(update.linearX, update.linearY, update.linearZ));",
            replacedBy = "", fails = "a current pose must deliver its interpolation and declared motion", on = "2026-12-08")
    public void aCurrentPoseDeliversItsActualLinearMotion() throws Exception {
        poseAfterTransition(false, false);
    }

    @Test
    @Pins("INV-VSK-23")
    @Regions(of = "INV-VSK-23", value = "current angular motion")
    @RedWitness(member = "ShipTransformUpdateMessageHandler#onMessage",
            at = "interpolator.onNewTransformPacket(shipTransform, shipBB, update.linearX, update.linearY, update.linearZ, update.angularX, update.angularY, update.angularZ, message.getServerTick());",
            replacedBy = "", fails = "a current pose must deliver its interpolation and declared motion", on = "2026-12-08")
    @RedWitness(member = "ShipTransformUpdateMessageHandler#onMessage",
            at = "physicsData.setAngularVelocity(new Vector3d(update.angularX, update.angularY, update.angularZ));",
            replacedBy = "", fails = "a current pose must deliver its interpolation and declared motion", on = "2026-12-08")
    public void aCurrentPoseDeliversItsActualAngularMotion() throws Exception {
        poseAfterTransition(false, true);
    }

    @Test
    @Pins("INV-VSK-23")
    @Regions(of = "INV-VSK-23", value = "old connection linear motion")
    @RedWitness(member = "ShipTransformUpdateMessageHandler#onMessage",
            at = "|| Minecraft.getMinecraft().getConnection() != connection", replacedBy = "",
            fails = "an outgoing pose must preserve current interpolation and declared motion", on = "2026-12-08")
    public void aPriorConnectionsPoseCannotOverwriteCurrentLinearMotion() throws Exception {
        poseAfterTransition(true, false);
    }

    @Test
    @Pins("INV-VSK-23")
    @Regions(of = "INV-VSK-23", value = "old connection angular motion")
    @RedWitness(member = "ShipTransformUpdateMessageHandler#onMessage",
            at = "|| Minecraft.getMinecraft().getConnection() != connection", replacedBy = "",
            fails = "an outgoing pose must preserve current interpolation and declared motion", on = "2026-12-08")
    public void aPriorConnectionsPoseCannotOverwriteCurrentAngularMotion() throws Exception {
        poseAfterTransition(true, true);
    }

    /** Original decoded jobs and their actual physical-data results, with one live calibration first. */
    private void poseAfterTransition(boolean reconnect, boolean angular) throws Exception {
        ReplicationSubject subject = buildSubject();
        FixtureSite site = subject.site;
        String ship = subject.ship;
        arrange("stellurgytest vs teleport-ship-by-id " + site.dim + " " + ship + " "
                + (site.x + 2) + " " + (site.y + 20) + " " + (site.z + 2));
        UUID uuid = UUID.fromString(ship);
        long mark = clientConnectionEvents().mark();
        int handle = bot().invokeStaticInt(WINDOW, angular ? "openAngularPose" : "openLinearPose",
                (int) (uuid.getMostSignificantBits() >>> 32), (int) uuid.getMostSignificantBits(),
                (int) (uuid.getLeastSignificantBits() >>> 32), (int) uuid.getLeastSignificantBits())
                .get("returned").getAsInt();
        boolean disconnected = false;
        try {
            String command = angular ? "force-rot-by-id" : "force-vel-by-id";
            String input = angular ? "0.1 -0.2 0.3" : "4 1 -2";
            Reply requested = Reply.of(arrange("stellurgytest vs " + command + " " + site.dim + " " + ship + " " + input).raw());
            scenario().requireArranged("the motion input must reach this actual ship: " + requested, requested.bool("commanded"));
            String calibrationRecord = clientConnectionEvents().awaitRecordWithFields(mark, "ship_pose_calibrated",
                    "a real current pose must calibrate this body's observer", 200,
                    "handle", String.valueOf(handle), "ship", ship);
            Reply calibration = Reply.of(calibrationRecord);
            JsonObject calibrationData = new JsonParser().parse(calibrationRecord).getAsJsonObject();
            boolean calibrated = calibration.integer("poseCalls") > 0
                    && Arrays.equals(motion(calibrationData, "expectedMotion"), motion(calibrationData, "actualMotion"));
            clientConnectionEvents().awaitRecordWithFields(mark, "ship_pose_task_held",
                    "a later actual moving pose must be retained unchanged", 200,
                    "handle", String.valueOf(handle), "ship", ship);
            if (reconnect) {
                long unloadMark = clientConnectionEvents().mark();
                bot().disconnect();
                disconnected = true;
                clientConnectionEvents().awaitRecordWithFields(unloadMark, "ship_replication_world_unloaded",
                        "the original connection must close before the motion input changes", 200,
                        "handle", String.valueOf(handle), "ship", ship, "worldAbsent", "true");
                String newInput = angular ? "-0.15 0.25 -0.1" : "-2 0.5 1";
                Reply changed = Reply.of(arrange("stellurgytest vs " + command + " " + site.dim + " " + ship + " " + newInput).raw());
                scenario().requireArranged("the disconnected server ship must receive the different motion: " + changed,
                        changed.bool("commanded"));
                long joinMark = clientConnectionEvents().mark();
                bot().connect();
                bot().waitForWorld();
                disconnected = false;
                String freshRecord = clientConnectionEvents().awaitRecordWithFields(joinMark, "ship_pose_current_delivered",
                        "the replacement world's same-UUID physics body must receive current motion", 200,
                        "handle", String.valueOf(handle), "ship", ship);
                JsonObject freshData = new JsonParser().parse(freshRecord).getAsJsonObject();
                calibrated &= Arrays.equals(motion(freshData, "expectedMotion"), motion(freshData, "actualMotion"));
            } else {
                long changedInput = clientConnectionEvents().mark();
                String newInput = angular ? "-0.15 0.25 -0.1" : "-2 0.5 1";
                Reply changed = Reply.of(arrange("stellurgytest vs " + command + " " + site.dim + " " + ship + " " + newInput).raw());
                scenario().requireArranged("current delivery must receive a different second input: " + changed,
                        changed.bool("commanded"));
                clientConnectionEvents().awaitRecordWithFields(changedInput, "ship_pose_input_changed",
                        "a decoded current packet must differ on every driven axis", 200,
                        "handle", String.valueOf(handle), "ship", ship);
            }
            long releaseMark = clientConnectionEvents().mark();
            bot().invokeStaticInt(WINDOW, "release", handle);
            String outcomeRecord = clientConnectionEvents().awaitRecordWithFields(releaseMark, "ship_pose_tasks_completed",
                    "the retained original pose batch must finish", 200,
                    "handle", String.valueOf(handle), "ship", ship);
            Reply outcome = Reply.of(outcomeRecord);
            JsonObject data = new JsonParser().parse(outcomeRecord).getAsJsonObject();
            System.out.println("pose delivery reconnect=" + reconnect + " angular=" + angular + ": " + outcome);
            double[] expected = motion(data, "expectedMotion");
            double[] before = motion(data, "beforeMotion");
            double[] after = motion(data, "afterMotion");
            scenario().requireArranged("the same loaded physical body must span this batch: " + outcome,
                    outcome.bool("samePhysicsBody") && outcome.bool("worldPresent")
                            && outcome.integer("dimension") == site.dim && outcome.integer("expectedPoseCalls") > 0);
            int first = angular ? 3 : 0;
            for (int axis = first; axis < first + 3; axis++) {
                scenario().requireArranged("every driven axis must differ from the retained pose: " + outcome,
                        Math.abs(expected[axis] - before[axis]) > 1.0e-6);
            }
            if (reconnect) {
                scenario().requireArranged("old and current connections must own distinct bodies in the same dimension: " + outcome,
                        !outcome.bool("sameConnection") && !outcome.bool("sameWorld") && !outcome.bool("sameAsCalibrationBody"));
                assertTrue("an outgoing pose must preserve current interpolation and declared motion: " + outcome,
                        calibrated && outcome.integer("errors") == 0 && outcome.integer("poseCalls") == 0
                                && Arrays.equals(before, after));
            } else {
                scenario().requireArranged("current delivery must retain its calibrated world, handler and body: " + outcome,
                        outcome.bool("sameConnection") && outcome.bool("sameWorld") && outcome.bool("sameAsCalibrationBody"));
                assertTrue("a current pose must deliver its interpolation and declared motion: " + outcome,
                        calibrated && outcome.integer("errors") == 0
                                && outcome.integer("poseCalls") == outcome.integer("expectedPoseCalls")
                                && Arrays.equals(expected, after));
            }
        } finally {
            bot().invokeStaticInt(WINDOW, "close", handle);
            if (disconnected) {
                bot().connect();
                bot().waitForWorld();
            }
        }
    }

    /** Reads the six wire quantities; absence is an unarranged body, never a zero vector. */
    private double[] motion(JsonObject record, String field) {
        scenario().requireArranged("the physical-data observer must report " + field + ": " + record,
                record.has(field) && record.get(field).isJsonArray() && record.getAsJsonArray(field).size() == 6);
        JsonArray values = record.getAsJsonArray(field);
        double[] motion = new double[6];
        for (int i = 0; i < motion.length; i++) motion[i] = values.get(i).getAsDouble();
        return motion;
    }

    /** The group's shared actor: clear assembly envelope, one named ship, its nearby watching client. */
    private ReplicationSubject buildSubject() throws Exception {
        FixtureSite site = site();
        long clientMark = clientConnectionEvents().mark();
        ShipAssembly built = ShipAssembly.at(site, c -> arrange(c).raw(), c -> act(c).raw(), serverEvents(),
                "with-pilot-seat", 2, 32, "the replication subject with room above its pad for free motion");
        scenario().requireArranged("this press must build a ship rather than a rocket: " + built, built.madeNoRocket());
        String durable = ShipIdentity.nameFromAssembly(built.reply);
        disposeOfShipAtEnd(durable);
        String ship = ShipIdentity.awaitPhysicsIdOf(c -> read(c).raw(), serverEvents(), site.dim, durable, 200);
        String player = Reply.of(read("stellurgytest player health").raw()).text("player");
        arrange("tp " + player + " " + (site.x + 2) + " " + (site.y + 10) + " " + (site.z + 2));
        clientConnectionEvents().awaitRecordWithFields(clientMark, "ship_loaded",
                "this client's actual same-UUID physics object must be loaded", 200,
                "vsShip", ship, "dim", String.valueOf(site.dim));
        return new ReplicationSubject(site, ship, player);
    }

    private static final class ReplicationSubject {
        final FixtureSite site;
        final String ship;
        final String player;

        ReplicationSubject(FixtureSite site, String ship, String player) {
            this.site = site;
            this.ship = ship;
            this.player = player;
        }
    }
}
