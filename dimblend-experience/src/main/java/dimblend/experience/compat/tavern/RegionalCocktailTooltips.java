package dimblend.experience.compat.tavern;

import com.github.ysbbbbbb.kaleidoscopetavern.item.CocktailBlockItem;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

/**
 * 森罗酒馆调酒的「区域特调」统一效果说明格式（对齐白色佳人）。
 *
 * <p>目标版式（白色佳人为例，括号内是来源）：</p>
 * <pre>
 * 白色佳人                         ← 物品名
 * (空格行)                         ← 酒馆 CommonComponents.space()
 * 高跟鞋（01:00:00）               ← PotionContents 效果行（BLUE）
 * 区域特调（∞）                    ← 本类插入（BLUE），紧跟最后一条效果行
 * (空行)                           ← PotionContents 的 CommonComponents.EMPTY
 * 当生效后：                        ← potion.whenDrank（DARK_PURPLE）
 * +0.5 最大行走高度                ← 效果自带的属性修饰符行（BLUE）
 * 本区域 生命上限+10               ← 本类追加（BLUE），属性块末尾
 * </pre>
 *
 * <p><b>为什么不能像旧实现那样插在 {@code size - advancedFooterLines}。</b>那个位置是整个
 * {@code appendHoverText} 输出的末尾——有属性修饰符的酒（白色佳人的 {@code high_heels}）
 * 会把「区域特调」压到 {@code 当生效后：} 与属性行下面，顺序正好反了。正确插入点是
 * <b>{@code whenDrank} 行之前的空行之前</b>：{@code PotionContents#addPotionTooltip} 只会在
 * 「至少有一条属性修饰符」时补 {@code CommonComponents.EMPTY} + {@code potion.whenDrank}，
 * 所以这一行同时是「有没有属性块」的判据。</p>
 *
 * <p>没有属性块的酒要补出规格要求的那段：{@code EMPTY} + {@code 当生效后：}（DARK_PURPLE）
 * + 本区域行，再接在效果块之后、高级提示尾巴之前。{@code 本区域 生命上限+10} 用专用键
 * （{@code tooltip.dimblend_experience.regional_special_health}），不能用
 * {@code attribute.modifier.plus.0}——那会渲染成 {@code +10 最大生命值} 且颜色/语义都不对。</p>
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
    /** 原版「当生效后：」头（属性修饰符块的标题）。 */
    public static final String WHEN_DRANK_KEY = "potion.whenDrank";
    /** 「本区域 生命上限+10」专用键（不能复用属性修饰符格式）。 */
    public static final String REGIONAL_HEALTH_KEY = "tooltip.dimblend_experience.regional_special_health";

    public static void onItemTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        if (stack.isEmpty() || !TavernItems.isEligibleCocktail(stack)) {
            return;
        }
        decorateTooltip(event.getToolTip(), advancedFooterLines(stack, event.getFlags().isAdvanced()),
                specialLine(), regionalHealthLine());
    }

    /** 蓝色「区域特调 (**)」：与 {@code PotionContents#addPotionTooltip} 的效果行同构。 */
    public static Component specialLine() {
        return Component.translatable(POTION_WITH_DURATION_KEY,
                        Component.translatable(SPECIAL_EFFECT_KEY),
                        Component.translatable(INFINITE_DURATION_KEY))
                .withStyle(ChatFormatting.BLUE);
    }

    /** 蓝色「本区域 生命上限+10」：属性行的颜色，但文案不走 {@code attribute.modifier.*}。 */
    public static Component regionalHealthLine() {
        return Component.translatable(REGIONAL_HEALTH_KEY).withStyle(ChatFormatting.BLUE);
    }

    /**
     * 把两条区域特调行按目标版式插进 tooltip；纯函数，便于单测覆盖
     * 「有 / 无属性块」「有 / 无 Lore」「有 / 无高级提示尾巴」。
     *
     * <ol>
     *   <li><b>有属性块</b>（tooltip 里存在 {@code potion.whenDrank} 行）：区域特调行插在
     *       {@code whenDrank} 前的空行之前（跳过连续空行），本区域行追加在属性块末尾。</li>
     *   <li><b>无属性块</b>：区域特调行接在效果块末尾，然后补 {@code EMPTY} +
     *       {@code 当生效后：} + 本区域行。</li>
     * </ol>
     *
     * <p>两处插入都避开 {@code advancedFooterLines} 条高级提示尾巴（耐久 / 注册名 / 组件数），
     * 它们由 {@code ItemStack#getTooltipLines} 在最后追加。</p>
     *
     * @param advancedFooterLines 高级提示尾巴的行数（未开高级提示时传 0）
     */
    public static void decorateTooltip(List<Component> tooltip, int advancedFooterLines,
            Component specialLine, Component healthLine) {
        if (tooltip == null || specialLine == null || healthLine == null) {
            return;
        }
        int footer = Math.max(0, Math.min(advancedFooterLines, Math.max(0, tooltip.size() - 1)));
        int contentEnd = Math.max(1, tooltip.size() - footer);
        int whenDrank = indexOfWhenDrank(tooltip, contentEnd);
        if (whenDrank >= 0) {
            int insertAt = whenDrank;
            while (insertAt > 1 && isEmptyLine(tooltip.get(insertAt - 1))) {
                insertAt--;
            }
            insertAt = ensureEffectBlock(tooltip, insertAt);
            tooltip.add(insertAt, specialLine);
            // 属性块末尾 = 全部内容之后、高级提示尾巴之前；插入后重新按当前长度算下标。
            tooltip.add(tooltip.size() - footer, healthLine);
            return;
        }
        int insertAt = ensureEffectBlock(tooltip, contentEnd);
        tooltip.add(insertAt, specialLine);
        int blockStart = tooltip.size() - footer;
        tooltip.add(blockStart, CommonComponents.EMPTY);
        tooltip.add(blockStart + 1, whenDrankLine());
        tooltip.add(blockStart + 2, healthLine);
    }

    /** 补出来的「当生效后：」标题行（与 {@code PotionContents} 同色）。 */
    private static Component whenDrankLine() {
        return Component.translatable(WHEN_DRANK_KEY).withStyle(ChatFormatting.DARK_PURPLE);
    }

    /** 找不到 {@code whenDrank} 行时补一条效果块分隔行，返回真正可用的插入下标。 */
    private static int ensureEffectBlock(List<Component> tooltip, int insertAt) {
        if (hasEffectBlockSpacer(tooltip, insertAt)) {
            return insertAt;
        }
        tooltip.add(insertAt, CommonComponents.space());
        return insertAt + 1;
    }

    /** {@code [1, endExclusive)} 里第一条 {@code potion.whenDrank} 行的下标；没有则 -1。 */
    private static int indexOfWhenDrank(List<Component> tooltip, int endExclusive) {
        for (int i = 1; i < endExclusive && i < tooltip.size(); i++) {
            if (tooltip.get(i).getContents() instanceof TranslatableContents translatable
                    && WHEN_DRANK_KEY.equals(translatable.getKey())) {
                return i;
            }
        }
        return -1;
    }

    /** 空行判据：{@code CommonComponents.EMPTY} 与 {@code Component.literal("")} 都是空文本。 */
    private static boolean isEmptyLine(Component component) {
        return component.getContents() instanceof PlainTextContents literal && literal.text().isEmpty();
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
