package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.api.event.ContactKnowledgeEvent;
import dev.stannismod.stellurgy.api.event.PictureEvent;
import dev.stannismod.stellurgy.api.sensor.*;
import dev.stannismod.stellurgy.sensor.TacticalPicture;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.fml.common.eventhandler.Event;
import org.junit.Test;

import java.util.*;

import static org.junit.Assert.*;

/**
 * Picture laws entered with sensor measurements, without a World or a target object. Regions:
 * overlapping/independent sources, empty/held/expired, every measured class, below/at/above each
 * tolerance boundary, unique/absent/ambiguous attribution, and agreeing/conflicting knowledge.
 * This tier does not see the sensor, damage or Forge-bus wiring.
 */
public class TacticalPictureTest {
    /** A part at damage fraction 1.0 is completely gone: the single-part subsystem whose only
     *  part is fully damaged is LOST, not DEGRADED. */
    private static final double FULLY_DAMAGED = 1.0D;

    @Test
    @Pins("INV-FCS-18")
    @RedWitness(member = "TacticalPicture#publishRecorded", at = "sources.put(source,",
            replacedBy = "sources.clear(); sources.put(source,", fails = "INV-FCS-18 union", on = "2026-11-04")
    public void heldSourcesFormAUnionAcrossRefreshAndExpiry() {
        for (int count = 2; count <= 12; count++) {
            List<Event> edges = new ArrayList<>();
            TacticalPicture picture = picture(edges);
            for (int source = 0; source < count; source++) {
                picture.publishCurrent("sensor" + source, Collections.singletonList(observation("h" + source,
                        ContactClass.GREEN, source * 4.0D, 1.0D)), 0, source + 2);
            }
            assertEquals("INV-FCS-18 union", count, picture.snapshot().size());
            picture.publishCurrent("other", Collections.singletonList(observation("h0", ContactClass.GREEN,
                    0, 0.5D)), 1, count + 4);
            for (int tick = 2; tick <= count + 6; tick++) {
                picture.advance(tick);
                int expected = tick <= count + 5 ? 1 : 0;
                for (int source = 1; source < count; source++) {
                    if (tick <= source + 2) {
                        expected++;
                    }
                }
                assertEquals("INV-FCS-18 expiry tick=" + tick, expected, picture.snapshot().size());
            }
        }
    }

    @Test
    @Pins("INV-FCS-19")
    @RedWitness(member = "TacticalPicture#reconcile", at = "if (previous == null) {",
            replacedBy = "if (Boolean.TRUE) {", fails = "INV-FCS-19 appearance", on = "2026-11-04")
    public void refreshesPublishNoDuplicateEdges() {
        List<Event> edges = new ArrayList<>();
        TacticalPicture picture = picture(edges);
        for (int tick = 0; tick < 30; tick++) {
            picture.publishCurrent("sensor", Collections.singletonList(observation("h", ContactClass.YELLOW,
                    tick, 1.0D)), tick, 3);
        }
        assertEquals("INV-FCS-19 appearance", 1, edges.stream()
                .filter(e -> e instanceof PictureEvent.ContactAppeared).count());
        assertEquals("INV-FCS-19 unchanged class", 0, edges.stream()
                .filter(e -> e instanceof PictureEvent.ClassChanged).count());
        picture.removeSource("sensor", 30);
        picture.advance(31);
        assertEquals("INV-FCS-19 loss", 1, edges.stream()
                .filter(e -> e instanceof PictureEvent.ContactLost).count());
    }

