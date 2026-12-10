package dev.stannismod.stellurgy.test.server;

import com.github.stannismod.forge.testing.server.BetweenBootsEdit;
import com.github.stannismod.forge.testing.server.ServerRoot;
import dev.stannismod.stellurgy.dimension.DimensionManager;

import java.util.function.UnaryOperator;

/**
 * A change to a file a Stellurgy world SAVED, made between two boots of one game directory — the typed
 * arrangement of a test whose subject is what the next boot makes of a save it did not write itself (a
 * hand-edited catalogue, a restored backup).
 *
 * <p>The harness applies it while no server runs ({@code ServerRoot#editWhileDown}); this type only names
 * the file and carries the edit. Nothing else writes into a game directory between boots.</p>
 */
public final class SavedWorldEdit implements BetweenBootsEdit {

    /**
     * The world's own planet catalogue, relative to the game directory — the file
     * {@code DimensionManager#saveDimensions} writes, and which the next boot reads in preference to the
     * config folder's ({@code DimensionManager#createAndLoadDimensions}, "Check advRocketry folder first").
     */
    public static final String PLANET_DEFS =
            ServerRoot.LEVEL_NAME + "/" + DimensionManager.workingPath + DimensionManager.worldXML;

    private final String file;
    private final UnaryOperator<String> edit;

    private SavedWorldEdit(String file, UnaryOperator<String> edit) {
        this.file = file;
        this.edit = edit;
    }

    /**
     * The thermal materials table, relative to the game directory — the file {@code ThermalMaterials}
     * reads at start and writes back with the shipped rows it lacked.
     */
    public static final String THERMAL_TABLE =
            "config/" + dev.stannismod.stellurgy.api.StellurgyConfiguration.configFolder + "/thermalMaterials.json";

    /** {@code edit} applied to the world's own planet catalogue ({@link #PLANET_DEFS}), as the last boot saved it. */
    public static SavedWorldEdit planetDefs(UnaryOperator<String> edit) {
        return new SavedWorldEdit(PLANET_DEFS, edit);
    }

    /** A partial catalogue restored from backup, with the body's binary state deliberately untouched. */
    public static SavedWorldEdit withoutBody(String name) {
        return planetDefs(saved -> {
            try {
                org.w3c.dom.Document document = javax.xml.parsers.DocumentBuilderFactory.newInstance()
                        .newDocumentBuilder().parse(new org.xml.sax.InputSource(new java.io.StringReader(saved)));
                org.w3c.dom.NodeList planets = document.getElementsByTagName("planet");
                org.w3c.dom.Node target = null;
                for (int i = 0; i < planets.getLength(); i++) {
                    org.w3c.dom.Element planet = (org.w3c.dom.Element) planets.item(i);
                    if (name.equals(planet.getAttribute("name"))) {
                        if (target != null) throw new IllegalArgumentException("Ambiguous saved body " + name);
                        target = planet;
                    }
                }
                if (target == null) throw new IllegalArgumentException("No saved body " + name);
                target.getParentNode().removeChild(target);
                java.io.StringWriter rendered = new java.io.StringWriter();
                javax.xml.transform.TransformerFactory.newInstance().newTransformer().transform(
                        new javax.xml.transform.dom.DOMSource(document), new javax.xml.transform.stream.StreamResult(rendered));
                return rendered.toString();
            } catch (Exception failure) {
                throw new IllegalArgumentException("Cannot remove saved body " + name, failure);
            }
        });
    }

    /** {@code edit} applied to the thermal table ({@link #THERMAL_TABLE}), as the last boot wrote it back. */
    public static SavedWorldEdit thermalTable(UnaryOperator<String> edit) {
        return new SavedWorldEdit(THERMAL_TABLE, edit);
    }

    @Override
    public String file() {
        return file;
    }

    @Override
    public String edit(String saved) {
        return edit.apply(saved);
    }
}
