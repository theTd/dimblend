package dimblend.experience.compat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dimblend.experience.compat.jei.ColdSweatSewingJeiFormatting;
import dimblend.experience.compat.jei.ColdSweatSewingJeiFormatting.GroupedMaterial;
import dimblend.experience.compat.jei.ColdSweatSewingJeiFormatting.Kind;
import dimblend.experience.compat.jei.ColdSweatSewingJeiFormatting.MaterialSpec;
import dimblend.experience.compat.simulated.AnalogTransmissionClampRules;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Batch 0101b 规则与源码契约单元测试：
 * <ol>
 *   <li>Cold Sweat 缝纫台柴油机风格 JEI 隔热材料列表：分组、排序、自适应换算、三语完整性与插件契约。</li>
 *   <li>模拟传动器超速钳制 + 预计（未钳制）输出超速护目镜预警：全信号档位边界、减速侧零误报、回边互逆比与 Mixin 契约。</li>
 * </ol>
 */
class Batch0101bRulesAndContractsTest {

    private static final Pattern CJK = Pattern.compile("[\\u4E00-\\u9FFF\\u3000-\\u303F\\uFF00-\\uFFEF]");

    @Test
    void coldSweatSewingJeiGroupsWoolTagAndSortsMaterialsByKindAndStrength() {
        List<MaterialSpec> input = new ArrayList<>();
        // 复现 TrainTripWorld config/coldsweat/item.toml 实际配置（含 16 色羊毛同标签展开 + 空条目干扰）
        input.add(new MaterialSpec("minecraft:leather", "[minecraft:leather]", 1.0, 1.0, 0.0, 0.0, 1, null, null));
        input.add(new MaterialSpec("cold_sweat:chameleon_molt", "[cold_sweat:chameleon_molt]",
                0.0, 0.0, 2.0, 0.0085, 1, null, null));
        input.add(new MaterialSpec("cold_sweat:hoglin_hide", "[cold_sweat:hoglin_hide]", 0.0, 2.0, 0.0, 0.0, 1, null, null));
        input.add(new MaterialSpec("cold_sweat:goat_fur", "[cold_sweat:goat_fur]", 2.0, 0.0, 0.0, 0.0, 1, null, null));
        input.add(new MaterialSpec("minecraft:rabbit_hide", "[minecraft:rabbit_hide]", 0.0, 1.5, 0.0, 0.0, 1, null, null));
        for (String color : List.of("black", "red", "white", "blue", "yellow")) {
            input.add(new MaterialSpec("minecraft:" + color + "_wool", "[#minecraft:wool]",
                    1.5, 0.0, 0.0, 0.0, 1, null, null));
        }
        // 零效果条目应被过滤
        input.add(new MaterialSpec("minecraft:stick", "[minecraft:stick]", 0.0, 0.0, 0.0, 0.0, 1, null, null));

        List<GroupedMaterial> grouped = ColdSweatSewingJeiFormatting.groupAndSort(input);
        assertEquals(6, grouped.size(), "16 colors of wool merge into 1 entry; stick is dropped");

        // 排序：保暖（毛皮 2 -> 羊毛 1.5）-> 降温（疣猪兽皮 2 -> 兔子皮 1.5）-> 双向恒温（皮革 1/1）-> 自适应（变色龙皮 2）
        assertEquals("cold_sweat:goat_fur", grouped.get(0).primaryItemId());
        assertEquals(Kind.COLD, grouped.get(0).kind());
        assertEquals(2.0, grouped.get(0).cold(), 1e-6);

        assertEquals("minecraft:white_wool", grouped.get(1).primaryItemId(), "white_wool should lead grouped wool slot");
        assertEquals(Kind.COLD, grouped.get(1).kind());
        assertEquals(5, grouped.get(1).itemIds().size());
        assertEquals(1.5, grouped.get(1).cold(), 1e-6);

        assertEquals("cold_sweat:hoglin_hide", grouped.get(2).primaryItemId());
        assertEquals(Kind.HEAT, grouped.get(2).kind());

        assertEquals("minecraft:rabbit_hide", grouped.get(3).primaryItemId());
        assertEquals(Kind.HEAT, grouped.get(3).kind());

        assertEquals("minecraft:leather", grouped.get(4).primaryItemId());
        assertEquals(Kind.NEUTRAL, grouped.get(4).kind());

        assertEquals("cold_sweat:chameleon_molt", grouped.get(5).primaryItemId());
        assertEquals(Kind.ADAPTIVE, grouped.get(5).kind());
        assertEquals(1.5, ColdSweatSewingJeiFormatting.adaptiveMaxSide(grouped.get(5).adaptiveValue()), 1e-6);
        assertEquals(0.75, ColdSweatSewingJeiFormatting.adaptiveNeutralSide(grouped.get(5).adaptiveValue()), 1e-6);
        assertEquals("0.0085", ColdSweatSewingJeiFormatting.number(grouped.get(5).adaptSpeed()));
    }

