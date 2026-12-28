package dimblend.blocks.power;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dimblend.blocks.power.isotope.IsotopeGeneratorBlockItem;
import dimblend.blocks.power.isotope.IsotopeGeneratorHumRules;
import dimblend.blocks.power.isotope.IsotopeGeneratorRules;
import dimblend.blocks.power.solar.SolarPanelItem;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.network.chat.contents.TranslatableContents;

/**
 * 发电板块的数据/资源/文案自检（按类路径直接读 JSON，不启动 Minecraft）：
 * 配方、掉落表、标签、Sable 物理属性、sounds.json 与音频文件、三语语言键、
 * 护目镜排版纯函数与嗡鸣规则。
 */
class PowerBlocksDataTest {

    private static final List<String> LANGS = List.of("zh_cn", "zh_tw", "en_us");
    private static final List<String> ITEM_KEYS = List.of(
            "block.dimblend_blocks.solar_panel",
            "block.dimblend_blocks.isotope_generator",
            "block.dimblend_blocks.isotope_generator_structural",
            SolarPanelItem.TOOLTIP_LINE_1,
            IsotopeGeneratorBlockItem.TOOLTIP_LINE_1,
            IsotopeGeneratorBlockItem.TOOLTIP_LINE_2,
            IsotopeGeneratorBlockItem.MESSAGE_NO_SPACE,
            PowerGoggleLayout.SOLAR_HEADER,
            PowerGoggleLayout.SOLAR_SELF_RATE,
            PowerGoggleLayout.SOLAR_GROUP_RATE,
            PowerGoggleLayout.SOLAR_STORED,
            PowerGoggleLayout.ISOTOPE_HEADER,
            PowerGoggleLayout.ISOTOPE_STATUS_ACTIVE,
            PowerGoggleLayout.ISOTOPE_STATUS_FROZEN,
            PowerGoggleLayout.ISOTOPE_OUTPUT,
            PowerGoggleLayout.ISOTOPE_STORED,
            "subtitles.dimblend_blocks.isotope_hum");

    // ------------------------------------------------------------------ 配方

    @Test
    void solarPanelRecipeMatchesLockedPattern() {
        JsonObject recipe = readJson("data/dimblend_blocks/recipe/crafting/solar_panel.json");
        assertEquals("minecraft:crafting_shaped", recipe.get("type").getAsString());
        assertEquals(List.of(" N ", "NDN", " P "), strings(recipe.getAsJsonArray("pattern")));

        JsonObject key = recipe.getAsJsonObject("key");
        assertEquals(3, key.size());
        assertEquals("eternal_starlight:deepsilver_nugget", key.getAsJsonObject("N").get("item").getAsString());
        assertEquals("minecraft:daylight_detector", key.getAsJsonObject("D").get("item").getAsString());
        assertEquals("createpropulsion:platinum_casing", key.getAsJsonObject("P").get("item").getAsString());

        JsonObject result = recipe.getAsJsonObject("result");
        assertEquals("dimblend_blocks:solar_panel", result.get("id").getAsString());
        assertEquals(1, result.get("count").getAsInt());

        List<String> mods = conditionMods(recipe);
        assertEquals(List.of("eternal_starlight", "createpropulsion"), mods, "配方条件需同时要求两个模组在场");
        for (JsonElement condition : recipe.getAsJsonArray("neoforge:conditions")) {
            assertEquals("neoforge:mod_loaded", condition.getAsJsonObject().get("type").getAsString());
        }
    }

