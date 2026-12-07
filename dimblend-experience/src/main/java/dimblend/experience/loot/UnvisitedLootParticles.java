package dimblend.experience.loot;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.vehicle.ContainerEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.joml.Vector3f;

/**
 * 未访问的战利品容器在玩家附近冒暖黄色小粒子（批次 1207 条目 1）。
 *
 * <p>判定“未访问”只看现有公开 API，绝不触发解包：</p>
 * <ul>
 * <li>{@link RandomizableContainer#getLootTable()} 非 null（箱子/木桶/漏斗/潜影盒/
 * 装饰罐等所有可随机化容器）；</li>
 * <li>Eternal Starlight 的 {@code LootChestBlockEntity} 没有公开 getter，且领取后
 * {@code lootTable} 字段不清空（全部领完才 {@code destroyBlock}），所以用缓存的
 * 受控反射读私有 {@code lootTable} 是否为 null；模组缺席/反射失败时该类整体退化。</li>
 * </ul>
 * <p><b>绝不调用</b> {@code isEmpty()} / {@code getItem()} / {@code getItems()}：它们会
 * 触发 {@code unpackLootTable}，把战利品提前生成进容器，既破坏“未访问”语义也改变
 * 玩家打开箱子时的随机结果。</p>
 *
 * <p>扫描只读<b>已加载</b>区块：{@code ServerChunkCache#getChunkNow}，绝不
 * {@code getChunk(x,z,FULL,false)}（后者会同步加载区块、在 tick 里卡服）。
 * 每 5 tick 一次；每个容器 20 tick 冷却；单次扫描封顶 64 个容器、每玩家 8 个，
 * 密集宝库不会粒子风暴。粒子只发给 24 格内的玩家（{@code sendParticles(player,...)}），
 * 偏移在半径 1.5 的球内均匀分布。</p>
 */
public final class UnvisitedLootParticles {

    private static final DustParticleOptions DUST =
            new DustParticleOptions(new Vector3f(1.0F, 0.847F, 0.290F), 0.9F);

    /** 容器位置 → 上次发粒子的 gameTime；跨维度同坐标碰撞只影响 20 tick，可接受。 */
    private static final Map<BlockPos, Long> LAST_EMIT = new HashMap<>();
    /** 容器实体 UUID → 上次发粒子的 gameTime。 */
    private static final Map<UUID, Long> LAST_ENTITY_EMIT = new HashMap<>();

    private static boolean registered;

    /** 由 {@code DimBlend} 构造期调用一次。 */
    public static void register() {
        if (registered) {
            return;
        }
        registered = true;
        NeoForge.EVENT_BUS.addListener(UnvisitedLootParticles::onServerTick);
    }

