package dimblend.experience.compat.cookery;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dimblend.experience.compat.bowls.BowlTestBootstrap;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * 茶壶浮空字第二行（Item 6）的纯函数规则：{@code 水:生水 + 无} / {@code 牛奶 + 红石粉} /
 * {@code 水:纯净 + 红石粉} / {@code 无 + 无}。
 *
 * <p>覆盖水纯度 0..3 与未知/越界回退、非水流体无纯度后缀、空流体、空/非空原料且不带
 * {@code x4}，以及 {@code zh_cn.json} / {@code en_us.json} 的翻译键完整性。</p>
 */
class TeapotFloatingTextRulesTest {

    private static final ResourceLocation WATER = ResourceLocation.withDefaultNamespace("water");
    private static final ResourceLocation MILK = ResourceLocation.withDefaultNamespace("milk");
    private static final ResourceLocation LAVA = ResourceLocation.withDefaultNamespace("lava");
    private static final ResourceLocation EMPTY = ResourceLocation.withDefaultNamespace("empty");

    private static final Component WATER_NAME = Component.translatable("fluid_type.minecraft.water");
    private static final Component MILK_NAME = Component.translatable("fluid_type.minecraft.milk");
    private static final Component EMPTY_NAME = Component.translatable("mco.configure.world.slot.empty");

    @BeforeAll
    static void bootstrap() {
        BowlTestBootstrap.initialize();
    }

    // ---- 常量 / 纯度映射 ----

    @Test
    void keepsKaleidoscopeFloatingLineKeyAndDedicatedRuleKeys() {
        assertEquals("tooltip.kaleidoscope_cookery.teapot.statue.fluid_ingredient",
                TeapotFloatingTextRules.FLUID_INGREDIENT_KEY);
        assertEquals("tooltip.kaleidoscope_cookery.teapot.statue.result",
                TeapotFloatingTextRules.RESULT_KEY);
        assertEquals("tooltip.dimblend_experience.teapot.none", TeapotFloatingTextRules.NONE_KEY);
        assertEquals("tooltip.dimblend_experience.teapot.purity.",
                TeapotFloatingTextRules.PURITY_KEY_PREFIX);
        assertEquals("tooltip.dimblend_experience.teapot.fluid_with_purity",
                TeapotFloatingTextRules.FLUID_WITH_PURITY_KEY);
        assertEquals("tooltip.dimblend_experience.teapot.floating_line2",
                TeapotFloatingTextRules.FLOATING_LINE2_KEY);
        assertEquals("tooltip.dimblend_experience.teapot.item_fluid_with_purity",
                TeapotFloatingTextRules.ITEM_FLUID_WITH_PURITY_KEY);
    }

    @Test
    void purityZeroThroughThreeMapsToExpectedLabelKeys() {
        assertEquals("tooltip.dimblend_experience.teapot.purity.0", TeapotFloatingTextRules.purityLabelKey(0));
        assertEquals("tooltip.dimblend_experience.teapot.purity.1", TeapotFloatingTextRules.purityLabelKey(1));
        assertEquals("tooltip.dimblend_experience.teapot.purity.2", TeapotFloatingTextRules.purityLabelKey(2));
        assertEquals("tooltip.dimblend_experience.teapot.purity.3", TeapotFloatingTextRules.purityLabelKey(3));
        assertEquals(0, TeapotFloatingTextRules.displayPurity(0));
        assertEquals(1, TeapotFloatingTextRules.displayPurity(1));
        assertEquals(2, TeapotFloatingTextRules.displayPurity(2));
        assertEquals(3, TeapotFloatingTextRules.displayPurity(3));
    }

    @Test
    void unknownNegativePurityFallsBackToDirtyAndHighValuesClampToPurified() {
        assertEquals(0, TeapotFloatingTextRules.displayPurity(-1));
        assertEquals(0, TeapotFloatingTextRules.displayPurity(-99));
        assertEquals("tooltip.dimblend_experience.teapot.purity.0", TeapotFloatingTextRules.purityLabelKey(-1));
        assertEquals(3, TeapotFloatingTextRules.displayPurity(4));
        assertEquals(3, TeapotFloatingTextRules.displayPurity(99));
        assertEquals("tooltip.dimblend_experience.teapot.purity.3", TeapotFloatingTextRules.purityLabelKey(4));
    }

