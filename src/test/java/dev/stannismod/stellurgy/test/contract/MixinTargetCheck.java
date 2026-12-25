package dev.stannismod.stellurgy.test.contract;

import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Offline check of mixin member targets against compiled target bytecode, run by {@code checkTestBindings}
 * with no game boot and no class initialisation. It reads mixin {@code .class} bytes with ASM (never
 * {@code Class.forName} on a target, which would run its static initialiser) and answers which {@code method}
 * selectors, {@code @Shadow} members and member-referencing {@code @At} targets exist on the target classes
 * that are actually on the test classpath.
 *
 * <p><b>What it deliberately does not prove.</b> Runtime weave order, injection point resolution inside a
 * method body (bytecode instruction offsets and local variable slots), remapping under obfuscated names in a
 * production runtime, and interaction with another mod's class transformers are properties of weaving a live
 * classloader. Those belong to booted runs at a wave boundary. A mixin target class absent from the offline
 * classpath (an optional library such as Distant Horizons), and an {@code @At} owner absent from that classpath
 * (such as LWJGL), are counted and reported as skipped, never failed and never silently folded into passes.</p>
 */
public final class MixinTargetCheck {

    /** A constant: a compiled {@link Pattern} is immutable. */
    private static final Pattern MIXIN_IN_SOURCE = Pattern.compile("(?m)^\\s*@Mixin\\b");

    private static final String MIXIN_DESC = "Lorg/spongepowered/asm/mixin/Mixin;";
    private static final String SHADOW_DESC = "Lorg/spongepowered/asm/mixin/Shadow;";
    private static final String AT_DESC = "Lorg/spongepowered/asm/mixin/injection/At;";
    private static final String INJECT_DESC = "Lorg/spongepowered/asm/mixin/injection/Inject;";
    private static final String REDIRECT_DESC = "Lorg/spongepowered/asm/mixin/injection/Redirect;";
    private static final String MODIFY_ARG_DESC = "Lorg/spongepowered/asm/mixin/injection/ModifyArg;";
    private static final String MODIFY_VAR_DESC = "Lorg/spongepowered/asm/mixin/injection/ModifyVariable;";
    private static final String MODIFY_CONST_DESC = "Lorg/spongepowered/asm/mixin/injection/ModifyConstant;";
    private static final String OVERWRITE_DESC = "Lorg/spongepowered/asm/mixin/injection/Overwrite;";
    private static final String MIXIN_PKG = "Lorg/spongepowered/asm/mixin/";

    private MixinTargetCheck() {
    }

    /** The outcome of one {@link #inspect(List, Function)} call: every refusal and every counter behind it. */
    public static final class Report {
        public final List<String> problems;
        public final int mixins;
        public final int mixinsWithPresentTarget;
        public final int targetClasses;
        public final List<String> absentTargets;
        public final int unreadableTargets;
        public final int methodSelectors;
        public final int overwriteMethods;
        public final int shadowMemberTargetChecks;
        public final int atTotal;
        public final int atMemberChecked;
        public final int atSkippedAbsentOwner;
        public final int atUnparsed;
        public final int atNonMemberSelectors;
        public final Map<String, Integer> atByValue;

        Report(List<String> problems, int mixins, int mixinsWithPresentTarget, int targetClasses,
               List<String> absentTargets,
               int unreadableTargets, int methodSelectors, int overwriteMethods, int shadowMemberTargetChecks,
               int atTotal, int atMemberChecked, int atSkippedAbsentOwner, int atUnparsed, int atNonMemberSelectors,
               Map<String, Integer> atByValue) {
            this.problems = Collections.unmodifiableList(new ArrayList<>(problems));
            this.mixins = mixins;
            this.mixinsWithPresentTarget = mixinsWithPresentTarget;
            this.targetClasses = targetClasses;
            this.absentTargets = Collections.unmodifiableList(new ArrayList<>(absentTargets));
            this.unreadableTargets = unreadableTargets;
            this.methodSelectors = methodSelectors;
            this.overwriteMethods = overwriteMethods;
            this.shadowMemberTargetChecks = shadowMemberTargetChecks;
            this.atTotal = atTotal;
            this.atMemberChecked = atMemberChecked;
            this.atSkippedAbsentOwner = atSkippedAbsentOwner;
            this.atUnparsed = atUnparsed;
            this.atNonMemberSelectors = atNonMemberSelectors;
            this.atByValue = Collections.unmodifiableMap(new TreeMap<>(atByValue));
        }
    }

    private static final class MethodSpec {
        String name;
        String desc;
        final Set<String> annoDescs = new HashSet<>();
        String methodAttr;
        final List<String> methodArray = new ArrayList<>();
        boolean hasMethodArray;
        String shadowPrefix;
        final List<String> shadowAliases = new ArrayList<>();
        final List<String[]> ats = new ArrayList<>();
    }

    private static final class FieldSpec {
        String name;
        String desc;
        final Set<String> annoDescs = new HashSet<>();
        String prefix;
        final List<String> aliases = new ArrayList<>();
    }

