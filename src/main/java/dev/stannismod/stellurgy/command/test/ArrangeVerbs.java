package dev.stannismod.stellurgy.command.test;

import dev.stannismod.stellurgy.Stellurgy;
import dev.stannismod.stellurgy.api.atmosphere.Atmosphere;
import dev.stannismod.stellurgy.api.fuel.FuelRegistry;
import dev.stannismod.stellurgy.api.satellite.SatelliteBase;
import dev.stannismod.stellurgy.api.stations.ISpaceObject;
import dev.stannismod.stellurgy.atmosphere.AtmosphereHandler;
import dev.stannismod.stellurgy.dimension.DimensionManager;
import dev.stannismod.stellurgy.dimension.DimensionProperties;
import dev.stannismod.stellurgy.entity.EntityRocket;
import dev.stannismod.stellurgy.satellite.SatelliteSpyTelescope;
import dev.stannismod.stellurgy.satellite.SatelliteWeatherController;
import dev.stannismod.stellurgy.stations.SpaceObjectManager;
import dev.stannismod.stellurgy.stations.SpaceStationObject;
import net.minecraft.block.state.IBlockState;
import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommand;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fml.common.registry.ForgeRegistries;
import javax.annotation.Nonnull;
import javax.annotation.ParametersAreNonnullByDefault;
import java.util.*;

/**
 * Arrange verbs of the stellurgytest probe command, split out of
 * TestProbeCommand as a packaging-only move: bodies and signatures are
 * unchanged, and the dispatcher reaches this family through its field
 * on TestProbeCommand.
 */
final class ArrangeVerbs {
    private final TestProbeCommand probe;

    ArrangeVerbs(TestProbeCommand probe) {
        this.probe = probe;
    }

