package dimblend.experience.compat.deeperdarker;

import dimblend.api.RegionLanes;
import dimblend.api.WorldPositions;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.Container;
import net.minecraft.world.WorldlyContainerHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.Capabilities;

/**
 * 批次 1229 N10：幽匿传讯器规则与反射桥（零编译期 DeeperDarker 依赖）。
 *
 * <ol>
 *   <li>只能绑定位于 Sable 列车（子世界）上的方块（{@link #isBlockOnTrain}）；</li>
 *   <li>打开远程界面与界面持续有效时，玩家与目标方块必须处于同一区域（{@link #isSameRegion}）；</li>
 *   <li>被绑定的储藏类方块拒绝一切自动物流（见 {@link SculkTransmitterBoundStorageData}）。</li>
 * </ol>
 */
public final class SculkTransmitterRules {

    public static final String MSG_TRAIN_ONLY = "dimblend_experience.sculk_transmitter.train_only";
    public static final String MSG_DIFFERENT_REGION = "dimblend_experience.sculk_transmitter.different_region";

    private static final TagKey<Block> TRANSMITTABLE_TAG = TagKey.create(
            Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("deeperdarker", "transmittable"));

    /** 决策页 {@code n10_train_scope} 已确认：仅限已挂物理转向架的强加载正式列车。 */
    public static final boolean REQUIRE_FORCELOADED_TRAIN = true;

    /** 玩家通过幽匿传讯器打开的当前远程界面会话（绑定到具体目标方块与容器 ID，防多传讯器串用）。 */
    public record ActiveSession(GlobalPos target, int containerId) {
    }

    /** 持续有效校验结论。 */
    public enum SessionVerdict {
        VALID,
        MISSING_TRANSMITTER,
        BLOCK_MISSING,
        OFF_TRAIN,
        DIFFERENT_REGION
    }

    /** 防止 {@link #isStorageBlock} 探测能力时触发自身的自动物流屏蔽。 */
    private static final ThreadLocal<Boolean> PROBING_STORAGE = ThreadLocal.withInitial(() -> Boolean.FALSE);

    /** 服务端按玩家 UUID 记录当前远程打开的传讯目标，关菜单/断线/停服自动清理。 */
    private static final Map<UUID, ActiveSession> ACTIVE_SESSIONS = new ConcurrentHashMap<>();

    private static volatile boolean reflectionInit;
    @Nullable
    private static DataComponentType<?> transmitterComponentType;
    @Nullable
    private static Method linkedPosAccessor;
    @Nullable
    private static SoundEvent transmitterErrorSound;

    private SculkTransmitterRules() {
    }

    /** 纯判定：在同一维度下，旋转维度内两列世界 X 是否落在同一区域；非旋转维度同维即为同区域。 */
    public static boolean sameRegionPure(
            boolean sameDimension, boolean rotatingDimension, int bandSize, int blockWorldX, int playerWorldX) {
        if (!sameDimension) {
            return false;
        }
        if (!rotatingDimension) {
            return true;
        }
        if (bandSize <= 0) {
            return false;
        }
        return Math.floorDiv(blockWorldX, bandSize) == Math.floorDiv(playerWorldX, bandSize);
    }

    public static boolean isProbingStorage() {
        return Boolean.TRUE.equals(PROBING_STORAGE.get());
    }

    /** 纯判定：针对已打开的远程界面所属目标（而非背包里任意其他传讯器）判定是否继续有效。 */
    public static SessionVerdict evaluateActiveSession(
            boolean carriesMatchingTransmitter,
            boolean targetStillTransmittable,
            boolean targetOnTrain,
            boolean sameRegion) {
        if (!carriesMatchingTransmitter) {
            return SessionVerdict.MISSING_TRANSMITTER;
        }
        if (!targetStillTransmittable) {
            return SessionVerdict.BLOCK_MISSING;
        }
        if (!targetOnTrain) {
            return SessionVerdict.OFF_TRAIN;
        }
        if (!sameRegion) {
            return SessionVerdict.DIFFERENT_REGION;
        }
        return SessionVerdict.VALID;
    }

    public static void recordOpenedSession(@Nullable Player player, @Nullable GlobalPos target, int containerId) {
        if (player == null || target == null || player.level().isClientSide()) {
            return;
        }
        ACTIVE_SESSIONS.put(player.getUUID(), new ActiveSession(target, containerId));
    }

