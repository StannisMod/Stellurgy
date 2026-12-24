package dev.stannismod.stellurgy.test.client;

import dev.stannismod.stellurgy.tile.TileNavigationComputer;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.BlockPos;

/**
 * Arranges the forecast states a live {@code NavForecastBox} needs, by writing the INPUT snapshot
 * NBT on the open test fixture's client tile and letting the whole real pipeline run unmodified.
 *
 * <p>The panel's wrap, its visible-line slice, its scrollbar and the scroll model's offsets can
 * only be exercised on the live widget, and the screen recomputes {@code forecastBox
 * .setForecastLines(...)} from the client tile's {@code navForecastData} every frame — so writing
 * into the widget directly would be overwritten on the very next frame. This class therefore
 * writes the snapshot the pipeline READS, through the tile's own lossless NBT round trip: the
 * original compound is taken with {@code writeToNBT}, its {@code navForecastData} member is
 * replaced, and the whole compound is handed back with {@code readFromNBT}, so position and every
 * other field round-trip unchanged and only the forecast input moves.</p>
 *
 * <p>Arrangement, never an act: it constructs state a mechanics fixture owns on the client and
 * never performs a player's input. Zero static fields — every value below is written through
 * NBT method calls, so nothing here puts a field anywhere.</p>
 */
public final class NavForecastArrangement {

    private NavForecastArrangement() {
    }

    /**
     * Apply forecast {@code mode} to the navigation computer at the given CLIENT-SIDE position.
     *
     * <p>Mode 0 is a multi-line hyperspace advisory: every flag that gates a line is on and every
     * number is wide enough that the 186 px wrap must fold the ladder past the panel's 8 visible
     * lines, which is the state the scroll and the scrollbar exist for. Mode 1 is a direct
     * crossing ready to jump: the direct-mode lines replace the ETA/energy/hull ladder and the
     * verdict is the ready one. Mode 2 is the off-ship console: one hard not-on-ship line and no
     * scrollbar at all.</p>
     *
     * @return 1, so the bridge's {@code invoke_static_int} reply carries a value
     */
    public static int applyForecastMode(int x, int y, int z, int mode) {
        Object tile = Minecraft.getMinecraft().world
                .getTileEntity(new BlockPos(x, y, z));
        if (!(tile instanceof TileNavigationComputer)) {
            throw new IllegalStateException("no navigation computer stands at " + x + " " + y + " "
                    + z + " on the client, so a forecast snapshot has nowhere to land (found "
                    + (tile == null ? "no tile entity" : tile.getClass().getName()) + ")");
        }
        TileNavigationComputer nav = (TileNavigationComputer) tile;
        NBTTagCompound snap = new NBTTagCompound();
        if (mode == 0) {
            // Hyperspace advisory: long numbers are the point — the wrapped physical line count
            // must clear the panel's 8 visible lines with margin, or the scroll this arranges for
            // has nothing to scroll. The verdict key is a JumpGate string with no format argument,
            // so formatting it on a live locale is safe.
            snap.setBoolean("linked", true);
            snap.setLong("drivePower", 123456789012345L);
            snap.setLong("capCharge", 987654321098765L);
            snap.setLong("burstCost", 999999999999999L);
            snap.setInteger("capCount", 12345);
            snap.setLong("capCapacity", 888888888888888L);
            snap.setBoolean("hasCooldown", true);
            snap.setLong("cooldownSec", 987654321L);
            snap.setBoolean("hasTarget", true);
            snap.setBoolean("directCrossing", false);
            snap.setBoolean("hasEta", true);
            snap.setLong("etaSec", 123456789L);
            snap.setBoolean("hasFlightCost", true);
            snap.setLong("storedEnergy", 111111111111111L);
            snap.setLong("flightCost", 222222222222222L);
            snap.setBoolean("hasHullExposed", true);
            snap.setLong("uncoveredBlocks", 123456L);
            snap.setString("verdictKey", "msg.jumpgate.energyshortfall");
            snap.setInteger("verdictTone", 1);
        } else if (mode == 1) {
            // Direct crossing, ready: the same drive and capacitor numbers (the burst line is the
            // direct mode's price), none of the transit-only flags, and the ready verdict.
            snap.setBoolean("linked", true);
            snap.setLong("drivePower", 123456789012345L);
            snap.setLong("capCharge", 987654321098765L);
            snap.setLong("burstCost", 999999999999999L);
            snap.setInteger("capCount", 12345);
            snap.setLong("capCapacity", 888888888888888L);
            snap.setBoolean("hasCooldown", false);
            snap.setLong("cooldownSec", 0L);
            snap.setBoolean("hasTarget", true);
            snap.setBoolean("directCrossing", true);
            snap.setBoolean("hasEta", false);
            snap.setLong("etaSec", 0L);
            snap.setBoolean("hasFlightCost", false);
            snap.setLong("storedEnergy", 0L);
            snap.setLong("flightCost", 0L);
            snap.setBoolean("hasHullExposed", false);
            snap.setLong("uncoveredBlocks", 0L);
            snap.setString("verdictKey", "msg.navcomputer.ready");
            snap.setInteger("verdictTone", 0);
        } else if (mode == 2) {
            // Off the ship: exactly the one hard line the forecast law allows an unlinked console,
            // and no numbers at all — a console with nothing to report must not invent any.
            snap.setBoolean("linked", false);
            snap.setString("verdictKey", "msg.navcomputer.notonship");
            snap.setInteger("verdictTone", 2);
        } else {
            throw new IllegalArgumentException("unknown forecast mode " + mode
                    + " (0 hyperspace advisory, 1 direct ready, 2 off-ship)");
        }
        // The lossless round trip: everything the tile already holds is written out and read back
        // unchanged, and only the forecast input member is replaced. The server's own snapshot is
        // untouched (this runs on the client thread), and the server only pushes a new one when
        // its own recompute differs from what it last pushed — so the arranged client snapshot
        // stands until the test replaces it.
        NBTTagCompound full = nav.writeToNBT(new NBTTagCompound());
        full.setTag("navForecastData", snap);
        nav.readFromNBT(full);
        return 1;
    }
}
