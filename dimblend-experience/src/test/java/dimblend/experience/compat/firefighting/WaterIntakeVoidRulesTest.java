package dimblend.experience.compat.firefighting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

/**
 * 虚空超频抽水机的纯规则契约（R4，R6 后按新口径更新）。
 *
 * <p>这些数字不是随手写的，每一个都能在别处换来"不生效"或"生效过头"：</p>
 * <ul>
 *   <li>{@link WaterIntakeVoidRules#VOID_PUMP_RATE} 必须等于机器自己在 256 rpm 下算出来的
 *       {@code getPumpRate()}（{@code max(1, (int)(|speed| / 2))}）——两处不一致就会出现
 *       "转速显示 256 但产水按 1 mB/t 走"这种只在一个方法里生效的鬼故事；</li>
 *   <li>{@code spraysIntoOpenAir} 的四道门：三条落点（capability / 管道 / 炼药锅）任一成立
 *       都不能喷，第四条"出口格自己是空的"不成立（撞墙）也不能喷——漏判一种就会对着管道
 *       或石墙喷水花；</li>
 *   <li>嗡鸣的起播 16 格、停播 19 格必须真有 3 格滞回，否则站在边界上会一秒开关几十次；</li>
 *   <li>淡入淡出不得越过目标值，否则 0.26 的目标会抖成 0.26/0.285 的锯齿；</li>
 *   <li>三行说明是<b>用户锁定的原文</b>，三份语言文件必须逐字一致。</li>
 * </ul>
 */
class WaterIntakeVoidRulesTest {

    /** 用户锁定的三行原文（简体中文是基准）。 */
    private static final String LINE_1 = "可以从任意附近水体处汲取无限的脏水";
    private static final String LINE_2 = "位于列车上时也可汲取列车周围的水体";
    private static final String LINE_3 = "至少在大多数维度是这样…";

    @Test
    void voidPumpRateMatchesTheMachinesOwnFormulaAtOverdriveSpeed() {
        int machineRate = Math.max(1, (int) (Math.abs(WaterIntakeVoidRules.VOID_OVERDRIVE_RPM) / 2.0F));
        assertEquals(machineRate, WaterIntakeVoidRules.VOID_PUMP_RATE,
                "void pump rate must equal getPumpRate() at the overdrive speed");
        assertEquals(128, WaterIntakeVoidRules.VOID_PUMP_RATE);
        assertEquals(256.0F, WaterIntakeVoidRules.VOID_OVERDRIVE_RPM);
    }

    @Test
    void exposesWaterOnlyWhenNoSinkCanTakeItAndTheOutletIsClear() {
        // 三道落点全不成立 + 出口格是空的 = 喷空气。
        assertTrue(WaterIntakeVoidRules.spraysIntoOpenAir(false, false, false, true));
        // 任一落点成立都不算喷空气（13 种其余组合逐一验一遍，漏判一次就是白喷）。
        for (boolean handler : new boolean[] { false, true }) {
            for (boolean pipe : new boolean[] { false, true }) {
                for (boolean cauldron : new boolean[] { false, true }) {
                    for (boolean openSpace : new boolean[] { false, true }) {
                        boolean expected = !handler && !pipe && !cauldron && openSpace;
                        assertEquals(expected, WaterIntakeVoidRules.spraysIntoOpenAir(handler, pipe, cauldron, openSpace),
                                "handler=" + handler + " pipe=" + pipe + " cauldron=" + cauldron
                                        + " openSpace=" + openSpace);
                    }
                }
            }
        }
        // 撞墙（石墙/玻璃/阶梯：有碰撞体积）不算喷空气——否则粒子穿墙飞、机器却什么都不排。
        assertFalse(WaterIntakeVoidRules.spraysIntoOpenAir(false, false, false, false),
                "a solid block in front of the outlet is not open air");
    }

