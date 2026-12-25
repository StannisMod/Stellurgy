package dev.stannismod.stellurgy.command.test;

/**
 * The server-side statics a MECHANICS test may call through {@code /stellurgytest invoke-static}, BY NAME —
 * the mechanics tier's table beside {@link E2EInstrument}, and the only place one is declared. Every other
 * static call is refused at the call by {@link E2EModeGate} on a server launched for a mechanics test.
 *
 * <p>Taken from what the whole server tier asked of a counting server (2026-10-12, every distinct
 * {@code invoke-static} target a full run sent), each row's body read when it was added. A row is matched on
 * the EXACT class and method strings the call carries, before anything loads. The members live in the test
 * source set; what their bodies may write is checked in the build (the test bindings check walks every row
 * and refuses a write to a field outside the test source set).</p>
 */
enum MechanicsInstrument {

    GAS_HARVEST_WINDOW_OPEN("dev.stannismod.stellurgy.test.trace.GasHarvestWindow", "openFlightTick", Kind.RECORDER),
    GAS_HARVEST_WINDOW_CLOSE("dev.stannismod.stellurgy.test.trace.GasHarvestWindow", "close", Kind.RECORDER),
    GAS_HARVEST_WINDOW_ENCODED("dev.stannismod.stellurgy.test.trace.GasHarvestWindow", "encodedMission", Kind.RECORDER),