    @Nullable
    public static ActiveSession activeSession(@Nullable Player player) {
        if (player == null || player.level().isClientSide()) {
            return null;
        }
        ActiveSession session = ACTIVE_SESSIONS.get(player.getUUID());
        if (session == null) {
            return null;
        }
        if (player.containerMenu == null || player.containerMenu == player.inventoryMenu
                || player.containerMenu.containerId != session.containerId()) {
            ACTIVE_SESSIONS.remove(player.getUUID(), session);
            return null;
        }
        return session;
    }

    public static void clearSession(@Nullable UUID playerId) {
        if (playerId != null) {
            ACTIVE_SESSIONS.remove(playerId);
        }
    }

    public static void clearAllSessions() {
        ACTIVE_SESSIONS.clear();
    }

    /** 检查玩家副手或背包中是否仍携带绑定到精确 {@code target} 的幽匿传讯器。 */
    public static boolean playerCarriesTransmitterFor(@Nullable Player player, @Nullable GlobalPos target) {
        if (player == null || target == null) {
            return false;
        }
        if (target.equals(readLinkedGlobalPos(player.getOffhandItem()))) {
            return true;
        }
        for (ItemStack item : player.getInventory().items) {
            if (target.equals(readLinkedGlobalPos(item))) {
                return true;
            }
        }
        return false;
    }

    public static boolean isTransmittable(Level level, BlockPos pos) {
        return level != null && pos != null && level.getBlockState(pos).is(TRANSMITTABLE_TAG);
    }

    /** 目标方块是否位于已组装的 Sable 列车（子世界）上。Sable 未安装时恒为 false。 */
    public static boolean isBlockOnTrain(@Nullable Level level, @Nullable BlockPos pos) {
        if (level == null || pos == null || !ModList.get().isLoaded("sable")) {
            return false;
        }
        return SableBridge.isBlockOnTrain(level, pos);
    }

    /** 玩家与已绑定方块是否位于同一维度与同一旋转区域（均先投影到世界坐标）。 */
    public static boolean isSameRegion(@Nullable Player player, @Nullable Level linkedLevel, @Nullable BlockPos linkedPos) {
        if (player == null || linkedLevel == null || linkedPos == null) {
            return false;
        }
        Level playerLevel = player.level();
        if (!playerLevel.dimension().equals(linkedLevel.dimension())) {
            return false;
        }
        if (!ModList.get().isLoaded("dimblend")) {
            return true;
        }
        Vec3 playerWorld = WorldPositions.projectToWorld(playerLevel, player.position());
        Vec3 blockWorld = WorldPositions.projectToWorld(linkedLevel, Vec3.atCenterOf(linkedPos));
        if (playerWorld == null || blockWorld == null) {
            return false;
        }
        return RegionLanes.sameRegion(
                playerLevel,
                linkedLevel.dimension().location(),
                Mth.floor(blockWorld.x),
                Mth.floor(playerWorld.x));
    }

