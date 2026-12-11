package dimblend.experience.compat.tavern;

import com.github.ysbbbbbb.kaleidoscopetavern.item.CocktailBlockItem;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

/**
 * 森罗酒馆调酒的「区域特调」效果行：蓝色 {@code 区域特调 (**)}。
 *
 * <p>口径与「一口闷掉整瓶药水」的原版提示一致：效果名 + 无限时长，走
 * {@code potion.withDuration} + {@code effect.duration.infinite}，颜色与原版药水效果行
 * 同为 {@link ChatFormatting#BLUE}。行插入在<b>效果块末尾</b>（而不是整个 tooltip 末尾），
 * 因为 {@code CocktailBlockItem#appendHoverText} 先放一条
 * {@code CommonComponents.space()}、再追加所有必定生效的效果行；高级提示（F3+H）下的
 * 耐久 / 注册名 / 组件数三行在 {@code ItemStack#getTooltipLines} 里是<b>最后</b>追加的，
 * 不跳过它们会把效果行压到注册名下面去。</p>
 *
 * <p>判定复用 {@link RegionalCocktailRules#isEligibleCocktail}（与
 * {@code RegionalCocktailEvents#onDrinkFinished} 同一张表：{@code mystery_cocktail} 与
 * {@code molotov} 排除、签名特调与扩展 mod 的调酒一并覆盖）。第三方类型
 * （{@link CocktailBlockItem}）收在惰性内部类里，酒馆缺席时本类照常可加载。</p>
 *
 * <p>本类<b>刻意不挂</b>{@code @EventBusSubscriber}（零 {@code @SubscribeEvent} 会崩在
 * Mod Construction，见 dimblend-dev §8.86）；注册点在
 * {@code DimBlendClient#onClientSetup}，并用 {@code ModList} 的
 * {@code kaleidoscope_tavern} 在场性门控。</p>
 */
public final class RegionalCocktailTooltips {

    /** 本 mod 注册的效果：{@code dimblend_experience:regional_special}。 */
    public static final String SPECIAL_EFFECT_KEY = "effect.dimblend_experience.regional_special";
    /** 原版「无限时长」占位（药水效果行的时长位）。 */
    public static final String INFINITE_DURATION_KEY = "effect.duration.infinite";
    /** 原版药水效果行格式：{@code %s (%s)}。 */
    public static final String POTION_WITH_DURATION_KEY = "potion.withDuration";

    public static void onItemTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        if (stack.isEmpty() || !TavernItems.isEligibleCocktail(stack)) {
            return;
        }
        insertRegionalSpecialLine(event.getToolTip(), advancedFooterLines(stack, event.getFlags().isAdvanced()),
                specialLine());
    }

    /** 蓝色「区域特调 (**)」：与 {@code PotionContents#addPotionTooltip} 的效果行同构。 */
    public static Component specialLine() {
        return Component.translatable(POTION_WITH_DURATION_KEY,
                        Component.translatable(SPECIAL_EFFECT_KEY),
                        Component.translatable(INFINITE_DURATION_KEY))
                .withStyle(ChatFormatting.BLUE);
    }

    /**
     * 把效果行插到效果块末尾；纯函数，便于单测覆盖「有 / 无效果行」「有 / 无 Lore」「有 / 无高级提示尾巴」。
     *
     * <p>插入下标 = {@code size - advancedFooterLines}。效果块是否存在不靠行号猜：{@code
     * CocktailBlockItem#appendHoverText} 只要有必定生效的效果，就<b>恒</b>在效果行前补一条
     * {@link CommonComponents#space()}，而 Lore / 高级提示尾巴都不带这种独立空白行。所以在
     * {@code [1, insertAt)} 区间里找那条空白行即可——找不到才补一条，与酒馆自己开效果块的方式一致，
     * 避免蓝色行贴着物品名；找到就说明效果块已经在，直接接在块尾（有 Lore 时 {@code insertAt > 1}
     * 也不再误判成「没有效果块」）。</p>
     *
     * @param advancedFooterLines 高级提示尾巴的行数（未开高级提示时传 0）；
     *                            只给 {@code boolean advanced} 不够，因为尾巴是 1~3 行（注册名恒有、
     *                            耐久与组件数按需），把 1 写死会把伤害过的调酒排到注册名之后。
     */
    public static void insertRegionalSpecialLine(List<Component> tooltip, int advancedFooterLines, Component line) {
        if (tooltip == null || line == null) {
            return;
        }
        int size = tooltip.size();
        int footer = Math.max(0, Math.min(advancedFooterLines, Math.max(0, size - 1)));
        int insertAt = Math.max(1, size - footer);
        if (!hasEffectBlockSpacer(tooltip, insertAt)) {
            tooltip.add(insertAt, CommonComponents.space());
            insertAt++;
        }
        tooltip.add(Math.min(insertAt, tooltip.size()), line);
    }

    /** 效果块的存在性判据：{@code [1, endExclusive)} 区间里是否有酒馆补的那条独立空格行。 */
    private static boolean hasEffectBlockSpacer(List<Component> tooltip, int endExclusive) {
        for (int i = 1; i < endExclusive && i < tooltip.size(); i++) {
            if (tooltip.get(i).getContents() instanceof PlainTextContents literal
                    && " ".equals(literal.text())) {
                return true;
            }
        }
        return false;
    }

    /**
     * 高级提示尾巴的行数，逐条对齐 {@code ItemStack#getTooltipLines} 的追加顺序：
     * 耐久（仅伤害过）→ 注册名（恒有）→ {@code item.components}（仅组件数 &gt; 0）。
     */
    static int advancedFooterLines(ItemStack stack, boolean advanced) {
        if (!advanced) {
            return 0;
        }
        int footer = 1;
        if (stack.isDamaged()) {
            footer++;
        }
        if (stack.getComponents().size() > 0) {
            footer++;
        }
        return footer;
    }

    /**
     * 唯一引用酒馆类型的入口：只有酒馆在场（注册点已门控）才会被调用，缺席时本类其余静态
     * 成员照常工作。
     */
    private static final class TavernItems {
        private static boolean isEligibleCocktail(ItemStack stack) {
            return RegionalCocktailRules.isEligibleCocktail(
                    BuiltInRegistries.ITEM.getKey(stack.getItem()), stack.getItem() instanceof CocktailBlockItem);
        }
    }

    private RegionalCocktailTooltips() {
    }
}
