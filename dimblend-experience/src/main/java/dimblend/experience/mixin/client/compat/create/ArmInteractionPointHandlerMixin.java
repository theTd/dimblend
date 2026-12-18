package dimblend.experience.mixin.client.compat.create;

import com.simibubi.create.content.kinetics.mechanicalArm.ArmInteractionPointHandler;
import dimblend.experience.compat.create.ArmPrePlaceTargetRules;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Create 机械臂「预放置目标」修复（批次 1219，Layer B，仅客户端）。
 *
 * <p>目标 Create 6.0.10 {@code ArmInteractionPointHandler#tick()}（源码
 * {@code ArmInteractionPointHandler.java:132-151}）里用<b>引用比较</b>
 * {@code heldItemMainhand != currentItem} 判断「手里拿的还是不是同一份机械臂物品」；
 * 客户端背包槽一旦被服务端回包重建（组件同步 / 数量变化 / 选槽回包），
 * {@code getMainHandItem()} 返回的是内容完全相同的新 {@link ItemStack} 对象 →
 * {@code !=} 成立 → {@code currentSelection.clear()} 把玩家右键选好的预放置目标全部清空。</p>
 *
 * <p>做法：在 {@code tick()} 的 {@code HEAD} 先拿一次主手物品，若它与 {@code currentItem}
 * 是「同一份手持机械臂物品的另一次拷贝」（{@link ArmPrePlaceTargetRules#isSameHeldArmStackCopy}，
 * 两者非空且 {@code ItemStack.isSameItemSameComponents}），就把 {@code currentItem} 换成
 * 这个新对象。随后原方法自己的 {@code heldItemMainhand != currentItem} 不再成立，于是
 * <b>不清空选择</b>、照常 {@code drawOutlines(currentSelection)} 与 {@code checkForWrench}。
 * 真正换走（主手不再是机械臂物品）或换成组件不同的另一份物品时本注入不介入，上游原样清空。</p>
 *
 * <p>目标类只在 Create 在场时存在：登记在 {@code dimblend_experience.mixins.json} 的
 * {@code client} 列表，并由 {@code DimBlendMixinPlugin} 按 {@code isLoaded("create") &&
 * classPresent("...ArmInteractionPointHandler")} 门控。</p>
 */
@Mixin(value = ArmInteractionPointHandler.class, remap = false)
public abstract class ArmInteractionPointHandlerMixin {

    @Shadow
    private static ItemStack currentItem;

    @Inject(method = "tick()V", at = @At("HEAD"), require = 1, allow = 1, remap = false)
    private static void dimblend$adoptCopiedHeldArm(CallbackInfo ci) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        ItemStack held = player.getMainHandItem();
        if (ArmPrePlaceTargetRules.isSameHeldArmStackCopy(held, currentItem)) {
            currentItem = held;
        }
    }
}