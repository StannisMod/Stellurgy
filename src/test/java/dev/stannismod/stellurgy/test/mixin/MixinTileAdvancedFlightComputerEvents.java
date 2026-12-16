package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.api.FreeFlightInput;
import dev.stannismod.stellurgy.integration.vs.VSIntegration;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.BlockPos;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.UUID;

/**
 * The flight computer's five decisions as events — what a pilot's hands, a probe, a broken seat,
 * a reload and an empty seat each make the ship's computer DO.
 *
 * <p>All five are read at the computer's own seams, never re-derived; production emits nothing.
 * The computer only runs its control loop on the server (its {@code update} returns on a remote
 * world), so every record below lands in the SERVER log in practice; each is routed by the
 * calling thread's side ({@code recordHere}) rather than pinned to the server, so a call that
 * did happen on a client would say so by where it landed instead of being dropped.</p>
 *
 * <h2>The events</h2>
 *
 * <ul>
 *   <li><b>{@code pilot_input_set}</b> — the computer was HANDED an input, or had it taken away:
 *       the HEAD of {@code setPilotInput}. {@code input} is {@code "set"} or {@code "null"}. Every
 *       call is recorded, because every caller already sends only on a change: the seat forwards
 *       what the client sends, and the client sends only when the intent differs from the last
 *       one it sent; the riderless dummy clears once, gated on the input being non-null; the probe
 *       sends per command. SILENT about the input's content (throttles, rates) and about a write
 *       that bypasses the setter — the station-lost path and {@code invalidate} null the field
 *       directly, and those are theirs to announce ({@code control_station_lost} does).</li>
 *   <li><b>{@code cruise_setpoint_changed}</b> — the cruise the ship will hold when the pilot lets
 *       go changed. Two seams, one event: the pilot's ramp reaches {@code markCruiseDirty} only on
 *       a tick the ramped triple actually differs (the field is already assigned when its HEAD
 *       runs, so the record reads the field), {@code via = "pilot"}; a caller commanding one
 *       directly reaches {@code commandCruise}'s HEAD, {@code via = "probe"} — that name is
 *       production's only caller today, so {@code caller} is carried too and is what to read if
 *       another appears. Chatty while a throttle is held: a full ramp is 60 ticks of change, and
 *       the ring holds 256 per type. SILENT about a re-capture on Assist enable (it lands in the
 *       ramp's own comparison a tick later, or not at all if equal) and about the two zeroings
 *       ({@code onControlStationLost}, {@code invalidate}) that assign the field without marking
 *       it.</li>
 *   <li><b>{@code control_station_lost}</b> — the pilot's seat was destroyed under a surviving
 *       computer: the HEAD of {@code onControlStationLost}, with whether an input was live to drop
 *       and the caller trail, since the seat's block-break is the one caller today and a second one
 *       would be the finding.</li>
 *   <li><b>{@code station_keeping_restored}</b> — the persisted flight settings came back off NBT:
 *       the RETURN of {@code readFromNBT} (the method has a single exit). The tile has no world
 *       and possibly no position of its own yet, so {@code x,y,z} are read from the tag the way
 *       vanilla reads them. Recorded only when the tag carries production's own
 *       {@code stationKeeping} key — the tag {@code writeToNBT} produces always does, while the
 *       bare vanilla update tag the client applies on chunk load never does, and a client reading
 *       {@code false} out of a tag that said nothing is not a restore. SILENT, therefore, about a
 *       client-side read; and about whether the restored hold then HOLDS — that is the next
 *       event's.</li>
 *   <li><b>{@code unmanned_hold_decided}</b> — with nobody flying, the computer decided whether to
 *       hold station (physics on, hover at the reference attitude) or stay inert. The narrowest
 *       point that sees BOTH outcomes is the instruction just before the branch: the single
 *       {@code isTestMode()} call {@code update} makes for its own trace, which every non-returning
 *       path passes and every early return (remote, no attitude, hyperspace, a crossing that cut
 *       the tile, an autopilot tick that published) skips. The branch reads exactly two things —
 *       whether the pilot input it took at its head is null, and the persisted station-keeping
 *       flag — and both are read here from the same fields in the same tick. That the field read
 *       here equals the local production captured at the method's head is not an assumption about
 *       ordering: the input is only ever written from the seat's packet handler, and the packet
 *       layer schedules that handler onto the server's own tick thread before running it, so no
 *       other thread can move it under the tick. The two can diverge only through a write on THIS
 *       thread between the two reads — a tile cut out from under the computer mid-tick — which is a
 *       finding in its own right rather than noise. EDGE-ONLY: recorded when the decision differs
 *       from the last one this tile made, and a tick with a pilot aboard forgets the last one, so
 *       the first unmanned tick after a dismount records again. SILENT about an auto-takeoff tick
 *       (the autopilot is flying, not the hold) and about the hold's effect on the ship.</li>
 * </ul>
 *
 * <h2>The one fragile anchor, and how it fails</h2>
 *
 * <p>Four of these five seams are a method's HEAD or its single RETURN and cannot miss. The fifth,
 * {@code unmanned_hold_decided}, is an {@code INVOKE} descriptor: it rides the one call
 * {@code update} makes to the probe tree's test-mode check for its own playtest trace, and it is
 * confirmed unique in that method by reading it — no ordinal is pinned because there is nothing to
 * disambiguate. A wrong descriptor is loud (the target fails to load, and the harness echoes the
 * child JVM's fatal). A descriptor that becomes STALE — that trace block deleted, or its condition
 * hoisted into a helper — is not: this config declares no injector requirement, so the injection
 * simply matches nothing and the event stops, with no line anywhere saying so.</p>
 *
 * <p>Which is why that seam does not share the others' instrument name. Were it to, a run in which
 * it alone had died would still report the instrument as having executed — on the strength of the
 * four seams that cannot die — and its silence would read as "the ship was never unmanned". It
 * reports under its own name, so an empty {@code unmanned_hold_decided} can be told from a dead
 * one. If it ever does go quiet, the cheapest replacement anchor is the branch's own
 * {@code ensureShipPhysicsEnabled} call under a pinned ordinal, which is strictly more fragile,
 * not less.</p>
 */
