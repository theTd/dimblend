package dimblend.blocks.power;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;

/**
 * 可选模组（{@code dimblend} / {@code sable} / {@code create}）的唯一安全分派点。
 *
 * <p>本类只做 {@code ModList} 判定并转交给隔离的桥接类：{@link DimblendBridge} 才直接引用
 * {@code dimblend.*} 类型，{@link SableBridge} 才直接引用 {@code dev.ryanhcode.sable.*} 类型。
 * 两个桥接类的类体只会在对应模组在场时被类加载器解析，因此只装 {@code dimblend-blocks}
 * （甚至只装 {@code dimblend-blocks} + Create）时不会出现 {@code NoClassDefFoundError}。</p>
 *
 * <p>单测 JVM 里 {@code ModList.get()} 可能为 null 或抛异常，统一按「未安装」处理并缓存结果，
 * 不把测试环境的问题带进运行期逻辑。</p>
 */
public final class PowerCompat {
    public static final String DIMBLEND = "dimblend";
    public static final String SABLE = "sable";
    public static final String CREATE = "create";

    private static final Map<String, Boolean> LOADED = new ConcurrentHashMap<>();

    private PowerCompat() {
    }

    /** 模组是否在场；永不抛异常，结果固定缓存（模组表在加载完成后不再变化）。 */
    public static boolean isModLoaded(String modId) {
        if (modId == null) {
            return false;
        }
        return LOADED.computeIfAbsent(modId, id -> {
            try {
                ModList list = ModList.get();
                return list != null && list.isLoaded(id);
            } catch (Throwable ignored) {
                return false;
            }
        });
    }

    public static boolean createLoaded() {
        return isModLoaded(CREATE);
    }

    public static boolean dimblendLoaded() {
        return isModLoaded(DIMBLEND);
    }

    public static boolean sableLoaded() {
        return isModLoaded(SABLE);
    }

    /**
     * 把方块所在位置投影到世界坐标：{@code dimblend} 在场走 {@code WorldPositions.projectToWorld}，
     * 否则 {@code sable} 在场时走 {@code SableCompanion.projectOutOfSubLevel}，都不在时原样返回。
     */
    public static Vec3 projectToWorld(Level level, Vec3 position) {
        if (level == null || position == null) {
            return position;
        }
        if (dimblendLoaded()) {
            return DimblendBridge.projectToWorld(level, position);
        }
        if (sableLoaded()) {
            return SableBridge.projectToWorld(level, position);
        }
        return position;
    }

    /** 方块中心投影到世界坐标后所在的整格坐标。 */
    public static BlockPos projectToWorldPos(Level level, BlockPos pos) {
        Vec3 projected = projectToWorld(level, Vec3.atCenterOf(pos));
        if (projected == null) {
            return pos;
        }
        return BlockPos.containing(projected);
    }

    /**
     * 已投影世界坐标 {@code worldBlockX} 所在旋转分带的 lane 名；{@code dimblend} 缺席或
     * 目标维度不是旋转维度时返回空串。
     */
    public static String laneAt(ServerLevel level, int worldBlockX) {
        if (level == null || !dimblendLoaded()) {
            return "";
        }
        String lane = DimblendBridge.laneAt(level, worldBlockX);
        return lane == null ? "" : lane;
    }

    /**
     * 已投影世界坐标处的时间：{@code dimblend} 在场时在 {@code ServerBandTime.run} 栈内读取
     * （旋转维度的固定带会被该栈钉住时间，地表带不受影响仍读世界时钟）。
     */
    public static long dayTimeAt(Level level, BlockPos worldPos) {
        if (level == null) {
            return 0L;
        }
        if (!dimblendLoaded() || worldPos == null) {
            return level.getDayTime();
        }
        return DimblendBridge.dayTimeAt(level, worldPos);
    }
}