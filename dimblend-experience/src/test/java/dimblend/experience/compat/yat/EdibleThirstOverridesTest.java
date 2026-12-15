package dimblend.experience.compat.yat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.compat.yat.EdibleThirstRuleEngine.Kind;
import dimblend.experience.compat.yat.EdibleThirstRuleEngine.Rule;
import java.io.StringReader;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Pins the bundled edible thirst table (batch 1118, I01/I02) and the loader that enforces it.
 * Pure unit test: no game bootstrap needed.
 */
class EdibleThirstOverridesTest {

    private static final Pattern RESOURCE_LOCATION = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

    @Test
    void bundledTableLoadsWithMoreThanOneHundredEightyEntries() {
        EdibleThirstRuleEngine.Table table = EdibleThirstRuleEngine.loadBundled();
        assertTrue(table.size() > 180, "覆盖表应有 180 项以上，实际 " + table.size());
    }

    @Test
    void bundledTableHasUniqueAndWellFormedItemIds() {
        EdibleThirstRuleEngine.Table table = EdibleThirstRuleEngine.loadBundled();
        Set<String> ids = new HashSet<>();
        for (EdibleThirstRuleEngine.Entry entry : table.entries()) {
            assertTrue(RESOURCE_LOCATION.matcher(entry.item()).matches(),
                    "非法 ResourceLocation: " + entry.item());
            assertTrue(ids.add(entry.item()), "重复物品 ID: " + entry.item());
        }
        assertEquals(table.size(), ids.size());
    }

    @Test
    void ruleValuesMatchTheAgreedNumbers() {
        assertEquals(6, EdibleThirstRuleEngine.thirstFor(Kind.DRINK, Rule.A));
        assertEquals(8, EdibleThirstRuleEngine.quenchedFor(Kind.DRINK, Rule.A));
        assertEquals(4, EdibleThirstRuleEngine.thirstFor(Kind.FOOD, Rule.A));
        assertEquals(5, EdibleThirstRuleEngine.quenchedFor(Kind.FOOD, Rule.A));
        assertEquals(3, EdibleThirstRuleEngine.thirstFor(Kind.DRINK, Rule.B));
        assertEquals(4, EdibleThirstRuleEngine.quenchedFor(Kind.DRINK, Rule.B));
        assertEquals(1, EdibleThirstRuleEngine.thirstFor(Kind.FOOD, Rule.C));
        assertEquals(1, EdibleThirstRuleEngine.quenchedFor(Kind.FOOD, Rule.C));
    }

    @Test
    void everyEntryCarriesItsRuleValue() {
        for (EdibleThirstRuleEngine.Entry entry : EdibleThirstRuleEngine.loadBundled().entries()) {
            assertEquals(EdibleThirstRuleEngine.thirstFor(entry.kind(), entry.rule()), entry.thirst(),
                    entry.item() + " 的 thirst 与规则不符");
            assertEquals(EdibleThirstRuleEngine.quenchedFor(entry.kind(), entry.rule()), entry.quenched(),
                    entry.item() + " 的 quenched 与规则不符");
        }
    }

    @Test
    void waterDrinksUseRuleA() {
        assertEntry("minecraft:potion", Kind.DRINK, Rule.A);
        assertEntry("create:builders_tea", Kind.DRINK, Rule.A);
        assertEntry("cold_sweat:filled_waterskin", Kind.DRINK, Rule.A);
        assertEntry("kaleidoscope_world_liquor:tonic_water", Kind.DRINK, Rule.A);
        // 茶壶配方注水（tea_fluid = minecraft:water），原版扫描漏掉了这些数据驱动物品
        assertEntry("kaleidoscope_cookery:barley_tea", Kind.DRINK, Rule.A);
        assertEntry("kaleidoscope_cookery:oolong", Kind.DRINK, Rule.A);
        assertEntry("kaleidoscope_end:chorus_flower_tea", Kind.DRINK, Rule.A);
    }

