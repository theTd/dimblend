package dimblend.experience.compat.aether;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

/**
 * 天境隐身斗篷移除的静态契约（R6）：纯判定 + 「发出去的 jar 里到底写了什么」。
 *
 * <p>单测跑在没有 Minecraft bootstrap 的 JVM 里，所以这里只查文件与纯函数。
 * 钉的六件事：</p>
 * <ol>
 *   <li>银地牢两张战利品表里斗篷彻底消失，且其余条目<b>逐条仍在</b>（不能顺手删多了）；</li>
 *   <li>两张表都带 {@code neoforge:mod_loaded: aether} 条件——没有它，aether 缺席时
 *       {@code LootTable} 反序列化会去找 {@code aether:chests/...} 而报缺表；</li>
 *   <li>{@code aether:silver_dungeon_loot} 标签必须 {@code "replace": true}——
 *       缺这一条 {@code TagLoader} 取并集，斗篷等于没删；</li>
 *   <li>标签里每一项都是 {@code {"id": ..., "required": false}}：aether 缺席时
 *       {@code TagLoader} 不报缺项（例如 {@code :dimblend-experience:runGameTestServer}
 *       这种只带本模块的独立环境）；</li>
 *   <li>JEI 隐藏标签点名斗篷，且 {@code c:hidden_from_recipe_viewers}（JEI/EMI 原生
 *       隐藏标签）也点名它；</li>
 *   <li>切换键的 mixin 既跳过注册、又把 {@code V} 解绑（{@code setKey(UNKNOWN)} +
 *       {@code resetMapping()}），否则构造器写进 {@code MAP} 的绑定仍会响应按键。</li>
 * </ol>
 */
class AetherInvisibilityRulesTest {

    private static final String CLOAK = AetherInvisibilityRules.CLOAK_ID;

    @Test
    void recognisesTheCloakAndItsToggleKeyOnly() {
        assertTrue(AetherInvisibilityRules.isCloakItem("aether:invisibility_cloak"));
        assertFalse(AetherInvisibilityRules.isCloakItem("aether:valkyrie_cape"));
        assertFalse(AetherInvisibilityRules.isCloakItem("minecraft:leather_chestplate"));
        assertFalse(AetherInvisibilityRules.isCloakItem(null));

        assertTrue(AetherInvisibilityRules.isInvisibilityToggleKey("key.aether.invisibility_toggle.desc"));
        assertFalse(AetherInvisibilityRules.isInvisibilityToggleKey("key.aether.gravitite_jump_ability.desc"));
        assertFalse(AetherInvisibilityRules.isInvisibilityToggleKey("key.aether.open_accessory_inventory.desc"));
        assertFalse(AetherInvisibilityRules.isInvisibilityToggleKey(null));
    }

    @Test
    void tagRewriteKeepsEveryOtherSilverDungeonEntry() {
        assertFalse(AetherInvisibilityRules.keepsSilverDungeonTagEntry(CLOAK));
        assertTrue(AetherInvisibilityRules.keepsSilverDungeonTagEntry("aether:valkyrie_cape"));
        assertTrue(AetherInvisibilityRules.keepsSilverDungeonTagEntry("aether:golden_feather"));
    }

    @Test
    void treasureTableDropsTheCloakAndKeepsTheOtherFourEntries() throws IOException {
        JsonObject table = readJson(moduleRoot()
                .resolve("src/main/resources/data/aether/loot_table/chests/dungeon/silver/silver_dungeon_treasure.json"));
        assertEquals("minecraft:chest", table.get("type").getAsString());
        assertFalse(itemNames(table).contains(CLOAK), "treasure table must not name the cloak");

        JsonArray entries = table.getAsJsonArray("pools").get(0).getAsJsonObject().getAsJsonArray("entries");
        assertEquals(4, entries.size(), "exactly the cloak entry is removed");
        List<String> kept = new ArrayList<>();
        for (JsonElement entry : entries) {
            kept.add(entry.getAsJsonObject().get("value") != null
                    ? entry.getAsJsonObject().get("value").getAsString()
                    : entry.getAsJsonObject().get("name").getAsString());
        }
        assertEquals(List.of(
                "aether:chests/dungeon/silver/silver_dungeon_valkyrie",
                "aether:lightning_sword",
                "aether:holy_sword",
                "aether:regeneration_stone"), kept);
    }

