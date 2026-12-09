package dev.stannismod.stellurgy.test.trace;

import java.util.HashSet;
import java.util.Set;

import net.minecraft.entity.Entity;
import net.minecraft.network.play.client.CPacketPlayer;
import org.valkyrienskies.mod.common.network.IHasPlayerMovementData;
import org.valkyrienskies.mod.common.network.PlayerMovementData;

import dev.stannismod.stellurgy.integration.vs.DeckFrameTick;
import dev.stannismod.stellurgy.integration.vs.DeckHeld;
import dev.stannismod.stellurgy.network.DeckMovementPacket;

/**
 * Scenario-owned correlation of immutable movement metadata, without adding bytes to the protocol.
 * The client records its first send after observed seed expiry or refusal. The server records receipts only
 * while its matching window is open. An earlier identical send makes correlation explicitly blind.
 */
public final class MovementExchangeWindow implements TraceWindow {
    private final boolean client;
    private final int dimension;
    private final int entityId;
    private final Set<String> earlierSends = new HashSet<>();
    private String expiredShip;
    private boolean firstSent;
    private String refusedShip;
    private boolean firstRefusedSent;
    private int movementPass;
    private int ownerChangePass;
    private String changedOwner;
    private boolean ownerSent;
    private net.minecraft.util.math.BlockPos lastGroundedWorldFeetCell;

    private MovementExchangeWindow(boolean client, int dimension, int entityId) {
        this.client = client;
        this.dimension = dimension;
        this.entityId = entityId;
    }

    /** Opens only the recorder; it never changes a packet or a pending seed. */
    public static int openClient() {
        return SideTrace.client().open(new MovementExchangeWindow(true, 0, 0));
    }

    public static int openServer(int dimension, int entityId) {
        return SideTrace.here().open(new MovementExchangeWindow(false, dimension, entityId));
    }

    public static int closeClient(int handle) {
        SideTrace.client().close(handle, MovementExchangeWindow.class);
        return handle;
    }

    public static int closeServer(int handle) {
        SideTrace.here().close(handle, MovementExchangeWindow.class);
        return handle;
    }

    public static void seedOutcome(Entity body, String ship, String outcome) {
        if (!body.world.isRemote || !("expired".equals(outcome) || "refused-by-deck".equals(outcome))) {
            return;
        }
        for (MovementExchangeWindow window : SideTrace.of(body.world).windows(MovementExchangeWindow.class)) {
            if (window.client && "refused-by-deck".equals(outcome) && window.refusedShip == null) {
                window.refusedShip = ship;
            } else if (window.client && "expired".equals(outcome) && window.expiredShip == null) {
                window.expiredShip = ship;
            }
        }
    }

    public static void sent(Entity body, CPacketPlayer packet) {
        for (MovementExchangeWindow window : SideTrace.of(body.world).windows(MovementExchangeWindow.class)) {
            if (!window.client) {
                continue;
            }
            TestTrace.instrument(body, "movement_exchange_events");
            String wire = metadataKey(packet);
            if (window.refusedShip != null && !window.firstRefusedSent) {
                window.firstRefusedSent = true;
                TestTrace.record(body, "first_refused_movement_sent", "\"ship\":\""
                        + TestTrace.json(window.refusedShip) + "\",\"unique\":"
                        + !window.earlierSends.contains(wire) + "," + payload(body, wire));
            }
            if (window.changedOwner != null && !window.ownerSent
                    && window.changedOwner.equals(((DeckMovementPacket) packet).stellurgy$deckOwnerShipId())) {
                window.ownerSent = true;
                TestTrace.record(body, "owner_change_movement_sent", "\"ship\":\""
                        + window.changedOwner + "\",\"reportPassDelta\":"
                        + (window.movementPass - window.ownerChangePass) + "," + payload(body, wire));
            }
            if (window.firstSent) {
                continue;
            }
            if (window.expiredShip == null) {
                window.earlierSends.add(wire);
            } else {
                window.firstSent = true;
                TestTrace.record(body, "first_expired_movement_sent",
                        "\"ship\":\"" + TestTrace.json(window.expiredShip) + "\",\"unique\":"
                                + !window.earlierSends.contains(wire) + "," + payload(body, wire));
            }
        }
    }

