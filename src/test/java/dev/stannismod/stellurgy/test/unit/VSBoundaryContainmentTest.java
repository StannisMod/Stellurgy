package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Pins the physics-substrate boundary: the physics engine is a SWAPPABLE substrate that Stellurgy reaches
 * only through its own port, so {@code org.valkyrienskies} types must stay confined to the port
 * package and the mixins that weave into the engine — never leak into Stellurgy business logic (space,
 * crew, tiles, events, GUI).
 *
 * <p>Why a test rather than discipline: a stray engine import compiles perfectly and produces no
 * warning, so the violation is SILENT. It is also the invariant that decides how expensive a future
 * engine-version migration is — every business-logic file that names an engine type is a file that
 * migration would have to touch.</p>
 *
 * <p>This is an architectural contract, not an impl detail: it is asserted by ROLE (which packages
 * may name engine types), not by a hardcoded file list, so renaming or splitting a port class is
 * free while a new importer in business code fails.</p>
 *
 * <p>Anchors (C11): PORT-1, PORT-3, PORT-8 and PORT-10, all read off the compiled classes' constant
 * pools. <b>What the class-file laws do not see</b>: a type reached only by reflection or by a
 * string handed to a class loader names nothing in a constant pool; and a class compiled into some other
 * root than the Stellurgy package directories the loader lists is outside the scan.</p>
 */
public class VSBoundaryContainmentTest {

    private static final String PKG = "dev/stannismod/stellurgy/";

    /**
     * C11 PORT-1: only the four roles reference a substrate type — no other Stellurgy main class names
     * one in its constant pool, whether its source imported the type, spelled it out in full, or reached
     * it through a field or a method whose signature carries it.
     *
     * <p>This test fails if production breaks the contract that business logic reaches the substrate
     * only through the port: a class outside the port package, the mixins, the mod entry point and the
     * force-controller tile that references an {@code org.valkyrienskies} or {@code valkyrienwarfare}
     * type is such a reach.</p>
     *
     * <p>The positive half on the same instrument: the bridge is found referencing substrate types, so a
     * scan that cannot see a reference would fail here first.</p>
     */
    @Pins("PORT-1")
    @RedWitness(member = "SpaceStationObject#getFuelAmount", at = "return fuelAmount;",
            replacedBy = "java.util.Objects.requireNonNull(org.valkyrienskies.mod.common.ships.ShipData.class);"
                    + " return fuelAmount;",
            fails = "PORT-1: a class outside the four roles references a substrate type", on = "2026-10-21")
    @Test
    public void physicsEngineTypesStayConfinedToThePortAndMixins() throws IOException {
        Map<String, ClassFile> main = mainClasses();
        Map<String, Set<String>> referencing = new TreeMap<>();
        for (Map.Entry<String, ClassFile> e : main.entrySet()) {
            if (!e.getValue().substrateRefs.isEmpty()) {
                referencing.put(e.getKey(), e.getValue().substrateRefs);
            }
        }
        requireArranged("the scan does not see the bridge reference a substrate type, so it cannot be"
                        + " trusted to see any other class do so; classes seen referencing one: " + referencing.keySet(),
                referencing.containsKey(BRIDGE));

        Map<String, Set<String>> offenders = new TreeMap<>();
        for (Map.Entry<String, Set<String>> e : referencing.entrySet()) {
            if (!mayNameEngineTypes(e.getKey())) {
                offenders.put(e.getKey(), e.getValue());
            }
        }
        assertTrue("PORT-1: a class outside the four roles references a substrate type — add the operation"
                        + " to the port instead of reaching for a substrate type there: " + offenders,
                offenders.isEmpty());
    }

    /**
     * C11 PORT-3: the facade carries no substrate type — {@code VSIntegration}, and any class nested in
     * it, references none in its constant pool, not even through the return type of a bridge member it
     * calls.
     *
     * <p>This test fails if production breaks the contract that the Stellurgy-facing API of the port is
     * free of substrate types: any substrate reference in the facade's compiled classes is one.</p>
     *
     * <p>The positive half on the same instrument: the bridge is found referencing substrate types.</p>
     */
    @Pins("PORT-3")
    @RedWitness(member = "VSIntegration#isShipRegistered", at = "VSBridge.isShipRegistered(world, shipUuid)",
            replacedBy = "(world != null && shipUuid != null && VSBridge.shipDataByUuid(world, shipUuid) != null)",
            fails = "PORT-3: the facade references a substrate type", on = "2026-10-21")
    @Test
    public void theFacadeReferencesNoSubstrateType() throws IOException {
        Map<String, ClassFile> main = mainClasses();
        requireArranged("the scan does not see the bridge reference a substrate type, so it cannot be"
                        + " trusted to see the facade do so",
                main.containsKey(BRIDGE) && !main.get(BRIDGE).substrateRefs.isEmpty());
        requireArranged("the facade is among the classes read", main.containsKey(FACADE));

        Map<String, Set<String>> facade = new TreeMap<>();
        for (Map.Entry<String, ClassFile> e : main.entrySet()) {
            if (outerClassOf(e.getKey()).equals(FACADE) && !e.getValue().substrateRefs.isEmpty()) {
                facade.put(e.getKey(), e.getValue().substrateRefs);
            }
        }
        assertTrue("PORT-3: the facade references a substrate type: " + facade, facade.isEmpty());
    }