@Mixin(TileAdvancedFlightComputer.class)
public abstract class MixinTileAdvancedFlightComputerEvents {

    private static final String INSTRUMENT = "flight_computer_events";

    /** The unmanned seam reports separately: it is the only anchor here that can go stale in
     *  silence, and a shared name would let the four safe seams vouch for it. */
    private static final String INSTRUMENT_UNMANNED = "flight_computer_unmanned_events";

    /** Production's own NBT key for the persisted hold flag — the witness that a tag was written
     *  by {@code writeToNBT} and not by vanilla's bare update-tag path. */
    private static final String NBT_STATION_KEEPING = "stationKeeping";

    @Shadow private UUID shipId;
    @Shadow private double[] velocitySetpoint;
    @Shadow private boolean stationKeeping;
    @Shadow private boolean flightAssistEnabled;
    @Shadow private boolean entryLatched;

    /** The last unmanned decision this tile recorded; {@code null} while a pilot is flying or
     *  before the first one, so the next unmanned tick is a fresh edge. */
    @Unique
    private Boolean stellurgyTest$lastHold = null;

    /**
     * The computer was handed an input — and WHAT it was handed, not merely that it was handed
     * something.
     *
     * <p>This used to write {@code "input":"null"|"set"}, and that could not answer the one question
     * a still-turning craft raises. The computer LATCHES: a {@code null} leaves the last command in
     * force, and the only thing that stops a rotation is an IDLE input, which the client sends ONCE
     * on the tick its cursor enters the dead-zone and never repeats. So "ten inputs were accepted"
     * is compatible with both "the stop arrived and was ignored" and "the stop never arrived", which
     * send a reader to opposite subsystems.</p>
     *
     * <p>So the record carries the discriminator — {@code idle} as its own value, distinct from
     * {@code set} — and the three rotation channels this craft's residual rate is about. Measured
     * 2026-09-14: a craft went on turning at 0.5-1.2 rad/s with its pilot's cursor provably inside
     * the dead-zone, in the pit and again in open air, and nothing here could say which half it was.</p>
     */
    @Inject(method = "setPilotInput", at = @At("HEAD"))
    private void stellurgyTest$pilotInputSet(FreeFlightInput input, CallbackInfo ci) {
        TestTrace.instrumentHere(INSTRUMENT);
        String what = input == null ? "null" : (input.isIdle() ? "idle" : "set");
        String channels = input == null ? ""
                : ",\"yaw\":" + input.yawInput
                        + ",\"pitch\":" + input.pitchInput
                        + ",\"roll\":" + input.rollInput;
        // WHICH craft, in the spellings a caller holds: the world it is ticked in, and the physics
        // mod's own id of the ship whose chunk claim holds this computer (an identity, not a
        // proximity). `ship` is the computer's durable id, minted lazily, so it cannot be the only one.
        TileAdvancedFlightComputer self = (TileAdvancedFlightComputer) (Object) this;
        String dim = self.getWorld() == null ? "null"
                : String.valueOf(self.getWorld().provider.getDimension());
        String vsShip = self.getWorld() == null || self.getPos() == null ? null
                : VSIntegration.shipIdOfBlock(self.getWorld(), self.getPos());
        TestTrace.recordHere("pilot_input_set", stellurgyTest$posAndShip()
                + ",\"dim\":" + dim + ",\"vsShip\":\"" + vsShip + "\""
                + ",\"input\":\"" + what + "\"" + channels);
    }

