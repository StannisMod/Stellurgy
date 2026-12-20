package dev.stannismod.stellurgy.dimension;

import dev.stannismod.stellurgy.api.atmosphere.Atmosphere;
import dev.stannismod.stellurgy.api.dimension.solar.StellarBody;
import dev.stannismod.stellurgy.atmosphere.AirState;
import dev.stannismod.stellurgy.atmosphere.BodyAtmosphere;
import dev.stannismod.stellurgy.atmosphere.gas.Gas;
import dev.stannismod.stellurgy.atmosphere.gas.GasRegistry;
import dev.stannismod.stellurgy.util.AstronomicalBodyHelper;
import dev.stannismod.stellurgy.util.OreGenProperties;
import dev.stannismod.stellurgy.universe.PlanetTypePreset;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;

/**
 * The LAW half of a body: its physical state and the derivations over that state alone.
 *
 * <p>An instance of this type never resolves anything the game booted — no dimension registry,
 * no configuration, no packets, no registered block. Where a derivation needs one of those
 * (the host star's mass, the distance it orbits at, a configured ceiling) the caller resolves
 * it and passes it in; {@link DimensionProperties} is that caller for every public surface, so
 * consumers of the properties keep calling it and are unchanged. The NBT round-trip also stays
 * on {@link DimensionProperties}, reading and writing these fields through this package.</p>
 *
 * <p>Every static field of this type is effectively final, process lifetime: built once at class initialisation.</p>
 */
public class BodyPassport implements Cloneable {

    public static final int MIN_ATM_PRESSURE = 0;
    public static final int MIN_DISTANCE = 1;
    public static final int MAX_GRAVITY = 400;
    public static final int MIN_GRAVITY = 0;
    /**
     * A planet's rotational period when nothing else determines it: the default day length, and the
     * scale the gravity-derived period is expressed in. Numerically equal to
     * {@link AstronomicalBodyHelper#TICKS_PER_DAY} but a DIFFERENT
     * quantity — that one is the platform's tick rate, this one is a per-planet property that most
     * planets do not keep. Do not collapse them.
     */
    public static final int DEFAULT_ROTATIONAL_PERIOD = 24000;
    public static final int WEATHER_START_LENGTH = 168000;
    public static final int WEATHER_PROLONGATION_LENGTH = 12000;

    /**
     * The floor of a geode / volcano / crater frequency multiplier. World generation divides a base chance
     * by it ({@code ChunkProviderPlanet#frequencyMultiplierToChance}), so it must stay above zero; a large
     * one needs no ceiling, because that chance already floors at one in every chunk.
     */
    private static final float MIN_FEATURE_FREQUENCY_MULTIPLIER = 0.01f;

    private static float clampFeatureFrequencyMultiplier(float multiplier) {
        return Math.max(multiplier, MIN_FEATURE_FREQUENCY_MULTIPLIER);
    }

    /** Sentinel for {@link #orbitHeight}: the file states no line, so the body's own is used. */
    public static final int ORBIT_HEIGHT_UNSET = -1;
    /** Sentinel for {@link #mass} / {@link #radius}: nobody has stated one. */
    public static final double BULK_UNSET = 0d;

    /** One hundredth of an atmosphere in the composition's unit: the step of the density readout. */
    private static final long CENTI_ATM = AirState.ONE_ATM / 100L;

    // ─── State ─────────────────────────────────────────────────────────────────
    // Package-private on purpose: DimensionProperties — the public surface, the command
    // reflective lookup and the NBT codec — reads and writes these in this package, exactly as it
    // did when they were its own fields.

    float gravitationalMultiplier;
    long orbitalDist;
    //Used in solar panels
    double peakInsolationMultiplier = -1;
    double peakInsolationMultiplierWithoutAtmosphere = -1;
    /**
     * This world's surface temperature in KELVIN — a DERIVED quantity, cached here.
     *
     * <p><b>One door in, one door out, and that is the point.</b> It used to be a public field that
     * {@link #getAverageTemp()} ASSIGNED on every call, while a dozen readers inside this class took
     * the field directly — so what any of them saw depended on whether anything had happened to call
     * the accessor first, and the value NBT had faithfully restored was discarded by the first read
     * after a load. One door in ({@link #setAverageTemp}), one door out, and the recompute now happens
     * where an INPUT changes rather than where the answer is asked for.</p>
     */
    int averageTemperature;
    int rotationalPeriod;
    //Stored in radians
    double orbitTheta;
    double baseOrbitTheta;
    double prevOrbitalTheta;
    double orbitalPhi;
    double rotationalPhi;
    boolean isRetrograde;
    List<ItemStack> requiredArtifacts = new LinkedList<>();

    // Custom weather properties
    boolean customWorldInfo = false;
    int rainStartLength = WEATHER_START_LENGTH;
    int thunderStartLength = WEATHER_START_LENGTH;
    int rainProlongationLength = WEATHER_PROLONGATION_LENGTH;
    int thunderProlongationLength = WEATHER_PROLONGATION_LENGTH;
    int rainMarker;  // -1 - never rain, 1 - always rain, 0 - regular weather
    int thunderMarker;  // -1 - never thunder, 1 - always thunder, 0 - regular weather
    boolean acidicRain;  // rain on this planet harms unprotected players under open sky

