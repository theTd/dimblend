package dimblend.blocks.oil;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashSet;
import java.util.Set;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * 抽油管道的资源自检：multipart 三件套、贴图是全不透明限色板像素画、掉落是铜粒、归位到 CDG 管道标签。
 *
 * <p>贴图这一项只能靠代码校验：全透明像素会让管壁在光影下露出黑洞、超限色板会让"像素画"
 * 退化成噪点渐变，而这些在模型 JSON 里都看不出来。</p>
 */
class OilPipeAssetsTest {

    private static final String ID = "dimblend_blocks:oil_pipe";
    private static final String TEXTURE = "dimblend_blocks:block/oil_pipe";
    private static final String TEXTURE_PATH = "assets/dimblend_blocks/textures/block/oil_pipe.png";

    /** multipart：常驻管体 + 两端"没接就画端面"的盖子，不能出现 up/down 以外的条件。 */
    @Test
    void blockstateIsThreePartMultipartWithConditionalCaps() {
        JsonObject blockstate = readJson("assets/dimblend_blocks/blockstates/oil_pipe.json");
        JsonArray parts = blockstate.getAsJsonArray("multipart");
        assertEquals(3, parts.size(), "管体 1 个 + 上下端面各 1 个");

        JsonObject body = parts.get(0).getAsJsonObject();
        assertFalse(body.has("when"), "管体必须无条件渲染，否则某些状态会整个方块消失");
        assertEquals("dimblend_blocks:block/oil_pipe/body", body.getAsJsonObject("apply").get("model").getAsString());

        JsonObject top = parts.get(1).getAsJsonObject();
        assertEquals("false", top.getAsJsonObject("when").get("up").getAsString(), "端面只在没接上时画");
        assertEquals("dimblend_blocks:block/oil_pipe/cap_top", top.getAsJsonObject("apply").get("model").getAsString());

        JsonObject bottom = parts.get(2).getAsJsonObject();
        assertEquals("false", bottom.getAsJsonObject("when").get("down").getAsString());
        assertEquals("dimblend_blocks:block/oil_pipe/cap_bottom", bottom.getAsJsonObject("apply").get("model").getAsString());

        String raw = readRaw("assets/dimblend_blocks/blockstates/oil_pipe.json");
        assertFalse(raw.contains("waterlogged"), "抽油管道不是流体管，不该有 WATERLOGGED 变体");
    }

    /** 三个模型都得存在且几何正确：管体只有侧壁（无顶/底，避免与相邻管段 z-fighting），盖子只画一个端面。 */
    @Test
    void modelsSplitBodyAndCapsSoStackedPipesNeverZFight() {
        JsonObject body = readJson("assets/dimblend_blocks/models/block/oil_pipe/body.json");
        assertBox(body, 4, 0, 4, 12, 16, 12);
        assertEquals(TEXTURE, body.getAsJsonObject("textures").get("0").getAsString(),
                "模型局部键 #0 必须指向本模组的铜管贴图");
        JsonObject bodyFaces = body.getAsJsonArray("elements").get(0).getAsJsonObject().getAsJsonObject("faces");
        for (String side : new String[] {"north", "east", "south", "west"}) {
            assertTrue(bodyFaces.has(side), "管体缺少侧面 " + side);
            assertEquals("#0", bodyFaces.getAsJsonObject(side).get("texture").getAsString());
        }
        assertFalse(bodyFaces.has("up"), "管体不能画顶面：相邻管段的端面会重叠闪烁");
        assertFalse(bodyFaces.has("down"), "管体不能画底面");

        JsonObject top = readJson("assets/dimblend_blocks/models/block/oil_pipe/cap_top.json");
        assertBox(top, 4, 12, 4, 12, 16, 12);
        JsonObject topFaces = top.getAsJsonArray("elements").get(0).getAsJsonObject().getAsJsonObject("faces");
        assertEquals(1, topFaces.size(), "盖子只允许一个端面，多出来的面会跟管体重叠");
        assertEquals("up", topFaces.keySet().iterator().next());
        assertEquals("up", topFaces.getAsJsonObject("up").get("cullface").getAsString());

        JsonObject bottom = readJson("assets/dimblend_blocks/models/block/oil_pipe/cap_bottom.json");
        assertBox(bottom, 4, 0, 4, 12, 4, 12);
        JsonObject bottomFaces = bottom.getAsJsonArray("elements").get(0).getAsJsonObject().getAsJsonObject("faces");
        assertEquals(1, bottomFaces.size());
        assertEquals("down", bottomFaces.keySet().iterator().next());
        assertEquals("down", bottomFaces.getAsJsonObject("down").get("cullface").getAsString());
    }

