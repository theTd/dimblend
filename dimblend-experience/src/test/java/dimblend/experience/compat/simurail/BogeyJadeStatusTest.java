package dimblend.experience.compat.simurail;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import dimblend.experience.Config;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

/**
 * 物理转向架 Jade 状态：纯优先级判定（{@link BogeyJadeStatus}）、网络快照往返
 * （{@link BogeyJadeStatusPayload}）与客户端缓存（{@link ClientBogeyJadeStatus}）。
 *
 * <p>不跑 Bootstrap：只用到 {@code BlockPos} / {@code ResourceLocation} / {@code ResourceKey} /
 * {@code FriendlyByteBuf} 这些不依赖注册表冻结的类型。</p>
 */
class BogeyJadeStatusTest {

    private static final ResourceKey<Level> OVERWORLD =
            ResourceKey.create(Registries.DIMENSION, ResourceLocation.withDefaultNamespace("overworld"));
    private static final ResourceKey<Level> NETHER =
            ResourceKey.create(Registries.DIMENSION, ResourceLocation.withDefaultNamespace("the_nether"));

    /** 裸读 SERVER 配置值（未判 isLoaded；配置未加载/未同步时 Value#get() 会抛 IllegalStateException）。 */
    private static final Pattern CONFIG_GET = Pattern.compile("Config\\.([A-Z][A-Z0-9_]*)\\.get\\(\\)");
    private static final Pattern CAP_GET = Pattern.compile("Config\\.TRAIN_BRAKE_SIGNAL_CAP\\.get\\(\\)");
    private static final Pattern GUARDED_CAP_GET = Pattern.compile(
            "Config\\.isLoaded\\(\\)\\s*\\?\\s*Config\\.TRAIN_BRAKE_SIGNAL_CAP\\.get\\(\\)"
                    + "\\s*:\\s*Config\\.TRAIN_BRAKE_SIGNAL_CAP\\.getDefault\\(\\)");

    // ------------------------------------------------------------------ 常量与文案 key

    @Test
    void defaultWeightsMatchTheDocumentedOrder() {
        // 被动刹车按用户原话「任意一个刹车都算（整列车）」
        assertTrue(BogeyJadeStatus.PASSIVE_BRAKE_WHOLE_CONSIST);
        // B6 用户原话（批次 1225）：「最低速度即使刹车也会推动…只要被推了就显示」→ 被推动排在最高优先级
        assertTrue(BogeyJadeStatus.MIN_SPEED_HIGHEST_PRIORITY);
    }

    @Test
    void everyStatusHasAUniqueTranslationKey() {
        Map<BogeyJadeStatus, String> expected = new LinkedHashMap<>();
        expected.put(BogeyJadeStatus.OVERLOAD_BRAKE, "overload_brake");
        expected.put(BogeyJadeStatus.ACTIVE_BRAKE, "active_brake");
        expected.put(BogeyJadeStatus.PASSIVE_BRAKE, "passive_brake");
        expected.put(BogeyJadeStatus.DRIVING_FORWARD, "driving_forward");
        expected.put(BogeyJadeStatus.DRIVING_BACKWARD, "driving_backward");
        expected.put(BogeyJadeStatus.MIN_SPEED_PUSH, "min_speed_push");
        expected.put(BogeyJadeStatus.IDLE, "idle");

        assertEquals(expected.size(), BogeyJadeStatus.values().length);
        Set<String> keys = new HashSet<>();
        for (Map.Entry<BogeyJadeStatus, String> entry : expected.entrySet()) {
            BogeyJadeStatus status = entry.getKey();
            assertEquals(entry.getValue(), status.key());
            assertEquals("jade.dimblend_experience.bogey.status." + entry.getValue(), status.translationKey());
            assertTrue(keys.add(status.translationKey()), "duplicate translation key: " + status);
        }
    }

    @Test
    void idRoundTripsAndRejectsOutOfRange() {
        for (BogeyJadeStatus status : BogeyJadeStatus.values()) {
            assertEquals(status, BogeyJadeStatus.byId(status.id()));
            assertEquals(status, BogeyJadeStatus.byId(status.ordinal()));
        }
        assertNull(BogeyJadeStatus.byId(-1));
        assertNull(BogeyJadeStatus.byId(BogeyJadeStatus.values().length));
        assertNull(BogeyJadeStatus.byId(200));
    }

    // ------------------------------------------------------------------ 控制模式 → 主动刹车

    @Test
    void controlModeNamesMirrorSimurailWithoutDependingOnOrdinals() {
        assertEquals(BogeyJadeStatus.ControlMode.BRAKING, BogeyJadeStatus.controlModeOf(null));
        assertEquals(BogeyJadeStatus.ControlMode.BRAKING, BogeyJadeStatus.controlModeOf("BRAKING"));
        assertEquals(BogeyJadeStatus.ControlMode.BRAKING_INVERTED, BogeyJadeStatus.controlModeOf("BRAKING_INVERTED"));
        assertEquals(BogeyJadeStatus.ControlMode.STRENGTH, BogeyJadeStatus.controlModeOf("STRENGTH"));
        assertEquals(BogeyJadeStatus.ControlMode.STRENGTH_INVERTED,
                BogeyJadeStatus.controlModeOf("STRENGTH_INVERTED"));
        // 未知名字回落默认刹车模式（PhysicsBogeyOptions 的默认 controlMode 就是 BRAKING）
        assertEquals(BogeyJadeStatus.ControlMode.BRAKING, BogeyJadeStatus.controlModeOf("SOMETHING_NEW"));
    }