    int originalAtmosphereDensity;
    /**
     * What this world's outdoor air is made of — the one authority on it. The pressure and whether
     * there is oxygen are READ from it ({@link #getAtmosphereDensity}, {@link #hasOxygen}); nothing
     * stores either beside it. Realized once, at creation ({@link #realizeAtmosphere}), and after that
     * changed only by exchanges that move real gas ({@link #addToAtmosphere},
     * {@link #setAtmosphereDensity}).
     */
    AirState air;
    boolean isGasGiant;
    /**
     * How many times this body's air has changed in play. The world's terraforming progress records
     * the count it was made under ({@code TerraformingRecord#climate}), so a change made while the world
     * was not loaded — when that record cannot be reached — still retires the progress on its next load.
     */
    long climateChanges;
    boolean canGenerateCraters = true;
    boolean canGenerateGeodes = true;
    boolean canGenerateVolcanoes = false;
    boolean canGenerateStructures = true;
    boolean canGenerateCaves = true;
    float craterFrequencyMultiplier = 1f;
    float volcanoFrequencyMultiplier = 1f;
    float geodeFrequencyMultiplier = 1f;
    int seaLevel = 63;
    /**
     * The planet file's own atmosphere&harr;orbit line (world Y), or {@link #ORBIT_HEIGHT_UNSET} when
     * the file states none and the line is the body's ({@link #orbitLine}). The 256..456
     * atmosphere-density taper ({@link #getAtmosphereDensityAtHeight}) is visual-only and never a gate.
     */
    int orbitHeight = ORBIT_HEIGHT_UNSET;

    // ─── Bulk properties: mass and radius are PRIMARY, gravity is derived from them ────────────────
    /**
     * This body's mass in Earth masses, or {@link #BULK_UNSET} when nothing has stated one.
     *
     * <p>Mass and radius are the PRIMARY bulk properties and surface gravity is what falls out of them
     * ({@code g = M/R²}) — not the other way round. That ordering is what lets a scan advertise a
     * planet's mass ({@code PlanetInfoField.MASS} is promised at telescope tier, for every planet,
     * authored ones included) and what makes the zoning of a procedural system physical rather than
     * tabulated: a big cold body accretes gas and becomes a giant, a small hot one cannot hold air.</p>
     *
     * <p>{@link #gravitationalMultiplier} REMAINS an explicit override. A planet whose XML states a
     * gravity keeps exactly that gravity, whatever its mass and radius say, so no authored world moves
     * when this arrives; the derivation only fills in a gravity nobody stated.</p>
     */
    double mass = BULK_UNSET;
    /** This body's radius in Earth radii, or {@link #BULK_UNSET}. See {@link #mass}. */
    double radius = BULK_UNSET;
    /**
     * The fraction of incident light this world's surface reflects, 0..1 — stated by its TYPE and
     * used to derive its temperature. Defaults to Earth's, so a world whose type says nothing keeps
     * exactly the temperature it had when 0.3 was hard-coded into the formula.
     */
    double albedo = PlanetTypePreset.EARTH_ALBEDO;
    /**
     * Whether {@link #gravitationalMultiplier} was STATED rather than derived. The single bit that keeps
     * "authored planets are unchanged" true: it is set by the XML element, by the public setter and by
     * anything that assigns the field directly through the legacy path, and it makes
     * {@link #setBulk} leave the gravity alone.
     */
    boolean gravityAuthored;
    /**
     * Whether this world keeps one face permanently to its star.
     *
     * <p>An explicit flag and not a {@code rotationalPeriod} of zero: zero is mapped back to a full day
     * by the sleep arithmetic, so it would silently mean "an ordinary planet" — the one value that
     * cannot express this. A locked world has no day/night cycle at all, which is a different statement
     * from "its day is long".</p>
     */
    boolean tidallyLocked;
    /**
     * The parent star's metal content relative to Sol, and therefore how metal-rich this world's ore is.
     *
     * <p>It scales the METALLIC entries of whatever ore palette this world's climate earns it; it does
     * not decide which kinds of deposit are possible. Climate answers "what sort of deposits", the star
     * answers "how much metal is in them", and the two multiply rather than compete.</p>
     */
    double metallicity = 1d;
    /** Lazily-built, never persisted: this world's own scaled copy of the shared climate ore table. */
    transient OreGenProperties scaledOreCache;
    transient double scaledOreCacheFor = Double.NaN;

    /**
     * What is known ON this body: the planets a launch pad standing here may be aimed at, beyond the
     * ones everybody knows.
     *
     * <p><b>Knowledge belongs to a place.</b> An observatory built here teaches THIS body; a beacon
     * teaches the bodies of its own system; a memory crystal uploaded here deposits what somebody
     * carried in. None of that reaches the global set, and none of it reaches a neighbouring world -
     * a launch pad on a moon offers a different list than the pad on the planet below it.</p>
     *
     * <p>It is ADDITIVE over the global set rather than a replacement for it, so a pack that authors
     * {@code <isKnown>} keeps authoring exactly as it did: the global set is the floor everyone
     * stands on, this is what a particular world has learned since.</p>
     *
     * <p>Communal per world, not per player: two players on the same body see the same list.</p>
     */
    final Set<Integer> locallyKnownPlanets = new HashSet<>();