    @Test
    void emptyFluidIsNullOrTheEmptySentinel() {
        assertTrue(TeapotFloatingTextRules.isEmptyFluid(null));
        assertTrue(TeapotFloatingTextRules.isEmptyFluid(EMPTY));
        assertFalse(TeapotFloatingTextRules.isEmptyFluid(WATER));
        assertFalse(TeapotFloatingTextRules.isEmptyFluid(MILK));
    }

    // ---- 第一段（流体） ----

    @Test
    void waterFluidShowsNameColonPurityForEveryPurityIncludingUnknown() {
        for (int purity = 0; purity <= 3; purity++) {
            Component fluid = TeapotFloatingTextRules.fluidComponent(WATER, WATER_NAME, purity);
            TranslatableContents contents = translatable(fluid);
            assertEquals(TeapotFloatingTextRules.FLUID_WITH_PURITY_KEY, contents.getKey(), "purity " + purity);
            assertArrayEqualsObjects(new Object[] {WATER_NAME, Component.translatable(
                    "tooltip.dimblend_experience.teapot.purity." + purity)}, contents.getArgs(), "purity " + purity);
        }
        Component unknown = TeapotFloatingTextRules.fluidComponent(WATER, WATER_NAME, -1);
        assertArrayEqualsObjects(new Object[] {WATER_NAME, Component.translatable(
                "tooltip.dimblend_experience.teapot.purity.0")}, translatable(unknown).getArgs(), "unknown purity");
    }

    @Test
    void nonWaterFluidKeepsItsOwnNameWithoutPuritySuffix() {
        Component milk = TeapotFloatingTextRules.fluidComponent(MILK, MILK_NAME, 1);
        assertEquals("fluid_type.minecraft.milk", translatable(milk).getKey());
        assertEquals(0, translatable(milk).getArgs().length);
        assertEquals(MILK_NAME, milk);

        Component lava = TeapotFloatingTextRules.fluidComponent(LAVA, Component.translatable("fluid_type.minecraft.lava"), 3);
        assertEquals("fluid_type.minecraft.lava", translatable(lava).getKey());
    }

    @Test
    void emptyFluidAlwaysShowsNoneIgnoringNameAndPurity() {
        for (ResourceLocation fluidId : new ResourceLocation[] {EMPTY, null}) {
            Component fluid = TeapotFloatingTextRules.fluidComponent(fluidId, EMPTY_NAME, 2);
            assertEquals(TeapotFloatingTextRules.NONE_KEY, translatable(fluid).getKey());
        }
    }

    // ---- 第二段（原料） ----

    @Test
    void emptyOrNullStackShowsNone() {
        assertEquals(TeapotFloatingTextRules.NONE_KEY,
                translatable(TeapotFloatingTextRules.ingredientComponent(null)).getKey());
        assertEquals(TeapotFloatingTextRules.NONE_KEY,
                translatable(TeapotFloatingTextRules.ingredientComponent(ItemStack.EMPTY)).getKey());
    }

    @Test
    void nonEmptyIngredientShowsOnlyHoverNameWithoutCountOrX4() {
        ItemStack fourRedstone = new ItemStack(Items.REDSTONE, 4);
        ItemStack oneRedstone = new ItemStack(Items.REDSTONE, 1);
        ItemStack twelveRedstone = new ItemStack(Items.REDSTONE, 12);

        Component ingredient = TeapotFloatingTextRules.ingredientComponent(fourRedstone);
        TranslatableContents contents = translatable(ingredient);
        assertEquals("item.minecraft.redstone", contents.getKey(), "应只显示物品悬浮名");
        assertEquals(0, contents.getArgs().length, "不能把 x4 / x12 拼进原料名");
        assertEquals(oneRedstone.getHoverName(), ingredient, "1 个与 4 个显示完全一致");
        assertEquals(twelveRedstone.getHoverName(), ingredient, "12 个与 4 个显示完全一致");
        assertFalse(ingredient.getString().contains("x4"));
        assertNotEquals(Component.literal("Redstone Dust x4"), ingredient);
    }