    @Test
    void regionScanRunsOnAFixedCadenceStartingAtTickZero() {
        assertTrue(WaterIntakeVoidRules.needsRegionRefresh(0), "first tick must already resolve the region");
        assertTrue(WaterIntakeVoidRules.needsRegionRefresh(WaterIntakeVoidRules.REGION_RECHECK_TICKS));
        assertFalse(WaterIntakeVoidRules.needsRegionRefresh(1));
        assertFalse(WaterIntakeVoidRules.needsRegionRefresh(WaterIntakeVoidRules.REGION_RECHECK_TICKS - 1));
        assertTrue(WaterIntakeVoidRules.REGION_RECHECK_TICKS > WaterIntakeVoidRules.CLIENT_EFFECT_INTERVAL_TICKS,
                "region rescan must be the slower of the two cadences");
    }

    @Test
    void clientEffectsRunOnEvenTicks() {
        assertTrue(WaterIntakeVoidRules.needsClientEffect(0));
        assertTrue(WaterIntakeVoidRules.needsClientEffect(2));
        assertFalse(WaterIntakeVoidRules.needsClientEffect(1));
        assertFalse(WaterIntakeVoidRules.needsClientEffect(3));
    }

    /**
     * 四面吸入的 ReversePortal 粒子（B3）：四面（N/S/E/W）× 含 yaw+pitch+roll 的 3D 正交旋转 ×
     * 六个取样参数的全部极值组合 × 寿命 60/61。钉死四条不变量：
     * <ol>
     *   <li>step 0 起点在侧面外（沿 sideAxis 位移 &gt; 0.5）；</li>
     *   <li>step L 终点在方块内（距中心 &lt; 0.5）；</li>
     *   <li>每一步 1..L 径向距离与沿侧面向内深度都严格递减（没有 Portal 的 1→1.125 外冲）；</li>
     *   <li>每一步 0..L 局部 upAxis 偏移都 &lt; 0.45（严格低于上下顶面 0.50）。</li>
     * </ol>
     */
    @Test
    void inwardPortalParticlesStayStrictlyMonotonicAcrossAllSidesRotationsAndLifetimes() {
        assertEquals(30.75D, WaterIntakeVoidRules.REVERSE_PORTAL_TRAVEL_DIVISOR, 0.0D);
        assertEquals(60, WaterIntakeVoidRules.REVERSE_PORTAL_LIFETIME_MIN);
        assertEquals(61, WaterIntakeVoidRules.REVERSE_PORTAL_LIFETIME_MAX);
        double[][] sides = {
                { 0.0D, 0.0D, -1.0D, 1.0D, 0.0D, 0.0D },   // NORTH, tangent EAST
                { 1.0D, 0.0D, 0.0D, 0.0D, 0.0D, 1.0D },    // EAST, tangent SOUTH
                { 0.0D, 0.0D, 1.0D, -1.0D, 0.0D, 0.0D },   // SOUTH, tangent WEST
                { -1.0D, 0.0D, 0.0D, 0.0D, 0.0D, -1.0D }   // WEST, tangent NORTH
        };
        // {yaw, pitch, roll} 角度（度）
        double[][] rotations = {
                { 0.0D, 0.0D, 0.0D },
                { 45.0D, 0.0D, 0.0D },
                { 90.0D, 0.0D, 0.0D },
                { 180.0D, 0.0D, 0.0D },
                { 0.0D, 35.0D, 0.0D },
                { 0.0D, -60.0D, 0.0D },
                { 0.0D, 0.0D, 40.0D },
                { 0.0D, 0.0D, -75.0D },
                { 45.0D, 30.0D, -35.0D },
                { 120.0D, -50.0D, 65.0D }
        };
        int[] lifetimes = {
                WaterIntakeVoidRules.REVERSE_PORTAL_LIFETIME_MIN,
                WaterIntakeVoidRules.REVERSE_PORTAL_LIFETIME_MAX
        };
        double[] insets = { WaterIntakeVoidRules.PORTAL_TARGET_INSET_MIN,
                WaterIntakeVoidRules.PORTAL_TARGET_INSET_MAX };
        double[] outwards = { WaterIntakeVoidRules.PORTAL_OUTWARD_DISTANCE_MIN,
                WaterIntakeVoidRules.PORTAL_OUTWARD_DISTANCE_MAX };
        double[] lateralEnds = { -WaterIntakeVoidRules.PORTAL_LATERAL_END_JITTER,
                WaterIntakeVoidRules.PORTAL_LATERAL_END_JITTER };
        double[] verticalEnds = { -WaterIntakeVoidRules.PORTAL_VERTICAL_END_JITTER,
                WaterIntakeVoidRules.PORTAL_VERTICAL_END_JITTER };
        double[] lateralStarts = { -WaterIntakeVoidRules.PORTAL_LATERAL_START_JITTER,
                WaterIntakeVoidRules.PORTAL_LATERAL_START_JITTER };
        double[] verticalStarts = { -WaterIntakeVoidRules.PORTAL_VERTICAL_START_JITTER,
                WaterIntakeVoidRules.PORTAL_VERTICAL_START_JITTER };
        List<double[]> jitterCases = new ArrayList<>();
        for (double inset : insets) {
            for (double outward : outwards) {
                for (double lateralEnd : lateralEnds) {
                    for (double verticalEnd : verticalEnds) {
                        for (double lateralStart : lateralStarts) {
                            for (double verticalStart : verticalStarts) {
                                jitterCases.add(new double[] {
                                        inset, lateralEnd, verticalEnd,
                                        outward, lateralStart, verticalStart
                                });
                            }
                        }
                    }
                }
            }
        }
        WaterIntakeVoidRules.PortalPoint center =
                new WaterIntakeVoidRules.PortalPoint(10.5D, 80.5D, -4.5D);
        WaterIntakeVoidRules.PortalPoint worldUp =
                new WaterIntakeVoidRules.PortalPoint(0.0D, 1.0D, 0.0D);
        for (double[] rotation : rotations) {
            WaterIntakeVoidRules.PortalPoint up =
                    rotate3D(worldUp, rotation[0], rotation[1], rotation[2]);
            for (double[] sideRow : sides) {
                WaterIntakeVoidRules.PortalPoint side = rotate3D(
                        new WaterIntakeVoidRules.PortalPoint(sideRow[0], sideRow[1], sideRow[2]),
                        rotation[0], rotation[1], rotation[2]);
                WaterIntakeVoidRules.PortalPoint tangent = rotate3D(
                        new WaterIntakeVoidRules.PortalPoint(sideRow[3], sideRow[4], sideRow[5]),
                        rotation[0], rotation[1], rotation[2]);
                for (double[] jitter : jitterCases) {
                    WaterIntakeVoidRules.PortalParticleSample sample =
                            WaterIntakeVoidRules.computeInwardPortalParticle(
                                    center, side, tangent, up,
                                    jitter[0], jitter[1], jitter[2], jitter[3], jitter[4], jitter[5]);
                    String label = "rotation=" + java.util.Arrays.toString(rotation)
                            + " side=" + java.util.Arrays.toString(sideRow)
                            + " jitter=" + java.util.Arrays.toString(jitter);
                    for (int lifetime : lifetimes) {
                        String lifeLabel = label + " lifetime=" + lifetime;
                        WaterIntakeVoidRules.PortalPoint start =
                                WaterIntakeVoidRules.evaluatePortalPosition(sample, 0, lifetime);
                        double alongStart = dot(subtract(start, center), side);
                        assertTrue(alongStart > 0.5D,
                                "step 0 must start outside its side face (" + lifeLabel + "), along=" + alongStart);
                        assertTrue(Math.abs(dot(subtract(start, center), up)) < 0.45D,
                                "step 0 local up offset must stay below 0.45 (" + lifeLabel + ")");
                        double previousRadius = distance(start, center);
                        double previousAlong = alongStart;
                        for (int step = 1; step <= lifetime; step++) {
                            WaterIntakeVoidRules.PortalPoint pos =
                                    WaterIntakeVoidRules.evaluatePortalPosition(sample, step, lifetime);
                            double radius = distance(pos, center);
                            double along = dot(subtract(pos, center), side);
                            assertTrue(radius < previousRadius,
                                    "radial distance must strictly shrink at step " + step + " (" + lifeLabel
                                            + "), radius=" + radius + " previous=" + previousRadius);
                            assertTrue(along < previousAlong,
                                    "side depth must strictly shrink at step " + step + " (" + lifeLabel
                                            + "), along=" + along + " previous=" + previousAlong);
                            double upOffset = dot(subtract(pos, center), up);
                            assertTrue(Math.abs(upOffset) < 0.45D,
                                    "local up offset must stay below 0.45 at step " + step + " (" + lifeLabel
                                            + "), offset=" + upOffset);
                            previousRadius = radius;
                            previousAlong = along;
                        }
                        WaterIntakeVoidRules.PortalPoint end =
                                WaterIntakeVoidRules.evaluatePortalPosition(sample, lifetime, lifetime);
                        double endDistance = distance(end, center);
                        assertTrue(endDistance < 0.5D,
                                "step L must land inside the block (" + lifeLabel + "), distance=" + endDistance);
                    }
                }
            }
        }
    }

