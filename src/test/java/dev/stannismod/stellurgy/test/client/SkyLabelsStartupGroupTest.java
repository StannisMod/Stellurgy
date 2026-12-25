package dev.stannismod.stellurgy.test.client;

/**
 * OWN BOOT: the client flag is consumed before the client starts. Two successive fresh clients with
 * opposite startup files share one dedicated server; the normal cell-sky group requires labels on.
 * Native GUI presses, tile/chunk sync and actual sky frames own the verdicts. This does not measure
 * text readability or billboard appearance; the existing framebuffer group owns those pixels.
 */
@dev.stannismod.stellurgy.test.contract.OwnBoot(reason = dev.stannismod.stellurgy.test.contract.OwnBoot.Reason.STARTUP_FILE)
public class SkyLabelsStartupGroupTest extends com.github.stannismod.forge.testing.junit.AbstractMechanicsTest {
    /**
     * Own startup catalogue supplies distinct moving bodies. The owned server can advance its clock
     * without rolling back a shared lifetime. This observes native sky submissions, not viewport visibility.
     */
    @dev.stannismod.stellurgy.test.contract.Pins("CON-C14-13")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "SystemBodiesProducer#buildByDim(Map,Map,BodyLookup,CellFrames,long)",
            at = "lookup.skyBodiesAt(cell)",
            replacedBy = "(worldTick < 24000L ? lookup.skyBodiesAt(cell) : java.util.Collections.<SystemBody>emptyList())",
            fails = "time alone must not replace the parked viewer's rendered bodies", on = "2026-12-08")
    @org.junit.Test public void aParkedViewerKeepsTheBodiesWhileTheirOrbitsAdvance() throws Exception {
        long orbitalDistance = dev.stannismod.stellurgy.util.AstronomicalBodyHelper.DISTANCE_UNITS_PER_AU;
        GameDirSeed seed = new GameDirSeed().planetDefs(
                "<galaxy><galaxyGen procedural=\"false\"/><star name=\"Moving sky\" temp=\"100\" size=\"1\" numPlanets=\"0\" numGasGiants=\"0\">"
                + "<planet name=\"First world\" DIMID=\"0\"><mass>1</mass><radius>1</radius><orbitalDistance>" + orbitalDistance + "</orbitalDistance></planet>"
                + "<planet name=\"Second world\" DIMID=\"9911\"><mass>1</mass><radius>1</radius><orbitalDistance>" + (2L * orbitalDistance) + "</orbitalDistance></planet>"
                + "</star></galaxy>", getClass());
        try (com.github.stannismod.forge.testing.server.RealDedicatedServerHarness server =
                     com.github.stannismod.forge.testing.server.RealDedicatedServerHarness.startWith(harnessBoot(),
                             com.github.stannismod.forge.testing.server.ServerRoot.fresh("forge-moving-sky-").seed(seed), true)) {
            com.github.stannismod.forge.testing.server.TestClient commands = server.client();
            arranged(commands, "stellurgytest space entry-setup 2");
            int dimension = arranged(commands, "stellurgytest space occupy 0 0 1").integer("slotDim");
            String planetCell = dev.stannismod.stellurgy.test.CellInfo.atSector(command ->
                    dev.stannismod.stellurgy.test.Reply.of(command, String.join("\n", commands.read(command))).requireOk().raw(),
                    0, 0, 0, 0).requireDimCell();
            try (com.github.stannismod.forge.testing.client.RealClientHarness client =
                         com.github.stannismod.forge.testing.client.RealClientHarness.startWithFiles(harnessBoot(), server, false, new GameDirSeed())) {
                com.github.stannismod.forge.testing.client.ClientBot bot = client.bot();
                dev.stannismod.stellurgy.test.Events events = ClientEvents.of(bot,
                        dev.stannismod.stellurgy.test.GameTicks.serverAndClient(commands,
                                dev.stannismod.stellurgy.test.GameTicks.server(), bot::waitWorldTicks),
                        new dev.stannismod.stellurgy.test.EvictionReports());
                commands.arrange("gamemode spectator ForgeTestClient");
                bot.setRenderDistance(4);
                java.util.List<java.util.Set<String>> identities = new java.util.ArrayList<>();
                dev.stannismod.stellurgy.test.Reply frameBefore = null;
                for (int stage = 0; stage < 2; stage++) {
                    if (stage == 1) {
                        frameBefore = dev.stannismod.stellurgy.test.Reply.of("frame",
                                String.join("\n", commands.read("stellurgytest space frame " + planetCell))).requireOk();
                        // A quarter of the stated first orbit; independent frame readings must cross a cell face.
                        long elapsedTicks = Math.round(dev.stannismod.stellurgy.util.AstronomicalBodyHelper.TICKS_PER_DAY
                                * dev.stannismod.stellurgy.util.AstronomicalBodyHelper.getOrbitalPeriod(orbitalDistance, 1F) / 4D);
                        arranged(commands, "stellurgytest space set-clock " + (frameBefore.longInteger("clock") + elapsedTicks));
                    }
                    // Both packet handlers queue on Minecraft's game thread. This position acknowledgement
                    // fences older sky packets before sampling the next broadcast, including an empty one.
                    long fence = events.mark();
                    arranged(commands, "stellurgytest space enter ForgeTestClient " + dimension + " 0.5 257 0.5");
                    events.await(fence, "client_pos_look_applied", "the parked camera's native position fence", 200);
                    long next = events.mark();
                    events.await(next, "system_bodies_received", "the next native sky broadcast, whatever it contains", 400);
                    String window = "dev.stannismod.stellurgy.test.trace.SkyFrameWindow";
                    long drawn = events.mark();
                    int handle = Integer.parseInt(bot.invokeStaticInt(window, "open", dimension).get("returned").getAsString());
                    try {
                        dev.stannismod.stellurgy.test.Reply observed = dev.stannismod.stellurgy.test.Reply.of(events.awaitRecordWithFields(
                                drawn, "sky_frame_sample", "the completed native sky, including an empty sky", 200,
                                "handle", String.valueOf(handle)));
                        java.util.Set<String> bodyIds = new java.util.TreeSet<>();
                        for (String encoded : observed.objectArray("drawnBodies")) {
                            dev.stannismod.stellurgy.test.Reply body = dev.stannismod.stellurgy.test.Reply.of(encoded);
                            bodyIds.add(body.integer("kindOrdinal") + ":" + body.integer("dimId"));
                        }
                        identities.add(bodyIds);
                        System.out.println("SKY_TIME " + stage + " " + observed.raw());
                    } finally { bot.invokeStaticInt(window, "close", handle); }
                }
                dev.stannismod.stellurgy.test.Reply frameAfter = dev.stannismod.stellurgy.test.Reply.of("frame",
                        String.join("\n", commands.read("stellurgytest space frame " + planetCell))).requireOk();
                dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the first native sky contains all three distinct fixture bodies: " + identities,
                        identities.get(0).size() == 3);
                dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the physical first-world frame crosses a galactic cell face: "
                                + frameBefore.raw() + " => " + frameAfter.raw(),
                        !java.util.Arrays.equals(frameBefore.objectArray("originSector"), frameAfter.objectArray("originSector")));
                System.out.println("SKY_TIME_FRAME " + frameBefore.raw() + " => " + frameAfter.raw());
                org.junit.Assert.assertEquals("time alone must not replace the parked viewer's rendered bodies", identities.get(0), identities.get(1));
            }
        }
    }

    /**
     * The load listener and completed draw are observed independently; teleporting arranges the world, not its sky.
     * The SYS owner/assignment clauses need live providers and client configuration, so they belong in this booted tier.
     * This observes dispatch, not pixels, and does not cover a rocket rider's temporary space-travel sky.
     */
    @dev.stannismod.stellurgy.test.contract.Pins({"CON-C14-01", "CON-C14-04", "CON-C14-05"})
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "PlanetEventHandler#worldLoadEvent",
            at = "event.getWorld().provider.getDimension() == 0 && ", replacedBy = "",
            fails = "the overworld flag writes only the overworld sky", on = "2026-12-08")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "PlanetEventHandler#worldLoadEvent",
            at = " && StellurgyConfiguration.getCurrentConfig().skyOverride", replacedBy = "",
            fails = "the overworld flag writes only the overworld sky", on = "2026-12-08")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "WorldProviderPlanet#getSkyRenderer",
            at = "return super.getSkyRenderer();", replacedBy = "return null;",
            fails = "the provider chooses its own sky", on = "2026-12-08")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "WorldProviderSpaceSlot#getSkyRenderer",
            at = "return boundarySky;", replacedBy = "return null;",
            fails = "the provider chooses its own sky", on = "2026-12-08")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "WorldProviderAsteroid#getSkyRenderer",
            at = "return skyRender == null ? skyRender = new RenderAsteroidSky() : skyRender;", replacedBy = "return null;",
            fails = "the provider chooses its own sky", on = "2026-12-08")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "WorldProviderSpace#getSkyRenderer",
            at = "return (skyRender == null || !(skyRender instanceof RenderSpaceSky)) ? skyRender = new RenderSpaceSky() : skyRender;",
            replacedBy = "return null;",
            fails = "the provider chooses its own sky", on = "2026-12-08")
    @org.junit.Test
    public void overworldOverrideLeavesEveryOtherSkyWithItsProvider() throws Exception {
        int planet = 9831, asteroid = 9832;
        GameDirSeed definitions = new GameDirSeed().planetDefs(
                "<galaxy><galaxyGen procedural=\"false\"/><star name=\"Sky owners\" temp=\"100\" size=\"1\" numPlanets=\"0\" numGasGiants=\"0\">"
                + "<planet name=\"Terrain owner\" DIMID=\"9831\"><mass>1</mass><radius>1</radius><orbitalDistance>100</orbitalDistance><genType>0</genType></planet>"
                + "<planet name=\"Asteroid owner\" DIMID=\"9832\"><mass>1</mass><radius>1</radius><orbitalDistance>150</orbitalDistance><genType>2</genType></planet>"
                + "</star></galaxy>", getClass());
        try (com.github.stannismod.forge.testing.server.RealDedicatedServerHarness server =
                     com.github.stannismod.forge.testing.server.RealDedicatedServerHarness.startWith(harnessBoot(),
                             com.github.stannismod.forge.testing.server.ServerRoot.fresh("forge-sky-owners-").seed(definitions), true)) {
            com.github.stannismod.forge.testing.server.TestClient commands = server.client();
            arranged(commands, "stellurgytest space entry-setup 2");
            dev.stannismod.stellurgy.test.Reply occupied = arranged(commands, "stellurgytest space occupy 0 0 0");
            int slot = occupied.integer("slotDim");
            int stationId = arranged(commands, "stellurgytest station create 0").integer("id");
            for (boolean enabled : new boolean[]{true, false}) {
                GameDirSeed settings = new GameDirSeed()
                        .config("Client", "B:overworldSkyOverride", enabled, getClass())
                        .config("Client", "B:planetSkyOverride", true, getClass())
                        .config("Client", "B:stationSkyOverride", true, getClass());
                try (com.github.stannismod.forge.testing.client.RealClientHarness client =
                             com.github.stannismod.forge.testing.client.RealClientHarness.startWithFiles(harnessBoot(), server, true, settings)) {
                    com.github.stannismod.forge.testing.client.ClientBot bot = client.bot();
                    dev.stannismod.stellurgy.test.Events events = ClientEvents.of(bot,
                            dev.stannismod.stellurgy.test.GameTicks.serverAndClient(commands,
                                    dev.stannismod.stellurgy.test.GameTicks.server(), bot::waitTicks),
                            new dev.stannismod.stellurgy.test.EvictionReports());
                    commands.arrange("gamemode spectator ForgeTestClient");
                    commands.arrange("op ForgeTestClient");
                    bot.setRenderDistance(4); // RenderGlobal admits the sky at four chunks (1.12.2 EntityRenderer).
                    long left = events.mark();
                    bot.disconnect();
                    events.awaitField(left, "client_connection_closed", "worldAbsent", true, "the previous world is unloaded", 200);
                    String recorder = "dev.stannismod.stellurgy.test.trace.SkyOwnerWindow";
                    int handle = Integer.parseInt(bot.invokeStaticInt(recorder, "open").get("returned").getAsString());
                    try {
                        long joined = events.mark();
                        bot.connect();
                        bot.waitForWorld();
                        assertSkyOwnership(events, joined, handle, 0, enabled, "WorldProviderSurface", enabled ? "RenderPlanetarySky" : "none");
                        int[] dimensions = {-1, 1, planet, asteroid, -2, slot};
                        String[] providers = {"WorldProviderHell", "WorldProviderEnd", "WorldProviderPlanet", "WorldProviderAsteroid", "WorldProviderSpace", "WorldProviderSpaceSlot"};
                        String[] renderers = {"none", "none", "RenderPlanetarySky", "RenderAsteroidSky", "RenderSpaceSky", "BoundarySky"};
                        for (int index = 0; index < dimensions.length; index++) {
                            int dimension = dimensions[index];
                            long entered = events.mark();
                            if (dimension == -2) bot.sendChat("/stellurgy goto station " + stationId);
                            else arranged(commands, "stellurgytest tp " + dimension + " ForgeTestClient");
                            ClientEvents.awaitDim(events, entered, dimension, "the native world transfer completes", 200);
                            assertSkyOwnership(events, entered, handle, dimension, enabled, providers[index], renderers[index]);
                        }
                    } finally { bot.invokeStaticInt(recorder, "close", handle); }
                    arranged(commands, "stellurgytest tp 0 ForgeTestClient");
                }
            }
        }
    }

    /** Reads a complete listener invocation and a completed native sky pass for the same newly loaded world. */
    private void assertSkyOwnership(dev.stannismod.stellurgy.test.Events events, long mark, int handle,
            int dimension, boolean enabled, String provider, String renderer) throws Exception {
        dev.stannismod.stellurgy.test.Reply load = dev.stannismod.stellurgy.test.Reply.of(events.awaitRecordWithFields(
                mark, "sky_owner_load", "the real world-load listener completes", 200, "handle", String.valueOf(handle), "dim", String.valueOf(dimension)));
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the seeded flag and native provider are visible: " + load.raw(),
                load.bool("configured") == enabled && provider.equals(load.text("provider")) && "none".equals(load.text("before")));
        com.google.gson.JsonObject expectedLoad = new com.google.gson.JsonObject();
        expectedLoad.addProperty("writes", dimension == 0 && enabled ? 1 : 0);
        expectedLoad.addProperty("after", dimension == 0 && enabled ? "RenderPlanetarySky" : "none");
        com.google.gson.JsonObject actualLoad = new com.google.gson.JsonObject();
        actualLoad.addProperty("writes", load.integer("writes"));
        actualLoad.addProperty("after", load.text("after"));
        org.junit.Assert.assertEquals("the overworld flag writes only the overworld sky: " + load.raw(), expectedLoad, actualLoad);
        dev.stannismod.stellurgy.test.Reply draw = dev.stannismod.stellurgy.test.Reply.of(events.awaitRecordWithFields(
                mark, "sky_owner_draw", "a native sky pass completes even without a custom renderer", 200,
                "handle", String.valueOf(handle), "dim", String.valueOf(dimension)));
        com.google.gson.JsonObject expectedDraw = new com.google.gson.JsonObject();
        expectedDraw.addProperty("selected", renderer);
        expectedDraw.addProperty("invoked", renderer);
        expectedDraw.addProperty("sameInstance", true);
        com.google.gson.JsonObject actualDraw = new com.google.gson.JsonObject();
        actualDraw.addProperty("selected", draw.text("selected"));
        actualDraw.addProperty("invoked", draw.text("invoked"));
        actualDraw.addProperty("sameInstance", draw.bool("sameInstance"));
        org.junit.Assert.assertEquals("the provider chooses its own sky: " + draw.raw(), expectedDraw, actualDraw);
        System.out.println("SKY ownership " + load.raw() + " DRAW " + draw.raw());
    }

    @dev.stannismod.stellurgy.test.contract.Pins("CON-C14-17")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "SkyLabels#enabled",
            at = "(cfg == null || cfg.skyBodyLabels) && toggleOf(world).enabled",
            replacedBy = "(cfg == null || cfg.skyBodyLabels)",
            fails = "each console-off frame must submit no label text", on = "2026-12-07")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "SkyLabels#enabled",
            at = "(cfg == null || cfg.skyBodyLabels) && toggleOf(world).enabled", replacedBy = "toggleOf(world).enabled",
            fails = "an enabled console follows the startup label flag", on = "2026-12-07")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "SkyLabels#enabled",
            at = "(cfg == null || cfg.skyBodyLabels) && toggleOf(world).enabled", replacedBy = "Boolean.FALSE",
            fails = "an enabled console follows the startup label flag", on = "2026-12-07")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "SkyLabels.ConsoleToggle#enabled",
            at = "true", replacedBy = "false",
            fails = "each fresh client world follows its startup flag", on = "2026-12-07")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "TileNavigationComputer#skyLabels",
            at = "true", replacedBy = "false",
            fails = "a new console starts with labels enabled", on = "2026-12-07")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "TileNavigationComputer#useNetworkData",
            at = "skyLabels = !skyLabels;", replacedBy = "skyLabels = true;",
            fails = "the native console press disables its label preference", on = "2026-12-07")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "TileNavigationComputer#useNetworkData",
            at = "skyLabels = !skyLabels;", replacedBy = "skyLabels = false;",
            fails = "the second native console press enables its preference", on = "2026-12-07")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "TileNavigationComputer#readFromNBT",
            at = "skyLabels = !nbt.hasKey(NBT_SKY_LABELS) || nbt.getBoolean(NBT_SKY_LABELS);",
            replacedBy = "if (world != null) skyLabels = !nbt.hasKey(NBT_SKY_LABELS) || nbt.getBoolean(NBT_SKY_LABELS);",
            fails = "the disabled preference survives native chunk save and reload", on = "2026-12-07")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "TileNavigationComputer#readFromNBT",
            at = "dev.stannismod.stellurgy.client.render.planet.SkyLabels.setConsoleEnabled(world, skyLabels);", replacedBy = "",
            fails = "each console-off frame must submit no label text", on = "2026-12-07")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "TileNavigationComputer#writeToNBT",
            at = "nbt.setBoolean(NBT_SKY_LABELS, skyLabels);", replacedBy = "nbt.setBoolean(NBT_SKY_LABELS, true);",
            fails = "the console packet encodes the owner's actual label choice", on = "2026-12-07")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "BoundarySky#drawBody",
            at = "labels && drawLabel(body, (float) (centre * Math.tan(angle)), scale, len)",
            replacedBy = "drawLabel(body, (float) (centre * Math.tan(angle)), scale, len)",
            fails = "each console-off frame must submit no label text", on = "2026-12-17")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "BoundarySky#drawLabel",
            at = "nameOf(body)", replacedBy = "\"wrong body\"",
            fails = "the submitted label names the body and gives its range to the shell in metres", on = "2026-12-07")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "BoundarySky#drawLabel",
            at = "distance, body.boundaryRadius", replacedBy = "distance, 0L",
            fails = "the submitted label names the body and gives its range to the shell in metres", on = "2026-12-07")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "BoundarySky#drawLabel",
            at = "ApparentSize.formatChartDistance(", replacedBy = "ApparentSize.formatDistance(",
            fails = "the submitted label names the body and gives its range to the shell in metres", on = "2026-12-07")
    @org.junit.Test
    public void labelsRespectBothStartupConfigurationsTheConsoleAndItsSavedChoice() throws Exception {
        String bodyName = "Named sky target";
        GameDirSeed serverFiles = new GameDirSeed().planetDefs("<galaxy><star name=\"Label star\" temp=\"100\" size=\"1\" numPlanets=\"0\" numGasGiants=\"0\">"
                + "<planet name=\"" + bodyName + "\" DIMID=\"0\"><mass>1</mass><radius>1</radius><orbitalDistance>100</orbitalDistance>"
                + "<atmosphere><gas name=\"nitrogen\" ppm=\"790000\"/><gas name=\"oxygen\" ppm=\"210000\"/></atmosphere>"
                + "</planet></star></galaxy>", getClass());
        try (com.github.stannismod.forge.testing.server.RealDedicatedServerHarness server =
                     com.github.stannismod.forge.testing.server.RealDedicatedServerHarness.startWith(harnessBoot(),
                             com.github.stannismod.forge.testing.server.ServerRoot.fresh("forge-sky-labels-").seed(serverFiles), true)) {
            com.github.stannismod.forge.testing.server.TestClient commands = server.client();
            arranged(commands, "stellurgytest space entry-setup 2");
            for (boolean configured : new boolean[]{true, false}) {
                int cellY = emptyCellY(commands);
                String cell = "0 " + cellY + " 0";
                dev.stannismod.stellurgy.universe.SystemBody body = dev.stannismod.stellurgy.universe.SystemBody.fixedAt(
                        dev.stannismod.stellurgy.space.GalacticCoord.ofSectorLocal(0, cellY, 0, 0, 0, 0),
                        dev.stannismod.stellurgy.universe.SystemBodyKind.MOON, 0, 0).withRadius(1D);
                long bodyX = dev.stannismod.stellurgy.space.DescentShell.radiusAround(body) + 40L;
                arranged(commands, "stellurgytest space add-poi " + cell + " " + bodyX + " 0 0 MOON 0 0 1");
                dev.stannismod.stellurgy.test.Reply settled = arranged(commands,
                        "stellurgytest space ledger-settle " + cell + " 0");
                int dim = settled.integer("slotDim");
                String console = dim + " 0 65 0";
                GameDirSeed files = new GameDirSeed().config("Client", "B:skyBodyLabels", configured, getClass());
                Throwable primaryFailure = null;
                System.out.println("SKY startup configured=" + configured + " dim=" + dim);
                try (com.github.stannismod.forge.testing.client.RealClientHarness client =
                             com.github.stannismod.forge.testing.client.RealClientHarness.startWithFiles(
                                     harnessBoot(), server, true, files)) {
                    com.github.stannismod.forge.testing.client.ClientBot bot = client.bot();
                    dev.stannismod.stellurgy.test.Events events = ClientEvents.of(bot,
                            dev.stannismod.stellurgy.test.GameTicks.serverAndClient(commands,
                                    dev.stannismod.stellurgy.test.GameTicks.server(), bot::waitWorldTicks),
                            new dev.stannismod.stellurgy.test.EvictionReports());
                    commands.arrange("gamemode creative ForgeTestClient");
                    arranged(commands, "stellurgytest place " + dim + " 0 64 2 minecraft:stone");
                    bot.setRenderDistance(8);
                    long mark = events.mark();
                    arranged(commands, "stellurgytest space enter ForgeTestClient " + dim + " 0.5 65 2.5");
                    ClientEvents.awaitPlacedNear(events, mark, 0.5D, 2.5D, "the camera enters the owned slot", 200);
                    events.awaitRecordWithFields(mark, "sky_frame_drawn", "the native sky attempts the fed body", 400,
                            "dim", String.valueOf(dim), "bodies", "1");
                    dev.stannismod.stellurgy.test.Reply baseline = frame(bot, events, dim);
                    String expectedText = null;
                    com.google.gson.JsonArray baselineTexts = new com.google.gson.JsonParser().parse(baseline.object("details"))
                            .getAsJsonObject().getAsJsonArray("labelTexts");
                    if (configured) {
                        dev.stannismod.stellurgy.test.Reply received = dev.stannismod.stellurgy.test.Reply.of(
                                events.awaitRecordWithFields(mark, "system_bodies_received", "the native body payload reaches this client", 200,
                                        "bodies", "1"));
                        dev.stannismod.stellurgy.test.Reply fed = dev.stannismod.stellurgy.test.Reply.of(
                                received.object("bodyPayload")).elements(String.valueOf(dim))[0];
                        double x = fed.number("localX"), y = fed.number("localY"), z = fed.number("localZ");
                        double range = Math.max(0D, Math.sqrt(x * x + y * y + z * z) - fed.longInteger("boundaryRadius"));
                        expectedText = bodyName + "  " + dev.stannismod.stellurgy.client.render.planet.ApparentSize.formatDistance(
                                range * dev.stannismod.stellurgy.util.AstronomicalBodyHelper.METRES_PER_CHART_BLOCK);
                    }

                    mark = events.mark();
                    arranged(commands, "stellurgytest place " + console + " stellurgy:navigationComputer");
                    events.awaitRecordWithFields(mark, "nav_labels_sync_returned", "the new console reaches the client", 200,
                            "dim", String.valueOf(dim), "pos", "0,65,0");
                    org.junit.Assert.assertTrue("a new console starts with labels enabled",
                            console(commands, console).bool("enabled"));
                    ClientGuiTestSupport.openGuiByRightClick(bot, events, 0, 65, 0);
                    dev.stannismod.stellurgy.test.Reply off = toggle(commands, bot, events, dim);
                    org.junit.Assert.assertFalse("the native console press disables its label preference", off.bool("labelsEnabled"));
                    dev.stannismod.stellurgy.test.Reply offFrame = frame(bot, events, dim);
                    bot.pressScreenKey(org.lwjgl.input.Keyboard.KEY_ESCAPE);

                    mark = events.mark();
                    arranged(commands, "stellurgytest space enter ForgeTestClient 0 0.5 80 0.5");
                    ClientEvents.awaitPlacedNear(events, mark, 0.5D, 0.5D, "the camera leaves before native chunk unload", 200);
                    String drop = "stellurgytest vulpes chunk-drop " + dim + " 0 0";
                    dev.stannismod.stellurgy.test.Reply unloaded = dev.stannismod.stellurgy.test.Reply.of(drop,
                            String.join("\n", commands.arrange(drop))).requireOk();
                    System.out.println("SKY console chunk drop " + unloaded.raw());
                    dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the console chunk actually unloaded: " + unloaded.raw(),
                            unloaded.bool("dropped"));
                    dev.stannismod.stellurgy.test.Events loads = new dev.stannismod.stellurgy.test.Events(
                            command -> String.join("\n", commands.read(command)),
                            dev.stannismod.stellurgy.test.GameTicks.serverAndClient(commands,
                                    dev.stannismod.stellurgy.test.GameTicks.server(), bot::waitWorldTicks),
                            new dev.stannismod.stellurgy.test.EvictionReports());
                    long loadedMark = loads.mark();
                    arranged(commands, "stellurgytest chunk forceload " + dim + " 0 0");
                    dev.stannismod.stellurgy.test.Reply reloaded = console(commands, console);
                    dev.stannismod.stellurgy.test.Reply loaded = dev.stannismod.stellurgy.test.Reply.of(loads.awaitRecordWithFields(
                            loadedMark, "nav_labels_nbt_loaded", "the actual console NBT reader returns after native reload", 200,
                            "dim", String.valueOf(dim), "pos", "0,65,0"));
                    System.out.println("SKY console loaded " + loaded.raw());
                    org.junit.Assert.assertTrue("the disabled preference survives native chunk save and reload",
                            !reloaded.bool("enabled") && !reloaded.bool("persisted"));
                    mark = events.mark();
                    arranged(commands, "stellurgytest space enter ForgeTestClient " + dim + " 0.5 65 2.5");
                    events.awaitRecordWithFields(mark, "nav_labels_sync_returned", "the reloaded console reaches the new client world", 200,
                            "dim", String.valueOf(dim), "pos", "0,65,0");
                    dev.stannismod.stellurgy.test.Reply reloadedFrame = frame(bot, events, dim);
                    org.junit.Assert.assertTrue("each console-off frame must submit no label text",
                            offFrame.integer("labels") == 0 && reloadedFrame.integer("labels") == 0
                            && dev.stannismod.stellurgy.test.Reply.of(offFrame.object("details")).arrayLength("labelTexts") == 0
                            && dev.stannismod.stellurgy.test.Reply.of(reloadedFrame.object("details")).arrayLength("labelTexts") == 0);
                    ClientGuiTestSupport.openGuiByRightClick(bot, events, 0, 65, 0);
                    dev.stannismod.stellurgy.test.Reply on = toggle(commands, bot, events, dim);
                    org.junit.Assert.assertTrue("the second native console press enables its preference", on.bool("labelsEnabled"));
                    org.junit.Assert.assertEquals("an enabled console follows the startup label flag",
                            configured ? 1 : 0, frame(bot, events, dim).integer("labels"));
                    toggle(commands, bot, events, dim);
                    bot.pressScreenKey(org.lwjgl.input.Keyboard.KEY_ESCAPE);
                    mark = events.mark();
                    arranged(commands, "stellurgytest space enter ForgeTestClient 0 0.5 80 0.5");
                    ClientEvents.awaitPlacedNear(events, mark, 0.5D, 0.5D, "the camera leaves the world that held the disabled toggle", 200);
                    arranged(commands, "stellurgytest place " + console + " minecraft:air");
                    mark = events.mark();
                    arranged(commands, "stellurgytest space enter ForgeTestClient " + dim + " 0.5 65 2.5");
                    events.awaitRecordWithFields(mark, "sky_frame_drawn", "the new console-free client world draws the body", 400,
                            "dim", String.valueOf(dim), "bodies", "1");
                    dev.stannismod.stellurgy.test.Reply fresh = frame(bot, events, dim);
                    org.junit.Assert.assertEquals("each fresh client world follows its startup flag and forgets the previous world's console choice",
                            java.util.Arrays.asList(configured ? 1 : 0, configured ? 1 : 0),
                            java.util.Arrays.asList(baseline.integer("labels"), fresh.integer("labels")));
                    if (configured) org.junit.Assert.assertTrue("the submitted label names the body and gives its range to the shell in metres",
                            baselineTexts.size() == 1 && expectedText.equals(baselineTexts.get(0).getAsString()));
                } catch (Exception | Error failure) {
                    primaryFailure = failure;
                    throw failure;
                } finally {
                    try {
                        arranged(commands, "stellurgytest place " + console + " minecraft:air");
                        arranged(commands, "stellurgytest place " + dim + " 0 64 2 minecraft:air");
                        arranged(commands, "stellurgytest sky-fixture clear-pois " + cell);
                        arranged(commands, "stellurgytest space ledger-forget " + settled.text("shipId"));
                        arranged(commands, "stellurgytest chunk release " + dim + " 0 0");
                    } catch (Exception | Error cleanupFailure) {
                        if (primaryFailure != null) primaryFailure.addSuppressed(cleanupFailure);
                        else throw cleanupFailure;
                    }
                }
            }
        }
    }

    private int emptyCellY(com.github.stannismod.forge.testing.server.TestClient commands) throws Exception {
        Integer selected = null;
        StringBuilder seen = new StringBuilder();
        // The native cell-info probe parses signed ints; all candidates stay representable by that reader.
        for (long candidate = 1L << 12; candidate <= Integer.MAX_VALUE; candidate *= 2L) {
            dev.stannismod.stellurgy.test.CellInfo cell = dev.stannismod.stellurgy.test.CellInfo.atSector(
                    command -> String.join("\n", commands.read(command)), 0, candidate, 0);
            seen.append(candidate).append(':').append(cell.systemBodyCount).append('/').append(cell.bodiesAtCount).append(' ');
            if (cell.systemBodyCount == 0 && cell.bodiesAtCount == 0 && selected == null) selected = (int) candidate;
        }
        System.out.println("SKY fixture cell candidates " + seen);
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("an owned empty cell exists: " + seen, selected != null);
        return selected;
    }

    private dev.stannismod.stellurgy.test.Reply toggle(com.github.stannismod.forge.testing.server.TestClient commands,
            com.github.stannismod.forge.testing.client.ClientBot bot, dev.stannismod.stellurgy.test.Events events, int dim) throws Exception {
        dev.stannismod.stellurgy.test.Events serverEvents = new dev.stannismod.stellurgy.test.Events(
                command -> String.join("\n", commands.read(command)),
                dev.stannismod.stellurgy.test.GameTicks.serverAndClient(commands,
                        dev.stannismod.stellurgy.test.GameTicks.server(), bot::waitWorldTicks),
                new dev.stannismod.stellurgy.test.EvictionReports());
        long serverMark = serverEvents.mark(), clientMark = events.mark();
        // Widget tag 6 is sky_labels on GuiNavigationComputer; it sends wire packet id 7 (NET_SKY_LABELS).
        bot.input().clickButtonAt(6);
        dev.stannismod.stellurgy.test.Reply returned = dev.stannismod.stellurgy.test.Reply.of(serverEvents.awaitRecordWithFields(
                serverMark, "nav_packet_returned", "the native label command returns on the server", 200,
                "dim", String.valueOf(dim), "pos", "0,65,0", "id", "7"));
        dev.stannismod.stellurgy.test.Reply sent = dev.stannismod.stellurgy.test.Reply.of(serverEvents.awaitRecordWithFields(
                serverMark, "nav_labels_packet_encoded", "the console's native update packet is encoded", 200,
                "dim", String.valueOf(dim), "pos", "0,65,0", "labelsEnabled", String.valueOf(returned.bool("labelsEnabled"))));
        dev.stannismod.stellurgy.test.Reply applied = dev.stannismod.stellurgy.test.Reply.of(events.awaitRecordWithFields(
                clientMark, "nav_labels_sync_returned", "the console flag actually sent reaches the client", 200,
                "dim", String.valueOf(dim), "pos", "0,65,0", "receivedFlag", String.valueOf(sent.bool("receivedFlag"))));
        org.junit.Assert.assertTrue("the console packet encodes the owner's actual label choice",
                sent.bool("hasFlag") && sent.bool("receivedFlag") == sent.bool("labelsEnabled"));
        System.out.println("SKY console command sent=" + sent.raw() + " applied=" + applied.raw());
        return applied;
    }

    private dev.stannismod.stellurgy.test.Reply frame(com.github.stannismod.forge.testing.client.ClientBot bot,
            dev.stannismod.stellurgy.test.Events events, int dim) throws Exception {
        String instrument = dev.stannismod.stellurgy.test.trace.SkyFrameWindow.class.getName();
        long mark = events.mark();
        int handle = Integer.parseInt(bot.invokeStaticInt(instrument, "open", dim).get("returned").getAsString());
        try {
            dev.stannismod.stellurgy.test.Reply frame = dev.stannismod.stellurgy.test.Reply.of(events.awaitRecordWithFields(
                    mark, "sky_frame_sample", "the next completed native sky frame", 200, "handle", String.valueOf(handle)));
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged(
                    "the sampled sky contains the fixture body whose labels are compared: " + frame.raw(), frame.integer("bodies") == 1);
            System.out.println("SKY label frame " + frame.raw());
            return frame;
        } finally { bot.invokeStaticInt(instrument, "close", handle); }
    }

    private dev.stannismod.stellurgy.test.Reply arranged(com.github.stannismod.forge.testing.server.TestClient commands,
                                                       String command) throws Exception {
        return dev.stannismod.stellurgy.test.Reply.of(command, String.join("\n", commands.arrange(command))).requireOk();
    }

    private dev.stannismod.stellurgy.test.Reply console(com.github.stannismod.forge.testing.server.TestClient commands,
                                                      String where) throws Exception {
        String command = "stellurgytest sky-fixture console " + where;
        return dev.stannismod.stellurgy.test.Reply.of(command, String.join("\n", commands.read(command))).requireOk();
    }
}
