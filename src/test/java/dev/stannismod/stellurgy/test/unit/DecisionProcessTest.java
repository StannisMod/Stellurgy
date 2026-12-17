package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.api.event.PictureEvent;
import dev.stannismod.stellurgy.api.event.ShipConditionEvent;
import dev.stannismod.stellurgy.api.sensor.*;
import dev.stannismod.stellurgy.ship.decision.*;
import dev.stannismod.stellurgy.ship.guidance.GuidanceTarget;
import dev.stannismod.stellurgy.ship.guidance.MotionIntent;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.junit.Test;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.*;
import static org.junit.Assert.*;

/** Typed ladder contracts, not a simulated world or a substitute for physical admission. */
public class DecisionProcessTest {
    @Test
    @Pins("MECH-DEC-01")
    @RedWitness(member = "DecisionProcess#tick", at = "index < ladder.rungs.size() && selected == null",
            replacedBy = "index < ladder.rungs.size()", fails = "the first authored matching rung wins",
            on = "2026-12-07", verdict = "Later matches cannot overrule the authored first match")
    public void authoredOrderWinsAndDifferentDataProducesDifferentBehaviour() {
        PictureContact red = contact("held", ContactClass.RED, .8, 20);
        DecisionBehaviour attack = behaviour("stellurgy:attack", DecisionBehaviour.Weapons.ENGAGE);
        DecisionBehaviour flee = new DecisionBehaviour("stellurgy:flee", DecisionBehaviour.Motion.ROUTE, 0,
                MotionIntent.goTo(GuidanceTarget.orbit(0)), DecisionBehaviour.Weapons.HOLD_FIRE, SensorMode.PASSIVE,
                DecisionBehaviour.Classification.RETAIN, 100);
        DecisionLadder.Rung hostile = rung("armed contact", attack, DecisionPredicate.contactClass(ContactClass.RED));
        DecisionLadder.Rung leave = rung("avoid contact", flee, DecisionPredicate.contactClass(ContactClass.RED));
        DecisionProcess predator = phaseZeroProcess(Arrays.asList(hostile, leave), 20, 1000);
        DecisionProcess surveyor = phaseZeroProcess(Arrays.asList(leave, hostile), 20, 1000);
        predator.tick(input(0, Collections.singletonList(red), Collections.emptyMap()));
        surveyor.tick(input(0, Collections.singletonList(red), Collections.emptyMap()));
        assertEquals("the first authored matching rung wins", "stellurgy:attack", selected(predator).behaviour.name);
        assertEquals("the same stimulus must allow different data-authored behaviour", "stellurgy:flee",
                selected(surveyor).behaviour.name);
        assertEquals("predator selects an actual weapon command", DecisionBehaviour.Weapons.ENGAGE, selected(predator).behaviour.weapons);
        assertEquals("surveyor selects an actual escape route", DecisionBehaviour.Motion.ROUTE, selected(surveyor).behaviour.motion);
    }

    @Test
    @Pins({"MECH-DEC-02", "MECH-DEC-04"})
    @RedWitness(member = "DecisionPredicate#read(DecisionInput,PictureContact)", at = "value.isPresent() && comparison.accepts(value.getAsDouble(), threshold)",
            replacedBy = "value.isPresent()", fails = "poor resolution must withhold an attack",
            on = "2026-12-07", verdict = "A degraded observation changes selection and explains its rejected rung")
    public void poorResolutionWithholdsAttackAndAuditExplainsWhy() {
        DecisionLadder.Rung attack = rung("resolved hostile", behaviour("stellurgy:attack", DecisionBehaviour.Weapons.ENGAGE),
                DecisionPredicate.contactClass(ContactClass.RED),
                DecisionPredicate.measured(DecisionPredicate.Quantity.QUALITY, DecisionPredicate.Comparison.AT_LEAST, .6));
        DecisionLadder.Rung scan = rung("resolve contact", behaviour("stellurgy:scan", DecisionBehaviour.Weapons.HOLD_FIRE),
                DecisionPredicate.measured(DecisionPredicate.Quantity.QUALITY, DecisionPredicate.Comparison.LESS, .6));
        DecisionProcess process = phaseZeroProcess(Arrays.asList(attack, scan), 20, 1000);
        process.tick(input(0, Collections.singletonList(contact("held", ContactClass.RED, .37, 20)), Collections.emptyMap()));
        assertEquals("poor resolution must withhold an attack", "stellurgy:scan", selected(process).behaviour.name);
        DecisionProcess.Audit audit = process.lastAudit().get();
        assertFalse("audit must name the rejected attack rung", audit.attempts.get(0).matched);
        assertEquals("audit must retain the quality actually compared", "0.37", audit.attempts.get(0).readings.get(1).observed);
        assertEquals("audit must retain the chosen authored rung", "resolve contact", selected(process).label);
    }

