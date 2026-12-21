package dev.stannismod.stellurgy.dimension;

import dev.stannismod.stellurgy.Stellurgy;
import dev.stannismod.stellurgy.api.Constants;
import dev.stannismod.stellurgy.api.SatelliteRegistry;
import dev.stannismod.stellurgy.api.StellurgyBiomes;
import dev.stannismod.stellurgy.api.StellurgyConfiguration;
import dev.stannismod.stellurgy.api.atmosphere.Atmosphere;
import dev.stannismod.stellurgy.api.dimension.IDimensionProperties;
import dev.stannismod.stellurgy.api.dimension.solar.IGalaxy;
import dev.stannismod.stellurgy.api.dimension.solar.StellarBody;
import dev.stannismod.stellurgy.api.satellite.SatelliteBase;
import dev.stannismod.stellurgy.atmosphere.AirState;
import dev.stannismod.stellurgy.atmosphere.BodyAtmosphere;
import dev.stannismod.stellurgy.atmosphere.gas.Gas;
import dev.stannismod.stellurgy.atmosphere.gas.GasRegistry;
import dev.stannismod.stellurgy.dimension.BodyPassport.AtmosphereTypes;
import dev.stannismod.stellurgy.dimension.BodyPassport.Temps;
import dev.stannismod.stellurgy.environment.PointMassGravity;
import dev.stannismod.stellurgy.inventory.TextureResources;
import dev.stannismod.stellurgy.libvulpes.network.PacketHandler;
import dev.stannismod.stellurgy.libvulpes.util.HashedBlockPosition;
import dev.stannismod.stellurgy.libvulpes.util.VulpineMath;
import dev.stannismod.stellurgy.libvulpes.util.ZUtils;
import dev.stannismod.stellurgy.network.PacketDimInfo;
import dev.stannismod.stellurgy.network.PacketSatellite;
import dev.stannismod.stellurgy.stations.SpaceObjectManager;
import dev.stannismod.stellurgy.util.*;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.*;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.Biome.TempCategory;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.common.BiomeDictionary;
import net.minecraftforge.common.BiomeManager;
import net.minecraftforge.common.BiomeManager.BiomeEntry;
import net.minecraftforge.common.util.Constants.NBT;
import org.apache.commons.lang3.ArrayUtils;

import static dev.stannismod.stellurgy.dimension.BodyPassport.BULK_UNSET;
import static dev.stannismod.stellurgy.dimension.BodyPassport.ORBIT_HEIGHT_UNSET;
import static dev.stannismod.stellurgy.dimension.BodyPassport.WEATHER_PROLONGATION_LENGTH;
import static dev.stannismod.stellurgy.dimension.BodyPassport.WEATHER_START_LENGTH;

import javax.annotation.Nullable;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.*;
import java.util.Map.Entry;
import java.util.stream.Collectors;


/**
 * Every static field of this type is effectively final, process lifetime: built once at class initialisation.
 */
public class DimensionProperties implements Cloneable, IDimensionProperties {

    private static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();
    /**
     * Contains default graphic {@link ResourceLocation} to display for different planet types
     */
    public static final ResourceLocation atmosphere = new ResourceLocation("stellurgy:textures/planets/Atmosphere2.png");
    public static final ResourceLocation atmosphereLEO = new ResourceLocation("stellurgy:textures/planets/AtmosphereLEO.png");
    public static final ResourceLocation atmGlow = new ResourceLocation("stellurgy:textures/planets/atmGlow.png");
    public static final ResourceLocation planetRings = new ResourceLocation("stellurgy:textures/planets/rings.png");
    public static final ResourceLocation planetRingsNew = new ResourceLocation("stellurgy:textures/planets/ringsnew.png");
    public static final ResourceLocation planetRingShadow = new ResourceLocation("stellurgy:textures/planets/ringShadow.png");
    public static final ResourceLocation shadow = new ResourceLocation("stellurgy:textures/planets/shadow.png");
    public static final ResourceLocation shadow3 = new ResourceLocation("stellurgy:textures/planets/shadow3.png");

    //True if dimension is managed and created by Stellurgy (false otherwise)
    public boolean isNativeDimension;
    public boolean skyRenderOverride;
    //Gas giants DO NOT need a dimension registered to them
    public float[] skyColor;
    public float[] fogColor;
    public float[] ringColor;
    public boolean colorOverride;
    public OreGenProperties oreProperties = null;
    public List<ItemStack> laserDrillOres;
    public List<String> geodeOres;
    public List<String> craterOres;
    // The parsing of laserOreDrills is destructive of the actual oredict entries, so we keep a copy of the raw data around for XML writing
    public String laserDrillOresRaw;
    public String customIcon;
    public float[] sunriseSunsetColors;
    public boolean hasRings;
    public int ringAngle;
    public boolean hasRivers;

    StellarBody star;
    int starId;
    private String name;
    //public ExtendedBiomeProperties biomeProperties;
    private LinkedList<BiomeEntry> allowedBiomes;
    private LinkedList<BiomeEntry> craterBiomeWeights;
    private boolean isRegistered = false;
    //private boolean isTerraformed = false;
    //Planet Heirachy
    private HashSet<Integer> childPlanets;
    private int parentPlanet;
    private int planetId;
    private boolean isStation;
    private boolean canDecorate; //Should the button draw shadows, etc.  Clientside
    private boolean overrideDecoration;
    //Satellites
    private HashMap<Long, SatelliteBase> satellites;
    private HashMap<Long, SatelliteBase> tickingSatellites;
    private List<SpawnListEntryNBT> spawnableEntities;
    private HashSet<HashedBlockPosition> beaconLocations;
    private IBlockState oceanBlock;
    private IBlockState fillerBlock;
    private int generatorType;

    // How terrain is produced (orthogonal to generatorType, which stays the NATIVE sub-flavour selector).
    private TerrainSource terrainSource = TerrainSource.NATIVE;
    private String terrainWorldType = ""; // foreign WorldType name for MOD_WORLDTYPE
    private String terrainTemplate = "";  // template folder name for TEMPLATE
    /**
     * The settings string handed to this dimension's chunk generator — vanilla's "generator options",
     * per dimension instead of per save. A foreign {@link net.minecraft.world.WorldType} receives it
     * as the second argument of {@code getChunkGenerator}, and reads it back off this world's
     * {@code WorldInfo} when it identifies itself; an empty string means "your defaults".
     */
    private String terrainGeneratorOptions = "";

    /** Whether {@link TerrainResolution} has already said this planet's authored terrain is unusable. */
    private transient boolean terrainFallbackWarned;

    /** {@code true} the first time it is asked: the terrain fallback is reported once per planet. */
    boolean firstTerrainFallbackWarning() {
        if (terrainFallbackWarned) {
            return false;
        }
        terrainFallbackWarned = true;
        return true;
    }

    //public int target_sea_level;

    public List<ChunkPos> terraformingChunksAlreadyAdded;

    //class
    public List<watersourcelocked> water_source_locked_positions;

    /**
     * The law half of this body: its physical state and the derivations over that state alone
     * ({@link BodyPassport}). Assigned here and re-created in {@link #clone()}; everything else
     * reaches it through this class's public surface, the NBT codec, or this package.
     */
    private BodyPassport passport = new BodyPassport();

    //public boolean water_can_exist;
    public DimensionProperties(int id) {
        name = "Temp";
        resetProperties();

        planetId = id;
        parentPlanet = Constants.INVALID_PLANET;
        childPlanets = new HashSet<>();
        ringColor = new float[]{.4f, .4f, .7f};
        oceanBlock = null;
        fillerBlock = null;

        laserDrillOres = new ArrayList<>();
        geodeOres = new ArrayList<>();
        craterOres = new ArrayList<>();

        allowedBiomes = new LinkedList<>();
        craterBiomeWeights = new LinkedList<>();
        satellites = new HashMap<>();
        tickingSatellites = new HashMap<>();
        isNativeDimension = true;
        skyRenderOverride = false;
        colorOverride = false;
        hasRings = false;
        hasRivers = true;
        canDecorate = true;

        customIcon = "";
        spawnableEntities = new LinkedList<>();
        beaconLocations = new HashSet<>();
        generatorType = 0;
        terrainSource = TerrainSource.NATIVE;
        terrainWorldType = "";
        terrainTemplate = "";
        terrainGeneratorOptions = "";

        //target_sea_level = seaLevel;
        //water_can_exist = true;
        water_source_locked_positions = new ArrayList<>();

        terraformingChunksAlreadyAdded = new ArrayList<>();

        ringAngle = 70;
    }

    public void load_terraforming_helper(boolean reset) {
        World world = net.minecraftforge.common.DimensionManager.getWorld(getId());
        if (world == null) {
            throw new IllegalStateException("planet " + getId() + " is not loaded; its terraforming lives in its world");
        }
        if (!world.isRemote) {
            TerraformingRecord record = TerraformingRecord.of(world);

            getAverageTemp();
            getViableBiomes(false);
            if (reset || record.climate() != passport.climateChanges) {
                record.forgetProgress(passport.climateChanges);
                terraformingChunksAlreadyAdded.clear();
            }

            System.out.println("load helper with protecting blocks: " + record.protectingBlocks().size() + " (" + reset + ")");

            TerraformingHelper.install(new TerraformingHelper(world, getBiomesEntries(getViableBiomes(false)), record.terraformedChunks(), record.biomeChangedChunks()));

            System.out.println("num biomes: "+ getViableBiomes(false).size());

            Collection<Chunk> list = ((net.minecraft.world.WorldServer) world).getChunkProvider().getLoadedChunks();
            System.out.println("add chunks to tf list");
            if (!list.isEmpty()) {
                for (Chunk chunk : list) {
                    add_chunk_to_terraforming_list(chunk);
                }
            }
            System.out.println("ok!");
        }

    }

    public static void registerProtectingBlock(World world, BlockPos p) {
        if (TerraformingRecord.of(world).addProtectingBlock(p)) {
            TerraformingHelper helper = TerraformingHelper.of(world);
            if (helper != null) {
                helper.recalculate_chunk_status();
            }
        }
    }

    public static void unregisterProtectingBlock(World world, BlockPos p) {
        if (TerraformingRecord.of(world).removeProtectingBlock(p)) {
            TerraformingHelper helper = TerraformingHelper.of(world);
            if (helper != null) {
                helper.recalculate_chunk_status();
            }
        }
    }

