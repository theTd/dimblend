package dimblend.experience.compat.tacz.killfeed;

import dimblend.experience.DimBlend;
import dimblend.experience.compat.sable.SableWorldPosition;
import dimblend.experience.tuning.TuningSettings;
import java.lang.reflect.Method;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.LogicalSide;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 击杀信息全局广播的服务端桥（批次 1219）。
 *
 * <p>上游 {@code tacz_kill_feed} 1.0.0 只在客户端监听 {@code EntityKillByGunEvent}，而 TaCZ 的
 * {@code ServerMessageGunKill} 只发给射击者的追踪实体，所以原来只有附近能看到击杀信息。
 * 本类在服务端监听同一个事件的 <b>SERVER 侧</b>派发（TaCZ 每杀必发；{@code logicalSide == SERVER}），
 * 把结构化字段打成 {@link KillFeedBroadcastPayload} 用 {@link PacketDistributor#sendToAllPlayers}
 * 发给全服玩家；每个客户端由 {@code TaczKillFeedClient} 按上游同一套排版本地渲染。</p>
 *
 * <p><b>没有任何 TaCZ 编译期依赖</b>（TaCZ 不在 build 的依赖表里）：事件类、getter 全部
 * {@code Class.forName} + {@code Method} 反射，事件用无泛型的
 * {@code IEventBus#addListener(Class, Consumer)} 注册；只在这一步失败时整体退化为「不开全局广播」。
 * TaCZ 缺席时根本不会调用 {@link #register()}（由 {@code DimBlend} 的 {@code isLoaded("tacz")} 门控）。</p>
 *
 * <p>开关：{@link TuningSettings#isKillFeedGlobalEnabled()}（{@code Config.KILL_FEED_GLOBAL_ENABLED}），
 * 关闭时本类不发任何包，上游 {@code tacz_kill_feed} 按原样在附近追踪范围内显示。</p>
 */
public final class TaczKillFeedGlobal {

    private static final String EVENT_CLASS = "com.tacz.guns.api.event.common.EntityKillByGunEvent";

    private static boolean registered;
    private static boolean warned;

    /** Called from {@code DimBlend} only when TaCZ is loaded. Never throws. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static synchronized void register() {
        if (registered) {
            return;
        }
        try {
            Class<?> eventType = Class.forName(EVENT_CLASS);
            Method getLogicalSide = eventType.getMethod("getLogicalSide");
            Method getAttacker = eventType.getMethod("getAttacker");
            Method getKilledEntity = eventType.getMethod("getKilledEntity");
            Method getGunId = eventType.getMethod("getGunId");
            Method isHeadShot = eventType.getMethod("isHeadShot");
            Consumer<Object> listener = event -> handle(event, getLogicalSide, getAttacker, getKilledEntity,
                    getGunId, isHeadShot);
            // No compile-time TaCZ type exists here: the raw (Class, Consumer) overload lets the bus
            // dispatch by the reflected event class while our consumer receives a plain Object.
            NeoForge.EVENT_BUS.addListener((Class) eventType, (Consumer) listener);
            registered = true;
        } catch (Throwable t) {
            DimBlend.LOGGER.warn("[dimblend_experience] Kill-feed global broadcast disabled: "
                    + "TaCZ kill event unavailable ({})", t.toString());
        }
    }

    /** Exposed for tests/audit only: whether the reflective subscription succeeded. */
    public static synchronized boolean isRegistered() {
        return registered;
    }

    private static void handle(Object event, Method getLogicalSide, Method getAttacker, Method getKilledEntity,
            Method getGunId, Method isHeadShot) {
        try {
            if (!(getLogicalSide.invoke(event) instanceof LogicalSide side) || side != LogicalSide.SERVER) {
                return;
            }
            if (!TuningSettings.isKillFeedGlobalEnabled()) {
                return;
            }
            if (!(getAttacker.invoke(event) instanceof LivingEntity attacker)
                    || !(getKilledEntity.invoke(event) instanceof LivingEntity victim)) {
                return;
            }
            if (!(attacker.level() instanceof ServerLevel level)) {
                return;
            }
            if (!(getGunId.invoke(event) instanceof ResourceLocation gunId)) {
                return;
            }
            boolean headshot = Boolean.TRUE.equals(isHeadShot.invoke(event));
            // Sable 子层级（列车车厢等）上的实体在 level 内记的是子层级坐标（约 20480000 量级），
            // 直接 distanceTo 会得到几千万米的假距离；先投影回真实世界坐标再算。
            Level victimLevel = victim.level() != null ? victim.level() : level;
            Vec3 attackerPos = SableWorldPosition.project(level, attacker.position());
            Vec3 victimPos = SableWorldPosition.project(victimLevel, victim.position());
            int distance = Math.round((float) attackerPos.distanceTo(victimPos));
            boolean victimIsPlayer = victim instanceof Player;
            // 哨戒机械臂的炮塔用假玩家名（Sentry_x_y_z / SentryC_n）作为攻击者，直接显示就是具体 id；
            // 命中炮塔时攻击者槽位改发翻译键（由各客户端按自己语言渲染成“炮塔击杀”）。
            Component attackerName = attacker.getDisplayName();
            if (isSentryTurretAttacker(attacker)) {
                attackerName = Component.translatable(KillFeedRules.TURRET_KILL_KEY);
            }
            PacketDistributor.sendToAllPlayers(new KillFeedBroadcastPayload(
                    attacker.getUUID(),
                    attackerName,
                    victim.getDisplayName(),
                    headshot,
                    gunId,
                    distance,
                    victimIsPlayer));
        } catch (Throwable t) {
            if (!warned) {
                warned = true;
                DimBlend.LOGGER.warn("[dimblend_experience] Kill-feed global broadcast event failed ({})",
                        t.toString());
            }
        }
    }

    /** 哨戒机械臂炮塔（方块炮塔或机械结构炮塔）的假玩家攻击者判定，口径见 {@link KillFeedRules}。 */
    private static boolean isSentryTurretAttacker(LivingEntity attacker) {
        String profileName = attacker instanceof Player player && player.getGameProfile() != null
                ? player.getGameProfile().getName()
                : null;
        return KillFeedRules.isSentryTurretAttacker(
                attacker.getClass().getName(),
                attacker instanceof FakePlayer,
                profileName);
    }

    private TaczKillFeedGlobal() {
    }
}