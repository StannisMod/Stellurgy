package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.contract.Pins;

import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.Weapons;
import dev.stannismod.stellurgy.test.contract.LegacyWitness;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.weapon.TurretMechanism;
import org.junit.Test;
import org.valkyrienskies.mod.common.ships.chunk_claims.ShipChunkAllocator;

import java.util.List;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * A gun with nothing attached to it.
 *
 * <p>No cable, no console, no network — the configuration a player who has just built their first
 * turret is in, and the one a design that leans on a control network is most likely to leave broken.
 * Everything asserted here is about that gun alone: that its numbers come from what was built around
 * it, that it fires at what it was pointed at, and that it stops firing for reasons it states. If a
 * later wave makes any of this depend on a network being present, these go red — which is the point
 * of writing them before the network has a console at all.</p>
 *
 * <p>Every wait is on the gun's own records ({@code MixinTileTurretEvents}): the build it counted,
 * the mount's arrival, the fire decision, the round that left, the launch that was refused.</p>
 */
public class TurretStandaloneTest extends AbstractSharedServerTest {

    /** This class's own site, clear of the other server scenarios. */
    private static final int X = 9400, Y = 80, Z = 9400;

    /** The reference gun's part count: four barrels, two feeds, two cooling jackets. */
    private static final int PARTS = 8;

    /**
     * Inside the region Valkyrien Skies allocates ship blocks in, DERIVED from the allocator rather
     * than written down here.
     *
     * <p>It was a literal (block X 5 120 400) until the shipyard moved out to make room for the
     * universe's cell bound, and the literal then named ordinary world coordinates: the gun placed
     * there was not aboard anything, it assembled and ticked exactly as a gun on the ground should,
     * and the test reported that as production having stopped waiting. Where the shipyard IS belongs
     * to the allocator; what this test claims is only what a gun inside it, owned by no ship, may
     * do.</p>
     * A constant: an int.
     */
    private static final int SHIPYARD_X =
            (ShipChunkAllocator.CHUNK_X_START << 4) + 400;

    /** This class's reader of the server's ordered event log. */
    private final Events events =
            new Events(c -> read(c).raw(), ticks -> GameTicks.advance(client(), GameTicks.server(), ticks), evictionReports());

    @LegacyWitness(prose = "with {@code TileTurret#update} at {@code if (!onTarget || isHoldingFire() || !canFireNow())}'s automatic path made to return before"
            + " {@code launch}, this fails with \"a gun with a target, a charge and no network never fired — no"
            + " `turret_fired` carrying pos = 9400,80,9400 was recorded within 600 ticks\". 2026-09-30.")
    @LegacyWitness(prose = "with {@code GunSpec.getMuzzleSpeed} ({@code GunSpec#getMuzzleSpeed} at {@code return muzzleSpeed;}) answering 0 (the"
            + " operability test reads the field, so the gun still counts itself a gun), this fails at \"a built"
            + " gun must have a muzzle speed: {...operable:true...muzzleSpeed:0.0...}\"; with"
            + " {@code TileTurret#launch} at {@code lastShotId = id;} ({@code lastShotId = id}) removed, it fails at \"a gun that fired must"
            + " name the round it fired: {...shot:-1...}\". 2026-09-30.")
    @Test
    public void aGunWithNoNetworkFiresAtWhatItWasPointedAt() throws Exception {
        int bx = X;
        buildSite(bx);
        long built = events.markInstrumented();
        buildGun(bx);

        Weapons.awaitAssembled(events, built, bx, Y, Z, PARTS,
                "the gun never counted every part placed as one operable gun");
        Reply gun = read(bx);
        assertTrue("a built gun must have a muzzle speed: " + gun, gun.number("muzzleSpeed") > 0.0D);

        charge(bx);
        // A point 40 blocks away, level with the mount: reachable, and nothing of the gun's own is
        // in the way.
        long aimed = events.mark();
        target(bx, (bx + 40.5D) + " " + (Y + 0.5D) + " " + (Z + 0.5D));
        String fired = Weapons.awaitFired(events, aimed, bx, Y, Z,
                "a gun with a target, a charge and no network never fired");
        assertTrue("a gun that fired must name the round it fired: " + fired,
                Events.number(fired, "shot") > 0);
    }

