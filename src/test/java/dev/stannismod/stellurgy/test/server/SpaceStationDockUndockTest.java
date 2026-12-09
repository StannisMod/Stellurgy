package dev.stannismod.stellurgy.test.server;

// migrated to AbstractSharedServerTest

import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.StationInfo;
import dev.stannismod.stellurgy.test.StationPads;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.*;

/**
 * dock / undock contract on
 * {@code SpaceStationObject}.
 *
 * The smoke / depth tests in {@link SpaceStationLifecycleSmokeTest} and
 * {@link SpaceStationDepthTest} cover id allocation, fuel accounting,
 * and registry persistence. They do NOT exercise the LANDING-PAD
 * lifecycle: addLandingPad &rarr; setLandingPadAutoLandStatus &rarr;
 * getNextLandingPad &rarr; setPadStatus. That state is what every rocket
 * landing on a station and every rocket lifting off a pad mutates;
 * a subtle regression in this state machine would silently break
 * inter-dim travel for modpack players.
 *
 * What's pinned here:
 *
 * <ul>
 *   <li>{@code add-pad} grows the landing-pad list by 1 and the new
 *       pad starts <em>occupied=false, allowAutoLand=false</em>
 *       (default-state contract — easy to flip in a refactor).</li>
 *   <li>{@code dock} (== getNextLandingPad(true)) returns <em>no pad
 *       available</em> until a pad has been explicitly opted in to
 *       auto-landing. This is a non-obvious gate — a refactor that
 *       defaults pads to auto-land would silently land rockets on pads
 *       the station owner hadn't authorized.</li>
 *   <li>After enabling auto-land, dock returns the pad and marks it
 *       occupied; a second dock for the same pad fails with "no free pad".</li>
 *   <li>{@code undock(<x>,<z>)} frees the pad so the next dock returns
 *       it again.</li>
 *   <li>{@code remove-pad} shrinks the list and the removed pad's pos
 *       is no longer reported by {@code pads}.</li>
 *   <li>Two pads at the same (x,z) — addLandingPad must de-dupe (the
 *       prod code uses {@code !spawnLocations.contains(pos)} via
 *       StationLandingLocation.equals &rarr; BlockPos equality).</li>
 *   <li>{@code dock(commit=false)} reads next-free without consuming.</li>
 * </ul>
 */
public class SpaceStationDockUndockTest extends AbstractSharedServerTest {

    /**
     * The pads this scenario ADDS, and therefore the coordinates its replies must echo.
     *
     * <p>None of these is a threshold: each is an argument the test passes to {@code add-pad},
     * read back from the dock reply. They are named because the same numbers appeared twice apiece
     * — once in the command, once in the assertion — with nothing tying the two together.</p>
     */
    private static final int PAD_BETA_X = 30;
    /** @see #PAD_BETA_X */
    private static final int PAD_BETA_Z = 40;
    /** The pad freed by the undock, which the next dock must reclaim. @see #PAD_BETA_X */
    private static final int PAD_RECLAIMED_X = 50;
    /** The pad the PREVIEW dock reports without taking. @see #PAD_BETA_X */
    private static final int PAD_PREVIEW_X = 70;

    private static final String ID_PATTERN = "id";

    private int createStation() throws Exception {
        String resp = String.join("\n", client().arrange("stellurgytest station create 0"));
        assertTrue("station create failed: " + resp, Reply.of(resp).ok());
        Reply mReply = Reply.of(resp);
        assertTrue("could not parse station id: " + resp, mReply.has(ID_PATTERN));
        return Integer.parseInt(mReply.text(ID_PATTERN));
    }

    private static String ok(java.util.List<String> resp) {
        return String.join("\n", resp);
    }

