package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.Weapons;
import dev.stannismod.stellurgy.test.contract.LegacyWitness;
import org.junit.After;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * The step that was missing: <b>nobody names the target.</b>
 *
 * <p>Everything the gun system could do before this class needed a human in the loop — a linker, a
 * console, a probe. A battery could track what it was told about and could not notice anything. The
 * sensor is the block that closes that, and these two tests are the two things it has to be true of:
 * it finds a hostile on its own, and it cannot hold everything equally well.</p>
 *
 * <h3>Each test carries its own control</h3>
 * <p>"The gun fired" is worthless on its own — a gun fires for a dozen reasons. So the first test
 * watches the SAME battery and the SAME zombie with acquisition switched off and then on, and the
 * second watches the same pair through a listening sensor and then an illuminating one. Only the one
 * variable moves, and the state before it moves is asserted rather than assumed. What the sensor saw
 * is read off its own per-sweep record ({@code sensor_swept}); what the gun decided, off its own fire
 * decision; and that it fired ON THE ACQUISITION, off the round's own record.</p>
 *
 * <h3>Why the site is roofed and floored</h3>
 * <p>A zombie in daylight burns, and a burning body is a beacon — it would sail over any lock
 * threshold and turn the second test green for exactly the wrong reason. Building a box removes the
 * question rather than relying on the world's clock.</p>
 */
public class FireControlSensorTest extends AbstractSharedServerTest {
    private dev.stannismod.stellurgy.test.FixtureSite pictureSite;

