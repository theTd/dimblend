package dimblend.blocks.asphalt;

import java.util.Set;
import java.util.function.Supplier;

import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.companion.SubLevelAccess;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.fml.ModList;

/**
 * 沥青加速只在"脚踩沥青"时生效的判定（由 {@code EntityAsphaltSpeedMixin} 调用）。
 *
 * <p>原版 {@code Entity#getBlockSpeedFactor}（mcsrc-1.21.1 {@code Entity.java:835-843}）先读
 * {@code blockPosition()}，恰为 1.0 时再读脚下 0.500001 格，且 {@code Entity#move}（711-712）
 * 不论是否着地每 tick 都乘一次。由此有两个毛病：</p>
 * <ul>
 *   <li><b>Sable 上走路不加速</b>：{@code blockPosition()} 是世界坐标，读不到车体；第二步从地毯顶面
 *       （0.0625）往下 0.5 格又穿到了地毯下面那一格。下半砖同理；</li>
 *   <li><b>跳起来被弹射</b>：离地后采样点仍落在沥青格里，空中阻力 0.91 × 1.25 = 1.1375，
 *       水平速度逐 tick 指数增长（世界里与 Sable 上都有）。</li>
 * </ul>
 */
public final class AsphaltSpeedRules {

    /**
     * 是否连同 CDG（{@code createdieselgenerators}）的沥青块/半砖/楼梯一起修。
     * 只想管自家沥青地板时改成 {@code false} 即可，mixin 不用动。
     */
    static final boolean FIX_CDG_ASPHALT_BLOCKS = true;

    /** 脚底往下的采样深度：必须小于地毯厚度 1/16，否则又会穿到地毯下面那一格。 */
    static final float FOOT_SAMPLE_DEPTH = 0.01F;

    /** CDG 1.3.15 的全部沥青方块（{@code CDGBlocks.java:297-324}），都是 {@code speedFactor(1.25f)}。 */
    private static final Set<ResourceLocation> CDG_ASPHALT = Set.of(
            ResourceLocation.fromNamespaceAndPath("createdieselgenerators", "asphalt_block"),
            ResourceLocation.fromNamespaceAndPath("createdieselgenerators", "asphalt_slab"),
            ResourceLocation.fromNamespaceAndPath("createdieselgenerators", "asphalt_stairs"));

    /** mixin 入口：{@code original} 是 {@code Entity#getBlockSpeedFactor} 的原返回值。 */
    public static float adjust(Entity entity, Supplier<BlockPos> belowThatAffectsMovement, float original) {
        if (!entity.onGround()) {
            // 系数为 1.0 时没有加速可去掉；空中绝大多数调用在这里返回。
            if (original == 1.0F) {
                return original;
            }
            // 与原版刚做完的两次读取是同一批坐标，不会额外加载区块。
            BlockState source = factorSource(entity.level(), entity.blockPosition(), belowThatAffectsMovement);
            return resolveSpeedFactor(false, original, isTargetAsphalt(source), 1.0F, false);
        }
        BlockState foot = SableGate.LOADED ? SableProbe.footState(entity) : null;
        return foot == null ? original
                : onDeck(entity.level(), foot, entity.blockPosition(), belowThatAffectsMovement, original);
    }

    /**
     * 踩在 Sable 车体上时的系数。
     *
     * <p>原版的第二次读取被 Sable 换算到 {@code logicalPose}，比实体坐标超前一个 tick
     * （见 {@link SableProbe#footBlockPos}），行驶中会采到隔壁一格：站在石头上可能读到旁边沥青的 1.25。</p>
     *
     * @param foot 实际踩着的那一格。落到世界地面时 Sable 当场清掉 tracking，所以走到这里一定踩着车体；
     *             悬在方块边缘时它是空气，系数 1.0，与静止车体上的原版结果一致
     */
    static float onDeck(BlockGetter level, BlockState foot, BlockPos feet, Supplier<BlockPos> below, float original) {
        boolean footIsAsphalt = isTargetAsphalt(foot);
        // 系数为 1.0 时不可能取自沥青，不必重读。
        boolean originalIsAsphalt = !footIsAsphalt && original != 1.0F
                && isTargetAsphalt(factorSource(level, feet, below));
        return resolveSpeedFactor(true, original, originalIsAsphalt, foot.getBlock().getSpeedFactor(), footIsAsphalt);
    }

