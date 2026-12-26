package dev.stannismod.stellurgy.test.integration;

import dev.stannismod.stellurgy.client.render.socket.MachineVisualSpec;
import dev.stannismod.stellurgy.client.render.socket.PartBand;
import dev.stannismod.stellurgy.client.render.socket.PartDescriptor;
import dev.stannismod.stellurgy.client.render.socket.PartVisualKey;
import dev.stannismod.stellurgy.client.render.socket.PartVisualResolver;
import dev.stannismod.stellurgy.client.render.socket.PartVisualKeys;
import dev.stannismod.stellurgy.client.render.socket.SocketOccupantResolver;
import dev.stannismod.stellurgy.client.render.socket.SocketPartOutcome;
import dev.stannismod.stellurgy.client.render.socket.SocketSpec;
import dev.stannismod.stellurgy.client.render.socket.SocketSpecValidator;
import dev.stannismod.stellurgy.client.render.socket.TemplateFacts;
import dev.stannismod.stellurgy.client.render.socket.VisualSpecCodec;
import dev.stannismod.stellurgy.libvulpes.block.BlockMeta;
import dev.stannismod.stellurgy.libvulpes.block.BlockMotor;
import dev.stannismod.stellurgy.libvulpes.block.RotatableBlock;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiBlock;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TilePlaceholder;
import dev.stannismod.stellurgy.test.MinecraftBootstrap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.distinct;
import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.frontOffsets;
import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.horizFronts;
import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.lowers;
import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.readRes;
import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.ry;
import static org.junit.Assert.assertTrue;

/**
 * R15 joint tests across the handoffs shared by socket rendering:
 *  - INV-CLR-49: real TilePlaceholder occupant state -> SocketOccupantResolver -> PartVisualKeys ->
 *    PartVisualResolver, compared with the independent literal motor contract table.
 *  - INV-CLR-51: TileMultiBlock.constructionRequirements (via instance structureCell) world cell keys and
 *    BlockMeta block registry ids -> TemplateFacts allowance roles -> SocketSpecValidator.validate,
 *    compared with literal cell formula keys and non-motor allowance behaviour.
 *
 * FML numeric block-id NBT sync over a network channel is outside this bootless integration tier (fresh
 * BlockMotor instances are not registered in Block.REGISTRY); that sync path is pinned by INV-CLR-55 on a
 * booted client. What this class pins is the shared code handoff every client frame executes.
 */
public class SocketCompositionJointsTest {

    @Before
    public void bootstrap() {
        MinecraftBootstrap.ensure();
    }

