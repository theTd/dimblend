package dimblend.experience.compat.coldsweat;

import com.momosoftworks.coldsweat.common.block.SmokestackBlock;
import com.momosoftworks.coldsweat.common.blockentity.BoilerBlockEntity;
import com.momosoftworks.coldsweat.common.blockentity.HearthBlockEntity;
import com.momosoftworks.coldsweat.common.blockentity.IceboxBlockEntity;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.companion.SubLevelAccess;
import dev.ryanhcode.sable.sublevel.SubLevel;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;

/**
 * 列车集中温控与铜机壳烟囱在 Cold Sweat 侧的辅助查询（仅按注册名/安全守卫访问可选模组）。
 */
public final class TrainHvacHelper {

    public static final ResourceLocation HIGH_PRESSURE_PUMP_ID =
            ResourceLocation.fromNamespaceAndPath("createfirefightingadd", "high_pressure_pump");
    public static final ResourceLocation COPPER_ENCASED_SMOKESTACK_ID =
            ResourceLocation.fromNamespaceAndPath("dimblend_blocks", "copper_encased_smokestack");
    public static final ResourceLocation TRAIN_PRESSURED_TUBE_ID =
            ResourceLocation.fromNamespaceAndPath("dimblend_blocks", "train_pressured_tube");

    private static final boolean SABLE_LOADED = ModList.get().isLoaded("sable");
    private static final boolean CREATE_LOADED = ModList.get().isLoaded("create");
    private static final boolean FIREFIGHTING_LOADED = ModList.get().isLoaded("createfirefightingadd");

    private static Set<UUID> forceLoadedCache = Set.of();
    private static ServerLevel forceLoadedCacheLevel;
    private static long forceLoadedCacheTick = Long.MIN_VALUE;

    private TrainHvacHelper() {
    }

