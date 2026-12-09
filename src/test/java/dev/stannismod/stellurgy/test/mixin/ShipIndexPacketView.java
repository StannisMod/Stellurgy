package dev.stannismod.stellurgy.test.mixin;

import java.util.List;
import java.util.UUID;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.valkyrienskies.mod.common.network.ShipIndexDataMessage;
import org.valkyrienskies.mod.common.ships.ShipData;

/** Read-only access to the actual decoded index, including its existing wire address. */
@Mixin(value = ShipIndexDataMessage.class, remap = false)
public interface ShipIndexPacketView {
    @Accessor("indexedData") List<ShipData> stellurgyTest$index();
    @Accessor("shipsToLoad") List<UUID> stellurgyTest$loads();
    @Accessor("shipsToUnload") List<UUID> stellurgyTest$unloads();
    @Accessor("dimensionID") int stellurgyTest$dimension();
}
