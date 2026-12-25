package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.item.ItemMemoryCrystal;
import dev.stannismod.stellurgy.space.GalacticCoord;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.tile.TileNavigationComputer;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.fml.relauncher.Side;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The navigation console's five facts as events: a command ARRIVED at the console, the console
 * AIMED the ship at a body, the pilot's commitment to that destination was DECIDED, a crystal was
 * COPIED into the ship's own, and the console TOLD the player something.
 *
 * <h2>What each event is</h2>
 *
 * <ul>
 *   <li>{@code nav_command_received} — a console packet reached the SERVER copy of the tile
 *       ({@code useNetworkData}, HEAD, only when {@code side.isServer()}). The record carries the
 *       packet id, the sender, the {@code pick} index the packet named ({@code -1} when the packet
 *       carries none) and how many addresses the ship's crystal knew at that instant — so a "picked
 *       the n-th address" can be read against the list it was picked from. The ids are the tile's
 *       own private constants and a reader needs them spelled out: 0 copy, 1 erase source, 2 clear
 *       target, 3 pick, 4 aim typed, 5 channel sync, 6 arm/disarm, 7 sky labels. Every one of them
 *       is a GUI button press — the console sends nothing on a timer — so this event is not on a
 *       per-tick path and needs no edge.</li>
 *   <li>{@code nav_target_picked} — the console aimed the ship at a BODY ({@code setTargetBody},
 *       HEAD): the body's dimension id and the cell it was last observed in. A pick with
 *       {@code INVALID_PLANET} still lands here (the method delegates to the hand-typed form after
 *       this hook has run), and the record says so through {@code targetDim}.</li>
 *   <li>{@code nav_arm_decided} — the pilot's COMMITMENT to the chosen destination changed, or was
 *       refused. Three outcomes, from two of production's own methods: {@code ARMED} and
 *       {@code REFUSED_NO_TARGET} off the return of {@code arm()} (which refuses with no target —
 *       there is nothing to commit to), and {@code DISARMED} off {@code disarm()} when the flag it
 *       reads was actually set. {@code by} carries the caller, because three different things stand
 *       a console down: the pilot pressing the button again, the jump trigger after a jump commits,
 *       and the {@code stellurgytest nav arm} probe. This is the game fact that arming used to publish
 *       nothing of — the ARM button's only record was the packet's arrival, so a chain about arming
 *       had no second half except the announcement.</li>
 *   <li>{@code crystal_copied} — the add-only copy from the source slot into the ship's crystal
 *       finished ({@code copySourceIntoShipCrystal}, every RETURN), with the number of addresses
 *       gained or refreshed and whether a ship crystal was even inserted. A {@code changed} of
 *       {@code 0} with {@code shipCrystal:false} is the early "nothing to copy INTO" exit; with
 *       {@code shipCrystal:true} it is a copy that found nothing new.</li>
 *   <li>{@code nav_console_told} — the console sent the player a translated line ({@code tell},
 *       HEAD): the lang key, in production's own words ({@code msg.jump.armed},
 *       {@code msg.jump.disarmed}, the no-target refusal, the sky-label toggles). A chat line is
 *       the only thing the player sees of an arm attempt, and grepping chat for a translated string
 *       is what the tests used to do.</li>
 * </ul>
 *
 * <h2>Side</h2>
 *
 * <p>Every record is routed by the calling thread's effective side. All four seams are reached from
 * the server branch of the packet handler in practice, so they land in the server log; a client
 * call — the tile is a common class — would land in the client log rather than be dropped. The
 * message hook routes by the player's own world where a player is in hand, which is the exact
 * answer.</p>
 *
 * <h2>Silent about</h2>
 *
 * <p>The CLIENT half of a command: the handler returns at once on the client, before this hook's
 * condition, so a packet that never left the client is indistinguishable here from one that was
 * never sent. A target set by the hand-typed or clear paths ({@code setTarget} directly) — only a
 * BODY pick passes through {@code setTargetBody}. An address that reaches the ship's crystal by any
 * route other than the copy button (the channel sync, a crystal written elsewhere). A chat line
 * sent by anything other than the console's own {@code tell} — the jump gate's own messages at the
 * helm are another seam's.</p>
 *
 * <p><b>And one stand-down that {@code nav_arm_decided} deliberately cannot see</b>: re-aiming the
 * console. {@code aim()} clears the {@code armed} field DIRECTLY rather than calling
 * {@code disarm()} (it is about to {@code markDirty()} and notify the block anyway), so a pick that
 * un-arms a committed console produces {@code nav_target_picked} and no arm record. That is the
 * honest reading — the pick IS the event there — and a test asserting "re-aiming stands the console
 * down" reads the tile's state after {@code nav_target_picked}, never a silence here.</p>
 *
 * <p>Two records mean less than they look like. {@code nav_console_told} is taken at the HEAD of
 * {@code tell}, which says nothing at all when the player is null — the hook records that case
 * anyway, with {@code who:"null"}, so a record here is "the console was ASKED to say this", never
 * "the player was told". And it is the KEY, not the rendered line: what the player reads depends on
 * his language file, and nothing here sees that translation. {@code nav_target_picked} fires on
 * every aim, including a re-pick of the body the console was already aimed at — it is an ACT, not a
 * change, and a test that wants a change must compare consecutive records itself.</p>
 */
