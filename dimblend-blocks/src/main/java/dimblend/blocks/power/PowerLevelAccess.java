package dimblend.blocks.power;

import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.QuartPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * 不触发同步加载的方块状态与方块实体读取（solar 联排 BFS、BE 找同组成员、上方遮挡扫描、
 * 同位素发电机跨区块完整性/能力/推电共用）。
 *
 * <p>服务端一律走 {@code ServerChunkCache#getChunkNow}：未加载区块返回 {@code null}，
 * 绝不在 tick 或能力查询路径上同步加载区块。客户端/测试替身走 {@code isLoaded} 守卫。</p>
 */
public final class PowerLevelAccess {
    private PowerLevelAccess() {
    }

    /** 该位置当前已加载的方块状态；区块未加载或超出世界边界返回 {@code null}。 */
    @Nullable
    public static BlockState stateNow(Level level, BlockPos pos) {
        if (level == null || pos == null || !level.isInWorldBounds(pos)) {
            return null;
        }
        if (level instanceof ServerLevel server) {
            LevelChunk chunk = server.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            return chunk == null ? null : chunk.getBlockState(pos);
        }
        return level.isLoaded(pos) ? level.getBlockState(pos) : null;
    }

    /** 该位置当前已加载的方块实体；区块未加载或超出世界边界返回 {@code null}。 */
    @Nullable
    public static BlockEntity blockEntityNow(Level level, BlockPos pos) {
        if (level == null || pos == null || !level.isInWorldBounds(pos)) {
            return null;
        }
        if (level instanceof ServerLevel server) {
            LevelChunk chunk = server.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            return chunk == null ? null : chunk.getBlockEntity(pos);
        }
        return level.isLoaded(pos) ? level.getBlockEntity(pos) : null;
    }

    /**
     * 非阻塞读取已加载区块内的生物群系（R2-4）：
     * 服务端直接从 {@code LevelChunk#getNoiseBiome} 读取本区块 quart 群系，绕开
     * {@code LevelReader#getBiome -> BiomeManager} 跨邻区 8 角采样触发的
     * {@code getChunk(..., ChunkStatus.BIOMES, false) -> managedBlock} 阻塞等待。
     */
    @Nullable
    public static Biome biomeNow(Level level, BlockPos pos) {
        if (level == null || pos == null || !level.isInWorldBounds(pos)) {
            return null;
        }
        if (level instanceof ServerLevel server) {
            LevelChunk chunk = server.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            if (chunk == null) {
                return null;
            }
            return chunk.getNoiseBiome(QuartPos.fromBlock(pos.getX()),
                    QuartPos.fromBlock(pos.getY()), QuartPos.fromBlock(pos.getZ())).value();
        }
        return level.isLoaded(pos) ? level.getBiome(pos).value() : null;
    }
}