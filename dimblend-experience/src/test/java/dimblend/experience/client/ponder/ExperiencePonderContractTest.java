package dimblend.experience.client.ponder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dimblend.experience.compat.create.conduit.TrainConduitRules;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

/** 思索场景契约：结构文件、注册、三语文案三者一致，且 Ponder 类只留在客户端包内。画面效果仍需实机确认。 */
class ExperiencePonderContractTest {
    private static final String KEY = "dimblend_experience.ponder.";
    private static final List<String> LOCALES = List.of("en_us", "zh_cn", "zh_tw");
    /** 结构路径 → 文本条数。 */
    private static final Map<String, Integer> SCENES = Map.ofEntries(
            Map.entry("water/filter_frame", 5),
            Map.entry("train/coupler_connect", 3),
            Map.entry("train/coupler_release", 4),
            Map.entry("train/searchlight", 4),
            Map.entry("train/observer_blaze", 4),
            Map.entry("engine/diesel_engine_basics", 3),
            Map.entry("engine/diesel_running", 3),
            Map.entry("engine/diesel_overload", 4),
            Map.entry("engine/portable_engine_limit", 4),
            Map.entry("steam/steam_engine_basic_burner", 4),
            Map.entry("steam/steam_engine_overload", 4),
            Map.entry("motor/electric_motor_basics", 4),
            Map.entry("motor/electric_motor_overload", 3),
            Map.entry("water/item_drain_farming", 5),
            Map.entry("water/item_drain_conduit", 3),
            Map.entry("train/steam_whistle_train_horn", 4),
            Map.entry("kinetics/clutch_coupling", 6),
            Map.entry("engine/fuel_cell", 4),
            Map.entry("motor/alternator_regen", 4),
            Map.entry("radio/jukebox_radio", 4),
            Map.entry("starlight/crystalborn_catalyst", 4),
            Map.entry("sculk/sculk_transmitter", 4),
            Map.entry("oil/pumpjack_fracturing", 4),
            Map.entry("oil/pumpjack_anchoring", 4),
            Map.entry("coldsweat/thermolith_modes", 4),
            Map.entry("kinetics/kinetic_safety_rules", 5),
            Map.entry("coldsweat/train_central_hvac", 6));
    /** 除 minecraft / create 外，每个结构只允许出现其注册守卫已保证在场的方块。 */
    private static final Map<String, Set<String>> OPTIONAL_BLOCKS = Map.ofEntries(
            Map.entry("water/filter_frame", Set.of("yet_another_thirst:filter_frame")),
            Map.entry("train/coupler_connect", Set.of("simurail:automatic_coupler")),
            Map.entry("train/coupler_release", Set.of("simurail:automatic_coupler")),
            Map.entry("train/searchlight", Set.of("dndecor:brass_frontlight")),
            Map.entry("train/observer_blaze", Set.of("dndecor:brass_frontlight")),
            Map.entry("engine/diesel_engine_basics", Set.of("createdieselgenerators:diesel_engine")),
            Map.entry("engine/diesel_running", Set.of("createdieselgenerators:diesel_engine",
                    "createdieselgenerators:huge_diesel_engine", "createdieselgenerators:powered_engine_shaft")),
            Map.entry("engine/diesel_overload", Set.of("createdieselgenerators:diesel_engine")),
            Map.entry("engine/portable_engine_limit", Set.of("simulated:red_portable_engine",
                    "simulated:blue_portable_engine", "simurail:physics_bogey")),
            Map.entry("steam/steam_engine_basic_burner", Set.of("createlowheated:basic_burner")),
            Map.entry("steam/steam_engine_overload", Set.of()),
            Map.entry("motor/electric_motor_basics",
                    Set.of("createaddition:electric_motor", "createaddition:creative_energy")),
            Map.entry("motor/electric_motor_overload",
                    Set.of("createaddition:electric_motor", "createaddition:creative_energy")),
            Map.entry("water/item_drain_farming", Set.of()),
            Map.entry("water/item_drain_conduit", Set.of()),
            Map.entry("train/steam_whistle_train_horn", Set.of()),
            Map.entry("kinetics/clutch_coupling", Set.of()),
            Map.entry("engine/fuel_cell", Set.of("createpropulsion:coral_generator")),
            Map.entry("motor/alternator_regen",
                    Set.of("createaddition:alternator", "simurail:physics_bogey")),
            Map.entry("radio/jukebox_radio", Set.of()),
            Map.entry("starlight/crystalborn_catalyst", Set.of("eternal_starlight:crystalborn_catalyst")),
            Map.entry("sculk/sculk_transmitter", Set.of("simurail:physics_bogey")),
            Map.entry("oil/pumpjack_fracturing",
                    Set.of("createdieselgenerators:pumpjack_hole", "createdieselgenerators:pumpjack_crank")),
            Map.entry("oil/pumpjack_anchoring",
                    Set.of("createdieselgenerators:pumpjack_hole")),
            Map.entry("coldsweat/thermolith_modes", Set.of("cold_sweat:thermolith")),
            Map.entry("kinetics/kinetic_safety_rules", Set.of()),
            Map.entry("coldsweat/train_central_hvac", Set.of(
                    "cold_sweat:boiler", "cold_sweat:icebox", "cold_sweat:smokestack",
                    "createfirefightingadd:high_pressure_pump",
                    "dimblend_blocks:train_pressured_tube",
                    "dimblend_blocks:copper_encased_smokestack")));
    /** 既有思索更新所用的全部方块 → 完整属性名（取自运行 jar）；多写、漏写或拼错都会让结构按默认状态加载。 */
    private static final Map<String, Set<String>> BLOCK_PROPERTIES = Map.ofEntries(
            Map.entry("minecraft:snow_block", Set.of()),
            Map.entry("minecraft:white_concrete", Set.of()),
            Map.entry("minecraft:prismarine_bricks", Set.of()),
            Map.entry("minecraft:conduit", Set.of("waterlogged")),
            Map.entry("minecraft:spruce_slab", Set.of("type", "waterlogged")),
            Map.entry("minecraft:lever", Set.of("face", "facing", "powered")),
            Map.entry("minecraft:farmland", Set.of("moisture")),
            Map.entry("minecraft:wheat", Set.of("age")),
            Map.entry("minecraft:jukebox", Set.of("has_record")),
            Map.entry("minecraft:iron_ore", Set.of()),
            Map.entry("minecraft:bedrock", Set.of()),
            Map.entry("minecraft:stone", Set.of()),
            Map.entry("minecraft:redstone_block", Set.of()),
            Map.entry("minecraft:chest", Set.of("facing", "type", "waterlogged")),
            Map.entry("minecraft:hopper", Set.of("enabled", "facing")),
            Map.entry("create:andesite_casing", Set.of()),
            Map.entry("create:railway_casing", Set.of()),
            Map.entry("create:item_drain", Set.of()),
            Map.entry("create:shaft", Set.of("axis", "waterlogged")),
            Map.entry("create:cogwheel", Set.of("axis", "waterlogged")),
            Map.entry("create:powered_shaft", Set.of("axis", "waterlogged")),
            Map.entry("create:clutch", Set.of("axis", "powered")),
            Map.entry("create:creative_motor", Set.of("facing")),
            Map.entry("create:encased_fan", Set.of("facing")),
            Map.entry("create:mechanical_press", Set.of("facing")),
            Map.entry("create:mechanical_pump", Set.of("facing", "waterlogged")),
            Map.entry("create:speedometer", Set.of("axis_along_first", "facing")),
            Map.entry("create:stressometer", Set.of("axis_along_first", "facing")),
            Map.entry("create:analog_lever", Set.of("face", "facing")),
            Map.entry("create:fluid_pipe", Set.of("down", "east", "north", "south", "up", "waterlogged", "west")),
            Map.entry("create:glass_fluid_pipe", Set.of("alt", "axis", "waterlogged")),
            Map.entry("create:fluid_tank", Set.of("bottom", "shape", "top")),
            Map.entry("create:blaze_burner", Set.of("blaze", "facing")),
            Map.entry("create:steam_engine", Set.of("face", "facing", "waterlogged")),
            Map.entry("create:steam_whistle", Set.of("facing", "powered", "size", "wall")),
            Map.entry("create:track", Set.of("shape", "turn", "waterlogged")),
            Map.entry("createdieselgenerators:diesel_engine", Set.of("facing", "powered", "waterlogged")),
            Map.entry("createdieselgenerators:huge_diesel_engine", Set.of("facing", "powered")),
            Map.entry("createdieselgenerators:powered_engine_shaft", Set.of("axis", "waterlogged")),
            Map.entry("createdieselgenerators:pumpjack_hole",
                    Set.of("down", "east", "north", "south", "up", "west")),
            Map.entry("createdieselgenerators:pumpjack_crank", Set.of("facing")),
            Map.entry("simulated:red_portable_engine", Set.of("facing", "lit")),
            Map.entry("simulated:blue_portable_engine", Set.of("facing", "lit")),
            Map.entry("simurail:physics_bogey", Set.of("facing", "inverted", "waterlogged")),
            Map.entry("createlowheated:basic_burner",
                    Set.of("dunswe", "empowered", "facing", "fueled", "lit", "low")),
            Map.entry("createaddition:electric_motor", Set.of("facing", "powered")),
            Map.entry("createaddition:creative_energy", Set.of("facing")),
            Map.entry("createaddition:alternator", Set.of("facing")),
            Map.entry("createpropulsion:coral_generator", Set.of("facing")),
            Map.entry("eternal_starlight:crystalborn_catalyst", Set.of("facing", "lit")),
            Map.entry("minecraft:redstone_wire", Set.of("east", "north", "power", "south", "west")),
            Map.entry("minecraft:redstone_lamp", Set.of("lit")),
            Map.entry("create:large_cogwheel", Set.of("axis", "waterlogged")),
            Map.entry("create:andesite_encased_shaft", Set.of("axis")),
            Map.entry("cold_sweat:thermolith", Set.of("dimblend_mode", "dimblend_suppressed", "facing", "powered")),
            Map.entry("cold_sweat:boiler", Set.of("facing", "lit")),
            Map.entry("cold_sweat:icebox", Set.of("facing", "frosted", "smokestack")),
            Map.entry("cold_sweat:smokestack", Set.of("base", "encased", "end", "facing", "waterlogged")),
            Map.entry("createfirefightingadd:high_pressure_pump", Set.of("facing", "waterlogged")),
            Map.entry("dimblend_blocks:train_pressured_tube",
                    Set.of("casing", "down", "east", "north", "single_end", "south", "up", "west")),
            Map.entry("dimblend_blocks:copper_encased_smokestack", Set.of("base", "end", "facing", "waterlogged")));
    /** 逐一核对属性名的场景：对既有思索的更新。 */
    private static final Set<String> UPDATED_SCENES = Set.of(
            "engine/diesel_engine_basics", "engine/diesel_running", "engine/diesel_overload",
            "engine/portable_engine_limit", "steam/steam_engine_basic_burner", "steam/steam_engine_overload",
            "motor/electric_motor_basics", "motor/electric_motor_overload", "water/item_drain_farming",
            "water/item_drain_conduit", "train/steam_whistle_train_horn", "kinetics/clutch_coupling",
            "engine/fuel_cell", "motor/alternator_regen",
            "radio/jukebox_radio", "starlight/crystalborn_catalyst", "sculk/sculk_transmitter",
            "oil/pumpjack_fracturing", "oil/pumpjack_anchoring",
            "coldsweat/thermolith_modes", "kinetics/kinetic_safety_rules", "coldsweat/train_central_hvac");

