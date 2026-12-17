package dimblend.experience.compat.create;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/**
 * 安山漏斗去红贴图包（Batch 1217 #9）的静态资源契约。
 *
 * <p>单测跑在无 Minecraft bootstrap 的 JVM 里，直接读 {@code resourcepacks/andesite_funnel_overrides}
 * 下的两个 PNG 解码逐像素断言：16x16、alpha 蒙版与原版 Create 完全一致（208 不透明 / 48 透明）、
 * 80 个原深红像素全部变为不透明安山岩灰、其余 208 个灰色像素一个字节都没动、全图 0 个红主导像素、
 * 且所有颜色都落在原版安山岩调色板里（没有引入新色）。</p>
 *
 * <p>{@link #ORIGINAL_ROWS} 是 Create 6.0.10 原始 PNG 的逐像素表：六位十六进制 = 原样保留的灰色像素
 * 的 RGB，{@code #} = 原深红「红石灯带」槽位（必须被替换），{@code .} = 原透明像素（必须仍透明）。
 * 断电/通电两张原版贴图在灰像素与红槽位上布局相同。</p>
 */
class AndesiteFunnelTextureAssetsTest {

    private static final String PACK_ROOT = "resourcepacks/andesite_funnel_overrides/";
    private static final String TEXTURE_DIR = "assets/create/textures/block/funnel/";
    private static final List<String> FILES = List.of(
            "andesite_funnel_unpowered.png", "andesite_funnel_powered.png");

    /** 原版 Create 6.0.10 的灰像素 + 红槽位布局（16 行 x 16 列）。 */
    private static final String[] ORIGINAL_ROWS = {
            "353b39 9aa49d 8f9691 797e7b 60635f 60635f # # # # # # # # 60635f 60635f",
            "494c4a 797e7b 707570 707570 60635f 60635f 60635f 60635f 60635f 60635f 60635f 60635f 60635f 60635f 60635f 60635f",
            "494c4a 707570 # # # 60635f . . 404543 9aa49d 8f9691 686c68 . . 60635f #",
            "494c4a 686c68 # # # 60635f . . 585b58 828784 797e7b 686c68 . . 60635f #",
            "494c4a 707570 # # # 60635f . . 585b58 797e7b # # . . 60635f #",
            "494c4a 707570 # # # 60635f . . 585b58 707570 # # . . 60635f #",
            "494c4a 686c68 # # # 60635f . . 585b58 797e7b # # . . 60635f #",
            "494c4a 707570 # # # 60635f . . 585b58 707570 # # . . 60635f #",
            "494c4a 686c68 # # # 60635f . . 585b58 707570 # # . . 60635f #",
            "494c4a 686c68 # # # 60635f . . 585b58 797e7b # # . . 60635f #",
            "494c4a 686c68 # # # 60635f . . 585b58 707570 # # . . 60635f #",
            "494c4a 707570 # # # 60635f . . 585b58 797e7b # # . . 60635f #",
            "494c4a 686c68 # # # 60635f . . 585b58 828784 797e7b 686c68 . . 60635f #",
            "494c4a 707570 # # # 60635f . . 404543 9aa49d 8f9691 686c68 . . 60635f #",
            "494c4a 797e7b 797e7b 707570 60635f 60635f 60635f 60635f 60635f 60635f 60635f 60635f 60635f 60635f 60635f 60635f",
            "353b39 9aa49d 8f9691 797e7b 60635f 60635f # # # # # # # # 60635f 60635f",
    };

    /** 替换后的像素只能取自原版安山岩调色板（不含任何红系颜色）。 */
    private static final Set<Integer> ANDESITE_PALETTE = Set.of(
            0x353b39, 0x9aa49d, 0x8f9691, 0x797e7b, 0x60635f, 0x494c4a,
            0x707570, 0x686c68, 0x585b58, 0x404543, 0x828784);

    @Test
    void packTargetsResourcePackFormat34() throws IOException {
        JsonObject pack = json(PACK_ROOT + "pack.mcmeta").getAsJsonObject("pack");
        assertEquals(34, pack.get("pack_format").getAsInt(),
                "1.21.1 的资源包格式是 34，写错会被游戏静默跳过");
        assertFalse(pack.get("description").getAsString().isBlank(), "pack.mcmeta 必须带描述");
    }