    /**
     * The round is a real one: it exists in the substrate, it is going the way the gun is pointing,
     * and it is worth what the build says it is worth.
     *
     * <p>NOT witnessed: "a gun aimed straight up fired something that is not going up". The attempt —
     * {@code TurretFireControl.java:200} handing the world a direction with its y negated — sent the
     * bore into the gun's own barrel and the line of fire refused it, so the gun never fired and the
     * run ended at the wait for its round. And the two speed verdicts above it leave almost nothing
     * for it to catch alone: a round launched level or downward is FASTER than its muzzle after any
     * ticks of gravity and reds the first of them, so only an upward angle shallower than
     * gravity * age / muzzle speed reaches this line, which depends on the age at the read.</p>
     */
    @LegacyWitness(prose = "with {@code TurretFireControl.fire} ({@code TurretFireControl#fire} at {@code spec.getProjectileMass(), spec.getLifetimeTicks(), spec.getImpactEnergy(),}) made"
            + " to admit the round at half the spec's impact energy, this fails at \"the round is not worth what"
            + " the build says it is worth ... expected:&lt;44&gt; but was:&lt;22&gt;\" (2026-09-29).")
    @LegacyWitness(prose = "with {@code TileTurret#launch} at {@code lastShotId = id;} ({@code lastShotId = id}) removed, this fails"
            + " at \"the gun reported a shot the substrate does not have: {ok:true,present:false...}\" — the fired"
            + " record names round -1 (2026-09-30).")
    @Test
    public void theRoundItFiresIsTheRoundItsBuildDescribes() throws Exception {
        int bx = X + 100;
        buildSite(bx);
        long built = events.markInstrumented();
        buildGun(bx);
        Weapons.awaitAssembled(events, built, bx, Y, Z, PARTS, "the gun never assembled");
        charge(bx);
        Reply gun = read(bx);
        int declaredEnergy = gun.integer("impactEnergy");
        double declaredSpeed = gun.number("muzzleSpeed");

        // Straight up: nothing to hit, so the round is still in the air to be read.
        long aimed = events.mark();
        target(bx, (bx + 0.5D) + " " + (Y + 200.5D) + " " + (Z + 0.5D));
        long shotId = (long) Events.number(Weapons.awaitFired(events, aimed, bx, Y, Z,
                "the gun aimed straight up never fired"), "shot");

        Reply read = read("stellurgytest shot read 0 " + shotId).requireOk("read the round");
        assertTrue("the gun reported a shot the substrate does not have: " + read, read.bool("present"));
        Reply shot = Reply.of("the round", read.object("shot"));
        assertEquals("the round is not worth what the build says it is worth: " + shot,
                declaredEnergy, shot.integer("energy"));
        // Not an equality: by the time a test can read it, the round has been in the air for a few
        // ticks and the world's gravity has been acting on it — which is the substrate doing its
        // job. What is pinned is that it LEFT at the build's muzzle speed and that nothing other
        // than the environment the round itself carries has touched it since. The two small
        // tolerances are float arithmetic over a handful of ticks, not a physical allowance.
        int age = shot.integer("age");
        double speed = shot.number("speed");
        double gravityLoss = shot.number("gravity") * age;
        assertTrue("the round is faster than the build can fire (" + speed + " vs " + declaredSpeed
                + "): " + shot, speed <= declaredSpeed + 1.0E-6D);
        assertTrue("the round is slower than gravity alone can explain (" + speed + " after " + age
                + " ticks, muzzle " + declaredSpeed + "): something other than the declared"
                + " environment is acting on it: " + shot,
                speed >= declaredSpeed - gravityLoss - 1.0E-3D);
        assertTrue("a gun aimed straight up fired something that is not going up: " + shot,
                shot.number("vy") > 0.0D);
    }

    /**
     * A controller with nothing built around it is not a gun and does not fire — and the same
     * controller, given its parts, does, which is what makes its silence evidence.
     */
    @LegacyWitness(prose = "with {@code GunSpec.isOperable} ({@code GunSpec#isOperable} at {@code if (partCount <= 0)}) answering true"
            + " for a build of no parts, this fails at \"a bare controller reports itself operable\" on a"
            + " {@code turret_assembled} reading {@code operable:true, parts:0} (2026-09-29).")
    @LegacyWitness(prose = "with the {@code spec.isOperable()} conjunct deleted from"
            + " {@code TileTurret.canFireNow} ({@code TileTurret#canFireNow} at {@code && spec.isOperable()}), this fails at \"a bare controller, on"
            + " its target, was permitted to fire: {...permitted:true...operable:false...}\" (2026-09-30).")
    @Test
    public void anUnbuiltControllerIsNotAGunAndFiresNothing() throws Exception {
        int bx = X + 200;
        buildSite(bx);
        long placed = events.markInstrumented();
        place("stellurgy:turret", bx, Y, Z);
        String bare = events.awaitRecordWithFields(placed, "turret_assembled",
                "the bare controller never walked its build at all", Weapons.ARRANGEMENT_TICKS,
                "pos", Weapons.at(bx, Y, Z));
        assertEquals("a bare controller reports itself operable: " + bare, "false",
                Events.text(bare, "operable"));

        long aimed = events.mark();
        charge(bx);
        target(bx, (bx + 40.5D) + " " + (Y + 0.5D) + " " + (Z + 0.5D));
        // The bare mount still turns (a spec with no parts keeps the builder's default traverse,
        // GunSpec.Builder), so it reaches its target and asks the fire question there — and that
        // answer is the decision this leg is about. A permitted gun launches in the same tick it is
        // permitted, so "no round up to this decision" is the whole of what it did with it.
        String refused = events.awaitRecordWithFields(aimed, "turret_fire_decided",
                "the bare controller never asked the fire question on its target — then its silence"
                        + " below would be about aiming, not about being unbuilt",
                Weapons.SUBJECT_TICKS, "pos", Weapons.at(bx, Y, Z), "caller", "auto", "operable", "false");
        assertEquals("a bare controller, on its target, was permitted to fire: " + refused,
                "false", Events.text(refused, "permitted"));
        long quiet = events.mark();

        buildParts(bx);
        Weapons.awaitAssembled(events, quiet, bx, Y, Z, PARTS, "the controller, given its parts, never"
                + " counted them");
        String fired = Weapons.awaitFired(events, quiet, bx, Y, Z,
                "the same controller given its parts never fired, so its silence above was not about"
                        + " being unbuilt");
        System.out.println("[control] built-to-fired took " + (long) (Events.number(fired, "tick")
                - Events.number(bare, "tick")) + " ticks from the bare walk");
        List<String> whileBare = Weapons.firedSince(events, aimed, bx, Y, Z);
        whileBare.removeIf(round -> Events.number(round, "seq") >= quiet);
        assertTrue("a bare controller fired something (marks " + aimed + ".." + quiet + "): " + whileBare,
                whileBare.isEmpty());
    }

