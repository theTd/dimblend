package dimblend.experience.compat.sable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayDeque;
import java.util.Deque;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

class VoidFitVoxelizerTest {

    @Test
    void positiveZAboveBuildHeightIsNotClampedByWorldY() {
        // 格心严格对齐：1x1x1 方块只占自身 1 格，且超高正 Z 不被 maxY 截断
        LongOpenHashSet aligned = new LongOpenHashSet();
        VoidFitVoxelizer.addCoveredCells(aligned, 8.5, -59.5, 9_770_449.5,
                0.5, 0.5, 0.5, -64, 319);
        assertEquals(1, aligned.size());
        assertTrue(aligned.contains(BlockPos.asLong(8, -60, 9_770_449)));

        // 半格跨界：三轴均跨越格边界，覆盖 2x2x2 = 8 格且高 Z 仍不被 maxY 截断
        LongOpenHashSet straddling = new LongOpenHashSet();
        VoidFitVoxelizer.addCoveredCells(straddling, 8.0, -59.0, 9_770_450.0,
                0.5, 0.5, 0.5, -64, 319);
        assertEquals(8, straddling.size());
        assertTrue(straddling.contains(BlockPos.asLong(7, -60, 9_770_449)));
        assertTrue(straddling.contains(BlockPos.asLong(8, -59, 9_770_450)));
    }

    @Test
    void worldYStillClampsVerticalCoverage() {
        LongOpenHashSet out = new LongOpenHashSet();
        VoidFitVoxelizer.addCoveredCells(out, 0.0, 319.5, 0.0,
                0.0, 2.0, 0.0, -64, 319);

        assertEquals(3, out.size());
        assertTrue(out.contains(BlockPos.asLong(0, 317, 0)));
        assertTrue(out.contains(BlockPos.asLong(0, 319, 0)));

        // 完全超出世界高度上限/下限时返回空集（不得钳到边界格）
        LongOpenHashSet aboveMax = new LongOpenHashSet();
        VoidFitVoxelizer.addCoveredCells(aboveMax, 0.5, 325.5, 0.5, 0.5, 0.5, 0.5, -64, 319);
        assertTrue(aboveMax.isEmpty());

        LongOpenHashSet belowMin = new LongOpenHashSet();
        VoidFitVoxelizer.addCoveredCells(belowMin, 0.5, -70.5, 0.5, 0.5, 0.5, 0.5, -64, 319);
        assertTrue(belowMin.isEmpty());
    }

    @Test
    void mirrorSymmetryAcrossOriginAndBlockBoundaries() {
        // 对任意中心 w，(-w) 覆盖的格集必须是 (+w) 沿原点做格镜像 (i <-> -1 - i) 后的完全一致集合
        double[] samples = {
                0.0, 0.01, 0.14, 0.15, 0.16, 0.35, 0.49, 0.50, 0.51,
                0.64, 0.65, 0.66, 0.85, 0.99, 1.0, 3.45, 3.50, 3.55, 4.47, 4.53
        };
        double[] halfExtents = {0.5, 0.6124, 0.7071, 0.8660, 1.0};
        for (double h : halfExtents) {
            for (double w : samples) {
                LongOpenHashSet pos = new LongOpenHashSet();
                LongOpenHashSet neg = new LongOpenHashSet();
                VoidFitVoxelizer.addCoveredCells(pos, 0.5, 64.5, w, 0.5, 0.5, h, -64, 319);
                VoidFitVoxelizer.addCoveredCells(neg, 0.5, 64.5, -w, 0.5, 0.5, h, -64, 319);

                LongOpenHashSet mirrored = new LongOpenHashSet();
                for (long cell : pos) {
                    mirrored.add(BlockPos.asLong(
                            BlockPos.getX(cell),
                            BlockPos.getY(cell),
                            -1 - BlockPos.getZ(cell)));
                }
                assertEquals(mirrored, neg,
                        "Z coverage must be strictly mirror-symmetric at w=" + w + ", h=" + h);
            }
        }
    }