    private static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (!UnvisitedLootParticleRules.isScanTick(server.getTickCount(),
                UnvisitedLootParticleRules.SCAN_INTERVAL_TICKS)) {
            return;
        }
        for (ServerLevel level : server.getAllLevels()) {
            scanLevel(level, level.getGameTime());
        }
    }

    /**
     * 扫描一个维度的已加载区块与活动容器实体，返回本次实际发出粒子的容器数。
     * public 仅为 GameTest 直接驱动；生产路径由 {@link #onServerTick} 调。
     */
    public static int scanLevel(ServerLevel level, long now) {
        List<ServerPlayer> players = level.players();
        if (players.isEmpty()) {
            return 0;
        }

        Map<BlockPos, Vec3> blockCandidates = collectBlockContainers(level, players);
        Map<UUID, Vec3> entityCandidates = collectEntityContainers(level, players);

        Map<UUID, Integer> perPlayerCount = new HashMap<>();
        int emitted = 0;

        for (Map.Entry<BlockPos, Vec3> entry : blockCandidates.entrySet()) {
            if (emitted >= UnvisitedLootParticleRules.MAX_PARTICLES_PER_SCAN) {
                break;
            }
            if (!UnvisitedLootParticleRules.isDue(now,
                    LAST_EMIT.getOrDefault(entry.getKey(), UnvisitedLootParticleRules.NEVER))) {
                continue;
            }
            if (emit(level, players, entry.getValue(), perPlayerCount, now)) {
                LAST_EMIT.put(entry.getKey(), now);
                emitted++;
            }
        }

        for (Map.Entry<UUID, Vec3> entry : entityCandidates.entrySet()) {
            if (emitted >= UnvisitedLootParticleRules.MAX_PARTICLES_PER_SCAN) {
                break;
            }
            if (!UnvisitedLootParticleRules.isDue(now,
                    LAST_ENTITY_EMIT.getOrDefault(entry.getKey(), UnvisitedLootParticleRules.NEVER))) {
                continue;
            }
            if (emit(level, players, entry.getValue(), perPlayerCount, now)) {
                LAST_ENTITY_EMIT.put(entry.getKey(), now);
                emitted++;
            }
        }

        if (LAST_EMIT.size() > 4096) {
            LAST_EMIT.entrySet().removeIf(e -> e.getValue() != UnvisitedLootParticleRules.NEVER
                    && now - e.getValue() > 3600L);
        }
        if (LAST_ENTITY_EMIT.size() > 2048) {
            LAST_ENTITY_EMIT.entrySet().removeIf(e -> e.getValue() != UnvisitedLootParticleRules.NEVER
                    && now - e.getValue() > 3600L);
        }
        return emitted;
    }

    private static Map<BlockPos, Vec3> collectBlockContainers(ServerLevel level, List<ServerPlayer> players) {
        Set<Long> chunkKeys = new HashSet<>();
        for (ServerPlayer player : players) {
            int chunkX = SectionPos.blockToSectionCoord(player.getBlockX());
            int chunkZ = SectionPos.blockToSectionCoord(player.getBlockZ());
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    chunkKeys.add(ChunkPos.asLong(chunkX + dx, chunkZ + dz));
                }
            }
        }

        Map<BlockPos, Vec3> found = new HashMap<>();
        for (long chunkKey : chunkKeys) {
            // 只读已加载区块；getChunkNow 不触发任何加载/生成。
            LevelChunk chunk = level.getChunkSource().getChunkNow(ChunkPos.getX(chunkKey), ChunkPos.getZ(chunkKey));
            if (chunk == null) {
                continue;
            }
            for (BlockEntity blockEntity : chunk.getBlockEntities().values()) {
                if (blockEntity.isRemoved()) {
                    continue;
                }
                BlockPos pos = blockEntity.getBlockPos();
                boolean unvisited = false;
                if (blockEntity instanceof RandomizableContainer container) {
                    unvisited = container.getLootTable() != null;
                } else if (EslLootChest.isUnvisited(blockEntity)) {
                    unvisited = true;
                }
                if (unvisited) {
                    found.put(pos.immutable(), pos.getCenter());
                }
            }
        }
        return found;
    }

    private static Map<UUID, Vec3> collectEntityContainers(ServerLevel level, List<ServerPlayer> players) {
        Map<UUID, Vec3> found = new HashMap<>();
        double diameter = UnvisitedLootParticleRules.VIEW_RADIUS * 2.0;
        for (ServerPlayer player : players) {
            AABB box = AABB.ofSize(player.position(), diameter, diameter, diameter);
            for (Entity entity : level.getEntitiesOfClass(Entity.class, box)) {
                if (!(entity instanceof ContainerEntity container) || entity.isRemoved()) {
                    continue;
                }
                if (container.getLootTable() != null) {
                    found.putIfAbsent(entity.getUUID(), container.getBoundingBox().getCenter());
                }
            }
        }
        return found;
    }

    private static boolean emit(ServerLevel level, List<ServerPlayer> players, Vec3 center,
            Map<UUID, Integer> perPlayerCount, long now) {
        List<ServerPlayer> recipients = new ArrayList<>();
        for (ServerPlayer player : players) {
            if (!UnvisitedLootParticleRules.isWithin(player.position(), center,
                    UnvisitedLootParticleRules.VIEW_RADIUS)) {
                continue;
            }
            int count = perPlayerCount.getOrDefault(player.getUUID(), 0);
            if (count >= UnvisitedLootParticleRules.MAX_PARTICLES_PER_PLAYER_PER_SCAN) {
                continue;
            }
            recipients.add(player);
        }
        if (recipients.isEmpty()) {
            return false;
        }

        Vec3 offset = UnvisitedLootParticleRules.randomOffset(
                level.random.nextDouble(), level.random.nextDouble(), level.random.nextDouble());
        Vec3 pos = center.add(offset);
        for (ServerPlayer player : recipients) {
            level.sendParticles(player, DUST, false,
                    pos.x, pos.y, pos.z, 1, 0.0, 0.0, 0.0, 0.0);
            perPlayerCount.merge(player.getUUID(), 1, Integer::sum);
        }
        return true;
    }

    /**
     * Eternal Starlight 的 {@code LootChestBlockEntity#lootTable} 私有字段读取。
     * 只在模组在场时初始化；{@code setAccessible} 失败（模块/安全策略）则整体禁用。
     */
    private static final class EslLootChest {

        private static final Class<?> TYPE = loadType();
        private static final Field LOOT_TABLE = findLootTable();

        private static Class<?> loadType() {
            if (!ModList.get().isLoaded("eternal_starlight")) {
                return null;
            }
            try {
                return Class.forName("cn.leolezury.eternalstarlight.common.block.entity.LootChestBlockEntity");
            } catch (Throwable absentOrChanged) {
                return null;
            }
        }

        private static Field findLootTable() {
            if (TYPE == null) {
                return null;
            }
            try {
                Field field = TYPE.getDeclaredField("lootTable");
                field.setAccessible(true);
                return field;
            } catch (Throwable absentOrChanged) {
                return null;
            }
        }

        private static boolean isUnvisited(BlockEntity blockEntity) {
            if (TYPE == null || LOOT_TABLE == null || !TYPE.isInstance(blockEntity)) {
                return false;
            }
            try {
                return LOOT_TABLE.get(blockEntity) != null;
            } catch (ReflectiveOperationException unreadable) {
                return false;
            }
        }
    }

    private UnvisitedLootParticles() {
    }
}
