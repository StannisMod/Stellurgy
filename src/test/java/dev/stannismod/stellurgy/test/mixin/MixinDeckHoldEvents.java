package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.Stellurgy;
import dev.stannismod.stellurgy.integration.vs.DeckFrameTick;
import dev.stannismod.stellurgy.integration.vs.DeckHold;
import dev.stannismod.stellurgy.space.ShipAboardTag;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraftforge.fml.common.gameevent.PlayerEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Server-side work and endings of a declared deck intent.
 *
 * <p>Every end carries the removed request's identity, so replacing an
 * intent cannot be mistaken for ending its successor. The records also name the capture's
 * actual ship: "some deck took the body" cannot establish that it was the intended craft.</p>
 *
 * <h2>What it is silent about</h2>
 *
 * <p><b>It cannot name the ship the HOLD was for.</b> That lives in a private field of a private
 * inner class and no injector here can reach it; the caller that armed the hold is the one that
 * knows, and it already records it ({@code crew_reseated} carries the durable name,
 * {@code hyperspace_arrival_cut} the physics id). Read the two together.</p>
 *
 * <p><b>It says nothing about the CLIENT.</b> The hold's whole job on the far side is to ask the
 * owning client to seed, and this seam is the server's; a hold that ended correctly here can still
 * leave a client that never seeded. That is what {@code deck_seed_decided} is for.</p>
 */
@Mixin(value = DeckHold.class, remap = false)
public abstract class MixinDeckHoldEvents {

    private static final String INSTRUMENT = "deck_hold_events";

    @Inject(method = "noteIntentStarted", at = @At("HEAD"), require = 1)
    private static void stellurgyTest$intentStarted(EntityPlayerMP player, long intentSequence, CallbackInfo ci) {
        TestTrace.instrumentHere(INSTRUMENT);
        TestTrace.record(player, "deck_hold_started",
                "\"who\":\"" + TestTrace.json(player.getName()) + "\",\"intent\":" + intentSequence);
    }

    @Inject(method = "noteIntentEnded", at = @At("HEAD"), require = 1)
    private static void stellurgyTest$intentEnded(EntityPlayerMP player, long intentSequence,
                                                 String outcome, String reason, CallbackInfo ci) {
        TestTrace.instrumentHere(INSTRUMENT);
        String held = DeckFrameTick.heldShipId(player);
        TestTrace.record(player, "deck_hold_ended",
                "\"who\":\"" + TestTrace.json(player.getName()) + "\",\"intent\":" + intentSequence
                        + ",\"outcome\":\"" + TestTrace.json(outcome)
                        + "\",\"why\":\"" + TestTrace.json(reason) + "\",\"aboard\":"
                        + (held == null ? "null" : "\"" + TestTrace.json(held) + "\"")
                        + ",\"mode\":\"" + (held == null ? "none" : "aboard") + "\"");
    }

    /**
     * Whether a login ARMED a hold at all, and off the ending's path.
     *
     * <p>Without it this recorder could only speak when a hold ended, so it declared its instrument
     * there too — and a scenario with no records was unreadable: "no hold was ever armed", "the hold
     * is still live" and "the recorder is dead" all look like silence. Measured on the standing-relog
     * red, where the roster carried no {@code deck_hold_events} at all and the absence therefore
     * proved nothing. The login hook runs once per login and this reads production's own answer
     * afterwards ({@code isHeld}), so the record is a fact about the hold rather than about the tag
     * the hook consulted.</p>
     */
    @Inject(method = "onPlayerLoggedIn", at = @At("RETURN"), require = 1)
    private void stellurgyTest$loginConsidered(PlayerEvent.PlayerLoggedInEvent event, CallbackInfo ci) {
        TestTrace.instrumentHere(INSTRUMENT);
        if (!(event.player instanceof EntityPlayerMP)) {
            return;
        }
        EntityPlayerMP player = (EntityPlayerMP) event.player;
        ShipAboardTag.Aboard aboard = ShipAboardTag.of(player);
        // WHICH WORLD the hook looked in. The durable resolve walks `player.world`'s loaded tiles
        // for the flight computer, and a login hook runs before the restore has moved the player
        // anywhere — so if this is not the dimension the placement chose, the lookup searched a
        // world his ship was never in, and the one-shot that is supposed to cover the missing load
        // edge could not have succeeded.
        TestTrace.record(player, "deck_hold_login",
                "\"who\":\"" + TestTrace.json(player.getName()) + "\""
                        + ",\"dim\":" + (player.world == null ? -999
                                : player.world.provider.getDimension())
                        + ",\"held\":" + Stellurgy.serverState().deckHolds.isHeld(player)
                        + ",\"heldFor\":" + (Stellurgy.serverState().deckHolds.heldShipId(player) == null ? "null"
                                : "\"" + TestTrace.json(Stellurgy.serverState().deckHolds.heldShipId(player)) + "\"")
                        + ",\"tagged\":" + (aboard != null)
                        + ",\"posture\":\"" + (aboard == null ? "none" : aboard.posture) + "\""
                        + (aboard == null ? ""
                                : ",\"standDx\":" + TestTrace.fmt(aboard.standDx)
                                        + ",\"standDy\":" + TestTrace.fmt(aboard.standDy)
                                        + ",\"standDz\":" + TestTrace.fmt(aboard.standDz)));
    }

