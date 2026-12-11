package dimblend.blocks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * 热冰掉落物态的资源自检：抠图后的物品贴图与 {@code item/generated} 模型。
 *
 * <p>贴图是 {@code 32x32} 的二进制 alpha 图（24 格原画居中放在 32 格画布上）。为什么非要 32 格：
 * 方块图集按"图集里所有贴图尺寸的最大公约数"挑 mipmap 等级，一张 {@code 24x24} 会把整本图集从
 * mipmap 4 压到 3，所以这里补透明边到 2 的幂，像素本身一个不丢。这些只在进游戏后才会以
 * "远处闪烁/边缘发黑/紫黑方块"的形式暴露，因此按类路径直接读 PNG / JSON 断言。</p>
 */
class HotIceAssetsTest {

    private static final String TEXTURE = "assets/dimblend_blocks/textures/item/hot_ice.png";
    private static final String ITEM_MODEL = "assets/dimblend_blocks/models/item/hot_ice.json";

    /** JSON 里写的是十进制字面量（1.33 / 0.67 / 1.32），取双精度后按同一字面量比较，容许 1e-9 的落位误差。 */
    private static final double TOLERANCE = 1.0E-9;

    /** 贴图：32x32 幂次画布、真 alpha 通道、四角全透明、alpha 只有 0/255 两档。 */
    @Test
    void textureIsAPowerOfTwoBinaryAlphaCutout() throws IOException {
        BufferedImage image;
        try (InputStream in = requireResource(TEXTURE)) {
            image = ImageIO.read(in);
        }
        assertNotNull(image, "贴图解码失败: " + TEXTURE);
        assertEquals(32, image.getWidth(), "必须是 2 的幂，否则整本方块图集掉到 mipmap 3");
        assertEquals(32, image.getHeight());
        assertTrue(image.getColorModel().hasAlpha(), "必须是 RGBA，否则透明区会显示成黑块");

        for (int[] corner : List.of(new int[] {0, 0}, new int[] {31, 0}, new int[] {0, 31}, new int[] {31, 31})) {
            assertEquals(0, alpha(image, corner[0], corner[1]),
                    "四角必须全透明: (" + corner[0] + ", " + corner[1] + ")");
        }
    }

