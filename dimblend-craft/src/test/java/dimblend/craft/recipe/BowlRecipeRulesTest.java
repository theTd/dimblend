package dimblend.craft.recipe;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;

class BowlRecipeRulesTest {
    @Test
    void rewritesInputsInPlaceWithoutAddingIdsOrMutatingResources() {
        Map<ResourceLocation, JsonElement> inputs = new LinkedHashMap<>();
        add(inputs, "test:shaped", """
                {"type":"minecraft:crafting_shaped","key":{"B":{"item":"minecraft:bowl"}},
                 "result":{"id":"minecraft:bowl"}}
                """);
        add(inputs, "test:shapeless", """
                {"type":"minecraft:crafting_shapeless","ingredients":[[{"item":"minecraft:bowl"},
                    {"item":"minecraft:stick"}],{"item":"minecraft:bowl"}]}
                """);
        add(inputs, "createlowheated:mixing/minecraft/beetroot_soup", """
                {"type":"create:mixing","ingredients":[{"item":"minecraft:bowl"},{"type":"neoforge:components",
                    "items":"minecraft:bowl","components":{"minecraft:custom_data":{}}}]}
                """);
        add(inputs, "test:unchanged", """
                {"type":"minecraft:smelting","ingredient":{"item":"minecraft:bowl"}}
                """);

        Map<ResourceLocation, JsonElement> rewritten = BowlRecipeRules.rewrite(inputs);
        assertEquals(inputs.keySet().stream().toList(), rewritten.keySet().stream().toList());
        assertEquals(json("{\"B\":{\"tag\":\"c:bowls\"}}"), recipe(rewritten, "test:shaped").get("key"));
        assertEquals(json("{\"id\":\"minecraft:bowl\"}"), recipe(rewritten, "test:shaped").get("result"));
        assertEquals(json("""
                [[{"tag":"c:bowls"},{"item":"minecraft:stick"}],{"tag":"c:bowls"}]
                """), recipe(rewritten, "test:shapeless").get("ingredients"));
        JsonObject mixing = recipe(rewritten, "createlowheated:mixing/minecraft/beetroot_soup");
        assertEquals(json("{\"tag\":\"c:bowls\"}"), mixing.getAsJsonArray("ingredients").get(0));
        assertEquals(recipe(inputs, "createlowheated:mixing/minecraft/beetroot_soup").getAsJsonArray("ingredients").get(1),
                mixing.getAsJsonArray("ingredients").get(1));
        assertSame(recipe(inputs, "test:unchanged"), recipe(rewritten, "test:unchanged"));
        assertEquals(json("{\"B\":{\"item\":\"minecraft:bowl\"}}"), recipe(inputs, "test:shaped").get("key"));
        assertEquals(rewritten, BowlRecipeRules.rewrite(rewritten));
    }

    @Test
    void rewritesExplicitAndDefaultCarriersFromAnyPackAndKeepsEmptyOrOtherCarriers() {
        Map<ResourceLocation, JsonElement> inputs = new LinkedHashMap<>();
        for (String kind : new String[] {"pot", "flex_pot", "stockpot", "flex_stockpot"}) {
            add(inputs, "kaleidoscope_chinesefood:" + kind + "/test", """
                    {"type":"kaleidoscope_cookery:%s","carrier":{"item":"minecraft:bowl"}}
                    """.formatted(kind));
        }
        add(inputs, "test:default_stockpot", """
                {"type":"kaleidoscope_cookery:stockpot","neoforge:conditions":[{"type":"neoforge:true"}]}
                """);
        add(inputs, "test:default_flex_stockpot", "{\"type\":\"kaleidoscope_cookery:flex_stockpot\"}");
        add(inputs, "test:empty", "{\"type\":\"kaleidoscope_cookery:stockpot\",\"carrier\":[]}");
        add(inputs, "test:other", """
                {"type":"kaleidoscope_cookery:pot","carrier":{"item":"minecraft:bucket"}}
                """);
        add(inputs, "kaleidoscope_world_liquor:freezer/pochi_pudding", """
                {"type":"kaleidoscope_world_liquor:freezer","extract_condition":{"item":"minecraft:bowl"}}
                """);

        Map<ResourceLocation, JsonElement> rewritten = BowlRecipeRules.rewrite(inputs);
        assertEquals(inputs.size(), rewritten.size());
        for (String kind : new String[] {"pot", "flex_pot", "stockpot", "flex_stockpot"}) {
            assertBowlTag(recipe(rewritten, "kaleidoscope_chinesefood:" + kind + "/test"), "carrier");
        }
        assertBowlTag(recipe(rewritten, "test:default_stockpot"), "carrier");
        assertBowlTag(recipe(rewritten, "test:default_flex_stockpot"), "carrier");
        assertFalse(recipe(inputs, "test:default_stockpot").has("carrier"));
        assertEquals(recipe(inputs, "test:default_stockpot").get("neoforge:conditions"),
                recipe(rewritten, "test:default_stockpot").get("neoforge:conditions"));
        assertSame(recipe(inputs, "test:empty"), recipe(rewritten, "test:empty"));
        assertSame(recipe(inputs, "test:other"), recipe(rewritten, "test:other"));
        assertBowlTag(recipe(rewritten, "kaleidoscope_world_liquor:freezer/pochi_pudding"), "extract_condition");
    }

    private static void assertBowlTag(JsonObject recipe, String field) {
        assertEquals(json("{\"tag\":\"c:bowls\"}"), recipe.get(field));
    }

    private static JsonObject recipe(Map<ResourceLocation, JsonElement> recipes, String id) {
        return recipes.get(ResourceLocation.parse(id)).getAsJsonObject();
    }

    private static void add(Map<ResourceLocation, JsonElement> recipes, String id, String text) {
        recipes.put(ResourceLocation.parse(id), json(text));
    }

    private static JsonElement json(String text) {
        return JsonParser.parseString(text);
    }
}
