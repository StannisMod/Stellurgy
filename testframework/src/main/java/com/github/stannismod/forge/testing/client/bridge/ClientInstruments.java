package com.github.stannismod.forge.testing.client.bridge;

import java.util.ArrayList;
import java.util.List;

/**
 * The client-side statics an e2e may call ({@code invoke_static_int}), BY NAME: one row per (class,
 * method), each with its kind. Anything else is refused at the call.
 *
 * <p><b>The table is code.</b> It was a text file on the test classpath until 2026-10-09, and a file under
 * the build directory is one the test JVM can rewrite before the client boots; a row compiled into the
 * bridge cannot be. The rows name the consuming project's instruments — this harness is vendored into
 * that project and edited in place, so the table lives where the bridge reads it, not in a resource the
 * bridge discovers.</p>
 *
 * <p><b>Why names and not a package.</b> A package admits every static anybody ever writes there — a helper
 * that calls the mod, one that clears a property — and each is a decision the player never made. A row
 * names one member whose body was read when the row was added; a new static is unusable in an e2e until
 * somebody has said what it is, here. What the body may reach is also checked in the build: the test
 * bindings check walks every row's method and refuses a write outside the test source set or a call into
 * the game beyond the reads it names.</p>
 */
public final class ClientInstruments {

    /**
     * What an instrument does; the kind is the claim a reviewer checks against the body. An e2e admits
     * RECORDER and READ only ({@link #rows}); a mechanics client admits every kind ({@link #mechanicsRows}).
     */
    public enum Kind {
        /**
         * Opens, peeks or closes a recording window the test owns; writes only the window's own state.
         */
        RECORDER,
        /**
         * Answers a value; writes nothing.
         */
        READ,
        /**
         * Arms a one-shot arrangement a declared test mixin carries out (a shove, a packet hand-over).
         */
        ARMING,
        /**
         * Feeds RAW input to the mod's own entry point the input handler calls — never the decision's outcome.
         */
        FEED_INPUT,
        /** Sends the mod's own packet from a forged client-side origin, to exercise the server's handling. */
        FORGED_PACKET,
        /** Constructs or changes a game object owned by a mechanics fixture, never a shared registry. */
        ARRANGE,
        /** Calls a native mechanic on an object owned by a mechanics fixture. */
        TRIGGER
    }

    private ClientInstruments() {
    }

    /**
     * Every row, as {@code {class, method, kind}} — a new list on every call, so nothing holds the table but
     * this method's body.
     */
    public static List<String[]> rows() {
        List<String[]> rows = new ArrayList<>();
        // The seat-gate window SeatDelivery opens on the client.
        rows.add(new String[]{"dev.stannismod.stellurgy.test.trace.SeatGateWindow", "open", Kind.RECORDER.name()});
        rows.add(new String[]{"dev.stannismod.stellurgy.test.trace.SeatGateWindow", "peek", Kind.RECORDER.name()});
        rows.add(new String[]{"dev.stannismod.stellurgy.test.trace.SeatGateWindow", "close", Kind.RECORDER.name()});
        return rows;
    }

