package dev.stannismod.stellurgy.integration.vs;

import dev.stannismod.stellurgy.ship.mass.MassContributor;
import dev.stannismod.stellurgy.ship.mass.ShipMassFrame;
import dev.stannismod.stellurgy.ship.mass.ShipMassFrameBuilder;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.valkyrienskies.mod.common.ships.ShipData;
import org.valkyrienskies.mod.common.util.datastructures.IBlockPosSet;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * The authoritative answer to "what does this hull actually weigh": one pass over every block the
 * ship owns, priced from Stellurgy's own table.
 *
 * <h2>Authority, not the working path</h2>
 *
 * <p>The engine keeps a ship's mass, centre of mass and inertia tensor as an ACCUMULATOR that lives
 * from the craft's birth: it is fed block by block when the hull is first relocated, adjusted per
 * block for the rest of the ship's life, and restored from disk on a world load. The hull is never
 * rescanned. That incremental path is cheap and correct as long as nothing is ever missed, and it
 * stays the working path.</p>
 *
 * <p>This class is the other half: a full recompute, run where it is independently justified rather
 * than on a timer — the craft has just been assembled, or pasted somewhere else, or brought back from
 * disk. Its answer is what a disagreement is measured AGAINST, which is the whole reason it exists:
 * a drift between the two is a missing trigger, and without an independent number nothing could
 * notice one.</p>
 *
 * <h2>The frame this answers in</h2>
 *
 * <p>The engine's record is expressed in the ship's own SUBSPACE address space — the shipyard the
 * craft's blocks really live in, which for a real ship starts past five million blocks along X. A
 * frame computed in any other origin would disagree with the record by that whole offset and every
 * comparison would report drift forever, so the answer here is in exactly that space.</p>
 *
 * <p>It is not ACCUMULATED there, though. Second moments about a point five million away are ~10^13
 * per kilogram before the shift back to the centre of mass cancels almost all of it, which spends
 * most of a double's 15 significant digits on a constant. Measured against the tolerances the writer
 * compares with, the direct form is still inside them — but the fix is one subtraction, so the walk
 * happens about a point near the hull and the frame is translated back at the end. The inertia tensor
 * is about the centre of mass and unaffected by where it was measured from.</p>
 *
 * <h2>All three halves, in one pass</h2>
 *
 * <p>Structure, CONTENT and REACTION mass (inventories and fluids, which no block state reveals —
 * propellant apart from cargo, C10 STAT-41) and CREW (the people
 * the deck is carrying, with what they carry). They are measured together because the engine's record
 * holds ONE mass: the moment the written number includes content, a structure-only recompute compared
 * against it would report the fuel in the tanks as drift, every time. One composition, written and
 * compared, or the safety net cries wolf about the ordinary case.</p>
 */
final class ShipHullMass {

    private ShipHullMass() {}

