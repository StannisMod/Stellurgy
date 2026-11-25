package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.projectile.ShotRegistry;
import net.minecraft.nbt.NBTTagCompound;
import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * An impact identity is handed out once, and the damage service's refusal of duplicates is only as
 * good as that.
 *
 * <p>This is a one-line property with an expensive failure. The duplicate memory answers a repeated
 * identity by handing the whole budget back, so a round whose identity somebody else already spent
 * bores nothing, marks nothing and flies on — through a stone wall, at full speed, with its budget
 * untouched. Nothing above it can tell that apart from a clean miss, which is why the property is
 * pinned here rather than left to be noticed downrange.</p>
 *
 * <p>What is deliberately NOT pinned: the numbers themselves, or that they are consecutive. The
 * contract is uniqueness and never rewinding; any two identities that differ satisfy it.</p>
 */
public class ImpactIdentityTest {

    /**
     * INV-SHOT-12 through real admission and serialization; movement wiring is observed on the server.
     */
    @Test
    @dev.stannismod.stellurgy.test.contract.Pins("INV-SHOT-12")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "Shot#writeToNBT",
            at = "nbt.setDouble(\"launchX\", launchOrigin.x);", replacedBy = "nbt.setDouble(\"launchX\", 0);",
            fails = "INV-SHOT-12 format X", on = "2026-11-04")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "Shot#writeToNBT",
            at = "nbt.setDouble(\"launchY\", launchOrigin.y);", replacedBy = "nbt.setDouble(\"launchY\", 0);",
            fails = "INV-SHOT-12 format Y", on = "2026-11-04")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "Shot#writeToNBT",
            at = "nbt.setDouble(\"launchZ\", launchOrigin.z);", replacedBy = "nbt.setDouble(\"launchZ\", 0);",
            fails = "INV-SHOT-12 format Z", on = "2026-11-04")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "Shot#readFromNBT",
            at = "new Vec3d(nbt.getDouble(\"launchX\"), nbt.getDouble(\"launchY\"), nbt.getDouble(\"launchZ\"))",
            replacedBy = "Vec3d.ZERO", fails = "INV-SHOT-12 restored", on = "2026-11-04")
    public void theMuzzleIsSavedAsAnIndependentWorldCoordinate() {
        for (int sample = -12; sample <= 12; sample++) {
            net.minecraft.util.math.Vec3d origin = new net.minecraft.util.math.Vec3d(
                    sample * 17.25D + 0.5D, sample * -3.125D + 0.25D, sample * 43.75D - 0.5D);
            ShotRegistry original = new ShotRegistry();
            long id = original.add(dev.stannismod.stellurgy.api.projectile.ShotSpec.kinetic(origin,
                    new net.minecraft.util.math.Vec3d(1, 2, 3), 100), 1);
            NBTTagCompound saved = original.writeToNBT(new NBTTagCompound());
            NBTTagCompound record = saved.getTagList("shots", 10).getCompoundTagAt(0);
            assertEquals("INV-SHOT-12 format X", origin.x, record.getDouble("launchX"), 0.0D);
            assertEquals("INV-SHOT-12 format Y", origin.y, record.getDouble("launchY"), 0.0D);
            assertEquals("INV-SHOT-12 format Z", origin.z, record.getDouble("launchZ"), 0.0D);
            ShotRegistry restored = new ShotRegistry();
            restored.readFromNBT(saved);
            assertEquals("INV-SHOT-12 restored", origin, restored.get(id).getLaunchOrigin());
        }
    }

    /**
     * Far past the point the old identity broke down at. It was a shot id shifted eight bits with a
     * per-shot counter mixed into the low byte, so the 257th impact of one round minted the first
     * identity of the round after it — and one round boring for a few hundred ticks is an ordinary
     * afternoon, not an edge case.
     */
    private static final int MANY = 5000;

    @Test
    public void everyIdentityIsHandedOutOnce() {
        ShotRegistry registry = new ShotRegistry();
        Set<Long> seen = new HashSet<Long>();
        for (int i = 0; i < MANY; i++) {
            long id = registry.nextImpactId();
            assertTrue("identity " + id + " was handed out twice within " + MANY + " impacts, so the"
                    + " damage service will refuse a real impact as a repeat of an unrelated one and"
                    + " hand its whole budget back", seen.add(id));
        }
        assertEquals("the run minted fewer distinct identities than impacts", MANY, seen.size());
    }

    /**
     * Clearing the shots in flight must not rewind the identities. The duplicate memory outlives any
     * one round — that is what it is FOR — so a registry that started counting again after a clear
     * would be re-minting identities the service is still holding.
     */
    @Test
    public void clearingTheShotsDoesNotRewindTheIdentities() {
        ShotRegistry registry = new ShotRegistry();
        Set<Long> before = new HashSet<Long>();
        for (int i = 0; i < 64; i++) {
            before.add(registry.nextImpactId());
        }
        registry.clear();
        for (int i = 0; i < 64; i++) {
            long id = registry.nextImpactId();
            assertTrue("identity " + id + " came back after the registry was cleared: a scenario that"
                            + " drops its shots would then re-use identities the damage service still refuses",
                    !before.contains(id));
        }
    }

    /**
     * And a restart must not rewind them either. The memory is in RAM and the counter is on disk, so
     * a counter that reset on load would start handing out identities that a still-running server —
     * the one that just saved — is holding.
     */
    @Test
    public void aSavedRegistryResumesWhereItLeftOff() {
        ShotRegistry registry = new ShotRegistry();
        Set<Long> before = new HashSet<Long>();
        for (int i = 0; i < 64; i++) {
            before.add(registry.nextImpactId());
        }

        ShotRegistry reloaded = new ShotRegistry();
        reloaded.readFromNBT(registry.writeToNBT(new NBTTagCompound()));

        for (int i = 0; i < 64; i++) {
            long id = reloaded.nextImpactId();
            assertTrue("identity " + id + " was minted again after a save and load", !before.contains(id));
        }
    }
}
