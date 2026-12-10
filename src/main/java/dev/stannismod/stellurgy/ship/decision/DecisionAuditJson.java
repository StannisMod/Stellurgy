package dev.stannismod.stellurgy.ship.decision;

import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.api.sensor.InstallationId;
import dev.stannismod.stellurgy.api.sensor.PictureContact;
import net.minecraft.util.math.Vec3d;

/** Stable structured diagnostics from the held inputs, never a reconstruction from target truth. */
public final class DecisionAuditJson {
    private DecisionAuditJson() { }

    public static JsonObject write(InstallationId observer, String driver, DecisionProcess.Audit audit) {
        JsonObject record = new JsonObject();
        record.addProperty("dimension", observer.dimension);
        if (observer.ship != null) record.addProperty("ship", observer.ship);
        if (observer.anchor != null) record.addProperty("anchor", observer.anchor.toLong());
        record.addProperty("driver", driver);
        record.addProperty("tick", audit.input.tick);
        JsonArray wakes = new JsonArray();
        audit.wakes.forEach(wake -> wakes.add(wake.name()));
        record.add("wakes", wakes);
        record.add("ownPosition", vector(audit.input.ownPosition));
        record.add("ownVelocity", vector(audit.input.ownVelocity));
        JsonObject conditions = new JsonObject();
        audit.input.situation.subsystems.forEach((subsystem, condition) -> conditions.addProperty(subsystem.name(), condition.name()));
        record.add("ownConditions", conditions);
        JsonArray hits = new JsonArray();
        audit.input.hitTicks.forEach(hits::add);
        record.add("hitTicks", hits);
        if (audit.input.historyObservedSince.isPresent())
            record.addProperty("historyObservedSince", audit.input.historyObservedSince.getAsLong());
        else record.add("historyObservedSince", JsonNull.INSTANCE);
        if (audit.input.situation.fullStrength.isPresent()) number(record, "ownFullStrength", audit.input.situation.fullStrength.getAsDouble());
        else record.add("ownFullStrength", JsonNull.INSTANCE);
        JsonArray contacts = new JsonArray();
        for (PictureContact contact : audit.input.situation.contacts) {
            JsonObject held = new JsonObject();
            held.addProperty("key", contact.subjectId);
            held.addProperty("class", contact.classification.name());
            held.addProperty("observedTick", contact.observedTick);
            held.addProperty("actObserved", contact.actObserved);
            number(held, "quality", contact.track.getQuality());
            number(held, "rangeBlocks", contact.track.getDistance());
            number(held, "damageFraction", contact.damageFraction);
            held.add("position", vector(contact.track.getPosition()));
            held.add("velocity", vector(contact.track.getVelocity()));
            if (contact.track.getExtent() != null) {
                net.minecraft.util.math.AxisAlignedBB box = contact.track.getExtent();
                JsonArray extent = new JsonArray();
                for (double coordinate : new double[]{box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ}) {
                    if (Double.isFinite(coordinate)) extent.add(coordinate); else extent.add(JsonNull.INSTANCE);
                }
                held.add("extent", extent);
            }
            contacts.add(held);
        }
        record.add("contacts", contacts);
        JsonArray attempts = new JsonArray();
        for (DecisionProcess.Attempt attempt : audit.attempts) {
            JsonObject row = new JsonObject();
            row.addProperty("rung", attempt.rung);
            row.addProperty("label", attempt.label);
            attempt.contact.ifPresent(key -> row.addProperty("contact", key));
            row.addProperty("matched", attempt.matched);
            JsonArray predicates = new JsonArray();
            for (DecisionPredicate.Reading reading : attempt.readings) {
                JsonObject predicate = new JsonObject();
                predicate.addProperty("predicate", reading.predicate);
                predicate.addProperty("observed", reading.observed);
                predicate.addProperty("matched", reading.matched);
                predicates.add(predicate);
            }
            row.add("predicates", predicates);
            attempts.add(row);
        }
        record.add("attempts", attempts);
        if (audit.selection.isPresent()) {
            DecisionProcess.Selection selection = audit.selection.get();
            record.addProperty("behaviour", selection.behaviour.name);
            record.addProperty("rung", selection.rung);
            selection.contact.ifPresent(contact -> record.addProperty("selectedContact", contact.subjectId));
            JsonObject orders = new JsonObject();
            JsonArray verbs = new JsonArray();
            selection.behaviour.verbs().forEach(verb -> verbs.add(verb.name()));
            orders.add("verbs", verbs);
            orders.addProperty("motion", selection.behaviour.motion.name());
            orders.addProperty("rangeBlocks", selection.behaviour.rangeBlocks);
            orders.addProperty("maximumContactAgeTicks", selection.behaviour.maximumContactAgeTicks);
            orders.addProperty("weapons", selection.behaviour.weapons.name());
            orders.addProperty("classification", selection.behaviour.classification.name());
            if (selection.behaviour.sensors != null) orders.addProperty("sensors", selection.behaviour.sensors.name());
            if (selection.behaviour.route != null) {
                net.minecraft.nbt.NBTTagCompound route = new net.minecraft.nbt.NBTTagCompound();
                selection.behaviour.route.writeToNBT(route);
                orders.addProperty("route", route.toString());
            }
            record.add("orders", orders);
        } else record.addProperty("result", "NO_MATCH");
        JsonObject outcomes = new JsonObject();
        audit.admission.outcomes.forEach((command, outcome) -> outcomes.addProperty(command.name(), outcome.name()));
        record.add("admission", outcomes);
        return record;
    }

    private static JsonArray vector(Vec3d vector) {
        JsonArray result = new JsonArray();
        for (double coordinate : new double[]{vector.x, vector.y, vector.z})
            if (Double.isFinite(coordinate)) result.add(coordinate); else result.add(JsonNull.INSTANCE);
        return result;
    }
    private static void number(JsonObject object, String field, double value) {
        if (Double.isFinite(value)) object.addProperty(field, value); else object.add(field, JsonNull.INSTANCE);
    }
}