    /**
     * The structural mass frame of the ship named by {@code shipUuid}, or {@code null} when this
     * world holds no such ship, or holds one that owns no blocks.
     *
     * <p>A blockless ship is a real state and not an error: a craft cut out of this world for a
     * crossing leaves its registration behind for a moment. {@code null} says "there is nothing here
     * to weigh", which is what a caller must act on — writing a zero frame instead would tell the
     * solver the craft has no mass and no inertia, and it inverts that tensor every step.</p>
     *
     * <p>Must run on the server game thread: it reads block states out of the world.</p>
     */
    @Nullable
    static ShipMassFrame frameOf(@Nullable World world, @Nullable UUID shipUuid) {
        if (world == null || shipUuid == null) {
            return null;
        }
        ShipData ship = VSBridge.shipDataByUuid(world, shipUuid);
        if (ship == null) {
            return null;
        }
        IBlockPosSet blocks = ship.getBlockPositions();
        if (blocks == null || blocks.isEmpty()) {
            return null;
        }
        // Somewhere near the hull, and cheap: the claim's own centre is a fixed property of the ship
        // and needs no pass over the blocks to find.
        BlockPos origin = ship.getChunkClaim().getRegionCenter();
        final double ox = origin.getX(), oy = origin.getY(), oz = origin.getZ();

        ShipMassFrameBuilder builder = new ShipMassFrameBuilder();
        // The int-triple form, so a hull of tens of thousands of blocks does not allocate a BlockPos
        // per block on a pass that runs inside a world tick.
        blocks.forEach((x, y, z) -> {
            double mass = StellurgyBlockMass.of(world.getBlockState(new BlockPos(x, y, z)));
            if (mass > 0.0) {
                // +0.5 because a block's mass sits at the centre of its cell, which is where the
                // engine's own per-block hook puts it. Half a block of disagreement per block would
                // be a systematic centre-of-mass offset, not rounding.
                builder.add(MassContributor.ofBlock(x + 0.5 - ox, y + 0.5 - oy, z + 0.5 - oz,
                        mass, MassContributor.Kind.STRUCTURAL));
            }
        });
        addContents(world, blocks, ox, oy, oz, builder);
        addCrew(world, shipUuid, ox, oy, oz, builder);

        ShipMassFrame local = builder.build();
        if (local.getTotalMass() <= 0.0) {
            // Every block priced at nothing — a hull of air, or a table that answers zero for
            // everything in it. Not a frame worth writing: it would zero a craft the solver is
            // integrating.
            return null;
        }
        return local.translated(ox, oy, oz);
    }

    /**
     * The mass frame of the blocks inside {@code [min, max]} (inclusive) — a craft still standing on
     * the pad, before it is a ship. Structure and contents priced exactly as {@link #frameOf} prices
     * them, so the figure the assembler shows is the figure the ship will fly with; no crew, because
     * nobody is carried by a craft that is not moving yet. {@code null} when it weighs nothing.
     */
    @Nullable
    static ShipMassFrame frameOfBox(World world, BlockPos min, BlockPos max) {
        return frameOfBox(world, min, max, false);
    }

    /**
     * {@link #frameOfBox} with every rocket fuel tank on the pad weighed FULL — the craft the assembler
     * judges (C10 STAT-12, STAT-29): each tank's room is filled with the fluid it already holds, or, when
     * it holds none, with the heaviest fluid its role accepts.
     */
    @Nullable
    static ShipMassFrame frameOfBoxWithTanksFull(World world, BlockPos min, BlockPos max) {
        return frameOfBox(world, min, max, true);
    }

    /**
     * The propellant pool those same full tanks hold, kg per fluid: each tank's WHOLE capacity in the
     * fluid {@link #fullFluidOf} prices its room in, so a design bill spending this pool and the
     * tanks-full mass frame weighing it are the same full tanks read twice, never two answers about
     * what "full" means. Empty when no tank on the pad names a fluid.
     */
    static java.util.Map<String, Double> fullPoolKg(World world, BlockPos min, BlockPos max) {
        dev.stannismod.stellurgy.util.WeightEngine table = dev.stannismod.stellurgy.Stellurgy.weights();
        java.util.Map<String, Double> pool = new java.util.TreeMap<>();
        for (BlockPos p : BlockPos.getAllInBox(min, max)) {
            TileEntity tile = world.getTileEntity(p);
            if (!(tile instanceof dev.stannismod.stellurgy.tile.TileFuelTank)) {
                continue;
            }
            net.minecraftforge.fluids.Fluid fluid =
                    fullFluidOf((dev.stannismod.stellurgy.tile.TileFuelTank) tile, table);
            if (fluid != null) {
                pool.merge(fluid.getName(),
                        (double) ((dev.stannismod.stellurgy.tile.TileFuelTank) tile).capacityMb()
                                * table.massPerMillibucket(fluid),
                        Double::sum);
            }
        }
        return pool;
    }