    public BodyPassport() {
    }

    /**
     * The law half of {@code DimensionProperties#resetProperties}: every PHYSICAL default, in the same
     * order. The generation flags, the weather and the live orbit angles are not reset here — nothing
     * resets those but construction.
     */
    void reset() {
        gravitationalMultiplier = 1;
        rotationalPeriod = DEFAULT_ROTATIONAL_PERIOD;
        // One AU. The two 100s that used to sit here were NOT the same quantity — a distance
        // and an atmosphere density — and only one of them is a distance unit.
        orbitalDist = AstronomicalBodyHelper.DISTANCE_UNITS_PER_AU;
        // Sea-level Earth air: what this constructor has always meant by a world nobody described —
        // one atmosphere with oxygen — now stated as the gases it is made of.
        air = AirState.earthLike();
        originalAtmosphereDensity = getAtmosphereDensity();
        requiredArtifacts = new LinkedList<>();
        averageTemperature = 100;
        seaLevel = 63;
        orbitHeight = ORBIT_HEIGHT_UNSET;
        mass = BULK_UNSET;
        radius = BULK_UNSET;
        albedo = PlanetTypePreset.EARTH_ALBEDO;
        gravityAuthored = false;
        tidallyLocked = false;
        metallicity = 1d;
        scaledOreCache = null;
        scaledOreCacheFor = Double.NaN;
    }

    /**
     * A field-by-field shallow copy, the semantics {@code DimensionProperties#clone} has always had:
     * primitives copied, container references shared.
     */
    @Override
    public BodyPassport clone() {
        try {
            return (BodyPassport) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new AssertionError(e);
        }
    }

    // ─── Bulk properties ───────────────────────────────────────────────────────

    /** This body's mass in Earth masses, or {@link #BULK_UNSET} when nobody has stated one. */
    public double getMass() {
        return mass;
    }

    /** This body's radius in Earth radii, or {@link #BULK_UNSET}. */
    public double getRadius() {
        return radius;
    }

    /** The fraction of incident light this world reflects, 0..1. */
    public double getAlbedo() {
        return albedo;
    }

    /** State this world's albedo; clamped to 0..1. */
    public void setAlbedo(double a) {
        this.albedo = Math.min(Math.max(a, 0d), 1d);
    }

    public boolean hasBulkProperties() {
        return mass > BULK_UNSET && radius > BULK_UNSET;
    }

    /**
     * The mass, in Earth masses, to use in a two-body orbital law about this body — what a moon's
     * period is derived from.
     *
     * <p>Falls back to surface gravity when nothing has stated a mass, and that is not a fudge:
     * {@code g = M/R²}, so gravity and mass are the same number at one Earth radius, and a body with
     * no stated bulk is precisely a body nobody has given a radius. What it replaces IS the fudge —
     * every caller used to pass gravity unconditionally, which is exact for Earth and off by
     * {@code sqrt(M/g)} for everything else.</p>
     */
    public double getOrbitalMass() {
        return mass > BULK_UNSET ? mass : gravitationalMultiplier;
    }

    /**
     * State this body's mass and radius, deriving surface gravity from them unless a gravity was
     * explicitly authored.
     *
     * @param massEarths   mass in Earth masses
     * @param radiusEarths radius in Earth radii
     */
    public void setBulk(double massEarths, double radiusEarths) {
        this.mass = Math.max(0d, massEarths);
        this.radius = Math.max(0d, radiusEarths);
        if (!gravityAuthored && hasBulkProperties()) {
            gravitationalMultiplier = (float) derivedGravity(this.mass, this.radius);
        }
    }

    /**
     * Surface gravity in Earth gravities from mass and radius — {@code g = M/R²} — clamped to the range
     * the game can actually run a player in. The floor is the same one the legacy random generator has
     * always used; the ceiling is {@link #MAX_GRAVITY}.
     */
    public static double derivedGravity(double massEarths, double radiusEarths) {
        double g = massEarths / Math.max(1e-6d, radiusEarths * radiusEarths);
        double lo = 0.05d;
        double hi = MAX_GRAVITY / 100d;
        if (Double.isNaN(g) || g < lo) {
            return lo;
        }
        return g > hi ? hi : g;
    }

    /** Whether a gravity was STATED for this body rather than derived from its bulk. */
    public boolean isGravityAuthored() {
        return gravityAuthored;
    }

    /** Mark this body's {@link #gravitationalMultiplier} as authored — the XML/override path. */
    public void setGravityAuthored(boolean authored) {
        this.gravityAuthored = authored;
    }

    public float getGravitationalMultiplier() {
        return gravitationalMultiplier;
    }

    /**
     * Stating a gravity is what makes it an override: from here on the mass/radius derivation must
     * not touch it, or an authored planet would silently change the moment it gained a mass.
     */
    public void setGravitationalMultiplier(float mult) {
        gravitationalMultiplier = mult;
        gravityAuthored = true;
    }

