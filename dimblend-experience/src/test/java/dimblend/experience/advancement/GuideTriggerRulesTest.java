package dimblend.experience.advancement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dimblend.experience.advancement.guide.GuideAdvancementData;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

class GuideTriggerRulesTest {
    private static final Path DATA = moduleRoot()
            .resolve("src/main/resources/data/dimblend_experience/advancement/guide");

    @Test
    void lockedResolutionsArePinned() throws IOException {
        GuideAdvancementData.Card glide = card("regions", "aether_glide");
        assertEquals("aether:valkyrie_cape", glide.icon(), "滑行 icon must be Valkyrie Cape");
        JsonObject glaze = read("regions", "aether_glide");
        assertEquals("aether:valkyrie_cape",
                glaze.getAsJsonObject("display").getAsJsonObject("icon").get("id").getAsString());

        JsonObject lang = readLang("zh_cn");
        assertEquals("强劲的柴油动力",
                lang.get("advancement.dimblend_experience.guide.power.modular_diesel_engine.desc").getAsString(),
                "动力 -> 模块化柴油引擎 typo fixed");
        assertFalse(lang.get("advancement.dimblend_experience.guide.power.modular_diesel_engine.desc")
                .getAsString().contains("强进"));

        assertEquals("underground", card("regions", "underground_spring").lane());
        assertEquals("aether", card("threats", "aether_no_oil").lane());
        assertEquals("aether", card("threats", "aether_no_water").lane());
        assertEquals("surface", card("regions", "surface_root").lane());
        assertEquals("voidscape", card("regions", "void_root").lane());
        assertNotNull(card("train", "safe_zone"));
        assertEquals("surface", card("threats", "surface_threat").lane());
        assertEquals("voidscape", card("threats", "void_threat").lane());
    }

    @Test
    void hotKettleAndBoiledWaterUseWave15Items() throws IOException {
        assertInventoryCriterion("survival", "boiled_pure_water", "dimblend_experience:hot_kettle");
        assertInventoryCriterion("survival", "muddy_hot_kettle", "dimblend_experience:muddy_hot_kettle");
    }

    @Test
    void multiCriterionCardsRequireAllCriteria() throws IOException {
        JsonObject crop = read("survival", "specialty_crop");
        Set<String> expectedCrop = Set.of("sugar_cane", "cactus", "rice", "kelp");
        assertEquals(expectedCrop, crop.getAsJsonObject("criteria").keySet());
        assertAllCriteriaRequired(crop, expectedCrop);

        JsonObject diving = read("survival", "high_temp_diving");
        assertEquals(Set.of("helmet", "backtank", "boots"), diving.getAsJsonObject("criteria").keySet());
        assertAllCriteriaRequired(diving, Set.of("helmet", "backtank", "boots"));

        for (String slug : List.of("surface_temperature", "aether_temperature",
                "twilight_temperature", "starlight_temperature")) {
            JsonObject temperature = read("threats", slug);
            assertEquals(Set.of("heatstroke", "frostbite"),
                    temperature.getAsJsonObject("criteria").keySet(), slug);
            assertAllCriteriaRequired(temperature, Set.of("heatstroke", "frostbite"));
        }
    }

    @Test
    void regionAndThreatCardsAreLaneGatedAndImpossible() throws IOException {
        for (GuideAdvancementData.Card card : GuideAdvancementData.CARDS.values()) {
            if (!card.tab().equals("regions") && !card.tab().equals("threats")) {
                assertNull(card.lane(), "non-region card must not be lane gated: " + card.id());
                continue;
            }
            assertNotNull(card.lane(), "region/threat card must carry a lane: " + card.id());
            JsonObject json = read(card.tab(), slugOf(card.id()));
            JsonObject criteria = json.getAsJsonObject("criteria");
            for (String key : criteria.keySet()) {
                String trigger = criteria.getAsJsonObject(key).get("trigger").getAsString();
                assertEquals("minecraft:impossible", trigger,
                        "region/threat card must use impossible + server lane gate: " + card.id() + " / " + key);
            }
        }
    }

    @Test
    void threatHeadersAndRollupMapStayConsistent() throws IOException {
        Map<ResourceLocation, List<ResourceLocation>> rollup = GuideAdvancementData.THREAT_ROLLUP;
        assertEquals(9, rollup.size());
        int members = 0;
        for (Map.Entry<ResourceLocation, List<ResourceLocation>> entry : rollup.entrySet()) {
            JsonObject header = read("threats", slugOf(entry.getKey()));
            JsonObject criteria = header.getAsJsonObject("criteria");
            assertEquals("minecraft:impossible",
                    criteria.getAsJsonObject("impossible").get("trigger").getAsString());
            members += entry.getValue().size();
        }
        assertEquals(23, members);
    }