    /**
     * Each tick a live hold spends PINNING the body, and which of its two pins it used.
     *
     * <p>The three ending records say how a hold finished and nothing about what it did meanwhile —
     * and "meanwhile" is the whole question for a hold that never ends: the unresolved branch
     * teleports the body to its own position and ZEROES its motion every tick, which on a moving
     * deck is not a hold at all. {@code inPlace} is that branch; {@code deckPoint} is the resolved
     * one, which pins to the persisted deck point and seeds the client.</p>
     *
     * <p>One record per held tick, so at most {@code HOLD_WINDOW_TICKS} of them per hold — the
     * volume a per-tick recorder is allowed only because the window is bounded and short.</p>
     */
    @Inject(method = "onPlayerTick", require = 1, at = @At(value = "INVOKE",
            target = "Ldev/stannismod/stellurgy/integration/vs/DeckHold;holdUnresolved"
                    + "(Lnet/minecraft/entity/player/EntityPlayerMP;"
                    + "Ldev/stannismod/stellurgy/integration/vs/DeckHold$Hold;)V"),
            remap = false)
    private void stellurgyTest$pinnedInPlace(TickEvent.PlayerTickEvent event, CallbackInfo ci) {
        stellurgyTest$pin(event, "inPlace");
    }

    @Inject(method = "onPlayerTick", require = 1, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/entity/player/EntityPlayerMP;setPositionAndUpdate(DDD)V"))
    private void stellurgyTest$pinnedToDeckPoint(TickEvent.PlayerTickEvent event, CallbackInfo ci) {
        stellurgyTest$pin(event, "deckPoint");
    }

    /**
     * Each tick a live, resolved hold ASKS the client to take the body ({@code deck_hold_asked}) — the
     * count of a hold's ticks on its deck point that does not depend on whether it teleported him on
     * that tick. Beside {@code deck_hold_pin} it tells "the hold teleported him every tick it ran"
     * from "it teleported him once and then asked".
     */
    @Inject(method = "onPlayerTick", require = 1, at = @At(value = "INVOKE",
            target = "Ldev/stannismod/stellurgy/libvulpes/network/PacketHandler;sendToPlayer"
                    + "(Ldev/stannismod/stellurgy/libvulpes/network/BasePacket;"
                    + "Lnet/minecraft/entity/player/EntityPlayer;)V"),
            remap = false)
    private void stellurgyTest$asked(TickEvent.PlayerTickEvent event, CallbackInfo ci) {
        TestTrace.instrumentHere(INSTRUMENT);
        if (event.player instanceof EntityPlayerMP) {
            TestTrace.record(event.player, "deck_hold_asked",
                    "\"who\":\"" + TestTrace.json(event.player.getName()) + "\"");
        }
    }


    private static void stellurgyTest$pin(TickEvent.PlayerTickEvent event, String where) {
        TestTrace.instrumentHere(INSTRUMENT);
        if (!(event.player instanceof EntityPlayerMP)) {
            return;
        }
        EntityPlayerMP player = (EntityPlayerMP) event.player;
        TestTrace.record(player, "deck_hold_pin",
                "\"who\":\"" + TestTrace.json(player.getName()) + "\",\"where\":\"" + where + "\""
                        + ",\"x\":" + TestTrace.fmt(player.posX)
                        + ",\"y\":" + TestTrace.fmt(player.posY)
                        + ",\"z\":" + TestTrace.fmt(player.posZ)
                        + ",\"deckHeld\":" + DeckFrameTick.holds(player));
    }

}
