package dimblend.experience.compat.cdg;

import com.google.gson.JsonParser;
import com.jesz.createdieselgenerators.content.tools.lighter.LighterState;
import com.mojang.serialization.JsonOps;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.NonNullList;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.fml.loading.LoadingModList;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.SimpleFluidContent;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStreamReader;
import java.util.List;
import java.util.Map;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

class LighterSkinRecipeTest {
    @BeforeAll
    static void bootstrapMinecraft() {
        if (LoadingModList.get() == null) {
            LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        }
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void craftsOneLighterWithNewSkinAndNameAndCopiesOtherComponents() {
        var recipe = new LighterSkinRecipe("", CraftingBookCategory.MISC, new ItemStack(Items.FLINT_AND_STEEL),
                NonNullList.of(Ingredient.EMPTY, Ingredient.of(Items.FLINT_AND_STEEL), Ingredient.of(Items.GLOW_LICHEN)), "sussy");
        var input = new ItemStack(Items.FLINT_AND_STEEL, 2);
        var fuelType = DataComponentType.<SimpleFluidContent>builder().persistent(SimpleFluidContent.CODEC).build();
        var stateType = DataComponentType.<LighterState>builder().persistent(LighterState.CODEC).build();
        var fuel = SimpleFluidContent.copyOf(new FluidStack(Fluids.LAVA, 250));
        input.set(fuelType, fuel);
        input.set(stateType, LighterState.OPEN_IGNITED);
        var cost = Enchantment.constantCost(1);
        var capacity = Holder.direct(new Enchantment(Component.literal("Capacity"),
                Enchantment.definition(HolderSet.direct(), 1, 5, cost, cost, 1, EquipmentSlotGroup.ANY),
                HolderSet.direct(), DataComponentMap.EMPTY));
        input.enchant(capacity, 3);
        input.set(LighterSkinRecipe.LIGHTER_SKIN, "glass");
        input.set(DataComponents.ITEM_NAME, Component.translatable(LighterSkinRecipe.NAME_KEY, "Glass"));
        var oldName = Component.literal("My Lighter");
        input.set(DataComponents.CUSTOM_NAME, oldName);

        var grid = CraftingInput.of(2, 1, List.of(new ItemStack(Items.GLOW_LICHEN), input));
        assertTrue(recipe.matches(grid, null));
        assertFalse(recipe.isSpecial());
        var crafted = recipe.assemble(grid, RegistryAccess.EMPTY);
        var preview = recipe.getResultItem(RegistryAccess.EMPTY);

        assertEquals(1, crafted.getCount());
        assertTrue(crafted.is(Items.FLINT_AND_STEEL));
        assertEquals(fuel, crafted.get(fuelType));
        assertEquals(LighterState.OPEN_IGNITED, crafted.get(stateType));
        assertEquals(3, crafted.getEnchantments().getLevel(capacity));
        assertFalse(crafted.has(DataComponents.CUSTOM_NAME));
        assertEquals("glass", input.get(LighterSkinRecipe.LIGHTER_SKIN));
        assertEquals(oldName, input.getHoverName());
        assertEquals(2, input.getCount());
        for (ItemStack stack : List.of(crafted, preview)) {
            assertEquals("sussy", stack.get(LighterSkinRecipe.LIGHTER_SKIN));
            assertEquals(Component.translatable("item.dimblend_experience.lighter_skin_name", "Sussy"), stack.getHoverName());
        }
        assertTrue(recipe.assemble(CraftingInput.EMPTY, RegistryAccess.EMPTY).isEmpty());
    }

    @Test
    void jsonCodecRoundTripsTheShapelessFieldsAndSkin() {
        var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        var ops = RegistryOps.create(JsonOps.INSTANCE, registries);
        var codec = new LighterSkinRecipe.Serializer().codec().codec();
        var data = JsonParser.parseString("""
                {
                  "skin": "titanium",
                  "group": "test",
                  "category": "misc",
                  "ingredients": [{"item": "minecraft:flint_and_steel"}, {"item": "minecraft:iron_ingot"}],
                  "result": {"id": "minecraft:flint_and_steel"}
                }
                """);
        var recipe = codec.parse(ops, data).getOrThrow();
        assertEquals("test", recipe.getGroup());
        assertEquals(2, recipe.getIngredients().size());
        assertEquals(Component.translatable(LighterSkinRecipe.NAME_KEY, "Titanium"),
                recipe.getResultItem(RegistryAccess.EMPTY).getHoverName());
        assertEquals("titanium", codec.encodeStart(ops, recipe).getOrThrow().getAsJsonObject().get("skin").getAsString());

    }

    @Test
    void packagedRecipesUseTheConfirmedIngredientsAndModConditions() throws IOException {
        var ingredients = Map.ofEntries(
                Map.entry("sussy", "minecraft:glow_lichen"), Map.entry("fire", "minecraft:blaze_powder"),
                Map.entry("heavier", "minecraft:damaged_anvil"), Map.entry("willows", "minecraft:saplings"),
                Map.entry("soul", "minecraft:soul_sand"), Map.entry("creeper", "minecraft:creeper_head"),
                Map.entry("titanium", "createpropulsion:platinum_ingot"), Map.entry("arc", "createaddition:electrum_ingot"),
                Map.entry("glass", "minecraft:glass"), Map.entry("diamond", "minecraft:diamond"),
                Map.entry("dragon", "minecraft:dragon_breath"), Map.entry("obsidian", "minecraft:obsidian"));
        String directory = "/data/dimblend_experience/recipe/lighter_skin/";
        for (var entry : ingredients.entrySet()) {
            String skin = entry.getKey();
            String ingredient = entry.getValue();
            boolean tagIngredient = skin.equals("willows");
            try (var stream = getClass().getResourceAsStream(directory + skin + ".json")) {
                assertNotNull(stream, skin);
                var json = JsonParser.parseReader(new InputStreamReader(stream, UTF_8)).getAsJsonObject();
                assertEquals("dimblend_experience:lighter_skin", json.get("type").getAsString(), skin);
                assertEquals(skin, json.get("skin").getAsString());
                assertEquals("createdieselgenerators:lighter", json.getAsJsonObject("result").get("id").getAsString(), skin);
                var inputs = json.getAsJsonArray("ingredients");
                assertEquals(2, inputs.size(), skin);
                assertEquals("createdieselgenerators:lighter", inputs.get(0).getAsJsonObject().get("item").getAsString(), skin);
                var second = inputs.get(1).getAsJsonObject();
                if (tagIngredient) {
                    assertFalse(second.has("item"), skin);
                    assertEquals(ingredient, second.get("tag").getAsString(), skin);
                } else {
                    assertFalse(second.has("tag"), skin);
                    assertEquals(ingredient, second.get("item").getAsString(), skin);
                }
                var conditions = json.getAsJsonArray("neoforge:conditions").asList().stream().map(condition -> {
                    var object = condition.getAsJsonObject();
                    assertEquals("neoforge:mod_loaded", object.get("type").getAsString(), skin);
                    return object.get("modid").getAsString();
                }).toList();
                String namespace = ingredient.split(":")[0];
                assertEquals(namespace.equals("minecraft") ? List.of("createdieselgenerators")
                        : List.of("createdieselgenerators", namespace), conditions, skin);
            }
        }
    }
}