    @Test
    void schematicsAreValidGzipStructures() throws IOException {
        for (String scene : SCENES.keySet()) {
            CompoundTag tag = structure(scene);
            assertEquals(3955, tag.getInt("DataVersion"), scene);
            assertTrue(tag.contains("entities", Tag.TAG_LIST), scene);
            assertTrue(tag.getList("entities", Tag.TAG_COMPOUND).isEmpty(), scene);
            var size = tag.getList("size", Tag.TAG_INT);
            assertEquals(3, size.size(), scene);

            var palette = tag.getList("palette", Tag.TAG_COMPOUND);
            assertFalse(palette.isEmpty(), scene);
            var optional = new HashSet<String>();
            for (int i = 0; i < palette.size(); i++) {
                String id = palette.getCompound(i).getString("Name");
                String namespace = id.substring(0, Math.max(0, id.indexOf(':')));
                if (namespace.equals("create")) {
                    String path = "/assets/create/blockstates/" + id.substring(7) + ".json";
                    assertTrue(getClass().getResource(path) != null, scene + " unknown block " + id);
                } else if (!namespace.equals("minecraft")) {
                    optional.add(id);
                }
            }
            assertEquals(OPTIONAL_BLOCKS.get(scene), optional, scene);

            var blocks = tag.getList("blocks", Tag.TAG_COMPOUND);
            assertFalse(blocks.isEmpty(), scene);
            var occupied = new HashSet<Tag>();
            var used = new HashSet<Integer>();
            for (int i = 0; i < blocks.size(); i++) {
                CompoundTag block = blocks.getCompound(i);
                assertTrue(block.contains("state", Tag.TAG_INT), scene);
                int state = block.getInt("state");
                assertTrue(state >= 0 && state < palette.size(), scene + " state " + state);
                used.add(state);
                var pos = block.getList("pos", Tag.TAG_INT);
                assertEquals(3, pos.size(), scene);
                assertTrue(occupied.add(pos), scene + " duplicate " + pos);
                for (int axis = 0; axis < 3; axis++) {
                    assertTrue(pos.getInt(axis) >= 0 && pos.getInt(axis) < size.getInt(axis), scene + pos);
                }
            }
            assertEquals(palette.size(), used.size(), scene + " has unused palette entries");
            long y0Count = blocks.stream()
                    .map(entry -> ((CompoundTag) entry).getList("pos", Tag.TAG_INT).getInt(1))
                    .filter(y -> y == 0)
                    .count();
            assertEquals((long) size.getInt(0) * size.getInt(2), y0Count,
                    scene + " missing full y=0 checkerboard baseplate");
        }
    }