    @Inject(method = "markCruiseDirty", at = @At("HEAD"))
    private void stellurgyTest$cruiseRamped(CallbackInfo ci) {
        TestTrace.instrumentHere(INSTRUMENT);
        // The ramp assigns the field and THEN marks it, so the field is this tick's new triple.
        double[] sp = velocitySetpoint;
        TestTrace.recordHere("cruise_setpoint_changed", stellurgyTest$posAndShip()
                + stellurgyTest$cruise(sp == null || sp.length < 3 ? 0.0 : sp[0],
                        sp == null || sp.length < 3 ? 0.0 : sp[1],
                        sp == null || sp.length < 3 ? 0.0 : sp[2])
                + ",\"via\":\"pilot\"");
    }

    @Inject(method = "commandCruise", at = @At("HEAD"))
    private void stellurgyTest$cruiseCommanded(double forward, double right, double up, CallbackInfo ci) {
        TestTrace.instrumentHere(INSTRUMENT);
        // HEAD: the field is not yet assigned, so the record reads the arguments production is
        // about to store.
        TestTrace.recordHere("cruise_setpoint_changed", stellurgyTest$posAndShip()
                + stellurgyTest$cruise(forward, right, up)
                + ",\"via\":\"probe\",\"caller\":\"" + TestTrace.json(TestTrace.callerTrail()) + "\"");
    }

    @Inject(method = "onControlStationLost", at = @At("HEAD"))
    private void stellurgyTest$controlStationLost(CallbackInfo ci) {
        TestTrace.instrumentHere(INSTRUMENT);
        TileAdvancedFlightComputer self = (TileAdvancedFlightComputer) (Object) this;
        TestTrace.recordHere("control_station_lost", stellurgyTest$pos()
                + ",\"hadPilotInput\":" + (self.pilotInput != null)
                + ",\"caller\":\"" + TestTrace.json(TestTrace.callerTrail()) + "\"");
    }

    @Inject(method = "readFromNBT", at = @At("RETURN"))
    private void stellurgyTest$restored(NBTTagCompound nbt, CallbackInfo ci) {
        TestTrace.instrumentHere(INSTRUMENT);
        if (nbt == null || !nbt.hasKey(NBT_STATION_KEEPING)) {
            return; // vanilla's bare update tag, or nothing: no settings were restored from it
        }
        TestTrace.recordHere("station_keeping_restored",
                "\"x\":" + nbt.getInteger("x") + ",\"y\":" + nbt.getInteger("y")
                + ",\"z\":" + nbt.getInteger("z")
                + ",\"ship\":\"" + shipId + "\""
                + ",\"stationKeeping\":" + stationKeeping
                + ",\"flightAssist\":" + flightAssistEnabled
                + ",\"entryLatched\":" + entryLatched);
    }

