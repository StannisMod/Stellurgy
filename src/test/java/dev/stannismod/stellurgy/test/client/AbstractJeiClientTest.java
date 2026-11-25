package dev.stannismod.stellurgy.test.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;
import static org.junit.Assert.*;

@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public abstract class AbstractJeiClientTest extends AbstractSharedClientTest {
    protected abstract boolean drillEnabled();
    protected abstract boolean minesPlanet();

    @Override protected String subsystem() { return "jei-registration"; }

    @Override protected void seedClientGameDirectory(GameDirSeed seed) {
        seed.config("general", "B:EnableLaserDrill", drillEnabled(), getClass());
        seed.config("general", "B:laserDrillPlanet", minesPlanet(), getClass());
    }

    @Override protected void seedGameDirectory(GameDirSeed seed) {
        seedClientGameDirectory(seed);
    }

    protected void voidDrillRegistrationFollowsBothStartupFlags() throws Exception {
        JsonObject registration = new JsonParser().parse(bot().invokeStaticInt(JeiRegistrationReading.class.getName(),
                "readOnClient").get("returned").getAsString()).getAsJsonObject();
        scenario().requireArranged("client startup enable flag: " + registration,
                registration.get("enabled").getAsBoolean() == drillEnabled());
        scenario().requireArranged("client startup planet flag: " + registration,
                registration.get("planet").getAsBoolean() == minesPlanet());
        boolean visible = drillEnabled() && !minesPlanet();
        assertEquals("the void-drill category must follow both startup flags: " + registration,
                visible, registration.get("drillCategory").getAsBoolean());
        assertEquals("the void-drill tab must be visible exactly in void-mining mode: " + registration,
                visible, registration.get("visible").getAsBoolean());
        assertEquals("the void-drill handler must follow both startup flags: " + registration,
                visible ? 1 : 0, registration.get("drillHandlers").getAsInt());
        assertEquals("the void-drill recipes must follow both startup flags: " + registration,
                visible, registration.get("drillRecipes").getAsInt() > 0);
        assertEquals("the void-drill catalyst must follow both startup flags: " + registration,
                visible ? 1 : 0, registration.get("drillCatalysts").getAsInt());
        assertEquals("JEI must retain the void-drill recipes: " + registration,
                registration.get("drillRecipes").getAsInt(), registration.get("runtimeRecipes").getAsInt());
        assertEquals("JEI must retain the void-drill catalyst: " + registration,
                registration.get("drillCatalysts").getAsInt(), registration.get("runtimeCatalysts").getAsInt());
    }
}
