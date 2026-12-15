package dimblend.dragonchase.chase;

import dimblend.DimBlendRegistries;
import dimblend.dragonchase.entity.ChaseDragon;
import dimblend.dragonchase.entity.ChaseDragons;
import dimblend.dragonchase.entity.ChaseFireball;
import dimblend.dragonchase.entity.WorldCrystalPillars;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** World-space crystal drops and their healing registration for this chase. */
public final class ChaseWorldCrystals {
    /** Tags every crystal spawned by a descending fireball so its lifetime is never persisted. */
    public static final String WORLD_CRYSTAL_TAG = "dimblend_dragonchase.world_crystal";
    /** B7: the whole descending fireball + landing crystal event is shifted by (+16, +8, 0). */
    static final double OFFSET_X = 16.0D;
    static final double OFFSET_Y = 8.0D;
    static final double LAUNCH_Y = 128.0D + OFFSET_Y;
    /** B8d: at most this many alive world crystals, in-flight drops included. */
    static final int MAX_WORLD_CRYSTALS = 4;
    /** B8b: a world crystal explodes and vanishes eight seconds after landing. */
    static final long CRYSTAL_LIFETIME_TICKS = 160L;
    private static final long DELAY_TICKS = 160L;

    static void tick(ServerLevel level, DragonChaseSavedData data, AABB nestBox) {
        tick(level, data, nestBox, level.getGameTime());
    }

    /** Package-private clock overload so tests can drive the Phase B delay deterministically. */
    static void tick(ServerLevel level, DragonChaseSavedData data, AABB nestBox, long now) {
        if (!canLaunchDrop(activeCrystalCount(level, data), inFlightCrystalDrops(level, data))) {
            return;
        }
        Vec3 center = nestBox.getCenter();
        // CarAssembler builds the nest from DECK_Y=65. The live lower edge follows the actual deck.
        rollDrop(data, now, center.x, nestBox.minY, center.z, level.random)
                .ifPresent(target -> ChaseFireball.spawnCrystalDrop(level, data.dragonId,
                        new Vec3(target.x, LAUNCH_Y, target.z), target));
    }

    static Optional<Vec3> rollDrop(DragonChaseSavedData data, long now, double nestX, double nestBaseY,
            double nestZ, RandomSource random) {
        if (data.phase != DragonChaseSavedData.Phase.ACTIVE || data.phaseBShowcaseStartTick < 0L
                || now - data.phaseBShowcaseStartTick < DELAY_TICKS) {
            return Optional.empty();
        }
        // B7: the chunk gate stays on the unshifted nest so drop cadence is unchanged by the offset.
        long chunk = ChunkPos.asLong(SectionPos.blockToSectionCoord(Mth.floor(nestX)),
                SectionPos.blockToSectionCoord(Mth.floor(nestZ)));
        Long previous = data.lastNestChunk;
        if (previous != null && previous == chunk) {
            return Optional.empty();
        }
        data.lastNestChunk = chunk;
        data.setDirty();
        if (previous == null || random.nextFloat() >= 0.10F) {
            return Optional.empty();
        }
        double targetZ = nestZ + (random.nextBoolean() ? 11.0D : -11.0D);
        return Optional.of(new Vec3(nestX + OFFSET_X, nestBaseY + OFFSET_Y + random.nextInt(9), targetZ));
    }

    /** Pure cap rule: four alive crystals (or in-flight drops) stop a new descending fireball. */
    static boolean canLaunchDrop(int activeCrystals, int inFlightDrops) {
        return activeCrystals < MAX_WORLD_CRYSTALS
                && activeCrystals + inFlightDrops < MAX_WORLD_CRYSTALS;
    }

    /** Drop projectiles are scoped to the dragon that was active at launch. */
    public static boolean isCurrentChase(ServerLevel level, UUID dragonId) {
        if (dragonId == null || !level.dimension().equals(DimBlendRegistries.ROTATING_LEVEL)) {
            return false;
        }
        DragonChaseSavedData data = DragonChaseSavedData.get(level);
        return data.phase == DragonChaseSavedData.Phase.ACTIVE && dragonId.equals(data.dragonId);
    }