    @Test
    void rewardTableDropsTheCloakFromItsFlatPoolOnly() throws IOException {
        JsonObject table = readJson(moduleRoot()
                .resolve("src/main/resources/data/aether/loot_table/chests/dungeon/silver/silver_dungeon_reward.json"));
        assertFalse(itemNames(table).contains(CLOAK), "reward table must not name the cloak");

        JsonArray pools = table.getAsJsonArray("pools");
        assertEquals(4, pools.size(), "pool structure must be preserved");
        JsonArray flatPoolEntries = pools.get(3).getAsJsonObject().getAsJsonArray("entries");
        assertEquals(17, flatPoolEntries.size(), "only the cloak entry is removed from the flat pool");
        assertTrue(itemNames(pools.get(3).getAsJsonObject()).contains("aether:lightning_sword"));
        assertTrue(itemNames(pools.get(3).getAsJsonObject()).contains("minecraft:saddle"));
        // 权重不因删一项而重排：lightning_sword / holy_sword 仍是 4。
        // 这一池里还有 {@code minecraft:loot_table} 条目（用 "value" 而不是 "name"），跳过它们。
        for (JsonElement entry : flatPoolEntries) {
            JsonObject object = entry.getAsJsonObject();
            if (object.has("name") && "aether:lightning_sword".equals(object.get("name").getAsString())) {
                assertEquals(4, object.get("weight").getAsInt());
            }
        }
    }

    /**
     * 两张银地牢战利品表都是 {@code aether} 的<b>覆盖文件</b>（同 id 覆盖 jia 内同名表）。
     *
     * <p>没有 {@code neoforge:mod_loaded} 条件时，aether 缺席的安装里这两份 json 仍会被
     * 数据包加载，而表里引用的 {@code aether:chests/dungeon/silver/silver_dungeon_valkyrie}
     * 等子表并不存在——{@code LootTable} 反序列化阶段就抛缺表。加上条件后整份文件被跳过。</p>
     */
    @Test
    void bothSilverDungeonTablesAreConditionalOnAether() throws IOException {
        for (String file : List.of("silver_dungeon_treasure.json", "silver_dungeon_reward.json")) {
            JsonObject table = readJson(moduleRoot().resolve(
                    "src/main/resources/data/aether/loot_table/chests/dungeon/silver/" + file));
            JsonArray conditions = table.getAsJsonArray("neoforge:conditions");
            assertNotNull(conditions, file + " must be skipped when aether is absent");
            assertEquals(1, conditions.size(), file + " needs exactly one condition");
            JsonObject condition = conditions.get(0).getAsJsonObject();
            assertEquals("neoforge:mod_loaded", condition.get("type").getAsString());
            assertEquals("aether", condition.get("modid").getAsString());
        }
    }

    @Test
    void silverDungeonTagIsAReplaceOverrideWithoutTheCloak() throws IOException {
        JsonObject tag = readJson(moduleRoot()
                .resolve("src/main/resources/data/aether/tags/item/silver_dungeon_loot.json"));
        assertTrue(tag.has("replace") && tag.get("replace").getAsBoolean(),
                "without \"replace\": true the tag is merged and the cloak survives");
        Set<String> ids = tagEntryIds(tag);
        assertFalse(ids.contains(CLOAK), "tag must not list the cloak");
        assertEquals(18, ids.size());
        assertTrue(ids.contains("aether:valkyrie_cape"));
        assertTrue(ids.contains("aether:valkyrie_hoe"));
        assertEveryEntryIsOptional(tag, "aether:silver_dungeon_loot");
    }

    @Test
    void globalLootModifierIsRegisteredAndTyped() throws IOException {
        Path moduleRoot = moduleRoot();
        JsonObject registry = readJson(moduleRoot.resolve(
                "src/main/resources/data/neoforge/loot_modifiers/global_loot_modifiers.json"));
        Set<String> entries = new LinkedHashSet<>();
        for (JsonElement entry : registry.getAsJsonArray("entries")) {
            entries.add(entry.getAsString());
        }
        assertTrue(entries.contains("dimblend_experience:aether_invisibility_cloak"));

        JsonObject modifier = readJson(moduleRoot.resolve(
                "src/main/resources/data/dimblend_experience/loot_modifiers/aether_invisibility_cloak.json"));
        assertEquals("dimblend_experience:aether_invisibility_cloak", modifier.get("type").getAsString());
        assertTrue(modifier.getAsJsonArray("conditions").isEmpty());
    }

    @Test
    void jeiHiddenTagNamesTheCloak() throws IOException {
        JsonObject tag = readJson(moduleRoot()
                .resolve("src/main/resources/data/dimblend_experience/tags/item/hidden_from_jei.json"));
        assertTrue(tagEntryIds(tag).contains(CLOAK));
        assertEveryEntryIsOptional(tag, "dimblend_experience:hidden_from_jei");
    }

