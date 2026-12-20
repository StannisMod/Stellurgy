package dev.stannismod.stellurgy.universe;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.DoubleToIntFunction;
import java.util.function.Predicate;

/**
 * The catalogue of {@link PlanetTypePreset planet types} and the two draws that use it: which type a
 * derived world IS, and which of that type's terrain generators it gets.
 *
 * <p>The stock set ships in CODE and is overridden wholesale by the {@code <planetType>} elements of
 * {@code planetDefs.xml}. XML is authoritative when present; the code answers when it is not, so a
 * trimmed or broken config degrades to stock worlds instead of producing worlds with no type at all.
 * Same shape as {@code <galaxyGen>}.</p>
 *
 * <h3>Two rules that are not obvious from the signatures</h3>
 * <ul>
 *   <li><b>Overlap is resolved by a WEIGHTED DRAW among every admitting preset</b>, never by first
 *       match. First match would make the XML's document ORDER load-bearing — a silent dependency an
 *       author cannot see — and an explicit priority attribute would be a second ordering language for
 *       something weights already express. The consequence, which is tuning and not design: a preset
 *       with wide ranges soaks probability from narrow ones, so the stock ranges are authored tight.</li>
 *   <li><b>The availability filter runs BEFORE the terrain draw, never after.</b> An entry naming a
 *       {@code WorldType} this modset does not have is dropped and the remaining weights renormalize by
 *       themselves. Filtering after the draw would silently convert that entry's whole share into the
 *       fallback — so removing one mod would not merely remove its worlds, it would make some other
 *       kind of world commoner in exact proportion.</li>
 * </ul>
 *
 * <p>An immutable value. The table a save runs with is held by that server's galaxy
 * ({@code DimensionManager.getPlanetTypes()}), read from the save's planet file when the server starts,
 * and handed to the universe schema's derivation; nothing in the process holds "the current table".</p>
 */
public final class PlanetTypes {

    // A self-contained logger rather than Stellurgy.logger: loading the mod class triggers Forge
    // bootstrap, which would break pure unit tests of the derivation this class feeds.
    /** Effectively final, process lifetime: built once at class initialisation. */
    private static final Logger LOGGER = LogManager.getLogger("Stellurgy|Universe");

    /**
     * The name reported for a world no preset admits. It is never drawn — it exists so that a hole in
     * the authored coverage produces a world that is still landable and still describable, rather than
     * a null type nothing downstream can render. Seeing it in a log means the preset table has a gap.
     */
    public static final String UNCLASSIFIED = "unclassified";

    /**
     * The ceiling on a planet's atmospheric pressure, in hundredths of an atmosphere.
     * <p>
     * <b>It is a property of the TYPE, not a statement about worlds.</b> The old value said 16
     * atmospheres, which quietly declared Venus (92) unrepresentable and a gas giant absurd — a
     * balance opinion wearing a constant's clothes. What a ceiling is legitimately for is keeping the
     * arithmetic that reads this from overflowing, so it is derived from `int` with three orders of
     * magnitude of headroom: every consumer either divides, compares, or widens to double, and the
     * largest scaling any of them applies is nowhere near a thousand.
     * <p>
     * It exists at all only while pressure is an authored integer. Once a planet carries a
     * composition and its pressure is the SUM of what is in it, there is nothing here to clamp.
     */
    public static final int MAX_ATM_PRESSURE = Integer.MAX_VALUE / 1000;

    private final List<PlanetTypePreset> presets;

    /**
     * Whether a foreign {@code WorldType} of this name exists in the running modset. This class is
     * boot-independent and cannot ask: the default answers as a headless derivation must — no
     * foreign generator exists — and production wraps the table with the registry-resolving probe
     * from the main-side wiring; a unit test hands in its own.
     */
    private final Predicate<String> worldTypeAvailable;

    private PlanetTypes(List<PlanetTypePreset> presets, Predicate<String> worldTypeAvailable) {
        this.presets = presets;
        this.worldTypeAvailable = worldTypeAvailable;
    }

    // ─── The catalogue ─────────────────────────────────────────────────────────

    /**
     * The code-shipped table. Its availability probe is the headless answer — no foreign generator
     * exists — which the stock presets never consult (every stock entry names Stellurgy's own
     * generator); a running modset gets its table from the main-side {@code PlanetTypesWiring}
     * factory, which wraps this one with the registry-resolving probe.
     */
    public static PlanetTypes stock() {
        return new PlanetTypes(stockPresets(), PlanetTypes::noForeignWorldType);
    }

