package dimblend.experience.gametest;

import java.util.List;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.fluids.drain.ItemDrainBlockEntity;

import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dimblend.api.RegionLanes;
import dimblend.experience.compat.create.ItemDrainGrowthBoost;
import dimblend.experience.compat.grapes.GrapeRegionRules;
import dimblend.experience.exploration.RotatingGrowthRegion;
import dimblend.experience.exploration.VoidGrowthRules;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;

/**
 * Sable 载具路径的葡萄区带规则：结构停在 surface 带时金葡萄的自然生长与骨粉判定放行，
 * 把同一结构平移到 end / nether 带后两者同时收紧（金葡萄只认 surface / underground）。
 * 金葡萄作物挂在棚架下方、并非直接种在耕地上方，按 2026-12-16「仅耕地上方作物可催熟」
 * 口径，分液池在所有区带都必须保持停走。
 *
 * <p>引用 Sable + Create 类，不加 {@code @GameTestHolder}：只由 {@code DimBlend} 在
 * dimblend / sable / kaleidoscope_tavern / create 都在场时显式注册。</p>
 */
@PrefixGameTestTemplate(false)
public final class SableGrapeRegionGameTests {

    /** 装配落点：{@code -PwithChassis} 预设下落在 surface 带内。 */
    private static final BlockPos WORLD = new BlockPos(512, 240, 128);
    /** 目标带搜索半径（区域数），两侧各扫这么多；区带按种子抽取，64 个区域内必能碰到 end / nether。 */
    private static final int SEARCH_REGIONS = 64;

    @GameTest(template = "empty", templateNamespace = "dimblend_chassis", batch = "sable_grape_region",
            timeoutTicks = 100)
    public static void goldGrapesFollowMovingPlot(GameTestHelper helper) {
        if (!ModList.get().isLoaded("sable") || !ModList.get().isLoaded("create")
                || !ModList.get().isLoaded("kaleidoscope_tavern")) {
            helper.succeed();
            return;
        }
        ServerLevel level = helper.getLevel().getServer().getLevel(
                ResourceKey.create(Registries.DIMENSION, VoidGrowthRules.ROTATING_DIMENSION));
        helper.assertTrue(level != null, "The chassis fixture must supply dimblend:rotating");
        int bandSize = RegionLanes.bandSize(level);
        helper.assertTrue(bandSize > 0, "Expected a band size in dimblend:rotating");

        // 先加载装配区块：未加载区块的 isEmptyBlock 恒答空气，断言会白过
        level.getChunk(WORLD.getX() >> 4, WORLD.getZ() >> 4);
        // 区带号相对起算，不假定装配点就在 0 号区域
        int startRegion = RegionLanes.regionOfBlockX(level, WORLD.getX());
        helper.assertTrue("surface".equals(RegionLanes.laneName(level, startRegion)),
                "Expected the assembly site in the surface lane, got " + RegionLanes.laneName(level, startRegion));
        int endRegion = findRegion(level, "end", startRegion);
        int netherRegion = findRegion(level, "nether", startRegion);
        helper.assertTrue(endRegion != Integer.MIN_VALUE, "Expected an end band in the rotating fixture");
        helper.assertTrue(netherRegion != Integer.MIN_VALUE, "Expected a nether band in the rotating fixture");

        helper.assertTrue(level.isEmptyBlock(WORLD), "Assembly site must be clear");
        level.setBlockAndUpdate(WORLD, Blocks.STONE.defaultBlockState());
        var car = SubLevelAssemblyHelper.assembleBlocks(level, WORLD, List.of(WORLD),
                new BoundingBox3i(WORLD, WORLD));
        helper.assertTrue(car != null, "Stone anchor must assemble");
        try {
            BlockPos anchor = BlockPos.containing(car.logicalPose().transformPositionInverse(WORLD.getCenter()));
            helper.assertTrue(level.getBlockState(anchor).is(Blocks.STONE), "Expected stone in the plot");
            BlockPos trellis = anchor.below();
            BlockPos crop = trellis.below();
            BlockPos drainPos = crop.east();
            level.setBlockAndUpdate(trellis, grape("gold_grapevine_trellis").setValue(BlockStateProperties.AGE_3, 3));
            level.setBlockAndUpdate(crop, grape("gold_grape_crop"));
            level.setBlockAndUpdate(drainPos, AllBlocks.ITEM_DRAIN.get().defaultBlockState());
            var drain = (ItemDrainBlockEntity) level.getBlockEntity(drainPos);
            helper.assertTrue(drain != null, "Item drain must exist at plot position " + drainPos);
            ItemDrainGrowthBoost.State growth = ((ItemDrainGrowthBoost.HasState) drain).dimblend$growthState();
            RigidBodyHandle handle = RigidBodyHandle.of(car);
            helper.assertTrue(handle != null && handle.isValid(), "Assembled plot must have a live physics handle");

            assertGrapeConsumers(helper, level, trellis, crop, "surface", true);
            // 金葡萄作物挂在棚架下方（非直接种在耕地上方）：按「仅耕地上方作物可催熟」口径，
            // 即使 surface 带 isValidBonemealTarget 放行，分液池仍必须停走。
            assertDrainArms(helper, level, drain, growth, "surface", false);

            movePlot(handle, car, endRegion - startRegion, bandSize);
            assertGrapeConsumers(helper, level, trellis, crop, "end", false);
            // end 带不是下界群系，ItemDrainNetherEvaporation 不参与；停走由非耕地口径与区带收紧共同保证
            assertDrainArms(helper, level, drain, growth, "end", false);

            movePlot(handle, car, netherRegion - endRegion, bandSize);
            assertGrapeConsumers(helper, level, trellis, crop, "nether", false);
            assertDrainArms(helper, level, drain, growth, "nether", false);

            car.markRemoved();
        } catch (RuntimeException | Error failure) {
            car.markRemoved();
            throw failure;
        }
        // 同 ChassisWorldAnchorGameTests:436-437：等 Sable 的 processSubLevelRemovals 收尾再进下一批
        helper.runAfterDelay(5, helper::succeed);
    }