    /** 场景代码里写死的坐标必须真的是对应方块，否则指向与状态切换会静默落空。 */
    @Test
    void sceneAnchorsMatchTheSchematics() throws IOException {
        assertBlock("water/filter_frame", "3,1,3", "yet_another_thirst:filter_frame",
                Map.of("facing", "east", "core", "empty", "reversed", "false"));
        assertBlock("water/filter_frame", "1,1,3", "create:mechanical_pump", Map.of("facing", "east"));
        assertBlock("water/filter_frame", "5,1,3", "create:mechanical_pump", Map.of("facing", "east"));
        for (String scene : List.of("train/coupler_connect", "train/coupler_release")) {
            assertBlock(scene, "4,3,5", "simurail:automatic_coupler", Map.of("facing", "east", "powered", "false"));
            assertBlock(scene, "5,3,5", "simurail:automatic_coupler", Map.of("facing", "west", "powered", "false"));
            assertBlock(scene, "2,2,5", "create:small_bogey", Map.of("axis", "x"));
            assertBlock(scene, "7,2,5", "create:small_bogey", Map.of("axis", "x"));
        }
        for (String scene : List.of("train/searchlight", "train/observer_blaze")) {
            assertBlock(scene, "5,3,5", "dndecor:brass_frontlight",
                    Map.of("facing", "west", "lit", "false", "powered", "false", "rotated", "false", "additive", "top"));
            assertBlock(scene, "6,4,5", "minecraft:lever", Map.of("face", "floor", "powered", "false"));
            assertBlock(scene, "1,1,5", "minecraft:lava", Map.of("level", "0"));
        }
        assertBlock("train/observer_blaze", "8,4,5", "create:blaze_burner", Map.of("blaze", "smouldering"));
        // 北侧朝镜头，只放平铺的红石线，不挡观察者
        assertBlock("train/observer_blaze", "8,4,4", "minecraft:redstone_wire", Map.of("power", "0"));
        assertBlock("train/observer_blaze", "8,4,6", "minecraft:redstone_lamp", Map.of("lit", "false"));
        assertBlock("train/observer_blaze", "9,4,5", "minecraft:redstone_wire", Map.of("power", "0"));
        assertBlock("train/observer_blaze", "10,4,5", "minecraft:redstone_lamp", Map.of("lit", "false"));
    }

