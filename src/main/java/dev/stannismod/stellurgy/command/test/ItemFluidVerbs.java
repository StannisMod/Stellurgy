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
 * ItemFluid verbs of the stellurgytest probe command, split out of
 * TestProbeCommand as a packaging-only move: bodies and signatures are
 * unchanged, and the dispatcher reaches this family through its field
 * on TestProbeCommand.
 */
final class ItemFluidVerbs {
    private final TestProbeCommand probe;

    ItemFluidVerbs(TestProbeCommand probe) {
        this.probe = probe;
    }

    /**
     * The `weight` verbs' own engine and what was added to it; rebuilt after every addition.
     */
    private final java.util.Map<String, Double> probeWeightOverrides = new java.util.LinkedHashMap<>();

    private final java.util.Map<String, Double> probeWeightRegex = new java.util.LinkedHashMap<>();

    private dev.stannismod.stellurgy.util.WeightEngine probeWeights;

    /** The config's content scale before `weight` first changed it; `weight reset` puts it back. */
    private Double parkedContentScale;


    /**
     * Looks up the first non-empty OreDictionary entry registered under
     * {@code oreName} and returns the matching {@code IBlockState} (block +
     * meta). Used to resolve {@code "coilCopper"}, {@code "blockSteel"},
     * {@code "blockTitanium"}, {@code "slab"} etc. — names backing the
     * libVulpes structure validator's String entries that resolve via
     * {@link net.minecraftforge.oredict.OreDictionary}. Returns {@code null}
     * if no entry is registered (e.g. mod-compat dependency missing).
     */
    static net.minecraft.block.state.IBlockState firstOreDictBlockState(String oreName) {
        java.util.List<net.minecraft.item.ItemStack> stacks =
                net.minecraftforge.oredict.OreDictionary.getOres(oreName);
        if (stacks == null || stacks.isEmpty()) return null;
        net.minecraft.item.ItemStack stack = stacks.get(0);
        if (stack.isEmpty()) return null;
        net.minecraft.block.Block block = net.minecraft.block.Block.getBlockFromItem(stack.getItem());
        if (block == null || block == net.minecraft.init.Blocks.AIR) return null;
        int meta = stack.getItem().getMetadata(stack.getItemDamage());
        @SuppressWarnings("deprecation")
        net.minecraft.block.state.IBlockState state = block.getStateFromMeta(meta);
        return state;
    }


    /**
     * {@code /stellurgytest oredict ...} — READ-ONLY views of Forge's ore dictionary that never
     * RESERVE a name. {@code OreDictionary.getOres(String)} creates the entry it is asked about, so a
     * probe built on it would turn "this name is unknown" into "this name is reserved and empty" by
     * the act of asking; both sub-verbs below go through the non-creating lookup.
     * <ul>
     *   <li>{@code get <name>} — {@code exists} (reserved at all), {@code entries} (how many stacks
     *       are registered under it) and {@code first}: the FIRST registered stack as the dictionary
     *       holds it — its item, meta and count — or {@code null}. The count is reported because the
     *       stacks the dictionary hands out are its own prototypes, and a caller that mutates one
     *       instead of copying it changes what every later reader of that name receives;</li>
     *   <li>{@code empty} — every name that is reserved but has NO registered stack: the names a
     *       pack can reference that resolve to nothing because the mod providing them is absent.</li>
     * </ul>
     */
    void handleOreDict(ICommandSender sender, String[] args) {
        if (args.length >= 2 && "get".equalsIgnoreCase(args[0])) {
            String name = args[1];
            boolean exists = net.minecraftforge.oredict.OreDictionary.doesOreNameExist(name);
            List<net.minecraft.item.ItemStack> stacks =
                    net.minecraftforge.oredict.OreDictionary.getOres(name, false);
            StringBuilder out = new StringBuilder("{\"name\":\"").append(ProbeShared.escapeJson(name))
                    .append("\",\"exists\":").append(exists)
                    .append(",\"entries\":").append(stacks.size())
                    .append(",\"first\":");
            if (stacks.isEmpty()) {
                out.append("null");
            } else {
                net.minecraft.item.ItemStack first = stacks.get(0);
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("item", first.getItem().getRegistryName() == null
                        ? "null" : first.getItem().getRegistryName().toString());
                m.put("meta", first.getMetadata());
                m.put("count", first.getCount());
                out.append(ProbeShared.jsonMap(m));
            }
            out.append('}');
            ProbeShared.send(sender, out.toString());
            return;
        }
        if (args.length >= 1 && "empty".equalsIgnoreCase(args[0])) {
            List<String> names = new java.util.ArrayList<>();
            for (String name : net.minecraftforge.oredict.OreDictionary.getOreNames()) {
                if (net.minecraftforge.oredict.OreDictionary.getOres(name, false).isEmpty()) {
                    names.add(name);
                }
            }
            Collections.sort(names);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("names", names);
            ProbeShared.send(sender, ProbeShared.jsonMap(out));
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"usage: /stellurgytest oredict get <name> | empty\"}");
    }