    /**
     * Write the surface gravity as a plain value, leaving the authored mark exactly as it was — the
     * field assignment this used to be. The callers are the paths that BUILD a body (a default
     * dimension, a generated profile): they write the number they have and mark it authored
     * separately when they mean it, because the mark is what keeps a later {@link #setBulk} from
     * re-deriving over what they wrote.
     */
    public void setGravitationalMultiplierUnauthored(float mult) {
        gravitationalMultiplier = mult;
    }

    /**
     * Whether this world keeps one face to its star: no day/night cycle at all, rather than a long day.
     */
    public boolean isTidallyLocked() {
        return tidallyLocked;
    }

    public void setTidallyLocked(boolean locked) {
        this.tidallyLocked = locked;
    }

    /** The parent star's metal content relative to Sol — see {@link #metallicity}. */
    public double getMetallicity() {
        return metallicity;
    }

    public void setMetallicity(double value) {
        this.metallicity = (Double.isNaN(value) || value <= 0d) ? 1d : value;
        this.scaledOreCache = null;
        this.scaledOreCacheFor = Double.NaN;
    }

    /**
     * What can be taken out of this world's air: every gas present in it that something has bottled
     * as a fluid, in registry order. Presence is availability — there is no second list, so a gas the
     * air gains is offered and a gas it loses is withdrawn, with nothing to keep in step. A gas with
     * no registered fluid is measured but not offered: nothing could hold it.
     */
    public List<Gas> getHarvestableGases() {
        List<Gas> offered = new ArrayList<>();
        for (Gas gas : GasRegistry.all()) {
            if (air.partialPressure(gas) > 0L && gas.fluid() != null) {
                offered.add(gas);
            }
        }
        return offered;
    }

    public List<ItemStack> getRequiredArtifacts() {
        return requiredArtifacts;
    }

    // ─── Atmosphere ────────────────────────────────────────────────────────────

    /**
     * The surface pressure, 100 = 1 atm — the SUM of what the air holds.
     * <p>
     * Rounded rather than truncated: a derived composition shares its total between gases by rounding
     * each share, so the parts can sum to a few billionths under the total they were cut from, and a
     * truncating readout would report such a world one step thinner than it was made.
     */
    public int getAtmosphereDensity() {
        return (int) Math.min(Integer.MAX_VALUE, Math.round(air.getTotalPressure() / (double) CENTI_ATM));
    }

    /** Whether this world's air holds any free oxygen at all — read from the air, never stored. */
    public boolean hasOxygen() {
        return air.getOxygen() > 0L;
    }

    /** What this world's outdoor air is made of, as an independent copy: editing it changes nothing. */
    public AirState getAir() {
        return air.copy();
    }

    /**
     * @return the default atmosphere of this dimension
     */
    public Atmosphere getAtmosphere() {
        if (!hasAtmosphere())
            return Atmosphere.VACUUM;
        // Heat and pressure are the PLANET's rungs, and whether oxygen is present only picks the
        // variant on them. Below them the air answers for itself, against the same band a room is
        // judged by — so a trace of oxygen reads as too little oxygen, not as none, and a dense
        // oxygen world can be one a person cannot breathe for the oxygen alone.
        boolean oxygen = hasOxygen();
        if (averageTemperature >= 900)
            return oxygen ? Atmosphere.SUPERHEATED : Atmosphere.SUPERHEATEDNOO2;
        if (Temps.getTempFromValue(averageTemperature) == Temps.TOOHOT)
            return oxygen ? Atmosphere.VERYHOT : Atmosphere.VERYHOTNOO2;
        AtmosphereTypes band = AtmosphereTypes.getAtmosphereTypeFromValue(getAtmosphereDensity());
        if (band == AtmosphereTypes.SUPERHIGHPRESSURE)
            return oxygen ? Atmosphere.SUPERHIGHPRESSURE : Atmosphere.SUPERHIGHPRESSURENOO2;
        if (band == AtmosphereTypes.HIGHPRESSURE)
            return oxygen ? Atmosphere.HIGHPRESSURE : Atmosphere.HIGHPRESSURENOO2;
        if (!oxygen)
            return Atmosphere.NOO2;
        return air.oxygenRung(Atmosphere.AIR);
    }

    /**
     * @return true if the planet has an atmosphere
     */
    public boolean hasAtmosphere() {
        return AtmosphereTypes.getAtmosphereTypeFromValue(getAtmosphereDensity()).compareTo(AtmosphereTypes.NONE) < 0;
    }

    /**
     * Function for calculating atmosphere thinning with respect to height, normalized
     *
     * @param y
     * @return the density of the atmosphere at the given height
     */
    public float getAtmosphereDensityAtHeight(double y) {
        return getAtmosphereDensity() * MathHelper.clamp((float) (1 + (256 - y) / 200f), 0f, 1f) / 100f;
    }

    /**
     * Gets the fog color at a given altitude, used to assist the illusion of thinning atmosphere
     *
     * @param y        y-height
     * @param fogColor current fog color at this location
     * @return
     */
    public float[] getFogColorAtHeight(double y, Vec3d fogColor) {
        float atmDensity = getAtmosphereDensityAtHeight(y);
        return new float[]{(float) (atmDensity * fogColor.x), (float) (atmDensity * fogColor.y), (float) (atmDensity * fogColor.z)};
    }