    @Test
    void updatedSceneAnchorsMatchTheSchematics() throws IOException {
        for (String scene : List.of("engine/diesel_engine_basics", "engine/diesel_running")) {
            assertBlock(scene, "4,2,2", "createdieselgenerators:diesel_engine", Map.of("facing", "east"));
            assertBlock(scene, "2,2,2", "create:speedometer", Map.of("facing", "up", "axis_along_first", "true"));
            assertBlock(scene, "4,1,3", "create:mechanical_pump", Map.of("facing", "north"));
        }
        assertBlock("engine/diesel_engine_basics", "0,2,2", "createdieselgenerators:diesel_engine", Map.of("facing", "east"));
        assertBlock("engine/diesel_running", "0,2,2", "create:creative_motor", Map.of("facing", "east"));
        // 大型引擎与它推动的传动杆相隔两格
        assertBlock("engine/diesel_running", "2,1,3", "createdieselgenerators:huge_diesel_engine", Map.of("facing", "up"));
        assertBlock("engine/diesel_running", "2,3,3", "createdieselgenerators:powered_engine_shaft", Map.of("axis", "x"));
        assertBlock("engine/diesel_running", "2,5,3", "createdieselgenerators:huge_diesel_engine", Map.of("facing", "down"));
        assertBlock("engine/diesel_overload", "5,2,2", "createdieselgenerators:diesel_engine", Map.of("facing", "east"));
        assertBlock("engine/diesel_overload", "4,2,2", "create:stressometer", Map.of("facing", "up"));

        String portable = "engine/portable_engine_limit";
        assertBlock(portable, "0,2,3", "simulated:red_portable_engine", Map.of("facing", "east", "lit", "false"));
        assertBlock(portable, "2,2,3", "create:clutch", Map.of("axis", "x", "powered", "false"));
        assertBlock(portable, "2,3,3", "minecraft:lever", Map.of("face", "floor", "powered", "false"));
        assertBlock(portable, "4,3,3", "simulated:blue_portable_engine", Map.of("facing", "west"));
        assertBlock(portable, "5,2,3", "simurail:physics_bogey", Map.of("facing", "east", "inverted", "false"));

        String burner = "steam/steam_engine_basic_burner";
        assertBlock(burner, "3,1,2", "createlowheated:basic_burner",
                Map.of("lit", "false", "fueled", "false", "empowered", "false", "low", "none", "dunswe", "0"));
        assertBlock(burner, "2,1,2", "create:encased_fan", Map.of("facing", "east"));
        assertBlock(burner, "2,3,3", "create:steam_engine", Map.of("face", "wall", "facing", "west"));
        assertBlock(burner, "0,3,3", "create:powered_shaft", Map.of("axis", "z"));
        String steam = "steam/steam_engine_overload";
        assertBlock(steam, "3,3,3", "create:steam_engine", Map.of("face", "wall", "facing", "west"));
        assertBlock(steam, "1,3,3", "create:powered_shaft", Map.of("axis", "z"));
        assertBlock(steam, "1,3,4", "create:stressometer", Map.of("facing", "up", "axis_along_first", "false"));
        assertBlock(steam, "4,3,3", "create:fluid_tank", Map.of("top", "true"));

        for (String scene : List.of("motor/electric_motor_basics", "motor/electric_motor_overload")) {
            assertBlock(scene, "1,2,3", "createaddition:electric_motor", Map.of("facing", "east"));
            assertBlock(scene, "1,2,2", "create:analog_lever", Map.of("face", "floor"));
            assertBlock(scene, "1,1,3", "createaddition:creative_energy", Map.of());
        }
        assertBlock("motor/electric_motor_overload", "2,2,3", "create:stressometer", Map.of("facing", "up"));

        String drain = "water/item_drain_farming";
        assertBlock(drain, "4,1,4", "create:item_drain", Map.of());
        assertBlock(drain, "4,1,7", "create:mechanical_pump", Map.of("facing", "north"));
        // 7×7 的四角与分液池同高，且初始都是干的
        for (String corner : List.of("1,1,1", "7,1,1", "1,1,7", "7,1,7")) {
            assertBlock(drain, corner, "minecraft:farmland", Map.of("moisture", "0"));
        }
        for (String crop : List.of("2,2,2", "6,2,3", "3,2,5")) {
            assertBlock(drain, crop, "minecraft:wheat", Map.of("age", "2"));
        }

        // 汽笛装在储罐顶上，且与引擎直接相邻
        String horn = "train/steam_whistle_train_horn";
        assertBlock(horn, "3,2,3", "create:fluid_tank", Map.of("top", "true"));
        assertBlock(horn, "3,3,3", "create:steam_whistle", Map.of("wall", "false", "powered", "false"));
        assertBlock(horn, "4,3,3", "create:steam_engine", Map.of("face", "floor"));
        assertBlock(horn, "2,3,3", "minecraft:lever", Map.of("face", "floor", "powered", "false"));

        // 离合器转速匹配耦合：马达—轴—离合器—轴—大齿轮，离合器正上方是拉杆
        String clutch = "kinetics/clutch_coupling";
        assertBlock(clutch, "0,1,2", "create:creative_motor", Map.of("facing", "east"));
        assertBlock(clutch, "1,1,2", "create:shaft", Map.of("axis", "x", "waterlogged", "false"));
        assertBlock(clutch, "2,1,2", "create:clutch", Map.of("axis", "x", "powered", "false"));
        assertBlock(clutch, "3,1,2", "create:shaft", Map.of("axis", "x", "waterlogged", "false"));
        assertBlock(clutch, "4,1,2", "create:cogwheel", Map.of("axis", "x", "waterlogged", "false"));
        assertBlock(clutch, "2,2,2", "minecraft:lever", Map.of("face", "floor", "facing", "south", "powered", "false"));

        // 燃料电池：储罐 → 动力泵 → 管道 → 燃料电池（coral_generator 朝上）
        String fuelCell = "engine/fuel_cell";
        assertBlock(fuelCell, "1,1,3", "create:fluid_tank", Map.of("bottom", "true", "top", "false"));
        assertBlock(fuelCell, "2,1,3", "create:mechanical_pump", Map.of("facing", "east"));
        assertBlock(fuelCell, "3,1,3", "create:fluid_pipe", Map.of("east", "true", "west", "true"));
        assertBlock(fuelCell, "4,1,3", "createpropulsion:coral_generator", Map.of("facing", "up"));

        // 交流发电机再生制动：轨道上物理转向架正上方贴面朝下的交流发电机
        String alternator = "motor/alternator_regen";
        assertBlock(alternator, "2,1,2", "create:track", Map.of("shape", "xo"));
        assertBlock(alternator, "2,2,2", "simurail:physics_bogey",
                Map.of("facing", "east", "inverted", "false", "waterlogged", "false"));
        assertBlock(alternator, "2,3,2", "createaddition:alternator", Map.of("facing", "down"));

        // 批次 1229 N4：唱片机电台
        String jukebox = "radio/jukebox_radio";
        assertBlock(jukebox, "2,1,2", "minecraft:jukebox", Map.of("has_record", "false"));
        assertBlock(jukebox, "2,2,2", "create:analog_lever", Map.of("face", "floor"));
        assertBlock(jukebox, "1,1,2", "create:analog_lever", Map.of("face", "wall", "facing", "west"));

        // 批次 1229 N4：晶生催化器
        String catalyst = "starlight/crystalborn_catalyst";
        assertBlock(catalyst, "2,1,2", "minecraft:iron_ore", Map.of());
        assertBlock(catalyst, "2,2,2", "eternal_starlight:crystalborn_catalyst",
                Map.of("facing", "up", "lit", "false"));
        assertBlock(catalyst, "3,2,2", "minecraft:redstone_block", Map.of());

        // 批次 1229 N11：幽匿传讯器
        String sculkTx = "sculk/sculk_transmitter";
        assertBlock(sculkTx, "3,1,3", "create:track", Map.of("shape", "xo"));
        assertBlock(sculkTx, "3,2,3", "simurail:physics_bogey",
                Map.of("facing", "east", "inverted", "false", "waterlogged", "false"));
        assertBlock(sculkTx, "3,3,3", "minecraft:chest", Map.of("type", "single"));
        assertBlock(sculkTx, "4,3,3", "minecraft:hopper", Map.of("facing", "west"));

        // 抽油机新变化思索：压裂采油/转速 + 油井锚定/抽油管道
        String pjFrac = "oil/pumpjack_fracturing";
        assertBlock(pjFrac, "3,1,3", "minecraft:bedrock", Map.of());
        assertBlock(pjFrac, "3,2,3", "create:fluid_pipe", Map.of("up", "true", "down", "true"));
        assertBlock(pjFrac, "3,3,3", "create:fluid_pipe", Map.of("up", "true", "down", "true"));
        assertBlock(pjFrac, "3,4,3", "createdieselgenerators:pumpjack_hole", Map.of("east", "true", "west", "true"));
        assertBlock(pjFrac, "2,1,1", "create:creative_motor", Map.of("facing", "east"));
        assertBlock(pjFrac, "3,1,1", "create:speedometer", Map.of("facing", "up", "axis_along_first", "true"));
        assertBlock(pjFrac, "4,1,1", "createdieselgenerators:pumpjack_crank", Map.of("facing", "east"));
        assertBlock(pjFrac, "1,4,3", "create:mechanical_pump", Map.of("facing", "east"));
        assertBlock(pjFrac, "5,4,3", "create:mechanical_pump", Map.of("facing", "east"));

        String pjAnchor = "oil/pumpjack_anchoring";
        assertBlock(pjAnchor, "3,1,3", "minecraft:bedrock", Map.of());
        assertBlock(pjAnchor, "3,2,3", "create:fluid_pipe", Map.of("up", "true", "down", "true"));
        assertBlock(pjAnchor, "3,3,3", "create:fluid_pipe", Map.of("up", "true", "down", "true"));
        assertBlock(pjAnchor, "3,4,3", "createdieselgenerators:pumpjack_hole", Map.of("east", "true", "west", "true"));

        // 批次 1230b：温石、机械动力停机规则、列车集中温控
        assertBlock("coldsweat/thermolith_modes", "2,1,2", "cold_sweat:thermolith",
                Map.of("facing", "east", "powered", "false", "dimblend_mode", "normal", "dimblend_suppressed", "false"));
        assertBlock("coldsweat/thermolith_modes", "2,1,3", "minecraft:lever", Map.of("facing", "north", "powered", "false"));

        assertBlock("kinetics/kinetic_safety_rules", "2,1,2", "create:shaft", Map.of("axis", "x"));
        assertBlock("kinetics/kinetic_safety_rules", "3,1,2", "create:cogwheel", Map.of("axis", "x"));
        assertBlock("kinetics/kinetic_safety_rules", "4,1,2", "create:andesite_encased_shaft", Map.of("axis", "x"));
        assertBlock("kinetics/kinetic_safety_rules", "5,1,2", "create:stressometer", Map.of("facing", "up"));
        assertBlock("kinetics/kinetic_safety_rules", "3,2,3", "create:large_cogwheel", Map.of("axis", "x"));

        assertBlock("coldsweat/train_central_hvac", "1,1,2", "cold_sweat:boiler", Map.of("facing", "south", "lit", "false"));
        assertBlock("coldsweat/train_central_hvac", "2,1,2", "createfirefightingadd:high_pressure_pump", Map.of("facing", "east"));
        assertBlock("coldsweat/train_central_hvac", "4,2,2", "cold_sweat:smokestack", Map.of("facing", "up", "end", "false", "base", "true"));
        assertBlock("coldsweat/train_central_hvac", "6,2,2", "dimblend_blocks:copper_encased_smokestack", Map.of("facing", "up", "end", "false", "base", "true"));
        assertBlock("coldsweat/train_central_hvac", "8,1,2", "cold_sweat:icebox", Map.of("facing", "south", "smokestack", "false"));
    }

