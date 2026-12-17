package dimblend.experience.compat.cookery;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * 浑浊热水壶瓶装配方的“额外掉 1 个泥土到地上”。
 *
 * <p><b>为什么用 {@code PlayerEvent.ItemCraftedEvent}：</b>该事件在 {@code ResultSlot#checkTakeAchievements}
 * 里、<b>原料扣减之前</b>触发（{@code craftMatrix} 里仍是合成前的原料），所以能看见
 * {@code muddy_hot_kettle}。每次合成触发一次：</p>
 * <ul>
 *   <li>普通点击结果格：{@code ResultSlot#onTake} → {@code checkTakeAchievements(结果栈)}，
 *       {@code crafted.getCount()} = 配方产物数量（浑浊配方 = 1）；</li>
 *   <li>Shift 批量合成：{@code CraftingMenu#quickMoveStack(0)} 每轮循环做一次合成，
 *       {@code ResultSlot#onQuickCraft(itemstack1, itemstack)} → {@code checkTakeAchievements(itemstack1)}。
 *       注意此时 {@code itemstack1} 已被 {@code moveItemStackTo} 搬空 —— 事件里的
 *       {@code getCrafting()} 是 0 个的空栈，但每轮仍各触发一次事件、且 {@code craftMatrix} 里
 *       仍有那一份浑浊热水壶。所以数量按 {@code max(1, crafted.getCount())} 计：
 *       普通点击 = 1，Shift 每轮 = 1。</li>
 * </ul>
 *
 * <p>只在服务端执行（{@code player.level().isClientSide()} 时直接返回），用 {@code player.drop} 落在脚下。</p>
 */
public final class HotKettleCraftingEvents {

    public static void onItemCrafted(PlayerEvent.ItemCraftedEvent event) {
        Player player = event.getEntity();
        if (player.level().isClientSide()) {
            return;
        }
        Container matrix = event.getInventory();
        List<ItemStack> slots = new ArrayList<>(matrix.getContainerSize());
        for (int i = 0; i < matrix.getContainerSize(); i++) {
            slots.add(matrix.getItem(i));
        }
        int dirt = dirtDrops(event.getCrafting(), slots);
        if (dirt > 0) {
            player.drop(new ItemStack(Items.DIRT, dirt), false);
        }
    }

    /**
     * 这次合成该掉几个泥土（纯逻辑，便于单测）。
     *
     * @param crafted      事件里的合成产物栈（Shift 批量合成时可能为空栈，见类注释）
     * @param matrixSlots  合成格里的原料（触发事件时尚未扣减）
     */
    public static int dirtDrops(ItemStack crafted, List<ItemStack> matrixSlots) {
        if (crafted == null || matrixSlots == null) {
            return 0;
        }
        // 产物栈非空时确认“确实是我们的纯净水瓶合成”，避免同格里别的配方误掉土
        if (!crafted.isEmpty() && !HotKettleBottlingRecipe.isPurifiedWaterBottle(crafted)) {
            return 0;
        }
        int muddyKettles = 0;
        for (ItemStack stack : matrixSlots) {
            if (HotKettleBlocks.isMuddyHotKettle(stack)) {
                muddyKettles++;
            }
        }
        if (muddyKettles <= 0) {
            return 0;
        }
        int perCraft = Math.max(1, crafted.getCount());
        return muddyKettles * perCraft * HotKettlePourRules.DIRT_PER_MUDDY_POUR;
    }

    private HotKettleCraftingEvents() {
    }
}