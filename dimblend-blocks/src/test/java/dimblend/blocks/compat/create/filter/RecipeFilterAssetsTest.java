package dimblend.blocks.compat.create.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * 配方过滤器的资源自检：贴图、物品模型、三语言文案、两张配方。
 *
 * <p>这些都是"进游戏才会暴露"的问题——贴图尺寸不对变成紫黑格、lang 少一条键界面上直接显示
 * {@code item.dimblend_blocks.recipe_filter.hint.unbound}、清除配方漏写则玩家的过滤器永远洗不掉
 * 组件（锁定不覆盖 = 采错站点后无法重采）。所以按类路径直接读文件断言。</p>
 */
class RecipeFilterAssetsTest {

    private static final String TEXTURE = "assets/dimblend_blocks/textures/item/recipe_filter.png";
    private static final String MODEL = "assets/dimblend_blocks/models/item/recipe_filter.json";
    private static final String CRAFTING_RECIPE = "data/dimblend_blocks/recipe/recipe_filter.json";
    private static final String CLEAR_RECIPE = "data/dimblend_blocks/recipe/recipe_filter_clear.json";

    private static final List<String> LANGS = List.of(
            "assets/dimblend_blocks/lang/zh_cn.json",
            "assets/dimblend_blocks/lang/en_us.json",
            "assets/dimblend_blocks/lang/zh_tw.json");

    /** 物品代码里用到的全部文案键（常量是编译期内联，这里手写一遍以免把物品类加载进测试）。 */
    private static final Set<String> LANG_KEYS = new LinkedHashSet<>(List.of(
            "item.dimblend_blocks.recipe_filter",
            "item.dimblend_blocks.recipe_filter.hint.unbound",
            "item.dimblend_blocks.recipe_filter.hint.open",
            "item.dimblend_blocks.recipe_filter.reject.automated",
            "item.dimblend_blocks.recipe_filter.reject.too_many",
            "item.dimblend_blocks.recipe_filter.reject.empty",
            "item.dimblend_blocks.recipe_filter.bound",
            "item.dimblend_blocks.recipe_filter.tooltip.header",
            "item.dimblend_blocks.recipe_filter.tooltip.more",
            "item.dimblend_blocks.recipe_filter.tooltip.variants",
            "item.dimblend_blocks.recipe_filter.read_only",
            "dimblend_blocks.recipe_filter.title"));

    /** 16x16、带 alpha、透明底 + 不透明像素（无半透明毛边，同 Create 列表过滤器）。 */
    @Test
    void iconIsASixteenPixelCrispAlphaItemTexture() throws IOException {
        BufferedImage image;
        try (InputStream in = requireResource(TEXTURE)) {
            image = ImageIO.read(in);
        }
        assertNotNull(image, "贴图解码失败: " + TEXTURE);
        assertEquals(16, image.getWidth(), "物品贴图必须是 16x16，否则 GUI 里被拉伸");
        assertEquals(16, image.getHeight());
        assertTrue(image.getColorModel().hasAlpha(), "必须是 RGBA 图，否则边框会顶成黑块");
        int opaque = 0;
        int transparent = 0;
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                int alpha = image.getRGB(x, y) >>> 24;
                assertTrue(alpha == 0 || alpha == 255,
                        "图标像素不允许半透明毛边，像素 (" + x + ", " + y + ") alpha=" + alpha);
                if (alpha == 255) {
                    opaque++;
                } else {
                    transparent++;
                }
            }
        }
        assertTrue(opaque > 0 && transparent > 0, "过滤器图标应同时包含透明背景与不透明主体");
    }

    /** 模型挂在 item/generated 上、layer0 指回本 mod 的贴图。 */
    @Test
    void itemModelPointsAtTheModTexture() {
        JsonObject model = readJson(MODEL);
        assertEquals("minecraft:item/generated", model.get("parent").getAsString());
        assertEquals("dimblend_blocks:item/recipe_filter",
                model.getAsJsonObject("textures").get("layer0").getAsString());
    }

    /** 三语言都得有全套键，且没有空值（缺键=界面显示原始翻译键）。 */
    @Test
    void everyLanguageCarriesAllKeys() {
        for (String lang : LANGS) {
            JsonObject json = readJson(lang);
            for (String key : LANG_KEYS) {
                assertTrue(json.has(key), lang + " 缺少文案键: " + key);
                assertTrue(!json.get(key).getAsString().isBlank(), lang + " 的 " + key + " 是空串");
            }
        }
    }

    /** 合成配方：带 create 加载条件、横向 3 格（坚固板+羊毛+坚固板）、产物是本 mod 的过滤器。 */
    @Test
    void craftingRecipeIsCreateGatedAndProducesTheFilter() {
        JsonObject recipe = readJson(CRAFTING_RECIPE);
        assertEquals("minecraft:crafting_shaped", recipe.get("type").getAsString());
        assertEquals("create", recipe.getAsJsonArray("neoforge:conditions").get(0).getAsJsonObject()
                .get("modid").getAsString(), "没有 Create 就没有 ListFilterItem，配方必须挂条件");
        assertEquals("dimblend_blocks:recipe_filter", recipe.getAsJsonObject("result").get("id").getAsString());

        JsonArray pattern = recipe.getAsJsonArray("pattern");
        assertEquals(1, pattern.size(), "同 Create 列表过滤器：横向 1x3 图案 ASA");
        assertEquals("ASA", pattern.get(0).getAsString());
        JsonObject key = recipe.getAsJsonObject("key");
        assertEquals("create:sturdy_sheet", key.getAsJsonObject("A").get("item").getAsString(),
                "两端原料为坚固板 create:sturdy_sheet");
        assertEquals("minecraft:wool", key.getAsJsonObject("S").get("tag").getAsString(),
                "中间原料为任意羊毛 #minecraft:wool");
    }

    /**
     * 清除配方：无形状、单个自身、产物是同一物品的<b>默认栈</b>。
     *
     * <p>绑定是"锁定不覆盖"的，玩家采错站点后唯一的回头路就是这张配方——产物不带任何组件，
     * 于是组件被洗掉。漏了它，过滤器就是一次性的。</p>
     */
    @Test
    void clearRecipeWashesTheComponentOff() {
        JsonObject recipe = readJson(CLEAR_RECIPE);
        assertEquals("minecraft:crafting_shapeless", recipe.get("type").getAsString());
        JsonArray ingredients = recipe.getAsJsonArray("ingredients");
        assertEquals(1, ingredients.size(), "只吃一个自己");
        assertEquals("dimblend_blocks:recipe_filter", ingredients.get(0).getAsJsonObject().get("item").getAsString());
        assertEquals("dimblend_blocks:recipe_filter", recipe.getAsJsonObject("result").get("id").getAsString());
        assertEquals(1, recipe.getAsJsonObject("result").get("count").getAsInt());
    }

    // ------------------------------------------------------------------ 工具

    private static JsonObject readJson(String path) {
        try (InputStream in = requireResource(path)) {
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static InputStream requireResource(String path) {
        InputStream in = RecipeFilterAssetsTest.class.getClassLoader().getResourceAsStream(path);
        assertNotNull(in, "类路径资源缺失: " + path);
        return in;
    }
}
