package dev.stannismod.stellurgy.client.render.socket;

import dev.stannismod.stellurgy.client.render.socket.variable.VariableDetailCatalogue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Immutable, pure-Java load and validation result for socket JSON fragments. One parser
 * (`VisualSpecCodec`) parses fragment JSON; model/MTL/palette/budget audit reuses
 * `VariableDetailCatalogue.auditModel` so there is one audit law, never a second one.
 *
 * <p>Per-fragment load never throws on bad fragment content: a refused fragment is absent from
 * `getFragment`/`fragmentForRoles` and present in `getRefusals()` with a reason code and summary
 * naming its fragment id and cause. Accepted fragments' `parts` are concatenated in index order
 * and never share resolution keys or model locations with another accepted fragment.
 */
public final class SocketFragmentLibrary {

    /** Canonical repository asset path of the socket fragment index. */
    public static final String INDEX_ASSET =
            "assets/stellurgy/machine_visuals/socket_fragments.json";
    /** Canonical repository asset directory of individual socket fragment files. */
    public static final String FRAGMENT_ASSET_DIR =
            "assets/stellurgy/machine_visuals/fragments/";

    private static final double ENVELOPE_EPSILON = 1.0e-6D;

    /** Immutable refusal record for one fragment that failed loading or validation. */
    public static final class Refusal {
        private final String fragmentId;
        private final String reasonCode;
        private final String summary;

        private Refusal(String fragmentId, String reasonCode, String summary) {
            this.fragmentId = fragmentId;
            this.reasonCode = reasonCode;
            this.summary = summary;
        }

        public String getFragmentId() {
            return fragmentId;
        }

        public String getReasonCode() {
            return reasonCode;
        }

        public String getSummary() {
            return summary;
        }
    }

    private final Map<String, SocketFragment> byName;
    private final List<PartDescriptor> parts;
    private final List<Refusal> refusals;

    private SocketFragmentLibrary(Map<String, SocketFragment> byName, List<PartDescriptor> parts,
                                  List<Refusal> refusals) {
        this.byName = Collections.unmodifiableMap(new LinkedHashMap<String, SocketFragment>(byName));
        this.parts = Collections.unmodifiableList(new ArrayList<PartDescriptor>(parts));
        this.refusals = Collections.unmodifiableList(new ArrayList<Refusal>(refusals));
    }

    /**
     * Loads and validates every fragment id in `fragmentIds` through `lookup` (repository-style
     * asset paths `assets/<domain>/<path>`). Deterministic first-accepts-wins order for
     * cross-fragment duplicate descriptors and duplicate model locations.
     */
    public static SocketFragmentLibrary load(List<String> fragmentIds,
                                             VariableDetailCatalogue.AssetTextLookup lookup) {
        if (fragmentIds == null || lookup == null) {
            throw new IllegalArgumentException("fragmentIds and lookup must be non-null");
        }
        VariableDetailCatalogue auditCatalogue =
                new VariableDetailCatalogue(Collections.<PartDescriptor>emptyList());
        Map<String, SocketFragment> accepted = new LinkedHashMap<String, SocketFragment>();
        List<Refusal> refusals = new ArrayList<Refusal>();

        for (String fid : fragmentIds) {
            if (fid == null || fid.trim().isEmpty()) {
                throw new IllegalArgumentException("fragmentIds: entries must be non-blank");
            }
            if (accepted.containsKey(fid)) {
                refusals.add(new Refusal(fid, "DUPLICATE_FRAGMENT_ID",
                        fid + ": duplicate fragment id in requested fragment list"));
                continue;
            }
            String jsonPath = FRAGMENT_ASSET_DIR + fid + ".json";
            String json = readQuietly(lookup, jsonPath);
            if (json == null || json.trim().isEmpty()) {
                refusals.add(new Refusal(fid, "FRAGMENT_MISSING",
                        fid + ": fragment JSON asset missing or empty at " + jsonPath));
                continue;
            }
            SocketFragment fragment;
            try {
                fragment = VisualSpecCodec.parseSocketFragment(json);
            } catch (RuntimeException e) {
                refusals.add(new Refusal(fid, "FRAGMENT_SCHEMA_INVALID",
                        fid + ": fragment schema/constructor refusal: " + String.valueOf(e.getMessage())));
                continue;
            }
            String[] refusal = validateFragment(fid, fragment, auditCatalogue, lookup, accepted);
            if (refusal != null) {
                refusals.add(new Refusal(fid, refusal[0], refusal[1]));
            } else {
                accepted.put(fid, fragment);
            }
        }

        List<PartDescriptor> allParts = new ArrayList<PartDescriptor>();
        for (SocketFragment f : accepted.values()) {
            allParts.addAll(f.getParts());
        }
        return new SocketFragmentLibrary(accepted, allParts, refusals);
    }

