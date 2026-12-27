package dimblend.blocks.compat.enderstorage;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import org.jetbrains.annotations.Nullable;

import dimblend.blocks.compat.enderstorage.CouplerGraph.Carriage;
import dimblend.blocks.compat.enderstorage.TrainChestRegistry.Key;
import dimblend.blocks.compat.enderstorage.TrainChestRegistry.Member;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** The live map includes unavailable positions. Only proven participants enter the persistent index. */
public final class TrainChestCoordinator {
    private record Mount(Member member, BooleanSupplier onSource) {}

    private final TrainChestRegistry registry;
    private final Map<Key, TrainEnderChestBlockEntity> blocks = new HashMap<>();
    private final Map<Key, Mount> mounts = new HashMap<>();
    private final Map<String, Set<Mount>> mountsByFrequency = new HashMap<>();
    private final Map<ServerLevel, Object> observed = new HashMap<>();
    private Set<Carriage> forced = Set.of();
    private CouplerGraph graph;
    private boolean changed = true;

    TrainChestCoordinator(TrainChestRegistry registry) {
        this.registry = registry;
    }

    static TrainChestCoordinator get(ServerLevel level) {
        return TrainChestRegistry.get(level.getServer()).coordinator;
    }

    public static void couplersChanged(BlockEntity coupler) {
        if (coupler.getLevel() instanceof ServerLevel level) {
            topologyChanged(level);
        }
    }

    // Do not walk the graph inside a ticket or physics callback. The next access refreshes it.
    public static void topologyChanged(ServerLevel level) {
        MinecraftServer server = level.getServer();
        if (server.isSameThread()) {
            get(level).graph = null;
        } else {
            server.execute(() -> get(level).graph = null);
        }
    }

    static String dimension(ServerLevel level) {
        return level.dimension().location().toString();
    }

    static Key key(ServerLevel level, BlockPos pos) {
        return new Key(dimension(level), pos.asLong(), null);
    }

    @Nullable
    static UUID carriage(ServerLevel level, BlockPos pos) {
        return ModList.get().isLoaded("sable") ? TrainChestSables.carriage(level, pos) : null;
    }

    void track(ServerLevel level, TrainEnderChestBlockEntity chest) {
        Key key = key(level, chest.getBlockPos());
        blocks.put(key, chest);
        if (graph != null) {
            reconcile(key, chest);
        }
        changed = true;
    }

    private void reconcile(Key key, TrainEnderChestBlockEntity chest) {
        if (chest.getLevel() instanceof ServerLevel level && !chest.isRemoved()) {
            UUID id = carriage(level, chest.getBlockPos());
            registry.reconcile(new Member(key, chest.getFrequency().toString(), id), graph, true);
        }
    }

    void unload(ServerLevel level, TrainEnderChestBlockEntity chest) {
        blocks.remove(key(level, chest.getBlockPos()), chest);
    }

    void remove(ServerLevel level, BlockPos pos) {
        Key key = key(level, pos);
        blocks.remove(key);
        registry.remove(key);
        changed = true;
    }

    void mount(Member member, BooleanSupplier onSource) {
        Mount mount = new Mount(member, onSource);
        Mount old = mounts.put(member.key(), mount);
        if (old != null) {
            unindex(old);
        }
        mountsByFrequency.computeIfAbsent(member.frequency(), ignored -> new HashSet<>()).add(mount);
        changed = true;
    }

    private void unindex(Mount mount) {
        String frequency = mount.member().frequency();
        var entries = mountsByFrequency.get(frequency);
        entries.remove(mount);
        if (entries.isEmpty()) {
            mountsByFrequency.remove(frequency);
        }
    }

    void leave(Key key, BooleanSupplier binding, boolean destroyed) {
        Mount mount = mounts.get(key);
        if (mount != null && mount.onSource() == binding) {
            mounts.remove(key);
            unindex(mount);
            if (destroyed) {
                registry.remove(key);
            }
            changed = true;
        }
    }

    void subLevelChanged(ServerLevel level, @Nullable UUID id, boolean deleted) {
        graph = null;
        if (deleted && id != null) {
            registry.removeCarriage(dimension(level), id);
        }
    }

    private void refresh(MinecraftServer server, boolean tick) {
        if (tick || graph == null) {
            boolean sable = ModList.get().isLoaded("sable");
            Set<Carriage> current = sable ? TrainChestSables.forceLoaded(server) : Set.of();
            if (graph == null || !forced.equals(current)) {
                forced = current;
                graph = sable ? TrainChestSables.snapshot(server, forced, registry)
                        : new CouplerGraph(Set.of(), Map.of());
                blocks.forEach(this::reconcile);
                changed = true;
            }
        }
    }

    private void reconcileMounts(Iterable<Mount> entries) {
        for (Mount mount : entries) {
            registry.reconcile(mount.member(), graph, mount.onSource().getAsBoolean());
        }
    }

    TrainChestStatus status(ServerLevel level, Key key) {
        refresh(level.getServer(), false);
        // Motion is independent of coupling. Recheck only the mounts on this frequency
        // before a transfer, and every mount at tick end for unattended latch updates.
        Mount mount = mounts.get(key);
        Member member = mount == null ? registry.member(key) : mount.member();
        if (member == null) {
            return TrainChestStatus.UNAVAILABLE_POSITION;
        }
        var entries = mountsByFrequency.get(member.frequency());
        if (entries != null) {
            reconcileMounts(entries);
        }
        return TrainChestPolicy.status(registry, key, graph, mounts.keySet());
    }

    static void levelUnloaded(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level && level.getServer().overworld() != null) {
            TrainChestCoordinator state = get(level);
            state.observed.remove(level);
            state.blocks.values().removeIf(chest -> chest.getLevel() == level);
            state.mounts.values().removeIf(mount -> {
                if (!mount.member().key().dimension().equals(dimension(level))) {
                    return false;
                }
                state.unindex(mount);
                return true;
            });
            state.graph = null;
        }
    }

    static void tick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        TrainChestCoordinator state = TrainChestRegistry.get(server).coordinator;
        if (ModList.get().isLoaded("sable")) {
            for (ServerLevel level : server.getAllLevels()) {
                TrainChestSables.observe(level, state, state.observed);
            }
        }
        if (state.blocks.isEmpty() && state.mounts.isEmpty()) {
            state.graph = null;
            return;
        }
        if (server.getTickCount() % TrainChestPolicy.RECONCILE_TICKS == 0) {
            state.graph = null;
        }
        state.refresh(server, true);
        state.reconcileMounts(state.mounts.values());
        if (!state.changed && state.mounts.isEmpty()) {
            return;
        }
        state.changed = false;
        // Comparator and capability notifications can synchronously update neighbors and
        // invalidate the graph. Finish the read phase before sending any notifications.
        Map<TrainEnderChestBlockEntity, TrainChestStatus> updates = new HashMap<>();
        Map<String, TrainChestStatus> channels = new HashMap<>();
        state.blocks.forEach((key, chest) -> {
            Member member = state.registry.member(key);
            TrainChestStatus status = member == null ? TrainChestStatus.UNAVAILABLE_POSITION
                    : channels.computeIfAbsent(member.frequency(), ignored ->
                            TrainChestPolicy.status(state.registry, key, state.graph, state.mounts.keySet()));
            if (chest.needsStatusUpdate(status)) {
                updates.put(chest, status);
            }
        });
        updates.forEach(TrainEnderChestBlockEntity::syncStatus);
    }
}
