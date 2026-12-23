package dev.stannismod.stellurgy.affs.config;

import net.minecraftforge.common.config.Configuration;

import java.io.File;

public final class ModConfig {

    private static final String CATEGORY_IMPACT = "impact";
    private static final String CATEGORY_SHIELD = "shield";
    private static final String CATEGORY_CONTOUR = "contour";
    private static final String CATEGORY_BUFFERS = "buffers";
    private static final String CATEGORY_WEAPONS = "weapons";
    private static final String CATEGORY_CONTAINMENT = "containment";

    // Distinct roles for the three shield-energy buffers (each tunable):
    //  - generatorShieldBuffer: small conversion-smoothing store in the shield generator (a few ticks
    //    of FE->shield conversion), so a generator hoards no meaningful reserve on its own;
    //  - generatorFeBuffer: the generator's raw-FE intake buffer, kept equally small;
    //  - emitterCoilBuffer: the emitter's small, fast field-hold coil (activation is a fraction of it);
    //  - accumulatorBuffer: the bulk reserve held by the dedicated accumulator block.
    public static final int DEFAULT_GENERATOR_SHIELD_BUFFER = 16_000;
    public static final int DEFAULT_GENERATOR_FE_BUFFER = 16_000;
    public static final int DEFAULT_EMITTER_COIL_BUFFER = 40_000;
    public static final int DEFAULT_ACCUMULATOR_BUFFER = 500_000;

    /** Effectively final, process lifetime: written only by ModConfig.load. */
    private static Configuration configuration;

    /** Effectively final, process lifetime: written only by ModConfig.sync. */
    public static int generatorShieldBuffer = DEFAULT_GENERATOR_SHIELD_BUFFER;
    /** Effectively final, process lifetime: written only by ModConfig.sync. */
    public static int generatorFeBuffer = DEFAULT_GENERATOR_FE_BUFFER;
    /** Effectively final, process lifetime: written only by ModConfig.sync. */
    public static int emitterCoilBuffer = DEFAULT_EMITTER_COIL_BUFFER;
    /** Effectively final, process lifetime: written only by ModConfig.sync. */
    public static int accumulatorBuffer = DEFAULT_ACCUMULATOR_BUFFER;

    /** Effectively final, process lifetime: written only by ModConfig.sync. */
    public static double entityImpactEnergyPerVelocitySq = 160.0D;
    /** Effectively final, process lifetime: written only by ModConfig.sync. */
    public static double projectileImpactEnergyPerVelocitySq = 320.0D;
    /** Effectively final, process lifetime: written only by ModConfig.sync. */
    public static double energyProjectileImpactEnergy = 10_000.0D;
    /** Effectively final, process lifetime: written only by ModConfig.sync. */
    public static double explosionImpactEnergyPerResistance = 12.0D;
    /** Effectively final, process lifetime: written only by ModConfig.sync. */
    public static double shieldCollisionBaseEnergyCost = 100.0D;
    /** Effectively final, process lifetime: written only by ModConfig.sync. */
    public static double shieldEnergyResistanceBias = 0.5D;
    /** Effectively final, process lifetime: written only by ModConfig.sync. */
    public static double shieldActivationThreshold = 0.5D;
    /** Effectively final, process lifetime: written only by ModConfig.sync. */
    public static double minimumImpactEnergyCost = 1.0D;
    /** Effectively final, process lifetime: written only by ModConfig.sync. */
    public static double shieldCollisionMinDamageEnergy = 25.0D;
    /** Effectively final, process lifetime: written only by ModConfig.sync. */
    public static double shieldCollisionDamagePerEnergy = 0.02D;
    /** Effectively final, process lifetime: written only by ModConfig.sync. */
    public static double shieldTierEfficiencyStep = 0.2D;
    /** Effectively final, process lifetime: written only by ModConfig.sync. */
    public static double contourMaintenanceEnergyPerFieldBlock = 4.0D;