    /**
     * The four roles C11 PORT-1 lets reference substrate types, by internal class name: the port package,
     * the mixins that weave into substrate internals, the mod entry point that registers the integration,
     * and the ONE tile the substrate calls back into (below). A nested or anonymous class belongs to the
     * role of the class it is written in.
     */
    private static boolean mayNameEngineTypes(String internalName) {
        String outer = outerClassOf(internalName);
        return internalName.startsWith(PKG + "integration/vs/")
                || internalName.startsWith(PKG + "mixin/")
                || outer.equals(PKG + "Stellurgy")
                || outer.equals(FORCE_CONTROLLER_TILE);
    }

    /** The top-level class a compiled class is written in: its internal name up to the first {@code $}. */
    private static String outerClassOf(String internalName) {
        int nested = internalName.indexOf('$');
        return nested < 0 ? internalName : internalName.substring(0, nested);
    }

    /**
     * The flight computer, which implements the engine's force-controller interface itself.
     *
     * <p><b>Why this one file is exempt, and why no wrapper can take its place.</b> The engine
     * discovers a ship's force controllers by testing the TILE it is handed:
     * {@code if (tileentity instanceof IPhysicsBlockController)}, in {@code PhysicsObject}'s
     * set-tile-entity path. It never sees anything else, so a port-side controller object holding a
     * reference to this tile would simply never be collected. Implementing the interface on the tile
     * is not a shortcut around the port — it is the only shape the callback has.</p>
     *
     * <p><b>This exemption did not add the coupling; it made it visible.</b> Until 2026-08-17 the
     * interface was welded onto this same class by a mixin over a class this mod compiles itself, so
     * the file-level scan below counted four importers instead of five while the runtime coupling was
     * exactly what it is now. Retiring that mixin removed indirection, not a boundary.</p>
     *
     * <p>Named as ONE file rather than opening the whole {@code tile/} package: a second tile that
     * wants an engine type is a design question, and it should fail here so somebody asks it.</p>
     */
    private static final String FORCE_CONTROLLER_TILE =
            PKG + "tile/TileAdvancedFlightComputer";

    // ---- the port's laws read off the COMPILED classes ------------------------------------------
    //
    // The two laws below are read from bytecode, not from source text, for two reasons. A class
    // NAMES another type in its constant pool whether the source imported it or spelled it out in
    // full, so a fully-qualified name cannot slip past. And the build's replay of a red witness
    // compiles the broken file into a scratch directory loaded FIRST and never writes the source
    // tree, so only a test that reads classes through its own class loader can see the break.

    /** The internal-name prefix of every substrate type. */
    private static final String ENGINE_INTERNAL = "org/valkyrienskies/";

    /** The internal-name prefix of the substrate's API module ({@code libs/valkyrienskies-api-*.jar}). */
    private static final String ENGINE_API_INTERNAL = "valkyrienwarfare/";

    /** The facade, as an internal name. */
    private static final String FACADE = PKG + "integration/vs/VSIntegration";

    /** The bridge, as an internal name. */
    private static final String BRIDGE = PKG + "integration/vs/VSBridge";

    /** The probe command's package: the one caller C11 PORT-8 admits for the probe family. */
    private static final String PROBE_PACKAGE = PKG + "command/test/";

    /** The substrate's inertia record, whose setters C11 PORT-10 reserves to one writer. */
    private static final String INERTIA_RECORD =
            ENGINE_INTERNAL + "mod/common/ships/physics_data/ShipInertiaData";

    /** The one boundary writer C11 PORT-10 names. */
    private static final String INERTIA_WRITER = PKG + "integration/vs/ShipInertiaWriter";