    /**
     * 移动/旋转的 Sable 子层级：局部轨迹固定，但每一 tick 都用当前位置 + 当前朝向重新投影。
     * 粒子到「当前 tick 方块中心」的距离必须严格单调递减，终点落在移动后的方块内部，
     * 且每 tick 的局部上方向偏移始终 &lt; 0.45（不穿出方块顶/底面）。
     */
    @Test
    void sablePortalParticlesFollowTranslatingAndRotatingPoseEveryTick() {
        int lifetime = WaterIntakeVoidRules.REVERSE_PORTAL_LIFETIME_MIN;
        WaterIntakeVoidRules.PortalPoint sideLocal = new WaterIntakeVoidRules.PortalPoint(1.0D, 0.0D, 0.0D);
        WaterIntakeVoidRules.PortalPoint tangentLocal = new WaterIntakeVoidRules.PortalPoint(0.0D, 0.0D, 1.0D);
        WaterIntakeVoidRules.PortalPoint upLocal = new WaterIntakeVoidRules.PortalPoint(0.0D, 1.0D, 0.0D);
        WaterIntakeVoidRules.PortalLocalTrajectory trajectory = WaterIntakeVoidRules.computeLocalPortalTrajectory(
                sideLocal, tangentLocal, upLocal,
                0.15D, 0.08D, -0.05D,
                1.05D, 0.12D, 0.10D);
        WaterIntakeVoidRules.PortalPoint east = new WaterIntakeVoidRules.PortalPoint(1.0D, 0.0D, 0.0D);
        WaterIntakeVoidRules.PortalPoint up = new WaterIntakeVoidRules.PortalPoint(0.0D, 1.0D, 0.0D);
        WaterIntakeVoidRules.PortalPoint south = new WaterIntakeVoidRules.PortalPoint(0.0D, 0.0D, 1.0D);
        double previousRadius = Double.MAX_VALUE;
        WaterIntakeVoidRules.PortalPoint previousWorld = null;
        WaterIntakeVoidRules.PortalPoint previousCenter = null;
        for (int tick = 0; tick <= lifetime; tick++) {
            double yaw = tick * 6.0D;
            double pitch = 25.0D * Math.sin(tick * 0.11D);
            double roll = 40.0D * Math.cos(tick * 0.07D);
            WaterIntakeVoidRules.PortalPoint center = new WaterIntakeVoidRules.PortalPoint(
                    100.0D + tick * 0.35D,
                    70.0D + Math.sin(tick * 0.09D) * 2.0D,
                    -40.0D + tick * 0.22D);
            WaterIntakeVoidRules.PortalPoint centerDelta = previousCenter == null
                    ? new WaterIntakeVoidRules.PortalPoint(1.0D, 0.0D, 0.0D)
                    : subtract(center, previousCenter);
            assertTrue(dot(centerDelta, centerDelta) > 1.0E-6D,
                    "the sublevel center must move on every tick, at tick " + tick);
            WaterIntakeVoidRules.PortalPoint xAxis = rotate3D(east, yaw, pitch, roll);
            WaterIntakeVoidRules.PortalPoint yAxis = rotate3D(up, yaw, pitch, roll);
            WaterIntakeVoidRules.PortalPoint zAxis = rotate3D(south, yaw, pitch, roll);
            WaterIntakeVoidRules.PortalPoint local = WaterIntakeVoidRules.evaluateLocalPortalOffset(
                    trajectory.startLocal(), trajectory.endLocal(), tick, lifetime);
            WaterIntakeVoidRules.PortalPoint world = WaterIntakeVoidRules.projectLocalOffset(
                    center, xAxis, yAxis, zAxis, local);
            double radius = distance(world, center);
            assertTrue(radius < previousRadius,
                    "projected distance to the current tick's center must strictly shrink at tick " + tick
                            + ", radius=" + radius + " previous=" + previousRadius);
            double upOffset = dot(subtract(world, center), yAxis);
            assertTrue(Math.abs(upOffset) < 0.45D,
                    "local up offset must stay below 0.45 at tick " + tick + ", offset=" + upOffset);
            if (previousWorld != null) {
                assertTrue(distance(world, previousWorld) > 1.0E-6D,
                        "the projected world position must move with the pose at tick " + tick);
            }
            previousRadius = radius;
            previousWorld = world;
            previousCenter = center;
            if (tick == lifetime) {
                assertTrue(radius < 0.5D,
                        "step L must arrive inside the moving block, distance=" + radius);
            }
        }
    }

