package dimblend.experience.compat.coldsweat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

/**
 * 灵魂之泉灯：容量回到 ColdSweat 原版 {@code 64.0}（256 实验已于 2026-12-04 整体回退）。
 *
 * <p>这组断言是回退的防回归网：{@link SoulspringLampRules} 里再出现 256、或者
 * {@code SoulspringLampItemMixin} 的三个夹紧口子被人顺手删掉，这里都会红。</p>
 */
class SoulspringLampRulesTest {

    @Test
    void capacityIsVanilla64() {
        assertEquals(64.0D, SoulspringLampRules.CAPACITY, 1.0e-9,
                "容量必须等于 ColdSweat 原版的 64，不允许再回 256");
        assertEquals(0.6D, SoulspringLampRules.VANILLA_STRENGTH, 1.0e-9,
                "0.6 是 ColdSweat item.toml 的出厂强度，改了就连同注释一起改");
    }

    @Test
    void clampFuelPinsToCapacity() {
        assertEquals(0.0D, SoulspringLampRules.clampFuel(-1.0D), 1.0e-9);
        assertEquals(0.0D, SoulspringLampRules.clampFuel(-0.0D), 1.0e-9);
        assertEquals(64.0D, SoulspringLampRules.clampFuel(64.0D), 1.0e-9);
        assertEquals(64.0D, SoulspringLampRules.clampFuel(64.5D), 1.0e-9);
        assertEquals(64.0D, SoulspringLampRules.clampFuel(256.0D), 1.0e-9,
                "老存档里的 256 灯读出来必须是 64");
        assertEquals(12.5D, SoulspringLampRules.clampFuel(12.5D), 1.0e-9);
    }

    @Test
    void clampFuelTreatsNonFiniteAsZero() {
        // Math.min(64, Math.max(0, NaN)) 仍然是 NaN——必须先判 isFinite，否则燃料条会一路 NaN。
        assertEquals(0.0D, SoulspringLampRules.clampFuel(Double.NaN), 1.0e-9);
        assertEquals(0.0D, SoulspringLampRules.clampFuel(Double.POSITIVE_INFINITY), 1.0e-9);
        assertEquals(0.0D, SoulspringLampRules.clampFuel(Double.NEGATIVE_INFINITY), 1.0e-9);
    }

    @Test
    void strengthFloorIsIndependentFromCapacity() {
        assertEquals(0.80D, SoulspringLampRules.MIN_STRENGTH, 1.0e-9);
        assertEquals(0.80D, SoulspringLampRules.effectiveStrength(0.6D), 1.0e-9);
        assertEquals(0.80D, SoulspringLampRules.effectiveStrength(-5.0D), 1.0e-9);
        assertEquals(0.95D, SoulspringLampRules.effectiveStrength(0.95D), 1.0e-9);
    }

    @Test
    void rulesSourceNoLongerMentionsThe256Experiment() throws IOException {
        String source = read("src/main/java/dimblend/experience/compat/coldsweat/SoulspringLampRules.java");
        assertFalse(source.contains("LEGACY_CAPACITY"), "256 实验的 LEGACY_CAPACITY 常量必须已删除");
        assertFalse(source.contains("tooltipWidth"), "256 实验的提示条宽度必须已删除");
        assertFalse(source.contains("flameTier"), "256 实验的三段火焰档位必须已删除");
        assertFalse(source.contains("modelState"), "256 实验的模型状态必须已删除");
        assertFalse(source.contains("256.0"), "CAPACITY 不允许再出现 256.0");
    }

    @Test
    void itemMixinKeepsAllThreeClampHooksAndTheDimensionGate() throws IOException {
        String mixin = read("src/main/java/dimblend/experience/mixin/compat/coldsweat/SoulspringLampItemMixin.java");
        assertTrue(mixin.contains("getFuel(Lnet/minecraft/world/item/ItemStack;)D"),
                "getFuel RETURN 夹必须保留：所有读取方都要看到 ≤64");
        assertTrue(mixin.contains("setFuel(Lnet/minecraft/world/item/ItemStack;D)V"),
                "setFuel 入参夹必须保留：所有写路径共用");
        assertTrue(mixin.contains("inventoryTick(Lnet/minecraft/world/item/ItemStack;"
                + "Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;IZ)V"),
                "inventoryTick 写回口必须保留：老存档的超限灯要在服务端一次性归一化");
        assertTrue(mixin.contains("ModItemComponents.SOULSPRING_LAMP_DATA"),
                "写回必须读组件本体——getFuel 已被夹过，看不到原始超限值");
        assertTrue(mixin.contains("RotatingDimension.is(level)"),
                "旋转维度放行是另一条规则，回退容量不许顺手删掉它");
        assertTrue(Files.exists(resolve("src/main/java/dimblend/experience/compat/coldsweat/SoulspringLampRules.java")),
                "SoulspringLampRules 必须存在（SoulLampTempModifierMixin 仍在用它的强度下限）");
    }

    private static Path resolve(String relative) {
        Path module = Path.of("").toAbsolutePath();
        Path direct = module.resolve(relative);
        if (Files.exists(direct)) {
            return direct;
        }
        return module.resolve("dimblend-experience").resolve(relative);
    }

    private static String read(String relative) throws IOException {
        Path path = resolve(relative);
        assertTrue(Files.exists(path), "missing source " + path);
        return Files.readString(path);
    }
}
