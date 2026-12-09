package dev.stannismod.stellurgy.test.server;

// migrated to AbstractSharedServerTest

import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import org.junit.Test;

import static org.junit.Assert.assertTrue;

/**
 * commands smoke.
 *
 * Asserts that both {@code /stellurgytest} (test-only) and Stellurgy's primary command
 * ({@code stellurgy}/{@code advrocketry}/{@code ar}) are registered on a
 * fresh server.
 */
public class CommandsSmokeTest extends AbstractSharedServerTest {

    /** The authored air's diluent share: three parts nitrogen to one part oxygen. Count in mix parts.
     * Source: the density scenario's own authoring (its add-gas commands). */
    private static final int MIX_DILUENT_PARTS = 3;

    /** How many gas kinds the authored air holds: the diluent and the oxidiser. Count in gas kinds.
     * Source: the same authoring (two add-gas commands). */
    private static final int AUTHORED_GAS_KINDS = 2;

    /** What the planet info's atmosphereDensity field reads for one full atmosphere of air: the field
     * is in hundredths of an atmosphere, so a mix totalling AirState.ONE_ATM of gas reads back as
     * this. Unit: centi-atm. Source: the read's own scale, pinned by the density scenario. */
    private static final int FULL_AIR_CENTI_ATM = 100;

