package dimblend.experience.advancement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dimblend.experience.advancement.guide.GuideAdvancementData;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

class GuideAdvancementDataTest {
    private static final String DATA_DIR = "data/dimblend_experience/advancement/guide";
    private static final String LANG_DIR = "assets/dimblend_experience/lang";
    private static final String NS = "dimblend_experience:";

    @Test
    void all188AdvancementsExistAndCatalogMatchesFiles() throws IOException {
        Path root = dataDir();
        List<Path> files;
        try (Stream<Path> walk = Files.walk(root)) {
            files = walk.filter(p -> p.toString().endsWith(".json")).toList();
        }
        assertEquals(209, files.size(), "204 cards + 5 roots");
        int roots = 0;
        int cards = 0;
        for (Path file : files) {
            String rel = root.relativize(file).toString().replace('\\', '/');
            String path = "guide/" + rel.substring(0, rel.length() - ".json".length());
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath("dimblend_experience", path);
            JsonObject json = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            JsonObject display = json.getAsJsonObject("display");
            assertNotNull(display, path + " missing display");
            assertTrue(display.has("icon") && display.getAsJsonObject("icon").has("id"), path + " missing icon");
            if (rel.endsWith("/root.json") || rel.equals("root.json")) {
                roots++;
                assertTrue(GuideAdvancementData.TAB_ROOTS.contains(id), "unknown root " + id);
                assertTrue(display.get("hidden").getAsBoolean(), path + " root must be hidden");
                assertFalse(display.get("show_toast").getAsBoolean(), path + " root toast false");
                assertFalse(display.get("announce_to_chat").getAsBoolean(), path + " root announce false");
            } else {
                cards++;
                assertTrue(GuideAdvancementData.CARDS.containsKey(id), "card missing in catalog: " + id);
                boolean expectHidden = GuideAdvancementData.HIDDEN_UNTIL_DONE_CARDS.contains(id);
                assertEquals(expectHidden, display.get("hidden").getAsBoolean(), path + " card hidden mismatch");
                assertTrue(display.get("show_toast").getAsBoolean(), path + " card toast true");
                assertFalse(display.get("announce_to_chat").getAsBoolean(), path + " card announce false");
                GuideAdvancementData.Card card = GuideAdvancementData.CARDS.get(id);
                String expectedParent = expectedTreeParent(card);
                assertNotNull(expectedParent, "no tree parent resolvable for " + id);
                assertEquals(expectedParent, json.get("parent").getAsString(), path + " tree parent");
                JsonObject criteria = json.getAsJsonObject("criteria");
                assertNotNull(criteria, path + " missing criteria");
                assertFalse(criteria.size() == 0, path + " empty criteria");
            }
        }
        assertEquals(5, roots);
        assertEquals(204, cards);
        assertEquals(204, GuideAdvancementData.CARD_COUNT);
        assertEquals(204, GuideAdvancementData.CARDS.size());
        assertEquals(5, GuideAdvancementData.TAB_ROOTS.size());
    }

