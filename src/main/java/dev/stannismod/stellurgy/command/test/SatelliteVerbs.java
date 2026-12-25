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
 * Satellite verbs of the stellurgytest probe command, split out of
 * TestProbeCommand as a packaging-only move: bodies and signatures are
 * unchanged, and the dispatcher reaches this family through its field
 * on TestProbeCommand.
 */
final class SatelliteVerbs {
    private final TestProbeCommand probe;

    SatelliteVerbs(TestProbeCommand probe) {
        this.probe = probe;
    }

    void handleSatellite(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length == 5 && "data-store".equalsIgnoreCase(args[0])) {
            int dim = Integer.parseInt(args[1]);
            DimensionProperties properties = DimensionManager.getInstance().getDimensionProperties(dim);
            if (properties == null || properties.getId() != dim) {
                ProbeShared.send(sender, "{\"error\":\"satellite dimension is not registered\"}");
                return;
            }
            SatelliteBase satellite = properties.getSatellite(Long.parseLong(args[2]));
            if (!(satellite instanceof dev.stannismod.stellurgy.satellite.SatelliteData)) {
                ProbeShared.send(sender, "{\"error\":\"not a data satellite\"}");
                return;
            }
            dev.stannismod.stellurgy.api.DataStorage store = ((dev.stannismod.stellurgy.satellite.SatelliteData) satellite).data;
            boolean accepted = store.setData(Integer.parseInt(args[3]), dev.stannismod.stellurgy.api.DataStorage.DataType.valueOf(args[4]));
            ProbeShared.send(sender, "{\"ok\":true,\"accepted\":" + accepted + ",\"data\":" + store.getData() + "}");
            return;
        }
        if (args.length >= 7 && "queue-biome-batch".equalsIgnoreCase(args[0])) {
            int dim = Integer.parseInt(args[1]);
            SatelliteBase satellite = DimensionManager.getInstance().getDimensionProperties(dim)
                    .getSatellite(Long.parseLong(args[2]));
            if (!(satellite instanceof dev.stannismod.stellurgy.satellite.SatelliteBiomeChanger)) {
                ProbeShared.send(sender, "{\"error\":\"not a biome-changing satellite\"}");
                return;
            }
            int count = Integer.parseInt(args[6]);
            if (count < 0) throw new IllegalArgumentException("position count must be nonnegative");
            int x = Integer.parseInt(args[3]);
            int y = Integer.parseInt(args[4]);
            int z = Integer.parseInt(args[5]);
            for (int i = 0; i < count; i++) {
                ((dev.stannismod.stellurgy.satellite.SatelliteBiomeChanger) satellite).addBlockToList(
                        new dev.stannismod.stellurgy.libvulpes.util.HashedBlockPosition(
                                x, y, z));
            }
            ProbeShared.send(sender, "{\"ok\":true}");
            return;
        }
        if (args.length >= 6 && "perform-action".equalsIgnoreCase(args[0])) {
            int dim = Integer.parseInt(args[1]);
            SatelliteBase satellite = DimensionManager.getInstance().getDimensionProperties(dim)
                    .getSatellite(Long.parseLong(args[2]));
            if (!(satellite instanceof dev.stannismod.stellurgy.satellite.SatelliteBiomeChanger) || server.getWorld(dim) == null) {
                ProbeShared.send(sender, "{\"error\":\"biome-changing satellite or world unavailable\"}");
                return;
            }
            boolean result = satellite.performAction(null, server.getWorld(dim), new BlockPos(
                    Integer.parseInt(args[3]), Integer.parseInt(args[4]), Integer.parseInt(args[5])));
            ProbeShared.send(sender, "{\"ok\":true,\"result\":" + result + "}");
            return;
        }
        if (args.length >= 1 && "deploy-unresolved".equalsIgnoreCase(args[0])) {
            // C151: mount the (single) online player on a rocket and deploy a hatch
            // holding an UNRESOLVABLE satellite chassis (a bare itemSatellite has no
            // registered properties, so getSatellite() returns null). The C151 branch
            // must then send the failure message to that real pilot. Optional arg[1]
            // = player name; defaults to the first online player.
            net.minecraft.entity.player.EntityPlayerMP player = args.length >= 2
                    ? server.getPlayerList().getPlayerByUsername(args[1])
                    : (server.getPlayerList().getPlayers().isEmpty()
                       ? null : server.getPlayerList().getPlayers().get(0));
            if (player == null) {
                ProbeShared.send(sender, "{\"error\":\"no player to mount\"}");
                return;
            }
            net.minecraft.world.World world = player.world;
            dev.stannismod.stellurgy.entity.EntityRocket rocket =
                    new dev.stannismod.stellurgy.entity.EntityRocket(world);
            rocket.setPosition(player.posX, player.posY, player.posZ);
            world.spawnEntity(rocket);
            player.startRiding(rocket, true);

            // The (int) ctor sizes the inventory to one slot (super(1)); the bare
            // ctor leaves zero slots and would AIOOBE on setInventorySlotContents.
            dev.stannismod.stellurgy.tile.hatch.TileSatelliteHatch hatch =
                    new dev.stannismod.stellurgy.tile.hatch.TileSatelliteHatch(1);
            hatch.setWorld(world);
            hatch.setPos(player.getPosition());
            hatch.setInventorySlotContents(0, new net.minecraft.item.ItemStack(
                    dev.stannismod.stellurgy.api.StellurgyItems.itemSatellite));

            boolean mounted = rocket.isPassenger(player);
            rocket.deploySatelliteFromHatch(hatch);

            // The rocket this verb spawned, so the scenario can dispose of it by id.
            ProbeShared.send(sender, "{\"ok\":true,\"rocketId\":" + rocket.getEntityId() + ",\"mounted\":" + mounted
                    + ",\"player\":\"" + ProbeShared.escapeJson(player.getName()) + "\"}");
            return;
        }
        if (args.length >= 8 && "rocket-with".equalsIgnoreCase(args[0])) {
            handleSatelliteRocketWith(server, sender, args);
            return;
        }
        if (args.length >= 2 && "deploy".equalsIgnoreCase(args[0])) {
            // satellite deploy <rocketEntityId>: every hatch of that rocket deployed through the production
            // per-hatch entry the rocket's orbit reach runs (EntityRocket#deploySatelliteFromHatch).
            EntityRocket rocket = rocketById(server, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (rocket == null || rocket.storage == null) {
                ProbeShared.send(sender, "{\"error\":\"no rocket with storage of that entity id\"}");
                return;
            }
            int hatches = 0;
            for (dev.stannismod.stellurgy.tile.hatch.TileSatelliteHatch hatch : rocket.storage.getSatelliteHatches()) {
                rocket.deploySatelliteFromHatch(hatch);
                hatches++;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"hatches\":" + hatches + "}");
            return;
        }
        if (args.length >= 2 && "rocket-hatches".equalsIgnoreCase(args[0])) {
            // satellite rocket-hatches <rocketEntityId>: what each satellite hatch of that rocket holds now.
            EntityRocket rocket = rocketById(server, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (rocket == null || rocket.storage == null) {
                ProbeShared.send(sender, "{\"error\":\"no rocket with storage of that entity id\"}");
                return;
            }
            StringBuilder held = new StringBuilder();
            for (dev.stannismod.stellurgy.tile.hatch.TileSatelliteHatch hatch : rocket.storage.getSatelliteHatches()) {
                net.minecraft.item.ItemStack stack = hatch.getStackInSlot(0);
                dev.stannismod.stellurgy.api.satellite.SatelliteProperties props = stack.isEmpty() ? null
                        : dev.stannismod.stellurgy.api.SatelliteRegistry.getSatelliteProperties(stack);
                if (held.length() > 0) {
                    held.append(',');
                }
                held.append("{\"occupied\":").append(!stack.isEmpty())
                        .append(",\"satId\":").append(props == null ? -1L : props.getId()).append('}');
            }
            ProbeShared.send(sender, "{\"ok\":true,\"hatches\":[" + held + "]}");
            return;
        }
        if (args.length >= 6 && "hatch-at".equalsIgnoreCase(args[0])) {
            // satellite hatch-at <dim> <x> <y> <z> <primaryMeta|unresolved|empty> [powerMeta]: place a
            // satellite hatch block at the address, holding what the mode names — a chassis of that
            // primary function, a bare chassis no type resolves, or nothing. The block stays in the
            // world riding no craft, which is the loose-tile arrangement the ship-side release's own
            // clause names; the rocket fixtures cannot make one, because their assembly lifts the
            // source blocks away.
            handleHatchAt(server, sender, args);
            return;
        }
        if (args.length >= 6 && "hatch-load".equalsIgnoreCase(args[0])) {
            // satellite hatch-load <dim> <x> <y> <z> <primaryMeta|unresolved|empty> [powerMeta]: put
            // what the mode names into an EXISTING hatch's slot — the reload between one scenario's
            // presses, so one hatch can serve a release and the press that follows it.
            handleHatchLoad(server, sender, args);
            return;
        }
        if (args.length >= 5 && "hatch-holds".equalsIgnoreCase(args[0])) {
            // satellite hatch-holds <dim> <x> <y> <z>: READS what the hatch tile at the address holds
            // now, through the tile's own inventory — the observable of refuse-and-stay and of a
            // release that took what it held.
            net.minecraft.world.WorldServer world = server.getWorld(ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            net.minecraft.tileentity.TileEntity tile = world == null ? null : world.getTileEntity(new BlockPos(
                    ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0)));
            if (!(tile instanceof dev.stannismod.stellurgy.tile.hatch.TileSatelliteHatch)) {
                ProbeShared.send(sender, "{\"error\":\"no satellite hatch at this address\",\"tile\":"
                        + (tile == null ? "null" : "\"" + tile.getClass().getSimpleName() + "\"") + "}");
                return;
            }
            net.minecraft.item.ItemStack stack = ((dev.stannismod.stellurgy.tile.hatch.TileSatelliteHatch) tile).getStackInSlot(0);
            dev.stannismod.stellurgy.api.satellite.SatelliteProperties held = stack.isEmpty() ? null
                    : dev.stannismod.stellurgy.api.SatelliteRegistry.getSatelliteProperties(stack);
            ProbeShared.send(sender, "{\"ok\":true,\"occupied\":" + !stack.isEmpty()
                    + ",\"satId\":" + (held == null ? -1L : held.getId())
                    + ",\"count\":" + stack.getCount()
                    + ",\"item\":\"" + (stack.isEmpty() || stack.getItem().getRegistryName() == null ? ""
                    : stack.getItem().getRegistryName().toString()) + "\"}");
            return;
        }
        if (args.length >= 2 && "place".equalsIgnoreCase(args[0])) {
            handleSatellitePlace(server, sender, ProbeShared.parseLongOr(args[1], Long.MIN_VALUE));
            return;
        }
        if (args.length >= 2 && "life".equalsIgnoreCase(args[0])) {
            handleSatelliteLife(sender, ProbeShared.parseLongOr(args[1], Long.MIN_VALUE));
            return;
        }
        if (args.length >= 3 && ("accrue".equalsIgnoreCase(args[0]) || "env-dose".equalsIgnoreCase(args[0]))) {
            // satellite accrue <satId> <ticksAfterEpoch>: TRIGGERS production's catch-up of that satellite to its
            // orbit's epoch plus that many ticks (SatelliteLife#bringUpTo) — the space clock is not moved, so
            // the satellite alone is taken into its future. satellite env-dose <satId> <ticksAfterEpoch>: READS
            // the dose the environment production derives for its body gives along its orbit from the epoch to
            // that tick (PlanetEnvironment#accruedDose), and whether there is an environment at all.
            SatelliteBase sat = DimensionManager.getInstance().getSatellite(ProbeShared.parseLongOr(args[1], Long.MIN_VALUE));
            if (sat == null || !sat.getOrbit().isPresent()) {
                ProbeShared.send(sender, "{\"error\":\"no satellite on an orbit with that id\"}");
                return;
            }
            dev.stannismod.stellurgy.api.satellite.SatelliteOrbit orbit = sat.getOrbit().get();
            long to = orbit.epochTick() + ProbeShared.parseLongOr(args[2], 0L);
            if ("accrue".equalsIgnoreCase(args[0])) {
                dev.stannismod.stellurgy.satellite.SatelliteLife.bringUpTo(sat, to);
                ProbeShared.send(sender, "{\"ok\":true,\"segments\":" + sat.lifeProgress().segmentsDone()
                        + ",\"segmentTicks\":" + dev.stannismod.stellurgy.satellite.SatelliteAccrual.segmentTicks(orbit) + "}");
                return;
            }
            java.util.Optional<dev.stannismod.stellurgy.environment.PlanetEnvironment> env =
                    dev.stannismod.stellurgy.satellite.SatelliteLife.environmentAbout(sat);
            ProbeShared.send(sender, "{\"ok\":true,\"environment\":" + env.isPresent() + ",\"dose\":"
                    + (env.isPresent() ? String.valueOf(env.get().accruedDose(orbit, orbit.epochTick(), to)) : "null") + "}");
            return;
        }
        if (args.length >= 4 && "repair".equalsIgnoreCase(args[0])) {
            // satellite repair <satId> <slot> <part|empty>: TRIGGERS a repair in orbit through the panel's own
            // inventory (OrbitalPartsInventory, server side): the part is put into the slot, or the slot is
            // emptied. Answers what the slot holds afterwards.
            SatelliteBase sat = DimensionManager.getInstance().getSatellite(ProbeShared.parseLongOr(args[1], Long.MIN_VALUE));
            if (sat == null) {
                ProbeShared.send(sender, "{\"error\":\"no satellite with that id\"}");
                return;
            }
            int slot = ProbeShared.parseIntOr(args[2], -1);
            dev.stannismod.stellurgy.satellite.OrbitalPartsInventory panel =
                    new dev.stannismod.stellurgy.satellite.OrbitalPartsInventory(sat, true);
            if ("empty".equalsIgnoreCase(args[3])) {
                panel.removeStackFromSlot(slot);
            } else {
                net.minecraft.item.ItemStack part = satellitePart(args[3]);
                if (part.isEmpty()) {
                    ProbeShared.send(sender, "{\"error\":\"unknown part\",\"part\":\"" + ProbeShared.escapeJson(args[3]) + "\"}");
                    return;
                }
                panel.setInventorySlotContents(slot, part);
            }
            net.minecraft.item.ItemStack now = panel.getStackInSlot(slot);
            ProbeShared.send(sender, "{\"ok\":true,\"slot\":" + slot + ",\"item\":"
                    + (now.isEmpty() ? "null" : "\"" + ProbeShared.escapeJson(String.valueOf(now.getItem().getRegistryName())) + "\"")
                    + ",\"meta\":" + now.getMetadata() + "}");
            return;
        }
        if (args.length >= 5 && "leftovers".equalsIgnoreCase(args[0])) {
            // satellite leftovers <dim> <x> <y> <z>: what stands or lies within four blocks of that place —
            // satellite entities of any id, and loose items. A world that is not loaded answers an error.
            net.minecraft.world.WorldServer world = server.getWorld(ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            net.minecraft.util.math.AxisAlignedBB around = new net.minecraft.util.math.AxisAlignedBB(new BlockPos(
                    ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0))).grow(4d);
            int satellites = 0;
            for (dev.stannismod.stellurgy.entity.EntitySatellite e : world.getEntitiesWithinAABB(
                    dev.stannismod.stellurgy.entity.EntitySatellite.class, around)) {
                if (!e.isDead) {
                    satellites++;
                }
            }
            int items = world.getEntitiesWithinAABB(net.minecraft.entity.item.EntityItem.class, around).size();
            ProbeShared.send(sender, "{\"ok\":true,\"satellites\":" + satellites + ",\"items\":" + items + "}");
            return;
        }
        if (args.length >= 3 && "blow".equalsIgnoreCase(args[0])) {
            handleSatelliteBlow(server, sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE), ProbeShared.parseIntOr(args[2], 0));
            return;
        }
        if (args.length >= 5 && "prime-tnt".equalsIgnoreCase(args[0])) {
            // satellite prime-tnt <dim> <x> <y> <z>: a primed TNT entity there, on vanilla's fuse.
            net.minecraft.world.WorldServer world = server.getWorld(ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            net.minecraft.entity.item.EntityTNTPrimed tnt = new net.minecraft.entity.item.EntityTNTPrimed(world,
                    Double.parseDouble(args[2]), Double.parseDouble(args[3]), Double.parseDouble(args[4]), null);
            // Held where it was put: in a cell's void a falling charge would burn out far below its target.
            tnt.setNoGravity(true);
            tnt.motionX = 0d;
            tnt.motionY = 0d;
            tnt.motionZ = 0d;
            boolean spawned = world.spawnEntity(tnt);
            ProbeShared.send(sender, "{\"ok\":" + spawned + ",\"e\":" + tnt.getEntityId() + ",\"fuse\":" + tnt.getFuse() + "}");
            return;
        }
        if (args.length >= 3 && "create".equalsIgnoreCase(args[0])) {
            // satellite create <dim> <typeId> [powerGen] [powerStorage] [maxData] [weight]
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            String typeId = args[2];
            int powerGen = args.length >= 4 ? ProbeShared.parseIntOr(args[3], 100) : 100;
            int powerStorage = args.length >= 5 ? ProbeShared.parseIntOr(args[4], 1000) : 1000;
            int maxData = args.length >= 6 ? ProbeShared.parseIntOr(args[5], 1000) : 1000;
            float weight = args.length >= 7 ? Float.parseFloat(args[6]) : 1.0f;

            DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dim);
            if (props == null) {
                ProbeShared.send(sender, "{\"error\":\"dim not registered\",\"dim\":" + dim + "}");
                return;
            }
            SatelliteBase sat = dev.stannismod.stellurgy.api.SatelliteRegistry.getNewSatellite(typeId);
            if (sat == null) {
                // getNewSatellite returns null for an unregistered id by design;
                // the save/wire path (createFromNBT) drops unresolvable types
                // (C002/C155). `create` needs a real satellite instance to inject
                // properties into, so an unknown type is a clean reject — reported
                // honestly, not dressed up.
                ProbeShared.send(sender, "{\"error\":\"unknown satellite type — getNewSatellite "
                        + "returns null for an unregistered id (createFromNBT drops "
                        + "unresolvable types on load)\",\"type\":\""
                        + ProbeShared.escapeJson(typeId) + "\"}");
                return;
            }
            dev.stannismod.stellurgy.api.satellite.SatelliteProperties sp =
                    new dev.stannismod.stellurgy.api.satellite.SatelliteProperties(
                            powerGen, powerStorage, typeId, maxData, weight);
            long satId = System.nanoTime() & 0x7fffffffffffffffL;
            sp.setId(satId);
            // SatelliteBase.setProperties only accepts ItemStack; inject the
            // properties object directly into the private field via reflection.
            try {
                java.lang.reflect.Field f = dev.stannismod.stellurgy.api.satellite.SatelliteBase
                        .class.getDeclaredField("satelliteProperties");
                f.setAccessible(true);
                f.set(sat, sp);
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"failed to inject satelliteProperties\",\"msg\":\""
                        + ProbeShared.escapeJson(e.getMessage()) + "\"}");
                return;
            }
            sat.setDimensionId(dim);
            // SatelliteBase's constructor sizes the battery off the freshly-
            // built (empty) satelliteProperties and SatelliteData's
            // constructor builds DataStorage with no maxData — neither
            // re-syncs when satelliteProperties is later swapped in via
            // reflection. Mirror what setProperties(ItemStack) would do
            // so the synthetic satellite behaves like a builder-assembled
            // one when tested.
            try {
                java.lang.reflect.Field bf = SatelliteBase.class.getDeclaredField("battery");
                bf.setAccessible(true);
                dev.stannismod.stellurgy.libvulpes.util.UniversalBattery batt =
                        (dev.stannismod.stellurgy.libvulpes.util.UniversalBattery) bf.get(sat);
                batt.setMaxEnergyStored(powerStorage);
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"failed to size battery\",\"msg\":\""
                        + ProbeShared.escapeJson(e.getMessage()) + "\"}");
                return;
            }
            if (sat instanceof dev.stannismod.stellurgy.satellite.SatelliteData) {
                dev.stannismod.stellurgy.satellite.SatelliteData sd =
                        (dev.stannismod.stellurgy.satellite.SatelliteData) sat;
                sd.data.setMaxData(maxData);
            }
            // A satellite is built on a chassis that holds its primary function, as the builder makes it: the
            // primary function is what decides whether it works. A type with no registered primary function
            // (a mission, the spy telescope) gets no chassis, as nothing can build one.
            net.minecraft.item.ItemStack primaryPart = net.minecraft.item.ItemStack.EMPTY;
            for (int meta = 0; meta < 16 && primaryPart.isEmpty(); meta++) {
                net.minecraft.item.ItemStack candidate = new net.minecraft.item.ItemStack(
                        dev.stannismod.stellurgy.api.StellurgyItems.itemSatellitePrimaryFunction, 1, meta);
                dev.stannismod.stellurgy.api.satellite.SatelliteProperties p =
                        dev.stannismod.stellurgy.api.SatelliteRegistry.getSatelliteProperty(candidate);
                if (p != null && typeId.equals(p.getSatelliteType())) {
                    primaryPart = candidate;
                }
            }
            if (!primaryPart.isEmpty()) {
                net.minecraft.item.ItemStack chassis = new net.minecraft.item.ItemStack(
                        dev.stannismod.stellurgy.api.StellurgyItems.itemSatellite);
                dev.stannismod.stellurgy.item.ItemSatellite chassisItem =
                        (dev.stannismod.stellurgy.item.ItemSatellite) chassis.getItem();
                dev.stannismod.stellurgy.libvulpes.util.EmbeddedInventory inv = chassisItem.readInvFromNBT(chassis);
                inv.setInventorySlotContents(0, primaryPart);
                chassisItem.writeInvToNBT(chassis, inv);
                chassisItem.setSatellite(chassis, sp);
                try {
                    java.lang.reflect.Field cf = SatelliteBase.class.getDeclaredField("satellite");
                    cf.setAccessible(true);
                    cf.set(sat, chassis);
                } catch (ReflectiveOperationException e) {
                    ProbeShared.send(sender, "{\"error\":\"failed to put the satellite on its chassis\",\"msg\":\""
                            + ProbeShared.escapeJson(e.getMessage()) + "\"}");
                    return;
                }
            }
            probe.rocketMission.initMissionPersistentNbtIfNeeded(sat);
            props.addSatellite(sat, dim, false);
            // Honest about what was minted: a verb-minted satellite has NO orbit — the only
            // production orbit setter is the rocket's hatch release (EntityRocket#deploySatelliteFromHatch),
            // and a terminal's orbital gate answers NOT_IN_ORBIT before any visibility geometry.
            // The answer says so, instead of letting a test discover it through that gate.
            ProbeShared.send(sender, "{\"ok\":true,\"id\":" + satId + ",\"type\":\"" + ProbeShared.escapeJson(typeId)
                    + "\",\"dim\":" + dim + ",\"powerGen\":" + powerGen
                    + ",\"hasOrbit\":" + sat.getOrbit().isPresent() + "}");
            return;
        }
        if ("types".equalsIgnoreCase(args[0])) {
            // Reflect SatelliteRegistry.registry (private static HashMap<String, Class>)
            // and return the registered satellite type names.
            try {
                java.lang.reflect.Field f = dev.stannismod.stellurgy.api.SatelliteRegistry
                        .class.getDeclaredField("registry");
                f.setAccessible(true);
                @SuppressWarnings("unchecked")
                Map<String, Class<?>> registry = (Map<String, Class<?>>) f.get(null);
                java.util.Set<String> sorted = new java.util.TreeSet<>(registry.keySet());
                StringBuilder builder = new StringBuilder("{\"satelliteTypes\":[");
                boolean first = true;
                for (String type : sorted) {
                    if (!first) builder.append(',');
                    first = false;
                    builder.append('"').append(ProbeShared.escapeJson(type)).append('"');
                }
                builder.append("]}");
                ProbeShared.send(sender, builder.toString());
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"reflection failed\",\"msg\":\"" + ProbeShared.escapeJson(e.getMessage()) + "\"}");
            }
            return;
        }
        if ("list".equalsIgnoreCase(args[0]) && args.length >= 2) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dim);
            if (props == null) {
                ProbeShared.send(sender, "{\"error\":\"dim not registered\",\"dim\":" + dim + "}");
                return;
            }
            // satellites is a private HashMap<Long, SatelliteBase> — expose ids via reflection.
            try {
                java.lang.reflect.Field f = DimensionProperties.class.getDeclaredField("satellites");
                f.setAccessible(true);
                @SuppressWarnings("unchecked")
                Map<Long, SatelliteBase> satMap = (Map<Long, SatelliteBase>) f.get(props);
                StringBuilder builder = new StringBuilder("{\"dim\":").append(dim).append(",\"satellites\":[");
                boolean first = true;
                for (Map.Entry<Long, SatelliteBase> entry : satMap.entrySet()) {
                    if (!first) builder.append(',');
                    first = false;
                    SatelliteBase sat = entry.getValue();
                    builder.append("{\"id\":").append(entry.getKey())
                            .append(",\"type\":\"").append(ProbeShared.escapeJson(sat.getProperties().getSatelliteType()))
                            .append("\",\"powerGen\":").append(sat.getProperties().getPowerGeneration())
                            .append('}');
                }
                builder.append("]}");
                ProbeShared.send(sender, builder.toString());
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"reflection failed\",\"msg\":\"" + ProbeShared.escapeJson(e.getMessage()) + "\"}");
            }
            return;
        }
        if ("info".equalsIgnoreCase(args[0]) && args.length >= 3) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            long satId = ProbeShared.parseLongOr(args[2], Long.MIN_VALUE);
            DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dim);
            if (props == null) {
                ProbeShared.send(sender, "{\"error\":\"dim not registered\",\"dim\":" + dim + "}");
                return;
            }
            SatelliteBase sat = props.getSatellite(satId);
            if (sat == null) {
                ProbeShared.send(sender, "{\"error\":\"satellite not found\",\"dim\":" + dim + ",\"id\":" + satId + "}");
                return;
            }
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("id", sat.getId());
            info.put("dim", sat.getDimensionId());
            info.put("type", sat.getProperties().getSatelliteType());
            info.put("powerGen", sat.getProperties().getPowerGeneration());
            info.put("powerStorage", sat.getProperties().getPowerStorage());
            info.put("maxData", sat.getProperties().getMaxDataStorage());
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        if ("imprint-terminal".equalsIgnoreCase(args[0]) && args.length >= 6) {
            // imprint-terminal <dim> <x> <y> <z> <satId>
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            long satId = ProbeShared.parseLongOr(args[5], Long.MIN_VALUE);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (!(tile instanceof dev.stannismod.stellurgy.tile.satellite.TileSatelliteTerminal)) {
                ProbeShared.send(sender, "{\"error\":\"tile not TileSatelliteTerminal\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dim);
            SatelliteBase sat = props == null ? null : props.getSatellite(satId);
            if (sat == null) {
                ProbeShared.send(sender, "{\"error\":\"satellite not registered\",\"dim\":" + dim
                        + ",\"id\":" + satId + "}");
                return;
            }
            net.minecraft.item.ItemStack chip = new net.minecraft.item.ItemStack(
                    dev.stannismod.stellurgy.api.StellurgyItems.itemSatelliteIdChip);
            // ItemSatelliteIdentificationChip.setSatellite mutates a NBT
            // reference but does NOT call stack.setTagCompound when the stack
            // is freshly created with no tag — the writes get discarded.
            // Pre-attach an empty NBT so setSatellite's writes stick.
            chip.setTagCompound(new net.minecraft.nbt.NBTTagCompound());
            ((dev.stannismod.stellurgy.item.ItemSatelliteIdentificationChip)
                    dev.stannismod.stellurgy.api.StellurgyItems.itemSatelliteIdChip)
                    .setSatellite(chip, sat);
            ((net.minecraft.inventory.IInventory) tile).setInventorySlotContents(0, chip);
            ProbeShared.send(sender, "{\"ok\":true,\"chipSlot\":0,\"satId\":" + satId + "}");
            return;
        }
        if ("terminal-info".equalsIgnoreCase(args[0]) && args.length >= 5) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (!(tile instanceof dev.stannismod.stellurgy.tile.satellite.TileSatelliteTerminal)) {
                ProbeShared.send(sender, "{\"error\":\"tile not TileSatelliteTerminal\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            dev.stannismod.stellurgy.tile.satellite.TileSatelliteTerminal terminal =
                    (dev.stannismod.stellurgy.tile.satellite.TileSatelliteTerminal) tile;
            SatelliteBase linked = terminal.getSatelliteFromSlot(0);
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("hasChip", !((net.minecraft.inventory.IInventory) tile).getStackInSlot(0).isEmpty());
            info.put("terminalData", terminal.getDataObject().getData());
            info.put("terminalDataType", terminal.getDataObject().getDataType().name());
            info.put("terminalEnergy", terminal.getUniversalEnergyStored());
            if (linked == null) {
                info.put("linkedSatelliteId", -1);
                info.put("linkedType", "null");
            } else {
                info.put("linkedSatelliteId", linked.getId());
                info.put("linkedType", linked.getProperties().getSatelliteType());
                info.put("linkedDim", linked.getDimensionId());
            }
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        if ("tick".equalsIgnoreCase(args[0]) && args.length >= 4) {
            // /stellurgytest satellite tick <dim> <satId> <ticks>
            //
            // Directly invokes SatelliteBase.tickEntity() N times on the
            // satellite, bypassing the world tick scheduler. Each call
            // also advances the overworld's totalWorldTime by 1 — this
            // is what SatelliteData subclasses query through
            // Stellurgy.proxy.getWorldTimeUniversal(0) for their
            // % collectionTime == 0 data-gate. Without the bump, the
            // gate either always-fires or never-fires across the whole
            // batch depending on starting worldTime, which makes
            // SatelliteData accumulation tests non-deterministic.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            long satId = ProbeShared.parseLongOr(args[2], Long.MIN_VALUE);
            int ticks = ProbeShared.parseIntOr(args[3], 1);
            DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dim);
            if (props == null) {
                ProbeShared.send(sender, "{\"error\":\"dim not registered\",\"dim\":" + dim + "}");
                return;
            }
            SatelliteBase sat = props.getSatellite(satId);
            if (sat == null) {
                ProbeShared.send(sender, "{\"error\":\"satellite not found\",\"dim\":" + dim + ",\"id\":" + satId + "}");
                return;
            }
            net.minecraft.world.WorldServer overworld = server.getWorld(0);
            long startTime = overworld == null ? -1 : overworld.getTotalWorldTime();
            // Capture pre-tick battery/data snapshots BEFORE the loop, then
            // post-tick AFTER, both on the same server thread call. Tests
            // can assert on the delta (preStored->postStored, preData->postData)
            // to nail down the per-tick contract without contamination from
            // background DimensionManager.tickDimensions ticks that fire
            // between probe invocations.
            dev.stannismod.stellurgy.libvulpes.util.UniversalBattery batt = null;
            try {
                java.lang.reflect.Field bf = dev.stannismod.stellurgy.api.satellite.SatelliteBase
                        .class.getDeclaredField("battery");
                bf.setAccessible(true);
                batt = (dev.stannismod.stellurgy.libvulpes.util.UniversalBattery) bf.get(sat);
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"battery reflection failed\",\"msg\":\""
                        + ProbeShared.escapeJson(e.getMessage()) + "\"}");
                return;
            }
            long preStored = batt.getUniversalEnergyStored();
            long preData = -1L;
            if (sat instanceof dev.stannismod.stellurgy.satellite.SatelliteData) {
                preData = ((dev.stannismod.stellurgy.satellite.SatelliteData) sat).data.getData();
            }
            int actualTicked = 0;
            try {
                for (int i = 0; i < ticks; i++) {
                    if (overworld != null) {
                        overworld.getWorldInfo().setWorldTotalTime(startTime + i + 1);
                    }
                    sat.tickEntity();
                    actualTicked++;
                }
            } catch (RuntimeException e) {
                ProbeShared.send(sender, "{\"error\":\"tickEntity threw after " + actualTicked + " ticks: "
                        + ProbeShared.escapeJson(e.getClass().getSimpleName() + ": " + e.getMessage()) + "\"}");
                return;
            } finally {
                if (overworld != null) overworld.getWorldInfo().setWorldTotalTime(startTime);
            }
            long postStored = batt.getUniversalEnergyStored();
            long postData = -1L;
            if (sat instanceof dev.stannismod.stellurgy.satellite.SatelliteData) {
                postData = ((dev.stannismod.stellurgy.satellite.SatelliteData) sat).data.getData();
            }
            ProbeShared.send(sender, "{\"ok\":true,\"id\":" + satId + ",\"dim\":" + dim
                    + ",\"ticked\":" + actualTicked
                    + ",\"preStored\":" + preStored
                    + ",\"postStored\":" + postStored
                    + ",\"preData\":" + preData
                    + ",\"postData\":" + postData
                    + ",\"satClass\":\"" + sat.getClass().getName() + "\"}");
            return;
        }
        if ("battery".equalsIgnoreCase(args[0]) && args.length >= 3) {
            // /stellurgytest satellite battery <dim> <satId>
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            long satId = ProbeShared.parseLongOr(args[2], Long.MIN_VALUE);
            DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dim);
            if (props == null) {
                ProbeShared.send(sender, "{\"error\":\"dim not registered\",\"dim\":" + dim + "}");
                return;
            }
            SatelliteBase sat = props.getSatellite(satId);
            if (sat == null) {
                ProbeShared.send(sender, "{\"error\":\"satellite not found\",\"dim\":" + dim + ",\"id\":" + satId + "}");
                return;
            }
            // SatelliteBase.battery is protected — reach it via reflection so
            // future probe additions don't need a getter on the public API.
            try {
                java.lang.reflect.Field bf = dev.stannismod.stellurgy.api.satellite.SatelliteBase
                        .class.getDeclaredField("battery");
                bf.setAccessible(true);
                dev.stannismod.stellurgy.libvulpes.util.UniversalBattery batt =
                        (dev.stannismod.stellurgy.libvulpes.util.UniversalBattery) bf.get(sat);
                ProbeShared.send(sender, "{\"ok\":true,\"id\":" + satId
                        + ",\"stored\":" + batt.getUniversalEnergyStored()
                        + ",\"max\":" + batt.getMaxEnergyStored() + "}");
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"reflection failed\",\"msg\":\""
                        + ProbeShared.escapeJson(e.getMessage()) + "\"}");
            }
            return;
        }
        if ("data".equalsIgnoreCase(args[0]) && args.length >= 3) {
            // /stellurgytest satellite data <dim> <satId>
            //
            // SatelliteData family only — exposes the DataStorage state
            // (current data points, max, data type). Errors out cleanly
            // for non-SatelliteData satellites so tests can use this as
            // a class-family probe too.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            long satId = ProbeShared.parseLongOr(args[2], Long.MIN_VALUE);
            DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dim);
            if (props == null) {
                ProbeShared.send(sender, "{\"error\":\"dim not registered\",\"dim\":" + dim + "}");
                return;
            }
            SatelliteBase sat = props.getSatellite(satId);
            if (sat == null) {
                ProbeShared.send(sender, "{\"error\":\"satellite not found\",\"dim\":" + dim + ",\"id\":" + satId + "}");
                return;
            }
            if (!(sat instanceof dev.stannismod.stellurgy.satellite.SatelliteData)) {
                ProbeShared.send(sender, "{\"error\":\"not a SatelliteData subclass\",\"satClass\":\""
                        + sat.getClass().getName() + "\"}");
                return;
            }
            dev.stannismod.stellurgy.satellite.SatelliteData sd =
                    (dev.stannismod.stellurgy.satellite.SatelliteData) sat;
            dev.stannismod.stellurgy.api.DataStorage ds = sd.data;
            // Emit the enum name() (stable identifier) rather than
            // toString() which returns the "data.<lc>.name" localization
            // key. Tests pin against the type identity, not the
            // display string.
            ProbeShared.send(sender, "{\"ok\":true,\"id\":" + satId
                    + ",\"data\":" + ds.getData()
                    + ",\"maxData\":" + ds.getMaxData()
                    + ",\"dataType\":\"" + ds.getDataType().name() + "\"}");
            return;
        }
        if ("markers".equalsIgnoreCase(args[0]) && args.length >= 3) {
            // /stellurgytest satellite markers <dim> <satId> — exposes marker
            // interfaces relevant for per-type contract tests
            // (IUniversalEnergyTransmitter, IUniversalEnergy, etc.).
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            long satId = ProbeShared.parseLongOr(args[2], Long.MIN_VALUE);
            DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dim);
            if (props == null) {
                ProbeShared.send(sender, "{\"error\":\"dim not registered\",\"dim\":" + dim + "}");
                return;
            }
            SatelliteBase sat = props.getSatellite(satId);
            if (sat == null) {
                ProbeShared.send(sender, "{\"error\":\"satellite not found\",\"dim\":" + dim + ",\"id\":" + satId + "}");
                return;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"id\":" + satId
                    + ",\"satClass\":\"" + sat.getClass().getName() + "\""
                    + ",\"canTick\":" + sat.canTick()
                    + ",\"isUniversalEnergyTransmitter\":"
                    + (sat instanceof dev.stannismod.stellurgy.libvulpes.api.IUniversalEnergyTransmitter)
                    + ",\"isUniversalEnergy\":"
                    + (sat instanceof dev.stannismod.stellurgy.libvulpes.api.IUniversalEnergy)
                    + ",\"isSatelliteData\":"
                    + (sat instanceof dev.stannismod.stellurgy.satellite.SatelliteData) + "}");
            return;
        }
        if ("force-charge".equalsIgnoreCase(args[0]) && args.length >= 4) {
            // /stellurgytest satellite force-charge <dim> <satId> <amount> —
            // injects energy directly into the battery (battery.acceptEnergy
            // with simulate=false). Used to pre-charge the BiomeChanger /
            // WeatherController above their per-action threshold without
            // having to spin many ticks.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            long satId = ProbeShared.parseLongOr(args[2], Long.MIN_VALUE);
            int amount = ProbeShared.parseIntOr(args[3], 0);
            DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dim);
            if (props == null) {
                ProbeShared.send(sender, "{\"error\":\"dim not registered\",\"dim\":" + dim + "}");
                return;
            }
            SatelliteBase sat = props.getSatellite(satId);
            if (sat == null) {
                ProbeShared.send(sender, "{\"error\":\"satellite not found\",\"dim\":" + dim + ",\"id\":" + satId + "}");
                return;
            }
            try {
                java.lang.reflect.Field bf = dev.stannismod.stellurgy.api.satellite.SatelliteBase
                        .class.getDeclaredField("battery");
                bf.setAccessible(true);
                dev.stannismod.stellurgy.libvulpes.util.UniversalBattery batt =
                        (dev.stannismod.stellurgy.libvulpes.util.UniversalBattery) bf.get(sat);
                int accepted = batt.acceptEnergy(amount, false);
                ProbeShared.send(sender, "{\"ok\":true,\"id\":" + satId + ",\"accepted\":" + accepted
                        + ",\"stored\":" + batt.getUniversalEnergyStored() + "}");
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"reflection failed\",\"msg\":\""
                        + ProbeShared.escapeJson(e.getMessage()) + "\"}");
            }
            return;
        }
        if ("biome-add-pos".equalsIgnoreCase(args[0]) && args.length >= 6) {
            // /stellurgytest satellite biome-add-pos <dim> <satId> <x> <y> <z>
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            long satId = ProbeShared.parseLongOr(args[2], Long.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[3], 0);
            int y = ProbeShared.parseIntOr(args[4], 0);
            int z = ProbeShared.parseIntOr(args[5], 0);
            DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dim);
            if (props == null) {
                ProbeShared.send(sender, "{\"error\":\"dim not registered\",\"dim\":" + dim + "}");
                return;
            }
            SatelliteBase sat = props.getSatellite(satId);
            if (!(sat instanceof dev.stannismod.stellurgy.satellite.SatelliteBiomeChanger)) {
                ProbeShared.send(sender, "{\"error\":\"not a SatelliteBiomeChanger\",\"satClass\":\""
                        + (sat == null ? "null" : sat.getClass().getName()) + "\"}");
                return;
            }
            ((dev.stannismod.stellurgy.satellite.SatelliteBiomeChanger) sat).addBlockToList(
                    new dev.stannismod.stellurgy.libvulpes.util.HashedBlockPosition(x, y, z));
            ProbeShared.send(sender, "{\"ok\":true,\"id\":" + satId + ",\"added\":[" + x + "," + y + "," + z + "]}");
            return;
        }
        if ("biome-set".equalsIgnoreCase(args[0]) && args.length >= 4) {
            // /stellurgytest satellite biome-set <dim> <satId> <biomeId>
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            long satId = ProbeShared.parseLongOr(args[2], Long.MIN_VALUE);
            int biomeIdInt = ProbeShared.parseIntOr(args[3], -1);
            DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dim);
            if (props == null) {
                ProbeShared.send(sender, "{\"error\":\"dim not registered\",\"dim\":" + dim + "}");
                return;
            }
            SatelliteBase sat = props.getSatellite(satId);
            if (!(sat instanceof dev.stannismod.stellurgy.satellite.SatelliteBiomeChanger)) {
                ProbeShared.send(sender, "{\"error\":\"not a SatelliteBiomeChanger\"}");
                return;
            }
            net.minecraft.world.biome.Biome b = net.minecraft.world.biome.Biome.getBiome(biomeIdInt);
            if (b == null) {
                ProbeShared.send(sender, "{\"error\":\"unknown biome id\",\"id\":" + biomeIdInt + "}");
                return;
            }
            ((dev.stannismod.stellurgy.satellite.SatelliteBiomeChanger) sat).setBiome(b);
            ProbeShared.send(sender, "{\"ok\":true,\"id\":" + satId + ",\"biomeId\":" + biomeIdInt
                    + ",\"biomeName\":\"" + ProbeShared.escapeJson(b.getRegistryName().toString()) + "\"}");
            return;
        }
        if ("biome-list-size".equalsIgnoreCase(args[0]) && args.length >= 3) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            long satId = ProbeShared.parseLongOr(args[2], Long.MIN_VALUE);
            DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dim);
            SatelliteBase sat = props == null ? null : props.getSatellite(satId);
            if (!(sat instanceof dev.stannismod.stellurgy.satellite.SatelliteBiomeChanger)) {
                ProbeShared.send(sender, "{\"error\":\"not a SatelliteBiomeChanger\"}");
                return;
            }
            try {
                java.lang.reflect.Field lf = dev.stannismod.stellurgy.satellite.SatelliteBiomeChanger
                        .class.getDeclaredField("toChangeList");
                lf.setAccessible(true);
                java.util.List<?> list = (java.util.List<?>) lf.get(sat);
                ProbeShared.send(sender, "{\"ok\":true,\"id\":" + satId + ",\"listSize\":" + list.size() + "}");
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"reflection failed\",\"msg\":\""
                        + ProbeShared.escapeJson(e.getMessage()) + "\"}");
            }
            return;
        }
        if ("weather-add-pos".equalsIgnoreCase(args[0]) && args.length >= 6) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            long satId = ProbeShared.parseLongOr(args[2], Long.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[3], 0);
            int y = ProbeShared.parseIntOr(args[4], 0);
            int z = ProbeShared.parseIntOr(args[5], 0);
            DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dim);
            SatelliteBase sat = props == null ? null : props.getSatellite(satId);
            if (!(sat instanceof SatelliteWeatherController)) {
                ProbeShared.send(sender, "{\"error\":\"not a SatelliteWeatherController\"}");
                return;
            }
            try {
                java.lang.reflect.Field vf = SatelliteWeatherController
                        .class.getDeclaredField("viable_positions");
                vf.setAccessible(true);
                @SuppressWarnings("unchecked")
                java.util.List<BlockPos> list = (java.util.List<BlockPos>) vf.get(sat);
                list.add(new BlockPos(x, y, z));
                ProbeShared.send(sender, "{\"ok\":true,\"id\":" + satId + ",\"added\":[" + x + "," + y + "," + z
                        + "],\"listSize\":" + list.size() + "}");
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"reflection failed\",\"msg\":\""
                        + ProbeShared.escapeJson(e.getMessage()) + "\"}");
            }
            return;
        }
        if ("weather-mode".equalsIgnoreCase(args[0]) && args.length >= 4) {
            // /stellurgytest satellite weather-mode <dim> <satId> <mode> [update-last]
            //
            // update-last defaults to true -> also bumps last_mode_id so the
            // next tick does NOT enter the "mode changed, clear list"
            // branch. Set to false when the test wants to pin exactly
            // that branch.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            long satId = ProbeShared.parseLongOr(args[2], Long.MIN_VALUE);
            int mode = ProbeShared.parseIntOr(args[3], 0);
            boolean updateLast = args.length < 5 || Boolean.parseBoolean(args[4]);
            DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dim);
            SatelliteBase sat = props == null ? null : props.getSatellite(satId);
            if (!(sat instanceof SatelliteWeatherController)) {
                ProbeShared.send(sender, "{\"error\":\"not a SatelliteWeatherController\"}");
                return;
            }
            SatelliteWeatherController wc =
                    (SatelliteWeatherController) sat;
            wc.mode_id = mode;
            if (updateLast) wc.last_mode_id = mode;
            ProbeShared.send(sender, "{\"ok\":true,\"id\":" + satId + ",\"mode_id\":" + mode
                    + ",\"last_mode_id\":" + wc.last_mode_id + "}");
            return;
        }
        if ("weather-discard-test".equalsIgnoreCase(args[0]) && args.length >= 8) {
            // /stellurgytest satellite weather-discard-test <dim> <satId>
            //                                         <newMode> <baseX> <y> <z> <numPositions>
            //
            // Atomic compound probe — all four operations run on the
            // server thread within ONE command dispatch, so no
            // DimensionManager background tick can interleave:
            //   1. set mode_id = last_mode_id = 0 (synced baseline)
            //   2. add N AIR-targeting positions to viable_positions
            //   3. set mode_id = newMode (now last_mode_id (0) != mode_id)
            //   4. invoke sat.tickEntity() once — the mismatch fires
            //      the clear-on-mode-change branch BEFORE either old
            //      or new mode runs against the queue
            //
            // Used to pin the contract "mode change between queue-build
            // and tick discards queued work" — the visible-block-state
            // assertion lives in the test; this probe just guarantees
            // the race-free server-thread atomicity.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            long satId = ProbeShared.parseLongOr(args[2], Long.MIN_VALUE);
            int newMode = ProbeShared.parseIntOr(args[3], 0);
            int baseX = ProbeShared.parseIntOr(args[4], 0);
            int y = ProbeShared.parseIntOr(args[5], 0);
            int z = ProbeShared.parseIntOr(args[6], 0);
            int n = ProbeShared.parseIntOr(args[7], 1);
            DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dim);
            SatelliteBase sat = props == null ? null : props.getSatellite(satId);
            if (!(sat instanceof SatelliteWeatherController)) {
                ProbeShared.send(sender, "{\"error\":\"not a SatelliteWeatherController\"}");
                return;
            }
            SatelliteWeatherController wc =
                    (SatelliteWeatherController) sat;
            try {
                java.lang.reflect.Field vf = SatelliteWeatherController
                        .class.getDeclaredField("viable_positions");
                vf.setAccessible(true);
                @SuppressWarnings("unchecked")
                java.util.List<BlockPos> list = (java.util.List<BlockPos>) vf.get(wc);
                list.clear();
                wc.mode_id = 0;
                wc.last_mode_id = 0;
                for (int i = 0; i < n; i++) {
                    list.add(new BlockPos(baseX + i, y, z));
                }
                wc.mode_id = newMode;
                // Single atomic tickEntity — the mismatch branch fires
                // inside it.
                wc.tickEntity();
                ProbeShared.send(sender, "{\"ok\":true,\"id\":" + satId + ",\"mode_id\":"
                        + wc.mode_id + ",\"last_mode_id\":" + wc.last_mode_id + "}");
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"reflection failed\",\"msg\":\""
                        + ProbeShared.escapeJson(e.getMessage()) + "\"}");
            }
            return;
        }
        if ("poslist-size".equalsIgnoreCase(args[0]) && args.length >= 3) {
            // /stellurgytest satellite poslist-size <dim> <satId> — save-format view
            // of a SatelliteBiomeChanger's queued positions (posList ints).
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            long satId = ProbeShared.parseLongOr(args[2], Long.MIN_VALUE);
            DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dim);
            SatelliteBase sat = props == null ? null : props.getSatellite(satId);
            if (sat == null) {
                ProbeShared.send(sender, "{\"error\":\"satellite not found\",\"dim\":" + dim + ",\"satId\":" + satId + "}");
                return;
            }
            net.minecraft.nbt.NBTTagCompound snap = new net.minecraft.nbt.NBTTagCompound();
            sat.writeToNBT(snap);
            int size = snap.getIntArray("posList").length;
            ProbeShared.send(sender, "{\"ok\":true,\"satId\":" + satId + ",\"posListSize\":" + size + "}");
            return;
        }
        if ("weather-list-size".equalsIgnoreCase(args[0]) && args.length >= 3) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            long satId = ProbeShared.parseLongOr(args[2], Long.MIN_VALUE);
            DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dim);
            SatelliteBase sat = props == null ? null : props.getSatellite(satId);
            if (!(sat instanceof SatelliteWeatherController)) {
                ProbeShared.send(sender, "{\"error\":\"not a SatelliteWeatherController\"}");
                return;
            }
            try {
                java.lang.reflect.Field vf = SatelliteWeatherController
                        .class.getDeclaredField("viable_positions");
                vf.setAccessible(true);
                java.util.List<?> list = (java.util.List<?>) vf.get(sat);
                ProbeShared.send(sender, "{\"ok\":true,\"id\":" + satId + ",\"listSize\":" + list.size() + "}");
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"reflection failed\",\"msg\":\""
                        + ProbeShared.escapeJson(e.getMessage()) + "\"}");
            }
            return;
        }
        if ("weather-info".equalsIgnoreCase(args[0]) && args.length >= 3) {
            // /stellurgytest satellite weather-info <dim> <satId> — read the live
            // SatelliteWeatherController's server-authoritative fields. Used to
            // assert the outcome of weather-apply (C048): the server must have
            // clamped the client-supplied values.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            long satId = ProbeShared.parseLongOr(args[2], Long.MIN_VALUE);
            DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dim);
            SatelliteBase sat = props == null ? null : props.getSatellite(satId);
            if (!(sat instanceof SatelliteWeatherController)) {
                ProbeShared.send(sender, "{\"error\":\"not a SatelliteWeatherController\"}");
                return;
            }
            SatelliteWeatherController wc =
                    (SatelliteWeatherController) sat;
            ProbeShared.send(sender, "{\"ok\":true,\"id\":" + satId + ",\"mode_id\":" + wc.mode_id
                    + ",\"floodlevel\":" + wc.floodlevel
                    + ",\"last_mode_id\":" + wc.last_mode_id + "}");
            return;
        }
        if ("weather-apply".equalsIgnoreCase(args[0]) && args.length >= 5) {
            // /stellurgytest satellite weather-apply <dim> <satId> <mode_id> <floodlevel> [last_mode_id]
            //
            // Repro for C048: drive the REAL server-side receive path of a
            // PacketItemModifcation for an ItemWeatherController — encode the
            // three ints into a ByteBuf exactly as a (possibly hacked) client
            // would, then run the item's readDataFromNetwork -> useNetworkData.
            // A well-behaved client clamps mode_id to {0,1,2} and floodlevel to
            // 1..180 on the button path; this probe writes arbitrary values to
            // prove the SERVER applies them without re-validating.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            long satId = ProbeShared.parseLongOr(args[2], Long.MIN_VALUE);
            int mode = ProbeShared.parseIntOr(args[3], 0);
            int flood = ProbeShared.parseIntOr(args[4], 0);
            int lastMode = args.length >= 6 ? ProbeShared.parseIntOr(args[5], 0) : 0;
            DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dim);
            SatelliteBase sat = props == null ? null : props.getSatellite(satId);
            if (!(sat instanceof SatelliteWeatherController)) {
                ProbeShared.send(sender, "{\"error\":\"not a SatelliteWeatherController\"}");
                return;
            }
            net.minecraft.item.ItemStack stack = new net.minecraft.item.ItemStack(
                    dev.stannismod.stellurgy.api.StellurgyItems.itemWeatherController);
            dev.stannismod.stellurgy.item.ItemWeatherController item =
                    (dev.stannismod.stellurgy.item.ItemWeatherController)
                            dev.stannismod.stellurgy.api.StellurgyItems.itemWeatherController;
            item.setSatellite(stack, sat);
            io.netty.buffer.ByteBuf buf = io.netty.buffer.Unpooled.buffer();
            buf.writeInt(mode);
            buf.writeInt(flood);
            buf.writeInt(lastMode);
            net.minecraft.nbt.NBTTagCompound nbt = new net.minecraft.nbt.NBTTagCompound();
            // Server receive path: decode the wire bytes, then apply to the
            // authoritative satellite. This is exactly what the packet handler
            // does when a PacketItemModifcation arrives on the server.
            item.readDataFromNetwork(buf, (byte) 0, nbt, stack);
            item.useNetworkData(null, net.minecraftforge.fml.relauncher.Side.SERVER,
                    (byte) 0, nbt, stack);
            SatelliteWeatherController wc =
                    (SatelliteWeatherController) sat;
            ProbeShared.send(sender, "{\"ok\":true,\"id\":" + satId
                    + ",\"sentMode\":" + mode + ",\"sentFlood\":" + flood
                    + ",\"mode_id\":" + wc.mode_id
                    + ",\"floodlevel\":" + wc.floodlevel
                    + ",\"last_mode_id\":" + wc.last_mode_id + "}");
            return;
        }
        if ("weather-tick-unloaded".equalsIgnoreCase(args[0]) && args.length >= 3) {
            // /stellurgytest satellite weather-tick-unloaded <dim> <satId>
            //
            // Repro for C062: drive the REAL SatelliteWeatherController.tickEntity
            // against a null world. getWorld(dimId) returns null for an unloaded
            // dimension, and the natural tick loop (DimensionManager.tickDimensions
            // iterates getLoadedDimensions()==getRegisteredDimensions(), so it
            // ticks satellites of unloaded dims too) has NO try/catch — an NPE
            // here crashes the server tick. We point the satellite at a
            // definitely-unloaded dim id and invoke tickEntity() directly; any
            // NPE propagates to the top-level execute() catch as an error JSON
            // (production would crash instead).
            //
            // ATOMICITY (mirrors weather-discard-test): the queue setup and the
            // tick MUST run inside this single command dispatch. If the caller
            // seeded viable_positions via a separate command, the background
            // DimensionManager tick (dim 0 is loaded, world != null) drains the
            // queue first and the null-world deref path is never reached. So we
            // set mode 0 (that branch derefs ONLY world, not Stellurgy props),
            // last_mode_id==mode_id (skip the clear-on-change branch) and queue
            // one fresh position here, all on the server thread with no yield.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            long satId = ProbeShared.parseLongOr(args[2], Long.MIN_VALUE);
            DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dim);
            SatelliteBase sat = props == null ? null : props.getSatellite(satId);
            if (!(sat instanceof SatelliteWeatherController)) {
                ProbeShared.send(sender, "{\"error\":\"not a SatelliteWeatherController\"}");
                return;
            }
            SatelliteWeatherController wc =
                    (SatelliteWeatherController) sat;
            // Find a dim id whose Forge WorldServer is genuinely not loaded.
            int unloaded = 0x40000000;
            while (net.minecraftforge.common.DimensionManager.getWorld(unloaded) != null) unloaded++;
            int origDim = sat.getDimensionId();
            int listSizeBefore;
            int listSizeAfter;
            try {
                java.lang.reflect.Field vf = SatelliteWeatherController
                        .class.getDeclaredField("viable_positions");
                vf.setAccessible(true);
                @SuppressWarnings("unchecked")
                java.util.List<BlockPos> list = (java.util.List<BlockPos>) vf.get(wc);
                list.clear();
                wc.mode_id = 0;
                wc.last_mode_id = 0;
                list.add(new BlockPos(100, 64, 100));
                listSizeBefore = list.size();
                try {
                    sat.setDimensionId(unloaded);
                    sat.tickEntity(); // real production method — NPE here on the buggy build
                } finally {
                    sat.setDimensionId(origDim);
                }
                // Reached only when tickEntity did NOT throw (post-fix null guard):
                // the guard returns before consuming any viable_positions entry.
                listSizeAfter = list.size();
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"reflection failed\",\"msg\":\""
                        + ProbeShared.escapeJson(e.getMessage()) + "\"}");
                return;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"id\":" + satId + ",\"unloadedDim\":" + unloaded
                    + ",\"listSizeBefore\":" + listSizeBefore
                    + ",\"listSizeAfter\":" + listSizeAfter + "}");
            return;
        }
        if ("biome-null".equalsIgnoreCase(args[0]) && args.length >= 3) {
            // /stellurgytest satellite biome-null <dim> <satId> — sets the
            // BiomeChanger's biomeId to null via reflection. Pins the
            // BiomeHandler.terraform null-guard ("if (biomeId == null) return;").
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            long satId = ProbeShared.parseLongOr(args[2], Long.MIN_VALUE);
            DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dim);
            SatelliteBase sat = props == null ? null : props.getSatellite(satId);
            if (!(sat instanceof dev.stannismod.stellurgy.satellite.SatelliteBiomeChanger)) {
                ProbeShared.send(sender, "{\"error\":\"not a SatelliteBiomeChanger\"}");
                return;
            }
            try {
                java.lang.reflect.Field bf = dev.stannismod.stellurgy.satellite.SatelliteBiomeChanger
                        .class.getDeclaredField("biomeId");
                bf.setAccessible(true);
                bf.set(sat, null);
                ProbeShared.send(sender, "{\"ok\":true,\"id\":" + satId + ",\"biomeId\":null}");
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"reflection failed\",\"msg\":\""
                        + ProbeShared.escapeJson(e.getMessage()) + "\"}");
            }
            return;
        }
        if ("ticking-list".equalsIgnoreCase(args[0]) && args.length >= 2) {
            // /stellurgytest satellite ticking-list <dim> — exposes the
            // DimensionProperties.tickingSatellites map (satellites that
            // canTick=true at register-time). Anything in `satellites`
            // map but NOT here pins the canTick-gates-registration
            // contract.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dim);
            if (props == null) {
                ProbeShared.send(sender, "{\"error\":\"dim not registered\",\"dim\":" + dim + "}");
                return;
            }
            try {
                java.lang.reflect.Field f = DimensionProperties.class.getDeclaredField("tickingSatellites");
                f.setAccessible(true);
                @SuppressWarnings("unchecked")
                Map<Long, SatelliteBase> map = (Map<Long, SatelliteBase>) f.get(props);
                StringBuilder builder = new StringBuilder("{\"dim\":").append(dim)
                        .append(",\"size\":").append(map.size())
                        .append(",\"ids\":[");
                boolean first = true;
                for (Long id : map.keySet()) {
                    if (!first) builder.append(',');
                    first = false;
                    builder.append(id);
                }
                builder.append("]}");
                ProbeShared.send(sender, builder.toString());
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"reflection failed\",\"msg\":\""
                        + ProbeShared.escapeJson(e.getMessage()) + "\"}");
            }
            return;
        }
        if ("set-dead".equalsIgnoreCase(args[0]) && args.length >= 3) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            long satId = ProbeShared.parseLongOr(args[2], Long.MIN_VALUE);
            DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dim);
            SatelliteBase sat = props == null ? null : props.getSatellite(satId);
            if (sat == null) {
                ProbeShared.send(sender, "{\"error\":\"satellite not found\",\"dim\":" + dim + ",\"id\":" + satId + "}");
                return;
            }
            sat.setDead();
            ProbeShared.send(sender, "{\"ok\":true,\"id\":" + satId + ",\"isDead\":" + sat.isDead() + "}");
            return;
        }
        if ("force-tick-dim".equalsIgnoreCase(args[0]) && args.length >= 2) {
            // /stellurgytest satellite force-tick-dim <dim> — invokes
            // DimensionProperties.tick() directly. Used to drive the
            // isDead-removal branch deterministically (instead of
            // waiting for the natural DimensionManager.tickDimensions
            // background tick).
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dim);
            if (props == null) {
                ProbeShared.send(sender, "{\"error\":\"dim not registered\",\"dim\":" + dim + "}");
                return;
            }
            props.tick();
            ProbeShared.send(sender, "{\"ok\":true,\"dim\":" + dim + "}");
            return;
        }
        if ("create-spy-telescope".equalsIgnoreCase(args[0]) && args.length >= 2) {
            // /stellurgytest satellite create-spy-telescope <dim> — registers a
            // SatelliteSpyTelescope (an orphan class — not in the
            // public SatelliteRegistry registry but instantiable).
            // SpyTelescope.canTick() returns false; this probe is the
            // only way to drop one into a dim for the
            // "canTick=false-gates-registration" pin.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dim);
            if (props == null) {
                ProbeShared.send(sender, "{\"error\":\"dim not registered\",\"dim\":" + dim + "}");
                return;
            }
            SatelliteSpyTelescope spy =
                    new SatelliteSpyTelescope();
            dev.stannismod.stellurgy.api.satellite.SatelliteProperties sp =
                    new dev.stannismod.stellurgy.api.satellite.SatelliteProperties(
                            100, 1000, "spyTelescope", 100, 1.0f);
            long satId = System.nanoTime() & 0x7fffffffffffffffL;
            sp.setId(satId);
            try {
                java.lang.reflect.Field f = SatelliteBase.class.getDeclaredField("satelliteProperties");
                f.setAccessible(true);
                f.set(spy, sp);
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"reflection failed\",\"msg\":\""
                        + ProbeShared.escapeJson(e.getMessage()) + "\"}");
                return;
            }
            spy.setDimensionId(dim);
            props.addSatellite(spy, dim, false);
            ProbeShared.send(sender, "{\"ok\":true,\"id\":" + satId + ",\"canTick\":" + spy.canTick() + "}");
            return;
        }
        if ("can-tick".equalsIgnoreCase(args[0]) && args.length >= 3) {
            // /stellurgytest satellite can-tick <dim> <satId> — pins
            // SatelliteBase.canTick() per-type contract (e.g. SpyTelescope
            // returns false).
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            long satId = ProbeShared.parseLongOr(args[2], Long.MIN_VALUE);
            DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dim);
            if (props == null) {
                ProbeShared.send(sender, "{\"error\":\"dim not registered\",\"dim\":" + dim + "}");
                return;
            }
            SatelliteBase sat = props.getSatellite(satId);
            if (sat == null) {
                ProbeShared.send(sender, "{\"error\":\"satellite not found\",\"dim\":" + dim + ",\"id\":" + satId + "}");
                return;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"id\":" + satId
                    + ",\"satClass\":\"" + sat.getClass().getName() + "\""
                    + ",\"canTick\":" + sat.canTick() + "}");
            return;
        }
        if ("create-from-nbt-unknown".equalsIgnoreCase(args[0]) && args.length >= 2) {
            // /stellurgytest satellite create-from-nbt-unknown <dim> [bogusType] — drive
            // the REAL SatelliteRegistry.createFromNBT with a dataType that is not
            // in the registry, exercising the exact save/wire load contract
            // (repro for C002/C155). Was (buggy): getNewSatellite returns null and
            // createFromNBT dereferenced it -> NullPointerException. Fixed:
            // createFromNBT returns null (the caller drops the satellite), reported
            // here as "satClass":"null". The <dim> arg is echoed for symmetry with
            // the other satellite probes; createFromNBT is dim-less.
            String bogusType = args.length >= 3 ? args[2]
                    : "stellurgy:unregistered.satellite.type.repro";
            net.minecraft.nbt.NBTTagCompound nbt = new net.minecraft.nbt.NBTTagCompound();
            nbt.setString("dataType", bogusType);
            try {
                SatelliteBase sat = dev.stannismod.stellurgy.api.SatelliteRegistry.createFromNBT(nbt);
                ProbeShared.send(sender, "{\"ok\":true,\"satClass\":\""
                        + (sat == null ? "null" : ProbeShared.escapeJson(sat.getClass().getName()))
                        + "\",\"dataType\":\"" + ProbeShared.escapeJson(bogusType) + "\"}");
            } catch (Throwable t) {
                ProbeShared.send(sender, "{\"error\":\"createFromNBT threw\",\"throwable\":\""
                        + ProbeShared.escapeJson(t.getClass().getName()) + "\",\"dataType\":\""
                        + ProbeShared.escapeJson(bogusType) + "\"}");
            }
            return;
        }
        if ("announce-unknown".equalsIgnoreCase(args[0]) && args.length >= 2) {
            // /stellurgytest satellite announce-unknown <dim> [bogusType] — broadcast a
            // PacketSatellite whose NBT carries an unregistered dataType,
            // exercising the REAL client PacketSatellite.executeClient ->
            // createFromNBT path (repro for C002/C155: the cross-modpack "unknown
            // satellite type on the wire" case that disconnects/crashes the
            // client). The throwaway satellite writes ONLY the bogus dataType, so
            // the client's getNewSatellite returns null and createFromNBT NPEs.
            final int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            final String bogusType = args.length >= 3 ? args[2]
                    : "stellurgy:unregistered.satellite.type.repro";
            SatelliteBase bogus = new SatelliteBase() {
                @Override
                public String getInfo(net.minecraft.world.World world) {
                    return "repro";
                }

                @Override
                public String getName() {
                    return "repro";
                }

                @Override
                public boolean performAction(net.minecraft.entity.player.EntityPlayer player,
                                             net.minecraft.world.World world, net.minecraft.util.math.BlockPos pos) {
                    return false;
                }

                @Override
                public void writeToNBT(net.minecraft.nbt.NBTTagCompound out) {
                    out.setString("dataType", bogusType);
                }
            };
            dev.stannismod.stellurgy.libvulpes.network.PacketHandler.sendToAll(
                    new dev.stannismod.stellurgy.network.PacketSatellite(bogus));
            ProbeShared.send(sender, "{\"ok\":true,\"dim\":" + dim + ",\"dataType\":\""
                    + ProbeShared.escapeJson(bogusType) + "\"}");
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown satellite subcommand — try list <dim> | info <dim> <id> | create <dim> <type> [...] | types | imprint-terminal <dim> <x> <y> <z> <satId> | terminal-info <dim> <x> <y> <z> | tick <dim> <id> <ticks> | battery <dim> <id> | data <dim> <id> | can-tick <dim> <id> | create-from-nbt-unknown <dim> [type] | announce-unknown <dim> [type]\"}");
    }


    // §L2 — guidance-computer launch-burn probe (off-slot NPE repro) ----------
    void handleGuidance(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length >= 6 && "launch-seq".equalsIgnoreCase(args[0])) {
            // /stellurgytest guidance launch-seq <dim> <x> <y> <z> <destDim>
            // Drives TileGuidanceComputer.getLaunchSequence(dim, pos) on an
            // already-placed guidance computer (place it via `stellurgytest place ...
            // stellurgy:guidanceComputer` first), with a planet-id chip
            // programmed to <destDim> in slot 0. When <dim> is the space dim and
            // <pos> is off any station grid cell, getTransBodyInjection derefs a
            // null currentSpaceStation -> NPE (finding L2). The NPE is caught and
            // reported so the shared test server survives.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            int destDim = ProbeShared.parseIntOr(args[5], Integer.MIN_VALUE);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            BlockPos pos = new BlockPos(x, y, z);
            TileEntity te = world.getTileEntity(pos);
            if (!(te instanceof dev.stannismod.stellurgy.tile.TileGuidanceComputer)) {
                ProbeShared.send(sender, "{\"error\":\"no TileGuidanceComputer at pos (place stellurgy:guidanceComputer first)\",\"te\":\""
                        + (te == null ? "null" : te.getClass().getName()) + "\"}");
                return;
            }
            dev.stannismod.stellurgy.tile.TileGuidanceComputer gc =
                    (dev.stannismod.stellurgy.tile.TileGuidanceComputer) te;
            net.minecraft.item.Item chipItem =
                    dev.stannismod.stellurgy.api.StellurgyItems.itemPlanetIdChip;
            if (!(chipItem instanceof dev.stannismod.stellurgy.item.ItemPlanetIdentificationChip)) {
                ProbeShared.send(sender, "{\"error\":\"itemPlanetIdChip not registered\"}");
                return;
            }
            dev.stannismod.stellurgy.item.ItemPlanetIdentificationChip chip =
                    (dev.stannismod.stellurgy.item.ItemPlanetIdentificationChip) chipItem;
            net.minecraft.item.ItemStack stack = new net.minecraft.item.ItemStack(chip);
            chip.setDimensionId(stack, destDim);
            int chipDim = chip.getDimensionId(stack);
            gc.setInventorySlotContents(0, stack);
            dev.stannismod.stellurgy.api.stations.ISpaceObject stationAtPos =
                    dev.stannismod.stellurgy.stations.SpaceObjectManager.getSpaceManager()
                            .getSpaceStationFromBlockCoords(pos);
            boolean threw = false;
            String exClass = "";
            int burn = Integer.MIN_VALUE;
            try {
                burn = gc.getLaunchSequence(dim, pos);
            } catch (Throwable t) {
                threw = true;
                exClass = t.getClass().getSimpleName();
            }
            ProbeShared.send(sender, "{\"ok\":true,\"threw\":" + threw
                    + ",\"exception\":\"" + ProbeShared.escapeJson(exClass) + "\""
                    + ",\"burn\":" + burn
                    + ",\"chipDim\":" + chipDim
                    + ",\"destDim\":" + destDim
                    + ",\"stationAtPos\":" + (stationAtPos == null ? "null" : stationAtPos.getId()) + "}");
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown guidance subcommand — try launch-seq <dim> <x> <y> <z> <destDim>\"}");
    }


    /**
     * Satellite-builder synthesis.
     *
     * <p>{@code /stellurgytest satellite-builder build <dim> <typeId>} — mirrors
     * {@link dev.stannismod.stellurgy.tile.satellite.TileSatelliteBuilder#assembleSatellite}'s
     * per-slot aggregation against synthetic component ItemStacks for the
     * requested satellite type. Uses {@link
     * dev.stannismod.stellurgy.api.SatelliteRegistry#getSatelliteProperty}
     * for each input (same lookup the production builder runs against player-
     * inserted chips, generators, batteries), then registers the resulting
     * satellite in the dim — bypassing the multiblock-validation requirement
     * that headless harness can't satisfy.</p>
     */
    /** The rocket entity of that id in whichever server world holds it, or {@code null}. */
    private static EntityRocket rocketById(MinecraftServer server, int entityId) {
        for (net.minecraft.world.WorldServer world : server.worlds) {
            net.minecraft.entity.Entity e = world.getEntityByID(entityId);
            if (e instanceof EntityRocket) {
                return (EntityRocket) e;
            }
        }
        return null;
    }


    /**
     * satellite rocket-with &lt;dim&gt; &lt;x&gt; &lt;y&gt; &lt;z&gt; &lt;altitudeKm|line&gt; &lt;inclinationDeg&gt;
     * &lt;primaryMeta&gt; [powerMeta]: ARRANGES a rocket at that spot holding a guidance computer and one
     * satellite hatch, as an assembled rocket holds them. The guidance computer carries a planet chip naming
     * {@code dim} and the release orbit set through its own setters (the ones its screen calls) — {@code line}
     * leaves the altitude unset. The hatch holds a chassis whose parts are a primary function and a power
     * source of the given metadata, summed into properties by the builder's own sum, with an id minted as the
     * builder mints one. The two blocks are laid, copied into the rocket's storage and removed again.
     */
    /** Place a satellite hatch block at the address and load it as the mode names. */
    private void handleHatchAt(MinecraftServer server, ICommandSender sender, String[] args) {
        int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
        net.minecraft.world.WorldServer world = server.getWorld(dim);
        if (world == null && dim != Integer.MIN_VALUE
                && net.minecraftforge.common.DimensionManager.isDimensionRegistered(dim)) {
            // A registered-but-unloaded dimension (hyperspace until a flight opens it) is a legal
            // place for a loose hatch — the no-cell refusal's subject — so the verb brings the
            // dimension up rather than answering that it cannot.
            net.minecraftforge.common.DimensionManager.keepDimensionLoaded(dim, true);
            net.minecraftforge.common.DimensionManager.initDimension(dim);
            world = server.getWorld(dim);
        }
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + args[1] + "}");
            return;
        }
        BlockPos at = new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0),
                ProbeShared.parseIntOr(args[4], 0));
        world.setBlockState(at, dev.stannismod.stellurgy.api.StellurgyBlocks.blockLoader.getStateFromMeta(1));
        net.minecraft.tileentity.TileEntity placed = world.getTileEntity(at);
        if (!(placed instanceof dev.stannismod.stellurgy.tile.hatch.TileSatelliteHatch)) {
            ProbeShared.send(sender, "{\"error\":\"no satellite hatch tile came up at the address\",\"tile\":"
                    + (placed == null ? "null" : "\"" + placed.getClass().getSimpleName() + "\"") + "}");
            return;
        }
        loadHatch((dev.stannismod.stellurgy.tile.hatch.TileSatelliteHatch) placed, sender, args, 5);
    }

    /** Load an existing satellite hatch's slot as the mode names. */
    private void handleHatchLoad(MinecraftServer server, ICommandSender sender, String[] args) {
        net.minecraft.world.WorldServer world = server.getWorld(ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
        net.minecraft.tileentity.TileEntity tile = world == null ? null : world.getTileEntity(new BlockPos(
                ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0)));
        if (!(tile instanceof dev.stannismod.stellurgy.tile.hatch.TileSatelliteHatch)) {
            ProbeShared.send(sender, "{\"error\":\"no satellite hatch at this address\",\"tile\":"
                    + (tile == null ? "null" : "\"" + tile.getClass().getSimpleName() + "\"") + "}");
            return;
        }
        loadHatch((dev.stannismod.stellurgy.tile.hatch.TileSatelliteHatch) tile, sender, args, 5);
    }

    /**
     * Put what {@code args[modeArg]} names into {@code hatch}'s slot — a chassis of that primary
     * function, a bare chassis no type resolves ({@code unresolved}), or nothing ({@code empty}) —
     * and answer the reply. The satellite id is read back through the registry the hatch itself
     * reads, so the caller arms and observes through one resolution.
     */
    private void loadHatch(dev.stannismod.stellurgy.tile.hatch.TileSatelliteHatch hatch, ICommandSender sender,
                           String[] args, int modeArg) {
        String mode = args[modeArg];
        if ("empty".equalsIgnoreCase(mode)) {
            hatch.setInventorySlotContents(0, net.minecraft.item.ItemStack.EMPTY);
            ProbeShared.send(sender, "{\"ok\":true,\"satId\":-1}");
            return;
        }
        if ("unresolved".equalsIgnoreCase(mode)) {
            // A bare chassis: no stored properties, so the hatch's own getSatellite() answers null —
            // the type that no longer resolves, exactly the refusal's subject.
            hatch.setInventorySlotContents(0, new net.minecraft.item.ItemStack(
                    dev.stannismod.stellurgy.api.StellurgyItems.itemSatellite));
            ProbeShared.send(sender, "{\"ok\":true,\"satId\":-1}");
            return;
        }
        net.minecraft.item.ItemStack primary = new net.minecraft.item.ItemStack(
                dev.stannismod.stellurgy.api.StellurgyItems.itemSatellitePrimaryFunction, 1,
                ProbeShared.parseIntOr(mode, Integer.MIN_VALUE));
        if (dev.stannismod.stellurgy.api.SatelliteRegistry.getSatelliteProperty(primary) == null) {
            ProbeShared.send(sender, "{\"error\":\"no primary function registered at that metadata\",\"mode\":\""
                    + ProbeShared.escapeJson(mode) + "\"}");
            return;
        }
        net.minecraft.item.ItemStack power = args.length > modeArg + 1
                ? new net.minecraft.item.ItemStack(
                dev.stannismod.stellurgy.api.StellurgyItems.itemSatellitePowerSource, 1,
                ProbeShared.parseIntOr(args[modeArg + 1], 0))
                : net.minecraft.item.ItemStack.EMPTY;
        net.minecraft.item.ItemStack chassis = armedChassis(primary, power, java.util.Collections.emptyList());
        hatch.setInventorySlotContents(0, chassis);
        ProbeShared.send(sender, "{\"ok\":true,\"satId\":"
                + dev.stannismod.stellurgy.api.SatelliteRegistry.getSatelliteProperties(chassis).getId() + "}");
    }

    /**
     * One armed satellite chassis — {@code primary} in the function slot, {@code power} in the power
     * slot when not empty, each of {@code extraParts} in the next free slot from 2 — with its
     * properties assembled and a fresh id allocated: the stack every fixture that arms a hatch packs,
     * built in one place so a hatch-loaded chassis and a rocket-packed one cannot drift apart. The
     * caller checks the primary's metadata resolves before asking for this.
     */
    static net.minecraft.item.ItemStack armedChassis(net.minecraft.item.ItemStack primary,
                                                     net.minecraft.item.ItemStack power,
                                                     java.util.List<net.minecraft.item.ItemStack> extraParts) {
        net.minecraft.item.ItemStack chassis = new net.minecraft.item.ItemStack(
                dev.stannismod.stellurgy.api.StellurgyItems.itemSatellite);
        dev.stannismod.stellurgy.item.ItemSatellite item =
                (dev.stannismod.stellurgy.item.ItemSatellite) chassis.getItem();
        dev.stannismod.stellurgy.libvulpes.util.EmbeddedInventory parts = item.readInvFromNBT(chassis);
        parts.setInventorySlotContents(0, primary);
        if (!power.isEmpty()) {
            parts.setInventorySlotContents(1, power);
        }
        for (int i = 0; i < extraParts.size(); i++) {
            parts.setInventorySlotContents(2 + i, extraParts.get(i));
        }
        item.writeInvToNBT(chassis, parts);
        dev.stannismod.stellurgy.api.satellite.SatelliteProperties props =
                dev.stannismod.stellurgy.satellite.SatelliteAssembly.assembledPropertiesOf(parts,
                        dev.stannismod.stellurgy.api.SatelliteRegistry.getSatelliteProperty(primary).getSatelliteType(),
                        chassis);
        props.setId(DimensionManager.getInstance().getNextSatelliteId());
        item.setSatellite(chassis, props);
        return chassis;
    }

    private void handleSatelliteRocketWith(MinecraftServer server, ICommandSender sender, String[] args) {
        int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
        net.minecraft.world.WorldServer world = server.getWorld(dim);
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
            return;
        }
        int x = ProbeShared.parseIntOr(args[2], 0);
        int y = ProbeShared.parseIntOr(args[3], 0);
        int z = ProbeShared.parseIntOr(args[4], 0);
        BlockPos computerPos = new BlockPos(x, y, z);
        BlockPos hatchPos = computerPos.up();
        world.setBlockState(computerPos, dev.stannismod.stellurgy.api.StellurgyBlocks.blockGuidanceComputer.getDefaultState());
        world.setBlockState(hatchPos, dev.stannismod.stellurgy.api.StellurgyBlocks.blockLoader.getStateFromMeta(1));
        dev.stannismod.stellurgy.util.StorageChunk storage = dev.stannismod.stellurgy.util.StorageChunk.copyWorldBB(world,
                new net.minecraft.util.math.AxisAlignedBB(computerPos, hatchPos));
        world.setBlockToAir(hatchPos);
        world.setBlockToAir(computerPos);

        dev.stannismod.stellurgy.tile.TileGuidanceComputer computer = storage.getGuidanceComputer();
        java.util.List<dev.stannismod.stellurgy.tile.hatch.TileSatelliteHatch> hatches = storage.getSatelliteHatches();
        if (computer == null || hatches.size() != 1) {
            ProbeShared.send(sender, "{\"error\":\"the copied storage did not hold one guidance computer and one hatch\""
                    + ",\"computer\":" + (computer != null) + ",\"hatches\":" + hatches.size() + "}");
            return;
        }
        net.minecraft.item.ItemStack chip = new net.minecraft.item.ItemStack(
                dev.stannismod.stellurgy.api.StellurgyItems.itemPlanetIdChip);
        ((dev.stannismod.stellurgy.item.ItemPlanetIdentificationChip) chip.getItem()).setDimensionId(chip, dim);
        computer.setInventorySlotContents(0, chip);
        computer.setReleaseAltitudeM("line".equalsIgnoreCase(args[5]) ? java.util.OptionalDouble.empty()
                : java.util.OptionalDouble.of(Double.parseDouble(args[5]) * 1000d));
        computer.setReleaseInclinationDeg(Double.parseDouble(args[6]));

        net.minecraft.item.ItemStack primary = new net.minecraft.item.ItemStack(
                dev.stannismod.stellurgy.api.StellurgyItems.itemSatellitePrimaryFunction, 1, ProbeShared.parseIntOr(args[7], 0));
        if (dev.stannismod.stellurgy.api.SatelliteRegistry.getSatelliteProperty(primary) == null) {
            ProbeShared.send(sender, "{\"error\":\"no primary function registered at that metadata\"}");
            return;
        }
        // Further parts, each into the next free slot from 2: `shield`, `data`, `battery`.
        java.util.List<net.minecraft.item.ItemStack> extraParts = new java.util.ArrayList<>();
        for (int i = 9; i < args.length; i++) {
            net.minecraft.item.ItemStack part = satellitePart(args[i]);
            if (part.isEmpty()) {
                ProbeShared.send(sender, "{\"error\":\"unknown part\",\"part\":\"" + ProbeShared.escapeJson(args[i]) + "\"}");
                return;
            }
            extraParts.add(part);
        }
        net.minecraft.item.ItemStack chassis = armedChassis(primary, args.length >= 9
                ? new net.minecraft.item.ItemStack(dev.stannismod.stellurgy.api.StellurgyItems.itemSatellitePowerSource, 1, ProbeShared.parseIntOr(args[8], 0))
                : net.minecraft.item.ItemStack.EMPTY, extraParts);
        dev.stannismod.stellurgy.api.satellite.SatelliteProperties props =
                dev.stannismod.stellurgy.api.SatelliteRegistry.getSatelliteProperties(chassis);
        hatches.get(0).setInventorySlotContents(0, chassis);

        EntityRocket rocket = new EntityRocket(world, storage, new dev.stannismod.stellurgy.api.StatsRocket(),
                x + 0.5d, y, z + 0.5d);
        boolean spawned = world.spawnEntity(rocket);
        // Hold the rocket's spawn chunk for the rocket's life: a rocket parked here stands in a
        // plot chunk nobody watches, and the vanilla autosave (every 900 server ticks) would
        // otherwise unload it - persisting the live rocket into the chunk's entity NBT and
        // removing it from the world, after which its own disposal answers found:false for a
        // rocket alive on disk. `rocket remove` releases the ticket with the rocket, and
        // `chunk release-all` sweeps any a scenario failed to dispose of.
        boolean chunkHeld = spawned
                && probe.worldAdmin.holdChunkForRocket(world, rocket.getEntityId(), x >> 4, z >> 4);
        if (spawned && !chunkHeld) {
            // Loud, and the spawn is not undone: the scenario asked for a parked rocket, and one
            // whose chunk is not held redden hundreds of ticks later for a reason that is not its
            // subject - refusing at the arrangement names the real failure.
            ProbeShared.send(sender, "{\"ok\":false,\"error\":\"chunk ticket refused\",\"rocketId\":"
                    + rocket.getEntityId() + ",\"satId\":" + props.getId() + "}");
            return;
        }
        if (spawned) {
            // Console-visible on purpose: the parked-rocket window is the server's autosave tick
            // (every 900 ticks), and a disposal that fails hours of runs later is diagnosed from
            // where the rocket stood on that clock, not from the wall clock.
            dev.stannismod.stellurgy.Stellurgy.logger.info("[TESTPROBE] rocket-with rocket {} holds chunk ({},{}) of dim {} at server tick {}",
                    rocket.getEntityId(), x >> 4, z >> 4, dim, server.getTickCounter());
        }
        ProbeShared.send(sender, "{\"ok\":" + spawned + ",\"rocketId\":" + rocket.getEntityId() + ",\"satId\":" + props.getId()
                + ",\"powerGeneration\":" + props.getPowerGeneration() + ",\"chunkHeld\":" + chunkHeld + "}");
    }


    /**
     * A satellite part named by a word a scenario can write: {@code shield}, {@code data} (a data unit),
     * {@code battery}, {@code primary:<meta>}, {@code power:<meta>}; empty for any other word.
     */
    private static net.minecraft.item.ItemStack satellitePart(String token) {
        if ("shield".equalsIgnoreCase(token)) {
            return dev.stannismod.stellurgy.libvulpes.api.material.MaterialRegistry.getMaterialFromName("Aluminum")
                    .getProduct(dev.stannismod.stellurgy.libvulpes.api.material.AllowedProducts.getProductByName("SHEET"));
        }
        if ("data".equalsIgnoreCase(token)) {
            return new net.minecraft.item.ItemStack(dev.stannismod.stellurgy.api.StellurgyItems.itemDataUnit);
        }
        if ("battery".equalsIgnoreCase(token)) {
            return new net.minecraft.item.ItemStack(dev.stannismod.stellurgy.libvulpes.api.LibVulpesItems.itemBattery);
        }
        if (token.startsWith("primary:")) {
            return new net.minecraft.item.ItemStack(dev.stannismod.stellurgy.api.StellurgyItems.itemSatellitePrimaryFunction,
                    1, ProbeShared.parseIntOr(token.substring(8), 0));
        }
        if (token.startsWith("power:")) {
            return new net.minecraft.item.ItemStack(dev.stannismod.stellurgy.api.StellurgyItems.itemSatellitePowerSource,
                    1, ProbeShared.parseIntOr(token.substring(6), 0));
        }
        if ("range".equalsIgnoreCase(token)) {
            return new net.minecraft.item.ItemStack(dev.stannismod.stellurgy.api.StellurgyBlocks.blockComparatorRange, 1, 0);
        }
        return net.minecraft.item.ItemStack.EMPTY;
    }


    /**
     * satellite life &lt;satId&gt;: READS a satellite's life as production keeps it, without bringing it up
     * to date: how far its grid has been taken, its energy and data, its generation now against what it
     * was built for, whether it works, its mass, each part in its chassis with the dose it carries and
     * whether it still works, its journal, and a dosimeter's readings. No record is a value.
     */
    private void handleSatelliteLife(ICommandSender sender, long satId) {
        SatelliteBase sat = DimensionManager.getInstance().getSatellite(satId);
        if (sat == null) {
            ProbeShared.send(sender, "{\"ok\":true,\"present\":false}");
            return;
        }
        StringBuilder out = new StringBuilder("{\"ok\":true,\"present\":true")
                .append(",\"segments\":").append(sat.lifeProgress().segmentsDone())
                .append(",\"segmentTicks\":").append(sat.getOrbit().isPresent()
                        ? String.valueOf(dev.stannismod.stellurgy.satellite.SatelliteAccrual.segmentTicks(sat.getOrbit().get())) : "null")
                .append(",\"energy\":").append(sat.storedEnergy())
                .append(",\"data\":").append(sat.bufferedData())
                .append(",\"maxData\":").append(sat.getProperties().getMaxDataStorage())
                .append(",\"builtPower\":").append(sat.getPowerPerTick())
                .append(",\"currentPower\":").append(sat.currentPowerPerTick())
                .append(",\"functioning\":").append(dev.stannismod.stellurgy.satellite.SatelliteLife.functioning(sat))
                .append(",\"weight\":").append(sat.getProperties().getWeight());
        net.minecraft.item.ItemStack chassis = sat.getItemStackFromSatellite();
        out.append(",\"chassisMassKg\":").append(dev.stannismod.stellurgy.Stellurgy.weights().getWeight(chassis));
        dev.stannismod.stellurgy.satellite.DifferentialReadings diffStream = sat.differentialReadings();
        long overrangeDiffCount = 0L;
        if (diffStream != null) {
            for (dev.stannismod.stellurgy.satellite.DifferentialReadings.Entry de : diffStream.entries()) {
                if (de.overrange) overrangeDiffCount++;
            }
        }
        out.append(",\"differentialRecorded\":").append(diffStream == null ? 0L : diffStream.recorded());
        out.append(",\"differentialDropped\":").append(diffStream == null ? 0L : diffStream.dropped());
        out.append(",\"differentialOverrange\":").append(overrangeDiffCount);
        out.append(",\"differentialTripped\":").append(diffStream != null && diffStream.tripped());
        out.append(",\"parts\":[");
        if (chassis.getItem() instanceof dev.stannismod.stellurgy.item.ItemSatellite) {
            dev.stannismod.stellurgy.libvulpes.util.EmbeddedInventory inv =
                    ((dev.stannismod.stellurgy.item.ItemSatellite) chassis.getItem()).readInvFromNBT(chassis);
            boolean first = true;
            for (int slot = 0; slot < inv.getSizeInventory(); slot++) {
                net.minecraft.item.ItemStack part = inv.getStackInSlot(slot);
                if (part.isEmpty()) {
                    continue;
                }
                out.append(first ? "" : ",").append("{\"slot\":").append(slot)
                        .append(",\"item\":\"").append(ProbeShared.escapeJson(String.valueOf(part.getItem().getRegistryName())))
                        .append("\",\"meta\":").append(part.getMetadata())
                        .append(",\"massKg\":").append(dev.stannismod.stellurgy.Stellurgy.weights().getWeight(part))
                        .append(",\"dose\":").append(dev.stannismod.stellurgy.satellite.SatelliteLife.doseOf(part))
                        .append(",\"works\":").append(dev.stannismod.stellurgy.satellite.SatelliteLife.works(part)).append('}');
                first = false;
            }
        }
        out.append("],\"journal\":[");
        dev.stannismod.stellurgy.satellite.FailureJournal journal = sat.lifeProgress().journal();
        boolean first = true;
        for (dev.stannismod.stellurgy.satellite.FailureJournal.Entry e : journal.entries()) {
            out.append(first ? "" : ",").append("{\"tick\":").append(e.tick).append(",\"phase\":").append(e.phaseRad)
                    .append(",\"kind\":\"").append(e.kind.name()).append("\",\"count\":").append(e.count)
                    .append(",\"slot\":").append(e.slot).append('}');
            first = false;
        }
        out.append("],\"journalDropped\":").append(journal.dropped());
        dev.stannismod.stellurgy.satellite.DoseReadings readings = sat.doseReadings();
        if (readings != null) {
            out.append(",\"readings\":[");
            first = true;
            for (dev.stannismod.stellurgy.satellite.DoseReadings.Reading r : readings.readings()) {
                out.append(first ? "" : ",").append("{\"tick\":").append(r.tick).append(",\"phase\":").append(r.phaseRad)
                        .append(",\"rate\":").append(r.gyPerS().isPresent() ? String.valueOf(r.gyPerS().getAsDouble()) : "null")
                        .append('}');
                first = false;
            }
            out.append(']');
        }
        ProbeShared.send(sender, out.append('}').toString());
    }


    /**
     * satellite place &lt;satId&gt;: READS where a satellite is as production keeps it — its record, its
     * orbit, the point production says it stands at now and whether that point is live — and what stands
     * there: the satellite entities naming it within a block and a half, the attitude the first one
     * carries, and the loose items within four blocks. Absences are values: no record, no orbit, no point,
     * no live slot.
     */
    private void handleSatellitePlace(MinecraftServer server, ICommandSender sender, long satId) {
        SatelliteBase sat = DimensionManager.getInstance().getSatellite(satId);
        if (sat == null) {
            ProbeShared.send(sender, "{\"ok\":true,\"present\":false}");
            return;
        }
        StringBuilder out = new StringBuilder("{\"ok\":true,\"present\":true,\"dim\":" + sat.getDimensionId()
                + ",\"powerGeneration\":" + sat.getProperties().getPowerGeneration());
        java.util.Optional<dev.stannismod.stellurgy.api.satellite.SatelliteOrbit> orbit = sat.getOrbit();
        out.append(",\"hasOrbit\":").append(orbit.isPresent());
        if (orbit.isPresent()) {
            out.append(",\"radiusM\":").append(orbit.get().radiusM())
                    .append(",\"inclinationRad\":").append(orbit.get().inclinationRad())
                    .append(",\"epoch\":").append(orbit.get().epochTick());
        }
        java.util.Optional<dev.stannismod.stellurgy.universe.SystemBody> body =
                dev.stannismod.stellurgy.satellite.SatellitePlacement.bodyOf(
                        dev.stannismod.stellurgy.universe.UniverseRegistry.get(server), sat.getDimensionId());
        if (body.isPresent()) {
            out.append(",\"bodyRadiusEarths\":").append(body.get().radiusEarths())
                    .append(",\"bodyMassEarths\":").append(body.get().massEarths());
        } else {
            out.append(",\"bodyRadiusEarths\":null,\"bodyMassEarths\":null");
        }
        // The body's turn against the stars, as the model turns it: signed (positive with its orbits),
        // a fact of the world for a test's geometry the way the radius is.
        dev.stannismod.stellurgy.dimension.DimensionProperties satWorld =
                DimensionManager.getInstance().getDimensionPropertiesOrNull(sat.getDimensionId());
        double sidereal = satWorld != null && satWorld.getRotationalPeriod() > 0
                ? dev.stannismod.stellurgy.satellite.SatellitePlacement.rotationOf(satWorld).siderealTicks()
                : Double.NaN;
        if (!Double.isNaN(sidereal) && !Double.isInfinite(sidereal)) {
            out.append(",\"bodySiderealTicks\":").append(sidereal);
        } else {
            out.append(",\"bodySiderealTicks\":null");
        }
        java.util.Optional<dev.stannismod.stellurgy.space.GalacticCoord> point =
                dev.stannismod.stellurgy.satellite.SatellitePlacement.standingPoint(
                        dev.stannismod.stellurgy.universe.UniverseRegistry.get(server),
                        sat, dev.stannismod.stellurgy.space.SpaceSubsystem.spaceClock());
        if (!point.isPresent()) {
            ProbeShared.send(sender, out.append(",\"point\":null,\"slotDim\":null}").toString());
            return;
        }
        dev.stannismod.stellurgy.space.GalacticCoord p = point.get();
        out.append(",\"point\":{\"cell\":\"").append(ProbeShared.escapeJson(p.cellKey())).append('"')
                .append(",\"sx\":").append(p.sectorX()).append(",\"sy\":").append(p.sectorY())
                .append(",\"sz\":").append(p.sectorZ())
                .append(",\"x\":").append(p.localX()).append(",\"y\":").append(p.localY())
                .append(",\"z\":").append(p.localZ()).append('}');
        dev.stannismod.stellurgy.space.SpaceSubsystem stack = probe.space.liveStack();
        int slotDim = stack == null ? dev.stannismod.stellurgy.space.SpaceManager.UNBOUND_SLOT
                : stack.manager.slotDimOf(p);
        net.minecraft.world.WorldServer slot = slotDim == dev.stannismod.stellurgy.space.SpaceManager.UNBOUND_SLOT
                ? null : net.minecraftforge.common.DimensionManager.getWorld(slotDim);
        if (slot == null) {
            ProbeShared.send(sender, out.append(",\"slotDim\":null}").toString());
            return;
        }
        BlockPos at = new BlockPos(p.localX(), p.localY(), p.localZ());
        out.append(",\"slotDim\":").append(slotDim).append(",\"chunkLoaded\":")
                .append(slot.getChunkProvider().getLoadedChunk(at.getX() >> 4, at.getZ() >> 4) != null);
        net.minecraft.util.math.AxisAlignedBB near = new net.minecraft.util.math.AxisAlignedBB(at).grow(1.5d);
        java.util.List<dev.stannismod.stellurgy.entity.EntitySatellite> standing = new java.util.ArrayList<>();
        for (dev.stannismod.stellurgy.entity.EntitySatellite e : slot.getEntitiesWithinAABB(
                dev.stannismod.stellurgy.entity.EntitySatellite.class, near)) {
            if (e.getSatelliteId() == satId && !e.isDead) {
                standing.add(e);
            }
        }
        out.append(",\"entities\":").append(standing.size());
        if (!standing.isEmpty()) {
            dev.stannismod.stellurgy.entity.EntitySatellite e = standing.get(0);
            out.append(",\"entityId\":").append(e.getEntityId())
                    .append(",\"toStar\":[").append(e.toStar().x()).append(',').append(e.toStar().y()).append(',')
                    .append(e.toStar().z()).append(']')
                    .append(",\"toBody\":[").append(e.toBody().x()).append(',').append(e.toBody().y()).append(',')
                    .append(e.toBody().z()).append(']');
        }
        int items = slot.getEntitiesWithinAABB(net.minecraft.entity.item.EntityItem.class,
                new net.minecraft.util.math.AxisAlignedBB(at).grow(4d)).size();
        ProbeShared.send(sender, out.append(",\"itemsNear\":").append(items).append('}').toString());
    }


    /**
     * satellite blow &lt;entityId&gt; &lt;count&gt;: the headless test player ({@code player ensure-fake}) strikes
     * that entity {@code count} times in this one call, each blow a vanilla attack packet handed to the
     * server's own handler ({@code NetHandlerPlayServer#processUseEntity}), as a client's attack reaches it.
     * The player must stand where the handler's reach check admits him. A player with no connection is given
     * a throwaway one for the call.
     */
    private void handleSatelliteBlow(MinecraftServer server, ICommandSender sender, int entityId, int count) {
        if (probe.fakePlayer == null) {
            ProbeShared.send(sender, "{\"error\":\"no headless test player (player ensure-fake)\"}");
            return;
        }
        net.minecraft.entity.Entity target = probe.fakePlayer.world.getEntityByID(entityId);
        if (target == null) {
            ProbeShared.send(sender, "{\"error\":\"no entity of that id in the player's world\"}");
            return;
        }
        net.minecraft.network.NetHandlerPlayServer had = probe.fakePlayer.connection;
        try {
            net.minecraft.network.NetHandlerPlayServer handler = had != null ? had
                    : new net.minecraft.network.NetHandlerPlayServer(server,
                            new net.minecraft.network.NetworkManager(net.minecraft.network.EnumPacketDirection.SERVERBOUND),
                            probe.fakePlayer);
            for (int i = 0; i < count; i++) {
                handler.processUseEntity(new net.minecraft.network.play.client.CPacketUseEntity(target));
            }
        } finally {
            probe.fakePlayer.connection = had;
        }
        ProbeShared.send(sender, "{\"ok\":true,\"blows\":" + count + "}");
    }


    void handleSatelliteBuilder(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length >= 5 && "info".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = server.getWorld(ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            TileEntity tile = world == null ? null : world.getTileEntity(new BlockPos(
                    ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0)));
            if (!(tile instanceof dev.stannismod.stellurgy.tile.satellite.TileSatelliteBuilder)) {
                ProbeShared.send(sender, "{\"error\":\"no satellite builder at that place\"}");
                return;
            }
            dev.stannismod.stellurgy.tile.satellite.TileSatelliteBuilder builder =
                    (dev.stannismod.stellurgy.tile.satellite.TileSatelliteBuilder) tile;
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("ok", true);
            result.put("inventorySize", builder.getSizeInventory());
            result.put("pendingExtractable", builder.canExtractItem(10, builder.getStackInSlot(10), net.minecraft.util.EnumFacing.UP));
            net.minecraft.item.ItemStack chassis = builder.getStackInSlot(11);
            result.put("chassisWeight", dev.stannismod.stellurgy.Stellurgy.weights().getWeight(chassis));
            List<Map<String, Object>> inputs = new ArrayList<>();
            for (int slot = 0; slot <= 6; slot++) {
                net.minecraft.item.ItemStack stack = builder.getStackInSlot(slot);
                if (stack.isEmpty()) continue;
                Map<String, Object> part = new LinkedHashMap<>();
                part.put("slot", slot);
                part.put("weight", dev.stannismod.stellurgy.Stellurgy.weights().getWeight(stack));
                inputs.add(part);
            }
            result.put("inputs", inputs);
            for (int slot : new int[]{7, 10}) {
                dev.stannismod.stellurgy.api.satellite.SatelliteProperties assembled =
                        dev.stannismod.stellurgy.api.SatelliteRegistry.getSatelliteProperties(builder.getStackInSlot(slot));
                if (assembled != null) {
                    result.put(slot == 7 ? "outputWeight" : "holdingWeight", assembled.getWeight());
                    result.put(slot == 7 ? "outputId" : "holdingId", assembled.getId());
                }
            }
            ProbeShared.send(sender, ProbeShared.jsonMap(result));
            return;
        }
        if (args.length >= 5 && "press-build-unregistered".equalsIgnoreCase(args[0])) {
            // /stellurgytest satellite-builder press-build-unregistered <dim> <x> <y> <z> [type]
            // Repro for finding L3: a core-slot part whose SatelliteProperties
            // type is registered as an ITEM PROPERTY but NOT as a satellite CLASS
            // (the add-on / registration-order gap). Drives the REAL Build button
            // (onInventoryButtonPressed(0) -> canAssembleSatellite), whose tail
            // does getNewSatellite(type).isAcceptableControllerItemStack(...) with
            // no null guard -> NPE. The NPE is caught + reported (server survives).
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            String bogusType = args.length >= 6 ? args[5] : "ar:unregistered_addon_type";
            // Honesty guard: the finding requires the type to be absent from the
            // CLASS registry. If some run registered it, this is not a valid repro.
            if (dev.stannismod.stellurgy.api.SatelliteRegistry.getNewSatellite(bogusType) != null) {
                ProbeShared.send(sender, "{\"error\":\"type unexpectedly registered as a class — not a valid L3 repro\",\"type\":\""
                        + ProbeShared.escapeJson(bogusType) + "\"}");
                return;
            }
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (!(tile instanceof dev.stannismod.stellurgy.tile.satellite.TileSatelliteBuilder)) {
                ProbeShared.send(sender, "{\"error\":\"tile not TileSatelliteBuilder\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            dev.stannismod.stellurgy.tile.satellite.TileSatelliteBuilder builder =
                    (dev.stannismod.stellurgy.tile.satellite.TileSatelliteBuilder) tile;
            // Register an ITEM PROPERTY (MAIN + power gen) for a fixed unused meta
            // via the SAME public API an add-on uses — WITHOUT a paired
            // registerSatellite for the class. Idempotent across shared reruns.
            net.minecraft.item.Item primaryItem =
                    dev.stannismod.stellurgy.api.StellurgyItems.itemSatellitePrimaryFunction;
            net.minecraft.item.ItemStack carrier = new net.minecraft.item.ItemStack(primaryItem, 1, 30);
            dev.stannismod.stellurgy.api.satellite.SatelliteProperties existing =
                    dev.stannismod.stellurgy.api.SatelliteRegistry.getSatelliteProperty(carrier);
            boolean registeredCarrier = false;
            if (existing == null || !bogusType.equals(existing.getSatelliteType())) {
                dev.stannismod.stellurgy.api.satellite.SatelliteProperties sp =
                        new dev.stannismod.stellurgy.api.satellite.SatelliteProperties(100, 1000, bogusType, 100, 1.0f);
                dev.stannismod.stellurgy.api.SatelliteRegistry.registerSatelliteProperty(carrier, sp);
                registeredCarrier = true;
            }
            // Load the four critical slots (mirror press-build) with the bogus
            // MAIN carrier in the core/primary slot 0.
            builder.setInventorySlotContents(11, new net.minecraft.item.ItemStack(
                    dev.stannismod.stellurgy.api.StellurgyItems.itemSatellite, 1, 0));
            builder.setInventorySlotContents(0, carrier);
            builder.setInventorySlotContents(1, new net.minecraft.item.ItemStack(
                    dev.stannismod.stellurgy.api.StellurgyItems.itemSatellitePowerSource, 1, 1));
            builder.setInventorySlotContents(8, new net.minecraft.item.ItemStack(
                    dev.stannismod.stellurgy.api.StellurgyItems.itemSatelliteIdChip, 1, 0));
            boolean slot0Loaded = !builder.getStackInSlot(0).isEmpty();
            dev.stannismod.stellurgy.api.satellite.SatelliteProperties s0 =
                    builder.getStackInSlot(0).isEmpty() ? null
                            : dev.stannismod.stellurgy.api.SatelliteRegistry.getSatelliteProperty(builder.getStackInSlot(0));
            String slot0Type = s0 == null ? "" : s0.getSatelliteType();
            String outcome;
            String topFrame = "";
            try {
                builder.onInventoryButtonPressed(0);
                outcome = "no-throw";
            } catch (Throwable t) {
                outcome = t.getClass().getSimpleName();
                if (t.getStackTrace().length > 0) topFrame = t.getStackTrace()[0].toString();
            } finally {
                if (registeredCarrier) unregisterSatelliteProperty(carrier);
            }
            ProbeShared.send(sender, "{\"ok\":true,\"bogusType\":\"" + ProbeShared.escapeJson(bogusType) + "\""
                    + ",\"getNewSatelliteNull\":true"
                    + ",\"slot0Loaded\":" + slot0Loaded
                    + ",\"slot0Type\":\"" + ProbeShared.escapeJson(slot0Type) + "\""
                    + ",\"outcome\":\"" + ProbeShared.escapeJson(outcome) + "\""
                    + ",\"topFrame\":\"" + ProbeShared.escapeJson(topFrame) + "\"}");
            return;
        }
        if (args.length >= 5 && "assemble-unregistered-direct".equalsIgnoreCase(args[0])) {
            // /stellurgytest satellite-builder assemble-unregistered-direct <dim> <x> <y> <z> [type]
            // L6 defense-in-depth: call TileSatelliteBuilder.assembleSatellite()
            // DIRECTLY, bypassing the canAssembleSatellite gate, with an unregistered
            // core type loaded — proves assembleSatellite is null-safe on its own
            // (without the guard it NPEs on sat.getControllerItemStack). Server survives.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            String bogusType = args.length >= 6 ? args[5] : "ar:unregistered_addon_type";
            if (dev.stannismod.stellurgy.api.SatelliteRegistry.getNewSatellite(bogusType) != null) {
                ProbeShared.send(sender, "{\"error\":\"type unexpectedly registered as a class — not a valid L6 repro\",\"type\":\""
                        + ProbeShared.escapeJson(bogusType) + "\"}");
                return;
            }
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (!(tile instanceof dev.stannismod.stellurgy.tile.satellite.TileSatelliteBuilder)) {
                ProbeShared.send(sender, "{\"error\":\"tile not TileSatelliteBuilder\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            dev.stannismod.stellurgy.tile.satellite.TileSatelliteBuilder builder =
                    (dev.stannismod.stellurgy.tile.satellite.TileSatelliteBuilder) tile;
            // Register the orphaned item property (MAIN, fixed unused meta) via the
            // real public API — no paired registerSatellite for the class. Idempotent.
            net.minecraft.item.Item primaryItem =
                    dev.stannismod.stellurgy.api.StellurgyItems.itemSatellitePrimaryFunction;
            net.minecraft.item.ItemStack carrier = new net.minecraft.item.ItemStack(primaryItem, 1, 30);
            dev.stannismod.stellurgy.api.satellite.SatelliteProperties existing =
                    dev.stannismod.stellurgy.api.SatelliteRegistry.getSatelliteProperty(carrier);
            boolean registeredCarrier = false;
            if (existing == null || !bogusType.equals(existing.getSatelliteType())) {
                dev.stannismod.stellurgy.api.satellite.SatelliteProperties sp =
                        new dev.stannismod.stellurgy.api.satellite.SatelliteProperties(100, 1000, bogusType, 100, 1.0f);
                dev.stannismod.stellurgy.api.SatelliteRegistry.registerSatelliteProperty(carrier, sp);
                registeredCarrier = true;
            }
            // Chassis (slot 11) first — slots 0-6 read through the chassis's embedded
            // inventory — then the bogus MAIN carrier into core slot 0.
            builder.setInventorySlotContents(11, new net.minecraft.item.ItemStack(
                    dev.stannismod.stellurgy.api.StellurgyItems.itemSatellite, 1, 0));
            builder.setInventorySlotContents(0, carrier);
            boolean slot0Loaded = !builder.getStackInSlot(0).isEmpty();
            String outcome;
            String topFrame = "";
            try {
                builder.assembleSatellite();
                outcome = "no-throw";
            } catch (Throwable t) {
                outcome = t.getClass().getSimpleName();
                if (t.getStackTrace().length > 0) topFrame = t.getStackTrace()[0].toString();
            } finally {
                if (registeredCarrier) unregisterSatelliteProperty(carrier);
            }
            ProbeShared.send(sender, "{\"ok\":true,\"bogusType\":\"" + ProbeShared.escapeJson(bogusType) + "\""
                    + ",\"getNewSatelliteNull\":true"
                    + ",\"slot0Loaded\":" + slot0Loaded
                    + ",\"outcome\":\"" + ProbeShared.escapeJson(outcome) + "\""
                    + ",\"topFrame\":\"" + ProbeShared.escapeJson(topFrame) + "\"}");
            return;
        }
        if (args.length >= 6 && "press-build".equalsIgnoreCase(args[0])) {
            // exercise the REAL TileSatelliteBuilder GUI path:
            // place required items in the four critical slots, then invoke
            // onInventoryButtonPressed(0) (the "Build" button at modules
            // ModuleButton(0) in getModules). This is the path a player
            // takes; the fast-path /stellurgytest satellite-builder build
            // subcommand below bypasses TileSatelliteBuilder entirely and
            // only constructs+registers the satellite by reflection — it
            // does NOT exercise canAssembleSatellite() / assembleSatellite()
            // / chassis slot consumption.
            //
            // Required slot contents (per TileSatelliteBuilder slot map):
            //   chassisSlot (11) — itemSatellite (empty chassis)
            //   primaryFunctionSlot (0) — itemSatellitePrimaryFunction at
            //       the meta whose SatelliteProperty.getSatelliteType()
            //       matches the requested type
            //   slot 1 (modular function) — itemSatellitePowerSource meta=1
            //   chipSlot (8) — itemSatelliteIdChip (the controller chip
            //       the produced satellite accepts via
            //       isAcceptableControllerItemStack)
            //
            // After successful build, production:
            //   - clears chassisSlot
            //   - rewrites chipSlot with sat.getControllerItemStack(...) so
            //     the chip carries the new satelliteId NBT
            //   - moves the chassis (now an ItemSatellite with NBT) into
            //     holdingSlot (10)
            //   - sets completionTime=100 (libVulpes-side; processComplete
            //     later moves holdingSlot -> outputSlot once tick countdown
            //     finishes)
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            String typeId = args[5];
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (!(tile instanceof dev.stannismod.stellurgy.tile.satellite.TileSatelliteBuilder)) {
                ProbeShared.send(sender, "{\"error\":\"tile not TileSatelliteBuilder\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            dev.stannismod.stellurgy.tile.satellite.TileSatelliteBuilder builder =
                    (dev.stannismod.stellurgy.tile.satellite.TileSatelliteBuilder) tile;
            // Resolve primary-function meta the same way the fast-path
            // build subcommand does — scan up to 16 metas of
            // itemSatellitePrimaryFunction and match SatelliteType.
            net.minecraft.item.Item primaryItem =
                    dev.stannismod.stellurgy.api.StellurgyItems.itemSatellitePrimaryFunction;
            int primaryMeta = -1;
            for (int meta = 0; meta < 16; meta++) {
                net.minecraft.item.ItemStack candidate = new net.minecraft.item.ItemStack(primaryItem, 1, meta);
                dev.stannismod.stellurgy.api.satellite.SatelliteProperties sp =
                        dev.stannismod.stellurgy.api.SatelliteRegistry.getSatelliteProperty(candidate);
                if (sp != null && typeId.equalsIgnoreCase(sp.getSatelliteType())) {
                    primaryMeta = meta;
                    break;
                }
            }
            if (primaryMeta < 0) {
                ProbeShared.send(sender, "{\"error\":\"no primary-function chip meta maps to type\","
                        + "\"type\":\"" + ProbeShared.escapeJson(typeId) + "\"}");
                return;
            }
            net.minecraft.item.ItemStack chassis = new net.minecraft.item.ItemStack(
                    dev.stannismod.stellurgy.api.StellurgyItems.itemSatellite, 1, 0);
            net.minecraft.item.ItemStack primary = new net.minecraft.item.ItemStack(
                    primaryItem, 1, primaryMeta);
            net.minecraft.item.ItemStack powerSrc = new net.minecraft.item.ItemStack(
                    dev.stannismod.stellurgy.api.StellurgyItems.itemSatellitePowerSource, 1, 1);
            net.minecraft.item.ItemStack idChip = new net.minecraft.item.ItemStack(
                    dev.stannismod.stellurgy.api.StellurgyItems.itemSatelliteIdChip, 1, 0);
            // chassisSlot=11, primaryFunctionSlot=0, slot 1 = first modular
            // function (battery/power slot), chipSlot=8.
            builder.setInventorySlotContents(11, chassis);
            builder.setInventorySlotContents(0, primary);
            builder.setInventorySlotContents(1, powerSrc);
            builder.setInventorySlotContents(8, idChip);
            boolean canBefore = builder.canAssembleSatellite();
            if (!canBefore) {
                ProbeShared.send(sender, "{\"error\":\"canAssembleSatellite returned false after slot load\","
                        + "\"type\":\"" + ProbeShared.escapeJson(typeId) + "\",\"primaryMeta\":" + primaryMeta + "}");
                return;
            }
            builder.onInventoryButtonPressed(0);
            // Snapshot post-state.
            net.minecraft.item.ItemStack chassisAfter = builder.getStackInSlot(11);
            net.minecraft.item.ItemStack chipAfter = builder.getStackInSlot(8);
            net.minecraft.item.ItemStack holdingAfter = builder.getStackInSlot(10);
            net.minecraft.item.ItemStack outputAfter = builder.getStackInSlot(7);
            // ItemSatelliteIdentificationChip stores the id under
            // "satelliteId"; ItemSatellite (via SatelliteProperties.writeToNBT)
            // stores it under "satId". Two different keys for the same id —
            // surface both raw so the test can pin equality.
            long chipSatId = -1;
            if (!chipAfter.isEmpty() && chipAfter.hasTagCompound()) {
                chipSatId = chipAfter.getTagCompound().getLong("satelliteId");
            }
            long holdingSatId = -1;
            if (!holdingAfter.isEmpty() && holdingAfter.hasTagCompound()) {
                holdingSatId = holdingAfter.getTagCompound().getLong("satId");
            }
            ProbeShared.send(sender, "{\"ok\":true"
                    + ",\"type\":\"" + ProbeShared.escapeJson(typeId) + "\""
                    + ",\"primaryMeta\":" + primaryMeta
                    + ",\"chassisEmpty\":" + chassisAfter.isEmpty()
                    + ",\"chipItem\":\"" + (chipAfter.isEmpty() ? "" :
                    (chipAfter.getItem().getRegistryName() == null
                     ? "null" : chipAfter.getItem().getRegistryName().toString())) + "\""
                    + ",\"chipSatId\":" + chipSatId
                    + ",\"holdingItem\":\"" + (holdingAfter.isEmpty() ? "" :
                    (holdingAfter.getItem().getRegistryName() == null
                     ? "null" : holdingAfter.getItem().getRegistryName().toString())) + "\""
                    + ",\"holdingSatId\":" + holdingSatId
                    + ",\"outputEmpty\":" + outputAfter.isEmpty()
                    + "}");
            return;
        }
        if (args.length < 3 || !"build".equalsIgnoreCase(args[0])) {
            ProbeShared.send(sender, "{\"error\":\"unknown satellite-builder subcommand — try build <dim> <typeId> | press-build <dim> <x> <y> <z> <typeId>\"}");
            return;
        }
        int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
        String typeId = args[2];
        DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dim);
        if (props == null) {
            ProbeShared.send(sender, "{\"error\":\"dim not registered\",\"dim\":" + dim + "}");
            return;
        }
        // Resolve primary-function chip meta by scanning the registry: each
        // itemSatellitePrimaryFunction meta is registered as a property whose
        // SatelliteType matches one of the known type ids.
        net.minecraft.item.Item primaryItem =
                dev.stannismod.stellurgy.api.StellurgyItems.itemSatellitePrimaryFunction;
        if (primaryItem == null) {
            ProbeShared.send(sender, "{\"error\":\"itemSatellitePrimaryFunction not initialised\"}");
            return;
        }
        int primaryMeta = -1;
        for (int meta = 0; meta < 16; meta++) {
            net.minecraft.item.ItemStack candidate = new net.minecraft.item.ItemStack(primaryItem, 1, meta);
            dev.stannismod.stellurgy.api.satellite.SatelliteProperties sp =
                    dev.stannismod.stellurgy.api.SatelliteRegistry.getSatelliteProperty(candidate);
            if (sp != null && typeId.equalsIgnoreCase(sp.getSatelliteType())) {
                primaryMeta = meta;
                break;
            }
        }
        if (primaryMeta < 0) {
            ProbeShared.send(sender, "{\"error\":\"no primary-function chip meta maps to type\",\"type\":\""
                    + ProbeShared.escapeJson(typeId) + "\"}");
            return;
        }
        // Aggregate properties the way assembleSatellite does. We use the
        // strongest stock power source (meta 1) for a non-trivial
        // generation reading, and a single itemBattery for storage.
        net.minecraft.item.ItemStack primary = new net.minecraft.item.ItemStack(primaryItem, 1, primaryMeta);
        net.minecraft.item.ItemStack powerSrc = new net.minecraft.item.ItemStack(
                dev.stannismod.stellurgy.api.StellurgyItems.itemSatellitePowerSource, 1, 1);
        net.minecraft.item.ItemStack battery = new net.minecraft.item.ItemStack(
                dev.stannismod.stellurgy.libvulpes.api.LibVulpesItems.itemBattery, 1, 0);
        int powerGeneration = 0, powerStorage = 0, maxData = 0;
        float weight = 0;
        for (net.minecraft.item.ItemStack stack : new net.minecraft.item.ItemStack[]{primary, powerSrc, battery}) {
            dev.stannismod.stellurgy.api.satellite.SatelliteProperties sp =
                    dev.stannismod.stellurgy.api.SatelliteRegistry.getSatelliteProperty(stack);
            if (sp == null) continue;
            int flag = sp.getPropertyFlag();
            if (flag == dev.stannismod.stellurgy.api.satellite.SatelliteProperties.Property.POWER_GEN.getFlag())
                powerGeneration += sp.getPowerGeneration();
            if (flag == dev.stannismod.stellurgy.api.satellite.SatelliteProperties.Property.BATTERY.getFlag())
                powerStorage += sp.getPowerStorage();
            if (flag == dev.stannismod.stellurgy.api.satellite.SatelliteProperties.Property.DATA.getFlag())
                maxData += sp.getMaxDataStorage();
            weight += dev.stannismod.stellurgy.Stellurgy.weights().getWeight(stack);
        }
        dev.stannismod.stellurgy.api.satellite.SatelliteProperties finalProps =
                new dev.stannismod.stellurgy.api.satellite.SatelliteProperties(
                        powerGeneration, powerStorage + 720, typeId, maxData, weight);
        long satId = DimensionManager.getInstance().getNextSatelliteId();
        finalProps.setId(satId);
        SatelliteBase sat = dev.stannismod.stellurgy.api.SatelliteRegistry.getNewSatellite(typeId);
        if (sat == null) {
            ProbeShared.send(sender, "{\"error\":\"unknown satellite type\",\"type\":\""
                    + ProbeShared.escapeJson(typeId) + "\"}");
            return;
        }
        try {
            java.lang.reflect.Field f = dev.stannismod.stellurgy.api.satellite.SatelliteBase
                    .class.getDeclaredField("satelliteProperties");
            f.setAccessible(true);
            f.set(sat, finalProps);
        } catch (ReflectiveOperationException e) {
            ProbeShared.send(sender, "{\"error\":\"failed to inject satelliteProperties\",\"msg\":\""
                    + ProbeShared.escapeJson(e.getMessage()) + "\"}");
            return;
        }
        sat.setDimensionId(dim);
        probe.rocketMission.initMissionPersistentNbtIfNeeded(sat);
        props.addSatellite(sat, dim, false);
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("ok", true);
        info.put("id", satId);
        info.put("type", typeId);
        info.put("primaryMeta", primaryMeta);
        info.put("powerGen", powerGeneration);
        info.put("powerStorage", powerStorage + 720);
        info.put("maxData", maxData);
        ProbeShared.send(sender, ProbeShared.jsonMap(info));
    }


    /**
     * TileSatelliteTerminal probe.
     *
     * <p>{@code info} READS what the terminal itself published: the outcome of its last try
     * ({@code TileSatelliteTerminal.Outcome}, by name), what its last contact brought and the
     * rows it has downloaded. It computes no status of its own.</p>
     *
     * <p>Subcommands:
     * <ul>
     *   <li>{@code satellite-terminal info <dim> <x> <y> <z>}</li>
     *   <li>{@code satellite-terminal load-chip <dim> <x> <y> <z> <satId>}
     *       — programs an ItemSatelliteIdentificationChip with the given
     *       satellite id and places it in slot 0. Sister of
     *       {@code terraforming terminal-load-chip}.</li>
     *   <li>{@code satellite-terminal press-erase <dim> <x> <y> <z>} —
     *       invokes the production {@code onInventoryButtonPressed(1)} path
     *       that erases the chip's NBT AND removes the linked satellite
     *       from its dim's DimensionProperties (the destructive "kill
     *       satellite" button in the GUI). Returns pre/post chip + dim
     *       state for assertion.</li>
     * </ul>
     */
    void handleSatelliteTerminal(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length >= 5 && "info".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (!(tile instanceof dev.stannismod.stellurgy.tile.satellite.TileSatelliteTerminal)) {
                ProbeShared.send(sender, "{\"error\":\"tile not TileSatelliteTerminal\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            dev.stannismod.stellurgy.tile.satellite.TileSatelliteTerminal terminal =
                    (dev.stannismod.stellurgy.tile.satellite.TileSatelliteTerminal) tile;
            dev.stannismod.stellurgy.api.satellite.SatelliteBase sat = terminal.getSatelliteFromSlot(0);
            net.minecraft.item.ItemStack slot0 = terminal.getStackInSlot(0);
            long slotSatId = -1L;
            if (!slot0.isEmpty() && slot0.hasTagCompound()) {
                slotSatId = slot0.getTagCompound().getLong("satelliteId");
            }
            net.minecraftforge.energy.IEnergyStorage es = tile.hasCapability(
                    net.minecraftforge.energy.CapabilityEnergy.ENERGY, null)
                    ? tile.getCapability(net.minecraftforge.energy.CapabilityEnergy.ENERGY, null)
                    : null;
            int energy = es != null ? es.getEnergyStored() : -1;
            dev.stannismod.stellurgy.tile.satellite.TerminalReadout readout = terminal.readout();
            dev.stannismod.stellurgy.tile.satellite.TerminalReadout.Contact last = readout.last();
            List<Map<String, Object>> rows = new ArrayList<>();
            for (dev.stannismod.stellurgy.tile.satellite.TerminalReadout.Row row : readout.rows()) {
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("tick", row.tick);
                r.put("phase", row.phaseRad);
                r.put("kind", row.kind.name());
                r.put("count", row.count);
                r.put("slot", row.slot);
                r.put("rate", row.gyPerS().isPresent() ? (Object) row.gyPerS().getAsDouble() : null);
                r.put("fromProbe", row.fromProbe);
                r.put("rescued", row.rescued());
                r.put("overrange", row.overrange());
                r.put("residual", row.residualS2().isPresent() ? (Object) row.residualS2().getAsDouble() : null);
                r.put("rangeLimit", row.rangeLimitS2().isPresent() ? (Object) row.rangeLimitS2().getAsDouble() : null);
                r.put("uncertainty", row.uncertaintyS2().isPresent() ? (Object) row.uncertaintyS2().getAsDouble() : null);
                r.put("xG", row.xGS4PerM2().isPresent() ? (Object) row.xGS4PerM2().getAsDouble() : null);
                r.put("xE", row.xET2PerM2().isPresent() ? (Object) row.xET2PerM2().getAsDouble() : null);
                rows.add(r);
            }
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("ok", true);
            info.put("outcome", terminal.outcome().name());
            info.put("slotSatId", slotSatId);
            info.put("satClass", sat == null ? "" : sat.getClass().getName());
            info.put("energy", energy);
            info.put("terminalData", terminal.getDataObject().getData());
            info.put("received", last.received);
            info.put("lostAboard", last.lostAboard);
            info.put("partsFailed", last.partsFailed);
            info.put("readings", last.readings);
            info.put("missed", last.missed);
            info.put("powerPerTick", last.powerPerTick);
            info.put("powerPerOperation", terminal.getPowerPerOperation());
            info.put("aboard", last.aboard);
            info.put("capacity", last.capacity);
            info.put("rows", rows);
            info.put("rowsDropped", readout.droppedRows());
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        if (args.length >= 6 && "load-chip".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            long satId = Long.parseLong(args[5]);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (!(tile instanceof dev.stannismod.stellurgy.tile.satellite.TileSatelliteTerminal)) {
                ProbeShared.send(sender, "{\"error\":\"tile not TileSatelliteTerminal\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            dev.stannismod.stellurgy.api.satellite.SatelliteBase sat =
                    dev.stannismod.stellurgy.dimension.DimensionManager.getInstance().getSatellite(satId);
            if (sat == null) {
                ProbeShared.send(sender, "{\"error\":\"satellite not registered globally\",\"satId\":" + satId + "}");
                return;
            }
            net.minecraft.item.Item chipItem =
                    dev.stannismod.stellurgy.api.StellurgyItems.itemSatelliteIdChip;
            if (!(chipItem instanceof dev.stannismod.stellurgy.item.ItemSatelliteIdentificationChip)) {
                ProbeShared.send(sender, "{\"error\":\"itemSatelliteIdChip not registered\"}");
                return;
            }
            dev.stannismod.stellurgy.item.ItemSatelliteIdentificationChip chip =
                    (dev.stannismod.stellurgy.item.ItemSatelliteIdentificationChip) chipItem;
            net.minecraft.item.ItemStack stack = new net.minecraft.item.ItemStack(chip);
            chip.setSatellite(stack, sat);
            ((dev.stannismod.stellurgy.tile.satellite.TileSatelliteTerminal) tile)
                    .setInventorySlotContents(0, stack);
            ProbeShared.send(sender, "{\"ok\":true,\"satId\":" + satId + ",\"dim\":" + dim
                    + ",\"chipItem\":\"" + chip.getRegistryName() + "\""
                    + ",\"satDim\":" + sat.getDimensionId() + "}");
            return;
        }
        if (args.length >= 5 && "press-erase".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (!(tile instanceof dev.stannismod.stellurgy.tile.satellite.TileSatelliteTerminal)) {
                ProbeShared.send(sender, "{\"error\":\"tile not TileSatelliteTerminal\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            dev.stannismod.stellurgy.tile.satellite.TileSatelliteTerminal terminal =
                    (dev.stannismod.stellurgy.tile.satellite.TileSatelliteTerminal) tile;
            net.minecraft.item.ItemStack pre = terminal.getStackInSlot(0);
            long preSatId = pre.hasTagCompound() ? pre.getTagCompound().getLong("satelliteId") : -1L;
            int preSatDim = -1;
            boolean preSatRegistered = false;
            if (preSatId >= 0) {
                dev.stannismod.stellurgy.api.satellite.SatelliteBase preSat =
                        dev.stannismod.stellurgy.dimension.DimensionManager.getInstance().getSatellite(preSatId);
                if (preSat != null) {
                    preSatDim = preSat.getDimensionId();
                    DimensionProperties props = dev.stannismod.stellurgy.dimension.DimensionManager
                            .getInstance().getDimensionProperties(preSatDim);
                    preSatRegistered = props != null && props.getSatellite(preSatId) != null;
                }
            }
            // onInventoryButtonPressed(1) is the CLIENT half — it only does
            // PacketHandler.sendToServer(id 101), which throws on a dedicated
            // server (no client->server channel). Invoke the SERVER half
            // directly: useNetworkData(.., id=101) runs the production erase path
            // (removes satellite from DimensionProperties, blanks NBT via
            // chip.erase(stack)).
            terminal.useNetworkData(null, net.minecraftforge.fml.relauncher.Side.SERVER,
                    (byte) 101, new net.minecraft.nbt.NBTTagCompound());
            net.minecraft.item.ItemStack post = terminal.getStackInSlot(0);
            boolean postNbtNull = !post.hasTagCompound();
            boolean postSlotEmpty = post.isEmpty();
            boolean postSatStillRegistered = false;
            if (preSatId >= 0) {
                DimensionProperties props = dev.stannismod.stellurgy.dimension.DimensionManager
                        .getInstance().getDimensionProperties(preSatDim);
                postSatStillRegistered = props != null && props.getSatellite(preSatId) != null;
            }
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("ok", true);
            info.put("preSatId", preSatId);
            info.put("preSatDim", preSatDim);
            info.put("preSatRegistered", preSatRegistered);
            info.put("postSlotEmpty", postSlotEmpty);
            info.put("postNbtNull", postNbtNull);
            info.put("postSatRegistered", postSatStillRegistered);
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown satellite-terminal subcommand — try info <dim> <x> <y> <z> | load-chip <dim> <x> <y> <z> <satId> | press-erase <dim> <x> <y> <z>\"}");
    }


    /**
     * Take back a satellite property this probe registered for one repro. The item-property registry
     * is the game's for the life of the JVM and has no removal API, so an orphan left here would be
     * seen by every later build. The registry keys by stack identity, so the same stack removes it.
     */
    @SuppressWarnings("unchecked")
    private static void unregisterSatelliteProperty(net.minecraft.item.ItemStack key) {
        try {
            java.lang.reflect.Field f = dev.stannismod.stellurgy.api.SatelliteRegistry.class
                    .getDeclaredField("itemPropertiesRegistry");
            f.setAccessible(true);
            ((java.util.Map<net.minecraft.item.ItemStack, ?>) f.get(null)).remove(key);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("cannot take back the probe's satellite property", e);
        }
    }

}