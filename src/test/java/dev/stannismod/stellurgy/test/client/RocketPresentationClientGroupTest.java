package dev.stannismod.stellurgy.test.client;

import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.RocketFixture;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.trace.RocketRenderArming;
import org.junit.Test;
import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Actual client rocket draws with scoped streaming/flight/attitude snapshots, never a renderer invoked by a probe. */
@org.junit.FixMethodOrder(org.junit.runners.MethodSorters.NAME_ASCENDING)
public class RocketPresentationClientGroupTest extends AbstractSharedClientTest {
    private static final int LINK_TICKS = 200;
    @Override protected String subsystem() { return "rocket-presentation"; }

    @Pins("INV-CLR-11")
    @RedWitness(member = "KeyBindings#onClientTick", at = "pilot.engineStartHoldTicks >= ENGINE_START_HOLD_TICKS && !pilot.engineStartSent",
            replacedBy = "pilot.engineStartHoldTicks >= ENGINE_START_HOLD_TICKS + 1 && !pilot.engineStartSent",
            fails = "a full hold must send exactly one start request", on = "2026-11-04")
    @RedWitness(member = "KeyBindings#onClientTick", at = "pilot.engineStartHoldTicks >= ENGINE_START_HOLD_TICKS && !pilot.engineStartSent",
            replacedBy = "pilot.engineStartHoldTicks >= ENGINE_START_HOLD_TICKS - 1 && !pilot.engineStartSent",
            fails = "the first engine-start request must be at the full hold boundary", on = "2026-11-04")
    @RedWitness(member = "KeyBindings#onClientTick", at = "pilot.engineStartHoldTicks >= ENGINE_START_HOLD_TICKS && !pilot.engineStartSent",
            replacedBy = "pilot.engineStartHoldTicks >= ENGINE_START_HOLD_TICKS",
            fails = "a full hold must send exactly one start request", on = "2026-11-04")
    @Test public void aFullUnbrokenHoldSendsOnceAndReleaseRearmsIt() throws Exception {
        int rocket = rocket();
        requireArranged("the start request must be rejected for lack of fuel so a second send cannot hide behind flight",
                dev.stannismod.stellurgy.test.RocketInfo.byId(c -> read(c).raw(), rocket).fuelAmountTotal() == 0);
        long boarded = clientEvents().mark();
        arrange("stellurgytest player mount-entity " + rocket);
        arrange("stellurgytest rocket set-flight-mode " + rocket + " FREE_FLIGHT");
        clientEvents().awaitMatching(boarded, "ff_hud", reply -> Events.records(reply).stream().anyMatch(r ->
                        Events.text(r, "text").contains("Free Flight Mode")), "the mounted pre-flight HUD",
                "the client must hold the dry free-flight rocket before pressing Space", LINK_TICKS);
        try (dev.stannismod.stellurgy.test.ConfigFlag fuelRequired = dev.stannismod.stellurgy.test.ConfigFlag.set(commands(), "rocketRequireFuel", true)) {
            holdOnce(rocket);
            holdOnce(rocket);
            assertTrue("the dry server rocket must remain out of flight",
                    !dev.stannismod.stellurgy.test.RocketInfo.byId(c -> read(c).raw(), rocket).inFlight);
        }
    }
    @dev.stannismod.stellurgy.test.contract.Wait(shape = dev.stannismod.stellurgy.test.contract.Wait.Shape.STIMULUS,
            at = "bot().waitWorldTicks(125);", why = "hold beyond two complete sixty-tick windows; the plateau count proves the continued hold was actually visited")
    private void holdOnce(int rocket) throws Exception {
        String windowClass = dev.stannismod.stellurgy.test.trace.EngineHoldWindow.class.getName();
        int handle = Integer.parseInt(bot().invokeStaticInt(windowClass, "open", rocket).get("returned").getAsString());
        boolean held = false;
        try {
            bot().holdKey(org.lwjgl.input.Keyboard.KEY_SPACE);
            bot().waitWorldTicks(125);
            long mark = clientEvents().mark();
            bot().invokeStaticInt(windowClass, "peek", handle);
            String measured = clientEvents().awaitRecordWithFields(mark, "engine_hold_window", "read this hold's measured window",
                    LINK_TICKS, "handle", String.valueOf(handle));
            held = Events.number(measured, "lastHold") > 0;
            System.out.println("FIXTURE engine hold: " + measured + "; rider=" + bot().reportRidingEntity());
            requireArranged("the continued hold must include a whole second sixty-tick plateau: " + measured,
                    Events.number(measured, "plateau") >= 60);
            assertEquals("a full hold must send exactly one start request: " + measured, 1D, Events.number(measured, "sends"), 0D);
            assertEquals("the first engine-start request must be at the full hold boundary: " + measured,
                    60D, Events.number(measured, "firstSendTicks"), 0D);
        } finally {
            long released = clientEvents().mark();
            bot().releaseKey(org.lwjgl.input.Keyboard.KEY_SPACE);
            if (held) clientEvents().awaitRecordWithFields(released, "engine_hold_released", "the release must reach the input tick",
                    LINK_TICKS, "handle", String.valueOf(handle));
            bot().invokeStaticInt(windowClass, "close", handle);
        }
    }

