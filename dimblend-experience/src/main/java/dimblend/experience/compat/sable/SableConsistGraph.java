package dimblend.experience.compat.sable;

import com.crystaelix.simurail.content.automatic_coupler.AutomaticCouplerBlockEntity;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dimblend.experience.mixin.compat.simurail.AutomaticCouplerPartnerAccessor;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.fml.ModList;

/**
 * Sable 联挂编组连通分量遍历（只访问已加载子世界，绝不触发区块或子世界加载）。
 * 同时支持 Sable 原生 {@code sable$getConnectionDependencies()} 与 SimuRail 自动车钩（惰性内部类门控）。
 */
public final class SableConsistGraph {

    private SableConsistGraph() {
    }

    /** 收集与 {@code start} 处于同一联挂编组内的所有活跃 {@link ServerSubLevel}（含自身）。 */
    public static List<ServerSubLevel> connectedSubLevels(ServerLevel level, @Nullable ServerSubLevel start) {
        List<ServerSubLevel> result = new ArrayList<>();
        if (level == null || start == null || start.isRemoved()) {
            return result;
        }
        SubLevelContainer container = SubLevelContainer.getContainer(level);
        boolean simurailLoaded = ModList.get().isLoaded("simurail");
        Set<UUID> visitedIds = new HashSet<>();
        ArrayDeque<ServerSubLevel> queue = new ArrayDeque<>();
        UUID startId = start.getUniqueId();
        if (startId != null) {
            visitedIds.add(startId);
        }
        queue.add(start);

        while (!queue.isEmpty()) {
            ServerSubLevel current = queue.poll();
            if (current == null || current.isRemoved() || current.getLevel() != level) {
                continue;
            }
            result.add(current);
            if (current.getPlot() == null) {
                continue;
            }
            for (var actor : current.getPlot().getBlockEntityActors()) {
                if (simurailLoaded && container != null) {
                    UUID partnerId = SimurailCouplerBridge.partnerSubLevelId(actor);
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
                    // 对端未加载或状态变化时跳过该边，不影响已收集节点
                }
            }
        }
        return result;
    }

    /** 返回与 {@code start} 同编组的所有子世界 UUID 集合。 */
    public static Set<UUID> connectedSubLevelIds(ServerLevel level, @Nullable ServerSubLevel start) {
        Set<UUID> ids = new HashSet<>();
        for (ServerSubLevel sub : connectedSubLevels(level, start)) {
            UUID id = sub.getUniqueId();
            if (id != null) {
                ids.add(id);
            }
        }
        return ids;
    }

    private static final class SimurailCouplerBridge {
        @Nullable
        private static UUID partnerSubLevelId(Object actor) {
            if (actor instanceof AutomaticCouplerBlockEntity coupler && !coupler.isRemoved()) {
                return ((AutomaticCouplerPartnerAccessor) (Object) coupler).dimblend$getPartnerSubLevelId();
            }
            return null;
        }
    }
}
