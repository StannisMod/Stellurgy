package dev.stannismod.stellurgy.test.integration;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.stannismod.stellurgy.ship.archetype.CraftArchetype;
import dev.stannismod.stellurgy.ship.archetype.CraftLairData;
import dev.stannismod.stellurgy.ship.archetype.CraftPopulation;
import dev.stannismod.stellurgy.space.GalacticCoord;
import dev.stannismod.stellurgy.ship.archetype.CraftConstruction;
import dev.stannismod.stellurgy.ship.archetype.CraftConstruction.Equipment;
import dev.stannismod.stellurgy.ship.archetype.CraftConstruction.Module;
import dev.stannismod.stellurgy.ship.archetype.CraftConstruction.PlacedBlock;
import dev.stannismod.stellurgy.test.MinecraftBootstrap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.Assert.*;

/** INV-CRAFT-03: external dimensions and native block states meet the generator, without a world or mod boot. */
public class CraftArchetypeJointsTest {
    /** INV-CRAFT-05/07: world persistence and lifecycle routing keep the population's exact identity. */
    @Test
    @Pins({"INV-CRAFT-05", "INV-CRAFT-07"})
    @Regions(of = "INV-CRAFT-05", value = {"physical identity", "queued appearance", "save continuation"})
    @Regions(of = "INV-CRAFT-07", value = {"physical handoff", "physical alias"})
    @RedWitness(member = "CraftLairData#bindShip", at = "lair.population.bindShip(serial, shipId);",
            replacedBy = "", fails = "World owner receives the reserved physical UUID", on = "2026-12-08")
    @RedWitness(member = "CraftLairData#physicalShipNamed", at = "lair.population.shipNamed(sortie.get().serial, shipId);",
            replacedBy = "", fails = "Naming edge reaches the owning population", on = "2026-12-08")
    @RedWitness(member = "CraftLairData#physicalShipLost", at = "lair.population.releaseAsLoss(sortie.get().serial, now);",
            replacedBy = "", fails = "Terminal edge consumes only its own population", on = "2026-12-08")
    @RedWitness(member = "CraftLairData#bindShip", at = "for (CraftPopulation.Sortie sortie : other.population.activeSorties().values()) if (sortie.shipId().filter(shipId::equals).isPresent())",
            replacedBy = "for (CraftPopulation.Sortie sortie : other.population.activeSorties().values()) if (Boolean.FALSE)",
            fails = "A physical UUID cannot join two lairs", on = "2026-12-08")
    @RedWitness(member = "CraftLairData#readFromNBT", at = "sortie.shipId().isPresent() && !ships.add(sortie.shipId().get())",
            replacedBy = "false", fails = "A saved physical alias must refuse the whole world load", on = "2026-12-08")
    public void worldLairsRoutePhysicalEdgesOnlyToTheirAssociatedSortie() {
        Map<String, Integer> stock = new LinkedHashMap<>();
        stock.put("pack:a", 1);
        int handoffs = 0, aliases = 0;
        for (int index = 1; index <= 24; index++) {
            GalacticCoord first = GalacticCoord.ofSectorLocal(index, 2, 3, 17, 23, 31);
            GalacticCoord second = GalacticCoord.ofSectorLocal(index + 1, 2, 3, -17, 23, 31);
            java.util.UUID a = new java.util.UUID(51, index), b = new java.util.UUID(52, index);
            CraftLairData data = new CraftLairData();
            long firstSerial = data.discover(first, stock, 0, 0).population.reserveFresh("pack:a", 0).get().serial;
            long secondSerial = data.discover(second, stock, 0, 0).population.reserveFresh("pack:a", 0).get().serial;
            data.bindShip(first, firstSerial, a);
            assertEquals("World owner receives the reserved physical UUID", Optional.of(a),
                    populationAt(data, first).activeSorties().get(firstSerial).shipId());
            boolean aliasRefused = false;
            try { data.bindShip(second, secondSerial, a); }
            catch (IllegalArgumentException expected) { aliasRefused = true; }
            assertTrue("A physical UUID cannot join two lairs", aliasRefused);
            data.bindShip(second, secondSerial, b);
            NBTTagCompound saved = data.writeToNBT(new NBTTagCompound());
            CraftLairData loaded = new CraftLairData();
            loaded.readFromNBT(saved);
            CraftPopulation owning = populationAt(loaded, first), neighbour = populationAt(loaded, second);
            assertEquals("World codec receives the reserved physical UUID", Optional.of(a), owning.activeSorties().get(firstSerial).shipId());
            assertEquals("World codec receives the queue phase", CraftPopulation.PhysicalState.QUEUED, owning.activeSorties().get(firstSerial).physicalState);
            assertTrue("The named physical edge finds its lair", loaded.physicalShipNamed(a));
            assertEquals("Naming edge reaches the owning population", CraftPopulation.PhysicalState.NAMED, owning.activeSorties().get(firstSerial).physicalState);
            assertEquals("Another lair remains queued", CraftPopulation.PhysicalState.QUEUED, neighbour.activeSorties().get(secondSerial).physicalState);
            assertFalse("An unrelated ship consumes no population", loaded.physicalShipLost(new java.util.UUID(53, index), 0));
            NBTTagCompound duplicate = saved.copy();
            int changed = 0;
            for (net.minecraft.nbt.NBTBase raw : duplicate.getTagList("lairs", 10)) {
                NBTTagCompound row = (NBTTagCompound) raw;
                if (!GalacticCoord.readFromNBT(row).equals(second)) continue;
                row.getCompoundTag("population").getTagList("active", 10).getCompoundTagAt(0).setString("ship", a.toString());
                changed++;
            }
            assertEquals("The alias fixture changes exactly its declared lair", 1, changed);
            boolean invalidSaveRefused = false;
            try { loaded.readFromNBT(duplicate); }
            catch (IllegalArgumentException expected) { invalidSaveRefused = true; }
            assertTrue("A saved physical alias must refuse the whole world load", invalidSaveRefused);
            assertEquals("An alias refusal preserves the existing named state", CraftPopulation.PhysicalState.NAMED,
                    populationAt(loaded, first).activeSorties().get(firstSerial).physicalState);
            aliases++;
            assertTrue("A terminal edge finds its own lair", loaded.physicalShipLost(a, 0));
            assertEquals("Terminal edge consumes only its own population", 0, owning.activeSorties().size());
            assertEquals("Terminal edge records one loss", Integer.valueOf(1), owning.missingStock().get("pack:a"));
            assertEquals("Another lair still owns its active ship", 1, neighbour.activeSorties().size());
            assertFalse("Duplicate terminal edge cannot charge the loss twice", loaded.physicalShipLost(a, 0));
            handoffs++;
        }
        assertEquals(24, handoffs);
        assertEquals(24, aliases);
    }