    @Test
    void brakingModeTreatsAnyPositiveSignalAsActiveBrake() {
        BogeyJadeStatus.ControlMode mode = BogeyJadeStatus.ControlMode.BRAKING;
        assertFalse(BogeyJadeStatus.activeRedstoneBrake(mode, 0.0D));
        assertFalse(BogeyJadeStatus.activeRedstoneBrake(mode, -0.5D));
        assertFalse(BogeyJadeStatus.activeRedstoneBrake(mode, Double.NaN));
        assertTrue(BogeyJadeStatus.activeRedstoneBrake(mode, 1e-9D));
        assertTrue(BogeyJadeStatus.activeRedstoneBrake(mode, 1.0D / 15.0D)); // E9 压顶后的默认强度
        assertTrue(BogeyJadeStatus.activeRedstoneBrake(mode, 0.5D));
        assertTrue(BogeyJadeStatus.activeRedstoneBrake(mode, 1.0D));
        assertTrue(BogeyJadeStatus.activeRedstoneBrake(mode, 2.0D)); // 越界按 1 夹紧
    }

    @Test
    void brakingInvertedModeBrakesUntilSignalIsFull() {
        BogeyJadeStatus.ControlMode mode = BogeyJadeStatus.ControlMode.BRAKING_INVERTED;
        assertTrue(BogeyJadeStatus.activeRedstoneBrake(mode, 0.0D)); // 无信号 = 满刹
        assertTrue(BogeyJadeStatus.activeRedstoneBrake(mode, 1.0D / 15.0D)); // 压顶后的弱信号仍在刹
        assertTrue(BogeyJadeStatus.activeRedstoneBrake(mode, 0.5D));
        assertTrue(BogeyJadeStatus.activeRedstoneBrake(mode, 0.999D));
        assertFalse(BogeyJadeStatus.activeRedstoneBrake(mode, 1.0D)); // 满信号 = 松刹
        assertFalse(BogeyJadeStatus.activeRedstoneBrake(mode, 2.0D)); // 夹紧到 1 = 松刹
        assertFalse(BogeyJadeStatus.activeRedstoneBrake(mode, Double.NaN));
        assertFalse(BogeyJadeStatus.activeRedstoneBrake(mode, Double.POSITIVE_INFINITY)); // 夹紧到 1 = 松刹
    }

    @Test
    void strengthModesNeverCountAsActiveBrake() {
        for (BogeyJadeStatus.ControlMode mode : new BogeyJadeStatus.ControlMode[] {
                BogeyJadeStatus.ControlMode.STRENGTH, BogeyJadeStatus.ControlMode.STRENGTH_INVERTED}) {
            for (double strength : new double[] {-1.0D, 0.0D, 1.0D / 15.0D, 0.5D, 1.0D, 2.0D}) {
                assertFalse(BogeyJadeStatus.activeRedstoneBrake(mode, strength),
                        mode + " strength=" + strength);
            }
        }
        assertFalse(BogeyJadeStatus.activeRedstoneBrake(null, 0.5D));
    }

    // ------------------------------------------------------------------ 驱动方向（facing × 转速 × 控制模式）

