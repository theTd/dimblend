package dimblend.experience.compat.deeperdarker;

import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 批次 1229 N10（含玩家决策页追加的高亮同步）：
 * 每个维度持久化记录“已被幽匿传讯器绑定的方块”：
 * <ul>
 *   <li>所有被绑定方块都会同步到客户端，供玩家走近时渲染深蓝绿色（幽匿色）高亮边框；</li>
 *   <li>其中标记为储藏类的方块同时屏蔽自动物流（含双箱联动），解绑、改绑或拆放后自动解除。</li>
 * </ul>
 */
public final class SculkTransmitterBoundStorageData extends SavedData {

    private static final String DATA_NAME = "dimblend_sculk_transmitter_bound_storage";
    private static final String KEY_ENTRIES = "Entries";
    private static final String KEY_POS = "Pos";
    private static final String KEY_COUNT = "Count";
    private static final String KEY_STORAGE = "Storage";

    private static boolean eventsRegistered;
    /** 按 ServerLevel 缓存 SavedData 实例，避免全局 BlockCapability 查询每刻反复走 DataStorage 查表。 */
    private static final Map<ServerLevel, SculkTransmitterBoundStorageData> LEVEL_CACHE = new ConcurrentHashMap<>();

    private final Long2IntOpenHashMap boundCounts = new Long2IntOpenHashMap();
    private final LongOpenHashSet storagePositions = new LongOpenHashSet();

    public SculkTransmitterBoundStorageData() {
        this.boundCounts.defaultReturnValue(0);
    }

