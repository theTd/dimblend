package dimblend.experience.compat.food;

import dimblend.experience.food.SolFoodPolicy;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.EventHooks;

/**
 * 沉浸式进食（{@code food} / {@code io.github.memorytoame.immersiveeating}）吃完整份食物时补发
 * {@link net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent.Finish}。
 *
 * <p>该 mod 的网络包直接在服务端调 {@code ItemStack#finishUsingItem(Level, LivingEntity)}，
 * <b>绕过了 {@code LivingEntity#completeUsingItem}</b>——而 {@code Finish} 事件只在那条原版
 * 路径里由 {@code EventHooks#onItemUseFinish(entity, item, duration, result)} 派发。
 * 所以吃了多少口都记不上「香料猎人」的 {@code FoodList}（{@code FoodTracker#onFoodEaten}
 * 读 {@code event.getItem()} 再 {@code ItemStack#getFoodProperties}）。</p>
 *
 * <p>两个必守口径：</p>
 * <ol>
 *   <li><b>先拍快照再结算</b>：{@code finishUsingItem} 会 {@code shrink(1)} 甚至把碗换进去，
 *       结算后再读 {@code stack} 拿到的是「已经吃掉」的那一格；事件里要的是<b>吃之前</b>的物品
 *       （原版 {@code LivingEntity#completeUsingItem} 也正是 {@code this.useItem.copy()} 先存一份）。</li>
 *   <li><b>只在服务端补发</b>：{@link EventHooks#onItemUseFinish} 要求 {@link LivingEntity}，
 *       而真正的落点（进度、{@code FoodList}、属性刷新）全在 {@link ServerPlayer} 上；客户端
 *       玩家对象在专用服务器上不存在，也就没有可补的事件。</li>
 * </ol>
 *
 * <p>{@code duration} 传 0：原版在自然吃完时 {@code getUseItemRemainingTicks()} 就等于 0，
 * 这里没有「剩余使用 tick」这个上下文。</p>
 *
 * <p>{@link #finishWithNotifier} 是纯函数形状的接缝：不碰实体，单测可以验证「快照早于结算」
 * 与「通知的返回值就是最终结果」两条顺序契约。</p>
 */
public final class ImmersiveEatingSolBridge {

    /** 真正的结算动作（包在 {@code Operation#call} 外面，避免公共包依赖 mixin 类型）。 */
    @FunctionalInterface
    public interface FinishAction {
        ItemStack finish();
    }

    /** 结算之后的收尾：拿到「吃之前的快照」与「结算结果」，返回最终要交回去的栈。 */
    @FunctionalInterface
    public interface FinishNotifier {
        ItemStack afterFinish(ItemStack before, ItemStack result);
    }

    /**
     * 两个 mixin 的唯一入口：SOL 满饥饿度闸门 → 拍快照 → 结算 → 服务端补发 {@code Finish}（并用
     * 事件的 {@code getResultStack()} 覆盖结算结果，与原版一致）。
     *
     * <p><b>闸门为什么在这里</b>（Batch 1212 / R1 #7）：该 mod 的两条包处理都直接调
     * {@code ItemStack#finishUsingItem}，绕开了原版 {@code Item#use}（{@code SolFoodItemUseMixin}）
     * 与 {@code LivingEntity#startUsingItem}（{@code SolFoodLivingEntityMixin}）上的
     * {@link SolFoodPolicy} 拦截；满饥饿度时受限食物照吃不误，还会走
     * {@code usingConvertsTo} 把空碗换出来。两个包（{@code FinishUsePacket} 与
     * {@code CustomUsingPacket}）的正常结算都从这里过，所以闸门只放一处：命中就原栈返回——
     * {@code FinishUsePacket} 随后 {@code setItemInHand} 写回同一格（等于没动），
     * {@code CustomUsingPacket} 的返回值本来就被丢弃（但食物效果与 {@code Finish} 事件同样不能落账）。</p>
     *
     * <p>{@code unique-item} 那条「缩量 + 还碗」的支路不经过这里，闸门在
     * {@code ImmersiveBowlReturnMixin} 里同口径拦下。</p>
     */
    public static ItemStack finishUsing(ItemStack stack, LivingEntity entity, FinishAction action) {
        if (entity instanceof Player player && SolFoodPolicy.shouldBlockEat(player.level(), player, stack)) {
            return stack;
        }
        return finishWithNotifier(stack, action, (before, result) -> entity instanceof ServerPlayer serverPlayer
                ? EventHooks.onItemUseFinish(serverPlayer, before, 0, result)
                : result);
    }

    /** 顺序契约：快照在结算之前拍，通知在结算之后跑，通知的返回值原样返回。 */
    public static ItemStack finishWithNotifier(ItemStack stack, FinishAction action, FinishNotifier notifier) {
        ItemStack before = stack.copy();
        ItemStack result = action.finish();
        return notifier.afterFinish(before, result);
    }

    private ImmersiveEatingSolBridge() {
    }
}