    @Test
    void hasDriveForceMatchesStrengthScalingSemantics() {
        // BRAKING* 模式应力与红石强度无关，恒有驱动力
        assertTrue(BogeyJadeStatus.hasDriveForce(BogeyJadeStatus.ControlMode.BRAKING, 0.0D));
        assertTrue(BogeyJadeStatus.hasDriveForce(BogeyJadeStatus.ControlMode.BRAKING, 1.0D));
        assertTrue(BogeyJadeStatus.hasDriveForce(BogeyJadeStatus.ControlMode.BRAKING_INVERTED, 0.0D));
        assertTrue(BogeyJadeStatus.hasDriveForce(BogeyJadeStatus.ControlMode.BRAKING_INVERTED, 1.0D));
        // null 回落默认 BRAKING
        assertTrue(BogeyJadeStatus.hasDriveForce(null, 0.0D));

        // STRENGTH：强度 > 0 才有驱动力，0（无红石）没有
        BogeyJadeStatus.ControlMode strength = BogeyJadeStatus.ControlMode.STRENGTH;
        assertFalse(BogeyJadeStatus.hasDriveForce(strength, 0.0D));
        assertFalse(BogeyJadeStatus.hasDriveForce(strength, -1.0D));
        assertFalse(BogeyJadeStatus.hasDriveForce(strength, Double.NaN));
        assertTrue(BogeyJadeStatus.hasDriveForce(strength, 1.0D / 15.0D)); // E9 压顶后的默认强度
        assertTrue(BogeyJadeStatus.hasDriveForce(strength, 0.5D));
        assertTrue(BogeyJadeStatus.hasDriveForce(strength, 1.0D));
        assertTrue(BogeyJadeStatus.hasDriveForce(strength, 2.0D)); // 夹紧到 1 仍有

        // STRENGTH_INVERTED：强度 < 1 才有驱动力，满信号 = 0 驱动力
        BogeyJadeStatus.ControlMode inverted = BogeyJadeStatus.ControlMode.STRENGTH_INVERTED;
        assertTrue(BogeyJadeStatus.hasDriveForce(inverted, 0.0D));
        assertTrue(BogeyJadeStatus.hasDriveForce(inverted, -1.0D));
        assertTrue(BogeyJadeStatus.hasDriveForce(inverted, 1.0D - 1.0D / 15.0D));
        assertTrue(BogeyJadeStatus.hasDriveForce(inverted, 0.5D));
        assertFalse(BogeyJadeStatus.hasDriveForce(inverted, 1.0D));
        assertFalse(BogeyJadeStatus.hasDriveForce(inverted, 2.0D));
        assertFalse(BogeyJadeStatus.hasDriveForce(inverted, Double.POSITIVE_INFINITY));
        assertFalse(BogeyJadeStatus.hasDriveForce(inverted, Double.NaN));
    }

    @Test
    void strengthModesWithZeroEffectiveStrengthResolveToIdleInsteadOfDriving() {
        BogeyJadeStatus.ControlMode strength = BogeyJadeStatus.ControlMode.STRENGTH;
        BogeyJadeStatus.ControlMode inverted = BogeyJadeStatus.ControlMode.STRENGTH_INVERTED;

        // STRENGTH 强度 0：转速再高也没有驱动力 -> 驱动方向 0 -> 判定 IDLE（不是驱动中）
        for (float speed : new float[] {64.0F, -64.0F}) {
            int dir = BogeyJadeStatus.driveDirection(true, speed, 1, strength, 0.0D);
            assertEquals(0, dir, "STRENGTH@0 speed=" + speed);
            assertEquals(BogeyJadeStatus.IDLE, BogeyJadeStatus.resolve(
                    new BogeyJadeStatus.Input(true, false, false, false, dir, false)));
        }
        // STRENGTH 强度 > 0：按转速符号显示前进 / 后退
        int forward = BogeyJadeStatus.driveDirection(true, 64.0F, 1, strength, 1.0D / 15.0D);
        int backward = BogeyJadeStatus.driveDirection(true, -64.0F, 1, strength, 1.0D);
        assertEquals(1, forward);
        assertEquals(-1, backward);
        assertEquals(BogeyJadeStatus.DRIVING_FORWARD, BogeyJadeStatus.resolve(
                new BogeyJadeStatus.Input(true, false, false, false, forward, false)));
        assertEquals(BogeyJadeStatus.DRIVING_BACKWARD, BogeyJadeStatus.resolve(
                new BogeyJadeStatus.Input(true, false, false, false, backward, false)));

        // STRENGTH_INVERTED 满信号 (1.0)：有效强度 1 - 1 = 0 -> 无驱动力 -> IDLE
        for (float speed : new float[] {64.0F, -64.0F}) {
            int dir = BogeyJadeStatus.driveDirection(true, speed, 1, inverted, 1.0D);
            assertEquals(0, dir, "STRENGTH_INVERTED@1.0 speed=" + speed);
            assertEquals(BogeyJadeStatus.IDLE, BogeyJadeStatus.resolve(
                    new BogeyJadeStatus.Input(true, false, false, false, dir, false)));
        }
        // STRENGTH_INVERTED 强度 < 1：按转速符号显示前进 / 后退
        int invForward = BogeyJadeStatus.driveDirection(true, 64.0F, 1, inverted, 0.0D);
        int invBackward = BogeyJadeStatus.driveDirection(true, -64.0F, 1, inverted, 0.5D);
        assertEquals(1, invForward);
        assertEquals(-1, invBackward);
        assertEquals(BogeyJadeStatus.DRIVING_FORWARD, BogeyJadeStatus.resolve(
                new BogeyJadeStatus.Input(true, false, false, false, invForward, false)));
        assertEquals(BogeyJadeStatus.DRIVING_BACKWARD, BogeyJadeStatus.resolve(
                new BogeyJadeStatus.Input(true, false, false, false, invBackward, false)));

        // BRAKING* 模式不受强度影响（3 参重载等价于 BRAKING, 0.0）
        assertEquals(1, BogeyJadeStatus.driveDirection(true, 64.0F, 1,
                BogeyJadeStatus.ControlMode.BRAKING, 0.0D));
        assertEquals(1, BogeyJadeStatus.driveDirection(true, 64.0F, 1,
                BogeyJadeStatus.ControlMode.BRAKING_INVERTED, 1.0D));
        assertEquals(1, BogeyJadeStatus.driveDirection(true, 64.0F, 1));
        // 停用 / 死区 / NaN 防御在新重载上同样生效
        assertEquals(0, BogeyJadeStatus.driveDirection(false, 64.0F, 1, strength, 1.0D));
        assertEquals(0, BogeyJadeStatus.driveDirection(true, 0.0F, 1, strength, 1.0D));
        assertEquals(0, BogeyJadeStatus.driveDirection(true, Float.NaN, 1, strength, 1.0D));
        assertEquals(0, BogeyJadeStatus.driveDirection(true, 64.0F, 0, strength, 1.0D));
        assertEquals(0, BogeyJadeStatus.driveDirection(true, 64.0F, 1, strength, Double.NaN));
        assertEquals(0, BogeyJadeStatus.driveDirection(true, 64.0F, 1, inverted, Double.NaN));
    }