    @Pins("INV-CLR-21")
    @RedWitness(member = "RendererRocket#doRender", at = "storage == null || !storage.finalized",
            replacedBy = "storage == null || (!storage.finalized && (storage.world == null || storage.world.displayListIndex == -1))",
            fails = "unfinished storage must draw no rocket model", on = "2026-11-04")
    @RedWitness(member = "RendererRocket#doRender", at = "GL11.glCallList(storage.world.displayListIndex);",
            replacedBy = "GL11.glCallList(0);", fails = "ready storage must actually draw a model", on = "2026-11-04")
    @Test public void streamingStorageIsInvisibleAndFinalizedStorageDraws() throws Exception {
        int rocket = rocket();
        assertEquals("ready storage must actually draw a model", 1, number(frame(rocket, 2, 0, 0, 0, 50), "lists"));
        String unfinished = frame(rocket, 1, 0, 0, 0, 50);
        assertEquals("unfinished storage must draw no rocket model", 0, number(unfinished, "lists"));
        assertEquals("unfinished storage must draw no tethers", 0, number(unfinished, "tethers"));
        String absent = frame(rocket, 0, 0, 0, 0, 50);
        assertEquals("absent storage must draw no rocket model", 0, number(absent, "lists"));
        assertEquals("absent storage must draw no tethers", 0, number(absent, "tethers"));
        assertEquals("ready storage must draw again after streaming", 1, number(frame(rocket, 2, 0, 0, 0, 50), "lists"));
    }
    @Pins("INV-CLR-23")
    @RedWitness(member = "RendererRocket#doRender", at = "if (!((EntityRocket) entity).isInFlight())",
            replacedBy = "if (Boolean.TRUE)", fails = "an airborne rocket must not draw its retained tether", on = "2026-11-04")
    @RedWitness(member = "RendererRocket#doRender", at = "if (!((EntityRocket) entity).isInFlight())",
            replacedBy = "if (Boolean.FALSE)", fails = "a grounded rocket must draw its connected tether", on = "2026-11-04")
    @Test public void aRetainedInfrastructureLinkDrawsOnlyOnTheGround() throws Exception {
        int rocket = rocket();
        assertEquals("a grounded rocket must draw its connected tether", 1, number(frame(rocket, 2, 0, 0, 0, 50), "tethers"));
        String airborne = frame(rocket, 2, 1, 0, 0, 50);
        requireArranged("the airborne control must still draw the rocket: " + airborne, number(airborne, "lists") == 1);
        assertEquals("an airborne rocket must not draw its retained tether", 0, number(airborne, "tethers"));
        assertEquals("landing must restore the retained tether", 1, number(frame(rocket, 2, 0, 0, 0, 50), "tethers"));
    }
    @Pins("INV-CLR-24")
    @RedWitness(member = "RendererRocket#doRender", at = "GL11.glRotatef(renderRoll, 0f, 1f, 0f);",
            replacedBy = "GL11.glRotatef(renderRoll + 180F, 0f, 1f, 0f);",
            fails = "drawn body frame must cross the pitch apex continuously", on = "2026-11-04")
    @RedWitness(member = "RendererRocket#doRender",
            at = "float[] e = dev.stannismod.stellurgy.api.FreeFlightPhysics.eulerFromQuat(rq);",
            replacedBy = "float[] e = dev.stannismod.stellurgy.api.FreeFlightPhysics.eulerFromQuat(rocket.getPrevFfQuat());"
                    + " float[] next = dev.stannismod.stellurgy.api.FreeFlightPhysics.eulerFromQuat(rocket.getFfQuat());"
                    + " for (int i = 0; i < 3; i++) e[i] += (next[i] - e[i]) * f2;",
            fails = "drawn body frame must cross the pitch apex continuously", on = "2026-11-04")
    @Test public void fractionalFramesCrossBothPitchApicesWithoutAnEulerFlip() throws Exception {
        int rocket = rocket();
        apex(rocket, 80, 100);
        apex(rocket, -80, -100);
    }
    private void apex(int rocket, int from, int to) throws Exception {
        nose(rocket, from, to, 0);
        nose(rocket, from, to, 25);
        nose(rocket, from, to, 50);
        nose(rocket, from, to, 75);
        nose(rocket, from, to, 100);
    }
    private void nose(int rocket, int from, int to, int percent) throws Exception {
        String drawn = frame(rocket, 2, 1, from, to, percent);
        double radians = Math.toRadians(from + (to - from) * percent / 100D);
        // A pure pitch leaves right fixed; nose and down trace perpendicular unit circles in YZ.
        assertEquals("drawn body frame must cross the pitch apex continuously: " + drawn, 0D, Events.number(drawn, "noseX"), 0.00002D);
        assertEquals("drawn body frame must cross the pitch apex continuously: " + drawn, -Math.sin(radians), Events.number(drawn, "noseY"), 0.00002D);
        assertEquals("drawn body frame must cross the pitch apex continuously: " + drawn, Math.cos(radians), Events.number(drawn, "noseZ"), 0.00002D);
        assertEquals("drawn body frame must cross the pitch apex continuously: " + drawn, 1D, Events.number(drawn, "rightX"), 0.00002D);
        assertEquals("drawn body frame must cross the pitch apex continuously: " + drawn, 0D, Events.number(drawn, "rightY"), 0.00002D);
        assertEquals("drawn body frame must cross the pitch apex continuously: " + drawn, 0D, Events.number(drawn, "rightZ"), 0.00002D);
        assertEquals("drawn body frame must cross the pitch apex continuously: " + drawn, 0D, Events.number(drawn, "downX"), 0.00002D);
        assertEquals("drawn body frame must cross the pitch apex continuously: " + drawn, -Math.cos(radians), Events.number(drawn, "downY"), 0.00002D);
        assertEquals("drawn body frame must cross the pitch apex continuously: " + drawn, -Math.sin(radians), Events.number(drawn, "downZ"), 0.00002D);
    }
    private String frame(int rocket, int storage, int flight, int from, int to, int partial) throws Exception {
        Events events = clientEvents(); long mark = events.mark();
        int handle = Integer.parseInt(bot().invokeStaticInt(RocketRenderArming.class.getName(), "open", rocket, storage, flight, from, to, partial)
                .get("returned").getAsString());
        try {
            String frame = events.awaitRecordWithFields(mark, "rocket_render_snapshot", "the real client must complete this rocket draw",
                    LINK_TICKS, "handle", String.valueOf(handle));
            System.out.println("FIXTURE rocket draw: " + frame);
            return frame;
        } finally { bot().invokeStaticInt(RocketRenderArming.class.getName(), "close", handle); }
    }
    private static int number(String frame, String field) {
        double value = Events.number(frame, field);
        requireArranged("a draw observation must contain " + field + ": " + frame, Double.isFinite(value));
        return (int) value;
    }
    @Pins("INV-CLR-05")
    @RedWitness(member = "SoundRocketEngine#update", at = "rocket == null", replacedBy = "rocket != null",
            fails = "a live rocket in the current world must keep its engine sound active", on = "2026-12-07")
    @RedWitness(member = "SoundRocketEngine#update", at = "rocket == null", replacedBy = "false",
            fails = "an ended engine sound must be finished and silent", on = "2026-12-07")
    @RedWitness(member = "SoundRocketEngine#update", at = "|| rocket.isDead", replacedBy = "",
            fails = "an ended engine sound must be finished and silent", on = "2026-12-07")
    @RedWitness(member = "SoundRocketEngine#update", at = "this.donePlaying = true;", replacedBy = "this.donePlaying = false;",
            fails = "an ended engine sound must be finished and silent", on = "2026-12-07")
    @RedWitness(member = "SoundRocketEngine#update", at = "this.volume = 0f;", replacedBy = "this.volume = 1f;",
            fails = "an ended engine sound must be finished and silent", on = "2026-12-07")
    @Test public void aRocketEngineSoundStopsWhenItsRocketIsGone() throws Exception {
        String instrument = dev.stannismod.stellurgy.test.trace.RocketEngineSoundWindow.class.getName();
        int live = Integer.parseInt(bot().invokeStaticInt(instrument, "openLiveAtPlayer").get("returned").getAsString());
        try {
            Reply playing = engineSoundSample(live);
            requireArranged("the sound has a live rocket in this world", playing.bool("hasRocket")
                    && !playing.bool("dead") && playing.bool("hasWorld") && playing.bool("sameWorld")
                    && playing.text("failure").isEmpty());
            org.junit.Assert.assertFalse("a live rocket in the current world must keep its engine sound active", playing.bool("done"));
            requireArranged("the live sound has positive effective volume before its rocket dies", playing.number("volume") > 0);
            bot().invokeStaticInt(instrument, "killOwnedRocket", live);
            Reply ended = engineSoundSample(live);
            requireArranged("only the owned rocket has died", ended.bool("dead") && ended.bool("sameWorld"));
            assertEndedEngineSound(ended);
        } finally { bot().invokeStaticInt(instrument, "close", live); }
        int missing = Integer.parseInt(bot().invokeStaticInt(instrument, "openWithoutRocket").get("returned").getAsString());
        try {
            Reply ended = engineSoundSample(missing);
            requireArranged("this sound was constructed without a rocket", !ended.bool("hasRocket"));
            assertEndedEngineSound(ended);
        } finally { bot().invokeStaticInt(instrument, "close", missing); }
    }

