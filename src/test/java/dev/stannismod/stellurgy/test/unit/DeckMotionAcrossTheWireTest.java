package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.util.math.AxisAlignedBB;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.Test;
import org.valkyrienskies.mod.common.network.ShipTransformUpdateMessage;
import org.valkyrienskies.mod.common.ships.ship_transform.ShipTransform;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.UUID;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertTrue;

/**
 * C23 (deck motion across the wire): what crosses from the server to a client about a craft's motion,
 * pinned through the production writer and reader of the pose packet.
 *
 * <p>Anchor: DECKSYNC-3. <b>What this does not see</b>: the cadence (the packet is built every game tick
 * by the sender, which needs a server and a ship), who it is addressed to (DECKSYNC-2, the per-watcher
 * send), and the UNITS the producer fills in — this test hands the writer numbers and checks the reader
 * gives the same numbers back in the same roles; that the producer's numbers are per second is the
 * physics step's statement, not the wire's.</p>
 */
public class DeckMotionAcrossTheWireTest {

    /** How many craft one packet carries in the sweep: enough that a mis-pairing has neighbours to land on. */
    private static final int CRAFT_PER_PACKET = 7;

    /** How many packets the sweep builds. */
    private static final int PACKETS = 40;

    /** The draw's seed: fixed, so a red reproduces bit for bit. */
    private static final long SEED = 0xDEC3L;

    /**
     * C23 DECKSYNC-3: a craft's deck motion crosses IN 6DOF TOGETHER WITH ITS POSE — every craft of a
     * packet arrives with its own pose and its own six numbers, linear as linear and angular as angular,
     * unchanged.
     *
     * <p>This test fails if production breaks the contract that a velocity arrives paired with the pose it
     * belongs to: a reader that hands one craft's motion to another, swaps the linear and angular halves,
     * drops an axis or rounds a number, gives a client a deck motion it was not told. The six numbers are
     * raw doubles on the wire, so the comparison is exact.</p>
     *
     * <p>Entered the way production enters it: {@code addData} and {@code toBytes} on the sender's
     * message, {@code fromBytes} on a fresh one. The decoded table the client's handler iterates is not
     * exposed (the handler itself needs a running client), so what the reader decoded is observed through
     * what the message DOES with it: encoded again, it must give back exactly the bytes it was read from.
     * A reader that hands one craft's motion to another, swaps the halves or rounds a number re-encodes
     * to other bytes. That alone is satisfied by a writer that never carried the motion, so the second
     * verdict holds the writer to it: changing one number of one craft's motion changes the bytes sent,
     * each of the six numbers in turn. Values are drawn over both signs, zero and nine decades, and
     * several craft share each packet.</p>
     *
     * <p>What it does not see: a writer and a reader broken the SAME way at once (both dropping, or both
     * swapping, one number), which keeps both verdicts green — the reader's output is never compared to
     * the numbers handed in.</p>
     */
    @Pins("DECKSYNC-3")
    @RedWitness(verdict = "read as written", member = "ShipTransformUpdateMessage#fromBytes",
            at = "new ShipPoseAndMotion(shipTransform, axisAlignedBB, lx, ly, lz, ax, ay, az)",
            replacedBy = "new ShipPoseAndMotion(shipTransform, axisAlignedBB, ax, ay, az, lx, ly, lz)",
            fails = "DECKSYNC-3: a craft's motion did not arrive as sent, with its own pose", on = "2026-10-21")
    @RedWitness(verdict = "carried", member = "ShipTransformUpdateMessage#toBytes",
            at = "packetBuffer.writeDouble(data.getValue().angularZ);", replacedBy = "packetBuffer.writeDouble(0d);",
            fails = "DECKSYNC-3 carried: changing one number of a craft's motion did not change what is sent",
            on = "2026-10-21")
    @Test
    public void everyCraftsSixNumbersArriveWithItsOwnPose() {
        Random rnd = new Random(SEED);
        List<String> misread = new ArrayList<>();
        List<String> notCarried = new ArrayList<>();
        int zeros = 0;
        int[] perturbedAxis = new int[6];
        for (int packet = 0; packet < PACKETS; packet++) {
            List<UUID> ids = new ArrayList<>();
            List<ShipTransform> poses = new ArrayList<>();
            List<AxisAlignedBB> boxes = new ArrayList<>();
            List<double[]> motions = new ArrayList<>();
            for (int i = 0; i < CRAFT_PER_PACKET; i++) {
                ids.add(new UUID(rnd.nextLong(), rnd.nextLong()));
                double[] six = new double[6];
                for (int k = 0; k < 6; k++) {
                    six[k] = draw(rnd);
                    if (six[k] == 0d) {
                        zeros++;
                    }
                }
                motions.add(six);
                double[] pos = {rnd.nextDouble() * 2e6 - 1e6, rnd.nextDouble() * 256d, rnd.nextDouble() * 2e6 - 1e6};
                poses.add(new ShipTransform(pos[0], pos[1], pos[2],
                        new Quaterniond().rotateXYZ(rnd.nextDouble(), rnd.nextDouble(), rnd.nextDouble()),
                        new Vector3d(rnd.nextInt(1000), rnd.nextInt(256), rnd.nextInt(1000))));
                boxes.add(new AxisAlignedBB(pos[0] - 5, pos[1] - 5, pos[2] - 5, pos[0] + 5, pos[1] + 5, pos[2] + 5));
            }

            byte[] sentBytes = encoded(packet, ids, poses, boxes, motions);
            ShipTransformUpdateMessage received = new ShipTransformUpdateMessage();
            received.fromBytes(Unpooled.wrappedBuffer(sentBytes));
            ByteBuf again = Unpooled.buffer();
            received.toBytes(again);
            byte[] reEncoded = bytesOf(again);
            if (!Arrays.equals(sentBytes, reEncoded)) {
                misread.add("packet " + packet + " (" + sentBytes.length + " bytes) re-encodes to "
                        + reEncoded.length + " bytes, first differing at " + firstDifference(sentBytes, reEncoded));
            }

            int axis = packet % 6;
            int craft = (packet / 6) % CRAFT_PER_PACKET;
            List<double[]> changed = new ArrayList<>();
            for (double[] six : motions) {
                changed.add(six.clone());
            }
            double before = changed.get(craft)[axis];
            changed.get(craft)[axis] = before == 0d ? 1d : -before;
            perturbedAxis[axis]++;
            if (Arrays.equals(sentBytes, encoded(packet, ids, poses, boxes, changed))) {
                notCarried.add("packet " + packet + ", craft " + craft + ", motion number " + axis + " ("
                        + before + " -> " + changed.get(craft)[axis] + ")");
            }
        }

        // The draw put zeros among the numbers (a zero is what an unbuilt physics record sends), and each
        // of the six numbers was changed in some packet. Several craft share every packet by construction,
        // so a pairing has neighbours to land on.
        requireArranged("the draw produced no zero component; the sweep never sent a craft at rest on an axis",
                zeros > 0);
        for (int k = 0; k < 6; k++) {
            requireArranged("motion number " + k + " was never changed", perturbedAxis[k] > 0);
        }

        assertTrue("DECKSYNC-3: a craft's motion did not arrive as sent, with its own pose, in " + misread.size()
                + " of " + PACKETS + " packets:\n" + String.join("\n",
                misread.subList(0, Math.min(misread.size(), 8))), misread.isEmpty());
        assertTrue("DECKSYNC-3 carried: changing one number of a craft's motion did not change what is sent, in "
                + notCarried.size() + " of " + PACKETS + " packets:\n" + String.join("\n",
                notCarried.subList(0, Math.min(notCarried.size(), 8))), notCarried.isEmpty());
    }

