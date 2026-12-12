package dimblend.experience.gametest;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;

import dimblend.experience.compat.create.KineticComponentScan;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.HashSet;
import java.util.List;
import java.util.function.Predicate;

/**
 * F2 连通扫描运行时验证（{@link KineticComponentScan}）：simulated 便携引擎不在开发运行
 * 类路径上，这里用 Create 齿轮/创造马达作“引擎”替身，锁定引擎互斥依赖的两件事——
 * 零转速静置时按 Create 连接规则判连通（新需求），以及通电离合器在静置/运转两种状态下
 * 都隔断两侧（避免误拆玩家有意隔开的引擎）。同时验证 {@code RotationPropagatorInvoker}
 * 静态 invoker 织入成功（未织入会抛 AssertionError）。
 *
 * <p>另验证 {@code scanComponent} 的 forbidden 半边（物理转向架互斥的扫描基础）：
 * 同一分量里出现的 forbidden 必须被记录，且<b>不得截断 BFS</b>——它后面若还有别的
 * “引擎”，那些引擎同样要被收进 {@code matched}（否则整网全毁会漏掉老引擎）。
 * 真正的 {@code simurail:physics_bogey} 夹具见 {@code SimurailBogeyInteractionGameTests}。</p>
 *
 * <p><b>禁止块替身的选型纪律</b>：{@code scanComponent} 先把<b>起点自身</b>算进
 * forbidden，所以“对端禁止块不该算进来”的用例必须让禁止块与起点异型（这里用
 * {@code COGWHEEL} 当引擎替身、{@code SHAFT} 当禁止块替身）；两个用例都用齿轮做对端是
 * 恒红/恒绿的假断言。每个 {@code expectedForbidden=false} 用例都配了“接上就报 true”的
 * 对照组，防止“扫不到”被当成“隔断”。</p>
 *
 * <p>布局沿 X 轴一字排开：{@code LEFT - MID - RIGHT}，y=1 z=1；模板复用
 * {@code item_drain_refill}（3×3×3 空平台）。仅 Create 在场时注册。</p>
 */
@GameTestHolder("dimblend_experience")
@PrefixGameTestTemplate(false)
public final class KineticComponentScanGameTests {

    private static final BlockPos LEFT = new BlockPos(0, 1, 1);
    private static final BlockPos MID = new BlockPos(1, 1, 1);
    private static final BlockPos RIGHT = new BlockPos(2, 1, 1);
    private static final BlockPos ABOVE_MID = new BlockPos(1, 2, 1);

    private KineticComponentScanGameTests() {
    }

    @GameTest(template = "item_drain_refill", templateNamespace = "dimblend_experience", timeoutTicks = 100)
    public static void idleShaftLinksBothEnds(GameTestHelper helper) {
        placeCogs(helper);
        helper.setBlock(MID, axisX(AllBlocks.SHAFT.get().defaultBlockState()));
        helper.runAfterDelay(2, () -> {
            assertIdle(helper);
            assertScan(helper, LEFT, 2, "idle shaft must link both cogwheels (speed 0 still counts)");
            helper.succeed();
        });
    }

    @GameTest(template = "item_drain_refill", templateNamespace = "dimblend_experience", timeoutTicks = 100)
    public static void idleGapSeparates(GameTestHelper helper) {
        placeCogs(helper);
        helper.runAfterDelay(2, () -> {
            assertScan(helper, LEFT, 1, "cogwheels with an air gap must not be linked");
            helper.succeed();
        });
    }

    @GameTest(template = "item_drain_refill", templateNamespace = "dimblend_experience", timeoutTicks = 100)
    public static void idleUnpoweredClutchLinks(GameTestHelper helper) {
        placeCogs(helper);
        helper.setBlock(MID, clutch(false));
        helper.runAfterDelay(2, () -> {
            assertIdle(helper);
            assertScan(helper, LEFT, 2, "idle unpowered clutch must link both sides");
            helper.succeed();
        });
    }

    @GameTest(template = "item_drain_refill", templateNamespace = "dimblend_experience", timeoutTicks = 100)
    public static void idlePoweredClutchSeparates(GameTestHelper helper) {
        placeCogs(helper);
        helper.setBlock(ABOVE_MID, Blocks.REDSTONE_BLOCK.defaultBlockState());
        helper.setBlock(MID, clutch(true));
        helper.runAfterDelay(2, () -> {
            assertIdle(helper);
            helper.assertBlockProperty(MID, BlockStateProperties.POWERED, true);
            // Create 对无源离合器一律判连通；此处锁定扫描按运转语义隔断
            assertScan(helper, LEFT, 1, "idle powered clutch must separate the left side");
            assertScan(helper, RIGHT, 1, "idle powered clutch must separate the right side");
            helper.succeed();
        });
    }