    @Test
    void stockpotSoupsCountWaterBecauseSoupBaseDefaultsToWater() {
        // kaleidoscope_cookery 的 stockpot/flex_stockpot 不写 soup_base 时默认就是水
        assertEntry("kaleidoscope_cookery:borscht", Kind.FOOD, Rule.A);
        assertEntry("kaleidoscope_cookery:beef_noodle", Kind.FOOD, Rule.A);
        assertEntry("kaleidoscope_cookery:cooked_rice", Kind.FOOD, Rule.A);
        assertEquals(4, EdibleThirstRuleEngine.loadBundled().get("kaleidoscope_cookery:borscht").thirst());
        assertEquals(5, EdibleThirstRuleEngine.loadBundled().get("kaleidoscope_cookery:borscht").quenched());
    }

    @Test
    void activeWaterAndDefaultStockpotResultsUseRuleA() {
        List<String> items = List.of(
                "kaleidoscope_chinesefood:yellow_croaker_soup",
                "kaleidoscope_chinesefood:yellow_croaker_tofu_soup",
                "kaleidoscope_cookery:brown_mushroom_pot_soup",
                "kaleidoscope_cookery:buddha_jumps_over_the_wall",
                "kaleidoscope_cookery:crimson_fungus_pot_soup",
                "kaleidoscope_cookery:dough_drop_soup",
                "kaleidoscope_cookery:four_joy_meatball_soup",
                "kaleidoscope_cookery:red_mushroom_pot_soup",
                "kaleidoscope_cookery:warped_fungus_pot_soup",
                "kaleidoscope_end:dark_dragon_egg_stew",
                "kaleidoscope_end:dragon_egg_custard",
                "kaleidoscope_grilling:potato_beef_stew",
                "kaleidoscope_sculk:boil_sculk_pinapple",
                "kaleidoscope_sculk:pork_ancient_bone_soup",
                "kaleidoscope_sculk:sculk_chicken_stew_block",
                "kaleidoscope_sculk:sculk_fungus_soup",
                "kaleidoscope_sculk:sculk_stew_block",
                "kaleidoscope_twilight:glow_mushroom_pot_soup",
                "kaleidoscope_twilight:lotus_chicken");
        for (String id : items) {
            assertEntry(id, Kind.FOOD, Rule.A);
        }
    }

    @Test
    void activeLavaStockpotResultsUseRuleA() {
        List<String> items = List.of(
                "kaleidoscope_chinesefood:maocai",
                "kaleidoscope_chinesefood:sichuan_boiled_fish",
                "kaleidoscope_chinesefood:sichuan_boiled_pork_slices",
                "kaleidoscope_chinesefood:sichuan_wonton",
                "kaleidoscope_cookery:fearsome_thick_soup",
                "kaleidoscope_cookery:hot_dry_noodles",
                "kaleidoscope_cookery:numbing_spicy_chicken",
                "kaleidoscope_cookery:shengjian_mantou",
                "kaleidoscope_cookery:spicy_blood_stew",
                "kaleidoscope_nether:blaze_soup",
                "kaleidoscope_nether:wither_bone_soup");
        for (String id : items) {
            assertEntry(id, Kind.FOOD, Rule.A);
        }
    }

    @Test
    void conditionalWaterStockpotResultsUseRuleA() {
        List<String> items = List.of(
                "betternether:stalagnate_bowl_apple",
                "betternether:stalagnate_bowl_mushroom",
                "betternether:stalagnate_bowl_wart",
                "kaleidoscope_nether:corn_carrot_pork_rib_soup");
        for (String id : items) {
            assertEntry(id, Kind.FOOD, Rule.A);
        }
    }

    @Test
    void dragonBreathChorusSoupRemainsRuleC() {
        EdibleThirstRuleEngine.Entry entry =
                EdibleThirstRuleEngine.loadBundled().get("kaleidoscope_end:dragon_breath_chorus_soup");
        assertNotNull(entry, "kaleidoscope_end:dragon_breath_chorus_soup 未出现在覆盖表中");
        assertEquals(Kind.FOOD, entry.kind());
        assertEquals(Rule.C, entry.rule());
        assertEquals(1, entry.thirst());
        assertEquals(1, entry.quenched());
    }