    /**
     * Strict tree-parent contract (Excel topology): col 0 hangs off the tab root; a card with a
     * left neighbour (nearest one in the same row) hangs off that neighbour; a card without any
     * left neighbour hangs off the top card (col 0) directly above it: the 5 regions second-row
     * starts go to their dimension {@code *_root}, and {@code train/train_ender_chest} goes to
     * {@code train/train_bed} (row 3 col 0 was vacated when Excel (5) moved
     * {@code storage_capacity_check} down to row 4). Every chain is acyclic, stays in its own
     * tab and reaches {@code guide/<tab>/root}.
     */
    @Test
    void everyCardFollowsTheExcelTreeParentContract() {
        Map<String, GuideAdvancementData.Card> byPosition = new HashMap<>();
        for (GuideAdvancementData.Card card : GuideAdvancementData.CARDS.values()) {
            String key = card.tab() + ":" + card.rowGroup() + ":" + card.colIndex();
            assertTrue(byPosition.put(key, card) == null, "duplicate grid position " + key);
        }
        Map<ResourceLocation, String> parents = new HashMap<>();
        int secondRowStarts = 0;
        for (GuideAdvancementData.Card card : GuideAdvancementData.CARDS.values()) {
            String parent = expectedTreeParent(card);
            assertNotNull(parent, "unresolvable parent for " + card.id());
            parents.put(card.id(), parent);

            // No card may escape its own tab.
            String tabRoot = NS + "guide/" + card.tab() + "/root";
            assertTrue(parent.equals(tabRoot) || parent.startsWith(NS + "guide/" + card.tab() + "/"),
                    "card " + card.id() + " leaks out of tab " + card.tab() + " via " + parent);
            assertTrue(GuideAdvancementData.TAB_ROOTS.contains(ResourceLocation.parse(parent))
                            || GuideAdvancementData.CARDS.containsKey(ResourceLocation.parse(parent)),
                    "parent does not exist: " + parent);

            boolean hasLeftNeighbour = false;
            for (int col = card.colIndex() - 1; col >= 0; col--) {
                if (byPosition.containsKey(card.tab() + ":" + card.rowGroup() + ":" + col)) {
                    hasLeftNeighbour = true;
                    break;
                }
            }
            if (card.colIndex() == 0) {
                assertEquals(tabRoot, parent, "col 0 must hang off the tab root: " + card.id());
            } else if (!hasLeftNeighbour) {
                secondRowStarts++;
                GuideAdvancementData.Card above = byPosition.get(card.tab() + ":" + (card.rowGroup() - 1) + ":0");
                assertNotNull(above, "second-row start without row head above: " + card.id());
                String aboveId = above.id().toString();
                assertTrue(above.lane() != null || aboveId.equals(NS + "guide/train/train_bed"),
                        "second-row start parent must be the dimension root or train_bed above: " + aboveId);
                assertEquals(aboveId, parent, "second-row start parent: " + card.id());
            }
        }
        // 5 regions branches (surface_wood, underground_spring, nether_blaze, twilight_coin,
        // starlight_alloy_kiln) + train_ender_chest after storage_capacity_check moved to row 4.
        assertEquals(6, secondRowStarts, "exactly 6 second-row starts (5 regions branches + train_ender_chest)");

        // Every card's chain reaches its tab root without cycles.
        for (ResourceLocation id : GuideAdvancementData.CARDS.keySet()) {
            GuideAdvancementData.Card card = GuideAdvancementData.CARDS.get(id);
            String tabRoot = NS + "guide/" + card.tab() + "/root";
            String cursor = id.toString();
            Set<String> seen = new HashSet<>();
            int steps = 0;
            while (!cursor.equals(tabRoot)) {
                assertTrue(seen.add(cursor), "parent cycle at " + cursor);
                assertTrue(steps++ <= GuideAdvancementData.CARDS.size(), "parent chain too deep at " + id);
                cursor = parents.get(ResourceLocation.parse(cursor));
                assertNotNull(cursor, "broken parent chain at " + id);
            }
        }
    }

    private static String expectedTreeParent(GuideAdvancementData.Card card) {
        if (card.colIndex() == 0) {
            return NS + "guide/" + card.tab() + "/root";
        }
        for (int col = card.colIndex() - 1; col >= 0; col--) {
            GuideAdvancementData.Card left = cardAt(card.tab(), card.rowGroup(), col);
            if (left != null) {
                return left.id().toString();
            }
        }
        // No left neighbour at all: hang off the top card (rowGroup - 1, colIndex 0) above.
        GuideAdvancementData.Card above = cardAt(card.tab(), card.rowGroup() - 1, 0);
        if (above != null && (above.lane() != null || above.id().toString().equals(NS + "guide/train/train_bed"))) {
            return above.id().toString();
        }
        return null;
    }

    private static GuideAdvancementData.Card cardAt(String tab, int rowGroup, int colIndex) {
        for (GuideAdvancementData.Card card : GuideAdvancementData.CARDS.values()) {
            if (card.tab().equals(tab) && card.rowGroup() == rowGroup && card.colIndex() == colIndex) {
                return card;
            }
        }
        return null;
    }

