package dev.stannismod.stellurgy.test.client;

/** A zero startup multiplier reaches the shared mission constructor through a real departure. */
@org.junit.FixMethodOrder(org.junit.runners.MethodSorters.NAME_ASCENDING)
public class GasHarvestZeroDurationClientTest extends GasHarvestClientGroupTest {
    @Override protected double missionTimeMultiplierAtStartup() { return 0.0D; }
    /** PENDING-MOVE: this startup profile delegates to the temporary native law guard until the pure law moves out. */
    @Override
    @dev.stannismod.stellurgy.test.contract.Pins("INV-MSN-10")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "MissionResourceCollection#MissionResourceCollection(long,EntityRocket,LinkedList)",
            at = "if (this.duration <= 0L)", replacedBy = "if (this.duration < 0L)",
            fails = "native mission duration keeps positive ticks and floors nonpositive ticks", on = "2026-12-08")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "MissionResourceCollection#MissionResourceCollection(long,EntityRocket,LinkedList)",
            at = "this.duration = 1L;", replacedBy = "this.duration = 0L;",
            fails = "native mission duration keeps positive ticks and floors nonpositive ticks", on = "2026-12-08")
    @org.junit.Test public void aNativeMissionKeepsPositiveDurationAndFloorsNonpositiveDuration() throws Exception {
        super.aNativeMissionKeepsPositiveDurationAndFloorsNonpositiveDuration();
    }
}
