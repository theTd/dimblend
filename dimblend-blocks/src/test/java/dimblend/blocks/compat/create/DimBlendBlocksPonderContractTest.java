package dimblend.blocks.compat.create;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonParser;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;

class DimBlendBlocksPonderContractTest {
    private static final Path JAVA = Path.of("src/main/java/dimblend/blocks");
    private static final Path CREATE = JAVA.resolve("compat/create");
    private static final Path PLUGIN = CREATE.resolve("DimBlendBlocksPonderPlugin.java");
    private static final Path ASSETS = Path.of("src/main/resources/assets/dimblend_blocks");
    private static final Map<String, Integer> SCENES = Map.of(
            "dump_funnel", 4, "dump_gauge", 5,
            "train_ender_chest_basics", 4, "train_ender_chest_locks", 4,
            "train_pressured_tube_basics", 4, "train_pressured_tube_linking", 4);
    private static final Set<String> VANILLA = Set.of("white_concrete", "snow_block", "chest", "lever",
            "spruce_log", "polished_andesite", "redstone_wall_torch", "oak_wall_sign", "rail",
            "polished_basalt", "stripped_dark_oak_log", "spruce_planks", "spruce_slab", "chain",
            "stone_bricks", "iron_block");

    @Test
    void eachStoryboardHasAValidStructureAndOnlyAvailableBlocks() throws IOException {
        var registered = new HashSet<String>();
        var paths = Pattern.compile("addStoryBoard\\([^,]+,\\s*\"logistics/(\\w+)\"").matcher(Files.readString(PLUGIN));
        while (paths.find()) {
            String scene = paths.group(1);
            assertTrue(registered.add(scene), scene);
            CompoundTag tag = read(scene);
            assertEquals(3955, tag.getInt("DataVersion"));
            var size = tag.getList("size", Tag.TAG_INT);
            assertEquals(3, size.size());
            assertTrue(tag.contains("entities", Tag.TAG_LIST));
            assertTrue(tag.getList("entities", Tag.TAG_COMPOUND).isEmpty());
            var palette = tag.getList("palette", Tag.TAG_COMPOUND);
            assertFalse(palette.isEmpty());
            for (var state : palette) {
                String id = ((CompoundTag) state).getString("Name");
                String[] parts = id.split(":");
                assertEquals(2, parts.length, id);
                switch (parts[0]) {
                    case "minecraft" -> assertTrue(VANILLA.contains(parts[1]), id);
                    case "create" -> assertNotNull(getClass().getResource("/assets/create/blockstates/" + parts[1] + ".json"), id);
                    case "dimblend_blocks" -> {
                        assertTrue(Files.exists(ASSETS.resolve("blockstates/" + parts[1] + ".json")), id);
                        assertTrue(scene.startsWith(parts[1])
                                || scene.equals("dump_funnel") && parts[1].equals("dump_belt_funnel"), id);
                    }
                    default -> fail("Optional or unknown static block " + id);
                }
            }
            var occupied = new HashSet<Tag>();
            var blocks = tag.getList("blocks", Tag.TAG_COMPOUND);
            assertFalse(blocks.isEmpty());
            for (var entry : blocks) {
                CompoundTag block = (CompoundTag) entry;
                assertTrue(block.contains("state", Tag.TAG_INT));
                assertTrue(block.getInt("state") >= 0 && block.getInt("state") < palette.size());
                var pos = block.getList("pos", Tag.TAG_INT);
                assertEquals(3, pos.size());
                assertTrue(occupied.add(pos), scene + pos);
                for (int axis = 0; axis < 3; axis++)
                    assertTrue(pos.getInt(axis) >= 0 && pos.getInt(axis) < size.getInt(axis), scene + pos);
            }
        }
        assertEquals(SCENES.keySet(), registered);
    }

    private static CompoundTag read(String scene) throws IOException {
        return NbtIo.readCompressed(ASSETS.resolve("ponder/logistics/" + scene + ".nbt"), NbtAccounter.create(1 << 20));
    }

    private static Map<Integer, CompoundTag> blocks(String scene, String name) throws IOException {
        CompoundTag tag = read(scene);
        var palette = tag.getList("palette", Tag.TAG_COMPOUND);
        var result = new HashMap<Integer, CompoundTag>();
        for (var entry : tag.getList("blocks", Tag.TAG_COMPOUND)) {
            CompoundTag block = (CompoundTag) entry;
            var state = palette.getCompound(block.getInt("state"));
            if (!name.equals(state.getString("Name"))) continue;
            int x = block.getList("pos", Tag.TAG_INT).getInt(0);
            assertNull(result.put(x, block), scene + " repeated " + name);
        }
        return result;
    }