    // Emitter recharge throughput base and the shared tier step. An emitter can only pour energy into
    // its zone of the field at a bounded rate; this is the shield's per-zone regeneration bottleneck
    // (the "interesting" limiter). The tier step scales emitter recharge, shield generator conversion
    // and shield cable transport by one law (base * (1 + step * tier)) so upgrading tiers keeps their
    // relative proportions. The network never routes an emitter more than its own throughput per tick.
    /** Effectively final, process lifetime: written only by ModConfig.sync. */
    public static int emitterRechargeThroughputBase = 4_000;
    /** Effectively final, process lifetime: written only by ModConfig.sync. */
    public static double emitterThroughputTierStep = 0.5D;
    // Passive-maintenance coefficient. Holding a powered field at its current strength costs
    // little (this coefficient x pi x r^2 per tick, spread over a 20-tick cycle) — the SMALL of the two
    // draws. Regeneration (the LARGE draw) is the throughput-capped refill above. Kept small relative to
    // the throughput so maintenance never dominates the regeneration budget.
    /** Effectively final, process lifetime: written only by ModConfig.sync. */
    public static double emitterMaintenanceEnergyPerSurfaceArea = 12.0D;
    // P6 "the interesting limiter binds": a cable's per-tick transport cap. Deliberately several times
    // the emitter base throughput so ordinary builds are constrained by EMITTER PLACEMENT (the fun,
    // construction-derived limiter) and cable throughput (plumbing) only bites at extremes — a big
    // multi-emitter network squeezed through one thin line. Tunable, never balance-pinned.
    /** Effectively final, process lifetime: written only by ModConfig.sync. */
    public static int cableThroughputPerTick = 20_000;

    // A shield node's condition drives what it DELIVERS. Two coefficients because the two consequences
    // are different in kind, not in size: a scalar node (generator / cable / accumulator) simply moves
    // less, while an emitter projects a SMALLER SPHERE — the one consequence a player can see coming,
    // before the shell collapses. Each is the fraction lost at the last stage before destruction; 0
    // disables that consequence entirely. Neither touches what the shield COSTS: a shrunken emitter is
    // still billed for the radius it was told to hold, or being shot would save energy.
    /** Effectively final, process lifetime: written only by ModConfig.sync. */
    public static double shieldNodeDamagePenaltyMax = 0.75D;
    /** Effectively final, process lifetime: written only by ModConfig.sync. */
    public static double emitterRadiusDamagePenaltyMax = 0.5D;

    // Tier-1 cooperative weapon interaction (tunable, never balance-pinned):
    //  - shieldStrikeAbsorptionRate: shield energy spent per unit of a cooperative strike's declared
    //    impact energy. spent = min(stored, impactEnergy x rate x kindMult / tierEff).
    //  - shieldStrikeDamageToEnergyFactor: converts a cooperating source's *damage* value to declared
    //    impact energy when it reports damage rather than energy.
    //  - shieldStrikeReflectionRestitution: how much of a declared travelling body's relative speed
    //    survives the mirror. 1.0 is a perfect mirror — exactly what the per-tick entity scan does — so
    //    at the default the two populations behave identically; the knob exists so they can be split
    //    later without touching the entity compatibility path. It scales SPEED ONLY: the absorption
    //    cost stays impactEnergy x rate x kindMult / tierEff, because one impact must have exactly one
    //    pricing path. Clamped to [0, 1] — above 1 the shell would hand out energy it never absorbed.
    // The tier-2 residual hitscan-ray hook (a blanket World.rayTraceBlocks mixin) is deferred to its own
    // task; its config lands with it, not here.
    /** Effectively final, process lifetime: written only by ModConfig.sync. */
    public static double shieldStrikeAbsorptionRate = 1.0D;
    /** Effectively final, process lifetime: written only by ModConfig.sync. */
    public static double shieldStrikeDamageToEnergyFactor = 500.0D;
    /** Effectively final, process lifetime: written only by ModConfig.sync. */
    public static double shieldStrikeReflectionRestitution = 1.0D;

