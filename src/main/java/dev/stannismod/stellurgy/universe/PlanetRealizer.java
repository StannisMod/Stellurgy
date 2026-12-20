package dev.stannismod.stellurgy.universe;

import dev.stannismod.stellurgy.api.Constants;
import dev.stannismod.stellurgy.api.dimension.solar.StellarBody;
import dev.stannismod.stellurgy.dimension.BodyPassport;
import dev.stannismod.stellurgy.dimension.DimensionManager;
import dev.stannismod.stellurgy.dimension.DimensionProperties;
import dev.stannismod.stellurgy.space.GalacticCoord;
import dev.stannismod.stellurgy.util.AstronomicalBodyHelper;
import dev.stannismod.stellurgy.util.XMLPlanetLoader;
import net.minecraft.block.Block;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ResourceLocation;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * The seam where a scanned dot becomes a world: turning a procedural {@link SystemBody} into a real
 * dimension a ship can put down on.
 *
 * <p>Without this the procedural galaxy is look-but-do-not-touch. Every body the generator places
 * carries {@link Constants#INVALID_PLANET}, and {@code isDescendTarget()} is false for all of them, so a
 * system full of planets has nowhere to land.</p>
 *
 * <h3>The four rules this class exists to keep</h3>
 * <ol>
 *   <li><b>An ARRIVAL realizes, and nothing else does.</b> Scanning is cheap, remote and repeatable, and
 *       the tier schema answers a scan from the derivation on purpose — so minting on a scan would let
 *       one telescope sweep allocate dimensions by the dozen. For a body a ship can stand on the
 *       arrival is a DESCENT ({@link #realize}); a gas giant cannot be descended into, so its arrival
 *       is a craft entering its ZONE ({@link #realizeOnZoneEntry}), and what it gets is properties
 *       with no Forge world. Moons obey the same rule on their own account rather than being realized
 *       eagerly with a parent.</li>
 *   <li><b>Realization MATERIALIZES what was already derived; it never rolls fresh values.</b> Mass,
 *       atmosphere, temperature and water are promised to a telescope from across the system, so a
 *       landing that disagreed with the scan would make the whole tier schema a lie. This is why
 *       {@code generateRandom} cannot be reused here: it walks a shared {@code Random}, allocates an id
 *       immediately, and seeds a biome roll from {@code System.nanoTime()} — none of which can answer
 *       the same question twice.</li>
 *   <li><b>After realization the SAVE is authoritative.</b> The body is pinned, the dimension is
 *       registered and its properties are written down; a later seed, config, XML or modset change must
 *       not move or reshape a planet somebody has stood on.</li>
 *   <li><b>A realized planet is never un-realized.</b> There is no eviction path here on purpose. A long
 *       game accumulates dimensions in proportion to the planets a player has actually LANDED on, which
 *       is bounded by play rather than by the size of the galaxy — and rule 1 is what keeps that bound
 *       tight.</li>
 * </ol>
 *
 * <p>Server main thread only.</p>
 */
public final class PlanetRealizer {

    /** Effectively final, process lifetime: built once at class initialisation. */
    private static final Logger LOGGER = LogManager.getLogger("Stellurgy|Universe");

    private PlanetRealizer() {
    }

    /**
     * Realize the descend-target body standing in {@code bodyCell}, returning its dimension id — or
     * {@link Constants#INVALID_PLANET} when that cell holds nothing anyone could land on.
     *
     * <p><b>Idempotent.</b> A cell whose body already has a world answers with that world; a second
     * descent into the same cell therefore reuses the dimension instead of minting another. Every
     * entry point ends in the same {@link #materializeVariant}, so that "one body, one world" cannot
     * be true in one caller and false in another.</p>
     */
    public static int realize(MinecraftServer server, SystemBody approached) {
        if (server == null || approached == null) {
            return Constants.INVALID_PLANET;
        }
        UniverseRegistry registry = UniverseRegistry.get(server);
        if (registry == null) {
            return Constants.INVALID_PLANET;
        }
        GalacticCoord bodyCell = approached.name();

        // Pin FIRST. A touch is what freezes a procedural system into the save, and by the time this
        // body has a dimension its surroundings must already be unable to drift away from under it.
        registry.pinSystem(bodyCell);

        // THE KIND IS REFUSED BEFORE THE WORLD IS LOOKED UP. This entry point is a DESCENT, and a body
        // nobody can stand on is not one whatever it holds - a gas giant now has a dimension of its own
        // (its moons need a parent to hang off), so the idempotent "already realized" answer below
        // would otherwise hand a caller the giant's world and read as permission to land on it.
        if (!approached.kind().canDescend()) {
            return Constants.INVALID_PLANET;
        }

        OptionalInt variantOpt = registry.variantOf(approached);
        if (!variantOpt.isPresent()) {
            return Constants.INVALID_PLANET; // not a body of that cell, or nothing landable
        }
        int variant = variantOpt.getAsInt();

        OptionalInt existing = registry.realizedDimAt(bodyCell, variant);
        if (existing.isPresent()) {
            return existing.getAsInt();
        }

        Optional<GalacticCoord> anchorOpt = registry.anchorForCell(bodyCell);
        if (!anchorOpt.isPresent()) {
            return Constants.INVALID_PLANET;
        }
        GalacticCoord anchor = anchorOpt.get();

        List<SystemBody> here = registry.realizableBodiesAt(bodyCell);
        if (variant >= here.size()) {
            return Constants.INVALID_PLANET;
        }
        SystemBody target = here.get(variant);
        if (!target.kind().canDescend() || target.dimId() != Constants.INVALID_PLANET) {
            return Constants.INVALID_PLANET;
        }
        // The parent a moon hangs off, and it is in ANOTHER CELL: a moon is named inside its parent's
        // ZONE, whose key IS the parent's cell, so the lookup follows the name rather than searching
        // the moon's own neighbourhood. It searched the moon's own cell while the two shared one —
        // and that search silently found nothing the moment they stopped, refusing to realize any
        // moon in the galaxy while reporting only "nothing landable in that cell".
        //
        // The zone-less branch is not dead code: a body whose parent states no mass has no zone to
        // divide, and its moons fall back to sharing its cell (announced by SystemContent). There the
        // family really is right here, and the old search is the right one.
        GalacticCoord parentCell = bodyCell.zone() == null
                ? bodyCell : GalacticCoord.fromCellKey(bodyCell.zone());
        List<SystemBody> parentFamily = parentCell == null || parentCell.sameCell(bodyCell)
                ? here : registry.realizableBodiesAt(parentCell);
        SystemBody parentBody = null;
        int parentVariant = -1;
        for (int i = 0; i < parentFamily.size(); i++) {
            if (parentFamily.get(i).kind() != SystemBodyKind.MOON) {
                parentBody = parentFamily.get(i);
                parentVariant = i;
                break;
            }
        }
        // A moon whose parent cannot be found cannot be built: the family is what gives it its star,
        // its orbit and its sky.
        if (parentBody == null && target.kind() == SystemBodyKind.MOON) {
            LOGGER.error("[UNIVERSE] not realizing the moon at {}: its zone {} names no body that "
                    + "could be its parent, so it has nothing to hang off", bodyCell.cellKey(),
                    bodyCell.zone());
            return Constants.INVALID_PLANET;
        }
        if (parentCell == null) {
            parentCell = bodyCell;
        }

        // A MOON NEEDS ITS PARENT TO EXIST AS A PLACE. Moon-ness is carried by a parent dimension id,
        // so a moon realized while its parent has none is written down as a PLANET standing at the
        // parent's own distance from the star - silently, and permanently, because nothing re-parents
        // it when the parent is realized afterwards. There are two ways in and only one of them is an
        // ordering accident: a ship reaches a moon before its rocky parent (a moon orbits at a few
        // parent radii, so it is often the nearer body), and a GAS GIANT is not a descent target at
        // all, so its up-to-five moons would take that path every single time.
        // Realizing the parent here does not break rule 1 above. That rule bounds minting by what a
        // player LANDS on, and this is bounded by the same thing - at most one parent per moon-first
        // landing, never a sweep. A parent nobody can stand on costs less still: registerDim gives a
        // gas giant its properties and no Forge dimension, because it has no surface.
        if (target.kind() == SystemBodyKind.MOON
                && parentBody.dimId() == Constants.INVALID_PLANET) {
            // Minted in the PARENT's cell, at the parent's own variant in that cell's family.
            int parentDim = materializeVariant(registry, anchor, parentCell, parentVariant,
                    parentBody, null);
            if (parentDim == Constants.INVALID_PLANET) {
                LOGGER.error("[UNIVERSE] not realizing the moon at {}: its parent could not be given "
                        + "a world, and a parentless moon is written down as a planet at the parent's "
                        + "orbit with every moon path dead for it", bodyCell.cellKey());
                return Constants.INVALID_PLANET;
            }
            // Both lists are SNAPSHOTS: the parent inside them still carries INVALID_PLANET. Re-read
            // both, so the parent handed to materialize is the one that now has a world.
            here = registry.realizableBodiesAt(bodyCell);
            parentFamily = parentCell.sameCell(bodyCell) ? here
                    : registry.realizableBodiesAt(parentCell);
            if (variant >= here.size() || parentVariant >= parentFamily.size()) {
                return Constants.INVALID_PLANET;
            }
            target = here.get(variant);
            parentBody = parentFamily.get(parentVariant);
        }

        return materializeVariant(registry, anchor, bodyCell, variant, target, parentBody);
    }

    /**
     * Give a gas giant its {@link DimensionProperties} — and no Forge world, it has no surface —
     * because a craft has just been recorded inside its ZONE, returning its dimension id. Answers
     * {@link Constants#INVALID_PLANET} for every other kind, and that is not a failure: a body that
     * can be descended into is realized by its descent, and the rest are not places at all.
     *
     * <p>A giant needs this entry of its own. Its properties are what an orbital harvester works
     * against and what a station over it is parented to, and {@link #realize} refuses it on purpose,
     * so without a second arrival the only way a derived giant ever became a place was a landing on
     * one of its moons — and a giant with no moons never did.</p>
     *
     * <p>Idempotent, like {@code realize}: a giant already realized answers with its dimension, so
     * the caller may report every recording of a craft in the zone, not only the first.</p>
     */
    public static int realizeOnZoneEntry(MinecraftServer server, SystemBody zoneBody) {
        if (server == null || zoneBody == null || zoneBody.kind() != SystemBodyKind.GAS_GIANT) {
            return Constants.INVALID_PLANET;
        }
        if (zoneBody.dimId() != Constants.INVALID_PLANET) {
            return zoneBody.dimId();
        }
        UniverseRegistry registry = UniverseRegistry.get(server);
        if (registry == null) {
            return Constants.INVALID_PLANET;
        }
        GalacticCoord bodyCell = zoneBody.name();
        // Pinned before anything is minted, for the reason realize gives: the giant's surroundings
        // must not be able to drift away from under the properties it is about to receive.
        registry.pinSystem(bodyCell);

        OptionalInt variantOpt = registry.variantOf(zoneBody);
        if (!variantOpt.isPresent()) {
            LOGGER.error("[UNIVERSE] a craft entered the zone of the gas giant at {} but the giant is "
                    + "not a body of its cell, so it gets no properties and nothing can harvest it",
                    bodyCell.cellKey());
            return Constants.INVALID_PLANET;
        }
        int variant = variantOpt.getAsInt();
        OptionalInt existing = registry.realizedDimAt(bodyCell, variant);
        if (existing.isPresent()) {
            return existing.getAsInt();
        }
        Optional<GalacticCoord> anchorOpt = registry.anchorForCell(bodyCell);
        if (!anchorOpt.isPresent()) {
            LOGGER.error("[UNIVERSE] a craft entered the zone of the gas giant at {} but its cell "
                    + "belongs to no system, so the giant gets no properties", bodyCell.cellKey());
            return Constants.INVALID_PLANET;
        }
        // Re-read from the pinned family: the body handed in may be a derived instance, and the one
        // materialize rewrites must be the one the save now holds.
        List<SystemBody> family = registry.realizableBodiesAt(bodyCell);
        if (variant >= family.size()) {
            return Constants.INVALID_PLANET;
        }
        return materializeVariant(registry, anchorOpt.get(), bodyCell, variant, family.get(variant),
                null);
    }

    /**
     * Mint the world for one body of a cell, whatever its kind - the half of {@link #realize} that runs
     * once the body has been identified and the descent rules have had their say.
     *
     * <p>Separate from {@code realize} because it is also how a MOON's parent is given a place to be:
     * that call must not be refused for a body nobody can land on, since a gas giant is exactly such a
     * body and its moons need it. The "can you descend into this" question therefore belongs to the
     * caller, and this method asks only whether the body can be MATERIALIZED.</p>
     */
    private static int materializeVariant(UniverseRegistry registry, GalacticCoord anchor,
                                          GalacticCoord bodyCell, int variant, SystemBody target,
                                          SystemBody parentBody) {
        Optional<StellarBody> starOpt = registry.starAt(bodyCell);
        if (!starOpt.isPresent()) {
            LOGGER.warn("[UNIVERSE] cannot realize the body at {}: its system has no star", bodyCell.cellKey());
            return Constants.INVALID_PLANET;
        }
        StellarBody star = starOpt.get();

        // A procedural star keeps its SYNTHETIC NEGATIVE id — the pin already made that id a durable key
        // in the save — but the catalogue has to learn about it, because a planet resolves its sun,
        // its sky colour and its orbital period through the star list.
        if (DimensionManager.getInstance().getStar(star.getId()) == null) {
            DimensionManager.getInstance().addStar(star);
        } else {
            star = DimensionManager.getInstance().getStar(star.getId());
        }

        int dimId = DimensionManager.getInstance().getNextFreeDim(DimensionManager.getInstance().getDimOffset());
        if (dimId == Constants.INVALID_PLANET) {
            LOGGER.error("[UNIVERSE] no free dimension id left to realize the body at {}", bodyCell.cellKey());
            return Constants.INVALID_PLANET;
        }

        BodyProfile profile = registry.derivedProfileOf(anchor, target, variant, star);
        DimensionProperties props = materialize(dimId, profile, star, target, parentBody);

        if (!DimensionManager.getInstance().registerDim(props, true)) {
            LOGGER.error("[UNIVERSE] dimension {} was already registered while realizing {}", dimId,
                    bodyCell.cellKey());
            return Constants.INVALID_PLANET;
        }
        if (!registry.realizeBody(bodyCell, variant, dimId)) {
            LOGGER.error("[UNIVERSE] realized dimension {} for {} but the body could not be rewritten - "
                    + "the world exists and nothing points at it", dimId, bodyCell.cellKey());
            return Constants.INVALID_PLANET;
        }
        LOGGER.info("[UNIVERSE] realized {} '{}' as dim {} at cell {} (type {}, {} K, {} atm-units, {}% g)",
                profile.kind(), props.getName(), dimId, bodyCell.cellKey(), profile.typeName(),
                profile.temperatureKelvin(), profile.pressure(), profile.gravityPercent());
        return dimId;
    }

    /**
     * Write a derived profile into a real {@link DimensionProperties}. Everything physical comes from
     * the profile; everything cosmetic is derived from those same numbers, so nothing here consults a
     * {@code Random}.
     */
    private static DimensionProperties materialize(int dimId, BodyProfile profile, StellarBody star,
                                                   SystemBody body, SystemBody parentBody) {
        DimensionProperties props = new DimensionProperties(dimId);
        props.setName(star.getName() + " " + dimId);

        props.setParentOrbitalDistance(Math.max(BodyPassport.MIN_DISTANCE, profile.orbitalDistance()));
        // A MOON must be realized as a moon. Without this it became a planet standing at its parent's
        // exact orbit forever, and every moon-specific path — the parent-mass period law, the moon sky,
        // the moon branch of orbitThetaAt — was dead for it, because isMoon() answered false.
        // Its own distance from the parent lives in the law its CELL rides — a moon's cell rides the
        // moon, so that law IS the moon's orbit about its parent. profile.orbitalDistance() is the
        // PARENT's distance from the star, which is what its climate is derived from and must stay.
        // (Read off `offsetLaw()` until 2026-09-05, which was right while a moon moved inside its
        // parent's cell and became a silent zero the moment it stopped: every moon in the galaxy
        // would have been realized at MIN_DISTANCE, i.e. inside its parent.)
        if (body != null && body.kind() == SystemBodyKind.MOON && parentBody != null
                && parentBody.dimId() != Constants.INVALID_PLANET) {
            DimensionProperties parentProps =
                    DimensionManager.getInstance().getDimensionProperties(parentBody.dimId());
            if (parentProps != null) {
                long localOrbit = Math.round(body.frame().law().distUnits());
                props.setParentOrbitalDistance(Math.max(BodyPassport.MIN_DISTANCE, localOrbit));
                props.setParentPlanet(parentProps);
            } else {
                LOGGER.warn("[UNIVERSE] moon {} realized without a parent: dim {} has no properties",
                        body.name().cellKey(), parentBody.dimId());
            }
        }
        // AFTER the parent, because setStar lists the body among the star's planets unless it is
        // already a moon. Bound first, a moon was listed under its star as well as under its planet.
        props.setStar(star);
        // The orbital angle is taken from the body's own law, so the planet the sky shows and the
        // planet the orbital elements describe are in the same place. A body's own law is the law
        // its CELL rides, at every level: a planet's cell rides the planet round its star and a
        // moon's rides the moon round its planet. This used to branch on MOON and read the offset
        // law instead, because a moon then shared its parent's frame and going through it would
        // have handed the moon its parent's angle; the branch had one answer once a moon got a cell
        // of its own, and keeping it would have handed every moon an angle of zero.
        BodyEphemeris ownLaw = body.frame().law();
        props.setBaseOrbitTheta(ownLaw.baseTheta());
        props.setOrbitTheta(props.getBaseOrbitTheta());

        // STATED, never recomputed: the profile's number is the one a telescope already reported, and
        // materialization is the moment it becomes the world's. The albedo is applied below, and after
        // the derivation's second pass a recompute would reproduce this exact value anyway — which is
        // the invariant, not a coincidence to lean on.
        props.setAverageTemp(profile.temperatureKelvin());
        props.setBulk(profile.massEarths(), profile.radiusEarths());
        props.setTidallyLocked(profile.tidallyLocked());
        props.setHasRings(profile.hasRings());
        props.setMetallicity(profile.metallicity());
        props.setGasGiant(profile.kind() == SystemBodyKind.GAS_GIANT);
        // Last of the body's facts, because the air is decided by all of them. The profile already
        // states only what the body keeps, so the total realized here is the total its scan reported.
        props.realizeAtmosphere(profile.hasOxygen(), profile.pressure());
        props.setRotationalPeriod(rotationalPeriodOf(profile, star));

        applyTerrain(props, profile.terrain());

        PlanetTypePreset preset = profile.preset();
        if (preset != null) {
            // The type states what the surface is made of, so it states how much light it throws back.
            props.setAlbedo(preset.albedo());
            if (!preset.biomes().isEmpty()) {
                XMLPlanetLoader.applyBiomeList(props, preset.biomes());
            }
            if (preset.seaLevel() != PlanetTypePreset.SEA_LEVEL_UNSET) {
                props.setSeaLevel(preset.seaLevel());
            }
            if (!preset.oceanBlock().isEmpty()) {
                Block block = Block.REGISTRY.getObject(new ResourceLocation(preset.oceanBlock()));
                if (block != null) {
                    props.setOceanBlock(block.getDefaultState());
                }
            }
            if (preset.oreProperties() != null) {
                props.oreProperties = preset.oreProperties();
            }
        }
        // No palette from the type: let the world derive one from its own climate, which is what an
        // authored planet with no <biomeIds> does.
        if (props.getBiomes().isEmpty() && props.hasSurface()) {
            props.addBiomes(props.getViableBiomes(true));
        }
        props.initDefaultAttributes();
        return props;
    }

    private static void applyTerrain(DimensionProperties props, TerrainOption terrain) {
        if (terrain == null) {
            return;
        }
        // Fixed HERE and never re-derived: from this point the save owns how this world generates, so a
        // pack that later adds or removes a world generator cannot reshape ground somebody has walked on.
        props.setTerrainSource(terrain.source());
        props.setTerrainWorldType(terrain.worldType());
        props.setTerrainTemplate(terrain.template());
        props.setTerrainGeneratorOptions(terrain.options());
        props.setGenType(terrain.genType());
    }

    /**
     * How long this world's day is. A locked world's rotation IS its orbit — that is what locking means
     * — and every other world keeps the legacy gravity-derived period so procedural planets have the
     * same spread of day lengths the game has always had.
     */
    private static int rotationalPeriodOf(BodyProfile profile, StellarBody star) {
        if (profile.tidallyLocked()) {
            double days = AstronomicalBodyHelper.getOrbitalPeriod(profile.orbitalDistance(), star.getMass());
            double ticks = days * AstronomicalBodyHelper.TICKS_PER_DAY;
            if (!(ticks > 0d) || ticks > Integer.MAX_VALUE) {
                return Integer.MAX_VALUE;
            }
            return (int) ticks;
        }
        // Spin is a property of the body, drawn where every other one is derived. It used to be
        // computed here from surface GRAVITY, which does not bear on rotation at all.
        return profile.rotationalPeriodTicks();
    }

    // angleOf — recovering a body's orbital angle from where its cell ended up — is gone: the angle is
    // now carried by the body's own law, which is what the cell was derived FROM. Recovering it was
    // only ever an approximation of the drawn value, accurate to whatever the cell grid could express.
}
