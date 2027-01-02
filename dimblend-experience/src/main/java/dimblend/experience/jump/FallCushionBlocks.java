package dimblend.experience.jump;

import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.companion.SubLevelAccess;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HayBlock;
import net.minecraft.world.level.block.HoneyBlock;
import net.minecraft.world.level.block.PowderSnowBlock;
import net.minecraft.world.level.block.ScaffoldingBlock;
import net.minecraft.world.level.block.SlimeBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.WebBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.fml.ModList;
import org.joml.Vector3d;

/**
 * 「落地二段跳 pro max」的服务端落地/穿行缓冲方块检测器。
 *
 * <p>纯规则在 {@link FallCushionRules}；本类只做：缓存每个 {@link Block} 类的继承链与
 * {@code Block#fallOn} 覆写标记、在已加载区块上安全读取世界与 Sable 子层级上的脚下/体内方块、
 * 以及惰性接入可选模组 {@code createfirefightingadd} 的消防滑杆邻近判定。</p>
 */
final class FallCushionBlocks {

    private static final double EPS = 1.0E-4D;
    private static final double JUST_BELOW_FEET = 1.0E-5D;

    private record BlockClassMeta(
            List<String> hierarchyClassNames,
            boolean overridesFallOn,
            boolean isFallenLeaves,
            boolean isAloeGel) {
    }

    private static final ClassValue<BlockClassMeta> BLOCK_META = new ClassValue<>() {
        @Override
        protected BlockClassMeta computeValue(Class<?> type) {
            List<String> names = new ArrayList<>();
            boolean fallenLeaves = false;
            boolean aloeGel = false;
            for (Class<?> cur = type; cur != null && cur != Block.class && cur != Object.class; cur = cur.getSuperclass()) {
                String name = cur.getName();
                names.add(name);
                if (FallCushionRules.TWILIGHT_FALLEN_LEAVES_CLASS.equals(name)) {
                    fallenLeaves = true;
                } else if (FallCushionRules.ATMOSPHERIC_ALOE_GEL_CLASS.equals(name)) {
                    aloeGel = true;
                }
            }
            boolean overridesFallOn = false;
            try {
                Class<?> declaring = type.getMethod(
                        "fallOn",
                        Level.class,
                        BlockState.class,
                        BlockPos.class,
                        Entity.class,
                        float.class).getDeclaringClass();
                overridesFallOn = declaring != Block.class;
            } catch (NoSuchMethodException ignored) {
                overridesFallOn = false;
            }
            return new BlockClassMeta(List.copyOf(names), overridesFallOn, fallenLeaves, aloeGel);
        }
    };

    private FallCushionBlocks() {
    }

    /**
     * 高空二段跳后尚未触地时：若玩家身体穿过蜘蛛网、细雪、甜浆果丛、天境云、流沙、
     * 攀爬方块、流体、消防滑杆等会在空中清零/缓冲坠落伤害的方块，立即判无效。
     */
    static boolean isTouchingAirCushion(ServerPlayer player) {
        if (FirePoleBridge.isNearFirePole(player)) {
            return true;
        }
        ServerLevel level = player.serverLevel();
        AABB body = player.getBoundingBox();
        if (scanBox(level, player,
                body.minX + EPS, body.minY + EPS, body.minZ + EPS,
                body.maxX - EPS, body.maxY - EPS, body.maxZ - EPS,
                false)) {
            return true;
        }
        return ModList.get().isLoaded("sable") && SableBridge.isTouchingAirCushion(player);
    }

    /**
     * 触地瞬间检查：包括体内重叠块、{@code getOnPosLegacy()}（0.2 格穿透，命中地毯/薄雪/活板门下的缓冲块）、
     * {@code getOnPos()}、{@code mainSupportingBlockPos}，以及脚底水平覆盖面下方的全部支撑方块
     * （含 Sable 子层级甲板）。
     */
    static boolean isLandingOnCushion(ServerPlayer player) {
        if (isTouchingAirCushion(player)) {
            return true;
        }
        ServerLevel level = player.serverLevel();
        if (isSupportPosCushioning(level, player.getOnPosLegacy())
                || isSupportPosCushioning(level, player.getOnPos())) {
            return true;
        }
        if (player.mainSupportingBlockPos.isPresent()
                && isSupportPosCushioning(level, player.mainSupportingBlockPos.get())) {
            return true;
        }
        AABB body = player.getBoundingBox();
        if (scanBox(level, player,
                body.minX + EPS, body.minY - FallCushionRules.SUPPORT_SCAN_DEPTH, body.minZ + EPS,
                body.maxX - EPS, body.minY - JUST_BELOW_FEET, body.maxZ - EPS,
                true)) {
            return true;
        }
        return ModList.get().isLoaded("sable") && SableBridge.isLandingOnCushion(player);
    }