    @Test
    void updatedSchematicsUseExactBlockProperties() throws IOException {
        for (String scene : UPDATED_SCENES) {
            var palette = structure(scene).getList("palette", Tag.TAG_COMPOUND);
            for (int i = 0; i < palette.size(); i++) {
                CompoundTag state = palette.getCompound(i);
                assertEquals(BLOCK_PROPERTIES.get(state.getString("Name")),
                        state.getCompound("Properties").getAllKeys(), scene + " " + state);
            }
        }
    }

    /** 只替换两幕失实的上游场景；移除后立刻补上替换幕，任何条目都不会一幕不剩。 */
    @Test
    void onlyTheTwoStaleUpstreamScenesAreReplaced() throws IOException {
        assertTrue(SupplementPonderPlugin.REPLACE_STALE_UPSTREAM_SCENES);
        String plugin = Files.readString(source("SupplementPonderPlugin.java"));
        var removals = Pattern.compile("(?s)if \\(REPLACE_STALE_UPSTREAM_SCENES\\) \\{[^}]*?"
                + "removeUpstreamScene\\((\\w+), (\\w+)\\);\\s*helper\\.addStoryBoard\\((\\w+), \"([\\w/]+)\"").matcher(plugin);
        var replaced = new TreeSet<String>();
        while (removals.find()) {
            assertEquals(removals.group(1), removals.group(2));
            assertEquals(removals.group(1), removals.group(3));
            replaced.add(removals.group(1) + ">" + removals.group(4));
        }
        assertEquals(Set.of("DIESEL_ENGINE>engine/diesel_engine_basics", "ELECTRIC_MOTOR>motor/electric_motor_basics"), replaced);
        assertEquals(2, Pattern.compile("(?m)^\\s+removeUpstreamScene\\(").matcher(plugin).results().count());
        assertEquals(1, Pattern.compile("getRegisteredEntries\\(\\)\\.removeIf").matcher(plugin).results().count());
        for (String constant : List.of("DIESEL_ENGINE =\n            ResourceLocation.fromNamespaceAndPath(\"createdieselgenerators\", \"diesel_engine\")",
                "ELECTRIC_MOTOR =\n            ResourceLocation.fromNamespaceAndPath(\"createaddition\", \"electric_motor\")")) {
            assertTrue(plugin.replace("\r\n", "\n").contains(constant), constant);
        }
        // 2026-12-28：simulated 的旧 portable_engine 幕由 PonderIndexPortableEngineCleanupMixin 摘除，
        // 替换幕不再 orderAfter 一个已被删掉的上游幕
        assertTrue(Pattern.compile("\"engine/portable_engine_limit\", PortableEngineScenes::limit\\);")
                .matcher(plugin).find());
        assertFalse(plugin.contains("orderAfter(\"simulated\""));
        // 替换幕不得再演示红石停机
        var palette = structure("engine/diesel_engine_basics").getList("palette", Tag.TAG_COMPOUND);
        for (int i = 0; i < palette.size(); i++) {
            assertFalse(palette.getCompound(i).getString("Name").matches(".*(lever|redstone|button).*"));
        }
        assertFalse(Files.readString(source("DieselEngineScenes.java")).contains("toggleRedstonePower"));
    }

