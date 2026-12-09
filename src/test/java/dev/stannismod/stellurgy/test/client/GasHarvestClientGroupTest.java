package dev.stannismod.stellurgy.test.client;

/**
 * Native station-rocket planning and its mission packet. No existing client group owns gas collection:
 * rocket presentation observes draws, while resource-completion scenarios own the end of a mission.
 * The fixture authors the hold and a departure state; native world ticks act. This does not test
 * assembly or the player's launch-menu input path. The pure timing curve belongs to GasHarvestTest.
 * The gas-format joint needs the initialized fluid/tile registries and the mission's real rocket
 * hold; its packet observes the production writer and reader rather than a partial default object.
 */
@org.junit.FixMethodOrder(org.junit.runners.MethodSorters.NAME_ASCENDING)
public class GasHarvestClientGroupTest extends AbstractSharedClientTest {
    @Override protected String subsystem() { return "gas-harvest"; }
    protected boolean infiniteHarvestAtStartup() { return false; }
    protected double missionTimeMultiplierAtStartup() { return 1.0D; }
    @Override protected void seedGameDirectory(GameDirSeed seed) {
        seed.config("Resource Collection Missions", "B:gasHarvestInfinite", infiniteHarvestAtStartup(), getClass());
        seed.config("Resource Collection Missions", "D:gasHarvestAmountMultiplier", 1.0D, getClass());
        seed.config("Resource Collection Missions", "D:gasMissionMultiplier", missionTimeMultiplierAtStartup(), getClass());
    }

