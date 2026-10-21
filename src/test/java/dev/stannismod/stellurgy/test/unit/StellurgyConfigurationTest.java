package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.api.StellurgyConfiguration;
import dev.stannismod.stellurgy.api.StellurgyConfiguration.ConfigProperty;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import io.netty.buffer.Unpooled;
import net.minecraft.network.PacketBuffer;
import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.*;

/**
 * The configuration's copy constructor.
 *
 * Pure construction tests — not exercising loadPreInit (that depends on Forge
 * Configuration files and the mod loader).
 */
public class StellurgyConfigurationTest {

    /**
     * Performance section default-stability check.
     * MED batch pack 4 — C017 regression guard.
     *
     * <p>Contract: the copy constructor must yield collection fields that are
     * independent containers, not references aliasing the source config's
     * Map/List/Set. The old {@code field.getClass().isAssignableFrom(Map.class)}
     * test was always false ({@code getClass()} is {@code java.lang.reflect.Field}),
     * so the deep-copy branch was dead and every {@code @ConfigProperty} collection
     * was shallow-copied by reference — a correctness landmine for the
     * server→client {@code PacketConfigSync} copy. This pins container
     * independence for the collection kinds the config holds (List, Map).</p>
     */
    @Test
    public void cloneConstructorGivesIndependentCollections() {
        StellurgyConfiguration src = new StellurgyConfiguration();
        src.laserBlackListDims.add(42);              // List
        src.blackHoleGeneratorBlocks.put(null, 7);   // Map

        StellurgyConfiguration copy = new StellurgyConfiguration(src);

        assertNotSame("copy must own an independent list (C017)",
                src.laserBlackListDims, copy.laserBlackListDims);
        assertNotSame("copy must own an independent map (C017)",
                src.blackHoleGeneratorBlocks, copy.blackHoleGeneratorBlocks);

        // Mutating the copy must not leak into the source.
        copy.laserBlackListDims.add(99);
        copy.blackHoleGeneratorBlocks.clear();
        assertEquals("mutating the copy's list must not touch the source",
                1, src.laserBlackListDims.size());
        assertEquals("mutating the copy's map must not touch the source",
                1, src.blackHoleGeneratorBlocks.size());

        // Contents must still be carried over by the copy.
        assertTrue("copy must contain the source's list element",
                copy.laserBlackListDims.contains(42));
        assertEquals("copy must contain the source's map entry",
                Integer.valueOf(7), new StellurgyConfiguration(src).blackHoleGeneratorBlocks.get(null));
    }