    void handleTypedArrangement(MinecraftServer server, ICommandSender sender, String[] args) {
        String sub = args.length > 0 ? args[0].toLowerCase(java.util.Locale.ROOT) : "";
        try {
            switch (sub) {
                case "wheel-momentum": {
                    WorldServer world = net.minecraftforge.common.DimensionManager.getWorld(Integer.parseInt(args[1]));
                    BlockPos pos = new BlockPos(Integer.parseInt(args[2]), Integer.parseInt(args[3]), Integer.parseInt(args[4]));
                    TileEntity tile = world == null ? null : world.getTileEntity(pos);
                    if (!(tile instanceof dev.stannismod.stellurgy.tile.TileReactionWheel)) {
                        ProbeShared.send(sender, "{\"error\":\"no reaction wheel at " + pos + " in dim " + args[1] + "\"}");
                        return;
                    }
                    int axis = "XYZ".indexOf(args[5].toUpperCase(java.util.Locale.ROOT));
                    if (axis < 0 || args[5].length() != 1) {
                        ProbeShared.send(sender, "{\"error\":\"axis is X, Y or Z, not " + ProbeShared.escapeJson(args[5]) + "\"}");
                        return;
                    }
                    dev.stannismod.stellurgy.tile.TileReactionWheel wheel = (dev.stannismod.stellurgy.tile.TileReactionWheel) tile;
                    wheel.setMomentum(axis, Double.parseDouble(args[6]));
                    ProbeShared.send(sender, "{\"ok\":true,\"axis\":\"" + args[5] + "\",\"momentum\":" + wheel.momentum(axis) + "}");
                    return;
                }
                case "coded-item": {
                    EntityPlayerMP player = server.getPlayerList().getPlayerByUsername(args[1]);
                    net.minecraft.item.Item device = net.minecraft.item.Item.getByNameOrId("affs:code_device");
                    if (player == null || device == null) {
                        ProbeShared.send(sender, "{\"error\":\"no player " + ProbeShared.escapeJson(args[1]) + " or no affs:code_device\"}");
                        return;
                    }
                    net.minecraft.item.ItemStack stack = new net.minecraft.item.ItemStack(device);
                    dev.stannismod.stellurgy.affs.util.CodeUtils.setCode(stack, args[2]);
                    String code = dev.stannismod.stellurgy.affs.util.CodeUtils.getCode(stack);
                    handOver(sender, player, stack, "\"code\":\"" + ProbeShared.escapeJson(String.valueOf(code)) + "\"");
                    return;
                }
                case "charged-item": {
                    EntityPlayerMP player = server.getPlayerList().getPlayerByUsername(args[1]);
                    net.minecraft.item.Item item = net.minecraft.item.Item.getByNameOrId(args[2]);
                    if (player == null || item == null) {
                        ProbeShared.send(sender, "{\"error\":\"no player " + ProbeShared.escapeJson(args[1]) + " or no item " + ProbeShared.escapeJson(args[2]) + "\"}");
                        return;
                    }
                    net.minecraft.item.ItemStack stack = new net.minecraft.item.ItemStack(item);
                    net.minecraftforge.energy.IEnergyStorage energy =
                            stack.getCapability(net.minecraftforge.energy.CapabilityEnergy.ENERGY, null);
                    if (energy == null) {
                        ProbeShared.send(sender, "{\"error\":\"" + ProbeShared.escapeJson(args[2]) + " exposes no Forge Energy capability\"}");
                        return;
                    }
                    int received = energy.receiveEnergy(Integer.parseInt(args[3]), false);
                    handOver(sender, player, stack, "\"received\":" + received + ",\"stored\":" + energy.getEnergyStored());
                    return;
                }
                case "gravity-field": {
                    WorldServer world = net.minecraftforge.common.DimensionManager.getWorld(Integer.parseInt(args[1]));
                    BlockPos pos = new BlockPos(Integer.parseInt(args[2]), Integer.parseInt(args[3]), Integer.parseInt(args[4]));
                    TileEntity tile = world == null ? null : world.getTileEntity(pos);
                    if (!(tile instanceof dev.stannismod.stellurgy.tile.multiblock.TileAreaGravityController)) {
                        ProbeShared.send(sender, "{\"error\":\"no area gravity block at " + pos + " in dim " + args[1] + "\"}");
                        return;
                    }
                    net.minecraft.util.EnumFacing face = net.minecraft.util.EnumFacing.byName(args[5].toLowerCase(java.util.Locale.ROOT));
                    if (face == null) {
                        ProbeShared.send(sender, "{\"error\":\"face is down, up, north, south, west or east, not " + ProbeShared.escapeJson(args[5]) + "\"}");
                        return;
                    }
                    dev.stannismod.stellurgy.tile.multiblock.TileAreaGravityController block =
                            (dev.stannismod.stellurgy.tile.multiblock.TileAreaGravityController) tile;
                    EntityPlayerMP operator = net.minecraftforge.common.util.FakePlayerFactory.getMinecraft(world);
                    // The server half of the block's GUI: packet 4 carries the six face selectors, packet 3
                    // the two sliders, each through useNetworkData as a click's packet arrives.
                    byte[] sides = new byte[6];
                    sides[face.getIndex()] = 1;
                    net.minecraft.nbt.NBTTagCompound sideData = new net.minecraft.nbt.NBTTagCompound();
                    sideData.setByteArray("bytes", sides);
                    block.useNetworkData(operator, net.minecraftforge.fml.relauncher.Side.SERVER, (byte) 4, sideData);
                    net.minecraft.nbt.NBTTagCompound sliders = new net.minecraft.nbt.NBTTagCompound();
                    sliders.setShort("progress", (short) (Integer.parseInt(args[6]) - 5));
                    sliders.setShort("radius", (short) (args.length >= 8 ? Integer.parseInt(args[7]) : block.getProgress(1)));
                    // The blend slider stays where it stands: its slider position is the width less one block.
                    sliders.setShort("blend", (short) (block.getProgress(2) + 1));
                    block.useNetworkData(operator, net.minecraftforge.fml.relauncher.Side.SERVER, (byte) 3, sliders);
                    if (args.length >= 9) {
                        // The shape button's packet, as its server handler receives it.
                        net.minecraft.nbt.NBTTagCompound shapeData = new net.minecraft.nbt.NBTTagCompound();
                        shapeData.setByte("shape", (byte) dev.stannismod.stellurgy.tile.multiblock
                                .TileAreaGravityController.FieldShape.valueOf(args[8].toUpperCase(java.util.Locale.ROOT)).ordinal());
                        block.useNetworkData(operator, net.minecraftforge.fml.relauncher.Side.SERVER, (byte) 6, shapeData);
                    }
                    ProbeShared.send(sender, "{\"ok\":true," + ProbeShared.gravityBlockState(block).substring(1));
                    return;
                }
                case "held-target": {
                    WorldServer world = net.minecraftforge.common.DimensionManager.getWorld(Integer.parseInt(args[1]));
                    if (world == null) {
                        ProbeShared.send(sender, "{\"error\":\"dim " + ProbeShared.escapeJson(args[1]) + " is not loaded\"}");
                        return;
                    }
                    net.minecraft.entity.monster.EntityZombie zombie = new net.minecraft.entity.monster.EntityZombie(world);
                    zombie.setLocationAndAngles(Double.parseDouble(args[2]), Double.parseDouble(args[3]),
                            Double.parseDouble(args[4]), 0.0F, 0.0F);
                    zombie.setNoAI(true);
                    zombie.setEntityInvulnerable(true);
                    zombie.setUniqueId(new java.util.UUID(Long.parseLong(args[5]), Long.parseLong(args[6])));
                    boolean spawned = world.spawnEntity(zombie);
                    ProbeShared.send(sender, "{\"ok\":" + spawned + ",\"uuid\":\"" + zombie.getUniqueID() + "\""
                            + ",\"entityId\":" + zombie.getEntityId() + "}");
                    return;
                }
                case "core-burnup": {
                    EntityRocket rocket = probe.rocketMission.findRocket(server, Integer.parseInt(args[1]));
                    BlockPos at = new BlockPos(Integer.parseInt(args[2]), Integer.parseInt(args[3]), Integer.parseInt(args[4]));
                    TileEntity tile = rocket == null || rocket.storage == null ? null : rocket.storage.getTileEntity(at);
                    if (!(tile instanceof dev.stannismod.stellurgy.tile.TileNuclearCore)) {
                        ProbeShared.send(sender, "{\"error\":\"no nuclear core at storage " + at + " of rocket " + ProbeShared.escapeJson(args[1]) + "\"}");
                        return;
                    }
                    dev.stannismod.stellurgy.tile.TileNuclearCore core = (dev.stannismod.stellurgy.tile.TileNuclearCore) tile;
                    net.minecraft.item.ItemStack element = core.fuel().getStackInSlot(0);
                    if (!dev.stannismod.stellurgy.item.ItemNuclearFuelElement.hasBurnupLeft(element)) {
                        ProbeShared.send(sender, "{\"error\":\"the core at storage " + at + " holds no fresh fuel element\"}");
                        return;
                    }
                    dev.stannismod.stellurgy.item.ItemNuclearFuelElement.setBurnup(element, Double.parseDouble(args[5]));
                    core.markDirty();
                    ProbeShared.send(sender, "{\"ok\":true,\"burnupJ\":" + dev.stannismod.stellurgy.item.ItemNuclearFuelElement.burnup(element)
                            + ",\"fresh\":" + dev.stannismod.stellurgy.item.ItemNuclearFuelElement.hasBurnupLeft(element) + "}");
                    return;
                }
                case "flight-recorder": {
                    EntityPlayerMP player = server.getPlayerList().getPlayerByUsername(args[1]);
                    WorldServer overworld = server.getWorld(0);
                    dev.stannismod.stellurgy.probe.ProbeFall data = overworld == null ? null
                            : (dev.stannismod.stellurgy.probe.ProbeFall) overworld.getMapStorage().getOrLoadData(
                                    dev.stannismod.stellurgy.probe.ProbeFall.class,
                                    dev.stannismod.stellurgy.probe.ProbeFall.DATA_NAME);
                    if (player == null || data == null || !data.fall().isPresent()) {
                        ProbeShared.send(sender, "{\"error\":\"no player " + ProbeShared.escapeJson(args[1]) + " or no fall in this save\"}");
                        return;
                    }
                    net.minecraft.item.ItemStack stack =
                            ((dev.stannismod.stellurgy.probe.ItemFlightRecorder) dev.stannismod.stellurgy.api.StellurgyItems.itemFlightRecorder)
                                    .holding(data.fall().get().record());
                    handOver(sender, player, stack, "\"item\":\"" + stack.getItem().getRegistryName() + "\"");
                    return;
                }
                case "tidal-lock": {
                    int dim = Integer.parseInt(args[1]);
                    dev.stannismod.stellurgy.dimension.DimensionProperties props =
                            DimensionManager.getInstance().getDimensionPropertiesOrNull(dim);
                    if (props == null) {
                        ProbeShared.send(sender, "{\"error\":\"no body properties for dim " + dim + "\"}");
                        return;
                    }
                    props.setTidallyLocked(Boolean.parseBoolean(args[2]));
                    ProbeShared.send(sender, "{\"ok\":true,\"dim\":" + dim + ",\"locked\":" + props.isTidallyLocked() + "}");
                    return;
                }
                case "planet-teach": {
                    // What a beacon's teachOwnSystem or a deposited telescope address reaches: one
                    // body taught one neighbour through the production setter, without standing an
                    // instrument up.
                    int standingDim = Integer.parseInt(args[1]);
                    int targetDim = Integer.parseInt(args[2]);
                    DimensionProperties standing =
                            DimensionManager.getInstance().getDimensionPropertiesOrNull(standingDim);
                    if (standing == null
                            || DimensionManager.getInstance().getDimensionPropertiesOrNull(targetDim) == null) {
                        ProbeShared.send(sender, "{\"error\":\"no body " + standingDim
                                + " or no body " + targetDim + "\"}");
                        return;
                    }
                    standing.discoverPlanet(targetDim);
                    ProbeShared.send(sender, "{\"ok\":true,\"standing\":" + standingDim
                            + ",\"target\":" + targetDim
                            + ",\"local\":" + standing.isPlanetKnownHere(targetDim) + "}");
                    return;
                }
                default:
                    ProbeShared.send(sender, "{\"error\":\"usage: arrange wheel-momentum|coded-item|charged-item|held-target|core-burnup|gravity-field|flight-recorder|tidal-lock|planet-teach …\"}");
            }
        } catch (NumberFormatException | ArrayIndexOutOfBoundsException badArguments) {
            ProbeShared.send(sender, "{\"error\":\"arrange " + ProbeShared.escapeJson(sub) + ": bad arguments (" + ProbeShared.escapeJson(String.valueOf(badArguments)) + ")\"}");
        }
    }


