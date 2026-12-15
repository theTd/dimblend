package dimblend.craft.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * 床改名与两个第三方成就页签补译（2026-12-12 批次 W3）的覆盖表自检。
 *
 * <p>改名只能走 {@code lang_overrides}：{@code block.<ns>.<id>} 同时是物品名、方块名与
 * Jade 名的来源（{@code ModifyDefaultComponentsEvent} 只能改物品栈名，方块名不变）。本测试
 * 只碰 {@link LanguageOverrides}（纯 Gson + classpath 资源），不加载任何 Minecraft 语言类，
 * 所以不依赖 {@code Bootstrap}，可与其余规则表测试同批运行。</p>
 */
class LanguageOverridesTest {

    private static final String RESOURCE_DIR = "assets/dimblend_craft/lang_overrides/";

    /** 16 种原版染色床：{@code color → (zh, en)}，锁定「<颜色>列车床铺 / <Color> Train Bed」。 */
    private static final Map<String, String[]> VANILLA_BEDS = new LinkedHashMap<>();

    static {
        String[][] beds = {
                {"white", "白色", "White"},
                {"orange", "橙色", "Orange"},
                {"magenta", "品红色", "Magenta"},
                {"light_blue", "淡蓝色", "Light Blue"},
                {"yellow", "黄色", "Yellow"},
                {"lime", "黄绿色", "Lime"},
                {"pink", "粉红色", "Pink"},
                {"gray", "灰色", "Gray"},
                {"light_gray", "淡灰色", "Light Gray"},
                {"cyan", "青色", "Cyan"},
                {"purple", "紫色", "Purple"},
                {"blue", "蓝色", "Blue"},
                {"brown", "棕色", "Brown"},
                {"green", "绿色", "Green"},
                {"red", "红色", "Red"},
                {"black", "黑色", "Black"},
        };
        for (String[] bed : beds) {
            VANILLA_BEDS.put(bed[0], new String[] {bed[1], bed[2]});
        }
    }

    /** 天根木（Aether）/ 蘑菇（TF: DNV）两张第三方床：用户锁定的名字。 */
    private static final Map<String, String[]> MODDED_BEDS = Map.of(
            "block.aether.skyroot_bed", new String[] {"天根木列车床铺", "Skyroot Train Bed"},
            "block.tf_dnv.mushroom_bed", new String[] {"蘑菇列车床铺", "Mushroom Train Bed"});

    @Test
    void allOverrideTablesParseAndShareTheSameKeySet() {
        Map<String, String> zhCn = LanguageOverrides.load("zh_cn");
        Map<String, String> zhTw = LanguageOverrides.load("zh_tw");
        Map<String, String> en = LanguageOverrides.load("en_us");
        assertFalse(zhCn.isEmpty(), "zh_cn.json 解析失败（缺文件、JSON 非法或资源路径变了）");
        assertFalse(zhTw.isEmpty(), "zh_tw.json 解析失败（缺文件、JSON 非法或资源路径变了）");
        assertFalse(en.isEmpty(), "en_us.json 解析失败（缺文件、JSON 非法或资源路径变了）");
        // 语义是「先铺英文、再叠当前语言」：键集一致才不会出现某种语言漏改名。
        assertEquals(en.keySet(), zhCn.keySet(), "zh_cn 与 en_us 的键集必须一致");
        assertEquals(en.keySet(), zhTw.keySet(), "zh_tw 与 en_us 的键集必须一致");
        for (Map<String, String> table : List.of(zhCn, zhTw, en)) {
            for (Map.Entry<String, String> entry : table.entrySet()) {
                assertFalse(entry.getValue().isBlank(), "空值：" + entry.getKey());
            }
        }
    }

    @Test
    void everyVanillaBedIsRenamedToTheTrainBed() {
        Map<String, String> zh = LanguageOverrides.load("zh_cn");
        Map<String, String> en = LanguageOverrides.load("en_us");
        assertEquals(16, VANILLA_BEDS.size());
        VANILLA_BEDS.forEach((color, names) -> {
            String key = "block.minecraft." + color + "_bed";
            assertEquals(names[0] + "列车床铺", zh.get(key), key + "（zh_cn）");
            assertEquals(names[1] + " Train Bed", en.get(key), key + "（en_us）");
        });
    }

    @Test
    void moddedBedsUseTheLockedNames() {
        Map<String, String> zh = LanguageOverrides.load("zh_cn");
        Map<String, String> en = LanguageOverrides.load("en_us");
        MODDED_BEDS.forEach((key, names) -> {
            assertEquals(names[0], zh.get(key), key + "（zh_cn）");
            assertEquals(names[1], en.get(key), key + "（en_us）");
        });
    }

    /**
     * 永恒星光 / 森罗物语：下界的页签标题。键名逐字取自两个 jar 内的
     * {@code data/<ns>/advancement/root.json} 的 {@code display.title.translate}
     * （{@code eternalstarlight-0.9.0+1.21.1+neoforge.jar}、
     * {@code kaleidoscope_nether-1.1.2-neoforge+mc1.21.1.jar}），不是猜的单复数形式。
     */
    @Test
    void missingThirdPartyAdvancementTitlesArePatched() {
        Map<String, String> zh = LanguageOverrides.load("zh_cn");
        Map<String, String> en = LanguageOverrides.load("en_us");
        assertEquals("永恒星光", zh.get("advancements.eternal_starlight.root.title"));
        assertEquals("Eternal Starlight", en.get("advancements.eternal_starlight.root.title"));
        assertEquals("森罗物语：下界", zh.get("advancements.kaleidoscope_nether.root.title"));
        assertEquals("Kaleidoscope: Nether", en.get("advancements.kaleidoscope_nether.root.title"));
    }

