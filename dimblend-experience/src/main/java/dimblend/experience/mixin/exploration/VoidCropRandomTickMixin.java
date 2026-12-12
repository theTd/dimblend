package dimblend.experience.mixin.exploration;

import dimblend.experience.exploration.VoidCropRegression;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 虚空区内作物按随机刻倒退（不只是「不长」）。
 *
 * <p>注入 {@code BlockBehaviour.BlockStateBase#randomTick(ServerLevel, BlockPos, RandomSource)}
 * 的 HEAD：这是所有方块随机刻的唯一入口（{@code ServerLevel#tickChunk} 逐状态调用它，
 * 它再转给 {@code Block#randomTick}），拦在这里才能覆盖 {@code CropGrowEvent.Pre} 拦不到的
 * 情形——已成熟作物（{@code CropBlock#randomTick} 在事件之前就跳过）与
 * {@code PitcherCropBlock}（自己调 {@code grow}，不走事件）。</p>
 *
 * <p>判定与副作用全在 {@link VoidCropRegression}（普通包，非 mixin 包）。方法体必须保持
 * {@code private}（AGENTS.md mixin 纪律）。</p>
 */
@Mixin(BlockBehaviour.BlockStateBase.class)
public abstract class VoidCropRandomTickMixin {

    @Inject(method = "randomTick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$regressCropsInVoid(ServerLevel level, BlockPos pos, RandomSource random, CallbackInfo ci) {
        // BlockStateBase 的实例子类恒为 BlockState（Block 创建状态时 new 的就是它）
        if (VoidCropRegression.onRandomTick((BlockState) (Object) this, level, pos)) {
            ci.cancel();
        }
    }
}
