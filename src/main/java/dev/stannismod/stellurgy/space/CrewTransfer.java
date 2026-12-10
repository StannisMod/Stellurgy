package dev.stannismod.stellurgy.space;

import dev.stannismod.stellurgy.entity.EntityDummy;
import dev.stannismod.stellurgy.integration.vs.VSIntegration;
import dev.stannismod.stellurgy.tile.TilePilotSeat;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

import java.util.ArrayList;
import java.util.List;

/**
 * Moves a tier-2 ship's crew across a per-ship crossing. {@link VSIntegration#crossShip} moves
 * blocks + tile NBT only — riders differ per caller — and a crossing re-assembles the ship into a
 * <b>fresh subspace</b>, so every absolute-subspace binding (a pilot dummy's {@code seatPos})
 * goes stale. This class owns the two halves around the crossing:
 *
 * <ol>
 *   <li>{@link #capture}: BEFORE the cut — enumerate the crew at the ship's live world position
 *       (riders live in the WORLD frame, never in the shipyard box), record each of them against a
 *       binding that IS invariant under re-assembly, and retire the old dummies (their seat blocks
 *       are about to stop existing).</li>
 *   <li>{@link #reseat}: AFTER re-assembly — re-establish each of them on the rebuilt ship and
 *       transfer them into the destination world.</li>
 * </ol>
 *
 * <h2>Both postures of being aboard</h2>
 *
 * A crew member is carried in whatever posture he is in; SEATED and STANDING are two shapes of one
 * membership, not two populations:
 *
 * <ul>
 *   <li><b>SEATED</b> — a pilot on a linked pilot seat. Recorded by his seat's AFC-link offset and
 *       re-mounted at the far end on a freshly-bound dummy (the {@code BlockPilotSeat} mount
 *       recipe).</li>
 *   <li><b>STANDING</b> — a crew member on his feet on the deck. Recorded by the deck point he
 *       stands on relative to the same flight computer, and placed back at that point on the far
 *       side, HELD there until his ship exists: the re-assembly is asynchronous, and a body handed
 *       to world gravity meanwhile falls off (or through) a deck that is not there yet.</li>
 * </ul>
 *
 * <p>The two are recorded against the same landmark for the same reason — the flight computer is
 * what survives a ship being rebuilt into a fresh subspace.</p>
 *
 * <p>Server main thread only.</p>
 *
 * Every static field of this type is effectively final, process lifetime: built once at class initialisation.
 */
public final class CrewTransfer {

    private static final org.apache.logging.log4j.Logger LOGGER =
            org.apache.logging.log4j.LogManager.getLogger("stellurgy/space");

    /** How far (blocks) around the ship's world position riders are enumerated — the proven
     *  rider-carry box of the ship-move probes. */
    private static final double RIDER_RANGE = 8.0;

    /**
     * What one {@link #reseat} call did: whether the whole crew is back aboard and, when it is not,
     * why. The re-seat is one half of an asynchronous settle whose only failure report is "gave up
     * after N attempts"; that report is unactionable without knowing WHICH step failed, so each retry
     * answers with its own block and the crossing that asked prints it when it complains. Both
     * postures write it — a seated rider's block names the seat lookup's step, a standing one's names
     * the deck placement's — because a crew of one standing member used to produce a description of
     * a seat search it never ran.
     */
    public static final class Reseat {
        public final boolean seated;
        /** {@code ""} when {@link #seated}. */
        public final String block;

        Reseat(boolean seated, String block) {
            this.seated = seated;
            this.block = block;
        }
    }

    /**
     * One captured crew member: the player, the posture he was aboard in, and the flight-computer-
     * relative binding that re-identifies where he belongs on the re-assembled ship (relative
     * offsets survive the rigid relocation; absolute subspace coordinates do not).
     *
     * <p>The posture decides which of the two offsets carries the meaning — a seat lands on a block
     * and stays integral, a body on its feet stands at a continuous point — exactly as the durable
     * aboard record splits them, and this reuses that record's {@code Posture} rather than minting a
     * second vocabulary for the same distinction.</p>
     */
    public static final class Crew {
        public final EntityPlayerMP player;
        public final ShipAboardTag.Posture posture;
        /** SEATED: the seat's AFC-link offset. Zero and meaningless when the posture is STANDING. */
        public final int afcDx, afcDy, afcDz;
        /** STANDING: the deck point, relative to the computer. Zero when the posture is SEATED. */
        public final double standDx, standDy, standDz;

        /** Whether this rider has already been told his seat is held by someone else — the reseat
         *  retries every tick until the whole crew resolves, and the message must not repeat. */
        boolean seatLostNotified;

        public Crew(EntityPlayerMP player, int afcDx, int afcDy, int afcDz) {
            this.player = player;
            this.posture = ShipAboardTag.Posture.SEATED;
            this.afcDx = afcDx;
            this.afcDy = afcDy;
            this.afcDz = afcDz;
            this.standDx = 0.0D;
            this.standDy = 0.0D;
            this.standDz = 0.0D;
        }

        private Crew(EntityPlayerMP player, double dx, double dy, double dz) {
            this.player = player;
            this.posture = ShipAboardTag.Posture.STANDING;
            this.afcDx = 0;
            this.afcDy = 0;
            this.afcDz = 0;
            this.standDx = dx;
            this.standDy = dy;
            this.standDz = dz;
        }

        /** A crew member on his feet at {@code (dx,dy,dz)} from his ship's flight computer. */
        public static Crew standing(EntityPlayerMP player, double dx, double dy, double dz) {
            return new Crew(player, dx, dy, dz);
        }
    }

    private CrewTransfer() { }

    /**
     * Enumerate the seated crew of the ship whose flight computer sits at subspace {@code afcPos},
     * with the ship's live world position {@code shipWorldPos}. Records each seated player against
     * its seat's link offset, dismounts it, and retires the now-orphaned dummy. Call BEFORE the
     * crossing cuts the ship's blocks — and only once every refusal is behind: a capture unseats
     * the crew, so a crossing that can still be refused must {@link #peek} instead.
     */
    public static List<Crew> capture(WorldServer world, BlockPos afcPos, double[] shipWorldPos) {
        // A crossing's dismount is NOT the player leaving his post, and his durable aboard record
        // must survive it. Nothing special is needed here for that any more: the record is derived
        // from state by one writer, which drops a record only on positive evidence that the player
        // is off a ship that is present — and mid-crossing the ship is not present to judge by.
        return walk(world, afcPos, shipWorldPos, true);
    }