    /** Empty library (no accepted fragments, no refusals) used when an index itself is unavailable. */
    public static SocketFragmentLibrary empty() {
        return new SocketFragmentLibrary(Collections.<String, SocketFragment>emptyMap(),
                Collections.<PartDescriptor>emptyList(), Collections.<Refusal>emptyList());
    }

    public SocketFragment getFragment(String name) {
        return name == null ? null : byName.get(name);
    }

    /**
     * Returns the unique loaded fragment whose slot `acceptsVisualRoles` contains every role in
     * `roles`; returns null when `roles` is null/empty or zero or several loaded fragments match.
     */
    public SocketFragment fragmentForRoles(List<String> roles) {
        if (roles == null || roles.isEmpty()) {
            return null;
        }
        SocketFragment found = null;
        for (SocketFragment f : byName.values()) {
            if (f.getSocket().getAcceptsVisualRoles().containsAll(roles)) {
                if (found != null) {
                    return null;
                }
                found = f;
            }
        }
        return found;
    }

    /** Concatenated unmodifiable `parts` of all accepted fragments in requested order. */
    public List<PartDescriptor> getParts() {
        return parts;
    }

    /** Unmodifiable refusal list in deterministic load order. */
    public List<Refusal> getRefusals() {
        return refusals;
    }

    private static String[] validateFragment(String fid, SocketFragment f,
                                             VariableDetailCatalogue auditCatalogue,
                                             VariableDetailCatalogue.AssetTextLookup lookup,
                                             Map<String, SocketFragment> accepted) {
        if (!fid.equals(f.getName())) {
            return refusal("FRAGMENT_NAME_MISMATCH",
                    fid + ": fragment field '" + f.getName() + "' differs from file-stem id " + fid);
        }
        int[] cell = f.getSocket().getCell();
        if (cell[0] != 0 || cell[1] != 0 || cell[2] != 0) {
            return refusal("FRAGMENT_CELL_NOT_ORIGIN",
                    fid + ": fragment socket cell must be [0,0,0], got "
                            + cell[0] + "," + cell[1] + "," + cell[2]);
        }
        if (f.getParts().isEmpty()) {
            return refusal("FRAGMENT_PARTS_EMPTY", fid + ": parts must be non-empty");
        }
        for (String role : f.getSocket().getAcceptsVisualRoles()) {
            if (!isKnownVisualRole(role)) {
                return refusal("UNKNOWN_VISUAL_ROLE",
                        fid + ": unknown socket visual role '" + role + "'");
            }
        }

        Set<String> usedModels = new HashSet<String>();
        for (SocketFragment existing : accepted.values()) {
            for (PartDescriptor d : existing.getParts()) {
                usedModels.add(d.getModel());
            }
        }
        Set<String> currentModels = new HashSet<String>();
        for (PartDescriptor d : f.getParts()) {
            if (!usedModels.add(d.getModel())) {
                return refusal("DUPLICATE_FRAGMENT_MODEL",
                        fid + ": model location " + d.getModel()
                                + " is already supplied by an accepted fragment");
            }
            if (!currentModels.add(d.getModel())) {
                return refusal("DUPLICATE_FRAGMENT_MODEL",
                        fid + ": model location " + d.getModel() + " repeats inside fragment");
            }
        }

        PartVisualResolver selfResolver = new PartVisualResolver(f.getParts());
        for (PartDescriptor part : f.getParts()) {
            if (!isKnownVisualRole(part.getRole())) {
                return refusal("UNKNOWN_VISUAL_ROLE",
                        fid + ": unknown part visual role '" + part.getRole() + "'");
            }
            if (!f.getSocket().getAcceptsVisualRoles().contains(part.getRole())) {
                return refusal("ROLE_MISMATCH", fid + ": part role '" + part.getRole()
                        + "' is not in socket acceptsVisualRoles " + f.getSocket().getAcceptsVisualRoles());
            }
            if (part.getSizeClass() != f.getSocket().getSizeClass()) {
                return refusal("SIZE_CLASS_MISMATCH", fid + ": part sizeClass " + part.getSizeClass()
                        + " differs from socket sizeClass " + f.getSocket().getSizeClass());
            }
            String pid = part.getId();
            int colon = pid.indexOf(':');
            if (colon <= 0 || colon == pid.length() - 1) {
                return refusal("INVALID_PART_ID",
                        fid + ": part id must be domain:path, got '" + pid + "'");
            }
            if (part.getVariants().isEmpty()) {
                return refusal("EMPTY_VARIANTS", fid + ": part " + pid + " variants must be non-empty");
            }
            for (String variant : part.getVariants()) {
                if (variant == null || variant.trim().isEmpty()) {
                    return refusal("EMPTY_VARIANTS",
                            fid + ": part " + pid + " variant entries must be non-blank");
                }
            }
            String model = part.getModel();
            int mcolon = model.indexOf(':');
            if (mcolon <= 0 || mcolon == model.length() - 1 || !model.endsWith(".obj")
                    || !model.equals(model.toLowerCase(Locale.ROOT))) {
                return refusal("MODEL_LOCATION_INVALID",
                        fid + ": model must be lowercase domain:path.obj, got '" + model + "'");
            }

            VariableDetailCatalogue.Audit audit;
            try {
                audit = auditCatalogue.auditModel(part, lookup);
            } catch (RuntimeException e) {
                return refusal("MODEL_AUDIT_READ_FAILED",
                        fid + ": model audit asset read failed for " + model + ": " + e.getMessage());
            }
            if (!audit.isOk()) {
                return refusal(audit.getReasonCode(), fid + ": " + audit.getSummary());
            }

            String objAsset = VariableDetailCatalogue.assetPathForModel(model);
            String objText = readQuietly(lookup, objAsset);
            if (objText == null) {
                return refusal("MISSING_OBJ", fid + ": OBJ unreadable at " + objAsset);
            }
            String[] geomProblem = checkEnvelopeAndGroups(fid, model, objText,
                    f.getSocket().getEnvelopeMin(), f.getSocket().getEnvelopeMax());
            if (geomProblem != null) {
                return geomProblem;
            }

            for (String variant : part.getVariants()) {
                SocketPartOutcome self = selfResolver.resolve(fid, f.getSocket(),
                        new PartVisualKey(part.getId(), variant));
                if (!self.isSuccess()) {
                    return refusal(self.getReasonCode(), fid + ": self-resolution failed for "
                            + part.getId() + "|" + variant + ": " + self.getReasonCode());
                }
            }
        }

        List<PartDescriptor> union = new ArrayList<PartDescriptor>();
        for (SocketFragment existing : accepted.values()) {
            union.addAll(existing.getParts());
        }
        union.addAll(f.getParts());
        PartVisualResolver unionResolver = new PartVisualResolver(union);
        for (PartDescriptor part : f.getParts()) {
            for (String variant : part.getVariants()) {
                SocketPartOutcome resolved = unionResolver.resolve(fid, f.getSocket(),
                        new PartVisualKey(part.getId(), variant));
                if (!resolved.isSuccess()) {
                    return refusal(resolved.getReasonCode(), fid + ": cross-fragment resolution failed for "
                            + part.getId() + "|" + variant + ": " + resolved.getReasonCode());
                }
            }
        }
        return null;
    }