    @Inject(method = "update",
            at = @At(value = "INVOKE",
                    target = "Ldev/stannismod/stellurgy/command/test/TestProbeCommandRegistration;"
                            + "isTestMode()Z"))
    private void stellurgyTest$unmannedHoldDecided(CallbackInfo ci) {
        TestTrace.instrumentHere(INSTRUMENT_UNMANNED);
        TileAdvancedFlightComputer self = (TileAdvancedFlightComputer) (Object) this;
        if (self.pilotInput != null) {
            // A pilot is flying: not an unmanned decision, and the next unmanned tick is a fresh one.
            stellurgyTest$lastHold = null;
            return;
        }
        boolean held = stationKeeping;
        if (stellurgyTest$lastHold != null && stellurgyTest$lastHold == held) {
            return;
        }
        stellurgyTest$lastHold = held;
        TestTrace.recordHere("unmanned_hold_decided", stellurgyTest$pos()
                + ",\"held\":" + held
                + ",\"stationKeeping\":" + stationKeeping
                + ",\"flightAssist\":" + flightAssistEnabled);
    }

    /**
     * The first tick each computer INSTANCE is ever given, and the moment one is invalidated.
     *
     * <p>These answer a question none of the five above can: <b>is the object being ticked the same
     * object a probe reads?</b> A tile's identity is invisible from outside — a reply says
     * {@code tickCensus:"0/0"} whether the computer has never run or whether the caller is holding a
     * replacement that was created a moment ago — and vanilla re-creates a tile in place whenever the
     * chunk's map holds an invalidated one, WITHOUT reading NBT, so that replacement leaves no trace
     * in any of the other records here. The identity hash is carried on both, so two records with
     * different hashes at one position are a tile that was replaced, and no record at all is a
     * computer that genuinely never ran.</p>
     *
     * <p>Their own instrument name, for the reason the unmanned seam has one: these two are the
     * evidence that the OTHER events' silence means what it appears to mean, so they must not be
     * vouched for by seams that cannot fail.</p>
     */
    private static final String INSTRUMENT_LIFECYCLE = "flight_computer_lifecycle_events";

    /** Whether this instance has already recorded its first tick. */
    @Unique
    private boolean stellurgyTest$tickedOnce = false;

    @Inject(method = "update", at = @At("HEAD"))
    private void stellurgyTest$firstTick(CallbackInfo ci) {
        TestTrace.instrumentHere(INSTRUMENT_LIFECYCLE);
        if (stellurgyTest$tickedOnce) {
            return; // EDGE-ONLY: one record per instance, or this is every tile every tick
        }
        stellurgyTest$tickedOnce = true;
        TestTrace.recordHere("afc_first_tick", stellurgyTest$posAndShip() + stellurgyTest$identity());
    }

    @Inject(method = "invalidate", at = @At("HEAD"))
    private void stellurgyTest$invalidated(CallbackInfo ci) {
        TestTrace.instrumentHere(INSTRUMENT_LIFECYCLE);
        TestTrace.recordHere("afc_invalidated", stellurgyTest$posAndShip() + stellurgyTest$identity()
                + ",\"tickedAtLeastOnce\":" + stellurgyTest$tickedOnce
                + ",\"caller\":\"" + TestTrace.json(TestTrace.callerTrail()) + "\"");
    }

    /** This OBJECT, as distinct from the position it sits at — two tiles can share the second. */
    /**
     * The post-descent entry latch RELEASED: the ship has been at or below its entry line, and the
     * on-ramp is armed again.
     *
     * <p>Its arrival already leaves a record: the descent sets it on the source ship before the cut
     * and it rides the tile's NBT, so the destination's {@code station_keeping_restored} carries
     * {@code entryLatched}. (The setting itself does not — {@code descent_requested} is the
     * descent's verdict, and a cut that fails after the latch still answers false.) The release had
     * none, so a
     * test that needed "he has been below the line" sampled the pilot's altitude until it liked
     * it, under a budget that was really a claim about how high the previous leg had climbed.</p>
     *
     * <p>The seam is the one write {@code update} makes to the field, read AFTER it, so the record
     * is the release and nothing else ({@code latchEntryUntilBelowTheLine} and {@code readFromNBT}
     * are the other writers, in other methods). {@code shipY} and {@code ceiling} are read again
     * here from the same sources the branch compared, in the same tick. Its own instrument name, for
     * the unmanned seam's reason: a FIELD anchor that goes stale matches nothing and says nothing.
     * SILENT about a latch that never releases — that is the absence the caller's budget reports.</p>
     */
    @Inject(method = "update",
            at = @At(value = "FIELD",
                    target = "Ldev/stannismod/stellurgy/tile/TileAdvancedFlightComputer;entryLatched:Z",
                    opcode = Opcodes.PUTFIELD, shift = At.Shift.AFTER))
    private void stellurgyTest$entryLatchReleased(CallbackInfo ci) {
        TestTrace.instrumentHere(INSTRUMENT_LATCH);
        TileAdvancedFlightComputer self = (TileAdvancedFlightComputer) (Object) this;
        double[] shipPos = VSIntegration.getShipWorldPosition(self.getWorld(), self.getPos());
        TestTrace.recordHere("entry_latch_released", stellurgyTest$posAndShip()
                + ",\"entryLatched\":" + entryLatched
                + ",\"shipY\":" + (shipPos == null ? "null" : TestTrace.fmt(shipPos[1]))
                + ",\"ceiling\":" + (self.entryCeiling().isPresent()
                        ? String.valueOf(self.entryCeiling().getAsInt()) : "null"));
    }