    @Pins("INV-CLR-05")
    @RedWitness(member = "SoundRocketEngine#update", at = "|| rocket.world != mc.world", replacedBy = "",
            fails = "a sound from the previous client world must stop", on = "2026-12-07")
    @RedWitness(member = "SoundRocketEngine#update", at = "this.donePlaying = true;", replacedBy = "this.donePlaying = false;",
            fails = "a sound without a client world must stop", on = "2026-12-07")
    @RedWitness(member = "SoundRocketEngine#update", at = "this.volume = 0f;", replacedBy = "this.volume = 1f;",
            fails = "a sound without a client world must stop", on = "2026-12-07")
    @Test public void aRocketEngineSoundCannotSurviveLeavingItsClientWorld() throws Exception {
        String instrument = dev.stannismod.stellurgy.test.trace.RocketEngineSoundWindow.class.getName();
        int offline = Integer.parseInt(bot().invokeStaticInt(instrument, "openLiveAtPlayer").get("returned").getAsString());
        int previous = Integer.parseInt(bot().invokeStaticInt(instrument, "openLiveAtPlayer").get("returned").getAsString());
        boolean disconnected = false;
        try {
            for (int handle : new int[]{offline, previous}) {
                Reply playing = engineSoundSample(handle);
                requireArranged("each sound begins active in the current client world", playing.bool("sameWorld")
                        && !playing.bool("dead") && !playing.bool("done") && playing.number("volume") > 0
                        && playing.text("failure").isEmpty());
            }
            Events connection = clientConnectionEvents();
            long mark = connection.mark();
            disconnected = true;
            bot().disconnect();
            connection.awaitRecordWithFields(mark, "client_disconnected", "the real client releases its connection", LINK_TICKS,
                    "remote", "true");
            Reply withoutWorld = engineSoundSample(offline);
            requireArranged("the rocket lives but the real client has no world", !withoutWorld.bool("hasWorld")
                    && withoutWorld.bool("hasRocket") && !withoutWorld.bool("dead"));
            assertTrue("a sound without a client world must stop: " + withoutWorld, endedEngineSound(withoutWorld));
            bot().connect();
            bot().waitForWorld();
            disconnected = false;
            Reply oldWorld = engineSoundSample(previous);
            requireArranged("a new client world replaced the live rocket's original world", oldWorld.bool("hasWorld")
                    && oldWorld.bool("hasRocket") && !oldWorld.bool("dead") && !oldWorld.bool("sameWorld"));
            assertTrue("a sound from the previous client world must stop: " + oldWorld, endedEngineSound(oldWorld));
        } finally {
            if (disconnected) { bot().connect(); bot().waitForWorld(); }
            bot().invokeStaticInt(instrument, "close", offline);
            bot().invokeStaticInt(instrument, "close", previous);
        }
    }

