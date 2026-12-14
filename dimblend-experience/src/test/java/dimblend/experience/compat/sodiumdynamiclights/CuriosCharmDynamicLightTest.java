package dimblend.experience.compat.sodiumdynamiclights;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * 护符槽动态光照的亮度口径 + Req 6/7 的资源契约（charm 标签、万用表配方、dynamiclights JSON）。
 *
 * <p>全部跑在无 bootstrap 的 JVM 里：本类刻意不 import {@code ResourceLocation}（它的
 * {@code <clinit>} 会摸 {@code FMLEnvironment.dist}，脱离 modlauncher 就 {@code NoClassDefFoundError}），
 * 只比字符串；{@code CuriosApi} 也只出现在 {@code CuriosCharmDynamicLight} 的私有内部类里，
 * 所以 Curios / SDL 不在 classpath 上也照样能跑。</p>
 */
class CuriosCharmDynamicLightTest {

    private static final String SOUL_LANTERN_ID = "minecraft:soul_lantern";

    // ---- 亮度口径 ----

    @Test
    void identifiersMatchTheRegistryNamesTheyStand() {
        assertEquals("minecraft:lantern", CuriosCharmDynamicLight.LANTERN_ID);
        assertEquals("dimblend_experience:mechanics_multimeter", CuriosCharmDynamicLight.MULTIMETER_ID);
        // 槽位标识必须与 data/curios/tags/item/charm.json 的槽名逐字一致。
        assertEquals("charm", CuriosCharmDynamicLight.CHARM_SLOT);
    }

    @Test
    void wornLanternGivesTwelve() {
        // 12 < 手持 15：挂成护符要"暗一档"，否则玩家没有理由把它拿在手里。
        assertEquals(12, CuriosCharmDynamicLight.LANTERN_LUMINANCE);
        assertEquals(12, CuriosCharmDynamicLight.luminanceFor(CuriosCharmDynamicLight.LANTERN_ID, false));
    }

    @Test
    void wornMultimeterGivesFifteenLikeItsHeldForm() {
        assertEquals(15, CuriosCharmDynamicLight.MULTIMETER_LUMINANCE);
        assertEquals(15, CuriosCharmDynamicLight.luminanceFor(CuriosCharmDynamicLight.MULTIMETER_ID, false));
    }

    @Test
    void anythingElseContributesNothing() {
        // 灵魂灯笼刻意不在护符标签里，也不该偷偷发光。
        assertEquals(0, CuriosCharmDynamicLight.luminanceFor(SOUL_LANTERN_ID, false));
        assertEquals(0, CuriosCharmDynamicLight.luminanceFor("minecraft:torch", false));
        assertEquals(0, CuriosCharmDynamicLight.luminanceFor("minecraft:glowstone", false));
        assertEquals(0, CuriosCharmDynamicLight.luminanceFor(null, false));
    }

    @Test
    void waterSensitivityExtinguishesTheCharmSlotToo() {
        // 与 SDL 的 water_sensitive 口径一致：手里那盏在水下灭了，胸前挂的那盏也不许还亮着。
        assertEquals(0, CuriosCharmDynamicLight.luminanceFor(CuriosCharmDynamicLight.LANTERN_ID, true));
        assertEquals(0, CuriosCharmDynamicLight.luminanceFor(CuriosCharmDynamicLight.MULTIMETER_ID, true));
    }

    // ---- Req 7：手持/副手/展示框的 dynamiclights 资源 ----

    @Test
    void heldMultimeterIsRegisteredAsAFifteenLuminanceSource() throws IOException {
        JsonObject source = json("assets/dimblend_experience/dynamiclights/item/mechanics_multimeter.json");
        assertEquals("dimblend_experience:mechanics_multimeter", source.get("item").getAsString(),
                "JSON 的 item 必须是注册名，写错就是整条 source 静默不生效");
        assertEquals(15, source.get("luminance").getAsInt());
        assertTrue(source.get("water_sensitive").getAsBoolean(),
                "手持万用表要跟灯笼一样水下熄灭（与 luminanceFor 的 waterSensitive 分支对齐）");
    }

    // ---- Req 7：万用表配方 ----

    @Test
    void multimeterRecipeNowNeedsTwoLanterns() throws IOException {
        JsonObject recipe = json("data/dimblend_experience/recipe/mechanics_multimeter.json");
        assertEquals("minecraft:crafting_shapeless", recipe.get("type").getAsString(),
                "保持无序合成，别改成有序配方");

        JsonArray conditions = recipe.getAsJsonArray("neoforge:conditions");
        assertEquals(3, conditions.size(), "三条 mod_loaded 条件必须原样保留");
        assertTrue(conditions.toString().contains("sereneseasons"));
        assertTrue(conditions.toString().contains("cold_sweat"));
        assertTrue(conditions.toString().contains("create"));

        JsonArray ingredients = recipe.getAsJsonArray("ingredients");
        assertEquals(6, ingredients.size(), "原 4 项材料 + 2 个灯笼");

        int lanterns = 0;
        for (JsonElement element : ingredients) {
            String item = element.getAsJsonObject().get("item").getAsString();
            if ("minecraft:lantern".equals(item)) {
                lanterns++;
            }
        }
        assertEquals(2, lanterns, "必须恰好两条 minecraft:lantern");

        // 原 4 项一件都不许少。
        assertTrue(ingredients.toString().contains("minecraft:clock"));
        assertTrue(ingredients.toString().contains("sereneseasons:calendar"));
        assertTrue(ingredients.toString().contains("cold_sweat:thermometer"));
        assertTrue(ingredients.toString().contains("create:precision_mechanism"));

        JsonObject result = recipe.getAsJsonObject("result");
        assertEquals("dimblend_experience:mechanics_multimeter", result.get("id").getAsString());
        assertEquals(1, result.get("count").getAsInt());
    }

    // ---- Req 6：charm 护符标签 ----

    @Test
    void charmTagAcceptsThePlainLanternOnly() throws IOException {
        JsonObject tag = json("data/curios/tags/item/charm.json");
        assertFalse(tag.get("replace").getAsBoolean(), "replace 必须保持 false，否则会把 Curios 侧的 charm 条目整段顶掉");
        JsonArray values = tag.getAsJsonArray("values");
        assertNotNull(values);

        assertTrue(values.toString().contains("\"minecraft:lantern\""),
                "普通灯笼必须在 charm 标签里，否则 Curios 根本不让它进槽");
        assertFalse(values.toString().contains("\"minecraft:soul_lantern\""),
                "灵魂灯笼不进护符槽（只放普通灯笼，用户已锁定）");

        // 既有两件不许被这次编辑顺手删掉。
        assertTrue(values.toString().contains("\"dimblend_experience:mechanics_multimeter\""));
        assertTrue(values.toString().contains("\"minecraft:totem_of_undying\""));
    }

    // ---- 读取辅助（与 MultimeterDataTest / CreativeNvgRulesTest 同一套：模块目录 / 仓库根都能跑） ----

    private static JsonObject json(String relative) throws IOException {
        return JsonParser.parseString(Files.readString(resource(relative), StandardCharsets.UTF_8))
                .getAsJsonObject();
    }

    private static Path resource(String relative) {
        Path module = Path.of("").toAbsolutePath();
        Path direct = module.resolve("src/main/resources").resolve(relative);
        if (Files.exists(direct)) {
            return direct;
        }
        Path nested = module.resolve("dimblend-experience/src/main/resources").resolve(relative);
        assertTrue(Files.exists(nested), "missing resource " + relative + " (looked in " + direct + ")");
        return nested;
    }
}
