package dev.stannismod.stellurgy.damage;

import dev.stannismod.stellurgy.Stellurgy;
import dev.stannismod.stellurgy.api.Constants;
import dev.stannismod.stellurgy.api.event.ShipLifecycleEvent;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

/**
 * The damage map's rule at a craft's death: a record describes a block, and when the craft that
 * carried those blocks leaves this world, its records die with it.
 *
 * <p>Why at the death edge at all: the map is keyed by the shipyard coordinates every craft's
 * blocks live at, and a chunk claim the substrate frees is handed to the next craft assembled
 * there — so a record that outlives its ship is inherited by an innocent hull, whose blocks then
 * read staged or destroyed from birth: a shot cannot buy a stage it already owns, and a repair
 * bay answers a whole hull as damaged. The cut path has carried this rule since relocation
 * learned it ({@code StorageChunk} clears the box it empties, with a comment naming exactly this
 * hand-off); the death path had no seam of its own until the unnaming learned to carry the
 * region.</p>
 *
 * <p>What this deliberately does not clear on: {@link ShipLifecycleEvent.Cause#UNLOADED} — the
 * craft still exists, and its repair bay resumes a job mid-flight across the unload. What it
 * clears is the craft's reserved chunk space and not its live blocks, because the map can hold a
 * record where the craft's own damage already took the block — a hole no live block borders — and
 * the reservation is the one box that holds the holes with the blocks. And it is cleared whole,
 * because by the time the unnaming is published the removal has already taken every block of the
 * craft it described: a dead craft's chunks are deleted, and a deconstructed one's blocks were
 * copied elsewhere before its chunks went.</p>
 */
@Mod.EventBusSubscriber(modid = Constants.modId)
public final class DamageRecordsLifecycle {

    private DamageRecordsLifecycle() {
    }

    @SubscribeEvent
    public static void onShipUnnamed(ShipLifecycleEvent.ShipUnnamed event) {
        if (event.world == null || event.world.isRemote) {
            return;
        }
        // DEPARTED reaches here too, because a ShipDeparted is a ShipUnnamed. The crossing's own
        // cut has already cleared the source region, so for a departure this is the net for a
        // caller that removed the craft without cutting.
        if (event.cause != ShipLifecycleEvent.Cause.DESTROYED
                && event.cause != ShipLifecycleEvent.Cause.DEPARTED) {
            return;
        }
        AxisAlignedBB region = event.reservedRegion;
        if (region == null) {
            return;
        }
        try {
            BlockDamageSavedData.get(event.world).clearBox((int) region.minX, (int) region.minY,
                    (int) region.minZ, (int) region.maxX, (int) region.maxY, (int) region.maxZ);
        } catch (RuntimeException failed) {
            Stellurgy.logger.error("Could not clear the damage records of craft {} leaving dim {};"
                    + " the next craft assembled at those coordinates inherits them", event.durableId,
                    event.world.provider.getDimension(), failed);
        }
    }
}