    @Test
    void foodBiteHydrationDefaultsToFullRuleValuePerBite() {
        FoodBiteThirstHelper.Hydration full = FoodBiteThirstHelper.computeBiteHydration(4, 5, 3, false);
        assertEquals(4, full.thirst());
        assertEquals(5, full.quenched());
        assertEquals(4, FoodBiteThirstHelper.computeBiteHydration(4, 5, 1, false).thirst());
        assertEquals(5, FoodBiteThirstHelper.computeBiteHydration(4, 5, 1, false).quenched());
    }

    @Test
    void foodBiteHydrationSplitsAcrossBitesWhenEnabled() {
        FoodBiteThirstHelper.Hydration three = FoodBiteThirstHelper.computeBiteHydration(4, 5, 3, true);
        assertEquals(1, three.thirst());
        assertEquals(1, three.quenched());
        FoodBiteThirstHelper.Hydration two = FoodBiteThirstHelper.computeBiteHydration(4, 5, 2, true);
        assertEquals(2, two.thirst());
        assertEquals(2, two.quenched());
        FoodBiteThirstHelper.Hydration four = FoodBiteThirstHelper.computeBiteHydration(4, 5, 4, true);
        assertEquals(1, four.thirst());
        assertEquals(1, four.quenched());
    }

    @Test
    void foodBiteHydrationHandlesZeroAndNegativeInputs() {
        assertEquals(0, FoodBiteThirstHelper.computeBiteHydration(-4, -5, 3, false).thirst());
        assertEquals(0, FoodBiteThirstHelper.computeBiteHydration(-4, -5, 3, false).quenched());
        assertEquals(0, FoodBiteThirstHelper.computeBiteHydration(-4, -5, 3, true).thirst());
        assertEquals(0, FoodBiteThirstHelper.computeBiteHydration(-4, -5, 3, true).quenched());
        assertEquals(0, FoodBiteThirstHelper.computeBiteHydration(0, 0, 3, true).thirst());
        assertEquals(0, FoodBiteThirstHelper.computeBiteHydration(0, 0, 3, true).quenched());
        // 非正整数口数按一口整份处理
        assertEquals(4, FoodBiteThirstHelper.computeBiteHydration(4, 5, 0, true).thirst());
        assertEquals(5, FoodBiteThirstHelper.computeBiteHydration(4, 5, 0, true).quenched());
        assertEquals(4, FoodBiteThirstHelper.computeBiteHydration(4, 5, -3, true).thirst());
        assertEquals(5, FoodBiteThirstHelper.computeBiteHydration(4, 5, -3, true).quenched());
        // 向下取整、余数舍弃：1/1 均到 3 口每口为 0/0，不会反向超量补水
        assertEquals(0, FoodBiteThirstHelper.computeBiteHydration(1, 1, 3, true).thirst());
        assertEquals(0, FoodBiteThirstHelper.computeBiteHydration(1, 1, 3, true).quenched());
    }

    @Test
    void fruitsAndFruitFoodsUseRuleC() {
        assertEntry("minecraft:apple", Kind.FOOD, Rule.C);
        assertEntry("minecraft:melon_slice", Kind.FOOD, Rule.C);
        assertEntry("minecraft:glow_berries", Kind.FOOD, Rule.C);
        assertEntry("minecraft:sweet_berries", Kind.FOOD, Rule.C);
        assertEntry("minecraft:chorus_fruit", Kind.FOOD, Rule.C);
        assertEntry("kaleidoscope_tavern:grape", Kind.FOOD, Rule.C);
        // 有水果配料的加工品同样算 C（水果派、水果蛋糕、果汁冰淇淋等）
        assertEntry("biomeswevegone:green_apple_pie", Kind.FOOD, Rule.C);
        assertEntry("biomeswevegone:blueberry_pie", Kind.FOOD, Rule.C);
        assertEntry("atmospheric:passion_fruit_tart", Kind.FOOD, Rule.C);
        assertEntry("create:honeyed_apple", Kind.FOOD, Rule.C);
    }

    @Test
    void fruitDrinksWithoutWaterUseRuleB() {
        assertEntry("kaleidoscope_tavern:wine", Kind.DRINK, Rule.B);
        assertEntry("kaleidoscope_tavern:sweet_berry_wine", Kind.DRINK, Rule.B);
        assertEntry("kaleidoscope_dim_wine:chorus_cognac", Kind.DRINK, Rule.B);
        assertEntry("dndesires:strawberry_milkshake", Kind.DRINK, Rule.B);
        assertEntry("dndesires:glowberry_milkshake", Kind.DRINK, Rule.B);
    }