    /** Instrument: resolve the declared address, independently of a world's iteration order. */
    private CraftPopulation populationAt(CraftLairData data, GalacticCoord site) {
        return data.snapshot().stream().filter(lair -> lair.site.equals(site)).findFirst()
                .orElseThrow(() -> new AssertionError("Missing declared lair " + site)).population;
    }

    /** INV-CRAFT-05/07: the world-owned record hands the complete population to its real codec. */
    @Test
    @Pins({"INV-CRAFT-05", "INV-CRAFT-07"})
    @Regions(of = "INV-CRAFT-05", value = {"save continuation"})
    @Regions(of = "INV-CRAFT-07", value = {"saved survivors and losses", "zoned address"})
    @RedWitness(member = "CraftLairData#writeToNBT", at = "lair.population.writeToNBT()",
            replacedBy = "new CraftPopulation(lair.population.freshStock(), 0, true, 7).writeToNBT()",
            fails = "World save receives folded population state", on = "2026-12-08")
    @RedWitness(member = "CraftLairData#readFromNBT", at = "CraftPopulation.readFromNBT(record.getCompoundTag(\"population\"))",
            replacedBy = "new CraftPopulation(CraftPopulation.readFromNBT(record.getCompoundTag(\"population\")).freshStock(), 0, true, 7)",
            fails = "World save receives folded population state", on = "2026-12-08")
    public void savedLairHandsThePopulationItsSurvivorsAndPartialRefill() {
        Map<String, Integer> stock = new LinkedHashMap<>();
        stock.put("pack:a", 3);
        stock.put("pack:b", 1);
        // Different frames and interval quanta make discarded offsets and partial credit observable.
        for (int period = 4; period <= 19; period++) {
            GalacticCoord site = GalacticCoord.inZone("9_8_7", 100000, period, 1, 0, 17, -23, 31);
            CraftLairData owner = new CraftLairData();
            CraftPopulation population = owner.discover(site, stock, 0, period).population;
            long lost = population.reserveFresh("pack:a", 0).get().serial;
            population.releaseAsLoss(lost, 0);
            population.reserveFresh("pack:a", 0).get();
            long returned = population.reserveFresh("pack:b", 0).get().serial;
            NBTTagCompound survivor = new NBTTagCompound();
            survivor.setInteger("energy", 77);
            population.foldUntouched(returned, 0, survivor);
            population.advance(period - 1);
            CraftLairData loaded = new CraftLairData();
            loaded.readFromNBT(owner.writeToNBT(new NBTTagCompound()));
            CraftPopulation received = loaded.snapshot().get(0).population;
            assertEquals("World save receives folded population state", population.foldedSurvivors().size(), received.foldedSurvivors().size());
            assertEquals("World save preserves the named frame", site, loaded.snapshot().get(0).site);
            assertEquals("World save preserves finite resource state", 77, received.foldedSurvivors().get(returned).survivorState().get().getInteger("energy"));
            for (int tick = period - 1; tick <= period + 2; tick++) {
                population.advance(tick);
                received.advance(tick);
                assertEquals("World save transfers the partial refill", population.freshStock(), received.freshStock());
                assertEquals("World save transfers outstanding losses", population.missingStock(), received.missingStock());
                assertEquals("World save transfers active reservations", population.activeSorties().keySet(), received.activeSorties().keySet());
            }
        }
    }

