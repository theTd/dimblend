package dimblend.blocks.mixin.compat.createpropulsion;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dimblend.blocks.compat.createpropulsion.CableBracketSupport;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;

/**
 * cable 支架的"失效掉落"挂钩：所有方块都走 {@code BlockBehaviour#onRemove}，
 * 这里统一转发给 {@link CableBracketSupport#onBlockRemoved}，由它用
 * {@code instanceof FeCableBlock} 过滤（非 cable 只多一次 instanceof，可忽略）。
 *
 * <p><b>为什么不在 {@code FeCableBlock} 上注入 {@code onRemove}</code>：cable 没有覆写
 * {@code onRemove}（{@code createpropulsion-1.1.4.jar} javap 方法表可证），方块形态变化走的是
 * 继承来的 {@code BlockBehaviour#onRemove}；往 {@code BlockBehaviour} 注入才能同时覆盖"替换/破坏"
 * 与 {@code updateShape} 触发的状态变更（后者不经过任何 cable 自己的方法）。</p>
 *
 * <p>时机固定在 {@code HEAD}：{@code LevelChunk#setBlockState} 先调
 * {@code blockstate.onRemove(...)}（{@code LevelChunk.java:273}），之后才处理方块实体
 * （同文件 285-301）；晚于这一步，支架所在的 {@code BracketedBlockEntityBehaviour} 已随 BE 消失，
 * 就只能掉不出东西。服务端才有这次调用（同文件 272 行的 {@code !isClientSide} 守卫）。</p>
 */
@Mixin(BlockBehaviour.class)
public class CableBlockOnRemoveMixin {

    @Inject(method = "onRemove", at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$dropCableBracket(BlockState state, Level level, BlockPos pos, BlockState newState,
            boolean isMoving, CallbackInfo ci) {
        CableBracketSupport.onBlockRemoved(state, level, pos, newState, isMoving);
    }
}
