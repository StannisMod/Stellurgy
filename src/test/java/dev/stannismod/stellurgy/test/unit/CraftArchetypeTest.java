package dev.stannismod.stellurgy.test.unit;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.stannismod.stellurgy.ship.archetype.CraftArchetype;
import dev.stannismod.stellurgy.ship.archetype.CraftArchetypes;
import dev.stannismod.stellurgy.ship.archetype.CraftPopulation;
import dev.stannismod.stellurgy.ship.archetype.CraftLairData;
import dev.stannismod.stellurgy.ship.archetype.CraftLairRule;
import dev.stannismod.stellurgy.api.dimension.solar.StellarBody;
import dev.stannismod.stellurgy.space.GalacticCoord;
import dev.stannismod.stellurgy.universe.SystemBody;
import dev.stannismod.stellurgy.universe.SystemBodyKind;
import dev.stannismod.stellurgy.universe.UniverseRegistry;
import dev.stannismod.stellurgy.util.AstronomicalBodyHelper;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import dev.stannismod.stellurgy.ship.decision.DecisionBehaviour;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;
import java.util.function.Consumer;

import static org.junit.Assert.*;

/** Authoring and population laws/codecs; no world realization, physical construction or arrival. */
public class CraftArchetypeTest {
    @Rule public TemporaryFolder externalFiles = new TemporaryFolder();

    /** Inputs are authored from the JSON contract; this is data generation, not a world fixture. */
    /** INV-CRAFT-05: stock is conserved across competing reservations and every terminal outcome. */
    @Test
    @Pins("INV-CRAFT-05")
    @Regions(of = "INV-CRAFT-05", value = {"fresh and active", "folded survivor", "cancelled departure"})
    @RedWitness(member = "CraftPopulation#reserveFresh", at = "fresh.put(archetype, fresh.get(archetype) - 1);",
            replacedBy = "", fails = "Population partition", on = "2026-12-08")
    @RedWitness(member = "CraftPopulation#cancelDeparture", at = "fresh.put(sortie.archetype, fresh.get(sortie.archetype) + 1)",
            replacedBy = "fresh.put(sortie.archetype, fresh.get(sortie.archetype))", fails = "Population partition", on = "2026-12-08")
    @RedWitness(member = "CraftPopulation#foldUntouched", at = "active.remove(serial);",
            replacedBy = "", fails = "Population partition", on = "2026-12-08")
    @RedWitness(member = "CraftPopulation#releaseAsLoss", at = "active.remove(serial);",
            replacedBy = "", fails = "Population partition", on = "2026-12-08")
    @RedWitness(member = "Sortie#Sortie", at = "survivorState.copy()",
            replacedBy = "new NBTTagCompound()", fails = "Folded survivor retains spent resource state", on = "2026-12-08")
    @RedWitness(member = "CraftPopulation#reserveFolded", at = "new Sortie(nextSerial, sortie.archetype, sortie.survivorState, sortie.shipId, PhysicalState.UNBOUND)",
            replacedBy = "new Sortie(serial, sortie.archetype, sortie.survivorState, sortie.shipId, PhysicalState.UNBOUND)",
            fails = "Completed or unknown sortie cannot be consumed again", on = "2026-12-08")
    public void populationReservationsNeverDuplicateOrEraseStock() {
        Random random = new Random(395391L);
        int empty = 0, launched = 0, cancelled = 0, returned = 0;
        // 64 authored populations include zero stock and two archetypes sharing one refill clock.
        for (int trial = 0; trial < 64; trial++) {
            Map<String, Integer> capacity = populationCapacity(trial % 9, 1 + random.nextInt(8));
            CraftPopulation population = new CraftPopulation(capacity, 0, true, 3 + random.nextInt(20));
            List<Long> reservations = new ArrayList<>();
            for (String id : capacity.keySet()) {
                for (int count = 0; count < capacity.get(id); count++) {
                    CraftPopulation.Sortie sortie = population.reserveFresh(id, 0).get();
                    reservations.add(sortie.serial);
                    launched++;
                    populationPartition(population, capacity, "reserve " + trial + "/" + id + "/" + count);
                }
                assertFalse("No second departure may consume exhausted stock", population.reserveFresh(id, 0).isPresent());
                empty++;
            }
            population.advance(10000);
            populationPartition(population, capacity, "active holds capacity " + trial);
            assertEquals("Active sorties never refill as losses", Integer.valueOf(0), population.freshStock().get("pack:b"));
            long first = reservations.get(0);
            String firstType = population.activeSorties().get(first).archetype;
            population.cancelDeparture(first, 10000);
            cancelled++;
            populationPartition(population, capacity, "cancel " + trial);
            CraftPopulation.Sortie replacement = population.reserveFresh(firstType, 10000).get();
            populationPartition(population, capacity, "retry construction " + trial);
            NBTTagCompound survivor = new NBTTagCompound();
            survivor.setInteger("energy", 77);
            survivor.setString("history", "measured-contact-9");
            population.foldUntouched(replacement.serial, 10000, survivor);
            populationPartition(population, capacity, "fold " + trial);
            survivor.setInteger("energy", 1000);
            populationRefuses(() -> population.foldUntouched(replacement.serial, 10000, survivor));
            CraftPopulation.Sortie resume = population.reserveFolded(replacement.serial, 10000).get();
            returned++;
            populationRefuses(() -> population.foldUntouched(replacement.serial, 10000, survivor));
            assertEquals("Folded survivor retains spent resource state", 77, resume.survivorState().get().getInteger("energy"));
            assertEquals("Folded survivor retains observation history", "measured-contact-9", resume.survivorState().get().getString("history"));
            populationPartition(population, capacity, "resume " + trial);
            population.cancelDeparture(resume.serial, 10000);
            populationPartition(population, capacity, "cancel survivor " + trial);
            CraftPopulation.Sortie repeated = population.reserveFolded(resume.serial, 10000).get();
            populationPartition(population, capacity, "resume again " + trial);
            populationRefuses(() -> population.releaseAsLoss(resume.serial, 10000));
            population.releaseAsLoss(repeated.serial, 10000);
            populationPartition(population, capacity, "touch or loss " + trial);
            populationRefuses(() -> population.releaseAsLoss(repeated.serial, 10000));
            populationRefuses(() -> population.reserveFolded(repeated.serial, 10000));
        }
        // Each of the 64 cases reaches both empty archetype stocks and all three terminal outcomes.
        assertEquals(128, empty);
        assertTrue(launched >= 64);
        assertEquals(64, cancelled);
        assertEquals(64, returned);
    }

