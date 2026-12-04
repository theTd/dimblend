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
 * 信标重量：只在 Sable 的 {@code sable:super_heavy} 叠加 tag 里加 {@code minecraft:beacon}，
 * 让它落进 {@code data/sable/physics_block_properties/super_heavy.json} 的
 * {@code sable:mass = 4.0}（{@code type=double} 时 8.0），即 <b>4 kpg</b>。
 *
 * <p>Sable 自己那份 tag 是 {@code replace:false} 的叠加表，现有条目是
 * {@code #c:storage_blocks} / {@code #minecraft:anvil} / {@code minecraft:heavy_core}，
 * 信标不在其中任何一条——所以不需要 {@code remove}，纯加一行就够。</p>
 */
class BeaconMassDataTest {

    private static final Path TAG = Path.of("src/main/resources/data/sable/tags/block/super_heavy.json");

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
                "sable:super_heavy 必须保持叠加语义（replace:true 会把 Sable 自带的 storage_blocks/anvil/heavy_core 全抹掉）");
    }

    @Test
    void beaconIsTheOnlyAddedEntry() throws IOException {
        JsonObject tag = tag();
        JsonArray values = tag.getAsJsonArray("values");
        List<String> entries = new ArrayList<>();
        for (var element : values) {
            entries.add(element.getAsString());
        }
        assertEquals(List.of("minecraft:beacon"), entries,
                "这个文件只负责信标；别的方块要么不属于本需求，要么会悄悄改重量表");
        assertFalse(tag.has("remove"), "信标原本不在 super_heavy 里，不需要 remove 条目");
    }
}
