package dev.stannismod.stellurgy.client.render.socket;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Pure Gson codec for version 1 machine visual and part catalogue JSON. */
public final class VisualSpecCodec {

    private VisualSpecCodec() {
    }

    public static MachineVisualSpec parseMachineVisualSpec(String json) {
        JsonObject root = rootObject(json, "machine visual JSON");
        int version = intField(root, "version");
        if (version != 1) {
            throw new IllegalArgumentException("version: expected machine visual version 1, got " + version);
        }
        String machine = stringField(root, "machine");
        String chassisGroup = stringField(root, "chassisGroup");
        JsonArray arr = arrayField(root, "sockets");
        List<SocketSpec> sockets = new ArrayList<SocketSpec>();
        for (int i = 0; i < arr.size(); i++) {
            JsonElement el = arr.get(i);
            if (!el.isJsonObject()) {
                throw new IllegalArgumentException("sockets: socket entries must be JSON objects");
            }
            JsonObject o = el.getAsJsonObject();
            JsonObject env = objectField(o, "envelope");
            sockets.add(new SocketSpec(
                    stringField(o, "id"),
                    stringField(o, "frame"),
                    intArray(o.get("cell"), "cell"),
                    doubleArray(o.get("translation"), "translation"),
                    doubleArray(o.get("forward"), "forward"),
                    doubleArray(o.get("up"), "up"),
                    stringField(o, "sizeClass"),
                    doubleArray(env.get("min"), "envelope.min"),
                    doubleArray(env.get("max"), "envelope.max"),
                    stringList(o.get("acceptsVisualRoles"))));
        }
        return new MachineVisualSpec(version, machine, chassisGroup, sockets);
    }

    public static List<PartDescriptor> parsePartDescriptors(String json) {
        JsonObject root = rootObject(json, "part catalogue JSON");
        int version = intField(root, "version");
        if (version != 1) {
            throw new IllegalArgumentException("version: expected part catalogue version 1, got " + version);
        }
        JsonArray arr = arrayField(root, "parts");
        List<PartDescriptor> parts = new ArrayList<PartDescriptor>();
        for (int i = 0; i < arr.size(); i++) {
            JsonElement el = arr.get(i);
            if (!el.isJsonObject()) {
                throw new IllegalArgumentException("parts: descriptor entries must be JSON objects");
            }
            JsonObject o = el.getAsJsonObject();
            parts.add(new PartDescriptor(
                    stringField(o, "id"),
                    stringList(o.get("variants")),
                    stringField(o, "role"),
                    stringField(o, "band"),
                    stringField(o, "sizeClass"),
                    stringField(o, "model"),
                    intField(o, "expectedTriangles")));
        }
        return Collections.unmodifiableList(parts);
    }

    private static JsonObject rootObject(String json, String label) {
        if (json == null) {
            throw new IllegalArgumentException(label + ": json must be non-null");
        }
        final JsonElement parsed;
        try {
            parsed = new JsonParser().parse(json);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException(label + ": malformed JSON (" + e.getMessage() + ")", e);
        }
        if (parsed == null || !parsed.isJsonObject()) {
            throw new IllegalArgumentException(label + ": root must be a JSON object");
        }
        return parsed.getAsJsonObject();
    }

    private static JsonObject objectField(JsonObject o, String name) {
        JsonElement el = o.get(name);
        if (el == null || !el.isJsonObject()) {
            throw new IllegalArgumentException(name + ": missing or not an object");
        }
        return el.getAsJsonObject();
    }

    private static JsonArray arrayField(JsonObject o, String name) {
        JsonElement el = o.get(name);
        if (el == null || !el.isJsonArray()) {
            throw new IllegalArgumentException(name + ": missing or not an array");
        }
        return el.getAsJsonArray();
    }

    private static String stringField(JsonObject o, String name) {
        JsonElement el = o.get(name);
        if (el == null || el.isJsonNull() || !el.isJsonPrimitive()) {
            throw new IllegalArgumentException(name + ": missing or not a string");
        }
        return el.getAsString();
    }

    private static int intField(JsonObject o, String name) {
        JsonElement el = o.get(name);
        if (el == null || el.isJsonNull() || !el.isJsonPrimitive()) {
            throw new IllegalArgumentException(name + ": missing or not an integer");
        }
        try {
            return el.getAsInt();
        } catch (RuntimeException e) {
            throw new IllegalArgumentException(name + ": not an integer (" + e.getMessage() + ")", e);
        }
    }

    private static double[] doubleArray(JsonElement el, String field) {
        if (el == null || !el.isJsonArray()) {
            return null;
        }
        JsonArray arr = el.getAsJsonArray();
        double[] out = new double[arr.size()];
        for (int i = 0; i < arr.size(); i++) {
            try {
                out[i] = arr.get(i).getAsDouble();
            } catch (RuntimeException e) {
                throw new IllegalArgumentException(field + ": element " + i + " is not a number", e);
            }
        }
        return out;
    }

    private static int[] intArray(JsonElement el, String field) {
        if (el == null || !el.isJsonArray()) {
            return null;
        }
        JsonArray arr = el.getAsJsonArray();
        int[] out = new int[arr.size()];
        for (int i = 0; i < arr.size(); i++) {
            try {
                out[i] = arr.get(i).getAsInt();
            } catch (RuntimeException e) {
                throw new IllegalArgumentException(field + ": element " + i + " is not an integer", e);
            }
        }
        return out;
    }

    private static List<String> stringList(JsonElement el) {
        if (el == null || !el.isJsonArray()) {
            return null;
        }
        JsonArray arr = el.getAsJsonArray();
        List<String> out = new ArrayList<String>(arr.size());
        for (int i = 0; i < arr.size(); i++) {
            JsonElement item = arr.get(i);
            out.add(item == null || item.isJsonNull() ? null : item.getAsString());
        }
        return out;
    }
}
