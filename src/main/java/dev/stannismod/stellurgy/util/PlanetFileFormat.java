package dev.stannismod.stellurgy.util;

import dev.stannismod.stellurgy.Stellurgy;
import dev.stannismod.stellurgy.api.dimension.solar.StellarBody;
import dev.stannismod.stellurgy.atmosphere.AirState;
import dev.stannismod.stellurgy.atmosphere.gas.Gas;
import dev.stannismod.stellurgy.atmosphere.gas.GasRegistry;
import dev.stannismod.stellurgy.dimension.BodyPassport;
import dev.stannismod.stellurgy.dimension.DimensionProperties;
import dev.stannismod.stellurgy.dimension.TerrainSource;
import dev.stannismod.stellurgy.universe.GalaxyGenConfig;
import dev.stannismod.stellurgy.universe.GalaxyKey;
import dev.stannismod.stellurgy.universe.PlanetTypePreset;
import dev.stannismod.stellurgy.universe.PlanetTypes;
import dev.stannismod.stellurgy.universe.TerrainOption;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The planetDefs.xml FORMAT LAW: the element and attribute vocabulary of the file, the rule each
 * piece is read by, and the emitter that writes the same vocabulary back — everything about the
 * file that is true regardless of which galaxy it is read into.
 *
 * <p>DOM in, values out on the read side; values in, DOM out on the write side. The class resolves
 * no biome, block, ore, entity or gas a live registry holds, allocates no dimension id and reads no
 * configuration: those are the file LOADER's half ({@link XMLPlanetLoader}), which owns the file's
 * IO and the world the file is read for. The two deliberate exceptions are historical members that
 * were already pure — {@link #readComposition} (the {@code GasRegistry} is the mod's own table, not
 * a Forge registry) and the greenhouse ceiling of {@link #resolveAtmosphereCopies}, which is handed
 * in by the caller rather than read here.</p>
 *
 * <p>The read side's centre is {@link #parsePlanet}: one {@code <planet>} element to one
 * {@link PlanetDeclaration}, children included, every value the file states and nothing resolved.
 * The loader's applier walks the declaration and makes every decision that touches a world —
 * including the refusals, which fire there so that a dropped body claims exactly the ids it claimed
 * when one walk did both halves.</p>
 */
final class PlanetFileFormat {

    private PlanetFileFormat() {
    }

    static final String ATTR_TEMP = "temp";
    static final String GENERATEGEODES = "generateGeodes";
    static final String GENERATESTRUCTURES = "generateStructures";
    static final String GENERATEVOLCANOS = "generateVolcanos";
    static final String GENERATECRATERS = "generateCraters";
    static final String GENERATECAVES = "generateCaves";
    static final String ELEMENT_GALAXY = "galaxy";
    static final String ELEMENT_STAR = "star";
    // Optional procedural-galaxy generation. Present -> a clustered generator fills the void
    // between authored anchors; absent -> authored anchors only. All attrs are balance knobs with defaults.
    static final String ELEMENT_GALAXYGEN = "galaxyGen";
    static final String ELEMENT_STARTYPE = "starType";
    static final String ELEMENT_GALAXYTYPE = "galaxyType";
    static final String ATTR_PROFILE = "profile";
    static final String ATTR_MINRADIUS = "minRadius";
    static final String ATTR_MAXRADIUS = "maxRadius";
    static final String ATTR_THICKNESS = "thickness";
    static final String ATTR_ARMS = "arms";
    static final String ATTR_ROTATIONSPEED = "rotationSpeed";
    static final String ATTR_COREFRACTION = "coreFraction";
    static final String ATTR_MINSATELLITES = "minSatellites";
    static final String ATTR_MAXSATELLITES = "maxSatellites";
    // A planet TYPE preset: the named region of parameter space a world can land in, plus everything
    // that follows from being that kind of world. Present -> replaces the whole stock table.
    static final String ELEMENT_PLANETTYPE = "planetType";
    static final String ELEMENT_TYPE_PRESSURE = "pressure";
    static final String ELEMENT_TYPE_TEMPERATURE = "temperature";
    static final String ELEMENT_TYPE_GRAVITY = "gravity";
    static final String ELEMENT_TYPE_TERRAIN = "terrain";
    static final String ELEMENT_TYPE_GEN = "gen";
    static final String ATTR_MIN = "min";
    static final String ATTR_MAX = "max";
    static final String ATTR_SOURCE = "source";
    static final String ATTR_WORLDTYPE = "worldType";
    static final String ATTR_TEMPLATE_PATH = "path";
    static final String ATTR_GENTYPE = "genType";
    static final String ATTR_OPTIONS = "options";
    static final String ATTR_GASGIANT = "gasGiant";
    static final String ATTR_ALLOWS_OXYGEN = "allowsOxygen";
    static final String ATTR_TIDALLY_LOCKABLE = "tidallyLockable";
    static final String ATTR_DENSITY = "density";
    static final String ATTR_PROCEDURAL = "procedural";
    static final String ATTR_MINSPACING = "minSpacing";
    static final String ATTR_GALAXYSPACING = "galaxySpacing";
    static final String ATTR_GALAXYDENSITY = "galaxyDensity";
    static final String ATTR_ROGUEABUNDANCE = "rogueAbundance";
    static final String ATTR_ROGUEGIANTFRACTION = "rogueGiantFraction";
    static final String ATTR_EJECTAFALLOFF = "ejectaFalloff";
    static final String ATTR_MINSIZE = "minSize";
    static final String ATTR_MAXSIZE = "maxSize";
    static final String ELEMENT_PLANET = "planet";
    static final String ATTR_BLACKHOLE = "blackHole";
    static final String ATTR_BLACKHOLE_DISK_ANGLE = "diskAngle";
    static final String ATTR_NAME = "name";
    static final String ATTR_X = "x";
    static final String ATTR_Y = "y";
    // Explicit galactic address of an authored anchor system: "sectorX,sectorY,sectorZ" (cell indices).
    // Absent -> the system falls back to a deterministic cell (Sol -> origin). See UniverseRegistry.
    static final String ATTR_GALACTIC_COORD = "galacticCoord";
    static final String ATTR_GALAXY = "galaxy";
    static final String ATTR_SIZE = "size";
    static final String ATTR_NUMPLANETS = "numPlanets";
    static final String ATTR_NUMGASPLANETS = "numGasGiants";
    static final String ATTR_COMPANION_ORBIT = "orbitalDistance";
    static final String ATTR_COMPANION_THETA = "orbitalTheta";
    static final String ATTR_DIMID = "DIMID";
    static final String ATTR_NATIVEDIM = "dimMapping";
    static final String ATTR_ICON = "customIcon";
    static final String ELEMENT_ISKNOWN = "isKnown";
    static final String ELEMENT_HASRINGS = "hasRings";
    static final String ELEMENT_RING_ANGLE = "ringAngle";
    static final String ELEMENT_RINGCOLOR = "ringColor";
    static final String ELEMENT_GASGIANT = "GasGiant";
    static final String ELEMENT_GAS = "gas";
    static final String ELEMENT_FOGCOLOR = "fogColor";
    static final String ELEMENT_SKYCOLOR = "skyColor";
    static final String ELEMENT_GRAVITY = "gravitationalMultiplier";
    static final String ELEMENT_MASS = "mass";
    static final String ELEMENT_RADIUS = "radius";
    static final String ELEMENT_TIDALLY_LOCKED = "tidallyLocked";
    static final String ELEMENT_METALLICITY = "metallicity";
    static final String ELEMENT_DISTANCE = "orbitalDistance";
    static final String ELEMENT_BASEORBITTHETA = "orbitalTheta";
    static final String ELEMENT_PHI = "orbitalPhi";
    static final String ELEMENT_RETROGRADE = "retrograde";
    static final String AVG_TEMPERATURE = "avgTemperature";
    static final String ELEMENT_PERIOD = "rotationalPeriod";
    static final String ELEMENT_HASOXYGEN = "hasOxygen";
    static final String ELEMENT_ATMDENSITY = "atmosphereDensity";
    /** A body's air stated outright: {@code <gas name=… ppm=…/>} children, or {@code copyOf="<body>"}. */
    static final String ELEMENT_ATMOSPHERE = "atmosphere";
    static final String ATTR_GAS_NAME = "name";
    static final String ATTR_GAS_PPM = "ppm";
    static final String ATTR_COPY_OF = "copyOf";
    static final String ELEMENT_SEALEVEL = "seaLevel";
    static final String ELEMENT_ORBIT_HEIGHT = "orbitHeight";
    //private static final String ELEMENT_TARGETSEALEVEL = "targetseaLevel";
    static final String ELEMENT_GENTYPE = "genType";
    static final String ELEMENT_TERRAIN_SOURCE = "terrainSource";
    static final String ELEMENT_TERRAIN_WORLDTYPE = "terrainWorldType";
    static final String ELEMENT_TERRAIN_TEMPLATE = "terrainTemplate";
    static final String ELEMENT_TERRAIN_GENERATOR_OPTIONS = "terrainGeneratorOptions";
    static final String ELEMENT_RIVER_OVERRIDE = "forceRiverGeneration";
    static final String ELEMENT_OREGEN = "oreGen";
    static final String ELEMENT_LASER_DRILL_ORES = "laserDrillOres";
    static final String ELEMENT_GEODE_ORES = "geodeOres";
    static final String ELEMENT_CRATER_ORES = "craterOres";
    static final String ELEMENT_BIOMEIDS = "biomeIds";
    static final String ELEMENT_CRATER_BIOMEIDS = "craterBiomeWeights";
    static final String ELEMENT_ARTIFACT = "artifact";
    static final String ELEMENT_OCEANBLOCK = "oceanBlock";
    static final String ELEMENT_FILLERBLOCK = "fillerBlock";
    static final String ELEMENT_SPAWNABLE = "spawnable";
    static final String ELEMENT_CRATER_MULTIPLIER = "craterFrequencyMultiplier";
    static final String ELEMENT_VOLCANO_MULTIPLIER = "volcanoFrequencyMultiplier";
    static final String ELEMENT_GEODE_MULTIPLIER = "geodeFrequencyMultiplier";
    static final String ELEMENT_CAN_DECORATE = "hasShading";
    static final String ELEMENT_COLOR_OVERRIDE = "hasColorOverride";
    static final String ELEMENT_SKYOVERRIDE = "skyRenderOverride";
    static final String ATTR_WEIGHT = "weight";
    static final String ATTR_GROUPMIN = "groupMin";
    static final String ATTR_GROUPMAX = "groupMax";
    static final String ATTR_NBT = "nbt";
    // Weather
    static final String ELEMENT_RAIN_START_LENGTH = "rainStartLength";
    static final String ELEMENT_THUNDER_START_LENGTH = "thunderStartLength";
    static final String ELEMENT_RAIN_PROLONGATION_LENGTH = "rainProlongationLength";
    static final String ELEMENT_THUNDER_PROLONGATION_LENGTH = "thunderProlongationLength";
    static final String ELEMENT_RAIN_MARKER = "rainMarker";
    static final String ELEMENT_THUNDER_MARKER = "thunderMarker";
    static final String ELEMENT_ACIDIC_RAIN = "acidicRain";

    static String attr(Node node, String name) {
        if (node == null || !node.hasAttributes()) {
            return null;
        }
        Node a = node.getAttributes().getNamedItem(name);
        return a == null ? null : a.getNodeValue();
    }

    static int attrInt(Node node, String name, int def) {
        String v = attr(node, name);
        if (v == null || v.trim().isEmpty()) {
            return def;
        }
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            Stellurgy.logger.warn("Invalid " + name + " in <galaxyGen>: " + v);
            return def;
        }
    }

    static long attrLong(Node node, String name, long def) {
        String v = attr(node, name);
        if (v == null || v.trim().isEmpty()) {
            return def;
        }
        try {
            return Long.parseLong(v.trim());
        } catch (NumberFormatException e) {
            Stellurgy.logger.warn("Invalid " + name + " in <galaxyGen>: " + v);
            return def;
        }
    }

    static double attrDouble(Node node, String name, double def) {
        String v = attr(node, name);
        if (v == null || v.trim().isEmpty()) {
            return def;
        }
        try {
            return Double.parseDouble(v.trim());
        } catch (NumberFormatException e) {
            Stellurgy.logger.warn("Invalid " + name + " in <galaxyGen>: " + v);
            return def;
        }
    }

    static boolean attrBool(Node node, String name, boolean def) {
        String v = attr(node, name);
        if (v == null || v.trim().isEmpty()) {
            return def;
        }
        return Boolean.parseBoolean(v.trim());
    }

    static int parseIntOr(String text, int def) {
        if (text == null || text.trim().isEmpty()) {
            return def;
        }
        try {
            return Integer.parseInt(text.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    /**
     * The galaxy an authored anchor is declared against — {@code home} when unstated, which is what a
     * pack that never thinks about galaxies gets and is always the right answer for it.
     */
    static GalaxyKey readGalaxyKey(Node node, String starName) {
        String raw = attr(node, ATTR_GALAXY);
        if (raw == null || raw.trim().isEmpty()) {
            return GalaxyKey.HOME;
        }
        GalaxyKey key = GalaxyKey.parse(raw);
        if (key == null) {
            Stellurgy.logger.warn("star '" + starName + "' names galaxy \"" + raw
                    + "\", which is neither \"" + GalaxyKey.HOME_NAME + "\" nor a \"gx,gy,gz\" lattice"
                    + " index. Placing it in the home galaxy.");
            return GalaxyKey.HOME;
        }
        return key;
    }

    /** Parse a {@code <galaxyGen>} element (attrs + {@code <starType>} children) into a config. */
    static GalaxyGenConfig readGalaxyGen(Node node) {
        String procedural = attr(node, ATTR_PROCEDURAL);
        if (procedural != null) {
            String value = procedural.trim();
            if ("false".equalsIgnoreCase(value)) {
                return nonProcedural(node);
            }
            if (!"true".equalsIgnoreCase(value)) {
                throw new RuntimeException("<galaxyGen procedural=\"" + procedural + "\">: procedural is "
                        + "\"true\" or \"false\"");
            }
        }
        GalaxyGenConfig defaults = GalaxyGenConfig.defaults();
        double density = attrDouble(node, ATTR_DENSITY, defaults.density);
        int minSpacing = attrInt(node, ATTR_MINSPACING, defaults.minSpacing);
        long galaxySpacing = attrLong(node, ATTR_GALAXYSPACING, defaults.galaxySpacing);
        double galaxyDensity = attrDouble(node, ATTR_GALAXYDENSITY, defaults.galaxyDensity);

        List<GalaxyGenConfig.StarType> types = new ArrayList<>();
        NodeList children = node.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (ELEMENT_STARTYPE.equalsIgnoreCase(child.getNodeName())) {
                types.add(new GalaxyGenConfig.StarType(
                        attrInt(child, ATTR_TEMP, 100),
                        (float) attrDouble(child, ATTR_MINSIZE, 0.8d),
                        (float) attrDouble(child, ATTR_MAXSIZE, 1.2d),
                        attrInt(child, ATTR_WEIGHT, 1)));
            }
        }
        List<GalaxyGenConfig.GalaxyType> galaxyTypes = new ArrayList<>();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (ELEMENT_GALAXYTYPE.equalsIgnoreCase(child.getNodeName())) {
                galaxyTypes.add(readGalaxyType(child));
            }
        }
        // The UNBOUND population. Its defaults are measured quantities rather than balance picks, so
        // an element that says nothing about rogues gets the sky as it is observed to be.
        GalaxyGenConfig.RogueTuning rogueDefaults = defaults.rogue;
        GalaxyGenConfig.RogueTuning rogue = new GalaxyGenConfig.RogueTuning(
                attrDouble(node, ATTR_ROGUEABUNDANCE, rogueDefaults.abundance),
                attrDouble(node, ATTR_ROGUEGIANTFRACTION, rogueDefaults.giantFraction),
                attrDouble(node, ATTR_EJECTAFALLOFF, rogueDefaults.ejectaFalloff),
                rogueDefaults.types);
        // Empty <starType> / <galaxyType> lists fall back to the stock archetypes (config ctor).
        return new GalaxyGenConfig(minSpacing, density, galaxySpacing, galaxyDensity, types,
                galaxyTypes).withRogueTuning(rogue);
    }

    /**
     * A pack's {@code <galaxyGen procedural="false"/>}. Every other knob of the element tunes the
     * population this asks not to have, so one beside it is refused rather than ignored: the pack
     * author would otherwise read a density into a universe that has none.
     */
    static GalaxyGenConfig nonProcedural(Node node) {
        java.util.List<String> knobs = new ArrayList<>();
        org.w3c.dom.NamedNodeMap attrs = node.getAttributes();
        for (int i = 0; attrs != null && i < attrs.getLength(); i++) {
            String name = attrs.item(i).getNodeName();
            if (!ATTR_PROCEDURAL.equals(name)) {
                knobs.add(name);
            }
        }
        NodeList children = node.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            if (children.item(i).getNodeType() == Node.ELEMENT_NODE) {
                knobs.add("<" + children.item(i).getNodeName() + ">");
            }
        }
        if (!knobs.isEmpty()) {
            throw new RuntimeException("<galaxyGen procedural=\"false\"> asks for no procedural population,"
                    + " so it takes no other setting; remove " + knobs);
        }
        return GalaxyGenConfig.nonProcedural();
    }

    /**
     * Parse one {@code <galaxyType>} element into a galaxy archetype.
     *
     * <pre>{@code
     * <galaxyType name="Spiral" profile="DISC" minRadius="15000" maxRadius="60000"
     *             thickness="0.02" arms="2" rotationSpeed="220" coreFraction="0.08"
     *             minSatellites="1" maxSatellites="3" weight="7"/>
     * }</pre>
     *
     * <p>Every SHAPE attribute defaults to the stock spiral's value, so a pack that wants to change
     * only how flat a disc is writes only {@code thickness}. Those defaults are READ OFF
     * {@link GalaxyGenConfig#stockSpiral()} rather than written here: they were literals once, and the
     * copy went stale the moment the galaxy scale moved. {@code weight} is the deliberate exception —
     * it defaults to {@code 1}, the rarest, because a type a pack did not weight should not silently
     * inherit a spiral's abundance.</p>
     */
    static GalaxyGenConfig.GalaxyType readGalaxyType(Node node) {
        String profileName = attr(node, ATTR_PROFILE);
        GalaxyGenConfig.GalaxyProfile profile = GalaxyGenConfig.GalaxyProfile.DISC;
        if (profileName != null && !profileName.trim().isEmpty()) {
            try {
                profile = GalaxyGenConfig.GalaxyProfile.valueOf(profileName.trim().toUpperCase());
            } catch (IllegalArgumentException bad) {
                Stellurgy.logger.warn("Unknown galaxy profile \"" + profileName
                        + "\" in <galaxyType>; using DISC");
            }
        }
        String name = attr(node, ATTR_NAME);
        GalaxyGenConfig.GalaxyType stock = GalaxyGenConfig.stockSpiral();
        return new GalaxyGenConfig.GalaxyType(
                (name == null || name.trim().isEmpty()) ? "Galaxy" : name.trim(),
                profile,
                attrDouble(node, ATTR_MINRADIUS, stock.minRadiusLy),
                attrDouble(node, ATTR_MAXRADIUS, stock.maxRadiusLy),
                attrDouble(node, ATTR_THICKNESS, stock.scaleHeightRatio),
                attrInt(node, ATTR_ARMS, stock.armCount),
                attrDouble(node, ATTR_ROTATIONSPEED, stock.rotationSpeedKmS),
                attrDouble(node, ATTR_COREFRACTION, stock.coreRadiusFraction),
                attrInt(node, ATTR_MINSATELLITES, stock.minSatellites),
                attrInt(node, ATTR_MAXSATELLITES, stock.maxSatellites),
                attrInt(node, ATTR_WEIGHT, 1));
    }

    /**
     * Parse one {@code <planetType>} element into a preset.
     *
     * <pre>{@code
     * <planetType name="ice" weight="20" allowsOxygen="false">
     *   <pressure    min="0"  max="80"/>
     *   <temperature min="0"  max="175"/>
     *   <gravity     min="10" max="140"/>
     *   <terrain>
     *     <gen source="MOD_WORLDTYPE" worldType="RTG" options="" weight="3"/>
     *     <gen source="NATIVE"        genType="0"                weight="2"/>
     *     <gen source="TEMPLATE"      path="frozen_ruins"        weight="1"/>
     *   </terrain>
     *   <biomeIds>stellurgy:moondark;10,minecraft:ice_flats;30</biomeIds>
     *   <oreGen>...</oreGen>
     * </planetType>
     * }</pre>
     *
     * <p>Ranges are in the game's own units: pressure in atmosphere-density units (100 = 1 atm),
     * temperature in KELVIN, gravity in percent of Earth's. Every attribute has a default, so a
     * {@code <planetType name="x"/>} with nothing else is a valid (if very greedy) preset.</p>
     */
    static PlanetTypePreset readPlanetType(Node node) {
        String name = attr(node, ATTR_NAME);
        PlanetTypePreset.Builder b = PlanetTypePreset.builder(name == null ? "" : name)
                .weight(attrInt(node, ATTR_WEIGHT, 10))
                .gasGiant(attrBool(node, ATTR_GASGIANT, false))
                .allowsOxygen(attrBool(node, ATTR_ALLOWS_OXYGEN, false))
                .tidallyLockable(attrBool(node, ATTR_TIDALLY_LOCKABLE, true));

        NodeList children = node.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            String tag = child.getNodeName();
            if (ELEMENT_TYPE_PRESSURE.equalsIgnoreCase(tag)) {
                b.pressure(attrInt(child, ATTR_MIN, BodyPassport.MIN_ATM_PRESSURE),
                        attrInt(child, ATTR_MAX, PlanetTypes.MAX_ATM_PRESSURE));
            } else if (ELEMENT_TYPE_TEMPERATURE.equalsIgnoreCase(tag)) {
                b.temperature(attrInt(child, ATTR_MIN, 0), attrInt(child, ATTR_MAX, 5000));
            } else if (ELEMENT_TYPE_GRAVITY.equalsIgnoreCase(tag)) {
                b.gravity(attrInt(child, ATTR_MIN, BodyPassport.MIN_GRAVITY),
                        attrInt(child, ATTR_MAX, BodyPassport.MAX_GRAVITY));
            } else if (ELEMENT_TYPE_TERRAIN.equalsIgnoreCase(tag)) {
                NodeList gens = child.getChildNodes();
                for (int j = 0; j < gens.getLength(); j++) {
                    Node gen = gens.item(j);
                    if (ELEMENT_TYPE_GEN.equalsIgnoreCase(gen.getNodeName())) {
                        b.terrain(new TerrainOption(
                                TerrainSource.byName(attr(gen, ATTR_SOURCE)),
                                attr(gen, ATTR_WORLDTYPE),
                                attr(gen, ATTR_TEMPLATE_PATH),
                                attrInt(gen, ATTR_GENTYPE, 0),
                                attr(gen, ATTR_OPTIONS),
                                attrInt(gen, ATTR_WEIGHT, 1)));
                    }
                }
            } else if (ELEMENT_BIOMEIDS.equalsIgnoreCase(tag)) {
                b.biomes(child.getTextContent());
            } else if (ELEMENT_OREGEN.equalsIgnoreCase(tag)) {
                b.ores(XMLOreLoader.loadOre(child));
            } else if (ELEMENT_SEALEVEL.equalsIgnoreCase(tag)) {
                b.seaLevel(parseIntOr(child.getTextContent(), PlanetTypePreset.SEA_LEVEL_UNSET));
            } else if (ELEMENT_OCEANBLOCK.equalsIgnoreCase(tag)) {
                b.oceanBlock(child.getTextContent());
            }
        }
        return b.build();
    }

    /** Emit a preset so a re-read round-trips the authored table. */
    static Element writePlanetType(Document doc, PlanetTypePreset preset) {
        Element e = doc.createElement(ELEMENT_PLANETTYPE);
        e.setAttribute(ATTR_NAME, preset.name());
        e.setAttribute(ATTR_WEIGHT, Integer.toString(preset.weight()));
        if (preset.gasGiant()) {
            e.setAttribute(ATTR_GASGIANT, "true");
        }
        if (preset.allowsOxygen()) {
            e.setAttribute(ATTR_ALLOWS_OXYGEN, "true");
        }
        if (!preset.tidallyLockable()) {
            e.setAttribute(ATTR_TIDALLY_LOCKABLE, "false");
        }
        e.appendChild(range(doc, ELEMENT_TYPE_PRESSURE, preset.minPressure(), preset.maxPressure()));
        e.appendChild(range(doc, ELEMENT_TYPE_TEMPERATURE, preset.minTemperature(), preset.maxTemperature()));
        e.appendChild(range(doc, ELEMENT_TYPE_GRAVITY, preset.minGravity(), preset.maxGravity()));
        Element terrain = doc.createElement(ELEMENT_TYPE_TERRAIN);
        for (TerrainOption option : preset.terrain()) {
            Element gen = doc.createElement(ELEMENT_TYPE_GEN);
            gen.setAttribute(ATTR_SOURCE, option.source().name());
            if (!option.worldType().isEmpty()) {
                gen.setAttribute(ATTR_WORLDTYPE, option.worldType());
            }
            if (!option.template().isEmpty()) {
                gen.setAttribute(ATTR_TEMPLATE_PATH, option.template());
            }
            if (option.source() == TerrainSource.NATIVE) {
                gen.setAttribute(ATTR_GENTYPE, Integer.toString(option.genType()));
            }
            if (!option.options().isEmpty()) {
                gen.setAttribute(ATTR_OPTIONS, option.options());
            }
            gen.setAttribute(ATTR_WEIGHT, Integer.toString(option.weight()));
            terrain.appendChild(gen);
        }
        e.appendChild(terrain);
        if (!preset.biomes().isEmpty()) {
            e.appendChild(createTextNode(doc, ELEMENT_BIOMEIDS, preset.biomes()));
        }
        if (preset.seaLevel() != PlanetTypePreset.SEA_LEVEL_UNSET) {
            e.appendChild(createTextNode(doc, ELEMENT_SEALEVEL, Integer.toString(preset.seaLevel())));
        }
        if (!preset.oceanBlock().isEmpty()) {
            e.appendChild(createTextNode(doc, ELEMENT_OCEANBLOCK, preset.oceanBlock()));
        }
        return e;
    }

    static Element range(Document doc, String tag, int min, int max) {
        Element e = doc.createElement(tag);
        e.setAttribute(ATTR_MIN, Integer.toString(min));
        e.setAttribute(ATTR_MAX, Integer.toString(max));
        return e;
    }

    static Element writeGalaxyGen(Document doc, GalaxyGenConfig cfg) {
        Element e = doc.createElement(ELEMENT_GALAXYGEN);
        e.setAttribute(ATTR_DENSITY, Double.toString(cfg.density));
        e.setAttribute(ATTR_MINSPACING, Integer.toString(cfg.minSpacing));
        e.setAttribute(ATTR_GALAXYSPACING, Long.toString(cfg.galaxySpacing));
        e.setAttribute(ATTR_GALAXYDENSITY, Double.toString(cfg.galaxyDensity));
        // Written back for the same reason the tables are: this file is REWRITTEN on every world save,
        // so anything the reader did not turn into model state is silently lost on the first one.
        e.setAttribute(ATTR_ROGUEABUNDANCE, Double.toString(cfg.rogue.abundance));
        e.setAttribute(ATTR_ROGUEGIANTFRACTION, Double.toString(cfg.rogue.giantFraction));
        e.setAttribute(ATTR_EJECTAFALLOFF, Double.toString(cfg.rogue.ejectaFalloff));
        for (GalaxyGenConfig.StarType t : cfg.starTypes) {
            Element st = doc.createElement(ELEMENT_STARTYPE);
            st.setAttribute(ATTR_TEMP, Integer.toString(t.temperature));
            st.setAttribute(ATTR_MINSIZE, Float.toString(t.minSize));
            st.setAttribute(ATTR_MAXSIZE, Float.toString(t.maxSize));
            st.setAttribute(ATTR_WEIGHT, Integer.toString(t.weight));
            e.appendChild(st);
        }
        // The galaxy table is written back for the same reason the star table is: this file is
        // REWRITTEN on every world save, so anything the reader did not turn into model state is lost.
        // A pack that flattened its discs would silently get the stock ones back on the first save.
        for (GalaxyGenConfig.GalaxyType t : cfg.galaxyTypes) {
            Element gt = doc.createElement(ELEMENT_GALAXYTYPE);
            gt.setAttribute(ATTR_NAME, t.name);
            gt.setAttribute(ATTR_PROFILE, t.profile.name());
            gt.setAttribute(ATTR_MINRADIUS, Double.toString(t.minRadiusLy));
            gt.setAttribute(ATTR_MAXRADIUS, Double.toString(t.maxRadiusLy));
            gt.setAttribute(ATTR_THICKNESS, Double.toString(t.scaleHeightRatio));
            gt.setAttribute(ATTR_ARMS, Integer.toString(t.armCount));
            gt.setAttribute(ATTR_ROTATIONSPEED, Double.toString(t.rotationSpeedKmS));
            gt.setAttribute(ATTR_COREFRACTION, Double.toString(t.coreRadiusFraction));
            gt.setAttribute(ATTR_MINSATELLITES, Integer.toString(t.minSatellites));
            gt.setAttribute(ATTR_MAXSATELLITES, Integer.toString(t.maxSatellites));
            gt.setAttribute(ATTR_WEIGHT, Integer.toString(t.weight));
            e.appendChild(gt);
        }
        return e;
    }

    /**
     * The two things a pack author has to know BEFORE the first save, written into the file itself.
     *
     * <p>Both are discoverable only from source otherwise, and by the time either is discovered the
     * damage is done: the author has already placed a system in intergalactic space, or has already
     * rerolled a universe that had a save attached to it. This file is rewritten on every world save,
     * so the notice is emitted by the WRITER rather than shipped in a template that the first save
     * would replace.</p>
     */
    static final String AUTHORING_NOTICE = "\n"
            + "  READ BEFORE EDITING\n"
            + "\n"
            + "  1. A star's galacticCoord is GALAXY-LOCAL, not absolute. It is an offset in cells\n"
            + "     from the centre of the galaxy named by the star's `galaxy` attribute, which\n"
            + "     defaults to \"home\". The home galaxy is centred on the origin and always exists,\n"
            + "     whatever the world seed, and it is always at least 800 light years in radius, so\n"
            + "     anything you place inside that radius is valid on every seed. Beyond it your\n"
            + "     system may land in intergalactic space on some seeds; you get a loud error in the\n"
            + "     log if it does. Naming another galaxy (`galaxy=\"4,-1,2\"`) forces that lattice\n"
            + "     cell to hold one.\n"
            + "\n"
            + "     Why: a galaxy fills about three thousandths of a percent of its own lattice cell,\n"
            + "     so a hand-picked absolute coordinate is in the void with probability 99.997%.\n"
            + "\n"
            + "  2. CHANGING ANY <galaxyGen> PARAMETER MID-SAVE IS UNDEFINED BEHAVIOUR. Nothing about\n"
            + "     a procedural system is stored: every star, planet and generated name is derived\n"
            + "     from (seed, coordinate) on every query. Change density, minSpacing, galaxySpacing,\n"
            + "     galaxyDensity or the archetype tables and you get a DIFFERENT UNIVERSE, in which\n"
            + "     every coordinate a player wrote down, every memory crystal and every route points\n"
            + "     at nothing. There is no migration and there cannot be one, because there is no old\n"
            + "     universe on disk to migrate. If you change these, start a new world.\n"
            + "\n"
            + "  Comments you add to this file do not survive a world save; this one is regenerated.\n"
            + "  Full reference: docs/README_PLANETDEFS.md\n";

    static Node createTextNode(Document doc, String nodeName, double nodeText) {
        return createTextNode(doc, nodeName, Double.toString(nodeText));
    }

    static Node createTextNode(Document doc, String nodeName, boolean nodeText) {
        return createTextNode(doc, nodeName, Boolean.toString(nodeText));
    }

    static Node createTextNode(Document doc, String nodeName, int nodeText) {
        return createTextNode(doc, nodeName, Integer.toString(nodeText));
    }

    // Without it a long resolves to the double overload and writes "1495979.0", which the integer
    // reader then rejects.
    static Node createTextNode(Document doc, String nodeName, long nodeText) {
        return createTextNode(doc, nodeName, Long.toString(nodeText));
    }

    static Node createTextNode(Document doc, String nodeName, String nodeText) {
        Element element = doc.createElement(nodeName);
        element.appendChild(doc.createTextNode(nodeText));

        return element;
    }

    /** Whether this {@code <planet>} element carries a non-empty {@code DIMID} attribute of its own. */
    static boolean statesADimId(Node planetNode) {
        String stated = attr(planetNode, ATTR_DIMID);
        return stated != null && !stated.isEmpty();
    }

    /**
     * The gases an {@code <atmosphere>} element states, each in parts per million of an atmosphere.
     * Refuses an unknown gas, a repeated one, a missing or negative amount and any child that is not a
     * gas: each is a typo whose silent reading would be a different world.
     */
    static AirState readComposition(Node atmosphere, String planet) {
        AirState air = AirState.vacuum();
        Set<Gas> seen = new HashSet<>();
        for (Node child = atmosphere.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child.getNodeType() != Node.ELEMENT_NODE) {
                continue;
            }
            if (!child.getNodeName().equalsIgnoreCase(ELEMENT_GAS)) {
                throw new IllegalArgumentException("planet '" + planet + "': <" + ELEMENT_ATMOSPHERE
                        + "> holds only <" + ELEMENT_GAS + "> elements, not <" + child.getNodeName() + ">");
            }
            Node nameAttr = child.getAttributes().getNamedItem(ATTR_GAS_NAME);
            Node ppmAttr = child.getAttributes().getNamedItem(ATTR_GAS_PPM);
            Gas gas = nameAttr == null ? null : GasRegistry.byName(nameAttr.getNodeValue().trim());
            if (gas == null) {
                throw new IllegalArgumentException("planet '" + planet + "': no gas named '"
                        + (nameAttr == null ? "" : nameAttr.getNodeValue()) + "'");
            }
            if (!seen.add(gas)) {
                throw new IllegalArgumentException("planet '" + planet + "' states " + gas.name() + " twice");
            }
            long ppm;
            try {
                ppm = ppmAttr == null ? -1L : Long.parseLong(ppmAttr.getNodeValue().trim());
            } catch (NumberFormatException e) {
                ppm = -1L;
            }
            if (ppm < 0L) {
                throw new IllegalArgumentException("planet '" + planet + "': " + gas.name()
                        + " needs a " + ATTR_GAS_PPM + " of zero or more");
            }
            air.add(gas, ppm * AirState.PER_PPM, AirState.ambientKelvin());
        }
        return air;
    }

    static boolean hasElementChildren(Node node) {
        for (Node child = node.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child.getNodeType() == Node.ELEMENT_NODE) {
                return true;
            }
        }
        return false;
    }

    /** A composition's total, in the density readout's unit (100 = 1 atm), rounded as the readout is. */
    static int centiAtm(AirState air) {
        return (int) Math.min(Integer.MAX_VALUE,
                Math.round(air.getTotalPressure() / (double) (AirState.ONE_ATM / 100L)));
    }

    /** One {@code <atmosphere copyOf=…/>}: who copies, from whom, and the star that warms it. */
    static final class AtmosphereCopy {
        final DimensionProperties body;
        final StellarBody star;
        final String exemplar;

        AtmosphereCopy(DimensionProperties body, StellarBody star, String exemplar) {
            this.body = body;
            this.star = star;
            this.exemplar = exemplar;
        }
    }

    /**
     * Give every {@code copyOf} body the air of the body it names — once the whole file is read, so the
     * name may point forward, and through other copies.
     * <p>
     * A name that matches no body, matches more than one, or leads back to itself refuses the WHOLE
     * load: the error is only visible once every body is known, by which time a single body can no
     * longer be taken out cleanly, and a load that went on would hand the copying body the air it
     * started with — a default, not what its author wrote.
     *
     * @param greenhouseCeilingAtm the {@code planetGreenhouseCeilingAtm} of the configuration in
     *                             force, handed in so the format law reads no configuration of its own
     */
    static void resolveAtmosphereCopies(List<AtmosphereCopy> atmosphereCopies,
                                        XMLPlanetLoader.DimensionPropertyCoupling coupling,
                                        int greenhouseCeilingAtm) {
        Map<String, List<DimensionProperties>> byName = new HashMap<>();
        for (DimensionProperties body : coupling.dims) {
            byName.computeIfAbsent(body.getName(), k -> new ArrayList<>()).add(body);
        }
        Map<DimensionProperties, AtmosphereCopy> pending = new IdentityHashMap<>();
        for (AtmosphereCopy copy : atmosphereCopies) {
            if (coupling.dims.contains(copy.body)) {
                pending.put(copy.body, copy);
            }
        }
        Set<DimensionProperties> resolved = Collections.newSetFromMap(new IdentityHashMap<>());
        for (AtmosphereCopy copy : new ArrayList<>(pending.values())) {
            resolveCopy(copy, byName, pending, resolved, new ArrayList<>(), greenhouseCeilingAtm);
        }
        atmosphereCopies.clear();
    }

    private static void resolveCopy(AtmosphereCopy copy, Map<String, List<DimensionProperties>> byName,
                                    Map<DimensionProperties, AtmosphereCopy> pending,
                                    Set<DimensionProperties> resolved, List<String> chain,
                                    int greenhouseCeilingAtm) {
        if (resolved.contains(copy.body)) {
            return;
        }
        String self = copy.body.getName();
        if (chain.contains(self)) {
            chain.add(self);
            throw new RuntimeException("planetDefs: <" + ELEMENT_ATMOSPHERE + " " + ATTR_COPY_OF
                    + "> runs in a circle: " + String.join(" -> ", chain));
        }
        chain.add(self);
        List<DimensionProperties> named = byName.get(copy.exemplar);
        if (named == null || named.isEmpty()) {
            throw new RuntimeException("planetDefs: planet '" + self + "' copies the air of '"
                    + copy.exemplar + "', and no body in the file has that name");
        }
        if (named.size() > 1) {
            throw new RuntimeException("planetDefs: planet '" + self + "' copies the air of '"
                    + copy.exemplar + "', and " + named.size() + " bodies in the file have that name");
        }
        DimensionProperties exemplar = named.get(0);
        AtmosphereCopy exemplarCopy = pending.get(exemplar);
        if (exemplarCopy != null) {
            resolveCopy(exemplarCopy, byName, pending, resolved, chain, greenhouseCeilingAtm);
        }
        AirState air = exemplar.getAir();
        copy.body.setAverageTemp(AstronomicalBodyHelper.getAverageTemperature(copy.star,
                copy.body.getSolarOrbitalDistance(), centiAtm(air), copy.body.getAlbedo(),
                greenhouseCeilingAtm));
        copy.body.authorAtmosphere(air);
        resolved.add(copy.body);
    }

    /**
     * One {@code <planet>} element to one {@link PlanetDeclaration}, its moons included: every value
     * the file states, read in the order the file states it, and nothing resolved against a registry,
     * allocated or configured. This is the read half of the walk that was once the loader's
     * {@code readPlanetFromNode}; every decision that touches a world — the id, the registries, the
     * configuration, and every refusal that must land past a claimed id — is the loader's applier's.
     *
     * <p>Three refusals are made HERE, because they are made of the element's shape alone and the
     * walk made them at these same elements: a planet-level {@code <gas>}, an {@code <atmosphere>}
     * stated twice, and a {@code copyOf} that is empty or carries gases of its own. A stated
     * {@code DIMID} that is not an integer marks the declaration and stops the walk: the applier
     * warns and drops the body, and nothing under it is read — exactly as the walk returned before a
     * malformed body's children.</p>
     */
    static PlanetDeclaration parsePlanet(Node planetNode) {
        PlanetDeclaration decl = new PlanetDeclaration();
        if (planetNode.hasAttributes()) {
            Node nameNode = planetNode.getAttributes().getNamedItem("name");
            if (nameNode != null && !nameNode.getNodeValue().isEmpty()) {
                decl.name = nameNode.getNodeValue();
            }

            nameNode = planetNode.getAttributes().getNamedItem(ATTR_DIMID);
            if (nameNode != null && !nameNode.getNodeValue().isEmpty()) {
                try {
                    if (nameNode.getTextContent().isEmpty()) throw new NumberFormatException();
                    decl.dimId = Integer.parseInt(nameNode.getTextContent());
                    decl.dimIdStated = true;
                } catch (NumberFormatException e) {
                    decl.dimIdInvalid = true;
                    return decl;
                }
            }

            nameNode = planetNode.getAttributes().getNamedItem(ATTR_NATIVEDIM);
            if (nameNode != null) {
                decl.notNativeDimension = true;
            }

            nameNode = planetNode.getAttributes().getNamedItem(ATTR_ICON);
            if (nameNode != null) {
                decl.customIcon = nameNode.getTextContent();
            }
        }

        Node planetPropertyNode = planetNode.getFirstChild();
        while (planetPropertyNode != null) {
            if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_FOGCOLOR)) {
                String[] colors = planetPropertyNode.getTextContent().split(",");
                try {
                    if (colors.length >= 3) {
                        float[] rgb = new float[3];


                        for (int j = 0; j < 3; j++)
                            rgb[j] = Float.parseFloat(colors[j]);
                        decl.fogColor = rgb;

                    } else if (colors.length == 1) {
                        int cols = Integer.parseUnsignedInt(colors[0].substring(2), 16);
                        float[] rgb = new float[3];

                        rgb[0] = ((cols >>> 16) & 0xff) / 255f;
                        rgb[1] = ((cols >>> 8) & 0xff) / 255f;
                        rgb[2] = (cols & 0xff) / 255f;

                        decl.fogColor = rgb;
                    } else
                        Stellurgy.logger.warn("Invalid number of floats specified for fog color (Required 3, comma sperated)"); //TODO: more detailed error msg
                } catch (NumberFormatException e) {
                    Stellurgy.logger.warn("Invalid fog color specified"); //TODO: more detailed error msg
                }
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_GAS)) {
                // A planet-level <gas> once listed what could be harvested here. What can be harvested
                // is now what the air holds, so this element would be silently meaningless; refused,
                // so an older file says what it lost instead of losing it quietly.
                throw new IllegalArgumentException("planet '" + decl.name + "' lists a <"
                        + ELEMENT_GAS + "> of its own; what can be harvested is what its air holds, so"
                        + " state the gas inside <" + ELEMENT_ATMOSPHERE + "> instead");
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_OCEANBLOCK)) {
                decl.oceanBlock = planetPropertyNode.getTextContent();
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_FILLERBLOCK)) {
                decl.fillerBlock = planetPropertyNode.getTextContent();
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_SKYCOLOR)) {
                String[] colors = planetPropertyNode.getTextContent().split(",");
                try {

                    if (colors.length >= 3) {
                        float[] rgb = new float[3];

                        for (int j = 0; j < 3; j++)
                            rgb[j] = Float.parseFloat(colors[j]);
                        decl.skyColor = rgb;

                    } else if (colors.length == 1) {
                        int cols = Integer.parseUnsignedInt(colors[0].substring(2), 16);
                        float[] rgb = new float[3];

                        rgb[0] = ((cols >>> 16) & 0xff) / 255f;
                        rgb[1] = ((cols >>> 8) & 0xff) / 255f;
                        rgb[2] = (cols & 0xff) / 255f;

                        decl.skyColor = rgb;
                    } else
                        Stellurgy.logger.warn("Invalid number of floats specified for sky color (Required 3, comma sperated)"); //TODO: more detailed error msg

                } catch (NumberFormatException e) {
                    Stellurgy.logger.warn("Invalid sky color specified"); //TODO: more detailed error msg
                }
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_HASOXYGEN)) {
                decl.oxygenated = Boolean.parseBoolean(planetPropertyNode.getTextContent());
                decl.totalStated = true;
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_ATMOSPHERE)) {
                if (decl.atmosphereNode != null || decl.airCopyOf != null) {
                    throw new IllegalArgumentException("planet '" + decl.name
                            + "' states <" + ELEMENT_ATMOSPHERE + "> twice");
                }
                Node copyOf = planetPropertyNode.getAttributes() == null ? null
                        : planetPropertyNode.getAttributes().getNamedItem(ATTR_COPY_OF);
                if (copyOf != null) {
                    String airCopyOf = copyOf.getNodeValue().trim();
                    if (airCopyOf.isEmpty() || hasElementChildren(planetPropertyNode)) {
                        throw new IllegalArgumentException("planet '" + decl.name + "': <"
                                + ELEMENT_ATMOSPHERE + " " + ATTR_COPY_OF + "> names one body and states"
                                + " no gases of its own");
                    }
                    decl.airCopyOf = airCopyOf;
                } else {
                    decl.atmosphereNode = planetPropertyNode;
                }
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_COLOR_OVERRIDE))
                decl.colorOverride = Boolean.parseBoolean(planetPropertyNode.getTextContent());
            else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_SKYOVERRIDE))
                decl.skyRenderOverride = Boolean.parseBoolean(planetPropertyNode.getTextContent());
            else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_RAIN_START_LENGTH))
                decl.rainStartLength = planetPropertyNode.getTextContent();
            // TODO Create default values for new fields
            else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_RAIN_PROLONGATION_LENGTH))
                decl.rainProlongationLength = planetPropertyNode.getTextContent();
            else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_THUNDER_START_LENGTH))
                decl.thunderStartLength = planetPropertyNode.getTextContent();
            else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_THUNDER_PROLONGATION_LENGTH))
                decl.thunderProlongationLength = planetPropertyNode.getTextContent();
            else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_RAIN_MARKER))
                decl.rainMarker = planetPropertyNode.getTextContent();
            else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_THUNDER_MARKER))
                decl.thunderMarker = planetPropertyNode.getTextContent();
            else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_ACIDIC_RAIN))
                decl.acidicRain = Boolean.parseBoolean(planetPropertyNode.getTextContent());
            else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_ATMDENSITY)) {

                try {
                    decl.statedDensity = Math.min(Math.max(Integer.parseInt(planetPropertyNode.getTextContent()), BodyPassport.MIN_ATM_PRESSURE), PlanetTypes.MAX_ATM_PRESSURE);
                    decl.totalStated = true;
                } catch (NumberFormatException e) {
                    Stellurgy.logger.warn("Invalid atmosphereDensity specified"); //TODO: more detailed error msg
                }
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_GRAVITY)) {

                try {
                    decl.gravityMultiplier = Math.min(Math.max(Integer.parseInt(planetPropertyNode.getTextContent()), BodyPassport.MIN_GRAVITY), BodyPassport.MAX_GRAVITY) / 100f;
                } catch (NumberFormatException e) {
                    Stellurgy.logger.warn("Invalid gravitationalMultiplier specified"); //TODO: more detailed error msg
                }
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_MASS)) {
                decl.mass = planetPropertyNode.getTextContent();
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_RADIUS)) {
                decl.radius = planetPropertyNode.getTextContent();
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_TIDALLY_LOCKED)) {
                decl.tidallyLocked = Boolean.parseBoolean(planetPropertyNode.getTextContent());
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_METALLICITY)) {
                decl.metallicity = planetPropertyNode.getTextContent();
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_DISTANCE)) {

                try {
                    decl.orbitalDist = Math.max(Long.parseLong(planetPropertyNode.getTextContent()), BodyPassport.MIN_DISTANCE);
                } catch (NumberFormatException e) {
                    Stellurgy.logger.warn("Invalid orbitalDist specified"); //TODO: more detailed error msg
                }
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_BASEORBITTHETA)) {

                try {
                    // Fractional degrees accepted, so the angle survives a save/load round-trip; a
                    // whole-degree file from an older world parses to exactly the same value.
                    decl.baseOrbitTheta = Math.toRadians(
                            Double.parseDouble(planetPropertyNode.getTextContent()) % 360d);
                } catch (NumberFormatException e) {
                    Stellurgy.logger.warn("Invalid orbitalTheta specified"); //TODO: more detailed error msg
                }
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_RETROGRADE)) {
                String text = planetPropertyNode.getTextContent();
                if (text != null && text.equalsIgnoreCase("true"))
                    decl.retrograde = true;
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_PERIOD)) {
                try {
                    decl.rotationalPeriod = Integer.parseInt(planetPropertyNode.getTextContent());
                } catch (NumberFormatException e) {
                    Stellurgy.logger.warn("Invalid rotational period specified"); //TODO: more detailed error msg
                }
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_SEALEVEL)) {
                try {
                    decl.seaLevel = Integer.parseInt(planetPropertyNode.getTextContent());
                } catch (NumberFormatException e) {
                    Stellurgy.logger.warn("Invalid sealeve specified"); //TODO: more detailed error msg
                }
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_ORBIT_HEIGHT)) {
                decl.orbitHeight = planetPropertyNode.getTextContent();
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_RIVER_OVERRIDE))
                decl.hasRivers = Boolean.parseBoolean(planetPropertyNode.getTextContent());
            else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_BIOMEIDS)) {
                decl.biomeIds = planetPropertyNode.getTextContent();
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_CRATER_BIOMEIDS)) {
                decl.craterBiomeWeights = planetPropertyNode.getTextContent();
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_SPAWNABLE)) {
                int weight = 100;
                int groupMin = 1, groupMax = 1;
                String nbtString = "";
                Node weightNode = planetPropertyNode.getAttributes().getNamedItem(ATTR_WEIGHT);
                Node groupMinNode = planetPropertyNode.getAttributes().getNamedItem(ATTR_GROUPMIN);
                Node groupMaxNode = planetPropertyNode.getAttributes().getNamedItem(ATTR_GROUPMAX);
                Node nbtNode = planetPropertyNode.getAttributes().getNamedItem(ATTR_NBT);

                //Get spawn properties
                if (weightNode != null) {
                    try {
                        weight = Integer.parseInt(weightNode.getTextContent());
                        weight = Math.max(1, weight);
                    } catch (NumberFormatException ignored) {
                    }
                }
                if (groupMinNode != null) {
                    try {
                        groupMin = Integer.parseInt(groupMinNode.getTextContent());
                        groupMin = Math.max(1, groupMin);
                    } catch (NumberFormatException ignored) {
                    }
                }
                if (groupMaxNode != null) {
                    try {
                        groupMax = Integer.parseInt(groupMaxNode.getTextContent());
                        groupMax = Math.max(1, groupMax);
                    } catch (NumberFormatException ignored) {
                    }
                }

                if (nbtNode != null) {
                    nbtString = nbtNode.getTextContent();
                }

                if (groupMax < groupMin) {
                    groupMax = groupMin;
                }

                decl.spawnables.add(new PlanetDeclaration.Spawnable(
                        weight, groupMin, groupMax, nbtString, planetPropertyNode.getTextContent()));
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_ARTIFACT)) {
                decl.artifacts.add(planetPropertyNode.getTextContent());
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_PLANET)) {
                decl.children.add(parsePlanet(planetPropertyNode));
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_PHI)) {
                try {
                    decl.orbitalPhiDeg = Double.parseDouble(planetPropertyNode.getTextContent()) % 360d;
                } catch (NumberFormatException e) {
                    Stellurgy.logger.warn("Invalid orbitalPhi specified"); //TODO: more detailed error msg
                }
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_OREGEN)) {
                decl.oreGenNode = planetPropertyNode;
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_LASER_DRILL_ORES) && !decl.gasGiant) {
                decl.laserDrillOresRaw = planetPropertyNode.getTextContent();
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_GEODE_ORES)) {
                decl.geodeOresRaw = planetPropertyNode.getTextContent();
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_CRATER_ORES)) {
                decl.craterOresRaw = planetPropertyNode.getTextContent();
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_GENTYPE)) {
                try {
                    decl.genType = Integer.parseInt(planetPropertyNode.getTextContent());
                } catch (NumberFormatException e) {
                    Stellurgy.logger.warn("Invalid generator type specified"); //TODO: more detailed error msg
                }
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_TERRAIN_SOURCE)) {
                decl.terrainSource = planetPropertyNode.getTextContent().trim();
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_TERRAIN_WORLDTYPE)) {
                decl.terrainWorldType = planetPropertyNode.getTextContent().trim();
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_TERRAIN_TEMPLATE)) {
                decl.terrainTemplate = planetPropertyNode.getTextContent().trim();
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_TERRAIN_GENERATOR_OPTIONS)) {
                // NOT trimmed: a generator settings string is opaque to us and may be whitespace-significant.
                decl.terrainGeneratorOptions = planetPropertyNode.getTextContent();
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_HASRINGS))
                decl.hasRings = Boolean.parseBoolean(planetPropertyNode.getTextContent());
            else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_CAN_DECORATE))
                decl.canDecorate = Boolean.parseBoolean(planetPropertyNode.getTextContent());
            else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_RING_ANGLE)) {
                decl.ringAngle = planetPropertyNode.getTextContent();
            }
            else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_RINGCOLOR)) {
                String[] colors = planetPropertyNode.getTextContent().split(",");
                try {

                    if (colors.length >= 3) {
                        float[] rgb = new float[3];

                        for (int j = 0; j < 3; j++)
                            rgb[j] = Float.parseFloat(colors[j]);
                        decl.ringColor = rgb;

                    } else if (colors.length == 1) {
                        int cols = Integer.parseUnsignedInt(colors[0].substring(2), 16);
                        float[] rgb = new float[3];

                        rgb[0] = ((cols >>> 16) & 0xff) / 255f;
                        rgb[1] = ((cols >>> 8) & 0xff) / 255f;
                        rgb[2] = (cols & 0xff) / 255f;

                        decl.ringColor = rgb;
                    } else
                        Stellurgy.logger.warn("Invalid number of floats specified for ring color (Required 3, comma sperated)"); //TODO: more detailed error msg

                } catch (NumberFormatException e) {
                    Stellurgy.logger.warn("Invalid sky color specified"); //TODO: more detailed error msg
                }
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_GASGIANT)) {
                String text = planetPropertyNode.getTextContent();
                if (text != null && text.equalsIgnoreCase("true"))
                    decl.gasGiant = true;
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_ISKNOWN)) {
                String text = planetPropertyNode.getTextContent();
                if (text != null && text.equalsIgnoreCase("true")) {
                    decl.isKnown = true;
                }
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(GENERATECRATERS)) {
                String text = planetPropertyNode.getTextContent();
                if (text != null && !text.isEmpty()) {
                    decl.generateCraters = text.equalsIgnoreCase("true");
                }
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_CRATER_MULTIPLIER)) {
                try {
                    decl.craterMultiplier = Float.parseFloat(planetPropertyNode.getTextContent());
                } catch (NumberFormatException e) {
                    Stellurgy.logger.warn("Invalid crater multiplier specified, must be a number");
                }
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_VOLCANO_MULTIPLIER)) {
                try {
                    decl.volcanoMultiplier = Float.parseFloat(planetPropertyNode.getTextContent());
                } catch (NumberFormatException e) {
                    Stellurgy.logger.warn("Invalid volcano multiplier specified, must be a number");
                }
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(ELEMENT_GEODE_MULTIPLIER)) {
                try {
                    decl.geodeMultiplier = Float.parseFloat(planetPropertyNode.getTextContent());
                } catch (NumberFormatException e) {
                    Stellurgy.logger.warn("Invalid geode multiplier specified, must be a number");
                }
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(GENERATEGEODES)) {
                String text = planetPropertyNode.getTextContent();
                if (text != null && !text.isEmpty()) {
                    decl.generateGeodes = text.equalsIgnoreCase("true");
                }
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(GENERATEVOLCANOS)) {
                String text = planetPropertyNode.getTextContent();
                if (text != null && !text.isEmpty()) {
                    decl.generateVolcanos = text.equalsIgnoreCase("true");
                }
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(GENERATESTRUCTURES)) {
                String text = planetPropertyNode.getTextContent();
                if (text != null && !text.isEmpty()) {
                    decl.generateStructures = text.equalsIgnoreCase("true");
                }
            } else if (planetPropertyNode.getNodeName().equalsIgnoreCase(GENERATECAVES)) {
                String text = planetPropertyNode.getTextContent();
                if (text != null && !text.isEmpty()) {
                    decl.generateCaves = text.equalsIgnoreCase("true");
                }
            }


            planetPropertyNode = planetPropertyNode.getNextSibling();
        }
        return decl;
    }
}