    /**
     * JEI / EMI 都认 {@code c:hidden_from_recipe_viewers}（Common Tags 的配方查看器隐藏标签），
     * 所以除了本模块自己的 {@code hidden_from_jei}，还要往 {@code c} 里写一份：别的整合包
     * 或别的模组按官方口径隐藏物品时，走的是这一条。
     */
    @Test
    void commonHiddenFromRecipeViewersTagNamesTheCloak() throws IOException {
        JsonObject tag = readJson(moduleRoot()
                .resolve("src/main/resources/data/c/tags/item/hidden_from_recipe_viewers.json"));
        assertFalse(tag.get("replace").getAsBoolean(), "c tags must merge, never replace");
        assertTrue(tagEntryIds(tag).contains(CLOAK));
        assertEveryEntryIsOptional(tag, "c:hidden_from_recipe_viewers");
    }

    /**
     * 键位：只跳过 {@code register} 拦不住按键——{@code KeyMapping} 的构造器自己就把
     * {@code V -> 这张表} 写进了静态 {@code MAP}。所以 mixin 必须在跳过注册的同时解绑。
     *
     * <p>这条只能在源码层断言：{@code KeyMapping} 需要 bootstrap 才能构造，本测试 JVM 里起不来。</p>
     */
    @Test
    void toggleKeyMixinUnbindsInsteadOfOnlySkippingRegistration() throws IOException {
        Path mixin = moduleRoot().resolve(
                "src/main/java/dimblend/experience/mixin/client/compat/aether/AetherInvisibilityKeyMixin.java");
        assertTrue(Files.isRegularFile(mixin), "Expected the key mixin to exist: " + mixin);
        String source = Files.readString(mixin, StandardCharsets.UTF_8);
        assertTrue(source.contains("RegisterKeyMappingsEvent;register(Lnet/minecraft/client/KeyMapping;)V"),
                "the injection point must stay the register call");
        assertTrue(source.contains("mapping.setKey(InputConstants.UNKNOWN)"),
                "skipping registration alone leaves V -> KeyMapping in KeyMapping.MAP");
        assertTrue(source.contains("KeyMapping.resetMapping()"),
                "setKey alone leaves the stale MAP entry pointing at the old key");
        // 顺序也要对：先 setKey 再 resetMapping，否则重建出来的还是 V。
        assertTrue(source.indexOf("setKey(InputConstants.UNKNOWN)") < source.indexOf("resetMapping()"),
                "resetMapping must run after the key is cleared");
    }

    /** 递归收集一份战利品 JSON 里所有 {@code "name"} 字段。 */
    private static Set<String> itemNames(JsonElement element) {
        Set<String> names = new LinkedHashSet<>();
        collectNames(element, names);
        return names;
    }

    private static void collectNames(JsonElement element, Set<String> names) {
        if (element == null) {
            return;
        }
        if (element.isJsonArray()) {
            for (JsonElement child : element.getAsJsonArray()) {
                collectNames(child, names);
            }
            return;
        }
        if (!element.isJsonObject()) {
            return;
        }
        JsonObject object = element.getAsJsonObject();
        if (object.has("name") && object.get("name").isJsonPrimitive()) {
            names.add(object.get("name").getAsString());
        }
        for (String key : object.keySet()) {
            collectNames(object.get(key), names);
        }
    }

    /** 物品标签的 values：兼容 {@code "id"} 字符串与 {@code {"id": ..., "required": ...}} 两种写法。 */
    private static Set<String> tagEntryIds(JsonObject tag) {
        Set<String> ids = new LinkedHashSet<>();
        for (JsonElement value : tag.getAsJsonArray("values")) {
            ids.add(value.isJsonPrimitive() ? value.getAsString() : value.getAsJsonObject().get("id").getAsString());
        }
        return ids;
    }

    /**
     * 每一项都必须是 {@code {"id": ..., "required": false}}。
     *
     * <p>{@code TagLoader} 对裸字符串条目默认 {@code required = true}：aether 缺席时整份标签
     * 直接报缺项，连带把加载它的那条数据包链打断。本模块的独立 GameTest 环境正是这种情形。</p>
     */
    private static void assertEveryEntryIsOptional(JsonObject tag, String label) {
        for (JsonElement value : tag.getAsJsonArray("values")) {
            assertTrue(value.isJsonObject(), label + " must spell every entry as an object");
            JsonObject entry = value.getAsJsonObject();
            assertTrue(entry.has("required") && !entry.get("required").getAsBoolean(),
                    label + " entry " + entry + " must be optional");
        }
    }

    private static JsonObject readJson(Path path) throws IOException {
        assertTrue(Files.isRegularFile(path), "Expected datapack file to exist: " + path);
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    /**
     * Gradle 的 {@code test} 任务以模块目录为工作目录，IDE / 单仓根直接跑时是仓库根。两种都认。
     */
    private static Path moduleRoot() {
        Path cwd = Path.of("").toAbsolutePath();
        Path nested = cwd.resolve("dimblend-experience");
        if (Files.isDirectory(nested) && Files.isRegularFile(nested.resolve("build.gradle"))) {
            return nested;
        }
        return cwd;
    }
}