    private static final class MixinInfo {
        String fqn = "";
        String internal = "";
        boolean hasMixin;
        final List<String> targetsInternal = new ArrayList<>();
        final List<MethodSpec> methods = new ArrayList<>();
        final List<FieldSpec> fields = new ArrayList<>();
    }

    /** Declared members of one class file before hierarchy merging. */
    private static final class RawMembers {
        boolean found;
        boolean unreadable;
        final Set<String> methodNames = new TreeSet<>();
        final Set<String> methodDescs = new TreeSet<>();
        final Set<String> fieldNames = new TreeSet<>();
        final Set<String> ownConstructors = new TreeSet<>();
        String superInternal;
        final List<String> interfaces = new ArrayList<>();
    }

    /** Resolved member view of a class with its hierarchy and sibling-mixin additions folded in. */
    private static final class View {
        boolean found;
        boolean unreadable;
        final Set<String> methodNames = new TreeSet<>();
        final Set<String> methodDescs = new TreeSet<>();
        final Set<String> fieldNames = new TreeSet<>();
        final Set<String> ownConstructors = new TreeSet<>();
    }

    /**
     * Walks {@code src/main/java} and {@code src/test/java} for {@code @Mixin} sources, reads their compiled
     * classes from {@code loader} and appends every target member mismatch to {@code failures}. Returns the
     * summary line naming both what was checked and what was skipped and why.
     */
    public static String check(Path root, List<String> failures) {
        ClassLoader loader = MixinTargetCheck.class.getClassLoader();
        List<String> candidates = new ArrayList<>();
        for (String srcRoot : new String[]{"src/main/java", "src/test/java"}) {
            Path dir = root.resolve(srcRoot);
            if (!Files.isDirectory(dir)) {
                continue;
            }
            try (Stream<Path> s = Files.walk(dir)) {
                List<Path> files = new ArrayList<>();
                for (Path p : (Iterable<Path>) s.filter(p -> p.toString().endsWith(".java"))::iterator) {
                    files.add(p);
                }
                Collections.sort(files);
                for (Path p : files) {
                    String text = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
                    if (!MIXIN_IN_SOURCE.matcher(text).find()) {
                        continue;
                    }
                    String rel = dir.relativize(p).toString().replace('\\', '/');
                    candidates.add(rel.substring(0, rel.length() - 5).replace('/', '.'));
                }
            } catch (IOException ex) {
                failures.add("mixin source scan of " + srcRoot + " failed: " + ex);
            }
        }
        Collections.sort(candidates);
        List<byte[]> mixinBytes = new ArrayList<>();
        for (String fqn : candidates) {
            byte[] b = resourceBytes(fqn.replace('.', '/') + ".class", loader);
            if (b == null) {
                failures.add("mixin source " + fqn + " carries @Mixin but compiled class " + fqn
                        + ".class is not on the test classpath -- run compileJava and compileTestJava first");
                continue;
            }
            mixinBytes.add(b);
        }
        Report report;
        try {
            report = inspect(mixinBytes, new Function<String, byte[]>() {
                @Override public byte[] apply(String internalName) {
                    return resourceBytes(internalName + ".class", loader);
                }
            });
        } catch (RuntimeException ex) {
            failures.add("mixin target check failed to read mixin bytecode: " + ex);
            return "mixin targets: FAILED to run (" + ex + ")";
        }
        failures.addAll(report.problems);
        List<String> absentSample = report.absentTargets.subList(0, Math.min(5, report.absentTargets.size()));
        return String.format("mixin targets: %d @Mixin classes (%d with a target on the test classpath),"
                        + " %d distinct target classes (%d absent on test classpath,"
                        + " skipped and listed: %s%s; %d unreadable non-absent targets skipped), "
                        + "method selectors=%d, @Overwrite=%d, @Shadow target checks=%d, "
                        + "@At total=%d (member-resolved checked=%d, absent-owner skipped=%d, unparsed=%d,"
                        + " non-member/positional selectors=%d, by value=%s), problems=%d",
                report.mixins, report.mixinsWithPresentTarget, report.targetClasses, report.absentTargets.size(),
                absentSample, report.absentTargets.size() > 5 ? "..." : "",
                report.unreadableTargets, report.methodSelectors, report.overwriteMethods,
                report.shadowMemberTargetChecks, report.atTotal, report.atMemberChecked,
                report.atSkippedAbsentOwner, report.atUnparsed, report.atNonMemberSelectors,
                report.atByValue, report.problems.size())
                + "; offline bytecode check does NOT prove weave order, in-body injection point matching,"
                + " local variable slots, obfuscated remap or other mods' transformers (wave-boundary booted runs)";
    }