    @Test
    void allLangKeysExistInThreeLanguagesAndEnglishHasNoCjk() throws IOException {
        Map<String, String> zhCn = readLang("zh_cn");
        Map<String, String> zhTw = readLang("zh_tw");
        Map<String, String> enUs = readLang("en_us");
        int keys = 0;
        for (ResourceLocation id : GuideAdvancementData.CARDS.keySet()) {
            String path = id.getPath();
            String keyBase = "advancement.dimblend_experience." + path.replace('/', '.');
            for (String suffix : List.of(".title", ".desc")) {
                String key = keyBase + suffix;
                keys++;
                assertPresent(zhCn, key);
                assertPresent(zhTw, key);
                assertPresent(enUs, key);
                assertFalse(containsCjk(enUs.get(key)), "English contains CJK: " + key + " = " + enUs.get(key));
            }
        }
        for (ResourceLocation root : GuideAdvancementData.TAB_ROOTS) {
            String keyBase = "advancement.dimblend_experience." + root.getPath().replace('/', '.');
            for (String suffix : List.of(".title", ".desc")) {
                String key = keyBase + suffix;
                keys++;
                assertPresent(zhCn, key);
                assertPresent(zhTw, key);
                assertPresent(enUs, key);
                assertFalse(containsCjk(enUs.get(key)), "English contains CJK: " + key);
            }
        }
        assertEquals(418, keys, "209 advancements * 2 keys");
    }

    @Test
    void gridCoordinatesAreUniqueAndMatchCatalog() {
        Map<String, Set<String>> usedPerTab = new HashMap<>();
        for (GuideAdvancementData.Card card : GuideAdvancementData.CARDS.values()) {
            GuideAdvancementData.GridPos pos = GuideAdvancementData.GRID.get(card.id());
            assertNotNull(pos, "missing grid pos for " + card.id());
            assertEquals(card.colIndex() * GuideAdvancementData.GRID_X_STEP, pos.x(), 0.0001f);
            assertEquals(card.rowGroup() * GuideAdvancementData.GRID_Y_STEP, pos.y(), 0.0001f);
            assertTrue(card.colIndex() >= 0 && card.rowGroup() >= 0);
            String key = card.rowGroup() + ":" + card.colIndex();
            assertTrue(usedPerTab.computeIfAbsent(card.tab(), k -> new HashSet<>()).add(key),
                    "layout overlap in " + card.tab() + " at " + key + " (" + card.id() + ")");
        }
        assertEquals(204, GuideAdvancementData.GRID.size());
    }

    @Test
    void trainRowsFollowExcel5Layout() {
        assertCard("guide/train/train_bed", "train", 2, 0, null);
        assertCard("guide/train/train_ender_chest", "train", 3, 1, null);
        assertCard("guide/train/train_pressured_tube", "train", 3, 2, null);
        assertCard("guide/train/train_electric_link", "train", 3, 3, null);
        assertCard("guide/train/train_thermal", "train", 3, 4, null);
        assertCard("guide/train/traction_efficiency", "train", 1, 5, null);
        assertCard("guide/train/camo_slab", "train", 1, 6, null);
        assertCard("guide/train/vehicle_armor", "train", 1, 7, null);
        assertCard("guide/train/storage_capacity_check", "train", 4, 0, null);
        assertCard("guide/train/push_logistics", "train", 4, 1, null);
        assertCard("guide/train/advanced_push_logistics", "train", 4, 2, null);
        assertCard("guide/train/recipe_filter", "train", 4, 3, null);
        assertCard("guide/train/return_train", "train", 5, 0, null);
        assertCard("guide/train/safe_return_train", "train", 5, 1, null);
        assertCard("guide/train/fall_off_train", "train", 5, 2, null);
        assertCard("guide/train/always_loaded", "train", 6, 0, null);
    }