    /**
     * A dead drive is the one failure that stops the shooting as well as the turning.
     *
     * <p>The gun must be ON TARGET when the drive dies, or this cannot fail: a dead mount does not
     * turn, the automatic path returns on "not on target" before it ever asks whether the drive
     * permits firing, and a gun killed while still pointing the wrong way is silent for that reason
     * alone. So the mount is slewed onto its target with a working drive and NO charge — it then asks
     * the fire question every tick and is refused for want of energy — and only then is the drive
     * killed and the gun charged. The fire decision taken after that, with a dead drive, on target,
     * assembled and charged, is the subject; the same gun given its drive back is the control, and
     * the only thing the two legs differ in is the drive.</p>
     */
    @LegacyWitness(prose = "with {@code TurretDriveState.permitsFiring()} ({@code TurretDriveState#permitsFiring} at {@code return this != DEAD;})"
            + " made to answer true, this fails at \"a gun with a dead drive fired, on target and charged\", on a"
            + " decision reading {@code permitted:true, drive:DEAD, energy:20000} (2026-09-29).")
    @Test
    public void aDeadDriveStopsTheGunFiring() throws Exception {
        int bx = X + 300;
        String at = bx + "," + Y + "," + Z;
        buildSite(bx);
        long built = events.markInstrumented();
        buildGun(bx);
        Reply.of(arrange("stellurgytest turret target 0 " + bx + " " + Y + " " + Z + " " + (bx + 40.5D) + " "
                + (Y + 0.5D) + " " + (Z + 0.5D)).raw()).requireOk("aim the gun at a point 40 blocks along +X");

        // The link that says the gun is assembled, on target and waiting: the automatic path only asks
        // the fire question once the mount answers "on target". The budget is a deadline for the
        // arrangement, not a verdict: a mount that never gets there fails here, loudly, as setup.
        String waiting = events.awaitRecordWithFields(built, "turret_fire_decided",
                "the gun never reached its target with a working drive, so nothing below would be about"
                        + " the drive", 600,
                "pos", at, "caller", "auto", "drive", "WORKING", "operable", "true", "permitted", "false");
        assertEquals("the gun was waiting for something other than energy: " + waiting, 0,
                (int) Events.number(waiting, "energy"));

        Reply killed = Reply.of(arrange("stellurgytest turret drive 0 " + bx + " " + Y + " " + Z + " DEAD").raw())
                .requireOk("kill the drive");
        assertEquals("the drive state was not the one that was set: " + killed, "DEAD",
                killed.text("drive"));

        long charged = events.mark();
        int energy = Reply.of(arrange("stellurgytest turret charge 0 " + bx + " " + Y + " " + Z).raw())
                .requireOk("charge the gun").integer("energy");
        assertTrue("a full charge left the gun empty, so nothing is being refused for the drive's sake",
                energy > 0);

        String decided = events.awaitRecordWithFields(charged, "turret_fire_decided",
                "the gun never took a fire decision with its dead drive and its charge", 200,
                "pos", at, "caller", "auto", "drive", "DEAD", "operable", "true",
                "energy", String.valueOf(energy));
        String fired = events.since(charged, "turret_fired");
        Events.assertInstrumentRan(fired, "turret_fire_events", "no round left a dead-drive gun");
        assertTrue("a gun with a dead drive fired, on target and charged: " + decided + " | " + fired,
                Events.recordsWhere(fired, "pos", at).isEmpty());
        assertEquals("the dead-drive decision was a permission: " + decided, "false",
                Events.text(decided, "permitted"));

        // The control: the same gun, the same target, the same charge, and a working drive.
        long restored = events.mark();
        Reply.of(arrange("stellurgytest turret drive 0 " + bx + " " + Y + " " + Z + " WORKING").raw())
                .requireOk("give the drive back");
        events.awaitRecordWithFields(restored, "turret_fired",
                "the same gun with its drive given back never fired, so the silence above was not the"
                        + " drive's", 200,
                "pos", at, "drive", "WORKING");
    }

