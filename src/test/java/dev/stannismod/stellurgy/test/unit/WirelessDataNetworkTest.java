package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.wirelessdata.HandlerDataNetwork;
import dev.stannismod.stellurgy.wirelessdata.WirelessNetworkSavedData;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * The wireless data network's laws that need no world (wirelessdata INV-WDT-08).
 *
 * <p>The redirects are handed to the network manager the way a world load hands them — through the
 * saved data it is built from. What this does NOT see: the transceivers that ask for a resolution,
 * which are tiles and need a running server.</p>
 */
public class WirelessDataNetworkTest {

    /**
     * INV-WDT-08: resolving a network id through a CORRUPT redirect table — one whose chain runs into a
     * cycle — terminates and answers the id it was asked about. The cycle is entered from outside it
     * (1 → 2 → 3 → 2), so "the id asked about" and "the member of the cycle the walk stopped on" are
     * different answers. The control is a sound chain in the same table (4 → 5 → 6), which resolves
     * to its end.
     */
    @Test
    @Pins("INV-WDT-08")
    @RedWitness(member = "HandlerDataNetwork#resolveNetworkID",
            at = "if (!visited.add(current)) { // Corrupt redirect cycle; break safely and return original id. return id;",
            replacedBy = "if (!visited.add(current)) { return current;",
            fails = "INV-WDT-08: a chain that runs into a cycle",
            on = "2026-10-21")
    public void aRedirectCycleResolvesToTheIdAskedAbout() {
        Map<Integer, Integer> redirects = new HashMap<>();
        redirects.put(1, 2);
        redirects.put(2, 3);
        redirects.put(3, 2);
        redirects.put(4, 5);
        redirects.put(5, 6);
        WirelessNetworkSavedData saved = new WirelessNetworkSavedData(WirelessNetworkSavedData.DATA_NAME);
        saved.setRedirects(redirects);
        HandlerDataNetwork networks = new HandlerDataNetwork(saved);

        assertEquals("INV-WDT-08: a sound chain must resolve to its end", 6, networks.resolveNetworkID(4));
        assertEquals("INV-WDT-08: a chain that runs into a cycle must answer the id asked about",
                1, networks.resolveNetworkID(1));
    }
}