    @Test
    void excel5NewCardsSitAtTheirExcelCoordinates() {
        // survival
        assertCard("guide/survival/hunting", "survival", 0, 3, null);
        assertCard("guide/survival/fishing", "survival", 0, 4, null);
        assertCard("guide/survival/travel_limit", "survival", 6, 0, null);
        assertCard("guide/survival/melee", "survival", 7, 0, null);
        assertCard("guide/survival/bow_and_crossbow", "survival", 7, 1, null);
        assertCard("guide/survival/firearm", "survival", 7, 2, null);
        assertCard("guide/survival/lightsaber", "survival", 7, 3, null);
        // regions
        assertCard("guide/regions/starlight_crate", "regions", 10, 3, "starlight");
        // train
        assertCard("guide/train/train_searchlight", "train", 2, 3, null);
        assertCard("guide/train/blaze_copilot", "train", 2, 4, null);
        // power (Guide 8 shifted player to row 7, rocket_power to row 6 col 0, and removed airflow_propulsion)
        assertCard("guide/power/player", "power", 7, 0, null);
        // threats
        assertCard("guide/threats/mineral_barren", "threats", 0, 3, "surface");
        assertCard("guide/threats/nether_lava_unpredictable", "threats", 2, 3, "nether");
        // Excel (5) moved cards
        assertCard("guide/survival/food_list", "survival", 6, 1, null);
        assertCard("guide/survival/regional_cocktail", "survival", 6, 2, null);
        assertCard("guide/survival/safe_totem", "survival", 6, 3, null);
        // Excel (5) kept cards that pin the pre-existing coordinates.
        assertCard("guide/survival/carry_animals", "survival", 3, 3, null);
        assertFalse(GuideAdvancementData.CARDS.containsKey(ResourceLocation.fromNamespaceAndPath(
                "dimblend_experience", "guide/power/airflow_propulsion")));
        assertCard("guide/power/rocket_power", "power", 6, 0, null);
        assertCard("guide/threats/end_ender_brake", "threats", 7, 4, "end");
        // Excel (5) removed card: threats (5,2) starlight_lava_factory is gone from the catalog.
        assertFalse(GuideAdvancementData.CARDS.containsKey(ResourceLocation.fromNamespaceAndPath(
                "dimblend_experience", "guide/threats/starlight_lava_factory")));
    }

    @Test
    void excel6NewCardsSitAtTheirExcelCoordinates() {
        // 生存「制冰」：饮用水储存（1,6）右侧。
        assertCard("guide/survival/ice_making", "survival", 1, 7, null);
        // 列车「车辆装甲」：用砖块装饰车架（1,6）右侧。
        assertCard("guide/train/vehicle_armor", "train", 1, 7, null);
        // 列车「配方摘抄」：高级推式物流（4,2）右侧。
        assertCard("guide/train/recipe_filter", "train", 4, 3, null);
    }

    @Test
    void guide7NewCardsSitAtTheirExcelCoordinates() {
        // 生存：机械师之剑（7,3 光剑）右侧；二段跳（8,0）与落地喷射（8,1）。
        assertCard("guide/survival/other_mod_weapons", "survival", 7, 4, null);
        assertCard("guide/survival/double_jump", "survival", 8, 0, null);
        assertCard("guide/survival/fall_jet", "survival", 8, 1, null);
        // 区域：暮色考察装备（8,2 魔法地图）右侧；晶生催化器（10,3 星辉板条箱）右侧。
        assertCard("guide/regions/twilight_expedition_gear", "regions", 8, 3, "twilight");
        assertCard("guide/regions/starlight_crystalborn_catalyst", "regions", 10, 4, "starlight");
        // 列车：实体不友好（6,0 始终加载）右侧。
        assertCard("guide/train/entity_unfriendly", "train", 6, 1, null);
        // 威胁：保持安静II（6,1 深暗感测体）右侧，深暗守卫者（6,2 → 6,3）右移让位。
        assertCard("guide/threats/keep_quiet_ii", "threats", 6, 2, "deeperdarker");
        assertCard("guide/threats/deeper_warden", "threats", 6, 3, "deeperdarker");
        // 威胁「深暗」行组员：感测体 / 保持安静II / 守卫者 / 奖励车厢？（Guide 8 新增）。
        List<ResourceLocation> deeperMembers = GuideAdvancementData.THREAT_ROLLUP.get(
                ResourceLocation.fromNamespaceAndPath("dimblend_experience", "guide/threats/deeper_threat"));
        assertEquals(List.of(
                ResourceLocation.fromNamespaceAndPath("dimblend_experience", "guide/threats/deeper_sensor"),
                ResourceLocation.fromNamespaceAndPath("dimblend_experience", "guide/threats/keep_quiet_ii"),
                ResourceLocation.fromNamespaceAndPath("dimblend_experience", "guide/threats/deeper_warden"),
                ResourceLocation.fromNamespaceAndPath("dimblend_experience", "guide/threats/deeper_reward_wagon_trap")),
                deeperMembers);
    }

