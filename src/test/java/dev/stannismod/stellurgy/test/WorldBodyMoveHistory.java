package dev.stannismod.stellurgy.test;

import java.util.List;
import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;

/** Client of the native move recorder; the caller chooses its move count and event deadline. */
public final class WorldBodyMoveHistory {
    private WorldBodyMoveHistory() {}

    public static List<String> capture(ServerCommands commands, Events events, int dim, int body,
            int moves, int linkTicks) throws Exception {
        long mark = events.markInstrumented();
        int handle = commands.read("stellurgytest invoke-static dev.stannismod.stellurgy.test.trace.WorldBodyMoveWindow openServer "
                + dim + " " + body + " " + moves).integer("returned");
        try {
            events.awaitRecordWithFields(mark, "world_body_move_window", "the actual WORLD-body move history",
                    linkTicks, "e", String.valueOf(body), "window", String.valueOf(handle));
            List<String> rows = Events.recordsWhereAll(events.since(mark, "world_body_move"),
                    "e", String.valueOf(body), "window", String.valueOf(handle));
            requireArranged("the completed recorder must retain every declared move", rows.size() == moves);
            return rows;
        } finally {
            commands.read("stellurgytest invoke-static dev.stannismod.stellurgy.test.trace.WorldBodyMoveWindow closeServer "
                    + handle).requireOk();
        }
    }
}
