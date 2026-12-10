package dev.stannismod.stellurgy.ship.archetype;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.api.event.ShipConditionEvent;
import dev.stannismod.stellurgy.api.sensor.ContactClass;
import dev.stannismod.stellurgy.api.sensor.ContactTolerance;
import dev.stannismod.stellurgy.api.sensor.SensorMode;
import dev.stannismod.stellurgy.ship.decision.DecisionBehaviour;
import dev.stannismod.stellurgy.ship.decision.DecisionDoctrine;
import dev.stannismod.stellurgy.ship.decision.DecisionLadder;
import dev.stannismod.stellurgy.ship.decision.DecisionPredicate;
import dev.stannismod.stellurgy.ship.guidance.GuidanceTarget;
import dev.stannismod.stellurgy.ship.guidance.MotionIntent;
import dev.stannismod.stellurgy.space.GalacticCoord;
import net.minecraft.util.math.Vec3d;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Immutable external description. Registry lookup and physical construction are not parsing. */
public final class CraftArchetype {
    public enum Driver { CREWED, CORE }

    public final String id;
    public final String generator;
    public final int width, height, length, shellThickness;
    public final BlockState shell;
    public final Driver driver;
    /** Present only for a crewed craft; ordinary entity equipment/attributes, without an identity or position. */
    public final String crewNbt;
    public final List<Part> parts;
    public final DecisionDoctrine doctrine;

    public static final class BlockState {
        public final String block;
        public final Map<String, String> properties;
        private BlockState(JsonObject json) {
            fields(json, "block", "properties");
            block = name(json, "block");
            Map<String, String> values = new LinkedHashMap<>();
            object(json, "properties").entrySet().forEach(entry -> {
                if (!entry.getValue().isJsonPrimitive() || !entry.getValue().getAsJsonPrimitive().isString())
                    throw new IllegalArgumentException("block property must be a string: " + entry.getKey());
                values.put(entry.getKey(), entry.getValue().getAsString());
            });
            properties = Collections.unmodifiableMap(values);
        }
    }

    public static final class Part {
        public final String role, mountClass;
        public final int count;
        public final BlockState state;
        /** Ordinary tile configuration, expressed as vanilla SNBT; no positions or tile id are supplied. */
        public final String tileNbt;
        private Part(JsonObject json) {
            fields(json, "role", "mountClass", "count", "state", "tileNbt");
            role = name(json, "role");
            mountClass = name(json, "mountClass");
            count = positive(json, "count");
            state = new BlockState(object(json, "state"));
            tileNbt = string(json, "tileNbt");
        }
    }

    private CraftArchetype(JsonObject json) {
        driver = Driver.valueOf(string(json, "driver"));
        if (driver == Driver.CREWED) fields(json, "id", "generator", "driver", "parts", "doctrine", "crewNbt");
        else fields(json, "id", "generator", "driver", "parts", "doctrine");
        crewNbt = driver == Driver.CREWED ? string(json, "crewNbt") : null;
        id = name(json, "id");
        JsonObject body = object(json, "generator");
        fields(body, "type", "width", "height", "length", "shellThickness", "shell");
        generator = name(body, "type");
        width = positive(body, "width");
        height = positive(body, "height");
        length = positive(body, "length");
        shellThickness = positive(body, "shellThickness");
        if (2L * shellThickness >= Math.min(width, Math.min(height, length)))
            throw new IllegalArgumentException("shell leaves no interior");
        shell = new BlockState(object(body, "shell"));
        List<Part> loadout = new ArrayList<>();
        for (JsonElement row : array(json, "parts")) {
            if (!row.isJsonObject()) throw new IllegalArgumentException("part must be an object");
            loadout.add(new Part(row.getAsJsonObject()));
        }
        if (loadout.isEmpty()) throw new IllegalArgumentException("craft has no physical equipment");
        parts = Collections.unmodifiableList(loadout);
        doctrine = doctrine(object(json, "doctrine"));
    }

    public static CraftArchetype read(JsonObject json) {
        if (json == null) throw new IllegalArgumentException("null craft description");
        try { return new CraftArchetype(json); }
        catch (ArithmeticException | IllegalStateException malformed) {
            throw new IllegalArgumentException("invalid craft description", malformed);
        }
    }