    /**
     * Give this world its air, from its finished facts — the ONE way a world's composition comes into
     * being. Call it after the mass, the radius, the temperature and giant-ness are final: the gases
     * that stay are decided by all four ({@link BodyAtmosphere#derive}).
     *
     * @param oxygenated    whether this world's own roll gave it free oxygen
     * @param statedDensity the total its source states, 100 = 1 atm; zero or less is an airless world,
     *                      and needs no bulk
     * @throws IllegalArgumentException for a positive density on a body with no mass or radius: what
     *                                  such a body could hold has no answer
     */
    public void realizeAtmosphere(boolean oxygenated, int statedDensity) {
        air = statedDensity <= 0 ? AirState.vacuum()
                : BodyAtmosphere.derive(mass, radius, getAverageTemp(), isGasGiant, oxygenated,
                statedDensity * CENTI_ATM);
        originalAtmosphereDensity = getAtmosphereDensity();
    }

    /**
     * Give this world exactly the air its author stated — the creation door for an authored body,
     * beside {@link #realizeAtmosphere} for a derived one. Authoring overrides derivation, so nothing
     * about the body is consulted; the gases arrive at this world's temperature, so set that first.
     */
    public void authorAtmosphere(AirState stated) {
        AirState authored = AirState.vacuum();
        for (Map.Entry<Gas, Long> entry : stated.composition().entrySet()) {
            authored.add(entry.getKey(), entry.getValue(), getAverageTemp());
        }
        air = authored;
        originalAtmosphereDensity = getAtmosphereDensity();
    }

    /**
     * Put gas into this world's air — an exchange that moves real substance, so the pressure rises by
     * exactly what came in and a gas the air did not hold before is now part of it. The portion
     * arrives at this world's temperature.
     */
    public void addToAtmosphere(AirState portion) {
        for (Map.Entry<Gas, Long> entry : portion.composition().entrySet()) {
            air.add(entry.getKey(), entry.getValue(), getAverageTemp());
        }
    }

    /**
     * Thicken or thin the whole mix to this total, every gas in its own proportion.
     * <p>
     * Scaling cannot create a gas, so an airless world has nothing to scale: asking one for air is
     * refused rather than answered with a composition nobody chose. Gas reaches such a world through
     * {@link #addToAtmosphere}, which says WHICH.
     *
     * @param dimensionId this body's dimension id, named in the refusal
     * @throws IllegalStateException for a positive total asked of a world whose air holds nothing
     */
    public void setAtmosphereDensity(int atmosphereDensity, int dimensionId) {
        long target = Math.max(0, atmosphereDensity) * CENTI_ATM;
        long total = air.getTotalPressure();
        if (total <= 0L && target > 0L) {
            throw new IllegalStateException("dimension " + dimensionId + " holds no gas to thicken to "
                    + atmosphereDensity + "; add a named gas instead");
        }
        AirState scaled = new AirState(0L, 0L, 0L, air.getTemperatureMilliK());
        if (target > 0L) {
            for (Map.Entry<Gas, Long> entry : air.composition().entrySet()) {
                scaled.add(entry.getKey(), Math.round(entry.getValue() * ((double) target / total)),
                        air.getTemperatureKelvin());
            }
        }
        air = scaled;
    }

    /**
     * The law half of a change to the air while the world is in play: recompute the temperature from
     * the new air and count the change. The reload-and-packet tail that follows it is the caller's.
     *
     * <p>The air is the ONE input that changes while a world is in play — the terraformer thickens or
     * thins it, and the greenhouse term moves with it. Everything else a temperature is derived from
     * (the stars, the orbit, the albedo) is fixed when the world is materialized, and is STATED
     * through {@link #setAverageTemp} rather than recomputed here: a load path that recomputed would be
     * running before its own inputs had all been read.</p>
     */
    public void climateChanged(StellarBody star, long solarOrbitalDistance, int greenhouseCeilingAtm) {
        recalculateTemperature(star, solarOrbitalDistance, greenhouseCeilingAtm);
        climateChanges++;
    }

    // ─── Temperature ───────────────────────────────────────────────────────────

    /**
     * @return temperature of the planet in Kelvin
     */
    public int getAverageTemp() {
        return averageTemperature;
    }

    /**
     * State this world's surface temperature, in KELVIN.
     *
     * <p>The one door in. A caller that MATERIALIZES a world — realization from a derived profile, an
     * XML load, a probe fixture — states the number it already has; everything else changes an INPUT
     * and lets {@link #recalculateTemperature} follow.</p>
     */
    public void setAverageTemp(int kelvin) {
        this.averageTemperature = kelvin;
    }

    /**
     * Recompute the surface temperature from this world's current inputs — its stars, its orbit, its
     * atmosphere and its albedo. The star, the solar distance and the greenhouse ceiling are passed
     * by the caller: this type states physical law and does not read the boot's configuration or the
     * registry that resolves the star.
     *
     * <p>Called where an input CHANGES, never where the answer is read. On a world that was
     * materialized from a derived profile this is a no-op by construction: {@code PlanetDerivation}
     * ends on this same call with this same albedo, so a recompute reproduces the number a telescope
     * already reported. That equality is the contract, and it is what stopped a scanned world from
     * cooling down on the way there.</p>
     */
    public void recalculateTemperature(StellarBody star, long solarOrbitalDistance, int greenhouseCeilingAtm) {
        setAverageTemp(AstronomicalBodyHelper.getAverageTemperature(star,
                solarOrbitalDistance, getAtmosphereDensity(), albedo, greenhouseCeilingAtm));
    }