    /** Pins INV-STN-07 (a dock claims only free pads that opted into auto-land). */
    @Pins("INV-STN-07")
    @RedWitness(member = "SpaceStationObject#getNextLandingPad",
            at = "if (!pos.getOccupied() && pos.getAllowedForAutoLand()) {", replacedBy = "if (!pos.getOccupied()) {",
            fails = "dock must refuse a pad that hasn't opted into auto-land", on = "2026-10-19")
    @Test
    public void dockRejectsPadWithoutAutoLandOptIn() throws Exception {
        // Critical: getNextLandingPad gates on BOTH not-occupied AND
        // allowedForAutoLanding. A pad just added via addLandingPad starts
        // with allowAutoLand=false — dock must NOT silently consume it.
        int id = createStation();
        ok(client().arrange("stellurgytest station add-pad " + id + " 10 20 alpha"));
        String dock = ok(client().act("stellurgytest station dock " + id));
        // `has("ok") && !ok()` and not a bare `!ok()`: the claim is that the verb REPORTED a
        // refusal, and a reply that says nothing at all also fails `ok()`.
        Reply dockRefusal = Reply.of("stellurgytest station dock", dock);
        assertTrue("dock must refuse a pad that hasn't opted into auto-land: " + dock,
                dockRefusal.has("ok") && !dockRefusal.ok()
                        && "no free landing pad".equals(dockRefusal.text("reason")));
    }

    /**
     * Pins INV-STN-07 (a dock claims only free pads that opted into auto-land).
     * Pins INV-STN-24 (dock claims the pad and marks it occupied and undock frees it).
     */
    @Pins({"INV-STN-07", "INV-STN-24"})
    @RedWitness(member = "SpaceStationObject#getNextLandingPad", at = "pos.setOccupied(true);", replacedBy = "",
            fails = "dock must mark the pad occupied=true", on = "2026-10-19")
    @Test
    public void dockClaimsAutoLandPadAndMarksOccupied() throws Exception {
        int id = createStation();
        ok(client().arrange("stellurgytest station add-pad " + id + " " + PAD_BETA_X + " " + PAD_BETA_Z + " beta"));
        ok(client().arrange("stellurgytest station set-autoland " + id + " 30 40 true"));

        String dock = ok(client().act("stellurgytest station dock " + id));
        assertTrue("dock must succeed once pad is auto-land enabled: " + dock,
                Reply.of(dock).ok());
        // Read as NUMBERS: `contains("\"x\":30")` is satisfied by a pad at x=300, and the same
        // prefix trap has already been measured on this producer's pad list.
        Reply docked = Reply.of("stellurgytest station dock", dock);
        assertTrue("dock response must echo the chosen pad coords: " + dock,
                docked.integer("x") == PAD_BETA_X && docked.integer("z") == PAD_BETA_Z);

        // After dock with commit=true, THE pad's occupied flag must flip — asked of the pad at
        // (30, 40) rather than of the list, which would answer for any occupied pad.
        assertTrue("dock must mark the pad occupied=true", pads(id).at(30, 40).occupied);

        // A second dock against the only pad MUST return no-free-pad.
        String dock2 = ok(client().act("stellurgytest station dock " + id));
        Reply secondDock = Reply.of("stellurgytest station dock", dock2);
        assertTrue("second dock with no other free pad must fail: " + dock2,
                secondDock.has("ok") && !secondDock.ok());
    }

    /** Pins INV-STN-24 (dock claims the pad and marks it occupied and undock frees it). */
    @Pins("INV-STN-24")
    @Test
    public void undockReturnsPadToFreePool() throws Exception {
        int id = createStation();
        ok(client().arrange("stellurgytest station add-pad " + id + " 50 60 gamma"));
        ok(client().arrange("stellurgytest station set-autoland " + id + " 50 60 true"));
        ok(client().act("stellurgytest station dock " + id));  // consume

        // Pre-undock: the pad reports occupied=true.
        StationPads.Pad pre = pads(id).at(50, 60);
        assertTrue("pre-undock pad must read occupied=true: " + pre.raw(), pre.occupied);

        String undock = ok(client().arrange("stellurgytest station undock " + id + " 50 60"));
        assertTrue("undock must succeed: " + undock, Reply.of(undock).ok());

        // Post-undock: pad is free again.
        StationPads.Pad post = pads(id).at(50, 60);
        assertFalse("post-undock pad must read occupied=false: " + post.raw(), post.occupied);

        // And the next dock call must successfully reclaim it.
        String reclaim = ok(client().act("stellurgytest station dock " + id));
        assertTrue("post-undock dock must reclaim the just-freed pad: " + reclaim,
                Reply.of(reclaim).ok() && (Reply.of(reclaim).integer("x") == PAD_RECLAIMED_X));
    }