    /** 存量与消耗可由配置改动，分液池两幕的文案都不写死毫桶数值。 */
    @Test
    void itemDrainCopyNeverHardcodesAmounts() throws IOException {
        for (String locale : LOCALES) {
            var lang = lang(locale);
            int checked = 0;
            for (String key : lang.keySet()) {
                if (key.startsWith(KEY + "item_drain_")) {
                    assertFalse(lang.get(key).getAsString().matches("(?i).*\\d\\s*mB.*"), locale + " " + key);
                    checked++;
                }
            }
            assertEquals(10, checked, locale);
        }
    }

    /** 潮涌核心的结构必须真能通过实机判定：42 格框架齐全、分液池在正下方、内圈只有白名单方块且不浸水。 */
    @Test
    void trainConduitSchematicSatisfiesTheRealRules() throws IOException {
        assertTrue(SupplementPonderPlugin.INCLUDE_ITEM_DRAIN_CONDUIT);
        String scene = "water/item_drain_conduit";
        var blocks = blocks(structure(scene));
        BlockPos core = new BlockPos(4, 4, 4);
        assertBlock(scene, "4,4,4", "minecraft:conduit", Map.of("waterlogged", "false"));
        assertBlock(scene, "4,3,4", "create:item_drain", Map.of());

        assertEquals(42, TrainConduitRules.FRAME_OFFSETS.size());
        for (BlockPos offset : TrainConduitRules.FRAME_OFFSETS) {
            assertBlock(scene, key(core.offset(offset)), "minecraft:prismarine_bricks", Map.of());
        }
        assertEquals(42, blocks.values().stream()
                .filter(state -> state.getString("Name").equals("minecraft:prismarine_bricks")).count());
        var interior = new TreeMap<String, String>();
        for (BlockPos offset : TrainConduitRules.INTERIOR_OFFSETS) {
            CompoundTag state = blocks.get(key(core.offset(offset)));
            if (state != null) {
                interior.put(key(core.offset(offset)), state.getString("Name"));
            }
        }
        assertEquals(Map.of("4,3,4", "create:item_drain", "4,3,3", "create:fluid_pipe", "3,3,3", "create:fluid_pipe"),
                interior);
        for (CompoundTag state : blocks.values()) {
            assertFalse(state.getString("Name").equals("minecraft:water"));
            assertFalse(state.getCompound("Properties").getString("waterlogged").equals("true"));
        }

        // 储罐 → 动力泵 → 管道 → 分液池，逐段相接
        assertBlock(scene, "3,2,0", "create:fluid_tank", Map.of("bottom", "true", "top", "true"));
        assertBlock(scene, "3,2,1", "create:mechanical_pump", Map.of("facing", "south"));
        assertBlock(scene, "2,2,1", "create:cogwheel", Map.of("axis", "z"));
        assertBlock(scene, "3,2,2", "create:glass_fluid_pipe", Map.of("axis", "z"));
        assertBlock(scene, "3,2,3", "create:fluid_pipe", Map.of("north", "true", "up", "true"));
        assertBlock(scene, "3,3,3", "create:fluid_pipe", Map.of("down", "true", "east", "true"));
        assertBlock(scene, "4,3,3", "create:fluid_pipe", Map.of("west", "true", "south", "true"));
        assertFalse(blocks.containsKey("5,4,3"), "the obstruction demo needs an empty interior cell");
    }

    /** 汽笛场景不得出现幽匿类方块或相关说法。 */
    @Test
    void trainHornSceneNeverMentionsSculk() throws IOException {
        for (String locale : LOCALES) {
            var lang = lang(locale);
            int checked = 0;
            for (String key : lang.keySet()) {
                if (key.startsWith(KEY + "steam_whistle_train_horn.")) {
                    String value = lang.get(key).getAsString().toLowerCase(Locale.ROOT);
                    for (String banned : List.of("sculk", "幽匿", "潜声", "潛聲")) {
                        assertFalse(value.contains(banned), locale + " " + key);
                    }
                    checked++;
                }
            }
            assertEquals(5, checked, locale);
        }
        var palette = structure("train/steam_whistle_train_horn").getList("palette", Tag.TAG_COMPOUND);
        for (int i = 0; i < palette.size(); i++) {
            assertFalse(palette.getCompound(i).getString("Name").contains("sculk"));
        }
        assertFalse(Files.readString(source("SteamWhistleScenes.java")).toLowerCase(Locale.ROOT).contains("sculk"));
    }

    @Test
    void couplerScenesNeverShowRedstoneUncoupling() throws IOException {
        for (String scene : List.of("train/coupler_connect", "train/coupler_release")) {
            var palette = structure(scene).getList("palette", Tag.TAG_COMPOUND);
            for (int i = 0; i < palette.size(); i++) {
                String id = palette.getCompound(i).getString("Name");
                assertFalse(id.contains("redstone") || id.contains("lever") || id.contains("button"), scene + " " + id);
            }
        }
        assertFalse(Files.readString(source("CouplerScenes.java")).contains("toggleRedstonePower"));
    }

