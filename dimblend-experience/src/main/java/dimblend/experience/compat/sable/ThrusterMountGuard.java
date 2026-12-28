package dimblend.experience.compat.sable;

import static dimblend.experience.compat.sable.ThrusterMountRules.*;

import dev.propulsionteam.propulsionsimulated.content.thruster.AbstractThrusterBlockEntity;
import dev.propulsionteam.propulsionsimulated.content.thruster.ion_thruster.IonThrusterBlockEntity;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.SubLevelHelper;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dimblend.api.SableBogeyCounts;
import dimblend.experience.mixin.compat.sable.ThrusterControllerAccessor;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Server thread only. Defer destruction until all CP tick overrides have returned. */
public final class ThrusterMountGuard {
    private static final int MAX_PENDING = 512;
    private static final int MAX_PER_TICK = 32;
    private static final Map<ServerLevel, ThrusterMountGuard> LEVELS = new IdentityHashMap<>();
    private static final LinkedHashMap<Target, BlockEntity> PENDING = new LinkedHashMap<>();
    private record Target(ServerLevel level, BlockPos pos) {}

    private final Window window = new Window();
    private final Map<BlockPos, Grace> failures = new HashMap<>();

    private ThrusterMountGuard() {}

    public static void register() {
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post event) -> flush());
        NeoForge.EVENT_BUS.addListener((LevelEvent.Unload event) -> {
            if (event.getLevel() instanceof ServerLevel level) {
                LEVELS.remove(level);
                PENDING.keySet().removeIf(target -> target.level == level);
            }
        });
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent event) -> {
            LEVELS.clear();
            PENDING.clear();
        });
    }

    private static boolean controlled(Block block) {
        return restricted(ACTIVE_BLOCK_SCOPE, block.builtInRegistryHolder().key().location());
    }

    public static boolean refusePlacement(ServerLevel level, BlockPos pos, Block block) {
        return controlled(block) && Sable.HELPER.getContaining(level, pos) instanceof ServerSubLevel body
                && (!SableBogeyCounts.isPlotReadyForBogeyCheck(body) || !guard(level).allows(level, body));
    }

    private static ThrusterMountGuard guard(ServerLevel level) {
        return LEVELS.computeIfAbsent(level, ignored -> new ThrusterMountGuard());
    }

    private static Set<UUID> snapshot(ServerLevel level) {
        var container = SubLevelContainer.getContainer(level);
        Set<UUID> loaded = new HashSet<>();
        if (container != null) {
            for (var body : container.collectForceLoadedSubLevels()) {
                loaded.add(body.getUniqueId());
            }
        }
        return loaded;
    }

    private static int bogeys(ServerSubLevel body) {
        return ThrusterMountRules.<SubLevel>count(ACTIVE_BOGEY_SCOPE, body,
                () -> SubLevelHelper.getConnectedChain(body), SubLevel::getUniqueId,
                (member, limit) -> member instanceof ServerSubLevel server && SableBogeyCounts.isPlotReadyForBogeyCheck(server)
                        ? SableBogeyCounts.countPhysicsBogeys(server, limit) : 0);
    }

    private boolean allows(ServerLevel level, ServerSubLevel body) {
        return window.allowed(level.getGameTime(), body.getUniqueId(), () -> snapshot(level), () -> bogeys(body));
    }

    public static void tick(ServerLevel level, BlockEntity block) {
        if (!BREAK_EXISTING_ON_TICK) {
            return;
        }
        BlockPos pos = block.getBlockPos();
        long now = level.getGameTime();
        if (Math.floorMod(now + pos.hashCode(), CHECK_INTERVAL) != 0) {
            return;
        }
        if (!(Sable.HELPER.getContaining(level, pos) instanceof ServerSubLevel body)
                || !controlled(block.getBlockState().getBlock()) || !SableBogeyCounts.isPlotReadyForBogeyCheck(body)) {
            if (LEVELS.containsKey(level)) {
                guard(level).clear(level, pos);
            }
            return;
        }
        var guard = guard(level);
        boolean valid = guard.allows(level, body);
        if (valid && !guard.failures.containsKey(pos)) {
            return;
        }
        var grace = guard.failures.computeIfAbsent(pos, ignored -> new Grace());
        boolean due = grace.due(block, now, valid);
        if (valid) {
            guard.clear(level, pos);
        } else if (due && PENDING.size() < MAX_PENDING) {
            PENDING.putIfAbsent(new Target(level, pos), block);
        } else if (!due) {
            PENDING.remove(new Target(level, pos));
        }
    }

    private void clear(ServerLevel level, BlockPos pos) {
        if (failures.remove(pos) != null) {
            PENDING.remove(new Target(level, pos));
        }
    }

    private static void flush() {
        LEVELS.forEach((level, guard) -> {
            long now = level.getGameTime();
            if (now % CHECK_INTERVAL == 0) {
                guard.failures.values().removeIf(grace -> grace.expired(now));
            }
        });
        int budget = MAX_PER_TICK;
        for (var it = PENDING.entrySet().iterator(); budget > 0 && it.hasNext();) {
            var entry = it.next();
            Target target = entry.getKey();
            var guard = LEVELS.get(target.level);
            var block = entry.getValue();
            var grace = guard.failures.get(target.pos);
            long now = target.level.getGameTime();
            if (grace == null || grace.expired(now) || block.isRemoved()) {
                it.remove();
                continue;
            }
            if (grace.waitingForTickets) {
                guard.window.closure(now, () -> snapshot(target.level));
                if (!guard.window.fresh(now)) {
                    continue;
                }
            }
            budget--;
            BreakCheck check = guard.recheck(target.level, target.pos, block);
            if (check == BreakCheck.WAIT_FOR_TICKETS) {
                grace.waitingForTickets = true;
            } else {
                it.remove();
                guard.failures.remove(target.pos);
                if (check == BreakCheck.BREAK) {
                    breakAndDrop(target.level, target.pos, block);
                }
            }
        }
    }

    private BreakCheck recheck(ServerLevel level, BlockPos pos, BlockEntity expected) {
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null || chunk.getBlockEntity(pos) != expected || !controlled(chunk.getBlockState(pos).getBlock())
                || !(Sable.HELPER.getContaining(level, pos) instanceof ServerSubLevel body)
                || !SableBogeyCounts.isPlotReadyForBogeyCheck(body)) {
            return BreakCheck.RECOVERED;
        }
        return window.confirm(level.getGameTime(), body.getUniqueId(), bogeys(body), () -> snapshot(level));
    }

    private static void breakAndDrop(ServerLevel level, BlockPos pos, BlockEntity expected) {
        if (expected instanceof ThrusterControllerAccessor cube) {
            BlockPos origin = cube.dimblend$controllerPos();
            if (origin == null) {
                origin = pos;
            }
            // CP's controller lookup and disassembly can read every cell, including across chunk edges.
            var originChunk = level.getChunkSource().getChunkNow(origin.getX() >> 4, origin.getZ() >> 4);
            if (originChunk == null) {
                return;
            }
            int width = originChunk.getBlockEntity(origin) instanceof AbstractThrusterBlockEntity controller
                    ? controller.width : 1;
            if (width < 1 || width > 3) {
                return;
            }
            for (int x = origin.getX() >> 4; x <= (origin.getX() + width - 1) >> 4; x++) {
                for (int z = origin.getZ() >> 4; z <= (origin.getZ() + width - 1) >> 4; z++) {
                    if (level.getChunkSource().getChunkNow(x, z) == null) {
                        return;
                    }
                }
            }
            // Regular and creative thrusters do this from onRemove. Ion has no such override.
            if (expected instanceof IonThrusterBlockEntity ion) {
                var controller = ion.getControllerBE();
                if (controller instanceof IonThrusterBlockEntity) {
                    controller.disassembleMulti();
                }
            }
        }
        level.destroyBlock(pos, true);
    }
}
