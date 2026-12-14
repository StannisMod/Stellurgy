package dev.stannismod.stellurgy.util;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.Reader;
import java.io.StringReader;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * The mass and propellant tables as weights.json writes them, keyed by NAME: a fluid's or a
 * block's registry name, a material's name. This is the Minecraft-independent half of the mass
 * model — the rows, their JSON round-trip and the questions that can be asked of a name — while
 * the Minecraft-facing half (WeightEngine, in the main source root) knows a Fluid, an ItemStack,
 * a Block or a tile entity, works out what it is named and asks here. One block is one cubic
 * metre, so a table entry is also that material's density in kg/m³. A millibucket of a fluid is a
 * litre of its CONDENSED form, so a fluid row is that form's density in kg/m³ too, and the same
 * row carries the propellant data the engines read (molar mass, a monopropellant's exhaust
 * velocity); the propellant pairs live beside it. Nothing here is a weight: gravity is applied
 * where the force is needed, never baked into the table.
 *
 * <p>The weight, toughness and ablation columns are stored here because the FILE is one: the
 * codec reads and writes every column or none, so a second reader of the same file would be a
 * second copy of its schema. The resolution CHAINS stay in WeightEngine — they interleave
 * Minecraft tiers (component blocks, block Materials, held capabilities) between these rows.</p>
 */
public final class WeightTables {

    /**
     * Schema version of weights.json. 2 moved the tables from a dimensionless rating to kilograms; 3
     * moved {@code fluids} from kilograms per millibucket to rows in kg/m³ with the propellant data.
     * A file without a matching version is set aside and reseeded, because its numbers mean something
     * else here. Tables handed to {@link #fromJson} carry it too, or they are refused the same way.
     */
    public static final int FORMAT_VERSION = 3;

    /** What a fluid weighs when neither the table nor Forge gives it a density: liquid water, 998 kg/m³
     * at 20 °C. Every use of it is announced, by the Minecraft-facing half that knows the fluid. */
    private static final double DEFAULT_FLUID_FALLBACK_DENSITY = 998.0;

    /** The tables' file, or {@code null} for tables backed by none. */
    private final String file;

    // Persisted, player-editable tables.
    private Map<String, Double> individual = new HashMap<>();
    private Map<String, Double> byRegex = new LinkedHashMap<>();
    private Map<String, FluidRow> fluids = new HashMap<>();
    private List<PairRow> propellantPairs = new ArrayList<>();
    private Map<String, Double> materials = new HashMap<>();
    private double fallback = 500;
    private double fluidFallbackDensity = DEFAULT_FLUID_FALLBACK_DENSITY;

    // Toughness — a second column over the same keys, resolved by the same chain (individual ->
    // byRegex -> material -> fallback) and living in the same file. It answers "how much does it cost
    // to damage this block", where weight answers "how much does it mass"; the two are correlated but
    // are not the same question, which is why anvils are not simply heavy glass.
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

    /**
     * One fluid's row as the file writes it. Every field may be absent: a fluid that is no propellant
     * has only a density, and a row with no density leaves the density to the Minecraft-facing half's
     * next tier.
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

    /** Tables over the rows in {@code file}, seeding them with the defaults when it is absent. */
    WeightTables(String file) {
        this.file = file;
        load();
    }

    /** Tables over the rows in {@code json} (the file's format), backed by no file. */
    public static WeightTables fromJson(String json) {
        WeightTables tables = new WeightTables(null);
        tables.read(new StringReader(json));
        return tables;
    }

    // ---- The name-keyed questions ------------------------------------------------

    /** The density {@code fluidName}'s own row states, kg/m³; empty when the row is absent, states none, or states a non-positive one. */
    public java.util.OptionalDouble rowDensityOf(String fluidName) {
        FluidRow row = fluids.get(fluidName);
        return row != null && row.density != null && row.density > 0
                ? java.util.OptionalDouble.of(row.density) : java.util.OptionalDouble.empty();
    }

    /** {@code fluidName}'s molar mass, g/mol; empty when its row states none. */
    public java.util.OptionalDouble molarMassOf(String fluidName) {
        FluidRow row = fluids.get(fluidName);
        return row != null && row.molarMass != null && row.molarMass > 0
                ? java.util.OptionalDouble.of(row.molarMass) : java.util.OptionalDouble.empty();
    }

    /** The vacuum exhaust velocity {@code fluidName} gives burning alone, m/s; empty when it is no monopropellant. */
    public java.util.OptionalDouble monopropellantExhaustVelocityOf(String fluidName) {
        FluidRow row = fluids.get(fluidName);
        return row != null && row.monopropellantExhaustVelocity != null && row.monopropellantExhaustVelocity > 0
                ? java.util.OptionalDouble.of(row.monopropellantExhaustVelocity) : java.util.OptionalDouble.empty();
    }

