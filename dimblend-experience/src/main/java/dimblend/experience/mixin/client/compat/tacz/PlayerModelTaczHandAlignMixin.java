package dimblend.experience.mixin.client.compat.tacz;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dimblend.experience.client.compat.tacz.TaczHandAlignHelper;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/**
 * TaCZ 偶发手部错位的根因修正（FP5 F1）：第一人称手臂按<b>实时手</b>归零，而不是按缓存。
 *
 * <p>TaCZ 自己的 {@code PlayerModelMixin} 在 {@code setupAnim} 的 TAIL 里，只有
 * {@code KeepingItemRenderer#getCurrentItem()}（={@code ItemInHandRenderer} 的缓存栈）是 IGun
 * 时才把双臂 XYZ 归零并同步袖子。缓存只在 equip 进度 &lt; 0.1 时回写，跨物品切换后 ≤3 tick
 * 内仍是旧物品，于是手臂按原版 {@code ArmPose.ITEM} 摆，枪模型却已换成实时手里的枪。</p>
 *
 * <p>本注入同样落在 {@code setupAnim} 的 TAIL，但判据换成实时手：只在
 * {@code ageInTicks == 0}（{@code PlayerRenderer#renderHand} 传的正是 0，第三人称永远 &gt; 0）、
 * 实体是本地玩家、非流体眼位、主手真实槽位是 IGun 时归零。TAIL 注入与 TaCZ 的 TAIL 注入
 * 先后不影响结果：TaCZ 在缓存非枪时什么都不做，缓存是枪时两边归零结果相同。</p>
 *
 * <p>注意 {@code PlayerRenderer#renderHand} 在 {@code setupAnim} 之后只把被渲染部位的
 * {@code xRot} 清 0；{@code yRot}/{@code zRot}（含 {@code bobModelPart} 的 ±0.1 rad）会留到渲染，
 * 所以这里三个轴都要清，袖子也必须重新 {@code copyFrom} 一次（{@code PlayerModel#setupAnim}
 * 的袖子同步发生在 TAIL 注入之前）。</p>
 */
@Mixin(PlayerModel.class)
public abstract class PlayerModelTaczHandAlignMixin {

    @Inject(
            method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V",
            at = @At("TAIL"),
            require = 1,
            allow = 1)
    private void dimblend$alignArmsToLiveGun(LivingEntity entity, float limbSwing, float limbSwingAmount,
            float ageInTicks, float netHeadYaw, float headPitch, CallbackInfo ci) {
        if (ageInTicks != 0.0F || !(entity instanceof Player player)) {
            return;
        }
        if (!TaczHandAlignHelper.isLiveMainHandGun(player)) {
            return;
        }
        PlayerModel<?> model = (PlayerModel<?>) (Object) this;
        dimblend$resetArm(model.rightArm);
        dimblend$resetArm(model.leftArm);
        model.rightSleeve.copyFrom(model.rightArm);
        model.leftSleeve.copyFrom(model.leftArm);
    }

    private void dimblend$resetArm(ModelPart arm) {
        arm.xRot = 0.0F;
        arm.yRot = 0.0F;
        arm.zRot = 0.0F;
    }
}