    @Test
    void isotopeGeneratorRecipeIsMirroredMechanicalCrafting() {
        JsonObject recipe = readJson("data/dimblend_blocks/recipe/mechanical_crafting/isotope_generator.json");
        assertEquals("create:mechanical_crafting", recipe.get("type").getAsString());
        assertTrue(recipe.get("accept_mirrored").getAsBoolean(), "accept_mirrored = true");
        List<String> pattern = strings(recipe.getAsJsonArray("pattern"));
        assertEquals(List.of("AIPIA", "IEIEI", "PIBIP", "IEIEI", "AIPIA"), pattern);
        for (String line : pattern) {
            assertEquals(5, line.length(), "每行 5 列: " + line);
        }
        assertEquals(5, pattern.size(), "5 行");

        JsonObject key = recipe.getAsJsonObject("key");
        assertEquals(5, key.size());
        assertEquals("create:andesite_alloy", key.getAsJsonObject("A").get("item").getAsString());
        assertEquals("minecraft:iron_ingot", key.getAsJsonObject("I").get("item").getAsString());
        assertEquals("createpropulsion:platinum_casing", key.getAsJsonObject("P").get("item").getAsString());
        assertEquals("createaddition:electrum_block", key.getAsJsonObject("E").get("item").getAsString());
        assertEquals("createaddition:modular_accumulator", key.getAsJsonObject("B").get("item").getAsString());

        // pattern 里用到的字符必须都在 key 里，key 里也不允许有没用到的字符
        String used = String.join("", pattern).replace(" ", "");
        for (String symbol : key.keySet()) {
            assertTrue(used.contains(symbol), "key 定义了但 pattern 没用: " + symbol);
        }
        for (int i = 0; i < used.length(); i++) {
            assertTrue(key.has(String.valueOf(used.charAt(i))), "pattern 用了但 key 没定义: " + used.charAt(i));
        }

        JsonObject result = recipe.getAsJsonObject("result");
        assertEquals("dimblend_blocks:isotope_generator", result.get("id").getAsString());
        assertEquals(1, result.get("count").getAsInt());

        assertEquals(List.of("create", "createpropulsion", "createaddition"), conditionMods(recipe));
    }

    // ------------------------------------------------------------------ 掉落表

    @Test
    void solarPanelLootDropsItself() {
        JsonObject loot = readJson("data/dimblend_blocks/loot_table/blocks/solar_panel.json");
        assertEquals("minecraft:block", loot.get("type").getAsString());
        JsonArray pools = loot.getAsJsonArray("pools");
        assertEquals(1, pools.size());
        JsonObject pool = pools.get(0).getAsJsonObject();
        assertEquals(1, pool.getAsJsonArray("entries").size());
        assertEquals("dimblend_blocks:solar_panel", pool.getAsJsonArray("entries").get(0).getAsJsonObject()
                .get("name").getAsString());
        assertEquals("minecraft:survives_explosion",
                pool.getAsJsonArray("conditions").get(0).getAsJsonObject().get("condition").getAsString());
    }

    @Test
    void isotopeLootTablesAreEmptyToPreventDoubleDrops() {
        for (String id : List.of("isotope_generator", "isotope_generator_structural")) {
            JsonObject loot = readJson("data/dimblend_blocks/loot_table/blocks/" + id + ".json");
            assertEquals("minecraft:block", loot.get("type").getAsString());
            assertTrue(loot.has("pools"), id + " 必须有 pools 字段");
            assertEquals(0, loot.getAsJsonArray("pools").size(), id + " 的掉落必须由结构协调器统一处理（空 pools）");
        }
    }

    // ------------------------------------------------------------------ 标签

