package dimblend.experience.fishing;

import dimblend.experience.Config;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.ItemFishedEvent;

/**
 * Server-side wiring for fishing abundance: block bites when the cross is full, record
 * +1 on every fish catch (even when the action-bar switch is off), and refresh the
 * player's action bar.
 */
public final class FishingAbundanceEvents {
    private FishingAbundanceEvents() {
    }

    public static void register() {
        NeoForge.EVENT_BUS.addListener(FishingAbundanceEvents::onItemFished);
    }

    /** Whether the {@code /dbx tune} fishing abundance switch is on (default true). */
    public static boolean enabled() {
        return Config.isLoaded() && Config.FISHING_ABUNDANCE_ENABLED.get();
    }

    public static boolean shouldBlockBite(ServerLevel level, ChunkPos center) {
        if (isInSablePlot(level, center)) {
            return false;
        }
        return crossSum(level, center) >= FishingAbundanceRules.MAX_CROSS_SUM;
    }

    /** Called on the server when a hook transitions FLYING -> BOBBING. */
    public static void notifyLanded(ServerLevel level, ChunkPos landed, ServerPlayer player) {
        if (!enabled() || player == null || isInSablePlot(level, landed)) {
            return;
        }
        sendAbundance(player, level, landed);
    }

    public static void sendAbundance(ServerPlayer player, ServerLevel level, ChunkPos center) {
        int percent = FishingAbundanceRules.abundancePercent(crossSum(level, center));
        player.displayClientMessage(
                Component.translatable("message.dimblend_experience.fishing_abundance", percent), true);
    }

    public static int crossSum(ServerLevel level, ChunkPos center) {
        int x = center.x;
        int z = center.z;
        return chunkAbundance(level, x, z)
                + chunkAbundance(level, x, z - 1)
                + chunkAbundance(level, x, z + 1)
                + chunkAbundance(level, x + 1, z)
                + chunkAbundance(level, x - 1, z);
    }

    public static int chunkAbundance(ServerLevel level, int chunkX, int chunkZ) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
        if (chunk == null) {
            return 0;
        }
        return normalizedValue(chunk);
    }

    private static int normalizedValue(LevelChunk chunk) {
        Integer stored = chunk.getData(FishingAbundanceAttachments.ABUNDANCE.get());
        if (stored == null) {
            return 0;
        }
        return Math.clamp(stored, 0, FishingAbundanceRules.MAX_CHUNK_ABUNDANCE);
    }

    private static void writeIncrement(ServerLevel level, ChunkPos center, FishingAbundanceRules.IncrementTarget target) {
        if (target == FishingAbundanceRules.IncrementTarget.NONE) {
            return;
        }
        int chunkX = center.x + target.chunkXOffset();
        int chunkZ = center.z + target.chunkZOffset();
        LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
        if (chunk == null) {
            return;
        }
        int current = normalizedValue(chunk);
        int next = Math.min(FishingAbundanceRules.MAX_CHUNK_ABUNDANCE, current + 1);
        if (next != current) {
            chunk.setData(FishingAbundanceAttachments.ABUNDANCE.get(), next);
        }
    }

    /**
     * Abundance used only when choosing the {@code +1} increment target: unloaded chunks count as full so
     * the spill-over never picks a chunk whose write would no-op. {@link #crossSum} keeps counting unloaded
     * chunks as {@code 0} for the displayed percentage and the bite-block threshold.
     */
    private static int incrementAbundance(ServerLevel level, int chunkX, int chunkZ) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
        if (chunk == null) {
            return FishingAbundanceRules.incrementAbundanceFor(false, 0);
        }
        return FishingAbundanceRules.incrementAbundanceFor(true, normalizedValue(chunk));
    }

    private static void recordCatch(ServerLevel level, ChunkPos landed, FishingHook hook) {
        int center = chunkAbundance(level, landed.x, landed.z);
        int north = incrementAbundance(level, landed.x, landed.z - 1);
        int south = incrementAbundance(level, landed.x, landed.z + 1);
        int east = incrementAbundance(level, landed.x + 1, landed.z);
        int west = incrementAbundance(level, landed.x - 1, landed.z);
        FishingAbundanceRules.IncrementTarget target = FishingAbundanceRules.pickIncrementTarget(
                center, north, south, east, west, bound -> hook.getRandom().nextInt(bound));
        writeIncrement(level, landed, target);
        if (enabled() && hook.getPlayerOwner() instanceof ServerPlayer player) {
            sendAbundance(player, level, landed);
        }
    }

    private static void onItemFished(ItemFishedEvent event) {
        if (event.isCanceled()) {
            return;
        }
        FishingHook hook = event.getHookEntity();
        if (hook == null || !(hook.level() instanceof ServerLevel level)) {
            return;
        }
        ChunkPos landed = landedChunk(hook);
        if (isInSablePlot(level, landed)) {
            return;
        }
        boolean fish = false;
        for (ItemStack stack : event.getDrops()) {
            if (FishingAbundanceRules.isFishDrop(stack)) {
                fish = true;
                break;
            }
        }
        if (!fish) {
            return;
        }
        recordCatch(level, landed, hook);
    }

    private static ChunkPos landedChunk(FishingHook hook) {
        if (hook instanceof FishingHookAbundanceAccess access) {
            ChunkPos landed = access.dimblend$getLandedChunk();
            if (landed != null) {
                return landed;
            }
        }
        return new ChunkPos(hook.blockPosition());
    }

    public static boolean isInSablePlot(ServerLevel level, ChunkPos pos) {
        return ModList.get().isLoaded("sable") && SablePlots.isInPlotGrid(level, pos.x, pos.z);
    }

    /** Kept behind the ModList guard so SableCompanion is never resolved when Sable is absent. */
    private static final class SablePlots {
        private static boolean isInPlotGrid(ServerLevel level, int chunkX, int chunkZ) {
            return dev.ryanhcode.sable.companion.SableCompanion.INSTANCE.isInPlotGrid(level, chunkX, chunkZ);
        }
    }
}