    /** What {@code fuelName} and {@code oxidizerName} burn as together; empty when the table has no such pair. */
    public java.util.Optional<PropellantPair> pairOf(String fuelName, String oxidizerName) {
        for (PairRow row : propellantPairs) {
            if (row != null && fuelName.equals(row.fuel) && oxidizerName.equals(row.oxidizer)
                    && row.exhaustVelocity != null && row.exhaustVelocity > 0
                    && row.mixtureRatio != null && row.mixtureRatio > 0) {
                return java.util.Optional.of(new PropellantPair(row.exhaustVelocity, row.mixtureRatio));
            }
        }
        return java.util.Optional.empty();
    }

    /** The density a fluid with no row and no Forge density is weighed at, kg/m³ (INV-WGT-09's last tier). */
    public double fluidFallbackDensity() {
        return fluidFallbackDensity;
    }

    // ---- The columns the Minecraft-facing chains read ----------------------------

    /** The explicit per-registry-name override, or {@code null} when none is written. */
    Double individualOf(String registryName) {
        return individual.get(registryName);
    }

    /** First matching rule of the weight regex column, in the order the pack wrote it, or {@code null}. */
    Double regexMatchOf(String key) {
        return firstMatch(compiledRegex, key);
    }

    /** The per-material mass a block of that material masses, kg; or {@code null} when the column names none. */
    Double materialOf(String materialName) {
        return materials.get(materialName);
    }

    /** The table's own fallback mass, kilograms — what a block resolves to when nothing more specific matches. */
    double fallbackMass() {
        return fallback;
    }

    /** The explicit per-registry-name toughness override, or {@code null} when none is written. */
    Double toughnessIndividualOf(String registryName) {
        return toughnessIndividual.get(registryName);
    }

    /** First matching rule of the toughness regex column, in the order the pack wrote it, or {@code null}. */
    Double toughnessRegexOf(String key) {
        return firstMatch(compiledToughnessRegex, key);
    }

    /** The per-material toughness, or {@code null} when the column names none. */
    Double toughnessMaterialOf(String materialName) {
        return toughnessMaterials.get(materialName);
    }

    /** What anything unrecognised costs to damage — never zero, or one shot walks a hull. */
    double toughnessFallback() {
        return toughnessFallback;
    }

    /** The explicit per-registry-name ablation resistance override, or {@code null} when none is written. */
    Double ablationIndividualOf(String registryName) {
        return ablationIndividual.get(registryName);
    }

    /** First matching rule of the ablation regex column, in the order the pack wrote it, or {@code null}. */
    Double ablationRegexOf(String key) {
        return firstMatch(compiledAblationRegex, key);
    }

    /** Register an explicit per-registry-name toughness (highest precedence). */
    void setIndividualToughness(String registryName, double toughness) {
        toughnessIndividual.put(registryName, toughness);
    }

    /** Register an explicit per-registry-name ablation resistance (highest precedence). */
    void setIndividualAblation(String registryName, double resistance) {
        ablationIndividual.put(registryName, resistance);
    }

    /** Test accessor: raw individual-override value, or null if none. */
    Double rawIndividual(String registryName) {
        return individual.get(registryName);
    }

    /** Test accessor: number of material entries currently loaded. */
    int materialCount() {
        return materials.size();
    }

    // ---- Persistence --------------------------------------------------------------
    // MECH-WGT-05 (load/seed/save), MECH-WGT-06 (schema version), INV-WGT-02/07/08

    /** Write the tables back to their file; tables backed by none have nowhere to write. */
    public void save() {
        if (file == null) {
            return;
        }
        File parent = new File(file).getParentFile();
        if (parent != null) {
            parent.mkdirs();
        }
        try (FileWriter w = new FileWriter(file)) {
            w.write(toJson());
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    /** The tables as weights.json writes them, pretty-printed — exactly what {@link #save()} writes and {@link #fromJson(String)} reads. */
    public String toJson() {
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
        // value": the file is rewritten whole, so a column that is loaded and not saved is a
        // column the pack loses the first time anything calls save().
        json.add("ablationIndividual", gson.toJsonTree(ablationIndividual));
        json.add("ablationByRegex", gson.toJsonTree(ablationByRegex));
        json.add("toughnessMaterials", gson.toJsonTree(toughnessMaterials));
        json.addProperty("toughnessFallback", toughnessFallback);
        return gson.toJson(json);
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

    /** First matching rule of a compiled regex column, in the order the pack wrote it, or null. */
    private static Double firstMatch(Map<Pattern, Double> compiled, String key) {
        for (Map.Entry<Pattern, Double> e : compiled.entrySet()) {
            if (e.getKey().matcher(key).matches()) {
                return e.getValue();
            }
        }
        return null;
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

    /**
     * Rows this mod ships for its own blocks, where the material alone gets them badly wrong.
     *
     * <p>Written as regexes rather than one row per block so that a family is priced as a family: the
     * three mirror films differ in how much light they return, not in how hard the glass is, and a
     * fourth tier should not need a fifth row.</p>
     *
     * <p><b>Mirror plating is glass and foil declared as iron-class material</b> — iron because that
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
}
