package dev.stannismod.stellurgy.util;

import org.w3c.dom.Node;

import java.util.ArrayList;
import java.util.List;

/**
 * One {@code <planet>} element as the file STATES it: names, numbers, and every registry-bound id
 * still a string — the shape of the answer {@link PlanetFileFormat#parsePlanet} hands the loader's
 * applier.
 *
 * <p><b>Unstated is the default, and the default is visible.</b> Every field carries the value the
 * element would have to state to change it, and a boxed type (or {@code null} array) means "the
 * file said nothing" — which is a third answer, distinct from both "the file said the default" and
 * "the file said something malformed" (a malformed value is warned about at the parse and leaves
 * the field unset, exactly as the element walk it replaced skipped the setter). The applier touches
 * only what was stated; anything else keeps the {@link dev.stannismod.stellurgy.dimension.DimensionProperties}
 * stock value.</p>
 *
 * <p><b>The refusal points are the applier's, on purpose.</b> The weather lengths, the ring angle,
 * the mass, the radius, the metallicity and the orbit height are carried as RAW TEXT even though
 * they are numbers, because in the element walk their parse is what refused a body — an unguarded
 * throw, or a warn naming the body's dimension id — and a refusal must land in the applier, past
 * the point where the body's id has been claimed, so that a dropped body burns exactly the ids it
 * burned before the split. Everything whose malformed value was merely warned about and skipped,
 * with no id in the message, is parsed here.</p>
 *
 * <p>What deliberately stays unresolved: biome palette names, block names, ore-dictionary names,
 * entity names, the ore table and the stated composition — each is resolved against a live
 * registry by the applier, at the moment the game's registries are the ones the world will run
 * with. The ore table and the {@code <atmosphere>} element are carried as their raw {@link Node}:
 * their formats belong to {@code XMLOreLoader} and to {@link PlanetFileFormat#readComposition},
 * and re-parsing them is one reader for one format.</p>
 *
 * <p>Mutable on purpose: it is built field by field out of one element walk and read once, straight
 * after, by one applier. Not a value type; never shared past the load that parsed it.</p>
 */
class PlanetDeclaration {

    /** The body's name, or {@code "Temp"} — the name a loaded body carries when none is stated. */
    String name = "Temp";

    /** The {@code DIMID} the body states, parsed — {@code null} when it states none. */
    Integer dimId;
    /** Whether the file wrote a non-empty {@code DIMID} attribute on this body. */
    boolean dimIdStated;
    /** The stated {@code DIMID} is not an integer: the applier warns and drops the body. */
    boolean dimIdInvalid;

    /** The {@code dimMapping} attribute's presence: a body that states it is not a native dimension. */
    boolean notNativeDimension;

    /** The {@code customIcon} override, or {@code null}. */
    String customIcon;

    /** Whether the body is known from the start of the game. */
    boolean isKnown;

    // ---- colours: null means the element was absent or malformed (a malformed one is warned and skipped)

    float[] fogColor;
    float[] skyColor;
    float[] ringColor;

    Boolean hasRings;
    /** The ring tilt in whole degrees, as written — an unguarded parse, so the applier's to refuse. */
    String ringAngle;

    Boolean colorOverride;
    Boolean skyRenderOverride;
    Boolean hasRivers;

    // ---- the air, held until every other fact is read

    /** Unstated, a body is the sea-level oxygen world a planetDefs entry has always meant. */
    boolean oxygenated = true;
    /** The stated total, in the density readout's unit (100 = 1 atm), clamped to the modelled range. */
    int statedDensity = 100;
    /** A total was stated beside the air ({@code <hasOxygen>} or {@code <atmosphereDensity>}). */
    boolean totalStated;
    /** The {@code <atmosphere>} element stating the composition outright, or {@code null}. */
    Node atmosphereNode;
    /** The body whose air this one copies, already validated non-empty, or {@code null}. */
    String airCopyOf;

    // ---- bulk and orbit

