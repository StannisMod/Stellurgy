package dev.stannismod.stellurgy.test.trace;

import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.*;

/**
 * The plugin of {@code mixins.stellurgy.test.json}, and the one place each of its mixins is declared an
 * OBSERVATION or a BEHAVIOUR.
 *
 * <p>"Our test mixins are installed" is a checkable fact without anything here: the configuration is
 * {@code required}, and the server's event log hangs on {@code MinecraftServer} by one of its mixins,
 * so a log that answers at all is the proof the configuration was applied ({@link ServerEventLog}).</p>
 *
 * <p><b>In a child that serves an e2e only the OBSERVATIONS are applied</b> — default deny: a mixin in
 * neither list is not applied there either. An e2e walks a player's path through the game as it ships, so
 * nothing may change what that game does: a mixin that keeps every world ticking with no player near, holds
 * every ship loaded, or shoves a body is a mechanics test's arrangement and is absent from an e2e's child.
 * The mode is read ONCE, when mixin makes this plugin at the child's launch, and held here; every other
 * child applies both lists.</p>
 *
 * <p>A mixin is an OBSERVATION when it records and changes nothing the game decides: an {@code @Inject}
 * that only reads and records, a {@code @Redirect} or {@code @ModifyArg} that performs the original call
 * with the original arguments and returns what it returned, an accessor or invoker that only reads. That
 * is a claim about its body, checked when it is listed. Classified 2026-10-09 by reading every redirect,
 * argument modifier, accessor and invoker body and scanning every injection for a write to the game's
 * state. The build's {@code checkTestBindings} fails on a mixin of the configuration that is in neither
 * list, in both, or in a list and not in the configuration.</p>
 */
public class StellurgyTestMixinPlugin implements IMixinConfigPlugin {

    /**
     * The package of the configuration's mixins.
     */
    private static final String MIXIN_PACKAGE = "dev.stannismod.stellurgy.test.mixin.";