    // The energy-containment system's own knobs (C32). The unit is a component, not a station: it
    // never joins a shield network, holds a wall-mode wall around a working volume by construction
    // estimate, and its failure ladder is its store's own physics. Every default below is the
    // ratified design's number; the tier ladder (x (1 + 0.5 x tier), the emitter law's own step)
    // scales the capacity and draw knobs but not the per-maintenance coefficient, which is the
    // same law and the same coefficient for every tier.
    /** Effectively final, process lifetime: written only by ModConfig.sync. */
    public static double containmentCoveragePerUnit = 18.0D;
    /** Effectively final, process lifetime: written only by ModConfig.sync. */
    public static double containmentWallCapacityPerSquareMetre = 6_780_000.0D;
    /** Effectively final, process lifetime: written only by ModConfig.sync. */
    public static double containmentMaintenancePerSquareMetre = 3.0D;
    /** Effectively final, process lifetime: written only by ModConfig.sync. */
    public static double containmentRecoveryPerUnit = 24_000.0D;
    /** Effectively final, process lifetime: written only by ModConfig.sync. */
    public static int containmentConversionPerTick = 16_000;
    /** Effectively final, process lifetime: written only by ModConfig.sync. */
    public static int containmentStorePerUnit = 500_000;
    /** Effectively final, process lifetime: written only by ModConfig.sync. */
    public static int containmentFeBuffer = 16_000;
    /** Effectively final, process lifetime: written only by ModConfig.sync. */
    public static double containmentActivationThreshold = 0.5D;
    /** Effectively final, process lifetime: written only by ModConfig.sync. */
    public static double containmentWarningLoadingFraction = 0.9D;
    /** Effectively final, process lifetime: written only by ModConfig.sync. */
    public static double containmentWarningStoreFraction = 0.25D;
    /** Effectively final, process lifetime: written only by ModConfig.sync. */
    public static int containmentWarningIntervalTicks = 200;

    private ModConfig() {
    }

    public static void load(File file) {
        configuration = new Configuration(file);
        sync();
    }

