package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.NavStatus;
import dev.stannismod.stellurgy.test.Reply;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * End-to-end contracts of the navigation computer in a real world: what a pilot can do with the block
 * he built, and what the jump gate tells him when he cannot jump.
 *
 * <p>Everything here drives production code through {@code /stellurgytest nav} — the probe only places the
 * block and stocks the crystals; the copy, the sync and the gate verdict are production's own.</p>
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

    private void stock(String at, int slot, int addresses, int firstSector) throws Exception {
        String stocked = arrange("stellurgytest nav crystal " + at + " " + slot + " " + addresses
                + " " + firstSector + " 1").raw();
        assertTrue("the probe must stock the crystal: " + stocked, Reply.of(stocked).ok());
    }
}