    public static void movementInputs(Entity body, int reportAge, double reportedX, double reportedY,
                                      double reportedZ, float reportedYaw, float reportedPitch,
                                      boolean reportedGround) {
        for (MovementExchangeWindow window : SideTrace.of(body.world).windows(MovementExchangeWindow.class)) {
            if (!window.client) {
                continue;
            }
            window.movementPass++;
            String owner = DeckFrameTick.heldShipId(body);
            // EntityPlayerSP.getPosition is a command anchor offset by half a block on every axis.
            net.minecraft.util.math.BlockPos feetCell = new net.minecraft.util.math.BlockPos(
                    body.posX, body.getEntityBoundingBox().minY, body.posZ);
            if (owner != null || !body.onGround) {
                window.lastGroundedWorldFeetCell = null;
            } else if (!feetCell.equals(window.lastGroundedWorldFeetCell)) {
                window.lastGroundedWorldFeetCell = feetCell;
                TestTrace.record(body, "client_grounded_without_deck", "\"x\":" + feetCell.getX()
                        + ",\"y\":" + feetCell.getY() + ",\"z\":" + feetCell.getZ());
            }
            DeckHeld reported = (DeckHeld) body;
            if (window.changedOwner == null && owner != null && reported.stellurgy$hasClientDeckOwner()
                    && !owner.equals(reported.stellurgy$clientDeckOwnerShipId())) {
                window.changedOwner = owner;
                window.ownerChangePass = window.movementPass;
                double dx = body.posX - reportedX;
                double dy = body.getEntityBoundingBox().minY - reportedY;
                double dz = body.posZ - reportedZ;
                double deltaSquared = dx * dx + dy * dy + dz * dz;
                boolean lookChanged = body.rotationYaw != reportedYaw || body.rotationPitch != reportedPitch;
                boolean groundChanged = body.onGround != reportedGround;
                // The original method increments age before testing its 20-tick report interval.
                boolean quiet = deltaSquared <= 9.0E-4 && !lookChanged && !groundChanged && reportAge < 19;
                TestTrace.record(body, "owner_change_report_inputs", "\"ship\":\"" + owner
                        + "\",\"positionDeltaSquared\":" + deltaSquared + ",\"lookChanged\":" + lookChanged
                        + ",\"groundChanged\":" + groundChanged + ",\"reportAge\":" + reportAge
                        + ",\"quietWithoutOwner\":" + quiet);
            }
        }
    }

    public static void received(Entity body, CPacketPlayer packet) {
        for (MovementExchangeWindow window : SideTrace.of(body.world).windows(MovementExchangeWindow.class)) {
            if (!window.client && window.dimension == body.dimension && window.entityId == body.getEntityId()) {
                TestTrace.instrument(body, "movement_exchange_events");
                TestTrace.record(body, "movement_exchange_received", payload(body, metadataKey(packet)));
            }
        }
    }

    private static String payload(Entity body, String wire) {
        String owner = DeckFrameTick.heldShipId(body);
        DeckHeld declaration = (DeckHeld) body;
        String accepted = declaration.stellurgy$clientDeckOwnerShipId();
        return "\"e\":" + body.getEntityId() + ",\"wire\":\"" + TestTrace.json(wire)
                + "\",\"aboard\":" + (owner == null ? "null" : "\"" + TestTrace.json(owner) + "\"")
                + ",\"ownerKnown\":" + declaration.stellurgy$hasClientDeckOwner()
                + ",\"declaredOwner\":" + (accepted == null ? "null" : "\"" + TestTrace.json(accepted) + "\"");
    }

    /** Include explicit ownership; IEEE hex preserves movement doubles across encode/decode. */
    public static String metadataKey(CPacketPlayer packet) {
        PlayerMovementData data = ((IHasPlayerMovementData) packet).getPlayerMovementData();
        if (data == null) {
            throw new IllegalStateException("movement metadata was unavailable at the observation seam");
        }
        return ((DeckMovementPacket) packet).stellurgy$deckOwnerShipId() + "|"
                + data.getLastTouchedShipId() + "|" + data.getTicksSinceTouchedLastShip() + "|"
                + data.getTicksPartOfGround() + "|" + Double.toHexString(data.getPlayerPosInShip().x()) + "|"
                + Double.toHexString(data.getPlayerPosInShip().y()) + "|"
                + Double.toHexString(data.getPlayerPosInShip().z()) + "|"
                + Double.toHexString(data.getPlayerLookInShip().x()) + "|"
                + Double.toHexString(data.getPlayerLookInShip().y()) + "|"
                + Double.toHexString(data.getPlayerLookInShip().z()) + "|" + data.isOnGround();
    }
}
