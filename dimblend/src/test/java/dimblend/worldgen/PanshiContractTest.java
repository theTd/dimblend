package dimblend.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dimblend.TestSourceTree;

import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/**
 * 磐石那一批的“跑不起来只能读源码/读资源”的契约：单测起不了 WorldGenRegion，也没有客户端，
 * 所以这里钉的是顺序、匹配集合与资源接线——这些正是最容易在后续重构里被悄悄改坏的部分。
 */
class PanshiContractTest {

    private static String source(String relative) throws Exception {
        return Files.readString(TestSourceTree.mainFile(relative), StandardCharsets.UTF_8);
    }

    /**
     * 磐石塞子必须落在 {@code applyCarvers} 的末尾，装饰阶段只留 {@code sealSlice} 收尾。
     *
     * <p>为什么不是「装饰前」：邻居区块的天然安山岩/闪长岩/花岗岩矿脉是在**邻居自己的** FEATURES
     * 阶段写进本区块的，那时本区块的装饰前塞子早就跑完了。CARVERS 才是「所有邻居都已完成、
     * 而任何区块都还没开始装饰」的最后一道全局阶段，塞在那儿才与区块顺序无关。塞子挪走后
     * 装饰阶段不能再调用它——顺序反了（先装饰后塞）只能看到已成形的安山岩，分不清是矿脉换
     * 出来的还是天然生成的，y&lt;32 的矿脉安山岩就会被一起抹掉。
     */
    @Test
    void panshiPlugRunsAtTheEndOfCarversNotInDecoration() throws Exception {
        String generator = source("java/dimblend/worldgen/SlicedOverworldChunkGenerator.java");
        int carvers = generator.indexOf("public void applyCarvers");
        assertTrue(carvers > 0, "applyCarvers must exist");
        int innerCarvers = generator.indexOf("this.inner.applyCarvers(", carvers);
        int plug = generator.indexOf("this.plugSurfaceSlice(chunk)", carvers);
        assertTrue(innerCarvers > carvers, "applyCarvers must delegate to the inner generator");
        assertTrue(plug > innerCarvers, "the panshi plug must run after the inner carvers, at the end");
        assertTrue(
                generator.contains("static final int SURFACE_PANSHI_BELOW_Y = 32"),
                "the plug boundary is Y32");

        int method = generator.indexOf("public void applyBiomeDecoration");
        assertTrue(method > 0, "applyBiomeDecoration must exist");
        int decorate = generator.indexOf("this.inner.applyBiomeDecoration(level, chunk, structures)", method);
        int seal = generator.indexOf("this.sealSlice(chunk)", method);
        assertTrue(decorate > method, "decoration must delegate to the inner generator");
        assertTrue(seal > decorate, "seal must stay after decoration as the late safety net");
        assertTrue(
                generator.indexOf("this.plugSurfaceSlice(chunk)", method) < 0,
                "the plug must not run again in applyBiomeDecoration: carvers already converted the chunk");
    }

    /** 只认石头/深板岩：安山岩一旦被匹配，矿脉换出来的安山岩也会被抹掉。 */
    @Test
    void plugAndSealOnlyMatchStoneAndDeepslate() throws Exception {
        String generator = source("java/dimblend/worldgen/SlicedOverworldChunkGenerator.java");
        assertFalse(generator.contains("Blocks.ANDESITE"), "panshi must never swallow andesite");
        assertFalse(generator.contains("Blocks.DIORITE"), "panshi must never swallow diorite");
        assertFalse(generator.contains("Blocks.GRANITE"), "panshi must never swallow granite");
        assertFalse(generator.contains("Blocks.TUFF"), "panshi must never swallow tuff");
        int plug = generator.indexOf("private void plugSurfaceSlice");
        int seal = generator.indexOf("private void sealSlice");
        assertTrue(plug > 0 && seal > plug, "both passes must exist");
        String plugBody = generator.substring(plug, seal);
        assertTrue(plugBody.contains("current.is(Blocks.STONE)"), "plug: stone");
        assertTrue(plugBody.contains("current.is(Blocks.DEEPSLATE)"), "plug: deepslate");
    }

    /** 三个分支都必须把宽化后的 config 交给 Feature，否则 y&lt;32 的矿/安山岩/绿宝石全丢。 */
    @Test
    void everyOreBranchPlacesTheWidenedConfig() throws Exception {
        String rules = source("java/dimblend/worldgen/OrePileRules.java");
        assertTrue(rules.contains("OreConfiguration widened = widenForPanshi(ore"), "one widened config");
        assertTrue(rules.contains("place(feature, widened,"), "ORIGINAL must place the widened config");
        assertTrue(rules.contains("place(feature, toEmerald(widened),"), "EMERALD must widen first");
        assertTrue(rules.contains("place(feature, toAndesite(widened),"), "ANDESITE must widen first");
        assertTrue(
                rules.contains("gateRandom(level.getSeed(), pos, ore)"),
                "the gate roll must stay seeded on the original config, not the widened one");
    }