    /**
     * Terralith 全部 95 个群系（含 11 个 {@code cave/} 洞穴群系）的本地化覆盖。
     */
    @Test
    void allNinetyFiveTerralithBiomesAreTranslatedInAllLanguages() {
        Map<String, String> zhCn = LanguageOverrides.load("zh_cn");
        Map<String, String> zhTw = LanguageOverrides.load("zh_tw");
        Map<String, String> en = LanguageOverrides.load("en_us");
        List<String> terralithKeys = zhCn.keySet().stream()
                .filter(k -> k.startsWith("biome.terralith."))
                .toList();
        assertEquals(95, terralithKeys.size(), "Terralith 群系覆盖数量必须为 95");
        long caveCount = terralithKeys.stream()
                .filter(k -> k.startsWith("biome.terralith.cave/"))
                .count();
        assertEquals(11, caveCount, "Terralith cave/ 洞穴群系覆盖数量必须为 11");
        Set<String> zhCnValues = new LinkedHashSet<>();
        Set<String> zhTwValues = new LinkedHashSet<>();
        for (String key : terralithKeys) {
            String zhCnVal = zhCn.get(key);
            String zhTwVal = zhTw.get(key);
            String enVal = en.get(key);
            assertNotNull(zhCnVal, key + " 缺少 zh_cn");
            assertNotNull(zhTwVal, key + " 缺少 zh_tw");
            assertNotNull(enVal, key + " 缺少 en_us");
            assertFalse(zhCnVal.isBlank(), key + " 的 zh_cn 为空");
            assertFalse(zhTwVal.isBlank(), key + " 的 zh_tw 为空");
            assertFalse(zhCnVal.chars().anyMatch(c -> (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')),
                    key + " 的 zh_cn 含英文残留：" + zhCnVal);
            assertFalse(zhTwVal.chars().anyMatch(c -> (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')),
                    key + " 的 zh_tw 含英文残留：" + zhTwVal);
            assertFalse(enVal.isBlank(), key + " 的 en_us 为空");
            zhCnValues.add(zhCnVal);
            zhTwValues.add(zhTwVal);
        }
        assertEquals(95, zhCnValues.size(), "Terralith 群系中文名必须各不相同");
        assertEquals(95, zhTwValues.size(), "Terralith 群系繁体中文名必须各不相同");
    }

    /**
     * 覆盖表的两种静默失效：值写成非字符串（{@code LanguageOverrides#read} 直接丢弃）与键重复
     * （Gson 只留后者，两行里改错一行也看不出来）。
     */
    @Test
    void tablesHoldPlainStringsAndNeverRepeatAKey() throws Exception {
        for (String code : new String[] {"en_us", "zh_cn", "zh_tw"}) {
            String path = RESOURCE_DIR + code + ".json";
            String text;
            try (InputStream in = LanguageOverrides.class.getClassLoader().getResourceAsStream(path)) {
                assertNotNull(in, "缺少随包覆盖表：" + path);
                text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
            JsonObject json = JsonParser.parseString(text).getAsJsonObject();
            for (Map.Entry<String, com.google.gson.JsonElement> entry : json.entrySet()) {
                assertTrue(entry.getValue().isJsonPrimitive()
                        && entry.getValue().getAsJsonPrimitive().isString(),
                        path + " 的值必须是字符串：" + entry.getKey());
            }
            List<String> keys = new ArrayList<>();
            for (String line : text.split("\n")) {
                String trimmed = line.stripLeading();
                if (trimmed.startsWith("\"")) {
                    keys.add(trimmed.substring(1, trimmed.indexOf('"', 1)));
                }
            }
            Set<String> unique = new LinkedHashSet<>(keys);
            assertEquals(keys.size(), unique.size(), path + " 存在重复键");
            assertEquals(json.size(), keys.size(), path + " 有 " + keys.size() + " 行键但解析出 "
                    + json.size() + " 个键（多行或格式被破坏）");
        }
    }

    /** 三个覆盖表都必须是 UTF-8 无 BOM、LF、2 空格缩进、末尾无换行，且每个键独占一行。 */
    @Test
    void overrideTablesAreFormattingClean() throws Exception {
        for (String code : new String[] {"en_us", "zh_cn", "zh_tw"}) {
            String path = RESOURCE_DIR + code + ".json";
            byte[] bytes;
            try (InputStream in = LanguageOverrides.class.getClassLoader().getResourceAsStream(path)) {
                assertNotNull(in, "缺少随包覆盖表：" + path);
                bytes = in.readAllBytes();
            }
            assertFalse(bytes.length >= 3 && bytes[0] == (byte) 0xEF && bytes[1] == (byte) 0xBB
                    && bytes[2] == (byte) 0xBF, path + " 不得带 UTF-8 BOM");
            String text = new String(bytes, StandardCharsets.UTF_8);
            assertFalse(text.contains("\r"), path + " 必须使用 LF 换行");
            assertFalse(text.endsWith("\n"), path + " 末尾不得有换行");
            assertTrue(text.endsWith("}"), path + " 必须以 } 结尾");
            assertTrue(text.contains("\n  \""), path + " 必须使用 2 空格缩进");
            JsonObject json = JsonParser.parseString(text).getAsJsonObject();
            int keyLines = 0;
            for (String line : text.split("\n")) {
                if (line.startsWith("  \"")) {
                    keyLines++;
                }
            }
            assertEquals(json.size(), keyLines, path + " 必须每个键独占一行且 2 空格缩进");
        }
    }
}