    /** INV-CRAFT-05: one replacement per enabled interval; no credit for full or switched-off time. */
    @Test
    @Pins("INV-CRAFT-05")
    @Regions(of = "INV-CRAFT-05", value = {"partial interval", "full interval", "no banked time", "disabled", "zero refill"})
    @RedWitness(member = "CraftPopulation#advance", at = "partialTicks += elapsed;",
            replacedBy = "partialTicks = 0;", fails = "Refill follows elapsed enabled loss time", on = "2026-12-08")
    @RedWitness(member = "CraftPopulation#advance", at = "elapsed < remaining",
            replacedBy = "elapsed <= remaining", fails = "Refill follows elapsed enabled loss time", on = "2026-12-08")
    @RedWitness(member = "CraftPopulation#advance", at = "!enabled || refillTicks == 0",
            replacedBy = "refillTicks == 0", fails = "Disabled time earns no replacement", on = "2026-12-08")
    @RedWitness(member = "CraftPopulation#reserveFresh", at = "!enabled || fresh.get(archetype) == 0",
            replacedBy = "fresh.get(archetype) == 0", fails = "Disabled population cannot launch", on = "2026-12-08")
    @RedWitness(member = "CraftPopulation#advance", at = "if (losses.isEmpty()) { partialTicks = 0; return; }",
            replacedBy = "if (losses.isEmpty()) { partialTicks = refillTicks - 1; return; }",
            fails = "Refill follows elapsed enabled loss time", on = "2026-12-08")
    @RedWitness(member = "CraftPopulation#configure", at = "this.refillTicks = refillTicks;",
            replacedBy = "this.refillTicks = Math.max(1L, refillTicks);",
            fails = "Zero refill never replaces a loss", on = "2026-12-08")
    @RedWitness(member = "CraftPopulation#configure", at = "if (this.refillTicks != refillTicks) partialTicks = 0;",
            replacedBy = "", fails = "Changed period discards old-rate credit", on = "2026-12-08")
    public void populationRefillsOnlyActualLossesDuringEnabledTime() {
        int partial = 0, boundary = 0, full = 0, disabled = 0, zero = 0;
        for (int period = 2; period <= 23; period++) {
            Map<String, Integer> capacity = populationCapacity(2, 1);
            CraftPopulation population = new CraftPopulation(capacity, 0, true, period);
            long a = population.reserveFresh("pack:a", 0).get().serial;
            long b = population.reserveFresh("pack:b", 0).get().serial;
            long start = 100L * period;
            population.advance(start);
            population.releaseAsLoss(a, start);
            population.releaseAsLoss(b, start);
            populationPartition(population, capacity, "first losses after full time " + period);
            // Two losses require two full intervals; the extra ticks exercise full-stock time again.
            final int lossesTaken = 2;
            for (int tick = 0; tick <= lossesTaken * period + 2; tick++) {
                population.advance(start + tick);
                partial += tick > 0 && tick < period ? 1 : 0;
                boundary += tick == period ? 1 : 0;
                full += tick > 2 * period ? 1 : 0;
                assertEquals("Refill follows elapsed enabled loss time A period=" + period + " tick=" + tick,
                        Integer.valueOf(tick < period ? 1 : 2), population.freshStock().get("pack:a"));
                assertEquals("Refill follows elapsed enabled loss time B period=" + period + " tick=" + tick,
                        Integer.valueOf(tick < lossesTaken * period ? 0 : 1), population.freshStock().get("pack:b"));
                populationPartition(population, capacity, "refill " + period + "/" + tick);
            }
            long now = start + 3L * period;
            long loss = population.reserveFresh("pack:a", now).get().serial;
            population.releaseAsLoss(loss, now);
            population.advance(now + period - 1);
            assertEquals("Full population banks no refill time", Integer.valueOf(1), population.freshStock().get("pack:a"));
            population.configure(now + period - 1, false, period);
            for (int tick = 0; tick < 3 * period; tick++) {
                population.advance(now + period + tick);
                disabled++;
                assertEquals("Disabled time earns no replacement", Integer.valueOf(1), population.freshStock().get("pack:a"));
                assertFalse("Disabled population cannot launch", population.reserveFresh("pack:b", now + period + tick).isPresent());
                populationPartition(population, capacity, "disabled " + period + "/" + tick);
            }
            now += 4L * period;
            population.configure(now, true, period);
            population.advance(now + 1);
            assertEquals("Earned partial time survives disabling", Integer.valueOf(2), population.freshStock().get("pack:a"));
            loss = population.reserveFresh("pack:b", now + 1).get().serial;
            population.releaseAsLoss(loss, now + 1);
            population.configure(now + 1, true, 0);
            for (int tick = 0; tick < 3 * period; tick++) {
                population.advance(now + 1 + tick);
                zero++;
                assertEquals("Zero refill never replaces a loss", Integer.valueOf(0), population.freshStock().get("pack:b"));
                populationPartition(population, capacity, "zero " + period + "/" + tick);
            }
            long restart = now + 1 + 3L * period;
            population.configure(restart, true, period);
            population.advance(restart + period - 1);
            assertEquals("Rate change starts a new interval", Integer.valueOf(0), population.freshStock().get("pack:b"));
            population.advance(restart + period);
            assertEquals("Rate change still permits refill", Integer.valueOf(1), population.freshStock().get("pack:b"));
            populationPartition(population, capacity, "rate restart " + period);
            long changedAt = restart + 2L * period;
            long changedLoss = population.reserveFresh("pack:a", changedAt).get().serial;
            population.releaseAsLoss(changedLoss, changedAt);
            population.advance(changedAt + period - 1);
            population.configure(changedAt + period - 1, true, period + 1);
            population.advance(changedAt + 2L * period - 1);
            assertEquals("Changed period discards old-rate credit", Integer.valueOf(1), population.freshStock().get("pack:a"));
            population.advance(changedAt + 2L * period);
            assertEquals("Changed period eventually replaces the loss", Integer.valueOf(2), population.freshStock().get("pack:a"));
            populationPartition(population, capacity, "changed rate " + period);
        }
        // All 22 periods visit just-inside, exact and full boundaries and both disabled modes.
        assertTrue(partial >= 22);
        assertEquals(22, boundary);
        assertEquals(44, full);
        assertTrue(disabled >= 22);
        assertTrue(zero >= 22);
    }

    /** INV-CRAFT-05: real writer/reader retain resumable state and reject malformed partitions. */
    @Test
    @Pins("INV-CRAFT-05")
    @Regions(of = "INV-CRAFT-05", value = {"save continuation", "invalid save"})
    @RedWitness(member = "CraftPopulation#writeToNBT", at = "out.setLong(\"partialTicks\", partialTicks);",
            replacedBy = "out.setLong(\"partialTicks\", 0);", fails = "Saved partial interval continues", on = "2026-12-08")
    @RedWitness(member = "CraftPopulation#writeSorties", at = "sortie.survivorState.copy()",
            replacedBy = "new NBTTagCompound()", fails = "Saved survivor retains resource state", on = "2026-12-08")
    @RedWitness(member = "CraftPopulation#validateSavedPartition", at = "totals.get(id) != count.longValue()",
            replacedBy = "false", fails = "Contradictory population save must be refused", on = "2026-12-08")
    @RedWitness(member = "CraftPopulation#reserveFresh", at = "Math.addExact(nextSerial, 1)",
            replacedBy = "nextSerial + 1", fails = "Population serial cannot wrap", on = "2026-12-08")
    @RedWitness(member = "CraftPopulation#advance", at = "now < lastTick",
            replacedBy = "false", fails = "Population clock cannot rewind", on = "2026-12-08")
    public void populationSaveContinuesTheSameStockAndPartialInterval() {
        Map<String, Integer> capacity = populationCapacity(3, 2);
        CraftPopulation original = new CraftPopulation(capacity, 0, true, 7);
        long survivor = original.reserveFresh("pack:a", 0).get().serial;
        NBTTagCompound payload = new NBTTagCompound();
        payload.setInteger("energy", 77);
        payload.setString("history", "contact-9");
        original.foldUntouched(survivor, 0, payload);
        long active = original.reserveFresh("pack:b", 0).get().serial;
        long lost = original.reserveFresh("pack:a", 0).get().serial;
        original.releaseAsLoss(lost, 0);
        original.advance(6);
        NBTTagCompound saved = original.writeToNBT();
        // Independent format observations: loss order, live identity and stock are not invented by the reader.
        assertEquals("Saved partial interval continues", 6, saved.getLong("partialTicks"));
        assertEquals("pack:a", saved.getTagList("losses", 8).getStringTagAt(0));
        assertEquals(active, saved.getTagList("active", 10).getCompoundTagAt(0).getLong("serial"));
        CraftPopulation restored = CraftPopulation.readFromNBT(saved);
        assertEquals("Saved survivor retains resource state", 77,
                restored.foldedSurvivors().get(survivor).survivorState().get().getInteger("energy"));
        for (long tick = 6; tick <= 21; tick++) {
            restored = CraftPopulation.readFromNBT(restored.writeToNBT());
            restored.advance(tick);
            original.advance(tick);
            assertEquals("Saved partial interval continues", Integer.valueOf(tick < 7 ? 1 : 2), restored.freshStock().get("pack:a"));
            populationPartition(restored, capacity, "restored tick " + tick);
            assertEquals("Saved live sortie remains reserved", original.activeSorties().keySet(), restored.activeSorties().keySet());
        }
        List<Consumer<NBTTagCompound>> malformed = new ArrayList<>();
        malformed.add(tag -> tag.removeTag("lastTick"));
        malformed.add(tag -> tag.setInteger("lastTick", 6));
        malformed.add(tag -> tag.setByte("enabled", (byte) 2));
        malformed.add(tag -> tag.setLong("nextSerial", active));
        malformed.add(tag -> tag.setLong("partialTicks", 7));
        malformed.add(tag -> tag.getTagList("stock", 10).getCompoundTagAt(0).setInteger("fresh", -1));
        malformed.add(tag -> tag.getTagList("stock", 10).getCompoundTagAt(0).setInteger("capacity", 4));
        malformed.add(tag -> tag.getTagList("active", 10).appendTag(tag.getTagList("active", 10).getCompoundTagAt(0).copy()));
        malformed.add(tag -> tag.getTagList("folded", 10).getCompoundTagAt(0).setString("archetype", "pack:unknown"));
        malformed.add(tag -> tag.getTagList("folded", 10).getCompoundTagAt(0).setBoolean("fresh", true));
        malformed.add(tag -> tag.getTagList("folded", 10).getCompoundTagAt(0).removeTag("state"));
        malformed.add(tag -> tag.setTag("losses", new NBTTagList()));
        for (int index = 0; index < malformed.size(); index++) {
            NBTTagCompound invalid = saved.copy();
            malformed.get(index).accept(invalid);
            boolean refused = false;
            try { CraftPopulation.readFromNBT(invalid); }
            catch (IllegalArgumentException expected) { refused = true; }
            assertTrue("Contradictory population save must be refused case=" + index, refused);
        }
        NBTTagCompound serialLimit = saved.copy();
        serialLimit.setLong("nextSerial", Long.MAX_VALUE);
        CraftPopulation exhaustedSerials = CraftPopulation.readFromNBT(serialLimit);
        boolean overflowRefused = false;
        try { exhaustedSerials.reserveFresh("pack:a", 6); }
        catch (ArithmeticException expected) { overflowRefused = true; }
        assertTrue("Population serial cannot wrap", overflowRefused);
        populationPartition(exhaustedSerials, capacity, "serial limit");
        boolean rewindRefused = false;
        try { original.advance(20); }
        catch (IllegalArgumentException expected) { rewindRefused = true; }
        assertTrue("Population clock cannot rewind", rewindRefused);
        // Two large intervals must not overflow an elapsed-time accumulator.
        CraftPopulation distant = new CraftPopulation(populationCapacity(2, 0), 0, true, Long.MAX_VALUE - 1);
        long first = distant.reserveFresh("pack:a", 0).get().serial;
        long second = distant.reserveFresh("pack:a", 0).get().serial;
        distant.releaseAsLoss(first, 0);
        distant.releaseAsLoss(second, 0);
        distant.advance(Long.MAX_VALUE);
        assertEquals("Large elapsed interval replaces only the elapsed share", Integer.valueOf(1), distant.freshStock().get("pack:a"));
        populationPartition(distant, populationCapacity(2, 0), "large interval");
    }