    /**
     * The table a planet file authors (its {@code <planetType>} elements). {@code null} or empty means
     * the file states none, and the code-shipped table is in force.
     *
     * <p><b>The availability probe is the headless answer: no foreign generator exists.</b> An
     * authored table whose entries name other mods' {@code WorldType}s must be wrapped
     * ({@link #withWorldTypeAvailability}) before those entries can draw — production does that in
     * the main-side {@code PlanetTypesWiring} factory, which resolves names against the running
     * modset. Unwrapped, every foreign entry is dropped exactly as if its mod were absent.</p>
     */
    public static PlanetTypes authored(List<PlanetTypePreset> authored) {
        if (authored == null || authored.isEmpty()) {
            return stock();
        }
        return new PlanetTypes(Collections.unmodifiableList(new ArrayList<>(authored)),
                PlanetTypes::noForeignWorldType);
    }

    /** This table, judging terrain availability by {@code probe} instead of this table's current answer. */
    public PlanetTypes withWorldTypeAvailability(Predicate<String> probe) {
        return new PlanetTypes(presets, probe);
    }

    /** Every preset in this table, in authored order. Never empty. */
    public List<PlanetTypePreset> presets() {
        return presets;
    }

    /** The preset of that name, or {@code null}. */
    public PlanetTypePreset byName(String name) {
        if (name == null) {
            return null;
        }
        for (PlanetTypePreset p : presets) {
            if (p.name().equalsIgnoreCase(name)) {
                return p;
            }
        }
        return null;
    }

    // ─── The draws ─────────────────────────────────────────────────────────────

    /**
     * Every preset whose declared region admits this world. May be empty (an authoring gap).
     *
     * <p><b>Each candidate is tested at the temperature the world would have IF IT WERE THAT TYPE.</b>
     * A preset states its surface, a surface has an albedo, and the albedo is part of what sets the
     * temperature — so admitting every candidate at one temperature and then applying the winner's
     * albedo produced worlds outside their own declared band: an {@code ocean} preset admitting
     * 255&ndash;380 K would be handed to a world that its own albedo of 0.10 then warms to 393 K.</p>
     *
     * <p>It is not circular and it does not iterate: the caller hands in a FUNCTION from albedo to
     * temperature, so each candidate is evaluated once, against its own number. That also keeps the
     * LAW out of this class — it stays a table matcher and never learns what a star is or how one
     * warms a world.</p>
     *
     * @param temperatureForAlbedo what this world's surface temperature would be at a given albedo
     */
    public List<PlanetTypePreset> candidates(int pressure,
                                                    DoubleToIntFunction temperatureForAlbedo,
                                                    int gravityPercent, boolean gasGiant) {
        List<PlanetTypePreset> out = new ArrayList<>();
        for (PlanetTypePreset p : presets) {
            if (p.admits(pressure, temperatureForAlbedo.applyAsInt(p.albedo()), gravityPercent,
                    gasGiant)) {
                out.add(p);
            }
        }
        return out;
    }

    /**
     * The type of a world at these parameters, drawn by weight among everything that admits it.
     * {@code hash} is the derivation's own draw — the same {@code (seed, cell)} always lands on the
     * same type.
     *
     * <p>When nothing admits the world, the WIDEST admitting-by-temperature stock shape is not
     * substituted and no preset is invented: the answer is {@code null}, and the caller reports the
     * world as {@link #UNCLASSIFIED}. A silent substitution would hide the authoring gap forever.</p>
     */
    public PlanetTypePreset drawType(int pressure,
                                            DoubleToIntFunction temperatureForAlbedo,
                                            int gravityPercent, boolean gasGiant, long hash,
                                            ReportOnce reports) {
        List<PlanetTypePreset> admitting = candidates(pressure, temperatureForAlbedo, gravityPercent,
                gasGiant);
        if (admitting.isEmpty()) {
            // Reported at the NEUTRAL reading, which is the one number that describes the world rather
            // than one of the types that declined it — an author widening a range needs to know where
            // the world actually sits, not where the last candidate would have put it.
            int neutral = temperatureForAlbedo.applyAsInt(PlanetTypePreset.EARTH_ALBEDO);
            if (reports.first("noPlanetType:" + gasGiant + ':' + pressure / 50 + ':'
                    + neutral / 25 + ':' + gravityPercent / 25)) {
                LOGGER.warn("no planet type admits a world at pressure {}, {} K, gravity {}% (gasGiant={})"
                        + " - it will be reported as '{}'. Widen a <planetType> range to cover it.",
                        pressure, neutral, gravityPercent, gasGiant, UNCLASSIFIED);
            }
            return null;
        }
        long total = 0L;
        for (PlanetTypePreset p : admitting) {
            total += p.weight();
        }
        long r = Math.floorMod(hash, Math.max(1L, total));
        for (PlanetTypePreset p : admitting) {
            if (r < p.weight()) {
                return p;
            }
            r -= p.weight();
        }
        return admitting.get(admitting.size() - 1);
    }

