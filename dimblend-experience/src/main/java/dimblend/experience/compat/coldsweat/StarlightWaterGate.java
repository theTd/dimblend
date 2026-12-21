package dimblend.experience.compat.coldsweat;

import dimblend.experience.compat.coldsweat.StarlightHeatRules.WaterKind;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;

/**
 * 永恒星光热泉石（{@code eternal_starlight:thermal_springstone}）的「附近有水」门控：
 * {@link ColdSweatHeatSources.StateGate} 的生产实现；纯判定逻辑在 {@link StarlightHeatRules}。
 *
 * <p><b>区块加载纪律（关键）</b>：{@code BlockTemp#isValid} 每 40 tick 会对玩家周围 7 格范围内的
 * 每个热泉石方块调用一次，邻格可能落在未加载（甚至未生成）的相邻区块里。纯规则
 * {@link StarlightHeatRules#hasNearbyWater} 先用 {@code level::hasChunk} 做第一道守卫，但服务端
 * {@code ServerChunkCache#hasChunk} 只检查 holder / ticket level，<b>不保证 {@code ChunkStatus.FULL}
 * future 已完成</b>；此时 {@code Level#getBlockState} / {@code Level#getChunk} 仍会走加载式
 * {@code getChunk} 并在主线程 {@code managedBlock} 同步等区块。因此这里在守卫之后仍绝不调用
 * {@code level.getBlockState} / {@code level.getChunk}：只用
 * {@code level.getChunkSource().getChunkNow(nx >> 4, nz >> 4)} 非阻塞地取已完全就绪的
 * {@link LevelChunk}（未就绪 / 非主线程直接返回 {@code null}，绝不等待 FULL future），为空就跳过该面；
 * 非空时直接调用 {@code chunk.getFluidState(neighborPos)}。</p>
 *
 * <p>水的口径是 {@code FluidState#is(FluidTags.WATER)}：水源、流动水、含水方块（waterlogged）
 * 都算「有水」；{@link WaterKind#SOURCE} 额外区分 {@code isSource()}，供
 * {@link StarlightHeatRules.WaterProximityMode#ABOVE_WATER_SOURCE} 口径使用
 * （ES 原版热泉石只有正上方是水源时才起气泡柱）。</p>
 */
final class StarlightWaterGate {

    /** {@code StateGate} 入口：热泉石此刻是否满足「附近有水」（全程非阻塞，绝不加载/等待区块）。 */
    static boolean isActive(Level level, BlockPos pos, BlockState state) {
        return StarlightHeatRules.hasNearbyWater(
                StarlightHeatRules.WATER_PROXIMITY_MODE,
                selfContainsWater(state),
                pos.getX(), pos.getY(), pos.getZ(),
                level::hasChunk,
                (nx, ny, nz) -> {
                    // 只取已完全晋升 FULL 的 LevelChunk：getChunkNow 不等待未完成的 FULL future，未就绪返回 null。
                    LevelChunk chunk = level.getChunkSource().getChunkNow(nx >> 4, nz >> 4);
                    if (chunk == null) {
                        return WaterKind.NONE;
                    }
                    return sampleFluid(chunk.getFluidState(new BlockPos(nx, ny, nz)));
                });
    }

    /**
     * 单测替身入口：与生产路径完全相同的 hasChunk 守卫 + 「{@code getChunkNow == null} 跳过该面，
     * 非空只读已就绪 chunk 的流体状态」语义，仅把 {@code Level}/{@code LevelChunk} 换成函数式替身，
     * 便于验证「{@code hasChunk == true} 但 FULL future 未完成」时绝不回退到 {@code getBlockState}/{@code getChunk}。
     */
    static <C> boolean isActive(int blockX, int blockY, int blockZ, boolean selfWater,
                                StarlightHeatRules.ChunkLoadedTest chunkLoaded,
                                ChunkNowLookup<C> chunkNow,
                                ReadyChunkFluid<C> readyChunkFluid) {
        return StarlightHeatRules.hasNearbyWater(
                StarlightHeatRules.WATER_PROXIMITY_MODE,
                selfWater,
                blockX, blockY, blockZ,
                chunkLoaded,
                (nx, ny, nz) -> {
                    C chunk = chunkNow.getChunkNow(nx >> 4, nz >> 4);
                    if (chunk == null) {
                        return WaterKind.NONE;
                    }
                    return sampleFluid(readyChunkFluid.getFluidState(chunk, new BlockPos(nx, ny, nz)));
                });
    }

    /** {@code ChunkSource#getChunkNow} 替身：未就绪 / 非主线程返回 {@code null}，不阻塞。 */
    @FunctionalInterface
    interface ChunkNowLookup<C> {
        @Nullable
        C getChunkNow(int chunkX, int chunkZ);
    }

    /** 已就绪 chunk 的流体读取替身：生产实现是 {@code LevelChunk#getFluidState(BlockPos)}。 */
    @FunctionalInterface
    interface ReadyChunkFluid<C> {
        FluidState getFluidState(C readyChunk, BlockPos pos);
    }

    /** 自身方块状态是否含 {@code FluidTags.WATER}（含水方块；热泉石本体不可含水，这里只是口径兜底）。 */
    static boolean selfContainsWater(BlockState state) {
        return sample(state).isWater();
    }

    /** 单格方块状态采样（自身/测试用）：走其流体状态分类。 */
    static WaterKind sample(@Nullable BlockState state) {
        return state == null ? WaterKind.NONE : sampleFluid(state.getFluidState());
    }

    /** 单格流体状态采样：不是 {@code FluidTags.WATER} → NONE；是水再按 {@code isSource()} 分 SOURCE / FLOWING。 */
    static WaterKind sampleFluid(@Nullable FluidState fluid) {
        if (fluid == null || fluid.isEmpty() || !fluid.is(FluidTags.WATER)) {
            return WaterKind.NONE;
        }
        return fluid.isSource() ? WaterKind.SOURCE : WaterKind.FLOWING;
    }

    private StarlightWaterGate() {
    }
}