    /** 依次绕 Y（yaw）、X（pitch）、Z（roll）旋转，保持三维正交性。 */
    private static WaterIntakeVoidRules.PortalPoint rotate3D(WaterIntakeVoidRules.PortalPoint v,
            double yawDegrees, double pitchDegrees, double rollDegrees) {
        double yaw = Math.toRadians(yawDegrees);
        double pitch = Math.toRadians(pitchDegrees);
        double roll = Math.toRadians(rollDegrees);
        double cy = Math.cos(yaw);
        double sy = Math.sin(yaw);
        double x1 = v.x() * cy + v.z() * sy;
        double y1 = v.y();
        double z1 = -v.x() * sy + v.z() * cy;
        double cp = Math.cos(pitch);
        double sp = Math.sin(pitch);
        double x2 = x1;
        double y2 = y1 * cp - z1 * sp;
        double z2 = y1 * sp + z1 * cp;
        double cr = Math.cos(roll);
        double sr = Math.sin(roll);
        return new WaterIntakeVoidRules.PortalPoint(
                x2 * cr - y2 * sr,
                x2 * sr + y2 * cr,
                z2);
    }

    private static WaterIntakeVoidRules.PortalPoint subtract(WaterIntakeVoidRules.PortalPoint a,
            WaterIntakeVoidRules.PortalPoint b) {
        return new WaterIntakeVoidRules.PortalPoint(a.x() - b.x(), a.y() - b.y(), a.z() - b.z());
    }

