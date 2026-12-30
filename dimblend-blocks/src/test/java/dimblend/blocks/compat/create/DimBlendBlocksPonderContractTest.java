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
    private static final Map<String, Integer> SCENES = Map.ofEntries(
            Map.entry("dump_funnel", 4), Map.entry("dump_gauge", 5),
            Map.entry("train_ender_chest_basics", 4), Map.entry("train_ender_chest_locks", 4),
            Map.entry("train_pressured_tube_basics", 4), Map.entry("train_pressured_tube_linking", 4),
            Map.entry("recipe_filter_capture", 4), Map.entry("recipe_filter_stock_ticker", 4),
            Map.entry("creative_shaft_convert", 4),
            Map.entry("copycat_edit", 3), Map.entry("copycat_hide", 3), Map.entry("copycat_wash", 4),
            Map.entry("solar_panel", 5), Map.entry("isotope_generator", 5));
    /** Scenes shared by several items, with the exact components that must show them. */
    private static final Map<String, Set<String>> SHARED = Map.of(
            "creative_shaft_convert", Set.of("SHAFT", "COGWHEEL"),
            "copycat_edit", Set.of("SLAB", "PANEL", "BEAM", "CLEAN_SLAB", "CLEAN_PANEL"),
            "copycat_hide", Set.of("SLAB", "PANEL", "CLEAN_SLAB", "CLEAN_PANEL"),
            "copycat_wash", Set.of("SLAB", "PANEL"));
    /** Blocks of this module placed in scenes that are not named after them. */
    private static final Map<String, Set<String>> OWN_BLOCKS = Map.of(
            "dump_funnel", Set.of("dump_funnel", "dump_belt_funnel"),
            "creative_shaft_convert", Set.of("creative_shaft"),
            "copycat_edit", Set.of("creative_copycat_slab", "creative_copycat_panel", "creative_copycat_beam"),
            "copycat_hide", Set.of("creative_copycat_slab", "creative_copycat_panel", "creative_copycat_beam"),
            "copycat_wash", Set.of("creative_copycat_slab", "creative_copycat_panel", "creative_clean_copycat_slab"),
            "isotope_generator", Set.of("isotope_generator", "isotope_generator_structural"));
    private static final Pattern STORYBOARD = Pattern.compile(
            "addStoryBoard\\(([^,]+),\\s*\"(logistics|kinetics|copycat|power)/(\\w+)\"");
    private static final Set<String> VANILLA = Set.of("white_concrete", "snow_block", "chest", "lever",
            "spruce_log", "polished_andesite", "redstone_wall_torch", "oak_wall_sign", "rail",
            "polished_basalt", "stripped_dark_oak_log", "spruce_planks", "spruce_slab", "dark_oak_slab", "chain",
            "stone_bricks", "iron_block", "smithing_table", "furnace", "crafting_table");

    @Test
    void eachStoryboardHasAValidStructureAndOnlyAvailableBlocks() throws IOException {
        String plugin = Files.readString(PLUGIN);
        var registered = new HashMap<String, Set<String>>();
        var paths = STORYBOARD.matcher(plugin);
        int storyboards = 0;
        while (paths.find()) {
            storyboards++;
            String scene = paths.group(3);
            boolean first = !registered.containsKey(scene);
            assertTrue(registered.computeIfAbsent(scene, key -> new HashSet<>()).add(paths.group(1)), scene);
            assertEquals(folder(scene), paths.group(2), scene);
            if (!first) continue;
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
                        assertTrue(OWN_BLOCKS.containsKey(scene)
                                ? OWN_BLOCKS.get(scene).contains(parts[1]) : scene.startsWith(parts[1]), id);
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
            long y0Count = blocks.stream()
                    .map(entry -> ((CompoundTag) entry).getList("pos", Tag.TAG_INT).getInt(1))
                    .filter(y -> y == 0)
                    .count();
            assertEquals((long) size.getInt(0) * size.getInt(2), y0Count,
                    scene + " missing full y=0 checkerboard baseplate");
        }
        assertEquals(plugin.split("addStoryBoard\\(", -1).length - 1, storyboards, "Storyboard outside the known folders");
        assertEquals(SCENES.keySet(), registered.keySet());
        registered.forEach((scene, items) -> {
            if (SHARED.containsKey(scene)) assertEquals(SHARED.get(scene), items, scene);
            else assertEquals(1, items.size(), scene);
        });
        assertEquals(Set.of("FILTER"), registered.get("recipe_filter_capture"));
        assertEquals(Set.of("FILTER"), registered.get("recipe_filter_stock_ticker"));
    }

    private static String folder(String scene) {
        return scene.startsWith("copycat_") ? "copycat"
                : scene.equals("creative_shaft_convert") ? "kinetics"
                : scene.equals("solar_panel") || scene.equals("isotope_generator") ? "power" : "logistics";
    }

    private static CompoundTag read(String scene) throws IOException {
        return NbtIo.readCompressed(ASSETS.resolve("ponder/" + folder(scene) + "/" + scene + ".nbt"),
                NbtAccounter.create(1 << 20));
    }

    /** Ponder levels provide no model data, so only {@code ModelDataSection} can draw a copycat. */
    @Test
    void copycatsAreOnlyShownThroughModelDataSections() throws IOException {
        String source = Files.readString(CREATE.resolve("ponder/CreativeCopycatScenes.java"));
        for (String shown : new String[]{"slabs", "panels", "beams", "covers.copy().add(beam)",
                "util.select().fromTo(2, 2, 2, 6, 4, 5)"})
            assertTrue(source.contains("ModelDataSection.show(scene, " + shown + ","), shown);
        var ordinary = Pattern.compile("world\\(\\)\\.show\\w*Section\\w*\\(([^;]*);").matcher(source);
        var others = new HashSet<String>();
        while (ordinary.find()) others.add(ordinary.group(1));
        assertEquals(Set.of("machinery, Direction.DOWN)",
                "util.select().fromTo(0, 1, 4, 8, 1, 4), Direction.DOWN)"), others);
    }

    /** Only upside-down panels and double or top slabs collect grime; clean variants never do. */
    @Test
    void washSceneUsesFramesThatCanGetDirty() throws IOException {
        for (var entry : read("copycat_wash").getList("palette", Tag.TAG_COMPOUND)) {
            CompoundTag state = (CompoundTag) entry;
            var props = state.getCompound("Properties");
            switch (state.getString("Name")) {
                case "dimblend_blocks:creative_copycat_panel" -> assertEquals("down", props.getString("facing"));
                case "dimblend_blocks:creative_copycat_slab" -> assertEquals("double", props.getString("type"));
                default -> { }
            }
        }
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
        // SHA-256 over sorted UTF-8 key=value lines from the approved ponder copy, with a final LF.
        var digests = Map.of(
                "en_us", "92ed5aaf51975741c5b19f949d0e46043955376b0ec0327c75d2852fde71dc64",
                "zh_cn", "ef3b8cfe7f7fd7b6582e34d92debb3af299f987df9e020e875a48732aaf01ae6",
                "zh_tw", "43fe8793fd8bea4b488fe000b374a5bf3d76804f7d4131fb0c2d9a8c9167131b");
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
        assertEquals(71, defaults.size());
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
            // 批次 1229 N15：光伏发电板与同位素发电机思索去掉数值说明，仅保留基本操作说明
            for (String key : translated) {
                if (key.startsWith("dimblend_blocks.ponder.solar_panel.")
                        || key.startsWith("dimblend_blocks.ponder.isotope_generator.")) {
                    assertFalse(lang.get(key).getAsString().matches(".*\\d.*"),
                            locale + " numeric spec not allowed in " + key);
                }
            }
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
                "ModList.get().isLoaded(\"sable\")", "TUBE",
                "ModList.get().isLoaded(\"copycats\")", "SLAB");
        guards.forEach((guard, item) -> {
            var branches = Pattern.compile("if \\(" + Pattern.quote(guard) + "\\)\\s*\\{([^}]*)}").matcher(plugin);
            assertTrue(branches.find(), item);
            assertTrue(branches.group(1).contains("helper.addStoryBoard(" + item + ","), item);
            assertTrue(branches.find(), item);
            assertTrue(branches.group(1).contains("(" + item), item);
        });
        // Copycat blocks only exist with Copycats+, and grime only with the car wash.
        var washing = Pattern.compile("if \\(" + Pattern.quote(
                "ModList.get().isLoaded(\"copycats\") && ModList.get().isLoaded(\"dimblend_carwash\")")
                + "\\)\\s*\\{([^}]*)}").matcher(plugin);
        assertTrue(washing.find());
        assertEquals(2, washing.group(1).split("CreativeCopycatScenes::wash", -1).length - 1);
        assertFalse(washing.find());
        assertEquals(2, plugin.split("CreativeCopycatScenes::wash", -1).length - 1);
        var copycats = Pattern.compile("if \\(" + Pattern.quote("ModList.get().isLoaded(\"copycats\")")
                + "\\)\\s*\\{([^}]*)}").matcher(plugin);
        assertTrue(copycats.find());
        assertEquals(9, copycats.group(1).split("CreativeCopycatScenes::(edit|hide)", -1).length - 1);
        assertEquals(11, plugin.split("CreativeCopycatScenes::", -1).length - 1);
    }
}