    // ---- 第二行完整组合 ----

    @Test
    void line2UsesPlusSeparatorAndCoversAllCombinations() {
        // 水:生水 + 无
        Component waterRawNone = TeapotFloatingTextRules.line2(WATER, WATER_NAME, 1, ItemStack.EMPTY);
        TranslatableContents line = translatable(waterRawNone);
        assertEquals(TeapotFloatingTextRules.FLOATING_LINE2_KEY, line.getKey());
        assertEquals(2, line.getArgs().length);
        assertEquals(TeapotFloatingTextRules.FLUID_WITH_PURITY_KEY, translatable((Component) line.getArgs()[0]).getKey());
        assertEquals("tooltip.dimblend_experience.teapot.purity.1",
                translatable((Component) ((Object[]) translatable((Component) line.getArgs()[0]).getArgs())[1]).getKey());
        assertEquals(TeapotFloatingTextRules.NONE_KEY, translatable((Component) line.getArgs()[1]).getKey());

        // 牛奶 + 红石粉（不含 x4）
        Component milkRedstone = TeapotFloatingTextRules.line2(MILK, MILK_NAME, 1,
                new ItemStack(Items.REDSTONE, 4));
        TranslatableContents milkLine = translatable(milkRedstone);
        assertEquals(TeapotFloatingTextRules.FLOATING_LINE2_KEY, milkLine.getKey());
        assertEquals("fluid_type.minecraft.milk", translatable((Component) milkLine.getArgs()[0]).getKey());
        assertEquals("item.minecraft.redstone", translatable((Component) milkLine.getArgs()[1]).getKey());

        // 水:纯净 + 红石粉
        Component waterPurifiedRedstone = TeapotFloatingTextRules.line2(WATER, WATER_NAME, 3,
                new ItemStack(Items.REDSTONE, 4));
        Object[] waterArgs = translatable(waterPurifiedRedstone).getArgs();
        assertEquals(TeapotFloatingTextRules.FLUID_WITH_PURITY_KEY, translatable((Component) waterArgs[0]).getKey());
        Object[] fluidArgs = translatable((Component) waterArgs[0]).getArgs();
        assertEquals("tooltip.dimblend_experience.teapot.purity.3", translatable((Component) fluidArgs[1]).getKey());
        assertEquals("item.minecraft.redstone", translatable((Component) waterArgs[1]).getKey());

        // 水(未知 -1) + 红石粉 → 回退 肮脏(0)
        Component waterUnknownRedstone = TeapotFloatingTextRules.line2(WATER, WATER_NAME, -1,
                new ItemStack(Items.REDSTONE, 4));
        Object[] unknownArgs = translatable(waterUnknownRedstone).getArgs();
        Object[] unknownFluidArgs = translatable((Component) unknownArgs[0]).getArgs();
        assertEquals("tooltip.dimblend_experience.teapot.purity.0",
                translatable((Component) unknownFluidArgs[1]).getKey());

        // 无 + 无
        Component noneNone = TeapotFloatingTextRules.line2(EMPTY, EMPTY_NAME, 0, ItemStack.EMPTY);
        Object[] noneArgs = translatable(noneNone).getArgs();
        assertEquals(TeapotFloatingTextRules.NONE_KEY, translatable((Component) noneArgs[0]).getKey());
        assertEquals(TeapotFloatingTextRules.NONE_KEY, translatable((Component) noneArgs[1]).getKey());
    }

