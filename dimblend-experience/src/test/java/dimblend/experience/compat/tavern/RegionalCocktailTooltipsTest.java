package dimblend.experience.compat.tavern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.compat.bowls.BowlTestBootstrap;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * 区域特调效果行：文案形状（与无限时长药水同一口径）+ 插入位置（效果块末尾，跳到高级提示尾巴之前）。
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
    void appendsAfterTheEffectBlockAndOnlyOpensOneWhenThereIsNone() {
        Component line = RegionalCocktailTooltips.specialLine();

        // 有现成效果行：直接接在效果块末尾，不再补空行（酒馆自己已经补过一条）
        List<Component> withEffects = list("Cocktail", " ", "Speed", "Jump Boost");
        RegionalCocktailTooltips.insertRegionalSpecialLine(withEffects, 0, line);
        assertEquals(5, withEffects.size());
        assertSame(line, withEffects.get(4));
        assertEquals(1, spaceCount(withEffects), "空行只该有酒馆自己那一条");

        // 没有任何可见效果：先补一条空行，避免蓝字贴着物品名
        List<Component> bare = list("Cocktail");
        RegionalCocktailTooltips.insertRegionalSpecialLine(bare, 0, line);
        assertEquals(3, bare.size(), "物品名 + 空行 + 蓝字");
        assertTrue(isSpace(bare.get(1)));
        assertSame(line, bare.get(2));
    }

    @Test
    void keepsEveryAdvancedTooltipFooterLineBelowTheEffectLine() {
        Component line = RegionalCocktailTooltips.specialLine();

        // F3+H：注册名恒有 1 行
        List<Component> oneFooter = list("Cocktail", "kaleidoscope_tavern:cocktail");
        RegionalCocktailTooltips.insertRegionalSpecialLine(oneFooter, 1, line);
        assertEquals(4, oneFooter.size());
        assertTrue(isSpace(oneFooter.get(1)));
        assertSame(line, oneFooter.get(2));
        assertEquals("kaleidoscope_tavern:cocktail", text(oneFooter.get(3)), "注册名必须仍在最后");

        // 伤害过（耐久）+ 注册名 + 组件数：三行尾巴全部留在提示行之后
        List<Component> fullFooter =
                list("Cocktail", "Durability: 3 / 4", "kaleidoscope_tavern:cocktail", "Components: 2");
        RegionalCocktailTooltips.insertRegionalSpecialLine(fullFooter, 3, line);
        assertEquals(6, fullFooter.size());
        assertSame(line, fullFooter.get(2));
        assertEquals(List.of("Durability: 3 / 4", "kaleidoscope_tavern:cocktail", "Components: 2"),
                List.of(text(fullFooter.get(3)), text(fullFooter.get(4)), text(fullFooter.get(5))));

        // 效果块 + 三行尾巴：蓝字仍落在效果块末尾
        List<Component> effectsAndFooter = list(
                "Cocktail", " ", "Speed", "Jump Boost", "Durability: 3 / 4", "kaleidoscope_tavern:cocktail",
                "Components: 2");
        RegionalCocktailTooltips.insertRegionalSpecialLine(effectsAndFooter, 3, line);
        assertEquals(8, effectsAndFooter.size());
        assertSame(line, effectsAndFooter.get(4));
        assertEquals("Durability: 3 / 4", text(effectsAndFooter.get(5)), "尾巴顺序不动");
    }

    @Test
    void loreLinesDoNotFakeAnEffectBlockButReuseTheRealSpacer() {
        Component line = RegionalCocktailTooltips.specialLine();

        // Lore 行不是空白行：不能因为「插到下标 3」就以为效果块已经在，必须补一条空行
        List<Component> loreOnly = list("Cocktail", "Lore line 1", "Lore line 2");
        RegionalCocktailTooltips.insertRegionalSpecialLine(loreOnly, 0, line);
        assertEquals(5, loreOnly.size(), "物品名 + 两行 Lore + 空行 + 蓝字");
        assertEquals(1, spaceCount(loreOnly), "Lore 之后必须补且只补一条空行");
        assertTrue(isSpace(loreOnly.get(3)));
        assertSame(line, loreOnly.get(4));

        // Lore + 效果块：复用酒馆自己那条空格行，不重复补
        List<Component> loreAndEffects = list("Cocktail", "Lore line 1", " ", "Speed");
        RegionalCocktailTooltips.insertRegionalSpecialLine(loreAndEffects, 0, line);
        assertEquals(5, loreAndEffects.size());
        assertEquals(1, spaceCount(loreAndEffects), "空行只该有酒馆自己那一条");
        assertSame(line, loreAndEffects.get(4));
    }

    @Test
    void clampsAndToleratesMissingArguments() {
        Component line = RegionalCocktailTooltips.specialLine();

        List<Component> shortTooltip = list("Cocktail");
        RegionalCocktailTooltips.insertRegionalSpecialLine(shortTooltip, 9, line);
        assertEquals(3, shortTooltip.size(), "尾巴行数比列表还长时按 0 处理，不得越界");
        assertSame(line, shortTooltip.get(2));

        RegionalCocktailTooltips.insertRegionalSpecialLine(null, 0, line);
        List<Component> untouched = list("Cocktail");
        RegionalCocktailTooltips.insertRegionalSpecialLine(untouched, 0, null);
        assertEquals(1, untouched.size(), "line 为 null 时什么都不插");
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

    private static List<Component> list(String... texts) {
        List<Component> out = new ArrayList<>();
        for (String text : texts) {
            out.add(Component.literal(text));
        }
        return out;
    }

    private static boolean isSpace(Component component) {
        return component.getContents() instanceof PlainTextContents literal && " ".equals(literal.text());
    }

    private static int spaceCount(List<Component> tooltip) {
        return (int) tooltip.stream().filter(RegionalCocktailTooltipsTest::isSpace).count();
    }

    private static String text(Component component) {
        return component.getContents() instanceof PlainTextContents literal
                ? literal.text()
                : String.valueOf(component.getContents());
    }

    private static TranslatableContents translatable(Component component) {
        assertTrue(component.getContents() instanceof TranslatableContents,
                "期望可翻译组件，实际是 " + component.getContents().getClass());
        return (TranslatableContents) component.getContents();
    }

    private static String key(Object arg) {
        assertTrue(arg instanceof Component, "potion.withDuration 的参数必须是 Component");
        return translatable((Component) arg).getKey();
    }
}
