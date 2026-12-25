package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.test.contract.MixinTargetCheck;
import dev.stannismod.stellurgy.test.contract.ProbeVerbCheck;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.Regions;
import org.junit.Test;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Pins the offline mixin-target and probe-verb decisions used by {@code checkTestBindings}, on synthetic
 * class-file bytes and Java source strings rather than on whatever happens to be in {@code src} today.
 */
public class MixinTargetAndVerbCheckTest {

    private static final String MIXIN_DESC = "Lorg/spongepowered/asm/mixin/Mixin;";
    private static final String SHADOW_DESC = "Lorg/spongepowered/asm/mixin/Shadow;";
    private static final String AT_DESC = "Lorg/spongepowered/asm/mixin/injection/At;";
    private static final String SLICE_DESC = "Lorg/spongepowered/asm/mixin/injection/Slice;";
    private static final String INJECT_DESC = "Lorg/spongepowered/asm/mixin/injection/Inject;";
    private static final String OVERWRITE_DESC = "Lorg/spongepowered/asm/mixin/injection/Overwrite;";

    private static final class FieldDef {
        final String name;
        final boolean shadow;
        final String prefix;
        final List<String> aliases = new ArrayList<>();

        FieldDef(String name, boolean shadow, String prefix, String... aliases) {
            this.name = name;
            this.shadow = shadow;
            this.prefix = prefix;
            this.aliases.addAll(Arrays.asList(aliases));
        }
    }

    private static final class MethodDef {
        final String name;
        final String desc;
        final String handlerDesc;
        String methodAttr;
        final List<String> methodArray = new ArrayList<>();
        String shadowPrefix;
        final List<String> shadowAliases = new ArrayList<>();
        final List<String[]> ats = new ArrayList<>();
        String[] sliceFrom;
        String[] sliceTo;

        MethodDef(String name, String desc, String handlerDesc) {
            this.name = name;
            this.desc = desc;
            this.handlerDesc = handlerDesc;
        }
    }

    private static MethodDef handler(String name, String... methodSpecs) {
        MethodDef m = new MethodDef(name, "()V", INJECT_DESC);
        if (methodSpecs.length == 1) {
            m.methodAttr = methodSpecs[0];
        } else {
            m.methodArray.addAll(Arrays.asList(methodSpecs));
        }
        return m;
    }

    private static MethodDef shadowMethod(String name, String prefix, String... aliases) {
        MethodDef m = new MethodDef(name, "()V", SHADOW_DESC);
        m.shadowPrefix = prefix;
        m.shadowAliases.addAll(Arrays.asList(aliases));
        return m;
    }

    private static MethodDef withAt(MethodDef m, String value, String target) {
        m.ats.add(new String[]{value, target});
        return m;
    }

