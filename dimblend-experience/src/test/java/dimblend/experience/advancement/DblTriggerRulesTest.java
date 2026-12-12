package dimblend.experience.advancement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

class DblTriggerRulesTest {
    @Test
    void hornRecognizesSameAndNextTwoTicks() {
        PullRingHornTracker tracker = new PullRingHornTracker();
        UUID player = UUID.randomUUID();
        tracker.recordPull(player, 100L);
        assertTrue(tracker.wasPulledRecently(player, 100L, 2L));
        assertTrue(tracker.wasPulledRecently(player, 101L, 2L));
        assertTrue(tracker.wasPulledRecently(player, 102L, 2L));
        assertFalse(tracker.wasPulledRecently(player, 103L, 2L));
        assertFalse(tracker.wasPulledRecently(player, 99L, 2L));
        assertFalse(tracker.wasPulledRecently(UUID.randomUUID(), 100L, 2L));
    }

    @Test
    void hornTrackerCapsItsSizeAndEvictsTheLeastRecentPull() {
        PullRingHornTracker tracker = new PullRingHornTracker();
        UUID oldest = new UUID(0, 0);
        UUID refreshed = new UUID(0, 1);
        for (int i = 0; i < PullRingHornTracker.MAX_PLAYERS; i++) {
            tracker.recordPull(new UUID(0, i), 100L);
        }
        tracker.recordPull(refreshed, 101L);
        tracker.recordPull(new UUID(0, PullRingHornTracker.MAX_PLAYERS), 102L);
        assertEquals(PullRingHornTracker.MAX_PLAYERS, tracker.size());
        assertFalse(tracker.wasPulledRecently(oldest, 102L, 2L));
        assertTrue(tracker.wasPulledRecently(refreshed, 102L, 2L));
    }

    @Test
    void onlyDistinctSaberStylesAndRgbColorsCount() {
        Set<DblInventoryAdvancements.SaberVariant> variants = new HashSet<>();
        ResourceLocation brass = ResourceLocation.parse("create_sabers:brass_saber");
        DblInventoryAdvancements.addSaberVariant(variants, brass, null);
        DblInventoryAdvancements.addSaberVariant(variants, brass, null);
        DblInventoryAdvancements.addSaberVariant(variants, brass, 0x00123456);
        DblInventoryAdvancements.addSaberVariant(variants, brass, 0xFF123456);
        DblInventoryAdvancements.addSaberVariant(variants, brass, 0x00654321);
        assertEquals(3, variants.size(), "different RGB values and the undyed variant each count");
        DblInventoryAdvancements.addSaberVariant(variants, ResourceLocation.parse("create_sabers:zinc_saber"), null);
        DblInventoryAdvancements.addSaberVariant(variants, ResourceLocation.parse("minecraft:iron_sword"), null);
        assertEquals(4, variants.size(), "vanilla swords do not count");
        assertFalse(DblInventoryAdvancements.meetsSaberRequirement(variants.size()));

        DblInventoryAdvancements.addSaberVariant(
                variants, ResourceLocation.parse("create_sabers:brass_saber_galaxy"), 0x00123456);
        assertEquals(5, variants.size());
        assertTrue(DblInventoryAdvancements.meetsSaberRequirement(variants.size()));
    }

    @Test
    void coloredWineUsesExactlyTheSixteenCocktailIngredientTags() {
        Set<String> colors = Set.of("aqua", "black", "blue", "dark_aqua", "dark_blue", "dark_gray",
                "dark_green", "dark_purple", "dark_red", "gold", "gray", "green", "light_purple",
                "red", "white", "yellow");
        Set<String> expected = colors.stream()
                .map(color -> "kaleidoscope_tavern:cocktail_ingredient_" + color)
                .collect(Collectors.toSet());
        assertEquals(16, DblInventoryAdvancements.COLORED_WINE_TAGS.size());
        assertEquals(expected, DblInventoryAdvancements.COLORED_WINE_TAGS.stream()
                .map(tag -> tag.location().toString())
                .collect(Collectors.toSet()));
    }

    @Test
    void bottledWineFallbackKeepsGrapesPotionsAndLooseItemsOut() {
        // 酒馆微醺表不可用时的回落口径：可放置 + 非药水 + 命中某个 cocktail tag。
        assertTrue(DblInventoryAdvancements.fallbackBottledWine(true, false, true));
        assertFalse(DblInventoryAdvancements.fallbackBottledWine(true, true, true),
                "药水不是酒");
        assertFalse(DblInventoryAdvancements.fallbackBottledWine(false, false, true),
                "crimson_grape 是普通物品（不可放置），不得点亮「喝车不开酒」");
        assertFalse(DblInventoryAdvancements.fallbackBottledWine(true, false, false));
    }

    @Test
    void vinegarIsExplicitlyExcludedFromTheWinePredicate() {
        // 酒馆微醺表里也有醋；用户锁定口径是「排醋」。
        assertTrue(DblInventoryAdvancements.isVinegarId(
                ResourceLocation.parse("kaleidoscope_tavern:vinegar")));
        assertFalse(DblInventoryAdvancements.isVinegarId(
                ResourceLocation.parse("kaleidoscope_tavern:brandy")));
    }

    @Test
    void cleaningRequiresWaterBucketWetSpongeOrNozzleController() {
        assertTrue(DblCarwashCriteria.isWashTool(ResourceLocation.parse("minecraft:water_bucket")));
        assertTrue(DblCarwashCriteria.isWashTool(ResourceLocation.parse("minecraft:wet_sponge")));
        assertTrue(DblCarwashCriteria.isWashTool(
                ResourceLocation.parse("createfirefightingadd:handheld_nozzle_controller")));
        assertFalse(DblCarwashCriteria.isWashTool(ResourceLocation.parse("minecraft:sponge")));
        assertFalse(DblCarwashCriteria.isWashTool(ResourceLocation.parse("minecraft:bucket")));
    }

    @Test
    void carwashAwardOnlyReachesPlayersNearTheCleanedCarriage() {
        double bucketCap = DblCarwashCriteria.MAX_AWARD_DISTANCE;
        assertTrue(DblCarwashCriteria.isWithinAwardDistance(0.0, bucketCap), "站在车架上必然在圈内");
        assertTrue(DblCarwashCriteria.isWithinAwardDistance(bucketCap * bucketCap, bucketCap),
                "恰好压在半径上仍算在场");
        assertFalse(DblCarwashCriteria.isWithinAwardDistance(bucketCap * bucketCap + 1.0, bucketCap),
                "超出半径一点点就不算");
        assertFalse(DblCarwashCriteria.isWithinAwardDistance(500.0 * 500.0, bucketCap),
                "世界另一头的玩家不能因为远处的一次清洗点亮「哦 她真漂亮」");

        // 喷淋水枪按弹道射程放行（addon 默认锥形 50 格），但仍拒绝超出射程的「碰巧最近」。
        double nozzleCap = DblCarwashCriteria.MAX_NOZZLE_AWARD_DISTANCE;
        assertTrue(nozzleCap > bucketCap, "水枪射程必须比贴身清洗宽");
        assertTrue(DblCarwashCriteria.isWithinAwardDistance(50.0 * 50.0, nozzleCap),
                "默认锥形射程内对着车架喷水必须计入");
        assertFalse(DblCarwashCriteria.isWithinAwardDistance(nozzleCap * nozzleCap + 1.0, nozzleCap));
        assertFalse(DblCarwashCriteria.isWithinAwardDistance(500.0 * 500.0, nozzleCap),
                "水枪也不能把 500 格外的玩家算成在场");
    }
}
