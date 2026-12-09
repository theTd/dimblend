package dimblend.craft.recipe;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.minecraft.resources.ResourceLocation;

import java.util.LinkedHashMap;
import java.util.Map;

public final class BowlRecipeRules {
    private static final JsonPrimitive WOODEN_BOWL = new JsonPrimitive("minecraft:bowl");

    private BowlRecipeRules() {}

    public static Map<ResourceLocation, JsonElement> rewrite(Map<ResourceLocation, JsonElement> recipes) {
        Map<ResourceLocation, JsonElement> rewritten = new LinkedHashMap<>(recipes.size());
        recipes.forEach((id, json) -> rewritten.put(id, rewrite(json)));
        return rewritten;
    }

    private static JsonElement rewrite(JsonElement json) {
        if (!(json instanceof JsonObject recipe) || !(recipe.get("type") instanceof JsonPrimitive type)) {
            return json;
        }
        return switch (type.getAsString()) {
            case "minecraft:crafting_shaped" -> rewriteField(recipe, "key", false, true);
            case "minecraft:crafting_shapeless", "create:mixing" ->
                    rewriteField(recipe, "ingredients", false, false);
            case "kaleidoscope_cookery:pot", "kaleidoscope_cookery:flex_pot" ->
                    rewriteField(recipe, "carrier", false, false);
            case "kaleidoscope_cookery:stockpot", "kaleidoscope_cookery:flex_stockpot" ->
                    rewriteField(recipe, "carrier", true, false);
            case "kaleidoscope_world_liquor:freezer" -> rewriteField(recipe, "extract_condition", false, false);
            default -> json;
        };
    }

    private static JsonObject rewriteField(JsonObject recipe, String field, boolean defaultBowl, boolean shaped) {
        JsonElement original = recipe.get(field);
        if (original == null && !defaultBowl) {
            return recipe;
        }
        JsonElement updated;
        if (shaped && original instanceof JsonObject key) {
            JsonObject newKey = new JsonObject();
            key.entrySet().forEach(entry -> newKey.add(entry.getKey(), rewriteIngredient(entry.getValue())));
            updated = newKey;
        } else {
            updated = original == null ? bowls() : rewriteIngredient(original);
        }
        if (updated.equals(original)) {
            return recipe;
        }
        JsonObject copy = recipe.deepCopy();
        copy.add(field, updated);
        return copy;
    }

    private static JsonElement rewriteIngredient(JsonElement json) {
        if (json instanceof JsonObject ingredient && ingredient.size() == 1
                && WOODEN_BOWL.equals(ingredient.get("item"))) {
            return bowls();
        }
        if (json.isJsonArray()) {
            var result = new com.google.gson.JsonArray();
            json.getAsJsonArray().forEach(value -> result.add(rewriteIngredient(value)));
            return result;
        }
        return json;
    }

    private static JsonObject bowls() {
        JsonObject ingredient = new JsonObject();
        ingredient.addProperty("tag", "c:bowls");
        return ingredient;
    }
}