    private static byte[] targetClass(String internal, String superInternal, String[] fields, String[] methods) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, internal, null, superInternal, null);
        for (String f : fields) {
            cw.visitField(Opcodes.ACC_PUBLIC, f, "I", null, null).visitEnd();
        }
        for (String md : methods) {
            int bar = md.indexOf('|');
            String name = md.substring(0, bar);
            String desc = md.substring(bar + 1);
            MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, name, desc, null, null);
            mv.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] mixinClass(String internal, List<String> targetClassInternals,
                                     List<String> targetStrings, List<MethodDef> methods, FieldDef... fields) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, internal, null, "java/lang/Object", null);
        AnnotationVisitor mix = cw.visitAnnotation(MIXIN_DESC, true);
        if (targetClassInternals.isEmpty() && targetStrings.isEmpty()) {
            mix.visit("value", Type.getObjectType(internal + "$DefaultTarget"));
        } else {
            if (!targetClassInternals.isEmpty()) {
                AnnotationVisitor arr = mix.visitArray("value");
                for (String ti : targetClassInternals) {
                    arr.visit(null, Type.getObjectType(ti));
                }
                arr.visitEnd();
            }
            if (!targetStrings.isEmpty()) {
                AnnotationVisitor arr = mix.visitArray("targets");
                for (String s : targetStrings) {
                    arr.visit(null, s);
                }
                arr.visitEnd();
            }
        }
        mix.visitEnd();

        for (FieldDef f : fields) {
            FieldVisitor fv = cw.visitField(Opcodes.ACC_PRIVATE, f.name, "I", null, null);
            if (f.shadow) {
                AnnotationVisitor av = fv.visitAnnotation(SHADOW_DESC, true);
                if (f.prefix != null) {
                    av.visit("prefix", f.prefix);
                }
                if (!f.aliases.isEmpty()) {
                    AnnotationVisitor arr = av.visitArray("aliases");
                    for (String a : f.aliases) {
                        arr.visit(null, a);
                    }
                    arr.visitEnd();
                }
                av.visitEnd();
            }
            fv.visitEnd();
        }

        for (MethodDef m : methods) {
            int access = m.handlerDesc == null ? Opcodes.ACC_PUBLIC : Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT;
            MethodVisitor mv = cw.visitMethod(access, m.name, m.desc, null, null);
            if (m.handlerDesc != null) {
                AnnotationVisitor av = mv.visitAnnotation(m.handlerDesc, true);
                if (SHADOW_DESC.equals(m.handlerDesc)) {
                    if (m.shadowPrefix != null) {
                        av.visit("prefix", m.shadowPrefix);
                    }
                    if (!m.shadowAliases.isEmpty()) {
                        AnnotationVisitor arr = av.visitArray("aliases");
                        for (String a : m.shadowAliases) {
                            arr.visit(null, a);
                        }
                        arr.visitEnd();
                    }
                } else {
                    if (!m.methodArray.isEmpty()) {
                        AnnotationVisitor arr = av.visitArray("method");
                        for (String s : m.methodArray) {
                            arr.visit(null, s);
                        }
                        arr.visitEnd();
                    } else if (m.methodAttr != null) {
                        av.visit("method", m.methodAttr);
                    }
                    if (!m.ats.isEmpty()) {
                        AnnotationVisitor arr = av.visitArray("at");
                        for (String[] at : m.ats) {
                            AnnotationVisitor one = arr.visitAnnotation(null, AT_DESC);
                            one.visit("value", at[0]);
                            if (at[1] != null) {
                                one.visit("target", at[1]);
                            }
                            one.visitEnd();
                        }
                        arr.visitEnd();
                    }
                    if (m.sliceFrom != null && m.sliceTo != null) {
                        AnnotationVisitor sArr = av.visitArray("slice");
                        AnnotationVisitor sl = sArr.visitAnnotation(null, SLICE_DESC);
                        AnnotationVisitor from = sl.visitAnnotation("from", AT_DESC);
                        from.visit("value", m.sliceFrom[0]);
                        if (m.sliceFrom[1] != null) {
                            from.visit("target", m.sliceFrom[1]);
                        }
                        from.visitEnd();
                        AnnotationVisitor to = sl.visitAnnotation("to", AT_DESC);
                        to.visit("value", m.sliceTo[0]);
                        if (m.sliceTo[1] != null) {
                            to.visit("target", m.sliceTo[1]);
                        }
                        to.visitEnd();
                        sl.visitEnd();
                        sArr.visitEnd();
                    }
                }
                av.visitEnd();
            }
            mv.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static Function<String, byte[]> lookupOf(final Map<String, byte[]> map) {
        return new Function<String, byte[]>() {
            @Override public byte[] apply(String internalName) {
                return map.get(internalName);
            }
        };
    }

    private static Set<String> setOf(String... items) {
        return new TreeSet<>(Arrays.asList(items));
    }

    @Test
    @Pins("INV-TST-24")
    @Regions(of = "INV-TST-24", value = {"method selector resolution", "absent target accounting"})
    @RedWitness(
            member = "MixinTargetCheck#methodSpecMatchesTarget",
            note = "in methodSpecMatchesTarget replaced the <init> branch constructorDescs.contains(\"<init>\" + desc)"
                    + " with !constructorDescs.isEmpty() so any non-empty constructor set matches any <init> overload",
            fails = "constructor selector must match the constructor descriptor, not just any constructor",
            on = "2026-12-25"
    )
    public void aMethodSelectorMatchesOnlyItsTargetsMembers() {
        Set<String> names = setOf("jump", "tick");
        Set<String> descs = setOf("jump()V", "tick(Lnet/minecraft/world/World;)V");
        Set<String> ctors = setOf("<init>()V", "<init>(I)V");
        assertTrue(MixinTargetCheck.methodSpecMatchesTarget("jump", names, descs, ctors));
        assertTrue(MixinTargetCheck.methodSpecMatchesTarget("jump()V", names, descs, ctors));
        assertFalse("overload descriptor mismatch must not match", MixinTargetCheck.methodSpecMatchesTarget("jump(I)V", names, descs, ctors));
        assertTrue(MixinTargetCheck.methodSpecMatchesTarget("<init>(I)V", names, descs, ctors));
        assertFalse("constructor selector must match the constructor descriptor, not just any constructor",
                MixinTargetCheck.methodSpecMatchesTarget("<init>(Ljava/lang/String;)V", names, descs, ctors));
        assertTrue(MixinTargetCheck.methodSpecMatchesTarget("<init>", names, descs, ctors));
        assertFalse("malformed method descriptor must be refused",
                MixinTargetCheck.methodSpecMatchesTarget("jump(I)Vgarbage", names, descs, ctors));
        assertFalse("inherited method descriptors never stand in for a missing constructor overload",
                MixinTargetCheck.methodSpecMatchesTarget("<init>(Lnet/minecraft/world/World;)V", names, descs,
                        Collections.singleton("<init>()V")));

        Map<String, byte[]> classes = new TreeMap<>();
        classes.put("pkg/Base", targetClass("pkg/Base", "java/lang/Object", new String[0],
                new String[]{"baseMethod|()V"}));
        classes.put("pkg/TA", targetClass("pkg/TA", "pkg/Base", new String[0],
                new String[]{"fooA|()V", "jump|()V", "<init>|()V", "<init>|(I)V"}));
        classes.put("pkg/TB", targetClass("pkg/TB", "java/lang/Object", new String[0],
                new String[]{"fooB|()V", "jump|()V", "<init>|()V"}));

        List<byte[]> goodMixins = new ArrayList<>();
        goodMixins.add(mixinClass("pkg/GoodMulti", Arrays.asList("pkg/TA", "pkg/TB"), Collections.<String>emptyList(),
                Arrays.asList(handler("h1", "jump", "baseMethod"), handler("h2", "fooA", "fooB"))));
        goodMixins.add(mixinClass("pkg/InitMixin", Collections.singletonList("pkg/TA"), Collections.<String>emptyList(),
                Collections.singletonList(handler("c1", "<init>(I)V"))));
        goodMixins.add(mixinClass("pkg/OptionalTargetMixin", Collections.singletonList("pkg/TA"),
                Collections.singletonList("com.example.DhMissingWrapper"),
                Collections.singletonList(handler("h", "jump"))));

        MixinTargetCheck.Report good = MixinTargetCheck.inspect(goodMixins, lookupOf(classes));
        assertTrue("expected no method-selector problems on valid mixins, got: " + good.problems, good.problems.isEmpty());
        assertEquals("three valid mixins carry @Mixin", 3, good.mixins);
        assertEquals("all three valid mixins have a target on the classpath (absent target skipped, not dropped)",
                3, good.mixinsWithPresentTarget);
        assertEquals("method selector count counts every method= entry on present-target mixins (2 + 2 + 1 + 1)",
                6, good.methodSelectors);
        assertEquals("absent target classes must be listed by dotted name, never silently dropped",
                Collections.singletonList("com.example.DhMissingWrapper"), good.absentTargets);

        List<byte[]> badMixins = new ArrayList<>();
        badMixins.add(mixinClass("pkg/BadMethodMixin", Collections.singletonList("pkg/TA"), Collections.<String>emptyList(),
                Arrays.asList(handler("bad", "noSuchMethodOnTA"), handler("badInit", "<init>(Ljava/lang/String;)V"))));
        badMixins.add(mixinClass("pkg/PartialAbsentMixin", Collections.singletonList("pkg/TA"),
                Collections.singletonList("com.example.DhMissingWrapper2"),
                Collections.singletonList(handler("brokenPresent", "brokenOnPresentTarget"))));

        MixinTargetCheck.Report bad = MixinTargetCheck.inspect(badMixins, lookupOf(classes));
        assertEquals("each unmatched selector fails both on all targets and on its present target: " + bad.problems,
                6, bad.problems.size());
        String all = bad.problems.toString();
        assertTrue("missing method selector must be named in problems: " + all, all.contains("noSuchMethodOnTA"));
        assertTrue("wrong constructor overload must be named in problems: " + all, all.contains("<init>(Ljava/lang/String;)V"));
        assertTrue("a mixin with an absent target must still have its present target checked: " + all,
                all.contains("brokenOnPresentTarget"));
        assertFalse("absent target classes are skipped and listed, never reported as member mismatches: " + all,
                all.contains("DhMissingWrapper"));
        assertEquals("both distinct absent targets listed even though their methods were not checked",
                setOf("com.example.DhMissingWrapper2"), new TreeSet<>(bad.absentTargets));
    }

    @Test
    @Pins("INV-TST-24")
    @Regions(of = "INV-TST-24", value = {"shadow and overwrite members"})
    @RedWitness(
            member = "MixinTargetCheck#shadowMemberExists",
            note = "in shadowMemberExists tested candidateNames.contains(memberName) instead of"
                    + " candidateNames.contains(alias) inside the aliases loop, so an alias could never match",
            fails = "an alias must satisfy a @Shadow member when the base name is absent",
            on = "2026-12-25"
    )
    public void aShadowOrOverwriteMemberMustExistOnItsTarget() {
        assertTrue("prefix must be stripped before looking up a @Shadow name",
                MixinTargetCheck.shadowMemberExists("shadow$hidden", "shadow$",
                        Collections.<String>emptyList(), setOf("hidden")));
        assertTrue("an alias must satisfy a @Shadow member when the base name is absent",
                MixinTargetCheck.shadowMemberExists("shadow$hidden", "shadow$",
                        Collections.singletonList("aliasOne"), setOf("aliasOne")));
        assertFalse("the unstripped prefixed field/method name is not a target member name",
                MixinTargetCheck.shadowMemberExists("shadow$hidden", "shadow$",
                        Collections.singletonList("aliasOne"), setOf("shadow$hidden")));

        Map<String, byte[]> classes = new TreeMap<>();
        classes.put("pkg/Host", targetClass("pkg/Host", "java/lang/Object",
                new String[]{"posX", "altField", "onlyFieldName"},
                new String[]{"tick|()V", "altMethod|()V", "baseMethod|()V"}));

        MethodDef overwriteOk = new MethodDef("tick", "()V", OVERWRITE_DESC);
        MethodDef overwriteBad = new MethodDef("notOnTargetAtAll", "()V", OVERWRITE_DESC);
        List<byte[]> goodMixins = Arrays.asList(
                mixinClass("pkg/GoodShadow", Collections.singletonList("pkg/Host"), Collections.<String>emptyList(),
                        Arrays.asList(shadowMethod("shadow$tick", "shadow$"), shadowMethod("sMethod", null, "altMethod"),
                                overwriteOk, new MethodDef("addedHelper", "(I)V", null)),
                        new FieldDef("posX", true, null), new FieldDef("sField", true, null, "altField"),
                        new FieldDef("extraCount", false, null)),
                mixinClass("pkg/SiblingReader", Collections.singletonList("pkg/Host"), Collections.<String>emptyList(),
                        Arrays.asList(shadowMethod("addedHelper", null)),
                        new FieldDef("extraCount", true, null)));
        MixinTargetCheck.Report good = MixinTargetCheck.inspect(goodMixins, lookupOf(classes));
        assertTrue("expected no @Shadow/@Overwrite problems, got: " + good.problems, good.problems.isEmpty());
        assertEquals("every @Shadow member on each mixin is checked once per present target (4 + 2), not skipped",
                6, good.shadowMemberTargetChecks);

        List<byte[]> badMixins = Collections.singletonList(
                mixinClass("pkg/BadShadow", Collections.singletonList("pkg/Host"), Collections.<String>emptyList(),
                        Arrays.asList(shadowMethod("missingMethodY", null), shadowMethod("onlyFieldName", null),
                                overwriteBad),
                        new FieldDef("missingFieldX", true, null)));
        MixinTargetCheck.Report bad = MixinTargetCheck.inspect(badMixins, lookupOf(classes));
        assertEquals("expected 3 shadow failures plus 1 overwrite failure: " + bad.problems, 4, bad.problems.size());
        String all = bad.problems.toString();
        assertTrue("missing shadow field named: " + all, all.contains("missingFieldX"));
        assertTrue("missing shadow method named: " + all, all.contains("missingMethodY"));
        assertTrue("a shadow method must resolve against methods, not fields of the same name: " + all,
                all.contains("#onlyFieldName @Shadow method"));
        assertTrue("overwrite name missing on target named: " + all, all.contains("notOnTargetAtAll"));
    }

    @Test
    @Pins("INV-TST-24")
    @Regions(of = "INV-TST-24", value = {"at member targets"})
    @RedWitness(
            member = "MixinTargetCheck#inspect",
            note = "in inspect inverted the @FIELD @At target check from !ov.fieldNames.contains(ref[1]) to"
                    + " ov.fieldNames.contains(ref[1]), reporting existing fields as missing and accepting missing ones",
            fails = "expected no @At problems on resolvable members, got: [pkg.AtMixin#m1 @FIELD target=Lpkg/Owner;count:I"
                    + " names no field 'count' on owner pkg.Owner]",
            on = "2026-12-25"
    )
    public void anAtTargetMustNameAMemberOnItsOwner() {
        Map<String, byte[]> classes = new TreeMap<>();
        classes.put("pkg/Host", targetClass("pkg/Host", "java/lang/Object", new String[0],
                new String[]{"targetMethod|()V"}));
        classes.put("pkg/Owner", targetClass("pkg/Owner", "java/lang/Object", new String[]{"count"},
                new String[]{"hit|(I)V", "make|()V", "<init>|(I)V"}));
        classes.put("pkg/BlockPos", targetClass("pkg/BlockPos", "java/lang/Object", new String[0],
                new String[]{"<init>|(III)V"}));

        MethodDef m1 = handler("m1", "targetMethod");
        withAt(m1, "INVOKE", "Lpkg/Owner;hit(I)V");
        withAt(m1, "FIELD", "Lpkg/Owner;count:I");
        withAt(m1, "NEW", "(III)Lpkg/BlockPos;");
        m1.sliceFrom = new String[]{"HEAD", null};
        m1.sliceTo = new String[]{"INVOKE", "Lpkg/Owner;make()V"};
        MethodDef m2 = withAt(handler("m2", "targetMethod"), "INVOKE", "Lpkg/AbsentLib;whatever()V");

        MixinTargetCheck.Report good = MixinTargetCheck.inspect(
                Collections.singletonList(mixinClass("pkg/AtMixin", Collections.singletonList("pkg/Host"),
                        Collections.<String>emptyList(), Arrays.asList(m1, m2))), lookupOf(classes));
        assertTrue("expected no @At problems on resolvable members, got: " + good.problems, good.problems.isEmpty());
        assertEquals("@At total counts every nested @At including slice endpoints and targetless HEAD", 6, good.atTotal);
        assertEquals("member-resolved @At checked on owners that are on the classpath", 4, good.atMemberChecked);
        assertEquals("absent @At owners (off-classpath libraries) are skipped and counted, not failed", 1, good.atSkippedAbsentOwner);
        assertEquals("unparsed @At count", 0, good.atUnparsed);
        assertEquals("positional @At selectors without a member target are counted separately", 1, good.atNonMemberSelectors);
        Map<String, Integer> expectedValues = new TreeMap<>();
        expectedValues.put("INVOKE", 3);
        expectedValues.put("FIELD", 1);
        expectedValues.put("NEW", 1);
        expectedValues.put("HEAD", 1);
        assertEquals("atByValue breakdown matches the selectors fed in", expectedValues, good.atByValue);

        List<MethodDef> badHandlers = new ArrayList<>();
        badHandlers.add(withAt(handler("b1", "targetMethod"), "INVOKE", "Lpkg/Owner;missedHit(I)V"));
        badHandlers.add(withAt(handler("b2", "targetMethod"), "FIELD", "Lpkg/Owner;missingField:I"));
        badHandlers.add(withAt(handler("b3", "targetMethod"), "NEW", "()Lpkg/BlockPos;"));
        badHandlers.add(withAt(handler("b4", "targetMethod"), "INVOKE", "not a valid target at all"));
        MixinTargetCheck.Report bad = MixinTargetCheck.inspect(
                Collections.singletonList(mixinClass("pkg/BadAtMixin", Collections.singletonList("pkg/Host"),
                        Collections.<String>emptyList(), badHandlers)), lookupOf(classes));
        assertEquals("three member mismatches reported, unparsed syntax counted rather than failed: " + bad.problems,
                3, bad.problems.size());
        assertEquals("the three member-reference @At targets were checked against owner members", 3, bad.atMemberChecked);
        assertEquals("the non-member syntax target was counted as unparsed, not treated as a missing member", 1, bad.atUnparsed);
        String all = bad.problems.toString();
        assertTrue("missing INVOKE method reported: " + all, all.contains("missedHit"));
        assertTrue("missing FIELD field reported: " + all, all.contains("missingField"));
        assertTrue("NEW constructor must match its parameter descriptor on the instantiated class itself: " + all,
                all.contains("()Lpkg/BlockPos;"));
    }

    @Test
    @Pins("INV-TST-24")
    @Regions(of = "INV-TST-24", value = {"probe verb references"})
    @RedWitness(
            member = "ProbeVerbCheck#inspectSource",
            note = "in inspectSource inverted the UNCLASSIFIED equality to !\"UNCLASSIFIED\".equals(kindName),"
                    + " refusing classified verbs and passing UNCLASSIFIED ones",
            fails = "expected clean probe commands to produce no problems, got: [probe command literal 'stellurgytest block at"
                    + " 0 64 0' classifies as UNCLASSIFIED in ProbeVerbKind (words after stellurgytest: block at 0 64 0),"
                    + " probe command literal 'stellurgytest clock' classifies as UNCLASSIFIED in ProbeVerbKind"
                    + " (words after stellurgytest: clock)]",
            on = "2026-12-25"
    )
    public void probeCommandLiteralsMustNameRealGroupsAndVerbs() {
        String tpcSource = "class T { void f(String[] args, String other) {"
                + "switch (args[0].toLowerCase()) {"
                + "case \"e2e\": switch (other) { case \"nested-not-top\": break; } break;"
                + "case \"Fixture\": break;"
                + "case \"block\": break;"
                + "default: break;"
                + "}"
                + "switch (other) { case \"after-switch\": break; } } }";
        assertEquals("only top-level string cases of the probe dispatch switch are top-level groups, lowercased",
                setOf("e2e", "fixture", "block"), ProbeVerbCheck.topLevelCases(tpcSource));

        Set<String> tops = setOf("e2e", "fixture", "block", "clock");
        String cleanSource = "@Wait(at = \"stellurgytest nonexistentlabel inannotation\") class A {\n"
                + "void f(String machineName, String group, Object json) {\n"
                + "  read(\"stellurgytest block at 0 64 0\");\n"
                + "  read(\"stellurgytest clock\"); String msg = \"stellurgytest nonexistentlabel assigned\";\n"
                + "  arrange(\"stellurgytest fixture machine \" + machineName);\n"
                + "  act(\"stellurgytest \" + group + \" sub\");\n"
                + "  Reply.of(\"stellurgytest nonexistentlabel replylabel\", json);\n"
                + "  expectServerRefusal(\"stellurgytest block zzz-definitely-unclassified\");\n"
                + "}\n}";
        ProbeVerbCheck.Scan clean = ProbeVerbCheck.inspectSource(cleanSource, tops);
        assertTrue("expected clean probe commands to produce no problems, got: " + clean.problems, clean.problems.isEmpty());
        assertEquals("two pure literal commands (block at and clock) classified via ProbeVerbKind.of", 2, clean.literalChecked);
        assertEquals("only the fixture machine dynamic command reaches the complete-word dynamic check", 1, clean.dynamicChecked);
        assertEquals("expectServerRefusal strings are negative tests and skipped as such", 1, clean.refusalSkipped);
        assertTrue("label strings (Reply.of and local assignment) counted as non-command skips, not flagged: " + clean.nonCommandSkipped,
                clean.nonCommandSkipped >= 2);

        String badSource = "class B { void f(String key) {\n"
                + "  read(\"stellurgytest block zzz-no-such-subverb\");\n"
                + "  read(\"stellurgytest wronggroup someverb\");\n"
                + "  arrange(\"stellurgytest alsowronggroup \" + key);\n"
                + "} }";
        ProbeVerbCheck.Scan bad = ProbeVerbCheck.inspectSource(badSource, tops);
        assertEquals("expected one UNCLASSIFIED refusal and two bad top-group refusals: " + bad.problems, 3, bad.problems.size());
        String all = bad.problems.toString();
        assertTrue("UNCLASSIFIED literal command refused by name: " + all, all.contains("UNCLASSIFIED"));
        assertTrue("unknown literal top group refused by name: " + all, all.contains("wronggroup"));
        assertTrue("dynamic command with unknown top group refused by name: " + all, all.contains("alsowronggroup"));
        assertEquals("only the command that passed its top group and was classified is counted as literal", 1, bad.literalChecked);
        assertEquals("dynamic commands with an unknown top group fail before dynamic counting", 0, bad.dynamicChecked);
    }
}