    @Test
    public void dockWithCommitFalseDoesNotConsumePad() throws Exception {
        // The probe forwards commit=false to getNextLandingPad — production
        // path used for "preview which pad WOULD I land on?" checks. The
        // pad must NOT flip to occupied.
        int id = createStation();
        ok(client().arrange("stellurgytest station add-pad " + id + " 70 80 delta"));
        ok(client().arrange("stellurgytest station set-autoland " + id + " 70 80 true"));

        String preview = ok(client().read("stellurgytest station dock " + id + " false"));
        assertTrue("preview dock must report ok and the pad coords: " + preview,
                Reply.of(preview).ok() && (Reply.of(preview).integer("x") == PAD_PREVIEW_X));

        StationPads.Pad previewed = pads(id).at(70, 80);
        assertFalse("preview dock must NOT mark the pad occupied: " + previewed.raw(),
                previewed.occupied);
    }

    /** Pins INV-STN-23 (a new pad starts free with auto-land off and de-dups on position). */
    @Pins("INV-STN-23")
    @RedWitness(member = "StationLandingLocation#equals",
            at = "return pos.equals(((StationLandingLocation) object).getPos());", replacedBy = "return false;",
            fails = "duplicate add at same (x,z) must NOT grow padCount", on = "2026-10-19")
    @Test
    public void addPadIsIdempotentForSamePosition() throws Exception {
        // Production gate: spawnLocations.contains(pos) check uses
        // StationLandingLocation.equals which compares by position. Two
        // adds at the same (x,z) MUST collapse to one entry.
        int id = createStation();
        ok(client().arrange("stellurgytest station add-pad " + id + " 90 90 first"));
        String second = ok(client().arrange(
                "stellurgytest station add-pad " + id + " 90 90 second"));
        // padCount stays 1 even after the duplicate add.
        assertEquals("duplicate add at same (x,z) must NOT grow padCount: " + second,
                1, Reply.of("stellurgytest station add-pad", second).integer("padCount"));
    }

    @Test
    public void removePadShrinksList() throws Exception {
        int id = createStation();
        ok(client().arrange("stellurgytest station add-pad " + id + " 100 100 toremove"));
        ok(client().arrange("stellurgytest station add-pad " + id + " 110 110 keep"));

        String remove = ok(client().arrange("stellurgytest station remove-pad " + id + " 100 100"));
        assertTrue("remove-pad must succeed and report removed=1: " + remove,
                Reply.of(remove).ok() && (Reply.of(remove).integer("removed") == 1));
        assertEquals("padCount must drop to 1 after remove: " + remove,
                1, Reply.of("stellurgytest station remove-pad", remove).integer("padCount"));

        // The remaining pad's coords must still be reachable. Asked as PADS: the two substring
        // pairs this replaces could each be satisfied by the other pad's coordinates.
        StationPads pads = pads(id);
        assertTrue("remaining pad must still be listed: " + pads.raw(), pads.has(110, 110));
        assertFalse("removed pad must be gone from list: " + pads.raw(), pads.has(100, 100));
    }

    @Test
    public void infoExposesPadCountAndFreePadFlag() throws Exception {
        // The free-pad flag downstream tooling (rocket launch UI, station-finder
        // satellite) reads.
        int id = createStation();
        StationInfo empty = station(id);
        assertFalse("empty station: hasFreePad=false (no pads at all): " + empty.raw(),
                empty.hasFreePad());

        ok(client().arrange("stellurgytest station add-pad " + id + " 400 400 p1"));
        StationInfo oneOccupied = station(id);
        // hasFreeLandingPad checks for ANY pad with occupied=false, NOT
        // gating on auto-land. So even a non-auto-land pad reports
        // hasFreePad=true. Pin this contract — it's a separate axis from
        // dock-allocation.
        assertTrue("pad just added (not occupied) -> hasFreePad=true: "
                + oneOccupied.raw(), oneOccupied.hasFreePad());
    }