    @Pins("INV-CMD-04")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "PlanetGetCommand#execute",
            at = "? props.hasOxygen() : props.getAtmosphereDensity();", replacedBy = "? props.hasOxygen() : 0;",
            fails = "the atmosphere getter reads the rescaled air", on = "2026-11-27")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "PlanetSetCommand#execute",
            at = "props.setAtmosphereDensity(atmosphereDensity);", replacedBy = "",
            fails = "the density command rescales the actual gas inventory", on = "2026-11-27")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "DimensionProperties#setAtmosphereDensity",
            at = "Math.round(entry.getValue() * ((double) target / total))",
            replacedBy = "Math.round((double) target / air.composition().size())",
            fails = "the density command rescales the actual gas inventory", on = "2026-11-27")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "PlanetSetCommand#execute",
            at = "throw new CommandException(e.getMessage());", replacedBy = "return;",
            fails = "thickening vacuum reports the specific no-gas refusal", on = "2026-11-27")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "PlanetSetCommand#execute",
            at = "propSetter.invoke(props, propValue);", replacedBy = "",
            fails = "ordinary scalar properties are written by the registered command", on = "2026-11-27")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "PlanetSetCommand#execute",
            at = "propSetter.invoke(props, ArrayUtils.toPrimitive(propValues));", replacedBy = "",
            fails = "ordinary array properties are written by the registered command", on = "2026-11-27")
    @Test
    public void densityCommandsScaleGasRefuseVacuumAndKeepOrdinaryPropertyWrites() throws Exception {
        String name = "CommandAirInventory";
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the disposable body's name is unused",
                read("stellurgytest planet named " + name).intArray("dims").length == 0);
        Reply created = invokeAsLevelFour("ar planet generate 0 " + name);
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the real generator accepted the disposable body", created.integer("result") == 1);
        int[] bodies = read("stellurgytest planet named " + name).intArray("dims");
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the generated body has one identity", bodies.length == 1);
        int dim = bodies[0];
        try {
            // The test owns this new body; its derived air is deliberately replaced with a measured
            // 3:1 mix. ONE_ATM is the composition's native pressure unit, not the command's centi-atm.
            arrange("stellurgytest atmosphere set-density " + dim + " 0").requireOk("prepare an empty gas inventory independently of the command under test");
            long quarter = dev.stannismod.stellurgy.atmosphere.AirState.ONE_ATM / 4;
            arrange("stellurgytest planet add-gas " + dim + " nitrogen " + (MIX_DILUENT_PARTS * quarter)).requireOk("author the diluent portion");
            arrange("stellurgytest planet add-gas " + dim + " oxygen " + quarter).requireOk("author the oxidiser portion");
            Reply original = read("stellurgytest planet info " + dim);
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the arranged air is exactly the declared mixture",
                    Reply.of(original.object("gases")).longInteger("nitrogen") == MIX_DILUENT_PARTS * quarter
                            && Reply.of(original.object("gases")).longInteger("oxygen") == quarter
                            && original.objectKeys("gases").length == AUTHORED_GAS_KINDS
                            && original.integer("atmosphereDensity") == FULL_AIR_CENTI_ATM);
            Reply scaled = invokeAsLevelFour("ar planet set " + dim + " atmosphereDensity 40");
            Reply after = read("stellurgytest planet info " + dim);
            org.junit.Assert.assertEquals("the density command rescales the actual gas inventory",
                    "1|[commands.stellurgy.planet.set.success]|40|" + (MIX_DILUENT_PARTS * quarter * 2 / 5) + "|" + (quarter * 2 / 5) + "|2",
                    commandOutcome(scaled) + "|" + after.integer("atmosphereDensity") + "|"
                            + Reply.of(after.object("gases")).longInteger("nitrogen") + "|"
                            + Reply.of(after.object("gases")).longInteger("oxygen") + "|" + after.objectKeys("gases").length);
            org.junit.Assert.assertEquals("the atmosphere getter reads the rescaled air", "40",
                    adminPropertyValue(invokeAsLevelFour("ar planet get " + dim + " atmosphereDensity")));
            arrange("stellurgytest atmosphere set-density " + dim + " 0").requireOk("prepare the airless command target");
            Reply refused = invokeAsLevelFour("ar planet set " + dim + " atmosphereDensity 40");
            Reply vacuum = read("stellurgytest planet info " + dim);
            org.junit.Assert.assertEquals("thickening vacuum reports the specific no-gas refusal",
                    "0|[dimension " + dim + " holds no gas to thicken to 40; add a named gas instead]|0|0",
                    commandOutcome(refused) + "|" + vacuum.integer("atmosphereDensity") + "|" + vacuum.objectKeys("gases").length);
            String oldName = adminPropertyValue(invokeAsLevelFour("ar planet get " + dim + " name"));
            String renamed = oldName + "Edited";
            Reply scalar = invokeAsLevelFour("ar planet set " + dim + " name " + renamed);
            org.junit.Assert.assertEquals("ordinary scalar properties are written by the registered command",
                    "1|[commands.stellurgy.planet.set.success]|" + renamed,
                    commandOutcome(scalar) + "|" + read("stellurgytest planet info " + dim).text("name"));
            Reply array = invokeAsLevelFour("ar planet set " + dim + " skyColor 0.125 0.375 0.625");
            org.junit.Assert.assertEquals("ordinary array properties are written by the registered command",
                    "1|[commands.stellurgy.planet.set.success]|[0.125, 0.375, 0.625]",
                    commandOutcome(array) + "|" + adminPropertyValue(invokeAsLevelFour("ar planet get " + dim + " skyColor")));
        } finally {
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("delete the disposable command target",
                    invokeAsLevelFour("ar planet delete " + dim).integer("result") == 1);
        }
    }

    private String adminPropertyValue(Reply reply) {
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the registered property getter succeeded", reply.integer("result") == 1);
        return new com.google.gson.JsonParser().parse(reply.raw()).getAsJsonObject()
                .getAsJsonArray("messages").get(0).getAsJsonObject().getAsJsonArray("with").get(1).getAsString();
    }

    @Pins("INV-CMD-07")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "Stellurgy#serverStarting",
            at = "event.registerServerCommand(new StellurgyCommandRoot());", replacedBy = "",
            verdict = "the admin root is registered on the server", fails = "the ar alias is registered by the actual server dispatcher", on = "2026-11-27")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "StellurgyCommandRoot#getAliases",
            at = "return aliases;", replacedBy = "return java.util.Collections.emptyList();",
            verdict = "the ar alias survives registration", fails = "the ar alias is registered by the actual server dispatcher", on = "2026-11-27")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "StellurgyCommandRoot#getUsage",
            at = "return \"/stellurgy [subcommand]\";", replacedBy = "return \"/stellurgy\";",
            verdict = "the root supplies usable help", fails = "the registered ar command still supplies usable help", on = "2026-11-27")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "PlanetGetCommand#execute",
            at = "if (args.length == 0)", replacedBy = "if (Boolean.FALSE)", verdict = "missing planet-get arguments produce usage",
            fails = "a malformed admin invocation reports its diagnostic without an internal exception", on = "2026-11-27")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "PlanetSetCommand#execute",
            at = "if (args.length == 0)", replacedBy = "if (Boolean.FALSE)", verdict = "missing planet-set arguments produce usage",
            fails = "a malformed admin invocation reports its diagnostic without an internal exception", on = "2026-11-27")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "StarGetCommand#execute",
            at = "if (args.length != 2)", replacedBy = "if (Boolean.FALSE)", verdict = "missing star-get arguments produce usage",
            fails = "a malformed admin invocation reports its diagnostic without an internal exception", on = "2026-11-27")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "StarSetCommand#execute",
            at = "if (args.length == 0 || args.length >= 4)", replacedBy = "if (Boolean.FALSE)", verdict = "missing star-set arguments produce usage",
            fails = "a malformed admin invocation reports its diagnostic without an internal exception", on = "2026-11-27")
    @Test
    public void registeredArHelpSurvivesMalformedPlanetAndStarInvocations() throws Exception {
        Reply registry = read("stellurgytest commands inspect").requireOk("the live command registry");
        com.google.gson.JsonObject registrations = new com.google.gson.JsonParser().parse(registry.raw()).getAsJsonObject().getAsJsonObject("registrations");
        assertTrue("the ar alias is registered by the actual server dispatcher", registrations.has("ar"));
        requireAdminHelp();
        String[] malformed = {"ar planet get", "ar planet set", "ar star get", "ar star set", "ar nonexistent-subcommand"};
        int completed = 0;
        for (String command : malformed) {
            Reply reply = invokeAsLevelFour(command);
            String expected = command.equals("ar nonexistent-subcommand")
                    ? "commands.tree_base.invalid_cmd.list_subcommands" : "commands.generic.usage";
            org.junit.Assert.assertEquals("a malformed admin invocation reports its diagnostic without an internal exception",
                    "0|[" + expected + "]", commandOutcome(reply));
            requireAdminHelp();
            completed++;
        }
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("all declared malformed forms completed", completed == malformed.length);
    }

    @Pins("INV-CMD-08")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "PlanetGetCommand#execute",
            at = "if (!DimensionManager.getInstance().isDimensionCreated(dimId))", replacedBy = "if (Boolean.FALSE)",
            verdict = "unknown planet reads refuse instead of reading Earth", fails = "unknown planet and star targets receive a typed invalid-target refusal", on = "2026-11-27")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "PlanetSetCommand#execute",
            at = "if (!DimensionManager.getInstance().isDimensionCreated(dimId))", replacedBy = "if (Boolean.FALSE)",
            verdict = "unknown planet writes refuse instead of editing Earth", fails = "unknown planet and star targets receive a typed invalid-target refusal", on = "2026-11-27")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "StarGetCommand#execute", at = "if (star == null)", replacedBy = "if (Boolean.FALSE)",
            verdict = "unknown stars refuse a read", fails = "unknown planet and star targets receive a typed invalid-target refusal", on = "2026-11-27")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "StarSetCommand#execute", at = "if (star == null)", replacedBy = "if (Boolean.FALSE)",
            verdict = "unknown stars refuse an edit", fails = "unknown planet and star targets receive a typed invalid-target refusal", on = "2026-11-27")
    @Test
    public void planetAndStarCommandsRefuseTargetsAbsentFromTheirRegistries() throws Exception {
        Reply registry = read("stellurgytest commands inspect").requireOk("actual body and star ids");
        int missing = Integer.MAX_VALUE;
        boolean present = false;
        for (int id : registry.intArray("bodyIds")) present |= id == missing;
        for (int id : registry.intArray("starIds")) present |= id == missing;
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the absent target is in neither registry", !present);
        Reply earth = invokeAsLevelFour("ar planet get 0 gravitationalMultiplier");
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("Earth's original gravity was actually read", earth.integer("result") == 1);
        String original = new com.google.gson.JsonParser().parse(earth.raw()).getAsJsonObject()
                .getAsJsonArray("messages").get(0).getAsJsonObject().getAsJsonArray("with").get(1).getAsString();
        try {
            String[] commands = {"ar planet get " + missing + " name", "ar planet set " + missing + " gravitationalMultiplier 0",
                    "ar star get temp " + missing, "ar star set temp " + missing + " 5000"};
            int completed = 0;
            for (String command : commands) {
                org.junit.Assert.assertEquals("unknown planet and star targets receive a typed invalid-target refusal",
                        "0|[commands.stellurgy.invalid]", commandOutcome(invokeAsLevelFour(command)));
                completed++;
            }
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("all four target guards were exercised", completed == commands.length);
        } finally {
            // A broken missing-id guard resolves to Earth. Restore it even on that negative run.
            Reply restored = invokeAsLevelFour("ar planet set 0 gravitationalMultiplier " + original);
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("release the protected Earth property", restored.integer("result") == 1);
        }
    }

    @Pins("INV-CMD-08")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "PlanetGetCommand#execute",
            at = "DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dimId);",
            replacedBy = "DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dimId); net.minecraftforge.common.DimensionManager.initDimension(dimId);",
            verdict = "reading a registered body does not boot its world", fails = "admin metadata commands leave unloaded worlds unloaded", on = "2026-11-27")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "PlanetSetCommand#execute",
            at = "DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dimId);",
            replacedBy = "DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dimId); net.minecraftforge.common.DimensionManager.initDimension(dimId);",
            verdict = "editing a registered body does not boot its world", fails = "admin metadata commands leave unloaded worlds unloaded", on = "2026-11-27")
    @Test
    public void registeredPlanetAndStarMetadataCommandsDoNotInitializeWorlds() throws Exception {
        Reply registry = read("stellurgytest commands inspect").requireOk("the registered and loaded sets");
        int[] moon = read("stellurgytest planet named Luna").intArray("dims");
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the pack names one Luna", moon.length == 1);
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("Luna has a real Forge binding that a faulty command could initialize",
                dev.stannismod.stellurgy.test.DimList.from(command -> read(command).raw()).forgeHolds(moon[0]));
        dev.stannismod.stellurgy.test.Events events = new dev.stannismod.stellurgy.test.Events(command -> read(command).raw(),
                ticks -> dev.stannismod.stellurgy.test.GameTicks.advance(client(), dev.stannismod.stellurgy.test.GameTicks.server(), ticks), evictionReports());
        long mark = events.mark();
        Reply unload = arrange("stellurgytest dim unload " + moon[0]).requireOk("explicitly prepare a cold metadata target");
        try {
            // The producer always writes loaded on success (TestProbeCommand#handleDim, 2026-11-27):
            // false is an already-cold target, not a missing sample to retry.
            if (unload.bool("loaded")) {
                // Forge counts the configured queue delay once per server sweep, then unloads;
                // one more boundary lets the command reader observe that completed sweep.
                events.awaitField(mark, "world_unloaded", "dim", moon[0], "the requested target world was unloaded",
                        Math.addExact(unload.integer("queueDelayTicks"), 2));
            }
            java.util.function.Consumer<Reply> coldCommand = reply -> {
                boolean targetLoaded = false;
                for (int id : reply.intArray("loadedBefore")) targetLoaded |= id == moon[0];
                dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the target was cold exactly when the command began", !targetLoaded);
                assertWorldSetUnchanged(reply);
            };
            int[] stars = registry.intArray("starIds");
            java.util.Arrays.sort(stars);
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the universe has a star to query", stars.length > 0);
            Reply gravity = invokeAsLevelFour("ar planet get " + moon[0] + " gravitationalMultiplier");
            coldCommand.accept(gravity);
            String gravityValue = new com.google.gson.JsonParser().parse(gravity.raw()).getAsJsonObject()
                    .getAsJsonArray("messages").get(0).getAsJsonObject().getAsJsonArray("with").get(1).getAsString();
            coldCommand.accept(invokeAsLevelFour("ar planet set " + moon[0] + " gravitationalMultiplier " + gravityValue));
            Reply temperature = invokeAsLevelFour("ar star get temp " + stars[0]);
            coldCommand.accept(temperature);
            String temperatureValue = new com.google.gson.JsonParser().parse(temperature.raw()).getAsJsonObject()
                    .getAsJsonArray("messages").get(0).getAsJsonObject().getAsJsonArray("with").get(0).getAsString();
            coldCommand.accept(invokeAsLevelFour("ar star set temp " + stars[0] + " " + temperatureValue));
        } finally {
            // The producer always writes releasedKeepLoaded on success (TestProbeCommand#handleDim, 2026-11-27):
            // false means this request changed no hold; restoring one would invent ownership.
            if (unload.bool("releasedKeepLoaded")) {
                dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("restore the pre-existing load hold",
                        arrange("stellurgytest dim load " + moon[0]).bool("loaded"));
            }
        }
    }

    private Reply invokeAsLevelFour(String command) throws Exception {
        return act("stellurgytest commands invoke 4 " + command).requireOk("the registered server command ran with a captured sender");
    }

    private static java.util.List<String> commandMessageKeys(Reply reply) {
        java.util.List<String> keys = new java.util.ArrayList<>();
        for (String message : reply.objectArray("messages")) keys.add(Reply.of(message).text("translate"));
        return keys;
    }

    private static String commandOutcome(Reply reply) {
        return reply.integer("result") + "|" + commandMessageKeys(reply);
    }

    private void requireAdminHelp() throws Exception {
        Reply help = invokeAsLevelFour("ar help");
        assertTrue("the registered ar command still supplies usable help",
                help.integer("result") == 1 && commandMessageKeys(help).contains("/stellurgy [subcommand]"));
    }

    private static void assertWorldSetUnchanged(Reply reply) {
        java.util.Set<Integer> before = new java.util.TreeSet<>();
        java.util.Set<Integer> after = new java.util.TreeSet<>();
        for (int id : reply.intArray("loadedBefore")) before.add(id);
        for (int id : reply.intArray("loadedAfter")) after.add(id);
        org.junit.Assert.assertEquals("admin metadata commands leave unloaded worlds unloaded", before, after);
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the valid metadata command reached its successful leaf", reply.integer("result") == 1);
    }

    /** The array of registered command names this reply carries. */
    private static final String COMMANDS = "commands";

    /** Pins INV-CMD-07 (the primary command and its help survive registration). */
    @Pins("INV-CMD-07")
    @Test
    public void primaryCommandsAreRegistered() throws Exception {
        String joined = String.join("\n", client().read("stellurgytest commands list"));
        // MEMBERSHIP of a list of names, asked of the list. As substrings over the rendering
        // these were satisfied by a name appearing anywhere — including inside a LONGER command
        // name, which is how `"ar"` could have been answered by `"stellurgytest"` had the quotes ever
        // been dropped, and how `"stellurgytest"` is answered by any command whose own name contains it.
        Reply commands = Reply.of("stellurgytest commands list", joined);
        boolean hasStellurgy = commands.holdsText(COMMANDS, "stellurgy")
                || commands.holdsText(COMMANDS, "advrocketry")
                || commands.holdsText(COMMANDS, "ar");
        assertTrue("Stellurgy's primary command missing from command list: " + joined, hasStellurgy);
    }

    /** Pins INV-CMD-07 (the primary command and its help survive registration). */
    @Pins("INV-CMD-07")
    @Test
    public void stellurgyHelpCommandPrintsUsageWithoutCrash() throws Exception {
        // Stellurgy's primary command must surface usage text without crashing
        // the server. The StellurgyCommandRoot tree prints its usage line
        // "/stellurgy [subcommand]" rather than the old WorldCommand
        // "Subcommands:" header.
        String help = String.join("\n", client().read("stellurgy help"));
        assertTrue("Stellurgy help did not surface the command usage: " + help,
                help.contains("/stellurgy") && help.contains("[subcommand]"));
    }
}
