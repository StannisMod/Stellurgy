package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.tile.multiblock.TileObservatory;
import dev.stannismod.stellurgy.universe.RegionScan;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The observatory's survey as two events: the instrument was AIMED, and the picture ADVANCED.
 *
 * <h2>{@code region_scan_begun}</h2>
 *
 * <p>An operator's aim, in production's own verdict. {@code beginRegionScan} answers {@code true}
 * exactly when a survey is now in flight and {@code false} when it refused — on the client, with no
 * origin to aim FROM, or with a region no survey can walk. Read at the method's RETURN so every
 * exit is one record, and the verdict is the return value itself rather than a re-derivation. The
 * tests used to ask {@code getActiveScan() != null} in a loop, which cannot say whether the aim was
 * refused or merely not yet taken.</p>
 *
 * <h2>{@code region_scan_advanced}</h2>
 *
 * <p>One batch of looks written. {@code completeRegionScanIfDue} is called from the tile's every
 * server tick and returns early far more often than it resolves anything — no scan, no crystal,
 * nothing due, not enough distance data — so it is a chatty seam and only the CHANGE is recorded:
 * the survey object is immutable and every resolved batch replaces it (or drops it on completion),
 * so a snapshot of the shadowed {@code activeScan} and {@code lastScanDiscoveries} taken at HEAD
 * and compared at RETURN is the edge. {@code complete} is whether the instrument is idle again
 * afterwards, which is production's own "the survey is finished" — the reference is nulled at the
 * same place the operator's progress bar goes green.</p>
 *
 * <h2>Side and silence</h2>
 *
 * <p>Both seams are server-only by production's own guards ({@code world.isRemote} refuses the
 * aim; the tick calls the completion only on the server), routed by the calling thread so a client
 * call, should one ever reach the aim, lands in the client log as a refusal rather than being
 * dropped. SILENT about: a passive sweep ({@code beginPassiveSweep} is a separate seam and is not
 * recorded here), an abort ({@code abortRegionScan}), a survey held for want of a crystal, a step
 * stalled on distance data, and the obscured-look count — none of those changes the two shadowed
 * fields, so none produces a record. A survey resolved whole on its first completion pass (the
 * research switch off, so every cell is due at once) is one {@code region_scan_begun} then, on the
 * tile's next server tick, one {@code region_scan_advanced} with {@code complete:true} — the aim
 * never runs the completion itself.</p>
 *
 * <h2>{@code crystal_deposited}</h2>
 *
 * <p>The Deposit button's work DONE: {@code uploadCrystalHere} returned, and the crystal's addresses
 * are now this body's knowledge. Taken at RETURN with production's own {@code {landed, total}}, so
 * a deposit that taught nothing (every address without a world) is a record with
 * {@code landed:0} rather than a silence. SILENT about the button packet that did not reach the
 * handler, and about a deposit made by any caller but this method.</p>
 */
@Mixin(TileObservatory.class)
public abstract class MixinTileObservatoryEvents {

    @Inject(method = "useNetworkData", at = @At("RETURN"), require = 1)
    private void stellurgyTest$asteroidRequest(net.minecraft.entity.player.EntityPlayer player,
            net.minecraftforge.fml.relauncher.Side side, byte id, net.minecraft.nbt.NBTTagCompound payload,
            CallbackInfo ci) {
        if (id < 11 || id > 16) return;
        TileObservatory self = (TileObservatory) (Object) this;
        net.minecraft.nbt.NBTTagCompound saved = self.writeToNBT(new net.minecraft.nbt.NBTTagCompound());
        TestTrace.recordHere("observatory_request_applied", "\"pos\":\"" + stellurgyTest$xyz(self)
                + "\",\"dim\":" + self.getWorld().provider.getDimension() + ",\"id\":" + id + ",\"seed\":" + saved.getLong("lastSeed")
                + ",\"selection\":" + saved.getInteger("lastButton")
                + ",\"inputCount\":" + self.getStackInSlot(1).getCount()
                + ",\"open\":" + saved.getBoolean("isOpen") + ",\"complete\":" + self.isComplete()
                + ",\"energy\":" + self.getBatteries().getUniversalEnergyStored()
                + ",\"daytime\":" + self.getWorld().isDaytime() + ",\"raining\":" + self.getWorld().isRaining()
                + ",\"seesSky\":" + self.getWorld().canBlockSeeSky(self.getPos().up())
                + ",\"enabled\":" + self.getMachineEnabled() + ",\"worldTime\":" + self.getWorld().getWorldTime()
                + ",\"skyTop\":" + self.getWorld().getHeight(self.getPos()).getY()
                + ",\"outputEmpty\":" + self.getStackInSlot(2).isEmpty());
    }

