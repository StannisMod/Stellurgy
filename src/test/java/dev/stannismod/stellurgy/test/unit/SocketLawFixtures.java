package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.client.render.socket.SizeClass;
import dev.stannismod.stellurgy.client.render.socket.SocketSpec;
import net.minecraft.util.EnumFacing;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Shared file/math fixtures for socket composition law tests. Holds no static fields. */
public final class SocketLawFixtures {

    private SocketLawFixtures() {
    }

    public static String[] lowers() {
        return new String[]{"motor", "advancedmotor", "enhancedmotor", "elitemotor"};
    }

    public static String[] bands() {
        return new String[]{"V0", "V1", "V2", "V3"};
    }

    public static String[] dirs() {
        return new String[]{"north", "south", "west", "east"};
    }

    public static EnumFacing[] horizFronts() {
        return new EnumFacing[]{EnumFacing.NORTH, EnumFacing.SOUTH, EnumFacing.WEST, EnumFacing.EAST};
    }

    public static Path repoRoot() {
        Path cur = Paths.get("").toAbsolutePath().normalize();
        for (int i = 0; i < 8 && cur != null; i++) {
            if (Files.isRegularFile(cur.resolve("build.gradle"))
                    && Files.isDirectory(cur.resolve("src/main/resources"))) {
                return cur;
            }
            cur = cur.getParent();
        }
        throw new IllegalStateException("repo root with build.gradle and src/main/resources not found");
    }

    public static String readRes(String relUnderResources) {
        Path p = repoRoot().resolve("src/main/resources").resolve(relUnderResources);
        try {
            return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("cannot read resource text " + p, e);
        }
    }

    public static int countObjFaceLines(String objText) {
        int c = 0;
        for (String line : objText.split("\\r?\\n")) {
            String s = line.trim();
            if (s.startsWith("f ") || s.startsWith("f\t")) {
                c++;
            }
        }
        return c;
    }

    public static SocketSpec motorSocket(String id, List<String> roles, SizeClass sizeClass) {
        return new SocketSpec(id, "CHASSIS", new int[]{1, 0, 1}, new double[]{0.25, 0.5, 0.75},
                new double[]{0, 0, 1}, new double[]{0, 1, 0}, sizeClass.name(),
                new double[]{0, 0, 0}, new double[]{1, 1, 1}, roles);
    }

    public static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    public static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    public static double norm(double[] v) {
        return Math.sqrt(dot(v, v));
    }

    public static double[] unit(double[] v) {
        double n = norm(v);
        return new double[]{v[0] / n, v[1] / n, v[2] / n};
    }

    public static double[] ry(double deg, double[] v) {
        double a = Math.toRadians(deg);
        double c = Math.cos(a), s = Math.sin(a);
        return new double[]{c * v[0] + s * v[2], v[1], -s * v[0] + c * v[2]};
    }

    public static double[] rx(double deg, double[] v) {
        double a = Math.toRadians(deg);
        double c = Math.cos(a), s = Math.sin(a);
        return new double[]{v[0], c * v[1] - s * v[2], s * v[1] + c * v[2]};
    }

    public static boolean closeVec(double[] a, double[] b, double eps) {
        if (a == null || b == null || a.length != b.length) {
            return false;
        }
        for (int i = 0; i < a.length; i++) {
            if (Math.abs(a[i] - b[i]) > eps) {
                return false;
            }
        }
        return true;
    }

    public static int[] frontOffsets(EnumFacing f) {
        if (f == EnumFacing.EAST) {
            return new int[]{1, 0};
        }
        if (f == EnumFacing.WEST) {
            return new int[]{-1, 0};
        }
        if (f == EnumFacing.SOUTH) {
            return new int[]{0, 1};
        }
        if (f == EnumFacing.NORTH) {
            return new int[]{0, -1};
        }
        return new int[]{0, 0};
    }

    public static List<String> distinct(List<String> in) {
        return new ArrayList<String>(new LinkedHashSet<String>(in));
    }

    public static boolean hasTag(List<String> problems, String stem, String tag) {
        boolean found = false;
        for (String p : problems) {
            if (!found && p != null && p.startsWith(stem + ":") && p.contains(tag)) {
                found = true;
            }
        }
        return found;
    }

    public static Set<String> collectTagsForStem(List<String> problems, String stem, String[] knownTags) {
        Set<String> out = new LinkedHashSet<String>();
        for (String t : knownTags) {
            if (hasTag(problems, stem, t)) {
                out.add(t);
            }
        }
        return out;
    }

    public static boolean hasProblemWith(List<String> problems, String prefix, String needle) {
        boolean found = false;
        for (String p : problems) {
            if (!found && p != null && p.contains(prefix) && p.contains(needle)) {
                found = true;
            }
        }
        return found;
    }
}
