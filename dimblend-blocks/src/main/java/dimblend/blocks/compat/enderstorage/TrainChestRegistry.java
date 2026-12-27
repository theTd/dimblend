package dimblend.blocks.compat.enderstorage;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import dimblend.blocks.compat.enderstorage.CouplerGraph.Carriage;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** One index for all dimensions, matching EnderStorage's server-wide public frequencies. */
final class TrainChestRegistry extends SavedData {
    private static final Factory<TrainChestRegistry> FACTORY =
            new Factory<>(TrainChestRegistry::new, TrainChestRegistry::load, null);

    // Block: absolute plot/world pos. Mounted: entity UUID + contraption-local pos.
    record Key(String dimension, long position, @Nullable UUID entity) {
        boolean mounted() {
            return entity != null;
        }
    }

    record Member(Key key, String frequency, @Nullable UUID carriage) {
        Carriage car() {
            return new Carriage(key.dimension(), carriage);
        }
    }

    final TrainChestCoordinator coordinator = new TrainChestCoordinator(this);
    private final Map<Key, Member> byPosition = new HashMap<>();
    private final Map<String, Set<Member>> byFrequency = new HashMap<>();

    static TrainChestRegistry get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, "dimblend_train_chests");
    }

    Collection<Member> members(String frequency) {
        return byFrequency.getOrDefault(frequency, Set.of());
    }

    @Nullable
    Member member(Key key) {
        return byPosition.get(key);
    }

    // Only participating chests enter SavedData. A loaded, unforced plot is positive
    // evidence of ineligibility. An absent plot must retain its last known membership.
    void excludeUnforced(Set<Carriage> loaded, CouplerGraph graph) {
        byPosition.values().stream()
                .filter(m -> m.carriage() == null || loaded.contains(m.car()) && graph.component(m.car()) == null)
                .map(Member::key).toList().forEach(this::remove);
    }

    void reconcile(Member member, CouplerGraph graph, boolean onSource) {
        if (TrainChestPolicy.eligible(member, graph, onSource)) {
            put(member);
        } else {
            remove(member.key());
        }
    }

    void put(Member member) {
        if (member.equals(byPosition.get(member.key()))) {
            return;
        }
        remove(member.key());
        byPosition.put(member.key(), member);
        byFrequency.computeIfAbsent(member.frequency(), ignored -> new HashSet<>()).add(member);
        setDirty();
    }

    void remove(Key key) {
        Member old = byPosition.remove(key);
        if (old != null) {
            var members = byFrequency.get(old.frequency());
            members.remove(old);
            if (members.isEmpty()) {
                byFrequency.remove(old.frequency());
            }
            setDirty();
        }
    }

    void removeCarriage(String dimension, UUID id) {
        // Permanently deleted plots can no longer be the source of an eligible mount.
        byPosition.values().stream()
                .filter(m -> dimension.equals(m.key().dimension()) && id.equals(m.carriage()))
                .map(Member::key).toList().forEach(this::remove);
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag entries = new ListTag();
        for (Member member : byPosition.values()) {
            CompoundTag entry = new CompoundTag();
            Key key = member.key();
            entry.putString("Dimension", key.dimension());
            entry.putLong("Pos", key.position());
            if (key.mounted()) {
                entry.putUUID("Entity", key.entity());
            }
            if (member.carriage() != null) {
                entry.putUUID("Sable", member.carriage());
            }
            entry.putString("Frequency", member.frequency());
            entries.add(entry);
        }
        tag.put("Chests", entries);
        return tag;
    }

    static TrainChestRegistry load(CompoundTag tag, HolderLookup.Provider registries) {
        TrainChestRegistry result = new TrainChestRegistry();
        for (Tag element : tag.getList("Chests", Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) element;
            Key key = new Key(entry.getString("Dimension"), entry.getLong("Pos"),
                    entry.hasUUID("Entity") ? entry.getUUID("Entity") : null);
            result.put(new Member(key, entry.getString("Frequency"),
                    entry.hasUUID("Sable") ? entry.getUUID("Sable") : null));
        }
        result.setDirty(false);
        return result;
    }
}
