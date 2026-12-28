package dimblend.experience.compat.simulated;

import dev.ryanhcode.sable.api.physics.force.ForceGroup;
import dev.ryanhcode.sable.api.physics.force.ForceGroups;
import dev.ryanhcode.sable.api.physics.force.QueuedForceGroup.PointForce;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.resources.ResourceLocation;

/**
 * 结构图解的力分类口径：「漂浮力」与「气球浮力」合并显示为「浮力」（沿用 {@code sable:levitation}），
 * 不再列出「磁力」。
 *
 * <p>只影响客户端显示：{@code sable:force_groups} 的注册项、磁铁物理与存档里的旧 id 都保持原样。</p>
 */
public final class DiagramForceDisplayRules {

    public static final ResourceLocation LEVITATION = ResourceLocation.fromNamespaceAndPath("sable", "levitation");
    public static final ResourceLocation BALLOON_LIFT = ResourceLocation.fromNamespaceAndPath("sable", "balloon_lift");
    public static final ResourceLocation MAGNETIC_FORCE =
            ResourceLocation.fromNamespaceAndPath("sable", "magnetic_force");

    /** 不再单独占一行的分组。 */
    public static final Set<ResourceLocation> HIDDEN_GROUPS = Set.of(BALLOON_LIFT, MAGNETIC_FORCE);

    private DiagramForceDisplayRules() {
    }

    /** 返回按显示口径重组的新表，不修改传入的表及其列表。 */
    public static Map<ForceGroup, List<PointForce>> mergeForceData(Map<ForceGroup, List<PointForce>> forces) {
        return mergeForceData(forces, ForceGroups.REGISTRY::getKey, () -> ForceGroups.REGISTRY.get(LEVITATION));
    }

    /** 与注册表无关的合并本体；{@code levitation} 只在确有浮力数据时求值。 */
    static <G, P> Map<G, List<P>> mergeForceData(Map<G, List<P>> forces, Function<G, ResourceLocation> idOf,
            Supplier<G> levitation) {
        Map<G, List<P>> merged = new LinkedHashMap<>();
        List<P> buoyancy = new ArrayList<>();
        forces.forEach((group, points) -> {
            ResourceLocation id = idOf.apply(group);
            if (LEVITATION.equals(id)) {
                // 与表的遍历顺序无关：漂浮力的点始终排在气球浮力之前。
                buoyancy.addAll(0, points);
            } else if (BALLOON_LIFT.equals(id)) {
                buoyancy.addAll(points);
            } else if (!isHidden(id) && !points.isEmpty()) {
                merged.put(group, points);
            }
        });
        if (!buoyancy.isEmpty()) {
            merged.put(levitation.get(), buoyancy);
        }
        return merged;
    }

    /** 旧图解只勾了「气球浮力」时改勾「浮力」；去掉隐藏分组与重复项，其余保持原顺序。返回可变的新列表。 */
    public static List<ResourceLocation> normalizeEnabledGroups(Collection<ResourceLocation> enabled) {
        Set<ResourceLocation> normalized = new LinkedHashSet<>();
        for (ResourceLocation id : enabled) {
            if (BALLOON_LIFT.equals(id)) {
                normalized.add(LEVITATION);
            } else if (!isHidden(id)) {
                normalized.add(id);
            }
        }
        return new ArrayList<>(normalized);
    }

    /** 开关列表用的分组序列；在行号递增之前跳过隐藏分组，行距因此保持连续。 */
    public static Iterator<ForceGroup> visibleGroups(Iterator<ForceGroup> groups) {
        return visibleGroups(groups, ForceGroups.REGISTRY::getKey);
    }

    static <G> Iterator<G> visibleGroups(Iterator<G> groups, Function<G, ResourceLocation> idOf) {
        List<G> visible = new ArrayList<>();
        groups.forEachRemaining(group -> {
            if (!isHidden(idOf.apply(group))) {
                visible.add(group);
            }
        });
        return visible.iterator();
    }

    private static boolean isHidden(ResourceLocation id) {
        return id != null && HIDDEN_GROUPS.contains(id);
    }
}