    @Test
    @Pins("INV-FCS-20")
    @RedWitness(member = "TacticalPicture#classify", at = "return first || memory.lossRank > 0\n                    ? memory.unfriendlyLaunch ? ContactClass.RED : ContactClass.YELLOW : ContactClass.GREEN;",
            replacedBy = "return ContactClass.GREEN;", fails = "INV-FCS-20 budget", on = "2026-11-04")
    public void aCredentialSurvivesBelowItsBudgetAndForgivenessRestoresIt() {
        double[] budgets = {0, Math.nextDown(0.2D), 0.2D, Math.nextUp(0.2D),
                Math.nextDown(0.4D), 0.4D, Math.nextUp(0.4D), 1.0D};
        for (double budget : budgets) {
            List<Event> edges = new ArrayList<>();
            TacticalPicture picture = picture(edges);
            picture.publishCurrent("sensor", Collections.singletonList(observation("h", ContactClass.GREEN,
                    0, 1.0D)), 0, 100);
            picture.observe(PictureEvent.Act.HIT_TAKEN, Vec3d.ZERO, new Vec3d(20, 0, 0),
                    budget * 1000, budget, 0, 0);
            ContactClass expected = budget >= 0.4D ? ContactClass.RED
                    : budget >= 0.2D ? ContactClass.YELLOW : ContactClass.GREEN;
            assertEquals("INV-FCS-20 budget=" + budget, expected, picture.snapshot().get(0).classification);
            assertEquals("INV-FCS-20 trigger credential follows the same budget", budget >= 0.2D,
                    picture.rejectsCredential("ship:h"));
            picture.setTolerance(new ContactTolerance(0.2D, 0.4D, 0.1D), 0);
            for (int tick = 1; tick <= 11; tick++) {
                picture.advance(tick);
                assertTrue("INV-FCS-20 nonnegative", picture.snapshot().get(0).damageFraction >= 0);
            }
            assertEquals("INV-FCS-20 forgiven", ContactClass.GREEN, picture.snapshot().get(0).classification);
        }
    }

    @Test
    @Pins("INV-FCS-21")
    @RedWitness(member = "TacticalPicture#applyKnowledge", at = "if (classify(measured, memory) != ContactClass.YELLOW\n                || memory.lossRank > 0 || memory.damage > 0.0D && memory.damage >= tolerance.firstStepFraction) {",
            replacedBy = "if (Boolean.FALSE) {", fails = "INV-FCS-21 protected", on = "2026-11-04")
    public void receivedKnowledgeOnlyMovesYellowAndIsRequestedAtEdges() {
        for (ContactClass measured : new ContactClass[]{ContactClass.GREEN, ContactClass.YELLOW, ContactClass.WHITE}) {
            for (boolean conflict : new boolean[]{false, true}) {
                List<Event> edges = new ArrayList<>();
                TacticalPicture picture = new TacticalPicture(InstallationId.ground(0, BlockPos.ORIGIN),
                        new ContactTolerance(0.2D, 0.4D, 0), event -> {
                    edges.add(event);
                    if (event instanceof ContactKnowledgeEvent) {
                        ContactKnowledgeEvent knowledge = (ContactKnowledgeEvent) event;
                        knowledge.add("radio", ContactKnowledgeEvent.Knowledge.HOSTILE);
                        if (conflict) {
                            knowledge.add("log", ContactKnowledgeEvent.Knowledge.FRIENDLY);
                        }
                    }
                }, () -> {
                });
                for (int tick = 0; tick < 4; tick++) {
                    picture.publishCurrent("s", Collections.singletonList(observation("h", measured, 0, 1)), tick, 3);
                }
                ContactClass expected = measured == ContactClass.YELLOW && !conflict ? ContactClass.RED : measured;
                assertEquals("INV-FCS-21 protected " + measured, expected, picture.snapshot().get(0).classification);
                assertEquals("INV-FCS-21 appearance only", 1, edges.stream()
                        .filter(e -> e instanceof ContactKnowledgeEvent).count());
                picture.observe(PictureEvent.Act.HIT_TAKEN, Vec3d.ZERO, Vec3d.ZERO, 1, 0, 0, 4);
                assertEquals("INV-FCS-21 attributed act", 2, edges.stream()
                        .filter(e -> e instanceof ContactKnowledgeEvent).count());
            }
        }
    }

