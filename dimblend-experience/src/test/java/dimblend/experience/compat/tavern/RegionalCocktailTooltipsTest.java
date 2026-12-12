package dimblend.experience.compat.tavern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.compat.bowls.BowlTestBootstrap;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * 区域特调统一版式：文案形状（与无限时长药水同一口径）+ 两个插入点
 * （区域特调行在 {@code 当生效后：} 之前、本区域行在属性块末尾），以及
 * 「酒没有原生属性块时补 {@code EMPTY + 当生效后：}」的分支。
 */
class RegionalCocktailTooltipsTest {

    @BeforeAll
    static void bootstrap() {
        BowlTestBootstrap.initialize();
    }

    @Test
    void specialLineMirrorsAnInfinitePotionEffectLine() {
        Component line = RegionalCocktailTooltips.specialLine();

        TranslatableContents outer = translatable(line);
        assertEquals("potion.withDuration", outer.getKey(), "与 PotionContents#addPotionTooltip 同一格式");
        Object[] args = outer.getArgs();
        assertEquals(2, args.length, "%s (%s) 两个占位：效果名 + 时长");
        assertEquals(RegionalCocktailTooltips.SPECIAL_EFFECT_KEY, key(args[0]));
        assertEquals(RegionalCocktailTooltips.INFINITE_DURATION_KEY, key(args[1]), "时长位固定是原版无限符号");
        assertNotNull(line.getStyle().getColor(), "必须显式染色");
        assertEquals(ChatFormatting.BLUE.getColor(), line.getStyle().getColor().getValue(), "与原版药水效果行同色");
    }

    @Test
    void healthLineUsesItsOwnKeyInAttributeBlue() {
        Component line = RegionalCocktailTooltips.regionalHealthLine();

        assertEquals(RegionalCocktailTooltips.REGIONAL_HEALTH_KEY, translatable(line).getKey(),
                "不能复用 attribute.modifier.plus.0（会渲染成 +10 最大生命值）");
        assertEquals(ChatFormatting.BLUE.getColor(), line.getStyle().getColor().getValue(),
                "属性行是 BLUE，本区域行跟它同色");
    }

    @Test
    void insertsSpecialLineBeforeTheWhenDrankBlockAndHealthAtTheEndOfTheAttributeBlock() {
        // 白色佳人：效果自带 high_heels 的属性修饰符（STEP_HEIGHT +0.5）。
        List<Component> whiteLady = list("白色佳人", " ", "高跟鞋（01:00:00）",
                CommonComponents.EMPTY, whenDrank(), "+0.5 最大行走高度");
        Component special = RegionalCocktailTooltips.specialLine();
        Component health = RegionalCocktailTooltips.regionalHealthLine();

        RegionalCocktailTooltips.decorateTooltip(whiteLady, 0, special, health);

        assertEquals(8, whiteLady.size());
        assertEquals("白色佳人", text(whiteLady.get(0)));
        assertTrue(isSpace(whiteLady.get(1)), "酒馆自己那条空格行不动");
        assertEquals("高跟鞋（01:00:00）", text(whiteLady.get(2)));
        assertSame(special, whiteLady.get(3), "区域特调行紧跟最后一条效果行");
        assertTrue(isEmpty(whiteLady.get(4)), "原版 whenDrank 前的空行仍在区域特调行之后");
        assertEquals("potion.whenDrank", translatable(whiteLady.get(5)).getKey());
        assertEquals("+0.5 最大行走高度", text(whiteLady.get(6)), "原生属性行原样保留");
        assertSame(health, whiteLady.get(7), "本区域行追加在属性块末尾");
    }

    @Test
    void addsWhenDrankBlockWhenTheCocktailHasNoNativeAttributes() {
        List<Component> plain = list("区域鸡尾酒", " ", "速度（01:00:00）");
        Component special = RegionalCocktailTooltips.specialLine();
        Component health = RegionalCocktailTooltips.regionalHealthLine();

        RegionalCocktailTooltips.decorateTooltip(plain, 0, special, health);

        assertEquals(7, plain.size());
        assertSame(special, plain.get(3), "效果行之后接区域特调");
        assertTrue(isEmpty(plain.get(4)), "没有原生属性块时要补 CommonComponents.EMPTY");
        TranslatableContents header = translatable(plain.get(5));
        assertEquals("potion.whenDrank", header.getKey(), "补出来的标题就是原版 当生效后：");
        assertEquals(ChatFormatting.DARK_PURPLE.getColor(), plain.get(5).getStyle().getColor().getValue());
        assertSame(health, plain.get(6));
    }