    @Test
    @Pins("INV-CLR-49")
    @RedWitness(member = "PartVisualKeys#fromBlockState", verdict = "V_PLACEHOLDER_HANDOFF_ORACLE",
            note = "dropped domain in fromBlockState handoff by using ResourceLocation.getResourcePath() instead of toString()", fails = "V_PLACEHOLDER_HANDOFF_ORACLE", on = "2026-12-25")
    public void placeholderOccupantHandoffResolvesExactTierModel() {
        List<String> failed = new ArrayList<String>();
        boolean jointOk = true;

        List<PartDescriptor> parts = VisualSpecCodec.parseSocketFragment(readRes("assets/stellurgy/machine_visuals/fragments/motor_cell.json")).getParts();
        PartVisualResolver resolver = new PartVisualResolver(parts);

        // Deliberately non-production timeMultiplier values (and reordered) to prove F7 ignores timeMultiplier.
        float[] timeMults = {1.0f, 0.25f, 7.5f, 0.125f};
        String[] low = lowers();
        int[] expectedTris = {168, 192, 184, 188};

        List<BlockMotor> motors = new ArrayList<BlockMotor>();
        for (int i = 0; i < 4; i++) {
            BlockMotor m = new BlockMotor(Material.IRON, timeMults[i]);
            m.setRegistryName("libvulpes", low[i]);
            motors.add(m);
        }

        String machineId = "stellurgy:cuttingmachine";
        SocketSpec socket = new SocketSpec("drive.0", "CHASSIS", new int[]{0, 0, 1}, new double[]{1, 0, 0},
                new double[]{0, 0, 1}, new double[]{0, 1, 0}, "CELL",
                new double[]{0, 0, 0}, new double[]{1, 1, 1}, Arrays.asList("motor"));
        BlockPos controllerPos = new BlockPos(40, 70, -12);
        BlockPos cellPos = new BlockPos(41, 70, -11);

        // 1. All 4 real motor tiers x 4 horizontal facings through real TilePlaceholder state.
        EnumFacing[] facings = {EnumFacing.NORTH, EnumFacing.SOUTH, EnumFacing.WEST, EnumFacing.EAST};
        for (int i = 0; i < 4; i++) {
            for (EnumFacing facing : facings) {
                try {
                    IBlockState st = motors.get(i).getDefaultState().withProperty(RotatableBlock.FACING, facing);
                    TilePlaceholder tp = new TilePlaceholder();
                    tp.setPos(cellPos);
                    tp.setReplacedBlockState(st);
                    tp.setMasterBlock(controllerPos);

                    PartVisualKey directKey = PartVisualKeys.fromBlockState(tp.getReplacedState());
                    boolean keyOk = ("libvulpes:" + low[i]).equals(directKey.getRegistryId())
                            && ("facing=" + facing.getName()).equals(directKey.getVariant());

                    boolean isPh = tp != null;
                    boolean masterOk = controllerPos.equals(tp.getMasterPos());
                    SocketPartOutcome outcome = SocketOccupantResolver.resolve(machineId, socket,
                            isPh, masterOk, tp.getReplacedState(), resolver);

                    String expectedModel = "libvulpes:models/block/models/" + low[i] + ".obj";
                    boolean outcomeOk = outcome.isSuccess()
                            && expectedModel.equals(outcome.getModel())
                            && outcome.getBand() == PartBand.values()[i]
                            && outcome.getExpectedTriangles() == expectedTris[i]
                            && machineId.equals(outcome.getMachineId())
                            && "drive.0".equals(outcome.getSocketId())
                            && outcome.getKey() != null
                            && ("libvulpes:" + low[i]).equals(outcome.getKey().getRegistryId())
                            && ("facing=" + facing.getName()).equals(outcome.getKey().getVariant());
                    if (!keyOk || !outcomeOk) {
                        jointOk = false;
                    }
                } catch (RuntimeException e) {
                    jointOk = false;
                }
            }
        }

        // 2. timeMultiplier never changes key or model for same registry id and facing.
        try {
            BlockMotor tinyTm = new BlockMotor(Material.IRON, 0.01f);
            tinyTm.setRegistryName("libvulpes", "advancedmotor");
            BlockMotor hugeTm = new BlockMotor(Material.IRON, 99f);
            hugeTm.setRegistryName("libvulpes", "advancedmotor");
            SocketPartOutcome a = SocketOccupantResolver.resolve(machineId, socket, true, true,
                    tinyTm.getDefaultState().withProperty(RotatableBlock.FACING, EnumFacing.SOUTH), resolver);
            SocketPartOutcome b = SocketOccupantResolver.resolve(machineId, socket, true, true,
                    hugeTm.getDefaultState().withProperty(RotatableBlock.FACING, EnumFacing.SOUTH), resolver);
            if (!a.isSuccess() || !b.isSuccess() || !a.getModel().equals(b.getModel())
                    || !"libvulpes:models/block/models/advancedmotor.obj".equals(a.getModel())) {
                jointOk = false;
            }
        } catch (RuntimeException e) {
            jointOk = false;
        }

        // 3. Absence / non-owner / non-motor / undeclared-variant paths return explicit failure with no stand-in model.
        try {
            IBlockState v0State = motors.get(0).getDefaultState().withProperty(RotatableBlock.FACING, EnumFacing.NORTH);
            TilePlaceholder tp = new TilePlaceholder();
            tp.setPos(cellPos);
            tp.setReplacedBlockState(v0State);
            tp.setMasterBlock(controllerPos);

            // Placeholder of a DIFFERENT controller (master does not match this machine): nothing drawn.
            BlockPos otherController = new BlockPos(90, 70, -12);
            tp.setMasterBlock(otherController);
            boolean masterMatchesOther = controllerPos.equals(tp.getMasterPos());
            SocketPartOutcome otherMaster = SocketOccupantResolver.resolve(machineId, socket, true,
                    masterMatchesOther, tp.getReplacedState(), resolver);
            if (otherMaster.isSuccess() || otherMaster.getModel() != null
                    || otherMaster.getReasonCode() == null || otherMaster.getReasonCode().trim().isEmpty()) {
                jointOk = false;
            }

            // Detached master (setIncomplete -> getMasterPos() null).
            tp.setMasterBlock(controllerPos);
            tp.setIncomplete();
            boolean masterAfterDetach = tp.getMasterPos() != null && controllerPos.equals(tp.getMasterPos());
            SocketPartOutcome detached = SocketOccupantResolver.resolve(machineId, socket, true,
                    masterAfterDetach, tp.getReplacedState(), resolver);
            if (detached.isSuccess() || detached.getModel() != null) {
                jointOk = false;
            }

            // Missing placeholder tile (isPlaceholder = false) -> empty/unresolved non-success.
            SocketPartOutcome noTile = SocketOccupantResolver.resolve(machineId, socket, false,
                    false, null, resolver);
            if (noTile.isSuccess() || noTile.getModel() != null || noTile.getReasonCode() == null) {
                jointOk = false;
            }

            // AIR replaced state on matching placeholder -> non-success with null model and EMPTY_OCCUPANT code.
            tp.setMasterBlock(controllerPos);
            tp.setReplacedBlockState(Blocks.AIR.getDefaultState());
            SocketPartOutcome airOut = SocketOccupantResolver.resolve(machineId, socket, true,
                    controllerPos.equals(tp.getMasterPos()), tp.getReplacedState(), resolver);
            if (airOut.isSuccess() || airOut.getModel() != null
                    || !SocketPartOutcome.REASON_EMPTY_OCCUPANT.equals(airOut.getReasonCode())) {
                jointOk = false;
            }

            // Non-motor block (IRON_BLOCK) -> failed with reason and null model, NOT an empty-occupant code.
            tp.setReplacedBlockState(Blocks.IRON_BLOCK.getDefaultState());
            SocketPartOutcome nonMotor = SocketOccupantResolver.resolve(machineId, socket, true,
                    controllerPos.equals(tp.getMasterPos()), tp.getReplacedState(), resolver);
            if (nonMotor.isSuccess() || nonMotor.getModel() != null
                    || nonMotor.getReasonCode() == null || nonMotor.getReasonCode().trim().isEmpty()
                    || SocketPartOutcome.REASON_EMPTY_OCCUPANT.equals(nonMotor.getReasonCode())) {
                jointOk = false;
            }

        } catch (RuntimeException e) {
            jointOk = false;
        }

        if (!jointOk) {
            failed.add("V_PLACEHOLDER_HANDOFF_ORACLE");
        }
        assertTrue("INV-CLR-49 placeholder joint failures: " + distinct(failed), failed.isEmpty());
    }