    public static void land(ServerLevel level, UUID dragonId, Vec3 target) {
        if (!isCurrentChase(level, dragonId)) {
            return;
        }
        DragonChaseSavedData data = DragonChaseSavedData.get(level);
        if (activeCrystalCount(level, data) >= MAX_WORLD_CRYSTALS) {
            return;
        }
        EndCrystal crystal = new EndCrystal(level, target.x, target.y, target.z);
        crystal.setShowBottom(false);
        crystal.addTag(WORLD_CRYSTAL_TAG);
        UUID id = crystal.getUUID();
        // Record before addFreshEntity so the join listener recognises this as the live crystal.
        data.worldCrystalIds.add(id);
        data.worldCrystalSpawnTicks.put(id, level.getGameTime());
        if (!level.addFreshEntity(crystal) || crystal.isRemoved()) {
            data.worldCrystalIds.remove(id);
            data.worldCrystalSpawnTicks.remove(id);
            if (!crystal.isRemoved()) {
                crystal.discard();
            }
            return;
        }
        data.setDirty();
        refreshHealing(level, data);
        syncPillars(level, data);
    }

    /** Tracks a crystal-drop fireball so the map cap counts in-flight drops. */
    public static void onCrystalDropSpawned(ServerLevel level, ChaseFireball fireball) {
        if (level.dimension().equals(DimBlendRegistries.ROTATING_LEVEL)) {
            registerCrystalDrop(DragonChaseSavedData.get(level), fireball);
        }
    }

    /**
     * Tracks a crystal-drop fireball that actually entered {@code level}: a fresh drop whose
     * {@code addFreshEntity} returned true, or a fireball restored from chunk data. Must not be
     * called from {@code EntityJoinLevelEvent}: NeoForge posts that event before insertion, and
     * a canceled join leaves a non-removed fireball that never reaches the level. NeoForge also
     * invokes {@code onAddedToLevel()} for a canceled disk chunk load before insertion, so verify
     * the entity is present in this level's entity storage; a hidden-section load registers on
     * its first tick.
     */
    public static void onCrystalDropLoaded(ServerLevel level, ChaseFireball fireball) {
        if (!level.dimension().equals(DimBlendRegistries.ROTATING_LEVEL)
                || level.getEntity(fireball.getUUID()) != fireball
                || !isCurrentChase(level, fireball.crystalChaseId())) {
            return;
        }
        registerCrystalDrop(DragonChaseSavedData.get(level), fireball);
    }

    private static void registerCrystalDrop(DragonChaseSavedData data, ChaseFireball fireball) {
        if (data.crystalDropFireballs.put(fireball.getUUID(), fireball) != fireball) {
            data.setDirty();
        }
    }

    public static void onCrystalDropRemoved(ServerLevel level, UUID fireballId) {
        if (level.dimension().equals(DimBlendRegistries.ROTATING_LEVEL)) {
            DragonChaseSavedData.get(level).crystalDropFireballs.remove(fireballId);
        }
    }

    /** Beam targets need loaded entities. Only loaded, alive world crystals heal or count. */
    static int addHealingCrystals(ServerLevel level, DragonChaseSavedData data, List<EndCrystal> loaded) {
        Iterator<UUID> ids = data.worldCrystalIds.iterator();
        int count = 0;
        boolean changed = false;
        while (ids.hasNext()) {
            UUID id = ids.next();
            Entity entity = level.getEntity(id);
            if (entity instanceof EndCrystal crystal && !crystal.isRemoved()) {
                loaded.add(crystal);
                count++;
            } else {
                ids.remove();
                data.worldCrystalSpawnTicks.remove(id);
                changed = true;
            }
        }
        if (changed) {
            data.setDirty();
            syncPillars(level, data);
        }
        return count;
    }

    /** Runs every server tick on the rotating level, regardless of the chase phase. */
    static void tickLifetimes(ServerLevel level) {
        if (!level.dimension().equals(DimBlendRegistries.ROTATING_LEVEL)) {
            return;
        }
        DragonChaseSavedData data = DragonChaseSavedData.get(level);
        discardPending(data);
        pruneCrystalDrops(level, data);
        purgeLegacy(level, data);
        if (data.worldCrystalSpawnTicks.isEmpty()) {
            return;
        }
        long now = level.getGameTime();
        List<EndCrystal> expired = new ArrayList<>();
        boolean expiredAny = false;
        Iterator<Map.Entry<UUID, Long>> entries = data.worldCrystalSpawnTicks.entrySet().iterator();
        while (entries.hasNext()) {
            Map.Entry<UUID, Long> entry = entries.next();
            if (now - entry.getValue() < CRYSTAL_LIFETIME_TICKS) {
                continue;
            }
            UUID id = entry.getKey();
            entries.remove();
            data.worldCrystalIds.remove(id);
            expiredAny = true;
            Entity entity = level.getEntity(id);
            if (entity instanceof EndCrystal crystal && !crystal.isRemoved()) {
                expired.add(crystal);
            }
        }
        if (!expiredAny) {
            return;
        }
        data.setDirty();
        for (EndCrystal crystal : expired) {
            double x = crystal.getX();
            double y = crystal.getY();
            double z = crystal.getZ();
            // Discard first so hurt/explosion can never re-enter the crystal or double-trigger.
            crystal.discard();
            level.explode(crystal, level.damageSources().explosion(crystal, null), null,
                    x, y, z, 6.0F, false, Level.ExplosionInteraction.NONE);
        }
        refreshHealing(level, data);
        syncPillars(level, data);
    }

