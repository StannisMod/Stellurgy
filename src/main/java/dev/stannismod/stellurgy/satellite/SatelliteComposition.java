package dev.stannismod.stellurgy.satellite;

import dev.stannismod.stellurgy.api.DataStorage;
import dev.stannismod.stellurgy.api.satellite.ReleaseWant;
import dev.stannismod.stellurgy.libvulpes.LibVulpes;

public class SatelliteComposition extends SatelliteData {

    public SatelliteComposition() {
        super();
        data = new DataStorage(DataStorage.DataType.COMPOSITION);
        data.lockDataType(DataStorage.DataType.COMPOSITION);
    }

    @Override
    public String getName() {
        return LibVulpes.proxy.getLocalizedString("item.satellite.composition");
    }

    @Override
    public ReleaseWant releaseWant() {
        // A band survey: the closure law prices the track's band — an equatorial orbit closes only
        // the equatorial row of cells, a polar one crosses every latitude the body has.
        return ReleaseWant.of(ReleaseWant.Optimand.COVERAGE, Math.toRadians(90d));
    }

}