    private static DecisionDoctrine doctrine(JsonObject json) {
        fields(json, "minimumIntervalTicks", "cadenceTicks", "tolerance", "partThresholds", "rungs");
        JsonObject tolerance = object(json, "tolerance");
        fields(tolerance, "firstDamageFraction", "secondDamageFraction", "forgivenessFractionPerTick");
        Map<ShipConditionEvent.Subsystem, DecisionDoctrine.PartThresholds> conditions =
                new EnumMap<>(ShipConditionEvent.Subsystem.class);
        object(json, "partThresholds").entrySet().forEach(entry -> {
            if (!entry.getValue().isJsonObject()) throw new IllegalArgumentException("invalid subsystem thresholds");
            JsonObject row = entry.getValue().getAsJsonObject();
            fields(row, "minimumIntactFractionForWorking", "minimumFunctioningFraction");
            conditions.put(ShipConditionEvent.Subsystem.valueOf(entry.getKey()), new DecisionDoctrine.PartThresholds(
                    number(row, "minimumIntactFractionForWorking"), number(row, "minimumFunctioningFraction")));
        });
        List<DecisionLadder.Rung> rungs = new ArrayList<>();
        for (JsonElement entry : array(json, "rungs")) {
            if (!entry.isJsonObject()) throw new IllegalArgumentException("rung must be an object");
            JsonObject row = entry.getAsJsonObject();
            fields(row, "label", "when", "commands");
            List<DecisionPredicate> predicates = new ArrayList<>();
            for (JsonElement term : array(row, "when")) {
                if (!term.isJsonObject()) throw new IllegalArgumentException("predicate must be an object");
                predicates.add(predicate(term.getAsJsonObject()));
            }
            rungs.add(new DecisionLadder.Rung(string(row, "label"), predicates, commands(object(row, "commands"))));
        }
        return new DecisionDoctrine(new DecisionLadder(rungs, positive(json, "minimumIntervalTicks"), positive(json, "cadenceTicks")),
                new ContactTolerance(number(tolerance, "firstDamageFraction"), number(tolerance, "secondDamageFraction"),
                        number(tolerance, "forgivenessFractionPerTick")), conditions);
    }

    private static DecisionPredicate predicate(JsonObject json) {
        String kind = string(json, "kind");
        switch (kind) {
            case "CLASS":
                fields(json, "kind", "class");
                return DecisionPredicate.contactClass(ContactClass.valueOf(string(json, "class")));
            case "CONDITION":
                fields(json, "kind", "subsystem", "condition");
                return DecisionPredicate.subsystem(ShipConditionEvent.Subsystem.valueOf(string(json, "subsystem")),
                        ShipConditionEvent.Condition.valueOf(string(json, "condition")));
            case "OBSERVED_ACT":
                fields(json, "kind");
                return DecisionPredicate.observedAct();
            case "QUANTITY":
                DecisionPredicate.Quantity quantity = DecisionPredicate.Quantity.valueOf(string(json, "quantity"));
                DecisionPredicate.Comparison comparison = DecisionPredicate.Comparison.valueOf(string(json, "comparison"));
                if (quantity == DecisionPredicate.Quantity.HITS_IN_WINDOW) {
                    fields(json, "kind", "quantity", "comparison", "threshold", "windowTicks");
                    return DecisionPredicate.hitsInWindow(comparison, integer(json, "threshold"), whole(json, "windowTicks"));
                }
                fields(json, "kind", "quantity", "comparison", "threshold");
                return DecisionPredicate.measured(quantity, comparison, number(json, "threshold"));
            default: throw new IllegalArgumentException("unknown predicate " + kind);
        }
    }

    private static DecisionBehaviour commands(JsonObject json) {
        DecisionBehaviour.Motion motion = DecisionBehaviour.Motion.valueOf(string(json, "motion"));
        if (motion == DecisionBehaviour.Motion.ROUTE) {
            fields(json, "name", "motion", "rangeBlocks", "route", "weapons", "sensors", "classification", "maximumContactAgeTicks");
        } else fields(json, "name", "motion", "rangeBlocks", "weapons", "sensors", "classification", "maximumContactAgeTicks");
        String sensor = string(json, "sensors");
        return new DecisionBehaviour(name(json, "name"), motion, number(json, "rangeBlocks"),
                motion == DecisionBehaviour.Motion.ROUTE ? route(object(json, "route")) : null,
                DecisionBehaviour.Weapons.valueOf(string(json, "weapons")), "RETAIN".equals(sensor) ? null : SensorMode.valueOf(sensor),
                DecisionBehaviour.Classification.valueOf(string(json, "classification")), whole(json, "maximumContactAgeTicks"));
    }

