package dev.stannismod.stellurgy.util;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;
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

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.Reader;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Resolves the MASS, in kilograms, of any block, item or fluid. One block is one cubic metre,
 * so a table entry is also that material's density in kg/m³. A millibucket of a fluid is a litre of
 * its CONDENSED form, so a fluid row is that form's density in kg/m³ too, and the same row carries the
 * propellant data the engines read (molar mass, a monopropellant's exhaust velocity); the propellant
 * pairs live beside it. Nothing here is a weight: gravity is applied where the force is needed, never
 * baked into the table.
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

    /**
     * Schema version of weights.json. 2 moved the tables from a dimensionless rating to kilograms; 3
     * moved {@code fluids} from kilograms per millibucket to rows in kg/m³ with the propellant data.
     * A file without a matching version is set aside and reseeded, because its numbers mean something
     * else here. Tables handed to {@link #fromJson} carry it too, or they are refused the same way.
     */
    public static final int FORMAT_VERSION = 3;

    /** A millibucket is a litre, a thousandth of a cubic metre. */
    private static final double CUBIC_METRES_PER_MB = 1.0 / 1000.0;

    /**
     * What a fluid weighs when neither the table nor Forge gives it a density: liquid water, 998 kg/m³
     * at 20 °C. Every use of it is announced (see {@link #densityOf}).
     */
    private static final double DEFAULT_FLUID_FALLBACK_DENSITY = 998.0;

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

    /** The tables' file, or {@code null} for an engine that is backed by none. */
    private final String file;

    // Persisted, player-editable tables.
    private Map<String, Double> individual = new HashMap<>();
    private Map<String, Double> byRegex = new LinkedHashMap<>();
    private Map<String, FluidRow> fluids = new HashMap<>();
    private List<PairRow> propellantPairs = new ArrayList<>();
    private Map<String, Double> materials = new HashMap<>();
    private double fallback = 500;
    private double fluidFallbackDensity = DEFAULT_FLUID_FALLBACK_DENSITY;

    /** The fluids whose fallback density has been announced, so each is said once per engine. */
    private final Set<String> announcedFallbacks = Collections.synchronizedSet(new HashSet<>());

    /**
     * One fluid's row as the file writes it. Every field may be absent: a fluid that is no propellant
     * has only a density, and a row with no density leaves the density to the next tier of
     * {@link #densityOf}.
     */
    private static final class FluidRow {
        /** kg/m³ of the condensed form. */
        Double density;
        /** g/mol. */
        Double molarMass;
        /** m/s in vacuum, for a fluid that burns alone. */
        Double monopropellantExhaustVelocity;

        FluidRow() {
        }

        FluidRow(Double density, Double molarMass, Double monopropellantExhaustVelocity) {
            this.density = density;
            this.molarMass = molarMass;
            this.monopropellantExhaustVelocity = monopropellantExhaustVelocity;
        }
    }

    /** One propellant pair as the file writes it. */
    private static final class PairRow {
        String fuel;
        String oxidizer;
        /** m/s in vacuum. */
        Double exhaustVelocity;
        /** Oxidizer over fuel, by mass. */
        Double mixtureRatio;

        PairRow() {
        }

        PairRow(String fuel, String oxidizer, double exhaustVelocity, double mixtureRatio) {
            this.fuel = fuel;
            this.oxidizer = oxidizer;
            this.exhaustVelocity = exhaustVelocity;
            this.mixtureRatio = mixtureRatio;
        }
    }

    /** What the table says a fuel and an oxidizer burn as together. */
    public static final class PropellantPair {
        /** The pair's vacuum exhaust velocity ceiling, m/s. */
        public final double exhaustVelocity;
        /** Oxidizer over fuel, by mass. */
        public final double mixtureRatio;

        PropellantPair(double exhaustVelocity, double mixtureRatio) {
            this.exhaustVelocity = exhaustVelocity;
            this.mixtureRatio = mixtureRatio;
        }
    }

    // Toughness — a second column over the same keys, resolved by the same chain (individual ->
    // byRegex -> material -> fallback) and living in the same file. It answers "how much does it cost
    // to damage this block", where weight answers "how much does it mass"; the two are correlated but
    // are not the same question, which is why anvils are not simply heavy glass.
    //
    // CALIBRATION, and a bet worth stating out loud: these numbers are spent against a budget
    // denominated in the SAME unit as shield impact energy. The muzzle-side damage->energy factor
    // therefore scales BOTH what a shot costs a shield and what it costs a hull — anyone retuning it
    // is retuning hull lethality at the same time, in the same direction.
    private Map<String, Double> toughnessIndividual = new HashMap<>();
    private Map<String, Double> toughnessByRegex = new LinkedHashMap<>();
    private Map<String, Double> toughnessMaterials = new HashMap<>();
    private double toughnessFallback = 2.0;
    /**
     * The ablation column: how much energy this block costs per unit of volume BOILED AWAY, as opposed
     * to pushed through. Same units and the same resolution chain as toughness, and deliberately
     * sparse — a block with no row here has its ablation derived from its toughness, so the table only
     * ever has to name the materials whose two channels genuinely disagree.
     */
    private Map<String, Double> ablationIndividual = new HashMap<>();
    private Map<String, Double> ablationByRegex = new LinkedHashMap<>();

    /** Each regex column's patterns, compiled in the same order by {@link #compileRegex()} when the
     *  tables are replaced; not persisted. */
    private final Map<Pattern, Double> compiledRegex = new LinkedHashMap<>();
    private final Map<Pattern, Double> compiledToughnessRegex = new LinkedHashMap<>();
    private final Map<Pattern, Double> compiledAblationRegex = new LinkedHashMap<>();

    /** An engine over the tables in {@code file}, seeding it with the defaults when it is absent. */
    public WeightEngine(String file) {
        this.file = file;
        load();
    }

    /** An engine over the tables in {@code json} (the file's format), backed by no file. */
    public static WeightEngine fromJson(String json) {
        WeightEngine engine = new WeightEngine(null);
        engine.read(new java.io.StringReader(json));
        return engine;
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
        Double override = individual.get(key);
        if (override != null) {
            return override.floatValue();
        }
        Double regex = matchRegex(key);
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

            Double materialMass = materials.get(materialName(block.getDefaultState().getMaterial()));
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
        return (float) fallback;
    }

    private Double matchRegex(String key) {
        return firstMatch(compiledRegex, key);
    }

    /** First matching rule of a compiled regex column, in the order the pack wrote it, or null. */
    private static Double firstMatch(Map<Pattern, Double> compiled, String key) {
        for (Map.Entry<Pattern, Double> e : compiled.entrySet()) {
            if (e.getKey().matcher(key).matches()) {
                return e.getValue();
            }
        }
        return null;
    }

    /**
     * How hard the block at {@code pos} is to damage. Same resolution chain as weight, over the same
     * registry names, so a pack that has already tuned one has half the work done for the other.
     * Air and anything unrecognised resolve to the fallback rather than to zero: a block that costs
     * nothing to break would let one shot walk an entire hull.
     */
    public float getToughness(World world, BlockPos pos) {
        return world == null || pos == null ? (float) toughnessFallback
                : getToughness(world.getBlockState(pos).getBlock());
    }

    public float getToughness(Block block) {
        if (block == null || block.getRegistryName() == null) {
            return (float) toughnessFallback;
        }
        String key = block.getRegistryName().toString();

        Double override = toughnessIndividual.get(key);
        if (override != null) {
            return override.floatValue();
        }
        Double regex = firstMatch(compiledToughnessRegex, key);
        if (regex != null) {
            return regex.floatValue();
        }
        Double byMaterial = toughnessMaterials.get(materialName(block.getDefaultState().getMaterial()));
        return byMaterial != null ? byMaterial.floatValue() : (float) toughnessFallback;
    }

    /** Register an explicit per-registry-name toughness (highest precedence). */
    public void setIndividualToughness(String registryName, double toughness) {
        toughnessIndividual.put(registryName, toughness);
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
            Double override = ablationIndividual.get(key);
            if (override != null) {
                return override.floatValue();
            }
            Double regex = firstMatch(compiledAblationRegex, key);
            if (regex != null) {
                return regex.floatValue();
            }
        }
        return (float) (mechanical * StellurgyConfiguration.getCurrentConfig().ablationResistanceFactor);
    }

    /** The same question at a position. */
    public float getResistance(World world, BlockPos pos, ImpactKind kind) {
        return world == null || pos == null
                ? (float) toughnessFallback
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
        ablationIndividual.put(registryName, resistance);
    }

    /** Compile every regex column in order; a pattern that does not compile matches nothing. */
    private void compileRegex() {
        compileInto(byRegex, compiledRegex);
        compileInto(toughnessByRegex, compiledToughnessRegex);
        compileInto(ablationByRegex, compiledAblationRegex);
    }

    private static void compileInto(Map<String, Double> table, Map<Pattern, Double> compiled) {
        compiled.clear();
        for (Map.Entry<String, Double> e : table.entrySet()) {
            try {
                compiled.put(Pattern.compile(e.getKey()), e.getValue());
            } catch (PatternSyntaxException ex) {
                // skipped, as a pattern that does not compile always was
            }
        }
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
     * positive, else {@code fluidFallbackDensity} — and that last answer is announced, once per fluid,
     * because the mass it gives is not the fluid's. Forge's own javadoc calls its number "completely
     * arbitrary" and makes every gas negative, which is why it is only the second tier and only when
     * positive.
     */
    public double densityOf(Fluid fluid) {
        FluidRow row = fluids.get(fluid.getName());
        if (row != null && row.density != null && row.density > 0) {
            return row.density;
        }
        if (fluid.getDensity() > 0) {
            return fluid.getDensity();
        }
        if (announcedFallbacks.add(fluid.getName())) {
            org.apache.logging.log4j.LogManager.getLogger(dev.stannismod.stellurgy.api.Constants.modId).warn("weights.json has no density for fluid '{}' and Forge"
                    + " gives it {} (not a density); it is weighed as {} kg/m3, which is NOT its mass. Add a"
                    + " row to the 'fluids' section.", fluid.getName(), fluid.getDensity(), fluidFallbackDensity);
        }
        return fluidFallbackDensity;
    }

    /** {@code fluid}'s molar mass, g/mol; empty when its row states none. */
    public java.util.OptionalDouble molarMassOf(Fluid fluid) {
        FluidRow row = fluids.get(fluid.getName());
        return row != null && row.molarMass != null && row.molarMass > 0
                ? java.util.OptionalDouble.of(row.molarMass) : java.util.OptionalDouble.empty();
    }

    /** The vacuum exhaust velocity {@code fluid} gives burning alone, m/s; empty when it is no monopropellant. */
    public java.util.OptionalDouble monopropellantExhaustVelocityOf(Fluid fluid) {
        FluidRow row = fluids.get(fluid.getName());
        return row != null && row.monopropellantExhaustVelocity != null && row.monopropellantExhaustVelocity > 0
                ? java.util.OptionalDouble.of(row.monopropellantExhaustVelocity) : java.util.OptionalDouble.empty();
    }

    /** What {@code fuel} and {@code oxidizer} burn as together; empty when the table has no such pair. */
    public java.util.Optional<PropellantPair> pairOf(Fluid fuel, Fluid oxidizer) {
        for (PairRow row : propellantPairs) {
            if (row != null && fuel.getName().equals(row.fuel) && oxidizer.getName().equals(row.oxidizer)
                    && row.exhaustVelocity != null && row.exhaustVelocity > 0
                    && row.mixtureRatio != null && row.mixtureRatio > 0) {
                return java.util.Optional.of(new PropellantPair(row.exhaustVelocity, row.mixtureRatio));
            }
        }
        return java.util.Optional.empty();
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

    private void load() {
        if (file == null) {
            seedDefaults();
            return;
        }
        File f = new File(file);
        if (!f.exists()) {
            seedDefaults();
            save();
            return;
        }
        boolean compatibleSchema;
        try (Reader r = new FileReader(file)) {
            compatibleSchema = read(r);
        } catch (Exception e) {
            e.printStackTrace();
            seedDefaults();
            System.out.println("The weight config was wrong, could not be read, was broken, not there or something else! Defaults will be used");
            return;
        }
        // Retired only here, once the reader has closed: Windows refuses to rename an open file.
        if (!compatibleSchema) {
            retireIncompatibleFile();
        }
    }

    /**
     * Replace the tables with those read from {@code r}. Tables written against another schema
     * version, or that cannot be read at all, are replaced with the defaults instead.
     *
     * @return {@code false} when the source carries another schema version — the caller that owns
     *         a file then sets it aside; {@code true} otherwise, including a source that could not
     *         be read
     */
    private boolean read(Reader r) {
        try {
            Gson gson = new GsonBuilder().disableHtmlEscaping().create();
            JsonObject root = gson.fromJson(r, JsonObject.class);
            if (root == null || !root.has("formatVersion")
                    || root.get("formatVersion").getAsInt() != FORMAT_VERSION) {
                seedDefaults();
                return false;
            }
            Type mapType = new TypeToken<HashMap<String, Double>>() {}.getType();
            Type linkedType = new TypeToken<LinkedHashMap<String, Double>>() {}.getType();

            individual = readMap(gson, root, "individual", mapType);
            byRegex = readMap(gson, root, "byRegex", linkedType);
            Type fluidType = new TypeToken<HashMap<String, FluidRow>>() {}.getType();
            fluids = root.has("fluids") && root.get("fluids").isJsonObject()
                    ? gson.fromJson(root.getAsJsonObject("fluids"), fluidType) : null;
            if (fluids == null || fluids.isEmpty()) {
                fluids = defaultFluids();
            }
            Type pairType = new TypeToken<ArrayList<PairRow>>() {}.getType();
            propellantPairs = root.has("propellantPairs") && root.get("propellantPairs").isJsonArray()
                    ? gson.fromJson(root.getAsJsonArray("propellantPairs"), pairType) : null;
            if (propellantPairs == null || propellantPairs.isEmpty()) {
                propellantPairs = defaultPairs();
            }
            materials = readMap(gson, root, "materials", mapType);
            if (materials.isEmpty()) {
                materials = defaultMaterials();
            }
            if (root.has("fallback")) {
                fallback = root.get("fallback").getAsDouble();
            }
            fluidFallbackDensity = root.has("fluidFallbackDensity")
                    ? root.get("fluidFallbackDensity").getAsDouble() : DEFAULT_FLUID_FALLBACK_DENSITY;

            toughnessIndividual = readMap(gson, root, "toughnessIndividual", mapType);
            ablationIndividual = readMap(gson, root, "ablationIndividual", mapType);
            // linkedType, like every other regex column: matchRegex is first-match-wins, so the
            // order the pack wrote its patterns in IS the precedence between overlapping patterns.
            ablationByRegex = readMap(gson, root, "ablationByRegex", linkedType);
            toughnessByRegex = readMap(gson, root, "toughnessByRegex", linkedType);
            if (toughnessByRegex.isEmpty()) {
                toughnessByRegex = defaultToughnessByRegex();
            }
            toughnessMaterials = readMap(gson, root, "toughnessMaterials", mapType);
            if (toughnessMaterials.isEmpty()) {
                toughnessMaterials = defaultToughnessMaterials();
            }
            if (root.has("toughnessFallback")) {
                toughnessFallback = root.get("toughnessFallback").getAsDouble();
            }
        } catch (Exception e) {
            e.printStackTrace();
            seedDefaults();
            System.out.println("The weight config was wrong, could not be read, was broken, not there or something else! Defaults will be used");
        }
        compileRegex();
        return true;
    }

    private static <T extends Map<String, Double>> T readMap(Gson gson, JsonObject root, String name, Type type) {
        if (root.has(name) && root.get(name).isJsonObject()) {
            T parsed = gson.fromJson(root.getAsJsonObject(name), type);
            if (parsed != null) {
                return parsed;
            }
        }
        return gson.fromJson("{}", type);
    }

    private void seedDefaults() {
        individual = new HashMap<>();
        byRegex = new LinkedHashMap<>();
        fluids = defaultFluids();
        propellantPairs = defaultPairs();
        materials = defaultMaterials();
        fallback = 500;
        fluidFallbackDensity = DEFAULT_FLUID_FALLBACK_DENSITY;
        toughnessIndividual = new HashMap<>();
        toughnessByRegex = defaultToughnessByRegex();
        toughnessMaterials = defaultToughnessMaterials();
        toughnessFallback = 2.0;
        // The ablation columns default to EMPTY rather than to a table: a block with no row here
        // has its figure derived from its toughness. Empty is still a value that has to be
        // written, though — leaving these alone would let a previous load's rows survive both a
        // reset and the fallback taken when a config file cannot be read.
        ablationIndividual = new HashMap<>();
        ablationByRegex = new LinkedHashMap<>();
        compileRegex();
    }

    /**
     * Move a weights.json written against another schema aside and write fresh defaults. The old
     * file is kept next to it so a player's hand-tuned numbers can be carried over by hand — its
     * values cannot be converted automatically, because an entry may be either a material default
     * or a deliberate absolute.
     */
    private void retireIncompatibleFile() {
        File current = new File(file);
        File retired = new File(file + ".v" + (FORMAT_VERSION - 1) + ".bak");
        if (retired.exists() && !retired.delete()) {
            System.out.println("Could not replace " + retired + "; leaving weights.json in place and using defaults in memory");
            seedDefaults();
            return;
        }
        if (!current.renameTo(retired)) {
            System.out.println("Could not set aside " + current + "; using default weights in memory");
            seedDefaults();
            return;
        }
        System.out.println("weights.json was written for another schema (its numbers mean something else now); kept as "
                + retired.getName() + " and reseeded with defaults");
        seedDefaults();
        save();
    }

    /** Test accessor: raw individual-override value, or null if none. */
    public Double rawIndividual(String registryName) {
        return individual.get(registryName);
    }

    /** Test accessor: number of material entries currently loaded. */
    public int materialCount() {
        return materials.size();
    }

    /**
     * The table's own fallback mass, kilograms — what a block resolves to when nothing more specific
     * matches. Exposed for the one caller that must answer for a block with no item form and so cannot
     * go through the registry-name chain at all; it takes this rather than some other table's default,
     * because a second default is a second mass model.
     */
    public double fallbackMass() {
        return fallback;
    }

    /** Write the tables back to this engine's file; an engine backed by none has nowhere to write. */
    public void save() {
        if (file == null) {
            return;
        }
        File parent = new File(file).getParentFile();
        if (parent != null) {
            parent.mkdirs();
        }
        try (FileWriter w = new FileWriter(file)) {
            Gson gson = new GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create();
            JsonObject json = new JsonObject();
            json.addProperty("formatVersion", FORMAT_VERSION);
            json.add("individual", gson.toJsonTree(individual));
            json.add("byRegex", gson.toJsonTree(byRegex));
            json.add("fluids", gson.toJsonTree(fluids));
            json.add("propellantPairs", gson.toJsonTree(propellantPairs));
            json.add("materials", gson.toJsonTree(materials));
            json.addProperty("fallback", fallback);
            json.addProperty("fluidFallbackDensity", fluidFallbackDensity);
            json.add("toughnessIndividual", gson.toJsonTree(toughnessIndividual));
            json.add("toughnessByRegex", gson.toJsonTree(toughnessByRegex));
            // Every key load() reads is written back. Omitting one does not mean "keep the file's
            // value": save() rewrites the whole file, so a column that is loaded and not saved is a
            // column the pack loses the first time anything calls save().
            json.add("ablationIndividual", gson.toJsonTree(ablationIndividual));
            json.add("ablationByRegex", gson.toJsonTree(ablationByRegex));
            json.add("toughnessMaterials", gson.toJsonTree(toughnessMaterials));
            json.addProperty("toughnessFallback", toughnessFallback);
            w.write(gson.toJson(json));
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    // ---- Fluid and propellant tables ------------------------------------------

    /**
     * A row for every fluid the mod registers, and for the two vanilla ones a tank can hold. Each
     * density is the CONDENSED form's, because a millibucket is a litre of it: a tank of oxygen is a
     * tank of liquid oxygen. Keys are Forge fluid names, which Forge lowercases.
     */
    private static Map<String, FluidRow> defaultFluids() {
        Map<String, FluidRow> m = new LinkedHashMap<>();
        // N2H4 at 20 °C; catalytic monopropellant thrusters reach I_sp ≈ 225 s in vacuum (Aerojet MR-80B
        // class), 225 × 9.80665 = 2 206 m/s.
        m.put("hydrazine", new FluidRow(1021.0, 32.045, 2206.0));
        // Liquid H2 at its 20.3 K boiling point.
        m.put("hydrogen", new FluidRow(70.8, 2.016, null));
        // Liquid O2 at its 90.2 K boiling point.
        m.put("oxygen", new FluidRow(1141.0, 31.998, null));
        // Liquid N2 at its 77.4 K boiling point.
        m.put("nitrogen", new FluidRow(808.0, 28.014, null));
        // Liquid CO2 at its triple point, 216.6 K and 5.18 bar.
        m.put("carbon_dioxide", new FluidRow(1178.0, 44.009, null));
        // Liquid water at 20 °C.
        m.put("water", new FluidRow(998.0, 18.015, null));
        // Molten basalt, 2 600-2 800 kg/m³; the enriched lava is taken to be the same melt.
        m.put("lava", new FluidRow(2700.0, null, null));
        m.put("enrichedlava", new FluidRow(2700.0, null, null));
        return m;
    }

    /** Measured fuel-oxidizer pairs: a pair burns only if it has a row here. */
    private static List<PairRow> defaultPairs() {
        List<PairRow> pairs = new ArrayList<>();
        // RS-25: I_sp 452.3 s in vacuum (4 436 m/s) at a mixture ratio of 6.03 O/F by mass.
        pairs.add(new PairRow("hydrogen", "oxygen", 4436.0, 6.03));
        return pairs;
    }

    // ---- Material table -----------------------------------------------------

    /**
     * Mass of one block of each material, in kilograms — a block is a cubic metre, so these are
     * also densities. An ordinary block lands at 500 kg/m³ (the density of wood), stone at 2000
     * and iron at 5000: a hollow structural block rather than a solid billet.
     */
    private static Map<String, Double> defaultMaterials() {
        Map<String, Double> m = new LinkedHashMap<>();
        m.put("AIR", 0.0);
        m.put("CLOTH", 250.0);
        m.put("CARPET", 250.0);
        m.put("WEB", 100.0);
        m.put("PLANTS", 100.0);
        m.put("VINE", 100.0);
        m.put("LEAVES", 100.0);
        m.put("CACTUS", 250.0);
        m.put("GOURD", 500.0);
        m.put("SNOW", 250.0);
        m.put("CRAFTED_SNOW", 500.0);
        m.put("SAND", 1000.0);
        m.put("GROUND", 1000.0);
        m.put("GRASS", 1000.0);
        m.put("CLAY", 1250.0);
        m.put("WOOD", 750.0);
        m.put("GLASS", 500.0);
        m.put("ICE", 750.0);
        m.put("PACKED_ICE", 1000.0);
        m.put("CORAL", 1000.0);
        m.put("CAKE", 250.0);
        m.put("CIRCUITS", 1500.0);
        m.put("REDSTONE_LIGHT", 1500.0);
        m.put("TNT", 1500.0);
        m.put("ROCK", 2000.0);
        m.put("IRON", 5000.0);
        m.put("ANVIL", 7500.0);
        return m;
    }

    /**
     * Toughness by material — how much a block of this stuff resists being damaged. Ordered so the
     * ratios read at a glance: glass is not armour, rock is a wall, iron is a hull, an anvil is a
     * deliberate outlier. Every one of these is tunable and none is pinned by a test; what IS meant to
     * survive retuning is the ordering, because that is what a player perceives when a shot goes
     * through a window and stops in the plating.
     */
    /**
     * Rows this mod ships for its own blocks, where the material alone gets them badly wrong.
     *
     * <p>Written as regexes rather than one row per block so that a family is priced as a family: the
     * three mirror films differ in how much light they return, not in how hard the glass is, and a
     * fourth tier should not need a fifth row.</p>
     *
     * <p><b>Mirror plating is glass and foil declared as {@code Material.IRON}</b> — iron because that
     * is what it is mined and sounded like, which then priced a mirror film as hull plate. It answers
     * a beam by its own law, so this row governs what it costs to smash: a solid round, an explosion,
     * anything with no optics in it. Reactive plating deliberately has NO row: its casing IS metal,
     * and what makes it interesting is the charge rather than what the charge is wrapped in.</p>
     *
     * <p>Seeded when the config carries no regex rows at all, exactly as the material table is — so a
     * pack cannot express "no regex rows whatsoever". That is a real limitation and it is inherited
     * rather than chosen; a pack that disagrees with a row overrides it by value, or by an individual
     * row, which outranks every regex.</p>
     */
    private static Map<String, Double> defaultToughnessByRegex() {
        Map<String, Double> m = new LinkedHashMap<>();
        // LOWERCASE, and it is not a style choice: a registry name arrives here already lowercased,
        // so a pattern written the way the block was declared ("mirrorPlating...") matches nothing and
        // the row silently does not exist. The block keeps its declared price and nobody is told.
        m.put("stellurgy:mirrorplating.*", 1.0);
        return m;
    }

    private static Map<String, Double> defaultToughnessMaterials() {
        Map<String, Double> m = new LinkedHashMap<>();
        m.put("AIR", 0.0);
        m.put("CLOTH", 0.2);
        m.put("CARPET", 0.2);
        m.put("WEB", 0.1);
        m.put("PLANTS", 0.1);
        m.put("VINE", 0.1);
        m.put("LEAVES", 0.1);
        m.put("CACTUS", 0.2);
        m.put("GOURD", 0.3);
        m.put("SNOW", 0.2);
        m.put("CRAFTED_SNOW", 0.4);
        m.put("SAND", 0.8);
        m.put("GROUND", 0.8);
        m.put("GRASS", 0.8);
        m.put("CLAY", 1.0);
        m.put("WOOD", 1.2);
        m.put("GLASS", 0.5);
        m.put("ICE", 0.6);
        m.put("PACKED_ICE", 0.9);
        m.put("CORAL", 0.6);
        m.put("CAKE", 0.1);
        m.put("CIRCUITS", 1.0);
        m.put("REDSTONE_LIGHT", 1.0);
        m.put("TNT", 0.5);
        m.put("ROCK", 3.0);
        m.put("IRON", 6.0);
        m.put("ANVIL", 9.0);
        return m;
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