    @Test
    void coldSweatSewingJeiKeepsDistinctSourcesSeparateAndFormatsNumbersCleanly() {
        List<GroupedMaterial> grouped = ColdSweatSewingJeiFormatting.groupAndSort(List.of(
                new MaterialSpec("mod_a:fur", "[mod_a:fur]", 2.0, 0.0, 0.0, 0.0, 1, null, null),
                new MaterialSpec("mod_b:fur", "[mod_b:fur]", 2.0, 0.0, 0.0, 0.0, 1, null, null),
                new MaterialSpec("mod_c:hybrid", "[mod_c:hybrid]", 1.0, 0.0, 2.0, 0.01, 2, "hint.key", null)));
        assertEquals(3, grouped.size(), "distinct config entries with equal stats remain separate cards");
        assertEquals(Kind.MIXED, grouped.get(2).kind());
        assertEquals(2, grouped.get(2).slotCost());

        assertEquals("+2", ColdSweatSewingJeiFormatting.signed(2.0));
        assertEquals("+1.5", ColdSweatSewingJeiFormatting.signed(1.5));
        assertEquals("-0.5", ColdSweatSewingJeiFormatting.signed(-0.5));
        assertEquals("0", ColdSweatSewingJeiFormatting.signed(0.0));
        assertEquals("0.0085", ColdSweatSewingJeiFormatting.number(0.0085));
    }

    @Test
    void analogTransmissionProjectedOverspeedMatchesUnclampedOutputWithoutStepDownFalsePositives() {
        // 信号 0（1:1）与 15（断开）永不触发超速预警；停机 0 RPM 永不触发
        assertFalse(AnalogTransmissionClampRules.isProjectedOverspeedForStepUp(256.0f, 0, 256));
        assertFalse(AnalogTransmissionClampRules.isProjectedOverspeedForStepUp(256.0f, 15, 256));
        assertFalse(AnalogTransmissionClampRules.isProjectedOverspeedForStepUp(0.0f, 14, 256));

        // 减速侧零误报验证：主轴 256 RPM 经任意信号 1..14 减速后驱动齿轮端，
        // 齿轮端转速 = 256 * (15 - signal) / 16，反算升速恰好为 256.0，绝不能误报超速！
        for (int signal = 1; signal <= 14; signal++) {
            float downMod = 1.0f - (float) (signal + 1) / 16.0f;
            float wheelFromMaxShaft = 256.0f * downMod;
            assertFalse(AnalogTransmissionClampRules.isProjectedOverspeedForStepUp(wheelFromMaxShaft, signal, 256),
                    "exact max boundary must not false-trigger at signal=" + signal + ", wheel=" + wheelFromMaxShaft);
            assertFalse(AnalogTransmissionClampRules.isProjectedOverspeedForStepUp(-wheelFromMaxShaft, signal, 256),
                    "negative exact max boundary must not false-trigger at signal=" + signal);
            // 齿轮端比临界值高 1 RPM 时，预计输出 > 256，必须触发预警
            assertTrue(AnalogTransmissionClampRules.isProjectedOverspeedForStepUp(wheelFromMaxShaft + 1.0f, signal, 256),
                    "1 RPM over threshold must trigger warning at signal=" + signal);
            assertTrue(AnalogTransmissionClampRules.isProjectedOverspeedForStepUp(-(wheelFromMaxShaft + 1.0f), signal, 256),
                    "negative 1 RPM over threshold must trigger warning at signal=" + signal);
        }

        // 典型案例：齿轮输入 64 RPM、信号 12（升速比 16/3 -> 预计 341.33 > 256）
        assertTrue(AnalogTransmissionClampRules.isProjectedOverspeedForStepUp(64.0f, 12, 256));
        float clampedStepUp = AnalogTransmissionClampRules.clampModifier(64.0f, 16.0f / 3.0f, 256);
        assertEquals(256.0f, 64.0f * clampedStepUp, 1e-4f);

        // 典型案例：齿轮输入 48 RPM、信号 12（升速比 16/3 -> 预计 256.0，恰好不超速）
        assertFalse(AnalogTransmissionClampRules.isProjectedOverspeedForStepUp(48.0f, 12, 256));

        // 典型案例：齿轮输入 256 RPM、信号 1（升速比 16/14 -> 预计 292.57 > 256）
        assertTrue(AnalogTransmissionClampRules.isProjectedOverspeedForStepUp(256.0f, 1, 256));

        // 通用单步判定
        assertTrue(AnalogTransmissionClampRules.isProjectedOverspeed(64.0f, 16.0f / 3.0f, 256));
        assertFalse(AnalogTransmissionClampRules.isProjectedOverspeed(48.0f, 16.0f / 3.0f, 256));
        assertFalse(AnalogTransmissionClampRules.isProjectedOverspeed(Float.NaN, 16.0f, 256));
    }

