package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.EvictionReports;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;
import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertTrue;

/**
 * INV-NW-08 needs the woven NetworkManager: an untransformed fast-tier copy cannot test this fix.
 * A separate shared-server group owns competing detached connections; entity/deck groups do not
 * exercise the connection consumer itself. No world fixture or player state is changed.
 */
public class OutboundConnectionQueueTest extends AbstractSharedServerTest {
    @RedWitness(member = "MixinNetworkManagerQueueDrain#stellurgy$exclusiveQueueConsumerLock",
            at = "return readWriteLock.writeLock();", replacedBy = "return readWriteLock.readLock();",
            fails = "concurrent flush must preserve every queued packet and live send exactly once in order", on = "2026-12-07")
    @Pins("INV-NW-08")
    @Test
    public void concurrentFlushAndSendPreserveQueuedPacketsExactlyOnceInOrder() throws Exception {
        Events events = new Events(command -> read(command).raw(),
                ticks -> GameTicks.advance(client(), GameTicks.server(), ticks), new EvictionReports());
        long mark = events.markInstrumented();
        Reply opened = read("stellurgytest invoke-static dev.stannismod.stellurgy.test.trace.OutboundQueueRaceWindow openServer 10")
                .requireOk("arm detached real connection actors with a ten-second link deadline");
        int handle = Integer.parseInt(opened.text("returned"));
        try {
            Reply result = Reply.of(events.awaitRecordWithFields(mark, "outbound_queue_race",
                    "link the actual woven queue consumers and local transport", 200, "handle", String.valueOf(handle)));
            requireArranged("connection actors must reach their declared queue observations: " + result, result.bool("linked"));
            String[] cases = result.objectArray("cases");
            requireArranged("empty, last-packet and multi-packet inputs must all be measured", cases.length == 3);
            for (String item : cases) {
                Reply sample = Reply.of(item);
                assertTrue("concurrent flush must preserve every queued packet and live send exactly once in order: " + sample,
                        sample.integer("actorFailures") == 0 && sample.integer("nullPolls") == 0
                                && sample.integer("received") == sample.integer("expected")
                                && sample.bool("ordered") && sample.bool("emptyAfter"));
            }
        } finally {
            read("stellurgytest invoke-static dev.stannismod.stellurgy.test.trace.OutboundQueueRaceWindow closeServer " + handle);
        }
    }
}
