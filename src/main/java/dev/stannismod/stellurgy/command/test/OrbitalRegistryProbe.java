package dev.stannismod.stellurgy.command.test;

import com.google.gson.Gson;
import dev.stannismod.stellurgy.api.satellite.SatelliteBase;
import dev.stannismod.stellurgy.dimension.DimensionProperties;
import dev.stannismod.stellurgy.item.ItemOreScanner;
import dev.stannismod.stellurgy.item.ItemSatelliteIdentificationChip;
import dev.stannismod.stellurgy.item.ItemStationChip;
import dev.stannismod.stellurgy.stations.SpaceObjectManager;
import dev.stannismod.stellurgy.stations.SpaceStationObject;
import dev.stannismod.stellurgy.tile.TileOrbitalRegistry;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.Constants;
import net.minecraftforge.fml.relauncher.Side;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The registry's public inventory and packet entries; selections come from its actual writer. */
public final class OrbitalRegistryProbe {
    private OrbitalRegistryProbe() {}

    public static void handle(MinecraftServer server, ICommandSender sender, String[] args, EntityPlayerMP headless) {
        if (args.length == 2 && "create-pending".equals(args[0])) {
            SpaceStationObject station = new SpaceStationObject();
            SpaceObjectManager.getSpaceManager().registerSpaceObject(station, Integer.parseInt(args[1]));
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("ok", true); result.put("id", station.getId()); result.put("parent", station.getOrbitingPlanetId());
            send(sender, result);
            return;
        }
        if (args.length == 3 && "forget-satellite".equals(args[0])) {
            DimensionProperties properties = dev.stannismod.stellurgy.dimension.DimensionManager.getInstance()
                    .getDimensionProperties(Integer.parseInt(args[1]));
            if (properties == null) throw new IllegalArgumentException("No satellite host body");
            SatelliteBase removed = properties.removeSatellite(Long.parseLong(args[2]));
            Map<String, Object> result = new LinkedHashMap<>(); result.put("ok", true); result.put("removed", removed != null);
            send(sender, result);
            return;
        }
        if (args.length < 5) throw new IllegalArgumentException("Registry verb needs dimension and block position");
        WorldServer world = server.getWorld(Integer.parseInt(args[1]));
        if (world == null) throw new IllegalArgumentException("Registry world is not loaded");
        BlockPos pos = new BlockPos(Integer.parseInt(args[2]), Integer.parseInt(args[3]), Integer.parseInt(args[4]));
        if (!(world.getTileEntity(pos) instanceof TileOrbitalRegistry)) throw new IllegalArgumentException("No orbital registry at " + pos);
        TileOrbitalRegistry registry = (TileOrbitalRegistry) world.getTileEntity(pos);
        if ("state".equals(args[0]) && args.length == 5) {
            Map<String, Object> result = snapshot(registry);
            result.put("headlessActor", headless == null ? null : headless.getName());
            send(sender, result); return;
        }
        if ("slot".equals(args[0]) && args.length == 8) {
            int slot = Integer.parseInt(args[5]), count = Integer.parseInt(args[7]);
            if (slot < 0 || slot >= registry.getSizeInventory() || count < 0) throw new IllegalArgumentException("Invalid registry slot or count");
            Item item = Item.getByNameOrId(args[6]);
            if (item == null) throw new IllegalArgumentException("Unknown registry fixture item " + args[6]);
            registry.setInventorySlotContents(slot, count == 0 ? ItemStack.EMPTY : new ItemStack(item, count));
            registry.markDirty();
            world.notifyBlockUpdate(pos, world.getBlockState(pos), world.getBlockState(pos), 3);
            send(sender, snapshot(registry)); return;
        }
        if ("packet".equals(args[0]) && args.length >= 7) {
            EntityPlayerMP actor = server.getPlayerList().getPlayerByUsername(args[5]);
            if (actor == null && headless != null && args[5].equals(headless.getName())) actor = headless;
            if (actor == null) throw new IllegalArgumentException("No registry packet actor " + args[5]);
            NBTTagCompound payload = new NBTTagCompound();
            int packet;
            switch (args[6]) {
                case "write": packet = protocol("NET_BUTTON_WRITE_CHIP"); break;
                case "scan": packet = protocol("NET_BUTTON_SCAN"); break;
                case "tab":
                    packet = protocol("NET_TAB_SWITCH");
                    if (args.length != 8) throw new IllegalArgumentException("Tab packet needs its tab index");
                    payload.setShort("tab", Short.parseShort(args[7])); break;
                case "satellite":
                    packet = protocol("NET_BUTTON_SELECT_SAT");
                    if (args.length != 8) throw new IllegalArgumentException("Satellite packet needs its button id");
                    payload.setShort("buttonSat", Short.parseShort(args[7])); break;
                case "station":
                    packet = protocol("NET_BUTTON_SELECT_STAT");
                    if (args.length != 8) throw new IllegalArgumentException("Station packet needs its button id");
                    payload.setShort("buttonStation", Short.parseShort(args[7])); break;
                default: throw new IllegalArgumentException("Unknown registry packet operation " + args[6]);
            }
            String failure = "";
            try { registry.useNetworkData(actor, Side.SERVER, (byte) packet, payload); }
            catch (RuntimeException exception) { failure = exception.getClass().getName(); }
            Map<String, Object> result = snapshot(registry);
            result.put("callReturned", failure.isEmpty()); result.put("failure", failure);
            send(sender, result); return;
        }
        throw new IllegalArgumentException("Unknown orbital registry operation");
    }

