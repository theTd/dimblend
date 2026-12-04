package dimblend.experience.mixin.client.compat.tacz;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

import dimblend.experience.compat.tacz.UnderwaterGunHands;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/**
 * 水下持枪时拒绝打开改枪界面。
 *
 * <p>只包"打开界面"的 {@code setScreen} 调用；同一方法里"关闭已有改枪界面"的
 * {@code GunRefitScreen#onClose} 分支不在包内，水下也能正常退出界面。</p>
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.input.RefitKey", remap = false)
public abstract class UnderwaterLocalRefitKeyMixin {

    @WrapOperation(
            method = "onRefitPress(Lnet/neoforged/neoforge/client/event/InputEvent$Key;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/Minecraft;"
                            + "setScreen(Lnet/minecraft/client/gui/screens/Screen;)V"),
            require = 1,
            allow = 1)
    private static void dimblend$skipRefitScreen(Minecraft minecraft, Screen screen, Operation<Void> original) {
        if (screen != null && UnderwaterGunHands.isUnderwaterWithGun(Minecraft.getInstance().player)) {
            return;
        }
        original.call(minecraft, screen);
    }
}
