package dev.stannismod.stellurgy.command.test;

/** Authors a gas giant and a real rocket hold; only a later world tick plans the mission. */
public final class GasHarvestFixtureProbe {
    private GasHarvestFixtureProbe() {}

    public static void handle(net.minecraft.server.MinecraftServer server,
                              net.minecraft.command.ICommandSender sender, String[] args) throws ReflectiveOperationException {
        com.google.gson.JsonObject result = new com.google.gson.JsonObject();
        dev.stannismod.stellurgy.dimension.DimensionManager galaxy = dev.stannismod.stellurgy.dimension.DimensionManager.getInstance();
        if (args.length == 2 && ("parent".equals(args[0]) || "parent-model-gases".equals(args[0]))) {
            int dimension = Integer.parseInt(args[1]);
            if (galaxy.isDimensionCreated(dimension)) throw new IllegalArgumentException("Fixture body already exists");
            dev.stannismod.stellurgy.dimension.DimensionProperties body = new dev.stannismod.stellurgy.dimension.DimensionProperties(dimension);
            body.setStar(galaxy.getStar(0));
            body.setGasGiant(true);
            dev.stannismod.stellurgy.atmosphere.AirState air = dev.stannismod.stellurgy.atmosphere.AirState.vacuum();
            if ("parent-model-gases".equals(args[0])) {
                for (dev.stannismod.stellurgy.atmosphere.gas.Gas gas : dev.stannismod.stellurgy.atmosphere.gas.GasRegistry.all())
                    air.add(gas, dev.stannismod.stellurgy.atmosphere.AirState.ONE_ATM, body.getAverageTemp());
            } else {
                air.add(dev.stannismod.stellurgy.atmosphere.gas.GasRegistry.HYDROGEN, dev.stannismod.stellurgy.atmosphere.AirState.ONE_ATM, body.getAverageTemp());
                air.add(dev.stannismod.stellurgy.atmosphere.gas.GasRegistry.NITROGEN, dev.stannismod.stellurgy.atmosphere.AirState.ONE_ATM / 4, body.getAverageTemp());
            }
            body.authorAtmosphere(air);
            if (!galaxy.registerDim(body, false)) throw new IllegalStateException("Fixture registration refused");
            result.addProperty("bodyDim", dimension);
            result.addProperty("spaceDim", dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig().spaceDimId);
        } else if (args.length == 2 && "site".equals(args[0])) {
            dev.stannismod.stellurgy.api.stations.ISpaceObject station = dev.stannismod.stellurgy.stations.SpaceObjectManager.getSpaceManager().getSpaceStation(Integer.parseInt(args[1]));
            if (station == null || station.getSpawnLocation() == null) throw new IllegalArgumentException("No located fixture station");
            dev.stannismod.stellurgy.libvulpes.util.HashedBlockPosition spawn = station.getSpawnLocation();
            result.addProperty("dim", dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig().spaceDimId);
            // The subject starts at the departure boundary; the launch location is its historical input.
            result.addProperty("cameraX", spawn.x + 129.5D); result.addProperty("cameraY", spawn.y + 8.0D); result.addProperty("cameraZ", spawn.z + 0.5D);
        } else if (args.length == 2 && "prepare-menu".equals(args[0])) {
            dev.stannismod.stellurgy.api.stations.ISpaceObject station = dev.stannismod.stellurgy.stations.SpaceObjectManager.getSpaceManager().getSpaceStation(Integer.parseInt(args[1]));
            if (station == null || station.getSpawnLocation() == null) throw new IllegalArgumentException("No located fixture station");
            int dimension = dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig().spaceDimId;
            net.minecraft.world.WorldServer world = server.getWorld(dimension);
            if (world == null) throw new IllegalStateException("Load the station world before spawning its menu fixture");
            dev.stannismod.stellurgy.libvulpes.util.HashedBlockPosition spawn = station.getSpawnLocation();
            net.minecraft.util.math.BlockPos source = new net.minecraft.util.math.BlockPos(spawn.x + 8, 240, spawn.z + 8);
            net.minecraft.util.math.BlockPos floor = new net.minecraft.util.math.BlockPos(spawn.x, spawn.y - 1, spawn.z - 2);
            world.getChunkProvider().provideChunk(floor.getX() >> 4, floor.getZ() >> 4);
            if (!world.isAirBlock(floor)) throw new IllegalStateException("Menu fixture floor must be empty");
            world.getChunkProvider().provideChunk(source.getX() >> 4, source.getZ() >> 4);
            for (int y = 0; y < 3; y++) if (!world.isAirBlock(source.up(y))) throw new IllegalStateException("Menu fixture source must be empty");
            dev.stannismod.stellurgy.util.StorageChunk hold;
            try {
                for (int y = 0; y < 3; y++) world.setBlockState(source.up(y), net.minecraft.init.Blocks.STONE.getDefaultState(), 3);
                hold = dev.stannismod.stellurgy.util.StorageChunk.copyWorldBB(world,
                        new net.minecraft.util.math.AxisAlignedBB(source, source.up(2)));
            } finally {
                for (int y = 0; y < 3; y++) world.setBlockToAir(source.up(y));
            }
            dev.stannismod.stellurgy.entity.EntityStationDeployedRocket rocket = new dev.stannismod.stellurgy.entity.EntityStationDeployedRocket(
                    world, hold, new dev.stannismod.stellurgy.api.StatsRocket(), spawn.x + 0.5D, spawn.y, spawn.z + 0.5D);
            rocket.forwardDirection = net.minecraft.util.EnumFacing.EAST;
            if (!world.spawnEntity(rocket)) throw new IllegalStateException("Menu fixture spawn refused");
            world.setBlockState(floor, net.minecraft.init.Blocks.STONE.getDefaultState(), 3);
            result.addProperty("rocketId", rocket.getEntityId()); result.addProperty("dim", dimension);
            result.addProperty("cameraX", rocket.posX); result.addProperty("cameraY", rocket.posY); result.addProperty("cameraZ", rocket.posZ - 2.0D);
            result.addProperty("bodyDim", station.getOrbitingPlanetId());
        } else if (args.length == 5 && "prepare".equals(args[0])) {
            int stationId = Integer.parseInt(args[1]);
            dev.stannismod.stellurgy.api.stations.ISpaceObject station = dev.stannismod.stellurgy.stations.SpaceObjectManager.getSpaceManager().getSpaceStation(stationId);
            if (station == null) throw new IllegalArgumentException("No fixture station");
            dev.stannismod.stellurgy.dimension.DimensionProperties body = galaxy.getDimensionPropertiesOrNull(station.getOrbitingPlanetId());
            if (body == null || !body.isGasGiant()) throw new IllegalArgumentException("Station must orbit a gas giant");
            java.util.List<dev.stannismod.stellurgy.atmosphere.gas.Gas> offered = body.getHarvestableGases();
            int selected = -1;
            for (int i = 0; i < offered.size(); i++) if (offered.get(i).name().equals(args[2])) selected = i;
            if (selected < 0 || offered.size() < 2) throw new IllegalArgumentException("The fixture needs its selected and incompatible gases");
            net.minecraftforge.fluids.Fluid chosen = offered.get(selected).fluid();
            net.minecraftforge.fluids.Fluid other = offered.get(selected == 0 ? 1 : 0).fluid();
            if (chosen == null || other == null) throw new IllegalStateException("Fixture gas fluids are not registered");
            String layout = args[3];
            if (!java.util.Arrays.asList("partial", "partial-with-infrastructure", "full", "wrong", "cap", "empty").contains(layout))
                throw new IllegalArgumentException("Unknown tank layout");
            int count = "cap".equals(layout) ? 8 : "empty".equals(layout) ? 1 : 3;
            int dimension = dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig().spaceDimId;
            if (net.minecraftforge.common.DimensionManager.getWorld(dimension) == null)
                net.minecraftforge.common.DimensionManager.initDimension(dimension);
            net.minecraft.world.WorldServer world = server.getWorld(dimension);
            if (world == null) throw new IllegalStateException("No classic station world");
            dev.stannismod.stellurgy.libvulpes.util.HashedBlockPosition spawn = station.getSpawnLocation();
            int sourceX = spawn.x + 8, sourceY = 240, sourceZ = spawn.z + 8;
            dev.stannismod.stellurgy.util.StorageChunk hold;
            int placed = 0;
            try {
                for (int i = 0; i < count; i++) {
                    net.minecraft.util.math.BlockPos pos = new net.minecraft.util.math.BlockPos(sourceX + i, sourceY, sourceZ);
                    world.getChunkProvider().provideChunk(pos.getX() >> 4, pos.getZ() >> 4);
                    if (!world.isAirBlock(pos)) throw new IllegalStateException("Fixture source must be empty");
                    world.setBlockState(pos, dev.stannismod.stellurgy.libvulpes.api.LibVulpesBlocks.blockHatch.getStateFromMeta(2), 3);
                    placed++;
                    dev.stannismod.stellurgy.libvulpes.tile.multiblock.hatch.TileFluidHatch tank =
                            (dev.stannismod.stellurgy.libvulpes.tile.multiblock.hatch.TileFluidHatch) world.getTileEntity(pos);
                    int capacity = tank.getFluidTank().getCapacity();
                    int amount = "full".equals(layout) || "wrong".equals(layout) ? capacity
                            : ("partial".equals(layout) || "partial-with-infrastructure".equals(layout)) ? (i == 0 ? capacity / 2 : capacity) : 0;
                    net.minecraftforge.fluids.Fluid fluid = "wrong".equals(layout) || (("partial".equals(layout) || "partial-with-infrastructure".equals(layout)) && i == 1) ? other : chosen;
                    if (amount > 0 && tank.fill(new net.minecraftforge.fluids.FluidStack(fluid, amount), true) != amount)
                        throw new IllegalStateException("Fixture tank refused its initial contents");
                }
                hold = dev.stannismod.stellurgy.util.StorageChunk.copyWorldBB(world,
                        new net.minecraft.util.math.AxisAlignedBB(sourceX, sourceY, sourceZ, sourceX + count - 1, sourceY, sourceZ));
            } finally {
                for (int i = 0; i < placed; i++) world.setBlockToAir(new net.minecraft.util.math.BlockPos(sourceX + i, sourceY, sourceZ));
            }
            if (hold.getFluidTiles().size() != count) throw new IllegalStateException("Copied hold lost its real fluid hatches");
            int totalCapacity = 0;
            com.google.gson.JsonArray tanks = new com.google.gson.JsonArray();
            for (net.minecraft.tileentity.TileEntity tile : hold.getFluidTiles()) {
                net.minecraftforge.fluids.FluidTank tank = ((dev.stannismod.stellurgy.libvulpes.tile.multiblock.hatch.TileFluidHatch) tile).getFluidTank();
                totalCapacity += tank.getCapacity();
                com.google.gson.JsonObject raw = new com.google.gson.JsonObject();
                raw.addProperty("capacityMb", tank.getCapacity()); raw.addProperty("amountMb", tank.getFluidAmount());
                raw.addProperty("fluid", tank.getFluid() == null ? "none" : tank.getFluid().getFluid().getName());
                tanks.add(raw);
            }
            dev.stannismod.stellurgy.api.StatsRocket stats = new dev.stannismod.stellurgy.api.StatsRocket();
            stats.setStatTag("liquidCapacity", totalCapacity);
            stats.setStatTag("intakePower", Integer.parseInt(args[4]));
            dev.stannismod.stellurgy.entity.EntityStationDeployedRocket rocket = new dev.stannismod.stellurgy.entity.EntityStationDeployedRocket(
                    world, hold, stats, spawn.x + 0.5D, spawn.y, spawn.z + 0.5D);
            rocket.forwardDirection = net.minecraft.util.EnumFacing.EAST;
            java.lang.reflect.Field gas = dev.stannismod.stellurgy.entity.EntityStationDeployedRocket.class.getDeclaredField("gasId");
            gas.setAccessible(true); gas.setShort(rocket, (short) selected);
            rocket.setPosition(rocket.actualLaunchLocation.x + 129.0D, rocket.actualLaunchLocation.y, rocket.actualLaunchLocation.z);
            int actorChunkX = net.minecraft.util.math.MathHelper.floor(rocket.posX) >> 4;
            int actorChunkZ = net.minecraft.util.math.MathHelper.floor(rocket.posZ) >> 4;
            // World.updateEntityWithOptionalForce requires a 32-block halo (World.java:2139-2146).
            for (int chunkX = actorChunkX - 2; chunkX <= actorChunkX + 2; chunkX++)
                for (int chunkZ = actorChunkZ - 2; chunkZ <= actorChunkZ + 2; chunkZ++) world.getChunkProvider().provideChunk(chunkX, chunkZ);
            com.google.gson.JsonArray infrastructure = new com.google.gson.JsonArray();
            if ("partial-with-infrastructure".equals(layout)) {
                for (int[] offset : new int[][]{{2, 0, 2}, {3, 1, 4}, {-5, -1, 6}}) {
                    net.minecraft.util.math.BlockPos pos = rocket.getPosition().add(offset[0], offset[1], offset[2]);
                    world.getChunkProvider().provideChunk(pos.getX() >> 4, pos.getZ() >> 4);
                    if (!world.isAirBlock(pos)) throw new IllegalArgumentException("Infrastructure fixture site must be empty");
                    world.setBlockState(pos, dev.stannismod.stellurgy.api.StellurgyBlocks.blockMonitoringStation.getDefaultState(), 3);
                    net.minecraft.tileentity.TileEntity tile = world.getTileEntity(pos);
                    if (!(tile instanceof dev.stannismod.stellurgy.api.IInfrastructure)) throw new IllegalStateException("No real infrastructure tile");
                    rocket.linkInfrastructure((dev.stannismod.stellurgy.api.IInfrastructure) tile);
                    com.google.gson.JsonArray coordinates = new com.google.gson.JsonArray();
                    coordinates.add(pos.getX()); coordinates.add(pos.getY()); coordinates.add(pos.getZ()); infrastructure.add(coordinates);
                }
                if (rocket.getConnectedInfrastructure().size() != 3) throw new IllegalStateException("The authored rocket did not retain its three infrastructure links");
            }
            result.add("infrastructure", infrastructure);
            net.minecraft.entity.player.EntityPlayerMP viewer = server.getPlayerList().getPlayerByUsername("ForgeTestClient");
            if (viewer == null || viewer.dimension != dimension) throw new IllegalStateException("The fixture viewer must be in the launch world");
            int viewerChunkX = net.minecraft.util.math.MathHelper.floor(viewer.posX) >> 4;
            int viewerChunkZ = net.minecraft.util.math.MathHelper.floor(viewer.posZ) >> 4;
            int sourceDistance = Math.max(Math.abs((net.minecraft.util.math.MathHelper.floor(rocket.posX) >> 4) - viewerChunkX),
                    Math.abs((net.minecraft.util.math.MathHelper.floor(rocket.posZ) >> 4) - viewerChunkZ));
            int departureDistance = Math.max(Math.abs((net.minecraft.util.math.MathHelper.floor(rocket.actualLaunchLocation.x + 129.0D) >> 4) - viewerChunkX),
                    Math.abs((net.minecraft.util.math.MathHelper.floor(rocket.actualLaunchLocation.z) >> 4) - viewerChunkZ));
            int horizon = server.getPlayerList().getViewDistance();
            result.addProperty("sourceChunkDistance", sourceDistance); result.addProperty("departureChunkDistance", departureDistance);
            result.addProperty("viewDistanceChunks", horizon);
            if (sourceDistance > horizon || departureDistance > horizon)
                throw new IllegalStateException("The fixture viewer does not hold both the source and departure chunks: " + result);
            if (!world.spawnEntity(rocket)) throw new IllegalStateException("Fixture rocket spawn refused");
            result.addProperty("rocketId", rocket.getEntityId()); result.addProperty("dim", dimension);
            result.addProperty("gas", chosen.getName()); result.addProperty("selectedIndex", selected);
            result.addProperty("bodyDim", body.getId());
            result.addProperty("pressure", body.getAir().partialPressure(offered.get(selected)));
            result.addProperty("liquidCapacityMb", totalCapacity); result.addProperty("intakePower", Integer.parseInt(args[4]));
            result.add("tanks", tanks);
            dev.stannismod.stellurgy.api.StellurgyConfiguration config = dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig();
            result.addProperty("infinite", config.gasHarvestInfinite); result.addProperty("harvestMultiplier", config.gasHarvestAmountMultiplier);
            result.addProperty("missionMultiplier", config.gasCollectionMult);
        } else if (args.length == 2 && "send-irregular-infrastructure".equals(args[0])) {
            final net.minecraft.nbt.NBTTagCompound incoming;
            try {
                incoming = net.minecraft.nbt.JsonToNBT.getTagFromJson(new String(java.util.Base64.getDecoder().decode(args[1]), java.nio.charset.StandardCharsets.UTF_8));
            } catch (net.minecraft.nbt.NBTException e) { throw new IllegalArgumentException("Unreadable recorded native packet", e); }
            net.minecraft.nbt.NBTTagList rows = new net.minecraft.nbt.NBTTagList();
            for (int size = 0; size <= 4; size++) {
                int[] coordinates = new int[size];
                for (int i = 0; i < size; i++) coordinates[i] = size * 10 + i;
                net.minecraft.nbt.NBTTagCompound row = new net.minecraft.nbt.NBTTagCompound();
                row.setIntArray("loc", coordinates); rows.appendTag(row);
            }
            incoming.setTag("infrastructure", rows);
            incoming.setBoolean("stellurgyTestIrregularInfrastructure", true);
            dev.stannismod.stellurgy.api.satellite.SatelliteBase authoredSender = new dev.stannismod.stellurgy.api.satellite.SatelliteBase() {
                @Override public String getInfo(net.minecraft.world.World world) { return "fixture wire input"; }
                @Override public String getName() { return "fixture wire input"; }
                @Override public boolean performAction(net.minecraft.entity.player.EntityPlayer player, net.minecraft.world.World world, net.minecraft.util.math.BlockPos pos) { return false; }
                @Override public double failureChance() { return 0D; }
                @Override public void writeToNBT(net.minecraft.nbt.NBTTagCompound out) { out.merge(incoming.copy()); }
            };
            // Only the transport is invoked: the receiving client's normal factory calls the subject reader.
            dev.stannismod.stellurgy.libvulpes.network.PacketHandler.sendToAll(new dev.stannismod.stellurgy.network.PacketSatellite(authoredSender));
        } else if (args.length == 3 && "send-reused-infrastructure".equals(args[0])) {
            int dimension = Integer.parseInt(args[1]);
            dev.stannismod.stellurgy.dimension.DimensionProperties body = dev.stannismod.stellurgy.dimension.DimensionManager.getInstance().getDimensionProperties(dimension);
            if (!body.getAllSatellites().isEmpty()) throw new IllegalStateException("The fixture body must have no live satellites");
            final net.minecraft.nbt.NBTTagCompound envelope = new net.minecraft.nbt.NBTTagCompound();
            body.writeToNBT(envelope);
            net.minecraft.nbt.NBTTagCompound original;
            try {
                original = net.minecraft.nbt.JsonToNBT.getTagFromJson(new String(java.util.Base64.getDecoder().decode(args[2]), java.nio.charset.StandardCharsets.UTF_8));
            } catch (net.minecraft.nbt.NBTException e) { throw new IllegalArgumentException("Unreadable recorded native packet", e); }
            long id = original.getCompoundTag("properties").getLong("satId");
            if (id < 0L) throw new IllegalArgumentException("The fixture needs a nonnegative native satellite id");
            net.minecraft.nbt.NBTTagCompound replacement = original.copy();
            original.setString("stellurgyTestVariant", "original");
            replacement.setString("stellurgyTestVariant", "replacement");
            net.minecraft.nbt.NBTTagList rows = new net.minecraft.nbt.NBTTagList();
            for (int size = 0; size <= 4; size++) {
                int[] coordinates = new int[size];
                for (int i = 0; i < size; i++) coordinates[i] = size * 10 + i;
                net.minecraft.nbt.NBTTagCompound row = new net.minecraft.nbt.NBTTagCompound();
                row.setIntArray("loc", coordinates); rows.appendTag(row);
            }
            replacement.setTag("infrastructure", rows);
            net.minecraft.nbt.NBTTagCompound satellites = new net.minecraft.nbt.NBTTagCompound();
            satellites.setTag(Long.toString(id), original);
            satellites.setTag("0" + id, replacement);
            envelope.setTag("satallites", satellites);
            envelope.setBoolean("stellurgyTestRepeatedMission", true);
            envelope.setLong("stellurgyTestMissionId", id);
            dev.stannismod.stellurgy.dimension.DimensionProperties senderOnly = new dev.stannismod.stellurgy.dimension.DimensionProperties(dimension) {
                @Override public void writeToNBT(net.minecraft.nbt.NBTTagCompound out) { out.merge(envelope.copy()); }
            };
            // Both accepted decimal keys reach the same mission in the real dimension reader, in either map order.
            dev.stannismod.stellurgy.libvulpes.network.PacketHandler.sendToAll(new dev.stannismod.stellurgy.network.PacketDimInfo(dimension, senderOnly));
        } else if (args.length >= 5 && "clear-infrastructure".equals(args[0])) {
            if ((args.length - 2) % 3 != 0) throw new IllegalArgumentException("Infrastructure cleanup requires coordinate triples");
            net.minecraft.world.WorldServer world = server.getWorld(Integer.parseInt(args[1]));
            for (int i = 2; i < args.length; i += 3) {
                net.minecraft.util.math.BlockPos pos = new net.minecraft.util.math.BlockPos(Integer.parseInt(args[i]), Integer.parseInt(args[i + 1]), Integer.parseInt(args[i + 2]));
                if (!world.isAirBlock(pos) && !(world.getTileEntity(pos) instanceof dev.stannismod.stellurgy.tile.infrastructure.TileRocketMonitoringStation))
                    throw new IllegalStateException("Infrastructure fixture cleanup found another block at " + pos);
                world.setBlockToAir(pos);
            }
        } else if (args.length == 2 && "clear-menu-floor".equals(args[0])) {
            dev.stannismod.stellurgy.api.stations.ISpaceObject station = dev.stannismod.stellurgy.stations.SpaceObjectManager.getSpaceManager().getSpaceStation(Integer.parseInt(args[1]));
            dev.stannismod.stellurgy.libvulpes.util.HashedBlockPosition spawn = station.getSpawnLocation();
            server.getWorld(dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig().spaceDimId)
                    .setBlockToAir(new net.minecraft.util.math.BlockPos(spawn.x, spawn.y - 1, spawn.z - 2));
        } else if (args.length == 3 && "arm".equals(args[0])) {
            net.minecraft.world.WorldServer world = server.getWorld(Integer.parseInt(args[1]));
            net.minecraft.entity.Entity entity = world == null ? null : world.getEntityByID(Integer.parseInt(args[2]));
            if (!(entity instanceof dev.stannismod.stellurgy.entity.EntityStationDeployedRocket)) throw new IllegalArgumentException("No fixture harvester");
            dev.stannismod.stellurgy.entity.EntityStationDeployedRocket rocket = (dev.stannismod.stellurgy.entity.EntityStationDeployedRocket) entity;
            // The native departure trigger is >128 world blocks; this authors its input, never calls the orbit handler.
            rocket.setPosition(rocket.actualLaunchLocation.x + 129.0D, rocket.actualLaunchLocation.y, rocket.actualLaunchLocation.z);
            rocket.setInFlight(true);
        } else if (args.length == 3 && "dispose-mission".equals(args[0])) {
            dev.stannismod.stellurgy.dimension.DimensionProperties body = galaxy.getDimensionPropertiesOrNull(Integer.parseInt(args[1]));
            if (body == null) throw new IllegalArgumentException("No fixture mission owner");
            result.addProperty("removed", body.removeSatellite(Long.parseLong(args[2])) != null);
        } else if (args.length == 3 && "dispose".equals(args[0])) {
            net.minecraft.world.WorldServer world = server.getWorld(Integer.parseInt(args[1]));
            net.minecraft.entity.Entity entity = world == null ? null : world.getEntityByID(Integer.parseInt(args[2]));
            if (entity != null && !(entity instanceof dev.stannismod.stellurgy.entity.EntityStationDeployedRocket))
                throw new IllegalArgumentException("The fixture entity is not a harvester");
            if (entity != null) entity.setDead();
            result.addProperty("removed", entity != null);
        } else if (args.length == 3 && "clear".equals(args[0])) {
            int station = Integer.parseInt(args[2]);
            // Permanent fixture stations never enter the retired temporary-dimension lifecycle.
            dev.stannismod.stellurgy.stations.SpaceObjectManager.getSpaceManager().forgetSpaceObject(station);
            dev.stannismod.stellurgy.libvulpes.network.PacketHandler.sendToAll(new dev.stannismod.stellurgy.network.PacketSpaceStationInfo(station, null));
            int body = Integer.parseInt(args[1]);
            galaxy.withdrawDimension(body);
            dev.stannismod.stellurgy.universe.UniverseRegistry.forgetNameOnServer(body);
            dev.stannismod.stellurgy.libvulpes.network.PacketHandler.sendToAll(new dev.stannismod.stellurgy.network.PacketDimInfo(body, null));
        } else throw new IllegalArgumentException("Unknown gas harvest fixture operation");
        result.addProperty("ok", true);
        sender.sendMessage(new net.minecraft.util.text.TextComponentString(result.toString()));
    }
}