    private static String[] checkEnvelopeAndGroups(String fid, String model, String objText,
                                                   double[] envMin, double[] envMax) {
        boolean namedGroupSeen = false;
        int namedGroups = 0;
        String[] lines = objText.split("\\r?\\n");
        for (String raw : lines) {
            String line = raw.trim().replaceAll("\\s+", " ");
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            if (line.startsWith("o ") || line.startsWith("g ")) {
                String gname = line.substring(2).trim();
                if (gname.isEmpty()) {
                    return refusal("OBJ_GROUP_MISSING",
                            fid + ": blank group header in OBJ for " + model);
                }
                namedGroupSeen = true;
                namedGroups++;
            } else if (line.startsWith("v ")) {
                String[] coords = line.substring(2).split(" ");
                if (coords.length < 3) {
                    return refusal("ENVELOPE_VIOLATION",
                            fid + ": malformed vertex line in " + model + ": " + line);
                }
                for (int axis = 0; axis < 3; axis++) {
                    final double value;
                    try {
                        value = Double.parseDouble(coords[axis]);
                    } catch (NumberFormatException e) {
                        return refusal("ENVELOPE_VIOLATION",
                                fid + ": non-numeric vertex coordinate in " + model + ": " + line);
                    }
                    if (Double.isNaN(value) || Double.isInfinite(value)
                            || value < envMin[axis] - ENVELOPE_EPSILON
                            || value > envMax[axis] + ENVELOPE_EPSILON) {
                        return refusal("ENVELOPE_VIOLATION", fid + ": vertex coordinate axis " + axis
                                + " value " + value + " outside envelope [" + envMin[axis] + ", "
                                + envMax[axis] + "] on " + model);
                    }
                }
            } else if (line.startsWith("f ") && !namedGroupSeen) {
                return refusal("OBJ_GROUP_MISSING",
                        fid + ": OBJ face before any named group header in " + model);
            }
        }
        if (namedGroups == 0) {
            return refusal("OBJ_GROUP_MISSING",
                    fid + ": OBJ declares no named groups for " + model);
        }
        return null;
    }

    private static boolean isKnownVisualRole(String role) {
        if (role == null) {
            return false;
        }
        switch (role) {
            case "motor":
            case "barrel":
            case "muzzle":
            case "feed":
            case "cooling":
            case "emitter":
            case "hatch":
            case "coil":
            case "cell":
            case "sink":
                return true;
            default:
                return false;
        }
    }

    private static String readQuietly(VariableDetailCatalogue.AssetTextLookup lookup, String path) {
        try {
            return lookup.readAsset(path);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String[] refusal(String code, String summary) {
        return new String[]{code, summary};
    }
}