    // ─── Insolation ────────────────────────────────────────────────────────────

    /**
     * @return the multiplier compared to Earth(1040W) for peak insolation of the body
     */
    public double peakInsolationMultiplier(StellarBody star, long solarOrbitalDistance) {
        //Set peak insolation multiplier --  we do this here because I've had problems with it in the past in the XML loader, and people keep asking to change it
        //Assumes that a 16 atmosphere is 16x the partial pressure but not thicker, because I don't want to deal with that and this is fairly simple right now
        //Get what it would be relative to LEO, this gives ~0.76 for Earth at the surface
        double insolationRelativeToLEO = AstronomicalBodyHelper.getStellarBrightness(star, solarOrbitalDistance) * Math.pow(Math.E, -(0.0026899d * getAtmosphereDensity()));
        //Multiply by Earth LEO/Earth Surface for ratio relative to Earth surface (1360/1040)
        peakInsolationMultiplier = insolationRelativeToLEO * 1.308d;
        return peakInsolationMultiplier;
    }

    /**
     * @return the multiplier compared to Earth(1040W) for peak insolation of the body, ignoring the atmosphere
     */
    public double peakInsolationMultiplierWithoutAtmosphere(StellarBody star, long solarOrbitalDistance) {
        //Set peak insolation multiplier without atmosphere --  we do this here because I've had problems with it in the past in the XML loader, and people keep asking to change it
        peakInsolationMultiplierWithoutAtmosphere = AstronomicalBodyHelper.getStellarBrightness(star, solarOrbitalDistance) * 1.308d;
        return peakInsolationMultiplierWithoutAtmosphere;
    }

    // ─── Orbital numbers ───────────────────────────────────────────────────────

    /**
     * This body's position in its system RIGHT NOW, in orbit-units:
     * {@code (d·cos θ, d·sin φ, d·sin θ)}, read from the live angle the caller maintains.
     * Same formula and same units as {@link #positionFor} — see there for both.
     */
    public double[] getPlanetPosition() {
        return positionFor(this.orbitTheta);
    }

    /**
     * Where this body sits at orbital angle {@code theta}, in orbit-units — the ephemeris the
     * navigation computer extrapolates with, and what {@code SystemContent} turns into the body's
     * addressable CELL.
     *
     * <p><b>Units.</b> {@code orbitTheta} and {@code baseOrbitTheta} are RADIANS — the live angle's
     * writer stores {@link AstronomicalBodyHelper#getOrbitalThetaAt} straight into the
     * field, and the XML loader converts its degrees-valued {@code <orbitalTheta>} element on the way
     * in. {@code orbitalPhi} is DEGREES (the loader stores it verbatim). So exactly ONE of the two
     * angles is converted here. Running theta through {@code Math.toRadians} as well — which this
     * did — squeezed a whole orbit into 6.3&deg;, so every body in a system sat within a thin wedge
     * of its anchor's +X axis at {@code x ≈ orbitalDist}. Since generation only guarantees neighbours
     * 4 orbit-units apart, and a cell IS 4 orbit-units wide, that put consecutive planets exactly one
     * cell apart with each one parked against a cell boundary: a body's address then flipped cells
     * under the slightest orbital motion, and two bodies could share one address outright.</p>
     */
    double[] positionFor(double theta) {
        double orbitalDistance = this.orbitalDist;
        double phi = Math.toRadians(this.orbitalPhi);

        return new double[]{orbitalDistance * Math.cos(theta), orbitalDistance * Math.sin(phi), orbitalDistance * Math.sin(theta)};
    }

    /**
     * This body's day: its {@code rotationalPeriod} as the solar day, against the orbit that carries it round
     * its star — its own for a planet, its planet's for a moon. A body with no star to go round has a solar
     * day equal to its sidereal turn. The carrier's orbit is the caller's to resolve.
     */
    public dev.stannismod.stellurgy.environment.SolarDay solarDay(double starOrbitTicks,
                                                                  boolean carrierIsRetrograde,
                                                                  double carrierOrbitThetaAtZero) {
        return dev.stannismod.stellurgy.environment.SolarDay.of(rotationalPeriod, tidallyLocked, starOrbitTicks,
                carrierIsRetrograde, carrierOrbitThetaAtZero);
    }

    /**
     * The live angle from a raw orbital angle: {@code (theta + base) · retrograde sign}.
     */
    public double orbitThetaFromRaw(double rawTheta) {
        return (rawTheta + baseOrbitTheta) * (isRetrograde ? -1 : 1);
    }

    /**
     * This body's orbital angle (radians) at world tick {@code worldTick} about a star of
     * {@code hostMassSolar} solar masses — the same law the live angle is advanced by, evaluated at
     * an arbitrary time instead of now.
     */
    public double orbitThetaAt(long worldTick, float hostMassSolar) {
        return orbitThetaFromRaw(AstronomicalBodyHelper.getOrbitalThetaAt(orbitalDist, hostMassSolar, worldTick));
    }

