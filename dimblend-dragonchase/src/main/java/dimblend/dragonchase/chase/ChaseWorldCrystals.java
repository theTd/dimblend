package dimblend.dragonchase.chase;

import dimblend.DimBlendRegistries;
import dimblend.dragonchase.entity.ChaseDragon;
import dimblend.dragonchase.entity.ChaseDragons;
import dimblend.dragonchase.entity.ChaseFireball;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;

/** World-space crystal drops and their healing registration for this chase. */
public final class ChaseWorldCrystals {
    static final double LAUNCH_Y = 128.0D;
    private static final long DELAY_TICKS = 160L;

    static void tick(ServerLevel level, DragonChaseSavedData data, AABB nestBox) {
        Vec3 center = nestBox.getCenter();
        // CarAssembler builds the nest from DECK_Y=65. The live lower edge follows the actual deck.
        rollDrop(data, level.getGameTime(), center.x, nestBox.minY, center.z, level.random)
                .ifPresent(target -> ChaseFireball.spawnCrystalDrop(level, data.dragonId,
                        new Vec3(target.x, LAUNCH_Y, target.z), target));
    }

    static Optional<Vec3> rollDrop(DragonChaseSavedData data, long now, double nestX, double nestBaseY,
            double nestZ, RandomSource random) {
        if (data.phase != DragonChaseSavedData.Phase.ACTIVE || data.phaseBShowcaseStartTick < 0L
                || now - data.phaseBShowcaseStartTick < DELAY_TICKS) {
            return Optional.empty();
        }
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
        return Optional.of(new Vec3(nestX, nestBaseY + random.nextInt(9), targetZ));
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
        EndCrystal crystal = new EndCrystal(level, target.x, target.y, target.z);
        crystal.setShowBottom(false);
        if (level.addFreshEntity(crystal) && !crystal.isRemoved()) {
            DragonChaseSavedData data = DragonChaseSavedData.get(level);
            data.worldCrystalIds.add(crystal.getUUID());
            data.setDirty();
            refreshHealing(level, data);
        }
    }

    /** Beam targets need loaded entities. The count, like the carriage count, includes unloaded crystals. */
    static int addHealingCrystals(ServerLevel level, DragonChaseSavedData data, List<EndCrystal> loaded) {
        Iterator<UUID> ids = data.worldCrystalIds.iterator();
        while (ids.hasNext()) {
            Entity entity = level.getEntity(ids.next());
            if (entity instanceof EndCrystal crystal && !crystal.isRemoved()) {
                loaded.add(crystal);
            } else if (entity != null && (!(entity instanceof EndCrystal) || isPermanentlyRemoved(entity))) {
                ids.remove();
                data.setDirty();
            }
        }
        return data.worldCrystalIds.size();
    }

    static void onEntityLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel level && level.dimension().equals(DimBlendRegistries.ROTATING_LEVEL)
                && event.getEntity() instanceof EndCrystal crystal && isPermanentlyRemoved(crystal)) {
            DragonChaseSavedData data = DragonChaseSavedData.get(level);
            if (data.worldCrystalIds.remove(crystal.getUUID())) {
                data.setDirty();
                refreshHealing(level, data);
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

    private static boolean isPermanentlyRemoved(Entity entity) {
        // Chunk unloads have a saving removal reason. Tracking visibility changes can have none.
        return entity.getRemovalReason() != null && !entity.getRemovalReason().shouldSave();
    }

    private ChaseWorldCrystals() {
    }
}