    /**
     * The read-only twin of {@link #capture}: enumerate the same seated crew WITHOUT touching it —
     * no dismount, no dummy retirement. This is what a refusal path reads to message the crew while
     * leaving every pilot exactly where he sits.
     */
    public static List<Crew> peek(WorldServer world, BlockPos afcPos, double[] shipWorldPos) {
        return walk(world, afcPos, shipWorldPos, false);
    }

    /**
     * Re-read the postures of an ALREADY-captured crew against the ship they are aboard right now,
     * and return the records the far end should be re-established from.
     *
     * <p>A jump has TWO cuts, and between them the ship is a place its crew lives in: they may stand
     * up, walk the deck, or take a different chair. The first cut's capture answers where each of them
     * was when the jump fired; replaying that at the second returns a posture that can be an entire
     * flight out of date, which from the cockpit looks like standing up in the corridor and being
     * folded back into the seat on arrival.
     *
     * <p><b>Read-only against the world</b>: nothing is dismounted and no dummy is retired, so how the
     * crossing treats a still-mounted rider is exactly as it was. A crew member the live enumeration
     * cannot find keeps his earlier record — offline, taken by the void, and momentarily unresolvable
     * all look alike from here, and dropping the record would strand whoever IS still aboard.
     *
     * <p>Anyone now found on his FEET is pinned where he stands, for the same reason {@link #capture}
     * pins him: the blocks under him are about to be cut.
     */
    public static List<Crew> refreshPostures(WorldServer world, BlockPos afcPos,
            double[] shipWorldPos, List<Crew> captured) {
        if (captured == null || captured.isEmpty()) {
            return captured;
        }
        List<Crew> live = peek(world, afcPos, shipWorldPos);
        List<Crew> out = new ArrayList<>(captured.size());
        for (Crew was : captured) {
            Crew now = null;
            for (Crew c : live) {
                // By UUID, never by entity identity: a crew member who relogged mid-flight is a
                // different object with the same player.
                if (c.player.getUniqueID().equals(was.player.getUniqueID())) {
                    now = c;
                    break;
                }
            }
            if (now == null) {
                out.add(was);
                continue;
            }
            if (now.posture == ShipAboardTag.Posture.STANDING) {
                dev.stannismod.stellurgy.Stellurgy.serverState().deckHolds.pinInPlace(now.player);
            }
            out.add(now);
        }
        return out;
    }

    /** The shared enumeration behind {@link #capture} / {@link #peek}; {@code detach} is the only
     *  difference between them. */
    private static List<Crew> walk(WorldServer world, BlockPos afcPos, double[] shipWorldPos,
            boolean detach) {
        List<Crew> crew = new ArrayList<>();
        if (shipWorldPos == null) {
            return crew;
        }
        AxisAlignedBB box = new AxisAlignedBB(
                shipWorldPos[0], shipWorldPos[1], shipWorldPos[2],
                shipWorldPos[0], shipWorldPos[1], shipWorldPos[2]).grow(RIDER_RANGE);
        for (EntityDummy dummy : world.getEntitiesWithinAABB(EntityDummy.class, box)) {
            BlockPos seatPos = dummy.getSeatPos();
            if (seatPos == null) {
                continue;
            }
            TileEntity te = world.getTileEntity(seatPos);
            if (!(te instanceof TilePilotSeat)) {
                continue;
            }
            TilePilotSeat seat = (TilePilotSeat) te;
            BlockPos linkedAfc = seat.getFlightComputerPos();
            if (linkedAfc == null || !linkedAfc.equals(afcPos)) {
                continue; // a different ship's seat sharing the neighbourhood
            }
            int dx = linkedAfc.getX() - seatPos.getX();
            int dy = linkedAfc.getY() - seatPos.getY();
            int dz = linkedAfc.getZ() - seatPos.getZ();
            for (Entity passenger : dummy.getPassengers()) {
                if (passenger instanceof EntityPlayerMP) {
                    crew.add(new Crew((EntityPlayerMP) passenger, dx, dy, dz));
                    if (detach) {
                        passenger.dismountRidingEntity();
                    }
                }
            }
            if (detach) {
                // The seat block this dummy is bound to is about to be cut; a stale dummy would
                // otherwise linger and clear the (re-assembled) ship's pilot input every tick.
                dummy.setDead();
            }
        }
        crew.addAll(walkStanding(world, afcPos, detach));
        return crew;
    }

    /**
     * The crew members of this ship who are on their FEET, and the deck point each of them stands
     * on. A {@code detach} pass also pins each of them where he is: the next thing that happens to
     * this ship is that its blocks are cut, and a body standing on a deck that stops existing is a
     * body falling through a void cell until something puts it back.
     *
     * <p>Keyed by IDENTITY, not by a box. A standing crew member rides nothing, so there is no
     * dummy to find him through, and the box the seated scan uses is a proxy for "on this ship"
     * that a body one block outside it would defeat. The deck resolver already answers the exact
     * question — which ship is this body aboard — so the enumeration walks the world's players and
     * keeps the ones whose answer is the ship being crossed.</p>
     */
    private static List<Crew> walkStanding(WorldServer world, BlockPos afcPos, boolean detach) {
        List<Crew> standing = new ArrayList<>();
        for (net.minecraft.entity.player.EntityPlayer p : world.playerEntities) {
            if (!(p instanceof EntityPlayerMP) || p.getRidingEntity() instanceof EntityDummy) {
                continue; // a seated crew member is the loop above's; never carry one twice
            }
            double[] offset = ShipRelativePoint.deckOffsetOfAboardBody(world, p, afcPos);
            if (offset == null) {
                continue;
            }
            standing.add(Crew.standing((EntityPlayerMP) p, offset[0], offset[1], offset[2]));
            if (detach) {
                dev.stannismod.stellurgy.Stellurgy.serverState().deckHolds.pinInPlace((EntityPlayerMP) p);
            }
        }
        return standing;
    }

