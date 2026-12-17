package dimblend.experience.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.HopperBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 漏斗免疫红石（Batch 1217 #7）：原版 {@code HopperBlock.checkPoweredState} 用
 * {@code level.hasNeighborSignal(pos)} 决定 {@code ENABLED}，这里把这一次查询恒定为
 * {@code false}，于是漏斗永远不会被邻接红石信号停用。
 *
 * <p>只改 {@code checkPoweredState} 里唯一的那处 {@code hasNeighborSignal} 调用点：
 * 放置（{@code onPlace}）、邻居更新（{@code neighborChanged}）、状态更新都会走到这里，
 * 且 {@code getAnalogOutputSignal}（比较器读数）是另一条方法，不受影响。</p>
 *
 * <p>{@code require = 1, allow = 1}：原版方法一旦改名或更换电源判定，启动期即硬失败。</p>
 */
@Mixin(HopperBlock.class)
public abstract class HopperBlockRedstoneMixin {

    @Redirect(
            method = "checkPoweredState",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;hasNeighborSignal(Lnet/minecraft/core/BlockPos;)Z"),
            require = 1,
            allow = 1)
    private boolean dimblend$neverPowered(Level level, BlockPos pos) {
        return false;
    }
}