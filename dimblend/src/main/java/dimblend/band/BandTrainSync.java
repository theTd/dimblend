package dimblend.band;

import dimblend.DimBlendRegistries;
import dimblend.api.BandTrainMarker;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

/**
 * 服务端把区域进度条列车标记的两端（{@link BandTrainLocator} 的候选 + {@link BandTrainMath}
 * 的筛选）推给旋转维度里的玩家，只在位置变化时下发。
 *
 * <p>为什么需要同步：见 {@link BandTrainLocator}——票据是服务端的，320 格网络跟踪又让客户端
 * 看不到远处的列车。客户端收到后缓存（{@link dimblend.client.ClientBandTrain}），收不到新值
 * 就继续用上一次（需求 #6：白线保留最后一次，不再消失）。</p>
 *
 * <p>每 20 tick 扫一次（1 秒）：sable 的物理位置本身每 tick 在变，但 HUD 白线是 81px 的进度条
 * 映射，1 秒的粒度足够，且避免了每 tick 遍历本维度所有 force-loaded sublevel。候选表整维度
 * 只收一次，每个玩家再按自己的 320 格窗口选“最前一辆”——窗口是玩家相对的，同一个候选表对
 * 不同玩家会得出不同结果。下发的是这列车的整链两端（{@code headX} 更远 / {@code tailX} 更近），
 * HUD 才能同时画出车头与车尾两个像素字形。</p>
 *
 * <p>{@link BandTrainMarker#overrideFor(UUID, double)} 对当前玩家生效时发送它给定的 x 与警戒位，绕过
 * {@link BandTrainLocator} 候选与 320 格窗口（需求 §3.3：标记指向龙巢并变红，龙巢在龙巢车厢
 * 里，不需要是“常加载车体”也不必在玩家 320 格内）。override 清空后下一次扫描回到常规逻辑；
 * 去重表存整条 payload（两端 + alert），所以清空或颜色翻转都会重发，而重复值不发。清空时若玩家
 * 320 格内恰好没有车，{@link #resolvePayload} 会用上一次的 x 补发一条 {@code alert = false}，
 * 否则客户端的红线永远留在屏幕上（龙巢消失的位置通常不是列车所在的位置）。</p>
 *
 * <p>用 {@code @EventBusSubscriber} 而不是在 {@link dimblend.DimBlend} 里注册：本类的方法签名
 * 不引用任何 sable 类型，FML 启动扫描可以安全加载它；sable 缺席由 locator 的 isLoaded 守卫
 * 处理。去重表按玩家记最后一次下发的 payload；退出或换维度时清掉，回到旋转维度后一定重发
 * 一次。客户端没协商出 {@code dimblend:band_train} 通道时整条推送跳过，绝不发未注册的
 * modded payload。</p>
 */
@EventBusSubscriber(modid = "dimblend")
public final class BandTrainSync {
    /** 扫描节奏：20 tick = 1 秒。 */
    public static final int SCAN_INTERVAL_TICKS = 20;

    private static final Map<UUID, BandTrainPayload> SENT = new HashMap<>();

    private BandTrainSync() {
    }

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if (!level.dimension().equals(DimBlendRegistries.ROTATING_LEVEL)) {
            return;
        }
        if (level.getGameTime() % SCAN_INTERVAL_TICKS != 0L) {
            return;
        }
        if (level.players().isEmpty()) {
            return;
        }
        List<BandTrainMath.Candidate> candidates = null;
        for (ServerPlayer player : level.players()) {
            BandTrainMarker.Marker marker = BandTrainMarker.overrideFor(player.getUUID(), player.getX());
            if (marker == null && candidates == null) {
                candidates = BandTrainLocator.candidates(level);
            }
            sync(player, marker, candidates == null ? List.of() : candidates, false);
        }
    }

    public static void pushBaseline(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        if (!level.dimension().equals(DimBlendRegistries.ROTATING_LEVEL)) {
            send(player, BandTrainPayload.EMPTY);
            return;
        }
        BandTrainMarker.Marker marker = BandTrainMarker.overrideFor(player.getUUID(), player.getX());
        sync(player, marker, marker == null ? BandTrainLocator.candidates(level) : List.of(), true);
    }

    private static void sync(ServerPlayer player, BandTrainMarker.Marker marker,
            List<BandTrainMath.Candidate> candidates, boolean baseline) {
        Optional<BandTrainMath.Selection> located = marker == null
                ? BandTrainMath.selectFrontmost(candidates, player.getX(), player.getZ())
                : Optional.empty();
        UUID playerId = player.getUUID();
        BandTrainPayload previous = SENT.get(playerId);
        BandTrainPayload payload = resolvePayload(marker, located, previous);
        if (payload == null && baseline) {
            payload = BandTrainPayload.EMPTY;
        }
        // No ordinary update means the client keeps its last marker. Only a fresh baseline can clear it.
        if (payload != null && !payload.equals(previous) && send(player, payload)) {
            SENT.put(playerId, payload);
        }
    }

    private static boolean send(ServerPlayer player, BandTrainPayload payload) {
        if (!NetworkRegistry.hasChannel(player.connection, BandTrainPayload.TYPE.id())) {
            return false;
        }
        player.connection.send(new ClientboundCustomPayloadPacket(payload));
        return true;
    }

    /**
     * 本 tick 要下发的 payload，{@code null} 表示不发。
     *
     * <p>override 对当前玩家生效时发送它的 x 与警戒位。override 失效后，只有两种情况必须发：
     * 320 格内找到了车（回到常规目标），或者上一次是警戒位——后者是需求 §3.3 的收尾：龙巢消失
     * 时玩家可能正站在 320 格内没有车的区段，此时若直接 {@code continue}，客户端会永远停在
     * 红色警戒线上。清警戒时沿用上一次的 x，让白线留在原地而不是跳开。
     *
     * <p>纯函数，服务端 tick 与单测共用；{@code previous} 是该玩家最后一次成功下发的
     * payload（或 null）。
     */
    @javax.annotation.Nullable
    static BandTrainPayload resolvePayload(
            @javax.annotation.Nullable BandTrainMarker.Marker marker,
            Optional<BandTrainMath.Selection> located,
            @javax.annotation.Nullable BandTrainPayload previous) {
        if (marker != null) {
            return BandTrainPayload.at(marker.centerX(), marker.alert());
        }
        if (located != null && located.isPresent()) {
            BandTrainMath.Selection selection = located.get();
            return new BandTrainPayload(selection.headX(), selection.tailX(), false);
        }
        if (previous != null && previous.alert()) {
            return BandTrainPayload.at(previous.headX(), false);
        }
        return null;
    }

    public static void forget(UUID playerId) {
        SENT.remove(playerId);
    }

    public static void reset() {
        SENT.clear();
    }
}
