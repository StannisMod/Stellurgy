package dev.stannismod.stellurgy.test.mixin;

import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.command.test.TestProbeCommand;
import dev.stannismod.stellurgy.api.sensor.*;
import dev.stannismod.stellurgy.entity.EntityCrewMember;
import dev.stannismod.stellurgy.integration.vs.VSIntegration;
import dev.stannismod.stellurgy.sensor.TacticalPicture;
import dev.stannismod.stellurgy.sensor.TacticalPictures;
import dev.stannismod.stellurgy.ship.decision.*;
import dev.stannismod.stellurgy.ship.driver.DecisionBrain;
import dev.stannismod.stellurgy.ship.guidance.GuidanceTarget;
import dev.stannismod.stellurgy.ship.guidance.MotionIntent;
import dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkManager;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.tile.multiblock.TileShipAiCore;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.Entity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.world.WorldServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.*;

/** Mechanics-only raw doctrine/receipt producer. Never evaluates a ladder or submits its orders. */
@Mixin(value = TestProbeCommand.class, remap = false)
public abstract class MixinDecisionFixtureArrangement {
    @Inject(method = "handleDriver", at = @At("HEAD"), cancellable = true, remap = false)
    private void decisionFixture(MinecraftServer server, ICommandSender sender, String[] args, CallbackInfo callback) {
        if (args.length == 0 || !("doctrine-core".equals(args[0]) || "doctrine-crew".equals(args[0])
                || "decision-core".equals(args[0]) || "decision-crew".equals(args[0])
                || "receipt".equals(args[0]) || "remove-receipt".equals(args[0]))) return;
        JsonObject reply = new JsonObject();
        try {
            WorldServer world = server.getWorld(Integer.parseInt(args[1]));
            if (world == null) throw new IllegalArgumentException("fixture world is not loaded");
            boolean crew = args[0].endsWith("crew");
            DecisionBrain brain;
            TileShipAiCore core = null;
            if (crew) {
                Entity entity = world.getEntityByID(Integer.parseInt(args[2]));
                if (!(entity instanceof EntityCrewMember)) throw new IllegalArgumentException("fixture crew body is absent");
                brain = ((EntityCrewMember) entity).decisionBrain();
            } else {
                BlockPos pos = new BlockPos(Integer.parseInt(args[2]), Integer.parseInt(args[3]), Integer.parseInt(args[4]));
                if (!world.isBlockLoaded(pos)) throw new IllegalArgumentException("fixture host chunk is not loaded");
                TileEntity tile = world.getTileEntity(pos);
                if (!(tile instanceof TileShipAiCore)) throw new IllegalArgumentException("fixture core is absent");
                core = (TileShipAiCore) tile;
                brain = core.decisionBrain();
            }
            if (args[0].startsWith("doctrine-")) {
                TestTrace.instrumentHere("decision_fixture_doctrine");
                int start = crew ? 3 : 5;
                if (args.length != start + 9) throw new IllegalArgumentException("doctrine needs profile, two ranges, quality, age, interval, cadence, escape body and hit window");
                String profile = args[start];
                double scanRange = Double.parseDouble(args[start + 1]), weaponRange = Double.parseDouble(args[start + 2]);
                double quality = Double.parseDouble(args[start + 3]);
                long age = Long.parseLong(args[start + 4]);
                int interval = Integer.parseInt(args[start + 5]), cadence = Integer.parseInt(args[start + 6]);
                MotionIntent escape = MotionIntent.goTo(GuidanceTarget.orbit(Integer.parseInt(args[start + 7])));
                long hitWindow = Long.parseLong(args[start + 8]);
                // Same explicit credential budget for both stimuli; only their authored ladders differ.
                ContactTolerance tolerance = new ContactTolerance(.2, .4, 0);
                DecisionDoctrine doctrine;
                if ("defender".equals(profile)) doctrine = DecisionPatterns.defender(escape, scanRange, weaponRange,
                        quality, age, interval, cadence, tolerance, Collections.emptyMap());
                else if ("surveyor".equals(profile)) doctrine = DecisionPatterns.surveyor(escape, scanRange, quality,
                        age, hitWindow, interval, cadence, tolerance, Collections.emptyMap());
                else if ("stationkeeper".equals(profile) || "observer".equals(profile)) {
                    DecisionBehaviour behaviour = new DecisionBehaviour("stellurgy:ignore",
                            "stationkeeper".equals(profile) ? DecisionBehaviour.Motion.HOLD_POSITION : DecisionBehaviour.Motion.RETAIN,
                            0, null, DecisionBehaviour.Weapons.RETAIN, null, DecisionBehaviour.Classification.RETAIN, age);
                    doctrine = new DecisionDoctrine(new DecisionLadder(Collections.singletonList(new DecisionLadder.Rung(
                            "fixture current station", Collections.emptyList(), behaviour)), interval, cadence), tolerance, Collections.emptyMap());
                } else throw new IllegalArgumentException("unknown fixture doctrine");
                brain.configure(doctrine);
            } else if (args[0].startsWith("decision-")) {
                TestTrace.instrumentHere("decision_fixture_reader");
                reply.addProperty("status", brain.status().name());
                reply.addProperty("decisions", brain.decisions());
                reply.addProperty("configured", brain.doctrine().isPresent());
                brain.auditJson().ifPresent(audit -> reply.add("audit", audit));
            } else {
                TestTrace.instrumentHere("decision_fixture_receipt");
                DecisionDoctrine doctrine = brain.doctrine().orElseThrow(() -> new IllegalArgumentException("configure doctrine first"));
                String ship = VSIntegration.shipIdOfBlock(world, core.getPos());
                if (ship == null) throw new IllegalArgumentException("fixture receiver has no physical hull");
                TacticalPicture picture = SubsystemNetworkManager.of(world).tacticalPictures().forDriver(world, ship, doctrine.tolerance);
                String source = "decision-fixture:" + args[5];
                long tick = TacticalPictures.clock(world);
                if ("remove-receipt".equals(args[0])) picture.removeSource(source, tick);
                else {
                    if (args.length != 10) throw new IllegalArgumentException("receipt needs handle, gap, quality, hold ticks and half extent");
                    double gap = Double.parseDouble(args[6]), quality = Double.parseDouble(args[7]);
                    int hold = Integer.parseInt(args[8]);
                    double half = Double.parseDouble(args[9]);
                    if (!(gap > 0) || !Double.isFinite(gap) || !(half > 0) || !Double.isFinite(half)
                            || !Double.isFinite(quality) || quality < 0 || quality > 1 || hold < 1)
                        throw new IllegalArgumentException("invalid raw receipt bounds");
                    AxisAlignedBB own = VSIntegration.loadedShipBoxes(world).get(ship);
                    if (own == null) throw new IllegalArgumentException("fixture receiver has no observed extent");
                    Vec3d centre = new Vec3d((own.minX + own.maxX) * .5, (own.minY + own.maxY) * .5, (own.minZ + own.maxZ) * .5);
                    Vec3d origin = centre.addVector(gap + half, 0, 0);
                    TargetTrack track = TargetTrack.ofHull("receipt-" + args[5], new AxisAlignedBB(origin.x - half,
                            origin.y - half, origin.z - half, origin.x + half, origin.y + half, origin.z + half),
                            Vec3d.ZERO, quality, SensorMode.ACTIVE, gap);
                    picture.publishCurrent(source, Collections.singletonList(new ContactObservation(track, ContactClass.YELLOW,
                            ContactObservation.Credential.NOT_MATCHED, "fixture-receipt")), tick, hold);
                    reply.addProperty("subject", track.getContactKey());
                    reply.addProperty("originX", origin.x);
                    reply.addProperty("originY", origin.y);
                    reply.addProperty("originZ", origin.z);
                    reply.addProperty("velocityX", -.01);
                    reply.addProperty("velocityY", 0);
                    reply.addProperty("velocityZ", 0);
                    reply.addProperty("observedTick", tick);
                }
                reply.addProperty("source", source);
            }
            reply.addProperty("ok", true);
        } catch (IllegalArgumentException | IndexOutOfBoundsException error) {
            reply.addProperty("error", error.getMessage());
        }
        sender.sendMessage(new TextComponentString(reply.toString()));
        callback.cancel();
    }
}