    /**
     * C11 PORT-8: the id-keyed command and state-read family is a PROBE surface — no production
     * code calls it, through the facade or the bridge.
     *
     * <p>This test fails if production breaks the contract that the probe family has zero production
     * callers: a class outside the probe command's package that references one of the five, on
     * {@code VSIntegration} or {@code VSBridge}, is such a caller. The facade's own one-line forwarding
     * to the bridge member of the same name is the surface itself, not a caller of it.</p>
     *
     * <p>The positive half on the same instrument: the probe command calls every one of the five, so a
     * scan that cannot see a call would fail here first.</p>
     */
    @Pins("PORT-8")
    @RedWitness(member = "ShipMassTrigger#backgroundRound",
            at = "ShipData ship = VSBridge.shipDataByUuid(world, shipUuid);",
            replacedBy = "VSBridge.shipStateById(world, String.valueOf(shipUuid));"
                    + " ShipData ship = VSBridge.shipDataByUuid(world, shipUuid);",
            fails = "PORT-8: production code calls the probe family", on = "2026-10-21")
    @Test
    public void theProbeFamilyHasNoProductionCaller() throws IOException {
        Map<String, ClassFile> main = mainClasses();
        Set<String> family = probeFamily();

        Map<String, Set<String>> probeCalls = new TreeMap<>();
        Map<String, Set<String>> productionCalls = new TreeMap<>();
        for (Map.Entry<String, ClassFile> e : main.entrySet()) {
            String caller = e.getKey();
            for (String ref : e.getValue().memberRefs) {
                String owner = ref.substring(0, ref.indexOf('#'));
                String name = ref.substring(ref.indexOf('#') + 1);
                if (!family.contains(name) || !(owner.equals(FACADE) || owner.equals(BRIDGE))) {
                    continue;
                }
                if (caller.equals(FACADE) && owner.equals(BRIDGE)) {
                    continue; // the facade forwarding to the bridge member it exposes
                }
                Map<String, Set<String>> into = caller.startsWith(PROBE_PACKAGE) ? probeCalls : productionCalls;
                into.computeIfAbsent(caller, k -> new TreeSet<>()).add(ref);
            }
        }
        Set<String> probeReached = new TreeSet<>();
        for (Set<String> refs : probeCalls.values()) {
            for (String ref : refs) {
                probeReached.add(ref.substring(ref.indexOf('#') + 1));
            }
        }
        requireArranged("the scan does not see the probe command call every member of the family, so it"
                        + " cannot be trusted to see a production call either; it saw " + probeCalls,
                family.equals(probeReached));

        assertTrue("PORT-8: production code calls the probe family, which is id-keyed command and state"
                        + " access meant for the test probe only: " + productionCalls,
                productionCalls.isEmpty());
    }

    /**
     * The id-keyed command and state-read family C11 PORT-8 names, by member name — an input of the
     * experiment, copied from the clause. A fresh set per call.
     */
    private static Set<String> probeFamily() {
        return new TreeSet<>(Arrays.asList(
                "pushShipById", "spinShipById", "shipStateById", "shipAngularVelocityById", "enableShipPhysicsById"));
    }

    /**
     * C11 PORT-10: Stellurgy's mass frame reaches the substrate's physics record only through the one
     * boundary writer.
     *
     * <p>This test fails if production breaks the contract that no second writer — a second mass
     * accumulator, a shortcut beside the boundary — sets the substrate's inertia record: any Stellurgy
     * class other than {@code ShipInertiaWriter} that references a setter of {@code ShipInertiaData}
     * is one.</p>
     *
     * <p>The positive half on the same instrument: the writer itself is found setting the record, so a
     * scan that cannot see a setter call would fail here first.</p>
     */
    @Pins("PORT-10")
    @RedWitness(member = "ShipMassTrigger#recompute",
            at = "ShipInertiaWriter.applyTo(record, authority, String.valueOf(event.shipUuid));",
            replacedBy = "record.setGameTickMass(authority.getTotalMass());",
            fails = "PORT-10: a class other than the boundary writer sets the physics inertia record",
            on = "2026-10-21")
    @Test
    public void onlyTheBoundaryWriterSetsThePhysicsInertiaRecord() throws IOException {
        Map<String, ClassFile> main = mainClasses();
        Map<String, Set<String>> writers = new TreeMap<>();
        for (Map.Entry<String, ClassFile> e : main.entrySet()) {
            for (String ref : e.getValue().memberRefs) {
                if (ref.startsWith(INERTIA_RECORD + "#set")) {
                    writers.computeIfAbsent(e.getKey(), k -> new TreeSet<>()).add(ref);
                }
            }
        }
        requireArranged("the scan does not see ShipInertiaWriter set the record it exists to set, so it"
                        + " cannot be trusted to see another writer; writers seen: " + writers,
                writers.containsKey(INERTIA_WRITER));

        writers.remove(INERTIA_WRITER);
        assertTrue("PORT-10: a class other than the boundary writer sets the physics inertia record: "
                + writers, writers.isEmpty());
    }

