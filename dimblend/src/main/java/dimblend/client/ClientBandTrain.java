package dimblend.client;

import dimblend.band.BandTrainMath;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;

/**
 * 客户端缓存区域进度条列车标记的两端（服务端 {@link dimblend.band.BandTrainPayload} 下发）。
 *
 * <p>服务端只在位置变化时下发，因此“收不到新值”是常态：标记继续用上一次收到的两端（需求 #6），
 * 不再因为玩家离开列车 320 格、客户端丢掉整个 sublevel 而整条消失。切关卡/维度时清空，
 * 避免把上一局的列车位置画到新世界（离开该维度或断线即失效）。</p>
 *
 * <p>{@code alert} 随同一包缓存：{@link dimblend.api.BandTrainMarker} 生效时白线画红（需求
 * §3.3 龙巢）。它和两端是同一个“最近一次下发”的整体，清空也一起清，避免位置还是上一局、颜色
 * 却是本局的红色。</p>
 */
public final class ClientBandTrain {
    private static volatile Level level;
    private static volatile double lastHeadX = Double.NaN;
    private static volatile double lastTailX = Double.NaN;
    private static volatile boolean lastAlert;

    private ClientBandTrain() {
    }

    /** 收到服务端下发的两端与警戒位；关卡已切换时先清掉旧值。 */
    public static void apply(double headX, double tailX, boolean alert) {
        Level current = Minecraft.getInstance().level;
        if (current == null) {
            return;
        }
        resetIfLevelChanged(current);
        lastHeadX = headX;
        lastTailX = tailX;
        lastAlert = alert;
    }

    /** 当前关卡下要画的两端；从未收到过（或刚切关卡）→ empty，标记不画。 */
    public static Optional<BandTrainMath.Selection> extent(Level current) {
        resetIfLevelChanged(current);
        // 本帧没有新的服务端结果，沿用上一次（需求 #6）。
        return BandTrainMath.keepLast(Optional.empty(), lastHeadX, lastTailX);
    }

    /** 当前关卡下白线是否画警戒红；与 {@link #extent} 同源，切关卡一并复位。 */
    public static boolean alert(Level current) {
        resetIfLevelChanged(current);
        return lastAlert;
    }

    public static void reset() {
        level = null;
        lastHeadX = Double.NaN;
        lastTailX = Double.NaN;
        lastAlert = false;
    }

    private static void resetIfLevelChanged(Level current) {
        if (current != level) {
            reset();
            level = current;
        }
    }
}