    @Test
    void beltHasCompleteControllerAndIndices() throws IOException {
        var belt = blocks("dump_funnel", "create:belt");
        assertEquals(6, belt.size());
        for (int i = 0; i < belt.size(); i++) {
            var be = belt.get(i).getCompound("nbt");
            assertEquals("create:belt", be.getString("id"));
            assertArrayEquals(new int[]{0, 1, 1}, be.getIntArray("Controller"));
            assertEquals(i == 0, be.getBoolean("IsController"));
            assertEquals(i, be.getInt("Index"));
            assertEquals(belt.size(), be.getInt("Length"));
            assertTrue(be.getFloat("Speed") < 0);
        }
        assertEquals(1, blocks("dump_funnel", "dimblend_blocks:dump_funnel").size());
        assertEquals(1, blocks("dump_funnel", "dimblend_blocks:dump_belt_funnel").size());
    }

    @Test
    void gaugeUsesOneSyntheticCustomPanelWithoutConnections() throws IOException {
        var be = blocks("dump_gauge", "create:factory_gauge").get(3).getCompound("nbt");
        assertEquals("create:factory_panel", be.getString("id"));
        var custom = be.getCompound("CustomPanels");
        assertEquals(Set.of("top_left"), custom.getAllKeys());
        assertEquals("dimblend_blocks:dump_gauge", custom.getString("top_left"));
        var panel = be.getCompound("top_left");
        assertTrue(panel.hasUUID("Freq"));
        assertEquals("00000000-0000-4000-8000-000000000001", panel.getUUID("Freq").toString());
        assertEquals("minecraft:iron_ingot", panel.getCompound("Filter").getString("id"));
        assertEquals(1, panel.getCompound("Filter").getInt("count"));
        assertEquals(13, panel.getInt("FilterAmount"));
        assertTrue(panel.contains("UpTo", Tag.TAG_BYTE));
        assertFalse(panel.getBoolean("UpTo"));
        assertEquals("Dock", panel.getString("RecipeAddress"));
        assertEquals(1, panel.getInt("RecipeOutput"));
        assertTrue(panel.contains("PromiseClearingInterval", Tag.TAG_INT));
        for (String key : Set.of("Targeting", "TargetedBy", "TargetedByLinks", "TargetedByExtra"))
            assertTrue(panel.getList(key, Tag.TAG_COMPOUND).isEmpty());
    }

    @Test
    void trainChestsNeverLoadPartialFrequencyTags() throws IOException {
        for (String suffix : Set.of("basics", "locks")) {
            var chests = blocks("train_ender_chest_" + suffix, "dimblend_blocks:train_ender_chest");
            assertEquals(suffix.equals("locks") ? Set.of(1, 5, 9) : Set.of(1, 9), chests.keySet());
            for (var chest : chests.values()) assertFalse(chest.contains("nbt"));
        }
    }

    @Test
    void tubeEndsAndCasingFollowLocalConnections() throws IOException {
        for (String suffix : Set.of("basics", "linking")) {
            String id = "train_pressured_tube_" + suffix;
            var palette = read(id).getList("palette", Tag.TAG_COMPOUND);
            var tubes = blocks(id, "dimblend_blocks:train_pressured_tube");
            boolean linking = suffix.equals("linking");
            assertEquals(linking ? Set.of(0, 1, 2, 3, 5, 6, 7, 8) : Set.of(2, 3, 4, 5, 6), tubes.keySet());
            tubes.forEach((x, block) -> {
                var props = palette.getCompound(block.getInt("state")).getCompound("Properties");
                boolean east = !linking || tubes.containsKey(x + 1);
                boolean west = !linking || tubes.containsKey(x - 1);
                assertEquals(String.valueOf(east), props.getString("east"));
                assertEquals(String.valueOf(west), props.getString("west"));
                for (String key : Set.of("north", "south", "up", "down")) assertEquals("false", props.getString(key));
                for (String key : Set.of("single_end", "casing")) assertEquals(String.valueOf(east != west), props.getString(key));
            });
        }
    }