    /**
     * Every row a MECHANICS client admits ({@code invoke_static_int}), as {@code {class, method, kind}}: the
     * e2e's rows and the mechanics tier's own — taken from what a counting run of the whole client tier
     * asked (2026-10-12), each body read when its row was added. A new list on every call.
     */
    public static List<String[]> mechanicsRows() {
        List<String[]> rows = rows();
        String trace = "dev.stannismod.stellurgy.test.trace.";
        String client = "dev.stannismod.stellurgy.test.client.";
        for (String window : new String[]{"DeckCameraState", "DeckGateWindow", "FlightCameraState", "RemoteModelWindow",
                "RenderFrameWindow", "LodIdentityWindow"}) {
            rows.add(new String[]{trace + window, "open", Kind.RECORDER.name()});
            rows.add(new String[]{trace + window, "peek", Kind.RECORDER.name()});
            rows.add(new String[]{trace + window, "close", Kind.RECORDER.name()});
        }
        for (String window : new String[]{"DeckPoseTraceWindow", "FrameStepWindow"}) {
            rows.add(new String[]{trace + window, "open", Kind.RECORDER.name()});
            rows.add(new String[]{trace + window, "close", Kind.RECORDER.name()});
        }
        rows.add(new String[]{trace + "SideTrace", "discardClientWindows", Kind.RECORDER.name()});
        rows.add(new String[]{trace + "RemoteModelWindow", "openWithCraftField", Kind.RECORDER.name()});
        rows.add(new String[]{trace + "RemoteModelWindow", "openWithTwoCraftFields", Kind.RECORDER.name()});
        rows.add(new String[]{trace + "RemoteModelWindow", "inspectField", Kind.READ.name()});
        rows.add(new String[]{trace + "FieldHostDataWindow", "openForBodyWithPeer", Kind.RECORDER.name()});
        rows.add(new String[]{trace + "FieldHostDataWindow", "close", Kind.RECORDER.name()});
        rows.add(new String[]{trace + "FieldHostDataWindow", "hideCandidateSnapshot", Kind.ARMING.name()});
        rows.add(new String[]{trace + "FieldHostDataWindow", "hideHostPhysics", Kind.ARMING.name()});
        rows.add(new String[]{trace + "FieldHostDataWindow", "hideHostChunks", Kind.ARMING.name()});
        rows.add(new String[]{trace + "FieldHostDataWindow", "hideEmitterState", Kind.ARMING.name()});
        rows.add(new String[]{trace + "PlayConnectionPacketWindow", "openForBody", Kind.ARMING.name()});
        rows.add(new String[]{trace + "PlayConnectionPacketWindow", "close", Kind.RECORDER.name()});
        rows.add(new String[]{trace + "PlayConnectionPacketWindow", "release", Kind.ARMING.name()});
        rows.add(new String[]{trace + "PlayConnectionPacketWindow", "releaseOnDisconnect", Kind.ARMING.name()});
        rows.add(new String[]{trace + "CraftCandidateReadWindow", "open", Kind.RECORDER.name()});
        rows.add(new String[]{trace + "CraftCandidateReadWindow", "close", Kind.RECORDER.name()});
        rows.add(new String[]{trace + "CraftCandidateReadWindow", "followReplacementWorld", Kind.RECORDER.name()});
        rows.add(new String[]{trace + "CraftCandidateReadWindow", "read", Kind.READ.name()});
        rows.add(new String[]{trace + "CraftCandidateReadWindow", "failNext", Kind.ARMING.name()});
        rows.add(new String[]{trace + "CraftCandidateReadWindow", "failDuringIteration", Kind.ARMING.name()});
        rows.add(new String[]{trace + "ShipReplicationTaskWindow", "openIndex", Kind.ARMING.name()});
        rows.add(new String[]{trace + "ShipReplicationTaskWindow", "openLinearPose", Kind.ARMING.name()});
        rows.add(new String[]{trace + "ShipReplicationTaskWindow", "openAngularPose", Kind.ARMING.name()});
        rows.add(new String[]{trace + "ShipReplicationTaskWindow", "release", Kind.ARMING.name()});
        rows.add(new String[]{trace + "ShipReplicationTaskWindow", "releaseOnWorldUnload", Kind.ARMING.name()});
        rows.add(new String[]{trace + "ShipReplicationTaskWindow", "close", Kind.ARMING.name()});
        rows.add(new String[]{trace + "MovementExchangeWindow", "openClient", Kind.RECORDER.name()});
        rows.add(new String[]{trace + "MovementExchangeWindow", "closeClient", Kind.RECORDER.name()});
        rows.add(new String[]{trace + "RespawnPacketArming", "open", Kind.ARMING.name()});
        rows.add(new String[]{trace + "RespawnPacketArming", "close", Kind.ARMING.name()});
        rows.add(new String[]{trace + "ShoveArming", "open", Kind.ARMING.name()});
        rows.add(new String[]{trace + "ShoveArming", "openWithWorldDeclaration", Kind.ARMING.name()});
        rows.add(new String[]{trace + "ShoveArming", "close", Kind.ARMING.name()});
        rows.add(new String[]{trace + "LathePoseArming", "open", Kind.ARMING.name()});
        rows.add(new String[]{trace + "LathePoseArming", "close", Kind.ARMING.name()});
        rows.add(new String[]{trace + "MetalworkingPoseArming", "open", Kind.ARMING.name()});
        rows.add(new String[]{trace + "MetalworkingPoseArming", "close", Kind.ARMING.name()});
        rows.add(new String[]{client + "CaptureResolution", "resizeTo", Kind.ARMING.name()});
        rows.add(new String[]{client + "CaptureResolution", "fovTenths", Kind.READ.name()});
        rows.add(new String[]{trace + "RocketRenderArming", "open", Kind.ARMING.name()});
        rows.add(new String[]{trace + "RocketRenderArming", "close", Kind.ARMING.name()});
        rows.add(new String[]{trace + "MachineRenderArming", "open", Kind.ARMING.name()});
        rows.add(new String[]{trace + "MachineRenderArming", "close", Kind.ARMING.name()});
        rows.add(new String[]{trace + "RocketEngineSoundWindow", "openLiveAtPlayer", Kind.ARRANGE.name()});
        rows.add(new String[]{trace + "RocketEngineSoundWindow", "openWithoutRocket", Kind.ARRANGE.name()});
        rows.add(new String[]{trace + "RocketEngineSoundWindow", "killOwnedRocket", Kind.ARRANGE.name()});
        rows.add(new String[]{trace + "RocketEngineSoundWindow", "sample", Kind.TRIGGER.name()});
        rows.add(new String[]{trace + "RocketEngineSoundWindow", "close", Kind.RECORDER.name()});
        rows.add(new String[]{trace + "OrbitalRegistryWriteWindow", "openSatellite", Kind.ARRANGE.name()});
        rows.add(new String[]{trace + "OrbitalRegistryWriteWindow", "write", Kind.TRIGGER.name()});
        rows.add(new String[]{trace + "OrbitalRegistryWriteWindow", "close", Kind.RECORDER.name()});
        rows.add(new String[]{trace + "SkyFrameWindow", "open", Kind.RECORDER.name()});
        rows.add(new String[]{trace + "SkyOwnerWindow", "open", Kind.RECORDER.name()});
        rows.add(new String[]{trace + "SkyOwnerWindow", "close", Kind.RECORDER.name()});
        rows.add(new String[]{trace + "HyperspaceSkyWindow", "open", Kind.RECORDER.name()});
        rows.add(new String[]{trace + "HyperspaceSkyWindow", "close", Kind.RECORDER.name()});
        rows.add(new String[]{trace + "HyperspaceSkyWindow", "sneakKeyCode", Kind.READ.name()});
        rows.add(new String[]{trace + "IntegratedNetworkSessionWindow", "openAt", Kind.RECORDER.name()});
        rows.add(new String[]{trace + "IntegratedNetworkSessionWindow", "close", Kind.RECORDER.name()});
        rows.add(new String[]{trace + "PlanetNbtWireWindow", "open", Kind.RECORDER.name()});
        rows.add(new String[]{trace + "PlanetNbtWireWindow", "close", Kind.RECORDER.name()});
        rows.add(new String[]{trace + "PlanetNbtWireWindow", "includeDimension", Kind.RECORDER.name()});
        rows.add(new String[]{trace + "SkyFrameWindow", "close", Kind.RECORDER.name()});
        rows.add(new String[]{trace + "SkyCloudInputWindow", "open", Kind.ARMING.name()});
        rows.add(new String[]{trace + "SkyCloudInputWindow", "empty", Kind.ARRANGE.name()});
        rows.add(new String[]{trace + "SkyCloudInputWindow", "populated", Kind.ARRANGE.name()});
        rows.add(new String[]{trace + "SkyCloudInputWindow", "close", Kind.ARMING.name()});
        rows.add(new String[]{trace + "WarpSkyArming", "open", Kind.ARMING.name()});
        rows.add(new String[]{trace + "WarpSkyArming", "close", Kind.ARMING.name()});
        rows.add(new String[]{trace + "EngineHoldWindow", "open", Kind.RECORDER.name()});
        rows.add(new String[]{trace + "EngineHoldWindow", "peek", Kind.RECORDER.name()});
        rows.add(new String[]{trace + "EngineHoldWindow", "close", Kind.RECORDER.name()});
        // Holds an error open in every craft's shown velocity, for the behaviour mixin that adds it where the
        // interpolator answers: the client retiring a mispredicted pose, which the held-teleport scenario arranges.
        rows.add(new String[]{trace + "ShownVelocitySkew", "open", Kind.ARMING.name()});
        rows.add(new String[]{trace + "ShownVelocitySkew", "close", Kind.ARMING.name()});
        rows.add(new String[]{trace + "VehicleWildClaimWindow", "openAfterControlledSteps", Kind.ARMING.name()});
        rows.add(new String[]{trace + "VehicleWildClaimWindow", "close", Kind.ARMING.name()});
        rows.add(new String[]{trace + "VehicleWildClaimWindow", "replayAfterMountChange", Kind.ARMING.name()});
        rows.add(new String[]{trace + "VehicleWildClaimWindow", "replayOnCurrentMount", Kind.ARMING.name()});
        rows.add(new String[]{trace + "VehicleWildClaimWindow", "replayCapturedAfterPlacement", Kind.ARMING.name()});
        rows.add(new String[]{trace + "VehicleCorrectionChunkGap", "open", Kind.ARMING.name()});
        rows.add(new String[]{trace + "VehicleCorrectionChunkGap", "close", Kind.ARMING.name()});
        rows.add(new String[]{trace + "VehicleCorrectionChunkGap", "cycleController", Kind.ARMING.name()});
        rows.add(new String[]{trace + "VehicleCorrectionChunkGap", "zeroHealth", Kind.ARMING.name()});
        rows.add(new String[]{trace + "VehicleCorrectionChunkGap", "openWithMissingPose", Kind.ARMING.name()});
        rows.add(new String[]{trace + "VehicleCorrectionChunkGap", "restorePoseAfterFloorData", Kind.ARMING.name()});
        rows.add(new String[]{trace + "PendingMountSeedWindow", "openForControllerCycle", Kind.ARMING.name()});
        rows.add(new String[]{trace + "PendingMountSeedWindow", "close", Kind.ARMING.name()});
        // Holds the client's ship load decisions for the behaviour mixin that skips the pass while a window is
        // open: the client that fell behind, which the lagging-reload scenario arranges.
        rows.add(new String[]{trace + "ShipLoadDecisionHold", "open", Kind.ARMING.name()});
        rows.add(new String[]{trace + "ShipLoadDecisionHold", "release", Kind.ARMING.name()});
        rows.add(new String[]{trace + "ShipLoadDecisionHold", "close", Kind.ARMING.name()});
        rows.add(new String[]{trace + "ClientChunkArrivalHold", "open", Kind.ARMING.name()});
        rows.add(new String[]{trace + "ClientChunkArrivalHold", "openAroundBlockCell", Kind.ARMING.name()});
        rows.add(new String[]{trace + "ClientChunkArrivalHold", "release", Kind.ARMING.name()});
        rows.add(new String[]{trace + "ClientChunkArrivalHold", "close", Kind.ARMING.name()});
        // Renders the client half of the flight recorder and records it in the client's own log at the moment
        // the test asks: the smoothness scenario's client read.
        rows.add(new String[]{trace + "MotionTraceClientSummary", "record", Kind.RECORDER.name()});
        rows.add(new String[]{client + "ClientDimensions", "forgeRegisteredOnClient", Kind.READ.name()});
        rows.add(new String[]{client + "JeiRegistrationReading", "readOnClient", Kind.READ.name()});
        rows.add(new String[]{client + "MachineGuiReading", "energyOnClient", Kind.READ.name()});
        rows.add(new String[]{client + "MachineGuiReading", "scrollOnClient", Kind.READ.name()});
        rows.add(new String[]{client + "MachineGuiReading", "originOnClient", Kind.READ.name()});
        rows.add(new String[]{client + "MachineGuiReading", "screenTextsOnClient", Kind.READ.name()});
        rows.add(new String[]{client + "ClientDimensions", "stationDimensionOnClient", Kind.READ.name()});
        rows.add(new String[]{client + "ClientTextFields", "coordinateOnClient", Kind.READ.name()});
        rows.add(new String[]{client + "ClientDimensions", "stellurgyRegistryOnClient", Kind.READ.name()});
        rows.add(new String[]{client + "ClientShipRenderTiles", "inClaimOnClient", Kind.READ.name()});
        rows.add(new String[]{client + "ClientSpaceClock", "nowOnClient", Kind.READ.name()});
        rows.add(new String[]{client + "ClientSpaceClock", "hasSyncOnClient", Kind.READ.name()});
        rows.add(new String[]{client + "ItemModelReader", "airDrawsMissingOnClient", Kind.READ.name()});
        rows.add(new String[]{client + "ItemModelReader", "repairWelderDrawsMissingOnClient", Kind.READ.name()});
        rows.add(new String[]{client + "SatelliteBuilderView", "output", Kind.READ.name()});
        rows.add(new String[]{client + "SatelliteBuilderView", "supplied", Kind.READ.name()});
        rows.add(new String[]{client + "ForgedMachinePress", "pressOnClient", Kind.FORGED_PACKET.name()});
        rows.add(new String[]{client + "ForgedEntityPress", "pressOnClient", Kind.FORGED_PACKET.name()});
        // The one production member: the method the mouse handler calls with a raw delta while the pilot is
        // seated. It is fed the raw input; what it decides is the subject of the tests that call it.
        rows.add(new String[]{"dev.stannismod.stellurgy.client.KeyBindings", "acceptShipPilotMouseDelta",
                Kind.FEED_INPUT.name()});
        // Arranges the forecast panel's input snapshot on the open fixture's client tile, so the
        // multi-line wrap, the scroll and the scrollbar run through the real frame pipeline. Never
        // a player's act: mechanics only, which is why rows() above does not carry it.
        rows.add(new String[]{client + "NavForecastArrangement", "applyForecastMode", Kind.ARRANGE.name()});
        // Seat mount/rider tick-delivery mechanics test: reads one client snapshot, and arranges S by
        // vanilla's own client chunk-unload entry point. Never in rows(), so an e2e cannot call either.
        rows.add(new String[]{client + "ClientSeatTickInstrument", "snapshotOnClient", Kind.READ.name()});
        rows.add(new String[]{client + "ClientSeatTickInstrument", "unloadClientChunkOnClient", Kind.ARRANGE.name()});
        return rows;
    }

