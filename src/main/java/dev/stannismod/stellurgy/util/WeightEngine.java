package dev.stannismod.stellurgy.util;

import dev.stannismod.stellurgy.api.StellurgyConfiguration;
import dev.stannismod.stellurgy.api.damage.ImpactKind;
import dev.stannismod.stellurgy.block.BlockBipropellantRocketMotor;
import dev.stannismod.stellurgy.block.BlockFuelTank;
import dev.stannismod.stellurgy.block.BlockPressurizedFluidTank;
import dev.stannismod.stellurgy.block.BlockRocketMotor;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.CapabilityFluidHandler;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.fluids.capability.IFluidTankProperties;
import net.minecraftforge.items.CapabilityItemHandler;
import net.minecraftforge.items.IItemHandler;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Resolves the MASS, in kilograms, of any block, item or fluid — the Minecraft-facing half of the
 * mass model: everything here knows what a Fluid, an ItemStack, a Block or a tile entity IS, works
 * out what it is NAMED and asks the tables (WeightTables, the mod's Minecraft-independent module)
 * what that name masses. One block is one cubic metre, so a table entry is also that material's
 * density in kg/m³. A millibucket of a fluid is a litre of its CONDENSED form, so a fluid row is
 * that form's density in kg/m³ too, and the same row carries the propellant data the engines read
 * (molar mass, a monopropellant's exhaust velocity); the propellant pairs live beside it. Nothing
 * here is a weight: gravity is applied where the force is needed, never baked into the table.
 *
 * Resolution chain for a stack (first hit wins, per single item, before multiplying by count):
 *   1. {@code individual}  — explicit per-registry-name override from weights.json
 *   2. {@code byRegex}     — first matching regex over the registry name
 *   3. Stellurgy component specifics (motor / tank / pressure tank / guidance / loader)
 *   4. {@code materials}   — by the block's {@link Material}
 *   5. Recognised non-block material stock — density and shape volume, including metadata
 *   6. {@code fallback}    — global default
 */
public final class WeightEngine {

    /** The schema version of the file behind these tables; see WeightTables for what a version means. */
    public static final int FORMAT_VERSION = WeightTables.FORMAT_VERSION;

    /** A millibucket is a litre, a thousandth of a cubic metre. */
    private static final double CUBIC_METRES_PER_MB = 1.0 / 1000.0;

    // Stellurgy component defaults (kg) — heavy, purpose-built parts that should not fall back to material.
    // An empty propellant tank keeps the mass it was given for a one-cubic-metre fill (maintainer ruling
    // 2026-10-17: 10 % of the mass it held full; real stages run 4-10 %, Falcon 9's second stage ~4 t dry
    // on ~111 t of propellant) — 0.1 x 1021 (hydrazine), 0.1 x 70.8 (liquid hydrogen), 0.1 x 1141 (LOX).
    // The 2026-12-13 per-tank x10 capacity ruling kept these masses where they were, so a full tank is
    // now 100:1 wet:dry — the price that ruling named and took consciously.
    private static final double MONOPROPELLANT_TANK_MASS = 102.1;
    private static final double HYDROGEN_TANK_MASS = 7.08;
    private static final double OXIDIZER_TANK_MASS = 114.1;
    private static final double MOTOR_MASS = 10000;
    private static final double GUIDANCE_COMPUTER_MASS = 9000;
    private static final double PRESSURE_TANK_MASS = 25000;
    private static final double SATELLITE_HATCH_MASS = 25000;

    /** The name-keyed tables this shell resolves Minecraft objects through. */
    private final WeightTables tables;

    /** The fluids whose fallback density has been announced, so each is said once per engine. */
    private final Set<String> announcedFallbacks = Collections.synchronizedSet(new HashSet<>());

    /** An engine over the tables in {@code file}, seeding it with the defaults when it is absent. */
    public WeightEngine(String file) {
        this.tables = new WeightTables(file);
    }

    private WeightEngine(WeightTables tables) {
        this.tables = tables;
    }

    /** An engine over the tables in {@code json} (the file's format), backed by no file. */
    public static WeightEngine fromJson(String json) {
        return new WeightEngine(WeightTables.fromJson(json));
    }

    public float getWeight(ItemStack stack) {
        if (stack.isEmpty() || stack.getItem().getRegistryName() == null) {
            return 0;
        }
        String key = stack.getItem().getRegistryName().toString();
        return resolveUnitWeight(key, stack) * stack.getCount();
    }

    /** Mass of a single item (count == 1). */
    private float resolveUnitWeight(String key, ItemStack stack) {
        Double override = tables.individualOf(key);
        if (override != null) {
            return override.floatValue();
        }
        Double regex = tables.regexMatchOf(key);
        if (regex != null) {
            return regex.floatValue();
        }
        return componentOrMaterialWeight(key, stack);
    }

    private float componentOrMaterialWeight(String key, ItemStack stack) {
        if (stack.getItem() instanceof dev.stannismod.stellurgy.item.ItemNuclearFuelElement) {
            // Fresh or spent, one element is the same kilogram: fission moves it, it does not remove it.
            return (float) dev.stannismod.stellurgy.item.ItemNuclearFuelElement.MASS_KG;
        }
        if (stack.getItem() instanceof ItemBlock) {
            Block block = ((ItemBlock) stack.getItem()).getBlock();

            if (block instanceof dev.stannismod.stellurgy.block.BlockOxidizerFuelTank) {
                return (float) OXIDIZER_TANK_MASS;
            }
            if (block instanceof dev.stannismod.stellurgy.block.BlockBipropellantFuelTank
                    || block instanceof dev.stannismod.stellurgy.block.BlockNuclearFuelTank) {
                return (float) HYDROGEN_TANK_MASS;
            }
            if (block instanceof BlockFuelTank) {
                return (float) MONOPROPELLANT_TANK_MASS;
            }
            if (block instanceof BlockRocketMotor || block instanceof BlockBipropellantRocketMotor) {
                return (float) MOTOR_MASS;
            }
            if (block instanceof BlockPressurizedFluidTank) {
                return (float) PRESSURE_TANK_MASS;
            }
            if (key.equals("stellurgy:guidancecomputer")) {
                return (float) GUIDANCE_COMPUTER_MASS;
            }
            if (key.equals("stellurgy:loader")) {
                return (float) SATELLITE_HATCH_MASS;
            }

            Double materialMass = tables.materialOf(materialName(block.getDefaultState().getMaterial()));
            if (materialMass != null) {
                return materialMass.floatValue();
            }
        }
        if (!(stack.getItem() instanceof ItemBlock)) {
            dev.stannismod.stellurgy.subsystem.heat.ThermalMaterial stock =
                    dev.stannismod.stellurgy.subsystem.heat.ThermalMaterials.INSTANCE.of(stack);
            long volume = dev.stannismod.stellurgy.subsystem.heat.ThermalMaterials.volumeMillilitres(stack);
            if (stock != null && volume > 0L) {
                return (float) (stock.densityKgPerCubicMetre() * (volume / (double) stack.getCount()) / 1_000_000d);
            }
        }
        return (float) tables.fallbackMass();
    }

    /**
     * How hard the block at {@code pos} is to damage. Same resolution chain as weight, over the same
     * registry names, so a pack that has already tuned one has half the work done for the other.
     * Air and anything unrecognised resolve to the fallback rather than to zero: a block that costs
     * nothing to break would let one shot walk an entire hull.
     */
    public float getToughness(World world, BlockPos pos) {
        return world == null || pos == null ? (float) tables.toughnessFallback()
                : getToughness(world.getBlockState(pos).getBlock());
    }

    public float getToughness(Block block) {
        if (block == null || block.getRegistryName() == null) {
            return (float) tables.toughnessFallback();
        }
        String key = block.getRegistryName().toString();

        Double override = tables.toughnessIndividualOf(key);
        if (override != null) {
            return override.floatValue();
        }
        Double regex = tables.toughnessRegexOf(key);
        if (regex != null) {
            return regex.floatValue();
        }
        Double byMaterial = tables.toughnessMaterialOf(materialName(block.getDefaultState().getMaterial()));
        return byMaterial != null ? byMaterial.floatValue() : (float) tables.toughnessFallback();
    }

    /** Register an explicit per-registry-name toughness (highest precedence). */
    public void setIndividualToughness(String registryName, double toughness) {
        tables.setIndividualToughness(registryName, toughness);
    }

    /**
     * How much this block resists ONE KIND of arrival, in the same units as toughness.
     *
     * <h3>Two channels of one law, not two mechanics</h3>
     * <p>A slug is pushed through material; a beam boils it away. Both are "how much energy this stuff
     * costs per unit of volume removed", so the law is the same and only the constant differs by kind.
     * That is what makes a ceramic which shrugs off a beam and shatters under a slug two ROWS of one
     * table rather than two special cases.</p>
     *
     * <h3>A block nobody wrote a row for</h3>
     * <p>...keeps exactly today's single toughness for the mechanical kinds, so the plain hull the
     * whole game is built out of behaves precisely as it did. Its ablation figure is DERIVED from that
     * toughness by a single factor, because the alternative — defaulting the two columns equal — would
     * quietly declare that a joule of laser digs as much hull as a joule of shell, which is both wrong
     * and the opposite of the game being built.</p>
     */
    public float getResistance(Block block, ImpactKind kind) {
        float mechanical = getToughness(block);
        if (kind == null || !isThermalChannel(kind)) {
            return mechanical;
        }
        String key = block == null || block.getRegistryName() == null
                ? null : block.getRegistryName().toString();
        if (key != null) {
            Double override = tables.ablationIndividualOf(key);
            if (override != null) {
                return override.floatValue();
            }
            Double regex = tables.ablationRegexOf(key);
            if (regex != null) {
                return regex.floatValue();
            }
        }
        return (float) (mechanical * StellurgyConfiguration.getCurrentConfig().ablationResistanceFactor);
    }

    /** The same question at a position. */
    public float getResistance(World world, BlockPos pos, ImpactKind kind) {
        return world == null || pos == null
                ? (float) tables.toughnessFallback()
                : getResistance(world.getBlockState(pos).getBlock(), kind);
    }

    /**
     * Is this block METAL? Asked of the same material the toughness table already resolves by, so
     * "is this metal" is a question that is already answered for every block in the game, vanilla
     * ones included, and no new classification machinery is invented to ask it.
     */
    public boolean isMetal(World world, BlockPos pos) {
        if (world == null || pos == null) {
            return false;
        }
        return world.getBlockState(pos).getMaterial() == Material.IRON;
    }

    /** Which kinds arrive as heat to be conducted away rather than as something to be pushed through. */
    public static boolean isThermalChannel(ImpactKind kind) {
        return kind == ImpactKind.THERMAL || kind == ImpactKind.BEAM;
    }

    /** Register an explicit per-registry-name ablation resistance (highest precedence). */
    public void setIndividualAblation(String registryName, double resistance) {
        tables.setIndividualAblation(registryName, resistance);
    }

    public float getWeight(Collection<ItemStack> stacks) {
        return stacks.stream().map(this::getWeight).reduce(0.0F, Float::sum);
    }

    public float getWeight(World world, BlockPos pos) {
        return getWeight(world.getTileEntity(pos), world.getBlockState(pos).getBlock());
    }

    public float getWeight(FluidStack stack) {
        return getWeight(stack.getFluid(), stack.amount);
    }

    /** The mass of {@code amount} millibuckets of {@code fluid}, kilograms. */
    public float getWeight(Fluid fluid, float amount) {
        return (float) fluidMass(fluid, amount);
    }

    /** The one place a fluid is weighed: a millibucket is a litre of the condensed form. */
    private double fluidMass(Fluid fluid, float amount) {
        return densityOf(fluid) * CUBIC_METRES_PER_MB * amount;
    }

    /**
     * The density of {@code fluid}'s condensed form, kg/m³: its row, else Forge's density when it is
     * positive, else the table's fallback — and that last answer is announced, once per fluid,
     * because the mass it gives is not the fluid's. Forge's own javadoc calls its number "completely
     * arbitrary" and makes every gas negative, which is why it is only the second tier and only when
     * positive.
     */
    public double densityOf(Fluid fluid) {
        java.util.OptionalDouble row = tables.rowDensityOf(fluid.getName());
        if (row.isPresent()) {
            return row.getAsDouble();
        }
        if (fluid.getDensity() > 0) {
            return fluid.getDensity();
        }
        if (announcedFallbacks.add(fluid.getName())) {
            org.apache.logging.log4j.LogManager.getLogger(dev.stannismod.stellurgy.api.Constants.modId).warn("weights.json has no density for fluid '{}' and Forge"
                    + " gives it {} (not a density); it is weighed as {} kg/m3, which is NOT its mass. Add a"
                    + " row to the 'fluids' section.", fluid.getName(), fluid.getDensity(), tables.fluidFallbackDensity());
        }
        return tables.fluidFallbackDensity();
    }

    /** {@code fluid}'s molar mass, g/mol; empty when its row states none. */
    public java.util.OptionalDouble molarMassOf(Fluid fluid) {
        return tables.molarMassOf(fluid.getName());
    }

    /** The vacuum exhaust velocity {@code fluid} gives burning alone, m/s; empty when it is no monopropellant. */
    public java.util.OptionalDouble monopropellantExhaustVelocityOf(Fluid fluid) {
        return tables.monopropellantExhaustVelocityOf(fluid.getName());
    }

    /** What {@code fuel} and {@code oxidizer} burn as together; empty when the table has no such pair. */
    public java.util.Optional<WeightTables.PropellantPair> pairOf(Fluid fuel, Fluid oxidizer) {
        return tables.pairOf(fuel.getName(), oxidizer.getName());
    }

    /**
     * The mass of what {@code te} holds — its item and fluid capabilities — times the configured
     * {@code contentMassScale}. This is the CONTENT of a craft and the only thing that knob scales.
     */
    public float getTEWeight(TileEntity te) {
        return (float) (heldWeight(te) * StellurgyConfiguration.getCurrentConfig().contentMassScale);
    }

    /**
     * The densest fluid the fuel registry accepts as {@code type}, or {@code null} when it accepts none —
     * the fluid a tank whose fluid is not chosen yet is weighed full of (C10 STAT-29).
     */
    @javax.annotation.Nullable
    public Fluid heaviestFluidOf(dev.stannismod.stellurgy.api.fuel.FuelRegistry.FuelType type) {
        Fluid heaviest = null;
        float heaviestPerMb = -1;
        for (Fluid fluid : dev.stannismod.stellurgy.api.fuel.FuelRegistry.instance.getFluids(type)) {
            float perMb = getWeight(fluid, 1);
            if (perMb > heaviestPerMb) {
                heaviestPerMb = perMb;
                heaviest = fluid;
            }
        }
        return heaviest;
    }

    /** The mass of one millibucket of {@code fluid}, kilograms, in full double precision (INV-WGT-09). */
    public double massPerMillibucket(Fluid fluid) {
        return fluidMass(fluid, 1.0F);
    }

    /**
     * A tier-2 craft's CARGO in {@code te}: what it holds, less the fluids {@code isPropellant} accepts,
     * times {@code contentMassScale}. The propellant is {@link #reactionWeight}, never scaled (C10 STAT-41).
     */
    public double cargoWeight(TileEntity te, java.util.function.Predicate<Fluid> isPropellant) {
        return heldWeight(te, isPropellant.negate()) * StellurgyConfiguration.getCurrentConfig().contentMassScale;
    }

    /**
     * The REACTION mass in {@code te}: the fluids {@code isPropellant} accepts that its fluid capability
     * holds, at their real mass whatever {@code contentMassScale} is (C10 STAT-24, STAT-41). Items are never
     * reaction mass — a fluid inside an item is not in the pool.
     */
    public double reactionWeight(TileEntity te, java.util.function.Predicate<Fluid> isPropellant) {
        double weight = 0;
        if (te == null) {
            return weight;
        }
        IFluidHandler fluidHandler = te.getCapability(CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY, null);
        if (fluidHandler != null) {
            for (IFluidTankProperties info : fluidHandler.getTankProperties()) {
                if (info != null && info.getContents() != null && isPropellant.test(info.getContents().getFluid())) {
                    weight += fluidMass(info.getContents().getFluid(), info.getContents().amount);
                }
            }
        }
        return weight;
    }

    /** {@link #heldWeight} counting only the fluids {@code countFluid} accepts; every item counts. */
    private double heldWeight(TileEntity te, java.util.function.Predicate<Fluid> countFluid) {
        double weight = 0;
        if (te == null) {
            return weight;
        }
        IItemHandler capability = te.getCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, null);
        if (capability != null) {
            for (int i = 0; i < capability.getSlots(); i++) {
                weight += getWeight(capability.getStackInSlot(i));
            }
        }
        IFluidHandler fluidHandler = te.getCapability(CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY, null);
        if (fluidHandler != null) {
            for (IFluidTankProperties info : fluidHandler.getTankProperties()) {
                if (info != null && info.getContents() != null && countFluid.test(info.getContents().getFluid())) {
                    weight += fluidMass(info.getContents().getFluid(), info.getContents().amount);
                }
            }
        }
        return weight;
    }

    private float heldWeight(TileEntity te) {
        float weight = 0;

        if (te == null) {
            return weight;
        }

        IItemHandler capability = te.getCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, null);
        if (capability != null) {
            for (int i = 0; i < capability.getSlots(); i++) {
                if (te instanceof dev.stannismod.stellurgy.tile.hatch.TileSatelliteHatch && i == 0) {
                    ItemStack cargo = capability.getStackInSlot(i);
                    if (dev.stannismod.stellurgy.api.SatelliteRegistry.getSatelliteProperties(cargo) != null
                            || cargo.getItem() instanceof dev.stannismod.stellurgy.item.ItemPackedStructure) {
                        weight += ((dev.stannismod.stellurgy.tile.hatch.TileSatelliteHatch) te).getWeight();
                        continue;
                    }
                }
                weight += getWeight(capability.getStackInSlot(i));
            }
        }

        IFluidHandler fluidHandler = te.getCapability(CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY, null);
        if (fluidHandler != null) {
            for (IFluidTankProperties info : fluidHandler.getTankProperties()) {
                if (info != null && info.getContents() != null) {
                    weight += (float) fluidMass(info.getContents().getFluid(), info.getContents().amount);
                }
            }
        }

        return weight;
    }

    public float getWeight(TileEntity te, Block blk) {
        if (blk == null) {
            // if block is null, TE should be not null
            blk = te.getBlockType();
        }
        float weight = getWeight(new ItemStack(blk));

        return weight + getTEWeight(te);
    }

    public float getWeight(World world, Collection<BlockPos> poses) {
        return poses.stream().map(pos -> getWeight(world, pos)).reduce(0.0F, Float::sum);
    }

    /** Test accessor: raw individual-override value, or null if none. */
    public Double rawIndividual(String registryName) {
        return tables.rawIndividual(registryName);
    }

    /** Test accessor: number of material entries currently loaded. */
    public int materialCount() {
        return tables.materialCount();
    }

    /**
     * The table's own fallback mass, kilograms — what a block resolves to when nothing more specific
     * matches. Exposed for the one caller that must answer for a block with no item form and so cannot
     * go through the registry-name chain at all; it takes this rather than some other table's default,
     * because a second default is a second mass model.
     */
    public double fallbackMass() {
        return tables.fallbackMass();
    }

    /** Write the tables back to this engine's file; an engine backed by none has nowhere to write. */
    public void save() {
        tables.save();
    }

    /** Effectively final, process lifetime: built once at class initialisation. */
    private static final Map<Material, String> MATERIAL_NAMES = buildMaterialNames();

    private static Map<Material, String> buildMaterialNames() {
        Map<Material, String> m = new HashMap<>();
        m.put(Material.AIR, "AIR");
        m.put(Material.GRASS, "GRASS");
        m.put(Material.GROUND, "GROUND");
        m.put(Material.WOOD, "WOOD");
        m.put(Material.ROCK, "ROCK");
        m.put(Material.IRON, "IRON");
        m.put(Material.ANVIL, "ANVIL");
        m.put(Material.WATER, "WATER");
        m.put(Material.LAVA, "LAVA");
        m.put(Material.LEAVES, "LEAVES");
        m.put(Material.PLANTS, "PLANTS");
        m.put(Material.VINE, "VINE");
        m.put(Material.SPONGE, "SPONGE");
        m.put(Material.CLOTH, "CLOTH");
        m.put(Material.FIRE, "FIRE");
        m.put(Material.SAND, "SAND");
        m.put(Material.CIRCUITS, "CIRCUITS");
        m.put(Material.CARPET, "CARPET");
        m.put(Material.GLASS, "GLASS");
        m.put(Material.REDSTONE_LIGHT, "REDSTONE_LIGHT");
        m.put(Material.TNT, "TNT");
        m.put(Material.CORAL, "CORAL");
        m.put(Material.ICE, "ICE");
        m.put(Material.PACKED_ICE, "PACKED_ICE");
        m.put(Material.SNOW, "SNOW");
        m.put(Material.CRAFTED_SNOW, "CRAFTED_SNOW");
        m.put(Material.CACTUS, "CACTUS");
        m.put(Material.CLAY, "CLAY");
        m.put(Material.GOURD, "GOURD");
        m.put(Material.DRAGON_EGG, "DRAGON_EGG");
        m.put(Material.PORTAL, "PORTAL");
        m.put(Material.CAKE, "CAKE");
        m.put(Material.WEB, "WEB");
        m.put(Material.PISTON, "PISTON");
        m.put(Material.BARRIER, "BARRIER");
        m.put(Material.STRUCTURE_VOID, "STRUCTURE_VOID");
        return m;
    }

    private static String materialName(Material material) {
        return MATERIAL_NAMES.getOrDefault(material, "UNKNOWN");
    }
}