    /**
     * Re-seat the captured crew on the re-assembled ship anchored (any ship block) at
     * {@code anchor} in {@code dstWorld}: for each rider, find the seat whose AFC-link offset
     * matches its record, transfer the rider into {@code dstWorld} (production player-list path),
     * and mount it on a freshly-bound dummy. Answers not {@link Reseat#seated} if any rider's seat
     * could not be resolved yet, or the world refused his seat a mount (the caller retries next tick —
     * re-assembly is asynchronous; already-seated
     * riders are not double-mounted thanks to the bound-dummy reuse in the mount recipe).
     *
     * <p>{@code expectedShipId} is the DESTINATION ship's durable id (the flight computer's
     * persisted UUID, which rides the crossing's tile NBT verbatim). When non-null, only a seat
     * whose linked computer carries that id is accepted — the seat search is a spatial
     * neighbourhood scan, and without the id filter two ships parked within a few blocks of each
     * other with matching seat offsets can CROSS-SEAT a rider onto the wrong craft. {@code null}
     * skips the filter (caller has no id — e.g. a ship whose computer never minted one).</p>
     */
    public static Reseat reseat(WorldServer dstWorld, BlockPos anchor, List<Crew> crew,
            java.util.UUID expectedShipId, java.util.UUID vsShipUuid) {
        if (crew.isEmpty()) {
            return new Reseat(true, "");
        }
        // A caller with no substrate uuid but a DURABLE name has not run out of identity — the name
        // is indexed beside the uuid on the ship's own record, so the substrate id is one hash probe
        // away. Resolved here rather than at each caller so no future one can reach the positional
        // scan while holding the answer: the login-restore path did exactly that, and described
        // itself as "position-keyed by nature" while carrying the ship's name in the aboard record
        // it was driven by.
        if (vsShipUuid == null && expectedShipId != null) {
            vsShipUuid = VSIntegration.registeredShipUuid(dstWorld, expectedShipId);
        }
        List<TilePilotSeat> seats = seatsOfShipAt(dstWorld, anchor, vsShipUuid);
        boolean allSeated = true;
        boolean seatLookupBlocked = false;
        List<String> riderBlocks = new ArrayList<>();
        for (Crew rider : crew) {
            if (rider.posture == ShipAboardTag.Posture.STANDING) {
                // A crew member on his feet has no seat to look for: he is put back at his own deck
                // point and held there. Same retry contract as the seated branch — a reason means
                // the ship is not up yet, and the caller comes back next tick.
                String deckBlock = placeOnDeck(dstWorld, anchor, rider, expectedShipId, vsShipUuid);
                if (deckBlock != null) {
                    allSeated = false;
                    riderBlocks.add(deckBlock);
                }
                continue;
            }
            TilePilotSeat seat = matchSeat(seats, rider, expectedShipId, DURABLE_SHIP_ID);
            // Registry-keyed, NOT physo-keyed: an arriving ship has nobody near it — the crew who would
            // load it are the ones this method is carrying across — so asking a question only a LOADED
            // ship can answer made the re-seat wait on Stellurgy force-loading the ship against VS's own unload.
            // The seat's position is on the ship's durable record and needs no live physics object.
            double[] seatWorld = seat == null
                    ? null : VSIntegration.getRegisteredSeatWorldPosition(dstWorld, seat.getPos());
            if (seat == null || seatWorld == null) {
                allSeated = false; // seat tile or ship transform not up yet — retry
                seatLookupBlocked = true;
                continue;
            }
            EntityPlayerMP player = liveEntityOf(rider.player);
            if (player == null) {
                continue;
            }
            if (player.dimension != dstWorld.provider.getDimension()) {
                final double tx = seatWorld[0], ty = seatWorld[1], tz = seatWorld[2];
                player.getServer().getPlayerList().transferPlayerToDimension(player,
                        dstWorld.provider.getDimension(),
                        (world, entity, yaw) -> entity.setLocationAndAngles(tx, ty, tz, yaw, 0f));
            } else {
                player.setPositionAndUpdate(seatWorld[0], seatWorld[1], seatWorld[2]);
            }
            // "Already seated" means seated ON THIS SEAT — riding the dummy bound to it, in this
            // world. Any other dummy is a leftover mount, and treating one as proof of a finished
            // re-seat is how a crossing loses its pilot: the transfer above carries him into the
            // target dimension WITHOUT dismounting him (vanilla's transferPlayerToDimension goes
            // through removeEntityDangerously, which — unlike removeEntity — leaves the ride
            // intact), so he arrives still bound to the departure hull's dummy, in the world he
            // just left. Skipping the mount then reported the whole crew seated while his client
            // could not even see what he was riding.
            EntityDummy seatDummy = dev.stannismod.stellurgy.block.BlockPilotSeat
                    .boundDummyAt(dstWorld, seat.getPos());
            Entity ridden = player.getRidingEntity();
            if (ridden instanceof EntityDummy && ridden == seatDummy) {
                continue; // already re-seated by an earlier retry
            }
            // Any OTHER dummy is a stale mount and must not stop the re-seat. The swap needs no
            // dismount here — the mount below is forced, and a forced startRiding dismounts
            // first — which is also how the pre-assembly rebind below does it.
            //
            // The BlockPilotSeat mount recipe: a dummy at the seat's live world position, bound
            // to the seat's (new) subspace block, and the player riding it. Reuse the seat's
            // existing bound dummy when one is already there (one seat — one dummy; a second
            // dummy's riderless twin would clear the ship's pilot input every tick).
            EntityDummy dummy = boundDummyForMount(dstWorld, seat.getPos(),
                    seatWorld[0], seatWorld[1], seatWorld[2]);
            if (dummy == null) {
                EntityDummy resident = dev.stannismod.stellurgy.block.BlockPilotSeat
                        .boundDummyAt(dstWorld, seat.getPos());
                if (resident == null) {
                    // No mount exists for this seat: the world refused the fresh one. He is NOT
                    // seated, and the caller must hear that and come back, exactly as for a seat
                    // that is not up yet — answering "seated" here completed crossings with the
                    // pilot left standing and nothing but a log line to say so.
                    allSeated = false;
                    riderBlocks.add("mountRefused: the world refused the mount for seat "
                            + seat.getPos() + " in dim " + dstWorld.provider.getDimension()
                            + " (rider " + player.getName() + ")");
                    continue;
                }
                // The seat's dummy is occupied by someone else — never double-mount. The rider
                // stays where the transfer above put him: STANDING aboard at his post. A silently
                // lost chair reads as a broken restore, so tell him who holds it (once).
                if (!rider.seatLostNotified) {
                    rider.seatLostNotified = true;
                    if (!resident.getPassengers().isEmpty()) {
                        dev.stannismod.stellurgy.Stellurgy.serverState().actionBar.send(player,
                                new net.minecraft.util.text.TextComponentTranslation(
                                        "msg.pilotseat.taken",
                                        resident.getPassengers().get(0).getName()), 20);
                    }
                }
                continue;
            }
            player.startRiding(dummy, true);
        }
        return new Reseat(allSeated, allSeated ? "" : joinBlocks(
                seatLookupBlocked
                        ? describeReseatBlock(dstWorld, anchor, seats, crew, expectedShipId,
                                vsShipUuid)
                        : null,
                riderBlocks));
    }