    /**
     * The moon half: the angle at {@code worldTick} about a parent of {@code parentMassEarths} Earth
     * masses.
     */
    public double moonOrbitThetaAt(long worldTick, float parentMassEarths) {
        return orbitThetaFromRaw(AstronomicalBodyHelper.getMoonOrbitalThetaAt(orbitalDist, parentMassEarths, worldTick));
    }

    public int getSeaLevel() {
        return seaLevel;
    }

    public void setSeaLevel(int sealevel) {
        this.seaLevel = MathHelper.clamp(sealevel, 0, 255);
    }

    /**
     * The atmosphere&harr;orbit line of this dimension (blocks of world Y): the planet file's
     * {@code <orbitHeight>} when it states one, else the line the BODY's radius puts there
     * ({@code DescentShell#orbitLineWorldY}) — the same surface a descent crosses from outside. Read by a
     * ship's takeoff, a descent's arrival height and a rocket's climb alike.
     *
     * <p><b>Empty for a dimension that is not a body with a size</b> — a world of another mod, the
     * station and warp dimensions — unless its file states a line. There is no atmosphere to end
     * there, and a number standing in for one would be a takeoff line nobody chose; the reader
     * refuses instead and says why.</p>
     */
    public OptionalInt orbitLine() {
        if (orbitHeight != ORBIT_HEIGHT_UNSET) {
            return OptionalInt.of(orbitHeight);
        }
        if (radius > BULK_UNSET) {
            return OptionalInt.of(dev.stannismod.stellurgy.space.DescentShell.orbitLineWorldY(radius));
        }
        return OptionalInt.empty();
    }

    /** Set the per-dim orbit height, or {@link #ORBIT_HEIGHT_UNSET} to derive it from the body. */
    public void setOrbitHeight(int height) {
        this.orbitHeight = height < 0 ? ORBIT_HEIGHT_UNSET
                : Math.max(dev.stannismod.stellurgy.space.TerrainHeightFinder.MAX_BUILD_Y, height);
    }

    /** Whether an explicit per-dim orbit height is set (drives conditional XML/NBT export). */
    public boolean hasCustomOrbitHeight() {
        return orbitHeight != ORBIT_HEIGHT_UNSET;
    }

    // ─── Kind ──────────────────────────────────────────────────────────────────

    public boolean isGasGiant() {
        return isGasGiant;
    }

    public void setGasGiant(boolean gas) {
        this.isGasGiant = gas;
    }

    // ─── Generation flags ──────────────────────────────────────────────────────

    /**
     * The gen-flag derivation: what a world's own climate says it may generate. The ocean block the
     * same derivation used to set is the caller's — it is a registered block, and this type does not
     * touch the registries.
     */
    public void initDefaultGenFlags() {
        setGenerateCraters(AtmosphereTypes.getAtmosphereTypeFromValue(getAtmosphereDensity()).lessDenseThan(AtmosphereTypes.NORMAL));
        setGenerateVolcanos(Temps.getTempFromValue(averageTemperature).hotterOrEquals(Temps.HOT));
        setGenerateStructures(isHabitable());
        setGenerateGeodes(getAtmosphereDensity() > 125);
    }

    public boolean isHabitable() {
        return this.getAtmosphere().isBreathable()
                && Temps.getTempFromValue(this.averageTemperature).isInRange(Temps.COLD, Temps.HOT);
    }

    public void setGenerateCraters(boolean canGenerateCraters) {
        this.canGenerateCraters = canGenerateCraters;
    }

    public boolean canGenerateCraters() {
        return this.canGenerateCraters;
    }

    public float getCraterMultiplier() {
        return craterFrequencyMultiplier;
    }

    public void setCraterMultiplier(float craterFrequencyMultiplier) {
        this.craterFrequencyMultiplier = clampFeatureFrequencyMultiplier(craterFrequencyMultiplier);
    }

    public void setGenerateGeodes(boolean canGenerateGeodes) {
        this.canGenerateGeodes = canGenerateGeodes;
    }

    public boolean canGenerateGeodes() {
        return this.canGenerateGeodes;
    }

    public float getGeodeMultiplier() {
        return geodeFrequencyMultiplier;
    }

    public void setGeodeMultiplier(float geodeFrequencyMultiplier) {
        this.geodeFrequencyMultiplier = clampFeatureFrequencyMultiplier(geodeFrequencyMultiplier);
    }

    public void setGenerateVolcanos(boolean canGenerateVolcanos) {
        this.canGenerateVolcanoes = canGenerateVolcanos;
    }

    public boolean canGenerateVolcanos() {
        return this.canGenerateVolcanoes;
    }

    public float getVolcanoMultiplier() {
        return volcanoFrequencyMultiplier;
    }

    public void setVolcanoMultiplier(float volcanoFrequencyMultiplier) {
        this.volcanoFrequencyMultiplier = clampFeatureFrequencyMultiplier(volcanoFrequencyMultiplier);
    }

    public void setGenerateStructures(boolean canGenerateStructures) {
        this.canGenerateStructures = canGenerateStructures;
    }

    public boolean canGenerateStructures() {
        return canGenerateStructures;
    }

    public void setGenerateCaves(boolean canGenerateCaves) {
        this.canGenerateCaves = canGenerateCaves;
    }

