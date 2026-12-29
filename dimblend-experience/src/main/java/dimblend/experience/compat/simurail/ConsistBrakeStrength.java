package dimblend.experience.compat.simurail;

import com.crystaelix.simurail.content.automatic_coupler.AutomaticCouplerBlockEntity;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dimblend.experience.mixin.compat.simurail.AutomaticCouplerPartnerAccessor;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.joml.Vector3d;

/**
 * 整列联挂编组的有效制动强度查询（2026-12-29，修复 B3/B4）。
 *
 * <p>Simurail 的 {@code PhysicsBogeyBlockEntity#getBrakeStrength()} 只读<b>单台转向架正上方</b>
 * 的红石信号：多转向架车厢或联挂多节车厢上，只有挂着控制器的那台转向架有刹车信号，其余转向架
 * （以及顶面装了交流发电机的转向架）{@code getBrakeStrength()} 恒为 0。</p>
 *
 * <p>本类按同一 {@code (dimension, gameTime)} 缓存整个联挂连通分量内的最大制动强度：
 * 从当前 {@link ServerSubLevel} 出发，沿车钩（{@link AutomaticCouplerPartnerAccessor}）与
 * 物理连接依赖（{@code sable$getConnectionDependencies()}）做 BFS（只访问已加载子世界，
 * 绝不触发加载），汇总所有活跃 {@link PhysicsBogeyBlockEntity} 的最大 {@code getBrakeStrength()}。</p>
 */
public final class ConsistBrakeStrength {

    private static final class DimensionCache {
        long gameTime = Long.MIN_VALUE;
        final Map<UUID, Double> maxBrakeBySubLevel = new HashMap<>();
    }

    private static final Map<ResourceKey<Level>, DimensionCache> CACHE = new HashMap<>();

    /** 纯函数合并本地与编组最大制动强度（钳在 {@code [0, 1]}，防 NaN/负值）。 */
    public static double combine(double localBrake, double consistBrake) {
        double a = Double.isFinite(localBrake) ? Math.max(0.0D, Math.min(1.0D, localBrake)) : 0.0D;
        double b = Double.isFinite(consistBrake) ? Math.max(0.0D, Math.min(1.0D, consistBrake)) : 0.0D;
        return Math.max(a, b);
    }

    /** 按已知的 {@link ServerSubLevel} 计算编组有效制动强度。 */
    public static double effectiveForSubLevel(@Nullable ServerLevel level, @Nullable ServerSubLevel subLevel,
            double localBrake) {
        if (level == null || subLevel == null || subLevel.isRemoved()) {
            return combine(localBrake, 0.0D);
        }
        return combine(localBrake, consistMaxBrake(level, subLevel));
    }

    /** 按方块所在位置（例如交流发电机下方的转向架）解析子世界并计算编组有效制动强度。 */
    public static double effectiveAtPos(@Nullable ServerLevel level, @Nullable BlockPos pos, double localBrake) {
        if (level == null || pos == null) {
            return combine(localBrake, 0.0D);
        }
        SubLevel containing = Sable.HELPER.getContaining(level, pos);
        if (containing instanceof ServerSubLevel serverSub && !serverSub.isRemoved()) {
            return combine(localBrake, consistMaxBrake(level, serverSub));
        }
        return combine(localBrake, 0.0D);
    }

    /**
     * 若方块在 Sable 子世界上，读取其物理刚体的瞬时线速度（m/s）；不在子世界或无刚体时返回 0。
     * 用于转向架单轴脱轨/空转时兜底交流发电机再生速度读数。
     */
    public static double subLevelLinearSpeed(@Nullable ServerLevel level, @Nullable BlockPos pos) {
        if (level == null || pos == null) {
            return 0.0D;
        }
        SubLevel containing = Sable.HELPER.getContaining(level, pos);
        if (!(containing instanceof ServerSubLevel serverSub) || serverSub.isRemoved()) {
            return 0.0D;
        }
        try {
            Vector3d vel = serverSub.latestLinearVelocity;
            if (vel == null) {
                return 0.0D;
            }
            double speed = vel.length();
            return Double.isFinite(speed) ? speed : 0.0D;
        } catch (RuntimeException | LinkageError ignored) {
            return 0.0D;
        }
    }

    /** 清理全部每 tick 缓存（服务器停服/切换存档时调用，防止旧维度引用残留）。 */
    public static void clearCache() {
        CACHE.clear();
    }

    private static double consistMaxBrake(ServerLevel level, ServerSubLevel start) {
        long now = level.getGameTime();
        DimensionCache dimCache = CACHE.computeIfAbsent(level.dimension(), ignored -> new DimensionCache());
        if (dimCache.gameTime != now) {
            dimCache.gameTime = now;
            dimCache.maxBrakeBySubLevel.clear();
        }
        UUID startId = start.getUniqueId();
        if (startId != null) {
            Double cached = dimCache.maxBrakeBySubLevel.get(startId);
            if (cached != null) {
                return cached;
            }
        }

        SubLevelContainer container = SubLevelContainer.getContainer(level);
        Set<UUID> visitedIds = new HashSet<>();
        ArrayDeque<ServerSubLevel> queue = new ArrayDeque<>();
        if (startId != null) {
            visitedIds.add(startId);
        }
        queue.add(start);

        double maxBrake = 0.0D;
        while (!queue.isEmpty()) {
            ServerSubLevel current = queue.poll();
            if (current == null || current.isRemoved() || current.getPlot() == null) {
                continue;
            }
            for (var actor : current.getPlot().getBlockEntityActors()) {
                if (actor instanceof PhysicsBogeyBlockEntity bogey && !bogey.isRemoved()) {
                    double b = bogey.getBrakeStrength();
                    if (Double.isFinite(b) && b > maxBrake) {
                        maxBrake = b;
                    }
                }
                if (actor instanceof AutomaticCouplerBlockEntity coupler && !coupler.isRemoved()
                        && container != null) {
                    UUID partnerId = ((AutomaticCouplerPartnerAccessor) (Object) coupler)
                            .dimblend$getPartnerSubLevelId();
                    if (partnerId != null && visitedIds.add(partnerId)) {
                        SubLevel partner = container.getSubLevel(partnerId);
                        if (partner instanceof ServerSubLevel partnerServer && !partnerServer.isRemoved()) {
                            queue.add(partnerServer);
                        }
                    }
                }
                try {
                    Iterable<SubLevel> deps = actor.sable$getConnectionDependencies();
                    if (deps != null) {
                        for (SubLevel dep : deps) {
                            if (dep instanceof ServerSubLevel depServer && !depServer.isRemoved()) {
                                UUID depId = depServer.getUniqueId();
                                if (depId != null && visitedIds.add(depId)) {
                                    queue.add(depServer);
                                }
                            }
                        }
                    }
                } catch (RuntimeException ignored) {
                    // 上游未加载对端偶发空依赖列表异常时只跳过该边，不影响已收集到的编组刹车读数
                }
            }
        }
        double clamped = Math.max(0.0D, Math.min(1.0D, maxBrake));
        for (UUID id : visitedIds) {
            dimCache.maxBrakeBySubLevel.put(id, clamped);
        }
        return clamped;
    }

    private ConsistBrakeStrength() {
    }
}