    public void add_chunk_to_terraforming_list_but_this_time_real_terraforming_and_not_biomechanging(TerraformingHelper helper, ChunkPos pos){
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                    helper.add_position_to_queue(new BlockPos(pos.x * 16 + x, 0, pos.z * 16 + z));
            }
        }
    }

    synchronized boolean chunk_was_added_to_terraforming_list_if_not_add_it(ChunkPos pos){
        for (ChunkPos i : terraformingChunksAlreadyAdded) {
            if (pos.x == i.x && pos.z == i.z) {
                return true;
            }
        }
        terraformingChunksAlreadyAdded.add(new ChunkPos(pos.x,pos.z));
        return false;
    }

    //adds a chunk to the terraforming list
    //adds it to be biomechanged by default
    //if it already was biomechanged fully, add it directly to terraforming queue
    public void add_chunk_to_terraforming_list(Chunk chunk) {

        TerraformingHelper helper = TerraformingHelper.of(chunk.getWorld());
        if (helper != null) {

            boolean chunk_was_already_done = TerraformingRecord.of(chunk.getWorld()).isTerraformed(new ChunkPos(chunk.x,chunk.z)); // do not add a chunk if it is already fully terraformed
            if (chunk_was_already_done)
                return;

            //System.out.println("add chunk to terraforming list: "+chunk.x+":"+chunk.z);

            chunkdata current_chunk = helper.getChunkFromList(chunk.x, chunk.z);
            if (current_chunk == null || !current_chunk.chunk_fully_biomechanged) {

                if(chunk_was_added_to_terraforming_list_if_not_add_it(new ChunkPos(chunk.x,chunk.z)))
                    return;



                for (int x = 0; x < 16; x++) {
                    for (int z = 0; z < 16; z++) {
                        if (current_chunk == null || !current_chunk.fully_generated[x][z])
                            // if a position in the chunk is already fully generated, skip
                            helper.add_position_to_biomechanging_queue(new BlockPos(chunk.x * 16 + x, 0, chunk.z * 16 + z));

                    }
                }
            }else  if (!current_chunk.chunk_fully_generated) {
                if(chunk_was_added_to_terraforming_list_if_not_add_it(new ChunkPos(chunk.x,chunk.z)))
                    return;

                add_chunk_to_terraforming_list_but_this_time_real_terraforming_and_not_biomechanging(helper, new ChunkPos(chunk.x,chunk.z));
            }
        }
    }

    public DimensionProperties(int id, String name) {
        this(id);
        this.name = name;
    }

    public DimensionProperties(int id, boolean shouldRegister) {
        this(id);
        isStation = !shouldRegister;
    }

    /**
     * @return {@link ResourceLocation} refering to the image to render as atmospheric haze as seen from orbit
     */
    public static ResourceLocation getAtmosphereResource() {
        return atmosphere;
    }

    public static ResourceLocation getShadowResource() {
        return shadow;
    }

    public static ResourceLocation getAtmosphereLEOResource() {
        return atmosphereLEO;
    }

    public static DimensionProperties createFromNBT(int id, NBTTagCompound nbt) {
        DimensionProperties properties = new DimensionProperties(id);
        properties.readFromNBT(nbt);
        properties.planetId = id;

        return properties;
    }

    public void copyData(DimensionProperties props) {
        this.satellites = props.satellites;
        this.tickingSatellites = props.tickingSatellites;
        // The air is authored once, at creation, and the SAVED state is its authority ever after: a
        // world re-read from its planet file would otherwise be re-derived from a flag and a total, and
        // every gas an exchange put in or took out since would be lost on the next load.
        this.passport.air = props.passport.air.copy();
        this.passport.originalAtmosphereDensity = props.passport.originalAtmosphereDensity;
        // The taught set is runtime learning with no authored carrier: planetDefs.xml states
        // identity, the save states what was learned, and the object that goes live on a reload
        // is the XML-parsed one. Without this carry every restart of an authored world forgets
        // what every body had been taught. Cleared before filling, as the NBT reader does: the
        // saved state replaces, it never merges.
        this.passport.locallyKnownPlanets.clear();
        this.passport.locallyKnownPlanets.addAll(props.passport.locallyKnownPlanets);
    }


    @Override
    public Object clone() {
        try {
            DimensionProperties cloned = (DimensionProperties) super.clone();
            cloned.passport = passport.clone();
            return cloned;
        } catch (CloneNotSupportedException e) {
            return null;
        }
    }

    /**
     * @param world
     * @return null to use default world gen properties, otherwise a list of ores to generate
     */
    public OreGenProperties getOreGenProperties(World world) {
        if (oreProperties != null)
            return oreProperties;
        OreGenProperties climate = dev.stannismod.stellurgy.Stellurgy.serverState().oreTable.getOresForPressure(
                AtmosphereTypes.getAtmosphereTypeFromValue(passport.originalAtmosphereDensity),
                Temps.getTempFromValue(getAverageTemp()));
        if (climate == null || passport.metallicity == 1d)
            return climate;
        // The climate table is a SHARED object — one instance per (pressure, temperature) cell,
        // handed to every world that lands in it — so a per-planet scaling must never mutate it. This
        // world gets its own copy instead, cached because ore generation asks per chunk.
        if (passport.scaledOreCache == null || passport.scaledOreCacheFor != passport.metallicity) {
            passport.scaledOreCache = climate.withMetalsScaled(passport.metallicity);
            passport.scaledOreCacheFor = passport.metallicity;
        }
        return passport.scaledOreCache;
    }

    /**
     * Resets all properties to default
     */
    public void resetProperties() {
        fogColor = new float[]{1f, 1f, 1f};
        skyColor = new float[]{1f, 1f, 1f};
        sunriseSunsetColors = new float[]{.7f, .2f, .2f, 1};
        ringColor = new float[]{.4f, .4f, .7f};
        childPlanets = new HashSet<>();
        parentPlanet = Constants.INVALID_PLANET;
        starId = 0;
        hasRings = false;
        spawnableEntities = new LinkedList<>();
        beaconLocations = new HashSet<>();
        oceanBlock = null;
        fillerBlock = null;
        generatorType = 0;
        terrainSource = TerrainSource.NATIVE;
        terrainWorldType = "";
        terrainTemplate = "";
        terrainGeneratorOptions = "";
        laserDrillOres = new ArrayList<>();
        passport.reset();
    }

    // ─── Bulk properties ───────────────────────────────────────────────────────
    // The law lives in BodyPassport; these keep the public surface. Where a derivation needs the
    // star, the orbit or the configuration, it resolves them here and passes them in.

    /** This body's mass in Earth masses, or {@link BodyPassport#BULK_UNSET} when nobody has stated one. */
    public double getMass() {
        return passport.getMass();
    }

    /** This body's radius in Earth radii, or {@link BodyPassport#BULK_UNSET}. */
    public double getRadius() {
        return passport.getRadius();
    }

    /**
     * This body's own gravity at {@code altitudeM} metres above its surface level — world Y 0, the
     * level the orbit line is counted from — in standard gravities: the stated surface value at and
     * below the surface, falling off as the inverse square of the distance from the centre above it
     * (C24 BODY-19). A body that states no radius has no falloff to derive and its stated value
     * stands flat: the radius is what makes the law, and a world without one states a device's own
     * gravity, not a body's.
     */
    public double gravityMultiplierAtAltitude(double altitudeM) {
        double radiusEarths = getRadius();
        if (!(radiusEarths > 0d)) {
            return getGravitationalMultiplier();
        }
        double radiusM = radiusEarths * AstronomicalBodyHelper.EARTH_RADIUS_METRES;
        return PointMassGravity.perGAt(getGravitationalMultiplier(), radiusM, radiusM + altitudeM);
    }

    /** The fraction of incident light this world reflects, 0..1. */
    public double getAlbedo() {
        return passport.getAlbedo();
    }

    /** State this world's albedo; clamped to 0..1. */
    public void setAlbedo(double a) {
        passport.setAlbedo(a);
    }

    public boolean hasBulkProperties() {
        return passport.hasBulkProperties();
    }

    /** The mass a two-body orbital law about this body uses — see {@link BodyPassport#getOrbitalMass}. */
    public double getOrbitalMass() {
        return passport.getOrbitalMass();
    }

    /** State this body's mass and radius — see {@link BodyPassport#setBulk}. */
    public void setBulk(double massEarths, double radiusEarths) {
        passport.setBulk(massEarths, radiusEarths);
    }

    /** Whether a gravity was STATED for this body rather than derived from its bulk. */
    public boolean isGravityAuthored() {
        return passport.isGravityAuthored();
    }

    /** Mark this body's gravity as authored — the XML/override path. */
    public void setGravityAuthored(boolean authored) {
        passport.setGravityAuthored(authored);
    }

    /**
     * Whether this world keeps one face to its star: no day/night cycle at all, rather than a long day.
     */
    public boolean isTidallyLocked() {
        return passport.isTidallyLocked();
    }

    public void setTidallyLocked(boolean locked) {
        passport.setTidallyLocked(locked);
    }

    /** The parent star's metal content relative to Sol — see {@link BodyPassport#setMetallicity}. */
    public double getMetallicity() {
        return passport.getMetallicity();
    }

    public void setMetallicity(double value) {
        passport.setMetallicity(value);
    }

    /** What can be taken out of this world's air — see {@link BodyPassport#getHarvestableGases}. */
    public List<Gas> getHarvestableGases() {
        return passport.getHarvestableGases();
    }

    public List<ItemStack> getRequiredArtifacts() {
        return passport.getRequiredArtifacts();
    }

    @Override
    public float getGravitationalMultiplier() {
        return passport.getGravitationalMultiplier();
    }

    @Override
    public void setGravitationalMultiplier(float mult) {
        passport.setGravitationalMultiplier(mult);
    }

    /**
     * Write the surface gravity as a plain value, leaving the authored mark exactly as it was — the
     * field assignment the bootstrap paths used to make. See
     * {@link BodyPassport#setGravitationalMultiplierUnauthored}.
     */
    public void setGravitationalMultiplierUnauthored(float mult) {
        passport.setGravitationalMultiplierUnauthored(mult);
    }

    public List<SpawnListEntryNBT> getSpawnListEntries() {
        return spawnableEntities;
    }

    /**
     * @return the color of the sun as an array of floats represented as  {r,g,b}
     */
    public float[] getSunColor() {
        return getStar().getColor();
    }

    /**
     * @return the host star for this planet
     */
    public StellarBody getStar() {
        if (isStar()) {
            star = getStarData();
        }
        if (star == null)
            star = DimensionManager.getInstance().getStar(starId);
        return star;
    }

    public boolean hasSurface() {
        return !(isGasGiant() || isStar());
    }

    public boolean isGasGiant() {
        return passport.isGasGiant();
    }

    public void setGasGiant(boolean gas) {
        passport.setGasGiant(gas);
    }

    public boolean isStar() {
        return planetId >= Constants.STAR_ID_OFFSET;
    }

    /**
     * Sets the host star for the planet
     *
     * @param star the star to set as the host for this planet
     */
    public void setStar(StellarBody star) {
        this.starId = star.getId();
        this.star = star;
        if (!this.isMoon() && !isStation())
            this.star.addPlanet(this);
    }

    /**
     * Names the host star by id, and links it as well when {@code galaxy} already holds that star — a
     * body read from a planet file names its star before the star is registered.
     */
    public void setStar(int id, IGalaxy galaxy) {
        this.starId = id;
        StellarBody registered = galaxy.getStar(id);
        if (registered != null)
            setStar(registered);
    }

    public StellarBody getStarData() {
        return DimensionManager.getInstance().getStar(planetId - Constants.STAR_ID_OFFSET);
    }

    public boolean hasRings() {
        return this.hasRings;
    }

    public void setHasRings(boolean value) {
        this.hasRings = value;
    }

    //Adds a beacon location to the planet's surface
    public void addBeaconLocation(World world, HashedBlockPosition pos) {
        beaconLocations.add(pos);

        //LAAZZY
        if (!world.isRemote) {
            for (DimensionProperties taught : teachOwnSystem()) {
                PacketHandler.sendToAll(new PacketDimInfo(taught.getId(), taught));
            }
            PacketHandler.sendToAll(new PacketDimInfo(getId(), this));
        }
    }

    /**
     * Tell the bodies of this body's own system that this place exists, and return the ones that
     * did not already know.
     *
     * <p><b>A beacon is a local announcement, not a galactic one.</b> It used to add this planet to
     * the GLOBAL known-set, so planting one anywhere made the place selectable from every launch pad
     * in the game. What is true is narrower and more interesting: the neighbours know, because they
     * can see it. So the beacon writes into the known-set of every body of its own system, and
     * nothing outside that system learns anything.</p>
     *
     * <p>It can never be the thing that first reveals a place - a beacon is planted by hand, so
     * somebody already flew here, which means the destination was already reachable. That is why
     * scoping it costs nothing: a beacon spreads knowledge inside reach and never creates reach.</p>
     */
    public List<DimensionProperties> teachOwnSystem() {
        List<DimensionProperties> taught = new ArrayList<>();
        discoverPlanet(getId()); // the body it stands on, always - the degenerate system of one
        StellarBody star = getStar();
        if (star == null) {
            return taught; // a world with no star of its own: the beacon teaches only its own ground
        }
        for (IDimensionProperties sibling : star.getPlanets()) {
            DimensionProperties props = DimensionManager.getInstance()
                    .getDimensionPropertiesOrNull(sibling.getId());
            if (props == null) {
                continue;
            }
            teach(props, taught);
            // A moon is a child of its planet rather than of the star, so the star's list alone
            // would leave every moon of the system ignorant of a beacon in it.
            for (int childId : props.getChildPlanets()) {
                DimensionProperties child = DimensionManager.getInstance()
                        .getDimensionPropertiesOrNull(childId);
                if (child != null) {
                    teach(child, taught);
                }
            }
        }
        return taught;
    }

    /** Teach {@code body} about this place, collecting it when that changed anything. */
    private void teach(DimensionProperties body, List<DimensionProperties> taught) {
        if (body.getId() == getId() || body.isPlanetKnownHere(getId())) {
            return;
        }
        body.discoverPlanet(getId());
        taught.add(body);
    }

    public HashSet<HashedBlockPosition> getBeacons() {
        return beaconLocations;
    }

    //Removes a beacon location to the planet's surface
    public void removeBeaconLocation(World world, HashedBlockPosition pos) {
        beaconLocations.remove(pos);

        if (beaconLocations.isEmpty() && !DimensionManager.getInstance().getInitiallyKnownPlanets().contains(getId()))
            DimensionManager.getInstance().knownPlanets.remove(getId());

        //LAAZZY
        if (!world.isRemote)
            PacketHandler.sendToAll(new PacketDimInfo(getId(), this));
    }

    /**
     * @return the {@link ResourceLocation} representing this planet, generated from the planet's properties
     */
    public ResourceLocation getPlanetIcon() {


        if (!customIcon.isEmpty()) {
            try {
                return new ResourceLocation("stellurgy:textures/planets/" + customIcon.toLowerCase() + ".png");
            } catch (IllegalArgumentException e) {
                return PlanetIcons.UNKNOWN.resource;
            }

        }

        if (isStar() && getStarData().isBlackHole())
            return TextureResources.locationBlackHole_icon;

        return PlanetIcons.forClimate(isGasGiant(), isAsteroid(), getAtmosphereDensity(), getAverageTemp()).resource;
    }

    /**
     * @return the {@link ResourceLocation} representing this planet, generated from the planet's properties
     */
    public ResourceLocation getPlanetIconLEO() {

        if (!customIcon.isEmpty()) {
            try {
                return new ResourceLocation("stellurgy:textures/planets/" + customIcon.toLowerCase() + "leo.jpg");

            } catch (IllegalArgumentException e) {
                return PlanetIcons.UNKNOWN.resource;
            }
        }

        AtmosphereTypes atmType = AtmosphereTypes.getAtmosphereTypeFromValue(getAtmosphereDensity());
        Temps tempType = Temps.getTempFromValue(getAverageTemp());


        if (isGasGiant())
            return PlanetIcons.GASGIANTBLUE.resourceLEO;

        if (tempType == Temps.TOOHOT)
            return PlanetIcons.MARSLIKE.resourceLEO;
        if (atmType != AtmosphereTypes.NONE && VulpineMath.isBetween(tempType.ordinal(), Temps.COLD.ordinal(), Temps.TOOHOT.ordinal()))
            return PlanetIcons.EARTHLIKE.resourceLEO;//TODO: humidity
        else if (tempType.compareTo(Temps.COLD) > 0)
            if (atmType.compareTo(AtmosphereTypes.LOW) > 0)
                return PlanetIcons.MOON.resourceLEO;
            else
                return PlanetIcons.ICEWORLD.resourceLEO;
        else if (atmType.compareTo(AtmosphereTypes.LOW) > 0) {

            if (tempType.compareTo(Temps.COLD) < 0)
                return PlanetIcons.MARSLIKE.resourceLEO;
            else
                return PlanetIcons.MOON.resourceLEO;
        } else
            return PlanetIcons.LAVA.resourceLEO;
    }

    /**
     * @return the name of the planet
     */
    public String getName() {
        return name;
    }

    //Planet hierarchy

    /**
     * Sets the name of the planet
     */
    public void setName(String name) {
        this.name = name;
    }

    /**
     * @return the DIMID of the planet
     */
    public int getId() {
        return planetId;
    }

    /**
     * Sets the planet's id
     *
     * @param id
     */
    public void setId(int id) {
        this.planetId = id;
    }

    /**
     * @return the DimID of the parent planet
     */
    public int getParentPlanet() {
        return parentPlanet;
    }

    /**
     * Sets this planet as a moon of the supplied planet's id.
     *
     * @param parent parent planet's DimensionProperties, or null for none
     */
    public void setParentPlanet(DimensionProperties parent) {
        this.setParentPlanet(parent, true);
    }

    /**
     * @return the {@link DimensionProperties} of the parent planet
     */
    public DimensionProperties getParentProperties() {
        if (parentPlanet != Constants.INVALID_PLANET)
            return DimensionManager.getInstance().getDimensionProperties(parentPlanet);
        return null;
    }

    /**
     * @return the distance from what this body orbits — its planet for a moon, its star for a planet —
     * in {@code AstronomicalBodyHelper.METRES_PER_DISTANCE_UNIT} units
     */
    public long getParentOrbitalDistance() {
        return passport.orbitalDist;
    }

    @Override
    public void setParentOrbitalDistance(long distance) {
        passport.orbitalDist = distance;

    }

    /**
     * @return if a planet, the same as getParentOrbitalDistance(), if a moon, the moon's distance from the host star
     */
    public long getSolarOrbitalDistance() {
        if (this.isStar()) {
            return 1;
        }
        if (parentPlanet != Constants.INVALID_PLANET)
            return getParentProperties().getSolarOrbitalDistance();
        return passport.orbitalDist;

    }

    public double getSolarTheta() {
        if (parentPlanet != Constants.INVALID_PLANET)
            return getParentProperties().getSolarTheta();
        return passport.orbitTheta;
    }

    /**
     * Sets this planet as a moon of the supplied planet's ID
     *
     * @param parent DimensionProperties of the parent planet, or null for none
     * @param update true to update the parent's planet to the change
     */
    public void setParentPlanet(DimensionProperties parent, boolean update) {

        if (update) {
            if (parentPlanet != Constants.INVALID_PLANET)
                getParentProperties().childPlanets.remove(getId());

            if (parent == null) {
                parentPlanet = Constants.INVALID_PLANET;
            } else {
                parentPlanet = parent.getId();
                star = parent.getStar();
                if (parent.getId() != Constants.INVALID_PLANET)
                    parent.childPlanets.add(getId());
            }
        } else {
            if (parent == null) {
                parentPlanet = Constants.INVALID_PLANET;
            } else {
                star = parent.getStar();
                starId = star.getId();
                parentPlanet = parent.getId();
            }
        }
    }

    /**
     * @return true if the planet has moons
     */
    public boolean hasChildren() {
        return !childPlanets.isEmpty();
    }

    /**
     * @return true if this DIM orbits another
     */
    public boolean isMoon() {
        return parentPlanet != Constants.INVALID_PLANET && parentPlanet != SpaceObjectManager.WARPDIMID;
    }


    /**
     * The surface pressure, 100 = 1 atm — the SUM of what the air holds. See
     * {@link BodyPassport#getAtmosphereDensity} for why it is rounded.
     */
    public int getAtmosphereDensity() {
        return passport.getAtmosphereDensity();
    }

    /** Whether this world's air holds any free oxygen at all — read from the air, never stored. */
    public boolean hasOxygen() {
        return passport.hasOxygen();
    }

    /** What this world's outdoor air is made of, as an independent copy: editing it changes nothing. */
    public AirState getAir() {
        return passport.getAir();
    }

    /** Give this world its air from its finished facts — see {@link BodyPassport#realizeAtmosphere}. */
    public void realizeAtmosphere(boolean oxygenated, int statedDensity) {
        passport.realizeAtmosphere(oxygenated, statedDensity);
    }

    /** Give this world exactly the air its author stated — see {@link BodyPassport#authorAtmosphere}. */
    public void authorAtmosphere(AirState stated) {
        passport.authorAtmosphere(stated);
    }

    /**
     * Put gas into this world's air — an exchange that moves real substance. The scaling half is
     * {@link BodyPassport#addToAtmosphere}; everything that follows the change while the world is in
     * play happens here.
     */
    public void addToAtmosphere(AirState portion) {
        passport.addToAtmosphere(portion);
        atmosphereChanged();
    }

    /**
     * Thicken or thin the whole mix to this total, every gas in its own proportion. The scaling half
     * is {@link BodyPassport#setAtmosphereDensity}; everything that follows the change while the world
     * is in play happens here.
     */
    public void setAtmosphereDensity(int atmosphereDensity) {
        passport.setAtmosphereDensity(atmosphereDensity, getId());
        atmosphereChanged();
    }

    /** Everything that follows a change of the air while the world is in play. */
    private void atmosphereChanged() {
        // The air is the ONE input that changes while a world is in play — the terraformer thickens or
        // thins it, and the greenhouse term moves with it. Everything else a temperature is derived from
        // (the stars, the orbit, the albedo) is fixed when the world is materialized, and is STATED
        // through setAverageTemp rather than recomputed here: a load path that recomputed would be
        // running before its own inputs had all been read.
        passport.climateChanged(getStar(), getSolarOrbitalDistance(),
                StellurgyConfiguration.getCurrentConfig().planetGreenhouseCeilingAtm);

        // The new climate retires the progress terraforming made under the old one. That progress
        // lives in the world's own record, so it is retired now only if the world is loaded; otherwise
        // the count disagrees with the record's and the helper retires it when it next loads. A body
        // with no surface never has a world at all. The helper refuses a world that is not loaded, and
        // used to be asked here regardless — after the air above had already changed, so the change
        // landed while the caller was told it failed.
        if (hasSurface() && net.minecraftforge.common.DimensionManager.getWorld(getId()) != null) {
            load_terraforming_helper(true);
        }

        PacketHandler.sendToAll(new PacketDimInfo(getId(), this));
    }

    /**
     * @return true if the dimension properties refer to that of a space station or orbiting object registered in {@link SpaceObjectManager}
     */
    public boolean isStation() {
        return isStation;
    }

    /**
     * @return the default atmosphere of this dimension
     */
    public Atmosphere getAtmosphere() {
        return passport.getAtmosphere();
    }

    /**
     * @return true if the planet has an atmosphere
     */
    public boolean hasAtmosphere() {
        return passport.hasAtmosphere();
    }

    /**
     * @return the multiplier compared to Earth(1040W) for peak insolation of the body
     */
    public double getPeakInsolationMultiplier() {
        return passport.peakInsolationMultiplier(getStar(), getSolarOrbitalDistance());
    }

    /**
     * @return the multiplier compared to Earth(1040W) for peak insolation of the body, ignoring the atmosphere
     */
    public double getPeakInsolationMultiplierWithoutAtmosphere() {
        return passport.peakInsolationMultiplierWithoutAtmosphere(getStar(), getSolarOrbitalDistance());
    }


    public boolean isAsteroid() {
        return generatorType == Constants.GENTYPE_ASTEROID;
    }

    /**
     * @return true if the planet should be rendered with shadows, atmosphere glow, clouds, etc
     */
    public boolean hasDecorators() {
        return !isAsteroid() && !isStar() || (canDecorate && overrideDecoration);
    }

    public void setDecoratoration(boolean value) {
        canDecorate = value;
        overrideDecoration = true;
    }

    public boolean isDecorationOverridden() {
        return overrideDecoration;
    }

    public void unsetDecoratoration() {
        overrideDecoration = false;
    }

    /**
     * @return set of all moons orbiting this planet
     */
    public Set<Integer> getChildPlanets() {
        return childPlanets;
    }

    /**
     * @return how many moons deep this planet is, IE: if the moon of a moon of a planet then three is returned
     */
    public int getPathLengthToStar() {
        if (isMoon())
            return 1 + getParentProperties().getPathLengthToStar();
        return 1;
    }

    /**
     * Does not check for hierarchy loops!
     *
     * @param child DimensionProperties of the new child
     * @return true if successfully added as a child planet
     */
    public boolean addChildPlanet(DimensionProperties child) {
        //TODO: check for hierarchy loops!
        if (child == this)
            return false;

        childPlanets.add(child.getId());
        child.setParentPlanet(this);
        return true;
    }

    /**
     * Removes the passed DIMID from the list of moons
     *
     * @param id DIMID of the child planet to remove
     */
    public void removeChild(int id) {
        childPlanets.remove(id);
    }

    //Satellites --------------------------------------------------------

    /**
     * Adds a satellite to this DIM
     *
     * @param satellite satellite to add
     * @param world     world to add the satellite to
     */
    public void addSatellite(SatelliteBase satellite, World world) {
        //Prevent dupes
        if (satellites.containsKey(satellite.getId())) {
            satellites.remove(satellite.getId());
            tickingSatellites.remove(satellite.getId());
        }

        satellites.put(satellite.getId(), satellite);
        satellite.setDimensionId(world);


        if (satellite.canTick())
            tickingSatellites.put(satellite.getId(), satellite);

        if (!world.isRemote)
            PacketHandler.sendToAll(new PacketSatellite(satellite));
    }

    /**
     * Adds a satellite to this DIM
     *
     * @param satellite satellite to add
     * @param world     world to add the satellite to
     */
    public void addSatellite(SatelliteBase satellite, int world, boolean isRemote) {
        //Prevent dupes
        if (satellites.containsKey(satellite.getId())) {
            satellites.remove(satellite.getId());
            tickingSatellites.remove(satellite.getId());
        }

        satellites.put(satellite.getId(), satellite);
        satellite.setDimensionId(world);


        if (satellite.canTick())
            tickingSatellites.put(satellite.getId(), satellite);

        if (!isRemote)
            PacketHandler.sendToAll(new PacketSatellite(satellite));
    }

    /**
     * Really only meant to be used on the client when receiving a packet
     *
     * @param satellite the satellite to add to orbit
     */
    public void addSatellite(SatelliteBase satellite) {
        if (satellites.containsKey(satellite.getId())) {
            satellites.remove(satellite.getId());
            tickingSatellites.remove(satellite.getId());
        }
        satellites.put(satellite.getId(), satellite);

        if (satellite.canTick()) //TODO: check for dupes
            tickingSatellites.put(satellite.getId(), satellite);
    }

    /**
     * Removes the satellite from orbit around this world
     *
     * @param satelliteId ID # for this satellite
     * @return reference to the satellite object
     */
    public SatelliteBase removeSatellite(long satelliteId) {
        SatelliteBase satellite = satellites.remove(satelliteId);

        if (satellite != null && satellite.canTick() && tickingSatellites.containsKey(satelliteId))
            tickingSatellites.get(satelliteId).setDead();

        return satellite;
    }

    /**
     * @param id ID # for this satellite
     * @return a reference to the satelliteBase object given this ID
     */
    public SatelliteBase getSatellite(long id) {
        return satellites.get(id);
    }

    /**
     * Returns all of a dimension's satellites
     *
     * @return a Collection containing all of a dimension's satellites
     */
    public Collection<SatelliteBase> getAllSatellites() {
        return this.satellites.values();
    }

    public Collection<SatelliteBase> getTickingSatellites() {
        return this.tickingSatellites.values();
    }

    //TODO: multithreading

    /**
     * Tick satellites as needed
     */
    public void tick() {

        Iterator<SatelliteBase> iterator = tickingSatellites.values().iterator();
        //System.out.println(":"+tickingSatellites.size());
        while (iterator.hasNext()) {
            SatelliteBase satellite = iterator.next();
            satellite.tickEntity();

            if (satellite.isDead()) {
                iterator.remove();
                satellites.remove(satellite.getId());
                break;//avoid  java.util.ConcurrentModificationException
            }
        }
        updateOrbit();

        //remove water source locks over time
        Iterator<watersourcelocked> iterator_2 = water_source_locked_positions.iterator();
        while (iterator_2.hasNext()) {
            watersourcelocked i = iterator_2.next();
            i.timer -= 1;
            if (i.timer <= 0) {
                BlockPos p = i.pos.getBlockPos();
                iterator_2.remove(); // Safe removal during iteration
                World world = (net.minecraftforge.common.DimensionManager.getWorld(getId()));
                if (world != null) {
                    world.notifyNeighborsOfStateChange(p, world.getBlockState(p).getBlock(), false);
                }
            }
        }

        World world = (net.minecraftforge.common.DimensionManager.getWorld(getId()));
        //world has to be loaded
        if (world != null) {
            TerraformingHelper t = TerraformingHelper.of(world);
            if (t != null) {
                if (t.has_blocks_in_dec_queue()) {
                    //if (new Random().nextInt(100) < 50) {
                    for (int i = 0; i < 5; i++) {
                        BlockPos target = t.get_next_position_decoration(true);
                        if (target != null) {
                            BiomeHandler.do_decoration(world, target, getId());
                        } else break;
                    }
                    //}
                }
            }
        }
    }
    public void add_water_locked_pos(HashedBlockPosition pos) {
        for (watersourcelocked i : water_source_locked_positions) {
            if (i.pos.equals(pos)) {
                i.reset_timer();
                return;
            }
        }
        this.water_source_locked_positions.add(new watersourcelocked(pos));
    }

    /**
     * Advance the live orbital angle to this tick. One law, {@link #orbitThetaAt}, evaluated at now:
     * the sky a player looks at and the address a navigation computer extrapolates to must be the
     * same orbit, or the ship arrives somewhere the planet is not drawn.
     *
     * <p>"Now" is the space clock, and it has to be, because that is the tick every OTHER evaluation
     * of this same law is made at — the address a body reports, the standoff an arrival is priced
     * with, the sky feed a cell publishes. The two agreed by accident while the space clock was
     * simply the overworld's counter and this read a proxy that answered with it; they are separate
     * numbers now, with separate restore points, and the invariant above only survives if both sides
     * read the one clock rather than two that happen to match.</p>
     */
    public void updateOrbit() {
        passport.prevOrbitalTheta = passport.orbitTheta;
        passport.orbitTheta = orbitThetaAt(dev.stannismod.stellurgy.space.SpaceSubsystem.spaceClock());
    }

    /**
     * @return true if this dimension is allowed to have rivers
     */
    public boolean hasRivers() {
        return hasRivers || (AtmosphereTypes.getAtmosphereTypeFromValue(passport.originalAtmosphereDensity).compareTo(AtmosphereTypes.LOW) <= 0 && Temps.getTempFromValue(getAverageTemp()).isInRange(Temps.COLD, Temps.HOT));
    }


    /**
     * Each Planet is assigned a list of biomes that are allowed to spawn there
     *
     * @return List of biomes allowed to spawn on this planet
     */
    public List<BiomeEntry> getBiomes() {
        return allowedBiomes;
    }

    /**
     * Clears the list of allowed biomes and replaces it with the provided list
     *
     * @param biomes
     */
    public void setBiomes(List<Biome> biomes) {
        allowedBiomes.clear();
        addBiomes(biomes);
    }


    /**
     * Used to determine if a biome is allowed to spawn on ANY planet
     *
     * @param biome biome to check
     * @return true if the biome is not allowed to spawn on any Dimension
     */
    public boolean isBiomeblackListed(Biome biome, boolean is_NOT_terraforming) {

        if (!is_NOT_terraforming) {
            String modId = biome.getRegistryName().getResourceDomain();
            if (!StellurgyConfiguration.getCurrentConfig().allowNonStellurgyBiomesInTerraforming) {
                if (!modId.equals("minecraft") && !modId.equals("stellurgy")) {
                    return true;
                }
            }
        }
        if (biome.equals(StellurgyBiomes.spaceBiome)) return true;

        return StellurgyBiomes.instance.getBlackListedBiomes().contains(Biome.getIdForBiome(biome));
    }

    /**
     * @return a list of biomes allowed to spawn in this dimension
     */
    public List<Biome> getViableBiomes(boolean not_terraforming) {
        List<Biome> viableBiomes = new ArrayList<>();

        if (!hasSurface()) {
            return viableBiomes;
        }

        Random random = new Random(System.nanoTime());

        if (getAtmosphereDensity() > AtmosphereTypes.LOW.value && random.nextInt(3) == 0 && not_terraforming) {
            List<Biome> list = new LinkedList<>(StellurgyBiomes.instance.getSingleBiome());

            while (list.size() > 1) {
                Biome biome = list.get(random.nextInt(list.size()));
                Temps temp = Temps.getTempFromValue(passport.averageTemperature);
                if ((biome.getTempCategory() == TempCategory.COLD && temp.isInRange(Temps.FRIGID, Temps.NORMAL)) ||
                        ((biome.getTempCategory() == TempCategory.MEDIUM || biome.getTempCategory() == TempCategory.OCEAN) &&
                                temp.isInRange(Temps.COLD, Temps.HOT)) ||
                        (biome.getTempCategory() == TempCategory.WARM && temp.isInRange(Temps.NORMAL, Temps.HOT))) {
                    viableBiomes.add(biome);
                    return viableBiomes;
                }
                list.remove(biome);
            }
        }


        if (getAtmosphereDensity() <= AtmosphereTypes.LOW.value) {
            viableBiomes.add(StellurgyBiomes.moonBiome);
            viableBiomes.add(StellurgyBiomes.moonBiomeDark);
        } else if (Temps.getTempFromValue(passport.averageTemperature).hotterOrEquals(Temps.TOOHOT)) {
            viableBiomes.add(StellurgyBiomes.hotDryBiome);
            viableBiomes.add(StellurgyBiomes.volcanic);
            viableBiomes.add(StellurgyBiomes.volcanicBarren);
//            viableBiomes.add(Biomes.HELL);
        } else if (Temps.getTempFromValue(passport.averageTemperature).hotterOrEquals(Temps.HOT)) {

            for (Biome biome : Biome.REGISTRY) {
                if (biome != null && (BiomeDictionary.getTypes(biome).contains(BiomeDictionary.Type.HOT) || BiomeDictionary.getTypes(biome).contains(BiomeDictionary.Type.OCEAN)) && !isBiomeblackListed(biome, not_terraforming)) {
                    viableBiomes.add(biome);
                }
            }
        } else if (Temps.getTempFromValue(passport.averageTemperature).hotterOrEquals(Temps.NORMAL)) {
            for (Biome biome : Biome.REGISTRY) {
                if (biome != null && !BiomeDictionary.getTypes(biome).contains(BiomeDictionary.Type.COLD) && !isBiomeblackListed(biome, not_terraforming)) {
                    viableBiomes.add(biome);
                }
            }
            //if (not_terraforming)
            //viableBiomes.addAll(BiomeDictionary.getBiomes(BiomeDictionary.Type.OCEAN));
        } else if (Temps.getTempFromValue(passport.averageTemperature).hotterOrEquals(Temps.COLD)) {
            for (Biome biome : Biome.REGISTRY) {
                if (biome != null && !BiomeDictionary.getTypes(biome).contains(BiomeDictionary.Type.HOT) && !isBiomeblackListed(biome, not_terraforming)) {
                    viableBiomes.add(biome);
                }
            }
            //if (not_terraforming)
            //viableBiomes.addAll(BiomeDictionary.getBiomes(BiomeDictionary.Type.OCEAN));
        } else if (Temps.getTempFromValue(passport.averageTemperature).hotterOrEquals(Temps.FRIGID)) {

            for (Biome biome : Biome.REGISTRY) {
                if (biome != null && BiomeDictionary.getTypes(biome).contains(BiomeDictionary.Type.COLD) && !isBiomeblackListed(biome, not_terraforming)) {
                    viableBiomes.add(biome);
                }
            }
        } else {
            for (Biome biome : Biome.REGISTRY) {
                if (biome != null && BiomeDictionary.getTypes(biome).contains(BiomeDictionary.Type.COLD) && !isBiomeblackListed(biome, not_terraforming)) {
                    viableBiomes.add(biome);
                }
            }
        }

        int maxBiomesPerPlanet = StellurgyConfiguration.getCurrentConfig().maxBiomesPerPlanet;
        if (viableBiomes.size() > maxBiomesPerPlanet) {
            viableBiomes = ZUtils.copyRandomElements(viableBiomes, maxBiomesPerPlanet);
        }

        if (getAtmosphereDensity() > AtmosphereTypes.HIGHPRESSURE.value && Temps.getTempFromValue(passport.averageTemperature).isInRange(Temps.NORMAL, Temps.HOT))
            viableBiomes.addAll(StellurgyBiomes.instance.getHighPressureBiomes());

        return viableBiomes;
    }

    /**
     * Adds a biome and weight to the list for craters
     *
     * @param biome     biome to be added as viable
     * @param frequency frequency, with 100 as max (and default), for craters to spawn in this biome
     */
    public void addCraterBiomeWeight(Biome biome, int frequency) {
        ArrayList<BiomeEntry> biomes = new ArrayList<>();
        biomes.add(new BiomeEntry(biome, Math.min(Math.max(0, frequency), 100)));
        craterBiomeWeights.addAll(biomes);
    }

    /**
     * Gets the list of crater frequency biomes
     *
     * @return list of crater biomes + frequency in BiomeEntry format (0-100 weight)
     */
    public List<BiomeEntry> getCraterBiomeWeights() {
        return craterBiomeWeights;
    }

    /**
     * Adds a biome to the list of biomes allowed to spawn on this planet
     *
     * @param biome biome to be added as viable
     */
    public void addBiomeWeighted(Biome biome, int weight) {
        ArrayList<BiomeEntry> biomes = new ArrayList<>();
        biomes.add(new BiomeEntry(biome, weight));
        allowedBiomes.addAll(biomes);
    }

    /**
     * Adds a biome to the list of biomes allowed to spawn on this planet
     *
     * @param biome biome to be added as viable
     */
    public void addBiome(Biome biome) {
        ArrayList<Biome> biomes = new ArrayList<>();
        biomes.add(biome);
        allowedBiomes.addAll(getBiomesEntries(biomes));
    }

    /**
     * Adds a biome to the list of biomes allowed to spawn on this planet
     *
     * @param biomeId biome to be added as viable
     * @return true if the biome was added successfully, false otherwise
     */
    public boolean addBiome(int biomeId) {

        Biome biome = Biome.getBiome(biomeId);
        if (biomeId == 0 || Biome.getIdForBiome(biome) != 0) {
            List<Biome> biomes = new ArrayList<>();
            biomes.add(biome);
            allowedBiomes.addAll(getBiomesEntries(biomes));
            return true;
        }
        return false;
    }

    /**
     * Adds a list of biomes to the allowed list of biomes for this planet
     *
     * @param biomes
     */
    public void addBiomes(List<Biome> biomes) {
        //TODO check for duplicates
        allowedBiomes.addAll(getBiomesEntries(biomes));
    }

    public void setBiomeEntries(List<BiomeEntry> biomes) {
        //If list is itself DO NOT CLEAR IT
        if (biomes != allowedBiomes) {
            allowedBiomes.clear();
            allowedBiomes.addAll(biomes);
        }
    }

    /**
     * Adds all biomes of this type to the list of biomes allowed to generate
     *
     * @param type
     */
    public void addBiomeType(BiomeDictionary.Type type) {

        ArrayList<Biome> entryList = new ArrayList<>(BiomeDictionary.getBiomes(type));

        //Neither are acceptable on planets
        entryList.remove(Biome.getBiome(8));
        entryList.remove(Biome.getBiome(9));

        //Make sure we don't add double entries
        Iterator<Biome> iter = entryList.iterator();
        while (iter.hasNext()) {
            Biome nextBiome = iter.next();
            for (BiomeEntry entry : allowedBiomes) {
                if (BiomeDictionary.areSimilar(entry.biome, nextBiome))
                    iter.remove();
            }

        }
        allowedBiomes.addAll(getBiomesEntries(entryList));

    }

    /**
     * Removes all biomes of this type from the list of biomes allowed to generate
     *
     * @param type
     */
    public void removeBiomeType(BiomeDictionary.Type type) {
        for (Biome biome : Biome.REGISTRY) {
            allowedBiomes.removeIf(biomeEntry -> BiomeDictionary.areSimilar(biomeEntry.biome, biome));
        }

    }

    /**
     * Gets a list of BiomeEntries allowed to spawn in this dimension
     *
     * @param biomeIds
     * @return the list of BiomeEntries
     */
    private ArrayList<BiomeEntry> getBiomesEntries(List<Biome> biomeIds) {

        ArrayList<BiomeEntry> biomeEntries = new ArrayList<>();

        for (Biome biomes : biomeIds) {
			/*if(biomes == Biome.desert) {
				biomeEntries.add(new BiomeEntry(BiomeGenBase.desert, 30));
				continue;
			}
			else if(biomes == BiomeGenBase.savanna) {
				biomeEntries.add(new BiomeEntry(BiomeGenBase.savanna, 20));
				continue;
			}
			else if(biomes == BiomeGenBase.plains) {
				biomeEntries.add(new BiomeEntry(BiomeGenBase.plains, 10));
				continue;
			}*/

            boolean notFound = true;

            label:

            for (BiomeManager.BiomeType types : BiomeManager.BiomeType.values()) {
                for (BiomeEntry entry : BiomeManager.getBiomes(types)) {
                    if (biomes == null)
                        Stellurgy.logger.warn("Null biomes loaded for DIMID: " + this.getId());
                    else if (entry.biome.equals(biomes)) {
                        biomeEntries.add(entry);
                        notFound = false;

                        break label;
                    }
                }
            }

            if (notFound && biomes != null) {
                biomeEntries.add(new BiomeEntry(biomes, 30));
            }
        }

        return biomeEntries;
    }

    public void initDefaultAttributes() {
        if (Temps.getTempFromValue(getAverageTemp()).hotterOrEquals(Temps.TOOHOT))
            setOceanBlock(Blocks.LAVA.getDefaultState());

        //Add planet Properties
        passport.initDefaultGenFlags();
    }


    private void readFromTechnicalNBT(NBTTagCompound nbt) {
        NBTTagList list;
        if (nbt.hasKey("beaconLocations")) {
            list = nbt.getTagList("beaconLocations", NBT.TAG_INT_ARRAY);

            for (int i = 0; i < list.tagCount(); i++) {
                int[] location = list.getIntArrayAt(i);
                beaconLocations.add(new HashedBlockPosition(location[0], location[1], location[2]));
            }
            // No global add on load any more. What a beacon taught is held by the bodies it taught,
            // in their own saved known-sets, so re-announcing this place to the whole game at every
            // load would put back exactly the reach the scoping removed. A world whose beacons
            // predate the local sets simply has nothing recorded - 0.1.0 carries no old saves.
        } else
            beaconLocations.clear();

        //Satellites

        if (nbt.hasKey("satallites")) {
            NBTTagCompound allSatelliteNBT = nbt.getCompoundTag("satallites");

            for (String keyObject : allSatelliteNBT.getKeySet()) {
                Long longKey = Long.parseLong(keyObject);

                NBTTagCompound satelliteNBT = allSatelliteNBT.getCompoundTag(keyObject);

                if (satellites.containsKey(longKey)) {
                    satellites.get(longKey).readFromNBT(satelliteNBT);
                } else {
                    SatelliteBase satellite = SatelliteRegistry.createFromNBT(satelliteNBT);

                    // Unknown/unresolvable dataType → createFromNBT returns null;
                    // drop the satellite. Never put a null into the satellites map —
                    // it would NPE the next world save (writeToNBT iterates the map
                    // unguarded). See C002/C155.
                    if (satellite == null) {
                        Stellurgy.logger.warn("Satellite with unknown/bad dataType detected (key="
                                + longKey + "), dropping");
                    } else {
                        satellites.put(longKey, satellite);

                        if (satellite.canTick()) {
                            tickingSatellites.put(satellite.getId(), satellite);
                        }
                    }
                }
            }
        }
    }

    public void readFromNBT(NBTTagCompound nbt) {

        NBTTagList list;

        // Cleared first: this object is reused across loads, and a merge would make a body remember
        // what a previous save taught it.
        passport.locallyKnownPlanets.clear();
        for (int dimId : nbt.getIntArray("locallyKnownPlanets")) {
            passport.locallyKnownPlanets.add(dimId);
        }

        if (nbt.hasKey("skyColor")) {
            list = nbt.getTagList("skyColor", NBT.TAG_FLOAT);
            skyColor = new float[list.tagCount()];
            for (int f = 0; f < list.tagCount(); f++) {
                skyColor[f] = list.getFloatAt(f);
            }
        }

        if (nbt.hasKey("ringColor")) {
            list = nbt.getTagList("ringColor", NBT.TAG_FLOAT);
            ringColor = new float[list.tagCount()];
            for (int f = 0; f < list.tagCount(); f++) {
                ringColor[f] = list.getFloatAt(f);
            }
        }

        if (nbt.hasKey("sunriseSunsetColors")) {
            list = nbt.getTagList("sunriseSunsetColors", NBT.TAG_FLOAT);
            sunriseSunsetColors = new float[list.tagCount()];
            for (int f = 0; f < list.tagCount(); f++) {
                sunriseSunsetColors[f] = list.getFloatAt(f);
            }
        }

        if (nbt.hasKey("fogColor")) {
            list = nbt.getTagList("fogColor", NBT.TAG_FLOAT);
            fogColor = new float[list.tagCount()];
            for (int f = 0; f < list.tagCount(); f++) {
                fogColor[f] = list.getFloatAt(f);
            }
        }

        // Biomes persist by registry NAME, so a modpack's biome-id table cannot re-point them.
        if (nbt.hasKey("biomeNames", NBT.TAG_LIST)) {

            NBTTagList biomeNames = nbt.getTagList("biomeNames", NBT.TAG_STRING);
            int[] biomeWeights = nbt.getIntArray("weights");

            List<BiomeEntry> biomesList = new ArrayList<>();

            for (int i = 0; i < biomeNames.tagCount(); i++) {
                String biomeNameString = biomeNames.getStringTagAt(i);
                int weight = i < biomeWeights.length ? biomeWeights[i] : 30;

                try {
                    ResourceLocation biomeName = new ResourceLocation(biomeNameString);
                    Biome biome = Biome.REGISTRY.getObject(biomeName);

                    if (biome != null && biome.getRegistryName() != null && biome.getRegistryName().equals(biomeName)) {
                        biomesList.add(new BiomeEntry(biome, weight));
                    } else {
                        Stellurgy.logger.warn("Unknown biome registry name '" + biomeNameString + "' for DIMID " + getId() + ", skipping");
                    }
                } catch (RuntimeException e) {
                    Stellurgy.logger.warn("Invalid biome registry name '" + biomeNameString + "' for DIMID " + getId() + ", skipping");
                }
            }

            allowedBiomes.clear();
            allowedBiomes.addAll(biomesList);

            if (allowedBiomes.isEmpty()) {
                Stellurgy.logger.error("No valid biomeNames resolved for DIMID " + getId() + ". This planet has an empty allowed biome list.");
            }
        }

        // Crater biomes persist by registry NAME, as the planet's biomes do.
        if (nbt.hasKey("craterBiomeNames", NBT.TAG_LIST)) {

            craterBiomeWeights.clear();
            NBTTagList craterNames = nbt.getTagList("craterBiomeNames", NBT.TAG_STRING);
            int[] biomeWeights = nbt.getIntArray("craterWeights");
            List<BiomeEntry> biomesList = new ArrayList<>();

            for (int i = 0; i < craterNames.tagCount(); i++) {
                String biomeNameString = craterNames.getStringTagAt(i);
                int weight = i < biomeWeights.length ? biomeWeights[i] : 30;

                try {
                    ResourceLocation biomeName = new ResourceLocation(biomeNameString);
                    Biome biome = Biome.REGISTRY.getObject(biomeName);

                    if (biome != null && biome.getRegistryName() != null && biome.getRegistryName().equals(biomeName)) {
                        biomesList.add(new BiomeEntry(biome, weight));
                    } else {
                        Stellurgy.logger.warn("Unknown crater biome registry name '" + biomeNameString + "' for DIMID " + getId() + ", skipping");
                    }
                } catch (RuntimeException e) {
                    Stellurgy.logger.warn("Invalid crater biome registry name '" + biomeNameString + "' for DIMID " + getId() + ", skipping");
                }
            }

            craterBiomeWeights.addAll(biomesList);
        }

        if (nbt.hasKey("laserDrillOres")) {
            laserDrillOres.clear();
            list = nbt.getTagList("laserDrillOres", NBT.TAG_COMPOUND);
            for (NBTBase entry : list) {
                assert entry instanceof NBTTagCompound;
                laserDrillOres.add(new ItemStack((NBTTagCompound) entry));
            }
        }

        if (nbt.hasKey("laserDrillOresRaw")) {
            laserDrillOresRaw = nbt.getString("laserDrillOresRaw");
        }

        if (nbt.hasKey("geodeOres")) {
            geodeOres.clear();
            list = nbt.getTagList("geodeOres", NBT.TAG_STRING);
            for (NBTBase entry : list) {
                assert entry instanceof NBTTagString;
                geodeOres.add(((NBTTagString) entry).getString());
            }
        }

        if (nbt.hasKey("craterOres")) {
            craterOres.clear();
            list = nbt.getTagList("craterOres", NBT.TAG_STRING);
            for (NBTBase entry : list) {
                assert entry instanceof NBTTagString;
                craterOres.add(((NBTTagString) entry).getString());
            }
        }

        if (nbt.hasKey("artifacts")) {
            passport.requiredArtifacts.clear();
            list = nbt.getTagList("artifacts", NBT.TAG_COMPOUND);
            for (NBTBase entry : list) {
                assert entry instanceof NBTTagCompound;
                passport.requiredArtifacts.add(new ItemStack((NBTTagCompound) entry));
            }
        }

        passport.gravitationalMultiplier = nbt.getFloat("gravitationalMultiplier");
        // Bulk properties, written only when stated: an absent key leaves the sentinel, so a world
        // saved before planets had a mass reloads with exactly the gravity it already had.
        passport.mass = nbt.hasKey("mass") ? nbt.getDouble("mass") : BULK_UNSET;
        passport.radius = nbt.hasKey("radius") ? nbt.getDouble("radius") : BULK_UNSET;
        passport.albedo = nbt.hasKey("albedo") ? nbt.getDouble("albedo") : dev.stannismod.stellurgy.universe.PlanetTypePreset.EARTH_ALBEDO;
        passport.gravityAuthored = nbt.getBoolean("gravityAuthored");
        passport.tidallyLocked = nbt.getBoolean("tidallyLocked");
        passport.metallicity = nbt.hasKey("metallicity") ? nbt.getDouble("metallicity") : 1d;
        passport.scaledOreCache = null;
        passport.scaledOreCacheFor = Double.NaN;
        passport.orbitalDist = nbt.getLong("orbitalDist");
        passport.orbitTheta = nbt.getDouble("orbitTheta");
        passport.baseOrbitTheta = nbt.getDouble("baseOrbitTheta");
        passport.orbitalPhi = nbt.getDouble("orbitPhi");
        passport.rotationalPhi = nbt.getDouble("rotationalPhi");
        passport.isRetrograde = nbt.getBoolean("isRetrograde");
        colorOverride = nbt.getBoolean("colorOverride");
        passport.air = AirState.readFromNBT(nbt.getCompoundTag("air"));
        passport.originalAtmosphereDensity = nbt.getInteger("originalAtmosphereDensity");

        passport.peakInsolationMultiplier = nbt.getDouble("peakInsolationMultiplier");
        passport.peakInsolationMultiplierWithoutAtmosphere = nbt.getDouble("peakInsolationMultiplierWithoutAtmosphere");
        passport.averageTemperature = nbt.getInteger("avgTemperature");
        passport.rotationalPeriod = nbt.getInteger("rotationalPeriod");
        name = nbt.getString("name");
        customIcon = nbt.getString("icon");
        isNativeDimension = nbt.getBoolean("isNative");
        passport.isGasGiant = nbt.getBoolean("isGasGiant");
        passport.climateChanges = nbt.getLong("climateChanges");
        hasRings = nbt.getBoolean("hasRings");
        ringAngle = nbt.getInteger("ringAngle");
        passport.seaLevel = nbt.getInteger("sealevel");
        // Absent key -> no per-dim override (fall back to the global config), so default planets
        // round-trip unchanged (the originalAtmosphereDensity guarded-read pattern).
        passport.orbitHeight = nbt.hasKey("orbitHeight", NBT.TAG_INT)
                ? nbt.getInteger("orbitHeight") : ORBIT_HEIGHT_UNSET;
        //target_sea_level = nbt.getInteger("target_sea_level");
        generatorType = nbt.getInteger("genType");
        terrainSource = nbt.hasKey("terrainSource") ? TerrainSource.byName(nbt.getString("terrainSource")) : TerrainSource.NATIVE;
        terrainWorldType = nbt.getString("terrainWorldType");
        terrainTemplate = nbt.getString("terrainTemplate");
        terrainGeneratorOptions = nbt.getString("terrainGeneratorOptions");
        passport.canGenerateCraters = nbt.getBoolean("canGenerateCraters");
        passport.canGenerateGeodes = nbt.getBoolean("canGenerateGeodes");
        passport.canGenerateStructures = nbt.getBoolean("canGenerateStructures");
        passport.canGenerateVolcanoes = nbt.getBoolean("canGenerateVolcanos");
        passport.canGenerateCaves = nbt.getBoolean("canGenerateCaves");
        hasRivers = nbt.getBoolean("hasRivers");
        //also clamp nbt load
        if (nbt.hasKey("geodeFrequencyMultiplier", NBT.TAG_FLOAT))
            setGeodeMultiplier(nbt.getFloat("geodeFrequencyMultiplier"));
        if (nbt.hasKey("craterFrequencyMultiplier", NBT.TAG_FLOAT))
            setCraterMultiplier(nbt.getFloat("craterFrequencyMultiplier"));
        if (nbt.hasKey("volcanoFrequencyMultiplier", NBT.TAG_FLOAT))
            setVolcanoMultiplier(nbt.getFloat("volcanoFrequencyMultiplier"));

        // Custom weather info
        if (nbt.hasKey("rainStartLength", NBT.TAG_INT))
            setRainStartLength(nbt.getInteger("rainStartLength"));
        if (nbt.hasKey("thunderStartLength", NBT.TAG_INT))
            setThunderStartLength(nbt.getInteger("thunderStartLength"));
        if (nbt.hasKey("rainProlongationLength", NBT.TAG_INT))
            setRainProlongationLength(nbt.getInteger("rainProlongationLength"));
        if (nbt.hasKey("thunderProlongationLength", NBT.TAG_INT))
            setThunderProlongationLength(nbt.getInteger("thunderProlongationLength"));

        if (nbt.hasKey("rainMarker", NBT.TAG_INT))
            setRainMarker(nbt.getInteger("rainMarker"));
        if (nbt.hasKey("thunderMarker", NBT.TAG_INT))
            setThunderMarker(nbt.getInteger("thunderMarker"));
        if (nbt.hasKey("acidicRain"))
            setAcidicRain(nbt.getBoolean("acidicRain"));

        // Sanity clamp
        if (getRainStartLength() <= 0) setRainStartLength(WEATHER_START_LENGTH);
        if (getThunderStartLength() <= 0) setThunderStartLength(WEATHER_START_LENGTH);
        if (getRainProlongationLength() <= 0) setRainProlongationLength(WEATHER_PROLONGATION_LENGTH);
        if (getThunderProlongationLength() <= 0) setThunderProlongationLength(WEATHER_PROLONGATION_LENGTH);
        // Clamp markers to documented range
        setRainMarker(MathHelper.clamp(getRainMarker(), -1, 1));
        setThunderMarker(MathHelper.clamp(getThunderMarker(), -1, 1));


        //Hierarchy
        if (nbt.hasKey("childrenPlanets")) {
            for (int i : nbt.getIntArray("childrenPlanets"))
                childPlanets.add(i);
        }

        //Note: parent planet must be set before setting the star otherwise it would cause duplicate planets in the StellarBody's array
        parentPlanet = nbt.getInteger("parentPlanet");
        this.setStar(DimensionManager.getInstance().getStar(nbt.getInteger("starId")));

        if (nbt.hasKey("oceanBlock")) {
            Block block = Block.REGISTRY.getObject(new ResourceLocation(nbt.getString("oceanBlock")));
            if (block == Blocks.AIR) {
                oceanBlock = null;
            } else {
                int meta = nbt.getInteger("oceanBlockMeta");
                oceanBlock = block.getStateFromMeta(meta);
            }
        } else
            oceanBlock = null;

        if (nbt.hasKey("fillBlock")) {
            Block block = Block.REGISTRY.getObject(new ResourceLocation(nbt.getString("fillBlock")));
            if (block == Blocks.AIR) {
                fillerBlock = null;
            } else {
                int meta = nbt.getInteger("fillBlockMeta");
                fillerBlock = block.getStateFromMeta(meta);
            }
        } else
            fillerBlock = null;


        readFromTechnicalNBT(nbt);
    }



    private void writeTechnicalNBT(NBTTagCompound nbt) {
        NBTTagList list;
        if (!beaconLocations.isEmpty()) {
            list = new NBTTagList();

            for (HashedBlockPosition pos : beaconLocations) {
                list.appendTag(new NBTTagIntArray(new int[]{pos.x, pos.y, pos.z}));
            }
            nbt.setTag("beaconLocations", list);
        }

        //Satellites

        if (!satellites.isEmpty()) {
            NBTTagCompound allSatelliteNBT = new NBTTagCompound();
            for (Entry<Long, SatelliteBase> entry : satellites.entrySet()) {
                NBTTagCompound satelliteNBT = new NBTTagCompound();

                entry.getValue().writeToNBT(satelliteNBT);
                allSatelliteNBT.setTag(entry.getKey().toString(), satelliteNBT);
            }
            nbt.setTag("satallites", allSatelliteNBT);
        }   }

    /** Teach this body about {@code dimId}. Idempotent. */
    public void discoverPlanet(int dimId) {
        passport.discoverPlanet(dimId);
    }

    /** Whether THIS body knows {@code dimId} - the local half of the gate, with no global fallback. */
    public boolean isPlanetKnownHere(int dimId) {
        return passport.isPlanetKnownHere(dimId);
    }

    /** What this body knows, for readers that need the whole set (GUI, sync, tests). */
    public Set<Integer> getLocallyKnownPlanets() {
        return passport.getLocallyKnownPlanets();
    }

    public void writeToNBT(NBTTagCompound nbt) {
        NBTTagList list;

        if (!passport.locallyKnownPlanets.isEmpty()) {
            int[] known = new int[passport.locallyKnownPlanets.size()];
            int k = 0;
            for (int dimId : passport.locallyKnownPlanets) {
                known[k++] = dimId;
            }
            nbt.setIntArray("locallyKnownPlanets", known);
        }

        if (skyColor != null) {
            list = new NBTTagList();
            for (float f : skyColor) {
                list.appendTag(new NBTTagFloat(f));
            }
            nbt.setTag("skyColor", list);
        }

        if (sunriseSunsetColors != null) {
            list = new NBTTagList();
            for (float f : sunriseSunsetColors) {
                list.appendTag(new NBTTagFloat(f));
            }
            nbt.setTag("sunriseSunsetColors", list);
        }

        list = new NBTTagList();
        for (float f : fogColor) {
            list.appendTag(new NBTTagFloat(f));
        }
        nbt.setTag("fogColor", list);

        nbt.setInteger("ringAngle", ringAngle);
        list = new NBTTagList();
        for (float f : ringColor) {
            list.appendTag(new NBTTagFloat(f));
        }
        nbt.setTag("ringColor", list);


        // Only save planet-generation biomes for Stellurgy-owned dimensions with real surfaces.
        // Non-native dimensions are metadata/proxies, and gas giants/stars do not use biome generation.
        if (isNativeDimension && hasSurface() && !allowedBiomes.isEmpty()) {
            NBTTagList biomeNames = new NBTTagList();
            int[] weights = new int[allowedBiomes.size()];
            int validCount = 0;

            for (BiomeEntry entry : allowedBiomes) {
                ResourceLocation biomeName = entry.biome != null ? Biome.REGISTRY.getNameForObject(entry.biome) : null;

                if (biomeName != null) {
                    biomeNames.appendTag(new NBTTagString(biomeName.toString()));
                    weights[validCount] = entry.itemWeight;
                    validCount++;
                } else {
                    Stellurgy.logger.warn("Cannot save unnamed/null biome for DIMID " + getId() + ", skipping");
                }
            }

            if (!biomeNames.hasNoTags()) {
                if (validCount != weights.length) {
                    weights = Arrays.copyOf(weights, validCount);
                }

                nbt.setTag("biomeNames", biomeNames);
                nbt.setIntArray("weights", weights);
            }
        }

        // Persist crater biomes by registry NAME (craterBiomeNames), matching
        // allowedBiomes, so the save survives biome-ID drift across modpack/version
        // changes (findings C043/C044). Null/unnamed biomes are skipped, not written.
        if (!craterBiomeWeights.isEmpty()) {
            NBTTagList craterNames = new NBTTagList();
            int[] weights = new int[craterBiomeWeights.size()];
            int validCount = 0;
            for (BiomeEntry entry : craterBiomeWeights) {
                ResourceLocation biomeName = entry.biome != null ? Biome.REGISTRY.getNameForObject(entry.biome) : null;
                if (biomeName != null) {
                    craterNames.appendTag(new NBTTagString(biomeName.toString()));
                    weights[validCount] = entry.itemWeight;
                    validCount++;
                } else {
                    Stellurgy.logger.warn("Cannot save unnamed/null crater biome for DIMID " + getId() + ", skipping");
                }
            }

            if (!craterNames.hasNoTags()) {
                if (validCount != weights.length) {
                    weights = Arrays.copyOf(weights, validCount);
                }

                nbt.setTag("craterBiomeNames", craterNames);
                nbt.setIntArray("craterWeights", weights);
            }
        }

        if (!laserDrillOres.isEmpty()) {
            list = new NBTTagList();
            for (ItemStack ore : laserDrillOres) {
                NBTTagCompound entry = new NBTTagCompound();
                ore.writeToNBT(entry);
                list.appendTag(entry);
            }
            nbt.setTag("laserDrillOres", list);
        }

        if (laserDrillOresRaw != null) {
            nbt.setTag("laserDrillOresRaw", new NBTTagString(laserDrillOresRaw));
        }

        if (!geodeOres.isEmpty()) {
            list = new NBTTagList();
            for (String ore : geodeOres) {
                list.appendTag(new NBTTagString(ore));
            }
            nbt.setTag("geodeOres", list);
        }

        if (!craterOres.isEmpty()) {
            list = new NBTTagList();
            for (String ore : craterOres) {
                list.appendTag(new NBTTagString(ore));
            }
            nbt.setTag("craterOres", list);
        }

        if (!passport.requiredArtifacts.isEmpty()) {
            list = new NBTTagList();
            for (ItemStack ore : passport.requiredArtifacts) {
                NBTTagCompound entry = new NBTTagCompound();
                ore.writeToNBT(entry);
                list.appendTag(entry);
            }
            nbt.setTag("artifacts", list);
        }

        nbt.setInteger("starId", starId);
        nbt.setFloat("gravitationalMultiplier", passport.gravitationalMultiplier);
        // Non-default-only, the terrainSource idiom: a planet that never stated a mass writes no mass
        // key, so its NBT stays byte-identical to what it wrote before bulk properties existed.
        if (passport.mass > BULK_UNSET) {
            nbt.setDouble("mass", passport.mass);
        }
        if (passport.radius > BULK_UNSET) {
            nbt.setDouble("radius", passport.radius);
        }
        if (passport.albedo != dev.stannismod.stellurgy.universe.PlanetTypePreset.EARTH_ALBEDO) {
            nbt.setDouble("albedo", passport.albedo);
        }
        if (passport.gravityAuthored) {
            nbt.setBoolean("gravityAuthored", true);
        }
        if (passport.tidallyLocked) {
            nbt.setBoolean("tidallyLocked", true);
        }
        if (passport.metallicity != 1d) {
            nbt.setDouble("metallicity", passport.metallicity);
        }
        nbt.setLong("orbitalDist", passport.orbitalDist);
        nbt.setDouble("orbitTheta", passport.orbitTheta);
        nbt.setDouble("baseOrbitTheta", passport.baseOrbitTheta);
        nbt.setDouble("orbitPhi", passport.orbitalPhi);
        nbt.setDouble("rotationalPhi", passport.rotationalPhi);
        nbt.setBoolean("isRetrograde", passport.isRetrograde);
        nbt.setBoolean("colorOverride", colorOverride);
        NBTTagCompound airTag = new NBTTagCompound();
        passport.air.writeToNBT(airTag);
        nbt.setTag("air", airTag);
        nbt.setInteger("originalAtmosphereDensity", passport.originalAtmosphereDensity);
        nbt.setDouble("peakInsolationMultiplier", passport.peakInsolationMultiplier);
        nbt.setDouble("peakInsolationMultiplierWithoutAtmosphere", passport.peakInsolationMultiplierWithoutAtmosphere);
        nbt.setInteger("avgTemperature", passport.averageTemperature);
        nbt.setInteger("rotationalPeriod", passport.rotationalPeriod);
        nbt.setString("name", name);
        nbt.setString("icon", customIcon);
        nbt.setBoolean("isNative", isNativeDimension);
        nbt.setBoolean("isGasGiant", passport.isGasGiant);
        nbt.setLong("climateChanges", passport.climateChanges);
        nbt.setBoolean("hasRings", hasRings);
        nbt.setInteger("sealevel", passport.seaLevel);
        //nbt.setInteger("target_sea_level", target_sea_level);
        // Emit only when overridden so a default planet serialises unchanged (terrainSource pattern).
        if (passport.orbitHeight != ORBIT_HEIGHT_UNSET)
            nbt.setInteger("orbitHeight", passport.orbitHeight);
        nbt.setInteger("genType", generatorType);
        // Emit terrain-source keys only when non-default so a NATIVE planet serialises unchanged.
        if (terrainSource != TerrainSource.NATIVE)
            nbt.setString("terrainSource", terrainSource.name());
        if (!terrainWorldType.isEmpty())
            nbt.setString("terrainWorldType", terrainWorldType);
        if (!terrainTemplate.isEmpty())
            nbt.setString("terrainTemplate", terrainTemplate);
        if (!terrainGeneratorOptions.isEmpty())
            nbt.setString("terrainGeneratorOptions", terrainGeneratorOptions);
        nbt.setBoolean("canGenerateCraters", passport.canGenerateCraters);
        nbt.setBoolean("canGenerateGeodes", passport.canGenerateGeodes);
        nbt.setBoolean("canGenerateStructures", passport.canGenerateStructures);
        nbt.setBoolean("canGenerateVolcanos", passport.canGenerateVolcanoes);
        nbt.setBoolean("canGenerateCaves", passport.canGenerateCaves);
        nbt.setBoolean("hasRivers", hasRivers);
        nbt.setFloat("geodeFrequencyMultiplier", passport.geodeFrequencyMultiplier);
        nbt.setFloat("craterFrequencyMultiplier", passport.craterFrequencyMultiplier);
        nbt.setFloat("volcanoFrequencyMultiplier", passport.volcanoFrequencyMultiplier);

        // Custom weather data
        nbt.setInteger("rainStartLength", getRainStartLength());
        nbt.setInteger("thunderStartLength", getThunderStartLength());
        nbt.setInteger("rainProlongationLength", getRainProlongationLength());
        nbt.setInteger("thunderProlongationLength", getThunderProlongationLength());
        nbt.setInteger("rainMarker", getRainMarker());
        nbt.setInteger("thunderMarker", getThunderMarker());
        nbt.setBoolean("acidicRain", isAcidicRain());

        //Hierarchy
        if (!childPlanets.isEmpty()) {
            Integer[] intList = new Integer[childPlanets.size()];

            NBTTagIntArray childArray = new NBTTagIntArray(ArrayUtils.toPrimitive(childPlanets.toArray(intList)));
            nbt.setTag("childrenPlanets", childArray);
        }

        nbt.setInteger("parentPlanet", parentPlanet);

        if (oceanBlock != null) {
            nbt.setString("oceanBlock", Block.REGISTRY.getNameForObject(oceanBlock.getBlock()).toString());
            nbt.setInteger("oceanBlockMeta", oceanBlock.getBlock().getMetaFromState(oceanBlock));
        }

        if (fillerBlock != null) {
            nbt.setString("fillBlock", Block.REGISTRY.getNameForObject(fillerBlock.getBlock()).toString());
            nbt.setInteger("fillBlockMeta", fillerBlock.getBlock().getMetaFromState(fillerBlock));
        }



        writeTechnicalNBT(nbt);
    }

    /**
     * @return temperature of the planet in Kelvin
     */
    @Override
    public int getAverageTemp() {
        return passport.getAverageTemp();
    }

    /**
     * State this world's surface temperature, in KELVIN — see {@link BodyPassport#setAverageTemp}.
     */
    public void setAverageTemp(int kelvin) {
        passport.setAverageTemp(kelvin);
    }

    /**
     * Recompute the surface temperature from this world's current inputs — its stars, its orbit, its
     * atmosphere and its albedo. See {@link BodyPassport#recalculateTemperature}.
     */
    public void recalculateTemperature() {
        passport.recalculateTemperature(getStar(), getSolarOrbitalDistance(),
                StellurgyConfiguration.getCurrentConfig().planetGreenhouseCeilingAtm);
    }

    public IBlockState getOceanBlock() {
        return oceanBlock;
    }

    public void setOceanBlock(IBlockState block) {
        oceanBlock = block;
    }

    public IBlockState getStoneBlock() {
        return fillerBlock;
    }

    public void setStoneBlock(IBlockState block) {
        fillerBlock = block;
    }

    /**
     * Function for calculating atmosphere thinning with respect to height, normalized
     *
     * @param y
     * @return the density of the atmosphere at the given height
     */
    public float getAtmosphereDensityAtHeight(double y) {
        return passport.getAtmosphereDensityAtHeight(y);
    }

    /**
     * Gets the fog color at a given altitude, used to assist the illusion of thinning atmosphere
     *
     * @param y        y-height
     * @param fogColor current fog color at this location
     * @return
     */
    public float[] getFogColorAtHeight(double y, Vec3d fogColor) {
        return passport.getFogColorAtHeight(y, fogColor);
    }

    public boolean isHabitable() {
        return passport.isHabitable();
    }

    /**
     * This body's position in its system RIGHT NOW, in orbit-units:
     * {@code (d·cos θ, d·sin φ, d·sin θ)}, read from the live angle {@link #updateOrbit()} maintains.
     * Same formula and same units as {@link #getPlanetPositionAt} — see there for both.
     */
    public double[] getPlanetPosition() {
        return passport.getPlanetPosition();
    }

    /**
     * Where this body sits at world tick {@code worldTick}, in orbit-units — the ephemeris the
     * navigation computer extrapolates with, and what {@code SystemContent} turns into the body's
     * addressable CELL. Formula and units: {@link BodyPassport#positionFor}.
     */
    public double[] getPlanetPositionAt(long worldTick) {
        return passport.positionFor(orbitThetaAt(worldTick));
    }

    /**
     * This body's day: its {@code rotationalPeriod} as the solar day, against the orbit that carries it round
     * its star — its own for a planet, its planet's for a moon. A body with no star to go round has a solar
     * day equal to its sidereal turn. The turn itself is {@link BodyPassport#solarDay}; the carrier whose
     * orbit it is measured against is this class's to resolve.
     */
    public dev.stannismod.stellurgy.environment.SolarDay solarDay() {
        DimensionProperties carrier = this;
        while (carrier.isMoon() && carrier.getParentProperties() != null) {
            carrier = carrier.getParentProperties();
        }
        StellarBody host = carrier.getStar();
        double starOrbitTicks = host == null ? Double.POSITIVE_INFINITY
                : AstronomicalBodyHelper.TICKS_PER_DAY * AstronomicalBodyHelper.getOrbitalPeriod(carrier.passport.orbitalDist,
                        host.getMass());
        return passport.solarDay(starOrbitTicks, carrier.passport.isRetrograde, carrier.orbitThetaAt(0L));
    }

    /**
     * The length of this body's turn against the stars, ticks, whichever way it turns — what its
     * {@link #solarDay()} implies; {@link Integer#MAX_VALUE} for a body that does not turn at all.
     */
    public int siderealPeriodTicks() {
        double sidereal = Math.abs(solarDay().rotation().siderealTicks());
        return sidereal >= Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) Math.round(sidereal);
    }

    /**
     * This body's orbital angle (radians) at world tick {@code worldTick} — the same law
     * {@link #updateOrbit()} applies to the live field, evaluated at an arbitrary time instead of
     * now. This is what lets a navigation computer aim at where a body WILL BE when the ship leaves
     * hyperspace rather than where it was when the pilot pressed the button. The angle law itself is
     * {@link BodyPassport#orbitThetaAt}; the masses it is evaluated against are this class's to
     * resolve.
     */
    public double orbitThetaAt(long worldTick) {
        if (isMoon() && getParentProperties() != null) {
            return passport.moonOrbitThetaAt(worldTick,
                    (float) getParentProperties().getOrbitalMass());
        }
        StellarBody host = getStar();
        if (host != null) {
            return passport.orbitThetaAt(worldTick, host.getMass());
        }
        return passport.orbitThetaFromRaw(0d);
    }

    public int getStarId() {
        return starId;
    }

    @Override
    public String toString() {
        return String.format("Dimension ID: %d.  Dimension Name: %s.  Parent Star %d ", getId(), getName(), getStarId());
    }

    @Override
    public double getOrbitTheta() {
        return passport.orbitTheta;
    }

    @Override
    public long getOrbitalDist() {
        return passport.orbitalDist;
    }

    // Raw reads and writes of the passport's orbital numbers, for the callers that used to reach the
    // fields directly. Plain stores, exactly the semantics those fields had.

    public double getPrevOrbitalTheta() {
        return passport.prevOrbitalTheta;
    }

    public double getOrbitalPhi() {
        return passport.orbitalPhi;
    }

    public double getRotationalPhi() {
        return passport.rotationalPhi;
    }

    public double getBaseOrbitTheta() {
        return passport.baseOrbitTheta;
    }

    public boolean isRetrograde() {
        return passport.isRetrograde;
    }

    public int getRotationalPeriod() {
        return passport.rotationalPeriod;
    }

    public void setBaseOrbitTheta(double baseOrbitTheta) {
        passport.baseOrbitTheta = baseOrbitTheta;
    }

    public void setOrbitTheta(double orbitTheta) {
        passport.orbitTheta = orbitTheta;
    }

    public void setOrbitalPhi(double orbitalPhi) {
        passport.orbitalPhi = orbitalPhi;
    }

    public void setRetrograde(boolean retrograde) {
        passport.isRetrograde = retrograde;
    }

    public void setRotationalPeriod(int rotationalPeriod) {
        passport.rotationalPeriod = rotationalPeriod;
    }

    public int getSeaLevel() {
        return passport.getSeaLevel();
    }

    public void setSeaLevel(int sealevel) {
        passport.setSeaLevel(sealevel);
    }

    /**
     * The atmosphere&harr;orbit line of this dimension (blocks of world Y) — see
     * {@link BodyPassport#orbitLine} for the contract.
     */
    public OptionalInt orbitLine() {
        return passport.orbitLine();
    }

    /** Set the per-dim orbit height, or {@link BodyPassport#ORBIT_HEIGHT_UNSET} to derive it from the body. */
    public void setOrbitHeight(int height) {
        passport.setOrbitHeight(height);
    }

    /** Whether an explicit per-dim orbit height is set (drives conditional XML/NBT export). */
    public boolean hasCustomOrbitHeight() {
        return passport.hasCustomOrbitHeight();
    }
