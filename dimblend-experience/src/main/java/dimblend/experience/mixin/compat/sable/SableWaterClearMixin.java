package dimblend.experience.mixin.compat.sable;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import com.llamalad7.mixinextras.sugar.Local;

import dimblend.experience.compat.sable.SableWaterClear;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Sable 载具上的写入即清：原版 {@code Level#setBlock(4 参)} 入口把落在子层级 plot 内的
 * 水源改成空气、把含水方块排干（{@code SableWaterClear} 的写入口径）。
 *
 * <p><b>为什么是 4 参入口</b>：{@code ServerLevel} 不重写该方法，3 参 {@code setBlock}
 * 与 {@code setBlockAndUpdate} 都委托至此；水桶（{@code BucketItem#emptyContents} 的
 * {@code setBlock(..., 11)}）、发射器、管道、机械手、冰融化、水流成池全部收敛到这里。
 * 在入口改写 {@code state} 参数（{@code @ModifyVariable}，不取消、不重入），后续逻辑与
 * 其它模组的注入看到的就是改写后的状态。</p>
 *
 * <p><b>为什么是 {@code priority = 900}</b>：{@code LimitedWaterMixin}（G3 有限水）用的是
 * 默认 1000，同一注入点上它在本条之后应用、看到的是本条已改写过的状态——水源先变空气，
 * 有限水那条就认不出水源、不会把它降级成 {@code flowingWater7} 留在车上。反过来
 * （本条最后应用）会看到 {@code LEVEL=1} 的流动水而放行，车上就留一格流动水。</p>
 *
 * <p><b>范围</b>：只在服务端、且落点在某个子层级 plot 内时改写；无创造模式豁免、无维度
 * 限制（用户拍板 {@code sable_clear_timing = write_and_sweep_all}）。世界侧写入一律原样
 * 返回——判定是 {@code Sable.HELPER.getContaining} 的 O(1) plot 网格查表，不读区块。
 * 组装搬运不经过这里（{@code SubLevelAssemblyHelper#moveBlocks} 直写
 * {@code LevelChunk#setBlockState}），那部分由 {@code SableWaterClear} 的周期清扫兜底。</p>
 *
 * <p>热路径顺序：纯状态判定（非水源/非含水到此即止）→ 服务端 → plot 查表。</p>
 *
 * <p><b>命中数钉死</b>：{@code require = 1, allow = 1}（仓库 mixin 纪律）。原版 4 参
 * {@code setBlock} 签名漂移时宁可启动即报错，也不能静默不注入——写入口径静默失效后，
 * 只有存量清扫兜底，水桶/管道一倒水就会重新留在车上。</p>
 */
@Mixin(value = Level.class, priority = 900)
public abstract class SableWaterClearMixin {

    @ModifyVariable(
            method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z",
            at = @At("HEAD"),
            argsOnly = true,
            require = 1,
            allow = 1)
    private BlockState dimblend$clearSableWater(BlockState state, @Local(argsOnly = true) BlockPos pos) {
        if (!SableWaterClear.needsClearing(state)) {
            return state;
        }
        if (!((Object) this instanceof ServerLevel level)) {
            return state;
        }
        BlockState cleared = SableWaterClear.clearedState(state);
        if (cleared == null || !SableWaterClear.isInSablePlot(level, pos)) {
            return state;
        }
        return cleared;
    }
}
