package dev.stannismod.stellurgy.space;

import dev.stannismod.stellurgy.environment.PointMassGravity;
import dev.stannismod.stellurgy.world.WorldRuntime;
import net.minecraft.world.World;

/**
 * The framing body's captured law for a slot world, on either side. The server reads the part the
 * pool installed at bind time — thread-safe, so the physics thread may read it too. A client reads
 * what the server told it, for the same dimension, in the cell-law sync: only the pool writes a
 * law, and the pool runs on the server, so a client's own world runtime is empty by construction.
 */
public final class CellGravity {

    private CellGravity() {
    }

    /**
     * The law of the cell {@code world} realizes, or {@code null} when it has none — an unbound
     * slot, a scratch store, hyperspace, a cell whose framing body is not a sphere. Weightless by
     * absence: no law, nothing to fall towards, and no stand-in.
     */
    public static PointMassGravity lawFor(World world) {
        if (world == null || !(world.provider instanceof WorldProviderSpaceSlot)) {
            return null;
        }
        if (world.isRemote) {
            // A client-side slot world: the law arrived by packet. Never taken on a dedicated
            // server, where no world is remote.
            dev.stannismod.stellurgy.client.ServerView view =
                    dev.stannismod.stellurgy.client.ServerView.currentOrNull();
            return view == null ? null : view.cellLaw(world.provider.getDimension());
        }
        return WorldRuntime.existing(world, PointMassGravity.class);
    }
}
