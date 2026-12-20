package dev.stannismod.stellurgy.test.trace;

/** Observes the real packet's source object and its independently decoded client object. */
public final class PlanetNbtWireWindow implements TraceWindow {
    private final java.util.Set<Integer> dimensions;
    private int handle;

    private PlanetNbtWireWindow(int first, int second, int third) {
        dimensions = java.util.concurrent.ConcurrentHashMap.newKeySet();
        dimensions.addAll(java.util.Arrays.asList(first, second, third));
        if (dimensions.size() != 3) throw new IllegalArgumentException("Three distinct planet ids are required");
    }

    public static int open(int first, int second, int third) {
        PlanetNbtWireWindow window = new PlanetNbtWireWindow(first, second, third);
        window.handle = SideTrace.here().open(window);
        return window.handle;
    }

    public static int close(int handle) {
        SideTrace.here().close(handle, PlanetNbtWireWindow.class);
        return 1;
    }

    public static int includeDimension(int handle, int dimension) {
        SideTrace.here().window(handle, PlanetNbtWireWindow.class).dimensions.add(dimension);
        return handle;
    }

    public static void writing(dev.stannismod.stellurgy.dimension.DimensionProperties properties) {
        TestTrace.instrumentHere("planet_nbt_packet_write_input");
        record("planet_nbt_packet_write_input", properties);
    }

    public static void read(dev.stannismod.stellurgy.dimension.DimensionProperties properties) {
        TestTrace.instrumentHere("planet_nbt_packet_read_return");
        record("planet_nbt_packet_read_return", properties);
    }

    private static void record(String type, dev.stannismod.stellurgy.dimension.DimensionProperties properties) {
        if (properties == null) return;
        for (PlanetNbtWireWindow window : SideTrace.here().windows(PlanetNbtWireWindow.class)) {
            if (!window.dimensions.contains(properties.getId())) continue;
            com.google.gson.JsonObject record = snapshot(properties);
            record.addProperty("handle", window.handle);
            record.addProperty("dim", properties.getId());
            String body = record.toString();
            TestTrace.recordHere(type, body.substring(1, body.length() - 1));
        }
    }

    private static com.google.gson.JsonObject snapshot(dev.stannismod.stellurgy.dimension.DimensionProperties p) {
        com.google.gson.JsonObject record = new com.google.gson.JsonObject();
        com.google.gson.JsonObject core = new com.google.gson.JsonObject();
        core.addProperty("id", p.getId());
        core.addProperty("name", p.getName());
        core.addProperty("star", p.getStarId());
        core.addProperty("gravity", p.getGravitationalMultiplier());
        core.addProperty("distance", p.getOrbitalDist());
        core.addProperty("period", p.getRotationalPeriod());
        core.addProperty("atmosphere", p.getAtmosphereDensity());
        record.add("core", core);
        com.google.gson.JsonObject weather = new com.google.gson.JsonObject();
        weather.addProperty("rainStart", p.getRainStartLength());
        weather.addProperty("rainDuration", p.getRainProlongationLength());
        weather.addProperty("thunderStart", p.getThunderStartLength());
        weather.addProperty("thunderDuration", p.getThunderProlongationLength());
        weather.addProperty("rainMarker", p.getRainMarker());
        weather.addProperty("thunderMarker", p.getThunderMarker());
        weather.addProperty("acid", p.isAcidicRain());
        record.add("weather", weather);
        com.google.gson.JsonObject generation = new com.google.gson.JsonObject();
        generation.addProperty("craters", p.canGenerateCraters());
        generation.addProperty("geodes", p.canGenerateGeodes());
        generation.addProperty("volcanoes", p.canGenerateVolcanos());
        generation.addProperty("caves", p.canGenerateCaves());
        generation.addProperty("structures", p.canGenerateStructures());
        generation.addProperty("rivers", p.hasRivers);
        generation.addProperty("craterMultiplier", p.getCraterMultiplier());
        generation.addProperty("geodeMultiplier", p.getGeodeMultiplier());
        generation.addProperty("volcanoMultiplier", p.getVolcanoMultiplier());
        record.add("generation", generation);
        com.google.gson.JsonObject palette = new com.google.gson.JsonObject();
        palette.addProperty("rings", p.hasRings);
        palette.addProperty("angle", p.ringAngle);
        palette.add("ring", array(p.ringColor));
        palette.add("sky", array(p.skyColor));
        palette.add("fog", array(p.fogColor));
        palette.add("sunrise", array(p.sunriseSunsetColors));
        record.add("palette", palette);
        return record;
    }

    private static com.google.gson.JsonElement array(float[] values) {
        if (values == null) return com.google.gson.JsonNull.INSTANCE;
        com.google.gson.JsonArray array = new com.google.gson.JsonArray();
        for (float value : values) array.add(value);
        return array;
    }
}
