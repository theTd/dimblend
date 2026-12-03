package dimblend.blocks.gametest;

import java.util.List;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.decoration.bracket.BracketBlock;
import com.simibubi.create.content.decoration.bracket.BracketedBlockEntityBehaviour;
import com.simibubi.create.content.equipment.wrench.IWrenchable;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;

import dev.propulsionteam.propulsionsimulated.content.cable.fe.FeCableBlock;
import dimblend.blocks.compat.createpropulsion.CableBracketBehaviour;
import dimblend.blocks.compat.createpropulsion.CableBracketRules;
import dimblend.blocks.compat.createpropulsion.CableBracketSupport;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * cable 支架的 GameTest（仅在 create + createpropulsion 同时在场时注册，dev 下
 * {@code ./gradlew :dimblend-blocks:runGameTestServer -PwithPropulsion}）。
 *
 * <p>单测 {@code CableBracketRulesTest} 只钉"轴/转换"这类纯函数；这里跑真正的世界路径：
 * 注入是否在构造期就挂上行为、安装/替换/扣返、扳手入口、形状失效掉落、NBT 重建与客户端空包清理。</p>
 *
 * <p><b>为什么安装用例直接调 {@link CableBracketSupport#tryInstallBracket} 而不是 post
 * {@code PlayerInteractEvent.RightClickBlock}</b>：无头 GameTest 里没有客户端，且把合成事件丢进全局
 * {@code NeoForge.EVENT_BUS} 会连带触发 Create/Sable 等旁观者的监听器（对方假定真实玩家，可能在
 * 无人服务器上 NPE），失败原因会污染本测试。事件层本身只是"过滤 + 结果映射"的薄壳
 * （{@code CableBrackets#onRightClickBlock}），与加压管道同构，实际入口留给实机验证；
 * 这里调用的是事件命中后执行的同一份逻辑，普通/潜行两条路径都覆盖（潜行只影响是否走
 * {@code BlockState#useItemOn}，不影响本逻辑）。</p>
 */
@PrefixGameTestTemplate(false)
public final class CableBracketGameTest {

    /** 与 {@code WaterBucketLavaQuenchGameTest}/{@code TrainPressuredTubeGameTest} 共用 9x5x9 模板的中心格。 */
    private static final BlockPos CENTER = new BlockPos(4, 1, 4);

    private static final ResourceLocation CABLE_ID =
            ResourceLocation.fromNamespaceAndPath("createpropulsion", "cable");

    private CableBracketGameTest() {
    }

    // ------------------------------------------------------------------ 用例

    /**
     * 行为必须在方块实体构造期就挂上：晚到"第一次读 NBT"（{@code BlockEntityBehaviourEvent}）的写法
     * 在客户端会被支架同步包抢跑，表现为偶尔看不到支架。这里放完三格直线就立刻查，不跳 tick。
     */
    @GameTest(template = "empty_9x5x9", templateNamespace = "dimblend_blocks")
    public static void bracketBehaviourExistsBeforeFirstTick(GameTestHelper helper) {
        reset(helper);
        FeCableBlock cable = cable(helper);
        placeStraightLine(helper, cable);

        helper.assertTrue(CableBracketRules.straightAxis(helper.getBlockState(CENTER)) == Direction.Axis.X,
                "西-中-东三格应构成 X 轴直通，实际 " + helper.getBlockState(CENTER));
        BracketedBlockEntityBehaviour behaviour = bracketBehaviour(helper, CENTER);
        helper.assertTrue(behaviour instanceof CableBracketBehaviour,
                "cable 方块实体必须在首个 tick 前就挂上 CableBracketBehaviour");
        helper.assertTrue(behaviour != null && !behaviour.isBracketPresent(), "新放的 cable 不应自带支架");
        helper.succeed();
    }

    /** 普通右键（点击北面）：装木制支架、朝向/底座正确、生存扣一件、无掉落物。 */
    @GameTest(template = "empty_9x5x9", templateNamespace = "dimblend_blocks")
    public static void normalClickInstallsWoodenBracketAndConsumesOne(GameTestHelper helper) {
        reset(helper);
        FeCableBlock cable = cable(helper);
        placeStraightLine(helper, cable);

        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        ItemStack stack = new ItemStack(AllBlocks.WOODEN_BRACKET.get().asItem(), 2);
        ItemInteractionResult result = CableBracketSupport.tryInstallBracket(stack, helper.getBlockState(CENTER),
                helper.getLevel(), helper.absolutePos(CENTER), player, Direction.NORTH);

        helper.assertTrue(result == ItemInteractionResult.SUCCESS, "普通右键安装应返回 SUCCESS，实际 " + result);
        helper.assertTrue(stack.getCount() == 1, "生存模式应扣 1 件，实际剩 " + stack.getCount());
        BlockState bracket = bracketOf(helper, CENTER);
        helper.assertTrue(bracket != null && bracket.is(AllBlocks.WOODEN_BRACKET.get()), "应装上木制支架");
        helper.assertTrue(bracket.getValue(BracketBlock.TYPE) == BracketBlock.BracketType.SHAFT,
                "cable 支架统一用 SHAFT 底座");
        helper.assertTrue(bracket.getValue(BracketBlock.FACING) == Direction.NORTH, "点击北面，支架应朝北");
        helper.assertTrue(bracket.getValue(BracketBlock.AXIS_ALONG_FIRST_COORDINATE),
                "X 轴管道 + 北面：AXIS_ALONG_FIRST_COORDINATE 应为 true");
        assertNoDroppedItems(helper);
        helper.succeed();
    }

    /** 潜行放置：同一入口换材质，旧木制支架回背包、金属扣一件、世界里不掉东西。 */
    @GameTest(template = "empty_9x5x9", templateNamespace = "dimblend_blocks")
    public static void sneakingPlacementReplacesBracketAndReturnsOldOne(GameTestHelper helper) {
        reset(helper);
        FeCableBlock cable = cable(helper);
        placeStraightLine(helper, cable);

        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        ItemStack wooden = new ItemStack(AllBlocks.WOODEN_BRACKET.get().asItem(), 1);
        CableBracketSupport.tryInstallBracket(wooden, helper.getBlockState(CENTER), helper.getLevel(),
                helper.absolutePos(CENTER), player, Direction.NORTH);
        helper.assertTrue(wooden.isEmpty(), "第一件木制支架应被扣掉");

        // 潜行只改变"谁能走到这段逻辑"，不改逻辑本身：事件层对普通/潜行一视同仁。
        player.setShiftKeyDown(true);
        ItemStack metal = new ItemStack(AllBlocks.METAL_BRACKET.get().asItem(), 1);
        ItemInteractionResult result = CableBracketSupport.tryInstallBracket(metal, helper.getBlockState(CENTER),
                helper.getLevel(), helper.absolutePos(CENTER), player, Direction.NORTH);
        helper.assertTrue(result == ItemInteractionResult.SUCCESS, "潜行安装应返回 SUCCESS，实际 " + result);
        helper.assertTrue(metal.isEmpty(), "金属支架应被扣掉");

        BlockState bracket = bracketOf(helper, CENTER);
        helper.assertTrue(bracket != null && bracket.is(AllBlocks.METAL_BRACKET.get()), "支架应换成金属材质");
        helper.assertTrue(countInInventory(player, AllBlocks.WOODEN_BRACKET.get()) == 1,
                "换下的木制支架应回到玩家背包，实际 " + countInInventory(player, AllBlocks.WOODEN_BRACKET.get()));
        assertNoDroppedItems(helper);
        helper.succeed();
    }

    /** 同状态重复放：返回 SUCCESS 但不扣件（与 Create 原版一致）。 */
    @GameTest(template = "empty_9x5x9", templateNamespace = "dimblend_blocks")
    public static void repeatedSameBracketDoesNotConsume(GameTestHelper helper) {
        reset(helper);
        FeCableBlock cable = cable(helper);
        placeStraightLine(helper, cable);
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);

        CableBracketSupport.tryInstallBracket(new ItemStack(AllBlocks.WOODEN_BRACKET.get().asItem(), 1),
                helper.getBlockState(CENTER), helper.getLevel(), helper.absolutePos(CENTER), player, Direction.NORTH);

        ItemStack again = new ItemStack(AllBlocks.WOODEN_BRACKET.get().asItem(), 1);
        ItemInteractionResult result = CableBracketSupport.tryInstallBracket(again, helper.getBlockState(CENTER),
                helper.getLevel(), helper.absolutePos(CENTER), player, Direction.NORTH);
        helper.assertTrue(result == ItemInteractionResult.SUCCESS, "重复安装应返回 SUCCESS，实际 " + result);
        helper.assertTrue(again.getCount() == 1, "同状态重复安装不应扣件，实际剩 " + again.getCount());
        helper.succeed();
    }

    /**
     * 扳手入口（{@code FeCableBlock#onWrenched} 的真实分发）：先拆支架、立刻短路，
     * 那一下不得翻转 {@code *_disabled}（否则拆支架会顺手改形状）。
     */
    @GameTest(template = "empty_9x5x9", templateNamespace = "dimblend_blocks")
    public static void wrenchRemovesBracketBeforeShapeToggle(GameTestHelper helper) {
        reset(helper);
        FeCableBlock cable = cable(helper);
        placeStraightLine(helper, cable);

        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        ItemStack metal = new ItemStack(AllBlocks.METAL_BRACKET.get().asItem(), 1);
        CableBracketSupport.tryInstallBracket(metal, helper.getBlockState(CENTER), helper.getLevel(),
                helper.absolutePos(CENTER), player, Direction.NORTH);
        helper.assertTrue(metal.isEmpty(), "金属支架应被扣掉");
        BlockState before = helper.getBlockState(CENTER);

        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(AllItems.WRENCH.get()));
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(helper.absolutePos(CENTER)), Direction.NORTH,
                helper.absolutePos(CENTER), false);
        UseOnContext context = new UseOnContext(player, InteractionHand.MAIN_HAND, hit);
        InteractionResult result = ((IWrenchable) before.getBlock()).onWrenched(before, context);

        helper.assertTrue(result == InteractionResult.SUCCESS, "扳手拆支架应返回 SUCCESS，实际 " + result);
        helper.assertTrue(helper.getBlockState(CENTER) == before,
                "拆支架那一下不应翻转 *_disabled（方块状态必须原地不动），实际 " + helper.getBlockState(CENTER));
        helper.assertTrue(!hasBracket(helper, CENTER), "支架应已被拆掉");
        helper.assertTrue(countInInventory(player, AllBlocks.METAL_BRACKET.get()) == 1,
                "拆下的金属支架应回到玩家背包");
        assertNoDroppedItems(helper);
        helper.succeed();
    }

    /**
     * 等轴 {@code *_disabled} 翻转（扳手把"本就未连接"的上方向禁用位取反）：轴没变，
     * 支架必须保留——这是旧"任意状态变化就掉"口径的假红点。
     */
    @GameTest(template = "empty_9x5x9", templateNamespace = "dimblend_blocks")
    public static void unrelatedDisabledFlipKeepsBracket(GameTestHelper helper) {
        reset(helper);
        FeCableBlock cable = cable(helper);
        placeStraightLine(helper, cable);

        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        CableBracketSupport.tryInstallBracket(new ItemStack(AllBlocks.METAL_BRACKET.get().asItem(), 1),
                helper.getBlockState(CENTER), helper.getLevel(), helper.absolutePos(CENTER), player, Direction.NORTH);

        helper.setBlock(CENTER, helper.getBlockState(CENTER).setValue(FeCableBlock.UP_DISABLED, true));
        helper.assertTrue(CableBracketRules.straightAxis(helper.getBlockState(CENTER)) == Direction.Axis.X,
                "禁用未连接的上方向不应改变直通轴");
        helper.assertTrue(hasBracket(helper, CENTER), "等轴禁用位翻转不应拆掉支架");
        assertNoDroppedItems(helper);
        helper.succeed();
    }

    /** 变折角（上方向接上一根 cable）：直通轴变 null，只掉 1 件。 */
    @GameTest(template = "empty_9x5x9", templateNamespace = "dimblend_blocks")
    public static void becomingElbowDropsOneBracket(GameTestHelper helper) {
        reset(helper);
        FeCableBlock cable = cable(helper);
        placeStraightLine(helper, cable);

        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        CableBracketSupport.tryInstallBracket(new ItemStack(AllBlocks.METAL_BRACKET.get().asItem(), 1),
                helper.getBlockState(CENTER), helper.getLevel(), helper.absolutePos(CENTER), player, Direction.NORTH);
        helper.assertTrue(hasBracket(helper, CENTER), "夹具前提：支架应已装上");

        helper.setBlock(CENTER.above(), cableState(cable, Direction.DOWN));
        helper.assertTrue(CableBracketRules.straightAxis(helper.getBlockState(CENTER)) == null,
                "接上上方向后应不再是直通，实际 " + helper.getBlockState(CENTER));
        helper.assertTrue(!hasBracket(helper, CENTER), "失直后支架应被摘掉");
        assertDroppedExactlyOne(helper, AllBlocks.METAL_BRACKET.get());
        helper.succeed();
    }

    /** 换轴（X -> Y 一步到位）：轴不同，只掉 1 件。 */
    @GameTest(template = "empty_9x5x9", templateNamespace = "dimblend_blocks")
    public static void axisSwapDropsOneBracket(GameTestHelper helper) {
        reset(helper);
        FeCableBlock cable = cable(helper);
        placeStraightLine(helper, cable);

        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        CableBracketSupport.tryInstallBracket(new ItemStack(AllBlocks.WOODEN_BRACKET.get().asItem(), 1),
                helper.getBlockState(CENTER), helper.getLevel(), helper.absolutePos(CENTER), player, Direction.NORTH);

        helper.setBlock(CENTER, cableState(cable, Direction.UP, Direction.DOWN));
        helper.assertTrue(CableBracketRules.straightAxis(helper.getBlockState(CENTER)) == Direction.Axis.Y,
                "直接换成 Y 轴直通，实际 " + helper.getBlockState(CENTER));
        helper.assertTrue(!hasBracket(helper, CENTER), "换轴后支架应被摘掉");
        assertDroppedExactlyOne(helper, AllBlocks.WOODEN_BRACKET.get());
        helper.succeed();
    }

    /** 替换成别的方块：只掉 1 件。 */
    @GameTest(template = "empty_9x5x9", templateNamespace = "dimblend_blocks")
    public static void replacementDropsOneBracket(GameTestHelper helper) {
        reset(helper);
        FeCableBlock cable = cable(helper);
        placeStraightLine(helper, cable);

        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        CableBracketSupport.tryInstallBracket(new ItemStack(AllBlocks.WOODEN_BRACKET.get().asItem(), 1),
                helper.getBlockState(CENTER), helper.getLevel(), helper.absolutePos(CENTER), player, Direction.NORTH);

        helper.setBlock(CENTER, Blocks.STONE.defaultBlockState());
        helper.assertTrue(!hasBracket(helper, CENTER), "替换后不应再有支架");
        assertDroppedExactlyOne(helper, AllBlocks.WOODEN_BRACKET.get());
        helper.succeed();
    }

    /**
     * NBT 往返 + 客户端空包清理：
     * <ol>
     *   <li>写 NBT → 摘掉 → 读回，支架应恢复到同一状态；</li>
     *   <li>客户端包（{@code clientPacket=true}）里没有 {@code Bracket} 时必须清掉本地残留——
     *       这正是第二个客户端"支架拆了还看得见"的修复点；</li>
     *   <li>服务端读档（{@code clientPacket=false}）不受这条清理影响。</li>
     * </ol>
     */
    @GameTest(template = "empty_9x5x9", templateNamespace = "dimblend_blocks")
    public static void nbtRoundTripAndClientResync(GameTestHelper helper) {
        reset(helper);
        FeCableBlock cable = cable(helper);
        placeStraightLine(helper, cable);
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        CableBracketSupport.tryInstallBracket(new ItemStack(AllBlocks.WOODEN_BRACKET.get().asItem(), 1),
                helper.getBlockState(CENTER), helper.getLevel(), helper.absolutePos(CENTER), player, Direction.NORTH);

        BracketedBlockEntityBehaviour behaviour = bracketBehaviour(helper, CENTER);
        helper.assertTrue(behaviour != null && behaviour.isBracketPresent(), "夹具前提：支架应已装上");
        BlockState bracket = behaviour.getBracket();

        CompoundTag tag = new CompoundTag();
        behaviour.write(tag, helper.getLevel().registryAccess(), true);
        helper.assertTrue(tag.contains("Bracket"), "支架必须写进 Bracket 键（和服务端同步包同一套 NBT）");

        behaviour.removeBracket(false);
        helper.assertTrue(!behaviour.isBracketPresent(), "摘掉后应立即为空");
        behaviour.read(tag, helper.getLevel().registryAccess(), true);
        helper.assertTrue(behaviour.isBracketPresent() && behaviour.getBracket() == bracket,
                "读回 NBT 后应恢复同一支架状态");

        // 客户端空包（服务端已拆、同步包省略 Bracket）必须清缓存
        behaviour.read(new CompoundTag(), helper.getLevel().registryAccess(), true);
        helper.assertTrue(!behaviour.isBracketPresent(), "客户端空包必须清掉残留支架");

        // 重新装上，验证服务端读档路径不会被上面的清理误伤
        CableBracketSupport.tryInstallBracket(new ItemStack(AllBlocks.WOODEN_BRACKET.get().asItem(), 1),
                helper.getBlockState(CENTER), helper.getLevel(), helper.absolutePos(CENTER), player, Direction.NORTH);
        behaviour.read(new CompoundTag(), helper.getLevel().registryAccess(), false);
        helper.assertTrue(behaviour.isBracketPresent(), "服务端读档（clientPacket=false）不应清掉已有支架");
        helper.succeed();
    }

    // ------------------------------------------------------------------ 夹具

    private static FeCableBlock cable(GameTestHelper helper) {
        Block block = BuiltInRegistries.BLOCK.getOptional(CABLE_ID).orElse(null);
        if (!(block instanceof FeCableBlock cable)) {
            helper.fail("createpropulsion:cable 未注册；本 GameTest 需要 -PwithPropulsion");
            return null;
        }
        return cable;
    }

    private static void reset(GameTestHelper helper) {
        // 9x5x9 模板（y 0..4）全清，再杀实体：清方块本身会触发 onRemove 掉支架，
        // 那些掉落物必须一起清掉，否则下一条用例的"恰好 1 件"会数到上一条的残留。
        for (int dx = -4; dx <= 4; dx++) {
            for (int dy = 0; dy <= 4; dy++) {
                for (int dz = -4; dz <= 4; dz++) {
                    helper.setBlock(new BlockPos(CENTER.getX() + dx, dy, CENTER.getZ() + dz), Blocks.AIR);
                }
            }
        }
        helper.killAllEntities();
    }

    /** 西-中-东三格 X 向直线；中间格恰为 EAST+WEST（直通）。 */
    private static void placeStraightLine(GameTestHelper helper, FeCableBlock cable) {
        helper.setBlock(CENTER.west(), cableState(cable, Direction.EAST));
        helper.setBlock(CENTER, cableState(cable, Direction.EAST, Direction.WEST));
        helper.setBlock(CENTER.east(), cableState(cable, Direction.WEST));
    }

    private static BlockState cableState(FeCableBlock cable, Direction... connections) {
        BlockState state = cable.defaultBlockState();
        for (Direction direction : connections) {
            state = state.setValue(connectionProperty(direction), true);
        }
        return state;
    }

    /** 方向 → {@code FeCableBlock} 的连接属性（12 个属性逐一登记，javap 核对过字段名）。 */
    private static BooleanProperty connectionProperty(Direction direction) {
        return switch (direction) {
            case NORTH -> FeCableBlock.NORTH;
            case SOUTH -> FeCableBlock.SOUTH;
            case EAST -> FeCableBlock.EAST;
            case WEST -> FeCableBlock.WEST;
            case UP -> FeCableBlock.UP;
            case DOWN -> FeCableBlock.DOWN;
        };
    }

    private static BracketedBlockEntityBehaviour bracketBehaviour(GameTestHelper helper, BlockPos pos) {
        return BlockEntityBehaviour.get(helper.getLevel(), helper.absolutePos(pos), BracketedBlockEntityBehaviour.TYPE);
    }

    private static boolean hasBracket(GameTestHelper helper, BlockPos pos) {
        BracketedBlockEntityBehaviour behaviour = bracketBehaviour(helper, pos);
        return behaviour != null && behaviour.isBracketPresent();
    }

    private static BlockState bracketOf(GameTestHelper helper, BlockPos pos) {
        BracketedBlockEntityBehaviour behaviour = bracketBehaviour(helper, pos);
        return behaviour == null ? null : behaviour.getBracket();
    }

    private static int countInInventory(Player player, Block item) {
        int count = 0;
        for (ItemStack stack : player.getInventory().items) {
            if (stack.is(item.asItem())) {
                count += stack.getCount();
            }
        }
        return count;
    }

    private static void assertNoDroppedItems(GameTestHelper helper) {
        List<ItemEntity> items = helper.getEntities(EntityType.ITEM);
        helper.assertTrue(items.isEmpty(), "不应有任何掉落物，实际 " + items.size() + " 件");
    }

    private static void assertDroppedExactlyOne(GameTestHelper helper, Block bracket) {
        List<ItemEntity> items = helper.getEntities(EntityType.ITEM);
        helper.assertTrue(items.size() == 1, "应恰好掉落 1 件支架，实际 " + items.size() + " 件");
        ItemStack dropped = items.get(0).getItem();
        helper.assertTrue(dropped.is(bracket.asItem()),
                "掉落的应是 " + bracket.getName().getString() + "，实际 " + dropped);
    }
}