    SERVER_EVENT_LOG_MARK("dev.stannismod.stellurgy.test.trace.ServerEventLog", "markReply", Kind.READ),
    CRAFT_FIELD_POINT("dev.stannismod.stellurgy.test.trace.CraftFieldReading", "serverPoint", Kind.READ),
    WORLD_BODY_MOVE_OPEN("dev.stannismod.stellurgy.test.trace.WorldBodyMoveWindow", "openServer", Kind.RECORDER),
    WORLD_BODY_MOVE_CLOSE("dev.stannismod.stellurgy.test.trace.WorldBodyMoveWindow", "closeServer", Kind.RECORDER),
    GRAVITY_SAMPLE_OPEN("dev.stannismod.stellurgy.test.trace.GravitySampleWindow", "openServer", Kind.ARMING),
    GRAVITY_SAMPLE_UNAVAILABLE_IDENTITY_OPEN("dev.stannismod.stellurgy.test.trace.GravitySampleWindow", "openWithUnavailableCraftIdentityServer", Kind.ARMING),
    GRAVITY_SAMPLE_CLOSE("dev.stannismod.stellurgy.test.trace.GravitySampleWindow", "closeServer", Kind.ARMING),
    MOVEMENT_EXCHANGE_OPEN("dev.stannismod.stellurgy.test.trace.MovementExchangeWindow", "openServer", Kind.RECORDER),
    MOVEMENT_EXCHANGE_CLOSE("dev.stannismod.stellurgy.test.trace.MovementExchangeWindow", "closeServer", Kind.RECORDER),
    MOUNT_CONTROL_INTERVAL_OPEN("dev.stannismod.stellurgy.test.trace.MountControlIntervalWindow", "openServer", Kind.ARMING),
    MOUNT_CONTROL_INTERVAL_CLOSE("dev.stannismod.stellurgy.test.trace.MountControlIntervalWindow", "closeServer", Kind.ARMING),
    VEHICLE_FOREIGN_RESULT_OPEN("dev.stannismod.stellurgy.test.trace.VehicleForeignResultWindow", "openAfterAcceptedMoves", Kind.ARMING),
    VEHICLE_FIRST_WORLD_RESULT_OPEN("dev.stannismod.stellurgy.test.trace.VehicleForeignResultWindow", "openBeforeFirstWorldMove", Kind.ARMING),
    VEHICLE_FOREIGN_RESULT_CLOSE("dev.stannismod.stellurgy.test.trace.VehicleForeignResultWindow", "closeServer", Kind.ARMING),
    VEHICLE_POSITION_CALCULATION_OPEN("dev.stannismod.stellurgy.test.trace.VehiclePositionCalculationWindow", "openServer", Kind.ARMING),
    VEHICLE_POSITION_CALCULATION_CLOSE("dev.stannismod.stellurgy.test.trace.VehiclePositionCalculationWindow", "closeServer", Kind.ARMING),
    OUTBOUND_QUEUE_RACE_OPEN("dev.stannismod.stellurgy.test.trace.OutboundQueueRaceWindow", "openServer", Kind.ARMING),
    OUTBOUND_QUEUE_RACE_CLOSE("dev.stannismod.stellurgy.test.trace.OutboundQueueRaceWindow", "closeServer", Kind.ARMING),
    SUPPORT_REPORT_REMOVAL_OPEN("dev.stannismod.stellurgy.test.trace.GroundedReportSupportRemoval", "open", Kind.ARMING),
    SUPPORT_REPORT_REMOVAL_CLOSE("dev.stannismod.stellurgy.test.trace.GroundedReportSupportRemoval", "close", Kind.ARMING),
    SERVER_EVENT_LOG_SINCE("dev.stannismod.stellurgy.test.trace.ServerEventLog", "sinceReply", Kind.READ),
    SPAWN_MEMORY_SNAPSHOT("dev.stannismod.stellurgy.test.trace.SpawnMemory", "snapshot", Kind.READ),
    SPAWN_MEMORY_RESET("dev.stannismod.stellurgy.test.trace.SpawnMemory", "reset", Kind.RECORDER),
    MOTION_TRACE_READING("dev.stannismod.stellurgy.test.trace.MotionTrace", "serverReading", Kind.READ),
    MOTION_TRACE_RESET("dev.stannismod.stellurgy.test.trace.MotionTrace", "resetServer", Kind.RECORDER),
    SEAT_DELIVERY_WINDOW_OPEN("dev.stannismod.stellurgy.test.trace.SeatDeliveryWindow", "open", Kind.RECORDER),
    SEAT_DELIVERY_WINDOW_PEEK("dev.stannismod.stellurgy.test.trace.SeatDeliveryWindow", "peek", Kind.RECORDER),
    SEAT_DELIVERY_WINDOW_CLOSE("dev.stannismod.stellurgy.test.trace.SeatDeliveryWindow", "close", Kind.RECORDER),
    DISMOUNT_WINDOW_INPUT_REMOVAL("dev.stannismod.stellurgy.test.trace.DismountWindowInput", "openRemoval", Kind.ARMING),
    DISMOUNT_WINDOW_INPUT_REMOUNT("dev.stannismod.stellurgy.test.trace.DismountWindowInput", "openRemount", Kind.ARMING),
    DISMOUNT_WINDOW_INPUT_OCCUPANT("dev.stannismod.stellurgy.test.trace.DismountWindowInput", "openOtherOccupant", Kind.ARMING),
    DISMOUNT_WINDOW_INPUT_ELYTRA("dev.stannismod.stellurgy.test.trace.DismountWindowInput", "openElytraFlight", Kind.ARMING),
    DISMOUNT_WINDOW_INPUT_OCCUPANT_ID("dev.stannismod.stellurgy.test.trace.DismountWindowInput", "occupantId", Kind.READ),
    DISMOUNT_WINDOW_INPUT_CLOSE("dev.stannismod.stellurgy.test.trace.DismountWindowInput", "close", Kind.ARMING),
    PHYSICS_STEP_WINDOW_OPEN("dev.stannismod.stellurgy.test.trace.PhysicsStepWindow", "open", Kind.RECORDER),
    PHYSICS_STEP_WINDOW_CLOSE("dev.stannismod.stellurgy.test.trace.PhysicsStepWindow", "close", Kind.RECORDER),
    CONTACT_COST_WINDOW_OPEN("dev.stannismod.stellurgy.test.trace.ContactCostWindow", "open", Kind.RECORDER),
    CONTACT_COST_WINDOW_CLOSE("dev.stannismod.stellurgy.test.trace.ContactCostWindow", "close", Kind.RECORDER),
    HULL_GRID_WINDOW_OPEN("dev.stannismod.stellurgy.test.trace.HullGridWindow", "open", Kind.RECORDER),
    HULL_GRID_WINDOW_CLOSE("dev.stannismod.stellurgy.test.trace.HullGridWindow", "close", Kind.RECORDER),
    HULL_TERRAIN_WINDOW_OPEN("dev.stannismod.stellurgy.test.trace.HullTerrainWindow", "open", Kind.RECORDER),
    HULL_TERRAIN_WINDOW_CLOSE("dev.stannismod.stellurgy.test.trace.HullTerrainWindow", "close", Kind.RECORDER),
    RELEASED_CLAIM_TOUCH_OPEN("dev.stannismod.stellurgy.test.trace.ReleasedClaimTouchArming", "open", Kind.RECORDER),
    RELEASED_CLAIM_TOUCH_CLOSE("dev.stannismod.stellurgy.test.trace.ReleasedClaimTouchArming", "close", Kind.RECORDER),
    SIDE_TRACE_DISCARD_WINDOWS("dev.stannismod.stellurgy.test.trace.SideTrace", "discardServerWindows", Kind.RECORDER),
    // A window the behaviour mixin MixinArrivalSpawnMountRefusal reads to refuse that many seat mounts; open and
    // close write only the window's own count.
    MOUNT_REFUSAL_ARMING_OPEN("dev.stannismod.stellurgy.test.trace.MountRefusalArming", "open", Kind.RECORDER),
    MOUNT_REFUSAL_ARMING_CLOSE("dev.stannismod.stellurgy.test.trace.MountRefusalArming", "close", Kind.RECORDER),
    SUBSYSTEM_SOLVE_OPEN("dev.stannismod.stellurgy.test.trace.SubsystemSolveWindow", "open", Kind.RECORDER),
    SUBSYSTEM_SOLVE_CLOSE("dev.stannismod.stellurgy.test.trace.SubsystemSolveWindow", "close", Kind.RECORDER),
    NETWORK_UNLOAD_OPEN("dev.stannismod.stellurgy.test.trace.NetworkWorldUnloadWindow", "open", Kind.RECORDER),
    NETWORK_UNLOAD_CLOSE("dev.stannismod.stellurgy.test.trace.NetworkWorldUnloadWindow", "close", Kind.RECORDER),
    SUBSYSTEM_TICK_OPEN("dev.stannismod.stellurgy.test.trace.SubsystemTickWindow", "openSpan", Kind.RECORDER),
    SUBSYSTEM_TICK_CLOSE("dev.stannismod.stellurgy.test.trace.SubsystemTickWindow", "close", Kind.RECORDER),
    PLANET_NBT_WIRE_OPEN("dev.stannismod.stellurgy.test.trace.PlanetNbtWireWindow", "open", Kind.RECORDER),
    PLANET_NBT_WIRE_CLOSE("dev.stannismod.stellurgy.test.trace.PlanetNbtWireWindow", "close", Kind.RECORDER),
    PLANET_NBT_WIRE_INCLUDE("dev.stannismod.stellurgy.test.trace.PlanetNbtWireWindow", "includeDimension", Kind.RECORDER),
    ATTITUDE_PACE_WINDOW_OPEN("dev.stannismod.stellurgy.test.trace.AttitudePaceWindow", "open", Kind.RECORDER),
    ATTITUDE_PACE_WINDOW_CLOSE("dev.stannismod.stellurgy.test.trace.AttitudePaceWindow", "close", Kind.RECORDER),
    // A window the behaviour mixin MixinFlightComputerMidStepPublication reads to stage one mid-step command
    // publication on the flight computer it watches; open and close write only the window's own pairing state.
    MID_STEP_PUBLICATION_OPEN("dev.stannismod.stellurgy.test.trace.MidStepPublicationWindow", "open", Kind.RECORDER),
    MID_STEP_PUBLICATION_CLOSE("dev.stannismod.stellurgy.test.trace.MidStepPublicationWindow", "close", Kind.RECORDER),
    WHEEL_SEED_PUBLICATION_OPEN("dev.stannismod.stellurgy.test.trace.WheelSeedPublicationWindow", "open", Kind.RECORDER),
    WHEEL_SEED_PUBLICATION_CLOSE("dev.stannismod.stellurgy.test.trace.WheelSeedPublicationWindow", "close", Kind.RECORDER),
    // A window the behaviour mixin MixinWorldOrphanTileCut reads to hold removal at one position during a
    // block cut; arms test-owned suppression only, and open and close write only the window's own summary.
    ORPHAN_TILE_CUT_OPEN("dev.stannismod.stellurgy.test.trace.OrphanTileCutWindow", "open", Kind.ARMING),
    ORPHAN_TILE_CUT_CLOSE("dev.stannismod.stellurgy.test.trace.OrphanTileCutWindow", "close", Kind.ARMING);

