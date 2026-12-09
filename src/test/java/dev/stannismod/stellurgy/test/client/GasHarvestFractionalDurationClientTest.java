package dev.stannismod.stellurgy.test.client;

/** This startup dose puts the measured 500/1980-tick departures at one and three ticks after truncation. */
@org.junit.FixMethodOrder(org.junit.runners.MethodSorters.NAME_ASCENDING)
public class GasHarvestFractionalDurationClientTest extends GasHarvestClientGroupTest {
    @Override protected double missionTimeMultiplierAtStartup() { return 0.002D; }
}
