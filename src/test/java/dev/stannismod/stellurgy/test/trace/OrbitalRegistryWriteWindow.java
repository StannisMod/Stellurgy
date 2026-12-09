package dev.stannismod.stellurgy.test.trace;

/** A real client tile owned by this fixture, with raw persisted selection and public inventory input. */
public final class OrbitalRegistryWriteWindow implements TraceWindow {
    private final dev.stannismod.stellurgy.tile.TileOrbitalRegistry registry;

    private OrbitalRegistryWriteWindow(long satellite) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getMinecraft();
        if (mc.world == null || mc.player == null) throw new IllegalStateException("No live client world");
        if (dev.stannismod.stellurgy.dimension.DimensionManager.getInstance().getSatellite(satellite) == null)
            throw new IllegalStateException("The selected satellite has not reached the client: " + satellite);
        registry = new dev.stannismod.stellurgy.tile.TileOrbitalRegistry();
        registry.setWorld(mc.world);
        registry.setPos(mc.player.getPosition());
        net.minecraft.nbt.NBTTagCompound raw = registry.writeToNBT(new net.minecraft.nbt.NBTTagCompound());
        raw.setLong("selectedSatId", satellite);
        registry.readFromNBT(raw);
        registry.setInventorySlotContents(dev.stannismod.stellurgy.command.test.OrbitalRegistryProbe.protocol("SLOT_CHIP_IN"),
                new net.minecraft.item.ItemStack(dev.stannismod.stellurgy.api.StellurgyItems.itemSatelliteIdChip));
    }

    public static int openSatellite(int highIdBits, int lowIdBits) {
        long satellite = ((long) highIdBits << 32) | (lowIdBits & 0xffffffffL);
        return SideTrace.client().open(new OrbitalRegistryWriteWindow(satellite));
    }

    public static int write(int handle) {
        dev.stannismod.stellurgy.tile.TileOrbitalRegistry registry = SideTrace.client()
                .window(handle, OrbitalRegistryWriteWindow.class).registry;
        java.util.Map<String, Object> before = dev.stannismod.stellurgy.command.test.OrbitalRegistryProbe.snapshot(registry);
        String failure = "";
        try {
            registry.useNetworkData(net.minecraft.client.Minecraft.getMinecraft().player,
                    net.minecraftforge.fml.relauncher.Side.CLIENT,
                    (byte) dev.stannismod.stellurgy.command.test.OrbitalRegistryProbe.protocol("NET_BUTTON_WRITE_CHIP"),
                    new net.minecraft.nbt.NBTTagCompound());
        } catch (RuntimeException exception) { failure = exception.getClass().getName(); }
        com.google.gson.JsonObject record = new com.google.gson.JsonObject();
        record.addProperty("handle", handle);
        record.add("before", new com.google.gson.Gson().toJsonTree(before));
        record.add("after", new com.google.gson.Gson().toJsonTree(
                dev.stannismod.stellurgy.command.test.OrbitalRegistryProbe.snapshot(registry)));
        record.addProperty("callReturned", failure.isEmpty());
        record.addProperty("failure", failure);
        String body = record.toString();
        TestTrace.recordHere("client_registry_write_returned", body.substring(1, body.length() - 1));
        return 1;
    }

    public static int close(int handle) {
        SideTrace.client().close(handle, OrbitalRegistryWriteWindow.class);
        return 1;
    }
}