    @Test
    void everyCatalogCardHasAJsonAndEveryJsonIsCataloged() throws IOException {
        Set<String> seen = new HashSet<>();
        for (GuideAdvancementData.Card card : GuideAdvancementData.CARDS.values()) {
            assertTrue(seen.add(card.id().toString()), "duplicate card id " + card.id());
            assertTrue(Files.isRegularFile(DATA.resolve(card.tab()).resolve(slugOf(card.id()) + ".json")),
                    "missing json for " + card.id());
        }
        assertEquals(157, seen.size());
        int regional = 0;
        int threats = 0;
        int survival = 0;
        int train = 0;
        int power = 0;
        for (GuideAdvancementData.Card card : GuideAdvancementData.CARDS.values()) {
            switch (card.tab()) {
                case "regions" -> regional++;
                case "threats" -> threats++;
                case "survival" -> survival++;
                case "train" -> train++;
                case "power" -> power++;
                default -> throw new AssertionError("unknown tab " + card.tab());
            }
        }
        assertEquals(62, regional);
        assertEquals(32, threats);
        assertEquals(32, survival);
        assertEquals(17, train);
        assertEquals(14, power);
    }

    @Test
    void guideRootHelpersAndTabNames() {
        ResourceLocation survival = ResourceLocation.fromNamespaceAndPath(
                "dimblend_experience", "guide/survival/root");
        ResourceLocation regions = ResourceLocation.fromNamespaceAndPath(
                "dimblend_experience", "guide/regions/root");
        assertTrue(GuideAdvancements.isGuideRoot(survival));
        assertTrue(GuideAdvancements.isGuideRoot(regions));
        assertFalse(GuideAdvancements.isGuideRoot(DblAdvancements.ROOT_ID));
        assertEquals("survival", GuideAdvancements.tabOf(survival));
        assertEquals("regions", GuideAdvancements.tabOf(regions));
        assertNull(GuideAdvancements.tabOf(DblAdvancements.ROOT_ID));
        assertEquals(5, GuideAdvancements.tabRoots().size());
        assertEquals(9, GuideAdvancements.threatRollup().size());
    }

    private static void assertInventoryCriterion(String tab, String slug, String itemId) throws IOException {
        JsonObject criteria = read(tab, slug).getAsJsonObject("criteria");
        JsonObject has = criteria.getAsJsonObject("has_item");
        assertNotNull(has, slug + " must have has_item criterion");
        assertEquals("minecraft:inventory_changed", has.get("trigger").getAsString());
        assertEquals(itemId, has.getAsJsonObject("conditions").getAsJsonArray("items")
                .get(0).getAsJsonObject().get("items").getAsString());
    }

    private static void assertAllCriteriaRequired(JsonObject json, Set<String> keys) {
        var requirements = json.getAsJsonArray("requirements");
        assertEquals(keys.size(), requirements.size(), "each criterion must be its own AND group");
        Set<String> got = new HashSet<>();
        for (JsonElement group : requirements) {
            assertEquals(1, group.getAsJsonArray().size(), "OR group size must be 1");
            got.add(group.getAsJsonArray().get(0).getAsString());
        }
        assertEquals(keys, got);
    }

    private static GuideAdvancementData.Card card(String tab, String slug) {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("dimblend_experience", "guide/" + tab + "/" + slug);
        GuideAdvancementData.Card c = GuideAdvancementData.CARDS.get(id);
        assertNotNull(c, "missing card " + id);
        return c;
    }

    private static String slugOf(ResourceLocation id) {
        String path = id.getPath();
        return path.substring(path.lastIndexOf('/') + 1);
    }

    private static JsonObject read(String tab, String slug) throws IOException {
        Path file = DATA.resolve(tab).resolve(slug + ".json");
        assertTrue(Files.isRegularFile(file), "missing " + file);
        return JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static JsonObject readLang(String lang) throws IOException {
        Path file = moduleRoot()
                .resolve("src/main/resources/assets/dimblend_experience/lang/" + lang + ".json");
        return JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static Path moduleRoot() {
        Path cwd = Path.of("").toAbsolutePath();
        if (Files.isDirectory(cwd.resolve("src/main/resources"))) {
            return cwd;
        }
        Path nested = cwd.resolve("dimblend-experience");
        assertTrue(Files.isDirectory(nested.resolve("src/main/resources")), "cannot locate module root: " + cwd);
        return nested;
    }
}
