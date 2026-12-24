package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.NavStatus;
import dev.stannismod.stellurgy.test.Reply;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Server mechanics of the navigation console: knowledge exchange and jump admission.
 *
 * <p>Observation snapshots come from actual crystal items. Packet scenarios enter through
 * PacketMachine's decoder/executor and the console's server callback. They do not exercise
 * the GUI or client input pipeline. Body-info scenarios additionally observe the encoded FML
 * answer at the server connection; they do not exercise a receiving client or inbound FML
 * dispatch. The direct nav-command scenarios make no claim about those paths.</p>
 */
public class NavigationComputerTest extends AbstractSharedServerTest {

    /** Well away from the other fixtures' build sites, so nothing else in the shared world overlaps. */
    private static final String A = "0 2400 80 2400";
    private static final String B = "0 2410 80 2400";
    /** The flight-computer position the gate is asked about; nothing is built there. */
    private static final String AFC = "2400 82 2400";
    /**
     * A second flight computer that never gets a drive. It has to be a DIFFERENT site: the tests
     * share one world, so a drive another test stood up at {@link #AFC} is still standing there when
     * this one runs, and "no drive aboard" would quietly become "somebody else's drive aboard".
     */
    private static final String AFC_NO_DRIVE = "2440 82 2440";

    /** The gate's own refusal, as the lang key production hands the player. */
    private static final String MESSAGE = "message";

    /**
     * What this scenario BUILT, restated so the assertions read as arithmetic on it.
     *
     * <p>Neither is a threshold: the source crystal is seeded with three addresses and the ship's
     * with two, so "the copy reports three", "the ship ends with five" and "the source still has
     * three" are the arrangement's own numbers read back. They are named because the same three and
     * five appear in five assertions across two methods, and a seeding that changed would otherwise
     * leave them silently asserting the old world.</p>
     */
    private static final int SOURCE_ADDRESSES = 3;
    /** @see #SOURCE_ADDRESSES */
    private static final int SHIP_ADDRESSES_AFTER_COPY = 5;

    /** How many observation-detail profiles each detail-pair scenario runs: the watched body with
     * equal detail and with the contrasting one. Count in profiles. Source: the scenarios' own loops,
     * which all iterate {"TELESCOPE", "ORBIT"}. */
    private static final int DETAIL_PROFILES = 2;

    /** How many information tiers the earned-fields scenario checks. Count in tiers. Source: that
     * scenario's own loop ({"TELESCOPE", "APPROACH", "ORBIT"}). */
    private static final int INFORMATION_TIERS = 3;

    /** The knowledge/proximity profile that parks the ship inside the target body's own cell: the
     * fourth of the five this scenario seeds (far cells, then the same-cell one, then the orbit one).
     * Count in profile indices. Source: the memories array that scenario builds. */
    private static final int SAME_CELL_PROFILE = 3;