    /**
     * Every compiled Stellurgy main class, keyed by internal name, each read through THIS class's own
     * loader — so a class the loader finds first (the replay's scratch copy of a broken file) is the
     * one read. Roots are found by asking the loader for the Stellurgy package directory; the test
     * classes' own root contributes only {@code test/} classes, which are excluded.
     */
    private static Map<String, ClassFile> mainClasses() throws IOException {
        ClassLoader loader = VSBoundaryContainmentTest.class.getClassLoader();
        Set<String> names = new TreeSet<>();
        Enumeration<URL> roots = loader.getResources(PKG);
        int dirs = 0;
        while (roots.hasMoreElements()) {
            URL root = roots.nextElement();
            if (!"file".equals(root.getProtocol())) {
                throw new AssertionError("a class root that is not a directory (" + root + "); the"
                        + " scan reads only directories and would be blind to it");
            }
            Path dir;
            try {
                dir = Paths.get(root.toURI());
            } catch (java.net.URISyntaxException e) {
                throw new AssertionError("an unreadable class root " + root, e);
            }
            Path base = dir;
            for (int i = 0; i < PKG.split("/").length; i++) {
                base = base.getParent();
            }
            dirs++;
            final Path rootDir = base;
            try (Stream<Path> walk = Files.walk(dir)) {
                walk.filter(Files::isRegularFile)
                        .map(p -> rootDir.relativize(p).toString().replace('\\', '/'))
                        .filter(n -> n.endsWith(".class") && !n.startsWith(PKG + "test/"))
                        .forEach(n -> names.add(n.substring(0, n.length() - ".class".length())));
            }
        }
        requireArranged("the loader names no directory holding " + PKG + "; the scan is blind", dirs > 0);
        Map<String, ClassFile> out = new TreeMap<>();
        for (String name : names) {
            try (InputStream in = loader.getResourceAsStream(name + ".class")) {
                if (in == null) {
                    throw new AssertionError("listed but not loadable: " + name);
                }
                out.put(name, ClassFile.read(in));
            }
        }
        return out;
    }

    /**
     * The part of a class file's constant pool these laws read: the members it references, and the
     * substrate types it names.
     */
    private static final class ClassFile {
        /** Every field and method reference, as {@code owner#name}. */
        final Set<String> memberRefs = new TreeSet<>();

        /**
         * Every constant-pool name that carries a substrate type — a class entry, a field or method
         * descriptor, a generic signature, an annotation's type. A string literal is not a reference to a
         * type (a name handed to a class loader is outside these laws), so an entry that only a string
         * constant points at is not read.
         */
        final Set<String> substrateRefs = new TreeSet<>();

        static ClassFile read(InputStream raw) throws IOException {
            DataInputStream in = new DataInputStream(new BufferedInputStream(raw));
            if (in.readInt() != 0xCAFEBABE) {
                throw new AssertionError("not a class file");
            }
            in.readUnsignedShort();
            in.readUnsignedShort();
            int count = in.readUnsignedShort();
            String[] utf = new String[count];
            int[] classIndex = new int[count];
            int[][] pair = new int[count][];
            int[] tags = new int[count];
            for (int i = 1; i < count; i++) {
                int tag = in.readUnsignedByte();
                tags[i] = tag;
                switch (tag) {
                    case 1:
                        utf[i] = in.readUTF();
                        break;
                    case 3:
                    case 4:
                        in.readInt();
                        break;
                    case 5:
                    case 6:
                        in.readLong();
                        i++;
                        break;
                    case 7:
                    case 8:
                    case 16:
                    case 19:
                    case 20:
                        classIndex[i] = in.readUnsignedShort();
                        break;
                    case 9:
                    case 10:
                    case 11:
                    case 12:
                    case 17:
                    case 18:
                        pair[i] = new int[]{in.readUnsignedShort(), in.readUnsignedShort()};
                        break;
                    case 15:
                        in.readUnsignedByte();
                        in.readUnsignedShort();
                        break;
                    default:
                        throw new AssertionError("unknown constant-pool tag " + tag + " at " + i);
                }
            }
            ClassFile cf = new ClassFile();
            Set<Integer> literalOnly = new TreeSet<>();
            for (int i = 1; i < count; i++) {
                if (tags[i] == 8) {
                    literalOnly.add(classIndex[i]);
                }
            }
            for (int i = 1; i < count; i++) {
                if (tags[i] == 1 && !literalOnly.contains(i)
                        && (utf[i].contains(ENGINE_INTERNAL) || utf[i].contains(ENGINE_API_INTERNAL))) {
                    cf.substrateRefs.add(utf[i]);
                }
            }
            for (int i = 1; i < count; i++) {
                if (tags[i] == 9 || tags[i] == 10 || tags[i] == 11) {
                    String owner = utf[classIndex[pair[i][0]]];
                    String name = utf[pair[pair[i][1]][0]];
                    cf.memberRefs.add(owner + "#" + name);
                }
            }
            return cf;
        }
    }
}
