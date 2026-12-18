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
    void all169AdvancementsExistAndCatalogMatchesFiles() throws IOException {
        Path root = dataDir();
        List<Path> files;
        try (Stream<Path> walk = Files.walk(root)) {
            files = walk.filter(p -> p.toString().endsWith(".json")).toList();
        }
        assertEquals(169, files.size(), "164 cards + 5 roots");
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
                assertFalse(display.get("hidden").getAsBoolean(), path + " card hidden must be false");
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
        assertEquals(164, cards);
        assertEquals(164, GuideAdvancementData.CARD_COUNT);
        assertEquals(164, GuideAdvancementData.CARDS.size());
        assertEquals(5, GuideAdvancementData.TAB_ROOTS.size());
    }

    /**
     * Strict tree-parent contract (Excel topology): col 0 hangs off the tab root; a card with a
     * left neighbour hangs off that neighbour; the 5 regions second-row starts (no left neighbour)
     * hang off the dimension {@code *_root} directly above them. Every chain is acyclic, stays in
     * its own tab and reaches {@code guide/<tab>/root}.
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

            if (card.colIndex() == 0) {
                assertEquals(tabRoot, parent, "col 0 must hang off the tab root: " + card.id());
            } else if (!byPosition.containsKey(card.tab() + ":" + card.rowGroup() + ":" + (card.colIndex() - 1))) {
                secondRowStarts++;
                GuideAdvancementData.Card above = byPosition.get(card.tab() + ":" + (card.rowGroup() - 1) + ":0");
                assertNotNull(above, "second-row start without dimension root above: " + card.id());
                assertNotNull(above.lane(), "second-row start parent must be a dimension root: " + above.id());
                assertEquals(above.id().toString(), parent, "second-row start parent: " + card.id());
            }
        }
        // The 5 regions branches: surface_wood, underground_spring, nether_blaze,
        // twilight_coin, starlight_alloy_kiln.
        assertEquals(5, secondRowStarts, "exactly 5 second-row starts (regions branches)");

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
        GuideAdvancementData.Card left = cardAt(card.tab(), card.rowGroup(), card.colIndex() - 1);
        if (left != null) {
            return left.id().toString();
        }
        // regions second row: the dimension root sits at (rowGroup - 1, colIndex 0).
        GuideAdvancementData.Card above = cardAt(card.tab(), card.rowGroup() - 1, 0);
        if (above != null && above.lane() != null) {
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
        assertEquals(338, keys, "169 advancements * 2 keys");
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
        assertEquals(164, GuideAdvancementData.GRID.size());
    }

    @Test
    void trainRow3ShiftedRightByOneColumn() {
        assertCard("guide/train/storage_capacity_check", "train", 3, 0, null);
        assertCard("guide/train/train_ender_chest", "train", 3, 1, null);
        assertCard("guide/train/train_pressured_tube", "train", 3, 2, null);
        assertCard("guide/train/train_electric_link", "train", 3, 3, null);
        assertCard("guide/train/train_thermal", "train", 3, 4, null);
        assertCard("guide/train/traction_efficiency", "train", 1, 5, null);
        assertCard("guide/train/fall_off_train", "train", 4, 2, null);
    }

    @Test
    void sevenNewCardsSitAtTheirExcelCoordinates() {
        assertCard("guide/survival/carry_animals", "survival", 3, 3, null);
        assertCard("guide/power/airflow_propulsion", "power", 4, 0, null);
        assertCard("guide/power/rocket_power", "power", 4, 1, null);
        assertCard("guide/threats/end_ender_brake", "threats", 7, 4, "end");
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
    void threatsRollupCoversAllNineRowsAnd24Members() {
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
        assertEquals(24, allMembers.size(), "24 张威胁组员卡");
        assertEquals(24, GuideAdvancementData.THREAT_MEMBER_COUNT);
        assertTrue(rollup.get(ResourceLocation.fromNamespaceAndPath("dimblend_experience", "guide/threats/end_threat"))
                        .contains(ResourceLocation.fromNamespaceAndPath("dimblend_experience",
                                "guide/threats/end_ender_brake")),
                "end_threat row must include end_ender_brake");
        Set<ResourceLocation> threatCards = new HashSet<>();
        for (GuideAdvancementData.Card c : GuideAdvancementData.CARDS.values()) {
            if (c.tab().equals("threats")) {
                threatCards.add(c.id());
            }
        }
        assertEquals(33, threatCards.size());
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