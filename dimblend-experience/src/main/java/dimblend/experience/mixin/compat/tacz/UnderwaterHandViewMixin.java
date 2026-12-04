package dimblend.experience.mixin.compat.tacz;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dimblend.experience.compat.tacz.UnderwaterGunHands;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * 原版"读手"入口的临时投影：作用域内被隐藏那只手返回 {@link ItemStack#EMPTY}，作用域外原样返回。
 *
 * <p>三个入口都从 {@link LivingEntity} 注入，Player 继承同一实现；只在
 * {@code this instanceof Player} 且当前线程存在该玩家的活动作用域时改写返回值，不动真实槽位。</p>
 */
@Mixin(LivingEntity.class)
public abstract class UnderwaterHandViewMixin {

    @Inject(
            method = "getMainHandItem()Lnet/minecraft/world/item/ItemStack;",
            at = @At("RETURN"),
            cancellable = true,
            require = 1,
            allow = 1)
    private void dimblend$projectMainHand(CallbackInfoReturnable<ItemStack> cir) {
        if ((Object) this instanceof Player player) {
            cir.setReturnValue(UnderwaterGunHands.projectMain(player, cir.getReturnValue()));
        }
    }

    @Inject(
            method = "getOffhandItem()Lnet/minecraft/world/item/ItemStack;",
            at = @At("RETURN"),
            cancellable = true,
            require = 1,
            allow = 1)
    private void dimblend$projectOffHand(CallbackInfoReturnable<ItemStack> cir) {
        if ((Object) this instanceof Player player) {
            cir.setReturnValue(UnderwaterGunHands.projectOff(player, cir.getReturnValue()));
        }
    }

    // javap：getItemInHand 对 MAIN_HAND / OFF_HAND 各有一条 areturn（共 2 个返回点）：
    // 两个返回点都要投影，不能再用 allow = 1。
    @Inject(
            method = "getItemInHand(Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/item/ItemStack;",
            at = @At("RETURN"),
            cancellable = true,
            require = 2,
            allow = 2)
    private void dimblend$projectHand(InteractionHand hand, CallbackInfoReturnable<ItemStack> cir) {
        if ((Object) this instanceof Player player) {
            cir.setReturnValue(UnderwaterGunHands.project(player, hand, cir.getReturnValue()));
        }
    }
}
