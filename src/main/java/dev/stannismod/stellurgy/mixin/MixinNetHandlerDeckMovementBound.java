package dev.stannismod.stellurgy.mixin;

import dev.stannismod.stellurgy.integration.vs.DeckMovementBound;
import dev.stannismod.stellurgy.integration.vs.DeckFrameTick;
import dev.stannismod.stellurgy.network.DeckMovementPacket;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraft.network.play.client.CPacketPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.objectweb.asm.Opcodes;

/**
 * The server's own opinion about where a body standing on a deck can be.
 *
 * <h2>Why here</h2>
 *
 * <p>A player's position is decided by his client and accepted by the server; that is the contract
 * of the vanilla movement packet and it is not being changed. What is added is a bound: a body that
 * Stellurgy is carrying on a deck can only have reached the region its own speed plus the deck's carry
 * covers, and a declared position outside that region is refused rather than ratified. Measured
 * before this existed: a body launched off an inverted hull declared thirty blocks a tick, and the
 * server wrote down every one of them.</p>
 *
 * <p>Injected at the TAIL of the packet's processing, after vanilla has moved the player: the
 * refusal is then the same correction vanilla applies to its own speed check — the accepted position
 * is restored and the client is told, which the client already knows how to obey.</p>
 *
 * <p>The bound itself lives in {@link DeckMovementBound}, with the reasons for its numbers. This
 * class is only the seam.</p>
 */
@Mixin(NetHandlerPlayServer.class)
public abstract class MixinNetHandlerDeckMovementBound {

    @Shadow
    public EntityPlayerMP player;

    @Shadow
    public abstract void setPlayerLocation(double x, double y, double z, float yaw, float pitch);

    /** Where the server had him standing before it handled this packet — the only anchor a refusal
     *  can honestly be measured against, because a SERVER-side move (a teleport, a dimension change)
     *  moves this reading too and so never looks like a client claim. */
    private double stellurgyBoundFromX, stellurgyBoundFromY, stellurgyBoundFromZ;
    private boolean stellurgyBoundHaveFrom;
    private boolean stellurgyBoundVanillaAccepted;

    @Inject(method = "processPlayer", at = @At("HEAD"))
    private void stellurgyDeckMovementBoundBefore(CPacketPlayer packet, CallbackInfo ci) {
        final EntityPlayerMP subject = player;
        // processPlayer is entered TWICE per packet: first on the network thread, where vanilla only
        // queues the packet for the server thread and leaves. Read there, "where the server had him"
        // is whatever the server thread is doing to him at that instant - measured 2026-10-04, his
        // shipyard coordinates in the middle of a deck-frame move, which the TAIL of the packet being
        // handled then measured a step of millions of blocks against and refused.
        if (subject == null || !subject.getServerWorld().isCallingFromMinecraftThread()) {
            return;
        }
        stellurgyBoundHaveFrom = true;
        stellurgyBoundVanillaAccepted = false;
        stellurgyBoundFromX = subject.posX;
        stellurgyBoundFromY = subject.posY;
        stellurgyBoundFromZ = subject.posZ;
    }

    @Inject(method = "processPlayer", require = 1, expect = 1, allow = 1,
            at = @At(value = "FIELD", target = "Lnet/minecraft/network/NetHandlerPlayServer;lastGoodX:D",
                    opcode = Opcodes.PUTFIELD, shift = At.Shift.AFTER))
    private void stellurgy$vanillaAcceptedMovement(CPacketPlayer packet, CallbackInfo ci) {
        stellurgyBoundVanillaAccepted = true;
    }

    /**
     * Vanilla's speed check ("moved too quickly") stands down for a player the bound judges: the first
     * {@code isInvulnerableDimensionChange} call in {@code processPlayer} is that check's condition,
     * and answering {@code true} skips it exactly as vanilla skips it across a dimension change. The
     * bound at the TAIL is then the only judge of his step, so no speed of the craft under him can
     * trip a check that does not know the craft is there.
     */
    @Redirect(method = "processPlayer", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/entity/player/EntityPlayerMP;isInvulnerableDimensionChange()Z"))
    private boolean stellurgyDeckBoundReplacesSpeedCheck(EntityPlayerMP subject) {
        return subject.isInvulnerableDimensionChange() || DeckMovementBound.judges(subject);
    }

    @Inject(method = "processPlayer", at = @At("TAIL"))
    private void stellurgyDeckMovementBound(CPacketPlayer packet, CallbackInfo ci) {
        final EntityPlayerMP subject = player;
        if (!stellurgyBoundHaveFrom || !stellurgyBoundVanillaAccepted
                || subject == null || subject.world == null) {
            return;
        }
        if (!dev.stannismod.stellurgy.Stellurgy.serverState().deckMovement.accepts(subject,stellurgyBoundFromX, stellurgyBoundFromY, stellurgyBoundFromZ,
                subject.posX, subject.posY, subject.posZ)) {
            // Refused: put him back where the server had him and tell his client so. Position only —
            // a refused MOVEMENT says nothing about where he was looking.
            setPlayerLocation(stellurgyBoundFromX, stellurgyBoundFromY, stellurgyBoundFromZ,
                    subject.rotationYaw, subject.rotationPitch);
            return;
        }
        DeckFrameTick.acceptClientOwner(subject, ((DeckMovementPacket) packet).stellurgy$deckOwnerShipId());
    }
}