    /**
     * {@code stack} into {@code player}'s inventory, answered with {@code fields}; refused when it has no room.
     */
    private void handOver(ICommandSender sender, EntityPlayerMP player, net.minecraft.item.ItemStack stack, String fields) {
        if (!player.inventory.addItemStackToInventory(stack)) {
            ProbeShared.send(sender, "{\"error\":\"the player's inventory has no room\"}");
            return;
        }
        player.inventoryContainer.detectAndSendChanges();
        ProbeShared.send(sender, "{\"ok\":true," + fields + "}");
    }


    /**
     * {@code /stellurgytest e2e filled-space-chest} — the named exception {@link E2EModeGate#FILLED_SPACE_CHEST}:
     * hands the ONE player online a space chestplate carrying a pressure tank full of oxygen, into his
     * inventory. Nothing is equipped: he puts it on himself.
     *
     * <p>Made the way production makes one: the tank goes in through the chest's own
     * {@code addArmorComponent} (what the suit workstation calls), and the oxygen through the chest's own
     * {@code increment} (what a gas charge pad calls), up to the chest's own {@code getMaxAir}. Refuses —
     * hands nothing — when there is not exactly one player, when the items are missing, when the chest does
     * not come out full, or when his inventory has no room for it.</p>
     */
    void handTheFilledSpaceChest(MinecraftServer server, ICommandSender sender) {
        java.util.List<EntityPlayerMP> players = server.getPlayerList().getPlayers();
        if (players.size() != 1) {
            ProbeShared.send(sender, "{\"error\":\"the filled space chest is handed to THE player, and " + players.size()
                    + " players are online\"}");
            return;
        }
        EntityPlayerMP player = players.get(0);
        net.minecraft.item.Item chestItem = dev.stannismod.stellurgy.api.StellurgyItems.itemSpaceSuit_Chest;
        net.minecraft.item.Item tankItem = dev.stannismod.stellurgy.api.StellurgyItems.itemPressureTank;
        if (!(chestItem instanceof dev.stannismod.stellurgy.armor.ItemSpaceChest) || tankItem == null) {
            ProbeShared.send(sender, "{\"error\":\"the space chestplate or the pressure tank is not registered\"}");
            return;
        }
        dev.stannismod.stellurgy.armor.ItemSpaceChest chestType = (dev.stannismod.stellurgy.armor.ItemSpaceChest) chestItem;
        net.minecraft.item.ItemStack chest = new net.minecraft.item.ItemStack(chestItem);
        chestType.addArmorComponent(player.world, chest, new net.minecraft.item.ItemStack(tankItem), 0);
        int maxAir = chestType.getMaxAir(chest);
        int filled = chestType.increment(chest, maxAir);
        int air = chestType.getAirRemaining(chest);
        if (maxAir <= 0 || air != maxAir) {
            ProbeShared.send(sender, "{\"error\":\"the chest did not come out full\",\"maxAir\":" + maxAir + ",\"filled\":"
                    + filled + ",\"air\":" + air + "}");
            return;
        }
        if (!player.inventory.addItemStackToInventory(chest)) {
            ProbeShared.send(sender, "{\"error\":\"the player's inventory has no room for the chest\"}");
            return;
        }
        player.inventoryContainer.detectAndSendChanges();
        ProbeShared.send(sender, "{\"ok\":true,\"player\":\"" + ProbeShared.escapeJson(player.getName()) + "\",\"item\":\""
                + ProbeShared.escapeJson(String.valueOf(chestItem.getRegistryName())) + "\",\"air\":" + air + ",\"maxAir\":"
                + maxAir + "}");
    }