    private static double dot(WaterIntakeVoidRules.PortalPoint a, WaterIntakeVoidRules.PortalPoint b) {
        return a.x() * b.x() + a.y() * b.y() + a.z() * b.z();
    }

    private static double distance(WaterIntakeVoidRules.PortalPoint a, WaterIntakeVoidRules.PortalPoint b) {
        return Math.sqrt(dot(subtract(a, b), subtract(a, b)));
    }

    @Test
    void humRangeBoundaryIsInclusiveAndTight() {
        double limit = WaterIntakeVoidRules.HUM_START_RANGE;
        assertTrue(WaterIntakeVoidRules.withinHumRange(0.0D));
        assertTrue(WaterIntakeVoidRules.withinHumRange(limit * limit));
        assertFalse(WaterIntakeVoidRules.withinHumRange(limit * limit + 1.0E-6D));
        assertFalse(WaterIntakeVoidRules.withinHumRange(Double.MAX_VALUE));
    }

    /**
     * 起播 16 格 / 停播 19 格：中间 3 格是滞回区。
     *
     * <p>没有滞回的话，玩家站在 16.0 格上走一步就会 play→stop→play，每 tick 重建一条循环声，
     * 听感是"哒哒哒"而不是嗡鸣。</p>
     */
    @Test
    void humHysteresisKeepsTheSoundAliveBetweenSixteenAndNineteenBlocks() {
        double insideStart = WaterIntakeVoidRules.HUM_START_RANGE * WaterIntakeVoidRules.HUM_START_RANGE;
        double insideStop = WaterIntakeVoidRules.HUM_STOP_RANGE * WaterIntakeVoidRules.HUM_STOP_RANGE;
        assertTrue(WaterIntakeVoidRules.HUM_STOP_RANGE > WaterIntakeVoidRules.HUM_START_RANGE);

        // 还没起播：在起播半径外一律不起（哪怕还在停播半径内）。
        assertFalse(WaterIntakeVoidRules.shouldTrackHum(false, true, insideStart + 1.0D));
        // 已在播：同样距离继续播（滞回生效）。
        assertTrue(WaterIntakeVoidRules.shouldTrackHum(true, true, insideStart + 1.0D));
        // 出了停播半径，已在播的也要淡出。
        assertFalse(WaterIntakeVoidRules.shouldTrackHum(true, true, insideStop + 1.0D));
        // 退出超频：不管是"未起播"还是"已在播"，一律停。
        assertFalse(WaterIntakeVoidRules.shouldTrackHum(false, false, 0.0D));
        assertFalse(WaterIntakeVoidRules.shouldTrackHum(true, false, 0.0D));
        // 没有玩家（NaN / MAX）：不跟踪。
        assertFalse(WaterIntakeVoidRules.shouldTrackHum(true, true, Double.MAX_VALUE));
        assertFalse(WaterIntakeVoidRules.shouldTrackHum(false, true, Double.NaN));
    }