    /**
     * INV-FCS-18/19/23/25 wiring: two real sensors hold a white contact, one sensor is shot out,
     * and the surviving source still supplies the same installation's measured picture. The shot
     * crosses the complete sensor block in one tick; its energy exceeds the whole installation's
     * measured strength. The public event's spend must agree with the picture's accumulated fraction.
     * This does not exercise a player's GUI input or a ship's shield.
     */
    @Test
    @dev.stannismod.stellurgy.test.contract.Pins({"INV-FCS-18", "INV-FCS-19", "INV-FCS-23", "INV-FCS-25"})
    @dev.stannismod.stellurgy.test.contract.Wait(shape = dev.stannismod.stellurgy.test.contract.Wait.Shape.WINDOW,
            at = "ticks -> GameTicks.advance(client(), GameTicks.server(), ticks)",
            why = "The verdict is the change in appearance count across two scan intervals, not a state awaited after a settle.")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "TacticalPictures#structureHit",
            at = "ownSpent += touch.budgetSpent;",
            replacedBy = "ownSpent += 0;",
            fails = "INV-FCS-25 spent", on = "2026-11-04")
    public void theWholePictureAndActualHitSpendReachTheInstallation() throws Exception {
        config("enableFireControlSensor", "true");
        config("fireControlSensorRadius", "16");
        dev.stannismod.stellurgy.test.FixtureSite location = site();
        pictureSite = location;
        int x = location.x;
        int y = location.y;
        int z = location.z;
        int dim = location.dim;
        long beginning = events.mark();
        for (int node = 0; node < 3; node++) {
            String block = node == 1 ? "stellurgy:weaponConsole" : "stellurgy:fireControlSensor";
            assertTrue("picture fixture node=" + node,
                    arrange("stellurgytest place " + dim + " " + (x + node) + " " + y + " " + z
                            + " " + block).bool("placed"));
        }
        assertTrue("the measured body has a support",
                arrange("stellurgytest place " + dim + " " + x + " " + (y - 1) + " " + (z + 8)
                        + " minecraft:stone").bool("placed"));
        arrange("summon minecraft:armor_stand " + (x + 0.5D) + " " + y + " " + (z + 8.5D));
        int interval = read("stellurgytest config get fireControlSensorScanIntervalTicks")
                .requireOk().integer("value");
        String subject = spawnedBodySubject(beginning, x + 0.5D, z + 8.5D, interval);
        String appeared = events.awaitRecordWithFields(beginning, "tactical_picture",
                "a measured white subject enters the installation picture", interval * 3,
                "edge", "ContactAppeared", "classification", "WHITE", "subject", subject);
        String anchor = Events.text(appeared, "observerAnchor");
        assertEquals("INV-FCS-19 game-thread publication", "true", Events.text(appeared, "gameThread"));
        dev.stannismod.stellurgy.test.Window<String> refreshWindow = dev.stannismod.stellurgy.test.Window.over(
                () -> events.since(beginning, "tactical_picture"), client(), GameTicks.server(),
                ticks -> GameTicks.advance(client(), GameTicks.server(), ticks), interval * 2);
        assertEquals("INV-FCS-19 refresh is no appearance", 0.0D,
                refreshWindow.change(reply -> Events.recordsWhereAll(reply,
                        "edge", "ContactAppeared", "subject", subject).size()), 0.0D);
        Reply before = read("stellurgytest sensor picture " + dim + " " + (x + 2) + " " + y + " " + z)
                .requireOk();
        assertTrue("INV-FCS-18 white contact reaches the full picture",
                before.holdsElement("contacts", "subject", subject));
        double strength = before.number("fullStrength");
        assertTrue("the actual installation has a strength measurement", strength > 0);
        long impact = events.mark();
        int energy = (int) Math.ceil(strength * 2.0D);
        long shot = act("stellurgytest shot fire " + dim + " " + (x + 0.5D) + " " + (y + 0.5D)
                + " " + (z + 8.5D) + " 0 0 -16 " + energy + " 2").requireOk().longInteger("id");
        events.awaitRecordWithFields(impact, "shot_ended", "the admitted round reports its ending",
                Weapons.SUBJECT_TICKS, "shot", Long.toString(shot));
        String hit = events.awaitRecordWithFields(impact, "ship_condition", "the victim announces the hit",
                Weapons.SUBJECT_TICKS, "edge", "HitTaken", "observerAnchor", anchor);
        assertTrue("INV-FCS-25 spent actual structural energy", Events.number(hit, "structureSpent") > 0);
        assertEquals("INV-FCS-25 original muzzle survives flight", z + 8.5D, Events.number(hit, "launchZ"), 0.0D);
        Reply after = read("stellurgytest sensor picture " + dim + " " + (x + 2) + " " + y + " " + z)
                .requireOk();
        Reply held = null;
        for (Reply candidate : after.elements("contacts")) {
            // The producer always writes a subject on every contact row: the picture serialises
            // each track's subject id unconditionally.
            if (subject.equals(candidate.text("subject"))) {
                held = candidate;
            }
        }
        assertTrue("INV-FCS-18 another sensor keeps the subject", held != null);
        double spent = 0;
        for (String report : Events.recordsWhereAll(events.since(impact, "ship_condition"),
                "edge", "HitTaken", "observerAnchor", anchor)) {
            spent += Events.number(report, "structureSpent") + Events.number(report, "shieldSpent");
        }
        int reports = Events.recordsWhereAll(events.since(impact, "ship_condition"),
                "edge", "HitTaken", "observerAnchor", anchor).size();
        // A sum of quotients versus a quotient of sums: four roundings per reported contribution.
        double roundoff = Math.ulp(Math.max(1.0D, spent / strength)) * 4 * (reports + 1);
        assertEquals("INV-FCS-25 handed-off fraction", spent / strength, held.number("damageFraction"), roundoff);
        assertEquals("INV-FCS-23 a damaged sensor is not the hull's mass fraction", "DEGRADED",
                Reply.of(after.object("subsystems")).text("SENSORS"));
    }

    @After
    public void removePictureFixture() throws Exception {
        if (pictureSite == null) {
            return;
        }
        dev.stannismod.stellurgy.test.FixtureSite location = pictureSite;
        arrange("kill @e[type=armor_stand,x=" + location.x + ",y=" + location.y
                + ",z=" + (location.z + 8) + ",r=2]");
        arrange("stellurgytest fill " + location.dim + " " + location.x + " " + location.y + " " + location.z
                + " " + (location.x + 4) + " " + location.y + " " + location.z + " minecraft:air").requireOk();
        arrange("stellurgytest fill " + location.dim + " " + location.x + " " + (location.y - 1)
                + " " + (location.z + 8) + " " + location.x + " " + (location.y - 1)
                + " " + (location.z + 8) + " minecraft:air").requireOk();
        pictureSite = null;
    }

    /**
     * INV-FCS-26 wiring: physical disconnection and reconnection cannot erase an observed act.
     */
    @Test
    @dev.stannismod.stellurgy.test.contract.Pins("INV-FCS-26")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "TacticalPictureData#inherit",
            at = "destination.mergeMemory(memory, tick);", replacedBy = "",
            fails = "INV-FCS-26 split keeps", on = "2026-11-04")
    public void disconnectingAndRejoiningSensorsRetainsTheInstallationsObservedActs() throws Exception {
        config("enableFireControlSensor", "true");
        config("fireControlSensorRadius", "16");
        dev.stannismod.stellurgy.test.FixtureSite location = site();
        pictureSite = location;
        String coordinates = location.dim + " " + location.x + " " + location.y + " " + location.z;
        long beginning = events.mark();
        for (int node = 0; node < 5; node++) {
            arrange("stellurgytest place " + location.dim + " " + (location.x + node) + " " + location.y
                    + " " + location.z + " stellurgy:fireControlSensor").requireOk();
        }
        arrange("stellurgytest place " + location.dim + " " + location.x + " " + (location.y - 1)
                + " " + (location.z + 8) + " minecraft:stone").requireOk();
        arrange("summon minecraft:armor_stand " + (location.x + 0.5D) + " " + location.y
                + " " + (location.z + 8.5D));
        int interval = read("stellurgytest config get fireControlSensorScanIntervalTicks").requireOk().integer("value");
        String subject = spawnedBodySubject(beginning, location.x + 0.5D, location.z + 8.5D, interval);
        events.awaitRecordWithFields(beginning, "tactical_picture", "a measured body is held",
                interval * 3, "edge", "ContactAppeared", "classification", "WHITE", "subject", subject);
        long launch = events.mark();
        act("stellurgytest shot fire " + location.dim + " " + (location.x + 0.5D) + " " + (location.y + 0.5D)
                + " " + (location.z + 8.5D) + " 0 0 -1 1 1").requireOk();
        events.awaitRecordWithFields(launch, "tactical_picture", "the seen launch establishes remembered hostility",
                2, "edge", "ClassChanged", "subject", subject, "to", "RED");
        for (boolean connected : new boolean[]{false, true, false, true}) {
            long change = events.mark();
            arrange("stellurgytest place " + location.dim + " " + (location.x + 2) + " " + location.y + " "
                    + location.z + (connected ? " stellurgy:fireControlSensor" : " minecraft:air")).requireOk();
            events.awaitRecordWithFields(change, "subsystem_network_rebuilt", "the edited network rebuilds",
                    interval * 2, "domain", "Weapon", "dim", Integer.toString(location.dim));
            assertRememberedRed(read("stellurgytest sensor picture " + coordinates).requireOk(), subject,
                    "INV-FCS-26 split keeps left");
            assertRememberedRed(read("stellurgytest sensor picture " + location.dim + " " + (location.x + 4)
                            + " " + location.y + " " + location.z).requireOk(), subject,
                    "INV-FCS-26 split keeps right");
        }
    }

    private void assertRememberedRed(Reply picture, String subject, String verdict) {
        String classification = null;
        for (Reply contact : picture.elements("contacts")) {
            // The producer always writes a subject on every contact row: the picture serialises
            // each track's subject id unconditionally.
            if (subject.equals(contact.text("subject"))) {
                classification = contact.text("classification");
            }
        }
        assertEquals(verdict, "RED", classification);
    }

    /** Read the arranged body's identity, so a white terrain return cannot stand in for it. */
    private String spawnedBodySubject(long mark, double x, double z, int interval) throws Exception {
        String joined = events.awaitMatching(mark, "entity_joined_world", reply -> {
            for (String record : Events.recordsWhere(reply, "cls", "EntityArmorStand")) {
                if (Events.number(record, "x") == x && Events.number(record, "z") == z) return true;
            }
            return false;
        }, "the arranged armor stand's coordinates", "the scenario body joins this world", interval);
        for (String record : Events.recordsWhere(joined, "cls", "EntityArmorStand")) {
            if (Events.number(record, "x") == x && Events.number(record, "z") == z) {
                String uuid = Events.text(record, "uuid");
                assertTrue("the body join instrument records its identity", uuid != null);
                return "entity:" + uuid;
            }
        }
        throw new AssertionError("the matched body join must be present in the recorded reply");
    }

    /**
     * This class's own site, clear of every other server test's.
     */
    private static final int X = 9400, Y = 80, Z = 9400;

    /**
     * Where a contact is comfortably lockable by listening alone.
     */
    private static final int NEAR_TARGET = 18;

    /**
     * Far enough that a cool body's own radiance no longer resolves it.
     */
    private static final int FAR_TARGET = 60;

    /**
     * Controller + four barrels + two cooling jackets; the controller is not a part.
     */
    private static final int PARTS = 6;

    private final Events events =
            new Events(c -> read(c).raw(), ticks -> GameTicks.advance(client(), GameTicks.server(), ticks), evictionReports());

    /**
     * Each key this scenario has set, with the value it held before; emptied by {@link #restoreConfig}.
     */
    private final java.util.Map<String, String> configBefore = new java.util.LinkedHashMap<>();

    /**
     * Game rules this scenario changed, with the value each held before — restored in {@code @After}.
     */
    private final java.util.Map<String, String> gameRulesBefore = new java.util.LinkedHashMap<>();

    /**
     * A battery nobody has told anything acquires a hostile that walks into range, and stops doing
     * so the moment acquisition is switched off — which is what says the sensor is the reason.
     */
    @LegacyWitness(prose = "with {@code enableFireControlSensor} taken out of the sensor's gate"
            + " ({@code TileFireControlSensor#update} at {@code if (!StellurgyConfiguration.getCurrentConfig().enableFireControlSensor)}), this fails at \"the sensor went on running with"
            + " acquisition switched off — no `sensor_gate_refused` carrying pos = 9401,80,9400 and sensor = false"
            + " was recorded within 600 ticks\" (re-taken 2026-10-03 after the war switch was removed from the same"
            + " gate, with the condition made never-true at run time). The off window's \"fired at"
            + " something nobody named it\" is downstream of that link and was not reached by it: a round in the"
            + " window needs an acquisition, which needs a sweep past a gate the link proves refused.")
    @LegacyWitness(prose = "with {@code TileFireControlSensor#publishCurrent} at {@code state.setAcquiredTrack(contacts.get(0), world.getTotalWorldTime(), hold);} publishing the contact as the"
            + " network's named target ({@code setTargetEntity}) instead of as an acquisition, this fails at \"the"
            + " gun fired, but not on an acquisition — something else gave it a target: {...acquired:false...}\""
            + " (2026-09-30).")
    @Test
    public void aSensorAcquiresAHostileThatNobodyNamed() throws Exception {
        int base = X;
        buildSite(base);
        long built = events.markInstrumented();
        buildBattery(base);
        Weapons.awaitAssembled(events, built, base, Y, Z, PARTS,
                "the gun never assembled, so its silence would say nothing");
        Reply gun = read(base);
        assertTrue("something has already given this gun a target — then nothing below is about"
                + " acquisition: " + gun, !gun.bool("hasTarget"));

        // The control first: the same battery, the same target, acquisition switched off.
        // The refusal below is recorded on the EDGE into refusing, so the sensor must have been running
        // when the flag is switched off, or the edge is already behind the mark.
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("acquisition was already"
                + " switched off before this scenario switched it off, so its refusal edge lies behind"
                + " the mark", "true".equals(read("stellurgytest config get enableFireControlSensor")
                .requireOk("read enableFireControlSensor").text("value")));
        long off = events.mark();
        config("enableFireControlSensor", "false");
        spawnZombie(base + NEAR_TARGET);
        charge(base);
        // The sensor's own gate says it refused: switched off is a decision production takes in the
        // sensor's tick, before any sweep, and the refusal is the record this waits on. It names the
        // flag it read.
        events.awaitRecordWithFields(off, "sensor_gate_refused",
                "the sensor went on running with acquisition switched off — the config flag does not"
                        + " disable the mechanic", Weapons.SUBJECT_TICKS,
                "pos", Weapons.at(base + 1, Y, Z), "sensor", "false");
        Reply silent = read(base);
        assertTrue("a battery with acquisition disabled is holding a contact anyway: " + silent,
                !silent.bool("acquired"));

        // One variable moves.
        long on = events.mark();
        config("enableFireControlSensor", "true");
        events.awaitMatching(on, "sensor_swept",
                reply -> hasContactAt(reply, base + 1),
                "at the sensor, holding a contact", "the sensor never found the zombie standing "
                        + NEAR_TARGET + " blocks in front of it", Weapons.SUBJECT_TICKS);

        charge(base);
        String fired = Weapons.awaitFired(events, on, base, Y, Z,
                "the battery never fired on a target its own sensor was holding: " + read(base));
        assertEquals("the gun fired, but not on an acquisition — something else gave it a target: "
                + fired, "true", Events.text(fired, "acquired"));

        // Only now can the off window's silence be read: a gun with nothing to shoot never asks the
        // fire question, so its fire recorder is first proved live by the round just fired.
        java.util.List<String> whileOff = Weapons.firedSince(events, off, base, Y, Z);
        whileOff.removeIf(round -> Events.number(round, "seq") >= on);
        assertTrue("a battery with acquisition disabled fired at something nobody named it — the"
                + " config flag does not disable the mechanic (marks " + off + ".." + on + "): "
                + whileOff, whileOff.isEmpty());
    }

    /**
     * The trade the whole passive/active split exists for: a cool body far enough away is SEEN by a
     * listening sensor and cannot be held well enough to shoot at. Illuminating it holds it — and
     * that is the only thing that changes between the two halves of this test.
     *
     * <p>"The battery fired on a contact it cannot hold" is downstream of the two lock verdicts and was
     * not reached by either inversion: with the lock refusing and every other input shown satisfied,
     * the gun is refused in the tick it asks.</p>
     */
    @LegacyWitness(prose = "one inversion per line, 2026-09-30:"
            + " <ul>"
            + " <li>{@code TargetTrack.isLocked} ({@code TargetTrack.java:88}) answering true: fails at \"a cool"
            + " body at 60 blocks was locked by listening alone ... {...quality:0.038...locked:true...}\".</li>"
            + " <li>{@code TileTurret.isLockedWellEnoughToFire} ({@code TileTurret.java:539-546}) answering"
            + " true: fails at \"the gun's own lock gate called a contact at 60 blocks, heard by listening"
            + " alone, held well enough to shoot at: {...permitted:true...locked:true,cooldown:0,heat:0...}\".</li>"
            + " <li>the lock conjunct deleted from {@code TileTurret.canFireNow} ({@code TileTurret.java:441}):"
            + " fails at \"the battery was permitted to fire on a contact it cannot hold, with the lock the"
            + " only input against it ... {...permitted:true...locked:false,cooldown:0,heat:0...}\"."
            + " Re-taken 2026-10-03, after the war switch left both the record and the decision filter"
            + " {@code onlyTheLockOpen}: with {@code TileTurret#canFireNow} at"
            + " {@code && isLockedWellEnoughToFire()} deleted, it fails at the same verdict on"
            + " \"{...permitted:true,drive:WORKING,operable:true,energy:20000,friendly:false,locked:false,"
            + " cooldown:0,heat:0,caller:auto}\".</li>"
            + " <li>{@code TileFireControlSensor.isEmitting} ({@code TileFireControlSensor.java:297}) answering"
            + " false: fails at \"an actively illuminating sensor must be emitting ... {...mode:ACTIVE,"
            + " emitting:false}\".</li>"
            + " </ul>")
    @Test
    public void aCoolTargetTooFarToHoldByListeningIsHeldByIlluminating() throws Exception {
        int base = X + 200;
        buildSite(base);
        config("enableFireControlSensor", "true");
        config("fireControlSensorRadius", "96.0");
        config("fireControlSensorLockQualityToFire", "0.25");
        config("fireControlSensorActiveLockQuality", "0.95");
        long built = events.markInstrumented();
        buildBattery(base);
        Weapons.awaitAssembled(events, built, base, Y, Z, PARTS, "the gun never assembled");

        long listening = events.mark();
        spawnZombie(base + FAR_TARGET);
        charge(base);

        // Listening. It hears the zombie and cannot resolve it.
        String heard = events.awaitMatching(listening, "sensor_swept",
                reply -> hasContactAt(reply, base + 1),
                "at the sensor, holding a contact", "the listening sensor did not even detect the"
                        + " zombie, so nothing below is about the LOCK", Weapons.SUBJECT_TICKS);
        String firstHeard = contactSweepsAt(heard, base + 1).get(0);
        assertEquals("a cool body at " + FAR_TARGET + " blocks was locked by listening alone — then"
                        + " illuminating buys nothing and the mode is decoration: " + firstHeard,
                "false", Events.text(firstHeard, "locked"));

        // The gun follows the contact and asks the fire question on it. The decision that counts is
        // one taken with every OTHER input to it satisfied — no friend, the gun whole,
        // its drive working, no cooldown, no heat, and a charge worth a shot — because any of those
        // refusing would make "not permitted" true whatever the lock gate says. The record carries
        // each of them, so the arrangement is read off the decision itself rather than assumed.
        int perShot = read(base).integer("energyPerShot");
        String decisions = events.awaitMatching(listening, "turret_fire_decided",
                reply -> !onlyTheLockOpen(reply, base, perShot).isEmpty(),
                "taken on target with every input but the lock satisfied",
                "the gun never asked the fire question on the sensor's contact with everything but the"
                        + " lock in its favour, so nothing below is about the lock", Weapons.SUBJECT_TICKS);
        String refused = onlyTheLockOpen(decisions, base, perShot).get(0);
        assertEquals("the gun's own lock gate called a contact at " + FAR_TARGET + " blocks, heard by"
                        + " listening alone, held well enough to shoot at: " + refused, "false",
                Events.text(refused, "locked"));
        assertEquals("the battery was permitted to fire on a contact it cannot hold, with the lock the"
                        + " only input against it: a poor track must mean tracking without shooting: " + refused,
                "false", Events.text(refused, "permitted"));
        assertTrue("the battery fired on a contact it cannot hold: " + read(base),
                Weapons.firedSince(events, listening, base, Y, Z).isEmpty());

        // Same sensor, same zombie, same distance — it switches the light on.
        long active = events.mark();
        arrange("stellurgytest sensor charge 0 " + (base + 1) + " " + Y + " " + Z).requireOk("charge the sensor");
        arrange("stellurgytest sensor mode 0 " + (base + 1) + " " + Y + " " + Z + " active")
                .requireOk("switch the sensor to active");

        String lit = events.awaitMatching(active, "sensor_swept",
                reply -> !Events.recordsWhereAll(reply, "pos", Weapons.at(base + 1, Y, Z),
                        "locked", "true").isEmpty(),
                "at the sensor, locked", "illuminating did not produce a lock on the same target at"
                        + " the same range", Weapons.SUBJECT_TICKS);
        String locked = Events.recordsWhereAll(lit, "pos", Weapons.at(base + 1, Y, Z), "locked", "true")
                .get(0);
        assertEquals("an actively illuminating sensor must be emitting — that is its whole price: "
                + locked, "true", Events.text(locked, "emitting"));

        charge(base);
        Weapons.awaitFired(events, active, base, Y, Z,
                "the battery still would not fire once the contact was properly held: " + read(base));
    }

    /**
     * The automatic fire decisions of the gun at {@code (gx, Y, Z)} taken with every input other than
     * the lock satisfied, oldest first. The inputs are the record's own fields: the
     * friend-or-foe answer, the build, the drive, the raw cooldown and heat of a gun that has not fired
     * yet, and a charge of at least one shot's price (the gun's own {@code energyPerShot}).
     */
    /**
     * A sensor sweeps once every {@code fireControlSensorScanIntervalTicks} ticks — the configured
     * number is the gap between two sweeps, which is what its description promises a player.
     *
     * <p>Read off the sweeps themselves: {@code sensor_swept} is written by every sweep (the RETURN of
     * {@code TileFireControlSensor.sweep}), stamped with the tick of the world the sensor stands in, so
     * the gap between two consecutive records at this sensor's position IS the period — no sample of
     * anything, no budget deciding. The interval is set to 7, not left at the shipped 10, so an answer
     * that merely equals the default cannot pass. A bare sensor on a held chunk is enough: the sweep
     * does not depend on a gun, a target or power (a passive sensor pays nothing).</p>
     */
    @LegacyWitness(prose = "with {@code TileFireControlSensor#update} at {@code scanCooldown = Math.max(1, StellurgyConfiguration.getCurrentConfig().fireControlSensorScanIntervalTicks) - 1;}"
            + " set to the interval rather than {@code interval - 1} (the shape it had before), this fails with \"a sensor configured"
            + " to sweep every 7 ticks swept at gaps [8,8,8]\" (2026-09-30).")
    @Test
    public void aSensorSweepsExactlyOncePerConfiguredInterval() throws Exception {
        int sx = X + 400;
        int interval = 7;
        config("fireControlSensorScanIntervalTicks", String.valueOf(interval));
        arrange("stellurgytest chunk warmup 0 " + ((sx - 16) >> 4) + " " + ((Z - 16) >> 4) + " "
                + ((sx + 16) >> 4) + " " + ((Z + 16) >> 4)).requireOk("warm the sensor's chunk");
        arrange("stellurgytest chunk forceload 0 " + (sx >> 4) + " " + (Z >> 4)).requireOk("hold the sensor's chunk");
        fill(sx - 2, Y - 1, Z - 2, sx + 2, Y + 2, Z + 2, "minecraft:air");

        long placed = events.markInstrumented();
        place("stellurgy:fireControlSensor", sx, Y, Z);
        String at = sx + "," + Y + "," + Z;
        // A deadline for the link, not a verdict: four sweeps at seven ticks is under thirty ticks.
        String swept = events.awaitMatching(placed, "sensor_swept",
                reply -> Events.recordsWhere(reply, "pos", at).size() >= 4,
                "four sweeps at " + at, "the sensor never swept four times", 40 * interval);
        java.util.List<String> sweeps = Events.recordsWhere(swept, "pos", at);
        StringBuilder gaps = new StringBuilder();
        boolean allExact = true;
        // The first sweep follows placement at a phase the registration sets; the gaps AFTER it are
        // the cadence, so they start from the first record.
        for (int i = 1; i < sweeps.size(); i++) {
            long gap = (long) Events.number(sweeps.get(i), "tick") - (long) Events.number(sweeps.get(i - 1), "tick");
            gaps.append(i == 1 ? "" : ",").append(gap);
            allExact &= gap == interval;
        }
        assertTrue("a sensor configured to sweep every " + interval + " ticks swept at gaps [" + gaps
                + "]: " + swept, allExact);
    }

    private static java.util.List<String> onlyTheLockOpen(String reply, int gx, int perShot) {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (String decision : Events.recordsWhereAll(reply, "pos", Weapons.at(gx, Y, Z), "caller", "auto",
                "friendly", "false", "operable", "true", "drive", "WORKING",
                "cooldown", "0", "heat", "0")) {
            if (Events.number(decision, "energy") >= perShot) {
                out.add(decision);
            }
        }
        return out;
    }

    /**
     * Whether the sweeps of the sensor at {@code (sx, Y, Z)} in {@code reply} include one holding a contact.
     */
    private static boolean hasContactAt(String reply, int sx) {
        return !contactSweepsAt(reply, sx).isEmpty();
    }

    private static java.util.List<String> contactSweepsAt(String reply, int sx) {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (String sweep : Events.recordsWhere(reply, "pos", Weapons.at(sx, Y, Z))) {
            if (Events.number(sweep, "contacts") > 0) {
                out.add(sweep);
            }
        }
        return out;
    }

    // ---- scenario construction

    /**
     * A gun and a sensor, touching, which is all it takes to be one network: no cable, no console.
     * The sensor is the only thing here that was not already possible.
     */
    private void buildBattery(int bx) throws Exception {
        place("stellurgy:turret", bx, Y, Z);
        for (int i = 1; i <= 4; i++) {
            place("stellurgy:gunBarrel", bx, Y + i, Z);
        }
        place("stellurgy:gunCooling", bx, Y, Z + 1);
        place("stellurgy:gunCooling", bx, Y, Z - 1);
        place("stellurgy:fireControlSensor", bx + 1, Y, Z);
        arrange("stellurgytest sensor charge 0 " + (bx + 1) + " " + Y + " " + Z).requireOk("charge the sensor");
    }

    /**
     * A floored, roofed, cleared corridor: no daylight, no terrain in the line of fire, no falling.
     */
    private void buildSite(int bx) throws Exception {
        int far = bx + FAR_TARGET + 12;
        // A roofed corridor is a dark room, and a dark room breeds contacts nobody put there. The
        // only thing this battery is allowed to notice is the zombie this test spawns.
        gameRule("doMobSpawning", "false");
        arrange("stellurgytest chunk warmup 0 " + ((bx - 16) >> 4) + " " + ((Z - 16) >> 4) + " "
                + ((far + 16) >> 4) + " " + ((Z + 16) >> 4)).requireOk("warm the corridor's chunks");
        fill(bx - 4, Y, Z - 4, far, Y + 6, Z + 4, "minecraft:air");
        fill(bx - 4, Y - 1, Z - 4, far, Y - 1, Z + 4, "minecraft:stone");
        fill(bx - 4, Y + 7, Z - 4, far, Y + 7, Z + 4, "minecraft:stone");
        // Everything has to keep ticking, including the zombie at the far end.
        for (int cx = (bx - 16) >> 4; cx <= (far + 16) >> 4; cx++) {
            arrange("stellurgytest chunk forceload 0 " + cx + " " + (Z >> 4)).requireOk("hold a chunk");
        }
    }

    private void spawnZombie(int bx) throws Exception {
        Reply resp = arrange("stellurgytest entity spawn 0 " + (bx + 0.5D) + " " + Y + " " + (Z + 0.5D)
                + " minecraft:zombie");
        assertTrue("could not spawn the target: " + resp, resp.bool("spawned"));
    }

    /**
     * Set a config key for this scenario, remembering what it held the FIRST time this scenario
     * touched it. The server is shared by every class in the fork, so a radius or a lock floor left
     * behind is a different sensor in whatever runs next.
     */
    private void config(String key, String value) throws Exception {
        if (!configBefore.containsKey(key)) {
            configBefore.put(key, read("stellurgytest config get " + key).requireOk("read " + key)
                    .text("value"));
        }
        arrange("stellurgytest config set " + key + " " + value).requireOk("set " + key);
    }

    /**
     * Set a game rule for this scenario, remembering what it held the first time. Read through the
     * probe's data form: vanilla's {@code /gamerule} answers with a chat line.
     */
    private void gameRule(String rule, String value) throws Exception {
        if (!gameRulesBefore.containsKey(rule)) {
            gameRulesBefore.put(rule, read("stellurgytest gamerule get " + rule).requireOk("read " + rule)
                    .text("value"));
        }
        arrange("gamerule " + rule + " " + value);
        assertEquals("the game rule did not take: ", value,
                read("stellurgytest gamerule get " + rule).requireOk("read " + rule).text("value"));
    }

    /**
     * Put back every key and game rule this scenario set, to what it held before it touched it.
     */
    @After
    public void restoreConfig() throws Exception {
        for (java.util.Map.Entry<String, String> key : configBefore.entrySet()) {
            Reply restored = arrange("stellurgytest config set " + key.getKey() + " " + key.getValue())
                    .requireOk("restore " + key.getKey());
            System.out.println("[config] restored " + restored);
        }
        configBefore.clear();
        for (java.util.Map.Entry<String, String> rule : gameRulesBefore.entrySet()) {
            arrange("gamerule " + rule.getKey() + " " + rule.getValue());
            assertEquals("a game rule was not put back: " + rule.getKey(), rule.getValue(),
                    read("stellurgytest gamerule get " + rule.getKey()).requireOk("read " + rule.getKey())
                            .text("value"));
        }
        gameRulesBefore.clear();
    }

    private void charge(int bx) throws Exception {
        arrange("stellurgytest turret charge 0 " + bx + " " + Y + " " + Z).requireOk("charge the gun");
    }

    // ---- probes

    private Reply read(int bx) throws Exception {
        return read("stellurgytest turret read 0 " + bx + " " + Y + " " + Z).requireOk("read the gun");
    }

    private void fill(int x1, int y1, int z1, int x2, int y2, int z2, String block) throws Exception {
        arrange("stellurgytest fill 0 " + x1 + " " + y1 + " " + z1 + " " + x2 + " " + y2 + " " + z2 + " "
                + block).requireOk("fill with " + block);
    }

    private void place(String block, int x, int y, int z) throws Exception {
        Reply placed = arrange("stellurgytest place 0 " + x + " " + y + " " + z + " " + block);
        assertTrue("failed to place " + block + " at " + x + "," + y + "," + z + ": " + placed,
                placed.bool("placed"));
    }
}