    private static boolean scanBox(
            ServerLevel level,
            ServerPlayer player,
            double minX, double minY, double minZ,
            double maxX, double maxY, double maxZ,
            boolean supportMode) {
        if (minX > maxX || minY > maxY || minZ > maxZ) {
            return false;
        }
        int x0 = Mth.floor(minX);
        int y0 = Mth.floor(minY);
        int z0 = Mth.floor(minZ);
        int x1 = Mth.floor(maxX);
        int y1 = Mth.floor(maxY);
        int z1 = Mth.floor(maxZ);
        CollisionContext collisionContext = supportMode ? CollisionContext.of(player) : null;
        double supportFloorY = minY - 0.01D;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                if (level.getChunkSource().getChunkNow(x >> 4, z >> 4) == null) {
                    continue;
                }
                for (int y = y0; y <= y1; y++) {
                    cursor.set(x, y, z);
                    BlockState state = level.getBlockState(cursor);
                    if (supportMode) {
                        VoxelShape shape = state.getCollisionShape(level, cursor, collisionContext);
                        if (shape.isEmpty() || cursor.getY() + shape.max(Direction.Axis.Y) < supportFloorY) {
                            continue;
                        }
                        if (isCushioningSupportState(state)) {
                            return true;
                        }
                    } else if (isCushioningInsideState(state)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean isSupportPosCushioning(ServerLevel level, BlockPos pos) {
        if (pos == null || level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null) {
            return false;
        }
        return isCushioningSupportState(level.getBlockState(pos));
    }

    static boolean isCushioningSupportState(BlockState state) {
        if (state == null || state.isAir()) {
            return false;
        }
        Block block = state.getBlock();
        BlockClassMeta meta = BLOCK_META.get(block.getClass());
        boolean vanillaSupport = block instanceof SlimeBlock
                || block instanceof HayBlock
                || block instanceof BedBlock
                || block instanceof HoneyBlock
                || block instanceof PowderSnowBlock
                || block instanceof ScaffoldingBlock;
        boolean vanillaInside = isVanillaInsideBlock(block);
        boolean bedTag = state.is(BlockTags.BEDS);
        boolean climbableTag = state.is(BlockTags.CLIMBABLE);
        ResourceLocation key = BuiltInRegistries.BLOCK.getKey(block);
        String blockId = key == null ? "" : key.toString();
        int fallenLayers = meta.isFallenLeaves() ? readIntProperty(state, "layers", 0) : 0;
        boolean aloeWet = meta.isAloeGel() && readBoolProperty(state, "wet", false);
        return FallCushionRules.isCushioningSupport(
                vanillaSupport,
                vanillaInside,
                bedTag,
                climbableTag,
                meta.overridesFallOn(),
                meta.hierarchyClassNames(),
                blockId,
                fallenLayers,
                aloeWet);
    }

    static boolean isCushioningInsideState(BlockState state) {
        if (state == null || state.isAir()) {
            return false;
        }
        Block block = state.getBlock();
        BlockClassMeta meta = BLOCK_META.get(block.getClass());
        boolean vanillaInside = isVanillaInsideBlock(block);
        boolean climbableTag = state.is(BlockTags.CLIMBABLE);
        boolean hasFluid = !state.getFluidState().isEmpty();
        int fallenLayers = meta.isFallenLeaves() ? readIntProperty(state, "layers", 0) : 0;
        boolean aloeWet = meta.isAloeGel() && readBoolProperty(state, "wet", false);
        return FallCushionRules.isCushioningInside(
                vanillaInside,
                climbableTag,
                hasFluid,
                meta.hierarchyClassNames(),
                fallenLayers,
                aloeWet);
    }

    private static boolean isVanillaInsideBlock(Block block) {
        return block instanceof WebBlock
                || block instanceof SweetBerryBushBlock
                || block instanceof PowderSnowBlock
                || block instanceof HoneyBlock
                || block instanceof ScaffoldingBlock;
    }

    private static int readIntProperty(BlockState state, String propName, int fallback) {
        for (Property<?> property : state.getProperties()) {
            if (property instanceof IntegerProperty intProp && propName.equals(intProp.getName())) {
                return state.getValue(intProp);
            }
        }
        return fallback;
    }

    private static boolean readBoolProperty(BlockState state, String propName, boolean fallback) {
        for (Property<?> property : state.getProperties()) {
            if (property instanceof BooleanProperty boolProp && propName.equals(boolProp.getName())) {
                return state.getValue(boolProp);
            }
        }
        return fallback;
    }

    /** 惰性内部类：仅在加载了 {@code sable} 时触达，避免缺模组类加载异常。 */
    private static final class SableBridge {
        private SableBridge() {
        }

        static boolean isTouchingAirCushion(ServerPlayer player) {
            SubLevelAccess subLevel = resolveSubLevel(player);
            if (subLevel == null) {
                return false;
            }
            AABB body = player.getBoundingBox();
            return scanTransformedCorners(player.serverLevel(), player, subLevel,
                    body.minX + EPS, body.minY + EPS, body.minZ + EPS,
                    body.maxX - EPS, body.maxY - EPS, body.maxZ - EPS,
                    false);
        }

        static boolean isLandingOnCushion(ServerPlayer player) {
            SubLevelAccess subLevel = resolveSubLevel(player);
            if (subLevel == null) {
                return false;
            }
            AABB body = player.getBoundingBox();
            return scanTransformedCorners(player.serverLevel(), player, subLevel,
                    body.minX + EPS, body.minY - FallCushionRules.SUPPORT_SCAN_DEPTH, body.minZ + EPS,
                    body.maxX - EPS, body.minY - JUST_BELOW_FEET, body.maxZ - EPS,
                    true);
        }

        private static SubLevelAccess resolveSubLevel(ServerPlayer player) {
            SubLevelAccess subLevel = SableCompanion.INSTANCE.getTrackingOrVehicleSubLevel(player);
            if (subLevel != null) {
                return subLevel;
            }
            return SableCompanion.INSTANCE.getContaining(player.serverLevel(), player.blockPosition());
        }

        private static boolean scanTransformedCorners(
                ServerLevel level,
                ServerPlayer player,
                SubLevelAccess subLevel,
                double minX, double minY, double minZ,
                double maxX, double maxY, double maxZ,
                boolean supportMode) {
            if (minX > maxX || minY > maxY || minZ > maxZ) {
                return false;
            }
            double[] xs = {minX, maxX};
            double[] ys = {minY, maxY};
            double[] zs = {minZ, maxZ};
            double pMinX = Double.POSITIVE_INFINITY;
            double pMinY = Double.POSITIVE_INFINITY;
            double pMinZ = Double.POSITIVE_INFINITY;
            double pMaxX = Double.NEGATIVE_INFINITY;
            double pMaxY = Double.NEGATIVE_INFINITY;
            double pMaxZ = Double.NEGATIVE_INFINITY;
            Vector3d scratch = new Vector3d();
            var pose = subLevel.logicalPose();
            for (double x : xs) {
                for (double y : ys) {
                    for (double z : zs) {
                        pose.transformPositionInverse(scratch.set(x, y, z), scratch);
                        if (!Double.isFinite(scratch.x) || !Double.isFinite(scratch.y) || !Double.isFinite(scratch.z)) {
                            return false;
                        }
                        if (scratch.x < pMinX) pMinX = scratch.x;
                        if (scratch.y < pMinY) pMinY = scratch.y;
                        if (scratch.z < pMinZ) pMinZ = scratch.z;
                        if (scratch.x > pMaxX) pMaxX = scratch.x;
                        if (scratch.y > pMaxY) pMaxY = scratch.y;
                        if (scratch.z > pMaxZ) pMaxZ = scratch.z;
                    }
                }
            }
            return scanBox(level, player, pMinX, pMinY, pMinZ, pMaxX, pMaxY, pMaxZ, supportMode);
        }
    }

    /** 惰性内部类：接入 {@code createfirefightingadd} 的消防滑杆免疫坠落伤害判定。 */
    private static final class FirePoleBridge {
        private static final MethodHandle IS_NEAR_FIRE_POLE = resolveHandle();

        private FirePoleBridge() {
        }

        private static MethodHandle resolveHandle() {
            if (!ModList.get().isLoaded("createfirefightingadd")) {
                return null;
            }
            try {
                Class<?> handler = Class.forName(
                        "com.mikoalopex.createfirefightingadd.content.blocks.fire_pole.FirePoleHandler");
                return MethodHandles.publicLookup().findStatic(
                        handler,
                        "isNearFirePole",
                        MethodType.methodType(boolean.class, LivingEntity.class));
            } catch (Throwable ignored) {
                return null;
            }
        }

        static boolean isNearFirePole(ServerPlayer player) {
            if (IS_NEAR_FIRE_POLE == null) {
                return false;
            }
            try {
                return (boolean) IS_NEAR_FIRE_POLE.invokeExact((LivingEntity) player);
            } catch (Throwable ignored) {
                return false;
            }
        }
    }
}