    @Test
    void blockTagsCoverPowerBlocks() {
        List<String> pickaxe = tagValues("data/minecraft/tags/block/mineable/pickaxe.json");
        assertTrue(pickaxe.contains("dimblend_blocks:solar_panel"));
        assertTrue(pickaxe.contains("dimblend_blocks:isotope_generator"));
        assertTrue(pickaxe.contains("dimblend_blocks:isotope_generator_structural"));

        List<String> ironTool = tagValues("data/minecraft/tags/block/needs_iron_tool.json");
        assertTrue(ironTool.contains("dimblend_blocks:isotope_generator"));
        assertTrue(ironTool.contains("dimblend_blocks:isotope_generator_structural"));
        assertFalse(ironTool.contains("dimblend_blocks:solar_panel"), "光伏发电板只需镐，不要求铁镐等级");

        List<String> sableLight = tagValues("data/sable/tags/block/light.json");
        assertTrue(sableLight.contains("dimblend_blocks:solar_panel"), "光伏发电板要进 Sable 轻量方块标签");

        // 扳手拆除：方块实现 IWrenchable（compat 子类）保证 Create 扳手潜行右键整机拆除，
        // 同时本模块以 replace:false 自带 create:wrench_pickup 标签文件，只追加自己的 3 个方块，
        // 绝不覆盖 Create 自带条目、也不夹带 oil_pipe（OilPipeAssetsTest 锁定同一口径）。
        // 只查本模块源资源目录：类路径会命中 Create 自带 jar 里的同名文件。
        java.nio.file.Path wrenchPath = java.nio.file.Paths.get("src", "main", "resources",
                "data/create/tags/block/wrench_pickup.json");
        if (!java.nio.file.Files.exists(wrenchPath)) {
            wrenchPath = java.nio.file.Paths.get("dimblend-blocks", "src", "main", "resources",
                    "data/create/tags/block/wrench_pickup.json");
        }
        assertTrue(java.nio.file.Files.exists(wrenchPath), "缺少本模块的 data/create/tags/block/wrench_pickup.json");
        JsonObject wrenchTag;
        try {
            wrenchTag = JsonParser.parseString(java.nio.file.Files.readString(wrenchPath,
                    StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        assertFalse(wrenchTag.has("replace") && wrenchTag.get("replace").getAsBoolean(),
                "replace 必须为 false：只追加本模块方块，不覆盖 Create 自带标签");
        List<String> wrenchValues = strings(wrenchTag.getAsJsonArray("values"));
        assertTrue(wrenchValues.contains("dimblend_blocks:solar_panel"));
        assertTrue(wrenchValues.contains("dimblend_blocks:isotope_generator"));
        assertTrue(wrenchValues.contains("dimblend_blocks:isotope_generator_structural"));
        assertFalse(wrenchValues.contains("dimblend_blocks:oil_pipe"), "抽油管道绝不能被扳手整根拆走");
        assertEquals(3, wrenchValues.size(), "标签只列发电板块的 3 个方块");
    }

    // ------------------------------------------------------------------ Sable 物理属性

    @Test
    void sablePhysicsProperties() {
        JsonObject core = readJson("data/sable/physics_block_properties/isotope_generator.json");
        assertEquals("dimblend_blocks:isotope_generator", core.get("selector").getAsString());
        assertEquals(IsotopeGeneratorBlockItem.MASS_KPG, core.getAsJsonObject("properties").get("sable:mass").getAsDouble(),
                1.0E-9D, "核心质量 16.0 kpg，与物品 tooltip 常量一致");
        assertEquals(16.0D, core.getAsJsonObject("properties").get("sable:mass").getAsDouble(), 1.0E-9D);
        assertFalse(core.has("priority"), "核心用默认 priority 1000");

        JsonObject structural = readJson("data/sable/physics_block_properties/isotope_generator_structural.json");
        assertEquals("dimblend_blocks:isotope_generator_structural", structural.get("selector").getAsString());
        assertEquals(0.0D, structural.getAsJsonObject("properties").get("sable:mass").getAsDouble(), 1.0E-9D,
                "26 个结构块零质量：质量全部记在核心 16 kpg 上");
        assertEquals(1005, structural.get("priority").getAsInt(), "结构块用更高 priority 覆盖默认值");
        assertFalse(core.get("selector").getAsString().equals(structural.get("selector").getAsString()));
    }

    // ------------------------------------------------------------------ 音效

    @Test
    void soundJsonAndOggAssetMatchSoundId() throws IOException {
        JsonObject sounds = readJson("assets/dimblend_blocks/sounds.json");
        JsonObject hum = sounds.getAsJsonObject(PowerSounds.ISOTOPE_HUM_ID);
        assertNotNull(hum, "sounds.json 必须声明 " + PowerSounds.ISOTOPE_HUM_ID);
        assertEquals("blocks", hum.get("category").getAsString());
        JsonArray entries = hum.getAsJsonArray("sounds");
        assertEquals(1, entries.size());
        JsonObject entry = entries.get(0).getAsJsonObject();
        assertEquals("dimblend_blocks:" + PowerSounds.ISOTOPE_HUM_ID, entry.get("name").getAsString());
        assertEquals(16, entry.get("attenuation_distance").getAsInt(), "衰减距离 16 格，与起播半径一致");
        assertTrue(entry.get("preload").getAsBoolean());
        assertFalse(entry.get("stream").getAsBoolean());

        try (InputStream in = requireResource("assets/dimblend_blocks/sounds/" + PowerSounds.ISOTOPE_HUM_ID + ".ogg")) {
            byte[] ogg = in.readAllBytes();
            assertTrue(ogg.length > 1000, "isotope_hum.ogg 应是非空 OGG 素材");
            assertEquals('O', (char) ogg[0]);
            assertEquals('g', (char) ogg[1]);
            assertEquals('g', (char) ogg[2]);
            assertEquals('S', (char) ogg[3]);
        }
    }

    // ------------------------------------------------------------------ 语言键

    @Test
    void allThreeLangFilesContainNewKeysWithPlaceholders() {
        for (String lang : LANGS) {
            JsonObject json = readJson("assets/dimblend_blocks/lang/" + lang + ".json");
            for (String key : ITEM_KEYS) {
                assertTrue(json.has(key), lang + " 缺少语言键: " + key);
                assertFalse(json.get(key).getAsString().isBlank(), lang + " 的语言键为空: " + key);
            }
            assertEquals(2, countPlaceholders(json.get(PowerGoggleLayout.SOLAR_GROUP_RATE).getAsString()),
                    lang + " 联排总发电需要 2 个 %s 占位：块数与 FE/s");
            assertEquals(1, countPlaceholders(json.get(PowerGoggleLayout.SOLAR_SELF_RATE).getAsString()));
            assertEquals(2, countPlaceholders(json.get(PowerGoggleLayout.SOLAR_STORED).getAsString()));
            assertEquals(1, countPlaceholders(json.get(PowerGoggleLayout.ISOTOPE_OUTPUT).getAsString()));
            assertEquals(2, countPlaceholders(json.get(PowerGoggleLayout.ISOTOPE_STORED).getAsString()));
            assertEquals(0, countPlaceholders(json.get(PowerGoggleLayout.ISOTOPE_STATUS_ACTIVE).getAsString()));
            assertEquals(0, countPlaceholders(json.get(PowerGoggleLayout.ISOTOPE_STATUS_FROZEN).getAsString()));
        }
        // 关键文案逐字锁定（决策 Q6 / Q8 玩家定稿）
        JsonObject zh = readJson("assets/dimblend_blocks/lang/zh_cn.json");
        assertEquals("空间不足，需要 3×3×3 空间", zh.get(IsotopeGeneratorBlockItem.MESSAGE_NO_SPACE).getAsString());
        assertEquals("运行中", zh.get(PowerGoggleLayout.ISOTOPE_STATUS_ACTIVE).getAsString());
        assertEquals("休眠结冰", zh.get(PowerGoggleLayout.ISOTOPE_STATUS_FROZEN).getAsString());
        JsonObject tw = readJson("assets/dimblend_blocks/lang/zh_tw.json");
        assertEquals("空間不足，需要 3×3×3 空間", tw.get(IsotopeGeneratorBlockItem.MESSAGE_NO_SPACE).getAsString());
        JsonObject en = readJson("assets/dimblend_blocks/lang/en_us.json");
        assertEquals("Not enough space (requires 3x3x3)", en.get(IsotopeGeneratorBlockItem.MESSAGE_NO_SPACE).getAsString());

        for (JsonObject json : List.of(zh, tw, en)) {
            // 旧版多行提示已被 Q6/Q8 覆盖，不得残留
            assertFalse(json.has("block.dimblend_blocks.solar_panel.tooltip.2"), "太阳板只保留单行提示");
            assertFalse(json.has("block.dimblend_blocks.isotope_generator.tooltip.mass"), "同位素只保留两行提示");
            // Ponder 场景文案：两个场景各 1 个 header + 5 行 text，全部非空
            for (String scene : List.of("solar_panel", "isotope_generator")) {
                String prefix = "dimblend_blocks.ponder." + scene + ".";
                for (String suffix : List.of("header", "text_1", "text_2", "text_3", "text_4", "text_5")) {
                    assertTrue(json.has(prefix + suffix), "缺少 Ponder 语言键: " + prefix + suffix);
                    assertFalse(json.get(prefix + suffix).getAsString().isBlank(), prefix + suffix);
                }
            }
        }
        // 决策 Q6：光伏发电板单行提示
        assertEquals("有阳光就能发电", zh.get(SolarPanelItem.TOOLTIP_LINE_1).getAsString());
        assertEquals("有陽光就能發電", tw.get(SolarPanelItem.TOOLTIP_LINE_1).getAsString());
        assertEquals("Generates power whenever sunlight reaches it", en.get(SolarPanelItem.TOOLTIP_LINE_1).getAsString());
        // 决策 Q8：同位素发电机两行提示（分属两个独立键，不含换行符）
        assertEquals("使用极端环境发电", zh.get(IsotopeGeneratorBlockItem.TOOLTIP_LINE_1).getAsString());
        assertEquals("但温和的环境会反而使其变得极端", zh.get(IsotopeGeneratorBlockItem.TOOLTIP_LINE_2).getAsString());
        assertEquals("使用極端環境發電", tw.get(IsotopeGeneratorBlockItem.TOOLTIP_LINE_1).getAsString());
        assertEquals("但溫和的環境會反而使其變得極端", tw.get(IsotopeGeneratorBlockItem.TOOLTIP_LINE_2).getAsString());
        assertEquals("Generates power from extreme environments", en.get(IsotopeGeneratorBlockItem.TOOLTIP_LINE_1).getAsString());
        assertEquals("Yet mild environments turn it extreme instead", en.get(IsotopeGeneratorBlockItem.TOOLTIP_LINE_2).getAsString());
        for (JsonObject json : List.of(zh, tw, en)) {
            for (String key : List.of(SolarPanelItem.TOOLTIP_LINE_1, IsotopeGeneratorBlockItem.TOOLTIP_LINE_1,
                    IsotopeGeneratorBlockItem.TOOLTIP_LINE_2)) {
                assertFalse(json.get(key).getAsString().contains("\n"), key + " 不能靠换行拼接多行");
            }
        }
    }

    // ------------------------------------------------------------------ 护目镜排版

    @Test
    void goggleLayoutUsesCreateIndentAndGrayStyling() {
        assertEquals("    ", PowerGoggleLayout.GUTTER);
        assertEquals("  ", PowerGoggleLayout.INDENT);

        Component header = PowerGoggleLayout.solarHeader();
        assertTrue(header.getContents() instanceof PlainTextContents.LiteralContents);
        assertEquals(PowerGoggleLayout.GUTTER, ((PlainTextContents.LiteralContents) header.getContents()).text());
        assertEquals(1, header.getSiblings().size());
        assertTrue(header.getSiblings().get(0).getContents() instanceof TranslatableContents);
        assertEquals(PowerGoggleLayout.SOLAR_HEADER, ((TranslatableContents) header.getSiblings().get(0).getContents()).getKey());

        Component groupLine = PowerGoggleLayout.solarGroupRate(3, 6.0D);
        assertEquals(PowerGoggleLayout.GUTTER + PowerGoggleLayout.INDENT,
                ((PlainTextContents.LiteralContents) groupLine.getContents()).text());
        TranslatableContents groupText = (TranslatableContents) groupLine.getSiblings().get(0).getContents();
        assertEquals(PowerGoggleLayout.SOLAR_GROUP_RATE, groupText.getKey());
        assertEquals(2, groupText.getArgs().length);
        assertEquals(3, groupText.getArgs()[0]);
        assertEquals("6.0", groupText.getArgs()[1]);

        Component storedLine = PowerGoggleLayout.solarStored(1234, 5000);
        TranslatableContents storedText = (TranslatableContents) storedLine.getSiblings().get(0).getContents();
        assertEquals(PowerGoggleLayout.SOLAR_STORED, storedText.getKey());
        assertEquals("1,234", storedText.getArgs()[0]);
        assertEquals("5,000", storedText.getArgs()[1]);

        TranslatableContents selfText = (TranslatableContents) PowerGoggleLayout.solarSelfRate(2.0D)
                .getSiblings().get(0).getContents();
        assertEquals("2.0", selfText.getArgs()[0]);

        TranslatableContents activeText = (TranslatableContents) PowerGoggleLayout.isotopeStatus(true)
                .getSiblings().get(0).getContents();
        assertEquals(PowerGoggleLayout.ISOTOPE_STATUS_ACTIVE, activeText.getKey());
        TranslatableContents frozenText = (TranslatableContents) PowerGoggleLayout.isotopeStatus(false)
                .getSiblings().get(0).getContents();
        assertEquals(PowerGoggleLayout.ISOTOPE_STATUS_FROZEN, frozenText.getKey());

        TranslatableContents isotopeStored = (TranslatableContents) PowerGoggleLayout.isotopeStored(100_000,
                IsotopeGeneratorRules.CAPACITY).getSiblings().get(0).getContents();
        assertEquals(PowerGoggleLayout.ISOTOPE_STORED, isotopeStored.getKey());
        assertEquals("100,000", isotopeStored.getArgs()[0]);
        assertEquals("100,000", isotopeStored.getArgs()[1]);
    }

    @Test
    void numberFormattingIsLocaleRoot() {
        assertEquals("4.0", PowerGoggleLayout.formatRate(4.0D));
        assertEquals("0.0", PowerGoggleLayout.formatRate(0.0D));
        assertEquals("2.5", PowerGoggleLayout.formatRate(2.5D));
        assertEquals("0.0", PowerGoggleLayout.formatRate(-1.0D));
        assertEquals("0.0", PowerGoggleLayout.formatRate(Double.NaN));
        assertEquals("0.0", PowerGoggleLayout.formatRate(Double.POSITIVE_INFINITY));
        assertEquals("100,000", PowerGoggleLayout.formatCount(100_000));
        assertEquals("1,234", PowerGoggleLayout.formatCount(1234));
        assertEquals("0", PowerGoggleLayout.formatCount(0));
        assertEquals("0", PowerGoggleLayout.formatCount(-5));
    }

    // ------------------------------------------------------------------ 嗡鸣规则

    @Test
    void humHysteresisAndVolumeCurve() {
        assertEquals(16.0D, IsotopeGeneratorHumRules.START_RADIUS, 1.0E-9D);
        assertEquals(19.0D, IsotopeGeneratorHumRules.STOP_RADIUS, 1.0E-9D);
        assertEquals(256.0D, IsotopeGeneratorHumRules.START_RADIUS_SQ, 1.0E-9D);
        assertEquals(361.0D, IsotopeGeneratorHumRules.STOP_RADIUS_SQ, 1.0E-9D);
        assertEquals(19, IsotopeGeneratorHumRules.SCAN_RADIUS);
        assertTrue(IsotopeGeneratorHumRules.HUM_VOLUME >= 0.5F && IsotopeGeneratorHumRules.HUM_VOLUME <= 0.7F);

        assertTrue(IsotopeGeneratorHumRules.shouldKeepOrStart(false, 256.0D, true), "16 格内起播");
        assertFalse(IsotopeGeneratorHumRules.shouldKeepOrStart(false, 289.0D, true), "17 格未跟踪不起播");
        assertTrue(IsotopeGeneratorHumRules.shouldKeepOrStart(true, 361.0D, true), "已跟踪 19 格内保持（滞回带）");
        assertFalse(IsotopeGeneratorHumRules.shouldKeepOrStart(true, 361.0001D, true), "超出 19 格停播");
        assertFalse(IsotopeGeneratorHumRules.shouldKeepOrStart(false, 0.0D, false), "不活跃一律否");
        assertFalse(IsotopeGeneratorHumRules.shouldKeepOrStart(true, 0.0D, false), "淡出后不再保留");
        assertFalse(IsotopeGeneratorHumRules.shouldKeepOrStart(false, Double.NaN, true));

        assertEquals(IsotopeGeneratorHumRules.HUM_VOLUME, IsotopeGeneratorHumRules.targetVolume(true), 1.0E-6F);
        assertEquals(0.0F, IsotopeGeneratorHumRules.targetVolume(false), 1.0E-6F);

        // 淡入：从 0 起 5 tick 到位且不越过目标
        float volume = 0.0F;
        for (int tick = 0; tick < 5; tick++) {
            volume = IsotopeGeneratorHumRules.stepVolume(volume, IsotopeGeneratorHumRules.HUM_VOLUME);
            assertTrue(volume <= IsotopeGeneratorHumRules.HUM_VOLUME + 1.0E-6F, "不能越过目标");
        }
        assertEquals(IsotopeGeneratorHumRules.HUM_VOLUME, volume, 1.0E-6F, "5 tick 淡入到位");

        // 淡出：几何收敛到静音门限以下后应停止
        int ticks = 0;
        while (volume > IsotopeGeneratorHumRules.SILENCE_THRESHOLD && ticks < 60) {
            volume = IsotopeGeneratorHumRules.stepVolume(volume, 0.0F);
            assertTrue(volume >= 0.0F, "淡出不能穿到负值");
            ticks++;
        }
        assertTrue(volume <= IsotopeGeneratorHumRules.SILENCE_THRESHOLD, "淡出最终到达静音门限");
        assertTrue(ticks <= 20, "淡出应在约 0.75-1 秒内完成，实际 " + ticks + " tick");

        // 极端输入兜底
        assertEquals(0.0F, IsotopeGeneratorHumRules.stepVolume(Float.NaN, 0.0F), 1.0E-6F);
        assertEquals(1.0F, IsotopeGeneratorHumRules.stepVolume(1.0F, 5.0F), 1.0E-6F, "目标夹到 [0,1]");
        assertEquals(0.75F, IsotopeGeneratorHumRules.stepVolume(1.0F, 0.75F), 1.0E-6F);

        assertTrue(IsotopeGeneratorHumRules.isAudioOutputAudible(1.0F, 1.0F));
        assertFalse(IsotopeGeneratorHumRules.isAudioOutputAudible(0.0F, 1.0F), "MASTER=0 时必须硬停");
        assertFalse(IsotopeGeneratorHumRules.isAudioOutputAudible(1.0F, 0.0F), "BLOCKS=0 时必须硬停");
        assertFalse(IsotopeGeneratorHumRules.isAudioOutputAudible(Float.NaN, 1.0F));
    }

    // ------------------------------------------------------------------ 工具

    private static int countPlaceholders(String text) {
        int count = 0;
        int index = text.indexOf("%s");
        while (index >= 0) {
            count++;
            index = text.indexOf("%s", index + 2);
        }
        return count;
    }

    private static List<String> conditionMods(JsonObject recipe) {
        JsonArray conditions = recipe.getAsJsonArray("neoforge:conditions");
        assertNotNull(conditions, "缺少 neoforge:conditions");
        List<String> mods = new java.util.ArrayList<>();
        for (JsonElement element : conditions) {
            mods.add(element.getAsJsonObject().get("modid").getAsString());
        }
        return mods;
    }

    private static List<String> tagValues(String path) {
        JsonObject tag = readJson(path);
        JsonArray values = tag.getAsJsonArray("values");
        assertNotNull(values, path + " 缺少 values");
        List<String> result = new java.util.ArrayList<>();
        for (JsonElement element : values) {
            if (element.isJsonPrimitive()) {
                result.add(element.getAsString());
            } else {
                result.add(element.getAsJsonObject().get("id").getAsString());
            }
        }
        return result;
    }

    private static List<String> strings(JsonArray array) {
        return java.util.stream.StreamSupport.stream(array.spliterator(), false)
                .map(JsonElement::getAsString)
                .toList();
    }

    private static JsonObject readJson(String path) {
        return JsonParser.parseString(readRaw(path)).getAsJsonObject();
    }

    private static String readRaw(String path) {
        try (InputStream in = requireResource(path)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static InputStream requireResource(String path) {
        InputStream in = PowerBlocksDataTest.class.getClassLoader().getResourceAsStream(path);
        assertNotNull(in, "类路径资源缺失: " + path);
        return in;
    }
}