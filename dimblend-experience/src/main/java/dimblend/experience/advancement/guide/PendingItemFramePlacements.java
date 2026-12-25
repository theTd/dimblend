package dimblend.experience.advancement.guide;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.level.Level;

/**
 * 列车「实体不友好」：{@code RightClickBlock} 发生在 {@code HangingEntityItem#useOn} 之前，只登记
 * 「哪个玩家在这一 tick 拿着物品展示框点了哪个方块」；展示框真正落地时（{@code level.addFreshEntity}
 * → {@code EntityJoinLevelEvent}）才确认并授予，因此无效点击（贴错面/位置被占/放置被取消）不会误发卡，
 * {@code /summon} 或结构生成（{@code loadedFromDisk=true}）也不会误发卡。
 */
final class PendingItemFramePlacements {

    record Pending(UUID playerId, ResourceKey<Level> dimension, net.minecraft.core.BlockPos clickedPos,
                   net.minecraft.world.phys.Vec3 clickedWorldCenter, long tick) {
    }

    private final Map<UUID, Pending> byPlayer = new HashMap<>();

    void enqueue(UUID playerId, ResourceKey<Level> dimension, net.minecraft.core.BlockPos clickedPos,
                 net.minecraft.world.phys.Vec3 clickedWorldCenter, long tick) {
        prune(tick);
        byPlayer.put(playerId, new Pending(playerId, dimension, clickedPos, clickedWorldCenter, tick));
    }

    /** 找到与这次新加入世界的展示框匹配的登记并移除，返回其玩家 UUID；没有匹配返回 null。 */
    @Nullable
    UUID takeMatch(ServerLevel level, ItemFrame frame, net.minecraft.world.phys.Vec3 frameWorldPos, long tick) {
        if (byPlayer.isEmpty()) {
            return null;
        }
        prune(tick);
        ResourceLocation type = BuiltInRegistries.ENTITY_TYPE.getKey(frame.getType());
        String entityTypeId = type == null ? "" : type.toString();
        for (Iterator<Map.Entry<UUID, Pending>> it = byPlayer.entrySet().iterator(); it.hasNext(); ) {
            Pending pending = it.next().getValue();
            int ageTicks = (int) Math.min(Integer.MAX_VALUE, tick - pending.tick());
            double rawDistSq = frame.blockPosition().distSqr(pending.clickedPos());
            double worldDistSq = frameWorldPos.distanceToSqr(pending.clickedWorldCenter());
            double bestDistSq = Math.min(rawDistSq, worldDistSq);
            boolean confirmed = GuideTriggerRules.itemFramePlacementConfirmed(false, entityTypeId,
                    level.dimension().equals(pending.dimension()),
                    bestDistSq, ageTicks);
            if (confirmed) {
                it.remove();
                return pending.playerId();
            }
        }
        return null;
    }

    void clear(UUID playerId) {
        byPlayer.remove(playerId);
    }

    private void prune(long tick) {
        byPlayer.values().removeIf(pending ->
                tick - pending.tick() > GuideTriggerRules.ITEM_FRAME_PENDING_MAX_AGE_TICKS);
    }
}