    /**
     * A gun whose own hull is in front of the barrel holds fire instead of demolishing it.
     *
     * <p>Every other scenario in this class mounts the gun in open air, which is exactly the
     * arrangement that cannot exhibit the defect this pins: the muzzle sits a few blocks along the
     * aim and nothing asks what is there, so a turret recessed into a hull shells its own ship one
     * round at a time. The hold is read off the gun's own launch being REFUSED after it was permitted
     * — on target, charged — and the same gun with the wall taken away fires.</p>
     */
    @LegacyWitness(prose = "with the line-of-fire refusal in {@code TurretFireControl.muzzleOf}"
            + " ({@code TurretFireControl#muzzleOf} at {@code if (StructureCrossing.isBlocked(world, worldMuzzle,}) disabled, this fails at \"a gun fired into the structure it"
            + " is built into\" (2026-09-29).")
    @Test
    public void aGunWithItsOwnHullInFrontOfTheBarrelHoldsFire() throws Exception {
        int bx = X + 400;
        buildSite(bx);
        long built = events.markInstrumented();
        buildGun(bx);
        Weapons.awaitAssembled(events, built, bx, Y, Z, PARTS, "the gun never assembled");
        charge(bx);

        // A wall across the line of fire, just past where the muzzle sits.
        arrange("stellurgytest fill 0 " + (bx + 6) + " " + (Y - 1) + " " + (Z - 2) + " " + (bx + 7) + " "
                + (Y + 2) + " " + (Z + 2) + " minecraft:stone").requireOk("build the wall");
        long walled = events.mark();
        target(bx, (bx + 40.5D) + " " + (Y + 0.5D) + " " + (Z + 0.5D));
        // The gun PERMITTED to fire — on target, charged — launches in that same tick, so once the
        // permission is recorded the launch's own answer is already in the log beside it.
        events.awaitRecordWithFields(walled, "turret_fire_decided",
                "the gun never got onto its target and was never permitted to fire, so its silence"
                        + " would prove nothing", Weapons.SUBJECT_TICKS,
                "pos", Weapons.at(bx, Y, Z), "caller", "auto", "permitted", "true");
        List<String> intoWall = Weapons.firedSince(events, walled, bx, Y, Z);
        assertTrue("a gun fired into the structure it is built into: " + intoWall, intoWall.isEmpty());
        String refusals = events.since(walled, "turret_launch_refused");
        assertTrue("the gun was permitted and neither fired nor had its launch refused: " + refusals,
                !Events.recordsWhere(refusals, "pos", Weapons.at(bx, Y, Z)).isEmpty());

        // The control: take the wall away and the same gun, same target, fires.
        long cleared = events.mark();
        arrange("stellurgytest fill 0 " + (bx + 6) + " " + (Y - 1) + " " + (Z - 2) + " " + (bx + 7) + " "
                + (Y + 2) + " " + (Z + 2) + " minecraft:air").requireOk("clear the wall");
        Weapons.awaitFired(events, cleared, bx, Y, Z, "with the obstruction gone the gun still refuses"
                + " to fire, so the hold was not about the wall");
    }

