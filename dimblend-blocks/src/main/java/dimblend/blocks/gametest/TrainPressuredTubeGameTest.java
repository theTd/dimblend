package dimblend.blocks.gametest;

import java.util.List;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.decoration.bracket.BracketBlock;
import com.simibubi.create.content.decoration.bracket.BracketedBlockEntityBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;

import dimblend.blocks.compat.rail.TrainPressuredTubeBlock;
import dimblend.blocks.compat.rail.TrainTubeBracketRules;
import dimblend.blocks.compat.rail.TrainTubeFluidHandler;
import dimblend.blocks.compat.rail.TrainTubeNetworkManager;
import dimblend.blocks.compat.rail.TrainTubeNetworkMath;
import dimblend.blocks.compat.rail.TrainTubes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * 列车加压管道的混液自毁 GameTest（锁定判定 #2 的服务端半边）。
 *
 * <p>单测 {@code TrainTubeNetworkMathTest} 只钉住 {@code shouldSelfDestruct} 这个纯函数；
 * 这里跑真正的世界路径：{@link TrainTubeFluidHandler#fill} → {@link TrainTubeNetworkMath} →
 * {@link TrainPressuredTubeBlock#destroyForMixedFluid} → {@code onRemove} 的支架掉落抑制
 * （{@code bracketDropSuppression}）→ 下一 tick 的 {@code flushPending} 清池。</p>
 *
 * <p><b>两条用例分别钉住换液规则的两个阶段</b>：</p>
 * <ul>
 *   <li>{@code SIMULATE} 必须"看起来能灌进去"（返回正数）但<b>绝不</b>破坏管道——否则 Create 的
 *       {@code FluidNetwork} 会在一次正常的换液尝试里把泵和管子一起拆掉；</li>
 *   <li>{@code EXECUTE} 才是真正的自毁：{@code fill} 返回 0、管道本体变空气、<b>支架与管道都不掉落
 *       成物品</b>（否则"灌错流体"就成了免费拆支架的玩法），且整条分量的池在 {@code flushPending}
 *       之后被清空。</li>
 * </ul>
 *
 * <p><b>为什么直接 new {@link TrainTubeFluidHandler} 而不走 {@code Capabilities.FluidHandler.BLOCK}</b>：
 * {@link dimblend.blocks.compat.rail.TrainPressuredTubeBlockEntity#fluidHandlerFor} 只在"该面连接位为真、且邻居是朝同轴的高压水泵"
 * （{@code TrainTubes.HIGH_PRESSURE_PUMP}，消防模组那台）时暴露接口。本模板是空的世界空间，也不该为了
 * 这个用例把消防模组拉进测试前置；被测规则在 handler 里，因此直接用生产构造器建接口。</p>
 *
 * <p><b>三格直管</b>：{@link TrainTubeBracketRules#canHaveBracket} 只允许直管挂支架（Create 的
 * {@code FluidPropagator#getStraightPipeAxis} 口径），所以支架用例把管子摆成
 * {@code (dx-1) (dx) (dx+1)} 一行，中间那格连接位 EAST+WEST 才是直管。</p>
 */
@PrefixGameTestTemplate(false)
public final class TrainPressuredTubeGameTest {

    /** 测试体中心格（与 {@code WaterBucketLavaQuenchGameTest} 用同一个 9x5x9 模板坐标）。 */
    private static final BlockPos CENTER = new BlockPos(4, 1, 4);

    /** 灌入量刻意大于 100 mB 的池容量：验证面是"接受量按池容量截断"，而不是把 1000 全收下。 */
    private static final int FILL_MB = 1000;

    @GameTest(template = "empty_9x5x9", templateNamespace = "dimblend_blocks")
    public static void mixedFluidSimulateDoesNotDestroyTube(GameTestHelper helper) {
        clearWorkspace(helper);
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(CENTER);
        level.setBlock(pos, tubeState(true, true), Block.UPDATE_ALL);
        // run-gametest 的世界跨运行持久，同一坐标可能留着上一轮的液池：先按"拓扑变更"清一次，
        // 让本用例的起点确定是空池（否则下面的"灌满 100 mB 水"会读到一个混合态）。
        TrainTubeNetworkManager.onTopologyChanged(level, pos);

        IFluidHandler handler = new TrainTubeFluidHandler(level, pos);
        int accepted = handler.fill(new FluidStack(Fluids.WATER, FILL_MB), IFluidHandler.FluidAction.EXECUTE);
        helper.assertTrue(accepted == TrainTubeNetworkMath.CAPACITY_MB,
                "空管灌水应按池容量截断为 " + TrainTubeNetworkMath.CAPACITY_MB + " mB，实际 " + accepted);
        FluidStack filled = pool(level, pos);
        helper.assertTrue(!filled.isEmpty(), "EXECUTE 灌水之后池里必须有水，实际 " + filled);
        helper.assertTrue(filled.getFluid() == Fluids.WATER,
                "EXECUTE 灌水之后池里的流体必须是水，实际 " + filled.getFluid());
        helper.assertTrue(filled.getAmount() == TrainTubeNetworkMath.CAPACITY_MB,
                "EXECUTE 灌水之后池量应为 " + TrainTubeNetworkMath.CAPACITY_MB + "，实际 " + filled.getAmount());

        int simulated = handler.fill(new FluidStack(Fluids.LAVA, FILL_MB), IFluidHandler.FluidAction.SIMULATE);
        helper.assertTrue(simulated > 0,
                "SIMULATE 阶段换液必须返回正数（返回 0 会让 Create 的泵判定'灌不进去'并卡死），实际 " + simulated);

        BlockState state = level.getBlockState(pos);
        helper.assertTrue(state.is(TrainTubes.TUBE.get()),
                "SIMULATE 换液绝不能破坏管道，实际该格是 " + state);
        FluidStack afterSimulate = pool(level, pos);
        helper.assertTrue(afterSimulate.getFluid() == Fluids.WATER
                        && afterSimulate.getAmount() == TrainTubeNetworkMath.CAPACITY_MB,
                "SIMULATE 换液不得改动液池（水和 100 mB 都应保留），实际 " + afterSimulate);

        clearWorkspace(helper);
        helper.succeed();
    }

    @GameTest(template = "empty_9x5x9", templateNamespace = "dimblend_blocks")
    public static void mixedFluidExecuteDestroysTubeAndBracketWithoutDrops(GameTestHelper helper) {
        clearWorkspace(helper);
        ServerLevel level = helper.getLevel();
        BlockPos mid = helper.absolutePos(CENTER);
        level.setBlock(helper.absolutePos(CENTER.offset(-1, 0, 0)), tubeState(true, false), Block.UPDATE_ALL);
        level.setBlock(mid, tubeState(true, true), Block.UPDATE_ALL);
        level.setBlock(helper.absolutePos(CENTER.offset(1, 0, 0)), tubeState(false, true), Block.UPDATE_ALL);
        TrainTubeNetworkManager.onTopologyChanged(level, mid);

        // 支架挂到中间那格（唯一的三格直管中间位）。Create 的 BracketBlockItem#useOn 只认
        // FluidPipeBlock，本方块要靠自己的 useItemOn 接管，这里直接走同一条行为写入路径。
        BracketedBlockEntityBehaviour bracketBehaviour =
                BlockEntityBehaviour.get(level, mid, BracketedBlockEntityBehaviour.TYPE);
        helper.assertTrue(bracketBehaviour != null, "加压管道方块必须挂 BracketedBlockEntityBehaviour");
        if (bracketBehaviour == null) {
            clearWorkspace(helper);
            return;
        }
        helper.assertTrue(TrainTubeBracketRules.canHaveBracket(level.getBlockState(mid)),
                "三格直管的中间格必须是直管形状，实际 " + level.getBlockState(mid));
        BlockState bracketState = AllBlocks.METAL_BRACKET.get().defaultBlockState()
                .setValue(BracketBlock.TYPE, BracketBlock.BracketType.PIPE)
                .setValue(BracketBlock.FACING, Direction.UP)
                .setValue(BracketBlock.AXIS_ALONG_FIRST_COORDINATE,
                        TrainTubeBracketRules.axisAlongFirstCoordinate(Direction.Axis.X, Direction.UP));
        bracketBehaviour.applyBracket(bracketState);
        helper.assertTrue(bracketBehaviour.isBracketPresent()
                        && bracketState.equals(bracketBehaviour.getBracket()),
                "支架必须真的挂上去，否则'零掉落'断言测不到 bracketDropSuppression，实际 "
                        + bracketBehaviour.getBracket());

        IFluidHandler handler = new TrainTubeFluidHandler(level, mid);
        int water = handler.fill(new FluidStack(Fluids.WATER, FILL_MB), IFluidHandler.FluidAction.EXECUTE);
        helper.assertTrue(water == TrainTubeNetworkMath.CAPACITY_MB,
                "灌水应先占满 " + TrainTubeNetworkMath.CAPACITY_MB + " mB 的池，实际 " + water);
        helper.assertTrue(pool(level, mid).getFluid() == Fluids.WATER,
                "灌水之后池里必须是水，实际 " + pool(level, mid));

        int lava = handler.fill(new FluidStack(Fluids.LAVA, FILL_MB), IFluidHandler.FluidAction.EXECUTE);
        helper.assertTrue(lava == 0,
                "混液 EXECUTE 必须返回 0（这批液不落池），实际 " + lava);
        helper.assertTrue(level.getBlockState(mid).isAir(),
                "混液 EXECUTE 必须拆掉管道本体，实际该格是 " + level.getBlockState(mid));

        List<ItemEntity> drops = helper.getEntities(EntityType.ITEM);
        helper.assertTrue(drops.isEmpty(),
                "混液自毁不得掉落任何物品（管道本体与支架都不掉），实际 " + drops.size()
                        + " 个掉落：" + drops.stream().map(drop -> drop.getItem().toString()).toList());

        // onRemove 只 markPending，真正清池在 LevelTickEvent.Post → flushPending。
        helper.runAfterDelay(2, () -> {
            FluidStack cleared = pool(level, mid);
            helper.assertTrue(cleared.isEmpty() && cleared.getAmount() == 0,
                    "flushPending 之后整条分量的液池必须清空，实际 " + cleared);
            clearWorkspace(helper);
            helper.succeed();
        });
    }

    /** 一段管子的显式连接位（EAST/WEST 都占用 = 直管，只有一侧 = 端点，两者都没有 = 空管）。 */
    private static BlockState tubeState(boolean east, boolean west) {
        BlockState state = TrainTubes.TUBE.get().defaultBlockState()
                .setValue(PipeBlock.EAST, east)
                .setValue(PipeBlock.WEST, west);
        return TrainPressuredTubeBlock.derive(state);
    }

    private static FluidStack pool(ServerLevel level, BlockPos pos) {
        FluidStack stack = TrainTubeNetworkManager.pool(level, pos);
        return stack == null ? FluidStack.EMPTY : stack;
    }

    /** 9x5x9 空模板整体清成空气，避免上一轮失败留下的管道/支架污染本轮。 */
    private static void clearWorkspace(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                for (int dy = 0; dy <= 4; dy++) {
                    level.setBlock(helper.absolutePos(CENTER.offset(dx, dy, dz)),
                            Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                }
            }
        }
    }

    private TrainPressuredTubeGameTest() {
    }
}