@Mixin(TileNavigationComputer.class)
public abstract class MixinTileNavigationComputerEvents {

    private static final String INSTRUMENT = "nav_computer_events";

    /** The commitment flag {@code disarm()} guards on — read, never written. See {@link
     *  #stellurgyTest$disarmDecided}. */
    @Shadow private boolean armed;

    @Inject(method = "getUpdatePacket", at = @At("RETURN"))
    private void stellurgyTest$labelPacketEncoded(
            CallbackInfoReturnable<net.minecraft.network.play.server.SPacketUpdateTileEntity> cir) {
        TileNavigationComputer self = (TileNavigationComputer) (Object) this;
        if (self.getWorld() == null || self.getWorld().isRemote || cir.getReturnValue() == null) return;
        NBTTagCompound payload = ((MixinTileUpdatePacketData) cir.getReturnValue()).stellurgyTest$payload();
        TestTrace.recordHere("nav_labels_packet_encoded", "\"pos\":\"" + stellurgyTest$xyz(self.getPos())
                + "\",\"dim\":" + self.getWorld().provider.getDimension()
                + ",\"hasFlag\":" + payload.hasKey("navSkyLabels")
                + ",\"receivedFlag\":" + payload.getBoolean("navSkyLabels")
                + ",\"labelsEnabled\":" + self.skyLabelsEnabled());
    }

    @Inject(method = "useNetworkData", at = @At("RETURN"))
    private void stellurgyTest$packetReturned(EntityPlayer player, Side side, byte id, NBTTagCompound nbt,
                                             CallbackInfo ci) {
        TileNavigationComputer self = (TileNavigationComputer) (Object) this;
        if (self.getWorld() == null || self.getWorld().isRemote) return;
        TestTrace.recordHere("nav_packet_returned", "\"pos\":\"" + stellurgyTest$xyz(self.getPos())
                + "\",\"dim\":" + self.getWorld().provider.getDimension() + ",\"id\":" + id
                + ",\"labelsEnabled\":" + self.skyLabelsEnabled());
    }

    @Inject(method = "readFromNBT", at = @At("RETURN"))
    private void stellurgyTest$labelSyncReturned(NBTTagCompound nbt, CallbackInfo ci) {
        TileNavigationComputer self = (TileNavigationComputer) (Object) this;
        if (self.getWorld() == null || !self.getWorld().isRemote) return;
        TestTrace.recordHere("nav_labels_sync_returned", "\"pos\":\"" + stellurgyTest$xyz(self.getPos())
                + "\",\"dim\":" + self.getWorld().provider.getDimension()
                + ",\"hasFlag\":" + nbt.hasKey("navSkyLabels")
                + ",\"receivedFlag\":" + nbt.getBoolean("navSkyLabels")
                + ",\"labelsEnabled\":" + self.skyLabelsEnabled());
    }

    @Inject(method = "useNetworkData", at = @At("HEAD"))
    private void stellurgyTest$commandReceived(EntityPlayer player, Side side, byte id, NBTTagCompound nbt,
                                        CallbackInfo ci) {
        TestTrace.instrumentHere(INSTRUMENT);
        if (side == null || !side.isServer()) {
            return; // the client branch returns at once; only the owning side handles a command
        }
        TileNavigationComputer self = (TileNavigationComputer) (Object) this;
        int pick = nbt != null && nbt.hasKey("pick") ? nbt.getInteger("pick") : -1;
        TestTrace.recordHere("nav_command_received", "\"pos\":\"" + stellurgyTest$xyz(self.getPos())
                + "\",\"id\":" + id
                + ",\"who\":\"" + TestTrace.json(player == null ? "null" : player.getName())
                + "\",\"pick\":" + pick
                + ",\"inspect\":" + (nbt != null && nbt.hasKey("inspect") ? nbt.getInteger("inspect") : -1)
                + ",\"known\":" + self.shipCrystal().size());
    }

    /**
     * DECLARE THE INSTRUMENT FROM THE TILE'S OWN TICK, so that silence on any event above is
     * readable.
     *
     * <p>Every other seam here declares the instrument as it records — which means the roster only
     * names this observer once it has already had something to say. That makes its two silences
     * identical: "the console did nothing" and "this mixin never applied" both arrive as an absent
     * instrument and an empty log, and a test awaiting {@code crystal_copied} cannot tell a console
     * that swallowed an insertion from an instrument that was never there.</p>
     *
     * <p><b>Measured 2026-09-12</b>: an M1 leg awaiting {@code crystal_copied} timed out with
     * {@code nav_computer_events} absent from {@code instruments}, and that absence was read as
     * evidence against the instrument rather than as the finding it was. The correction — *"очевидно
     * надо события отслеживать. это не физ величина, это изменение состояния, это действие на
     * корабле"* — is why the fix is here rather than in the test: a state change on the ship is an
     * event, and the answer to "the instrument cannot prove it was alive" is to make it prove it,
     * never to go back to polling a value.</p>
     *
     * <p>The tick is the right place because it is the one path that runs whether or not anybody
     * touches the console: a navigation computer that exists in a loaded world declares its observer
     * within a tick of existing. It records NOTHING — a per-tick record would drown every window
     * this file's events are read in — so its whole contribution is the roster entry.</p>
     */
    @Inject(method = "update", at = @At("HEAD"))
    private void stellurgyTest$declareFromTick(CallbackInfo ci) {
        TestTrace.instrumentHere(INSTRUMENT);
    }