/*
    public int getTargetSeaLevel() {
        //check if at least one dimension changing satellite is in orbit
        boolean weathercontrollerfound = false;

        for (SatelliteBase satellite : tickingSatellites.values()) {
            if (satellite instanceof SatelliteWeatherController) {
                weathercontrollerfound = true;
                break;
            }
        }
        if (!weathercontrollerfound) {
            target_sea_level = seaLevel;
        }

        return this.target_sea_level;
    }

    public void setTargetSeaLevel(int sealevel) {
        this.target_sea_level = MathHelper.clamp(sealevel, 0, 255);
    }

 */

    public int getGenType() {
        return generatorType;
    }

    public void setGenType(int genType) {
        this.generatorType = genType;
    }

    public TerrainSource getTerrainSource() {
        return terrainSource;
    }

    public void setTerrainSource(TerrainSource terrainSource) {
        this.terrainSource = terrainSource == null ? TerrainSource.NATIVE : terrainSource;
    }

    public String getTerrainWorldType() {
        return terrainWorldType;
    }

    public void setTerrainWorldType(String terrainWorldType) {
        this.terrainWorldType = terrainWorldType == null ? "" : terrainWorldType;
    }

    public String getTerrainTemplate() {
        return terrainTemplate;
    }

    public void setTerrainTemplate(String terrainTemplate) {
        this.terrainTemplate = terrainTemplate == null ? "" : terrainTemplate;
    }

    public String getTerrainGeneratorOptions() {
        return terrainGeneratorOptions;
    }

    public void setTerrainGeneratorOptions(String terrainGeneratorOptions) {
        this.terrainGeneratorOptions = terrainGeneratorOptions == null ? "" : terrainGeneratorOptions;
    }

    public void setGenerateCraters(boolean canGenerateCraters) {
        passport.setGenerateCraters(canGenerateCraters);
    }

    public boolean canGenerateCraters() {
        return passport.canGenerateCraters();
    }

    public float getCraterMultiplier() {
        return passport.getCraterMultiplier();
    }

    public void setCraterMultiplier(float craterFrequencyMultiplier) {
        passport.setCraterMultiplier(craterFrequencyMultiplier);
    }

    public void setGenerateGeodes(boolean canGenerateGeodes) {
        passport.setGenerateGeodes(canGenerateGeodes);
    }

    public boolean canGenerateGeodes() {
        return passport.canGenerateGeodes();
    }

    public float getGeodeMultiplier() {
        return passport.getGeodeMultiplier();
    }

    public void setGeodeMultiplier(float geodeFrequencyMultiplier) {
        passport.setGeodeMultiplier(geodeFrequencyMultiplier);
    }

    public void setGenerateVolcanos(boolean canGenerateVolcanos) {
        passport.setGenerateVolcanos(canGenerateVolcanos);
    }

    public boolean canGenerateVolcanos() {
        return passport.canGenerateVolcanos();
    }

    public float getVolcanoMultiplier() {
        return passport.getVolcanoMultiplier();
    }

    public void setVolcanoMultiplier(float volcanoFrequencyMultiplier) {
        passport.setVolcanoMultiplier(volcanoFrequencyMultiplier);
    }

    public void setGenerateStructures(boolean canGenerateStructures) {
        passport.setGenerateStructures(canGenerateStructures);
    }

    public boolean canGenerateStructures() {
        return passport.canGenerateStructures();
    }

    public void setGenerateCaves(boolean canGenerateCaves) {
        passport.setGenerateCaves(canGenerateCaves);
    }

    public boolean canGenerateCaves() {
        return passport.canGenerateCaves();
    }

    /**
     * How big this world is drawn in the planet view.
     *
     * <p><b>It follows the body's RADIUS, which is what a drawn size is.</b> It used to be
     * {@code max(g², 0.5)} — a size synthesised from gravity, which is not a size — and that was a
     * necessary approximation only while a planet had no radius of its own. It has had one since mass
     * and radius became primary properties, and gravity is now DERIVED from them, so sizing by gravity
     * squared means sizing by mass²/radius⁴: a dense small world drew larger than a big light one.</p>
     *
     * <p>The floor and the per-kind factors are unchanged, so an Earth-sized world (radius 1) draws
     * exactly as it did — what moves is everything that is not Earth-sized.</p>
     */
    public float getRenderSizePlanetView() {
        return (isMoon() ? 8f : 10f) * renderRadiusFactor() * 100;
    }

    /** The same, in the solar view, where a moon is drawn much smaller against its system. */
    public float getRenderSizeSolarView() {
        return (isMoon() ? 0.2f : 1f) * renderRadiusFactor() * 100;
    }

    /**
     * The body's radius in Earth radii, floored — the one quantity both views scale by. A world with
     * no stated bulk falls back to one Earth radius, which is what an unstated bulk describes
     * everywhere else in this layer.
     */
    private float renderRadiusFactor() {
        double r = getRadius();
        return (float) Math.max(r > 0d ? r : 1d, 0.5d);
    }

    /**
     * Free-flight map units per moon-view unit, for a moon about its planet: 75, as a moon's raw
     * distance was laid out while Luna stood at 150, so Luna stands where she stood then (see
     * {@link AstronomicalBodyHelper#MOON_VIEW_UNITS_AT_LUNA}).
     */
    private static final double MOON_SPACE_MAP_UNITS_PER_VIEW_UNIT = 75d;
    /**
     * The map units every moon's free-flight radius carries on top of its distance, whatever the
     * distance — the constant term of that layout, unchanged from when Luna stood at 150.
     */
    private static final double MOON_SPACE_MAP_OFFSET = 100d;

    // Relative to parent
    @Override
    public SpacePosition getSpacePosition() {
        SpacePosition spacePosition = new SpacePosition();
        spacePosition.star = getStar();
        spacePosition.world = this;
        spacePosition.isInInterplanetarySpace = this.isMoon();
        spacePosition.pitch = 0;
        spacePosition.roll = 0;
        spacePosition.yaw = 0;

        double radius = isMoon()
                ? MOON_SPACE_MAP_UNITS_PER_VIEW_UNIT * AstronomicalBodyHelper.moonViewUnits(passport.orbitalDist)
                        + MOON_SPACE_MAP_OFFSET
                : passport.orbitalDist / (double) AstronomicalBodyHelper.DISTANCE_UNITS_PER_AU
                        * AstronomicalBodyHelper.SPACE_MAP_UNITS_PER_AU;
        spacePosition = spacePosition.getFromSpherical(radius, passport.orbitTheta);

        return spacePosition;
    }

    @Override
    public float[] getRingColor() {
        return ringColor;
    }

    @Override
    public float[] getSkyColor() {
        return skyColor;
    }

    public boolean usesCustomWorldInfo() {
        return passport.usesCustomWorldInfo();
    }

    public void updateCustomWorldInfo() {
        passport.updateCustomWorldInfo();
    }

    //<editor-fold desc="Custom weather">
    public int getRainStartLength()
    {
        return passport.getRainStartLength();
    }

    public void setRainStartLength(int rainStartLength)
    {
        passport.setRainStartLength(rainStartLength);
    }

    public int getThunderStartLength()
    {
        return passport.getThunderStartLength();
    }

    public void setThunderStartLength(int thunderStartLength)
    {
        passport.setThunderStartLength(thunderStartLength);
    }

    public int getRainProlongationLength()
    {
        return passport.getRainProlongationLength();
    }

    public void setRainProlongationLength(int rainProlongationLength)
    {
        passport.setRainProlongationLength(rainProlongationLength);
    }

    public int getThunderProlongationLength()
    {
        return passport.getThunderProlongationLength();
    }

    public void setThunderProlongationLength(int thunderProlongationLength)
    {
        passport.setThunderProlongationLength(thunderProlongationLength);
    }

    public int getRainMarker() {
        return passport.getRainMarker();
    }

    public int getThunderMarker() {
        return passport.getThunderMarker();
    }

    public void setRainMarker(int marker) {
        passport.setRainMarker(marker);
    }

    public void setThunderMarker(int marker) {
        passport.setThunderMarker(marker);
    }

    public boolean isAcidicRain() {
        return passport.isAcidicRain();
    }

    public void setAcidicRain(boolean acidicRain) {
        passport.setAcidicRain(acidicRain);
    }
    //</editor-fold>

    /**
     * Every field of this object is effectively final, process lifetime: set once when the object is built.
     */
    public enum PlanetIcons {
        EARTHLIKE(new ResourceLocation("stellurgy:textures/planets/Earthlike.png")),
        LAVA(new ResourceLocation("stellurgy:textures/planets/Lava.png")),
        MARSLIKE(new ResourceLocation("stellurgy:textures/planets/marslike.png")),
        MOON(new ResourceLocation("stellurgy:textures/planets/moon.png")),
        WATERWORLD(new ResourceLocation("stellurgy:textures/planets/WaterWorld.png")),
        ICEWORLD(new ResourceLocation("stellurgy:textures/planets/IceWorld.png")),
        DESERT(new ResourceLocation("stellurgy:textures/planets/desertworld.png")),
        CARBON(new ResourceLocation("stellurgy:textures/planets/carbonworld.png")),
        VENUSIAN(new ResourceLocation("stellurgy:textures/planets/venusian.png")),
        GASGIANTBLUE(new ResourceLocation("stellurgy:textures/planets/GasGiantBlue.png")),
        GASGIANTRED(new ResourceLocation("stellurgy:textures/planets/GasGiantred.png")),
        GASGIANTBROWN(new ResourceLocation("stellurgy:textures/planets/gasgiantbrown.png")),
        ASTEROID(new ResourceLocation("stellurgy:textures/planets/asteroid.png")),
        UNKNOWN(new ResourceLocation("stellurgy:textures/planets/Unknown.png"));


        private final ResourceLocation resource;
        private final ResourceLocation resourceLEO;

        /**
         * The picture of a world from its kind and climate — the one rule for it, asked of a realized world's
         * properties and of a procedural body's derived profile alike, so a world nobody has landed on looks
         * in the sky as it will once somebody has.
         *
         * @param atmosphereDensity the air's total pressure, in the units {@link #getAtmosphereDensity} reads
         * @param averageTemp       the average temperature, in the units {@link #getAverageTemp} reads
         */
        public static PlanetIcons forClimate(boolean gasGiant, boolean asteroid, int atmosphereDensity,
                                             int averageTemp) {
            if (gasGiant)
                return GASGIANTBLUE;
            if (asteroid)
                return ASTEROID;
            AtmosphereTypes atmType = AtmosphereTypes.getAtmosphereTypeFromValue(atmosphereDensity);
            Temps tempType = Temps.getTempFromValue(averageTemp);
            if (tempType == Temps.TOOHOT)
                return MARSLIKE;
            if (atmType != AtmosphereTypes.NONE && VulpineMath.isBetween(tempType.ordinal(), Temps.COLD.ordinal(), Temps.TOOHOT.ordinal()))
                return EARTHLIKE;//TODO: humidity
            else if (tempType.compareTo(Temps.COLD) > 0)
                if (atmType.compareTo(AtmosphereTypes.LOW) > 0)
                    return MOON;
                else
                    return ICEWORLD;
            else if (atmType.compareTo(AtmosphereTypes.LOW) > 0) {
                if (tempType.compareTo(Temps.COLD) < 0)
                    return MARSLIKE;
                else
                    return MOON;
            } else
                return LAVA;
        }

        PlanetIcons(ResourceLocation resource) {
            this.resource = resource;

            this.resourceLEO = new ResourceLocation(resource.toString().substring(0, resource.toString().length() - 4) + "LEO.jpg");
        }

        PlanetIcons(ResourceLocation resource, ResourceLocation leo) {
            this.resource = resource;

            this.resourceLEO = leo;
        }

        public ResourceLocation getResource() {
            return resource;
        }

        public ResourceLocation getResourceLEO() {
            return resourceLEO;
        }
    }

    /**
     * Used to get/set properties by command.
     */
    public static class PropLookup {
        private final DimensionProperties props;

        public PropLookup(DimensionProperties props) {
            this.props = props;
        }

        // The passport itself is plumbing, not a planet property; everything else non-static and
        // non-final on either half is reachable by name.
        private static boolean isLookupField(Field f) {
            return !Modifier.isStatic(f.getModifiers()) && !Modifier.isFinal(f.getModifiers())
                    && !f.getName().equals("passport");
        }

        // A passport field's handle is bound to the passport and drops the DimensionProperties the
        // commands pass as the receiver, so every handle handed out here has the same shape as a
        // main-field one: (DimensionProperties) -> value, (DimensionProperties, value) -> void.
        @Nullable
        public MethodHandle getPropertyGetter(String name) throws IllegalAccessException {
            Optional<Field> field = findField(name);
            if (field.isPresent()) {
                MethodHandle getter = LOOKUP.unreflectGetter(field.get());
                if (field.get().getDeclaringClass() == BodyPassport.class) {
                    return MethodHandles.dropArguments(getter.bindTo(props.passport), 0, DimensionProperties.class);
                }
                return getter;
            }
            return null;
        }

        @Nullable
        public MethodHandle getPropertySetter(String name) throws IllegalAccessException {
            Optional<Field> field = findField(name);
            if (field.isPresent()) {
                MethodHandle setter = LOOKUP.unreflectSetter(field.get());
                if (field.get().getDeclaringClass() == BodyPassport.class) {
                    return MethodHandles.dropArguments(setter.bindTo(props.passport), 0, DimensionProperties.class);
                }
                return setter;
            }
            return null;
        }

        private static Optional<Field> findField(String name) {
            return Arrays.stream(new Class<?>[]{DimensionProperties.class, BodyPassport.class})
                    .flatMap(c -> Arrays.stream(c.getDeclaredFields()))
                    .filter(PropLookup::isLookupField)
                    .filter(f -> f.getName().equalsIgnoreCase(name))
                    .findFirst();
        }

        public static List<String> getPropertyNames(boolean fromSet) {
            return Arrays.stream(new Class<?>[]{DimensionProperties.class, BodyPassport.class})
                    .flatMap(c -> Arrays.stream(c.getDeclaredFields()))
                    .filter(PropLookup::isLookupField)
                    .filter(f -> {
                        // Only primitives or Strings (and array variants) can be set by command
                        if (fromSet) {
                            Class<?> type = f.getType();
                            if (type.isArray()) {
                                type = type.getComponentType();
                            }
                            return type.isPrimitive() || type.equals(String.class);
                        }
                        return true;
                    })
                    .map(Field::getName)
                    .collect(Collectors.toList());
        }
    }
}
