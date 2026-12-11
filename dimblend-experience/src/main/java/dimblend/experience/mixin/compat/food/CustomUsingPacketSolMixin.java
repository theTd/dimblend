package dimblend.experience.mixin.compat.food;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.compat.food.ImmersiveEatingSolBridge;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 沉浸式进食「中途取消 / 被拉断」那条路径（{@code CustomUsingPacket#lambda$handle$2}）
 * 同样补发 {@code Finish}。
 *
 * <p>{@code handle} 里有三个 lambda，只有 {@code lambda$handle$2} 会在服务端把客户端报上来的
 * 食用进度结算掉（{@code new ItemStack(item, count)} 再
 * {@code finishUsingItem(level, player)}，结果被 {@code pop} 丢弃）；另外两个是客户端回包与
 * 校验，没有结算动作。目标方法名带 {@code $}，按名字精确匹配即可，方法内该调用也只出现一次。</p>
 *
 * <p>这里的 {@code stack} 是包体里临时拼出来的副本（不是玩家手上的那一格），但口径一致：
 * 快照 → 结算 → 补发，香料猎人读的是快照的 {@code FoodProperties}。</p>
 */
@Mixin(targets = "io.github.memorytoame.immersiveeating.neoforge.network.packet.CustomUsingPacket",
        remap = false)
abstract class CustomUsingPacketSolMixin {
    @WrapOperation(method = "lambda$handle$2", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;finishUsingItem"
                    + "(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;)"
                    + "Lnet/minecraft/world/item/ItemStack;"), require = 1, allow = 1)
    private static ItemStack dimblend$notifyFoodTracker(ItemStack stack, Level level, LivingEntity entity,
                                                        Operation<ItemStack> original) {
        return ImmersiveEatingSolBridge.finishUsing(stack, entity, () -> original.call(stack, level, entity));
    }
}
