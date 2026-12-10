package dev.stannismod.stellurgy.test.client;

import com.github.stannismod.forge.testing.TestArtefacts;
import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.client.render.planet.ApparentSize;
import dev.stannismod.stellurgy.test.*;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * The sky a pilot actually SEES inside a space slot cell, measured in PIXELS off a real client.
 *
 * <p>Everything upstream of rasterization already had coverage: the server producer, the broadcast, and
 * the client store in {@code ServerView}. None of it could tell a pilot staring at
 * an empty sky which half was empty, because a primitive that is emitted and then discarded by the
 * rasterizer is indistinguishable from one that was never emitted. So this test looks at the frame.</p>
 *
 * <p>Honest client e2e: the stimulus is a real look ({@code set_look}) on the real client and the
 * observation is a real capture of the real framebuffer ({@code screenshot}). Delete the client and there
 * are no pixels to count. Server probes only arrange (register the slot, settle a ship, register the
 * bodies) and act as the cross-side oracle for what SHOULD be drawn, and where.</p>
 *
 * <h2>The subject is a real system, at real distances, on real bearings</h2>
 * The defect this test exists for was reported from a cell holding SIX bodies between 3 000 and 60 000
 * blocks on six different bearings, and an earlier version of this test proved only that ONE synthetic
 * body 1 000 blocks straight up could be drawn — a subject that could not exhibit the report. The bodies
 * below are the measured live set: five descend-target moons and a gas giant that is not one, at the live
 * distances, spread so that no two are within 45 degrees of each other. Two of them are then aimed at
 * INDIVIDUALLY, using the bearing the SERVER reports for them rather than one this test computed for
 * itself, because "the client drew something in the sky" and "the client drew the body where the server
 * put it" are different claims and only the second one lets a pilot fly at a moon.
 *
 * <h2>Which world the pilot is in is the SERVER's answer, not this test's</h2>
 * A cell is bound to a slot world by materializing it, and that binding is what the render feed is keyed
 * with. The slot the binding lands in is therefore read back off the settle, never chosen here: a number
 * picked by the test is a guess, and a guess that happens to agree would still pass on a build that keyed
 * the feed to the wrong world. (An earlier version guessed, put the pilot in a world its ship's cell was
 * not bound to, and reported the resulting blank sky as a production defect.)
 *
 * <h2>Why the harness needs three settings changed</h2>
 * <ul>
 *   <li>{@code setRenderDistance(8)} — vanilla runs the whole sky pass only when
 *       {@code renderDistanceChunks >= 4} ({@code EntityRenderer.renderWorldPass}); the harness pins it
 *       at 2, so without this the sky renderer never runs and every frame is honestly empty for the
 *       wrong reason. 8 also puts the sky far plane at 256, clear of the ~100-unit sky geometry.</li>
 *   <li>{@code setFramebuffer(true)} — without the FBO a capture reads a back buffer the driver may
 *       already have discarded. Enabling it at RUNTIME is not enough: the recreated framebuffer receives
 *       only the HUD pass and not the world pass, so every capture comes back as the framebuffer's own
 *       white clear colour. So this class asks for the FBO at CLIENT LAUNCH
 *       ({@link #clientNeedsFramebuffer()}, which the shared base reads while setting the child's
 *       start-time properties, BEFORE the client is started) rather than depending on the invocation
 *       passing {@code -PclientFbo=true} — a requirement carried in a launch flag is one an ordinary
 *       suite run does not carry, and this class spent months failing its own liveness control for
 *       exactly that reason. The runtime call below is kept so the frames are captured under a framebuffer this test
 *       has positively asserted, and so the state is restored the same way as the others.</li>
 *   <li>{@code setHudHidden(true)} — the HUD is not part of the subject and actively corrupts it. The
 *       chat overlay carries the harness's own per-command completion markers, which sit across the
 *       middle of the frame and CHANGE between two captures. Hiding also drains toasts, which vanilla
 *       draws outside the hideGUI gate.</li>
 * </ul>
 * All three are restored afterwards.
 *
 * <h2>Nothing here assumes a background colour</h2>
 * The world pass clears to the dimension's FOG colour, and for a slot dim that is
 * {@code fogColor * sunBrightness} — so it is white by day and dark by night, not the black the defect
 * report describes. Every measurement below is therefore expressed as "differs from the background this
 * frame actually has", with the background measured off the frame itself, and the world time is pinned
 * so it cannot drift mid-test.
 *
 * <h2>The measurements, and why none can be satisfied trivially</h2>
 * <ol>
 *   <li><b>Sky pass liveness (control, and it must run FIRST)</b> — the same capture pipeline pointed at
 *       a dimension whose sky is known-good: Stellurgy's own overworld sky, high enough that it renders as a
 *       starfield. If that frame is uniform, the sky pass is not running at all and every verdict below
 *       would be an empty frame blamed on production. This is what separates "the renderer draws
 *       nothing" from "the renderer is never called", and it has already earned its place twice — once
 *       catching a capture that held only the HUD, once catching an altitude-dependent sky.</li>
 *   <li><b>Each aimed body, by exact cancellation</b> — two captures from the IDENTICAL camera
 *       direction, one before any body exists and one after all six do. The sky here is camera-centred,
 *       so every other pixel (the starfield) is bit-identical between them and the differing pixels are
 *       the billboards and nothing else.</li>
 *   <li><b>The same aim vs an empty bearing</b> — a direction more than 100 degrees from every body in
 *       the cell (chosen by geometry, not by hope) must NOT gain a billboard when the bodies are
 *       registered, and must not look like the aimed frames do.</li>
 *   <li><b>The atmosphere boundary, by exact count</b> — one per DESCEND TARGET and none for anything
 *       else, read off the renderer's own record of one NAMED frame ({@code sky_frame_drawn}, whose
 *       payload says what that frame drew and in which world). The fixture is what makes it a real
 *       measurement: six bodies of which five are descend targets, so "one per body" reads 6 and
 *       "none drawn" reads 0, and only the correct renderer reads 5.</li>
 *   <li><b>Starfield</b> — pixels differing from the background in the upper part of the empty-bearing
 *       frame, which holds no ring and no body, i.e. the cell is not an empty void.</li>
 * </ol>
 *
 * <h2>Setup shortcuts, and what human action each replaces</h2>
 * A player reaches this view by flying a ship into space; the arrival settles it in the ledger and the
 * cell's contents come from the generated universe. Here {@code ledger-settle} injects the settled entry
 * and {@code add-poi} registers the bodies in the real universe registry. Both change only WHICH data the
 * producer has, not which object, frame or lifecycle stage the renderer reads — the renderer is fed
 * through the identical production broadcast — so the rendering path under test is the real one.
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class BoundarySkyRendersInSlotCellTest extends AbstractSharedClientTest {

    @Override
    protected String subsystem() {
        return "cell-sky";
    }

    /**
     * This class MEASURES PIXELS, so its client is started with the framebuffer object rather than
     * having one switched on mid-session — the difference between reading the world and reading the
     * buffer's clear colour. See {@code clientNeedsFramebuffer} on the base for what that cost.
     */
    @Override
    protected boolean clientNeedsFramebuffer() {
        return true;
    }

    /**
     * The cell entry this class installs is the family channel it must close: a scenario left
     * bound to a slot hands the next one a world it never entered, and the shared reset reads
     * the dimension the CLIENT renders. It runs here rather than in an {@code @After} because
     * the base's own transfer back to dim 0 happens immediately after this hook.
     */
    @Override
    protected void resetFamilyStateBeforeTeleport() throws Exception {
        arrange("stellurgytest space entry-clear");
    }

    /** The slot the settle actually bound the cell to — the one place that decides it. */
    private static final String BOUND_DIM = "slotDim";
    /** The feed, as the probe reports it straight off the production packet: one entry per cell. */
    private static final String FEED = "feed";
    private static final String SLOT_DIM = "slotDim";
    private static final String BODY_COUNT = "bodyCount";

    /**
     * Cell the ship settles in — FOUND at run time, never written down. See {@link #findEmptyCell()}.
     *
     * <p>It used to be the constant {@code "0 5000 0"}, with the note "dodges the fallback stars". That
     * was true while a star's neighbourhood was a few hundred cells wide; once the star lattice became
     * metric-true a system owns millions of cells around itself, the constant landed deep inside the
     * home system's territory, and the arrangement below ("no body may be synced for the slot yet")
     * became false with nothing wrong in production. A cell distance expressed as a bare number expires
     * the next time the universe's scale moves — so this one is asked for instead.</p>
     */
    private String cell;

    /**
     * The cell's contents: {@code localX localY localZ kind dimId}. The ship settles at the cell CENTRE,
     * so each body's local offset IS the ship&rarr;body direction the producer sends.
     *
     * <p>Distances and count are the live set (2 961 / 28 275 / 34 985 / 39 050 / 54 713 / 59 255 blocks);
     * the bearings are spread so that the closest pair is 45 degrees apart and every body sits at least
     * 20 degrees off the horizon, so no two billboards can overlap in one aimed frame. A gas giant with no dimension of
     * its own is included because it is NOT a descend target and takes the other billboard size — the
     * feed carries both kinds and so must the subject.</p>
     */
    private final String[][] cellBodies = {
            {"768", "-1072", "-2652", "MOON", "0", "0.27"},           // ~2 961 - the nearest descend target
            {"-23443", "11940", "10363", "MOON", "0", "0.27"},        // ~28 275
            {"-30108", "-13988", "11037", "MOON", "0", "0.27"},       // ~34 985
            {"7644", "34614", "-16382", "GAS_GIANT", "-1", "11.0"},   // ~39 050 - not a descend target
            {"-42912", "-23517", "-24475", "MOON", "0", "0.27"},      // ~54 713
            // Placed where the LAW can express a difference, not where a tidy system would put a
            // moon. Apparent size is clamped to its maximum for every angular size at or above
            // NEAR_RATIO (0.1), and a 0.27-Earth moon subtends that out to ~68 900 chart blocks —
            // so at the ~59 255 this used to sit at it was drawn at exactly the same size as the
            // body twenty times nearer, and the size leg below could not tell them apart however
            // correct the renderer was. The DIRECTION is unchanged, so every bearing-aimed leg
            // still works; only the range is, chosen so the ratio lands mid-band and the drawn
            // half-size is about half the maximum instead of exactly it.
            {"-14601261", "10429681", "-12254381", "MOON", "0", "0.27"}, // ~21 729 000
    };

    /** A body's radius in Earth radii, as the fixture states it — the sixth column above. */
    private double radiusEarths(int index) {
        return Double.parseDouble(cellBodies[index][5]);
    }

    /** The same, in the chart blocks the feed sends and the renderer sizes with. */
    private double radiusBlocks(int index) {
        return radiusEarths(index) * dev.stannismod.stellurgy.util.AstronomicalBodyHelper.EARTH_RADIUS_BLOCKS;
    }

    /** The nearest descend target: the body a pilot has to find and fly at to descend at all. */
    private static final int NEAREST = 0;
    /** The gas giant: a non-descend body, which takes the other tint and no texture of its own. */
    private static final int GIANT = 3;
    /**
     * The FARTHEST body, and deliberately the same KIND as {@link #NEAREST}: a moon of dim 0, so the
     * two are drawn with the same texture and the same tint and differ in nothing but distance.
     *
     * <p>The obvious pairing — nearest against the gas giant — cannot measure size at all. The giant
     * has no dimension of its own, so it is drawn as a flat untextured quad in which EVERY pixel
     * differs from the sky, while a textured Earth billboard has interior texels that match a dark
     * sky and do not count. Measured: the giant at 39 050 blocks changed 9 702 px and the moon at
     * 2 962 blocks changed 7 684 px, i.e. an area comparison there measures FILL and reports the
     * size relation backwards.</p>
     */
    private static final int FARTHEST = 5;

    /**
     * A bearing with nothing in it: more than 100 degrees from every body above, and 22 degrees off the
     * horizon, so the middle of the frame is bare sky. This is the "aimed away"
     * control, and it has to be derived from the same geometry as the bodies — with six of them in the
     * sky, the antipode of one body can easily be another.
     */
    private static final float EMPTY_YAW = -48f;
    private static final float EMPTY_PITCH = 22f;

    /** Per-channel delta above which two pixels count as different. Well above PNG/GL noise. */
    private static final int DIFF = 24;

    /**
     * Pixels of the OVERWORLD zenith that must differ from its background before this class's
     * instrument is trusted at all.
     *
     * <p>The TEST'S OWN, and it is a HARNESS control rather than a contract: the overworld sky is a
     * starfield, so a capture of it that is nearly uniform means the client is not running the sky
     * pass — and every measurement below would then be reading a black frame.</p>
     */
    private static final int OVERWORLD_STARFIELD_PIXELS = 200;

    /**
     * The smallest frame a capture may be and still be A FRAME, in pixels.
     *
     * <p>The TEST'S OWN: what this refuses is a zero-sized or stub image, not a particular
     * resolution. The numbers are the smallest window the harness ever opens.</p>
     */
    private static final int MIN_FRAME_WIDTH = 320;
    /** @see #MIN_FRAME_WIDTH */
    private static final int MIN_FRAME_HEIGHT = 240;

    /**
     * How much of the frame CENTRE may change at a bearing with no body in it, as a fraction.
     *
     * <p>The TEST'S OWN: the control's whole point is that nothing is drawn there, so the honest
     * statement is zero and this is the noise of two captures of the same sky. Compare
     * {@link #BILLBOARD_COVERS_CENTRE}, which is eight times it — the gap between the two is what
     * makes the pair a measurement.</p>
     */
    private static final double EMPTY_BEARING_CENTRE_CHANGE = 0.05;

    /**
     * Pixels of an orbit cell's sky that must differ from its background, so the cell is not a void.
     *
     * <p>The TEST'S OWN sensitivity bar on "the sky carries stars": far above the handful that
     * compression noise produces and far below a full starfield.</p>
     */
    private static final int ORBIT_CELL_STAR_PIXELS = 25;

    /**
     * How much of the frame centre a billboard must cover when the camera is on its bearing, as a
     * fraction.
     *
     * <p>The TEST'S OWN, and the claim is a body filling the middle of the view rather than an
     * exact area: 0.40 is far above {@link #EMPTY_BEARING_CENTRE_CHANGE} and reachable by any body
     * actually drawn there.</p>
     */
    private static final double BILLBOARD_COVERS_CENTRE = 0.40;

    /**
     * How far the client's actual look may sit from the commanded one when a frame is captured, in
     * degrees.
     *
     * <p>The TEST'S OWN, and tight on purpose: the aim is SET and nothing follows it, so a wrong
     * look here is not a race but a command that did not take. Half a degree is the float
     * round-trip of a yaw through the client.</p>
     */
    private static final float LOOK_LANDED_DEG = 0.5f;

    /**
     * Render distance held while capturing. Must be >= 4 or vanilla skips the sky pass entirely; it also
     * sets the sky projection's far plane to twice this many blocks, which has to clear the ~100-unit
     * radius the sky geometry is drawn at.
     */
    private static final int SKY_RENDER_DISTANCE = 8;

    /**
     * Altitude for the overworld control frame. High enough that the atmosphere is thin, so Stellurgy's own
     * overworld sky renders as a dark sky with a dense starfield rather than a bright noon blue — a
     * signal that does not depend on where the sun happens to be.
     */
    private static final int OVERWORLD_CAPTURE_Y = 400;

    /** Capture altitude inside the slot cell (well clear of the void-death floor). */
    private static final int CELL_CAPTURE_Y = 200;

    /** The folder under {@code build/} the captured frames are kept in, for a reader of a red. */
    private static final String SCREENSHOTS = "test-screenshots";

    private String botName;

    /** Where the kept frame {@code name} is, for a failure message. */
    private static Path kept(String name) {
        return TestArtefacts.where(SCREENSHOTS, name);
    }

    @dev.stannismod.stellurgy.test.contract.Pins("CON-C14-16")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "drawn LARGER", member = "BoundarySky#drawBody",
            at = "float half = ApparentSize.halfSizeFor(body.radiusBlocks, len);",
            replacedBy = "float half = ApparentSize.MAX_HALF_SIZE;",
            fails = "the nearer body must be drawn LARGER than the far one", on = "2026-10-26")
    @Test
    public void aPilotInASlotCellSeesTheBodiesAndStars() throws Exception {
        // Command feedback must not reach the player's chat overlay: a chat line appearing between two
        // captures would be a difference this test did not cause.
        arrange("gamerule sendCommandFeedback false").raw();
        arrange("gamerule logAdminCommands false");
        // Pin the sky: the fog clear colour is fogColor * sunBrightness, so a drifting clock would move
        // the background under the measurements.
        arrange("gamerule doDaylightCycle false").raw();
        arrange("weather clear");
        arrange("time set 6000");

        botName = PlayerState.botName(c -> read(c).raw());

        JsonObject rd = bot().setRenderDistance(SKY_RENDER_DISTANCE);
        int previousRenderDistance = rd.get("previous").getAsInt();
        assertTrue("the sky pass gate must be open, read back off the client's own field: " + rd,
                rd.get("skyPassEnabled").getAsBoolean());
        JsonObject fb = bot().setFramebuffer(true);
        boolean previousFbo = fb.get("previous").getAsBoolean();
        assertTrue("this client's GL must support the framebuffer capture path: " + fb,
                fb.get("supported").getAsBoolean());
        // THE INSTRUMENT'S OWN PRECONDITION, and it is the whole of a bug this class has been
        // carrying since 2026-08-14. `previous` says whether the client was STARTED with the
        // framebuffer, and only then does the world pass land in the buffer a capture reads. Turned
        // on mid-session it receives the HUD pass and nothing else, so every frame below comes back
        // as the buffer's own clear colour - opaque WHITE - and this class's harness control then
        // reports "the client is not running the sky pass at all". The renderer is innocent; the
        // capture path was never given a world. The base declares the option (clientNeedsFramebuffer)
        // and this reads back that it took, because a declaration nobody checks is indistinguishable
        // from no declaration.
        scenario().requireArranged("the client must have been STARTED with the framebuffer, or a"
                + " capture reads the buffer's clear colour instead of the world and every pixel"
                + " count below is about an empty instrument. The class declares this through"
                + " clientNeedsFramebuffer(); the client says previous=" + previousFbo + " (" + fb
                + ")", previousFbo);
        boolean previousHud = bot().setHudHidden(true).get("previous").getAsBoolean();

        BufferedImage overworldZenith;
        BufferedImage slotFirstFrame;
        BufferedImage[] before = new BufferedImage[cellBodies.length];
        BufferedImage[] after = new BufferedImage[cellBodies.length];
        BufferedImage emptyBefore;
        BufferedImage emptyAfter;
        int slotDim;
        int labelsWithNoBodies = -1;
        int labelsWithBodies = -1;
        int boundariesWithNoBodies = -1;
        int boundariesWithBodies = -1;
        try {
            // --- Control FIRST: is the sky pass running at all? Above the clouds so nothing but sky is
            // in frame.
            overworldZenith = capture(0, OVERWORLD_CAPTURE_Y, 0f, -90f, "overworld_zenith");
            int owBackground = modalColour(overworldZenith, 0, overworldZenith.getWidth(),
                    0, overworldZenith.getHeight());
            long owSky = differsCount(overworldZenith, 0, overworldZenith.getWidth(),
                    0, overworldZenith.getHeight(), owBackground);
            // Keyed on the STARFIELD, not the sun: stars cover the whole celestial sphere, so this holds
            // for any look direction and any time of day, whereas the sun's position is Stellurgy's own orbital
            // maths and can simply be out of frame. Only the sky pass paints them - with the pass off,
            // the frame is the fog clear and this is 0.
            assertTrue("HARNESS CONTROL: the client is not running the sky pass at all - the overworld"
                    + " sky at altitude " + OVERWORLD_CAPTURE_Y + " must be a starfield, but only " + owSky
                    + "px differ from the background " + rgb(owBackground) + " " + describe(overworldZenith)
                    + ". Nothing below this line could mean anything. renderDistance=" + rd
                    + " (" + kept("overworld_zenith.png") + ")", owSky >= OVERWORLD_STARFIELD_PIXELS);

            // Arrange the space stack, then settle a ship in the cell. The settle MATERIALIZES the cell,
            // and the slot it lands in is the answer this test uses everywhere below: the feed is keyed
            // with it and the pilot is put into it.
            String setup = arrange("stellurgytest space entry-setup 1").raw();
            assertTrue("entry-setup must install the stack: " + setup, Reply.of(setup).ok());
            cell = findEmptyCell();
            String settle = arrange("stellurgytest space ledger-settle " + cell + " 0").raw();
            assertTrue("ledger-settle must succeed: " + settle, Reply.of(settle).ok());
            Reply boundMReply = Reply.of(settle);
            assertTrue("the settle must report which slot the cell was bound to: " + settle, boundMReply.has(BOUND_DIM));
            slotDim = Integer.parseInt(boundMReply.text(BOUND_DIM));

            // Night, so the cell's fog clear is dark and a white starfield can be seen against it.
            arrange("time set 18000").raw();

            // ONE mark for this cell, taken BEFORE the transfer: the arrival and every sky frame are
            // read from it. It has to precede the transfer for a second reason — the renderer records
            // a frame only when what it drew CHANGED, or when it RESUMED in a different world, so the
            // record this cell is guaranteed to produce is the resume on its first frame in the world
            // the transfer builds. A mark taken after that would be waiting for a change a steady sky
            // never makes.
            long cellMark = clientMark();
            seat(slotDim, CELL_CAPTURE_Y);
            // The LINK, not a tick budget: the respawn packet that rebuilds the client's world names
            // the dimension it rebuilt it for, and its tail is the first instant "this client is in
            // the slot the settle bound the cell to" is true. The fixed 20-tick wait this replaces
            // was the only gate before the assertion below, so under load a slow respawn read as
            // "the client renders the wrong world".
            ClientEvents.awaitDim(clientEvents(), cellMark, slotDim,
                    "no frame can be about the cell the settle bound this client to until he is IN"
                            + " that world",
                    DIM_CHANGE_BUDGET_TICKS);

            JsonObject clientWorld = bot().reportWeather();
            assertTrue("client must have a world after the transfer",
                    clientWorld.get("worldReady").getAsBoolean());
            assertEquals("the client must be rendering the very world the ship's cell is bound to",
                    slotDim, clientWorld.get("dim").getAsInt());

            // No body has been registered yet: the client store must hold none for this slot, or the
            // "before" captures are not befores.
            assertTrue("no body may be synced for the slot yet, got: " + clientBodies(),
                    !clientBodies().contains(slotDim + "=[RenderBody{"));

            // Load-bearing even though nothing asserts on its pixels: it forces ONE rendered frame in
            // the slot dim with no body registered yet, which is what makes the label counter read
            // below a reading about THIS cell rather than about the overworld frame before it. It also
            // supplies the frame dimensions the size sanity check uses.
            slotFirstFrame = capture(slotDim, CELL_CAPTURE_Y, 90f, 0f, "slot_first_frame");
            // What that frame drew, off the renderer's own record of it. The wait is for the FRAME —
            // a link — and the counts are read out of it, so "the sky labelled nothing" and "the sky
            // never ran" can no longer produce the same zero: assertInstrumentRan is what separates
            // them, and the dim needle is what makes it a statement about THIS cell.
            String emptySky = awaitClientLog(cellMark, "sky_frame_drawn",
                    reply -> anyRecord(reply, null, 0, dimNeedle(slotDim)),
                    "the sky renderer must draw a frame in the slot world before its per-frame counts"
                            + " can be read as a statement about this cell",
                    SKY_FRAME_BUDGET_TICKS);
            Events.assertInstrumentRan(emptySky, "sky_frame_events",
                    "no body is registered yet, so the sky can have labelled nothing");
            String emptyFrame = lastRecordWith(emptySky, dimNeedle(slotDim));
            labelsWithNoBodies = lastInt(emptyFrame, "labels");
            boundariesWithNoBodies = lastInt(emptyFrame, "boundaries");
            // A before-frame on each body's bearing, plus one on the empty bearing. Only the two aimed
            // bodies are measured, but capturing all of them costs one frame each and makes a later
            // "which body failed" question answerable from the artefacts.
            for (int i : new int[] {NEAREST, GIANT, FARTHEST}) {
                float[] aim = aimAt(local(i, 0), local(i, 1), local(i, 2));
                before[i] = capture(slotDim, CELL_CAPTURE_Y, aim[0], aim[1], "before_body" + i);
            }
            emptyBefore = capture(slotDim, CELL_CAPTURE_Y, EMPTY_YAW, EMPTY_PITCH, "before_empty");

            // Before the registrations, so the broadcast they cause cannot land between two reads.
            long feedMark = clientMark();
            for (String[] body : cellBodies) {
                // The radius is stated, not implied: since 2026-08-16 the sky sizes a body by the
                // ANGLE it subtends, so a fixture that named no radius would draw six identical
                // markers and the size legs below would be measuring nothing.
                String poi = arrange("stellurgytest space add-poi " + cell + " " + body[0] + " " + body[1] + " "
                        + body[2] + " " + body[3] + " " + body[4] + " 7 " + body[5]).raw();
                assertTrue("add-poi must register the body: " + poi, Reply.of(poi).ok());
            }

            // The whole set has to reach the client before any frame can be blamed on the renderer,
            // and the ARRIVAL is what is waited for: the packet's own handler clears the client store
            // and refills it with the payload, so its record IS the store. A size poll of that store
            // could not tell a feed that never came from one that came empty, and could not say which
            // broadcast filled it.
            String feedArrived = awaitClientLog(feedMark, "system_bodies_received",
                    reply -> anyRecord(reply, "bodies", cellBodies.length),
                    "the client must be SENT all " + cellBodies.length + " bodies of the cell before it"
                            + " can be asked to draw them", FEED_BUDGET_TICKS);
            Events.assertInstrumentRan(feedArrived, "system_bodies_sync_events",
                    "the client was sent the cell's bodies");
            // And the arrival must have been for THIS slot: the record counts bodies across every dim
            // it carries, so the store is asked which dim they landed under.
            String bodies = clientBodies();
            assertTrue("the client must hold all " + cellBodies.length + " bodies UNDER THE SLOT the cell"
                    + " is bound to (" + slotDim + "), got: " + bodies + " | arrival: " + feedArrived,
                    countBodies(bodies, slotDim) == cellBodies.length);

            // Cross-side oracle: the SERVER's own feed, for this slot dim, carries exactly these bodies
            // on exactly these bearings. Everything below aims with the server's numbers.
            String feed = read("stellurgytest space bodies").raw();
            assertEquals("the server feed must carry the whole system for this slot dim: " + feed,
                    cellBodies.length, feedBodyCount(feed, slotDim));
            for (int i = 0; i < cellBodies.length; i++) {
                String dir = "\"dir\":[" + cellBodies[i][0] + "," + cellBodies[i][1] + "," + cellBodies[i][2] + "]";
                assertTrue("the server must report body " + i + " on its own bearing " + dir
                        + " (a body drawn on a bearing nobody sent is a body a pilot cannot fly at): "
                        + feed, feed.contains(dir));
                assertTrue("and the client must hold the identical direction: " + bodies,
                        bodies.contains("dir=" + cellBodies[i][0] + "," + cellBodies[i][1] + "," + cellBodies[i][2]));
            }

            for (int i : new int[] {NEAREST, GIANT, FARTHEST}) {
                float[] aim = aimAt(local(i, 0), local(i, 1), local(i, 2));
                after[i] = capture(slotDim, CELL_CAPTURE_Y, aim[0], aim[1], "after_body" + i);
            }
            emptyAfter = capture(slotDim, CELL_CAPTURE_Y, EMPTY_YAW, EMPTY_PITCH, "after_empty");
            // The frame the label / boundary legs are about: one drawn in this cell that attempted
            // every body the feed carries. The counter this replaces was whatever the LAST frame
            // happened to be, whichever world it was drawn in; here the frame is named.
            String bodiedSky = awaitClientLog(cellMark, "sky_frame_drawn",
                    reply -> anyRecord(reply, "bodies", cellBodies.length, dimNeedle(slotDim)),
                    "the sky must attempt every body the cell's feed carries before its label and"
                            + " boundary counts can be read as a statement about them",
                    SKY_FRAME_BUDGET_TICKS);
            String bodiedFrame = lastRecordWith(bodiedSky, dimNeedle(slotDim),
                    "\"bodies\":" + cellBodies.length + ",");
            labelsWithBodies = lastInt(bodiedFrame, "labels");
            boundariesWithBodies = lastInt(bodiedFrame, "boundaries");
        } finally {
            bot().setHudHidden(previousHud);
            bot().setFramebuffer(previousFbo);
            bot().setRenderDistance(previousRenderDistance);
        }

        int w = slotFirstFrame.getWidth();
        int h = slotFirstFrame.getHeight();
        assertTrue("captures must be a real frame, got " + w + "x" + h, w >= MIN_FRAME_WIDTH && h >= MIN_FRAME_HEIGHT);

        // ------------------------------------------- Leg 2: each aimed body, by exact cancellation.
        // Same camera, same starfield, same ring - only the body data changed, so any pixel that differs
        // is a billboard. The bottom rows stay excluded as belt-and-braces against any HUD element that
        // outlives the hide (they are all anchored to the bottom of the screen).
        // The billboard's angular radius is half/BODY_DISTANCE, i.e. 6.3 degrees for a descend target
        // (half 10) and 3.8 for a plain body (half 6); on a 70-degree vertical FOV that is 9.1% and 5.4%
        // of the frame height. Each aim therefore has its own expected disc and its own sample box.
        // The billboard's angular radius is halfSizeFor(distance)/BODY_DISTANCE, and since the sky
        // draws a body at a half-size that falls with its distance, the expected disc is derived
        // from that law rather than from a constant. It is used only to SIZE the sample box - the
        // assertion is still "a disc was drawn at the bearing the server reported", which a build
        // that drew nothing fails whatever the box is.
        assertBodyDrawn(NEAREST, before[NEAREST], after[NEAREST], emptyAfter);
        assertBodyDrawn(GIANT, before[GIANT], after[GIANT], emptyAfter);

        // ------------------------------ Leg 2b: apparent size FALLS with distance, in pixels. A body
        // is drawn at an apparent size that strictly decreases with its distance, clamped at both
        // ends so that no fed body becomes invisible and none fills the sky.
        // The player-visible half of that rule: two bodies a pilot can see in the same cell, one
        // twenty times further away than the other, must not look the same size. Before this every
        // body was drawn at one of two fixed sizes, so a moon at 3 km and one at 59 km were
        // indistinguishable and "the planet is crawling away" was not something the sky could show.
        //
        // The two are the same KIND on purpose (see FARTHEST): same texture, same tint, so the only
        // thing that can differ is the disc. Counted inside a box sized on the NEARER body's own
        // expected disc and centred on the aim, which the far body's smaller disc cannot fill and
        // which no other body reaches - the fixture spreads them 45 degrees apart at least.
        // ARRANGEMENT, computed from the LAW rather than assumed: the two bodies must land at
        // different half-sizes, or the pixel comparison below is asking the renderer for a
        // distinction the law does not make. Both bodies used to sit above NEAR_RATIO, where every
        // angular size is drawn at the maximum — so the leg asserted a difference that could not
        // exist, and its red read as a render regression when nothing was rendering wrongly.
        float nearHalf = ApparentSize.halfSizeFor(radiusBlocks(NEAREST), distanceOf(NEAREST));
        float farHalf = ApparentSize.halfSizeFor(radiusBlocks(FARTHEST), distanceOf(FARTHEST));
        scenario().requireArranged("the law must draw these two at clearly different sizes before their"
                + " pixels can be compared — nearHalf=" + nearHalf + " farHalf=" + farHalf
                + " (angular sizes " + (radiusBlocks(NEAREST) / distanceOf(NEAREST)) + " and "
                + (radiusBlocks(FARTHEST) / distanceOf(FARTHEST)) + " against NEAR_RATIO "
                + ApparentSize.NEAR_RATIO + ", above which everything is drawn at the maximum)",
                nearHalf > farHalf * 1.2f);

        int sizeBox = (int) Math.ceil(discRadiusOf(NEAREST) * h);
        long nearArea = diffCount(before[NEAREST], after[NEAREST],
                w / 2 - sizeBox, w / 2 + sizeBox, h / 2 - sizeBox, h / 2 + sizeBox);
        long farArea = diffCount(before[FARTHEST], after[FARTHEST],
                w / 2 - sizeBox, w / 2 + sizeBox, h / 2 - sizeBox, h / 2 + sizeBox);
        assertTrue("the nearer body must be drawn LARGER than the far one; near("
                        + Math.round(distanceOf(NEAREST)) + " blocks)=" + nearArea + "px far("
                        + Math.round(distanceOf(FARTHEST)) + " blocks)=" + farArea + "px in a "
                        + (2 * sizeBox) + "px box ("
                        + kept("after_body" + NEAREST + ".png") + " vs "
                        + kept("after_body" + FARTHEST + ".png") + ")",
                nearArea > farArea);

        // ------------------------------------------------- Leg 3: the empty bearing gains nothing.
        // Every body is more than 100 degrees away from this aim, so registering all six must leave this
        // frame alone. Without this the "something changed" legs above could be satisfied by a build that
        // smeared a billboard across the whole sky.
        int emptyHalf = (int) (0.045 * h);
        double emptyCentre = diffFraction(emptyBefore, emptyAfter,
                w / 2 - emptyHalf, w / 2 + emptyHalf, h / 2 - emptyHalf, h / 2 + emptyHalf);
        double emptyFrame = diffFraction(emptyBefore, emptyAfter, 0, w, 0, (int) (0.62 * h));
        assertTrue("a bearing with no body within 100 degrees must not gain one; centre="
                + pct(emptyCentre) + " frame=" + pct(emptyFrame)
                + " (" + kept("before_empty.png") + " vs "
                + kept("after_empty.png") + ")", emptyCentre <= EMPTY_BEARING_CENTRE_CHANGE);

        // ------------------------------------------------------------------------ Leg 4: the starfield.
        // The empty-bearing frame holds no body and nothing else is drawn in a cell sky, so anything
        // that is not the background up here is the starfield itself.
        int starTop = (int) (0.40 * h);
        int starBackground = modalColour(emptyAfter, 0, w, 0, starTop);
        long stars = differsCount(emptyAfter, 0, w, 0, starTop, starBackground);
        assertTrue("an orbit cell must not be an empty void - the sky must carry stars; differing="
                + stars + "px against background " + rgb(starBackground) + " " + describe(emptyAfter)
                + " (" + kept("after_empty.png") + ")", stars >= ORBIT_CELL_STAR_PIXELS);

        // ------------------------------------------ Leg 5: every body says what it is - the sky
        // writes each body's name and its distance under the billboard, one label per body, on by
        // default. Read off the renderer's own record of a NAMED frame rather than off pixels,
        // because "is that text or is it a star" is not a question a pixel count can answer - and
        // because the rule is "one label per body", which a count states exactly. The before-sample
        // is the control: with no body in the cell the frame must have labelled nothing, so a
        // non-zero after-sample is attributable to the bodies and to nothing else. Both samples come
        // from a frame the log says was drawn in THIS cell, with the instrument asserted to have run
        // beside them - so neither zero can mean "nobody was looking".
        assertEquals("no body is registered yet, so the sky can have labelled nothing",
                0, labelsWithNoBodies);
        assertEquals("the sky must label every body it draws, by default and with no configuration",
                cellBodies.length, labelsWithBodies);

        // ----------------------------------------- Leg 6: the atmosphere boundary, by exact count.
        // An atmosphere is drawn around a body a ship can descend to, and around nothing else. The
        // count states that exactly, and the fixture is what makes it discriminating: this system
        // holds SIX bodies of which FIVE are descend targets, so a renderer drawing one per body
        // reads 6 and a renderer drawing none reads 0. An assertion of "> 0" would accept both of
        // the ways this can be wrong.
        int descendTargets = 0;
        for (String[] body : cellBodies) {
            if (!"GAS_GIANT".equals(body[3])) {
                descendTargets++;
            }
        }
        assertEquals("the fixture must hold a non-descend body, or this leg cannot discriminate "
                        + "'one per descend target' from 'one per body'",
                cellBodies.length - 1, descendTargets);
        assertEquals("no body is registered yet, so no atmosphere can have been drawn",
                0, boundariesWithNoBodies);
        assertEquals("one atmosphere boundary per descend target, and none for the gas giant",
                descendTargets, boundariesWithBodies);
    }

    /**
     * A pilot in a cell near a molecular cloud sees the cloud.
     *
     * <p>A star cluster is invisible from outside it — it can be told apart only by counting its stars,
     * which nobody will do — so the cloud wrapping it is the one landmark the universe layer has. This
     * measures whether it reaches the screen at all.</p>
     *
     * <p><b>Counted, not photographed, and that is deliberate.</b> A nebula is haze whose alpha falls to
     * zero at its rim; a pixel-difference test would be measuring the tuning of {@code NEBULA_MAX_ALPHA}
     * as much as the feed, and would go red the first time the haze was made subtler. The renderer's own
     * record of a frame ({@code sky_frame_drawn}) answers "did a cloud reach the rasterizer" exactly.</p>
     *
     * <p><b>Three questions, asked separately, because one number could not tell them apart.</b> Was
     * the cell's sky SENT to this client ({@code system_bodies_received} carrying a cloud)? Did the
     * renderer run in THIS cell at all (a {@code sky_frame_drawn} for the settled slot, since a mark
     * this scenario took — where the cumulative frame counter it replaces was already non-zero from
     * the scenario before on a shared client, and so could never come back "no")? And did a frame
     * drawn there emit a cloud? The old form folded all three into one poll of two statics, so a
     * broadcast that never came was reported as a renderer that draws nothing.</p>
     *
     * <p><b>Where the cloud is comes from the SERVER, not from this test.</b> A cloud's position is a
     * fact about the seed; a hard-coded cell would pin this test to one world's generation and would
     * fail as an accusation against the renderer the first time the seed moved. The probe is asked where
     * to stand.</p>
     */
    @dev.stannismod.stellurgy.test.contract.Pins("CON-C14-19")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "SystemBodiesProducer#broadcastTo",
            at = "oneSky.put(dim, clouds == null ? Collections.<RenderNebula>emptyList() : clouds);",
            replacedBy = "oneSky.put(dim, Collections.<RenderNebula>emptyList());",
            fails = "the occupied cell's native cloud feed reaches the decoded packet unchanged", on = "2026-12-07")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "PacketSystemBodiesSync#executeClient",
            at = "acceptSky(byDim, nebulaeByDim)", replacedBy = "acceptSky(byDim, java.util.Collections.emptyMap())",
            fails = "the decoded cloud payload reaches the actual renderer unchanged", on = "2026-12-07")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "BoundarySky#drawNebula",
            at = "len < 1.0E-6D || cloud.angularRadius <= 0.0F || cloud.opacity <= 0.0F",
            replacedBy = "len < 1.0E-6D || cloud.angularRadius <= 0.0F || cloud.opacity <= 0.0F || cloud.opacity <= 1.0F",
            fails = "every live cloud received from the occupied cell is emitted", on = "2026-12-07")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "SystemBodiesProducer#broadcastTo",
            at = "oneSky.put(dim, clouds == null ? Collections.<RenderNebula>emptyList() : clouds);",
            replacedBy = "if (clouds != null && !clouds.isEmpty()) oneSky.put(dim, clouds);",
            fails = "an empty occupied cell is sent an explicit empty cloud entry", on = "2026-12-07")
    @Test
    public void aPilotNearACloudSeesIt() throws Exception {
        JsonObject rd = bot().setRenderDistance(SKY_RENDER_DISTANCE);
        int previousRenderDistance = rd.get("previous").getAsInt();
        assertTrue("the sky pass gate must be open, read back off the client's own field: " + rd,
                rd.get("skyPassEnabled").getAsBoolean());
        botName = PlayerState.botName(c -> read(c).raw());
        try {
            String setup = arrange("stellurgytest space entry-setup 2").raw();
            assertTrue("entry-setup must install the stack: " + setup, Reply.of(setup).ok());

            // A universe with clusters in it. Without <galaxyGen> a world has no galaxies, hence no
            // clusters, hence no gas — and an empty sky would be honest for the wrong reason.
            String gen = arrange("stellurgytest space gen-install 0.9 8").raw();
            assertTrue("the procedural generator must install: " + gen, Reply.of(gen).ok());

            // The reader refuses a walk that found nothing, and refuses to answer a sector for one
            // — which is what the two checks this replaces each stood for.
            NebulaSearch found = NebulaSearch.walk(c -> read(c).raw(), 512, 64)
                    .requireFound("the generator must be able to name a cell with a cloud in reach");
            String cloudCell = found.sectorX() + " 0 0";

            String settle = arrange("stellurgytest space ledger-settle " + cloudCell + " 0").raw();
            assertTrue("ledger-settle must succeed: " + settle, Reply.of(settle).ok());
            Reply boundMReply = Reply.of(settle);
            assertTrue("the settle must report which slot the cell was bound to: " + settle,
                    boundMReply.has(BOUND_DIM));
            int slotDim = Integer.parseInt(boundMReply.text(BOUND_DIM));

            // The server's own answer for that cell, as the cross-side oracle: what it will send.
            SkyNebulae feed = SkyNebulae.at(c -> read(c).raw(), found.sectorX(), 0, 0);
            int serverClouds = feed.drawn;
            assertTrue("the cell the finder chose must actually have a cloud in its sky: "
                    + feed.raw(), serverClouds >= 1);

            arrange("time set 18000");
            long cloudMark = clientMark();
            seat(slotDim, CELL_CAPTURE_Y);
            ClientEvents.awaitDim(clientEvents(), cloudMark, slotDim,
                    "no frame can be about the cell the finder chose until he is IN that world",
                    DIM_CHANGE_BUDGET_TICKS);

            Reply received = Reply.of(clientEvents().awaitRecordWithFields(cloudMark, "system_bodies_received",
                    "the packet for the actual occupied slot, independent of its cloud contents", FEED_BUDGET_TICKS,
                    "slotDims", String.valueOf(slotDim)));
            Reply[] payload = Reply.of(received.object("nebulaPayload")).elements(String.valueOf(slotDim));
            SkyNebulae.Cloud[] produced = feed.clouds();
            boolean agrees = payload.length == produced.length;
            for (int i = 0; i < Math.min(payload.length, produced.length); i++) {
                SkyNebulae.Cloud source = produced[i];
                Reply target = payload[i];
                agrees &= (float) source.dirX == (float) target.number("dirX")
                        && (float) source.dirY == (float) target.number("dirY")
                        && (float) source.dirZ == (float) target.number("dirZ")
                        && (float) source.angularRadius == (float) target.number("angularRadius")
                        && source.appearance == target.integer("appearanceOrdinal")
                        && (float) source.opacity == (float) target.number("opacity");
            }
            assertTrue("the occupied cell's native cloud feed reaches the decoded packet unchanged", agrees);
            Reply frame = sampledCloudFrame(slotDim);
            com.google.gson.JsonObject packetJson = new com.google.gson.JsonParser().parse(received.object("nebulaPayload")).getAsJsonObject();
            com.google.gson.JsonObject frameJson = new com.google.gson.JsonParser().parse(frame.object("details")).getAsJsonObject();
            assertEquals("the decoded cloud payload reaches the actual renderer unchanged",
                    packetJson.getAsJsonArray(String.valueOf(slotDim)), frameJson.getAsJsonArray("cloudInputs"));
            assertEquals("every live cloud received from the occupied cell is emitted", payload.length, frame.integer("nebulae"));
            arrange("stellurgytest space gen-empty").requireOk();
            String emptyCell = findEmptyCell();
            SkyNebulae emptySource = SkyNebulae.of(read("stellurgytest space nebulae " + emptyCell).raw());
            ArrangementFailure.requireArranged("the authored-only fixture cell has no clouds: " + emptySource.raw(),
                    emptySource.seated == 0 && emptySource.drawn == 0);
            // A fresh cell key avoids reusing the populated cell's valid seed/cell cache entry.
            Reply emptySlot = arrange("stellurgytest space ledger-settle " + emptyCell + " 0").requireOk();
            int emptyDim = emptySlot.integer("slotDim");
            long emptyMark = clientMark();
            seat(emptyDim, CELL_CAPTURE_Y);
            ClientEvents.awaitDim(clientEvents(), emptyMark, emptyDim, "the actual occupied cloud-free slot", DIM_CHANGE_BUDGET_TICKS);
            Reply emptyReceived = Reply.of(clientEvents().awaitRecordWithFields(emptyMark, "system_bodies_received",
                    "the native packet for the actual cloud-free slot", FEED_BUDGET_TICKS, "slotDims", String.valueOf(emptyDim)));
            Reply emptyPayload = Reply.of(emptyReceived.object("nebulaPayload"));
            Reply emptyFrame = sampledCloudFrame(emptyDim);
            System.out.println("SKY live empty packet " + emptyReceived.raw());
            assertTrue("an empty occupied cell is sent an explicit empty cloud entry",
                    emptyPayload.has(String.valueOf(emptyDim)) && emptyPayload.arrayLength(String.valueOf(emptyDim)) == 0
                    && emptyFrame.integer("nebulae") == 0 && Reply.of(emptyFrame.object("details")).arrayLength("cloudInputs") == 0);
        } finally {
            try {
                arrange("stellurgytest space gen-reset");
            } catch (Exception ignored) {
                // the generator is a JVM global: a shared client run must not inherit this one
            }
            bot().setRenderDistance(previousRenderDistance);
        }
    }

    /**
     * Native GL pass partitioning over explicit raw sky inputs. The window owns its replicated-data
     * component; it does not replace the connection's store. This method does not test delivery from
     * a server: aPilotNearACloudSeesIt pins that producer/packet/store/render chain separately.
     */
    @dev.stannismod.stellurgy.test.contract.Pins("CON-C14-19")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "BoundarySky#drawNebula",
            at = "len < 1.0E-6D || cloud.angularRadius <= 0.0F || cloud.opacity <= 0.0F",
            replacedBy = "len < 1.0E-6D || cloud.angularRadius <= 0.0F || cloud.opacity <= 0.0F || cloud.appearanceOrdinal == Nebula.Appearance.DARK.ordinal()",
            fails = "every appearance is emitted before and after a present-empty update", on = "2026-12-07")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "BoundarySky#drawNebula",
            at = "len < 1.0E-6D || cloud.angularRadius <= 0.0F || cloud.opacity <= 0.0F",
            replacedBy = "len < 1.0E-6D || cloud.angularRadius <= 0.0F || cloud.opacity <= 0.0F || cloud.appearanceOrdinal == Nebula.Appearance.EMISSION.ordinal()",
            fails = "every appearance is emitted before and after a present-empty update", on = "2026-12-07")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "BoundarySky#drawNebula",
            at = "len < 1.0E-6D || cloud.angularRadius <= 0.0F || cloud.opacity <= 0.0F",
            replacedBy = "len < 1.0E-6D || cloud.angularRadius <= 0.0F || cloud.opacity <= 0.0F || cloud.appearanceOrdinal == Nebula.Appearance.REFLECTION.ordinal()",
            fails = "every appearance is emitted before and after a present-empty update", on = "2026-12-07")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "ServerView#acceptSky",
            at = "skyNebulae = Collections.unmodifiableMap(nebulae);",
            replacedBy = "if (nebulae.values().stream().anyMatch(v -> !v.isEmpty())) skyNebulae = Collections.unmodifiableMap(nebulae);",
            fails = "a present-empty sky update removes the previous clouds from the actual backdrop", on = "2026-12-07")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "ServerView#acceptSky",
            at = "skyNebulae = Collections.unmodifiableMap(nebulae);",
            replacedBy = "if (skyNebulae.isEmpty() || skyNebulae.values().stream().anyMatch(v -> !v.isEmpty())) skyNebulae = Collections.unmodifiableMap(nebulae);",
            fails = "every appearance is emitted before and after a present-empty update", on = "2026-12-07")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "BoundarySky#drawBackdrop",
            at = "if (!isDark(cloud)) { drawn += drawNebula(buffer, cloud) ? 1 : 0; } } GlStateManager.enableCull(); }"
                    + " GlStateManager.color(1.0F, 1.0F, 1.0F, STAR_ALPHA); GL11.glCallList(this.glStarList);"
                    + " if (clouds != null && !clouds.isEmpty()) { GlStateManager.disableCull();"
                    + " for (PacketSystemBodiesSync.RenderNebula cloud : clouds) { if (isDark(cloud))",
            replacedBy = "if (isDark(cloud)) { drawn += drawNebula(buffer, cloud) ? 1 : 0; } } GlStateManager.enableCull(); }"
                    + " GlStateManager.color(1.0F, 1.0F, 1.0F, STAR_ALPHA); GL11.glCallList(this.glStarList);"
                    + " if (clouds != null && !clouds.isEmpty()) { GlStateManager.disableCull();"
                    + " for (PacketSystemBodiesSync.RenderNebula cloud : clouds) { if (!isDark(cloud))",
            fails = "the native darkness classification decides each cloud's side of the starfield", on = "2026-12-07")
    @org.junit.Test
    public void cloudAppearancesStraddleStarsAndEmptyUpdatesClearTheBackdrop() throws Exception {
        int previousDistance = bot().setRenderDistance(8).get("previous").getAsInt();
        String window = dev.stannismod.stellurgy.test.trace.SkyCloudInputWindow.class.getName();
        Integer handle = null;
        String ship = null;
        Throwable primaryFailure = null;
        try {
            arrange("stellurgytest space entry-setup 2").requireOk();
            // The class's cell finder is the fixture instrument: both native body sources must be empty.
            Reply settled = arrange("stellurgytest space ledger-settle " + findEmptyCell() + " 0").requireOk();
            ship = settled.text("shipId");
            int dim = settled.integer("slotDim");
            String player = PlayerState.botName(c -> read(c).raw());
            arrange("gamemode spectator " + player);
            long mark = clientEvents().mark();
            arrange("stellurgytest space enter " + player + " " + dim + " 0.5 80 0.5").requireOk();
            ClientEvents.awaitDim(clientEvents(), mark, dim, "the cloud fixture's actual client world", 200);
            handle = Integer.parseInt(bot().invokeStaticInt(window, "open", dim).get("returned").getAsString());
            Reply first = sampledCloudFrame(dim);
            bot().invokeStaticInt(window, "empty", handle);
            Reply empty = sampledCloudFrame(dim);
            bot().invokeStaticInt(window, "populated", handle);
            Reply restored = sampledCloudFrame(dim);
            int appearances = dev.stannismod.stellurgy.universe.Nebula.Appearance.values().length;
            assertEquals("every appearance is emitted before and after a present-empty update",
                    java.util.Arrays.asList(appearances, appearances),
                    java.util.Arrays.asList(first.integer("nebulae"), restored.integer("nebulae")));
            java.util.List<Boolean> ordered = new java.util.ArrayList<>();
            for (Reply frame : java.util.Arrays.asList(first, restored)) {
                java.util.Map<Integer, Boolean> dark = new java.util.LinkedHashMap<>();
                for (Reply classification : frame.elements("classifications"))
                    dark.put(classification.integer("appearance"), classification.bool("dark"));
                java.util.List<String> expected = new java.util.ArrayList<>();
                Reply details = Reply.of(frame.object("details"));
                for (Reply cloud : details.elements("cloudInputs")) {
                    // the producer always writes appearanceOrdinal on every cloud input (the frame
                    // record serialises the renderer's own cloud rows field by field), so an element
                    // without one is not an element this producer makes
                    if (!dark.get(cloud.integer("appearanceOrdinal"))) expected.add("cloud:" + cloud.integer("appearanceOrdinal"));
                }
                expected.add("stars");
                for (Reply cloud : details.elements("cloudInputs")) {
                    // the producer always writes appearanceOrdinal on every cloud input (the frame
                    // record serialises the renderer's own cloud rows field by field), so an element
                    // without one is not an element this producer makes
                    if (dark.get(cloud.integer("appearanceOrdinal"))) expected.add("cloud:" + cloud.integer("appearanceOrdinal"));
                }
                ordered.add(new com.google.gson.Gson().toJsonTree(expected).equals(
                        new com.google.gson.JsonParser().parse(details.raw()).getAsJsonObject().getAsJsonArray("backdropOrder")));
            }
            assertEquals("the native darkness classification decides each cloud's side of the starfield",
                    java.util.Arrays.asList(true, true), ordered);
            Reply cleared = Reply.of(empty.object("details"));
            assertTrue("a present-empty sky update removes the previous clouds from the actual backdrop",
                    empty.integer("nebulae") == 0 && cleared.arrayLength("cloudInputs") == 0
                    && new com.google.gson.JsonParser().parse(cleared.raw()).getAsJsonObject().getAsJsonArray("backdropOrder")
                    .equals(new com.google.gson.JsonParser().parse("[\"stars\"]")));
        } catch (Exception | Error failure) {
            primaryFailure = failure;
            throw failure;
        } finally {
            try {
                if (handle != null) bot().invokeStaticInt(window, "close", handle);
                if (ship != null) arrange("stellurgytest space ledger-forget " + ship).requireOk();
                bot().setRenderDistance(previousDistance);
            } catch (Exception | Error cleanupFailure) {
                if (primaryFailure != null) primaryFailure.addSuppressed(cleanupFailure);
                else throw cleanupFailure;
            }
        }
    }

    /** Class instrument: the next completed native frame, without a predicate on its contents. */
    private Reply sampledCloudFrame(int dimension) throws Exception {
        String window = dev.stannismod.stellurgy.test.trace.SkyFrameWindow.class.getName();
        long mark = clientEvents().mark();
        int handle = Integer.parseInt(bot().invokeStaticInt(window, "open", dimension).get("returned").getAsString());
        try {
            Reply frame = Reply.of(clientEvents().awaitRecordWithFields(mark, "sky_frame_sample",
                    "the next completed frame, irrespective of its cloud contents", 400, "handle", String.valueOf(handle)));
            System.out.println("SKY cloud frame " + frame.raw());
            return frame;
        } finally { bot().invokeStaticInt(window, "close", handle); }
    }

    @dev.stannismod.stellurgy.test.contract.Pins("CON-C14-16")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "BoundarySky#drawBody",
            at = "ApparentSize.halfSizeFor(body.radiusBlocks, len)",
            replacedBy = "ApparentSize.halfSizeFor(body.radiusBlocks * 2.0D, len)",
            fails = "body inputs and clamped sizes reach the submitted billboards", on = "2026-12-08")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "BoundarySky#drawBody",
            at = "ApparentSize.halfSizeFor(body.radiusBlocks, len)",
            replacedBy = "ApparentSize.halfSizeFor(body.radiusBlocks, len * 2.0D)",
            fails = "body inputs and clamped sizes reach the submitted billboards", on = "2026-12-08")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "BoundarySky#drawBody",
            at = "float half = ApparentSize.halfSizeFor(body.radiusBlocks, len);",
            replacedBy = "float half = ApparentSize.halfSizeFor(body.radiusBlocks, len) * 2.0F;",
            fails = "body inputs and clamped sizes reach the submitted billboards", on = "2026-12-08")
    @Test public void clampedSizesReachTheSubmittedBillboards() throws Exception {
        ClampSkyReadings readings = observeClampedBillboards();
        assertEquals("body inputs and clamped sizes reach the submitted billboards", readings.expectedGeometry, readings.actualGeometry);
    }

    @dev.stannismod.stellurgy.test.contract.Pins("CON-C14-16")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "BoundarySky#drawBody",
            at = "Tessellator.getInstance().draw();",
            replacedBy = "GlStateManager.colorMask(false, false, false, false); Tessellator.getInstance().draw(); GlStateManager.colorMask(true, true, true, true);",
            fails = "clamped bodies stay visible and leave the sky edges alone", on = "2026-12-08")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "BoundarySky#drawBody",
            at = "float half = ApparentSize.halfSizeFor(body.radiusBlocks, len);",
            replacedBy = "float half = ApparentSize.halfSizeFor(body.radiusBlocks, len) * 100.0F;",
            fails = "clamped bodies stay visible and leave the sky edges alone", on = "2026-12-08")
    @Test public void clampedBodiesStayVisibleWithoutCoveringTheSkyEdges() throws Exception {
        ClampSkyReadings readings = observeClampedBillboards();
        assertEquals("clamped bodies stay visible and leave the sky edges alone", readings.expectedPixels, readings.actualPixels);
    }

    private static final class ClampSkyReadings {
        private final JsonObject expectedGeometry = new JsonObject();
        private final JsonObject actualGeometry = new JsonObject();
        private final JsonObject expectedPixels = new JsonObject();
        private final JsonObject actualPixels = new JsonObject();
    }

    /**
     * Class instrument: real POIs in an otherwise empty cell, native feed, raw law/vertex readings and PNGs.
     * Upper-frame pixels exclude the labels placed below the billboard. No verdict about size is made here.
     * Positive-distance clamp regions and a radius-free marker; the zero-bearing case is separate.
     */
    private ClampSkyReadings observeClampedBillboards() throws Exception {
        ClampSkyReadings readings = new ClampSkyReadings();
        String artifactPrefix = "clamp_" + java.util.UUID.randomUUID();
        botName = PlayerState.botName(c -> read(c).raw());
        arrange("gamemode spectator " + botName);
        arrange("stellurgytest space entry-setup 2").requireOk();
        String fixtureCell = findEmptyCell();
        int dimension = arrange("stellurgytest space occupy " + fixtureCell).requireOk().integer("slotDim");
        boolean previousHud = bot().setHudHidden(true).get("previous").getAsBoolean();
        int previousDistance = bot().setRenderDistance(SKY_RENDER_DISTANCE).get("previous").getAsInt();
        scenario().requireArranged("the framebuffer was enabled before this client booted",
                bot().setFramebuffer(true).get("previous").getAsBoolean());
        try {
            BufferedImage empty = capture(dimension, CELL_CAPTURE_Y, 0F, 0F, artifactPrefix + "_empty");
            int w = empty.getWidth(), h = empty.getHeight();
            int[] edgeX = {0, w - 1, 0, w - 1};
            int[] edgeY = {0, 0, h / 2 - 1, h / 2 - 1};
            com.google.gson.JsonArray expectedEdges = new com.google.gson.JsonArray();
            boolean nonWhiteEdge = false;
            for (int i = 0; i < edgeX.length; i++) {
                int color = empty.getRGB(edgeX[i], edgeY[i]);
                expectedEdges.add(color);
                nonWhiteEdge |= color != 0xFFFFFFFF;
            }
            scenario().requireArranged("the empty sky is observable rather than an opaque-white FBO clear", nonWhiteEdge);
            long distanceChartBlocks = dev.stannismod.stellurgy.space.GalacticCoord.CELL / 8;
            double[] radiusChartBlocks = {distanceChartBlocks * ApparentSize.NEAR_RATIO * 2D,
                    distanceChartBlocks * ApparentSize.FAR_RATIO / 2D, 0D};
            String[] regions = {"maximum", "minimum", "marker"};
            for (int i = 0; i < regions.length; i++) {
                String region = regions[i];
                arrange("stellurgytest sky-fixture clear-pois " + fixtureCell).requireOk();
                double radiusEarths = radiusChartBlocks[i] / dev.stannismod.stellurgy.util.AstronomicalBodyHelper.EARTH_RADIUS_BLOCKS;
                long encodedRadius = Math.round(radiusEarths * dev.stannismod.stellurgy.util.AstronomicalBodyHelper.EARTH_RADIUS_BLOCKS);
                String kind = i == 2 ? "STATION_SLOT" : "GAS_GIANT";
                long mark = clientEvents().mark();
                arrange("stellurgytest space add-poi " + fixtureCell + " 0 0 " + distanceChartBlocks
                        + " " + kind + " -1 0 " + radiusEarths).requireOk();
                clientEvents().awaitMatching(mark, "system_bodies_received", reply -> {
                    for (String event : Events.records(reply)) {
                        JsonObject payload = new com.google.gson.JsonParser().parse(Reply.of(event).object("bodyPayload")).getAsJsonObject();
                        if (!payload.has(String.valueOf(dimension))) continue;
                        com.google.gson.JsonArray bodies = payload.getAsJsonArray(String.valueOf(dimension));
                        if (bodies.size() == 1) {
                            JsonObject body = bodies.get(0).getAsJsonObject();
                            if (body.get("radiusBlocks").getAsLong() == encodedRadius
                                    && body.get("localZ").getAsLong() == distanceChartBlocks) return true;
                        }
                    }
                    return false;
                }, "the arranged radius and direction", "the new fixture radius reaches the native client's body store", FEED_BUDGET_TICKS);
                Reply frame = sampledCloudFrame(dimension);
                String[] bodies = frame.objectArray("billboards");
                JsonObject expected = new JsonObject(), actual = new JsonObject();
                expected.addProperty("drawnCount", 1);
                expected.addProperty("radiusChartBlocks", encodedRadius);
                expected.addProperty("distanceChartBlocks", distanceChartBlocks);
                actual.addProperty("drawnCount", bodies.length);
                if (bodies.length == 1) {
                    JsonObject body = new com.google.gson.JsonParser().parse(bodies[0]).getAsJsonObject();
                    expected.add("halfWidthSkyUnits", body.get("lawHalfSizeSkyUnits"));
                    expected.add("halfHeightSkyUnits", body.get("lawHalfSizeSkyUnits"));
                    actual.add("radiusChartBlocks", body.get("lawRadiusChartBlocks"));
                    actual.add("distanceChartBlocks", body.get("lawDistanceChartBlocks"));
                    double minX = Double.POSITIVE_INFINITY, maxX = Double.NEGATIVE_INFINITY;
                    double minY = Double.POSITIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY;
                    for (com.google.gson.JsonElement vertex : body.getAsJsonArray("vertices")) {
                        double x = vertex.getAsJsonArray().get(0).getAsDouble(), y = vertex.getAsJsonArray().get(1).getAsDouble();
                        minX = Math.min(minX, x); maxX = Math.max(maxX, x);
                        minY = Math.min(minY, y); maxY = Math.max(maxY, y);
                    }
                    if (minX <= maxX && minY <= maxY) {
                        actual.addProperty("halfWidthSkyUnits", (maxX - minX) / 2D);
                        actual.addProperty("halfHeightSkyUnits", (maxY - minY) / 2D);
                    }
                }
                readings.expectedGeometry.add(region, expected);
                readings.actualGeometry.add(region, actual);
                BufferedImage image = capture(dimension, CELL_CAPTURE_Y, 0F, 0F, artifactPrefix + "_" + region);
                if (i == 0) {
                    com.google.gson.JsonArray actualEdges = new com.google.gson.JsonArray();
                    for (int point = 0; point < edgeX.length; point++) actualEdges.add(image.getRGB(edgeX[point], edgeY[point]));
                    readings.expectedPixels.add("maximumEdges", expectedEdges);
                    readings.actualPixels.add("maximumEdges", actualEdges);
                } else {
                    readings.expectedPixels.addProperty(region + "Visible", true);
                    boolean visible = false;
                    if (bodies.length == 1) {
                        JsonObject body = new com.google.gson.JsonParser().parse(bodies[0]).getAsJsonObject();
                        scenario().requireArranged("the native billboard centre has a readable projection: " + body,
                                body.get("projectionResolved").getAsBoolean());
                        int upper = (int) Math.floor(body.get("centrePixelY").getAsDouble());
                        scenario().requireArranged("the aimed billboard centre lies inside the screenshot: " + body,
                                upper > 0 && upper < h);
                        visible = diffCount(empty, image, 0, w, 0, upper) > 0;
                    }
                    readings.actualPixels.addProperty(region + "Visible", visible);
                }
                System.out.println("SKY_CLAMP " + region + " " + frame.raw());
            }
            System.out.println("SKY_CLAMP_GEOMETRY " + readings.expectedGeometry + " => " + readings.actualGeometry);
            System.out.println("SKY_CLAMP_PIXELS " + readings.expectedPixels + " => " + readings.actualPixels);
            return readings;
        } finally {
            arrange("stellurgytest sky-fixture clear-pois " + fixtureCell).requireOk();
            arrange("stellurgytest tp 0 " + botName).requireOk();
            arrange("stellurgytest space release " + fixtureCell).requireOk();
            bot().setHudHidden(previousHud);
            bot().setRenderDistance(previousDistance);
        }
    }

    /**
     * A cell that belongs to no system, asked of the universe rather than assumed.
     *
     * <p>This test supplies the whole contents of its cell itself, so its arrangement needs a cell the
     * generator has put NOTHING in — otherwise the "before" captures already hold somebody else's
     * planets and every difference below is attributed to the wrong cause. Emptiness is read with the
     * feed's own predicate: {@code skyBodiesAt} is the union of the owning system's bodies and the
     * cell's own, which {@code cell-info} reports as {@code systemBodies} and {@code bodiesAt}, so both
     * must be zero.</p>
     *
     * <p>The search DOUBLES its distance instead of stepping by a territory, and that is the point: a
     * territory's width is a property of the active generator, and the moment this test writes it down
     * it inherits an assumption that expires. Doubling reaches past any width there will ever be — it
     * only has to stop before {@code Integer.MAX_VALUE}, because the probe parses a sector as an int
     * and would SILENTLY answer about cell 0/0/0 for anything wider. Which is why the echoed
     * {@code cellKey} is checked against the cell that was asked for.</p>
     */
    private String findEmptyCell() throws Exception {
        StringBuilder tried = new StringBuilder();
        for (long sy = 4096L; sy > 0L && sy <= Integer.MAX_VALUE; sy *= 2L) {
            CellInfo info = CellInfo.atSector(c -> read(c).raw(), 0L, sy, 0L);
            assertEquals("cell-info must answer about the very cell it was asked about, or the sector"
                            + " overflowed the probe's int parse and it silently answered about the"
                            + " origin: " + info.raw(),
                    "0_" + sy + "_0", info.cellKey);
            int system = info.systemBodyCount;
            int here = info.bodiesAtCount;
            tried.append(" 0/").append(sy).append("/0=").append(system).append('+').append(here);
            if (system == 0 && here == 0) {
                return "0 " + sy + " 0";
            }
        }
        throw new AssertionError("no cell within the probe's int-sized sector range is free of bodies,"
                + " so this test has nowhere to arrange its own system; tried (systemBodies+bodiesAt):"
                + tried);
    }

    private static int intField(String json, String name) {
        assertTrue("cell-info must report " + name + ": " + json, Reply.of(json).has(name));
        return Reply.of(json).integer(name);
    }

    // ------------------------------------------------- the CLIENT's own ordered event log ---------
    //
    // Every link this class waits for happens on the CLIENT — a world rebuilt, a sky packet applied,
    // a frame drawn — so the log read here is the client's, reached through the harness bot rather
    // than through the server probe the shared `serverEvents()` helper wraps. The three reads below are
    // local on purpose: the shared client base is not this group's to edit.

    /** How long a client dimension change is given. A world teardown + rebuild, not a value settling. */
    private static final int DIM_CHANGE_BUDGET_TICKS = 400;
    /** How long one sky broadcast is given to reach this client after the registration that causes it. */
    private static final int FEED_BUDGET_TICKS = 400;
    /** How long the renderer is given to draw a frame that differs from the one before it. */
    private static final int SKY_FRAME_BUDGET_TICKS = 400;

    /** How long a teleport this test issues is given to reach the CLIENT and be applied there. */
    private static final int POS_LOOK_BUDGET_TICKS = 200;

    /**
     * The client event log's sequence, taken BEFORE the stimulus — and refused unless a recorder is
     * actually subscribed, because an empty log afterwards would otherwise read as "it never
     * happened" when the truth is "nobody was listening".
     */
    private long clientMark() throws Exception {
        return clientEvents().mark();
    }

    /** Every client record of {@code type} at or after {@code mark}, in order, as the raw reply. */
    private String clientRecords(long mark, String type) throws Exception {
        return clientEvents().since(mark, type);
    }

    /**
     * Wait until the client log since {@code mark} satisfies {@code holds}, or fail naming the link
     * and printing what the client DID record.
     *
     * <p>Every link here is a predicate over the whole reply rather than a substring — a frame drawn
     * in one particular dim, a feed that carries every body of a system, a count at a floor — which
     * is what {@link Events#awaitMatching} is for. This stays as a named local because the budget and
     * the {@code holds}/{@code what} pair are how the eight call sites below read.</p>
     *
     * @param what a player-facing sentence for what this link means, used in the failure
     */
    private String awaitClientLog(long mark, String type, Events.Condition holds, String what,
                                  int budgetTicks) throws Exception {
        return clientEvents().awaitMatching(mark, type, holds, "matching this link", what,
                budgetTicks);
    }

    /** The payload fragment that pins a sky record to one dimension. */
    private static String dimNeedle(int dim) {
        return "\"dim\":" + dim + ",";
    }

    /**
     * Whether any RECORD in a {@code since} reply carries every one of {@code needles} and, when
     * {@code field} is non-null, an integer {@code field} at or above {@code atLeast}.
     *
     * <p>The records come from {@link Events#recordsContainingAll}, which reads the reply's parsed
     * {@code events} array — so an envelope key ({@code count}, {@code from}, {@code dropped}) can
     * never be mistaken for a payload one. This class used to split the reply itself and skip the
     * leading chunk by hand; six other copies of that loop had no such guard.</p>
     */
    private static boolean anyRecord(String sinceReply, String field, int atLeast,
                                     String... needles) {
        for (String record : Events.recordsContainingAll(sinceReply, needles)) {
            if (field == null) {
                return true;
            }
            double value = Events.number(record, field);
            if (!Double.isNaN(value) && value >= atLeast) {
                return true;
            }
        }
        return false;
    }

    /** The LAST record of a {@code since} reply carrying every one of {@code needles}, or "" when
     *  none does. Records are in order, and a sky frame is recorded only when what it drew CHANGED,
     *  so the last one is what the client is drawing now. */
    private static String lastRecordWith(String sinceReply, String... needles) {
        java.util.List<String> matching = Events.recordsContainingAll(sinceReply, needles);
        return matching.isEmpty() ? "" : matching.get(matching.size() - 1);
    }

    /** The integer {@code field} of one record, or -1 when it carries none. */
    private static int lastInt(String record, String field) {
        double value = Events.number(String.valueOf(record), field);
        return Double.isNaN(value) ? -1 : (int) value;
    }

    // ------------------------------------------------------------------------------------ helpers

    /**
     * One body's three legs: it appeared where the server said it is, it covers the aimed centre, and
     * aiming at it does not look like aiming at empty sky.
     *
     * @param discRadius   the billboard's expected radius as a fraction of the frame height
     * @param sampleRadius half-size of the centre sample box, inside that disc
     */
    private void assertBodyDrawn(int index, BufferedImage beforeFrame, BufferedImage afterFrame,
                                 BufferedImage emptyFrame) {
        int w = afterFrame.getWidth();
        int h = afterFrame.getHeight();
        double discRadius = discRadiusOf(index);
        double sampleRadius = discRadius / 2.0;
        float[] aim = aimAt(local(index, 0), local(index, 1), local(index, 2));
        String where = "body " + index + " (" + cellBodies[index][3] + " at "
                + Math.round(Math.sqrt(
                        (double) local(index, 0) * local(index, 0)
                                + (double) local(index, 1) * local(index, 1)
                                + (double) local(index, 2) * local(index, 2)))
                + " blocks, aim yaw=" + aim[0] + " pitch=" + aim[1] + ")";

        long appeared = diffCount(beforeFrame, afterFrame, 0, w, 0, (int) (0.62 * h));
        long minBillboard = Math.round(0.25 * Math.PI * Math.pow(discRadius * h, 2));
        assertTrue("registering the cell's bodies must change what the client draws towards " + where
                + "; changed=" + appeared + "px, required>=" + minBillboard + " ("
                + kept("before_body" + index + ".png") + " vs "
                + kept("after_body" + index + ".png") + ")", appeared >= minBillboard);

        int box = (int) (sampleRadius * h);
        double centreChanged = diffFraction(beforeFrame, afterFrame,
                w / 2 - box, w / 2 + box, h / 2 - box, h / 2 + box);
        assertTrue("the billboard must cover the frame centre when the camera is on the bearing the"
                + " SERVER reports for " + where + "; centre=" + pct(centreChanged),
                centreChanged >= BILLBOARD_COVERS_CENTRE);

        double vsEmpty = diffFraction(afterFrame, emptyFrame,
                w / 2 - box, w / 2 + box, h / 2 - box, h / 2 + box);
        assertTrue("aiming at " + where + " must not look like aiming at empty sky; centre difference="
                + pct(vsEmpty), vsEmpty >= BILLBOARD_COVERS_CENTRE);
    }

    /**
     * The billboard's expected radius as a fraction of the frame HEIGHT: its half-size (which falls
     * with the body's own distance, clamped at both ends) subtends {@code atan(half / BODY_DISTANCE)}
     * on a 70-degree vertical FOV. Used only to SIZE sample boxes; every assertion is still about what
     * the client actually drew, so a build that drew nothing fails whatever the box is.
     */
    private double discRadiusOf(int index) {
        return Math.toDegrees(Math.atan(
                ApparentSize.halfSizeFor(radiusBlocks(index), distanceOf(index)) / 90.0)) / 70.0;
    }

    /** How far the configured body {@code index} is from the settled ship, in blocks. */
    private double distanceOf(int index) {
        double dx = local(index, 0);
        double dy = local(index, 1);
        double dz = local(index, 2);
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** One component of a configured body's local offset (its direction from the settled ship). */
    private long local(int index, int axis) {
        return Long.parseLong(cellBodies[index][axis]);
    }

    /**
     * The client look ({@code yaw}, {@code pitch}) that points a camera along {@code (dx,dy,dz)}.
     * Minecraft's view vector is {@code (-sin(yaw)cos(pitch), -sin(pitch), cos(yaw)cos(pitch))}, which
     * inverts to this; {@code BoundarySky} places a billboard along the raw direction in world axes, so
     * the two meet only if both conversions are right.
     */
    private static float[] aimAt(long dx, long dy, long dz) {
        double len = Math.sqrt((double) dx * dx + (double) dy * dy + (double) dz * dz);
        float yaw = (float) Math.toDegrees(Math.atan2(-(double) dx, (double) dz));
        float pitch = (float) -Math.toDegrees(Math.asin(dy / len));
        return new float[] {yaw, pitch};
    }

    /** How many bodies the CLIENT store holds for {@code slotDim}. */
    private static int countBodies(String clientBodies, int slotDim) {
        int start = clientBodies.indexOf(slotDim + "=[");
        if (start < 0) {
            return 0;
        }
        int end = clientBodies.indexOf(']', start);
        String list = end < 0 ? clientBodies.substring(start) : clientBodies.substring(start, end);
        int count = 0;
        int at = list.indexOf("RenderBody{");
        while (at >= 0) {
            count++;
            at = list.indexOf("RenderBody{", at + 1);
        }
        return count;
    }

    /** How many bodies the SERVER's own feed carries for {@code slotDim}; -1 when the dim is absent. */
    private static int feedBodyCount(String json, int slotDim) {
        for (String entry : Reply.of("the system-bodies feed", json).objectArray(FEED)) {
            Reply cell = Reply.of("one feed entry", entry);
            // absence is the answer: this walks a LIST looking for one cell, and an entry
            // that carries no slot dim is not the one being looked for.
            if (cell.integerOr(SLOT_DIM, Integer.MIN_VALUE) == slotDim) {
                return cell.integer(BODY_COUNT);
            }
        }
        return -1;
    }

    /** Put the player at a known altitude in {@code dim} through the production transfer path. */
    private void seat(int dim, int y) throws Exception {
        String enter = arrange("stellurgytest space enter " + botName + " " + dim + " 0.5 " + y + " 0.5").raw();
        assertTrue("space enter must succeed: " + enter, Reply.of(enter).ok());
    }

    /**
     * The client's OWN copy of the render feed: what the store held after the last packet it took.
     * Each packet replaces the store wholesale, so the latest arrival record IS the store's content;
     * "" when this client has taken none.
     */
    private String clientBodies() throws Exception {
        String rec = Events.lastRecord(clientEvents().since(0, "system_bodies_received"));
        return rec == null ? "" : Events.text(rec, "stored");
    }

    /**
     * Aim the real client, let it render, capture, and copy the PNG out of the harness game dir (which
     * is deleted at teardown). Gates on the MEASURED look, never on elapsed ticks.
     */
    private BufferedImage capture(int dim, int y, float yaw, float pitch, String name) throws Exception {
        // ORDERED, not polled — and the ordering is the whole of it. Vanilla's
        // `NetHandlerPlayClient.handlePlayerPosLook` ends in `setPositionAndRotation`, so a teleport
        // packet still in flight OVERWRITES the client's yaw and pitch, and `seat()` is a teleport.
        // Both of the loops that used to stand here were written for that race and neither could
        // survive it: `setLook` is never re-sent, so a packet arriving after it left the aim poll
        // re-reading a rotation nothing was going to change again, and the altitude poll would have
        // accepted any reading inside a 21-block band. What handles the race is putting the
        // teleport's own arrival BEFORE the aim, which is a link and cannot be missed.
        //
        // Measured 2026-09-13, ten captures in one unloaded run: exactly ONE pos-look applied per
        // `seat()`, already applied before either loop's first read, and both loops exited on poll
        // one every time. So the variability the old comment described was not reproduced here, and
        // what the loops were actually doing was hiding this dependency rather than handling it.
        // The altitude matters as much as the look: the overworld sky is drawn against the
        // atmosphere density AT the viewer's height, so an unpinned altitude silently changes the
        // control frame from "thin air, dark sky, stars" to "thick air, bright noon sky". That drift
        // is what made an earlier version of this test pass and fail on identical code.
        long seatMark = clientMark();
        seat(dim, y);
        clientEvents().await(seatMark, "client_pos_look_applied",
                "the capture teleport must be APPLIED on the client before the look is set — a"
                        + " pos-look still in flight overwrites the aim", POS_LOOK_BUDGET_TICKS);
        // AIM LAST, and that ordering is the finding, not a tidy-up. The old shape aimed, polled
        // until the rotation read back right, and only THEN re-seated — and the re-seat's own
        // pos-look carries the SERVER's copy of the rotation, which is whatever the client last
        // reported. Putting a teleport after the aim therefore un-aims it unless the client has
        // already told the server where it is looking, and what bought that was nothing in the
        // comment: it was the two ticks the first poll iteration happened to spend. Written out on
        // the run that measured it: with the polls removed and the order left alone, the zenith
        // capture came back looking at `0.0/-0.0` against a wanted `0.0/-90.0` — the horizon
        // instead of straight up — while the old aim assertion, standing above the re-seat, had
        // passed. With nothing following the aim, no packet can overwrite it.
        bot().setLook(yaw, pitch);

        // ONE read, of both things, after the last thing that can change either.
        JsonObject state = bot().reportState();
        float gotPitch = state.get("playerPitch").getAsFloat();
        float gotYaw = state.get("playerYaw").getAsFloat();
        double clientY = state.get("playerY").getAsDouble();
        System.out.println("[boundarysky] " + name + " dim=" + dim + " y=" + y
                + " look=" + gotYaw + "/" + gotPitch + " (wanted " + yaw + "/" + pitch + ")"
                + " clientY=" + clientY);
        assertTrue("the client must actually be looking at " + yaw + "/" + pitch
                        + " when the frame is captured — the teleport landed before the aim was"
                        + " set and nothing follows it, so a wrong look here is not a race. got "
                        + state,
                Math.abs(gotPitch - pitch) < LOOK_LANDED_DEG
                        && Math.abs(wrapDegrees(gotYaw - yaw)) < LOOK_LANDED_DEG);
        assertTrue("the client must be back at the capture altitude " + y + " before the frame is taken,"
                + " got " + clientY, clientY > y - 20 && clientY <= y + 1);
        // Re-hide immediately before the capture: a toast can arrive at any tick, and vanilla draws
        // toasts outside the hideGUI gate, so only a fresh drain guarantees a clean frame.
        bot().setHudHidden(true);
        // Re-assert the sky gate AT capture time and read the field back. Setting it once at the start
        // would leave every later frame trusting that nothing overwrote it, and a closed gate produces
        // a frame that is empty for a reason that has nothing to do with the renderer under test.
        JsonObject gate = bot().setRenderDistance(SKY_RENDER_DISTANCE);
        assertEquals("the sky pass gate must be open when the frame is captured: " + gate,
                SKY_RENDER_DISTANCE, gate.get("renderDistance").getAsInt());
        // No advance before the capture: what is wanted is that at least one frame ran with the final
        // settings, and `screenshot` captures at the END of the next frame the client renders — drawn
        // after both settings above were applied. (The sky's own event is an EDGE and could not have
        // served: a steady sky draws frame after frame and records none of them.)
        JsonObject shot = bot().screenshot(name);
        assertTrue("screenshot must land on disk: " + shot, shot.get("exists").getAsBoolean());
        assertTrue("screenshot must come from the framebuffer, not an undefined back buffer: " + shot,
                shot.get("framebuffer").getAsBoolean());
        Path dst = TestArtefacts.keepCopy(SCREENSHOTS, name + ".png", Paths.get(shot.get("path").getAsString()));
        BufferedImage image = ImageIO.read(new File(dst.toString()));
        assertTrue("screenshot must decode: " + dst, image != null);
        return image;
    }

    private static float wrapDegrees(float degrees) {
        float d = degrees % 360f;
        if (d >= 180f) d -= 360f;
        if (d < -180f) d += 360f;
        return d;
    }

    /** The most common colour in a region — the frame's own background, whatever colour it happens to be. */
    private static int modalColour(BufferedImage img, int x0, int x1, int y0, int y1) {
        Map<Integer, Integer> counts = new HashMap<Integer, Integer>();
        int best = 0;
        int bestCount = -1;
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                int rgb = img.getRGB(x, y) & 0xFFFFFF;
                Integer prior = counts.get(rgb);
                int next = prior == null ? 1 : prior + 1;
                counts.put(rgb, next);
                if (next > bestCount) {
                    bestCount = next;
                    best = rgb;
                }
            }
        }
        return best;
    }

    private static long differsCount(BufferedImage img, int x0, int x1, int y0, int y1, int reference) {
        long hits = 0;
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                if (channelDelta(img.getRGB(x, y), reference) > DIFF) hits++;
            }
        }
        return hits;
    }

    private static double differsFrom(BufferedImage img, int x0, int x1, int y0, int y1, int reference) {
        long area = (long) (x1 - x0) * (y1 - y0);
        return area == 0 ? 0 : (double) differsCount(img, x0, x1, y0, y1, reference) / area;
    }

    private static int channelDelta(int p, int q) {
        int dr = Math.abs(((p >> 16) & 0xFF) - ((q >> 16) & 0xFF));
        int dg = Math.abs(((p >> 8) & 0xFF) - ((q >> 8) & 0xFF));
        int db = Math.abs((p & 0xFF) - (q & 0xFF));
        return Math.max(dr, Math.max(dg, db));
    }

    /** Pixels whose colour differs by more than {@link #DIFF} on any channel. */
    private static long diffCount(BufferedImage a, BufferedImage b, int x0, int x1, int y0, int y1) {
        long hits = 0;
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                if (channelDelta(a.getRGB(x, y), b.getRGB(x, y)) > DIFF) hits++;
            }
        }
        return hits;
    }

    private static double diffFraction(BufferedImage a, BufferedImage b, int x0, int x1, int y0, int y1) {
        long area = (long) (x1 - x0) * (y1 - y0);
        return area == 0 ? 0 : (double) diffCount(a, b, x0, x1, y0, y1) / area;
    }

    /** A one-line summary of a frame, so a failure says what was actually captured. */
    private static String describe(BufferedImage img) {
        int bg = modalColour(img, 0, img.getWidth(), 0, img.getHeight());
        return "[" + img.getWidth() + "x" + img.getHeight() + " modal=" + rgb(bg)
                + " nonBackground=" + pct(differsFrom(img, 0, img.getWidth(), 0, img.getHeight(), bg)) + "]";
    }

    private static String rgb(int colour) {
        return "(" + ((colour >> 16) & 0xFF) + "," + ((colour >> 8) & 0xFF) + "," + (colour & 0xFF) + ")";
    }

    private static String pct(double fraction) {
        return Math.round(fraction * 1000) / 10.0 + "%";
    }
}
