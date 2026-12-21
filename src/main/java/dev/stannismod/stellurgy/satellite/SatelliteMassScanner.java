package dev.stannismod.stellurgy.satellite;

import dev.stannismod.stellurgy.api.DataStorage;
import dev.stannismod.stellurgy.api.satellite.ReleaseWant;
import dev.stannismod.stellurgy.libvulpes.LibVulpes;

public class SatelliteMassScanner extends SatelliteData {

    public SatelliteMassScanner() {
        super();
        data = new DataStorage(DataStorage.DataType.MASS);
        data.lockDataType(DataStorage.DataType.MASS);
    }

    @Override
    public String getName() {
        return LibVulpes.proxy.getLocalizedString("item.satellite.massscanner");
    }

    @Override
    public ReleaseWant releaseWant() {
        // A band survey: the closure law prices the track's band — an equatorial orbit closes only
        // the equatorial row of cells, a polar one crosses every latitude the body has.
        return ReleaseWant.of(ReleaseWant.Optimand.COVERAGE, Math.toRadians(90d));
    }


}