    @Test
    void analogTransmissionBackEdgePreservesClampedWheelSpeedAndAllowsNormalStepDownAndConflictDetection() {
        // 齿轮 64 RPM -> 信号 12 钳制到主轴 256 RPM：回边必须给 0.25，使 256 * 0.25 == 64 不反写覆盖上游齿轮
        float backMod = AnalogTransmissionClampRules.clampBackEdgeModifier(256.0f, 64.0f, 3.0f / 16.0f, 12, 256);
        assertEquals(64.0f, 256.0f * backMod, 1e-4f);

        // 负方向同理
        float backNeg = AnalogTransmissionClampRules.clampBackEdgeModifier(-256.0f, -64.0f, 3.0f / 16.0f, 12, 256);
        assertEquals(-64.0f, -256.0f * backNeg, 1e-4f);

        // 主轴驱动空转齿轮（wheel == 0）走正常减速比 3/16 -> 48 RPM
        float normalDown = AnalogTransmissionClampRules.clampBackEdgeModifier(256.0f, 0.0f, 3.0f / 16.0f, 12, 256);
        assertEquals(48.0f, 256.0f * normalDown, 1e-4f);

        // 反向旋转冲突不走互逆豁免，交由 Create 正常判冲突
        float opposite = AnalogTransmissionClampRules.clampBackEdgeModifier(-256.0f, 64.0f, 3.0f / 16.0f, 12, 256);
        assertEquals(3.0f / 16.0f, opposite, 1e-6f);

        // 信号 15 恒 0
        assertEquals(0.0f, AnalogTransmissionClampRules.clampBackEdgeModifier(256.0f, 64.0f, 0.0f, 15, 256), 1e-6f);
    }

