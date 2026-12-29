package dimblend.experience.advancement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import dimblend.experience.advancement.guide.GuideAdvancementData;
import dimblend.experience.advancement.guide.GuideTriggerRules;
import dimblend.experience.compat.cca.TrainElectricLinkRules;
import dimblend.experience.compat.copycat.CopycatObsidianHardness;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.SharedConstants;
import net.minecraft.advancements.critereon.InventoryChangeTrigger;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.fml.loading.LoadingModList;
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
        assertEquals(27, members);
    }

    @Test
    void everyCatalogCardHasAJsonAndEveryJsonIsCataloged() throws IOException {
        Set<String> seen = new HashSet<>();
        for (GuideAdvancementData.Card card : GuideAdvancementData.CARDS.values()) {
            assertTrue(seen.add(card.id().toString()), "duplicate card id " + card.id());
            assertTrue(Files.isRegularFile(DATA.resolve(card.tab()).resolve(slugOf(card.id()) + ".json")),
                    "missing json for " + card.id());
        }
        assertEquals(199, seen.size());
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
        assertEquals(65, regional);
        assertEquals(36, threats);
        assertEquals(46, survival);
        assertEquals(29, train);
        assertEquals(23, power);
        assertEquals(199, regional + threats + survival + train + power);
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
    void powerItemCardsMapThrusterAndOilScannerAndDropAirflowPropulsion() throws IOException {
        assertNull(GuideTriggerRules.powerItemCardSlug("aeronautics:andesite_propeller"),
                "airflow_propulsion removed in Guide (8)");
        assertEquals("rocket_power",
                GuideTriggerRules.powerItemCardSlug("createpropulsion:thruster"));
        assertEquals("oil_scanner",
                GuideTriggerRules.powerItemCardSlug("createdieselgenerators:oil_scanner"));
        assertNull(GuideTriggerRules.powerItemCardSlug("create:hand_crank"));
        assertNull(GuideTriggerRules.powerItemCardSlug(null));

        assertFalse(Files.exists(DATA.resolve("power").resolve("airflow_propulsion.json")));
        assertInventoryCriterion("power", "rocket_power", "createpropulsion:thruster");
        assertEquals("createpropulsion:thruster", card("power", "rocket_power").icon());

        String handler = readSource("src/main/java/dimblend/experience/advancement/guide/GuideTriggerHandler.java");
        assertTrue(handler.contains("GuideTriggerRules.powerItemCardSlug(id)"),
                "checkInventory must map thruster/oil_scanner through the pure rule");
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
                new CardRow("train", "camo_slab", "copycats:copycat_block", null),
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
        assertTrue(handler.contains("GuideTriggerRules.punchQualifiesForPlayerCard(true, true, velocity.length())"));
        assertTrue(handler.contains("subHasPhysicsBogey(sub)"));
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
        // Excel 6 改文案：空手右击隐形 扳手拆除或恢复可见（「拆除」= 撕掉材质，不是拆掉台阶）。
        assertEquals("空手右击隐形 扳手拆除或恢复可见", zhCn.get(camo).getAsString());
        assertEquals("空手右擊隱形 扳手拆除或恢復可見", zhTw.get(camo).getAsString());
        assertTrue(zhCn.get(camo).getAsString().contains("拆除"), "Excel 6 wording: wrench strips the skin");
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

    // ---- Excel (6) additions / mod cards ---------------------------------------------

    @Test
    void excel6AdvancementUpdatesMatchDesktopTables() throws IOException {
        JsonObject zhCn = readLang("zh_cn");
        JsonObject zhTw = readLang("zh_tw");
        JsonObject enUs = readLang("en_us");

        // 1.1 生存「制冰」：冰柜 + 冰箱（任一颜色变体）两个 criteria 各自 inventory_changed 分行 AND。
        JsonObject ice = read("survival", "ice_making");
        assertEquals("dimblend_experience:guide/survival/water_storage", ice.get("parent").getAsString());
        assertEquals("kaleidoscope_world_liquor:freezer",
                ice.getAsJsonObject("display").getAsJsonObject("icon").get("id").getAsString());
        JsonObject iceCriteria = ice.getAsJsonObject("criteria");
        assertEquals(Set.of("world_liquor_freezer", "chinesefood_freezer"), iceCriteria.keySet());
        assertAllCriteriaRequired(ice, Set.of("world_liquor_freezer", "chinesefood_freezer"));
        assertEquals(List.of("kaleidoscope_world_liquor:freezer"),
                itemIdsOf(iceCriteria.getAsJsonObject("world_liquor_freezer")));
        assertEquals(List.of(
                        "kaleidoscope_chinesefood:freezer",
                        "kaleidoscope_chinesefood:freezer_green",
                        "kaleidoscope_chinesefood:freezer_light_blue",
                        "kaleidoscope_chinesefood:freezer_orange",
                        "kaleidoscope_chinesefood:freezer_pink",
                        "kaleidoscope_chinesefood:freezer_yellow"),
                itemIdsOf(iceCriteria.getAsJsonObject("chinesefood_freezer")));
        assertEquals("kaleidoscope_world_liquor:freezer", card("survival", "ice_making").icon());
        assertNull(card("survival", "ice_making").lane());
        assertEquals("制冰", zhCn.get("advancement.dimblend_experience.guide.survival.ice_making.title").getAsString());
        assertEquals("量子制冷", zhCn.get("advancement.dimblend_experience.guide.survival.ice_making.desc").getAsString());
        assertEquals("製冰", zhTw.get("advancement.dimblend_experience.guide.survival.ice_making.title").getAsString());

        // 1.2 列车「配方摘抄」：单 criterion inventory_changed 获得配方过滤器。
        JsonObject recipe = read("train", "recipe_filter");
        assertEquals("dimblend_experience:guide/train/advanced_push_logistics", recipe.get("parent").getAsString());
        assertEquals("dimblend_blocks:recipe_filter",
                recipe.getAsJsonObject("display").getAsJsonObject("icon").get("id").getAsString());
        assertInventoryCriterion("train", "recipe_filter", "dimblend_blocks:recipe_filter");
        assertEquals("dimblend_blocks:recipe_filter", card("train", "recipe_filter").icon());
        assertNull(card("train", "recipe_filter").lane());
        assertEquals("配方摘抄", zhCn.get("advancement.dimblend_experience.guide.train.recipe_filter.title").getAsString());
        assertEquals("仓库订单好搭档",
                zhCn.get("advancement.dimblend_experience.guide.train.recipe_filter.desc").getAsString());

        // 1.3 列车「用砖块装饰车架」：图标改为伪装方块（copycats:copycat_block），父卡不变。
        JsonObject camo = read("train", "camo_slab");
        assertEquals("copycats:copycat_block",
                camo.getAsJsonObject("display").getAsJsonObject("icon").get("id").getAsString());
        assertEquals("copycats:copycat_block", card("train", "camo_slab").icon());
        assertEquals("dimblend_experience:guide/train/traction_efficiency", camo.get("parent").getAsString());

        // 1.4 列车「车辆装甲」：服务端 impossible 授予，图标黑曜石。
        JsonObject armor = read("train", "vehicle_armor");
        assertEquals("dimblend_experience:guide/train/camo_slab", armor.get("parent").getAsString());
        assertEquals("minecraft:obsidian",
                armor.getAsJsonObject("display").getAsJsonObject("icon").get("id").getAsString());
        assertEquals(Set.of("impossible"), armor.getAsJsonObject("criteria").keySet());
        assertEquals("minecraft:obsidian", card("train", "vehicle_armor").icon());
        assertNull(card("train", "vehicle_armor").lane());
        assertEquals("车辆装甲",
                zhCn.get("advancement.dimblend_experience.guide.train.vehicle_armor.title").getAsString());
        assertEquals("越硬的砖块 岩浆融毁越慢 金属制的伪装方块是个不错的选择",
                zhCn.get("advancement.dimblend_experience.guide.train.vehicle_armor.desc").getAsString());

        // 1.5 区域「魔法地图」：仅描述改为「不止局限于暮色使用」，触发仍保留暮色 lane 门槛。
        assertEquals("不止局限于暮色使用",
                zhCn.get("advancement.dimblend_experience.guide.regions.twilight_magic_map.desc").getAsString());
        assertEquals("不止局限於暮色使用",
                zhTw.get("advancement.dimblend_experience.guide.regions.twilight_magic_map.desc").getAsString());
        assertEquals("Not limited to the Twilight Forest.",
                enUs.get("advancement.dimblend_experience.guide.regions.twilight_magic_map.desc").getAsString());
        String handler = readSource("src/main/java/dimblend/experience/advancement/guide/GuideTriggerHandler.java");
        assertTrue(handler.contains("grantLane(player, lane, \"regions\", \"twilight_magic_map\")"),
                "magic map trigger keeps the twilight-lane gate");

        // 1.7 威胁「极少的可用水」：标题与描述同步改成 Excel 6 文案（原「无可用水 / 没有湖泊」）。
        assertEquals("极少的可用水",
                zhCn.get("advancement.dimblend_experience.guide.threats.aether_no_water.title").getAsString());
        assertEquals("極少的可用水",
                zhTw.get("advancement.dimblend_experience.guide.threats.aether_no_water.title").getAsString());
        assertEquals("Scarce Usable Water",
                enUs.get("advancement.dimblend_experience.guide.threats.aether_no_water.title").getAsString());
        assertEquals("几乎没有湖泊",
                zhCn.get("advancement.dimblend_experience.guide.threats.aether_no_water.desc").getAsString());
        assertEquals("幾乎沒有湖泊",
                zhTw.get("advancement.dimblend_experience.guide.threats.aether_no_water.desc").getAsString());
        assertEquals("Almost no lakes.",
                enUs.get("advancement.dimblend_experience.guide.threats.aether_no_water.desc").getAsString());

        // 1.8 列车「用砖块装饰车架」：只改描述，标题保持原样。
        assertEquals("用砖块装饰车架",
                zhCn.get("advancement.dimblend_experience.guide.train.camo_slab.title").getAsString());
        assertEquals("用磚塊裝飾車架",
                zhTw.get("advancement.dimblend_experience.guide.train.camo_slab.title").getAsString());
        assertEquals("Decorate the Chassis with Bricks",
                enUs.get("advancement.dimblend_experience.guide.train.camo_slab.title").getAsString());
    }

    private static List<String> itemIdsOf(JsonObject criterion) {
        assertEquals("minecraft:inventory_changed", criterion.get("trigger").getAsString());
        List<String> ids = new ArrayList<>();
        criterion.getAsJsonObject("conditions").getAsJsonArray("items").forEach(predicate -> {
            JsonElement items = predicate.getAsJsonObject().get("items");
            if (items.isJsonArray()) {
                items.getAsJsonArray().forEach(id -> ids.add(id.getAsString()));
            } else {
                ids.add(items.getAsString());
            }
        });
        return ids;
    }

    /**
     * 回归（Blocking #1）：{@code survival/ice_making} 的 {@code chinesefood_freezer} 必须把 6 种颜色的
     * 冰箱合进<b>同一个</b> {@code ItemPredicate} 的 items 列表（OR）。MC 1.21.1 的
     * {@code InventoryChangeTrigger.TriggerInstance.matches} 对「多个 predicate」的语义是每个 predicate
     * 都要被背包里某个物品命中（AND，可来自不同格子），旧写法等于要求 6 种颜色同时带在身上。
     */
    @Test
    void iceMakingAcceptsAnySingleChinesefoodFreezerColor() throws IOException {
        String worldFreezer = "kaleidoscope_world_liquor:freezer";
        List<String> chinesefoodFreezers = List.of(
                "kaleidoscope_chinesefood:freezer",
                "kaleidoscope_chinesefood:freezer_green",
                "kaleidoscope_chinesefood:freezer_light_blue",
                "kaleidoscope_chinesefood:freezer_orange",
                "kaleidoscope_chinesefood:freezer_pink",
                "kaleidoscope_chinesefood:freezer_yellow");
        JsonObject ice = read("survival", "ice_making");

        // 1) 结构：chinesefood_freezer 只有 1 个 ItemPredicate，6 个 id 全在它的 items HolderSet 里。
        JsonObject chinesefoodCriterion = ice.getAsJsonObject("criteria").getAsJsonObject("chinesefood_freezer");
        JsonArray chinesefoodPredicates = chinesefoodCriterion.getAsJsonObject("conditions").getAsJsonArray("items");
        assertEquals(1, chinesefoodPredicates.size(),
                "6 种颜色必须合进同一个 ItemPredicate；多个 predicate 在 1.21.1 里是逐条都要满足");
        JsonElement chinesefoodItems = chinesefoodPredicates.get(0).getAsJsonObject().get("items");
        assertTrue(chinesefoodItems.isJsonArray(), "单个 predicate 的 items 用数组表达 OR");
        assertEquals(chinesefoodFreezers, stringList(chinesefoodItems.getAsJsonArray()));

        // 2) 用真实 MC 触发实例锁定语义（原版物品）：多 predicate = 每个都要命中；单 predicate 多 id = 任一命中。
        bootstrapRegistries();
        InventoryChangeTrigger.TriggerInstance twoPredicates = inventoryTrigger(
                "{\"items\":[{\"items\":\"minecraft:apple\"},{\"items\":\"minecraft:bread\"}]}");
        assertFalse(triggerMatches(twoPredicates, new ItemStack(Items.APPLE)),
                "旧式多 predicate：只带苹果不满足（还要求面包）");
        assertTrue(triggerMatches(twoPredicates, new ItemStack(Items.APPLE), new ItemStack(Items.BREAD)),
                "旧式多 predicate：苹果 + 面包同时在包里才满足");
        InventoryChangeTrigger.TriggerInstance onePredicate = inventoryTrigger(
                "{\"items\":[{\"items\":[\"minecraft:apple\",\"minecraft:bread\"]}]}");
        assertTrue(triggerMatches(onePredicate, new ItemStack(Items.APPLE)),
                "单 predicate 多 id：只带苹果就满足");
        assertTrue(triggerMatches(onePredicate, new ItemStack(Items.BREAD)),
                "单 predicate 多 id：只带面包也满足");
        assertFalse(triggerMatches(onePredicate, new ItemStack(Items.STICK)), "不相关物品不满足");
        assertFalse(triggerMatches(onePredicate), "空背包不满足");

        // 3) 按同一语义评估真实 ice_making.json（kaleidoscope 物品不在测试注册表里，按 id 比对）。
        for (String color : chinesefoodFreezers) {
            assertTrue(iceMakingMatches(ice, List.of(worldFreezer, color)),
                    "冰柜 + 任意 1 个颜色（" + color + "）即满足");
        }
        assertTrue(iceMakingMatches(ice, List.of(worldFreezer, "kaleidoscope_chinesefood:freezer",
                        "kaleidoscope_chinesefood:freezer_pink")),
                "同时带多个颜色仍满足");
        assertFalse(iceMakingMatches(ice, List.of(worldFreezer)), "只有世界酒馆冰柜不满足");
        for (String color : chinesefoodFreezers) {
            assertFalse(iceMakingMatches(ice, List.of(color)), "只有中式冰箱（" + color + "）不满足");
        }
        assertFalse(iceMakingMatches(ice, List.of(worldFreezer, "minecraft:stone")), "带无关物品不满足");
        assertFalse(iceMakingMatches(ice, List.of()), "空背包不满足");

        // 4) 旧结构（6 个独立 predicate）在相同评估下只有 6 色带齐才满足——证明上面的断言能抓住回归。
        JsonObject legacy = legacySixPredicateIceMaking(ice, chinesefoodFreezers);
        assertFalse(iceMakingMatches(legacy, List.of(worldFreezer, chinesefoodFreezers.get(0))),
                "旧结构只带 1 个颜色不满足");
        List<String> all = new ArrayList<>(chinesefoodFreezers);
        all.add(worldFreezer);
        assertTrue(iceMakingMatches(legacy, all), "旧结构要 6 色带齐才满足");
    }

    private static void bootstrapRegistries() {
        // 普通 JUnit 没有 FML：先补 LoadingModList 再 bootStrap（同 BowlTestBootstrap 口径）。
        if (LoadingModList.get() == null) {
            LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        }
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    /**
     * 复刻 {@code InventoryChangeTrigger.trigger(player, inventory, changedStack)}：对背包每个格子的
     * {@code changedStack} 各调一次 {@code TriggerInstance#matches}，任一命中即触发（单 predicate 走的是
     * {@code this.items.get(0).test(changedStack)}；多 predicate 走整包逐条匹配）。
     */
    private static boolean triggerMatches(InventoryChangeTrigger.TriggerInstance instance, ItemStack... held) {
        Inventory inventory = inventoryOf(held);
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack changed = inventory.getItem(i);
            if (changed.isEmpty()) {
                continue;
            }
            if (instance.matches(inventory, changed, 0, 0, 0)) {
                return true;
            }
        }
        return false;
    }

    private static Inventory inventoryOf(ItemStack... stacks) {
        Inventory inventory = new Inventory(null);
        for (int i = 0; i < stacks.length; i++) {
            inventory.setItem(i, stacks[i]);
        }
        return inventory;
    }

    private static RegistryOps<JsonElement> jsonOps() {
        return RegistryOps.create(JsonOps.INSTANCE,
                RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY));
    }

    private static InventoryChangeTrigger.TriggerInstance inventoryTrigger(String conditionsJson) {
        JsonObject conditions = JsonParser.parseString(conditionsJson).getAsJsonObject();
        return InventoryChangeTrigger.TriggerInstance.CODEC.parse(jsonOps(), conditions).getOrThrow();
    }

    private static JsonObject legacySixPredicateIceMaking(JsonObject ice, List<String> chinesefoodFreezers) {
        JsonObject legacy = ice.deepCopy();
        JsonArray predicates = new JsonArray();
        for (String id : chinesefoodFreezers) {
            JsonObject predicate = new JsonObject();
            predicate.addProperty("items", id);
            predicates.add(predicate);
        }
        legacy.getAsJsonObject("criteria").getAsJsonObject("chinesefood_freezer")
                .getAsJsonObject("conditions").add("items", predicates);
        return legacy;
    }

    /** 按 MC 1.21.1 {@code InventoryChangeTrigger.TriggerInstance#matches(Inventory, ...)} 的语义按 id 评估。 */
    private static boolean iceMakingMatches(JsonObject advancement, List<String> heldIds) {
        JsonObject criteria = advancement.getAsJsonObject("criteria");
        for (JsonElement group : advancement.getAsJsonArray("requirements")) {
            boolean groupSatisfied = false;
            for (JsonElement criterionName : group.getAsJsonArray()) {
                JsonObject criterion = criteria.getAsJsonObject(criterionName.getAsString());
                if (inventoryCriterionMatchesIds(criterion, heldIds)) {
                    groupSatisfied = true;
                    break;
                }
            }
            if (!groupSatisfied) {
                return false;
            }
        }
        return true;
    }

    /** 复刻 TriggerInstance.matches：items 为空恒真；1 个 predicate 任一命中；多个 predicate 每条都要命中。 */
    private static boolean inventoryCriterionMatchesIds(JsonObject criterion, List<String> heldIds) {
        assertEquals("minecraft:inventory_changed", criterion.get("trigger").getAsString());
        JsonArray predicates = criterion.getAsJsonObject("conditions").getAsJsonArray("items");
        if (predicates.isEmpty()) {
            return true;
        }
        if (predicates.size() == 1) {
            return predicateMatchesIds(predicates.get(0).getAsJsonObject(), heldIds);
        }
        for (JsonElement predicate : predicates) {
            if (!predicateMatchesIds(predicate.getAsJsonObject(), heldIds)) {
                return false;
            }
        }
        return true;
    }

    /** ItemPredicate#test：items 缺省恒真；单字符串或数组表示该 predicate 接受的 id 集合（OR）。 */
    private static boolean predicateMatchesIds(JsonObject predicate, List<String> heldIds) {
        JsonElement items = predicate.get("items");
        if (items == null) {
            return true;
        }
        if (items.isJsonPrimitive()) {
            return heldIds.contains(items.getAsString());
        }
        for (JsonElement id : items.getAsJsonArray()) {
            if (heldIds.contains(id.getAsString())) {
                return true;
            }
        }
        return false;
    }

    private static List<String> stringList(JsonArray array) {
        List<String> out = new ArrayList<>();
        array.forEach(element -> out.add(element.getAsString()));
        return out;
    }

    @Test
    void regionsOreCardsAreReachableFromLaneAndOreBlocks() {
        Map<String, List<String>> oreBlocks = Map.ofEntries(
                Map.entry("coal", List.of("minecraft:coal_ore", "minecraft:deepslate_coal_ore",
                        "deeperdarker:sculk_stone_coal_ore", "deeperdarker:gloomslate_coal_ore")),
                Map.entry("copper", List.of("minecraft:copper_ore", "minecraft:deepslate_copper_ore",
                        "deeperdarker:sculk_stone_copper_ore")),
                Map.entry("iron", List.of("minecraft:iron_ore", "minecraft:deepslate_iron_ore",
                        "deeperdarker:sculk_stone_iron_ore")),
                Map.entry("zinc", List.of("create:zinc_ore", "create:deepslate_zinc_ore")),
                Map.entry("gold", List.of("minecraft:gold_ore", "minecraft:deepslate_gold_ore",
                        "deeperdarker:sculk_stone_gold_ore", "minecraft:nether_gold_ore",
                        "minecraft:gilded_blackstone")),
                Map.entry("emerald", List.of("minecraft:emerald_ore", "minecraft:deepslate_emerald_ore")),
                Map.entry("lapis", List.of("minecraft:lapis_ore", "minecraft:deepslate_lapis_ore")),
                Map.entry("redstone", List.of("minecraft:redstone_ore", "minecraft:deepslate_redstone_ore",
                        "eternal_starlight:grimstone_redstone_ore")),
                Map.entry("diamond", List.of("minecraft:diamond_ore", "minecraft:deepslate_diamond_ore")),
                Map.entry("quartz", List.of("minecraft:nether_quartz_ore")),
                Map.entry("platinum", List.of("createpropulsion:platinum_ore",
                        "createpropulsion:deepslate_platinum_ore")),
                Map.entry("silver", List.of("eternal_starlight:deepsilver_ore",
                        "eternal_starlight:grimstone_deepsilver_ore")),
                Map.entry("saltpeter", List.of("eternal_starlight:saltpeter_ore",
                        "eternal_starlight:grimstone_saltpeter_ore")));
        int checked = 0;
        Set<String> seenSlugs = new HashSet<>();
        for (GuideAdvancementData.Card c : GuideAdvancementData.CARDS.values()) {
            if (!"regions".equals(c.tab())) {
                continue;
            }
            String slug = slugOf(c.id());
            String matchedOre = null;
            for (String ore : oreBlocks.keySet()) {
                if (slug.endsWith("_" + ore)) {
                    matchedOre = ore;
                    break;
                }
            }
            if (matchedOre == null) {
                continue;
            }
            seenSlugs.add(slug);
            checked++;
            // 每个矿卡 slug 必须正好是 <regionsCardPrefix(lane)>_<ore>，且每个真实矿块 id 都映射回它。
            assertEquals(slug, GuideTriggerRules.regionsCardPrefix(c.lane()) + "_" + matchedOre,
                    "lane prefix for " + slug + " (lane " + c.lane() + ")");
            for (String blockId : oreBlocks.get(matchedOre)) {
                assertEquals(slug, GuideTriggerRules.regionsOreCardSlug(c.lane(), blockId),
                        blockId + " in lane " + c.lane());
            }
        }
        assertEquals(35, checked, "35 张区域矿物卡（地表 6 + 地下 9 + 下界 3 + 暮色 7 + 星光 3 + 深暗 7）");
        assertEquals(35, seenSlugs.size(), "no duplicate ore-card slugs");
        // 下界金矿与镶金黑石都是 nether_gold（不是 surface_gold / underground_gold）。
        assertEquals("nether_gold", GuideTriggerRules.regionsOreCardSlug("nether", "minecraft:nether_gold_ore"));
        assertEquals("nether_gold", GuideTriggerRules.regionsOreCardSlug("nether", "minecraft:gilded_blackstone"));
        assertEquals("deeper_coal",
                GuideTriggerRules.regionsOreCardSlug("deeperdarker", "minecraft:deepslate_coal_ore"));
        assertEquals("starlight_silver",
                GuideTriggerRules.regionsOreCardSlug("starlight", "eternal_starlight:deepsilver_ore"));
        assertNull(GuideTriggerRules.regionsOreCardSlug(null, "minecraft:coal_ore"));
        assertNull(GuideTriggerRules.regionsOreCardSlug("surface", "minecraft:stone"));
        assertNull(GuideTriggerRules.oreSlug(null));
        // 修复前 grantLane 拼的是裸名 guide/regions/<ore>，这些 id 在目录里都不存在。
        assertFalse(GuideAdvancementData.CARDS.containsKey(
                ResourceLocation.fromNamespaceAndPath("dimblend_experience", "guide/regions/coal")));
    }

    @Test
    void vehicleArmorCountsOnlyTheSixtyThreeLavaHardnessCopycatBlocks() {
        // 决策 #9：只有 Copycats / Create / Create Connected 三个命名空间里路径含 copycat 的伪装方块
        //（= CopycatObsidianHardness 的 63 块）才算车辆装甲。
        for (String id : List.of(
                "copycats:copycat_block", "copycats:wrapped_copycat", "copycats:copycat_slab",
                "create_connected:copycat_block", "create_connected:wrapped_copycat_stairs",
                "create:copycat_base", "create:copycat_step", "create:copycat_panel")) {
            assertTrue(GuideTriggerRules.isVehicleArmorCopycat(id), "必须计入车辆装甲: " + id);
        }

        // 明确排除的命名空间（即使路径里带 copycat 字样也不算）：
        // 自家创造伪装块、Create Propulsion、Steam 'n' Rails、copyfoxies 伪装狐狸。
        for (String excluded : List.of(
                "dimblend_blocks:creative_copycat_slab",
                "dimblend_blocks:creative_clean_copycat_slab",
                "dimblend_blocks:creative_clean_copycat_panel",
                "createpropulsion:copycat_wing",
                "railways:copycat_headstock",
                "copyfoxies:copyfox_crate",
                "copyfoxies:copyfox_helper",
                "copyfoxies:copycat_like_fox")) {
            assertFalse(GuideTriggerRules.isVehicleArmorCopycat(excluded), "不得计入车辆装甲: " + excluded);
        }
        assertFalse(GuideTriggerRules.isVehicleArmorCopycat("minecraft:stone"));
        assertFalse(GuideTriggerRules.isVehicleArmorCopycat("create:brass_casing"));
        assertFalse(GuideTriggerRules.isVehicleArmorCopycat("copycats:cogwheel"), "命名空间对但路径不含 copycat 也不算");
        assertFalse(GuideTriggerRules.isVehicleArmorCopycat(""));
        assertFalse(GuideTriggerRules.isVehicleArmorCopycat(null));

        // 与黑曜石硬度拦截器 1:1 同口径（同一份 63 块伪装方块集合）。
        for (String id : List.of(
                "copycats:copycat_block", "copycats:wrapped_copycat", "create:copycat_base",
                "create_connected:copycat_block", "dimblend_blocks:creative_copycat_slab",
                "createpropulsion:copycat_wing", "railways:copycat_headstock",
                "copyfoxies:copycat_like_fox", "minecraft:stone", "create:brass_casing")) {
            int colon = id.indexOf(':');
            String namespace = id.substring(0, colon);
            String path = id.substring(colon + 1);
            assertEquals(CopycatObsidianHardness.isCopycatId(namespace, path),
                    GuideTriggerRules.isVehicleArmorCopycat(id), "必须与 CopycatObsidianHardness.isCopycatId 1:1: " + id);
        }

        assertFalse(GuideTriggerRules.copycatPlaceTargetReached(0));
        assertFalse(GuideTriggerRules.copycatPlaceTargetReached(511));
        assertTrue(GuideTriggerRules.copycatPlaceTargetReached(512));
        assertTrue(GuideTriggerRules.copycatPlaceTargetReached(513));
        assertEquals(512, GuideTriggerRules.COPYCAT_PLACE_TARGET);
    }

    /**
     * 回归（Blocking #4）：{@code onPlace} 旧写法对任何 {@code EntityPlaceEvent} 都 +1——被其它监听器
     * 取消（方块被 NeoForge 回滚）也会把 511 推过 512 白送卡片；{@code EntityMultiPlaceEvent}（一次点击
     * 多个快照）又只按代表第一个快照的 {@code getPlacedBlock()} 算 1 次。这里锁定纯计数规则的增量。
     */
    @Test
    void vehicleArmorPlacementCountsOnlyUncanceledRealPlacements() {
        BlockPos a = new BlockPos(1, 64, 1);
        BlockPos b = new BlockPos(2, 64, 1);
        String copycat = "copycats:copycat_block";
        assertTrue(GuideTriggerRules.isVehicleArmorCopycat(copycat));

        // 正常单方块放置：+1；非伪装方块：0
        assertEquals(1, GuideTriggerRules.copycatPlacementIncrement(false,
                List.of(new GuideTriggerRules.PlacementSnapshot(a, copycat))));
        assertEquals(0, GuideTriggerRules.copycatPlacementIncrement(false,
                List.of(new GuideTriggerRules.PlacementSnapshot(a, "minecraft:stone"))));
        // 被取消的放置：即使是伪装方块也不计入（旧实现在此把 511 推过 512）
        assertEquals(0, GuideTriggerRules.copycatPlacementIncrement(true,
                List.of(new GuideTriggerRules.PlacementSnapshot(a, copycat))));
        assertEquals(0, GuideTriggerRules.copycatPlacementIncrement(true,
                List.of(new GuideTriggerRules.PlacementSnapshot(a, copycat),
                        new GuideTriggerRules.PlacementSnapshot(b, copycat))),
                "取消的 multi-place 同样不计");
        // EntityMultiPlaceEvent：按实际落地的伪装方块数累计（2 个落点 = +2，不是只 +1）
        assertEquals(2, GuideTriggerRules.copycatPlacementIncrement(false,
                List.of(new GuideTriggerRules.PlacementSnapshot(a, copycat),
                        new GuideTriggerRules.PlacementSnapshot(b, copycat))));
        // 同一落点重复出现只计一次
        assertEquals(1, GuideTriggerRules.copycatPlacementIncrement(false,
                List.of(new GuideTriggerRules.PlacementSnapshot(a, copycat),
                        new GuideTriggerRules.PlacementSnapshot(a, copycat))));
        // 混合快照：只数伪装方块；首个快照不是伪装方块也不会漏掉后面的
        assertEquals(1, GuideTriggerRules.copycatPlacementIncrement(false,
                List.of(new GuideTriggerRules.PlacementSnapshot(a, "minecraft:oak_planks"),
                        new GuideTriggerRules.PlacementSnapshot(b, copycat))));
        assertEquals(0, GuideTriggerRules.copycatPlacementIncrement(false, List.of()));
        assertEquals(0, GuideTriggerRules.copycatPlacementIncrement(false, null));
        assertEquals(0, GuideTriggerRules.copycatPlacementIncrement(false,
                List.of(new GuideTriggerRules.PlacementSnapshot(a, "copyfoxies:copyfox_crate"))));

        // 511 场景：取消事件后仍是 511（未达 512）；下一次真实放置 +1 才到 512 并授予。
        int placed = 511;
        placed += GuideTriggerRules.copycatPlacementIncrement(true,
                List.of(new GuideTriggerRules.PlacementSnapshot(a, copycat)));
        assertEquals(511, placed);
        assertFalse(GuideTriggerRules.copycatPlaceTargetReached(placed));
        placed += GuideTriggerRules.copycatPlacementIncrement(false,
                List.of(new GuideTriggerRules.PlacementSnapshot(a, copycat)));
        assertEquals(512, placed);
        assertTrue(GuideTriggerRules.copycatPlaceTargetReached(placed));
        // 多快照一次从 510 跳到 512
        assertEquals(512, 510 + GuideTriggerRules.copycatPlacementIncrement(false,
                List.of(new GuideTriggerRules.PlacementSnapshot(a, copycat),
                        new GuideTriggerRules.PlacementSnapshot(b, copycat))));
    }

    @Test
    void trainElectricLinkNeedsCrossSubLevelLargeConnectorConnection() {
        UUID a = UUID.fromString("00000000-0000-0000-0000-00000000000a");
        UUID b = UUID.fromString("00000000-0000-0000-0000-00000000000b");
        // 成功：本次点击真正新建连接（WireConnectResult.isLinked() 的三个值）
        assertTrue(TrainElectricLinkRules.countsForCard("LINKED", a, b, true, true));
        assertTrue(TrainElectricLinkRules.countsForCard("LINKED_IN", a, b, true, true), "isLinked() 同样认 LINKED_IN");
        assertTrue(TrainElectricLinkRules.countsForCard("LINKED_OUT", a, b, true, true), "isLinked() 同样认 LINKED_OUT");
        // 非成功结果：都不能算（旧实现用 getTypeOfConnection != null 会把 EXISTS 误判为成功）
        assertFalse(TrainElectricLinkRules.countsForCard("EXISTS", a, b, true, true),
                "stale one-sided link: connect 返回 EXISTS（isLinked=false）");
        assertFalse(TrainElectricLinkRules.countsForCard("LONG", a, b, true, true), "too far: LONG");
        assertFalse(TrainElectricLinkRules.countsForCard("REMOVED", a, b, true, true), "disconnect: REMOVED");
        assertFalse(TrainElectricLinkRules.countsForCard("REQUIRES_HIGH_CURRENT", a, b, true, true));
        assertFalse(TrainElectricLinkRules.countsForCard("OBSTRUCTED", a, b, true, true));
        assertFalse(TrainElectricLinkRules.countsForCard("INVALID", a, b, true, true));
        assertFalse(TrainElectricLinkRules.countsForCard("NO_CONNECTION", a, b, true, true));
        assertFalse(TrainElectricLinkRules.countsForCard(null, a, b, true, true), "connection result missing");
        assertTrue(TrainElectricLinkRules.isFreshLinkResult("LINKED"));
        assertTrue(TrainElectricLinkRules.isFreshLinkResult("LINKED_IN"));
        assertTrue(TrainElectricLinkRules.isFreshLinkResult("LINKED_OUT"));
        assertFalse(TrainElectricLinkRules.isFreshLinkResult("EXISTS"));
        assertFalse(TrainElectricLinkRules.isFreshLinkResult("LONG"));
        assertFalse(TrainElectricLinkRules.isFreshLinkResult("REMOVED"));
        assertFalse(TrainElectricLinkRules.isFreshLinkResult(null));
        // 几何 / 结构条件
        assertFalse(TrainElectricLinkRules.countsForCard("LINKED", a, a, true, true), "same sub-level");
        assertFalse(TrainElectricLinkRules.countsForCard("LINKED", null, b, true, true), "world <-> vehicle");
        assertFalse(TrainElectricLinkRules.countsForCard("LINKED", a, null, true, true), "vehicle <-> world");
        assertFalse(TrainElectricLinkRules.countsForCard("LINKED", null, null, true, true), "world <-> world");
        assertFalse(TrainElectricLinkRules.countsForCard("LINKED", a, b, false, true), "small connector");
        assertFalse(TrainElectricLinkRules.countsForCard("LINKED", a, b, true, false), "small connector");
    }

    @Test
    void excel6HandlerAndMixinWiringIsExact() throws IOException {
        String handler = readSource("src/main/java/dimblend/experience/advancement/guide/GuideTriggerHandler.java");
        assertFalse(handler.contains("\"createaddition:large_connector\""),
                "old any-click large connector grant must be gone");
        assertTrue(handler.contains("GuideTriggerRules.regionsOreCardSlug(lane, id)"));
        assertFalse(handler.contains("private static String oreSlug("), "ore slug table moved to GuideTriggerRules");
        assertTrue(handler.contains("GuideTriggerRules.PlacementSnapshot"),
                "车辆装甲计数改为把落地快照交给纯规则判定");
        String guideRules = readSource(
                "src/main/java/dimblend/experience/advancement/guide/GuideTriggerRules.java");
        assertTrue(guideRules.contains("isVehicleArmorCopycat(snapshot.blockId())"), "规则内按快照方块 id 判车辆装甲伪装");
        assertTrue(handler.contains("GuideUnreadAttachments.COPYCAT_PLACED"));
        assertTrue(handler.contains("GuideTriggerRules.copycatPlaceTargetReached(placed)"));
        // onPlace：LOWEST + 不收已取消事件 + 多快照计数
        assertTrue(handler.contains("EventPriority.LOWEST, false, BlockEvent.EntityPlaceEvent.class"),
                "onPlace 必须以 LOWEST 优先级注册且不接收已取消事件");
        assertTrue(handler.contains("GuideTriggerHandler::onPlace"));
        assertTrue(handler.contains("event.isCanceled()"), "取消的放置事件不得授予或推进计数");
        assertTrue(handler.contains("event instanceof BlockEvent.EntityMultiPlaceEvent multi"),
                "必须区分 EntityMultiPlaceEvent 多快照事件");
        assertTrue(handler.contains("multi.getReplacedBlockSnapshots()"));
        assertTrue(handler.contains("snapshot.getCurrentState()"));
        assertTrue(handler.contains("GuideTriggerRules.copycatPlacementIncrement(event.isCanceled(), snapshots)"));
        // R2/R3 Blocking #2：onPlace 不得立即推进计数，只把候选落点连同完整 BlockState 登记进待结算队列，等玩家下一 tick 结算。
        assertTrue(handler.contains("expectedStatesByPos.get(snapshot.pos())"),
                "onPlace 必须把候选落点连同完整 BlockState 登记进延迟结算队列（防半砖合并回滚误计）");
        int countStart = handler.indexOf("private static void countVehicleArmorPlacement(");
        int settleStart = handler.indexOf("private static void settlePendingCopycatPlacements(");
        assertTrue(countStart >= 0 && settleStart > countStart, "保留放置候选登记与延迟结算两个方法");
        String countBody = handler.substring(countStart, settleStart);
        assertFalse(countBody.contains("setData("), "onPlace 回调内绝不直接写 COPYCAT_PLACED（可能被后续 LOWEST 取消回滚）");
        assertTrue(countBody.contains("PENDING_COPYCAT_PLACEMENTS.enqueue("), "事件回调只入队候选落点");
        String settleBody = handler.substring(settleStart);
        assertTrue(settleBody.contains("PendingCopycatPlacements.countSurvivorsWithState(drained"), "下一 tick 按世界真实完整 BlockState 统计存活");
        assertTrue(settleBody.contains("level.isLoaded(pending.pos())"), "结算只读已加载区块，不触发区块加载");
        assertTrue(settleBody.contains("PendingCopycatPlacements.settleCount("), "存活数按封顶 512 并入计数");
        assertTrue(handler.contains("settlePendingCopycatPlacements(player)"), "PlayerTickEvent.Post 必须结算待处理放置");
        assertTrue(handler.contains("PENDING_COPYCAT_PLACEMENTS.clear(player.getUUID())"), "登出必须清空待结算队列");
        assertTrue(handler.contains("GuideTriggerHandler::onPlayerLoggedOut"), "必须注册登出清理监听器");
        assertFalse(handler.contains("COPCAT_PLACED.get()) + 1"), "旧的 +1 无条件计数必须移除");
        assertFalse(handler.contains("isVehicleArmorCopycat(id) && GuideAdvancements.isPending(player, armor)"),
                "旧的单方块 id 判断必须移除");

        String mixin = readSource(
                "src/main/java/dimblend/experience/mixin/compat/cca/TrainElectricLinkWireSpoolMixin.java");
        assertTrue(mixin.contains("Lcom/mrh0/createaddition/energy/WireConnectResult;isLinked()Z"),
                "must capture the actual WireConnectResult returned by the connect call");
        assertTrue(mixin.contains("@Local(index = 8) WireConnectResult result"),
                "result 局部变量（LVT slot 8，范围 [164,546)）必须用 @Local(index = 8) 捕获");
        assertTrue(mixin.contains("result == null || !result.isLinked()"),
                "只认 isLinked()：EXISTS / LONG / REMOVED 等都不算新建连接");
        assertFalse(mixin.contains("BlockEntity;setChanged()V"), "旧 setChanged 钩子会误判残留连接，必须移除");
        assertTrue(mixin.contains(
                "TrainElectricLinkRules.onWireSpoolUsed(player, level, firstPos, context.getClickedPos(), result.name())"));
        assertTrue(mixin.contains("WireSpool.hasPos(tag)"));
        String rules = readSource("src/main/java/dimblend/experience/compat/cca/TrainElectricLinkRules.java");
        assertFalse(rules.contains("IWireNode.getTypeOfConnection"),
                "不能再用 getTypeOfConnection != null 从世界状态反推（残留单向连接会误报）");
        assertTrue(rules.contains("isFreshLinkResult(resultName)"));
        assertTrue(rules.contains("SableLargeConnectorRules.isLargeConnector(IWireNode.getWireNode(level, pos))"));
        assertTrue(rules.contains("guide/train/train_electric_link"));
        String json = readSource("src/main/resources/dimblend_experience.mixins.json");
        assertTrue(json.contains("compat.cca.TrainElectricLinkWireSpoolMixin"));
        String plugin = readSource("src/main/java/dimblend/experience/mixin/DimBlendMixinPlugin.java");
        assertTrue(plugin.contains("compat.cca.TrainElectricLinkWireSpoolMixin"));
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

    // ---- Guide (7): A1 / A3 / A5 / A7 规则 ----

    @Test
    void creatorSwordRuleAcceptsAllRealVariantsAndRejectsIncompleteParts() {
        assertEquals("creatorsword:creator_sword", GuideTriggerRules.CREATOR_SWORD_ID);
        assertTrue(GuideTriggerRules.INCLUDE_CREATOR_SWORD_VARIANTS, "A1 决策：所有机械师之剑变体都算");
        // creatorsword-0.2.8b 的 4 个真实剑变体
        assertTrue(GuideTriggerRules.isCreatorSwordId("creatorsword:creator_sword"));
        assertTrue(GuideTriggerRules.isCreatorSwordId("creatorsword:netherite_creator_sword"));
        assertTrue(GuideTriggerRules.isCreatorSwordId("creatorsword:cny_creator_sword"));
        assertTrue(GuideTriggerRules.isCreatorSwordId("creatorsword:trial_creator_sword"));
        // 未来的 *creator_sword 升级也放行
        assertTrue(GuideTriggerRules.isCreatorSwordId("creatorsword:starlight_creator_sword"));
        // 半成品剑坯（非完整剑）必须排除
        assertFalse(GuideTriggerRules.isCreatorSwordId("creatorsword:incomplete_creator_sword"));
        assertFalse(GuideTriggerRules.isCreatorSwordId("creatorsword:incomplete_netherite_creator_sword"));
        // 同模组非剑物品与其它命名空间一律不算
        assertFalse(GuideTriggerRules.isCreatorSwordId("creatorsword:frogport_grapple"));
        assertFalse(GuideTriggerRules.isCreatorSwordId("creatorsword:capture_box"));
        assertFalse(GuideTriggerRules.isCreatorSwordId("creatorsword:cogwheel_shield"));
        assertFalse(GuideTriggerRules.isCreatorSwordId("creatorsword:crimson_afterglow_smithing_template"));
        assertFalse(GuideTriggerRules.isCreatorSwordId("create_sabers:brass_saber"));
        assertFalse(GuideTriggerRules.isCreatorSwordId("other:creator_sword"));
        assertFalse(GuideTriggerRules.isCreatorSwordId(""));
        assertFalse(GuideTriggerRules.isCreatorSwordId(null));
    }

    @Test
    void twilightCharmRuleCoversLifeAndKeepingTiersOnly() {
        assertFalse(GuideTriggerRules.INCLUDE_CUBE_TALISMAN);
        assertEquals(Set.of(
                "twilightforest:charm_of_life_1", "twilightforest:charm_of_life_2",
                "twilightforest:charm_of_keeping_1", "twilightforest:charm_of_keeping_2",
                "twilightforest:charm_of_keeping_3"), GuideTriggerRules.TWILIGHT_CHARM_IDS);
        for (String id : GuideTriggerRules.TWILIGHT_CHARM_IDS) {
            assertTrue(GuideTriggerRules.isTwilightCharmId(id), id);
        }
        assertFalse(GuideTriggerRules.isTwilightCharmId("twilightforest:cube_talisman"));
        assertFalse(GuideTriggerRules.isTwilightCharmId("twilightforest:carminite"));
        assertFalse(GuideTriggerRules.isTwilightCharmId(""));
        assertFalse(GuideTriggerRules.isTwilightCharmId(null));
    }

    @Test
    void landingBoostNeedsStrictlyMoreThanSixteenBlocksOfFalling() {
        assertEquals(16.0F, GuideTriggerRules.LANDING_BOOST_FALL_DISTANCE);
        assertFalse(GuideTriggerRules.qualifiesForLandingBoost(0.0F));
        assertFalse(GuideTriggerRules.qualifiesForLandingBoost(12.0F));
        assertFalse(GuideTriggerRules.qualifiesForLandingBoost(16.0F), "严格大于 16 格");
        assertTrue(GuideTriggerRules.qualifiesForLandingBoost(16.01F));
        assertTrue(GuideTriggerRules.qualifiesForLandingBoost(40.0F));
        assertFalse(GuideTriggerRules.qualifiesForLandingBoost(-5.0F));
        assertFalse(GuideTriggerRules.qualifiesForLandingBoost(Float.NaN));
        assertFalse(GuideTriggerRules.qualifiesForLandingBoost(Float.POSITIVE_INFINITY));
    }

    @Test
    void itemFrameRuleMatchesVanillaAndGlowItemFrames() {
        assertTrue(GuideTriggerRules.INCLUDE_GLOW_ITEM_FRAME);
        assertTrue(GuideTriggerRules.ITEM_FRAME_ON_SABLE_ONLY, "A7 决策：仅限在列车（Sable）上摆出");
        assertEquals("minecraft:item_frame", GuideTriggerRules.ITEM_FRAME_ID);
        assertTrue(GuideTriggerRules.isItemFrameItem("minecraft:item_frame"));
        assertTrue(GuideTriggerRules.isItemFrameItem("minecraft:glow_item_frame"));
        assertFalse(GuideTriggerRules.isItemFrameItem("minecraft:painting"));
        assertFalse(GuideTriggerRules.isItemFrameItem("minecraft:armor_stand"));
        assertFalse(GuideTriggerRules.isItemFrameItem(""));
        assertFalse(GuideTriggerRules.isItemFrameItem(null));
    }

    @Test
    void itemFramePlacementConfirmationRejectsLoadedStaleForeignAndFarFrames() {
        assertTrue(GuideTriggerRules.itemFramePlacementConfirmed(
                false, "minecraft:item_frame", true, 1.0D, 0));
        assertTrue(GuideTriggerRules.itemFramePlacementConfirmed(
                false, "minecraft:glow_item_frame", true, 1.0D, GuideTriggerRules.ITEM_FRAME_PENDING_MAX_AGE_TICKS));
        // 读盘/结构生成（loadedFromDisk）、非展示框实体、跨维度、过期候选、距离过远、坏数据一律不确认
        assertFalse(GuideTriggerRules.itemFramePlacementConfirmed(
                true, "minecraft:item_frame", true, 1.0D, 0));
        assertFalse(GuideTriggerRules.itemFramePlacementConfirmed(
                false, "minecraft:painting", true, 1.0D, 0));
        assertFalse(GuideTriggerRules.itemFramePlacementConfirmed(
                false, "minecraft:item_frame", false, 1.0D, 0));
        assertFalse(GuideTriggerRules.itemFramePlacementConfirmed(
                false, "minecraft:item_frame", true, 1.0D, GuideTriggerRules.ITEM_FRAME_PENDING_MAX_AGE_TICKS + 1));
        assertFalse(GuideTriggerRules.itemFramePlacementConfirmed(
                false, "minecraft:item_frame", true, 1.0D, -1));
        assertFalse(GuideTriggerRules.itemFramePlacementConfirmed(
                false, "minecraft:item_frame", true, 4.0D, 0));
        assertFalse(GuideTriggerRules.itemFramePlacementConfirmed(
                false, "minecraft:item_frame", true, Double.NaN, 0));
    }

    @Test
    void guide7WiringIsPresentInHandlerAndJumpNetwork() throws IOException {
        String handler = readSource("src/main/java/dimblend/experience/advancement/guide/GuideTriggerHandler.java");
        assertTrue(handler.contains("GuideTriggerHandler::onRightClickBlockItemFrame"));
        assertTrue(handler.contains("GuideTriggerHandler::onEntityJoinLevel"));
        assertTrue(handler.contains("grant(player, \"survival\", \"other_mod_weapons\")"));
        assertTrue(handler.contains("grantLane(player, lane, \"regions\", \"twilight_expedition_gear\")"));
        assertTrue(handler.contains("grantLane(player, lane, \"regions\", \"starlight_crystalborn_catalyst\")"));
        assertTrue(handler.contains("grant(player, \"train\", \"entity_unfriendly\")"));
        assertTrue(handler.contains("PENDING_ITEM_FRAMES.clear(player.getUUID())"));
        String jump = readSource("src/main/java/dimblend/experience/jump/MidAirJumpNetwork.java");
        assertTrue(jump.contains("guide/survival/double_jump"));
        assertTrue(jump.contains("guide/survival/fall_jet"));
        assertTrue(jump.contains("qualifiesForLandingBoost"));
        String horn = readSource("src/main/java/dimblend/experience/compat/create/TrainHorn.java");
        assertTrue(horn.contains("WhistleSculkActivation.onSpecialWhistleHorn"));
    }

    // ---- Guide (8) additions & changes ----------------------------------------------

    @Test
    void guide8PureRulesCoverBiodieselKineticRecoveryBogeyPunchFovAndWardenRadius() {
        assertTrue(GuideTriggerRules.isBiodieselFluidId("createdieselgenerators:biodiesel"));
        assertTrue(GuideTriggerRules.isBiodieselFluidId("createdieselgenerators:flowing_biodiesel"));
        assertFalse(GuideTriggerRules.isBiodieselFluidId("createdieselgenerators:diesel"));
        assertFalse(GuideTriggerRules.isBiodieselFluidId("minecraft:water"));
        assertFalse(GuideTriggerRules.isBiodieselFluidId(null));

        assertFalse(GuideTriggerRules.KINETIC_RECOVERY_REQUIRE_ACTIVE_BRAKING);
        assertTrue(GuideTriggerRules.qualifiesForKineticRecovery(true, false));
        assertTrue(GuideTriggerRules.qualifiesForKineticRecovery(true, true));
        assertFalse(GuideTriggerRules.qualifiesForKineticRecovery(false, true));
        assertFalse(GuideTriggerRules.qualifiesForKineticRecovery(false, false));

        assertTrue(GuideTriggerRules.punchQualifiesForPlayerCard(true, true, 1.0D));
        assertFalse(GuideTriggerRules.punchQualifiesForPlayerCard(true, false, 1.0D),
                "Guide (8) requires a physics bogey on the punched force-loaded Sable");
        assertFalse(GuideTriggerRules.punchQualifiesForPlayerCard(false, true, 1.0D));
        assertFalse(GuideTriggerRules.punchQualifiesForPlayerCard(true, true, 0.3D));

        assertEquals(16.0D, GuideTriggerRules.WARDEN_NEARBY_RADIUS);
        assertEquals(GuideTriggerRules.DieselSensorVisibilityMode.LOS_ONLY,
                GuideTriggerRules.DIESEL_SENSOR_VISIBILITY_MODE,
                "2026-12-29 player decision locked option 3 (strict LOS only, no fallback)");

        net.minecraft.world.phys.Vec3 eye = new net.minecraft.world.phys.Vec3(0.0D, 65.0D, 0.0D);
        net.minecraft.world.phys.Vec3 lookEast = new net.minecraft.world.phys.Vec3(1.0D, 0.0D, 0.0D);
        assertTrue(GuideTriggerRules.isWithinFieldOfView(
                eye, lookEast, new net.minecraft.world.phys.Vec3(20.0D, 65.0D, 0.0D), 96.0D * 96.0D,
                GuideTriggerRules.PARTICLE_FOV_MIN_COS));
        assertFalse(GuideTriggerRules.isWithinFieldOfView(
                eye, lookEast, new net.minecraft.world.phys.Vec3(-20.0D, 65.0D, 0.0D), 96.0D * 96.0D,
                GuideTriggerRules.PARTICLE_FOV_MIN_COS), "behind player");
        assertFalse(GuideTriggerRules.isWithinFieldOfView(
                eye, lookEast, new net.minecraft.world.phys.Vec3(120.0D, 65.0D, 0.0D), 96.0D * 96.0D,
                GuideTriggerRules.PARTICLE_FOV_MIN_COS), "beyond render distance");
        assertFalse(GuideTriggerRules.isWithinFieldOfView(
                null, lookEast, eye, 100.0D, GuideTriggerRules.PARTICLE_FOV_MIN_COS));
    }

    @Test
    void guide8CardsLangAndServerWiringAreExact() throws IOException {
        assertInventoryCriterion("survival", "sewing_table", "cold_sweat:sewing_table");
        assertInventoryCriterion("survival", "disenchanting", "disenchanting_table:disenchanting_table");
        assertInventoryCriterion("power", "turbocharger", "createdieselgenerators:engine_turbocharger");
        assertInventoryCriterion("power", "silencer", "createdieselgenerators:engine_silencer");
        assertInventoryCriterion("power", "fuel_cell", "createpropulsion:coral_generator");
        assertInventoryCriterion("power", "solar_panel", "dimblend_blocks:solar_panel");
        assertInventoryCriterion("power", "isotope_generator", "dimblend_blocks:isotope_generator");

        for (String[] imp : List.of(
                new String[]{"power", "biofuel", "createdieselgenerators:biodiesel_bucket"},
                new String[]{"power", "kinetic_recovery", "minecraft:iron_block"},
                new String[]{"threats", "deeper_reward_wagon_trap", "minecraft:tnt"})) {
            JsonObject json = read(imp[0], imp[1]);
            assertEquals(imp[2], json.getAsJsonObject("display").getAsJsonObject("icon").get("id").getAsString());
            assertEquals("minecraft:impossible", json.getAsJsonObject("criteria")
                    .getAsJsonObject("impossible").get("trigger").getAsString());
        }

        JsonObject sensor = read("threats", "deeper_sensor");
        assertEquals("createdieselgenerators:engine_silencer",
                sensor.getAsJsonObject("display").getAsJsonObject("icon").get("id").getAsString());

        JsonObject zhCn = readLang("zh_cn");
        JsonObject enUs = readLang("en_us");
        assertFalse(zhCn.has("advancement.dimblend_experience.guide.power.airflow_propulsion.title"));
        assertFalse(enUs.has("advancement.dimblend_experience.guide.power.airflow_propulsion.title"));
        assertEquals("这里不欢迎噪音", zhCn.get("advancement.dimblend_experience.guide.threats.deeper_sensor.desc").getAsString());
        assertEquals("奖励车厢？", zhCn.get("advancement.dimblend_experience.guide.threats.deeper_reward_wagon_trap.title").getAsString());
        assertEquals("不是所有的车厢都装着奖励",
                zhCn.get("advancement.dimblend_experience.guide.threats.deeper_reward_wagon_trap.desc").getAsString());
        assertFalse(enUs.get("advancement.dimblend_experience.guide.threats.deeper_warden.desc")
                .getAsString().contains("8 blocks"));

        String handler = readSource("src/main/java/dimblend/experience/advancement/guide/GuideTriggerHandler.java");
        assertTrue(handler.contains("blockHasBiodiesel(level, pos, hit.getDirection())"));
        assertTrue(handler.contains("AlternatorCompat.qualifiesForKineticRecovery(level, pos, state)"));
        assertTrue(handler.contains("GuideTriggerRules.WARDEN_NEARBY_RADIUS"));
        assertTrue(handler.contains("grantDeeperSensor("));
        assertTrue(handler.contains("grantDeeperRewardWagonTrap("));
        assertFalse(handler.contains("equals(\"minecraft:sculk_sensor\")"),
                "old step-on and right-click sculk_sensor triggers must be removed");

        String diesel = readSource("src/main/java/dimblend/experience/compat/cdg/DieselSculkActivation.java");
        assertTrue(diesel.contains("GuideTriggerHandler.grantDeeperSensor("));
        assertTrue(diesel.contains("GuideTriggerHandler.needsDeeperSensorGuide(player)"),
                "only track DeeperDarker players who still have deeper_sensor pending (zero raycast cost otherwise)");
        assertTrue(diesel.contains("sampleParticleViewers("));
        // B1 回归：firePending 必须在 getBlockState(sensorPos) 之前校验 getChunkNow 与 canFireSensorNow
        int fireIdx = diesel.indexOf("private static void firePending(");
        int getChunkIdx = diesel.indexOf("getChunkNow(cx, cz)", fireIdx);
        int canFireIdx = diesel.indexOf("DieselSculkRules.canFireSensorNow(", fireIdx);
        int getStateIdx = diesel.indexOf("level.getBlockState(sensorPos)", fireIdx);
        assertTrue(fireIdx > 0 && getChunkIdx > fireIdx && canFireIdx > getChunkIdx && getStateIdx > canFireIdx,
                "firePending must check non-blocking getChunkNow and canFireSensorNow before getBlockState");
        assertTrue(dimblend.experience.compat.cdg.DieselSculkRules.canFireSensorNow(true, true, true, false));
        assertFalse(dimblend.experience.compat.cdg.DieselSculkRules.canFireSensorNow(true, true, false, false));
        assertFalse(dimblend.experience.compat.cdg.DieselSculkRules.canFireSensorNow(true, false, true, false));
        assertTrue(dimblend.experience.compat.cdg.DieselSculkRules.canFireSensorNow(false, true, false, true));
        assertFalse(dimblend.experience.compat.cdg.DieselSculkRules.canFireSensorNow(false, false, false, true),
                "unloaded Sable plot chunk must not trigger blocking getBlockState");
        assertFalse(dimblend.experience.compat.cdg.DieselSculkRules.canFireSensorNow(false, true, false, false),
                "removed/missing Sable sub-level must not activate stale plot coordinates");

        String mixins = readSource("src/main/resources/dimblend_experience.mixins.json");
        assertTrue(mixins.contains("SculkSensorRewardWagonMixin"));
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