    /**
     * The kind of {@code className#method} among the mechanics rows, or {@code null} when it is none.
     */
    static Kind mechanicsKindOf(String className, String method) {
        for (String[] row : mechanicsRows()) {
            if (row[0].equals(className) && row[1].equals(method)) {
                return Kind.valueOf(row[2]);
            }
        }
        return null;
    }

    /**
     * What the mechanics table holds, for a refusal to name.
     */
    static String describeMechanics() {
        StringBuilder out = new StringBuilder("[");
        for (String[] row : mechanicsRows()) {
            if (out.length() > 1) {
                out.append(", ");
            }
            out.append(row[0]).append('#').append(row[1]);
        }
        return out.append(']').toString();
    }

    /**
     * The kind of {@code className#method}, or {@code null} when it is no instrument.
     */
    static Kind kindOf(String className, String method) {
        for (String[] row : rows()) {
            if (row[0].equals(className) && row[1].equals(method)) {
                return Kind.valueOf(row[2]);
            }
        }
        return null;
    }

    /**
     * What the table holds, for a refusal to name.
     */
    static String describe() {
        StringBuilder out = new StringBuilder("[");
        for (String[] row : rows()) {
            if (out.length() > 1) {
                out.append(", ");
            }
            out.append(row[0]).append('#').append(row[1]);
        }
        return out.append(']').toString();
    }
}