    @Inject(method = "setTargetBody", at = @At("HEAD"))
    private void stellurgyTest$targetPicked(int dimId, GalacticCoord observed, CallbackInfo ci) {
        TestTrace.instrumentHere(INSTRUMENT);
        TileNavigationComputer self = (TileNavigationComputer) (Object) this;
        TestTrace.recordHere("nav_target_picked", "\"pos\":\"" + stellurgyTest$xyz(self.getPos())
                + "\",\"targetDim\":" + dimId
                + ",\"target\":\"" + (observed == null ? "null" : TestTrace.json(observed.cellKey()))
                + "\"");
    }

    /**
     * The console was ARMED, or refused for want of a destination — production's own verdict, read
     * off the return it hands its caller. {@code arm()} has one meaning of {@code false} and the
     * method's own javadoc states it ("Refused with no target: there is nothing to commit to"), so
     * the outcome is a rename of the boolean rather than a re-derivation of anything.
     */
    @Inject(method = "arm", at = @At("RETURN"))
    private void stellurgyTest$armDecided(CallbackInfoReturnable<Boolean> cir) {
        TestTrace.instrumentHere(INSTRUMENT);
        TileNavigationComputer self = (TileNavigationComputer) (Object) this;
        TestTrace.recordHere("nav_arm_decided", "\"pos\":\"" + stellurgyTest$xyz(self.getPos())
                + "\",\"outcome\":\"" + (cir.getReturnValue() ? "ARMED" : "REFUSED_NO_TARGET")
                + "\",\"by\":\"" + TestTrace.json(TestTrace.callerTrail()) + "\"");
    }

    /**
     * The console STOOD DOWN — recorded on the EDGE, and the edge is production's own condition
     * rather than a copy of it: {@code disarm()} opens with {@code if (armed)} and does nothing
     * else, so the shadowed flag read at HEAD is exactly "this call is about to change something".
     * Without that read the hook would record a no-op every time anything defensively disarms an
     * already-unarmed console, and "the pilot stood the jump down" would stop being findable in the
     * noise.
     */
    @Inject(method = "disarm", at = @At("HEAD"))
    private void stellurgyTest$disarmDecided(CallbackInfo ci) {
        TestTrace.instrumentHere(INSTRUMENT);
        if (!armed) {
            return; // production's own guard: nothing changes, so nothing happened
        }
        TileNavigationComputer self = (TileNavigationComputer) (Object) this;
        TestTrace.recordHere("nav_arm_decided", "\"pos\":\"" + stellurgyTest$xyz(self.getPos())
                + "\",\"outcome\":\"DISARMED\""
                + ",\"by\":\"" + TestTrace.json(TestTrace.callerTrail()) + "\"");
    }

    // RETURN, not TAIL: the method has two exits (no ship crystal -> 0; the copy's count) and both
    // are copies that FINISHED. No locals are read, so the early exit's shorter frame is harmless;
    // the return value is read off the callback, never recomputed.
    @Inject(method = "copySourceIntoShipCrystal", at = @At("RETURN"))
    private void stellurgyTest$crystalCopied(CallbackInfoReturnable<Integer> cir) {
        TestTrace.instrumentHere(INSTRUMENT);
        TileNavigationComputer self = (TileNavigationComputer) (Object) this;
        boolean shipCrystal = ItemMemoryCrystal.isCrystal(
                self.getStackInSlot(TileNavigationComputer.SLOT_SHIP));
        TestTrace.recordHere("crystal_copied", "\"pos\":\"" + stellurgyTest$xyz(self.getPos())
                + "\",\"changed\":" + cir.getReturnValueI()
                + ",\"shipCrystal\":" + shipCrystal);
    }

    @Inject(method = "tell", at = @At("HEAD"))
    private static void stellurgyTest$told(EntityPlayer player, String langKey, CallbackInfo ci) {
        if (player != null && player.world != null) {
            TestTrace.instrument(player, INSTRUMENT);
            TestTrace.record(player, "nav_console_told", "\"who\":\"" + TestTrace.json(player.getName())
                    + "\",\"key\":\"" + TestTrace.json(langKey) + "\"");
            return;
        }
        // Production says nothing to a null player; the hook still says it ran, and that it was
        // asked to tell nobody.
        TestTrace.instrumentHere(INSTRUMENT);
        TestTrace.recordHere("nav_console_told", "\"who\":\"null\",\"key\":\""
                + TestTrace.json(langKey) + "\"");
    }

    private static String stellurgyTest$xyz(BlockPos pos) {
        return pos == null ? "null" : pos.getX() + "," + pos.getY() + "," + pos.getZ();
    }
}
