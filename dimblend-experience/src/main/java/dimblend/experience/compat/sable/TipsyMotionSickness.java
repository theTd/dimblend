package dimblend.experience.compat.sable;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dimblend.experience.compat.tavern.SlightlyTipsyRules;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.joml.Vector3d;

/**
 * 「若有微醺效果的玩家 位于一个速度大于4的sable上 则 获得一次 反胃30秒 并消除微醺」。
 *
 * <p>每 tick 只看一件事：乘客身上有没有 {@code kaleidoscope_tavern:slightly_tipsy}。
 * 没有就立刻返回——这也是本类的性能口径：绝大多数 tick 在 {@code hasEffect} 这一条
 * O(1) 判定上结束，不会去碰 Sable 的 plot 追踪或物理句柄。真的带着微醺上车，才按
 * {@code SableSpeedAdvancement} 同款方式解析归属载具（{@code getTrackingOrVehicleSubLevel}
 * 先、{@code getContaining} 兜底），再读刚体线速度模。</p>
 *
 * <p>“获得一次”的语义由「先删微醺再给反胃」自然保证：微醺被消掉之后同一辆快车的后续 tick
 * 全部走 {@code hasEffect} 短路，不会每 tick 续一次反胃；要再触发只能重新喝一杯。</p>
 *
 * <p>反胃一律<b>归一</b>成「600 tick / lvl 0」：给新效果前先把身上已有的
 * {@code minecraft:nausea} 删掉。{@code addEffect} 对同种效果只取“更强的那份”
 * （时长与等级各取大），旧反胃若是 lvl 1+ 或还剩 900 tick，就会把这次 30 秒整段吃掉。</p>
 *
 * <p>与 {@code SableSpeedAdvancement} 一样不用 {@code @EventBusSubscriber}：本类引用 Sable 类型，
 * 只由 {@code DimBlend} 在 {@code sable} 与 {@code kaleidoscope_tavern} 同时在场时显式
 * {@link #register()}，无 Sable / 无酒馆的安装里本类不会被类加载。</p>
 */
public final class TipsyMotionSickness {
    /** 只在 {@code ModList.isLoaded("sable") && ModList.isLoaded("kaleidoscope_tavern")} 时调用。 */
    public static void register() {
        NeoForge.EVENT_BUS.addListener(TipsyMotionSickness::onPlayerTick);
    }

    private static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (!isPlayerEligible(player.isAlive(), player.isSpectator())) {
            return;
        }
        // 先做 O(1) 短路：没有微醺的玩家一次 Sable 解析都不做。
        Holder<MobEffect> tipsy = SlightlyTipsyRules.tipsyEffect();
        if (tipsy == null || !player.hasEffect(tipsy)) {
            return;
        }
        SubLevel subLevel = resolveSubLevel(player);
        if (subLevel == null) {
            return;
        }
        applyIfEligible(player, subLevel);
    }

    /**
     * 触发本体：玩家与载具都由调用方给出，速度达标且玩家确实带微醺时清微醺、给反胃。
     *
     * <p>与 {@link #onPlayerTick} 拆开是为了让 GameTest 能用真实 {@link ServerPlayer} 直接喂一个
     * 速度已知的载具（{@code 3.9 m/s} 不动、{@code 4.1 m/s} 清微醺并给 600 tick 反胃、第二次调用
     * 空转），不必依赖“玩家真被服务器 tick 到”这种只有真实连接才建立的运行时状态。</p>
     *
     * @return true = 本次调用确实清掉了微醺并给了反胃
     */
    public static boolean applyIfEligible(ServerPlayer player, SubLevel subLevel) {
        if (!isPlayerEligible(player.isAlive(), player.isSpectator())) {
            return false;
        }
        Holder<MobEffect> tipsy = SlightlyTipsyRules.tipsyEffect();
        if (tipsy == null || !player.hasEffect(tipsy)) {
            return false;
        }
        if (!subLevelExceedsThreshold(subLevel)) {
            return false;
        }
        player.removeEffect(tipsy);
        // 先清掉身上可能已有的反胃：addEffect 只会“取更强的那份”（时长/等级取大），
        // 旧反胃若是 lvl 1+ 或还剩 900 tick，就会把这次「固定 600 tick lvl 0」吃掉。
        if (player.hasEffect(MobEffects.CONFUSION)) {
            player.removeEffect(MobEffects.CONFUSION);
        }
        player.addEffect(new MobEffectInstance(MobEffects.CONFUSION,
                SlightlyTipsyRules.NAUSEA_DURATION_TICKS, SlightlyTipsyRules.NAUSEA_AMPLIFIER));
        return true;
    }

    /**
     * 触发资格：只有存活且非旁观的玩家才可能晕船。
     *
     * <p>与 {@code SableSpeedAdvancement#isPlayerEligible} 同一理由——{@code ServerPlayer.die()} 不会
     * 立刻卸下载具座位，死者仍可能被解析到一辆高速载具上。</p>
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

    /** 载具刚体线速度模 &gt; 4.0 m/s 才为真；未组装 / 已移除 / 无刚体一律 false。 */
    public static boolean subLevelExceedsThreshold(SubLevel subLevel) {
        if (!(subLevel instanceof ServerSubLevel serverSubLevel) || serverSubLevel.isRemoved()) {
            return false;
        }
        RigidBodyHandle handle = RigidBodyHandle.of(serverSubLevel);
        if (handle == null || !handle.isValid()) {
            return false;
        }
        Vector3d velocity = handle.getLinearVelocity(new Vector3d());
        return SlightlyTipsyRules.exceedsThreshold(velocity.x, velocity.y, velocity.z);
    }

    private TipsyMotionSickness() {
    }
}