    @Test
    void horizontalFacingAxisStepsMatchSimurailDriveMath() {
        // PhysicsBogeyAxle#updateTrackForces:
        // targetSpeed = getSpeed() * axleTargetSpeedFactor * getFacing().getAxisDirection().getStep()
        assertEquals(1, Direction.EAST.getAxisDirection().getStep());
        assertEquals(1, Direction.SOUTH.getAxisDirection().getStep());
        assertEquals(-1, Direction.WEST.getAxisDirection().getStep());
        assertEquals(-1, Direction.NORTH.getAxisDirection().getStep());
    }

    @Test
    void driveDirectionCoversAllFourFacingsWithBothSpeedSigns() {
        for (Direction facing : new Direction[] {Direction.EAST, Direction.SOUTH, Direction.WEST, Direction.NORTH}) {
            int step = facing.getAxisDirection().getStep();
            boolean positiveSpeedIsForward = step > 0;
            assertEquals(positiveSpeedIsForward ? 1 : -1, BogeyJadeStatus.driveDirection(true, 64.0F, step),
                    facing + " speed=+64");
            assertEquals(positiveSpeedIsForward ? -1 : 1, BogeyJadeStatus.driveDirection(true, -64.0F, step),
                    facing + " speed=-64");
            assertEquals(0, BogeyJadeStatus.driveDirection(true, 0.0F, step), facing + " speed=0");
        }
    }

    @Test
    void driveDirectionHonoursEpsilonAndDisabledFlag() {
        assertEquals(0, BogeyJadeStatus.driveDirection(true, BogeyJadeStatus.DRIVE_SPEED_EPSILON, 1));
        assertEquals(0, BogeyJadeStatus.driveDirection(true, -BogeyJadeStatus.DRIVE_SPEED_EPSILON, 1));
        assertEquals(0, BogeyJadeStatus.driveDirection(true, 1.0e-4F, 1)); // 1e-4f 的 float 值 ≤ 死区
        assertEquals(1, BogeyJadeStatus.driveDirection(true, 1.01e-4F, 1));
        assertEquals(-1, BogeyJadeStatus.driveDirection(true, -1.01e-4F, 1));

        // 停用转向架即使有转速也不显示驱动
        assertEquals(0, BogeyJadeStatus.driveDirection(false, 64.0F, 1));
        assertEquals(0, BogeyJadeStatus.driveDirection(false, -64.0F, -1));
        // 非水平朝向 / NaN 防御
        assertEquals(0, BogeyJadeStatus.driveDirection(true, 64.0F, 0));
        assertEquals(0, BogeyJadeStatus.driveDirection(true, Float.NaN, 1));
    }

    @Test
    void inputNormalisesDriveDirectionToSign() {
        assertEquals(1, new BogeyJadeStatus.Input(true, false, false, false, 25, false).driveDirection());
        assertEquals(-1, new BogeyJadeStatus.Input(true, false, false, false, -9, false).driveDirection());
        assertEquals(0, new BogeyJadeStatus.Input(true, false, false, false, 0, false).driveDirection());
    }

    // ------------------------------------------------------------------ 优先级矩阵

    private static BogeyJadeStatus.Input idle() {
        return new BogeyJadeStatus.Input(true, false, false, false, 0, false);
    }

    @Test
    void resolvesEverySingleStateWhenOnlyThatInputIsSet() {
        assertEquals(BogeyJadeStatus.OVERLOAD_BRAKE,
                BogeyJadeStatus.resolve(new BogeyJadeStatus.Input(true, true, false, false, 0, false)));
        assertEquals(BogeyJadeStatus.ACTIVE_BRAKE,
                BogeyJadeStatus.resolve(new BogeyJadeStatus.Input(true, false, true, false, 0, false)));
        assertEquals(BogeyJadeStatus.PASSIVE_BRAKE,
                BogeyJadeStatus.resolve(new BogeyJadeStatus.Input(true, false, false, true, 0, false)));
        assertEquals(BogeyJadeStatus.DRIVING_FORWARD,
                BogeyJadeStatus.resolve(new BogeyJadeStatus.Input(true, false, false, false, 1, false)));
        assertEquals(BogeyJadeStatus.DRIVING_BACKWARD,
                BogeyJadeStatus.resolve(new BogeyJadeStatus.Input(true, false, false, false, -1, false)));
        assertEquals(BogeyJadeStatus.MIN_SPEED_PUSH,
                BogeyJadeStatus.resolve(new BogeyJadeStatus.Input(true, false, false, false, 0, true)));
        assertEquals(BogeyJadeStatus.IDLE, BogeyJadeStatus.resolve(idle()));
    }

