package dev.stannismod.stellurgy.test;

/** Explicit body inputs for the thermal-escape and authoring experiment, in one Sun-like system. */
public final class BodyAirDefinitions {
    public String planets() {
        long orbit = dev.stannismod.stellurgy.util.AstronomicalBodyHelper.DISTANCE_UNITS_PER_AU;
        String common = "<radius>1</radius><orbitalDistance>" + orbit + "</orbitalDistance>";
        String derive = "<hasOxygen>false</hasOxygen><atmosphereDensity>100</atmosphereDensity>";
        return "<planet name=\"Heavy\" DIMID=\"4101\"><mass>1</mass>" + common + derive + "</planet>"
                + "<planet name=\"Weak\" DIMID=\"4102\"><mass>0.05</mass>" + common + derive + "</planet>"
                + "<planet name=\"Authored\" DIMID=\"4103\"><mass>0.05</mass>" + common
                + "<atmosphere><gas name=\"hydrogen\" ppm=\"250000\"/></atmosphere></planet>";
    }

    public String galaxy() {
        return "<galaxy><star name=\"AirLaw\" temp=\"100\" size=\"1\" numPlanets=\"0\" numGasGiants=\"0\">"
                + planets() + "</star></galaxy>";
    }
}
