package dimblend.experience.advancement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import net.minecraft.advancements.AdvancementNode;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

/**
 * Slice D1 的数据与散点契约：27 份成就 JSON、26 个 id 的两环分区、54 个语言键、
 * 以及 200 个 seed 下的散点布局。
 */
class DblAdvancementDataAndScatterTest {

    private static final String RESOURCE_DIR = "data/dimblend_experience/advancement/dbl";
    private static final String LANG_ZH = "assets/dimblend_experience/lang/zh_cn.json";
    private static final String LANG_EN = "assets/dimblend_experience/lang/en_us.json";
    private static final int EXPECTED_LANG_KEYS = 54;
    private static final int SEED_SAMPLES = 200;

    private static final Set<String> OPTIONAL_ICON_MODS = Set.of(
            "dimblend_blocks", "kaleidoscope_tavern", "yet_another_thirst", "create", "camerapture",
            "createdieselgenerators", "fluid", "simulated", "createaddition", "cold_sweat");

    /** 图标是原版、但判据/授予方来自可选模组的条件白名单（与 {@link #OPTIONAL_ICON_MODS} 分开）。 */
    private static final Set<String> ALLOWED_CONDITION_MODS = Set.of(
            "kaleidoscope_cookery", "dimblend_carwash");

    @Test
    void twentySevenAdvancementFilesMatchDeclaredTree() throws IOException {
        List<Path> files;
        try (Stream<Path> stream = Files.list(advancementDir())) {
            files = stream
                    .filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(".json"))
                    .sorted()
                    .toList();
        }
        assertEquals(27, files.size(), "DBL 成就树必须恰好 27 份 JSON（1 root + 26 子项）");