    private static final String INSTRUMENT_LATCH = "flight_computer_latch_events";

    /** The attitude seam reports separately: its silence (nothing is turning) must not be vouched for. */
    private static final String INSTRUMENT_ATTITUDE = "flight_computer_attitude_events";

    /** The position seam reports separately: its silence (nothing is moving) must not be vouched for. */
    private static final String INSTRUMENT_POSITION = "flight_computer_position_events";

    /**
     * Where the ship stands, on every server tick its computer is flying a command that TURNS it -- a
     * probe's attitude hold, or a command with a rate in it (a pilot's stick off centre).
     *
     * <p>An attitude hold never decides that it has arrived ({@code point-by-id} engages it and leaves it
     * standing), and a held roll has no end of its own: nothing in production announces "the hull is
     * there". What a wait on the attitude needs is therefore the attitude itself, published on the tick it
     * is reached, which this is -- the same quaternion the computer's own tick reads
     * ({@code VSIntegration.getShipAttitude}), with its up axis in the world ({@code upY}, 1 level, -1
     * inverted). SILENT while nothing turns the ship, which is most ticks of most computers: a held
     * attitude a pilot is not moving has a zero rate and is not recorded.</p>
     *
     * <p>Taken right after the drive readout, as the motion sample is: the two returns above it are a tile
     * that did not tick. The command read is the one the physics thread has been flying since last tick.</p>
     */
    @Inject(method = "update",
            at = @At(value = "INVOKE",
                    target = "Ldev/stannismod/stellurgy/tile/TileAdvancedFlightComputer;refreshHudDrive(J)V",
                    shift = At.Shift.AFTER))
    private void stellurgyTest$turningAttitude(CallbackInfo ci) {
        TestTrace.instrumentHere(INSTRUMENT_ATTITUDE);
        TileAdvancedFlightComputer self = (TileAdvancedFlightComputer) (Object) this;
        dev.stannismod.stellurgy.ship.control.FlightCommand probe = self.probeCommand;
        dev.stannismod.stellurgy.ship.control.FlightCommand flown = probe != null ? probe : self.flightCommand;
        boolean holding = flown != null && flown.attitude() != null && probe != null;
        if (flown == null || !(holding || stellurgyTest$turns(flown.angularVelocity()))) {
            return;
        }
        dev.stannismod.stellurgy.api.FreeFlightPhysics.Quat q =
                VSIntegration.getShipAttitude(self.getWorld(), self.getPos());
        if (q == null) {
            return; // not on a ship: there is no hull to have turned
        }
        TestTrace.recordHere("afc_attitude", stellurgyTest$posAndShip()
                + ",\"dim\":" + self.getWorld().provider.getDimension()
                + ",\"vsShip\":\"" + VSIntegration.shipIdOfBlock(self.getWorld(), self.getPos()) + "\""
                + ",\"via\":\"" + (probe != null ? "probe" : "pilot") + "\""
                + ",\"upY\":" + TestTrace.fmt(1.0 - 2.0 * (q.x * q.x + q.z * q.z))
                + ",\"qw\":" + TestTrace.fmt(q.w) + ",\"qx\":" + TestTrace.fmt(q.x)
                + ",\"qy\":" + TestTrace.fmt(q.y) + ",\"qz\":" + TestTrace.fmt(q.z));
    }