    public boolean canGenerateCaves() {
        return canGenerateCaves;
    }

    // ─── Weather ───────────────────────────────────────────────────────────────

    public boolean usesCustomWorldInfo() {
        return customWorldInfo;
    }

    public void updateCustomWorldInfo() {
        boolean isDefault = getRainStartLength() == getThunderStartLength() && getRainStartLength() == WEATHER_START_LENGTH
                && getRainProlongationLength() == getThunderProlongationLength() && getRainProlongationLength() == WEATHER_PROLONGATION_LENGTH
                && getRainMarker() == 0 && getThunderMarker() == 0;
        customWorldInfo = !isDefault;
    }

    public int getRainStartLength()
    {
        return rainStartLength;
    }

    public void setRainStartLength(int rainStartLength)
    {
        this.rainStartLength = rainStartLength;
        updateCustomWorldInfo();
    }

    public int getThunderStartLength()
    {
        return thunderStartLength;
    }

    public void setThunderStartLength(int thunderStartLength)
    {
        this.thunderStartLength = thunderStartLength;
        updateCustomWorldInfo();
    }

    public int getRainProlongationLength()
    {
        return rainProlongationLength;
    }

    public void setRainProlongationLength(int rainProlongationLength)
    {
        this.rainProlongationLength = rainProlongationLength;
        updateCustomWorldInfo();
    }

    public int getThunderProlongationLength()
    {
        return thunderProlongationLength;
    }

    public void setThunderProlongationLength(int thunderProlongationLength)
    {
        this.thunderProlongationLength = thunderProlongationLength;
        updateCustomWorldInfo();
    }

    public int getRainMarker() {
        return rainMarker;
    }

    public int getThunderMarker() {
        return thunderMarker;
    }

    public void setRainMarker(int marker) {
        this.rainMarker = marker;
        updateCustomWorldInfo();
    }

    public void setThunderMarker(int marker) {
        this.thunderMarker = marker;
        updateCustomWorldInfo();
    }

    public boolean isAcidicRain() {
        return acidicRain;
    }

    public void setAcidicRain(boolean acidicRain) {
        this.acidicRain = acidicRain;
    }

    // ─── The local known-set ───────────────────────────────────────────────────

    /** Teach this body about {@code dimId}. Idempotent. */
    public void discoverPlanet(int dimId) {
        locallyKnownPlanets.add(dimId);
    }

    /** Whether THIS body knows {@code dimId} - the local half of the gate, with no global fallback. */
    public boolean isPlanetKnownHere(int dimId) {
        return locallyKnownPlanets.contains(dimId);
    }

    /** What this body knows, for readers that need the whole set (GUI, sync, tests). */
    public Set<Integer> getLocallyKnownPlanets() {
        return Collections.unmodifiableSet(locallyKnownPlanets);
    }

    /**
     * Temperatures are stored in Kelvin
     * This facilitates precise temperature calculations and specifications
     * 286 is Earthlike (13 C), Hot is 52 C, Cold is -23 C. Snowball is absolute zero
     */
    public enum Temps {
        TOOHOT(450),
        HOT(325),
        NORMAL(275),
        COLD(250),
        FRIGID(175),
        SNOWBALL(0);

        /** Effectively final, process lifetime: set once when the object is built. */
        private final int temp;

        Temps(int i) {
            temp = i;
        }

        /**
         * @return a temperature that refers to the supplied value
         */

        public static Temps getTempFromValue(int value) {
            for (Temps type : Temps.values()) {
                if (value >= type.temp)
                    return type;
            }
            return SNOWBALL;
        }

        @Deprecated
        public int getTemp() {
            return temp;
        }

        public boolean hotterThan(Temps type) {
            return this.compareTo(type) < 0;
        }

        public boolean hotterOrEquals(Temps type) {
            return this.compareTo(type) <= 0;
        }

        public boolean colderThan(Temps type) {
            return this.compareTo(type) > 0;
        }

        /**
         * @param lowerBound lower Bound (inclusive)
         * @param upperBound upper Bound (inclusive)
         * @return true if this resides between the to bounds
         */
        public boolean isInRange(Temps lowerBound, Temps upperBound) {
            return this.compareTo(lowerBound) <= 0 && this.compareTo(upperBound) >= 0;
        }
    }

    /**
     * Contains standardized pressure ranges for planets
     * where 100 is earthlike, largers values are higher pressure
     */
    public enum AtmosphereTypes {
        SUPERHIGHPRESSURE(800),
        HIGHPRESSURE(200),
        NORMAL(75),
        LOW(25),
        NONE(0);

        /** Effectively final, process lifetime: set once when the object is built. */
        final int value;

        AtmosphereTypes(int value) {
            this.value = value;
        }

        public static AtmosphereTypes getAtmosphereTypeFromValue(int value) {
            for (AtmosphereTypes type : AtmosphereTypes.values()) {
                if (value > type.value)
                    return type;
            }
            return NONE;
        }

        public int getAtmosphereValue() {
            return value;
        }

        public boolean denserThan(AtmosphereTypes type) {
            return this.compareTo(type) < 0;
        }

        public boolean lessDenseThan(AtmosphereTypes type) {
            return this.compareTo(type) > 0;
        }
    }
}