    @Nullable
    private static ShipMassFrame frameOfBox(World world, BlockPos min, BlockPos max, boolean tanksFull) {
        final double ox = min.getX(), oy = min.getY(), oz = min.getZ();
        ShipMassFrameBuilder builder = new ShipMassFrameBuilder();
        for (BlockPos p : BlockPos.getAllInBoxMutable(min, max)) {
            if (world.isAirBlock(p)) {
                continue;
            }
            double mass = StellurgyBlockMass.of(world.getBlockState(p));
            if (mass > 0.0) {
                builder.add(MassContributor.ofBlock(p.getX() + 0.5 - ox, p.getY() + 0.5 - oy,
                        p.getZ() + 0.5 - oz, mass, MassContributor.Kind.STRUCTURAL));
            }
            TileEntity tile = world.getTileEntity(p);
            addHeld(tile, p.getX() + 0.5 - ox, p.getY() + 0.5 - oy, p.getZ() + 0.5 - oz, builder);
            if (tanksFull) {
                addRoom(tile, p.getX() + 0.5 - ox, p.getY() + 0.5 - oy, p.getZ() + 0.5 - oz, builder);
            }
        }
        ShipMassFrame local = builder.build();
        return local.getTotalMass() > 0.0 ? local.translated(ox, oy, oz) : null;
    }

    /**
     * How much a person's own body weighs, in kilograms, before anything they carry. `tunable`.
     *
     * <p>What they are CARRYING is priced for real, through the same table a crate of the same items
     * would be priced by — so a crew member who loads up changes the ship's mass and its centre, which
     * is the whole reason crew is a separate half of the frame rather than a rounding error.</p>
     */
    private static final double CREW_BODY_KG = 80.0D;

    /**
     * Everything held INSIDE the hull's machines: fluids in tanks, items in inventories, whatever a
     * tile answers a capability with. None of it is visible from a block's state, which is why the
     * structural pass above cannot see it and why it is re-sampled rather than tracked by deltas — a
     * tank empties without a single block ever changing.
     */
    private static void addContents(World world, IBlockPosSet blocks,
                                    double ox, double oy, double oz, ShipMassFrameBuilder builder) {
        blocks.forEach((x, y, z) -> addHeld(world.getTileEntity(new BlockPos(x, y, z)),
                x + 0.5 - ox, y + 0.5 - oy, z + 0.5 - oz, builder));
    }

    /**
     * What one tile holds, at the centre of its block: its propellant as REACTION mass at its real mass,
     * the rest as CONTENT under the content scale (C10 STAT-41). The propellant counted here is exactly
     * the pool the drives draw from ({@link ShipPropellant}), so a burn can only ever eject mass this
     * frame had.
     */
    private static void addHeld(TileEntity tile, double x, double y, double z, ShipMassFrameBuilder builder) {
        if (tile == null) {
            return;
        }
        dev.stannismod.stellurgy.util.WeightEngine table = dev.stannismod.stellurgy.Stellurgy.weights();
        double cargo = table.cargoWeight(tile, ShipPropellant::isPropellant);
        if (cargo > 0.0) {
            builder.add(MassContributor.ofBlock(x, y, z, cargo, MassContributor.Kind.CONTENT));
        }
        double reaction = table.reactionWeight(tile, ShipPropellant::isPropellant);
        if (reaction > 0.0) {
            builder.add(MassContributor.ofBlock(x, y, z, reaction, MassContributor.Kind.REACTION));
        }
    }

    /** What a rocket fuel tank's empty room would hold full, at the centre of its block, as reaction mass. */
    private static void addRoom(TileEntity tile, double x, double y, double z, ShipMassFrameBuilder builder) {
        if (!(tile instanceof dev.stannismod.stellurgy.tile.TileFuelTank)) {
            return;
        }
        dev.stannismod.stellurgy.tile.TileFuelTank tank = (dev.stannismod.stellurgy.tile.TileFuelTank) tile;
        dev.stannismod.stellurgy.util.WeightEngine table = dev.stannismod.stellurgy.Stellurgy.weights();
        net.minecraftforge.fluids.FluidStack in = tank.contents();
        int room = tank.capacityMb() - (in == null ? 0 : in.amount);
        net.minecraftforge.fluids.Fluid fluid = fullFluidOf(tank, table);
        if (room > 0 && fluid != null) {
            builder.add(MassContributor.ofBlock(x, y, z, room * table.massPerMillibucket(fluid),
                    MassContributor.Kind.REACTION));
        }
    }

