package dimblend.radio.client;

import java.util.UUID;

import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import net.minecraft.world.phys.Vec3;

/**
 * 保持窗口：Sable 的 tracking 会在跳跃、落地、跨台阶、走下边缘的一两 tick 瞬时变 null，
 * 直接拿裸值做接收过滤会让外部电台漏进来。这里以「最后一次真实观测 + 客户端自增 tick 序号
 * + 世界包围盒」保持最多 {@link #HOLD_TICKS} tick，离开边界立即释放，不续期。
 */
public final class SableOnboardTracker {
    /** 跳跃/落地空窗上限：20 客户端 tick = 1 秒（第 20 tick 仍保持，第 21 tick 清空）。 */
    public static final long HOLD_TICKS = 20;

    /** 盒顶余量：覆盖玩家从车顶跳起越过紧盒的一瞬；车厢正下方与横向出界仍然立即释放。 */
    public static final double TOP_MARGIN = 1.5;

    /** 最后一次真实观测到的子层级与它被观测到的客户端 tick；{@link #EMPTY} 表示不在任何 Sable 上。 */
    public record State(UUID id, long lastSeenTick) {
        public static final State EMPTY = new State(null, Long.MIN_VALUE);
    }

    /**
     * 一轮观察的结果。
     *
     * @param previous 上一轮的 State
     * @param clientTick 本轮客户端自增 tick（不随雨天/掉刻变慢）
     * @param observed 本轮的 tracking/vehicle 子层级 UUID；null 表示本轮没观测到
     * @param previousBoundsContainsPlayer 上一次的 UUID 仍存在、未 removed，且玩家脚点还在它的
     *                                      包围盒内（盒顶 1.5 格余量已由 {@link #insideBounds} 算好）
     * @param eligible 玩家可以被观测（存活、非旁观）；false 立即清空
     */
    public static State observe(State previous, long clientTick, UUID observed,
            boolean previousBoundsContainsPlayer, boolean eligible) {
        if (!eligible) {
            return State.EMPTY;
        }
        if (observed != null) {
            // 真实观测优先：上车立即采用，换一节车厢立即切换，与保持窗口无关。
            return new State(observed, clientTick);
        }
        if (previous != null && previous.id() != null && previousBoundsContainsPlayer
                && clientTick - previous.lastSeenTick() <= HOLD_TICKS) {
            // 保持，但不更新 lastSeenTick：第 21 tick 到点即释放。
            return previous;
        }
        return State.EMPTY;
    }

    /**
     * 玩家脚点是否仍在该子层级的扫掠盒里：XZ 投影内，且 {@code minY <= y <= maxY + 1.5}。
     *
     * <p>纯几何，由 {@code SableJukeboxProbe#containsPlayer} 解析到子层级后调用；这个余量
     * 让车顶跳起不至于漏音，同时车厢正下方与横向出界仍然立即释放。</p>
     */
    public static boolean insideBounds(BoundingBox3dc box, Vec3 pos) {
        return box != null && pos != null
                && box.minX() <= pos.x && pos.x <= box.maxX()
                && box.minZ() <= pos.z && pos.z <= box.maxZ()
                && box.minY() <= pos.y && pos.y <= box.maxY() + TOP_MARGIN;
    }

    private SableOnboardTracker() {
    }
}