    @Test
    @Pins("INV-FCS-22")
    @RedWitness(member = "TacticalPicture#observe", at = "memory.unfriendlyLaunch = true;",
            replacedBy = "memory.unfriendlyLaunch = false;", fails = "INV-FCS-22 launched", on = "2026-11-04")
    public void launchingIsAnActButGeometryMustNameExactlyOneSubject() {
        for (ContactClass measured : new ContactClass[]{ContactClass.GREEN, ContactClass.YELLOW, ContactClass.WHITE}) {
            for (int hulls = 0; hulls <= 2; hulls++) {
                List<Event> edges = new ArrayList<>();
                TacticalPicture picture = picture(edges);
                List<ContactObservation> observations = new ArrayList<>();
                for (int hull = 0; hull < hulls; hull++) {
                    observations.add(observation("h" + hull, measured, 0, 1));
                }
                picture.publishCurrent("s", observations, 0, 5);
                picture.observe(PictureEvent.Act.ROUND_LAUNCHED, Vec3d.ZERO, new Vec3d(10, 0, 0), 5, 0, 0, 1);
                PictureEvent.ActObserved act = (PictureEvent.ActObserved) edges.stream()
                        .filter(e -> e instanceof PictureEvent.ActObserved).findFirst().get();
                assertEquals("INV-FCS-22 attribution", hulls == 1 ? "ship:h0" : null, act.subject);
                for (PictureContact contact : picture.snapshot()) {
                    assertEquals("INV-FCS-22 launched " + measured,
                            hulls == 1 && measured != ContactClass.GREEN ? ContactClass.RED : measured,
                            contact.classification);
                }
            }
        }
    }

    private TacticalPicture picture(List<Event> edges) {
        return new TacticalPicture(InstallationId.ground(0, BlockPos.ORIGIN),
                new ContactTolerance(0.2D, 0.4D, 0), edges::add, () -> {
        });
    }

    @Test
    @Pins("INV-FCS-26")
    @RedWitness(member = "TacticalPicture#readMemory", at = "memory.lossRank = entry.getInteger(\"lossRank\");",
            replacedBy = "memory.lossRank = 0;", fails = "INV-FCS-26 restored history", on = "2026-11-04")
    @RedWitness(member = "TacticalPictureData#writeToNBT",
            at = "live.forEach((owner, picture) -> snapshots.put(owner, picture.writeMemory()));",
            replacedBy = "live.forEach((owner, picture) -> snapshots.put(owner, new NBTTagCompound()));",
            fails = "INV-FCS-26 restored history", on = "2026-11-04")
    public void rememberedActsSurviveReloadAndChangingTheObserversWorld() {
        dev.stannismod.stellurgy.sensor.TacticalPictureData archive =
                new dev.stannismod.stellurgy.sensor.TacticalPictureData();
        String owner = "ship:the-observer";
        TacticalPicture original = archive.open(owner, InstallationId.aboard(2, "the-observer"),
                new ContactTolerance(0.2D, 0.4D, 0), event -> {
                }, 0);
        original.publishCurrent("s", Collections.singletonList(observation("h", ContactClass.GREEN, 0, 1)), 0, 10);
        original.observe(PictureEvent.Act.HIT_TAKEN, Vec3d.ZERO, Vec3d.ZERO, 10, 0.1D, 1, 1);
        net.minecraft.nbt.NBTTagCompound saved = archive.writeToNBT(new net.minecraft.nbt.NBTTagCompound());
        assertEquals("INV-FCS-26 durable owner format", owner,
                saved.getTagList("installations", 10).getCompoundTagAt(0).getString("owner"));
        dev.stannismod.stellurgy.sensor.TacticalPictureData restored =
                new dev.stannismod.stellurgy.sensor.TacticalPictureData();
        restored.readFromNBT(saved);
        TacticalPicture continued = restored.open(owner, InstallationId.aboard(73, "the-observer"),
                new ContactTolerance(1, 2, 0), event -> {
                }, 20);
        assertTrue("INV-FCS-26 a reload fabricates no sensor measurement", continued.snapshot().isEmpty());
        continued.publishCurrent("s2", Collections.singletonList(observation("h", ContactClass.GREEN, 400, 1)), 20, 10);
        assertEquals("INV-FCS-26 restored history", ContactClass.YELLOW, continued.snapshot().get(0).classification);
        continued.observe(PictureEvent.Act.HIT_TAKEN, new Vec3d(400, 0, 0), Vec3d.ZERO, 10, 0.31D, 0, 21);
        assertEquals("INV-FCS-26 restored policy still prices later acts", ContactClass.RED,
                continued.snapshot().get(0).classification);
        continued.resetMemory(22);
        restored.writeToNBT(saved);
        dev.stannismod.stellurgy.sensor.TacticalPictureData reset =
                new dev.stannismod.stellurgy.sensor.TacticalPictureData();
        reset.readFromNBT(saved);
        TacticalPicture forgotten = reset.open(owner, InstallationId.aboard(0, "the-observer"),
                new ContactTolerance(0.2D, 0.4D, 0), event -> {
                }, 23);
        forgotten.publishCurrent("s3", Collections.singletonList(observation("h", ContactClass.GREEN, 0, 1)), 23, 10);
        assertEquals("INV-FCS-26 explicit forgetting is durable", ContactClass.GREEN,
                forgotten.snapshot().get(0).classification);
    }

