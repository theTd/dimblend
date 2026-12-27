package dimblend.blocks.compat.enderstorage;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Snapshot of live Sables. A directed claim is evidence only when the exact other end agrees. */
final class CouplerGraph {
    record Carriage(String dimension, UUID id) {}
    record End(Carriage carriage, long position) {}

    private final Map<Carriage, Carriage> components = new HashMap<>();

    CouplerGraph(Set<Carriage> loaded, Map<End, End> claims) {
        Map<Carriage, Set<Carriage>> edges = new HashMap<>();
        for (Carriage carriage : loaded) {
            edges.put(carriage, new HashSet<>());
        }
        claims.forEach((from, to) -> {
            Carriage a = from.carriage();
            Carriage b = to.carriage();
            if (loaded.contains(a) && loaded.contains(b) && a.dimension().equals(b.dimension())
                    && from.equals(claims.get(to))) {
                edges.get(a).add(b); // reciprocal claim supplies the reverse edge
            }
        });
        ArrayDeque<Carriage> queue = new ArrayDeque<>();
        for (Carriage root : loaded) {
            if (components.putIfAbsent(root, root) != null) {
                continue;
            }
            queue.add(root);
            while (!queue.isEmpty()) {
                for (Carriage next : edges.get(queue.remove())) {
                    if (components.putIfAbsent(next, root) == null) {
                        queue.add(next);
                    }
                }
            }
        }
    }

    Carriage component(Carriage carriage) {
        return components.get(carriage);
    }
}
