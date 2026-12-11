package dev.stannismod.stellurgy.test.client;

import com.github.stannismod.forge.testing.client.ClientReads;
import com.github.stannismod.forge.testing.client.PlayerInput;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;

/** Native monitor input: its rectangular launch control shares id 0 with a square tab. */
public final class MonitoringStationScreen {
    private MonitoringStationScreen() { }

    public static void pressLaunch(PlayerInput input, ClientReads screen) throws IOException {
        JsonObject controls = screen.reportButtons();
        JsonObject launch = null;
        for (JsonElement element : controls.getAsJsonArray("buttons")) {
            JsonObject button = element.getAsJsonObject();
            if (button.get("id").getAsInt() == 0 && button.get("visible").getAsBoolean()
                    && button.get("enabled").getAsBoolean()
                    && button.get("width").getAsInt() > button.get("height").getAsInt()) {
                if (launch != null) throw new IOException("Ambiguous monitoring launch controls: " + controls);
                launch = button;
            }
        }
        if (launch == null) throw new IOException("No visible monitoring launch control: " + controls);
        input.click(launch.get("x").getAsInt() + launch.get("width").getAsInt() / 2,
                launch.get("y").getAsInt() + launch.get("height").getAsInt() / 2, 0);
    }
}
