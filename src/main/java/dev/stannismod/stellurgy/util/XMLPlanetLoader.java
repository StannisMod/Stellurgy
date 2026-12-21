package dev.stannismod.stellurgy.util;

import dev.stannismod.stellurgy.Stellurgy;
import dev.stannismod.stellurgy.api.StellurgyConfiguration;
import dev.stannismod.stellurgy.api.dimension.IDimensionProperties;
import dev.stannismod.stellurgy.api.dimension.solar.IGalaxy;
import dev.stannismod.stellurgy.api.dimension.solar.StellarBody;
import dev.stannismod.stellurgy.atmosphere.AirState;
import dev.stannismod.stellurgy.dimension.DimensionManager;
import dev.stannismod.stellurgy.dimension.DimensionProperties;
import dev.stannismod.stellurgy.dimension.TerrainSource;
import dev.stannismod.stellurgy.space.GalacticCoord;
import dev.stannismod.stellurgy.universe.*;
import net.minecraft.block.Block;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTException;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.biome.Biome;
import net.minecraftforge.common.BiomeManager.BiomeEntry;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.common.registry.EntityRegistry;
import net.minecraftforge.oredict.OreDictionary;
import org.w3c.dom.*;
import org.xml.sax.SAXException;

import javax.annotation.Nonnull;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.transform.*;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.Collectors;

import static dev.stannismod.stellurgy.util.PlanetFileFormat.*;

public class XMLPlanetLoader {


    NodeList currentList;
    private Document doc;
    private int currentNodeIndex;
    private int starId;
    private int offset;
    /**
     * Bodies whose air is a copy of another body's, resolved once the whole file has been read: the
     * body named may come later in the file, or be another copy. Filled and drained by one
     * {@link #readAllPlanets(DimensionManager)}.
     */
    private final List<PlanetFileFormat.AtmosphereCopy> atmosphereCopies = new ArrayList<>();

    /**
     * Every dimension id this parse may not hand to a body that states none: each id a {@code <planet>}
     * of the file states, collected before any body is read, and each id already given out in this
     * parse. Without the first half the allocator, which asks only what is REGISTERED, cannot see an id
     * written further down the file — nothing in it is registered until the whole file has been read.
     */
    private final Set<Integer> claimedDims = new HashSet<>();

    private HashMap<StellarBody, Integer> maxPlanetNumber = new HashMap<>();
    private HashMap<StellarBody, Integer> maxGasPlanetNumber = new HashMap<>();

    public XMLPlanetLoader() {
        doc = null;
        currentNodeIndex = -1;
        starId = 0;
    }

    /**
     * Resolve a system's authored galactic coordinate from the live universe registry, or {@code null} when
     * no server/registry is reachable (so a no-server unit-test export simply omits the attribute).
     */
    /**
     * How this star's address is written back.
     *
     * <p>In the language it was DECLARED in, when it was declared: a galaxy-local anchor writes its
     * galaxy and its offset, and would otherwise be written as the absolute cell it resolved to and
     * then read back on the next load as an offset from that same galaxy — shifted twice, and further
     * every save. A star that was never declared writes the absolute cell it was given, which is what
     * it has.</p>
     */
    private static GalacticAnchor anchorForWrite(int starId) {
        MinecraftServer server;
        try {
            server = FMLCommonHandler.instance().getMinecraftServerInstance();
        } catch (Exception e) {
            // No live server context (e.g. a headless test export where the sided delegate is unset) —
            // omit the attribute rather than fail the whole XML write.
            return null;
        }
        if (server == null) {
            return null;
        }
        UniverseRegistry registry = UniverseRegistry.get(server);
        if (registry == null) {
            return null;
        }
        GalacticAnchor declared = registry.declaredAnchorFor(starId);
        if (declared != null) {
            return declared;
        }
        GalacticCoord placed = registry.coordForSystem(starId).orElse(null);
        return placed == null ? null : GalacticAnchor.inHome(placed);
    }

    /**
     * Apply an authored biome palette — the {@code <biomeIds>} format — to a planet.
     *
     * <p>Public and shared because a planet TYPE declares its palette in exactly the same language a
     * planet does, and a realized procedural world has to mean by it precisely what an authored world
     * means. Two parsers for one format is two chances for a pack's entry to work in one place and be
     * ignored in the other.</p>
     *
     * <p>Format: comma-separated entries of {@code biome} or {@code biome;weight}, where {@code biome}
     * is a registry name (preferred) or a raw numeric id (legacy, and modset-dependent). A malformed
     * entry is warned about and skipped; it never aborts the rest of the list.</p>
     */
    public static void applyBiomeList(DimensionProperties properties, String authoredList) {
        if (properties == null || authoredList == null || authoredList.trim().isEmpty()) {
            return;
        }
        for (String s : authoredList.split(",")) {
            if (s.trim().isEmpty()) {
                continue;
            }
            int biomeWeight = 30;
            String[] weightSplit = s.trim().split(";");

            //Try to get a weight out of the semicolon separator
            if (weightSplit.length > 1) {
                try {
                    biomeWeight = Integer.parseInt(weightSplit[1].trim());
                    if (biomeWeight == 0) {
                        Stellurgy.logger.warn("Weight cannot be 0! Setting weight to default");
                        biomeWeight = 30;
                    }
                } catch (NumberFormatException e) {
                    biomeWeight = 30;
                    Stellurgy.logger.warn(weightSplit[1] + " is not a valid biome weight");
                }
            }

            //Check whether we have numeric IDs (bad!) or RL ids
            ResourceLocation location = new ResourceLocation(weightSplit[0]);
            if (Biome.REGISTRY.containsKey(location)) {
                Biome biome = Biome.REGISTRY.getObject(location);
                if (biome == null)
                    Stellurgy.logger.warn("Error adding " + weightSplit[0]); //TODO: more detailed error msg
                else
                    properties.addBiomeWeighted(biome, biomeWeight);
            } else {
                try {
                    int biome = Integer.parseInt(weightSplit[0]);

                    if (!properties.addBiome(biome))
                        Stellurgy.logger.warn(weightSplit[0] + " is not a valid biome id"); //TODO: more detailed error msg
                } catch (NumberFormatException e) {
                    Stellurgy.logger.warn(weightSplit[0] + " is not a valid biome id or name"); //TODO: more detailed error msg
                }
            }
        }
    }