    @Test
    void minSpeedPushOutranksEveryOtherStateWhileEnabled() {
        // B6 用户原话：最低速度即使刹车也会推动，权重推到最高，只要启动（enabled）且被推了就显示
        assertEquals(BogeyJadeStatus.MIN_SPEED_PUSH, BogeyJadeStatus.resolve(
                new BogeyJadeStatus.Input(true, true, true, true, 1, true)), "压过 过载+主动+被动刹车+前进");
        assertEquals(BogeyJadeStatus.MIN_SPEED_PUSH, BogeyJadeStatus.resolve(
                new BogeyJadeStatus.Input(true, true, true, true, -1, true)), "压过 过载+主动+被动刹车+后退");
        assertEquals(BogeyJadeStatus.MIN_SPEED_PUSH, BogeyJadeStatus.resolve(
                new BogeyJadeStatus.Input(true, true, false, false, 0, true)), "压过 过载刹车");
        assertEquals(BogeyJadeStatus.MIN_SPEED_PUSH, BogeyJadeStatus.resolve(
                new BogeyJadeStatus.Input(true, false, true, false, 0, true)), "压过 主动刹车");
        assertEquals(BogeyJadeStatus.MIN_SPEED_PUSH, BogeyJadeStatus.resolve(
                new BogeyJadeStatus.Input(true, false, false, true, 0, true)), "压过 被动刹车");
        assertEquals(BogeyJadeStatus.MIN_SPEED_PUSH, BogeyJadeStatus.resolve(
                new BogeyJadeStatus.Input(true, false, false, false, 1, true)), "压过 驱动中-前进");
        assertEquals(BogeyJadeStatus.MIN_SPEED_PUSH, BogeyJadeStatus.resolve(
                new BogeyJadeStatus.Input(true, false, false, false, -1, true)), "压过 驱动中-后退");
        assertEquals(BogeyJadeStatus.MIN_SPEED_PUSH, BogeyJadeStatus.resolve(
                new BogeyJadeStatus.Input(true, false, false, false, 0, true)), "压过 闲置");
    }

    @Test
    void overloadOutranksActivePassiveDriveAndIdleWhenNotPushed() {
        BogeyJadeStatus.Input all = new BogeyJadeStatus.Input(true, true, true, true, 1, false);
        assertEquals(BogeyJadeStatus.OVERLOAD_BRAKE, BogeyJadeStatus.resolve(all));
        assertEquals(BogeyJadeStatus.OVERLOAD_BRAKE, BogeyJadeStatus.resolve(
                new BogeyJadeStatus.Input(true, true, false, false, 0, false)));
    }

    @Test
    void activeRedstoneBrakeOutranksPassiveDriveAndIdleWhenNotPushed() {
        BogeyJadeStatus.Input input = new BogeyJadeStatus.Input(true, false, true, true, 1, false);
        assertEquals(BogeyJadeStatus.ACTIVE_BRAKE, BogeyJadeStatus.resolve(input));
        assertEquals(BogeyJadeStatus.ACTIVE_BRAKE, BogeyJadeStatus.resolve(
                new BogeyJadeStatus.Input(true, false, true, false, 0, false)));
    }

    @Test
    void passiveBrakeOutranksDriveAndIdleButNotActive() {
        BogeyJadeStatus.Input input = new BogeyJadeStatus.Input(true, false, false, true, -1, false);
        assertEquals(BogeyJadeStatus.PASSIVE_BRAKE, BogeyJadeStatus.resolve(input));
        assertEquals(BogeyJadeStatus.PASSIVE_BRAKE, BogeyJadeStatus.resolve(
                new BogeyJadeStatus.Input(true, false, false, true, 0, false)));
        // 主动刹车仍压过被动
        assertEquals(BogeyJadeStatus.ACTIVE_BRAKE, BogeyJadeStatus.resolve(
                new BogeyJadeStatus.Input(true, false, true, true, 0, false)));
    }