    /** The bytes the production writer sends for these craft, in this order. */
    private static byte[] encoded(int dimension, List<UUID> ids, List<ShipTransform> poses, List<AxisAlignedBB> boxes,
                                  List<double[]> motions) {
        ShipTransformUpdateMessage sent = new ShipTransformUpdateMessage();
        sent.setDimensionID(dimension);
        for (int i = 0; i < ids.size(); i++) {
            double[] six = motions.get(i);
            sent.addData(ids.get(i), poses.get(i), boxes.get(i), new Vector3d(six[0], six[1], six[2]),
                    new Vector3d(six[3], six[4], six[5]));
        }
        ByteBuf wire = Unpooled.buffer();
        sent.toBytes(wire);
        return bytesOf(wire);
    }

    private static byte[] bytesOf(ByteBuf buf) {
        byte[] bytes = new byte[buf.readableBytes()];
        buf.getBytes(buf.readerIndex(), bytes);
        return bytes;
    }

    private static int firstDifference(byte[] a, byte[] b) {
        int n = Math.min(a.length, b.length);
        for (int i = 0; i < n; i++) {
            if (a[i] != b[i]) {
                return i;
            }
        }
        return n;
    }

    /** One component: a tenth of the time zero, otherwise either sign over nine decades. */
    private static double draw(Random rnd) {
        if (rnd.nextInt(10) == 0) {
            return 0d;
        }
        double magnitude = Math.pow(10d, -4d + rnd.nextDouble() * 9d);
        return rnd.nextBoolean() ? magnitude : -magnitude;
    }
}