    @Test
    void everySceneIsRegisteredBehindItsModGuard() throws IOException {
        String plugin = Files.readString(source("SupplementPonderPlugin.java"));
        var guarded = Map.ofEntries(
                Map.entry("ModList.get().isLoaded(\"yet_another_thirst\")", Set.of("FILTER_FRAME>water/filter_frame")),
                Map.entry("ModList.get().isLoaded(\"simurail\")",
                Set.of("COUPLER>train/coupler_connect", "COUPLER>train/coupler_release")),
                Map.entry("ModList.get().isLoaded(\"dndecor\") && ModList.get().isLoaded(\"sable\")",
                Set.of("frontlight>train/searchlight", "frontlight>train/observer_blaze",
                        "BLAZE_BURNER>train/observer_blaze")),
                Map.entry("ModList.get().isLoaded(\"createdieselgenerators\")",
                Set.of("DIESEL_ENGINE>engine/diesel_engine_basics", "diesel>engine/diesel_running",
                        "diesel>engine/diesel_overload", "PUMPJACK_HOLE>oil/pumpjack_fracturing",
                        "PUMPJACK_HOLE>oil/pumpjack_anchoring", "pumpjackPart>oil/pumpjack_fracturing",
                        "pumpjackPart>oil/pumpjack_anchoring")),
                Map.entry("ModList.get().isLoaded(\"createdieselgenerators\") && ModList.get().isLoaded(\"dimblend_blocks\")",
                Set.of("OIL_PIPE>oil/pumpjack_fracturing", "OIL_PIPE>oil/pumpjack_anchoring")),
                Map.entry("ModList.get().isLoaded(\"simulated\") && ModList.get().isLoaded(\"simurail\")",
                Set.of("portable>engine/portable_engine_limit")),
                Map.entry("ModList.get().isLoaded(\"createlowheated\")", Set.of("STEAM_ENGINE>steam/steam_engine_basic_burner")),
                Map.entry("ModList.get().isLoaded(\"create\")",
                Set.of("STEAM_ENGINE>steam/steam_engine_overload", "ITEM_DRAIN>water/item_drain_farming",
                        "CLUTCH>kinetics/clutch_coupling",
                        "SHAFT>kinetics/kinetic_safety_rules",
                        "COGWHEEL>kinetics/kinetic_safety_rules",
                        "LARGE_COGWHEEL>kinetics/kinetic_safety_rules")),
                Map.entry("ModList.get().isLoaded(\"create\") && ModList.get().isLoaded(\"sable\")",
                Set.of("ITEM_DRAIN>water/item_drain_conduit")),
                Map.entry("ModList.get().isLoaded(\"createaddition\")",
                Set.of("ELECTRIC_MOTOR>motor/electric_motor_basics", "ELECTRIC_MOTOR>motor/electric_motor_overload",
                        "ALTERNATOR>motor/alternator_regen")),
                Map.entry("ModList.get().isLoaded(\"createpropulsion\")",
                Set.of("CORAL_GENERATOR>engine/fuel_cell")),
                Map.entry("ModList.get().isLoaded(\"createdieselgenerators\") && ModList.get().isLoaded(\"createaddition\")",
                Set.of("STEAM_WHISTLE>train/steam_whistle_train_horn")),
                Map.entry("ModList.get().isLoaded(\"dimblend_radio\")",
                Set.of("JUKEBOX>radio/jukebox_radio")),
                Map.entry("ModList.get().isLoaded(\"eternal_starlight\")",
                Set.of("CRYSTALBORN_CATALYST>starlight/crystalborn_catalyst")),
                Map.entry("ModList.get().isLoaded(\"deeperdarker\") && ModList.get().isLoaded(\"sable\") && ModList.get().isLoaded(\"simurail\")",
                Set.of("transmitter>sculk/sculk_transmitter")),
                Map.entry("ModList.get().isLoaded(\"cold_sweat\")",
                Set.of("THERMOLITH>coldsweat/thermolith_modes")),
                Map.entry("ModList.get().isLoaded(\"cold_sweat\") && ModList.get().isLoaded(\"create\") && ModList.get().isLoaded(\"sable\") && ModList.get().isLoaded(\"createfirefightingadd\") && ModList.get().isLoaded(\"dimblend_blocks\")",
                Set.of("BOILER>coldsweat/train_central_hvac",
                        "ICEBOX>coldsweat/train_central_hvac",
                        "SMOKESTACK>coldsweat/train_central_hvac")));
        var registered = new TreeSet<String>();
        guarded.forEach((guard, expected) -> {
            var branch = Pattern.compile("(?ms)^ {8}if \\(" + Pattern.quote(guard) + "\\) \\{(.*?)^ {8}\\}").matcher(plugin);
            assertTrue(branch.find(), guard);
            var actual = storyboards(branch.group(1));
            assertEquals(expected, actual, guard);
            registered.addAll(actual);
        });
        assertEquals(registered, storyboards(plugin), "storyboard registered outside a mod guard");
        assertEquals(SCENES.keySet(), registered.stream().map(entry -> entry.substring(entry.indexOf('>') + 1))
                .collect(Collectors.toSet()));
        assertTrue(Pattern.compile("if \\(REGISTER_OBSERVER_BLAZE_ON_BURNER\\) \\{\\s*helper\\.addStoryBoard\\(BLAZE_BURNER,")
                .matcher(plugin).find());
        assertTrue(plugin.contains("Stream.of(\"andesite\", \"brass\", \"copper\", \"gold\", \"industrial\", "
                + "\"iron\", \"netherite\", \"zinc\")"));
    }