    /** Surface gravity in Earth gravities, clamped to the modelled range; stated, it is an override. */
    Float gravityMultiplier;
    /** Mass in Earth masses, as written — the refusal's warn names the body's dimension id. */
    String mass;
    /** Radius in Earth radii, as written — same reason as {@link #mass}. */
    String radius;
    Boolean tidallyLocked;
    /** Metallicity relative to Sol, as written — same reason as {@link #mass}. */
    String metallicity;

    /** Orbital distance in the game's own distance units, floored at the modelled minimum. */
    Long orbitalDist;
    /** Base orbit angle in RADIANS, already folded into [0, 2π) as the walk folded it. */
    Double baseOrbitTheta;
    /** Orbital phase in whole DEGREES, folded modulo 360 — the unit the file and the save both use. */
    Double orbitalPhiDeg;
    boolean retrograde;
    /** Rotational period in ticks; a stated value of zero or less is warned about, not taken. */
    Integer rotationalPeriod;

    /** Sea level in blocks. */
    Integer seaLevel;
    /** Orbit height in blocks, as written — same reason as {@link #mass}. */
    String orbitHeight;

    // ---- weather: raw text, the unguarded parse is the refusal point

    String rainStartLength;
    String rainProlongationLength;
    String thunderStartLength;
    String thunderProlongationLength;
    String rainMarker;
    String thunderMarker;
    Boolean acidicRain;

    // ---- terrain and generation

    Integer genType;
    /** The terrain source name, trimmed; resolved to a {@code TerrainSource} by the applier. */
    String terrainSource;
    /** The world type name, trimmed. */
    String terrainWorldType;
    /** The terrain template path, trimmed. */
    String terrainTemplate;
    /** NOT trimmed by the parse: a generator settings string is opaque and may be whitespace-significant. */
    String terrainGeneratorOptions;

    /** A generator flag, stated as it was written — absent keeps the stock value. */
    Boolean generateCraters;
    Boolean generateCaves;
    Boolean generateVolcanos;
    Boolean generateStructures;
    Boolean generateGeodes;

    Float craterMultiplier;
    Float volcanoMultiplier;
    Float geodeMultiplier;

    /** Decoration ({@code hasShading}) stated, or null to keep the stock. */
    Boolean canDecorate;

    boolean gasGiant;

    // ---- registry-bound, carried as the file wrote them

    /** The biome palette in the {@code <biomeIds>} format, or null. */
    String biomeIds;
    /** The crater palette in the {@code <craterBiomeWeights>} format, or null. */
    String craterBiomeWeights;
    /** The laser-drill ore list as written — null also when a gas giant was stated before it. */
    String laserDrillOresRaw;
    /** The geode ore names as written, or null. */
    String geodeOresRaw;
    /** The crater ore names as written, or null. */
    String craterOresRaw;
    /** The ore table subtree, handed to the ore loader main-side, or null. */
    Node oreGenNode;
    /** The ocean block name as written, or null. */
    String oceanBlock;
    /** The filler block name (with optional {@code :meta}) as written, or null. */
    String fillerBlock;
    /** Artifact stacks in the {@code "name meta size"} form, in file order. */
    final List<String> artifacts = new ArrayList<>();
    /** Spawn entries: the numbers normalized by the parse, the entity still a name. */
    final List<Spawnable> spawnables = new ArrayList<>();
    /** Moons written inside this body, in file order. */
    final List<PlanetDeclaration> children = new ArrayList<>();

    /** One {@code <spawnable>}: the numbers the format normalizes, and the entity it names. */
    static class Spawnable {
        final int weight;
        final int groupMin;
        final int groupMax;
        final String nbt;
        final String entity;

        Spawnable(int weight, int groupMin, int groupMax, String nbt, String entity) {
            this.weight = weight;
            this.groupMin = groupMin;
            this.groupMax = groupMax;
            this.nbt = nbt;
            this.entity = entity;
        }
    }
}