    /** INV-CRAFT-05: logical serials and durable ship names cannot substitute for each other. */
    @Test
    @Pins("INV-CRAFT-05")
    @Regions(of = "INV-CRAFT-05", value = {"physical identity", "queued appearance", "named cancellation", "survivor identity", "save continuation", "invalid save"})
    @RedWitness(member = "CraftPopulation#bindShip", at = "sortie.physicalState != PhysicalState.UNBOUND",
            replacedBy = "false", fails = "An already queued sortie cannot be queued twice", on = "2026-12-08")
    @RedWitness(member = "CraftPopulation#bindShip", at = "other.serial != serial && shipId.equals(other.shipId)",
            replacedBy = "false", fails = "A physical UUID cannot name two active sorties", on = "2026-12-08")
    @RedWitness(member = "CraftPopulation#bindShip", at = "sortie.shipId != null && !sortie.shipId.equals(shipId)",
            replacedBy = "false", fails = "A survivor cannot be given another UUID", on = "2026-12-08")
    @RedWitness(member = "CraftPopulation#bindShip", at = "if (shipId.equals(other.shipId))",
            replacedBy = "if (Boolean.FALSE)", fails = "A folded survivor still owns its physical name", on = "2026-12-08")
    @RedWitness(member = "CraftPopulation#shipNamed", at = "|| !Objects.equals(sortie.shipId, shipId)",
            replacedBy = "", fails = "Appearance must name exactly the queued ship", on = "2026-12-08")
    @RedWitness(member = "CraftPopulation#cancelDeparture", at = "sortie.physicalState == PhysicalState.NAMED",
            replacedBy = "false", fails = "A named physical ship cannot refund an unbuilt departure", on = "2026-12-08")
    @RedWitness(member = "CraftPopulation#cancelDeparture", at = "new Sortie(serial, sortie.archetype, sortie.survivorState, sortie.shipId, PhysicalState.UNBOUND)",
            replacedBy = "new Sortie(serial, sortie.archetype, sortie.survivorState, sortie.shipId, PhysicalState.QUEUED)",
            fails = "A failed resumed queue is unbound", on = "2026-12-08")
    @RedWitness(member = "CraftPopulation#foldUntouched", at = "sortie.physicalState == PhysicalState.QUEUED",
            replacedBy = "false", fails = "A queued ship has not appeared to fold", on = "2026-12-08")
    @RedWitness(member = "CraftPopulation#writeSorties", at = "entry.setString(\"ship\", sortie.shipId.toString());",
            replacedBy = "entry.setString(\"ship\", new java.util.UUID(0, 0).toString());",
            fails = "Physical UUID survives a save", on = "2026-12-08")
    @RedWitness(member = "CraftPopulation#validateSavedPartition", at = "sortie.shipId != null && !ships.add(sortie.shipId)",
            replacedBy = "false", fails = "Contradictory physical identity must be refused", on = "2026-12-08")
    public void physicalSortiesKeepTheirExactShipAndAppearancePhase() {
        int queued = 0, named = 0, resumed = 0, invalid = 0;
        for (int index = 1; index <= 32; index++) {
            CraftPopulation population = new CraftPopulation(populationCapacity(2, 0), 0, true, 0);
            long first = population.reserveFresh("pack:a", 0).get().serial;
            long second = population.reserveFresh("pack:a", 0).get().serial;
            java.util.UUID identity = new java.util.UUID(91, index), stranger = new java.util.UUID(92, index);
            physicalRefuses("An unqueued reservation cannot announce a physical appearance", () -> population.shipNamed(first, identity));
            population.bindShip(first, identity);
            queued++;
            physicalRefuses("An already queued sortie cannot be queued twice", () -> population.bindShip(first, identity));
            physicalRefuses("A physical UUID cannot name two active sorties", () -> population.bindShip(second, identity));
            physicalRefuses("Appearance must name exactly the queued ship", () -> population.shipNamed(first, stranger));
            physicalRefuses("A queued ship has not appeared to fold", () -> population.foldUntouched(first, 0, new NBTTagCompound()));
            NBTTagCompound saved = population.writeToNBT();
            CraftPopulation loaded = CraftPopulation.readFromNBT(saved);
            assertEquals("Physical UUID survives a save", identity, loaded.activeSorties().get(first).shipId().get());
            assertEquals("Queue phase survives a save", CraftPopulation.PhysicalState.QUEUED, loaded.activeSorties().get(first).physicalState);
            assertFalse("An unbound reservation has no invented physical name", loaded.activeSorties().get(second).shipId().isPresent());
            NBTTagCompound duplicate = saved.copy();
            NBTTagCompound duplicateRow = duplicate.getTagList("active", 10).getCompoundTagAt(1);
            duplicateRow.setString("ship", identity.toString());
            duplicateRow.setString("physicalState", "QUEUED");
            physicalRefuses("Contradictory physical identity must be refused", () -> CraftPopulation.readFromNBT(duplicate));
            for (String corrupt : new String[]{"missing ship", "missing phase", "noncanonical UUID", "unknown phase"}) {
                NBTTagCompound broken = saved.copy();
                NBTTagCompound row = broken.getTagList("active", 10).getCompoundTagAt(0);
                if (corrupt.equals("missing ship")) row.removeTag("ship");
                if (corrupt.equals("missing phase")) row.removeTag("physicalState");
                if (corrupt.equals("noncanonical UUID")) row.setString("ship", "0-0-0-0-1");
                if (corrupt.equals("unknown phase")) row.setString("physicalState", "APPEARED_MAYBE");
                physicalRefuses("Contradictory physical identity must be refused " + corrupt, () -> CraftPopulation.readFromNBT(broken));
                invalid++;
            }
            population.shipNamed(first, identity);
            population.shipNamed(first, identity);
            named++;
            physicalRefuses("A named physical ship cannot refund an unbuilt departure", () -> population.cancelDeparture(first, 0));
            assertEquals("Named phase survives a save", CraftPopulation.PhysicalState.NAMED,
                    CraftPopulation.readFromNBT(population.writeToNBT()).activeSorties().get(first).physicalState);
            population.cancelDeparture(second, 0);
            NBTTagCompound survivor = new NBTTagCompound();
            survivor.setInteger("energy", index);
            population.foldUntouched(first, 0, survivor);
            long third = population.reserveFresh("pack:a", 0).get().serial;
            physicalRefuses("A folded survivor still owns its physical name", () -> population.bindShip(third, identity));
            population.cancelDeparture(third, 0);
            CraftPopulation.Sortie next = population.reserveFolded(first, 0).get();
            assertEquals("A survivor retains its durable identity", identity, next.shipId().get());
            assertEquals("A resumed survivor waits for a new queue", CraftPopulation.PhysicalState.UNBOUND, next.physicalState);
            physicalRefuses("A survivor cannot be given another UUID", () -> population.bindShip(next.serial, stranger));
            physicalRefuses("An old sortie cannot finish the current one", () -> population.shipNamed(first, identity));
            population.bindShip(next.serial, identity);
            population.cancelDeparture(next.serial, 0);
            assertEquals("A failed resumed queue preserves its durable identity", identity, population.foldedSurvivors().get(next.serial).shipId().get());
            assertEquals("A failed resumed queue is unbound", CraftPopulation.PhysicalState.UNBOUND, population.foldedSurvivors().get(next.serial).physicalState);
            CraftPopulation.Sortie retry = population.reserveFolded(next.serial, 0).get();
            population.bindShip(retry.serial, identity);
            population.shipNamed(retry.serial, identity);
            resumed++;
            assertEquals("Physical lookup resolves the current serial", retry.serial, population.sortieOf(identity).get().serial);
            assertEquals("Physical handoff does not refill resources", index, population.activeSorties().get(retry.serial).survivorState().get().getInteger("energy"));
            populationPartition(population, populationCapacity(2, 0), "physical handoff " + index);
        }
        assertEquals(32, queued);
        assertEquals(32, named);
        assertEquals(32, resumed);
        assertEquals(128, invalid);
    }

