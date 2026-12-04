package dimblend.experience.mixin.client.compat.tacz;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import dimblend.experience.compat.tacz.UnderwaterGunHands;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

/**
 * 客户端攻击/使用按键的空手作用域。
 *
 * <p>{@code startAttack}/{@code continueAttack}/{@code startUseItem} 是键位与手柄共用的
 * 最终入口；作用域内原版读到的主手是空手，因此不会走枪械的预测分支。
 * 作用域只影响读取，真实快捷栏不变。</p>
 */
@Mixin(Minecraft.class)
public abstract class UnderwaterClientActionsMixin {

    @WrapMethod(method = "startAttack()Z", require = 1, allow = 1)
    private boolean dimblend$startAttack(Operation<Boolean> original) {
        LocalPlayer player = Minecraft.getInstance().player;
        UnderwaterGunHands.Scope scope = UnderwaterGunHands.enter(player);
        try {
            return original.call();
        } finally {
            UnderwaterGunHands.exit(scope);
        }
    }

    @WrapMethod(method = "continueAttack(Z)V", require = 1, allow = 1)
    private void dimblend$continueAttack(boolean leftDown, Operation<Void> original) {
        LocalPlayer player = Minecraft.getInstance().player;
        UnderwaterGunHands.Scope scope = UnderwaterGunHands.enter(player);
        try {
            original.call(leftDown);
        } finally {
            UnderwaterGunHands.exit(scope);
        }
    }

    @WrapMethod(method = "startUseItem()V", require = 1, allow = 1)
    private void dimblend$startUseItem(Operation<Void> original) {
        LocalPlayer player = Minecraft.getInstance().player;
        UnderwaterGunHands.Scope scope = UnderwaterGunHands.enter(player);
        try {
            original.call();
        } finally {
            UnderwaterGunHands.exit(scope);
        }
    }
}
