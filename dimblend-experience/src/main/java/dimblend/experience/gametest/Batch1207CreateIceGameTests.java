package dimblend.experience.gametest;

import com.simibubi.create.api.contraption.BlockMovementChecks;
import com.simibubi.create.foundation.utility.BlockHelper;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * 批次 1207 条目 5/6/7c 的 Create 专属 GameTest：自然冰不可被 contraption 吸走、
 * 钻机/机械手破坏自然冰一定放水（精准采集也一样）、脆冰被钻机破坏必须成空气。
 * 引用 Create 类型，仅 Create 在场时注册。
 */
@PrefixGameTestTemplate(false)
public final class Batch1207CreateIceGameTests {

    private static final BlockPos TEST_REL = new BlockPos(2, 2, 2);
    private static final ResourceLocation FRAGILE_ICE_ID = ResourceLocation.parse("dimblend_blocks:fragile_ice");

    @GameTest(template = "empty", templateNamespace = "dimblend_experience", timeoutTicks = 100,
            batch = "batch_1207")
    public static void contraptionCannotMoveNaturalIceButMovesPackedAndBlue(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(TEST_REL);
        helper.assertFalse(BlockMovementChecks.isMovementAllowed(Blocks.ICE.defaultBlockState(), level, pos),
                "natural ice must not be movable into a contraption");
        helper.assertTrue(BlockMovementChecks.isMovementAllowed(Blocks.PACKED_ICE.defaultBlockState(), level, pos),
                "packed ice must stay movable");
        helper.assertTrue(BlockMovementChecks.isMovementAllowed(Blocks.BLUE_ICE.defaultBlockState(), level, pos),
                "blue ice must stay movable");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "dimblend_experience", timeoutTicks = 100,
            batch = "batch_1207")
    public static void createDrillAlwaysMeltsNaturalIceAndLeavesFragileIceAsAir(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(TEST_REL);

        level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(pos, Blocks.ICE.defaultBlockState(), Block.UPDATE_ALL);
        BlockHelper.destroyBlockAs(level, pos, null, ItemStack.EMPTY, 0.0F, stack -> { });
        helper.assertTrue(level.getBlockState(pos).is(Blocks.WATER),
                "Create drill must leave water for natural ice even without silk touch");

        BlockPos packedPos = helper.absolutePos(TEST_REL.east());
        level.setBlock(packedPos, Blocks.PACKED_ICE.defaultBlockState(), Block.UPDATE_ALL);
        BlockHelper.destroyBlockAs(level, packedPos, null, ItemStack.EMPTY, 0.0F, stack -> { });
        helper.assertTrue(level.getBlockState(packedPos).isAir(),
                "Create drill without silk must leave packed ice as air");

        helper.assertTrue(BuiltInRegistries.BLOCK.containsKey(FRAGILE_ICE_ID),
                "fixture requires dimblend_blocks:fragile_ice in the dev runtime");
        Block fragileIce = BuiltInRegistries.BLOCK.get(FRAGILE_ICE_ID);
        BlockPos fragilePos = helper.absolutePos(TEST_REL.west());
        level.setBlock(fragilePos.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(fragilePos, fragileIce.defaultBlockState(), Block.UPDATE_ALL);
        BlockHelper.destroyBlockAs(level, fragilePos, null, ItemStack.EMPTY, 0.0F, stack -> { });
        helper.assertTrue(level.getBlockState(fragilePos).isAir(),
                "Create drill must leave fragile ice as air, never water");
        helper.succeed();
    }

    private Batch1207CreateIceGameTests() {
    }
}