    @Test
    @Pins("INV-FCS-26")
    @RedWitness(member = "TacticalPicture#resetMemory", at = "memories.clear();", replacedBy = "",
            fails = "INV-FCS-26 forgotten", on = "2026-11-04")
    public void forgettingActsKeepsTheActualMeasurementAndCredential() {
        for (ContactClass baseline : new ContactClass[]{ContactClass.GREEN, ContactClass.YELLOW, ContactClass.WHITE}) {
            TacticalPicture picture = picture(new ArrayList<>());
            picture.publishCurrent("sensor", Collections.singletonList(observation("h", baseline, 4, 1)), 0, 10);
            picture.observe(PictureEvent.Act.HIT_TAKEN, new Vec3d(4, 0, 0), Vec3d.ZERO, 100, 0.5D, 0, 1);
            assertEquals("INV-FCS-26 positive remembered act", ContactClass.RED,
                    picture.snapshot().get(0).classification);
            picture.resetMemory(2);
            assertEquals("INV-FCS-26 forgotten " + baseline, baseline, picture.snapshot().get(0).classification);
            assertEquals("INV-FCS-26 still the same measured subject", "h",
                    picture.snapshot().get(0).track.getSubjectId());
        }
    }

    @Test
    @Pins("INV-FCS-27")
    @RedWitness(member = "TacticalPicture#adoptTolerance", at = "if (stamp > toleranceStamp) {",
            replacedBy = "if (Boolean.TRUE) {", fails = "INV-FCS-27 old policy", on = "2026-11-04")
    public void anOlderNetworkCannotUndoANewerToleranceDecision() {
        TacticalPicture picture = picture(new ArrayList<>());
        picture.publishCurrent("s", Collections.singletonList(observation("h", ContactClass.GREEN, 0, 1)), 0, 100);
        picture.adoptTolerance(new ContactTolerance(0.3D, 0.6D, 0), 10, 10);
        picture.observe(PictureEvent.Act.HIT_TAKEN, Vec3d.ZERO, Vec3d.ZERO, 100, 0.2D, 0, 10);
        assertEquals("INV-FCS-27 new policy permits this hit", ContactClass.GREEN,
                picture.snapshot().get(0).classification);
        for (int stale = 0; stale < 10; stale++) {
            picture.adoptTolerance(new ContactTolerance(0.1D, 0.15D, 0), stale, 11 + stale);
            assertEquals("INV-FCS-27 old policy stamp=" + stale, ContactClass.GREEN,
                    picture.snapshot().get(0).classification);
        }
        picture.adoptTolerance(new ContactTolerance(0.1D, 0.15D, 0), 21, 21);
        assertEquals("INV-FCS-27 a real newer edit applies", ContactClass.RED,
                picture.snapshot().get(0).classification);
    }

    @Test
    @Pins("INV-FCS-23")
    @RedWitness(member = "SubsystemCondition#ofDamage",
            at = "return !remaining ? Condition.LOST : intact ? Condition.WORKING : Condition.DEGRADED;",
            replacedBy = "return Condition.WORKING;", fails = "INV-FCS-23 lost", on = "2026-11-04")
    public void aSubsystemReportsItsPartsRatherThanItsHullsMass() {
        for (int count = 0; count <= 12; count++) {
            List<Double> parts = new ArrayList<>(Collections.nCopies(count, 1.0D));
            assertEquals("INV-FCS-23 lost count=" + count,
                    dev.stannismod.stellurgy.api.event.ShipConditionEvent.Condition.LOST,
                    dev.stannismod.stellurgy.sensor.SubsystemCondition.ofDamage(parts));
            for (int part = 0; part < count; part++) {
                parts.set(part, 0.0D);
            }
            if (count > 0) {
                assertEquals("INV-FCS-23 intact count=" + count,
                        dev.stannismod.stellurgy.api.event.ShipConditionEvent.Condition.WORKING,
                        dev.stannismod.stellurgy.sensor.SubsystemCondition.ofDamage(parts));
            }
            for (int damaged = 0; damaged < count; damaged++) {
                for (double fraction : new double[]{Math.nextUp(0.0D), 0.5D, Math.nextDown(1.0D), 1.0D}) {
                    parts.set(damaged, fraction);
                    assertEquals("INV-FCS-23 damaged part=" + damaged + " fraction=" + fraction,
                            count == 1 && fraction == FULLY_DAMAGED
                                    ? dev.stannismod.stellurgy.api.event.ShipConditionEvent.Condition.LOST
                                    : dev.stannismod.stellurgy.api.event.ShipConditionEvent.Condition.DEGRADED,
                            dev.stannismod.stellurgy.sensor.SubsystemCondition.ofDamage(parts));
                    parts.set(damaged, 0.0D);
                }
            }
        }
    }

