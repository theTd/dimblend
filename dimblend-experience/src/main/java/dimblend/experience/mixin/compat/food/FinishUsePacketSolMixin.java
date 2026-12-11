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
 * 沉浸式进食的「吃完整份」包（{@code FinishUsePacket#handle}）补发 {@code Finish} 事件，
 * 让香料猎人记上这一份食物。
 *
 * <p>目标类不参与 remap（第三方 mod 类），{@code finishUsingItem} 在 {@code handle} 里只出现
 * 一次，{@code require = 1, allow = 1} 钉死匹配数。业务口径见
 * {@link ImmersiveEatingSolBridge}：先快照、后结算、只在 {@code ServerPlayer} 上补发。</p>
 */
@Mixin(targets = "io.github.memorytoame.immersiveeating.neoforge.network.packet.FinishUsePacket", remap = false)
abstract class FinishUsePacketSolMixin {
    @WrapOperation(method = "handle", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;finishUsingItem"
                    + "(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;)"
                    + "Lnet/minecraft/world/item/ItemStack;"), require = 1, allow = 1)
    private static ItemStack dimblend$notifyFoodTracker(ItemStack stack, Level level, LivingEntity entity,
                                                        Operation<ItemStack> original) {
        return ImmersiveEatingSolBridge.finishUsing(stack, entity, () -> original.call(stack, level, entity));
    }
}