    private static MotionIntent route(JsonObject json) {
        dev.stannismod.stellurgy.ship.intent.ShipVerb verb =
                dev.stannismod.stellurgy.ship.intent.ShipVerb.valueOf(string(json, "verb"));
        if (verb.subsystem != ShipConditionEvent.Subsystem.MOTION) throw new IllegalArgumentException("not a motion verb " + verb);
        if (verb == dev.stannismod.stellurgy.ship.intent.ShipVerb.HOLD) fields(json, "verb", "target", "rangeBlocks");
        else fields(json, "verb", "target");
        JsonObject target = object(json, "target");
        GuidanceTarget destination;
        switch (string(target, "kind")) {
            case "REGION":
                fields(target, "kind", "dimension", "cell", "x", "y", "z");
                JsonElement cell = required(target, "cell");
                GalacticCoord frame = cell.isJsonNull() ? null : GalacticCoord.fromCellKey(string(target, "cell"));
                if (!cell.isJsonNull() && frame == null) throw new IllegalArgumentException("invalid route cell key");
                destination = GuidanceTarget.region(integer(target, "dimension"), frame,
                        new Vec3d(number(target, "x"), number(target, "y"), number(target, "z")));
                break;
            case "SURFACE":
                fields(target, "kind", "dimension", "x", "z");
                destination = GuidanceTarget.surface(integer(target, "dimension"), number(target, "x"), number(target, "z"));
                break;
            case "ORBIT":
                fields(target, "kind", "dimension");
                destination = GuidanceTarget.orbit(integer(target, "dimension"));
                break;
            default: throw new IllegalArgumentException("autonomous route needs a fixed destination");
        }
        switch (verb) {
            case GO_TO: return MotionIntent.goTo(destination);
            case HOLD: return MotionIntent.hold(destination, number(json, "rangeBlocks"));
            case BREAK_OFF: return MotionIntent.breakOff(destination);
            default: throw new AssertionError(verb);
        }
    }

    private static void fields(JsonObject json, String... keys) {
        List<String> accepted = Arrays.asList(keys);
        for (String key : keys) required(json, key);
        for (Map.Entry<String, JsonElement> entry : json.entrySet()) {
            if (!accepted.contains(entry.getKey())) throw new IllegalArgumentException("unknown field " + entry.getKey());
        }
    }

    private static JsonElement required(JsonObject json, String key) {
        if (!json.has(key)) throw new IllegalArgumentException("missing field " + key);
        return json.get(key);
    }

    private static JsonObject object(JsonObject json, String key) {
        JsonElement value = required(json, key);
        if (!value.isJsonObject()) throw new IllegalArgumentException(key + " must be an object");
        return value.getAsJsonObject();
    }

    private static JsonArray array(JsonObject json, String key) {
        JsonElement value = required(json, key);
        if (!value.isJsonArray()) throw new IllegalArgumentException(key + " must be an array");
        return value.getAsJsonArray();
    }

    private static String string(JsonObject json, String key) {
        JsonElement value = required(json, key);
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) throw new IllegalArgumentException(key + " must be a string");
        return value.getAsString();
    }

    private static String name(JsonObject json, String key) {
        return requireName(string(json, key));
    }

    static String requireName(String value) {
        if (value == null || !value.matches("[a-z0-9_.-]+:[a-z0-9_./-]+"))
            throw new IllegalArgumentException("craft names must be namespaced: " + value);
        return value;
    }

    private static BigDecimal decimal(JsonObject json, String key) {
        JsonElement value = required(json, key);
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) throw new IllegalArgumentException(key + " must be a number");
        try { return value.getAsBigDecimal(); }
        catch (NumberFormatException malformed) { throw new IllegalArgumentException(key + " must be finite", malformed); }
    }

    private static double number(JsonObject json, String key) {
        double value = decimal(json, key).doubleValue();
        if (!Double.isFinite(value)) throw new IllegalArgumentException(key + " must be finite");
        return value;
    }

    private static long whole(JsonObject json, String key) { return decimal(json, key).longValueExact(); }
    private static int integer(JsonObject json, String key) { return decimal(json, key).intValueExact(); }
    private static int positive(JsonObject json, String key) {
        int value = integer(json, key);
        if (value <= 0) throw new IllegalArgumentException(key + " must be positive");
        return value;
    }
}