    /** The blocks of one failed re-seat as one line: the seat lookup's, when a SEATED rider was the
     *  one held up, then one per rider who could not be put down — a standing one off his deck, a
     *  seated one whose seat the world would not give a mount. A posture nobody was in contributes
     *  nothing — describing a seat search that never ran is how a standing-only crew's failure came
     *  out as {@code seatsReached=1 wantLink=0,0,0}. */
    private static String joinBlocks(String seatBlock, List<String> riderBlocks) {
        StringBuilder sb = new StringBuilder(400);
        if (seatBlock != null) {
            sb.append(seatBlock);
        }
        for (String riderBlock : riderBlocks) {
            if (sb.length() > 0) {
                sb.append(" || ");
            }
            sb.append(riderBlock);
        }
        return sb.toString();
    }

    /**
     * The live player behind a captured record, or {@code null} when there is none right now.
     *
     * <p>A crew member who RELOGGED mid-crossing is a different entity object: the captured
     * reference is the pre-relog one, replaced wholesale by his fresh login. He is re-resolved by
     * UUID — the durable identity — so an arrival still hands control back to the RETURNED player.
     * Genuinely-offline crew answers {@code null} and is skipped: the login restore owns whoever
     * comes back after the crossing is over.</p>
     */
    private static EntityPlayerMP liveEntityOf(EntityPlayerMP player) {
        if (!player.hasDisconnected()) {
            return player;
        }
        EntityPlayerMP fresh = player.getServer() == null ? null
                : player.getServer().getPlayerList().getPlayerByUUID(player.getUniqueID());
        return fresh == null || fresh.hasDisconnected() ? null : fresh;
    }

    /**
     * Put a crew member who was on his FEET back on the deck of the ship that arrived: at the same
     * point relative to its flight computer, at rest, and HELD there until his own client has taken
     * the deck capture over.
     *
     * <p>Returns {@code null} once he is down, and otherwise the REASON the arrived ship cannot yet
     * say where that point is in the world — the caller retries next tick, exactly as it does for a
     * seat that has not come up. A bare {@code false} was the whole report for four different
     * stopping points (no ship of this identity registered here, no computer tile reachable, every
     * computer in reach naming another craft, a computer no registered ship manages), and a retry
     * budget that runs out on any of them looks identical from the outside. The body stays where it
     * is meanwhile, pinned by the hold the capture installed: nothing is moved half-way and then
     * abandoned, which is what {@code D207-9}'s "hold the body, do not race the client" costs and
     * buys.</p>
     *
     * <p>The two questions this asks are both keyed by IDENTITY: which flight computer belongs to
     * the ship that crossed, and where that ship's transform puts the point. Neither is a lookup by
     * position, because a destination that already holds another craft would answer both of them
     * about the stranger.</p>
     */
    private static String placeOnDeck(WorldServer dstWorld, BlockPos anchor, Crew rider,
            java.util.UUID expectedShipId, java.util.UUID vsShipUuid) {
        EntityPlayerMP player = liveEntityOf(rider.player);
        if (player == null) {
            return null; // offline: his durable aboard record puts him back when he returns
        }
        AfcLookup afc = flightComputerOfShipAt(dstWorld, anchor, vsShipUuid, expectedShipId);
        double[] sub = ShipRelativePoint.subspacePointOf(
                afc.pos, rider.standDx, rider.standDy, rider.standDz);
        // Registry-keyed for the same reason the seat lookup is: an arriving ship has nobody near
        // it — the crew who would load it are the ones this method is carrying — so a question only
        // a LOADED ship can answer would make the placement wait on force-loading the ship against
        // the physics mod's own unload of it.
        double[] deckWorld = sub == null ? null
                : VSIntegration.getRegisteredSubspacePointWorldPosition(
                        dstWorld, afc.pos, sub[0], sub[1], sub[2]);
        if (deckWorld == null) {
            // The ship has not been rebuilt here yet: retry, and say which step is the one waiting.
            return describeDeckBlock(dstWorld, anchor, rider, player, expectedShipId, vsShipUuid,
                    afc, sub);
        }
        if (player.dimension != dstWorld.provider.getDimension()) {
            final double tx = deckWorld[0], ty = deckWorld[1], tz = deckWorld[2];
            player.getServer().getPlayerList().transferPlayerToDimension(player,
                    dstWorld.provider.getDimension(),
                    (world, entity, yaw) -> entity.setLocationAndAngles(tx, ty, tz, yaw, 0f));
        } else {
            player.setPositionAndUpdate(deckWorld[0], deckWorld[1], deckWorld[2]);
        }
        // At rest, relative to the deck: a crossing may take a couple of ticks of his movement, and
        // whatever motion he carried belongs to a world he is no longer in.
        player.motionX = 0.0D;
        player.motionY = 0.0D;
        player.motionZ = 0.0D;
        player.fallDistance = 0.0f;
        // The ship is named by the identity it crossed with, not by whatever is loaded here now: the
        // hold outlives the moment, and the ship it waits for is precisely the one that arrived.
        dev.stannismod.stellurgy.Stellurgy.serverState().deckHolds.holdOnDeck(player,
                vsShipUuid == null
                        ? VSIntegration.shipIdOfBlock(dstWorld, afc.pos) : vsShipUuid.toString(),
                sub[0], sub[1], sub[2]);
        return null;
    }