    /**
     * A field the config file can set is a field the reflective machinery must be able to see.
     *
     * <p>`@ConfigProperty` is not decoration: the copy constructor copies exactly the annotated
     * fields, and `needsSync` decides what crosses to a client. A field assigned from
     * {@code config.get(...)} and left unannotated is loaded from disk and then invisible to
     * everything else — it silently reverts to its class default in every copy, and no compiler,
     * no config reload and no test that reads the singleton can tell.</p>
     *
     * <p>Found twice: {@code shotPenetrationSpeedFloor} sitting directly under its annotated twin
     * {@code shotReflectionSpeedFloor}, and {@code aluminumPerChunk} between two annotated
     * neighbours. Both look right in a diff, which is the whole problem.</p>
     *
     * <p><b>What it cannot see.</b> It reads the source text of {@code StellurgyConfiguration.java}
     * rather than the loader at runtime, so a key set anywhere else is invisible; and it says
     * nothing about whether {@code needsSync} is set CORRECTLY — only that the field is annotated
     * at all.</p>
     */
    @Test
    public void everyFieldTheConfigFileSetsIsVisibleToTheReflectiveMachinery() throws Exception {
        String source = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(
                "src", "main", "java", "dev", "stannismod", "stellurgy", "api",
                "StellurgyConfiguration.java")), java.nio.charset.StandardCharsets.UTF_8);

        java.util.Set<String> assigned = new java.util.TreeSet<String>();
        java.util.regex.Matcher a =
                java.util.regex.Pattern.compile("\\bstellurgyConfig\\.(\\w+)\\s*=").matcher(source);
        while (a.find()) {
            assigned.add(a.group(1));
        }
        assertTrue("the loader scan matched nothing, so this test is measuring nothing",
                assigned.size() > 100);

        java.util.Set<String> unannotated = new java.util.TreeSet<String>(assigned);
        java.util.regex.Matcher f = java.util.regex.Pattern.compile(
                "@ConfigProperty[^\\n]*\\n(?:\\s*@\\w+[^\\n]*\\n)*\\s*public\\s+[\\w<>,\\[\\]. ]+?\\s+(\\w+)\\s*[=;]")
                .matcher(source);
        while (f.find()) {
            unannotated.remove(f.group(1));
        }
        unannotated.removeAll(SERVER_ONLY_BY_DESIGN.keySet());

        assertTrue("these fields are loaded from the config file and carry no @ConfigProperty, so "
                + "the copy constructor drops them and they revert to their class default in every "
                + "copy: " + unannotated, unannotated.isEmpty());
    }

    /**
     * Fields deliberately outside the reflective machinery. Every entry needs a reason that is
     * also written at the declaration; "it fails otherwise" is not one.
     *
     * <p>A constant: an unmodifiable map of strings, built once by {@link #serverOnlyByDesign()}.</p>
     */
    private static final java.util.Map<String, String> SERVER_ONLY_BY_DESIGN = serverOnlyByDesign();

    private static java.util.Map<String, String> serverOnlyByDesign() {
        java.util.Map<String, String> fields = new java.util.LinkedHashMap<String, String>();
        String reason = "movable-ship space subsystem — server-authoritative, loaded in "
                + "loadPreInit, deliberately never network-synced (stated at the declaration)";
        for (String name : new String[]{"enableSpaceSubsystem", "spaceCellPoolSize",
                "spaceCellGcPolicy", "spaceCellMaxAgeTicks", "spaceMaxStoredCells",
                "spaceHomeSystemCoord", "spaceTransitOfflineProgress"}) {
            fields.put(name, reason);
        }
        return java.util.Collections.unmodifiableMap(fields);
    }

    // ---- the config sync wire format (api-public/config INV-API-01, -02, -05) -------------------
    //
    // What these do NOT see: the packet that carries the buffer, the client's adoption of what it read
    // (a server view in a booted pair), and the disk load. They see the writer and the reader of one
    // configuration object, entered the way the sync packet enters them.

    /**
     * INV-API-01: only the fields declared {@code needsSync} cross the wire, in name order, and the
     * reader takes each one the writer sent. The wire is walked by this class's own reading of the
     * format (a key, then the value's width), not by the production reader, so a writer that sends a
     * field it should not is seen whether or not the reader would notice.
     */
    @Test
    @Pins("INV-API-01")
    @RedWitness(verdict = "only the synced fields, in name order",
            member = "StellurgyConfiguration#writeConfigToNetwork",
            at = "field.isAnnotationPresent(ConfigProperty.class) && field.getAnnotation(ConfigProperty.class).needsSync()",
            replacedBy = "field.isAnnotationPresent(ConfigProperty.class)",
            fails = "INV-API-01: the wire carries",
            on = "2026-10-21")
    @RedWitness(verdict = "the reader takes every synced value",
            member = "StellurgyConfiguration#readConfigFromNetwork",
            at = "fieldList.sort(Comparator.comparing(Field::getName));",
            replacedBy = "",
            fails = "INV-API-01: synced field",
            on = "2026-10-21")
    public void onlyTheSyncedFieldsCrossTheWireAndTheReaderTakesEachOne() throws Exception {
        List<Field> synced = declaredSynced();
        requireArranged("the configuration declares no synced field, so there is no wire to judge",
                !synced.isEmpty());
        StellurgyConfiguration sent = perturbed();
        PacketBuffer wire = new PacketBuffer(Unpooled.buffer());
        sent.writeConfigToNetwork(wire);

        List<String> carried = namesOnTheWire(wire);

        List<String> expected = new ArrayList<>();
        for (Field field : synced) expected.add(field.getName());
        assertEquals("INV-API-01: the wire must carry exactly the needsSync fields, in name order",
                expected, carried);

        wire.readerIndex(0);
        StellurgyConfiguration received = new StellurgyConfiguration();
        received.readConfigFromNetwork(wire);
        for (Field field : synced) {
            assertEquals("INV-API-01: synced field '" + field.getName() + "' did not arrive with the value sent",
                    field.get(sent), field.get(received));
        }
    }

    /**
     * INV-API-02: a synced field's wire key is its NAME's {@code String.hashCode()}. The expected key is
     * computed here from the declared names; the keys are read positionally off the wire, each value
     * skipped by its declared type, so a key minted any other way is caught at the field it belongs to.
     */
    @Test
    @Pins("INV-API-02")
    @RedWitness(member = "StellurgyConfiguration#writeConfigToNetwork",
            at = "int hash = field.getName().hashCode();",
            replacedBy = "int hash = field.getName().hashCode() + 1;",
            fails = "INV-API-02: wire key #0",
            on = "2026-10-21")
    public void aSyncedFieldsWireKeyIsItsNamesHashCode() throws Exception {
        List<Field> synced = declaredSynced();
        requireArranged("the configuration declares no synced field, so there is no key to judge",
                !synced.isEmpty());
        PacketBuffer wire = new PacketBuffer(Unpooled.buffer());
        perturbed().writeConfigToNetwork(wire);

        for (int i = 0; i < synced.size(); i++) {
            Field field = synced.get(i);
            int key = wire.readInt();
            assertEquals("INV-API-02: wire key #" + i + " is not the name hash of '" + field.getName() + "'",
                    field.getName().hashCode(), key);
            skipValue(wire, field);
        }
    }

    /**
     * INV-API-05: a key that disagrees stops the read there. Fields before it carry what was sent;
     * the field whose key disagreed, and every field after it, keep what the receiving configuration
     * already held. The mismatch is planted in the MIDDLE of a real writer's stream, with the value
     * behind it left aligned, so a reader that ran on would read that value correctly and assign it.
     *
     * <p>Not pinned: the clause's remark that the trailing sentinel is left unread. That is a
     * description of the buffer after the refusal, not something the refusal decides.</p>
     */
    @Test
    @Pins("INV-API-05")
    @RedWitness(verdict = "nothing at or after the mismatch is assigned",
            member = "StellurgyConfiguration#readConfigFromNetwork",
            at = "return this; //Bail",
            replacedBy = "{}",
            fails = "INV-API-05: field",
            on = "2026-10-21")
    @RedWitness(verdict = "the fields before the mismatch are read",
            member = "StellurgyConfiguration#readConfigFromNetwork",
            at = "field.set(this, data);",
            replacedBy = "",
            fails = "INV-API-05: the fields before the mismatch",
            on = "2026-10-21")
    public void aKeyThatDisagreesStopsTheReadAtThatField() throws Exception {
        List<Field> synced = declaredSynced();
        requireArranged("a mismatch in the middle needs at least three synced fields, the configuration declares "
                + synced.size(), synced.size() >= 3);
        StellurgyConfiguration sent = perturbed();
        PacketBuffer wire = new PacketBuffer(Unpooled.buffer());
        sent.writeConfigToNetwork(wire);

        int broken = synced.size() / 2;
        int keyOffset = -1;
        for (int i = 0; i <= broken; i++) {
            keyOffset = wire.readerIndex();
            wire.readInt();
            skipValue(wire, synced.get(i));
        }
        wire.setInt(keyOffset, wire.getInt(keyOffset) + 1);
        wire.readerIndex(0);

        StellurgyConfiguration untouched = new StellurgyConfiguration();
        StellurgyConfiguration received = new StellurgyConfiguration();
        received.readConfigFromNetwork(wire);

        for (int i = 0; i < broken; i++) {
            Field field = synced.get(i);
            assertEquals("INV-API-05: the fields before the mismatch must be read; '" + field.getName()
                    + "' was not", field.get(sent), field.get(received));
        }
        for (int i = broken; i < synced.size(); i++) {
            Field field = synced.get(i);
            assertEquals("INV-API-05: field '" + field.getName() + "' was assigned from a stream whose key "
                    + "had already disagreed at '" + synced.get(broken).getName() + "'",
                    field.get(untouched), field.get(received));
        }
    }

    /** The fields the configuration DECLARES synced, in the order the clause fixes: by name. */
    private static List<Field> declaredSynced() {
        List<Field> synced = new ArrayList<>();
        for (Field field : StellurgyConfiguration.class.getDeclaredFields()) {
            ConfigProperty property = field.getAnnotation(ConfigProperty.class);
            if (property != null && property.needsSync() && !Modifier.isStatic(field.getModifiers())) {
                field.setAccessible(true);
                synced.add(field);
            }
        }
        synced.sort(Comparator.comparing(Field::getName));
        return synced;
    }

    /**
     * A configuration in which every {@code @ConfigProperty} field of a scalar type holds a value its
     * class default does not, so a value that did not cross reads differently from one that did.
     */
    private static StellurgyConfiguration perturbed() throws IllegalAccessException {
        StellurgyConfiguration config = new StellurgyConfiguration();
        int step = 0;
        for (Field field : StellurgyConfiguration.class.getDeclaredFields()) {
            if (field.getAnnotation(ConfigProperty.class) == null || Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            field.setAccessible(true);
            step++;
            Class<?> type = field.getType();
            if (type == int.class) field.setInt(config, field.getInt(config) + 100 + step);
            else if (type == long.class) field.setLong(config, field.getLong(config) + 100 + step);
            else if (type == double.class) field.setDouble(config, field.getDouble(config) + 0.5 + step);
            else if (type == float.class) field.setFloat(config, field.getFloat(config) + 0.25f + step);
            else if (type == boolean.class) field.setBoolean(config, !field.getBoolean(config));
            else if (type == String.class) field.set(config, field.get(config) + "~" + step);
        }
        return config;
    }

    /**
     * The field names a wire carries, in order, read by the format alone: an int key, then the value.
     * A key is resolved against EVERY {@code @ConfigProperty} field, so a field that should not be on
     * the wire is named as soon as its key is met, before its width is needed. Stops at the trailer
     * (one sentinel byte and one sentinel long).
     */
    private static List<String> namesOnTheWire(PacketBuffer wire) {
        List<String> names = new ArrayList<>();
        while (wire.readableBytes() > Byte.BYTES + Long.BYTES) {
            int key = wire.readInt();
            Field field = annotatedFieldWithKey(key);
            assertNotNull("INV-API-01: the wire carries key " + key + ", which names no configuration field", field);
            assertTrue("INV-API-01: the wire carries '" + field.getName() + "', which is not declared needsSync",
                    field.getAnnotation(ConfigProperty.class).needsSync());
            names.add(field.getName());
            skipValue(wire, field);
        }
        return names;
    }

    private static Field annotatedFieldWithKey(int key) {
        for (Field field : StellurgyConfiguration.class.getDeclaredFields()) {
            if (field.getAnnotation(ConfigProperty.class) != null && field.getName().hashCode() == key) {
                return field;
            }
        }
        return null;
    }

    /** Skips one value of {@code field}'s declared type, by the width the wire format gives that type. */
    private static void skipValue(PacketBuffer wire, Field field) {
        Class<?> type = field.getType();
        if (type == int.class || type == float.class) wire.skipBytes(Integer.BYTES);
        else if (type == long.class || type == double.class) wire.skipBytes(Long.BYTES);
        else if (type == boolean.class) wire.skipBytes(1);
        else if (type == String.class) wire.readString(Short.MAX_VALUE);
        else requireArranged("synced field '" + field.getName() + "' is a " + type.getName()
                    + ", a type this walk of the wire has no width for", false);
    }
}
