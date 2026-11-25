package dev.stannismod.stellurgy.test.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.api.SatelliteRegistry;
import dev.stannismod.stellurgy.api.satellite.SatelliteProperties;
import dev.stannismod.stellurgy.tile.satellite.TileSatelliteBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;

/** Read-only access to actual received input/output stacks and their production tooltips. */
public final class SatelliteBuilderView {
    private SatelliteBuilderView() { }

    public static String output(int x, int y, int z) {
        Minecraft client = Minecraft.getMinecraft();
        TileEntity tile = client.world == null ? null : client.world.getTileEntity(new BlockPos(x, y, z));
        JsonObject answer = new JsonObject();
        if (!(tile instanceof TileSatelliteBuilder)) {
            answer.addProperty("present", false);
            return answer.toString();
        }
        return inspected(((TileSatelliteBuilder) tile).getStackInSlot(7));
    }

    public static String supplied(int x, int y, int z) {
        Minecraft client = Minecraft.getMinecraft();
        TileEntity tile = client.world == null ? null : client.world.getTileEntity(new BlockPos(x, y, z));
        ItemStack received = ItemStack.EMPTY;
        if (tile instanceof TileSatelliteBuilder) {
            java.util.Optional<net.minecraft.nbt.NBTTagCompound> frame = ((TileSatelliteBuilder) tile).preparationSnapshot();
            if (frame.isPresent() && frame.get().hasKey("chassis")) received = new ItemStack(frame.get().getCompoundTag("chassis"));
        }
        return inspected(received);
    }

    private static String inspected(ItemStack output) {
        Minecraft client = Minecraft.getMinecraft();
        JsonObject answer = new JsonObject();
        answer.addProperty("present", !output.isEmpty());
        if (!output.isEmpty()) {
            answer.addProperty("id", SatelliteRegistry.getSatelliteId(output));
            SatelliteProperties properties = SatelliteRegistry.getSatelliteProperties(output);
            if (properties != null) {
                answer.addProperty("id", properties.getId());
                answer.addProperty("mass", properties.getWeight());
            }
            JsonArray lines = new JsonArray();
            for (String line : output.getTooltip(client.player, ITooltipFlag.TooltipFlags.NORMAL)) lines.add(line);
            answer.add("tooltip", lines);
            answer.addProperty("unassembledLabel", I18n.format("msg.itemsatellite.unassembled"));
            answer.addProperty("weightLabel", I18n.format("msg.itemsatellite.weight"));
        }
        return answer.toString();
    }
}