    /**
     * INV-STN-25: a landing pad belongs to the station it was BUILT on — station A never reports a pad
     * that stands on station B.
     *
     * <p>Two stations, and a landing pad put down on each by a player (the block item placed through the
     * server's own right-click entry, {@code block place}), each a few blocks from its station's spawn
     * point, on a stone block laid there to stand it on. The pad registers itself with whatever station
     * the server decides owns that block position; the verdict reads both stations' pad lists, one read
     * each, and asks of each list both pads: its own present, the other absent.</p>
     *
     * <p>What this does not see: a pad at the edge of a station's cell (the block-to-station decode is
     * exercised at one point per station); a pad added by anything other than a placed block; a client.</p>
     */
    @Pins("INV-STN-25")
    @RedWitness(verdict = "each station must hold the pad built on it",
            member = "TileLandingPad#registerTileWithStation",
            at = "((SpaceStationObject) spaceObj).addLandingPad(pos, name);",
            replacedBy = "",
            fails = "each station must hold the pad built on it", on = "2026-10-26")
    @Test
    public void aPadBelongsToTheStationItWasBuiltOn() throws Exception {
        int stationA = arrange("stellurgytest station create 0").requireOk().integer("id");
        int stationB = arrange("stellurgytest station create 0").requireOk().integer("id");
        int[] padA = putDownPadBeside(stationA);
        int[] padB = putDownPadBeside(stationB);

        StationPads padsOfA = StationPads.byId(c -> read(c).raw(), stationA);
        StationPads padsOfB = StationPads.byId(c -> read(c).raw(), stationB);
        assertEquals("each station must hold the pad built on it and never the other station's — A="
                        + padsOfA.raw() + " B=" + padsOfB.raw(),
                "A holds A's:true A holds B's:false | B holds A's:false B holds B's:true",
                "A holds A's:" + padsOfA.has(padA[0], padA[2]) + " A holds B's:" + padsOfA.has(padB[0], padB[2])
                        + " | B holds A's:" + padsOfB.has(padA[0], padA[2])
                        + " B holds B's:" + padsOfB.has(padB[0], padB[2]));
    }

    /**
     * A player puts a landing pad down three blocks east and south of {@code stationId}'s spawn point, on
     * a stone block laid under it, and the pad's position is answered.
     */
    private int[] putDownPadBeside(int stationId) throws Exception {
        StationInfo info = StationInfo.byId(c -> read(c).raw(), stationId);
        requireArranged("the station must have a spawn point to build beside: " + info, info.hasSpawn());
        int dim = Reply.of(info.raw()).integer("stationDim");
        int x = info.spawnX() + 3;
        int y = info.spawnY();
        int z = info.spawnZ() + 3;
        Reply floor = arrange("stellurgytest place " + dim + " " + x + " " + (y - 1) + " " + z
                + " minecraft:stone");
        requireArranged("a stone block must stand under the pad: " + floor, floor.bool("placed"));
        Reply placed = act("stellurgytest block place " + dim + " " + x + " " + y + " " + z
                + " stellurgy:landingPad 0 90");
        requireArranged("the player's placement must leave a landing pad standing: " + placed,
                "stellurgy:landingpad".equals(placed.text("block")));
        return new int[]{x, y, z};
    }