    /** What an instrument does; the kind is the claim a reviewer checks against the body. */
    enum Kind {
        /** Answers a value of the test's own recorders; writes nothing. */
        READ,
        /** Opens, peeks, closes or clears a recording the test owns; writes only that recording's state. */
        RECORDER,
        /** Arms test-owned behaviour without calling the production decision from the bridge.
         *  An immutable enum value, created once at class initialisation for the class lifetime. */
        ARMING
    }

    /**
     * The instrument's class, as the call names it. Effectively final — a constant: written once by the
     * constructor at class initialisation, for the JVM's life, and a String is immutable.
     */
    private final String className;
    /** The instrument's method. Effectively final — a constant, written as {@link #className} is. */
    private final String methodName;
    /** What it does. Effectively final — a constant, written as {@link #className} is; an enum value. */
    private final Kind kind;

    MechanicsInstrument(String className, String methodName, Kind kind) {
        this.className = className;
        this.methodName = methodName;
        this.kind = kind;
    }

    /** The instrument {@code className#methodName} names, or {@code null} when it is none. */
    static MechanicsInstrument named(String className, String methodName) {
        for (MechanicsInstrument instrument : values()) {
            if (instrument.className.equals(className) && instrument.methodName.equals(methodName)) {
                return instrument;
            }
        }
        return null;
    }

    /** Every row as {@code class#method}, for a refusal to name. */
    static String listing() {
        StringBuilder out = new StringBuilder("[");
        for (MechanicsInstrument instrument : values()) {
            if (out.length() > 1) {
                out.append(", ");
            }
            out.append(instrument.className).append('#').append(instrument.methodName);
        }
        return out.append(']').toString();
    }
}
