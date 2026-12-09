package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.network.PacketSystemBodiesSync;
import dev.stannismod.stellurgy.network.PacketSystemBodiesSync.RenderBody;
import org.junit.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * {@link PacketSystemBodiesSync}'s own decisions about the per-slot-dim render body payload. No MC
 * server/client boot &mdash; {@code executeClient} is never called (it is {@code @SideOnly(Side.CLIENT)} and
 * touches client statics).
 */
public class PacketSystemBodiesSyncTest {

    @dev.stannismod.stellurgy.test.contract.Pins("CON-C14-19")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "PacketSystemBodiesSync#write",
            at = "buffer.writeFloat(n.opacity);", replacedBy = "buffer.writeFloat(n.opacity); buffer.writeLong(123L);",
            fails = "the cloud wire carries only its declared direction and appearance fields", on = "2026-12-07")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "PacketSystemBodiesSync#write",
            at = "buffer.writeFloat(n.dirX);", replacedBy = "buffer.writeFloat(n.dirZ);",
            fails = "the cloud codec preserves the independently specified direction size appearance and thickness", on = "2026-12-07")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "PacketSystemBodiesSync#readClient",
            at = "new RenderNebula(dirX, dirY, dirZ, angularRadius, appearanceOrdinal, opacity)",
            replacedBy = "new RenderNebula(dirZ, dirY, dirX, angularRadius, appearanceOrdinal, opacity)",
            fails = "the cloud codec preserves the independently specified direction size appearance and thickness", on = "2026-12-07")
    @Test
    public void cloudsHaveTheDeclaredWireShapeWithoutAnAddress() {
        PacketSystemBodiesSync.RenderNebula cloud = new PacketSystemBodiesSync.RenderNebula(0.6F, 0F, 0.8F,
                0.25F, dev.stannismod.stellurgy.universe.Nebula.Appearance.REFLECTION.ordinal(), 0.75F);
        Map<Integer, List<PacketSystemBodiesSync.RenderNebula>> skies = new LinkedHashMap<>();
        skies.put(37, java.util.Collections.singletonList(cloud));
        io.netty.buffer.ByteBuf bytes = io.netty.buffer.Unpooled.buffer();
        try {
            PacketSystemBodiesSync.forDims(java.util.Collections.emptyMap(), skies).write(bytes);
            // C2's cloud section: four header ints, then five floats and the appearance int.
            assertEquals("the cloud wire carries only its declared direction and appearance fields",
                    5 * Integer.BYTES + 5 * Float.BYTES, bytes.readableBytes());
            io.netty.buffer.ByteBuf independent = bytes.duplicate();
            java.util.List<Number> actual = java.util.Arrays.asList(independent.readInt(), independent.readInt(),
                    independent.readInt(), independent.readInt(), independent.readFloat(), independent.readFloat(),
                    independent.readFloat(), independent.readFloat(), independent.readInt(), independent.readFloat());
            java.util.List<Number> expected = java.util.Arrays.asList(0, 1, 37, 1, 0.6F, 0F, 0.8F, 0.25F,
                    dev.stannismod.stellurgy.universe.Nebula.Appearance.REFLECTION.ordinal(), 0.75F);
            PacketSystemBodiesSync decoded = new PacketSystemBodiesSync();
            decoded.readClient(bytes);
            PacketSystemBodiesSync.RenderNebula read = decoded.nebulaPayload().get(37).get(0);
            assertTrue("the cloud codec preserves the independently specified direction size appearance and thickness",
                    expected.equals(actual) && read.dirX == cloud.dirX && read.dirY == cloud.dirY && read.dirZ == cloud.dirZ
                    && read.angularRadius == cloud.angularRadius && read.appearanceOrdinal == cloud.appearanceOrdinal
                    && read.opacity == cloud.opacity && !bytes.isReadable());
        } finally { bytes.release(); }
    }

    @dev.stannismod.stellurgy.test.contract.Pins("CON-C14-19")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "PacketSystemBodiesSync#forDims(Map,Map)",
            at = "p.nebulaeByDim.put(e.getKey(), clouds);", replacedBy = "if (!clouds.isEmpty()) p.nebulaeByDim.put(e.getKey(), clouds);",
            fails = "a present-empty cloud entry survives both the declared wire and its native reader", on = "2026-12-07")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "PacketSystemBodiesSync#readClient",
            at = "decodedClouds.put(slotDimId, clouds);", replacedBy = "if (!clouds.isEmpty()) decodedClouds.put(slotDimId, clouds);",
            fails = "a present-empty cloud entry survives both the declared wire and its native reader", on = "2026-12-07")
    @Test
    public void presentEmptyEntriesSurviveTheCloudCodec() {
        Map<Integer, List<PacketSystemBodiesSync.RenderNebula>> skies = new LinkedHashMap<>();
        PacketSystemBodiesSync decoded = new PacketSystemBodiesSync();
        boolean correct = true;
        for (boolean empty : new boolean[]{false, true, false}) {
            skies.put(37, empty ? java.util.Collections.emptyList() : java.util.Collections.singletonList(
                    new PacketSystemBodiesSync.RenderNebula(0F, 1F, 0F, 0.25F, 0, 0.5F)));
            io.netty.buffer.ByteBuf bytes = io.netty.buffer.Unpooled.buffer();
            try {
                PacketSystemBodiesSync.forDims(java.util.Collections.emptyMap(), skies).write(bytes);
                int length = empty ? 4 * Integer.BYTES : 5 * Integer.BYTES + 5 * Float.BYTES;
                correct &= bytes.readableBytes() == length;
                if (bytes.readableBytes() == length) {
                    io.netty.buffer.ByteBuf independent = bytes.duplicate();
                    correct &= java.util.Arrays.asList(0, 1, 37, empty ? 0 : 1).equals(java.util.Arrays.asList(
                            independent.readInt(), independent.readInt(), independent.readInt(), independent.readInt()));
                }
                decoded.readClient(bytes);
                correct &= !bytes.isReadable() && decoded.nebulaPayload().containsKey(37)
                        && decoded.nebulaPayload().get(37).size() == (empty ? 0 : 1);
            } finally { bytes.release(); }
        }
        assertTrue("a present-empty cloud entry survives both the declared wire and its native reader", correct);
    }

    @dev.stannismod.stellurgy.test.contract.Pins("CON-C14-19")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "BoundarySky#isDark",
            at = "cloud.appearanceOrdinal == Nebula.Appearance.DARK.ordinal()",
            replacedBy = "cloud.appearanceOrdinal != Nebula.Appearance.DARK.ordinal()",
            fails = "only dark clouds hide the starfield", on = "2026-12-07")
    @Test
    public void onlyDarkCloudsAreClassifiedToHideStars() throws Exception {
        java.lang.reflect.Method classifier = dev.stannismod.stellurgy.client.render.planet.BoundarySky.class
                .getDeclaredMethod("isDark", PacketSystemBodiesSync.RenderNebula.class);
        classifier.setAccessible(true);
        java.util.List<Boolean> expected = new java.util.ArrayList<>(), actual = new java.util.ArrayList<>();
        for (dev.stannismod.stellurgy.universe.Nebula.Appearance appearance
                : dev.stannismod.stellurgy.universe.Nebula.Appearance.values()) {
            expected.add(appearance == dev.stannismod.stellurgy.universe.Nebula.Appearance.DARK);
            actual.add((Boolean) classifier.invoke(null, new PacketSystemBodiesSync.RenderNebula(0F, 1F, 0F,
                    0.25F, appearance.ordinal(), 0.5F)));
        }
        assertEquals("only dark clouds hide the starfield", expected, actual);
    }

    @Test
    public void dimWithNoBodiesRoundTrip() {
        // A slot dim keyed with an empty body list is a present-but-empty entry, not nothing to send.
        Map<Integer, List<RenderBody>> sent = new LinkedHashMap<>();
        sent.put(9, new ArrayList<RenderBody>());

        PacketSystemBodiesSync packet = PacketSystemBodiesSync.forDims(sent);
        assertFalse("a keyed dim, even empty-listed, is not an empty payload", packet.isEmpty());
    }
}