    /** Constants stay owned by the tile; a missing declaration is an instrument error. */
    public static int protocol(String name) {
        try {
            Field field = TileOrbitalRegistry.class.getDeclaredField(name);
            field.setAccessible(true);
            return ((Number) field.get(null)).intValue();
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Registry protocol field is unavailable: " + name, exception);
        }
    }

    public static Map<String, Object> snapshot(TileOrbitalRegistry registry) {
        NBTTagCompound saved = registry.writeToNBT(new NBTTagCompound());
        if (!saved.hasKey("satCache", Constants.NBT.TAG_LIST) || !saved.hasKey("stationCache", Constants.NBT.TAG_LIST))
            throw new IllegalStateException("Registry writer omitted its selection caches");
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true); result.put("remote", registry.getWorld().isRemote);
        result.put("inputSlot", protocol("SLOT_CHIP_IN")); result.put("outputSlot", protocol("SLOT_CHIP_OUT"));
        result.put("input", stack(registry.getStackInSlot(protocol("SLOT_CHIP_IN"))));
        result.put("output", stack(registry.getStackInSlot(protocol("SLOT_CHIP_OUT"))));
        result.put("selectedSatellite", saved.getLong("selectedSatId"));
        result.put("selectedStation", saved.getInteger("selectedStationId"));
        List<Map<String, Object>> satellites = new ArrayList<>();
        NBTTagList rows = saved.getTagList("satCache", Constants.NBT.TAG_COMPOUND);
        for (int n = 0; n < rows.tagCount(); n++) {
            NBTTagCompound row = rows.getCompoundTagAt(n);
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("id", row.getLong("id")); entry.put("button", protocol("SAT_LIST_OFFSET") + n);
            entry.put("type", row.getString("registryKey")); satellites.add(entry);
        }
        result.put("satellites", satellites);
        List<Map<String, Object>> stations = new ArrayList<>();
        rows = saved.getTagList("stationCache", Constants.NBT.TAG_COMPOUND);
        for (int n = 0; n < rows.tagCount(); n++) {
            NBTTagCompound row = rows.getCompoundTagAt(n);
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("id", row.getInteger("id")); entry.put("button", protocol("STATION_LIST_OFFSET") + n);
            entry.put("parent", row.getInteger("orbitingBodyId")); stations.add(entry);
        }
        result.put("stations", stations);
        return result;
    }

    private static Map<String, Object> stack(ItemStack stack) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("empty", stack.isEmpty()); result.put("count", stack.getCount());
        result.put("item", stack.isEmpty() ? null : stack.getItem().getRegistryName().toString());
        result.put("tag", stack.hasTagCompound() ? stack.getTagCompound().toString() : null);
        if (!stack.isEmpty() && stack.getItem() instanceof ItemStationChip) result.put("station", ItemStationChip.getUUID(stack));
        if (!stack.isEmpty() && stack.getItem() instanceof ItemOreScanner) {
            result.put("satellite", ((ItemOreScanner) stack.getItem()).getSatelliteID(stack));
        } else if (!stack.isEmpty() && stack.getItem() instanceof ItemSatelliteIdentificationChip) {
            SatelliteBase satellite = ItemSatelliteIdentificationChip.getSatellite(stack);
            if (satellite != null) result.put("satellite", satellite.getId());
        }
        return result;
    }

    private static void send(ICommandSender sender, Map<String, Object> value) {
        sender.sendMessage(new TextComponentString(new Gson().toJson(value)));
    }
}
