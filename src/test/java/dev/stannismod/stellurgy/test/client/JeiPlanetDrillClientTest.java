package dev.stannismod.stellurgy.test.client;

@org.junit.FixMethodOrder(org.junit.runners.MethodSorters.NAME_ASCENDING)
public class JeiPlanetDrillClientTest extends AbstractJeiClientTest {
    @org.junit.Test
    @dev.stannismod.stellurgy.test.contract.Pins("INV-JEI-06")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "StellurgyJeiPlugin#isVoidDrillJeiEnabled",
            at = "return cfg.enableLaserDrill && !cfg.laserDrillPlanet;",
            replacedBy = "return !(cfg.enableLaserDrill && !cfg.laserDrillPlanet);",
            fails = "the void-drill category must follow both startup flags", on = "2026-11-25")
    @Override public void voidDrillRegistrationFollowsBothStartupFlags() throws Exception {
        super.voidDrillRegistrationFollowsBothStartupFlags();
    }
    @Override protected boolean drillEnabled() { return true; }
    @Override protected boolean minesPlanet() { return true; }
}