    @Pins("INV-BLK-07")
    @RedWitness(member = "BlockLandingPad#onBlockAdded",
            at = "((TileLandingPad) tile).registerTileWithStation(worldIn, pos);", replacedBy = "",
            fails = "placing the pad must register its physical position", on = "2026-12-07")
    @RedWitness(member = "BlockLandingPad#breakBlock",
            at = "((TileLandingPad) tile).unregisterTileWithStation(world, pos);", replacedBy = "",
            fails = "breaking the pad must withdraw its physical position", on = "2026-12-07")
    @RedWitness(member = "TileDockingPort#registerTileWithStation", at = "((SpaceStationObject) spaceObj).addDockingPosition(pos, myIdStr);", replacedBy = "",
            fails = "placing the port must register its physical position", on = "2026-12-07")
    @RedWitness(member = "TileDockingPort#invalidate", at = "unregisterTileWithStation(world, pos);", replacedBy = "",
            fails = "breaking the port must withdraw its physical position", on = "2026-12-07")
    @Test
    public void stationPadAndPortRegistrationFollowActualBlockPlacementAndBreak() throws Exception {
        int id = arrange("stellurgytest station create 0").requireOk().integer("id");
        StationInfo info = StationInfo.byId(c -> read(c).raw(), id);
        requireArranged("the station has a physical cell spawn", info.hasSpawn());
        int dim = Reply.of(info.raw()).integer("stationDim");
        int x = info.spawnX() + 3, y = info.spawnY(), z = info.spawnZ() + 3;
        try {
            requireArranged("the station begins with neither fixture pad nor port", pads(id).count() == 0
                    && read("stellurgytest station ports " + id).requireOk().arrayLength("ports") == 0);
            arrange("stellurgytest place " + dim + " " + x + " " + (y - 1) + " " + z + " minecraft:stone").requireOk();
            Reply pad = act("stellurgytest block place " + dim + " " + x + " " + y + " " + z + " stellurgy:landingPad 0 90").requireOk();
            requireArranged("the real pad block was placed", "stellurgy:landingpad".equals(pad.text("block")));
            assertTrue("placing the pad must register its physical position", pads(id).has(x, z));
            act("stellurgytest block break " + dim + " " + x + " " + y + " " + z).requireOk();
            assertFalse("breaking the pad must withdraw its physical position", pads(id).has(x, z));
            Reply port = act("stellurgytest block place " + dim + " " + x + " " + y + " " + z + " stellurgy:stationMarker 0 90").requireOk();
            requireArranged("the real port block was placed", "stellurgy:stationmarker".equals(port.text("block")));
            assertTrue("placing the port must register its physical position", holdsPort(id, x, y, z));
            act("stellurgytest block break " + dim + " " + x + " " + y + " " + z).requireOk();
            assertFalse("breaking the port must withdraw its physical position", holdsPort(id, x, y, z));
        } finally {
            arrange("stellurgytest fill " + dim + " " + x + " " + y + " " + z + " " + x + " " + y + " " + z + " minecraft:air").requireOk();
            arrange("stellurgytest place " + dim + " " + x + " " + (y - 1) + " " + z + " minecraft:air").requireOk();
            arrange("stellurgytest station forget " + id).requireOk();
        }
    }