    /**
     * 音量口径（R2 响度校准，用户可感知的那一条）。
     *
     * <p>{@code saber_hum.ogg} 母带 −18.0 LUFS，单把光剑在 30% 滑条下播 0.165（约 −33.6 LUFS）。
     * 旧的 0.55（约 −23.2 LUFS）比它响 10.4 dB，贴脸是刺耳的；0.26（约 −29.7 LUFS）只高约 4 dB。
     * 这两个数字一旦被"顺手调回去"，玩家听到的就是一台盖住整条走廊的机器，所以钉死在这里。</p>
     */
    @Test
    void humLoudnessSitsJustAboveASingleSaberHum() {
        assertEquals(0.26F, WaterIntakeVoidRules.HUM_BASE_VOLUME, 0.0F,
                "a Void machine hum must not be 10 dB louder than a lightsaber");
        assertEquals(0.025F, WaterIntakeVoidRules.HUM_FADE_STEP, 0.0F);
        float ticksToFull = WaterIntakeVoidRules.HUM_BASE_VOLUME / WaterIntakeVoidRules.HUM_FADE_STEP;
        assertTrue(ticksToFull > 10.0F && ticksToFull <= 11.0F,
                "the ramp has to stay a short, smooth ~10-11 ticks, was " + ticksToFull);
    }

    @Test
    void humVolumeWalksTowardTheTargetWithoutOvershooting() {
        assertEquals(WaterIntakeVoidRules.HUM_FADE_STEP,
                WaterIntakeVoidRules.stepHumVolume(0.0F, WaterIntakeVoidRules.HUM_BASE_VOLUME), 1.0E-6F);
        assertEquals(WaterIntakeVoidRules.HUM_BASE_VOLUME,
                WaterIntakeVoidRules.stepHumVolume(
                        WaterIntakeVoidRules.HUM_BASE_VOLUME - WaterIntakeVoidRules.HUM_FADE_STEP / 2.0F,
                        WaterIntakeVoidRules.HUM_BASE_VOLUME),
                1.0E-6F);
        assertEquals(0.0F,
                WaterIntakeVoidRules.stepHumVolume(WaterIntakeVoidRules.HUM_FADE_STEP / 2.0F, 0.0F),
                1.0E-6F);
        assertEquals(0.3F, WaterIntakeVoidRules.stepHumVolume(0.3F, 0.3F), 1.0E-6F);
        assertEquals(WaterIntakeVoidRules.HUM_BASE_VOLUME,
                WaterIntakeVoidRules.stepHumVolume(WaterIntakeVoidRules.HUM_BASE_VOLUME,
                        WaterIntakeVoidRules.HUM_BASE_VOLUME),
                1.0E-6F);
    }

    @Test
    void humStartsBelowTheSilenceThresholdSoAnAbortedStartCostsNothing() {
        assertTrue(WaterIntakeVoidRules.HUM_SILENCE_THRESHOLD < WaterIntakeVoidRules.HUM_BASE_VOLUME);
        assertTrue(WaterIntakeVoidRules.HUM_FADE_STEP > WaterIntakeVoidRules.HUM_SILENCE_THRESHOLD,
                "one fade step must be able to clear the silence threshold in a single tick");
    }