    @Test
    void line2AllPurityValuesProduceDistinctFluidSegments() {
        List<String> expected = List.of(
                "tooltip.dimblend_experience.teapot.purity.0",
                "tooltip.dimblend_experience.teapot.purity.1",
                "tooltip.dimblend_experience.teapot.purity.2",
                "tooltip.dimblend_experience.teapot.purity.3");
        for (int purity = 0; purity <= 3; purity++) {
            Component line = TeapotFloatingTextRules.line2(WATER, WATER_NAME, purity, ItemStack.EMPTY);
            Object[] args = translatable(line).getArgs();
            Object[] fluidArgs = translatable((Component) args[0]).getArgs();
            assertEquals(expected.get(purity), translatable((Component) fluidArgs[1]).getKey());
            assertEquals(TeapotFloatingTextRules.NONE_KEY, translatable((Component) args[1]).getKey());
        }
    }

    @Test
    void resultLineIsHiddenWhileBoilingOrOnceBoiled() {
        assertTrue(TeapotFloatingTextRules.shouldHideResultLine(true, false),
                "纯水烧开完成态应隐藏「结果」第二行");
        assertTrue(TeapotFloatingTextRules.shouldHideResultLine(false, true),
                "纯水烧开中（status 1 -> 2 切换/装置驱动窗口）也应隐藏「结果」第二行");
        assertTrue(TeapotFloatingTextRules.shouldHideResultLine(true, true),
                "烧开中且完成态同样隐藏");
        assertFalse(TeapotFloatingTextRules.shouldHideResultLine(false, false),
                "煮茶完成态的结果行原样保留");
    }

    @Test
    void dirtyWaterRefusalMessageExistsInAllThreeLocales() throws IOException {
        String key = "tooltip.dimblend_experience.teapot.add_ingredient.dirty_water";
        Map<String, String> expected = Map.of(
                "zh_cn", "壶里是脏水，不能放入其他材料",
                "zh_tw", "壺裡是髒水，不能放入其他材料",
                "en_us", "The teapot holds dirty water; no ingredients can be added");
        for (Map.Entry<String, String> entry : expected.entrySet()) {
            JsonObject lang = readLang(entry.getKey());
            assertTrue(lang.has(key), entry.getKey() + ".json 缺少 " + key);
            assertEquals(entry.getValue(), lang.get(key).getAsString(), entry.getKey() + " " + key);
            assertFalse(lang.get(key).getAsString().contains("%s"), entry.getKey() + " " + key);
        }
    }

    // ---- Item 3 物品悬浮提示：水 - 生水 ----

    @Test
    void hoverFluidWithPurityUsesDashFormatAndPurityLabel() {
        Component hover = TeapotFloatingTextRules.hoverFluidWithPurity(WATER_NAME, 1);
        TranslatableContents contents = translatable(hover);
        assertEquals(TeapotFloatingTextRules.ITEM_FLUID_WITH_PURITY_KEY, contents.getKey());
        assertEquals(2, contents.getArgs().length);
        assertEquals(WATER_NAME, contents.getArgs()[0]);
        assertEquals("tooltip.dimblend_experience.teapot.purity.1",
                translatable((Component) contents.getArgs()[1]).getKey());

        for (int purity = 0; purity <= 3; purity++) {
            Component line = TeapotFloatingTextRules.hoverFluidWithPurity(WATER_NAME, purity);
            Object[] args = translatable(line).getArgs();
            assertEquals("tooltip.dimblend_experience.teapot.purity." + purity,
                    translatable((Component) args[1]).getKey());
        }
        // 未知/缺失回退 肮脏
        Component unknown = TeapotFloatingTextRules.hoverFluidWithPurity(WATER_NAME, -1);
        assertEquals("tooltip.dimblend_experience.teapot.purity.0",
                translatable((Component) translatable(unknown).getArgs()[1]).getKey());
    }

    // ---- lang 校验 ----