    @Pins("INV-STN-28")
    @RedWitness(member = "SpaceStationObject#onModuleUnpack", at = "if (targetIds.contains(map.getValue())) {",
            replacedBy = "if (false && targetIds.contains(map.getValue())) {",
            fails = "a matching module must be joined to the station", on = "2026-12-07")
    @RedWitness(member = "SpaceStationObject#onModuleUnpack",
            at = "if (targetIds.contains(map.getValue())) { int loc = targetIds.indexOf(map.getValue());",
            replacedBy = "if (!targetIds.isEmpty()) { int loc = 0;",
            fails = "an unmatched module must leave the station unchanged", on = "2026-12-07")
    @RedWitness(member = "SpaceStationObject#onModuleUnpack", at = "chunk.pasteInWorld(worldObj, xCoord, yCoord, zCoord);",
            replacedBy = "", fails = "a matching module must be joined to the station", on = "2026-12-07")
    @RedWitness(member = "SpaceStationObject#onModuleUnpack", at = "worldObj.setBlockToAir(destTile.getPos().offset(stationFacing));",
            replacedBy = "", fails = "both mated docking ports must disappear", on = "2026-12-07")
    @RedWitness(member = "SpaceStationObject#onModuleUnpack", at = "worldObj.setBlockToAir(destTile.getPos());",
            replacedBy = "", fails = "both mated docking ports must disappear", on = "2026-12-07")
    @Test
    public void stationModulesMateOnlyMatchingPortIdsAndRemoveBothPorts() throws Exception {
        dev.stannismod.stellurgy.test.FixtureSite site = site();
        for (boolean matches : new boolean[]{false, true}) {
            int id = arrange("stellurgytest station create 0").requireOk().integer("id");
            StationInfo info = StationInfo.byId(c -> read(c).raw(), id);
            requireArranged("this is module docking to an already launched station", info.hasSpawn()
                    && Reply.of(info.raw()).integer("orbitingPlanetId") == 0);
            int dim = Reply.of(info.raw()).integer("stationDim");
            int x = info.spawnX() + 3, y = info.spawnY(), z = info.spawnZ() + 3;
            int sx = site.x + (matches ? 8 : 0), sy = site.y, sz = site.z;
            String stationPort = dim + " " + x + " " + y + " " + z;
            String modulePort = site.dim + " " + sx + " " + sy + " " + sz;
            String berth = "berth-" + id;
            try {
                arrange("stellurgytest fill " + dim + " " + x + " " + y + " " + z + " " + (x + 2) + " " + y + " " + z + " minecraft:air").requireOk();
                arrange("stellurgytest place " + stationPort + " stellurgy:stationMarker " + net.minecraft.util.EnumFacing.EAST.getIndex()).requireOk();
                act("stellurgytest docking-port set-id " + stationPort + " own " + berth).requireOk();
                arrange("stellurgytest place " + modulePort + " stellurgy:stationMarker " + net.minecraft.util.EnumFacing.WEST.getIndex()).requireOk();
                arrange("stellurgytest place " + site.dim + " " + (sx + 1) + " " + sy + " " + sz + " minecraft:gold_block").requireOk();
                act("stellurgytest docking-port set-id " + modulePort + " target " + (matches ? berth : "other-" + id)).requireOk();
                requireArranged("the ports face each other without a module rotation",
                        "east".equals(Reply.of(read("stellurgytest block at " + stationPort).object("properties")).text("facing"))
                        && "west".equals(Reply.of(read("stellurgytest block at " + modulePort).object("properties")).text("facing")));
                Reply registered = read("stellurgytest station ports " + id).requireOk();
                requireArranged("the station has exactly its own named port", registered.arrayLength("ports") == 1
                        && berth.equals(registered.elements("ports")[0].text("portId")));
                Reply unpacked = act("stellurgytest station unpack-copy " + id + " " + modulePort
                        + " " + (sx + 1) + " " + sy + " " + sz);
                unpacked.requireOk("the actual module callback returns");
                Reply oldPort = read("stellurgytest block at " + stationPort);
                Reply join = read("stellurgytest block at " + dim + " " + (x + 1) + " " + y + " " + z);
                Reply marker = read("stellurgytest block at " + dim + " " + (x + 2) + " " + y + " " + z);
                System.out.println("STATION module " + matches + " old=" + oldPort.raw() + " join=" + join.raw() + " marker=" + marker.raw());
                if (matches) {
                    assertEquals("a matching module must be joined to the station", "minecraft:gold_block", marker.text("block"));
                    assertTrue("both mated docking ports must disappear", oldPort.bool("isAir") && join.bool("isAir"));
                } else {
                    assertTrue("an unmatched module must leave the station unchanged", "stellurgy:stationmarker".equals(oldPort.text("block"))
                            && join.bool("isAir") && marker.bool("isAir"));
                }
            } finally {
                arrange("stellurgytest fill " + dim + " " + x + " " + y + " " + z + " " + (x + 2) + " " + y + " " + z + " minecraft:air").requireOk();
                arrange("stellurgytest fill " + site.dim + " " + sx + " " + sy + " " + sz + " " + (sx + 1) + " " + sy + " " + sz + " minecraft:air").requireOk();
                arrange("stellurgytest station forget " + id).requireOk();
            }
        }
    }

    private boolean holdsPort(int station, int x, int y, int z) throws Exception {
        Reply ports = read("stellurgytest station ports " + station).requireOk();
        for (Reply port : ports.elements("ports")) {
            // the producer always writes all three coordinates on every port row
            // (TestProbeCommand#handleStation, "ports"); absence is an instrument failure
            if (port.integer("x") == x && port.integer("y") == y && port.integer("z") == z) return true;
        }
        return false;
    }

    /** What the server says about one station. */
    private StationInfo station(int stationId) throws Exception {
        return StationInfo.byId(cmd -> ok(client().read(cmd)), stationId);
    }

    /** Every landing pad the station holds, addressable by position. */
    private StationPads pads(int stationId) throws Exception {
        return StationPads.byId(cmd -> ok(client().read(cmd)), stationId);
    }
}