    @BeforeClass
    public static void vanillaStates() { MinecraftBootstrap.ensure(); }

    /** Five choices per dimension include a one-cell interior, exact capacity, and one more than capacity. */
    @Test
    @Pins("INV-CRAFT-03")
    @Regions(of = "INV-CRAFT-03", value = {"empty load", "interior fit", "full interior", "insufficient interior"})
    @RedWitness(member = "CraftConstruction#box",
            at = "if (chosen == null) throw new IllegalArgumentException(\"box generator could not place a declared module\");",
            replacedBy = "if (chosen == null) continue;", fails = "An overflowing load must be refused", on = "2026-12-08")
    @RedWitness(member = "CraftConstruction#box",
            at = "if (existing != null && !(module.exteriorFace.isPresent() && existing == shell))",
            replacedBy = "if (Boolean.FALSE)", fails = "An overflowing load must be refused", on = "2026-12-08")
    public void interiorPackingPreservesTheWholeLoadOrRefusesIt() {
        int empty = 0, partial = 0, full = 0, overflow = 0;
        for (int width = 3; width <= 7; width++) for (int height = 3; height <= 7; height++)
            for (int length = 3; length <= 7; length++)
                for (int thickness = 1; 2 * thickness < Math.min(width, Math.min(height, length)); thickness++) {
                    CraftArchetype description = description(width, height, length, thickness);
                    int capacity = (width - 2 * thickness) * (height - 2 * thickness) * (length - 2 * thickness);
                    for (int count : new int[]{0, capacity - 1, capacity, capacity + 1}) {
                        List<Equipment> equipment = new ArrayList<>();
                        for (int index = 0; index < count; index++) equipment.add(equipment(description,
                                Collections.singletonMap(BlockPos.ORIGIN, chest("module-" + index)), Optional.empty()));
                        if (count > capacity) {
                            overflow++;
                            try {
                                CraftConstruction.boxGenerator().layout(description, equipment, shell());
                                fail("An overflowing load must be refused: " + width + "/" + height + "/" + length
                                        + " thickness=" + thickness + " modules=" + count);
                            } catch (IllegalArgumentException expected) { /* The complete load cannot fit. */ }
                            continue;
                        }
                        if (count == 0) empty++;
                        else if (count == capacity) full++;
                        else partial++;
                        Map<BlockPos, PlacedBlock> result = CraftConstruction.boxGenerator().layout(description, equipment, shell());
                        verifyInterior(description, count, result);
                    }
                }
        // The 5^3 dimension choices each visit empty/full/overflow at thickness one; 4^3 admits a partial load.
        assertTrue("empty region not reached", empty >= 125);
        assertTrue("full region not reached", full >= 125);
        assertTrue("overflow region not reached", overflow >= 125);
        assertTrue("partial region not reached", partial >= 1);
    }

