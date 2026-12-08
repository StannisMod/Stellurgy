package dev.stannismod.stellurgy.ship.decision;

import dev.stannismod.stellurgy.api.sensor.SensorMode;
import dev.stannismod.stellurgy.ship.guidance.MotionIntent;
import dev.stannismod.stellurgy.ship.intent.ShipVerb;
import java.util.Objects;

/** Extensible names over ordinary command compositions, not an executable scripting language. */
public final class DecisionBehaviour {
    public enum Motion { RETAIN, GO_TO_CONTACT, HOLD_CONTACT, HOLD_POSITION, ROUTE }
    public enum Weapons { RETAIN, HOLD_FIRE, ENGAGE }
    public enum Classification { RETAIN, MARK_HOSTILE }
    public final String name;
    public final Motion motion;
    public final double rangeBlocks;
    public final MotionIntent route;
    public final Weapons weapons;
    public final Classification classification;
    public final long maximumContactAgeTicks;
    /** Null explicitly means leave the sensor slot untouched. */
    public final SensorMode sensors;

    public DecisionBehaviour(String name, Motion motion, double rangeBlocks, MotionIntent route,
                             Weapons weapons, SensorMode sensors, Classification classification, long maximumContactAgeTicks) {
        if (name == null || !name.matches("[a-z0-9_.-]+:[a-z0-9_./-]+"))
            throw new IllegalArgumentException("behaviour needs a namespaced name");
        if (!Double.isFinite(rangeBlocks) || rangeBlocks < 0 || (motion == Motion.ROUTE) != (route != null))
            throw new IllegalArgumentException("invalid motion parameters");
        this.name = name;
        this.motion = Objects.requireNonNull(motion);
        this.rangeBlocks = rangeBlocks;
        this.route = route;
        this.weapons = Objects.requireNonNull(weapons);
        this.sensors = sensors;
        this.classification = Objects.requireNonNull(classification);
        if (maximumContactAgeTicks < 0) throw new IllegalArgumentException("negative observation age");
        this.maximumContactAgeTicks = maximumContactAgeTicks;
    }

    public boolean requiresContact() {
        return motion == Motion.GO_TO_CONTACT || motion == Motion.HOLD_CONTACT || weapons == Weapons.ENGAGE
                || classification == Classification.MARK_HOSTILE;
    }

    /** The actual command words, independent of contact binding or the console button's label. */
    public java.util.Set<ShipVerb> verbs() {
        java.util.EnumSet<ShipVerb> verbs = java.util.EnumSet.noneOf(ShipVerb.class);
        switch (motion) {
            case RETAIN: break;
            case GO_TO_CONTACT: verbs.add(ShipVerb.GO_TO); break;
            case HOLD_CONTACT: case HOLD_POSITION: verbs.add(ShipVerb.HOLD); break;
            case ROUTE: verbs.add(route.kind()); break;
            default: throw new AssertionError(motion);
        }
        switch (weapons) {
            case RETAIN: break;
            case ENGAGE: verbs.add(ShipVerb.ENGAGE); break;
            case HOLD_FIRE: verbs.add(ShipVerb.HOLD_FIRE); break;
            default: throw new AssertionError(weapons);
        }
        if (sensors != null) verbs.add(ShipVerb.SCAN);
        return java.util.Collections.unmodifiableSet(verbs);
    }

    net.minecraft.nbt.NBTTagCompound write() {
        net.minecraft.nbt.NBTTagCompound tag = new net.minecraft.nbt.NBTTagCompound();
        tag.setString("name", name);
        tag.setString("motion", motion.name());
        tag.setDouble("rangeBlocks", rangeBlocks);
        tag.setString("weapons", weapons.name());
        tag.setString("classification", classification.name());
        tag.setLong("maximumContactAgeTicks", maximumContactAgeTicks);
        if (sensors != null) tag.setString("sensors", sensors.name());
        if (route != null) {
            net.minecraft.nbt.NBTTagCompound saved = new net.minecraft.nbt.NBTTagCompound();
            route.writeToNBT(saved);
            tag.setTag("route", saved);
        }
        return tag;
    }

    static DecisionBehaviour read(net.minecraft.nbt.NBTTagCompound tag) {
        if (!tag.hasKey("rangeBlocks", 6) || !tag.hasKey("maximumContactAgeTicks", 4))
            throw new IllegalArgumentException("saved behaviour lacks explicit range or age");
        Motion motion = Motion.valueOf(tag.getString("motion"));
        return new DecisionBehaviour(tag.getString("name"), motion, tag.getDouble("rangeBlocks"),
                tag.hasKey("route", 10) ? MotionIntent.readFromNBT(tag.getCompoundTag("route")) : null,
                Weapons.valueOf(tag.getString("weapons")),
                tag.hasKey("sensors", 8) ? SensorMode.valueOf(tag.getString("sensors")) : null,
                Classification.valueOf(tag.getString("classification")), tag.getLong("maximumContactAgeTicks"));
    }
}
