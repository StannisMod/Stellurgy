package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.api.DataStorage;
import dev.stannismod.stellurgy.api.DataStorage.DataType;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.world.util.MultiData;
import net.minecraft.nbt.NBTTagCompound;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;

/**
 * The scanner-data container's save law (world-gen, util: INV-WGEN-20).
 *
 * <p>Pure NBT through the production writer and reader of {@link MultiData}; no bootstrap. What it does
 * not see: the item and satellite code that carries a {@code MultiData} inside its own NBT (that wiring
 * is the items doc's), and {@code DataStorage}'s own layout, which is the public API's.</p>
 */
public class MultiDataTest {

    /**
     * INV-WGEN-20: every lane of a {@code MultiData} comes back from a save as the lane of ITS type,
     * whatever it holds -- empty, partly full, or full -- and holding what it held.
     *
     * <p>The hard region is the EMPTY lane. A data store that empties forgets its type (that is
     * {@code DataStorage}'s own rule, so a typeless store can take any data), and a lane read back by
     * that rule alone would come back typeless: a mass lane that then accepts composition data. So the
     * experiment empties lanes the way play does -- fills them, then drains them to zero -- before the
     * save, and drives the other lanes to a partial amount and to the cap. Every lane but
     * {@code UNDEFINED} is checked; the regions are counted and each must be visited.</p>
     *
     * <p>Expected values are the experiment's: the cap and amounts set here, and for each lane the type
     * named by its own key.</p>
     */
    @Pins("INV-WGEN-20")
    @RedWitness(verdict = "typed", member = "MultiData#readFromNBT", at = "dataStorages.put(type, fixed);",
            replacedBy = "dataStorages.put(type, loaded);",
            fails = "INV-WGEN-20: the DISTANCE lane read back holding 0 is typed", on = "2026-10-21")
    @RedWitness(verdict = "amount", member = "MultiData#readFromNBT", at = "fixed.setData(amount, type);",
            replacedBy = "", fails = "INV-WGEN-20: the HUMIDITY lane read back holds", on = "2026-10-21")
    @Test
    public void everyLaneComesBackAsItsOwnTypeEvenWhenItIsEmpty() {
        int cap = 1_000;
        MultiData written = new MultiData();
        written.setMaxData(cap);
        int empty = 0;
        int partial = 0;
        int full = 0;
        int i = 0;
        int[] expectedAmount = new int[DataType.values().length];
        for (DataType type : DataType.values()) {
            if (type == DataType.UNDEFINED) {
                continue;
            }
            written.addData(cap, type, null, true);
            int region = i++ % 3;
            if (region == 0) {
                written.extractData(cap, type, null, true);
                expectedAmount[type.ordinal()] = 0;
                empty++;
            } else if (region == 1) {
                written.extractData(cap - 333, type, null, true);
                expectedAmount[type.ordinal()] = 333;
                partial++;
            } else {
                expectedAmount[type.ordinal()] = cap;
                full++;
            }
            int held = written.getDataAmount(type);
            requireArranged("lane " + type.name() + " holds what the experiment put in it: expected "
                    + expectedAmount[type.ordinal()] + ", holds " + held, held == expectedAmount[type.ordinal()]);
        }
        requireArranged("every region is visited: lanes empty " + empty + ", partial " + partial + ", full " + full,
                empty >= 1 && partial >= 1 && full >= 1);

        NBTTagCompound saved = new NBTTagCompound();
        written.writeToNBT(saved);
        MultiData read = new MultiData();
        read.readFromNBT(saved);

        for (DataType type : DataType.values()) {
            if (type == DataType.UNDEFINED) {
                continue;
            }
            DataStorage lane = read.getDataStorageForType(type);
            assertEquals("INV-WGEN-20: the " + type.name() + " lane read back holding " + lane.getData()
                    + " is typed", type, lane.getDataType());
            assertEquals("INV-WGEN-20: the " + type.name() + " lane read back holds", expectedAmount[type.ordinal()],
                    lane.getData());
        }
    }
}