    /**
     * A gun standing in the shipyard that NO SHIP OWNS has no place in the world: it is a built gun
     * that runs, and it neither turns toward a world target nor puts a round into the world.
     *
     * <p>Valkyrien Skies keeps ship blocks in a far-off region (block X past ~19 million). A block
     * there that no ship's registry record claims is not aboard anything — it is what a hull leaves
     * behind when its record goes and its chunks stay — and its coordinates are a shipyard address.
     * Read as world coordinates they would aim a bearing and launch a round inside the region every
     * parked hull in the world sits in. The decision is {@code TurretFireControl}'s: such a block has
     * no world position, so there is no bearing to command and no muzzle to fire from.</p>
     *
     * <p>The control is built in the same method at ordinary coordinates: the same eight blocks,
     * placed the same way, turn onto the same target and fire — which is also what proves the aim
     * and fire recorders were live for the silence at the shipyard. The shipyard gun's own refusal
     * to fire is read on the manual trigger, after the gun's own fire check PERMITTED the shot, so
     * the refusal is the launch's and nothing earlier.</p>
     */
    @RedWitness(verdict = "AIM", member = "TurretFireControl#aimDirection",
            at = "worldTarget == null || isRemnant(mountPos, shipId)", replacedBy = "worldTarget == null",
            fails = "a gun in the shipyard that no ship owns was commanded onto a world target",
            on = "2026-10-15")
    @RedWitness(verdict = "FIRE", member = "TurretFireControl#muzzleOf",
            at = "if (isRemnant(mountPos, shipId))", replacedBy = "if (Boolean.FALSE)",
            fails = "a gun in the shipyard that no ship owns put a round into the world",
            on = "2026-10-15")
    @RedWitness(verdict = "the shipyard gun runs", member = "TileTurret#update",
            at = "if (!registered) {",
            replacedBy = "if (dev.stannismod.stellurgy.integration.vs.VSIntegration.isShipyardRemnant(pos,"
                + " dev.stannismod.stellurgy.integration.vs.VSIntegration.shipIdOfBlock(world, pos)))"
                + " { return; } if (!registered) {",
            fails = "the shipyard gun never counted its build",
            on = "2026-10-15")
    @RedWitness(verdict = "the control is commanded", member = "TurretFireControl#aimDirection",
            at = "worldTarget == null || isRemnant(mountPos, shipId)", replacedBy = "true",
            fails = "the control gun was never commanded onto its target",
            on = "2026-10-15")
    @RedWitness(verdict = "the fire check permits the shot", member = "TileTurret#canFireNow",
            at = "return !targetIsFriendly()", replacedBy = "return !manualControl && !targetIsFriendly()",
            fails = "the shipyard gun's own fire check did not permit the shot",
            on = "2026-10-15")
    @Pins("INV-GUN-07")
    @Test
    public void aGunInTheShipyardThatNoShipOwnsNeitherTurnsNorFires() throws Exception {
        int bx = SHIPYARD_X;
        int controlX = X + 600;
        buildSite(bx);
        buildSite(controlX);
        // The subject is a REMNANT: a shipyard block no registry record claims. Measured, not assumed
        // from the coordinate — a ship allocated over this address would make it a ship's block.
        Reply owner = read("stellurgytest vs managed-by 0 " + bx + " " + Y + " " + Z)
                .requireOk("ask which ship owns the shipyard site");
        requireArranged("the shipyard site is owned by a ship, so a gun there is aboard it and not a"
                + " remnant: " + owner, !owner.bool("managed"));
        long placed = events.markInstrumented();
        buildGun(bx);
        buildGun(controlX);
        charge(bx);
        charge(controlX);
        target(bx, (bx + 40.5D) + " " + (Y + 0.5D) + " " + (Z + 0.5D));
        target(controlX, (controlX + 40.5D) + " " + (Y + 0.5D) + " " + (Z + 0.5D));

        // Both guns RUN: each counts its own build. The shipyard gun is a gun like the control.
        Weapons.awaitAssembled(events, placed, controlX, Y, Z, PARTS, "the control gun never assembled");
        Weapons.awaitAssembled(events, placed, bx, Y, Z, PARTS, "the shipyard gun never counted its"
                + " build, so it is not running and its silence below would prove nothing");
        // The control is commanded onto its target — the positive half of the aim verdict, on the
        // same instrument — and then fires, which closes the window the shipyard gun is read over.
        events.awaitRecordWithFields(placed, "turret_aim", "the control gun was never commanded onto"
                        + " its target, so the shipyard gun's lack of a command would prove nothing",
                Weapons.ARRANGEMENT_TICKS, "pos", Weapons.at(controlX, Y, Z), "commanded", "true");
        Weapons.awaitFired(events, placed, controlX, Y, Z, "the control gun never fired, so the"
                + " silence at the shipyard below would prove nothing");

        // AIM: given the same target over the same window, the shipyard gun was never commanded.
        String aim = events.since(placed, "turret_aim");
        Events.assertInstrumentRan(aim, "turret_aim_events", "which guns were commanded onto a target");
        assertTrue("a gun in the shipyard that no ship owns was commanded onto a world target from its"
                        + " shipyard address: " + aim,
                Events.recordsWhereAll(aim, "pos", Weapons.at(bx, Y, Z), "commanded", "true").isEmpty());

        // FIRE: under a hand, the trigger asks the gun's own fire check and then the launch.
        arrange("stellurgytest turret manual 0 " + bx + " " + Y + " " + Z + " true")
                .requireOk("take the shipyard gun under a hand");
        long trigger = events.markInstrumented();
        Reply pulled = act("stellurgytest turret fire 0 " + bx + " " + Y + " " + Z).requireOk("pull the trigger");
        String decided = events.since(trigger, "turret_fire_decided");
        Events.assertInstrumentRan(decided, "turret_fire_events", "whether the trigger was permitted");
        assertTrue("the shipyard gun's own fire check did not permit the shot, so a refusal at the"
                        + " launch could not be told from it: " + decided,
                !Events.recordsWhereAll(decided, "pos", Weapons.at(bx, Y, Z), "permitted", "true",
                        "caller", "manual").isEmpty());
        assertFalse("a gun in the shipyard that no ship owns put a round into the world: " + pulled,
                pulled.bool("fired"));
    }