    @GameTest(template = "item_drain_refill", templateNamespace = "dimblend_experience", timeoutTicks = 100)
    public static void runningUnpoweredClutchLinks(GameTestHelper helper) {
        placeRunningLine(helper, false);
        helper.runAfterDelay(10, () -> {
            helper.assertTrue(speedAt(helper, RIGHT) != 0, "precondition: motor must drive the cogwheel");
            assertScan(helper, LEFT, 2, "running unpowered clutch must link motor and cogwheel");
            helper.succeed();
        });
    }

    @GameTest(template = "item_drain_refill", templateNamespace = "dimblend_experience", timeoutTicks = 100)
    public static void runningPoweredClutchSeparates(GameTestHelper helper) {
        placeRunningLine(helper, true);
        helper.runAfterDelay(10, () -> {
            KineticBlockEntity clutch = kinetic(helper, MID);
            helper.assertTrue(clutch.hasSource(), "precondition: clutch must be sourced by the motor");
            helper.assertTrue(speedAt(helper, RIGHT) == 0, "precondition: powered clutch must not drive the cogwheel");
            assertScan(helper, LEFT, 1, "running powered clutch must separate motor from cogwheel");
            assertScan(helper, RIGHT, 1, "running powered clutch must separate cogwheel from motor");
            helper.succeed();
        });
    }

    @GameTest(template = "item_drain_refill", templateNamespace = "dimblend_experience", timeoutTicks = 100)
    public static void loneMarkerNextToForbiddenNodeIsDetected(GameTestHelper helper) {
        // 规则 1 的单引擎形状：一台“引擎”+ 一个禁止块，分量里只有一条连接也要判出来
        helper.setBlock(LEFT, axisX(AllBlocks.COGWHEEL.get().defaultBlockState()));
        helper.setBlock(MID, axisX(AllBlocks.SHAFT.get().defaultBlockState()));
        helper.runAfterDelay(2, () -> {
            assertScan(helper, LEFT, 1, true, SHAFT,
                    "a lone marker connected to a forbidden node must report hasForbidden");
            helper.succeed();
        });
    }

    @GameTest(template = "item_drain_refill", templateNamespace = "dimblend_experience", timeoutTicks = 100)
    public static void forbiddenNodeInTheMiddleDoesNotStopTheScan(GameTestHelper helper) {
        placeCogs(helper);
        helper.setBlock(MID, axisX(AllBlocks.SHAFT.get().defaultBlockState()));
        helper.runAfterDelay(2, () -> {
            // 传动杆（中间节点）当禁止块替身：扫到它之后必须继续走完整个分量，
            // 否则“整网全毁”会漏掉对端那台老引擎
            assertScan(helper, LEFT, 2, true, SHAFT,
                    "a forbidden node in the middle must not truncate the BFS (both cogwheels must be matched)");
            helper.succeed();
        });
    }

    @GameTest(template = "item_drain_refill", templateNamespace = "dimblend_experience", timeoutTicks = 100)
    public static void forbiddenNodeBehindAirIsIgnored(GameTestHelper helper) {
        // 禁止块替身必须与扫描起点<b>异型</b>：BFS 先判起点自身，起点同型会让 hasForbidden 恒真
        //（原版这两个用例把对端齿轮当禁止块替身，起点也是齿轮，于是恒红——见类注释）。
        helper.setBlock(LEFT, axisX(AllBlocks.COGWHEEL.get().defaultBlockState()));
        helper.setBlock(RIGHT, axisX(AllBlocks.SHAFT.get().defaultBlockState()));
        helper.runAfterDelay(2, () -> {
            // 空气隔断：对端传动杆不是同一分量，禁止块不该被算进来
            assertScan(helper, LEFT, 1, false, SHAFT,
                    "a forbidden node across an air gap is not in the component");
            // 对照组：同一布局补一块<b>非 SHAFT</b> 的中继把两端接上，禁止块必须立刻进入分量
            //（证明上面判的是“隔断”，不是“根本扫不到”）。中继若也用 SHAFT，那么 hasForbidden
            // 在 MID 处就已经为真——对端传动杆到底有没有被扫到就完全没被验证（Sol/low R2 #6）。
            // 选 COGWHEEL：{@code AbstractShaftBlock#hasShaftTowards} 是 {@code face.getAxis() == AXIS}，
            // 轴对齐的齿轮与两侧沿 X 直连（{@code RotationPropagator#getRotationSpeedModifier:64-81}），
            // 齿轮同时是 MARKER 替身，故分量内命中数变 2。
            helper.setBlock(MID, axisX(AllBlocks.COGWHEEL.get().defaultBlockState()));
            assertScan(helper, LEFT, 2, true, SHAFT,
                    "the same layout must report hasForbidden once a cogwheel bridges the gap");
            helper.succeed();
        });
    }

