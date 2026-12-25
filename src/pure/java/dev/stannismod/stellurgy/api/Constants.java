package dev.stannismod.stellurgy.api;

public class Constants {
    public static final String modId = "stellurgy";
    /**
     * Load orderings, plus one client-only hard requirement: {@code client-required-after:gext@[1.5,1.6)}
     * means required (minor line 1.5, range {@code [1.5,1.6)}) and loaded after {@code gext} on the client
     * only. gext is {@code clientSideOnly = true} and not bundled in this jar, while the navigation
     * computer GUI extends its {@code ExtendedGuiContainer}; without it a client must fail with Forge's
     * missing-mod screen at startup rather than with a {@code NoClassDefFoundError} on GUI open. Plain
     * {@code required-after} would instead reject every dedicated server startup, because Forge never
     * loads a client-side-only mod container on a server. Range {@code [1.5,1.6)} accepts {@code 1.5.1.3}
     * and {@code 1.5.1.3-SNAPSHOT} and rejects {@code 1.6.0}. libVulpes ships inside this mod now; the
     * four {@code after:} entries are the orderings libVulpes declared while a mod of its own (it reads
     * IC2's items and Immersive Engineering's coils at init; cofhcore and buildcraft predate this tree).
     */
    public static final String DEPENDENCIES = "after:ic2;after:cofhcore;after:buildcraft|core;after:immersiveengineering;client-required-after:gext@[1.5,1.6)";
    public static final int INVALID_PLANET = Integer.MIN_VALUE + 1; //min value is used for warp
    public static final int GENTYPE_ASTEROID = 2;
    public static final int STAR_ID_OFFSET = 10000;

    /**
     * Config category and key of the per-dimension WorldInfo master switch.
     *
     * <p>Shared because two readers must agree on them and cannot share code:
     * {@code StellurgyConfiguration} reads the flag in mod pre-init, while
     * {@code StellurgyMixinPlugin} must read the same value during the coremod phase,
     * long before that singleton is populated. These are compile-time constants
     * (JLS §13.1), so javac inlines the literal and the coremod never loads this
     * class — but renaming either one now breaks compilation instead of silently
     * leaving the mixin gate stuck open.</p>
     */
    public static final String CONFIG_CATEGORY_PLANET = "Planet";
    public static final String CONFIG_KEY_PER_DIM_WORLD_INFO = "perDimWorldInfo";
}