    /** Instrument: distinguish a domain refusal from a silently accepted transition. */
    private void physicalRefuses(String message, Runnable operation) {
        boolean refused = false;
        try { operation.run(); }
        catch (IllegalArgumentException expected) { refused = true; }
        assertTrue(message, refused);
    }

    /** Instrument for the population law: check every partition after each state transition. */
    private void populationPartition(CraftPopulation population, Map<String, Integer> capacity, String call) {
        for (String id : capacity.keySet()) {
            long count = population.freshStock().get(id) + population.missingStock().get(id);
            count += population.activeSorties().values().stream().filter(sortie -> id.equals(sortie.archetype)).count();
            count += population.foldedSurvivors().values().stream().filter(sortie -> id.equals(sortie.archetype)).count();
            assertEquals("Population partition " + call + "/" + id, capacity.get(id).longValue(), count);
        }
    }

    private Map<String, Integer> populationCapacity(int a, int b) {
        Map<String, Integer> capacity = new LinkedHashMap<>();
        capacity.put("pack:a", a);
        capacity.put("pack:b", b);
        return capacity;
    }

    private void populationRefuses(Runnable act) {
        boolean refused = false;
        try { act.run(); }
        catch (IllegalArgumentException expected) { refused = true; }
        assertTrue("Completed or unknown sortie cannot be consumed again", refused);
    }

    /** INV-CRAFT-06: cover, distance and actual bound-star illumination all decide eligibility. */
    @Test
    @Pins("INV-CRAFT-06")
    @Regions(of = "INV-CRAFT-06", value = {"covered dark belt", "wrong body", "too near", "too bright", "unknown star", "companion illumination"})
    @RedWitness(member = "CraftLairRule#accepts", at = "body.kind() != SystemBodyKind.ASTEROID_BELT",
            replacedBy = "false", fails = "Only belt cover qualifies", on = "2026-12-08")
    @RedWitness(member = "CraftLairRule#accepts", at = "body.orbitalDistance() < minimumStellarDistanceUnits",
            replacedBy = "false", fails = "Inside the minimum distance is excluded", on = "2026-12-08")
    @RedWitness(member = "CraftLairRule#accepts", at = "light <= maximumStellarIrradianceEarths",
            replacedBy = "true", fails = "A brighter system changes the habitat", on = "2026-12-08")
    @RedWitness(member = "CraftLairRule#accepts", at = "if (bound == null) return false;",
            replacedBy = "if (bound == null) bound = systemStar;", fails = "Unknown stellar binding is not darkness", on = "2026-12-08")
    @RedWitness(member = "CraftLairRule#accepts", at = "getStellarBrightness(bound, body.orbitalDistance())",
            replacedBy = "getStellarBrightness(systemStar, body.orbitalDistance())", fails = "Companion belt uses its own star", on = "2026-12-08")
    public void lairHabitatsUseActualBeltAndStellarData() {
        long au = AstronomicalBodyHelper.DISTANCE_UNITS_PER_AU;
        StellarBody sol = lairStar(7, 1);
        Map<String, Integer> stock = populationCapacity(2, 1);
        CraftLairRule rule = new CraftLairRule(2 * au, 0.25, stock);
        GalacticCoord address = GalacticCoord.ofSectorLocal(2, 3, 4, 17, 23, 31);
        SystemBody covered = SystemBody.fixedAt(address, SystemBodyKind.ASTEROID_BELT, -1, 7, 2 * au);
        assertTrue("A Sol belt at two AU has one quarter Earth irradiance", rule.accepts(covered, sol));
        int wrongBodies = 0, inside = 0, admitted = 0;
        for (SystemBodyKind kind : SystemBodyKind.values()) {
            if (kind == SystemBodyKind.ASTEROID_BELT) continue;
            wrongBodies++;
            assertFalse("Only belt cover qualifies " + kind, rule.accepts(SystemBody.fixedAt(address, kind, -1, 7, 4 * au), sol));
        }
        // 64 habitat distances, each visited immediately inside and exactly on its boundary.
        for (int orbitAu = 1; orbitAu <= 64; orbitAu++) {
            CraftLairRule distanceRule = new CraftLairRule(orbitAu * au, 1000, stock);
            inside++;
            assertFalse("Inside the minimum distance is excluded " + orbitAu,
                    distanceRule.accepts(SystemBody.fixedAt(address, SystemBodyKind.ASTEROID_BELT, -1, 7, orbitAu * au - 1), sol));
            admitted++;
            assertTrue("At the minimum distance work is possible " + orbitAu,
                    distanceRule.accepts(SystemBody.fixedAt(address, SystemBodyKind.ASTEROID_BELT, -1, 7, orbitAu * au), sol));
        }
        assertFalse("Unknown stellar binding is not darkness", rule.accepts(SystemBody.fixedAt(address, SystemBodyKind.ASTEROID_BELT, -1, 99, 2 * au), sol));
        assertFalse("Missing stellar data is not darkness", rule.accepts(covered, null));
        StellarBody bright = lairStar(7, 4);
        assertFalse("A brighter system changes the habitat", rule.accepts(covered, bright));
        StellarBody companion = lairStar(8, 4);
        companion.setOrbitalDistance(10 * au);
        companion.setBaseTheta(0);
        sol.addSubStar(companion);
        SystemBody companionBelt = SystemBody.fixedAt(address, SystemBodyKind.ASTEROID_BELT, -1, 8, 4 * au);
        assertFalse("Companion belt uses its own star", rule.accepts(companionBelt, sol));
        assertFalse("Companion illumination also reaches the primary belt", rule.accepts(covered, sol));
        sol.setTemperature(-1);
        assertFalse("Invalid stellar data cannot enter the brightness floor", rule.accepts(covered, sol));
        assertEquals(SystemBodyKind.values().length - 1, wrongBodies);
        assertEquals(64, inside);
        assertEquals(64, admitted);
    }