    @Test
    void langFilesAndPluginAndMixinContractsAreComplete() throws IOException {
        JsonObject zhCn = readJson("assets/dimblend_experience/lang/zh_cn.json");
        JsonObject zhTw = readJson("assets/dimblend_experience/lang/zh_tw.json");
        JsonObject enUs = readJson("assets/dimblend_experience/lang/en_us.json");

        List<String> requiredKeys = List.of(
                ColdSweatSewingJeiFormatting.TITLE_KEY,
                ColdSweatSewingJeiFormatting.KIND_COLD_KEY,
                ColdSweatSewingJeiFormatting.KIND_HEAT_KEY,
                ColdSweatSewingJeiFormatting.KIND_NEUTRAL_KEY,
                ColdSweatSewingJeiFormatting.KIND_ADAPTIVE_KEY,
                ColdSweatSewingJeiFormatting.KIND_MIXED_KEY,
                ColdSweatSewingJeiFormatting.EFFECT_COLD_KEY,
                ColdSweatSewingJeiFormatting.EFFECT_HEAT_KEY,
                ColdSweatSewingJeiFormatting.EFFECT_NEUTRAL_KEY,
                ColdSweatSewingJeiFormatting.EFFECT_ADAPTIVE_KEY,
                ColdSweatSewingJeiFormatting.EFFECT_MIXED_KEY,
                ColdSweatSewingJeiFormatting.SLOTS_KEY,
                ColdSweatSewingJeiFormatting.REMOVE_SHORT_KEY,
                ColdSweatSewingJeiFormatting.TOOLTIP_APPLY_KEY,
                ColdSweatSewingJeiFormatting.TOOLTIP_REMOVE_KEY,
                ColdSweatSewingJeiFormatting.TOOLTIP_ADAPTIVE_DETAIL_KEY,
                ColdSweatSewingJeiFormatting.TOOLTIP_ARMOR_SLOTS_KEY);
        for (String key : requiredKeys) {
            assertTrue(zhCn.has(key) && !zhCn.get(key).getAsString().isBlank(), "missing zh_cn: " + key);
            assertTrue(zhTw.has(key) && !zhTw.get(key).getAsString().isBlank(), "missing zh_tw: " + key);
            assertTrue(enUs.has(key) && !enUs.get(key).getAsString().isBlank(), "missing en_us: " + key);
            assertFalse(CJK.matcher(enUs.get(key).getAsString()).find(), "CJK leaked into en_us: " + key);
        }

        // 插件契约：public 无参构造、@JeiPlugin、注册 sewing_table 催化剂、隐藏原 cold_sweat:sewing 空卡片
        String sewingPlugin = readSource("src/main/java/dimblend/experience/compat/jei/ColdSweatSewingJeiPlugin.java");
        assertTrue(sewingPlugin.contains("@JeiPlugin"));
        assertTrue(sewingPlugin.contains("public ColdSweatSewingJeiPlugin()"));
        assertTrue(sewingPlugin.contains("addRecipeCatalyst"));
        assertTrue(sewingPlugin.contains("\"cold_sweat\", \"sewing_table\""));

        String compatPlugin = readSource("src/main/java/dimblend/experience/compat/jei/DimBlendJeiCompatPlugin.java");
        assertTrue(compatPlugin.contains("\"cold_sweat\", \"sewing\""), "should hide bare Cold Sweat sewing category");
        assertFalse(compatPlugin.contains("addIngredientInfo"), "superseded plain-text info tab should be removed");

        // Mixin 契约：按预计超速置 oversaturated、变更即 sendData、tick 尾部停机对齐
        String mixinSrc = readSource(
                "src/main/java/dimblend/experience/mixin/compat/simulated/AnalogTransmissionSpeedClampMixin.java");
        assertTrue(mixinSrc.contains("@Pseudo"));
        assertTrue(mixinSrc.contains("isProjectedOverspeedForStepUp"));
        assertTrue(mixinSrc.contains("clampBackEdgeModifier"));
        assertTrue(mixinSrc.contains("method = \"tick()V\""));
        assertTrue(mixinSrc.contains("self.sendData()"));
    }

    private static JsonObject readJson(String resourceRelative) throws IOException {
        Path path = moduleRoot().resolve("src/main/resources/" + resourceRelative);
        return JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static String readSource(String moduleRelative) throws IOException {
        return Files.readString(moduleRoot().resolve(moduleRelative), StandardCharsets.UTF_8);
    }

    private static Path moduleRoot() {
        for (Path dir = Path.of("").toAbsolutePath(); dir != null; dir = dir.getParent()) {
            if (Files.isRegularFile(dir.resolve("src/main/resources/dimblend_experience.mixins.json"))) {
                return dir;
            }
            Path nested = dir.resolve("dimblend-experience/src/main/resources/dimblend_experience.mixins.json");
            if (Files.isRegularFile(nested)) {
                return dir.resolve("dimblend-experience");
            }
        }
        throw new IllegalStateException("cannot locate dimblend-experience module root");
    }
}
