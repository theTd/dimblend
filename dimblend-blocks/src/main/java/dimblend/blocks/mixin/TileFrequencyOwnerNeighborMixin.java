package dimblend.blocks.mixin;

import codechicken.enderstorage.api.Frequency;
import codechicken.enderstorage.tile.TileEnderChest;
import codechicken.enderstorage.tile.TileFrequencyOwner;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;

import net.minecraft.world.level.Level;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/**
 * 上游末影箱换频率或换主人时，补一次 {@code Level#updateNeighborsAt}。
 *
 * <p>换频会废掉旧的物品接口，但 Create 的 {@code CapManipulationBehaviourBase} 不订阅能力失效，
 * 只在 {@code neighborChanged} 或每 64 tick 才重取；{@link TileEnderChestNeighborMixin} 去掉周期性通知后，
 * 包装机最多会有 63 tick 还在读写旧频道。</p>
 *
 * <p>挂在 {@code TileFrequencyOwner#setFreq}（染色、上锁、解锁、带频率放置都经过它），
 * 而不是 {@code onFrequencySet}：后者还被 {@code setLevel}（区块加载途中，此时通知邻居会去加载
 * 相邻区块）和客户端的 {@code readFromPacket} 调用。{@code setFreq} 只在父类声明，所以单独成一个 mixin。</p>
 */
@Pseudo
@Mixin(targets = "codechicken.enderstorage.tile.TileFrequencyOwner", remap = false)
abstract class TileFrequencyOwnerNeighborMixin {

    @WrapMethod(method = "setFreq(Lcodechicken/enderstorage/api/Frequency;)V", require = 1, allow = 1)
    private void dimblend$notifyNeighborsOnChannelChange(Frequency next, Operation<Void> original) {
        TileFrequencyOwner self = (TileFrequencyOwner) (Object) this;
        Frequency previous = self.getFrequency();
        original.call(next);
        // 列车末影箱自己处理；末影罐不在本修复范围内。
        if (self instanceof TileEnderChest && !previous.equals(self.getFrequency())) {
            Level level = self.getLevel();
            if (level != null && !level.isClientSide) {
                level.updateNeighborsAt(self.getBlockPos(), self.getBlockState().getBlock());
            }
        }
    }
}
