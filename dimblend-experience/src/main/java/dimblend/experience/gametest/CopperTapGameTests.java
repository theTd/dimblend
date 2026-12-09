package dimblend.experience.gametest;

import dimblend.experience.compat.water.WaterFluids;
import java.lang.reflect.Method;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LayeredCauldronBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * G · 20 铜龙头仅手动：{@code fluid:copper_tap} 断掉红石输入后的运行时织入检查。
 *
 * <p>上游（Create: Fluid 2.0.1/2.1.4，{@code CopperTapBlock}）把红石当第二条输入通道：
 * 放置时读 {@code hasNeighborSignal}、{@code neighborChanged} 排 1 tick 的 {@code scheduleTick}、
 * {@code tick} 里翻转 {@code POWERED/OPEN}，并在 {@code POWERED} 为真时拒绝手动操作。
 * {@link dimblend.experience.mixin.compat.fluid.CopperTapRedstoneMixin} 的全部价值都只在织入之后
 * 才成立，单测与启动冒烟都抓不到（AGENTS.md：单测不应用 mixin，不触发目标路径就不加载），
 * 所以这里逐条钉住「红石不再是输入」与「其余行为一条不少」。</p>
 *
 * <p><b>本类不引用任何 {@code com.adonis.fluid} 类</b>：龙头按 {@code fluid:copper_tap} 注册名查
 * {@code BuiltInRegistries.BLOCK}，属性用原版 {@code BlockStateProperties}，扳手用 {@code create:wrench}，
 * 唯一必须读的方块实体接口（{@code shouldDrip()}）走反射。这样 {@code @GameTestHolder} 可以无条件注册，
 * 不必改 {@code DimBlend}，Fluid 缺席时整类直接判定通过而不炸在类加载上（与
 * {@code PowderSnowBucketDrainGameTests} 同一口径）。dev 实例要带 Fluid：{@code -PwithFluid}。</p>
 */
@GameTestHolder("dimblend_experience")
@PrefixGameTestTemplate(false)
public final class CopperTapGameTests {

    private static final String BATCH = "copper_tap_redstone";

    private static final ResourceLocation COPPER_TAP_ID = ResourceLocation.parse("fluid:copper_tap");
    private static final ResourceLocation WRENCH_ID = ResourceLocation.parse("create:wrench");
    private static final ResourceLocation DEPOT_ID = ResourceLocation.parse("create:depot");
    private static final ResourceLocation TANK_ID = ResourceLocation.parse("create:fluid_tank");

    /**
     * 龙头本体。模板 {@code train_conduit} 是 7×7×7 的空体积（palette 只有 air、blocks 为空，
     * 放置时不覆写世界），所以 y=0 仍是测试世界的原地形，用例只依赖自己显式放下的方块。
     */
    private static final BlockPos TAP = new BlockPos(3, 2, 3);
    /** 龙头正下方：炼药锅/置物台目标位。 */
    private static final BlockPos BELOW = new BlockPos(3, 1, 3);
    /** 龙头北侧的流体源（含水铜格栅），也是默认朝向 SOUTH 时的依附面。 */
    private static final BlockPos SOURCE = TAP.north();

    private CopperTapGameTests() {
    }

    // ---------------------------------------------------------------- 门控与构造

    /**
     * Fluid 缺席（或 {@code fluid:copper_tap} 改名）时没有可验对象，直接通过（不是"验证过了"）。
     *
     * <p>用注册表探块而不是 {@code ModList}：改名与缺席都是「查不到就跳过」，不必维护 modid 名单。</p>
     */
    private static boolean skipWithoutTap(GameTestHelper helper) {
        if (tapBlock() != Blocks.AIR) {
            return false;
        }
        helper.succeed();
        return true;
    }

    /** Create 缺席（或 {@code create:wrench} 改名）时扳手相关用例无对象可验，直接通过。 */
    private static boolean skipWithoutWrench(GameTestHelper helper) {
        if (wrenchItem() != Items.AIR) {
            return false;
        }
        helper.succeed();
        return true;
    }

