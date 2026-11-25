package dev.stannismod.stellurgy.test.client;

@org.junit.FixMethodOrder(org.junit.runners.MethodSorters.NAME_ASCENDING)
public class JeiDisabledPlanetDrillClientTest extends AbstractJeiClientTest {
    @org.junit.Test
    @dev.stannismod.stellurgy.test.contract.Pins("INV-JEI-06")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "StellurgyJeiPlugin#register",
            at = "if (voidDrillJei)",
            replacedBy = "registry.addRecipeHandlers(new OrbitalLaserDrillRecipeHandler()); if (voidDrillJei)",
            fails = "the void-drill handler must follow both startup flags", on = "2026-11-25")
    @Override public void voidDrillRegistrationFollowsBothStartupFlags() throws Exception {
        super.voidDrillRegistrationFollowsBothStartupFlags();
    }
    @Override protected boolean drillEnabled() { return false; }
    @Override protected boolean minesPlanet() { return true; }
}