    @Test
    void approvedTranslationsAndEnglishStoryboardDefaultsMatch() throws Exception {
        // SHA-256 over sorted UTF-8 key=value lines from approved ponder-copy.json, with a final LF.
        var digests = Map.of(
                "en_us", "9f750049825851a01b79a800abe4376c24ae191b5d82f4dbd7e3753d0481d6ea",
                "zh_cn", "993349059a274704a097b652e272dccfea016816726aac082db90af2d1c6c934",
                "zh_tw", "e158fc016e1126d04c11fc2595b109fe19a96755a0f475992be520c2dd14e812");
        var defaults = new TreeMap<String, String>();
        try (var files = Files.list(CREATE.resolve("ponder"))) {
            for (var path : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                String prefix = null;
                int i = 0;
                for (String line : Files.readAllLines(path)) {
                    if (line.contains("scene.title(")) {
                        String scene = line.split("\"")[1];
                        prefix = "dimblend_blocks.ponder." + scene + ".";
                        i = 0;
                        assertNull(defaults.put(prefix + "header", line.split("\"")[3]));
                    } else if (line.contains(".text(\"")) {
                        String literal = line.substring(line.indexOf(".text(") + 6, line.lastIndexOf('"') + 1);
                        assertNull(defaults.put(prefix + "text_" + ++i, JsonParser.parseString(literal).getAsString()));
                    }
                }
            }
        }
        assertEquals(31, defaults.size());
        SCENES.forEach((scene, n) -> assertTrue(defaults.containsKey("dimblend_blocks.ponder." + scene + ".text_" + n)));
        for (var locale : digests.keySet()) {
            var lang = JsonParser.parseString(Files.readString(ASSETS.resolve("lang/" + locale + ".json"))).getAsJsonObject();
            var translated = lang.keySet().stream().filter(key -> key.startsWith("dimblend_blocks.ponder."))
                    .collect(java.util.stream.Collectors.toSet());
            assertEquals(defaults.keySet(), translated, locale);
            var lines = new StringBuilder();
            defaults.forEach((key, en) -> {
                assertTrue(lang.has(key), key);
                String value = lang.get(key).getAsString();
                if (locale.equals("en_us")) assertEquals(en, value, key);
                lines.append(key).append('=').append(value).append('\n');
            });
            var hash = MessageDigest.getInstance("SHA-256").digest(lines.toString().getBytes(StandardCharsets.UTF_8));
            assertEquals(digests.get(locale), HexFormat.of().formatHex(hash), locale);
        }
    }

    @Test
    void pluginOnlyEntersThroughCreateClientAndGuardsOptionalScenes() throws IOException {
        String common = Files.readString(JAVA.resolve("DimBlendBlocks.java"));
        assertTrue(Pattern.compile("if \\(ModList.get\\(\\).isLoaded\\(\"create\"\\)\\) \\{.*?"
                + "if \\(FMLEnvironment.dist.isClient\\(\\)\\) \\{\\s*dimblend.blocks.compat.create.funnel.DumpFunnelClient.register",
                Pattern.DOTALL).matcher(common).find());
        int registrations = 0;
        try (var files = Files.walk(JAVA)) {
            for (var file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                String source = Files.readString(file);
                if (source.contains("PonderIndex.addPlugin(")) {
                    assertEquals(CREATE.resolve("funnel/DumpFunnelClient.java"), file);
                    registrations += source.split("PonderIndex.addPlugin\\(", -1).length - 1;
                } else if (!file.equals(PLUGIN) && !file.startsWith(CREATE.resolve("ponder"))) {
                    assertFalse(source.contains("net.createmod.ponder.") || source.contains("compat.create.ponder."), file.toString());
                }
            }
        }
        assertEquals(1, registrations);
        String plugin = Files.readString(PLUGIN);
        assertFalse(plugin.contains("codechicken.") || plugin.contains("net.liukrast.") || plugin.contains("compat.rail."));
        var guards = Map.of(
                "ModList.get().isLoaded(\"deployer\")", "GAUGE",
                "ModList.get().isLoaded(\"enderstorage\") && ModList.get().isLoaded(\"sable\")", "CHEST",
                "ModList.get().isLoaded(\"sable\")", "TUBE");
        guards.forEach((guard, item) -> {
            var branches = Pattern.compile("if \\(" + Pattern.quote(guard) + "\\)\\s*\\{([^}]*)}").matcher(plugin);
            assertTrue(branches.find(), item);
            assertTrue(branches.group(1).contains("helper.addStoryBoard(" + item + ","), item);
            assertTrue(branches.find(), item);
            assertTrue(branches.group(1).contains("(" + item), item);
        });
    }
}