    /**
     * {@code /stellurgytest e2e handed-record-stick <json records>} — the named exception
     * {@link E2EModeGate#HANDED_RECORD_STICK}: hands the ONE player online a {@code stellurgy:dataUnit}
     * carrying the handed raw series, into his inventory. Every record in the argument is written through
     * the carrier's own {@code recordMeasurement} — the same parse and merge laws the {@code hatch
     * carrier-fill} arrange verb uses — so a record the carrier refuses refuses the whole hand, and the
     * stack a producer could have written is what lands in his hands: never a hand-built tag. The hand
     * verifies itself: the records are read back off the stack his inventory actually holds — the
     * inventory's own add stores a copy and spends the handed reference — and a series that did not
     * survive is an error, never a green count.
     */
    void handTheRawSeriesStick(MinecraftServer server, ICommandSender sender, String[] rest) {
        java.util.List<EntityPlayerMP> players = server.getPlayerList().getPlayers();
        if (players.size() != 1) {
            ProbeShared.send(sender, "{\"error\":\"the handed record stick goes to THE player, and " + players.size()
                    + " players are online\"}");
            return;
        }
        EntityPlayerMP player = players.get(0);
        net.minecraft.item.Item item = ForgeRegistries.ITEMS.getValue(
                new net.minecraft.util.ResourceLocation("stellurgy", "dataUnit"));
        if (!(item instanceof dev.stannismod.stellurgy.item.IMeasurementCarrier)) {
            ProbeShared.send(sender, "{\"error\":\"the data unit is not registered as a measurement carrier\"}");
            return;
        }
        String json = String.join(" ", java.util.Arrays.copyOfRange(rest, 1, rest.length));
        net.minecraft.item.ItemStack stick = new net.minecraft.item.ItemStack(item);
        int given;
        try {
            given = TileDriverEnergyVerbs.recordOnto((dev.stannismod.stellurgy.item.IMeasurementCarrier) item, stick, json);
        } catch (RuntimeException bad) {
            ProbeShared.send(sender, "{\"error\":\"a record the carrier refused\",\"detail\":\""
                    + ProbeShared.escapeJson(String.valueOf(bad)) + "\"}");
            return;
        }
        if (!player.inventory.addItemStackToInventory(stick)) {
            ProbeShared.send(sender, "{\"error\":\"the player's inventory has no room for the stick\"}");
            return;
        }
        player.inventoryContainer.detectAndSendChanges();
        // The inventory's own add stores a copy into the slot and spends the handed stack, and a spent
        // stack reports itself tagless — so the count is read off the stack his inventory holds.
        net.minecraft.item.ItemStack held = theHeldStackOf(player, item);
        int landed = held.isEmpty() ? 0
                : ((dev.stannismod.stellurgy.item.IMeasurementCarrier) item).measurementsOf(held).size();
        if (landed != given) {
            ProbeShared.send(sender, "{\"error\":\"the handed stick did not come out carrying the series\","
                    + "\"recordsGiven\":" + given + ",\"recordsHeld\":" + landed + "}");
            return;
        }
        ProbeShared.send(sender, "{\"ok\":true,\"player\":\"" + ProbeShared.escapeJson(player.getName()) + "\",\"item\":\""
                + ProbeShared.escapeJson(String.valueOf(item.getRegistryName())) + "\",\"recordsGiven\":" + given
                + ",\"measurementCount\":" + landed + "}");
    }

    /** The first non-empty stack of {@code item} the player carries in his main inventory or off-hand. */
    private static net.minecraft.item.ItemStack theHeldStackOf(EntityPlayerMP player, net.minecraft.item.Item item) {
        for (int i = 0; i < player.inventory.mainInventory.size(); i++) {
            net.minecraft.item.ItemStack stack = player.inventory.mainInventory.get(i);
            if (!stack.isEmpty() && stack.getItem() == item) {
                return stack;
            }
        }
        for (int i = 0; i < player.inventory.offHandInventory.size(); i++) {
            net.minecraft.item.ItemStack stack = player.inventory.offHandInventory.get(i);
            if (!stack.isEmpty() && stack.getItem() == item) {
                return stack;
            }
        }
        return net.minecraft.item.ItemStack.EMPTY;
    }

    /**
     * {@code /stellurgytest e2e handed-monoprop-tanks <fluid> <count>} — the named exception
     * {@link E2EModeGate#HANDED_MONOPROP_TANKS}: hands the ONE player online his expedition's
     * propellant as full monopropellant fuel-tank items. Each tank's load is stamped by the tank
     * block's own drop-path encoder and validated by the block's own role and capacity — the same
     * stack NBT a broken full tank's drop carries, never a hand-built tag — so placing one
     * restores the fluid exactly as placing that drop does.
     */
    void handTheMonopropTanks(MinecraftServer server, ICommandSender sender, String fluidId, String countWord) {
        java.util.List<EntityPlayerMP> players = server.getPlayerList().getPlayers();
        if (players.size() != 1) {
            ProbeShared.send(sender, "{\"error\":\"the handed propellant goes to THE player, and "
                    + players.size() + " players are online\"}");
            return;
        }
        int count;
        try {
            count = Integer.parseInt(countWord);
        } catch (NumberFormatException notANumber) {
            ProbeShared.send(sender, "{\"error\":\"the tank count is a whole number\"}");
            return;
        }
        if (count < 1) {
            ProbeShared.send(sender, "{\"error\":\"at least one tank must be handed\"}");
            return;
        }
        net.minecraftforge.fluids.Fluid fluid = net.minecraftforge.fluids.FluidRegistry.getFluid(fluidId);
        if (fluid == null) {
            ProbeShared.send(sender, "{\"error\":\"no registered fluid is named\",\"fluid\":\""
                    + ProbeShared.escapeJson(fluidId) + "\"}");
            return;
        }
        net.minecraft.item.Item item = ForgeRegistries.ITEMS.getValue(
                new net.minecraft.util.ResourceLocation("stellurgy", "fuelTank"));
        if (!(item instanceof net.minecraft.item.ItemBlock)
                || !(((net.minecraft.item.ItemBlock) item).getBlock()
                        instanceof dev.stannismod.stellurgy.block.BlockFuelTank)) {
            ProbeShared.send(sender, "{\"error\":\"the monopropellant fuel tank is not registered\"}");
            return;
        }
        dev.stannismod.stellurgy.block.BlockFuelTank tank =
                (dev.stannismod.stellurgy.block.BlockFuelTank) ((net.minecraft.item.ItemBlock) item).getBlock();
        if (!tank.role().isFuel(fluid)) {
            ProbeShared.send(sender, "{\"error\":\"a monopropellant tank does not accept this fluid\",\"fluid\":\""
                    + ProbeShared.escapeJson(fluid.getName()) + "\"}");
            return;
        }
        EntityPlayerMP player = players.get(0);
        int landed = 0;
        for (int i = 0; i < count; i++) {
            net.minecraft.item.ItemStack stack = new net.minecraft.item.ItemStack(item);
            dev.stannismod.stellurgy.block.BlockFuelTank.stampCarriedFluid(stack,
                    new net.minecraftforge.fluids.FluidStack(fluid,
                            dev.stannismod.stellurgy.block.BlockFuelTank.CAPACITY_MB));
            if (!player.inventory.addItemStackToInventory(stack)) {
                ProbeShared.send(sender, "{\"error\":\"the player's inventory has no room for all the tanks\","
                        + "\"landed\":" + landed + ",\"asked\":" + count + "}");
                return;
            }
            landed++;
        }
        player.inventoryContainer.detectAndSendChanges();
        ProbeShared.send(sender, "{\"ok\":true,\"player\":\"" + ProbeShared.escapeJson(player.getName())
                + "\",\"item\":\"" + ProbeShared.escapeJson(String.valueOf(item.getRegistryName()))
                + "\",\"count\":" + count + ",\"fluid\":\"" + ProbeShared.escapeJson(fluid.getName())
                + "\",\"amountPerTank\":" + dev.stannismod.stellurgy.block.BlockFuelTank.CAPACITY_MB + "}");
    }


