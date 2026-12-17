package dimblend.experience.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 漏斗免疫红石（Batch 1217 #7）：存量存档里已经因旧红石信号把 {@code ENABLED=false} 写进
 * 方块状态的漏斗，在每次掉落物 tick（{@code pushItemsTick}）的 HEAD 自愈回 {@code ENABLED=true}。
 *
 * <p>{@code HopperBlockEntityRedstoneMixin} 的阻断逻辑让 {@code checkPoweredState} 永远算出
 * {@code ENABLED=true}，但那只在新放置/邻居更新时触发；老存档里的 disabled 漏斗不会收到任何
 * 更新，必须靠这条自愈。{@code setBlock(..., 2)}（BLOCK_UPDATE，不触发邻居更新）即可，
 * 状态本来就是 true 时完全不写世界。</p>
 */
@Mixin(HopperBlockEntity.class)
public abstract class HopperBlockEntityRedstoneMixin {

    @Inject(method = "pushItemsTick", at = @At("HEAD"), require = 1, allow = 1)
    private static void dimblend$healLegacyDisabledHopper(
            Level level, BlockPos pos, BlockState state, HopperBlockEntity blockEntity, CallbackInfo ci) {
        if (!state.getValue(HopperBlock.ENABLED)) {
            level.setBlock(pos, state.setValue(HopperBlock.ENABLED, true), 2);
        }
    }
}