    /**
     * 方块声这一路：{@code MASTER} 与 {@code BLOCKS} 任一为 0 都不算可听。
     *
     * <p>{@code MASTER = 0} 时 {@code SoundEngine#play} 会直接跳过注册（拿到的是死句柄）；
     * {@code BLOCKS = 0} 时通道已注册但下一次 {@code tickNonPaused} 就被停掉并从
     * {@code instanceToChannel} 摘走。两种都得当成"听不见"，先把缓存清干净再等恢复。</p>
     */
    @Test
    void audioOutputNeedsBothMasterAndBlocks() {
        assertTrue(WaterIntakeVoidRules.isAudioOutputAudible(1.0F, 1.0F));
        assertTrue(WaterIntakeVoidRules.isAudioOutputAudible(0.5F, 0.5F));
        assertFalse(WaterIntakeVoidRules.isAudioOutputAudible(0.0F, 1.0F));
        assertFalse(WaterIntakeVoidRules.isAudioOutputAudible(1.0F, 0.0F));
        assertFalse(WaterIntakeVoidRules.isAudioOutputAudible(0.0F, 0.0F));
        assertFalse(WaterIntakeVoidRules.isAudioOutputAudible(Float.NaN, 1.0F));
    }

    /**
     * 三行说明是用户锁定的原文，三份语言文件必须逐字一致（R5 P1-3）。
     *
     * <p>键名从 {@code .void/.stress/.scope} 改成 {@code .line1/.line2/.line3}：
     * 原文已经和"虚空/应力/范围"三个语义无关了，留着旧键名只会误导下一个读代码的人。
     * 顺带钉住旧键必须消失，防止两份并存的半截状态。</p>
     */
    @Test
    void tooltipsAreExactlyTheThreeLockedLines() throws IOException {
        assertTooltip(moduleRoot().resolve("src/main/resources/assets/dimblend_experience/lang/zh_cn.json"),
                LINE_1, LINE_2, LINE_3);
        assertTooltip(moduleRoot().resolve("src/main/resources/assets/dimblend_experience/lang/zh_tw.json"),
                "可以從任意附近水體處汲取無限的髒水",
                "位於列車上時也可汲取列車周圍的水體",
                "至少在大多數維度是這樣…");
        assertTooltip(moduleRoot().resolve("src/main/resources/assets/dimblend_experience/lang/en_us.json"),
                "Draws infinite dirty water from any nearby body of water",
                "Also draws water around the train when mounted on a train",
                "At least in most dimensions...");
    }

    /** 三行齐全、原文逐字一致、旧的三个键已删除。 */
    private static void assertTooltip(Path langFile, String line1, String line2, String line3)
            throws IOException {
        assertTrue(Files.isRegularFile(langFile), "Expected language file to exist: " + langFile);
        JsonObject lang;
        try (Reader reader = Files.newBufferedReader(langFile, StandardCharsets.UTF_8)) {
            lang = JsonParser.parseReader(reader).getAsJsonObject();
        }
        assertEquals(line1, lang.get("tooltip.dimblend_experience.water_intake.line1").getAsString(),
                "line 1 of " + langFile.getFileName());
        assertEquals(line2, lang.get("tooltip.dimblend_experience.water_intake.line2").getAsString(),
                "line 2 of " + langFile.getFileName());
        assertEquals(line3, lang.get("tooltip.dimblend_experience.water_intake.line3").getAsString(),
                "line 3 of " + langFile.getFileName());
        for (String legacy : new String[] { "void", "stress", "scope" }) {
            assertFalse(lang.has("tooltip.dimblend_experience.water_intake." + legacy),
                    "legacy key ." + legacy + " must be gone from " + langFile.getFileName());
        }
    }

    /**
     * Gradle 的 {@code test} 任务以模块目录为工作目录，IDE / 单仓根直接跑时是仓库根。两种都认。
     */
    private static Path moduleRoot() {
        Path cwd = Path.of("").toAbsolutePath();
        Path nested = cwd.resolve("dimblend-experience");
        if (Files.isDirectory(nested) && Files.isRegularFile(nested.resolve("build.gradle"))) {
            return nested;
        }
        return cwd;
    }
}