    @Test
    void madokoSymmetricOverhangAndRoadbedEdgeRegression() {
        // 复现 2027-01-01 实机四图场景：路基 z=-3..+3（世界 [-3, +4]），北水沟 z=-4/-5，南水沟 z=+4/+5；
        // 物理转向架弹簧微沉 dy=-0.05、略向北偏 dz=-0.05（仍在 COVER_INSET=0.15 内）
        double dy = -0.05;
        double dz = -0.05;

        // 1) 压在北侧路基边缘 z=-3、y=64 上的座椅/车厢边块：不得向 z=-4 或 y=63 溢出挖水坑
        LongOpenHashSet roadbedEdge = new LongOpenHashSet();
        VoidFitVoxelizer.addCoveredCells(roadbedEdge, 64642.5, 64.5 + dy, -2.5 + dz,
                0.5, 0.5, 0.5, -64, 319);
        assertEquals(1, roadbedEdge.size());
        assertTrue(roadbedEdge.contains(BlockPos.asLong(64642, 64, -3)));
        assertFalse(roadbedEdge.contains(BlockPos.asLong(64642, 63, -4)));
        assertFalse(roadbedEdge.contains(BlockPos.asLong(64642, 64, -4)));

        // 2) 北侧外挑钢块 z=-4 与南侧外挑钢块 z=+4：双侧严格对称，各只占 1 列水（不得在北侧多空 z=-5）
        LongOpenHashSet northOverhang = new LongOpenHashSet();
        VoidFitVoxelizer.addCoveredCells(northOverhang, 64642.5, 64.5 + dy, -3.5 + dz,
                0.5, 0.5, 0.5, -64, 319);
        assertEquals(1, northOverhang.size());
        assertTrue(northOverhang.contains(BlockPos.asLong(64642, 64, -4)));
        assertFalse(northOverhang.contains(BlockPos.asLong(64642, 64, -5)));

        LongOpenHashSet southOverhang = new LongOpenHashSet();
        VoidFitVoxelizer.addCoveredCells(southOverhang, 64642.5, 64.5 + dy, 4.5 + dz,
                0.5, 0.5, 0.5, -64, 319);
        assertEquals(1, southOverhang.size());
        assertTrue(southOverhang.contains(BlockPos.asLong(64642, 64, 4)));
        assertFalse(southOverhang.contains(BlockPos.asLong(64642, 64, 5)));
    }

    @Test
    void tinyScaledBlockAlwaysCoversOwnCell() {
        // 兼容 SableLavaMeltGameTests.scaledVehicleColumnGetsSealCell（scale=0.01 -> h=0.005 < COVER_INSET）
        LongOpenHashSet out = new LongOpenHashSet();
        VoidFitVoxelizer.addCoveredCells(out, 1.49, 2.51, -3.01,
                0.005, 0.005, 0.005, -64, 319);
        assertEquals(1, out.size());
        assertTrue(out.contains(VoidFitVoxelizer.ownBlockCell(1.49, 2.51, -3.01)));

        // 临界 h = COVER_INSET + 1e-16 落在整数中心：防 ULP 坍缩为空集
        LongOpenHashSet boundary = new LongOpenHashSet();
        VoidFitVoxelizer.addCoveredCells(boundary, 3.0, 64.0, -4.0,
                VoidFitVoxelizer.COVER_INSET + 1.0E-16,
                VoidFitVoxelizer.COVER_INSET + 1.0E-16,
                VoidFitVoxelizer.COVER_INSET + 1.0E-16, -64, 319);
        assertEquals(1, boundary.size());
        assertTrue(boundary.contains(BlockPos.asLong(3, 64, -4)));
    }

    @Test
    void rotatedHollowShellRemainsSixConnectedWatertight() {
        // 7x7x7 单格厚中空壳体在各种偏航/俯仰/横滚角与亚格平移下，6 连通水流绝不可渗出壳外
        double[][] eulerDegrees = {
                {0, 0, 0},
                {5, 0, 0},
                {15, 0, 0},
                {30, 0, 0},
                {45, 0, 0},
                {22.5, 15, 0},
                {37, 23, 19},
                {45, 35.264, 45}
        };
        double[][] translations = {
                {0.0, 0.0, 0.0},
                {0.14, 0.86, 0.05},
                {0.5, 0.5, 0.5},
                {0.33, 0.67, 0.19}
        };
        for (double[] angles : eulerDegrees) {
            double[][] r = rotationYXZ(
                    Math.toRadians(angles[0]),
                    Math.toRadians(angles[1]),
                    Math.toRadians(angles[2]));
            double hx = 0.5 * (Math.abs(r[0][0]) + Math.abs(r[0][1]) + Math.abs(r[0][2]));
            double hy = 0.5 * (Math.abs(r[1][0]) + Math.abs(r[1][1]) + Math.abs(r[1][2]));
            double hz = 0.5 * (Math.abs(r[2][0]) + Math.abs(r[2][1]) + Math.abs(r[2][2]));
            for (double[] t : translations) {
                LongOpenHashSet covered = new LongOpenHashSet();
                for (int px = -3; px <= 3; px++) {
                    for (int py = -3; py <= 3; py++) {
                        for (int pz = -3; pz <= 3; pz++) {
                            if (Math.abs(px) < 3 && Math.abs(py) < 3 && Math.abs(pz) < 3) {
                                continue;
                            }
                            double cx = px + 0.5;
                            double cy = py + 0.5;
                            double cz = pz + 0.5;
                            double wx = r[0][0] * cx + r[0][1] * cy + r[0][2] * cz + t[0];
                            double wy = r[1][0] * cx + r[1][1] * cy + r[1][2] * cz + t[1];
                            double wz = r[2][0] * cx + r[2][1] * cy + r[2][2] * cz + t[2];
                            VoidFitVoxelizer.addCoveredCells(covered, wx, wy, wz, hx, hy, hz, -64, 319);
                        }
                    }
                }
                int sx = (int) Math.floor(r[0][0] * 0.5 + r[0][1] * 0.5 + r[0][2] * 0.5 + t[0]);
                int sy = (int) Math.floor(r[1][0] * 0.5 + r[1][1] * 0.5 + r[1][2] * 0.5 + t[1]);
                int sz = (int) Math.floor(r[2][0] * 0.5 + r[2][1] * 0.5 + r[2][2] * 0.5 + t[2]);
                long start = BlockPos.asLong(sx, sy, sz);
                assertFalse(covered.contains(start), "interior center must remain hollow");
                assertFalse(canEscapeShell(covered, start, 8),
                        "water leaked through 1-block shell at angles=("
                                + angles[0] + "," + angles[1] + "," + angles[2]
                                + ") t=(" + t[0] + "," + t[1] + "," + t[2] + ")");
            }
        }
    }

