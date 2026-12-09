package dev.stannismod.stellurgy.network;

/** The play connection pairs a server's origin record with the vanilla position packet it describes. */
public interface TeleportOriginReceiver {

    void stellurgy$rememberTeleportOrigin(int teleportId, boolean automatic);
}