    @Test
    void langKeysExistInZhCnAndEnUsWithExpectedFormatStrings() throws IOException {
        Map<String, String> expectedZh = Map.of(
                TeapotFloatingTextRules.NONE_KEY, "无",
                "tooltip.dimblend_experience.teapot.purity.0", "肮脏",
                "tooltip.dimblend_experience.teapot.purity.1", "生水",
                "tooltip.dimblend_experience.teapot.purity.2", "泉水",
                "tooltip.dimblend_experience.teapot.purity.3", "纯净",
                TeapotFloatingTextRules.FLUID_WITH_PURITY_KEY, "%s:%s",
                TeapotFloatingTextRules.FLOATING_LINE2_KEY, "%s + %s",
                TeapotFloatingTextRules.ITEM_FLUID_WITH_PURITY_KEY, "%s - %s");
        Map<String, String> expectedEn = Map.of(
                TeapotFloatingTextRules.NONE_KEY, "None",
                "tooltip.dimblend_experience.teapot.purity.0", "Dirty",
                "tooltip.dimblend_experience.teapot.purity.1", "Raw",
                "tooltip.dimblend_experience.teapot.purity.2", "Spring",
                "tooltip.dimblend_experience.teapot.purity.3", "Purified",
                TeapotFloatingTextRules.FLUID_WITH_PURITY_KEY, "%s:%s",
                TeapotFloatingTextRules.FLOATING_LINE2_KEY, "%s + %s",
                TeapotFloatingTextRules.ITEM_FLUID_WITH_PURITY_KEY, "%s - %s");

        JsonObject zh = readLang("zh_cn");
        JsonObject en = readLang("en_us");
        for (Map.Entry<String, String> entry : expectedZh.entrySet()) {
            assertTrue(zh.has(entry.getKey()), "zh_cn.json 缺少 " + entry.getKey());
            assertEquals(entry.getValue(), zh.get(entry.getKey()).getAsString(), "zh_cn " + entry.getKey());
        }
        for (Map.Entry<String, String> entry : expectedEn.entrySet()) {
            assertTrue(en.has(entry.getKey()), "en_us.json 缺少 " + entry.getKey());
            assertEquals(entry.getValue(), en.get(entry.getKey()).getAsString(), "en_us " + entry.getKey());
        }
        // 除三条带 %s 的格式键外，其余键不应含占位符
        for (String key : List.of(TeapotFloatingTextRules.NONE_KEY,
                "tooltip.dimblend_experience.teapot.purity.0",
                "tooltip.dimblend_experience.teapot.purity.1",
                "tooltip.dimblend_experience.teapot.purity.2",
                "tooltip.dimblend_experience.teapot.purity.3")) {
            assertFalse(zh.get(key).getAsString().contains("%s"), "zh_cn " + key);
            assertFalse(en.get(key).getAsString().contains("%s"), "en_us " + key);
        }
        for (String key : List.of(TeapotFloatingTextRules.FLUID_WITH_PURITY_KEY,
                TeapotFloatingTextRules.FLOATING_LINE2_KEY,
                TeapotFloatingTextRules.ITEM_FLUID_WITH_PURITY_KEY)) {
            assertEquals(2, countPlaceholders(zh.get(key).getAsString()), "zh_cn " + key);
            assertEquals(2, countPlaceholders(en.get(key).getAsString()), "en_us " + key);
        }
    }

    // ---- helpers ----

    private static TranslatableContents translatable(Component component) {
        assertTrue(component.getContents() instanceof TranslatableContents,
                "应为可翻译组件，实际是 " + component.getContents().getClass());
        return (TranslatableContents) component.getContents();
    }

    private static void assertArrayEqualsObjects(Object[] expected, Object[] actual, String message) {
        assertEquals(expected.length, actual.length, message + " 参数个数");
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], actual[i], message + " 参数[" + i + "]");
        }
    }

    private static int countPlaceholders(String text) {
        int count = 0;
        int index = 0;
        while ((index = text.indexOf("%s", index)) >= 0) {
            count++;
            index += 2;
        }
        return count;
    }

    private static JsonObject readLang(String locale) throws IOException {
        String path = "/assets/dimblend_experience/lang/" + locale + ".json";
        try (InputStream stream = TeapotFloatingTextRulesTest.class.getResourceAsStream(path)) {
            assertNotNull(stream, "资源不存在：" + path);
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}