    @Test
    void guide8UpdatesAndNewCardsSitAtTheirExcelCoordinates() {
        // 生存新增：裁缝台 (4,8)、附魔拆解 (7,5)
        assertCard("guide/survival/sewing_table", "survival", 4, 8, null);
        assertCard("guide/survival/disenchanting", "survival", 7, 5, null);
        // 动力第 2 排新增：加速 (2,3)、安静 (2,4)
        assertCard("guide/power/turbocharger", "power", 2, 3, null);
        assertCard("guide/power/silencer", "power", 2, 4, null);
        // 动力第 3 排：原油探测器 (3,0) -> 抽油机 (3,1) -> 生物燃料 (3,2)
        assertCard("guide/power/oil_scanner", "power", 3, 0, null);
        assertCard("guide/power/pumpjack", "power", 3, 1, null);
        assertCard("guide/power/biofuel", "power", 3, 2, null);
        // 动力第 4 排：删除原交流发电机后，电动马达 (4,0) 与蓄电池 (4,1) 左移补位
        assertCard("guide/power/electric_motor", "power", 4, 0, null);
        assertCard("guide/power/accumulator", "power", 4, 1, null);
        // 动力第 5 排：交流发电机 (5,0) -> 动能回收 (5,1) -> 燃料电池 (5,2) -> 光伏发电 (5,3) -> 同位素发电 (5,4)
        assertCard("guide/power/alternator", "power", 5, 0, null);
        assertCard("guide/power/kinetic_recovery", "power", 5, 1, null);
        assertCard("guide/power/fuel_cell", "power", 5, 2, null);
        assertCard("guide/power/solar_panel", "power", 5, 3, null);
        assertCard("guide/power/isotope_generator", "power", 5, 4, null);
        // 动力第 6–7 排：删除气流推进，火箭动力 (6,0) 左移补位，玩家 (7,0)
        assertFalse(GuideAdvancementData.CARDS.containsKey(ResourceLocation.fromNamespaceAndPath(
                "dimblend_experience", "guide/power/airflow_propulsion")));
        assertCard("guide/power/rocket_power", "power", 6, 0, null);
        assertCard("guide/power/player", "power", 7, 0, null);
        // 威胁：星光不稳定的温度补位 (5,2)；深暗保持安静换引擎消音器图标；新增奖励车厢？ (6,4)
        assertCard("guide/threats/starlight_temperature", "threats", 5, 2, "starlight");
        assertEquals("createdieselgenerators:engine_silencer", GuideAdvancementData.CARDS.get(
                ResourceLocation.fromNamespaceAndPath("dimblend_experience", "guide/threats/deeper_sensor")).icon());
        assertCard("guide/threats/deeper_reward_wagon_trap", "threats", 6, 4, "deeperdarker");
    }

    private static void assertCard(String path, String tab, int row, int col, String lane) {
        GuideAdvancementData.Card card = GuideAdvancementData.CARDS.get(
                ResourceLocation.fromNamespaceAndPath("dimblend_experience", path));
        assertNotNull(card, "missing card " + path);
        assertEquals(tab, card.tab(), path + " tab");
        assertEquals(row, card.rowGroup(), path + " rowGroup");
        assertEquals(col, card.colIndex(), path + " colIndex");
        assertEquals(lane, card.lane(), path + " lane");
    }