    /**
     * {@code /stellurgytest invoke-static <class> <method> [arg...]} — call a static method whose
     * parameters are {@code int}, {@code long} or {@code String} on the SERVER thread, and reply with
     * what it returned.
     *
     * <p>The server-side twin of the client harness's {@code invoke_static_int}, and it exists for
     * the same reason: an instrument that accumulates per tick lives in the JVM that ticks, and the
     * only way a test can create, read and release one there is to call into it. Until this verb, a
     * client-side window could be opened by a test and a server-side one could not, so an instrument
     * written for "both sides" armed only the client and every server half printed empty.</p>
     *
     * <p>The method is found by name and argument COUNT, and each argument is converted to the type
     * its parameter declares. An all-{@code int} signature is tried first, which is the only form this
     * verb took until the server's event log needed a {@code long} sequence and a {@code String}
     * type. Two candidates that both accept the arguments are refused as ambiguous rather than one
     * picked.</p>
     *
     * <p>Generic on purpose: this class names no test class, the caller does. A failure — no such
     * class, no such method, the method threw — is an error reply naming it, never an empty
     * {@code ok}.</p>
     */
    void handleInvokeStatic(ICommandSender sender, String[] args) {
        if (args.length < 2) {
            ProbeShared.send(sender, "{\"error\":\"usage: /stellurgytest invoke-static <class> <method> [arg...]\"}");
            return;
        }
        String[] given = java.util.Arrays.copyOfRange(args, 2, args.length);
        try {
            java.lang.reflect.Method method = invokableStatic(Class.forName(args[0]), args[1], given);
            if (method == null) {
                ProbeShared.send(sender, "{\"error\":\"invoke-static " + ProbeShared.escapeJson(args[0] + "#" + args[1])
                        + ": no static method of that name takes " + given.length
                        + " int/long/String argument(s) these values convert to\"}");
                return;
            }
            Class<?>[] types = method.getParameterTypes();
            Object[] values = new Object[given.length];
            for (int i = 0; i < given.length; i++) {
                values[i] = convertArgument(types[i], given[i]);
            }
            method.setAccessible(true);
            Object result = method.invoke(null, values);
            ProbeShared.send(sender, "{\"ok\":true,\"returned\":\""
                    + ProbeShared.escapeJson(result == null ? "" : String.valueOf(result)) + "\"}");
        } catch (Throwable t) {
            Throwable cause = t instanceof java.lang.reflect.InvocationTargetException
                    && t.getCause() != null ? t.getCause() : t;
            ProbeShared.send(sender, "{\"error\":\"invoke-static " + ProbeShared.escapeJson(args[0] + "#" + args[1])
                    + " failed: " + ProbeShared.escapeJson(String.valueOf(cause)) + "\"}");
        }
    }


    /**
     * The static method {@link #handleInvokeStatic} calls: the all-{@code int} one when every value
     * is an int and it exists, otherwise the single {@code name}/arity match whose parameters the
     * values convert to; null when there is none, and an {@link IllegalArgumentException} naming
     * both when two match.
     */
    private static java.lang.reflect.Method invokableStatic(Class<?> owner, String name, String[] given) {
        Class<?>[] allInts = new Class<?>[given.length];
        java.util.Arrays.fill(allInts, int.class);
        java.lang.reflect.Method found = null;
        for (java.lang.reflect.Method m : owner.getDeclaredMethods()) {
            if (!m.getName().equals(name) || m.getParameterCount() != given.length
                    || !java.lang.reflect.Modifier.isStatic(m.getModifiers())
                    || !acceptsAll(m.getParameterTypes(), given)) {
                continue;
            }
            if (java.util.Arrays.equals(m.getParameterTypes(), allInts)) {
                return m;
            }
            if (found != null) {
                throw new IllegalArgumentException("ambiguous: " + found + " and " + m
                        + " both accept " + java.util.Arrays.toString(given));
            }
            found = m;
        }
        return found;
    }


    private static boolean acceptsAll(Class<?>[] types, String[] given) {
        for (int i = 0; i < types.length; i++) {
            try {
                convertArgument(types[i], given[i]);
            } catch (IllegalArgumentException notThisType) {
                return false;
            }
        }
        return true;
    }


    /**
     * One invoke-static argument as its parameter's type; {@link IllegalArgumentException} when it
     * does not convert or the type is not one the verb carries.
     */
    private static Object convertArgument(Class<?> type, String text) {
        if (type == int.class) {
            return Integer.parseInt(text);
        }
        if (type == long.class) {
            return Long.parseLong(text);
        }
        if (type == String.class) {
            return text;
        }
        throw new IllegalArgumentException("invoke-static carries int, long and String only, not "
                + type.getName());
    }