    /** INV-CRAFT-06: known zero emission qualifies by total light; absence never acquires a binding. */
    @Test
    @Pins("INV-CRAFT-06")
    @Regions(of = "INV-CRAFT-06", value = {"known dark star", "unknown star", "companion illumination"})
    @RedWitness(member = "CraftLairRule#accepts", at = "member.getSize() < 0",
            replacedBy = "member.getSize() <= 0", fails = "Known zero emission preserves the habitat", on = "2026-12-08")
    @RedWitness(member = "CraftLairRule#accepts", at = "member.getTemperature() < 0",
            replacedBy = "member.getTemperature() <= 0", fails = "Known zero emission preserves the habitat", on = "2026-12-08")
    @RedWitness(member = "CraftLairRule#accepts", at = "member.getSize() < 0",
            replacedBy = "false", fails = "Invalid stellar radius is refused", on = "2026-12-08")
    @RedWitness(member = "CraftLairRule#accepts", at = "member.getTemperature() < 0",
            replacedBy = "false", fails = "Negative stellar temperature is refused", on = "2026-12-08")
    @RedWitness(member = "CraftLairRule#accepts", at = "!Float.isFinite(member.getSize())",
            replacedBy = "false", fails = "Invalid stellar radius is refused", on = "2026-12-08")
    @RedWitness(member = "CraftLairRule#accepts", at = "if (member.getId() == body.starId()) bound = member;",
            replacedBy = "if (member.getId() == body.starId()) bound = member; else if (member.getTemperature() == 0) return false;",
            fails = "A dark companion does not erase the primary habitat", on = "2026-12-08")
    public void knownZeroEmissionDoesNotEraseAValidLairHabitat() {
        long au = AstronomicalBodyHelper.DISTANCE_UNITS_PER_AU;
        CraftLairRule rule = new CraftLairRule(2 * au, 0.25, populationCapacity(2, 1));
        GalacticCoord address = GalacticCoord.ofSectorLocal(2, 3, 4, 17, 23, 31);
        SystemBody belt = SystemBody.fixedAt(address, SystemBodyKind.ASTEROID_BELT, -1, 7, 2 * au);
        int cases = 0;
        // Each zero factor independently eliminates emission, whatever the other nonnegative factor.
        for (float radius : new float[]{0, 0.25f, 1, 4}) {
            for (int temperature : new int[]{0, 1, AstronomicalBodyHelper.TEMPERATURE_UNITS_PER_SOL,
                    2 * AstronomicalBodyHelper.TEMPERATURE_UNITS_PER_SOL}) {
                if (radius != 0 && temperature != 0) continue;
                StellarBody dark = lairStar(7, radius);
                dark.setTemperature(temperature);
                assertTrue("Known zero emission preserves the habitat " + radius + "/" + temperature,
                        rule.accepts(belt, dark));
                SystemBody unknown = SystemBody.fixedAt(address, SystemBodyKind.ASTEROID_BELT, -1, 99, 2 * au);
                assertFalse("Known darkness cannot supply a missing binding", rule.accepts(unknown, dark));
                StellarBody primary = lairStar(7, 1);
                dark.setId(8);
                dark.setOrbitalDistance(10 * au);
                primary.addSubStar(dark);
                assertTrue("A dark companion does not erase the primary habitat " + radius + "/" + temperature,
                        rule.accepts(belt, primary));
                primary.setSize(4);
                assertFalse("A dark companion cannot hide a bright primary", rule.accepts(belt, primary));
                cases++;
            }
        }
        assertEquals("Both zero factors and their intersection are visited", 7, cases);
        for (float radius : new float[]{-Float.MIN_VALUE, -1, Float.NaN, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY}) {
            assertFalse("Invalid stellar radius is refused " + radius, rule.accepts(belt, lairStar(7, radius)));
        }
        for (int temperature : new int[]{-1, -AstronomicalBodyHelper.TEMPERATURE_UNITS_PER_SOL}) {
            StellarBody invalid = lairStar(7, 1);
            invalid.setTemperature(temperature);
            assertFalse("Negative stellar temperature is refused " + temperature, rule.accepts(belt, invalid));
        }
    }

    /** INV-CRAFT-06: seeded habitat sampling preserves actual named addresses and its configured rate. */
    @Test
    @Pins("INV-CRAFT-06")
    @Regions(of = "INV-CRAFT-06", value = {"zero density", "full density", "seeded density"})
    @RedWitness(member = "CraftLairRule#sites", at = "if (density == 0) return Collections.emptyList();",
            replacedBy = "if (density == 0) density = 1;", fails = "Zero density creates no lairs", on = "2026-12-08")
    @RedWitness(member = "CraftLairRule#sites", at = "draw < density",
            replacedBy = "false", fails = "Full density includes each eligible belt", on = "2026-12-08")
    @RedWitness(member = "CraftLairRule#sites", at = "body.addressAt(0)",
            replacedBy = "body.name()", fails = "Full density includes each eligible belt", on = "2026-12-08")
    @RedWitness(member = "CraftLairRule#sites", at = "CellHash.ofBody(worldSeed, systemAnchor, index, 0x4C414952L)",
            replacedBy = "CellHash.ofBody(0, systemAnchor, index, 0x4C414952L)", fails = "Seeded lair density stays within its sampling bound", on = "2026-12-08")
    public void lairDensityUsesCanonicalSeededBeltDraws() {
        long au = AstronomicalBodyHelper.DISTANCE_UNITS_PER_AU;
        CraftLairRule rule = new CraftLairRule(2 * au, 0.25, populationCapacity(2, 1));
        StellarBody sol = lairStar(7, 1);
        GalacticCoord anchor = GalacticCoord.ofSectorLocal(9, 1, -2, 0, 0, 0);
        GalacticCoord site = GalacticCoord.inZone(anchor.cellKey(), 100000, 2, 0, 0, 17, 23, 31);
        List<SystemBody> bodies = java.util.Collections.singletonList(SystemBody.fixedAt(site, SystemBodyKind.ASTEROID_BELT, -1, 7, 4 * au));
        assertTrue("Zero density creates no lairs", rule.sites(9, anchor, bodies, sol, 0).isEmpty());
        assertEquals("Full density includes each eligible belt", java.util.Collections.singletonList(site), rule.sites(9, anchor, bodies, sol, 1));
        double density = new dev.stannismod.stellurgy.api.StellurgyConfiguration().craftLairDensity;
        // 4096 independent world seeds: the binomial sampling bound is six standard deviations.
        int selected = 0;
        for (int seed = 0; seed < 4096; seed++) {
            List<GalacticCoord> first = rule.sites(seed, anchor, bodies, sol, density);
            assertEquals("Identical universe inputs repeat", first, rule.sites(seed, anchor, bodies, sol, density));
            selected += first.size();
        }
        double expected = 4096 * density;
        double bound = 6 * Math.sqrt(4096 * density * (1 - density));
        assertTrue("Seeded lair density stays within its sampling bound: " + selected + " expected=" + expected,
                Math.abs(selected - expected) <= bound);
        System.out.println("Lair density measurement: " + selected + "/4096 eligible systems at configured default " + density);
    }