    /**
     * @param galaxyGen the {@code <galaxyGen>} configuration in force, written back so a re-read
     *                  round-trips it; {@code null} for a universe of authored anchors only
     */
    public static String writeXML(IGalaxy galaxy, dev.stannismod.stellurgy.universe.GalaxyGenConfig galaxyGen) {

        Document doc;
        DocumentBuilder docBuilder;
        try {
            docBuilder = DocumentBuilderFactory.newInstance().newDocumentBuilder();
        } catch (ParserConfigurationException e) {
            return "";
        }
        doc = docBuilder.newDocument();
        Element galaxyElement = doc.createElement(ELEMENT_GALAXY);
        doc.appendChild(galaxyElement);
        galaxyElement.appendChild(doc.createComment(AUTHORING_NOTICE));

        Collection<StellarBody> stars = galaxy.getStars();

        for (StellarBody star : stars) {
            Element nodeStar = doc.createElement(ELEMENT_STAR);
            nodeStar.setAttribute(ATTR_BLACKHOLE, Boolean.toString(star.isBlackHole()));
            nodeStar.setAttribute(ATTR_BLACKHOLE_DISK_ANGLE, Float.toString(star.diskAngle));
            nodeStar.setAttribute(ATTR_NAME, star.getName());
            nodeStar.setAttribute(ATTR_TEMP, Integer.toString(star.getTemperature()));
            nodeStar.setAttribute(ATTR_X, Integer.toString(star.getPosX()));
            nodeStar.setAttribute(ATTR_Y, Integer.toString(star.getPosZ()));
            GalacticAnchor starAnchor = anchorForWrite(star.getId());
            if (starAnchor != null) {
                nodeStar.setAttribute(ATTR_GALACTIC_COORD,
                        CellAttribution.formatAnchor(starAnchor.local()));
                if (!starAnchor.galaxy().isHome()) {
                    nodeStar.setAttribute(ATTR_GALAXY, starAnchor.galaxy().toString());
                }
            }
            nodeStar.setAttribute(ATTR_SIZE, Float.toString(star.getSize()));
            // How many bodies this system's retinue may hold. This was the literal "0" for both
            // attributes from 2024-02-02 until 2026-08-21, and harmless for all of that time because
            // nothing read the number back out of a SAVED world: the old model spent the count at
            // world creation, registering its random planets as real dimensions that were then written
            // out as <planet> elements like any other. The procedural universe reads it instead —
            // `UniverseRegistry.withDerivedRetinue` returns the authored list untouched when the count
            // is zero — so from the moment that landed, every reload wrote every system's content down
            // to whatever was explicitly authored, and a player who had seen a full system saw a star
            // and a home planet.
            //
            // The planets/gas-giants SPLIT is collapsed into the first attribute on purpose: both of
            // its readers add the two together and neither asks for one alone, so carrying the total
            // round-trips exactly what anybody consumes, while inventing a split here would state a
            // composition the star does not hold.
            nodeStar.setAttribute(ATTR_NUMPLANETS, Integer.toString(star.getMaxRetinueBodies()));
            nodeStar.setAttribute(ATTR_NUMGASPLANETS, "0");

            for (StellarBody star2 : star.getSubStars()) {
                Element nodeSubStar = doc.createElement(ELEMENT_STAR);

                nodeSubStar.setAttribute(ATTR_BLACKHOLE, Boolean.toString(star2.isBlackHole()));
                nodeSubStar.setAttribute(ATTR_BLACKHOLE_DISK_ANGLE, Float.toString(star2.diskAngle));
                nodeSubStar.setAttribute(ATTR_TEMP, Integer.toString(star2.getTemperature()));
                nodeSubStar.setAttribute(ATTR_SIZE, Float.toString(star2.getSize()));
                nodeSubStar.setAttribute(ATTR_COMPANION_ORBIT, Long.toString(star2.getOrbitalDistance()));
                nodeSubStar.setAttribute(ATTR_COMPANION_THETA,
                        Double.toString(Math.toDegrees(star2.getBaseTheta())));
                nodeStar.appendChild(nodeSubStar);
            }

            for (IDimensionProperties properties : star.getPlanets()) {
                if (!properties.isMoon())
                    nodeStar.appendChild(writePlanet(doc, (DimensionProperties) properties));
            }

            galaxyElement.appendChild(nodeStar);
        }

        // Emit the galaxy configuration so a re-read (resetFromXml) round-trips it — including a pack's
        // procedural="false", which would otherwise come back as the shipped procedural default.
        if (galaxyGen == null) {
            throw new IllegalArgumentException("a galaxy configuration is required to write planetDefs");
        }
        if (!galaxyGen.procedural) {
            Element off = doc.createElement(ELEMENT_GALAXYGEN);
            off.setAttribute(ATTR_PROCEDURAL, "false");
            galaxyElement.appendChild(off);
        } else {
            galaxyElement.appendChild(writeGalaxyGen(doc, galaxyGen));
            // The planet-type table travels with the generator, and only with it: an authored-anchors-only
            // world has nothing that draws a type, so writing the presets there would put a section into
            // the file that nothing reads.
            for (PlanetTypePreset preset : dev.stannismod.stellurgy.dimension.DimensionManager.getInstance().getPlanetTypes().presets()) {
                galaxyElement.appendChild(writePlanetType(doc, preset));
            }
        }

        TransformerFactory transformerFactory = TransformerFactory.newInstance();
        Transformer transformer;
        try {
            transformer = transformerFactory.newTransformer();
        } catch (TransformerConfigurationException e) {
            return "";
        }

        transformer.setOutputProperty(OutputKeys.INDENT, "yes");
        transformer.setOutputProperty(OutputKeys.ENCODING, StandardCharsets.UTF_8.name());
        transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "no");
        transformer.setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "4");

        DOMSource source = new DOMSource(doc);
        ByteArrayOutputStream stream = new ByteArrayOutputStream();
        StreamResult result = new StreamResult(stream);

        try {
            transformer.transform(source, result);
        } catch (TransformerException e) {
            e.printStackTrace();
            return "";
        }

        return new String(stream.toByteArray(), StandardCharsets.UTF_8);
    }

    private static Node writePlanet(Document doc, DimensionProperties properties) {
        Element nodePlanet = doc.createElement(ELEMENT_PLANET);
        nodePlanet.setAttribute(ATTR_NAME, properties.getName());
        nodePlanet.setAttribute(ATTR_DIMID, Integer.toString(properties.getId()));
        if (!properties.isNativeDimension)
            nodePlanet.setAttribute(ATTR_NATIVEDIM, "");
        if (!properties.customIcon.isEmpty())
            nodePlanet.setAttribute(ATTR_ICON, properties.customIcon);

        nodePlanet.appendChild(createTextNode(doc, ELEMENT_ISKNOWN, Boolean.toString(dev.stannismod.stellurgy.dimension.DimensionManager.getInstance().getInitiallyKnownPlanets().contains(properties.getId()))));

        if (properties.hasRings) {
            nodePlanet.appendChild(createTextNode(doc, ELEMENT_HASRINGS, "true"));
            nodePlanet.appendChild(createTextNode(doc, ELEMENT_RING_ANGLE, properties.ringAngle));
            nodePlanet.appendChild(createTextNode(doc, ELEMENT_RINGCOLOR, properties.ringColor[0] + "," + properties.ringColor[1] + "," + properties.ringColor[2]));
        }

        if (!properties.hasOxygen())
            nodePlanet.appendChild(createTextNode(doc, ELEMENT_HASOXYGEN, "false"));
        if (properties.colorOverride)
            nodePlanet.appendChild(createTextNode(doc, ELEMENT_COLOR_OVERRIDE, "true"));
        if (properties.skyRenderOverride)
            nodePlanet.appendChild(createTextNode(doc, ELEMENT_SKYOVERRIDE, "true"));


        if (properties.hasRivers)
            nodePlanet.appendChild(createTextNode(doc, ELEMENT_RIVER_OVERRIDE, "true"));

        if (properties.isGasGiant())
            nodePlanet.appendChild(createTextNode(doc, ELEMENT_GASGIANT, "true"));

        nodePlanet.appendChild(createTextNode(doc, ELEMENT_FOGCOLOR, properties.fogColor[0] + "," + properties.fogColor[1] + "," + properties.fogColor[2]));
        nodePlanet.appendChild(createTextNode(doc, ELEMENT_SKYCOLOR, properties.skyColor[0] + "," + properties.skyColor[1] + "," + properties.skyColor[2]));
        nodePlanet.appendChild(createTextNode(doc, ELEMENT_GRAVITY, (int) (properties.getGravitationalMultiplier() * 100f)));
        // Written only when the planet HAS them: a zero would be refused on reading back exactly as an
        // absent element is, and absence says plainly what was missing.
        if (properties.hasBulkProperties()) {
            nodePlanet.appendChild(createTextNode(doc, ELEMENT_MASS, Double.toString(properties.getMass())));
            nodePlanet.appendChild(createTextNode(doc, ELEMENT_RADIUS, Double.toString(properties.getRadius())));
        }
        if (properties.isTidallyLocked()) {
            nodePlanet.appendChild(createTextNode(doc, ELEMENT_TIDALLY_LOCKED, "true"));
        }
        if (properties.getMetallicity() != 1d) {
            nodePlanet.appendChild(createTextNode(doc, ELEMENT_METALLICITY,
                    Double.toString(properties.getMetallicity())));
        }
        nodePlanet.appendChild(createTextNode(doc, ELEMENT_DISTANCE, properties.getOrbitalDist()));
        // Written as fractional degrees, not truncated to whole ones: these two angles are the only
        // authored inputs a body's durable CELL NAME is derived from, and one degree at a large
        // orbital radius is more than a cell across. A whole-degree round-trip could therefore rename
        // a body on a reload. Integer-valued files parse unchanged.
        nodePlanet.appendChild(createTextNode(doc, ELEMENT_BASEORBITTHETA, Math.toDegrees(properties.getBaseOrbitTheta())));
        nodePlanet.appendChild(createTextNode(doc, ELEMENT_PHI, properties.getOrbitalPhi()));
        nodePlanet.appendChild(createTextNode(doc, ELEMENT_RETROGRADE, properties.isRetrograde()));
        nodePlanet.appendChild(createTextNode(doc, AVG_TEMPERATURE, properties.getAverageTemp()));
        nodePlanet.appendChild(createTextNode(doc, ELEMENT_PERIOD, properties.getRotationalPeriod()));
        nodePlanet.appendChild(createTextNode(doc, ELEMENT_ATMDENSITY, properties.getAtmosphereDensity()));
        // Custom weather properties
        nodePlanet.appendChild(createTextNode(doc, ELEMENT_RAIN_START_LENGTH, properties.getRainStartLength()));
        nodePlanet.appendChild(createTextNode(doc, ELEMENT_RAIN_PROLONGATION_LENGTH, properties.getRainProlongationLength()));
        nodePlanet.appendChild(createTextNode(doc, ELEMENT_THUNDER_START_LENGTH, properties.getThunderStartLength()));
        nodePlanet.appendChild(createTextNode(doc, ELEMENT_THUNDER_PROLONGATION_LENGTH, properties.getThunderProlongationLength()));
        nodePlanet.appendChild(createTextNode(doc, ELEMENT_RAIN_MARKER, properties.getRainMarker()));
        nodePlanet.appendChild(createTextNode(doc, ELEMENT_THUNDER_MARKER, properties.getThunderMarker()));
        nodePlanet.appendChild(createTextNode(doc, ELEMENT_ACIDIC_RAIN, properties.isAcidicRain()));

        nodePlanet.appendChild(createTextNode(doc, GENERATECRATERS, properties.canGenerateCraters()));
        nodePlanet.appendChild(createTextNode(doc, GENERATECAVES, properties.canGenerateCaves()));
        nodePlanet.appendChild(createTextNode(doc, GENERATEVOLCANOS, properties.canGenerateVolcanos()));
        nodePlanet.appendChild(createTextNode(doc, GENERATESTRUCTURES, properties.canGenerateStructures()));
        nodePlanet.appendChild(createTextNode(doc, GENERATEGEODES, properties.canGenerateGeodes()));


        if (properties.canGenerateCraters() && !(properties.getCraterMultiplier() == 1))
            nodePlanet.appendChild(createTextNode(doc, ELEMENT_CRATER_MULTIPLIER, properties.getCraterMultiplier()));

        if (properties.canGenerateVolcanos() && !(properties.getVolcanoMultiplier() == 1))
            nodePlanet.appendChild(createTextNode(doc, ELEMENT_VOLCANO_MULTIPLIER, properties.getVolcanoMultiplier()));

        if (properties.canGenerateGeodes() && !(properties.getGeodeMultiplier() == 1))
            nodePlanet.appendChild(createTextNode(doc, ELEMENT_GEODE_MULTIPLIER, properties.getGeodeMultiplier()));

        nodePlanet.appendChild(createTextNode(doc, ELEMENT_SEALEVEL, properties.getSeaLevel()));

        // Emit only when overridden so a default planet's XML is unchanged (terrain-source pattern).
        if (properties.hasCustomOrbitHeight())
            nodePlanet.appendChild(createTextNode(doc, ELEMENT_ORBIT_HEIGHT, properties.orbitLine().getAsInt()));

//        nodePlanet.appendChild(createTextNode(doc, ELEMENT_TARGETSEALEVEL, properties.getTargetSeaLevel()));

        if (properties.getGenType() != 0)
            nodePlanet.appendChild(createTextNode(doc, ELEMENT_GENTYPE, properties.getGenType()));

        // Emit terrain-source elements only when non-default so a NATIVE planet's XML is unchanged.
        if (properties.getTerrainSource() != TerrainSource.NATIVE)
            nodePlanet.appendChild(createTextNode(doc, ELEMENT_TERRAIN_SOURCE, properties.getTerrainSource().name()));
        if (!properties.getTerrainWorldType().isEmpty())
            nodePlanet.appendChild(createTextNode(doc, ELEMENT_TERRAIN_WORLDTYPE, properties.getTerrainWorldType()));
        if (!properties.getTerrainTemplate().isEmpty())
            nodePlanet.appendChild(createTextNode(doc, ELEMENT_TERRAIN_TEMPLATE, properties.getTerrainTemplate()));
        if (!properties.getTerrainGeneratorOptions().isEmpty())
            nodePlanet.appendChild(createTextNode(doc, ELEMENT_TERRAIN_GENERATOR_OPTIONS, properties.getTerrainGeneratorOptions()));

        if (properties.oreProperties != null) {
            nodePlanet.appendChild(XMLOreLoader.writeOreEntryXML(doc, properties.oreProperties));
        }
        if (properties.laserDrillOresRaw != null) {
            nodePlanet.appendChild(createTextNode(doc, ELEMENT_LASER_DRILL_ORES, properties.laserDrillOresRaw));
        }
        if (!properties.geodeOres.isEmpty()) {
            StringJoiner joiner = new StringJoiner(",");
            for (String ore : properties.geodeOres) {
                joiner.add(ore);
            }
            nodePlanet.appendChild(createTextNode(doc, ELEMENT_GEODE_ORES, joiner.toString()));
        }
        if (!properties.craterOres.isEmpty()) {
            StringJoiner joiner = new StringJoiner(",");
            for (String ore : properties.craterOres) {
                joiner.add(ore);
            }
            nodePlanet.appendChild(createTextNode(doc, ELEMENT_CRATER_ORES, joiner.toString()));
        }

        if (properties.isDecorationOverridden())
            nodePlanet.appendChild(createTextNode(doc, ELEMENT_CAN_DECORATE, properties.hasDecorators()));

        if (properties.isNativeDimension && !properties.isGasGiant()) {
            StringBuilder biomeIds = new StringBuilder();
            for (BiomeEntry biome : properties.getBiomes()) {
                try {
                    biomeIds.append(",").append(Biome.REGISTRY.getNameForObject(biome.biome).toString()).append(";").append(biome.itemWeight);//Biome.getIdForBiome(biome.biome);
                } catch (NullPointerException e) {
                    Stellurgy.logger.warn("Error saving biomes for world, biomes list saved may be incomplete.  World: " + properties.getId());
                }
            }
            if (biomeIds.length() > 0)
                biomeIds = new StringBuilder(biomeIds.substring(1));
            else
                Stellurgy.logger.warn("Dim " + properties.getId() + " has no biomes to save!");
            nodePlanet.appendChild(createTextNode(doc, ELEMENT_BIOMEIDS, biomeIds.toString()));
        }

        if (!properties.getCraterBiomeWeights().isEmpty() && !properties.isGasGiant()) {
            StringBuilder biomeIds = new StringBuilder();
            for (BiomeEntry biome : properties.getCraterBiomeWeights()) {
                try {
                    biomeIds.append(",").append(Biome.REGISTRY.getNameForObject(biome.biome).toString()).append(";").append(biome.itemWeight);//Biome.getIdForBiome(biome.biome);
                } catch (NullPointerException e) {
                    Stellurgy.logger.warn("Error saving biomes for world, crater biomes list saved may be incomplete.  World: " + properties.getId());
                }
            }
            biomeIds = new StringBuilder(biomeIds.substring(1));
            nodePlanet.appendChild(createTextNode(doc, ELEMENT_CRATER_BIOMEIDS, biomeIds.toString()));
        }

        for (ItemStack stack : properties.getRequiredArtifacts()) {
            nodePlanet.appendChild(createTextNode(doc, ELEMENT_ARTIFACT, stack.getItem().getRegistryName() + " " + stack.getItemDamage() + " " + stack.getCount()));
        }

        for (Integer properties2 : properties.getChildPlanets()) {
            nodePlanet.appendChild(writePlanet(doc, DimensionManager.getInstance().getDimensionProperties(properties2)));
        }

        if (properties.getOceanBlock() != null) {
            nodePlanet.appendChild(createTextNode(doc, ELEMENT_OCEANBLOCK, Block.REGISTRY.getNameForObject(properties.getOceanBlock().getBlock()).toString()));
        }

        if (properties.getStoneBlock() != null) {
            int meta = properties.getStoneBlock().getBlock().getMetaFromState(properties.getStoneBlock());
            if (meta != 0)
                nodePlanet.appendChild(createTextNode(doc, ELEMENT_FILLERBLOCK, Block.REGISTRY.getNameForObject(properties.getStoneBlock().getBlock()) + ":" + meta));
            else
                nodePlanet.appendChild(createTextNode(doc, ELEMENT_FILLERBLOCK, Block.REGISTRY.getNameForObject(properties.getStoneBlock().getBlock()).toString()));
        }

        for (SpawnListEntryNBT e : properties.getSpawnListEntries()) {
            String nbtString = e.getNBTString();
            if (!nbtString.isEmpty())
                nbtString = " nbt=\"" + nbtString.replaceAll("\"", "&quot;") + "\"";
            Element spawnable = doc.createElement(ELEMENT_SPAWNABLE);
            spawnable.setAttribute(ATTR_WEIGHT, Integer.toString(e.itemWeight));
            spawnable.setAttribute(ATTR_GROUPMIN, Integer.toString(e.minGroupCount));
            spawnable.setAttribute(ATTR_GROUPMAX, Integer.toString(e.maxGroupCount));
            spawnable.setAttribute(ATTR_NBT, nbtString.replaceAll("\"", "&quot;"));

            spawnable.appendChild(doc.createTextNode(EntityRegistry.getEntry(e.entityClass).getRegistryName().toString()));

            nodePlanet.appendChild(spawnable);
        }

        return nodePlanet;
    }

    @Nonnull
    public static ItemStack getStack(String text) {
        String[] splitStr = text.split(" ");
        int meta = 0;
        int size = 1;
        //format: "name meta size"
        if (splitStr.length > 1) {
            try {
                meta = Integer.parseInt(splitStr[1]);
            } catch (NumberFormatException ignored) {
            }

            if (splitStr.length > 2) {
                try {
                    size = Integer.parseInt(splitStr[2]);
                } catch (NumberFormatException ignored) {
                }
            }
        }

        ItemStack stack = ItemStack.EMPTY;
        Block block = Block.getBlockFromName(splitStr[0]);
        if (block == null) {
            Item item = Item.getByNameOrId(splitStr[0]);
            if (item != null)
                stack = new ItemStack(item, size, meta);
        } else
            stack = new ItemStack(block, size, meta);

        return stack;
    }

    public boolean loadFile(File xmlFile) throws IOException {
        DocumentBuilder docBuilder;
        doc = null;
        try {
            docBuilder = DocumentBuilderFactory.newInstance().newDocumentBuilder();
        } catch (ParserConfigurationException e) {
            return false;
        }

        try {
            doc = docBuilder.parse(xmlFile);
        } catch (SAXException e) {
            e.printStackTrace();
            return false;
        }
        return true;
    }

    public boolean isValid() {
        return doc != null;
    }

    public int getMaxNumPlanets(StellarBody body) {
        if (!maxPlanetNumber.containsKey(body)) {
            Stellurgy.logger.warn("Star ID " + body.getId() + " has no entry for numPlanets");
            return 0;
        }
        return maxPlanetNumber.get(body);
    }

    public int getMaxNumGasGiants(StellarBody body) {
        if (!maxGasPlanetNumber.containsKey(body)) {
            Stellurgy.logger.warn("Star ID " + body.getId() + " has no entry for numGasGiants");
            return 0;
        }
        return maxGasPlanetNumber.get(body);
    }

    /**
     * Every id a {@code <planet>} below {@code node} states, at any depth — a moon's included, and an
     * element of any letter case, since the reader matches {@code planet} without regard to case. A
     * value that is not an integer reserves nothing: its body is dropped when it is read.
     */
    private void claimStatedDims(Node node) {
        NodeList children = node.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() != Node.ELEMENT_NODE) {
                continue;
            }
            if (ELEMENT_PLANET.equalsIgnoreCase(child.getNodeName()) && statesADimId(child)) {
                try {
                    claimedDims.add(Integer.parseInt(attr(child, ATTR_DIMID)));
                } catch (NumberFormatException notAnId) {
                    // reserves nothing — applyPlanet warns and drops this body
                }
            }
            claimStatedDims(child);
        }
    }

    /**
     * The lowest id from the parse's cursor that nothing holds: not Forge, not the registry, not a
     * {@code DIMID} anywhere in the file, and not an id this parse already gave out. {@code
     * INVALID_PLANET} when the allocator's range is exhausted, as {@code getNextFreeDim} answers.
     */
    private int allocateUnstatedDim(DimensionManager into) {
        int id = into.getNextFreeDim(offset);
        while (id != dev.stannismod.stellurgy.api.Constants.INVALID_PLANET && claimedDims.contains(id)) {
            id = into.getNextFreeDim(id + 1);
        }
        if (id != dev.stannismod.stellurgy.api.Constants.INVALID_PLANET) {
            claimedDims.add(id);
        }
        return id;
    }

    /**
     * Build the bodies one parsed {@link PlanetDeclaration} declares, for one star of one galaxy:
     * the half of the old element walk that touches a world — ids allocated out of {@code into},
     * names resolved against the live registries, the greenhouse ceiling read from the
     * configuration in force. Reading the file is {@link PlanetFileFormat#parsePlanet}'s half.
     *
     * <p>Every refusal the element walk made is made here, at the points that keep its claims:
     * the unguarded weather and ring-angle parses still throw past this body's claimed id into the
     * per-planet guard of {@link #readAllPlanets}, the sizeless refusal still fires after a body's
     * moons are built, and the ids a dropped body burned stay burned, exactly as they did when one
     * walk did both halves. The initially-known marks are the one claim that does NOT survive a
     * refusal: the guard releases every mark the refused definition's subtree wrote, so no id is
     * left answering "known" with no body behind it.</p>
     *
     * @param markedKnownIds every initially-known id this definition's subtree INTRODUCES, filled
     *                       as the marks are written so the guard can release them on refusal
     */
    private List<DimensionProperties> applyPlanet(PlanetDeclaration decl, StellarBody star, DimensionManager into,
            List<Integer> markedKnownIds) {
        List<DimensionProperties> list = new ArrayList<>();

        // A body that states its id takes that id below; only a body that states none is given one.
        DimensionProperties properties = new DimensionProperties(decl.dimIdStated
                ? dev.stannismod.stellurgy.api.Constants.INVALID_PLANET : allocateUnstatedDim(into));
        list.add(properties);
        offset++;//Increment for dealing with child planets

        properties.setName(decl.name);

        if (decl.dimIdInvalid) {
            Stellurgy.logger.warn("Invalid DIMID specified for planet " + properties.getName()); //TODO: more detailed error msg
            list.remove(properties);
            offset--;
            return list;
        }
        if (decl.dimIdStated) {
            properties.setId(decl.dimId);
            //We're not using the offset so decrement to prepare for next planet
            offset--;
        }

        if (decl.notNativeDimension) {
            properties.isNativeDimension = false;
        }

        if (decl.customIcon != null) {
            properties.customIcon = decl.customIcon;
        }

        // What the file says about the air, held until every other fact is read: the composition is
        // realized from all of them at once. Unstated, a body is the sea-level oxygen world a
        // planetDefs entry has always meant by saying nothing.
        boolean oxygenated = decl.oxygenated;
        int statedDensity = decl.statedDensity;
        // ...or the air itself, stated whole or named as a copy. Either one excludes the two
        // elements above: a composition is the sum of its parts, so a total beside it is a second
        // answer to the same question.
        boolean totalStated = decl.totalStated;
        AirState statedAir = decl.atmosphereNode != null
                ? PlanetFileFormat.readComposition(decl.atmosphereNode, properties.getName()) : null;
        String airCopyOf = decl.airCopyOf;

        if (decl.fogColor != null) {
            properties.fogColor = decl.fogColor;
        }
        if (decl.skyColor != null) {
            properties.skyColor = decl.skyColor;
        }
        if (decl.ringColor != null) {
            properties.ringColor = decl.ringColor;
        }
        if (decl.hasRings != null) {
            properties.hasRings = decl.hasRings;
        }
        if (decl.ringAngle != null) {
            properties.ringAngle = Integer.parseInt(decl.ringAngle);
        }
        if (decl.colorOverride != null) {
            properties.colorOverride = decl.colorOverride;
        }
        if (decl.skyRenderOverride != null) {
            properties.skyRenderOverride = decl.skyRenderOverride;
        }
        if (decl.hasRivers != null) {
            properties.hasRivers = decl.hasRivers;
        }
        if (decl.rainStartLength != null) {
            properties.setRainStartLength(Integer.parseInt(decl.rainStartLength));
        }
        // TODO Create default values for new fields
        if (decl.rainProlongationLength != null) {
            properties.setRainProlongationLength(Integer.parseInt(decl.rainProlongationLength));
        }
        if (decl.thunderStartLength != null) {
            properties.setThunderStartLength(Integer.parseInt(decl.thunderStartLength));
        }
        if (decl.thunderProlongationLength != null) {
            properties.setThunderProlongationLength(Integer.parseInt(decl.thunderProlongationLength));
        }
        if (decl.rainMarker != null) {
            properties.setRainMarker(Integer.parseInt(decl.rainMarker));
        }
        if (decl.thunderMarker != null) {
            properties.setThunderMarker(Integer.parseInt(decl.thunderMarker));
        }
        if (decl.acidicRain != null) {
            properties.setAcidicRain(decl.acidicRain);
        }
        if (decl.gravityMultiplier != null) {
            properties.setGravitationalMultiplierUnauthored(decl.gravityMultiplier);
            // Stating a gravity makes it an OVERRIDE: a planet that also declares a mass and a
            // radius keeps the gravity its author wrote, so adding bulk properties to an
            // existing planet cannot change how it plays.
            properties.setGravityAuthored(true);
        }
        if (decl.mass != null) {
            try {
                properties.setBulk(Double.parseDouble(decl.mass),
                        properties.getRadius());
            } catch (NumberFormatException e) {
                Stellurgy.logger.warn("Invalid mass specified for dimension " + properties.getId());
            }
        }
        if (decl.radius != null) {
            try {
                properties.setBulk(properties.getMass(),
                        Double.parseDouble(decl.radius));
            } catch (NumberFormatException e) {
                Stellurgy.logger.warn("Invalid radius specified for dimension " + properties.getId());
            }
        }
        if (decl.tidallyLocked != null) {
            properties.setTidallyLocked(decl.tidallyLocked);
        }
        if (decl.metallicity != null) {
            try {
                properties.setMetallicity(Double.parseDouble(decl.metallicity));
            } catch (NumberFormatException e) {
                Stellurgy.logger.warn("Invalid metallicity specified for dimension "
                        + properties.getId());
            }
        }
        if (decl.orbitalDist != null) {
            properties.setParentOrbitalDistance(decl.orbitalDist);
        }
        if (decl.baseOrbitTheta != null) {
            properties.setBaseOrbitTheta(decl.baseOrbitTheta);
        }
        if (decl.orbitalPhiDeg != null) {
            properties.setOrbitalPhi(decl.orbitalPhiDeg);
        }
        if (decl.retrograde) {
            properties.setRetrograde(true);
        }
        if (decl.rotationalPeriod != null) {
            if (decl.rotationalPeriod > 0)
                properties.setRotationalPeriod(decl.rotationalPeriod);
            else
                Stellurgy.logger.warn("rotational Period must be greater than 0 for dimension " + properties.getId()); //TODO: more detailed error msg
        }
        if (decl.seaLevel != null) {
            properties.setSeaLevel(decl.seaLevel);
        }
        if (decl.orbitHeight != null) {
            try {
                properties.setOrbitHeight(Integer.parseInt(decl.orbitHeight));
            } catch (NumberFormatException e) {
                Stellurgy.logger.warn("Invalid orbitHeight specified for dimension "
                        + properties.getId() + "; its line stays the one its body's radius gives");
            }
        }
        if (decl.genType != null) {
            properties.setGenType(decl.genType);
        }
        if (decl.terrainSource != null) {
            properties.setTerrainSource(TerrainSource.byName(decl.terrainSource));
        }
        if (decl.terrainWorldType != null) {
            properties.setTerrainWorldType(decl.terrainWorldType);
        }
        if (decl.terrainTemplate != null) {
            properties.setTerrainTemplate(decl.terrainTemplate);
        }
        if (decl.terrainGeneratorOptions != null) {
            properties.setTerrainGeneratorOptions(decl.terrainGeneratorOptions);
        }
        if (decl.generateCraters != null) {
            properties.setGenerateCraters(decl.generateCraters);
        }
        if (decl.generateCaves != null) {
            properties.setGenerateCaves(decl.generateCaves);
        }
        if (decl.generateVolcanos != null) {
            properties.setGenerateVolcanos(decl.generateVolcanos);
        }
        if (decl.generateStructures != null) {
            properties.setGenerateStructures(decl.generateStructures);
        }
        if (decl.generateGeodes != null) {
            properties.setGenerateGeodes(decl.generateGeodes);
        }
        if (decl.craterMultiplier != null) {
            properties.setCraterMultiplier(decl.craterMultiplier);
        }
        if (decl.volcanoMultiplier != null) {
            properties.setVolcanoMultiplier(decl.volcanoMultiplier);
        }
        if (decl.geodeMultiplier != null) {
            properties.setGeodeMultiplier(decl.geodeMultiplier);
        }
        if (decl.canDecorate != null) {
            properties.setDecoratoration(decl.canDecorate);
        }
        if (decl.gasGiant) {
            properties.setGasGiant(true);
        }
        if (decl.oceanBlock != null) {
            String blockName = decl.oceanBlock;
            Block block = Block.REGISTRY.getObject(new ResourceLocation(blockName));

            if (block == Blocks.AIR)
                Stellurgy.logger.warn("Invalid ocean block: " + blockName); //TODO: more detailed error msg

            properties.setOceanBlock(block.getDefaultState());
        }
        if (decl.fillerBlock != null) {
            String blockName = decl.fillerBlock;
            String[] splitBlockName = blockName.split(":");

            if (splitBlockName.length < 2) {
                Stellurgy.logger.warn("Invalid resource location for fillerBlock: " + blockName);
            } else {
                Block block = Block.REGISTRY.getObject(new ResourceLocation(splitBlockName[0], splitBlockName[1]));
                int metaValue = 0;

                if (splitBlockName.length > 2) {
                    try {
                        metaValue = Integer.parseInt(splitBlockName[2]);
                    } catch (NumberFormatException e) {
                        Stellurgy.logger.warn("Invalid meta value location for fillerBlock: " + blockName + " using " + splitBlockName[2]);
                    }
                }

                if (block == Blocks.AIR)
                    Stellurgy.logger.warn("Invalid filler block: " + blockName); //TODO: more detailed error msg

                properties.setStoneBlock(block.getStateFromMeta(metaValue));
            }
        }
        if (decl.biomeIds != null) {
            applyBiomeList(properties, decl.biomeIds);
        }
        if (decl.craterBiomeWeights != null) {

            String[] biomeList = decl.craterBiomeWeights.split(",");
            for (String s : biomeList) {

                int biomeFrequency = 100;
                String[] frequencySplit = s.split(";");

                //Try to get a weight out of the semicolon separator
                if (frequencySplit.length > 1) {
                    try {
                        biomeFrequency = Integer.parseInt(frequencySplit[1]);
                    } catch (NumberFormatException e) {
                        biomeFrequency = 100;
                        Stellurgy.logger.warn(frequencySplit[1] + " is not a valid crater frequency");
                    }
                } else {
                    Stellurgy.logger.warn("Crater frequency term must exist for all biomes, setting frequency to default 100");
                }

                //Check whether we have numeric IDs (bad!) or RL ids
                ResourceLocation location = new ResourceLocation(frequencySplit[0]);
                if (Biome.REGISTRY.containsKey(location)) {
                    Biome biome = Biome.REGISTRY.getObject(location);
                    if (biome == null)
                        Stellurgy.logger.warn("Error adding " + frequencySplit[0] + ", biome is null");
                    else
                        properties.addCraterBiomeWeight(biome, biomeFrequency);
                } else {
                    Stellurgy.logger.warn("Error adding " + frequencySplit[0] + ", it is not a biome resource location");
                }
            }
        }
        if (decl.oreGenNode != null) {
            properties.oreProperties = XMLOreLoader.loadOre(decl.oreGenNode);
        }
        if (decl.laserDrillOresRaw != null) {

            properties.laserDrillOresRaw = decl.laserDrillOresRaw;

            String[] entries = properties.laserDrillOresRaw.split(",");
            for (String entry : entries) {

                String[] parts = entry.split(";");
                String oreName = parts[0].trim();

                if (OreDictionary.doesOreNameExist(oreName)) {
                    // doesOreNameExist returns true for any *reserved* ore name even
                    // when no items are registered under it (e.g. the providing mod
                    // isn't installed), so getOres can hand back an empty list.
                    List<ItemStack> ores = OreDictionary.getOres(oreName);
                    if (ores.isEmpty()) {
                        Stellurgy.logger.warn(oreName + " is a known ore dictionary name but has no "
                                + "registered items (providing mod not installed?); skipping laser drill ore entry");
                    } else {
                        ItemStack item = ores.get(0).copy();
                        if (parts.length > 1) {
                            try {
                                item.setCount(Integer.parseInt(parts[1].trim()));
                            } catch (NumberFormatException ignored) {
                            }
                        }
                        properties.laserDrillOres.add(item);
                    }
                } else if (Item.getByNameOrId(oreName) != null) {
                    int quantity = 1;
                    int damage = 0;
                    if (parts.length > 1) {
                        try {
                            quantity = Integer.parseInt(parts[1]);
                        } catch (NumberFormatException ignored) {
                        }
                        if (parts.length > 2) {
                            try {
                                damage = Integer.parseInt(parts[2]);
                            } catch (NumberFormatException ignored) {
                            }
                        }
                    }
                    properties.laserDrillOres.add(new ItemStack(Objects.requireNonNull(Item.getByNameOrId(oreName)), quantity, damage));
                } else {
                    Stellurgy.logger.warn(oreName + " is not a valid OreDictionary name or item ID");
                }
            }
        }
        if (decl.geodeOresRaw != null) {
            String[] entries = decl.geodeOresRaw.split(",");
            properties.geodeOres.addAll(Arrays.stream(entries)
                    .filter(e -> OreDictionary.doesOreNameExist(e.trim()))
                    .collect(Collectors.toSet())
            );
        }
        if (decl.craterOresRaw != null) {
            String[] entries = decl.craterOresRaw.split(",");
            properties.craterOres.addAll(Arrays.stream(entries)
                    .filter(e -> OreDictionary.doesOreNameExist(e.trim()))
                    .collect(Collectors.toSet())
            );
        }
        for (PlanetDeclaration.Spawnable spawnable : decl.spawnables) {
            Class clazz = EntityList.getClass(new ResourceLocation(spawnable.entity));

            //If not using string name maybe it's a class name?
            if (clazz == null) {
                try {
                    clazz = Class.forName(spawnable.entity);
                    if (!Entity.class.isAssignableFrom(clazz))
                        clazz = null;

                } catch (Exception e) {
                    //Fail silently
                }
            }

            if (clazz != null) {
                SpawnListEntryNBT entry = new SpawnListEntryNBT(clazz, spawnable.weight, spawnable.groupMin, spawnable.groupMax);
                if (!spawnable.nbt.isEmpty())
                    try {
                        entry.setNbt(spawnable.nbt);
                    } catch (DOMException e) {
                        Stellurgy.logger.fatal("===== Configuration Error!  Please check your save's planetDefs.xml config file =====\n"
                                + e.getLocalizedMessage()
                                + "\nThe following is not valid JSON:\n" + spawnable.nbt);
                    } catch (NBTException e) {
                        Stellurgy.logger.fatal("===== Configuration Error!  Please check your save's planetDefs.xml config file =====\n"
                                + e.getLocalizedMessage()
                                + "\nThe following is not valid NBT data:\n" + spawnable.nbt);
                    }

                properties.getSpawnListEntries().add(entry);
            } else
                Stellurgy.logger.warn("Cannot find " + spawnable.entity + " while registering entity for planet spawn");


        }
        for (String artifact : decl.artifacts) {
            ItemStack stack = XMLPlanetLoader.getStack(artifact);

            if (!stack.isEmpty())
                properties.getRequiredArtifacts().add(stack);
        }
        if (decl.isKnown) {
            // Recorded only when the mark is new: a body restating an id the galaxy already knows
            // (the overworld's 0, say) must not arm its own refusal to strip a mark that
            // pre-existed it — the refusal releases what THIS definition took, nothing else.
            if (into.getInitiallyKnownPlanets().add(properties.getId())) {
                markedKnownIds.add(properties.getId());
            }
        }
        for (PlanetDeclaration childDecl : decl.children) {
            List<DimensionProperties> childList = applyPlanet(childDecl, star, into, markedKnownIds);
            if (childList.size() > 0) {
                DimensionProperties child = childList.get(0); // First entry in the list is the child planet
                properties.addChildPlanet(child);
                list.addAll(childList);
            }
        }



        // Every body in this file states its bulk, whatever else it says: the air it keeps is decided
        // by its mass and size, and one rule for the whole file is simpler than a rule that depends on
        // which other elements happen to be present. Thrown, so the per-planet guard in
        // readAllPlanets names the star and skips this body rather than inventing a size for it.
        if ((statedAir != null || airCopyOf != null) && totalStated) {
            throw new IllegalArgumentException("planet '" + properties.getName() + "' states <"
                    + ELEMENT_ATMOSPHERE + "> beside <" + ELEMENT_ATMDENSITY + "> or <" + ELEMENT_HASOXYGEN
                    + ">; a stated composition is the whole answer, so state one or the other");
        }
        if (!properties.hasBulkProperties()) {
            throw new IllegalArgumentException("planet '" + properties.getName() + "' states no <"
                    + ELEMENT_MASS + "> and <" + ELEMENT_RADIUS + ">; every planetDefs body must state both,"
                    + " in Earth masses and Earth radii");
        }

        //Star may not be registered at this time, use ID version instead
        properties.setStar(star.getId(), into);

        // Set temperature. From the LOCAL star object, not through properties.getStar(): the star is
        // not in the catalogue yet (see the line above), so the lookup would come back null here and
        // the world would be born at the temperature of deep space. The albedo is the world's own, so
        // an authored planet and a derived one are warmed by the same law. The greenhouse term reads
        // the STATED total, as a derived world's does.
        if (statedAir != null) {
            properties.setAverageTemp(AstronomicalBodyHelper.getAverageTemperature(star,
                    properties.getSolarOrbitalDistance(), centiAtm(statedAir), properties.getAlbedo(),
                    StellurgyConfiguration.getCurrentConfig().planetGreenhouseCeilingAtm));
            properties.authorAtmosphere(statedAir);
        } else if (airCopyOf != null) {
            // Its air, and so its warmth, waits for the body it names: see resolveAtmosphereCopies.
            atmosphereCopies.add(new AtmosphereCopy(properties, star, airCopyOf));
        } else {
            properties.setAverageTemp(AstronomicalBodyHelper.getAverageTemperature(star,
                    properties.getSolarOrbitalDistance(), statedDensity, properties.getAlbedo(),
                    StellurgyConfiguration.getCurrentConfig().planetGreenhouseCeilingAtm));
            properties.realizeAtmosphere(oxygenated, statedDensity);
        }

        //If no biomes are specified add some!
        if (properties.getBiomes().isEmpty())
            properties.addBiomes(properties.getViableBiomes(true));

        return list;
    }

    public StellarBody readStar(Node planetNode) {
        StellarBody star = readSubStar(planetNode);
        if (planetNode.hasAttributes()) {
            Node nameNode;

            nameNode = planetNode.getAttributes().getNamedItem(ATTR_X);

            if (nameNode != null && !nameNode.getNodeValue().isEmpty()) {
                try {
                    star.setPosX(Integer.parseInt(nameNode.getNodeValue()));
                } catch (NumberFormatException e) {
                    Stellurgy.logger.warn("Error Reading star " + star.getName());
                }
            }

            nameNode = planetNode.getAttributes().getNamedItem(ATTR_Y);

            if (nameNode != null && !nameNode.getNodeValue().isEmpty()) {
                try {
                    star.setPosZ(Integer.parseInt(nameNode.getNodeValue()));
                } catch (NumberFormatException e) {
                    Stellurgy.logger.warn("Error Reading star " + star.getName());
                }
            }

            nameNode = planetNode.getAttributes().getNamedItem(ATTR_NUMPLANETS);

            try {
                maxPlanetNumber.put(star, Integer.parseInt(nameNode.getNodeValue()));
            } catch (Exception e) {
                Stellurgy.logger.warn("Invalid number of planets specified in xml config!");
            }

            nameNode = planetNode.getAttributes().getNamedItem(ATTR_NUMGASPLANETS);
            try {
                maxGasPlanetNumber.put(star, Integer.parseInt(nameNode.getNodeValue()));
            } catch (Exception e) {
                Stellurgy.logger.warn("Invalid number of planets specified in xml config!");
            }

            nameNode = planetNode.getAttributes().getNamedItem(ATTR_BLACKHOLE);
            if (nameNode != null && nameNode.getNodeValue().equalsIgnoreCase("true")) {
                star.setBlackHole(true);
            }

            nameNode = planetNode.getAttributes().getNamedItem(ATTR_BLACKHOLE_DISK_ANGLE);

            if (nameNode != null && !nameNode.getNodeValue().isEmpty()) {
                try {
                    star.diskAngle = Float.parseFloat(nameNode.getNodeValue());
                } catch (NumberFormatException e) {
                    Stellurgy.logger.warn("Error Reading star " + star.getName());
                }
            }

        }

        star.setId(starId++);
        return star;
    }

    public StellarBody readSubStar(Node planetNode) {
        StellarBody star = new StellarBody();
        if (planetNode.hasAttributes()) {
            Node nameNode = planetNode.getAttributes().getNamedItem("name");
            if (nameNode != null && !nameNode.getNodeValue().isEmpty()) {
                star.setName(nameNode.getNodeValue());
            }

            nameNode = planetNode.getAttributes().getNamedItem(ATTR_TEMP);

            if (nameNode != null && !nameNode.getNodeValue().isEmpty()) {
                try {
                    star.setTemperature(Integer.parseInt(nameNode.getNodeValue()));
                } catch (NumberFormatException e) {
                    Stellurgy.logger.warn("Error Reading star " + star.getName());
                    Stellurgy.logger.warn("using temp value of 100 now");
                    star.setTemperature(100);
                }
            }

            nameNode = planetNode.getAttributes().getNamedItem(ATTR_SIZE);
            if (nameNode != null && !nameNode.getNodeValue().isEmpty()) {
                try {
                    star.setSize(Float.parseFloat(nameNode.getNodeValue()));
                } catch (NumberFormatException e) {
                    Stellurgy.logger.warn("Error Reading star " + star.getName());
                }
            }

            nameNode = planetNode.getAttributes().getNamedItem(ATTR_BLACKHOLE);
            if (nameNode != null && nameNode.getNodeValue().equalsIgnoreCase("true")) {
                star.setBlackHole(true);
            }

            nameNode = planetNode.getAttributes().getNamedItem(ATTR_BLACKHOLE_DISK_ANGLE);

            if (nameNode != null && !nameNode.getNodeValue().isEmpty()) {
                try {
                    star.diskAngle = Float.parseFloat(nameNode.getNodeValue());
                } catch (NumberFormatException e) {
                    Stellurgy.logger.warn("Error Reading star " + star.getName());
                }
            }

            // A companion's orbit about its primary, in the same distance units a planet's is in.
            // It used to be an angle called "separation", which could say how far off the primary a
            // companion LOOKED from one particular world and nothing else — not where it was, not
            // what it lit, and not that it moved.
            nameNode = planetNode.getAttributes().getNamedItem(ATTR_COMPANION_ORBIT);
            if (nameNode != null && !nameNode.getNodeValue().isEmpty()) {
                try {
                    star.setOrbitalDistance(Long.parseLong(nameNode.getNodeValue()));
                } catch (NumberFormatException e) {
                    Stellurgy.logger.warn("Error Reading star " + star.getName());
                }
            }

            nameNode = planetNode.getAttributes().getNamedItem(ATTR_COMPANION_THETA);
            if (nameNode != null && !nameNode.getNodeValue().isEmpty()) {
                try {
                    // DEGREES, exactly as a planet's <orbitalTheta> is. One name, one unit: an
                    // angle that meant radians here and degrees one element away would be a trap
                    // no author could see, because both parse and neither complains.
                    star.setBaseTheta(Math.toRadians(
                            Double.parseDouble(nameNode.getNodeValue()) % 360d));
                } catch (NumberFormatException e) {
                    Stellurgy.logger.warn("Error Reading star " + star.getName());
                }
            }
        }

        return star;
    }

    /**
     * Every body and star of the loaded file, read for {@code into}: the galaxy the file is being
     * loaded into allocates the id of a body that states none, and keeps the bodies the file marks as
     * known from the start.
     */
    public DimensionPropertyCoupling readAllPlanets(DimensionManager into) {
        DimensionPropertyCoupling coupling = new DimensionPropertyCoupling();
        atmosphereCopies.clear();

        NodeList galaxyNodes = doc.getElementsByTagName("galaxy");
        if (galaxyNodes.getLength() == 0) {
            throw new RuntimeException("planetDefs XML has no <galaxy> root element");
        }
        Node masterNode = galaxyNodes.item(0).getFirstChild();

        //applyPlanet changes value
        //Yes it's hacky but that's another reason why it's private

        offset = into.getDimOffset();
        claimedDims.clear();
        claimStatedDims(galaxyNodes.item(0));
        while (masterNode != null) {
            if (masterNode.getNodeName().equalsIgnoreCase(ELEMENT_GALAXYGEN)) {
                coupling.galaxyGenConfig = readGalaxyGen(masterNode);
                masterNode = masterNode.getNextSibling();
                continue;
            }
            if (masterNode.getNodeName().equalsIgnoreCase(ELEMENT_PLANETTYPE)) {
                coupling.planetTypes.add(readPlanetType(masterNode));
                masterNode = masterNode.getNextSibling();
                continue;
            }
            if (!masterNode.getNodeName().equals("star")) {
                masterNode = masterNode.getNextSibling();
                continue;
            }

            StellarBody star = readStar(masterNode);
            coupling.stars.add(star);

            // Explicit galactic address for this authored anchor (optional). It is GALAXY-LOCAL: an
            // offset from the centre of the galaxy named by `galaxy` (default `home`), not an absolute
            // cell. A galaxy fills about three thousandths of a percent of its own lattice cell, so an
            // absolute declaration would land in intergalactic space on virtually every seed.
            //
            // Resolved into an absolute cell once, at population, when the world seed is known — the
            // galaxy's centre is a hash draw and cannot be known here.
            if (masterNode.hasAttributes()) {
                Node coordNode = masterNode.getAttributes().getNamedItem(ATTR_GALACTIC_COORD);
                if (coordNode != null && !coordNode.getNodeValue().isEmpty()) {
                    GalaxyKey key = readGalaxyKey(masterNode, star.getName());
                    coupling.anchorCoords.put(star.getId(), GalacticAnchor.of(key,
                            CellAttribution.parseAnchor(coordNode.getNodeValue())));
                    if (!key.isHome() && !coupling.declaredGalaxies.contains(key)) {
                        coupling.declaredGalaxies.add(key);
                    }
                }
            }

            NodeList planetNodeList = masterNode.getChildNodes();

            Node planetNode = planetNodeList.item(0);

            while (planetNode != null) {
                if (planetNode.getNodeName().equalsIgnoreCase(ELEMENT_PLANET)) {
                    // Isolate each planet: a malformed definition (e.g. an ore name
                    // from a mod that isn't installed) is logged and skipped rather
                    // than aborting the whole config load. See issue #77.
                    // The initially-known marks this definition writes, kept so the refusal below
                    // releases exactly what it took: the discarded subtree's bodies are gone, and
                    // a mark they leave behind would answer "known" for ids that resolve to nothing.
                    List<Integer> markedKnownIds = new ArrayList<>();
                    try {
                        coupling.dims.addAll(applyPlanet(PlanetFileFormat.parsePlanet(planetNode), star, into, markedKnownIds));
                    } catch (RuntimeException e) {
                        into.getInitiallyKnownPlanets().removeAll(markedKnownIds);
                        Stellurgy.logger.warn("Skipping malformed planet definition under star '"
                                + star.getName() + "' — check your planetDefs.xml: " + e, e);
                    }
                }
                if (planetNode.getNodeName().equalsIgnoreCase("star")) {
                    StellarBody star2 = readSubStar(planetNode);
                    star.addSubStar(star2);
                }
                planetNode = planetNode.getNextSibling();
            }

            masterNode = masterNode.getNextSibling();
        }
        // Every galaxy an anchor named is RESERVED. The keys are only known once the catalogue has
        // been walked, which is after <galaxyGen> was read — so they are folded in here rather than
        // making the document's element ORDER load-bearing.
        if (!coupling.declaredGalaxies.isEmpty()) {
            coupling.galaxyGenConfig =
                    coupling.galaxyGenConfig.withReservedGalaxies(coupling.declaredGalaxies);
        }
        PlanetFileFormat.resolveAtmosphereCopies(atmosphereCopies, coupling,
                StellurgyConfiguration.getCurrentConfig().planetGreenhouseCeilingAtm);
        return coupling;
    }

    /**
     * Loads {@code file} and parses every planet, throwing a {@link RuntimeException}
     * on a fatal/structural failure (unparseable XML, missing {@code <galaxy>} root)
     * instead of terminating the JVM. At the call site (server start) Forge turns the
     * thrown exception into a normal crash report, which is far more diagnosable than
     * the old silent {@link net.minecraftforge.fml.common.FMLCommonHandler#exitJava}.
     * Recoverable per-planet config mistakes are skipped-and-warned inside
     * {@link #readAllPlanets(DimensionManager)} and never reach here.
     */
    public DimensionPropertyCoupling loadPlanetsOrThrow(File file, DimensionManager into) {
        try {
            if (!loadFile(file)) {
                throw new RuntimeException("planetDefs XML at " + file.getAbsolutePath()
                        + " could not be parsed as valid XML");
            }
        } catch (IOException e) {
            throw new RuntimeException("planetDefs XML at " + file.getAbsolutePath()
                    + " could not be read", e);
        }
        return readAllPlanets(into);
    }

    public static class DimensionPropertyCoupling {

        public List<StellarBody> stars = new LinkedList<>();
        public List<DimensionProperties> dims = new LinkedList<>();
        // Authored galactic addresses, keyed by star id (parse order). Only anchors that declared an
        // explicit <star galacticCoord> appear here; the rest get a deterministic fallback at population.
        // GALAXY-LOCAL: resolved into absolute cells at population, once the world seed is known.
        public Map<Integer, GalacticAnchor> anchorCoords = new HashMap<>();
        // Every non-home galaxy an anchor named. Each one is RESERVED — its cell holds a galaxy
        // whatever the hash says — because authored content must exist under every seed.
        public List<GalaxyKey> declaredGalaxies = new ArrayList<>();
        // The galaxy configuration: the shipped one unless a <galaxyGen> element states otherwise.
        public GalaxyGenConfig galaxyGenConfig = GalaxyGenConfig.defaults();
        // Authored <planetType> presets. Empty -> the stock table stands.
        public List<PlanetTypePreset> planetTypes = new ArrayList<>();

    }
}
