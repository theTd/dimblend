package dimblend.experience.client;

import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

/**
 * Cold Sweat 壁炉（{@code cold_sweat:hearth}）的三行「列车用法」说明。
 *
 * <p>行为侧已由 {@code HearthSablePlayerGateMixin} + {@code SableHearthOccupancy} 实现
 * （整车为单位的温度调节；只有玩家在对应车厢上时才工作），这里只是把结论写成常显灰字。
 * 口径与全仓 10 处物品描述一致：{@code ItemTooltipEvent}（游戏总线）+ {@link ChatFormatting#GRAY}
 * + 多行 = 多条 {@code Component}。</p>
 *
 * <p>按注册名匹配，不引用 Cold Sweat 类型；Cold Sweat 缺席时本类照常可加载、事件永不命中。
 * 注册点在 {@code DimBlendClient#onClientSetup}（刻意不挂 {@code @EventBusSubscriber}，
 * 零 {@code @SubscribeEvent} 会崩在 Mod Construction，见 dimblend-dev §8.86）。</p>
 */
public final class HearthTooltips {

    public static final String ON_TRAIN_KEY = "tooltip.dimblend_experience.hearth.train";
    public static final String WHOLE_TRAIN_KEY = "tooltip.dimblend_experience.hearth.temperature";
    public static final String PLAYER_REQUIRED_KEY = "tooltip.dimblend_experience.hearth.player";

    private static final ResourceLocation HEARTH_ID =
            ResourceLocation.fromNamespaceAndPath("cold_sweat", "hearth");

    public static void onItemTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        if (stack.isEmpty() || !HEARTH_ID.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()))) {
            return;
        }
        event.getToolTip().add(Component.translatable(ON_TRAIN_KEY).withStyle(ChatFormatting.GRAY));
        event.getToolTip().add(Component.translatable(WHOLE_TRAIN_KEY).withStyle(ChatFormatting.GRAY));
        event.getToolTip().add(Component.translatable(PLAYER_REQUIRED_KEY).withStyle(ChatFormatting.GRAY));
    }

    private HearthTooltips() {
    }
}
