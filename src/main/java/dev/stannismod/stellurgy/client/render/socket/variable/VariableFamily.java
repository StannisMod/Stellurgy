package dev.stannismod.stellurgy.client.render.socket.variable;

import dev.stannismod.stellurgy.client.render.socket.PartBand;

/**
 * The variable composition families supported in this pass, keyed by real registry ids (all lowercase
 * paths, as ResourceLocation stores them). A family fixes its band, detail variant and the role of every
 * real member block id; unknown block ids have no role and never get a stand-in one.
 */
public enum VariableFamily {

    TURRET(PartBand.V1, "stellurgy:turret") {
        @Override
        public String roleForRegistryId(String registryId) {
            if ("stellurgy:gunbarrel".equals(registryId)) {
                return "barrel";
            }
            if ("stellurgy:gunammofeed".equals(registryId)) {
                return "feed";
            }
            if ("stellurgy:guncooling".equals(registryId)) {
                return "cooling";
            }
            if ("stellurgy:gunbeamemitter".equals(registryId)) {
                return "emitter";
            }
            return null;
        }
    },

    HYPERDRIVE(PartBand.V3, "stellurgy:hyperdrivegenerator") {
        @Override
        public String roleForRegistryId(String registryId) {
            return "stellurgy:hyperdrivecoil".equals(registryId) ? "coil" : null;
        }
    },

    JUMP_CAPACITOR(PartBand.V3, "stellurgy:jumpcapacitor") {
        @Override
        public String roleForRegistryId(String registryId) {
            if ("stellurgy:jumpcapacitorcell".equals(registryId)) {
                return "cell";
            }
            if ("stellurgy:jumpheatsink".equals(registryId)) {
                return "sink";
            }
            return null;
        }
    };

    /** Effectively final: written once by the enum constant constructor at class initialisation; lifetime is the class lifetime. */
    private final PartBand band;
    /** Effectively final: written once by the enum constant constructor at class initialisation; lifetime is the class lifetime. */
    private final String controllerId;

    VariableFamily(PartBand band, String controllerId) {
        this.band = band;
        this.controllerId = controllerId;
    }

    public PartBand getBand() {
        return band;
    }

    /** Real controller registry id, lowercase path included. */
    public String getControllerId() {
        return controllerId;
    }

    /** Explicit blockstate variant of the member blocks (none declares an orientation property). */
    public String getDetailVariant() {
        return "normal";
    }

    /** Semantic role of a real member block id, or null when this family does not know the block. */
    public abstract String roleForRegistryId(String registryId);
}
