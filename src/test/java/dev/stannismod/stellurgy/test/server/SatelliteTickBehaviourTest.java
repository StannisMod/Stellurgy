package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * per-satellite tick behaviour pins.
 *
 * <p>Drives {@link dev.stannismod.stellurgy.api.satellite.SatelliteBase#tickEntity}
 * synchronously via {@code /stellurgytest satellite tick} and pins three
 * production contracts:</p>
 *
 * <ul>
 *   <li><b>Base power accrual</b> — pure {@code SatelliteBase} (oreScanner &rarr;
 *       {@code SatelliteOreMapping}) accepts {@code powerGen - 1} into the
 *       battery per tick.</li>
 *   <li><b>Battery cap</b> — battery never exceeds the configured
 *       {@code powerStorage}.</li>
 *   <li><b>{@code SatelliteData} accumulation</b> — composition satellite
 *       (a {@link dev.stannismod.stellurgy.satellite.SatelliteData}
 *       subclass) adds one data point per
 *       {@code worldTime % collectionTime == 0} tick, capped at
 *       {@code maxData}.</li>
 * </ul>
 *
 * <p>The tick probe reports pre/post battery + data snapshots inside the
 * same server-thread call, so assertions on the delta are immune to
 * background {@code DimensionManager.tickDimensions} ticks that fire
 * between separate probe invocations.</p>
 */
public class SatelliteTickBehaviourTest extends AbstractSharedServerTest {

    /** The satellite's declared storage, in power units — the cap the battery must not exceed. */
    private static final long TYPE_POWER_STORAGE = 500L;

    /**
     * The most data points 100 ticks at a collection time of about 20 can produce.
     *
     * <p>Not a threshold but arithmetic on the arrangement: five collections plus one for the
     * boundary. Named so the window and the expectation move together.</p>
     */
    private static final int MAX_DATA_POINTS = 6;

    private static final String ID = "id";
    private static final String PRE_STORED = "preStored";
    private static final String POST_STORED = "postStored";
    private static final String PRE_DATA = "preData";
    private static final String POST_DATA = "postData";
    private static final String BATT_MAX = "max";
    private static final String MAX_DATA = "maxData";

    /** Pin: a pure SatelliteBase satellite (oreScanner has no
     *  tickEntity override) accrues energy at approximately {@code powerGen}
     *  per tick into the battery. Asserts the delta within a single tick
     *  command (immune to background ticks). The exact per-tick accrual
     *  formula is implementation detail; the contract is "battery grows
     *  at roughly powerGen rate, bounded by powerGen × ticks".
     * Pins INV-SAT-01 (Base battery never exceeds powerStorage).
     */
    @Pins("INV-SAT-01")
    @Test
    public void baseSatelliteTickAccruesAtApproximatelyPowerGenRate() throws Exception {
        int powerGen = 100;
        int ticks = 10;
        long satId = createSat("oreScanner", powerGen, 10_000, 1000);

        String resp = String.join("\n", client().act(
                "stellurgytest satellite tick 0 " + satId + " " + ticks));
        assertTrue("tick probe failed: " + resp, Reply.of(resp).ok());
        long pre = longField(PRE_STORED, resp, "preStored");
        long post = longField(POST_STORED, resp, "postStored");
        long delta = post - pre;
        long upper = (long) ticks * powerGen;
        // Lower bound is generous: catches "no accrual" / "accrual at
        // drastically wrong rate" without pinning the exact -1 offset.
        long lower = upper / 2;
        assertTrue("oreScanner with powerGen=" + powerGen + " must accrue "
                + "≈powerGen per tick over " + ticks + " ticks; expected "
                + "delta in [" + lower + ".." + upper + "] but got delta=" + delta
                + " (pre=" + pre + " post=" + post + ")",
                delta >= lower && delta <= upper);
    }

    /** Pin: battery never exceeds {@code powerStorage}. Even when each
     *  tick would push past the cap, the battery clamps at max.
     * Pins INV-SAT-01 (Base battery never exceeds powerStorage).
     */
    @Pins("INV-SAT-01")
    @RedWitness(member = "UniversalBattery#acceptEnergy", at = "if(maxReceive > maxEnergy - energy) {",
            replacedBy = "if(Boolean.FALSE) {",
            fails = "battery must cap at powerStorage=500", on = "2026-10-19")
    @Test
    public void baseSatelliteBatteryCapsAtPowerStorage() throws Exception {
        long satId = createSat("oreScanner", 1000, 500, 1000);

        // Tick 10x — first tick alone (powerGen-1=999) already overshoots
        // powerStorage=500.
        String resp = String.join("\n", client().act(
                "stellurgytest satellite tick 0 " + satId + " 10"));
        assertTrue("tick probe failed: " + resp, Reply.of(resp).ok());
        long post = longField(POST_STORED, resp, "postStored");

        assertTrue("battery must cap at powerStorage=500 even when "
                + "per-tick accrual would overflow; postStored=" + post,
                post <= TYPE_POWER_STORAGE);
        // Cap should bite immediately — first tick (acceptEnergy(999, false))
        // clamps to 500. After 10 ticks, definitely at 500.
        assertEquals("battery must be exactly at cap after 10 saturating ticks; "
                + "postStored=" + post, 500L, post);
    }

    /** Pin: a {@code SatelliteData} subclass (composition) accumulates
     *  data over multiple ticks. With powerGen=1000 collectionTime ≈ 20,
     *  so within 100 ticks of monotonically-advancing worldTime the gate
     *  fires at worldTime ∈ {20, 40, 60, 80, 100} &rarr; 5 data points.
     * Pins INV-SAT-02 (DataStorage.addData is capped at maxData).
     */
    @Pins("INV-SAT-02")
    @Test
    public void dataSatelliteAccumulatesDataOverTime() throws Exception {
        long satId = createSat("composition", 1000, 100_000, 1000);

        String resp = String.join("\n", client().act(
                "stellurgytest satellite tick 0 " + satId + " 100"));
        assertTrue("tick probe failed: " + resp, Reply.of(resp).ok());
        long preData = longField(PRE_DATA, resp, "preData");
        long postData = longField(POST_DATA, resp, "postData");
        long delta = postData - preData;
        // Be tolerant of off-by-ones at the boundaries — assert >=1 fire.
        assertTrue("composition satellite must accumulate ≥1 data point over "
                + "100 ticks (collectionTime≈20 implies ~5 fires); "
                + "preData=" + preData + " postData=" + postData
                + " delta=" + delta, delta >= 1);
        // Upper bound sanity — 100 ticks with collectionTime=20 cannot
        // exceed ~6 data fires (allowing one off-by-one).
        assertTrue("100 ticks at collectionTime≈20 cannot produce more "
                + "than ~6 data points; delta=" + delta, delta <= MAX_DATA_POINTS);
    }

    /**
     * Pin: {@code DataStorage.addData} caps at {@code maxData}.
     * Pins INV-SAT-02 (DataStorage.addData is capped at maxData).
     */
    @Pins("INV-SAT-02")
    @RedWitness(member = "DataStorage#addData", at = "int amountToAdd = Math.min(data, this.maxData - this.data);",
            replacedBy = "int amountToAdd = data;",
            fails = "data must NOT exceed maxData cap even with many ticks", on = "2026-10-19")
    @Test
    public void dataSatelliteRespectsMaxDataCap() throws Exception {
        // maxData=2, powerGen=1000 -> collectionTime=20; 500 ticks would
        // otherwise produce ~25 fires.
        long satId = createSat("composition", 1000, 100_000, 2);

        client().act("stellurgytest satellite tick 0 " + satId + " 500");

        String dataResp = String.join("\n", client().read(
                "stellurgytest satellite data 0 " + satId));
        long maxData = longField(MAX_DATA, dataResp, "maxData");

        // Read postData via a fresh 0-tick run (gives us a snapshot).
        String snap = String.join("\n", client().act(
                "stellurgytest satellite tick 0 " + satId + " 0"));
        long postData = longField(POST_DATA, snap, "postData");
        assertTrue("data must NOT exceed maxData cap even with many "
                + "ticks; postData=" + postData + " maxData=" + maxData,
                postData <= maxData);
    }

    // -- helpers ----------------------------------------------------------

    private long createSat(String type, int powerGen, int powerStorage, int maxData) throws Exception {
        String resp = String.join("\n", client().arrange(
                "stellurgytest satellite create 0 " + type + " " + powerGen + " "
                        + powerStorage + " " + maxData));
        assertTrue("satellite create (" + type + ") failed: " + resp,
                Reply.of(resp).ok());
        Reply mReply = Reply.of(resp);
        assertTrue("could not extract id from create response: " + resp, mReply.has(ID));
        return Long.parseLong(mReply.text(ID));
    }

    private long longField(String field, String src, String name) {
        Reply reply = Reply.of(src);
        assertTrue("field " + name + " missing in: " + src, reply.has(field));
        return (long) reply.integer(field);
    }
}