    private static Block tapBlock() {
        return BuiltInRegistries.BLOCK.get(COPPER_TAP_ID);
    }

    private static Item wrenchItem() {
        return BuiltInRegistries.ITEM.get(WRENCH_ID);
    }

    /** 含水铜格栅：{@code hasFluidCapability} 认铜格栅，{@code tryTransferFluid} 对它合成无限水源。 */
    private static BlockState sourceGrate() {
        return Blocks.COPPER_GRATE.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true);
    }

    private static void placeFilteredWaterSource(GameTestHelper helper) {
        // The grate provides raw water. Use filtered water to exercise the tap's downstream behavior.
        helper.setBlock(SOURCE, BuiltInRegistries.BLOCK.get(TANK_ID).defaultBlockState());
        var tank = helper.getLevel().getCapability(Capabilities.FluidHandler.BLOCK,
                helper.absolutePos(SOURCE), Direction.SOUTH);
        FluidStack water = new FluidStack(Fluids.WATER, 1000);
        WaterFluids.stamp(water, 2);
        helper.assertTrue(tank != null && tank.fill(water, FluidAction.EXECUTE) == water.getAmount(),
                "fixture: the tank must supply filtered water to the tap");
    }

    private static BlockState tapState(Direction outlet, boolean powered, boolean open) {
        return tapBlock().defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, outlet)
                .setValue(BlockStateProperties.POWERED, powered)
                .setValue(BlockStateProperties.OPEN, open);
    }

    private static BlockState tapState(boolean powered, boolean open) {
        return tapState(Direction.SOUTH, powered, open);
    }

    private static ServerPlayer playerAt(GameTestHelper helper, BlockPos worldPos, Direction facing, GameType mode) {
        ServerPlayer player = GameTestPlayers.create(helper, mode, Vec3.atCenterOf(worldPos));
        player.setYRot(facing.toYRot());
        return player;
    }

    private static ServerPlayer playerAt(GameTestHelper helper, BlockPos worldPos, Direction facing) {
        return playerAt(helper, worldPos, facing, GameType.SURVIVAL);
    }

    private static BlockHitResult hitOn(BlockPos worldPos, Direction face) {
        return new BlockHitResult(Vec3.atCenterOf(worldPos), face, worldPos, false);
    }

    /**
     * 直接走 {@code Block#getStateForPlacement}：玩家站在龙头位、朝 {@code playerFacing} 看，
     * 点的是那一侧的支撑方块、命中面背向自己。这样 {@code relativePos == 龙头位}，
     * {@code horizontalDirection == playerFacing}，与真实放置（{@code BlockItem#place}）同一套入参。
     */
    private static BlockState planPlacement(GameTestHelper helper, BlockPos tapRel, Direction playerFacing,
            ServerPlayer player) {
        BlockPos tapWorld = helper.absolutePos(tapRel);
        BlockPos clickedWorld = tapWorld.relative(playerFacing);
        return tapBlock().getStateForPlacement(new BlockPlaceContext(player, InteractionHand.MAIN_HAND,
                new ItemStack(tapBlock().asItem()), hitOn(clickedWorld, playerFacing.getOpposite())));
    }

    /** 读 {@code CopperTapBlockEntity#shouldDrip()}：不引用 mod 类，所以走反射。 */
    private static boolean isDripping(GameTestHelper helper, BlockPos rel) {
        BlockEntity be = helper.getLevel().getBlockEntity(helper.absolutePos(rel));
        if (be == null) {
            helper.fail("precondition: no block entity at " + rel + " (copper tap was not created)");
        }
        try {
            return Boolean.TRUE.equals(be.getClass().getMethod("shouldDrip").invoke(be));
        } catch (ReflectiveOperationException e) {
            helper.fail("CopperTapBlockEntity#shouldDrip() is gone: " + e);
            return false;
        }
    }

    private static void assertClosedAndUnpowered(GameTestHelper helper, String message) {
        BlockState state = helper.getBlockState(TAP);
        helper.assertFalse(state.getValue(BlockStateProperties.POWERED), message + "（POWERED 应为 false）");
        helper.assertFalse(state.getValue(BlockStateProperties.OPEN), message + "（OPEN 应为 false）");
    }

    // ---------------------------------------------------------------- 放置两个分支

    /**
     * 首选面分支：支撑就在玩家背后（{@code ATTACHED_FACE} = 玩家反方向），旁边还贴着红石块。
     * 织入前 {@code hasNeighborSignal} 为真 → {@code POWERED=OPEN=true}；织入后必须恒 false。
     */
    @GameTest(template = "train_conduit", templateNamespace = "dimblend_experience", batch = BATCH,
            timeoutTicks = 40)
    public static void placementOnPreferredFaceIgnoresAdjacentRedstone(GameTestHelper helper) {
        if (skipWithoutTap(helper)) {
            return;
        }
        helper.setBlock(SOURCE, sourceGrate());
        helper.setBlock(TAP.east(), Blocks.REDSTONE_BLOCK);

        BlockState placed = planPlacement(helper, TAP, Direction.NORTH,
                playerAt(helper, helper.absolutePos(TAP), Direction.NORTH));
        helper.assertTrue(placed != null, "preferred-face placement must yield a state, got null");
        helper.assertTrue(placed.getValue(BlockStateProperties.HORIZONTAL_FACING) == Direction.SOUTH,
                "outlet must face away from the player, got " + placed);
        helper.assertFalse(placed.getValue(BlockStateProperties.POWERED),
                "G20: placement must not inherit the adjacent redstone signal, got " + placed);
        helper.assertFalse(placed.getValue(BlockStateProperties.OPEN),
                "G20: placement must land closed, got " + placed);
        helper.succeed();
    }

    /**
     * fallback 分支：玩家点的北面是<b>非流体</b>实心方块 → 首选面落空，循环只能选到西侧含水格栅，
     * 结果 {@code FACING=EAST}。同样贴红石块，{@code 20} 要求这一分支也不吃信号。
     *
     * <p>为什么北面放石头而不是留空气：{@code BlockPlaceContext} 在点击<b>可替换</b>方块（空气等）时
     * {@code replaceClicked=true}，{@code getClickedPos()} 会返回「点击的那一格」；上游
     * {@code getStateForPlacement} 于是绕着那一格找流体面，测的就不是龙头位了。点实心方块时
     * {@code getClickedPos()=relativePos}=龙头位，与真实放置（点桶身/格栅）同一语义。</p>
     */
    @GameTest(template = "train_conduit", templateNamespace = "dimblend_experience", batch = BATCH,
            timeoutTicks = 40)
    public static void placementOnFallbackFaceIgnoresAdjacentRedstone(GameTestHelper helper) {
        if (skipWithoutTap(helper)) {
            return;
        }
        helper.setBlock(TAP.north(), Blocks.STONE);
        helper.setBlock(TAP.west(), sourceGrate());
        helper.setBlock(TAP.east(), Blocks.REDSTONE_BLOCK);

        BlockState placed = planPlacement(helper, TAP, Direction.NORTH,
                playerAt(helper, helper.absolutePos(TAP), Direction.NORTH));
        helper.assertTrue(placed != null, "fallback-face placement must yield a state, got null");
        helper.assertTrue(placed.getValue(BlockStateProperties.HORIZONTAL_FACING) == Direction.EAST,
                "fallback must pick the only fluid-capable neighbour (west support → EAST), got " + placed);
        helper.assertFalse(placed.getValue(BlockStateProperties.POWERED),
                "G20: fallback placement must not inherit the adjacent redstone signal, got " + placed);
        helper.assertFalse(placed.getValue(BlockStateProperties.OPEN),
                "G20: fallback placement must land closed, got " + placed);
        helper.succeed();
    }

    /** 四个水平邻位都没有流体依附也没有流体能力 → 上游返回 null，本项不得把它填成默认朝向。 */
    @GameTest(template = "train_conduit", templateNamespace = "dimblend_experience", batch = BATCH,
            timeoutTicks = 40)
    public static void placementWithoutFluidCapableSupportStaysNull(GameTestHelper helper) {
        if (skipWithoutTap(helper)) {
            return;
        }
        helper.setBlock(TAP.north(), Blocks.AIR);
        helper.setBlock(TAP.south(), Blocks.AIR);
        helper.setBlock(TAP.east(), Blocks.AIR);
        helper.setBlock(TAP.west(), Blocks.AIR);

        BlockState placed = planPlacement(helper, TAP, Direction.NORTH,
                playerAt(helper, helper.absolutePos(TAP), Direction.NORTH));
        helper.assertTrue(placed == null, "G20: no fluid-capable attachment → placement must return null, got "
                + placed);
        helper.succeed();
    }

    // ---------------------------------------------------------------- 红石不再是输入

    /**
     * 核心回归：贴着红石块（信号 15）时龙头必须不开；撤掉红石块也必须保持原样。
     *
     * <p>织入前 {@code neighborChanged} 会排 1 tick 的 tick，那一 tick 立刻把 {@code OPEN} 翻成 true，
     * 所以本用例在 4 tick 后就能把「织漏」变红。</p>
     */
    @GameTest(template = "train_conduit", templateNamespace = "dimblend_experience", batch = BATCH,
            timeoutTicks = 40)
    public static void adjacentRedstoneBlockNeverOpensTheTap(GameTestHelper helper) {
        if (skipWithoutTap(helper)) {
            return;
        }
        helper.setBlock(SOURCE, sourceGrate());
        helper.setBlock(TAP, tapState(false, false));
        helper.setBlock(TAP.east(), Blocks.REDSTONE_BLOCK);

        helper.runAfterDelay(4, () -> {
            assertClosedAndUnpowered(helper, "G20: an adjacent redstone block must not power or open the tap");
            helper.setBlock(TAP.east(), Blocks.AIR);

            helper.runAfterDelay(4, () -> {
                assertClosedAndUnpowered(helper,
                        "G20: removing the signal must not toggle the tap either (no pending redstone tick)");
                helper.succeed();
            });
        });
    }

    /**
     * 拉杆同样：{@code LeverBlock#getSignal} 全向返回 15，扳一下就等于满功率。
     *
     * <p>关键是「先有龙头、后到信号」：拉杆先以未通电放下，龙头放下后再把拉杆扳成
     * {@code POWERED=true}，这一下 {@code setBlock} 会给龙头一次真正的 {@code neighborChanged}。
     * 织入前这次邻居变化排的 tick 会把龙头打开。</p>
     */
    @GameTest(template = "train_conduit", templateNamespace = "dimblend_experience", batch = BATCH,
            timeoutTicks = 40)
    public static void adjacentPoweredLeverNeverOpensTheTap(GameTestHelper helper) {
        if (skipWithoutTap(helper)) {
            return;
        }
        helper.setBlock(SOURCE, sourceGrate());
        // 拉杆在 1.21.1 没有 canSurvive/updateShape，浮空不会掉；两个垫块只是保险。
        helper.setBlock(TAP.east().below(), Blocks.STONE);
        helper.setBlock(TAP.east().east(), Blocks.STONE);
        helper.setBlock(TAP.east(), Blocks.LEVER.defaultBlockState());
        helper.setBlock(TAP, tapState(false, false));
        // 这一下才是「通电之后的邻居变化」。
        helper.setBlock(TAP.east(), Blocks.LEVER.defaultBlockState()
                .setValue(BlockStateProperties.POWERED, true));

        helper.runAfterDelay(4, () -> {
            assertClosedAndUnpowered(helper, "G20: a powered lever must not power or open the tap");
            helper.succeed();
        });
    }

    // ---------------------------------------------------------------- 历史 POWERED 位

    /** 老存档残留 {@code POWERED=true / OPEN=true}：tick 静默清红石位，{@code OPEN} 保持。重复 tick 幂等。 */
    @GameTest(template = "train_conduit", templateNamespace = "dimblend_experience", batch = BATCH,
            timeoutTicks = 40)
    public static void legacyPoweredTickClearsPowerFlagAndKeepsOpen(GameTestHelper helper) {
        if (skipWithoutTap(helper)) {
            return;
        }
        helper.setBlock(SOURCE, sourceGrate());
        helper.setBlock(TAP, tapState(true, true));

        ServerLevel level = helper.getLevel();
        BlockPos tapWorld = helper.absolutePos(TAP);
        helper.getBlockState(TAP).tick(level, tapWorld, level.getRandom());
        BlockState after = helper.getBlockState(TAP);
        helper.assertTrue(after.is(tapBlock()), "G20: the tap must survive the legacy tick, got " + after);
        helper.assertFalse(after.getValue(BlockStateProperties.POWERED),
                "G20: a legacy POWERED=true must be cleared silently, got " + after);
        helper.assertTrue(after.getValue(BlockStateProperties.OPEN), "G20: clearing POWERED must keep OPEN, got "
                + after);

        // 同一状态再来一次：必须幂等，不得把 OPEN 翻回去。
        helper.getBlockState(TAP).tick(level, tapWorld, level.getRandom());
        BlockState repeat = helper.getBlockState(TAP);
        helper.assertFalse(repeat.getValue(BlockStateProperties.POWERED), "repeated tick must stay unpowered, got "
                + repeat);
        helper.assertTrue(repeat.getValue(BlockStateProperties.OPEN),
                "repeated tick must not touch OPEN, got " + repeat);
        helper.succeed();
    }

    /** 老存档 {@code POWERED=true / OPEN=false}：清红石位，且绝不能顺手把龙头打开。 */
    @GameTest(template = "train_conduit", templateNamespace = "dimblend_experience", batch = BATCH,
            timeoutTicks = 40)
    public static void legacyPoweredTickClearsPowerFlagAndKeepsClosed(GameTestHelper helper) {
        if (skipWithoutTap(helper)) {
            return;
        }
        helper.setBlock(SOURCE, sourceGrate());
        helper.setBlock(TAP, tapState(true, false));

        ServerLevel level = helper.getLevel();
        helper.getBlockState(TAP).tick(level, helper.absolutePos(TAP), level.getRandom());

        BlockState after = helper.getBlockState(TAP);
        helper.assertFalse(after.getValue(BlockStateProperties.POWERED),
                "G20: a legacy POWERED=true must be cleared silently, got " + after);
        helper.assertFalse(after.getValue(BlockStateProperties.OPEN),
                "G20: clearing POWERED must not open a closed tap, got " + after);
        helper.succeed();
    }

    /**
     * 过时 tick：方块已被替换成石头后再执行旧状态的 tick，不得把龙头复活。
     *
     * <p>清红石位那一步只允许写「当前位置仍是本龙头」的世界状态；这里若照快照无条件
     * {@code setBlock}，石头会被换回龙头，正是 {@code 20} 里「同步过期 tick」要防的情况。</p>
     */
    @GameTest(template = "train_conduit", templateNamespace = "dimblend_experience", batch = BATCH,
            timeoutTicks = 40)
    public static void staleTickCannotResurrectTheTap(GameTestHelper helper) {
        if (skipWithoutTap(helper)) {
            return;
        }
        helper.setBlock(SOURCE, sourceGrate());
        helper.setBlock(TAP, tapState(true, true));
        BlockState stale = helper.getBlockState(TAP);
        helper.setBlock(TAP, Blocks.STONE);

        ServerLevel level = helper.getLevel();
        stale.tick(level, helper.absolutePos(TAP), level.getRandom());

        helper.assertBlockPresent(Blocks.STONE, TAP);
        helper.succeed();
    }

    // ---------------------------------------------------------------- 手动开关仍然生效

    /** {@code useItemOn}（空手）在满功率旁路下照常翻转，并把历史红石位一起清掉。 */
    @GameTest(template = "train_conduit", templateNamespace = "dimblend_experience", batch = BATCH,
            timeoutTicks = 40)
    public static void manualClickTogglesWhilePoweredByRedstone(GameTestHelper helper) {
        if (skipWithoutTap(helper)) {
            return;
        }
        helper.setBlock(SOURCE, sourceGrate());
        helper.setBlock(TAP, tapState(true, false));
        helper.setBlock(TAP.east(), Blocks.REDSTONE_BLOCK);

        BlockPos tapWorld = helper.absolutePos(TAP);
        helper.getBlockState(TAP).useItemOn(ItemStack.EMPTY, helper.getLevel(),
                playerAt(helper, tapWorld, Direction.SOUTH), InteractionHand.MAIN_HAND,
                hitOn(tapWorld, Direction.SOUTH));

        BlockState after = helper.getBlockState(TAP);
        helper.assertFalse(after.getValue(BlockStateProperties.POWERED),
                "G20: a manual click must clear the legacy POWERED flag, got " + after);
        helper.assertTrue(after.getValue(BlockStateProperties.OPEN),
                "G20: a manual click must toggle the tap once, got " + after);
        helper.succeed();
    }

    /** 非潜行扳手：{@code WrenchItem#useOn} → {@code IWrenchable#onWrenched}（绕过 useItemOn 的直接路径）。 */
    @GameTest(template = "train_conduit", templateNamespace = "dimblend_experience", batch = BATCH,
            timeoutTicks = 40)
    public static void manualWrenchTogglesWhilePoweredByRedstone(GameTestHelper helper) {
        if (skipWithoutTap(helper) || skipWithoutWrench(helper)) {
            return;
        }
        helper.setBlock(SOURCE, sourceGrate());
        helper.setBlock(TAP, tapState(true, true));
        helper.setBlock(TAP.east(), Blocks.REDSTONE_BLOCK);

        wrenchAt(helper, TAP, Direction.SOUTH, GameType.SURVIVAL, false);

        BlockState after = helper.getBlockState(TAP);
        helper.assertFalse(after.getValue(BlockStateProperties.POWERED),
                "G20: a wrench must clear the legacy POWERED flag, got " + after);
        helper.assertFalse(after.getValue(BlockStateProperties.OPEN),
                "G20: one wrench must flip OPEN exactly once (false), got " + after);
        helper.succeed();
    }

    /**
     * 旧 {@code (POWERED, OPEN)} 四种组合 × 扳手：都要「清红石位 + OPEN 恰好翻一次」。
     *
     * <p>「恰好翻一次」同时是「一次切换只触发一次音效」的可观测代理：上游在 {@code POWERED} 为真时
     * 只放音不翻转，织入后若多调一次 {@code toggleTap}，{@code OPEN} 会翻两次回到原值，这里立刻变红。</p>
     */
    @GameTest(template = "train_conduit", templateNamespace = "dimblend_experience", batch = BATCH,
            timeoutTicks = 60)
    public static void wrenchHandlesEveryLegacyPowerOpenCombination(GameTestHelper helper) {
        if (skipWithoutTap(helper) || skipWithoutWrench(helper)) {
            return;
        }
        helper.setBlock(SOURCE, sourceGrate());
        for (boolean powered : new boolean[] {false, true}) {
            for (boolean open : new boolean[] {false, true}) {
                helper.setBlock(TAP, tapState(powered, open));
                BlockState before = helper.getBlockState(TAP);
                helper.assertTrue(before.getValue(BlockStateProperties.POWERED) == powered,
                        "precondition: POWERED must be settable on the tap, got " + before);

                wrenchAt(helper, TAP, Direction.SOUTH, GameType.SURVIVAL, false);

                BlockState after = helper.getBlockState(TAP);
                helper.assertFalse(after.getValue(BlockStateProperties.POWERED),
                        "G20: POWERED must be cleared for " + before + ", got " + after);
                helper.assertTrue(after.getValue(BlockStateProperties.OPEN) != open,
                        "G20: one wrench must flip OPEN exactly once for " + before + ", got " + after);
            }
        }
        helper.succeed();
    }

    /** 潜行扳手走 {@code onSneakWrenched}（直接掉落并拆除），本项不得改变它。 */
    @GameTest(template = "train_conduit", templateNamespace = "dimblend_experience", batch = BATCH,
            timeoutTicks = 40)
    public static void sneakWrenchStillRemovesTheTap(GameTestHelper helper) {
        if (skipWithoutTap(helper) || skipWithoutWrench(helper)) {
            return;
        }
        helper.setBlock(SOURCE, sourceGrate());
        helper.setBlock(TAP, tapState(false, true));

        // 创造模式：onSneakWrenched 只在非创造时走「掉落进背包」，替身玩家没有连接。
        wrenchAt(helper, TAP, Direction.SOUTH, GameType.CREATIVE, true);

        helper.assertBlockPresent(Blocks.AIR, TAP);
        helper.succeed();
    }

    /**
     * 用扳手（{@code useOn}）点龙头：非潜行 → {@code onWrenched}，潜行 → {@code onSneakWrenched}。
     *
     * <p>潜行那一路会「把掉落塞进玩家背包」，替身玩家没有连接，{@code placeItemBackInInventory}
     * 的发包分支会 NPE，所以潜行用例用创造模式（{@code isCreative()} 为真时上游整段跳过掉落）。</p>
     */
    private static void wrenchAt(GameTestHelper helper, BlockPos tapRel, Direction face, GameType mode,
            boolean sneaking) {
        ServerPlayer player = playerAt(helper, helper.absolutePos(tapRel), face, mode);
        ItemStack wrench = new ItemStack(wrenchItem());
        player.setItemInHand(InteractionHand.MAIN_HAND, wrench);
        player.setShiftKeyDown(sneaking);
        UseOnContext context = new UseOnContext(player, InteractionHand.MAIN_HAND,
                hitOn(helper.absolutePos(tapRel), face));
        context.getItemInHand().useOn(context);
        player.setShiftKeyDown(false);
    }

    // ---------------------------------------------------------------- 依附与流向没被误伤

    /** 拆支撑：{@code updateShape} 的塌落路径不经过 {@code scheduleTick}，必须照旧把龙头拆掉。 */
    @GameTest(template = "train_conduit", templateNamespace = "dimblend_experience", batch = BATCH,
            timeoutTicks = 40)
    public static void removingTheSupportStillBreaksTheTap(GameTestHelper helper) {
        if (skipWithoutTap(helper)) {
            return;
        }
        helper.setBlock(SOURCE, sourceGrate());
        helper.setBlock(TAP, tapState(false, true));
        helper.assertBlockPresent(tapBlock(), TAP);

        helper.setBlock(SOURCE, Blocks.AIR);
        helper.assertBlockPresent(Blocks.AIR, TAP);
        helper.succeed();
    }

    /** 开着就必须流：正下方炼药锅在数 tick 内变成含水炼药锅（液流路径没被红石逻辑带坏）。 */
    @GameTest(template = "train_conduit", templateNamespace = "dimblend_experience", batch = BATCH,
            timeoutTicks = 40)
    public static void openedTapStillFillsTheCauldronBelow(GameTestHelper helper) {
        if (skipWithoutTap(helper)) {
            return;
        }
        placeFilteredWaterSource(helper);
        helper.setBlock(TAP, tapState(false, true));
        helper.setBlock(BELOW, Blocks.CAULDRON.defaultBlockState());

        helper.runAfterDelay(6, () -> {
            BlockState below = helper.getBlockState(BELOW);
            helper.assertTrue(below.is(Blocks.WATER_CAULDRON),
                    "G20: an open tap must still pour into the cauldron below, got " + below);
            // fluid 2.0.1 实测 drip 节奏：t1 与 t3 都是 level=1，t6 已经是 level=2 —— 每次落水
            // 恰好加一级，6 tick 窗口内会落两次。这里只钉「开着的龙头确实在往锅里落水」，
            // 具体落几次由上游 DRIP_INTERVAL/dripTickCounter 决定，不是本项要锁的行为。
            helper.assertTrue(below.getValue(LayeredCauldronBlock.LEVEL) >= 1,
                    "an open tap must pour into the cauldron below, got " + below);
            helper.succeed();
        });
    }

    /** 关着就不许流：同一套装置，{@code OPEN=false} 时炼药锅必须保持空。 */
    @GameTest(template = "train_conduit", templateNamespace = "dimblend_experience", batch = BATCH,
            timeoutTicks = 40)
    public static void closedTapDoesNotFillTheCauldronBelow(GameTestHelper helper) {
        if (skipWithoutTap(helper)) {
            return;
        }
        placeFilteredWaterSource(helper);
        helper.setBlock(TAP, tapState(false, false));
        helper.setBlock(BELOW, Blocks.CAULDRON.defaultBlockState());

        helper.runAfterDelay(8, () -> {
            BlockState below = helper.getBlockState(BELOW);
            helper.assertTrue(below.is(Blocks.CAULDRON),
                    "G20: a closed tap must not pour, got " + below);
            assertClosedAndUnpowered(helper, "G20: a closed tap must stay closed without any redstone");
            helper.succeed();
        });
    }

    /**
     * 正下方目标变化必须仍然打到 {@code CopperTapBlockEntity#onTargetChanged()}。
     *
     * <p>织入只允许掐掉 {@code neighborChanged} 里那一处 {@code scheduleTick}；若误把整个方法取消，
     * 龙头会继续滴着上一格的水/继续给旧目标装瓶。这里用「开着、无目标 → 滴液态」作前置，
     * 放一个炼药锅到正下方后同一 tick 内断言滴液态消失：BE tick 不会插进这两条语句之间，
     * 所以只有 {@code onTargetChanged()} 能把它翻回 false。</p>
     */
    @GameTest(template = "train_conduit", templateNamespace = "dimblend_experience", batch = BATCH,
            timeoutTicks = 60)
    public static void belowBlockChangeStillNotifiesTheTap(GameTestHelper helper) {
        if (skipWithoutTap(helper)) {
            return;
        }
        placeFilteredWaterSource(helper);
        helper.setBlock(TAP, tapState(false, true));

        helper.runAfterDelay(4, () -> {
            helper.assertTrue(isDripping(helper, TAP),
                    "precondition: an open tap with no target must fall into the dripping state");
            helper.setBlock(BELOW, Blocks.CAULDRON.defaultBlockState());
            helper.assertFalse(isDripping(helper, TAP),
                    "G20: a below-block change must still reach CopperTapBlockEntity#onTargetChanged()");
            helper.succeed();
        });
    }

    /**
     * 历史红石位不该吞掉「可灌装物品 + 下方置物台」的默认交互。
     *
     * <p>上游在 {@code POWERED} 为真时提前 return，把这一击从 Depot 手里抢走；织入归一化之后必须
     * 回到 {@code PASS_TO_DEFAULT_BLOCK_INTERACTION}，且不得顺手把龙头打开。</p>
     */
    @GameTest(template = "train_conduit", templateNamespace = "dimblend_experience", batch = BATCH,
            timeoutTicks = 40)
    public static void fillableItemOverDepotStillPassesToDefaultInteraction(GameTestHelper helper) {
        if (skipWithoutTap(helper)) {
            return;
        }
        Block depot = BuiltInRegistries.BLOCK.get(DEPOT_ID);
        if (depot == Blocks.AIR) {
            helper.succeed();
            return;
        }
        helper.setBlock(SOURCE, sourceGrate());
        helper.setBlock(TAP, tapState(true, false));
        helper.setBlock(BELOW, depot.defaultBlockState());

        BlockPos tapWorld = helper.absolutePos(TAP);
        ItemInteractionResult result = helper.getBlockState(TAP).useItemOn(
                new ItemStack(Items.GLASS_BOTTLE), helper.getLevel(),
                playerAt(helper, tapWorld, Direction.SOUTH), InteractionHand.MAIN_HAND,
                hitOn(tapWorld, Direction.SOUTH));

        helper.assertTrue(result == ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION,
                "G20: a fillable item over a depot must still reach the default interaction, got " + result);
        BlockState after = helper.getBlockState(TAP);
        helper.assertFalse(after.getValue(BlockStateProperties.POWERED),
                "G20: the passing click must still clear the legacy POWERED flag, got " + after);
        helper.assertFalse(after.getValue(BlockStateProperties.OPEN),
                "G20: a passing click must not toggle the tap, got " + after);
        helper.succeed();
    }
}
