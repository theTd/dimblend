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
        assertEquals(204, en.size(),
                "覆盖表应为 149 基线键 + 50 新键 + 1 浮力键 + 2 燃料电池键 + 2 诅咒描述键 = 204（2027-01-01 enchdesc 诅咒覆盖）");
        // 语义是「先铺英文、再叠当前语言」：zh_cn 为全量汉化超集，必须包含全部 en_us 基线键。
        assertTrue(zhCn.keySet().containsAll(en.keySet()), "zh_cn 必须包含全部 en_us 基线键");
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

    /** 结构图解把漂浮力与气球浮力合并显示在 {@code sable:levitation} 一行，三语都改叫「浮力」。 */
    @Test
    void diagramLevitationGroupIsNamedBuoyancyInAllLanguages() {
        String key = "force_group.sable.levitation";
        assertEquals("浮力", LanguageOverrides.load("zh_cn").get(key));
        assertEquals("浮力", LanguageOverrides.load("zh_tw").get(key));
        assertEquals("Buoyancy", LanguageOverrides.load("en_us").get(key));
    }

    /**
     * 2027-01-01 批次 0101（Q3 enchdesc 覆写）：通过最高优先级 OverlayLanguage 覆写绑定诅咒与消失诅咒的
     * {@code .desc} 键，确保安装了 {@code enchdesc-neoforge-1.21.1} 时必显 DBL 改版说明。
     */
    @Test
    void curseEnchantmentDescriptionsOverrideEnchdescInAllLanguages() {
        String binding = "enchantment.minecraft.binding_curse.desc";
        String vanishing = "enchantment.minecraft.vanishing_curse.desc";
        assertEquals("从盔甲栏移除会承受诅咒", LanguageOverrides.load("zh_cn").get(binding));
        assertEquals("随时可能突然消失", LanguageOverrides.load("zh_cn").get(vanishing));
        assertEquals("從盔甲欄移除會承受詛咒", LanguageOverrides.load("zh_tw").get(binding));
        assertEquals("隨時可能突然消失", LanguageOverrides.load("zh_tw").get(vanishing));
        assertEquals("Removing from an armor slot inflicts a curse", LanguageOverrides.load("en_us").get(binding));
        assertEquals("May vanish suddenly at any time", LanguageOverrides.load("en_us").get(vanishing));
    }

    /**
     * 2026-12-28 批次 1228：珂拉尔发电机改叫「燃料电池」，三语同步覆盖方块名与工具提示，
     * 提示文案不再提「珂拉尔流体」。
     */
    @Test
    void fuelCellOverridesRenameCoralGeneratorInAllLanguages() {
        String blockKey = "block.createpropulsion.coral_generator";
        String summaryKey = "createpropulsion.coral_generator.tooltip.summary";
        assertEquals("燃料电池", LanguageOverrides.load("zh_cn").get(blockKey), blockKey + "（zh_cn）");
        assertEquals("将柴油系燃料转化为 FE 能量，并从顶部与底部面输出电力。",
                LanguageOverrides.load("zh_cn").get(summaryKey), summaryKey + "（zh_cn）");
        assertEquals("燃料電池", LanguageOverrides.load("zh_tw").get(blockKey), blockKey + "（zh_tw）");
        assertEquals("將柴油系燃料轉化為 FE 能量，並從頂部與底部面輸出電力。",
                LanguageOverrides.load("zh_tw").get(summaryKey), summaryKey + "（zh_tw）");
        assertEquals("Fuel Cell", LanguageOverrides.load("en_us").get(blockKey), blockKey + "（en_us）");
        assertEquals("Converts diesel-class liquid fuels into FE energy, outputting power from top and bottom faces.",
                LanguageOverrides.load("en_us").get(summaryKey), summaryKey + "（en_us）");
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
     * Create: Propulsion 铂金线 11 个键（jar 内 zh_cn 缺译、无 zh_tw），按用户锁定 Create
     * 基线术语「铂 / 鉑」（非「铂金」）与 Create zh_tw 官方词形（機殼 / 流體儲罐 /
     * 方塊 / 礦 / 錠 / 粒 / 板）补齐三语。
     */
    @Test
    void createPropulsionPlatinumKeysArePatched() {
        Map<String, String> zhCn = LanguageOverrides.load("zh_cn");
        Map<String, String> zhTw = LanguageOverrides.load("zh_tw");
        Map<String, String> en = LanguageOverrides.load("en_us");
        Map<String, String[]> expected = new LinkedHashMap<>();
        expected.put("block.createpropulsion.deepslate_platinum_ore",
                new String[] {"深层铂矿石", "深板岩鉑礦", "Deepslate Platinum Ore"});
        expected.put("block.createpropulsion.platinum_block",
                new String[] {"铂块", "鉑方塊", "Block of Platinum"});
        expected.put("block.createpropulsion.platinum_casing",
                new String[] {"铂机壳", "鉑機殼", "Platinum Casing"});
        expected.put("block.createpropulsion.platinum_fluid_tank",
                new String[] {"铂流体储罐", "鉑流體儲罐", "Platinum Fluid Tank"});
        expected.put("block.createpropulsion.platinum_ore",
                new String[] {"铂矿石", "鉑礦", "Platinum Ore"});
        expected.put("block.createpropulsion.raw_platinum_block",
                new String[] {"粗铂块", "粗鉑方塊", "Block of Raw Platinum"});
        expected.put("createpropulsion.platinum_fluid_tank.tooltip.summary",
                new String[] {"像铜流体储罐一样储存流体，但每格容量翻倍。",
                        "像銅流體儲罐一樣儲存流體，但每格容量翻倍。",
                        "Stores fluids like a Copper Fluid Tank, but with doubled capacity per block."});
        expected.put("item.createpropulsion.platinum_ingot",
                new String[] {"铂锭", "鉑錠", "Platinum Ingot"});
        expected.put("item.createpropulsion.platinum_nugget",
                new String[] {"铂粒", "鉑粒", "Platinum Nugget"});
        expected.put("item.createpropulsion.platinum_sheet",
                new String[] {"铂板", "鉑板", "Platinum Sheet"});
        expected.put("item.createpropulsion.raw_platinum",
                new String[] {"粗铂", "粗鉑", "Raw Platinum"});
        assertEquals(11, expected.size());
        expected.forEach((key, values) -> {
            assertEquals(values[0], zhCn.get(key), key + "（zh_cn）");
            assertEquals(values[1], zhTw.get(key), key + "（zh_tw）");
            assertEquals(values[2], en.get(key), key + "（en_us）");
        });
    }

    /**
     * Create 本体 10 个 tag.* 铂金标签键（zh_tw 漏译）：zh_cn 取 Create jar 原值，
     * zh_tw 按「鉑」与 Create zh_tw 词形（礦 / 方塊 / 錠 / 粒 / 板）补齐。
     */
    @Test
    void createPlatinumTagKeysArePatched() {
        Map<String, String> zhCn = LanguageOverrides.load("zh_cn");
        Map<String, String> zhTw = LanguageOverrides.load("zh_tw");
        Map<String, String> en = LanguageOverrides.load("en_us");
        Map<String, String[]> expected = new LinkedHashMap<>();
        expected.put("tag.block.c.ores.platinum",
                new String[] {"铂矿石", "鉑礦", "Platinum Ores"});
        expected.put("tag.block.c.storage_blocks.platinum",
                new String[] {"铂块", "鉑方塊", "Platinum Storage Blocks"});
        expected.put("tag.block.c.storage_blocks.raw_platinum",
                new String[] {"粗铂块", "粗鉑方塊", "Raw Platinum Storage Blocks"});
        expected.put("tag.item.c.ingots.platinum",
                new String[] {"铂锭", "鉑錠", "Platinum Ingots"});
        expected.put("tag.item.c.nuggets.platinum",
                new String[] {"铂粒", "鉑粒", "Platinum Nuggets"});
        expected.put("tag.item.c.ores.platinum",
                new String[] {"铂矿石", "鉑礦", "Platinum Ores"});
        expected.put("tag.item.c.plates.platinum",
                new String[] {"铂板", "鉑板", "Platinum Plates"});
        expected.put("tag.item.c.raw_materials.platinum",
                new String[] {"粗铂矿", "粗鉑礦", "Raw Platinum Ores"});
        expected.put("tag.item.c.storage_blocks.platinum",
                new String[] {"铂块", "鉑方塊", "Platinum Storage Blocks"});
        expected.put("tag.item.c.storage_blocks.raw_platinum",
                new String[] {"粗铂块", "粗鉑方塊", "Raw Platinum Storage Blocks"});
        assertEquals(10, expected.size());
        expected.forEach((key, values) -> {
            assertEquals(values[0], zhCn.get(key), key + "（zh_cn）");
            assertEquals(values[1], zhTw.get(key), key + "（zh_tw）");
            assertEquals(values[2], en.get(key), key + "（en_us）");
        });
    }

    /**
     * TF: DNV 18 个非家具/工作站键：暮色森林官方术语（荧光蘑菇 / 钢叶、刷怪蛋）补齐三语；
     * 既有 {@code block.tf_dnv.mushroom_bed} 的三种语言名称保持不变。
     */
    @Test
    void tfDnvNonFurnitureKeysArePatched() {
        Map<String, String> zhCn = LanguageOverrides.load("zh_cn");
        Map<String, String> zhTw = LanguageOverrides.load("zh_tw");
        Map<String, String> en = LanguageOverrides.load("en_us");
        Map<String, String[]> expected = new LinkedHashMap<>();
        expected.put("block.tf_dnv.composter",
                new String[] {"暮色堆肥桶", "暮色堆肥桶", "Twilight Composter"});
        expected.put("block.tf_dnv.mushgloom_torch",
                new String[] {"荧光蘑菇火把", "熒光蘑菇火把", "Mushgloom Torch"});
        expected.put("block.tf_dnv.shroom_lantern",
                new String[] {"蘑菇灯笼", "蘑菇燈籠", "Shroom Lantern"});
        expected.put("block.tf_dnv.steeleaf_lantern",
                new String[] {"钢叶灯笼", "鋼葉燈籠", "Steeleaf Lantern"});
        expected.put("block.tf_dnv.wall_mushgloom_torch",
                new String[] {"墙上的荧光蘑菇火把", "牆上的熒光蘑菇火把", "Wall Mushgloom Torch"});
        expected.put("entity.minecraft.villager.tf_dnv.alchemy_trader",
                new String[] {"炼金术士", "鍊金術士", "Alchemist"});
        expected.put("entity.minecraft.villager.tf_dnv.butcher_trader",
                new String[] {"猎人", "獵人", "Hunter"});
        expected.put("entity.minecraft.villager.tf_dnv.farmer_trader",
                new String[] {"农民", "農夫", "Farmer"});
        expected.put("entity.minecraft.villager.tf_dnv.lumber_trader",
                new String[] {"伐木工", "伐木工", "Lumberjack"});
        expected.put("entity.minecraft.villager.tf_dnv.mycologist_trader",
                new String[] {"真菌学家", "真菌學家", "Mycologist"});
        expected.put("entity.tf_dnv.twilight_trader",
                new String[] {"暮色商人", "暮色商人", "Twilight Trader"});
        expected.put("item.tf_dnv.miner_helmet",
                new String[] {"矿工头盔", "礦工頭盔", "Miner's Helmet"});
        expected.put("item.tf_dnv.moss_pickaxe",
                new String[] {"苔藓镐", "苔蘚鎬", "Moss Pickaxe"});
        expected.put("item.tf_dnv.shroombrella",
                new String[] {"蘑菇伞", "蘑菇傘", "Shroombrella"});
        expected.put("item.tf_dnv.trader_token",
                new String[] {"暮色铜币", "暮色銅幣", "Trader Token"});
        expected.put("item.tf_dnv.twilight_trader_spawn_egg",
                new String[] {"暮色商人刷怪蛋", "暮色商人刷怪蛋", "Twilight Trader Spawn Egg"});
        expected.put("tab.tf_dnv.items",
                new String[] {"暮色森林：村庄", "暮色森林：村莊", "Twilight Forest: Villages"});
        expected.put("tooltip.tf_dnv.miner_helmet",
                new String[] {"潜行时免费放置一根火把", "潛行時免費放置一根火把",
                        "Places a free torch when you crouch"});
        assertEquals(18, expected.size());
        expected.forEach((key, values) -> {
            assertEquals(values[0], zhCn.get(key), key + "（zh_cn）");
            assertEquals(values[1], zhTw.get(key), key + "（zh_tw）");
            assertEquals(values[2], en.get(key), key + "（en_us）");
        });
        assertEquals("蘑菇列车床铺", zhCn.get("block.tf_dnv.mushroom_bed"));
        assertEquals("蘑菇列車床鋪", zhTw.get("block.tf_dnv.mushroom_bed"));
        assertEquals("Mushroom Train Bed", en.get("block.tf_dnv.mushroom_bed"));
    }

    /**
     * TF: DNV 9 个通用家具/工作台键（c3_tfdnv_style=twilight_prefixed_furniture）：
     * en_us 保持原值，zh_cn / zh_tw 加「暮色」前缀。
     */
    @Test
    void tfDnvFurnitureKeysUseTwilightPrefix() {
        Map<String, String> zhCn = LanguageOverrides.load("zh_cn");
        Map<String, String> zhTw = LanguageOverrides.load("zh_tw");
        Map<String, String> en = LanguageOverrides.load("en_us");
        Map<String, String[]> expected = new LinkedHashMap<>();
        expected.put("block.tf_dnv.alchemy_table",
                new String[] {"暮色炼金台", "暮色鍊金台", "Alchemy Table"});
        expected.put("block.tf_dnv.bonsai",
                new String[] {"暮色盆栽", "暮色盆栽", "Bonsai"});
        expected.put("block.tf_dnv.butcher_table",
                new String[] {"暮色屠宰台", "暮色屠宰台", "Butcher Table"});
        expected.put("block.tf_dnv.flower",
                new String[] {"暮色盆花", "暮色盆花", "Flower"});
        expected.put("block.tf_dnv.leather_couch",
                new String[] {"暮色皮质沙发", "暮色皮質沙發", "Leather Couch"});
        expected.put("block.tf_dnv.lumber_table",
                new String[] {"暮色木工台", "暮色木工台", "Lumber Table"});
        expected.put("block.tf_dnv.mycologist_table",
                new String[] {"暮色真菌研究台", "暮色真菌研究台", "Mycologist Table"});
        expected.put("block.tf_dnv.wood_chair",
                new String[] {"暮色木椅", "暮色木椅", "Wood Chair"});
        expected.put("block.tf_dnv.wood_table",
                new String[] {"暮色木桌", "暮色木桌", "Wood Table"});
        assertEquals(9, expected.size());
        expected.forEach((key, values) -> {
            assertEquals(values[0], zhCn.get(key), key + "（zh_cn）");
            assertEquals(values[1], zhTw.get(key), key + "（zh_tw）");
            assertEquals(values[2], en.get(key), key + "（en_us）");
        });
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