    @Test
    void driveOutranksIdleAndLosesToMinSpeedWhenPushed() {
        BogeyJadeStatus.Input forward = new BogeyJadeStatus.Input(true, false, false, false, 1, false);
        BogeyJadeStatus.Input backward = new BogeyJadeStatus.Input(true, false, false, false, -1, false);
        assertEquals(BogeyJadeStatus.DRIVING_FORWARD, BogeyJadeStatus.resolve(forward));
        assertEquals(BogeyJadeStatus.DRIVING_BACKWARD, BogeyJadeStatus.resolve(backward));
        // 低转速推进、甚至踩着刹车：只要正在被最低速推着走，一律显示「被不明力量推动中？」
        assertEquals(BogeyJadeStatus.MIN_SPEED_PUSH, BogeyJadeStatus.resolve(
                new BogeyJadeStatus.Input(true, false, false, false, 1, true)));
        assertEquals(BogeyJadeStatus.MIN_SPEED_PUSH, BogeyJadeStatus.resolve(
                new BogeyJadeStatus.Input(true, false, false, false, -1, true)));
        assertEquals(BogeyJadeStatus.MIN_SPEED_PUSH, BogeyJadeStatus.resolve(
                new BogeyJadeStatus.Input(true, true, true, false, 1, true)));
    }

    @Test
    void disabledBogeyIsAlwaysIdle() {
        assertEquals(BogeyJadeStatus.IDLE, BogeyJadeStatus.resolve(new BogeyJadeStatus.Input(
                false, false, false, false, 0, false)));
        // 停用优先于一切：红石、锁存、被动、驱动、推车全部不显示（即使被最低速推着也恒为闲置）
        BogeyJadeStatus.Input everything = new BogeyJadeStatus.Input(false, true, true, true, 1, true);
        assertEquals(BogeyJadeStatus.IDLE, BogeyJadeStatus.resolve(everything));
        assertEquals(BogeyJadeStatus.IDLE, BogeyJadeStatus.resolve(
                new BogeyJadeStatus.Input(false, false, false, false, 0, true)));
    }

    // ------------------------------------------------------------------ 载荷编解码

    @Test
    void payloadHasStableWireId() {
        assertEquals(ResourceLocation.fromNamespaceAndPath("dimblend_experience", "bogey_jade_status"),
                BogeyJadeStatusPayload.TYPE.id());
        BogeyJadeStatusPayload payload = new BogeyJadeStatusPayload(OVERWORLD, Map.of());
        assertEquals(BogeyJadeStatusPayload.TYPE, payload.type());
    }

    @Test
    void payloadRoundTripsEveryStatusIncludingLargePlotCoordinates() {
        Map<BlockPos, BogeyJadeStatus> statuses = new LinkedHashMap<>();
        statuses.put(new BlockPos(0, 64, 0), BogeyJadeStatus.IDLE);
        statuses.put(new BlockPos(20_000_000, -5, -30_000_000), BogeyJadeStatus.OVERLOAD_BRAKE);
        for (BogeyJadeStatus status : BogeyJadeStatus.values()) {
            statuses.put(new BlockPos(1000 + status.ordinal(), 12, -77), status);
        }

        BogeyJadeStatusPayload payload = new BogeyJadeStatusPayload(OVERWORLD, statuses);
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        BogeyJadeStatusPayload.STREAM_CODEC.encode(buf, payload);
        BogeyJadeStatusPayload decoded = BogeyJadeStatusPayload.STREAM_CODEC.decode(buf);

        assertEquals(OVERWORLD, decoded.dim());
        assertEquals(statuses, decoded.statuses());
        assertEquals(0, buf.readableBytes(), "decoder must consume the whole frame");
    }

    @Test
    void payloadRoundTripsEmptySnapshotAndDefendsAgainstNullMap() {
        for (BogeyJadeStatusPayload payload : new BogeyJadeStatusPayload[] {
                new BogeyJadeStatusPayload(NETHER, Map.of()),
                new BogeyJadeStatusPayload(NETHER, null)}) {
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
            BogeyJadeStatusPayload.STREAM_CODEC.encode(buf, payload);
            BogeyJadeStatusPayload decoded = BogeyJadeStatusPayload.STREAM_CODEC.decode(buf);
            assertEquals(NETHER, decoded.dim());
            assertTrue(decoded.statuses().isEmpty());
            assertEquals(0, buf.readableBytes());
        }
    }

    @Test
    void payloadMapIsDefensivelyCopiedAndUnmodifiable() {
        Map<BlockPos, BogeyJadeStatus> source = new LinkedHashMap<>();
        BlockPos pos = new BlockPos(1, 2, 3);
        source.put(pos, BogeyJadeStatus.ACTIVE_BRAKE);
        BogeyJadeStatusPayload payload = new BogeyJadeStatusPayload(OVERWORLD, source);
        source.clear();
        assertEquals(Map.of(pos, BogeyJadeStatus.ACTIVE_BRAKE), payload.statuses());
        assertThrows(UnsupportedOperationException.class,
                () -> payload.statuses().put(new BlockPos(9, 9, 9), BogeyJadeStatus.IDLE));
    }

    @Test
    void decoderSkipsUnknownStatusIdButKeepsReadingTheFrame() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeResourceLocation(OVERWORLD.location());
        buf.writeVarInt(3);
        buf.writeInt(1);
        buf.writeInt(2);
        buf.writeInt(3);
        buf.writeByte(99); // 未知 id
        buf.writeInt(4);
        buf.writeInt(5);
        buf.writeInt(6);
        buf.writeByte(BogeyJadeStatus.ACTIVE_BRAKE.id());
        buf.writeInt(7);
        buf.writeInt(8);
        buf.writeInt(9);
        buf.writeByte(-3); // 负数 id 也当未知跳过