    @GameTest(template = "item_drain_refill", templateNamespace = "dimblend_experience", timeoutTicks = 100)
    public static void forbiddenNodeBehindPoweredClutchIsIgnored(GameTestHelper helper) {
        helper.setBlock(LEFT, axisX(AllBlocks.COGWHEEL.get().defaultBlockState()));
        helper.setBlock(ABOVE_MID, Blocks.REDSTONE_BLOCK.defaultBlockState());
        helper.setBlock(MID, clutch(true));
        helper.setBlock(RIGHT, axisX(AllBlocks.SHAFT.get().defaultBlockState()));
        helper.runAfterDelay(2, () -> {
            assertIdle(helper);
            helper.assertBlockProperty(MID, BlockStateProperties.POWERED, true);
            // 通电离合器隔断两侧（静置语义见 KineticComponentScan 注释）：对端禁止块不算同网
            assertScan(helper, LEFT, 1, false, SHAFT,
                    "a forbidden node behind a powered clutch is not in the component");
            // 对照组：撤掉红石并把离合器断电，同一布局必须报 hasForbidden
            //（断电后 Create 语义是“两侧连通”，扫描要如实反映）
            helper.setBlock(ABOVE_MID, Blocks.AIR.defaultBlockState());
            helper.setBlock(MID, clutch(false));
            helper.assertBlockProperty(MID, BlockStateProperties.POWERED, false);
            assertScan(helper, LEFT, 1, true, SHAFT,
                    "an unpowered clutch must link the forbidden shaft into the component");
            helper.succeed();
        });
    }

    private static void placeCogs(GameTestHelper helper) {
        BlockState cog = axisX(AllBlocks.COGWHEEL.get().defaultBlockState());
        helper.setBlock(LEFT, cog);
        helper.setBlock(RIGHT, cog);
    }

    private static void placeRunningLine(GameTestHelper helper, boolean powered) {
        if (powered) {
            helper.setBlock(ABOVE_MID, Blocks.REDSTONE_BLOCK.defaultBlockState());
        }
        helper.setBlock(LEFT, AllBlocks.CREATIVE_MOTOR.get().defaultBlockState()
                .setValue(BlockStateProperties.FACING, Direction.EAST));
        helper.setBlock(MID, clutch(powered));
        helper.setBlock(RIGHT, axisX(AllBlocks.COGWHEEL.get().defaultBlockState()));
    }

    private static BlockState clutch(boolean powered) {
        return axisX(AllBlocks.CLUTCH.get().defaultBlockState()).setValue(BlockStateProperties.POWERED, powered);
    }

    private static BlockState axisX(BlockState state) {
        return state.setValue(BlockStateProperties.AXIS, Direction.Axis.X);
    }

    /** “引擎”替身：齿轮与创造马达。 */
    private static final Predicate<BlockState> MARKER = state ->
            state.is(AllBlocks.COGWHEEL.get()) || state.is(AllBlocks.CREATIVE_MOTOR.get());

    /** “物理转向架”替身：“引擎”对端的传动杆（{@code loneMarkerNextToForbiddenNodeIsDetected} 等）。 */
    private static final Predicate<BlockState> SHAFT = state -> state.is(AllBlocks.SHAFT.get());

    private static void assertScan(GameTestHelper helper, BlockPos rel, int expected, String message) {
        List<BlockPos> found = KineticComponentScan.collectMatching(
                helper.getLevel(), helper.absolutePos(rel), new HashSet<>(), MARKER);
        helper.assertTrue(found.size() == expected, message + " (expected " + expected + ", got " + found.size() + ")");
    }

    /** 同时核对 matched 数量与 forbidden 标记（{@code scanComponent} 的两个输出）。 */
    private static void assertScan(GameTestHelper helper, BlockPos rel, int expected, boolean expectedForbidden,
                                  Predicate<BlockState> forbidden, String message) {
        // 结构性前提：禁止块替身不能与扫描起点同型。BFS 会把起点自己也算进 forbidden，
        // 否则 expectedForbidden=false 的用例永远红、true 的用例永远绿（P2 复盘）。
        BlockState origin = helper.getLevel().getBlockState(helper.absolutePos(rel));
        helper.assertTrue(!forbidden.test(origin),
                "test bug: the forbidden predicate must not match the scan origin at " + rel);
        KineticComponentScan.ScanResult result = KineticComponentScan.scanComponent(
                helper.getLevel(), helper.absolutePos(rel), new HashSet<>(), MARKER, forbidden);
        helper.assertTrue(result.matched().size() == expected,
                message + " (expected " + expected + " matched, got " + result.matched().size() + ")");
        helper.assertTrue(result.hasForbidden() == expectedForbidden,
                message + " (expected hasForbidden=" + expectedForbidden + ", got " + result.hasForbidden() + ")");
    }

    private static void assertIdle(GameTestHelper helper) {
        helper.assertTrue(speedAt(helper, LEFT) == 0 && speedAt(helper, RIGHT) == 0,
                "precondition: network must be idle (speed 0)");
    }

    private static float speedAt(GameTestHelper helper, BlockPos rel) {
        return kinetic(helper, rel).getSpeed();
    }

    private static KineticBlockEntity kinetic(GameTestHelper helper, BlockPos rel) {
        if (helper.getBlockEntity(rel) instanceof KineticBlockEntity be) {
            return be;
        }
        throw new IllegalStateException("no kinetic block entity at " + rel);
    }
}
