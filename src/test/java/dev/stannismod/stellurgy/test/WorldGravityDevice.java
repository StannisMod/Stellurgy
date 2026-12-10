package dev.stannismod.stellurgy.test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;

/** A formed WORLD device at its declared uniform setpoint, for mechanics arrangements. */
public final class WorldGravityDevice {
    public final int dim, x, y, z;
    public final Reply setting;

    private WorldGravityDevice(int dim, int x, int y, int z, Reply setting) {
        this.dim = dim; this.x = x; this.y = y; this.z = z;
        this.setting = setting;
    }

    public static WorldGravityDevice place(ServerCommands commands, int dim, int x, int y, int z,
            String direction, int hundredthsG) throws Exception {
        String cell = dim + " " + x + " " + y + " " + z;
        commands.arrange("stellurgytest fixture multiblock gravity-controller " + cell).requireOk();
        requireArranged("the WORLD gravity device must form", commands.act("stellurgytest machine try-complete " + cell)
                .bool("isComplete"));
        commands.arrange("stellurgytest energy inject " + dim + " " + x + " " + (y - 1) + " " + z + " 1000000").requireOk();
        commands.arrange("stellurgytest machine set-enabled " + cell + " true").requireOk();
        commands.arrange("stellurgytest arrange gravity-field " + cell + " " + direction + " " + hundredthsG).requireOk();
        // TileAreaGravityController.update approaches the setpoint by 0.001 g per update.
        int rampUpdates = (int) Math.ceil(Math.abs(hundredthsG / 100.0) / 0.001) + 2;
        commands.act("stellurgytest tile force-tick " + cell + " " + rampUpdates).requireOk();
        Reply setting = commands.read("stellurgytest tile gravity-field " + cell);
        requireArranged("the WORLD device must reach its declared setpoint: " + setting,
                Math.abs(setting.number("currGravity") - (double) (float) (hundredthsG / 100.0)) < 1e-9);
        return new WorldGravityDevice(dim, x, y, z, setting);
    }

    public void remove(ServerCommands commands) throws Exception {
        commands.arrange("stellurgytest place " + dim + " " + x + " " + y + " " + z + " minecraft:air").requireOk();
    }
}