    /** 抠图统计：242 个不透明像素、二进制 alpha、21x19 晶体居中落在 [5..25] x [6..24]。 */
    @Test
    void cutoutKeepsExactlyTheOriginalCrystalPixels() {
        BufferedImage image = readTexture();
        int opaque = 0;
        int minX = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int a = alpha(image, x, y);
                assertTrue(a == 0 || a == 255, "alpha 必须是硬边（0 或 255），实际 " + a + " @ (" + x + ", " + y + ")");
                if (a == 255) {
                    opaque++;
                    minX = Math.min(minX, x);
                    maxX = Math.max(maxX, x);
                    minY = Math.min(minY, y);
                    maxY = Math.max(maxY, y);
                }
            }
        }
        assertEquals(242, opaque, "原画晶体正好 242 个不透明像素，多一个少一个都是抠图偏差");
        assertEquals(5, minX, "晶体应居中：左边界 5");
        assertEquals(25, maxX, "晶体应居中：右边界 25（宽 21）");
        assertEquals(6, minY, "晶体应居中：上边界 6");
        assertEquals(24, maxY, "晶体应居中：下边界 24（高 19）");
    }

    /**
     * 物品模型：挂在 item/generated 上，贴图槽位指回本 mod，并带齐五个显示上下文。
     *
     * <p>32 格画布里的 21 格晶体，只有 X/Y 要乘 {@code 4/3} 补回透明边；Z 是 3D 挤出的<b>厚度</b>，
     * 跟着放大就会让掉落物/手持变成一块厚冰板，所以五个上下文的 Z 一律钉在香草
     * {@code item/generated} 同一上下文的值上：{@code gui}/{@code fixed} 各 {@code 1.0}、
     * {@code ground} 为 {@code 0.5}、{@code thirdperson_righthand} 为 {@code 0.55}、
     * {@code firstperson_righthand} 为 {@code 0.68}。</p>
     *
     * <p>{@code ItemEntityRenderer} 把掉落物的 Y 抬起量算作 {@code 0.25F * ground.scale.y}，把同格叠放
     * 的副本间距算作 {@code 0.09375F * ground.scale.z}。香草 {@code ground.scale.y = 0.5} 对应抬升
     * {@code 0.25 * 0.5 = 0.125} 方块，本模型换成 {@code 0.67} 后就变成 {@code 0.1675}，多出的
     * {@code 0.0425} 方块（{@code 0.0425 * 16 = 0.68} 模型单位）必须从 translation 的 Y 上减掉：
     * {@code 2 - 0.68 = 1.32}，否则冰块会整块浮起来 0.0425 格；Z 保持香草的 {@code 0.5}，
     * 副本间距 {@code 0.09375 * 0.5 = 0.046875} 才逐格对齐。</p>
     */
    @Test
    void itemModelIsGeneratedWithDisplayCompensatingThePadding() {
        JsonObject model = readJson(ITEM_MODEL);
        assertEquals("minecraft:item/generated", model.get("parent").getAsString(),
                "item/generated 同时负责 GUI 精灵与掉落物/手持的 3D 挤出，父级写错就看不到物品");
        assertEquals("dimblend_blocks:item/hot_ice",
                model.getAsJsonObject("textures").get("layer0").getAsString());

        JsonObject display = model.getAsJsonObject("display");
        assertNotNull(display, "缺少 display：32 格画布里的 21 格晶体会缩成原尺寸的 3/4");
        for (String context : List.of("gui", "ground", "fixed", "thirdperson_righthand", "firstperson_righthand")) {
            assertTrue(display.has(context), "display 缺少 " + context);
        }

        // X/Y：4/3 补偿后的平面尺寸（GUI 与固定视角同尺寸，手持两档各自的原值 × 4/3）。
        assertTriple(display.getAsJsonObject("gui"), "gui", "scale", 1.33, 1.33, 1.0);
        assertTriple(display.getAsJsonObject("fixed"), "fixed", "scale", 1.33, 1.33, 1.0);
        assertTriple(display.getAsJsonObject("thirdperson_righthand"), "thirdperson_righthand", "scale",
                0.73, 0.73, 0.55);
        assertTriple(display.getAsJsonObject("firstperson_righthand"), "firstperson_righthand", "scale",
                0.91, 0.91, 0.68);

        // ground：Z 保持香草厚度 0.5（= 叠放间距 0.046875 格），Y 抬起量被多算的 0.68 从 translation 减掉。
        JsonObject ground = display.getAsJsonObject("ground");
        assertTriple(ground, "ground", "scale", 0.67, 0.67, 0.5);
        assertTriple(ground, "ground", "translation", 0.0, 1.32, 0.0);
    }

    // ------------------------------------------------------------------ 工具

    /** 断言某个 display 上下文的三元组（scale / translation），三元组长度和每一维都要对得上。 */
    private static void assertTriple(JsonObject entry, String context, String key, double x, double y, double z) {
        JsonArray array = entry.getAsJsonArray(key);
        assertNotNull(array, context + "." + key + " 缺失");
        assertEquals(3, array.size(), context + "." + key + " 必须是三元组");
        assertEquals(x, array.get(0).getAsDouble(), TOLERANCE, context + "." + key + "[0]");
        assertEquals(y, array.get(1).getAsDouble(), TOLERANCE, context + "." + key + "[1]");
        assertEquals(z, array.get(2).getAsDouble(), TOLERANCE, context + "." + key + "[2]");
    }

    private static BufferedImage readTexture() {
        try (InputStream in = requireResource(TEXTURE)) {
            BufferedImage image = ImageIO.read(in);
            assertNotNull(image, "贴图解码失败: " + TEXTURE);
            return image;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static int alpha(BufferedImage image, int x, int y) {
        return image.getRGB(x, y) >>> 24;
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

    private static InputStream requireResource(String path) {
        InputStream in = HotIceAssetsTest.class.getClassLoader().getResourceAsStream(path);
        assertNotNull(in, "类路径资源缺失: " + path);
        return in;
    }
}