    public static boolean isCopperEncasedSmokestack(@Nullable BlockState state) {
        return state != null && COPPER_ENCASED_SMOKESTACK_ID.equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()));
    }

    public static boolean isVanillaOrCopperSmokestack(@Nullable BlockState state) {
        return state != null && (state.getBlock() instanceof SmokestackBlock || isCopperEncasedSmokestack(state));
    }

    @Nullable
    public static Direction copperEncasedSmokestackFacing(@Nullable BlockState state) {
        if (!isCopperEncasedSmokestack(state) || !state.hasProperty(BlockStateProperties.FACING)) {
            return null;
        }
        return state.getValue(BlockStateProperties.FACING);
    }

    /** 是否是位于强加载 Sable 载具上的锅炉或冷冻盒，且周边存在背对其的高压水泵。 */
    public static boolean hasOutwardHighPressurePumpOnForceLoadedSable(ServerLevel level, BlockPos machinePos) {
        if (!SABLE_LOADED || !FIREFIGHTING_LOADED) {
            return false;
        }
        if (!SableForceLoadLookup.isOnForceLoadedSable(level, machinePos)) {
            return false;
        }
        for (Direction dir : Direction.values()) {
            if (!TrainHvacRules.isAllowedPumpFace(dir)) {
                continue;
            }
            if (isOutwardHighPressurePump(level, machinePos, dir)) {
                return true;
            }
        }
        return false;
    }

    /** 判断 {@code machinePos.relative(dir)} 处是否为朝向 {@code dir}（背对机器）的高压水泵。 */
    public static boolean isOutwardHighPressurePump(ServerLevel level, BlockPos machinePos, Direction dir) {
        BlockPos pumpPos = machinePos.relative(dir);
        BlockState pumpState = stateOrNull(level, pumpPos);
        if (pumpState == null || !pumpState.hasProperty(BlockStateProperties.FACING)) {
            return false;
        }
        if (!HIGH_PRESSURE_PUMP_ID.equals(BuiltInRegistries.BLOCK.getKey(pumpState.getBlock()))) {
            return false;
        }
        return pumpState.getValue(BlockStateProperties.FACING) == dir;
    }

    /** 检查位于 {@code pumpPos}、朝向 {@code pumpFacing} 的高压水泵是否被允许从 {@code machinePos} 抽气。 */
    public static boolean isAuthorizedOutwardPump(ServerLevel level, BlockPos machinePos, Direction pumpFacing) {
        if (!TrainHvacRules.isAllowedPumpFace(pumpFacing)) {
            return false;
        }
        if (TrainHvacRules.ALLOW_MULTI_PUMP_PER_MACHINE) {
            return isOutwardHighPressurePump(level, machinePos, pumpFacing);
        }
        List<Direction> tubeConnectedDirs = new ArrayList<>();
        List<Direction> allOutwardDirs = new ArrayList<>();
        Map<Direction, Float> rpmByDir = new EnumMap<>(Direction.class);
        for (Direction dir : Direction.values()) {
            if (!TrainHvacRules.isAllowedPumpFace(dir)) {
                continue;
            }
            if (!isOutwardHighPressurePump(level, machinePos, dir)) {
                continue;
            }
            allOutwardDirs.add(dir);
            BlockState outState = stateOrNull(level, machinePos.relative(dir, 2));
            if (outState != null && TRAIN_PRESSURED_TUBE_ID.equals(BuiltInRegistries.BLOCK.getKey(outState.getBlock()))) {
                tubeConnectedDirs.add(dir);
            }
            BlockEntity be = blockEntityOrNull(level, machinePos.relative(dir));
            float absRpm = (be instanceof KineticBlockEntity kbe) ? Math.abs(kbe.getSpeed()) : 0.0f;
            rpmByDir.put(dir, absRpm);
        }
        // 单泵上限模式下优先在真正接了加压管道的背对水泵中竞争，避免悬空/未接管水泵抢占名额
        List<Direction> pool = tubeConnectedDirs.isEmpty() ? allOutwardDirs : tubeConnectedDirs;
        return TrainHvacRules.isAuthorizedMachinePump(pumpFacing, pool, rpmByDir);
    }

    /**
     * 检查 {@code ventPos} 所在 Sable 车厢上是否存在至少 1 名存活、非旁观且未坐在 Create 坐垫上的活跃玩家。
     * 车上无人或全员坐在坐垫上挂机（已享恩典免疫温差）时返回 {@code false}，对应出风口不出风。
     */
    public static boolean hasActiveUnseatedPlayerOnCarriage(ServerLevel level, BlockPos ventPos) {
        if (!SABLE_LOADED) {
            return false;
        }
        return SableForceLoadLookup.hasActiveUnseatedPlayer(level, ventPos);
    }

    public static boolean isBoilerOrIcebox(@Nullable Object blockEntity) {
        return blockEntity instanceof BoilerBlockEntity || blockEntity instanceof IceboxBlockEntity;
    }

    /** 方块查询辅助：判断 {@code pos} 上的锅炉/冷冻盒是否允许连接红石（真烟囱 / 铜机壳烟囱 / 泵驱模式）。 */
    public static boolean canBoilerOrIceboxConnectRedstone(BlockGetter level, BlockPos pos) {
        BlockEntity be = level.getBlockEntity(pos);
        if (PumpDrivenHvacAccess.isPumpAttached(be)) {
            return true;
        }
        return isVanillaOrCopperSmokestack(level.getBlockState(pos.above()));
    }

    /** 判断某台锅炉/冷冻盒是否正在满足产气条件（强加载 Sable 泵驱 + 红石供电 + 有燃料）。 */
    public static boolean isActivelySupplyingGas(HearthBlockEntity hearth) {
        if (!PumpDrivenHvacAccess.isPumpAttached(hearth)) {
            return false;
        }
        if (hearth instanceof BoilerBlockEntity) {
            return hearth.isHeatingOn() && hearth.getHotFuel() > 0;
        }
        if (hearth instanceof IceboxBlockEntity) {
            return hearth.isCoolingOn() && hearth.getColdFuel() > 0;
        }
        return false;
    }

    @Nullable
    public static BlockState stateOrNull(@Nullable Level level, BlockPos pos) {
        if (level == null) {
            return null;
        }
        LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        return chunk == null ? null : chunk.getBlockState(pos);
    }

    @Nullable
    public static BlockEntity blockEntityOrNull(@Nullable ServerLevel level, BlockPos pos) {
        if (level == null) {
            return null;
        }
        LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        return chunk == null ? null : chunk.getBlockEntity(pos);
    }

    public static void clearForceLoadedCache() {
        forceLoadedCache = Set.of();
        forceLoadedCacheLevel = null;
        forceLoadedCacheTick = Long.MIN_VALUE;
    }

    public static void markTubeClimateDirty(ServerLevel level) {
        if (ModList.get().isLoaded("dimblend_blocks")
                && ModList.get().isLoaded("create")
                && ModList.get().isLoaded("sable")) {
            TrainTubeDirtyBridge.markDirty(level);
        }
    }

    /** 惰性内部类隔离 dimblend_blocks 类型，避免无 dimblend_blocks 时类加载失败。 */
    private static final class TrainTubeDirtyBridge {
        private static void markDirty(ServerLevel level) {
            dimblend.blocks.compat.rail.TrainTubeNetworkManager.markClimateDirty(level);
        }
    }

    /** 惰性内部类隔离 Create 坐垫类型，避免无 Create 时类加载失败。 */
    private static final class CreateSeatBridge {
        private static boolean isSittingOnSeat(ServerPlayer player) {
            return CreateSeatLookup.isSittingOnCreateSeat(player.getVehicle(), player.getUUID());
        }
    }

    /** 惰性内部类隔离 Sable 类型，避免无 Sable 时类加载失败。 */
    private static final class SableForceLoadLookup {
        private static boolean hasActiveUnseatedPlayer(ServerLevel level, BlockPos ventPos) {
            SubLevelAccess ventSub = SableCompanion.INSTANCE.getContaining(level, ventPos);
            if (ventSub == null || ventSub.getUniqueId() == null) {
                return false;
            }
            UUID ventId = ventSub.getUniqueId();
            var container = SubLevelContainer.getContainer(level);
            SubLevel fullSub = container == null ? null : container.getSubLevel(ventId);
            for (ServerPlayer player : level.players()) {
                boolean sitting = CREATE_LOADED && CreateSeatBridge.isSittingOnSeat(player);
                if (!TrainHvacRules.isPlayerActiveForVent(player.isAlive(), player.isSpectator(), sitting)) {
                    continue;
                }
                SubLevelAccess attached = SableCompanion.INSTANCE.getTrackingOrVehicleSubLevel(player);
                if (attached != null && ventId.equals(attached.getUniqueId())) {
                    return true;
                }
                SubLevelAccess containing = SableCompanion.INSTANCE.getContaining(level, player.blockPosition());
                if (containing != null && ventId.equals(containing.getUniqueId())) {
                    return true;
                }
                // §8.67 兜底：玩家在车厢内跳跃的瞬时 getTrackingOrVehicleSubLevel 为 null，用世界 AABB 覆盖防闪烁
                if (fullSub != null && !fullSub.isRemoved() && fullSub.boundingBox().intersects(player.getBoundingBox())) {
                    return true;
                }
            }
            return false;
        }

        private static boolean isOnForceLoadedSable(ServerLevel level, BlockPos pos) {
            SubLevelAccess containing = SableCompanion.INSTANCE.getContaining(level, pos);
            if (containing == null || containing.getUniqueId() == null) {
                return false;
            }
            return forceLoadedIds(level).contains(containing.getUniqueId());
        }

        private static Set<UUID> forceLoadedIds(ServerLevel level) {
            long gameTime = level.getGameTime();
            if (level == forceLoadedCacheLevel && gameTime == forceLoadedCacheTick) {
                return forceLoadedCache;
            }
            var container = SubLevelContainer.getContainer(level);
            if (container == null) {
                forceLoadedCache = Set.of();
            } else {
                Set<UUID> ids = new HashSet<>();
                for (SubLevel sub : container.collectForceLoadedSubLevels()) {
                    if (sub != null && !sub.isRemoved() && sub.getUniqueId() != null) {
                        ids.add(sub.getUniqueId());
                    }
                }
                forceLoadedCache = Set.copyOf(ids);
            }
            forceLoadedCacheLevel = level;
            forceLoadedCacheTick = gameTime;
            return forceLoadedCache;
        }
    }
}