    /**
     * What the arrival's flight-computer lookup actually saw, not merely what it concluded. The
     * placement's own report used to be one {@code null} covering every way the scan can come back
     * empty, so a stalled arrival could not be told apart from a slow one without re-running the
     * scan by hand against a world that had moved on.
     */
    private static final class AfcLookup {
        /** The computer of the ship that crossed, or {@code null} when the scan found none. */
        final BlockPos pos;
        /** The shipyard box scanned, or {@code null} when this world registers no such ship. */
        final AxisAlignedBB yard;
        /** Flight-computer tiles in the destination world's loaded tile list, before any filter. */
        final int computersLoaded;
        /** ...of those, inside {@link #yard} or within {@link #RIDER_RANGE} of the arrival point. */
        final int computersInScope;
        /** ...of those, refused because they POSITIVELY name a different craft. */
        final int rejectedByShipId;
        /** EVERY loaded computer as {@code x,y,z=<durable id>@<ship managing that block>}, in scope
         *  or not — the ids themselves, because a COUNT of rejections says the filter refused and
         *  never says what it was comparing. Deliberately not restricted to the ones in scope: the
         *  question a refused scan raises is whether the id it wanted exists ANYWHERE in this world,
         *  and a list filtered by the failing filter cannot answer it. */
        final List<String> computers;

        AfcLookup(BlockPos pos, AxisAlignedBB yard, int computersLoaded, int computersInScope,
                int rejectedByShipId, List<String> computers) {
            this.pos = pos;
            this.yard = yard;
            this.computersLoaded = computersLoaded;
            this.computersInScope = computersInScope;
            this.rejectedByShipId = rejectedByShipId;
            this.computers = computers;
        }
    }

    /**
     * One line naming the step at which a standing crew member's placement stopped: whether this
     * world registers the ship that crossed at all, how far the computer scan got and on which
     * filter it lost every candidate, and — when a computer WAS found — that no registered ship
     * manages its block yet, which is the one remaining way the deck point can have no world
     * position. Built only on the failing path, at the same cadence as the seated twin.
     */
    private static String describeDeckBlock(WorldServer world, BlockPos anchor, Crew rider,
            EntityPlayerMP player, java.util.UUID expectedShipId, java.util.UUID vsShipUuid,
            AfcLookup afc, double[] sub) {
        StringBuilder sb = new StringBuilder(400);
        sb.append("deck p=").append(player.getName())
                .append(" anchor=").append(anchor.getX()).append(',').append(anchor.getY())
                .append(',').append(anchor.getZ())
                .append(" scannedShip=")
                .append(vsShipUuid == null ? "BY-POSITION" : vsShipUuid.toString())
                .append(" wantShip=").append(expectedShipId)
                .append(" yard=")
                .append(afc.yard == null
                        ? (vsShipUuid == null ? "NONE(no ship is registered in this world)"
                                : "NONE(the crossed ship is not registered here)")
                        : "[" + (int) afc.yard.minX + ".." + (int) afc.yard.maxX + "]x["
                                + (int) afc.yard.minZ + ".." + (int) afc.yard.maxZ + "]")
                // Which ship in THIS world carries the durable id the filter is comparing against —
                // the translation between the two identities a jump holds. A refusal count says the
                // filter said no; this says whether the id it wanted names anything here at all, and
                // the two together separate "the wrong ship landed" from "the right ship landed
                // under a name this jump does not know".
                .append(" durableNames=").append(expectedShipId == null ? "n/a"
                        : String.valueOf(VSIntegration.registeredShipUuid(world,
                                expectedShipId)))
                .append(" afcLoaded=").append(afc.computersLoaded)
                .append(" afcInScope=").append(afc.computersInScope)
                .append(" afcWrongShip=").append(afc.rejectedByShipId)
                .append(" afcAll=").append(afc.computers)
                .append(" afc=").append(afc.pos == null ? "NONE"
                        : afc.pos.getX() + "," + afc.pos.getY() + "," + afc.pos.getZ())
                .append(" stand=").append(fmt(rider.standDx)).append(',').append(fmt(rider.standDy))
                .append(',').append(fmt(rider.standDz))
                .append(" sub=").append(sub == null ? "UNRESOLVED"
                        : fmt(sub[0]) + "," + fmt(sub[1]) + "," + fmt(sub[2]))
                .append(" | ");
        if (afc.pos != null) {
            return sb.append("the flight computer is there, but no REGISTERED ship manages its"
                    + " block, so the deck point has no world position yet").toString();
        }
        if (afc.yard == null && afc.computersInScope == 0) {
            return sb.append("this world does not register the ship that crossed, and no flight"
                    + " computer is loaded within ").append((int) RIDER_RANGE)
                    .append(" blocks of the arrival point either").toString();
        }
        if (afc.computersLoaded == 0) {
            return sb.append("no flight-computer tile is loaded anywhere in this world — the"
                    + " shipyard chunks were force-loaded and still hold none").toString();
        }
        if (afc.computersInScope == 0) {
            return sb.append("every loaded flight computer is outside both the shipyard box and ")
                    .append((int) RIDER_RANGE).append(" blocks of the arrival point").toString();
        }
        return sb.append("every flight computer in scope POSITIVELY names another craft")
                .toString();
    }

    /** Two decimals, so a deck offset stays readable in a one-line block report. */
    private static String fmt(double v) {
        return String.format(java.util.Locale.ROOT, "%.2f", v);
    }

