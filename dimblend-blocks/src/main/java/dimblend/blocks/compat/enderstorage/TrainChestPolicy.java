package dimblend.blocks.compat.enderstorage;

import java.util.Set;
import java.util.UUID;

import dimblend.blocks.compat.enderstorage.CouplerGraph.Carriage;
import dimblend.blocks.compat.enderstorage.TrainChestRegistry.Key;
import dimblend.blocks.compat.enderstorage.TrainChestRegistry.Member;

/** Position eligibility is independent of whether a participating frequency is split. */
final class TrainChestPolicy {
    static final int RECONCILE_TICKS = 100;

    static boolean sameCarriage(UUID source, UUID current) {
        return source != null && source.equals(current);
    }

    static boolean eligible(Member member, CouplerGraph graph, boolean onSource) {
        return member.carriage() != null && graph.component(member.car()) != null
                && (!member.key().mounted() || onSource);
    }

    static TrainChestStatus status(TrainChestRegistry registry, Key key, CouplerGraph graph, Set<Key> liveMounts) {
        Member here = registry.member(key);
        if (here == null || graph.component(here.car()) == null) {
            return TrainChestStatus.UNAVAILABLE_POSITION;
        }
        Carriage train = graph.component(here.car());
        for (Member member : registry.members(here.frequency())) {
            // A previously eligible, now unloaded member has no provable component.
            if (!train.equals(graph.component(member.car()))
                    || member.key().mounted() && !liveMounts.contains(member.key())) {
                return TrainChestStatus.CHANNEL_SPLIT;
            }
        }
        return TrainChestStatus.NORMAL;
    }

    private TrainChestPolicy() {}
}
