package dimblend.compat;

import dev.ryanhcode.sable.companion.SableCompanion;
import dimblend.DimBlendRegistries;
import dimblend.coop.CoopPlayerSpawning;
import dimblend.coop.MovingSpawn;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.entity.living.LivingFallEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

public final class AetherVoidRescue {
    private static final int COOLDOWN_TICKS = 20;
    private static final int IMMUNITY_TICKS = 200;
    private static final Map<UUID, Integer> LAST_ATTEMPT = new HashMap<>();
    private static final FallImmunity FALL_IMMUNITY = new FallImmunity();

    private AetherVoidRescue() {}

    public static void register(IEventBus bus) {
        bus.addListener(AetherVoidRescue::onServerTick);
        bus.addListener(EventPriority.HIGHEST, true, LivingFallEvent.class, AetherVoidRescue::onFall);
        bus.addListener((PlayerEvent.PlayerLoggedOutEvent event) -> clear(event.getEntity().getUUID()));
        bus.addListener((PlayerEvent.PlayerRespawnEvent event) -> clear(event.getEntity().getUUID()));
        bus.addListener((PlayerEvent.PlayerChangedDimensionEvent event) ->
                FALL_IMMUNITY.clear(event.getEntity().getUUID()));
        bus.addListener((ServerStoppingEvent event) -> {
            LAST_ATTEMPT.clear();
            FALL_IMMUNITY.clearAll();
        });
    }

    private static void onServerTick(ServerTickEvent.Post event) {
        int now = event.getServer().getTickCount();
        FALL_IMMUNITY.expire(now);
        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            ServerLevel level = player.serverLevel();
            UUID id = player.getUUID();
            if (!DimBlendRegistries.ROTATING_LEVEL.equals(level.dimension())
                    || !canAttempt(player.isAlive(), player.isCreative(), player.isSpectator(), player.onGround(),
                            LAST_ATTEMPT.get(id), now)) {
                continue;
            }
            Vec3 world = SableCompanion.INSTANCE.projectOutOfSubLevel(level, player.position());
            if (!AetherBand.isRescueZone(level, world)) {
                continue;
            }
            LAST_ATTEMPT.put(id, now);
            DimensionTransition bed = resolveBedOnly(player);
            if (bed != null && rescue(player.isPassenger(), player::stopRiding,
                    () -> player.changeDimension(bed) != null)) {
                CoopPlayerSpawning.resetMotion(player);
                // Cross-dimension travel posts PlayerChangedDimensionEvent synchronously.
                // Arm after it returns so our own travel cannot clear this rescue's immunity.
                FALL_IMMUNITY.arm(id, now);
            }
        }
    }

    static boolean canAttempt(boolean alive, boolean creative, boolean spectator, boolean onGround,
            @Nullable Integer lastAttempt, int now) {
        return alive && !creative && !spectator && !onGround
                && (lastAttempt == null || now - lastAttempt >= COOLDOWN_TICKS);
    }

    static boolean rescue(boolean passenger, Runnable dismount, BooleanSupplier teleport) {
        if (passenger) {
            dismount.run();
        }
        return teleport.getAsBoolean();
    }

    @Nullable
    private static DimensionTransition resolveBedOnly(ServerPlayer player) {
        if (ModList.get().isLoaded("sable") && MovingSpawn.hasTrackingPoint(player)) {
            var spawn = MovingSpawn.resolveBedOnly(player);
            return spawn == null ? null : safeBedTransition(spawn.transition(), spawn.worldBed());
        }

        ServerLevel target = player.server.getLevel(player.getRespawnDimension());
        BlockPos bed = player.getRespawnPosition();
        if (target == null || bed == null || !isBedRespawnBlock(player.isRespawnForced(),
                target.getBlockState(bed).getBlock(), BedBlock.canSetSpawn(target))) {
            return null;
        }
        DimensionTransition transition =
                player.findRespawnPositionAndUseSpawnBlock(true, DimensionTransition.DO_NOTHING);
        return safeBedTransition(transition, Vec3.atBottomCenterOf(bed));
    }

    @Nullable
    private static DimensionTransition safeBedTransition(DimensionTransition transition, Vec3 worldBed) {
        return usableBedLanding(transition.missingRespawnBlock(), worldBed, transition.pos(),
                pos -> AetherBand.isRescueZone(transition.newLevel(), pos)) ? transition : null;
    }

    static boolean isBedRespawnBlock(boolean forced, Block block, boolean bedsWork) {
        return !forced && bedsWork && block instanceof BedBlock;
    }

    static boolean usableBedLanding(boolean missing, Vec3 worldBed, Vec3 landing,
            Predicate<Vec3> inRescueZone) {
        return !missing && !inRescueZone.test(worldBed) && !inRescueZone.test(landing);
    }

    private static void onFall(LivingFallEvent event) {
        if (event.getEntity() instanceof ServerPlayer player
                && FALL_IMMUNITY.consume(player.getUUID(), player.server.getTickCount())) {
            event.setCanceled(true);
        }
    }

    private static void clear(UUID id) {
        LAST_ATTEMPT.remove(id);
        FALL_IMMUNITY.clear(id);
    }

    static final class FallImmunity {
        private final Map<UUID, Integer> rescueTicks = new HashMap<>();

        void arm(UUID id, int now) {
            rescueTicks.put(id, now);
        }

        boolean consume(UUID id, int now) {
            Integer rescueTick = rescueTicks.remove(id);
            return rescueTick != null && now - rescueTick < IMMUNITY_TICKS;
        }

        void expire(int now) {
            rescueTicks.values().removeIf(tick -> now - tick >= IMMUNITY_TICKS);
        }

        void clear(UUID id) {
            rescueTicks.remove(id);
        }

        void clearAll() {
            rescueTicks.clear();
        }
    }
}