    /** 物品模型指向独立的两端封口模型（背包里要有"一段管子"的立体感），父级必须提供方块展示变换。 */
    @Test
    void itemModelPointsAtTheStandaloneStubModel() {
        JsonObject itemModel = readJson("assets/dimblend_blocks/models/item/oil_pipe.json");
        assertEquals("dimblend_blocks:block/oil_pipe", itemModel.get("parent").getAsString());

        JsonObject stub = readJson("assets/dimblend_blocks/models/block/oil_pipe.json");
        assertEquals("minecraft:block/block", stub.get("parent").getAsString(), "没有 display 变换物品会摆在脚边");
        assertBox(stub, 4, 0, 4, 12, 16, 12);
        JsonObject faces = stub.getAsJsonArray("elements").get(0).getAsJsonObject().getAsJsonObject("faces");
        assertEquals(6, faces.size(), "独立管段六个面都要有");
    }

    /** 贴图：16×16、全不透明、限色板、含深色油渍。 */
    @Test
    void textureIsOpaqueLimitedPalettePixelArt() {
        BufferedImage image = readTexture();
        assertEquals(16, image.getWidth());
        assertEquals(16, image.getHeight());

        Set<Integer> colors = new HashSet<>();
        int darkest = 255;
        int oilPixels = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int argb = image.getRGB(x, y);
                assertEquals(255, argb >>> 24, "像素(" + x + "," + y + ") 有透明度，管壁会露出空洞");
                colors.add(argb & 0xFFFFFF);
                int brightness = ((argb >> 16 & 0xFF) + (argb >> 8 & 0xFF) + (argb & 0xFF)) / 3;
                darkest = Math.min(darkest, brightness);
                if (brightness < 90) {
                    oilPixels++;
                }
            }
        }
        assertTrue(colors.size() <= 12, "限色板像素画不该超过 12 色，实际: " + colors.size());
        assertTrue(colors.size() >= 4, "至少要有铜的明暗与油渍的深色，实际: " + colors.size());
        assertTrue(darkest <= 60, "必须有明显的深色油渍，最暗只有 " + darkest);
        assertTrue(oilPixels >= 6, "油渍像素太少（" + oilPixels + "），看不出'带油渍'");
    }

    /** 掉落：铜粒 ×1，且带 mod_loaded + 爆炸保护两道条件。 */
    @Test
    void lootDropsOneCopperNugget() {
        JsonObject loot = readJson("data/dimblend_blocks/loot_table/blocks/oil_pipe.json");
        JsonArray pools = loot.getAsJsonArray("pools");
        assertEquals(1, pools.size());
        JsonObject pool = pools.get(0).getAsJsonObject();
        assertEquals(1.0, pool.get("rolls").getAsDouble(), 1.0E-9);
        JsonObject entry = pool.getAsJsonArray("entries").get(0).getAsJsonObject();
        assertEquals("create:copper_nugget", entry.get("name").getAsString());

        JsonArray loadConditions = loot.getAsJsonArray("neoforge:conditions");
        assertEquals(1, loadConditions.size());
        JsonObject modLoaded = loadConditions.get(0).getAsJsonObject();
        assertEquals("neoforge:mod_loaded", modLoaded.get("type").getAsString());
        assertEquals("create", modLoaded.get("modid").getAsString());

        JsonArray conditions = pool.getAsJsonArray("conditions");
        assertEquals(1, conditions.size());
        assertEquals("minecraft:survives_explosion",
                conditions.get(0).getAsJsonObject().get("condition").getAsString());
    }

    /** 归位：可被石镐采、进 CDG 抽油杆标签、不进扳手可拆标签、也没有配方。 */
    @Test
    void tagsDropsAndRecipeAbsenceMatchTheLockedSpec() {
        assertTrue(containsId(readJson("data/minecraft/tags/block/mineable/pickaxe.json")
                .getAsJsonArray("values"), ID), "必须可被镐采");
        assertTrue(containsId(readJson("data/minecraft/tags/block/needs_stone_tool.json")
                .getAsJsonArray("values"), ID), "石镐门槛");
        assertTrue(containsId(readJson("data/createdieselgenerators/tags/block/pumpjack_pipe.json")
                .getAsJsonArray("values"), ID), "必须进 CDG 抽油杆标签，否则抽油机不认这段管道");

        // 本模块可以为发电板块自带 wrench_pickup 标签文件（replace:false，只追加自己的方块），
        // 但抽油管道绝不能进 create:wrench_pickup（加进去就会被 Create 扳手整根拆走），
        // 且本模块自带的标签文件也不能用 replace:true 覆盖 Create 自带条目。
        // 不能用类路径读：测试运行时 Create 的 jar 里本来就有同名文件。
        Path wrenchTag = moduleResource("data/create/tags/block/wrench_pickup.json");
        if (Files.exists(wrenchTag)) {
            try {
                JsonObject tag = JsonParser.parseString(Files.readString(wrenchTag, StandardCharsets.UTF_8))
                        .getAsJsonObject();
                assertFalse(tag.has("replace") && tag.get("replace").getAsBoolean(),
                        "不能以 replace:true 覆盖 Create 的 wrench_pickup 标签");
                assertFalse(containsId(tag.getAsJsonArray("values"), ID),
                        "oil_pipe 不能进 create:wrench_pickup：加进去就会被扳手整根拆走");
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        assertFalse(moduleShips("data/dimblend_blocks/recipe/oil_pipe.json"), "抽油管道不可合成");
    }

    /** 本模块的 {@code src/main/resources} 里是否存在该文件（测试工作目录是模块根）。 */
    private static boolean moduleShips(String path) {
        return Files.exists(moduleResource(path));
    }

    private static Path moduleResource(String path) {
        Path base = Paths.get("src", "main", "resources");
        if (!Files.isDirectory(base)) {
            base = Paths.get("dimblend-blocks", "src", "main", "resources");
        }
        return base.resolve(path);
    }

    // ------------------------------------------------------------------ 工具

    private static void assertBox(JsonObject model, int fx, int fy, int fz, int tx, int ty, int tz) {
        assertEquals(1, model.getAsJsonArray("elements").size(), "模型只允许一个元素");
        JsonObject element = model.getAsJsonArray("elements").get(0).getAsJsonObject();
        assertCoords(element.getAsJsonArray("from"), fx, fy, fz, "from");
        assertCoords(element.getAsJsonArray("to"), tx, ty, tz, "to");
    }

    private static void assertCoords(JsonArray coords, int x, int y, int z, String label) {
        assertEquals(x, coords.get(0).getAsInt(), label + ".x");
        assertEquals(y, coords.get(1).getAsInt(), label + ".y");
        assertEquals(z, coords.get(2).getAsInt(), label + ".z");
    }

    private static boolean containsId(JsonArray values, String id) {
        for (JsonElement value : values) {
            String candidate = value.isJsonObject() ? value.getAsJsonObject().get("id").getAsString() : value.getAsString();
            if (id.equals(candidate)) {
                return true;
            }
        }
        return false;
    }

    private static BufferedImage readTexture() {
        try (InputStream in = requireResource(TEXTURE_PATH)) {
            BufferedImage image = ImageIO.read(in);
            assertNotNull(image, "贴图无法解码: " + TEXTURE_PATH);
            return image;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static JsonObject readJson(String path) {
        return JsonParser.parseString(readRaw(path)).getAsJsonObject();
    }

    private static String readRaw(String path) {
        try (InputStream in = requireResource(path)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static InputStream getResource(String path) {
        return OilPipeAssetsTest.class.getClassLoader().getResourceAsStream(path);
    }

    private static InputStream requireResource(String path) {
        InputStream in = getResource(path);
        assertNotNull(in, "类路径资源缺失: " + path);
        return in;
    }
}