        BogeyJadeStatusPayload decoded = BogeyJadeStatusPayload.STREAM_CODEC.decode(buf);
        assertEquals(OVERWORLD, decoded.dim());
        assertEquals(Map.of(new BlockPos(4, 5, 6), BogeyJadeStatus.ACTIVE_BRAKE), decoded.statuses());
        assertEquals(0, buf.readableBytes());
    }

    @Test
    void decoderCapsStoredEntriesButStillConsumesTheWholeFrame() {
        int overflow = 3;
        int total = BogeyJadeStatusPayload.MAX_ENTRIES + overflow;
        Map<BlockPos, BogeyJadeStatus> statuses = new LinkedHashMap<>();
        for (int i = 0; i < total; i++) {
            statuses.put(new BlockPos(i, 0, 0), BogeyJadeStatus.IDLE);
        }
        BogeyJadeStatusPayload payload = new BogeyJadeStatusPayload(OVERWORLD, statuses);

        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        BogeyJadeStatusPayload.STREAM_CODEC.encode(buf, payload);
        BogeyJadeStatusPayload decoded = BogeyJadeStatusPayload.STREAM_CODEC.decode(buf);

        assertEquals(BogeyJadeStatusPayload.MAX_ENTRIES, decoded.statuses().size());
        assertEquals(BogeyJadeStatus.IDLE, decoded.statuses().get(new BlockPos(0, 0, 0)));
        assertEquals(BogeyJadeStatus.IDLE,
                decoded.statuses().get(new BlockPos(BogeyJadeStatusPayload.MAX_ENTRIES - 1, 0, 0)));
        assertFalse(decoded.statuses().containsKey(new BlockPos(BogeyJadeStatusPayload.MAX_ENTRIES, 0, 0)));
        assertEquals(0, buf.readableBytes(), "overflow entries must still be consumed from the stream");
    }

    // ------------------------------------------------------------------ 客户端缓存

    @Test
    void clientCacheLookupReturnsNullWhenAbsentAndNeverInventsStatus() {
        ClientBogeyJadeStatus.reset();
        BlockPos pos = new BlockPos(10, 20, 30);
        assertNull(ClientBogeyJadeStatus.get(OVERWORLD, pos));
        assertNull(ClientBogeyJadeStatus.get(OVERWORLD, null));
        assertNull(ClientBogeyJadeStatus.get((ResourceKey<Level>) null, pos));
        Level nullLevel = null;
        assertNull(ClientBogeyJadeStatus.get(nullLevel, pos));
        ClientBogeyJadeStatus.accept(null);
        assertNull(ClientBogeyJadeStatus.get(OVERWORLD, pos));
    }

    @Test
    void clientCacheReplacesWholeDimensionAndPrunesRemovedBogeys() {
        ClientBogeyJadeStatus.reset();
        BlockPos oldPos = new BlockPos(1, 2, 3);
        BlockPos newPos = new BlockPos(7, 7, 7);
        BlockPos netherPos = new BlockPos(1, 2, 3);

        ClientBogeyJadeStatus.accept(new BogeyJadeStatusPayload(OVERWORLD,
                Map.of(oldPos, BogeyJadeStatus.ACTIVE_BRAKE)));
        assertEquals(BogeyJadeStatus.ACTIVE_BRAKE, ClientBogeyJadeStatus.get(OVERWORLD, oldPos));
        assertNull(ClientBogeyJadeStatus.get(NETHER, netherPos));

        // 同维度整份替换：旧坐标被剪掉
        ClientBogeyJadeStatus.accept(new BogeyJadeStatusPayload(OVERWORLD,
                Map.of(newPos, BogeyJadeStatus.DRIVING_FORWARD)));
        assertNull(ClientBogeyJadeStatus.get(OVERWORLD, oldPos));
        assertEquals(BogeyJadeStatus.DRIVING_FORWARD, ClientBogeyJadeStatus.get(OVERWORLD, newPos));

        // 别的维度互不影响
        ClientBogeyJadeStatus.accept(new BogeyJadeStatusPayload(NETHER,
                Map.of(netherPos, BogeyJadeStatus.MIN_SPEED_PUSH)));
        assertEquals(BogeyJadeStatus.MIN_SPEED_PUSH, ClientBogeyJadeStatus.get(NETHER, netherPos));
        assertEquals(BogeyJadeStatus.DRIVING_FORWARD, ClientBogeyJadeStatus.get(OVERWORLD, newPos));

        // 空快照（服务端该维度已无转向架）= 清掉该维度
        ClientBogeyJadeStatus.accept(new BogeyJadeStatusPayload(OVERWORLD, Map.of()));
        assertNull(ClientBogeyJadeStatus.get(OVERWORLD, newPos));
        assertEquals(BogeyJadeStatus.MIN_SPEED_PUSH, ClientBogeyJadeStatus.get(NETHER, netherPos));

        // 登出清空所有维度
        ClientBogeyJadeStatus.reset();
        assertNull(ClientBogeyJadeStatus.get(NETHER, netherPos));
        assertNull(ClientBogeyJadeStatus.get(OVERWORLD, newPos));
    }

    // ------------------------------------------------------------------ B6 配置未加载守卫回归

    @Test
    void brakeSignalCapDefaultIsReadableWithoutLoadingTheServerConfig() {
        // 服务端 SERVER 配置尚未加载/同步时 get() 会抛 IllegalStateException；getDefault() 必须可用
        int cap = Config.TRAIN_BRAKE_SIGNAL_CAP.getDefault();
        assertTrue(cap >= 1 && cap <= 15, "default trainBrakeSignalCap must be in [1, 15] but was " + cap);
        assertEquals(1, cap);
    }

    @Test
    void brakeSignalCapMixinGuardsConfigGetWithIsLoaded() throws Exception {
        Path moduleRoot = moduleRoot();
        Path mixin = moduleRoot.resolve(
                "src/main/java/dimblend/experience/mixin/compat/simurail/PhysicsBogeyBrakeSignalCapMixin.java");
        assertTrue(Files.exists(mixin), "Missing mixin source: " + mixin);
        String code = stripComments(Files.readString(mixin));
        int capGets = countMatches(code, CAP_GET);
        assertTrue(capGets > 0, "mixin must clamp via Config.TRAIN_BRAKE_SIGNAL_CAP");
        assertEquals(capGets, countMatches(code, GUARDED_CAP_GET),
                "every Config.TRAIN_BRAKE_SIGNAL_CAP.get() must be guarded by "
                        + "Config.isLoaded() ? ...get() : ...getDefault()");
    }

    @Test
    void jadeStatusSyncAndProviderNeverReadConfigValuesUnguarded() throws Exception {
        Path moduleRoot = moduleRoot();
        for (String relative : new String[] {
                "src/main/java/dimblend/experience/compat/simurail/BogeyJadeStatusSync.java",
                "src/main/java/dimblend/experience/compat/jade/PhysicsBogeyJadeProvider.java"}) {
            Path source = moduleRoot.resolve(relative);
            assertTrue(Files.exists(source), "Missing source: " + source);
            String code = stripComments(Files.readString(source));
            Matcher matcher = CONFIG_GET.matcher(code);
            while (matcher.find()) {
                int lineStart = code.lastIndexOf('\n', matcher.start()) + 1;
                int lineEnd = code.indexOf('\n', matcher.end());
                String line = code.substring(lineStart, lineEnd < 0 ? code.length() : lineEnd);
                assertTrue(line.contains("Config.isLoaded()"),
                        relative + ": unguarded config read `" + matcher.group() + "` in line: " + line.trim());
            }
        }
        // BogeyJadeStatusSync 的锁存查询会经 TrainDeadmanBrake.isLatched 读取 SERVER 配置，必须显式短路保护
        String sync = stripComments(Files.readString(moduleRoot.resolve(
                "src/main/java/dimblend/experience/compat/simurail/BogeyJadeStatusSync.java")));
        assertTrue(sync.contains("Config.isLoaded() && TrainDeadmanBrake.isLatched("),
                "lockout lookup must stay guarded by Config.isLoaded()");
    }

    private static String stripComments(String source) {
        return source.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("(?m)//.*$", "");
    }

    private static int countMatches(String text, Pattern pattern) {
        Matcher matcher = pattern.matcher(text);
        int count = 0;
        while (matcher.find()) {
            count++;
        }
        return count;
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
        throw new IllegalStateException(
                "cannot locate dimblend-experience module root above " + Path.of("").toAbsolutePath());
    }

    @Test
    void clientCacheAcceptsTheDecodedPayloadDirectly() {
        ClientBogeyJadeStatus.reset();
        BlockPos pos = new BlockPos(50, -3, 88);
        Map<BlockPos, BogeyJadeStatus> statuses = new LinkedHashMap<>();
        statuses.put(pos, BogeyJadeStatus.PASSIVE_BRAKE);
        statuses.put(new BlockPos(51, -3, 88), BogeyJadeStatus.DRIVING_BACKWARD);

        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        BogeyJadeStatusPayload.STREAM_CODEC.encode(buf, new BogeyJadeStatusPayload(OVERWORLD, statuses));
        BogeyJadeStatusPayload decoded = BogeyJadeStatusPayload.STREAM_CODEC.decode(buf);
        assertNotNull(decoded);

        ClientBogeyJadeStatus.accept(decoded);
        assertEquals(BogeyJadeStatus.PASSIVE_BRAKE, ClientBogeyJadeStatus.get(OVERWORLD, pos));
        assertEquals(BogeyJadeStatus.DRIVING_BACKWARD, ClientBogeyJadeStatus.get(OVERWORLD, new BlockPos(51, -3, 88)));
        ClientBogeyJadeStatus.reset();
    }
}