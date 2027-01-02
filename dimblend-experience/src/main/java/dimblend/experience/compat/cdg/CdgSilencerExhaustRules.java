package dimblend.experience.compat.cdg;

/**
 * 小型 / 模块化柴油机装配消音器时的「排气受阻」纯规则（零 Minecraft / NeoForge 依赖）：
 * <ul>
 *   <li>运转中加装消音器不立刻卡死，保持正常转速直至停机；</li>
 *   <li>从停机态带消音器启动（或停机后再启动）时，转速锁定在 16 RPM 不再爬升，
 *       护目镜显示「排气受阻」；</li>
 *   <li>手动移除消音器后立即解除锁定，恢复正常爬梯；</li>
 *   <li>大型柴油机（HugeDieselEngine）不受此限制。</li>
 * </ul>
 */
public final class CdgSilencerExhaustRules {

    /** 排气受阻时的锁定转速（RPM）。 */
    public static final float EXHAUST_BLOCKED_RPM = 16.0F;

    /** 护目镜提示 lang 键（zh_cn: 排气受阻）。 */
    public static final String EXHAUST_BLOCKED_HINT_KEY = "hud.dimblend_experience.diesel_engine_exhaust_blocked";

    /** BE 同步 NBT 键（客户端护目镜显示依赖此键）。 */
    public static final String EXHAUST_BLOCKED_NBT_KEY = "DimBlendExhaustBlocked";

    /**
     * 判断本次运行 tick 是否属于「从停机态启动 / 停机后再启动」。
     *
     * <p>兼顾旧存档迁移：老存档中尚未写入 {@code wasRunning} 时读出默认 {@code false}，
     * 但正在运转的引擎 {@code rampTicks > 0}，据此避免误把老存档里已运转的静音机判成重启。</p>
     */
    public static boolean isStartingFromStopped(boolean wasRunning, int rampTicks) {
        return !wasRunning && rampTicks <= 0;
    }

    /**
     * 状态迁移：决定当前 tick 结束后引擎是否处于「排气受阻」态。
     */
    public static boolean nextExhaustBlockedState(
            boolean currentlyBlocked,
            boolean wasRunning,
            int rampTicks,
            boolean nowRunning,
            boolean hasSilencer) {
        if (!hasSilencer || !nowRunning) {
            return false;
        }
        if (currentlyBlocked) {
            return true;
        }
        return isStartingFromStopped(wasRunning, rampTicks);
    }

    /** 排气受阻时停止推进点火爬梯计时。 */
    public static boolean shouldAdvanceRamp(boolean exhaustBlocked) {
        return !exhaustBlocked;
    }

    /** 排气受阻时强制把输出转速钳在 16 RPM（若燃料本身额定更低则取额定值）。 */
    public static float clampedBlockedSpeed(float ratedSpeed) {
        return Math.min(EXHAUST_BLOCKED_RPM, Math.max(0.0F, ratedSpeed));
    }

    /** 护目镜是否显示「排气受阻」（活塞损坏优先级更高，损坏时不叠显示）。 */
    public static boolean shouldShowExhaustBlockedGoggle(boolean pistonDamaged, boolean exhaustBlocked) {
        return !pistonDamaged && exhaustBlocked;
    }

    private CdgSilencerExhaustRules() {
    }
}