    /** INV-CRAFT-06: external stock never becomes a guessed registered craft or authored location. */
    @Test
    @Pins("INV-CRAFT-06")
    @Regions(of = "INV-CRAFT-06", value = {"invalid rule"})
    @RedWitness(member = "CraftLairRule#read", at = "if (!archetypes.get(id).isPresent())",
            replacedBy = "if (Boolean.FALSE)", fails = "Malformed habitat or stock is refused", on = "2026-12-08")
    @RedWitness(member = "CraftLairRule#CraftLairRule", at = "count <= 0",
            replacedBy = "count < 0", fails = "Malformed habitat or stock is refused", on = "2026-12-08")
    @RedWitness(member = "CraftLairRule#read", at = "if (!key.equals(\"minimumStellarDistanceUnits\") && !key.equals(\"maximumStellarIrradianceEarths\") && !key.equals(\"population\"))",
            replacedBy = "if (Boolean.FALSE)", fails = "Malformed habitat or stock is refused", on = "2026-12-08")
    public void malformedLairStockCannotChooseAReplacementCraft() {
        CraftArchetypes definitions = new CraftArchetypes();
        JsonObject craft = description(700);
        craft.addProperty("id", "pack:fixture");
        definitions.register(CraftArchetype.read(craft));
        JsonObject habitat = new JsonObject();
        habitat.addProperty("minimumStellarDistanceUnits", 2L * AstronomicalBodyHelper.DISTANCE_UNITS_PER_AU);
        habitat.addProperty("maximumStellarIrradianceEarths", 0.25);
        JsonObject stock = new JsonObject();
        stock.addProperty("pack:fixture", 3);
        habitat.add("population", stock);
        CraftLairRule valid = CraftLairRule.read(habitat, definitions);
        assertTrue("Valid external stock can inhabit a matching belt", valid.accepts(SystemBody.fixedAt(
                GalacticCoord.ORIGIN, SystemBodyKind.ASTEROID_BELT, -1, 7, 4L * AstronomicalBodyHelper.DISTANCE_UNITS_PER_AU), lairStar(7, 1)));
        List<Consumer<JsonObject>> bad = new ArrayList<>();
        bad.add(json -> json.remove("population"));
        bad.add(json -> json.getAsJsonObject("population").addProperty("pack:unknown", 1));
        bad.add(json -> json.getAsJsonObject("population").addProperty("pack:fixture", 0));
        bad.add(json -> json.getAsJsonObject("population").addProperty("pack:fixture", 1.5));
        bad.add(json -> json.addProperty("minimumStellarDistanceUnits", -1));
        bad.add(json -> json.addProperty("minimumStellarDistanceUnits", "3"));
        bad.add(json -> json.addProperty("maximumStellarIrradianceEarths", 0));
        bad.add(json -> json.addProperty("authoredCoordinate", "0_0_0"));
        for (int index = 0; index < bad.size(); index++) {
            JsonObject malformed = new JsonParser().parse(habitat.toString()).getAsJsonObject();
            bad.get(index).accept(malformed);
            boolean refused = false;
            try { CraftLairRule.read(malformed, definitions); }
            catch (IllegalArgumentException | ArithmeticException expectedFailure) { refused = true; }
            assertTrue("Malformed habitat or stock is refused " + index, refused);
        }
    }

    /** INV-CRAFT-07: repeated discovery and malformed loads cannot erase raids or survivor stock. */
    @Test
    @Pins("INV-CRAFT-07")
    @Regions(of = "INV-CRAFT-07", value = {"new site", "repeat discovery", "saved survivors and losses", "zoned address", "invalid record", "disabled stock"})
    @RedWitness(member = "CraftLairData#discover", at = "if (existing != null) return existing;",
            replacedBy = "", fails = "Repeated discovery preserves losses", on = "2026-12-08")
    @RedWitness(member = "CraftLairData#tick", at = "boolean stockConfigured = enabled && rule.population().keySet().containsAll(lair.population.freshStock().keySet());",
            replacedBy = "boolean stockConfigured = true;", fails = "Stock without a configured rule is disabled", on = "2026-12-08")
    @RedWitness(member = "CraftLairData#readFromNBT", at = "Map<GalacticCoord, Lair> candidate = new LinkedHashMap<>();",
            replacedBy = "Map<GalacticCoord, Lair> candidate = new LinkedHashMap<>(); lairs.clear();", fails = "Refused load keeps the existing lair", on = "2026-12-08")
    @RedWitness(member = "CraftLairData#readFromNBT", at = "candidate.putIfAbsent(site, lair) != null",
            replacedBy = "candidate.putIfAbsent(site, lair) != null && false", fails = "Duplicate lair sites must be refused", on = "2026-12-08")
    @RedWitness(member = "CraftLairData#readSite", at = "throw new IllegalArgumentException(\"invalid craft lair parent frame \" + zone);",
            replacedBy = "return GalacticCoord.ORIGIN;", fails = "Malformed named lair record is refused", on = "2026-12-08")
    @RedWitness(member = "CraftLairData#readSite", at = "if (!canonical.equals(site) || site.localX() != coord.getInteger(\"lx\") || site.localY() != coord.getInteger(\"ly\") || site.localZ() != coord.getInteger(\"lz\"))",
            replacedBy = "if (Boolean.FALSE)", fails = "Malformed named lair record is refused", on = "2026-12-08")
    @RedWitness(member = "CraftLairData#require", at = "if (!in.hasKey(key, type)) throw new IllegalArgumentException(\"missing or mistyped craft lair field \" + key);",
            replacedBy = "", fails = "Malformed named lair record is refused", on = "2026-12-08")
    public void lairRecordsPreserveRaidStateAndRefusePartialReloads() {
        GalacticCoord site = GalacticCoord.inZone("3_4_5", 100000, 2, 0, 0, 17, 23, 31);
        CraftLairData data = new CraftLairData();
        CraftLairData.Lair lair = data.discover(site, populationCapacity(3, 1), 0, 7);
        long loss = lair.population.reserveFresh("pack:a", 0).get().serial;
        lair.population.releaseAsLoss(loss, 0);
        long survivor = lair.population.reserveFresh("pack:b", 0).get().serial;
        NBTTagCompound state = new NBTTagCompound();
        state.setInteger("energy", 77);
        lair.population.foldUntouched(survivor, 0, state);
        data.discover(site, populationCapacity(99, 99), 0, 7);
        assertEquals("Repeated discovery preserves losses", Integer.valueOf(1), data.snapshot().get(0).population.missingStock().get("pack:a"));
        assertEquals("Repeated discovery preserves the authored population", Integer.valueOf(2), data.snapshot().get(0).population.freshStock().get("pack:a"));
        CraftLairData copy = new CraftLairData();
        copy.readFromNBT(data.writeToNBT(new NBTTagCompound()));
        assertEquals("Named zoned site survives the actual codec", site, copy.snapshot().get(0).site);
        assertEquals("Named zoned site retains its scale", site.cellBlocks(), copy.snapshot().get(0).site.cellBlocks());
        assertEquals("Saved lair retains folded resource state", 77, copy.snapshot().get(0).population.foldedSurvivors().get(survivor).survivorState().get().getInteger("energy"));
        copy.tick(new UniverseRegistry(), java.util.Collections.emptyList(), 3, 1, 7);
        assertFalse("Stock without a configured rule is disabled", copy.snapshot().get(0).population.reserveFresh("pack:a", 3).isPresent());
        CraftLairData incoming = new CraftLairData();
        incoming.discover(GalacticCoord.ORIGIN, populationCapacity(1, 1), 0, 7);
        NBTTagCompound invalid = incoming.writeToNBT(new NBTTagCompound());
        NBTTagCompound broken = new NBTTagCompound();
        GalacticCoord.ofSectorLocal(5, 6, 7, 0, 0, 0).writeToNBT(broken);
        invalid.getTagList("lairs", 10).appendTag(broken);
        boolean refused = false;
        try { copy.readFromNBT(invalid); }
        catch (IllegalArgumentException expectedFailure) { refused = true; }
        assertTrue("Malformed lair record is refused", refused);
        assertEquals("Refused load keeps the existing lair", 1, copy.snapshot().size());
        assertEquals("Refused load keeps the existing lair", site, copy.snapshot().get(0).site);
        List<Consumer<NBTTagCompound>> malformedRecords = new ArrayList<>();
        malformedRecords.add(record -> record.removeTag("galacticCoord"));
        malformedRecords.add(record -> record.getCompoundTag("galacticCoord").setString("zone", "not-a-cell"));
        malformedRecords.add(record -> record.getCompoundTag("galacticCoord").removeTag("cw"));
        malformedRecords.add(record -> record.getCompoundTag("galacticCoord").removeTag("sx"));
        malformedRecords.add(record -> record.getCompoundTag("galacticCoord").setInteger("lx", 100000));
        malformedRecords.add(record -> record.removeTag("population"));
        for (int index = 0; index < malformedRecords.size(); index++) {
            NBTTagCompound badSave = data.writeToNBT(new NBTTagCompound());
            malformedRecords.get(index).accept(badSave.getTagList("lairs", 10).getCompoundTagAt(0));
            boolean badRefused = false;
            try { copy.readFromNBT(badSave); }
            catch (IllegalArgumentException expectedFailure) { badRefused = true; }
            assertTrue("Malformed named lair record is refused " + index, badRefused);
            assertEquals("Refused coordinate load preserves existing state", site, copy.snapshot().get(0).site);
        }
        NBTTagCompound duplicate = data.writeToNBT(new NBTTagCompound());
        NBTTagList duplicates = duplicate.getTagList("lairs", 10);
        duplicates.appendTag(duplicates.getCompoundTagAt(0).copy());
        boolean duplicateRefused = false;
        try { copy.readFromNBT(duplicate); }
        catch (IllegalArgumentException expectedFailure) { duplicateRefused = true; }
        assertTrue("Duplicate lair sites must be refused", duplicateRefused);
    }

