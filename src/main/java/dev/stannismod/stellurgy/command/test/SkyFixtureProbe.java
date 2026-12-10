package dev.stannismod.stellurgy.command.test;

/** Reads a live navigation console and releases only the POIs owned by a sky fixture. */
public final class SkyFixtureProbe {
    private SkyFixtureProbe() {}

    public static void handle(net.minecraft.server.MinecraftServer server,
                              net.minecraft.command.ICommandSender sender, String[] args) {
        java.util.Map<String, Object> result = new java.util.LinkedHashMap<>();
        if (args.length == 1 && "world-ids".equals(args[0])) {
            if (dev.stannismod.stellurgy.Stellurgy.spaceSubsystem() == null)
                throw new IllegalStateException("No live space subsystem");
            int hyperspace = dev.stannismod.stellurgy.Stellurgy.serverState().hyperspace.dimId();
            if (hyperspace == Integer.MIN_VALUE) throw new IllegalStateException("Hyperspace is not registered");
            result.put("hyperspaceDimId", hyperspace);
        } else if (args.length == 3 && "remove-boat".equals(args[0])) {
            net.minecraft.world.WorldServer world = server.getWorld(Integer.parseInt(args[1]));
            if (world == null) throw new IllegalArgumentException("No boat world");
            net.minecraft.entity.Entity entity = world.getEntityByID(Integer.parseInt(args[2]));
            if (entity != null && !(entity instanceof net.minecraft.entity.item.EntityBoat))
                throw new IllegalArgumentException("The fixture entity is not a boat");
            if (entity != null) entity.setDead();
            result.put("removed", entity != null);
        } else if (args.length == 4 && "clear-pois".equals(args[0])) {
            dev.stannismod.stellurgy.universe.UniverseRegistry registry =
                    dev.stannismod.stellurgy.universe.UniverseRegistry.get(server);
            if (registry == null) throw new IllegalStateException("No universe registry for sky fixture cleanup");
            result.put("removed", registry.removePois(dev.stannismod.stellurgy.space.GalacticCoord.ofSectorLocal(
                    Long.parseLong(args[1]), Long.parseLong(args[2]), Long.parseLong(args[3]), 0L, 0L, 0L)));
        } else if (args.length == 5 && "console".equals(args[0])) {
            net.minecraft.world.WorldServer world = server.getWorld(Integer.parseInt(args[1]));
            if (world == null) throw new IllegalArgumentException("No console world");
            net.minecraft.util.math.BlockPos pos = new net.minecraft.util.math.BlockPos(
                    Integer.parseInt(args[2]), Integer.parseInt(args[3]), Integer.parseInt(args[4]));
            net.minecraft.tileentity.TileEntity tile = world.getTileEntity(pos);
            if (!(tile instanceof dev.stannismod.stellurgy.tile.TileNavigationComputer))
                throw new IllegalArgumentException("No navigation console at " + pos);
            dev.stannismod.stellurgy.tile.TileNavigationComputer console =
                    (dev.stannismod.stellurgy.tile.TileNavigationComputer) tile;
            net.minecraft.nbt.NBTTagCompound saved = console.writeToNBT(new net.minecraft.nbt.NBTTagCompound());
            if (!saved.hasKey("navSkyLabels", net.minecraftforge.common.util.Constants.NBT.TAG_BYTE))
                throw new IllegalStateException("The console writer omitted its sky-label flag");
            result.put("enabled", console.skyLabelsEnabled());
            result.put("persisted", saved.getBoolean("navSkyLabels"));
        } else {
            throw new IllegalArgumentException("Unknown sky fixture operation");
        }
        result.put("ok", true);
        sender.sendMessage(new net.minecraft.util.text.TextComponentString(new com.google.gson.Gson().toJson(result)));
    }
}
