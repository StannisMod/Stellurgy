package dev.stannismod.stellurgy.satellite;

import dev.stannismod.stellurgy.api.DataStorage;
import dev.stannismod.stellurgy.api.satellite.ReleaseWant;

public class SatelliteDensity extends SatelliteData {

    public SatelliteDensity() {
        super();
        data = new DataStorage(DataStorage.DataType.ATMOSPHEREDENSITY);
        data.lockDataType(DataStorage.DataType.ATMOSPHEREDENSITY);
    }

    @Override
    public String getName() {
        return "Density Scanner";
    }

    @Override
    public ReleaseWant releaseWant() {
        // A band survey: the closure law prices the track's band — an equatorial orbit closes only
        // the equatorial row of cells, a polar one crosses every latitude the body has.
        return ReleaseWant.of(ReleaseWant.Optimand.COVERAGE, Math.toRadians(90d));
    }


}
