package dimblend.craft.recipe;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

class FilterCoreRecipeTest {

    @Test
    void fabricUsesFourStringsAndOneWool() {
        assertRecipe("fabric_filter_core", List.of(" S ", "SWS", " S "),
                "{\"S\":{\"item\":\"minecraft:string\"},\"W\":{\"tag\":\"minecraft:wool\"}}");
    }

    @Test
    void sandUsesTwoSandTwoGravelAndOneFabricCore() {
        assertRecipe("sand_filter_core", List.of(" S ", "GFG", " S "),
                """
                {"S":{"tag":"c:sands"},"G":{"tag":"c:gravels"},"F":{"item":"yet_another_thirst:fabric_filter_core"}}
                """);
    }

    private static void assertRecipe(String name, List<String> pattern, String key) {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("yet_another_thirst", name);
        RecipeEdit.ModifyRecipeFields rule = RecipeEditRules.edits().stream()
                .filter(RecipeEdit.ModifyRecipeFields.class::isInstance)
                .map(RecipeEdit.ModifyRecipeFields.class::cast)
                .filter(edit -> edit.matchesId(id))
                .findFirst().orElseThrow();
        JsonArray rows = rule.fieldEdits().get("pattern").getAsJsonArray();
        assertEquals(pattern, rows.asList().stream().map(JsonElement::getAsString).toList());
        assertEquals(JsonParser.parseString(key), rule.fieldEdits().get("key"));
        assertEquals(1, rule.fieldEdits().get("result.count").getAsInt());
    }
}
