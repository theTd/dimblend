package dimblend.experience.compat.sable;

import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import dev.ryanhcode.sable.sublevel.plot.PlotChunkHolder;
import javax.annotation.Nullable;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * 把一个 Sable 载具的占据格体素化为世界坐标目标格集合（纯计算，无可变状态）。
 *
 * <p>占据格从 plot 区块直接枚举（跳过全空 section、按 {@code plot.getBoundingBox()} 裁剪），
 * 每格中心经 {@code logicalPose().transformPosition} 投影到世界侧。旋转是任意四元数，
 * 只投中心点会在斜置时漏缝（漏缝=漏水），故按旋转后方块的保守覆盖取格：
 * 半 extent {@code h = |R| · (scale/2)}，减去对称内缩余量 {@link #COVER_INSET} 后
 * 以半开区间 {@code [floor(w - effH), ceil(w + effH) - 1]} 取世界格。</p>
 *
 * <p>半开上界 + 对称内缩（2027-01-01 修）：旧版 {@code floor(w - h) .. floor(w + h)}
 * 在格边界严格对齐时恒多吞正侧 1 格（{@code [0, 1] -> {0, 1}}），且对物理转向架弹簧的
 * 亚格微沉/横向微偏零容忍——仅偏移 0.01 格就会让负侧多空一整列水、并把压在路基上的
 * 车厢边缘块向 {@code z-1, y-1} 挖穿旁边水沟。改用半开上界确保正负方向严格镜像对称
 * （{@code floor(-x) = -ceil(x)}），{@value #COVER_INSET} 格内缩吸收直道微偏，同时对随机三维
 * 旋转与多尺度下的 1 格厚封闭壳体保持 6 连通水密性（见 {@code VoidFitVoxelizerTest}）。</p>
 */
public final class VoidFitVoxelizer {

    /**
     * 每侧对称内缩余量（格）：吸收平直轨道上物理转向架弹簧的亚格沉降与横向微偏
     * （约 2.4 像素），避免边缘块把相邻水沟多挖一列或向下方水层挖坑，同时对任意三维
     * 旋转的 1 格厚墙体保持 6 连通水密。
     */
    static final double COVER_INSET = 0.15D;

    /** 单个 plot 占据格的投影结果：plot 内坐标、方块状态、世界侧中心与保守半 extent。 */
    @FunctionalInterface
    public interface ProjectedBlockConsumer {
        void accept(BlockPos plotPos, BlockState state,
                double worldX, double worldY, double worldZ,
                double halfX, double halfY, double halfZ);
    }

    public static LongOpenHashSet voxelize(ServerLevel level, ServerSubLevel subLevel) {
        return voxelize(level, subLevel, null);
    }

    /**
     * 体素化，并顺带收集载具方块自身中心格（同一趟枚举，供 {@link LavaRestCell} 判断
     * "柱顶格是不是车顶方块自身那一格"）：保守覆盖除了方块自身格还会按旋转/缩放多收格，
     * 只有"自身格"才是视觉上车顶方块真正占住的那一格。
     *
     * @param ownBlockCellsOut 非 {@code null} 时把每个载具方块的自身中心格加进来；
     *                         {@code null} 表示只要保守覆盖格（旧调用点）
     */
    public static LongOpenHashSet voxelize(ServerLevel level, ServerSubLevel subLevel,
            @Nullable LongSet ownBlockCellsOut) {
        LongOpenHashSet out = new LongOpenHashSet();
        int minY = level.getMinBuildHeight();
        int maxY = level.getMaxBuildHeight() - 1;
        forEachProjectedBlock(subLevel, (plotPos, state, wx, wy, wz, hx, hy, hz) -> {
            if (ownBlockCellsOut != null) {
                ownBlockCellsOut.add(ownBlockCell(wx, wy, wz));
            }
            addCoveredCells(out, wx, wy, wz, hx, hy, hz, minY, maxY);
        });
        return out;
    }

    /**
     * 枚举载具的全部 plot 占据格并给出世界侧投影（{@link SableLavaMelt} 的接触扫描
     * 与本类的体素化共用同一枚举，旋转保守半 extent 的口径只有这一份）。
     */
    public static void forEachProjectedBlock(ServerSubLevel subLevel, ProjectedBlockConsumer consumer) {
        LevelPlot plot = subLevel.getPlot();
        Pose3dc pose = subLevel.logicalPose();
        BoundingBox3ic bounds = plot.getBoundingBox();

        Quaterniondc q = pose.orientation();
        Vector3dc scale = pose.scale();
        // 旋转矩阵逐分量绝对值（|R_ij|），乘半格 extents，得世界侧保守半 extent
        double ex = 0.5 * scale.x();
        double ey = 0.5 * scale.y();
        double ez = 0.5 * scale.z();
        double qx = q.x(), qy = q.y(), qz = q.z(), qw = q.w();
        double r00 = 1 - 2 * (qy * qy + qz * qz);
        double r01 = 2 * (qx * qy - qz * qw);
        double r02 = 2 * (qx * qz + qy * qw);
        double r10 = 2 * (qx * qy + qz * qw);
        double r11 = 1 - 2 * (qx * qx + qz * qz);
        double r12 = 2 * (qy * qz - qx * qw);
        double r20 = 2 * (qx * qz - qy * qw);
        double r21 = 2 * (qy * qz + qx * qw);
        double r22 = 1 - 2 * (qx * qx + qy * qy);
        double hx = Math.abs(r00) * ex + Math.abs(r01) * ey + Math.abs(r02) * ez;
        double hy = Math.abs(r10) * ex + Math.abs(r11) * ey + Math.abs(r12) * ez;
        double hz = Math.abs(r20) * ex + Math.abs(r21) * ey + Math.abs(r22) * ez;

        Vector3d world = new Vector3d();
        Vector3d center = new Vector3d();
        BlockPos.MutableBlockPos plotPos = new BlockPos.MutableBlockPos();

        for (PlotChunkHolder holder : plot.getLoadedChunks()) {
            LevelChunk chunk = holder.getChunk();
            ChunkPos chunkPos = chunk.getPos();
            LevelChunkSection[] sections = chunk.getSections();
            for (int s = 0; s < sections.length; s++) {
                LevelChunkSection section = sections[s];
                if (section.hasOnlyAir()) {
                    continue;
                }
                int sectionY = chunk.getSectionYFromSectionIndex(s);
                int baseY = SectionPos.sectionToBlockCoord(sectionY);
                // 按 plot 局部占用 AABB 裁剪本 section 的扫描范围
                int y0 = Math.max(0, bounds.minY() - baseY);
                int y1 = Math.min(15, bounds.maxY() - baseY);
                if (y0 > y1) {
                    continue;
                }
                int x0 = Math.max(0, bounds.minX() - chunkPos.getMinBlockX());
                int x1 = Math.min(15, bounds.maxX() - chunkPos.getMinBlockX());
                int z0 = Math.max(0, bounds.minZ() - chunkPos.getMinBlockZ());
                int z1 = Math.min(15, bounds.maxZ() - chunkPos.getMinBlockZ());
                for (int y = y0; y <= y1; y++) {
                    for (int z = z0; z <= z1; z++) {
                        for (int x = x0; x <= x1; x++) {
                            BlockState state = section.getBlockState(x, y, z);
                            if (state.isAir()) {
                                continue;
                            }
                            int px = chunkPos.getMinBlockX() + x;
                            int py = baseY + y;
                            int pz = chunkPos.getMinBlockZ() + z;
                            center.set(px + 0.5, py + 0.5, pz + 0.5);
                            pose.transformPosition(center, world);
                            consumer.accept(plotPos.set(px, py, pz), state,
                                    world.x, world.y, world.z, hx, hy, hz);
                        }
                    }
                }
            }
        }
    }

    /**
     * 载具方块自身中心格：投影中心逐轴 {@code floor}（与 {@code LavaContactScan#blockCellY}
     * 同一取整口径）。注意"自身格"是方块中心落进的格，不是 AABB 触及的全部格——后者由
     * {@link #addCoveredCells} 收成保守覆盖。
     */
    static long ownBlockCell(double wx, double wy, double wz) {
        return BlockPos.asLong((int) Math.floor(wx), (int) Math.floor(wy), (int) Math.floor(wz));
    }

    /**
     * 把以 (wx,wy,wz) 为中心、半 extent (hx,hy,hz) 的 AABB 经对称内缩 {@link #COVER_INSET}
     * 与半开上界裁剪后触及的所有世界格加入集合；退化（如极小缩放）时至少覆盖中心所在格。
     */
    static void addCoveredCells(LongOpenHashSet out,
            double wx, double wy, double wz,
            double hx, double hy, double hz, int minY, int maxY) {
        double effHx = Math.max(0.0D, hx - COVER_INSET);
        double effHy = Math.max(0.0D, hy - COVER_INSET);
        double effHz = Math.max(0.0D, hz - COVER_INSET);

        int x0;
        int x1;
        if (effHx <= 0.0D) {
            x0 = x1 = (int) Math.floor(wx);
        } else {
            x0 = (int) Math.floor(wx - effHx);
            x1 = (int) Math.ceil(wx + effHx) - 1;
            if (x0 > x1) {
                x0 = x1 = (int) Math.floor(wx);
            }
        }

        int rawY0;
        int rawY1;
        if (effHy <= 0.0D) {
            rawY0 = rawY1 = (int) Math.floor(wy);
        } else {
            rawY0 = (int) Math.floor(wy - effHy);
            rawY1 = (int) Math.ceil(wy + effHy) - 1;
            if (rawY0 > rawY1) {
                rawY0 = rawY1 = (int) Math.floor(wy);
            }
        }
        int y0 = Math.max(minY, rawY0);
        int y1 = Math.min(maxY, rawY1);
        if (y0 > y1) {
            return;
        }

        int z0;
        int z1;
        if (effHz <= 0.0D) {
            z0 = z1 = (int) Math.floor(wz);
        } else {
            z0 = (int) Math.floor(wz - effHz);
            z1 = (int) Math.ceil(wz + effHz) - 1;
            if (z0 > z1) {
                z0 = z1 = (int) Math.floor(wz);
            }
        }

        for (int y = y0; y <= y1; y++) {
            for (int z = z0; z <= z1; z++) {
                for (int x = x0; x <= x1; x++) {
                    out.add(BlockPos.asLong(x, y, z));
                }
            }
        }
    }

    private VoidFitVoxelizer() {
    }
}