    /**
     * The SUBSPACE position of the flight computer of the ship that arrived at {@code anchor} — and
     * what the scan saw on the way there, so an empty answer names its own step. The standing half
     * of what {@link #seatsOfShipAt} does for seats, over the same shipyard box and with the same
     * chunk force-load, and filtered by the DURABLE ship id so a neighbouring craft's computer is
     * never taken for this one's.
     */
    private static AfcLookup flightComputerOfShipAt(WorldServer world, BlockPos anchor,
            java.util.UUID vsShipUuid, java.util.UUID expectedShipId) {
        AxisAlignedBB yard = yardOfTheShipWeMean(world, anchor, vsShipUuid);
        forceLoadYard(world, yard);
        // Counted to the END of the list rather than stopped at the first match: a count that stops
        // where the answer was found describes the scan's luck, not the world, and these numbers are
        // read to decide whether a stalled arrival was looking in the wrong place. The seat scan
        // beside this one already walks the whole list, so this costs the path nothing new.
        int loaded = 0, inScope = 0, wrongShip = 0;
        BlockPos found = null;
        List<String> seen = new ArrayList<>(4);
        for (TileEntity te : world.loadedTileEntityList) {
            if (!(te instanceof dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer)) {
                continue;
            }
            loaded++;
            BlockPos p = te.getPos();
            if (seen.size() < 6) {
                seen.add(p.getX() + "," + p.getY() + "," + p.getZ() + "="
                        + ((dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer) te)
                                .shipIdOrNull()
                        + "@" + VSIntegration.shipIdOfBlock(world, p));
            }
            boolean inYard = yard != null && yard.contains(new net.minecraft.util.math.Vec3d(
                    p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5));
            boolean nearAnchor = p.distanceSq(anchor) <= RIDER_RANGE * RIDER_RANGE;
            if (!inYard && !nearAnchor) {
                continue;
            }
            inScope++;
            // Skip a computer that names a DIFFERENT craft — never one that names none. A durable id is
            // minted lazily and read back from NBT, so a computer on a hull pasted moments ago can
            // legitimately answer null, and null means "cannot establish", not "somebody else's". The
            // old form compared straight against it, so `!expected.equals(null)` was true and the
            // ARRIVING SHIP'S OWN computer was discarded; the placement then retried against a yard it
            // had excluded itself from until the caller's budget ran out. Measured 2026-08-12, 2 of 3
            // runs once departures began naming their ship: a crew member on his feet stayed on the
            // parked hyperspace hull — aboard, resolved and in the wrong world — while his ship sat in
            // the target cell. Only a positively established mismatch may refuse.
            java.util.UUID computersShip =
                    ((dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer) te).shipIdOrNull();
            if (expectedShipId != null && computersShip != null
                    && !expectedShipId.equals(computersShip)) {
                wrongShip++;
                continue; // another craft's computer sharing the neighbourhood
            }
            if (found == null) {
                found = p;
            }
        }
        return new AfcLookup(found, yard, loaded, inScope, wrongShip, seen);
    }

    /**
     * One line naming the step at which the re-seat's seat lookup stopped: whether any ship claims
     * the arrival point at all, how many seat tiles the scan reached, and for each of them the three
     * things {@link #matchSeat} discriminates on (its AFC link offset, the durable ship id behind
     * that link, and whether its world position resolves). Built only on the failing path.
     */
    private static String describeReseatBlock(WorldServer world, BlockPos anchor,
            List<TilePilotSeat> seats, List<Crew> crew, java.util.UUID expectedShipId,
            java.util.UUID vsShipUuid) {
        AxisAlignedBB yard = yardOfTheShipWeMean(world, anchor, vsShipUuid);
        StringBuilder sb = new StringBuilder(320);
        sb.append("anchor=").append(anchor.getX()).append(',').append(anchor.getY()).append(',')
                .append(anchor.getZ())
                .append(" scannedShip=")
                .append(vsShipUuid == null ? "BY-POSITION" : vsShipUuid.toString())
                .append(" yard=")
                .append(yard == null
                        ? (vsShipUuid == null ? "NONE(no ship is registered in this world)"
                                : "NONE(the crossed ship is not registered here)")
                        : "[" + (int) yard.minX + ".." + (int) yard.maxX + "]x["
                                + (int) yard.minZ + ".." + (int) yard.maxZ + "]")
                .append(" seatsReached=").append(seats.size())
                .append(" crew=").append(crew.size())
                .append(" wantShip=").append(expectedShipId);
        if (!crew.isEmpty()) {
            Crew first = crew.get(0);
            sb.append(" wantLink=").append(first.afcDx).append(',').append(first.afcDy)
                    .append(',').append(first.afcDz);
        }
        if (seats.isEmpty()) {
            sb.append(" | no pilot-seat tile is reachable in the shipyard box or within ")
                    .append((int) RIDER_RANGE).append(" blocks of the arrival point");
            return sb.toString();
        }
        int shown = 0;
        for (TilePilotSeat seat : seats) {
            if (shown++ == 3) {
                sb.append(" | ...").append(seats.size() - 3).append(" more");
                break;
            }
            BlockPos p = seat.getPos();
            BlockPos afc = seat.getFlightComputerPos();
            double[] seatWorld = VSIntegration.getRegisteredSeatWorldPosition(world, p);
            sb.append(" | seat@").append(p.getX()).append(',').append(p.getY()).append(',')
                    .append(p.getZ())
                    .append(" link=").append(afc == null ? "UNSET"
                            : (afc.getX() - p.getX()) + "," + (afc.getY() - p.getY()) + ","
                                    + (afc.getZ() - p.getZ()))
                    .append(" ship=").append(DURABLE_SHIP_ID.apply(seat))
                    .append(" world=").append(seatWorld == null ? "UNRESOLVED"
                            : "ok");
        }
        return sb.toString();
    }