    /** Opposite normals exercise both signs; three modules contend for each face's cells. */
    @Test
    @Pins("INV-CRAFT-03")
    @Regions(of = "INV-CRAFT-03", value = {"six hull faces"})
    @RedWitness(member = "CraftConstruction#box",
            at = "BlockPos anchor = module.exteriorFace.isPresent() ? surfaceAnchor(module.exteriorFace.get(), x, y, z, w, h, l) : new BlockPos(x - extent.minX, y - extent.minY, z - extent.minZ);",
            replacedBy = "BlockPos anchor = new BlockPos(x - extent.minX, y - extent.minY, z - extent.minZ);",
            fails = "Exterior controller must lie on its named hull face", on = "2026-12-08")
    public void exteriorModulesKeepTheirControllerOnEachNamedFace() {
        int visited = 0;
        for (EnumFacing face : EnumFacing.values()) for (int thickness = 1; thickness <= 2; thickness++) {
            CraftArchetype description = description(7, 8, 9, thickness);
            List<Equipment> equipment = new ArrayList<>();
            for (int index = 0; index < 3; index++) {
                Map<BlockPos, PlacedBlock> footprint = new LinkedHashMap<>();
                footprint.put(BlockPos.ORIGIN, chest("surface-" + index));
                footprint.put(BlockPos.ORIGIN.offset(face.getOpposite()), shell());
                equipment.add(equipment(description, footprint, Optional.of(face)));
            }
            Map<BlockPos, PlacedBlock> result = CraftConstruction.boxGenerator().layout(description, equipment, shell());
            for (int index = 0; index < 3; index++) {
                BlockPos controller = controller(result, "surface-" + index);
                int coordinate = face.getAxis() == EnumFacing.Axis.X ? controller.getX()
                        : face.getAxis() == EnumFacing.Axis.Y ? controller.getY() : controller.getZ();
                int size = face.getAxis() == EnumFacing.Axis.X ? description.width
                        : face.getAxis() == EnumFacing.Axis.Y ? description.height : description.length;
                assertEquals("Exterior controller must lie on its named hull face: " + face + " thickness=" + thickness,
                        face.getAxisDirection() == EnumFacing.AxisDirection.POSITIVE ? size - 1 : 0, coordinate);
                assertSame("Exterior module's inward part must be preserved", Blocks.STONE,
                        result.get(controller.offset(face.getOpposite())).state.getBlock());
            }
            visited++;
        }
        assertEquals("All six normals at both shell thicknesses", 12, visited);
    }

    /** A native multiblock may reserve an empty cell; another module must not fill it. */
    @Test
    @Pins("INV-CRAFT-03")
    @Regions(of = "INV-CRAFT-03", value = {"air reservation"})
    @RedWitness(member = "CraftConstruction#box",
            at = "existing != null && !(module.exteriorFace.isPresent() && existing == shell)",
            replacedBy = "existing != null && existing.state.getBlock() != Blocks.AIR && !(module.exteriorFace.isPresent() && existing == shell)",
            fails = "Reserved air must survive later equipment", on = "2026-12-08")
    public void reservedAirCannotBeOccupiedByLaterEquipment() {
        int visited = 0;
        for (EnumFacing direction : EnumFacing.values()) for (int distance = 1; distance <= 2; distance++) {
            CraftArchetype description = description(7, 7, 7, 1);
            BlockPos reserved = BlockPos.ORIGIN.offset(direction, distance);
            Map<BlockPos, PlacedBlock> footprint = new LinkedHashMap<>();
            footprint.put(BlockPos.ORIGIN, chest("with-cavity"));
            footprint.put(reserved, new PlacedBlock(Blocks.AIR.getDefaultState(), new NBTTagCompound()));
            List<Equipment> equipment = new ArrayList<>();
            equipment.add(equipment(description, footprint, Optional.empty()));
            // Filling the rest of the interior forces the later modules to contend with the reserved cell.
            int capacity = 5 * 5 * 5;
            for (int index = 0; index < capacity - 2; index++) equipment.add(equipment(description,
                    Collections.singletonMap(BlockPos.ORIGIN, chest("later-" + index)), Optional.empty()));
            Map<BlockPos, PlacedBlock> result = CraftConstruction.boxGenerator().layout(description, equipment, shell());
            BlockPos anchor = controller(result, "with-cavity");
            assertSame("Reserved air must survive later equipment: " + direction + " distance=" + distance,
                    Blocks.AIR, result.get(anchor.add(reserved)).state.getBlock());
            for (int index = 0; index < capacity - 2; index++) controller(result, "later-" + index);
            visited++;
        }
        assertEquals("Both signs of three axes, at adjacent and separated cells", 12, visited);
    }