    private final class Host extends TileMultiBlock {
        private final Object[][][] structure;

        Host(Object[][][] structure) {
            this.structure = structure;
        }

        @Override
        public Object[][][] getStructure() {
            return structure;
        }
    }

    @Test
    @Pins("INV-CLR-51")
    @RedWitness(member = "TileMultiBlock#constructionRequirements", verdict = "V_JOINT_CELL_HANDOFF",
            note = "shifted structureCell output by +1 on x inside constructionRequirements handoff away from structureCellPosition", fails = "V_JOINT_CELL_HANDOFF", on = "2026-12-25")
    public void constructionRequirementsAndValidatorShareCellFormula() {
        List<String> failed = new ArrayList<String>();
        boolean jointOk = true;
        try {
            List<PartDescriptor> parts = VisualSpecCodec.parseSocketFragment(readRes("assets/stellurgy/machine_visuals/fragments/motor_cell.json")).getParts();
            Set<String> motorIds = new HashSet<String>();
            for (PartDescriptor d : parts) {
                if ("motor".equals(d.getRole())) {
                    motorIds.add(d.getId());
                }
            }

            BlockMotor motorV0 = new BlockMotor(Material.IRON, 1.0f);
            motorV0.setRegistryName("libvulpes", "motor");
            BlockMotor motorV1 = new BlockMotor(Material.IRON, 1.0f);
            motorV1.setRegistryName("libvulpes", "advancedmotor");
            Block plainBlock = new Block(Material.IRON);
            plainBlock.setRegistryName("testmod_joint", "plain_plate");
            RotatableBlock controllerBlock = new RotatableBlock(Material.IRON);
            controllerBlock.setRegistryName("testmod_joint", "joint_controller");

            Object[][][] structure = new Object[][][]{{{ // y = 0 layer: [z][x]
                    null, 'c', plainBlock
            }, {
                    new Block[]{motorV0, motorV1}, null, null
            }}};
            // Cells: (1,0,0) = 'c' offset; (2,0,0) = plain non-motor Block; (0,0,1) = motor Block[].
            Host host = new Host(structure);
            BlockPos controllerPos = new BlockPos(37, 71, -19);
            host.setPos(controllerPos);

            // Template layout checks in test's own scan of 'c'.
            int[] cPos = null;
            for (int y = 0; y < 1; y++) {
                for (int z = 0; z < 2; z++) {
                    for (int x = 0; x < 3; x++) {
                        if (structure[y][z][x] instanceof Character && (Character) structure[y][z][x] == 'c') {
                            cPos = new int[]{x, y, z};
                        }
                    }
                }
            }
            if (cPos == null) {
                jointOk = false;
                cPos = new int[]{1, 0, 0};
            }

            dev.stannismod.stellurgy.libvulpes.util.Vector3F<Integer> publicOffset = host.getControllerOffset();
            if (publicOffset == null || publicOffset.x != cPos[0] || publicOffset.y != cPos[1] || publicOffset.z != cPos[2]) {
                jointOk = false;
            }

            EnumFacing[] fronts = horizFronts();
            for (EnumFacing front : fronts) {
                int fx = frontOffsets(front)[0], fz = frontOffsets(front)[1];
                double yaw = (fx == 1 ? 180 : 0) + fz * 90.0;
                IBlockState controllerState = controllerBlock.getDefaultState().withProperty(RotatableBlock.FACING, front);

                Map<BlockPos, List<BlockMeta>> reqs = host.constructionRequirements(controllerState);

                // Expected world positions for the 3 non-null cells via literal contract formula from controllerPos.
                int[] nonNullCells = {1, 0, 0, 2, 0, 0, 0, 0, 1};
                Set<BlockPos> expectedWorldKeys = new HashSet<BlockPos>();
                for (int ci = 0; ci < nonNullCells.length; ci += 3) {
                    int tx = nonNullCells[ci], ty = nonNullCells[ci + 1], tz = nonNullCells[ci + 2];
                    expectedWorldKeys.add(literalWorldPos(controllerPos, tx, ty, tz, cPos, fx, fz));
                }
                if (reqs.size() != expectedWorldKeys.size() || !reqs.keySet().equals(expectedWorldKeys)) {
                    jointOk = false;
                }

                // Build TemplateFacts allowance roles from constructionRequirements BlockMeta registry ids.
                Map<String, List<String>> rolesByCell = new HashMap<String, List<String>>();
                for (int tx = 0; tx < 3; tx++) {
                    for (int ty = 0; ty < 1; ty++) {
                        for (int tz = 0; tz < 2; tz++) {
                            BlockPos wp = literalWorldPos(controllerPos, tx, ty, tz, cPos, fx, fz);
                            List<BlockMeta> allowed = reqs.get(wp);
                            List<String> roles = new ArrayList<String>();
                            boolean hasMotor = false;
                            if (allowed != null) {
                                for (BlockMeta bm : allowed) {
                                    Block b = bm.getBlock();
                                    ResourceLocation rn = b == null ? null : b.getRegistryName();
                                    String id = rn == null ? null : rn.toString();
                                    if (id != null && motorIds.contains(id)) {
                                        hasMotor = true;
                                    }
                                }
                            }
                            roles.add(hasMotor ? "motor" : "hatch");
                            rolesByCell.put(tx + "," + ty + "," + tz, roles);
                        }
                    }
                }

                TemplateFacts facts = new TemplateFacts(3, 1, 2, cPos, rolesByCell,
                        new double[]{0.5, 0, 0.5}, new double[]{-0.5, 0, -1.5});

                // Clean socket on motor cell [0,0,1] with envelope placed exactly on cell model box.
                SocketSpec cleanSocket = socketOnTemplateCell("drive.0", new int[]{0, 0, 1}, cPos, fx, fz, yaw);
                MachineVisualSpec cleanSpec = new MachineVisualSpec(1, "testmod_joint:joint_controller",
                        "Hull", Arrays.asList(cleanSocket));
                List<String> cleanProblems = SocketSpecValidator.validate(cleanSpec, facts, front, yaw);
                BlockPos cleanSocketWorld = literalWorldPos(controllerPos, 0, 0, 1, cPos, fx, fz);
                boolean cleanAllowedHasMotor = false;
                List<BlockMeta> cleanAllowed = reqs.get(cleanSocketWorld);
                if (cleanAllowed != null) {
                    for (BlockMeta bm : cleanAllowed) {
                        ResourceLocation rn = bm.getBlock().getRegistryName();
                        if (rn != null && motorIds.contains(rn.toString())) {
                            cleanAllowedHasMotor = true;
                        }
                    }
                }
                if (!cleanProblems.isEmpty() || !cleanAllowedHasMotor) {
                    jointOk = false;
                }

                // Non-motor cell [2,0,0] (plain_plate): same envelope placement on its cell, must be refused by id+reason.
                SocketSpec badSocket = socketOnTemplateCell("socket.plain", new int[]{2, 0, 0}, cPos, fx, fz, yaw);
                MachineVisualSpec badSpec = new MachineVisualSpec(1, "testmod_joint:joint_controller",
                        "Hull", Arrays.asList(badSocket));
                List<String> badProblems = SocketSpecValidator.validate(badSpec, facts, front, yaw);
                boolean namedRejection = false;
                for (String p : badProblems) {
                    if (p != null && p.startsWith("socket.plain:") && p.contains("motor")) {
                        namedRejection = true;
                    }
                }
                BlockPos plainWorld = literalWorldPos(controllerPos, 2, 0, 0, cPos, fx, fz);
                boolean plainHasMotorInReqs = false;
                List<BlockMeta> plainAllowed = reqs.get(plainWorld);
                if (plainAllowed != null) {
                    for (BlockMeta bm : plainAllowed) {
                        ResourceLocation rn = bm.getBlock().getRegistryName();
                        if (rn != null && motorIds.contains(rn.toString())) {
                            plainHasMotorInReqs = true;
                        }
                    }
                }
                if (badProblems.isEmpty() || !namedRejection || plainHasMotorInReqs || plainAllowed == null
                        || plainAllowed.isEmpty()) {
                    jointOk = false;
                }
            }
        } catch (RuntimeException e) {
            jointOk = false;
        }

        if (!jointOk) {
            failed.add("V_JOINT_CELL_HANDOFF");
        }
        assertTrue("INV-CLR-51 construction joint failures: " + distinct(failed), failed.isEmpty());
    }

