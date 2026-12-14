package dimblend.experience.compat.createsabers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * 光剑常亮嗡鸣与招架分流的纯函数契约（{@code q2_hum} / {@code q5_block_sfx}）。
 *
 * <p>这里刻意只碰 {@link SaberHumRules} 与
 * {@link SaberBlockCompat#classifyShieldBlockOutcome} /
 * {@link SaberBlockCompat#shouldReplaceShieldBlockEvent} 的纯逻辑：它们都被设计成
 * 不依赖 Minecraft 客户端/服务端状态，单测可以在无游戏 bootstrap 的 JVM 里逐条钉死。</p>
 *
 * <p><b>覆盖不到的部分要说清楚</b>：{@link SaberBlockCompat#shouldReplaceShieldBlockEvent} 的
 * 「广播实体必须是自己」那一支需要真 {@code LivingEntity} 实例（要 Mixin bootstrap 才有意义），
 * 单测只覆盖 {@code self == null} 与事件 id 这两道前置闸门；身份/来源那一支由
 * {@link SaberBlockCompat#classifyShieldBlockOutcome} 的真值表在布尔层面等价覆盖，
 * 真实体路径留给实机（举着打爆的盾 + 副手亮剑）。</p>
 *
 * <h2>为什么电平断言都卡在 1e-9 / 1e-12 这种紧余量</h2>
 * <p>本类测的是「滑条 → 实例增益」这条标定曲线。旧实现把 0.001 的滑条顶到 0.001 的最小起播音量，
 * 这类回归只有在余量够紧、并且额外断言「不超过目标」时才会被抓到。</p>
 */
class SaberHumRulesTest {

    /** 默认滑条（30%）下的单持目标音量：{@code 0.30 × HUM_GAIN_SCALE(0.55)}。 */
    private static final float DEFAULT_SINGLE_VOLUME = 0.165F;
    /** 默认滑条下双持目标音量：{@code 0.165 × 1.2}。 */
    private static final float DEFAULT_DUAL_VOLUME = 0.198F;
    /** 一般浮点比较余量。 */
    private static final float EPSILON = 1.0E-5F;

    private static final boolean TRACKED = true;
    private static final boolean UNTRACKED = false;
    private static final boolean ENABLED = true;
    private static final boolean DISABLED = false;

    private static double square(double metres) {
        return metres * metres;
    }

    // ------------------------------------------------------------------ shouldKeepOrStart

    @Test
    void startsInsideSixteenMetresOnly() {
        assertTrue(SaberHumRules.shouldKeepOrStart(UNTRACKED, 0.0D, 1, ENABLED, 0.30D),
                "本地玩家自己（距离 0）必须起播");
        assertTrue(SaberHumRules.shouldKeepOrStart(UNTRACKED, square(16.0D), 1, ENABLED, 0.30D),
                "16m 正好在起播半径上，必须起播");
        assertFalse(SaberHumRules.shouldKeepOrStart(UNTRACKED, square(16.01D), 1, ENABLED, 0.30D),
                "16.01m 已出起播半径，未跟踪时不能起播");
        assertFalse(SaberHumRules.shouldKeepOrStart(UNTRACKED, square(18.0D), 1, ENABLED, 0.30D),
                "滞回带只对已跟踪的实例生效，未跟踪时 18m 不能起播");
    }

    @Test
    void keepsTrackedInstanceAcrossTheThreeMetreHysteresisBand() {
        assertEquals(16.0D, SaberHumRules.START_RADIUS, 0.0D);
        assertEquals(19.0D, SaberHumRules.STOP_RADIUS, 0.0D);
        assertEquals(256.0D, SaberHumRules.START_RADIUS_SQ, 0.0D);
        assertEquals(361.0D, SaberHumRules.STOP_RADIUS_SQ, 0.0D);

        assertTrue(SaberHumRules.shouldKeepOrStart(TRACKED, square(16.01D), 1, ENABLED, 0.30D),
                "已跟踪：刚出起播半径仍在滞回带里，必须保持");
        assertTrue(SaberHumRules.shouldKeepOrStart(TRACKED, square(17.5D), 1, ENABLED, 0.30D),
                "已跟踪：滞回带中间必须保持");
        assertTrue(SaberHumRules.shouldKeepOrStart(TRACKED, square(19.0D), 1, ENABLED, 0.30D),
                "已跟踪：19m 正好在停播半径上，必须保持");
        assertFalse(SaberHumRules.shouldKeepOrStart(TRACKED, square(19.01D), 1, ENABLED, 0.30D),
                "已跟踪：19.01m 已出停播半径，必须停");
    }

    @Test
    void refusesWhenSwitchedOffUnlitOrSlidToZero() {
        assertFalse(SaberHumRules.shouldKeepOrStart(TRACKED, 0.0D, 1, DISABLED, 0.30D),
                "配置关闭时连已跟踪的实例也要停");
        assertFalse(SaberHumRules.shouldKeepOrStart(UNTRACKED, 0.0D, 0, ENABLED, 0.30D),
                "没有亮剑不能起播");
        assertFalse(SaberHumRules.shouldKeepOrStart(TRACKED, 0.0D, 0, ENABLED, 0.30D),
                "手上的剑全灭了，已跟踪的实例必须停");
        assertFalse(SaberHumRules.shouldKeepOrStart(TRACKED, 0.0D, -1, ENABLED, 0.30D),
                "负数手数按无剑处理");
        assertFalse(SaberHumRules.shouldKeepOrStart(TRACKED, 0.0D, 1, ENABLED, 0.0D),
                "滑条为 0 时不占通道");
        assertFalse(SaberHumRules.shouldKeepOrStart(TRACKED, 0.0D, 1, ENABLED, -0.5D),
                "负滑条按关闭处理");
        assertFalse(SaberHumRules.shouldKeepOrStart(TRACKED, 0.0D, 1, ENABLED, Double.NaN),
                "NaN 滑条按关闭处理");
    }

    @Test
    void refusesNaNdistanceInsteadOfTreatingItAsZero() {
        assertFalse(SaberHumRules.shouldKeepOrStart(UNTRACKED, Double.NaN, 1, ENABLED, 0.30D),
                "NaN 距离不能被当成 0 格而起播");
        assertFalse(SaberHumRules.shouldKeepOrStart(TRACKED, Double.NaN, 1, ENABLED, 0.30D),
                "NaN 距离也不能让已跟踪的实例继续跑");
    }

    /**
     * 极低滑条：起播与增益必须是<b>同一个口径</b>，不能出现「该播但目标是 0」的抖动。
     *
     * <p>这里钉三个点：0.001（目标 0.00055，低于静音门限但仍是正数）、0.005（目标 0.00275，
     * 刚好越过门限）、以及 {@code 1e-45D} 这个「几乎到 0」的边界。</p>
     */
    @Test
    void tinyPositiveSlidersKeepTheSingleSourceOfTruthForAudibility() {
        float milli = SaberHumRules.targetVolume(1, ENABLED, 0.001D);
        assertEquals(0.00055F, milli, 1.0E-9F, "0.001 滑条的目标增益是 0.00055，不能被顶到 0.001");
        assertTrue(milli > 0.0F, "0.001 是正数，起播判据必须为真");
        assertTrue(milli < SaberHumRules.SILENCE_THRESHOLD,
                "0.00055 在静音门限下面：只影响淡入，不影响是否起播");
        assertTrue(SaberHumRules.shouldKeepOrStart(UNTRACKED, 0.0D, 1, ENABLED, 0.001D),
                "shouldKeepOrStart 必须与 targetVolume 用同一条计算，0.001 要起播");

        float halfPercent = SaberHumRules.targetVolume(1, ENABLED, 0.005D);
        assertEquals(0.00275F, halfPercent, 1.0E-9F, "0.005 滑条的目标增益是 0.00275");
        assertTrue(halfPercent > SaberHumRules.SILENCE_THRESHOLD,
                "0.00275 已在静音门限之上：0.5% 的滑条确实能听见");
        assertTrue(SaberHumRules.shouldKeepOrStart(UNTRACKED, 0.0D, 1, ENABLED, 0.005D));
    }

    /**
     * {@code 1e-45D} 这个边界值的真实浮点行为（审计报告里写的是「舍入到 0」，<b>不成立</b>）。
     *
     * <p>IEEE-754 double → float 的 narrowing 是就近舍入：{@code 1e-45} 距离
     * {@link Float#MIN_VALUE}（1.401298E-45）比距离 0 更近，所以舍到 {@code Float.MIN_VALUE}；
     * 真正会舍成 0 的门槛是 {@code Float.MIN_VALUE / 2 = 7.006e-46}，即
     * {@code 7.0E-46D}。两个点都钉住，省得下次有人再按「1e-45 会舍成 0」去改判据。</p>
     */
    @Test
    void subnormalSlidersRoundToTheNearestFloatInsteadOfAlwaysZero() {
        assertEquals(Float.MIN_VALUE, SaberHumRules.targetVolume(1, ENABLED, 1.0E-45D), 0.0F,
                "1e-45 舍入到 Float.MIN_VALUE：兜底均衡后仍是这个次正规数，不是 0");
        assertTrue(SaberHumRules.shouldKeepOrStart(UNTRACKED, 0.0D, 1, ENABLED, 1.0E-45D),
                "目标增益是正的，就应当起播（起播后 volume 停在 Float.MIN_VALUE，等同静音但占一个通道）");

        assertEquals(0.0F, SaberHumRules.targetVolume(1, ENABLED, 7.0E-46D), 0.0F,
                "7.0e-46 < Float.MIN_VALUE / 2（7.006e-46），double→float 才舍成 0");
        assertFalse(SaberHumRules.shouldKeepOrStart(UNTRACKED, 0.0D, 1, ENABLED, 7.0E-46D),
                "目标增益为 0 时不能起播，否则就是「起播→下一 tick 淡出」的每 tick 抖动");
        assertFalse(SaberHumRules.shouldKeepOrStart(TRACKED, 0.0D, 1, ENABLED, 7.0E-46D),
                "已跟踪的实例遇到 0 目标要停");
    }

    // ------------------------------------------------------------------ targetVolume

    @Test
    void targetVolumeIsSilentWhenSwitchedOffUnlitOrSlidToZero() {
        assertEquals(0.0F, SaberHumRules.targetVolume(1, DISABLED, 0.30D), 0.0F);
        assertEquals(0.0F, SaberHumRules.targetVolume(0, ENABLED, 0.30D), 0.0F);
        assertEquals(0.0F, SaberHumRules.targetVolume(-2, ENABLED, 0.30D), 0.0F);
        assertEquals(0.0F, SaberHumRules.targetVolume(1, ENABLED, 0.0D), 0.0F);
        assertEquals(0.0F, SaberHumRules.targetVolume(1, ENABLED, -0.25D), 0.0F);
        assertEquals(0.0F, SaberHumRules.targetVolume(1, ENABLED, Double.NaN), 0.0F);
        assertEquals(0.0F, SaberHumRules.targetVolume(2, DISABLED, 1.0D), 0.0F);
    }

    @Test
    void targetVolumeSingleHandTracksSliderTimesGainScale() {
        assertEquals(0.55F, SaberHumRules.HUM_GAIN_SCALE, 0.0F);
        assertEquals(DEFAULT_SINGLE_VOLUME, SaberHumRules.targetVolume(1, ENABLED, 0.30D), EPSILON,
                "默认滑条 30% 的单持实例增益必须是 0.165（−18 LUFS 母带 → 游戏内约 −33.6 LUFS）");
        assertEquals(0.275F, SaberHumRules.targetVolume(1, ENABLED, 0.50D), EPSILON);
        assertEquals(0.55F, SaberHumRules.targetVolume(1, ENABLED, 1.0D), EPSILON);
    }

    @Test
    void targetVolumeDualWieldAppliesTwentyPercentBoost() {
        assertEquals(1.2F, SaberHumRules.DUAL_WIELD_MULTIPLIER, 0.0F);

        float single = SaberHumRules.targetVolume(1, ENABLED, 0.30D);
        float dual = SaberHumRules.targetVolume(2, ENABLED, 0.30D);
        assertEquals(DEFAULT_DUAL_VOLUME, dual, EPSILON, "双持默认滑条必须是 0.198");
        assertEquals(single * SaberHumRules.DUAL_WIELD_MULTIPLIER, dual, EPSILON,
                "双持必须是单持乘 1.2");
        assertEquals(dual, SaberHumRules.targetVolume(3, ENABLED, 0.30D), EPSILON,
                "异常手数（>2）也按双持处理");
    }

    @Test
    void targetVolumeNeverLeavesTheChannelRange() {
        for (double slider = 0.0D; slider <= 1.0D; slider += 0.05D) {
            for (int hands = 0; hands <= 3; hands++) {
                float volume = SaberHumRules.targetVolume(hands, ENABLED, slider);
                assertTrue(volume >= 0.0F, "音量不能为负 (slider=" + slider + ", hands=" + hands + ")");
                assertTrue(volume <= 1.0F, "音量不能超过 SoundEngine 通道上限 (slider=" + slider + ")");
            }
        }
        // 最大滑条 + 双持仍是 0.66，说明夹取只是兜底、不会在正常区间里改变曲线。
        assertEquals(0.66F, SaberHumRules.targetVolume(2, ENABLED, 1.0D), EPSILON);
    }

    // ------------------------------------------------------------------ isAudioOutputAudible

    @Test
    void audioOutputIsAudibleOnlyWhileMasterAndPlayersAreBothUp() {
        assertTrue(SaberHumRules.isAudioOutputAudible(1.0F, 1.0F), "两条滑条都在 1 时必须可听");
        assertTrue(SaberHumRules.isAudioOutputAudible(0.01F, 0.01F), "极低但为正也属于可听");
        assertTrue(SaberHumRules.isAudioOutputAudible(Float.MIN_VALUE, Float.MIN_VALUE),
                "次正规正数也算开（引擎侧可能听不见，但那不是我们的判据）");

        assertFalse(SaberHumRules.isAudioOutputAudible(0.0F, 1.0F),
                "MASTER = 0 时 SoundEngine#play 直接跳过注册，必须整批停");
        assertFalse(SaberHumRules.isAudioOutputAudible(1.0F, 0.0F),
                "PLAYERS = 0 时引擎会停掉通道并摘掉 instanceToChannel，必须整批停");
        assertFalse(SaberHumRules.isAudioOutputAudible(0.0F, 0.0F));
        assertFalse(SaberHumRules.isAudioOutputAudible(-1.0F, 1.0F), "负值按静音处理");
        assertFalse(SaberHumRules.isAudioOutputAudible(1.0F, -1.0F), "负值按静音处理");
        assertFalse(SaberHumRules.isAudioOutputAudible(Float.NaN, 1.0F),
                "老配置里的 NaN 滑条不能被当成开（NaN > 0 == false）");
        assertFalse(SaberHumRules.isAudioOutputAudible(1.0F, Float.NaN));
    }

    // ------------------------------------------------------------------ stepVolume

    @Test
    void stepVolumeFadesInToTargetWithoutOvershooting() {
        float target = SaberHumRules.targetVolume(2, ENABLED, 0.30D);
        float volume = 0.0F;
        for (int tick = 0; tick < 40; tick++) {
            float next = SaberHumRules.stepVolume(volume, target);
            assertTrue(next <= target + EPSILON,
                    "第 " + tick + " tick 越过目标：next=" + next + ", target=" + target);
            assertTrue(next >= volume - EPSILON,
                    "淡入过程必须单调不减：prev=" + volume + ", next=" + next);
            volume = next;
        }
        assertEquals(target, volume, EPSILON, "40 tick 后必须精确收敛到目标，不能有余量抖动");
    }

    @Test
    void stepVolumeFadeInLandsInAboutFiveTicks() {
        float target = DEFAULT_SINGLE_VOLUME;
        float volume = 0.0F;
        int ticks = 0;
        while (volume < target - EPSILON && ticks < 100) {
            volume = SaberHumRules.stepVolume(volume, target);
            ticks++;
        }
        assertTrue(ticks >= 4 && ticks <= 6,
                "0.20/目标 的淡入口径应当 5 tick 到位（允许浮点余量），实际 " + ticks + " tick");
        assertEquals(target, volume, EPSILON);
    }

    /**
     * 小目标必须照样收敛：0.001 的滑条（目标 0.00055）5 tick 到位，
     * 而且整段淡入都不许被抬到 0.001 以上（旧实现的最小起播音量就藏在这里）。
     */
    @Test
    void stepVolumeConvergesForTinyTargetsWithoutBeingClampedUp() {
        float target = SaberHumRules.targetVolume(1, ENABLED, 0.001D);
        assertEquals(0.00055F, target, 1.0E-9F);

        float volume = 0.0F;
        float loudest = 0.0F;
        int ticks = 0;
        while (volume < target - 1.0E-12F && ticks < 50) {
            volume = SaberHumRules.stepVolume(volume, target);
            loudest = Math.max(loudest, volume);
            ticks++;
        }
        assertEquals(target, volume, 1.0E-12F, "小目标必须精确收敛");
        assertTrue(ticks <= 6, "0.20/目标 的口径下 0.00055 也应当 5 tick 到位，实际 " + ticks);
        assertTrue(ticks >= 4, "不能一 tick 跳到目标（那就不叫淡入了），实际 " + ticks);
        assertTrue(loudest <= target + 1.0E-12F,
                "淡入全程不得超过目标，更不能被最小起播音量抬到 0.001：loudest=" + loudest);
    }

    /**
     * 次正规目标不能把淡入卡在 0：{@code FADE_IN_STEP * Float.MIN_VALUE} 会下溢成 0，
     * 没有 {@link Float#MIN_VALUE} 兜底的话 {@code from + 0 == from}，循环声会永远停在 0 音量。
     */
    @Test
    void stepVolumeLiftsSubnormalTargetsInASingleTick() {
        assertEquals(Float.MIN_VALUE, SaberHumRules.stepVolume(0.0F, Float.MIN_VALUE), 0.0F);
        assertEquals(2.0F * Float.MIN_VALUE,
                SaberHumRules.stepVolume(Float.MIN_VALUE, 2.0F * Float.MIN_VALUE), 0.0F);
        assertTrue(SaberHumRules.stepVolume(0.0F, Float.MIN_VALUE) > 0.0F,
                "从 0 起播的次正规目标必须一个 tick 就严格走上去");
    }

    @Test
    void stepVolumeFadesOutToSilenceWithoutGoingNegative() {
        assertEquals(0.25F, SaberHumRules.FADE_OUT_STEP, 0.0F);
        assertEquals(0.002F, SaberHumRules.SILENCE_THRESHOLD, 0.0F);

        float volume = DEFAULT_SINGLE_VOLUME;
        int ticks = 0;
        while (volume >= SaberHumRules.SILENCE_THRESHOLD && ticks < 200) {
            float next = SaberHumRules.stepVolume(volume, 0.0F);
            assertTrue(next >= 0.0F, "淡出不能穿到负值：next=" + next);
            assertTrue(next <= volume + EPSILON, "淡出必须单调不增：prev=" + volume + ", next=" + next);
            volume = next;
            ticks++;
        }
        assertTrue(volume < SaberHumRules.SILENCE_THRESHOLD,
                "淡出必须真的越过静音门限，否则 SaberHumSound#tick 永远停不掉");
        assertTrue(ticks <= 30, "0.165 → 0.002 应在 15 tick 左右，实际 " + ticks + " tick");
    }

    @Test
    void stepVolumeClampsAndHandlesNonFiniteInputsSafely() {
        assertEquals(0.0F, SaberHumRules.stepVolume(0.0F, 0.0F), 0.0F);
        assertEquals(1.0F, SaberHumRules.stepVolume(1.0F, 1.0F), 0.0F);
        assertEquals(1.0F, SaberHumRules.stepVolume(2.0F, 1.0F), 0.0F,
                "当前音量超过通道上限时先夹到 1");

        // NaN/Inf 当前值按 0 起淡入，不能把 NaN 泄漏进 SoundEngine。
        float fromNaN = SaberHumRules.stepVolume(Float.NaN, DEFAULT_DUAL_VOLUME);
        assertEquals(0.20F * DEFAULT_DUAL_VOLUME, fromNaN, EPSILON);
        assertEquals(0.0F, SaberHumRules.stepVolume(Float.POSITIVE_INFINITY, 0.0F), 0.0F);
        assertEquals(0.0F, SaberHumRules.stepVolume(Float.NEGATIVE_INFINITY, 0.0F), 0.0F);

        // NaN/Inf 目标按 0 处理，于是走淡出而不是卡死。
        assertEquals(DEFAULT_SINGLE_VOLUME * (1.0F - SaberHumRules.FADE_OUT_STEP),
                SaberHumRules.stepVolume(DEFAULT_SINGLE_VOLUME, Float.NaN), EPSILON);
        assertEquals(DEFAULT_SINGLE_VOLUME * (1.0F - SaberHumRules.FADE_OUT_STEP),
                SaberHumRules.stepVolume(DEFAULT_SINGLE_VOLUME, Float.NEGATIVE_INFINITY), EPSILON);
    }

    // ------------------------------------------------------------------ 招架来源真值表

    /**
     * {@link SaberBlockCompat#classifyShieldBlockOutcome} 的八种组合全表。
     *
     * <p>{@code originalBlocked} 是「原版判定就已经挡下」，{@code finalBlocked} 是
     * {@code LivingShieldBlockEvent#getBlocked()} 的终值，{@code saberBlocking} 是这一 tick
     * {@code SaberBlockState.isBlocking(entity)} 的读数。</p>
     */
    @Test
    void shieldBlockOutcomeRequiresBlockedBySomethingOtherThanTheVanillaShield() {
        // 只有 (false, true, true) 是光剑招架。
        assertTrue(SaberBlockCompat.classifyShieldBlockOutcome(false, true, true),
                "原版没挡 + 事件被置为格挡 + 自己处于光剑格挡态 = 光剑招架");

        assertFalse(SaberBlockCompat.classifyShieldBlockOutcome(false, true, false),
                "原版没挡、事件被置为格挡，但自己没有光剑格挡态：来源不明，不能吃原版音");
        assertFalse(SaberBlockCompat.classifyShieldBlockOutcome(false, false, true),
                "处于光剑格挡态但事件没被置为格挡（BYPASSES_SHIELD 穿透 / 背对）：不是招架");
        assertFalse(SaberBlockCompat.classifyShieldBlockOutcome(false, false, false),
                "普通受击");
        assertFalse(SaberBlockCompat.classifyShieldBlockOutcome(true, true, true),
                "P1-2 回归：原版盾牌挡下了这一击（哪怕副手也亮着剑、哪怕盾牌同 tick 被打爆），必须留给原版");
        assertFalse(SaberBlockCompat.classifyShieldBlockOutcome(true, true, false),
                "原版盾牌挡下、没举剑：原版");
        assertFalse(SaberBlockCompat.classifyShieldBlockOutcome(true, false, true),
                "原版挡住又被人改成不挡：不是光剑招架");
        assertFalse(SaberBlockCompat.classifyShieldBlockOutcome(true, false, false),
                "原版挡住又被人改成不挡、也没举剑");
    }

    // ------------------------------------------------------------------ SaberBlockCompat 闸门

    @Test
    void shieldBlockReplacementRefusesEverythingWithoutASelfEntity() {
        assertEquals(29, SaberBlockCompat.SHIELD_BLOCK_ENTITY_EVENT, "原版盾牌格挡事件 id 是 29");
        assertEquals(0.42F, SaberBlockCompat.SABER_BLOCK_VOLUME, 0.0F,
                "ARC 格挡音量固定 0.42：与三段挥砍（0.38/0.38/0.42）里最响的一档持平");

        assertFalse(SaberBlockCompat.shouldReplaceShieldBlockEvent(
                        null, null, SaberBlockCompat.SHIELD_BLOCK_ENTITY_EVENT, true),
                "没有广播者时不能替换，哪怕来源标记是光剑");
        assertFalse(SaberBlockCompat.shouldReplaceShieldBlockEvent(null, null, (byte) 30, true),
                "非 29 的事件 id 一律放行原版");
        assertFalse(SaberBlockCompat.shouldReplaceShieldBlockEvent(null, null, (byte) 0, true),
                "非 29 的事件 id 一律放行原版");
        assertFalse(SaberBlockCompat.shouldReplaceShieldBlockEvent(
                        null, null, SaberBlockCompat.SHIELD_BLOCK_ENTITY_EVENT, false),
                "来源标记为 false 时必须放行原版盾牌音");
    }
}
