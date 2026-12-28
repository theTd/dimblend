package dimblend.experience.compat.sable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

/**
 * 蓄电池（{@code createaddition:modular_accumulator}）重量：在 Sable 的
 * {@code sable:super_light} 叠加 tag 里加一行，让它落进
 * {@code data/sable/physics_block_properties/super_light.json} 的 {@code sable:mass = 0.25}
 * （{@code type=double} 时 0.5），即 <b>0.25 kpg</b>；simulated 的
 * {@code BlockPropertiesTooltip} 会自动把它标成「很轻 (0.25 kpg)」。
 *
 * <p>Sable 自己的那份 tag 是 {@code replace:false} 的叠加表，蓄电池不在其中，纯加一行即可。</p>
 */
class AccumulatorMassDataTest {

    private static final Path TAG = Path.of("src/main/resources/data/sable/tags/block/super_light.json");

    private static JsonObject tag() throws IOException {
        Path module = Path.of("").toAbsolutePath();
        Path path = module.resolve(TAG);
        if (!Files.exists(path)) {
            path = module.resolve("dimblend-experience").resolve(TAG);
        }
        assertTrue(Files.exists(path), "missing " + TAG);
        return JsonParser.parseString(Files.readString(path)).getAsJsonObject();
    }

    @Test
    void tagIsAdditive() throws IOException {
        JsonObject tag = tag();
        assertTrue(tag.has("replace"), "must state replace explicitly");
        assertFalse(tag.get("replace").getAsBoolean(),
                "sable:super_light 必须保持叠加语义（replace:true 会把 Sable 自带的羊毛/玻璃板等全抹掉）");
    }

    @Test
    void accumulatorIsListed() throws IOException {
        JsonObject tag = tag();
        JsonArray values = tag.getAsJsonArray("values");
        List<String> entries = new ArrayList<>();
        boolean optionalEntry = false;
        for (var element : values) {
            if (element.isJsonPrimitive()) {
                entries.add(element.getAsString());
            } else if (element.isJsonObject()) {
                JsonObject object = element.getAsJsonObject();
                assertTrue(object.has("id"), "object entry must carry id");
                String id = object.get("id").getAsString();
                entries.add(id);
                if ("createaddition:modular_accumulator".equals(id)
                        && object.has("required")
                        && !object.get("required").getAsBoolean()) {
                    optionalEntry = true;
                }
            }
        }
        assertEquals(List.of("createaddition:modular_accumulator"), entries,
                "这个文件只负责蓄电池；别的方块要么不属于本需求，要么会悄悄改重量表");
        assertTrue(optionalEntry, "蓄电池条目应使用 {id, required:false} 可选形式，createaddition 缺席时不报错");
        assertFalse(tag.has("remove"), "蓄电池原本不在 super_light 里，不需要 remove 条目");
    }
}