    @Test
    @Pins("INV-FCS-24")
    @RedWitness(member = "TacticalPicture#observe", at = "memory.lossRank = Math.min(2, rank + subsystemsLost);",
            replacedBy = "memory.lossRank = 0;", fails = "INV-FCS-24 loss", on = "2026-11-04")
    public void losingASubsystemStepsTheClassEvenWhenItsEnergyShareIsTiny() {
        for (ContactClass initial : new ContactClass[]{ContactClass.GREEN, ContactClass.YELLOW, ContactClass.WHITE}) {
            TacticalPicture picture = picture(new ArrayList<>());
            picture.publishCurrent("s", Collections.singletonList(observation("h", initial, 0, 1)), 0, 20);
            picture.observe(PictureEvent.Act.HIT_TAKEN, Vec3d.ZERO, Vec3d.ZERO, 1, 0.000001D, 1, 1);
            assertEquals("INV-FCS-24 loss from=" + initial,
                    initial == ContactClass.YELLOW ? ContactClass.RED : ContactClass.YELLOW,
                    picture.snapshot().get(0).classification);
            picture.observe(PictureEvent.Act.HIT_TAKEN, Vec3d.ZERO, Vec3d.ZERO, 1, 0.000001D, 1, 2);
            assertEquals("INV-FCS-24 second loss", ContactClass.RED, picture.snapshot().get(0).classification);
            picture.resetMemory(3);
            assertEquals("INV-FCS-24 explicit reset", initial, picture.snapshot().get(0).classification);
        }
    }

    @Test
    @Pins("INV-FCS-22")
    @RedWitness(member = "TacticalPicture#observeLaunch",
            at = "ownExtent.calculateIntercept(launchOrigin, end) != null",
            replacedBy = "true", fails = "INV-FCS-22 towards", on = "2026-11-04")
    public void aLaunchMustBeSeenAndPointTowardsTheObserver() {
        int directed = 0;
        int averted = 0;
        for (int axis = 0; axis < 3; axis++) {
            for (int sign : new int[]{-1, 1}) {
                double[] centre = new double[3];
                centre[axis] = 20 * sign;
                Vec3d direction = new Vec3d(centre[0], centre[1], centre[2]);
                AxisAlignedBB own = new AxisAlignedBB(direction.x - 1, direction.y - 1, direction.z - 1,
                        direction.x + 1, direction.y + 1, direction.z + 1);
                for (boolean towards : new boolean[]{false, true}) {
                    List<Event> edges = new ArrayList<>();
                    TacticalPicture picture = picture(edges);
                    picture.publishCurrent("s", Collections.singletonList(observation("h", ContactClass.YELLOW,
                            0, 1)), 0, 10);
                    picture.observeLaunch(Vec3d.ZERO, towards ? direction : direction.scale(-1), own, 10, 1);
                    assertEquals("INV-FCS-22 towards=" + towards + " axis=" + axis + " sign=" + sign,
                            towards ? ContactClass.RED : ContactClass.YELLOW,
                            picture.snapshot().get(0).classification);
                    if (towards) {
                        directed++;
                    } else {
                        averted++;
                    }
                }
            }
        }
        assertEquals("INV-FCS-22 every directed axis", 6, directed);
        assertEquals("INV-FCS-22 every averted axis", 6, averted);
    }

