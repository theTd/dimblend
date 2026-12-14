package dimblend.experience.compat.coldsweat;

/**
 * 坐在 Create 坐垫上持续获得 Cold Sweat「恩典」的<b>纯规则</b>。
 *
 * <p>只比 {@code boolean} / {@code int} / 一个注册名字符串，不碰 {@code Player}、不碰注册表、
 * 不 import Cold Sweat 的任何 Java 类型（效果按注册名在运行期查），也不引用
 * {@code ResourceLocation}——后者一初始化就会摸到 {@code FMLEnvironment.dist}，在没有 modlauncher
 * 的纯 JVM 里直接炸。所以 {@code SeatGraceRulesTest} 能在没有 bootstrap 的 JVM 里直接跑。</p>
 *
 * <p><b>为什么要 80 tick 而不是"无限续"：</b>用户已拍板 {@code linger_4s}——座垫上每 tick 把恩典
 * 顶到 4 秒，起身后<b>不主动清除</b>，让它自然倒计时。4 秒既是"刚坐下立刻有感"，
 * 也短到不会让人误以为恩典可以拿来当免死金牌。</p>
 *
 * <p><b>为什么不覆盖玩家的登录恩典：</b>Cold Sweat 首次进服/死亡复活给的是
 * {@code grace_period_length}（默认 5 分钟 = 6000 tick）的恩典，而且
 * {@code MobEffectInstance} 的同效果合并是"时长与等级各取大"。所以只要把这条补丁限制在
 * {@link #shouldRefresh} 成立时（现值 {@code <= 60} tick）追加，5 分钟那条一次都不会被缩短——
 * 玩家在坐垫上坐下来的瞬间只会看到"恩典又被顶到 4 秒"这件事，而不会丢掉长恩典。</p>
 */
public final class SeatGraceRules {

    /** Cold Sweat 的恩典效果注册名（{@code namespace:path}）；解析成 ID 的动作留在 handler 侧。 */
    public static final String GRACE_EFFECT_ID = "cold_sweat:grace";

    /** 每次续期给到的时长：80 tick = 4 秒。 */
    public static final int GRACE_TICKS = 80;

    /**
     * 只剩这么多 tick（或更少）时才续期。
     *
     * <p>留 20 tick 的余量：{@link #GRACE_TICKS}（80）与它同时存在，意味着从 80 递减到 60 后每 20 tick 续期一次，
     * 恩典条在界面上不会一直满格、也不会中途闪断，也不会每 tick 发效果更新包。</p>
     */
    public static final int REFRESH_THRESHOLD_TICKS = 60;

    private SeatGraceRules() {
    }

    /** 只有存活且非旁观的玩家才该拿到恩典（旁观者没有体温，死者有尸体位置残留问题）。 */
    public static boolean isEligible(boolean alive, boolean spectator) {
        return alive && !spectator;
    }

    /**
     * 这一次要不要补一次恩典。
     *
     * <p>原版用 {@code -1}（{@code MobEffectInstance.INFINITE_DURATION}）表示无限时长，
     * 必须显式排除，否则带无限恩典的玩家每 tick 都会被尝试续期。</p>
     *
     * @param existingDurationTicks 玩家身上现有恩典的剩余 tick；{@code null} = 身上没有恩典；{@code < 0} = 无限时长
     */
    public static boolean shouldRefresh(Integer existingDurationTicks) {
        return existingDurationTicks == null
                || (existingDurationTicks >= 0 && existingDurationTicks <= REFRESH_THRESHOLD_TICKS);
    }
}