    @dev.stannismod.stellurgy.test.contract.Pins("INV-RKT-20")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "EntityStationDeployedRocket#onOrbitReached",
            at = "Math.min(harvestCapMb, freeMb)", replacedBy = "harvestCapMb",
            fails = "planned harvest respects compatible free space without filling tanks", on = "2026-12-08")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "EntityStationDeployedRocket#onOrbitReached",
            at = "Math.min(harvestCapMb, freeMb)", replacedBy = "freeMb",
            fails = "planned harvest respects compatible free space without filling tanks", on = "2026-12-08")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "EntityStationDeployedRocket#onOrbitReached",
            at = "h.fill(new net.minecraftforge.fluids.FluidStack(targetFluid, Integer.MAX_VALUE), false)",
            replacedBy = "h.fill(new net.minecraftforge.fluids.FluidStack(targetFluid, Integer.MAX_VALUE), true)",
            fails = "planned harvest respects compatible free space without filling tanks", on = "2026-12-08")
    @org.junit.Test public void aDeparturePlansOnlyCompatibleFreeTankSpace() throws Exception {
        int body = 9837;
        arrange("stellurgytest gas-harvest-fixture parent " + body).requireOk();
        int station = arrange("stellurgytest station create " + body).requireOk().integer("id");
        Throwable failure = null;
        try {
            com.google.gson.JsonObject expected = new com.google.gson.JsonObject(), actual = new com.google.gson.JsonObject();
            for (String layout : new String[]{"partial", "full", "wrong", "cap"}) {
                HarvestReading reading = observeDeparture(station, "hydrogen", layout, 13);
                com.google.gson.JsonObject fixture = reading.fixture;
                long freeMb = compatibleFreeMb(fixture), capMb = configuredCapMb(fixture);
                boolean infinite = fixture.get("infinite").getAsBoolean();
                dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the requested startup budget and its bounds are actually staged: " + fixture,
                        infinite == infiniteHarvestAtStartup() && capMb > 0
                                && (infinite ? freeMb < capMb : "cap".equals(layout) ? freeMb > capMb : freeMb < capMb));
                com.google.gson.JsonObject wanted = new com.google.gson.JsonObject(), seen = new com.google.gson.JsonObject();
                long planned = Math.min(capMb, freeMb);
                wanted.addProperty("plannedMb", planned); wanted.add("tanks", fixture.get("tanks"));
                com.google.gson.JsonElement mission = reading.frame.get("mission");
                seen.add("plannedMb", mission != null && mission.isJsonObject() ? mission.getAsJsonObject().get("plannedMb") : com.google.gson.JsonNull.INSTANCE);
                seen.add("tanks", reading.frame.get("tanks"));
                expected.add(layout, wanted); actual.add(layout, seen);
            }
            System.out.println("GAS_PLAN_VERDICT " + expected + " => " + actual);
            org.junit.Assert.assertEquals("planned harvest respects compatible free space without filling tanks", expected, actual);
        } catch (Exception | AssertionError e) { failure = e; throw e; }
        finally { finishFixture(body, station, failure); }
    }

    @dev.stannismod.stellurgy.test.contract.Pins({"INV-RKT-20", "INV-MSN-01"})
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "EntityStationDeployedRocket#onOrbitReached",
            at = "properties.getAir().partialPressure(targetGas)", replacedBy = "properties.getAir().partialPressure(targetGas) * 2L",
            fails = "the selected gas and timing-law answer reach the native mission packet", on = "2026-12-08")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "EntityStationDeployedRocket#onOrbitReached",
            at = "new MissionGasCollection(durationTicks, this, connectedInfrastructure, targetFluid)",
            replacedBy = "new MissionGasCollection(durationTicks * 2L, this, connectedInfrastructure, targetFluid)",
            fails = "the selected gas and timing-law answer reach the native mission packet", on = "2026-12-08")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "EntityStationDeployedRocket#onOrbitReached",
            at = "new MissionGasCollection(durationTicks, this, connectedInfrastructure, targetFluid)",
            replacedBy = "new MissionGasCollection(durationTicks, this, connectedInfrastructure, net.minecraftforge.fluids.FluidRegistry.WATER)",
            fails = "the selected gas and timing-law answer reach the native mission packet", on = "2026-12-08")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "MissionGasCollection#writeToNBT",
            at = "nbt.setString(\"gas\", gasFluid.getName());", replacedBy = "nbt.setString(\"wrongGasKey\", gasFluid.getName());",
            fails = "the selected gas and timing-law answer reach the native mission packet", on = "2026-12-08")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "MissionGasCollection#readFromNBT",
            at = "nbt.getString(\"gas\")", replacedBy = "nbt.getString(\"wrongGasKey\")",
            fails = "the selected gas and timing-law answer reach the native mission packet", on = "2026-12-08")
    @org.junit.Test public void theChosenGasAndTimingLawReachTheActualMissionOnTheClient() throws Exception {
        int body = 9837;
        arrange("stellurgytest gas-harvest-fixture parent " + body).requireOk();
        int station = arrange("stellurgytest station create " + body).requireOk().integer("id");
        Throwable failure = null;
        try {
            com.google.gson.JsonObject expected = new com.google.gson.JsonObject(), actual = new com.google.gson.JsonObject();
            for (String gas : new String[]{"hydrogen", "nitrogen"}) {
                HarvestReading reading = observeDeparture(station, gas, "partial", 13);
                com.google.gson.JsonObject fixture = reading.fixture;
                dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the mission uses this profile's actual startup setting: " + fixture,
                        fixture.get("infinite").getAsBoolean() == infiniteHarvestAtStartup());
                long planned = Math.min(configuredCapMb(fixture), compatibleFreeMb(fixture));
                com.google.gson.JsonObject wanted = new com.google.gson.JsonObject(), seen = new com.google.gson.JsonObject();
                wanted.addProperty("plannedMb", planned); wanted.addProperty("pressure", fixture.get("pressure").getAsLong());
                wanted.addProperty("intakePower", fixture.get("intakePower").getAsInt());
                wanted.addProperty("capacityMb", Math.min(fixture.get("liquidCapacityMb").getAsLong(), configuredCapMb(fixture)));
                wanted.addProperty("gasKeyPresent", true); wanted.addProperty("plannedKeyPresent", true);
                wanted.addProperty("encodedGas", fixture.get("gas").getAsString()); wanted.addProperty("actualGas", fixture.get("gas").getAsString());
                wanted.addProperty("encodedPlannedMb", planned); wanted.addProperty("actualPlannedMb", planned);
                com.google.gson.JsonElement law = reading.frame.get("law"), mission = reading.frame.get("mission");
                if (law != null && law.isJsonObject() && mission != null && mission.isJsonObject()) {
                    com.google.gson.JsonObject a = law.getAsJsonObject(), b = mission.getAsJsonObject();
                    for (String key : new String[]{"plannedMb", "pressure", "intakePower", "capacityMb"}) seen.add(key, a.get(key));
                    long inputTicks = a.get("seconds").getAsLong() * 20L;
                    wanted.addProperty("inputDurationTicks", inputTicks); seen.add("inputDurationTicks", b.get("inputDurationTicks"));
                    long durationTicks = Math.max(1L, (long) (inputTicks * fixture.get("missionMultiplier").getAsDouble()));
                    wanted.addProperty("encodedDurationTicks", durationTicks); wanted.addProperty("actualDurationTicks", durationTicks);
                }
                if (reading.packet != null) {
                    for (String key : new String[]{"gasKeyPresent", "plannedKeyPresent", "encodedGas", "actualGas", "encodedPlannedMb",
                            "actualPlannedMb", "encodedDurationTicks", "actualDurationTicks"}) seen.add(key, reading.packet.get(key));
                }
                expected.add(gas, wanted); actual.add(gas, seen);
            }
            System.out.println("GAS_WIRING_VERDICT " + expected + " => " + actual);
            org.junit.Assert.assertEquals("the selected gas and timing-law answer reach the native mission packet", expected, actual);
        } catch (Exception | AssertionError e) { failure = e; throw e; }
        finally { finishFixture(body, station, failure); }
    }

    /** PENDING-MOVE: the pure floor is due to move out of the world-aware constructor; this then keeps its native packet joint. */
    @dev.stannismod.stellurgy.test.contract.Pins("INV-MSN-10")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "MissionResourceCollection#MissionResourceCollection(long,EntityRocket,LinkedList)",
            at = "if (this.duration <= 0L)", replacedBy = "if (Boolean.TRUE)",
            fails = "native mission duration keeps positive ticks and floors nonpositive ticks", on = "2026-12-08")
    @org.junit.Test public void aNativeMissionKeepsPositiveDurationAndFloorsNonpositiveDuration() throws Exception {
        int body = 9837;
        arrange("stellurgytest gas-harvest-fixture parent " + body).requireOk();
        int station = arrange("stellurgytest station create " + body).requireOk().integer("id");
        Throwable failure = null;
        try {
            com.google.gson.JsonObject expected = new com.google.gson.JsonObject(), actual = new com.google.gson.JsonObject();
            for (String gas : new String[]{"hydrogen", "nitrogen"}) {
                HarvestReading reading = observeDeparture(station, gas, "partial", 13);
                dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the duration profile is present in the actual server config: " + reading.fixture,
                        reading.fixture.get("missionMultiplier").getAsDouble() == missionTimeMultiplierAtStartup());
                com.google.gson.JsonElement law = reading.frame.get("law");
                com.google.gson.JsonObject wanted = new com.google.gson.JsonObject(), seen = new com.google.gson.JsonObject();
                boolean lawSeen = law != null && law.isJsonObject();
                wanted.addProperty("lawSeen", true); seen.addProperty("lawSeen", lawSeen);
                if (lawSeen) {
                    long inputTicks = law.getAsJsonObject().get("seconds").getAsLong() * 20L;
                    long scaledTicks = (long) (inputTicks * reading.fixture.get("missionMultiplier").getAsDouble());
                    wanted.addProperty("ctorDurationTicks", Math.max(1L, scaledTicks));
                    wanted.addProperty("clientDurationTicks", Math.max(1L, scaledTicks));
                }
                com.google.gson.JsonElement mission = reading.frame.get("mission");
                seen.add("ctorDurationTicks", mission != null && mission.isJsonObject() ? mission.getAsJsonObject().get("durationTicks") : com.google.gson.JsonNull.INSTANCE);
                seen.add("clientDurationTicks", reading.packet == null ? com.google.gson.JsonNull.INSTANCE : reading.packet.get("actualDurationTicks"));
                expected.add(gas, wanted); actual.add(gas, seen);
            }
            System.out.println("NATIVE_MISSION_DURATION_VERDICT " + missionTimeMultiplierAtStartup() + " " + expected + " => " + actual);
            org.junit.Assert.assertEquals("native mission duration keeps positive ticks and floors nonpositive ticks", expected, actual);
        } catch (Exception | AssertionError e) { failure = e; throw e; }
        finally { finishFixture(body, station, failure); }
    }
    /** The number of independent infrastructure links the partial-with-infrastructure fixture
     * authors for its native departure. Count in links. Source: the fixture's own authoring (its
     * infrastructure array). */
    private static final int AUTHORED_INFRASTRUCTURE_LINKS = 3;

    /** PENDING-MOVE: the world-free infrastructure codec is due to be extracted; this then retains the native packet joint. */
    @dev.stannismod.stellurgy.test.contract.Pins("INV-MSN-02")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "MissionResourceCollection#writeToNBT",
            at = "nbt.setTag(\"infrastructure\", itemList);", replacedBy = "nbt.setTag(\"wrongInfrastructure\", itemList);",
            fails = "native mission packets write and restore compound lists of coordinate triples", on = "2026-12-08")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "MissionResourceCollection#writeToNBT",
            at = "tag.setIntArray(\"loc\", new int[]{inf.x, inf.y, inf.z});", replacedBy = "tag.setString(\"loc\", \"not an int array\");",
            fails = "native mission packets write and restore compound lists of coordinate triples", on = "2026-12-08")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "MissionResourceCollection#writeToNBT",
            at = "new int[]{inf.x, inf.y, inf.z}", replacedBy = "new int[]{inf.x, inf.y, inf.y}",
            fails = "native mission packets write and restore compound lists of coordinate triples", on = "2026-12-08")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "MissionResourceCollection#readFromNBT",
            at = "nbt.getTagList(\"infrastructure\", 10)", replacedBy = "nbt.getTagList(\"wrongInfrastructure\", 10)",
            fails = "native mission packets write and restore compound lists of coordinate triples", on = "2026-12-08")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "MissionResourceCollection#readFromNBT",
            at = "coords.length >= 3", replacedBy = "coords.length >= 0",
            fails = "the native mission reader skips short locations and reads the first three entries of longer locations", on = "2026-12-08")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "MissionResourceCollection#readFromNBT",
            at = "coords.length >= 3", replacedBy = "coords.length >= 4",
            fails = "native mission packets write and restore compound lists of coordinate triples", on = "2026-12-08")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "MissionResourceCollection#readFromNBT",
            at = "new HashedBlockPosition(coords[0], coords[1], coords[2])", replacedBy = "new HashedBlockPosition(coords[0], coords[1], coords[1])",
            fails = "native mission packets write and restore compound lists of coordinate triples", on = "2026-12-08")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "MissionResourceCollection#readFromNBT",
            at = "infrastructureCoords.clear();", replacedBy = "infrastructureCoords.size();",
            fails = "a repeated native mission read replaces coordinates instead of accumulating them", on = "2026-12-08")
    @org.junit.Test public void aNativeMissionPacketKeepsCoordinateTriplesAndSkipsShortRows() throws Exception {
        int body = 9837;
        arrange("stellurgytest gas-harvest-fixture parent " + body).requireOk();
        int station = arrange("stellurgytest station create " + body).requireOk().integer("id");
        Throwable failure = null;
        try {
            long validMark = clientEvents().mark();
            HarvestReading reading = observeDeparture(station, "hydrogen", "partial-with-infrastructure", 13);
            com.google.gson.JsonArray expected = reading.fixture.getAsJsonArray("infrastructure");
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the native departure has three independently authored links: " + reading.fixture, expected.size() == AUTHORED_INFRASTRUCTURE_LINKS);
            String mission = reading.frame.getAsJsonObject("mission").get("satellite").getAsString();
            com.google.gson.JsonObject valid = new com.google.gson.JsonParser().parse(clientEvents().awaitRecordWithFields(validMark,
                    "mission_infrastructure_decoded", "the native packet's factory result, even when its read failed", 200,
                    "satellite", mission, "irregular", "false")).getAsJsonObject();
            com.google.gson.JsonObject wanted = new com.google.gson.JsonObject(), seen = new com.google.gson.JsonObject();
            wanted.addProperty("completed", true); wanted.add("failure", com.google.gson.JsonNull.INSTANCE);
            wanted.addProperty("storageValid", true);
            wanted.addProperty("listType", 9); wanted.addProperty("elementType", 10);
            wanted.add("locationTypes", new com.google.gson.JsonParser().parse("[11,11,11]"));
            wanted.add("encoded", expected); wanted.add("actual", expected);
            for (String field : new String[]{"completed", "failure", "storageValid", "listType", "elementType", "locationTypes", "encoded", "actual"}) seen.add(field, valid.get(field));
            System.out.println("NATIVE_MISSION_INFRASTRUCTURE_VERDICT " + wanted + " => " + seen);
            org.junit.Assert.assertEquals("native mission packets write and restore compound lists of coordinate triples", wanted, seen);
            long irregularMark = clientEvents().mark();
            act("stellurgytest gas-harvest-fixture send-irregular-infrastructure " + reading.frame.get("encodedMission").getAsString()).requireOk();
            com.google.gson.JsonObject irregular = new com.google.gson.JsonParser().parse(clientEvents().awaitRecordWithFields(irregularMark,
                    "mission_infrastructure_decoded", "the independent malformed-input packet finishes or throws in the actual client reader", 200,
                    "satellite", mission, "irregular", "true")).getAsJsonObject();
            com.google.gson.JsonObject irregularWanted = new com.google.gson.JsonObject(), irregularSeen = new com.google.gson.JsonObject();
            irregularWanted.addProperty("completed", true); irregularWanted.add("failure", com.google.gson.JsonNull.INSTANCE);
            irregularWanted.addProperty("storageValid", true);
            irregularWanted.add("actual", new com.google.gson.JsonParser().parse("[[30,31,32],[40,41,42]]"));
            for (String field : new String[]{"completed", "failure", "storageValid", "actual"}) irregularSeen.add(field, irregular.get(field));
            System.out.println("IRREGULAR_MISSION_INFRASTRUCTURE_VERDICT " + irregularWanted + " => " + irregularSeen);
            org.junit.Assert.assertEquals("the native mission reader skips short locations and reads the first three entries of longer locations", irregularWanted, irregularSeen);
            long reusedMark = clientEvents().mark();
            act("stellurgytest gas-harvest-fixture send-reused-infrastructure " + body + " " + reading.frame.get("encodedMission").getAsString()).requireOk();
            com.google.gson.JsonObject reused = new com.google.gson.JsonParser().parse(clientEvents().awaitRecordWithFields(reusedMark,
                    "mission_infrastructure_reused", "the actual dimension packet reader returns or throws after both textual keys", 200,
                    "satellite", mission)).getAsJsonObject();
            com.google.gson.JsonArray order = reused.getAsJsonArray("order");
            java.util.Set<String> variants = new java.util.HashSet<>();
            for (com.google.gson.JsonElement variant : order) variants.add(variant.getAsString());
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("both independently authored rows reached the native reader: " + reused,
                    order.size() == 2 && variants.equals(new java.util.HashSet<>(java.util.Arrays.asList("original", "replacement"))));
            com.google.gson.JsonObject reusedWanted = new com.google.gson.JsonObject(), reusedSeen = new com.google.gson.JsonObject();
            reusedWanted.addProperty("completed", true); reusedWanted.add("failure", com.google.gson.JsonNull.INSTANCE);
            reusedWanted.addProperty("storageValid", true); reusedWanted.addProperty("reads", 2);
            reusedWanted.add("actual", "original".equals(order.get(1).getAsString()) ? expected : irregularWanted.get("actual"));
            for (String field : new String[]{"completed", "failure", "storageValid", "reads", "actual"}) reusedSeen.add(field, reused.get(field));
            System.out.println("REUSED_MISSION_INFRASTRUCTURE_VERDICT " + order + " " + reusedWanted + " => " + reusedSeen);
            org.junit.Assert.assertEquals("a repeated native mission read replaces coordinates instead of accumulating them", reusedWanted, reusedSeen);
        } catch (Exception | AssertionError e) { failure = e; throw e; }
        finally { finishFixture(body, station, failure); }
    }

    /** Registering replacement fluids in the fixture would mask the stock-resource defect this path exposes. */
    @dev.stannismod.stellurgy.test.contract.Pins("CON-C21-02")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "Stellurgy#registerBlocks",
            at = "if (FluidRegistry.getFluid(resourceName) == null)", replacedBy = "if (Boolean.FALSE)",
            fails = "every present model gas is offered by the player's native rocket menu", on = "2026-12-08")
    @org.junit.Test public void everyPresentModelGasIsAvailableInTheNativeMenu() throws Exception {
        int body = 9837;
        arrange("stellurgytest gas-harvest-fixture parent-model-gases " + body).requireOk();
        int station = arrange("stellurgytest station create " + body).requireOk().integer("id");
        Throwable failure = null;
        try {
            MenuReading reading = openNativeMenu(station);
            com.google.gson.JsonArray expected = new com.google.gson.JsonArray();
            for (java.util.Map.Entry<String, com.google.gson.JsonElement> gas : reading.offer.getAsJsonObject("pressures").entrySet()) {
                if (!gas.getValue().isJsonNull() && gas.getValue().getAsLong() > 0L) expected.add(gas.getKey());
            }
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the client menu sees its authored parent and positive model gases: " + reading.offer,
                    reading.offer.get("bodyDim").getAsInt() == body && expected.size() > 0);
            System.out.println("GAS_AVAILABILITY_VERDICT " + expected + " => " + reading.offer);
            org.junit.Assert.assertEquals("every present model gas is offered by the player's native rocket menu", expected, reading.offer.get("offered"));
        } catch (Exception | AssertionError e) { failure = e; throw e; }
        finally { finishFixture(body, station, failure); }
    }

    private static final class MenuReading {
        final com.google.gson.JsonObject offer, menu;
        MenuReading(com.google.gson.JsonObject offer, com.google.gson.JsonObject menu) { this.offer = offer; this.menu = menu; }
    }

    /** Instrument: a normal crosshair interaction with an inert, no-seat rocket, never a GUI method invocation. */
    private MenuReading openNativeMenu(int station) throws Exception {
        int dimension = read("stellurgytest gas-harvest-fixture site " + station).requireOk().integer("dim");
        arrange("gamemode spectator ForgeTestClient");
        if (bot().reportState().get("dimension").getAsInt() != dimension) {
            long transfer = clientEvents().mark();
            arrange("stellurgytest tp " + dimension + " ForgeTestClient").requireOk();
            ClientEvents.awaitDim(clientEvents(), transfer, dimension, "keep the station menu fixture loaded", 200);
        }
        long joined = clientEvents().mark();
        dev.stannismod.stellurgy.test.Reply fixture = arrange("stellurgytest gas-harvest-fixture prepare-menu " + station).requireOk();
        int rocket = fixture.integer("rocketId");
        try {
            long positioned = clientEvents().mark();
            arrange("tp ForgeTestClient " + fixture.number("cameraX") + " " + fixture.number("cameraY") + " " + fixture.number("cameraZ"));
            clientEvents().await(positioned, "client_pos_look_applied", "stand on the authored menu fixture floor", 200);
            clientEvents().awaitRecordWithFields(joined, "entity_joined_world", "the client tracks the native menu rocket", 200, "e", String.valueOf(rocket));
            clientEvents().awaitRecordWithFields(joined, "rocket_storage_packet_applied", "the native rocket storage packet has been applied before aiming", 200, "entity", String.valueOf(rocket));
            long mode = clientEvents().mark();
            arrange("gamemode creative ForgeTestClient");
            clientEvents().awaitRecordWithFields(mode, "client_game_state_changed", "the client applies creative mode before the interaction", 200, "state", "3");
            long looking = clientEvents().mark();
            bot().setLook(0.0F, 0.0F);
            com.google.gson.JsonObject aim = new com.google.gson.JsonParser().parse(clientEvents().awaitRecordWithFields(looking,
                    "native_aim_frame", "one native raytrace with the supplied look, including a miss", 200, "yaw", "0.0", "pitch", "0.0")).getAsJsonObject();
            System.out.println("GAS_MENU_AIM " + fixture.raw() + " state=" + bot().reportState() + " aim=" + aim);
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the native crosshair points at the authored rocket: " + aim,
                    !aim.get("entity").isJsonNull() && aim.get("entity").getAsInt() == rocket);
            long opened = clientEvents().mark();
            bot().useMouseOver();
            com.google.gson.JsonObject menu = new com.google.gson.JsonParser().parse(clientEvents().awaitRecordWithFields(opened,
                    "gas_menu_built", "the native interaction builds the rocket menu", 200, "entity", String.valueOf(rocket))).getAsJsonObject();
            com.google.gson.JsonObject offer = new com.google.gson.JsonParser().parse(clientEvents().awaitRecordWithFields(opened,
                    "gas_menu_offer", "the menu's actual offer, including an empty or incomplete offer", 200, "entity", String.valueOf(rocket))).getAsJsonObject();
            System.out.println("GAS_MENU_NATIVE " + fixture.raw() + " => " + menu + " offer=" + offer);
            return new MenuReading(offer, menu);
        } finally {
            bot().closeScreen();
            arrange("stellurgytest gas-harvest-fixture dispose " + dimension + " " + rocket).requireOk();
            arrange("stellurgytest gas-harvest-fixture clear-menu-floor " + station).requireOk();
        }
    }

    private static final class HarvestReading {
        final com.google.gson.JsonObject fixture, frame, packet;
        HarvestReading(com.google.gson.JsonObject fixture, com.google.gson.JsonObject frame, com.google.gson.JsonObject packet) {
            this.fixture = fixture; this.frame = frame; this.packet = packet;
        }
    }

    /** Instrument: one native departure and its mission packet for an authored real-fluid-hatch hold. */
    private HarvestReading observeDeparture(int station, String gas, String layout, int intakePower) throws Exception {
        dev.stannismod.stellurgy.test.Reply site = read("stellurgytest gas-harvest-fixture site " + station).requireOk();
        int dimension = site.integer("dim");
        arrange("gamemode spectator ForgeTestClient");
        if (bot().reportState().get("dimension").getAsInt() != dimension) {
            long transfer = clientEvents().mark();
            arrange("stellurgytest tp " + dimension + " ForgeTestClient").requireOk();
            ClientEvents.awaitDim(clientEvents(), transfer, dimension, "the player keeps the native station world loaded", 200);
        }
        long positioned = clientEvents().mark();
        arrange("tp ForgeTestClient " + site.number("cameraX") + " " + site.number("cameraY") + " " + site.number("cameraZ"));
        clientEvents().await(positioned, "client_pos_look_applied", "the player loads the departure's native entity area", 200);
        dev.stannismod.stellurgy.test.Reply fixtureReply = arrange("stellurgytest gas-harvest-fixture prepare " + station + " " + gas + " " + layout + " " + intakePower).requireOk();
        com.google.gson.JsonObject fixture = new com.google.gson.JsonParser().parse(fixtureReply.raw()).getAsJsonObject();
        int rocket = fixtureReply.integer("rocketId");
        int handle = -1;
        long nativeMark = serverEvents().mark();
        com.google.gson.JsonObject capturedFrame = null;
        String window = "dev.stannismod.stellurgy.test.trace.GasHarvestWindow";
        try {
            handle = Integer.parseInt(read("stellurgytest invoke-static " + window + " openFlightTick " + dimension + " " + rocket).requireOk().text("returned"));
            long packetMark = clientEvents().mark();
            arrange("stellurgytest gas-harvest-fixture arm " + dimension + " " + rocket).requireOk();
            com.google.gson.JsonObject frame = new com.google.gson.JsonParser().parse(serverEvents().awaitRecordWithFields(nativeMark,
                    "gas_harvest_flight_tick", "the completed native flight update, even without a mission", 200,
                    "handle", String.valueOf(handle))).getAsJsonObject();
            capturedFrame = frame;
            com.google.gson.JsonObject packet = null;
            if (frame.get("mission") != null && frame.get("mission").isJsonObject()) {
                String id = frame.getAsJsonObject("mission").get("satellite").getAsString();
                packet = new com.google.gson.JsonParser().parse(clientEvents().awaitRecordWithFields(packetMark, "gas_mission_packet_applied",
                        "the actual mission packet's application, including a missing or unresolved gas", 200, "satellite", id)).getAsJsonObject();
            }
            System.out.println("GAS_DEPARTURE " + gas + " " + layout + " fixture=" + fixture + " frame=" + frame + " packet=" + packet);
            if ("partial-with-infrastructure".equals(layout))
                frame.addProperty("encodedMission", read("stellurgytest invoke-static " + window + " encodedMission " + handle).requireOk().text("returned"));
            return new HarvestReading(fixture, frame, packet);
        } finally {
            if (capturedFrame != null && capturedFrame.get("mission") != null && capturedFrame.get("mission").isJsonObject()) {
                String mission = capturedFrame.getAsJsonObject("mission").get("satellite").getAsString();
                arrange("stellurgytest gas-harvest-fixture dispose-mission " + fixture.get("bodyDim").getAsInt() + " " + mission).requireOk();
                for (String record : dev.stannismod.stellurgy.test.Events.recordsWhereAll(serverEvents().since(nativeMark, "rocket_born"),
                        "by", "MissionGasCollection", "mission", mission)) {
                    dev.stannismod.stellurgy.test.Reply returned = dev.stannismod.stellurgy.test.Reply.of(record);
                    arrange("stellurgytest gas-harvest-fixture dispose " + returned.integer("dim") + " " + returned.integer("e")).requireOk();
                }
            }
            if (handle != -1) read("stellurgytest invoke-static " + window + " close " + handle).requireOk();
            arrange("stellurgytest gas-harvest-fixture dispose " + dimension + " " + rocket).requireOk();
            for (com.google.gson.JsonElement entry : fixture.getAsJsonArray("infrastructure")) {
                com.google.gson.JsonArray pos = entry.getAsJsonArray();
                arrange("stellurgytest gas-harvest-fixture clear-infrastructure " + dimension + " "
                        + pos.get(0).getAsInt() + " " + pos.get(1).getAsInt() + " " + pos.get(2).getAsInt()).requireOk();
            }
        }
    }

    /** A fixture's source tanks, not a second call to the fill simulation that planning decides. */
    private long compatibleFreeMb(com.google.gson.JsonObject fixture) {
        long free = 0;
        for (com.google.gson.JsonElement element : fixture.getAsJsonArray("tanks")) {
            com.google.gson.JsonObject tank = element.getAsJsonObject();
            if (tank.get("amountMb").getAsInt() == 0 || tank.get("fluid").getAsString().equals(fixture.get("gas").getAsString()))
                free += tank.get("capacityMb").getAsInt() - tank.get("amountMb").getAsInt();
        }
        return free;
    }

    /** The documented finite collection budget; the independent timing curve's base is not its source. */
    private long configuredCapMb(com.google.gson.JsonObject fixture) {
        return fixture.get("infinite").getAsBoolean() ? Integer.MAX_VALUE
                : Math.min(Integer.MAX_VALUE, Math.round(64_000L * Math.max(0.0D, fixture.get("harvestMultiplier").getAsDouble())));
    }

    private void leaveAndClear(int body, int station) throws Exception {
        if (bot().reportState().get("dimension").getAsInt() != 0) {
            long left = clientEvents().mark();
            arrange("stellurgytest tp 0 ForgeTestClient").requireOk();
            ClientEvents.awaitDim(clientEvents(), left, 0, "leave the station fixture", 200);
        }
        arrange("stellurgytest gas-harvest-fixture clear " + body + " " + station).requireOk();
    }

    private void finishFixture(int body, int station, Throwable failure) throws Exception {
        try { leaveAndClear(body, station); }
        catch (Exception | AssertionError cleanup) {
            if (failure == null) throw cleanup;
            failure.addSuppressed(cleanup);
        }
    }
}