    /**
     * The manual seam: a gun under a hand chooses no target, obeys the bearing it is given, and fires
     * only when told — on exactly the same conditions the automatic path checks.
     *
     * <p>This is the half of the manned gun that has to exist for the seat and the first-person view
     * to be an addition rather than a rewrite. It is pinned now, while there is nothing driving it,
     * because a seam nobody exercises is a seam that quietly stops working.</p>
     */
    @LegacyWitness(prose = "with a launch inserted in {@code TileTurret#update} at {@code mechanism.tick(spec.getTraverseDegreesPerTick());}'s manual branch whenever"
            + " the mount is on its bearing (a gun under a hand firing on its own), this fails with \"the trigger"
            + " did nothing: {fired:false} state: {...shots:1...manual:true...}\" — the gun had already fired by"
            + " itself and was cooling down when the trigger was pulled. The later \"fired by itself\" verdict was"
            + " therefore not reached on that run, and the return-to-automatic verdicts were not witnessed."
            + " 2026-09-30.")
    @LegacyWitness(prose = "one inversion per verdict, 2026-09-30: with {@code TileTurret.java:422}"
            + " commanding the mount 30 degrees off the bearing it was handed, this fails at \"the mount ignored"
            + " the bearing it was handed: {...yaw:-60.0...} expected:&lt;-90.0&gt;\"; with {@code fireOnce}"
            + " ({@code TileTurret.java:434}) clearing the hand around its own launch, at \"the round that left"
            + " was not the trigger's: [{...manual:false}]\"; with the automatic launch"
            + " ({@code TileTurret.java:191}) made under a hand, at \"the round after the hand let go was still a"
            + " manual one: {...manual:true}\".")
    @Test
    public void aGunUnderManualControlIgnoresItsTargetAndFiresOnlyWhenTold() throws Exception {
        int bx = X + 500;
        buildSite(bx);
        long built = events.markInstrumented();
        buildGun(bx);
        Weapons.awaitAssembled(events, built, bx, Y, Z, PARTS, "the gun never assembled");
        charge(bx);

        // A target it WOULD engage on its own, so "did not fire" is about the mode.
        long taken = events.mark();
        target(bx, (bx + 40.5D) + " " + (Y + 0.5D) + " " + (Z + 0.5D));
        Reply manual = arrange("stellurgytest turret manual 0 " + bx + " " + Y + " " + Z + " true")
                .requireOk("take manual control");
        assertTrue("the gun did not enter manual control: " + manual, manual.bool("manual"));

        // It obeys a hand-given bearing...
        long bearing = events.mark();
        arrange("stellurgytest turret bearing 0 " + bx + " " + Y + " " + Z + " -90 0").requireOk("hand it a bearing");
        String arrived = events.awaitRecordWithFields(bearing, "turret_aim",
                "the mount never arrived at the bearing it was handed", Weapons.SUBJECT_TICKS,
                "pos", Weapons.at(bx, Y, Z), "onTarget", "true", "manual", "true");
        assertEquals("the mount ignored the bearing it was handed: " + arrived, -90.0D,
                Events.number(arrived, "yaw"), TurretMechanism.AIM_TOLERANCE_DEGREES);

        // ...and fires when the trigger is pulled, once per pull.
        long pulled = events.mark();
        Reply shot = act("stellurgytest turret fire 0 " + bx + " " + Y + " " + Z).requireOk("pull the trigger");
        assertTrue("the trigger did nothing: " + shot + " state: " + read(bx), shot.bool("fired"));
        List<String> perPull = Weapons.firedSince(events, pulled, bx, Y, Z);
        assertEquals("one pull fired other than one round: " + perPull, 1, perPull.size());
        assertEquals("the round that left was not the trigger's: " + perPull, "true",
                Events.text(perPull.get(0), "manual"));

        // Nothing left the gun on its own while it was under the hand: judged now that the pull
        // above has proved the fire recorder live, over the window from the target to the pull.
        List<String> onItsOwn = Weapons.firedSince(events, taken, bx, Y, Z);
        onItsOwn.removeIf(round -> Events.number(round, "seq") >= pulled);
        assertTrue("a gun in manual control fired on an assigned target by itself: " + onItsOwn,
                onItsOwn.isEmpty());

        // Returning it to automatic re-engages the target it was given.
        long returned = events.mark();
        arrange("stellurgytest turret manual 0 " + bx + " " + Y + " " + Z + " false").requireOk("hand it back");
        charge(bx);
        String resumed = Weapons.awaitFired(events, returned, bx, Y, Z,
                "the gun never went back to firing on its own");
        assertEquals("the round after the hand let go was still a manual one: " + resumed, "false",
                Events.text(resumed, "manual"));
    }

    // ---- scenario construction

