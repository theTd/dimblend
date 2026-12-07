package dimblend.experience.gametest;

import java.util.List;

import com.jesz.createdieselgenerators.CDGBlocks;
import com.jesz.createdieselgenerators.content.diesel_engine.huge.HugeDieselEngineBlockEntity;
import com.jesz.createdieselgenerators.content.diesel_engine.huge.PoweredEngineShaftBlockEntity;
import com.simibubi.create.AllBlocks;

import dimblend.experience.Config;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * B8 柴油机放置守卫（{@code CdgPlacementGuard}）运行时验证：放到运转中网络上的柴油机
 * 下一 tick 被破坏并掉落；放到静止网络上存活。需要 CDG 进 dev 运行：
 * {@code ./gradlew :dimblend-experience:runGameTestServer -PwithCdg}；仅 CDG 在场时注册。
 * 模板复用 {@code item_drain_refill}（3×3×3 全空平台），工作层 y=1。
 *
 * <p>放置必须走 {@code ItemStack#useOn}：21.1 的 {@code EntityPlaceEvent} 钩子在
 * {@code CommonHooks.onPlaceItemIntoWorld}（ItemStack.useOn 服务端分支），直接调
 * {@code BlockItem#place} 不触发事件（与 {@code LimitedWaterGameTests} 的放置捷径不同）。
 * 例外：巨型机用例因朝向回退路径在替身玩家上不可靠，改为 setBlock 显式定向后
 * 手动补发事件（详见该用例行内注释）。</p>
 *
 * <p>不加 {@code @GameTestHolder}：NeoForge 会按扫描数据自动注册所有带该注解的类，
 * 无 CDG 时加载本类即 NoClassDefFoundError；只由 DimBlend 在 CDG 在场时显式注册。</p>
 *
 * <p>本类同时承载 2026-12-07「同一格曲轴最多 1 台巨型柴油机出力」的运行时验证
 * （{@link #twoHugeEnginesOnSameShaftOnlyOneOwns} / {@link #adjacentShaftsKeepTheirOwnEngine}）：
 * 归属闸门与曲轴侧登记表都依赖 CDG 的真实方块实体，只能在 CDG 进 dev 运行时才注册，
 * 复用本类的注册条件即可。</p>
 */
@PrefixGameTestTemplate(false)
public final class CdgPlacementGuardGameTests {

    private static final BlockPos WEST = new BlockPos(0, 1, 1);
    private static final BlockPos MID = new BlockPos(1, 1, 1);
    private static final BlockPos EAST = new BlockPos(2, 1, 1);

    private CdgPlacementGuardGameTests() {
    }

    @GameTest(template = "item_drain_refill", templateNamespace = "dimblend_experience", timeoutTicks = 100)
    public static void engineOnRunningNetworkIsDestroyed(GameTestHelper helper) {
        boolean guard = Config.DIESEL_PLACEMENT_GUARD.get();
        Config.DIESEL_PLACEMENT_GUARD.set(true);
        // 马达 → 轴：先起转，再把柴油机放到轴尾（轴两侧同轴都能接，FACING 方向不影响连通）。
        // 配置只在 onPlace 事件时刻读取，放置完成后即可恢复
        helper.setBlock(WEST, motor(Direction.EAST));
        helper.setBlock(MID, shaftX());
        helper.runAfterDelay(5, () -> {
            ServerPlayer player = GameTestPlayers.create(helper, GameType.SURVIVAL,
                    Vec3.atBottomCenterOf(helper.absolutePos(EAST.above(2))));
            try {
                place(helper, player, new ItemStack(CDGBlocks.DIESEL_ENGINE.asItem()), MID, Direction.EAST);
                helper.assertTrue(helper.getLevel().getBlockState(helper.absolutePos(EAST))
                                .is(CDGBlocks.DIESEL_ENGINE.get()),
                        "precondition: engine placement itself must succeed");
            } finally {
                Config.DIESEL_PLACEMENT_GUARD.set(guard);
            }
            helper.runAfterDelay(3, () -> {
                assertDropped(helper, EAST, CDGBlocks.DIESEL_ENGINE.asItem(),
                        "engine placed on a running network");
                helper.succeed();
            });
        });
    }

    @GameTest(template = "item_drain_refill", templateNamespace = "dimblend_experience", timeoutTicks = 100)
    public static void engineOnIdleNetworkSurvives(GameTestHelper helper) {
        boolean guard = Config.DIESEL_PLACEMENT_GUARD.get();
        Config.DIESEL_PLACEMENT_GUARD.set(true);
        // 只有静止的轴（无动力源）：网络转速 0，放置必须放行
        helper.setBlock(MID, shaftX());
        ServerPlayer player = GameTestPlayers.create(helper, GameType.SURVIVAL,
                Vec3.atBottomCenterOf(helper.absolutePos(EAST.above(2))));
        try {
            place(helper, player, new ItemStack(CDGBlocks.DIESEL_ENGINE.asItem()), MID, Direction.EAST);
        } finally {
            Config.DIESEL_PLACEMENT_GUARD.set(guard);
        }
        helper.runAfterDelay(4, () -> {
            helper.assertTrue(helper.getLevel().getBlockState(helper.absolutePos(EAST))
                            .is(CDGBlocks.DIESEL_ENGINE.get()),
                    "engine placed on an idle network must survive");
            helper.succeed();
        });
    }

    @GameTest(template = "item_drain_refill", templateNamespace = "dimblend_experience", timeoutTicks = 100)
    public static void hugeEngineOnRunningNetworkIsDestroyed(GameTestHelper helper) {
        boolean guard = Config.DIESEL_PLACEMENT_GUARD.get();
        Config.DIESEL_PLACEMENT_GUARD.set(true);
        // 巨型机的轴在 FACING 前 2 格且轴心必须与 FACING 垂直（同轴不转换，实测
        // westBlock 停在 create:shaft[axis=x]）：Z 轴传动杆放 WEST，马达在 (0,1,0)
        // 朝南驱动；巨型机 FACING 朝西。useOn 放置的朝向回退路径在替身玩家上不可靠
        // （Sable 的 UseOnContext mixin 介入，实测 yRot=-90 仍落出 facing=north），
        // 故 setBlock 显式定向后手动补发 EntityPlaceEvent——真实放置→事件链路已由
        // 普通机用例锁定，本用例只锁巨型机特有的 getShaft().getSpeed() 判据分支。
        // 配置只在事件时刻读取，补发事件完成后即可恢复
        helper.setBlock(WEST, shaftZ());
        helper.setBlock(new BlockPos(0, 1, 0), motor(Direction.SOUTH));
        helper.runAfterDelay(5, () -> {
            helper.setBlock(EAST, CDGBlocks.HUGE_DIESEL_ENGINE.get().defaultBlockState()
                    .setValue(BlockStateProperties.FACING, Direction.WEST));
            ServerLevel level = helper.getLevel();
            BlockPos absEast = helper.absolutePos(EAST);
            ServerPlayer player = GameTestPlayers.create(helper, GameType.SURVIVAL,
                    Vec3.atBottomCenterOf(helper.absolutePos(EAST.above(2))));
            NeoForge.EVENT_BUS.post(new BlockEvent.EntityPlaceEvent(
                    BlockSnapshot.create(level.dimension(), level, absEast),
                    level.getBlockState(helper.absolutePos(EAST.below())), player));
            try {
                helper.assertTrue(level.getBlockState(absEast).is(CDGBlocks.HUGE_DIESEL_ENGINE.get()),
                        "precondition: huge engine must be placed facing its shaft");
            } finally {
                Config.DIESEL_PLACEMENT_GUARD.set(guard);
            }
            helper.runAfterDelay(3, () -> {
                // 失败信息带上轴读数：区分「守卫未拆」与「轴转速为 0 被放行」
                HugeDieselEngineBlockEntity engine =
                        level.getBlockEntity(absEast) instanceof HugeDieselEngineBlockEntity e ? e : null;
                PoweredEngineShaftBlockEntity shaft = engine == null ? null : engine.getShaft();
                helper.assertTrue(level.getBlockState(absEast).isAir(),
                        "huge engine placed on a running network: block must be destroyed"
                                + " by the placement guard, got " + level.getBlockState(absEast)
                                + " shaft=" + (shaft == null ? "null" : "speed=" + shaft.getSpeed()));
                assertDropped(helper, EAST, CDGBlocks.HUGE_DIESEL_ENGINE.asItem(),
                        "huge engine placed on a running network");
                helper.succeed();
            });
        });
    }

    // ------------------------------------------------------------------
    // 单轴归属（2026-12-07「同一格曲轴最多 1 台巨型柴油机出力」）
    // ------------------------------------------------------------------

    /**
     * 同一格曲轴上摆两台巨型机：只有主方向那台能拿到轴，第二台 {@code getShaft() == null}；
     * 曲轴侧 {@code update(...)} 也只接受当前 owner，登记表恒 ≤ 1 条。
     *
     * <p>方向取 {@code PoweredEngineShaftBlockEntity#isEngineForConnectorDisplay} 固定顺序
     * （{@code axis=Z} → UP、DOWN、EAST、WEST）里的 UP 与 EAST：UP 那台是主方向。
     * 两台都没加油时 CDG 的 {@code tick()} 不会调 {@code update}，所以这里用引擎的世界坐标
     * 手动调 {@code update} 模拟出力登记，验证曲轴侧硬不变量。</p>
     *
     * <p>模板 {@code train_conduit} 是 7×7×7 全空气，坐标直接用模板内相对坐标。</p>
     */
    @GameTest(template = "train_conduit", templateNamespace = "dimblend_experience", timeoutTicks = 100,
            batch = "cdg_shaft_ownership")
    public static void twoHugeEnginesOnSameShaftOnlyOneOwns(GameTestHelper helper) {
        BlockPos shaftPos = new BlockPos(3, 3, 3);
        BlockPos primaryPos = new BlockPos(3, 5, 3);  // UP 方向 = 连杆展示主方向
        BlockPos secondaryPos = new BlockPos(5, 3, 3); // EAST 方向 = 非主方向
        // 曲轴的 stillValid 要求 2 格外有朝向自己的巨型机，所以引擎先放、曲轴最后放
        helper.setBlock(primaryPos, hugeEngine(Direction.DOWN));
        helper.setBlock(secondaryPos, hugeEngine(Direction.WEST));
        helper.setBlock(shaftPos, poweredShaft(Direction.Axis.Z));

        helper.runAfterDelay(4, () -> {
            PoweredEngineShaftBlockEntity shaft = shaftAt(helper, shaftPos);
            HugeDieselEngineBlockEntity primary = engineAt(helper, primaryPos);
            HugeDieselEngineBlockEntity secondary = engineAt(helper, secondaryPos);
            helper.assertTrue(shaft != null, "precondition: powered engine shaft block entity");
            helper.assertTrue(primary != null && secondary != null,
                    "precondition: both huge engines must exist after setBlock");
            helper.assertTrue(primary.getShaft() != null,
                    "the UP engine is the connector-display primary and must own the shaft");
            helper.assertTrue(secondary.getShaft() == null,
                    "a second engine on the same shaft must be denied (getShaft == null)");
            helper.assertTrue(shaft.engines.size() <= 1,
                    "registry must never hold more than one engine, got " + shaft.engines.size());

            // 曲轴侧收敛：第一台登记成功，第二台写不进登记表
            shaft.update(helper.absolutePos(primaryPos), 1, 40.0F, 64.0F);
            helper.assertTrue(shaft.engines.size() == 1,
                    "first engine must register, got " + shaft.engines.size());
            shaft.update(helper.absolutePos(secondaryPos), 1, 40.0F, 64.0F);
            helper.assertTrue(shaft.engines.size() == 1,
                    "second engine must be rejected by the shaft, got " + shaft.engines.size());
            helper.assertTrue(shaft.engines.get(0).getFirst().equals(helper.absolutePos(primaryPos)),
                    "the registered owner must still be the first engine");
            helper.succeed();
        });
    }

    /**
     * 相邻两格曲轴各接 1 台巨型机：归属按格独立，不能被「同一格最多 1 台」误伤；
     * 别格曲轴上的引擎也写不进本格登记表。
     */
    @GameTest(template = "train_conduit", templateNamespace = "dimblend_experience", timeoutTicks = 100,
            batch = "cdg_shaft_ownership")
    public static void adjacentShaftsKeepTheirOwnEngine(GameTestHelper helper) {
        BlockPos leftShaft = new BlockPos(2, 3, 3);
        BlockPos rightShaft = new BlockPos(3, 3, 3);
        BlockPos leftEngine = new BlockPos(2, 5, 3);
        BlockPos rightEngine = new BlockPos(3, 5, 3);
        helper.setBlock(leftEngine, hugeEngine(Direction.DOWN));
        helper.setBlock(rightEngine, hugeEngine(Direction.DOWN));
        helper.setBlock(leftShaft, poweredShaft(Direction.Axis.Z));
        helper.setBlock(rightShaft, poweredShaft(Direction.Axis.Z));

        helper.runAfterDelay(4, () -> {
            PoweredEngineShaftBlockEntity left = shaftAt(helper, leftShaft);
            PoweredEngineShaftBlockEntity right = shaftAt(helper, rightShaft);
            HugeDieselEngineBlockEntity leftOwner = engineAt(helper, leftEngine);
            HugeDieselEngineBlockEntity rightOwner = engineAt(helper, rightEngine);
            helper.assertTrue(left != null && right != null, "precondition: two powered engine shafts");
            helper.assertTrue(leftOwner != null && rightOwner != null, "precondition: two huge engines");
            helper.assertTrue(leftOwner.getShaft() != null, "left engine must own its own shaft");
            helper.assertTrue(rightOwner.getShaft() != null, "right engine must own its own shaft");

            left.update(helper.absolutePos(leftEngine), 1, 40.0F, 64.0F);
            right.update(helper.absolutePos(rightEngine), 1, 40.0F, 64.0F);
            helper.assertTrue(left.engines.size() == 1, "left shaft must hold exactly its own engine");
            helper.assertTrue(right.engines.size() == 1, "right shaft must hold exactly its own engine");
            left.update(helper.absolutePos(rightEngine), 1, 40.0F, 64.0F);
            helper.assertTrue(left.engines.size() == 1,
                    "an engine registered on another shaft must not enter this shaft's registry");
            helper.succeed();
        });
    }

    private static PoweredEngineShaftBlockEntity shaftAt(GameTestHelper helper, BlockPos rel) {
        return helper.getLevel().getBlockEntity(helper.absolutePos(rel)) instanceof PoweredEngineShaftBlockEntity shaft
                ? shaft : null;
    }

    private static HugeDieselEngineBlockEntity engineAt(GameTestHelper helper, BlockPos rel) {
        return helper.getLevel().getBlockEntity(helper.absolutePos(rel)) instanceof HugeDieselEngineBlockEntity engine
                ? engine : null;
    }

    private static BlockState hugeEngine(Direction facing) {
        return CDGBlocks.HUGE_DIESEL_ENGINE.get().defaultBlockState()
                .setValue(BlockStateProperties.FACING, facing);
    }

    private static BlockState poweredShaft(Direction.Axis axis) {
        return CDGBlocks.POWERED_ENGINE_SHAFT.get().defaultBlockState()
                .setValue(BlockStateProperties.AXIS, axis);
    }

    private static BlockState motor(Direction facing) {
        return AllBlocks.CREATIVE_MOTOR.get().defaultBlockState()
                .setValue(BlockStateProperties.FACING, facing);
    }

    private static BlockState shaftX() {
        return AllBlocks.SHAFT.get().defaultBlockState()
                .setValue(BlockStateProperties.AXIS, Direction.Axis.X);
    }

    private static BlockState shaftZ() {
        return AllBlocks.SHAFT.get().defaultBlockState()
                .setValue(BlockStateProperties.AXIS, Direction.Axis.Z);
    }

    /** 经 {@code ItemStack#useOn} 完整路径放置（EntityPlaceEvent 只挂在这条路径上）。 */
    private static net.minecraft.world.InteractionResult place(GameTestHelper helper, ServerPlayer player,
            ItemStack stack, BlockPos clickedRel, Direction clickedFace) {
        BlockPos clickedAbs = helper.absolutePos(clickedRel);
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(clickedAbs), clickedFace, clickedAbs, false);
        return stack.useOn(new net.minecraft.world.item.context.UseOnContext(player, InteractionHand.MAIN_HAND, hit));
    }

    /** 方块必须已被守卫拆除，且按 loot 掉出对应物品。 */
    private static void assertDropped(GameTestHelper helper, BlockPos rel, net.minecraft.world.item.Item expected,
            String stage) {
        ServerLevel level = helper.getLevel();
        BlockPos abs = helper.absolutePos(rel);
        helper.assertTrue(level.getBlockState(abs).isAir(),
                stage + ": block must be destroyed by the placement guard, got "
                        + level.getBlockState(abs));
        List<ItemEntity> drops = level.getEntitiesOfClass(ItemEntity.class,
                AABB.ofSize(Vec3.atCenterOf(abs), 4.0, 4.0, 4.0),
                entity -> entity.getItem().is(expected));
        helper.assertFalse(drops.isEmpty(), stage + ": destroyed engine must drop its item");
    }
}