    /**
     * 纯判定。只处理空中与踩在 Sable 车体上两种情形；踩在世界地面上时原版就是对的，不经过这里。
     *
     * @param originalIsAsphalt    原返回值是否取自（当前范围内的）沥青方块
     * @param sableFootBlockFactor Sable 车体上脚下那一格的速度系数；空中不使用
     */
    static float resolveSpeedFactor(boolean onGround, float originalFactor, boolean originalIsAsphalt,
            float sableFootBlockFactor, boolean sableFootIsAsphalt) {
        if (!onGround) {
            return originalIsAsphalt ? 1.0F : originalFactor;
        }
        return originalIsAsphalt || sableFootIsAsphalt ? sableFootBlockFactor : originalFactor;
    }

    static boolean isTargetAsphalt(BlockState state) {
        return state.getBlock() instanceof AsphaltFloorBlock
                || isTargetAsphalt(BuiltInRegistries.BLOCK.getKey(state.getBlock()), FIX_CDG_ASPHALT_BLOCKS);
    }

    static boolean isTargetAsphalt(ResourceLocation id, boolean fixCdgAsphaltBlocks) {
        return id.getNamespace().equals("dimblend_blocks") && id.getPath().equals("asphalt_floor")
                || fixCdgAsphaltBlocks && CDG_ASPHALT.contains(id);
    }

    /** 原版两步读取里，最终决定返回值的是哪个方块（{@code Entity.java:835-843} 的分支顺序）。 */
    static BlockState factorSource(BlockGetter level, BlockPos feet, Supplier<BlockPos> below) {
        BlockState state = level.getBlockState(feet);
        if (state.is(Blocks.WATER) || state.is(Blocks.BUBBLE_COLUMN) || state.getBlock().getSpeedFactor() != 1.0F) {
            return state;
        }
        return level.getBlockState(below.get());
    }

    /** 独立持有类：第一次有实体着地移动时才查 ModList，之后是常量。 */
    private static final class SableGate {
        static final boolean LOADED = ModList.get().isLoaded("sable");
    }

    /** 对 sable-companion 的引用全部收在这里，未装 Sable 时本类不会被加载。 */
    static final class SableProbe {

        /** 实体所踩 Sable 车体上脚下那一格；不在车体上、或区块未就绪时返回 {@code null}。 */
        @Nullable
        static BlockState footState(Entity entity) {
            SubLevelAccess car = SableCompanion.INSTANCE.getTrackingSubLevel(entity);
            if (car == null) {
                return null;
            }
            BlockPos pos = footBlockPos(car.lastPose(), car.logicalPose(),
                    SableCompanion.INSTANCE.getFeetPos(entity, FOOT_SAMPLE_DEPTH));
            Level level = entity.level();
            if (level instanceof ServerLevel serverLevel) {
                // 服务端绝不为一次速度判定同步加载区块；Sable 的 ServerChunkCacheMixin 让 getChunkNow 认得车体区块。
                LevelChunk chunk = serverLevel.getChunkSource().getChunkNow(
                        SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ()));
                return chunk == null ? null : chunk.getBlockState(pos);
            }
            return level.getBlockState(pos);
        }

        /**
         * 世界坐标的采样点 → 车体内的方块坐标。
         *
         * <p>用 {@code lastPose} 而不是 {@code logicalPose}：{@code getBlockSpeedFactor} 在
         * {@code Entity#move} 里被调用，而车体这一 tick 的位移（{@code CollisionInfo.inheritedMotion}）
         * 要到 {@code LivingEntity#travel} 返回时才加到实体上，此刻实体坐标对齐的是上一 tick 的车体位姿。
         * 若用 {@code logicalPose}，列车每 tick 爬升超过约 0.05 格就会采到地毯下面那一格。</p>
         *
         * <p>刚组装的车体 {@code lastPose} 可能还没有旋转锚点（{@code SubLevelEntityCollision} 有同样的特判），
         * 此时退回 {@code logicalPose}。</p>
         */
        static BlockPos footBlockPos(Pose3dc lastPose, Pose3dc logicalPose, Vector3dc worldSample) {
            Pose3dc pose = lastPose.rotationPoint().lengthSquared() > 0.0 ? lastPose : logicalPose;
            Vector3d local = pose.transformPositionInverse(worldSample, new Vector3d());
            return BlockPos.containing(local.x, local.y, local.z);
        }

        private SableProbe() {
        }
    }

    private AsphaltSpeedRules() {
    }
}