    /**
     * Re-express a PRE-ASSEMBLY boarding across the assembly relocation. A pilot who took the seat
     * while his craft was still loose blocks is riding a mount bound to the seat's build-time world
     * position; assembly cuts those blocks and relocates them into the ship's subspace, so the
     * binding names vacated coordinates and nothing in the control chain resolves - the piloting
     * client never even sends. Once the relocated seat (re-identified by its AFC-link offset, the
     * one relocation-invariant identity) is managed by a live ship, this atomically swaps the stale
     * mount for a freshly-bound one - the same mount recipe every other boarding path ends in, so
     * the pilot keeps his seat with no re-click.
     *
     * <p>The caller owns retry and give-up policy, so the return says which of four things
     * happened: the swap; the relocated seat is not resolvable yet (relocation is asynchronous -
     * retry next tick); the world refused the seat's fresh mount, which leaves the pilot untouched
     * on his stale mount (retry next tick, exactly as for a seat not up yet); or the pilot is not
     * riding the recorded stale mount THIS TICK. The last one is deliberately not treated as final
     * here: a single such observation can be a transient read during entity churn, and cancelling
     * on it once left a pilot permanently on his stale mount - the caller debounces it over
     * consecutive ticks before letting the entry go.</p>
     */
    public enum RebindOutcome { REBOUND, NOT_READY, MOUNT_REFUSED, NOT_ON_STALE_MOUNT }

    public static RebindOutcome rebindAcrossAssembly(WorldServer world, BlockPos anchor,
            EntityPlayerMP player, int staleDummyId, int afcDx, int afcDy, int afcDz,
            java.util.UUID expectedShipId) {
        if (player.hasDisconnected()) return RebindOutcome.NOT_ON_STALE_MOUNT;
        return rebindBodyAcrossAssembly(world, anchor, player, staleDummyId,
                afcDx, afcDy, afcDz, expectedShipId);
    }

    public static RebindOutcome rebindBodyAcrossAssembly(WorldServer world, BlockPos anchor,
            net.minecraft.entity.EntityLivingBase player, int staleDummyId, int afcDx, int afcDy, int afcDz,
            java.util.UUID expectedShipId) {
        if (!player.isEntityAlive() || player.world != world) {
            return RebindOutcome.NOT_ON_STALE_MOUNT; // gone from this world; login-restore owns him
        }
        Entity riding = player.getRidingEntity();
        if (!(riding instanceof EntityDummy) || riding.getEntityId() != staleDummyId) {
            return RebindOutcome.NOT_ON_STALE_MOUNT; // stood up / re-seated - never force him back
        }
        // No crossing identity here: a stale-mount rebind is driven by the player's own position,
        // not by a crossing that knows which ship it created.
        java.util.UUID physicsId = expectedShipId == null ? null
                : VSIntegration.registeredShipUuid(world, expectedShipId);
        TilePilotSeat seat = matchSeatLink(seatsOfShipAt(world, anchor, physicsId),
                afcDx, afcDy, afcDz, expectedShipId, DURABLE_SHIP_ID);
        // getSeatWorldPosition is non-null only for a block MANAGED by a live ship, so a seat tile
        // still sitting at the paste site (relocation unfinished) does not pass - rebinding to it
        // would just go stale again the moment the blocks move.
        double[] seatWorld = seat == null
                ? null : VSIntegration.getSeatWorldPosition(world, seat.getPos());
        if (seat == null || seatWorld == null) {
            return RebindOutcome.NOT_READY; // ship not up yet - retry
        }
        // The new mount is secured before the stale one is touched: a world that refuses it must
        // find him still on the stale mount, so the queue's next pass can ask again.
        EntityDummy dummy = boundDummyForMount(world, seat.getPos(),
                seatWorld[0], seatWorld[1], seatWorld[2]);
        if (dummy == null && dev.stannismod.stellurgy.block.BlockPilotSeat
                .boundDummyAt(world, seat.getPos()) == null) {
            return RebindOutcome.MOUNT_REFUSED;
        }
        // Atomic swap, one tick: a mechanical dismount (not the player leaving his post - the
        // aboard record must survive it, and does: it is re-derived from state, and the state one
        // tick later is "seated on the relocated seat"), the stale mount retired, then the standard
        // mount recipe on the seat's current subspace binding.
        player.dismountRidingEntity();
        riding.setDead();
        player.setPositionAndUpdate(seatWorld[0], seatWorld[1], seatWorld[2]);
        if (dummy == null) {
            return RebindOutcome.NOT_ON_STALE_MOUNT; // seat taken while he rode the stale mount
        }
        player.startRiding(dummy, true);
        return RebindOutcome.REBOUND;
    }

    /** Every pilot-seat tile of the ship at {@code anchor}, found over its subspace shipyard. */
    /**
     * The shipyard box to scan for {@code vsShipUuid}'s seats: that ship's own claim when the caller
     * knows which ship it means, and only otherwise the ship nearest to {@code anchor}.
     *
     * <p>The distinction decides whether an arrival works. A position lookup answers for the CLOSEST
     * registered ship with no distance bound, so in a destination that already holds another craft
     * the arrival scans the stranger's shipyard — no pilot seat in it, ever — while the ship that
     * crossed sits elsewhere in the same world with the crew's own seat aboard. Measured on a failed
     * entry to orbit: the two shipyards were 51,200 blocks apart in one world.</p>
     */
    private static AxisAlignedBB yardOfTheShipWeMean(WorldServer world, BlockPos anchor,
            java.util.UUID vsShipUuid) {
        if (vsShipUuid != null) {
            return VSIntegration.shipyardBoundsOf(world, vsShipUuid);
        }
        return VSIntegration.shipyardBoundsAt(world,
                anchor.getX() + 0.5, anchor.getY() + 0.5, anchor.getZ() + 0.5);
    }

    /**
     * How many pilot-seat tiles the arrival's own seat lookup reaches for {@code vsShipUuid} at
     * {@code anchor} — the exact scan {@link #reseat} runs, exposed so a test can ask it directly
     * instead of inferring it from a crossing that either completed or did not. A {@code null} uuid
     * reproduces the position-keyed lookup.
     */
    public static int countSeatsOfShip(WorldServer world, BlockPos anchor,
            java.util.UUID vsShipUuid) {
        return seatsOfShipAt(world, anchor, vsShipUuid).size();
    }