    @Test
    void keepsEveryAdvancedTooltipFooterLineBelowBothInsertedLines() {
        Component special = RegionalCocktailTooltips.specialLine();
        Component health = RegionalCocktailTooltips.regionalHealthLine();

        // F3+H：注册名恒有 1 行
        List<Component> withAttributes = list(
                "白色佳人", " ", "高跟鞋（01:00:00）", CommonComponents.EMPTY, whenDrank(), "+0.5 最大行走高度",
                "kaleidoscope_tavern:white_lady");
        RegionalCocktailTooltips.decorateTooltip(withAttributes, 1, special, health);
        assertEquals(9, withAttributes.size());
        assertSame(special, withAttributes.get(3));
        assertSame(health, withAttributes.get(7), "本区域行在注册名之前");
        assertEquals("kaleidoscope_tavern:white_lady", text(withAttributes.get(8)), "注册名必须仍在最后");

        // 无属性 + 三行尾巴（耐久了/注册名/组件数）：补出来的块整段落在尾巴之前
        List<Component> noAttributes = list(
                "区域鸡尾酒", " ", "速度（01:00:00）", "Durability: 3 / 4", "kaleidoscope_tavern:cocktail",
                "Components: 2");
        RegionalCocktailTooltips.decorateTooltip(noAttributes, 3, special, health);
        assertEquals(10, noAttributes.size());
        assertSame(special, noAttributes.get(3));
        assertTrue(isEmpty(noAttributes.get(4)));
        assertEquals("potion.whenDrank", translatable(noAttributes.get(5)).getKey());
        assertSame(health, noAttributes.get(6));
        assertEquals(List.of("Durability: 3 / 4", "kaleidoscope_tavern:cocktail", "Components: 2"),
                List.of(text(noAttributes.get(7)), text(noAttributes.get(8)), text(noAttributes.get(9))));
    }

    @Test
    void loreLinesDoNotFakeAnEffectBlockButReuseTheRealSpacer() {
        Component special = RegionalCocktailTooltips.specialLine();
        Component health = RegionalCocktailTooltips.regionalHealthLine();

        // Lore 行不是空白行：效果块不存在，必须先补一条空格行
        List<Component> loreOnly = list("区域鸡尾酒", "Lore line 1", "Lore line 2");
        RegionalCocktailTooltips.decorateTooltip(loreOnly, 0, special, health);
        assertEquals(8, loreOnly.size(), "物品名 + 两行 Lore + 空行 + 区域特调 + EMPTY + 当生效后 + 本区域");
        assertEquals(1, spaceCount(loreOnly), "只补一条效果块空格行");
        assertTrue(isSpace(loreOnly.get(3)));
        assertSame(special, loreOnly.get(4));

        // Lore + 效果块：复用酒馆自己那条空格行，不重复补
        List<Component> loreAndEffects = list("区域鸡尾酒", "Lore line 1", " ", "速度（01:00:00）");
        RegionalCocktailTooltips.decorateTooltip(loreAndEffects, 0, special, health);
        assertEquals(1, spaceCount(loreAndEffects), "空行只该有酒馆自己那一条");
        assertSame(special, loreAndEffects.get(4));
    }

    @Test
    void clampsAndToleratesMissingArguments() {
        Component special = RegionalCocktailTooltips.specialLine();
        Component health = RegionalCocktailTooltips.regionalHealthLine();

        List<Component> shortTooltip = list("区域鸡尾酒");
        RegionalCocktailTooltips.decorateTooltip(shortTooltip, 9, special, health);
        assertEquals(6, shortTooltip.size(), "尾巴行数比列表还长时按 0 处理，不得越界");
        assertTrue(isSpace(shortTooltip.get(1)));
        assertSame(special, shortTooltip.get(2));

        RegionalCocktailTooltips.decorateTooltip(null, 0, special, health);
        List<Component> untouched = list("区域鸡尾酒");
        RegionalCocktailTooltips.decorateTooltip(untouched, 0, null, health);
        RegionalCocktailTooltips.decorateTooltip(untouched, 0, special, null);
        assertEquals(1, untouched.size(), "任一插入行缺失时什么都不插");
    }

    @Test
    void countsOnlyTheFooterLinesVanillaAppendsLast() {
        ItemStack pristine = new ItemStack(Items.DIAMOND_PICKAXE);
        ItemStack damaged = new ItemStack(Items.DIAMOND_PICKAXE);
        damaged.setDamageValue(3);

        assertEquals(0, RegionalCocktailTooltips.advancedFooterLines(pristine, false), "没开高级提示时没有尾巴");
        assertEquals(0, RegionalCocktailTooltips.advancedFooterLines(null, false), "advanced=false 不该碰栈");

        int base = RegionalCocktailTooltips.advancedFooterLines(pristine, true);
        assertTrue(base >= 1, "注册名那一行恒有");
        assertEquals(base + 1, RegionalCocktailTooltips.advancedFooterLines(damaged, true),
                "伤害过的物品多一行 item.durability");
        assertTrue(RegionalCocktailTooltips.advancedFooterLines(damaged, true) <= 3, "尾巴最多三行");
    }

    private static List<Component> list(Object... entries) {
        List<Component> out = new ArrayList<>();
        for (Object entry : entries) {
            out.add(entry instanceof Component component ? component : Component.literal((String) entry));
        }
        return out;
    }

    private static Component whenDrank() {
        return Component.translatable("potion.whenDrank").withStyle(ChatFormatting.DARK_PURPLE);
    }

    private static boolean isSpace(Component component) {
        return component.getContents() instanceof PlainTextContents literal && " ".equals(literal.text());
    }

    private static boolean isEmpty(Component component) {
        return component.getContents() instanceof PlainTextContents literal && literal.text().isEmpty();
    }

    private static int spaceCount(List<Component> tooltip) {
        return (int) tooltip.stream().filter(RegionalCocktailTooltipsTest::isSpace).count();
    }

    private static String text(Component component) {
        return component.getContents() instanceof PlainTextContents literal ? literal.text() : "";
    }

    private static TranslatableContents translatable(Component component) {
        return (TranslatableContents) component.getContents();
    }

    private static String key(Object arg) {
        return ((TranslatableContents) ((Component) arg).getContents()).getKey();
    }
}
