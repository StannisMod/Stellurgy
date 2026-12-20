package dev.stannismod.stellurgy.test.client;

/**
 * The populated NBT format through its real server writer and independent client reader.
 * These are serialization laws requiring the live galaxy that readFromNBT consults, not a test
 * of filesystem saves, terrain generation, rendering, or the path through the configuration UI.
 */
@org.junit.FixMethodOrder(org.junit.runners.MethodSorters.NAME_ASCENDING)
public class PlanetPropertiesClientGroupTest extends AbstractSharedClientTest {
    private static final int FIRST = 9921;
    private static final int SECOND = 9922;
    private static final int THIRD = 9923;
    private static final int FOURTH = 9924;

    @Override protected String subsystem() { return "planet-properties"; }

    @Override protected void seedGameDirectory(GameDirSeed seed) {
        seed.planetDefs("<?xml version=\"1.0\" encoding=\"UTF-8\"?><galaxy>"
                + "<star name=\"Sol\" temp=\"100\" x=\"0\" y=\"0\" size=\"1.0\" numPlanets=\"0\" numGasGiants=\"0\">"
                + planet(0) + planet(1) + "</star>"
                + "<star name=\"Ember\" temp=\"80\" x=\"40\" y=\"70\" size=\"0.75\" numPlanets=\"0\" numGasGiants=\"0\">"
                + planet(2) + planet(3) + "</star></galaxy>", PlanetPropertiesClientGroupTest.class);
    }

