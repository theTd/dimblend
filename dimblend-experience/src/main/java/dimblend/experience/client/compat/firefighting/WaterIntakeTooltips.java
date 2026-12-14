package dimblend.experience.client.compat.firefighting;

import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

/**
 * 消防抽水机（{@code createfirefightingadd:water_intake}）的三行说明。
 *
 * <p><b>三行字是用户锁定的原文（R5 P1-3），一个字都不许改。</b>
 * 三语各自逐字对齐 {@code WaterIntakeVoidRulesTest} 里钉住的那三条：中文简体是基准，
 * 繁体与英文是它的对照译本，断言同时检查三份语言文件里都有这三条键。</p>
 *
 * <p>行为侧由 {@code WaterIntakeVoidMixin} 承担，这里只把结论写成常显灰字。
 * 口径与全仓其余物品描述一致：{@code ItemTooltipEvent}（游戏总线）+
 * {@link ChatFormatting#GRAY} + 多行 = 多条 {@code Component}，追加在末尾。</p>
 *
 * <p>按注册名匹配，不引用 Fire Fighting Add 的类型；该模组缺席时本类照常可加载、
 * 事件永不命中。注册点在 {@code DimBlendClient#onClientSetup}（刻意不挂
 * {@code @EventBusSubscriber}，零 {@code @SubscribeEvent} 会崩在 Mod Construction）。</p>
 */
public final class WaterIntakeTooltips {

    public static final String LINE_1_KEY = "tooltip.dimblend_experience.water_intake.line1";
    public static final String LINE_2_KEY = "tooltip.dimblend_experience.water_intake.line2";
    public static final String LINE_3_KEY = "tooltip.dimblend_experience.water_intake.line3";

    private static final ResourceLocation WATER_INTAKE_ID =
            ResourceLocation.fromNamespaceAndPath("createfirefightingadd", "water_intake");

    public static void onItemTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        if (stack.isEmpty() || !WATER_INTAKE_ID.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()))) {
            return;
        }
        event.getToolTip().add(Component.translatable(LINE_1_KEY).withStyle(ChatFormatting.GRAY));
        event.getToolTip().add(Component.translatable(LINE_2_KEY).withStyle(ChatFormatting.GRAY));
        event.getToolTip().add(Component.translatable(LINE_3_KEY).withStyle(ChatFormatting.GRAY));
    }

    private WaterIntakeTooltips() {
    }
}
