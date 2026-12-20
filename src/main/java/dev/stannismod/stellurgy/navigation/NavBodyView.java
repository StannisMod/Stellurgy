package dev.stannismod.stellurgy.navigation;

import dev.stannismod.stellurgy.dimension.BodyPassport;
import dev.stannismod.stellurgy.dimension.DimensionManager;
import dev.stannismod.stellurgy.dimension.DimensionProperties;
import dev.stannismod.stellurgy.space.GalacticCoord;
import dev.stannismod.stellurgy.universe.PlanetInfoField;
import dev.stannismod.stellurgy.universe.SystemBody;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Everything the server knows about a body, as the nav computer would phrase it — before
 * {@link NavInfoRedaction} decides how much of it the pilot has earned.
 *
 * <p>Only fields the universe layer can actually answer are filled. A field nobody can supply yet is
 * simply absent: an empty line in a navigation readout is worse than no line, and inventing one would
 * make the redaction look like it revealed something it did not.</p>
 */
public final class NavBodyView {

    private NavBodyView() {
    }

    /** The unredacted view of {@code body}, keyed by field in reading order. */
    public static Map<PlanetInfoField, String> of(SystemBody body, CrystalEntry recorded) {
        Map<PlanetInfoField, String> view = new LinkedHashMap<>();
        if (body == null) {
            return view;
        }
        // The coordinate a player reads off this panel and writes down. It is the body's durable
        // NAME and nothing else: a name is fixed for the life of the save, so it still denotes the
        // same body at every later tick, whereas an in-cell offset would be a number that means
        // something different an hour later — exactly what a written-down coordinate must not be.
        GalacticCoord name = body.name();
        view.put(PlanetInfoField.COORDINATE, name == null ? "?" : name.cellKey());
        view.put(PlanetInfoField.NAME, nameOf(body, recorded));
        view.put(PlanetInfoField.TOPOLOGY, body.kind().name());

        DimensionProperties props = propsOf(body);
        if (props != null) {
            view.put(PlanetInfoField.ATMOSPHERE_DENSITY, Integer.toString(props.getAtmosphereDensity()));
            view.put(PlanetInfoField.ATMOSPHERE_PRESENCE,
                    Boolean.toString(props.getAtmosphereDensity() > 0));
            view.put(PlanetInfoField.TEMPERATURE, Integer.toString(props.getAverageTemp()));
            // MASS is the body's mass in Earth masses. A body nobody stated one for has no MASS line:
            // its surface gravity is a different quantity, and printing it here would label one as
            // the other.
            if (props.getMass() > BodyPassport.BULK_UNSET) {
                view.put(PlanetInfoField.MASS, Double.toString(props.getMass()));
            }
            view.put(PlanetInfoField.BIOMES, Integer.toString(props.getBiomes().size()));
        }
        return view;
    }

    private static String nameOf(SystemBody body, CrystalEntry recorded) {
        if (recorded != null && !recorded.name().isEmpty()) {
            return recorded.name();
        }
        DimensionProperties props = propsOf(body);
        if (props != null && props.getName() != null && !props.getName().isEmpty()) {
            return props.getName();
        }
        return body.kind().name();
    }

    private static DimensionProperties propsOf(SystemBody body) {
        if (body.dimId() == dev.stannismod.stellurgy.api.Constants.INVALID_PLANET) {
            return null; // a star, a belt or a station slot has no dimension to read
        }
        // Having a dimension is the question, NOT being landable: a gas giant is a body a survey can
        // report an atmosphere and a temperature for, and is exactly the kind of thing a pilot wants
        // the numbers on before he decides he cannot put down there.
        return DimensionManager.getInstance().getDimensionPropertiesOrNull(body.dimId());
    }
}