    @Test
    @Pins("INV-DEC-02")
    @RedWitness(member = "DecisionLadder#wakesFor", at = "if (predicate.wakesFor(event)) return true;",
            replacedBy = "if (Boolean.FALSE) return true;", fails = "the added condition predicate must wake without cadence",
            on = "2026-12-07", verdict = "Predicate data supplies its event dependency without another registration")
    public void addingAConditionPredicateAddsItsWakeWithoutASecondRegistration() {
        DecisionProcess process = phaseZeroProcess(Arrays.asList(
                rung("weapons lost", behaviour("stellurgy:flee", DecisionBehaviour.Weapons.HOLD_FIRE),
                        DecisionPredicate.subsystem(ShipConditionEvent.Subsystem.WEAPONS, ShipConditionEvent.Condition.LOST)),
                rung("continue", behaviour("stellurgy:ignore", DecisionBehaviour.Weapons.HOLD_FIRE))), 20, 1000);
        process.tick(input(0, Collections.emptyList(), Collections.emptyMap()));
        InstallationId observer = InstallationId.ground(0, BlockPos.ORIGIN);
        process.observe(new ShipConditionEvent.SubsystemChanged(observer, ShipConditionEvent.Subsystem.SENSORS,
                ShipConditionEvent.Condition.WORKING, ShipConditionEvent.Condition.LOST), 20);
        assertFalse("an unrelated subsystem must not force a decision", process.tick(input(20, Collections.emptyList(), Collections.emptyMap())));
        process.observe(new ShipConditionEvent.SubsystemChanged(observer, ShipConditionEvent.Subsystem.WEAPONS,
                ShipConditionEvent.Condition.WORKING, ShipConditionEvent.Condition.LOST), 21);
        assertTrue("the added condition predicate must wake without cadence", process.tick(input(21, Collections.emptyList(),
                Collections.singletonMap(ShipConditionEvent.Subsystem.WEAPONS, ShipConditionEvent.Condition.LOST))));
        assertEquals("the event must reach the predicate's own measured condition", "stellurgy:flee", selected(process).behaviour.name);
    }

    @Test
    @Pins("MECH-DEC-03")
    @RedWitness(member = "DecisionProcess#tick", at = "nextAllowed = Math.addExact(input.tick, ladder.minimumIntervalTicks);",
            replacedBy = "nextAllowed = input.tick;", fails = "each craft must obey the stated 51-decision bound",
            on = "2026-12-07", verdict = "Contact event storms coalesce at the configured decision interval")
    public void twelveCraftWith128ContactsStayWithinTheDeclaredBound() {
        List<PictureContact> contacts = new ArrayList<>();
        for (int i = 0; i < 128; i++) contacts.add(contact("held-" + i, ContactClass.YELLOW, .3, i + 1));
        PictureEvent event = new PictureEvent.ContactAppeared(InstallationId.ground(0, BlockPos.ORIGIN), contacts.get(0));
        for (int craft = 0; craft < 12; craft++) {
            DecisionProcess process = phaseZeroProcess(Collections.singletonList(rung("continue",
                    behaviour("stellurgy:ignore", DecisionBehaviour.Weapons.HOLD_FIRE),
                    DecisionPredicate.measured(DecisionPredicate.Quantity.CONTACT_COUNT,
                            DecisionPredicate.Comparison.AT_LEAST, 0))), 20, 1000);
            for (int tick = 0; tick <= 1000; tick++) {
                for (PictureContact ignored : contacts) process.observe(event, tick);
                DecisionInput input = input(tick, contacts, Collections.emptyMap());
                process.tick(input);
                process.tick(input);
            }
            assertEquals("each craft must obey the stated 51-decision bound", 51, process.decisions());
        }
    }

