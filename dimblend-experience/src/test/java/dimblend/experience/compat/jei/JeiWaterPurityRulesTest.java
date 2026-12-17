package dimblend.experience.compat.jei;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dimblend.experience.compat.cookery.TeapotWaterBoilingRules;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.ChatFormatting;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * JEI 水纯度展示规则（{@link JeiWaterPurityRules}）与语言键覆盖：
 *
 * <ul>
 *   <li>只有 {@code minecraft:water} 且 {@code minecraft:custom_data} 显式带 {@code Purity}
 *       （0..3）才出 tooltip 行 / 角标；无标签水、非水、越界值一律不装饰。</li>
 *   <li>颜色与 YAT 1.5.2 水瓶 {@code WaterPurity.purityComponent} 精确一致。</li>
 *   <li>三条合成烧水 JEI 配方的 id ↔ 源水纯度 ↔ 产出热水壶映射。</li>
 *   <li>zh_cn / en_us 语言文件含全部新增键且为合法 UTF-8 JSON。</li>
 * </ul>
 */
class JeiWaterPurityRulesTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void explicitPurityRequiresPresentKeyAndRange() {
        assertEquals(JeiWaterPurityRules.PURITY_NONE, JeiWaterPurityRules.explicitPurity(false, 2));
        assertEquals(JeiWaterPurityRules.PURITY_NONE, JeiWaterPurityRules.explicitPurity(false, 0));
        for (int purity = 0; purity <= 3; purity++) {
            assertEquals(purity, JeiWaterPurityRules.explicitPurity(true, purity));
        }
        assertEquals(JeiWaterPurityRules.PURITY_NONE, JeiWaterPurityRules.explicitPurity(true, -1));
        assertEquals(JeiWaterPurityRules.PURITY_NONE, JeiWaterPurityRules.explicitPurity(true, 4));
        assertEquals(JeiWaterPurityRules.PURITY_NONE, JeiWaterPurityRules.explicitPurity(true, 99));
        assertTrue(JeiWaterPurityRules.isExplicitPurity(0));
        assertTrue(JeiWaterPurityRules.isExplicitPurity(3));
        assertTrue(!JeiWaterPurityRules.isExplicitPurity(-1));
        assertTrue(!JeiWaterPurityRules.isExplicitPurity(4));
    }

    @Test
    void purityOfDecoratesOnlyExplicitlyTaggedWater() {
        assertEquals(JeiWaterPurityRules.PURITY_NONE, JeiWaterPurityRules.purityOf(null));
        assertEquals(JeiWaterPurityRules.PURITY_NONE, JeiWaterPurityRules.purityOf(FluidStack.EMPTY));
        assertEquals(JeiWaterPurityRules.PURITY_NONE, JeiWaterPurityRules.purityOf(new FluidStack(Fluids.WATER, 1000)));

        FluidStack otherTag = new FluidStack(Fluids.WATER, 1000);
        otherTag.set(DataComponents.CUSTOM_DATA, CustomData.EMPTY.update(tag -> tag.putInt("Other", 3)));
        assertEquals(JeiWaterPurityRules.PURITY_NONE, JeiWaterPurityRules.purityOf(otherTag));

        FluidStack lava = new FluidStack(Fluids.LAVA, 1000);
        lava.set(DataComponents.CUSTOM_DATA, CustomData.EMPTY.update(tag -> tag.putInt("Purity", 1)));
        assertEquals(JeiWaterPurityRules.PURITY_NONE, JeiWaterPurityRules.purityOf(lava));

        for (int purity = 0; purity <= 3; purity++) {
            int expected = purity;
            FluidStack water = new FluidStack(Fluids.WATER, 1000);
            water.set(DataComponents.CUSTOM_DATA, CustomData.EMPTY.update(tag -> tag.putInt("Purity", expected)));
            assertEquals(expected, JeiWaterPurityRules.purityOf(water));
        }

        FluidStack outOfRange = new FluidStack(Fluids.WATER, 1000);
        outOfRange.set(DataComponents.CUSTOM_DATA, CustomData.EMPTY.update(tag -> tag.putInt("Purity", 7)));
        assertEquals(JeiWaterPurityRules.PURITY_NONE, JeiWaterPurityRules.purityOf(outOfRange));
    }

    @Test
    void colorsMatchYatWaterBottlePalette() {
        assertEquals(11028517, JeiWaterPurityRules.purityColor(JeiWaterPurityRules.PURITY_DIRTY));
        assertEquals(7957617, JeiWaterPurityRules.purityColor(JeiWaterPurityRules.PURITY_RAW));
        assertEquals(6128285, JeiWaterPurityRules.purityColor(JeiWaterPurityRules.PURITY_SPRING));
        assertEquals(2208255, JeiWaterPurityRules.purityColor(JeiWaterPurityRules.PURITY_PURIFIED));
        assertEquals(0xFFA84825, JeiWaterPurityRules.badgeTextColor(JeiWaterPurityRules.PURITY_DIRTY));
        assertEquals(0xFF796C71, JeiWaterPurityRules.badgeTextColor(JeiWaterPurityRules.PURITY_RAW));
        assertEquals(0xFF5D829D, JeiWaterPurityRules.badgeTextColor(JeiWaterPurityRules.PURITY_SPRING));
        assertEquals(0xFF21B1FF, JeiWaterPurityRules.badgeTextColor(JeiWaterPurityRules.PURITY_PURIFIED));
    }

    @Test
    void langKeysAndTooltipComponents() {
        for (int purity = 0; purity <= 3; purity++) {
            assertEquals("jei.dimblend_experience.water_purity.name." + purity,
                    JeiWaterPurityRules.purityNameKey(purity));
            assertEquals("jei.dimblend_experience.water_purity.badge." + purity,
                    JeiWaterPurityRules.badgeKey(purity));
        }
        assertNull(JeiWaterPurityRules.purityNameKey(JeiWaterPurityRules.PURITY_NONE));
        assertNull(JeiWaterPurityRules.purityNameKey(4));
        assertNull(JeiWaterPurityRules.badgeKey(JeiWaterPurityRules.PURITY_NONE));
        assertNull(JeiWaterPurityRules.badgeKey(4));

        assertEquals("", JeiWaterPurityRules.tooltipLine(JeiWaterPurityRules.PURITY_NONE).getString());
        assertEquals("", JeiWaterPurityRules.badgeLabel(JeiWaterPurityRules.PURITY_NONE).getString());

        Component line = JeiWaterPurityRules.tooltipLine(JeiWaterPurityRules.PURITY_RAW);
        assertTrue(line.getContents() instanceof TranslatableContents);
        TranslatableContents lineContents = (TranslatableContents) line.getContents();
        assertEquals(JeiWaterPurityRules.TOOLTIP_LANG_KEY, lineContents.getKey());
        assertEquals(ChatFormatting.GRAY.getColor(), line.getStyle().getColor().getValue());
        assertEquals(1, lineContents.getArgs().length);
        Object arg = lineContents.getArgs()[0];
        assertTrue(arg instanceof Component);
        Component name = (Component) arg;
        assertTrue(name.getContents() instanceof TranslatableContents);
        assertEquals("jei.dimblend_experience.water_purity.name.1",
                ((TranslatableContents) name.getContents()).getKey());
        assertNotNull(name.getStyle().getColor());
        assertEquals(7957617, name.getStyle().getColor().getValue());

        Component badge = JeiWaterPurityRules.badgeLabel(JeiWaterPurityRules.PURITY_SPRING);
        assertTrue(badge.getContents() instanceof TranslatableContents);
        assertEquals("jei.dimblend_experience.water_purity.badge.2",
                ((TranslatableContents) badge.getContents()).getKey());
    }

    @Test
    void syntheticTeapotBoilingMappings() {
        assertEquals(JeiWaterPurityRules.PURITY_RAW,
                JeiWaterPurityRules.teapotBoilingPurity(JeiWaterPurityRules.TEAPOT_BOILING_RAW_ID));
        assertEquals(JeiWaterPurityRules.PURITY_SPRING,
                JeiWaterPurityRules.teapotBoilingPurity(JeiWaterPurityRules.TEAPOT_BOILING_SPRING_ID));
        assertEquals(JeiWaterPurityRules.PURITY_DIRTY,
                JeiWaterPurityRules.teapotBoilingPurity(JeiWaterPurityRules.TEAPOT_BOILING_DIRTY_ID));
        assertEquals(JeiWaterPurityRules.PURITY_NONE,
                JeiWaterPurityRules.teapotBoilingPurity(
                        ResourceLocation.fromNamespaceAndPath("kaleidoscope_cookery", "teapot_black_tea")));
        assertEquals(JeiWaterPurityRules.PURITY_NONE, JeiWaterPurityRules.teapotBoilingPurity(null));

        assertEquals(JeiWaterPurityRules.TEAPOT_BOILING_DIRTY_ID,
                JeiWaterPurityRules.teapotBoilingRecipeId(JeiWaterPurityRules.PURITY_DIRTY));
        assertEquals(JeiWaterPurityRules.TEAPOT_BOILING_RAW_ID,
                JeiWaterPurityRules.teapotBoilingRecipeId(JeiWaterPurityRules.PURITY_RAW));
        assertEquals(JeiWaterPurityRules.TEAPOT_BOILING_SPRING_ID,
                JeiWaterPurityRules.teapotBoilingRecipeId(JeiWaterPurityRules.PURITY_SPRING));
        assertNull(JeiWaterPurityRules.teapotBoilingRecipeId(JeiWaterPurityRules.PURITY_PURIFIED));
        assertNull(JeiWaterPurityRules.teapotBoilingRecipeId(JeiWaterPurityRules.PURITY_NONE));

        assertEquals("dimblend_experience", JeiWaterPurityRules.TEAPOT_BOILING_RAW_ID.getNamespace());
        assertEquals("dimblend_experience:muddy_hot_kettle",
                JeiWaterPurityRules.teapotBoilingKettleId(JeiWaterPurityRules.PURITY_DIRTY).toString());
        assertEquals("dimblend_experience:hot_kettle",
                JeiWaterPurityRules.teapotBoilingKettleId(JeiWaterPurityRules.PURITY_RAW).toString());
        assertEquals("dimblend_experience:hot_kettle",
                JeiWaterPurityRules.teapotBoilingKettleId(JeiWaterPurityRules.PURITY_SPRING).toString());
        assertNull(JeiWaterPurityRules.teapotBoilingKettleId(JeiWaterPurityRules.PURITY_PURIFIED));
        assertNull(JeiWaterPurityRules.teapotBoilingKettleId(JeiWaterPurityRules.PURITY_NONE));

        assertEquals(TeapotWaterBoilingRules.BOIL_TICKS, JeiWaterPurityRules.BOILING_TICKS);
        assertEquals(240, JeiWaterPurityRules.BOILING_TICKS);
        assertEquals(1000, JeiWaterPurityRules.BOILING_FLUID_AMOUNT);
        assertNotEquals(JeiWaterPurityRules.TEAPOT_BOILING_RAW_ID, JeiWaterPurityRules.TEAPOT_BOILING_SPRING_ID);
        assertNotEquals(JeiWaterPurityRules.TEAPOT_BOILING_RAW_ID, JeiWaterPurityRules.TEAPOT_BOILING_DIRTY_ID);
        assertNotEquals(JeiWaterPurityRules.TEAPOT_BOILING_SPRING_ID, JeiWaterPurityRules.TEAPOT_BOILING_DIRTY_ID);
    }

    @Test
    void langFilesContainAllWaterPurityKeys() throws IOException {
        JsonObject zh = readLang("zh_cn");
        JsonObject en = readLang("en_us");
        assertEquals("水质：%s", zh.get(JeiWaterPurityRules.TOOLTIP_LANG_KEY).getAsString());
        assertEquals("Water Purity: %s", en.get(JeiWaterPurityRules.TOOLTIP_LANG_KEY).getAsString());

        String[] zhNames = {"肮脏", "生水", "泉水", "纯净"};
        String[] enNames = {"Dirty", "Raw", "Spring", "Purified"};
        String[] zhBadges = {"肮", "生", "泉", "纯"};
        String[] enBadges = {"D", "R", "S", "P"};
        for (int purity = 0; purity <= 3; purity++) {
            String nameKey = JeiWaterPurityRules.purityNameKey(purity);
            String badgeKey = JeiWaterPurityRules.badgeKey(purity);
            assertEquals(zhNames[purity], zh.get(nameKey).getAsString());
            assertEquals(enNames[purity], en.get(nameKey).getAsString());
            assertEquals(zhBadges[purity], zh.get(badgeKey).getAsString());
            assertEquals(enBadges[purity], en.get(badgeKey).getAsString());
        }
    }

    private static JsonObject readLang(String locale) throws IOException {
        Path moduleRoot = Path.of("").toAbsolutePath();
        Path lang = moduleRoot.resolve("src/main/resources/assets/dimblend_experience/lang/" + locale + ".json");
        if (!Files.exists(lang)) {
            lang = moduleRoot.resolve("dimblend-experience/src/main/resources/assets/dimblend_experience/lang/"
                    + locale + ".json");
        }
        assertTrue(Files.exists(lang), "Expected lang file to exist: " + lang);
        String text = Files.readString(lang, StandardCharsets.UTF_8);
        return JsonParser.parseString(text).getAsJsonObject();
    }
}