    @dev.stannismod.stellurgy.test.contract.Pins("INV-DIM-02")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "DimensionProperties#writeToNBT",
            at = "nbt.setString(\"name\", name);", replacedBy = "nbt.setString(\"name\", name + \"-lost\");",
            fails = "planet core identity survives the actual NBT wire round trip", on = "2026-12-08")
    @org.junit.Test public void coreIdentitySurvivesTheActualNbtRoundTrip() throws Exception {
        compare("core", "planet core identity survives the actual NBT wire round trip");
    }

    @dev.stannismod.stellurgy.test.contract.Pins("INV-DIM-03")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "DimensionProperties#writeToNBT",
            at = "nbt.setInteger(\"rainStartLength\", getRainStartLength());",
            replacedBy = "nbt.setInteger(\"rainStartLength\", getRainStartLength() + 1);",
            fails = "planet weather configuration survives the actual NBT wire round trip", on = "2026-12-08")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "DimensionProperties#writeToNBT",
            at = "nbt.setBoolean(\"acidicRain\", isAcidicRain());",
            replacedBy = "nbt.setBoolean(\"acidicRain\", hasRings);",
            fails = "planet weather configuration survives the actual NBT wire round trip", on = "2026-12-08")
    @org.junit.Test public void weatherConfigurationSurvivesTheActualNbtRoundTrip() throws Exception {
        compare("weather", "planet weather configuration survives the actual NBT wire round trip");
    }

    @dev.stannismod.stellurgy.test.contract.Pins("INV-DIM-04")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "DimensionProperties#writeToNBT",
            at = "nbt.setFloat(\"craterFrequencyMultiplier\", passport.craterFrequencyMultiplier);",
            replacedBy = "nbt.setFloat(\"craterFrequencyMultiplier\", passport.craterFrequencyMultiplier + 1f);",
            fails = "planet generation configuration survives the actual NBT wire round trip", on = "2026-12-08")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "DimensionProperties#writeToNBT",
            at = "nbt.setBoolean(\"canGenerateCaves\", passport.canGenerateCaves);",
            replacedBy = "nbt.setBoolean(\"canGenerateCaves\", passport.canGenerateGeodes);",
            fails = "planet generation configuration survives the actual NBT wire round trip", on = "2026-12-08")
    @org.junit.Test public void generationConfigurationSurvivesTheActualNbtRoundTrip() throws Exception {
        compare("generation", "planet generation configuration survives the actual NBT wire round trip");
    }

    @dev.stannismod.stellurgy.test.contract.Pins("INV-DIM-05")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "DimensionProperties#writeToNBT",
            at = "nbt.setTag(\"sunriseSunsetColors\", list);", replacedBy = "",
            fails = "planet palettes survive the actual NBT wire round trip", on = "2026-12-08")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "DimensionProperties#writeToNBT",
            at = "nbt.setInteger(\"ringAngle\", ringAngle);", replacedBy = "if (hasRings) nbt.setInteger(\"ringAngle\", ringAngle);",
            fails = "planet palettes survive the actual NBT wire round trip", on = "2026-12-08")
    @org.junit.Test public void palettesSurviveTheActualNbtRoundTrip() throws Exception {
        compare("palette", "planet palettes survive the actual NBT wire round trip");
    }

    private void compare(String group, String verdict) throws Exception {
        scenario().arranging("four authored planets, independent boolean channels and every weather marker");
        for (int index = 0; index < 4; index++) {
            com.google.gson.JsonArray colors = expected(index).getAsJsonObject("palette").getAsJsonArray("sunrise");
            arrange("stellurgy planet set " + (FIRST + index) + " sunriseSunsetColors "
                    + colors.get(0) + " " + colors.get(1) + " " + colors.get(2) + " " + colors.get(3));
        }
        dev.stannismod.stellurgy.test.Events client = clientConnectionEvents();
        dev.stannismod.stellurgy.test.Events server = connectionEvents();
        String instrument = "dev.stannismod.stellurgy.test.trace.PlanetNbtWireWindow";
        int serverHandle = read("stellurgytest invoke-static " + instrument + " open " + FIRST + " " + SECOND + " " + THIRD)
                .requireOk().integer("returned");
        int clientHandle = 0;
        boolean connected = false;
        Throwable primary = null;
        try {
            read("stellurgytest invoke-static " + instrument + " includeDimension " + serverHandle + " " + FOURTH).requireOk();
            long leaveMark = client.mark();
            bot().disconnect();
            client.awaitField(leaveMark, "client_connection_closed", "worldAbsent", true, "previous connection unloaded", 200);
            clientHandle = bot().invokeStaticInt(instrument, "open", FIRST, SECOND, THIRD).get("returned").getAsInt();
            bot().invokeStaticInt(instrument, "includeDimension", clientHandle, FOURTH);
            long serverMark = server.mark();
            long clientMark = client.mark();
            bot().connect();
            com.google.gson.JsonObject[] sent = new com.google.gson.JsonObject[4];
            com.google.gson.JsonObject[] received = new com.google.gson.JsonObject[4];
            for (int index = 0; index < 4; index++) {
                sent[index] = sample(server, serverMark, "planet_nbt_packet_write_input", serverHandle, FIRST + index);
                received[index] = sample(client, clientMark, "planet_nbt_packet_read_return", clientHandle, FIRST + index);
            }
            bot().waitForWorld();
            connected = true;
            for (int index = 0; index < 4; index++) {
                com.google.gson.JsonElement input = sent[index].get(group);
                dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged(
                        "the source object carries this fixture's " + group + ": " + input,
                        expected(index).get(group).equals(input));
                System.out.println("PLANET_NBT " + group + " " + sent[index] + " => " + received[index]);
                org.junit.Assert.assertEquals(verdict + " dim=" + (FIRST + index), input, received[index].get(group));
            }
        } catch (Exception | Error failure) {
            primary = failure;
            throw failure;
        } finally {
            try {
                if (clientHandle != 0) bot().invokeStaticInt(instrument, "close", clientHandle);
                read("stellurgytest invoke-static " + instrument + " close " + serverHandle).requireOk();
                if (!connected) { bot().connect(); bot().waitForWorld(); }
            } catch (Exception | Error cleanup) {
                if (primary == null) throw cleanup;
                primary.addSuppressed(cleanup);
            }
        }
    }

    private com.google.gson.JsonObject sample(dev.stannismod.stellurgy.test.Events events, long mark,
                                              String type, int handle, int dimension) throws Exception {
        String reply = events.awaitMatching(mark, type, seen ->
                        dev.stannismod.stellurgy.test.Events.recordsWhere(seen, "handle", Integer.toString(handle)).stream()
                                .anyMatch(row -> Integer.toString(dimension).equals(dev.stannismod.stellurgy.test.Events.text(row, "dim"))),
                "window " + handle + " and planet " + dimension, "actual planet packet crossing", 400);
        String record = dev.stannismod.stellurgy.test.Events.recordsWhere(reply, "handle", Integer.toString(handle)).stream()
                .filter(row -> Integer.toString(dimension).equals(dev.stannismod.stellurgy.test.Events.text(row, "dim")))
                .findFirst().get();
        return new com.google.gson.JsonParser().parse(record).getAsJsonObject();
    }

    private static com.google.gson.JsonObject expected(int index) {
        int marker = index % 3 - 1;
        String palette = index == 0
                ? "{rings:true,angle:13,ring:[0.125,0.25,0.5],sky:[0.25,0.5,0.75],fog:[0.5,0.25,0.125],sunrise:[0.125,0.25,0.5,0.75]}"
                : index == 1
                ? "{rings:false,angle:37,ring:[0.75,0.5,0.25],sky:[0.75,0.25,0.5],fog:[0.125,0.5,0.25],sunrise:[0.75,0.5,0.25,0.125]}"
                : index == 2
                ? "{rings:false,angle:-45,ring:[0.875,0.125,0.75],sky:[0.125,0.875,0.5],fog:[0.75,0.125,0.875],sunrise:[0.875,0.625,0.375,0.125]}"
                : "{rings:false,angle:91,ring:[0.375,0.625,0.875],sky:[0.5,0.375,0.625],fog:[0.625,0.875,0.375],sunrise:[0.25,0.75,0.125,0.875]}";
        return new com.google.gson.JsonParser().parse("{core:{id:" + (FIRST + index) + ",name:NbtPlanet" + index
                + ",star:" + (index >= 2 ? 1 : 0) + ",gravity:" + (0.75 + index * 0.25)
                + ",distance:" + (250 + index * 100) + ",period:" + (16000 + index * 1000)
                + ",atmosphere:" + (42 + index * 50) + "},weather:{rainStart:" + (500 + index * 100)
                + ",rainDuration:" + (1500 + index * 200) + ",thunderStart:" + (700 + index * 100)
                + ",thunderDuration:" + (900 + index * 50) + ",rainMarker:" + marker + ",thunderMarker:" + (-marker)
                + ",acid:" + fixtureFlag(index, 6) + "},generation:{craters:" + fixtureFlag(index, 0) + ",geodes:" + fixtureFlag(index, 1)
                + ",volcanoes:" + fixtureFlag(index, 2) + ",caves:" + fixtureFlag(index, 3)
                + ",structures:" + fixtureFlag(index, 4) + ",rivers:" + fixtureFlag(index, 5)
                + ",craterMultiplier:" + (1.5 + index) + ",geodeMultiplier:" + (4.5 + index)
                + ",volcanoMultiplier:" + (7.5 + index) + "},palette:" + palette + "}").getAsJsonObject();
    }

    private static String planet(int index) {
        com.google.gson.JsonObject values = expected(index);
        com.google.gson.JsonObject core = values.getAsJsonObject("core");
        com.google.gson.JsonObject weather = values.getAsJsonObject("weather");
        com.google.gson.JsonObject generation = values.getAsJsonObject("generation");
        com.google.gson.JsonObject palette = values.getAsJsonObject("palette");
        return "<planet name=\"NbtPlanet" + index + "\" DIMID=\"" + (FIRST + index) + "\">"
                + "<mass>1</mass><radius>1</radius><isKnown>true</isKnown>"
                + "<gravitationalMultiplier>" + (75 + index * 25) + "</gravitationalMultiplier>"
                + tag("orbitalDistance", core.get("distance")) + tag("rotationalPeriod", core.get("period"))
                + tag("atmosphereDensity", core.get("atmosphere")) + "<averageTemperature>250</averageTemperature>"
                + tag("rainStartLength", weather.get("rainStart")) + tag("rainProlongationLength", weather.get("rainDuration"))
                + tag("thunderStartLength", weather.get("thunderStart")) + tag("thunderProlongationLength", weather.get("thunderDuration"))
                + tag("rainMarker", weather.get("rainMarker")) + tag("thunderMarker", weather.get("thunderMarker"))
                + tag("acidicRain", weather.get("acid")) + tag("generateCraters", generation.get("craters"))
                + tag("generateGeodes", generation.get("geodes")) + tag("generateVolcanos", generation.get("volcanoes"))
                + tag("generateCaves", generation.get("caves")) + tag("generateStructures", generation.get("structures"))
                + tag("forceRiverGeneration", generation.get("rivers"))
                + tag("craterFrequencyMultiplier", generation.get("craterMultiplier"))
                + tag("geodeFrequencyMultiplier", generation.get("geodeMultiplier"))
                + tag("volcanoFrequencyMultiplier", generation.get("volcanoMultiplier"))
                + tag("hasRings", palette.get("rings")) + tag("ringAngle", palette.get("angle"))
                + color("ringColor", palette.getAsJsonArray("ring")) + color("skyColor", palette.getAsJsonArray("sky"))
                + color("fogColor", palette.getAsJsonArray("fog")) + "</planet>";
    }

    private static boolean fixtureFlag(int row, int column) {
        return ((column + 1) & (1 << (3 - row))) != 0;
    }

    private static String tag(String name, com.google.gson.JsonElement value) {
        return "<" + name + ">" + value + "</" + name + ">";
    }

    private static String color(String name, com.google.gson.JsonArray values) {
        return "<" + name + ">" + values.get(0) + "," + values.get(1) + "," + values.get(2) + "</" + name + ">";
    }
}