    /**
     * The reference gun: a controller with four barrel sections, two feeds and two cooling jackets
     * around it. Every one of them touches the run, which is all the assembly asks of a build.
     */
    /**
     * INV-GUN-16: on the ground (empty ship id), a firing operable gun's muzzle lies on the ray from
     * the controller block centre along its unit direction at reach + 1.5, with zero inherited
     * velocity, where reach is the maximum Chebyshev axis distance of its member parts from the
     * controller. Generated variable-composition muzzle metadata never supplies this point.
     */
    @Test
    @Pins("INV-GUN-16")
    @RedWitness(member = "TurretFireControl#muzzleOf",
            note = "changed standoff in TurretFireControl.muzzleOf from reach + 1.5D to reach + 0.5D",
            fails = "muzzle point x on centre ray at reach + 1.5", on = "2026-12-26")
    public void onTheGroundAMuzzleSitsOnTheAimRayAtReachPlusOneAndAHalf() throws Exception {
        int dim = site().dim, bx = site().x, by = site().y, bz = site().z;
        assertTrue("muzzle fixture and clear corridor must stay inside own plot",
                plot().containsBox(bx - 10, bz - 8, bx + 24, bz + 8));
        int cx = bx >> 4, cz = bz >> 4;

        try {
            arrange("stellurgytest chunk warmup " + dim + " " + ((bx - 16) >> 4) + " "
                    + ((bz - 16) >> 4) + " " + ((bx + 32) >> 4) + " " + ((bz + 16) >> 4))
                    .requireOk("warm muzzle fixture chunks");
            arrange("stellurgytest chunk forceload " + dim + " " + cx + " " + cz)
                    .requireOk("hold muzzle fixture chunk");
            arrange("stellurgytest fill " + dim + " " + (bx - 10) + " " + (by - 1) + " " + (bz - 8)
                    + " " + (bx + 24) + " " + (by + 10) + " " + (bz + 8) + " minecraft:air")
                    .requireOk("clear muzzle fixture and forward corridor air");
            arrange("stellurgytest fill " + dim + " " + (bx - 4) + " " + (by - 1) + " " + (bz - 4)
                    + " " + (bx + 4) + " " + (by - 1) + " " + (bz + 4) + " minecraft:stone")
                    .requireOk("lay base slab below muzzle fixture");

            long built = events.markInstrumented();
            arrange("stellurgytest place " + dim + " " + bx + " " + by + " " + bz + " stellurgy:turret")
                    .requireOk("place muzzle turret controller").bool("placed");
            for (int i = 1; i <= 4; i++) {
                arrange("stellurgytest place " + dim + " " + bx + " " + (by + i) + " " + bz
                        + " stellurgy:gunbarrel").requireOk("place muzzle barrel").bool("placed");
            }
            arrange("stellurgytest place " + dim + " " + (bx - 1) + " " + by + " " + bz
                    + " stellurgy:gunammofeed").requireOk("place west feed").bool("placed");
            arrange("stellurgytest place " + dim + " " + (bx + 1) + " " + by + " " + bz
                    + " stellurgy:gunammofeed").requireOk("place east feed").bool("placed");
            arrange("stellurgytest place " + dim + " " + bx + " " + by + " " + (bz - 1)
                    + " stellurgy:guncooling").requireOk("place north cooling").bool("placed");
            arrange("stellurgytest place " + dim + " " + bx + " " + by + " " + (bz + 1)
                    + " stellurgy:guncooling").requireOk("place south cooling").bool("placed");

            Weapons.awaitAssembled(events, built, bx, by, bz, 8,
                    "reference muzzle gun never counted its eight parts as an operable gun");
            Reply gun = read("stellurgytest turret read " + dim + " " + bx + " " + by + " " + bz)
                    .requireOk("read assembled muzzle gun");
            assertTrue("reference muzzle gun must be operable", gun.bool("operable"));
            assertEquals("reference muzzle gun parts", 8L, (long) gun.integer("parts"));

            int[] dxs = {0, 0, 0, 0, 1, -1, 0, 0};
            int[] dys = {1, 2, 3, 4, 0, 0, 0, 0};
            int[] dzs = {0, 0, 0, 0, 0, 0, 1, -1};
            int reach = 0;
            for (int i = 0; i < 8; i++) {
                int axisDist = Math.max(Math.abs(dxs[i]), Math.max(Math.abs(dys[i]), Math.abs(dzs[i])));
                reach = Math.max(reach, axisDist);
            }
            assertEquals("independent Chebyshev reach of reference fixture", 4L, (long) reach);

            long mMark = events.markInstrumented();
            arrange("stellurgytest turret target " + dim + " " + bx + " " + by + " " + bz + " "
                    + (bx + 20.5D) + " " + (by + 0.5D) + " " + (bz + 0.5D))
                    .requireOk("aim muzzle gun along clear corridor");
            arrange("stellurgytest turret charge " + dim + " " + bx + " " + by + " " + bz)
                    .requireOk("charge muzzle gun");

            String muzzleRec = events.awaitRecordWithFields(mMark, "turret_muzzle",
                    "a charged operable gun aimed down a clear corridor never formed a muzzle",
                    Weapons.SUBJECT_TICKS, "x", String.valueOf(bx), "y", String.valueOf(by),
                    "z", String.valueOf(bz));
            Events.assertInstrumentRan(events.since(mMark, "turret_muzzle"),
                    "turret_muzzle_events", "muzzleOf return observation point executed");

            assertEquals("ground muzzle ship id must be empty", "", Events.text(muzzleRec, "ship"));
            double dx = Events.number(muzzleRec, "dx");
            double dy = Events.number(muzzleRec, "dy");
            double dz = Events.number(muzzleRec, "dz");
            double dirLen = Math.sqrt(dx * dx + dy * dy + dz * dz);
            assertEquals("muzzle direction unit length", 1.0D, dirLen, 1.0e-6D);

            double standoff = reach + 1.5D;
            double ex = (bx + 0.5D) + dx * standoff;
            double ey = (by + 0.5D) + dy * standoff;
            double ez = (bz + 0.5D) + dz * standoff;
            assertEquals("muzzle point x on centre ray at reach + 1.5", ex,
                    Events.number(muzzleRec, "px"), 1.0e-9D);
            assertEquals("muzzle point y on centre ray at reach + 1.5", ey,
                    Events.number(muzzleRec, "py"), 1.0e-9D);
            assertEquals("muzzle point z on centre ray at reach + 1.5", ez,
                    Events.number(muzzleRec, "pz"), 1.0e-9D);
            assertEquals("ground muzzle inherited motion x is zero", 0.0D,
                    Events.number(muzzleRec, "cx"), 0.0D);
            assertEquals("ground muzzle inherited motion y is zero", 0.0D,
                    Events.number(muzzleRec, "cy"), 0.0D);
            assertEquals("ground muzzle inherited motion z is zero", 0.0D,
                    Events.number(muzzleRec, "cz"), 0.0D);

            Weapons.awaitFired(events, mMark, bx, by, bz,
                    "gun formed a ground muzzle yet never left the trigger with a round");
        } finally {
            arrange("stellurgytest turret cleartarget " + dim + " " + bx + " " + by + " " + bz);
            arrange("stellurgytest fill " + dim + " " + (bx - 10) + " " + (by - 1) + " " + (bz - 8)
                    + " " + (bx + 24) + " " + (by + 10) + " " + (bz + 8) + " minecraft:air")
                    .requireOk("fill muzzle fixture and corridor with air at cleanup");
            arrange("stellurgytest chunk release " + dim + " " + cx + " " + cz)
                    .requireOk("release muzzle fixture chunk forceload");
        }
    }

