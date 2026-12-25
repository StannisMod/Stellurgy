package dev.stannismod.stellurgy.client.render.socket;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Immutable authored part visual descriptor loaded from the part catalogue JSON. */
public final class PartDescriptor {

    private final String id;
    private final List<String> variants;
    private final String role;
    private final PartBand band;
    private final SizeClass sizeClass;
    private final String model;
    private final int expectedTriangles;

    public PartDescriptor(String id, List<String> variants, String role, String band, String sizeClass,
                          String model, int expectedTriangles) {
        if (id == null || id.trim().isEmpty()) {
            throw new IllegalArgumentException("id: part descriptor id must be non-blank");
        }
        if (variants == null) {
            throw new IllegalArgumentException("variants: must be non-null");
        }
        for (String v : variants) {
            if (v == null) {
                throw new IllegalArgumentException("variants: elements must be non-null");
            }
        }
        if (role == null || role.trim().isEmpty()) {
            throw new IllegalArgumentException("role: must be non-blank");
        }
        PartBand parsedBand = parseBand(band);
        SizeClass parsedSize = parseSizeClass(sizeClass);
        if (model == null || model.trim().isEmpty()) {
            throw new IllegalArgumentException("model: must be a non-blank asset location");
        }
        if (expectedTriangles <= 0) {
            throw new IllegalArgumentException("expectedTriangles: must be positive");
        }
        this.id = id;
        this.variants = Collections.unmodifiableList(new ArrayList<String>(variants));
        this.role = role;
        this.band = parsedBand;
        this.sizeClass = parsedSize;
        this.model = model;
        this.expectedTriangles = expectedTriangles;
    }

    public String getId() {
        return id;
    }

    public List<String> getVariants() {
        return variants;
    }

    public String getRole() {
        return role;
    }

    public PartBand getBand() {
        return band;
    }

    public SizeClass getSizeClass() {
        return sizeClass;
    }

    public String getModel() {
        return model;
    }

    public int getExpectedTriangles() {
        return expectedTriangles;
    }

    private static PartBand parseBand(String band) {
        for (PartBand b : PartBand.values()) {
            if (b.name().equals(band)) {
                return b;
            }
        }
        throw new IllegalArgumentException("band: must be V0, V1, V2 or V3");
    }

    private static SizeClass parseSizeClass(String sizeClass) {
        for (SizeClass s : SizeClass.values()) {
            if (s.name().equals(sizeClass)) {
                return s;
            }
        }
        throw new IllegalArgumentException("sizeClass: must be CELL, RUN or ASSEMBLY");
    }
}