    @Test
    void blockItemModelBlockstateAndLangAreWired() throws Exception {
        JsonObject blockstate = JsonParser.parseString(
                source("resources/assets/dimblend/blockstates/panshi.json")).getAsJsonObject();
        assertEquals(
                "dimblend:block/panshi",
                blockstate.getAsJsonObject("variants").getAsJsonObject("").get("model").getAsString());

        JsonObject model = JsonParser.parseString(
                source("resources/assets/dimblend/models/block/panshi.json")).getAsJsonObject();
        assertEquals("minecraft:block/cube_all", model.get("parent").getAsString());
        assertEquals(
                "dimblend:block/panshi",
                model.getAsJsonObject("textures").get("all").getAsString());

        JsonObject itemModel = JsonParser.parseString(
                source("resources/assets/dimblend/models/item/panshi.json")).getAsJsonObject();
        assertEquals("dimblend:block/panshi", itemModel.get("parent").getAsString());

        assertTrue(
                source("resources/assets/dimblend/lang/zh_cn.json").contains("\"block.dimblend.panshi\": \"磐石\""),
                "zh_cn name");
        assertTrue(
                source("resources/assets/dimblend/lang/en_us.json").contains("\"block.dimblend.panshi\""),
                "en_us name");
        assertTrue(
                source("java/dimblend/DimBlendRegistries.java").contains("DeferredRegister.createItems(\"dimblend\")"),
                "the block needs a registered BlockItem");
        assertTrue(
                source("java/dimblend/DimBlend.java").contains("onBuildCreativeTabContents"),
                "the BlockItem must land in a creative tab");
    }

    /** CDG 的油藏扫描只认这个 tag；不给就永远找不到磐石下的油。 */
    @Test
    void createdieselgeneratorsOilDepositTagListsPanshi() throws Exception {
        JsonObject tag = JsonParser.parseString(
                source("resources/data/createdieselgenerators/tags/block/oil_deposit.json")).getAsJsonObject();
        assertFalse(tag.get("replace").getAsBoolean(), "must merge, not replace, CDG's own values");
        List<String> values = new ArrayList<>();
        tag.getAsJsonArray("values").forEach(value -> values.add(value.getAsString()));
        assertTrue(values.contains("dimblend:panshi"), "panshi must be an oil deposit block");
    }

    /**
     * 冷灰块状密岩（方案 C）：16×16 全不透明、4–6 个灰阶、无基岩级近黑散点、
     * 亮度均值 100–120、标准差 12–20，且与石头的 4 个原色显著不同。
     */
    @Test
    void textureIsDenseCoolGrayWithoutNearBlackSpeckles() throws Exception {
        BufferedImage image = ImageIO.read(
                TestSourceTree.mainFile("resources/assets/dimblend/textures/block/panshi.png").toFile());
        assertEquals(16, image.getWidth(), "width");
        assertEquals(16, image.getHeight(), "height");

        Set<Integer> vanillaStoneColors = Set.of(0x686868, 0x747474, 0x7F7F7F, 0x8F8F8F);
        Set<Integer> colors = new HashSet<>();
        int stoneColoredPixels = 0;
        double sum = 0.0;
        double sumSquares = 0.0;
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                int argb = image.getRGB(x, y);
                assertEquals(255, (argb >>> 24) & 0xFF, "pixel " + x + "," + y + " must be opaque");
                int rgb = argb & 0xFFFFFF;
                colors.add(rgb);
                if (vanillaStoneColors.contains(rgb)) {
                    stoneColoredPixels++;
                }
                double luminance = 0.2126 * ((rgb >> 16) & 0xFF)
                        + 0.7152 * ((rgb >> 8) & 0xFF)
                        + 0.0722 * (rgb & 0xFF);
                assertTrue(
                        luminance >= 75.0,
                        "pixel " + x + "," + y + " must not be a bedrock-dark speckle: " + luminance);
                sum += luminance;
                sumSquares += luminance * luminance;
            }
        }
        assertTrue(
                colors.size() >= 4 && colors.size() <= 6,
                "palette must keep 4–6 gray steps, was " + colors.size());
        double mean = sum / 256.0;
        double std = Math.sqrt(sumSquares / 256.0 - mean * mean);
        assertTrue(mean >= 100.0 && mean <= 120.0, "mean luminance out of range: " + mean);
        assertTrue(std >= 12.0 && std <= 20.0, "luminance std out of range: " + std);
        assertTrue(
                stoneColoredPixels <= 64,
                "must differ significantly from vanilla stone, shared colors on " + stoneColoredPixels + "/256 pixels");
    }
}