    private void verifyInterior(CraftArchetype description, int count, Map<BlockPos, PlacedBlock> result) {
        int shellCount = description.width * description.height * description.length
                - (description.width - 2 * description.shellThickness) * (description.height - 2 * description.shellThickness)
                * (description.length - 2 * description.shellThickness);
        assertEquals("Interior module preservation: shell plus every distinct module", shellCount + count, result.size());
        for (int index = 0; index < count; index++) {
            BlockPos position = controller(result, "module-" + index);
            int t = description.shellThickness;
            assertTrue("Interior footprint must stay inside the shell: " + position,
                    position.getX() >= t && position.getX() < description.width - t
                            && position.getY() >= t && position.getY() < description.height - t
                            && position.getZ() >= t && position.getZ() < description.length - t);
        }
        for (int x = 0; x < description.width; x++) for (int y = 0; y < description.height; y++)
            for (int z = 0; z < description.length; z++) {
                BlockPos position = new BlockPos(x, y, z);
                int distance = Math.min(Math.min(x, description.width - 1 - x), Math.min(Math.min(y,
                        description.height - 1 - y), Math.min(z, description.length - 1 - z)));
                if (distance < description.shellThickness)
                    assertSame("Interior packing cannot consume the shell", Blocks.STONE, result.get(position).state.getBlock());
            }
    }

    private BlockPos controller(Map<BlockPos, PlacedBlock> result, String name) {
        BlockPos found = null;
        for (Map.Entry<BlockPos, PlacedBlock> entry : result.entrySet())
            if (name.equals(entry.getValue().tileData().getString("CustomName"))) {
                assertNull("A module cannot be duplicated: " + name, found);
                found = entry.getKey();
            }
        assertNotNull("Interior module preservation: missing " + name, found);
        return found;
    }

    private Equipment equipment(CraftArchetype description, Map<BlockPos, PlacedBlock> footprint, Optional<EnumFacing> face) {
        return new Equipment(description.parts.get(0), new Module(footprint, face));
    }

    private PlacedBlock chest(String name) {
        NBTTagCompound tile = new NBTTagCompound();
        tile.setString("CustomName", name);
        return new PlacedBlock(Blocks.CHEST.getDefaultState(), tile);
    }

    private PlacedBlock shell() { return new PlacedBlock(Blocks.STONE.getDefaultState(), new NBTTagCompound()); }

    /** Authoring input for geometry only; its explicitly idle doctrine supplies no layout decision. */
    private CraftArchetype description(int width, int height, int length, int thickness) {
        JsonObject json = new JsonParser().parse("{\"id\":\"test:packing\",\"driver\":\"CORE\","
                + "\"generator\":{\"type\":\"stellurgy:box\",\"width\":3,\"height\":3,\"length\":3,\"shellThickness\":1,"
                + "\"shell\":{\"block\":\"minecraft:stone\",\"properties\":{}}},"
                + "\"parts\":[{\"role\":\"test:cargo\",\"mountClass\":\"stellurgy:block\",\"count\":1,"
                + "\"state\":{\"block\":\"minecraft:chest\",\"properties\":{}},\"tileNbt\":\"{}\"}],"
                + "\"doctrine\":{\"minimumIntervalTicks\":2,\"cadenceTicks\":2,"
                + "\"tolerance\":{\"firstDamageFraction\":0.2,\"secondDamageFraction\":0.4,\"forgivenessFractionPerTick\":0},"
                + "\"partThresholds\":{},\"rungs\":[{\"label\":\"idle\",\"when\":[],\"commands\":{"
                + "\"name\":\"test:idle\",\"motion\":\"RETAIN\",\"rangeBlocks\":0,\"weapons\":\"HOLD_FIRE\","
                + "\"sensors\":\"RETAIN\",\"classification\":\"RETAIN\",\"maximumContactAgeTicks\":0}}]}} ").getAsJsonObject();
        JsonObject shape = json.getAsJsonObject("generator");
        shape.addProperty("width", width);
        shape.addProperty("height", height);
        shape.addProperty("length", length);
        shape.addProperty("shellThickness", thickness);
        return CraftArchetype.read(json);
    }
}
