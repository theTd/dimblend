package dimblend.experience.advancement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dimblend.experience.advancement.guide.GuideAdvancementData;
import java.io.IOException;
import java.io.InputStreamReader;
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

    @Test
    void all162AdvancementsExistAndCatalogMatchesFiles() throws IOException {
        Path root = dataDir();
        List<Path> files;
        try (Stream<Path> walk = Files.walk(root)) {
            files = walk.filter(p -> p.toString().endsWith(".json")).toList();
        }
        assertEquals(162, files.size(), "157 cards + 5 roots");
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
                assertEquals("dimblend_experience:guide/" + tabOf(id) + "/root",
                        json.get("parent").getAsString(), path + " parent root");
                JsonObject criteria = json.getAsJsonObject("criteria");
                assertNotNull(criteria, path + " missing criteria");
                assertFalse(criteria.size() == 0, path + " empty criteria");
            }
        }
        assertEquals(5, roots);
        assertEquals(157, cards);
        assertEquals(157, GuideAdvancementData.CARD_COUNT);
        assertEquals(157, GuideAdvancementData.CARDS.size());
        assertEquals(5, GuideAdvancementData.TAB_ROOTS.size());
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
        assertEquals(324, keys, "162 advancements * 2 keys");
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
        assertEquals(157, GuideAdvancementData.GRID.size());
    }

    @Test
    void threatsRollupCoversAllNineRowsAnd23Members() {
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
        assertEquals(23, allMembers.size(), "23 张威胁组员卡");
        assertEquals(23, GuideAdvancementData.THREAT_MEMBER_COUNT);
        Set<ResourceLocation> threatCards = new HashSet<>();
        for (GuideAdvancementData.Card c : GuideAdvancementData.CARDS.values()) {
            if (c.tab().equals("threats")) {
                threatCards.add(c.id());
            }
        }
        assertEquals(32, threatCards.size());
        threatCards.removeAll(rollup.keySet());
        assertEquals(new HashSet<>(allMembers), threatCards, "除 9 个组长外全是组员");
    }

    private static String tabOf(ResourceLocation id) {
        String path = id.getPath();
        String prefix = "guide/";
        int slash = path.indexOf('/', prefix.length());
        return path.substring(prefix.length(), slash);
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