    private void buildGun(int bx) throws Exception {
        place("stellurgy:turret", bx, Y, Z);
        buildParts(bx);
    }

    private void buildParts(int bx) throws Exception {
        for (int i = 1; i <= 4; i++) {
            place("stellurgy:gunBarrel", bx, Y + i, Z);
        }
        place("stellurgy:gunAmmoFeed", bx + 1, Y, Z);
        place("stellurgy:gunAmmoFeed", bx - 1, Y, Z);
        place("stellurgy:gunCooling", bx, Y, Z + 1);
        place("stellurgy:gunCooling", bx, Y, Z - 1);
    }

    /** Air around the site, and a chunk that stays loaded so the gun's own tile actually ticks. */
    private void buildSite(int bx) throws Exception {
        arrange("stellurgytest chunk warmup 0 " + ((bx - 16) >> 4) + " " + ((Z - 16) >> 4) + " "
                + ((bx + 64) >> 4) + " " + ((Z + 16) >> 4)).requireOk("warm the site's chunks");
        arrange("stellurgytest fill 0 " + (bx - 4) + " " + (Y - 2) + " " + (Z - 4) + " " + (bx + 60) + " "
                + (Y + 12) + " " + (Z + 4) + " minecraft:air").requireOk("clear the site");
        arrange("stellurgytest chunk forceload 0 " + (bx >> 4) + " " + (Z >> 4)).requireOk("hold the chunk");
    }

    private void charge(int bx) throws Exception {
        arrange("stellurgytest turret charge 0 " + bx + " " + Y + " " + Z).requireOk("charge the gun");
    }

    private void target(int bx, String point) throws Exception {
        arrange("stellurgytest turret target 0 " + bx + " " + Y + " " + Z + " " + point).requireOk("aim the gun");
    }

    private Reply read(int bx) throws Exception {
        return read("stellurgytest turret read 0 " + bx + " " + Y + " " + Z).requireOk("read the gun");
    }

    private void place(String block, int x, int y, int z) throws Exception {
        Reply placed = arrange("stellurgytest place 0 " + x + " " + y + " " + z + " " + block);
        assertTrue("failed to place " + block + " at " + x + "," + y + "," + z + ": " + placed,
                placed.bool("placed"));
    }
}