    /**
     * The fluid a rocket fuel tank's full room is priced in: the one it already holds, or, holding none,
     * the heaviest its role accepts. One choice shared by {@link #addRoom} and {@link #fullPoolKg} so the
     * tanks-full mass frame and the tanks-full propellant pool can never disagree about what "full" means.
     */
    @Nullable
    private static net.minecraftforge.fluids.Fluid fullFluidOf(
            dev.stannismod.stellurgy.tile.TileFuelTank tank,
            dev.stannismod.stellurgy.util.WeightEngine table) {
        net.minecraftforge.fluids.FluidStack in = tank.contents();
        return in != null ? in.getFluid()
                : tank.role() == null ? null : table.heaviestFluidOf(tank.role());
    }

    /**
     * The people the ship is carrying, at the point on it where each of them stands.
     *
     * <p>Who counts is not "everyone within the box": it is the crew definition the rest of the tier
     * already uses — someone seated on this ship, or someone the deck has captured. A passer-by who
     * happens to be inside the hull's bounding box is physically present and is deliberately NOT
     * weighed, because the alternative makes a ship's mass jump when a mob wanders through a doorway.</p>
     */
    private static void addCrew(World world, UUID shipUuid,
                                double ox, double oy, double oz, ShipMassFrameBuilder builder) {
        String shipId = String.valueOf(shipUuid);
        // The ship's own stay region, in its subspace — the SAME volume the crossing enumerates by and
        // the hyperspace void judges a crew member by, so "aboard" means one thing across the tier
        // rather than one thing per caller.
        net.minecraft.util.math.AxisAlignedBB stay =
                VSIntegration.subspaceStayRegion(world, shipId, 1.0D);
        if (stay == null) {
            return; // no loaded ship to be aboard of; carrying nobody is the honest answer
        }
        // Carried-ness is a stored fact — a seat, or a deck episode — never a per-read deduction
        // from the world, so the pass loads no chunk and no persisted body joins the list under
        // it. The pass it replaced asked each body for its exclusion state, and that query
        // (Entity.isInLava -> World.isMaterialInBB) loaded a border chunk mid-iteration.
        for (Entity body : world.loadedEntityList) {
            if (body.isDead || !isCarried(body)) {
                continue;
            }
            double[] local = VSIntegration.toShipFrameFor(world, shipId, body.posX, body.posY, body.posZ);
            if (local == null
                    || !stay.contains(new net.minecraft.util.math.Vec3d(local[0], local[1], local[2]))) {
                continue;
            }
            builder.add(MassContributor.ofBlock(local[0] - ox, local[1] - oy, local[2] - oz,
                    CREW_BODY_KG + carriedMass(body), MassContributor.Kind.CREW));
        }
    }

    /**
     * Whether the ship is CARRYING this body rather than merely containing it: someone sitting on it,
     * or someone whose movement the deck has taken over. A mob that wandered in through a doorway is
     * inside the hull and is deliberately not weighed — otherwise a ship's mass and its centre would
     * jump every time something walked past, and the flight model would chase it.
     */
    private static boolean isCarried(Entity body) {
        if (body.isRiding()) {
            return true;
        }
        return body instanceof net.minecraft.entity.EntityLivingBase && DeckFrameTick.holds(body);
    }

    /** What this person is carrying, priced by the same table their cargo would be priced by. */
    private static double carriedMass(Entity body) {
        if (!(body instanceof EntityPlayer)) {
            return 0.0D;
        }
        EntityPlayer player = (EntityPlayer) body;
        double carried = 0.0D;
        for (net.minecraft.item.ItemStack stack : player.inventory.mainInventory) {
            carried += dev.stannismod.stellurgy.Stellurgy.weights().getWeight(stack);
        }
        for (net.minecraft.item.ItemStack stack : player.inventory.armorInventory) {
            carried += dev.stannismod.stellurgy.Stellurgy.weights().getWeight(stack);
        }
        for (net.minecraft.item.ItemStack stack : player.inventory.offHandInventory) {
            carried += dev.stannismod.stellurgy.Stellurgy.weights().getWeight(stack);
        }
        return carried;
    }
}