    @Test
    void unmatchedEdiblesAreNotOverridden() {
        // 既没有水也没有水果：不在表内，保留 YAT 配置值（未配置则保持无值）
        List<String> untouched = List.of(
                "minecraft:cooked_beef",
                "minecraft:beef",
                "minecraft:bread",
                "minecraft:milk_bucket",
                "minecraft:honey_bottle",
                "minecraft:potato",
                "minecraft:carrot",
                "minecraft:beetroot",
                "minecraft:cookie",
                "minecraft:pumpkin_pie",
                "kaleidoscope_cookery:baozi",
                "kaleidoscope_cookery:mantou");
        EdibleThirstRuleEngine.Table table = EdibleThirstRuleEngine.loadBundled();
        for (String id : untouched) {
            assertFalse(table.contains(id), id + " 未命中 A/B/C，不应出现在覆盖表中");
        }
    }

    @Test
    void loaderRejectsDuplicateEntries() {
        String json = table(
                entry("minecraft:apple", "food", "C", 1, 1),
                entry("minecraft:apple", "food", "C", 1, 1));
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> EdibleThirstRuleEngine.load(new StringReader(json)));
        assertTrue(error.getMessage().contains("Duplicate") || error.getMessage().contains("重复"),
                error.getMessage());
    }

    @Test
    void loaderRejectsValuesThatContradictTheRule() {
        String json = table(entry("minecraft:apple", "food", "C", 2, 2));
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> EdibleThirstRuleEngine.load(new StringReader(json)));
        assertTrue(error.getMessage().contains("minecraft:apple"), error.getMessage());
    }

    @Test
    void loaderRejectsRuleAndKindMismatch() {
        assertThrows(IllegalArgumentException.class,
                () -> EdibleThirstRuleEngine.load(new StringReader(table(entry("minecraft:apple", "food", "B", 3, 4)))));
        assertThrows(IllegalArgumentException.class,
                () -> EdibleThirstRuleEngine.load(new StringReader(table(entry("minecraft:potion", "drink", "C", 1, 1)))));
    }

    @Test
    void loaderRejectsInvalidItemIdsAndUnknownEnums() {
        assertThrows(IllegalArgumentException.class,
                () -> EdibleThirstRuleEngine.load(new StringReader(table(entry("Minecraft:Apple", "food", "C", 1, 1)))));
        assertThrows(IllegalArgumentException.class,
                () -> EdibleThirstRuleEngine.load(new StringReader(table("{\"item\": \"minecraft:apple\", \"kind\": \"food\"}"))));
        assertThrows(IllegalArgumentException.class,
                () -> EdibleThirstRuleEngine.load(new StringReader(table(entry("minecraft:apple", "snack", "C", 1, 1)))));
        assertThrows(IllegalArgumentException.class,
                () -> EdibleThirstRuleEngine.load(new StringReader("{\"format\": 2, \"entries\": []}")));
    }

    private static void assertEntry(String item, Kind kind, Rule rule) {
        EdibleThirstRuleEngine.Entry entry = EdibleThirstRuleEngine.loadBundled().get(item);
        assertNotNull(entry, item + " 未出现在覆盖表中");
        assertEquals(kind, entry.kind(), item + " 的 kind");
        assertEquals(rule, entry.rule(), item + " 的 rule");
        assertEquals(EdibleThirstRuleEngine.thirstFor(kind, rule), entry.thirst(), item + " 的 thirst");
        assertEquals(EdibleThirstRuleEngine.quenchedFor(kind, rule), entry.quenched(), item + " 的 quenched");
    }

    private static String table(String... entries) {
        return "{\"format\": 1, \"entries\": [" + String.join(",", entries) + "]}";
    }

    private static String entry(String item, String kind, String rule, int thirst, int quenched) {
        return "{\"item\": \"" + item + "\", \"kind\": \"" + kind + "\", \"rule\": \"" + rule
                + "\", \"thirst\": " + thirst + ", \"quenched\": " + quenched + "}";
    }
}
