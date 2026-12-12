package dimblend.experience.gametest;

import com.crystaelix.simurail.content.SimurailBlocks;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlock;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyMenu;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.kinetics.simpleRelays.ShaftBlock;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dimblend.experience.Config;
import dimblend.experience.compat.create.KineticComponentScan;
import dimblend.experience.compat.sable.SableWorldPosition;
import dimblend.experience.compat.simulated.PortableEngineExclusivity;
import dimblend.experience.compat.simulated.PortableEngineFuelDrop;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Native server interaction tests; run with -PwithChassis and its physics dependencies.
 *
 * <p>末尾五项是 F2 + 物理转向架的端到端用例：真实 {@code simulated:red_portable_engine}
 * 经传动杆接上真实 {@code simurail:physics_bogey} 时引擎必须自毁并原地掉落、转向架留下；
 * 空气或通电离合器隔开时引擎必须留下；两台引擎同网时必须<b>全毁</b>（不是只拆一台）；
 * 带燃料的引擎装在 Sable 载具（子层级）上自毁时，燃料必须跟着落在<b>世界侧</b>
 * （plot 存储格的掉落玩家永远捡不到，清空内容物更会直接让燃料蒸发）。</p>
 *
 * <p>便携引擎由 create-aeronautics-bundled 的 JarJar 提供，只有整合包夹具
 * （{@code -PchassisModsDir}）才在场。<b>缺席是硬失败</b>（{@code helper.fail}）：
 * 这些用例的全部价值就是“真方块真接线”的端到端验证，静默 succeed 等于假绿。</p>
 */
@PrefixGameTestTemplate(false)
public final class SimurailBogeyInteractionGameTests {
    private static final BlockPos MID = new BlockPos(1, 1, 1);

    /** 燃料槽里预置的煤数量（断言口径；靠预置 burnTime 保证首 tick 不消耗）。 */
    private static final int FUEL_COUNT = 4;

    /**
     * 预置燃烧时间：{@code PortableEngineBlockEntity#tick} 只在 {@code burnTime<=0} 时才从槽里
     * 取下一个燃料，预置成大值后整个用例期间燃料数恒为 {@link #FUEL_COUNT}，掉落断言可写死。
     */
    private static final int PRESET_BURN_TIME = 16_000;

    /**
     * 引擎自毁的轮询预算（tick）。只数 tick、不设墙钟上限：繁忙宿主上单 tick 走十几秒也只会
     * 多等几轮，不会像 {@code GameTestSableRules.await} 那样在 poll #1 就撞 10 秒墙钟超时
     * （CASTAWAYL 实测 {@code not ready after 1 polls / 10.1596535s}）。
     */
    private static final int ENGINE_BREAK_MAX_POLLS = 200;

    /** 谓词必须连续为真的 tick 数：单 tick 就断言会与 Sable 的移除/掉落结算竞争。 */
    private static final int ENGINE_BREAK_STABLE_TICKS = 2;