    @Test
    @Pins("MECH-DEC-02")
    @RedWitness(member = "DecisionPredicate#read(DecisionInput,PictureContact)", at = "held == condition);",
            replacedBy = "held == null || held == condition);", fails = "unknown power condition must not become lost",
            on = "2026-12-07", verdict = "Absence of own-state evidence cannot select the lost-power branch")
    public void missingOwnMeasurementsDoNotInventFailure() {
        DecisionProcess process = phaseZeroProcess(Arrays.asList(
                rung("power lost", behaviour("stellurgy:flee", DecisionBehaviour.Weapons.HOLD_FIRE),
                        DecisionPredicate.subsystem(ShipConditionEvent.Subsystem.POWER, ShipConditionEvent.Condition.LOST)),
                rung("continue", behaviour("stellurgy:ignore", DecisionBehaviour.Weapons.HOLD_FIRE))), 20, 1000);
        process.tick(input(0, Collections.emptyList(), Collections.emptyMap()));
        assertEquals("unknown power condition must not become lost", "stellurgy:ignore", selected(process).behaviour.name);
    }

    @Test
    @Pins("INV-DEC-01")
    @RedWitness(member = "DecisionPredicate#observedAct", at = "return new DecisionPredicate(Kind.OBSERVED_ACT, null, null, 0, 0, null, null, null);",
            replacedBy = "return new DecisionPredicate(Kind.OBSERVED_ACT, null, null, 0, 0, null, null, null); }\n    public static DecisionPredicate identity(String id) { return observedAct();",
            fails = "predicate authoring must expose no identity literal",
            on = "2026-12-07", verdict = "The closed factory grammar cannot author an identity operand")
    public void predicateFactoriesCannotAuthorAnIdentityLiteral() {
        assertTrue("closed predicates cannot be replaced by arbitrary executable logic", Modifier.isFinal(DecisionPredicate.class.getModifiers()));
        for (Method method : DecisionPredicate.class.getDeclaredMethods()) {
            if (Modifier.isPublic(method.getModifiers()) && Modifier.isStatic(method.getModifiers())
                    && method.getReturnType() == DecisionPredicate.class) {
                for (Class<?> parameter : method.getParameterTypes()) {
                    assertTrue("predicate authoring must expose no identity literal: " + method,
                            parameter.isPrimitive() || parameter.isEnum());
                }
            }
        }
    }

    @Test
    @Pins("MECH-DEC-03")
    @RedWitness(member = "DecisionProcess#arm", at = "Math.floorMod(senderPhaseSeed, ladder.minimumIntervalTicks)",
            replacedBy = "0", fails = "distinct sender phases must not align the decision peak",
            on = "2026-12-07", verdict = "Initial decisions are spread by the actual sender phase")
    @RedWitness(member = "DecisionProcess#tick", at = "Math.floorMod(senderPhaseSeed, ladder.cadenceTicks)",
            replacedBy = "0", fails = "distinct sender phases must not align the decision peak",
            on = "2026-12-07", verdict = "Periodic decisions retain distinct sender phases")
    public void cadenceAndInitialSelectionDoNotShareOneGlobalPhase() {
        List<DecisionProcess> craft = new ArrayList<>();
        DecisionLadder ladder = new DecisionLadder(Collections.singletonList(rung("continue",
                behaviour("stellurgy:ignore", DecisionBehaviour.Weapons.HOLD_FIRE))), 20, 100);
        for (int sender = 0; sender < 12; sender++) craft.add(new DecisionProcess(ladder, sender,
                selection -> new DecisionProcess.Admission(Collections.emptyMap()), audit -> { }));
        for (int tick = 0; tick <= 1000; tick++) {
            int selected = 0;
            for (DecisionProcess process : craft)
                if (process.tick(input(tick, Collections.emptyList(), Collections.emptyMap()))) selected++;
            assertTrue("distinct sender phases must not align the decision peak: tick=" + tick + " count=" + selected,
                    selected <= 1);
        }
    }