    @Test
    void translationsMatchTheApprovedCopyAndTheEnglishDefaults() throws Exception {
        var defaults = new TreeMap<String, String>();
        for (String file : List.of("FilterFrameScenes.java", "CouplerScenes.java", "SearchlightScenes.java",
                "DieselEngineScenes.java", "PortableEngineScenes.java", "SteamEngineScenes.java",
                "ElectricMotorScenes.java", "ItemDrainScenes.java", "SteamWhistleScenes.java", "ClutchScenes.java",
                "FuelCellScenes.java", "AlternatorScenes.java", "JukeboxRadioScenes.java",
                "CrystalbornCatalystScenes.java", "SculkTransmitterScenes.java", "PumpjackScenes.java",
                "ThermolithScenes.java", "KineticRulesScenes.java", "TrainHvacScenes.java")) {
            String scene = null;
            int index = 0;
            var calls = Pattern.compile("scene\\.title\\(\"(\\w+)\", \"([^\"]+)\"\\)|\\.text\\(\"([^\"]+)\"\\)")
                    .matcher(Files.readString(source(file)));
            while (calls.find()) {
                if (calls.group(1) != null) {
                    scene = calls.group(1);
                    index = 0;
                    assertNull(defaults.put(KEY + scene + ".header", calls.group(2)), scene);
                } else {
                    assertNull(defaults.put(KEY + scene + ".text_" + ++index, calls.group(3)), scene);
                }
            }
        }
        var expected = new TreeSet<String>();
        SCENES.forEach((path, texts) -> {
            String prefix = KEY + path.substring(path.indexOf('/') + 1);
            expected.add(prefix + ".header");
            for (int i = 1; i <= texts; i++) {
                expected.add(prefix + ".text_" + i);
            }
        });
        assertEquals(expected, defaults.keySet());

        // 定稿文案的 SHA-256：按键排序的 UTF-8 "key=value" 行，末尾带换行
        var digests = Map.of(
                "en_us", "3208f270e156b7473a83103a492a512a4c6020ac502bff8c3737e016b0429c33",
                "zh_cn", "631483d56d623ab8a7f1caa5808d9e3867600ee7b4692dcbbe847a545ed9e9c8",
                "zh_tw", "da5d96e8bf09d9b9ba1faee8d658626beb7b649f69ab479a5e1b767467068fdf");
        for (var locale : digests.entrySet()) {
            var lang = lang(locale.getKey());
            var actual = new TreeMap<String, String>();
            for (String key : lang.keySet()) {
                if (key.startsWith(KEY)) {
                    actual.put(key, lang.get(key).getAsString());
                }
            }
            assertEquals(expected, actual.keySet(), locale.getKey());
            actual.forEach((key, value) -> assertFalse(value.isBlank(), locale.getKey() + " " + key));
            if (locale.getKey().equals("en_us")) {
                assertEquals(defaults, actual);
            }
            String lines = actual.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue() + "\n")
                    .collect(Collectors.joining());
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(lines.getBytes(StandardCharsets.UTF_8));
            assertEquals(locale.getValue(), HexFormat.of().formatHex(hash), locale.getKey());
        }
    }

    @Test
    void ponderClassesStayInTheClientPackage() throws IOException {
        Path java = moduleRoot().resolve("src/main/java/dimblend/experience");
        Path ponder = java.resolve("client/ponder");
        try (var files = Files.walk(java)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                if (file.startsWith(ponder) || file.equals(java.resolve("client/DimBlendClient.java"))) {
                    continue;
                }
                assertFalse(Files.readString(file).contains("dimblend.experience.client.ponder."), file.toString());
            }
        }
    }

    private static JsonObject lang(String locale) throws IOException {
        return JsonParser.parseString(Files.readString(assets().resolve("lang/" + locale + ".json"))).getAsJsonObject();
    }

    private static Set<String> storyboards(String code) {
        var found = new TreeSet<String>();
        var calls = Pattern.compile("addStoryBoard\\((\\w+), \"([\\w/]+)\"").matcher(code);
        while (calls.find()) {
            found.add(calls.group(1) + ">" + calls.group(2));
        }
        return found;
    }

    private static void assertBlock(String scene, String pos, String id, Map<String, String> properties)
            throws IOException {
        var byPos = blocks(structure(scene));
        assertTrue(byPos.containsKey(pos), scene + " has no block at " + pos);
        assertEquals(id, byPos.get(pos).getString("Name"), scene + " " + pos);
        properties.forEach((key, value) ->
                assertEquals(value, byPos.get(pos).getCompound("Properties").getString(key), scene + " " + pos + " " + key));
    }

    /** "x,y,z" → 方块状态。 */
    private static Map<String, CompoundTag> blocks(CompoundTag tag) {
        var byPos = new HashMap<String, CompoundTag>();
        var blocks = tag.getList("blocks", Tag.TAG_COMPOUND);
        for (int i = 0; i < blocks.size(); i++) {
            var at = blocks.getCompound(i).getList("pos", Tag.TAG_INT);
            byPos.put(at.getInt(0) + "," + at.getInt(1) + "," + at.getInt(2),
                    tag.getList("palette", Tag.TAG_COMPOUND).getCompound(blocks.getCompound(i).getInt("state")));
        }
        return byPos;
    }

    private static String key(BlockPos pos) {
        return pos.getX() + "," + pos.getY() + "," + pos.getZ();
    }

    private static CompoundTag structure(String scene) throws IOException {
        return NbtIo.readCompressed(assets().resolve("ponder/" + scene + ".nbt"), NbtAccounter.create(1 << 20));
    }

    private static Path source(String file) {
        return moduleRoot().resolve("src/main/java/dimblend/experience/client/ponder/" + file);
    }

    private static Path assets() {
        return moduleRoot().resolve("src/main/resources/assets/dimblend_experience");
    }

    /** 测试工作目录随 Gradle 配置可能是模块根、{@code build/} 或仓库根，统一向上定位。 */
    private static Path moduleRoot() {
        for (Path dir = Path.of("").toAbsolutePath(); dir != null; dir = dir.getParent()) {
            for (Path root : List.of(dir, dir.resolve("dimblend-experience"))) {
                if (Files.exists(root.resolve("src/main/resources/dimblend_experience.mixins.json"))) {
                    return root;
                }
            }
        }
        throw new IllegalStateException("dimblend-experience module root not found");
    }
}
