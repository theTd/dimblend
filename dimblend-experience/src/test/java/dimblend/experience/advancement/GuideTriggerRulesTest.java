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
import dimblend.experience.advancement.guide.GuideTriggerRules;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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

        JsonObject carryAnimals = read("survival", "carry_animals");
        assertEquals(Set.of("frogport_grapple", "capture_box"),
                carryAnimals.getAsJsonObject("criteria").keySet(),
                "carry_animals needs BOTH the grapple and the capture box");
        assertAllCriteriaRequired(carryAnimals, Set.of("frogport_grapple", "capture_box"));
        for (String key : carryAnimals.getAsJsonObject("criteria").keySet()) {
            assertEquals("minecraft:impossible",
                    carryAnimals.getAsJsonObject("criteria").getAsJsonObject(key).get("trigger").getAsString());
        }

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
        assertEquals(24, members);
    }

    @Test
    void everyCatalogCardHasAJsonAndEveryJsonIsCataloged() throws IOException {
        Set<String> seen = new HashSet<>();
        for (GuideAdvancementData.Card card : GuideAdvancementData.CARDS.values()) {
            assertTrue(seen.add(card.id().toString()), "duplicate card id " + card.id());
            assertTrue(Files.isRegularFile(DATA.resolve(card.tab()).resolve(slugOf(card.id()) + ".json")),
                    "missing json for " + card.id());
        }
        assertEquals(164, seen.size());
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
        assertEquals(33, threats);
        assertEquals(33, survival);
        assertEquals(20, train);
        assertEquals(16, power);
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

    @Test
    void carryAnimalsPureRuleMapsBothItemsToTheirCriteria() {
        assertEquals(GuideTriggerRules.FROGPORT_GRAPPLE_CRITERION,
                GuideTriggerRules.carryAnimalCriterion("creatorsword:frogport_grapple"));
        assertEquals(GuideTriggerRules.CAPTURE_BOX_CRITERION,
                GuideTriggerRules.carryAnimalCriterion("creatorsword:capture_box"));
        assertNull(GuideTriggerRules.carryAnimalCriterion("minecraft:carrot"));
        assertNull(GuideTriggerRules.carryAnimalCriterion(""));
        assertEquals(List.of("frogport_grapple", "capture_box"), GuideTriggerRules.CARRY_ANIMAL_CRITERIA);
    }

    @Test
    void displayLinkAttachedPosIsOppositeOfFacingAndBogeyStorageRulesMatch() {
        // FACING points at the clicked face; the attached block sits on the opposite side.
        assertEquals(new BlockPos(2, 2, 4),
                GuideTriggerRules.attachedPos(new BlockPos(2, 3, 4), Direction.UP));
        assertEquals(new BlockPos(2, 4, 4),
                GuideTriggerRules.attachedPos(new BlockPos(2, 3, 4), Direction.DOWN));
        assertEquals(new BlockPos(1, 3, 4),
                GuideTriggerRules.attachedPos(new BlockPos(2, 3, 4), Direction.EAST));
        assertEquals(new BlockPos(3, 3, 4),
                GuideTriggerRules.attachedPos(new BlockPos(2, 3, 4), Direction.WEST));
        assertEquals(new BlockPos(2, 3, 3),
                GuideTriggerRules.attachedPos(new BlockPos(2, 3, 4), Direction.SOUTH));
        assertEquals(new BlockPos(2, 3, 5),
                GuideTriggerRules.attachedPos(new BlockPos(2, 3, 4), Direction.NORTH));

        assertTrue(GuideTriggerRules.isPhysicsBogey("simurail:physics_bogey"),
                "traction_efficiency needs a display link attached to a physics bogey");
        assertFalse(GuideTriggerRules.isPhysicsBogey("create:item_vault"));
        assertFalse(GuideTriggerRules.isPhysicsBogey(null));

        for (String id : List.of("create:item_vault", "create_connected:item_silo",
                "dimblend_blocks:train_ender_chest")) {
            assertTrue(GuideTriggerRules.isStorageBlockId(id), "storage block " + id);
        }
        assertFalse(GuideTriggerRules.isStorageBlockId("simurail:physics_bogey"));
        assertFalse(GuideTriggerRules.isStorageBlockId(null));
        assertEquals(3, GuideTriggerRules.STORAGE_BLOCK_IDS.size());
    }

    @Test
    void tractionEfficiencyAndStorageCheckCardsAreImpossibleAndWiredToDisplayLink() throws IOException {
        JsonObject traction = read("train", "traction_efficiency");
        assertEquals("minecraft:impossible", traction.getAsJsonObject("criteria")
                .getAsJsonObject("impossible").get("trigger").getAsString());
        assertEquals("create:display_link", traction.getAsJsonObject("display")
                .getAsJsonObject("icon").get("id").getAsString());

        JsonObject storage = read("train", "storage_capacity_check");
        assertEquals("minecraft:impossible", storage.getAsJsonObject("criteria")
                .getAsJsonObject("impossible").get("trigger").getAsString());
        assertEquals("create:item_vault", storage.getAsJsonObject("display")
                .getAsJsonObject("icon").get("id").getAsString());

        String handler = readSource("src/main/java/dimblend/experience/advancement/guide/GuideTriggerHandler.java");
        assertTrue(handler.contains("GuideTriggerRules.DISPLAY_LINK_ID"), "onPlace must catch display_link");
        assertTrue(handler.contains("GuideTriggerRules.attachedPos(pos, facing)"),
                "attached block is pos.relative(facing.getOpposite())");
        assertTrue(handler.contains("GuideTriggerRules.isPhysicsBogey(attachedId)"),
                "bogey check must use the pure helper");
        assertTrue(handler.contains("GuideTriggerRules.isStorageBlockId(blockId(state))"));
        assertTrue(handler.contains("Capabilities.ItemHandler.BLOCK"), "storage capability check");
        assertTrue(handler.contains("Tags.Blocks.CHESTS") && handler.contains("Tags.Blocks.BARRELS"));
        assertTrue(handler.contains("blockEntity instanceof Container"));
    }

    @Test
    void powerItemCardsMapPropellerAndThruster() throws IOException {
        assertEquals("airflow_propulsion",
                GuideTriggerRules.powerItemCardSlug("aeronautics:andesite_propeller"));
        assertEquals("rocket_power",
                GuideTriggerRules.powerItemCardSlug("createpropulsion:thruster"));
        assertNull(GuideTriggerRules.powerItemCardSlug("create:hand_crank"));
        assertNull(GuideTriggerRules.powerItemCardSlug(null));

        assertInventoryCriterion("power", "airflow_propulsion", "aeronautics:andesite_propeller");
        assertInventoryCriterion("power", "rocket_power", "createpropulsion:thruster");
        assertEquals("aeronautics:andesite_propeller", card("power", "airflow_propulsion").icon());
        assertEquals("createpropulsion:thruster", card("power", "rocket_power").icon());

        String handler = readSource("src/main/java/dimblend/experience/advancement/guide/GuideTriggerHandler.java");
        assertTrue(handler.contains("GuideTriggerRules.powerItemCardSlug(id)"),
                "checkInventory must map propeller/thruster through the pure rule");
    }

    @Test
    void endEnderBrakeCardIsInEndThreatRollupAndGrantedFromServerPaths() throws IOException {
        GuideAdvancementData.Card card = card("threats", "end_ender_brake");
        assertEquals("end", card.lane());
        assertEquals("minecraft:redstone_block", card.icon());
        assertEquals("end", card("threats", "end_threat").lane());

        ResourceLocation endEnderBrake = ResourceLocation.fromNamespaceAndPath(
                "dimblend_experience", "guide/threats/end_ender_brake");
        List<ResourceLocation> endRow = GuideAdvancementData.THREAT_ROLLUP.get(ResourceLocation.fromNamespaceAndPath(
                "dimblend_experience", "guide/threats/end_threat"));
        assertNotNull(endRow);
        assertTrue(endRow.contains(endEnderBrake), "end_threat row must include end_ender_brake");
        assertEquals(4, endRow.size());
        assertEquals("minecraft:impossible", read("threats", "end_ender_brake").getAsJsonObject("criteria")
                .getAsJsonObject("impossible").get("trigger").getAsString());

        String service = readSource(
                "src/main/java/dimblend/experience/compat/simurail/TrainBrakeServiceImpl.java");
        assertTrue(service.contains("public void onDragonBreathSpray(ServerLevel level)"));
        assertTrue(service.contains("guide/threats/end_ender_brake"));
        assertTrue(service.contains("grantEnderBrakeCard(level);"),
                "latch and breath spray both grant the card idempotently");
        assertEquals(2, countOccurrences(service, "grantEnderBrakeCard(level);"),
                "once from latch(), once from onDragonBreathSpray()");
    }

    @Test
    void fallOffTrainIsImpossibleAndGrantedOnAnyEnderBrakeLatch() throws IOException {
        GuideAdvancementData.Card card = card("train", "fall_off_train");
        assertEquals("minecraft:iron_boots", card.icon());
        assertEquals("minecraft:impossible", read("train", "fall_off_train").getAsJsonObject("criteria")
                .getAsJsonObject("impossible").get("trigger").getAsString());

        String sender = readSource(
                "src/main/java/dimblend/experience/compat/simurail/GlobalTrainSoundSender.java");
        assertTrue(sender.contains("guide/train/fall_off_train"),
                "playEnderBrake is the single choke point for every ender brake latch");
        assertTrue(sender.contains("for (ServerPlayer player : level.players())"),
                "every player in the level unlocks the card");
        assertTrue(sender.contains("GuideAdvancements.grant(player, fallOffTrain)"));
        assertFalse(sender.contains("import dimblend.api."),
                "the sender must stay loadable without the core mod");
    }

    @Test
    void advancementWidgetConnectivityContract() throws IOException {
        // Pure routing rule used by AdvancementWidgetDblMixin#dimblend$hideConnectivity.
        assertEquals(GuideAdvancements.ConnectivityRule.HIDE_ALL,
                GuideAdvancements.connectivityRule(true, false, false),
                "DBL scatter tab never draws connectivity");
        assertEquals(GuideAdvancements.ConnectivityRule.HIDE_ALL,
                GuideAdvancements.connectivityRule(true, true, true),
                "DBL tab stays hidden even if a stray flag says guide");
        assertEquals(GuideAdvancements.ConnectivityRule.HIDE_ROOT_LINK_RECURSE,
                GuideAdvancements.connectivityRule(false, true, true),
                "guide col-0 cards hide only the root->card segment");
        assertEquals(GuideAdvancements.ConnectivityRule.VANILLA,
                GuideAdvancements.connectivityRule(false, true, false),
                "guide cards whose parent is another card draw vanilla lines");
        assertEquals(GuideAdvancements.ConnectivityRule.VANILLA,
                GuideAdvancements.connectivityRule(false, false, false),
                "vanilla advancement trees are untouched");

        String mixin = readSource(
                "src/main/java/dimblend/experience/mixin/advancement/client/AdvancementWidgetDblMixin.java");
        assertTrue(mixin.contains("GuideAdvancements.connectivityRule("),
                "the mixin must delegate to the pure rule");
        assertTrue(mixin.contains("for (AdvancementWidget child : this.children)"),
                "col-0 cards must still recurse into their children");
        assertTrue(mixin.contains("child.drawConnectivity(graphics, x, y, shadow)"),
                "otherwise col0->col1->... lines disappear");
        assertTrue(mixin.contains("ci.cancel();"));

        String tabMixin = readSource(
                "src/main/java/dimblend/experience/mixin/advancement/client/AdvancementTabDblMixin.java");
        assertTrue(tabMixin.contains("GuideAdvancements.placeNode(node)"),
                "every guide node keeps its Excel grid position at depth > 1");
        String visibility = readSource(
                "src/main/java/dimblend/experience/mixin/advancement/AdvancementVisibilityEvaluatorMixin.java");
        assertTrue(visibility.contains("node.root()") && visibility.contains("current.children()"),
                "visibility walk is a non-recursive stack traversal from the root, depth unlimited");
    }

    private static int countOccurrences(String text, String needle) {
        int count = 0;
        int from = 0;
        while (true) {
            int at = text.indexOf(needle, from);
            if (at < 0) {
                return count;
            }
            count++;
            from = at + needle.length();
        }
    }

    private static String readSource(String moduleRelativePath) throws IOException {
        Path path = moduleRoot().resolve(moduleRelativePath);
        assertTrue(Files.exists(path), "missing source: " + path);
        return Files.readString(path, StandardCharsets.UTF_8);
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