        Set<String> actual = new TreeSet<>();
        for (Path file : files) {
            String name = file.getFileName().toString();
            actual.add(name.substring(0, name.length() - ".json".length()));
        }
        Set<String> expected = new TreeSet<>();
        expected.add("root");
        for (ResourceLocation id : DblAdvancements.ALL_CHILDREN) {
            expected.add(fileNameOf(id));
        }
        assertEquals(expected, actual, "JSON 文件必须与 DblAdvancements 的 26 个 id 一一对应");
    }

    @Test
    void rootJsonKeepsLockedDisplayAndImpossibleCriterion() throws IOException {
        JsonObject root = readJson(RESOURCE_DIR + "/root.json");
        JsonObject display = root.getAsJsonObject("display");
        assertNotNull(display, "root 必须有 display");
        assertEquals("railways:track_create_andesite_wide",
                display.getAsJsonObject("icon").get("id").getAsString(), "root 图标是锁定值");
        assertEquals("create:textures/block/andesite_casing.png",
                display.get("background").getAsString(), "root 背景是锁定值");
        assertEquals("advancement.dimblend_experience.dbl.root.title",
                display.getAsJsonObject("title").get("translate").getAsString());
        assertEquals("advancement.dimblend_experience.dbl.root.desc",
                display.getAsJsonObject("description").get("translate").getAsString());
        assertEquals("task", display.get("frame").getAsString());
        assertTrue(display.get("hidden").getAsBoolean(), "root 必须 hidden");
        assertFalse(display.get("show_toast").getAsBoolean(), "root 不弹 toast");
        assertFalse(display.get("announce_to_chat").getAsBoolean(), "root 不播报");
        assertFalse(root.has("parent"), "root 不能有 parent");
        assertFalse(root.has("neoforge:conditions"),
                "root 不能挂条件：缺 Railways 时要靠 DblRootJsonFallback 兜底而不是整包消失");
        JsonObject never = root.getAsJsonObject("criteria").getAsJsonObject("never");
        assertNotNull(never, "root 必须有 never 判据");
        assertEquals("minecraft:impossible", never.get("trigger").getAsString());
    }

    @Test
    void everyChildIsVisibleTaskOrChallengeWithRealCriteria() throws IOException {
        for (ResourceLocation id : DblAdvancements.ALL_CHILDREN) {
            String path = RESOURCE_DIR + "/" + fileNameOf(id) + ".json";
            JsonObject json = readJson(path);

            assertEquals(DblAdvancements.ROOT_ID.toString(), json.get("parent").getAsString(),
                    path + " 的 parent 必须是 dbl/root");

            JsonObject display = json.getAsJsonObject("display");
            assertNotNull(display, path + " 缺 display");
            assertFalse(display.get("hidden").getAsBoolean(), path + " 必须 hidden=false");
            assertTrue(display.get("show_toast").getAsBoolean(), path + " 必须显示 toast");
            assertTrue(display.get("announce_to_chat").getAsBoolean(), path + " 必须播报");
            String expectedFrame = DblAdvancements.tierOf(id) == DblAdvancements.Tier.OUTER
                    ? "challenge" : "task";
            assertEquals(expectedFrame, display.get("frame").getAsString(), path + " 的 frame 与层次不符");
            assertTrue(display.getAsJsonObject("title").get("translate").getAsString()
                            .startsWith("advancement.dimblend_experience.dbl."),
                    path + " 的标题键必须在本模组命名空间下");
            assertTrue(display.getAsJsonObject("description").has("translate"), path + " 缺描述键");

            JsonObject criteria = json.getAsJsonObject("criteria");
            assertNotNull(criteria, path + " 缺 criteria");
            assertTrue(criteria.size() > 0, path + " 的 criteria 不能为空");
            for (Map.Entry<String, JsonElement> entry : criteria.entrySet()) {
                JsonObject criterion = entry.getValue().getAsJsonObject();
                assertTrue(criterion.has("trigger"), path + " 的判据 " + entry.getKey() + " 缺 trigger");
                assertTrue(criterion.get("trigger").getAsString().contains(":"),
                        path + " 的判据 " + entry.getKey() + " 不是命名空间 id");
            }
            assertCriteriaKeysResolvable(path, json, criteria);
            assertModConditionsMatchIcon(path, json, display);
        }
        // 唯一一个「图标是原版、判据引用可选模组」的成就：靠 consume_item 的食材触发。
        JsonObject tasty = readJson(RESOURCE_DIR + "/tasty_and_flammable.json");
        assertTrue(hasModLoadedCondition(tasty, "kaleidoscope_cookery"),
                "tasty_and_flammable 的判据引用 kaleidoscope_cookery 食物，必须挂 mod_loaded 条件");
        // 图标是原版、判据由可选模组授予的两项：缺模组时不能让树里留下一个永远点不亮的成就。
        assertTrue(hasModLoadedCondition(readJson(RESOURCE_DIR + "/shes_gorgeous.json"), "dimblend_carwash"),
                "shes_gorgeous 的判据由 dimblend_carwash 的事件授予，必须挂 mod_loaded 条件");
        assertTrue(hasModLoadedCondition(readJson(RESOURCE_DIR + "/bazooooka.json"), "kaleidoscope_tavern"),
                "bazooooka 的判据由 kaleidoscope_tavern 触发，必须挂 mod_loaded 条件");
    }

    @Test
    void tierPartitionCoversAllTwentySixChildrenExactlyOnce() {
        assertEquals(10, DblAdvancements.INNER.size(), "内环固定 10 项");
        assertEquals(16, DblAdvancements.OUTER.size(), "外环固定 16 项");
        assertEquals(26, DblAdvancements.ALL_CHILDREN.size(), "子项总数固定 26");
        assertEquals(26, DblAdvancements.INNER.size() + DblAdvancements.OUTER.size());

        Set<ResourceLocation> union = new LinkedHashSet<>();
        union.addAll(DblAdvancements.INNER);
        union.addAll(DblAdvancements.OUTER);
        assertEquals(26, union.size(), "两个环带之间不允许重复 id");
        assertEquals(DblAdvancements.ALL_CHILDREN, union);

        assertEquals(DblAdvancements.Tier.INNER, DblAdvancements.tierOf(DblAdvancements.PUSH_LOGISTICS_1));
        assertEquals(DblAdvancements.Tier.OUTER, DblAdvancements.tierOf(DblAdvancements.LIGHTSABER_COLLECTION));
        assertEquals(DblAdvancements.Tier.OUTER, DblAdvancements.tierOf(DblAdvancements.HOW_DID_I_GET_HERE));
        assertEquals(DblAdvancements.Tier.OUTER,
                DblAdvancements.tierOf(ResourceLocation.fromNamespaceAndPath("dimblend_experience", "dbl/not_registered")),
                "未登记的 id 默认按外环处理");

        assertTrue(DblAdvancements.isRoot(DblAdvancements.ROOT_ID));
        assertFalse(DblAdvancements.isRoot(DblAdvancements.PUSH_LOGISTICS_1));
        assertFalse(DblAdvancements.isRoot((ResourceLocation) null));
        assertFalse(DblAdvancements.isRoot((AdvancementNode) null));
        assertFalse(DblAdvancements.isInTab(null));
    }

    @Test
    void everyReferencedTranslationExistsInBothShippedLocalesWithExactChinese() throws IOException {
        Set<String> referenced = new TreeSet<>();
        referenced.addAll(translateKeysOf(readJson(RESOURCE_DIR + "/root.json")));
        for (ResourceLocation id : DblAdvancements.ALL_CHILDREN) {
            referenced.addAll(translateKeysOf(readJson(RESOURCE_DIR + "/" + fileNameOf(id) + ".json")));
        }

        JsonObject zh = readJson(LANG_ZH);
        JsonObject en = readJson(LANG_EN);
        assertEquals(EXPECTED_LANG_KEYS, referenced.size(), "27 份 JSON 引用的语言键数量固定");
        assertEquals(referenced, dblLanguageKeys(zh), "zh_cn 的 DBL 文案必须与 JSON 引用一一对应");
        assertEquals(referenced, dblLanguageKeys(en), "en_us 的 DBL 文案必须与 JSON 引用一一对应");

        Map<String, String> expectedZh = expectedChinese();
        assertEquals(EXPECTED_LANG_KEYS, expectedZh.size(), "expectedChinese 必须覆盖全部 54 个引用键");
        for (Map.Entry<String, String> entry : expectedZh.entrySet()) {
            assertTrue(zh.has(entry.getKey()), "zh_cn 缺 " + entry.getKey());
            assertEquals(entry.getValue(), zh.get(entry.getKey()).getAsString(), entry.getKey() + " 中文文案不一致");
        }
        for (String key : referenced) {
            String english = en.get(key).getAsString();
            assertFalse(english.isBlank(), "en_us 的 " + key + " 不能为空");
            assertFalse(containsCjk(english), "en_us 的 " + key + " 还残留中文：" + english);
        }
        assertEquals("DBL Exclusive", en.get("advancement.dimblend_experience.dbl.root.title").getAsString());
        assertEquals("Filter It?", en.get("advancement.dimblend_experience.dbl.filter_it.title").getAsString());
        assertFalse(en.has("advancement.dimblend_experience.dbl.different.title"),
                "removed 'different' achievements must not leave dangling English keys");
        assertFalse(en.has("advancement.dimblend_experience.dbl.different.desc"),
                "removed 'different' achievements must not leave dangling English keys");
    }

    private static Set<String> dblLanguageKeys(JsonObject lang) {
        Set<String> keys = new TreeSet<>();
        for (String key : lang.keySet()) {
            if (key.startsWith("advancement.dimblend_experience.dbl.")) {
                keys.add(key);
            }
        }
        return keys;
    }

    @Test
    void scatterLayoutKeepsRingsSeparatedAndVariesBySeed() {
        List<ResourceLocation> children = new ArrayList<>(DblAdvancements.ALL_CHILDREN);
        assertTrue(DblScatterLayout.maxRadius(DblAdvancements.Tier.INNER)
                        < DblScatterLayout.minRadius(DblAdvancements.Tier.OUTER),
                "两环带必须分离，外环向中心收拢但不侵入内环");

        for (DblAdvancements.Tier tier : DblAdvancements.Tier.values()) {
            long needed = children.stream().filter(id -> DblAdvancements.tierOf(id) == tier).count();
            assertTrue(DblScatterLayout.cellsFor(tier).size() >= needed,
                    tier + " 环带候选格不够：" + DblScatterLayout.cellsFor(tier).size() + " < " + needed);
        }

        Set<Map<ResourceLocation, DblScatterLayout.GridPos>> distinctLayouts = new HashSet<>();
        for (long seed = 0; seed < SEED_SAMPLES; seed++) {
            Map<ResourceLocation, DblScatterLayout.GridPos> layout = DblScatterLayout.computeLayout(children, seed);
            String label = "seed=" + seed;

            assertEquals(26, layout.size(), label + " 必须给 26 个子项都分配到格子");
            assertEquals(new HashSet<>(children), new HashSet<>(layout.keySet()), label + " 丢 id 或多 id");

            Set<DblScatterLayout.GridPos> occupied = new HashSet<>();
            for (Map.Entry<ResourceLocation, DblScatterLayout.GridPos> entry : layout.entrySet()) {
                DblScatterLayout.GridPos pos = entry.getValue();
                assertTrue(occupied.add(pos), label + " 位置重复：" + pos + " (" + entry.getKey() + ")");
                assertFalse(pos.x() == 0 && pos.y() == 0, label + " 不能占用中心 (0,0)");
                DblAdvancements.Tier tier = DblAdvancements.tierOf(entry.getKey());
                assertTrue(DblScatterLayout.inBand(tier, pos),
                        label + " " + entry.getKey() + " 落在 " + tier + " 环带之外：" + pos
                                + " r=" + DblScatterLayout.radius(pos));
                assertTrue(DblScatterLayout.radius(pos) >= DblScatterLayout.minRadius(tier),
                        label + " " + entry.getKey() + " 半径过小");
                assertTrue(DblScatterLayout.radius(pos) <= DblScatterLayout.maxRadius(tier),
                        label + " " + entry.getKey() + " 半径过大");
            }

            assertEquals(layout, DblScatterLayout.computeLayout(children, seed),
                    label + " 同一个 seed 必须给出同一份布局");
            distinctLayouts.add(layout);
        }
        assertTrue(distinctLayouts.size() > 1, "不同 seed 必须产生不同布局（每次开界面都换）");
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private static void assertCriteriaKeysResolvable(String path, JsonObject json, JsonObject criteria) {
        if (!json.has("requirements")) {
            return;
        }
        for (JsonElement group : json.getAsJsonArray("requirements")) {
            for (JsonElement requirement : group.getAsJsonArray()) {
                String key = requirement.getAsString();
                assertTrue(criteria.has(key), path + " 的 requirements 引用了不存在的判据 " + key);
            }
        }
    }

    private static void assertModConditionsMatchIcon(String path, JsonObject json, JsonObject display) {
        String icon = display.getAsJsonObject("icon").get("id").getAsString();
        int colon = icon.indexOf(':');
        assertTrue(colon > 0, path + " 的 icon 不是命名空间 id");
        String namespace = icon.substring(0, colon).toLowerCase(Locale.ROOT);
        if (namespace.equals(DblAdvancements.MOD_ID)) {
            assertFalse(json.has("neoforge:conditions"),
                    path + " 的图标来自本模组，不该挂 mod_loaded 条件");
        } else if (!namespace.equals("minecraft")) {
            assertTrue(OPTIONAL_ICON_MODS.contains(namespace),
                    path + " 出现未登记的可选模组命名空间 " + namespace);
            assertTrue(hasModLoadedCondition(json, namespace),
                    path + " 的图标来自 " + namespace + "，必须挂 neoforge:mod_loaded 条件");
        }
        if (json.has("neoforge:conditions")) {
            for (JsonElement element : json.getAsJsonArray("neoforge:conditions")) {
                JsonObject condition = element.getAsJsonObject();
                assertEquals("neoforge:mod_loaded", condition.get("type").getAsString(),
                        path + " 只允许 mod_loaded 条件");
                String modId = condition.get("modid").getAsString();
                assertTrue(OPTIONAL_ICON_MODS.contains(modId) || ALLOWED_CONDITION_MODS.contains(modId),
                        path + " 挂了未登记模组的条件 " + modId);
            }
        }
    }

    private static boolean hasModLoadedCondition(JsonObject json, String modId) {
        if (!json.has("neoforge:conditions")) {
            return false;
        }
        for (JsonElement element : json.getAsJsonArray("neoforge:conditions")) {
            JsonObject condition = element.getAsJsonObject();
            if ("neoforge:mod_loaded".equals(condition.get("type").getAsString())
                    && modId.equals(condition.get("modid").getAsString())) {
                return true;
            }
        }
        return false;
    }

    private static Set<String> translateKeysOf(JsonElement element) {
        Set<String> keys = new TreeSet<>();
        collectTranslateKeys(element, keys);
        return keys;
    }

    private static void collectTranslateKeys(JsonElement element, Set<String> keys) {
        if (element.isJsonObject()) {
            JsonObject object = element.getAsJsonObject();
            JsonElement translate = object.get("translate");
            if (translate != null && translate.isJsonPrimitive()) {
                keys.add(translate.getAsString());
            }
            for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
                collectTranslateKeys(entry.getValue(), keys);
            }
        } else if (element.isJsonArray()) {
            for (JsonElement child : element.getAsJsonArray()) {
                collectTranslateKeys(child, keys);
            }
        }
    }

    private static boolean containsCjk(String text) {
        return text.codePoints().anyMatch(cp -> (cp >= 0x4E00 && cp <= 0x9FFF) || (cp >= 0x3000 && cp <= 0x303F)
                || (cp >= 0xFF00 && cp <= 0xFFEF));
    }

    private static String fileNameOf(ResourceLocation id) {
        String path = id.getPath();
        String prefix = DblAdvancements.DBL_PATH + "/";
        return path.startsWith(prefix) ? path.substring(prefix.length()) : path;
    }

    private static Path advancementDir() {
        Path moduleRoot = Path.of("").toAbsolutePath();
        Path direct = moduleRoot.resolve("src/main/resources/" + RESOURCE_DIR);
        if (Files.isDirectory(direct)) {
            return direct;
        }
        Path nested = moduleRoot.resolve("dimblend-experience").resolve("src/main/resources/" + RESOURCE_DIR);
        assertTrue(Files.isDirectory(nested), "定位不到成就目录，起点：" + moduleRoot);
        return nested;
    }

    private static JsonObject readJson(String resourcePath) throws IOException {
        try (InputStream stream = DblAdvancementDataAndScatterTest.class.getClassLoader()
                .getResourceAsStream(resourcePath)) {
            assertNotNull(stream, "classpath 上找不到 " + resourcePath);
            try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                return JsonParser.parseReader(reader).getAsJsonObject();
            }
        }
    }

    private static Map<String, String> expectedChinese() {
        return Map.ofEntries(
                Map.entry("advancement.dimblend_experience.dbl.root.title", "DBL 专属成就"),
                Map.entry("advancement.dimblend_experience.dbl.root.desc", "这里记着 DBL 的各种奇怪操作"),
                Map.entry("advancement.dimblend_experience.dbl.push_logistics_1.title", "初探推式物流"),
                Map.entry("advancement.dimblend_experience.dbl.push_logistics_1.desc", "解锁炸服潜力"),
                Map.entry("advancement.dimblend_experience.dbl.push_logistics_2.title", "再探推式物流"),
                Map.entry("advancement.dimblend_experience.dbl.push_logistics_2.desc", "倾家荡产就在一瞬间"),
                Map.entry("advancement.dimblend_experience.dbl.train_ender_chest.title", "列车 安德 切斯特"),
                Map.entry("advancement.dimblend_experience.dbl.train_ender_chest.desc", "因为弹射板还是不太可靠 所以我们有了这个"),
                Map.entry("advancement.dimblend_experience.dbl.train_and_fluids.title", "列车与流体"),
                Map.entry("advancement.dimblend_experience.dbl.train_and_fluids.desc", "因为加压了 所以小心编辑"),
                Map.entry("advancement.dimblend_experience.dbl.can_i.title", "我能吗？"),
                Map.entry("advancement.dimblend_experience.dbl.can_i.desc", "我一直想做一次这个！"),
                Map.entry("advancement.dimblend_experience.dbl.crispy_no_taste.title", "咔嘣脆 没滋味"),
                Map.entry("advancement.dimblend_experience.dbl.crispy_no_taste.desc", "一切都是为了禁掉无限水"),
                Map.entry("advancement.dimblend_experience.dbl.three_in_one.title", "三合一"),
                Map.entry("advancement.dimblend_experience.dbl.three_in_one.desc", "省地儿"),
                Map.entry("advancement.dimblend_experience.dbl.atlas_creation.title", "来自阿特拉斯的造物"),
                Map.entry("advancement.dimblend_experience.dbl.atlas_creation.desc", "能质转换"),
                Map.entry("advancement.dimblend_experience.dbl.regional_special.title", "区域特调"),
                Map.entry("advancement.dimblend_experience.dbl.regional_special.desc", "至新的区域和未知的未来（一次一杯）叮—"),
                Map.entry("advancement.dimblend_experience.dbl.filter_it.title", "过滤一下？"),
                Map.entry("advancement.dimblend_experience.dbl.filter_it.desc", "JEI 搜索 \"滤芯\""),
                Map.entry("advancement.dimblend_experience.dbl.back_to_the_future.title", "回到未来"),
                Map.entry("advancement.dimblend_experience.dbl.back_to_the_future.desc", "当这宝贝达到88英里每小时……"),
                Map.entry("advancement.dimblend_experience.dbl.nope_water.title", "nope"),
                Map.entry("advancement.dimblend_experience.dbl.nope_water.desc", "不好意思 没有无限水"),
                Map.entry("advancement.dimblend_experience.dbl.nope_cobble.title", "nope"),
                Map.entry("advancement.dimblend_experience.dbl.nope_cobble.desc", "不好意思 没有圆石生万物"),
                Map.entry("advancement.dimblend_experience.dbl.choooooooo.title", "Choooooooo"),
                Map.entry("advancement.dimblend_experience.dbl.choooooooo.desc", "用你们人类旧社会流行的说法 \"Choo Choo Mother F**ker !\""),
                Map.entry("advancement.dimblend_experience.dbl.bazooooka.title", "Bazooooka！"),
                Map.entry("advancement.dimblend_experience.dbl.bazooooka.desc", "啾————啪！"),
                Map.entry("advancement.dimblend_experience.dbl.tasty_and_flammable.title", "美味又易燃"),
                Map.entry("advancement.dimblend_experience.dbl.tasty_and_flammable.desc", "你是怎么发现易燃的呢？"),
                Map.entry("advancement.dimblend_experience.dbl.shes_gorgeous.title", "哦 她真漂亮"),
                Map.entry("advancement.dimblend_experience.dbl.shes_gorgeous.desc", "我(的车)爱洗澡皮肤(底盘)好好～"),
                Map.entry("advancement.dimblend_experience.dbl.drink_driving.title", "喝车不开酒 开酒不喝车"),
                Map.entry("advancement.dimblend_experience.dbl.drink_driving.desc", "酒在我肚子里面我不在车子里面！"),
                Map.entry("advancement.dimblend_experience.dbl.portable.title", "便携"),
                Map.entry("advancement.dimblend_experience.dbl.portable.desc", "都说了是便携了"),
                Map.entry("advancement.dimblend_experience.dbl.overpressure.title", "过压！"),
                Map.entry("advancement.dimblend_experience.dbl.overpressure.desc", "锟斤拷！锟斤拷！"),
                Map.entry("advancement.dimblend_experience.dbl.boom_boom_boom.title", "砰！砰！砰！"),
                Map.entry("advancement.dimblend_experience.dbl.boom_boom_boom.desc", "啪！"),
                Map.entry("advancement.dimblend_experience.dbl.my_ears.title", "啊 我的耳朵！"),
                Map.entry("advancement.dimblend_experience.dbl.my_ears.desc", "zzzzzzzzzzzzzzzz"),
                Map.entry("advancement.dimblend_experience.dbl.lightsaber_collection.title", "你的光剑也将成为我的绝好收藏之一"),
                Map.entry("advancement.dimblend_experience.dbl.lightsaber_collection.desc", "我已在杜库伯爵之下学习了你们所有的绝地剑术"),
                Map.entry("advancement.dimblend_experience.dbl.dont_touch_my_car.title", "别动我的车！"),
                Map.entry("advancement.dimblend_experience.dbl.dont_touch_my_car.desc", "不! 不要岩浆!"),
                Map.entry("advancement.dimblend_experience.dbl.not_cool_man.title", "你该冷静一下了"),
                Map.entry("advancement.dimblend_experience.dbl.not_cool_man.desc", "Not cool, man"),
                Map.entry("advancement.dimblend_experience.dbl.how_did_i_get_here.title", "我怎么到这儿的？"),
                Map.entry("advancement.dimblend_experience.dbl.how_did_i_get_here.desc", "我怎么回去？")
        );
    }
}
