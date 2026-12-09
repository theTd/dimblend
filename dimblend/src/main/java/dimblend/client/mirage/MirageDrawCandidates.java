package dimblend.client.mirage;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.world.phys.AABB;

/** Draw-only selection. Readiness and feather bounds use the full display window. */
final class MirageDrawCandidates {
    private MirageDrawCandidates() {
    }

    static <T> List<T> collect(Iterable<T> columns, @Nullable MirageDisplayWindow window,
                               java.util.function.ToIntFunction<T> chunkZ,
                               Function<T, AABB> bounds, @Nullable Predicate<AABB> visible) {
        var candidates = new ArrayList<T>();
        for (T column : columns) {
            if (window != null && !window.contains(chunkZ.applyAsInt(column))) continue;
            AABB box = bounds.apply(column);
            if (box != null && (visible == null || visible.test(box))) candidates.add(column);
        }
        return candidates;
    }
}