    public static void registerEvents() {
        if (eventsRegistered) {
            return;
        }
        eventsRegistered = true;
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, SculkTransmitterBoundStorageData::onBlockBreak);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, SculkTransmitterBoundStorageData::onBlockPlace);
        NeoForge.EVENT_BUS.addListener(SculkTransmitterBoundStorageData::onExplosionDetonate);
        NeoForge.EVENT_BUS.addListener(SculkTransmitterBoundStorageData::onPlayerLoggedIn);
        NeoForge.EVENT_BUS.addListener(SculkTransmitterBoundStorageData::onPlayerLoggedOut);
        NeoForge.EVENT_BUS.addListener(SculkTransmitterBoundStorageData::onPlayerChangedDimension);
        NeoForge.EVENT_BUS.addListener(SculkTransmitterBoundStorageData::onContainerClose);
        NeoForge.EVENT_BUS.addListener(SculkTransmitterBoundStorageData::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(SculkTransmitterBoundStorageData::onServerStopping);
    }

    public static SculkTransmitterBoundStorageData get(ServerLevel level) {
        return LEVEL_CACHE.computeIfAbsent(level, lvl -> lvl.getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(SculkTransmitterBoundStorageData::new, SculkTransmitterBoundStorageData::load),
                DATA_NAME));
    }

    public static void bind(ServerLevel level, BlockPos pos, boolean isStorage) {
        if (level == null || pos == null) {
            return;
        }
        SculkTransmitterBoundStorageData data = get(level);
        long key = pos.asLong();
        data.boundCounts.put(key, data.boundCounts.get(key) + 1);
        if (isStorage) {
            data.storagePositions.add(key);
        }
        data.setDirty();
        if (isStorage) {
            invalidateContainerCaps(level, pos);
        }
        syncToDimension(level, data);
    }

    public static void ensureBound(ServerLevel level, BlockPos pos, boolean isStorage) {
        if (level == null || pos == null) {
            return;
        }
        SculkTransmitterBoundStorageData data = get(level);
        long key = pos.asLong();
        boolean changed = false;
        if (data.boundCounts.get(key) <= 0) {
            data.boundCounts.put(key, 1);
            changed = true;
        }
        if (isStorage && data.storagePositions.add(key)) {
            changed = true;
        }
        if (changed) {
            data.setDirty();
            if (isStorage) {
                invalidateContainerCaps(level, pos);
            }
            syncToDimension(level, data);
        }
    }

    public static void unbind(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null) {
            return;
        }
        SculkTransmitterBoundStorageData data = get(level);
        long key = pos.asLong();
        int current = data.boundCounts.get(key);
        if (current <= 0) {
            return;
        }
        boolean wasStorage = data.storagePositions.contains(key);
        if (current == 1) {
            data.boundCounts.remove(key);
            data.storagePositions.remove(key);
        } else {
            data.boundCounts.put(key, current - 1);
        }
        data.setDirty();
        if (wasStorage) {
            invalidateContainerCaps(level, pos);
        }
        syncToDimension(level, data);
    }

    public static void clearPos(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null) {
            return;
        }
        SculkTransmitterBoundStorageData data = get(level);
        long key = pos.asLong();
        boolean wasStorage = data.storagePositions.remove(key);
        if (data.boundCounts.remove(key) > 0) {
            data.setDirty();
            if (wasStorage) {
                invalidateContainerCaps(level, pos);
            }
            syncToDimension(level, data);
        }
    }

    /** 查询 {@code pos}（含双箱关联半边）当前是否处于传讯器绑定自动物流禁用态。 */
    public static boolean isLocked(@Nullable ServerLevel level, @Nullable BlockPos pos) {
        if (level == null || pos == null) {
            return false;
        }
        SculkTransmitterBoundStorageData data = get(level);
        if (data.storagePositions.isEmpty()) {
            return false;
        }
        if (data.storagePositions.contains(pos.asLong())) {
            return true;
        }
        if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null) {
            return false;
        }
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof ChestBlock && state.hasProperty(ChestBlock.TYPE)
                && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
            BlockPos otherHalf = pos.relative(ChestBlock.getConnectedDirection(state));
            return data.storagePositions.contains(otherHalf.asLong());
        }
        return false;
    }

    public long[] packedBoundPositions() {
        if (this.boundCounts.isEmpty()) {
            return new long[0];
        }
        long[] out = new long[this.boundCounts.size()];
        int i = 0;
        for (Long2IntMap.Entry entry : this.boundCounts.long2IntEntrySet()) {
            if (entry.getIntValue() > 0) {
                out[i++] = entry.getLongKey();
            }
        }
        if (i == out.length) {
            return out;
        }
        long[] trimmed = new long[i];
        System.arraycopy(out, 0, trimmed, 0, i);
        return trimmed;
    }

    private static void syncToDimension(ServerLevel level, SculkTransmitterBoundStorageData data) {
        SculkTransmitterBoundPayload payload = new SculkTransmitterBoundPayload(
                level.dimension().location(), data.packedBoundPositions());
        PacketDistributor.sendToPlayersInDimension(level, payload);
    }

    private static void syncToPlayer(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        SculkTransmitterBoundStorageData data = get(level);
        PacketDistributor.sendToPlayer(player, new SculkTransmitterBoundPayload(
                level.dimension().location(), data.packedBoundPositions()));
    }

    private static void invalidateContainerCaps(ServerLevel level, BlockPos pos) {
        level.invalidateCapabilities(pos);
        if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null) {
            return;
        }
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof ChestBlock && state.hasProperty(ChestBlock.TYPE)
                && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
            level.invalidateCapabilities(pos.relative(ChestBlock.getConnectedDirection(state)));
        }
    }

    private static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (!event.isCanceled() && event.getLevel() instanceof ServerLevel serverLevel) {
            clearPos(serverLevel, event.getPos());
        }
    }

    private static void onBlockPlace(BlockEvent.EntityPlaceEvent event) {
        if (!event.isCanceled() && event.getLevel() instanceof ServerLevel serverLevel) {
            // 若旧格曾因爆炸/活塞/装配体移走而残存幽灵锁，新方块覆盖时自动清锁。
            SculkTransmitterBoundStorageData data = get(serverLevel);
            if (!data.boundCounts.isEmpty() && data.boundCounts.containsKey(event.getPos().asLong())) {
                clearPos(serverLevel, event.getPos());
            }
        }
    }

    private static void onExplosionDetonate(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel serverLevel)) {
            return;
        }
        SculkTransmitterBoundStorageData data = get(serverLevel);
        if (data.boundCounts.isEmpty()) {
            return;
        }
        for (BlockPos pos : event.getAffectedBlocks()) {
            if (data.boundCounts.containsKey(pos.asLong())) {
                clearPos(serverLevel, pos);
            }
        }
    }

    private static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            syncToPlayer(player);
        }
    }

    private static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        SculkTransmitterRules.clearSession(event.getEntity().getUUID());
    }

    private static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            syncToPlayer(player);
        }
    }

    private static void onContainerClose(PlayerContainerEvent.Close event) {
        SculkTransmitterRules.clearSession(event.getEntity().getUUID());
    }

    private static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel serverLevel) {
            LEVEL_CACHE.remove(serverLevel);
        }
    }

    private static void onServerStopping(ServerStoppingEvent event) {
        LEVEL_CACHE.clear();
        SculkTransmitterRules.clearAllSessions();
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Long2IntMap.Entry entry : this.boundCounts.long2IntEntrySet()) {
            if (entry.getIntValue() <= 0) {
                continue;
            }
            CompoundTag item = new CompoundTag();
            item.putLong(KEY_POS, entry.getLongKey());
            item.putInt(KEY_COUNT, entry.getIntValue());
            item.putBoolean(KEY_STORAGE, this.storagePositions.contains(entry.getLongKey()));
            list.add(item);
        }
        tag.put(KEY_ENTRIES, list);
        return tag;
    }

    private static SculkTransmitterBoundStorageData load(CompoundTag tag, HolderLookup.Provider registries) {
        SculkTransmitterBoundStorageData data = new SculkTransmitterBoundStorageData();
        ListTag list = tag.getList(KEY_ENTRIES, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag item = list.getCompound(i);
            int count = item.getInt(KEY_COUNT);
            if (count > 0) {
                long pos = item.getLong(KEY_POS);
                data.boundCounts.put(pos, count);
                if (!item.contains(KEY_STORAGE) || item.getBoolean(KEY_STORAGE)) {
                    data.storagePositions.add(pos);
                }
            }
        }
        return data;
    }
}
