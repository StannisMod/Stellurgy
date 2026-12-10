package dev.stannismod.stellurgy.test.client;

/** The same native matrix in a separate pair: the infinite-budget config belongs to server startup. */
@org.junit.FixMethodOrder(org.junit.runners.MethodSorters.NAME_ASCENDING)
public class GasHarvestInfiniteBudgetClientTest extends GasHarvestClientGroupTest {
    @Override protected boolean infiniteHarvestAtStartup() { return true; }
}