    @Test
    void sealOnlyCellSkipsNonLavaFluidEvictionButAllowsLava() throws Exception {
        assertTrue(VoidFitApplier.shouldEvictFluid(false, false), "real hull cell must evict water");
        assertTrue(VoidFitApplier.shouldEvictFluid(false, true), "real hull cell must handle lava");
        assertFalse(VoidFitApplier.shouldEvictFluid(true, false),
                "G6 seal-only cell must not evict water beneath overhangs");
        assertTrue(VoidFitApplier.shouldEvictFluid(true, true),
                "G6 seal-only cell must still evict lava below column top");

        // 接线合同：确保 placeVoid / refit / placeInChunk 确实接入 shouldEvictFluid 与 sealOnly 归属判定
        java.nio.file.Path moduleRoot = java.nio.file.Path.of("").toAbsolutePath();
        if (!java.nio.file.Files.exists(moduleRoot.resolve("src/main/resources/dimblend_experience.mixins.json"))) {
            moduleRoot = moduleRoot.resolve("dimblend-experience");
        }
        String applierSrc = java.nio.file.Files.readString(
                moduleRoot.resolve("src/main/java/dimblend/experience/compat/sable/VoidFitApplier.java"),
                java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(applierSrc.contains("!shouldEvictFluid(sealOnly, isLava)"),
                "placeVoid must gate fluid eviction through shouldEvictFluid(sealOnly, isLava)");
        assertTrue(applierSrc.contains("tracker.isRealTargetOfOtherVehicle(self, cell)"),
                "refit must check other vehicles' real targets before treating a cell as sealOnly");
        assertTrue(applierSrc.contains("tracker.isSealOnlyForAllVehicles(cell)"),
                "placeInChunk must check isSealOnlyForAllVehicles before evicting non-lava fluids");
    }

    private static boolean canEscapeShell(LongOpenHashSet covered, long start, int bound) {
        LongOpenHashSet visited = new LongOpenHashSet();
        Deque<Long> queue = new ArrayDeque<>();
        visited.add(start);
        queue.add(start);
        int[][] dirs = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        while (!queue.isEmpty()) {
            long cur = queue.poll();
            int x = BlockPos.getX(cur);
            int y = BlockPos.getY(cur);
            int z = BlockPos.getZ(cur);
            if (Math.abs(x) > bound || Math.abs(y) > bound || Math.abs(z) > bound) {
                return true;
            }
            for (int[] d : dirs) {
                long next = BlockPos.asLong(x + d[0], y + d[1], z + d[2]);
                if (!covered.contains(next) && visited.add(next)) {
                    queue.add(next);
                }
            }
        }
        return false;
    }

    private static double[][] rotationYXZ(double yaw, double pitch, double roll) {
        double cy = Math.cos(yaw), sy = Math.sin(yaw);
        double cp = Math.cos(pitch), sp = Math.sin(pitch);
        double cr = Math.cos(roll), sr = Math.sin(roll);
        return new double[][] {
                {cy * cr + sy * sp * sr, -cy * sr + sy * sp * cr, sy * cp},
                {cp * sr, cp * cr, -sp},
                {-sy * cr + cy * sp * sr, sy * sr + cy * sp * cr, cy * cp}
        };
    }
}
