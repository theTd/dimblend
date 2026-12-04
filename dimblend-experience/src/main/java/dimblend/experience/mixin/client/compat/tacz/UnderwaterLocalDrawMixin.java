package dimblend.experience.mixin.client.compat.tacz;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dimblend.experience.compat.tacz.UnderwaterGunHands;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * 水下持枪时拒绝客户端"拔枪/收枪"状态机用真实枪启动新的 draw。
 *
 * <p>{@code LocalPlayerDraw#draw(ItemStack)} 会在客户端本地先播拔枪动画、再发
 * {@code ClientMessagePlayerDrawGun}；服务端包已被 {@code UnderwaterDrawGunPacketMixin}
 * 拒绝，这里补客户端本地状态，避免水下看到拔枪动画。空栈（收枪）仍放行。</p>
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.gameplay.LocalPlayerDraw", remap = false)
public abstract class UnderwaterLocalDrawMixin {

    @Shadow
    @Final
    private LocalPlayer player;

    @Inject(method = "draw(Lnet/minecraft/world/item/ItemStack;)V", at = @At("HEAD"),
            cancellable = true, require = 1, allow = 1)
    private void dimblend$blockDraw(ItemStack stack, CallbackInfo ci) {
        if (!stack.isEmpty()
                && UnderwaterGunHands.isGunItem(stack)
                && UnderwaterGunHands.isUnderwaterWithGun(this.player)) {
            ci.cancel();
        }
    }
}