    /** Discards crystals whose leave arrived inside engine section iteration, on the next tick. */
    private static void discardPending(DragonChaseSavedData data) {
        if (data.pendingWorldCrystalDiscards.isEmpty()) {
            return;
        }
        List<EndCrystal> pending = List.copyOf(data.pendingWorldCrystalDiscards);
        data.pendingWorldCrystalDiscards.clear();
        for (EndCrystal crystal : pending) {
            if (!crystal.isRemoved()) {
                crystal.discard();
            }
        }
    }

    /** Purges loaded 0.1.0 untagged crystals whose ids were carried over from the old save. */
    private static void purgeLegacy(ServerLevel level, DragonChaseSavedData data) {
        if (data.legacyWorldCrystalIds.isEmpty()) {
            return;
        }
        boolean changed = false;
        Iterator<UUID> iterator = data.legacyWorldCrystalIds.iterator();
        while (iterator.hasNext()) {
            Entity entity = level.getEntity(iterator.next());
            if (entity instanceof EndCrystal crystal) {
                if (!crystal.isRemoved()) {
                    crystal.discard();
                }
                iterator.remove();
                changed = true;
            }
        }
        if (changed) {
            data.setDirty();
        }
    }

    /**
     * Crystal leaves are permanent; a fireball leave only frees its cap slot when actually
     * removed (visibility loss keeps the same instance loaded and counted).
     */
    static void onEntityLeave(EntityLeaveLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)
                || !level.dimension().equals(DimBlendRegistries.ROTATING_LEVEL)) {
            return;
        }
        if (event.getEntity() instanceof ChaseFireball fireball) {
            // TRACKED -> HIDDEN fires leave with a null removal reason; the section manager keeps
            // the instance alive and resumes tracking it without another join event, so it must
            // keep its cap slot. Only an actually removed/unloaded fireball leaves the set.
            if (fireball.isRemoved()) {
                DragonChaseSavedData.get(level).crystalDropFireballs.remove(fireball.getUUID());
            }
            return;
        }
        if (!(event.getEntity() instanceof EndCrystal crystal)) {
            return;
        }
        DragonChaseSavedData data = DragonChaseSavedData.get(level);
        UUID id = crystal.getUUID();
        boolean tracked = data.worldCrystalIds.remove(id);
        if (data.worldCrystalSpawnTicks.remove(id) != null) {
            tracked = true;
        }
        boolean tagged = crystal.getTags().contains(WORLD_CRYSTAL_TAG);
        if (!tracked && !tagged) {
            return;
        }
        data.setDirty();
        if (!crystal.isRemoved() && !data.pendingWorldCrystalDiscards.contains(crystal)) {
            // EntityLeaveLevelEvent fires synchronously while the engine iterates an entity
            // section (chunk unload). Mutating the section here would throw CME; defer to tick.
            data.pendingWorldCrystalDiscards.add(crystal);
        }
        refreshHealing(level, data);
        syncPillars(level, data);
    }

    /**
     * Rejects unsupported crystals on join. Crystals need a live spawn tick in
     * worldCrystalSpawnTicks; 0.1.0 untagged crystals are purged by persisted id. Crystal-drop
     * fireballs only register after insertion ({@link #onCrystalDropLoaded}), never on this
     * pre-insertion event.
     */
    static void onEntityJoin(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)
                || !level.dimension().equals(DimBlendRegistries.ROTATING_LEVEL)) {
            return;
        }
        if (!(event.getEntity() instanceof EndCrystal crystal)) {
            return;
        }
        DragonChaseSavedData data = DragonChaseSavedData.get(level);
        UUID id = crystal.getUUID();
        if (data.legacyWorldCrystalIds.remove(id)) {
            data.setDirty();
            event.setCanceled(true);
            crystal.discard();
            return;
        }
        if (!crystal.getTags().contains(WORLD_CRYSTAL_TAG)) {
            return;
        }
        if (!data.worldCrystalSpawnTicks.containsKey(id)) {
            event.setCanceled(true);
            crystal.discard();
        }
    }

    /** Forgets all in-memory tracking on level unload. */
    static void clear(ServerLevel level) {
        DragonChaseSavedData data = DragonChaseSavedData.get(level);
        data.worldCrystalIds.clear();
        data.worldCrystalSpawnTicks.clear();
        data.crystalDropFireballs.clear();
        data.pendingWorldCrystalDiscards.clear();
    }

    /** Broadcasts the current loaded world-crystal entity ids to everyone in the dimension. */
    static void syncPillars(ServerLevel level, DragonChaseSavedData data) {
        PacketDistributor.sendToPlayersInDimension(level,
                new WorldCrystalPillars(level.dimension().location(), pillarIds(level, data)));
    }

    /** Sends one arriving player the current pillar list (empty outside the rotating level). */
    static void syncPillarsTo(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        int[] ids = level.dimension().equals(DimBlendRegistries.ROTATING_LEVEL)
                ? pillarIds(level, DragonChaseSavedData.get(level))
                : new int[0];
        PacketDistributor.sendToPlayer(player,
                new WorldCrystalPillars(level.dimension().location(), ids));
    }

    /** Pillars follow the timed crystal set, so combat-end healing clearance never hides them. */
    static int[] pillarIds(ServerLevel level, DragonChaseSavedData data) {
        int[] ids = new int[data.worldCrystalSpawnTicks.size()];
        int count = 0;
        for (UUID id : data.worldCrystalSpawnTicks.keySet()) {
            Entity entity = level.getEntity(id);
            if (entity instanceof EndCrystal crystal && !crystal.isRemoved()) {
                ids[count++] = crystal.getId();
            }
        }
        return count == ids.length ? ids : Arrays.copyOf(ids, count);
    }

    static int activeCrystalCount(ServerLevel level, DragonChaseSavedData data) {
        int count = 0;
        for (UUID id : data.worldCrystalIds) {
            Entity entity = level.getEntity(id);
            if (entity instanceof EndCrystal crystal && !crystal.isRemoved()) {
                count++;
            }
        }
        return count;
    }

    private static int inFlightCrystalDrops(ServerLevel level, DragonChaseSavedData data) {
        pruneCrystalDrops(level, data);
        return data.crystalDropFireballs.size();
    }

    /**
     * Drops dead entries from the in-flight set. {@code level.getEntity(id)} is null both while
     * the fireball's section is HIDDEN and after chunk unload, so the stored instance decides:
     * a live hidden drop stays counted; a removed/unloaded one (including UNLOADED_TO_CHUNK from
     * HIDDEN, which fires no leave event) loses its cap slot.
     */
    private static void pruneCrystalDrops(ServerLevel level, DragonChaseSavedData data) {
        Iterator<Map.Entry<UUID, ChaseFireball>> drops = data.crystalDropFireballs.entrySet().iterator();
        while (drops.hasNext()) {
            Map.Entry<UUID, ChaseFireball> drop = drops.next();
            Entity entity = level.getEntity(drop.getKey());
            if (entity == null) {
                ChaseFireball tracked = drop.getValue();
                if (tracked == null || tracked.isRemoved()) {
                    drops.remove();
                }
            } else if (!(entity instanceof ChaseFireball fireball) || fireball.isRemoved()) {
                drops.remove();
            } else if (drop.getValue() != fireball) {
                drop.setValue(fireball);
            }
        }
    }

    private static void refreshHealing(ServerLevel level, DragonChaseSavedData data) {
        // Entity ticks precede the director's Post tick. Refresh on changes so the cached count
        // cannot heal once more when a crystal breaks just before the dragon's healing tick.
        if (data.dragonId != null && ChaseDragons.find(level, data.dragonId) instanceof ChaseDragon dragon
                && dragon.isAliveAndLoaded() && !dragon.isEncounterPaused()) {
            ChaseDirector.syncHealingCrystals(level, data, dragon);
        }
    }

    private ChaseWorldCrystals() {
    }
}