    private Reply engineSoundSample(int handle) throws Exception {
        Events events = clientConnectionEvents();
        long mark = events.mark();
        bot().invokeStaticInt(dev.stannismod.stellurgy.test.trace.RocketEngineSoundWindow.class.getName(), "sample", handle);
        Reply sample = Reply.of(events.awaitRecordWithFields(mark, "rocket_engine_sound_sample",
                "the owned sound's real update returns", LINK_TICKS, "handle", String.valueOf(handle)));
        requireArranged("the engine sound begins as a loop with positive effective volume", sample.bool("repeats")
                && sample.number("initialVolume") > 0);
        System.out.println("ENGINE sound sample: " + sample.raw());
        return sample;
    }

    private void assertEndedEngineSound(Reply state) {
        assertTrue("an ended engine sound must be finished and silent: " + state, endedEngineSound(state));
    }

    private boolean endedEngineSound(Reply state) {
        return state.text("failure").isEmpty() && state.bool("done") && state.number("volume") == 0D;
    }

    private int rocket() throws Exception {
        FixtureSite site = site();
        arrange("stellurgytest fill 0 " + (site.x - 12) + " " + (site.y - 1) + " " + (site.z - 12)
                + " " + (site.x + 12) + " " + (site.y - 1) + " " + (site.z + 12) + " minecraft:stone");
        int[] built = RocketFixture.placeAt(site, c -> arrange(c).raw(), "simple", 2, 20, "the stationary rocket and its camera");
        long mark = serverEvents().markInstrumented();
        Reply.of(RocketFixture.assembleBuilt(site, c -> act(c).raw(), built)).requireOk("assemble this presentation rocket");
        int rocket = RocketFixture.rocketBornAt(serverEvents(), mark, built);
        disposeOfRocketAtEnd(rocket);
        standOnFloorTheClientHolds(site.x + 10.5D, site.y, site.z + 0.5D, 90F, 0F, "the rocket camera's floor");
        return rocket;
    }
}
