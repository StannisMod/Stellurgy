package dev.stannismod.stellurgy.test;

import java.util.ArrayList;
import java.util.List;

/**
 * A pack's planet catalogue ({@code planetDefs.xml}) stated as VALUES and rendered to the XML the mod
 * reads -- so an own-boot test that needs a universe other than the shipped one names its stars and bodies
 * instead of writing a document by hand. The rendering is handed to {@code GameDirSeed#planetDefs}, which
 * the harness writes before the first boot ({@code ServerRoot#seed}); this type writes no file.
 *
 * <p><b>What the reader requires</b>, from {@code XMLPlanetLoader} (the element and attribute names are
 * its constants): a {@code <galaxy>} root; each {@code <star>} with a {@code name}, a {@code temp}, its map
 * position {@code x}/{@code y} and optionally a {@code galacticCoord} ({@code "sx,sy,sz"}, sectors from the
 * home galaxy's centre); each {@code <planet>} with a {@code name}, its {@code DIMID}, {@code dimMapping}
 * when the dimension is a vanilla one the mod does not create (the overworld), and BOTH {@code <mass>} and
 * {@code <radius>} in Earth units -- a body without them is refused at load. A moon is a {@code <planet>}
 * inside its planet. A pack file REPLACES the shipped universe: Sol and the overworld exist only if the
 * catalogue states them, so every catalogue here states its home system.</p>
 *
 * <p>{@code <galaxyGen procedural="false"/>} is always written: the universe then holds exactly the stars
 * stated, so "another system" in a test is the one it named and never a procedural neighbour.</p>
 *
 * <p><b>Measured on a boot of {@link #twoSystems}{@code (2, 3, 4)}</b> (2026-10-26): {@code planet info}
 * answered Earth and Luna under star 0 (Luna's {@code parent} 0) and Barnard b under star 1, and
 * {@code space gen-config} answered {@code EmptyGalaxyGenerator}. Two things a test must not assume: a body
 * that states no air is a sea-level OXYGEN world (the reader's default), so a vacuum is stated by the test
 * that needs one; and a pack's moon is not "the Moon" ({@code isMoon} false) -- that name belongs to the
 * shipped universe's Luna.</p>
 */
public final class PlanetCatalogue {

    private final List<Star> stars = new ArrayList<>();

    private PlanetCatalogue() {
    }

    /** An empty catalogue; add the home system first. */
    public static PlanetCatalogue galaxy() {
        return new PlanetCatalogue();
    }

    /**
     * Two planetary systems: Sol with the overworld (dim 0) and its moon {@code homeMoonDim}, and a second
     * star {@code Barnard} {@code farSectors} sectors along X from Sol's, with one planet
     * {@code farPlanetDim}. The bodies' sizes are Earth's and the Moon's, so nothing about them is the
     * subject of a test that only needs them to be in different systems.
     */
    public static PlanetCatalogue twoSystems(int homeMoonDim, int farPlanetDim, int farSectors) {
        return galaxy()
                .star(new Star("Sol", 100, 0, 0).at("0,0,0")
                        .planet(Body.vanillaDimension("Earth", 0).bulk(1.0, 1.0).orbit(100)
                                .moon(Body.of("Luna", homeMoonDim).bulk(0.0123, 0.273).orbit(100))))
                .star(new Star("Barnard", 100, farSectors, 0).at(farSectors + ",0,0")
                        .planet(Body.of("Barnard b", farPlanetDim).bulk(1.0, 1.0).orbit(100)));
    }

    public PlanetCatalogue star(Star star) {
        stars.add(star);
        return this;
    }

    /** The {@code planetDefs.xml} the mod reads. */
    public String render() {
        StringBuilder xml = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<galaxy>\n");
        for (Star s : stars) {
            s.render(xml);
        }
        xml.append("    <galaxyGen procedural=\"false\"/>\n</galaxy>\n");
        return xml.toString();
    }

    @Override
    public String toString() {
        return render();
    }

    /** A star: its name, temperature (Sol = 100), map position and, when stated, its galactic sector. */
    public static final class Star {
        private final String name;
        private final int temp;
        private final int x;
        private final int y;
        private String galacticCoord;
        private final List<Body> planets = new ArrayList<>();

        public Star(String name, int temp, int x, int y) {
            this.name = name;
            this.temp = temp;
            this.x = x;
            this.y = y;
        }

        /** The star's sector offset from the home galaxy's centre, {@code "sx,sy,sz"}. */
        public Star at(String sectors) {
            this.galacticCoord = sectors;
            return this;
        }

        public Star planet(Body body) {
            planets.add(body);
            return this;
        }

        private void render(StringBuilder xml) {
            xml.append("    <star name=\"").append(escape(name)).append("\" temp=\"").append(temp)
                    .append("\" x=\"").append(x).append("\" y=\"").append(y).append('"');
            if (galacticCoord != null) {
                xml.append(" galacticCoord=\"").append(galacticCoord).append('"');
            }
            xml.append(" numPlanets=\"0\" numGasGiants=\"0\">\n");
            for (Body b : planets) {
                b.render(xml, "        ");
            }
            xml.append("    </star>\n");
        }
    }

    /** A planet or a moon: its name, dimension, bulk in Earth units, orbital distance, and its moons. */
    public static final class Body {
        private final String name;
        private final int dim;
        private final boolean vanilla;
        private double mass = Double.NaN;
        private double radius = Double.NaN;
        private Integer orbit;
        private final List<Body> moons = new ArrayList<>();

        private Body(String name, int dim, boolean vanilla) {
            this.name = name;
            this.dim = dim;
            this.vanilla = vanilla;
        }

        /** A body whose dimension the mod creates. */
        public static Body of(String name, int dim) {
            return new Body(name, dim, false);
        }

        /** A body whose dimension is vanilla's own (the overworld): it carries {@code dimMapping}. */
        public static Body vanillaDimension(String name, int dim) {
            return new Body(name, dim, true);
        }

        /** Mass and radius in Earth units -- both required by the reader. */
        public Body bulk(double earthMasses, double earthRadii) {
            this.mass = earthMasses;
            this.radius = earthRadii;
            return this;
        }

        /** {@code <orbitalDistance>}, in the reader's units (Earth's is 100). */
        public Body orbit(int distance) {
            this.orbit = distance;
            return this;
        }

        public Body moon(Body moon) {
            moons.add(moon);
            return this;
        }

        private void render(StringBuilder xml, String indent) {
            if (Double.isNaN(mass) || Double.isNaN(radius)) {
                throw new IllegalStateException("the body '" + name + "' states no bulk: the reader refuses a"
                        + " body without <mass> and <radius>, so a catalogue holding it is not the one meant");
            }
            xml.append(indent).append("<planet name=\"").append(escape(name)).append("\" DIMID=\"").append(dim)
                    .append('"').append(vanilla ? " dimMapping=\"\"" : "").append(">\n");
            xml.append(indent).append("    <mass>").append(mass).append("</mass>\n");
            xml.append(indent).append("    <radius>").append(radius).append("</radius>\n");
            if (orbit != null) {
                xml.append(indent).append("    <orbitalDistance>").append(orbit).append("</orbitalDistance>\n");
            }
            for (Body m : moons) {
                m.render(xml, indent + "    ");
            }
            xml.append(indent).append("</planet>\n");
        }
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;");
    }
}
