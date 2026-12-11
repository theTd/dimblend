package dimblend.experience.compat.sable;

import org.joml.Vector3d;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dimblend.experience.advancement.DblAdvancements;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * 「回到未来」：玩家站在任意速度 &gt; 39.4 m/s 的 Sable 载具上（走上甲板或经座位乘坐）时解锁的
 * DBL 挑战进度。
 *
 * <p>父进度是 {@code dimblend_experience:dbl/root}，数据文件为
 * {@code data/dimblend_experience/advancement/dbl/back_to_the_future.json}。判据是
 * {@code minecraft:impossible}，只能由本类在服务端主动 award，因此不受任何原版触发器误触。</p>
 *
 * <p>阈值取 39.4 m/s（88 mph ≈ 39.34 m/s），严格大于才算达标。速度读 Sable 刚体的线速度模，
 * 单位 m/s：{@code RigidBodyHandle#getLinearVelocity} 的注释与 {@code EntitySubLevelUtil}
 * 的 m/s → m/t（乘 1/20）换算都证实了这一口径。</p>
 *
 * <p>本类只在 Sable 在场时由 {@code DimBlend} 构造器显式 {@link #register()}，不用
 * {@code @EventBusSubscriber}，所以无 Sable 的安装里本类根本不会被类加载。判定用的
 * {@link #exceedsThreshold(double)} 是纯函数，边界值（39.4 / NaN / 无穷 / 三维斜向）全部可在
 * 单测里覆盖。</p>
 */
public final class SableSpeedAdvancement {
    public static final ResourceLocation ADVANCEMENT_ID = DblAdvancements.BACK_TO_THE_FUTURE;
    /** 数据文件里唯一的判据键（{@code criteria.reach_88_mph}）。 */
    public static final String CRITERION_KEY = DblAdvancements.CRITERION_REACH_88_MPH;
    /** 88 mph ≈ 39.34 m/s，取 39.4 m/s 作为「达到 88 英里每小时」的门槛。 */
    public static final double THRESHOLD_METERS_PER_SECOND = 39.4D;

    /** 只在 Sable 在场时调用（{@code DimBlend} 构造器里的同款门控）。 */
    public static void register() {
        NeoForge.EVENT_BUS.addListener(SableSpeedAdvancement::onPlayerTick);
    }

    private static void onPlayerTick(PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            checkPlayer(player);
        }
    }

    /**
     * 单个玩家的完整判定：死亡/旁观跳过、已解锁走 O(1) 短路，然后解析脚下/乘坐的载具再校验速度。
     * 创造模式照常解锁（便于调试与实机核验），只排除死亡与旁观——避免旁观者幽灵飘过列车顶，
     * 也避免 {@code ServerPlayer.die()} 之后仍留在座位里的尸体按载具速度解锁。
     *
     * @return true = 本次调用确实把进度授予了该玩家
     */
    public static boolean checkPlayer(ServerPlayer player) {
        if (!isPlayerEligible(player.isAlive(), player.isSpectator())) {
            return false;
        }
        AdvancementHolder advancement = player.server.getAdvancements().get(ADVANCEMENT_ID);
        if (advancement == null || player.getAdvancements().getOrStartProgress(advancement).isDone()) {
            return false;
        }
        SubLevel subLevel = resolveSubLevel(player);
        return subLevel != null && grantIfEligible(player, subLevel);
    }

    /**
     * 授予逻辑本体：玩家与载具都由调用方给出，速度达标且尚未解锁时 award 判据。
     *
     * <p>与 {@link #checkPlayer(ServerPlayer)} 拆开是为了让 GameTest 能用真实
     * {@link ServerPlayer} 直接喂一个速度已知的载具，不必依赖实体跟踪/座位挂载这类
     * 只有真实客户端连接才会建立的运行时状态。</p>
     *
     * <p>玩家资格与 {@link #checkPlayer(ServerPlayer)} 共用
     * {@link #isPlayerEligible(boolean, boolean)}：两个入口都不可能把进度发给死人。</p>
     */
    public static boolean grantIfEligible(ServerPlayer player, SubLevel subLevel) {
        if (!isPlayerEligible(player.isAlive(), player.isSpectator())) {
            return false;
        }
        if (!subLevelExceedsThreshold(subLevel)) {
            return false;
        }
        return DblAdvancements.award(player, ADVANCEMENT_ID, CRITERION_KEY);
    }

    /**
     * 授予资格的纯函数：只有存活且非旁观的玩家才可能解锁。
     *
     * <p>单独抽出来是因为 {@code ServerPlayer.die()} 不会立刻卸下载具座位——死亡的乘客仍可能
     * 留在 plot 里被 {@link #resolveSubLevel(ServerPlayer)} 解析到载具，若只看旁观就会按尸体
     * 所乘载具的速度误发。</p>
     */
    static boolean isPlayerEligible(boolean alive, boolean spectator) {
        return alive && !spectator;
    }

    /** 玩家当前站立/行走，或经座位/载具乘坐的 Sable 载具；都不在载具上时为 null。 */
    private static SubLevel resolveSubLevel(ServerPlayer player) {
        SubLevel subLevel = Sable.HELPER.getTrackingOrVehicleSubLevel(player);
        if (subLevel == null) {
            // 兜底：plot 空间里保留的实体（跟踪点尚未落位）仍能按所在区块找回归属载具
            subLevel = Sable.HELPER.getContaining(player);
        }
        return subLevel;
    }

    /** 载具刚体线速度模 &gt; 39.4 m/s 才为真；未组装 / 已移除 / 无刚体一律 false。 */
    public static boolean subLevelExceedsThreshold(SubLevel subLevel) {
        if (!(subLevel instanceof ServerSubLevel serverSubLevel) || serverSubLevel.isRemoved()) {
            return false;
        }
        RigidBodyHandle handle = RigidBodyHandle.of(serverSubLevel);
        if (handle == null || !handle.isValid()) {
            return false;
        }
        Vector3d velocity = handle.getLinearVelocity(new Vector3d());
        return exceedsThreshold(velocity.x, velocity.y, velocity.z);
    }

    /** 速度模阈值判定；NaN、正负无穷与负值都不算达标（只要严格大于 39.4 才算）。 */
    public static boolean exceedsThreshold(double speedMetersPerSecond) {
        return Double.isFinite(speedMetersPerSecond) && speedMetersPerSecond > THRESHOLD_METERS_PER_SECOND;
    }

    /** 三分量速度模阈值判定：斜向飞行的载具按合成模长算（分量平方和溢出为非有限值时不算达标）。 */
    public static boolean exceedsThreshold(double vx, double vy, double vz) {
        return exceedsThreshold(Math.sqrt(vx * vx + vy * vy + vz * vz));
    }

    private SableSpeedAdvancement() {
    }
}