    @Test
    void onlyTheTwoAndesiteFunnelTexturesShipInThePack() throws IOException {
        Path packRoot = resourceDirectory(PACK_ROOT);
        List<String> shipped = new ArrayList<>();
        try (var files = Files.walk(packRoot)) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                String rel = packRoot.relativize(file).toString().replace('\\', '/');
                if (!rel.equals("pack.mcmeta")) {
                    shipped.add(rel);
                }
            }
        }
        shipped.sort(String::compareTo);
        assertEquals(
                List.of(TEXTURE_DIR + "andesite_funnel_powered.png",
                        TEXTURE_DIR + "andesite_funnel_unpowered.png"),
                shipped,
                "资源包只许带这两个贴图，多一个文件就可能覆盖 Create 的别的资源");
    }

    @Test
    void bothTexturesAreSixteenBySixteenAndHaveNoRedPixels() throws IOException {
        for (String file : FILES) {
            BufferedImage image = decode(file);
            assertEquals(16, image.getWidth(), file + " 宽度应为 16");
            assertEquals(16, image.getHeight(), file + " 高度应为 16");

            int opaque = 0;
            int transparent = 0;
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) {
                    int argb = image.getRGB(x, y);
                    int a = (argb >>> 24) & 0xFF;
                    int r = (argb >> 16) & 0xFF;
                    int g = (argb >> 8) & 0xFF;
                    int b = argb & 0xFF;
                    if (a == 0) {
                        transparent++;
                        continue;
                    }
                    opaque++;
                    assertEquals(255, a, file + " 不透明像素 alpha 必须是 255 @" + x + "," + y);
                    assertFalse(r > g + 8 || r > b + 8,
                            file + " 仍有红主导像素 @" + x + "," + y + " rgb=" + r + "," + g + "," + b);
                    assertTrue(ANDESITE_PALETTE.contains(r << 16 | g << 8 | b),
                            file + " 出现了调色板外的新颜色 @" + x + "," + y + " = #"
                                    + String.format("%06x", r << 16 | g << 8 | b));
                }
            }
            assertEquals(208, opaque, file + " 必须保持 208 个不透明像素");
            assertEquals(48, transparent, file + " 必须保持 48 个透明像素");
        }
    }

    @Test
    void grayPixelsAndAlphaMaskAreByteIdenticalToVanillaCreate() throws IOException {
        String[][] expected = expectedGrid();
        for (String file : FILES) {
            BufferedImage image = decode(file);
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) {
                    int argb = image.getRGB(x, y);
                    int a = (argb >>> 24) & 0xFF;
                    String token = expected[y][x];
                    String where = file + " @" + x + "," + y;
                    if (token.equals(".")) {
                        assertEquals(0, a, where + " 原透明像素必须仍然透明");
                        continue;
                    }
                    assertEquals(255, a, where + " 原不透明像素必须仍然不透明");
                    int r = (argb >> 16) & 0xFF;
                    int g = (argb >> 8) & 0xFF;
                    int b = argb & 0xFF;
                    if (token.equals("#")) {
                        // 原深红「红石灯带」槽位：现在必须是金属灰
                        assertTrue(r <= g, where + " 红槽位替换后不能偏红，实际 #" + String.format("%06x", r << 16 | g << 8 | b));
                    } else {
                        int want = Integer.parseInt(token, 16);
                        assertEquals(want, r << 16 | g << 8 | b,
                                where + " 原灰像素被改动了（应为 #" + token + "）");
                    }
                }
            }
        }
    }

    @Test
    void redSlotsCoverTheFourRedstoneStripsAndBothStatesShareTheSameGrayArt() throws IOException {
        String[][] expected = expectedGrid();
        int redSlots = 0;
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                if (expected[y][x].equals("#")) {
                    redSlots++;
                    boolean topOrBottom = (y == 0 || y == 15) && x >= 6 && x <= 13;
                    boolean rightBorder = x == 15 && y >= 2 && y <= 13;
                    boolean leftBand = x >= 2 && x <= 4 && y >= 2 && y <= 13;
                    boolean innerRib = (x == 10 || x == 11) && y >= 4 && y <= 11;
                    assertTrue(topOrBottom || rightBorder || leftBand || innerRib,
                            "红槽位只允许落在四条红石灯带里，越界 @" + x + "," + y);
                }
            }
        }
        assertEquals(80, redSlots, "原版每张图恰好 80 个深红像素");

        BufferedImage unpowered = decode(FILES.get(0));
        BufferedImage powered = decode(FILES.get(1));
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                assertEquals(unpowered.getRGB(x, y), powered.getRGB(x, y),
                        "通电/断电两张贴图必须像素一致（否则 +setblock[powered=true] 还能读出状态）@" + x + "," + y);
            }
        }
    }

    @Test
    void packIsRegisteredWithTitleKeyAndWiredIntoTheClient() throws IOException {
        assertEquals("andesite_funnel_overrides", AndesiteFunnelTexturePack.PACK_NAME,
                "包名必须与 resourcepacks/ 下的目录名一致");
        assertEquals("pack.dimblend_experience.andesite_funnel_overrides",
                AndesiteFunnelTexturePack.TITLE_KEY, "标题键命名口径");

        String pack = read("src/main/java/dimblend/experience/compat/create/AndesiteFunnelTexturePack.java");
        assertTrue(pack.contains("ModList.get().isLoaded(\"create\")"), "Create 不在场时不注册");
        assertTrue(pack.contains("Pack.Position.TOP"), "必须钉在 TOP 压过上游 mod jar");
        assertTrue(pack.contains("new PackSelectionConfig(true, Pack.Position.TOP, true)"),
                "必须 required=true, fixedPosition=true");

        String client = read("src/main/java/dimblend/experience/client/DimBlendClient.java");
        assertTrue(client.contains("AndesiteFunnelTexturePack.onAddPackFinders(event)"),
                "客户端必须在 onAddPackFinders 里接入该资源包");

        for (String locale : List.of("en_us.json", "zh_cn.json", "zh_tw.json")) {
            JsonObject table = json("assets/dimblend_experience/lang/" + locale);
            assertTrue(table.has(AndesiteFunnelTexturePack.TITLE_KEY),
                    locale + " 缺少资源包标题键 " + AndesiteFunnelTexturePack.TITLE_KEY);
            assertFalse(table.get(AndesiteFunnelTexturePack.TITLE_KEY).getAsString().isBlank(),
                    locale + " 的资源包标题不能为空");
        }
    }

    // ------------------------------------------------------------------ helpers

    private static String[][] expectedGrid() {
        String[][] grid = new String[16][16];
        assertEquals(16, ORIGINAL_ROWS.length, "ORIGINAL_ROWS 必须是 16 行");
        for (int y = 0; y < 16; y++) {
            String[] tokens = ORIGINAL_ROWS[y].split(" ");
            assertEquals(16, tokens.length, "ORIGINAL_ROWS 第 " + y + " 行必须 16 列");
            grid[y] = tokens;
        }
        return grid;
    }

    private static BufferedImage decode(String file) throws IOException {
        Path path = resource(PACK_ROOT + TEXTURE_DIR + file);
        BufferedImage image = ImageIO.read(path.toFile());
        assertNotNull(image, "无法解码 PNG：" + path);
        return image;
    }

    private static Path moduleRoot() {
        Path cwd = Path.of("").toAbsolutePath();
        Path nested = cwd.resolve("dimblend-experience");
        if (Files.isDirectory(nested) && Files.isRegularFile(nested.resolve("build.gradle"))) {
            return nested;
        }
        return cwd;
    }

    private static Path resources() {
        return moduleRoot().resolve("src/main/resources");
    }

    private static Path resource(String relative) {
        Path path = resources().resolve(relative);
        assertTrue(Files.isRegularFile(path), "missing resource " + relative + " (looked in " + path + ")");
        return path;
    }

    private static Path resourceDirectory(String relative) {
        Path path = resources().resolve(relative);
        assertTrue(Files.isDirectory(path), "missing resource directory " + relative + " (looked in " + path + ")");
        return path;
    }

    private static JsonObject json(String relative) throws IOException {
        return JsonParser.parseString(Files.readString(resource(relative), StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static String read(String relative) throws IOException {
        Path path = moduleRoot().resolve(relative);
        assertTrue(Files.isRegularFile(path), "missing " + path);
        return Files.readString(path, StandardCharsets.UTF_8);
    }
}