    @Test
    @Pins("INV-FCS-26")
    @RedWitness(member = "TacticalPicture#mergeMemory", at = "memory.damage = Math.max(memory.damage, damage);",
            replacedBy = "memory.damage += damage;", fails = "INV-FCS-26 merge", on = "2026-11-04")
    public void splitHistoriesMergeByMaximumWithoutChargingTheirSharedPastTwice() {
        for (double inherited : new double[]{0.01D, 0.15D, 0.2D, 0.39D, 0.5D}) {
            dev.stannismod.stellurgy.sensor.TacticalPictureData archive =
                    new dev.stannismod.stellurgy.sensor.TacticalPictureData();
            ContactTolerance tolerance = new ContactTolerance(0.2D, 0.4D, 0);
            TacticalPicture parent = archive.open("ground:parent", InstallationId.ground(0, BlockPos.ORIGIN),
                    tolerance, event -> {
                    }, 0);
            parent.publishCurrent("s", Collections.singletonList(observation("h", ContactClass.GREEN, 0, 1)), 0, 100);
            parent.observe(PictureEvent.Act.HIT_TAKEN, Vec3d.ZERO, Vec3d.ZERO, 1, inherited, 0, 1);
            TacticalPicture left = archive.open("ground:left", InstallationId.ground(0, new BlockPos(1, 0, 0)),
                    tolerance, event -> {
                    }, 1);
            TacticalPicture right = archive.open("ground:right", InstallationId.ground(0, new BlockPos(2, 0, 0)),
                    tolerance, event -> {
                    }, 1);
            archive.inherit(left, Collections.singletonList("ground:parent"), 1);
            archive.inherit(right, Collections.singletonList("ground:parent"), 1);
            for (TacticalPicture child : Arrays.asList(left, right)) {
                child.publishCurrent("s", Collections.singletonList(observation("h", ContactClass.GREEN, 0, 1)), 1, 100);
                assertEquals("INV-FCS-26 split", inherited, child.snapshot().get(0).damageFraction, 0);
            }
            right.observe(PictureEvent.Act.HIT_TAKEN, Vec3d.ZERO, Vec3d.ZERO, 1, 0.07D, 0, 2);
            for (int reconnect = 0; reconnect < 5; reconnect++) {
                archive.inherit(left, Arrays.asList("ground:parent", "ground:right", "ground:right"), 2);
                assertEquals("INV-FCS-26 merge " + reconnect, inherited + 0.07D,
                        left.snapshot().get(0).damageFraction, 0);
                ContactClass expected = inherited + 0.07D >= 0.4D ? ContactClass.RED
                        : inherited + 0.07D >= 0.2D ? ContactClass.YELLOW : ContactClass.GREEN;
                assertEquals("INV-FCS-26 merged class", expected, left.snapshot().get(0).classification);
            }
        }
    }

    @Test
    @Pins("INV-FCS-18")
    @RedWitness(member = "TacticalPicture#publishRecorded", at = "new Source(observations, observedTick, expiryTick)",
            replacedBy = "new Source(observations, observedTick, currentTick + 100)",
            fails = "INV-FCS-18 transferred lease", on = "2026-11-04")
    public void transferringASweepCannotRenewItsLeaseOrItsInvalidatedCredential() {
        TacticalPicture picture = picture(new ArrayList<>());
        ContactObservation friend = observation("h", ContactClass.GREEN, 0, 1);
        picture.publishRecorded("s", Collections.singletonList(friend), 0, 5, 3);
        assertEquals(ContactClass.GREEN, picture.snapshot().get(0).classification);
        picture.publishRecorded("s", Collections.singletonList(friend.withoutCredential()), 0, 5, 4);
        assertEquals("INV-FCS-18 old context", ContactClass.YELLOW, picture.snapshot().get(0).classification);
        assertEquals("INV-FCS-18 original time", 0, picture.snapshot().get(0).observedTick);
        picture.advance(6);
        assertTrue("INV-FCS-18 transferred lease", picture.snapshot().isEmpty());
    }