    // Item / enchantment registry probes -------------------------


    /**
     * {@code /stellurgytest item check <item-id> [capability]} —
     * * registry presence of the item;
     * * its unlocalized name;
     * * whether a freshly-created ItemStack exposes the named capability
     * (currently supports "protective-armor", or omit to skip the cap check).
     */
    void handleItem(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length < 2 || !"check".equalsIgnoreCase(args[0])) {
            ProbeShared.send(sender, "{\"error\":\"unknown item subcommand — try check <item-id> [capability]\"}");
            return;
        }
        String itemId = args[1];
        net.minecraft.item.Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(itemId));
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("id", itemId);
        info.put("registered", item != null);
        if (item == null) {
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        info.put("itemClass", item.getClass().getName());
        info.put("unlocalizedName", item.getUnlocalizedName());

        if (args.length >= 3) {
            String capName = args[2];
            net.minecraft.item.ItemStack stack = new net.minecraft.item.ItemStack(item);
            boolean has = false;
            if ("protective-armor".equalsIgnoreCase(capName)) {
                if (dev.stannismod.stellurgy.api.capability.CapabilitySpaceArmor.PROTECTIVEARMOR != null) {
                    has = stack.hasCapability(
                            dev.stannismod.stellurgy.api.capability.CapabilitySpaceArmor.PROTECTIVEARMOR,
                            null);
                }
            } else if ("fluid-handler".equalsIgnoreCase(capName)) {
                has = stack.hasCapability(
                        net.minecraftforge.fluids.capability.CapabilityFluidHandler.FLUID_HANDLER_ITEM_CAPABILITY,
                        null);
            } else {
                info.put("capability_error", "unknown capability \"" + capName + "\"");
            }
            info.put("capability", capName);
            info.put("hasCapability", has);
        }
        ProbeShared.send(sender, ProbeShared.jsonMap(info));
    }


    /**
     * {@code /stellurgytest weight ...} — probes the {@link dev.stannismod.stellurgy.util.WeightEngine}.
     * Verbs:
     *   reset                         — restore default tables + scales (test isolation)
     *   item <registry-id> [count]    — resolved mass (kg) of an ItemStack
     *   fluid <fluid-name> <amount>   — resolved mass (kg) of a FluidStack-equivalent
     *   set <registry-id> <mass>      — register an individual override
     *   set-regex <pattern> <mass>    — register a regex rule
     *   content-scale <value>         — set StellurgyConfiguration.contentMassScale
     *   te <dim> <x> <y> <z>          — the block's whole weight and the CONTENT part of it
     *
     * <p>The tables are the PROBE's own engine, built from the shipped defaults plus what {@code set}
     * and {@code set-regex} added — never the game's, whose file is written back at server stop. The
     * two scales are the running config's; {@code reset} puts back what they were before the first
     * change.</p>
     */
    void handleWeight(ICommandSender sender, String[] args) {
        if (args.length == 0) {
            ProbeShared.send(sender, "{\"error\":\"unknown weight subcommand — try reset|item|fluid|set|set-regex|content-scale|te\"}");
            return;
        }
        dev.stannismod.stellurgy.api.StellurgyConfiguration config =
                dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig();
        if (probeWeights == null) {
            com.google.gson.Gson gson = new com.google.gson.Gson();
            probeWeights = dev.stannismod.stellurgy.util.WeightEngine.fromJson("{\"formatVersion\":"
                    + dev.stannismod.stellurgy.util.WeightEngine.FORMAT_VERSION + ",\"individual\":"
                    + gson.toJson(probeWeightOverrides) + ",\"byRegex\":" + gson.toJson(probeWeightRegex) + "}");
        }
        dev.stannismod.stellurgy.util.WeightEngine we = probeWeights;
        Map<String, Object> info = new LinkedHashMap<>();
        String verb = args[0].toLowerCase();
        switch (verb) {
            case "reset":
                probeWeightOverrides.clear();
                probeWeightRegex.clear();
                probeWeights = null;
                if (parkedContentScale != null) {
                    config.contentMassScale = parkedContentScale;
                    parkedContentScale = null;
                }
                info.put("reset", true);
                info.put("materialCount", we.materialCount());
                break;
            case "stock": {
                if (args.length < 3) {
                    ProbeShared.send(sender, "{\"error\":\"stock requires material, product and optional count\"}");
                    return;
                }
                dev.stannismod.stellurgy.libvulpes.api.material.Material material =
                        dev.stannismod.stellurgy.libvulpes.api.material.MaterialRegistry.getMaterialFromName(args[1]);
                dev.stannismod.stellurgy.libvulpes.api.material.AllowedProducts product =
                        dev.stannismod.stellurgy.libvulpes.api.material.AllowedProducts.getProductByName(args[2]);
                if (material == null || product == null || !product.isOfType(material.getAllowedProducts())) {
                    ProbeShared.send(sender, "{\"error\":\"unknown material stock\"}");
                    return;
                }
                int count = args.length >= 4 ? Integer.parseInt(args[3]) : 1;
                net.minecraft.item.ItemStack stock = material.getProduct(product, count);
                info.put("id", stock.getItem().getRegistryName().toString());
                info.put("meta", stock.getItemDamage());
                info.put("count", stock.getCount());
                info.put("weight", we.getWeight(stock));
                dev.stannismod.stellurgy.api.satellite.SatelliteProperties properties =
                        dev.stannismod.stellurgy.api.SatelliteRegistry.getSatelliteProperty(stock);
                info.put("shield", properties != null
                        && dev.stannismod.stellurgy.api.satellite.SatelliteProperties.Property.SHIELD
                        .isOfType(properties.getPropertyFlag()));
                break;
            }
            case "item": {
                String id = args[1];
                int count = args.length >= 3 ? Integer.parseInt(args[2]) : 1;
                int metadata = args.length >= 4 ? Integer.parseInt(args[3]) : 0;
                net.minecraft.item.Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(id));
                info.put("id", id);
                info.put("registered", item != null);
                if (item != null) {
                    net.minecraft.item.ItemStack stack = new net.minecraft.item.ItemStack(item, count, metadata);
                    info.put("count", count);
                    info.put("meta", metadata);
                    info.put("weight", we.getWeight(stack));
                }
                break;
            }
            case "fluid": {
                String name = args[1];
                float amount = Float.parseFloat(args[2]);
                net.minecraftforge.fluids.Fluid f = net.minecraftforge.fluids.FluidRegistry.getFluid(name);
                info.put("fluid", name);
                info.put("registered", f != null);
                if (f != null) {
                    info.put("amount", amount);
                    info.put("weight", we.getWeight(f, amount));
                }
                break;
            }
            case "set":
                probeWeightOverrides.put(args[1], Double.parseDouble(args[2]));
                probeWeights = null;
                info.put("set", args[1]);
                info.put("value", Double.parseDouble(args[2]));
                break;
            case "set-regex":
                probeWeightRegex.put(args[1], Double.parseDouble(args[2]));
                probeWeights = null;
                info.put("regex", args[1]);
                info.put("value", Double.parseDouble(args[2]));
                break;
            case "content-scale":
                if (parkedContentScale == null) {
                    parkedContentScale = config.contentMassScale;
                }
                config.contentMassScale = Double.parseDouble(args[1]);
                info.put("contentScale", Double.parseDouble(args[1]));
                break;
            case "te": {
                // te <dim> <x> <y> <z> — what the block at that position weighs as a whole, and the
                // part of it that is CONTENT: the two numbers the content scale must keep apart.
                net.minecraft.world.WorldServer world =
                        sender.getServer() == null ? null : sender.getServer().getWorld(Integer.parseInt(args[1]));
                BlockPos pos = new BlockPos(Integer.parseInt(args[2]), Integer.parseInt(args[3]),
                        Integer.parseInt(args[4]));
                net.minecraft.tileentity.TileEntity te = world == null ? null : world.getTileEntity(pos);
                info.put("worldLoaded", world != null);
                info.put("block", world == null ? "" : String.valueOf(world.getBlockState(pos).getBlock().getRegistryName()));
                info.put("hasTile", te != null);
                if (te != null) {
                    info.put("content", we.getTEWeight(te));
                    info.put("total", we.getWeight(world, pos));
                }
                break;
            }
            default:
                ProbeShared.send(sender, "{\"error\":\"unknown weight subcommand\",\"sub\":\"" + verb + "\"}");
                return;
        }
        info.put("ok", true);
        ProbeShared.send(sender, ProbeShared.jsonMap(info));
    }


    /**
     * {@code /stellurgytest wear ...} — probes the part-wear capability on world blocks
     * (motors / fuel tanks / seats hosting a TileWearable):
     * get <dim> <x> <y> <z>           — registered + current/max wear stage
     * set <dim> <x> <y> <z> <stage>   — force the wear stage at a position
     */
    void handleWear(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length == 0) {
            ProbeShared.send(sender, "{\"error\":\"usage: wear get|set|station-load|rocket-status ...\"}");
            return;
        }
        String verb = args[0].toLowerCase();

        // wear rocket-status <entityId> <seatFraction> — worn tanks + worn-seat
        // predicate of an assembled rocket (the data the launch gate reads).
        if ("rocket-status".equals(verb)) {
            EntityRocket rocket = probe.rocketMission.findRocket(server, Integer.parseInt(args[1]));
            double frac = args.length >= 3 ? Double.parseDouble(args[2]) : 0.7;
            Map<String, Object> info = new LinkedHashMap<>();
            if (rocket == null) {
                info.put("found", false);
                ProbeShared.send(sender, ProbeShared.jsonMap(info));
                return;
            }
            info.put("found", true);
            info.put("wornTankCount", rocket.storage.getWornTanks().size());
            info.put("hasCriticallyWornSeat", rocket.storage.hasCriticallyWornSeat(frac));
            info.put("breakingProb", rocket.storage.getBreakingProbability());
            info.put("ok", true);
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }

        // wear damage-parts <entityId> [iterations] — drive StorageChunk.damageParts()
        // directly (the same accrual entry point production calls on landing) N times,
        // then report the resulting breaking probability. Lets a test observe whether
        // wear ACCRUES (partsWearSystem on) or stays put (system off) deterministically,
        // without depending on a free-flight landing tick.
        if ("damage-parts".equals(verb)) {
            EntityRocket rocket = probe.rocketMission.findRocket(server, Integer.parseInt(args[1]));
            int iterations = args.length >= 3 ? Integer.parseInt(args[2]) : 1;
            Map<String, Object> info = new LinkedHashMap<>();
            if (rocket == null || rocket.storage == null) {
                info.put("found", false);
                ProbeShared.send(sender, ProbeShared.jsonMap(info));
                return;
            }
            double before = rocket.storage.getBreakingProbability();
            for (int i = 0; i < iterations; i++) {
                rocket.storage.damageParts();
            }
            info.put("found", true);
            info.put("iterations", iterations);
            info.put("breakingProbBefore", before);
            info.put("breakingProb", rocket.storage.getBreakingProbability());
            info.put("ok", true);
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }

        // wear station-load <dim> <x> <y> <z> <slot> <ore:name|item-id> <count>
        if ("station-load".equals(verb)) {
            int dim = Integer.parseInt(args[1]);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            BlockPos pos = new BlockPos(Integer.parseInt(args[2]), Integer.parseInt(args[3]), Integer.parseInt(args[4]));
            TileEntity te = world.getTileEntity(pos);
            Map<String, Object> info = new LinkedHashMap<>();
            if (!(te instanceof dev.stannismod.stellurgy.tile.infrastructure.TileRocketServiceStation)) {
                info.put("error", "no service station at pos");
                ProbeShared.send(sender, ProbeShared.jsonMap(info));
                return;
            }
            int slot = Integer.parseInt(args[5]);
            String spec = args[6];
            int count = Integer.parseInt(args[7]);
            net.minecraft.item.ItemStack stack;
            if (spec.startsWith("ore:")) {
                java.util.List<net.minecraft.item.ItemStack> ores =
                        net.minecraftforge.oredict.OreDictionary.getOres(spec.substring(4));
                if (ores.isEmpty()) {
                    info.put("error", "ore dict empty: " + spec);
                    ProbeShared.send(sender, ProbeShared.jsonMap(info));
                    return;
                }
                stack = ores.get(0).copy();
            } else {
                // <item-id>[#damage]: a damage after '#' stocks that variant — a worn spare part.
                int mark = spec.indexOf('#');
                String itemId = mark >= 0 ? spec.substring(0, mark) : spec;
                net.minecraft.item.Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(itemId));
                if (item == null) {
                    info.put("error", "item not found: " + spec);
                    ProbeShared.send(sender, ProbeShared.jsonMap(info));
                    return;
                }
                stack = new net.minecraft.item.ItemStack(item, 1,
                        mark >= 0 ? ProbeShared.parseIntOr(spec.substring(mark + 1), 0) : 0);
            }
            stack.setCount(count);
            ((dev.stannismod.stellurgy.tile.infrastructure.TileRocketServiceStation) te)
                    .getRepairInventory().setStackInSlot(slot, stack);
            info.put("loaded", stack.getItem().getRegistryName().toString());
            info.put("damage", stack.getItemDamage());
            info.put("count", count);
            info.put("ok", true);
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }

        // wear get|set <dim> <x> <y> <z> [stage]
        if (args.length < 5) {
            ProbeShared.send(sender, "{\"error\":\"usage: wear get|set <dim> <x> <y> <z> [stage]\"}");
            return;
        }
        int dim = Integer.parseInt(args[1]);
        net.minecraft.world.WorldServer world = server.getWorld(dim);
        BlockPos pos = new BlockPos(Integer.parseInt(args[2]), Integer.parseInt(args[3]), Integer.parseInt(args[4]));
        dev.stannismod.stellurgy.api.capability.IPartWear wear =
                dev.stannismod.stellurgy.api.capability.CapabilityWear.get(world.getTileEntity(pos));

        Map<String, Object> info = new LinkedHashMap<>();
        info.put("pos", new int[]{pos.getX(), pos.getY(), pos.getZ()});
        info.put("registered", wear != null);
        if (wear == null) {
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        if ("set".equals(verb)) {
            if (args.length < 6) {
                ProbeShared.send(sender, "{\"error\":\"usage: wear set <dim> <x> <y> <z> <stage>\"}");
                return;
            }
            wear.setStage(Integer.parseInt(args[5]));
        }
        info.put("stage", wear.getStage());
        info.put("maxStage", wear.getMaxStage());
        info.put("ok", true);
        ProbeShared.send(sender, ProbeShared.jsonMap(info));
    }


    /**
     * {@code /stellurgytest enchant check <enchant-id>} — reports whether an
     * enchantment is registered. Used to verify the spacebreathing enchant lands
     * during Stellurgy init.
     */
    void handleEnchant(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length >= 2 && "check".equalsIgnoreCase(args[0])) {
            String id = args[1];
            net.minecraft.enchantment.Enchantment ench =
                    ForgeRegistries.ENCHANTMENTS.getValue(new ResourceLocation(id));
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("id", id);
            info.put("registered", ench != null);
            if (ench != null) {
                info.put("name", ench.getName());
                info.put("maxLevel", ench.getMaxLevel());
                info.put("rarity", ench.getRarity().name());
            }
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        if (args.length >= 2 && "validates-as-airsuit".equalsIgnoreCase(args[0])) {
            // Synthesises an ItemStack of the given item, optionally enchants it
            // with the Stellurgy space-protection enchant ("spacebreathing"), and
            // reports whether ItemAirUtils.isStackValidAirContainer accepts it.
            // The acceptance branch is the production gateway for vacuum-damage
            // bypass via AtmosphereNeedsSuit.protectsFrom -> ItemAirWrapper.
            String itemId = args[1];
            boolean withEnchant = args.length >= 3 && Boolean.parseBoolean(args[2]);
            net.minecraft.item.Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(itemId));
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("itemId", itemId);
            info.put("registered", item != null);
            info.put("withEnchant", withEnchant);
            if (item == null) {
                ProbeShared.send(sender, ProbeShared.jsonMap(info));
                return;
            }
            net.minecraft.item.ItemStack stack = new net.minecraft.item.ItemStack(item);
            if (withEnchant) {
                if (dev.stannismod.stellurgy.api.StellurgyAPI.enchantmentSpaceProtection == null) {
                    info.put("error", "spaceProtection enchant not initialised");
                    ProbeShared.send(sender, ProbeShared.jsonMap(info));
                    return;
                }
                stack.addEnchantment(dev.stannismod.stellurgy.api.StellurgyAPI.enchantmentSpaceProtection, 1);
            }
            boolean isAirContainer = dev.stannismod.stellurgy.util.ItemAirUtils.INSTANCE
                    .isStackValidAirContainer(stack);
            info.put("isAirContainer", isAirContainer);
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown enchant subcommand — try check <id> | validates-as-airsuit <itemId> [withEnchant]\"}");
    }

    // CO2 scrubber probe ----------------------------------------------


    /**
     * {@code /stellurgytest scrubber consume <dim> <x> <y> <z>} — invokes
     * {@code TileCO2Scrubber.useCharge()} once. Returns whether a charge was
     * consumed and the cartridge's resulting durability damage; tests use
     * before/after diffs to lock down the per-call increment contract.
     */
    void handleScrubber(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length < 4 || !"consume".equalsIgnoreCase(args[0])) {
            ProbeShared.send(sender, "{\"error\":\"unknown scrubber subcommand — try consume <dim> <x> <y> <z>\"}");
            return;
        }
        int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
        int x = ProbeShared.parseIntOr(args[2], 0);
        int y = ProbeShared.parseIntOr(args[3], 0);
        int z = args.length >= 5 ? ProbeShared.parseIntOr(args[4], 0) : 0;
        net.minecraft.world.WorldServer world = server.getWorld(dim);
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
            return;
        }
        TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
        if (!(tile instanceof dev.stannismod.stellurgy.tile.atmosphere.TileCO2Scrubber)) {
            ProbeShared.send(sender, "{\"error\":\"tile not TileCO2Scrubber\",\"tile\":\""
                    + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
            return;
        }
        dev.stannismod.stellurgy.tile.atmosphere.TileCO2Scrubber scrubber =
                (dev.stannismod.stellurgy.tile.atmosphere.TileCO2Scrubber) tile;
        net.minecraft.item.ItemStack pre = scrubber.getStackInSlot(0);
        int damageBefore = pre.isEmpty() ? -1 : pre.getItemDamage();
        boolean consumed = scrubber.useCharge();
        net.minecraft.item.ItemStack post = scrubber.getStackInSlot(0);
        int damageAfter = post.isEmpty() ? -1 : post.getItemDamage();
        ProbeShared.send(sender, "{\"ok\":true,\"consumed\":" + consumed
                + ",\"damageBefore\":" + damageBefore
                + ",\"damageAfter\":" + damageAfter
                + ",\"comparatorOverride\":" + scrubber.getComparatorOverride() + "}");
    }

    // Gas charge pad probe --------------------------------------------


    /**
     * {@code /stellurgytest gascharge fill-suit <dim> <x> <y> <z>} — invokes the
     * same fluid-transfer code path that {@code TileGasChargePad.canPerformFunction}
     * runs against a player standing on the pad, but against a synthetic
     * {@code spaceChestplate} stack. Removes the need to spawn a real entity
     * for the headless harness while still pinning the contract:
     * <em>oxygen in pad tank ends up in suit air when the chestplate is
     * empty</em>.
     *
     * <p>Returns {@code {filled: <int>, airBefore: 0, airAfter: <int>,
     * tankBefore: <int>, tankAfter: <int>}}.</p>
     */
    void handleGasCharge(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length < 4 || !"fill-suit".equalsIgnoreCase(args[0])) {
            ProbeShared.send(sender, "{\"error\":\"unknown gascharge subcommand — try fill-suit <dim> <x> <y> <z> [itemId] [withSpaceEnchant]\"}");
            return;
        }
        int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
        int x = ProbeShared.parseIntOr(args[2], 0);
        int y = ProbeShared.parseIntOr(args[3], 0);
        int z = args.length >= 5 ? ProbeShared.parseIntOr(args[4], 0) : 0;
        // Defaults: enchanted iron chestplate — exercises the ItemAirWrapper
        // branch of TileGasChargePad.canPerformFunction. (A bare
        // spaceChestplate has 0 max-air until oxygen tanks are inserted into
        // its modular inventory, so a fresh stack would no-op — the wrapper
        // path is the deterministic one.)
        String itemId = args.length >= 7 ? args[5] : "minecraft:iron_chestplate";
        boolean withEnchant = args.length < 7 || Boolean.parseBoolean(args[6]);
        net.minecraft.world.WorldServer world = server.getWorld(dim);
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
            return;
        }
        TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
        if (!(tile instanceof dev.stannismod.stellurgy.tile.atmosphere.TileGasChargePad)) {
            ProbeShared.send(sender, "{\"error\":\"tile not TileGasChargePad\",\"tile\":\""
                    + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
            return;
        }
        dev.stannismod.stellurgy.tile.atmosphere.TileGasChargePad pad =
                (dev.stannismod.stellurgy.tile.atmosphere.TileGasChargePad) tile;
        net.minecraft.item.Item chest = ForgeRegistries.ITEMS.getValue(new ResourceLocation(itemId));
        if (chest == null) {
            ProbeShared.send(sender, "{\"error\":\"item not registered\",\"id\":\"" + ProbeShared.escapeJson(itemId) + "\"}");
            return;
        }
        net.minecraft.item.ItemStack stack = new net.minecraft.item.ItemStack(chest);
        if (withEnchant) {
            if (dev.stannismod.stellurgy.api.StellurgyAPI.enchantmentSpaceProtection == null) {
                ProbeShared.send(sender, "{\"error\":\"spaceProtection enchant not initialised\"}");
                return;
            }
            stack.addEnchantment(dev.stannismod.stellurgy.api.StellurgyAPI.enchantmentSpaceProtection, 1);
        }
        // Mirror TileGasChargePad.canPerformFunction's fillable resolution.
        dev.stannismod.stellurgy.api.armor.IFillableArmor fillable = null;
        if (stack.getItem() instanceof dev.stannismod.stellurgy.api.armor.IFillableArmor) {
            fillable = (dev.stannismod.stellurgy.api.armor.IFillableArmor) stack.getItem();
        } else if (dev.stannismod.stellurgy.util.ItemAirUtils.INSTANCE.isStackValidAirContainer(stack)) {
            fillable = new dev.stannismod.stellurgy.util.ItemAirUtils.ItemAirWrapper(stack);
        }
        if (fillable == null) {
            ProbeShared.send(sender, "{\"error\":\"item not IFillableArmor and not valid air container\","
                    + "\"item\":\"" + ProbeShared.escapeJson(itemId) + "\"}");
            return;
        }
        // Start the suit empty so any transfer is visible (production semantics:
        // pad fills the delta between current and max air).
        fillable.setAirRemaining(stack, 0);
        int airBefore = fillable.getAirRemaining(stack);
        int tankBefore = padTankAmount(pad);
        int amtFluid = fillable.getMaxAir(stack) - airBefore;
        net.minecraftforge.fluids.FluidStack drained = pad.drain(amtFluid, false);
        int filled = 0;
        if (amtFluid > 0 && drained != null
                && dev.stannismod.stellurgy.libvulpes.util.FluidUtils.areFluidsSameType(drained.getFluid(),
                dev.stannismod.stellurgy.api.StellurgyFluids.fluidOxygen)
                && drained.amount > 0) {
            net.minecraftforge.fluids.FluidStack actual = pad.drain(amtFluid, true);
            filled = fillable.increment(stack, actual.amount);
        }
        int airAfter = fillable.getAirRemaining(stack);
        int tankAfter = padTankAmount(pad);
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("ok", true);
        info.put("filled", filled);
        info.put("airBefore", airBefore);
        info.put("airAfter", airAfter);
        info.put("tankBefore", tankBefore);
        info.put("tankAfter", tankAfter);
        ProbeShared.send(sender, ProbeShared.jsonMap(info));
    }


    private static int padTankAmount(dev.stannismod.stellurgy.tile.atmosphere.TileGasChargePad pad) {
        net.minecraftforge.fluids.capability.IFluidHandler h = ProbeShared.findFluidHandler(pad);
        if (h == null) return -1;
        int total = 0;
        for (net.minecraftforge.fluids.capability.IFluidTankProperties p : h.getTankProperties()) {
            if (p.getContents() != null) total += p.getContents().amount;
        }
        return total;
    }

    // Fluid handling probes (generic Forge IFluidHandler) -------


    /**
     * {@code /stellurgytest fluid inject <dim> <x> <y> <z> <fluidName> <amount>} —
     * fills the tile's Forge IFluidHandler with the named fluid.
     * <p>
     * {@code /stellurgytest fluid stored <dim> <x> <y> <z>} — dumps tank states.
     */
    void handleFluid(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length >= 4 && "stored".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = args.length >= 5 ? ProbeShared.parseIntOr(args[4], 0) : 0;
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (tile == null) {
                ProbeShared.send(sender, "{\"error\":\"no tile entity\",\"pos\":[" + x + "," + y + "," + z + "]}");
                return;
            }
            net.minecraftforge.fluids.capability.IFluidHandler handler =
                    ProbeShared.findFluidHandler(tile);
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("tileClass", tile.getClass().getName());
            if (handler == null) {
                info.put("hasFluid", false);
            } else {
                info.put("hasFluid", true);
                net.minecraftforge.fluids.capability.IFluidTankProperties[] props = handler.getTankProperties();
                StringBuilder tanksJson = new StringBuilder("[");
                for (int i = 0; i < props.length; i++) {
                    net.minecraftforge.fluids.FluidStack contents = props[i].getContents();
                    if (i > 0) tanksJson.append(',');
                    tanksJson.append("{\"capacity\":").append(props[i].getCapacity());
                    if (contents == null) {
                        tanksJson.append(",\"fluid\":null}");
                    } else {
                        tanksJson.append(",\"fluid\":\"").append(ProbeShared.escapeJson(contents.getFluid().getName()))
                                .append("\",\"amount\":").append(contents.amount).append('}');
                    }
                }
                tanksJson.append(']');
                info.put("tanks_RAW", tanksJson.toString());
            }
            // Hand-emit because jsonMap doesn't pass tanks_RAW through cleanly.
            StringBuilder out = new StringBuilder("{");
            out.append("\"tileClass\":\"").append(ProbeShared.escapeJson(tile.getClass().getName())).append('"');
            out.append(",\"hasFluid\":").append(handler != null);
            if (handler != null) {
                out.append(",\"tanks\":").append(info.get("tanks_RAW"));
            }
            out.append('}');
            ProbeShared.send(sender, out.toString());
            return;
        }
        if (args.length >= 7 && "inject".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            String fluidName = args[5];
            int amount = ProbeShared.parseIntOr(args[6], 0);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (tile == null) {
                ProbeShared.send(sender, "{\"error\":\"no tile entity\",\"pos\":[" + x + "," + y + "," + z + "]}");
                return;
            }
            net.minecraftforge.fluids.Fluid fluid =
                    net.minecraftforge.fluids.FluidRegistry.getFluid(fluidName);
            if (fluid == null) {
                ProbeShared.send(sender, "{\"error\":\"fluid not registered\",\"name\":\""
                        + ProbeShared.escapeJson(fluidName) + "\"}");
                return;
            }
            net.minecraftforge.fluids.capability.IFluidHandler handler =
                    ProbeShared.findFluidHandler(tile);
            if (handler == null) {
                ProbeShared.send(sender, "{\"error\":\"tile has no IFluidHandler capability\"}");
                return;
            }
            int filled = handler.fill(new net.minecraftforge.fluids.FluidStack(fluid, amount), true);
            ProbeShared.send(sender, "{\"ok\":true,\"filled\":" + filled
                    + ",\"fluid\":\"" + ProbeShared.escapeJson(fluidName) + "\"}");
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown fluid subcommand — try stored <dim> <x> <y> <z> | inject <dim> <x> <y> <z> <fluidName> <amount>\"}");
    }


    /**
     * {@code /stellurgytest jettison load <dim> <x> <y> <z> <itemId> <count>} — put a stack in the port's
     * slot, the way a hopper would.
     * <p>
     * {@code /stellurgytest jettison info <dim> <x> <y> <z>} — what the port holds, whether its exit is
     * clear, and how many loose item entities are floating within a few blocks of it:
     *
     * <pre>
     * {"ok":true,"held":"stellurgy:carbonDust","heldCount":1,"obstruction":0,"ejected":0}
     * </pre>
     *
     * <p>{@code ejected} is the assertion the contract actually needs — "the dust LEFT" is a claim
     * about the world, not about the slot, and a port that merely voided its contents would empty
     * its slot exactly as convincingly. {@code obstruction} is reported as a DISTANCE rather than a
     * flag so a red test says which block to go and look at.</p>
     */
    void handleJettison(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length < 5
                || !("load".equalsIgnoreCase(args[0]) || "info".equalsIgnoreCase(args[0]))) {
            ProbeShared.send(sender, "{\"error\":\"unknown jettison subcommand — try load <dim> <x> <y> <z>"
                    + " <itemId> <count> | info <dim> <x> <y> <z>\"}");
            return;
        }
        int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
        int x = ProbeShared.parseIntOr(args[2], 0);
        int y = ProbeShared.parseIntOr(args[3], 0);
        int z = ProbeShared.parseIntOr(args[4], 0);
        net.minecraft.world.WorldServer world = server.getWorld(dim);
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
            return;
        }
        BlockPos pos = new BlockPos(x, y, z);
        TileEntity tile = world.getTileEntity(pos);
        if (!(tile instanceof dev.stannismod.stellurgy.tile.infrastructure.TileJettisonPort)) {
            ProbeShared.send(sender, "{\"error\":\"not a TileJettisonPort\",\"tileClass\":\""
                    + ProbeShared.escapeJson(tile == null ? "null" : tile.getClass().getName()) + "\"}");
            return;
        }
        dev.stannismod.stellurgy.tile.infrastructure.TileJettisonPort port =
                (dev.stannismod.stellurgy.tile.infrastructure.TileJettisonPort) tile;

        if ("load".equalsIgnoreCase(args[0])) {
            if (args.length < 7) {
                ProbeShared.send(sender, "{\"error\":\"usage: load <dim> <x> <y> <z> <itemId> <count>\"}");
                return;
            }
            net.minecraft.item.Item item =
                    ForgeRegistries.ITEMS.getValue(new ResourceLocation(args[5]));
            if (item == null) {
                ProbeShared.send(sender, "{\"error\":\"unknown item id\",\"id\":\"" + ProbeShared.escapeJson(args[5]) + "\"}");
                return;
            }
            port.setInventorySlotContents(0,
                    new net.minecraft.item.ItemStack(item, Math.max(1, ProbeShared.parseIntOr(args[6], 1))));
            ProbeShared.send(sender, "{\"ok\":true,\"loaded\":\"" + ProbeShared.escapeJson(args[5]) + "\"}");
            return;
        }

        net.minecraft.item.ItemStack held = port.getStackInSlot(0);
        // Loose items only, and only close by: the port's own muzzle offset puts an ejected stack
        // well under a block away, so a wider box would start counting the world's litter.
        java.util.List<net.minecraft.entity.item.EntityItem> loose = world.getEntitiesWithinAABB(
                net.minecraft.entity.item.EntityItem.class,
                new net.minecraft.util.math.AxisAlignedBB(pos).grow(4.0D));
        ProbeShared.send(sender, "{\"ok\":true,\"held\":\""
                + ProbeShared.escapeJson(held.isEmpty() ? "" : held.getItem().getRegistryName().toString())
                + "\",\"heldCount\":" + held.getCount()
                + ",\"obstruction\":" + port.getObstruction()
                + ",\"ejected\":" + loose.size() + "}");
    }

    // Subsystem-network probe ------------------------------------------

}