    /**
     * The terrain generator a world of type {@code preset} gets, drawn by weight over the entries this
     * modset can actually run. Never {@code null}: a preset whose every entry names a missing mod falls
     * back to Stellurgy's own generator, which is the one thing always present.
     */
    public TerrainOption drawTerrain(PlanetTypePreset preset, long hash, ReportOnce reports) {
        if (preset == null) {
            return TerrainOption.ofNative(0, 1);
        }
        // D6: drop the unavailable entries FIRST, then draw over what is left.
        List<TerrainOption> available = new ArrayList<>();
        for (TerrainOption option : preset.terrain()) {
            if (!option.needsForeignWorldType() || worldTypeAvailable.test(option.worldType())) {
                available.add(option);
            }
        }
        if (available.isEmpty()) {
            if (reports.first("noTerrain:" + preset.name())) {
                LOGGER.warn("planet type '{}' has no runnable terrain source in this modset (every "
                        + "<gen> entry names a WorldType that is not registered) - falling back to the "
                        + "native generator.", preset.name());
            }
            return TerrainOption.ofNative(0, 1);
        }
        long total = 0L;
        for (TerrainOption option : available) {
            total += option.weight();
        }
        long r = Math.floorMod(hash, Math.max(1L, total));
        for (TerrainOption option : available) {
            if (r < option.weight()) {
                return option;
            }
            r -= option.weight();
        }
        return available.get(available.size() - 1);
    }

    // ─── The stock table ───────────────────────────────────────────────────────