    private static List<TilePilotSeat> seatsOfShipAt(WorldServer world, BlockPos anchor,
            java.util.UUID vsShipUuid) {
        List<TilePilotSeat> seats = new ArrayList<>();
        AxisAlignedBB yard = yardOfTheShipWeMean(world, anchor, vsShipUuid);
        forceLoadYard(world, yard);
        for (TileEntity te : world.loadedTileEntityList) {
            if (!(te instanceof TilePilotSeat)) {
                continue;
            }
            BlockPos p = te.getPos();
            // Before relocation finishes the seat may still sit at the paste site (near the
            // anchor); after it, inside the shipyard box. Accept both while the ship settles.
            boolean inYard = yard != null && yard.contains(new net.minecraft.util.math.Vec3d(
                    p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5));
            boolean nearAnchor = p.distanceSq(anchor) <= RIDER_RANGE * RIDER_RANGE;
            if (inYard || nearAnchor) {
                seats.add((TilePilotSeat) te);
            }
        }
        return seats;
    }

    /**
     * Force-load {@code yard}'s chunks before anything reads the world's tile list over it — the
     * same force-load-then-scan idiom {@code shipBlockAt}/{@code flightComputerAt} use. Unloading a
     * ship queues its shipyard chunks for unload, and a tile in an unloaded chunk is absent from
     * {@code loadedTileEntityList}, so without this a scan silently finds nothing on exactly the
     * ship that has nobody near it. Loading a CHUNK is not loading the ship: it costs no physics
     * object and does not fight VS's own load policy.
     */
    private static void forceLoadYard(WorldServer world, AxisAlignedBB yard) {
        if (yard == null) {
            return;
        }
        for (int cx = ((int) yard.minX) >> 4; cx <= (((int) yard.maxX) >> 4); cx++) {
            for (int cz = ((int) yard.minZ) >> 4; cz <= (((int) yard.maxZ) >> 4); cz++) {
                world.getChunkProvider().provideChunk(cx, cz);
            }
        }
    }

    /**
     * The durable ship id a seat belongs to: its linked flight computer tile's persisted UUID, or
     * {@code null} while the computer tile is not resolvable (ship still assembling — the caller's
     * retry loop covers that) or has never minted one.
     */
    static final java.util.function.Function<TilePilotSeat, java.util.UUID> DURABLE_SHIP_ID =
            seat -> {
                dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer afc =
                        seat.getFlightComputer();
                return afc == null ? null : afc.shipIdOrNull();
            };

    /**
     * The seat whose AFC-link offset matches {@code rider}'s record — and, when
     * {@code expectedShipId} is given, whose ship (per {@code shipIdOf}) IS that ship — or
     * {@code null}. The offset alone is a weak identity: any two ships built from the same design
     * share it, and the candidate list is gathered by spatial proximity, so without the id check a
     * neighbouring ship's seat can win. A candidate whose id cannot be resolved yet does not match
     * (the callers retry until the destination's tiles are up). Public with the resolver
     * injected so the discrimination is testable without a world.
     */
    public static TilePilotSeat matchSeat(List<TilePilotSeat> seats, Crew rider,
            java.util.UUID expectedShipId,
            java.util.function.Function<TilePilotSeat, java.util.UUID> shipIdOf) {
        return matchSeatLink(seats, rider.afcDx, rider.afcDy, rider.afcDz, expectedShipId, shipIdOf);
    }

    private static TilePilotSeat matchSeatLink(List<TilePilotSeat> seats, int afcDx, int afcDy, int afcDz,
            java.util.UUID expectedShipId,
            java.util.function.Function<TilePilotSeat, java.util.UUID> shipIdOf) {
        for (TilePilotSeat seat : seats) {
            BlockPos afc = seat.getFlightComputerPos();
            if (afc == null) {
                continue;
            }
            BlockPos p = seat.getPos();
            if (afc.getX() - p.getX() != afcDx
                    || afc.getY() - p.getY() != afcDy
                    || afc.getZ() - p.getZ() != afcDz) {
                continue;
            }
            if (expectedShipId != null && !expectedShipId.equals(shipIdOf.apply(seat))) {
                continue; // same design, different craft — never cross-seat
            }
            return seat;
        }
        return null;
    }

    /**
     * The seat's single mount dummy, ready to be ridden: reuse the one already bound to
     * {@code seatPos} (moved to the seat's live world position), or spawn a fresh bound one there.
     *
     * <p>Returns {@code null} for two different reasons, and both are "cannot mount him now" — the
     * existing dummy is occupied (never double-mount a seat, never spawn a second dummy beside it),
     * or the world would not take a fresh one. A caller tells them apart by asking whether a bound
     * dummy exists at all: an occupied chair is a verdict, a refused mount is a seating that has not
     * happened yet.</p>
     */
    private static EntityDummy boundDummyForMount(WorldServer world, BlockPos seatPos,
            double x, double y, double z) {
        EntityDummy existing =
                dev.stannismod.stellurgy.block.BlockPilotSeat.boundDummyAt(world, seatPos);
        if (existing != null) {
            if (!existing.getPassengers().isEmpty()) {
                return null;
            }
            existing.setPosition(x, y, z);
            return existing;
        }
        EntityDummy dummy = new EntityDummy(world, x, y, z);
        dummy.setSeatPos(seatPos);
        // Through the shared arrival spawn, and the answer is READ. This dropped it: an arriving
        // ship's world has nobody in it, so the seat's own chunk is exactly the one nothing has
        // asked for, and `spawnEntity` answers false there without loading it. The dummy was then
        // handed back as though it were in the world and a crew member was mounted onto a body no
        // world held. Same hazard the cargo release had, one call away from it.
        if (!ArrivalSpawn.at(world, dummy, x, y, z)) {
            LOGGER.error("[SPACE] the seat at {} in dim {} could not be given a mount: the world "
                            + "refused the dummy. Nobody is seated there this tick.",
                    seatPos, world.provider.getDimension());
            return null;
        }
        return dummy;
    }
}
