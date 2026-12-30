package dimblend.experience.compat.create;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * Create 动力部件扳手编辑停机规则的纯状态机与判定函数（2026-12-30 追加需求）。
 *
 * <p>口径：</p>
 * <ul>
 *   <li>扳手旋转：网络转速必须为 0（默认同时拦截“自身静止但旋转后会接上运转中邻轴”），否则拦截并提示
 *       「我最好停机后再编辑」；</li>
 *   <li>扳手拆除（潜行右键）：部件转速非 0 时，普通部件阻止拆除、套壳部件仅放行拆外壳，均提示
 *       「我最好停机后再编辑(再次拆除将生效)」并在 4 秒（80 tick）内为同一格解锁二次确认；</li>
 *   <li>应力表 / 转速表豁免停机限制（按默认口径 Q3：放置、旋转、拆除均豁免，可随时切换）。</li>
 * </ul>
 */
public final class KineticWrenchGuardRules {

    /** 4 秒 = 80 tick（含边界，<= 80 tick 有效）。 */
    public static final long DOUBLE_DISMANTLE_WINDOW_TICKS = 80L;

    /** 决策项 Q3 默认：应力表/转速表运转中拆除同样豁免。 */
    public static volatile boolean GAUGE_EXEMPT_DISMANTLE = true;

    /** 决策项 Q3 默认：静止部件若旋转后会立刻接上运转中的邻轴，同样拦下。 */
    public static volatile boolean BLOCK_ROTATE_INTO_SPINNING_NETWORK = true;

    public enum DismantleAction {
        /** 允许直接拆除（非旋转、已豁免，或 4 秒内二次确认生效）。 */
        ALLOW_DISMANTLE,
        /** 首次潜行扳手且为套壳件：仅允许拆外壳，同时武装 4 秒窗口并显示 hotbar 提示。 */
        STRIP_CASING_AND_ARM,
        /** 首次潜行扳手且为非套壳件：阻止拆除，武装 4 秒窗口并显示 hotbar 提示。 */
        BLOCK_AND_ARM
    }

    public record ArmedDismantle(
            ResourceKey<Level> dimension,
            BlockPos pos,
            ResourceLocation blockId,
            @Nullable WeakReference<Object> targetRef,
            boolean hasTargetIdentity,
            long armedGameTime) {

        boolean matchesTarget(@Nullable Object currentTarget) {
            if (!hasTargetIdentity) {
                return currentTarget == null;
            }
            return currentTarget != null && targetRef != null && targetRef.get() == currentTarget;
        }
    }

    private final Map<UUID, ArmedDismantle> armed = new HashMap<>();

    public static boolean isRotateBlocked(
            boolean guardEnabled,
            boolean creativeExempt,
            boolean isGauge,
            boolean selfRotating,
            boolean rotatedConnectsToSpinning) {
        if (!guardEnabled || creativeExempt || isGauge) {
            return false;
        }
        if (selfRotating) {
            return true;
        }
        return BLOCK_ROTATE_INTO_SPINNING_NETWORK && rotatedConnectsToSpinning;
    }

    public static boolean isDismantleExempt(boolean guardEnabled, boolean creativeExempt, boolean isGauge) {
        if (!guardEnabled || creativeExempt) {
            return true;
        }
        return isGauge && GAUGE_EXEMPT_DISMANTLE;
    }

    /**
     * 判定本次潜行扳手拆卸的动作并更新该玩家的 4 秒二次确认槽位。
     * 确认槽位绑定到 {@code (dimension, pos, blockId, targetInstance)}，坐标不变但被替换为另一方块
     * 或同类型新方块实体实例时不会继承旧确认。
     */
    public DismantleAction evaluateDismantle(
            UUID playerId,
            ResourceKey<Level> dimension,
            BlockPos pos,
            ResourceLocation blockId,
            @Nullable Object targetInstance,
            long gameTime,
            boolean guardEnabled,
            boolean creativeExempt,
            boolean isGauge,
            boolean selfRotating,
            boolean isEncasedBlock) {
        if (isDismantleExempt(guardEnabled, creativeExempt, isGauge) || !selfRotating) {
            armed.remove(playerId);
            return DismantleAction.ALLOW_DISMANTLE;
        }
        ArmedDismantle prev = armed.get(playerId);
        if (prev != null
                && prev.dimension().equals(dimension)
                && prev.pos().equals(pos)
                && Objects.equals(prev.blockId(), blockId)
                && prev.matchesTarget(targetInstance)
                && gameTime >= prev.armedGameTime()
                && gameTime - prev.armedGameTime() <= DOUBLE_DISMANTLE_WINDOW_TICKS) {
            armed.remove(playerId);
            return DismantleAction.ALLOW_DISMANTLE;
        }
        arm(playerId, dimension, pos, blockId, targetInstance, gameTime);
        return isEncasedBlock ? DismantleAction.STRIP_CASING_AND_ARM : DismantleAction.BLOCK_AND_ARM;
    }

    /** 显式重绑确认槽位（用于套壳件剥壳成功后，把 4 秒二次确认绑定到剥壳后的真实裸露方块 ID 与实例）。 */
    public void arm(
            UUID playerId,
            ResourceKey<Level> dimension,
            BlockPos pos,
            ResourceLocation blockId,
            @Nullable Object targetInstance,
            long gameTime) {
        armed.put(playerId, new ArmedDismantle(
                dimension,
                pos.immutable(),
                blockId,
                targetInstance == null ? null : new WeakReference<>(targetInstance),
                targetInstance != null,
                gameTime));
    }

    /** 当指定坐标发生方块破坏或放置替换时，立刻作废所有指向该格的待确认槽位。 */
    public void invalidateAt(ResourceKey<Level> dimension, BlockPos pos) {
        if (armed.isEmpty()) {
            return;
        }
        armed.values().removeIf(entry -> entry.dimension().equals(dimension) && entry.pos().equals(pos));
    }

    public void clearPlayer(UUID playerId) {
        armed.remove(playerId);
    }

    public void clearAll() {
        armed.clear();
    }
}
