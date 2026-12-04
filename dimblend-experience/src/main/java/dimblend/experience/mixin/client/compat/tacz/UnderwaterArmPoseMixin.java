package dimblend.experience.mixin.client.compat.tacz;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dimblend.experience.compat.tacz.UnderwaterGunHands;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.world.InteractionHand;

/**
 * 第三人称手臂姿势：隐藏枪的那只手用 EMPTY，压掉 TaCZ 的瞄准/持枪姿势。
 *
 * <p>{@code getArmPose} 在 item layer 之前执行，此时没有作用域，必须用原始槽位判断。
 * 只改姿势，不碰动画层；另一只手与非枪状态保持原逻辑。</p>
 */
@Mixin(PlayerRenderer.class)
public abstract class UnderwaterArmPoseMixin {

    // javap：getArmPose 当前有 11 条 return 边（每种 ArmPose 分支各自返回）；不设上限，
    // 每条路径都要投影成 EMPTY，否则只改到其中一条分支。
    @Inject(
            method = "getArmPose(Lnet/minecraft/client/player/AbstractClientPlayer;"
                    + "Lnet/minecraft/world/InteractionHand;)"
                    + "Lnet/minecraft/client/model/HumanoidModel$ArmPose;",
            at = @At("RETURN"),
            cancellable = true,
            require = 1)
    private static void dimblend$emptyArmPose(AbstractClientPlayer player, InteractionHand hand,
            CallbackInfoReturnable<HumanoidModel.ArmPose> cir) {
        if (UnderwaterGunHands.isHiddenGunHand(player, hand)) {
            cir.setReturnValue(HumanoidModel.ArmPose.EMPTY);
        }
    }
}