    @Test
    @Pins("INV-FCS-18")
    @RedWitness(member = "TargetTrack#getContactKey",
            at = "return (isHull() ? \"ship:\" : surface != null ? \"surface:\" : \"entity:\") + getSubjectId();",
            replacedBy = "return getSubjectId();", fails = "INV-FCS-18 namespaces", on = "2026-11-04")
    public void anEntityAndAHullWithTheSameRawIdRemainDistinctMeasuredSubjects() {
        UUID id = new UUID(23, 61);
        TacticalPicture picture = picture(new ArrayList<>());
        ContactObservation hull = observation(id.toString(), ContactClass.GREEN, 20, 1);
        TargetTrack entity = TargetTrack.ofEntityExtent(id, new AxisAlignedBB(-1, -1, -1, 1, 1, 1),
                Vec3d.ZERO, 1, SensorMode.ACTIVE, 100, 0);
        picture.publishCurrent("s", Arrays.asList(hull, new ContactObservation(entity, ContactClass.WHITE,
                ContactObservation.Credential.NOT_MATCHED, "fixture")), 0, 20);
        assertEquals("INV-FCS-18 namespaces", 2, picture.snapshot().size());
        picture.observe(PictureEvent.Act.HIT_TAKEN, Vec3d.ZERO, Vec3d.ZERO, 1, 0.5D, 0, 1);
        for (PictureContact contact : picture.snapshot()) {
            assertEquals("INV-FCS-18 only the measured shooter changes", contact.track.isHull()
                    ? ContactClass.GREEN : ContactClass.RED, contact.classification);
        }
    }

    @Test
    @Pins("INV-FCS-21")
    @RedWitness(member = "TacticalPicture#observe",
            at = "kind == PictureEvent.Act.ROUND_LAUNCHED && beforeAct != ContactClass.GREEN",
            replacedBy = "kind == PictureEvent.Act.ROUND_LAUNCHED",
            fails = "INV-FCS-21 learned friend", on = "2026-11-04")
    public void learnedFriendshipKeepsItsBudgetAndLaterKnowledgeCannotWashAnEnemy() {
        for (ContactKnowledgeEvent.Knowledge initial : ContactKnowledgeEvent.Knowledge.values()) {
            int[] queries = {0};
            TacticalPicture picture = new TacticalPicture(InstallationId.ground(0, BlockPos.ORIGIN),
                    new ContactTolerance(0.2D, 0.4D, 0), event -> {
                if (event instanceof ContactKnowledgeEvent) {
                    ((ContactKnowledgeEvent) event).add("radio", queries[0]++ == 0 ? initial
                            : initial == ContactKnowledgeEvent.Knowledge.FRIENDLY
                              ? ContactKnowledgeEvent.Knowledge.HOSTILE : ContactKnowledgeEvent.Knowledge.FRIENDLY);
                }
            }, () -> {
            });
            picture.publishCurrent("s", Collections.singletonList(observation("h", ContactClass.YELLOW, 0, 1)), 0, 100);
            picture.observe(PictureEvent.Act.ROUND_LAUNCHED, Vec3d.ZERO, Vec3d.ZERO, 1, 0, 0, 1);
            assertEquals("INV-FCS-21 learned friend or enemy remains", initial == ContactKnowledgeEvent.Knowledge.FRIENDLY
                    ? ContactClass.GREEN : ContactClass.RED, picture.snapshot().get(0).classification);
            picture.observe(PictureEvent.Act.HIT_TAKEN, Vec3d.ZERO, Vec3d.ZERO, 1, 0.2D, 0, 2);
            assertEquals("INV-FCS-21 learned friend budget", initial == ContactKnowledgeEvent.Knowledge.FRIENDLY
                    ? ContactClass.YELLOW : ContactClass.RED, picture.snapshot().get(0).classification);
        }
    }

    /**
     * Measurement input; extents deliberately overlap in attribution cases.
     */
    private ContactObservation observation(String id, ContactClass classification, double x, double quality) {
        return new ContactObservation(TargetTrack.ofHull(id, new AxisAlignedBB(x - 1, -1, -1,
                x + 1, 1, 1), Vec3d.ZERO, quality, SensorMode.ACTIVE, Math.abs(x)),
                classification == ContactClass.GREEN ? ContactClass.YELLOW : classification,
                classification == ContactClass.GREEN ? ContactObservation.Credential.MATCHED
                        : ContactObservation.Credential.NOT_MATCHED, "fixture");
    }
}