    @Test
    @Pins("MECH-DEC-05")
    @RedWitness(member = "PartThresholds#assess", at = "(double) functioning / parts.size() < minimumFunctioningFraction",
            replacedBy = "false", fails = "archetype minimum functioning fraction decides loss",
            on = "2026-12-07", verdict = "The same part survey can cross one archetype's loss threshold")
    @RedWitness(member = "PartThresholds#assess", at = "(double) intact / parts.size() >= minimumIntactFractionForWorking",
            replacedBy = "true", fails = "archetype intact fraction decides degradation",
            on = "2026-12-07", verdict = "Partial part loss is degraded under the authored intact threshold")
    public void conditionThresholdsComeFromDataOverTheSameParts() {
        List<Double> parts = Arrays.asList(0.0, .5, 1.0);
        assertEquals("archetype minimum functioning fraction decides loss", ShipConditionEvent.Condition.LOST,
                new DecisionDoctrine.PartThresholds(.5, .8).assess(parts));
        assertEquals("archetype intact fraction decides degradation", ShipConditionEvent.Condition.DEGRADED,
                new DecisionDoctrine.PartThresholds(.5, .5).assess(parts));
        assertEquals("a less demanding archetype can still work", ShipConditionEvent.Condition.WORKING,
                new DecisionDoctrine.PartThresholds(.25, .5).assess(parts));
    }

    @Test
    @Pins("MECH-DEC-02")
    @RedWitness(member = "DecisionPredicate#read(DecisionInput,PictureContact)", at = "(complete || comparison == Comparison.AT_LEAST || comparison == Comparison.GREATER)",
            replacedBy = "true", fails = "an observation gap cannot prove zero hits", on = "2026-12-07",
            verdict = "Incomplete observation history proves positive evidence but cannot prove absence")
    public void historyGapsAreUnknownRatherThanZero() {
        // The window both predicates are built over: the assertion's bound below is that same
        // window, not an independent number.
        final int windowTicks = 20;
        DecisionPredicate zero = DecisionPredicate.hitsInWindow(DecisionPredicate.Comparison.EQUAL, 0, windowTicks);
        DecisionPredicate hit = DecisionPredicate.hitsInWindow(DecisionPredicate.Comparison.AT_LEAST, 1, windowTicks);
        for (long tick = 0; tick <= 40; tick++) {
            DecisionInput incomplete = new DecisionInput(tick, input(tick, Collections.emptyList(), Collections.emptyMap()).situation,
                    Vec3d.ZERO, Vec3d.ZERO, Collections.emptyList(), OptionalLong.of(tick));
            assertFalse("an observation gap cannot prove zero hits", zero.read(incomplete, null).matched);
            DecisionInput knownHit = new DecisionInput(tick, incomplete.situation, Vec3d.ZERO, Vec3d.ZERO,
                    Collections.singletonList(tick), OptionalLong.empty());
            assertTrue("a known hit remains evidence across an observation gap", hit.read(knownHit, null).matched);
            assertEquals("a continuous full window can prove absence", tick >= windowTicks,
                    zero.read(input(tick, Collections.emptyList(), Collections.emptyMap()), null).matched);
        }
    }

    @Test
    @Pins("INV-DEC-01")
    @RedWitness(member = "Rung#Rung", at = "behaviour.route != null && behaviour.route.target().tracksLiveSubject()",
            replacedBy = "false", fails = "a doctrine must reject live target routes", on = "2026-12-07",
            verdict = "Typed autonomous authoring cannot smuggle a live target query through its route slot")
    public void authoredRoutesCannotSmuggleLiveTargetTruth() {
        Random subjects = new Random(934);
        for (int sample = 0; sample < 128; sample++) {
            GuidanceTarget live = GuidanceTarget.ship(new UUID(subjects.nextLong(), subjects.nextLong()));
            MotionIntent route = sample % 2 == 0 ? MotionIntent.goTo(live) : MotionIntent.hold(live, 64);
            try {
                new DecisionLadder.Rung("forbidden live route", Collections.emptyList(), routeOnly(route));
                fail("a doctrine must reject live target routes");
            } catch (IllegalArgumentException expected) { }
            GuidanceTarget[] fixed = {GuidanceTarget.orbit(0), GuidanceTarget.surface(0, sample, -sample),
                    GuidanceTarget.region(0, null, new Vec3d(sample, 0, 0)),
                    GuidanceTarget.measured(0, null, contact("held-" + sample, ContactClass.YELLOW, .8, 42).track, 100)};
            for (GuidanceTarget destination : fixed) {
                MotionIntent known = MotionIntent.goTo(destination);
                DecisionProcess process = phaseZeroProcess(Collections.singletonList(new DecisionLadder.Rung(
                        "known route", Collections.emptyList(), routeOnly(known))), 20, 100);
                process.tick(input(0, Collections.emptyList(), Collections.emptyMap()));
                assertSame("fixed and held routes remain ordinary usable orders", known, selected(process).behaviour.route);
            }
        }
    }