    @org.spongepowered.asm.mixin.injection.Redirect(method = "getModules", at = @At(value = "INVOKE",
            target = "Ldev/stannismod/stellurgy/util/Asteroid;getHarvest(JF)Ljava/util/List;"), require = 1)
    private java.util.List<dev.stannismod.stellurgy.util.Asteroid.StackEntry> stellurgyTest$composition(
            dev.stannismod.stellurgy.util.Asteroid asteroid, long seed, float uncertainty) {
        TileObservatory self = (TileObservatory) (Object) this;
        TestTrace.recordHere("observatory_composition_requested", "\"pos\":\"" + stellurgyTest$xyz(self)
                + "\",\"dim\":" + self.getWorld().provider.getDimension() + ",\"asteroid\":\"" + TestTrace.json(asteroid.ID) + "\",\"baseMissing\":" + (asteroid.baseStack == null));
        return asteroid.getHarvest(seed, uncertainty);
    }

    private static final String INSTRUMENT = "observatory_events";

    @Shadow private RegionScan activeScan;
    @Shadow private int lastScanDiscoveries;

    /** What the completion pass saw on entry — compared at its return so only a change is kept. */
    private RegionScan stellurgyTest$scanAtHead;
    private int stellurgyTest$discoveriesAtHead;

    @Inject(method = "beginRegionScan", at = @At("RETURN"))
    private void stellurgyTest$scanBegun(int dirX, int dirY, int dirZ, int distanceSteps,
                                  CallbackInfoReturnable<Boolean> cir) {
        TestTrace.instrumentHere(INSTRUMENT);
        TileObservatory self = (TileObservatory) (Object) this;
        TestTrace.recordHere("region_scan_begun", "\"pos\":\"" + stellurgyTest$xyz(self)
                + "\",\"dir\":\"" + dirX + "," + dirY + "," + dirZ
                + "\",\"distanceSteps\":" + distanceSteps
                + ",\"accepted\":" + cir.getReturnValue());
    }

    @Inject(method = "completeRegionScanIfDue", at = @At("HEAD"))
    private void stellurgyTest$completionEntered(CallbackInfo ci) {
        TestTrace.instrumentHere(INSTRUMENT);
        stellurgyTest$scanAtHead = activeScan;
        stellurgyTest$discoveriesAtHead = lastScanDiscoveries;
    }

    // RETURN, not TAIL: the method has four early exits and the record must be taken on every one
    // of them, because the comparison — not the exit — decides whether anything is said. No local
    // is captured, so the early-exit LVT trap does not apply.
    @Inject(method = "completeRegionScanIfDue", at = @At("RETURN"))
    private void stellurgyTest$completionLeft(CallbackInfo ci) {
        boolean scanChanged = activeScan != stellurgyTest$scanAtHead;
        boolean discoveriesChanged = lastScanDiscoveries != stellurgyTest$discoveriesAtHead;
        if (!scanChanged && !discoveriesChanged) {
            return;
        }
        TileObservatory self = (TileObservatory) (Object) this;
        // `cellsDone` is the scan's OWN count, not a reading taken from outside between two steps,
        // so a reader asking "did the sweep advance monotonically" reads every step of it.
        //
        // The completing step needs the other branch and it is not a guess. `completeRegionScanIfDue`
        // resolves its batch, then assigns `activeScan = advanced(...)` and drops the reference under
        // `if (activeScan.isComplete())` and nowhere else in the method — and `isComplete()` IS
        // `cellsDone >= totalCells` (RegionScan.isComplete). So a null reference at this RETURN, with
        // a scan present at the HEAD, says the finished scan had resolved every cell of its region;
        // the count reported is that region's size, taken off the scan the method entered with,
        // whose `totalCells` an `advanced()` never changes.
        //
        // The branch this replaces wrote -1 here, which no reader could tell from a count, and the
        // test that consumed it skipped those records — so the sweep could only ever be seen to
        // reach one batch short of its region and its "it swept the whole region" assertion could
        // not pass at all.
        int reached = activeScan != null ? activeScan.cellsDone()
                : (stellurgyTest$scanAtHead != null ? stellurgyTest$scanAtHead.totalCells() : 0);
        TestTrace.recordHere("region_scan_advanced", "\"pos\":\"" + stellurgyTest$xyz(self)
                + "\",\"discoveries\":" + lastScanDiscoveries
                + ",\"cellsDone\":" + reached
                + ",\"complete\":" + (activeScan == null));
    }

    @Inject(method = "uploadCrystalHere", at = @At("RETURN"))
    private void stellurgyTest$crystalDeposited(CallbackInfoReturnable<int[]> cir) {
        TestTrace.instrumentHere(INSTRUMENT);
        TileObservatory self = (TileObservatory) (Object) this;
        int[] result = cir.getReturnValue();
        TestTrace.recordHere("crystal_deposited", "\"pos\":\"" + stellurgyTest$xyz(self)
                + "\",\"landed\":" + (result == null ? -1 : result[0])
                + ",\"total\":" + (result == null ? -1 : result[1]));
    }

    private static String stellurgyTest$xyz(TileObservatory tile) {
        if (tile.getPos() == null) {
            return "null";
        }
        return tile.getPos().getX() + "," + tile.getPos().getY() + "," + tile.getPos().getZ();
    }
}