    /** Instrument: explicit physical stellar inputs, without a global catalogue or world. */
    private StellarBody lairStar(int id, float solarRadius) {
        StellarBody star = new StellarBody();
        star.setId(id);
        star.setSize(solarRadius);
        star.setTemperature(AstronomicalBodyHelper.TEMPERATURE_UNITS_PER_SOL);
        return star;
    }

    /** Instrument: one valid external description, with an explicit test-owned identity. */
    private JsonObject description(int index) {
        JsonObject json = new JsonParser().parse("{"
                + "\"id\":\"pack:craft_" + index + "\","
                + "\"generator\":{\"type\":\"stellurgy:box\",\"width\":17,\"height\":7,\"length\":25,"
                + "\"shellThickness\":1,\"shell\":{\"block\":\"minecraft:iron_block\",\"properties\":{}}},"
                + "\"driver\":\"CORE\",\"parts\":[{\"role\":\"pack:computer\",\"mountClass\":\"stellurgy:block\","
                + "\"count\":1,\"state\":{\"block\":\"stellurgy:advancedflightcomputer\",\"properties\":{\"facing\":\"north\"}},\"tileNbt\":\"{}\"}],"
                + "\"doctrine\":{\"minimumIntervalTicks\":20,\"cadenceTicks\":100,"
                + "\"tolerance\":{\"firstDamageFraction\":0.2,\"secondDamageFraction\":0.4,\"forgivenessFractionPerTick\":0},"
                + "\"partThresholds\":{},\"rungs\":[{\"label\":\"first authored rung\",\"when\":[{\"kind\":\"CLASS\",\"class\":\"RED\"}],"
                + "\"commands\":{\"name\":\"pack:attack\",\"motion\":\"HOLD_CONTACT\",\"rangeBlocks\":75,"
                + "\"weapons\":\"ENGAGE\",\"sensors\":\"ACTIVE\",\"classification\":\"RETAIN\",\"maximumContactAgeTicks\":80}},"
                + "{\"label\":\"otherwise patrol\",\"when\":[],\"commands\":{\"name\":\"pack:patrol\",\"motion\":\"HOLD_POSITION\","
                + "\"rangeBlocks\":0,\"weapons\":\"HOLD_FIRE\",\"sensors\":\"PASSIVE\",\"classification\":\"RETAIN\",\"maximumContactAgeTicks\":0}}]}}")
                .getAsJsonObject();
        json.getAsJsonArray("parts").get(0).getAsJsonObject().addProperty("count", index % 11 + 1);
        json.getAsJsonObject("generator").addProperty("width", index % 49 + 5);
        if (index % 2 != 0) {
            json.addProperty("driver", "CREWED");
            json.addProperty("crewNbt", "{}");
        }
        return json;
    }

    @Test
    @Pins("INV-CRAFT-01")
    @Regions(of = "INV-CRAFT-01", value = {"valid description"})
    @RedWitness(member = "CraftArchetype.Part#Part", at = "count = positive(json, \"count\");", replacedBy = "count = 1;",
            fails = "the authored mount count changed", on = "2026-12-08")
    @RedWitness(member = "CraftArchetype#doctrine(JsonObject)",
            at = "rungs.add(new DecisionLadder.Rung(string(row, \"label\"), predicates, commands(object(row, \"commands\"))));",
            replacedBy = "rungs.add(0, new DecisionLadder.Rung(string(row, \"label\"), predicates, commands(object(row, \"commands\"))));",
            fails = "the authored first rung changed", on = "2026-12-08")
    public void countedEquipmentAndOrderedDoctrineComeFromTheExternalDescription() {
        int nonSingleton = 0;
        for (int index = 0; index < 256; index++) {
            JsonObject input = description(index);
            CraftArchetype parsed = CraftArchetype.read(input);
            assertEquals("external id changed at case=" + index, "pack:craft_" + index, parsed.id);
            assertEquals("external hull width changed at case=" + index, index % 49 + 5, parsed.width);
            assertEquals("the authored mount count changed at case=" + index, index % 11 + 1, parsed.parts.get(0).count);
            if (index % 11 != 0) nonSingleton++;
            assertEquals("the authored first rung changed at case=" + index, "first authored rung", parsed.doctrine.ladder.rungs.get(0).label);
            assertEquals("the authored second rung changed at case=" + index, "otherwise patrol", parsed.doctrine.ladder.rungs.get(1).label);
            assertEquals(DecisionBehaviour.Motion.HOLD_CONTACT, parsed.doctrine.ladder.rungs.get(0).behaviour.motion);
            assertEquals("part state was not retained", "north", parsed.parts.get(0).state.properties.get("facing"));
            input.getAsJsonArray("parts").get(0).getAsJsonObject().getAsJsonObject("state")
                    .getAsJsonObject("properties").addProperty("facing", "south");
            assertEquals("a parsed description must not retain mutable authoring JSON", "north", parsed.parts.get(0).state.properties.get("facing"));
        }
        assertTrue("the count-preservation law must see non-singleton mounts", nonSingleton >= 200);
    }

    @Test
    @Pins("INV-CRAFT-01")
    @Regions(of = "INV-CRAFT-01", value = {"missing field", "unknown field", "invalid quantity", "invalid program"})
    @RedWitness(member = "CraftArchetype#fields",
            at = "if (!accepted.contains(entry.getKey())) throw new IllegalArgumentException(\"unknown field \" + entry.getKey());",
            replacedBy = "", fails = "unknown authoring field must be refused", on = "2026-12-08")
    @RedWitness(member = "CraftArchetype#positive", at = "if (value <= 0) throw new IllegalArgumentException(key + \" must be positive\");",
            replacedBy = "", fails = "invalid authoring quantity must be refused", on = "2026-12-08")
    @RedWitness(member = "CraftArchetype#doctrine(JsonObject)", at = "positive(json, \"minimumIntervalTicks\")",
            replacedBy = "Math.max(2, positive(json, \"minimumIntervalTicks\"))",
            fails = "invalid program must be refused", on = "2026-12-08")
    public void invalidInputsNeverTurnIntoAReplacementCraftOrPolicy() {
        List<Consumer<JsonObject>> unknown = new ArrayList<>();
        unknown.add(json -> json.addProperty("allegiance", "untrusted"));
        unknown.add(json -> json.getAsJsonObject("generator").addProperty("ambientSpawn", true));
        unknown.add(json -> json.getAsJsonArray("parts").get(0).getAsJsonObject().addProperty("script", "untrusted"));
        unknown.add(json -> json.getAsJsonObject("doctrine").addProperty("targetIdentity", "untrusted"));
        unknown.add(json -> json.getAsJsonObject("doctrine").getAsJsonArray("rungs").get(0).getAsJsonObject()
                .getAsJsonObject("commands").addProperty("liveTarget", "untrusted"));
        for (int index = 0; index < unknown.size(); index++) {
            JsonObject input = description(index);
            unknown.get(index).accept(input);
            refuses(input, "unknown authoring field must be refused", index);
        }
        for (String missing : new String[]{"id", "generator", "driver", "parts", "doctrine"}) {
            JsonObject input = description(0);
            input.remove(missing);
            refuses(input, "missing authoring field must be refused: " + missing, 0);
        }
        for (int count : new int[]{0, -1, Integer.MIN_VALUE}) {
            JsonObject input = description(0);
            input.getAsJsonArray("parts").get(0).getAsJsonObject().addProperty("count", count);
            refuses(input, "invalid authoring quantity must be refused", count);
        }
        JsonObject fractional = description(0);
        fractional.getAsJsonObject("generator").addProperty("width", 9.5);
        refuses(fractional, "fractional block dimensions must be refused", 0);
        JsonObject cadence = description(0);
        cadence.getAsJsonObject("doctrine").addProperty("minimumIntervalTicks", 1);
        refuses(cadence, "invalid program must be refused", 0);
        JsonObject route = description(0);
        JsonObject commands = route.getAsJsonObject("doctrine").getAsJsonArray("rungs").get(0).getAsJsonObject().getAsJsonObject("commands");
        commands.addProperty("motion", "ROUTE");
        commands.add("route", new JsonParser().parse("{\"verb\":\"GO_TO\",\"target\":{\"kind\":\"SHIP\",\"identity\":\"untrusted\"}}"));
        refuses(route, "live-subject route must be refused", 0);
    }