    /** 金葡萄的全部消费端：区带名、{@link GrapeRegionRules} 的适宜判定、{@code CropGrowEvent} 与作物骨粉目标判定。 */
    private static void assertGrapeConsumers(GameTestHelper helper, ServerLevel level, BlockPos trellis, BlockPos crop,
            String lane, boolean grows) {
        assertLane(helper, level, trellis, lane);
        assertGrape(helper, level, trellis, "gold_grapevine_trellis", lane, grows);
        assertGrape(helper, level, crop, "gold_grape_crop", lane, grows);
        BlockState cropState = level.getBlockState(crop);
        helper.assertTrue(((BonemealableBlock) cropState.getBlock())
                        .isValidBonemealTarget(level, crop, cropState) == grows,
                "gold_grape_crop isValidBonemealTarget in the " + lane + " lane should be " + grows);
    }

    private static void assertLane(GameTestHelper helper, ServerLevel level, BlockPos plotPos, String expected) {
        String actual = RotatingGrowthRegion.laneAt(level, plotPos);
        helper.assertTrue(expected.equals(actual),
                "RotatingGrowthRegion.laneAt at plot position " + plotPos + " should be " + expected + ", got " + actual);
    }

    private static void assertGrape(GameTestHelper helper, ServerLevel level, BlockPos pos, String id, String lane,
            boolean grows) {
        BlockState state = level.getBlockState(pos);
        helper.assertTrue(state.is(grape(id).getBlock()),
                "Expected " + id + " at plot position " + pos + " in the " + lane + " lane");
        helper.assertTrue(GrapeRegionRules.isUnsuitable(level, pos, state) == !grows,
                "GrapeRegionRules.isUnsuitable at plot position " + pos + " in the " + lane + " lane should be "
                        + !grows);
        helper.assertTrue(CommonHooks.canCropGrow(level, pos, state, true) == grows,
                "CommonHooks.canCropGrow at plot position " + pos + " in the " + lane + " lane should be " + grows);
    }

    /** 分液池催熟：有候选才上弦，无候选保持停走；每轮从 0 起算，只看这一拍的结果。 */
    private static void assertDrainArms(GameTestHelper helper, ServerLevel level, ItemDrainBlockEntity drain,
            ItemDrainGrowthBoost.State growth, String lane, boolean arms) {
        growth.countdown = 0;
        ItemDrainGrowthBoost.tick(level, drain, growth);
        if (arms) {
            helper.assertTrue(growth.countdown > 0,
                    "Drain must wind up on gold grapes in the " + lane + " lane, countdown " + growth.countdown);
        } else {
            helper.assertTrue(growth.countdown == 0,
                    "Drain must stay disarmed on gold grapes in the " + lane + " lane, countdown " + growth.countdown);
        }
    }

    /** 把结构整体沿世界 X 平移 {@code regionDelta} 个区域宽。 */
    private static void movePlot(RigidBodyHandle handle, ServerSubLevel car, int regionDelta, int bandSize) {
        handle.teleport(new Vector3d(car.logicalPose().position()).add(regionDelta * (double) bandSize, 0.0D, 0.0D),
                car.logicalPose().orientation());
    }

    /** 从 {@code startRegion} 向两侧找第一个指定 lane 的区域号；找不到返回 {@link Integer#MIN_VALUE}。 */
    private static int findRegion(ServerLevel level, String lane, int startRegion) {
        for (int offset = 1; offset <= SEARCH_REGIONS; offset++) {
            if (lane.equals(RegionLanes.laneName(level, startRegion + offset))) {
                return startRegion + offset;
            }
            if (lane.equals(RegionLanes.laneName(level, startRegion - offset))) {
                return startRegion - offset;
            }
        }
        return Integer.MIN_VALUE;
    }

    private static BlockState grape(String path) {
        return BuiltInRegistries.BLOCK.getOptional(ResourceLocation.fromNamespaceAndPath("kaleidoscope_tavern", path))
                .orElseThrow().defaultBlockState();
    }

    private SableGrapeRegionGameTests() {
    }
}