    /**
     * Mixins that only record, applied in every child. A constant: an unmodifiable set of strings over a
     * backing set nothing else references.
     */
    public static final Set<String> OBSERVATION = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "M2PowerBeaconModelCensusEvents",
            "M2BeaconSpinRotationEvents",
            "MixinGasPadDecisionEvents",
            "MixinAtmosphereReadoutEvents", "MixinSuitProtectionDecisionEvents",
            "MixinAtmosphereTickCompletionEvents", "MixinOxygenDispatchEvents", "MixinAtmosphereDamageApplicationEvents",
            "MixinAtmosphereNonDamageApplicationEvents",
            "MixinNativeChunkGenerationEvents", "MixinPlanetCraterStageEvents", "MixinGeodeBiomeDecisionEvents",
            "MixinPlanetPrimerCompletionEvents", "MixinPlanetStructureStageEvents",
            "MixinRegularCraterMaterialEvents", "MixinSmallCraterMaterialEvents", "MixinHugeCraterMaterialEvents",
            "MixinPrimerMaterialWrites",
            "MixinSavedGalaxyBiomeLoad",
            "MixinBlackHoleGeneratorTickEvents",
            "M4CrystallizerChemBModelCensusEvents",
            "MixinCrystallizerAccrualEvents",
            "MixinTerraformerCompletionEvents",
            "MixinRocketLoaderTransferEvents",
            "MixinStationBroadcastEncodingEvents",
            "MixinSatelliteTerminalPacketEvents", "MixinSatelliteTerminalStatusEvents",
            "MixinSatelliteTerminalAutoEvents",
            "MixinWorldBodyMoveEvents", "MixinWorldBodyChunkEvents", "MixinWorldBodyBlockEvents",
            "ShipIndexPacketView", "MixinShipIndexRegistryEvents", "ShipPosePacketView", "MixinShipPoseDeliveryEvents",
            "MountHandoffReading",
            "MixinPassengerHandoffCompleted",
            "MixinVehicleCorrectionEndEvents",
            "MixinVehiclePacketCompleted",
            "MixinEngineSkyEvents",
            "MixinHeldPlayerWetEvents",
            "MixinLivingDespawnEvents",
            "MixinEnvironmentSkyEvents", "MixinMobSpawnLightEvents",
            "MixinCraftAccelerationEvents",
            "MixinChunkLoadCount", "MixinWorldEntityRemoval", "MixinWorldMassEntityLoad", "MixinWorldFlightComputerTickCensus",
            "MixinEntityIgnitedEvents", "MixinLivingHurtEvents",
            "MixinEntityPositionWriters", "MixinEntityShipTouchEvents", "MixinSubstrateCarryEvents", "MixinAboardBodiesEvents",
            "MixinConsoleShipOrderEvents",
            "MixinCraftConstructionEvents",
            "MixinCraftLairTickEvents",
            "MixinSpaceSubsystemSaveFaultEvents", "MixinPlanetWeatherCycleEvents", "MixinEntityVelocityWriters",
            "MixinShipTransformEntityWrites", "MixinShipVelocityAtPoint",
            "MixinDeckMovementBoundInputs", "MixinFlightComputerMotionSample",
            "MixinPhysicsCalculationsMotionSample", "MixinPlayerPacketRubberBand", "MixinShipTransformUpdateDiag",
            "MixinJeiRegistrationReading", "MixinJeiRegistryAccess",
            "M8OrbitalDrillModelCensusEvents",
            "MixinWindowPropertyEvents",
            "MixinTilePilotSeatDiag", "MixinWorldServerShipManagerDiag", "MixinShipTransitManagerEvents",
            "MixinVSShipCrosserEvents", "MixinLoginRestoreEvents",
            "MixinShipAiCoreEvents", "MixinCrewLootEvents", "MixinMultiblockRelocationEvents", "MixinShipControlStationsEvents",
            "MixinShipAboardTagEvents", "MixinShipEntryControllerEvents", "MixinDescentControllerEvents",
            "MixinCellCrossingControllerEvents", "MixinShipCrossingServiceEvents", "MixinVSShipCrossingOpsEvents",
            "MixinShipLedgerEvents", "MixinShipMassTriggerEvents", "MixinFlightComputerUnmannedMode",
            "MixinShipInertiaWriterEvents", "MixinBeaconRegistryEvents", "MixinBeaconRegistryWrites",
            "MixinSpaceCellClaims", "MixinTimeSkipPolicyEvents", "MixinJumpTriggerEvents",
            "MixinQueryableShipDataEvents", "MixinTileAdvancedFlightComputerEvents",
            "MixinFlightComputerPhysicsStepWindow", "MixinFlightComputerWheelSeedPublication", "MixinWorldPhysicsColliderContacts", "MixinWorldPhysicsColliderAttitudePace", "MixinCollisionImpulsePublication",
            "MixinPhysicsObjectEvents", "MixinPhysicsObjectTeleportAdoption",
            "MixinPhysicsCalculationsTeleportAdoption", "MixinPhysicsCalculationsAttitudePace",
            "MixinEventsCommonAttitudePace", "MixinShipPhysicsFlagEvents",
            "MixinShipPhysicsResumeEvents", "MixinPhysicsForceAppliedEvents", "MixinSupportTakenEvents",
            "MixinColliderSettleEvents", "MixinSpaceEventHandlerEvents",
            "MixinCrewTransferEvents", "MixinAssemblyCrewRebindEvents", "MixinDeckHoldEvents",
            "MixinGuiHandlerEvents", "MixinTileRocketAssemblingMachineEvents", "MixinTileObservatoryEvents",
            "MixinTilePlanetSelectorEvents", "MixinTileNavigationComputerEvents", "MixinTileTurretEvents",
            "MixinNavigationConsoleLoadEvents",
            "MixinTileUpdatePacketData",
            "MixinBeamReplicationEvents", "MixinPacketMachineJudgedEvents", "MixinPacketEntityJudgedEvents",
            "MixinEntityRocketBlocksReceivedEvents", "MixinTileRepairBayEvents", "MixinEjectionPortEvents",
            "BayEngineAccessor", "EjectionPortAccessor", "MixinTileRocketServiceStationEvents", "MixinTopProbeReplyEvents",
            "TopProbeReplyAccessor", "TopElementPanelAccessor", "TopElementTextAccessor",
            "MixinWeaponOrdersSeedEvents", "MixinLinkerDesignationEvents",
            "MixinServerPlayerPoseEvents", "MixinShotEvents", "MixinShotRegistryEvents", "MixinDamageStateEvents",
            "MixinTileFireControlSensorEvents", "MixinSubsystemNetworkRebuildEvents",
            "MixinSubsystemSolveEvents", "MixinNetworkWorldStateAccess", "MixinNetworkWorldUnloadEvents",
            "MixinIntegratedNetworkLifetimeEvents", "MixinIntegratedNetworkRegistrationEvents",
            "MixinRemoteSlotReleaseEvents",
            "MixinPlanetNbtWriteEvents", "MixinPlanetNbtReadEvents",
            "WorldProviderSkyAccess", "MixinSkyAssignmentEvents", "MixinSkyWorldLoadEvents",
            "MixinSubsystemNodeReleaseEvents", "MixinTurretMuzzleEvents", "MixinShipDesignationEvents",
            "MixinContactResolverEvents", "MixinContactResolverImpactEvents", "MixinShotSubstrateCrossingEvents",
            "StructureHitAccessor", "MixinDamageInvalidationHandlerEvents", "MixinItemStationChipEvents",
            "MixinRocketInventoryHelperEvents", "MixinPlanetEventHandlerEvents", "MixinServerDisconnectEvents",
            "MixinSatelliteBiomeChangerEvents", "MixinSatelliteRegistryEvents", "MixinVSBridgeEvents",
            "MixinBasicTeleporterEvents", "MixinEntityRocketEvents", "MixinEntityRocketLaunchGate",
            "MixinEntityRocketLaunchCalls",
            "MixinRocketBirthEvents", "MixinShipBackgroundLoadEvents",
            "MixinStationHarvestEvents", "MixinGasMissionConstructEvents", "MissionDurationAccess",
            "MissionInfrastructureAccess", "MixinSatelliteMissionEncoding",
            "MixinMissionReadCount",
            "MixinItemAtmosphereAnalzerEvents", "MixinAtmosphereNeedsSuitEvents", "MixinPoisoningEvents",
            "MixinAtmosphereChangeEvents", "MixinItemSpaceChestEvents", "MixinItemAirUtilsEvents",
            "MixinDelayedActionBarEvents", "MixinEntityPlayerMPEvents", "MixinTileEntityFieldGeneratorEvents",
            "MixinTileEntityFieldGeneratorMembraneEvents", "MixinForceFieldExplosionHandlerEvents",
            "MixinTilePilotSeatEvents", "MixinBlockPilotSeatEvents", "MixinMinecraftServerSideTrace",
            "MixinEntityTraceMemory", "MixinClientCursorActs", "MixinClientBlockOutline", "MixinClientBlockChangeEvents",
            "MixinClientDeckPoseTrace", "MixinClientDeckPoseTickTrace",
            "MixinEntityDummyCarryEvents", "MixinBoundarySkyDiag", "MixinHyperspaceTunnelDiag",
            "MixinKeyBindingsMotionSample", "MixinKeyBindingsSeatGate", "MixinKeyBindingsFlightCursor",
            "MixinRocketEventHandlerMotionSample", "MixinRocketEventHandlerViewState",
            "MixinShipFrameCameraEvents", "MixinDeckLookEvents", "PilotInputAccessor",
            "MixinRocketEventHandlerCameraFrame", "MixinEntityRendererEyeProbe", "MixinNetHandlerPosLookCount",
            "MixinPacketSystemBodiesSyncEvents", "MixinBoundarySkyEvents",
            "MixinDimensionManagerEvents", "MixinSpaceClockSyncEvents", "MixinKeyBindingsEvents",
            "MixinClientProxyEvents", "MixinPacketShipReadoutEvents", "MixinClientBeamTrackerEvents",
            "MixinClientShotTrackerEvents", "MixinTileWeaponConsoleReadoutEvents",
            "MixinPacketThreadUtilRespawnWindow", "MixinTestClientMuteEvents", "MixinMinecraftSideTrace",
            "MixinEntityRocketClientGateEvents",
            "MixinTileMultiBlockFormationEvents", "MixinTileMultiblockMachineRecipeEvents",
            "MixinDataNetworkTickEvents", "MixinTileOxygenVentScrubEvents", "MixinAcidRainHandlerEvents",
            "MixinWorldClientShipManagerPickable", "MixinNetHandlerChunkDataPickable",
            "MixinPacketSatelliteEvents", "MixinSealedZoneSealCheckEvents", "MixinPacketConfigSyncEvents",
            "MixinPacketStellarInfoEvents", "MixinPacketDimInfoEvents", "MixinPacketSpaceStationInfoEvents",
            "MixinKeyBindingSelectionEvents", "MixinSkyPassOwnershipEvents", "MixinPlanetSkyPropertiesEvents",
            "MixinHyperspaceSelectionEvents", "MixinHyperspaceRingEvents",
            "MixinRidingPacketEvents",
            "MixinSleepClockWriteEvents", "MixinEngineHoldAccess", "MixinEnginePacketAccess", "MixinEngineHoldEvents",
            "MixinDeckBoardingEvents", "MixinDeckFramePlayerUpdate", "MixinDeckFrameReseatPass",
            "MixinDeckFrameTickEvents", "MixinDeckWorldCollisionEvents", "MixinDeckPlayerClaim", "MixinDeclaredMotionPoseTrace", "MixinClientMovementExchange",
            "MixinClientMovementReportInputs",
            "MixinEntityDummyDismountWindow", "MixinEntityDummyGlueTrace", "MixinRiderMoveTrace", "MixinRiderGravityTrace", "MixinSeatRiderShownTrace", "MixinSeatRiderPlacedTrace","MixinGuiGameOverReady",
            "MixinPacketDeckCaptureEvents", "DeckHostPacketView", "MixinPlayHostPacketEvents", "MixinAreaGravityControllerEvents", "MixinPigSteeringEvents",
            "MixinVehicleMovementEvents", "MixinMountHandoffEvents", "MixinVehicleCorrectionEvents",
            "MixinTileSatelliteTerminalEvents", "MixinTileSatelliteTerminalCopyEvents", "MixinAtmosphereDetectorGateEvents",
            "MixinTileSatelliteBuilderEvents", "MixinProbePreparationEvents", "MixinTileSatelliteBuilderCopyEvents",
            "MixinServiceStationGateEvents", "MixinProbeFallEvents",
            "MixinProbeImpactEvents",
            "MixinTacticalPictureDisplayEvents", "MixinModuleTextBoxReadAccess",
            "CuttingModelAccessor", "RollingModelAccessor",
            "M9AstrobodyModelCensusEvents",
            "MixinCuttingWorkpieceDraw", "MixinRollingWorkpieceDraw", "MixinRecipeStatusRender",
            "ModuleRecipeStatusTileAccess", "ModuleBaseSlotsAccess",
            "MixinModuleTooltipObserve", "MixinGuiScreenTooltipObserve",
            "M1ObservatoryCensusEvents", "M1BiomeScannerCensusEvents",
            "M3ChemAModelCensusEvents",
            "M5FocalModelCensusEvents",
            "M6SpaceElevatorModelCensusEvents",
            "M6SpaceElevatorCapsuleDrawEvents",
            "M7RailgunModelCensusEvents",
            "M10EtcherGravityModelCensusEvents",
            "MixinSocketDetailDrawTrace", "MixinCuttingSocketFrameTrace", "MixinSocketPlaceholderSyncTrace",
            "MixinSocketFragmentFixedTrace", "MixinVariableFragmentBakeTrace",
            "MixinCompositionRenderSuppressionEvents", "MixinVariableCompositionWorldPartEvents",
            "MixinRendererTurretVariableDrawEvents", "MixinVariableBankDrawEvents",
            "MixinCompositionRevisionSyncEvents")));

    /**
     * Mixins that change what the game does — the declared ENVIRONMENT of a mechanics child, each with the
     * reason a mechanics test needs it, applied in MECHANICS children only, never where an e2e is served.
     * The build refuses a row whose reason is blank. A constant: an unmodifiable map of strings over a
     * backing map nothing else references.
     */
    public static final Map<String, String> BEHAVIOUR = Collections.unmodifiableMap(behaviourRows());

    private static Map<String, String> behaviourRows() {
        Map<String, String> rows = new HashMap<>();
        rows.put("MixinBoundarySkyInput", "supplies a window-owned real ServerView through the native sky codec to isolate explicit cloud inputs from periodic broadcasts");
        rows.put("MixinSkyViewFactory", "constructs the fixture-owned ServerView used only by the armed sky input window");
        rows.put("MixinWarpSkySnapshots", "supplies one explicit parent-id snapshot to the actual sky decision, without changing the world/provider or draw calls");
        rows.put("MixinMachineRenderAccess", "allows a one-render readiness snapshot with restoration by its arming window");
        rows.put("MixinMachineModelDraws", "applies one render-readiness snapshot to an already formed machine and restores it after the actual TESR");
        rows.put("MixinRocketRenderAccess", "allows one-render attitude snapshots; the window restores the original quaternions");
        rows.put("MixinRocketRenderSnapshots", "applies explicit streaming, flight and attitude snapshots for one actual client draw, then restores them");
        rows.put("MixinLathePoseEvents", "applies one armed work-progress snapshot through the tile's client setters"
                + " for its actual render, then restores that tile's original progress and outputs");
        rows.put("MixinCuttingMachinePoseEvents", "applies one armed work-progress snapshot through the cutting tile's client progress setters"
                + " for each render while its window is open and restores them at return, forwarding GL calls unchanged");
        rows.put("MixinRollingMachinePoseEvents", "applies one armed work-progress snapshot through the rolling tile's client progress setters"
                + " for each render while its window is open and restores them at return, forwarding GL calls unchanged");
        rows.put("MixinGravitySampleInput", "opens the armed body's field-read scope and records its actual result");
        rows.put("MixinGravitySampleFrameInput", "withholds only the armed craft identity or pose during the named body's field read");
        rows.put("MixinCraftCandidateReadInput", "faults only explicitly armed candidate reads or the named remote body's field-host decision; other backend calls remain genuine");
        rows.put("MixinFieldHostDataInput", "scopes armed provider outages to the named body's actual model decision");
        rows.put("MixinFieldHostChunkInput", "withholds loaded chunks only during the armed host's actual field-coverage read");
        rows.put("MixinFieldHostSourceInput", "withholds the armed host's source publication only within its body's actual model decision");
        rows.put("MixinFieldHostEmitterInput", "withholds the armed host emitter's readiness only within its body's actual model decision");
        rows.put("MixinPlayHostTaskInput", "retains only one armed real body-host publication job on its receiving play connection");
        rows.put("MixinPlayHostDisconnectInput", "releases an armed original job after real channel closure and before world removal");
        rows.put("MixinShipIndexTaskInput", "retains explicitly armed original client index jobs without changing messages or handler decisions");
        rows.put("MixinShipReplicationTaskClock", "releases armed original replication jobs on a client tick or after actual world unload");
        rows.put("MixinShipPoseTaskInput", "retains armed original pose jobs after one unmodified calibration delivery, without changing packet values");
        rows.put("MixinOutboundQueueRaceInput", "runs explicitly armed detached real NetworkManager actors with controlled queue observations and a local Netty transport");
        rows.put("MixinNetworkManagerConnectLiveness", "closes a client's stalled server connection once its connect has hung past the liveness budget, so a wedged boot fails fast with a named cause instead of ticking worldless to the ceiling");
        rows.put("MixinVehicleForeignResultInput", "writes one armed real server result after a genuine movement packet exists"
                + " and before it is decoded, leaving the packet and acceptance decisions untouched");
        rows.put("MixinServerMountControlCycleInput", "stages a real server passenger loss/return within one update"
                + " and then an actual unchanged-controller packet refresh for an explicitly armed body");
        rows.put("MixinMountHandoffPoseInput", "displaces the selected client's pre-handoff body pose while retaining"
                + " the actual canonical handoff, then observes the completed passenger handler before another packet can rescue it");
        rows.put("MixinVehicleClaimFault", "changes one armed vehicle deck declaration after normal controlled steps"
                + " to exercise vanilla refusal and its actual client correction");
        rows.put("MixinVehicleCorrectionTargetSkew", "holds a displaced legacy world target in one actual correction"
                + " while retaining its real canonical S point, and may defer it for an explicitly armed chunk gap");
        rows.put("MixinDelayedVehicleCorrection", "duplicates the scenario's actual vehicle correction on a client tick"
                + " after a different mount becomes locally controlled, or delivers one original correction after"
                + " an armed client chunk unload, and applies an explicitly armed zero-health input to the actual"
                + " correction body, to exercise recipient isolation, data readiness and presence invalidation");
        rows.put("MixinClientChunkArrivalHold", "delays a scenario-selected chunk's actual client application"
                + " while allowing its ship object to load; release replays the original packets on a manager tick");
        rows.put("MixinClientShoveDeclaration", "substitutes WORLD in the armed wild-step packet before"
                + " it is queued, to test that rejected movement cannot publish a different owner");
        rows.put("MixinGroundedReportSupportRemoval", "removes a scenario's world support once after"
                + " its unheld player sends a grounded position, to stage stationary admission");
        rows.put("MixinDismountWindowInput", "applies a selected foreign engine input once while a real"
                + " dismount window is active, when a mechanics scenario arms it");
        rows.put("MixinDecisionFixtureArrangement", "stages typed doctrine and sensor receipts without evaluating decisions or issuing orders");
        rows.put("MixinDriverPortFixtureWorld", "world-owned state of a mechanics-only addon API client, consumed by a real item-use packet");
        rows.put("MixinDriverPortFixtureArrangement", "stages a published DriverOrders port and explicit orbit input without invoking admission");
        rows.put("MixinDriverPortFixtureTool", "a mechanics-only stick-use API client submits the retained command through the real player's packet path");
        rows.put("MixinWorldServerAlwaysTicks", "a headless server has no player near the worlds a mechanics test"
                + " arranges in, and vanilla's idle rule would stop them ticking; this keeps them ticking");
        rows.put("MixinMinecraftServerShipLoadHold", "the test server's hold on every ship's loading: a shared"
                + " headless server has no observer aboard to keep a ship loaded between scenarios");
        rows.put("MixinShipLoadingHold", "the switch the ship-load hold is read from, set by the probe's"
                + " permaload verb");
        rows.put("MixinPhysicsObjectReleasedTouch", "accesses an unloading ship's chunks when a test arms it: the"
                + " access that withdraws a queued unload, which a crowded server makes by chance and a scenario"
                + " needs on purpose");
        rows.put("MixinArrivalSpawnMountRefusal", "refuses a seat mount's spawn while a test arms it: the refusal a"
                + " world can give a mount and a test server never gives on its own, which the rebind and the"
                + " arrival must answer");
        rows.put("MixinDeckFrameTickShove", "moves a held player when a test arms it: the wild client-side step"
                + " a deck-bound scenario needs and no player input produces");
        rows.put("MixinClientShipLoadDecisions", "holds the client's ship load and unload decisions while a test"
                + " arms it: the client that fell behind, which a reload scenario needs and a healthy box never is");
        rows.put("MixinShownVelocitySkew", "holds an error open in every craft's shown velocity while a test arms"
                + " it: the client retiring a mispredicted pose, which happens in play only in a window no"
                + " scenario controls");
        rows.put("MixinFlightComputerMidStepPublication", "publishes one armed hover command over a flight"
                + " computer's own reference between the controller's capture and its first use, when a"
                + " publication-race window a scenario opened asks for it: the publication a loaded box"
                + " lands there only by luck, which the read-once contract's verdict needs on purpose");
        return rows;
    }

    /**
     * Whether this child serves an e2e — read once, when mixin makes this plugin at the child's launch, off
     * the JVM's own launch arguments (a child whose property disagrees with them does not start).
     */
    private final boolean servesAnE2E =
            com.github.stannismod.forge.testing.ChildMode.launched() == com.github.stannismod.forge.testing.ChildMode.E2E;

    @Override
    public void onLoad(String mixinPackage) {
        System.out.println("[stellurgytest] test-only mixin config prepared for " + mixinPackage
                + (servesAnE2E ? " -- e2e mode: only the " + OBSERVATION.size() + " observations are applied,"
                                 + " not " + BEHAVIOUR.keySet() + " nor any mixin in neither list" : ""));
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    /**
     * Mixins whose injection points are {@code @SideOnly(CLIENT)} members of a class the dedicated
     * server ALSO loads: FML strips those members server-side, so applying the mixin there is a
     * hard mixin error, not an absence — it applies on the client child only. A constant: an
     * unmodifiable set of strings over a backing set nothing else references.
     */
    private static final Set<String> CLIENT_ONLY = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "MixinNetworkManagerConnectLiveness")));

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        String simple = mixinClassName.startsWith(MIXIN_PACKAGE)
                ? mixinClassName.substring(MIXIN_PACKAGE.length()) : mixinClassName;
        if (CLIENT_ONLY.contains(simple)
                && !net.minecraftforge.fml.relauncher.FMLLaunchHandler.side().isClient()) {
            System.out.println("[stellurgytest] server side: NOT applying " + mixinClassName + " to "
                    + targetClassName + " (its injection points are client-only members)");
            return false;
        }
        if (!servesAnE2E) {
            return true;
        }
        boolean applied = OBSERVATION.contains(simple);
        if (!applied) {
            System.out.println("[stellurgytest] e2e mode: NOT applying " + mixinClassName + " to " + targetClassName
                    + (BEHAVIOUR.containsKey(simple) ? " (it changes what the game does)" : " (declared in neither list)"));
        }
        return applied;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, org.objectweb.asm.tree.ClassNode targetClass,
                         String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, org.objectweb.asm.tree.ClassNode targetClass,
                          String mixinClassName, IMixinInfo mixinInfo) {
    }
}
