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
}
