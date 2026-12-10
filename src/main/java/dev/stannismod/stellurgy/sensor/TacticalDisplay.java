package dev.stannismod.stellurgy.sensor;

import dev.stannismod.stellurgy.api.sensor.PictureContact;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.math.Vec3d;

import java.util.List;

/** The information boundary of the tactical instrument; no target objects enter this format. */
public final class TacticalDisplay {
    private TacticalDisplay() { }

    public static NBTTagCompound write(List<PictureContact> contacts, long tick, String playerDesignation,
                                       String automaticAcquisition) {
        return writeWithProvenance(contacts, tick, playerDesignation,
                dev.stannismod.stellurgy.api.sensor.OrderProvenance.PLAYER, automaticAcquisition);
    }

    public static NBTTagCompound writeWithProvenance(List<PictureContact> contacts, long tick, String explicitDesignation,
            dev.stannismod.stellurgy.api.sensor.OrderProvenance provenance, String automaticAcquisition) {
        NBTTagCompound tag = new NBTTagCompound();
        NBTTagList rows = new NBTTagList();
        boolean designationPresent = false;
        for (PictureContact contact : contacts) {
            designationPresent |= contact.subjectId.equals(explicitDesignation);
            NBTTagCompound row = new NBTTagCompound();
            row.setString("key", contact.subjectId);
            Vec3d point = contact.track.getPosition();
            row.setDouble("x", point.x);
            row.setDouble("y", point.y);
            row.setDouble("z", point.z);
            row.setString("class", contact.classification.name());
            row.setDouble("quality", contact.track.getQuality());
            row.setLong("age", Math.max(0, tick - contact.observedTick));
            row.setString("designation", contact.subjectId.equals(explicitDesignation)
                    ? java.util.Objects.requireNonNull(provenance).name().toLowerCase(java.util.Locale.ROOT)
                    : explicitDesignation == null && contact.subjectId.equals(automaticAcquisition) ? "sensor" : "none");
            rows.appendTag(row);
        }
        tag.setTag("contacts", rows);
        tag.setBoolean("designationLost", explicitDesignation != null && !designationPresent);
        return tag;
    }

    /** Range and angles in the viewer's orthonormal basis: right, up, forward. */
    public static double[] relative(Vec3d point, Vec3d eye, Vec3d forward, Vec3d up) {
        Vec3d f = forward.scale(1 / Math.sqrt(forward.lengthSquared()));
        Vec3d cross = f.crossProduct(up);
        Vec3d right = cross.scale(1 / Math.sqrt(cross.lengthSquared()));
        Vec3d u = right.crossProduct(f);
        Vec3d delta = point.subtract(eye);
        double x = delta.dotProduct(right);
        double y = delta.dotProduct(u);
        double z = delta.dotProduct(f);
        return new double[]{Math.sqrt(delta.lengthSquared()), Math.toDegrees(Math.atan2(x, z)),
                Math.toDegrees(Math.atan2(y, Math.hypot(x, z)))};
    }

    /** Qualitative width in display pixels, not a claimed error radius in the world. */
    public static int markHalfWidth(double quality) {
        return 1 + (int) Math.ceil(4 * (1 - Math.max(0, Math.min(1, quality))));
    }
}