    @GameTest(template = "empty", templateNamespace = "dimblend_chassis", timeoutTicks = 100)
    public static void emptyHandAndOffhandSneakFollowBogeyMenuRule(GameTestHelper helper) {
        boolean protect = Config.SIMURAIL_PROTECT.get();
        try {
            Config.SIMURAIL_PROTECT.set(true);
            BlockPos pos = helper.absolutePos(MID);
            for (GameType mode : new GameType[] {GameType.SURVIVAL, GameType.CREATIVE}) {
                ServerPlayer player = player(helper, mode, new AtomicInteger());
                for (boolean inverted : new boolean[] {false, true}) {
                    helper.setBlock(MID, bogey(inverted));
                    for (boolean secondary : new boolean[] {false, true}) {
                        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                        player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
                        player.setShiftKeyDown(secondary);
                        useBothHandsLikeClient(player, pos, Direction.UP);
                        helper.assertTrue(player.containerMenu instanceof PhysicsBogeyMenu,
                                "both hands empty must open PhysicsBogeyMenu: mode=" + mode
                                        + ", inverted=" + inverted
                                        + ", secondary=" + secondary);
                        player.closeContainer();
                    }
                    // Non-wrench non-placeable item in MAIN_HAND + empty OFF_HAND must NOT open menu
                    // even after vanilla's MAIN_HAND -> OFF_HAND fallthrough!
                    player.setShiftKeyDown(false);
                    player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
                    player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
                    useBothHandsLikeClient(player, pos, Direction.UP);
                    helper.assertTrue(!(player.containerMenu instanceof PhysicsBogeyMenu),
                            "non-wrench items such as stick must bypass PhysicsBogeyMenu across both hands");
                }
            }

            // Offhand placement edge cases: empty main hand + bricks in offhand BOTH standing AND sneaking!
            ServerPlayer survival = player(helper, GameType.SURVIVAL, new AtomicInteger());
            for (boolean sneaking : new boolean[] {false, true}) {
                helper.setBlock(MID, bogey(false));
                helper.setBlock(MID.above(), Blocks.AIR.defaultBlockState());
                survival.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                survival.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.BRICKS, 2));
                survival.setShiftKeyDown(sneaking);
                InteractionResult result = useBothHandsLikeClient(survival, pos, Direction.UP);
                helper.assertTrue(result.consumesAction(),
                        "offhand brick placement must succeed (sneaking=" + sneaking + ")");
                helper.assertTrue(!(survival.containerMenu instanceof PhysicsBogeyMenu),
                        "offhand brick placement must not open PhysicsBogeyMenu (sneaking=" + sneaking + ")");
                helper.assertTrue(levelState(survival, pos.above()).is(Blocks.BRICKS),
                        "offhand brick must place above the bogey (sneaking=" + sneaking + ")");
                helper.assertTrue(survival.getOffhandItem().getCount() == 1,
                        "survival offhand stack must decrement by 1 (sneaking=" + sneaking + ")");
                helper.setBlock(MID.above(), Blocks.AIR.defaultBlockState());
            }
            helper.succeed();
        } finally {
            Config.SIMURAIL_PROTECT.set(protect);
        }
    }

    @GameTest(template = "empty", templateNamespace = "dimblend_chassis", timeoutTicks = 100)
    public static void survivalSettingsAndPlacementWorkOnAssembledVehicle(GameTestHelper helper) {
        boolean protect = Config.SIMURAIL_PROTECT.get();
        var level = helper.getLevel();
        var world = helper.absolutePos(MID);
        helper.setBlock(MID, bogey(false));
        var vehicle = SubLevelAssemblyHelper.assembleBlocks(
                level, world, List.of(world), new BoundingBox3i(world, world));
        helper.assertTrue(vehicle != null, "bogey fixture must assemble into a Sable vehicle");
        try {
            Config.SIMURAIL_PROTECT.set(true);
            BlockPos plot = BlockPos.containing(
                    vehicle.logicalPose().transformPositionInverse(Vec3.atCenterOf(world)));
            helper.assertTrue(level.getBlockState(plot).is(SimurailBlocks.PHYSICS_BOGEY.get()),
                    "vehicle bogey must be loaded in its plot");
            ServerPlayer player = player(helper, GameType.SURVIVAL, new AtomicInteger());
            player.setPos(plot.getX() + 0.5, plot.getY() + 3.5, plot.getZ() + 0.5);

            use(player, plot, InteractionHand.MAIN_HAND, Direction.UP);
            helper.assertTrue(player.containerMenu instanceof PhysicsBogeyMenu,
                    "empty hand must open settings for the vehicle's plot-space bogey");
            player.closeContainer();

            player.setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack());
            player.setShiftKeyDown(true);
            use(player, plot, InteractionHand.MAIN_HAND, Direction.UP);
            helper.assertTrue(player.containerMenu instanceof PhysicsBogeyMenu,
                    "sneak-wrenching must also open settings on the vehicle's plot-space bogey");
            helper.assertTrue(level.getBlockState(plot).is(SimurailBlocks.PHYSICS_BOGEY.get()),
                    "plot-space bogey must remain intact after sneak-wrenching");
            player.closeContainer();

            player.setShiftKeyDown(false);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BRICKS, 2));
            use(player, plot, InteractionHand.MAIN_HAND, Direction.UP);
            helper.assertTrue(!(player.containerMenu instanceof PhysicsBogeyMenu),
                    "placing bricks on a plot-space bogey must not open PhysicsBogeyMenu");
            helper.assertTrue(level.getBlockState(plot.above()).is(Blocks.BRICKS),
                    "bricks must place onto the vehicle's plot-space bogey");
            helper.assertTrue(player.getMainHandItem().getCount() == 1,
                    "survival brick count must decrement cleanly on vehicle bogey");
            helper.succeed();
        } finally {
            Config.SIMURAIL_PROTECT.set(protect);
            vehicle.markRemoved();
        }
    }

    @GameTest(template = "empty", templateNamespace = "dimblend_chassis", timeoutTicks = 100)
    public static void wrenchOpensMenuWithoutRotatingOrDismantlingInBothModes(GameTestHelper helper) {
        boolean protect = Config.SIMURAIL_PROTECT.get();
        try {
            Config.SIMURAIL_PROTECT.set(true);
            BlockPos pos = helper.absolutePos(MID);
            for (GameType mode : new GameType[] {GameType.SURVIVAL, GameType.CREATIVE}) {
                ServerPlayer player = player(helper, mode, new AtomicInteger());
                for (boolean inverted : new boolean[] {false, true}) {
                    BlockState initial = bogey(inverted);
                    helper.setBlock(MID, initial);
                    for (InteractionHand hand : InteractionHand.values()) {
                        for (boolean secondary : new boolean[] {false, true}) {
                            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                            player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
                            player.setItemInHand(hand, AllItems.WRENCH.asStack());
                            player.setShiftKeyDown(secondary);
                            use(player, pos, hand, Direction.UP);
                            helper.assertTrue(player.containerMenu instanceof PhysicsBogeyMenu,
                                    "wrench must open PhysicsBogeyMenu: mode=" + mode
                                            + ", inverted=" + inverted + ", hand=" + hand
                                            + ", secondary=" + secondary);
                            BlockState after = levelState(player, pos);
                            helper.assertTrue(after.is(SimurailBlocks.PHYSICS_BOGEY.get()),
                                    "bogey must stay in place when wrenched: mode=" + mode
                                            + ", secondary=" + secondary);
                            helper.assertTrue(
                                    after.getValue(BlockStateProperties.HORIZONTAL_FACING) == Direction.EAST
                                            && after.getValue(PhysicsBogeyBlock.INVERTED) == inverted,
                                    "bogey facing and inverted flag must remain unchanged");
                            player.closeContainer();
                        }
                    }
                }
            }

            // Direct IWrenchable calls (e.g. Deployer) must also PASS without rotating or dismantling.
            BlockState expected = bogey(false);
            helper.setBlock(MID, expected);
            AtomicInteger syncPackets = new AtomicInteger();
            ServerPlayer survival = player(helper, GameType.SURVIVAL, syncPackets);
            survival.setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack());
            UseOnContext ctx = new UseOnContext(
                    survival, InteractionHand.MAIN_HAND, hit(pos, Direction.UP));
            PhysicsBogeyBlock bogeyBlock = (PhysicsBogeyBlock) SimurailBlocks.PHYSICS_BOGEY.get();
            helper.assertTrue(bogeyBlock.onWrenched(expected, ctx) == InteractionResult.PASS,
                    "direct onWrenched must return PASS");
            helper.assertTrue(bogeyBlock.onSneakWrenched(expected, ctx) == InteractionResult.PASS,
                    "direct onSneakWrenched must return PASS");
            helper.assertTrue(levelState(survival, pos).equals(expected),
                    "direct wrench hooks must leave bogey unrotated and intact");

            int beforeBreakSync = syncPackets.get();
            helper.assertTrue(!survival.gameMode.destroyBlock(pos),
                    "survival breaking must still be rejected");
            helper.assertTrue(levelState(survival, pos).is(SimurailBlocks.PHYSICS_BOGEY.get()),
                    "protected bogey must survive the break attempt");
            helper.assertTrue(syncPackets.get() > beforeBreakSync,
                    "canceled BreakEvent must resync ServerPlayer inventoryMenu");
            helper.succeed();
        } finally {
            Config.SIMURAIL_PROTECT.set(protect);
        }
    }

    @GameTest(template = "empty", templateNamespace = "dimblend_chassis", timeoutTicks = 100)
    public static void blocksAndAxialShaftPlaceOnBogeyWithoutOpeningMenu(GameTestHelper helper) {
        boolean protect = Config.SIMURAIL_PROTECT.get();
        try {
            Config.SIMURAIL_PROTECT.set(true);
            BlockPos pos = helper.absolutePos(MID);
            helper.setBlock(MID, bogey(false));
            helper.setBlock(MID.above(), Blocks.AIR.defaultBlockState());
            helper.setBlock(MID.east(), Blocks.AIR.defaultBlockState());
            ServerPlayer player = player(helper, GameType.SURVIVAL, new AtomicInteger());

            // Standing bricks placement on top of bogey.
            player.setShiftKeyDown(false);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BRICKS, 4));
            player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
            use(player, pos, InteractionHand.MAIN_HAND, Direction.UP);
            helper.assertTrue(!(player.containerMenu instanceof PhysicsBogeyMenu),
                    "standing bricks placement must not open PhysicsBogeyMenu");
            helper.assertTrue(levelState(player, pos.above()).is(Blocks.BRICKS),
                    "standing bricks must place above bogey");
            helper.assertTrue(player.getMainHandItem().getCount() == 3,
                    "standing bricks stack must decrement by 1");
            helper.setBlock(MID.above(), Blocks.AIR.defaultBlockState());

            // Sneaking stone placement on top of bogey.
            player.setShiftKeyDown(true);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STONE, 4));
            use(player, pos, InteractionHand.MAIN_HAND, Direction.UP);
            helper.assertTrue(!(player.containerMenu instanceof PhysicsBogeyMenu),
                    "sneaking stone placement must not open PhysicsBogeyMenu");
            helper.assertTrue(levelState(player, pos.above()).is(Blocks.STONE),
                    "sneaking stone must place above bogey");
            helper.assertTrue(player.getMainHandItem().getCount() == 3,
                    "sneaking stone stack must decrement by 1");
            helper.setBlock(MID.above(), Blocks.AIR.defaultBlockState());

            // Axial Create shaft placement on shaft-facing side (EAST for EAST-facing bogey).
            player.setShiftKeyDown(false);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(AllBlocks.SHAFT.get(), 4));
            use(player, pos, InteractionHand.MAIN_HAND, Direction.EAST);
            helper.assertTrue(!(player.containerMenu instanceof PhysicsBogeyMenu),
                    "axial shaft placement must not open PhysicsBogeyMenu");
            BlockState shaftState = levelState(player, pos.east());
            helper.assertTrue(AllBlocks.SHAFT.has(shaftState),
                    "shaft must place on the shaft-facing side of the bogey");
            helper.assertTrue(shaftState.getValue(ShaftBlock.AXIS) == Direction.Axis.X,
                    "placed shaft must align axially with the X-facing bogey");
            helper.assertTrue(player.getMainHandItem().getCount() == 3,
                    "shaft stack must decrement by 1");
            helper.setBlock(MID.east(), Blocks.AIR.defaultBlockState());
            helper.succeed();
        } finally {
            Config.SIMURAIL_PROTECT.set(protect);
        }
    }

    @GameTest(template = "empty", templateNamespace = "dimblend_chassis", timeoutTicks = 100)
    public static void adventureSpectatorAndCouplerRestrictionsRemainInForce(GameTestHelper helper) {
        boolean protect = Config.SIMURAIL_PROTECT.get();
        boolean coupler = Config.ALLOW_SURVIVAL_COUPLER_INTERACTION.get();
        try {
            Config.SIMURAIL_PROTECT.set(true);
            helper.setBlock(MID, bogey(false));
            BlockPos pos = helper.absolutePos(MID);
            for (GameType mode : new GameType[] {
                    GameType.ADVENTURE, GameType.SPECTATOR, GameType.SURVIVAL, GameType.CREATIVE}) {
                AtomicInteger syncs = new AtomicInteger();
                var player = player(helper, mode, syncs);
                var click = new PlayerInteractEvent.RightClickBlock(
                        player, InteractionHand.MAIN_HAND, pos, hit(pos, Direction.UP));
                NeoForge.EVENT_BUS.post(click);
                boolean shouldCancel = mode == GameType.ADVENTURE || mode == GameType.SPECTATOR;
                helper.assertTrue(click.isCanceled() == shouldCancel,
                        "only creative and survival may configure bogeys, mode=" + mode);
                if (shouldCancel) {
                    helper.assertTrue(syncs.get() > 0,
                            "canceled right-click must resync inventory, mode=" + mode);
                }
            }
            helper.setBlock(MID, SimurailBlocks.AUTOMATIC_COUPLER.getDefaultState());
            AtomicInteger couplerSyncs = new AtomicInteger();
            var player = player(helper, GameType.SURVIVAL, couplerSyncs);
            for (boolean allowed : new boolean[] {false, true}) {
                Config.ALLOW_SURVIVAL_COUPLER_INTERACTION.set(allowed);
                int before = couplerSyncs.get();
                var click = new PlayerInteractEvent.RightClickBlock(
                        player, InteractionHand.MAIN_HAND, pos, hit(pos, Direction.UP));
                NeoForge.EVENT_BUS.post(click);
                helper.assertTrue(click.isCanceled() != allowed,
                        "couplers must retain their independent setting");
                if (!allowed) {
                    helper.assertTrue(couplerSyncs.get() > before,
                            "canceled coupler right-click must resync inventory");
                }
            }
            helper.succeed();
        } finally {
            Config.SIMURAIL_PROTECT.set(protect);
            Config.ALLOW_SURVIVAL_COUPLER_INTERACTION.set(coupler);
        }
    }

    /**
     * F2 物理转向架互斥（用户锁定口径：{@code 便携式引擎 所在网络不能有任何 物理转向架
     * 否则破坏自身并掉落}）：真实便携引擎经传动杆接上真实物理转向架 → tick 末引擎自毁、
     * 按 loot 原地掉落，转向架毫发无损。
     *
     * <p>零转速静置、无燃料也在口径内（同网判定与转速无关）；引擎轴面只在
     * {@code HORIZONTAL_FACING} 一侧（{@code PortableEngineBlock#hasShaftTowards} 精确等于
     * facing），故必须朝西对着传动杆。</p>
     */
    @GameTest(template = "empty", templateNamespace = "dimblend_chassis", timeoutTicks = 200)
    public static void portableEngineSelfDestructsInPhysicsBogeyNetwork(GameTestHelper helper) {
        Block engine = requirePortableEngine(helper);
        BlockPos bogeyPos = new BlockPos(0, 1, 1);
        BlockPos shaftPos = new BlockPos(1, 1, 1);
        BlockPos enginePos = new BlockPos(2, 1, 1);
        enableEngineExclusivity();
        try {
            helper.setBlock(bogeyPos, bogey(false)); // 朝东：轴面沿 X 轴，东西两面都能接杆
            helper.setBlock(shaftPos, axisX(AllBlocks.SHAFT.get().defaultBlockState()));
            helper.setBlock(enginePos, engine.defaultBlockState()
                    .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST));
            assertEngineSeesBogey(helper, helper.absolutePos(enginePos), 1);
        } catch (RuntimeException | Error failure) {
            disableEngineExclusivity();
            throw failure;
        }
        helper.runAfterDelay(20, () -> {
            disableEngineExclusivity(); // 先恢复，断言失败也不污染后续用例
            helper.assertTrue(stateAt(helper, bogeyPos).is(SimurailBlocks.PHYSICS_BOGEY.get()),
                    "the physics bogey must survive: only the portable engine breaks");
            helper.assertTrue(stateAt(helper, enginePos).isAir(),
                    "the portable engine must break itself when its network contains a physics bogey");
            helper.assertTrue(hasDropNear(helper, enginePos, engine.asItem()),
                    "the broken portable engine must drop itself where it stood");
            helper.succeed();
        });
    }

    /** 控制组一：中间隔着空气 → 不同网，引擎必须留下。 */
    @GameTest(template = "empty", templateNamespace = "dimblend_chassis", timeoutTicks = 200)
    public static void portableEngineSeparatedByAirSurvives(GameTestHelper helper) {
        assertSeparatedEngineSurvives(helper, Blocks.AIR.defaultBlockState(), false);
    }

    /** 控制组二：中间是通电离合器（红石在正上方）→ 两侧不同网，引擎必须留下。 */
    @GameTest(template = "empty", templateNamespace = "dimblend_chassis", timeoutTicks = 200)
    public static void portableEngineSeparatedByPoweredClutchSurvives(GameTestHelper helper) {
        BlockState clutch = axisX(AllBlocks.CLUTCH.get().defaultBlockState())
                .setValue(BlockStateProperties.POWERED, true);
        assertSeparatedEngineSurvives(helper, clutch, true);
    }

    /**
     * 规则 1 是“<b>整网</b>全毁”：两台真实便携引擎夹着一台真实物理转向架时，结算必须
     * 一次拆掉两台，只拆“扫描起点那一台”就是漏拆（老引擎会带着转向架继续跑）。
     *
     * <p>拓扑说明：引擎轴面只在 {@code HORIZONTAL_FACING} 一侧、转向架轴面沿
     * {@code HORIZONTAL_FACING} 轴，而 {@code dimblend_chassis:empty} 只有 3×3×3——
     * 所以双引擎只能“引擎-转向架-引擎”直接夹住（带传动杆的链路见单引擎用例）。</p>
     */
    @GameTest(template = "empty", templateNamespace = "dimblend_chassis", timeoutTicks = 200)
    public static void multiEngineNetworkWithPhysicsBogeyDestroysEveryEngine(GameTestHelper helper) {
        Block engine = requirePortableEngine(helper);
        BlockPos bogeyPos = new BlockPos(1, 1, 1);
        BlockPos westEnginePos = new BlockPos(0, 1, 1);
        BlockPos eastEnginePos = new BlockPos(2, 1, 1);
        enableEngineExclusivity();
        try {
            helper.setBlock(bogeyPos, bogey(false));
            helper.setBlock(westEnginePos, engine.defaultBlockState()
                    .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST));
            helper.setBlock(eastEnginePos, engine.defaultBlockState()
                    .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST));
            assertEngineSeesBogey(helper, helper.absolutePos(westEnginePos), 2);
        } catch (RuntimeException | Error failure) {
            disableEngineExclusivity();
            throw failure;
        }
        helper.runAfterDelay(20, () -> {
            disableEngineExclusivity();
            helper.assertTrue(stateAt(helper, bogeyPos).is(SimurailBlocks.PHYSICS_BOGEY.get()),
                    "the physics bogey must survive");
            helper.assertTrue(stateAt(helper, westEnginePos).isAir() && stateAt(helper, eastEnginePos).isAir(),
                    "every portable engine in a bogey network must break, not only the scanned one"
                            + " (west=" + stateAt(helper, westEnginePos)
                            + ", east=" + stateAt(helper, eastEnginePos) + ")");
            // 两台引擎只隔 2 格：20 tick 的水平滑行 + 原版 ItemEntity#mergeWithNeighbours
            // 足以把西侧的掉落带出 0.75 余量的单格盒，甚至与东侧掉落合并成一堆。
            // 所以改判“网络盒内总掉落数精确等于两台”，不再按单格定位。
            List<ItemEntity> drops = helper.getLevel().getEntitiesOfClass(ItemEntity.class,
                    new AABB(helper.absolutePos(westEnginePos)).minmax(new AABB(helper.absolutePos(eastEnginePos)))
                            .inflate(2.5D));
            int engineDropCount = countItems(drops, engine.asItem());
            helper.assertTrue(engineDropCount == 2,
                    "both engines must drop themselves inside the network box (exactly 2, got "
                            + engineDropCount + "): " + items(drops));
            helper.succeed();
        });
    }

    /**
     * P1 回归：带燃料的便携引擎装在 Sable 载具（子层级）上自毁时，<b>燃料必须跟着引擎本体
     * 一起落在世界侧</b>。
     *
     * <p>投影路径上的两个坑都锁在这里：引擎 loot 表只有本体，燃料只由
     * {@code PortableEngineBlock#onRemove} 从 {@code inventory} 槽 0 丢在方块自身坐标上；
     * 而 BE 是 {@code Clearable} 但不是 {@code Container}，清空内容物会让燃料<b>彻底消失</b>，
     * 即便不清空也只会撒在 plot 存储格（玩家够不到的远离坐标）。</p>
     *
     * <p>燃料数写死为 {@link #FUEL_COUNT}：预置了 {@link #PRESET_BURN_TIME} 的 burnTime，
     * 引擎 tick 不会从槽里取走燃料，所以“4 煤”是确定值而不是近似值。</p>
     *
     * <p>就绪等待走本类的 tick 轮询（{@link #awaitEngineBroken}），不用
     * {@code GameTestSableRules.await} 的 10 秒墙钟上限：CASTAWAYL 实测繁忙宿主单 tick 就
     * 超过 10 秒，墙钟口径会在 poll #1 把还没跑到第一 tick 的引擎判死。世界坐标查询另按
     * 实体实际坐标过滤（{@code worldBox} 谓词），防 Sable 把 plot 盒反向投影后混进来的
     * 子层级掉落被当成“世界侧掉落”计数。</p>
     */
    @GameTest(template = "empty", templateNamespace = "dimblend_chassis", timeoutTicks = 600)
    public static void fueledSableMountedEngineDropsFuelAtWorldPosition(GameTestHelper helper) {
        Block engine = requirePortableEngine(helper);
        enableEngineExclusivity();
        SableEngineFixture fixture;
        try {
            fixture = assembleFueledEngineVehicle(helper, engine);
            assertEngineSeesBogey(helper, fixture.plotEngine(), 1);
        } catch (RuntimeException | Error failure) {
            disableEngineExclusivity();
            throw failure;
        }
        ServerSubLevel assembled = fixture.vehicle();
        BlockPos plotEngine = fixture.plotEngine();
        BlockPos plotBogey = fixture.plotBogey();
        AABB plotBox = boxAround(List.of(fixture.plotBogey(), fixture.plotShaft(), fixture.plotEngine()));
        Runnable cleanup = () -> {
            disableEngineExclusivity();
            assembled.markRemoved();
        };
        Runnable onReady = () -> {
            try {
                ServerLevel level = helper.getLevel();
                helper.assertTrue(level.getBlockState(plotBogey).is(SimurailBlocks.PHYSICS_BOGEY.get()),
                        "the physics bogey on the vehicle must survive the engine break");
                BlockPos worldNow = SableWorldPosition.projectBlock(level, plotEngine);
                // 4.0 的余量：本体与燃料都丢在同一个世界坐标上，水平偏移上限 0.75、垂直合并余量小，
                // 24.0 会把载具附近别的用例/别的掉落整片收进来，`>=` 就不再能证明"本用例这 4 煤"。
                AABB worldBox = new AABB(worldNow).inflate(4.0D);
                // Sable 的 Level#getEntitiesOfClass 会把 worldBox 反向投影回子层级再查，plot 存储格里
                // 没搬走的掉落会以"世界坐标"混进来（或反过来）。所以再按实体的真实坐标过一遍，
                // 只有确实落在世界盒内的才算"落在世界侧"。
                List<ItemEntity> drops = level.getEntitiesOfClass(ItemEntity.class, worldBox,
                        entity -> entity.isAlive() && worldBox.contains(entity.position()));
                int engineCount = countItems(drops, engine.asItem());
                int coalCount = countItems(drops, Items.COAL);
                helper.assertTrue(engineCount == 1,
                        "the broken engine must drop exactly one item in world space (got "
                                + engineCount + "): " + items(drops));
                helper.assertTrue(coalCount == FUEL_COUNT,
                        "the fuel stack (" + FUEL_COUNT + " coal) must drop exactly once in world space"
                                + " instead of vanishing / staying at sublevel coordinates (got "
                                + coalCount + "): " + items(drops));
                // Sable 的 Level#getEntitiesOfClass(plotBox) 会先把 plotBox 投影到世界空间再查，
                // 于是把上面那些世界侧掉落原样返回——不按实际坐标过滤就是必然假红。
                List<ItemEntity> abandoned = level.getEntitiesOfClass(ItemEntity.class, plotBox,
                        entity -> entity.isAlive() && plotBox.contains(entity.position()));
                helper.assertTrue(abandoned.isEmpty(),
                        "no drop may be left at sublevel (plot) coordinates: " + items(abandoned));
            } finally {
                cleanup.run();
            }
            helper.succeed();
        };
        awaitEngineBroken(helper, helper.getLevel(), plotEngine, plotBogey, cleanup, onReady, 0, 0);
    }

    /**
     * tick 轮询引擎自毁（每 tick 一次，最多 {@value #ENGINE_BREAK_MAX_POLLS} tick）：
     * {@code plotEngine} 连续 {@value #ENGINE_BREAK_STABLE_TICKS} tick 为空气才回调
     * {@code onReady}。超时先 {@code cleanup}（关互斥开关 + 拆载具）再 {@code helper.fail}，
     * 与 {@code GameTestSableRules.await} 的清理口径一致。
     *
     * <p>为什么不用 {@code GameTestSableRules.await}：它带 10 秒<b>墙钟</b>上限，而 GameTest
     * 每 tick 都在忙服务器（区块、物理、GC），繁忙宿主实测单 tick 就超过 10 秒，轮询 #1
     * 直接 abort——引擎连第一 tick 都还没跑到。这里只数 tick，慢主机只会等更久、不会假红。</p>
     */
    private static void awaitEngineBroken(GameTestHelper helper, ServerLevel level, BlockPos plotEngine,
            BlockPos plotBogey, Runnable cleanup, Runnable onReady, int polls, int streak) {
        int nextStreak = level.getBlockState(plotEngine).isAir() ? streak + 1 : 0;
        if (nextStreak >= ENGINE_BREAK_STABLE_TICKS) {
            onReady.run();
            return;
        }
        if (polls >= ENGINE_BREAK_MAX_POLLS) {
            String diagnostic = "plotEngine=" + level.getBlockState(plotEngine)
                    + ", plotBogey=" + level.getBlockState(plotBogey);
            cleanup.run();
            helper.fail("fueled portable engine on a Sable vehicle did not break within "
                    + ENGINE_BREAK_MAX_POLLS + " ticks; " + diagnostic);
            return;
        }
        helper.runAfterDelay(1, () -> awaitEngineBroken(helper, level, plotEngine, plotBogey,
                cleanup, onReady, polls + 1, nextStreak));
    }

    private static void assertSeparatedEngineSurvives(GameTestHelper helper, BlockState middle, boolean power) {
        Block engine = requirePortableEngine(helper);
        BlockPos bogeyPos = new BlockPos(0, 1, 1);
        BlockPos middlePos = new BlockPos(1, 1, 1);
        BlockPos enginePos = new BlockPos(2, 1, 1);
        enableEngineExclusivity();
        try {
            helper.setBlock(bogeyPos, bogey(false));
            if (power) {
                helper.setBlock(middlePos.above(), Blocks.REDSTONE_BLOCK.defaultBlockState());
            }
            helper.setBlock(middlePos, middle);
            helper.setBlock(enginePos, engine.defaultBlockState()
                    .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST));
            if (power) {
                helper.assertBlockProperty(middlePos, BlockStateProperties.POWERED, true);
            }
            KineticComponentScan.ScanResult result = KineticComponentScan.scanComponent(
                    helper.getLevel(), helper.absolutePos(enginePos), new HashSet<>(),
                    PortableEngineExclusivity::isPortableEngine, PortableEngineExclusivity::isPhysicsBogey);
            helper.assertTrue(!result.hasForbidden(),
                    "fixture: " + middle.getBlock() + " must separate the engine from the bogey");
        } catch (RuntimeException | Error failure) {
            disableEngineExclusivity();
            throw failure;
        }
        helper.runAfterDelay(20, () -> {
            disableEngineExclusivity();
            helper.assertTrue(stateAt(helper, enginePos).is(engine),
                    "a portable engine separated from the physics bogey must survive");
            helper.assertTrue(stateAt(helper, bogeyPos).is(SimurailBlocks.PHYSICS_BOGEY.get()),
                    "the physics bogey must survive as well");
            helper.succeed();
        });
    }

    /**
     * 真实夹具的硬前提：{@code simulated} 由 create-aeronautics-bundled 的 JarJar 提供，
     * 只有整合包夹具（{@code -PchassisModsDir} 指向安装目录）才在场。
     *
     * <p>缺席必须<b>失败</b>，不能 SKIP：这些用例是“真方块真接线”的端到端验证，
     * 静默 {@code succeed()} 会让“夹具没装上”伪装成“互斥已修好”（就是本轮审计抓到的假绿来源）。
     * 同一个 {@code helper.fail} 也守 {@code simurail:physics_bogey}——本类其余用例都直接用
     * {@code SimurailBlocks.PHYSICS_BOGEY}，它缺席时整个类根本不该被注册。</p>
     */
    private static Block requirePortableEngine(GameTestHelper helper) {
        requireBlock(helper, "simurail", "physics_bogey",
                "物理转向架夹具（dimblend/libs 的 simurail，运行时由 -PchassisModsDir 载入）");
        return requireBlock(helper, "simulated", "red_portable_engine",
                "便携引擎夹具（create-aeronautics-bundled 的 JarJar，运行时由 -PchassisModsDir 载入）");
    }

    private static Block requireBlock(GameTestHelper helper, String namespace, String path, String what) {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(namespace, path);
        if (!BuiltInRegistries.BLOCK.containsKey(id)) {
            helper.fail(what + " " + id + " 不在场：本套件必须用"
                    + " -PwithChassis -PchassisModsDir=<整合包 mods 目录> 运行，"
                    + "否则引擎/转向架互斥的端到端路径根本没被验证");
        }
        return BuiltInRegistries.BLOCK.get(id);
    }

    /**
     * 前置断言：引擎确实与物理转向架同网（布局即夹具，接不上要立刻看见而不是误判成“已修好”）。
     *
     * @param enginePos <b>绝对</b>坐标：普通方块传 {@code helper.absolutePos(rel)}，
     *                  Sable 载具上的方块传 plot 坐标
     */
    private static void assertEngineSeesBogey(GameTestHelper helper, BlockPos enginePos, int expectedEngines) {
        KineticComponentScan.ScanResult result = KineticComponentScan.scanComponent(
                helper.getLevel(), enginePos, new HashSet<>(),
                PortableEngineExclusivity::isPortableEngine, PortableEngineExclusivity::isPhysicsBogey);
        helper.assertTrue(result.matched().size() == expectedEngines,
                "fixture: expected " + expectedEngines + " portable engine(s) in the component (got "
                        + result.matched().size() + ")");
        helper.assertTrue(result.hasForbidden(),
                "fixture: the engine must be connected to simurail:physics_bogey (Create connection rules)");
    }

    /**
     * 便携引擎互斥开关的引用计数。本类有五个引擎用例都要它打开，而 GameTest 同批并发跑：
     * 谁先结束就把开关还原，会把还在跑的用例半路关掉（静默变成“引擎不该毁时毁了/该毁时没毁”）。
     * 第一个 acquire 记快照并打开，最后一个 release 还原。
     */
    private static int engineExclusivityHolders;
    private static boolean engineExclusivitySaved;

    private static void enableEngineExclusivity() {
        if (engineExclusivityHolders++ == 0) {
            engineExclusivitySaved = Config.PORTABLE_ENGINE_EXCLUSIVITY.get();
            Config.PORTABLE_ENGINE_EXCLUSIVITY.set(true);
        }
    }

    private static void disableEngineExclusivity() {
        if (engineExclusivityHolders == 0 || --engineExclusivityHolders > 0) {
            return;
        }
        Config.PORTABLE_ENGINE_EXCLUSIVITY.set(engineExclusivitySaved);
    }

    private static BlockState stateAt(GameTestHelper helper, BlockPos rel) {
        return helper.getLevel().getBlockState(helper.absolutePos(rel));
    }

    /** 掉落物会被随机初速抛离半格，给足 2 格余量（同 {@code SpawnerAndHopperGameTests} 的捡取区间口径）。 */
    private static boolean hasDropNear(GameTestHelper helper, BlockPos rel, Item item) {
        AABB area = new AABB(helper.absolutePos(rel)).inflate(2.0D);
        return !helper.getLevel().getEntitiesOfClass(ItemEntity.class, area,
                entity -> entity.isAlive() && entity.getItem().is(item)).isEmpty();
    }

    /**
     * 按<b>实体身份</b>去重后累加某一物品的总堆叠数：同一堆被合并成 2 个也算 2。
     *
     * <p>去重不是洁癖：Sable 的 {@code Level#getEntitiesOfClass} 对 plot 盒子会先投影到世界空间再查，
     * 同一实体有可能在一次查询里出现多份，直接 {@code sum} 会把“4 煤”数成 8。</p>
     */
    private static int countItems(List<ItemEntity> entities, Item item) {
        HashSet<Integer> seen = new HashSet<>();
        int total = 0;
        for (ItemEntity entity : entities) {
            if (!entity.isAlive() || !entity.getItem().is(item) || !seen.add(entity.getId())) {
                continue;
            }
            total += entity.getItem().getCount();
        }
        return total;
    }

    private static String items(List<ItemEntity> entities) {
        return entities.stream().map(entity -> entity.getItem() + "@" + entity.blockPosition()).toList().toString();
    }

    /**
     * 三格的联合盒。余量只给 {@code 0.75} 而不是几格：{@code popResource} 的水平偏移上限是
     * {@code 0.75}（{@code Containers.dropItemStack} 的 {@code random*0.5+0.25}），够装自家
     * 掉落，又不会把同批并发用例在 plot 存储区旁边掉的物品算进来。
     */
    private static AABB boxAround(List<BlockPos> positions) {
        AABB box = null;
        for (BlockPos pos : positions) {
            AABB cell = new AABB(pos);
            box = box == null ? cell : box.minmax(cell);
        }
        return box == null ? new AABB(Vec3.ZERO, Vec3.ZERO) : box.inflate(0.75D);
    }

    private static BlockPos plotPos(GameTestHelper helper, ServerSubLevel vehicle, BlockPos rel) {
        return BlockPos.containing(vehicle.logicalPose().transformPositionInverse(
                Vec3.atCenterOf(helper.absolutePos(rel))));
    }

    /** 带燃料的 Sable 引擎夹具：plot 内的三个方块坐标（载具移动不改 plot 内坐标）。 */
    private record SableEngineFixture(ServerSubLevel vehicle, BlockPos plotBogey, BlockPos plotShaft,
                                      BlockPos plotEngine) {
    }

    /**
     * 装配“转向架 - 传动杆 - 带燃料引擎”的三格 Sable 载具。
     *
     * <p>燃料在<b>装配前</b>写进世界侧的引擎 BE：{@code SubLevelAssemblyHelper#moveBlocks}
     * 先 {@code saveWithFullMetadata}、再 {@code Clearable.tryClear}、再在新位置
     * {@code loadWithComponents}，所以燃料与预置 burnTime 会整体搬进 plot。装配后再核对一遍
     * plot 内的燃料数——“装配丢掉内容物”必须当夹具错误立刻暴露，而不是被后面的掉落断言掩盖。</p>
     */
    private static SableEngineFixture assembleFueledEngineVehicle(GameTestHelper helper, Block engine) {
        ServerLevel level = helper.getLevel();
        BlockPos bogeyRel = new BlockPos(0, 1, 1);
        BlockPos shaftRel = new BlockPos(1, 1, 1);
        BlockPos engineRel = new BlockPos(2, 1, 1);
        helper.setBlock(bogeyRel, bogey(false));
        helper.setBlock(shaftRel, axisX(AllBlocks.SHAFT.get().defaultBlockState()));
        helper.setBlock(engineRel, engine.defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST));
        loadFuel(helper, engineRel);
        List<BlockPos> worlds = List.of(helper.absolutePos(bogeyRel), helper.absolutePos(shaftRel),
                helper.absolutePos(engineRel));
        ServerSubLevel vehicle = SubLevelAssemblyHelper.assembleBlocks(level, worlds.get(0), worlds,
                new BoundingBox3i(worlds.get(0), worlds.get(2)));
        helper.assertTrue(vehicle != null, "fixture: the engine line must assemble into a Sable vehicle");
        BlockPos plotBogey = plotPos(helper, vehicle, bogeyRel);
        BlockPos plotShaft = plotPos(helper, vehicle, shaftRel);
        BlockPos plotEngine = plotPos(helper, vehicle, engineRel);
        helper.assertTrue(level.getBlockState(plotEngine).is(engine),
                "fixture: the engine must be loaded in its plot at " + plotEngine);
        helper.assertTrue(level.getBlockState(plotBogey).is(SimurailBlocks.PHYSICS_BOGEY.get()),
                "fixture: the bogey must be loaded in its plot at " + plotBogey);
        Container plotInventory = PortableEngineFuelDrop.itemContainerOf(level.getBlockEntity(plotEngine));
        helper.assertTrue(plotInventory != null && plotInventory.getItem(0).is(Items.COAL)
                        && plotInventory.getItem(0).getCount() == FUEL_COUNT,
                "fixture: the fuel stack must survive assembly into the plot");
        return new SableEngineFixture(vehicle, plotBogey, plotShaft, plotEngine);
    }

    /** 把燃料塞进真实 BE 的物品容器（反射，零 simulated 编译依赖）并预置 burnTime。 */
    private static void loadFuel(GameTestHelper helper, BlockPos rel) {
        BlockEntity blockEntity = helper.getBlockEntity(rel);
        Container inventory = PortableEngineFuelDrop.itemContainerOf(blockEntity);
        helper.assertTrue(inventory != null,
                "fixture: the portable engine BE must expose its item container (public inventory field)");
        inventory.setItem(0, new ItemStack(Items.COAL, FUEL_COUNT));
        helper.assertTrue(inventory.getItem(0).is(Items.COAL) && inventory.getItem(0).getCount() == FUEL_COUNT,
                "fixture: fuel must land in slot 0");
        setBurnTime(helper, blockEntity, PRESET_BURN_TIME);
    }

    /** 预置 burnTime（Simulated 1.3.0 字节码核实 {@code setCurrentBurnTime}/{@code getCurrentBurnTime} 均 public）。 */
    private static void setBurnTime(GameTestHelper helper, BlockEntity blockEntity, int ticks) {
        try {
            Method setter = blockEntity.getClass().getMethod("setCurrentBurnTime", int.class);
            setter.invoke(blockEntity, ticks);
            Method getter = blockEntity.getClass().getMethod("getCurrentBurnTime");
            helper.assertTrue(((Integer) getter.invoke(blockEntity)) == ticks,
                    "fixture: burn time must be preset to " + ticks);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            helper.fail("fixture: simulated portable engine burn-time API changed: " + failure);
        }
    }

    private static BlockState axisX(BlockState state) {
        return state.setValue(BlockStateProperties.AXIS, Direction.Axis.X);
    }

    private static BlockState bogey(boolean inverted) {
        return SimurailBlocks.PHYSICS_BOGEY.getDefaultState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST)
                .setValue(PhysicsBogeyBlock.INVERTED, inverted);
    }

    private static BlockState levelState(ServerPlayer player, BlockPos pos) {
        return player.level().getBlockState(pos);
    }

    private static InteractionResult useBothHandsLikeClient(
            ServerPlayer player, BlockPos pos, Direction face) {
        for (InteractionHand hand : InteractionHand.values()) {
            InteractionResult result = use(player, pos, hand, face);
            if (result.consumesAction()) {
                return result;
            }
        }
        return InteractionResult.PASS;
    }

    private static InteractionResult use(
            ServerPlayer player, BlockPos pos, InteractionHand hand, Direction face) {
        return player.gameMode.useItemOn(
                player, player.level(), player.getItemInHand(hand), hand, hit(pos, face));
    }

    private static BlockHitResult hit(BlockPos pos, Direction face) {
        Vec3 clickPoint = pos.getCenter().add(
                face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
        return new BlockHitResult(clickPoint, face, pos, false);
    }

    private static ServerPlayer player(
            GameTestHelper helper, GameType mode, AtomicInteger inventorySyncCount) {
        var level = helper.getLevel();
        var player = new ServerPlayer(
                level.getServer(),
                level,
                new com.mojang.authlib.GameProfile(UUID.randomUUID(), "bogey-test"),
                ClientInformation.createDefault());
        new ServerGamePacketListenerImpl(
                level.getServer(),
                new Connection(PacketFlow.SERVERBOUND),
                player,
                CommonListenerCookie.createInitial(player.getGameProfile(), false)) {
            @Override
            public void send(Packet<?> packet) {
                if (packet instanceof ClientboundContainerSetContentPacket) {
                    inventorySyncCount.incrementAndGet();
                }
            }
        };
        player.initInventoryMenu();
        player.gameMode.changeGameModeForPlayer(mode);
        player.setPos(Vec3.atCenterOf(helper.absolutePos(MID.above(3))));
        return player;
    }

    private SimurailBogeyInteractionGameTests() {
    }
}