    @Test
    @Pins("INV-DEC-01")
    @RedWitness(member = "Rung#Rung", at = "behaviour.route != null && behaviour.route.target().tracksLiveSubject()",
            replacedBy = "false", fails = "loading must reject live target routes", on = "2026-12-07",
            verdict = "Saved doctrine validation enforces the same live-subject boundary as typed authoring")
    public void savedRoutesCannotBypassTheAuthoringBoundary() {
        Random subjects = new Random(393934);
        for (int sample = 0; sample < 128; sample++) {
            DecisionLadder allowed = new DecisionLadder(Collections.singletonList(new DecisionLadder.Rung("known route",
                    Collections.emptyList(), routeOnly(MotionIntent.goTo(GuidanceTarget.orbit(0))))), 20, 100);
            net.minecraft.nbt.NBTTagCompound saved = allowed.write();
            net.minecraft.nbt.NBTTagCompound live = new net.minecraft.nbt.NBTTagCompound();
            MotionIntent.goTo(GuidanceTarget.ship(new UUID(subjects.nextLong(), subjects.nextLong()))).writeToNBT(live);
            saved.getTagList("rungs", 10).getCompoundTagAt(0).getCompoundTag("behaviour").setTag("route", live);
            try {
                DecisionLadder.read(saved);
                fail("loading must reject live target routes");
            } catch (IllegalArgumentException expected) { }
        }
    }

    private DecisionBehaviour routeOnly(MotionIntent route) {
        return new DecisionBehaviour("example:escape", DecisionBehaviour.Motion.ROUTE, 0, route,
                DecisionBehaviour.Weapons.RETAIN, null, DecisionBehaviour.Classification.RETAIN, 0);
    }

    private DecisionProcess phaseZeroProcess(List<DecisionLadder.Rung> rungs, int interval, int cadence) {
        return new DecisionProcess(new DecisionLadder(rungs, interval, cadence), 0,
                selection -> new DecisionProcess.Admission(Collections.emptyMap()), audit -> { });
    }
    private DecisionLadder.Rung rung(String label, DecisionBehaviour behaviour, DecisionPredicate... predicates) {
        return new DecisionLadder.Rung(label, Arrays.asList(predicates), behaviour);
    }
    private DecisionBehaviour behaviour(String name, DecisionBehaviour.Weapons weapons) {
        return new DecisionBehaviour(name, DecisionBehaviour.Motion.RETAIN, 0, null, weapons, SensorMode.PASSIVE,
                DecisionBehaviour.Classification.RETAIN, 100);
    }
    private DecisionProcess.Selection selected(DecisionProcess process) { return process.lastAudit().get().selection.get(); }
    private DecisionInput input(long tick, List<PictureContact> contacts,
                                Map<ShipConditionEvent.Subsystem, ShipConditionEvent.Condition> conditions) {
        return new DecisionInput(tick, new TacticalSituation(contacts, conditions, OptionalDouble.empty()),
                Vec3d.ZERO, Vec3d.ZERO, Collections.emptyList(), OptionalLong.of(0));
    }
    private PictureContact contact(String key, ContactClass classification, double quality, double distance) {
        return new PictureContact(TargetTrack.ofHull(key, new AxisAlignedBB(distance, 0, 0, distance + 1, 1, 1),
                Vec3d.ZERO, quality, SensorMode.ACTIVE, distance), classification, 0, false, 0);
    }
}