    private void refuses(JsonObject input, String message, int index) {
        boolean refused = false;
        try { CraftArchetype.read(input); }
        catch (IllegalArgumentException expected) { refused = true; }
        assertTrue(message + " case=" + index, refused);
    }

    @Test
    @Pins("INV-CRAFT-01")
    @Regions(of = "INV-CRAFT-01", value = {"valid description", "invalid program"})
    @RedWitness(member = "CraftArchetype#route",
            at = "if (!cell.isJsonNull() && frame == null) throw new IllegalArgumentException(\"invalid route cell key\");",
            replacedBy = "", fails = "an invalid cell key must not become an unframed route", on = "2026-12-08")
    public void malformedCellNamesDoNotEraseTheAuthoredReferenceFrame() {
        for (String key : new String[]{"", "0_0", "x_2_3", "1_2_3_4", "9223372036854775808_0_0", "0_1_"}) {
            JsonObject input = description(0);
            JsonObject command = input.getAsJsonObject("doctrine").getAsJsonArray("rungs").get(0).getAsJsonObject().getAsJsonObject("commands");
            command.addProperty("motion", "ROUTE");
            JsonObject route = new JsonParser().parse("{\"verb\":\"GO_TO\",\"target\":{\"kind\":\"REGION\",\"dimension\":0,"
                    + "\"cell\":null,\"x\":10,\"y\":64,\"z\":20}}").getAsJsonObject();
            route.getAsJsonObject("target").addProperty("cell", key);
            command.add("route", route);
            refuses(input, "an invalid cell key must not become an unframed route: " + key, 0);
        }
        for (String key : new String[]{null, "0_0_0", "1_-2_3"}) {
            JsonObject input = description(0);
            JsonObject command = input.getAsJsonObject("doctrine").getAsJsonArray("rungs").get(0).getAsJsonObject().getAsJsonObject("commands");
            command.addProperty("motion", "ROUTE");
            JsonObject route = new JsonParser().parse("{\"verb\":\"GO_TO\",\"target\":{\"kind\":\"REGION\",\"dimension\":0,"
                    + "\"cell\":null,\"x\":10,\"y\":64,\"z\":20}}").getAsJsonObject();
            if (key != null) route.getAsJsonObject("target").addProperty("cell", key);
            command.add("route", route);
            assertNotNull("explicit null and valid logical cells must remain representable: " + key,
                    CraftArchetype.read(input).doctrine.ladder.rungs.get(0).behaviour.route);
        }
    }

    @Test
    @Pins("INV-CRAFT-02")
    @Regions(of = "INV-CRAFT-02", value = {"external file", "code registration", "missing id"})
    @RedWitness(member = "CraftArchetypes#load", at = "definitions.putAll(candidate);", replacedBy = "",
            fails = "external file must reach the same registry", on = "2026-12-08")
    @RedWitness(member = "CraftArchetypes#get", at = "return Optional.ofNullable(definitions.get(id));",
            replacedBy = "return Optional.ofNullable(definitions.getOrDefault(id, definitions.values().stream().findFirst().orElse(null)));",
            fails = "missing id acquired a fallback", on = "2026-12-08")
    public void codeAndAnExternalUtf8FileUseOneRegistryWithoutMissingIdFallbacks() throws Exception {
        CraftArchetypes registry = new CraftArchetypes();
        assertFalse("an empty registry must keep a missing id absent", registry.get("pack:absent").isPresent());
        CraftArchetype code = CraftArchetype.read(description(0));
        registry.register(code);
        Path directory = externalFiles.newFolder("craft-descriptions").toPath();
        JsonObject external = description(1);
        external.getAsJsonObject("doctrine").getAsJsonArray("rungs").get(0).getAsJsonObject().addProperty("label", "patrol \u03c0");
        Files.write(directory.resolve("external.json"), external.toString().getBytes(StandardCharsets.UTF_8));
        registry.load(directory);
        assertTrue("external file must reach the same registry", registry.get("pack:craft_1").isPresent());
        assertSame("code registration was replaced", code, registry.get("pack:craft_0").get());
        assertEquals("external UTF-8 data changed", "patrol \u03c0", registry.get("pack:craft_1").get().doctrine.ladder.rungs.get(0).label);
        for (int index = 2; index < 20; index++) assertFalse("missing id acquired a fallback " + index, registry.get("pack:craft_" + index).isPresent());
    }

    @Test
    @Pins("INV-CRAFT-02")
    @Regions(of = "INV-CRAFT-02", value = {"code registration", "duplicate id", "malformed batch"})
    @RedWitness(member = "CraftArchetypes#load", at = "candidate.putIfAbsent(definition.id, definition)",
            replacedBy = "definitions.putIfAbsent(definition.id, definition)",
            fails = "a refused batch leaked an earlier file", on = "2026-12-08")
    @RedWitness(member = "CraftArchetypes#register",
            at = "if (definitions.containsKey(definition.id)) throw new IllegalArgumentException(\"duplicate craft archetype \" + definition.id);",
            replacedBy = "", fails = "duplicate code registration must be refused", on = "2026-12-08")
    @RedWitness(member = "CraftArchetypes#load", at = "if (candidate.putIfAbsent(definition.id, definition) != null)",
            replacedBy = "if (candidate.putIfAbsent(definition.id, definition) != null && false)",
            fails = "duplicate file id must refuse the batch", on = "2026-12-08")
    public void aBadLaterFileCannotPartiallyInstallTheDirectory() throws Exception {
        CraftArchetypes registry = new CraftArchetypes();
        CraftArchetype code = CraftArchetype.read(description(0));
        registry.register(code);
        Path directory = externalFiles.newFolder("atomic-batch").toPath();
        Files.write(directory.resolve("00-valid.json"), description(1).toString().getBytes(StandardCharsets.UTF_8));
        JsonObject malformed = description(2);
        malformed.addProperty("unknown", true);
        Files.write(directory.resolve("01-invalid.json"), malformed.toString().getBytes(StandardCharsets.UTF_8));
        boolean refused = false;
        try { registry.load(directory); }
        catch (IllegalArgumentException expected) { refused = true; }
        assertTrue("malformed batch must be refused", refused);
        assertFalse("a refused batch leaked an earlier file", registry.get("pack:craft_1").isPresent());
        assertSame("prior code definition changed during a refused load", code, registry.get(code.id).get());
        refused = false;
        try { registry.register(CraftArchetype.read(description(0))); }
        catch (IllegalArgumentException expected) { refused = true; }
        assertTrue("duplicate code registration must be refused", refused);
        Files.write(directory.resolve("01-invalid.json"), description(0).toString().getBytes(StandardCharsets.UTF_8));
        refused = false;
        try { registry.load(directory); }
        catch (IllegalArgumentException expected) { refused = true; }
        assertTrue("duplicate file id must refuse the batch", refused);
        assertEquals("refused loads must retain exactly the original code registration", 1, registry.snapshot().size());
    }
}
