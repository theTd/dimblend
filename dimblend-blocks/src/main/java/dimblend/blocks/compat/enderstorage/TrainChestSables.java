package dimblend.blocks.compat.enderstorage;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.block.BlockSubLevelAssemblyListener;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelObserver;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import dimblend.blocks.compat.enderstorage.CouplerGraph.Carriage;
import dimblend.blocks.compat.enderstorage.CouplerGraph.End;
import dimblend.blocks.mixin.TrainCouplerAccessor;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.fml.ModList;

/** Resolved only with Sable present. */
final class TrainChestSables {
    private TrainChestSables() {}

    static BlockTrainEnderChest block(BlockBehaviour.Properties properties) {
        return new MovableChest(properties);
    }

    private static final class MovableChest extends BlockTrainEnderChest implements BlockSubLevelAssemblyListener {
        MovableChest(Properties properties) {
            super(properties);
        }

        @Override
        public void afterMove(ServerLevel origin, ServerLevel destination, BlockState state, BlockPos from, BlockPos to) {
            TrainChestCoordinator.get(origin).remove(origin, from);
            if (destination.getBlockEntity(to) instanceof TrainEnderChestBlockEntity chest) {
                chest.track();
            }
        }
    }

    @Nullable
    static UUID carriage(ServerLevel level, BlockPos pos) {
        SubLevel subLevel = Sable.HELPER.getContaining(level, pos);
        return subLevel == null ? null : subLevel.getUniqueId();
    }

    static void observe(ServerLevel level, TrainChestCoordinator state, Map<ServerLevel, Object> observed) {
        SubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null || observed.put(level, container) == container) {
            return;
        }
        state.subLevelChanged(level, null, false);
        container.addObserver(new SubLevelObserver() {
            @Override
            public void onSubLevelAdded(SubLevel subLevel) {
                state.subLevelChanged(level, subLevel.getUniqueId(), false);
            }

            @Override
            public void onSubLevelRemoved(SubLevel subLevel, SubLevelRemovalReason reason) {
                state.subLevelChanged(level, subLevel.getUniqueId(), reason == SubLevelRemovalReason.REMOVED);
            }
        });
    }

    static Set<Carriage> forceLoaded(MinecraftServer server) {
        Set<Carriage> result = new HashSet<>();
        for (ServerLevel level : server.getAllLevels()) {
            var container = SubLevelContainer.getContainer(level);
            if (container != null) {
                String dimension = TrainChestCoordinator.dimension(level);
                for (var sub : container.collectForceLoadedSubLevels()) {
                    if (sub != null && !sub.isRemoved() && sub.getUniqueId() != null) {
                        result.add(new Carriage(dimension, sub.getUniqueId()));
                    }
                }
            }
        }
        return result;
    }

    static CouplerGraph snapshot(MinecraftServer server, Set<Carriage> forced, TrainChestRegistry registry) {
        Set<Carriage> loaded = new HashSet<>();
        Map<End, End> claims = new HashMap<>();
        boolean simurail = ModList.get().isLoaded("simurail");
        for (ServerLevel level : server.getAllLevels()) {
            SubLevelContainer container = SubLevelContainer.getContainer(level);
            if (container == null) {
                continue;
            }
            String dimension = TrainChestCoordinator.dimension(level);
            for (SubLevel sub : container.getAllSubLevels()) {
                if (sub.isRemoved() || sub.getUniqueId() == null || sub.getPlot() == null) {
                    continue;
                }
                var car = new Carriage(dimension, sub.getUniqueId());
                loaded.add(car);
                if (!simurail || !forced.contains(car)) {
                    continue;
                }
                for (var actor : sub.getPlot().getBlockEntityActors()) {
                    if (actor instanceof TrainCouplerAccessor link && actor instanceof BlockEntity be
                            && !be.isRemoved() && be.getLevel() == level && Sable.HELPER.getContaining(be) == sub) {
                        BlockPos partner = link.dimblendBlocks$getPartnerPos();
                        UUID other = link.dimblendBlocks$getPartnerId();
                        if (partner != null && other != null) {
                            claims.put(new End(car, be.getBlockPos().asLong()),
                                    new End(new Carriage(dimension, other), partner.asLong()));
                        }
                    }
                }
            }
        }
        Set<Carriage> active = new HashSet<>(forced);
        active.retainAll(loaded);
        CouplerGraph graph = new CouplerGraph(active, claims);
        registry.excludeUnforced(loaded, graph);
        return graph;
    }
}