    private static BlockPos literalWorldPos(BlockPos controllerPos, int x, int y, int z, int[] offset, int fx, int fz) {
        return new BlockPos(controllerPos.getX() + (x - offset[0]) * fz - (z - offset[2]) * fx,
                controllerPos.getY() - y + offset[1],
                controllerPos.getZ() - (x - offset[0]) * fx - (z - offset[2]) * fz);
    }

    private static SocketSpec socketOnTemplateCell(String id, int[] cell, int[] offset, int fx, int fz, double yaw) {
        double[] t0 = {0.5, 0, 0.5}, t1 = {-0.5, 0, -1.5};
        double cmx = (cell[0] - offset[0]) * (double) fz - (cell[2] - offset[2]) * (double) fx;
        double cmy = -cell[1] + offset[1];
        double cmz = -(cell[0] - offset[0]) * (double) fx - (cell[2] - offset[2]) * (double) fz;
        double[] mMin = {1e9, 1e9, 1e9};
        for (int dx = 0; dx < 2; dx++) {
            for (int dy = 0; dy < 2; dy++) {
                for (int dz = 0; dz < 2; dz++) {
                    double[] w = {cmx + dx, cmy + dy, cmz + dz};
                    double[] r = ry(-yaw, new double[]{w[0] - t0[0], w[1] - t0[1], w[2] - t0[2]});
                    double[] mp = {r[0] - t1[0], r[1] - t1[1], r[2] - t1[2]};
                    for (int a = 0; a < 3; a++) {
                        mMin[a] = Math.min(mMin[a], mp[a]);
                    }
                }
            }
        }
        return new SocketSpec(id, "CHASSIS", cell, mMin, new double[]{0, 0, 1}, new double[]{0, 1, 0},
                "CELL", new double[]{0, 0, 0}, new double[]{1, 1, 1}, Arrays.asList("motor"));
    }
}
