package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import dev.stannismod.stellurgy.test.contract.WitnessReplay;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Decisions of the manual witness replayer. Member lookup: which member a red-witness record names over a
 * source tree -- one member or a refusal, never a pick ({@link WitnessReplay#locate} on a written tree).
 * Changed-record selection: the wave base and the member/at-span change and record-selection decisions
 * ({@link WitnessReplay#memberSpanChange}, {@link WitnessReplay#recordTouched} and
 * {@link WitnessReplay#waveBaseRef}), called as pure functions without replaying.
 */
public class WitnessReplayTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private Path tree(String... pathsAndSources) throws IOException {
        Path root = folder.getRoot().toPath();
        for (int i = 0; i < pathsAndSources.length; i += 2) {
            Path file = root.resolve("src/main/java/x").resolve(pathsAndSources[i]);
            Files.createDirectories(file.getParent());
            Files.write(file, pathsAndSources[i + 1].getBytes(StandardCharsets.UTF_8));
        }
        return root;
    }

    /** A constant: a String is immutable -- the synthetic source with overloads the resolver is asked about. */
    private static final String PHYSICS = String.join("\n",
            "package x;",
            "public class Physics {",
            "    public static double step(double v) {",
            "        return step(v, true);",
            "    }",
            "    public static double step(final double v, boolean canThrust) {",
            "        double out = canThrust ? v * 2 : v;",
            "        return out;",
            "    }",
            "    static void each(java.util.List<String> names, int... more) {",
            "        names.clear();",
            "    }",
            "}");

    /** Pins INV-TST-11 (an overloaded name with no parameter list is refused, listing the overloads). */
    @Pins("INV-TST-11")
    @RedWitness(verdict = "refused", member = "MemberAddress#resolve", at = "if (methods.size() > 1) {",
            replacedBy = "if (Boolean.FALSE) {",
            fails = "a record naming an overloaded method by its bare name was not refused", on = "2026-10-20")
    @RedWitness(verdict = "names each overload", member = "MemberAddress#resolve",
            at = "\" is overloaded: \" + signatures(methods)", replacedBy = "\" is overloaded: \"",
            fails = "the refusal does not name each overload by its parameter types", on = "2026-10-20")
    @RedWitness(verdict = "a method declared once", member = "MemberAddress#resolve",
            at = "return methods.get(0).address(owner);", replacedBy = "return refuse(\"none\");",
            fails = "a method declared once did not locate by its bare name", on = "2026-10-20")
    @Test
    public void anOverloadedNameWithoutParametersIsRefusedNamingEachOverload() throws IOException {
        Path root = tree("Physics.java", PHYSICS);
        // The fragment occurs once, in the FIRST overload: a judge that took the first declaration would locate it.
        String verdict = WitnessReplay.locate(root, "Physics#step", "return step(v, true);");
        assertTrue("a record naming an overloaded method by its bare name was not refused: " + verdict,
                verdict != null && verdict.startsWith("REFUSED"));
        assertTrue("the refusal does not name each overload by its parameter types: " + verdict,
                verdict.contains("step(double)") && verdict.contains("step(double,boolean)"));
        // Positive control on the same judge: a name declared once needs no parameter list.
        assertNull("a method declared once did not locate by its bare name",
                WitnessReplay.locate(root, "Physics#each", "names.clear();"));
    }

    /** Pins INV-TST-12 (a parameter list names exactly the overload it matches, and its fragment is looked for there alone). */
    @Pins("INV-TST-12")
    @RedWitness(verdict = "the named overload", member = "MemberAddress#resolve",
            at = "if (m.params.equals(params)) {", replacedBy = "if (Boolean.TRUE) {",
            fails = "the record naming step(double,boolean) did not locate in that overload", on = "2026-10-20")
    @RedWitness(verdict = "that overload alone", member = "MemberAddress.Method#address",
            at = "new MemberAddress(bodyOpen + 1, bodyClose, null)", replacedBy = "new MemberAddress(0, bodyClose, null)",
            fails = "a fragment of the OTHER overload located in the one the record names", on = "2026-10-20")
    @RedWitness(verdict = "generic and varargs", member = "MemberAddress#normalisedType",
            at = ".replace(\"...\", \" [] \")", replacedBy = ".replace(\"...\", \" ... \")",
            fails = "a parameter list with a generic type and varargs did not name its overload", on = "2026-10-20")
    @RedWitness(verdict = "no overload matches", member = "MemberAddress#resolve",
            at = "\"; declared: \" + signatures(methods)", replacedBy = "\"\"",
            fails = "a parameter list matching no overload was not refused naming the declared ones", on = "2026-10-20")
    @Test
    public void aParameterListNamesThatOverloadAlone() throws IOException {
        Path root = tree("Physics.java", PHYSICS);
        assertNull("the record naming step(double,boolean) did not locate in that overload",
                WitnessReplay.locate(root, "Physics#step(double,boolean)", "canThrust ? v * 2 : v"));
        String other = WitnessReplay.locate(root, "Physics#step(double,boolean)", "return step(v, true);");
        assertTrue("a fragment of the OTHER overload located in the one the record names: " + other,
                other != null && other.startsWith("MISSING"));
        // Generic arguments are dropped and varargs are written as arrays.
        assertNull("a parameter list with a generic type and varargs did not name its overload",
                WitnessReplay.locate(root, "Physics#each(List,int[])", "names.clear();"));
        String none = WitnessReplay.locate(root, "Physics#step(int)", "return out;");
        assertTrue("a parameter list matching no overload was not refused naming the declared ones: " + none,
                none != null && none.contains("step(double,boolean)"));
    }

    /** A constant: a String is immutable -- the synthetic source with nested types the resolver is asked about. */
    private static final String NETWORK = String.join("\n",
            "package x;",
            "public class Network {",
            "    static final class WorldState {",
            "        void solve() {",
            "            int world = 1;",
            "        }",
            "    }",
            "    static final class ComponentTopology {",
            "        void solve() {",
            "            int topology = 2;",
            "        }",
            "    }",
            "    enum Mode {",
            "        ON {",
            "            boolean active() { return true; }",
            "        },",
            "        OFF {",
            "            boolean active() { return true; }",
            "        };",
            "        boolean active() { return false; }",
            "    }",
            "    void tick() {",
            "        if (solve(1)) {",
            "            int call = 3;",
            "        }",
            "    }",
            "    boolean solve(int n) {",
            "        return n > 0;",
            "    }",
            "}");

    /** Pins INV-TST-13 (a member belongs to the innermost named type around it). */
    @Pins("INV-TST-13")
    @RedWitness(verdict = "by its own name", member = "MemberAddress.Source#methods",
            at = "m.region(owner.open + 1, owner.close);", replacedBy = "m.region(owner.open + 1, owner.open + 1);",
            fails = "a nested type's method did not locate by the nested type's own name", on = "2026-10-20")
    @RedWitness(verdict = "not the first of its name", member = "MemberAddress.Method#address",
            at = "new MemberAddress(bodyOpen + 1, bodyClose, null)", replacedBy = "new MemberAddress(0, bodyClose, null)",
            fails = "the first same-named method in the file, in another nested type, was taken", on = "2026-10-20")
    @RedWitness(verdict = "through an Outer.Inner chain", member = "MemberAddress.Decl#chainEndsWith",
            at = "d = d.parent;", replacedBy = "",
            fails = "a nested type's method did not locate through an Outer.Inner chain", on = "2026-10-20")
    @RedWitness(verdict = "the outer type's own", member = "MemberAddress.Source#memberLevelOf",
            at = "return t == owner || (t != null && t.constant && t.parent == owner);", replacedBy = "return true;",
            fails = "the outer type's own solve(int) did not locate", on = "2026-10-20")
    @RedWitness(verdict = "through its constant", member = "MemberAddress.Source#Source",
            at = "constants.add(c);", replacedBy = "",
            fails = "an enum constant's method did not locate through its constant", on = "2026-10-20")
    @RedWitness(verdict = "a bare Enum#m", member = "MemberAddress.Source#memberLevelOf",
            at = "|| (t != null && t.constant && t.parent == owner)", replacedBy = "",
            fails = "a bare Enum#m was taken while its constants declare m too", on = "2026-10-20")
    @Test
    public void aMemberBelongsToTheInnermostNamedTypeAroundIt() throws IOException {
        Path root = tree("Network.java", NETWORK);
        assertNull("a nested type's method did not locate by the nested type's own name",
                WitnessReplay.locate(root, "ComponentTopology#solve", "int topology = 2;"));
        String first = WitnessReplay.locate(root, "ComponentTopology#solve", "int world = 1;");
        assertTrue("the first same-named method in the file, in another nested type, was taken: " + first,
                first != null && first.startsWith("MISSING"));
        assertNull("a nested type's method did not locate through an Outer.Inner chain",
                WitnessReplay.locate(root, "Network.WorldState#solve", "int world = 1;"));
        // The outer type declares solve(int) once; its nested types' solve() are not its members, and a call
        // `if (solve(1)) {` in tick() is no declaration.
        assertNull("the outer type's own solve(int) did not locate",
                WitnessReplay.locate(root, "Network#solve", "return n > 0;"));
        assertNull("an enum constant's method did not locate through its constant",
                WitnessReplay.locate(root, "Network.Mode.OFF#active", "return true;"));
        String bare = WitnessReplay.locate(root, "Mode#active", "return false;");
        assertTrue("a bare Enum#m was taken while its constants declare m too: " + bare,
                bare != null && bare.startsWith("REFUSED"));
    }

    private static String packet(String name) {
        return String.join("\n",
                "package x;",
                "public class " + name + " {",
                "    public static class Handler {",
                "        private static void apply(int v) {",
                "            int from" + name + " = v;",
                "        }",
                "    }",
                "}");
    }

    /** Pins INV-TST-13 (a nested type name declared in more than one file is refused, naming the files). */
    @Pins("INV-TST-13")
    @RedWitness(verdict = "refused", member = "WitnessReplay#typeFile", at = "if (pick.size() == 1) {",
            replacedBy = "if (!pick.isEmpty()) {",
            fails = "a nested type name declared in two files was not refused", on = "2026-10-20")
    @RedWitness(verdict = "names both files", member = "WitnessReplay#typeFile",
            at = "root.relativize(p).toString().replace('\\\\', '/')", replacedBy = "\"?\"",
            fails = "the refusal does not name both files", on = "2026-10-20")
    @RedWitness(verdict = "through its outer type", member = "WitnessReplay#typeFile",
            at = "String outer = type.split(\"\\\\.\")[0];", replacedBy = "String outer = type;",
            fails = "the nested type did not locate through its outer type", on = "2026-10-20")
    @Test
    public void aNestedTypeNameDeclaredInTwoFilesIsRefusedNamingThem() throws IOException {
        Path root = tree("PacketA.java", packet("PacketA"), "PacketB.java", packet("PacketB"));
        String verdict = WitnessReplay.locate(root, "Handler#apply", "int fromPacketA = v;");
        assertTrue("a nested type name declared in two files was not refused: " + verdict,
                verdict != null && verdict.startsWith("REFUSED"));
        assertTrue("the refusal does not name both files: " + verdict,
                verdict.contains("PacketA.java") && verdict.contains("PacketB.java"));
        assertNull("the nested type did not locate through its outer type",
                WitnessReplay.locate(root, "PacketB.Handler#apply", "int fromPacketB = v;"));
    }

    /** A constant: a String is immutable -- the synthetic source with a field the resolver is asked about. */
    private static final String RING = String.join("\n",
            "package x;",
            "public class Ring {",
            "    public static final long BASE = 512L;",
            "    /** Twice the base; a comment with a ; in it. */",
            "    public static final long RING = BASE * 2L;",
            "    static long around(long shell) {",
            "        long widest = RING;",
            "        long LOCAL = shell * 2L;",
            "        return Math.max(widest, LOCAL);",
            "    }",
            "}");

    /** Pins INV-TST-14 (a field is its declaration from its name through its `;`, and only a field of the class body). */
    @Pins("INV-TST-14")
    @RedWitness(verdict = "the field's declaration", member = "MemberAddress#resolve",
            at = "return new MemberAddress(fields.get(0)[0], fields.get(0)[1], null);",
            replacedBy = "return refuse(\"no field\");",
            fails = "a field's initializer did not locate in the field", on = "2026-10-20")
    @RedWitness(verdict = "through its semicolon", member = "MemberAddress.Source#fields",
            at = "int end = statementEnd(at);", replacedBy = "int end = owner.close;",
            fails = "a fragment of a method that reads the field located in the field", on = "2026-10-20")
    @RedWitness(verdict = "not a local", member = "MemberAddress.Source#fields",
            at = "if (!memberLevelOf(owner, at) || inConstants(at) || insideParens(at)) {",
            replacedBy = "if (inConstants(at) || insideParens(at)) {",
            fails = "a method's local variable was taken for a field", on = "2026-10-20")
    @Test
    public void aFieldIsItsDeclarationThroughItsSemicolon() throws IOException {
        Path root = tree("Ring.java", RING);
        assertNull("a field's initializer did not locate in the field",
                WitnessReplay.locate(root, "Ring#RING", "BASE * 2L"));
        String outside = WitnessReplay.locate(root, "Ring#RING", "long widest = RING;");
        assertTrue("a fragment of a method that reads the field located in the field: " + outside,
                outside != null && outside.startsWith("MISSING"));
        String local = WitnessReplay.locate(root, "Ring#LOCAL", "shell * 2L");
        assertTrue("a method's local variable was taken for a field: " + local,
                local != null && local.startsWith("MISSING"));
    }

    @Test
    @Pins("INV-TST-25")
    @Regions(of = "INV-TST-25", value = {"wave base separation"})
    @RedWitness(member = "WitnessReplay#waveBaseRef",
            note = "in waveBaseRef replaced the default branch's DEFAULT_WAVE_BASE with literal \"origin/1.12\"",
            fails = "wave base default must be origin/dev", on = "2026-12-25")
    public void aChangedReplayUsesItsOwnWaveBaseAndLeavesTheDebtBaselineAlone() throws Exception {
        // waveBaseRef is called, not its default constant inlined into this class by javac; field values are
        // read via reflection Field.get, which also reads the runtime value rather than an inlined literal.
        assertTrue("wave base default must be origin/dev",
                "origin/dev".equals(WitnessReplay.waveBaseRef(null)));
        assertTrue("a blank --base override must fall back to the default wave base origin/dev",
                "origin/dev".equals(WitnessReplay.waveBaseRef("  ")));
        assertTrue("an explicit --base override must be honoured",
                "feature/wave-7".equals(WitnessReplay.waveBaseRef(" feature/wave-7 ")));
        assertFalse("default wave base must differ from the debt baseline",
                "origin/1.12".equals(WitnessReplay.waveBaseRef(null)));
        boolean replayHasMergeTarget = false;
        try {
            WitnessReplay.class.getDeclaredField("MERGE_TARGET");
            replayHasMergeTarget = true;
        } catch (NoSuchFieldException expected) {
            replayHasMergeTarget = false;
        }
        assertFalse("replay must not carry the debt baseline's MERGE_TARGET field", replayHasMergeTarget);
        Field defaultBase = WitnessReplay.class.getDeclaredField("DEFAULT_WAVE_BASE");
        assertTrue("declared DEFAULT_WAVE_BASE field value must be origin/dev",
                "origin/dev".equals(defaultBase.get(null)));
        Class<?> bindingsCheck = Class.forName("dev.stannismod.stellurgy.test.contract.TestBindingsCheck");
        Field mergeTarget = bindingsCheck.getDeclaredField("MERGE_TARGET");
        mergeTarget.setAccessible(true);
        assertTrue("debt ratchet merge target must stay origin/1.12",
                "origin/1.12".equals(mergeTarget.get(null)));
    }

    @Test
    @Pins("INV-TST-25")
    @Regions(of = "INV-TST-25", value = {"member body precision"})
    @RedWitness(member = "WitnessReplay#memberSpanChange",
            note = "in memberSpanChange replaced boolean memberSame's span equality with literal false",
            fails = "an unchanged member must not be selected just because another member in its file changed",
            on = "2026-12-25")
    public void aMemberInAChangedFileMatchesOnlyWhenItsOwnSpanChanged() {
        String base = "public class Widget {\n"
                + "    int limit = 2;\n"
                + "    int target() {\n"
                + "        int value = 40;\n"
                + "        return value + limit;\n"
                + "    }\n"
                + "    int neighbour() {\n"
                + "        return 7;\n"
                + "    }\n"
                + "}\n";
        String neighbourEdited = base.replace("return 7;", "return 99;");
        WitnessReplay.SpanDecision unchanged = WitnessReplay.memberSpanChange(base, neighbourEdited,
                "Widget#target", "return value + limit;");
        assertFalse("an unchanged member must not be selected just because another member in its file changed",
                unchanged.changed);
        assertFalse("an unchanged member span in a changed file must not report a fallback", unchanged.fallback);

        String targetEdited = base.replace("int value = 40;", "int value = 41;");
        WitnessReplay.SpanDecision bodyChanged = WitnessReplay.memberSpanChange(base, targetEdited,
                "Widget#target", "return value + limit;");
        assertTrue("an edited member body must be selected without fallback",
                bodyChanged.changed && !bodyChanged.fallback);

        WitnessReplay.SpanDecision fieldUnchanged = WitnessReplay.memberSpanChange(base, targetEdited,
                "Widget#limit", null);
        assertFalse("a field declaration untouched by a method edit must not be selected", fieldUnchanged.changed);

        WitnessReplay.SpanDecision crlf = WitnessReplay.memberSpanChange(base, base.replace("\n", "\r\n"),
                "Widget#target", "return value + limit;");
        assertFalse("CRLF line endings alone must not count as a member span change", crlf.changed);

        String withAdded = base.substring(0, base.lastIndexOf('}'))
                + "    int added() {\n        return 11;\n    }\n}\n";
        WitnessReplay.SpanDecision added = WitnessReplay.memberSpanChange(base, withAdded,
                "Widget#added", null);
        assertTrue("a method added since base must be selected as changed without fallback",
                added.changed && !added.fallback);

        WitnessReplay.SpanDecision newFile = WitnessReplay.memberSpanChange(null, base,
                "Widget#target", "return value + limit;");
        assertTrue("a member in a file new since base must be selected without fallback",
                newFile.changed && !newFile.fallback);
    }

    @Test
    @Pins("INV-TST-25")
    @Regions(of = "INV-TST-25", value = {"at fragment span precision"})
    @RedWitness(member = "WitnessReplay#resourceSpanIn",
            note = "in resourceSpanIn replaced a .lang value span's line end with src.length() so a key's span"
                    + " swallowed later keys",
            fails = "an unrelated lang key line must not select this key's witness", on = "2026-12-25")
    public void anAtFragmentOrResourceKeyChangeIsMeasuredOnItsOwnSpan() {
        String base = "public class Probe {\n"
                + "    int read() {\n"
                + "        int limit = 10;\n"
                + "        return limit;\n"
                + "    }\n"
                + "}\n";
        String atEdited = base.replace("int limit = 10;", "int limit = 20;");
        WitnessReplay.SpanDecision atGone = WitnessReplay.memberSpanChange(base, atEdited,
                "Probe#read", "int limit = 10;");
        assertTrue("an edited at fragment must be selected as a non-fallback change",
                atGone.changed && !atGone.fallback);
        assertTrue("the reason must report that the at fragment no longer matches inside the member span",
                atGone.reason.contains("at fragment no longer matches"));

        String aroundEdited = base.replace("return limit;", "return limit + 1;");
        WitnessReplay.SpanDecision around = WitnessReplay.memberSpanChange(base, aroundEdited,
                "Probe#read", "int limit = 10;");
        assertTrue("a body change around a still-matching at fragment must be selected without fallback",
                around.changed && !around.fallback);
        assertTrue("the reason must report a member span change around a still-present at fragment",
                around.reason.contains("around at fragment"));

        String langPath = "assets/stellurgy/lang/en_US.lang";
        String langBase = "item.foo.name=Foo\nitem.bar.name=Bar\n";
        WitnessReplay.SpanDecision otherKey = WitnessReplay.memberSpanChange(langBase,
                langBase.replace("Bar", "Baz"), langPath + "#item.foo.name", "Foo");
        assertFalse("an unrelated lang key line must not select this key's witness", otherKey.changed);

        WitnessReplay.SpanDecision ownKey = WitnessReplay.memberSpanChange(langBase,
                langBase.replace("Foo", "NewFoo"), langPath + "#item.foo.name", "Foo");
        assertTrue("an edited lang key value must select its witness", ownKey.changed && !ownKey.fallback);
    }

    @Test
    @Pins("INV-TST-25")
    @Regions(of = "INV-TST-25", value = {"conservative span fallback"})
    @RedWitness(member = "WitnessReplay#memberSpanChange",
            note = "in memberSpanChange's current-span refusal branch replaced changed=true with changed=false,"
                    + " silently dropping records whose member was removed",
            fails = "a member removed on current source must be included by fallback, never dropped",
            on = "2026-12-25")
    public void anUnresolvableSpanFallsBackToChangedFileLoudlyNeverSilently() {
        String base = "public class RemovedHost {\n"
                + "    int gone() {\n"
                + "        return 5;\n"
                + "    }\n"
                + "}\n";
        String current = "public class RemovedHost {\n"
                + "    int kept() {\n"
                + "        return 5;\n"
                + "    }\n"
                + "}\n";
        WitnessReplay.SpanDecision removed = WitnessReplay.memberSpanChange(base, current,
                "RemovedHost#gone", "return 5;");
        assertTrue("a member removed on current source must be included by fallback, never dropped",
                removed.changed && removed.fallback);
        assertTrue("a fallback decision must carry a non-empty reason", !removed.reason.trim().isEmpty());

        String overBase = "public class Over {\n"
                + "    int run(int a) { return a; }\n"
                + "}\n";
        String overCur = "public class Over {\n"
                + "    int run(int a) { return a; }\n"
                + "    int run(String s) { return 1; }\n"
                + "}\n";
        WitnessReplay.SpanDecision over = WitnessReplay.memberSpanChange(overBase, overCur,
                "Over#run", "return a;");
        assertTrue("an overloaded member without parameter types must fall back loudly",
                over.changed && over.fallback);

        WitnessReplay.SpanDecision baseOver = WitnessReplay.memberSpanChange(overCur, overBase,
                "Over#run", null);
        assertTrue("an ambiguous base span must fall back loudly",
                baseOver.changed && baseOver.fallback);

        WitnessReplay.SpanDecision badSpec = WitnessReplay.memberSpanChange(base, current,
                "NoHashHere", null);
        assertTrue("a member spec without Type#member must fall back loudly",
                badSpec.changed && badSpec.fallback);

        WitnessReplay.SpanDecision addedClean = WitnessReplay.memberSpanChange(base, current,
                "RemovedHost#kept", null);
        assertTrue("a cleanly added member is a resolved change, not a fallback",
                addedClean.changed && !addedClean.fallback);
    }

    @Test
    @Pins("INV-TST-25")
    @Regions(of = "INV-TST-25", value = {"record selection wiring"})
    @RedWitness(member = "WitnessReplay#recordTouched",
            note = "in recordTouched replaced its final return false with return true so every record would be"
                    + " selected regardless of spans",
            fails = "an untouched record must not be selected", on = "2026-12-25")
    public void recordSelectionCombinesTestMethodAndSiteSpansWithoutUnchangedFiles() {
        assertFalse("an untouched record must not be selected",
                WitnessReplay.recordTouched(false, null, Collections.<WitnessReplay.SpanDecision>emptyList()));

        assertFalse("a changed test file whose test method span is unchanged must not select the record",
                WitnessReplay.recordTouched(true,
                        new WitnessReplay.SpanDecision(false, false, "member/at span unchanged"),
                        Collections.<WitnessReplay.SpanDecision>emptyList()));

        assertTrue("a changed test method span in a changed test file must select the record",
                WitnessReplay.recordTouched(true,
                        new WitnessReplay.SpanDecision(true, false, "member span text changed"),
                        Collections.<WitnessReplay.SpanDecision>emptyList()));

        assertFalse("a changed test span decision must not select the record when its test file is unchanged",
                WitnessReplay.recordTouched(false,
                        new WitnessReplay.SpanDecision(true, false, "member span text changed"),
                        Collections.<WitnessReplay.SpanDecision>emptyList()));

        assertTrue("one changed site span among unchanged sites, fallback included, must select the record",
                WitnessReplay.recordTouched(false, null, Arrays.asList(
                        new WitnessReplay.SpanDecision(false, false, "member/at span unchanged"),
                        new WitnessReplay.SpanDecision(true, true, "current span unresolvable"))));

        assertFalse("only unchanged site spans must leave a record with an untouched test file unselected",
                WitnessReplay.recordTouched(false, null, Collections.singletonList(
                        new WitnessReplay.SpanDecision(false, false, "member/at span unchanged"))));
    }
}
