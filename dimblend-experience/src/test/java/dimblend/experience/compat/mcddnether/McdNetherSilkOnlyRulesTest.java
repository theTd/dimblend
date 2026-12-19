package dimblend.experience.compat.mcddnether;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.audit.MixinSourceContractSupport;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

/** Pure-rule + source contract tests for R3-C: mcd_d_nether decorative plants drop only with Silk Touch. */
class McdNetherSilkOnlyRulesTest {

    /** factpack-r3.md §C2 表 A（28 个）+ 边界植物 3 个 = 31 个。 */
    private static final List<String> EXPECTED_PLANTS = List.of(
            "warped_blossom",
            "crimson_sprouts",
            "warped_wart_fluff",
            "nether_wart_fluff",
            "warped_stalk",
            "crimson_stalk",
            "shy_succulent",
            "moonlight_mildew",
            "midnight_mildew",
            "fluorescent_flower",
            "fluorescent_flower_inv",
            "fluorescent_fig",
            "fluorescent_fungus",
            "feeler_flower",
            "frog_flower",
            "fungal_fern",
            "siphon_stalk",
            "nether_wall_flower",
            "bloodthorn_blossom",
            "gaseous_glob",
            "observer_orchids",
            "stoutshroom",
            "red_brush",
            "teal_brush",
            "sporangium",
            "tall_sporangium",
            "warped_filament",
            "crimson_filament",
            "crimson_ivy",
            "moonlight_mould",
            "midnight_mould");

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("mcd_d_nether", path);
    }

    @Test
    void containsExactlyThe31ApprovedDecorativePlants() {
        assertEquals(31, EXPECTED_PLANTS.size());
        assertEquals(31, McdNetherSilkOnlyRules.SILK_ONLY_PLANTS.size());
        for (String path : EXPECTED_PLANTS) {
            ResourceLocation plant = id(path);
            assertTrue(McdNetherSilkOnlyRules.SILK_ONLY_PLANTS.contains(plant), "missing plant id: " + path);
            assertTrue(McdNetherSilkOnlyRules.isSilkOnlyPlant(plant), "expected protected plant: " + path);
        }
        Set<String> actualPaths = McdNetherSilkOnlyRules.SILK_ONLY_PLANTS.stream()
                .map(ResourceLocation::getPath)
                .collect(Collectors.toSet());
        assertEquals(new HashSet<>(EXPECTED_PLANTS), actualPaths, "no missing and no extra block ids");
        assertTrue(McdNetherSilkOnlyRules.SILK_ONLY_PLANTS.stream()
                        .allMatch(loc -> "mcd_d_nether".equals(loc.getNamespace())),
                "every entry must live in the mcd_d_nether namespace");
    }

    @Test
    void nonPlantAndBorderlineExcludedBlocksAreNeverSuppressed() {
        List<String> excluded = List.of(
                // 边界里明确不改的整块疣皮、盆栽、无掉落表藤蔓
                "midnight_wart_block",
                "potted_warped_blossom",
                "potted_crimson_sprouts",
                "warping_vines",
                "warping_vines_plant",
                "warped_wart_hanging",
                // 非植物的建筑/装饰块与雪片层、原版映射块
                "ash",
                "ashy_basalt",
                "warped_trunk",
                "nether_tiles",
                "nether_tile_slab",
                "nether_tile_stairs",
                "red_nether_tiles",
                "blackstone_tiles",
                "polished_netherrack",
                "basalt_tiles",
                "gilded_basalt_tiles",
                "netherite_bars",
                "netherite_chain",
                "netherite_spike");
        for (String path : excluded) {
            ResourceLocation loc = id(path);
            assertFalse(McdNetherSilkOnlyRules.isSilkOnlyPlant(loc), "must not be protected: " + path);
            assertFalse(McdNetherSilkOnlyRules.shouldSuppressDrops(loc, false, false),
                    "excluded block keeps vanilla drops: " + path);
            assertFalse(McdNetherSilkOnlyRules.shouldSuppressDrops(loc, false, true),
                    "excluded block is never touched: " + path);
        }
        // Same path under another namespace, and null inputs, must never match.
        assertFalse(McdNetherSilkOnlyRules.isSilkOnlyPlant(
                ResourceLocation.fromNamespaceAndPath("minecraft", "warped_blossom")));
        assertFalse(McdNetherSilkOnlyRules.isSilkOnlyPlant(null));
        assertFalse(McdNetherSilkOnlyRules.shouldSuppressDrops(null, false, false));
    }

    @Test
    void silkTouchPassesEveryPlantWhileNonSilkBareHandShearsAndEmptyToolBlock() {
        assertFalse(McdNetherSilkOnlyRules.SHEARS_ACCEPTED, "default ruling: only Silk Touch counts, shears do not");
        for (ResourceLocation plant : McdNetherSilkOnlyRules.SILK_ONLY_PLANTS) {
            assertFalse(McdNetherSilkOnlyRules.shouldSuppressDrops(plant, true, false),
                    "Silk Touch must let the plant drop: " + plant);
            assertFalse(McdNetherSilkOnlyRules.shouldSuppressDrops(plant, true, true),
                    "Silk Touch wins even when holding shears: " + plant);
            assertTrue(McdNetherSilkOnlyRules.shouldSuppressDrops(plant, false, false),
                    "non-Silk tool / bare hand / explosion (empty tool) must drop nothing: " + plant);
            assertTrue(McdNetherSilkOnlyRules.shouldSuppressDrops(plant, false, true),
                    "shears without Silk Touch are blocked under the default ruling: " + plant);
        }
    }

    @Test
    void listenerClearsDropsOnlyForListedPlantsWithoutSilkTouch() throws Exception {
        String raw = MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/compat/mcddnether/McdNetherSilkOnlyDrops.java");
        String flat = raw.replaceAll("\\s+", " ");
        assertTrue(flat.contains("@SubscribeEvent(priority = EventPriority.LOWEST)"),
                "listener must run last so it can clear the fully rolled loot");
        assertTrue(flat.contains("BuiltInRegistries.BLOCK.getKey(event.getState().getBlock())"),
                "block id must be matched by registry key, without a compile-time mcd_d_nether dependency");
        assertTrue(flat.contains("McdNetherSilkOnlyRules.isSilkOnlyPlant(blockId)"));
        assertTrue(flat.contains("Registries.ENCHANTMENT") && flat.contains("Enchantments.SILK_TOUCH"),
                "must resolve the Silk Touch enchantment holder from the enchantment registry");
        assertTrue(flat.contains("EnchantmentHelper.getTagEnchantmentLevel(silkTouch, tool) > 0"),
                "Silk Touch lookup must use NeoForge's 1.21.1 getTagEnchantmentLevel");
        assertTrue(flat.contains("tool == null || tool.isEmpty()"), "empty tool (bare hand / explosion) reads as no Silk Touch");
        assertTrue(flat.contains("tool.is(Items.SHEARS)"));
        assertTrue(flat.contains("McdNetherSilkOnlyRules.shouldSuppressDrops(blockId, hasSilkTouch, hasShears)"));
        assertTrue(flat.contains("event.getDrops().clear()"), "blocked plants must drop nothing");

        String dimBlend = MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/DimBlend.java").replaceAll("\\s+", " ");
        int hook = dimBlend.indexOf("McdNetherSilkOnlyDrops::onBlockDrops");
        assertTrue(hook > 0, "DimBlend must register McdNetherSilkOnlyDrops::onBlockDrops");
        assertTrue(dimBlend.substring(Math.max(0, hook - 200), hook).contains("isLoaded(\"mcd_d_nether\")"),
                "registration must be guarded by ModList.isLoaded(\"mcd_d_nether\")");
    }
}