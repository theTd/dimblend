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
import java.util.ArrayList;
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
        assertEquals(25, members);
    }

    @Test
    void everyCatalogCardHasAJsonAndEveryJsonIsCataloged() throws IOException {
        Set<String> seen = new HashSet<>();
        for (GuideAdvancementData.Card card : GuideAdvancementData.CARDS.values()) {
            assertTrue(seen.add(card.id().toString()), "duplicate card id " + card.id());
            assertTrue(Files.isRegularFile(DATA.resolve(card.tab()).resolve(slugOf(card.id()) + ".json")),
                    "missing json for " + card.id());
        }
        assertEquals(180, seen.size());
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
        assertEquals(63, regional);
        assertEquals(34, threats);
        assertEquals(40, survival);
        assertEquals(26, train);
        assertEquals(17, power);
        assertEquals(180, regional + threats + survival + train + power);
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

    // ---- Excel (5) additions ---------------------------------------------------------

    private record CardRow(String tab, String slug, String icon, String lane) {
    }

    @Test
    void excel5NewServerGrantedCardsAreImpossibleWithRealIcons() throws IOException {
        List<CardRow> rows = List.of(
                new CardRow("survival", "hunting", "kaleidoscope_cookery:iron_kitchen_knife", null),
                new CardRow("survival", "fishing", "minecraft:fishing_rod", null),
                new CardRow("survival", "travel_limit", "minecraft:compass", null),
                new CardRow("survival", "firearm", "tacz:modern_kinetic_gun", null),
                new CardRow("survival", "lightsaber", "create_sabers:brass_saber", null),
                new CardRow("regions", "starlight_crate", "eternal_starlight:golem_steel_crate", "starlight"),
                new CardRow("train", "camo_slab", "dimblend_blocks:creative_clean_copycat_slab", null),
                new CardRow("train", "train_searchlight", "dndecor:industrial_frontlight", null),
                new CardRow("train", "blaze_copilot", "create:blaze_burner", null),
                new CardRow("train", "always_loaded", "minecraft:nether_star", null),
                new CardRow("power", "player", "create:brass_hand", null),
                new CardRow("threats", "mineral_barren", "minecraft:raw_copper", "surface"),
                new CardRow("threats", "nether_lava_unpredictable", "minecraft:lava_bucket", "nether"));
        for (CardRow row : rows) {
            GuideAdvancementData.Card c = card(row.tab(), row.slug());
            assertEquals(row.icon(), c.icon(), row.slug() + " catalog icon");
            assertEquals(row.lane(), c.lane(), row.slug() + " lane");
            JsonObject json = read(row.tab(), row.slug());
            assertEquals(row.icon(), json.getAsJsonObject("display").getAsJsonObject("icon")
                    .get("id").getAsString(), row.slug() + " json icon");
            JsonObject criteria = json.getAsJsonObject("criteria");
            assertEquals(Set.of("impossible"), criteria.keySet(), row.slug() + " is server granted");
            assertEquals("minecraft:impossible",
                    criteria.getAsJsonObject("impossible").get("trigger").getAsString());
            var requirements = json.getAsJsonArray("requirements");
            assertEquals(1, requirements.size(), row.slug() + " requirements");
            assertEquals("impossible", requirements.get(0).getAsJsonArray().get(0).getAsString());
        }
    }

    @Test
    void excel5NewItemCardsUseVanillaInventoryChangedCriteria() throws IOException {
        assertInventoryCriterion("survival", "melee", "#minecraft:swords");
        JsonElement bow = inventoryItems("survival", "bow_and_crossbow");
        assertTrue(bow.isJsonArray(), "bow_and_crossbow lists both items in one HolderSet");
        List<String> bowIds = new ArrayList<>();
        bow.getAsJsonArray().forEach(e -> bowIds.add(e.getAsString()));
        assertEquals(List.of("minecraft:bow", "minecraft:crossbow"), bowIds);
        assertInventoryCriterion("train", "push_logistics", "dimblend_blocks:dump_funnel");
        assertInventoryCriterion("train", "advanced_push_logistics", "dimblend_blocks:dump_gauge");

        // One ItemPredicate whose HolderSet carries the OR (tags / lists), never several predicates.
        for (String[] c : List.of(new String[]{"survival", "melee"}, new String[]{"survival", "bow_and_crossbow"},
                new String[]{"train", "push_logistics"}, new String[]{"train", "advanced_push_logistics"})) {
            JsonObject has = read(c[0], c[1]).getAsJsonObject("criteria").getAsJsonObject("has_item");
            assertNotNull(has, c[1]);
            var items = has.getAsJsonObject("conditions").getAsJsonArray("items");
            assertEquals(1, items.size(), "single OR predicate: " + c[1]);
            assertNotNull(items.get(0).getAsJsonObject().get("items"), c[1] + " items field");
            var requirements = read(c[0], c[1]).getAsJsonArray("requirements");
            assertEquals(1, requirements.size(), c[1]);
            assertEquals("has_item", requirements.get(0).getAsJsonArray().get(0).getAsString(), c[1]);
        }
        assertEquals("minecraft:iron_sword", card("survival", "melee").icon());
        assertEquals("minecraft:crossbow", card("survival", "bow_and_crossbow").icon());
        assertEquals("dimblend_blocks:dump_funnel", card("train", "push_logistics").icon());
        assertEquals("dimblend_blocks:dump_gauge", card("train", "advanced_push_logistics").icon());
        assertNull(card("survival", "melee").lane());
        assertNull(card("survival", "bow_and_crossbow").lane());
        assertNull(card("train", "push_logistics").lane());
        assertNull(card("train", "advanced_push_logistics").lane());
    }

    @Test
    void excel5LocationRulesMatchExcelBoundaries() {
        // 生存「远行限制」：走到 z ±256 以外（DepthCurse.BOUNDARY），只在旋转维度 lane != null 时评估。
        assertFalse(GuideTriggerRules.travelLimitReached(-255));
        assertFalse(GuideTriggerRules.travelLimitReached(255));
        assertTrue(GuideTriggerRules.travelLimitReached(-256));
        assertTrue(GuideTriggerRules.travelLimitReached(256));
        assertTrue(GuideTriggerRules.travelLimitReached(1_500_000));
        assertEquals(256, GuideTriggerRules.TRAVEL_LIMIT_Z);

        // 列车「始终加载」：到达 Z ±320（Sable 子世界跟踪范围边缘）。
        assertFalse(GuideTriggerRules.alwaysLoadedReached(-319));
        assertFalse(GuideTriggerRules.alwaysLoadedReached(319));
        assertTrue(GuideTriggerRules.alwaysLoadedReached(-320));
        assertTrue(GuideTriggerRules.alwaysLoadedReached(320));
        assertEquals(320, GuideTriggerRules.ALWAYS_LOADED_Z);

        // 威胁「矿物贫瘠」：累计 64 块铜矿石，类型不限。
        for (String id : List.of("minecraft:copper_ore", "minecraft:deepslate_copper_ore",
                "create:zinc_ore_copper_ore", "mod:copper_ore")) {
            assertTrue(GuideTriggerRules.isCopperOre(id), id);
        }
        assertFalse(GuideTriggerRules.isCopperOre("minecraft:raw_copper_block"));
        assertFalse(GuideTriggerRules.isCopperOre("minecraft:copper_block"));
        assertFalse(GuideTriggerRules.isCopperOre("minecraft:iron_ore"));
        assertFalse(GuideTriggerRules.isCopperOre(""));
        assertFalse(GuideTriggerRules.isCopperOre(null));
        assertFalse(GuideTriggerRules.copperOreTargetReached(0));
        assertFalse(GuideTriggerRules.copperOreTargetReached(63));
        assertTrue(GuideTriggerRules.copperOreTargetReached(64));
        assertTrue(GuideTriggerRules.copperOreTargetReached(65));
        assertEquals(64, GuideTriggerRules.COPPER_ORE_TARGET);
    }

    @Test
    void excel5ItemRulesCoverLightsaberCamoSlabAndFrontlight() {
        // 光剑：create_sabers 命名空间的 *_saber
        assertTrue(GuideTriggerRules.isLightsaberId("create_sabers:brass_saber"));
        assertTrue(GuideTriggerRules.isLightsaberId("create_sabers:golden_saber"));
        assertFalse(GuideTriggerRules.isLightsaberId("create_sabers:brass_saber_model"));
        assertFalse(GuideTriggerRules.isLightsaberId("create_sabers:saber_blade"));
        assertFalse(GuideTriggerRules.isLightsaberId("create_sabers:sabers"));
        assertFalse(GuideTriggerRules.isLightsaberId("minecraft:iron_sword"));
        assertFalse(GuideTriggerRules.isLightsaberId("other:brass_saber"));
        assertFalse(GuideTriggerRules.isLightsaberId("create_sabers:"));
        assertFalse(GuideTriggerRules.isLightsaberId(""));
        assertFalse(GuideTriggerRules.isLightsaberId(null));

        // 伪装台阶：两种创造模式伪装台阶（原版 + 洁净变体）
        assertTrue(GuideTriggerRules.isCamoSlab("dimblend_blocks:creative_copycat_slab"));
        assertTrue(GuideTriggerRules.isCamoSlab("dimblend_blocks:creative_clean_copycat_slab"));
        assertFalse(GuideTriggerRules.isCamoSlab("create:copycat_step"));
        assertFalse(GuideTriggerRules.isCamoSlab("dimblend_blocks:creative_shaft"));
        assertFalse(GuideTriggerRules.isCamoSlab(null));

        // 前照灯：dndecor 的 *_frontlight（工业、黄铜、锌、安山岩……）
        assertTrue(GuideTriggerRules.isFrontlightId("dndecor:industrial_frontlight"));
        assertTrue(GuideTriggerRules.isFrontlightId("dndecor:andesite_frontlight"));
        assertTrue(GuideTriggerRules.isFrontlightId("dndecor:zinc_frontlight"));
        assertFalse(GuideTriggerRules.isFrontlightId("dndecor:industrial_frontlight_bracket"));
        assertFalse(GuideTriggerRules.isFrontlightId("create:industrial_frontlight"));
        assertFalse(GuideTriggerRules.isFrontlightId("dndecor:frontlight"));
        assertFalse(GuideTriggerRules.isFrontlightId(null));
    }

    @Test
    void punchCapWindowOnlyMatchesTheClampedOneMetrePerSecondSpeed() {
        assertEquals(1.0D, GuideTriggerRules.PUNCH_CAP_SPEED);
        assertTrue(GuideTriggerRules.punchReachesSpeedCap(1.0D));
        assertTrue(GuideTriggerRules.punchReachesSpeedCap(0.96D));
        assertTrue(GuideTriggerRules.punchReachesSpeedCap(1.04D));
        assertFalse(GuideTriggerRules.punchReachesSpeedCap(0.94D));
        assertFalse(GuideTriggerRules.punchReachesSpeedCap(1.06D));
        assertFalse(GuideTriggerRules.punchReachesSpeedCap(0.0D), "an unpunched / unmoved sub-level");
        assertFalse(GuideTriggerRules.punchReachesSpeedCap(3.0D), "an already rolling train");
        assertFalse(GuideTriggerRules.punchReachesSpeedCap(30.0D));
        assertFalse(GuideTriggerRules.punchReachesSpeedCap(Double.NaN));
        assertFalse(GuideTriggerRules.punchReachesSpeedCap(Double.POSITIVE_INFINITY));
        assertFalse(GuideTriggerRules.punchReachesSpeedCap(Double.NEGATIVE_INFINITY));
    }

    @Test
    void huntingPreyPureRuleRequiresNeutralNonMonsterEdibleDrops() {
        assertTrue(GuideTriggerRules.huntingPrey(false, false, true), "cow / pig / sheep / chicken");
        assertFalse(GuideTriggerRules.huntingPrey(true, false, true), "zombie / skeleton / creeper");
        assertFalse(GuideTriggerRules.huntingPrey(false, true, true), "MONSTER category");
        assertFalse(GuideTriggerRules.huntingPrey(false, false, false), "horse: nothing edible drops");
        assertFalse(GuideTriggerRules.huntingPrey(true, true, false));
    }

    @Test
    void bogeyPageGuardOnlyGrantsWhenTheMenuReallyOpens() {
        // 潜行 + 手持物品且两手都不 sneak-bypass：原版 flag1 跳过整段 useBlock，页面打不开。
        assertFalse(GuideTriggerRules.bogeyUseBlockAllowed(true, true, false, true), "sneak + dirt");
        assertFalse(GuideTriggerRules.bogeyUseBlockAllowed(true, true, true, false));
        assertTrue(GuideTriggerRules.bogeyUseBlockAllowed(false, true, false, true), "plain right click with dirt");
        assertTrue(GuideTriggerRules.bogeyUseBlockAllowed(false, false, true, true), "empty hands");
        assertTrue(GuideTriggerRules.bogeyUseBlockAllowed(true, false, true, true), "sneak + empty hands");
        assertTrue(GuideTriggerRules.bogeyUseBlockAllowed(true, true, true, true), "both hands sneak-bypass");

        assertTrue(GuideTriggerRules.bogeyToolSkipsPage("create:wrench", false));
        assertTrue(GuideTriggerRules.bogeyToolSkipsPage("simurail:steering_connector", false));
        assertTrue(GuideTriggerRules.bogeyToolSkipsPage("create:copper_wire_spool", true), "any wire spool item");
        assertFalse(GuideTriggerRules.bogeyToolSkipsPage("minecraft:dirt", false));
        assertFalse(GuideTriggerRules.bogeyToolSkipsPage("", false));
        assertFalse(GuideTriggerRules.bogeyToolSkipsPage(null, false));

        assertTrue(GuideTriggerRules.bogeyShaftItemSkipsPage(true, true));
        assertFalse(GuideTriggerRules.bogeyShaftItemSkipsPage(true, false));
        assertFalse(GuideTriggerRules.bogeyShaftItemSkipsPage(false, true));
    }

    @Test
    void excel5HandlerHooksAreWired() throws IOException {
        String handler = readSource("src/main/java/dimblend/experience/advancement/guide/GuideTriggerHandler.java");
        for (String hook : List.of("GuideTriggerHandler::onLivingDeath", "GuideTriggerHandler::onItemFished",
                "GuideTriggerHandler::onLeftClickBlock")) {
            assertTrue(handler.contains("NeoForge.EVENT_BUS.addListener(" + hook + ");"), "missing listener " + hook);
        }
        // survival
        assertTrue(handler.contains("GuideTriggerRules.isLightsaberId(id)"));
        assertTrue(handler.contains("UnderwaterGunHands.isGunItem(stack)"));
        assertTrue(handler.contains("GuideTriggerRules.travelLimitReached(pos.getZ())"));
        assertTrue(handler.contains("GuideTriggerRules.alwaysLoadedReached(pos.getZ())"));
        assertTrue(handler.contains("GuideTriggerRules.huntingPrey(isEnemy, monster, dropsEdible(mob, level, player))"));
        assertTrue(handler.contains("LootContextParamSets.ENTITY"));
        assertTrue(handler.contains("LootContextParams.DAMAGE_SOURCE"));
        assertTrue(handler.contains("DataComponents.FOOD"));
        assertTrue(handler.contains("drop.is(ItemTags.FISHES)"));
        assertTrue(handler.contains("event.getDrops()"));
        // regions / threats
        assertTrue(handler.contains("\"eternal_starlight:golem_steel_crate\""));
        assertTrue(handler.contains("!path.endsWith(\"_crate\")"), "the crate must not also light golem_steel");
        assertTrue(handler.contains("\"voidscape:machine_core\""));
        assertFalse(handler.contains("voidscape:voidic_crystal"), "void core icon moved to machine_core");
        assertFalse(handler.contains("starlight_lava_factory"), "deleted card must not be granted");
        assertFalse(handler.contains("oxidized_golem_steel_nugget"), "old lava factory trigger removed");
        assertTrue(handler.contains("GuideTriggerRules.isCopperOre(id)"));
        assertTrue(handler.contains("GuideUnreadAttachments.COPPER_MINED"));
        assertTrue(handler.contains("GuideTriggerRules.copperOreTargetReached(mined)"));
        assertTrue(handler.contains("grantLane(player, lane, \"threats\", \"nether_lava_unpredictable\")"));
        // train
        assertTrue(handler.contains("GuideTriggerRules.isCamoSlab(id) && GuideTriggerRules.WRENCH_ID.equals(heldId)"));
        assertTrue(handler.contains("GuideTriggerRules.isFrontlightId(id) && GuideTriggerRules.AMETHYST_SHARD_ID.equals(heldId)"));
        assertTrue(handler.contains("FrontlightSpotlight.ENABLED"));
        assertTrue(handler.contains("ObserverBlazeSwap.canEnter(level, pos, player, held)"));
        assertTrue(handler.contains("ModList.get().isLoaded(\"sable\")"));
        // power
        assertTrue(handler.contains("PlayerInteractEvent.LeftClickBlock.Action.START"));
        assertTrue(handler.contains("SableCompat.punchAtMaxSpeed(level, event.getPos())"));
        assertTrue(handler.contains("GuideTriggerRules.punchReachesSpeedCap(velocity.length())"));
        assertTrue(handler.contains("collectForceLoadedSubLevels().contains(sub)"));

        // The bogey page card must go through the empty-hand / tool guard instead of a bare id match.
        assertTrue(handler.contains("if (id.equals(GuideTriggerRules.PHYSICS_BOGEY_ID)"));
        assertTrue(handler.contains("bogeyOpensPage(level, pos, state, player, held, heldId, event.getFace())"));
        assertTrue(handler.contains("held.is(WIRE_SPOOL_TAG)"));
        assertTrue(handler.contains("ResourceLocation.fromNamespaceAndPath(\"electroenergetics\", \"wire_spools\")"));
        assertTrue(handler.contains("GuideTriggerRules.bogeyToolSkipsPage(heldId, wireSpool)"));
        assertTrue(handler.contains("GuideTriggerRules.bogeyShaftItemSkipsPage(kineticItem, shafts)"));
        assertTrue(handler.contains("rotate.hasShaftTowards(level, pos, state, face)"));
        assertTrue(handler.contains("GuideTriggerRules.bogeyUseBlockAllowed(player.isSecondaryUseActive(), anyHandFilled,"));
        assertTrue(handler.contains("doesSneakBypassUse(level, pos, player)"));
        assertEquals(1, countOccurrences(handler, "grant(player, \"train\", \"throttle_adjust\")"),
                "throttle_adjust has exactly one grant site (the guarded bogey page)");
        assertFalse(handler.contains("if (id.equals(\"simurail:physics_bogey\"))"),
                "the old unguarded any-hand bogey grant is gone");
    }

    @Test
    void excel5DescriptionsMatchImplementation() throws IOException {
        JsonObject zhCn = readLang("zh_cn");
        JsonObject zhTw = readLang("zh_tw");
        JsonObject enUs = readLang("en_us");
        String camo = "advancement.dimblend_experience.guide.train.camo_slab.desc";
        assertEquals("空手右击未贴材质的台阶使其隐形 扳手右击恢复可见或撕掉材质", zhCn.get(camo).getAsString());
        assertEquals("空手右擊未貼材質的半磚使其隱形 扳手右擊恢復可見或撕掉材質", zhTw.get(camo).getAsString());
        assertFalse(zhCn.get(camo).getAsString().contains("拆除"), "wrench does not dismantle the slab");
        assertTrue(enUs.get(camo).getAsString().contains("wrench"));

        String brakeTitle = "advancement.dimblend_experience.guide.threats.end_ender_brake.title";
        String brakeDesc = "advancement.dimblend_experience.guide.threats.end_ender_brake.desc";
        assertEquals("龙息（过载动力系统）", zhCn.get(brakeTitle).getAsString());
        String desc = zhCn.get(brakeDesc).getAsString();
        assertTrue(desc.contains("末影龙"), "granted when the dragon breathes");
        assertTrue(desc.contains("全员获得"));
        assertTrue(desc.contains("强制刹停"), "train brakes at full strength");
        assertTrue(desc.contains("过载"), "powertrain is overloaded");
        assertTrue(desc.contains("红石信号"), "cleared by a redstone signal change");
        assertFalse(desc.contains("断开车架动力轴"), "old Excel advice replaced by the real implementation");
        assertTrue(enUs.get(brakeDesc).getAsString().contains("overloaded"));

        // Excel (5) wording changes
        assertEquals("来一杯 区域特调", zhCn.get("advancement.dimblend_experience.guide.survival.regional_cocktail.title").getAsString());
        assertEquals("带上 保险箱图腾", zhCn.get("advancement.dimblend_experience.guide.survival.safe_totem.title").getAsString());
        assertEquals("虚空核心", zhCn.get("advancement.dimblend_experience.guide.regions.void_crystallizer.title").getAsString());
        assertEquals("死亡", zhCn.get("advancement.dimblend_experience.guide.train.return_train.title").getAsString());
        assertEquals("折跃返回列车", zhCn.get("advancement.dimblend_experience.guide.train.safe_return_train.title").getAsString());
        assertEquals("先过滤 才能拿去用", zhCn.get("advancement.dimblend_experience.guide.survival.pipe_filter.desc").getAsString());
        assertEquals("电力物品双储蓄", zhCn.get("advancement.dimblend_experience.guide.regions.end_shulker_shell.desc").getAsString());
        assertEquals("显示器现可直接读取库存 并提供更多显示选择",
                zhCn.get("advancement.dimblend_experience.guide.train.storage_capacity_check.desc").getAsString());
        assertEquals("可靠的列车间物流 原理嘛 不重要",
                zhCn.get("advancement.dimblend_experience.guide.train.train_ender_chest.desc").getAsString());
        assertEquals("当心 岩浆会破坏列车",
                zhCn.get("advancement.dimblend_experience.guide.threats.underground_lava_flow.desc").getAsString());
        assertEquals("会有大量流经轨道的岩浆 慢行",
                zhCn.get("advancement.dimblend_experience.guide.threats.nether_lava_flow.desc").getAsString());
        // Excel (5) removed card's lang keys are gone
        assertFalse(zhCn.has("advancement.dimblend_experience.guide.threats.starlight_lava_factory.title"));
        assertFalse(zhCn.has("advancement.dimblend_experience.guide.threats.starlight_lava_factory.desc"));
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

    private static JsonElement inventoryItems(String tab, String slug) throws IOException {
        JsonObject criteria = read(tab, slug).getAsJsonObject("criteria");
        JsonObject has = criteria.getAsJsonObject("has_item");
        assertNotNull(has, slug + " must have has_item criterion");
        assertEquals("minecraft:inventory_changed", has.get("trigger").getAsString());
        return has.getAsJsonObject("conditions").getAsJsonArray("items")
                .get(0).getAsJsonObject().get("items");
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