    @Test
    void threatsRollupCoversAllNineRowsAnd25Members() {
        Map<ResourceLocation, List<ResourceLocation>> rollup = GuideAdvancementData.THREAT_ROLLUP;
        assertEquals(9, rollup.size(), "9 个威胁行组长");
        List<ResourceLocation> allMembers = new ArrayList<>();
        for (Map.Entry<ResourceLocation, List<ResourceLocation>> entry : rollup.entrySet()) {
            GuideAdvancementData.Card header = GuideAdvancementData.CARDS.get(entry.getKey());
            assertNotNull(header, "header missing: " + entry.getKey());
            assertEquals("threats", header.tab());
            assertEquals(0, header.colIndex(), "row header must be col 0");
            assertFalse(entry.getValue().isEmpty(), "row header must have members");
            for (ResourceLocation member : entry.getValue()) {
                GuideAdvancementData.Card card = GuideAdvancementData.CARDS.get(member);
                assertNotNull(card, "member missing: " + member);
                assertEquals(header.rowGroup(), card.rowGroup(), "member must be in same Excel row group");
                assertTrue(card.colIndex() > 0);
                assertFalse(allMembers.contains(member), "member in two rows: " + member);
                allMembers.add(member);
            }
        }
        assertEquals(27, allMembers.size(), "27 张威胁组员卡");
        assertEquals(27, GuideAdvancementData.THREAT_MEMBER_COUNT);
        assertTrue(rollup.get(ResourceLocation.fromNamespaceAndPath("dimblend_experience", "guide/threats/end_threat"))
                        .contains(ResourceLocation.fromNamespaceAndPath("dimblend_experience",
                                "guide/threats/end_ender_brake")),
                "end_threat row must include end_ender_brake");
        assertTrue(rollup.get(ResourceLocation.fromNamespaceAndPath("dimblend_experience", "guide/threats/surface_threat"))
                        .contains(ResourceLocation.fromNamespaceAndPath("dimblend_experience",
                                "guide/threats/mineral_barren")),
                "surface_threat row must include mineral_barren");
        assertTrue(rollup.get(ResourceLocation.fromNamespaceAndPath("dimblend_experience", "guide/threats/nether_threat"))
                        .contains(ResourceLocation.fromNamespaceAndPath("dimblend_experience",
                                "guide/threats/nether_lava_unpredictable")),
                "nether_threat row must include nether_lava_unpredictable");
        assertFalse(rollup.get(ResourceLocation.fromNamespaceAndPath("dimblend_experience",
                        "guide/threats/starlight_threat")).contains(ResourceLocation.fromNamespaceAndPath(
                                "dimblend_experience", "guide/threats/starlight_lava_factory")),
                "starlight_threat row must no longer list the deleted starlight_lava_factory");
        Set<ResourceLocation> threatCards = new HashSet<>();
        for (GuideAdvancementData.Card c : GuideAdvancementData.CARDS.values()) {
            if (c.tab().equals("threats")) {
                threatCards.add(c.id());
            }
        }
        assertEquals(36, threatCards.size());
        threatCards.removeAll(rollup.keySet());
        assertEquals(new HashSet<>(allMembers), threatCards, "除 9 个组长外全是组员");
    }

    private static void assertPresent(Map<String, String> lang, String key) {
        assertTrue(lang.containsKey(key), "missing lang key: " + key);
        assertFalse(lang.get(key).isBlank(), "blank lang value: " + key);
    }

    private static Map<String, String> readLang(String lang) throws IOException {
        Path file = moduleRoot().resolve("src/main/resources/" + LANG_DIR + "/" + lang + ".json");
        assertTrue(Files.isRegularFile(file), "missing lang file " + file);
        JsonObject obj = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
        Map<String, String> out = new HashMap<>();
        for (String key : obj.keySet()) {
            out.put(key, obj.get(key).getAsString());
        }
        return out;
    }

    private static Path dataDir() {
        Path root = moduleRoot().resolve("src/main/resources/" + DATA_DIR);
        assertTrue(Files.isDirectory(root), "定位不到指南成就目录: " + root);
        return root;
    }

    private static Path moduleRoot() {
        Path cwd = Path.of("").toAbsolutePath();
        if (Files.isDirectory(cwd.resolve("src/main/resources"))) {
            return cwd;
        }
        Path nested = cwd.resolve("dimblend-experience");
        assertTrue(Files.isDirectory(nested.resolve("src/main/resources")), "定位不到模块根: " + cwd);
        return nested;
    }

    private static boolean containsCjk(String text) {
        return text.codePoints().anyMatch(cp -> (cp >= 0x4E00 && cp <= 0x9FFF)
                || (cp >= 0x3000 && cp <= 0x303F) || (cp >= 0xFF00 && cp <= 0xFFEF));
    }
}