    void handlePlace(MinecraftServer server, ICommandSender sender, String[] args) {
        // place <dim> <x> <y> <z> <block-id> [meta]
        if (args.length < 5) {
            ProbeShared.send(sender, "{\"error\":\"usage: /stellurgytest place <dim> <x> <y> <z> <block-id> [meta]\"}");
            return;
        }
        int dim = ProbeShared.parseIntOr(args[0], Integer.MIN_VALUE);
        int x = ProbeShared.parseIntOr(args[1], 0);
        int y = ProbeShared.parseIntOr(args[2], 0);
        int z = ProbeShared.parseIntOr(args[3], 0);
        String blockId = args[4];
        int meta = args.length >= 6 ? ProbeShared.parseIntOr(args[5], 0) : 0;

        net.minecraft.world.WorldServer world = server.getWorld(dim);
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
            return;
        }
        net.minecraft.block.Block block = ProbeShared.resolveBlock(blockId);
        if (block == null) {
            ProbeShared.send(sender, "{\"error\":\"unknown block id\",\"id\":\"" + ProbeShared.escapeJson(blockId) + "\"}");
            return;
        }

        @SuppressWarnings("deprecation")
        IBlockState state = block.getStateFromMeta(meta);
        // Force chunk load before setBlockState — mitigates a
        // Wireless tile=null race after place.
        ProbeShared.ensureChunkLoaded(world, x, z);
        boolean placed = world.setBlockState(new BlockPos(x, y, z), state);
        ProbeShared.send(sender, "{\"ok\":true,\"placed\":" + placed + ",\"block\":\"" + ProbeShared.escapeJson(blockId)
                + "\",\"pos\":[" + x + "," + y + "," + z + "]}");
    }


    void handleFill(MinecraftServer server, ICommandSender sender, String[] args) {
        // fill <dim> <x1> <y1> <z1> <x2> <y2> <z2> <block-id> [meta]
        if (args.length < 8) {
            ProbeShared.send(sender, "{\"error\":\"usage: /stellurgytest fill <dim> <x1> <y1> <z1> <x2> <y2> <z2> <block-id> [meta]\"}");
            return;
        }
        int dim = ProbeShared.parseIntOr(args[0], Integer.MIN_VALUE);
        int x1 = ProbeShared.parseIntOr(args[1], 0);
        int y1 = ProbeShared.parseIntOr(args[2], 0);
        int z1 = ProbeShared.parseIntOr(args[3], 0);
        int x2 = ProbeShared.parseIntOr(args[4], 0);
        int y2 = ProbeShared.parseIntOr(args[5], 0);
        int z2 = ProbeShared.parseIntOr(args[6], 0);
        String blockId = args[7];
        int meta = args.length >= 9 ? ProbeShared.parseIntOr(args[8], 0) : 0;

        net.minecraft.world.WorldServer world = server.getWorld(dim);
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
            return;
        }
        net.minecraft.block.Block block = ProbeShared.resolveBlock(blockId);
        if (block == null) {
            ProbeShared.send(sender, "{\"error\":\"unknown block id\",\"id\":\"" + ProbeShared.escapeJson(blockId) + "\"}");
            return;
        }
        @SuppressWarnings("deprecation")
        IBlockState state = block.getStateFromMeta(meta);

        int minX = Math.min(x1, x2), maxX = Math.max(x1, x2);
        int minY = Math.min(y1, y2), maxY = Math.max(y1, y2);
        int minZ = Math.min(z1, z2), maxZ = Math.max(z1, z2);
        int volume = (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1);
        // Soft cap to keep tests deterministic and quick — refuse pathological fills.
        if (volume > 32_768) {
            ProbeShared.send(sender, "{\"error\":\"fill volume too large\",\"volume\":" + volume + ",\"cap\":32768}");
            return;
        }

        // A region the world cannot hold cannot be filled: setBlockState consults the build-height
        // guard per position and answers false for each one outside it, so the loop below would
        // place nothing over the outside part and still reply ok — an arrangement whose region
        // never existed reading as arranged. The refusal names the range the world holds, so the
        // caller can move the region and not only learn that it failed. The two corners carry the
        // decision because the guard reads y alone and every other y lies between these.
        int buildHeight = world.getHeight();
        boolean outsideBuildHeight = world.isOutsideBuildHeight(new BlockPos(minX, minY, minZ))
                || world.isOutsideBuildHeight(new BlockPos(maxX, maxY, maxZ));
        if (outsideBuildHeight) {
            ProbeShared.send(sender, "{\"error\":\"fill region is outside the build height (world holds y 0.."
                    + (buildHeight - 1) + ")\",\"minY\":" + minY + ",\"maxY\":" + maxY
                    + ",\"buildHeight\":" + buildHeight + "}");
            return;
        }

        // Force every chunk in the fill rectangle to be loaded — mitigates a
        // chunk-load race for fill operations that cross chunk
        // boundaries (e.g. clearing airspace around a fixture).
        int cxMin = minX >> 4, cxMax = maxX >> 4;
        int czMin = minZ >> 4, czMax = maxZ >> 4;
        for (int cx = cxMin; cx <= cxMax; cx++) {
            for (int cz = czMin; cz <= czMax; cz++) {
                world.getChunkProvider().provideChunk(cx, cz);
            }
        }

        int placed = 0;
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    BlockPos at = new BlockPos(x, y, z);
                    // A fill is the harness saying "this region is fresh". Setting the state alone is
                    // not: recorded damage is keyed by POSITION and lives outside the block, and it is
                    // cleared in production by the place and break EVENTS, which setting a state
                    // directly never fires. So a scenario rebuilding a wall over an earlier scenario's
                    // crater would arrive pre-damaged, and read as its own doing.
                    dev.stannismod.stellurgy.damage.BlockDamageSavedData.get(world).clear(at);
                    if (world.setBlockState(at, state)) {
                        placed++;
                    }
                }
            }
        }
        ProbeShared.send(sender, "{\"ok\":true,\"placed\":" + placed + ",\"block\":\"" + ProbeShared.escapeJson(blockId)
                + "\",\"volume\":" + volume + "}");
    }


    /**
     * The actuators a tier-2 fixture carries beyond its two upward main engines, so the craft can do
     * what a pilot asks of it: a flight computer delivers the wanted motion only through the hull's
     * own devices, and a hull that cannot push in a direction does not move in it.
     *
     * <p>Every device is placed face-on to a block of the craft, so the assembly's flood fill takes
     * it aboard, and inside the pad footprint and the tower-bounded scan box. A motor's thrust follows
     * its ACTUAL facing, which an adjacent fuel tank overrides; each facing below is set explicitly and
     * is either not beside a tank or is the very facing the tank would force, so the drawn nozzle and
     * the push agree.</p>
     *
     * <p>Two layouts, because the two hull families put their centre of mass in different places:</p>
     * <ul>
     *   <li><b>Deck craft</b> — the 5x5 iron deck is most of the mass, so the centre of mass sits in the
     *       deck, above anything that can be hung under it without blocking the walkway. Three motors
     *       stand under each deck corner: an X pusher (top), a Z pusher, and a vertical one (bottom),
     *       the vertical ones alternating up/down by diagonal. The horizontal pushers act below the
     *       centre of mass, and the vertical corner motors form the couples that cancel that torque,
     *       so every translation is clean and sustained; the same couples, and the horizontal pairs
     *       at opposite corners, turn the hull about every axis.</li>
     *   <li><b>Seat craft</b> — the centre of mass sits in the fuel column, so X pushers stand against
     *       its ends and Z pushers against its sides at both tank heights, straddling it: each
     *       direction's pair balances about the centre of mass by throttle alone, and opposite pairs
     *       at different heights or on opposite sides turn the hull. Two down-pushing motors stand
     *       under the X pushers.</li>
     * </ul>
     * <p>Both carry one reaction wheel beside the upper centre tank, for the attitude a burst can buy
     * beyond the motors.</p>
     *
     * <p>Every motor here is an advanced one (2.45 MN), and that is sized, not preferred: a craft asked
     * to roll or pitch past vertical must still hold its weight with whatever faces down, so each
     * translation has to exceed the craft's weight. With the 0.49 MN motor the decked craft had 0.98 MN
     * sideways against 2.76 MN of weight, and every roll stalled at 90° with the allocation saturated.</p>
     *
     * <p>Measured 2026-09-30 through {@code vs flight-model-by-id}, with the reaction wheel at
     * {@code ReactionWheel.TORQUE} 1.9e6 N·m and {@code MOMENTUM_CAPACITY} 1.7e6 N·m·s (LIVE; SI;
     * weight in the overworld's 9.81 m/s²). "Sustained" is the motors alone; "burst" adds the wheel,
     * for the seconds its stored momentum lasts — 0.895 s for every rotation below, and for a
     * translation that uses it:</p>
     * <ul>
     *   <li>{@code with-pilot-deck}: 281 250 kg, weight 2.76 MN; surge/sway ±4.905 MN (17.44 m/s²),
     *       sustained = burst; heave +9.72 MN sustained (TWR 3.52), +9.81 MN burst for 9.7 s / −4.86 MN
     *       (−4.905 burst for 19.5 s); roll 7.96 sustained / 9.50 burst, pitch 8.12 / 9.69, yaw
     *       12.7 / 14.0 rad/s² — inertia 1.23e6 / 1.21e6 / 1.54e6 kg·m² (torque ÷ acceleration).
     *       {@code with-roofed-deck} (Z pushers on the upper layer): 426 250 kg, weight 4.18 MN; surge
     *       ±4.905 MN, sway ±3.43 MN sustained / 4.10 MN burst (below its weight — it cannot hover
     *       rolled to vertical, only pitched), heave +9.32 / −4.66 MN sustained; roll 1.99 / 2.40, pitch
     *       2.00 / 2.41, yaw 8.85 / 9.70 rad/s². With the Z pushers low it was the other way round,
     *       surge ±3.43 MN, and its pitch-over scenario stalled at upY −0.38. {@code with-jump-drive}:
     *       321 250 kg, surge/sway ±4.905 MN, heave +9.17 / −4.58 MN sustained; roll 6.07 / 7.27, pitch
     *       6.43 / 7.71, yaw 11.6 / 12.8 rad/s².</li>
     *   <li>{@code with-pilot-seat} / {@code advanced-flight-computer-only}: 176 250 kg, weight
     *       1.73 MN; surge ±6.29 MN sustained / 8.72 MN burst, sway ±4.905 MN, heave ±4.905 MN (TWR
     *       2.84); roll 19.6 / 23.4, pitch 20.4 / 28.8, yaw 20.4 / 25.3 rad/s².
     *       {@code with-advanced-flight-computer} 185 250 kg (surge 7.07 / 9.81 MN),
     *       {@code with-shield-emitter} 181 250 kg (6.71 / 9.31 MN), {@code with-nav-computer}
     *       190 250 kg (7.56 / 9.81 MN, burst 1.16 s) — sway and heave ±4.905 MN, rotations within
     *       20% of the seat craft's.</li>
     *   <li>The three probe-only hulls (see {@code handleFixture}): {@code with-pilot-deck-and-hold}
     *       282 000 kg, the decked craft's authorities to four figures; {@code hull-without-actuators}
     *       11 250 kg, nothing in any direction (TWR 0); {@code wheel-only-hull} 16 250 kg, no force,
     *       burst roll 101 / pitch 129 / yaw 139 rad/s² for 0.895 s.</li>
     * </ul>
     */
    static BlockPos placeTier2Actuators(net.minecraft.world.WorldServer world,
                                                int rocketX, int rocketY, int rocketZ, boolean deck,
                                                boolean surgeLayerHigh) {
        net.minecraft.block.Block motor = dev.stannismod.stellurgy.api.StellurgyBlocks.blockAdvEngine;
        net.minecraft.util.EnumFacing west = net.minecraft.util.EnumFacing.WEST;
        net.minecraft.util.EnumFacing east = net.minecraft.util.EnumFacing.EAST;
        net.minecraft.util.EnumFacing north = net.minecraft.util.EnumFacing.NORTH;
        net.minecraft.util.EnumFacing south = net.minecraft.util.EnumFacing.SOUTH;
        net.minecraft.util.EnumFacing up = net.minecraft.util.EnumFacing.UP;
        net.minecraft.util.EnumFacing down = net.minecraft.util.EnumFacing.DOWN;
        if (deck) {
            // The upper layer is nearer the centre of mass, so the pushers standing there are the
            // cleaner ones; which axis gets it is chosen per craft (see the caller).
            int xLayer = surgeLayerHigh ? 1 : 2;
            int zLayer = surgeLayerHigh ? 2 : 1;
            for (int sx = -1; sx <= 1; sx += 2) {
                for (int sz = -1; sz <= 1; sz += 2) {
                    int x = rocketX + 2 * sx, z = rocketZ + 2 * sz;
                    // Nozzle outward along X: pushes the hull inward, -sx.
                    placeMotor(world, motor, new BlockPos(x, rocketY + xLayer, z), sx > 0 ? east : west);
                    // Nozzle outward along Z: pushes the hull inward, -sz.
                    placeMotor(world, motor, new BlockPos(x, rocketY + zLayer, z), sz > 0 ? south : north);
                    // (+,+) and (-,-) push up; (+,-) and (-,+) push down.
                    placeMotor(world, motor, new BlockPos(x, rocketY, z), sx == sz ? down : up);
                }
            }
        } else {
            for (int sx = -1; sx <= 1; sx += 2) {
                int x = rocketX + 2 * sx;
                // Against the column's end tank, the motor's face to it: FACING sx>0?west:east. A
                // horizontal FACING draws its nozzle opposite (ChemicalMotorActuators.facing), so the
                // nozzle points outward along X and the thrust is inward, -sx.
                placeMotor(world, motor, new BlockPos(x, rocketY + 1, rocketZ), sx > 0 ? west : east);
                placeMotor(world, motor, new BlockPos(x, rocketY + 2, rocketZ), sx > 0 ? west : east);
                // Beside no tank: nozzle up, push down.
                placeMotor(world, motor, new BlockPos(x, rocketY, rocketZ), up);
            }
            for (int dx = -1; dx <= 1; dx += 2) {
                for (int sz = -1; sz <= 1; sz += 2) {
                    for (int dy = 1; dy <= 2; dy++) {
                        // Against a side tank, the motor's face to it: FACING sz>0?north:south. The
                        // nozzle is drawn outward along Z and the thrust is inward, -sz.
                        placeMotor(world, motor, new BlockPos(rocketX + dx, rocketY + dy, rocketZ + sz),
                                sz > 0 ? north : south);
                    }
                }
            }
        }
        return placeReactionWheel(world, rocketX, rocketY, rocketZ);
    }


    /**
     * The one reaction wheel a tier-2 fixture carries: against the upper centre tank's +Z face —
     * welded, clear of every motor's facing, and off the underside's centre, which the inverted-hull
     * scenarios stand a body on. Answers where it stands, which the fixture's reply names.
     */
    static BlockPos placeReactionWheel(net.minecraft.world.WorldServer world,
                                               int rocketX, int rocketY, int rocketZ) {
        BlockPos wheel = new BlockPos(rocketX, rocketY + 2, rocketZ + 1);
        world.setBlockState(wheel,
                dev.stannismod.stellurgy.api.StellurgyBlocks.blockReactionWheel.getDefaultState());
        return wheel;
    }


    static void placeMotor(net.minecraft.world.WorldServer world, net.minecraft.block.Block motor,
                                   BlockPos at, net.minecraft.util.EnumFacing nozzle) {
        world.setBlockState(at, motor.getDefaultState()
                .withProperty(dev.stannismod.stellurgy.libvulpes.block.BlockFullyRotatable.FACING, nozzle));
    }


    /**
     * {@code /stellurgytest fixture rocket <dim> <x> <y> <z>} — builds the
     * BuildRocketTest geometry rooted at the given pad-center coordinates in a
     * single command (faster than 40+ individual /stellurgytest place calls):
     * <ul>
     *   <li>5×5 launchpad at y</li>
     *   <li>Structure tower 6 high on one corner</li>
     *   <li>RocketBuilder (assembler tile) facing NORTH at (x+2, y+1, z-1)</li>
     *   <li>Creative input plug above the builder</li>
     *   <li>Rocket structure at (x+3, y+1, z+3): 2 advRocketmotors + 6 fuel tanks +
     *       guidance computer + seat</li>
     * </ul>
     * Returns the absolute world coordinates of the builder for use with
     * {@code /stellurgytest rocket assemble}.
     */
    /**
     * The nuclear cores in the row {@code x-1..x+1} at {@code (y, z)} as the fixture left them: each one's
     * tile, the item in its slot and the thermal power, W, it reports now.
     */
    static String corePower(World world, int x, int y, int z) {
        StringBuilder out = new StringBuilder("[");
        for (int dx = -1; dx <= 1; dx++) {
            BlockPos p = new BlockPos(x + dx, y, z);
            net.minecraft.block.Block b = world.getBlockState(p).getBlock();
            if (b instanceof dev.stannismod.stellurgy.api.IRocketNuclearCore) {
                TileEntity te = world.getTileEntity(p);
                String fuel = te instanceof dev.stannismod.stellurgy.tile.TileNuclearCore
                        ? String.valueOf(((dev.stannismod.stellurgy.tile.TileNuclearCore) te).fuel().getStackInSlot(0)
                                .getItem().getRegistryName())
                        : "null";
                if (out.length() > 1) {
                    out.append(',');
                }
                out.append("{\"dx\":").append(dx).append(",\"tile\":\"")
                        .append(te == null ? "null" : te.getClass().getSimpleName()).append("\",\"fuel\":\"").append(fuel)
                        .append("\",\"powerW\":")
                        .append(((dev.stannismod.stellurgy.api.IRocketNuclearCore) b).getThermalPower(world, p)).append('}');
            }
        }
        return out.append(']').toString();
    }


    /** Loads one fresh fuel element into the nuclear core at {@code pos} through the core's own slot. */
    static void loadFuelElement(World world, BlockPos pos) {
        TileEntity te = world.getTileEntity(pos);
        if (te instanceof dev.stannismod.stellurgy.tile.TileNuclearCore) {
            ((dev.stannismod.stellurgy.tile.TileNuclearCore) te).fuel().insertItem(0,
                    new net.minecraft.item.ItemStack(dev.stannismod.stellurgy.api.StellurgyItems.itemNuclearFuelElement), false);
        }
    }

}