    public static void sync() {
        if (configuration == null) {
            return;
        }

        configuration.load();

        entityImpactEnergyPerVelocitySq = configuration.getFloat(
                "entityImpactEnergyPerVelocitySq",
                CATEGORY_IMPACT,
                160.0F,
                0.0F,
                Float.MAX_VALUE,
                "Energy drained per entity velocity-squared unit when the entity collides with the shield."
        );

        projectileImpactEnergyPerVelocitySq = configuration.getFloat(
                "projectileImpactEnergyPerVelocitySq",
                CATEGORY_IMPACT,
                320.0F,
                0.0F,
                Float.MAX_VALUE,
                "Energy drained per projectile velocity-squared unit when the projectile collides with the shield."
        );

        energyProjectileImpactEnergy = configuration.getFloat(
                "energyProjectileImpactEnergy",
                CATEGORY_IMPACT,
                10_000.0F,
                0.0F,
                Float.MAX_VALUE,
                "Energy drained when an energy projectile is absorbed by the shield."
        );

        explosionImpactEnergyPerResistance = configuration.getFloat(
                "explosionImpactEnergyPerResistance",
                CATEGORY_IMPACT,
                12.0F,
                0.0F,
                Float.MAX_VALUE,
                "Energy drained per explosion resistance point for every block protected by the shield."
        );

        shieldCollisionBaseEnergyCost = configuration.getFloat(
                "shieldCollisionBaseEnergyCost",
                CATEGORY_IMPACT,
                12.0F,
                0.0F,
                Float.MAX_VALUE,
                "Base shield energy cost for any entity collision that the shield actually blocks."
        );

        shieldEnergyResistanceBias = configuration.getFloat(
                "shieldEnergyResistanceBias",
                CATEGORY_SHIELD,
                0.5F,
                0.0F,
                1.0F,
                "Shield resistance balance. 0.0 favors energy resistance, 1.0 favors physical resistance, and 0.5 is the default 1:1 balance."
        );

        shieldActivationThreshold = configuration.getFloat(
                "shieldActivationThreshold",
                CATEGORY_SHIELD,
                0.5F,
                0.0F,
                1.0F,
                "Fraction of shield capacity required before the shield activates. Once active, it stays on until energy reaches 0."
        );

        minimumImpactEnergyCost = configuration.getFloat(
                "minimumImpactEnergyCost",
                CATEGORY_IMPACT,
                1.0F,
                0.0F,
                Float.MAX_VALUE,
                "Minimum shield energy cost for any impact event that the shield actually blocks."
        );

        shieldCollisionMinDamageEnergy = configuration.getFloat(
                "shieldCollisionMinDamageEnergy",
                CATEGORY_IMPACT,
                25.0F,
                0.0F,
                Float.MAX_VALUE,
                "Collision energy below this threshold still blocks the entity, but does not deal damage."
        );

        shieldCollisionDamagePerEnergy = configuration.getFloat(
                "shieldCollisionDamagePerEnergy",
                CATEGORY_IMPACT,
                0.02F,
                0.0F,
                Float.MAX_VALUE,
                "Damage dealt per shield collision energy unit above the minimum damage threshold."
        );

        shieldTierEfficiencyStep = configuration.getFloat(
                "shieldTierEfficiencyStep",
                CATEGORY_SHIELD,
                0.2F,
                0.0F,
                1.0F,
                "Each tier above Tier 0 makes the field 20% more energy efficient by default. Tier 0 uses 1.0x efficiency, Tier 1 uses 1.2x, Tier 2 uses 1.4x, Tier 3 uses 1.6x."
        );

        contourMaintenanceEnergyPerFieldBlock = configuration.getFloat(
                "contourMaintenanceEnergyPerFieldBlock",
                CATEGORY_CONTOUR,
                4.0F,
                0.0F,
                Float.MAX_VALUE,
                "Energy consumed per contour field block per tick while the contour field is active."
        );

        emitterRechargeThroughputBase = configuration.getInt(
                "emitterRechargeThroughputBase",
                CATEGORY_SHIELD,
                4_000,
                1,
                Integer.MAX_VALUE,
                "Base per-tick shield-energy recharge throughput of a single Tier 0 emitter. This is the "
                        + "per-zone regeneration bottleneck: the field regenerates its zone no faster than "
                        + "this, no matter how large the generator or accumulator behind it."
        );

        emitterThroughputTierStep = configuration.getFloat(
                "emitterThroughputTierStep",
                CATEGORY_SHIELD,
                0.5F,
                0.0F,
                Float.MAX_VALUE,
                "Each tier above Tier 0 adds this fraction of the base throughput to emitter recharge, "
                        + "shield generator conversion and shield cable transport (one shared law: base x (1 + step * tier)). "
                        + "Higher-tier emitters regenerate, generators convert and cables transport faster."
        );

        emitterMaintenanceEnergyPerSurfaceArea = configuration.getFloat(
                "emitterMaintenanceEnergyPerSurfaceArea",
                CATEGORY_SHIELD,
                12.0F,
                0.0F,
                Float.MAX_VALUE,
                "Passive-maintenance coefficient. Holding a powered field costs this x pi x radius^2 per "
                        + "tick (the small draw); regeneration after damage is the larger, throughput-capped draw."
        );

        cableThroughputPerTick = configuration.getInt(
                "cableThroughputPerTick",
                CATEGORY_SHIELD,
                20_000,
                1,
                Integer.MAX_VALUE,
                "Tier-0 per-tick shield-energy transport capacity of one cable (scaled up by tier by "
                        + "emitterThroughputTierStep, and by condition). Kept well above a single emitter's "
                        + "recharge throughput on purpose: normal builds should be limited by where you put "
                        + "your emitters, not by pipe-sizing. Lower it to make plumbing a real constraint."
        );

        shieldNodeDamagePenaltyMax = configuration.getFloat(
                "shieldNodeDamagePenaltyMax",
                CATEGORY_SHIELD,
                0.75F,
                0.0F,
                1.0F,
                "How much of a shield generator's conversion, a cable's transport or an accumulator's "
                        + "reserve is lost when the block is one stage from destruction. 0 makes battle "
                        + "damage free for these blocks."
        );

        emitterRadiusDamagePenaltyMax = configuration.getFloat(
                "emitterRadiusDamagePenaltyMax",
                CATEGORY_SHIELD,
                0.5F,
                0.0F,
                1.0F,
                "How much of an emitter's radius is lost when the block is one stage from destruction. "
                        + "The field visibly draws in, uncovering whatever it used to reach; the emitter is "
                        + "still billed for its declared radius, so damage never saves energy."
        );

        generatorShieldBuffer = configuration.getInt(
                "generatorShieldBuffer",
                CATEGORY_BUFFERS,
                DEFAULT_GENERATOR_SHIELD_BUFFER,
                0,
                Integer.MAX_VALUE,
                "Shield-energy buffer inside a shield generator. Small on purpose: it smooths FE->shield "
                        + "conversion over a few ticks, it is not a reserve. Bulk storage is the accumulator's job."
        );

        generatorFeBuffer = configuration.getInt(
                "generatorFeBuffer",
                CATEGORY_BUFFERS,
                DEFAULT_GENERATOR_FE_BUFFER,
                0,
                Integer.MAX_VALUE,
                "Raw-FE intake buffer inside a shield generator. Kept small so a generator cannot hoard FE."
        );

        emitterCoilBuffer = configuration.getInt(
                "emitterCoilBuffer",
                CATEGORY_BUFFERS,
                DEFAULT_EMITTER_COIL_BUFFER,
                1,
                Integer.MAX_VALUE,
                "Field-hold coil buffer inside an emitter (field generator). Small and fast: the field "
                        + "activates once the coil reaches shieldActivationThreshold of this value."
        );

        accumulatorBuffer = configuration.getInt(
                "accumulatorBuffer",
                CATEGORY_BUFFERS,
                DEFAULT_ACCUMULATOR_BUFFER,
                1,
                Integer.MAX_VALUE,
                "Bulk shield-energy reserve held by a shield accumulator block."
        );

        shieldStrikeAbsorptionRate = configuration.getFloat(
                "shieldStrikeAbsorptionRate",
                CATEGORY_WEAPONS,
                1.0F,
                0.0F,
                Float.MAX_VALUE,
                "Shield energy spent per unit of a cooperative strike's declared impact energy (tier-1). "
                        + "The shield spends min(stored, impactEnergy x rate x kindMultiplier / tierEfficiency)."
        );

        shieldStrikeDamageToEnergyFactor = configuration.getFloat(
                "shieldStrikeDamageToEnergyFactor",
                CATEGORY_WEAPONS,
                500.0F,
                0.0F,
                Float.MAX_VALUE,
                "Converts a cooperating weapon's damage value into declared shield impact energy when the "
                        + "source reports damage rather than energy."
        );

        shieldStrikeReflectionRestitution = configuration.getFloat(
                "shieldStrikeReflectionRestitution",
                CATEGORY_WEAPONS,
                1.0F,
                0.0F,
                1.0F,
                "Fraction of a declared travelling body's relative speed that survives reflection off the "
                        + "shell. 1.0 is a perfect mirror (what the per-tick entity scan does). Scales speed "
                        + "only — the absorption cost is unaffected. Applies to declared strikes that carry a "
                        + "body; the entity scan is never affected."
        );

        containmentCoveragePerUnit = configuration.getFloat(
                "containmentCoveragePerUnit",
                CATEGORY_CONTAINMENT,
                18.0F,
                1.0F,
                Float.MAX_VALUE,
                "Square metres of chamber wall one Tier I containment unit coherently supports. The build-"
                        + "granularity knob: higher means fewer units per chamber, lower means finer scaling and "
                        + "more visibly several emitters. An assembly whose units do not sum to its chamber's "
                        + "field surface is refused, naming how many units it is short."
        );

        containmentWallCapacityPerSquareMetre = configuration.getFloat(
                "containmentWallCapacityPerSquareMetre",
                CATEGORY_CONTAINMENT,
                6_780_000.0F,
                0.0F,
                Float.MAX_VALUE,
                "Watts per square metre of absorbed loading a Tier I unit's wall holds (w_cap). Calibrated "
                        + "so a one-core torch's rated absorbed share sits at 60% of it: the headroom is the "
                        + "transient margin. The chamber's own cap is its WEAKEST unit's — one weak section is "
                        + "where a wall yields."
        );

        containmentMaintenancePerSquareMetre = configuration.getFloat(
                "containmentMaintenancePerSquareMetre",
                CATEGORY_CONTAINMENT,
                3.0F,
                0.0F,
                Float.MAX_VALUE,
                "Shield energy per tick one unit pays per square metre of field surface it holds. The sphere "
                        + "law's own per-surface cost at the same coefficient, for a wall instead of a shell; "
                        + "not tier-scaled, because the emitter family's maintenance coefficient never is."
        );

        containmentRecoveryPerUnit = configuration.getFloat(
                "containmentRecoveryPerUnit",
                CATEGORY_CONTAINMENT,
                24_000.0F,
                0.0F,
                Float.MAX_VALUE,
                "Shield energy per tick one Tier I unit pays to re-coherence the wall at FULL loading. The "
                        + "unit's re-coherence budget — four emitter-equivalents' throughput — paid as the "
                        + "fraction of capacity actually in use."
        );

        containmentConversionPerTick = configuration.getInt(
                "containmentConversionPerTick",
                CATEGORY_CONTAINMENT,
                16_000,
                0,
                Integer.MAX_VALUE,
                "Shield energy per tick the unit's own generator converts from FE, 1:1, at Tier I. Sized so "
                        + "the rated point is sustainable with margin while excursions toward full loading "
                        + "draw the internal store down — the burst ceiling."
        );

        containmentStorePerUnit = configuration.getInt(
                "containmentStorePerUnit",
                CATEGORY_CONTAINMENT,
                500_000,
                1,
                Integer.MAX_VALUE,
                "Shield energy the unit's internal store holds at Tier I — one bulk accumulator's worth. The "
                        + "wall raises at containmentActivationThreshold of this and dies at zero."
        );

        containmentFeBuffer = configuration.getInt(
                "containmentFeBuffer",
                CATEGORY_CONTAINMENT,
                16_000,
                1,
                Integer.MAX_VALUE,
                "Raw-FE intake buffer inside a containment unit. One tick of conversion, kept small so the "
                        + "unit hoards nothing."
        );

        containmentActivationThreshold = configuration.getFloat(
                "containmentActivationThreshold",
                CATEGORY_CONTAINMENT,
                0.5F,
                0.0F,
                1.0F,
                "Fraction of the store that must be held before the wall raises. Once up, the wall holds "
                        + "until the store is empty — the same hysteresis the shield family's own activation "
                        + "runs."
        );

        containmentWarningLoadingFraction = configuration.getFloat(
                "containmentWarningLoadingFraction",
                CATEGORY_CONTAINMENT,
                0.9F,
                0.0F,
                Float.MAX_VALUE,
                "Wall loading, as a fraction of the chamber's w_cap, past which the unit argues at the crew "
                        + "(chat and GUI) but never refuses. The pilot can keep pushing; the wall answers."
        );

        containmentWarningStoreFraction = configuration.getFloat(
                "containmentWarningStoreFraction",
                CATEGORY_CONTAINMENT,
                0.25F,
                0.0F,
                1.0F,
                "Store level, as a fraction of capacity, below which — while falling — the unit warns. The "
                        + "second warning cause: the burst the store is buying is nearly spent."
        );

        containmentWarningIntervalTicks = configuration.getInt(
                "containmentWarningIntervalTicks",
                CATEGORY_CONTAINMENT,
                200,
                1,
                Integer.MAX_VALUE,
                "Ticks between repeats of a sustained warning, and the window a condition must hold before "
                        + "it warns at all — the warning rung reads SUSTAINED states, not blips."
        );

        if (configuration.hasChanged()) {
            configuration.save();
        }
    }
}