    /** 判断目标方块是否为储藏类方块（排除工作台、铁砧、切石机等纯功能台）。 */
    public static boolean isStorageBlock(@Nullable Level level, @Nullable BlockPos pos) {
        if (level == null || pos == null) {
            return false;
        }
        BlockState state = level.getBlockState(pos);
        if (state.isAir()) {
            return false;
        }
        if (state.getBlock() instanceof WorldlyContainerHolder) {
            return true;
        }
        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof Container) {
            return true;
        }
        PROBING_STORAGE.set(Boolean.TRUE);
        try {
            if (level.getCapability(Capabilities.ItemHandler.BLOCK, pos, null) != null) {
                return true;
            }
            return level.getCapability(Capabilities.FluidHandler.BLOCK, pos, null) != null;
        } finally {
            PROBING_STORAGE.set(Boolean.FALSE);
        }
    }

    /** 从传讯器物品栈的 {@code deeperdarker:transmitter} 数据组件读取当前绑定坐标。 */
    @Nullable
    public static GlobalPos readLinkedGlobalPos(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        ensureReflection();
        if (transmitterComponentType == null || linkedPosAccessor == null) {
            return null;
        }
        try {
            Object transmitter = stack.get(transmitterComponentType);
            if (transmitter == null) {
                return null;
            }
            Object opt = linkedPosAccessor.invoke(transmitter);
            if (opt instanceof Optional<?> optional && optional.isPresent()
                    && optional.get() instanceof GlobalPos globalPos) {
                return globalPos;
            }
            return null;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    /** 发送动作栏提示与传讯器报错音效。 */
    public static void notifyFailure(@Nullable Player player, String translationKey) {
        if (player == null) {
            return;
        }
        player.displayClientMessage(Component.translatable(translationKey), true);
        ensureReflection();
        SoundEvent sound = transmitterErrorSound != null ? transmitterErrorSound : SoundEvents.SCULK_CLICKING_STOP;
        player.playNotifySound(sound, SoundSource.NEUTRAL, 1.0F, 1.0F);
    }

    /** 玩家服务端连接/重绑/解绑后的持久化储藏锁更新。 */
    public static void syncBoundStorageChange(
            @Nullable Player player, @Nullable GlobalPos previousPos, @Nullable GlobalPos currentPos) {
        if (player == null || player.level().isClientSide() || player.getServer() == null) {
            return;
        }
        if (previousPos != null && previousPos.equals(currentPos)) {
            if (currentPos != null) {
                ServerLevel targetLevel = player.getServer().getLevel(currentPos.dimension());
                if (targetLevel != null) {
                    SculkTransmitterBoundStorageData.ensureBound(
                            targetLevel, currentPos.pos(), isStorageBlock(targetLevel, currentPos.pos()));
                }
            }
            return;
        }
        if (previousPos != null) {
            ServerLevel oldLevel = player.getServer().getLevel(previousPos.dimension());
            if (oldLevel != null) {
                SculkTransmitterBoundStorageData.unbind(oldLevel, previousPos.pos());
            }
        }
        if (currentPos != null) {
            ServerLevel newLevel = player.getServer().getLevel(currentPos.dimension());
            if (newLevel != null) {
                SculkTransmitterBoundStorageData.bind(
                        newLevel, currentPos.pos(), isStorageBlock(newLevel, currentPos.pos()));
            }
        }
    }

    private static void ensureReflection() {
        if (reflectionInit) {
            return;
        }
        reflectionInit = true;
        try {
            Class<?> componentsCls = Class.forName("com.kyanite.deeperdarker.content.DDDataComponents");
            Field f = componentsCls.getField("TRANSMITTER");
            Object holder = f.get(null);
            if (holder instanceof Supplier<?> supplier && supplier.get() instanceof DataComponentType<?> type) {
                transmitterComponentType = type;
            }
            Class<?> transmitterCls = Class.forName("com.kyanite.deeperdarker.content.data.Transmitter");
            linkedPosAccessor = transmitterCls.getMethod("linkedPos");
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // 反射失败时优雅降级
        }
        try {
            Class<?> soundsCls = Class.forName("com.kyanite.deeperdarker.content.DDSounds");
            Field sf = soundsCls.getField("TRANSMITTER_ERROR");
            Object holder = sf.get(null);
            if (holder instanceof Supplier<?> supplier && supplier.get() instanceof SoundEvent event) {
                transmitterErrorSound = event;
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // 回退原版音效
        }
    }

    private static final class SableBridge {
        private static boolean isBlockOnTrain(Level level, BlockPos pos) {
            try {
                dev.ryanhcode.sable.sublevel.SubLevel sub = dev.ryanhcode.sable.Sable.HELPER.getContaining(level, pos);
                if (sub == null || sub.isRemoved()) {
                    return false;
                }
                if (!REQUIRE_FORCELOADED_TRAIN) {
                    return true;
                }
                if (!(level instanceof ServerLevel serverLevel)) {
                    // 客户端仅作初步子世界存在性预判，服务端做权威的强加载与转向架判定
                    return true;
                }
                if (!(sub instanceof dev.ryanhcode.sable.sublevel.ServerSubLevel serverSub)) {
                    return false;
                }
                dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer container =
                        dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(serverLevel);
                if (container == null || !container.collectForceLoadedSubLevels().contains(serverSub)) {
                    return false;
                }
                if (!ModList.get().isLoaded("simurail")) {
                    return false;
                }
                return SimurailBogeyBridge.consistHasPhysicsBogey(serverLevel, serverSub);
            } catch (RuntimeException | LinkageError ignored) {
                return false;
            }
        }
    }

    private static final class SimurailBogeyBridge {
        private static boolean consistHasPhysicsBogey(
                ServerLevel level, dev.ryanhcode.sable.sublevel.ServerSubLevel start) {
            for (dev.ryanhcode.sable.sublevel.ServerSubLevel sub :
                    dimblend.experience.compat.sable.SableConsistGraph.connectedSubLevels(level, start)) {
                if (sub.getPlot() == null) {
                    continue;
                }
                for (var actor : sub.getPlot().getBlockEntityActors()) {
                    if (actor instanceof com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity bogey
                            && !bogey.isRemoved()) {
                        return true;
                    }
                }
            }
            return false;
        }
    }
}
