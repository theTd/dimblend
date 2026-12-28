package dimblend.craft.gametest;

import java.util.List;

import dimblend.craft.DimblendCraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@PrefixGameTestTemplate(false)
public final class Batch1207RecipeGameTests {
    @GameTest(template = "empty", templateNamespace = "dimblend_craft", batch = "batch_1207")
    public static void filledMapCraftsAnEmptyMap(GameTestHelper helper) {
        String id = "dimblend_craft:empty_map_from_filled_map";
        CraftingRecipe recipe = recipe(helper, id);
        ItemStack filled = new ItemStack(Items.FILLED_MAP);
        filled.set(DataComponents.MAP_ID, new MapId(1));
        CraftingInput input = CraftingInput.of(1, 1, List.of(filled));
        helper.assertTrue(recipe.matches(input, helper.getLevel()), "filled map must match the clearing recipe");
        ItemStack result = recipe.assemble(input, helper.getLevel().registryAccess());
        helper.assertTrue(result.is(Items.MAP) && result.getCount() == 1 && !result.has(DataComponents.MAP_ID),
                "the result must be one empty map without the input map's ID");
        DimblendCraft.LOGGER.info("[配方] GameTest {}：1 张已探索地图 → 1 张空地图", id);
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "dimblend_craft", batch = "batch_1207")
    public static void pumpjackHoleUsesCounterweightRecipe(GameTestHelper helper) {
        String id = "createdieselgenerators:crafting/pumpjack_hole";
        CraftingRecipe recipe = recipe(helper, id);
        ItemStack chain = new ItemStack(Items.CHAIN);
        CraftingInput input = CraftingInput.of(3, 3, List.of(
                chain, stack("create:sturdy_sheet"), chain,
                chain, stack("create:copper_casing"), chain,
                chain, stack("create:fluid_pipe"), chain));
        helper.assertTrue(recipe.matches(input, helper.getLevel()), "pumpjack hole must match cSc / cCc / cPc");
        helper.assertTrue(recipe.assemble(input, helper.getLevel().registryAccess())
                        .is(stack("createdieselgenerators:pumpjack_hole").getItem()),
                "the counterweight recipe must produce the pumpjack hole");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "dimblend_craft", batch = "batch_1207")
    public static void gateRemovesAllGatedRecipesByDefault(GameTestHelper helper) {
        // 2026-12-28 批次 1228：目标由 3 条扩至 5 条（新增离心离合器 / 飞轮离合器上游配方）。
        for (String item : List.of("create_connected:shear_pin", "create_connected:overstress_clutch",
                "create_connected:kinetic_bridge", "create_connected:centrifugal_clutch",
                "create_connected:freewheel_clutch")) {
            stack(item);
        }
        for (String id : List.of("create:cutting/shaft", "create_connected:crafting/kinetics/overstress_clutch",
                "create_connected:crafting/kinetics/kinetic_bridge",
                "create_connected:crafting/kinetics/centrifugal_clutch",
                "create_connected:crafting/kinetics/freewheel_clutch")) {
            helper.assertTrue(helper.getLevel().getRecipeManager().byKey(ResourceLocation.parse(id)).isEmpty(),
                    "default-off recipe gate must remove " + id);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "dimblend_craft", batch = "batch_1207")
    public static void reinforcedIceRecipeUsesFragileIce(GameTestHelper helper) {
        CraftingRecipe recipe = recipe(helper, "eternal_starlight:reinforced_ice");
        ItemStack glacite = stack("eternal_starlight:glacite_shard");
        ItemStack ice = stack("dimblend_blocks:fragile_ice");
        CraftingInput fragile = reinforcedIceInput(glacite, ice);
        CraftingInput natural = reinforcedIceInput(glacite, new ItemStack(Items.ICE));
        helper.assertTrue(recipe.matches(fragile, helper.getLevel()), "fragile ice must craft reinforced ice");
        helper.assertFalse(recipe.matches(natural, helper.getLevel()), "natural ice must no longer match");
        var result = recipe.assemble(fragile, helper.getLevel().registryAccess());
        helper.assertTrue(result.is(stack("eternal_starlight:reinforced_ice").getItem()) && result.getCount() == 8,
                "the recipe must still produce eight reinforced ice");
        helper.assertTrue(helper.getLevel().getRecipeManager()
                        .byKey(ResourceLocation.withDefaultNamespace("packed_ice")).isEmpty(),
                "the swap must not restore the removed packed ice recipe");
        helper.succeed();
    }

    private static CraftingInput reinforcedIceInput(ItemStack glacite, ItemStack ice) {
        return CraftingInput.of(3, 3, List.of(glacite, ice, glacite, ice, ice, ice, glacite, ice, glacite));
    }

    private static CraftingRecipe recipe(GameTestHelper helper, String id) {
        var recipe = helper.getLevel().getRecipeManager().byKey(ResourceLocation.parse(id))
                .orElseThrow(() -> new IllegalStateException("Missing recipe " + id)).value();
        return (CraftingRecipe) recipe;
    }

    private static ItemStack stack(String id) {
        return new ItemStack(BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(id))
                .orElseThrow(() -> new IllegalStateException("Missing item " + id)));
    }

    private Batch1207RecipeGameTests() {
    }
}