    /**
     * The code-shipped presets. Ranges are authored TIGHT and made to TOUCH rather than overlap
     * broadly: a wide preset soaks probability from every narrow one it contains, so an "everything
     * else" catch-all would quietly become the commonest world in the galaxy.
     *
     * <p>Astronomy on the left of each comment, the Stellurgy lever it is expressed through on
     * the right. Every number here is a balance knob and none of them is a contract.</p>
     *
     * <p>A band that ends at {@link #MAX_ATM_PRESSURE} means UNBOUNDED ABOVE and is
     * written that way on purpose. These ceilings used to be the literal value that constant then had,
     * which made every band a silent bet on it: the day the ceiling moved, worlds denser than the old
     * figure stopped matching any preset at all and were generated with no type. A band whose upper
     * limit is a real statement about the world - a desert, an ocean, an earthlike - carries its own
     * number instead.</p>
     */
    public static List<PlanetTypePreset> stockPresets() {
        List<PlanetTypePreset> l = new ArrayList<>();

        // The commonest body class of all — every airless moon, Mercury. Defined by having no air at
        // all, which is why its pressure band is the tight one and its temperature band is not: an
        // airless rock is as plausible baking beside its star as frozen far from it.
        l.add(PlanetTypePreset.builder("barren").albedo(0.12d).weight(30)
                .pressure(0, 25).temperature(0, 1500).gravity(1, 90)
                .biomes("stellurgy:moon;30,stellurgy:moondark;20")
                .terrain(TerrainOption.ofNative(0, 1))
                .build());

        // Everything past the snow line, thin-aired or thick: Europa and Titan are the same class of
        // world, and which of the two you get is how much nitrogen the gravity managed to keep.
        l.add(PlanetTypePreset.builder("ice").albedo(0.60d).weight(22)
                .pressure(0, MAX_ATM_PRESSURE).temperature(0, 200).gravity(1, 400)
                .biomes("stellurgy:moondark;10,minecraft:ice_flats;30,minecraft:ice_mountains;20")
                .terrain(TerrainOption.ofNative(0, 1))
                .build());

        // Tight inner orbits, common around M dwarfs. A molten surface under whatever the rock itself
        // boiled off, which can be a great deal — hence no pressure ceiling.
        l.add(PlanetTypePreset.builder("lava").albedo(0.10d).weight(12)
                .pressure(0, MAX_ATM_PRESSURE).temperature(700, 6000).gravity(5, 400)
                .biomes("stellurgy:volcanic;30,stellurgy:volcanicbarren;20,"
                        + "stellurgy:hotdryrock;10")
                .terrain(TerrainOption.ofNative(0, 1))
                .build());

        // Venus-like, and likely common in the hot zone: a thick atmosphere doing the warming, which is
        // why the band is keyed on the PRESSURE floor rather than on where the world orbits.
        l.add(PlanetTypePreset.builder("greenhouse").albedo(0.75d).weight(14)
                .pressure(150, MAX_ATM_PRESSURE).temperature(275, 1000).gravity(20, 400)
                .biomes("stellurgy:hotdryrock;30,stellurgy:volcanicbarren;10")
                .terrain(TerrainOption.ofNative(0, 1))
                .build());

        // The commonest planet class in the galaxy, and absent from the Solar System entirely. Defined
        // by MASS, not by climate: a super-Earth is one whether it is frozen or baked.
        l.add(PlanetTypePreset.builder("superearth").albedo(0.30d).weight(16)
                .pressure(0, MAX_ATM_PRESSURE).temperature(0, 900).gravity(160, 400)
                .biomes("stellurgy:stormland;30,stellurgy:hotdryrock;10")
                .terrain(TerrainOption.ofNative(0, 1))
                .build());

        // A common end state of water loss: warm, dry, and holding just enough air to blow it around.
        l.add(PlanetTypePreset.builder("desert").albedo(0.30d).weight(16)
                .pressure(0, 200).temperature(200, 700).gravity(10, 200)
                .biomes("stellurgy:hotdryrock;30,minecraft:desert;20,minecraft:mesa;10")
                .terrain(TerrainOption.ofNative(0, 1))
                .build());

        // Hypothesised but plausible: no exposed continent worth the name, and a deep global sea.
        l.add(PlanetTypePreset.builder("ocean").albedo(0.10d).weight(7).allowsOxygen(true)
                .pressure(60, 400).temperature(255, 380).gravity(50, 190)
                .seaLevel(96)
                .biomes("stellurgy:oceanspires;30,minecraft:deep_ocean;30,minecraft:ocean;20")
                .terrain(TerrainOption.ofNative(0, 1))
                .build());

        // Life without oxygen — the crystal / stormland / alien-forest biomes, all written and nearly
        // unused today. Deliberately narrow: a find, not a background.
        l.add(PlanetTypePreset.builder("exotic").albedo(0.30d).weight(5)
                .pressure(40, MAX_ATM_PRESSURE).temperature(200, 430).gravity(10, 220)
                .biomes("stellurgy:crystalchasms;30,stellurgy:stormland;20,"
                        + "stellurgy:alien_forest;10")
                .terrain(TerrainOption.ofNative(0, 1))
                .build());

        // Very rare, and rare on purpose: the conjunction is physics, the oxygen on top is biology.
        l.add(PlanetTypePreset.builder("earthlike").albedo(0.30d).weight(3).allowsOxygen(true)
                .pressure(50, 220).temperature(255, 325).gravity(60, 145)
                .biomes("minecraft:plains;30,minecraft:forest;25,minecraft:extreme_hills;15,"
                        + "minecraft:ocean;15,stellurgy:marsh;10")
                .terrain(TerrainOption.ofNative(0, 1))
                .build());

        // ~10-20% of stars. A real destination — fuel skimming and moons — but never a landing.
        // Its bands are deliberately the widest in the table: a giant is a giant, and nothing else in
        // this list will ever admit one, so a gap here would leave a whole body class untyped.
        l.add(PlanetTypePreset.builder("gasgiant").albedo(0.50d).weight(14).gasGiant(true).tidallyLockable(false)
                .pressure(0, MAX_ATM_PRESSURE).temperature(0, 1500).gravity(1, 400)
                .terrain(TerrainOption.ofNative(0, 1))
                .build());

        // Neptune and Uranus: the same, further out and colder.
        l.add(PlanetTypePreset.builder("icegiant").albedo(0.50d).weight(9).gasGiant(true).tidallyLockable(false)
                .pressure(0, MAX_ATM_PRESSURE).temperature(0, 250).gravity(1, 300)
                .terrain(TerrainOption.ofNative(0, 1))
                .build());

        return Collections.unmodifiableList(l);
    }

    /**
     * The availability answer when there is no registry to ask: nothing foreign exists. The stock
     * presets never consult it (every stock entry is native); an authored table that names foreign
     * generators must be wrapped with a real probe first — see {@link #authored}.
     */
    private static boolean noForeignWorldType(String name) {
        return false;
    }
}
