package dimblend.blocks.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 上游 EnderStorage {@code TileEnderChest#tick()} 每 20 tick 调一次
 * {@code Level#updateNeighborsAt(pos, block)}（字节码 offset 114）。
 *
 * <p>该调用会触发 Create 包装机的 {@code neighborChanged}，进而让能力缓存失效
 * （{@code targetCapability = null}），下一 tick 库存快照变空，挂在旁边的工厂仪表出现
 * 20/20 → 0/20 → 20/20 的 1 秒闪烁。改为 {@code updateNeighbourForOutputSignal}：
 * 仍通知比较器与红石输出（含红石导体背后），但不走 {@code neighborChanged}，
 * 包装机的能力缓存保持不变。换频/换主人时确实需要 {@code neighborChanged}，由
 * {@link TileFrequencyOwnerNeighborMixin} 单独补发。</p>
 */
@Pseudo
@Mixin(targets = "codechicken.enderstorage.tile.TileEnderChest", remap = false)
abstract class TileEnderChestNeighborMixin {

    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;updateNeighborsAt(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/Block;)V"),
            require = 1, allow = 1)
    private void dimblend$updateNeighbourForOutputSignal(Level level, BlockPos pos, Block block,
            Operation<Void> original) {
        level.updateNeighbourForOutputSignal(pos, block);
    }
}