    private static byte[] resourceBytes(String resourceName, ClassLoader loader) {
        try (InputStream in = loader.getResourceAsStream(resourceName)) {
            if (in == null) {
                return null;
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) >= 0) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        } catch (IOException ex) {
            return null;
        }
    }

    /**
     * The decision that one {@code method} selector (a plain name, {@code name(descriptor)}, or
     * {@code <init>(descriptor)}) names a member of a target whose inherited method names are
     * {@code methodNames}, inherited method {@code name+descriptor} pairs are {@code methodDescs} and the
     * target class's OWN constructor {@code "<init>"+descriptor} strings are {@code constructorDescs}
     * (constructors are never inherited).
     */
    public static boolean methodSpecMatchesTarget(String methodSpec, Set<String> methodNames,
                                                  Set<String> methodDescs, Set<String> constructorDescs) {
        if (methodSpec == null) {
            return false;
        }
        String spec = methodSpec.trim();
        int p = spec.indexOf('(');
        if (p < 0) {
            return spec.equals("<init>") ? !constructorDescs.isEmpty() : methodNames.contains(spec);
        }
        if (p == 0) {
            return false;
        }
        String name = spec.substring(0, p);
        String desc = spec.substring(p);
        if (!isMethodDescriptor(desc)) {
            return false;
        }
        if ("<init>".equals(name)) {
            return constructorDescs.contains("<init>" + desc);
        }
        return methodDescs.contains(name + desc);
    }

    /**
     * The decision that a {@code @Shadow} member of source name {@code memberName} (declaring {@code prefix}
     * and {@code aliases}) names a member on a target holding {@code candidateNames} in the matching namespace
     * (method names for a shadow method, field names for a shadow field).
     */
    public static boolean shadowMemberExists(String memberName, String prefix, List<String> aliases,
                                             Set<String> candidateNames) {
        String base = memberName;
        if (prefix != null && !prefix.isEmpty() && memberName.startsWith(prefix)) {
            base = memberName.substring(prefix.length());
        }
        if (candidateNames.contains(base)) {
            return true;
        }
        for (String alias : aliases) {
            if (alias != null && candidateNames.contains(alias)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reads every mixin class in {@code mixinClassFiles} with ASM and checks its member selectors against the
     * classes resolved by {@code classBytesByInternalName} (internal names such as
     * {@code net/minecraft/world/World}, mapping to class-file bytes or {@code null} when absent). Pure with
     * respect to its inputs apart from reading JDK {@code java.*} classes via non-initialising reflection where
     * their class-file version exceeds what ASM 5 reads.
     */
    public static Report inspect(List<byte[]> mixinClassFiles, Function<String, byte[]> classBytesByInternalName) {
        List<MixinInfo> mixins = new ArrayList<>();
        for (int i = 0; i < mixinClassFiles.size(); i++) {
            byte[] b = mixinClassFiles.get(i);
            MixinInfo mi = parseMixin(b);
            if (!mi.hasMixin) {
                mi.fqn = "<byte[]#" + i + " without @Mixin>";
            }
            mixins.add(mi);
        }

        Map<String, Set<String>> addedMethods = new TreeMap<>();
        Map<String, Set<String>> addedFields = new TreeMap<>();
        Set<String> targetInternals = new TreeSet<>();
        for (MixinInfo mi : mixins) {
            if (!mi.hasMixin) {
                continue;
            }
            for (String ti : mi.targetsInternal) {
                targetInternals.add(ti);
                Set<String> am = setFor(addedMethods, ti);
                Set<String> af = setFor(addedFields, ti);
                for (MethodSpec m : mi.methods) {
                    if (!m.name.startsWith("<") && !isShadowOrHandler(m.annoDescs)) {
                        am.add(m.name + m.desc);
                    }
                }
                for (FieldSpec f : mi.fields) {
                    if (!f.annoDescs.contains(SHADOW_DESC)) {
                        af.add(f.name);
                    }
                }
            }
        }

        Map<String, RawMembers> rawCache = new TreeMap<>();
        Map<String, View> viewCache = new TreeMap<>();
        List<String> absentTargets = new ArrayList<>();
        int unreadableTargets = 0;
        for (String ti : targetInternals) {
            View v = viewFor(ti, classBytesByInternalName, addedMethods, addedFields, rawCache, viewCache);
            if (!v.found) {
                absentTargets.add(dotted(ti));
            } else if (v.unreadable) {
                unreadableTargets++;
            }
        }

        List<String> problems = new ArrayList<>();
        int checkedMixins = 0;
        int methodSelectors = 0;
        int overwriteMethods = 0;
        int shadowChecks = 0;
        int atTotal = 0;
        int atChecked = 0;
        int atAbsentOwner = 0;
        int atUnparsedCount = 0;
        Map<String, Integer> atByValue = new TreeMap<>();
        int mixinAnnotated = 0;

        for (MixinInfo mi : mixins) {
            if (mi.hasMixin) {
                mixinAnnotated++;
            }
            if (!mi.hasMixin) {
                problems.add(mi.fqn + ": class bytes given to inspectMixinTargets carry no @Mixin annotation");
                continue;
            }
            List<String> presentTargets = new ArrayList<>();
            for (String ti : mi.targetsInternal) {
                View v = viewFor(ti, classBytesByInternalName, addedMethods, addedFields, rawCache, viewCache);
                if (v.found && !v.unreadable) {
                    presentTargets.add(ti);
                }
            }
            if (presentTargets.isEmpty()) {
                continue;
            }
            checkedMixins++;
            String label = mi.fqn.isEmpty() ? mi.internal : mi.fqn;

            for (MethodSpec m : mi.methods) {
                List<String> specs = new ArrayList<>();
                if (m.hasMethodArray) {
                    specs.addAll(m.methodArray);
                }
                if (m.methodAttr != null) {
                    specs.add(m.methodAttr);
                }
                boolean handler = isMethodSelectorHandler(m.annoDescs);
                if (handler) {
                    if (specs.isEmpty()) {
                        problems.add(label + "#" + m.name + ": handler has no method= selector");
                    }
                    for (String spec : specs) {
                        methodSelectors++;
                        boolean anyTarget = false;
                        for (String ti : presentTargets) {
                            if (matchesOnView(spec, viewFor(ti, classBytesByInternalName, addedMethods, addedFields,
                                    rawCache, viewCache))) {
                                anyTarget = true;
                            }
                        }
                        if (!anyTarget) {
                            problems.add(label + "#" + m.name + " selector '" + spec
                                    + "' matches no method on any present target of this mixin");
                        }
                    }
                    for (String ti : presentTargets) {
                        View v = viewFor(ti, classBytesByInternalName, addedMethods, addedFields, rawCache, viewCache);
                        boolean anyOnTarget = false;
                        for (String spec : specs) {
                            if (matchesOnView(spec, v)) {
                                anyOnTarget = true;
                            }
                        }
                        if (!anyOnTarget) {
                            problems.add(label + "#" + m.name + " finds no method matching " + specs
                                    + " on target " + dotted(ti));
                        }
                    }
                }
                if (m.annoDescs.contains(OVERWRITE_DESC)) {
                    for (String ti : presentTargets) {
                        View v = viewFor(ti, classBytesByInternalName, addedMethods, addedFields, rawCache, viewCache);
                        overwriteMethods++;
                        if (!v.methodNames.contains(m.name)) {
                            problems.add(label + "#" + m.name + " @Overwrite has no method of that name on target "
                                    + dotted(ti));
                        }
                    }
                }
                if (m.annoDescs.contains(SHADOW_DESC)) {
                    for (String ti : presentTargets) {
                        View v = viewFor(ti, classBytesByInternalName, addedMethods, addedFields, rawCache, viewCache);
                        shadowChecks++;
                        if (!shadowMemberExists(m.name, m.shadowPrefix, m.shadowAliases, v.methodNames)) {
                            problems.add(label + "#" + m.name + " @Shadow method names no method on target "
                                    + dotted(ti) + " (tried base/aliases " + shadowNames(m.name, m.shadowPrefix,
                                    m.shadowAliases) + ")");
                        }
                    }
                }

                for (String[] at : m.ats) {
                    String value = at[0];
                    String tgt = at[1];
                    atTotal++;
                    String vKey = String.valueOf(value);
                    Integer prev = atByValue.get(vKey);
                    atByValue.put(vKey, prev == null ? 1 : prev + 1);
                    if (tgt == null || tgt.isEmpty()) {
                        continue;
                    }
                    if (isFieldAt(value)) {
                        String[] ref = parseMemberTarget(tgt);
                        if (ref == null) {
                            atUnparsedCount++;
                            continue;
                        }
                        View ov = viewFor(ref[0], classBytesByInternalName, addedMethods, addedFields, rawCache,
                                viewCache);
                        if (!ov.found || ov.unreadable) {
                            atAbsentOwner++;
                            continue;
                        }
                        atChecked++;
                        if (!ov.fieldNames.contains(ref[1])) {
                            problems.add(label + "#" + m.name + " @" + value + " target=" + tgt + " names no field '"
                                    + ref[1] + "' on owner " + dotted(ref[0]));
                        }
                    } else if ("INVOKE".equals(value)) {
                        String[] ref = parseMemberTarget(tgt);
                        if (ref == null) {
                            atUnparsedCount++;
                            continue;
                        }
                        View ov = viewFor(ref[0], classBytesByInternalName, addedMethods, addedFields, rawCache,
                                viewCache);
                        if (!ov.found || ov.unreadable) {
                            atAbsentOwner++;
                            continue;
                        }
                        atChecked++;
                        boolean ok;
                        if ("<init>".equals(ref[1])) {
                            ok = ref[2] != null ? ov.ownConstructors.contains("<init>" + ref[2])
                                    : !ov.ownConstructors.isEmpty();
                        } else {
                            ok = ref[2] != null ? ov.methodDescs.contains(ref[1] + ref[2])
                                    : ov.methodNames.contains(ref[1]);
                        }
                        if (!ok) {
                            problems.add(label + "#" + m.name + " @INVOKE target=" + tgt
                                    + " names no matching method on owner " + dotted(ref[0]));
                        }
                    } else if ("NEW".equals(value)) {
                        String[] spec = parseNewTarget(tgt);
                        if (spec == null) {
                            atUnparsedCount++;
                            continue;
                        }
                        View cv = viewFor(spec[0], classBytesByInternalName, addedMethods, addedFields, rawCache,
                                viewCache);
                        if (!cv.found || cv.unreadable) {
                            atAbsentOwner++;
                            continue;
                        }
                        atChecked++;
                        boolean ok = spec[1] != null
                                ? cv.ownConstructors.contains("<init>" + spec[1])
                                : !cv.ownConstructors.isEmpty();
                        if (!ok) {
                            problems.add(label + "#" + m.name + " @NEW target=" + tgt
                                    + " names no matching constructor on class " + dotted(spec[0]));
                        }
                    }
                }
            }
            for (FieldSpec f : mi.fields) {
                if (!f.annoDescs.contains(SHADOW_DESC)) {
                    continue;
                }
                for (String ti : presentTargets) {
                    View v = viewFor(ti, classBytesByInternalName, addedMethods, addedFields, rawCache, viewCache);
                    shadowChecks++;
                    if (!shadowMemberExists(f.name, f.prefix, f.aliases, v.fieldNames)) {
                        problems.add(label + "#" + f.name + " field @Shadow names no field on target " + dotted(ti)
                                + " (tried base/aliases " + shadowNames(f.name, f.prefix, f.aliases) + ")");
                    }
                }
            }
        }
        int atNonMemberSelectors = atTotal - atChecked - atAbsentOwner - atUnparsedCount;
        return new Report(problems, mixinAnnotated, checkedMixins, targetInternals.size(), absentTargets, unreadableTargets,
                methodSelectors, overwriteMethods, shadowChecks, atTotal, atChecked, atAbsentOwner,
                atUnparsedCount, atNonMemberSelectors, atByValue);
    }

    private static boolean matchesOnView(String spec, View v) {
        return methodSpecMatchesTarget(spec, v.methodNames, v.methodDescs, v.ownConstructors);
    }

    private static Set<String> setFor(Map<String, Set<String>> map, String key) {
        Set<String> s = map.get(key);
        if (s == null) {
            s = new TreeSet<>();
            map.put(key, s);
        }
        return s;
    }

    private static String dotted(String internal) {
        return internal.replace('/', '.');
    }

    private static List<String> shadowNames(String name, String prefix, List<String> aliases) {
        String base = name;
        if (prefix != null && !prefix.isEmpty() && name.startsWith(prefix)) {
            base = name.substring(prefix.length());
        }
        List<String> out = new ArrayList<>();
        out.add(base);
        out.addAll(aliases);
        return out;
    }

    private static boolean isMethodSelectorHandler(Set<String> annos) {
        return annos.contains(INJECT_DESC) || annos.contains(REDIRECT_DESC) || annos.contains(MODIFY_ARG_DESC)
                || annos.contains(MODIFY_VAR_DESC) || annos.contains(MODIFY_CONST_DESC);
    }

    private static boolean isShadowOrHandler(Set<String> annos) {
        return isMethodSelectorHandler(annos) || annos.contains(SHADOW_DESC) || annos.contains(OVERWRITE_DESC);
    }

    private static boolean isFieldAt(String value) {
        return "FIELD".equals(value) || "GETFIELD".equals(value) || "PUTFIELD".equals(value)
                || "GETSTATIC".equals(value) || "PUTSTATIC".equals(value);
    }

    private static View viewFor(String internal, Function<String, byte[]> lookup,
                                Map<String, Set<String>> addedMethods, Map<String, Set<String>> addedFields,
                                Map<String, RawMembers> rawCache, Map<String, View> viewCache) {
        View cached = viewCache.get(internal);
        if (cached != null) {
            return cached;
        }
        RawMembers raw = rawFor(internal, lookup, rawCache, new HashSet<String>());
        View v = new View();
        v.found = raw.found;
        v.unreadable = raw.unreadable;
        v.methodNames.addAll(raw.methodNames);
        v.methodDescs.addAll(raw.methodDescs);
        v.fieldNames.addAll(raw.fieldNames);
        v.ownConstructors.addAll(raw.ownConstructors);
        if (raw.found && !raw.unreadable) {
            Set<String> chain = new TreeSet<>();
            collectHierarchy(internal, rawCache, lookup, chain, new HashSet<String>());
            for (String link : chain) {
                Set<String> am = addedMethods.get(link);
                if (am != null) {
                    for (String md : am) {
                        v.methodDescs.add(md);
                        v.methodNames.add(md.substring(0, md.indexOf('(')));
                    }
                }
                Set<String> af = addedFields.get(link);
                if (af != null) {
                    v.fieldNames.addAll(af);
                }
            }
        }
        viewCache.put(internal, v);
        return v;
    }

    private static void collectHierarchy(String internal, Map<String, RawMembers> rawCache,
                                         Function<String, byte[]> lookup, Set<String> into, Set<String> seen) {
        if (!seen.add(internal)) {
            return;
        }
        into.add(internal);
        RawMembers r = rawFor(internal, lookup, rawCache, new HashSet<String>());
        if (!r.found || r.unreadable) {
            return;
        }
        if (r.superInternal != null) {
            collectHierarchy(r.superInternal, rawCache, lookup, into, seen);
        }
        for (String itf : r.interfaces) {
            collectHierarchy(itf, rawCache, lookup, into, seen);
        }
    }

    private static RawMembers rawFor(String internal, Function<String, byte[]> lookup,
                                     Map<String, RawMembers> rawCache, Set<String> path) {
        RawMembers cached = rawCache.get(internal);
        if (cached != null) {
            return cached;
        }
        RawMembers out = new RawMembers();
        if (path.contains(internal) || path.size() > 128) {
            return out;
        }
        path.add(internal);
        if (internal.startsWith("java/")) {
            out = reflectTarget(internal);
        } else {
            byte[] b = lookup.apply(internal);
            if (b != null) {
                final RawMembers parsed = new RawMembers();
                try {
                    ClassReader cr = new ClassReader(b);
                    parsed.found = true;
                    parsed.superInternal = cr.getSuperName();
                    cr.accept(new ClassVisitor(Opcodes.ASM5) {
                        @Override public void visit(int version, int access, String name, String signature,
                                                    String superName, String[] interfaces) {
                            if (interfaces != null) {
                                parsed.interfaces.addAll(Arrays.asList(interfaces));
                            }
                        }
                        @Override public FieldVisitor visitField(int access, String name, String desc, String sig,
                                                                 Object val) {
                            parsed.fieldNames.add(name);
                            return null;
                        }
                        @Override public MethodVisitor visitMethod(int access, String name, String desc, String sig,
                                                                   String[] ex) {
                            parsed.methodNames.add(name);
                            parsed.methodDescs.add(name + desc);
                            if ("<init>".equals(name)) {
                                parsed.ownConstructors.add("<init>" + desc);
                            }
                            return null;
                        }
                    }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                    out = parsed;
                } catch (IllegalArgumentException ex) {
                    out.found = true;
                    out.unreadable = true;
                }
            }
        }
        if (!out.found) {
            path.remove(internal);
            rawCache.put(internal, out);
            return out;
        }

        Set<String> methods = new TreeSet<>(out.methodNames);
        Set<String> descs = new TreeSet<>(out.methodDescs);
        Set<String> fields = new TreeSet<>(out.fieldNames);
        if (out.superInternal != null) {
            RawMembers s = rawFor(out.superInternal, lookup, rawCache, path);
            if (s.found && !s.unreadable) {
                methods.addAll(s.methodNames);
                descs.addAll(s.methodDescs);
                fields.addAll(s.fieldNames);
            }
        }
        for (String itf : out.interfaces) {
            RawMembers s = rawFor(itf, lookup, rawCache, path);
            if (s.found && !s.unreadable) {
                methods.addAll(s.methodNames);
                descs.addAll(s.methodDescs);
                fields.addAll(s.fieldNames);
            }
        }
        // ownConstructors were computed before hierarchy merging and are never extended from parents
        RawMembers merged = new RawMembers();
        merged.found = true;
        merged.unreadable = out.unreadable;
        merged.superInternal = out.superInternal;
        merged.interfaces.addAll(out.interfaces);
        merged.methodNames.addAll(methods);
        merged.methodDescs.addAll(descs);
        merged.fieldNames.addAll(fields);
        merged.ownConstructors.addAll(out.ownConstructors);
        path.remove(internal);
        rawCache.put(internal, merged);
        return merged;
    }

    /** Non-initialising reflection used for {@code java.*} owners whose class-file version ASM 5 cannot read. */
    private static RawMembers reflectTarget(String internal) {
        RawMembers t = new RawMembers();
        try {
            Class<?> c = Class.forName(internal.replace('/', '.'), false, MixinTargetCheck.class.getClassLoader());
            t.found = true;
            if (c.getSuperclass() != null) {
                t.superInternal = c.getSuperclass().getName().replace('.', '/');
            }
            for (Class<?> itf : c.getInterfaces()) {
                t.interfaces.add(itf.getName().replace('.', '/'));
            }
            for (java.lang.reflect.Method m : c.getDeclaredMethods()) {
                t.methodNames.add(m.getName());
                t.methodDescs.add(m.getName() + methodDescriptor(m.getParameterTypes(), m.getReturnType()));
            }
            for (java.lang.reflect.Method m : c.getMethods()) {
                t.methodNames.add(m.getName());
                t.methodDescs.add(m.getName() + methodDescriptor(m.getParameterTypes(), m.getReturnType()));
            }
            for (Field f : c.getFields()) {
                t.fieldNames.add(f.getName());
            }
            for (Field f : c.getDeclaredFields()) {
                t.fieldNames.add(f.getName());
            }
            for (java.lang.reflect.Constructor<?> ctor : c.getConstructors()) {
                t.ownConstructors.add("<init>" + paramsDescriptor(ctor.getParameterTypes()) + "V");
            }
            for (java.lang.reflect.Constructor<?> ctor : c.getDeclaredConstructors()) {
                t.ownConstructors.add("<init>" + paramsDescriptor(ctor.getParameterTypes()) + "V");
            }
        } catch (Throwable ex) {
            t.found = false;
        }
        return t;
    }

    private static String paramsDescriptor(Class<?>[] params) {
        StringBuilder sb = new StringBuilder("(");
        for (Class<?> p : params) {
            sb.append(typeDescriptor(p));
        }
        return sb.append(')').toString();
    }

    private static String methodDescriptor(Class<?>[] params, Class<?> ret) {
        return paramsDescriptor(params) + typeDescriptor(ret);
    }

    private static String typeDescriptor(Class<?> c) {
        if (c.isArray()) {
            return c.getName().replace('.', '/');
        }
        if (!c.isPrimitive()) {
            return "L" + c.getName().replace('.', '/') + ";";
        }
        if (c == void.class) {
            return "V";
        }
        if (c == boolean.class) {
            return "Z";
        }
        if (c == byte.class) {
            return "B";
        }
        if (c == char.class) {
            return "C";
        }
        if (c == short.class) {
            return "S";
        }
        if (c == int.class) {
            return "I";
        }
        if (c == long.class) {
            return "J";
        }
        if (c == float.class) {
            return "F";
        }
        if (c == double.class) {
            return "D";
        }
        return "Ljava/lang/Object;";
    }

    private static boolean isMethodDescriptor(String desc) {
        if (desc == null || desc.length() < 3 || desc.charAt(0) != '(') {
            return false;
        }
        int i = 1;
        while (i < desc.length() && desc.charAt(i) != ')') {
            i = typeEnd(desc, i, false);
            if (i < 0) {
                return false;
            }
        }
        if (i >= desc.length() || desc.charAt(i) != ')') {
            return false;
        }
        int end = typeEnd(desc, i + 1, true);
        return end == desc.length();
    }

    /** Exclusive end of one JVM field/return type descriptor at {@code start}, or -1 if malformed. */
    private static int typeEnd(String s, int start, boolean allowVoid) {
        if (start >= s.length()) {
            return -1;
        }
        char c = s.charAt(start);
        if ("BCDFIJSZ".indexOf(c) >= 0) {
            return start + 1;
        }
        if (c == 'V') {
            return allowVoid ? start + 1 : -1;
        }
        if (c == '[') {
            int i = start;
            while (i < s.length() && s.charAt(i) == '[') {
                i++;
            }
            return typeEnd(s, i, false);
        }
        if (c == 'L') {
            int semi = s.indexOf(';', start + 1);
            return semi > start + 1 ? semi + 1 : -1;
        }
        return -1;
    }

    private static String[] parseMemberTarget(String target) {
        String s = target.trim();
        if (s.startsWith("L") && s.contains(";")) {
            int semi = s.indexOf(';');
            String owner = s.substring(1, semi);
            String rest = s.substring(semi + 1);
            int par = rest.indexOf('(');
            if (par >= 0) {
                int nameEnd = rest.indexOf(')');
                int retEnd = nameEnd < 0 ? -1 : typeEnd(rest, nameEnd + 1, true);
                if (par == 0 || retEnd < 0 || retEnd != rest.length()) {
                    return null;
                }
                return new String[]{owner, rest.substring(0, par), rest.substring(par, retEnd)};
            }
            int colon = rest.indexOf(':');
            String name = colon >= 0 ? rest.substring(0, colon) : rest;
            return name.isEmpty() || owner.isEmpty() ? null : new String[]{owner, name, null};
        }
        int par = s.indexOf('(');
        if (par >= 0) {
            String before = s.substring(0, par);
            int dot = before.lastIndexOf('.');
            if (dot <= 0 || dot + 1 >= before.length()) {
                return null;
            }
            int nameEnd = s.indexOf(')', par);
            int retEnd = nameEnd < 0 ? -1 : typeEnd(s, nameEnd + 1, true);
            if (retEnd < 0 || retEnd != s.length()) {
                return null;
            }
            return new String[]{before.substring(0, dot).replace('.', '/'), before.substring(dot + 1),
                    s.substring(par, retEnd)};
        }
        int dot = s.lastIndexOf('.');
        if (dot <= 0 || dot + 1 >= s.length()) {
            return null;
        }
        String owner = s.substring(0, dot).replace('.', '/');
        String rest = s.substring(dot + 1);
        int colon = rest.indexOf(':');
        String name = colon >= 0 ? rest.substring(0, colon) : rest;
        return name.isEmpty() ? null : new String[]{owner, name, null};
    }

    private static String[] parseNewTarget(String target) {
        String s = target.trim();
        int par = s.indexOf('(');
        if (par < 0) {
            if (s.startsWith("L") && s.endsWith(";")) {
                return new String[]{s.substring(1, s.length() - 1), null};
            }
            return s.isEmpty() ? null : new String[]{s.replace('.', '/'), null};
        }
        int closePar = s.indexOf(')', par);
        if (closePar < 0) {
            return null;
        }
        String params = s.substring(par, closePar + 1);
        if (!isMethodDescriptor(params + "V")) {
            return null;
        }
        String clsInternal;
        String restAfter = s.substring(closePar + 1).trim();
        if (restAfter.startsWith("L") && restAfter.endsWith(";")) {
            clsInternal = restAfter.substring(1, restAfter.length() - 1);
        } else if (restAfter.isEmpty()) {
            return null;
        } else {
            clsInternal = restAfter.replace('.', '/');
        }
        return new String[]{clsInternal, params + "V"};
    }

    private static MixinInfo parseMixin(byte[] bytes) {
        ClassReader cr = new ClassReader(bytes);
        final MixinInfo info = new MixinInfo();
        info.internal = cr.getClassName();
        info.fqn = info.internal.replace('/', '.');
        cr.accept(new ClassVisitor(Opcodes.ASM5) {
            @Override public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
                if (MIXIN_DESC.equals(descriptor)) {
                    info.hasMixin = true;
                    return new AnnotationVisitor(Opcodes.ASM5) {
                        @Override public void visit(String name, Object value) {
                            addMixinTarget(info, value);
                        }
                        @Override public AnnotationVisitor visitArray(String name) {
                            return new AnnotationVisitor(Opcodes.ASM5) {
                                @Override public void visit(String n, Object value) {
                                    addMixinTarget(info, value);
                                }
                            };
                        }
                    };
                }
                return null;
            }

            @Override public FieldVisitor visitField(int access, String name, String descriptor, String signature,
                                                     Object value) {
                final FieldSpec f = new FieldSpec();
                f.name = name;
                f.desc = descriptor;
                return new FieldVisitor(Opcodes.ASM5) {
                    @Override public AnnotationVisitor visitAnnotation(String d, boolean v) {
                        f.annoDescs.add(d);
                        if (SHADOW_DESC.equals(d)) {
                            return new AnnotationVisitor(Opcodes.ASM5) {
                                @Override public void visit(String n, Object val) {
                                    if ("prefix".equals(n) && val instanceof String) {
                                        f.prefix = (String) val;
                                    }
                                }
                                @Override public AnnotationVisitor visitArray(String n) {
                                    if (!"aliases".equals(n)) {
                                        return null;
                                    }
                                    return new AnnotationVisitor(Opcodes.ASM5) {
                                        @Override public void visit(String x, Object val) {
                                            if (val instanceof String) {
                                                f.aliases.add((String) val);
                                            }
                                        }
                                    };
                                }
                            };
                        }
                        return null;
                    }
                    @Override public void visitEnd() {
                        info.fields.add(f);
                    }
                };
            }

            @Override public MethodVisitor visitMethod(int access, String name, String descriptor, String signature,
                                                       String[] exceptions) {
                final MethodSpec m = new MethodSpec();
                m.name = name;
                m.desc = descriptor;
                return new MethodVisitor(Opcodes.ASM5) {
                    @Override public AnnotationVisitor visitAnnotation(String d, boolean v) {
                        m.annoDescs.add(d);
                        if (!d.startsWith(MIXIN_PKG)) {
                            return null;
                        }
                        final boolean isShadow = SHADOW_DESC.equals(d);
                        return new AnnotationVisitor(Opcodes.ASM5) {
                            @Override public void visit(String n, Object val) {
                                if ("method".equals(n) && val instanceof String) {
                                    m.methodAttr = (String) val;
                                }
                                if (isShadow && "prefix".equals(n) && val instanceof String) {
                                    m.shadowPrefix = (String) val;
                                }
                            }

                            @Override public AnnotationVisitor visitArray(String n) {
                                if ("method".equals(n)) {
                                    m.hasMethodArray = true;
                                    return new AnnotationVisitor(Opcodes.ASM5) {
                                        @Override public void visit(String x, Object val) {
                                            if (val instanceof String) {
                                                m.methodArray.add((String) val);
                                            }
                                        }
                                    };
                                }
                                if (isShadow && "aliases".equals(n)) {
                                    return new AnnotationVisitor(Opcodes.ASM5) {
                                        @Override public void visit(String x, Object val) {
                                            if (val instanceof String) {
                                                m.shadowAliases.add((String) val);
                                            }
                                        }
                                    };
                                }
                                return new AtTreeVisitor(m.ats, false);
                            }

                            @Override public AnnotationVisitor visitAnnotation(String n, String ad) {
                                return new AtTreeVisitor(m.ats, AT_DESC.equals(ad));
                            }
                        };
                    }
                    @Override public void visitEnd() {
                        info.methods.add(m);
                    }
                };
            }
        }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return info;
    }

    private static void addMixinTarget(MixinInfo info, Object value) {
        if (value instanceof Type) {
            Type t = (Type) value;
            info.targetsInternal.add(t.getSort() == Type.OBJECT ? t.getInternalName()
                    : t.getClassName().replace('.', '/'));
        } else if (value instanceof String) {
            String s = (String) value;
            info.targetsInternal.add(s.indexOf('/') >= 0 ? s : s.replace('.', '/'));
        }
    }

    /** Collects every nested {@code @At} (single or inside arrays, e.g. {@code at = {...}} or {@code slice}). */
    private static final class AtTreeVisitor extends AnnotationVisitor {
        private final List<String[]> sink;
        private final boolean isAt;
        private String value;
        private String target;

        AtTreeVisitor(List<String[]> sink, boolean isAt) {
            super(Opcodes.ASM5);
            this.sink = sink;
            this.isAt = isAt;
        }

        @Override public void visit(String name, Object val) {
            if (isAt) {
                if ("value".equals(name) && val instanceof String) {
                    value = (String) val;
                }
                if ("target".equals(name) && val instanceof String) {
                    target = (String) val;
                }
            }
        }

        @Override public AnnotationVisitor visitAnnotation(String name, String desc) {
            return new AtTreeVisitor(sink, AT_DESC.equals(desc));
        }

        @Override public AnnotationVisitor visitArray(String name) {
            return new AtTreeVisitor(sink, false);
        }

        @Override public void visitEnd() {
            if (isAt) {
                sink.add(new String[]{value, target});
            }
        }
    }
}