    @dev.stannismod.stellurgy.test.contract.Pins("INV-NVG-02")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "the ship keeps what it had", member = "CrystalMemory#copyFrom",
            at = "int changed = 0;", replacedBy = "int changed = 0; entries.clear();",
            fails = "the ship's crystal must hold everything it had plus everything copied", on = "2026-10-26")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "the source keeps what it had", member = "TileNavigationComputer#copySourceIntoShipCrystal",
            at = "ItemMemoryCrystal.writeMemory(shipStack, ship);",
            replacedBy = "ItemMemoryCrystal.writeMemory(shipStack, ship);"
                    + " ItemMemoryCrystal.writeMemory(getStackInSlot(SLOT_SOURCE), new CrystalMemory());",
            fails = "a copy must never take an address off the source crystal", on = "2026-10-26")
    @Test
    public void copyingACrystalAddsToTheShipWithoutTakingFromTheSource() throws Exception {
        placeComputer(A);
        stock(A, 0, 3, 100);
        stock(A, 1, 2, 200);

        String copied = act("stellurgytest nav copy " + A).raw();

        assertTrue("the copy must report the three new addresses: " + copied,
                (Reply.of(copied).integer("changed") == SOURCE_ADDRESSES));
        assertTrue("the ship's crystal must hold everything it had plus everything copied: " + copied,
                (Reply.of(copied).integer("ship") == SHIP_ADDRESSES_AFTER_COPY));
        assertTrue("a copy must never take an address off the source crystal: " + copied,
                (Reply.of(copied).integer("source") == SOURCE_ADDRESSES));
    }

    @Test
    public void erasingTheSourceLeavesTheShipCrystalAlone() throws Exception {
        placeComputer(A);
        stock(A, 0, 3, 300);
        stock(A, 1, 2, 400);
        act("stellurgytest nav copy " + A);

        String erased = act("stellurgytest nav erase " + A).raw();
        NavStatus status = NavStatus.of(read("stellurgytest nav status " + A).raw());

        assertTrue("the source must be blank after an erase: " + erased,
                (Reply.of(erased).integer("source") == 0));
        assertTrue("erasing the source must not touch what the ship knows: " + status.raw(),
                status.shipCrystals == SHIP_ADDRESSES_AFTER_COPY);
    }

    @Test
    public void theJumpGateRefusesAShipWithNoNavigationComputer() throws Exception {
        String verdict = arrange("stellurgytest nav gate 0 500 82 500").raw();

        assertTrue("a ship with no navigation computer cannot jump: " + verdict,
                (!Reply.of(verdict).bool("allowed")));
        assertTrue("and must be told exactly that: " + verdict,
                "msg.jumpgate.nonavcomputer".equals(Reply.of(verdict).text(MESSAGE)));
    }

    @Test
    public void aLinkedComputerWithoutATargetStillRefuses() throws Exception {
        placeComputer(A);
        arrange("stellurgytest nav link " + A + " " + AFC);
        arrange("stellurgytest nav cleartarget " + A);

        String verdict = arrange("stellurgytest nav gate 0 " + AFC).raw();

        assertTrue("having a computer is not having a destination: " + verdict,
                (!Reply.of(verdict).bool("allowed")));
        assertEquals("msg.jumpgate.notarget", Reply.of(verdict).text(MESSAGE));
        assertTrue("the computer itself must have been found: " + verdict,
                Reply.of(verdict).bool("navComputer"));
    }

    @Test
    public void aComputerAndATargetAreNotEnoughWithoutADrive() throws Exception {
        // Knowing where you want to go is not a way of getting there. Before the hyperdrive family
        // existed this ship would have cleared the gate and then had nothing to jump WITH.
        placeComputer(A);
        arrange("stellurgytest nav link " + A + " " + AFC_NO_DRIVE);
        arrange("stellurgytest nav target " + A + " 7 0 0");

        String verdict = arrange("stellurgytest nav gate 0 " + AFC_NO_DRIVE).raw();

        assertTrue("a ship with no field generator cannot jump, however well it is aimed: " + verdict,
                (!Reply.of(verdict).bool("allowed")));
        assertEquals("msg.jumpgate.nodrive", Reply.of(verdict).text(MESSAGE));
    }

    @Test
    public void aComputerATargetAndAChargedDriveClearTheGate() throws Exception {
        placeComputer(A);
        arrange("stellurgytest nav link " + A + " " + AFC);
        arrange("stellurgytest nav target " + A + " 7 0 0");
        arrange("stellurgytest drive build 0 " + AFC);
        arrange("stellurgytest drive charge 0 " + AFC + " full");

        String verdict = arrange("stellurgytest nav gate 0 " + AFC).raw();

        assertTrue("computer aboard, position known, target set, a drive and the burst to open the "
                + "window - nothing refuses this: " + verdict, Reply.of(verdict).bool("allowed"));
        assertTrue("and nothing merely advises either: " + verdict,
                (!Reply.of(verdict).bool("confirm")));
    }

    @dev.stannismod.stellurgy.test.contract.Pins("HYPER-17")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "does not open at all", member = "JumpGate#clauses",
            at = "if (ship.capacitorCharge() >= ship.burstCost()) {", replacedBy = "if (Boolean.TRUE) {",
            fails = "without the burst the window does not open at all", on = "2026-10-26")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "charged, may go", member = "JumpGate#clauses",
            at = "if (ship.capacitorCharge() >= ship.burstCost()) {", replacedBy = "if (Boolean.FALSE) {",
            fails = "and the same ship, charged, may go", on = "2026-10-26")
    @Test
    public void anEmptyCapacitorRefusesTheJumpUntilItHasCharged() throws Exception {
        placeComputer(A);
        arrange("stellurgytest nav link " + A + " " + AFC);
        arrange("stellurgytest nav target " + A + " 7 0 0");
        arrange("stellurgytest drive build 0 " + AFC);

        String flat = arrange("stellurgytest drive charge 0 " + AFC + " empty").raw();
        String refused = arrange("stellurgytest nav gate 0 " + AFC).raw();
        arrange("stellurgytest drive charge 0 " + AFC + " full");
        String allowed = arrange("stellurgytest nav gate 0 " + AFC).raw();

        assertTrue("precondition: the bank really is empty: " + flat, (Reply.of(flat).integer("charge") == 0));
        assertTrue("without the burst the window does not open at all: " + refused,
                (!Reply.of(refused).bool("allowed")));
        assertEquals("msg.jumpgate.capacitorlow", Reply.of(refused).text(MESSAGE));
        assertTrue("and the same ship, charged, may go: " + allowed,
                Reply.of(allowed).bool("allowed"));
    }

    @Test
    public void aHandTypedCoordinateIsAcceptedAsATarget() throws Exception {
        placeComputer(A);
        arrange("stellurgytest nav link " + A + " " + AFC);

        arrange("stellurgytest drive build 0 " + AFC);
        arrange("stellurgytest drive charge 0 " + AFC + " full");

        // Nothing has ever surveyed sector 4242: aiming there is legal, and reckless, on purpose.
        String aimed = arrange("stellurgytest nav target " + A + " 4242 0 0").raw();
        String verdict = arrange("stellurgytest nav gate 0 " + AFC).raw();

        assertTrue("an unsurveyed coordinate is still a coordinate: " + aimed,
                "4242_0_0".equals(Reply.of(aimed).text("target")));
        assertTrue("and the gate lets the pilot take the risk: " + verdict,
                Reply.of(verdict).bool("allowed"));
    }

    @dev.stannismod.stellurgy.test.contract.Pins("INV-NVG-02")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "the peer keeps the union", member = "CrystalSync#sync",
            at = "int changed = a.copyFrom(b);", replacedBy = "a.eraseAll(); int changed = a.copyFrom(b);",
            fails = "...and so must the computer that synced onto the same channel", on = "2026-10-26")
    @Test
    public void syncingOnAChannelLeavesBothComputersHoldingTheUnion() throws Exception {
        placeComputer(A);
        placeComputer(B);
        stock(A, 1, 3, 600);
        stock(B, 1, 2, 700);

        String synced = act("stellurgytest nav sync " + A + " 42").raw();
        NavStatus peerBefore = NavStatus.of(read("stellurgytest nav status " + B).raw());
        act("stellurgytest nav sync " + B + " 42");
        NavStatus peer = NavStatus.of(read("stellurgytest nav status " + B).raw());
        NavStatus self = NavStatus.of(read("stellurgytest nav status " + A).raw());

        assertTrue("the sync must report moving addresses: " + synced,
                Reply.of(synced).has("changed"));
        // One assert per computer, because `self` and `peer` are two separate status fetches taken
        // at two different moments (peer first). Conjoined, "both hold five" was never a statement
        // about any one instant, and a red named neither computer.
        assertEquals("the computer that offered the channel must hold the UNION — its own three"
                        + " addresses plus the two the peer brought; A=" + self.raw(),
                5, self.shipCrystals);
        assertEquals("...and so must the computer that synced onto the same channel — a sync that"
                        + " only moves addresses one way is a copy, not a sync; B=" + peer.raw()
                        + " (B before its own sync: " + peerBefore.raw() + ")",
                5, peer.shipCrystals);
    }

    @Test
    public void aComputerOnNoChannelSyncsWithNobody() throws Exception {
        placeComputer(A);
        placeComputer(B);
        stock(A, 1, 3, 800);
        stock(B, 1, 2, 900);

        String synced = act("stellurgytest nav sync " + A + " 0").raw();
        NavStatus self = NavStatus.of(read("stellurgytest nav status " + A).raw());

        assertTrue("channel 0 must move nothing: " + synced, (Reply.of(synced).integer("changed") == 0));
        assertTrue("a computer nobody put on a channel must not pool its knowledge: " + self.raw(),
                self.shipCrystals == SOURCE_ADDRESSES);
    }

    private void placeComputer(String at) throws Exception {
        String placed = arrange("stellurgytest nav place " + at).raw();
        assertTrue("the navigation computer must be placeable: " + placed, Reply.of(placed).ok());
        act("stellurgytest nav sync " + at + " 0"); // a fresh block starts on no channel
        arrange("stellurgytest nav cleartarget " + at).raw();
    }

    /**
     * Historical observations carry positions, not an assertion that a body is still there. Two
     * dimensions may have observations naming the same cell; refreshing one may name another cell.
     * The real packet decoder/callback must preserve their body identities. No GUI or Netty framing
     * is observed; the pure merge law is covered separately by CrystalMemoryTest.
     */
    @dev.stannismod.stellurgy.test.contract.Pins("INV-NVG-01")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "CrystalEntry#identityKey",
            at = "return namesBody() ? bodyIdentityKey(dimId) : \"cell:\" + coord.cellKey();",
            replacedBy = "return \"cell:\" + coord.cellKey();", verdict = "distinct body identities",
            fails = "two bodies sharing an observed cell remain two destinations", on = "2026-11-27")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "CrystalEntry#identityKey",
            at = "bodyIdentityKey(dimId)", replacedBy = "bodyIdentityKey(dimId) + \":\" + observedTick",
            verdict = "one refreshed body identity",
            fails = "a refreshed body remains one destination after its observed position changes", on = "2026-11-27")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "TileNavigationComputer#useNetworkData",
            at = "copySourceIntoShipCrystal();", replacedBy = "", verdict = "copy packet handoff",
            fails = "two bodies sharing an observed cell remain two destinations", on = "2026-11-27")
    @Test
    public void copyPacketsKeepBodyIdentitiesDistinctAndRefreshEachOnlyOnce() throws Exception {
        dev.stannismod.stellurgy.test.FixtureSite where = site();
        String at = memoryComputer(where);
        int[] moons = read("stellurgytest planet named Luna").intArray("dims");
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the shipped Moon is named unambiguously",
                moons.length == 1 && moons[0] != 0);
        int moon = moons[0];
        int profiles = 0;
        for (String previousDetail : new String[]{"TELESCOPE", "ORBIT"}) {
            seedMemory(at, 1, bodyObservationOnXAxis(0, "PLANET", 500, 10, 100, "earth-history", "TELESCOPE"));
            seedMemory(at, 0, bodyObservationOnXAxis(moon, "MOON", 500, 20, 200, "moon-history", previousDetail));
            Reply input = memorySnapshot(at);
            java.util.List<String> expected = orderedRecords("500_0_0|10|100|earth-history|TELESCOPE|0",
                    "500_0_0|20|200|moon-history|" + previousDetail + "|" + moon);
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("two separate crystals hold historical body observations",
                    recordRows(input, "ship").equals(orderedRecords(expected.get(0)))
                            && recordRows(input, "source").equals(orderedRecords(expected.get(1))));
            memoryPacket(where, 0); // TileNavigationComputer#NET_COPY.
            assertEquals("two bodies sharing an observed cell remain two destinations", expected,
                    recordRows(memorySnapshot(at), "ship"));
            seedMemory(at, 0, bodyObservationOnXAxis(moon, "MOON", 600, 30, 300, "moon-refreshed", "TELESCOPE"));
            memoryPacket(where, 0);
            assertEquals("a refreshed body remains one destination after its observed position changes",
                    orderedRecords("500_0_0|10|100|earth-history|TELESCOPE|0",
                            "600_0_0|30|300|moon-refreshed|TELESCOPE|" + moon),
                    recordRows(memorySnapshot(at), "ship"));
            profiles++;
        }
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("equal-detail and lower-detail body refresh profiles completed", profiles == DETAIL_PROFILES);
    }

    @dev.stannismod.stellurgy.test.contract.Pins({"INV-NVG-01", "INV-NVG-02"})
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "CrystalEntry#identityKey",
            at = "\"cell:\" + coord.cellKey()", replacedBy = "\"cell:\" + coord.cellKey() + \":\" + observedTick",
            verdict = "one point identity despite another observation",
            fails = "an older point observation neither duplicates a destination nor rolls its record back", on = "2026-11-27")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "CrystalEntry#mergeWith",
            at = "if (other.observedTick < observedTick) { return this; }",
            replacedBy = "if (other.observedTick < observedTick) { return other; }", verdict = "older observation refused",
            fails = "an older point observation neither duplicates a destination nor rolls its record back", on = "2026-11-27")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "CrystalEntry#mergeWith",
            at = "if (other.observedTick < observedTick) { return this; }",
            replacedBy = "if (other.observedTick < observedTick) { return other.detail != detail && other.detail.atLeast(detail) ? other : this; }",
            verdict = "greater detail cannot rescue an older observation",
            fails = "an older point observation neither duplicates a destination nor rolls its record back", on = "2026-11-27")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "CrystalMemory#copyFrom", at = "int changed = 0;",
            replacedBy = "int changed = 0; entries.clear();", verdict = "existing destinations retained",
            fails = "an older point observation neither duplicates a destination nor rolls its record back", on = "2026-11-27")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "TileNavigationComputer#copySourceIntoShipCrystal",
            at = "ItemMemoryCrystal.writeMemory(shipStack, ship);",
            replacedBy = "ItemMemoryCrystal.writeMemory(shipStack, ship); ItemMemoryCrystal.writeMemory(getStackInSlot(SLOT_SOURCE), new CrystalMemory());",
            verdict = "source crystal retained", fails = "copying old knowledge leaves the source crystal intact", on = "2026-11-27")
    @Test
    public void aCopyPacketKeepsNewerPointObservationsAndUnrelatedAddresses() throws Exception {
        dev.stannismod.stellurgy.test.FixtureSite where = site();
        String at = memoryComputer(where);
        int profiles = 0;
        for (String offeredDetail : new String[]{"TELESCOPE", "ORBIT"}) {
            seedMemory(at, 1, pointObservationOnXAxis(500, 3, 200, "ship-new", "STATION_SLOT", "TELESCOPE") + ","
                    + pointObservationOnXAxis(600, 5, 300, "ship-only", "STATION_SLOT", "TELESCOPE"));
            seedMemory(at, 0, pointObservationOnXAxis(500, 7, 100, "source-old", "STATION_SLOT", offeredDetail) + ","
                    + pointObservationOnXAxis(700, 9, 150, "source-only", "STATION_SLOT", "TELESCOPE"));
            Reply before = memorySnapshot(at);
            java.util.List<String> shipBefore = recordRows(before, "ship");
            java.util.List<String> sourceBefore = recordRows(before, "source");
            int noBody = dev.stannismod.stellurgy.api.Constants.INVALID_PLANET;
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the offered point is older, with measured equal or greater detail and another local position",
                    shipBefore.equals(orderedRecords("500_0_0|3|200|ship-new|TELESCOPE|" + noBody,
                            "600_0_0|5|300|ship-only|TELESCOPE|" + noBody))
                            && sourceBefore.equals(orderedRecords("500_0_0|7|100|source-old|" + offeredDetail + "|" + noBody,
                                    "700_0_0|9|150|source-only|TELESCOPE|" + noBody)));
            memoryPacket(where, 0);
            Reply after = memorySnapshot(at);
            assertEquals("an older point observation neither duplicates a destination nor rolls its record back",
                    orderedRecords(shipBefore.get(0), shipBefore.get(1), sourceBefore.get(1)), recordRows(after, "ship"));
            assertEquals("copying old knowledge leaves the source crystal intact", sourceBefore, recordRows(after, "source"));
            profiles++;
        }
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("equal-detail and greater-detail stale offers completed", profiles == DETAIL_PROFILES);
    }

    @dev.stannismod.stellurgy.test.contract.Pins({"INV-NVG-01", "INV-NVG-02"})
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "CrystalEntry#mergeWith",
            at = "if (other.observedTick > observedTick) { return other; }",
            replacedBy = "if (other.observedTick > observedTick) { return this; }", verdict = "new observation accepted",
            fails = "a newer point observation refreshes one destination and preserves the others", on = "2026-11-27")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "CrystalEntry#mergeWith",
            at = "if (other.observedTick > observedTick) { return other; }",
            replacedBy = "if (other.observedTick > observedTick) { return other.detail.atLeast(detail) ? other : this; }",
            verdict = "lower detail cannot reject a newer observation",
            fails = "a newer point observation refreshes one destination and preserves the others", on = "2026-11-27")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "TileNavigationComputer#useNetworkData",
            at = "copySourceIntoShipCrystal();", replacedBy = "", verdict = "copy reaches its receiver",
            fails = "a newer point observation refreshes one destination and preserves the others", on = "2026-11-27")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "TileNavigationComputer#copySourceIntoShipCrystal",
            at = "ItemMemoryCrystal.writeMemory(shipStack, ship);",
            replacedBy = "ItemMemoryCrystal.writeMemory(shipStack, ship); ItemMemoryCrystal.writeMemory(getStackInSlot(SLOT_SOURCE), new CrystalMemory());",
            verdict = "new source observation retained", fails = "sharing fresh knowledge leaves its source intact", on = "2026-11-27")
    @Test
    public void aCopyPacketRefreshesOnePointWithoutDuplicatingItOrTakingItsSource() throws Exception {
        dev.stannismod.stellurgy.test.FixtureSite where = site();
        String at = memoryComputer(where);
        int profiles = 0;
        for (String previousDetail : new String[]{"TELESCOPE", "ORBIT"}) {
            seedMemory(at, 1, pointObservationOnXAxis(500, 3, 200, "ship-old", "STATION_SLOT", previousDetail) + ","
                    + pointObservationOnXAxis(600, 5, 300, "ship-only", "STATION_SLOT", "TELESCOPE"));
            seedMemory(at, 0, pointObservationOnXAxis(500, 7, 400, "source-new", "STATION_SLOT", "TELESCOPE"));
            Reply before = memorySnapshot(at);
            java.util.List<String> sourceBefore = recordRows(before, "source");
            int noBody = dev.stannismod.stellurgy.api.Constants.INVALID_PLANET;
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the new observation is fresher even when its measured detail is lower",
                    recordRows(before, "ship").equals(orderedRecords("500_0_0|3|200|ship-old|" + previousDetail + "|" + noBody,
                            "600_0_0|5|300|ship-only|TELESCOPE|" + noBody))
                            && sourceBefore.equals(orderedRecords("500_0_0|7|400|source-new|TELESCOPE|" + noBody)));
            memoryPacket(where, 0);
            Reply after = memorySnapshot(at);
            assertEquals("a newer point observation refreshes one destination and preserves the others",
                    orderedRecords(sourceBefore.get(0), "600_0_0|5|300|ship-only|TELESCOPE|" + noBody),
                    recordRows(after, "ship"));
            assertEquals("sharing fresh knowledge leaves its source intact", sourceBefore, recordRows(after, "source"));
            profiles++;
        }
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("equal-detail and lower-detail fresh offers completed", profiles == DETAIL_PROFILES);
    }

    @dev.stannismod.stellurgy.test.contract.Pins("INV-NVG-02")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "CrystalSync#sync", at = "int changed = a.copyFrom(b);",
            replacedBy = "int changed = 0;", verdict = "receiver gains the peer's knowledge",
            fails = "the syncing crystal receives the union and the fresher observation", on = "2026-11-27")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "TileNavigationComputer#syncOnChannel",
            at = "ItemMemoryCrystal.writeMemory(ourStack, ours);", replacedBy = "", verdict = "receiver writeback",
            fails = "the syncing crystal receives the union and the fresher observation", on = "2026-11-27")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "CrystalSync#sync", at = "changed += b.copyFrom(beforeA);",
            replacedBy = "", verdict = "peer gains receiver's knowledge",
            fails = "the peer also receives the union without surrendering its fresher observation", on = "2026-11-27")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "TileNavigationComputer#syncOnChannel",
            at = "ItemMemoryCrystal.writeMemory(peerStack, theirs);", replacedBy = "", verdict = "peer writeback",
            fails = "the peer also receives the union without surrendering its fresher observation", on = "2026-11-27")
    @Test
    public void syncPacketsKeepBothCrystalsHoldingTheirUnionAndFreshestObservation() throws Exception {
        dev.stannismod.stellurgy.test.FixtureSite left = plot().siteAt(dev.stannismod.stellurgy.test.Plot.SIZE / 4,
                dev.stannismod.stellurgy.test.Plot.SIZE / 4);
        dev.stannismod.stellurgy.test.FixtureSite right = plot().siteAt(3 * dev.stannismod.stellurgy.test.Plot.SIZE / 4,
                dev.stannismod.stellurgy.test.Plot.SIZE / 4);
        String a = memoryComputer(left);
        String b = memoryComputer(right);
        int profiles = 0;
        for (String olderDetail : new String[]{"TELESCOPE", "ORBIT"}) {
            seedMemory(a, 1, pointObservationOnXAxis(500, 3, 300, "a-new", "STATION_SLOT", "TELESCOPE") + ","
                    + pointObservationOnXAxis(600, 5, 100, "a-only", "STATION_SLOT", "TELESCOPE"));
            seedMemory(b, 1, pointObservationOnXAxis(500, 7, 100, "b-old", "STATION_SLOT", olderDetail) + ","
                    + pointObservationOnXAxis(700, 9, 200, "b-only", "STATION_SLOT", "TELESCOPE"));
            int noBody = dev.stannismod.stellurgy.api.Constants.INVALID_PLANET;
            java.util.List<String> expected = orderedRecords("500_0_0|3|300|a-new|TELESCOPE|" + noBody,
                    "600_0_0|5|100|a-only|TELESCOPE|" + noBody, "700_0_0|9|200|b-only|TELESCOPE|" + noBody);
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("both endpoints have distinct knowledge and measured competing age/detail",
                    recordRows(memorySnapshot(a), "ship").equals(orderedRecords(expected.get(0), expected.get(1)))
                            && recordRows(memorySnapshot(b), "ship").equals(orderedRecords(
                                    "500_0_0|7|100|b-old|" + olderDetail + "|" + noBody, expected.get(2))));
            // TileNavigationComputer#NET_SYNC is 5; the channel is this experiment's own nonzero id.
            try {
                memoryPacket(left, 5, 12345);
                memoryPacket(right, 5, 12345);
                assertEquals("the syncing crystal receives the union and the fresher observation", expected,
                        recordRows(memorySnapshot(b), "ship"));
                assertEquals("the peer also receives the union without surrendering its fresher observation", expected,
                        recordRows(memorySnapshot(a), "ship"));
            } finally {
                memoryPacket(left, 5, 0);
                memoryPacket(right, 5, 0);
            }
            profiles++;
        }
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("equal-detail and competing-detail sync profiles completed", profiles == DETAIL_PROFILES);
    }

    @dev.stannismod.stellurgy.test.contract.Pins("INV-NVG-06")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "TileNavigationComputer#answerBodyInfo",
            at = "NavInfoRedaction.redact(NavBodyView.of(body, entry), tier)",
            replacedBy = "NavBodyView.of(body, entry)", verdict = "server redacts before encoding",
            fails = "the actual outbound bytes contain exactly the earned body fields and values", on = "2026-11-27")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "NavInfoRedaction#redact",
            at = "e.getKey() != null && PlanetInfoField.isVisible(e.getKey(), tier)",
            replacedBy = "e.getKey() != null", verdict = "unearned fields excluded",
            fails = "the actual outbound bytes contain exactly the earned body fields and values", on = "2026-11-27")
    @Test
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "TileNavigationComputer#answerBodyInfo",
            at = "PacketNavBodyInfo.of(tier,", replacedBy = "PacketNavBodyInfo.of(InfoTier.TELESCOPE,",
            verdict = "memory tier is encoded unchanged", fails = "the packet carries the crystal's earned tier without a ship position", on = "2026-11-27")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "PacketNavBodyInfo#write",
            at = "buffer.writeInt(fields.size());", replacedBy = "buffer.writeInt(0);",
            verdict = "all encoded fields are disclosed by the wire count", fails = "no undisclosed trailing fields are hidden behind the wire count", on = "2026-11-27")
    public void selectedBodyFieldsAreRedactedBeforeTheyReachTheConnection() throws Exception {
        dev.stannismod.stellurgy.test.FixtureSite where = site();
        String at = memoryComputer(where);
        Reply context = read("stellurgytest nav body-view " + at + " 0").requireOk("registered Earth and its full server view");
        com.google.gson.JsonObject full = new com.google.gson.JsonParser().parse(context.raw()).getAsJsonObject().getAsJsonObject("full");
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("Earth supplies a private biome field and public identity",
                full.has("BIOMES") && full.has("NAME") && full.has("COORDINATE"));
        int profiles = 0;
        for (String tier : new String[]{"TELESCOPE", "APPROACH", "ORBIT"}) {
            seedSelectedEarth(at, context, tier);
            java.util.Map<String, String> expected = new java.util.LinkedHashMap<>();
            for (java.util.Map.Entry<String, com.google.gson.JsonElement> field : full.entrySet()) {
                // PlanetInfoField's declared schema: all fields NavBodyView currently supplies are
                // telescope fields except BIOMES, which requires approach. Fail if that supplier grows.
                dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the supplied field has an explicit schema expectation",
                        java.util.Arrays.asList("COORDINATE", "NAME", "TOPOLOGY", "ATMOSPHERE_DENSITY",
                                "ATMOSPHERE_PRESENCE", "TEMPERATURE", "MASS", "BIOMES").contains(field.getKey()));
                if (!"BIOMES".equals(field.getKey()) || !"TELESCOPE".equals(tier)) {
                    expected.put(field.getKey(), field.getValue().getAsString());
                }
            }
            com.google.gson.JsonObject wire = selectAndReadBodyWire(where);
            java.util.Map<String, String> received = new com.google.gson.Gson().fromJson(wire.get("fields"),
                    new com.google.gson.reflect.TypeToken<java.util.LinkedHashMap<String, String>>() { }.getType());
            assertEquals("the actual outbound bytes contain exactly the earned body fields and values", expected, received);
            assertEquals("the packet carries the crystal's earned tier without a ship position", tier, wire.get("tier").getAsString());
            profiles++;
        }
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("all three information tiers were checked", profiles == INFORMATION_TIERS);
    }

    @dev.stannismod.stellurgy.test.contract.Pins("INV-NVG-07")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "NavInfoRedaction#tierFor",
            at = "return recorded.atLeast(byProximity) ? recorded : byProximity;", replacedBy = "return byProximity;",
            verdict = "memory is not forgotten at a distance", fails = "the selected body answer preserves both memory and proximity knowledge", on = "2026-11-27")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "NavInfoRedaction#tierFor",
            at = "return recorded.atLeast(byProximity) ? recorded : byProximity;", replacedBy = "return recorded;",
            verdict = "proximity upgrades old memory", fails = "the selected body answer preserves both memory and proximity knowledge", on = "2026-11-27")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "TileNavigationComputer#answerBodyInfo",
            at = "entry.detail()", replacedBy = "null", verdict = "the console supplies crystal knowledge",
            fails = "the selected body answer preserves both memory and proximity knowledge", on = "2026-11-27")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "TileNavigationComputer#answerBodyInfo",
            at = "NavInfoRedaction.tierFor(shipCoord(), body.name(),", replacedBy = "NavInfoRedaction.tierFor(null, body.name(),",
            verdict = "the console supplies ship proximity", fails = "the selected body answer preserves both memory and proximity knowledge", on = "2026-11-27")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "TileNavigationComputer#answerBodyInfo",
            at = "PacketNavBodyInfo.of(tier,", replacedBy = "PacketNavBodyInfo.of(InfoTier.TELESCOPE,",
            verdict = "the earned tier reaches the wire", fails = "the selected body answer preserves both memory and proximity knowledge", on = "2026-11-27")
    @Test
    public void selectedBodyAnswersKeepTheBetterOfMemoryAndShipProximity() throws Exception {
        dev.stannismod.stellurgy.test.FixtureSite where = site();
        where.makeRoom(c -> arrange(c).raw(), 0, 2, "the linked navigation and flight computers");
        String at = where.dim + " " + where.x + " " + where.y + " " + where.z;
        arrange("stellurgytest nav place " + at).requireOk("navigation console");
        String ship = arrange("stellurgytest nav flight-computer " + at + " " + (where.x + 1) + " " + where.y + " " + where.z)
                .requireOk("an actual linked flight computer with its own id").text("shipId");
        Reply body = read("stellurgytest nav body-view " + at + " 0").requireOk("the registered body's current position");
        com.google.gson.JsonArray address = new com.google.gson.JsonParser().parse(body.raw()).getAsJsonObject().getAsJsonArray("coord");
        long[] coord = new long[6];
        for (int i = 0; i < coord.length; i++) coord[i] = address.get(i).getAsLong();
        long orbitZone = body.longInteger("orbitZoneBlocks");
        String[] memories = {"TELESCOPE", "APPROACH", "ORBIT", "TELESCOPE", "TELESCOPE"};
        String[] earned = {"TELESCOPE", "APPROACH", "ORBIT", "APPROACH", "ORBIT"};
        String occupiedCell = null;
        int profiles = 0;
        try {
            for (int profile = 0; profile < memories.length; profile++) {
                long[] position = coord.clone();
                if (profile < 3) position[0] += 100; // A hundred galactic cells separates the far observer.
                else if (profile == 3) position[3] += orbitZone * 4;
                StringBuilder settle = new StringBuilder("stellurgytest space ledger-settle ").append(ship);
                for (long component : position) settle.append(' ').append(component);
                Reply settled = arrange(settle.toString()).requireOk("the ship's declared galactic position");
                String previousCell = occupiedCell;
                occupiedCell = settled.text("cellKey");
                if (previousCell != null && !previousCell.equals(occupiedCell)) {
                    arrange("stellurgytest space release " + previousCell).requireOk("the previous unoccupied fixture cell");
                }
                Reply measured = read("stellurgytest nav body-view " + at + " 0").requireOk("actual ship-to-body geometry");
                double distance = new com.google.gson.JsonParser().parse(measured.raw()).getAsJsonObject().get("distance").getAsDouble();
                dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the declared far, same-cell and orbit profiles are physically distinct",
                        profile < SAME_CELL_PROFILE ? !measured.text("shipCell").equals(measured.text("cell")) && distance > orbitZone
                                : profile == SAME_CELL_PROFILE ? measured.text("shipCell").equals(measured.text("cell")) && distance > orbitZone
                                : distance < orbitZone / 2);
                seedSelectedEarth(at, body, memories[profile]);
                com.google.gson.JsonObject wire = selectAndReadBodyWire(where);
                assertEquals("the selected body answer preserves both memory and proximity knowledge", earned[profile], wire.get("tier").getAsString());
                profiles++;
            }
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("all five knowledge/proximity profiles completed", profiles == memories.length);
        } finally {
            arrange("stellurgytest space ledger-forget " + ship).requireOk("release the fixture ship's ledger row");
            if (occupiedCell != null) arrange("stellurgytest space release " + occupiedCell).requireOk("release the fixture's cell slot");
        }
    }

    @dev.stannismod.stellurgy.test.contract.Pins({"MECH-IVC-01", "MECH-IVC-09"})
    @dev.stannismod.stellurgy.test.contract.RedWitness(
            member = "dev.stannismod.stellurgy.inventory.GuiHandler#getServerGuiElement",
            at = "if (isNavComputerGui(ID, world, x, y, z)) {",
            replacedBy = "if (Boolean.FALSE && isNavComputerGui(ID, world, x, y, z)) {",
            verdict = "nav console id and tile intercepted",
            fails = "MODULARNOINV on a navigation console must serve ContainerNavigationComputer via GuiHandler",
            on = "2026-12-24")
    @Test
    public void navConsoleInterceptionElevenSlotsAndReachGate() throws Exception {
        dev.stannismod.stellurgy.test.FixtureSite where = site();
        String at = memoryComputer(where);
        String standAt = "stellurgytest player ensure-fake " + where.dim + " " + (where.x + 0.5)
                + " " + where.y + " " + (where.z + 0.5);
        act(standAt).requireOk("the headless player stands at the console");
        int guiId = dev.stannismod.stellurgy.libvulpes.inventory.GuiHandler.guiId.MODULARNOINV.ordinal();
        try {
            dev.stannismod.stellurgy.test.Events events = serverEvents();
            long servedMark = events.markInstrumented();
            Reply open = arrange("stellurgytest client screen " + guiId + " " + at);
            assertTrue("MODULARNOINV on a navigation console must serve ContainerNavigationComputer via GuiHandler: " + open.raw(),
                    open.ok() && "ContainerNavigationComputer".equals(open.text("container")));
            String served = events.since(servedMark, "gui_container_served");
            java.util.List<String> atConsole = dev.stannismod.stellurgy.test.Events.recordsWhereAll(served,
                    "at", where.x + "," + where.y + "," + where.z);
            assertTrue("the handler's own trace names the console's container: " + served,
                    !atConsole.isEmpty() && "ContainerNavigationComputer".equals(
                            dev.stannismod.stellurgy.test.Events.text(atConsole.get(atConsole.size() - 1), "container")));
            // The same id asked at a position with no navigation computer still reaches the handler
            // and never serves the console's container: the interception is about the tile, never
            // about owning the id. The ask itself is recorded at the handler's HEAD — libVulpes'
            // delegation refuses a bare position by throwing, which leaves the ask without a served
            // record, and the console's container is exactly what must not answer that ask.
            arrange("stellurgytest client screen " + guiId + " " + where.dim + " " + (where.x + 40)
                    + " " + where.y + " " + (where.z + 40));
            String airAt = (where.x + 40) + "," + where.y + "," + (where.z + 40);
            String asked = events.since(servedMark, "gui_container_requested");
            assertTrue("the same MODULARNOINV id away from any console still reaches the handler: " + asked,
                    !dev.stannismod.stellurgy.test.Events.recordsWhereAll(asked, "at", airAt).isEmpty());
            served = events.since(servedMark, "gui_container_served");
            assertTrue("a MODULARNOINV request away from any navigation console never serves the console's container: " + served,
                    dev.stannismod.stellurgy.test.Events.recordsWhereAll(served, "at", airAt,
                            "container", "ContainerNavigationComputer").isEmpty());
            com.google.gson.JsonObject screen = serverSlotsObj();
            assertEquals("the console's window carries exactly its two crystal slots and the hotbar: " + screen,
                    11, screen.getAsJsonArray("slots").size());
            for (int slotNumber = 0; slotNumber <= 10; slotNumber++) {
                com.google.gson.JsonObject slot = slotObj(screen, slotNumber);
                assertEquals("slot " + slotNumber + " sits on the inventory it belongs to: " + screen,
                        slotNumber < 2 ? dev.stannismod.stellurgy.tile.TileNavigationComputer.class.getSimpleName()
                                : net.minecraft.entity.player.InventoryPlayer.class.getSimpleName(),
                        slot.get("inventory").getAsString());
                assertEquals("slot " + slotNumber + " keeps its own inventory index: " + screen,
                        slotNumber < 2 ? slotNumber : slotNumber - 2, slot.get("index").getAsInt());
            }
            assertEquals("the freshly opened screen holds nothing on the cursor: " + screen,
                    0, screen.get("cursorCount").getAsInt());
            Reply modules = act("stellurgytest nav modules " + at);
            assertTrue("the console's own module answer names the real container's slot count: " + modules.raw(),
                    modules.bool("built") && modules.integer("slots") == 11 && modules.integer("modules") == 0);
            Reply near = read("stellurgytest client can-interact");
            assertTrue("the open console serves the player standing at it: " + near.raw(), near.bool("canInteract"));
            act("stellurgytest player ensure-fake " + where.dim + " " + (where.x + 24.5) + " " + where.y
                    + " " + (where.z + 0.5)).requireOk("the headless player walks out of reach");
            Reply far = read("stellurgytest client can-interact");
            assertTrue("a player twenty-four blocks away is outside the console's reach gate: " + far.raw(),
                    !far.bool("canInteract"));
            act(standAt).requireOk("the headless player returns to the console");
            Reply back = read("stellurgytest client can-interact");
            assertTrue("the console serves the player again once he is back: " + back.raw(), back.bool("canInteract"));
        } finally {
            arrange("stellurgytest client close-screen");
            act("stellurgytest player ensure-fake " + where.dim + " 0 64 0");
        }
    }

    @dev.stannismod.stellurgy.test.contract.Pins("MECH-IVC-09")
    @dev.stannismod.stellurgy.test.contract.RedWitness(
            member = "dev.stannismod.stellurgy.inventory.NavCrystalSlot#isItemValid",
            at = "return ItemMemoryCrystal.isCrystal(stack);",
            replacedBy = "return Boolean.TRUE;",
            verdict = "crystal slots reject non-crystals",
            fails = "iron stack never enters crystal slots 0 or 1 via PICKUP slotClick",
            on = "2026-12-24")
    @Test
    public void crystalSlotsRejectNonCrystalsAndCapStackOneThroughSlotClick() throws Exception {
        dev.stannismod.stellurgy.test.FixtureSite where = site();
        String at = memoryComputer(where);
        act("stellurgytest player ensure-fake " + where.dim + " " + (where.x + 0.5) + " " + where.y + " " + (where.z + 0.5))
                .requireOk("the headless player stands at the console");
        int guiId = dev.stannismod.stellurgy.libvulpes.inventory.GuiHandler.guiId.MODULARNOINV.ordinal();
        try {
            Reply open = arrange("stellurgytest client screen " + guiId + " " + at);
            assertTrue("console container opens for slot admission test: " + open.raw(),
                    open.ok() && "ContainerNavigationComputer".equals(open.text("container")));
            arrange("stellurgytest client cursor minecraft:iron_ingot 2").requireOk("two iron on the cursor");
            act("stellurgytest client click 0 0 PICKUP");
            act("stellurgytest client click 1 0 PICKUP");
            com.google.gson.JsonObject refused = serverSlotsObj();
            assertEquals("iron stack never enters crystal slots 0 or 1 via PICKUP slotClick: " + refused,
                    0, slotObj(refused, 0).get("stackCount").getAsInt() + slotObj(refused, 1).get("stackCount").getAsInt());
            assertEquals("the refused stack stays whole on the cursor: " + refused,
                    "minecraft:iron_ingot", refused.get("cursorItem").getAsString());
            arrange("stellurgytest client cursor stellurgy:memorycrystal 2").requireOk("two crystals on the cursor");
            act("stellurgytest client click 0 0 PICKUP");
            com.google.gson.JsonObject admitted = serverSlotsObj();
            assertEquals("crystal slot accepts at most one crystal stack item via slotClick: " + admitted,
                    1, slotObj(admitted, 0).get("stackCount").getAsInt());
            assertEquals("and what landed is a memory crystal: " + admitted,
                    "stellurgy:memorycrystal", slotObj(admitted, 0).get("stackItem").getAsString());
        } finally {
            arrange("stellurgytest client cursor minecraft:air 0");
            arrange("stellurgytest client close-screen");
            act("stellurgytest player ensure-fake " + where.dim + " 0 64 0");
        }
    }

    @dev.stannismod.stellurgy.test.contract.Pins("MECH-IVC-09")
    @dev.stannismod.stellurgy.test.contract.RedWitness(
            member = "dev.stannismod.stellurgy.inventory.ContainerNavigationComputer#transferStackInSlot",
            at = "mergeItemStack(stack, 1, 2, false);",
            replacedBy = "mergeItemStack(stack, 0, 1, false);",
            verdict = "hotbar crystal quick-move targets ship slot only",
            fails = "shift-click of hotbar crystal fills slot 1 and leaves slot 0 empty",
            on = "2026-12-24")
    @Test
    public void shiftClickCrystalTargetsOnlyShipSlotAndRefusesWithoutLoop() throws Exception {
        dev.stannismod.stellurgy.test.FixtureSite where = site();
        String at = memoryComputer(where);
        act("stellurgytest player ensure-fake " + where.dim + " " + (where.x + 0.5) + " " + where.y + " " + (where.z + 0.5))
                .requireOk("the headless player stands at the console");
        int guiId = dev.stannismod.stellurgy.libvulpes.inventory.GuiHandler.guiId.MODULARNOINV.ordinal();
        try {
            Reply open = arrange("stellurgytest client screen " + guiId + " " + at);
            assertTrue("console container opens for the transfer test: " + open.raw(),
                    open.ok() && "ContainerNavigationComputer".equals(open.text("container")));
            // Whatever an earlier scenario left in the console's crystal slots leaves through real
            // clicks: PICKUP it onto the cursor and deposit it in the hotbar.
            com.google.gson.JsonObject start = serverSlotsObj();
            for (int slotNumber = 0; slotNumber <= 1; slotNumber++) {
                if (slotObj(start, slotNumber).get("stackCount").getAsInt() > 0) {
                    act("stellurgytest client click " + slotNumber + " 0 PICKUP");
                    act("stellurgytest client click 9 0 PICKUP");
                }
            }
            com.google.gson.JsonObject cleared = serverSlotsObj();
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the console's crystal slots start empty",
                    slotObj(cleared, 0).get("stackCount").getAsInt() == 0
                            && slotObj(cleared, 1).get("stackCount").getAsInt() == 0);
            arrange("stellurgytest client cursor stellurgy:memorycrystal 1").requireOk("a crystal on the cursor");
            act("stellurgytest client click 2 0 PICKUP");
            arrange("stellurgytest client cursor minecraft:iron_ingot 1").requireOk("an iron ingot on the cursor");
            act("stellurgytest client click 3 0 PICKUP");
            com.google.gson.JsonObject loaded = serverSlotsObj();
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the hotbar holds one crystal and one iron",
                    slotObj(loaded, 2).get("stackCount").getAsInt() == 1
                            && "stellurgy:memorycrystal".equals(slotObj(loaded, 2).get("stackItem").getAsString())
                            && slotObj(loaded, 3).get("stackCount").getAsInt() == 1
                            && "minecraft:iron_ingot".equals(slotObj(loaded, 3).get("stackItem").getAsString()));
            // A hotbar crystal quick-moves into the ship's own slot and nowhere else.
            act("stellurgytest client click 2 0 QUICK_MOVE");
            com.google.gson.JsonObject moved = serverSlotsObj();
            assertTrue("shift-click of hotbar crystal fills slot 1 and leaves slot 0 empty: " + moved,
                    slotObj(moved, 1).get("stackCount").getAsInt() == 1
                            && slotObj(moved, 0).get("stackCount").getAsInt() == 0);
            assertEquals("the hotbar slot the crystal left is empty: " + moved,
                    0, slotObj(moved, 2).get("stackCount").getAsInt());
            // A second, distinct crystal cannot join the first, and the refusal terminates.
            arrange("stellurgytest client cursor stellurgy:memorycrystal 1").requireOk("a second crystal on the cursor");
            act("stellurgytest client click 2 0 PICKUP");
            act("stellurgytest client click 2 0 QUICK_MOVE");
            com.google.gson.JsonObject second = serverSlotsObj();
            assertTrue("a second distinct crystal is refused without a loop: " + second,
                    slotObj(second, 1).get("stackCount").getAsInt() == 1
                            && slotObj(second, 2).get("stackCount").getAsInt() == 1);
            // A hotbar iron quick-move touches no crystal slot at all.
            act("stellurgytest client click 3 0 QUICK_MOVE");
            com.google.gson.JsonObject iron = serverSlotsObj();
            assertTrue("a hotbar iron quick-move touches no crystal slot: " + iron,
                    slotObj(iron, 1).get("stackCount").getAsInt() == 1
                            && "stellurgy:memorycrystal".equals(slotObj(iron, 1).get("stackItem").getAsString())
                            && slotObj(iron, 0).get("stackCount").getAsInt() == 0
                            && slotObj(iron, 3).get("stackCount").getAsInt() == 1);
            // A crystal already in the source slot quick-moves to the hotbar, never the ship slot.
            arrange("stellurgytest client cursor stellurgy:memorycrystal 1").requireOk("a crystal for the source slot");
            act("stellurgytest client click 0 0 PICKUP");
            com.google.gson.JsonObject staged = serverSlotsObj();
            int hotbarBefore = 0;
            for (int slotNumber = 2; slotNumber <= 10; slotNumber++) {
                hotbarBefore += slotObj(staged, slotNumber).get("stackCount").getAsInt();
            }
            act("stellurgytest client click 0 0 QUICK_MOVE");
            com.google.gson.JsonObject routed = serverSlotsObj();
            int hotbarAfter = 0;
            for (int slotNumber = 2; slotNumber <= 10; slotNumber++) {
                hotbarAfter += slotObj(routed, slotNumber).get("stackCount").getAsInt();
            }
            assertTrue("a source-slot crystal quick-moves to the hotbar and never the ship slot: " + routed,
                    slotObj(routed, 0).get("stackCount").getAsInt() == 0
                            && slotObj(routed, 1).get("stackCount").getAsInt() == 1
                            && hotbarAfter == hotbarBefore + 1);
        } finally {
            arrange("stellurgytest client cursor minecraft:air 0");
            arrange("stellurgytest client close-screen");
            act("stellurgytest player ensure-fake " + where.dim + " 0 64 0");
        }
    }

    @dev.stannismod.stellurgy.test.contract.Pins({"MECH-NVG-10", "INV-NVG-14"})
    @dev.stannismod.stellurgy.test.contract.RedWitness(
            member = "TileNavigationComputer#answerSelectedBodyInfo",
            at = "GalacticCoord where = entry.coord();",
            replacedBy = "GalacticCoord where = target;",
            verdict = "inspect reads pin coordinate not target",
            fails = "NET_INSPECT for pin A must deliver exactly one body-info packet on requester connection",
            on = "2026-12-24")
    @dev.stannismod.stellurgy.test.contract.RedWitness(
            member = "TileNavigationComputer#answerSelectedBodyInfo",
            at = "NavInfoRedaction.redact(NavBodyView.of(body, entry), tier)",
            replacedBy = "NavBodyView.of(body, entry)",
            verdict = "inspect redacts before encoding",
            fails = "the NET_INSPECT outbound bytes contain exactly pin A's earned body fields and values",
            on = "2026-12-24")
    @dev.stannismod.stellurgy.test.contract.RedWitness(
            member = "TileNavigationComputer#useNetworkData",
            at = "answerSelectedBodyInfo(player, selectedEntry);",
            replacedBy = "disarm();",
            verdict = "inspect branch answers rather than disarming",
            fails = "NET_INSPECT for pin A must deliver exactly one body-info packet on requester connection",
            on = "2026-12-24")
    @Test
    public void inspectPacketAnswersPinANotTargetAndKeepsCommitment() throws Exception {
        dev.stannismod.stellurgy.test.FixtureSite where = site();
        String at = memoryComputer(where);
        BodyPins pins = seedTwoBodyPins(at);
        String standAt = "stellurgytest player ensure-fake " + where.dim + " " + (where.x + 0.5)
                + " " + where.y + " " + (where.z + 0.5);
        try {
            // The recorder is attached before the arm: the arm's own feedback is a chat packet to
            // the sender, and a headless player without a connection cannot take one. With it, the
            // arm's answer lands in the window the clear below discards, before the stimulus.
            act(standAt + " connected").requireOk("a recording connection at the console");
            // The aim is a bare far sector that names no body: a mutant that reads the aim instead
            // of the pin finds no body there and answers nothing.
            long farSectorX = pins.nameCoordA.get(0).getAsLong() + 5000000L;
            arrange("stellurgytest nav target " + at + " " + farSectorX + " 0 0")
                    .requireOk("a bare far-sector aim that is no pin's cell");
            act("stellurgytest packet machine " + at + " 6").requireOk("arm through the actual machine packet");
            NavStatus before = NavStatus.of(read("stellurgytest nav status " + at).raw());
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged(
                    "arm() must succeed on the fixture so inspect-while-armed is tested",
                    before.armed && before.targetDim != pins.dimB && before.targetDim != 0);
            read("stellurgytest player sent clear");
            dev.stannismod.stellurgy.test.Events events = serverEvents();
            long pickedMark = events.markInstrumented();
            // The stimulus is not requireOk'd: a mutant that misreads the pin can fail inside the
            // packet's own execution, and the assertion about the outbound window — not the
            // command's reply — is what the witness stands on.
            act("stellurgytest packet machine " + at + " 8 0");
            com.google.gson.JsonObject decoded = decodeOnlyBodyInfoPacket(sentWindow());
            assertTrue("NET_INSPECT for pin A must deliver exactly one body-info packet on requester connection: " + decoded,
                    decoded.get("matchingKinds").getAsInt() == 1 && decoded.get("count").getAsInt() == 1);
            java.util.Map<String, String> expected = new java.util.LinkedHashMap<>();
            for (java.util.Map.Entry<String, com.google.gson.JsonElement> field : pins.fullA.entrySet()) {
                if (!"BIOMES".equals(field.getKey())) {
                    expected.put(field.getKey(), field.getValue().getAsString());
                }
            }
            java.util.Map<String, String> received = new com.google.gson.Gson().fromJson(decoded.get("fields"),
                    new com.google.gson.reflect.TypeToken<java.util.LinkedHashMap<String, String>>() { }.getType());
            assertEquals("the NET_INSPECT outbound bytes contain exactly pin A's earned body fields and values: " + decoded,
                    expected, received);
            assertEquals("NET_INSPECT answer names inspected pin A cell, never current target's body: " + decoded,
                    pins.cellA, received.get("COORDINATE"));
            assertEquals("NET_INSPECT answer keeps earned TELESCOPE tier: " + decoded,
                    "TELESCOPE", decoded.get("tier").getAsString());
            NavStatus after = NavStatus.of(read("stellurgytest nav status " + at).raw());
            assertTrue("NET_INSPECT while armed must keep console armed and targetDim unchanged: " + after.raw(),
                    after.armed && after.targetDim == before.targetDim);
            assertTrue("an inspect never picks a target: " + events.since(pickedMark, "nav_target_picked"),
                    0 == dev.stannismod.stellurgy.test.Events.countRecords(
                            events.since(pickedMark, "nav_target_picked"), "pos", where.x + "," + where.y + "," + where.z));
            // The same connection still aims when asked properly: NET_PICK on pin B is what changes the target.
            read("stellurgytest player sent clear");
            act("stellurgytest packet machine " + at + " 3 1")
                    .requireOk("the pick bytes entered the actual machine packet decoder and executor");
            com.google.gson.JsonObject picked = decodeOnlyBodyInfoPacket(sentWindow());
            assertTrue("a valid NET_PICK on the same connection answers one body-info packet: " + picked,
                    picked.get("count").getAsInt() == 1);
            NavStatus aimed = NavStatus.of(read("stellurgytest nav status " + at).raw());
            assertTrue("the pick re-aims at pin B's body and disarms the committed console: " + aimed.raw(),
                    aimed.targetDim == pins.dimB && !aimed.armed);
            assertTrue("the pick is the only thing that picked a target: " + events.since(pickedMark, "nav_target_picked"),
                    1 <= dev.stannismod.stellurgy.test.Events.countRecords(
                            events.since(pickedMark, "nav_target_picked"), "pos", where.x + "," + where.y + "," + where.z));
        } finally {
            act(standAt).requireOk("release the recording connection");
        }
    }

    @dev.stannismod.stellurgy.test.contract.Pins("MECH-NVG-10")
    @dev.stannismod.stellurgy.test.contract.RedWitness(
            member = "TileNavigationComputer#useNetworkData",
            at = "if (index < 0 || index >= known.size()) return;",
            replacedBy = "if (index < 0 || index >= known.size()) { answerSelectedBodyInfo(player, known.get(0)); return; }",
            verdict = "inspect out-of-range answers fallback",
            fails = "out-of-range or malformed NET_INSPECT packets must produce zero body-info packets",
            on = "2026-12-24")
    @Test
    public void inspectPacketOutOfRangeAndShortPayloadAreRefusedSafely() throws Exception {
        dev.stannismod.stellurgy.test.FixtureSite where = site();
        String at = memoryComputer(where);
        seedTwoBodyPins(at);
        String standAt = "stellurgytest player ensure-fake " + where.dim + " " + (where.x + 0.5)
                + " " + where.y + " " + (where.z + 0.5);
        try {
            act(standAt + " connected").requireOk("a recording connection at the console");
            NavStatus before = NavStatus.of(read("stellurgytest nav status " + at).raw());
            read("stellurgytest player sent clear");
            dev.stannismod.stellurgy.test.Events events = serverEvents();
            long pickedMark = events.markInstrumented();
            act("stellurgytest packet machine " + at + " 8 -1");
            act("stellurgytest packet machine " + at + " 8 2");
            act("stellurgytest packet machine " + at + " 8 2147483647");
            act("stellurgytest packet machine " + at + " 8");
            com.google.gson.JsonObject refused = decodeOnlyBodyInfoPacket(sentWindow());
            assertTrue("out-of-range or malformed NET_INSPECT packets must produce zero body-info packets: " + refused,
                    refused.get("totalBodyInfo").getAsInt() == 0);
            NavStatus after = NavStatus.of(read("stellurgytest nav status " + at).raw());
            assertTrue("the refused probes leave the console's commitment untouched: " + after.raw(),
                    after.armed == before.armed && after.targetDim == before.targetDim
                            && after.hasTarget() == before.hasTarget());
            // The same connection still works: a valid pick after the malformed probes answers and aims.
            read("stellurgytest player sent clear");
            act("stellurgytest packet machine " + at + " 3 0")
                    .requireOk("a valid pick on the same connection after the malformed probes");
            com.google.gson.JsonObject picked = decodeOnlyBodyInfoPacket(sentWindow());
            assertTrue("console and sender still process a valid NET_PICK after malformed probes: " + picked,
                    picked.get("count").getAsInt() == 1);
            assertTrue("and the pick is recorded as a target choice: " + events.since(pickedMark, "nav_target_picked"),
                    1 <= dev.stannismod.stellurgy.test.Events.countRecords(
                            events.since(pickedMark, "nav_target_picked"), "pos", where.x + "," + where.y + "," + where.z));
        } finally {
            act(standAt).requireOk("release the recording connection");
        }
    }

    @dev.stannismod.stellurgy.test.contract.Pins({"INV-NVG-15", "MECH-NVG-10"})
    @dev.stannismod.stellurgy.test.contract.RedWitness(
            member = "ContainerNavigationComputer#acceptBodyInfo",
            at = "if (!wantCell.equals(fields.get(PlanetInfoField.COORDINATE))) return;",
            replacedBy = "if (wantCell.isEmpty()) return;",
            verdict = "dossier-coordinate-match-required",
            fails = "stale body-info with mismatched COORDINATE must not be accepted into dossier",
            on = "2026-12-24")
    @dev.stannismod.stellurgy.test.contract.RedWitness(
            member = "ContainerNavigationComputer#acceptBodyInfo",
            at = "this.navInfoFields = new java.util.LinkedHashMap<>(fields);",
            replacedBy = "this.navInfoFields = fields;",
            verdict = "dossier-defensive-copy",
            fails = "container stores a defensive copy of body-info map, not caller's live map",
            on = "2026-12-24")
    @Test
    public void acceptBodyInfoAcceptsOnlyMatchingCoordinateAndNeverMutatesOnStale() throws Exception {
        dev.stannismod.stellurgy.test.FixtureSite where = site();
        String at = memoryComputer(where);
        BodyPins pins = seedTwoBodyPins(at);
        act("stellurgytest player ensure-fake " + where.dim + " " + (where.x + 0.5) + " " + where.y + " " + (where.z + 0.5))
                .requireOk("the headless player stands at the console");
        int guiId = dev.stannismod.stellurgy.libvulpes.inventory.GuiHandler.guiId.MODULARNOINV.ordinal();
        try {
            Reply open = arrange("stellurgytest client screen " + guiId + " " + at);
            assertTrue("the console's container opens for the dossier test: " + open.raw(),
                    open.ok() && "ContainerNavigationComputer".equals(open.text("container")));
            // A stale reply naming pin B's cell arrives while pin A is the inspected selection.
            com.google.gson.JsonObject stale = acceptInfo(0, pins.cellB, "TELESCOPE", false);
            assertTrue("stale body-info with mismatched COORDINATE must not be accepted into dossier: " + stale,
                    stale.get("fieldsNull").getAsBoolean());
            // The matching reply for the inspected pin is stored.
            com.google.gson.JsonObject fresh = acceptInfo(0, pins.cellA, "TELESCOPE", false);
            assertTrue("matching COORDINATE body-info must be stored in container dossier: " + fresh,
                    !fresh.get("fieldsNull").getAsBoolean()
                            && pins.cellA.equals(fresh.get("coord").getAsString())
                            && "95".equals(fresh.get("pressure").getAsString()));
            // The same stale reply arrives again after a good dossier is showing.
            com.google.gson.JsonObject late = acceptInfo(0, pins.cellB, "TELESCOPE", false);
            assertTrue("late stale body-info must not overwrite existing dossier: " + late,
                    !late.get("fieldsNull").getAsBoolean() && pins.cellA.equals(late.get("coord").getAsString()));
            // The selection moves to pin B; a reply still naming pin A's cell finds nothing to replace.
            com.google.gson.JsonObject moved = acceptInfo(1, pins.cellA, "TELESCOPE", false);
            assertTrue("changing inspected selection then receiving old body's packet must leave dossier empty: " + moved,
                    moved.get("fieldsNull").getAsBoolean());
            // Back on pin A, with the caller's map mutated after the container answered.
            com.google.gson.JsonObject copy = acceptInfo(0, pins.cellA, "TELESCOPE", true);
            assertEquals("container stores a defensive copy of body-info map, not caller's live map: " + copy,
                    "95", copy.get("pressure").getAsString());
            assertEquals("the copy keeps the matching cell the reply named: " + copy,
                    pins.cellA, copy.get("coord").getAsString());
            // A reply that omits COORDINATE entirely is refused without an exception, on a fresh selection.
            com.google.gson.JsonObject absent = acceptInfo(1, "-", "TELESCOPE", false);
            assertTrue("body-info omitting COORDINATE must leave dossier empty: " + absent,
                    absent.get("fieldsNull").getAsBoolean());
        } finally {
            arrange("stellurgytest client close-screen");
            act("stellurgytest player ensure-fake " + where.dim + " 0 64 0");
        }
    }

    private void seedSelectedEarth(String at, Reply body, String detail) throws Exception {
        com.google.gson.JsonObject context = new com.google.gson.JsonParser().parse(body.raw()).getAsJsonObject();
        com.google.gson.JsonObject record = new com.google.gson.JsonObject();
        record.addProperty("identity", "body");
        record.addProperty("dim", 0);
        record.add("coord", context.get("coord"));
        record.addProperty("name", context.getAsJsonObject("full").get("NAME").getAsString());
        record.addProperty("kind", "PLANET");
        record.addProperty("detail", detail);
        record.addProperty("tick", 1);
        seedMemory(at, 1, record.toString());
        Reply stored = memorySnapshot(at);
        String[] rows = stored.objectArray("ship");
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the actual selected crystal holds exactly the declared Earth detail",
                rows.length == 1 && Reply.of(rows[0]).integer("dim") == 0
                        && detail.equals(Reply.of(rows[0]).text("detail")));
    }

    /** Observes encoded FML bytes at the connection; it deliberately does not invoke PacketNavBodyInfo's reader. */
    private com.google.gson.JsonObject selectAndReadBodyWire(dev.stannismod.stellurgy.test.FixtureSite where) throws Exception {
        String player = "stellurgytest player ensure-fake " + where.dim + " " + (where.x + 0.5) + " " + (where.y + 0.5) + " " + (where.z + 0.5);
        act(player + " connected").requireOk("a recording connection at the console");
        try {
            // TileNavigationComputer NET_PICK is 3; its payload is the selected crystal index.
            act("stellurgytest packet machine " + where.dim + " " + where.x + " " + where.y + " " + where.z + " 3 0")
                    .requireOk("select through the actual machine packet");
            Reply sent = read("stellurgytest player sent").requireOk("the attached connection's outbound observation");
            com.google.gson.JsonObject observation = new com.google.gson.JsonParser().parse(sent.raw()).getAsJsonObject();
            // PacketRegistry#declared owns the wire order: PacketNavBodyInfo is discriminator 25.
            String kind = "fml:libVulpes#25";
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("selecting a registered body produced one observable body-info answer",
                    observation.getAsJsonObject("byKind").has(kind) && observation.getAsJsonObject("byKind").get(kind).getAsInt() == 1);
            byte[] payload = java.util.Base64.getDecoder().decode(observation.getAsJsonObject("lastPayloadByKind").get(kind).getAsString());
            io.netty.buffer.ByteBuf raw = io.netty.buffer.Unpooled.wrappedBuffer(payload);
            try {
                dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the observed bytes name the registered body-info channel", raw.readUnsignedByte() == 25);
                net.minecraft.network.PacketBuffer wire = new net.minecraft.network.PacketBuffer(raw);
                com.google.gson.JsonObject result = new com.google.gson.JsonObject();
                result.addProperty("tier", dev.stannismod.stellurgy.universe.InfoTier.values()[wire.readInt()].name());
                int count = wire.readInt();
                com.google.gson.JsonObject fields = new com.google.gson.JsonObject();
                for (int i = 0; i < count; i++) {
                    String field = dev.stannismod.stellurgy.universe.PlanetInfoField.values()[wire.readInt()].name();
                    dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the observation can represent each wire field without losing duplicates", !fields.has(field));
                    fields.addProperty(field, wire.readString(512));
                }
                assertEquals("no undisclosed trailing fields are hidden behind the wire count", 0, wire.readableBytes());
                result.add("fields", fields);
                return result;
            } finally {
                raw.release();
            }
        } finally {
            act(player).requireOk("release the recording connection");
        }
    }

    private String memoryComputer(dev.stannismod.stellurgy.test.FixtureSite where) throws Exception {
        where.makeRoom(c -> arrange(c).raw(), 0, 1, "the navigation memory console");
        String at = where.dim + " " + where.x + " " + where.y + " " + where.z;
        arrange("stellurgytest nav place " + at).requireOk("the memory console");
        return at;
    }

    private void seedMemory(String at, int slot, String records) throws Exception {
        arrange("stellurgytest nav crystal-records " + at + " " + slot + " [" + records + "]")
                .requireOk("an independently held observation crystal");
    }

    private Reply memorySnapshot(String at) throws Exception {
        return read("stellurgytest nav memories " + at).requireOk("the console's actual observation records");
    }

    private void memoryPacket(dev.stannismod.stellurgy.test.FixtureSite where, int packetId, int... payload) throws Exception {
        String player = "stellurgytest player ensure-fake " + where.dim + " "
                + (where.x + 0.5) + " " + (where.y + 0.5) + " " + (where.z + 0.5);
        act(player + " connected").requireOk("the packet sender stands at the console");
        try {
            String command = "stellurgytest packet machine " + where.dim + " " + where.x + " " + where.y + " " + where.z + " " + packetId;
            for (int word : payload) command += " " + word;
            act(command).requireOk("the bytes entered the actual machine packet decoder and executor");
        } finally {
            act(player).requireOk("the scenario releases its recording connection");
        }
    }

    private static String bodyObservationOnXAxis(int dim, String kind, long cellX, int localXBlocks, long observedTick, String name, String detail) {
        return "{\"identity\":\"body\",\"dim\":" + dim + ",\"coord\":[" + cellX + ",0,0," + localXBlocks
                + ",0,0],\"tick\":" + observedTick + ",\"name\":\"" + name + "\",\"kind\":\"" + kind + "\",\"detail\":\"" + detail + "\"}";
    }

    private static String pointObservationOnXAxis(long cellX, int localXBlocks, long observedTick, String name, String kind, String detail) {
        return "{\"identity\":\"point\",\"coord\":[" + cellX + ",0,0," + localXBlocks + ",0,0],\"tick\":"
                + observedTick + ",\"name\":\"" + name + "\",\"kind\":\"" + kind + "\",\"detail\":\"" + detail + "\"}";
    }

    private static java.util.List<String> recordRows(Reply memory, String slot) {
        java.util.List<String> rows = new java.util.ArrayList<>();
        for (String object : memory.objectArray(slot)) {
            Reply row = Reply.of(object);
            rows.add(row.text("cell") + "|" + row.intArray("coord")[3] + "|" + row.longInteger("tick")
                    + "|" + row.text("name") + "|" + row.text("detail") + "|" + row.integer("dim"));
        }
        java.util.Collections.sort(rows);
        return rows;
    }

    private static java.util.List<String> orderedRecords(String... rows) {
        java.util.List<String> result = new java.util.ArrayList<>(java.util.Arrays.asList(rows));
        java.util.Collections.sort(result);
        return result;
    }

    private void stock(String at, int slot, int addresses, int firstSector) throws Exception {
        String stocked = arrange("stellurgytest nav crystal " + at + " " + slot + " " + addresses
                + " " + firstSector + " 1").raw();
        assertTrue("the probe must stock the crystal: " + stocked, Reply.of(stocked).ok());
    }

    /** The open screen as the server's own slot reader sees it, parsed once so any failure shows the whole reply. */
    private com.google.gson.JsonObject serverSlotsObj() throws Exception {
        return new com.google.gson.JsonParser().parse(read("stellurgytest client slots").raw()).getAsJsonObject();
    }

    /** One slot of an open screen by its slot number, or a loud refusal naming the whole screen. */
    private static com.google.gson.JsonObject slotObj(com.google.gson.JsonObject slotsReply, int slotNumber) {
        for (com.google.gson.JsonElement element : slotsReply.getAsJsonArray("slots")) {
            com.google.gson.JsonObject slot = element.getAsJsonObject();
            if (slot.get("slot").getAsInt() == slotNumber) {
                return slot;
            }
        }
        throw new AssertionError("the open screen has no slot number " + slotNumber + ": " + slotsReply);
    }

    /** The recording connection's outbound window, parsed once. */
    private com.google.gson.JsonObject sentWindow() throws Exception {
        return new com.google.gson.JsonParser().parse(read("stellurgytest player sent").raw()).getAsJsonObject();
    }

    /**
     * The outbound body-info observation of a {@code player sent} window: how many libVulpes channel
     * kinds carried packets, how many packets the one matching kind carried, and that kind's decoded
     * wire (tier and fields). A window with no body-info packet answers zero counts and empty fields
     * rather than throwing, because "nothing was sent" is the assertion's subject, not a reader fault.
     */
    private com.google.gson.JsonObject decodeOnlyBodyInfoPacket(com.google.gson.JsonObject sent) throws Exception {
        com.google.gson.JsonObject result = new com.google.gson.JsonObject();
        int matchingKinds = 0;
        int totalCount = 0;
        String kind = null;
        if (sent.has("byKind")) {
            for (java.util.Map.Entry<String, com.google.gson.JsonElement> entry
                    : sent.getAsJsonObject("byKind").entrySet()) {
                String key = entry.getKey();
                if (key.startsWith("fml:libVulpes#") && entry.getValue().getAsInt() > 0) {
                    matchingKinds++;
                    totalCount += entry.getValue().getAsInt();
                    if (kind == null) {
                        kind = key;
                    }
                }
            }
        }
        result.addProperty("totalBodyInfo", totalCount);
        result.addProperty("matchingKinds", matchingKinds);
        result.addProperty("count", kind == null ? 0 : sent.getAsJsonObject("byKind").get(kind).getAsInt());
        if (kind == null) {
            result.addProperty("tier", "");
            result.add("fields", new com.google.gson.JsonObject());
            return result;
        }
        byte[] payload = java.util.Base64.getDecoder().decode(
                sent.getAsJsonObject("lastPayloadByKind").get(kind).getAsString());
        io.netty.buffer.ByteBuf raw = io.netty.buffer.Unpooled.wrappedBuffer(payload);
        try {
            // The channel key names its own discriminator; the leading byte is checked against it,
            // self-derived, never a constant carried in from the registry.
            int discriminator = Integer.parseInt(kind.substring(kind.indexOf('#') + 1));
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged(
                    "the observed bytes name the registered body-info channel", raw.readUnsignedByte() == discriminator);
            net.minecraft.network.PacketBuffer wire = new net.minecraft.network.PacketBuffer(raw);
            result.addProperty("tier", dev.stannismod.stellurgy.universe.InfoTier.values()[wire.readInt()].name());
            int fieldCount = wire.readInt();
            com.google.gson.JsonObject fields = new com.google.gson.JsonObject();
            for (int i = 0; i < fieldCount; i++) {
                String field = dev.stannismod.stellurgy.universe.PlanetInfoField.values()[wire.readInt()].name();
                dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged(
                        "the observation can represent each wire field without losing duplicates", !fields.has(field));
                fields.addProperty(field, wire.readString(512));
            }
            assertEquals("no undisclosed trailing fields are hidden behind the wire count", 0, wire.readableBytes());
            result.add("fields", fields);
        } finally {
            raw.release();
        }
        return result;
    }

    /** The server's own trace log, read through the probe the way every shared-server scenario reads it. */
    private dev.stannismod.stellurgy.test.Events serverEvents() {
        return new dev.stannismod.stellurgy.test.Events(c -> read(c).raw(),
                ticks -> dev.stannismod.stellurgy.test.GameTicks.advance(client(),
                        dev.stannismod.stellurgy.test.GameTicks.server(), ticks),
                evictionReports());
    }

    /** One dossier step through the accept-info verb, parsed so any failure shows the whole reply. */
    private com.google.gson.JsonObject acceptInfo(int index, String coordCellOrDash, String tier, boolean mutate)
            throws Exception {
        String command = "stellurgytest client accept-info " + index + " " + coordCellOrDash + " " + tier
                + (mutate ? " mutate" : "");
        return new com.google.gson.JsonParser().parse(act(command).raw()).getAsJsonObject();
    }

    /** One body pin record, built from the body's durable name coordinates so its coord is what the console will look up. */
    private static String bodyRec(com.google.gson.JsonArray nameCoord, int dimId, com.google.gson.JsonObject full) {
        com.google.gson.JsonObject record = new com.google.gson.JsonObject();
        record.addProperty("identity", "body");
        record.addProperty("dim", dimId);
        record.add("coord", nameCoord);
        record.addProperty("tick", 100);
        record.addProperty("name", full.get("NAME").getAsString());
        record.addProperty("kind", full.get("TOPOLOGY").getAsString());
        record.addProperty("detail", "TELESCOPE");
        return new com.google.gson.Gson().toJson(record);
    }

    /**
     * Earth as pin A and the first starter body in another cell as pin B, seeded into the ship
     * crystal through its production writer, with the stored cells read back rather than formatted.
     */
    private BodyPins seedTwoBodyPins(String at) throws Exception {
        Reply context = read("stellurgytest nav body-view " + at + " 0")
                .requireOk("registered Earth and its full server view");
        com.google.gson.JsonObject jsonA = new com.google.gson.JsonParser().parse(context.raw()).getAsJsonObject();
        com.google.gson.JsonObject fullA = jsonA.getAsJsonObject("full");
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged(
                "Earth supplies the private biome field and public identity",
                fullA.has("BIOMES") && fullA.has("COORDINATE") && fullA.has("NAME") && fullA.has("TOPOLOGY"));
        for (java.util.Map.Entry<String, com.google.gson.JsonElement> field : fullA.entrySet()) {
            // PlanetInfoField's declared schema: fail if the supplier grows a field no expectation covers.
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged(
                    "the supplied field has an explicit schema expectation",
                    java.util.Arrays.asList("COORDINATE", "NAME", "TOPOLOGY", "ATMOSPHERE_DENSITY",
                            "ATMOSPHERE_PRESENCE", "TEMPERATURE", "MASS", "BIOMES").contains(field.getKey()));
        }
        String cellA = fullA.get("COORDINATE").getAsString();
        // The sibling pin is any other real body of the home system: the starter crystal carries
        // none of them on purpose (the home zone's moons are what a telescope is for), so the
        // system's own body list is where a second body is asked about.
        dev.stannismod.stellurgy.test.CellInfo home =
                dev.stannismod.stellurgy.test.CellInfo.atSector(c -> read(c).raw(), 0, 0, 0, 0);
        dev.stannismod.stellurgy.test.CellInfo system =
                dev.stannismod.stellurgy.test.CellInfo.atKey(c -> read(c).raw(), home.requireDimCell());
        int dimB = -1;
        com.google.gson.JsonObject jsonB = null;
        for (dev.stannismod.stellurgy.test.CellInfo.Body body : system.systemBodies) {
            if (body.dim == 0 || body.slotWorld || body.cell == null || cellA.equals(body.cell)) {
                continue;
            }
            Reply view = read("stellurgytest nav body-view " + at + " " + body.dim);
            if (!view.ok()) {
                continue;
            }
            com.google.gson.JsonObject json = new com.google.gson.JsonParser().parse(view.raw()).getAsJsonObject();
            if (!cellA.equals(json.get("cell").getAsString())) {
                dimB = body.dim;
                jsonB = json;
                break;
            }
        }
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("a home-system body outside Earth's cell", dimB >= 0);
        seedMemory(at, dev.stannismod.stellurgy.tile.TileNavigationComputer.SLOT_SHIP,
                bodyRec(jsonA.getAsJsonArray("nameCoord"), 0, fullA)
                        + "," + bodyRec(jsonB.getAsJsonArray("nameCoord"), dimB, jsonB.getAsJsonObject("full")));
        String[] ship = memorySnapshot(at).objectArray("ship");
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged(
                "the ship crystal holds exactly the two body pins in two distinct cells",
                ship.length == 2 && cellA.equals(Reply.of(ship[0]).text("cell"))
                        && !cellA.equals(Reply.of(ship[1]).text("cell")));
        BodyPins pins = new BodyPins();
        pins.cellA = cellA;
        pins.cellB = Reply.of(ship[1]).text("cell");
        pins.dimB = dimB;
        pins.fullA = fullA;
        pins.nameCoordA = jsonA.getAsJsonArray("nameCoord");
        return pins;
    }

    /** The two body pins the inspect scenarios share, as the server itself stored them. */
    private static final class BodyPins {
        String cellA;
        String cellB;
        int dimB;
        com.google.gson.JsonObject fullA;
        com.google.gson.JsonArray nameCoordA;
    }
}