    @Unique
    private static boolean stellurgyTest$turns(double[] rate) {
        return rate != null && rate.length >= 3 && (rate[0] != 0.0 || rate[1] != 0.0 || rate[2] != 0.0);
    }

    /**
     * Where the ship stands, on every server tick its computer is flying a command that MOVES it —
     * a probe's cruise (a velocity with a held pose) or a pilot's stick off centre. The linear
     * mirror of {@code afc_attitude}: a commanded translation has no end of its own (nothing in
     * production announces "the hull is there"), and the ship's motion does not run on the game
     * tick's clock — the substrate's physics thread steps it on its own wall clock, so a stretch
     * of game ticks advances the ship by however many physics steps happened to fit in the wall
     * time those ticks took. Measured 2026-12-16 on a carrying cruise: the dose a test computed
     * from a window-measured rate landed the carried block 0.32 blocks short of the verdict's own
     * floor — 0.82 short of the commanded target — while the hull reported full delivery, because
     * the read-bracketed window had watched the physics thread run at a pace the pure advance
     * loop did not keep. What a wait on a travel needs is therefore the position itself,
     * published on the tick it is reached, which this is: the same transform position the
     * ship-info probe reports, so a caller's threshold and this record's numbers are one
     * quantity. SILENT while nothing commands a velocity (a hover holds its place; a free fall
     * flies no command), and for a computer not on a ship.
     */
    @Inject(method = "update",
            at = @At(value = "INVOKE",
                    target = "Ldev/stannismod/stellurgy/tile/TileAdvancedFlightComputer;refreshHudDrive(J)V",
                    shift = At.Shift.AFTER))
    private void stellurgyTest$movingPosition(CallbackInfo ci) {
        TestTrace.instrumentHere(INSTRUMENT_POSITION);
        TileAdvancedFlightComputer self = (TileAdvancedFlightComputer) (Object) this;
        dev.stannismod.stellurgy.ship.control.FlightCommand probe = self.probeCommand;
        dev.stannismod.stellurgy.ship.control.FlightCommand flown = probe != null ? probe : self.flightCommand;
        if (flown == null || !stellurgyTest$moves(flown.velocity())) {
            return;
        }
        double[] p = VSIntegration.getShipWorldPosition(self.getWorld(), self.getPos());
        if (p == null) {
            return; // not on a ship: there is no hull to have moved
        }
        TestTrace.recordHere("afc_position", stellurgyTest$posAndShip()
                + ",\"dim\":" + self.getWorld().provider.getDimension()
                + ",\"vsShip\":\"" + VSIntegration.shipIdOfBlock(self.getWorld(), self.getPos()) + "\""
                + ",\"via\":\"" + (probe != null ? "probe" : "pilot") + "\""
                + ",\"x\":" + TestTrace.fmt(p[0]) + ",\"y\":" + TestTrace.fmt(p[1])
                + ",\"z\":" + TestTrace.fmt(p[2]));
    }

    @Unique
    private static boolean stellurgyTest$moves(double[] velocity) {
        return velocity != null && velocity.length >= 3
                && (velocity[0] != 0.0 || velocity[1] != 0.0 || velocity[2] != 0.0);
    }

    @Unique
    private String stellurgyTest$identity() {
        return ",\"identity\":" + System.identityHashCode(this);
    }

    @Unique
    private String stellurgyTest$pos() {
        BlockPos pos = ((TileAdvancedFlightComputer) (Object) this).getPos();
        return "\"pos\":\"" + (pos == null ? "null"
                : pos.getX() + "," + pos.getY() + "," + pos.getZ()) + "\"";
    }

    @Unique
    private String stellurgyTest$posAndShip() {
        return stellurgyTest$pos() + ",\"ship\":\"" + shipId + "\"";
    }

    @Unique
    private static String stellurgyTest$cruise(double forward, double right, double up) {
        return ",\"forward\":" + TestTrace.fmt(forward) + ",\"right\":" + TestTrace.fmt(right)
                + ",\"up\":" + TestTrace.fmt(up);
    }
}
