package dimblend.experience.client.compat.tacz;

import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;

import dimblend.experience.compat.tacz.UnderwaterGunHands;

/**
 * TaCZ 第一人称手臂姿态的"实时手"判据（FP5 H1 / F1）。
 *
 * <p>TaCZ 1.1.8 在 {@code PlayerModel#setupAnim} 的 TAIL 用手臂归零抹掉原版
 * {@code ArmPose.ITEM} 姿态，但它的判据是 {@code KeepingItemRenderer#getCurrentItem()}——
 * 一个由 {@code ItemInHandRenderer#tick} 维护的<b>缓存</b>（只在该手 equip 进度 &lt; 0.1 时回写）。
 * 枪模型本身走的却是实时手（SBM 的 {@code FirstPersonRenderHandler}）。跨物品类型切换后的
 * ≤3 tick 内两者不一致，手臂就按缓存里的非枪物品算姿态，视觉上从握把上甩开。</p>
 *
 * <p>这里只回答"当前这一帧该按持枪姿态画手臂吗"：本地玩家、非任意流体眼位、主手<b>真实</b>
 * 槽位（不是作用域投影）是 IGun。TaCZ 不在场时 {@link UnderwaterGunHands#isHoldingGun}
 * 恒 false。水下（任意流体眼位）持枪时原版空手手臂才是正确姿态，交给 {@code Underwater*}
 * 链路，不在这里归零。</p>
 */
public final class TaczHandAlignHelper {

    public static boolean isLiveMainHandGun(Player player) {
        if (player == null || player != Minecraft.getInstance().player) {
            return false;
        }
        if (UnderwaterGunHands.isUnderwater(player)) {
            return false;
        }
        return UnderwaterGunHands.isHoldingGun(player, InteractionHand.MAIN_HAND);
    }

    private TaczHandAlignHelper() {
    }
}
